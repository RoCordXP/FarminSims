package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.LeaderboardType;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Loads and migrates {@code leaderboard.yml}.
 *
 * <p>Layout v9 fixes the original cramped geometry: title/body separation,
 * larger board, animated NPC label, and wider NPC/button offsets. Existing
 * servers otherwise keep old scalar values forever, so merely changing the
 * bundled file would not fix their visible overlap. A one-time migration updates
 * those layout values, backs up the old file, then preserves all future edits.</p>
 */
public class LeaderboardConfig implements com.farminglib.leaderboard.BoardConfig {

    public static final int CURRENT_VERSION = 9;

    private final FarmingSimulator plugin;
    private volatile YamlConfiguration config;

    public LeaderboardConfig(FarmingSimulator plugin) {
        this.plugin = plugin;
        reload();
    }

    public synchronized void reload() {
        File file = new File(plugin.getDataFolder(), "leaderboard.yml");
        if (!file.exists()) {
            plugin.saveResource("leaderboard.yml", false);
        }

        YamlConfiguration bundled = bundledDefaults();
        YamlConfiguration loaded = new YamlConfiguration();
        boolean changed = false;
        try {
            loaded.load(file);
        } catch (IOException | InvalidConfigurationException broken) {
            backup(file, "broken");
            plugin.getLogger().warning("leaderboard.yml was invalid; restored bundled defaults: "
                    + broken.getMessage());
            loaded = new YamlConfiguration();
            changed = true;
        }

        int oldVersion = loaded.getInt("config-version", 1);
        if (oldVersion < CURRENT_VERSION) {
            backup(file, "v" + oldVersion);
            applyBalancedV9(loaded);
            changed = true;
            plugin.getLogger().info("Migrated leaderboard.yml layout v" + oldVersion
                    + " -> v" + CURRENT_VERSION + " (larger, separated, smoother).");
        }

        // Merge newly introduced lines/options while custom values continue to win.
        int missing = 0;
        for (String key : bundled.getKeys(true)) {
            if (!bundled.isConfigurationSection(key) && !loaded.contains(key, true)) {
                loaded.set(key, bundled.get(key));
                missing++;
            }
        }
        changed |= missing > 0;
        loaded.setDefaults(bundled);
        loaded.options().copyDefaults(true);
        this.config = loaded;

        if (changed) {
            try {
                loaded.save(file);
            } catch (IOException failed) {
                plugin.getLogger().warning("Could not save migrated leaderboard.yml: "
                        + failed.getMessage());
            }
        }
    }

    /** One-time geometry/animation correction for every existing installation. */
    private void applyBalancedV9(YamlConfiguration y) {
        y.set("config-version", CURRENT_VERSION);

        // Balanced vertical centre: title -> 8 rows -> Your Rank.
        y.set("display.title-scale", 1.62D);
        y.set("display.body-scale", 1.22D);
        y.set("display.personal-scale", 1.00D);
        y.set("display.npc-name-scale", 1.00D);
        y.set("display.title-height", 3.55D);
        y.set("display.first-row-height", 2.72D);
        y.set("display.row-spacing", 0.36D);
        y.set("display.title-body-gap", 0.83D);
        y.set("display.personal-gap", 0.36D);
        y.set("display.personal-height", -0.16D);
        y.set("display.npc-name-height", 2.60D);
        y.set("display.button-start-height", 3.35D);
        y.set("display.line-width", 460);

        // Symmetric NPC / central board / button rail.
        y.set("display.npc-offset-left", 3.50D);
        y.set("display.npc-name-height", 3.00D);
        y.set("display.button-offset-right", 3.50D);
        y.set("display.button-start-height", 4.00D);
        y.set("display.button-spacing", 0.68D);
        y.set("display.button-scale", 0.74D);
        y.set("display.button-active-scale", 0.95D);

        // Exact requested sequence: reveal -> 7s hold -> fade/slide out.
        // One shared duration for title and content removes the end-of-reveal stall.
        y.set("animation.enter-ticks", 30);
        y.set("animation.hold-ticks", 140);
        y.set("animation.exit-ticks", 30);
        y.set("animation.content-enter-distance", 1.35D);
        y.set("animation.exit-distance", 1.55D);
        y.set("animation.title-start-scale", 0.35D);
        y.set("animation.npc-name-start-scale", 0.65D);

        y.set("content.max-entries", 8);
    }

    private YamlConfiguration bundledDefaults() {
        try (InputStream stream = plugin.getResource("leaderboard.yml")) {
            if (stream == null) {
                return new YamlConfiguration();
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return YamlConfiguration.loadConfiguration(reader);
            }
        } catch (IOException failed) {
            return new YamlConfiguration();
        }
    }

    private void backup(File file, String suffix) {
        if (!file.exists()) return;
        File backup = new File(file.getParentFile(), "leaderboard." + suffix + ".backup.yml");
        try {
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failed) {
            plugin.getLogger().warning("Could not back up leaderboard.yml: " + failed.getMessage());
        }
    }

    public String text(String path, String fallback) {
        String value = config.getString(path);
        return value == null || value.isEmpty() ? fallback : value;
    }

    public double number(String path, double fallback) {
        return config.getDouble(path, fallback);
    }

    public int integer(String path, int fallback) {
        return config.getInt(path, fallback);
    }

    public boolean bool(String path, boolean fallback) {
        return config.getBoolean(path, fallback);
    }

    public List<String> list(String path) {
        return config.getStringList(path);
    }

    public String title(LeaderboardType type) {
        return text("content.types." + type.key() + ".title", type.defaultTitle());
    }

    public String unit(LeaderboardType type) {
        return text("content.types." + type.key() + ".unit", "");
    }

    public String valuePlaceholder(LeaderboardType type) {
        return text("content.types." + type.key() + ".value-placeholder", "");
    }

    public String displayPlaceholder(LeaderboardType type) {
        return text("content.types." + type.key() + ".display-placeholder", "");
    }

    public String line(int rank) {
        return text("content.lines." + rank,
                "<dark_gray>#<rank></dark_gray> <white><player></white> <dark_gray>-</dark_gray> <value>");
    }

    public String emptyLine(int rank) {
        return text("content.empty-lines." + rank,
                "<dark_gray>#<rank> --- - ---</dark_gray>");
    }

    public float titleScale() {
        return (float) number("display.title-scale", 1.55D);
    }

    public float bodyScale() {
        return (float) number("display.body-scale", 1.17D);
    }

    public float personalScale() {
        return (float) number("display.personal-scale", 1.00D);
    }

    public float npcNameScale() {
        return (float) number("display.npc-name-scale", 1.00D);
    }

    public double visibilityDistance() {
        return Math.max(8.0D, number("display.visibility-distance", 48.0D));
    }

    public int maxEntries() {
        return Math.max(3, integer("content.max-entries", 8));
    }

    public int cycleTicks() {
        return Math.max(100, integer("animation.cycle-seconds", 7) * 20);
    }

    public int enterTicks() {
        return Math.max(8, integer("animation.enter-ticks", 30));
    }

    public int exitTicks() {
        return Math.max(8, integer("animation.exit-ticks", 30));
    }

    public double slideDistance() {
        return number("animation.slide-distance", 1.80D);
    }

    public int refreshTicks() {
        return Math.max(20, integer("data.refresh-seconds", 10) * 20);
    }
}
