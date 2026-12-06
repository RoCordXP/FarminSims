package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.util.SoundUtil;
import com.farmingsimulator.weapon.WeaponSkill;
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
import java.util.stream.Collectors;

/**
 * {@code /weaponskill} — forge legendary weapons.
 *
 * <pre>
 *   /weaponskill add &lt;skill&gt;      stamp a skill onto the held weapon
 *   /weaponskill remove &lt;skill&gt;   strip one skill
 *   /weaponskill clear            strip them all
 *   /weaponskill list             show what the held weapon carries
 * </pre>
 */
public class WeaponSkillCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public WeaponSkillCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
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

        ItemStack weapon = player.getInventory().getItemInMainHand();
        if (weapon.getType().isAir()) {
            lang.send(player, "weaponskill.hold-item");
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }

        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "list" -> {
                Set<WeaponSkill> skills = plugin.getWeaponSkillManager().read(weapon);
                if (skills.isEmpty()) {
                    lang.send(player, "weaponskill.list-empty");
                    return true;
                }
                lang.send(player, "weaponskill.list-header");
                for (WeaponSkill skill : skills) {
                    lang.send(player, "weaponskill.list-entry",
                            Placeholder.parsed("skill", plugin.getWeaponSkillManager().displayName(skill)),
                            Placeholder.parsed("cooldown", String.valueOf(plugin.skills().cooldown(skill))),
                            Placeholder.parsed("damage", trim(plugin.skills().damage(skill))));
                }
                return true;
            }
            case "clear" -> {
                plugin.getWeaponSkillManager().clear(weapon);
                lang.send(player, "weaponskill.cleared");
                SoundUtil.play(player, plugin, lang, "tune-success");
                return true;
            }
            case "add", "remove" -> {
                if (args.length < 2) {
                    lang.send(player, "messages.usage",
                            Placeholder.parsed("usage", "/weaponskill " + sub + " <skill>"));
                    return true;
                }
                WeaponSkill skill = WeaponSkill.fromKey(args[1]).orElse(null);
                if (skill == null) {
                    lang.send(player, "weaponskill.unknown",
                            Placeholder.parsed("input", args[1]),
                            Placeholder.parsed("available", available()));
                    SoundUtil.play(player, plugin, lang, "error");
                    return true;
                }
                String name = plugin.getWeaponSkillManager().displayName(skill);

                if (sub.equals("add")) {
                    if (!plugin.getWeaponSkillManager().add(weapon, skill)) {
                        lang.send(player, "weaponskill.already-has", Placeholder.parsed("skill", name));
                        return true;
                    }
                    lang.send(player, "weaponskill.added",
                            Placeholder.parsed("skill", name),
                            Placeholder.parsed("cooldown", String.valueOf(plugin.skills().cooldown(skill))));
                    SoundUtil.play(player, plugin, lang, "skill-maxed");
                } else {
                    if (!plugin.getWeaponSkillManager().remove(weapon, skill)) {
                        lang.send(player, "weaponskill.missing", Placeholder.parsed("skill", name));
                        return true;
                    }
                    lang.send(player, "weaponskill.removed", Placeholder.parsed("skill", name));
                    SoundUtil.play(player, plugin, lang, "region-deleted");
                }
                return true;
            }
            default -> {
                lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", sub));
                return true;
            }
        }
    }

    private String available() {
        return java.util.Arrays.stream(WeaponSkill.values())
                .map(WeaponSkill::key)
                .collect(Collectors.joining(", "));
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format("%.1f", value);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return FarmCommand.filter(List.of("add", "remove", "clear", "list"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove"))) {
            List<String> keys = new ArrayList<>();
            for (WeaponSkill skill : WeaponSkill.values()) {
                keys.add(skill.key());
            }
            return FarmCommand.filter(keys, args[1]);
        }
        return List.of();
    }
}
