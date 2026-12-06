package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.WeaponArchetype;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Enchantment loadouts for legendary weapons.
 *
 * <p>Every archetype receives a balanced set tuned to its fighting style, with
 * the headline {@code sharpness} level reaching up to
 * {@code legendary.max-sharpness-level} (40 by default) — far beyond the vanilla
 * cap of 5. Levels above the vanilla maximum are perfectly legal in an
 * {@code ItemMeta}; they simply render with their real number.</p>
 *
 * <p>All registry lookups are alias-tolerant ({@code sharpness} ↔
 * {@code DAMAGE_ALL}) and fully guarded, so a renamed enchantment in a future
 * Minecraft release degrades into "skip that line" rather than an exception.</p>
 */
public final class WeaponEnchants {

    private WeaponEnchants() {
    }

    /**
     * Applies the archetype's enchantment loadout to {@code item}.
     *
     * <p>Idempotent: enchantments already at the target level are left alone,
     * so re-forging never duplicates or downgrades.</p>
     *
     * @return true when anything changed
     */
    public static boolean apply(FarmingSimulator plugin, ItemStack item, WeaponArchetype archetype) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        Map<Enchantment, Integer> loadout = loadout(plugin, archetype);
        if (loadout.isEmpty()) {
            return false;
        }
        Map<Enchantment, Integer> current = item.getEnchantments();
        boolean changed = false;
        for (Map.Entry<Enchantment, Integer> entry : loadout.entrySet()) {
            Integer have = current.get(entry.getKey());
            if (have == null || have < entry.getValue()) {
                try {
                    // addUnsafeEnchantment deliberately ignores the vanilla level
                    // cap — that is precisely how Sharpness reaches level 40.
                    item.addUnsafeEnchantment(entry.getKey(), entry.getValue());
                    changed = true;
                } catch (Throwable rejected) {
                    // A future build refusing this enchantment must never break forging.
                }
            }
        }
        if (changed) {
            hideEnchantTooltip(item); // keep the tooltip clean: custom lore shows them instead
        }
        return changed;
    }

    /** The balanced loadout for an archetype, sharpness clamped to the configured cap. */
    public static Map<Enchantment, Integer> loadout(FarmingSimulator plugin, WeaponArchetype archetype) {
        int sharpnessCap = Math.max(1, plugin.getConfig().getInt("legendary.max-sharpness-level", 40));
        int sharpness = archetype.sharpness() > 0
                ? Math.min(sharpnessCap, archetype.sharpness()) : 0;
        int fireAspect = archetype.fireAspect();

        Map<Enchantment, Integer> loadout = new LinkedHashMap<>();
        if (sharpness > 0) {
            put(loadout, resolve("sharpness", "DAMAGE_ALL", "SHARPNESS"), sharpness);
        }
        if (fireAspect > 0) {
            put(loadout, resolve("fire_aspect", "FIRE_ASPECT", "FIRE_ASPECT"), fireAspect);
        }

        switch (archetype) {
            case SWORD -> put(loadout, resolve("sweeping_edge", "SWEEPING", "SWEEPING_EDGE"), 3);
            case AXE -> put(loadout, resolve("efficiency", "DIG_SPEED", "EFFICIENCY"), 5);
            case MACE -> put(loadout, resolve("knockback", "KNOCKBACK"), 2);
            case TRIDENT -> {
                put(loadout, resolve("impaling", "IMPALING"), 10);
                put(loadout, resolve("loyalty", "LOYALTY"), 5);
            }
            case BOW -> {
                put(loadout, resolve("power", "ARROW_DAMAGE", "POWER"), 25);
                put(loadout, resolve("flame", "ARROW_FIRE", "FLAME"), 1);
                put(loadout, resolve("punch", "ARROW_KNOCKBACK", "PUNCH"), 2);
            }
            case CROSSBOW -> {
                put(loadout, resolve("multishot", "MULTISHOT"), 1);
                put(loadout, resolve("piercing", "PIERCING"), 8);
                put(loadout, resolve("quick_charge", "QUICK_CHARGE"), 3);
            }
            case HOE -> put(loadout, resolve("fortune", "LOOT_BONUS_BLOCKS", "FORTUNE"), 10);
            case SHOVEL -> {
                put(loadout, resolve("efficiency", "DIG_SPEED", "EFFICIENCY"), 8);
                put(loadout, resolve("fortune", "LOOT_BONUS_BLOCKS", "FORTUNE"), 6);
            }
            case PICKAXE -> {
                put(loadout, resolve("efficiency", "DIG_SPEED", "EFFICIENCY"), 8);
                put(loadout, resolve("fortune", "LOOT_BONUS_BLOCKS", "FORTUNE"), 6);
            }
            default -> {
            }
        }

        // Universal durability — every legendary tool keeps itself alive.
        if (archetype != WeaponArchetype.BOW && archetype != WeaponArchetype.CROSSBOW) {
            put(loadout, resolve("unbreaking", "DURABILITY", "UNBREAKING"), 3);
        } else {
            put(loadout, resolve("unbreaking", "DURABILITY", "UNBREAKING"), 3);
        }
        put(loadout, resolve("mending", "MENDING"), 1);
        return loadout;
    }

    /** One enchantment lore row: {@code Sharpness} : {@code XL}. */
    public record EnchantLine(String name, String level) { }

    /**
     * The item's enchantments as individual rows for the lore — one enchant per
     * line, formatted {@code <enchant>: <value>} exactly as requested, with the
     * level rendered as a Roman numeral the way vanilla does it.
     */
    public static List<EnchantLine> describeLines(ItemStack item) {
        List<EnchantLine> lines = new ArrayList<>();
        if (item == null || !item.hasItemMeta() || item.getEnchantments().isEmpty()) {
            return lines;
        }
        for (Map.Entry<Enchantment, Integer> entry : item.getEnchantments().entrySet()) {
            try {
                String name = PlainTextComponentSerializer.plainText()
                        .serialize(entry.getKey().displayName(1));
                if (!name.isBlank()) {
                    lines.add(new EnchantLine(name, roman(entry.getValue())));
                }
            } catch (Throwable ignored) {
                // Skip an enchantment whose display name cannot be rendered.
            }
        }
        return lines;
    }

    /**
     * Hides the vanilla enchantment list from the item tooltip while keeping
     * every effect active — the enchantments are re-declared through the
     * {@code enchantments} data component with {@code show_in_tooltip: false}.
     *
     * <p>Guarded: a server build without the data-component API simply keeps
     * showing the vanilla list instead of failing the forge.</p>
     */
    public static void hideEnchantTooltip(ItemStack item) {
        if (item == null || item.getEnchantments().isEmpty()) {
            return;
        }
        try {
            item.setData(io.papermc.paper.datacomponent.DataComponentTypes.ENCHANTMENTS,
                    io.papermc.paper.datacomponent.item.ItemEnchantments
                            .itemEnchantments(item.getEnchantments(), false));
        } catch (Throwable unsupported) {
            // Older runtime — enchantments remain visible, nothing breaks.
        }
    }

    /** Standard Roman numerals, e.g. 40 → {@code XL}, 25 → {@code XXV}. */
    public static String roman(int value) {
        if (value <= 0) {
            return "0";
        }
        int remaining = Math.min(value, 3999);
        int[] numbers = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 8, 5, 4, 1};
        String[] symbols = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "VIII", "V", "IV", "I"};
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < numbers.length; i++) {
            while (remaining >= numbers[i]) {
                out.append(symbols[i]);
                remaining -= numbers[i];
            }
        }
        return out.toString();
    }

    private static void put(Map<Enchantment, Integer> loadout, Enchantment enchantment, int level) {
        if (enchantment != null && level > 0) {
            loadout.put(enchantment, level);
        }
    }

    /** Resolves an enchantment by trying every known alias, or null. */
    private static Enchantment resolve(String... names) {
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            try {
                Enchantment hit = Enchantment.getByName(name);
                if (hit != null) {
                    return hit;
                }
            } catch (Throwable ignored) {
                // try the next alias
            }
            try {
                Enchantment hit = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(name.toLowerCase(java.util.Locale.ROOT)));
                if (hit != null) {
                    return hit;
                }
            } catch (Throwable ignored) {
                // registry shape differs on this build
            }
        }
        return null;
    }
}
