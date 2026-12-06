package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.List;

/** Only the centre button buys a page; reopening recalculates the player's next price. */
public final class PageUpgradeGui implements InventoryHolder {
    public static final int BUY_SLOT = 13;
    private final FarmingSimulator plugin;
    private final Player viewer;
    private Inventory inventory;
    public PageUpgradeGui(FarmingSimulator plugin, Player viewer) { this.plugin = plugin; this.viewer = viewer; }
    @Override public Inventory getInventory() { return inventory; }
    public void open() {
        inventory = Bukkit.createInventory(this, 27, Component.text("Inventory Pages"));
        render();
        viewer.openInventory(inventory);
    }
    public void render() {
        inventory.clear();
        var pages = plugin.getInventoryPages();
        int unlocked = pages.unlocked(viewer.getUniqueId());
        int max = Math.max(1, Math.min(10, plugin.getConfig().getInt("inventory-pages.max-pages", 10)));
        boolean maxed = unlocked >= max;
        inventory.setItem(4, PetGuiKit.item(Material.BOOK, Component.text("Unlocked: " + unlocked + "/" + max),
                List.of(Component.text("25 main-inventory slots per page."), Component.text("Hotbar, armour and offhand are shared.")), false));
        inventory.setItem(BUY_SLOT, PetGuiKit.item(maxed ? Material.BARRIER : Material.ENDER_CHEST,
                Component.text(maxed ? "Maximum pages reached" : "Unlock page " + (unlocked + 1)),
                maxed ? List.of(Component.text("You already own the maximum pages."))
                        : List.of(Component.text("Farm Coins: " + pages.coinPrice(viewer.getUniqueId())),
                                Component.text("Money: " + plugin.getVaultHook().format(pages.moneyPrice(viewer.getUniqueId()))),
                                Component.text("Click once to purchase.")), !maxed));
    }
}
