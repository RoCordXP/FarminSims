package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.PlayerProfile;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.farmingsimulator.util.SoundUtil;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Unified, low-RAM manager for:
 * <ol>
 *   <li><b>PvP Combat Tag</b> — 15s countdown, glowing effect, reset on hit,
 *       blocks entering non-farmland safe zones.</li>
 *   <li><b>Combat-Log & Admin Jail</b> — 10-minute sentence on combat quit,
 *       blocks all commands, crash/restart safe via atomic {@code jails.json}.</li>
 *   <li><b>Newbie Protection</b> — PvP damage immunity for new players with a
 *       live BossBar countdown.</li>
 * </ol>
 *
 * <p><b>Memory design:</b> Uses a single 1-second ticker across online players
 * rather than per-player scheduled tasks, and eagerly frees all BossBar and
 * map references on player quit or timer expiry.</p>
 */
public class CombatJailManager {

    /** Prison spawn point configured by {@code /farmjailset}. */
    public record JailLocation(String world, double x, double y, double z, float yaw, float pitch) {
        public Location toLocation() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        public String pretty() {
            return world + " @ " + (int) Math.floor(x) + ", " + (int) Math.floor(y) + ", " + (int) Math.floor(z);
        }
    }

    /** Persistent jail sentence for a player, including where to send them back. */
    public static final class JailSentence {
        final UUID uuid;
        volatile String name;
        volatile int remainingSeconds;
        volatile int totalSeconds;
        volatile String reason;
        /** Where the player stood just before being jailed; null -> world spawn. */
        volatile String returnWorld;
        volatile double returnX, returnY, returnZ;
        volatile float returnYaw, returnPitch;
        volatile boolean hasReturn;

        public JailSentence(UUID uuid, String name, int remainingSeconds, int totalSeconds, String reason) {
            this.uuid = uuid;
            this.name = name == null ? "Unknown" : name;
            this.remainingSeconds = Math.max(1, remainingSeconds);
            this.totalSeconds = Math.max(this.remainingSeconds, totalSeconds);
            this.reason = reason == null ? "COMBAT_LOG" : reason;
        }

        /** Remembers the exact spot the player was standing in before being jailed. */
        void captureReturnLocation(Location location) {
            if (location == null || location.getWorld() == null) {
                return;
            }
            this.returnWorld = location.getWorld().getName();
            this.returnX = location.getX();
            this.returnY = location.getY();
            this.returnZ = location.getZ();
            this.returnYaw = location.getYaw();
            this.returnPitch = location.getPitch();
            this.hasReturn = true;
        }

        /** @return the pre-jail location, or null when it is unavailable. */
        public Location returnLocation() {
            if (!hasReturn || returnWorld == null) {
                return null;
            }
            World world = Bukkit.getWorld(returnWorld);
            if (world == null) {
                return null; // world unloaded/renamed -> caller falls back to spawn
            }
            return new Location(world, returnX, returnY, returnZ, returnYaw, returnPitch);
        }

        public UUID uuid() {
            return uuid;
        }

        public String name() {
            return name;
        }

        public int remainingSeconds() {
            return remainingSeconds;
        }

        public int totalSeconds() {
            return totalSeconds;
        }

        public String reason() {
            return reason;
        }
    }

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    /** Active combat tags: Player UUID -> remaining seconds. */
    private final Map<UUID, Integer> combatSeconds = new ConcurrentHashMap<>();
    /** Active jail sentences: Player UUID -> sentence (persisted in jails.json). */
    private final Map<UUID, JailSentence> sentences = new ConcurrentHashMap<>();
    /** Per-player newbie protection BossBars (only for online newbies). */
    private final Map<UUID, BossBar> newbieBars = new ConcurrentHashMap<>();
    /** Per-player jail BossBars (only for online inmates). */
    private final Map<UUID, BossBar> jailBars = new ConcurrentHashMap<>();

    private volatile JailLocation jailLocation;
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private TaskHandle ticker;
    private int tickCounter = 0;

    public CombatJailManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("jails.json");
    }

    // ─── Lifecycle ───

    public void start() {
        shuttingDown.set(false);
        if (ticker != null) {
            ticker.cancel();
        }
        ticker = plugin.getSched().runGlobalFixedRate(plugin, this::tickSecond, 20L, 20L);
    }

    public void shutdown() {
        // Mark shutting down FIRST so PlayerQuitEvent during server stop never
        // falsely punishes players who were in combat when the server restarted.
        shuttingDown.set(true);
        if (ticker != null) {
            try {
                ticker.cancel();
            } catch (Throwable ignored) {
            }
            ticker = null;
        }
        // Clear combat glowing from online players before shutdown.
        for (UUID uuid : new ArrayList<>(combatSeconds.keySet())) {
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) {
                setGlowingSafe(online, false);
            }
        }
        combatSeconds.clear();
        clearAllBars(newbieBars);
        clearAllBars(jailBars);
        save();
    }

    private void clearAllBars(Map<UUID, BossBar> map) {
        for (BossBar bar : map.values()) {
            try {
                bar.removeAll();
                bar.setVisible(false);
            } catch (Throwable ignored) {
            }
        }
        map.clear();
    }

    private void removeBar(Map<UUID, BossBar> map, UUID uuid) {
        BossBar bar = map.remove(uuid);
        if (bar != null) {
            try {
                bar.removeAll();
                bar.setVisible(false);
            } catch (Throwable ignored) {
            }
        }
    }

    // ─── 1. Combat Tag (15s + Glowing + Reset on Hit) ───

    public boolean combatTagEnabled() {
        return plugin.getConfig().getBoolean("protection.pvp.combat-tag.enabled", true);
    }

    public int configuredCombatSeconds() {
        return Math.max(1, plugin.getConfig().getInt("protection.pvp.combat-tag.duration-seconds", 15));
    }

    public boolean combatGlowEnabled() {
        return plugin.getConfig().getBoolean("protection.pvp.combat-tag.glow", true);
    }

    public boolean blockSafeZoneInCombat() {
        return plugin.getConfig().getBoolean("protection.pvp.combat-tag.block-safe-zone-entry", true);
    }

    /** Diagnostics for /farmmem. */
    public int combatTaggedCount() {
        return combatSeconds.size();
    }

    public boolean isInCombat(UUID uuid) {
        Integer left = combatSeconds.get(uuid);
        return left != null && left > 0;
    }

    public int combatSecondsLeft(UUID uuid) {
        return combatSeconds.getOrDefault(uuid, 0);
    }

    /**
     * Tags both attacker and victim into combat (or resets their timer back to
     * full {@code duration-seconds} if already in combat) and applies glowing.
     */
    public void tagCombat(Player attacker, Player victim) {
        if (!combatTagEnabled()) {
            return;
        }
        int duration = configuredCombatSeconds();
        applyCombatTag(attacker, duration);
        applyCombatTag(victim, duration);
    }

    private void applyCombatTag(Player player, int duration) {
        if (player == null || !player.isOnline()) {
            return;
        }
        boolean wasInCombat = isInCombat(player.getUniqueId());
        combatSeconds.put(player.getUniqueId(), duration);
        if (combatGlowEnabled()) {
            setGlowingSafe(player, true);
        }
        LanguageManager lang = plugin.getLanguageManager();
        if (!wasInCombat) {
            lang.send(player, "pvp.combat-tagged",
                    Placeholder.parsed("seconds", String.valueOf(duration)));
        }
        lang.actionbar(player, "pvp.combat-actionbar",
                Placeholder.parsed("seconds", String.valueOf(duration)));
    }

    public void clearCombatTag(Player player) {
        if (player == null) {
            return;
        }
        if (combatSeconds.remove(player.getUniqueId()) != null) {
            setGlowingSafe(player, false);
        }
    }

    private void setGlowingSafe(Player player, boolean glowing) {
        try {
            player.getScheduler().run(plugin, task -> {
                if (player.isGlowing() != glowing) {
                    player.setGlowing(glowing);
                }
            }, null);
        } catch (Throwable fallback) {
            try {
                player.setGlowing(glowing);
            } catch (Throwable ignored) {
            }
        }
    }

    // ─── 2. Jail System (Combat-Log 10m + /farmjailset + /farmjail + /farmunjail) ───

    public JailLocation jailLocation() {
        return jailLocation;
    }

    public void setJailLocation(Location loc) {
        this.jailLocation = new JailLocation(
                loc.getWorld().getName(),
                loc.getX(), loc.getY(), loc.getZ(),
                loc.getYaw(), loc.getPitch());
        save();
    }

    public boolean isJailed(UUID uuid) {
        JailSentence sentence = sentences.get(uuid);
        return sentence != null && sentence.remainingSeconds > 0;
    }

    public JailSentence sentenceOf(UUID uuid) {
        return sentences.get(uuid);
    }

    public List<JailSentence> activeSentences() {
        return new ArrayList<>(sentences.values());
    }

    public int combatLogJailSeconds() {
        return Math.max(10, plugin.getConfig().getInt("protection.pvp.jail.combat-log-seconds", 600));
    }

    public double jailRadius() {
        return Math.max(2.0D, plugin.getConfig().getDouble("protection.pvp.jail.radius", 5.0D));
    }

    /**
     * Jails a player (online or offline) and persists immediately so crashes or
     * restarts cannot lose the sentence.
     */
    public JailSentence jail(UUID uuid, String name, int seconds, String reason, Location returnFrom) {
        int clamped = Math.max(1, seconds);
        JailSentence sentence = new JailSentence(uuid, name, clamped, clamped, reason);
        // Remember exactly where the player stood so unjail can send them back.
        if (returnFrom != null) {
            sentence.captureReturnLocation(returnFrom.clone());
        }
        sentences.put(uuid, sentence);
        combatSeconds.remove(uuid);
        // Synchronous atomic save guarantees crash safety.
        save();

        Player online = Bukkit.getPlayer(uuid);
        if (online != null && online.isOnline()) {
            setGlowingSafe(online, false);
            teleportToJail(online);
            updateJailBar(online, sentence);
            plugin.getLanguageManager().send(online, "pvp.jailed-target",
                    Placeholder.parsed("time", formatDuration(clamped)),
                    Placeholder.parsed("reason", reason));
            SoundUtil.play(online, plugin, plugin.getLanguageManager(), "error");
        }
        return sentence;
    }

    /**
     * Releases a player from jail. @return true if they were jailed.
     */
    public boolean unjail(UUID uuid) {
        JailSentence removed = sentences.remove(uuid);
        removeBar(jailBars, uuid);
        if (removed == null) {
            return false;
        }
        save();
        Player online = Bukkit.getPlayer(uuid);
        if (online != null && online.isOnline()) {
            teleportToRelease(online, removed);
            plugin.getLanguageManager().send(online, "pvp.unjailed-target");
            SoundUtil.play(online, plugin, plugin.getLanguageManager(), "skill-upgrade");
        }
        return true;
    }

    public void teleportToJail(Player player) {
        JailLocation target = this.jailLocation;
        if (target == null) {
            return;
        }
        Location loc = target.toLocation();
        if (loc == null) {
            return;
        }
        teleportSafe(player, loc);
    }

    /**
     * Sends a released player back to the exact spot they were standing in
     * before being jailed. Falls back to world spawn when that world is gone.
     */
    private void teleportToRelease(Player player, JailSentence sentence) {
        Location back = sentence == null ? null : sentence.returnLocation();
        if (back != null && back.getWorld() != null) {
            // teleportAsync loads the destination chunk asynchronously — never
            // pre-load it synchronously, that stalls the main thread.
            teleportSafe(player, back);
            return;
        }
        World main = Bukkit.getWorlds().isEmpty() ? player.getWorld() : Bukkit.getWorlds().get(0);
        if (main != null) {
            teleportSafe(player, main.getSpawnLocation());
        }
    }

    private void teleportSafe(Player player, Location destination) {
        try {
            player.teleportAsync(destination);
        } catch (Throwable fallback) {
            plugin.getSched().runAt(plugin, destination, () -> player.teleport(destination));
        }
    }

    // ─── 3. Newbie Protection (Damage Immunity + BossBar) ───

    public boolean newbieProtectionEnabled() {
        return plugin.getConfig().getBoolean("protection.pvp.newbie-protection.enabled", true);
    }

    public int configuredNewbieSeconds() {
        return Math.max(10, plugin.getConfig().getInt("protection.pvp.newbie-protection.duration-seconds", 900));
    }

    /**
     * True when the player both has newbie protection time left AND has not
     * toggled their protection off via {@code /pvp protection off}.
     */
    public boolean hasNewbieProtection(UUID uuid) {
        if (!newbieProtectionEnabled()) {
            return false;
        }
        PlayerProfile profile = plugin.getSkillManager().profile(uuid);
        return profile.newbieSecondsLeft() > 0 && profile.newbieProtectionActive();
    }

    /** True when the player still has newbie protection seconds remaining on their timer. */
    public boolean hasNewbieTimeRemaining(UUID uuid) {
        if (!newbieProtectionEnabled()) {
            return false;
        }
        return plugin.getSkillManager().profile(uuid).newbieSecondsLeft() > 0;
    }

    public int newbieSecondsLeft(UUID uuid) {
        return plugin.getSkillManager().profile(uuid).newbieSecondsLeft();
    }

    /**
     * Toggles a player's newbie PvP immunity ON or OFF while their timer is
     * still running. Even when OFF, the timer continues counting down!
     */
    public void setNewbieProtectionActive(Player player, boolean active) {
        UUID uuid = player.getUniqueId();
        PlayerProfile profile = plugin.getSkillManager().profile(uuid);
        profile.setNewbieProtectionActive(active);
        if (active && profile.newbieSecondsLeft() > 0) {
            updateNewbieBar(player, profile.newbieSecondsLeft());
        } else {
            removeBar(newbieBars, uuid);
        }
        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
    }

    // ─── Player Join & Quit Hooks ───

    public void handleJoin(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerProfile profile = plugin.getSkillManager().profile(uuid);

        // Initialize newbie protection once for brand-new players.
        if (!profile.newbieInitialized()) {
            profile.setNewbieInitialized(true);
            if (newbieProtectionEnabled()) {
                int duration = configuredNewbieSeconds();
                profile.setNewbieSecondsLeft(duration);
                plugin.getLanguageManager().send(player, "pvp.newbie-started",
                        Placeholder.parsed("time", formatDuration(duration)));
            }
            plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
        }

        // Clear any stale glowing flag left over from a crash or disconnect.
        if (!isInCombat(uuid) && player.isGlowing()) {
            setGlowingSafe(player, false);
        }

        // If the player is serving a jail sentence (e.g. combat-logged earlier or across a restart),
        // immediately teleport them to the jail cell and show their countdown bar.
        JailSentence sentence = sentences.get(uuid);
        if (sentence != null && sentence.remainingSeconds > 0) {
            sentence.name = player.getName();
            teleportToJail(player);
            updateJailBar(player, sentence);
            plugin.getLanguageManager().send(player, "pvp.jailed-target",
                    Placeholder.parsed("time", formatDuration(sentence.remainingSeconds)),
                    Placeholder.parsed("reason", sentence.reason));
        }

        // If they still have newbie protection left, show the BossBar immediately.
        if (hasNewbieProtection(uuid)) {
            updateNewbieBar(player, profile.newbieSecondsLeft());
        }
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        // Free BossBar references immediately to prevent any RAM retention.
        removeBar(newbieBars, uuid);
        removeBar(jailBars, uuid);

        // If the server is shutting down normally, do NOT punish players in combat.
        if (shuttingDown.get()) {
            combatSeconds.remove(uuid);
            return;
        }

        // Combat-log check: quitting while tagged sends the player to jail for 10 minutes!
        Integer remainingCombat = combatSeconds.remove(uuid);
        if (remainingCombat != null && remainingCombat > 0) {
            try {
                player.setGlowing(false);
            } catch (Throwable ignored) {
            }
            if (plugin.getConfig().getBoolean("protection.pvp.jail.punish-combat-log", true)) {
                int jailSecs = combatLogJailSeconds();
                JailSentence sentence = new JailSentence(
                        uuid, player.getName(), jailSecs, jailSecs, "COMBAT_LOG");
                sentence.captureReturnLocation(player.getLocation().clone());
                sentences.put(uuid, sentence);
                // Synchronous atomic save so even an immediate server crash keeps the sentence.
                save();
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!online.equals(player)) {
                        plugin.getLanguageManager().send(online, "pvp.combat-log-broadcast",
                                Placeholder.parsed("player", player.getName()),
                                Placeholder.parsed("time", formatDuration(jailSecs)));
                    }
                }
            }
        }
    }

    // ─── Single 1-Second Global Ticker (Low-RAM) ───

    private void tickSecond() {
        if (shuttingDown.get()) {
            return;
        }
        tickCounter++;
        LanguageManager lang = plugin.getLanguageManager();
        boolean jailsDirty = false;

        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();

            // 1) Combat Tag countdown
            Integer combatLeft = combatSeconds.get(uuid);
            if (combatLeft != null) {
                int next = combatLeft - 1;
                if (next <= 0) {
                    combatSeconds.remove(uuid);
                    setGlowingSafe(player, false);
                    lang.send(player, "pvp.combat-expired");
                    lang.actionbar(player, "pvp.combat-expired-actionbar");
                } else {
                    combatSeconds.put(uuid, next);
                    if (combatGlowEnabled() && !player.isGlowing()) {
                        setGlowingSafe(player, true);
                    }
                    lang.actionbar(player, "pvp.combat-actionbar",
                            Placeholder.parsed("seconds", String.valueOf(next)));
                }
            }

            // 2) Jail sentence countdown & containment
            JailSentence sentence = sentences.get(uuid);
            if (sentence != null) {
                int next = sentence.remainingSeconds - 1;
                if (next <= 0) {
                    unjail(uuid);
                } else {
                    sentence.remainingSeconds = next;
                    jailsDirty = true;
                    updateJailBar(player, sentence);
                    enforceJailContainment(player);
                }
            }

            // 3) Newbie Protection countdown & BossBar
            // Even when toggled off via /pvp protection off, the timer STILL ticks down!
            if (newbieProtectionEnabled()) {
                PlayerProfile profile = plugin.getSkillManager().profile(uuid);
                int current = profile.newbieSecondsLeft();
                if (current > 0) {
                    int next = profile.tickNewbieSecond();
                    if (next <= 0) {
                        removeBar(newbieBars, uuid);
                        lang.send(player, "pvp.newbie-expired");
                    } else if (profile.newbieProtectionActive()) {
                        updateNewbieBar(player, next);
                    } else if (newbieBars.containsKey(uuid)) {
                        removeBar(newbieBars, uuid);
                    }
                } else if (newbieBars.containsKey(uuid)) {
                    removeBar(newbieBars, uuid);
                }
            }
        }

        // Flush jail timers to disk every 10 seconds if any online inmate ticked,
        // ensuring crash resilience without per-second disk I/O.
        if (jailsDirty && tickCounter % 10 == 0) {
            plugin.getSched().runAsync(plugin, this::save);
        }
    }

    private void enforceJailContainment(Player player) {
        JailLocation jail = this.jailLocation;
        if (jail == null) {
            return;
        }
        Location target = jail.toLocation();
        if (target == null) {
            return;
        }
        Location current = player.getLocation();
        double maxDist = jailRadius();
        if (current.getWorld() != target.getWorld()
                || current.distanceSquared(target) > maxDist * maxDist) {
            teleportSafe(player, target);
        }
    }

    private void updateNewbieBar(Player player, int remainingSeconds) {
        int total = Math.max(remainingSeconds, configuredNewbieSeconds());
        String title = legacyText("pvp.newbie-bossbar",
                Placeholder.parsed("time", formatDuration(remainingSeconds)));
        BossBar bar = newbieBars.computeIfAbsent(player.getUniqueId(), ignored -> {
            BarColor color = parseBarColor(
                    plugin.getConfig().getString("protection.pvp.newbie-protection.bossbar-color", "GREEN"),
                    BarColor.GREEN);
            BarStyle style = parseBarStyle(
                    plugin.getConfig().getString("protection.pvp.newbie-protection.bossbar-style", "SOLID"),
                    BarStyle.SOLID);
            BossBar created = Bukkit.createBossBar(title, color, style);
            created.addPlayer(player);
            created.setVisible(true);
            return created;
        });
        bar.setTitle(title);
        bar.setProgress(Math.max(0.0D, Math.min(1.0D, remainingSeconds / (double) total)));
    }

    private void updateJailBar(Player player, JailSentence sentence) {
        String title = legacyText("pvp.jail-bossbar",
                Placeholder.parsed("time", formatDuration(sentence.remainingSeconds)));
        BossBar bar = jailBars.computeIfAbsent(player.getUniqueId(), ignored -> {
            BossBar created = Bukkit.createBossBar(title, BarColor.RED, BarStyle.SOLID);
            created.addPlayer(player);
            created.setVisible(true);
            return created;
        });
        bar.setTitle(title);
        bar.setProgress(Math.max(0.0D, Math.min(1.0D,
                sentence.remainingSeconds / (double) Math.max(1, sentence.totalSeconds))));
    }

    private String legacyText(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... tags) {
        Component comp = plugin.getLanguageManager().parseItem(key, tags);
        return LegacyComponentSerializer.legacySection().serialize(comp);
    }

    private BarColor parseBarColor(String raw, BarColor fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return BarColor.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private BarStyle parseBarStyle(String raw, BarStyle fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return BarStyle.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    public static String formatDuration(int totalSeconds) {
        int clamped = Math.max(0, totalSeconds);
        int hours = clamped / 3600;
        int minutes = (clamped % 3600) / 60;
        int seconds = clamped % 60;
        if (hours > 0) {
            return String.format("%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%02d:%02d", minutes, seconds);
    }

    /**
     * Parses a duration argument such as {@code 600}, {@code 10m}, {@code 30s},
     * {@code 1h}. Plain integers are treated as seconds (or minutes if
     * configured).
     */
    public static int parseDurationSeconds(String raw) {
        if (raw == null || raw.isBlank()) {
            return -1;
        }
        String text = raw.trim().toLowerCase(Locale.ROOT);
        int multiplier = 1;
        if (text.endsWith("s")) {
            text = text.substring(0, text.length() - 1).trim();
            multiplier = 1;
        } else if (text.endsWith("m")) {
            text = text.substring(0, text.length() - 1).trim();
            multiplier = 60;
        } else if (text.endsWith("h")) {
            text = text.substring(0, text.length() - 1).trim();
            multiplier = 3600;
        } else if (text.endsWith("d")) {
            text = text.substring(0, text.length() - 1).trim();
            multiplier = 86400;
        }
        try {
            long parsed = Long.parseLong(text);
            if (parsed <= 0L) {
                return -1;
            }
            return (int) Math.min(86400L * 30L, parsed * multiplier);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    // ─── Persistence (jails.json) ───

    @SuppressWarnings("unused")
    private static class SentenceDTO {
        String uuid;
        String name;
        int remainingSeconds;
        int totalSeconds;
        String reason;
        String returnWorld;
        Double returnX;
        Double returnY;
        Double returnZ;
        Float returnYaw;
        Float returnPitch;
    }

    @SuppressWarnings("unused")
    private static class JailFile {
        int version = 1;
        JailLocation jailLocation;
        List<SentenceDTO> sentences = new ArrayList<>();
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            JailFile data = gson.fromJson(reader, JailFile.class);
            if (data == null) {
                return;
            }
            this.jailLocation = data.jailLocation;
            if (data.sentences != null) {
                for (SentenceDTO dto : data.sentences) {
                    try {
                        UUID uuid = UUID.fromString(dto.uuid);
                        if (dto.remainingSeconds > 0) {
                            JailSentence sentence = new JailSentence(
                                    uuid, dto.name, dto.remainingSeconds, dto.totalSeconds, dto.reason);
                            if (dto.returnWorld != null && dto.returnX != null) {
                                Location back = new Location(
                                        Bukkit.getWorld(dto.returnWorld),
                                        dto.returnX, dto.returnY, dto.returnZ,
                                        dto.returnYaw == null ? 0.0F : dto.returnYaw,
                                        dto.returnPitch == null ? 0.0F : dto.returnPitch);
                                if (back.getWorld() != null) {
                                    sentence.captureReturnLocation(back);
                                }
                            }
                            sentences.put(uuid, sentence);
                        }
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            plugin.getLogger().info("Loaded jail spawn (" + (jailLocation != null ? jailLocation.pretty() : "unset")
                    + ") and " + sentences.size() + " active jail sentence(s) from jails.json");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load jails.json", e);
        }
    }

    public synchronized void save() {
        JailFile data = new JailFile();
        data.jailLocation = this.jailLocation;
        for (JailSentence sentence : sentences.values()) {
            if (sentence.remainingSeconds <= 0) {
                continue;
            }
            SentenceDTO dto = new SentenceDTO();
            dto.uuid = sentence.uuid.toString();
            dto.name = sentence.name;
            dto.remainingSeconds = sentence.remainingSeconds;
            dto.totalSeconds = sentence.totalSeconds;
            dto.reason = sentence.reason;
            Location back = sentence.returnLocation();
            if (back != null && back.getWorld() != null) {
                dto.returnWorld = back.getWorld().getName();
                dto.returnX = back.getX();
                dto.returnY = back.getY();
                dto.returnZ = back.getZ();
                dto.returnYaw = back.getYaw();
                dto.returnPitch = back.getPitch();
            }
            data.sentences.add(dto);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("jails.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(data, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save jails.json", e);
        }
    }
}
