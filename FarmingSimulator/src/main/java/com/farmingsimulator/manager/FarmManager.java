package com.farmingsimulator.manager;

import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.FarmBlockData;
import com.farmingsimulator.model.FarmRegion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory registry of every smart soil block and region.
 *
 * <p>All maps are {@link ConcurrentHashMap}s because Folia region threads,
 * async IO workers and the legacy main thread may read/write them at the
 * same time.</p>
 *
 * <h3>Single index, not two</h3>
 * <p>Plots are indexed <b>once</b>, by chunk. A vertical-column lookup simply
 * scans that chunk's bucket for the matching (x, z) — at most 256 entries —
 * which removed the entire second index. On a 100k-plot farm that halves the
 * index footprint while keeping both lookups effectively O(1).</p>
 */
public class FarmManager {

    private final Map<BlockKey, FarmBlockData> blocks = new ConcurrentHashMap<>();
    private final Map<String, Set<FarmBlockData>> chunkIndex = new ConcurrentHashMap<>();
    private final Map<String, FarmRegion> regions = new ConcurrentHashMap<>();

    private static String chunkId(String world, int chunkX, int chunkZ) {
        return world + ":" + chunkX + ":" + chunkZ;
    }

    /** All plots inside one chunk — O(1), no full-registry scan. */
    public List<BlockKey> blocksInChunk(String world, int chunkX, int chunkZ) {
        Set<FarmBlockData> bucket = chunkIndex.get(chunkId(world, chunkX, chunkZ));
        if (bucket == null || bucket.isEmpty()) {
            return List.of();
        }
        List<BlockKey> keys = new ArrayList<>(bucket.size());
        for (FarmBlockData data : bucket) {
            keys.add(data.key());
        }
        return keys;
    }

    // ─── Smart soil blocks ───

    public Optional<FarmBlockData> getBlock(BlockKey key) {
        return Optional.ofNullable(blocks.get(key));
    }

    public boolean isManaged(BlockKey key) {
        return blocks.containsKey(key);
    }

    public void registerBlock(FarmBlockData data) {
        FarmBlockData previous = blocks.put(data.key(), data);
        if (previous != null) {
            removeFromChunkIndex(previous);
        }
        addToChunkIndex(data);
    }

    /** Registers only when the coordinate is still free. @return true when registered. */
    public boolean registerBlockIfAbsent(FarmBlockData data) {
        if (blocks.putIfAbsent(data.key(), data) != null) {
            return false;
        }
        addToChunkIndex(data);
        return true;
    }

    public void unregisterBlock(BlockKey key) {
        FarmBlockData removed = blocks.remove(key);
        if (removed != null) {
            removeFromChunkIndex(removed);
        }
    }

    private void addToChunkIndex(FarmBlockData data) {
        BlockKey key = data.key();
        chunkIndex.computeIfAbsent(chunkId(key.world(), key.x() >> 4, key.z() >> 4),
                ignored -> ConcurrentHashMap.newKeySet()).add(data);
    }

    private void removeFromChunkIndex(FarmBlockData data) {
        BlockKey key = data.key();
        String id = chunkId(key.world(), key.x() >> 4, key.z() >> 4);
        Set<FarmBlockData> bucket = chunkIndex.get(id);
        if (bucket != null) {
            bucket.remove(data);
            if (bucket.isEmpty()) {
                chunkIndex.remove(id, bucket);
            }
        }
    }

    /**
     * Finds the highest registered soil in column {@code (world, x, z)} at or
     * below {@code maxY}. Scans only that column's chunk bucket — at most 256
     * entries — instead of maintaining a second full index.
     */
    public Optional<FarmBlockData> highestSoilBelow(String world, int x, int maxY, int z) {
        Set<FarmBlockData> bucket = chunkIndex.get(chunkId(world, x >> 4, z >> 4));
        if (bucket == null || bucket.isEmpty()) {
            return Optional.empty();
        }
        FarmBlockData best = null;
        for (FarmBlockData data : bucket) {
            BlockKey key = data.key();
            if (key.x() != x || key.z() != z || key.y() > maxY) {
                continue;
            }
            if (best == null || key.y() > best.key().y()) {
                best = data;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Diagnostics for /farmmem. */
    public int indexSize() {
        return chunkIndex.size();
    }

    public Map<BlockKey, FarmBlockData> blockMap() {
        return blocks;
    }

    public long countForRegion(String regionName) {
        return blocks.values().stream().filter(b -> regionName.equalsIgnoreCase(b.region())).count();
    }

    // ─── Regions ───

    public void addRegion(FarmRegion region) {
        regions.put(region.name().toLowerCase(Locale.ROOT), region);
    }

    public Optional<FarmRegion> getRegion(String name) {
        return Optional.ofNullable(regions.get(name.toLowerCase(Locale.ROOT)));
    }

    public boolean hasRegion(String name) {
        return regions.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /** Removes the region and every soil block that belongs to it. @return true if it existed. */
    public boolean removeRegion(String name) {
        FarmRegion removed = regions.remove(name.toLowerCase(Locale.ROOT));
        if (removed == null) {
            return false;
        }
        blocks.values().removeIf(block -> {
            if (removed.name().equalsIgnoreCase(block.region())) {
                removeFromChunkIndex(block);
                return true;
            }
            return false;
        });
        return true;
    }

    public Collection<FarmRegion> regions() {
        return regions.values();
    }
}
