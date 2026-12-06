package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.PlayerProfile;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime session and position cache for leaderboard statistics.
 *
 * <p>Folia rule: a leaderboard region must not call {@code Player#getLocation}
 * on players owned by another region. Player movement events therefore publish
 * immutable coordinate snapshots into this manager; holograms read those plain
 * values safely from any thread to find their nearest viewer.</p>
 */
public class PlayerStatsManager {

    /** Immutable, cross-thread-safe viewer position. */
    public record PlayerPosition(UUID uuid, String name, String world,
                                 double x, double y, double z) {
        public double distanceSquared(String otherWorld, double ox, double oy, double oz) {
            if (!world.equals(otherWorld)) {
                return Double.MAX_VALUE;
            }
            double dx = x - ox;
            double dy = y - oy;
            double dz = z - oz;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private final FarmingSimulator plugin;
    private final Map<UUID, Long> sessionStarted = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerPosition> positions = new ConcurrentHashMap<>();

    /**
     * Player heads built from <b>already-authenticated online profiles</b>.
     *
     * <p>Never call {@code SkullMeta#setOwningPlayer(OfflinePlayer)} for an
     * arbitrary UUID here — Paper then contacts Mojang's session server to fetch
     * textures. Refreshing six rankings every ten seconds caused hundreds of
     * requests and triggered HTTP 429. An online player's profile already carries
     * its signed texture, so caching it on join costs zero network calls.</p>
     */
    private final Map<UUID, org.bukkit.inventory.ItemStack> headCache = new ConcurrentHashMap<>();

    public PlayerStatsManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    public void joined(Player player) {
        long now = System.currentTimeMillis();
        sessionStarted.put(player.getUniqueId(), now);
        PlayerProfile profile = plugin.getSkillManager().profile(player.getUniqueId());
        profile.setLastKnownName(player.getName());
        cacheAuthenticatedHead(player);
        updatePosition(player);
    }

    public void quit(Player player) {
        flushSession(player.getUniqueId());
        positions.remove(player.getUniqueId());
    }

    /** Adds the elapsed online session into persistent playtime. */
    public void flushSession(UUID uuid) {
        Long started = sessionStarted.remove(uuid);
        if (started != null) {
            plugin.getSkillManager().profile(uuid)
                    .addPlaytimeMillis(System.currentTimeMillis() - started);
        }
    }

    /** Persistent playtime plus the live, not-yet-flushed session. */
    public long playtime(UUID uuid) {
        long persisted = plugin.getSkillManager().profile(uuid).playtimeMillis();
        Long started = sessionStarted.get(uuid);
        return started == null ? persisted : persisted + (System.currentTimeMillis() - started);
    }

    public void updatePosition(Player player) {
        var location = player.getLocation(); // called only from the player's own event thread
        positions.put(player.getUniqueId(), new PlayerPosition(
                player.getUniqueId(), player.getName(), location.getWorld().getName(),
                location.getX(), location.getY(), location.getZ()));
    }

    public List<PlayerPosition> positions() {
        return new ArrayList<>(positions.values());
    }

    /** Diagnostics for /farmmem. */
    public int positionCount() {
        return positions.size();
    }

    public int headCacheSize() {
        return headCache.size();
    }

    /**
     * Returns a cached skin head, or a plain Steve head when that player has not
     * been online during this server session. Never performs an external lookup.
     */
    public org.bukkit.inventory.ItemStack cachedHead(UUID uuid) {
        org.bukkit.inventory.ItemStack cached = headCache.get(uuid);
        if (cached != null) {
            return cached.clone();
        }

        // Rebuild from the texture URL captured during a previous login. Creating
        // a profile and setting its textures locally does not contact Mojang.
        PlayerProfile farmer = plugin.getSkillManager().profile(uuid);
        if (!farmer.skinUrl().isBlank()) {
            org.bukkit.inventory.ItemStack rebuilt = headFromUrl(
                    uuid, farmer.lastKnownName(), farmer.skinUrl());
            if (rebuilt != null) {
                headCache.put(uuid, rebuilt);
                return rebuilt.clone();
            }
        }
        return new org.bukkit.inventory.ItemStack(org.bukkit.Material.PLAYER_HEAD);
    }

    /**
     * Captures only a texture URL the authenticated login profile already has.
     * If the URL is absent (common in offline mode), use the default head — do
     * not pass an incomplete profile to SkullMeta, because CraftBukkit may try
     * to complete it against Mojang later.
     */
    private void cacheAuthenticatedHead(Player player) {
        try {
            org.bukkit.profile.PlayerProfile authenticated = player.getPlayerProfile();
            java.net.URL skin = authenticated.getTextures().getSkin();
            if (skin == null) {
                return; // zero Mojang calls is more important than a forced skin
            }
            String url = skin.toString();
            org.bukkit.inventory.ItemStack head = headFromUrl(
                    player.getUniqueId(), player.getName(), url);
            if (head != null) {
                headCache.put(player.getUniqueId(), head);
                plugin.getSkillManager().profile(player.getUniqueId()).setSkinUrl(url);
            }
        } catch (Throwable unsupported) {
            // Profile API differs on this build — the default head remains safe.
        }
    }

    /**
     * Builds a self-contained player head from a known texture URL. The profile
     * already has its texture before SkullMeta sees it, so no completion request
     * is scheduled against sessionserver.mojang.com.
     */
    private org.bukkit.inventory.ItemStack headFromUrl(UUID uuid, String name, String skinUrl) {
        try {
            org.bukkit.profile.PlayerProfile local =
                    org.bukkit.Bukkit.createPlayerProfile(uuid, name);
            org.bukkit.profile.PlayerTextures textures = local.getTextures();
            textures.setSkin(java.net.URI.create(skinUrl).toURL());
            local.setTextures(textures);

            org.bukkit.inventory.ItemStack head =
                    new org.bukkit.inventory.ItemStack(org.bukkit.Material.PLAYER_HEAD);
            // Hard cap: this cache used to grow forever with every unique
            // player who ever joined; clearing at the cap keeps it bounded.
            if (headCache.size() > 1024) {
                headCache.clear();
            }
            if (head.getItemMeta() instanceof org.bukkit.inventory.meta.SkullMeta meta) {
                meta.setOwnerProfile(local);
                head.setItemMeta(meta);
                return head;
            }
        } catch (Throwable invalidTexture) {
            // Invalid URL/profile — use a default head and never attempt lookup.
        }
        return null;
    }

    /**
     * Checkpoints every live session without ending it. Called before autosave so
     * a crash loses at most one autosave interval of playtime, not the whole session.
     */
    public void checkpointAll() {
        long now = System.currentTimeMillis();
        sessionStarted.forEach((uuid, started) -> {
            if (started < now && sessionStarted.replace(uuid, started, now)) {
                plugin.getSkillManager().profile(uuid).addPlaytimeMillis(now - started);
            }
        });
    }

    /** Flushes every online session before save/disable. */
    public void flushAll() {
        for (UUID uuid : new ArrayList<>(sessionStarted.keySet())) {
            flushSession(uuid);
        }
    }
}
