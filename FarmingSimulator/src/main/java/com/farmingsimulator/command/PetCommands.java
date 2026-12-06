package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.gui.PetInventoryGui;
import com.farmingsimulator.gui.PetMachineGui;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetMap;
import com.farmingsimulator.model.PetTier;
import com.farmingsimulator.model.PetType;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The pet commands.
 *
 * <pre>
 *   /petinv                              your pets: equip, sell, lock           (everyone)
 *   /petmachine                          fuse five of a kind into the next line (everyone)
 *   /petblock set &lt;map1|map2&gt;            make the block you look at a pet crate   (admin)
 *   /petblock remove | list                                                       (admin)
 *   /give pet &lt;pet&gt; &lt;player&gt; [line]     hand a pet to a player                   (admin)
 *   /petgive  &lt;pet&gt; &lt;player&gt; [line]     the same, as a plain command             (admin)
 * </pre>
 *
 * <p>{@code /give pet} shares its name with vanilla's {@code /give}, so it is caught
 * in {@code PetListener} instead of registered — everything else still reaches vanilla.</p>
 */
public class PetCommands implements TabExecutor {

    public enum Mode {
        INVENTORY,
        MACHINE,
        BLOCK,
        GIVE
    }

    private final FarmingSimulator plugin;
    private final Mode mode;

    public PetCommands(FarmingSimulator plugin, Mode mode) {
        this.plugin = plugin;
        this.mode = mode;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (mode) {
            case INVENTORY -> open(sender, false);
            case MACHINE -> open(sender, true);
            case BLOCK -> block(sender, args);
            case GIVE -> give(plugin, sender, args);
        }
        return true;
    }

    // ─── /petinv, /petmachine ───

    private void open(CommandSender sender, boolean machine) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return;
        }
        if (!player.hasPermission("farmingsimulator.pets")) {
            lang.send(player, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.pets"));
            return;
        }
        if (!plugin.getPets().enabled() || plugin.getPetRolls().isRolling(player.getUniqueId())) {
            return;
        }
        if (machine) {
            new PetMachineGui(plugin, player).open();
        } else {
            new PetInventoryGui(plugin, player).open();
        }
        SoundUtil.play(player, plugin, lang, "gui-open");
    }

    // ─── /petblock ───

    private void block(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);

        if (sub.equals("list")) {
            Map<BlockKey, PetMap> crates = plugin.getPets().crates();
            lang.send(sender, "pets.block-list-header", Placeholder.parsed("count", String.valueOf(crates.size())));
            crates.forEach((key, map) -> lang.send(sender, "pets.block-list-entry",
                    Placeholder.parsed("map", lang.raw("pets.maps." + map.key())),
                    Placeholder.parsed("where", key.toString())));
            return;
        }
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return;
        }
        if (!sub.equals("set") && !sub.equals("remove")) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/petblock set <" + PetMap.available() + "> | remove | list"));
            return;
        }

        Block target = player.getTargetBlockExact(6);
        if (target == null || target.getType() == Material.AIR) {
            lang.send(sender, "pets.block-look");
            return;
        }
        if (sub.equals("remove")) {
            if (plugin.getPets().removeCrate(target)) {
                lang.send(sender, "pets.block-removed", Placeholder.parsed("map", "—"));
            } else {
                lang.send(sender, "pets.block-none");
            }
            return;
        }
        PetMap map = args.length < 2 ? null : PetMap.fromKey(args[1]).orElse(null);
        if (map == null) {
            lang.send(sender, "messages.usage", Placeholder.parsed("usage", "/petblock set <" + PetMap.available() + ">"));
            return;
        }
        plugin.getPets().addCrate(target, map);
        lang.send(sender, "pets.block-set",
                Placeholder.parsed("map", lang.raw("pets.maps." + map.key())),
                Placeholder.parsed("where", BlockKey.of(target).toString()),
                Placeholder.parsed("cost", String.valueOf(plugin.getPets().cost(map))),
                Placeholder.parsed("required", String.valueOf(plugin.getPets().requiredRebirths(map))));
        if (sender instanceof Player p) {
            SoundUtil.play(p, plugin, lang, "pet-equip");
        }
    }

    // ─── /give pet ───

    /**
     * Hands a pet to a player. Shared by {@code /petgive} and the intercepted
     * {@code /give pet}; {@code args} is everything after the word {@code pet}.
     */
    public static void give(FarmingSimulator plugin, CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return;
        }
        String pets = Arrays.stream(PetType.values()).map(PetType::key).collect(Collectors.joining(", "));
        if (args.length < 2) {
            lang.send(sender, "pets.give-usage", Placeholder.parsed("pets", pets));
            return;
        }
        PetType type = PetType.fromKey(args[0]).orElse(null);
        if (type == null) {
            lang.send(sender, "pets.give-unknown-pet",
                    Placeholder.parsed("input", args[0]), Placeholder.parsed("pets", pets));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            lang.send(sender, "pets.give-offline", Placeholder.parsed("player", args[1]));
            return;
        }
        PetTier tier = PetTier.NORMAL;
        if (args.length >= 3) {
            tier = PetTier.fromKey(args[2]).orElse(null);
            if (tier == null) {
                lang.send(sender, "pets.give-unknown-tier", Placeholder.parsed("input", args[2]));
                return;
            }
        }

        OwnedPet pet = plugin.getPets().grant(target.getUniqueId(), type, tier);
        if (pet == null) {
            lang.send(sender, "pets.give-full", Placeholder.parsed("player", target.getName()));
            return;
        }
        var name = Placeholder.component("pet", plugin.getPets().displayName(pet));
        lang.send(sender, "pets.give-sender", Placeholder.parsed("player", target.getName()), name);
        lang.send(target, "pets.give-target", name);
        SoundUtil.play(target, plugin, lang, "pet-roll-rare");
        plugin.getPets().saveAsync();
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> options = new ArrayList<>();
        if (mode == Mode.GIVE && sender.hasPermission("farmingsimulator.admin")) {
            if (args.length == 1) {
                Arrays.stream(PetType.values()).forEach(type -> options.add(type.key()));
            } else if (args.length == 2) {
                Bukkit.getOnlinePlayers().forEach(online -> options.add(online.getName()));
            } else if (args.length == 3) {
                Arrays.stream(PetTier.values()).forEach(tier -> options.add(tier.key()));
            }
            return FarmCommand.filter(options, args[args.length - 1].toLowerCase(Locale.ROOT));
        }
        if (mode == Mode.BLOCK && sender.hasPermission("farmingsimulator.admin")) {
            if (args.length == 1) {
                options.addAll(List.of("set", "remove", "list"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
                Arrays.stream(PetMap.values()).forEach(map -> options.add(map.key()));
            }
            return FarmCommand.filter(options, args[args.length - 1].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}
