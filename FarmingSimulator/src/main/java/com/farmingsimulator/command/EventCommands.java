package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.ChestDropManager;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.ChestTier;
import com.farmingsimulator.model.FarmWeather;
import com.farmingsimulator.util.ItemFactory;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Admin commands for the two live events.
 *
 * <pre>
 *   /farmweather start &lt;candy|radioactive&gt; [seconds]
 *   /farmweather stop | status
 *
 *   /chestwand &lt;normal|rare|legendary&gt;   wand — right-click to mark a pad
 *   /chestspawntime &lt;hour&gt;               schedule an hour (24 = midnight)
 *   /chestspawntime list|clear|remove &lt;hour&gt;
 *   /chestdropstart                      fire the event right now
 * </pre>
 */
public class EventCommands implements TabExecutor {

    /** Which command this instance is bound to. */
    public enum Mode { WEATHER, CHEST_WAND, CHEST_TIME, CHEST_START, CHEST_END, CHEST_MANAGE }

    private final FarmingSimulator plugin;
    private final Mode mode;

    public EventCommands(FarmingSimulator plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        return switch (mode) {
            case WEATHER -> weather(sender, args);
            case CHEST_WAND -> chestWand(sender, args);
            case CHEST_TIME -> chestTime(sender, args);
            case CHEST_START -> chestStart(sender);
            case CHEST_END -> chestEnd(sender);
            case CHEST_MANAGE -> chestManage(sender, args);
        };
    }

    // ─── /farmweather ───

    private boolean weather(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "status" -> {
                FarmWeather current = plugin.getWeatherManager().active();
                if (current == null) {
                    lang.send(sender, "weather.status-clear");
                } else {
                    lang.send(sender, "weather.status-active",
                            Placeholder.parsed("weather", plugin.getWeatherManager().displayName(current)),
                            Placeholder.parsed("seconds",
                                    String.valueOf(plugin.getWeatherManager().secondsLeft())));
                }
                return true;
            }
            case "stop" -> {
                if (plugin.getWeatherManager().stop()) {
                    lang.send(sender, "weather.stopped");
                } else {
                    lang.send(sender, "weather.status-clear");
                }
                return true;
            }
            case "start" -> {
                if (args.length < 2) {
                    lang.send(sender, "messages.usage",
                            Placeholder.parsed("usage", "/farmweather start <" + FarmWeather.available() + "> [seconds]"));
                    return true;
                }
                java.util.List<FarmWeather> selected = new java.util.ArrayList<>();
                for (String name : args[1].split("[+,]")) {
                    FarmWeather front = FarmWeather.fromKey(name).orElse(null);
                    if (front == null) {
                        lang.send(sender, "weather.unknown", Placeholder.parsed("input", name),
                                Placeholder.parsed("available", FarmWeather.available()));
                        return true;
                    }
                    if (!selected.contains(front)) selected.add(front);
                }
                if (selected.isEmpty()) return true;
                int seconds = selected.stream().mapToInt(plugin.getWeatherManager()::durationSeconds).max().orElse(300);
                if (args.length >= 3) {
                    try { seconds = Math.max(10, Integer.parseInt(args[2])); } catch (NumberFormatException ignored) { }
                }
                final int duration = seconds;
                final java.util.List<FarmWeather> chosen = selected;
                plugin.getSched().runGlobal(plugin, () -> plugin.getWeatherManager().begin(chosen, duration));
                return true;
            }
            default -> {
                lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", sub));
                return true;
            }
        }
    }

    // ─── /chestwand <tier> ───

    private boolean chestWand(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        if (args.length < 1) {
            lang.send(player, "messages.usage",
                    Placeholder.parsed("usage", "/chestwand <" + ChestTier.available() + ">"));
            return true;
        }
        ChestTier tier = ChestTier.fromKey(args[0]).orElse(null);
        if (tier == null) {
            lang.send(player, "chest.unknown-tier",
                    Placeholder.parsed("input", args[0]),
                    Placeholder.parsed("available", ChestTier.available()));
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }
        ItemStack wand = ItemFactory.createChestWand(plugin, tier);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(wand);
        overflow.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));

        lang.send(player, "chest.wand-given",
                Placeholder.parsed("tier", plugin.getChestDropManager().displayName(tier)));
        SoundUtil.play(player, plugin, lang, "wand-given");
        return true;
    }

    // ─── /chestspawntime ───

    private boolean chestTime(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        ChestDropManager chests = plugin.getChestDropManager();

        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            var hours = chests.spawnHours();
            if (hours.isEmpty()) {
                lang.send(sender, "chest.time-empty");
                return true;
            }
            lang.send(sender, "chest.time-header");
            hours.stream().sorted().forEach(hour -> lang.send(sender, "chest.time-entry",
                    Placeholder.parsed("hour", String.format("%02d:00", hour))));
            return true;
        }
        if (args[0].equalsIgnoreCase("clear")) {
            chests.clearHours();
            lang.send(sender, "chest.time-cleared");
            return true;
        }

        boolean removing = args[0].equalsIgnoreCase("remove");
        String raw = removing ? (args.length >= 2 ? args[1] : "") : args[0];
        int hour;
        try {
            hour = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            lang.send(sender, "chest.time-invalid", Placeholder.parsed("input", raw));
            return true;
        }
        if (hour < 0 || hour > 24) {
            lang.send(sender, "chest.time-invalid", Placeholder.parsed("input", raw));
            return true;
        }

        int normalised = hour % 24; // 24 means midnight
        String label = String.format("%02d:00", normalised);
        if (removing) {
            lang.send(sender, chests.removeHour(normalised) ? "chest.time-removed" : "chest.time-missing",
                    Placeholder.parsed("hour", label));
        } else {
            lang.send(sender, chests.addHour(normalised) ? "chest.time-added" : "chest.time-exists",
                    Placeholder.parsed("hour", label));
        }
        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, lang, "tune-success");
        }
        return true;
    }

    // ─── /chestdropstart ───

    private boolean chestStart(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        int dropped = plugin.getChestDropManager().dropAll();
        if (dropped == 0) {
            lang.send(sender, "chest.no-pads");
            return true;
        }
        lang.send(sender, "chest.started", Placeholder.parsed("count", String.valueOf(dropped)));
        return true;
    }

    // ─── /chestdropend ───

    private boolean chestEnd(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        int removed = plugin.getChestDropManager().endEvent();
        if (removed == 0) {
            lang.send(sender, "chest.none-live");
            return true;
        }
        lang.send(sender, "chest.ended", Placeholder.parsed("count", String.valueOf(removed)));
        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, lang, "region-deleted");
        }
        return true;
    }

    // ─── /chestdrop delete|list ───

    private boolean chestManage(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        ChestDropManager chests = plugin.getChestDropManager();
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);

        if (sub.equals("list")) {
            var pads = chests.pads();
            if (pads.isEmpty()) {
                lang.send(sender, "chest.pad-list-empty");
                return true;
            }
            lang.send(sender, "chest.pad-list-header",
                    Placeholder.parsed("count", String.valueOf(pads.size())));
            for (ChestDropManager.Pad pad : pads) {
                lang.send(sender, "chest.pad-list-entry",
                        Placeholder.parsed("id", pad.id()),
                        Placeholder.parsed("tier", chests.displayName(pad.tier())),
                        Placeholder.parsed("location", pad.pretty()));
            }
            return true;
        }

        if (sub.equals("delete") || sub.equals("remove")) {
            if (args.length < 2) {
                lang.send(sender, "messages.usage",
                        Placeholder.parsed("usage", "/chestdrop delete <id|all>"));
                return true;
            }
            if (args[1].equalsIgnoreCase("all")) {
                int count = chests.pads().size();
                chests.pads().forEach(pad -> chests.removePad(pad.id()));
                lang.send(sender, "chest.pad-cleared", Placeholder.parsed("count", String.valueOf(count)));
                return true;
            }
            if (chests.removePad(args[1])) {
                lang.send(sender, "chest.pad-deleted", Placeholder.parsed("id", args[1]));
                if (sender instanceof Player player) {
                    SoundUtil.play(player, plugin, lang, "region-deleted");
                }
            } else {
                lang.send(sender, "chest.pad-not-found", Placeholder.parsed("id", args[1]));
                if (sender instanceof Player player) {
                    SoundUtil.play(player, plugin, lang, "error");
                }
            }
            return true;
        }

        lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", sub));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        switch (mode) {
            case WEATHER -> {
                if (args.length == 1) {
                    return FarmCommand.filter(List.of("start", "stop", "status"), args[0]);
                }
                if (args.length == 2 && args[0].equalsIgnoreCase("start")) {
                    return FarmCommand.filter(java.util.Arrays.stream(FarmWeather.values()).map(FarmWeather::key).toList(), args[1]);
                }
            }
            case CHEST_WAND -> {
                if (args.length == 1) {
                    return FarmCommand.filter(List.of("normal", "rare", "legendary"), args[0]);
                }
            }
            case CHEST_TIME -> {
                if (args.length == 1) {
                    List<String> options = new ArrayList<>(List.of("list", "clear", "remove"));
                    for (int hour : new int[]{0, 6, 12, 18, 20, 24}) {
                        options.add(String.valueOf(hour));
                    }
                    return FarmCommand.filter(options, args[0]);
                }
            }
            case CHEST_MANAGE -> {
                if (args.length == 1) {
                    return FarmCommand.filter(List.of("delete", "list"), args[0]);
                }
                if (args.length == 2 && !args[0].equalsIgnoreCase("list")) {
                    List<String> ids = new ArrayList<>(List.of("all"));
                    plugin.getChestDropManager().pads()
                            .forEach(pad -> ids.add(pad.id()));
                    return FarmCommand.filter(ids, args[1]);
                }
            }
            default -> {
                return List.of();
            }
        }
        return List.of();
    }
}
