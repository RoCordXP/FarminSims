package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.gui.RebirthGui;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** {@code /rebirth} — opens the one-button rebirth panel. */
public class RebirthCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public RebirthCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.getLanguageManager().send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.rebirth")) {
            plugin.getLanguageManager().send(player, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.rebirth"));
            return true;
        }
        new RebirthGui(plugin, player).open();
        SoundUtil.play(player, plugin, plugin.getLanguageManager(), "gui-open");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return List.of();
    }
}
