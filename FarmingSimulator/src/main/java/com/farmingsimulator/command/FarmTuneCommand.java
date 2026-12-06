package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.util.HoeBindings;
import com.farmingsimulator.util.ItemFactory;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * {@code /farmtune <crop> <level> [<crop> <level> …]}
 *
 * <p>Brands the hoe in the main hand with <b>any number</b> of crop bindings in a
 * single sweep — {@code /farmtune wheat 1 carrots 2 beetroots 4} forges one tool
 * that harvests all three. Existing bindings are merged (re-tuning a crop simply
 * overwrites its level); {@code /farmtune clear} wipes the tool clean.</p>
 */
public class FarmTuneCommand implements TabExecutor {

    private final FarmingSimulator plugin;

    public FarmTuneCommand(FarmingSimulator plugin) {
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

        ItemStack tool = player.getInventory().getItemInMainHand();
        if (!ItemFactory.isHoe(tool)) {
            lang.send(player, "tune.must-hold-hoe");
            SoundUtil.play(player, plugin, lang, "error");
            return true;
        }

        // /farmtune clear — strip every binding from the hoe.
        if (args.length == 1 && args[0].equalsIgnoreCase("clear")) {
            ItemMeta meta = tool.getItemMeta();
            HoeBindings.write(plugin, meta, new LinkedHashMap<>());
            meta.lore(null);
            meta.displayName(null);
            meta.setEnchantmentGlintOverride(null);
            tool.setItemMeta(meta);
            lang.send(player, "tune.cleared");
            SoundUtil.play(player, plugin, lang, "tune-success");
            return true;
        }

        if (args.length < 2 || args.length % 2 != 0) {
            lang.send(player, "messages.usage",
                    Placeholder.parsed("usage", "/farmtune <crop> <level> [<crop> <level> ...]"));
            lang.send(player, "tune.multi-hint");
            return true;
        }

        int maxFortune = Math.max(1, plugin.getConfig().getInt("limits.max-fortune-level", 1000));
        Map<CropType, Integer> incoming = new LinkedHashMap<>();

        for (int i = 0; i < args.length; i += 2) {
            CropType crop = CropType.fromKey(args[i]).orElse(null);
            if (crop == null) {
                lang.send(player, "crops.invalid",
                        Placeholder.parsed("input", args[i]),
                        Placeholder.parsed("available", CropType.available()));
                SoundUtil.play(player, plugin, lang, "error");
                return true;
            }
            int level;
            try {
                level = Integer.parseInt(args[i + 1]);
            } catch (NumberFormatException e) {
                level = -1;
            }
            if (level < 1 || level > maxFortune) {
                lang.send(player, "tune.invalid-fortune",
                        Placeholder.parsed("max", String.valueOf(maxFortune)),
                        Placeholder.parsed("input", args[i + 1]));
                SoundUtil.play(player, plugin, lang, "error");
                return true;
            }
            incoming.put(crop, level);
        }

        // Merge with whatever the hoe already carries.
        Map<CropType, Integer> bindings = new LinkedHashMap<>(HoeBindings.read(plugin, tool));
        bindings.putAll(incoming);

        ItemMeta meta = tool.getItemMeta();
        HoeBindings.write(plugin, meta, bindings);
        meta.displayName(lang.parseItem("items.hoe-name",
                Placeholder.parsed("count", String.valueOf(bindings.size()))));
        meta.lore(ItemFactory.buildHoeLore(plugin, bindings));
        meta.setEnchantmentGlintOverride(true);
        tool.setItemMeta(meta);

        String summary = bindings.entrySet().stream()
                .map(e -> ItemFactory.displayName(plugin, e.getKey()) + " " + e.getValue())
                .collect(Collectors.joining(", "));

        lang.send(player, "tune.success",
                Placeholder.parsed("count", String.valueOf(bindings.size())),
                Placeholder.parsed("summary", summary));
        SoundUtil.play(player, plugin, lang, "tune-success");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        // Odd argument count → expecting a crop name; even → expecting a level.
        if (args.length % 2 == 1) {
            List<String> options = new ArrayList<>(FarmCommand.cropKeys());
            if (args.length == 1) {
                options.add("clear");
            }
            return FarmCommand.filter(options, args[args.length - 1]);
        }
        // The cap can be 1000+, so suggest a handful of round presets instead of
        // flooding the client with every single number.
        int maxFortune = Math.max(1, plugin.getConfig().getInt("limits.max-fortune-level", 1000));
        List<String> levels = new ArrayList<>();
        for (int preset : new int[]{1, 2, 3, 5, 10, 25, 50, 100, 250, 500, 1000}) {
            if (preset <= maxFortune) {
                levels.add(String.valueOf(preset));
            }
        }
        if (!levels.contains(String.valueOf(maxFortune))) {
            levels.add(String.valueOf(maxFortune));
        }
        return FarmCommand.filter(levels, args[args.length - 1].toLowerCase(Locale.ROOT));
    }
}
