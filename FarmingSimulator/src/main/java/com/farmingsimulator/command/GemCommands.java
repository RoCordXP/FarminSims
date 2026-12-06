package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.GemType;
import com.farmingsimulator.util.GemBindings;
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
import java.util.Set;

/**
 * Socketing the five Infinite Stones.
 *
 * <pre>
 *   /farmgemutil add &lt;gem&gt;     add one stone to the held item
 *   /farmgemutil list           show the stones already socketed
 *   /farmgemutil clear          strip every stone
 *   /farmallgemutil add         forge ALL five as one combined skill
 * </pre>
 */
public class GemCommands implements TabExecutor {

    public enum Mode {
        SINGLE,
        COMBINED
    }

    private final FarmingSimulator plugin;
    private final Mode mode;

    public GemCommands(FarmingSimulator plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }

        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir()) {
            lang.send(player, "gem.must-hold-item");
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }

        if (mode == Mode.COMBINED) {
            return addCombined(player, item);
        }

        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        return switch (sub) {
            case "add" -> addSingle(player, item, args);
            case "list" -> list(player, item);
            case "clear" -> {
                GemBindings.clear(plugin, item);
                lang.send(player, "gem.cleared");
                SoundUtil.play(player, plugin, lang, "region-deleted");
                yield true;
            }
            default -> {
                lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", sub));
                yield true;
            }
        };
    }

    private boolean addSingle(Player player, ItemStack item, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 2) {
            lang.send(player, "messages.usage",
                    Placeholder.parsed("usage", "/farmgemutil add <gem>"));
            return true;
        }
        GemType gem = GemType.fromKey(args[1]).orElse(null);
        if (gem == null) {
            lang.send(player, "gem.unknown",
                    Placeholder.parsed("input", args[1]),
                    Placeholder.parsed("available", GemType.available()));
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }
        if (!GemBindings.add(plugin, item, gem)) {
            lang.send(player, "gem.already-has",
                    Placeholder.parsed("gem", lang.raw("gem.names." + gem.key())));
            return true;
        }
        lang.send(player, "gem.added",
                Placeholder.parsed("gem", lang.raw("gem.names." + gem.key())),
                Placeholder.parsed("count", String.valueOf(GemBindings.read(plugin, item).size())));
        SoundUtil.play(player, plugin, lang, "tune-success");
        return true;
    }

    private boolean addCombined(Player player, ItemStack item) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!GemBindings.addAll(plugin, item)) {
            lang.send(player, "gem.all-already");
            return true;
        }
        lang.send(player, "gem.all-added",
                Placeholder.parsed("count", String.valueOf(GemBindings.read(plugin, item).size())));
        SoundUtil.play(player, plugin, lang, "skill-maxed");
        return true;
    }

    private boolean list(Player player, ItemStack item) {
        LanguageManager lang = plugin.getLanguageManager();
        Set<GemType> gems = GemBindings.read(plugin, item);
        if (gems.isEmpty()) {
            lang.send(player, "gem.list-empty");
            return true;
        }
        lang.send(player, "gem.list-header",
                Placeholder.parsed("count", String.valueOf(gems.size())));
        for (GemType gem : gems) {
            lang.send(player, "gem.list-entry",
                    Placeholder.parsed("gem", lang.raw("gem.names." + gem.key())),
                    Placeholder.parsed("effect", gem.defaultName()));
        }
        if (GemBindings.isCombined(plugin, item)) {
            lang.send(player, "gem.list-combined");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (mode == Mode.COMBINED) {
            return List.of();
        }
        if (args.length == 1) {
            return FarmCommand.filter(List.of("add", "list", "clear"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("add")) {
            List<String> keys = new ArrayList<>();
            for (GemType gem : GemType.values()) {
                keys.add(gem.key());
            }
            return FarmCommand.filter(keys, args[1].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}
