package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.gui.SkillsGui;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * {@code /skills} — opens the Farm Coin upgrade terminal.
 */
public class SkillsCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public SkillsCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getLanguageManager().send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.skills")) {
            plugin.getLanguageManager().send(player, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.skills"));
            return true;
        }
        new SkillsGui(plugin, player).open();
        SoundUtil.play(player, plugin, plugin.getLanguageManager(), "gui-open");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return List.of();
    }
}
