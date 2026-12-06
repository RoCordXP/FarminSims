package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.util.SoundUtil;
import com.farmingsimulator.weapon.WeaponSkill;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /cooldown} — wipes legendary skill cooldowns. Admin only.
 *
 * <pre>
 *   /cooldown                   clear your own cooldowns
 *   /cooldown &lt;player&gt;          clear someone else's
 *   /cooldown &lt;player&gt; &lt;skill&gt;  clear just one skill
 *   /cooldown all               clear every online player
 *   /cooldown check [player]    list what is still cooling down
 * </pre>
 */
public class CooldownCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public CooldownCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }

        // /cooldown all
        if (args.length >= 1 && args[0].equalsIgnoreCase("all")) {
            int affected = plugin.getWeaponSkillManager().resetEveryone();
            lang.send(sender, "cooldown.cleared-everyone",
                    Placeholder.parsed("players", String.valueOf(affected)));
            chime(sender);
            return true;
        }

        // /cooldown check [player]
        if (args.length >= 1 && args[0].equalsIgnoreCase("check")) {
            Player target = args.length >= 2
                    ? Bukkit.getPlayerExact(args[1])
                    : (sender instanceof Player self ? self : null);
            if (target == null) {
                lang.send(sender, "cooldown.unknown-player",
                        Placeholder.parsed("player", args.length >= 2 ? args[1] : "-"));
                return true;
            }
            Map<WeaponSkill, Long> live = plugin.getWeaponSkillManager().activeCooldowns(target);
            if (live.isEmpty()) {
                lang.send(sender, "cooldown.none", Placeholder.parsed("player", target.getName()));
                return true;
            }
            lang.send(sender, "cooldown.list-header", Placeholder.parsed("player", target.getName()));
            live.forEach((skill, seconds) -> lang.send(sender, "cooldown.list-entry",
                    Placeholder.parsed("skill", plugin.getWeaponSkillManager().displayName(skill)),
                    Placeholder.parsed("seconds", String.valueOf(seconds))));
            return true;
        }

        // Resolve the target: no argument means the sender.
        Player target;
        if (args.length == 0) {
            if (!(sender instanceof Player self)) {
                lang.send(sender, "messages.usage",
                        Placeholder.parsed("usage", "/cooldown <player|all|check>"));
                return true;
            }
            target = self;
        } else {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                lang.send(sender, "cooldown.unknown-player", Placeholder.parsed("player", args[0]));
                chimeError(sender);
                return true;
            }
        }

        // /cooldown <player> <skill> — clear a single skill.
        if (args.length >= 2) {
            WeaponSkill skill = WeaponSkill.fromKey(args[1]).orElse(null);
            if (skill == null) {
                lang.send(sender, "weaponskill.unknown",
                        Placeholder.parsed("input", args[1]),
                        Placeholder.parsed("available", available()));
                chimeError(sender);
                return true;
            }
            String name = plugin.getWeaponSkillManager().displayName(skill);
            boolean was = plugin.getWeaponSkillManager().reset(target, skill);
            lang.send(sender, was ? "cooldown.cleared-skill" : "cooldown.skill-ready",
                    Placeholder.parsed("player", target.getName()),
                    Placeholder.parsed("skill", name));
            if (was && !target.equals(sender)) {
                lang.send(target, "cooldown.notify-skill", Placeholder.parsed("skill", name));
            }
            chime(sender);
            return true;
        }

        // /cooldown [player] — clear everything.
        int cleared = plugin.getWeaponSkillManager().resetAll(target);
        lang.send(sender, "cooldown.cleared",
                Placeholder.parsed("player", target.getName()),
                Placeholder.parsed("count", String.valueOf(cleared)));
        if (!target.equals(sender)) {
            lang.send(target, "cooldown.notify");
        }
        chime(sender);
        return true;
    }

    private void chime(CommandSender sender) {
        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, plugin.getLanguageManager(), "skill-upgrade");
        }
    }

    private void chimeError(CommandSender sender) {
        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, plugin.getLanguageManager(), "error");
        }
    }

    private String available() {
        List<String> keys = new ArrayList<>();
        for (WeaponSkill skill : WeaponSkill.values()) {
            keys.add(skill.key());
        }
        return String.join(", ", keys);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("all", "check"));
            Bukkit.getOnlinePlayers().forEach(player -> options.add(player.getName()));
            return FarmCommand.filter(options, args[0]);
        }
        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("check")) {
                List<String> names = Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
                return FarmCommand.filter(names, args[1]);
            }
            List<String> keys = new ArrayList<>();
            for (WeaponSkill skill : WeaponSkill.values()) {
                keys.add(skill.key());
            }
            return FarmCommand.filter(keys, args[1].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}
