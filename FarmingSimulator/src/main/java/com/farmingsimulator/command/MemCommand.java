package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

/**
 * {@code /farmmem} — memory report for every registry and cache the plugin owns.
 *
 * <p>Every collection the plugin maintains has a hard bound: the attribution
 * map is pruned, head/column caches are capped, wand selections are released on
 * quit and transient entity indexes are swept with their owners. This command
 * makes those numbers visible so an administrator can verify the footprint at
 * any time instead of guessing.</p>
 */
public class MemCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public MemCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("farmingsimulator.admin")) {
            plugin.getLanguageManager().send(sender, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        LanguageManager lang = plugin.getLanguageManager();
        NumberFormat format = NumberFormat.getIntegerInstance(Locale.US);

        Runtime runtime = Runtime.getRuntime();
        long used = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
        long total = runtime.totalMemory() / (1024 * 1024);
        long max = runtime.maxMemory() / (1024 * 1024);

        lang.send(sender, "mem.header");
        lang.send(sender, "mem.heap",
                Placeholder.parsed("used", format.format(used)),
                Placeholder.parsed("total", format.format(total)),
                Placeholder.parsed("max", format.format(max)));

        lang.send(sender, "mem.section-registries");
        entry(lang, sender, "smart soil blocks", format.format(plugin.getFarmManager().blockMap().size()));
        entry(lang, sender, "farm regions", format.format(plugin.getFarmManager().regions().size()));
        entry(lang, sender, "growth pipelines", format.format(plugin.getGrowthManager().activeCount()));
        entry(lang, sender, "plot attributions", format.format(plugin.getGrowthManager().attributedCount()));
        entry(lang, sender, "rare mutations", format.format(plugin.getRareCropManager().activeCount()));
        entry(lang, sender, "farmer profiles", format.format(plugin.getSkillManager().profiles().size()));
        entry(lang, sender, "leaderboards", format.format(plugin.getLeaderboardManager().boards().size()));
        entry(lang, sender, "chest pads", format.format(plugin.getChestDropManager().pads().size()));
        entry(lang, sender, "jail sentences", format.format(plugin.getCombatJailManager().activeSentences().size()));

        lang.send(sender, "mem.section-runtime");
        entry(lang, sender, "combat tagged", format.format(plugin.getCombatJailManager().combatTaggedCount()));
        entry(lang, sender, "wand selections", format.format(plugin.getSelectionManager().size()));
        entry(lang, sender, "player positions", format.format(plugin.getPlayerStatsManager().positionCount()));
        entry(lang, sender, "skin head cache", format.format(plugin.getPlayerStatsManager().headCacheSize()) + " / 1,024");
        entry(lang, sender, "void column cache", format.format(plugin.getZoneService().columnCacheSize()) + " / 8,192");
        entry(lang, sender, "locked worlds", format.format(plugin.getZoneService().lockedWorlds().size()));

        lang.send(sender, "mem.footer");
        return true;
    }

    private void entry(LanguageManager lang, CommandSender sender, String label, String value) {
        lang.send(sender, "mem.entry",
                Placeholder.parsed("label", label),
                Placeholder.parsed("value", value));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return List.of();
    }
}
