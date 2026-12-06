package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.PetManager;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetGuiLayout;
import com.farmingsimulator.model.PetRules;
import com.farmingsimulator.model.PlayerPets;
import com.farmingsimulator.model.Progression;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /petinv}: every pet the farmer owns (up to 50), twenty-seven to a page.
 * <pre>
 *   ⓘ · · ◆ ◆ ◆ · · ⚙        information and the machine in the corners, the three worn pets between
 *   · · · · · · · · ·        a blank row of breathing space
 *   ▢ ▢ ▢ ▢ ▢ ▢ ▢ ▢ ▢        your pets, three rows
 *   · · · ◀ ▤ ▶ · · ·        paging, centred
 * </pre>
 * No glass at all — an empty worn slot is a dim dye, not a pane.
 *
 * <ul>
 *   <li><b>left-click</b> a pet — equip it, or unequip it if it is already worn</li>
 *   <li><b>right-click</b> — sell it for Farm Coins (asks twice, locked and worn pets refuse)</li>
 *   <li><b>shift + left-click</b> — withdraw an un-equipped, unlocked pet as a tradeable head item</li>
 *   <li><b>shift + right-click</b> — lock / unlock it against selling, withdrawing and fusing</li>
 * </ul>
 */
public class PetInventoryGui implements InventoryHolder {

    private static final String[] PLAN = PetGuiLayout.INVENTORY;
    public static final int SIZE = PetGuiLayout.size(PLAN);
    public static final int[] EQUIPPED_SLOTS = PetGuiLayout.slots(PLAN, 'e');
    public static final int INFO_SLOT = PetGuiLayout.slot(PLAN, 'i');
    public static final int MACHINE_SLOT = PetGuiLayout.slot(PLAN, 'm');
    public static final int PREV_SLOT = PetGuiLayout.slot(PLAN, 'P');
    public static final int NEXT_SLOT = PetGuiLayout.slot(PLAN, 'N');
    public static final int PAGE_SLOT = PetGuiLayout.slot(PLAN, 'g');
    public static final int[] LIST_SLOTS = PetGuiLayout.slots(PLAN, 'L');
    public static final int PER_PAGE = LIST_SLOTS.length;

    private final FarmingSimulator plugin;
    private final Player viewer;
    private final Map<Integer, UUID> petSlots = new HashMap<>();
    private final Map<Integer, UUID> equippedSlots = new HashMap<>();
    private Inventory inventory;
    private int page;
    private UUID pendingSell;
    private long pendingAt;

    public PetInventoryGui(FarmingSimulator plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public UUID petAt(int slot) {
        return petSlots.get(slot);
    }

    public UUID equippedAt(int slot) {
        return equippedSlots.get(slot);
    }

    public int page() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(0, page);
    }

    public int pageCount() {
        int size = plugin.getPets().pets(viewer.getUniqueId()).size();
        return Math.max(1, (size + PER_PAGE - 1) / PER_PAGE);
    }

    /** Arms a sell: a second right-click on the same pet within a few seconds confirms it. */
    public boolean confirmSell(UUID petId) {
        long now = System.currentTimeMillis();
        boolean confirmed = petId.equals(pendingSell) && now - pendingAt < 4_000L;
        pendingSell = confirmed ? null : petId;
        pendingAt = now;
        return confirmed;
    }

    public void open() {
        plugin.getPets().recoverPetItems(viewer);
        this.inventory = Bukkit.createInventory(this, SIZE, plugin.getLanguageManager().parseItem("pets.inv-title"));
        render();
        viewer.openInventory(inventory);
    }

    public void render() {
        PetManager pets = plugin.getPets();
        LanguageManager lang = plugin.getLanguageManager();
        PlayerPets owned = pets.pets(viewer.getUniqueId());
        inventory.clear();
        petSlots.clear();
        equippedSlots.clear();

        // The three worn slots.
        List<OwnedPet> equipped = owned.equippedSnapshot();
        for (int i = 0; i < EQUIPPED_SLOTS.length; i++) {
            if (i < equipped.size()) {
                OwnedPet pet = equipped.get(i);
                inventory.setItem(EQUIPPED_SLOTS[i], pets.icon(pet, true, false));
                equippedSlots.put(EQUIPPED_SLOTS[i], pet.id());
            } else {
                inventory.setItem(EQUIPPED_SLOTS[i], PetGuiKit.ghost(lang.parseItem("pets.inv-empty-name"),
                        lang.parseItemList("pets.inv-empty-lore")));
            }
        }

        // The page of pets.
        List<OwnedPet> all = owned.snapshot();
        int pages = pageCount();
        page = Math.min(page, pages - 1);
        for (int i = 0; i < PER_PAGE; i++) {
            int index = page * PER_PAGE + i;
            if (index >= all.size()) {
                break;
            }
            OwnedPet pet = all.get(index);
            inventory.setItem(LIST_SLOTS[i], pets.icon(pet, owned.isEquipped(pet.id()), true));
            petSlots.put(LIST_SLOTS[i], pet.id());
        }

        TagResolver[] tags = {
                Placeholder.parsed("count", String.valueOf(all.size())),
                Placeholder.parsed("max", String.valueOf(PetRules.MAX_PETS)),
                Placeholder.parsed("equipped", String.valueOf(equipped.size())),
                Placeholder.parsed("slots", String.valueOf(PetRules.MAX_EQUIPPED)),
                Placeholder.parsed("multiplier", Progression.format(pets.multiplierPart(viewer.getUniqueId()))),
                Placeholder.parsed("index", owned.discoveredCount() + "/" + PetRules.INDEX_SIZE),
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(pages))
        };
        inventory.setItem(INFO_SLOT, PetGuiKit.item(Material.BOOK, lang.parseItem("pets.inv-info-name", tags),
                lang.parseItemList("pets.inv-info-lore", tags), false));
        inventory.setItem(MACHINE_SLOT, PetGuiKit.item(Material.ANVIL, lang.parseItem("pets.inv-machine-name", tags),
                lang.parseItemList("pets.inv-machine-lore", tags), false));
        if (page > 0) {
            inventory.setItem(PREV_SLOT, PetGuiKit.item(Material.ARROW, lang.parseItem("pets.inv-prev", tags),
                    lang.parseItemList("pets.nav-page", tags), false));
        }
        if (page < pages - 1) {
            inventory.setItem(NEXT_SLOT, PetGuiKit.item(Material.ARROW, lang.parseItem("pets.inv-next", tags),
                    lang.parseItemList("pets.nav-page", tags), false));
        }
        inventory.setItem(PAGE_SLOT, PetGuiKit.item(Material.PAPER, lang.parseItem("pets.inv-page", tags), null, false));
    }

    /** A short component used for the "sell again to confirm" prompt. */
    public Component name(OwnedPet pet) {
        return plugin.getPets().displayName(pet);
    }
}
