package com.farmingsimulator.manager;

import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetFollow;
import com.farmingsimulator.model.PetMap;
import com.farmingsimulator.model.PetRarity;
import com.farmingsimulator.model.PetRules;
import com.farmingsimulator.model.PetTier;
import com.farmingsimulator.model.PetType;
import com.farmingsimulator.model.PlayerPets;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.Progression;
import com.farmingsimulator.util.PetItems;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.ArrayList;

/**
 * Opens a pet crate as a short cutscene.
 *
 * <p>The farmer is charged and the pet is granted the instant the roll starts, so a
 * disconnect or crash mid-animation can never cost them the pet or the coins — the
 * cutscene afterwards is only the presentation:</p>
 * <ol>
 *   <li>the player is put in spectator mode, looking through an invisible armour stand
 *       that stands exactly where their eyes were — their view is <b>locked</b>, the
 *       mouse cannot turn it;</li>
 *   <li>a strip of pet heads slides across the screen and slows down, quartic
 *       ease-out, until the winning head stops dead in the middle;</li>
 *   <li>everything is removed, the original game mode is restored and the player is
 *       put back where they stood.</li>
 * </ol>
 *
 * <p>Every entity of the cutscene is hidden from everybody but the roller, is not
 * persistent and carries the pet marker. The original game mode is also written
 * onto the player, so even a server crash mid-roll is repaired at their next login.</p>
 */
public class PetRollManager {

    /** Heads that exist at once. Entries recycle from the left edge to the right as the strip slides. */
    private static final int WINDOW = 11;
    private static final int HALF = WINDOW / 2;
    /** Eye height of a standard armour stand: the camera sits this far above its feet. */
    private static final double EYE = 1.68D;
    private static final long STEP = 2L;
    private static final int START_DELAY = 6;
    private static final int HOLD = 50;

    private static final class Roll {
        final UUID player;
        final PetMap map;
        final PetRules.RollResult result;
        final OwnedPet pet;
        List<OwnedPet> rewards = List.of();
        final int target;
        final int seed;
        final ItemDisplay[] reel = new ItemDisplay[WINDOW];
        final int[] shown = new int[WINDOW];
        GameMode original;
        Location origin;
        ArmorStand camera;
        /** The crate block the player opened (null if started by other means), and what it really is. */
        BlockKey crate;
        BlockData crateData;
        /** Crate glow / hologram entities hidden from THIS player, by id — to be shown again at the end. */
        final Map<UUID, Entity> hidden = new java.util.LinkedHashMap<>();
        TextDisplay pointer;
        TextDisplay banner;
        TextDisplay label;
        TaskHandle task;
        int tick;
        int lastCrossed = -1;
        boolean revealed;
        volatile boolean finished;

        Roll(UUID player, PetMap map, PetRules.RollResult result, OwnedPet pet, int target, int seed) {
            this.player = player;
            this.map = map;
            this.result = result;
            this.pet = pet;
            this.target = target;
            this.seed = seed;
            java.util.Arrays.fill(shown, Integer.MIN_VALUE);
        }
    }

    private final FarmingSimulator plugin;
    private final Map<UUID, Roll> active = new ConcurrentHashMap<>();

    public PetRollManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    public boolean isRolling(UUID player) {
        return active.containsKey(player);
    }

    /** True for an entity this manager is showing right now (so a stray sweep leaves it alone). */
    public boolean owns(UUID entityId) {
        for (Roll roll : active.values()) {
            if (roll.camera != null && roll.camera.getUniqueId().equals(entityId)) {
                return true;
            }
            for (ItemDisplay display : roll.reel) {
                if (display != null && display.getUniqueId().equals(entityId)) {
                    return true;
                }
            }
            for (TextDisplay text : new TextDisplay[] {roll.pointer, roll.banner, roll.label}) {
                if (text != null && text.getUniqueId().equals(entityId)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ─── Starting a roll ───

    /** Validates, charges, rolls and grants — then plays the cutscene. Runs on the player's own thread. */
    public void start(Player player, PetMap map) {
        start(player, map, null);
    }

    /**
     * @param crate the crate block the player opened. While the reel spins it is hidden from this player only,
     *              so it cannot stand in front of the animation; everyone else keeps seeing it.
     */
    public void start(Player player, PetMap map, BlockKey crate) {
        start(player, map, crate, 1);
    }

    public void start(Player player, PetMap map, BlockKey crate, int requested) {
        int amount = Math.max(1, Math.min(3, requested));
        LanguageManager lang = plugin.getLanguageManager();
        PetManager pets = plugin.getPets();
        UUID id = player.getUniqueId();
        if (!pets.enabled()) {
            return;
        }
        if (active.containsKey(id)) {
            lang.send(player, "pets.roll-busy");
            return;
        }

        PlayerProfile profile = plugin.getSkillManager().profile(id);
        int required = pets.requiredRebirths(map);
        if (profile.rebirths() < required) {
            lang.send(player, "pets.roll-need-rebirth",
                    Placeholder.parsed("required", String.valueOf(required)),
                    Placeholder.parsed("rebirths", String.valueOf(profile.rebirths())));
            SoundUtil.play(player, plugin, lang, "error");
            return;
        }
        PlayerPets owned = pets.pets(id);
        if (owned.size() + amount > PetRules.MAX_PETS) {
            lang.send(player, "pets.roll-full", Placeholder.parsed("max", String.valueOf(PetRules.MAX_PETS)));
            return;
        }
        long fullCost = (long) pets.cost(map) * amount;
        if (fullCost > Integer.MAX_VALUE || !profile.trySpend((int) fullCost)) {
            lang.send(player, "pets.roll-too-poor", Placeholder.parsed("cost", String.valueOf(fullCost)),
                    Placeholder.parsed("coins", String.valueOf(profile.coins())));
            return;
        }
        List<OwnedPet> rewards = new ArrayList<>();
        PetRules.RollResult firstResult = null;
        int oldPity = owned.pity(map);
        int oldRolls = owned.rolls();
        for (int i = 0; i < amount; i++) {
            boolean forced = PetRules.pityApplies(owned.pity(map), pets.pityThreshold());
            var result = PetRules.roll(map, ThreadLocalRandom.current(), pets.weight(PetRarity.NORMAL),
                    pets.weight(PetRarity.RARE), pets.weight(PetRarity.LEGENDARY),
                    pets.goldenChance(), pets.rainbowChance(), forced);
            OwnedPet pet = pets.grant(id, result.type(), result.tier());
            if (pet == null) { // storage filled mid-batch: refund everything, change nothing
                for (OwnedPet granted : rewards) owned.remove(granted.id());
                owned.restoreRollCounters(map, oldPity, oldRolls);
                profile.refundCoins((int) fullCost);
                lang.send(player, "pets.roll-full", Placeholder.parsed("max", String.valueOf(PetRules.MAX_PETS)));
                return;
            }
            rewards.add(pet);
            if (firstResult == null) firstResult = result;
            if (pet.type().rarity() == PetRarity.LEGENDARY) owned.resetPity(map); else owned.addPity(map);
            owned.countRoll();
        }
        plugin.getSched().runAsync(plugin, () -> { pets.save(); plugin.getSkillManager().save(); });
        var boards = plugin.getLeaderboardManager();
        if (boards != null) boards.contentChanged();
        begin(player, map, firstResult, rewards.get(0), crate, rewards);
    }

    private void begin(Player player, PetMap map, PetRules.RollResult result, OwnedPet pet, BlockKey crate, List<OwnedPet> rewards) {
        UUID id = player.getUniqueId();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Roll roll = new Roll(id, map, result, pet, 34 + random.nextInt(8), random.nextInt());
        roll.crate = crate;
        roll.rewards = List.copyOf(rewards);
        active.put(id, roll);
        try {
            roll.original = player.getGameMode();
            player.getPersistentDataContainer().set(plugin.getKeys().petRollGamemode(),
                    PersistentDataType.STRING, roll.original.name());
            roll.origin = player.getLocation().clone();
            plugin.getPets().stopFollowing(id); // the pets step aside for the cutscene

            World world = roll.origin.getWorld();
            Location cameraAt = roll.origin.clone();
            cameraAt.setPitch(0.0F);
            roll.camera = world.spawn(cameraAt, ArmorStand.class, stand -> {
                stand.setInvisible(true);
                stand.setGravity(false);
                stand.setInvulnerable(true);
                stand.setSilent(true);
                stand.setBasePlate(false);
                stand.setArms(false);
                stand.setPersistent(false);
                stand.setVisibleByDefault(false);
                stamp(stand, id);
            });
            player.showEntity(plugin, roll.camera);

            // The reel hangs in front of the camera, at eye height.
            double yaw = Math.toRadians(cameraAt.getYaw());
            double distance = plugin.getConfig().getDouble("pets.roll.distance", 2.4D);
            // The camera is the stand's EYE, not its feet. Anchoring at the real eye height puts the strip dead
            // centre; the old fixed 1.68 only matched when the client agreed with it, and the strip sat low.
            double eye = roll.camera != null ? roll.camera.getEyeHeight() : EYE;
            Location anchor = cameraAt.clone().add(-Math.sin(yaw) * distance,
                    eye + plugin.getConfig().getDouble("pets.roll.vertical-offset", 0.0D),
                    Math.cos(yaw) * distance);

            for (int i = 0; i < WINDOW; i++) {
                roll.reel[i] = spawnHead(world, anchor, player, id);
            }
            LanguageManager lang = plugin.getLanguageManager();
            roll.pointer = spawnText(world, anchor, player, id, lang.parseItem("pets.roll-pointer"), (float) rollDouble("pointer-height", 0.66D), 1.8F);
            roll.banner = spawnText(world, anchor, player, id, lang.parseItem("pets.roll-banner",
                    Placeholder.parsed("map", lang.raw("pets.maps." + map.key()))), (float) rollDouble("banner-height", 1.15D), 1.25F);
            roll.label = spawnText(world, anchor, player, id, Component.empty(), (float) rollDouble("label-height", -0.85D), 1.3F);
            // The roll belongs to the roller alone. Every entity is spawned with setVisibleByDefault(false)
            // and shown to them; this hides each one from everyone else as well, so no client can be
            // shown it by accident (a build that ignored the default flag would leak the whole reel).
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (!other.getUniqueId().equals(id)) {
                    hideRollFrom(other, roll);
                }
            }

            player.setGameMode(GameMode.SPECTATOR);
            lang.send(player, "pets.roll-skip-hint");
            hideCrate(player, roll);
            updateReel(roll, 0.0D, true);
            roll.task = plugin.getSched().runAtFixedRateFor(plugin, player, () -> step(player, roll), STEP, STEP);
        } catch (Throwable failed) {
            plugin.getLogger().log(Level.WARNING, "Pet roll cutscene failed — the pet was still granted", failed);
            finish(player, roll);
        }
    }

    // ─── The animation ───

    private void step(Player player, Roll roll) {
        if (roll.finished) {
            return;
        }
        if (!player.isOnline()) {
            finish(player, roll);
            return;
        }
        roll.tick += (int) STEP;
        if (roll.tick % 10 == 0) {
            hideCrate(player, roll); // keep it hidden: a rebuilt glow or a block update would bring it back
        }
        if (roll.tick == STEP) {
            // One tick after the camera exists on the client: look through it.
            try {
                player.setSpectatorTarget(roll.camera);
            } catch (Throwable ignored) {
                // the strip still plays; only the view lock is lost
            }
        }
        int total = Math.max(40, plugin.getConfig().getInt("pets.roll.duration-ticks", 160));
        double t = Math.max(0.0D, Math.min(1.0D, (roll.tick - START_DELAY) / (double) total));
        double eased = PetRules.reelProgress(t); // quartic: fast at first, then a long, slow settle
        double offset = roll.target * eased;
        if (!roll.revealed) updateReel(roll, offset, false);

        int crossed = (int) Math.floor(offset + 0.5D);
        if (crossed != roll.lastCrossed && t < 1.0D) {
            roll.lastCrossed = crossed;
            SoundUtil.play(player, plugin, plugin.getLanguageManager(), "pet-roll-tick");
        }
        if (t >= 1.0D && !roll.revealed) {
            reveal(player, roll);
        }
        if (roll.tick >= START_DELAY + total + HOLD || roll.tick > 800) {
            finish(player, roll);
        }
    }

    /** Lays out the strip for a scroll position measured in entries; heads near the middle grow slightly. */
    private void updateReel(Roll roll, double offset, boolean snap) {
        double spacing = plugin.getConfig().getDouble("pets.roll.spacing", 0.8D);
        float scale = (float) plugin.getConfig().getDouble("pets.roll.scale", 1.15D);
        int base = (int) Math.floor(offset) - HALF;
        for (int k = 0; k < WINDOW; k++) {
            int entry = base + k;
            int slot = Math.floorMod(entry, WINDOW);
            ItemDisplay display = roll.reel[slot];
            if (display == null || !display.isValid()) {
                continue;
            }
            boolean jump = snap || roll.shown[slot] != entry;
            if (roll.shown[slot] != entry) {
                roll.shown[slot] = entry;
                display.setItemStack(PetItems.head(plugin.getPets().texture(typeAt(roll, entry))));
            }
            double x = (entry - offset) * spacing;
            float focus = (float) (1.0D + 0.35D * Math.max(0.0D, 1.0D - Math.abs(x) / spacing));
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(jump ? 0 : (int) STEP); // a recycled head must jump, not fly across
            display.setTransformation(headTransform((float) x, (float) rollDouble("head-height", 0.0D), scale * focus));
        }
    }

    /** What an entry of the strip shows: the winner at the target, a stable pseudo-random pet elsewhere. */
    private static PetType typeAt(Roll roll, int entry) {
        if (entry == roll.target) {
            return roll.result.type();
        }
        List<PetType> pool = PetType.of(roll.map);
        int hash = entry * 0x9E3779B1 ^ roll.seed;
        hash ^= hash >>> 15;
        return pool.get(Math.floorMod(hash, pool.size()));
    }

    private void reveal(Player player, Roll roll) {
        if (roll.revealed) return;
        roll.revealed = true;
        var pets = plugin.getPets();
        var lang = plugin.getLanguageManager();
        int firstSlot = Math.floorMod(roll.target, WINDOW);
        java.util.Set<Integer> kept = new java.util.HashSet<>();
        List<Component> names = new ArrayList<>();
        for (int i = 0; i < roll.rewards.size(); i++) {
            OwnedPet pet = roll.rewards.get(i);
            int slot = Math.floorMod(firstSlot + i, WINDOW);
            kept.add(slot);
            ItemDisplay head = roll.reel[slot];
            if (head != null && head.isValid()) {
                head.setItemStack(PetItems.head(pets.texture(pet.type())));
                head.setGlowing(true);
                head.setGlowColorOverride(pet.tier().animated() ? Color.fromRGB(0xFF, 0x4F, 0xD8) : Color.fromRGB(pet.tier().glowRgb()));
                head.setInterpolationDelay(0);
                head.setInterpolationDuration(8);
                float x = (float) ((i - (roll.rewards.size() - 1) / 2.0D) * 1.1D);
                head.setTransformation(headTransform(x, (float) rollDouble("head-height", 0.0D),
                        (float) plugin.getConfig().getDouble("pets.roll.scale", 1.15D) * (roll.rewards.size() == 1 ? 1.75F : 1.25F)));
            }
            Component name = pets.displayName(pet);
            names.add(name);
            TagResolver[] tags = {
                    Placeholder.component("pet", name), Placeholder.component("rarity", pets.rarityLabel(pet.type().rarity())),
                    Placeholder.component("tier", pets.tierLabel(pet.tier())),
                    Placeholder.parsed("multiplier", Progression.format(pets.petMultiplier(pet))),
                    Placeholder.parsed("value", String.valueOf(pets.sellValue(pet))),
                    Placeholder.parsed("count", String.valueOf(pets.pets(roll.player).size())),
                    Placeholder.parsed("max", String.valueOf(PetRules.MAX_PETS))
            };
            lang.send(player, "pets.roll-result", tags);
            if (i == 0) lang.title(player, "pets.roll-title-" + pet.type().rarity().key(), "pets.roll-subtitle", tags);
            SoundUtil.play(player, plugin, lang, "pet-roll-" + pet.type().rarity().key());
            if ((pet.type().rarity() == PetRarity.LEGENDARY || pet.tier() == PetTier.RAINBOW)
                    && plugin.getConfig().getBoolean("pets.roll.broadcast-legendary", true)) {
                for (Player online : Bukkit.getOnlinePlayers()) if (!online.getUniqueId().equals(roll.player)) {
                    lang.send(online, "pets.roll-broadcast", Placeholder.parsed("player", player.getName()), Placeholder.component("pet", name));
                }
            }
        }
        for (int i = 0; i < WINDOW; i++) if (!kept.contains(i)) discard(roll.reel[i]);
        if (roll.label != null && roll.label.isValid()) roll.label.text(Component.join(
                net.kyori.adventure.text.JoinConfiguration.separator(Component.text(" + ")), names));
    }

    /**
     * Shift skips only the presentation. Pets were granted and charged before the
     * cutscene, so skipping never rerolls or charges again.
     */
    public void skip(Player player) {
        Roll roll = active.get(player.getUniqueId());
        if (roll == null || roll.finished) return;
        reveal(player, roll);
        finish(player, roll);
    }

    // ─── The crate while the reel spins ───

    /**
     * Hides the crate the player opened — the block itself, its glow and its hologram — from THAT player only.
     *
     * <p>The reel hangs two blocks in front of the camera, which is almost always where the crate is, so the block
     * and its lettering stood in front of the animation. The block is hidden with a client-side fake air block, the
     * glow and hologram with {@code hideEntity}; nothing changes in the world, so everybody else still sees (and can
     * still use) the crate. Called again every half second, because a rebuilt glow or a block update would
     * otherwise bring it back.</p>
     */
    private void hideCrate(Player player, Roll roll) {
        if (roll.crate == null) {
            return;
        }
        try {
            Location at = roll.crate.toLocation();
            if (at != null && at.getWorld() != null && at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                if (roll.crateData == null) {
                    roll.crateData = at.getBlock().getBlockData(); // the real block, before any fake is sent
                }
                player.sendBlockChange(at, Material.AIR.createBlockData());
            }
            PetCrateVisuals visuals = plugin.getPetCrates();
            if (visuals != null) {
                for (Entity entity : visuals.entities(roll.crate)) {
                    if (roll.hidden.putIfAbsent(entity.getUniqueId(), entity) == null) {
                        player.hideEntity(plugin, entity);
                    }
                }
            }
        } catch (Throwable cosmetic) {
            // hiding is cosmetic: the roll itself must never fail because of it
        }
    }

    /** Puts the crate back on this player's screen: the real block, and its glow and hologram. */
    private void restoreCrate(Player player, Roll roll) {
        if (roll.crate == null) {
            return;
        }
        try {
            Location at = roll.crate.toLocation();
            if (at != null && at.getWorld() != null) {
                boolean loaded = at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4);
                BlockData real = loaded ? at.getBlock().getBlockData() : roll.crateData;
                if (real != null) {
                    player.sendBlockChange(at, real); // the server's truth, in case it changed meanwhile
                }
            }
        } catch (Throwable cosmetic) {
            // nothing more to do — the next block update on that spot corrects it
        }
        for (Entity entity : roll.hidden.values()) {
            try {
                if (entity.isValid()) {
                    player.showEntity(plugin, entity);
                }
            } catch (Throwable cosmetic) {
                // already removed
            }
        }
        roll.hidden.clear();
    }

    // ─── Ending ───

    /** Ends the cutscene right now — also used when the player leaves mid-roll. */
    public void abort(Player player) {
        Roll roll = active.get(player.getUniqueId());
        if (roll != null) {
            finish(player, roll);
        }
    }

    private void finish(Player player, Roll roll) {
        if (roll.finished) {
            return;
        }
        roll.finished = true;
        active.remove(roll.player);
        cancel(roll.task);
        for (ItemDisplay display : roll.reel) {
            discard(display);
        }
        discard(roll.pointer);
        discard(roll.banner);
        discard(roll.label);
        discard(roll.camera);

        if (player != null && player.isOnline()) {
            restoreCrate(player, roll);
            try {
                player.setSpectatorTarget(null);
            } catch (Throwable ignored) {
                // not spectating
            }
            if (roll.original != null) {
                try {
                    player.setGameMode(roll.original);
                } catch (Throwable ignored) {
                    // the next login repairs it from the stored marker
                }
            }
            // A spectator camera carries the player with it; set them back exactly where they stood.
            if (roll.origin != null && roll.origin.getWorld() != null
                    && roll.origin.getWorld().equals(player.getWorld())
                    && player.getLocation().distanceSquared(roll.origin) > 0.01D) {
                player.teleportAsync(roll.origin);
            }
            player.getPersistentDataContainer().remove(plugin.getKeys().petRollGamemode());
            Location at = roll.origin != null ? roll.origin : player.getLocation();
            plugin.getSched().runLater(plugin, at, () -> {
                if (player.isOnline()) {
                    plugin.getPets().startFollowing(player);
                }
            }, 5L);
        }
    }

    /** Plugin disable: no player may stay in spectator mode. */
    public void shutdown() {
        for (Roll roll : active.values()) {
            try {
                finish(Bukkit.getPlayer(roll.player), roll);
            } catch (Throwable ignored) {
                // shutting down
            }
        }
        active.clear();
    }

    // ─── Entity helpers ───

    /** A roll setting: {@code pets.roll.<key>} — the panel's geometry, tunable without a rebuild. */
    private double rollDouble(String key, double fallback) {
        return plugin.getConfig().getDouble("pets.roll." + key, fallback);
    }

    /** Every entity this roll shows. */
    private List<Entity> rollEntities(Roll roll) {
        List<Entity> out = new ArrayList<>(WINDOW + 4);
        if (roll.camera != null) {
            out.add(roll.camera);
        }
        for (ItemDisplay display : roll.reel) {
            if (display != null) {
                out.add(display);
            }
        }
        for (TextDisplay text : new TextDisplay[] {roll.pointer, roll.banner, roll.label}) {
            if (text != null) {
                out.add(text);
            }
        }
        return out;
    }

    /** Hides a whole roll from one player — the roller never sees these; nobody else ever does. */
    private void hideRollFrom(Player viewer, Roll roll) {
        for (Entity entity : rollEntities(roll)) {
            try {
                viewer.hideEntity(plugin, entity);
            } catch (Throwable ignored) {
                // not tracked by that client yet
            }
        }
    }

    private ItemDisplay spawnHead(World world, Location anchor, Player viewer, UUID owner) {
        ItemDisplay display = world.spawn(anchor, ItemDisplay.class, entity -> {
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.HEAD);
            entity.setBillboard(Display.Billboard.CENTER); // always faces the camera
            entity.setPersistent(false);
            entity.setVisibleByDefault(false);
            entity.setViewRange(0.4F);
            entity.setBrightness(new Display.Brightness(15, 15)); // lit even in a cave
            entity.setInterpolationDelay(0);
            entity.setInterpolationDuration(0);
            stamp(entity, owner);
        });
        viewer.showEntity(plugin, display);
        return display;
    }

    private TextDisplay spawnText(World world, Location anchor, Player viewer, UUID owner,
                                  Component text, float height, float scale) {
        TextDisplay display = world.spawn(anchor, TextDisplay.class, entity -> {
            entity.text(text);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setPersistent(false);
            entity.setVisibleByDefault(false);
            entity.setViewRange(0.4F);
            entity.setShadowed(true);
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            entity.setBrightness(new Display.Brightness(15, 15));
            entity.setTransformation(transform(0.0F, height, scale));
            stamp(entity, owner);
        });
        viewer.showEntity(plugin, display);
        return display;
    }

    private void stamp(Entity entity, UUID owner) {
        entity.getPersistentDataContainer().set(plugin.getKeys().petEntity(), PersistentDataType.BYTE, (byte) 1);
        entity.getPersistentDataContainer().set(plugin.getKeys().petOwner(), PersistentDataType.STRING, owner.toString());
    }

    /**
     * A reel head's pose: where it sits across the screen, how big, and — in the left rotation — a turn about the
     * vertical axis that puts its FACE toward the viewer.
     *
     * <p>The head is a billboard, so the client aims the display's local +Z at the player. The face is on the
     * opposite side, so without this turn the player looked at the back of every head. The turn lives in the
     * transformation (not the entity's yaw), so it is part of what the client already interpolates.</p>
     */
    private Transformation headTransform(float x, float y, float scale) {
        float turn = (float) PetFollow.faceTurn(plugin.getConfig().getDouble("pets.roll.face-yaw", 180.0D));
        return new Transformation(new Vector3f(x, y, 0.0F), new AxisAngle4f(turn, 0.0F, 1.0F, 0.0F),
                new Vector3f(scale, scale, scale), new AxisAngle4f(0, 0, 0, 1));
    }

    private static Transformation transform(float x, float y, float scale) {
        return new Transformation(new Vector3f(x, y, 0.0F), new AxisAngle4f(0, 0, 0, 1),
                new Vector3f(scale, scale, scale), new AxisAngle4f(0, 0, 0, 1));
    }

    private static void discard(Entity entity) {
        if (entity != null) {
            try {
                entity.remove();
            } catch (Throwable ignored) {
                // already gone
            }
        }
    }

    private static void cancel(TaskHandle handle) {
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // already finished
            }
        }
    }
}
