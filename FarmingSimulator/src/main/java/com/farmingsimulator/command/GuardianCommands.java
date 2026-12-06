package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.GuardianManager;
import com.farmingsimulator.manager.LanguageManager;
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
 * Admin tooling for Farmer Guardians.
 *
 * <pre>
 *   /farmeregg &lt;level&gt; [amount]      receive deployable guardian eggs
 *   /farmerspawnset &lt;level&gt;          register a patrol post where you stand
 *   /farmerspawnset list             list every post
 *   /farmerspawnset remove &lt;id&gt;      delete a post
 * </pre>
 */
public class GuardianCommands implements TabExecutor {

    private final FarmingSimulator plugin;
    private final boolean eggMode;

    public GuardianCommands(FarmingSimulator plugin, boolean eggMode) {
        this.plugin = plugin;
        this.eggMode = eggMode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.admin")) {
            lang.send(player, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        return eggMode ? handleEgg(player, args) : handleSpawnSet(player, args);
    }

    // ─── /farmeregg <level> [amount] ───

    private boolean handleEgg(Player player, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 1) {
            lang.send(player, "messages.usage", Placeholder.parsed("usage", "/farmeregg <level> [amount]"));
            return true;
        }
        int level = parseLevel(args[0]);
        if (level < 0) {
            lang.send(player, "guardian.invalid-level",
                    Placeholder.parsed("input", args[0]),
                    Placeholder.parsed("max", String.valueOf(GuardianManager.MAX_LEVEL)));
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }
        int amount = 1;
        if (args.length >= 2) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[1])));
            } catch (NumberFormatException ignored) {
                amount = 1;
            }
        }
        ItemStack egg = plugin.getGuardianManager().createEgg(level, amount);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(egg);
        overflow.values().forEach(stack -> player.getWorld().dropItemNaturally(player.getLocation(), stack));

        lang.send(player, "guardian.egg-given",
                Placeholder.parsed("level", String.valueOf(level)),
                Placeholder.parsed("amount", String.valueOf(amount)));
        SoundUtil.play(player, plugin, lang, "wand-given");
        return true;
    }

    // ─── /farmerspawnset <level> | list | remove <id> ───

    private boolean handleSpawnSet(Player player, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        GuardianManager guardians = plugin.getGuardianManager();

        if (args.length >= 1 && args[0].equalsIgnoreCase("list")) {
            List<GuardianManager.SpawnPoint> points = guardians.points();
            if (points.isEmpty()) {
                lang.send(player, "guardian.post-list-empty");
                return true;
            }
            lang.send(player, "guardian.post-list-header");
            for (GuardianManager.SpawnPoint point : points) {
                lang.send(player, "guardian.post-list-entry",
                        Placeholder.parsed("id", point.id()),
                        Placeholder.parsed("level", String.valueOf(point.level())),
                        Placeholder.parsed("location", point.pretty()));
            }
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("remove")) {
            if (guardians.removePoint(args[1])) {
                lang.send(player, "guardian.post-removed", Placeholder.parsed("id", args[1]));
                SoundUtil.play(player, plugin, lang, "region-deleted");
            } else {
                lang.send(player, "guardian.post-not-found", Placeholder.parsed("id", args[1]));
                SoundUtil.play(player, plugin, lang, "error");
            }
            return true;
        }

        if (args.length < 1) {
            lang.send(player, "messages.usage",
                    Placeholder.parsed("usage", "/farmerspawnset <level> | list | remove <id>"));
            return true;
        }
        int level = parseLevel(args[0]);
        if (level < 0) {
            lang.send(player, "guardian.invalid-level",
                    Placeholder.parsed("input", args[0]),
                    Placeholder.parsed("max", String.valueOf(GuardianManager.MAX_LEVEL)));
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }

        GuardianManager.SpawnPoint point = guardians.addPoint(player.getLocation(), level);
        lang.send(player, "guardian.post-created",
                Placeholder.parsed("id", point.id()),
                Placeholder.parsed("level", String.valueOf(level)),
                Placeholder.parsed("radius", String.valueOf((int) guardians.activationRadius())),
                Placeholder.parsed("location", point.pretty()));
        SoundUtil.play(player, plugin, lang, "region-created");
        return true;
    }

    private int parseLevel(String raw) {
        try {
            int value = Integer.parseInt(raw.trim());
            return (value < 1 || value > GuardianManager.MAX_LEVEL) ? -1 : value;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            if (!eggMode) {
                options.add("list");
                options.add("remove");
            }
            for (int preset : new int[]{1, 5, 10, 20, 30, 40, 50}) {
                options.add(String.valueOf(preset));
            }
            return FarmCommand.filter(options, args[0].toLowerCase(Locale.ROOT));
        }
        if (args.length == 2) {
            if (eggMode) {
                return FarmCommand.filter(List.of("1", "8", "16", "64"), args[1]);
            }
            if (args[0].equalsIgnoreCase("remove")) {
                List<String> ids = plugin.getGuardianManager().points().stream()
                        .map(GuardianManager.SpawnPoint::id).toList();
                return FarmCommand.filter(ids, args[1]);
            }
        }
        return List.of();
    }
}
