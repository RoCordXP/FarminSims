package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetTransferBook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A tradeable head; its server-side receipt, not its name or lore, decides what pet it grants. */
public final class PortablePetItems {
    private PortablePetItems() { }

    public static ItemStack create(FarmingSimulator plugin, PetTransferBook.Voucher voucher) {
        OwnedPet pet = voucher.pet();
        ItemStack head = plugin.getPets().icon(pet, false, false);
        ItemMeta meta = head.getItemMeta();
        List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
        lore.add(Component.empty());
        lore.addAll(plugin.getLanguageManager().parseItemList("pets.portable-lore",
                Placeholder.unparsed("serial", voucher.token().toString().substring(0, 8))));
        meta.lore(lore);
        meta.getPersistentDataContainer().set(plugin.getKeys().petItemToken(),
                PersistentDataType.STRING, voucher.token().toString());
        head.setItemMeta(meta);
        head.setAmount(1);
        return head;
    }

    /** Malformed receipts are still marked, so they cannot be placed as decoration. */
    public static boolean marked(FarmingSimulator plugin, ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer()
                        .has(plugin.getKeys().petItemToken(), PersistentDataType.STRING);
    }

    public static UUID token(FarmingSimulator plugin, ItemStack item) {
        if (item == null || item.getType() != Material.PLAYER_HEAD || !marked(plugin, item)) return null;
        try {
            return UUID.fromString(item.getItemMeta().getPersistentDataContainer()
                    .get(plugin.getKeys().petItemToken(), PersistentDataType.STRING));
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return null;
        }
    }
}