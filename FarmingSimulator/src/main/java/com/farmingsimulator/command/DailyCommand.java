package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.gui.DailyGui;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * {@code /daily} — opens the twelve-month gift calendar.
 */
public class DailyCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public DailyCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getLanguageManager().send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.daily")) {
            plugin.getLanguageManager().send(player, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.daily"));
            return true;
        }
        new DailyGui(plugin, player).open();
        SoundUtil.play(player, plugin, plugin.getLanguageManager(), "gui-open");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return List.of();
    }
}
