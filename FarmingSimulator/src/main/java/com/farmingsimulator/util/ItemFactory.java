package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.CropType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds and identifies every custom item (selection wand, smart farm blocks,
 * tuned hoes) and reads their PersistentDataContainer stamps.
 */
public final class ItemFactory {

    private ItemFactory() {
    }

    // ─── Selection wand ───

    public static ItemStack createWand(FarmingSimulator plugin) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack wand = new ItemStack(Materials.WAND_ITEM);
        ItemMeta meta = wand.getItemMeta();
        meta.displayName(lang.parseItem("items.wand-name"));
        meta.lore(spaced(lang.parseItemList("items.wand-lore")));
        meta.getPersistentDataContainer().set(plugin.getKeys().farmWand(), PersistentDataType.BYTE, (byte) 1);
        meta.setEnchantmentGlintOverride(true);
        wand.setItemMeta(meta);
        return wand;
    }

    public static boolean isWand(FarmingSimulator plugin, ItemStack item) {
        return item != null
                && item.getType() == Materials.WAND_ITEM
                && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer()
                .has(plugin.getKeys().farmWand(), PersistentDataType.BYTE);
    }

    // ─── Chest drop wand ───

    /** The marker wand handed out by {@code /chestwand <tier>}. */
    public static ItemStack createChestWand(FarmingSimulator plugin,
                                            com.farmingsimulator.model.ChestTier tier) {
        LanguageManager lang = plugin.getLanguageManager();
        String tierName = plugin.getChestDropManager().displayName(tier);
        ItemStack wand = new ItemStack(Materials.resolve("BLAZE_ROD", "STICK"));
        ItemMeta meta = wand.getItemMeta();
        meta.displayName(lang.parseItem("items.chestwand-name", Placeholder.parsed("tier", tierName)));
        meta.lore(spaced(lang.parseItemList("items.chestwand-lore",
                Placeholder.parsed("tier", tierName))));
        meta.getPersistentDataContainer().set(
                plugin.getKeys().chestWand(), PersistentDataType.STRING, tier.key());
        meta.setEnchantmentGlintOverride(true);
        wand.setItemMeta(meta);
        return wand;
    }

    /** @return the tier stamped on a chest wand, or null. */
    public static com.farmingsimulator.model.ChestTier getChestWandTier(
            FarmingSimulator plugin, ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        String key = item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().chestWand(), PersistentDataType.STRING);
        return com.farmingsimulator.model.ChestTier.fromKey(key).orElse(null);
    }

    // ─── Smart farm block item ───

    public static ItemStack createFarmBlock(FarmingSimulator plugin, CropType crop, int amount) {
        return createFarmBlock(plugin, crop, amount, false);
    }

    /**
     * Builds a smart farm block item.
     *
     * @param safe true for peace soil — it grows crops identically, but anyone
     *             standing on it is immune to PvP
     */
    public static ItemStack createFarmBlock(FarmingSimulator plugin, CropType crop, int amount, boolean safe) {
        LanguageManager lang = plugin.getLanguageManager();
        String cropName = displayName(plugin, crop);
        // Farmland for tilled crops, soul sand for nether wart, grass block for flowers.
        ItemStack block = new ItemStack(crop.soil().item(), Math.max(1, Math.min(64, amount)));
        ItemMeta meta = block.getItemMeta();
        meta.displayName(lang.parseItem(safe ? "items.farmblock-safe-name" : "items.farmblock-name",
                Placeholder.parsed("crop", cropName)));
        meta.lore(spaced(lang.parseItemList(safe ? "items.farmblock-safe-lore" : "items.farmblock-lore",
                Placeholder.parsed("crop", cropName))));
        meta.getPersistentDataContainer().set(plugin.getKeys().farmBlockCrop(), PersistentDataType.STRING, crop.key());
        if (safe) {
            meta.getPersistentDataContainer().set(plugin.getKeys().farmBlockSafe(), PersistentDataType.BYTE, (byte) 1);
        }
        meta.setEnchantmentGlintOverride(true);
        block.setItemMeta(meta);
        return block;
    }

    /** @return true when this farm block item is peace soil. */
    public static boolean isSafeFarmBlock(FarmingSimulator plugin, ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer()
                .has(plugin.getKeys().farmBlockSafe(), PersistentDataType.BYTE);
    }

    public static CropType getFarmBlockCrop(FarmingSimulator plugin, ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        String cropKey = item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().farmBlockCrop(), PersistentDataType.STRING);
        CropType crop = CropType.fromKey(cropKey).orElse(null);
        // The stamped item must still BE the soil that crop needs.
        return crop != null && item.getType() == crop.soil().item() ? crop : null;
    }

    // ─── Tuned hoes ───

    public static boolean isHoe(ItemStack item) {
        return item != null && item.getType().name().endsWith("_HOE");
    }

    /** Crop key stamped on the hoe via /farmtune (e.g. {@code "wheat"}), or null. */
    public static String getHoeCrop(FarmingSimulator plugin, ItemStack item) {
        if (!isHoe(item) || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().farmCrop(), PersistentDataType.STRING);
    }

    /** Fortune level stamped on the hoe via /farmtune, or null. */
    public static Integer getHoeFortune(FarmingSimulator plugin, ItemStack item) {
        if (!isHoe(item) || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().farmFortune(), PersistentDataType.INTEGER);
    }

    // ─── Compact two-column hoe lore ───

    /**
     * Renders the tight crop/level table instead of a wall of text:
     *
     * <pre>
     *  Crop            Level
     *  Wheat             1
     *  Carrots           2
     * </pre>
     *
     * Column width is driven by {@code settings.lore-column-width} so server
     * owners can retune the alignment from config.yml.
     */
    public static List<Component> buildHoeLore(FarmingSimulator plugin, Map<CropType, Integer> bindings) {
        LanguageManager lang = plugin.getLanguageManager();
        List<Component> lore = new ArrayList<>();
        int width = Math.max(6, plugin.getConfig().getInt("settings.lore-column-width", 16));

        lore.add(Component.empty()); // one clean blank line between the name and the table

        lore.add(lang.parseItem("items.hoe-lore-header",
                Placeholder.parsed("crop", pad(lang.raw("items.hoe-column-crop"), width)),
                Placeholder.parsed("level", lang.raw("items.hoe-column-level"))));

        for (Map.Entry<CropType, Integer> entry : bindings.entrySet()) {
            lore.add(lang.parseItem("items.hoe-lore-entry",
                    Placeholder.parsed("crop", pad(displayName(plugin, entry.getKey()), width)),
                    Placeholder.parsed("level", String.valueOf(entry.getValue()))));
        }
        return lore;
    }

    /** Prefixes a blank line so the item name is always separated from its lore. */
    public static List<Component> spaced(List<Component> lines) {
        List<Component> out = new ArrayList<>(lines.size() + 1);
        out.add(Component.empty());
        out.addAll(lines);
        return out;
    }

    /** Right-pads with spaces so the two lore columns line up. */
    public static String pad(String text, int width) {
        String value = text == null ? "" : text;
        if (value.length() >= width) {
            return value;
        }
        return value + " ".repeat(width - value.length());
    }

    /** Localised, friendly crop name for chat and item lore. */
    public static String displayName(FarmingSimulator plugin, CropType crop) {
        String name = plugin.getLanguageManager().raw("crops.names." + crop.key());
        return name.isEmpty() ? crop.key() : name;
    }
}
