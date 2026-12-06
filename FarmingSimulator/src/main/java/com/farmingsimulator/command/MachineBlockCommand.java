package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.FarmRules;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.persistence.PersistentDataType;

/**
 * {@code /machineblock} — the glow block that opens the Pet Machine.
 *
 * <pre>
 *   /machineblock glow &lt;#RRGGBB|off&gt;   stamp the block you are holding: when placed it glows in
 *                                       that colour, and right-clicking it opens /petmachine
 *   /machineblock list                  every glow block, with its colour and position
 *   /machineblock remove                unregister the block you are looking at
 * </pre>
 *
 * <p>The colour lives in the held item's persistent data and is copied into a registry when the
 * block is placed — so it survives relogs and restarts, and renaming the item cannot change it.
 * Requires {@code farmingsimulator.admin}.</p>
 */
public class MachineBlockCommand implements TabExecutor {

    /** The sixteen vanilla colour names plus off — a custom colour is typed as #RRGGBB. */
    private static final String[] COLOURS = com.farmingsimulator.model.FarmRules.VANILLA_COLORS.keySet()
            .stream().sorted().toArray(String[]::new);

    private final FarmingSimulator plugin;

    public MachineBlockCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "glow" -> glow(sender, label, args);
            case "list" -> list(sender);
            case "remove" -> remove(sender);
            default -> lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/" + label + " <glow|list|remove>"));
        }
        return true;
    }

    /** The vanilla names, for the tab list — a custom colour is typed as #RRGGBB and not listed. */
    static String[] colourNames() {
        return COLOURS;
    }

    private void glow(CommandSender sender, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return;
        }
        if (args.length < 2) {
            lang.send(sender, "messages.usage",
                    Placeholder.parsed("usage", "/" + label + " glow <#RRGGBB|off>"));
            return;
        }
        String raw = args[1];
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir() || !item.getType().isBlock()) {
            lang.send(player, "pets.machine-block-not-block");
            SoundUtil.play(player, plugin, lang, "error");
            return;
        }
        if (raw.equalsIgnoreCase("off")) {
            if (!stamp(item, null)) {
                lang.send(player, "pets.machine-block-cleared");
                return;
            }
            plugin.getPets().setPendingGlow(player.getUniqueId(), null);
            lang.send(player, "pets.machine-block-cleared");
            SoundUtil.play(player, plugin, lang, "pet-equip");
            return;
        }
        int rgb = FarmRules.parseColor(raw);
        if (rgb < 0) {
            lang.send(player, "pets.machine-block-invalid-color", Placeholder.parsed("input", raw));
            SoundUtil.play(player, plugin, lang, "error");
            return;
        }
        stamp(item, rgb);
        plugin.getPets().setPendingGlow(player.getUniqueId(), rgb);
        // Echo exactly what the player typed: a vanilla name stays a vanilla name.
        lang.send(player, "pets.machine-block-stamped", Placeholder.parsed("input", raw.trim()));
        SoundUtil.play(player, plugin, lang, "pet-equip");
    }

    /** Writes (or removes) the colour on the held item; returns false when there was nothing to clear. */
    private boolean stamp(ItemStack item, Integer rgb) {
        if (!(item.getItemMeta() instanceof ItemMeta meta)) {
            return false;
        }
        if (rgb == null) {
            if (!meta.getPersistentDataContainer().has(plugin.getKeys().machineGlow(), PersistentDataType.STRING)) {
                return false;
            }
            meta.getPersistentDataContainer().remove(plugin.getKeys().machineGlow());
        } else {
            meta.getPersistentDataContainer().set(plugin.getKeys().machineGlow(), PersistentDataType.STRING,
                    String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF));
        }
        item.setItemMeta(meta);
        return true;
    }

    private void list(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        var blocks = plugin.getPets().machineBlocks();
        lang.send(sender, "pets.machine-block-list-header",
                Placeholder.parsed("count", String.valueOf(blocks.size())));
        for (Map.Entry<BlockKey, Integer> entry : blocks.entrySet()) {
            lang.send(sender, "pets.machine-block-list-entry",
                    Placeholder.parsed("hex", String.format(Locale.ROOT, "#%06X", entry.getValue() & 0xFFFFFF)),
                    Placeholder.parsed("where", entry.getKey().toString()));
        }
    }

    private void remove(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return;
        }
        Block target = player.getTargetBlockExact(6);
        if (target == null || target.getType() == Material.AIR) {
            lang.send(sender, "pets.block-look");
            return;
        }
        if (plugin.getPets().removeMachineBlock(target)) {
            lang.send(sender, "pets.machine-block-removed");
            SoundUtil.play(player, plugin, lang, "pet-equip");
        } else {
            lang.send(sender, "pets.machine-block-none");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("farmingsimulator.admin")) {
            return List.of();
        }
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(List.of("glow", "list", "remove"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("glow")) {
            options.addAll(List.of(COLOURS));
            options.add("off");
        }
        return FarmCommand.filter(options, args[args.length - 1].toLowerCase(Locale.ROOT));
    }
}
