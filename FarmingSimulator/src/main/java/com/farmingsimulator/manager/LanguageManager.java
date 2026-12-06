package com.farmingsimulator.manager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

/**
 * Fault-tolerant language service.
 *
 * <h3>Automatic migration</h3>
 * <p>Servers keep their old {@code language.yml} across plugin updates. The old
 * implementation only loaded that file, so every message added by a newer build
 * was missing and {@code send()} silently returned — commands appeared to do
 * nothing, sell lore vanished and leaderboard feedback was blank.</p>
 *
 * <p>On every load this service reads the bundled language as authoritative
 * defaults, merges every missing key into the installed file, makes a backup
 * before migration, and saves the repaired result. Existing custom values win.</p>
 *
 * <h3>Error isolation</h3>
 * <p>A malformed YAML file is backed up and replaced by defaults. A malformed
 * MiniMessage tag affects only that one line: it is rendered as plain text and
 * logged once, never allowed to abort a command, event or item build.</p>
 */
public class LanguageManager {

    private final JavaPlugin plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Set<String> warned = java.util.Collections.synchronizedSet(new HashSet<>());
    private final java.util.Map<String, String> rawCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** Installed custom file plus defaults. */
    private volatile YamlConfiguration lang;
    /** Fresh resource embedded in this exact jar. */
    private volatile YamlConfiguration defaults;

    public LanguageManager(JavaPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    /** Loads, repairs and merges language.yml. Never leaves {@link #lang} null. */
    public synchronized void reload() {
        File file = new File(plugin.getDataFolder(), "language.yml");
        plugin.getDataFolder().mkdirs();

        YamlConfiguration bundled = loadBundledDefaults();
        this.defaults = bundled;

        if (!file.exists()) {
            plugin.saveResource("language.yml", false);
        }

        YamlConfiguration installed = new YamlConfiguration();
        boolean corrupt = false;
        try {
            installed.load(file);
        } catch (IOException | InvalidConfigurationException failed) {
            corrupt = true;
            backup(file, "broken");
            plugin.getLogger().log(Level.SEVERE,
                    "language.yml is invalid. Backed it up and restored bundled defaults.", failed);
            installed = new YamlConfiguration();
        }

        int missing = countMissing(installed, bundled);
        if (!corrupt && missing > 0) {
            backup(file, "pre-merge");
        }

        // Defaults provide an immediate runtime fallback even if saving fails.
        installed.setDefaults(bundled);
        installed.options().copyDefaults(true);
        this.lang = installed;
        warned.clear();
        rawCache.clear();

        if (corrupt || missing > 0) {
            try {
                installed.save(file);
                plugin.getLogger().info("language.yml repaired/updated: merged "
                        + missing + " missing key(s) from v" + plugin.getDescription().getVersion() + ".");
            } catch (IOException failed) {
                plugin.getLogger().log(Level.WARNING,
                        "Could not save the repaired language.yml; runtime defaults remain active.", failed);
            }
        }

        // A valid prefix is essential because almost every message resolves it.
        if (raw("prefix").isBlank()) {
            plugin.getLogger().warning("language.yml has no prefix; using a safe built-in prefix.");
        }
    }

    private YamlConfiguration loadBundledDefaults() {
        try (InputStream stream = plugin.getResource("language.yml")) {
            if (stream == null) {
                plugin.getLogger().severe("The jar does not contain language.yml!");
                return emergencyDefaults();
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                YamlConfiguration loaded = YamlConfiguration.loadConfiguration(reader);
                return loaded.getKeys(true).isEmpty() ? emergencyDefaults() : loaded;
            }
        } catch (IOException failed) {
            plugin.getLogger().log(Level.SEVERE, "Could not read bundled language.yml", failed);
            return emergencyDefaults();
        }
    }

    /** Last-resort English — enough that commands never fail silently. */
    private YamlConfiguration emergencyDefaults() {
        YamlConfiguration emergency = new YamlConfiguration();
        emergency.set("prefix", "<dark_gray>[<green>FarmingSimulator</green>]</dark_gray> ");
        emergency.set("messages.no-permission", "<prefix><red>Missing permission: <permission>.</red>");
        emergency.set("messages.player-only", "<prefix><red>Players only.</red>");
        emergency.set("messages.usage", "<prefix><yellow>Usage: <usage></yellow>");
        emergency.set("messages.unknown-subcommand", "<prefix><red>Unknown sub-command: <arg>.</red>");
        return emergency;
    }

    private int countMissing(YamlConfiguration installed, YamlConfiguration bundled) {
        int count = 0;
        for (String key : bundled.getKeys(true)) {
            // Sections are structural and do not need copying as scalar values.
            if (bundled.isConfigurationSection(key)) {
                continue;
            }
            if (!installed.contains(key, true)) {
                count++;
            }
        }
        return count;
    }

    private void backup(File file, String suffix) {
        if (!file.exists()) {
            return;
        }
        String stamp = String.valueOf(Instant.now().toEpochMilli());
        File target = new File(file.getParentFile(), "language." + suffix + "." + stamp + ".yml");
        try {
            Files.copy(file.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failed) {
            plugin.getLogger().warning("Could not back up language.yml: " + failed.getMessage());
        }
    }

    // ─── Raw values with bundled fallback ───

    /**
     * Cached raw lookup.
     *
     * <p>{@code YamlConfiguration#getString} splits the dotted path into an
     * array on every call, and this method sits under every message, lore line,
     * GUI render and PlaceholderAPI read. Caching turns that into one hash
     * lookup; the cache is discarded entirely on reload so edits always show.</p>
     */
    public String raw(String key) {
        String cached = rawCache.get(key);
        if (cached != null) {
            return cached;
        }
        YamlConfiguration current = lang;
        String value = current == null ? null : current.getString(key);
        if (value == null) {
            YamlConfiguration fallback = defaults;
            value = fallback == null ? null : fallback.getString(key);
        }
        if (value == null) {
            value = "";
        }
        if (rawCache.size() > 4096) {
            rawCache.clear();
        }
        rawCache.put(key, value);
        return value;
    }

    public List<String> rawList(String key) {
        YamlConfiguration current = lang;
        if (current != null && current.isList(key)) {
            return current.getStringList(key);
        }
        YamlConfiguration fallback = defaults;
        return fallback == null ? List.of() : fallback.getStringList(key);
    }

    // ─── Safe MiniMessage rendering ───

    public Component parseString(String rawText, TagResolver... extra) {
        return deserialize("<inline>", rawText, true, extra);
    }

    public Component parse(String key, TagResolver... extra) {
        String raw = raw(key);
        if (raw.isEmpty()) {
            warnOnce("missing:" + key, "Missing language key: " + key);
            return Component.text("[Missing language key: " + key + "]");
        }
        return deserialize(key, raw, true, extra);
    }

    public List<Component> parseList(String key, TagResolver... extra) {
        List<Component> out = new ArrayList<>();
        for (String line : rawList(key)) {
            out.add(deserialize(key, line, true, extra));
        }
        return out;
    }

    public void send(CommandSender sender, String key, TagResolver... extra) {
        String raw = raw(key);
        if (raw.isEmpty()) {
            warnOnce("missing:" + key, "Missing language key used by command/event: " + key);
            sender.sendMessage(Component.text("[FarmingSimulator] Missing language key: " + key));
            return;
        }
        sender.sendMessage(deserialize(key, raw, true, extra));
    }

    public void sendRaw(CommandSender sender, String rawText, TagResolver... extra) {
        sender.sendMessage(deserialize("<raw>", rawText, true, extra));
    }

    public void actionbar(Player player, String key, TagResolver... extra) {
        String raw = raw(key);
        if (raw.isEmpty()) {
            warnOnce("missing:" + key, "Missing actionbar language key: " + key);
            return;
        }
        player.sendActionBar(deserialize(key, raw, true, extra));
    }

    public void title(Player player, String titleKey, String subKey, TagResolver... extra) {
        Title.Times times = Title.Times.times(
                Duration.ofMillis(300), Duration.ofMillis(1800), Duration.ofMillis(500));
        player.showTitle(Title.title(parse(titleKey, extra), parse(subKey, extra), times));
    }

    /**
     * Deserializes one line. Invalid tags degrade to plain text rather than
     * propagating an exception into a command/event handler.
     */
    private Component deserialize(String source, String text, boolean prefix, TagResolver... extra) {
        String input = legacyToMiniMessage(text == null ? "" : text);
        try {
            return miniMessage.deserialize(input, prefix ? withPrefix(extra) : extra);
        } catch (Throwable invalid) {
            warnOnce("format:" + source,
                    "Invalid MiniMessage in '" + source + "': " + invalid.getMessage());
            return Component.text(stripMarkup(text));
        }
    }

    private String stripMarkup(String input) {
        if (input == null) {
            return "";
        }
        return input.replaceAll("<[^>]*>", "")
                .replaceAll("(?i)&[0-9A-FK-OR]", "");
    }

    private void warnOnce(String id, String message) {
        if (warned.add(id)) {
            plugin.getLogger().warning(message);
        }
    }

    // ─── Item rendering (legacy '&' codes + forced non-italic) ───

    public Component parseItem(String key, TagResolver... extra) {
        Component parsed = parse(key, extra);
        return itemize(parsed);
    }

    public List<Component> parseItemList(String key, TagResolver... extra) {
        List<Component> out = new ArrayList<>();
        for (String line : rawList(key)) {
            out.add(itemize(deserialize(key, line, true, extra)));
        }
        return out;
    }

    /** Turns italics off at the root so lore never renders slanted. */
    public static Component itemize(Component component) {
        return component.decoration(TextDecoration.ITALIC, false);
    }

    /** Translates classic {@code &} colour/format codes into MiniMessage tags. */
    public static String legacyToMiniMessage(String input) {
        if (input == null || input.indexOf('&') < 0) {
            return input == null ? "" : input;
        }
        StringBuilder out = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c != '&' || i + 1 >= input.length()) {
                out.append(c);
                continue;
            }
            char code = Character.toLowerCase(input.charAt(i + 1));
            String tag = switch (code) {
                case '0' -> "<black>";
                case '1' -> "<dark_blue>";
                case '2' -> "<dark_green>";
                case '3' -> "<dark_aqua>";
                case '4' -> "<dark_red>";
                case '5' -> "<dark_purple>";
                case '6' -> "<gold>";
                case '7' -> "<gray>";
                case '8' -> "<dark_gray>";
                case '9' -> "<blue>";
                case 'a' -> "<green>";
                case 'b' -> "<aqua>";
                case 'c' -> "<red>";
                case 'd' -> "<light_purple>";
                case 'e' -> "<yellow>";
                case 'f' -> "<white>";
                case 'l' -> "<bold>";
                case 'm' -> "<strikethrough>";
                case 'n' -> "<underlined>";
                case 'o' -> "<italic>";
                case 'k' -> "<obfuscated>";
                case 'r' -> "<reset>";
                default -> null;
            };
            if (tag == null) {
                out.append(c);
            } else {
                out.append(tag);
                i++;
            }
        }
        return out.toString();
    }

    /** Prefix is parsed independently, so a broken prefix cannot break every message. */
    private TagResolver[] withPrefix(TagResolver... extra) {
        Component prefix;
        String rawPrefix = raw("prefix");
        try {
            prefix = miniMessage.deserialize(legacyToMiniMessage(rawPrefix));
        } catch (Throwable invalid) {
            prefix = Component.text("[FarmingSimulator] ");
            warnOnce("format:prefix", "Invalid MiniMessage in prefix: " + invalid.getMessage());
        }
        TagResolver[] all = new TagResolver[extra.length + 1];
        all[0] = Placeholder.component("prefix", prefix);
        System.arraycopy(extra, 0, all, 1, extra.length);
        return all;
    }
}
