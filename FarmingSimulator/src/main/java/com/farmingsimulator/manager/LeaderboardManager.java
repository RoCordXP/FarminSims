package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.hook.LeaderboardPlaceholderResolver;
import com.farmingsimulator.model.FarmRules;
import com.farmingsimulator.model.LeaderboardRules;
import com.farmingsimulator.model.LeaderboardType;
import com.farmingsimulator.model.PlayerProfile;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.farmingsimulator.leaderboard.LeaderboardSource;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Data half of the leaderboard: rankings, PlaceholderAPI reads, player-position
 * lookups and skin cache — all feeding the <b>FarmingLib</b> engine that owns
 * rendering, animation, buttons and placement persistence.
 *
 * <p>Why the split: every historical leaderboard stall came from the animation
 * loop and entity churn, so those now live in the library's keyframe-scheduled
 * {@code LeaderboardEngine}. This class keeps only what is genuinely
 * host-specific — profiles, Vault and PlaceholderAPI — behind
 * {@link LeaderboardSource}.</p>
 */
public class LeaderboardManager implements LeaderboardSource {

    /** Persistent placement view for admin commands. */
    public record BoardData(String id, String world, double x, double y, double z,
                            float yaw, float pitch) {
        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        public String pretty() {
            return world + " @ " + (int) x + ", " + (int) y + ", " + (int) z;
        }
    }

    private record Ranking(List<com.farmingsimulator.manager.LeaderboardManager.Entry> entries,
                           Map<UUID, Integer> ranks) {
    }

    private record Entry(UUID uuid, String name, double raw, String formatted) {
    }

    private final FarmingSimulator plugin;
    private final LeaderboardConfig config;
    private final LeaderboardPlaceholderResolver placeholders;
    private final com.farminglib.leaderboard.LeaderboardEngine engine;
    /** Concurrent: the global thread rebuilds these while boards read them on region threads. */
    private final Map<LeaderboardType, Ranking> rankings = new java.util.concurrent.ConcurrentHashMap<>();
    private TaskHandle dataRefresh;
    /** Epoch ms of the last ranking rebuild — throttles the on-demand pushes. */
    private volatile long lastRefreshAt;
    private volatile long refreshCount;
    private static final long CONTENT_REFRESH_MIN_MS = 3_000L;
    /**
     * Vault balances are the only expensive value: calling
     * {@code getBalance} for every profile on every refresh hammers the economy
     * provider. Recomputed once per six refreshes (60 s) and reused between.
     */
    private final Map<UUID, Double> moneyCache = new HashMap<>();
    private int refreshCycle;
    /** Boards killed externally (killall/kill) — self-healing sweeper skips these. */
    private final java.util.Map<String, Long> externallyKilled = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Long> lastSpawnTimes = new java.util.concurrent.ConcurrentHashMap<>();
    /** Grace period: if the admin re-spawns within 60s, treat as intentional. */
    private static final long KILL_GRACE_MS = 60_000L;

    public LeaderboardManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.config = new LeaderboardConfig(plugin);
        this.placeholders = new LeaderboardPlaceholderResolver(plugin);
        // The engine loads/saves placements from the same historical file, so an
        // existing leaderboards.json keeps working after the split.
        this.engine = new com.farminglib.leaderboard.LeaderboardEngine(
                plugin, plugin.getSched(), config,
                new File(plugin.getDataFolder().toPath().toFile(), "leaderboards.json"));
        this.engine.setSource(this);
        for (LeaderboardType type : LeaderboardType.values()) {
            rankings.put(type, new Ranking(List.of(), Map.of()));
        }
    }

    // ─── Admin-facing API (unchanged for commands/listeners) ───

    /** Kept for call-site compatibility; the engine loads placements itself. */
    public void load() {
        // no-op: LeaderboardEngine's constructor already read leaderboards.json
    }

    public List<BoardData> boards() {
        List<BoardData> out = new ArrayList<>();
        for (com.farminglib.leaderboard.LeaderboardEngine.Placement p : engine.boards()) {
            out.add(toBoardData(p));
        }
        return out;
    }

    public boolean hasBoard(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        return engine.boards().stream().anyMatch(p -> p.id().equals(key));
    }

    public BoardData addBoard(String requestedId, Location location) {
        String id;
        if (requestedId == null || requestedId.isBlank()) {
            id = nextNumericId();
        } else {
            String cleaned = requestedId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
            id = cleaned.isBlank() ? nextNumericId() : cleaned;
        }
        lastSpawnTimes.put(id, System.currentTimeMillis());
        externallyKilled.remove(id);
        com.farminglib.leaderboard.LeaderboardEngine.Placement placement =
                engine.spawn(id, location, location.getYaw());
        return toBoardData(placement);
    }

    public boolean removeBoard(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        externallyKilled.remove(key);
        lastSpawnTimes.remove(key);
        return engine.remove(id);
    }

    public int clearBoards() {
        externallyKilled.clear();
        lastSpawnTimes.clear();
        return engine.clear();
    }

    public boolean isButton(Entity entity) {
        return engine.isButton(entity);
    }

    /**
     * Called when a leaderboard entity disappears ({@code /killall entities},
     * {@code /kill @e}, {@code /kill @e[type=...]} …).
     *
     * <p>It only <b>records</b> the event for diagnostics ({@code /farmmem}).
     * The board is deliberately <b>not</b> retired here: the library's 0.5 s
     * sweep notices the dead entities and rebuilds the board from its placement
     * within a second, so a cleanup command can never cost a leaderboard its
     * board. Only {@link #removeBoard(String)} — {@code /farmlb remove} —
     * deletes the placement, and that is what makes a removal permanent.</p>
     */
    public void markExternallyKilled(UUID entityUuid) {
        String boardId = engine.findBoardIdByEntity(entityUuid);
        if (boardId == null) {
            return;
        }
        externallyKilled.put(boardId, System.currentTimeMillis());
    }

    /**
     * Removes leaderboard entities that no live board owns — stacked duplicates
     * and copies saved to disk by an older build. Fed with each chunk's entities
     * as they load, so a stray copy is gone the moment it comes back.
     *
     * @return how many entities were removed
     */
    public int purgeOrphans(java.util.Collection<? extends Entity> entities) {
        return engine.purgeOrphans(entities);
    }

    /** True when this entity is the farmer figure of a live board. */
    public boolean isNpc(UUID entityId) {
        return engine.isNpc(entityId);
    }

    /** What the farmer figure holds (config {@code npc.hand-item}), so its drops can be recognised. */
    public String standHandItem() {
        return config.text("npc.hand-item", "GOLDEN_HOE").trim().toUpperCase(Locale.ROOT);
    }

    // ─── Pressing the category buttons ───

    private final Map<UUID, Long> clickGate = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The category button the player is aiming at, up to {@code button.reach} blocks away
     * (default 8) — or {@code null}.
     *
     * <p>A survival player can only touch an entity within 3 blocks, and the top buttons hang
     * 3–4 blocks up and 3.5 to the side, so they could never be pressed. This ray is cast from
     * the click itself, stops at the first solid block (no clicking through walls) and only
     * runs when a board is nearby.</p>
     */
    public Entity buttonInReach(Player player) {
        double reach = Math.max(3.0D, config.number("button.reach", 8.0D));
        Location eye = player.getEyeLocation();
        World world = eye.getWorld();
        if (world == null || !engine.hasBoardNear(eye, reach + 8.0D)) {
            return null;
        }
        RayTraceResult hit = world.rayTrace(eye, eye.getDirection(), reach, FluidCollisionMode.NEVER,
                true, 0.12D, engine::isButton);
        return hit == null ? null : hit.getHitEntity();
    }

    /**
     * Presses a button for a player. A single physical click can arrive as an entity event, as a
     * second one for the other hand and as an air-click; the gate lets exactly one of them act.
     *
     * @return true when the category actually switched
     */
    public boolean click(Player player, Entity button) {
        long now = System.currentTimeMillis();
        long gap = Math.max(50L, (long) config.number("button.click-gap-ms", 250.0D));
        Long last = clickGate.get(player.getUniqueId());
        if (!FarmRules.clickAllowed(now, last == null ? 0L : last, gap)) {
            return false;
        }
        if (clickGate.size() > 512) {
            clickGate.clear();
        }
        clickGate.put(player.getUniqueId(), now);
        return engine.select(button);
    }

    public void forgetClicks(UUID id) {
        clickGate.remove(id);
    }

    /** What {@code /farmlb debug} prints: is the data moving, and what does each top hold? */
    public List<String> debugLines(UUID viewer) {
        List<String> out = new ArrayList<>();
        long age = lastRefreshAt == 0L ? -1L : (System.currentTimeMillis() - lastRefreshAt) / 1000L;
        out.add("boards running=" + engine.isRunning() + " · refreshes=" + refreshCount + " · last refresh "
                + (age < 0 ? "never" : age + "s ago") + " · farmers=" + plugin.getSkillManager().profiles().size());
        for (LeaderboardType type : LeaderboardType.values()) {
            Ranking ranking = rankings.getOrDefault(type, new Ranking(List.of(), Map.of()));
            Entry top = ranking.entries().isEmpty() ? null : ranking.entries().get(0);
            Integer mine = viewer == null ? null : ranking.ranks().get(viewer);
            out.add(type.key() + ": " + ranking.entries().size() + " ranked · top "
                    + (top == null ? "-" : top.name() + " " + top.formatted())
                    + " · you " + (mine == null ? "unranked" : "#" + mine));
        }
        return out;
    }

    /** Diagnostics for /farmmem. */
    public int externallyKilledCount() {
        return externallyKilled.size();
    }

    public boolean wasExternallyKilled(String boardId) {
        Long killed = externallyKilled.get(boardId);
        return killed != null && System.currentTimeMillis() - killed < KILL_GRACE_MS;
    }

    public boolean next(Entity buttonEntity) {
        return engine.select(buttonEntity);
    }

    public boolean start() {
        if (dataRefresh == null) {
            dataRefresh = plugin.getSched().runGlobalFixedRate(
                    plugin, this::refreshRankings,
                    config.refreshTicks(), config.refreshTicks());
        }
        // Populate before the boards come up: the first render must not show an
        // empty top for a full refresh period (it used to be blank for ~10 s).
        refreshRankings();
        return engine.start();
    }

    public boolean stop() {
        // A stopped board has no reader — keep rankings (and their Vault
        // queries) from refreshing every 10 seconds for nothing.
        cancel(dataRefresh);
        dataRefresh = null;
        return engine.stop();
    }

    public boolean isRunning() {
        return engine.isRunning();
    }

    public void reload() {
        config.reload();
        plugin.getSched().runGlobal(plugin, this::refreshRankings);
        engine.reload();
    }

    public void shutdown() {
        cancel(dataRefresh);
        dataRefresh = null;
        engine.shutdown();
    }

    private String nextNumericId() {
        int index = 1;
        while (hasBoard(String.valueOf(index))) {
            index++;
        }
        return String.valueOf(index);
    }

    private static BoardData toBoardData(com.farminglib.leaderboard.LeaderboardEngine.Placement p) {
        return new BoardData(p.id(), p.world(), p.x(), p.y(), p.z(), p.yaw(), 0.0F);
    }

    private void cancel(TaskHandle handle) {
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
            }
        }
    }

    // ─── Ranking data (host side: profiles + Vault + PlaceholderAPI) ───

    /**
     * Rebuilds all six ranking caches and pushes them to the boards.
     * Must run on the global region thread.
     *
     * <p>All six tops are rebuilt on every pass, and each one is isolated: a
     * player whose PlaceholderAPI value will not parse, or a Vault hiccup, can
     * only cost <i>that</i> category its update — the other five keep turning.
     * Previously one exception escaping the loop killed the repeating task, and
     * every top on the board froze on whatever it was showing.</p>
     *
     * <p>The boards are re-rendered as soon as the data is in, so a top never
     * has to wait for the next animation cycle to show new numbers.</p>
     */
    public void refreshRankings() {
        try {
            List<PlayerProfile> profiles = plugin.getSkillManager().profiles();
            // Money is the only value worth debouncing; everything else is an
            // atomic/volatile read and costs nothing.
            boolean refreshMoney = (refreshCycle++ % Math.max(1,
                    plugin.getConfig().getInt("leaderboard.money-refresh-cycles", 6))) == 0;
            if (refreshMoney) {
                moneyCache.clear();
            }
            for (LeaderboardType type : LeaderboardType.values()) {
                try {
                    rankings.put(type, buildRanking(type, profiles));
                } catch (Throwable perType) {
                    plugin.getLogger().log(java.util.logging.Level.WARNING,
                            "Leaderboard top '" + type.key() + "' failed to refresh — keeping the previous one",
                            perType);
                }
            }
        } catch (Throwable all) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Leaderboard refresh failed", all);
        } finally {
            lastRefreshAt = System.currentTimeMillis();
            refreshCount++;
            try {
                engine.refreshContent();
            } catch (Throwable ignored) {
                // a board that cannot render must never break the data loop
            }
        }
    }

    /** Builds one category's ranking. Any failure stays inside that category. */
    private Ranking buildRanking(LeaderboardType type, List<PlayerProfile> profiles) {
        String valueTemplate = config.valuePlaceholder(type);
        String displayTemplate = config.displayPlaceholder(type);
        // This plugin's own placeholders mirror numbers the profile already holds — reading the
        // profile directly is the same answer, without a PlaceholderAPI reflection call per farmer.
        boolean ownValue = LeaderboardRules.ownPlaceholder(valueTemplate);
        boolean ownDisplay = LeaderboardRules.ownPlaceholder(displayTemplate);

        List<Entry> rows = new ArrayList<>();
        for (PlayerProfile profile : profiles) {
            Double resolved = ownValue ? null : placeholders.numeric(profile.uuid(), valueTemplate);
            // A custom placeholder for playtime reports SECONDS; the ranking works in milliseconds.
            // Feeding seconds to the millisecond formatter is what froze the playtime top at "0m".
            double value = LeaderboardRules.rankValue(resolved, type == LeaderboardType.PLAYTIME,
                    resolved == null ? value(type, profile) : 0.0D);
            if (value <= 0.0D) {
                continue;
            }
            String display = ownDisplay ? null : placeholders.resolve(profile.uuid(), displayTemplate);
            if (display == null) {
                display = format(type, value);
            }
            rows.add(new Entry(profile.uuid(), profile.lastKnownName(), value, display));
        }
        rows.sort(Comparator.comparingDouble(Entry::raw).reversed()
                .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));

        Map<UUID, Integer> ranks = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            ranks.put(rows.get(i).uuid(), i + 1);
        }
        return new Ranking(List.copyOf(rows), Map.copyOf(ranks));
    }

    /**
     * A top just changed in-game — a harvest, a sale. Rebuilds and re-renders
     * straight away instead of waiting for the periodic refresh, throttled so
     * a player holding the click cannot queue a rebuild per item.
     *
     * <p>Scheduled onto the global thread, because that is where the ranking
     * rebuild is allowed to run.</p>
     */
    public void contentChanged() {
        if (System.currentTimeMillis() - lastRefreshAt < CONTENT_REFRESH_MIN_MS) {
            return;
        }
        lastRefreshAt = System.currentTimeMillis(); // claim the slot before scheduling
        plugin.getSched().runGlobal(plugin, this::refreshRankings);
    }

    private double value(LeaderboardType type, PlayerProfile profile) {
        return switch (type) {
            case MINED -> profile.blocksMined();
            case FARMCOIN -> profile.coins();
            case MONEY -> {
                if (!plugin.getVaultHook().isActive()) {
                    yield 0.0D;
                }
                Double cached = moneyCache.get(profile.uuid());
                if (cached != null) {
                    yield cached;
                }
                double balance = plugin.getVaultHook().balance(Bukkit.getOfflinePlayer(profile.uuid()));
                moneyCache.put(profile.uuid(), balance);
                yield balance;
            }
            case KILLS -> profile.kills();
            case DEATHS -> profile.deaths();
            case PLAYTIME -> plugin.getPlayerStatsManager().playtime(profile.uuid());
        };
    }

    private String format(LeaderboardType type, double value) {
        if (type == LeaderboardType.MONEY) {
            return plugin.getVaultHook().isActive()
                    ? plugin.getVaultHook().format(value)
                    : "N/A";
        }
        if (type == LeaderboardType.PLAYTIME) {
            return LeaderboardRules.playtime((long) value); // value is milliseconds
        }
        return String.valueOf((long) value);
    }

    private Ranking ranking(String categoryKey) {
        LeaderboardType type = LeaderboardType.fromKey(categoryKey).orElse(LeaderboardType.MINED);
        return rankings.getOrDefault(type, new Ranking(List.of(), Map.of()));
    }

    private LeaderboardType typeOf(String categoryKey) {
        return LeaderboardType.fromKey(categoryKey).orElse(LeaderboardType.MINED);
    }

    // ─── LeaderboardSource implementation ───

    @Override
    public List<String> categories() {
        List<String> keys = new ArrayList<>();
        for (LeaderboardType type : LeaderboardType.values()) {
            keys.add(type.key());
        }
        return keys;
    }

    @Override
    public String title(String category) {
        return config.title(typeOf(category));
    }

    @Override
    public String unit(String category) {
        return config.unit(typeOf(category));
    }

    @Override
    public Material icon(String category) {
        return typeOf(category).icon();
    }

    @Override
    public List<Row> rows(String category, int limit) {
        List<Entry> source = ranking(category).entries();
        List<Row> rows = new ArrayList<>(Math.min(limit, source.size()));
        for (int i = 0; i < source.size() && rows.size() < limit; i++) {
            Entry entry = source.get(i);
            // Only the NPC avatar ever needs a skin, and only for rank #1 —
            // this keeps head lookups at one cached item instead of thousands.
            ItemStack head = i == 0
                    ? plugin.getPlayerStatsManager().cachedHead(entry.uuid())
                    : null;
            rows.add(new Row(entry.name(), entry.formatted(), head));
        }
        return rows;
    }

    @Override
    public Personal personal(String category, UUID viewer) {
        Ranking ranking = ranking(category);
        Integer rank = ranking.ranks().get(viewer);
        if (rank == null || rank < 1 || rank > ranking.entries().size()) {
            return null;
        }
        Entry entry = ranking.entries().get(rank - 1);
        return new Personal(rank, entry.name(), entry.formatted());
    }

    @Override
    public UUID nearestViewer(String world, double x, double y, double z, double radius) {
        double radiusSquared = radius * radius;
        UUID nearest = null;
        double best = radiusSquared;
        for (PlayerStatsManager.PlayerPosition position
                : plugin.getPlayerStatsManager().positions()) {
            double distance = position.distanceSquared(world, x, y, z);
            if (distance <= best) {
                best = distance;
                nearest = position.uuid();
            }
        }
        return nearest;
    }

    @Override
    public ItemStack head(UUID player) {
        return plugin.getPlayerStatsManager().cachedHead(player);
    }
}
