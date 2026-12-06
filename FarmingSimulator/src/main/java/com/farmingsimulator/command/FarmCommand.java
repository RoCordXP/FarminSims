package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.SelectionManager.Selection;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.model.FarmBlockData;
import com.farmingsimulator.model.FarmRegion;
import com.farmingsimulator.util.ItemFactory;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code /farm} dispatcher — create, delete, list, info, reload, help.
 *
 * <p>Region creation scans the selection <b>one chunk column per RegionScheduler
 * task</b>, so every block read happens on the thread that owns it — the only
 * fully thread-safe way to touch multi-region volumes on Folia.</p>
 */
public class FarmCommand implements TabExecutor {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final FarmingSimulator plugin;

    public FarmCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "create":
                return handleCreate(sender, args);
            case "delete":
            case "remove":
                return handleDelete(sender, args);
            case "list":
                return handleList(sender);
            case "info":
                return handleInfo(sender, args);
            case "reload":
                return handleReload(sender);
            default:
                lang.send(sender, "messages.unknown-subcommand", Placeholder.parsed("arg", args[0]));
                return true;
        }
    }

    // ─── /farm create <name> <crop> ───

    private boolean handleCreate(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!(sender instanceof Player player)) {
            lang.send(sender, "messages.player-only");
            return true;
        }
        if (!player.hasPermission("farmingsimulator.admin")) {
            lang.send(player, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        if (args.length < 3) {
            lang.send(player, "messages.usage", Placeholder.parsed("usage", "/farm create <name> <crop>"));
            return true;
        }
        String name = args[1];
        if (!name.matches("[A-Za-z0-9_-]{1,24}")) {
            lang.send(player, "region.invalid-name");
            return true;
        }
        if (plugin.getFarmManager().hasRegion(name)) {
            lang.send(player, "region.name-taken", Placeholder.parsed("name", name));
            return true;
        }
        CropType crop = CropType.fromKey(args[2]).orElse(null);
        if (crop == null) {
            lang.send(player, "crops.invalid",
                    Placeholder.parsed("input", args[2]),
                    Placeholder.parsed("available", CropType.available()));
            return true;
        }
        Selection selection = plugin.getSelectionManager().get(player.getUniqueId()).orElse(null);
        if (selection == null || !selection.isComplete()) {
            lang.send(player, "wand.missing-selection");
            return true;
        }
        if (!selection.sameWorld()) {
            lang.send(player, "wand.world-mismatch");
            return true;
        }

        World world = selection.pos1().getWorld();
        int minX = selection.minX(), minY = selection.minY(), minZ = selection.minZ();
        int maxX = selection.maxX(), maxY = selection.maxY(), maxZ = selection.maxZ();
        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);

        // No size limit: the selection is swept one chunk column at a time, each on
        // the region thread that owns it, so even enormous fields stay smooth.
        // Set settings.max-region-blocks above 0 to re-introduce a cap if desired.
        long limit = plugin.getConfig().getLong("settings.max-region-blocks", 0L);
        if (limit > 0 && volume > limit) {
            lang.send(player, "region.too-large",
                    Placeholder.parsed("blocks", String.valueOf(volume)),
                    Placeholder.parsed("limit", String.valueOf(limit)));
            return true;
        }
        lang.send(player, "region.scanning");

        // One region-anchored task per chunk column → 100% ownership-safe on Folia.
        List<int[]> columns = new ArrayList<>();
        for (int cx = minX >> 4; cx <= (maxX >> 4); cx++) {
            for (int cz = minZ >> 4; cz <= (maxZ >> 4); cz++) {
                columns.add(new int[]{cx, cz});
            }
        }
        AtomicInteger remaining = new AtomicInteger(columns.size());
        ConcurrentLinkedQueue<BlockKey> found = new ConcurrentLinkedQueue<>();

        for (int[] column : columns) {
            Location anchor = new Location(world, column[0] << 4, minY, column[1] << 4);
            plugin.getSched().runAt(plugin, anchor, () -> {
                int fromX = Math.max(minX, column[0] << 4);
                int toX = Math.min(maxX, (column[0] << 4) + 15);
                int fromZ = Math.max(minZ, column[1] << 4);
                int toZ = Math.min(maxZ, (column[1] << 4) + 15);
                for (int x = fromX; x <= toX; x++) {
                    for (int z = fromZ; z <= toZ; z++) {
                        for (int y = minY; y <= maxY; y++) {
                            // Scan for whatever bed this crop needs: farmland for tilled
                            // crops, soul sand for nether wart, grass/dirt for flowers.
                            if (crop.soil().matches(world.getBlockAt(x, y, z).getType())) {
                                found.add(new BlockKey(world.getName(), x, y, z));
                            }
                        }
                    }
                }
                if (remaining.decrementAndGet() == 0) {
                    finalizeCreate(player, name, crop, selection, found);
                }
            });
        }
        return true;
    }

    /** Runs on the thread that finished the final chunk slice — only touches concurrent data + schedulers. */
    private void finalizeCreate(Player player, String name, CropType crop, Selection selection, Collection<BlockKey> found) {
        LanguageManager lang = plugin.getLanguageManager();
        if (found.isEmpty()) {
            lang.send(player, "region.no-farmland",
                    Placeholder.parsed("soil", soilLabel(crop)));
            SoundUtil.play(player, plugin, lang, "error");
            return;
        }
        long now = System.currentTimeMillis();
        List<BlockKey> fresh = new ArrayList<>();
        int skipped = 0;
        for (BlockKey key : found) {
            if (plugin.getFarmManager().registerBlockIfAbsent(new FarmBlockData(key, crop, name, now))) {
                fresh.add(key);
            } else {
                skipped++;
            }
        }
        if (fresh.isEmpty()) {
            lang.send(player, "region.no-farmland",
                    Placeholder.parsed("soil", soilLabel(crop)));
            SoundUtil.play(player, plugin, lang, "error");
            return;
        }

        World world = selection.pos1().getWorld();
        plugin.getFarmManager().addRegion(new FarmRegion(name, world.getName(),
                selection.minX(), selection.minY(), selection.minZ(),
                selection.maxX(), selection.maxY(), selection.maxZ(),
                crop, player.getUniqueId(), now));

        // The 2-second growth ignition for every converted soil block.
        for (BlockKey key : fresh) {
            plugin.getGrowthManager().beginGrowth(key);
        }
        plugin.getSelectionManager().clear(player.getUniqueId());
        plugin.getSched().runAsync(plugin, () -> plugin.getStorageManager().save(plugin.getFarmManager()));

        String cropName = ItemFactory.displayName(plugin, crop);
        String count = String.valueOf(fresh.size());
        lang.send(player, "region.created",
                Placeholder.parsed("name", name),
                Placeholder.parsed("count", count),
                Placeholder.parsed("crop", cropName));
        if (skipped > 0) {
            lang.send(player, "region.created-skipped", Placeholder.parsed("skipped", String.valueOf(skipped)));
        }
        lang.title(player, "titles.region-created-title", "titles.region-created-sub",
                Placeholder.parsed("name", name),
                Placeholder.parsed("count", count),
                Placeholder.parsed("crop", cropName));
        SoundUtil.play(player, plugin, lang, "region-created");
    }

    // ─── /farm delete <name> ───

    private boolean handleDelete(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        if (args.length < 2) {
            lang.send(sender, "messages.usage", Placeholder.parsed("usage", "/farm delete <name>"));
            return true;
        }
        String name = args[1];
        if (!plugin.getFarmManager().removeRegion(name)) {
            lang.send(sender, "region.not-found", Placeholder.parsed("name", name));
            return true;
        }
        lang.send(sender, "region.deleted", Placeholder.parsed("name", name));
        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, lang, "region-deleted");
        }
        plugin.getSched().runAsync(plugin, () -> plugin.getStorageManager().save(plugin.getFarmManager()));
        return true;
    }

    // ─── /farm list ───

    private boolean handleList(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        if (plugin.getFarmManager().regions().isEmpty()) {
            lang.send(sender, "region.list-empty");
            return true;
        }
        lang.send(sender, "region.list-header");
        for (FarmRegion region : plugin.getFarmManager().regions()) {
            lang.send(sender, "region.list-entry",
                    Placeholder.parsed("name", region.name()),
                    Placeholder.parsed("crop", ItemFactory.displayName(plugin, region.crop())),
                    Placeholder.parsed("blocks", String.valueOf(plugin.getFarmManager().countForRegion(region.name()))),
                    Placeholder.parsed("world", region.world()));
        }
        return true;
    }

    // ─── /farm info <name> ───

    private boolean handleInfo(CommandSender sender, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        if (args.length < 2) {
            lang.send(sender, "messages.usage", Placeholder.parsed("usage", "/farm info <name>"));
            return true;
        }
        Optional<FarmRegion> optional = plugin.getFarmManager().getRegion(args[1]);
        if (optional.isEmpty()) {
            lang.send(sender, "region.not-found", Placeholder.parsed("name", args[1]));
            return true;
        }
        FarmRegion region = optional.get();
        String ownerName = "Unknown";
        if (region.owner() != null) {
            String name = Bukkit.getOfflinePlayer(region.owner()).getName();
            if (name != null) {
                ownerName = name;
            }
        }
        String created = DATE_FORMAT.format(Instant.ofEpochMilli(region.createdAt()));
        String min = region.minX() + ", " + region.minY() + ", " + region.minZ();
        String max = region.maxX() + ", " + region.maxY() + ", " + region.maxZ();

        lang.send(sender, "region.info-header", Placeholder.parsed("name", region.name()));
        lang.send(sender, "region.info-crop", Placeholder.parsed("crop", ItemFactory.displayName(plugin, region.crop())));
        lang.send(sender, "region.info-blocks",
                Placeholder.parsed("blocks", String.valueOf(plugin.getFarmManager().countForRegion(region.name()))));
        lang.send(sender, "region.info-bounds", Placeholder.parsed("min", min), Placeholder.parsed("max", max));
        lang.send(sender, "region.info-world", Placeholder.parsed("world", region.world()));
        lang.send(sender, "region.info-owner", Placeholder.parsed("owner", ownerName));
        lang.send(sender, "region.info-created", Placeholder.parsed("created", created));
        return true;
    }

    // ─── /farm reload ───

    private boolean handleReload(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        if (!sender.hasPermission("farmingsimulator.admin")) {
            lang.send(sender, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.admin"));
            return true;
        }
        plugin.reloadAll();
        lang.send(sender, "messages.reload-done");
        if (sender instanceof Player player) {
            SoundUtil.play(player, plugin, lang, "reload");
        }
        return true;
    }

    // ─── Help ───

    private void sendHelp(CommandSender sender) {
        LanguageManager lang = plugin.getLanguageManager();
        lang.send(sender, "help.header");
        for (String line : lang.rawList("help.lines")) {
            lang.sendRaw(sender, line);
        }
        lang.send(sender, "help.footer");
    }

    // ─── Tab completion ───

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return filter(List.of("create", "delete", "list", "info", "reload", "help"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("create") && args.length == 3) {
            return filter(cropKeys(), args[2]);
        }
        if ((sub.equals("delete") || sub.equals("remove") || sub.equals("info")) && args.length == 2) {
            List<String> names = plugin.getFarmManager().regions().stream().map(FarmRegion::name).toList();
            return filter(names, args[1]);
        }
        return List.of();
    }

    /** Friendly soil name for the "nothing found" hint, pulled from language.yml. */
    private String soilLabel(CropType crop) {
        String label = plugin.getLanguageManager().raw("crops.soils." + crop.soil().key());
        return label.isEmpty() ? crop.soil().key() : label;
    }

    static List<String> cropKeys() {
        return new ArrayList<>(CropType.supportedValues().stream().map(CropType::key).toList());
    }

    static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
