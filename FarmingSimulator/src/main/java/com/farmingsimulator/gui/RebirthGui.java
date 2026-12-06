package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.Progression;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/**
 * The {@code /rebirth} panel: a three-row chest with exactly one button.
 *
 * <p>The button reads the farmer's own numbers — level, rebirths, and what the
 * multiplier would become — and changes between a locked and a ready state.
 * Everything around it is decoration.</p>
 */
public class RebirthGui implements InventoryHolder {

    public static final int SIZE = 27;
    public static final int BUTTON_SLOT = 13;

    private final FarmingSimulator plugin;
    private final Player viewer;
    private Inventory inventory;

    public RebirthGui(FarmingSimulator plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        LanguageManager lang = plugin.getLanguageManager();
        this.inventory = Bukkit.createInventory(this, SIZE, lang.parseItem("rebirth.gui-title"));
        render();
        viewer.openInventory(inventory);
    }

    /** Rebuilds the panel — on open, and after a click so the button shows its new state. */
    public void render() {
        inventory.clear();
        ItemStack edge = pane(Material.GRAY_STAINED_GLASS_PANE);
        ItemStack accent = pane(Material.LIME_STAINED_GLASS_PANE);
        for (int slot = 0; slot < SIZE; slot++) {
            if (slot != BUTTON_SLOT) {
                inventory.setItem(slot, slot % 2 == 0 ? accent : edge);
            }
        }
        inventory.setItem(BUTTON_SLOT, button());
    }

    private ItemStack button() {
        LanguageManager lang = plugin.getLanguageManager();
        var progression = plugin.getProgression();

        boolean ready = progression.status(viewer).ready(); // level AND money AND Farm Coins
        TagResolver[] tags = progression.requirementTags(viewer);

        Material material = Material.matchMaterial(lang.raw(ready ? "rebirth.button-material-ready"
                : "rebirth.button-material-locked"));
        ItemStack item = new ItemStack(material != null ? material
                : (ready ? Material.NETHER_STAR : Material.BARRIER));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(lang.parseItem(ready ? "rebirth.button-name-ready" : "rebirth.button-name-locked", tags));
        List<Component> lore = lang.parseItemList(ready ? "rebirth.button-lore-ready" : "rebirth.button-lore-locked", tags);
        meta.lore(lore);
        if (ready) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack pane(Material material) {
        ItemStack pane = new ItemStack(material);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.empty());
        pane.setItemMeta(meta);
        return pane;
    }
}
