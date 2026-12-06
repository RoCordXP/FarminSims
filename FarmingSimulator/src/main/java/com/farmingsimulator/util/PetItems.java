package com.farmingsimulator.util;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the player-head items pets are drawn with.
 *
 * <p>A pet is a head carrying a <i>skin</i>, so the texture is accepted in the three
 * shapes head sites hand out: the bare hash, a full {@code textures.minecraft.net}
 * URL, or the base64 value. Nothing is looked up over the network — the skin URL is
 * written straight into the profile, which is what keeps heads from costing a
 * Mojang request each (the HTTP 429 trap the leaderboard already avoids).</p>
 */
public final class PetItems {

    private static final String BASE = "https://textures.minecraft.net/texture/";
    private static final Pattern HASH = Pattern.compile("^[0-9a-fA-F]{20,64}$");
    private static final Pattern URL_IN_JSON = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"");
    private static final Map<String, ItemStack> CACHE = new ConcurrentHashMap<>();

    private PetItems() {
    }

    /**
     * Resolves any accepted texture form to a skin URL.
     *
     * @return the URL, or {@code null} when the text is none of the three forms
     */
    public static String skinUrl(String texture) {
        if (texture == null || texture.isBlank()) {
            return null;
        }
        String text = texture.trim();
        if (text.startsWith("http://") || text.startsWith("https://")) {
            return text.replaceFirst("^http://", "https://");
        }
        if (HASH.matcher(text).matches()) {
            return BASE + text.toLowerCase();
        }
        try {
            String json = new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);
            Matcher match = URL_IN_JSON.matcher(json);
            if (match.find()) {
                return match.group(1).replaceFirst("^http://", "https://");
            }
        } catch (IllegalArgumentException notBase64) {
            // fall through: not a texture value
        }
        return null;
    }

    /** A player head wearing the skin, or a plain head when the texture cannot be used. */
    public static ItemStack head(String texture) {
        String cacheKey = texture == null ? "" : texture;
        ItemStack cached = CACHE.get(cacheKey);
        if (cached != null) {
            return cached.clone();
        }
        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        String url = skinUrl(texture);
        if (url != null) {
            try {
                PlayerProfile profile = Bukkit.createPlayerProfile(
                        UUID.nameUUIDFromBytes(url.getBytes(StandardCharsets.UTF_8)), "Pet");
                PlayerTextures textures = profile.getTextures();
                textures.setSkin(URI.create(url).toURL());
                profile.setTextures(textures);
                if (item.getItemMeta() instanceof SkullMeta meta) {
                    meta.setOwnerProfile(profile);
                    item.setItemMeta(meta);
                }
            } catch (Throwable unusable) {
                // keep the plain head — a pet must never fail to appear because of a texture
            }
        }
        if (CACHE.size() > 256) {
            CACHE.clear();
        }
        CACHE.put(cacheKey, item);
        return item.clone();
    }
}
