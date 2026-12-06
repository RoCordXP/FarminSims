package com.farminglib.leaderboard;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * Everything the leaderboard engine needs from its host plugin.
 *
 * <p>The engine owns rendering, animation, buttons and persistence; the host
 * owns the <i>data</i>. This keeps profiles, economy and PlaceholderAPI calls
 * out of the library while letting any plugin drive an animated board.</p>
 */
public interface LeaderboardSource {

    /** One rendered row of a ranking. */
    record Row(String name, String value, ItemStack head) {
    }

    /** The viewer's own standing, or null when unranked / unknown. */
    record Personal(int rank, String name, String value) {
    }

    /** Category keys in display order (the engine cycles through them). */
    List<String> categories();

    /** Display title for a category, e.g. "Top Miners". */
    String title(String category);

    /** Unit suffix for a category, e.g. "coins"; may be empty. */
    String unit(String category);

    /** Icon shown on the quick-switch button for this category. */
    Material icon(String category);

    /** Up to {@code limit} rows, already sorted best-first. */
    List<Row> rows(String category, int limit);

    /** The viewer's own rank in this category, or null when unranked. */
    Personal personal(String category, UUID viewer);

    /**
     * The nearest player within {@code radius} of a point — used for the
     * personal-rank line. Must be thread-safe: the engine never touches a
     * foreign Player entity directly (Folia region rules).
     */
    UUID nearestViewer(String world, double x, double y, double z, double radius);

    /** Top-1's skin head for the NPC avatar, or a plain head when unavailable. */
    ItemStack head(UUID player);
}
