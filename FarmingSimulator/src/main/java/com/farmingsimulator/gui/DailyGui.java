package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.DailyRewardManager;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.DailyReward;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.util.Materials;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The {@code /daily} calendar.
 *
 * <p>A 6-row chest laid out as a real month grid: a live countdown clock and
 * streak banner across the header, then every day of the current month rendered
 * as its own gift. States are colour-coded — claimed, available today, missed,
 * or still locked.</p>
 *
 * <p>The clock ticks once a second on the viewer's own entity scheduler, so it
 * stays accurate (and Folia-safe) for as long as the menu is open.</p>
 */
public class DailyGui implements InventoryHolder {

    private static final int SIZE = 54;
    private static final int CLOCK_SLOT = 4;
    private static final int STREAK_SLOT = 0;
    private static final int INFO_SLOT = 8;
    private static final int FIRST_DAY_SLOT = 9;

    private final FarmingSimulator plugin;
    private final Player viewer;
    private final Map<Integer, Integer> slotToDay = new HashMap<>();
    private Inventory inventory;
    private com.farminglib.core.SchedulerAdapter.TaskHandle ticker;

    public DailyGui(FarmingSimulator plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    public Map<Integer, Integer> slotToDay() {
        return slotToDay;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        LanguageManager lang = plugin.getLanguageManager();
        DailyRewardManager daily = plugin.getDailyRewardManager();
        this.inventory = Bukkit.createInventory(this, SIZE,
                lang.parseItem("daily.gui-title", Placeholder.parsed("month", daily.monthName())));
        render();
        viewer.openInventory(inventory);
        startTicker();
    }

    /** One-second clock refresh; cancelled the moment the menu closes. */
    private void startTicker() {
        ticker = plugin.getSched().runAtFixedRateFor(plugin, viewer, () -> {
            if (inventory == null || !inventory.getViewers().contains(viewer)) {
                stopTicker();
                return;
            }
            inventory.setItem(CLOCK_SLOT, clockIcon());
        }, 20L, 20L);
    }

    public void stopTicker() {
        if (ticker != null) {
            try {
                ticker.cancel();
            } catch (Throwable ignored) {
                // already finished
            }
            ticker = null;
        }
    }

    // ─── Rendering ───

    public void render() {
        LanguageManager lang = plugin.getLanguageManager();
        DailyRewardManager daily = plugin.getDailyRewardManager();
        PlayerProfile profile = plugin.getSkillManager().profile(viewer.getUniqueId());
        profile.ensureMonth(daily.monthKey());

        inventory.clear();
        slotToDay.clear();

        ItemStack edge = pane(lang.raw("daily.frame-material"), "GRAY_STAINED_GLASS_PANE");
        for (int slot = 0; slot < 9; slot++) {
            inventory.setItem(slot, edge);
        }
        for (int slot = SIZE - 9; slot < SIZE; slot++) {
            inventory.setItem(slot, edge);
        }

        inventory.setItem(CLOCK_SLOT, clockIcon());
        inventory.setItem(STREAK_SLOT, streakIcon(profile));
        inventory.setItem(INFO_SLOT, infoIcon(profile));

        int today = daily.today().getDayOfMonth();
        int days = daily.daysThisMonth();
        for (int day = 1; day <= days; day++) {
            int slot = FIRST_DAY_SLOT + (day - 1);
            if (slot >= SIZE - 9) {
                break; // never spill into the footer frame
            }
            inventory.setItem(slot, dayIcon(daily.rewardFor(day), day, today, profile));
            slotToDay.put(slot, day);
        }
    }

    private ItemStack clockIcon() {
        LanguageManager lang = plugin.getLanguageManager();
        DailyRewardManager daily = plugin.getDailyRewardManager();
        ItemStack item = new ItemStack(resolve(lang.raw("daily.clock-material"), "CLOCK"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("daily.clock-name",
                Placeholder.parsed("countdown", daily.countdown())));
        meta.lore(lang.parseItemList("daily.clock-lore",
                Placeholder.parsed("countdown", daily.countdown()),
                Placeholder.parsed("month", daily.monthName()),
                Placeholder.parsed("zone", daily.zone().getId())));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack streakIcon(PlayerProfile profile) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = new ItemStack(resolve(lang.raw("daily.streak-material"), "NETHER_STAR"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("daily.streak-name",
                Placeholder.parsed("streak", String.valueOf(profile.streak()))));
        meta.lore(lang.parseItemList("daily.streak-lore",
                Placeholder.parsed("streak", String.valueOf(profile.streak())),
                Placeholder.parsed("total", String.valueOf(profile.totalClaims())),
                Placeholder.parsed("coins", String.valueOf(profile.coins()))));
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack infoIcon(PlayerProfile profile) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = new ItemStack(resolve(lang.raw("daily.info-material"), "BOOK"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("daily.info-name"));
        meta.lore(lang.parseItemList("daily.info-lore",
                Placeholder.parsed("claimed", String.valueOf(profile.claimedDays().size())),
                Placeholder.parsed("days", String.valueOf(plugin.getDailyRewardManager().daysThisMonth()))));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack dayIcon(DailyReward reward, int day, int today, PlayerProfile profile) {
        LanguageManager lang = plugin.getLanguageManager();
        boolean claimed = profile.hasClaimed(day);
        boolean isToday = day == today;
        boolean past = day < today;

        String stateKey;
        Material material;
        if (claimed) {
            stateKey = "daily.state-claimed";
            material = resolve(lang.raw("daily.claimed-material"), "LIME_STAINED_GLASS_PANE");
        } else if (isToday) {
            stateKey = "daily.state-available";
            material = resolve(lang.raw(reward.milestone()
                    ? "daily.milestone-material" : "daily.coin-material"), "SUNFLOWER");
        } else if (past) {
            stateKey = "daily.state-missed";
            material = resolve(lang.raw("daily.missed-material"), "RED_STAINED_GLASS_PANE");
        } else {
            stateKey = "daily.state-locked";
            material = resolve(lang.raw("daily.locked-material"), "GRAY_STAINED_GLASS_PANE");
        }

        ItemStack item = new ItemStack(material, 1);
        ItemMeta meta = item.getItemMeta();

        String nameKey = reward.milestone() ? "daily.day-name-milestone" : "daily.day-name";
        meta.displayName(lang.parseItem(nameKey, Placeholder.parsed("day", String.valueOf(day))));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        lore.add(lang.parseItem("daily.reward-coins",
                Placeholder.parsed("coins", String.valueOf(reward.base()))));
        if (reward.hasBonus()) {
            lore.add(lang.parseItem("daily.reward-bonus",
                    Placeholder.parsed("bonus", String.valueOf(reward.bonus())),
                    Placeholder.parsed("total", String.valueOf(reward.total()))));
            lore.add(lang.parseItem("daily.milestone-tag"));
        }
        lore.add(Component.empty());
        lore.add(lang.parseItem(stateKey));

        meta.lore(lore);
        if (isToday && !claimed) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    // ─── Helpers ───

    private ItemStack pane(String configured, String fallback) {
        ItemStack pane = new ItemStack(resolve(configured, fallback));
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.empty());
        pane.setItemMeta(meta);
        return pane;
    }

    private Material resolve(String name, String fallback) {
        Material material = name == null || name.isBlank()
                ? null
                : Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
        return material != null ? material : Materials.resolve(fallback, "PAPER");
    }
}
