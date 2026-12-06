package com.farmingsimulator.hook;

import com.farmingsimulator.FarmingSimulator;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/**
 * Compact PlaceholderAPI namespace {@code farm}.
 *
 * <p>The full statistics namespace lives under {@code farmingsim_...}; this
 * expansion exists for the short, scoreboard-friendly chest-drop countdown:</p>
 *
 * <pre>%farm_chestdrop_time%</pre>
 *
 * <p>Reflection-free and fully guarded — the class is only loaded inside a try
 * block after {@code PlaceholderAPI} has been confirmed present.</p>
 */
public class FarmChestPlaceholders extends PlaceholderExpansion {

    private final FarmingSimulator plugin;

    public FarmChestPlaceholders(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "farm";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", plugin.getDescription().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (!params.equalsIgnoreCase("chestdrop_time")) {
            return null;
        }
        try {
            // Plain text only: a countdown must never carry MiniMessage colours
            // into a scoreboard or chat line.
            return PlainTextComponentSerializer.plainText().serialize(
                    plugin.getLanguageManager().parseString(
                            plugin.getChestDropManager().nextDropCountdown()));
        } catch (Throwable failed) {
            return "—";
        }
    }
}
