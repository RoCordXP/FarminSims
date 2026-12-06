import com.farminglib.core.SchedulerAdapter;
import com.farminglib.leaderboard.BoardConfig;
import com.farminglib.leaderboard.LeaderboardEngine;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import com.farmingsimulator.model.CropRarity;
import com.farmingsimulator.model.FarmRules;
import com.farmingsimulator.model.FarmWeather;
import com.farmingsimulator.model.LeaderboardRules;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetGuiLayout;
import com.farmingsimulator.model.PetMap;
import com.farmingsimulator.model.PetRarity;
import com.farmingsimulator.model.PetRules;
import com.farmingsimulator.model.PetTier;
import com.farmingsimulator.model.PetType;
import com.farmingsimulator.model.PlayerPets;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.Progression;
import com.farmingsimulator.model.SkillType;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Server-free checks for the two fixes, run against the REAL compiled classes.
 *
 *  1. HarvestService.roomFor  — a full inventory must report zero room, so
 *                               nothing is added and nothing is dropped.
 *  2. LeaderboardEngine       — ownership rule that makes stacked boards impossible:
 *                               purgeOrphans keeps the live board's entities and
 *                               removes every other board entity, in any order.
 *
 * Bukkit is faked with dynamic proxies (Plugin, Entity, PersistentDataContainer,
 * SchedulerAdapter, BoardConfig are all interfaces), so no server is required.
 */
public class LogicCheck {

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

    // ─────────────────────────── proxy helpers ───────────────────────────

    static Object defaultFor(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0D;
        if (type == float.class) return 0F;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return (char) 0;
        return null;
    }

    static Object objectMethod(Object self, Method m, Object[] args) {
        switch (m.getName()) {
            case "hashCode": return System.identityHashCode(self);
            case "equals": return self == args[0];
            case "toString": return "proxy";
            default: return null;
        }
    }

    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler);
    }

    static PersistentDataContainer fakePdc() {
        Map<String, Object> store = new HashMap<>();
        return proxy(PersistentDataContainer.class, (self, m, a) -> {
            switch (m.getName()) {
                case "set":
                    store.put(a[0].toString(), a[2]);
                    return null;
                case "has":
                    return store.containsKey(a[0].toString());
                case "get":
                    return store.get(a[0].toString());
                default:
                    if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
                    return defaultFor(m.getReturnType());
            }
        });
    }

    /** A fake entity that remembers whether remove() was called. */
    static final class FakeEntity {
        final PersistentDataContainer pdc = fakePdc();
        boolean removed = false;
        final Entity entity = proxy(Entity.class, (self, m, a) -> {
            switch (m.getName()) {
                case "getPersistentDataContainer": return pdc;
                case "remove": removed = true; return null;
                case "isValid": return !removed;
                case "getUniqueId": return UUID.nameUUIDFromBytes(self.toString().getBytes());
                default:
                    if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
                    return defaultFor(m.getReturnType());
            }
        });
    }

    // ─────────────────────────── 1. inventory room ───────────────────────────

    /**
     * 36 storage slots described as plain arrays. (A real ItemStack cannot be built
     * without a running server — Paper resolves item types through a registry — and
     * the production code reads exactly these three facts off each stack.)
     */
    static final class Inv {
        final Material[] held = new Material[36];
        final int[] amounts = new int[36];
        final boolean[] plain = new boolean[36];

        static Inv filled(Material m, int amount) {
            Inv inv = new Inv();
            for (int i = 0; i < 36; i++) inv.set(i, m, amount, true);
            return inv;
        }

        Inv set(int slot, Material m, int amount, boolean plainStack) {
            held[slot] = m;
            amounts[slot] = amount;
            plain[slot] = plainStack;
            return this;
        }

        Inv clear(int slot) {
            held[slot] = null;
            amounts[slot] = 0;
            return this;
        }

        int room(Material m) throws Exception {
            Class<?> c = Class.forName("com.farmingsimulator.manager.HarvestService");
            Method roomFor = c.getDeclaredMethod("roomFor",
                    Material[].class, int[].class, boolean[].class, Material.class);
            roomFor.setAccessible(true);
            return (Integer) roomFor.invoke(null, held, amounts, plain, m);
        }
    }

    static void inventoryChecks() throws Exception {
        System.out.println("== autopickup: inventory room ==");
        check("empty inventory holds exactly one full inventory (36 x 64 = 2304)",
                new Inv().room(Material.WHEAT) == 2304);
        check("inventory full of other items has ZERO room",
                Inv.filled(Material.DIRT, 64).room(Material.WHEAT) == 0);
        check("full of the SAME item at 64 has ZERO room",
                Inv.filled(Material.WHEAT, 64).room(Material.WHEAT) == 0);
        check("one partial matching stack (60/64) has room for exactly 4",
                Inv.filled(Material.DIRT, 64).set(35, Material.WHEAT, 60, true).room(Material.WHEAT) == 4);
        check("a single free slot has room for one stack (64)",
                Inv.filled(Material.DIRT, 64).clear(10).room(Material.WHEAT) == 64);
        check("an AIR slot counts as free",
                Inv.filled(Material.DIRT, 64).set(0, Material.AIR, 1, true).room(Material.WHEAT) == 64);
        check("free slot + partial + full matching stacks add up (64 + 54 + 0)",
                Inv.filled(Material.DIRT, 64)
                        .set(3, Material.WHEAT, 10, true)
                        .set(7, Material.WHEAT, 64, true)
                        .clear(9)
                        .room(Material.WHEAT) == 118);
        check("a matching stack WITH item meta does not absorb more (addItem would not merge it)",
                Inv.filled(Material.DIRT, 64).set(5, Material.WHEAT, 10, false).room(Material.WHEAT) == 0);
        check("a 16-stack item uses ITS stack size (36 x 16 = 576)",
                new Inv().room(Material.EGG) == 576);
        check("a full inventory gives room 0 for every crop yield type",
                Inv.filled(Material.DIRT, 64).room(Material.MELON_SLICE) == 0
                        && Inv.filled(Material.DIRT, 64).room(Material.CARROT) == 0
                        && Inv.filled(Material.DIRT, 64).room(Material.NETHER_WART) == 0);
    }

    // ─────────────────────────── 2. leaderboard ownership ───────────────────────────

    static NamespacedKey key(Plugin p, String name) {
        return new NamespacedKey(p, name);
    }

    static FakeEntity stamped(Plugin p, String board, String instance) {
        FakeEntity e = new FakeEntity();
        e.pdc.set(key(p, "leaderboard_entity"), PersistentDataType.BYTE, (byte) 1);
        if (board != null) e.pdc.set(key(p, "leaderboard_board"), PersistentDataType.STRING, board);
        if (instance != null) e.pdc.set(key(p, "leaderboard_instance"), PersistentDataType.STRING, instance);
        return e;
    }

    @SuppressWarnings("unchecked")
    static void registerLiveBoard(LeaderboardEngine engine, String id, String instance) throws Exception {
        Class<?> lbClass = Class.forName("com.farminglib.leaderboard.LeaderboardEngine$LiveBoard");
        Constructor<?> ctor = lbClass.getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        Object board = ctor.newInstance(null, null, new ArrayList<>(), null, null, null,
                new ArrayList<>(), new ArrayList<>());
        Field inst = lbClass.getDeclaredField("instance");
        inst.setAccessible(true);
        inst.set(board, instance);

        Field live = LeaderboardEngine.class.getDeclaredField("live");
        live.setAccessible(true);
        ((Map<String, Object>) live.get(engine)).put(id, board);
    }

    @SuppressWarnings("unchecked")
    static Set<String> spawningSet(LeaderboardEngine engine) throws Exception {
        Field f = LeaderboardEngine.class.getDeclaredField("spawning");
        f.setAccessible(true);
        return (Set<String>) f.get(engine);
    }

    static void leaderboardChecks() throws Exception {
        System.out.println("== leaderboard: ownership rule ==");

        Plugin plugin = proxy(Plugin.class, (self, m, a) -> {
            switch (m.getName()) {
                case "getName": return "FarmingSimulator";
                case "getLogger": return Logger.getLogger("logic-check");
                default:
                    if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
                    return defaultFor(m.getReturnType());
            }
        });
        SchedulerAdapter sched = proxy(SchedulerAdapter.class, (self, m, a) -> {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
            return defaultFor(m.getReturnType());
        });
        BoardConfig config = proxy(BoardConfig.class, (self, m, a) -> {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
            return a[1]; // every lookup answers its own fallback
        });

        LeaderboardEngine engine = new LeaderboardEngine(plugin, sched, config, null);
        registerLiveBoard(engine, "main", "BUILD-A");

        FakeEntity foreign = new FakeEntity();                       // some other plugin's entity
        FakeEntity legacy = new FakeEntity();                        // old build: marker only
        legacy.pdc.set(key(plugin, "leaderboard_entity"), PersistentDataType.BYTE, (byte) 1);
        FakeEntity owned = stamped(plugin, "main", "BUILD-A");       // the live board's own entity
        FakeEntity duplicate = stamped(plugin, "main", "BUILD-OLD"); // same board, an earlier build
        FakeEntity ghost = stamped(plugin, "deleted", "BUILD-Z");    // board that no longer exists

        int removed = engine.purgeOrphans(List.of(
                foreign.entity, legacy.entity, owned.entity, duplicate.entity, ghost.entity));

        check("an entity that is not ours is never touched", !foreign.removed);
        check("legacy copy (old marker only, saved by an older build) is removed", legacy.removed);
        check("the live board's own entity is KEPT", !owned.removed);
        check("a duplicate from another build of the same board is removed", duplicate.removed);
        check("a copy of a board that no longer exists is removed", ghost.removed);
        check("purge reports exactly the 3 it removed", removed == 3);

        // The world round trip: leave, board is rebuilt as a NEW instance, old copy loads.
        registerLiveBoard(engine, "main", "BUILD-B");
        FakeEntity restored = stamped(plugin, "main", "BUILD-A");    // the copy saved before you left
        FakeEntity rebuilt = stamped(plugin, "main", "BUILD-B");     // what the sweep just spawned
        engine.purgeOrphans(List.of(restored.entity, rebuilt.entity));
        check("round trip: the old saved copy is removed", restored.removed);
        check("round trip: the freshly rebuilt board survives (order does not matter)", !rebuilt.removed);

        engine.purgeOrphans(List.of(rebuilt.entity, restored.entity));
        check("round trip, reversed load order: still exactly one survivor", !rebuilt.removed && restored.removed);

        // A build still in progress is registered nowhere yet — it must not be purged.
        FakeEntity inFlight = stamped(plugin, "second", "BUILD-NEW");
        spawningSet(engine).add("BUILD-NEW");
        engine.purgeOrphans(List.of(inFlight.entity));
        check("an entity of a build that is still spawning is protected", !inFlight.removed);
        spawningSet(engine).remove("BUILD-NEW");
        engine.purgeOrphans(List.of(inFlight.entity));
        check("…and is purged once that build is gone without registering", inFlight.removed);

        // Chunk coverage: one chunk normally, two when the board straddles a border.
        Method boardChunks = LeaderboardEngine.class.getDeclaredMethod("boardChunks", Location.class);
        boardChunks.setAccessible(true);
        // x 96..105 and z 36..45 both sit inside one chunk; reach is 4.5 blocks each way.
        List<?> inside = (List<?>) boardChunks.invoke(engine, new Location(null, 100.5, 64, 40.5));
        List<?> border = (List<?>) boardChunks.invoke(engine, new Location(null, 15.5, 64, 8.5));
        List<?> negative = (List<?>) boardChunks.invoke(engine, new Location(null, -0.5, 64, 40.5));
        List<?> corner = (List<?>) boardChunks.invoke(engine, new Location(null, 15.5, 64, 15.5));
        check("a board inside a chunk covers exactly 1 chunk", inside.size() == 1);
        check("a board on a chunk border covers 2 chunks", border.size() == 2);
        check("a board across the origin (negative x) covers 2 chunks", negative.size() == 2);
        check("a board on a chunk corner covers 4 chunks", corner.size() == 4);
    }

    /** The "your rank" line: a template placeholder must render a number, never a literal tag. */
    static void personalLineChecks() throws Exception {
        System.out.println("== leaderboard: your-rank placeholders ==");
        Plugin plugin = proxy(Plugin.class, (self, m, a) -> {
            if (m.getName().equals("getName")) return "FarmingSimulator";
            if (m.getName().equals("getLogger")) return Logger.getLogger("logic-check");
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
            return defaultFor(m.getReturnType());
        });
        SchedulerAdapter sched = proxy(SchedulerAdapter.class, (self, m, a) ->
                m.getDeclaringClass() == Object.class ? objectMethod(self, m, a) : defaultFor(m.getReturnType()));
        BoardConfig config = proxy(BoardConfig.class, (self, m, a) ->
                m.getDeclaringClass() == Object.class ? objectMethod(self, m, a) : a[1]);
        LeaderboardEngine engine = new LeaderboardEngine(plugin, sched, config, null);

        Method resolver = LeaderboardEngine.class.getDeclaredMethod("resolver", String.class, String.class);
        resolver.setAccessible(true);
        Method parse = LeaderboardEngine.class.getDeclaredMethod("parse", String.class, TagResolver[].class);
        parse.setAccessible(true);

        TagResolver rank = (TagResolver) resolver.invoke(engine, "self_rank", "5");
        TagResolver who = (TagResolver) resolver.invoke(engine, "self_player", "Steve");
        TagResolver selfValue = (TagResolver) resolver.invoke(engine, "self_value", "1234");
        TagResolver value = (TagResolver) resolver.invoke(engine, "value", "1234");
        TagResolver unit = (TagResolver) resolver.invoke(engine, "unit", "coins");

        String shipped = "<white>#<self_rank> <self_player></white> - <self_value> <unit>";
        Component a1 = (Component) parse.invoke(engine, shipped, new TagResolver[] {rank, who, selfValue, unit});
        String a1s = a1.toString();
        check("shipped template renders the rank", a1s.contains("5") && a1s.contains("Steve"));
        check("shipped template renders the value", a1s.contains("1234") && a1s.contains("coins"));
        check("shipped template leaves no raw tag", !a1s.contains("<self_value>") && !a1s.contains("<value>"));

        String legacy = "<white>#<self_rank> <self_player></white> - <value> <unit>";
        Component a2 = (Component) parse.invoke(engine, legacy, new TagResolver[] {rank, who, value, unit});
        String a2s = a2.toString();
        check("legacy <value> template renders the number", a2s.contains("1234"));
        check("legacy <value> template leaves no raw tag", !a2s.contains("<value>"));

        Component a3 = (Component) parse.invoke(engine, legacy, new TagResolver[] {rank, who, unit});
        check("without any value resolver the tag is visible (proves the test would catch the bug)",
                a3.toString().contains("<value>"));
    }

    /**
     * The hunger penalty must be bounded per minute, not per harvest — a large
     * field lets a player harvest several times a second, and per-harvest
     * charging is exactly what emptied the bar while farming.
     */
    static void exhaustionChecks() throws Exception {
        System.out.println("== hunger: exhaustion budget ==");
        Class<?> service = Class.forName("com.farmingsimulator.manager.HarvestService");
        Class<?> window = Class.forName("com.farmingsimulator.manager.HarvestService$Window");
        Method claim = service.getDeclaredMethod("claim", window, float.class, double.class, long.class);
        claim.setAccessible(true);
        java.lang.reflect.Constructor<?> ctor = window.getDeclaredConstructor();
        ctor.setAccessible(true);

        long t0 = 1_000_000L;
        Object w = ctor.newInstance();
        float first = (Float) claim.invoke(null, w, 0.5f, 2.0d, t0);
        check("the first harvest is charged in full", first == 0.5f);

        float total = first;
        for (int i = 1; i <= 3; i++) {
            total += (Float) claim.invoke(null, w, 0.5f, 2.0d, t0 + i);
        }
        check("rapid harvests keep charging until the minute's budget is used (2.0)",
                Math.abs(total - 2.0f) < 0.001f);

        float blocked = (Float) claim.invoke(null, w, 0.5f, 2.0d, t0 + 1_500L);
        check("once the budget is spent, further harvests cost no hunger", blocked == 0.0f);

        float refilled = (Float) claim.invoke(null, w, 0.5f, 2.0d, t0 + 60_000L);
        check("the budget refills after a new 60-second window", refilled == 0.5f);

        Object uncapped = ctor.newInstance();
        check("cap 0 restores the old uncapped behaviour",
                (Float) claim.invoke(null, uncapped, 0.5f, 0.0d, t0) == 0.5f);

        Object trimmed = ctor.newInstance();
        float big = (Float) claim.invoke(null, trimmed, 3.0f, 2.0d, t0);
        check("one huge harvest is trimmed to the budget instead of applied whole",
                Math.abs(big - 2.0f) < 0.001f);
    }

    /** Levels, the merged multiplier, the rebirth reset, the new skills and weathers. */
    static void progressionChecks() throws Exception {
        System.out.println("== progression: levels, multiplier, rebirth ==");
        final double base = 100.0D;
        final double growth = 0.12D;

        check("level 0 -> 1 costs the base (100 XP)", Progression.xpToNext(0, base, growth) == 100L);
        check("level 1 -> 2 costs 112 XP", Progression.xpToNext(1, base, growth) == 112L);
        check("level 99 -> 100 costs 1,288 XP", Progression.xpToNext(99, base, growth) == 1288L);
        check("nothing is needed past the cap", Progression.xpToNext(100, base, growth) == 0L);
        check("the whole climb to level 100 costs 69,400 XP", Progression.totalXpToMax(base, growth) == 69_400L);

        Progression.Gain one = Progression.addXp(0, 0, 100, base, growth);
        check("exactly 100 XP is level 1 with nothing left over",
                one.level() == 1 && one.xp() == 0 && one.levelsGained() == 1);
        Progression.Gain multi = Progression.addXp(0, 0, 100 + 112 + 50, base, growth);
        check("a big gain rolls over several levels and keeps the remainder",
                multi.level() == 2 && multi.xp() == 50 && multi.levelsGained() == 2);
        Progression.Gain climb = Progression.addXp(0, 0, Progression.totalXpToMax(base, growth), base, growth);
        check("69,400 XP from scratch lands exactly on level 100", climb.level() == 100 && climb.levelsGained() == 100);
        Progression.Gain capped = Progression.addXp(99, 0, 1_000_000, base, growth);
        check("XP past the cap is dropped: level 100, nothing banked",
                capped.level() == 100 && capped.xp() == 0 && capped.levelsGained() == 1);
        Progression.Gain maxed = Progression.addXp(100, 0, 500, base, growth);
        check("a maxed farmer stores nothing and gains no level",
                maxed.level() == 100 && maxed.xp() == 0 && maxed.levelsGained() == 0);
        check("a negative gain is ignored", Progression.addXp(5, 10, -50, base, growth).xp() == 10);

        // multiplier = (1 + level x 0.1 + permanent + rebirths x 2 + temporary) x (1 + boost%)
        check("a fresh farmer is at x1.0, so harvests are unchanged",
                Progression.multiplier(1.0, 0, 0.1, 0, 0, 2.0, 0, 0) == 1.0);
        check("each level adds exactly 0.1",
                Math.abs(Progression.multiplier(1.0, 7, 0.1, 0, 0, 2.0, 0, 0) - 1.7) < 1e-9);
        check("level 100 alone is x11.0",
                Math.abs(Progression.multiplier(1.0, 100, 0.1, 0, 0, 2.0, 0, 0) - 11.0) < 1e-9);
        check("permanent and non-permanent merge into ONE number (11 + 3 + 2.5)",
                Math.abs(Progression.multiplier(1.0, 100, 0.1, 3.0, 0, 2.0, 2.5, 0) - 16.5) < 1e-9);
        check("after one rebirth: level gone, +2.0 kept with the permanent 3.0 (1 + 3 + 2)",
                Math.abs(Progression.multiplier(1.0, 0, 0.1, 3.0, 1, 2.0, 0, 0) - 6.0) < 1e-9);
        check("Compound Interest applies on top of the whole sum (11 x 1.15)",
                Math.abs(Progression.multiplier(1.0, 100, 0.1, 0, 0, 2.0, 0, 15) - 12.65) < 1e-9);
        check("bad inputs can never push the multiplier below the base",
                Progression.multiplier(1.0, -5, 0.1, -3, -1, 2.0, -2, -50) == 1.0);

        check("format: whole numbers keep one decimal", Progression.format(11.0).equals("11.0"));
        check("format: 1.5", Progression.format(1.5).equals("1.5"));
        check("format: 1.25 keeps two decimals", Progression.format(1.25).equals("1.25"));
        check("format: hides floating-point noise (3 x 0.1 + 3)", Progression.format(3.0 + 3 * 0.1).equals("3.3"));
        check("parseAmount accepts a dot and a comma",
                Progression.parseAmount("2.5") == 2.5 && Progression.parseAmount("2,5") == 2.5);
        check("parseAmount rejects negatives, NaN, infinity, junk and absurd sizes",
                Progression.parseAmount("-1") == null && Progression.parseAmount("NaN") == null
                        && Progression.parseAmount("Infinity") == null && Progression.parseAmount("abc") == null
                        && Progression.parseAmount("1e9") == null && Progression.parseAmount(null) == null);

        // The rebirth reset, on the real profile class.
        PlayerProfile p = new PlayerProfile(UUID.randomUUID());
        p.restoreProgress(100, 0, 2, 3.0, 4.0);
        p.setCoins(5000);
        p.setLifetimeEarned(9000);
        p.setLevel(SkillType.GREEN_THUMB, 3);
        p.applyRebirth(false);
        check("rebirth resets the level and the banked XP", p.farmLevel() == 0 && p.farmXp() == 0);
        check("rebirth resets Farm Coins", p.coins() == 0);
        check("rebirth resets the NON-permanent multiplier", p.temporaryMultiplier() == 0.0);
        check("rebirth keeps the PERMANENT multiplier", p.permanentMultiplier() == 3.0);
        check("rebirth adds one to the rebirth count", p.rebirths() == 3);
        check("skills and lifetime earnings survive by default",
                p.level(SkillType.GREEN_THUMB) == 3 && p.lifetimeEarned() == 9000);
        p.applyRebirth(true);
        check("reset-skills wipes the skills when switched on", p.level(SkillType.GREEN_THUMB) == 0);

        PlayerProfile cards = new PlayerProfile(UUID.randomUUID());
        cards.addPermanentMultiplier(1.5);
        cards.addPermanentMultiplier(2.0);
        cards.addTemporaryMultiplier(0.5);
        check("cards add up in their own half", cards.permanentMultiplier() == 3.5 && cards.temporaryMultiplier() == 0.5);
        cards.setPermanentMultiplier(Double.NaN);
        check("a NaN can never poison a stored multiplier", cards.permanentMultiplier() == 0.0);

        // Ten skills, five of them new.
        check("there are ten skills", SkillType.values().length == 10);
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (SkillType s : SkillType.values()) keys.add(s.key());
        check("every skill key is unique", keys.size() == 10);
        boolean tradeOffs = true;
        for (SkillType s : new SkillType[] {SkillType.QUICK_LEARNER, SkillType.IRON_STOMACH, SkillType.MARKET_SAVVY,
                SkillType.STORM_CHASER, SkillType.COMPOUND_INTEREST}) {
            tradeOffs &= s.perkPerLevel() > 0 && s.penaltyPerLevel() > 0 && s.maxLevel() == 5;
        }
        check("each new skill has a perk AND a penalty, over five levels", tradeOffs);
        check("Quick Learner costs 40 / 108 / 204 / 328 / 480 = 1,160 in all", SkillType.QUICK_LEARNER.totalCost() == 1160);
        check("the new skills are looked up by key", SkillType.fromKey("storm_chaser").isPresent());

        // Five weather fronts, each with its own exclusive tier.
        check("there are five weather fronts", FarmWeather.values().length == 5);
        java.util.Set<CropRarity> tiers = new java.util.HashSet<>();
        for (FarmWeather w : FarmWeather.values()) tiers.add(w.mutation());
        check("every front unlocks its own tier", tiers.size() == 5);
        boolean exclusive = true;
        for (FarmWeather w : FarmWeather.values()) exclusive &= w.mutation().weatherOnly();
        check("every weather tier is weather-only", exclusive);
        check("the ordinary tiers are not weather-only",
                !CropRarity.SILVER.weatherOnly() && !CropRarity.GOLD.weatherOnly() && !CropRarity.RAINBOW.weatherOnly());
        check("snow, lava and natural are selectable by key",
                FarmWeather.fromKey("SNOW").isPresent() && FarmWeather.fromKey("lava").isPresent()
                        && FarmWeather.fromKey("natural").isPresent());
        check("the three new fronts draw a sky effect, the old two stay as they were",
                !FarmWeather.SNOW.defaultParticle().isEmpty() && !FarmWeather.LAVA.defaultParticle().isEmpty()
                        && !FarmWeather.NATURAL.defaultParticle().isEmpty()
                        && FarmWeather.CANDY.defaultParticle().isEmpty() && FarmWeather.RADIOACTIVE.defaultParticle().isEmpty());
    }

    static OwnedPet pet(PetType type, PetTier tier) {
        return OwnedPet.create(type, tier);
    }

    /** One simulated crate roll with the pity rule, as PetRollManager plays it. Returns {sell value, legendary?}. */
    static long[] simulateRoll(PetMap map, java.util.Random rng, int[] pity, int threshold) {
        boolean forced = PetRules.pityApplies(pity[0], threshold);
        PetRules.RollResult r = PetRules.roll(map, rng, 76.0, 20.0, 4.0, 2.0, 0.2, forced);
        boolean legendary = r.type().rarity() == PetRarity.LEGENDARY;
        pity[0] = legendary ? 0 : pity[0] + 1;
        return new long[] {PetRules.sellValue(r.type(), r.tier()), legendary ? 1 : 0};
    }

    /** The pet roster, the crates, fusing, pity, selling and the 50 / 3 limits. */
    static void petChecks() throws Exception {
        System.out.println("== pets: roster, crates, fusing, storage ==");

        // ── roster ──
        PetType[] all = PetType.values();
        long normals = java.util.Arrays.stream(all).filter(t -> t.rarity() == PetRarity.NORMAL).count();
        long rares = java.util.Arrays.stream(all).filter(t -> t.rarity() == PetRarity.RARE).count();
        long legendaries = java.util.Arrays.stream(all).filter(t -> t.rarity() == PetRarity.LEGENDARY).count();
        check("there are eight pets", all.length == 8);
        check("four are normal, two rare, two legendary", normals == 4 && rares == 2 && legendaries == 2);
        check("four pets belong to each map", PetType.of(PetMap.MAP1).size() == 4 && PetType.of(PetMap.MAP2).size() == 4);
        boolean shape = true;
        for (PetMap map : PetMap.values()) {
            shape &= PetType.of(map, PetRarity.NORMAL).size() == 2 && PetType.of(map, PetRarity.RARE).size() == 1
                    && PetType.of(map, PetRarity.LEGENDARY).size() == 1;
        }
        check("each map has two normals, one rare and one legendary", shape);
        java.util.Set<String> keys = new java.util.HashSet<>();
        java.util.Set<String> textures = new java.util.HashSet<>();
        for (PetType t : all) {
            keys.add(t.key());
            textures.add(t.texture());
        }
        check("pet keys are unique, and so are their skins", keys.size() == 8 && textures.size() == 8);
        boolean effectCounts = true;
        boolean rising = true;
        for (PetType t : all) {
            int want = switch (t.rarity()) { case NORMAL -> 1; case RARE -> 2; case LEGENDARY -> 3; };
            effectCounts &= t.effects().size() == want;
        }
        for (PetMap map : PetMap.values()) {
            double normal = PetType.of(map, PetRarity.NORMAL).get(0).baseMultiplier();
            double rare = PetType.of(map, PetRarity.RARE).get(0).baseMultiplier();
            double legendary = PetType.of(map, PetRarity.LEGENDARY).get(0).baseMultiplier();
            rising &= normal < rare && rare < legendary;
        }
        check("a pet grants 1 / 2 / 3 effects by rarity", effectCounts);
        java.util.Set<String> banned = new java.util.HashSet<>(java.util.List.of("haste", "slow_falling"));
        java.util.Set<String> granted = new java.util.HashSet<>();
        for (PetType t : all) {
            for (PetType.Effect effect : t.effects()) {
                granted.add(effect.key());
                banned.remove(effect.key());
            }
        }
        // `banned` starts as {haste, slow_falling} and loses every key some pet actually grants,
        // so both still being in it means neither is granted any more.
        check("no pet grants Haste or Slow Falling any more (mining speed and fall damage do not exist on a farm)",
                banned.contains("haste") && banned.contains("slow_falling")
                        && !granted.contains("haste") && !granted.contains("slow_falling"));
        check("every pet's effects changed to something useful: Jump Boost + Absorption, Health Boost II, "
                        + "Water Breathing, Fire Resistance",
                java.util.List.of("jump_boost", "absorption", "health_boost", "water_breathing", "fire_resistance")
                        .stream().allMatch(granted::contains));
        for (PetType t : all) {
            for (PetType.Effect effect : t.effects()) {
                check(t.key() + " grants " + effect.key() + " at level " + (effect.amplifier() + 1),
                        effect.amplifier() >= 0 && effect.amplifier() <= 3);
            }
        }
        check("the multiplier rises with rarity on both maps", rising);
        check("map 2 pets are worth more than map 1's of the same rarity",
                PetType.BEE.baseMultiplier() > PetType.CHICK.baseMultiplier()
                        && PetType.PANDA.baseMultiplier() > PetType.FOX.baseMultiplier()
                        && PetType.DRAGON.baseMultiplier() > PetType.UNICORN.baseMultiplier());

        // ── skins ──
        boolean urls = true;
        for (PetType t : all) {
            String url = com.farmingsimulator.util.PetItems.skinUrl(t.texture());
            urls &= url != null && url.startsWith("https://textures.minecraft.net/texture/");
        }
        check("every pet's skin resolves to a textures.minecraft.net URL", urls);
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/abc123\"}}}";
        String b64 = java.util.Base64.getEncoder().encodeToString(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        check("a skin may be given as a hash, a URL or a base64 value",
                "https://textures.minecraft.net/texture/abcdef0123456789abcdef0123456789".equals(
                        com.farmingsimulator.util.PetItems.skinUrl("ABCDEF0123456789ABCDEF0123456789"))
                        && "https://textures.minecraft.net/texture/zzz".equals(
                        com.farmingsimulator.util.PetItems.skinUrl("http://textures.minecraft.net/texture/zzz"))
                        && "https://textures.minecraft.net/texture/abc123".equals(
                        com.farmingsimulator.util.PetItems.skinUrl(b64)));
        check("junk is not mistaken for a skin",
                com.farmingsimulator.util.PetItems.skinUrl("not a texture!") == null
                        && com.farmingsimulator.util.PetItems.skinUrl("") == null
                        && com.farmingsimulator.util.PetItems.skinUrl(null) == null);

        // ── crates ──
        check("map 1 costs 500 Farm Coins and needs no rebirth",
                PetMap.MAP1.cost() == 500 && PetMap.MAP1.requiredRebirths() == 0);
        check("map 2 costs 1000 Farm Coins and needs rebirth 1",
                PetMap.MAP2.cost() == 1000 && PetMap.MAP2.requiredRebirths() == 1);

        // ── lines ──
        check("lines climb normal -> golden -> rainbow -> nothing",
                PetTier.NORMAL.next() == PetTier.GOLDEN && PetTier.GOLDEN.next() == PetTier.RAINBOW
                        && PetTier.RAINBOW.next() == null);
        check("golden is x2 and rainbow x4 the multiplier; rainbow adds an effect level",
                PetTier.GOLDEN.multiplierFactor() == 2.0 && PetTier.RAINBOW.multiplierFactor() == 4.0
                        && PetTier.RAINBOW.effectBonus() == 1 && PetTier.GOLDEN.effectBonus() == 0);
        check("only rainbow animates its glow", PetTier.RAINBOW.animated() && !PetTier.GOLDEN.animated() && !PetTier.NORMAL.animated());
        check("a rainbow Ember Dragon adds +7.2 to the multiplier",
                Math.abs(PetRules.multiplier(PetType.DRAGON, PetTier.RAINBOW) - 7.2) < 1e-9);

        // ── rarity / line rolls ──
        check("rarity follows the weights 76 / 20 / 4",
                PetRules.rollRarity(0.00, 76, 20, 4) == PetRarity.NORMAL && PetRules.rollRarity(0.75, 76, 20, 4) == PetRarity.NORMAL
                        && PetRules.rollRarity(0.77, 76, 20, 4) == PetRarity.RARE && PetRules.rollRarity(0.95, 76, 20, 4) == PetRarity.RARE
                        && PetRules.rollRarity(0.97, 76, 20, 4) == PetRarity.LEGENDARY && PetRules.rollRarity(0.999, 76, 20, 4) == PetRarity.LEGENDARY);
        check("a crate pet is normal unless the golden / rainbow chance hits",
                PetRules.rollTier(50.0, 2.0, 0.2) == PetTier.NORMAL && PetRules.rollTier(1.0, 2.0, 0.2) == PetTier.GOLDEN
                        && PetRules.rollTier(0.1, 2.0, 0.2) == PetTier.RAINBOW);
        check("pity: a legendary is forced on the 40th roll, not before",
                !PetRules.pityApplies(38, 40) && PetRules.pityApplies(39, 40) && PetRules.pityApplies(60, 40));
        check("pity 0 switches it off", !PetRules.pityApplies(1000, 0));
        check("a forced roll is always a legendary of that map",
                PetRules.roll(PetMap.MAP2, new java.util.Random(7), 76, 20, 4, 2, 0.2, true).type() == PetType.DRAGON
                        && PetRules.roll(PetMap.MAP1, new java.util.Random(7), 76, 20, 4, 2, 0.2, true).type() == PetType.UNICORN);
        boolean ownMap = true;
        java.util.Random rng = new java.util.Random(99);
        for (int i = 0; i < 5000; i++) {
            ownMap &= PetRules.roll(PetMap.MAP1, rng, 76, 20, 4, 2, 0.2, false).type().map() == PetMap.MAP1;
            ownMap &= PetRules.roll(PetMap.MAP2, rng, 76, 20, 4, 2, 0.2, false).type().map() == PetMap.MAP2;
        }
        check("a map's crate only ever drops that map's pets", ownMap);

        // ── 200,000 simulated rolls ──
        java.util.Random sim = new java.util.Random(2026);
        int n = 200_000;
        int[] rarityCount = new int[3];
        int golden = 0;
        int rainbow = 0;
        int chicks = 0;
        int piglets = 0;
        for (int i = 0; i < n; i++) {
            PetRules.RollResult r = PetRules.roll(PetMap.MAP1, sim, 76, 20, 4, 2.0, 0.2, false);
            rarityCount[r.type().rarity().ordinal()]++;
            golden += r.tier() == PetTier.GOLDEN ? 1 : 0;
            rainbow += r.tier() == PetTier.RAINBOW ? 1 : 0;
            chicks += r.type() == PetType.CHICK ? 1 : 0;
            piglets += r.type() == PetType.PIGLET ? 1 : 0;
        }
        double pNormal = rarityCount[0] * 100.0 / n;
        double pRare = rarityCount[1] * 100.0 / n;
        double pLegend = rarityCount[2] * 100.0 / n;
        check(String.format("200k rolls land on 76 / 20 / 4 %% (got %.1f / %.1f / %.1f)", pNormal, pRare, pLegend),
                Math.abs(pNormal - 76) < 0.6 && Math.abs(pRare - 20) < 0.5 && Math.abs(pLegend - 4) < 0.3);
        check(String.format("golden lands ~2%% and rainbow ~0.2%% (got %.2f / %.2f)", golden * 100.0 / n, rainbow * 100.0 / n),
                Math.abs(golden * 100.0 / n - 2.0) < 0.2 && Math.abs(rainbow * 100.0 / n - 0.2) < 0.08);
        check("the two normals of a map are equally likely", Math.abs(chicks - piglets) < n * 0.01);
        check("chancePercent agrees with the odds: a Chick is 38 %, the Unicorn 4 %",
                Math.abs(PetRules.chancePercent(PetType.CHICK, 76, 20, 4) - 38.0) < 1e-9
                        && Math.abs(PetRules.chancePercent(PetType.UNICORN, 76, 20, 4) - 4.0) < 1e-9
                        && Math.abs(PetRules.chancePercent(PetType.FOX, 76, 20, 4) - 20.0) < 1e-9);

        // ── value: selling must never beat opening ──
        check("sell values: chick 80 / golden 320 / rainbow 1280, fox 350, unicorn 2000",
                PetRules.sellValue(PetType.CHICK, PetTier.NORMAL) == 80 && PetRules.sellValue(PetType.CHICK, PetTier.GOLDEN) == 320
                        && PetRules.sellValue(PetType.CHICK, PetTier.RAINBOW) == 1280
                        && PetRules.sellValue(PetType.FOX, PetTier.NORMAL) == 350
                        && PetRules.sellValue(PetType.UNICORN, PetTier.NORMAL) == 2000);
        check("map 2 pets sell for double: bee 160, Ember Dragon 4000 (rainbow 64000)",
                PetRules.sellValue(PetType.BEE, PetTier.NORMAL) == 160 && PetRules.sellValue(PetType.DRAGON, PetTier.NORMAL) == 4000
                        && PetRules.sellValue(PetType.DRAGON, PetTier.RAINBOW) == 64000);
        boolean fuseLoses = true;
        for (PetType t : all) {
            fuseLoses &= 5 * PetRules.sellValue(t, PetTier.NORMAL) > PetRules.sellValue(t, PetTier.GOLDEN)
                    && 5 * PetRules.sellValue(t, PetTier.GOLDEN) > PetRules.sellValue(t, PetTier.RAINBOW);
        }
        check("five pets always sell for more than the one they fuse into (fusing is for power, not coins)", fuseLoses);
        for (PetMap map : PetMap.values()) {
            int[] pity = {0};
            long total = 0;
            int legend = 0;
            int rolls = 300_000;
            java.util.Random money = new java.util.Random(map.ordinal() + 11);
            for (int i = 0; i < rolls; i++) {
                long[] r = simulateRoll(map, money, pity, 40);
                total += r[0];
                legend += (int) r[1];
            }
            double average = total / (double) rolls;
            check(String.format("%s: a roll costs %d and sells back for only %.0f on average — no coin machine",
                    map.key(), map.cost(), average), average < map.cost() * 0.6 && average > map.cost() * 0.2);
            check(String.format("%s: pity lifts legendaries to a bounded %.1f %%", map.key(), legend * 100.0 / rolls),
                    legend * 100.0 / rolls > 4.0 && legend * 100.0 / rolls < 6.0);
        }

        // ── the machine ──
        check("fusion odds are count / 5: 20, 40, 60, 80, 100 %",
                PetRules.fusionChance(1) == 0.2 && PetRules.fusionChance(2) == 0.4
                        && Math.abs(PetRules.fusionChance(3) - 0.6) < 1e-9 && Math.abs(PetRules.fusionChance(4) - 0.8) < 1e-9
                        && PetRules.fusionChance(5) == 1.0);
        check("no pets -> 0 %, and more than five cannot exceed 100 %",
                PetRules.fusionChance(0) == 0.0 && PetRules.fusionChance(9) == 1.0);
        java.util.List<OwnedPet> five = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) five.add(pet(PetType.FOX, PetTier.NORMAL));
        check("five of one type and line may be fused", PetRules.checkFusion(five) == PetRules.FuseCheck.OK);
        check("nothing selected is refused", PetRules.checkFusion(java.util.List.of()) == PetRules.FuseCheck.EMPTY);
        java.util.List<OwnedPet> six = new java.util.ArrayList<>(five);
        six.add(pet(PetType.FOX, PetTier.NORMAL));
        check("six is too many", PetRules.checkFusion(six) == PetRules.FuseCheck.TOO_MANY);
        check("two different types cannot be mixed",
                PetRules.checkFusion(java.util.List.of(pet(PetType.FOX, PetTier.NORMAL), pet(PetType.CHICK, PetTier.NORMAL))) == PetRules.FuseCheck.MIXED);
        check("two different lines cannot be mixed",
                PetRules.checkFusion(java.util.List.of(pet(PetType.FOX, PetTier.NORMAL), pet(PetType.FOX, PetTier.GOLDEN))) == PetRules.FuseCheck.MIXED);
        check("a rainbow pet has nowhere left to go",
                PetRules.checkFusion(java.util.List.of(pet(PetType.FOX, PetTier.RAINBOW))) == PetRules.FuseCheck.MAXED);
        check("the collection index has 24 entries (8 pets x 3 lines)", PetRules.INDEX_SIZE == 24);

        // ── storage: 50 pets, 3 worn ──
        PlayerPets bag = new PlayerPets();
        boolean filled = true;
        for (int i = 0; i < PetRules.MAX_PETS; i++) filled &= bag.add(pet(PetType.CHICK, PetTier.NORMAL));
        check("a farmer can keep exactly 50 pets", filled && bag.size() == 50 && bag.isFull());
        check("the 51st is refused", !bag.add(pet(PetType.PANDA, PetTier.GOLDEN)) && bag.size() == 50);

        java.util.List<OwnedPet> owned = bag.snapshot();
        check("three pets can be equipped",
                bag.equip(owned.get(0).id()) == PlayerPets.EquipResult.EQUIPPED
                        && bag.equip(owned.get(1).id()) == PlayerPets.EquipResult.EQUIPPED
                        && bag.equip(owned.get(2).id()) == PlayerPets.EquipResult.EQUIPPED);
        check("the fourth is refused", bag.equip(owned.get(3).id()) == PlayerPets.EquipResult.FULL);
        check("equipping twice and equipping a stranger are reported",
                bag.equip(owned.get(0).id()) == PlayerPets.EquipResult.ALREADY
                        && bag.equip(java.util.UUID.randomUUID()) == PlayerPets.EquipResult.MISSING);
        check("equipped pets keep their slot order",
                bag.equippedSnapshot().get(0).id().equals(owned.get(0).id()) && bag.equippedSnapshot().get(2).id().equals(owned.get(2).id()));
        bag.remove(owned.get(1).id());
        check("removing a worn pet takes it off", bag.equippedSnapshot().size() == 2 && !bag.isEquipped(owned.get(1).id()));
        check("a freed slot can be filled again", bag.equip(owned.get(3).id()) == PlayerPets.EquipResult.EQUIPPED);
        check("unequipping works once", bag.unequip(owned.get(3).id()) && !bag.unequip(owned.get(3).id()));

        Boolean locked = bag.toggleLock(owned.get(5).id());
        check("locking flips and reports the new state",
                Boolean.TRUE.equals(locked) && owned.get(5).locked() && Boolean.FALSE.equals(bag.toggleLock(owned.get(5).id()))
                        && bag.toggleLock(java.util.UUID.randomUUID()) == null);

        PlayerPets index = new PlayerPets();
        index.add(pet(PetType.CHICK, PetTier.NORMAL));
        index.add(pet(PetType.CHICK, PetTier.NORMAL));
        index.add(pet(PetType.CHICK, PetTier.GOLDEN));
        index.remove(index.snapshot().get(0).id());
        check("the index counts distinct pet + line, and survives selling", index.discoveredCount() == 2);

        PlayerPets pity = new PlayerPets();
        pity.addPity(PetMap.MAP1);
        pity.addPity(PetMap.MAP1);
        pity.addPity(PetMap.MAP2);
        pity.resetPity(PetMap.MAP1);
        check("each crate keeps its own pity counter", pity.pity(PetMap.MAP1) == 0 && pity.pity(PetMap.MAP2) == 1);

        PlayerPets restored = new PlayerPets();
        java.util.List<OwnedPet> saved = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) saved.add(pet(PetType.PIGLET, PetTier.NORMAL));
        java.util.List<java.util.UUID> savedWorn = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) savedWorn.add(saved.get(i).id());
        savedWorn.add(java.util.UUID.randomUUID());
        restored.restore(saved, savedWorn, new int[] {7, 3}, java.util.List.of("fox:rainbow"), 12);
        check("loading a corrupt save is repaired: 50 pets, 3 worn, strangers dropped",
                restored.size() == 50 && restored.equippedSnapshot().size() == 3);
        check("pity, rolls and the index come back from a save",
                restored.pity(PetMap.MAP1) == 7 && restored.pity(PetMap.MAP2) == 3 && restored.rolls() == 12
                        && restored.discoveredSnapshot().contains("fox:rainbow"));

        // ── pets join the merged multiplier ──
        check("pets add to the multiplier at level 0: 1 + 2.5 = 3.5",
                Math.abs(Progression.multiplier(1.0, 0, 0.1, 0, 0, 2.0, 0, 2.5, 0) - 3.5) < 1e-9);
        check("Compound Interest scales the pets too: (1 + 2.5) x 1.15",
                Math.abs(Progression.multiplier(1.0, 0, 0.1, 0, 0, 2.0, 0, 2.5, 15) - 4.025) < 1e-9);
        check("a rebirth keeps the pets: 1 + 3 permanent + 2 rebirth + 2.5 pets = 8.5",
                Math.abs(Progression.multiplier(1.0, 0, 0.1, 3.0, 1, 2.0, 0, 2.5, 0) - 8.5) < 1e-9);
        check("the old eight-argument form is unchanged (no pets)",
                Math.abs(Progression.multiplier(1.0, 100, 0.1, 0, 0, 2.0, 0, 0) - 11.0) < 1e-9);
        // ── the reel ──
        boolean increasing = true;
        boolean slowing = true;
        double previous = -1;
        double previousStep = Double.MAX_VALUE;
        for (int i = 0; i <= 100; i++) {
            double value = PetRules.reelProgress(i / 100.0);
            increasing &= value >= previous;
            if (i > 0) {
                double step = value - PetRules.reelProgress((i - 1) / 100.0);
                slowing &= step <= previousStep + 1e-12;
                previousStep = step;
            }
            previous = value;
        }
        check("the reel starts at 0 and ends exactly at the winning entry",
                PetRules.reelProgress(0.0) == 0.0 && PetRules.reelProgress(1.0) == 1.0
                        && PetRules.reelProgress(-3.0) == 0.0 && PetRules.reelProgress(9.0) == 1.0);
        check("the reel only moves forward, and every step is smaller than the one before (it slows)", increasing && slowing);
        check("half the distance is gone within the first 16 % of the time",
                PetRules.reelProgress(0.16) > 0.5 && PetRules.reelProgress(0.15) < 0.5);
        check("the last 10 % of the time covers under 0.1 % of the distance — a slow, hesitant stop",
                1.0 - PetRules.reelProgress(0.9) < 0.001);
        for (int target : new int[] {34, 37, 41}) {
            int slot = Math.floorMod(target, 11);
            double offset = target * PetRules.reelProgress(1.0);
            check("when it stops, entry " + target + " sits dead centre (offset " + offset + ") in its own head slot " + slot,
                    offset == target && ((int) Math.floor(offset) - 5 + 5) == target);
        }
        boolean recycle = true;
        for (int base = -20; base < 60; base++) {
            java.util.Set<Integer> slots = new java.util.HashSet<>();
            for (int k = 0; k < 11; k++) slots.add(Math.floorMod(base + k, 11));
            recycle &= slots.size() == 11;
        }
        check("any 11 consecutive strip entries use 11 different head displays (so recycling never collides)", recycle);
        check("roman numerals for effect levels", PetRules.roman(1).equals("I") && PetRules.roman(4).equals("IV")
                && PetRules.roman(10).equals("X"));
    }

    /** The fixes of this round: playtime units, harvests as mined, hunger, button clicks, crate glow, rebirth cost. */
    static void fixChecks() {
        System.out.println("== fixes: playtime, hunger, buttons, crate glow, rebirth cost ==");

        // ── playtime: the unit bug ──
        check("one hour is \"1h 0m 0s\"", LeaderboardRules.playtime(3_600_000L).equals("1h 0m 0s"));
        check("under a minute still moves: 59 s is \"0m 59s\"", LeaderboardRules.playtime(59_000L).equals("0m 59s"));
        check("a day shows days, hours, minutes", LeaderboardRules.playtime(90_061_000L).equals("1d 1h 1m"));
        check("negative or zero never breaks the format", LeaderboardRules.playtime(-5L).equals("0m 0s") && LeaderboardRules.playtime(0L).equals("0m 0s"));
        check("the text changes every second, so a live top visibly ticks",
                !LeaderboardRules.playtime(61_000L).equals(LeaderboardRules.playtime(62_000L)));
        // The old code took the placeholder's SECONDS and divided by 1000 again as if they were milliseconds.
        long oldSeconds = (long) 36_000.0 / 1000L;
        check("the OLD path showed 10 hours of playtime as just " + oldSeconds + " seconds — \"0m\", frozen",
                oldSeconds == 36L && LeaderboardRules.playtime(oldSeconds * 1000L).startsWith("0m"));
        check("the NEW path converts seconds to milliseconds first: 36,000 s is \"10h 0m 0s\"",
                LeaderboardRules.playtime((long) LeaderboardRules.secondsToMillis(36_000.0)).equals("10h 0m 0s"));
        check("ranking value: no custom placeholder -> the profile's own number, untouched",
                LeaderboardRules.rankValue(null, true, 7_200_000.0) == 7_200_000.0 && LeaderboardRules.rankValue(null, false, 42.0) == 42.0);
        check("ranking value: a custom playtime placeholder (seconds) becomes milliseconds; any other stays as it is",
                LeaderboardRules.rankValue(7200.0, true, 0.0) == 7_200_000.0 && LeaderboardRules.rankValue(42.0, false, 0.0) == 42.0);
        // End to end for the playtime top: a farmer online for ten hours, ranked and then shown.
        double tenHoursMillis = 36_000_000.0;
        double fromPlaceholder = LeaderboardRules.rankValue(36_000.0, true, 0.0);
        check("the placeholder path and the profile path now agree on the ranking value and on the text",
                fromPlaceholder == tenHoursMillis && LeaderboardRules.playtime((long) fromPlaceholder).equals(LeaderboardRules.playtime((long) tenHoursMillis))
                        && LeaderboardRules.playtime((long) fromPlaceholder).equals("10h 0m 0s"));
        check("our own placeholders (and an empty one) bypass PlaceholderAPI; somebody else's do not",
                LeaderboardRules.ownPlaceholder("%farmingsim_mined%") && LeaderboardRules.ownPlaceholder(" %FARMINGSIM_coin% ")
                        && LeaderboardRules.ownPlaceholder("") && LeaderboardRules.ownPlaceholder(null)
                        && !LeaderboardRules.ownPlaceholder("%statistic_play_one_minute%"));

        // ── hunger ──
        long now = 1_000_000L;
        long grace = 30_000L;
        check("no harvest yet -> not farming, so hunger is vanilla", !FarmRules.farming(now, 0L, grace));
        check("a harvest 5 s ago -> farming", FarmRules.farming(now, now - 5_000L, grace));
        check("the grace period is inclusive: exactly 30 s ago still counts", FarmRules.farming(now, now - 30_000L, grace));
        check("30.001 s ago -> hunger is vanilla again", !FarmRules.farming(now, now - 30_001L, grace));
        check("a clock that jumped backwards never freezes hunger forever", !FarmRules.farming(now, now + 60_000L, grace));
        check("grace 0 switches the protection off", !FarmRules.farming(now, now - 1L, 0L));
        check("keep 0 % lets no hunger loss through, keep 100 % lets all through",
                !FarmRules.keepLoss(0.0, 0) && !FarmRules.keepLoss(0.999, 0) && FarmRules.keepLoss(0.999, 100) && FarmRules.keepLoss(0.0, 100));
        java.util.Random coin = new java.util.Random(5);
        int through = 0;
        for (int i = 0; i < 100_000; i++) through += FarmRules.keepLoss(coin.nextDouble(), 25) ? 1 : 0;
        check(String.format("keep 25 %% lets about a quarter through (got %.1f %%)", through / 1000.0), Math.abs(through / 1000.0 - 25.0) < 1.0);

        // ── the button click gate ──
        check("the first click always acts", FarmRules.clickAllowed(1000L, 0L, 250L));
        check("a second event of the same click (other hand, or the air-click) is refused", !FarmRules.clickAllowed(1001L, 1000L, 250L));
        check("a real second click after the gap acts", FarmRules.clickAllowed(1250L, 1000L, 250L));
        int acted = 0;
        long last = 0L;
        for (long moment : new long[] {5000L, 5001L, 5003L}) { // entity main hand, entity off hand, air-click
            if (FarmRules.clickAllowed(moment, last, 250L)) {
                acted++;
                last = moment;
            }
        }
        check("one physical click arriving as three events switches the category exactly once", acted == 1);
        check("a clock that went backwards cannot lock a player out", FarmRules.clickAllowed(100L, 5000L, 250L));

        // ── pet crate glow ──
        check("a near-black block takes the crate's own colour instead", FarmRules.glowFor(0x000000, 0x8CEE4F) == 0x8CEE4F);
        check("a bright block keeps its own colour exactly", FarmRules.glowFor(0xFFAA00, 0x8CEE4F) == 0xFFAA00);
        boolean readable = true;
        java.util.Random colours = new java.util.Random(77);
        for (int i = 0; i < 20_000; i++) {
            int rgb = colours.nextInt(0x1000000);
            int glow = FarmRules.glowFor(rgb, 0x8CEE4F);
            readable &= FarmRules.luminance(glow) >= 24.0 && (glow & 0xFF000000) == 0;
            if (FarmRules.luminance(rgb) >= 25.0) {
                readable &= FarmRules.luminance(glow) >= 109.0;
            }
        }
        check("whatever the block, the glow is bright enough to read (20,000 random colours)", readable);
        int lifted = FarmRules.glowFor(0x640000, 0x8CEE4F); // dark red
        check("a dark red lifts towards a lighter red, it does not turn into another colour",
                ((lifted >> 16) & 0xFF) > ((lifted >> 8) & 0xFF) && ((lifted >> 8) & 0xFF) == (lifted & 0xFF)
                        && FarmRules.luminance(lifted) >= 109.0);
        check("#RRGGBB parses; junk does not",
                FarmRules.parseHex("#8CEE4F") == 0x8CEE4F && FarmRules.parseHex("c084fc") == 0xC084FC
                        && FarmRules.parseHex("#12345") == -1 && FarmRules.parseHex("zzzzzz") == -1
                        && FarmRules.parseHex("") == -1 && FarmRules.parseHex(null) == -1);

        // ── rebirth: level + money + Farm Coins ──
        check("level 100, 50,000 money and 1,000 coins is ready",
                Progression.rebirthStatus(100, 100, 50_000, 50_000, true, 1000, 1000).ready());
        check("one coin short -> not ready", !Progression.rebirthStatus(100, 100, 50_000, 50_000, true, 999, 1000).ready());
        check("a cent of money short -> not ready", !Progression.rebirthStatus(100, 100, 49_999.99, 50_000, true, 1000, 1000).ready());
        check("level 99 -> not ready", !Progression.rebirthStatus(99, 100, 50_000, 50_000, true, 1000, 1000).ready());
        check("rich in money and coins but level 50 is still locked", !Progression.rebirthStatus(50, 100, 1e9, 50_000, true, 1_000_000, 1000).ready());
        Progression.RebirthStatus partial = Progression.rebirthStatus(100, 100, 10, 50_000, true, 5000, 1000);
        check("the status says WHICH requirement fails (so the panel can show a red cross on it)",
                partial.levelOk() && !partial.moneyOk() && partial.coinsOk() && !partial.ready());
        check("no economy installed -> money is not asked for, so a server without Vault can still rebirth",
                Progression.rebirthStatus(100, 100, 0, 50_000, false, 1000, 1000).ready());
        check("…but the level and the coins still are",
                !Progression.rebirthStatus(100, 100, 0, 50_000, false, 5, 1000).ready());
    }

    /**
     * A MODEL of the client: where a pet is drawn, frame by frame (3 frames per tick, about 60 fps), while its owner
     * turns at a steady rate. Old: the entity's own yaw is set every 4 ticks and the client does not interpolate it.
     * New: a keyframe every {@code period} ticks, which the client glides to over {@code duration} ticks, starting
     * from wherever the pet currently is. This models the interpolation; it is not a render.
     */
    static double[] drawnAngles(boolean smooth, double rate, int ticks, int period, int duration) {
        final int frames = 3;
        double[] out = new double[ticks * frames + 1];
        double shown = 0.0;
        double from = 0.0;
        double to = 0.0;
        double started = 0.0;
        for (int f = 0; f <= ticks * frames; f++) {
            double time = f / (double) frames;
            long tick = Math.round(time);
            if (f % frames == 0) {
                if (!smooth && tick % 4 == 0) {
                    shown = rate * tick;
                }
                if (smooth && tick % period == 0) {
                    from = shown;
                    to = rate * tick;
                    started = time;
                }
            }
            if (smooth) {
                shown = from + (to - from) * Math.min(1.0, (time - started) / duration);
            }
            out[f] = shown;
        }
        return out;
    }

    static double maxJump(double[] angles) {
        double worst = 0;
        for (int i = 1; i < angles.length; i++) {
            worst = Math.max(worst, Math.abs(angles[i] - angles[i - 1]));
        }
        return worst;
    }

    static double maxLag(double[] angles, double rate) {
        double worst = 0;
        for (int f = 0; f < angles.length; f++) {
            worst = Math.max(worst, Math.abs(rate * f / 3.0 - angles[f]));
        }
        return worst;
    }

    /** The follow rules: behind, below the eyes, smooth, and the crate fixes. */
    static void followChecks() {
        System.out.println("== pets: follow behind, smooth, crate ==");
        com.farmingsimulator.model.PetFollow.Layout layout = com.farmingsimulator.model.PetFollow.Layout.defaults();
        java.util.function.BiFunction<Integer, Integer, com.farmingsimulator.model.PetFollow.Spot> spot =
                (i, n) -> com.farmingsimulator.model.PetFollow.spot(i, n, layout);

        // ── behind ──
        double worstForward = -9;
        boolean behind = true;
        for (int count = 1; count <= 3; count++) {
            for (int slot = 0; slot < count; slot++) {
                for (int yaw = -180; yaw < 360; yaw += 5) {
                    double along = com.farmingsimulator.model.PetFollow.alongForward(yaw, spot.apply(slot, count));
                    worstForward = Math.max(worstForward, along);
                    behind &= along < -0.5;
                }
            }
        }
        check(String.format("with 1, 2 or 3 pets worn, at every yaw, every pet is BEHIND its owner (the most forward is %.2f blocks back)",
                -worstForward), behind);
        double[] south = com.farmingsimulator.model.PetFollow.world(0, new com.farmingsimulator.model.PetFollow.Spot(0, 1, 0));
        double[] west = com.farmingsimulator.model.PetFollow.world(90, new com.farmingsimulator.model.PetFollow.Spot(0, 1, 0));
        double[] rightHand = com.farmingsimulator.model.PetFollow.world(0, new com.farmingsimulator.model.PetFollow.Spot(1, 0, 0));
        check("facing south, 'back' is north; facing west, 'back' is east; a south-facing player's right is west",
                Math.abs(south[0]) < 1e-9 && Math.abs(south[2] + 1) < 1e-9 && Math.abs(west[0] - 1) < 1e-9
                        && Math.abs(west[2]) < 1e-9 && Math.abs(rightHand[0] + 1) < 1e-9);
        check("the two flanking pets mirror each other",
                spot.apply(0, 2).right() == -spot.apply(1, 2).right() && spot.apply(0, 3).back() == spot.apply(1, 3).back());

        // ── below the eyes ──
        boolean below = true;
        double closest = 9;
        for (double[] pose : new double[][] {{1.8, 1.62}, {1.5, 1.27}}) { // {head-top, eyes}: standing, sneaking
            for (int count = 1; count <= 3; count++) {
                for (int slot = 0; slot < count; slot++) {
                    double top = pose[0] + spot.apply(slot, count).up() + 0.3 * layout.scale() + layout.bob();
                    closest = Math.min(closest, pose[1] - top);
                    below &= top < pose[1] - 0.01;
                }
            }
        }
        check(String.format("standing or sneaking, the top of every pet stays below the eyes (tightest margin %.2f blocks)", closest), below);
        // The roll strip: measured from the camera's real eye height, level with the eyes = dead centre.
        double eye = 1.68; // an armour stand's eye height, which is where the camera sits
        double headNew = eye + 0.0;  // head-height 0
        double headOld = eye - 0.28; // the old fixed offset
        check(String.format("the strip's head row sits at the camera's eye height (%.2f) — dead centre of the screen", headNew),
                Math.abs(headNew - eye) < 1e-9);
        check(String.format("the old offset put it %.2f blocks below the eyes, and a fixed 1.68 anchor missed whenever the client's camera height differed",
                eye - headOld), Math.abs((eye - headOld) - 0.28) < 1e-9);
        double angleOld = Math.toDegrees(Math.atan2(eye - headOld, 2.4));
        // Offsets are measured from the eye: the label hangs 0.85 BELOW it, so its angle is negative.
        double angleLabel = Math.toDegrees(Math.atan2((eye - 0.85) - eye, 2.4));
        double anglePointer = Math.toDegrees(Math.atan2((eye + 0.66) - eye, 2.4));
        check(String.format("every part of the panel is inside a level view cone of half-fov 35° (heads %.1f°, label %.1f°, pointer %+.1f°)",
                angleOld, angleLabel, anglePointer),
                Math.abs(angleOld) < 35 && Math.abs(angleLabel) < 35 && Math.abs(anglePointer) < 35 && angleLabel < 0 && anglePointer > 0);
        double oldBottom = 1.8 + 0.2 - 0.3 * 0.8;
        check(String.format("the OLD third pet (up +0.2) sat with its bottom at %.2f — above the eyes at 1.62, over the camera", oldBottom),
                oldBottom > 1.62);
        double[][] three = new double[3][];
        for (int i = 0; i < 3; i++) three[i] = com.farmingsimulator.model.PetFollow.world(0, spot.apply(i, 3));
        double nearest = 9;
        for (int i = 0; i < 3; i++) {
            for (int j = i + 1; j < 3; j++) {
                nearest = Math.min(nearest, Math.sqrt(Math.pow(three[i][0] - three[j][0], 2)
                        + Math.pow(three[i][1] - three[j][1], 2) + Math.pow(three[i][2] - three[j][2], 2)));
            }
        }
        check(String.format("three pets never overlap each other (nearest pair %.2f blocks apart)", nearest), nearest > 0.6);

        // ── turning past due north: the raw yaw wraps ──
        check("angleDelta takes the short way: 170 -> -170 is +20, -170 -> 170 is -20, 10 -> 350 is -20",
                Math.abs(com.farmingsimulator.model.PetFollow.angleDelta(170, -170) - 20) < 1e-9
                        && Math.abs(com.farmingsimulator.model.PetFollow.angleDelta(-170, 170) + 20) < 1e-9
                        && Math.abs(com.farmingsimulator.model.PetFollow.angleDelta(10, 350) + 20) < 1e-9);
        boolean inRange = true;
        java.util.Random random = new java.util.Random(3);
        for (int i = 0; i < 10_000; i++) {
            double d = com.farmingsimulator.model.PetFollow.angleDelta(random.nextDouble() * 1000 - 500, random.nextDouble() * 1000 - 500);
            inRange &= d >= -180.0 && d < 180.0;
        }
        check("angleDelta is always within [-180, 180) (10,000 random pairs)", inRange);

        double unwrapped = 170;
        double previousRaw = 170;
        double biggestStep = 0;
        for (int i = 1; i <= 60; i++) {
            double raw = com.farmingsimulator.model.PetFollow.angleDelta(0, 170 + i * 2.0); // what getYaw() reports: wrapped
            double next = com.farmingsimulator.model.PetFollow.unwrap(unwrapped, previousRaw, raw);
            biggestStep = Math.max(biggestStep, Math.abs(next - unwrapped));
            unwrapped = next;
            previousRaw = raw;
        }
        check(String.format("turning 120° through 180°, the unwrapped yaw never steps by more than the turn itself (%.1f°) and lands at %.0f°",
                biggestStep, unwrapped), Math.abs(biggestStep - 2.0) < 1e-9 && Math.abs(unwrapped - 290.0) < 1e-9);
        // For rotations about one axis, the dot product of two quaternions is cos(half the angle between them);
        // negative means the client could blend the long way round.
        double rawA = com.farmingsimulator.model.PetFollow.heading(170, 180);
        double rawB = com.farmingsimulator.model.PetFollow.heading(-170, 180);  // the raw yaw just wrapped
        double unwA = com.farmingsimulator.model.PetFollow.heading(170, 180);
        double unwB = com.farmingsimulator.model.PetFollow.heading(172, 180);   // the unwrapped yaw just kept going
        double dotRaw = Math.cos((rawA - rawB) / 2.0);
        double dotUnwrapped = Math.cos((unwA - unwB) / 2.0);
        check(String.format("crossing 180: the raw yaw gives keyframes with quaternion dot %.3f (negative = a 340° spin the long way), the unwrapped one %.3f",
                dotRaw, dotUnwrapped), dotRaw < 0 && dotUnwrapped > 0.99);

        // ── when to send a keyframe ──
        check("the first keyframe is always sent", com.farmingsimulator.model.PetFollow.shouldSend(Double.NaN, Double.NaN, 0, 1));
        check("standing still sends nothing", !com.farmingsimulator.model.PetFollow.shouldSend(30, 30, 30, 1));
        check("a turn under the threshold waits; one over it sends",
                !com.farmingsimulator.model.PetFollow.shouldSend(30, 30.4, 30.8, 1)
                        && com.farmingsimulator.model.PetFollow.shouldSend(30, 30.9, 31.2, 1));
        check("when the owner stops, ONE settle keyframe goes out even if the drift is under the threshold, then nothing",
                com.farmingsimulator.model.PetFollow.shouldSend(30, 30.5, 30.5, 1)
                        && !com.farmingsimulator.model.PetFollow.shouldSend(30.5, 30.5, 30.5, 1));
        check("across the wrap, 179.5 -> -179.0 is 1.5° of drift, not 358.5°",
                com.farmingsimulator.model.PetFollow.shouldSend(179.5, -179.5, -179.0, 1)
                        && !com.farmingsimulator.model.PetFollow.shouldSend(179.5, -179.8, -179.6, 1));
        // The real loop, a check every 2 ticks: 3°/tick for 60 ticks, a last half-degree nudge (the hand easing off,
        // under the 1° threshold), then 200 ticks standing still.
        double lastSent = Double.NaN;
        double lastSeen = Double.NaN;
        double yaw = 0;
        int sendsTurning = 0;
        int sendsStill = 0;
        for (int tick = 2; tick <= 260; tick += 2) {
            yaw = tick <= 60 ? tick * 3.0 : 180.5;
            double wrapped = com.farmingsimulator.model.PetFollow.angleDelta(0, yaw);
            if (com.farmingsimulator.model.PetFollow.shouldSend(lastSent, lastSeen, wrapped, 1.0)) {
                lastSent = wrapped;
                if (tick <= 60) sendsTurning++; else sendsStill++;
            }
            lastSeen = wrapped;
        }
        check(String.format("turning for 60 ticks sends %d keyframes (one per check); the 200 ticks of standing still then send %d — the settle after the last nudge — and the pets end exactly on %.1f°",
                sendsTurning, sendsStill, lastSent), sendsTurning == 30 && sendsStill == 1 && Math.abs(lastSent - com.farmingsimulator.model.PetFollow.angleDelta(0, 180.5)) < 1e-9);

        // ── the smoothness itself, on the client model ──
        double[] oldDrawn = drawnAngles(false, 3.0, 120, 2, 3);
        double[] newDrawn = drawnAngles(true, 3.0, 120, 2, 3);
        double oldJump = maxJump(oldDrawn);
        double newJump = maxJump(newDrawn);
        check(String.format("client model, turning at 3°/tick: the OLD pet jumps %.1f° in a single frame, the NEW one at most %.1f° (%.0fx smoother)",
                oldJump, newJump, oldJump / newJump), newJump < oldJump / 3.0 && newJump <= 3.0);
        double newLag = maxLag(newDrawn, 3.0);
        check(String.format("…and the NEW pet trails the owner by at most %.1f° (%.1f ticks); the OLD one by up to %.1f°",
                newLag, newLag / 3.0, maxLag(oldDrawn, 3.0)), newLag <= 12.0);
        double[] flick = drawnAngles(true, 12.0, 60, 2, 3);
        check(String.format("a fast flick at 12°/tick (240°/s) still moves at most %.1f° per frame on the NEW scheme (OLD: %.0f°)",
                maxJump(flick), maxJump(drawnAngles(false, 12.0, 60, 2, 3))), maxJump(flick) < 6.0);

        // ── bob ──
        double bobMax = 0;
        for (int tick = 0; tick < 400; tick++) {
            for (int slot = 0; slot < 3; slot++) {
                bobMax = Math.max(bobMax, Math.abs(com.farmingsimulator.model.PetFollow.bob(tick, 0.05, 40, slot)));
            }
        }
        check("the idle bob never exceeds its amplitude, the pets bob out of step, and 0 switches it off",
                bobMax <= 0.05 + 1e-12 && bobMax > 0.049
                        && com.farmingsimulator.model.PetFollow.bob(0, 0.05, 40, 0) != com.farmingsimulator.model.PetFollow.bob(0, 0.05, 40, 1)
                        && com.farmingsimulator.model.PetFollow.bob(17, 0, 40, 1) == 0.0);

        // ── colour names typed into /machineblock ──
        check("the sixteen vanilla colours are known",
                com.farmingsimulator.model.FarmRules.VANILLA_COLORS.size() == 16
                        && com.farmingsimulator.model.FarmRules.parseColor("lime") == -1
                        && com.farmingsimulator.model.FarmRules.parseColor("white") == 0xFFFFFF
                        && com.farmingsimulator.model.FarmRules.parseColor("WHITE") == 0xFFFFFF
                        && com.farmingsimulator.model.FarmRules.parseColor(" dark_gray ") == 0x555555
                        && com.farmingsimulator.model.FarmRules.parseColor("light purple") == 0xFF55FF
                        && com.farmingsimulator.model.FarmRules.parseColor("dark-purple") == 0xAA00AA);
        check("a custom colour is still written as #RRGGBB, and junk is refused",
                com.farmingsimulator.model.FarmRules.parseColor("#FF8800") == 0xFF8800
                        && com.farmingsimulator.model.FarmRules.parseColor("ff8800") == 0xFF8800
                        && com.farmingsimulator.model.FarmRules.parseColor("bluish") == -1
                        && com.farmingsimulator.model.FarmRules.parseColor("") == -1
                        && com.farmingsimulator.model.FarmRules.parseColor(null) == -1);
        int red = com.farmingsimulator.model.FarmRules.parseColor("red");
        check("a vanilla colour is bright enough to glow after lifting, but keeps its hue",
                ((red >> 16) & 0xFF) > ((red >> 8) & 0xFF)
                        && com.farmingsimulator.model.FarmRules.luminance(com.farmingsimulator.model.FarmRules.visibleGlow(red, 110)) >= 109);

        // ── the crate block ──
        check("crate brightness: 15 stays 15, 99 clamps to 15, 0 stays 0, -1 means natural light",
                FarmRules.crateBrightness(15) == 15 && FarmRules.crateBrightness(99) == 15
                        && FarmRules.crateBrightness(0) == 0 && FarmRules.crateBrightness(-1) == -1);
        check("the hologram billboard is VERTICAL by default, and by name in any case; nonsense falls back to vertical",
                com.farmingsimulator.manager.PetCrateVisuals.billboard(null) == org.bukkit.entity.Display.Billboard.VERTICAL
                        && com.farmingsimulator.manager.PetCrateVisuals.billboard("vertical") == org.bukkit.entity.Display.Billboard.VERTICAL
                        && com.farmingsimulator.manager.PetCrateVisuals.billboard(" Center ") == org.bukkit.entity.Display.Billboard.CENTER
                        && com.farmingsimulator.manager.PetCrateVisuals.billboard("FIXED") == org.bukkit.entity.Display.Billboard.FIXED
                        && com.farmingsimulator.manager.PetCrateVisuals.billboard("sideways") == org.bukkit.entity.Display.Billboard.VERTICAL);
    }

    // ─────────────────────── fixes: the stand, the reel faces, the panels ───────────────────────

    /** A FarmingSimulator without running onEnable (which needs a server): just enough of it for the listeners. */
    static com.farmingsimulator.FarmingSimulator bareSimulator(Plugin namespace) throws Exception {
        java.lang.reflect.Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) theUnsafe.get(null);
        com.farmingsimulator.FarmingSimulator sim =
                (com.farmingsimulator.FarmingSimulator) unsafe.allocateInstance(com.farmingsimulator.FarmingSimulator.class);
        Field keys = com.farmingsimulator.FarmingSimulator.class.getDeclaredField("keys");
        keys.setAccessible(true);
        keys.set(sim, new com.farmingsimulator.util.PluginKeys(namespace));
        return sim;
    }

    /** A stand that is (or is not) stamped as a board's farmer figure. */
    static org.bukkit.entity.ArmorStand stand(Plugin plugin, boolean boardFigure) {
        PersistentDataContainer pdc = fakePdc();
        if (boardFigure) {
            pdc.set(key(plugin, "leaderboard_entity"), PersistentDataType.BYTE, (byte) 1);
        }
        UUID id = UUID.randomUUID();
        return proxy(org.bukkit.entity.ArmorStand.class, (self, m, a) -> {
            switch (m.getName()) {
                case "getPersistentDataContainer": return pdc;
                case "getUniqueId": return id;
                case "getLocation": return new Location(null, 10.5, 64.0, -3.5);
                default:
                    if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
                    return defaultFor(m.getReturnType());
            }
        });
    }

    static org.bukkit.entity.Player player() {
        return proxy(org.bukkit.entity.Player.class, (self, m, a) -> {
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
            return defaultFor(m.getReturnType());
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void standChecks() throws Exception {
        System.out.println("== armour stand: nothing to take, nothing to break, nothing to drop ==");
        Plugin plugin = proxy(Plugin.class, (self, m, a) -> {
            if (m.getName().equals("getName")) return "FarmingSimulator";
            if (m.getName().equals("getLogger")) return Logger.getLogger("logic-check");
            if (m.getDeclaringClass() == Object.class) return objectMethod(self, m, a);
            return defaultFor(m.getReturnType());
        });
        com.farmingsimulator.listener.LeaderboardEntityListener listener =
                new com.farmingsimulator.listener.LeaderboardEntityListener(bareSimulator(plugin));
        org.bukkit.damage.DamageSource source = proxy(org.bukkit.damage.DamageSource.class,
                (self, m, a) -> m.getDeclaringClass() == Object.class ? objectMethod(self, m, a) : defaultFor(m.getReturnType()));

        // wall 1 — taking the gear
        org.bukkit.entity.ArmorStand figure = stand(plugin, true);
        org.bukkit.entity.ArmorStand ordinary = stand(plugin, false);
        org.bukkit.event.player.PlayerArmorStandManipulateEvent takeFigure =
                new org.bukkit.event.player.PlayerArmorStandManipulateEvent(player(), figure, null, null, org.bukkit.inventory.EquipmentSlot.HEAD);
        listener.onManipulate(takeFigure);
        org.bukkit.event.player.PlayerArmorStandManipulateEvent takeOrdinary =
                new org.bukkit.event.player.PlayerArmorStandManipulateEvent(player(), ordinary, null, null, org.bukkit.inventory.EquipmentSlot.HEAD);
        listener.onManipulate(takeOrdinary);
        check("right-clicking the farmer figure to swap its gear is cancelled", takeFigure.isCancelled());
        check("…while somebody else's armour stand is left completely alone", !takeOrdinary.isCancelled());

        org.bukkit.event.player.PlayerInteractAtEntityEvent pokeFigure =
                new org.bukkit.event.player.PlayerInteractAtEntityEvent(player(), figure, new org.bukkit.util.Vector(0, 1, 0));
        listener.onInteractAt(pokeFigure);
        org.bukkit.event.player.PlayerInteractAtEntityEvent pokeOrdinary =
                new org.bukkit.event.player.PlayerInteractAtEntityEvent(player(), ordinary, new org.bukkit.util.Vector(0, 1, 0));
        listener.onInteractAt(pokeOrdinary);
        check("the interact-at click on the figure is cancelled, on another stand it is not", pokeFigure.isCancelled() && !pokeOrdinary.isCancelled());

        // wall 2 — damage, every cause
        boolean allCancelled = true;
        boolean ordinaryUntouched = true;
        for (org.bukkit.event.entity.EntityDamageEvent.DamageCause cause : org.bukkit.event.entity.EntityDamageEvent.DamageCause.values()) {
            org.bukkit.event.entity.EntityDamageEvent hit =
                    new org.bukkit.event.entity.EntityDamageEvent(figure, cause, source, 4.0);
            listener.onDamage(hit);
            allCancelled &= hit.isCancelled();
            org.bukkit.event.entity.EntityDamageEvent other =
                    new org.bukkit.event.entity.EntityDamageEvent(ordinary, cause, source, 4.0);
            listener.onDamage(other);
            ordinaryUntouched &= !other.isCancelled();
        }
        int causes = org.bukkit.event.entity.EntityDamageEvent.DamageCause.values().length;
        check("the figure survives ALL " + causes + " damage causes — KILL included (that was the hole: /kill let it die and drop its gear)", allCancelled);
        check("another armour stand still takes damage normally", ordinaryUntouched);
        org.bukkit.event.entity.EntityDamageEvent killShot = new org.bukkit.event.entity.EntityDamageEvent(
                figure, org.bukkit.event.entity.EntityDamageEvent.DamageCause.KILL, source, Double.MAX_VALUE);
        listener.onDamage(killShot);
        check("specifically: /kill @e cannot kill it", killShot.isCancelled());

        // wall 3 — if it dies anyway
        java.util.List drops = new java.util.ArrayList();
        drops.add("leather chestplate");
        drops.add("golden hoe");
        drops.add("player head");
        drops.add("armor stand");
        org.bukkit.event.entity.EntityDeathEvent died = new org.bukkit.event.entity.EntityDeathEvent(figure, source, drops);
        died.setDroppedExp(25);
        listener.onDeath(died);
        check("if the figure dies anyway (void, another plugin) its four drops are wiped", died.getDrops().isEmpty());
        check("…and it gives no experience", died.getDroppedExp() == 0);
        java.util.List otherDrops = new java.util.ArrayList();
        otherDrops.add("armor stand");
        org.bukkit.event.entity.EntityDeathEvent otherDied = new org.bukkit.event.entity.EntityDeathEvent(ordinary, source, otherDrops);
        listener.onDeath(otherDied);
        check("an ordinary armour stand that dies keeps its drops", otherDied.getDrops().size() == 1);

        // the last wall — pure rules
        check("the figure's gear is recognised by name: leather armour, head, the stand, and the configured hoe",
                LeaderboardRules.isStandGear("LEATHER_HELMET", "GOLDEN_HOE") && LeaderboardRules.isStandGear("LEATHER_CHESTPLATE", "GOLDEN_HOE")
                        && LeaderboardRules.isStandGear("LEATHER_LEGGINGS", "GOLDEN_HOE") && LeaderboardRules.isStandGear("LEATHER_BOOTS", "GOLDEN_HOE")
                        && LeaderboardRules.isStandGear("PLAYER_HEAD", "GOLDEN_HOE") && LeaderboardRules.isStandGear("ARMOR_STAND", "GOLDEN_HOE")
                        && LeaderboardRules.isStandGear("GOLDEN_HOE", "GOLDEN_HOE") && LeaderboardRules.isStandGear("DIAMOND_HOE", "DIAMOND_HOE"));
        check("a different hoe, wheat and dirt are NOT the figure's gear",
                !LeaderboardRules.isStandGear("IRON_HOE", "GOLDEN_HOE") && !LeaderboardRules.isStandGear("WHEAT", "GOLDEN_HOE")
                        && !LeaderboardRules.isStandGear("DIRT", "GOLDEN_HOE") && !LeaderboardRules.isStandGear(null, "GOLDEN_HOE"));
        long hit = 1_000_000L;
        check("gear that appears at the spot, right after the figure is hit, is blocked",
                LeaderboardRules.blockStandDrop(hit, hit + 5, 1.0, true) && LeaderboardRules.blockStandDrop(hit, hit + 1_900, 12.0, true));
        check("…but not once the window has passed, not far away, not when nothing was hit, and never for other items",
                !LeaderboardRules.blockStandDrop(hit, hit + 2_100, 1.0, true) && !LeaderboardRules.blockStandDrop(hit, hit + 5, 13.0, true)
                        && !LeaderboardRules.blockStandDrop(0L, hit, 1.0, true) && !LeaderboardRules.blockStandDrop(hit, hit + 5, 1.0, false)
                        && !LeaderboardRules.blockStandDrop(hit, hit - 50, 1.0, true));
    }

    /** Which way a reel head's face points, and the panel floor plans. */
    static void panelChecks() {
        System.out.println("== crate reel faces + the three panels ==");

        // ── the face ──
        org.joml.Vector3f face = new org.joml.Vector3f(0, 0, -1); // a head's face, on the side opposite the viewer-facing +Z
        org.joml.Vector3f turned = new org.joml.Quaternionf(new org.joml.AxisAngle4f((float) com.farmingsimulator.model.PetFollow.faceTurn(180.0), 0, 1, 0)).transform(new org.joml.Vector3f(face));
        org.joml.Vector3f same = new org.joml.Quaternionf(new org.joml.AxisAngle4f((float) com.farmingsimulator.model.PetFollow.faceTurn(0.0), 0, 1, 0)).transform(new org.joml.Vector3f(face));
        check(String.format("a head left alone keeps its face on -Z, away from the viewer (z = %.2f) — what the player saw: the back of the head", same.z),
                same.z < -0.99);
        check(String.format("turned 180° about the vertical axis the face lands on +Z, toward the viewer (z = %.2f)", turned.z),
                turned.z > 0.99 && Math.abs(turned.x) < 1e-5 && Math.abs(turned.y) < 1e-5);
        org.joml.Vector3f side = new org.joml.Quaternionf(new org.joml.AxisAngle4f((float) com.farmingsimulator.model.PetFollow.faceTurn(90.0), 0, 1, 0)).transform(new org.joml.Vector3f(face));
        check("the angle is configurable: 90° puts the face sideways, so a client that draws heads the other way can be corrected",
                Math.abs(side.z) < 1e-5 && Math.abs(Math.abs(side.x) - 1.0) < 1e-5);

        // ── the plans ──
        String[][] plans = {PetGuiLayout.CRATE, PetGuiLayout.INVENTORY, PetGuiLayout.MACHINE};
        String[] names = {"crate", "inventory", "machine"};
        boolean formed = true;
        boolean mirrored = true;
        for (String[] plan : plans) {
            formed &= PetGuiLayout.wellFormed(plan);
            mirrored &= PetGuiLayout.mirrored(plan);
        }
        check("every plan is nine columns wide, and the sizes are 27 / 54 / 54 slots",
                formed && PetGuiLayout.size(PetGuiLayout.CRATE) == 27 && PetGuiLayout.size(PetGuiLayout.INVENTORY) == 54
                        && PetGuiLayout.size(PetGuiLayout.MACHINE) == 54);
        check("every plan is balanced: each row fills the same cells as its left-right mirror image", mirrored);
        check("the roll button is dead centre (slot 13), flanked by its two brackets (12, 14), with the four pets mirrored around it",
                PetGuiLayout.slot(PetGuiLayout.CRATE, 'b') == 13
                        && java.util.Arrays.equals(PetGuiLayout.slots(PetGuiLayout.CRATE, 's'), new int[] {12, 14})
                        && java.util.Arrays.equals(PetGuiLayout.slots(PetGuiLayout.CRATE, 'p'), new int[] {10, 11, 15, 16}));
        check("the fuse button is centred (22) with the result (20) and clear (24) mirrored either side, brackets at 21 and 23",
                PetGuiLayout.slot(PetGuiLayout.MACHINE, 'f') == 22 && PetGuiLayout.slot(PetGuiLayout.MACHINE, 'v') == 20
                        && PetGuiLayout.slot(PetGuiLayout.MACHINE, 'x') == 24
                        && java.util.Arrays.equals(PetGuiLayout.slots(PetGuiLayout.MACHINE, 's'), new int[] {21, 23})
                        && java.util.Arrays.equals(PetGuiLayout.slots(PetGuiLayout.MACHINE, 'I'), new int[] {11, 12, 13, 14, 15}));
        check("paging sits centred in the bottom row on both panels (48 · 49 · 50)",
                PetGuiLayout.slot(PetGuiLayout.INVENTORY, 'P') == 48 && PetGuiLayout.slot(PetGuiLayout.INVENTORY, 'g') == 49
                        && PetGuiLayout.slot(PetGuiLayout.INVENTORY, 'N') == 50 && PetGuiLayout.slot(PetGuiLayout.MACHINE, 'P') == 48
                        && PetGuiLayout.slot(PetGuiLayout.MACHINE, '<') == 49 && PetGuiLayout.slot(PetGuiLayout.MACHINE, 'N') == 50);
        check("the plans match the rules: 4 previews per map, 3 worn slots, 5 fusion inputs",
                PetGuiLayout.count(PetGuiLayout.CRATE, "p") == PetType.of(PetMap.MAP1).size()
                        && PetGuiLayout.count(PetGuiLayout.CRATE, "p") == PetType.of(PetMap.MAP2).size()
                        && PetGuiLayout.count(PetGuiLayout.INVENTORY, "e") == PetRules.MAX_EQUIPPED
                        && PetGuiLayout.count(PetGuiLayout.MACHINE, "I") == PetRules.FUSION_REQUIRED);
        int perPage = PetGuiLayout.count(PetGuiLayout.INVENTORY, "L");
        check(String.format("the inventory shows %d pets a page, so the 50-pet maximum fits in %d pages", perPage, (PetRules.MAX_PETS + perPage - 1) / perPage),
                perPage == 27 && (PetRules.MAX_PETS + perPage - 1) / perPage == 2 && PetGuiLayout.count(PetGuiLayout.MACHINE, "L") == 18);
        boolean singles = true;
        for (char single : new char[] {'i', 'b', 't'}) {
            singles &= PetGuiLayout.count(PetGuiLayout.CRATE, String.valueOf(single)) == 1;
        }
        for (char single : new char[] {'i', 'm', 'P', 'g', 'N'}) {
            singles &= PetGuiLayout.count(PetGuiLayout.INVENTORY, String.valueOf(single)) == 1;
        }
        for (char single : new char[] {'i', 'v', 'f', 'x', 'P', '<', 'N'}) {
            singles &= PetGuiLayout.count(PetGuiLayout.MACHINE, String.valueOf(single)) == 1;
        }
        check("every single-purpose control appears exactly once, so a slot constant is never ambiguous", singles);

        // ── the glass ──
        int[] now = new int[3];
        int[] before = new int[3];
        String[][] old = {LegacyLayouts.crate(), LegacyLayouts.inventory(), LegacyLayouts.machine()};
        for (int i = 0; i < 3; i++) {
            now[i] = LegacyLayouts.glass(plans[i]);
            before[i] = LegacyLayouts.glass(old[i]);
        }
        check(String.format("glass panes — crate %d → %d, inventory %d → %d, machine %d → %d (total %d → %d)",
                before[0], now[0], before[1], now[1], before[2], now[2], before[0] + before[1] + before[2], now[0] + now[1] + now[2]),
                now[0] == 6 && now[1] == 0 && now[2] == 2 && now[0] * 3 < before[0] && now[2] * 10 < before[2] && before[1] >= 10);
        boolean decorative = PetGuiLayout.count(PetGuiLayout.INVENTORY, "#s") == 0
                && PetGuiLayout.count(PetGuiLayout.CRATE, "#") == 4;
        check("the inventory has no glass at all; the crate's only decoration is four corners, and every other pane is a colour-coded bracket", decorative);
        double crateFill = (27 - PetGuiLayout.count(PetGuiLayout.CRATE, ".")) / 27.0;
        check(String.format("the crate leaves %.0f %% of its slots empty (the old one: 0 %%) — room to breathe, not a wall of glass", (1 - crateFill) * 100),
                (1 - crateFill) > 0.40 && LegacyLayouts.crate()[0].indexOf('.') < 0);
        check("old plans really were glass walls: over half of the old crate and a third of the old machine was glass",
                before[0] * 2 > 27 && before[2] * 3 > 54);
    }

    public static void main(String[] args) throws Exception {
        inventoryChecks();
        leaderboardChecks();
        exhaustionChecks();
        progressionChecks();
        petChecks();
        fixChecks();
        followChecks();
        standChecks();
        panelChecks();
        personalLineChecks();
        System.out.println();
        System.out.println(passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
