package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.hook.WorldGuardHook;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.model.FarmBlockData;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Per-world protection, void-boundary guard, and vertical farmland PvP zoning.
 *
 * <h3>1. Map Boundary Guard (Zero-Lag Column Check)</h3>
 * <p>Players cannot leave the built map into empty void columns. As long as a
 * column {@code (x, z)} has at least one non-air block anywhere from
 * {@code minHeight} to {@code maxHeight}, players may freely move through that
 * column at any altitude {@code Y}. Results are cached per column and
 * invalidated on block place/break, using heightmap fast-paths so movement
 * checks cost O(1).</p>
 *
 * <h3>2. Vertical Farmland PvP with Ceiling Occlusion</h3>
 * <p>Standing above smart farmland enables PvP at any height — <b>until</b> a
 * blocking block (roof, platform, bridge) sits between the soil and the
 * player's feet. Below the blocker PvP remains active; above the blocker PvP is
 * cut off.</p>
 */
public class ZoneService {

    /** Column cache key for void-border checks. */
    private record ColumnPos(String world, int x, int z) {
    }

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    /** Lower-cased names of worlds where building is locked. */
    private final Set<String> lockedWorlds = ConcurrentHashMap.newKeySet();

    /** Cached column occupancy: true = at least one block exists in [minY..maxY]. */
    private final Map<ColumnPos, Boolean> columnOccupancyCache = new ConcurrentHashMap<>();

    public ZoneService(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("worlds.json");
    }

    // ─── Map boundary guard (void border) ───

    public boolean voidBorderEnabled() {
        return plugin.getConfig().getBoolean("protection.void-border.enabled", true);
    }

    /** OP or {@code farm.bypass} (or admin) can cross into empty columns freely. */
    public boolean canBypassVoidBorder(Player player) {
        return player.isOp()
                || player.hasPermission("farm.bypass")
                || player.hasPermission("farmingsimulator.admin");
    }

    /** Invalidates the cached occupancy for a column when blocks change. */
    public void invalidateColumn(World world, int x, int z) {
        if (world != null) {
            columnOccupancyCache.remove(new ColumnPos(world.getName(), x, z));
        }
    }

    public void clearColumnCache() {
        columnOccupancyCache.clear();
    }

    /** Diagnostics for /farmmem. */
    public int columnCacheSize() {
        return columnOccupancyCache.size();
    }

    /**
     * Returns {@code true} if the column {@code (x, z)} in {@code world} has at
     * least one non-air block between {@code minHeight} and {@code maxHeight}.
     *
     * <p>Zero-lag design:
     * <ol>
     *   <li>Checks the O(1) concurrent column cache first.</li>
     *   <li>Queries Paper's chunk heightmap via {@code getHighestBlockYAt(x, z)}
     *       which is maintained in memory by the server.</li>
     *   <li>Verifies the block at that height (and {@code minHeight} edge case)
     *       without scanning the column when the heightmap already proves a
     *       block exists.</li>
     * </ol>
     */
    public boolean hasBlockInColumn(World world, int x, int z) {
        if (world == null) {
            return true;
        }
        // Never force-load unloaded chunks on movement; treat unloaded void as blocked.
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return false;
        }
        ColumnPos key = new ColumnPos(world.getName(), x, z);
        Boolean cached = columnOccupancyCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean occupied = computeColumnOccupied(world, x, z);
        // Hard cap: one entry per walked column. At 8192 entries the cache is
        // ~300 KB instead of the 2.5 MB the old 65536 cap allowed.
        if (columnOccupancyCache.size() > 8_192) {
            columnOccupancyCache.clear();
        }
        columnOccupancyCache.put(key, occupied);
        return occupied;
    }

    private boolean computeColumnOccupied(World world, int x, int z) {
        int minY = world.getMinHeight();
        int highestY = world.getHighestBlockYAt(x, z);
        if (highestY > minY) {
            Material top = world.getBlockAt(x, highestY, z).getType();
            if (!top.isAir()) {
                return true;
            }
        }
        if (highestY >= minY) {
            Material atMin = world.getBlockAt(x, minY, z).getType();
            if (!atMin.isAir()) {
                return true;
            }
        }
        // Fallback scan only when heightmap reported minY (rare, e.g. non-motion-blocking blocks).
        int maxY = world.getMaxHeight() - 1;
        for (int y = minY; y <= maxY; y++) {
            if (!world.getBlockAt(x, y, z).getType().isAir()) {
                return true;
            }
        }
        return false;
    }

    // ─── Per-world build lock ───

    /** @return true when building is locked in this world. */
    public boolean isLocked(String worldName) {
        return worldName != null && lockedWorlds.contains(worldName.toLowerCase(Locale.ROOT));
    }

    public boolean isLocked(Location location) {
        return location != null && location.getWorld() != null && isLocked(location.getWorld().getName());
    }

    /**
     * Turns the build lock on or off for a world.
     *
     * @return true when the state actually changed
     */
    public boolean setLocked(String worldName, boolean locked) {
        String key = worldName.toLowerCase(Locale.ROOT);
        boolean changed = locked ? lockedWorlds.add(key) : lockedWorlds.remove(key);
        if (changed) {
            plugin.getSched().runAsync(plugin, this::save);
        }
        return changed;
    }

    public List<String> lockedWorlds() {
        return new ArrayList<>(lockedWorlds);
    }

    // ─── PvP toggle ───

    public boolean pvpZonesEnabled() {
        return plugin.getConfig().getBoolean("protection.pvp.enabled", true);
    }

    // ─── Soil lookups with vertical ceiling occlusion ───

    /**
     * Finds the active smart soil governing {@code player}.
     *
     * <p>The player may be any number of blocks above the soil, provided there
     * is an <b>unobstructed vertical line</b> from the soil to the player's
     * feet. If a solid/ceiling block sits in between, the space above that
     * blocker is cut off from the farmland's PvP zone while the space below it
     * remains active.</p>
     */
    public Optional<FarmBlockData> soilUnder(Player player) {
        return soilUnderAt(player.getLocation());
    }

    /**
     * Evaluates whether {@code loc} sits in an unobstructed vertical column
     * above registered smart soil.
     */
    public Optional<FarmBlockData> soilUnderAt(Location loc) {
        if (loc == null) {
            return Optional.empty();
        }
        World world = loc.getWorld();
        if (world == null) {
            return Optional.empty();
        }
        int x = loc.getBlockX();
        int z = loc.getBlockZ();
        int feetY = loc.getBlockY();

        Optional<FarmBlockData> candidate = plugin.getFarmManager()
                .highestSoilBelow(world.getName(), x, feetY, z);
        if (candidate.isEmpty()) {
            return Optional.empty();
        }
        FarmBlockData soil = candidate.get();
        int soilY = soil.key().y();

        // Check every block strictly above the soil up to the player's feet.
        for (int y = soilY + 1; y <= feetY; y++) {
            Block between = world.getBlockAt(x, y, z);
            if (isVerticalBlocker(between, soil, y - soilY)) {
                return Optional.empty(); // blocked by a ceiling/platform above the farm
            }
        }
        return Optional.of(soil);
    }

    /**
     * Returns {@code true} when {@code target} is a safe zone (outside
     * farmland, on peace soil, or inside a WorldGuard {@code pvp deny} region)
     * that a combat-tagged player is forbidden from entering.
     */
    public boolean isSafeZoneAt(Player player, Location target) {
        if (target == null || target.getWorld() == null) {
            return true;
        }
        WorldGuardHook.Decision wg = plugin.getWorldGuardHook().queryPvp(player, target);
        if (wg == WorldGuardHook.Decision.DENY) {
            return true;
        }
        if (wg == WorldGuardHook.Decision.ALLOW) {
            return false;
        }
        Optional<FarmBlockData> soil = soilUnderAt(target);
        if (soil.isEmpty()) {
            return true; // no farmland here -> safe zone!
        }
        return soil.get().safe(); // peace soil -> safe zone!
    }

    /**
     * Returns {@code true} when {@code block} acts as a ceiling/floor that cuts
     * off the farmland's vertical PvP column.
     *
     * <p>Air and the crop growing directly on the soil (1 or 2 blocks above for
     * tall flowers) never block the column. Any other non-air block (stone,
     * slabs, glass, planks, roofs, bridges…) blocks PvP above it.</p>
     */
    private boolean isVerticalBlocker(Block block, FarmBlockData soil, int heightAboveSoil) {
        Material type = block.getType();
        if (type.isAir()) {
            return false;
        }
        // The crop itself (or tall flower upper half) sitting on the soil is part of the farm.
        if (heightAboveSoil <= 2 && CropType.isCropBlock(type)) {
            return false;
        }
        return true;
    }

    public boolean inFarmZone(Player player) {
        return soilUnder(player).isPresent();
    }

    public boolean onSafeSoil(Player player) {
        return soilUnder(player).map(FarmBlockData::safe).orElse(false);
    }

    // ─── Build decision ───

    /** Why a block edit was refused. */
    public enum BuildVerdict {
        ALLOWED,
        /** The world is locked via {@code /unbreak}. */
        WORLD_LOCKED
    }

    /**
     * Decides whether {@code player} may modify the block at {@code location}.
     *
     * <p>A WorldGuard region always answers first — inside one, WorldGuard's own
     * flags and membership rules apply and this method simply agrees with it.</p>
     */
    public BuildVerdict judgeBuild(Player player, Location location) {
        if (player.hasPermission("farmingsimulator.build")
                || player.hasPermission("farmingsimulator.admin")) {
            return BuildVerdict.ALLOWED;
        }

        WorldGuardHook.Decision wg = plugin.getWorldGuardHook().queryBuild(player, location);
        if (wg == WorldGuardHook.Decision.ALLOW) {
            return BuildVerdict.ALLOWED;     // the region grants it
        }
        if (wg == WorldGuardHook.Decision.DENY) {
            return BuildVerdict.WORLD_LOCKED; // the region forbids it
        }

        // Unmanaged land: our own per-world lock decides.
        return isLocked(location) ? BuildVerdict.WORLD_LOCKED : BuildVerdict.ALLOWED;
    }

    // ─── PvP decision ───

    /** Why a PvP hit was refused, so the attacker gets a precise message. */
    public enum PvpVerdict {
        ALLOWED,
        /** One of them is outside any farm zone (or above a ceiling blocker). */
        OUTSIDE_ZONE,
        /** One of them is standing on peace soil. */
        SAFE_SOIL,
        /** A WorldGuard region forbids fighting here. */
        REGION_DENIED
    }

    /**
     * Decides whether {@code attacker} may strike {@code victim}.
     *
     * <p>WorldGuard regions win first: a region with {@code pvp allow} makes the
     * spot a free-for-all regardless of farmland, and {@code pvp deny} blocks it
     * even on contested soil. Outside regions, the farmland rules apply and both
     * players are judged so nobody can snipe out of safety.</p>
     */
    public PvpVerdict judge(Player attacker, Player victim) {
        if (!pvpZonesEnabled() || attacker.hasPermission("farmingsimulator.pvp.bypass")) {
            return PvpVerdict.ALLOWED;
        }

        WorldGuardHook hook = plugin.getWorldGuardHook();
        WorldGuardHook.Decision attackerWg = hook.queryPvp(attacker, attacker.getLocation());
        WorldGuardHook.Decision victimWg = hook.queryPvp(victim, victim.getLocation());

        if (attackerWg == WorldGuardHook.Decision.DENY || victimWg == WorldGuardHook.Decision.DENY) {
            return PvpVerdict.REGION_DENIED;
        }
        // Both standing in WorldGuard-managed land that permits combat.
        if (attackerWg == WorldGuardHook.Decision.ALLOW && victimWg == WorldGuardHook.Decision.ALLOW) {
            return PvpVerdict.ALLOWED;
        }

        Optional<FarmBlockData> attackerSoil = soilUnder(attacker);
        Optional<FarmBlockData> victimSoil = soilUnder(victim);

        if (attackerSoil.isEmpty() || victimSoil.isEmpty()) {
            return PvpVerdict.OUTSIDE_ZONE;
        }
        if (attackerSoil.get().safe() || victimSoil.get().safe()) {
            return PvpVerdict.SAFE_SOIL;
        }
        return PvpVerdict.ALLOWED;
    }

    // ─── Persistence ───

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        Type type = new TypeToken<List<String>>() { }.getType();
        try (Reader reader = Files.newBufferedReader(file)) {
            List<String> stored = gson.fromJson(reader, type);
            if (stored != null) {
                stored.forEach(name -> lockedWorlds.add(name.toLowerCase(Locale.ROOT)));
            }
            if (!lockedWorlds.isEmpty()) {
                plugin.getLogger().info("Build lock active in " + lockedWorlds.size()
                        + " world(s): " + String.join(", ", lockedWorlds));
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load worlds.json", e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("worlds.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(new ArrayList<>(lockedWorlds), writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save worlds.json", e);
        }
    }
}
