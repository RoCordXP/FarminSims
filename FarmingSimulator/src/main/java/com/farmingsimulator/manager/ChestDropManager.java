package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.ChestTier;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Sky supply drops.
 *
 * <p>Admins mark landing pads with {@code /chestwand <tier>}, then set the hours
 * of the day the event fires with {@code /chestspawntime <hour>}. When the clock
 * strikes the top of a scheduled hour (and players are online), every registered
 * pad gets a chest: a {@link BlockDisplay} plummets from the clouds, slams into
 * the ground, lights up with its tier colour and floats a hologram above itself
 * until someone claims it or the event expires.</p>
 */
public class ChestDropManager {

    /** A registered landing pad. */
    public static final class Pad {
        final String id;
        final String world;
        final double x, y, z;
        final ChestTier tier;

        Pad(String id, String world, double x, double y, double z, ChestTier tier) {
            this.id = id;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.tier = tier;
        }

        public String id() {
            return id;
        }

        public ChestTier tier() {
            return tier;
        }

        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z);
        }

        public String pretty() {
            return world + " @ " + (int) x + ", " + (int) y + ", " + (int) z;
        }
    }

    /** A chest that is falling or has landed and is waiting to be opened. */
    private static final class LiveChest {
        final String padId;
        final ChestTier tier;
        final Location ground;
        final long expiresAt;
        final Set<UUID> claimed = ConcurrentHashMap.newKeySet();
        final AtomicBoolean removed = new AtomicBoolean(false);

        volatile BlockDisplay block;
        volatile TextDisplay hologram;
        volatile Interaction hitbox;
        volatile TaskHandle fallTask;
        volatile TaskHandle spin;
        /** The real chest block placed on landing, so it can be cleared later. */
        volatile Location placedBlock;
        /** Soil whose crop was displaced by the landing — regrown on removal. */
        volatile com.farmingsimulator.model.BlockKey displacedSoil;

        LiveChest(String padId, ChestTier tier, BlockDisplay block, Location ground, long expiresAt) {
            this.padId = padId;
            this.tier = tier;
            this.block = block;
            this.ground = ground;
            this.expiresAt = expiresAt;
        }

        List<Entity> entities() {
            List<Entity> list = new ArrayList<>(3);
            if (block != null) list.add(block);
            if (hologram != null) list.add(hologram);
            if (hitbox != null) list.add(hitbox);
            return list;
        }
    }

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private final Map<String, Pad> pads = new ConcurrentHashMap<>();
    private final Set<Integer> spawnHours = ConcurrentHashMap.newKeySet();
    private final Map<UUID, LiveChest> liveByEntity = new ConcurrentHashMap<>();
    private final Map<String, LiveChest> liveByPad = new ConcurrentHashMap<>();

    private int padCounter;
    private TaskHandle clock;
    /**
     * Tracks the last date-hour slot that already fired (e.g. {@code "2026-11-19:14"})
     * and persists to {@code chests.json} so restarts or mid-hour config edits
     * never trigger unscheduled drops.
     */
    private volatile String lastFiredSlot = "";
    /** Tracks the previous minute observed by the clock so we detect exact hour transitions. */
    private volatile int lastObservedHour = -1;

    public ChestDropManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("chests.json");
    }

    // ─── Pads ───

    public Pad addPad(Location location, ChestTier tier) {
        String id = tier.key() + "-" + (++padCounter);
        while (pads.containsKey(id)) {
            id = tier.key() + "-" + (++padCounter);
        }
        Pad pad = new Pad(id, location.getWorld().getName(),
                location.getBlockX() + 0.5D, location.getBlockY() + 1.0D,
                location.getBlockZ() + 0.5D, tier);
        pads.put(id, pad);
        save();
        return pad;
    }

    public boolean removePad(String id) {
        Pad removed = pads.remove(id);
        if (removed == null) {
            return false;
        }
        LiveChest active = liveByPad.remove(id);
        if (active != null) {
            Location at = active.ground;
            if (at != null && at.getWorld() != null) {
                plugin.getSched().runAt(plugin, at, () -> despawn(active));
            } else {
                despawn(active);
            }
        }
        save();
        return true;
    }

    public List<Pad> pads() {
        return new ArrayList<>(pads.values());
    }

    // ─── Schedule ───

    public Set<Integer> spawnHours() {
        return new LinkedHashSet<>(spawnHours);
    }

    /**
     * Adds an hour of the day (0-24, where 24 means midnight).
     *
     * @return false when it was already scheduled
     */
    public boolean addHour(int hour) {
        int normalised = hour % 24; // 24 -> 0, i.e. midnight
        if (!spawnHours.add(normalised)) {
            return false;
        }
        // If the admin adds the current hour while we are already inside that hour,
        // mark today's slot as already seen so it waits for the next occurrence
        // at XX:00 instead of firing immediately!
        var zone = plugin.getDailyRewardManager().zone();
        LocalDate today = LocalDate.now(zone);
        LocalTime now = LocalTime.now(zone);
        if (now.getHour() == normalised) {
            lastFiredSlot = slotKey(today, normalised);
        }
        save();
        return true;
    }

    public boolean removeHour(int hour) {
        if (!spawnHours.remove(hour % 24)) {
            return false;
        }
        save();
        return true;
    }

    public void clearHours() {
        spawnHours.clear();
        save();
    }

    private String slotKey(LocalDate date, int hour) {
        return date.toString() + ":" + hour;
    }

    /**
     * Watches the server clock and manages wall-clock expiry of active chests.
     *
     * <p>Fixes indiscriminate firing:
     * <ul>
     *   <li>On startup, if the server boots during a scheduled hour after minute 0,
     *       that hour is marked as already passed for today so booting/reloading
     *       never triggers a random drop.</li>
     *   <li>Scheduled drops ONLY fire during minute {@code 0} of the scheduled hour
     *       (or when the clock transitions from the previous hour into the scheduled hour)
     *       AND only once per {@code YYYY-MM-DD:HH} slot.</li>
     *   <li>Scheduled drops NEVER fire when the server has 0 players online.</li>
     * </ul>
     */
    public void startClock() {
        stopClock();
        var zone = plugin.getDailyRewardManager().zone();
        LocalDate bootDate = LocalDate.now(zone);
        LocalTime bootTime = LocalTime.now(zone);
        lastObservedHour = bootTime.getHour();
        // If we booted in the middle of a scheduled hour (minute > 0), do not fire
        // retroactively for this hour.
        if (bootTime.getMinute() > 0 && spawnHours.contains(bootTime.getHour())) {
            lastFiredSlot = slotKey(bootDate, bootTime.getHour());
        }

        clock = plugin.getSched().runGlobalFixedRate(plugin, () -> {
            try {
                tickClockAndExpiry();
            } catch (Throwable t) {
                plugin.getLogger().log(Level.WARNING, "ChestDrop clock tick error", t);
            }
        }, 100L, 100L); // every 5 seconds
    }

    private void tickClockAndExpiry() {
        long nowMs = System.currentTimeMillis();
        boolean noPlayersOnline = Bukkit.getOnlinePlayers().isEmpty();

        // 1) Wall-clock expiry & empty-server cleanup for all live chests.
        for (LiveChest chest : new ArrayList<>(liveByPad.values())) {
            if (nowMs >= chest.expiresAt || noPlayersOnline) {
                Location at = chest.ground;
                if (at != null && at.getWorld() != null) {
                    plugin.getSched().runAt(plugin, at, () -> despawn(chest));
                } else {
                    despawn(chest);
                }
            }
        }

        // 2) Scheduled hourly trigger — only when players are online and hours are configured.
        if (noPlayersOnline || spawnHours.isEmpty() || pads.isEmpty()) {
            return;
        }
        var zone = plugin.getDailyRewardManager().zone();
        LocalDate today = LocalDate.now(zone);
        LocalTime now = LocalTime.now(zone);
        int hour = now.getHour();
        int minute = now.getMinute();
        boolean hourJustTransitioned = (lastObservedHour != -1 && lastObservedHour != hour);
        lastObservedHour = hour;

        // Only fire at the top of the hour (minute == 0, or on the exact tick the hour rolled over).
        if ((minute == 0 || hourJustTransitioned) && spawnHours.contains(hour)) {
            String slot = slotKey(today, hour);
            if (!slot.equals(lastFiredSlot)) {
                lastFiredSlot = slot;
                plugin.getSched().runAsync(plugin, this::save);
                dropAll();
            }
        }
    }

    private void stopClock() {
        TaskHandle handle = clock;
        clock = null;
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Runs {@code task} once the chunk at {@code location} is guaranteed loaded.
     *
     * <p>{@code Chunk#load()} is synchronous and can block the main thread for
     * 10+ seconds while a chunk generates. This uses Paper's asynchronous
     * {@code getChunkAtAsync} instead, so supply drops never stall the server.</p>
     */
    private void whenLoaded(Location location, Runnable task) {
        // Chunk arrival lives in FarmingLib — the one place that must never
        // block the main thread while a chunk generates.
        com.farminglib.core.AsyncChunks.whenLoaded(plugin, plugin.getSched(), location, task);
    }

    /** Removes the real chest block at {@code placed}, if that chunk is loaded. */
    private void removeChestBlock(Location placed) {
        World world = placed.getWorld();
        if (world == null) {
            return;
        }
        org.bukkit.block.Block block = world.getBlockAt(placed);
        if (block.getType() == Material.CHEST
                || block.getType() == Material.TRAPPED_CHEST
                || block.getType() == Material.ENDER_CHEST) {
            block.setType(Material.AIR, false);
        }
    }

    // ─── Dropping ───

    /** Fires the event at every registered pad. @return how many chests fell. */
    public int dropAll() {
        int dropped = 0;
        for (Pad pad : pads.values()) {
            Location ground = pad.location();
            if (ground == null) {
                continue;
            }
            plugin.getSched().runAt(plugin, ground, () -> drop(pad));
            dropped++;
        }
        if (dropped > 0) {
            announce(dropped);
        }
        return dropped;
    }

    private void announce(int count) {
        LanguageManager lang = plugin.getLanguageManager();
        for (Player player : Bukkit.getOnlinePlayers()) {
            lang.send(player, "chest.event-started", Placeholder.parsed("count", String.valueOf(count)));
            lang.title(player, "chest.title", "chest.subtitle",
                    Placeholder.parsed("count", String.valueOf(count)));
            com.farmingsimulator.util.SoundUtil.play(player, plugin, lang, "chest-incoming");
        }
    }

    /** Spawns one falling chest and animates its descent. */
    public void drop(Pad pad) {
        Location ground = pad.location();
        if (ground == null || ground.getWorld() == null) {
            return;
        }
        // Always clean up any previous chest on this pad before dropping a new one.
        LiveChest previous = liveByPad.remove(pad.id);
        if (previous != null) {
            despawn(previous);
        }
        sweepPadOrphans(ground);

        whenLoaded(ground, () -> spawnFallingChest(pad, ground));
    }

    /** Runs only once the pad's chunk is provably loaded. */
    private void spawnFallingChest(Pad pad, Location ground) {
        World world = ground.getWorld();
        if (world == null) {
            return;
        }
        double height = plugin.getConfig().getDouble("chest-drops.fall-height", 28.0D);
        Location start = ground.clone().add(0, height, 0);
        long lifetimeSeconds = Math.max(10L, plugin.getConfig().getLong("chest-drops.lifetime-seconds", 300L));
        long expiresAt = System.currentTimeMillis() + lifetimeSeconds * 1000L;

        Material chestBlock = chestMaterial(pad.tier);
        BlockDisplay block;
        try {
            block = world.spawn(start, BlockDisplay.class, entity -> {
                entity.setBlock(chestBlock.createBlockData());
                entity.setTransformation(new Transformation(
                        new Vector3f(-0.5F, 0.0F, -0.5F), // centre the block on the pad
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                        new Vector3f(1.0F, 1.0F, 1.0F),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
                entity.setInterpolationDuration(2);
                entity.setTeleportDuration(2); // smooth fall between ticks
                entity.setGlowing(true);
                entity.setGlowColorOverride(pad.tier.glow());
                entity.setPersistent(false);
                entity.setViewRange(2.0F);
                // Stamp PDC marker on BlockDisplay so orphan/chunk cleanup always finds it!
                entity.getPersistentDataContainer().set(
                        plugin.getKeys().chestTier(), PersistentDataType.STRING, pad.tier.key());
            });
        } catch (Throwable failed) {
            plugin.getLogger().log(Level.WARNING, "Could not spawn a supply chest", failed);
            return;
        }

        LiveChest chest = new LiveChest(pad.id, pad.tier, block, ground.clone(), expiresAt);
        liveByPad.put(pad.id, chest);
        liveByEntity.put(block.getUniqueId(), chest);

        animateFall(pad, chest, start, ground);
    }

    /** The descent: a smooth plummet, a landing slam, then the claimable chest. */
    private void animateFall(Pad pad, LiveChest chest, Location start, Location ground) {
        World world = ground.getWorld();
        BlockDisplay block = chest.block;
        double speed = Math.max(0.3D, plugin.getConfig().getDouble("chest-drops.fall-speed", 1.1D));
        int[] tick = {0};
        double[] y = {start.getY()};

        TaskHandle[] handle = new TaskHandle[1];
        handle[0] = plugin.getSched().runAtFixedRate(plugin, ground, () -> {
            if (chest.removed.get() || block == null || !block.isValid()) {
                cancel(handle[0]);
                return;
            }
            tick[0]++;
            y[0] -= speed * (1.0D + Math.min(1.2D, tick[0] * 0.04D));

            if (y[0] <= ground.getY()) {
                block.teleport(ground);
                cancel(handle[0]);
                chest.fallTask = null;
                // Block reads/writes need a loaded chunk; never force one here.
                whenLoaded(ground, () -> land(pad, chest, ground));
                return;
            }
            Location at = new Location(world, ground.getX(), y[0], ground.getZ());
            block.teleport(at);

            com.farmingsimulator.weapon.SkillVfx.dust(world, at.clone().add(0, 0.6D, 0),
                    pad.tier.glow(), 1.4F, 2, 0.2D);
            if (tick[0] % 3 == 0) {
                com.farmingsimulator.weapon.SkillVfx.spawn(world,
                        com.farmingsimulator.weapon.SkillVfx.particle("CAMPFIRE_COSY_SMOKE", "SMOKE"),
                        at, 2, 0.1D, 0.1D, 0.1D, 0.01D);
            }
        }, 1L, 1L);
        chest.fallTask = handle[0];
    }

    /** Impact: the chest becomes a real block, crops give way, the glow lights up. */
    private void land(Pad pad, LiveChest chest, Location ground) {
        if (chest.removed.get()) {
            return;
        }
        World world = ground.getWorld();
        BlockDisplay block = chest.block;
        Color glow = pad.tier.glow();

        com.farmingsimulator.weapon.SkillVfx.play(ground, "ENTITY_GENERIC_EXPLODE", 0.9F, 1.4F);
        com.farmingsimulator.weapon.SkillVfx.play(ground, "BLOCK_CHEST_LOCKED", 0.8F, 0.8F);
        for (int ring = 1; ring <= 3; ring++) {
            com.farmingsimulator.weapon.SkillVfx.ring(world, ground, ring * 0.8D, 20, glow, 1.3F);
        }

        org.bukkit.block.Block target = world.getBlockAt(ground);
        com.farmingsimulator.model.BlockKey displaced = null;
        if (!target.getType().isAir()) {
            org.bukkit.block.Block below = target.getRelative(org.bukkit.block.BlockFace.DOWN);
            com.farmingsimulator.model.BlockKey soilKey =
                    com.farmingsimulator.model.BlockKey.of(below);
            if (plugin.getFarmManager().isManaged(soilKey)) {
                displaced = soilKey;
                plugin.getGrowthManager().halt(soilKey);
                plugin.getRareCropManager().despawn(soilKey);
            }
            target.setType(Material.AIR, false);
        }
        target.setType(chestMaterial(pad.tier), false);

        TextDisplay hologram = null;
        Interaction hitbox = null;
        try {
            hologram = world.spawn(ground.clone().add(0, 1.6D, 0), TextDisplay.class, entity -> {
                entity.text(hologramText(pad.tier));
                entity.setBillboard(Display.Billboard.VERTICAL);
                entity.setAlignment(TextDisplay.TextAlignment.CENTER);
                entity.setShadowed(true);
                entity.setDefaultBackground(false);
                entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                entity.setSeeThrough(false);
                entity.setPersistent(false);
                entity.setViewRange(2.0F);
                entity.getPersistentDataContainer().set(
                        plugin.getKeys().chestTier(), PersistentDataType.STRING, pad.tier.key());
            });
            hitbox = world.spawn(ground.clone().add(0, 0.1D, 0), Interaction.class, entity -> {
                entity.setInteractionWidth(1.4F);
                entity.setInteractionHeight(1.4F);
                entity.setResponsive(true);
                entity.setPersistent(false);
                entity.getPersistentDataContainer().set(
                        plugin.getKeys().chestTier(), PersistentDataType.STRING, pad.tier.key());
            });
        } catch (Throwable failed) {
            plugin.getLogger().log(Level.WARNING, "Could not finish a supply chest", failed);
        }
        if (hologram == null || hitbox == null) {
            forceRemoveEntity(block);
            target.setType(Material.AIR, false);
            liveByPad.remove(pad.id, chest);
            // The block was already indexed in spawnFallingChest — forget it too
            // or the map keeps a ghost entry for every failed landing.
            liveByEntity.remove(block.getUniqueId());
            return;
        }

        chest.hologram = hologram;
        chest.hitbox = hitbox;
        chest.placedBlock = ground.clone();
        chest.displacedSoil = displaced;
        liveByEntity.put(hitbox.getUniqueId(), chest);
        liveByEntity.put(block.getUniqueId(), chest);
        liveByEntity.put(hologram.getUniqueId(), chest);

        startIdleSpin(chest, ground);
        scheduleExpiry(chest, ground);
    }

    private void startIdleSpin(LiveChest chest, Location ground) {
        chest.block.teleport(ground);
        chest.block.setInterpolationDuration(0);
        chest.block.setTransformation(new Transformation(
                new Vector3f(-0.505F, -0.005F, -0.505F),
                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                new Vector3f(1.01F, 1.01F, 1.01F),
                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));

        int[] tick = {0};
        chest.spin = plugin.getSched().runAtFixedRate(plugin, ground, () -> {
            if (chest.removed.get() || chest.block == null || !chest.block.isValid()) {
                return;
            }
            if (tick[0]++ % 10 == 0) {
                com.farmingsimulator.weapon.SkillVfx.dust(ground.getWorld(),
                        ground.clone().add(0, 0.9D, 0), chest.tier.glow(), 1.1F, 3, 0.4D);
            }
        }, 10L, 10L);
    }

    private void scheduleExpiry(LiveChest chest, Location ground) {
        long seconds = Math.max(10L, plugin.getConfig().getLong("chest-drops.lifetime-seconds", 300L));
        plugin.getSched().runLater(plugin, ground, () -> despawn(chest), seconds * 20L);
    }

    // ─── Claiming ───

    /** @return true when {@code entity} belongs to a live chest or has the chest PDC marker. */
    public boolean isChestEntity(Entity entity) {
        if (entity == null) {
            return false;
        }
        return liveByEntity.containsKey(entity.getUniqueId()) || hasChestMarker(entity);
    }

    public boolean hasChestMarker(Entity entity) {
        if (entity == null) {
            return false;
        }
        try {
            return entity.getPersistentDataContainer()
                    .has(plugin.getKeys().chestTier(), PersistentDataType.STRING);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Opens the chest this entity belongs to.
     *
     * @return true when the player received a payout
     */
    public boolean claim(Player player, Entity entity) {
        LiveChest chest = liveByEntity.get(entity.getUniqueId());
        if (chest == null) {
            // Orphaned chest entity from a reloaded chunk -> remove it immediately!
            if (hasChestMarker(entity)) {
                sweepPadOrphans(entity.getLocation());
                forceRemoveEntity(entity);
            }
            return false;
        }
        if (!chest.claimed.add(player.getUniqueId())) {
            plugin.getLanguageManager().actionbar(player, "chest.already-claimed");
            return false;
        }

        ChestTier tier = chest.tier;
        String path = "chest-drops.tiers." + tier.key() + ".";
        ChestTier.Payout payout = tier.roll(
                plugin.getConfig().getInt(path + "min-coins", tier.minCoins()),
                plugin.getConfig().getInt(path + "max-coins", tier.maxCoins()),
                plugin.getConfig().getDouble("chest-drops.jackpot.chance", 1.0D),
                plugin.getConfig().getInt("chest-drops.jackpot.coins", 100),
                plugin.getConfig().getDouble("chest-drops.mega-jackpot.chance", 0.01D),
                plugin.getConfig().getInt("chest-drops.mega-jackpot.coins", 1000));

        plugin.getSkillManager().profile(player.getUniqueId()).addCoins(payout.coins());
        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());

        LanguageManager lang = plugin.getLanguageManager();
        String tierName = displayName(tier);
        String key = payout.megaJackpot() ? "chest.mega-jackpot"
                : payout.jackpot() ? "chest.jackpot" : "chest.claimed";
        lang.send(player, key,
                Placeholder.parsed("tier", tierName),
                Placeholder.parsed("coins", String.valueOf(payout.coins())),
                Placeholder.parsed("balance", String.valueOf(
                        plugin.getSkillManager().coins(player.getUniqueId()))));
        com.farmingsimulator.util.SoundUtil.play(player, plugin, lang,
                payout.jackpot() ? "chest-jackpot" : "chest-open");

        if (payout.jackpot()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.equals(player)) {
                    lang.send(other, payout.megaJackpot()
                                    ? "chest.broadcast-mega" : "chest.broadcast-jackpot",
                            Placeholder.parsed("player", player.getName()),
                            Placeholder.parsed("coins", String.valueOf(payout.coins())));
                }
            }
        }

        com.farmingsimulator.weapon.SkillVfx.play(chest.ground, "BLOCK_CHEST_OPEN", 0.9F, 1.1F);
        com.farmingsimulator.weapon.SkillVfx.dust(chest.ground.getWorld(),
                chest.ground.clone().add(0, 0.6D, 0), tier.glow(), 1.5F, 12, 0.45D);
        despawn(chest);
        return true;
    }

    /**
     * Removes a chest completely: entities (including any chunk-reloaded copies),
     * the real block it placed, and re-arms the crop it displaced.
     */
    private void despawn(LiveChest chest) {
        if (chest == null) {
            return;
        }
        chest.removed.set(true);
        liveByPad.remove(chest.padId, chest);

        cancel(chest.fallTask);
        chest.fallTask = null;
        cancel(chest.spin);
        chest.spin = null;

        // Entity removal never needs a generated chunk (we hold the entity
        // references directly), and block removal below goes through
        // whenLoaded(). Forcing a chunk load here could stall the main thread.
        for (Entity entity : chest.entities()) {
            liveByEntity.remove(entity.getUniqueId());
            forceRemoveEntity(entity);
        }

        Location ground = chest.ground;
        // Also sweep the chunk around ground for any PDC-marked chest entities
        // whose wrapper instance was replaced when the chunk unloaded/reloaded.
        if (ground != null) {
            sweepPadOrphans(ground);
        }

        Location placed = chest.placedBlock != null ? chest.placedBlock : ground;
        if (placed != null && placed.getWorld() != null) {
            // Async-safe: only touch the block once its chunk is loaded.
            whenLoaded(placed, () -> removeChestBlock(placed));
        }

        var soil = chest.displacedSoil;
        if (soil != null) {
            plugin.getGrowthManager().beginGrowth(soil);
        }
    }

    /**
     * Sweeps the chunk at {@code location} for any entity stamped with
     * {@code chest_tier} that does not belong to a currently active chest, or
     * lies within 2.5 blocks of {@code location}, and removes it.
     */
    public void sweepPadOrphans(Location location) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        try {
            int cx = location.getBlockX() >> 4;
            int cz = location.getBlockZ() >> 4;
            // isChunkLoaded first: World#getChunk() itself force-loads!
            if (!location.getWorld().isChunkLoaded(cx, cz)) {
                return;
            }
            Chunk chunk = location.getWorld().getChunkAt(cx, cz);
            for (Entity entity : chunk.getEntities()) {
                if (!hasChestMarker(entity)) {
                    continue;
                }
                LiveChest owner = liveByEntity.get(entity.getUniqueId());
                if (owner == null || owner.removed.get()
                        || entity.getLocation().distanceSquared(location) <= 6.25D) {
                    liveByEntity.remove(entity.getUniqueId());
                    forceRemoveEntity(entity);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Called when a chunk loads: removes any leftover chest BlockDisplay,
     * hologram or hitbox that survived an unloaded chunk or server restart.
     */
    public void purgeChunkOrphans(Chunk chunk) {
        if (chunk == null || !chunk.isLoaded()) {
            return;
        }
        try {
            for (Entity entity : chunk.getEntities()) {
                if (!hasChestMarker(entity)) {
                    continue;
                }
                LiveChest owner = liveByEntity.get(entity.getUniqueId());
                if (owner == null || owner.removed.get()
                        || System.currentTimeMillis() >= owner.expiresAt) {
                    liveByEntity.remove(entity.getUniqueId());
                    forceRemoveEntity(entity);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** Purges any leftover chest display entities across all loaded chunks on boot. */
    public void purgeWorldChests() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                Location anchor = new Location(world,
                        (chunk.getX() << 4) + 8, world.getMinHeight(), (chunk.getZ() << 4) + 8);
                plugin.getSched().runAt(plugin, anchor, () -> purgeChunkOrphans(chunk));
            }
        }
    }

    private void cancel(TaskHandle handle) {
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Unconditionally turns off glowing and removes the entity (never gates on
     * {@code entity.isValid()}, which returns false in inactive chunks).
     */
    private void forceRemoveEntity(Entity entity) {
        if (entity == null) {
            return;
        }
        try {
            entity.setGlowing(false);
        } catch (Throwable ignored) {
        }
        try {
            entity.remove();
        } catch (Throwable ignored) {
        }
    }

    // ─── Presentation ───

    public String displayName(ChestTier tier) {
        String name = plugin.getLanguageManager().raw("chest.names." + tier.key());
        return name.isEmpty() ? tier.defaultName() : name;
    }

    private Component hologramText(ChestTier tier) {
        return plugin.getLanguageManager().parseItem("chest.hologram",
                Placeholder.parsed("tier", displayName(tier)),
                Placeholder.parsed("min", String.valueOf(plugin.getConfig().getInt(
                        "chest-drops.tiers." + tier.key() + ".min-coins", tier.minCoins()))),
                Placeholder.parsed("max", String.valueOf(plugin.getConfig().getInt(
                        "chest-drops.tiers." + tier.key() + ".max-coins", tier.maxCoins()))));
    }

    private Material chestMaterial(ChestTier tier) {
        String configured = plugin.getConfig().getString(
                "chest-drops.tiers." + tier.key() + ".block", null);
        Material hit = configured == null ? null : Material.matchMaterial(configured);
        if (hit != null && hit.isBlock()) {
            return hit;
        }
        return switch (tier) {
            case NORMAL -> Material.CHEST;
            case RARE -> Material.TRAPPED_CHEST;
            case LEGENDARY -> Material.ENDER_CHEST;
        };
    }

    // ─── Persistence ───

    @SuppressWarnings("unused")
    private static class PadDTO {
        String id;
        String world;
        double x, y, z;
        String tier;
    }

    @SuppressWarnings("unused")
    private static class ChestFile {
        int version = 2;
        String lastFiredSlot = "";
        List<PadDTO> pads = new ArrayList<>();
        List<Integer> hours = new ArrayList<>();
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            ChestFile data = gson.fromJson(reader, ChestFile.class);
            if (data == null) {
                return;
            }
            if (data.lastFiredSlot != null) {
                this.lastFiredSlot = data.lastFiredSlot;
            }
            if (data.pads != null) {
                for (PadDTO dto : data.pads) {
                    ChestTier.fromKey(dto.tier).ifPresent(tier ->
                            pads.put(dto.id, new Pad(dto.id, dto.world, dto.x, dto.y, dto.z, tier)));
                }
            }
            if (data.hours != null) {
                data.hours.forEach(hour -> spawnHours.add(hour % 24));
            }
            padCounter = pads.size();
            plugin.getLogger().info("Loaded " + pads.size() + " chest pad(s) and "
                    + spawnHours.size() + " drop hour(s) from chests.json");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load chests.json", e);
        }
    }

    public synchronized void save() {
        ChestFile data = new ChestFile();
        data.lastFiredSlot = this.lastFiredSlot;
        for (Pad pad : pads.values()) {
            PadDTO dto = new PadDTO();
            dto.id = pad.id;
            dto.world = pad.world;
            dto.x = pad.x;
            dto.y = pad.y;
            dto.z = pad.z;
            dto.tier = pad.tier.key();
            data.pads.add(dto);
        }
        data.hours = new ArrayList<>(spawnHours);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("chests.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(data, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save chests.json", e);
        }
    }

    /**
     * Ends the live event: every chest still falling or on the ground is cleared
     * away and every displaced crop is re-armed.
     *
     * @return how many chests were removed
     */
    public int endEvent() {
        Set<LiveChest> unique = new LinkedHashSet<>(liveByPad.values());
        unique.addAll(liveByEntity.values());
        for (LiveChest chest : unique) {
            Location at = chest.ground;
            if (at != null && at.getWorld() != null) {
                plugin.getSched().runAt(plugin, at, () -> despawn(chest));
            } else {
                despawn(chest);
            }
        }
        // Also sweep all registered pads in case any orphan entity remained.
        for (Pad pad : pads.values()) {
            Location loc = pad.location();
            if (loc != null && loc.getWorld() != null) {
                plugin.getSched().runAt(plugin, loc, () -> sweepPadOrphans(loc));
            }
        }
        return unique.size();
    }

    /** How many chests are active right now. */
    public int liveCount() {
        return liveByPad.size();
    }

    public String nextDropCountdown() {
        if (liveCount() > 0) {
            return "Now!";
        }
        if (spawnHours.isEmpty()) {
            return "Not scheduled";
        }
        var zone = plugin.getDailyRewardManager().zone();
        var now = LocalDateTime.now(zone);
        LocalDateTime best = null;
        for (int hour : spawnHours) {
            LocalDateTime candidate = now.toLocalDate().atTime(hour, 0);
            if (!candidate.isAfter(now)) {
                candidate = candidate.plusDays(1);
            }
            if (best == null || candidate.isBefore(best)) {
                best = candidate;
            }
        }
        if (best == null) {
            return "Not scheduled";
        }
        java.time.Duration left = java.time.Duration.between(now, best);
        return String.format("%02d:%02d:%02d",
                left.toHours(), left.toMinutesPart(), left.toSecondsPart());
    }

    public void shutdown() {
        stopClock();
        Set<LiveChest> unique = new LinkedHashSet<>(liveByPad.values());
        unique.addAll(liveByEntity.values());
        for (LiveChest chest : unique) {
            despawn(chest);
        }
        liveByPad.clear();
        liveByEntity.clear();
        save();
    }
}
