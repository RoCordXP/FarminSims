package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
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
 * {@code /farmwand} — hands the caller the region selection wand.
 */
public class FarmWandCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public FarmWandCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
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
        ItemStack wand = ItemFactory.createWand(plugin);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(wand);
        overflow.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));
        lang.send(player, "wand.given");
        SoundUtil.play(player, plugin, lang, "wand-given");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return List.of();
    }
}
