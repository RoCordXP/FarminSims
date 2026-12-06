package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.GemType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads and writes the five Infinite Stones on an item.
 *
 * <p>Gems are packed into one PDC string ({@code farm_gem}) so an item can
 * carry any combination, plus a byte flag ({@code farm_all_gem}) marking the
 * combined five-stone skill forged by {@code /farmallgemutil add}.</p>
 */
public final class GemBindings {

    private GemBindings() {
    }

    /** Ordered gem set stamped on {@code item}. */
    public static Set<GemType> read(FarmingSimulator plugin, ItemStack item) {
        Set<GemType> gems = new LinkedHashSet<>();
        if (item == null || !item.hasItemMeta()) {
            return gems;
        }
        String packed = item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().farmGem(), PersistentDataType.STRING);
        if (packed == null || packed.isBlank()) {
            return gems;
        }
        for (String entry : packed.split(";")) {
            GemType.fromKey(entry).ifPresent(gems::add);
        }
        return gems;
    }

    public static boolean isCombined(FarmingSimulator plugin, ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer()
                .has(plugin.getKeys().farmAllGem(), PersistentDataType.BYTE);
    }

    public static boolean hasAll(FarmingSimulator plugin, ItemStack item) {
        return read(plugin, item).size() >= GemType.values().length;
    }

    /** @return false when the item already carried that stone. */
    public static boolean add(FarmingSimulator plugin, ItemStack item, GemType gem) {
        Set<GemType> gems = new LinkedHashSet<>(read(plugin, item));
        if (!gems.add(gem)) {
            return false;
        }
        write(plugin, item, gems, isCombined(plugin, item));
        return true;
    }

    /** @return false when every stone was already present. */
    public static boolean addAll(FarmingSimulator plugin, ItemStack item) {
        Set<GemType> gems = new LinkedHashSet<>(read(plugin, item));
        boolean changed = false;
        for (GemType gem : GemType.values()) {
            changed |= gems.add(gem);
        }
        if (!changed && isCombined(plugin, item)) {
            return false;
        }
        write(plugin, item, gems, true);
        return true;
    }

    public static void clear(FarmingSimulator plugin, ItemStack item) {
        write(plugin, item, new LinkedHashSet<>(), false);
    }

    private static void write(FarmingSimulator plugin, ItemStack item,
                              Set<GemType> gems, boolean combined) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        if (gems.isEmpty()) {
            meta.getPersistentDataContainer().remove(plugin.getKeys().farmGem());
            meta.getPersistentDataContainer().remove(plugin.getKeys().farmAllGem());
            meta.lore(null);
            item.setItemMeta(meta);
            return;
        }
        StringBuilder packed = new StringBuilder();
        for (GemType gem : gems) {
            if (!packed.isEmpty()) {
                packed.append(';');
            }
            packed.append(gem.key());
        }
        meta.getPersistentDataContainer().set(
                plugin.getKeys().farmGem(), PersistentDataType.STRING, packed.toString());
        if (combined) {
            meta.getPersistentDataContainer().set(
                    plugin.getKeys().farmAllGem(), PersistentDataType.BYTE, (byte) 1);
        }
        // The item renames itself the moment a stone is socketed.
        meta.displayName(nameFor(plugin, gems, combined));
        meta.lore(lore(plugin, gems, combined));
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
    }

    /**
     * Socketing renames the item: one stone gives the item that stone's name in
     * its own colour, several stones become an arsenal, all five become the
     * combined nexus. Every template lives in language.yml.
     */
    private static net.kyori.adventure.text.Component nameFor(FarmingSimulator plugin,
                                                             Set<GemType> gems, boolean combined) {
        LanguageManager lang = plugin.getLanguageManager();
        if (combined) {
            return lang.parseItem("gem.name-combined");
        }
        if (gems.size() > 1) {
            return lang.parseItem("gem.name-multi",
                    Placeholder.parsed("count", String.valueOf(gems.size())));
        }
        GemType gem = gems.iterator().next();
        String raw = lang.raw("gem.names." + gem.key());
        if (raw.isEmpty()) {
            raw = gem.defaultName();
        }
        // Build a per-stone gradient from the stone's own colour.
        String mini = "<gradient:" + gem.colorHex() + ":#FFFFFF>" + raw + "</gradient>";
        return lang.parseString(mini);
    }

    /** Compact lore: header, one line per stone, activation hint. */
    private static List<Component> lore(FarmingSimulator plugin, Set<GemType> gems, boolean combined) {
        LanguageManager lang = plugin.getLanguageManager();
        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        if (combined) {
            lore.add(lang.parseItem("gem.combined-header"));
            for (GemType gem : GemType.values()) {
                lore.add(lang.parseItem("gem.combined-entry",
                        Placeholder.parsed("gem", lang.raw("gem.names." + gem.key()))));
            }
            lore.add(Component.empty());
            lore.add(lang.parseItem("gem.combined-hint"));
            return lore;
        }
        lore.add(lang.parseItem("gem.lore-header"));
        for (GemType gem : gems) {
            lore.add(lang.parseItem("gem.lore-entry",
                    Placeholder.parsed("gem", lang.raw("gem.names." + gem.key())),
                    Placeholder.parsed("effect", gem.defaultName())));
        }
        lore.add(Component.empty());
        lore.add(lang.parseItem("gem.lore-hint"));
        return lore;
    }
}
