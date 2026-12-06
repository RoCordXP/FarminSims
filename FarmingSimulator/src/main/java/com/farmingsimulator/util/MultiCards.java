package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.Progression;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * Multiplier cards: a sheet of paper that carries a number. Right-click it to
 * add that number to your multiplier.
 *
 * <p>Two kinds exist. A <b>permanent</b> card feeds the half of the multiplier
 * that survives rebirth; a <b>non-permanent</b> card feeds the half that a
 * rebirth wipes. The kind and amount live in the item's persistent data, so
 * renaming the card in an anvil cannot change what it is worth.</p>
 */
public final class MultiCards {

    public enum Kind {
        PERMANENT("permanent"),
        TEMPORARY("temporary");

        private final String key;

        Kind(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public static Kind fromKey(String key) {
            for (Kind kind : values()) {
                if (kind.key.equals(key)) {
                    return kind;
                }
            }
            return null;
        }
    }

    /** What a card item is worth. */
    public record Card(Kind kind, double amount) {
    }

    private MultiCards() {
    }

    public static ItemStack create(FarmingSimulator plugin, Kind kind, double amount) {
        LanguageManager lang = plugin.getLanguageManager();
        var value = Placeholder.parsed("amount", Progression.format(amount));

        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("cards.name-" + kind.key(), value));
        meta.lore(lang.parseItemList("cards.lore-" + kind.key(), value));
        meta.setEnchantmentGlintOverride(true);

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(plugin.getKeys().multiCardKind(), PersistentDataType.STRING, kind.key());
        pdc.set(plugin.getKeys().multiCardAmount(), PersistentDataType.DOUBLE, amount);
        item.setItemMeta(meta);
        return item;
    }

    /** @return the card an item represents, or {@code null} when it is not one */
    public static Card read(FarmingSimulator plugin, ItemStack item) {
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) {
            return null;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String kind = pdc.get(plugin.getKeys().multiCardKind(), PersistentDataType.STRING);
        Double amount = pdc.get(plugin.getKeys().multiCardAmount(), PersistentDataType.DOUBLE);
        if (kind == null || amount == null) {
            return null;
        }
        Kind parsed = Kind.fromKey(kind);
        if (parsed == null || amount.isNaN() || amount.isInfinite() || amount <= 0.0D) {
            return null;
        }
        return new Card(parsed, amount);
    }
}
