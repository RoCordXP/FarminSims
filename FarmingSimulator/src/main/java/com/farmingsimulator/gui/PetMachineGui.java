package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.PetManager;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetGuiLayout;
import com.farmingsimulator.model.PetRules;
import com.farmingsimulator.model.PetTier;
import com.farmingsimulator.model.PlayerPets;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /petmachine}: pick up to five pets of one type and line and fuse them into the next
 * line. Five is a certain upgrade; each pet fewer lowers the odds by a fifth, and a failed
 * fusion loses what was put in.
 * <pre>
 *   · · · · ⓘ · · · ·
 *   · · ▢ ▢ ▢ ▢ ▢ · ·        the five inputs, centred
 *   · · ◆ ▏⚒▕ ⌫ · ·          result · fuse (with state brackets) · clear
 *   ▢ ▢ ▢ ▢ ▢ ▢ ▢ ▢ ▢        the pets you can still add, two rows
 *   ▢ ▢ ▢ ▢ ▢ ▢ ▢ ▢ ▢
 *   · · · ◀ ↩ ▶ · · ·        paging, with the way back in the middle
 * </pre>
 * The two brackets beside the fuse button show the state by colour — gray (nothing chosen),
 * lime (a certain upgrade), orange (a risky one), red (armed: click again) — and either works as
 * the button. Nothing leaves the collection until the fuse is confirmed.
 */
public class PetMachineGui implements InventoryHolder {

    private static final String[] PLAN = PetGuiLayout.MACHINE;
    public static final int SIZE = PetGuiLayout.size(PLAN);
    public static final int[] INPUT_SLOTS = PetGuiLayout.slots(PLAN, 'I');
    public static final int INFO_SLOT = PetGuiLayout.slot(PLAN, 'i');
    public static final int PREVIEW_SLOT = PetGuiLayout.slot(PLAN, 'v');
    public static final int FUSE_SLOT = PetGuiLayout.slot(PLAN, 'f');
    public static final int CLEAR_SLOT = PetGuiLayout.slot(PLAN, 'x');
    public static final int PREV_SLOT = PetGuiLayout.slot(PLAN, 'P');
    public static final int BACK_SLOT = PetGuiLayout.slot(PLAN, '<');
    public static final int NEXT_SLOT = PetGuiLayout.slot(PLAN, 'N');
    private static final int[] BRACKETS = PetGuiLayout.slots(PLAN, 's');
    public static final int[] LIST_SLOTS = PetGuiLayout.slots(PLAN, 'L');
    public static final int LIST_PER_PAGE = LIST_SLOTS.length;

    private final FarmingSimulator plugin;
    private final Player viewer;
    private final List<UUID> selected = new ArrayList<>();
    private final Map<Integer, UUID> listSlots = new HashMap<>();
    private final Map<Integer, UUID> inputSlots = new HashMap<>();
    private Inventory inventory;
    private int page;
    private boolean armed;

    public PetMachineGui(FarmingSimulator plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    /** True for the fuse button and for either bracket beside it. */
    public static boolean isFuseSlot(int slot) {
        if (slot == FUSE_SLOT) {
            return true;
        }
        for (int bracket : BRACKETS) {
            if (bracket == slot) {
                return true;
            }
        }
        return false;
    }

    public UUID listAt(int slot) {
        return listSlots.get(slot);
    }

    public UUID inputAt(int slot) {
        return inputSlots.get(slot);
    }

    public List<UUID> selection() {
        return List.copyOf(selected);
    }

    public int page() {
        return page;
    }

    public void setPage(int page) {
        this.page = Math.max(0, page);
    }

    public boolean armed() {
        return armed;
    }

    public void arm() {
        armed = true;
    }

    public void clear() {
        selected.clear();
        armed = false;
    }

    /** Adds a pet to the inputs; refuses one that does not match the type and line already there. */
    public boolean add(UUID id) {
        if (selected.size() >= PetRules.FUSION_REQUIRED || selected.contains(id)) {
            return false;
        }
        PlayerPets owned = plugin.getPets().pets(viewer.getUniqueId());
        OwnedPet pet = owned.find(id);
        if (pet == null || !eligible(pet, owned)) {
            return false;
        }
        selected.add(id);
        armed = false; // the odds just changed — the confirmation must be asked again
        return true;
    }

    public void remove(UUID id) {
        selected.remove(id);
        armed = false;
    }

    /** The pets in the inputs right now. */
    public List<OwnedPet> selectedPets() {
        PlayerPets owned = plugin.getPets().pets(viewer.getUniqueId());
        List<OwnedPet> out = new ArrayList<>();
        for (UUID id : selected) {
            OwnedPet pet = owned.find(id);
            if (pet != null) {
                out.add(pet);
            }
        }
        return out;
    }

    public double chance() {
        return PetRules.fusionChance(selected.size());
    }

    /** May this pet go in: free (not worn, not locked), below rainbow, and matching what is already chosen. */
    private boolean eligible(OwnedPet pet, PlayerPets owned) {
        if (pet.locked() || owned.isEquipped(pet.id()) || pet.tier() == PetTier.RAINBOW) {
            return false;
        }
        if (selected.isEmpty()) {
            return true;
        }
        OwnedPet first = owned.find(selected.get(0));
        return first != null && first.type() == pet.type() && first.tier() == pet.tier();
    }

    public void open() {
        this.inventory = Bukkit.createInventory(this, SIZE, plugin.getLanguageManager().parseItem("pets.machine-title"));
        render();
        viewer.openInventory(inventory);
    }

    public void render() {
        PetManager pets = plugin.getPets();
        LanguageManager lang = plugin.getLanguageManager();
        PlayerPets owned = pets.pets(viewer.getUniqueId());
        selected.removeIf(id -> owned.find(id) == null); // a pet sold elsewhere drops out of the selection
        inventory.clear();
        listSlots.clear();
        inputSlots.clear();

        // Inputs.
        List<OwnedPet> chosen = selectedPets();
        for (int i = 0; i < INPUT_SLOTS.length; i++) {
            if (i < chosen.size()) {
                inventory.setItem(INPUT_SLOTS[i], pets.icon(chosen.get(i), false, false));
                inputSlots.put(INPUT_SLOTS[i], chosen.get(i).id());
            } else {
                inventory.setItem(INPUT_SLOTS[i], PetGuiKit.ghost(lang.parseItem("pets.machine-input-empty"),
                        lang.parseItemList("pets.machine-input-lore")));
            }
        }

        int count = chosen.size();
        double chance = chance();
        PetTier next = chosen.isEmpty() ? null : chosen.get(0).tier().next();
        TagResolver[] tags = {
                Placeholder.parsed("count", String.valueOf(count)),
                Placeholder.parsed("required", String.valueOf(PetRules.FUSION_REQUIRED)),
                Placeholder.parsed("chance", String.format(Locale.ROOT, "%.0f", chance * 100.0D)),
                Placeholder.component("from", chosen.isEmpty() ? Component.empty() : pets.tierLabel(chosen.get(0).tier())),
                Placeholder.component("to", next == null ? Component.empty() : pets.tierLabel(next))
        };

        inventory.setItem(INFO_SLOT, PetGuiKit.item(Material.BOOK, lang.parseItem("pets.machine-info-name", tags),
                lang.parseItemList("pets.machine-info-lore", tags), false));
        inventory.setItem(CLEAR_SLOT, PetGuiKit.item(Material.HOPPER, lang.parseItem("pets.machine-clear", tags), null, false));

        // The preview of what a success would produce.
        if (count > 0 && next != null) {
            OwnedPet result = new OwnedPet(new UUID(0L, 0L), chosen.get(0).type(), next, 0L, false);
            ItemStack preview = pets.icon(result, false, false);
            inventory.setItem(PREVIEW_SLOT, preview);
        } else {
            inventory.setItem(PREVIEW_SLOT, PetGuiKit.ghost(lang.parseItem("pets.machine-preview-empty"), null));
        }

        // The fuse button and its brackets: four states, one colour each.
        String face;
        Material colour;
        List<Component> lore;
        Material icon;
        boolean glint;
        if (count == 0) {
            face = "pets.machine-fuse-empty";
            colour = Material.GRAY_STAINED_GLASS_PANE;
            icon = Material.BARRIER;
            lore = lang.parseItemList("pets.machine-fuse-empty-lore", tags);
            glint = false;
        } else if (armed) {
            face = "pets.machine-fuse-confirm";
            colour = Material.RED_STAINED_GLASS_PANE;
            icon = Material.RED_CONCRETE;
            lore = lang.parseItemList("pets.machine-fuse-confirm-lore", tags);
            glint = true;
        } else if (chance >= 1.0D) {
            face = "pets.machine-fuse-ready";
            colour = Material.LIME_STAINED_GLASS_PANE;
            icon = Material.ANVIL;
            lore = lang.parseItemList("pets.machine-fuse-ready-lore", tags);
            glint = true;
        } else {
            face = "pets.machine-fuse-ready";
            colour = Material.ORANGE_STAINED_GLASS_PANE;
            icon = Material.ANVIL;
            lore = lang.parseItemList("pets.machine-fuse-risky-lore", tags);
            glint = false;
        }
        inventory.setItem(FUSE_SLOT, PetGuiKit.item(icon, lang.parseItem(face, tags), lore, glint));
        for (int bracket : BRACKETS) {
            inventory.setItem(bracket, PetGuiKit.state(colour, lang.parseItem(face, tags), null));
        }

        // The pets that may still be added.
        List<OwnedPet> candidates = new ArrayList<>();
        for (OwnedPet pet : owned.snapshot()) {
            if (!selected.contains(pet.id()) && eligible(pet, owned)) {
                candidates.add(pet);
            }
        }
        int pages = Math.max(1, (candidates.size() + LIST_PER_PAGE - 1) / LIST_PER_PAGE);
        page = Math.min(page, pages - 1);
        for (int i = 0; i < LIST_PER_PAGE; i++) {
            int index = page * LIST_PER_PAGE + i;
            if (index >= candidates.size()) {
                break;
            }
            inventory.setItem(LIST_SLOTS[i], pets.icon(candidates.get(index), false, false));
            listSlots.put(LIST_SLOTS[i], candidates.get(index).id());
        }
        TagResolver[] pageTags = {
                Placeholder.parsed("page", String.valueOf(page + 1)),
                Placeholder.parsed("pages", String.valueOf(pages)),
                Placeholder.parsed("eligible", String.valueOf(candidates.size()))
        };
        if (page > 0) {
            inventory.setItem(PREV_SLOT, PetGuiKit.item(Material.ARROW, lang.parseItem("pets.inv-prev", pageTags),
                    lang.parseItemList("pets.nav-page", pageTags), false));
        }
        if (page < pages - 1) {
            inventory.setItem(NEXT_SLOT, PetGuiKit.item(Material.ARROW, lang.parseItem("pets.inv-next", pageTags),
                    lang.parseItemList("pets.nav-page", pageTags), false));
        }
        inventory.setItem(BACK_SLOT, PetGuiKit.item(Material.OAK_DOOR, lang.parseItem("pets.machine-back", pageTags),
                lang.parseItemList("pets.machine-back-lore", pageTags), false));
    }
}
