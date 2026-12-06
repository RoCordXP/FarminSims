package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.gui.SellGui;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.ShopManager;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.util.ItemFactory;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /sell} opens the market board.
 * {@code /sell <crop>} liquidates every unit of that crop in one go.
 * {@code /sell all} empties the whole harvest bag.
 */
public class SellCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public SellCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.sell")) {
            lang.send(player, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.sell"));
            return true;
        }
        if (!plugin.getShopManager().enabled()) {
            lang.send(player, "shop.disabled");
            return true;
        }

        if (args.length == 0) {
            new SellGui(plugin, player).open();
            SoundUtil.play(player, plugin, lang, "gui-open");
            return true;
        }

        if (args[0].equalsIgnoreCase("all")) {
            return sellEverything(player);
        }

        CropType crop = CropType.fromKey(args[0]).orElse(null);
        if (crop == null) {
            lang.send(player, "crops.invalid",
                    Placeholder.parsed("input", args[0]),
                    Placeholder.parsed("available", CropType.available()));
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }

        ShopManager.SaleResult result = plugin.getShopManager().sell(player, crop, Integer.MAX_VALUE);
        String cropName = ItemFactory.displayName(plugin, crop);
        if (!result.success()) {
            lang.send(player, "shop.nothing-to-sell-chat", Placeholder.parsed("crop", cropName));
            SoundUtil.play(player, plugin, lang, "error");
        } else {
            lang.send(player, "shop.sold-chat",
                    Placeholder.parsed("amount", String.valueOf(result.sold())),
                    Placeholder.parsed("crop", cropName),
                    Placeholder.parsed("coins", result.currency()),
                    Placeholder.parsed("currency", plugin.getShopManager().currencyName()),
                    Placeholder.parsed("balance", plugin.getShopManager().balanceOf(player)));
            SoundUtil.play(player, plugin, lang, "sell-bulk");
        }
        return true;
    }

    /** Sweeps every sellable crop out of the inventory in a single transaction. */
    private boolean sellEverything(Player player) {
        LanguageManager lang = plugin.getLanguageManager();
        ShopManager.SaleResult result = plugin.getShopManager().sellAll(player);
        int totalSold = result.sold();
        int totalCoins = result.coins();
        if (totalSold == 0) {
            lang.send(player, "shop.nothing-at-all");
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }
        lang.send(player, "shop.sold-all",
                Placeholder.parsed("amount", String.valueOf(totalSold)),
                Placeholder.parsed("coins", plugin.getShopManager().formatValue(totalCoins)),
                Placeholder.parsed("currency", plugin.getShopManager().currencyName()),
                Placeholder.parsed("balance", plugin.getShopManager().balanceOf(player)));
        SoundUtil.play(player, plugin, lang, "sell-bulk");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        options.add("all");
        // Only suggest crops the player is actually carrying — keeps the list short.
        if (sender instanceof Player player) {
            for (CropType crop : CropType.supportedValues()) {
                if (plugin.getShopManager().countAll(player, crop) > 0) {
                    options.add(crop.key());
                }
            }
            if (options.size() == 1) {
                options.addAll(FarmCommand.cropKeys());
            }
        } else {
            options.addAll(FarmCommand.cropKeys());
        }
        return FarmCommand.filter(options, args[0].toLowerCase(Locale.ROOT));
    }
}
