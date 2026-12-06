package com.farmingsimulator.gui;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.PetManager;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.PetGuiLayout;
import com.farmingsimulator.model.PetMap;
import com.farmingsimulator.model.PetRarity;
import com.farmingsimulator.model.PetRules;
import com.farmingsimulator.model.PetType;
import com.farmingsimulator.model.PlayerPets;
import com.farmingsimulator.model.PlayerProfile;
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
import java.util.List;
import java.util.Locale;

/**
 * The panel a pet crate block opens. Three rows, symmetric, and almost no glass:
 * <pre>
 *   ▪ · · · ⓘ · · · ▪        information on top, accents in the corners
 *   · P P ▏◉▕ P P ·        the map's four pets either side of the roll button
 *   ▪ · · · ✿ · · · ▪        your statistics underneath
 * </pre>
 * The two brackets beside the button change colour with the state — lime when you can roll,
 * orange when you are short of Farm Coins, red when the crate is locked or your storage is full —
 * and say why when hovered. Either bracket works as the button too.
 */
public class PetCrateGui implements InventoryHolder {

    private static final String[] PLAN = PetGuiLayout.CRATE;
    public static final int SIZE = PetGuiLayout.size(PLAN);
    public static final int ROLL_SLOT = PetGuiLayout.slot(PLAN, 'b');
    private static final int INFO_SLOT = PetGuiLayout.slot(PLAN, 'i');
    private static final int STATS_SLOT = PetGuiLayout.slot(PLAN, 't');
    public static final int DOUBLE_SLOT = PetGuiLayout.slot(PLAN, 'd');
    public static final int TRIPLE_SLOT = PetGuiLayout.slot(PLAN, 'r');
    private static final int[] PREVIEW_SLOTS = PetGuiLayout.slots(PLAN, 'p');
    private static final int[] BRACKETS = PetGuiLayout.slots(PLAN, 's');
    private static final int[] CORNERS = PetGuiLayout.slots(PLAN, '#');

    private final FarmingSimulator plugin;
    private final Player viewer;
    private final PetMap map;
    private final BlockKey crate;
    private Inventory inventory;

    public PetCrateGui(FarmingSimulator plugin, Player viewer, PetMap map) {
        this(plugin, viewer, map, null);
    }

    /** @param crate the crate block this panel was opened from, or null */
    public PetCrateGui(FarmingSimulator plugin, Player viewer, PetMap map, BlockKey crate) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.map = map;
        this.crate = crate;
    }

    /** The crate block this panel belongs to — hidden from the player while their roll plays. */
    public BlockKey crate() {
        return crate;
    }

    public PetMap map() {
        return map;
    }

    /** True for the roll button and for either bracket beside it. */
    public static boolean isRollSlot(int slot) {
        if (slot == ROLL_SLOT) {
            return true;
        }
        for (int bracket : BRACKETS) {
            if (bracket == slot) {
                return true;
            }
        }
        return false;
    }

    public static int rollAmount(int slot) {
        if (isRollSlot(slot)) return 1;
        if (slot == DOUBLE_SLOT) return 2;
        if (slot == TRIPLE_SLOT) return 3;
        return 0;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        LanguageManager lang = plugin.getLanguageManager();
        this.inventory = Bukkit.createInventory(this, SIZE, lang.parseItem("pets.crate-title",
                Placeholder.parsed("map", lang.raw("pets.maps." + map.key()))));
        render();
        viewer.openInventory(inventory);
    }

    public void render() {
        PetManager pets = plugin.getPets();
        LanguageManager lang = plugin.getLanguageManager();
        inventory.clear();

        for (int corner : CORNERS) {
            inventory.setItem(corner, PetGuiKit.accent());
        }

        List<PetType> types = PetType.of(map);
        for (int i = 0; i < types.size() && i < PREVIEW_SLOTS.length; i++) {
            inventory.setItem(PREVIEW_SLOTS[i], pets.preview(types.get(i)));
        }

        double normal = pets.weight(PetRarity.NORMAL);
        double rare = pets.weight(PetRarity.RARE);
        double legendary = pets.weight(PetRarity.LEGENDARY);
        double total = Math.max(0.0001D, normal + rare + legendary);
        inventory.setItem(INFO_SLOT, PetGuiKit.item(Material.BOOK,
                lang.parseItem("pets.crate-info-name", Placeholder.parsed("map", lang.raw("pets.maps." + map.key()))),
                lang.parseItemList("pets.crate-info-lore",
                        Placeholder.parsed("normal", pct(normal / total)),
                        Placeholder.parsed("rare", pct(rare / total)),
                        Placeholder.parsed("legendary", pct(legendary / total)),
                        Placeholder.parsed("golden", String.format(Locale.ROOT, "%.1f", pets.goldenChance())),
                        Placeholder.parsed("rainbow", String.format(Locale.ROOT, "%.1f", pets.rainbowChance()))),
                false));

        String state = state();
        TagResolver[] tags = tags();
        boolean ready = state.equals("ready");

        List<Component> lore = new ArrayList<>(lang.parseItemList("pets.crate-roll-lore", tags));
        lore.add(Component.empty());
        lore.add(lang.parseItem("pets.crate-state-" + state, tags));
        inventory.setItem(ROLL_SLOT, PetGuiKit.item(ready ? Material.ENDER_CHEST : Material.BARRIER,
                lang.parseItem("pets.crate-roll-name", tags), lore, ready));

        // The brackets: colour = state, hover = the reason.
        Material colour = switch (state) {
            case "ready" -> Material.LIME_STAINED_GLASS_PANE;
            case "poor" -> Material.ORANGE_STAINED_GLASS_PANE;
            default -> Material.RED_STAINED_GLASS_PANE;
        };
        for (int bracket : BRACKETS) {
            inventory.setItem(bracket, PetGuiKit.state(colour, lang.parseItem("pets.crate-state-" + state, tags), null));
        }

        inventory.setItem(DOUBLE_SLOT, batchButton(2));
        inventory.setItem(TRIPLE_SLOT, batchButton(3));
        inventory.setItem(STATS_SLOT, PetGuiKit.item(Material.SUNFLOWER, lang.parseItem("pets.crate-stats-name", tags),
                lang.parseItemList("pets.crate-stats-lore", tags), false));
    }

    private ItemStack batchButton(int count) {
        var pets = plugin.getPets();
        var profile = plugin.getSkillManager().profile(viewer.getUniqueId());
        long cost = (long) pets.cost(map) * count;
        boolean ready = profile.rebirths() >= pets.requiredRebirths(map)
                && profile.coins() >= cost && pets.pets(viewer.getUniqueId()).size() + count <= PetRules.MAX_PETS;
        var lang = plugin.getLanguageManager();
        var mode = Placeholder.parsed("mode", count == 2 ? "Double" : "Triple");
        var amount = Placeholder.parsed("amount", String.valueOf(count));
        var price = Placeholder.parsed("cost", String.valueOf(cost));
        return PetGuiKit.item(ready ? (count == 2 ? Material.CHEST : Material.TRAPPED_CHEST) : Material.BARRIER,
                lang.parseItem("pets.crate-batch-name", mode, amount, price),
                lang.parseItemList("pets.crate-batch-lore", mode, amount, price), ready);
    }

    /** {@code ready}, {@code poor}, {@code rebirth} or {@code full}, in the order they are checked. */
    private String state() {
        PetManager pets = plugin.getPets();
        PlayerProfile profile = plugin.getSkillManager().profile(viewer.getUniqueId());
        PlayerPets owned = pets.pets(viewer.getUniqueId());
        if (profile.rebirths() < pets.requiredRebirths(map)) {
            return "rebirth";
        }
        if (owned.isFull()) {
            return "full";
        }
        if (profile.coins() < pets.cost(map)) {
            return "poor";
        }
        return "ready";
    }

    private TagResolver[] tags() {
        PetManager pets = plugin.getPets();
        PlayerProfile profile = plugin.getSkillManager().profile(viewer.getUniqueId());
        PlayerPets owned = pets.pets(viewer.getUniqueId());
        return new TagResolver[] {
                Placeholder.parsed("cost", String.valueOf(pets.cost(map))),
                Placeholder.parsed("coins", String.valueOf(profile.coins())),
                Placeholder.parsed("count", String.valueOf(owned.size())),
                Placeholder.parsed("max", String.valueOf(PetRules.MAX_PETS)),
                Placeholder.parsed("pity", String.valueOf(owned.pity(map))),
                Placeholder.parsed("pity_max", String.valueOf(pets.pityThreshold())),
                Placeholder.parsed("required", String.valueOf(pets.requiredRebirths(map))),
                Placeholder.parsed("rebirths", String.valueOf(profile.rebirths())),
                Placeholder.parsed("rolls", String.valueOf(owned.rolls())),
                Placeholder.parsed("index", owned.discoveredCount() + "/" + PetRules.INDEX_SIZE)
        };
    }

    private static String pct(double fraction) {
        return String.format(Locale.ROOT, "%.0f", fraction * 100.0D);
    }
}
