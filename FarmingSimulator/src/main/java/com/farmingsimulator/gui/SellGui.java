package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.ShopManager;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.util.ItemFactory;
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
import java.util.Locale;
import java.util.Map;

/**
 * The {@code /sell} market.
 *
 * <p>A 6-row board listing every sellable crop as a price ladder, cheapest
 * first. The content area is four rows of seven columns — <b>28 slots per
 * page</b> — so the full catalogue is paginated rather than silently truncated.
 * Navigation arrows sit in the footer and only light up when there is somewhere
 * to go.</p>
 *
 * <ul>
 *   <li><b>Left-click</b> a crop — sell a single unit.</li>
 *   <li><b>Shift-click</b> — sell every one of that crop in the inventory.</li>
 * </ul>
 */
public class SellGui implements InventoryHolder {

    private static final int SIZE = 54;
    private static final int WALLET_SLOT = 4;
    private static final int PREV_SLOT = 48;
    private static final int INFO_SLOT = 49;
    private static final int NEXT_SLOT = 50;

    /** Content area: rows 1-4, columns 1-7 (the frame owns columns 0 and 8). */
    private static final int[] CONTENT_SLOTS = buildContentSlots();
    private static final int PAGE_SIZE = CONTENT_SLOTS.length; // 28

    private final FarmingSimulator plugin;
    private final Player viewer;
    private final Map<Integer, CropType> slotIndex = new LinkedHashMap<>();
    private Inventory inventory;
    private int page;

    public SellGui(FarmingSimulator plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    private static int[] buildContentSlots() {
        List<Integer> slots = new ArrayList<>();
        for (int row = 1; row <= 4; row++) {
            for (int column = 1; column <= 7; column++) {
                slots.add(row * 9 + column);
            }
        }
        return slots.stream().mapToInt(Integer::intValue).toArray();
    }

    public Map<Integer, CropType> slotIndex() {
        return slotIndex;
    }

    public boolean isPreviousButton(int slot) {
        return slot == PREV_SLOT;
    }

    public boolean isNextButton(int slot) {
        return slot == NEXT_SLOT;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        this.inventory = Bukkit.createInventory(this, SIZE, title());
        render();
        viewer.openInventory(inventory);
    }

    // ─── Paging ───

    /** Every crop this server can sell, cheapest first. */
    private List<CropType> catalogue() {
        List<CropType> crops = new ArrayList<>(CropType.supportedValues());
        ShopManager shop = plugin.getShopManager();
        crops.sort((a, b) -> {
            int cmp = Integer.compare(shop.price(a), shop.price(b));
            return cmp != 0 ? cmp : a.key().compareTo(b.key());
        });
        return crops;
    }

    public int totalPages() {
        return Math.max(1, (int) Math.ceil(catalogue().size() / (double) PAGE_SIZE));
    }

    public boolean hasPrevious() {
        return page > 0;
    }

    public boolean hasNext() {
        return page < totalPages() - 1;
    }

    /**
     * Steps a page.
     *
     * <p>An open inventory's title cannot be mutated, so the view is rebuilt and
     * reopened. The holder instance stays the same, which keeps the click
     * listener bound to this exact GUI.</p>
     *
     * @return true when the page actually changed
     */
    public boolean turnPage(int delta) {
        int target = Math.max(0, Math.min(totalPages() - 1, page + delta));
        if (target == page) {
            return false;
        }
        page = target;
        this.inventory = Bukkit.createInventory(this, SIZE, title());
        render();
        viewer.openInventory(inventory);
        return true;
    }

    private Component title() {
        return plugin.getLanguageManager().parseItem("shop.gui-title",
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(totalPages())));
    }

    // ─── Rendering ───

    public void render() {
        LanguageManager lang = plugin.getLanguageManager();
        inventory.clear();
        slotIndex.clear();

        ItemStack edge = pane(lang.raw("shop.frame-material"), "GRAY_STAINED_GLASS_PANE");
        for (int slot = 0; slot < SIZE; slot++) {
            boolean border = slot < 9 || slot >= SIZE - 9 || slot % 9 == 0 || slot % 9 == 8;
            if (border) {
                inventory.setItem(slot, edge);
            }
        }
        inventory.setItem(WALLET_SLOT, walletIcon());
        inventory.setItem(INFO_SLOT, infoIcon());

        List<CropType> crops = catalogue();
        int start = page * PAGE_SIZE;
        for (int offset = 0; offset < PAGE_SIZE; offset++) {
            int index = start + offset;
            if (index >= crops.size()) {
                break;
            }
            int slot = CONTENT_SLOTS[offset];
            inventory.setItem(slot, cropIcon(crops.get(index)));
            slotIndex.put(slot, crops.get(index));
        }

        if (hasPrevious()) {
            inventory.setItem(PREV_SLOT, navIcon("shop.prev-name", "shop.prev-lore",
                    lang.raw("shop.prev-material"), "ARROW"));
        }
        if (hasNext()) {
            inventory.setItem(NEXT_SLOT, navIcon("shop.next-name", "shop.next-lore",
                    lang.raw("shop.next-material"), "ARROW"));
        }
    }

    private ItemStack navIcon(String nameKey, String loreKey, String material, String fallback) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = new ItemStack(resolve(material, fallback));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem(nameKey,
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(totalPages()))));
        meta.lore(lang.parseItemList(loreKey,
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(totalPages()))));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack cropIcon(CropType crop) {
        LanguageManager lang = plugin.getLanguageManager();
        ShopManager shop = plugin.getShopManager();
        int price = shop.price(crop);
        int held = shop.countAll(viewer, crop);
        long stackValue = (long) held * price;

        ItemStack item = new ItemStack(crop.yieldType(), Math.max(1, Math.min(64, held)));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("shop.entry-name",
                Placeholder.parsed("crop", ItemFactory.displayName(plugin, crop))));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        lore.add(lang.parseItem("shop.entry-tier",
                Placeholder.parsed("tier", tierName(crop))));
        lore.add(lang.parseItem("shop.entry-price",
                Placeholder.parsed("price", shop.formatValue(price)),
                Placeholder.parsed("currency", shop.currencyName())));
        lore.add(lang.parseItem("shop.entry-held",
                Placeholder.parsed("held", String.valueOf(held)),
                Placeholder.parsed("value", shop.formatValue(stackValue))));
        lore.add(Component.empty());
        if (held > 0) {
            lore.add(lang.parseItem("shop.entry-click"));
            lore.add(lang.parseItem("shop.entry-shift"));
        } else {
            lore.add(lang.parseItem("shop.entry-empty"));
        }

        meta.lore(lore);
        if (held > 0) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack walletIcon() {
        LanguageManager lang = plugin.getLanguageManager();
        ShopManager shop = plugin.getShopManager();
        String balance = shop.balanceOf(viewer);
        ItemStack item = new ItemStack(resolve(lang.raw("shop.wallet-material"), "SUNFLOWER"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("shop.wallet-name",
                Placeholder.parsed("coins", balance),
                Placeholder.parsed("currency", shop.currencyName())));
        meta.lore(lang.parseItemList("shop.wallet-lore",
                Placeholder.parsed("coins", balance),
                Placeholder.parsed("currency", shop.currencyName()),
                Placeholder.parsed("value", shop.formatValue(totalInventoryValue()))));
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack infoIcon() {
        LanguageManager lang = plugin.getLanguageManager();
        ShopManager shop = plugin.getShopManager();
        ItemStack item = new ItemStack(resolve(lang.raw("shop.info-material"), "KNOWLEDGE_BOOK"));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem("shop.info-name",
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(totalPages()))));
        meta.lore(lang.parseItemList("shop.info-lore",
                Placeholder.parsed("value", shop.formatValue(totalInventoryValue())),
                Placeholder.parsed("currency", shop.currencyName()),
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(totalPages())),
                Placeholder.parsed("crops", String.valueOf(catalogue().size()))));
        item.setItemMeta(meta);
        return item;
    }

    // ─── Helpers ───

    /** What everything sellable in the inventory is worth right now. */
    private long totalInventoryValue() {
        long total = 0L;
        ShopManager shop = plugin.getShopManager();
        for (CropType crop : CropType.supportedValues()) {
            total += (long) shop.countAll(viewer, crop) * shop.price(crop);
        }
        return total;
    }

    private String tierName(CropType crop) {
        String name = plugin.getLanguageManager().raw("shop.tiers." + plugin.getShopManager().tierKey(crop));
        return name.isEmpty() ? plugin.getShopManager().tierKey(crop) : name;
    }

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
