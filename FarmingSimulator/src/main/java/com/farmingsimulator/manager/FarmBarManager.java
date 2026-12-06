package com.farmingsimulator.manager;

import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.Progression;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The boss bar a farmer sees while farming: level, XP toward the next level and the
 * multiplier, shown from the first harvest and hidden a few seconds after the last.
 *
 * <p>It is also the one place that remembers <i>when each farmer last harvested</i>,
 * which the hunger protection reads — "farming" means "harvested recently".</p>
 *
 * <p>Each bar belongs to one player, is shown with Adventure's per-audience API and is
 * refreshed by a task on that player's own scheduler, so it is Folia-safe. Nothing is
 * created for a player who never farms.</p>
 */
public class FarmBarManager {

    private static final class Bar {
        final BossBar bar;
        volatile long lastTouch;
        volatile boolean shown;
        BossBar.Color color;
        TaskHandle task;
        int ticks;

        Bar(BossBar bar, BossBar.Color color) {
            this.bar = bar;
            this.color = color;
        }
    }

    private final FarmingSimulator plugin;
    private final Map<UUID, Bar> bars = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastFarm = new ConcurrentHashMap<>();

    public FarmBarManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    // ─── Configuration ───

    private boolean enabled() {
        return plugin.getConfig().getBoolean("farm-bar.enabled", true);
    }

    private long visibleMillis() {
        return Math.max(1L, plugin.getConfig().getLong("farm-bar.visible-seconds", 8L)) * 1000L;
    }

    private BossBar.Color baseColor() {
        return parse(plugin.getConfig().getString("farm-bar.color", "GREEN"), BossBar.Color.NAMES.value("green"),
                BossBar.Color.NAMES);
    }

    private BossBar.Overlay overlay() {
        return parse(plugin.getConfig().getString("farm-bar.overlay", "PROGRESS"), BossBar.Overlay.PROGRESS,
                BossBar.Overlay.NAMES);
    }

    private static <T extends Enum<T>> T parse(String name, T fallback, net.kyori.adventure.util.Index<String, T> index) {
        if (name == null) {
            return fallback;
        }
        T value = index.value(name.trim().toLowerCase(Locale.ROOT));
        return value == null ? fallback : value;
    }

    // ─── Farming state ───

    /** Epoch ms of the farmer's last harvest, or 0 when there has been none this session. */
    public long lastFarm(UUID uuid) {
        Long at = lastFarm.get(uuid);
        return at == null ? 0L : at;
    }

    // ─── The bar ───

    /** The farmer just harvested: remember it, and show or refresh their bar. */
    public void touch(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        lastFarm.put(id, now);
        if (!enabled()) {
            return;
        }
        Bar entry = bars.computeIfAbsent(id, key -> new Bar(
                BossBar.bossBar(net.kyori.adventure.text.Component.empty(), 0.0F, baseColor(), overlay()), baseColor()));
        entry.lastTouch = now;
        update(player, entry);
        if (!entry.shown) {
            entry.shown = true;
            player.showBossBar(entry.bar);
            entry.ticks = 0;
            entry.task = plugin.getSched().runAtFixedRateFor(plugin, player, () -> tick(player, entry), 10L, 10L);
        }
    }

    private void tick(Player player, Bar entry) {
        if (!player.isOnline() || bars.get(player.getUniqueId()) != entry) {
            cancel(entry);
            return;
        }
        if (System.currentTimeMillis() - entry.lastTouch > visibleMillis()) {
            hide(player, entry);
            return;
        }
        // Level, multiplier or XP may have changed from elsewhere (a card, /multiplier): keep it true.
        entry.ticks++;
        if (entry.ticks % 2 == 0) {
            update(player, entry);
        }
    }

    private void update(Player player, Bar entry) {
        PlayerProfile profile = plugin.getSkillManager().profile(player.getUniqueId());
        ProgressionManager progression = plugin.getProgression();
        int level = profile.farmLevel();
        boolean maxed = level >= Progression.MAX_LEVEL;
        long need = progression.xpNeeded(player.getUniqueId());
        long xp = profile.farmXp();
        double fraction = maxed ? 1.0D : need <= 0L ? 0.0D : Math.max(0.0D, Math.min(1.0D, xp / (double) need));

        TagResolver[] tags = {
                Placeholder.parsed("level", String.valueOf(level)),
                Placeholder.parsed("max", String.valueOf(Progression.MAX_LEVEL)),
                Placeholder.parsed("multiplier", Progression.format(progression.multiplier(player.getUniqueId()))),
                Placeholder.parsed("xp", String.valueOf(xp)),
                Placeholder.parsed("need", String.valueOf(need)),
                Placeholder.parsed("percent", String.valueOf((int) Math.floor(fraction * 100.0D))),
                Placeholder.parsed("rebirths", String.valueOf(profile.rebirths()))
        };
        entry.bar.name(plugin.getLanguageManager().parseItem(maxed ? "farmbar.title-max" : "farmbar.title", tags));
        entry.bar.progress((float) fraction);
        BossBar.Color wanted = maxed ? BossBar.Color.YELLOW : baseColor();
        if (wanted != entry.color) {
            entry.color = wanted;
            entry.bar.color(wanted);
        }
    }

    private void hide(Player player, Bar entry) {
        cancel(entry);
        if (entry.shown) {
            entry.shown = false;
            try {
                player.hideBossBar(entry.bar);
            } catch (Throwable ignored) {
                // the player is leaving
            }
        }
    }

    /** The farmer left: take their bar down and forget them. */
    public void remove(Player player) {
        UUID id = player.getUniqueId();
        Bar entry = bars.remove(id);
        if (entry != null) {
            hide(player, entry);
        }
        lastFarm.remove(id);
    }

    public void shutdown() {
        for (Map.Entry<UUID, Bar> each : new ArrayList<>(bars.entrySet())) {
            Player player = plugin.getServer().getPlayer(each.getKey());
            if (player != null) {
                hide(player, each.getValue());
            } else {
                cancel(each.getValue());
            }
        }
        bars.clear();
        lastFarm.clear();
    }

    private static void cancel(Bar entry) {
        TaskHandle handle = entry.task;
        entry.task = null;
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // already finished
            }
        }
    }
}
