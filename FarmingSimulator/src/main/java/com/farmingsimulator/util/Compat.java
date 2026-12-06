package com.farmingsimulator.util;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runtime version intelligence for the supported matrix
 * <b>Minecraft 1.21.x through 26.3.x</b>.
 *
 * <p>Strategy: declare {@code api-version: '1.21'} (the floor — servers older than
 * the API refuse to load us, newer servers never refuse), then sniff the live
 * version at boot and, combined with {@link Materials}' defensive resolution,
 * gracefully ride forward on versions beyond the tested ceiling instead of
 * hard-failing.</p>
 */
public final class Compat {

    /** Oldest supported release: 1.21.0 */
    private static final int[] MIN_SUPPORTED = {1, 21, 0};
    /** Newest tested release: 26.3.x — anything above engages forward-compat mode. */
    private static final int[] MAX_TESTED = {26, 3, 99};

    private static final Pattern VERSION_PATTERN = Pattern.compile("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?");

    /** Human-readable range used in logs / README / site copy. */
    public static final String RANGE_LABEL = "1.21.x \u2013 26.3.x";

    private Compat() {
    }

    /** Logs a clear compatibility verdict during plugin enable. */
    public static void report(JavaPlugin plugin) {
        String raw = safeVersionString();
        int[] version = parse(raw);
        if (version == null) {
            plugin.getLogger().warning("Could not parse the server version '" + raw
                    + "' — assuming forward-compatibility mode (" + RANGE_LABEL + " matrix).");
            return;
        }
        String normalized = version[0] + "." + version[1] + "." + version[2];
        if (compare(version, MIN_SUPPORTED) < 0) {
            plugin.getLogger().warning("Detected Minecraft " + normalized
                    + " — BELOW the minimum supported version 1.21.0.");
            plugin.getLogger().warning("The plugin will attempt to start, but modern APIs (PDC glint, RegionScheduler) may be missing.");
        } else if (compare(version, MAX_TESTED) > 0) {
            plugin.getLogger().info("Detected Minecraft " + normalized
                    + " — beyond the tested ceiling 26.3.x; forward-compatibility mode engaged.");
            plugin.getLogger().info("Defensive material & sound resolution active; the supported matrix is " + RANGE_LABEL + ".");
        } else {
            plugin.getLogger().info("Detected Minecraft " + normalized
                    + " — inside the supported matrix (" + RANGE_LABEL + "). All systems nominal.");
        }
    }

    /** @return true when the live server sits inside the verified 1.21 – 26.3 window. */
    public static boolean isVerifiedRuntime() {
        int[] version = parse(safeVersionString());
        if (version == null) {
            return true; // unparseable → treat as forward (modern)
        }
        return compare(version, MIN_SUPPORTED) >= 0 && compare(version, MAX_TESTED) <= 0;
    }

    private static String safeVersionString() {
        try {
            return Bukkit.getMinecraftVersion();
        } catch (Throwable t) {
            // Ancient API without getMinecraftVersion() — fall back to the Bukkit string ("1.21.4-R0.1-SNAPSHOT").
            return Bukkit.getBukkitVersion();
        }
    }

    static int[] parse(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher matcher = VERSION_PATTERN.matcher(raw.trim());
        if (!matcher.find()) {
            return null;
        }
        try {
            int major = Integer.parseInt(matcher.group(1));
            int minor = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
            int patch = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
            return new int[]{major, minor, patch};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static int compare(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) {
            int left = i < a.length ? a[i] : 0;
            int right = i < b.length ? b[i] : 0;
            if (left != right) {
                return Integer.compare(left, right);
            }
        }
        return 0;
    }

    /** Console-safe lower-case tag, e.g. {@code "paper-1.21.4"}. */
    public static String runtimeTag() {
        return Bukkit.getName().toLowerCase(Locale.ROOT) + "-" + safeVersionString();
    }
}
