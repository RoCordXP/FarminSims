package com.farmingsimulator.util;

import com.farmingsimulator.manager.LanguageManager;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

/**
 * Plays the configurable sounds defined under {@code sounds:} in language.yml.
 * Each entry uses the format {@code SOUND_NAME:VOLUME:PITCH}; empty entries stay silent.
 */
public final class SoundUtil {

    private SoundUtil() {
    }

    public static void play(Player player, JavaPlugin plugin, LanguageManager lang, String soundKey) {
        if (!plugin.getConfig().getBoolean("sounds.enabled", true)) {
            return;
        }
        String spec = lang.raw("sounds." + soundKey);
        if (spec.isEmpty()) {
            return;
        }
        String[] parts = spec.split(":");
        String soundName = parts[0].trim().toUpperCase(Locale.ROOT);
        Sound sound = null;
        try {
            sound = Sound.valueOf(soundName);
        } catch (IllegalArgumentException enumRenamed) {
            // Forward-compat (through 26.3): enum constants may be renamed — resolve via the registry key instead.
            sound = Registry.SOUND_EVENT.get(NamespacedKey.minecraft(soundName.toLowerCase(Locale.ROOT)));
        }
        if (sound == null) {
            return;
        }
        float volume = parts.length > 1 ? parseFloat(parts[1], 1.0f) : 1.0f;
        float pitch = parts.length > 2 ? parseFloat(parts[2], 1.0f) : 1.0f;
        player.playSound(player.getLocation(), sound, volume, pitch);
    }

    private static float parseFloat(String raw, float fallback) {
        try {
            return Float.parseFloat(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
