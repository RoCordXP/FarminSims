package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.gui.PageUpgradeGui;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import java.util.List;

public final class PageUpgradeCommand implements TabExecutor {
    private final FarmingSimulator plugin;
    public PageUpgradeCommand(FarmingSimulator plugin) { this.plugin = plugin; }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) { plugin.getLanguageManager().send(sender, "messages.player-only"); return true; }
        if (!sender.hasPermission("farmingsimulator.pages")) return true;
        if (plugin.getPetRolls().isRolling(player.getUniqueId())) return true;
        new PageUpgradeGui(plugin, player).open();
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) { return List.of(); }
}
