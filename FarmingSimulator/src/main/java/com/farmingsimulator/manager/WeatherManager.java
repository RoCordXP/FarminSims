package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropRarity;
import com.farmingsimulator.model.FarmWeather;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/** Several distinct fronts can share one weather event and one countdown. */
public class WeatherManager {
    private final FarmingSimulator plugin;
    private volatile List<FarmWeather> fronts = List.of();
    private volatile BossBar bossBar;
    private volatile long endsAt;
    private volatile long totalMillis;
    private int sweepTicks;
    private TaskHandle ticker;
    private TaskHandle cycler;
    private final Map<FarmWeather, TaskHandle> particleTasks = new EnumMap<>(FarmWeather.class);
    private final Set<UUID> rainedWorlds = ConcurrentHashMap.newKeySet();

    public WeatherManager(FarmingSimulator plugin) { this.plugin = plugin; }
    public FarmWeather active() { return fronts.isEmpty() ? null : fronts.get(0); }
    public List<FarmWeather> activeFronts() { return fronts; }
    public boolean isActive() { return !fronts.isEmpty(); }
    public boolean enabled() { return plugin.getConfig().getBoolean("weather.enabled", true); }
    private boolean hasAudience() { return !Bukkit.getOnlinePlayers().isEmpty(); }
    private boolean pauseWhenEmpty() { return plugin.getConfig().getBoolean("weather.require-players", true); }
    public long secondsLeft() {
        return isActive() ? Math.max(0L, (long) Math.ceil((endsAt - System.currentTimeMillis()) / 1000.0D)) : 0L;
    }
    public String displayName(FarmWeather weather) {
        String text = plugin.getLanguageManager().raw("weather.names." + weather.key());
        return text.isEmpty() ? weather.defaultName() : text;
    }
    public String activeNames() { return fronts.stream().map(this::displayName).collect(Collectors.joining(" + ")); }
    public CropRarity unlockedMutation() { return active() == null ? null : active().mutation(); }
    public double mutationChance(FarmWeather weather) {
        return Math.max(0.0D, Math.min(100.0D, plugin.getConfig().getDouble(
                "weather." + weather.key() + ".mutation-chance", weather.mutation().defaultChance())));
    }
    public void startCycle() {
        cancel(cycler);
        if (!enabled()) return;
        long ticks = Math.max(1L, plugin.getConfig().getLong("weather.interval-minutes", 30L)) * 1200L;
        cycler = plugin.getSched().runGlobalFixedRate(plugin, this::rollWeather, ticks, ticks);
    }
    /** Exclusive draw, not independent rolls: 2 fronts 10%, 3 fronts 5%, 4 fronts 1%, 5 fronts 0.5%. */
    private int rollCount() {
        double r = ThreadLocalRandom.current().nextDouble(100.0D);
        for (int count = 5; count >= 2; count--) {
            double fallback = switch (count) { case 5 -> 0.5D; case 4 -> 1.0D; case 3 -> 5.0D; default -> 10.0D; };
            double chance = Math.max(0.0D, plugin.getConfig().getDouble("weather.simultaneous." + count, fallback));
            if (r < chance) return count;
            r -= chance;
        }
        return 1;
    }
    private void rollWeather() {
        if (!enabled() || isActive() || !hasAudience()) return;
        List<FarmWeather> pool = new ArrayList<>();
        for (FarmWeather f : FarmWeather.values()) if (weight(f) > 0.0D) pool.add(f);
        int wanted = Math.min(rollCount(), pool.size());
        List<FarmWeather> selected = new ArrayList<>();
        while (selected.size() < wanted) {
            double roll = ThreadLocalRandom.current().nextDouble() * pool.stream().mapToDouble(this::weight).sum();
            FarmWeather pick = pool.get(pool.size() - 1);
            for (FarmWeather f : pool) { roll -= weight(f); if (roll < 0.0D) { pick = f; break; } }
            selected.add(pick);
            pool.remove(pick);
        }
        if (!selected.isEmpty()) begin(selected, selected.stream().mapToInt(this::durationSeconds).max().orElse(300));
    }
    private double weight(FarmWeather f) {
        return Math.max(0.0D, plugin.getConfig().getDouble("weather." + f.key() + ".weight", 1.0D));
    }
    public int durationSeconds(FarmWeather weather) {
        return Math.max(10, plugin.getConfig().getInt("weather." + weather.key() + ".duration-seconds",
                plugin.getConfig().getInt("weather.duration-seconds", 300)));
    }
    public void begin(FarmWeather weather, int seconds) { begin(List.of(weather), seconds); }
    public void begin(Collection<FarmWeather> selected, int seconds) {
        List<FarmWeather> next = selected.stream().distinct().limit(5).toList();
        if (next.isEmpty()) return;
        stop();
        fronts = next;
        totalMillis = Math.max(10, seconds) * 1000L;
        endsAt = System.currentTimeMillis() + totalMillis;
        sweepTicks = 0;
        BossBar bar = Bukkit.createBossBar(title(secondsLeft()), next.get(0).barColor(), BarStyle.SEGMENTED_12);
        bar.setProgress(1.0D);
        for (Player player : Bukkit.getOnlinePlayers()) bar.addPlayer(player);
        bar.setVisible(true);
        bossBar = bar;
        String names = activeNames();
        var multiplier = Placeholder.parsed("multiplier", next.size() == 1
                ? String.valueOf(plugin.getRareCropManager().multiplier(next.get(0).mutation())) : "stackable");
        for (Player player : Bukkit.getOnlinePlayers()) {
            var name = Placeholder.parsed("weather", names);
            var count = Placeholder.parsed("count", String.valueOf(next.size()));
            plugin.getLanguageManager().send(player, next.size() == 1 ? "weather.started" : "weather.started-multiple",
                    name, multiplier, count, Placeholder.parsed("minutes", String.valueOf(Math.max(1, seconds / 60))));
            plugin.getLanguageManager().title(player, "weather.title",
                    next.size() == 1 ? "weather.subtitle" : "weather.subtitle-multiple", name, multiplier, count);
            com.farmingsimulator.util.SoundUtil.play(player, plugin, plugin.getLanguageManager(), "weather-" + next.get(0).key());
        }
        for (FarmWeather f : next) startParticles(f);
        if (next.contains(FarmWeather.NATURAL)) startRain(seconds);
        ticker = plugin.getSched().runGlobalFixedRate(plugin, this::tick, 20L, 20L);
        blessStandingCrops();
    }
    private void tick() {
        if (!isActive()) return;
        if ((pauseWhenEmpty() && !hasAudience()) || secondsLeft() <= 0) { stop(); return; }
        BossBar bar = bossBar;
        if (bar != null) {
            bar.setProgress(Math.max(0.0D, Math.min(1.0D, (endsAt - System.currentTimeMillis()) / (double) totalMillis)));
            bar.setTitle(title(secondsLeft()));
            for (Player p : Bukkit.getOnlinePlayers()) if (!bar.getPlayers().contains(p)) bar.addPlayer(p);
        }
        int every = Math.max(5, plugin.getConfig().getInt("weather.sweep-interval-seconds", 20));
        if (++sweepTicks % every == 0) blessStandingCrops();
    }
    private String title(long seconds) {
        var line = plugin.getLanguageManager().parseItem(fronts.size() == 1 ? "weather.bossbar" : "weather.bossbar-multiple",
                Placeholder.parsed("weather", activeNames()),
                Placeholder.parsed("time", String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)),
                Placeholder.parsed("count", String.valueOf(fronts.size())),
                Placeholder.parsed("multiplier", fronts.size() == 1
                        ? String.valueOf(plugin.getRareCropManager().multiplier(fronts.get(0).mutation())) : "stackable"));
        return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().serialize(line);
    }
    public boolean stop() {
        List<FarmWeather> old = fronts;
        fronts = List.of();
        cancel(ticker); ticker = null;
        for (TaskHandle task : particleTasks.values()) cancel(task);
        particleTasks.clear();
        BossBar oldBar = bossBar;
        bossBar = null;
        if (oldBar != null) { oldBar.removeAll(); oldBar.setVisible(false); }
        stopRain();
        if (old.isEmpty()) return false;
        plugin.getRareCropManager().despawnWeatherMutations();
        String names = old.stream().map(this::displayName).collect(Collectors.joining(" + "));
        for (Player p : Bukkit.getOnlinePlayers()) plugin.getLanguageManager().send(p, "weather.ended", Placeholder.parsed("weather", names));
        return true;
    }
    /** A full quota still permits stacking new traits onto existing mutations. */
    public void blessStandingCrops() {
        if (!isActive() || (pauseWhenEmpty() && !hasAudience())) return;
        var registry = plugin.getFarmManager().blockMap().keySet();
        int capacity = Math.max(1, plugin.getRareCropManager().remainingCapacity());
        int sampleSize = Math.min(registry.size(), Math.max(40, capacity * Math.max(2,
                plugin.getConfig().getInt("weather.sweep-oversample", 6))));
        if (sampleSize <= 0) return;
        List<BlockKey> sample = new ArrayList<>(sampleSize);
        int seen = 0;
        for (BlockKey key : registry) {
            seen++;
            if (sample.size() < sampleSize) sample.add(key);
            else { int replacement = ThreadLocalRandom.current().nextInt(seen); if (replacement < sampleSize) sample.set(replacement, key); }
        }
        java.util.LinkedHashSet<BlockKey> targets = new java.util.LinkedHashSet<>(plugin.getRareCropManager().activeKeys());
        targets.addAll(sample);
        int perBatch = Math.max(8, plugin.getConfig().getInt("weather.sweep-batch", 40));
        double power = plugin.getConfig().getDouble("weather.standing-crop-power", 0.5D);
        int i = 0;
        for (BlockKey key : targets) {
            Location at = key.toLocation();
            if (at != null) plugin.getSched().runLater(plugin, at,
                    () -> { if (isActive()) plugin.getRareCropManager().rollOnStandingCrop(key, power); }, 1L + (i / perBatch) * 2L);
            i++;
        }
    }
    private void startParticles(FarmWeather f) {
        String name = plugin.getConfig().getString("weather." + f.key() + ".particle", f.defaultParticle());
        if (name == null || name.isBlank()) return;
        Particle particle;
        try {
            particle = Particle.valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
            if (particle.getDataType() != Void.class) return;
        } catch (IllegalArgumentException invalid) { plugin.getLogger().warning("Unknown weather particle: " + name); return; }
        int count = Math.min(32, Math.max(0, plugin.getConfig().getInt("weather." + f.key() + ".particle-count", f.defaultParticleCount())));
        long interval = Math.max(2L, plugin.getConfig().getLong("weather.particles.interval-ticks", 10L));
        double radius = Math.max(3, plugin.getConfig().getDouble("weather.particles.radius", 12));
        double height = Math.max(2, plugin.getConfig().getDouble("weather.particles.height", 8));
        particleTasks.put(f, plugin.getSched().runGlobalFixedRate(plugin, () -> {
            if (!fronts.contains(f)) return;
            for (PlayerStatsManager.PlayerPosition p : plugin.getPlayerStatsManager().positions()) {
                World world = Bukkit.getWorld(p.world());
                if (world == null) continue;
                plugin.getSched().runAt(plugin, new Location(world, p.x(), p.y(), p.z()), () -> {
                    if (!fronts.contains(f)) return;
                    var random = ThreadLocalRandom.current();
                    for (int i = 0; i < count; i++) world.spawnParticle(particle,
                            p.x() + random.nextDouble(-radius, radius), p.y() + 2 + random.nextDouble(height),
                            p.z() + random.nextDouble(-radius, radius), 1, 0, 0, 0, 0);
                });
            }
        }, interval, interval));
    }
    private void startRain(int seconds) {
        if (!plugin.getConfig().getBoolean("weather.natural.vanilla-rain", true)) return;
        Set<String> worlds = new java.util.HashSet<>();
        plugin.getPlayerStatsManager().positions().forEach(p -> worlds.add(p.world()));
        for (String name : worlds) {
            World world = Bukkit.getWorld(name);
            if (world != null && !world.hasStorm()) {
                world.setStorm(true);
                world.setWeatherDuration(Math.max(10, seconds) * 20);
                rainedWorlds.add(world.getUID());
            }
        }
    }
    private void stopRain() {
        for (UUID id : rainedWorlds) { World world = Bukkit.getWorld(id); if (world != null) world.setStorm(false); }
        rainedWorlds.clear();
    }
    public void shutdown() { stop(); cancel(cycler); cycler = null; }
    private static void cancel(TaskHandle handle) { if (handle != null) try { handle.cancel(); } catch (Throwable ignored) { } }
}
