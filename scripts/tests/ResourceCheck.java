import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Checks the shipped resources against the code — the failures a unit test cannot
 * see, because they only show up in-game: a YAML file that does not parse, a
 * language key the code asks for that is not there (the player sees
 * "[Missing language key]"), or a command bound in code but not declared in
 * plugin.yml (which stops the plugin from enabling at all).
 *
 * Parsed with SnakeYAML, the same parser the server uses.
 *
 *   java -cp ... ResourceCheck /path/to/project
 */
public class ResourceCheck {

    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("  PASS  " + name);
        } else {
            failed++;
            System.out.println("  FAIL  " + name);
        }
    }

    static Object get(Object root, String dotted) {
        Object node = root;
        for (String part : dotted.split("\\.")) {
            if (!(node instanceof Map<?, ?> map) || !map.containsKey(part)) {
                return null;
            }
            node = map.get(part);
        }
        return node;
    }

    /** Every string under a YAML node, lists flattened. */
    static void collect(Object node, List<String> out) {
        if (node instanceof String text) {
            out.add(text);
        } else if (node instanceof Map<?, ?> map) {
            map.values().forEach(value -> collect(value, out));
        } else if (node instanceof List<?> list) {
            list.forEach(value -> collect(value, out));
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> load(Path file) throws IOException {
        return (Map<String, Object>) new Yaml().load(Files.readString(file));
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path resources = root.resolve("FarmingSim/src/resources");

        System.out.println("== resources: YAML + language keys + commands ==");
        Map<String, Object> lang = load(resources.resolve("language.yml"));
        Map<String, Object> cfg = load(resources.resolve("config.yml"));
        Map<String, Object> plugin = load(resources.resolve("plugin.yml"));
        Map<String, Object> board = load(resources.resolve("leaderboard.yml"));
        check("language.yml, config.yml, plugin.yml and leaderboard.yml all parse", lang != null && cfg != null
                && plugin != null && board != null);

        String source;
        try (Stream<Path> files = Files.walk(root.resolve("FarmingSim/src/main/java"))) {
            source = files.filter(p -> p.toString().endsWith(".java")).map(p -> {
                try {
                    return Files.readString(p);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }).collect(Collectors.joining("\n"));
        }

        // Every literal language key in the code must exist.
        // `rebirth.required-level` and `weather.enabled` share a prefix with language keys but are
        // read from config.yml — a literal passed straight to getConfig().getXxx(...) is a config key.
        Pattern configRead = Pattern.compile("(?:cfg|contains|set|replaceStock|get(?:Int|Double|Boolean|Long|String|List|ConfigurationSection))\\(\\s*(?:cfg\\s*,\\s*)?$");
        Matcher m = Pattern.compile("\"((?:progression|rebirth|cards|harvest|skills|weather|pets|farmbar)\\.[a-z0-9._-]+)\"").matcher(source);
        Set<String> used = new TreeSet<>();
        Set<String> configKeys = new TreeSet<>();
        while (m.find()) {
            String key = m.group(1);
            if (key.endsWith("-") || key.endsWith(".") || key.endsWith(".yml")
                    || key.endsWith(".json") || key.endsWith(".json.tmp")) {
                continue; // a prefix the code appends to, or a file name
            }
            String before = source.substring(Math.max(0, m.start() - 40), m.start());
            if (configRead.matcher(before).find()) {
                configKeys.add(key);
            } else {
                used.add(key);
            }
        }
        // …and each of those config keys must really be in config.yml (or have a default in code).
        List<String> unknownConfig = new ArrayList<>();
        for (String key : configKeys) {
            if (get(cfg, key) == null && !key.startsWith("weather.") && !key.startsWith("harvest.")) {
                unknownConfig.add(key);
            }
        }
        check("config keys read by the code are present in config.yml (" + configKeys.size() + " read)"
                + (unknownConfig.isEmpty() ? "" : " — ABSENT " + unknownConfig), unknownConfig.isEmpty());
        List<String> missing = new ArrayList<>();
        for (String key : used) {
            if (get(lang, key) == null) {
                missing.add(key);
            }
        }
        check("every language key the code uses exists (" + used.size() + " checked)"
                + (missing.isEmpty() ? "" : " — MISSING " + missing), missing.isEmpty());

        // Keys the code builds from enums at runtime.
        List<String> dynamic = new ArrayList<>();
        for (String kind : List.of("permanent", "temporary")) {
            dynamic.add("cards.name-" + kind);
            dynamic.add("cards.lore-" + kind);
            dynamic.add("progression.kind-" + kind);
        }
        for (String state : List.of("ready", "locked")) {
            dynamic.add("rebirth.button-name-" + state);
            dynamic.add("rebirth.button-lore-" + state);
            dynamic.add("rebirth.button-material-" + state);
        }
        for (String front : List.of("candy", "radioactive", "snow", "lava", "natural")) {
            dynamic.add("weather.names." + front);
            dynamic.add("rare.names." + front);
            dynamic.add("rare.display-name-" + front);
            dynamic.add("sounds.weather-" + front);
        }
        for (String front : List.of("snow", "lava", "natural")) {
            dynamic.add("weather.bossbar-" + front);
        }
        for (String skill : List.of("green_thumb", "bountiful_harvest", "fortune_seeker", "midas_touch",
                "eternal_bloom", "quick_learner", "iron_stomach", "market_savvy", "storm_chaser",
                "compound_interest")) {
            for (String part : List.of("names", "perks", "penalties", "descriptions")) {
                dynamic.add("skills." + part + "." + skill);
            }
        }
        for (String sound : List.of("level-up", "rebirth", "card-use")) {
            dynamic.add("sounds." + sound);
        }
        for (String pet : List.of("chick", "piglet", "fox", "unicorn", "bee", "mooshroom", "panda", "dragon")) {
            dynamic.add("pets.names." + pet);
        }
        for (String tier : List.of("normal", "golden", "rainbow")) {
            dynamic.add("pets.display-" + tier);
            dynamic.add("pets.tiers." + tier);
        }
        for (String rarity : List.of("normal", "rare", "legendary")) {
            dynamic.add("pets.rarities." + rarity);
            dynamic.add("pets.roll-title-" + rarity);
            dynamic.add("sounds.pet-roll-" + rarity);
        }
        for (String map : List.of("map1", "map2")) {
            dynamic.add("pets.maps." + map);
        }
        for (String state : List.of("ready", "rebirth", "poor", "full")) {
            dynamic.add("pets.crate-state-" + state);
        }
        for (String effect : List.of("speed", "night_vision", "jump_boost", "absorption", "regeneration",
                "health_boost", "water_breathing", "resistance", "strength", "fire_resistance")) {
            dynamic.add("pets.effects." + effect);
        }
        dynamic.add("pets.crate-holo");
        dynamic.add("pets.crate-holo-rebirth");
        dynamic.add("farmbar.title");
        dynamic.add("farmbar.title-max");
        dynamic.add("pets.lore-header");
        dynamic.add("pets.nav-page");
        dynamic.add("pets.machine-holo");
        for (String key : List.of("machine-block-stamped", "machine-block-cleared", "machine-block-not-block",
                "machine-block-invalid-color", "machine-block-list-header", "machine-block-list-entry",
                "machine-block-none", "machine-block-removed")) {
            dynamic.add("pets." + key);
        }
        for (String sound : List.of("pet-roll-tick", "pet-equip", "pet-sell", "pet-fuse-success", "pet-fuse-fail")) {
            dynamic.add("sounds." + sound);
        }
        List<String> dynamicMissing = dynamic.stream().filter(k -> get(lang, k) == null).toList();
        check("every enum-built language key exists (" + dynamic.size() + " checked)"
                + (dynamicMissing.isEmpty() ? "" : " — MISSING " + dynamicMissing), dynamicMissing.isEmpty());

        // Per-level placeholders: the skill GUI substitutes <value> into these.
        boolean values = true;
        for (String skill : List.of("quick_learner", "iron_stomach", "market_savvy", "storm_chaser", "compound_interest")) {
            values &= String.valueOf(get(lang, "skills.perks." + skill)).contains("<value>")
                    && String.valueOf(get(lang, "skills.penalties." + skill)).contains("<value>");
        }
        check("every new skill's perk and penalty carries the <value> placeholder", values);

        // Commands: bound in code => declared in plugin.yml.
        Matcher b = Pattern.compile("bind\\(\"([a-z]+)\"").matcher(source);
        Set<String> bound = new TreeSet<>();
        while (b.find()) {
            bound.add(b.group(1));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> commands = (Map<String, Object>) plugin.get("commands");
        List<String> undeclared = bound.stream().filter(c -> !commands.containsKey(c)).toList();
        check("every bound command is declared in plugin.yml (" + bound.size() + " checked)"
                + (undeclared.isEmpty() ? "" : " — UNDECLARED " + undeclared + " would stop the plugin enabling"),
                undeclared.isEmpty());
        for (String c : List.of("rebirth", "setrebirth", "multiplier", "multiplierunlimit", "multicard", "multiunlimitcard")) {
            check("/" + c + " is bound and declared", bound.contains(c) && commands.containsKey(c));
        }
        check("/rebirth is open to players, the five admin commands are not",
                "farmingsimulator.rebirth".equals(get(commands, "rebirth.permission"))
                        && Set.of("setrebirth", "multiplier", "multiplierunlimit", "multicard", "multiunlimitcard")
                        .stream().allMatch(c -> "farmingsimulator.admin".equals(get(commands, c + ".permission"))));
        check("farmingsimulator.rebirth is declared and defaults to everyone",
                Boolean.TRUE.equals(get(plugin, "permissions.farmingsimulator\\.rebirth".replace("\\.", "."))) == false
                        && ((Map<?, ?>) ((Map<?, ?>) plugin.get("permissions")).get("farmingsimulator.rebirth"))
                        .get("default").equals(Boolean.TRUE));

        // Config the new systems read.
        check("levels: 0.1 per level, XP curve, per-harvest XP",
                Double.valueOf(0.1).equals(get(cfg, "levels.multiplier-per-level"))
                        && get(cfg, "levels.xp-base") != null && get(cfg, "levels.xp-per-harvest") != null);
        check("rebirth: level 100, +2.0 per rebirth",
                Integer.valueOf(100).equals(get(cfg, "rebirth.required-level"))
                        && Double.valueOf(2.0).equals(get(cfg, "rebirth.multiplier-per-rebirth")));
        check("all five weather fronts are configured with a mutation chance",
                List.of("candy", "radioactive", "snow", "lava", "natural").stream()
                        .allMatch(k -> get(cfg, "weather." + k + ".mutation-chance") != null));
        check("the three new fronts name their sky particle",
                "SNOWFLAKE".equals(get(cfg, "weather.snow.particle"))
                        && "FALLING_LAVA".equals(get(cfg, "weather.lava.particle"))
                        && "PALE_OAK_LEAVES".equals(get(cfg, "weather.natural.particle")));

        // The sky effect is configured by NAME, so a wrong name is silent in-game (the front just has no
        // effect). Resolve each default against the real Paper API.
        for (String name : List.of("SNOWFLAKE", "FALLING_LAVA", "PALE_OAK_LEAVES")) {
            boolean ok;
            try {
                org.bukkit.Particle particle = org.bukkit.Particle.valueOf(name);
                ok = particle.getDataType() == Void.class; // needs no extra data, so spawnParticle(…, 0) works
            } catch (Throwable unknown) {
                ok = false;
            }
            check("particle " + name + " exists in the Paper API and needs no extra data", ok);
        }

        // Render every message the new features added; a tag that is not resolved would reach the player
        // as literal text like "<amount>".
        java.util.Set<String> standard = Set.of("bold", "italic", "underlined", "strikethrough", "obfuscated",
                "reset", "gradient", "rainbow", "color", "black", "dark_blue", "dark_green", "dark_aqua",
                "dark_red", "dark_purple", "gold", "gray", "grey", "dark_gray", "dark_grey", "blue", "green",
                "aqua", "red", "light_purple", "yellow", "white", "newline");
        Pattern tag = Pattern.compile("<([a-z_]+)(?::[^>]*)?>");
        net.kyori.adventure.text.minimessage.MiniMessage mini = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage();
        List<String> raw = new ArrayList<>();
        int rendered = 0;
        for (String section : List.of("progression", "rebirth", "cards", "weather", "pets", "farmbar")) {
            List<String> texts = new ArrayList<>();
            collect(lang.get(section), texts);
            for (String text : texts) {
                List<net.kyori.adventure.text.minimessage.tag.resolver.TagResolver> tags = new ArrayList<>();
                Matcher tm = tag.matcher(text);
                while (tm.find()) {
                    if (!standard.contains(tm.group(1))) {
                        tags.add(net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.parsed(tm.group(1), "7"));
                    }
                }
                String plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(mini.deserialize(text, tags.toArray(new net.kyori.adventure.text.minimessage.tag.resolver.TagResolver[0])));
                rendered++;
                if (plain.contains("<") || plain.contains(">")) {
                    raw.add(text);
                }
            }
        }
        check("every message of progression / rebirth / cards / weather renders with no raw tag ("
                + rendered + " rendered)" + (raw.isEmpty() ? "" : " — RAW " + raw.get(0)), raw.isEmpty());

        for (String c : List.of("petinv", "petmachine", "petblock", "petgive")) {
            check("/" + c + " is bound and declared", bound.contains(c) && commands.containsKey(c));
        }
        check("pet crates: map 1 costs 500 and is open, map 2 costs 1000 and needs 1 rebirth",
                Integer.valueOf(500).equals(get(cfg, "pets.maps.map1.cost"))
                        && Integer.valueOf(0).equals(get(cfg, "pets.maps.map1.required-rebirths"))
                        && Integer.valueOf(1000).equals(get(cfg, "pets.maps.map2.cost"))
                        && Integer.valueOf(1).equals(get(cfg, "pets.maps.map2.required-rebirths")));
        check("/petinv and /petmachine are open to players, /petblock and /petgive are admin-only",
                "farmingsimulator.pets".equals(get(commands, "petinv.permission"))
                        && "farmingsimulator.pets".equals(get(commands, "petmachine.permission"))
                        && "farmingsimulator.admin".equals(get(commands, "petblock.permission"))
                        && "farmingsimulator.admin".equals(get(commands, "petgive.permission")));

        check("first rebirth needs level 100, 50,000 money and 5,000 Farm Coins, with linear growth",
                Integer.valueOf(100).equals(get(cfg, "rebirth.required-level"))
                        && Integer.valueOf(50000).equals(get(cfg, "rebirth.required-money"))
                        && Integer.valueOf(5000).equals(get(cfg, "rebirth.required-coins"))
                        && Double.valueOf(1.0).equals(get(cfg, "rebirth.requirement-growth")));
        check("hunger protection is on, with a grace period and no loss kept",
                Boolean.TRUE.equals(get(cfg, "hunger-protection.enabled"))
                        && get(cfg, "hunger-protection.grace-seconds") != null
                        && Integer.valueOf(0).equals(get(cfg, "hunger-protection.keep-percent")));
        check("the farm bar is on and says how long it stays",
                Boolean.TRUE.equals(get(cfg, "farm-bar.enabled")) && get(cfg, "farm-bar.visible-seconds") != null);
        check("harvests count as blocks mined",
                Boolean.TRUE.equals(get(cfg, "leaderboard.count-harvest-as-mined")));
        check("/machineblock is admin-only and bound", bound.contains("machineblock")
                && commands.containsKey("machineblock")
                && "farmingsimulator.admin".equals(get(commands, "machineblock.permission")));
        check("the natural front rains falling oak leaves, not cherry",
                "PALE_OAK_LEAVES".equals(get(cfg, "weather.natural.particle")));
        check("the roll strip is centred: level with the eyes, banner above, label below",
                get(cfg, "pets.roll.head-height") instanceof Number head && Math.abs(head.doubleValue()) < 1e-9
                        && get(cfg, "pets.roll.banner-height") instanceof Number banner && banner.doubleValue() > 0
                        && get(cfg, "pets.roll.label-height") instanceof Number label && label.doubleValue() < 0
                        && get(cfg, "pets.roll.vertical-offset") instanceof Number);
        check("pet crate blocks glow and carry a hologram",
                Boolean.TRUE.equals(get(cfg, "pets.crate.glow")) && Boolean.TRUE.equals(get(cfg, "pets.crate.hologram")));
        check("leaderboard buttons: a reach beyond vanilla's 3 blocks, and boxes that do not overlap the 0.68 spacing",
                get(board, "button.reach") instanceof Number reach && reach.doubleValue() > 3.0
                        && get(board, "button.interaction-height") instanceof Number height && height.doubleValue() < 0.68);

        check("pets follow BEHIND you and BELOW your eyes: back > 0, up < 0, the rear pet lower still",
                get(cfg, "pets.follow.back") instanceof Number back && back.doubleValue() > 0
                        && get(cfg, "pets.follow.up") instanceof Number up && up.doubleValue() < 0
                        && get(cfg, "pets.follow.rear-up") instanceof Number rearUp && rearUp.doubleValue() < up.doubleValue()
                        && get(cfg, "pets.follow.rear-back") instanceof Number rearBack && rearBack.doubleValue() > back.doubleValue());
        check("smooth following: keyframes every 1-3 ticks, each glide at least as long as the update",
                get(cfg, "pets.follow.update-ticks") instanceof Number update && update.intValue() >= 1 && update.intValue() <= 3
                        && get(cfg, "pets.follow.interpolation-ticks") instanceof Number glide && glide.intValue() >= update.intValue());
        check("the old above-the-head slot is gone from the config", get(cfg, "pets.follow.top") == null);
        check("the crate glow is drawn at full brightness and its hologram is a vertical billboard",
                Integer.valueOf(15).equals(get(cfg, "pets.crate.brightness"))
                        && "vertical".equals(get(cfg, "pets.crate.hologram-billboard")));

        Object holo = get(lang, "pets.machine-holo");
        check("pets.machine-holo is a NON-EMPTY list — an empty one would spawn an invisible hologram",
                holo instanceof java.util.List<?> list && !list.isEmpty());
        check("the interaction denial and the machine colour messages are all present",
                get(lang, "protection.interact-denied") != null
                        && get(lang, "pets.machine-block-stamped") != null
                        && get(lang, "pets.machine-block-invalid-color") != null);
        check("the reel heads are turned 180° so their face looks at the player",
                get(cfg, "pets.roll.face-yaw") instanceof Number turn && Math.abs(turn.doubleValue() - 180.0) < 1e-9);

        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
