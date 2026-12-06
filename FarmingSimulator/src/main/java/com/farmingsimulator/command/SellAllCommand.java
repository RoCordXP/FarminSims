package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import java.util.List;

/** /sellall: sells shop-listed produce across every unlocked inventory page. */
public final class SellAllCommand implements TabExecutor {
    private final SellCommand sell;
    public SellAllCommand(FarmingSimulator plugin) { sell = new SellCommand(plugin); }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return sell.onCommand(sender, command, label, new String[] {"all"});
    }
    @Override public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) { return List.of(); }
}
