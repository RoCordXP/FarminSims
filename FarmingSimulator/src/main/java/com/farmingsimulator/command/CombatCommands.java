package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.CombatJailManager;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Commands for the PvP & Jail system:
 * <ul>
 *   <li>{@code /farmjailset} — sets the jail spawn point.</li>
 *   <li>{@code /farmjail <name> <duration>} — jails a player for the given duration.</li>
 *   <li>{@code /farmunjail <name>} — releases a jailed player immediately.</li>
 *   <li>{@code /pvp protection <off|on>} — toggles newbie PvP immunity while the timer still runs.</li>
 * </ul>
 */
public class CombatCommands implements TabExecutor {

    public enum Mode {
        JAIL_SET,
        JAIL,
        UNJAIL,
        PVP_PROTECTION
    }

    private final FarmingSimulator plugin;
    private final Mode mode;

    public CombatCommands(FarmingSimulator plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (mode == Mode.PVP_PROTECTION) {
            return handlePvpProtection(sender, args);
        }
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        return switch (mode) {
            case JAIL_SET -> handleJailSet(sender);
            case JAIL -> handleJail(sender, args);
            case UNJAIL -> handleUnjail(sender, args);
            case PVP_PROTECTION -> handlePvpProtection(sender, args);
        };
    }

    private boolean handlePvpProtection(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }

        // Accept "/pvp protection <off|on>" (or shorthand "/pvp <off|on>").
        String toggleArg = null;
        if (args.length >= 2 && args[0].equalsIgnoreCase("protection")) {
            toggleArg = args[1].trim().toLowerCase(Locale.ROOT);
        } else if (args.length == 1 && (args[0].equalsIgnoreCase("off") || args[0].equalsIgnoreCase("on"))) {
            toggleArg = args[0].trim().toLowerCase(Locale.ROOT);
        }

        if (toggleArg == null || (!toggleArg.equals("off") && !toggleArg.equals("on"))) {
            lang.send(player, "messages.usage",
                    Placeholder.parsed("usage", "/pvp protection <off|on>"));
            return true;
        }

        CombatJailManager cj = plugin.getCombatJailManager();
        if (!cj.hasNewbieTimeRemaining(player.getUniqueId())) {
            lang.send(player, "pvp.newbie-toggle-expired");
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }

        boolean wantActive = toggleArg.equals("on");
        int left = cj.newbieSecondsLeft(player.getUniqueId());
        cj.setNewbieProtectionActive(player, wantActive);
        lang.send(player, wantActive ? "pvp.newbie-toggled-on" : "pvp.newbie-toggled-off",
                Placeholder.parsed("time", CombatJailManager.formatDuration(left)));
        SoundUtil.play(player, plugin, lang, wantActive ? "skill-upgrade" : "wand-select");
        return true;
    }

    private boolean handleJailSet(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        plugin.getCombatJailManager().setJailLocation(player.getLocation());
        CombatJailManager.JailLocation jail = plugin.getCombatJailManager().jailLocation();
        lang.send(player, "pvp.jail-set",
                Placeholder.parsed("location", jail.pretty()));
        SoundUtil.play(player, plugin, lang, "region-created");
        return true;
    }

    private boolean handleJail(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 2) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/farmjail <name> <duration>"));
            return true;
        }
        OfflinePlayer target = resolveTarget(args[0]);
        if (target == null) {
            lang.send(sender, "coins.unknown-player",
                    Placeholder.parsed("player", args[0]));
            return true;
        }
        int seconds = CombatJailManager.parseDurationSeconds(args[1]);
        if (seconds <= 0) {
            lang.send(sender, "pvp.invalid-duration",
                    Placeholder.parsed("input", args[1]));
            return true;
        }
        String targetName = target.getName() == null ? args[0] : target.getName();
        // Remember where an online target was standing so /farmunjail can send
        // them straight back when the sentence expires.
        Player online = Bukkit.getPlayerExact(targetName);
        plugin.getCombatJailManager().jail(target.getUniqueId(), targetName, seconds, "ADMIN",
                online != null ? online.getLocation() : null);
        lang.send(sender, "pvp.jailed-sender",
                Placeholder.parsed("player", targetName),
                Placeholder.parsed("time", CombatJailManager.formatDuration(seconds)));
        return true;
    }

    private boolean handleUnjail(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 1) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/farmunjail <name>"));
            return true;
        }
        OfflinePlayer target = resolveTarget(args[0]);
        if (target == null) {
            lang.send(sender, "coins.unknown-player",
                    Placeholder.parsed("player", args[0]));
            return true;
        }
        String targetName = target.getName() == null ? args[0] : target.getName();
        if (plugin.getCombatJailManager().unjail(target.getUniqueId())) {
            lang.send(sender, "pvp.unjailed-sender",
                    Placeholder.parsed("player", targetName));
        } else {
            lang.send(sender, "pvp.not-jailed",
                    Placeholder.parsed("player", targetName));
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private OfflinePlayer resolveTarget(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        for (PlayerProfile profile : plugin.getSkillManager().profiles()) {
            if (name.equalsIgnoreCase(profile.lastKnownName())) {
                return Bukkit.getOfflinePlayer(profile.uuid());
            }
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline : null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (mode == Mode.PVP_PROTECTION) {
            if (args.length == 1) {
                return FarmCommand.filter(List.of("protection", "off", "on"), args[0].toLowerCase(Locale.ROOT));
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("protection")) {
                return FarmCommand.filter(List.of("off", "on"), args[1].toLowerCase(Locale.ROOT));
            }
            return List.of();
        }
        if (mode == Mode.JAIL_SET) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> names = new ArrayList<>();
            if (mode == Mode.UNJAIL) {
                plugin.getCombatJailManager().activeSentences()
                        .forEach(s -> names.add(s.name()));
            }
            Bukkit.getOnlinePlayers().forEach(p -> {
                if (!names.contains(p.getName())) {
                    names.add(p.getName());
                }
            });
            return FarmCommand.filter(names, args[0].toLowerCase(Locale.ROOT));
        }
        if (mode == Mode.JAIL && args.length == 2) {
            return FarmCommand.filter(List.of("60s", "5m", "10m", "30m", "1h"), args[1].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}
