package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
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
 * {@code /farmcoin} — wallet management.
 *
 * <pre>
 *   /farmcoin                       show your own balance
 *   /farmcoin balance [player]      inspect a balance
 *   /farmcoin give &lt;player&gt; &lt;n&gt;      admin: mint coins
 *   /farmcoin take &lt;player&gt; &lt;n&gt;      admin: burn coins
 *   /farmcoin set  &lt;player&gt; &lt;n&gt;      admin: overwrite a balance
 * </pre>
 */
public class FarmCoinCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public FarmCoinCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();

        if (args.length == 0) {
            return showBalance(sender, sender instanceof Player p ? p.getName() : null);
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("balance") || sub.equals("bal")) {
            return showBalance(sender, args.length >= 2 ? args[1] : (sender instanceof Player p ? p.getName() : null));
        }

        if (!sub.equals("give") && !sub.equals("take") && !sub.equals("set")) {
            lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", args[0]));
            return true;
        }

        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        if (args.length < 3) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/farmcoin " + sub + " <player> <amount>"));
            return true;
        }

        OfflinePlayer target = resolveTarget(args[1]);
        if (target == null) {
            lang.send(sender, "coins.unknown-player", Placeholder.parsed("player", args[1]));
            return true;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            lang.send(sender, "coins.invalid-amount", Placeholder.parsed("input", args[2]));
            return true;
        }
        if (amount < 0 || (amount == 0 && !sub.equals("set"))) {
            lang.send(sender, "coins.invalid-amount", Placeholder.parsed("input", args[2]));
            return true;
        }

        PlayerProfile profile = plugin.getSkillManager().profile(target.getUniqueId());
        String targetName = target.getName() == null ? args[1] : target.getName();

        switch (sub) {
            case "give" -> profile.addCoins(amount);
            case "take" -> profile.addCoins(-amount);
            case "set" -> profile.setCoins(amount);
            default -> {
                return true;
            }
        }

        String balance = String.valueOf(profile.coins());
        lang.send(sender, "coins." + sub + "-sender",
                Placeholder.parsed("player", targetName),
                Placeholder.parsed("amount", String.valueOf(amount)),
                Placeholder.parsed("balance", balance));

        Player online = target.getPlayer();
        if (online != null) {
            lang.send(online, "coins." + sub + "-target",
                    Placeholder.parsed("amount", String.valueOf(amount)),
                    Placeholder.parsed("balance", balance));
            SoundUtil.play(online, plugin, lang, sub.equals("take") ? "error" : "coin-drop");
        }
        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
        return true;
    }

    private boolean showBalance(CommandSender sender, String name) {
        LanguageManager lang = plugin.getLanguageManager();
        if (name == null) {
            lang.send(sender, "messages.usage", Placeholder.parsed("usage", "/farmcoin balance <player>"));
            return true;
        }
        OfflinePlayer target = resolveTarget(name);
        if (target == null) {
            lang.send(sender, "coins.unknown-player", Placeholder.parsed("player", name));
            return true;
        }
        PlayerProfile profile = plugin.getSkillManager().profile(target.getUniqueId());
        lang.send(sender, "coins.balance",
                Placeholder.parsed("player", target.getName() == null ? name : target.getName()),
                Placeholder.parsed("coins", String.valueOf(profile.coins())),
                Placeholder.parsed("earned", String.valueOf(profile.lifetimeEarned())));
        return true;
    }

    @SuppressWarnings("deprecation")
    private OfflinePlayer resolveTarget(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() ? offline : null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("balance"));
            if (sender.hasPermission("farmingsimulator.admin")) {
                subs.addAll(List.of("give", "take", "set"));
            }
            return FarmCommand.filter(subs, args[0]);
        }
        if (args.length == 2) {
            List<String> names = Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            return FarmCommand.filter(names, args[1]);
        }
        if (args.length == 3) {
            return FarmCommand.filter(List.of("1", "10", "50", "100"), args[2]);
        }
        return List.of();
    }
}
