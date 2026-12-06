package com.farmingsimulator.gui;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/**
 * The few building blocks the three pet panels share.
 *
 * <p>There is deliberately no "frame" here any more. The old panels filled every border slot with
 * alternating lime and gray glass; that is gone. What remains is a nameless black accent for the
 * crate's corners, a coloured <i>state</i> pane that explains itself when hovered, and a ghost
 * marker for an empty slot that is a dye, not glass.</p>
 */
final class PetGuiKit {

    private PetGuiKit() {
    }

    /** A nameless glass pane. Only {@link #accent()} and {@link #state} are built from it. */
    private static ItemStack pane(Material material, Component name, List<Component> lore) {
        ItemStack pane = new ItemStack(material);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(name == null ? Component.empty() : name);
        if (lore != null) {
            meta.lore(lore);
        }
        pane.setItemMeta(meta);
        return pane;
    }

    /** The one decorative piece: black, nameless — used in the crate's four corners. */
    static ItemStack accent() {
        return pane(Material.BLACK_STAINED_GLASS_PANE, null, null);
    }

    /**
     * A colour-coded bracket. Its colour is the message (lime = ready, orange = short of something,
     * red = blocked, gray = nothing yet) and its hover text spells it out.
     */
    static ItemStack state(Material colour, Component name, List<Component> lore) {
        return pane(colour, name, lore);
    }

    /** An empty-slot marker: a dim dye rather than a pane of glass. */
    static ItemStack ghost(Component name, List<Component> lore) {
        return item(Material.GRAY_DYE, name, lore, false);
    }

    static ItemStack item(Material material, Component name, List<Component> lore, boolean glint) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(name);
        if (lore != null) {
            meta.lore(lore);
        }
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }
}
