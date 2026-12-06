package com.farminglib.leaderboard;

/**
 * The subset of configuration the leaderboard engine reads.
 *
 * <p>Implemented by the host plugin's config wrapper so every scale, timing and
 * layout value stays user-editable in the host's own {@code leaderboard.yml},
 * while the engine itself carries no file I/O assumptions.</p>
 */
public interface BoardConfig {

    String text(String path, String fallback);

    double number(String path, double fallback);

    int integer(String path, int fallback);

    boolean bool(String path, boolean fallback);
}
