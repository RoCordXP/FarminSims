package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.WeaponArchetype;
import com.farmingsimulator.model.WeaponStat;
import com.farmingsimulator.weapon.WeaponSkill;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads, writes and formats MMOItems-style weapon statistics.
 *
 * <p>Stats are per-archetype, configurable under
 * {@code legendary.archetypes.<key>.<stat>}, and gain an <b>affinity bonus</b>
 * when the weapon carries the skill its archetype is naturally strongest
 * with — that is what makes a sword truly a Twin Fang blade, an axe a God
 * Lightning conduit, and so on.</p>
 */
public final class WeaponStats {

    private WeaponStats() {
    }

    /** Stat values for an archetype, with the affinity bonus folded in. */
    public static Map<WeaponStat, Double> values(FarmingSimulator plugin,
                                                 WeaponArchetype archetype,
                                                 Set<WeaponSkill> skills) {
        boolean affinity = archetype.hasAffinity(skills);
        double bonus = affinity
                ? 1.0D + Math.max(0, plugin.getConfig().getInt("legendary.affinity-bonus-percent", 25)) / 100.0D
                : 1.0D;
        String base = "legendary.archetypes." + archetype.key() + ".";

        Map<WeaponStat, Double> stats = new LinkedHashMap<>();
        stats.put(WeaponStat.PVP_DAMAGE,
                plugin.getConfig().getDouble(base + "pvp-damage", archetype.pvpDamage()) * bonus);
        stats.put(WeaponStat.PVE_DAMAGE,
                plugin.getConfig().getDouble(base + "pve-damage", archetype.pveDamage()) * bonus);
        stats.put(WeaponStat.CRIT_CHANCE,
                plugin.getConfig().getDouble(base + "crit-chance", archetype.critChance()) * bonus);
        stats.put(WeaponStat.CRIT_MULTIPLIER,
                plugin.getConfig().getDouble(base + "crit-multiplier", archetype.critMultiplier()));
        stats.put(WeaponStat.LIFE_STEAL,
                plugin.getConfig().getDouble(base + "life-steal", archetype.lifeSteal()) * bonus);
        return stats;
    }

    /**
     * Writes the archetype's stat block into the item's PDC (MMOItems key names).
     *
     * @return true when anything changed
     */
    public static boolean apply(FarmingSimulator plugin, ItemStack item,
                                WeaponArchetype archetype, Set<WeaponSkill> skills) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        boolean changed = false;
        for (Map.Entry<WeaponStat, Double> entry : values(plugin, archetype, skills).entrySet()) {
            NamespacedKey key = new NamespacedKey(plugin, entry.getKey().pdcKey());
            Double current = meta.getPersistentDataContainer().get(key, PersistentDataType.DOUBLE);
            double wanted = round2(entry.getValue());
            if (current == null || Math.abs(current - wanted) > 0.001D) {
                meta.getPersistentDataContainer().set(key, PersistentDataType.DOUBLE, wanted);
                changed = true;
            }
        }
        if (changed) {
            item.setItemMeta(meta);
        }
        return changed;
    }

    /** Reads the stat block from an item. Missing stats read as 0. */
    public static Map<WeaponStat, Double> read(FarmingSimulator plugin, ItemStack item) {
        Map<WeaponStat, Double> stats = new LinkedHashMap<>();
        if (item == null || !item.hasItemMeta()) {
            return stats;
        }
        var pdc = item.getItemMeta().getPersistentDataContainer();
        for (WeaponStat stat : WeaponStat.values()) {
            NamespacedKey key = new NamespacedKey(plugin, stat.pdcKey());
            Double value = pdc.get(key, PersistentDataType.DOUBLE);
            stats.put(stat, value == null ? 0.0D : value);
        }
        return stats;
    }

    public static double get(Map<WeaponStat, Double> stats, WeaponStat stat) {
        return stats.getOrDefault(stat, 0.0D);
    }

    /** One rendered lore row: {display name, formatted value}. */
    public record StatLine(String name, String value) { }

    /** Every stat with a non-zero value, in enum order, ready for lore. */
    public static List<StatLine> describe(FarmingSimulator plugin, ItemStack item) {
        Map<WeaponStat, Double> stats = read(plugin, item);
        List<StatLine> lines = new ArrayList<>();
        for (WeaponStat stat : WeaponStat.values()) {
            double value = get(stats, stat);
            if (value > 0.0D) {
                String name = plugin.getLanguageManager().raw(stat.languageKey());
                lines.add(new StatLine(name.isEmpty() ? stat.pdcKey() : name, stat.format(value)));
            }
        }
        return lines;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0D) / 100.0D;
    }
}
