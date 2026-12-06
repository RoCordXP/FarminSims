package com.farminglib.leaderboard;

import com.farminglib.core.SchedulerAdapter;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Animated hologram leaderboard engine.
 *
 * <h3>Why the animation is keyframe-chained (the lag fix)</h3>
 * <p>The previous design ran a repeating task <b>every tick for the whole
 * cycle</b> (~200 ticks), re-reading config paths (which allocate on every
 * lookup) and pushing metadata packets continuously. This engine instead
 * schedules a <b>chain of one-shot tasks</b>:</p>
 *
 * <pre>
 * t=0        install next category, snap content invisible at the left
 * t=1        send the enter transform ONCE (client interpolates 30 ticks)
 * t=1..30    short alpha fade task (period 3), cancels itself at 255
 * t=170      send the exit transform ONCE
 * t=170..200 short fade-out task, cancels itself at 0
 * t=200      chain restarts for the next category
 * </pre>
 *
 * <p>During the seven-second hold the engine does <b>nothing at all</b> — no
 * task, no config reads, no packets. All layout values are snapshotted into an
 * immutable record when the board starts or reloads, so even the fade windows
 * never touch YAML.</p>
 */
public class LeaderboardEngine {

    /** Persistent placement. */
    public record Placement(String id, String world, double x, double y, double z, float yaw) {
        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, 0.0F);
        }

        public String pretty() {
            return world + " @ " + (int) x + ", " + (int) y + ", " + (int) z;
        }
    }

    /** Immutable layout snapshot — read once, never per tick. */
    private record Anim(int enter, int hold, int exit, int fadeStep,
                        double slide, double titleStart, double npcStart,
                        float titleScale, float bodyScale, float personalScale, float npcScale) {
        /** Total cycle length in ticks, for heartbeat staleness checks. */
        long cycleMs() {
            return (enter + hold + exit) * 50L;
        }
    }

    private record ButtonRef(LiveBoard board, String category) { }

    private static final class LiveBoard {
        final Placement placement;
        final TextDisplay title;
        final List<TextDisplay> rows;
        final TextDisplay personal;
        final ArmorStand npc;
        final TextDisplay npcName;
        final List<ItemDisplay> buttons;
        final List<Interaction> hitboxes;
        volatile String category;
        volatile TaskHandle animation;
        volatile int lastAlpha = -1;
        /**
         * Cycle generation: every pending chain/fade captures it at schedule
         * time; a bump (manual switch / destroy) retires stale tasks so the
         * previous cycle can never fight the new one — the flicker bug.
         */
        volatile int generation;
        /** Epoch ms of the last cycle start — the sweeper uses it as a heartbeat. */
        volatile long lastCycleStartMs;
        /**
         * Epoch ms of the last content render. The host pushes renders when the
         * rankings change, but playtime ticks every second and a missed push
         * would leave the board stale — so the board also re-reads the source
         * on its own timer.
         */
        volatile long lastContentMs;
        /**
         * Unique per build. Stamped into every entity's PDC so a copy that does
         * not carry the CURRENT instance — a duplicate, or a persisted leftover
         * from an older build — can be recognised and removed.
         */
        volatile String instance;

        /** True only while EVERY entity of the board is still alive in the world. */
        boolean intact() {
            for (Entity entity : entities()) {
                if (!entity.isValid()) {
                    return false;
                }
            }
            return true;
        }

        LiveBoard(Placement placement, TextDisplay title, List<TextDisplay> rows,
                  TextDisplay personal, ArmorStand npc, TextDisplay npcName,
                  List<ItemDisplay> buttons, List<Interaction> hitboxes) {
            this.placement = placement;
            this.title = title;
            this.rows = rows;
            this.personal = personal;
            this.npc = npc;
            this.npcName = npcName;
            this.buttons = buttons;
            this.hitboxes = hitboxes;
        }

        List<Entity> entities() {
            List<Entity> all = new ArrayList<>(8 + buttons.size() + hitboxes.size());
            all.add(title);
            all.addAll(rows);
            all.add(personal);
            all.add(npc);
            all.add(npcName);
            all.addAll(buttons);
            all.addAll(hitboxes);
            return all;
        }
    }

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final Plugin plugin;
    private final SchedulerAdapter sched;
    private final BoardConfig config;
    private final File placementFile;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private volatile LeaderboardSource source;
    private final Map<String, Placement> placements = new ConcurrentHashMap<>();
    private final Map<String, LiveBoard> live = new ConcurrentHashMap<>();
    private final Map<UUID, ButtonRef> buttonIndex = new ConcurrentHashMap<>();
    private volatile boolean running;
    private volatile Anim anim;
    private TaskHandle dataSweep;
    /** Epoch ms of the last heartbeat re-arm, per board — keeps the sweep from thrashing. */
    private final Map<String, Long> lastArmedAt = new ConcurrentHashMap<>();
    /** Epoch ms of the last duplicate scan, per board. */
    private final Map<String, Long> lastVerifiedAt = new ConcurrentHashMap<>();
    /** Instances that are mid-build: their half-registered entities must never be purged. */
    private final Set<String> spawning = ConcurrentHashMap.newKeySet();

    /** Legacy marker (BYTE) — present on every board entity, kept for older tooling. */
    private final NamespacedKey markerKey;
    /** Which board an entity belongs to (STRING = placement id). */
    private final NamespacedKey boardKey;
    /** Which build of that board spawned it (STRING = random id per spawn). */
    private final NamespacedKey instanceKey;

    /** Identity stamped onto every entity of one build. */
    private record Stamp(String boardId, String instance) { }
    private final java.util.concurrent.atomic.AtomicInteger categoryCursor =
            new java.util.concurrent.atomic.AtomicInteger();

    public LeaderboardEngine(Plugin plugin, SchedulerAdapter sched,
                             BoardConfig config, File placementFile) {
        this.plugin = plugin;
        this.sched = sched;
        this.config = config;
        this.placementFile = placementFile;
        this.markerKey = new NamespacedKey(plugin, "leaderboard_entity");
        this.boardKey = new NamespacedKey(plugin, "leaderboard_board");
        this.instanceKey = new NamespacedKey(plugin, "leaderboard_instance");
        load();
    }

    public void setSource(LeaderboardSource source) {
        this.source = source;
    }

    private LeaderboardSource src() {
        LeaderboardSource current = source;
        if (current == null) {
            throw new IllegalStateException("LeaderboardEngine has no LeaderboardSource set");
        }
        return current;
    }

    // ─── Layout snapshot ───

    private Anim snapshot() {
        return new Anim(
                Math.max(8, config.integer("animation.enter-ticks", 30)),
                Math.max(20, config.integer("animation.hold-ticks", 140)),
                Math.max(8, config.integer("animation.exit-ticks", 30)),
                Math.max(1, config.integer("animation.fade-step-ticks", 2)),
                config.number("animation.content-enter-distance", 1.35D),
                config.number("animation.title-start-scale", 0.55D),
                config.number("animation.npc-name-start-scale", 0.55D),
                (float) config.number("display.title-scale", 1.5D),
                (float) config.number("display.body-scale", 1.0D),
                (float) config.number("display.personal-scale", 0.9D),
                (float) config.number("display.npc-name-scale", 0.9D));
    }

    // ─── Public API ───

    public List<Placement> boards() {
        return new ArrayList<>(placements.values());
    }

    public boolean isRunning() {
        return running;
    }

    /** Adds (or replaces) the placement and brings the board up. */
    public Placement spawn(String id, Location location, float yaw) {
        Placement previous = placements.remove(id);
        if (previous != null) {
            kill(previous);
        }
        Placement placement = new Placement(id, location.getWorld().getName(),
                location.getX(), location.getY(), location.getZ(), yaw);
        placements.put(id, placement);
        save();
        if (running) {
            bringUp(placement);
        } else {
            start();
        }
        return placement;
    }

    public boolean remove(String id) {
        Placement removed = placements.remove(id);
        if (removed == null) {
            return false;
        }
        kill(removed);
        save();
        return true;
    }

    public int clear() {
        int count = placements.size();
        for (String id : new ArrayList<>(placements.keySet())) {
            remove(id);
        }
        return count;
    }

    /** Starts visuals + the 0.5s self-healing sweep. @return false when already running. */
    public synchronized boolean start() {
        if (running) {
            return false;
        }
        running = true;
        anim = snapshot();
        for (Placement placement : placements.values()) {
            bringUp(placement);
        }
        // Self-healing: killall / restart removes the displays but never the
        // saved placement — bring them back within half a second.
        cancel(dataSweep);
        dataSweep = sched.runGlobalFixedRate(plugin, this::respawnMissing, 10L, 10L);
        return true;
    }

    public synchronized boolean stop() {
        if (!running) {
            return false;
        }
        running = false;
        cancel(dataSweep);
        dataSweep = null;
        for (LiveBoard board : new ArrayList<>(live.values())) {
            destroy(board);
        }
        live.clear();
        buttonIndex.clear();
        return true;
    }

    /** Re-reads layout config and refreshes the contents of every live board. */
    public void reload() {
        anim = snapshot();
        for (LiveBoard board : live.values()) {
            Location at = board.placement.location();
            if (at != null) {
                sched.runAt(plugin, at, () -> updateContent(board));
            }
        }
    }

    /** True when {@code entityId} is the farmer figure of a live board — a check that needs no stamp on the entity. */
    public boolean isNpc(UUID entityId) {
        if (entityId == null) {
            return false;
        }
        for (LiveBoard board : live.values()) {
            if (board.npc != null && entityId.equals(board.npc.getUniqueId())) {
                return true;
            }
        }
        return false;
    }

    /** True when a board stands within {@code radius} blocks of {@code at} — a cheap gate before any ray is cast. */
    public boolean hasBoardNear(Location at, double radius) {
        if (at == null || at.getWorld() == null || placements.isEmpty()) {
            return false;
        }
        String world = at.getWorld().getName();
        double limit = radius * radius;
        for (Placement placement : placements.values()) {
            if (!placement.world().equals(world)) {
                continue;
            }
            double dx = placement.x() - at.getX();
            double dy = placement.y() - at.getY();
            double dz = placement.z() - at.getZ();
            if (dx * dx + dy * dy + dz * dz <= limit) {
                return true;
            }
        }
        return false;
    }

    public boolean isButton(Entity entity) {
        return entity != null && buttonIndex.containsKey(entity.getUniqueId());
    }

    /** Switches the board to the category its button belongs to. */
    public boolean select(Entity buttonEntity) {
        ButtonRef ref = buttonIndex.get(buttonEntity.getUniqueId());
        if (ref == null || !running) {
            return false;
        }
        LiveBoard board = ref.board();
        if (ref.category().equals(board.category)) {
            return true;
        }
        board.category = ref.category();
        // Retire every pending step of the old cycle (generation bump), then run
        // a fresh cycle with a SHORT entrance so the click reacts immediately
        // instead of waiting out the old chain — up to seven seconds of nothing.
        board.generation++;
        Location at = board.placement.location();
        if (at != null) {
            sched.runAt(plugin, at, () -> runCycle(board, 16));
        }
        return true;
    }

    public void shutdown() {
        stop();
        save();
    }

    // ─── Self-healing ───

    /**
     * Self-healing sweep (every 0.5 s). Two duties, both cheap:
     *
     * <ul>
     *   <li><b>Alive board, silent chain</b> — a chunk/world unload cancels every
     *       scheduled step, so the heartbeat is re-armed (one re-arm per board
     *       per five seconds, never more).</li>
     *   <li><b>Dead or missing board</b> — {@code /killall}, {@code /kill @e} or a
     *       crash removes the entities while the <i>placement</i> survives in
     *       {@code leaderboards.json}. The board is rebuilt, so a cleanup command
     *       can never cost you a leaderboard; only {@code /farmlb remove} deletes
     *       the placement, which is what makes a removal permanent.</li>
     * </ul>
     *
     * <p>It never force-loads a chunk: {@code world.spawn} on an unloaded chunk
     * would load it from disk on the main thread — that was the continuous FPS
     * drop when players crossed into a world without a board. Skipped boards are
     * retried on the next sweep, so they come up the moment the chunk is loaded.</p>
     */
    private void respawnMissing() {
        if (!running) {
            return;
        }
        long now = System.currentTimeMillis();
        long staleAfter = Math.max(4_000L,
                (anim != null ? anim.cycleMs() : 10_000L) + 3_000L);
        long autoRefreshMs = Math.max(20, config.integer("content.auto-refresh-ticks", 100)) * 50L;

        for (Placement placement : new ArrayList<>(placements.values())) {
            String id = placement.id();
            LiveBoard board = live.get(id);
            Long armed = lastArmedAt.get(id);

            // `intact()` — not just the title: a partial kill (say only the armour
            // stand) must be repaired too, otherwise the board limps on half-built.
            if (board != null && board.intact()) {
                Location at = placement.location();
                if (at == null || at.getWorld() == null) {
                    continue;
                }
                // ── duty 1: healthy board whose chain went silent
                if (board.lastCycleStartMs > 0L
                        && now - board.lastCycleStartMs > staleAfter
                        && (armed == null || now - armed >= 5_000L)) {
                    lastArmedAt.put(id, now);
                    sched.runAt(plugin, at, () -> {
                        if (running && board.title.isValid()) {
                            runCycle(board);
                        }
                    });
                }

                // ── duty 1c: content freshness. Playtime advances every second and
                // the host's push can be missed or throttled, which is how a top
                // ended up never moving again. The board therefore re-reads the
                // source on its own timer; setText() skips unchanged lines, so an
                // idle board costs a handful of comparisons per render.
                if (now - board.lastContentMs >= autoRefreshMs) {
                    board.lastContentMs = now; // claim the slot before scheduling
                    sched.runAt(plugin, at, () -> {
                        if (running && live.get(id) == board && board.intact()) {
                            updateContent(board);
                        }
                    });
                }
                // ── duty 1b: duplicate scan, every 10 s. Cheap (a few chunks), and it
                // is the safety net that makes stacked boards impossible to keep —
                // whatever spawned the extra copy, it is gone within seconds.
                Long verified = lastVerifiedAt.get(id);
                if (verified == null || now - verified >= 10_000L) {
                    lastVerifiedAt.put(id, now);
                    sched.runAt(plugin, at, () -> verifyBoard(board));
                }
                continue;
            }

            // ── duty 2: entities gone (killall / kill @e / crash / stale chunk)
            if (armed != null && now - armed < 1_000L) {
                continue; // one rebuild per second per board — no ping-pong
            }
            Location at = placement.location();
            if (at == null || at.getWorld() == null) {
                continue;
            }
            if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                continue; // never force-load — retry on the next sweep
            }
            lastArmedAt.put(id, now);
            sched.runAt(plugin, at, () -> {
                if (!running) {
                    return;
                }
                // THE duplicate-board fix. `isChunkLoaded` turns true BEFORE the
                // chunk's entities have been read back from disk. Spawning in that
                // window put a fresh board on top of the copy that was about to
                // load — coming back from a world with no board stacked another
                // copy every single time. Wait until entities are in, so anything
                // left over has already been purged by the time we build.
                if (!boardChunksReady(at)) {
                    lastArmedAt.remove(id); // nothing was done: retry on the very next sweep
                    return;
                }
                // Drop the corpse FIRST. After /kill @e the board is still
                // registered in `live` but points at removed entities, so an
                // "already registered" early-return here would have skipped the
                // rebuild forever — this is what made the leaderboard stay gone.
                LiveBoard stale = live.remove(id);
                if (stale != null) {
                    destroy(stale);
                }
                // spawnAt() re-checks `live`, so a concurrent sweep that won the
                // race simply leaves the freshly built board alone.
                spawnAt(placement, at);
            });
        }
    }
    /** Re-arms the animation chain for an existing live board. */
    private void restartCycle(LiveBoard board) {
        cancel(board.animation);
        runCycle(board);
    }

    /**
     * Brings the board up — but only when its world is actually loaded.
     *
     * <p>Calling {@code world.spawn} on an unloaded world force-loads it from
     * the main thread every sweep, which is exactly the continuous FPS drop
     * seen when players cross into a world without a leaderboard and come
     * back. Skipping here is safe: the sweeper runs every 0.5 s, so the board
     * comes up the moment the world is loaded again.</p>
     */
    private void bringUp(Placement placement) {
        Location at = placement.location();
        if (at == null || at.getWorld() == null) {
            return;
        }
        int cx = at.getBlockX() >> 4;
        int cz = at.getBlockZ() >> 4;
        if (!at.getWorld().isChunkLoaded(cx, cz)) {
            return; // world unloaded — the next sweep will retry when it loads
        }
        if (live.containsKey(placement.id())) {
            return;
        }
        sched.runAt(plugin, at, () -> {
            // Same rule as the sweep: never build before the chunk's entities are
            // in. If they are not, do nothing — the sweep builds the board on its
            // next pass (it handles every placement that has no healthy board).
            if (boardChunksReady(at)) {
                spawnAt(placement, at);
            }
        });
    }

    private void kill(Placement placement) {
        LiveBoard board = live.remove(placement.id());
        Location at = placement.location();
        if (board != null) {
            if (at != null) {
                sched.runAt(plugin, at, () -> destroy(board));
            } else {
                destroy(board);
            }
        } else if (at != null) {
            // Board may be mid-spawn; the duplicate scan removes any leftovers.
            sched.runAt(plugin, at, () -> { });
        }
    }

    // ─── Ownership: why a board can never stack ───

    /**
     * Chunks the board's entities can occupy: its base ± the widest layout
     * offset (NPC on the left, buttons on the right). Usually one chunk, at
     * most four.
     */
    private List<int[]> boardChunks(Location base) {
        double reach = Math.max(4.5D, Math.max(
                config.number("display.npc-offset-left", 3.5D),
                config.number("display.button-offset-right", 3.5D)) + 1.0D);
        int minX = ((int) Math.floor(base.getX() - reach)) >> 4;
        int maxX = ((int) Math.floor(base.getX() + reach)) >> 4;
        int minZ = ((int) Math.floor(base.getZ() - reach)) >> 4;
        int maxZ = ((int) Math.floor(base.getZ() + reach)) >> 4;
        List<int[]> chunks = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                chunks.add(new int[] {x, z});
            }
        }
        return chunks;
    }

    /**
     * The chunk is loaded <b>and</b> its entities have been read back from disk.
     * {@link World#isChunkLoaded} alone turns true earlier than that, which is
     * the race behind the stacked boards. Never loads anything itself.
     */
    private boolean chunkReady(World world, int cx, int cz) {
        if (!world.isChunkLoaded(cx, cz)) {
            return false;
        }
        try {
            return world.getChunkAt(cx, cz).isEntitiesLoaded();
        } catch (NoSuchMethodError olderServer) {
            return true; // platform without the API — "loaded" is the best signal there is
        }
    }

    private boolean boardChunksReady(Location base) {
        World world = base.getWorld();
        if (world == null) {
            return false;
        }
        for (int[] chunk : boardChunks(base)) {
            if (!chunkReady(world, chunk[0], chunk[1])) {
                return false;
            }
        }
        return true;
    }

    /**
     * True for a board entity that the board currently registered under its id
     * does not own: a duplicate, a leftover from an older build, or a copy of a
     * board that no longer exists. Entities that are not ours are never touched.
     */
    private boolean isOrphan(Entity entity) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        if (!pdc.has(markerKey, PersistentDataType.BYTE)) {
            return false;
        }
        String id = pdc.get(boardKey, PersistentDataType.STRING);
        String instance = pdc.get(instanceKey, PersistentDataType.STRING);
        if (id == null || instance == null) {
            return true; // carries the old marker only — saved by a previous build
        }
        if (spawning.contains(instance)) {
            return false; // mid-build: not registered yet, but it is ours
        }
        LiveBoard board = live.get(id);
        return board == null || !instance.equals(board.instance);
    }

    /**
     * Removes every board entity in {@code entities} that no live board owns.
     * Called with the entities of a chunk as it loads, so a copy that was saved
     * to disk is gone the moment it comes back.
     *
     * @return how many were removed
     */
    public int purgeOrphans(Collection<? extends Entity> entities) {
        int removed = 0;
        for (Entity entity : entities) {
            if (isOrphan(entity)) {
                removeQuietly(entity);
                removed++;
            }
        }
        if (removed > 0) {
            plugin.getLogger().info("Removed " + removed + " duplicate/stale leaderboard entities.");
        }
        return removed;
    }

    /** Scans the chunks a board covers and removes any copy its current build does not own. */
    private void verifyBoard(LiveBoard board) {
        if (!running || live.get(board.placement.id()) != board) {
            return;
        }
        Location base = board.placement.location();
        World world = base == null ? null : base.getWorld();
        if (world == null) {
            return;
        }
        int removed = 0;
        for (int[] chunk : boardChunks(base)) {
            if (!chunkReady(world, chunk[0], chunk[1])) {
                continue; // entities not in yet — a later scan (or the load event) gets them
            }
            for (Entity entity : world.getChunkAt(chunk[0], chunk[1]).getEntities()) {
                if (isOrphan(entity)) {
                    removeQuietly(entity);
                    removed++;
                }
            }
        }
        if (removed > 0) {
            plugin.getLogger().info("Removed " + removed + " duplicate leaderboard entities for board '"
                    + board.placement.id() + "'.");
        }
    }

    /** Removes everything one specific build spawned — used to undo a build that failed halfway. */
    private void removeInstance(Location base, String instance) {
        World world = base.getWorld();
        if (world == null) {
            return;
        }
        for (int[] chunk : boardChunks(base)) {
            if (!world.isChunkLoaded(chunk[0], chunk[1])) {
                continue;
            }
            for (Entity entity : world.getChunkAt(chunk[0], chunk[1]).getEntities()) {
                if (instance.equals(entity.getPersistentDataContainer()
                        .get(instanceKey, PersistentDataType.STRING))) {
                    removeQuietly(entity);
                }
            }
        }
    }

    private void removeQuietly(Entity entity) {
        try {
            entity.setGlowing(false);
        } catch (Throwable ignored) {
        }
        try {
            entity.remove();
        } catch (Throwable ignored) {
        }
        if (entity.isValid()) {
            // Removing from inside EntitiesLoadEvent can be deferred by the server;
            // look once more a moment later instead of trusting the first attempt.
            try {
                sched.runLater(plugin, entity.getLocation(), () -> {
                    if (entity.isValid()) {
                        try {
                            entity.remove();
                        } catch (Throwable ignored) {
                        }
                    }
                }, 2L);
            } catch (Throwable ignored) {
            }
        }
    }

    // ─── Entity construction ───

    /**
     * Builds the board — the single place entities are created.
     *
     * <p>Every entity is stamped with {@code (board id, instance id)} the moment
     * it spawns, and none of them is persistent. Both halves matter:
     * non-persistent means the chunk never writes a copy to disk, so there is
     * nothing to load back on top of the board when you return from another
     * world; the stamp lets the engine prove ownership if a stray copy exists
     * anyway (an older build's save, a plugin reload, a racing spawn).</p>
     */
    private void spawnAt(Placement placement, Location base) {
        if (live.containsKey(placement.id()) || base.getWorld() == null) {
            return;
        }
        final String id = placement.id();
        final Stamp stamp = new Stamp(id, UUID.randomUUID().toString());
        spawning.add(stamp.instance());
        LiveBoard board;
        try {
            board = buildBoard(placement, base, stamp);
        } catch (Throwable failed) {
            // A half-built board must not linger: remove whatever this build made,
            // and back off so a persistent failure cannot churn entities every sweep.
            plugin.getLogger().log(Level.WARNING,
                    "Leaderboard '" + id + "' failed to build — cleaning up: " + failed, failed);
            LiveBoard registered = live.get(id);
            if (registered != null && stamp.instance().equals(registered.instance)) {
                live.remove(id);
            }
            removeInstance(base, stamp.instance());
            lastArmedAt.put(id, System.currentTimeMillis() + 9_000L); // ≈10 s before the next try
            return;
        } finally {
            spawning.remove(stamp.instance());
        }

        if (running) {
            try {
                updateContent(board);
            } catch (Throwable failed) {
                plugin.getLogger().warning("Leaderboard content error: " + failed.getMessage());
            }
            runCycle(board);
        }
        // Belt and braces: shortly after a build, sweep the covered chunks for any
        // copy this build did not make. By then every pending entity load is done.
        sched.runLater(plugin, base, () -> verifyBoard(board), 20L);
        sched.runLater(plugin, base, () -> verifyBoard(board), 100L);
    }

    private LiveBoard buildBoard(Placement placement, Location base, Stamp stamp) {
        LeaderboardSource data = src();
        World world = base.getWorld();
        Vector3f right = rightVector(base.getYaw());
        double npcOffset = config.number("display.npc-offset-left", 3.5D);
        double buttonOffset = config.number("display.button-offset-right", 3.5D);

        TextDisplay title = text(world, base.clone().add(0,
                config.number("display.title-height", 4.5D), 0), stamp);

        // Rows use a TIGHTER view range than the title: far away you only see
        // the title (which tells you what this board is), the detailed rows
        // only appear when you're close enough to read them. This is the
        // single biggest FPS optimisation for close-range leaderboard viewing.
        List<TextDisplay> rows = new ArrayList<>();
        double firstRow = config.number("display.first-row-height", 3.15D);
        double rowSpacing = config.number("display.row-spacing", 0.36D);
        float rowViewRange = (float) (config.number("display.row-visibility-distance", 24.0D) / 64.0D);
        for (int i = 0; i < 8; i++) {
            TextDisplay row = text(world, base.clone().add(0, firstRow - i * rowSpacing, 0), stamp);
            row.setViewRange(rowViewRange);
            // Every line on the board carries the same glyph shadow, rows
            // included — they go through text(), which applies display.shadowed.
            rows.add(row);
        }
        double personalY = firstRow - 7 * rowSpacing
                - Math.max(0.22D, config.number("display.personal-gap", 0.36D));
        TextDisplay personal = text(world, base.clone().add(0, personalY, 0), stamp);
        personal.setViewRange(rowViewRange);

        Location npcAt = base.clone()
                .add(-right.x * npcOffset, 0, -right.z * npcOffset);
        ArmorStand npc = world.spawn(npcAt, ArmorStand.class, entity -> {
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setCollidable(false);
            entity.setBasePlate(false);
            entity.setArms(true);
            entity.setPersistent(false); // never saved to the chunk — see spawnAt()
            stampEntity(entity, stamp);
            entity.setRotation(base.getYaw(), 0.0F);
            // Invisible stand: only the worn armour, the head and the held item
            // render — which is exactly a player-shaped figure instead of the
            // wooden armour-stand body showing through the farmer outfit.
            entity.setInvisible(true);
            entity.setSilent(true);
            entity.getEquipment().setHelmet(new ItemStack(Material.PLAYER_HEAD));
            entity.getEquipment().setChestplate(leather(Material.LEATHER_CHESTPLATE, Color.fromRGB(0x36, 0x64, 0x2B)));
            entity.getEquipment().setLeggings(leather(Material.LEATHER_LEGGINGS, Color.fromRGB(0x55, 0x3A, 0x20)));
            entity.getEquipment().setBoots(leather(Material.LEATHER_BOOTS, Color.fromRGB(0x32, 0x25, 0x1B)));
            // …and something to hold, so the silhouette reads as a farmer NPC.
            Material hand = Material.matchMaterial(config.text("npc.hand-item", "GOLDEN_HOE"));
            if (hand != null && hand.isItem()) {
                entity.getEquipment().setItemInMainHand(new ItemStack(hand));
            }
            // Nothing to take, nothing to break. A marker stand has no hitbox at all (nobody can aim
            // at it, punch it or right-click it), and every slot is locked as well in case one is reached.
            entity.setMarker(true);
            entity.addDisabledSlots(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);
            entity.setCanPickupItems(false);
        });
        TextDisplay npcName = text(world, npcAt.clone().add(0,
                config.number("display.npc-name-height", 3.0D), 0), stamp);

        List<ItemDisplay> buttons = new ArrayList<>();
        List<Interaction> hitboxes = new ArrayList<>();
        double buttonStart = config.number("display.button-start-height", 4.1D);
        double buttonSpacing = config.number("display.button-spacing", 0.68D);
        float buttonScale = (float) config.number("display.button-scale", 0.74D);
        List<String> categories = data.categories();
        for (int i = 0; i < categories.size(); i++) {
            Location at = base.clone()
                    .add(right.x * buttonOffset, 0, right.z * buttonOffset)
                    .add(0, buttonStart - i * buttonSpacing, 0);
            String category = categories.get(i);
            ItemDisplay button = world.spawn(at, ItemDisplay.class, entity -> {
                entity.setItemStack(new ItemStack(data.icon(category)));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
                entity.setBillboard(Display.Billboard.FIXED);
                entity.setRotation(base.getYaw(), 0.0F);
                entity.setGlowing(config.bool("button.glow", true));
                entity.setGlowColorOverride(Color.fromRGB(0x667066));
                entity.setPersistent(false);
                stampEntity(entity, stamp);
                entity.setViewRange((float) (config.number("display.visibility-distance", 48.0D) / 64.0D));
                transform(entity, 0.0F, buttonScale, 0);
            });
            double hitWidth = config.number("button.interaction-width", 1.05D);
            double hitHeight = config.number("button.interaction-height", 0.64D);
            // An Interaction box stands ON its position, so lower it by half its height: it then
            // sits centred on the icon instead of floating above it.
            Interaction hitbox = world.spawn(at.clone().add(0, -hitHeight / 2.0D, 0), Interaction.class, entity -> {
                entity.setInteractionWidth((float) hitWidth);
                entity.setInteractionHeight((float) hitHeight);
                entity.setResponsive(true);
                entity.setPersistent(false);
                stampEntity(entity, stamp);
            });
            buttons.add(button);
            hitboxes.add(hitbox);
        }

        LiveBoard board = new LiveBoard(placement, title, rows, personal, npc, npcName, buttons, hitboxes);
        board.instance = stamp.instance();
        // Seed each board from the shared cursor so neighbouring boards do not
        // all open on the same ranking.
        board.category = categories.isEmpty()
                ? null
                : categories.get(Math.floorMod(categoryCursor.getAndIncrement(), categories.size()));
        live.put(placement.id(), board);
        for (int i = 0; i < buttons.size(); i++) {
            ButtonRef ref = new ButtonRef(board, categories.get(i));
            buttonIndex.put(buttons.get(i).getUniqueId(), ref);
            buttonIndex.put(hitboxes.get(i).getUniqueId(), ref);
        }
        return board;
    }

    /** Stamps ownership onto an entity: legacy marker + board id + build instance. */
    private void stampEntity(Entity entity, Stamp stamp) {
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        pdc.set(markerKey, PersistentDataType.BYTE, (byte) 1);
        pdc.set(boardKey, PersistentDataType.STRING, stamp.boardId());
        pdc.set(instanceKey, PersistentDataType.STRING, stamp.instance());
    }

    private TextDisplay text(World world, Location location, Stamp stamp) {
        return world.spawn(location, TextDisplay.class, entity -> {
            stampEntity(entity, stamp);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setRotation(location.getYaw(), 0.0F);
            entity.setAlignment(TextDisplay.TextAlignment.CENTER);
            entity.setShadowed(config.bool("display.shadowed", true));
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            entity.setSeeThrough(false);
            entity.setPersistent(false); // never saved to the chunk — see spawnAt()
            entity.setLineWidth(config.integer("display.line-width", 420));
            entity.setViewRange((float) (config.number("display.visibility-distance", 48.0D) / 64.0D));
            entity.setInterpolationDuration(2);
            entity.setInterpolationDelay(0);
        });
    }

    private ItemStack leather(Material material, Color color) {
        ItemStack item = new ItemStack(material);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(color);
            item.setItemMeta(meta);
        }
        return item;
    }
    
    // ─── Content ───

    private void updateContent(LiveBoard board) {
        // Stamp first: even a no-op render (category missing) must still count as
        // an attempt, or the sweeper would queue another one every half second.
        board.lastContentMs = System.currentTimeMillis();
        LeaderboardSource data = src();
        String category = board.category;
        if (category == null) {
            return;
        }
        List<String> categories = data.categories();
        int limit = Math.max(3, config.integer("content.max-entries", 8));
        List<LeaderboardSource.Row> rows = data.rows(category, limit);

        Component title = parse(config.text("content.title", "<bold><title></bold>"),
                resolver("title", data.title(category)));
        setText(board.title, title);

        int shown = Math.min(board.rows.size(), Math.max(rows.size(), 1));
        for (int i = 0; i < board.rows.size(); i++) {
            if (i >= shown) {
                setText(board.rows.get(i), Component.empty());
                continue;
            }
            LeaderboardSource.Row row = i < rows.size() ? rows.get(i) : null;
            String path = "content.lines." + (i + 1);
            String template = config.text(path, i == 0
                    ? "<gradient:#FFD14F:#FFF2A6>★ #<rank> <player></gradient> <dark_gray>-</dark_gray> <value> <unit>"
                    : "<dark_gray>#<rank></dark_gray> <white><player></white> <dark_gray>-</dark_gray> <value> <unit>");
            setText(board.rows.get(i), parse(template,
                    resolver("rank", String.valueOf(i + 1)),
                    resolver("player", row != null ? row.name() : "---"),
                    resolver("value", row != null ? row.value() : "---"),
                    resolver("unit", row != null ? data.unit(category) : ""),
                    resolver("title", data.title(category))));
        }

        UUID viewer = data.nearestViewer(board.placement.world(), board.placement.x(),
                board.placement.y(), board.placement.z(), config.number("display.visibility-distance", 48.0D));
        if (viewer == null) {
            setText(board.personal, Component.empty());
        } else {
            LeaderboardSource.Personal mine = data.personal(category, viewer);
            if (mine == null) {
                setText(board.personal, parse(config.text("content.personal-unranked",
                        "<gradient:#4FC3FF:#8CEE4F>Your Rank</gradient> <dark_gray>-</dark_gray> <gray>Unranked</gray>")));
            } else {
                // Both spellings are offered: the shipped template uses <self_value>,
                // older installs and custom templates use <value> — the latter used to
                // render as the literal text "<value>" because only self_value was passed.
                setText(board.personal, parse(config.text("content.personal",
                                "<gradient:#4FC3FF:#8CEE4F>Your Rank</gradient> <dark_gray>-</dark_gray> <white>#<self_rank> <self_player></white> <dark_gray>-</dark_gray> <gradient:#F7CE46:#FFE9A8><self_value></gradient> <gray><unit></gray>"),
                        resolver("self_rank", String.valueOf(mine.rank())),
                        resolver("self_player", mine.name()),
                        resolver("self_value", mine.value()),
                        resolver("value", mine.value()),
                        resolver("unit", data.unit(category)),
                        resolver("title", data.title(category))));
            }
        }

        // Top-1 avatar: the row's cached head, never a network lookup.
        refreshNpc(board, rows, data);
        refreshButtons(board, categories);
    }

    /**
     * Writes a display's text only when it actually changed.
     *
     * <p>Boards are re-rendered whenever the rankings change now, and pushing an
     * identical Component still makes the client rebuild that line's text mesh —
     * which is the stutter that shows up when you stand in front of a board.</p>
     */
    private static void setText(TextDisplay display, Component value) {
        Component current = display.text();
        if (current == null || !current.equals(value)) {
            display.text(value);
        }
    }

    /**
     * Re-renders every live board straight from the source.
     *
     * <p>The host calls this the moment the rankings are rebuilt, so a top no
     * longer waits for the next animation cycle to show new numbers — and it
     * still works if the animation chain happens to be silent.</p>
     */
    public void refreshContent() {
        if (!running) {
            return;
        }
        for (LiveBoard board : new ArrayList<>(live.values())) {
            Location at = board.placement.location();
            if (at == null || at.getWorld() == null) {
                continue;
            }
            sched.runAt(plugin, at, () -> {
                if (running && live.get(board.placement.id()) == board && board.intact()) {
                    updateContent(board);
                }
            });
        }
    }

    private void refreshNpc(LiveBoard board, List<LeaderboardSource.Row> rows, LeaderboardSource data) {
        if (rows.isEmpty()) {
            board.npc.getEquipment().setHelmet(new ItemStack(Material.PLAYER_HEAD));
            setText(board.npcName, parse(config.text("npc.fallback-name", "No Data")));
            return;
        }
        // The row carries no UUID by design; the engine asks the source for the
        // top head through the personal channel is wrong — instead rows keep head
        // items, and the NPC simply wears the row's head directly.
        ItemStack head = rows.get(0).head();
        board.npc.getEquipment().setHelmet(head != null ? head.clone() : new ItemStack(Material.PLAYER_HEAD));
        setText(board.npcName, parse(config.text("npc.name", "#1 <player>"),
                resolver("player", rows.get(0).name()),
                resolver("value", rows.get(0).value()),
                resolver("title", data.title(board.category))));
    }

    private void refreshButtons(LiveBoard board, List<String> categories) {
        float normal = (float) config.number("display.button-scale", 0.74D);
        float activeScale = (float) config.number("display.button-active-scale", 0.95D);
        Color active = configColor("button.active-glow", 0x8CEE4F);
        Color inactive = configColor("button.inactive-glow", 0x667066);
        for (int i = 0; i < board.buttons.size() && i < categories.size(); i++) {
            boolean selected = categories.get(i).equals(board.category);
            ItemDisplay button = board.buttons.get(i);
            button.setGlowColorOverride(selected ? active : inactive);
            transform(button, 0.0F, selected ? activeScale : normal, 4);
        }
    }

    private Color configColor(String path, int fallback) {
        try {
            String hex = config.text(path, String.format("#%06X", fallback));
            return Color.fromRGB(Integer.parseInt(hex.startsWith("#") ? hex.substring(1) : hex, 16));
        } catch (Exception ignored) {
            return Color.fromRGB(fallback);
        }
    }

    // ─── Animation: a chain of one-shot keyframes, nothing during the hold ───

    private void runCycle(LiveBoard board) {
        runCycle(board, -1);
    }

    /**
     * @param manualEnterOverride &gt;0 shortens the entrance so a button press
     *                             reacts immediately instead of replaying the
     *                             full cinematic
     */
    private void runCycle(LiveBoard board, int manualEnterOverride) {
        runCycle(board, manualEnterOverride, false);
    }

    /**
     * @param advanceCategory {@code true} only for the automatic restart at the
     *                        end of a cycle — that is the single place where the
     *                        board is allowed to move on to the next ranking.
     *                        Spawn and button presses set the category themselves.
     */
    private void runCycle(LiveBoard board, int manualEnterOverride, boolean advanceCategory) {
        if (!running || !board.title.isValid()) {
            return;
        }
        Anim a = anim != null ? anim : snapshot();
        final int enter = manualEnterOverride > 0
                ? Math.max(8, Math.min(a.enter(), manualEnterOverride)) : a.enter();

        // Heartbeat: proves the chain is alive. The 0.5s sweeper restarts the
        // cycle when this goes stale (world unload kills every scheduled step).
        board.lastCycleStartMs = System.currentTimeMillis();

        // t=0 — swap in the next category while everything is invisible.
        // A placeholder or data error must never kill the rotation chain.
        if (advanceCategory) {
            advanceCategory(board);
        }
        // Hide FIRST. updateContent() rewrites every line of text, so doing it
        // while the board was still on screen popped the old ranking straight
        // into the new one for a frame — the flicker people read as "jumpy".
        forceAlpha(board, 0);
        try {
            updateContent(board);
        } catch (Throwable failed) {
            plugin.getLogger().warning("Leaderboard content error: " + failed.getMessage());
        }
        applyEnterStart(board, a);

        // t=1 — one transform target; the client interpolates the whole slide.
        chain(board, 1, () -> {
            enterTargets(board, enter);
            startFade(board, enter, 0, 255);
            chain(board, enter, () -> {
                forceAlpha(board, 255);
                // Hold is deliberately silent: no task, no config, no packets.
                chain(board, a.hold(), () -> {
                    exitTargets(board, a);
                    startFade(board, a.exit(), 255, 0);
                    chain(board, a.exit(), () -> {
                        // Restart INSIDE the exit completion. Scheduling the
                        // next cycle one tick after the hold used to start the
                        // entrance while the exit was still running — two fades
                        // writing alpha at once made the board blink in and out.
                        forceAlpha(board, 0);
                        runCycle(board, 0, true);
                    });
                });
            });
        });
    }

    /**
     * Moves the board onto the next category in display order.
     *
     * <p>This is the rotation that never actually rotated: {@code categoryCursor}
     * was declared and never read, while {@link #updateContent} only ever echoed
     * {@code board.category} — so the animation chain replayed the same ranking
     * forever. Boards now step forward from their own current index (so several
     * boards do not march in lockstep), and the cursor seeds the first pick.</p>
     */
    private void advanceCategory(LiveBoard board) {
        try {
            List<String> categories = src().categories();
            if (categories.isEmpty()) {
                board.category = null;
                return;
            }
            int current = categories.indexOf(board.category);
            int next = current < 0
                    ? Math.floorMod(categoryCursor.getAndIncrement(), categories.size())
                    : (current + 1) % categories.size();
            categoryCursor.set(next);
            board.category = categories.get(next);
        } catch (Throwable failed) {
            // Keep whatever the board is already showing — a bad source must not
            // blank the ranking.
            plugin.getLogger().warning("Leaderboard rotation failed: " + failed.getMessage());
        }
    }

    /**
     * One-shot delayed step bound to the cycle generation it was scheduled in.
     * A generation bump silently retires every step still waiting, so no stale
     * cleanup can ever run inside the next cycle's entrance.
     */
    private void chain(LiveBoard board, int delayTicks, Runnable task) {
        if (!running) {
            return;
        }
        Location at = board.placement.location();
        if (at == null) {
            return;
        }
        final int generation = board.generation;
        sched.runLater(plugin, at, () -> {
            if (running && generation == board.generation && board.title.isValid()) {
                try {
                    task.run();
                } catch (Throwable failed) {
                    // One throwing step must never silently break the whole chain.
                    plugin.getLogger().warning("Leaderboard chain step failed: "
                            + failed.getMessage());
                }
            }
        }, Math.max(1L, delayTicks));
    }

    /** Alpha-only fade; transform stays untouched so it never resets. */
    private void startFade(LiveBoard board, int durationTicks, int from, int to) {
        Anim a = anim != null ? anim : snapshot();
        int step = Math.max(1, a.fadeStep());
        Location at = board.placement.location();
        if (at == null) {
            return;
        }
        int[] elapsed = {0};
        final int generation = board.generation;
        // Holder: the task must cancel ITSELF — returning from a repeating task
        // does not stop it (that exact bug leaked tasks before).
        TaskHandle[] holder = new TaskHandle[1];
        holder[0] = sched.runAtFixedRate(plugin, at, () -> {
            if (generation != board.generation || !running) {
                // The cycle moved on — a stale fade must never write alpha again.
                cancel(holder[0]);
                holder[0] = null;
                return;
            }
            elapsed[0] += step;
            double p = smoothStep(Math.min(1.0D, elapsed[0] / (double) Math.max(1, durationTicks)));
            int alpha = lerp(from, to, p);
            sendAlpha(board, alpha);
            if (elapsed[0] >= durationTicks) {
                cancel(holder[0]);
                holder[0] = null;
                forceAlpha(board, to);
            }
        }, step, step);
    }

    private void forceAlpha(LiveBoard board, int alpha) {
        // Skip the write when every display already shows this value: each
        // text_opacity change makes the client rebuild that display's text
        // mesh, which is exactly what stuttered when standing close to a board.
        if (board.lastAlpha == alpha) {
            return;
        }
        board.lastAlpha = alpha;
        applyAlpha(board, alpha, alpha, alpha);
    }

    /** Skips packets whose value did not change — the old biggest waste. */
    private void sendAlpha(LiveBoard board, int bodyAlpha) {
        if (board.lastAlpha == bodyAlpha) {
            return;
        }
        board.lastAlpha = bodyAlpha;
        applyAlpha(board, bodyAlpha, bodyAlpha, bodyAlpha);
    }

    private void applyAlpha(LiveBoard board, int titleAlpha, int bodyAlpha, int npcAlpha) {
        setAlpha(board.title, titleAlpha);
        board.rows.forEach(row -> setAlpha(row, bodyAlpha));
        setAlpha(board.personal, bodyAlpha);
        setAlpha(board.npcName, npcAlpha);
    }

    private void applyEnterStart(LiveBoard board, Anim a) {
        double slide = a.slide();
        transform(board.title, 0.0F, (float) a.titleStart(), 0);
        for (TextDisplay row : board.rows) {
            transform(row, (float) -slide, a.bodyScale() * 0.94F, 0);
        }
        transform(board.personal, (float) -slide, a.personalScale() * 0.94F, 0);
        transform(board.npcName, (float) (-slide * 0.35D), (float) a.npcStart(), 0);
        forceAlpha(board, 0);
    }

    private void enterTargets(LiveBoard board, int duration) {
        Anim a = anim != null ? anim : snapshot();
        transform(board.title, 0.0F, a.titleScale(), duration);
        board.rows.forEach(row -> transform(row, 0.0F, a.bodyScale(), duration));
        transform(board.personal, 0.0F, a.personalScale(), duration);
        transform(board.npcName, 0.0F, a.npcScale(), duration);
    }

    private void exitTargets(LiveBoard board, Anim a) {
        double slide = a.slide() * 1.15D;
        transform(board.title, (float) (slide * 0.2D), a.titleScale() * 0.88F, a.exit());
        board.rows.forEach(row -> transform(row, (float) slide, a.bodyScale(), a.exit()));
        transform(board.personal, (float) slide, a.personalScale(), a.exit());
        transform(board.npcName, (float) (slide * 0.35D), a.npcScale() * 0.88F, a.exit());
    }

    private void transform(Display display, float x, float scale, int duration) {
        display.setInterpolationDuration(Math.max(0, duration));
        display.setInterpolationDelay(1); // one tick of jitter absorption
        display.setTransformation(new Transformation(
                new Vector3f(x, 0.0F, 0.0F),
                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
    }

    private void setAlpha(TextDisplay display, int value) {
        display.setTextOpacity((byte) Math.max(0, Math.min(255, value)));
    }

    private double smoothStep(double value) {
        double t = Math.max(0.0D, Math.min(1.0D, value));
        return t * t * (3.0D - 2.0D * t);
    }

    private int lerp(int from, int to, double progress) {
        return (int) Math.round(from + (to - from) * progress);
    }

    private TagResolver resolver(String key, String value) {
        return net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.parsed(key, value == null ? "" : value);
    }

    private Component parse(String text, TagResolver... tags) {
        try {
            return MINI.deserialize(text, tags);
        } catch (Throwable invalid) {
            return Component.text("");
        }
    }

    private Vector3f rightVector(float yaw) {
        double radians = Math.toRadians(yaw);
        return new Vector3f((float) -Math.cos(radians), 0.0F, (float) -Math.sin(radians));
    }

    private void cancel(TaskHandle handle) {
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
            }
        }
    }

    private void destroyReferences(LiveBoard board) {
        cancel(board.animation);
        board.buttons.forEach(button -> buttonIndex.remove(button.getUniqueId()));
        board.hitboxes.forEach(hitbox -> buttonIndex.remove(hitbox.getUniqueId()));
    }

    /**
     * Looks up which placement owns an entity (button or hitbox UUID).
     *
     * @return the board id, or null when the entity is not ours
     */
    public String findBoardIdByEntity(UUID entityUuid) {
        ButtonRef ref = buttonIndex.get(entityUuid);
        return ref == null ? null : ref.board().placement.id();
    }

    /**
     * Retires a board permanently: removes all entities, cancels animation and
     * marks it as externally killed so the self-healing sweeper does not bring
     * it back. The placement stays in leaderboards.json until /farmlb remove.
     */
    public void retire(String boardId) {
        LiveBoard board = live.remove(boardId.toLowerCase(Locale.ROOT));
        if (board == null) {
            return;
        }
        board.generation++; // retire every pending chain/fade instantly
        board.lastCycleStartMs = 0;
        destroyReferences(board);
        for (Entity entity : board.entities()) {
            try {
                entity.setGlowing(false);
            } catch (Throwable ignored) {
            }
            try {
                entity.remove();
            } catch (Throwable ignored) {
            }
        }
    }

    private void destroy(LiveBoard board) {
        board.generation++; // retire every pending chain/fade instantly
        destroyReferences(board);
        for (Entity entity : board.entities()) {
            try {
                entity.setGlowing(false);
            } catch (Throwable ignored) {
            }
            try {
                entity.remove();
            } catch (Throwable ignored) {
            }
        }
    }

    // ─── Placement persistence ───

    @SuppressWarnings("unused")
    private static class FileData {
        int version = 1;
        List<Placement> boards = new ArrayList<>();
    }

    public void load() {
        if (placementFile == null || !Files.exists(placementFile.toPath())) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(placementFile.toPath())) {
            FileData data = gson.fromJson(reader, FileData.class);
            if (data != null && data.boards != null) {
                for (Placement placement : data.boards) {
                    placements.put(placement.id().toLowerCase(Locale.ROOT), placement);
                }
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Could not load leaderboard placements", e);
        }
    }

    public synchronized void save() {
        if (placementFile == null) {
            return;
        }
        FileData data = new FileData();
        data.boards = new ArrayList<>(placements.values());
        try {
            Files.createDirectories(placementFile.getParentFile().toPath());
            Path tmp = placementFile.toPath().resolveSibling("leaderboards.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(data, writer);
            }
            try {
                Files.move(tmp, placementFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, placementFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not save leaderboard placements", e);
        }
    }
}
