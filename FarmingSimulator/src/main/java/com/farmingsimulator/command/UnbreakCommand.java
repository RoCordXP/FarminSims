package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /unbreak <world> <on|off>} — per-world build lock.
 *
 * <p>Turning it <b>on</b> means nobody (without the bypass permission) can break
 * or place a block in that world. WorldGuard regions still take precedence, so
 * carving out a buildable or PvP-enabled area is simply a matter of creating a
 * region with the appropriate flags.</p>
 *
 * <pre>
 *   /unbreak world on          lock the overworld
 *   /unbreak world_nether off  unlock the nether
 *   /unbreak list              show every locked world
 * </pre>
 */
public class UnbreakCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public UnbreakCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }

        if (args.length >= 1 && args[0].equalsIgnoreCase("list")) {
            List<String> locked = plugin.getZoneService().lockedWorlds();
            if (locked.isEmpty()) {
                lang.send(sender, "unbreak.list-empty");
                return true;
            }
            lang.send(sender, "unbreak.list-header");
            for (String world : locked) {
                lang.send(sender, "unbreak.list-entry", Placeholder.parsed("world", world));
            }
            return true;
        }

        if (args.length < 2) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/unbreak <world> <on|off> | /unbreak list"));
            return true;
        }

        World world = Bukkit.getWorld(args[0]);
        if (world == null) {
            lang.send(sender, "unbreak.unknown-world", Placeholder.parsed("world", args[0]));
            if (sender instanceof Player player) {
                SoundUtil.play(player, plugin, lang, "error");
            }
            return true;
        }

        Boolean state = parseState(args[1]);
        if (state == null) {
            lang.send(sender, "unbreak.invalid-state", Placeholder.parsed("input", args[1]));
            return true;
        }

        boolean changed = plugin.getZoneService().setLocked(world.getName(), state);
        String key = state
                ? (changed ? "unbreak.enabled" : "unbreak.already-enabled")
                : (changed ? "unbreak.disabled" : "unbreak.already-disabled");
        lang.send(sender, key, Placeholder.parsed("world", world.getName()));

        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, lang, state ? "region-created" : "region-deleted");
        }
        return true;
    }

    /** Accepts the usual spellings so the command never feels fussy. */
    private Boolean parseState(String raw) {
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "on", "true", "yes", "enable", "enabled", "lock" -> Boolean.TRUE;
            case "off", "false", "no", "disable", "disabled", "unlock" -> Boolean.FALSE;
            default -> null;
        };
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("list");
            Bukkit.getWorlds().forEach(world -> options.add(world.getName()));
            return FarmCommand.filter(options, args[0]);
        }
        if (args.length == 2 && !args[0].equalsIgnoreCase("list")) {
            return FarmCommand.filter(List.of("on", "off"), args[1]);
        }
        return List.of();
    }
}
