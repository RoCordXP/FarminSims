package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.DailyCalendar;
import com.farmingsimulator.model.DailyReward;
import com.farmingsimulator.model.PlayerProfile;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Daily gift engine.
 *
 * <p>The calendar follows real-world wall-clock time and rolls over at exactly
 * <b>00:00</b> in the configured timezone — no "24 hours since you last claimed"
 * drift. A reward can be collected once per calendar day; miss a day and the
 * streak resets, but every other day of the month stays browsable in the GUI.</p>
 */
public class DailyRewardManager {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE;

    private final FarmingSimulator plugin;

    public DailyRewardManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    // ─── Clock ───

    /** Timezone driving the midnight rollover ({@code daily.timezone}, blank = server default). */
    public ZoneId zone() {
        String configured = plugin.getConfig().getString("daily.timezone", "");
        if (configured == null || configured.isBlank()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(configured.trim());
        } catch (Exception invalid) {
            return ZoneId.systemDefault();
        }
    }

    public LocalDate today() {
        return LocalDate.now(zone());
    }

    public String todayIso() {
        return today().format(ISO);
    }

    public String yesterdayIso() {
        return today().minusDays(1).format(ISO);
    }

    /** {@code "2026-11"} — the bucket a month's claim history lives in. */
    public String monthKey() {
        LocalDate date = today();
        return String.format("%04d-%02d", date.getYear(), date.getMonthValue());
    }

    /** Exact time remaining until the next 00:00 rollover. */
    public Duration untilReset() {
        LocalDateTime now = LocalDateTime.now(zone());
        LocalDateTime midnight = now.toLocalDate().plusDays(1).atStartOfDay();
        return Duration.between(now, midnight);
    }

    /** Formats the countdown as {@code HH:mm:ss}. */
    public String countdown() {
        Duration left = untilReset();
        long hours = left.toHours();
        long minutes = left.toMinutesPart();
        long seconds = left.toSecondsPart();
        return String.format("%02d:%02d:%02d", hours, minutes, seconds);
    }

    // ─── Calendar queries ───

    public DailyReward rewardFor(int day) {
        return DailyCalendar.rewardFor(day);
    }

    public int daysThisMonth() {
        LocalDate date = today();
        return DailyCalendar.daysIn(date.getYear(), date.getMonthValue());
    }

    public boolean canClaimToday(PlayerProfile profile) {
        profile.ensureMonth(monthKey());
        return !todayIso().equals(profile.lastClaimDate());
    }

    /** Result of a claim attempt, so the GUI can react without duplicating text. */
    public enum ClaimResult {
        GRANTED,
        ALREADY_CLAIMED,
        NOT_TODAY
    }

    /**
     * Claims {@code day}'s gift for the player. Only the current day is ever
     * claimable — past days are gone, future days are locked.
     */
    public ClaimResult claim(Player player, int day) {
        LocalDate date = today();
        if (day != date.getDayOfMonth()) {
            return ClaimResult.NOT_TODAY;
        }
        PlayerProfile profile = plugin.getSkillManager().profile(player.getUniqueId());
        if (!profile.claimToday(monthKey(), day, todayIso(), yesterdayIso())) {
            return ClaimResult.ALREADY_CLAIMED;
        }

        profile.addCoins(rewardFor(day).total());
        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
        return ClaimResult.GRANTED;
    }

    /** Localised month name for the GUI title. */
    public String monthName() {
        LocalDate date = today();
        String key = "daily.months." + date.getMonth().name().toLowerCase(java.util.Locale.ROOT);
        String name = plugin.getLanguageManager().raw(key);
        return name.isEmpty() ? date.getMonth().name() : name;
    }
}
