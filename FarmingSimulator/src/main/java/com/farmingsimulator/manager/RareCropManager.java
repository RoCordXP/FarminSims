package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropRarity;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.util.ItemFactory;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.Bukkit;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Rare crop mutation engine.
 *
 * <p>Whenever a managed crop reaches full maturity, the growth pipeline rolls a
 * mutation: <b>2% Silver (×5)</b>, <b>1% Gold (×10)</b>, <b>0.25% Rainbow (×15)</b> —
 * scarce by design, so roughly one plot in thirty mutates at all.
 * A winning roll materialises a floating {@link ItemDisplay} (the visible produce)
 * paired with an {@link Interaction} hitbox (the clickable surface):</p>
 *
 * <ul>
 *   <li><b>Silver</b> — static white outline glow.</li>
 *   <li><b>Gold</b> — static golden outline glow.</li>
 *   <li><b>Rainbow</b> — hue cycles every shimmer tick via a RegionScheduler loop.</li>
 * </ul>
 *
 * <p>A third {@link TextDisplay} entity floats above as the hologram label:
 * drop-shadowed text on a fully transparent background (no dark name-plate box).</p>
 *
 * <p>Click the mutation to claim the multiplied harvest. Ignore it for 60 seconds
 * and it silently fades, leaving an ordinary mature crop behind. Both entities are
 * spawned non-persistent, so a crash or restart can never leave orphans in the world.</p>
 *
 * <p>Every entity mutation happens inside a RegionScheduler task anchored to the
 * crop's own location — fully Folia-safe.</p>
 */
public class RareCropManager {

    /** One live mutation. Entity references are only ever touched on their owning region thread. */
    public static final class RareSpawn {
        private final BlockKey key;
        private final CropType crop;
        private volatile CropRarity rarity;
        private final java.util.Set<CropRarity> traits = ConcurrentHashMap.newKeySet();
        private final UUID owner;
        private final ItemDisplay display;
        private final TextDisplay hologram;
        private final Interaction interaction;
        private final AtomicBoolean claimed = new AtomicBoolean(false);
        private volatile TaskHandle shimmer;
        /** Epoch millis after which this mutation must be gone. */
        private volatile long expiresAt;

        RareSpawn(BlockKey key, CropType crop, CropRarity rarity, UUID owner,
                  ItemDisplay display, TextDisplay hologram, Interaction interaction) {
            this.key = key;
            this.crop = crop;
            this.rarity = rarity;
            this.traits.add(rarity);
            this.owner = owner;
            this.display = display;
            this.hologram = hologram;
            this.interaction = interaction;
        }

        /** The only farmer who can see and claim this mutation ({@code null} = public). */
        public UUID owner() {
            return owner;
        }

        public boolean isOwner(UUID uuid) {
            return owner == null || owner.equals(uuid);
        }

        public List<Entity> entities() {
            return List.of(display, hologram, interaction);
        }

        public BlockKey key() {
            return key;
        }

        public CropType crop() {
            return crop;
        }

        public CropRarity rarity() {
            return rarity;
        }

        public java.util.Set<CropRarity> rarities() { return java.util.Set.copyOf(traits); }
    }

    private final FarmingSimulator plugin;
    private final Map<BlockKey, RareSpawn> active = new ConcurrentHashMap<>();
    private final Map<UUID, BlockKey> entityIndex = new ConcurrentHashMap<>();

    public RareCropManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    // ─── Queries ───

    public Optional<RareSpawn> at(BlockKey key) {
        return Optional.ofNullable(active.get(key));
    }

    public Optional<RareSpawn> byEntity(Entity entity) {
        BlockKey key = entityIndex.get(entity.getUniqueId());
        return key == null ? Optional.empty() : Optional.ofNullable(active.get(key));
    }

    public boolean isRareEntity(Entity entity) {
        return entityIndex.containsKey(entity.getUniqueId());
    }

    /**
     * Hard ceiling on how many mutations may exist at once, server-wide.
     *
     * <p>This is the real lag guard. Odds alone cannot bound the cost: a storm
     * over a ten-thousand-plot farm would spawn thousands of glowing displays
     * no matter how small the percentage. A flat cap keeps the entity and
     * particle budget fixed regardless of farm size, while the scatter logic
     * makes sure those slots land on <b>random</b> plots rather than clustering
     * on whichever ones happened to be checked first.</p>
     */
    public int maxActive() {
        return Math.max(1, plugin.getConfig().getInt("rare-crops.max-active", 50));
    }

    /** @return true when the server is already at the mutation ceiling. */
    public boolean atCapacity() {
        return active.size() >= maxActive();
    }

    /** How many more mutations may still be created right now. */
    public int remainingCapacity() {
        return Math.max(0, maxActive() - active.size());
    }

    public int multiplier(CropRarity rarity) {
        return Math.max(1, plugin.getConfig().getInt(
                "rare-crops.multipliers." + rarity.key(), rarity.defaultMultiplier()));
    }

    /** Localised rarity label pulled from language.yml. */
    /** Each distinct trait applies once; the whole product is bounded for server safety. */
    public int multiplier(RareSpawn spawn) {
        long cap = Math.max(1L, Math.min(Integer.MAX_VALUE, plugin.getConfig()
                .getLong("rare-crops.max-stacked-multiplier", 1_000_000L)));
        long result = 1;
        for (CropRarity trait : spawn.rarities()) result = Math.min(cap, result * multiplier(trait));
        return (int) result;
    }

    public String rarityName(RareSpawn spawn) {
        return spawn.rarities().stream().sorted().map(this::rarityName)
                .collect(java.util.stream.Collectors.joining(" + "));
    }

    public String rarityName(CropRarity rarity) {
        String name = plugin.getLanguageManager().raw("rare.names." + rarity.key());
        return name.isEmpty() ? rarity.key() : name;
    }

    // ─── Spawning ───

    /**
     * Rolls for a mutation on a crop that has just matured.
     * Must be invoked on the region thread owning {@code key}.
     */
    public void rollOnMaturity(BlockKey key, CropType crop, UUID farmer) {
        if (!plugin.getConfig().getBoolean("rare-crops.enabled", true) || active.containsKey(key)) {
            return;
        }
        if (atCapacity()) {
            return; // the field is already carrying its full quota
        }
        // Fortune Seeker boosts these odds, Green Thumb suppresses them.
        double weight = plugin.getSkillManager().mutationChanceMultiplier(farmer);

        // A supernatural front outranks everything: its exclusive tier is rolled
        // first, so Candy (x20) and Radioactive (x25) are the real prize while
        // the storm lasts. Nothing else can produce them.
        var front = plugin.getWeatherManager().active();
        if (front != null) {
            double stormChance = plugin.getWeatherManager().mutationChance(front) * weight;
            if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 100.0D < stormChance) {
                spawn(key, crop, front.mutation(), farmer);
                return;
            }
        }
        double rainbow = plugin.getConfig().getDouble("rare-crops.chances.rainbow", CropRarity.RAINBOW.defaultChance()) * weight;
        double gold = plugin.getConfig().getDouble("rare-crops.chances.gold", CropRarity.GOLD.defaultChance()) * weight;
        double silver = plugin.getConfig().getDouble("rare-crops.chances.silver", CropRarity.SILVER.defaultChance()) * weight;

        CropRarity rarity = CropRarity.roll(rainbow, gold, silver);
        if (rarity != null) {
            spawn(key, crop, rarity, farmer);
        }
    }

    /**
     * Rolls a weather mutation onto a crop that is <b>already standing ripe</b>.
     *
     * <p>Without this a storm would only reward crops that happened to mature
     * during it, forcing players to re-harvest a whole field to benefit. Now a
     * front sweeps the land and blesses mature crops where they stand.</p>
     *
     * <p>Must run on the region thread owning {@code key}.</p>
     *
     * @return true when a mutation was created
     */
    public boolean rollOnStandingCrop(BlockKey key, double chanceMultiplier) {
        if (!plugin.getConfig().getBoolean("rare-crops.enabled", true)
                || active.containsKey(key) || atCapacity()) {
            return false;
        }
        var front = plugin.getWeatherManager().active();
        if (front == null) {
            return false;
        }
        com.farmingsimulator.model.FarmBlockData data = plugin.getFarmManager().getBlock(key).orElse(null);
        if (data == null) {
            return false;
        }
        Location soil = key.toLocation();
        if (soil == null || soil.getWorld() == null) {
            return false;
        }
        // Never read blocks in an unloaded chunk: it forces synchronous chunk
        // generation on the main thread and stalls the server for 10+ seconds.
        if (!soil.getWorld().isChunkLoaded(key.x() >> 4, key.z() >> 4)) {
            return false;
        }
        // Only fully grown crops qualify — a seedling has nothing to bless.
        org.bukkit.block.Block cropBlock = soil.getWorld().getBlockAt(soil)
                .getRelative(org.bukkit.block.BlockFace.UP);
        if (cropBlock.getType() != data.crop().blockType()) {
            return false;
        }
        if (cropBlock.getBlockData() instanceof org.bukkit.block.data.Ageable age
                && age.getAge() < age.getMaximumAge()) {
            return false;
        }

        double chance = plugin.getWeatherManager().mutationChance(front) * chanceMultiplier;
        if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 100.0D >= chance) {
            return false;
        }
        spawn(key, data.crop(), front.mutation(), null);
        return true;
    }

    private void spawn(BlockKey key, CropType crop, CropRarity rarity, UUID farmer) {
        Location soil = key.toLocation();
        if (soil == null || soil.getWorld() == null) {
            return;
        }
        // world.spawn() force-loads an inaccessible chunk; never do that.
        if (!soil.getWorld().isChunkLoaded(key.x() >> 4, key.z() >> 4)) {
            return;
        }
        // Final guard: several region threads can reach this point at once, so
        // the ceiling is re-checked here rather than trusted from the caller.
        if (active.size() >= maxActive()) {
            return;
        }
        World world = soil.getWorld();
        Location center = soil.clone().add(0.5D, 1.55D, 0.5D);
        float scale = (float) plugin.getConfig().getDouble("rare-crops.display-scale", 1.35D);
        double hologramOffset = plugin.getConfig().getDouble("rare-crops.hologram-offset", 0.85D);
        float hologramScale = (float) plugin.getConfig().getDouble("rare-crops.hologram-scale", 0.85D);

        ItemDisplay display;
        TextDisplay hologram;
        Interaction interaction;
        try {
            display = world.spawn(center, ItemDisplay.class, entity -> {
                entity.setItemStack(new ItemStack(crop.yieldType()));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
                entity.setBillboard(Display.Billboard.VERTICAL);
                entity.setTransformation(new Transformation(
                        new Vector3f(0.0F, 0.0F, 0.0F),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                        new Vector3f(scale, scale, scale),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
                entity.setGlowing(true);
                if (rarity.glowColor() != null) {
                    entity.setGlowColorOverride(rarity.glowColor());
                }
                entity.setPersistent(false);
                entity.setViewRange(0.9F);
                entity.getPersistentDataContainer().set(
                        plugin.getKeys().rareMarker(), PersistentDataType.STRING, rarity.key());
            });

            // Floating label: RGB-gradient, drop-shadowed text on a fully transparent
            // background — and never bold, which is hard to read floating in the world.
            hologram = world.spawn(center.clone().add(0.0D, hologramOffset, 0.0D), TextDisplay.class, entity -> {
                entity.text(hologramText(crop, rarity));
                entity.setBillboard(Display.Billboard.CENTER);
                entity.setAlignment(TextDisplay.TextAlignment.CENTER);
                entity.setShadowed(true);                                  // text shadow
                entity.setDefaultBackground(false);
                entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));     // transparent background
                entity.setSeeThrough(false);
                entity.setTransformation(new Transformation(
                        new Vector3f(0.0F, 0.0F, 0.0F),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                        new Vector3f(hologramScale, hologramScale, hologramScale),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
                entity.setPersistent(false);
                entity.getPersistentDataContainer().set(
                        plugin.getKeys().rareMarker(), PersistentDataType.STRING, rarity.key());
            });

            // Hitbox deliberately sits ABOVE the crop and stays slim: the block
            // below must always remain clickable, and any click that does land
            // here falls through to a normal harvest when it cannot be claimed.
            interaction = world.spawn(center.clone().add(0.0D, 0.1D, 0.0D), Interaction.class, entity -> {
                entity.setInteractionWidth((float) plugin.getConfig()
                        .getDouble("rare-crops.hitbox-width", 0.7D));
                entity.setInteractionHeight((float) plugin.getConfig()
                        .getDouble("rare-crops.hitbox-height", 0.7D));
                entity.setResponsive(true);
                entity.setPersistent(false);
                entity.getPersistentDataContainer().set(
                        plugin.getKeys().rareMarker(), PersistentDataType.STRING, rarity.key());
            });
        } catch (Exception spawnFailed) {
            plugin.getLogger().warning("Could not materialise a " + rarity.key()
                    + " mutation at " + key + ": " + spawnFailed.getMessage());
            return;
        }

        RareSpawn spawn = new RareSpawn(key, crop, rarity, farmer, display, hologram, interaction);
        active.put(key, spawn);
        entityIndex.put(display.getUniqueId(), key);
        entityIndex.put(hologram.getUniqueId(), key);
        entityIndex.put(interaction.getUniqueId(), key);

        applyPrivacy(spawn);
        playSpawnEffect(world, center, rarity);
        startShimmer(spawn, center);
        scheduleExpiry(spawn, center, farmer);
    }

    /**
     * Builds the hologram label for a mutation.
     *
     * <p>Each rarity gets its own RGB gradient from language.yml
     * ({@code rare.display-name-<rarity>}, falling back to {@code rare.display-name}).
     * Bold is explicitly stripped — gradients read far better unbolded at distance.</p>
     */
    private void refreshTraits(RareSpawn spawn) {
        spawn.rarity = spawn.traits.stream().max(java.util.Comparator.comparingInt(this::multiplier))
                .orElse(CropRarity.SILVER);
        spawn.hologram.text(hologramText(spawn));
        if (spawn.rarity.glowColor() != null) spawn.display.setGlowColorOverride(spawn.rarity.glowColor());
        Location at = spawn.key.toLocation();
        if (spawn.shimmer == null && spawn.traits.stream().anyMatch(CropRarity::animated)) startShimmer(spawn, at);
    }

    private Component hologramText(CropType crop, CropRarity rarity) {
        var lang = plugin.getLanguageManager();
        String key = "rare.display-name-" + rarity.key();
        if (lang.raw(key).isEmpty()) {
            key = "rare.display-name";
        }
        return lang.parseItem(key,
                        Placeholder.parsed("rarity", rarityName(rarity)),
                        Placeholder.parsed("crop", ItemFactory.displayName(plugin, crop)),
                        Placeholder.parsed("multiplier", String.valueOf(multiplier(rarity))))
                .decoration(TextDecoration.BOLD, false);
    }

    /** One crop carrying several traits shows one joined label and the strongest glow. */
    private Component hologramText(RareSpawn spawn) {
        if (spawn.traits.size() == 1) return hologramText(spawn.crop(), spawn.rarity());
        return plugin.getLanguageManager().parseItem("rare.display-name-stacked",
                        Placeholder.parsed("rarity", rarityName(spawn)),
                        Placeholder.parsed("crop", ItemFactory.displayName(plugin, spawn.crop())),
                        Placeholder.parsed("multiplier", String.valueOf(multiplier(spawn))))
                .decoration(TextDecoration.BOLD, false);
    }

    private void playSpawnEffect(World world, Location center, CropRarity rarity) {
        try {
            world.playSound(center, org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                    0.85F, rarity == CropRarity.RAINBOW ? 1.8F : 1.3F);
        } catch (Throwable ignored) {
            // Sound constant renamed on a future release — the visual glow is enough.
        }
    }

    /** RAINBOW only: cycles the glow hue on the owning region thread. */
    private void startShimmer(RareSpawn spawn, Location anchor) {
        if (spawn.traits.stream().noneMatch(CropRarity::animated)) {
            return; // Silver & Gold are static → literally zero ticking cost
        }
        long period = Math.max(1L, plugin.getConfig().getLong("rare-crops.shimmer-interval-ticks", 2L));
        AtomicInteger tick = new AtomicInteger();
        spawn.shimmer = plugin.getSched().runAtFixedRate(plugin, anchor, () -> {
            if (spawn.claimed.get() || !spawn.display.isValid()) {
                cancelShimmer(spawn);
                return;
            }
            Color color = CropRarity.rainbowColor(tick.getAndIncrement());
            spawn.display.setGlowColorOverride(color);
        }, period, period);
    }

    private void cancelShimmer(RareSpawn spawn) {
        TaskHandle handle = spawn.shimmer;
        if (handle != null) {
            spawn.shimmer = null;
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // task already finished
            }
        }
    }

    private void scheduleExpiry(RareSpawn spawn, Location anchor, UUID farmer) {
        // Eternal Bloom keeps the mutation around for extra seconds.
        long seconds = Math.max(1L, plugin.getConfig().getLong("rare-crops.lifetime-seconds", 60L))
                + plugin.getSkillManager().mutationLifetimeBonus(farmer);
        spawn.expiresAt = System.currentTimeMillis() + seconds * 1000L;
        plugin.getSched().runLater(plugin, anchor, () -> {
            if (!spawn.claimed.get() && active.get(spawn.key) == spawn) {
                despawn(spawn.key); // fades away → an ordinary mature crop remains
            }
        }, seconds * 20L);
    }

    // ─── Per-player privacy ───

    /**
     * Hides a mutation from everyone except its owner.
     *
     * <p>Mutations are earned by the farmer whose skills produced them, so they
     * are <b>strictly private</b>: other players never render the ItemDisplay or
     * the hologram, their clicks pass straight through to the crop underneath,
     * and they can never claim the multiplied yield. This removes any chance of
     * one player's Fortune Seeker investment being farmed by a bystander.</p>
     */
    private void applyPrivacy(RareSpawn spawn) {
        if (spawn.owner() == null || !privateMutations()) {
            return; // ownerless mutation (e.g. resumed after restart) stays public
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.getUniqueId().equals(spawn.owner())) {
                hideFrom(online, spawn);
            }
        }
    }

    /** Hides every live mutation that {@code player} does not own (used on join). */
    public void applyPrivacyFor(Player player) {
        if (!privateMutations()) {
            return;
        }
        for (RareSpawn spawn : active.values()) {
            if (!spawn.isOwner(player.getUniqueId())) {
                hideFrom(player, spawn);
            }
        }
    }

    private void hideFrom(Player viewer, RareSpawn spawn) {
        // Entity visibility is per-player state; run it on the viewer's own thread.
        viewer.getScheduler().run(plugin, task -> {
            for (Entity entity : spawn.entities()) {
                try {
                    viewer.hideEntity(plugin, entity);
                } catch (Throwable ignored) {
                    // entity already removed
                }
            }
        }, null);
    }

    public boolean privateMutations() {
        return plugin.getConfig().getBoolean("rare-crops.private-mutations", true);
    }

    // ─── Claiming & removal ───

    /**
     * The mutation at {@code key}, but only when {@code viewer} is allowed to
     * claim it. Returns empty for bystanders so their harvest never multiplies.
     */
    public Optional<RareSpawn> claimableAt(BlockKey key, UUID viewer) {
        return at(key).filter(spawn -> !privateMutations() || spawn.isOwner(viewer));
    }

    /** Atomically claims a mutation so two players can never double-harvest it. */
    public boolean claim(RareSpawn spawn) {
        return spawn.claimed.compareAndSet(false, true);
    }

    /** Removes the mutation's entities. Safe to call from the owning region thread. */
    public void despawn(BlockKey key) {
        RareSpawn spawn = active.remove(key);
        if (spawn == null) {
            return;
        }
        spawn.claimed.set(true);
        cancelShimmer(spawn);
        entityIndex.remove(spawn.display.getUniqueId());
        entityIndex.remove(spawn.hologram.getUniqueId());
        entityIndex.remove(spawn.interaction.getUniqueId());
        removeQuietly(spawn.display);
        removeQuietly(spawn.hologram);
        removeQuietly(spawn.interaction);
    }

    private void removeQuietly(Entity entity) {
        try {
            if (entity != null && entity.isValid()) {
                entity.remove();
            }
        } catch (Throwable ignored) {
            // Entity already gone, or its region is shutting down — non-persistent anyway.
        }
    }

    /**
     * Safety net for the one-minute lifetime.
     *
     * <p>The per-mutation expiry task is scheduled on the region that owns the
     * crop; if that region is unloaded at the critical moment the task can be
     * dropped, leaving a mutation hanging around forever. This sweep runs on a
     * slow cadence and removes anything past its deadline, so an unclaimed
     * mutation <b>always</b> disappears.</p>
     *
     * @return how many stragglers were removed
     */
    public int sweepExpired() {
        long now = System.currentTimeMillis();
        int scheduled = 0;
        for (Map.Entry<BlockKey, RareSpawn> entry : Map.copyOf(active).entrySet()) {
            RareSpawn spawn = entry.getValue();
            if (spawn.expiresAt <= 0L || now < spawn.expiresAt) {
                continue;
            }
            // The sweeper itself runs asynchronously, but entity removal belongs
            // to the region thread that owns the mutation. Never touch Bukkit
            // entities directly from this worker.
            Location location = entry.getKey().toLocation();
            if (location != null) {
                BlockKey key = entry.getKey();
                plugin.getSched().runAt(plugin, location, () -> despawn(key));
                scheduled++;
            }
        }
        return scheduled;
    }

    /** Starts the periodic straggler sweep. */
    public void startExpirySweeper() {
        long seconds = Math.max(5L, plugin.getConfig().getLong("rare-crops.expiry-sweep-seconds", 15L));
        plugin.getSched().runAsyncRepeating(plugin, () -> {
            try {
                sweepExpired();
            } catch (Throwable ignored) {
                // never let the sweeper die
            }
        }, seconds * 1000L, seconds * 1000L);
    }

    /**
     * Removes every mutation created by a weather front (Candy / Radioactive),
     * together with its ItemDisplay, hologram and interaction hitbox.
     *
     * <p>Each despawn runs on the region thread that owns its plot — entity
     * removal must never happen from the bossbar's ticker thread.</p>
     *
     * @return how many weather mutations were removed
     */
    public int despawnWeatherMutations() {
        int removed = 0;
        java.util.Set<CropRarity> stillActive = plugin.getWeatherManager().activeFronts().stream()
                .map(com.farmingsimulator.model.FarmWeather::mutation).collect(java.util.stream.Collectors.toSet());
        for (Map.Entry<BlockKey, RareSpawn> entry : Map.copyOf(active).entrySet()) {
            RareSpawn spawn = entry.getValue();
            if (spawn.rarities().stream().noneMatch(r -> r.weatherOnly() && !stillActive.contains(r))) {
                continue; // ordinary traits live their own life; still-active fronts keep theirs
            }
            Location location = entry.getKey().toLocation();
            if (location != null) {
                BlockKey key = entry.getKey();
                plugin.getSched().runAt(plugin, location, () -> {
                    RareSpawn current = active.get(key);
                    if (current == spawn || current == null) return;
                    current.traits.removeIf(r -> r.weatherOnly() && !stillActive.contains(r));
                    if (current.traits.isEmpty()) despawn(key);
                    else refreshTraits(current);
                });
                removed++;
            }
        }
        return removed;
    }

    /**
     * Wipes every mutation entity left in the world.
     *
     * <p>Mutations spawn non-persistent, so a clean shutdown already removes
     * them — but a crash, a {@code /reload} or a hard kill can strand the
     * display, hologram and hitbox in the chunk file. This runs at startup and
     * clears anything carrying our marker, guaranteeing a server always boots
     * with a clean field.</p>
     *
     * @return how many entities were purged
     */
    public int purgeWorldMutations() {
        // This method is entered on the global region thread. It only snapshots
        // the loaded chunk list here; Chunk#getEntities and entity removal are
        // dispatched to each chunk's owning region below.
        java.util.List<org.bukkit.Chunk> loaded = new java.util.ArrayList<>();
        for (org.bukkit.World world : Bukkit.getWorlds()) {
            java.util.Collections.addAll(loaded, world.getLoadedChunks());
        }
        if (loaded.isEmpty()) {
            return 0;
        }

        java.util.concurrent.atomic.AtomicInteger pending =
                new java.util.concurrent.atomic.AtomicInteger(loaded.size());
        java.util.concurrent.atomic.AtomicInteger removed =
                new java.util.concurrent.atomic.AtomicInteger();

        for (org.bukkit.Chunk chunk : loaded) {
            Location anchor = new Location(chunk.getWorld(),
                    (chunk.getX() << 4) + 8, chunk.getWorld().getMinHeight(),
                    (chunk.getZ() << 4) + 8);
            plugin.getSched().runAt(plugin, anchor, () -> {
                try {
                    // Safe now: this task owns the chunk whose entities it reads.
                    for (Entity entity : chunk.getEntities()) {
                        if (!entity.getPersistentDataContainer()
                                .has(plugin.getKeys().rareMarker(), PersistentDataType.STRING)) {
                            continue;
                        }
                        removeQuietly(entity);
                        removed.incrementAndGet();
                    }
                } catch (Throwable failed) {
                    plugin.getLogger().warning("Could not purge mutation entities in chunk "
                            + chunk.getX() + "," + chunk.getZ() + ": " + failed.getMessage());
                } finally {
                    if (pending.decrementAndGet() == 0 && removed.get() > 0) {
                        plugin.getLogger().info("Purged " + removed.get()
                                + " leftover rare-crop entit(ies) from a previous session.");
                    }
                }
            });
        }
        return loaded.size(); // number of region-safe chunk tasks queued
    }

    /** Clears every live mutation (plugin disable / reload). */
    public void shutdown() {
        for (BlockKey key : Map.copyOf(active).keySet()) {
            despawn(key);
        }
        active.clear();
        entityIndex.clear();
    }

    public java.util.Set<BlockKey> activeKeys() {
        return java.util.Set.copyOf(active.keySet());
    }

    public int activeCount() {
        return active.size();
    }
}
