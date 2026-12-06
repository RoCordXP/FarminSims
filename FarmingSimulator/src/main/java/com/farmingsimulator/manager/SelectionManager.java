package com.farmingsimulator.manager;

import org.bukkit.Location;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks wand selections (Pos1 / Pos2) per player.
 */
public class SelectionManager {

    public record Selection(Location pos1, Location pos2) {

        public boolean isComplete() {
            return pos1 != null && pos2 != null;
        }

        public boolean sameWorld() {
            return pos1 != null && pos2 != null && pos1.getWorld().equals(pos2.getWorld());
        }

        public int minX() {
            return Math.min(pos1.getBlockX(), pos2.getBlockX());
        }

        public int minY() {
            return Math.min(pos1.getBlockY(), pos2.getBlockY());
        }

        public int minZ() {
            return Math.min(pos1.getBlockZ(), pos2.getBlockZ());
        }

        public int maxX() {
            return Math.max(pos1.getBlockX(), pos2.getBlockX());
        }

        public int maxY() {
            return Math.max(pos1.getBlockY(), pos2.getBlockY());
        }

        public int maxZ() {
            return Math.max(pos1.getBlockZ(), pos2.getBlockZ());
        }
    }

    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();

    public void setPos1(UUID player, Location location) {
        selections.merge(player, new Selection(location, null),
                (old, fresh) -> new Selection(location, old.pos2()));
    }

    public void setPos2(UUID player, Location location) {
        selections.merge(player, new Selection(null, location),
                (old, fresh) -> new Selection(old.pos1(), location));
    }

    public Optional<Selection> get(UUID player) {
        return Optional.ofNullable(selections.get(player));
    }

    /** Diagnostics for /farmmem. */
    public int size() {
        return selections.size();
    }

    public void clear(UUID player) {
        selections.remove(player);
    }
}
