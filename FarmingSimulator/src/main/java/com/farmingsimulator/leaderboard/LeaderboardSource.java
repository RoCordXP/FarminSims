package com.farmingsimulator.leaderboard;

/**
 * Local leaderboard data interface — extends the FarmingLib one.
 *
 * <p>The engine in FarmingLib reads through {@code com.farminglib.leaderboard.LeaderboardSource},
 * so this host-side alias extends it instead of declaring a second, structurally
 * identical copy. Without the {@code extends}, {@code engine.setSource(this)} fails to
 * compile: two unrelated types with the same methods.</p>
 */
public interface LeaderboardSource extends com.farminglib.leaderboard.LeaderboardSource {
}
