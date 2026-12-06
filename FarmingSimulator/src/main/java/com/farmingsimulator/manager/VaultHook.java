package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * Optional bridge to the server's real economy through Vault.
 *
 * <p>The crop market pays actual server currency whenever Vault (plus an economy
 * provider such as EssentialsX or CMI) is installed. If either is missing the
 * hook stays dormant and {@code /sell} transparently falls back to Farm Coins,
 * so the plugin never hard-depends on anything.</p>
 *
 * <p>Every Vault type is touched only from inside this class and guarded by a
 * {@code ClassNotFoundException}-safe probe, so the plugin loads cleanly on
 * servers where Vault has never been installed.</p>
 */
public class VaultHook {

    private final FarmingSimulator plugin;
    private Economy economy;
    private boolean attempted;

    public VaultHook(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    /** Resolves the economy provider once, during enable. */
    public void setup() {
        attempted = true;
        if (!plugin.getConfig().getBoolean("shop.use-vault", true)) {
            plugin.getLogger().info("Vault economy disabled in config — /sell will pay Farm Coins.");
            return;
        }
        if (plugin.getServer().getPluginManager().getPlugin("Vault") == null) {
            plugin.getLogger().info("Vault not installed — /sell will pay Farm Coins.");
            return;
        }
        try {
            RegisteredServiceProvider<Economy> provider =
                    plugin.getServer().getServicesManager().getRegistration(Economy.class);
            if (provider == null || provider.getProvider() == null) {
                plugin.getLogger().warning("Vault is present but no economy provider is registered — "
                        + "/sell will pay Farm Coins.");
                return;
            }
            this.economy = provider.getProvider();
            plugin.getLogger().info("Hooked into Vault economy: " + economy.getName()
                    + " — /sell now pays real currency.");
        } catch (Throwable missingVaultClasses) {
            plugin.getLogger().info("Vault classes unavailable — /sell will pay Farm Coins.");
        }
    }

    /** @return true when sales should be paid in real server currency. */
    public boolean isActive() {
        return economy != null;
    }

    public boolean wasAttempted() {
        return attempted;
    }

    /** Economy provider name, for the GUI footer. */
    public String providerName() {
        return economy == null ? "" : economy.getName();
    }

    /**
     * Pays {@code amount} into the player's Vault balance.
     *
     * @return true when the deposit succeeded
     */
    public boolean deposit(OfflinePlayer player, double amount) {
        if (economy == null || amount <= 0.0D) {
            return false;
        }
        try {
            EconomyResponse response = economy.depositPlayer(player, amount);
            return response != null && response.transactionSuccess();
        } catch (Throwable failed) {
            plugin.getLogger().warning("Vault deposit failed: " + failed.getMessage());
            return false;
        }
    }

    /**
     * Takes the player's whole Vault balance — the money reset of a rebirth.
     *
     * @return how much was taken, or {@code 0} when nothing was (dormant hook,
     *         empty balance, or the provider refused)
     */
    public double withdrawAll(OfflinePlayer player) {
        if (economy == null) {
            return 0.0D;
        }
        try {
            double balance = economy.getBalance(player);
            if (balance <= 0.0D) {
                return 0.0D;
            }
            EconomyResponse response = economy.withdrawPlayer(player, balance);
            return response != null && response.transactionSuccess() ? balance : 0.0D;
        } catch (Throwable failed) {
            plugin.getLogger().warning("Vault withdraw failed: " + failed.getMessage());
            return 0.0D;
        }
    }

    /** Withdraws a chosen amount; used by rebirth requirements and page purchases. */
    public boolean withdraw(OfflinePlayer player, double amount) {
        if (amount <= 0.0D) return true;
        if (economy == null || !Double.isFinite(amount)) return false;
        try {
            EconomyResponse response = economy.withdrawPlayer(player, amount);
            return response != null && response.transactionSuccess();
        } catch (Throwable failed) {
            plugin.getLogger().warning("Vault withdraw failed: " + failed.getMessage());
            return false;
        }
    }

    /** Current Vault balance, or {@code 0} when the hook is dormant. */
    public double balance(OfflinePlayer player) {
        if (economy == null) {
            return 0.0D;
        }
        try {
            return economy.getBalance(player);
        } catch (Throwable failed) {
            return 0.0D;
        }
    }

    /** Formats an amount using the provider's own currency formatting. */
    public String format(double amount) {
        if (economy == null) {
            return trim(amount);
        }
        try {
            return economy.format(amount);
        } catch (Throwable failed) {
            return trim(amount);
        }
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format("%.2f", value);
    }
}
