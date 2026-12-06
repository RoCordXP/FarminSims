package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.CropType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Crop market: converts harvested produce into Farm Coins.
 *
 * <h3>Price tiers</h3>
 * <p>Pricing deliberately mirrors how hard the crop is to set up:</p>
 * <ol>
 *   <li><b>Farmland crops</b> — the starter tier, cheapest. Wheat and friends
 *       are what every new farmer plants first.</li>
 *   <li><b>Flowers</b> — mid tier. They need grass/dirt beds and a dedicated
 *       garden zone, so they pay noticeably better.</li>
 *   <li><b>Nether Wart</b> — the premium crop. Soul sand has to be hauled from
 *       the Nether, so it earns by far the most.</li>
 * </ol>
 *
 * <p>Any price can be overridden per crop under {@code shop.prices.<crop>};
 * missing entries fall back to the tier default.</p>
 */
public class ShopManager {

    private final FarmingSimulator plugin;

    public ShopManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    /** Coins paid for one unit of {@code crop}. */
    public int price(CropType crop) {
        int configured = plugin.getConfig().getInt("shop.prices." + crop.key(), -1);
        if (configured >= 0) {
            return configured;
        }
        return defaultPrice(crop);
    }

    /** Tier fallback used when a crop has no explicit config entry. */
    private int defaultPrice(CropType crop) {
        return switch (crop.soil()) {
            case SOUL_SAND -> plugin.getConfig().getInt("shop.tier-defaults.nether", 24);
            case GROUND -> crop.isTall()
                    ? plugin.getConfig().getInt("shop.tier-defaults.tall-flower", 9)
                    : plugin.getConfig().getInt("shop.tier-defaults.flower", 6);
            case FARMLAND -> plugin.getConfig().getInt("shop.tier-defaults.farmland", 2);
        };
    }

    /** Tier label key for the GUI lore ({@code shop.tiers.<key>}). */
    public String tierKey(CropType crop) {
        return switch (crop.soil()) {
            case SOUL_SAND -> "nether";
            case GROUND -> crop.isTall() ? "tall-flower" : "flower";
            case FARMLAND -> "farmland";
        };
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("shop.enabled", true);
    }

    /** How many sellable units of {@code crop} the player is carrying. */
    public int countIn(Inventory inventory, CropType crop) {
        int total = 0;
        for (ItemStack stack : inventory.getStorageContents()) {
            if (matches(stack, crop)) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /**
     * Outcome of a sale.
     *
     * @param sold     how many units left the inventory
     * @param coins    the raw payout value
     * @param currency the payout already formatted for display (Vault currency
     *                 when the hook is active, otherwise plain Farm Coins)
     * @param viaVault true when real server currency was paid
     */
    public record SaleResult(int sold, int coins, String currency, boolean viaVault) {
        public boolean success() {
            return sold > 0;
        }
    }

    /**
     * Sells up to {@code requested} units of {@code crop} from the player's
     * inventory and credits the coins.
     *
     * @param requested use {@link Integer#MAX_VALUE} to sell everything
     */
    public int countAll(Player player, CropType crop) {
        return (int) Math.min(Integer.MAX_VALUE, plugin.getInventoryPages().count(player, item -> matches(item, crop)));
    }

    public SaleResult sell(Player player, CropType crop, int requested) {
        if (requested <= 0 || price(crop) <= 0) return empty();
        var removed = plugin.getInventoryPages().remove(player, item -> matches(item, crop), requested, item -> price(crop));
        if (removed.amount() <= 0) return empty();
        double savvy = plugin.getSkillManager().sellPriceMultiplier(player.getUniqueId()); // Market Savvy
        int payout = (int) Math.min(Integer.MAX_VALUE, Math.round(removed.value() * savvy));
        return new SaleResult(removed.amount(), payout, pay(player, payout), payViaVault());
    }

    /** /sellall: every shop-listed crop, across every unlocked inventory page. */
    public SaleResult sellAll(Player player) {
        java.util.Map<org.bukkit.Material, CropType> priced = new java.util.EnumMap<>(org.bukkit.Material.class);
        for (CropType crop : CropType.supportedValues()) if (price(crop) > 0) priced.put(crop.yieldType(), crop);
        var removed = plugin.getInventoryPages().remove(player,
                item -> { CropType crop = priced.get(item.getType()); return crop != null && matches(item, crop); },
                Integer.MAX_VALUE, item -> price(priced.get(item.getType())));
        if (removed.amount() <= 0) return empty();
        double savvy = plugin.getSkillManager().sellPriceMultiplier(player.getUniqueId()); // Market Savvy
        int payout = (int) Math.min(Integer.MAX_VALUE, Math.round(removed.value() * savvy));
        return new SaleResult(removed.amount(), payout, pay(player, payout), payViaVault());
    }

    /**
     * Credits a payout.
     *
     * <p>Real server currency through Vault when the hook is live; Farm Coins
     * otherwise, so the market always works even on a vanilla setup.</p>
     *
     * @return the amount formatted for display
     */
    public String pay(Player player, int payout) {
        if (payout <= 0) {
            return "0";
        }
        String credited;
        if (payViaVault() && plugin.getVaultHook().deposit(player, payout)) {
            credited = plugin.getVaultHook().format(payout);
        } else {
            plugin.getSkillManager().profile(player.getUniqueId()).addCoins(payout);
            plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
            credited = String.valueOf(payout);
        }
        // Every sale in the game funnels through here (GUI, /sell, /sell all) —
        // so the money and farm-coin tops move the moment the payout lands.
        LeaderboardManager boards = plugin.getLeaderboardManager();
        if (boards != null) {
            boards.contentChanged();
        }
        return credited;
    }

    /** True when sales are settled in Vault currency rather than Farm Coins. */
    public boolean payViaVault() {
        return plugin.getVaultHook().isActive();
    }

    /** The currency label shown in the market GUI and chat. */
    public String currencyName() {
        String key = payViaVault() ? "shop.currency-vault" : "shop.currency-coin";
        String name = plugin.getLanguageManager().raw(key);
        return name.isEmpty() ? (payViaVault() ? "$" : "Farm Coin") : name;
    }

    /** The player's spendable balance in whichever currency the market uses. */
    public String balanceOf(Player player) {
        if (payViaVault()) {
            return plugin.getVaultHook().format(plugin.getVaultHook().balance(player));
        }
        return String.valueOf(plugin.getSkillManager().coins(player.getUniqueId()));
    }

    /** Formats a raw value in the active currency (prices, bag totals…). */
    public String formatValue(long value) {
        return payViaVault()
                ? plugin.getVaultHook().format(value)
                : String.valueOf(value);
    }

    private SaleResult empty() {
        return new SaleResult(0, 0, "0", payViaVault());
    }

    /**
     * Only plain, unmodified produce is sellable — a renamed or PDC-stamped
     * stack (a smart farm block, a tuned hoe, a guardian drop) is never consumed
     * by accident.
     */
    public boolean matches(ItemStack stack, CropType crop) {
        if (stack == null || stack.getType() != crop.yieldType()) {
            return false;
        }
        if (!stack.hasItemMeta()) {
            return true;
        }
        var meta = stack.getItemMeta();
        return !meta.hasDisplayName()
                && !meta.hasLore()
                && meta.getPersistentDataContainer().isEmpty();
    }
}
