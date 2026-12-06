package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.Progression;
import com.farmingsimulator.util.MultiCards;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The five admin commands of the level / rebirth / multiplier system.
 *
 * <pre>
 *   /setrebirth &lt;player&gt; &lt;count&gt;             set a farmer's rebirth count (each is worth +2.0)
 *   /multiplier set &lt;player&gt; &lt;amount&gt;        set the PERMANENT multiplier (survives rebirth)
 *   /multiplierunlimit set &lt;player&gt; &lt;amount&gt; set the NON-permanent multiplier (a rebirth wipes it)
 *   /multicard give &lt;player&gt; [amount]         hand over a permanent-multiplier card
 *   /multiunlimitcard give &lt;player&gt; [amount]  hand over a non-permanent-multiplier card
 * </pre>
 * <p>All require {@code farmingsimulator.admin}. A card's amount defaults to 1.0.</p>
 */
public class ProgressionCommands implements TabExecutor {

    public enum Mode {
        SET_REBIRTH,
        MULTIPLIER,
        MULTIPLIER_UNLIMIT,
        MULTI_CARD,
        MULTI_UNLIMIT_CARD
    }

    private static final double DEFAULT_CARD_AMOUNT = 1.0D;

    private final FarmingSimulator plugin;
    private final Mode mode;

    public ProgressionCommands(FarmingSimulator plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission",
                    Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        return switch (mode) {
            case SET_REBIRTH -> setRebirth(sender, label, args);
            case MULTIPLIER -> setMultiplier(sender, label, args, true);
            case MULTIPLIER_UNLIMIT -> setMultiplier(sender, label, args, false);
            case MULTI_CARD -> giveCard(sender, label, args, MultiCards.Kind.PERMANENT);
            case MULTI_UNLIMIT_CARD -> giveCard(sender, label, args, MultiCards.Kind.TEMPORARY);
        };
    }

    // ─── /setrebirth <player> <count> ───

    private boolean setRebirth(CommandSender sender, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 2) {
            usage(sender, "/" + label + " <player> <count>");
            return true;
        }
        OfflinePlayer target = resolveTarget(args[0]);
        if (target == null) {
            lang.send(sender, "coins.unknown-player", Placeholder.parsed("player", args[0]));
            return true;
        }
        int count;
        try {
            count = Integer.parseInt(args[1].trim());
        } catch (NumberFormatException invalid) {
            lang.send(sender, "coins.invalid-amount", Placeholder.parsed("input", args[1]));
            return true;
        }
        if (count < 0 || count > 1_000_000) {
            lang.send(sender, "coins.invalid-amount", Placeholder.parsed("input", args[1]));
            return true;
        }

        UUID id = target.getUniqueId();
        plugin.getProgression().setRebirths(id, count);
        String name = nameOf(target, args[0]);
        var total = Placeholder.parsed("multiplier", Progression.format(plugin.getProgression().multiplier(id)));
        lang.send(sender, "progression.rebirth-set-sender",
                Placeholder.parsed("player", name), Placeholder.parsed("amount", String.valueOf(count)), total);
        Player online = target.getPlayer();
        if (online != null) {
            lang.send(online, "progression.rebirth-set-target",
                    Placeholder.parsed("amount", String.valueOf(count)), total);
        }
        persist();
        return true;
    }

    // ─── /multiplier set <player> <amount>  and  /multiplierunlimit set ... ───

    private boolean setMultiplier(CommandSender sender, String label, String[] args, boolean permanent) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 3 || !args[0].equalsIgnoreCase("set")) {
            usage(sender, "/" + label + " set <player> <amount>");
            return true;
        }
        OfflinePlayer target = resolveTarget(args[1]);
        if (target == null) {
            lang.send(sender, "coins.unknown-player", Placeholder.parsed("player", args[1]));
            return true;
        }
        Double amount = Progression.parseAmount(args[2]);
        if (amount == null) {
            lang.send(sender, "coins.invalid-amount", Placeholder.parsed("input", args[2]));
            return true;
        }

        UUID id = target.getUniqueId();
        if (permanent) {
            plugin.getProgression().setPermanent(id, amount);
        } else {
            plugin.getProgression().setTemporary(id, amount);
        }
        String kind = lang.raw(permanent ? "progression.kind-permanent" : "progression.kind-temporary");
        var total = Placeholder.parsed("multiplier", Progression.format(plugin.getProgression().multiplier(id)));
        var kindTag = Placeholder.parsed("kind", kind);
        var amountTag = Placeholder.parsed("amount", Progression.format(amount));
        lang.send(sender, "progression.multiplier-set-sender",
                Placeholder.parsed("player", nameOf(target, args[1])), kindTag, amountTag, total);
        Player online = target.getPlayer();
        if (online != null) {
            lang.send(online, "progression.multiplier-set-target", kindTag, amountTag, total);
        }
        persist();
        return true;
    }

    // ─── /multicard give <player> [amount]  and  /multiunlimitcard give ... ───

    private boolean giveCard(CommandSender sender, String label, String[] args, MultiCards.Kind kind) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 2 || !args[0].equalsIgnoreCase("give")) {
            usage(sender, "/" + label + " give <player> [amount]");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            lang.send(sender, "progression.card-offline", Placeholder.parsed("player", args[1]));
            return true;
        }
        double amount = DEFAULT_CARD_AMOUNT;
        if (args.length >= 3) {
            Double parsed = Progression.parseAmount(args[2]);
            if (parsed == null || parsed <= 0.0D) {
                lang.send(sender, "coins.invalid-amount", Placeholder.parsed("input", args[2]));
                return true;
            }
            amount = parsed;
        }

        ItemStack card = MultiCards.create(plugin, kind, amount);
        Map<Integer, ItemStack> overflow = target.getInventory().addItem(card);
        // A card is a one-off, hand-delivered item, so spilling it is fine (and the
        // admin is told the bag was full) — unlike farm produce, it must never vanish.
        overflow.values().forEach(rest -> target.getWorld().dropItemNaturally(target.getLocation(), rest));

        var kindTag = Placeholder.parsed("kind", lang.raw(kind == MultiCards.Kind.PERMANENT
                ? "progression.kind-permanent" : "progression.kind-temporary"));
        var amountTag = Placeholder.parsed("amount", Progression.format(amount));
        lang.send(sender, "progression.card-given-sender",
                Placeholder.parsed("player", target.getName()), kindTag, amountTag);
        lang.send(target, "progression.card-received", kindTag, amountTag);
        SoundUtil.play(target, plugin, lang, "coin-drop");
        return true;
    }

    // ─── helpers ───

    private void usage(CommandSender sender, String usage) {
        plugin.getLanguageManager().send(sender, "messages.usage", Placeholder.parsed("usage", usage));
    }

    private void persist() {
        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
    }

    private static String nameOf(OfflinePlayer target, String fallback) {
        return target.getName() == null ? fallback : target.getName();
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
        if (!sender.hasPermission("farmingsimulator.admin")) {
            return List.of();
        }
        boolean flat = mode == Mode.SET_REBIRTH;           // /setrebirth <player> <count>
        int playerArg = flat ? 1 : 2;
        int amountArg = flat ? 2 : 3;
        String verb = (mode == Mode.MULTI_CARD || mode == Mode.MULTI_UNLIMIT_CARD) ? "give" : "set";

        if (!flat && args.length == 1) {
            return FarmCommand.filter(List.of(verb), args[0].toLowerCase(Locale.ROOT));
        }
        if (args.length == playerArg) {
            List<String> names = new ArrayList<>();
            Bukkit.getOnlinePlayers().forEach(p -> names.add(p.getName()));
            return FarmCommand.filter(names, args[playerArg - 1].toLowerCase(Locale.ROOT));
        }
        if (args.length == amountArg) {
            return FarmCommand.filter(flat ? List.of("0", "1", "5", "10") : List.of("0.5", "1", "5", "10"),
                    args[amountArg - 1].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}
