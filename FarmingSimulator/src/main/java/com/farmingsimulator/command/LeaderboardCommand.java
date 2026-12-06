package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.LeaderboardManager;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Admin control for the single, six-category animated leaderboard. */
public class LeaderboardCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public LeaderboardCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        LeaderboardManager boards = plugin.getLeaderboardManager();
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);

        try {
            return switch (sub) {
                case "help" -> help(sender);
                case "spawn" -> spawn(sender, args, boards);
                case "start" -> start(sender, boards);
                case "stop" -> stop(sender, boards);
                case "status" -> status(sender, boards);
                case "delete", "remove" -> delete(sender, args, boards);
                case "list" -> list(sender, boards);
                case "refresh", "reload" -> refresh(sender, boards);
                case "debug" -> debug(sender, boards);
                default -> {
                    lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", sub));
                    help(sender);
                    yield true;
                }
            };
        } catch (Throwable failed) {
            // A display/entity failure must never make the command look silent.
            plugin.getLogger().log(java.util.logging.Level.SEVERE,
                    "Leaderboard command failed: /" + label + " " + String.join(" ", args), failed);
            lang.send(sender, "leaderboard.command-error",
                    Placeholder.parsed("error", failed.getClass().getSimpleName()));
            return true;
        }
    }

    private boolean help(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        lang.send(sender, "leaderboard.help-header");
        for (String line : lang.rawList("leaderboard.help-lines")) {
            lang.sendRaw(sender, line);
        }
        lang.send(sender, "leaderboard.help-footer");
        return true;
    }

    private boolean spawn(CommandSender sender, String[] args, LeaderboardManager boards) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        String id = args.length >= 2 ? args[1] : null;
        LeaderboardManager.BoardData board = boards.addBoard(id, player.getLocation());
        lang.send(player, "leaderboard.spawned",
                Placeholder.parsed("id", board.id()),
                Placeholder.parsed("location", board.pretty()));
        SoundUtil.play(player, plugin, lang, "region-created");
        return true;
    }

    private boolean start(CommandSender sender, LeaderboardManager boards) {
        LanguageManager lang = plugin.getLanguageManager();
        if (boards.boards().isEmpty()) {
            lang.send(sender, "leaderboard.no-placement");
        } else if (boards.start()) {
            lang.send(sender, "leaderboard.started");
        } else {
            lang.send(sender, "leaderboard.already-running");
        }
        return true;
    }

    private boolean stop(CommandSender sender, LeaderboardManager boards) {
        LanguageManager lang = plugin.getLanguageManager();
        if (boards.stop()) {
            lang.send(sender, "leaderboard.stopped");
        } else {
            lang.send(sender, "leaderboard.already-stopped");
        }
        return true;
    }

    private boolean status(CommandSender sender, LeaderboardManager boards) {
        plugin.getLanguageManager().send(sender,
                boards.isRunning() ? "leaderboard.status-running" : "leaderboard.status-stopped",
                Placeholder.parsed("count", String.valueOf(boards.boards().size())));
        return true;
    }

    private boolean delete(CommandSender sender, String[] args, LeaderboardManager boards) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 2) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/farmlb remove <id|all>"));
            return true;
        }
        if (args[1].equalsIgnoreCase("all")) {
            int count = boards.clearBoards();
            lang.send(sender, "leaderboard.cleared", Placeholder.parsed("count", String.valueOf(count)));
            return true;
        }
        if (boards.removeBoard(args[1])) {
            lang.send(sender, "leaderboard.deleted", Placeholder.parsed("id", args[1]));
        } else {
            lang.send(sender, "leaderboard.not-found", Placeholder.parsed("id", args[1]));
        }
        return true;
    }

    private boolean list(CommandSender sender, LeaderboardManager boards) {
        LanguageManager lang = plugin.getLanguageManager();
        List<LeaderboardManager.BoardData> list = boards.boards();
        if (list.isEmpty()) {
            lang.send(sender, "leaderboard.list-empty");
            return true;
        }
        lang.send(sender, "leaderboard.list-header",
                Placeholder.parsed("count", String.valueOf(list.size())));
        for (LeaderboardManager.BoardData board : list) {
            lang.send(sender, "leaderboard.list-entry",
                    Placeholder.parsed("id", board.id()),
                    Placeholder.parsed("location", board.pretty()));
        }
        return true;
    }

    private boolean refresh(CommandSender sender, LeaderboardManager boards) {
        boards.reload();
        plugin.getLanguageManager().send(sender, "leaderboard.refreshed");
        return true;
    }

    /** A developer aid, deliberately plain text: shows whether the data is moving and what each top holds. */
    private boolean debug(CommandSender sender, LeaderboardManager boards) {
        java.util.UUID viewer = sender instanceof org.bukkit.entity.Player player ? player.getUniqueId() : null;
        sender.sendMessage(net.kyori.adventure.text.Component.text("[FarmingSimulator] leaderboard debug"));
        for (String line : boards.debugLines(viewer)) {
            sender.sendMessage(net.kyori.adventure.text.Component.text(" · " + line));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return FarmCommand.filter(List.of(
                    "spawn", "start", "stop", "status", "delete", "list", "refresh", "debug", "help"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("delete")
                || args[0].equalsIgnoreCase("remove"))) {
            List<String> ids = new ArrayList<>(List.of("all"));
            plugin.getLeaderboardManager().boards().forEach(board -> ids.add(board.id()));
            return FarmCommand.filter(ids, args[1]);
        }
        return List.of();
    }
}
