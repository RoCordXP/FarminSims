package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.util.ItemFactory;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * {@code /farmblock <crop> [amount]} — gives smart farm block items stamped
 * with a crop-bound {@code PersistentDataContainer}. Placing one anywhere
 * creates a perpetual, self-planting soil cell.
 */
public class FarmBlockCommand implements TabExecutor {

    private final FarmingSimulator plugin;
    private final boolean safeMode;

    public FarmBlockCommand(FarmingSimulator plugin) {
        this(plugin, false);
    }

    /**
     * @param safeMode true for {@code /farmblocksafe} — peace soil that grows
     *                 crops normally but disables PvP for anyone standing on it
     */
    public FarmBlockCommand(FarmingSimulator plugin, boolean safeMode) {
        this.plugin = plugin;
        this.safeMode = safeMode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.admin")) {
            lang.send(player, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        if (args.length < 1) {
            lang.send(player, "messages.usage", Placeholder.parsed("usage",
                    (safeMode ? "/farmblocksafe" : "/farmblock") + " <crop> [amount]"));
            return true;
        }
        CropType crop = CropType.fromKey(args[0]).orElse(null);
        if (crop == null) {
            lang.send(player, "crops.invalid",
                    Placeholder.parsed("input", args[0]),
                    Placeholder.parsed("available", CropType.available()));
            return true;
        }
        int amount = 1;
        if (args.length >= 2) {
            try {
                amount = Integer.parseInt(args[1]);
            } catch (NumberFormatException ignored) {
                amount = 1;
            }
            amount = Math.max(1, Math.min(64, amount));
        }

        ItemStack block = ItemFactory.createFarmBlock(plugin, crop, amount, safeMode);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(block);
        overflow.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));

        lang.send(player, safeMode ? "farmblock.given-safe" : "farmblock.given",
                Placeholder.parsed("crop", ItemFactory.displayName(plugin, crop)),
                Placeholder.parsed("amount", String.valueOf(amount)));
        SoundUtil.play(player, plugin, lang, "wand-given");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return FarmCommand.filter(FarmCommand.cropKeys(), args[0]);
        }
        if (args.length == 2) {
            return FarmCommand.filter(List.of("1", "8", "16", "64"), args[1]);
        }
        return List.of();
    }
}
