package com.farmingsimulator.model;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Immutable, hash-safe world+coordinate identity of a managed soil block.
 * Records give us structural equality, which is what the concurrent
 * registries rely on when accessed from several region threads at once.
 */
public record BlockKey(String world, int x, int y, int z) {

    public static BlockKey of(Location location) {
        return new BlockKey(location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    public static BlockKey of(Block block) {
        return of(block.getLocation());
    }

    /** @return a live {@link Location}, or null when the world is unloaded. */
    public Location toLocation() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z);
    }

    /** The block that would physically carry the crop (one above). */
    public BlockKey above() {
        return new BlockKey(world, x, y + 1, z);
    }

    public String chunkId() {
        return world + ":" + (x >> 4) + ":" + (z >> 4);
    }

    @Override
    public String toString() {
        return world + " @ " + x + ", " + y + ", " + z;
    }
}
