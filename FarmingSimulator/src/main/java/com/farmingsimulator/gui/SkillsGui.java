package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.SkillType;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code /skills} upgrade terminal.
 *
 * <p>A 6-row chest laid out like a modern talent panel: a wallet summary up top,
 * the five skills spread across the middle row with live progress bars, and a
 * tinted glass frame that shifts colour depending on whether a node is maxed,
 * affordable or still out of reach.</p>
 */
public class SkillsGui implements InventoryHolder {

    /** Centre-row slots, one per skill. */
    /** Two rows of five: the original skills on the first, the second five below them. */
    private static final int[] SKILL_SLOTS = {20, 21, 22, 23, 24, 29, 30, 31, 32, 33};
    private static final int WALLET_SLOT = 4;
    private static final int INFO_SLOT = 49;
    private static final int SIZE = 54;

    private final FarmingSimulator plugin;
    private final Player viewer;
    private final Map<Integer, SkillType> slotIndex = new LinkedHashMap<>();
    private Inventory inventory;

    public SkillsGui(FarmingSimulator plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    public Map<Integer, SkillType> slotIndex() {
        return slotIndex;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        LanguageManager lang = plugin.getLanguageManager();
        this.inventory = Bukkit.createInventory(this, SIZE, lang.parseItem("skills.gui-title"));
        render();
        viewer.openInventory(inventory);
    }

    /** Rebuilds every icon — called on open and after each purchase. */
    public void render() {
        LanguageManager lang = plugin.getLanguageManager();
        PlayerProfile profile = plugin.getSkillManager().profile(viewer.getUniqueId());

        inventory.clear();
        slotIndex.clear();

        // Frame
        ItemStack edge = pane(lang.raw("skills.frame-material"), "GRAY_STAINED_GLASS_PANE");
        ItemStack accent = pane(lang.raw("skills.accent-material"), "LIME_STAINED_GLASS_PANE");
        for (int slot = 0; slot < SIZE; slot++) {
            boolean border = slot < 9 || slot >= SIZE - 9 || slot % 9 == 0 || slot % 9 == 8;
            if (border) {
                inventory.setItem(slot, (slot % 2 == 0) ? accent : edge);
            }
        }

        // Wallet
        inventory.setItem(WALLET_SLOT, walletIcon(profile));

        // Skills
        SkillType[] skills = SkillType.values();
        for (int i = 0; i < skills.length && i < SKILL_SLOTS.length; i++) {
            int slot = SKILL_SLOTS[i];
            inventory.setItem(slot, skillIcon(skills[i], profile));
            slotIndex.put(slot, skills[i]);
        }

        // Footer hint
        inventory.setItem(INFO_SLOT, infoIcon(profile));
    }

    // ─── Icons ───

    private ItemStack walletIcon(PlayerProfile profile) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = new ItemStack(resolve(lang.raw("skills.wallet-material"), "SUNFLOWER"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("skills.wallet-name",
                Placeholder.parsed("coins", String.valueOf(profile.coins()))));
        meta.lore(lang.parseItemList("skills.wallet-lore",
                Placeholder.parsed("coins", String.valueOf(profile.coins())),
                Placeholder.parsed("earned", String.valueOf(profile.lifetimeEarned())),
                Placeholder.parsed("mastery", String.valueOf(profile.totalLevels())),
                Placeholder.parsed("mastery_max", String.valueOf(maxMastery()))));
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack skillIcon(SkillType skill, PlayerProfile profile) {
        LanguageManager lang = plugin.getLanguageManager();
        int level = profile.level(skill);
        boolean maxed = level >= skill.maxLevel();
        int nextCost = maxed ? 0 : skill.costFor(level + 1);
        boolean affordable = !maxed && profile.coins() >= nextCost;

        ItemStack item = new ItemStack(resolve(skill.iconMaterial(), "PAPER"));
        ItemMeta meta = item.getItemMeta();

        String statusKey = maxed ? "skills.status-maxed"
                : affordable ? "skills.status-ready" : "skills.status-locked";

        meta.displayName(lang.parseItem("skills.entry-name",
                Placeholder.parsed("skill", skillName(skill)),
                Placeholder.parsed("level", String.valueOf(level)),
                Placeholder.parsed("max", String.valueOf(skill.maxLevel()))));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        lore.add(lang.parseItem("skills.entry-bar",
                Placeholder.parsed("bar", progressBar(level, skill.maxLevel()))));
        lore.add(Component.empty());
        lore.add(lang.parseItem("skills.entry-perk",
                Placeholder.parsed("perk", describe(lang, skill, "perk", level))));
        lore.add(lang.parseItem("skills.entry-penalty",
                Placeholder.parsed("penalty", describe(lang, skill, "penalty", level))));
        lore.add(Component.empty());
        lore.add(lang.parseItem("skills.entry-desc",
                Placeholder.parsed("desc", lang.raw("skills.descriptions." + skill.key()))));
        lore.add(Component.empty());

        if (maxed) {
            lore.add(lang.parseItem(statusKey));
        } else {
            lore.add(lang.parseItem("skills.entry-next",
                    Placeholder.parsed("next", String.valueOf(level + 1)),
                    Placeholder.parsed("perk", describe(lang, skill, "perk", level + 1)),
                    Placeholder.parsed("penalty", describe(lang, skill, "penalty", level + 1))));
            lore.add(lang.parseItem("skills.entry-cost",
                    Placeholder.parsed("cost", String.valueOf(nextCost))));
            lore.add(Component.empty());
            lore.add(lang.parseItem(statusKey));
        }

        meta.lore(lore);
        if (maxed || affordable) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack infoIcon(PlayerProfile profile) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = new ItemStack(resolve(lang.raw("skills.info-material"), "BOOK"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("skills.info-name"));
        meta.lore(lang.parseItemList("skills.info-lore",
                Placeholder.parsed("chance", trim(plugin.getSkillManager().baseCoinChance())),
                Placeholder.parsed("mastery", String.valueOf(profile.totalLevels())),
                Placeholder.parsed("mastery_max", String.valueOf(maxMastery()))));
        item.setItemMeta(meta);
        return item;
    }

    // ─── Helpers ───

    /** Renders a tactile ■■■□□ style progress bar straight from language.yml. */
    private String progressBar(int level, int max) {
        LanguageManager lang = plugin.getLanguageManager();
        String filled = orDefault(lang.raw("skills.bar-filled"), "■");
        String empty = orDefault(lang.raw("skills.bar-empty"), "□");
        StringBuilder bar = new StringBuilder();
        for (int i = 0; i < max; i++) {
            bar.append(i < level ? filled : empty);
        }
        return bar.toString();
    }

    /** "+20% yield" style text for a given level. */
    private String describe(LanguageManager lang, SkillType skill, String kind, int level) {
        double perUnit = kind.equals("perk") ? skill.perkPerLevel() : skill.penaltyPerLevel();
        String template = lang.raw("skills." + kind + "s." + skill.key());
        String value = trim(perUnit * level);
        if (template.isEmpty()) {
            return value;
        }
        return template.replace("<value>", value);
    }

    private String skillName(SkillType skill) {
        String name = plugin.getLanguageManager().raw("skills.names." + skill.key());
        return name.isEmpty() ? skill.key() : name;
    }

    private int maxMastery() {
        int total = 0;
        for (SkillType skill : SkillType.values()) {
            total += skill.maxLevel();
        }
        return total;
    }

    private ItemStack pane(String configured, String fallback) {
        ItemStack pane = new ItemStack(resolve(configured, fallback));
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.empty());
        pane.setItemMeta(meta);
        return pane;
    }

    private Material resolve(String name, String fallback) {
        if (name == null || name.isBlank()) {
            return Materials.resolve(fallback, "PAPER");
        }
        Material material = Material.matchMaterial(name.trim().toUpperCase(java.util.Locale.ROOT));
        return material != null ? material : Materials.resolve(fallback, "PAPER");
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /** Drops a trailing ".0" so "20.0" prints as "20". */
    private static String trim(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }
}
