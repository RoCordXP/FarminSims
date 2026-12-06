package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.model.FarmBlockData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Farmland;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Drives the smart growth lifecycle of every managed crop.
 *
 * <h3>Lifecycle — deterministic burst growth</h3>
 * <ol>
 *   <li>Region created / crop harvested / farm block placed → {@link #beginGrowth(BlockKey)}
 *       schedules exactly {@code settings.growth-delay-ticks} (default 40 ticks = 2 s).</li>
 *   <li>That single task plants the crop, snaps it straight to <b>maximum age</b> and
 *       immediately rolls for a Silver / Gold / Rainbow mutation — in one region-anchored
 *       tick. No staged waiting, ever.</li>
 *   <li>Speed is <b>fully independent of the server's random tick speed</b>: vanilla
 *       growth is suppressed by the protection layer, and this scheduler only counts
 *       server ticks. {@code /gamerule randomTickSpeed 0} or {@code 300} — the crop
 *       pops after 2 real seconds either way.</li>
 *   <li>After the burst the entry is evicted from {@link #activeGrowth} — a fully grown
 *       crop is <b>halted</b> and consumes exactly zero CPU (performance caching) until
 *       a player harvests it, which restarts the cycle.</li>
 * </ol>
 *
 * Vanilla random-tick and bonemeal growth for managed crops is suppressed by the
 * protection listener, so this scheduler is the single source of truth.
 */
public class GrowthManager {

    private final FarmingSimulator plugin;

    /** Keys that currently have a scheduled growth pipeline. Acts as the "halt" flag. */
    private final Set<BlockKey> activeGrowth = ConcurrentHashMap.newKeySet();

    /**
     * Who most recently worked each plot. Their Green Thumb / Fortune Seeker
     * levels shape the regrowth that follows — so a farmer's skills follow their
     * own fields around. Transient by design: a restart simply falls back to the
     * unmodified defaults.
     */
    private final Map<BlockKey, UUID> attribution = new ConcurrentHashMap<>();

    /**
     * Hot config values cached in fields: YamlConfiguration splits the path
     * string on EVERY lookup, and these two were read on every growth step of
     * every plot — thousands of pointless String[] allocations per second on a
     * large farm. Refreshed by {@link #cacheConfig()} on load and /farm reload.
     */
    private volatile long cachedGrowthDelayTicks = 40L;
    private volatile long cachedRetryTicks = 60L;

    public void cacheConfig() {
        cachedGrowthDelayTicks = Math.max(1L, plugin.getConfig().getLong("settings.growth-delay-ticks", 40L));
        cachedRetryTicks = Math.max(1L, plugin.getConfig().getLong("settings.retry-interval-ticks", 60L));
    }

    public GrowthManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        cacheConfig();
    }

    // ─── Public API ───

    /**
     * Re-arms every managed plot inside a freshly loaded chunk.
     *
     * <p>Pipelines halt themselves while their chunk is unloaded (see
     * {@link #step(BlockKey)}), so this is the counterpart that wakes them up
     * the moment a player walks back into range. Uses the FarmManager chunk
     * index — O(1), never iterates the whole registry.</p>
     */
    /**
     * Re-arms every managed plot inside a freshly loaded chunk.
     *
     * <p>Batched: plots are scheduled with a staggered delay so a huge farm
     * never bursts dozens of growth steps into a single tick — which is exactly
     * what caused the FPS drop when players crossed world borders. The
     * {@code activeGrowth.add} inside {@link #beginGrowth} makes repeated calls
     * no-ops, so this stays idempotent.</p>
     */
    public void onChunkLoaded(org.bukkit.Chunk chunk) {
        if (chunk == null || !chunk.isLoaded()) {
            return;
        }
        World world = chunk.getWorld();
        if (world == null) {
            return;
        }
        List<BlockKey> plots = plugin.getFarmManager().blocksInChunk(
                world.getName(), chunk.getX(), chunk.getZ());
        if (plots.isEmpty()) {
            return;
        }
        // Spread the re-arms over 2-tick windows, 8 plots per window.
        int perWindow = Math.max(4, plugin.getConfig().getInt("settings.chunk-rearm-per-window", 8));
        int windows = (plots.size() + perWindow - 1) / perWindow;
        for (int window = 0; window < windows; window++) {
            int from = window * perWindow;
            int to = Math.min(plots.size(), from + perWindow);
            final List<BlockKey> slice = plots.subList(from, to);
            plugin.getSched().runLater(plugin,
                    world.getBlockAt(plots.get(from).x(), world.getMinHeight() + 1,
                            plots.get(from).z()).getLocation(),
                    () -> {
                        for (BlockKey key : slice) {
                            beginGrowth(key); // idempotent
                        }
                    }, 1L + window * 2L);
        }
    }

    /** Number of plots with an in-flight growth task. */
    public int activeCount() {
        return activeGrowth.size();
    }

    /** Number of attribution entries held (should track registered plots). */
    public int attributedCount() {
        return attribution.size();
    }

    /**
     * Drops attribution entries whose plot no longer exists.
     *
     * <p>The attribution map grows one entry per registered plot and is never
     * touched when a region is deleted or a farm block is removed, so a long-lived
     * server would otherwise accumulate a ghost entry per plot forever. Runs
     * off-thread — both maps are concurrent.</p>
     */
    public int pruneAttribution() {
        Map<BlockKey, FarmBlockData> registered = plugin.getFarmManager().blockMap();
        int pruned = 0;
        for (BlockKey key : new java.util.ArrayList<>(attribution.keySet())) {
            if (!registered.containsKey(key)) {
                attribution.remove(key);
                pruned++;
            }
        }
        return pruned;
    }

    /** Remembers which farmer last worked this plot, for skill attribution. */
    public void attribute(BlockKey key, UUID farmer) {
        if (farmer != null) {
            attribution.put(key, farmer);
        }
    }

    /** Starts (or restarts) the growth pipeline for a smart soil block. */
    public void beginGrowth(BlockKey key) {
        if (!activeGrowth.add(key)) {
            return; // pipeline already running for this block
        }
        // Green Thumb accelerates the burst, Fortune Seeker slows it down.
        schedule(key, plugin.getSkillManager().growthDelayTicks(attribution.get(key), growthDelayTicks()));
    }

    /** Called after a smart harvest — waits 2 s, then grows stage by stage again. */
    public void replant(BlockKey key) {
        halt(key);
        plugin.getRareCropManager().despawn(key); // any lingering mutation is consumed with the harvest
        beginGrowth(key);
    }

    /** Stops a pipeline (already-scheduled steps become no-ops). */
    public void halt(BlockKey key) {
        activeGrowth.remove(key);
    }

    public boolean isActive(BlockKey key) {
        return activeGrowth.contains(key);
    }

    /**
     * Re-arm every registered block after a server restart. Fully grown crops halt
     * on their first step, everything else resumes where it left off.
     */
    public void resumeAll() {
        for (BlockKey key : plugin.getFarmManager().blockMap().keySet()) {
            beginGrowth(key);
        }
    }

    // ─── Pipeline ───

    private void schedule(BlockKey key, long ticks) {
        Location location = key.toLocation();
        if (location == null) {
            activeGrowth.remove(key); // world no longer loaded
            return;
        }
        plugin.getSched().runLater(plugin, location, () -> step(key), ticks);
    }

    private void step(BlockKey key) {
        if (!activeGrowth.contains(key)) {
            return; // halted while this task was in flight
        }
        World world = Bukkit.getWorld(key.world());
        if (world == null) {
            activeGrowth.remove(key);
            return;
        }
        // NEVER touch blocks in an unloaded chunk: Block#getType on an
        // inaccessible chunk forces a synchronous chunk generation on the main
        // thread, which can stall the whole server for 10+ seconds (the exact
        // "Chunk wait" / "server has not responded" crash). Instead, halt this
        // plot — it is re-armed by onChunkLoaded() when a player returns.
        if (!world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) {
            activeGrowth.remove(key);
            return;
        }
        FarmBlockData data = plugin.getFarmManager().getBlock(key).orElse(null);
        if (data == null) {
            // The plot was unregistered while its pipeline was sleeping — drop
            // both the task and the attribution entry so nothing leaks.
            activeGrowth.remove(key);
            attribution.remove(key);
            return;
        }
        CropType crop = data.crop();
        Block soil = world.getBlockAt(key.x(), key.y(), key.z());
        if (!crop.soil().matches(soil.getType())) {
            // The bed vanished (or was swapped) outside our protection — clean the registry.
            plugin.getFarmManager().unregisterBlock(key);
            activeGrowth.remove(key);
            return;
        }
        forceHydration(soil);

        Block cropBlock = soil.getRelative(BlockFace.UP);

        // Stem crops: if vanilla managed to attach the stem to a stray fruit block,
        // snap it back to a plain ripe stem so the cell never stalls.
        if (crop.stemCrop() && cropBlock.getType().name().startsWith("ATTACHED_")) {
            cropBlock.setType(crop.blockType(), false);
        }

        if (cropBlock.getType() != crop.blockType()) {
            if (!cropBlock.getType().isAir()) {
                // Something foreign occupies the spot — retry patiently until it frees up.
                schedule(key, retryTicks());
                return;
            }
            plant(cropBlock, crop);
        } else if (crop.isTall()) {
            ensureUpperHalf(cropBlock, crop);
        }

        // Flowers have no age — placing them IS full maturity.
        if (crop.isFlower()) {
            activeGrowth.remove(key);
            plugin.getRareCropManager().rollOnMaturity(key, crop, attribution.get(key));
            return;
        }

        if (!(cropBlock.getBlockData() instanceof Ageable age)) {
            activeGrowth.remove(key);
            return;
        }

        boolean wasMature = age.getAge() >= age.getMaximumAge();
        if (!wasMature) {
            // 🚀 Burst: snap the seedling straight to full maturity in a single update.
            age.setAge(age.getMaximumAge());
            cropBlock.setBlockData(age, false);
        }

        // Halt forever — a mature crop costs exactly zero CPU. The next harvest
        // (or expiry sweep) is the only thing that can re-ignite the cycle.
        activeGrowth.remove(key);

        if (!wasMature) {
            // 🌟 Only crops that burst right now roll for Silver / Gold / Rainbow,
            // weighted by the attributed farmer's Fortune Seeker / Green Thumb.
            plugin.getRareCropManager().rollOnMaturity(key, crop, attribution.get(key));
        }
    }

    /** Places a crop, handling the bisected lower/upper pair of tall flowers. */
    private void plant(Block cropBlock, CropType crop) {
        cropBlock.setType(crop.blockType(), false);
        if (crop.isTall()) {
            ensureUpperHalf(cropBlock, crop);
        }
    }

    /** Tall flowers need a matching UPPER half or the client renders a broken stub. */
    private void ensureUpperHalf(Block lower, CropType crop) {
        Block upper = lower.getRelative(BlockFace.UP);
        if (!upper.getType().isAir() && upper.getType() != crop.blockType()) {
            return; // something is in the way — leave the world alone
        }
        if (lower.getBlockData() instanceof Bisected lowerHalf) {
            lowerHalf.setHalf(Bisected.Half.BOTTOM);
            lower.setBlockData(lowerHalf, false);
        }
        upper.setType(crop.blockType(), false);
        if (upper.getBlockData() instanceof Bisected upperHalf) {
            upperHalf.setHalf(Bisected.Half.TOP);
            upper.setBlockData(upperHalf, false);
        }
    }

    /** Keeps the soil at maximum moisture so it can never visually dry out either. */
    private void forceHydration(Block soil) {
        if (soil.getBlockData() instanceof Farmland farmland
                && farmland.getMoisture() < farmland.getMaximumMoisture()) {
            farmland.setMoisture(farmland.getMaximumMoisture());
            soil.setBlockData(farmland, false);
        }
    }

    // ─── Config lookups ───

    private long growthDelayTicks() {
        return cachedGrowthDelayTicks;
    }

    private long retryTicks() {
        return cachedRetryTicks;
    }
}
