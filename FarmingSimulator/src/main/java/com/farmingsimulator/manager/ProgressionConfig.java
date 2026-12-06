package com.farmingsimulator.manager;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Upgrade only previous stock settings; never reset player levels or overwrite custom balancing. */
public final class ProgressionConfig {
    public static final int VERSION = 2;

    private ProgressionConfig() { }

    public static boolean migrateValues(FileConfiguration cfg) {
        if (cfg.contains("balance.progression-version", true)
                && cfg.getInt("balance.progression-version", 0) >= VERSION) return false;
        replaceStock(cfg, "levels.xp-base", 100.0D, 250);
        replaceStock(cfg, "levels.xp-growth", 0.12D, 0.18D);
        replaceStock(cfg, "levels.xp-per-harvest", 10.0D, 5);
        replaceStock(cfg, "levels.xp-rarity-cap", 5.0D, 2);
        replaceStock(cfg, "rebirth.required-coins", 1000.0D, 5000);
        if (!cfg.contains("rebirth.requirement-growth", true)) cfg.set("rebirth.requirement-growth", 1.0D);
        cfg.set("balance.progression-version", VERSION);
        return true;
    }

    private static void replaceStock(FileConfiguration cfg, String path, double old, Number updated) {
        if (!cfg.contains(path, true) || Double.compare(cfg.getDouble(path), old) == 0) cfg.set(path, updated);
    }

    public static void migrate(JavaPlugin plugin) {
        if (plugin.getConfig().contains("balance.progression-version", true)
                && plugin.getConfig().getInt("balance.progression-version", 0) >= VERSION) return;
        Path config = plugin.getDataFolder().toPath().resolve("config.yml");
        Path backup = config.resolveSibling("config.before-progression-v2.yml");
        try {
            if (Files.exists(config) && !Files.exists(backup)) Files.copy(config, backup);
        } catch (IOException failed) {
            plugin.getLogger().warning("Cannot back up progression config; migration skipped: " + failed.getMessage());
            return;
        }
        if (migrateValues(plugin.getConfig())) {
            plugin.saveConfig();
            plugin.getLogger().info("Progression balance v2 applied. Existing player levels and custom settings are kept.");
        }
    }
}