package com.farmingsimulator.manager;

import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.FarmRules;
import com.farmingsimulator.model.PetMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a glow block looks like in the world: the <b>glow</b> of the block itself and a
 * <b>hologram</b> above it. Two kinds use it:
 *
 * <ul>
 *   <li>a <b>pet crate</b> — glow in the block's own colour, hologram naming the map, the price
 *       and (for map 2) the rebirth it needs;</li>
 *   <li>a <b>machine block</b> (from {@code /machineblock glow <color>}) — glow in the colour the
 *       admin chose, hologram saying right-click to open the Pet Machine.</li>
 * </ul>
 *
 * <ul>
 *   <li>The glow is a {@code BlockDisplay} of the very same block, a hair larger, set to glowing
 *       with a chosen or derived colour, and lifted to a readable brightness if it is nearly black.</li>
 *   <li>Nothing is persistent. A sweep every two seconds checks each block and rebuilds what is
 *       missing (a chunk reload, {@code /kill @e}, a restart), but only once the chunk's entities
 *       are in, so it can never stack a second copy on a late-loading one.</li>
 * </ul>
 */
public class PetCrateVisuals {

    /** What a glow block is for. */
    public enum Kind {
        CRATE,
        MACHINE
    }

    /** One thing to render: where, what for, and (for a machine block) in which colour. */
    private record Target(BlockKey key, Kind kind, PetMap map, Integer color) {
        /** True when the world still has what this target described — the data may have changed while we waited. */
        boolean stillRegistered(PetManager pets) {
            if (kind == Kind.CRATE) {
                return pets.crates().get(key) == map;
            }
            Integer current = pets.machineBlocks().get(key);
            return current != null && color != null && current.equals(color);
        }
    }

    private static final class Visual {
        final BlockDisplay glow;
        final TextDisplay holo;
        final Material material;
        final Kind kind;
        final int glowColor;

        Visual(BlockDisplay glow, TextDisplay holo, Material material, Kind kind, int glowColor) {
            this.glow = glow;
            this.holo = holo;
            this.material = material;
            this.kind = kind;
            this.glowColor = glowColor;
        }

        boolean healthy(Material current, int wantedGlow, boolean needGlow, boolean needHolo) {
            // Exact match: if a hologram should NOT be there (a machine block) but one exists —
            // from an older build — this reports unhealthy so the sweep tears it down.
            return material == current && glowColor == wantedGlow
                    && (!needGlow || (glow != null && glow.isValid()))
                    && (needHolo ? (holo != null && holo.isValid()) : holo == null);
        }
    }

    private final FarmingSimulator plugin;
    private final Map<BlockKey, Visual> visuals = new ConcurrentHashMap<>();
    private final Set<BlockKey> building = ConcurrentHashMap.newKeySet();
    private TaskHandle sweeper;

    public PetCrateVisuals(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    // ─── Lifecycle ───

    public void start() {
        stop();
        sweeper = plugin.getSched().runGlobalFixedRate(plugin, this::sweep, 40L, 40L);
    }

    private void stop() {
        TaskHandle handle = sweeper;
        sweeper = null;
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // already finished
            }
        }
    }

    /** Plugin disable: take every glow block's visuals out of the world. */
    public void shutdown() {
        stop();
        for (BlockKey key : new ArrayList<>(visuals.keySet())) {
            destroy(visuals.remove(key));
        }
    }

    /** True for an entity this class is showing right now, so the stray sweep leaves it alone. */
    public boolean owns(UUID entityId) {
        for (Visual visual : visuals.values()) {
            if ((visual.glow != null && visual.glow.getUniqueId().equals(entityId))
                    || (visual.holo != null && visual.holo.getUniqueId().equals(entityId))) {
                return true;
            }
        }
        return false;
    }

    /** {@code vertical} (the default), {@code center}, {@code horizontal} or {@code fixed}; anything else is vertical. */
    public static Display.Billboard billboard(String name) {
        if (name != null) {
            try {
                return Display.Billboard.valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                // fall through to the default
            }
        }
        return Display.Billboard.VERTICAL;
    }

    /** The live glow block and hologram of a glow block — what a player in the middle of a roll must not see. */
    public List<Entity> entities(BlockKey key) {
        Visual visual = visuals.get(key);
        List<Entity> out = new ArrayList<>(2);
        if (visual != null) {
            if (visual.glow != null && visual.glow.isValid()) {
                out.add(visual.glow);
            }
            if (visual.holo != null && visual.holo.isValid()) {
                out.add(visual.holo);
            }
        }
        return out;
    }

    // ─── Keeping them there ───

    private void sweep() {
        PetManager pets = plugin.getPets();
        if (pets == null || !pets.enabled()) {
            return;
        }
        for (Target target : targets()) {
            Location at = target.key().toLocation();
            if (at != null) {
                plugin.getSched().runAt(plugin, at, () -> ensure(target, false));
            }
        }
        for (BlockKey key : new ArrayList<>(visuals.keySet())) {
            if (!registered(key)) {
                destroy(visuals.remove(key)); // the block was removed — its visuals go with it
            }
        }
    }

    /** Everything that should be rendered right now: every crate, every machine block. */
    private List<Target> targets() {
        PetManager pets = plugin.getPets();
        List<Target> out = new ArrayList<>();
        for (Map.Entry<BlockKey, PetMap> entry : pets.crates().entrySet()) {
            out.add(new Target(entry.getKey(), Kind.CRATE, entry.getValue(), null));
        }
        for (Map.Entry<BlockKey, Integer> entry : pets.machineBlocks().entrySet()) {
            out.add(new Target(entry.getKey(), Kind.MACHINE, null, entry.getValue()));
        }
        return out;
    }

    private boolean registered(BlockKey key) {
        PetManager pets = plugin.getPets();
        return pets.crates().containsKey(key) || pets.machineBlocks().containsKey(key);
    }

    /** Rebuilds a crate's visuals right now — used when a crate is set or changed. */
    public void refresh(BlockKey key, PetMap map) {
        refreshTarget(new Target(key, Kind.CRATE, map, null));
    }

    /** Rebuilds a machine block's visuals right now — used when it is placed or re-glowed. */
    public void refreshMachine(BlockKey key, int color) {
        refreshTarget(new Target(key, Kind.MACHINE, null, color));
    }

    private void refreshTarget(Target target) {
        Location at = target.key().toLocation();
        if (at != null) {
            plugin.getSched().runAt(plugin, at, () -> ensure(target, true));
        }
    }

    public void remove(BlockKey key) {
        destroy(visuals.remove(key));
    }

    private boolean glowOn() {
        return plugin.getConfig().getBoolean("pets.crate.glow", true);
    }

    private boolean holoOn() {
        return plugin.getConfig().getBoolean("pets.crate.hologram", true);
    }

    private void ensure(Target target, boolean force) {
        PetManager pets = plugin.getPets();
        if (pets == null || !target.stillRegistered(pets)) {
            return; // changed since this was queued
        }
        Location at = target.key().toLocation();
        World world = at == null ? null : at.getWorld();
        if (world == null) {
            return;
        }
        int cx = target.key().x() >> 4;
        int cz = target.key().z() >> 4;
        // Never force-load, and never build before the chunk's entities are in.
        if (!world.isChunkLoaded(cx, cz) || !chunkReady(world, cx, cz)) {
            return;
        }
        Block block = world.getBlockAt(target.key().x(), target.key().y(), target.key().z());
        Material material = block.getType();
        if (material.isAir()) {
            destroy(visuals.remove(target.key())); // something removed the block; it stays registered
            return;
        }
        int wantedGlow = glowColor(target, block);
        boolean wantHolo = holoOn() && target.kind() == Kind.CRATE; // machine blocks never carry a hologram
        Visual current = visuals.get(target.key());
        if (!force && current != null && current.healthy(material, wantedGlow, glowOn(), wantHolo)) {
            return;
        }
        if (!building.add(target.key())) {
            return;
        }
        try {
            destroy(visuals.remove(target.key()));
            Visual built = build(target, block, wantedGlow, force);
            if (built != null) {
                visuals.put(target.key(), built);
            }
        } catch (Throwable failed) {
            plugin.getLogger().warning("Glow block visuals failed at " + target.key() + ": " + failed);
        } finally {
            building.remove(target.key());
        }
    }

    private static boolean chunkReady(World world, int cx, int cz) {
        try {
            return world.getChunkAt(cx, cz).isEntitiesLoaded();
        } catch (NoSuchMethodError olderServer) {
            return true;
        }
    }

    // ─── Building ───

    private Visual build(Target target, Block block, int glowRgb, boolean verbose) {
        World world = block.getWorld();
        BlockKey key = target.key();
        BlockDisplay glow = null;
        TextDisplay holo = null;

        // Built independently: one of them failing must never take the other with it,
        // and each failure says exactly why instead of vanishing silently.
        if (glowOn()) {
            try {
                glow = spawnGlow(target, block, glowRgb);
            } catch (Throwable failed) {
                plugin.getLogger().warning("Glow failed at " + key + " (" + target.kind() + "): " + failed);
            }
        }
        if (holoOn() && target.kind() == Kind.CRATE) {
            try {
                holo = spawnHologram(target, block);
            } catch (Throwable failed) {
                plugin.getLogger().warning("Hologram failed at " + key + " (" + target.kind() + "): " + failed);
            }
        }
        if (verbose) {
            plugin.getLogger().info("Glow block at " + key + " [" + target.kind() + "] — glow: "
                    + (glow != null ? "yes" : "NO") + ", hologram: " + (holo != null ? "yes" : "NO"));
        }
        return glow == null && holo == null ? null : new Visual(glow, holo, block.getType(), target.kind(), glowRgb);
    }

    private BlockDisplay spawnGlow(Target target, Block block, int glowRgb) {
        BlockKey key = target.key();
        World world = block.getWorld();
        return world.spawn(new Location(world, key.x(), key.y(), key.z()), BlockDisplay.class, entity -> {
            entity.setBlock(block.getBlockData());
            entity.setPersistent(false);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setViewRange(0.6F);
            // A display stands exactly where the block does, and the light INSIDE an opaque block is 0 — drawn
            // with natural light the glow block was almost black. Force a level so it matches the real block.
            int level = FarmRules.crateBrightness(plugin.getConfig().getInt("pets.crate.brightness", 15));
            if (level >= 0) {
                entity.setBrightness(new Display.Brightness(level, level));
            }
            // A hair larger than the block, so the glow outlines it without z-fighting.
            entity.setTransformation(new Transformation(new Vector3f(-0.003F, -0.003F, -0.003F),
                    new AxisAngle4f(0, 0, 0, 1), new Vector3f(1.006F, 1.006F, 1.006F), new AxisAngle4f(0, 0, 0, 1)));
            entity.setGlowing(true);
            entity.setGlowColorOverride(Color.fromRGB(glowRgb));
            stamp(entity, key, target.kind());
        });
    }

    private TextDisplay spawnHologram(Target target, Block block) {
        BlockKey key = target.key();
        World world = block.getWorld();
        double height = plugin.getConfig().getDouble("pets.crate.hologram-height", 1.75D);
        float scale = (float) plugin.getConfig().getDouble("pets.crate.hologram-scale", 1.0D);
        Component text = hologram(target);
        // VERTICAL turns to face you sideways but never tilts, so the lettering stays upright however you look.
        Display.Billboard billboard = billboard(plugin.getConfig().getString("pets.crate.hologram-billboard", "vertical"));
        return world.spawn(new Location(world, key.x() + 0.5D, key.y() + height, key.z() + 0.5D), TextDisplay.class,
                entity -> {
                    entity.text(text);
                    entity.setBillboard(billboard);
                    entity.setPersistent(false);
                    entity.setShadowed(true);
                    entity.setDefaultBackground(false);
                    entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                    entity.setSeeThrough(false);
                    entity.setViewRange(0.5F);
                    entity.setLineWidth(300);
                    entity.setBrightness(new Display.Brightness(15, 15));
                    entity.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(0, 0, 0, 1),
                            new Vector3f(scale, scale, scale), new AxisAngle4f(0, 0, 0, 1)));
                    stamp(entity, key, target.kind());
                });
    }

    /**
     * A crate glows in its own colour (lifted if too dark, or whatever {@code glow-color} forces);
     * a machine block glows in the colour it was stamped with — lifted too, so a dark choice is still visible.
     */
    private int glowColor(Target target, Block block) {
        if (target.kind() == Kind.MACHINE) {
            return FarmRules.visibleGlow(target.color(), 110.0D);
        }
        PetMap map = target.map();
        int forced = FarmRules.parseHex(plugin.getConfig().getString("pets.maps." + map.key() + ".glow-color", ""));
        if (forced >= 0) {
            return forced;
        }
        int fallback = map == PetMap.MAP1 ? 0x8CEE4F : 0xC084FC;
        try {
            return FarmRules.glowFor(block.getBlockData().getMapColor().asRGB(), fallback);
        } catch (Throwable noMapColor) {
            return fallback;
        }
    }

    private Component hologram(Target target) {
        LanguageManager lang = plugin.getLanguageManager();
        if (target.kind() == Kind.MACHINE) {
            List<Component> lines = lang.parseItemList("pets.machine-holo");
            if (lines.isEmpty()) {
                // An empty list would spawn an invisible hologram — say so, and show something anyway.
                plugin.getLogger().warning("pets.machine-holo is empty in language.yml — using built-in text");
                lines = List.of(Component.text("Pet Machine"), Component.text("Right-click to fuse"));
            }
            return Component.join(JoinConfiguration.newlines(), lines);
        }
        PetManager pets = plugin.getPets();
        PetMap map = target.map();
        int required = pets.requiredRebirths(map);
        TagResolver[] tags = {
                Placeholder.parsed("map", lang.raw("pets.maps." + map.key())),
                Placeholder.parsed("cost", String.valueOf(pets.cost(map))),
                Placeholder.parsed("required", String.valueOf(required))
        };
        List<Component> lines = new ArrayList<>(lang.parseItemList("pets.crate-holo", tags));
        if (required > 0) {
            lines.add(3, lang.parseItem("pets.crate-holo-rebirth", tags)); // right under the price
        }
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    private void stamp(Entity entity, BlockKey key, Kind kind) {
        entity.getPersistentDataContainer().set(plugin.getKeys().petEntity(), PersistentDataType.BYTE, (byte) 1);
        entity.getPersistentDataContainer().set(plugin.getKeys().petOwner(), PersistentDataType.STRING,
                (kind == Kind.CRATE ? "crate:" : "machine:") + key);
    }

    private static void destroy(Visual visual) {
        if (visual == null) {
            return;
        }
        for (Entity entity : new Entity[] {visual.glow, visual.holo}) {
            if (entity != null) {
                try {
                    entity.remove();
                } catch (Throwable ignored) {
                    // already gone
                }
            }
        }
    }
}
