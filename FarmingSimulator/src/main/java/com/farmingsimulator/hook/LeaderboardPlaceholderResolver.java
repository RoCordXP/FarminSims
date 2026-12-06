package com.farmingsimulator.hook;

import com.farmingsimulator.FarmingSimulator;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Reflection-isolated PlaceholderAPI reader for leaderboard values.
 *
 * <p>No PAPI class appears in this class's signatures, so a server without
 * PlaceholderAPI loads normally. When available, every category may declare a
 * {@code value-placeholder} and {@code display-placeholder} in leaderboard.yml.
 * Invalid/unresolved placeholders return {@code null}, allowing the leaderboard
 * to fall back to its built-in persistent statistics.</p>
 */
public class LeaderboardPlaceholderResolver {

    private final FarmingSimulator plugin;
    private Method setPlaceholders;

    public LeaderboardPlaceholderResolver(FarmingSimulator plugin) {
        this.plugin = plugin;
        setup();
    }

    private void setup() {
        if (plugin.getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }
        try {
            Class<?> api = Class.forName("me.clip.placeholderapi.PlaceholderAPI",
                    false, getClass().getClassLoader());
            this.setPlaceholders = api.getMethod(
                    "setPlaceholders", OfflinePlayer.class, String.class);
        } catch (Throwable unavailable) {
            plugin.getLogger().warning("PlaceholderAPI is installed but leaderboard values "
                    + "could not hook into it: " + unavailable.getMessage());
        }
    }

    public boolean active() {
        return setPlaceholders != null;
    }

    /** Resolves one template for an offline/online player without skin lookup. */
    public String resolve(UUID uuid, String template) {
        if (setPlaceholders == null || template == null || template.isBlank()) {
            return null;
        }
        try {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            String value = (String) setPlaceholders.invoke(null, player, template);
            if (value == null || value.isBlank() || value.equals(template) || value.contains("%")) {
                return null; // expansion absent or placeholder unresolved
            }
            return value;
        } catch (Throwable failed) {
            return null;
        }
    }

    /** Parses "$1,234.50", "1 234" and plain numerics into a sortable value. */
    public Double numeric(UUID uuid, String template) {
        String rendered = resolve(uuid, template);
        if (rendered == null) {
            return null;
        }
        String plain = rendered
                .replaceAll("(?i)§[0-9A-FK-ORX]", "")
                .replace(",", "")
                .replaceAll("[^0-9.\\-]", "");
        if (plain.isBlank() || plain.equals("-") || plain.equals(".")) {
            return null;
        }
        try {
            return Double.parseDouble(plain);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
