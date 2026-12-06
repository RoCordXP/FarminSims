package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.bukkit.util.Transformation;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * Farmer Guardians — hostile field wardens that patrol registered spawn points.
 *
 * <h3>Lifecycle</h3>
 * <ol>
 *   <li>Each spawn point runs its own {@code RegionScheduler} watcher, anchored
 *       to its own chunk, so the whole system is Folia-native.</li>
 *   <li>With <b>no player nearby nothing spawns at all</b>. Walk inside the
 *       activation radius and the guardian materialises and gives chase.</li>
 *   <li>Wander too far and it quietly despawns, freeing the point for later.</li>
 *   <li>Once <b>killed</b> the point enters a cooldown — a fresh guardian only
 *       appears after it elapses, so farms cannot be chain-farmed.</li>
 * </ol>
 *
 * <h3>Levels 1-50</h3>
 * <p>Health, damage, speed and awareness all scale linearly with level, and the
 * loot it drops is stamped with the very same level.</p>
 */
public class GuardianManager {

    public static final int MAX_LEVEL = 50;

    /** A registered patrol post. */
    public static final class SpawnPoint {
        final String id;
        final String world;
        final double x, y, z;
        final int level;

        volatile UUID liveGuardian;
        volatile long respawnAt;
        volatile TaskHandle watcher;

        SpawnPoint(String id, String world, double x, double y, double z, int level) {
            this.id = id;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.level = level;
        }

        public String id() {
            return id;
        }

        public int level() {
            return level;
        }

        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z);
        }

        public String pretty() {
            return world + " @ " + (int) x + ", " + (int) y + ", " + (int) z;
        }
    }

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Map<String, SpawnPoint> points = new ConcurrentHashMap<>();
    private final AtomicInteger idCounter = new AtomicInteger();

    public GuardianManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("guardians.json");
    }

    // ─── Level maths ───

    public static int clampLevel(int level) {
        return Math.max(1, Math.min(MAX_LEVEL, level));
    }

    /** 20 HP at level 1 → 118 HP at level 50. */
    public double healthFor(int level) {
        double base = plugin.getConfig().getDouble("guardians.base-health", 20.0D);
        double perLevel = plugin.getConfig().getDouble("guardians.health-per-level", 2.0D);
        return base + perLevel * (clampLevel(level) - 1);
    }

    /** 2.0 damage at level 1 → 31.5 at level 50 — a real threat in late game. */
    public double damageFor(int level) {
        double base = plugin.getConfig().getDouble("guardians.base-damage", 2.0D);
        double perLevel = plugin.getConfig().getDouble("guardians.damage-per-level", 0.6D);
        return base + perLevel * (clampLevel(level) - 1);
    }

    public double speedFor(int level) {
        double base = plugin.getConfig().getDouble("guardians.base-speed", 0.23D);
        double perLevel = plugin.getConfig().getDouble("guardians.speed-per-level", 0.0012D);
        return Math.min(0.45D, base + perLevel * (clampLevel(level) - 1));
    }

    /** Outer ring: a player this close makes the post materialise its warden. */
    public double activationRadius() {
        return Math.max(2.0D, plugin.getConfig().getDouble("guardians.activation-radius", 15.0D));
    }

    /**
     * Inner ring: the warden only locks on and charges once a player is this
     * close. Between the two rings it simply stands guard over the field.
     */
    public double aggroRadius() {
        double configured = plugin.getConfig().getDouble("guardians.aggro-radius", 5.0D);
        return Math.max(1.0D, Math.min(configured, activationRadius()));
    }

    public double leashRadius() {
        return Math.max(activationRadius() + 8.0D,
                plugin.getConfig().getDouble("guardians.despawn-radius", 40.0D));
    }

    public long respawnMillis() {
        return Math.max(0L, plugin.getConfig().getLong("guardians.respawn-seconds", 30L)) * 1000L;
    }

    // ─── Spawn point registry ───

    public SpawnPoint addPoint(Location location, int level) {
        String id = "post-" + idCounter.incrementAndGet();
        while (points.containsKey(id)) {
            id = "post-" + idCounter.incrementAndGet();
        }
        SpawnPoint point = new SpawnPoint(id, location.getWorld().getName(),
                location.getX(), location.getY(), location.getZ(), clampLevel(level));
        points.put(id, point);
        startWatcher(point);
        save();
        return point;
    }

    public boolean removePoint(String id) {
        SpawnPoint point = points.remove(id.toLowerCase(Locale.ROOT));
        if (point == null) {
            return false;
        }
        stopWatcher(point);
        despawn(point);
        save();
        return true;
    }

    public List<SpawnPoint> points() {
        return new ArrayList<>(points.values());
    }

    /** Clears the "live guardian" slot and starts the respawn cooldown. */
    public void notifyDeath(UUID entityId) {
        for (SpawnPoint point : points.values()) {
            if (entityId.equals(point.liveGuardian)) {
                point.liveGuardian = null;
                point.respawnAt = System.currentTimeMillis() + respawnMillis();
                return;
            }
        }
    }

    // ─── Watchers ───

    public void startAllWatchers() {
        for (SpawnPoint point : points.values()) {
            startWatcher(point);
        }
    }

    private void startWatcher(SpawnPoint point) {
        Location anchor = point.location();
        if (anchor == null) {
            return;
        }
        stopWatcher(point);
        long interval = Math.max(10L, plugin.getConfig().getLong("guardians.check-interval-ticks", 40L));
        point.watcher = plugin.getSched().runAtFixedRate(plugin, anchor, () -> tick(point), interval, interval);
    }

    private void stopWatcher(SpawnPoint point) {
        TaskHandle handle = point.watcher;
        if (handle != null) {
            point.watcher = null;
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // already finished
            }
        }
    }

    /** Runs on the region thread that owns the spawn point. */
    private void tick(SpawnPoint point) {
        if (!plugin.getConfig().getBoolean("guardians.enabled", true)) {
            return;
        }
        Location anchor = point.location();
        if (anchor == null) {
            return;
        }
        LivingEntity live = findLive(point);

        Player nearest = nearestPlayer(anchor, leashRadius());
        if (live != null) {
            if (nearest == null) {
                // Everyone left — retire the guardian, no cooldown penalty.
                // retire() also deletes the floating nameplate riding on it.
                retire(live);
                point.liveGuardian = null;
            } else if (live instanceof Mob mob) {
                // Charge only once someone steps inside the inner aggro ring;
                // measured from the warden itself so a chase can continue.
                Player prey = nearestPlayer(mob.getLocation(), aggroRadius());
                if (prey != null) {
                    mob.setTarget(prey);
                } else if (mob.getTarget() != null
                        && mob.getTarget().getLocation().distanceSquared(mob.getLocation())
                        > Math.pow(leashRadius(), 2)) {
                    mob.setTarget(null); // target slipped away entirely
                }
            }
            return;
        }

        if (System.currentTimeMillis() < point.respawnAt) {
            return; // still cooling down from its last death
        }
        // Outer ring: spawn on approach, but do not aggro yet.
        if (nearestPlayer(anchor, activationRadius()) != null) {
            spawn(point, anchor);
        }
    }

    private LivingEntity findLive(SpawnPoint point) {
        UUID id = point.liveGuardian;
        if (id == null) {
            return null;
        }
        var entity = Bukkit.getEntity(id);
        if (entity == null || entity.isDead() || !entity.isValid()) {
            point.liveGuardian = null;
            return null;
        }
        return entity instanceof LivingEntity living ? living : null;
    }

    private Player nearestPlayer(Location anchor, double radius) {
        World world = anchor.getWorld();
        if (world == null) {
            return null;
        }
        double best = radius * radius;
        Player found = null;
        for (Player player : world.getPlayers()) {
            if (player.isDead() || player.getGameMode().name().equals("SPECTATOR")) {
                continue;
            }
            double distance = player.getLocation().distanceSquared(anchor);
            if (distance <= best) {
                best = distance;
                found = player;
            }
        }
        return found;
    }

    // ─── Spawning ───

    /**
     * Materialises the post's warden. It spawns <b>passive</b> — standing guard
     * until someone crosses the inner aggro ring, which the watcher checks on
     * its next pass.
     */
    private void spawn(SpawnPoint point, Location anchor) {
        LivingEntity guardian = spawnAt(anchor, point.level);
        if (guardian == null) {
            return;
        }
        point.liveGuardian = guardian.getUniqueId();
        if (guardian instanceof Mob mob) {
            Player prey = nearestPlayer(anchor, aggroRadius());
            mob.setTarget(prey); // already inside the inner ring? charge at once
        }
    }

    /**
     * Materialises a guardian of the given level. Shared by the spawn points and
     * by the {@code /farmeregg} item.
     */
    public LivingEntity spawnAt(Location location, int rawLevel) {
        World world = location.getWorld();
        if (world == null) {
            return null;
        }
        int level = clampLevel(rawLevel);
        try {
            Zombie guardian = world.spawn(location, Zombie.class, entity -> dress(entity, level));
            attachNameplate(guardian, level);
            return guardian;
        } catch (Exception failed) {
            plugin.getLogger().log(Level.WARNING, "Could not spawn a Farmer Guardian", failed);
            return null;
        }
    }

    /**
     * Builds the floating two-line nameplate and rides it on the guardian.
     *
     * <pre>
     *   Farm Warden [Lv.27]      ← line 1: name
     *   ❤ 74.0 / 74.0            ← line 2: live health
     * </pre>
     *
     * <p>Rendered as a {@link TextDisplay} with a <b>fully transparent
     * background</b> and a <b>text shadow</b>, then mounted as a passenger so it
     * tracks the warden automatically — no per-tick teleporting. Line two is
     * refreshed whenever the warden takes damage.</p>
     */
    private void attachNameplate(LivingEntity guardian, int level) {
        try {
            float lift = (float) nameplateOffset();
            TextDisplay plate = guardian.getWorld().spawn(
                    guardian.getLocation().add(0.0D, lift, 0.0D),
                    TextDisplay.class, entity -> {
                        entity.text(nameplateText(guardian, level));
                        entity.setBillboard(Display.Billboard.CENTER);
                        entity.setAlignment(TextDisplay.TextAlignment.CENTER);
                        entity.setShadowed(true);                              // text shadow
                        entity.setDefaultBackground(false);
                        entity.setBackgroundColor(Color.fromARGB(0, 0, 0, 0)); // transparent
                        entity.setSeeThrough(false);
                        entity.setPersistent(false);
                        entity.setLineWidth(220);
                        entity.setViewRange(1.0F);
                        float scale = (float) plugin.getConfig()
                                .getDouble("guardians.nameplate-scale", 0.8D);
                        // A mounted passenger is pinned to the vehicle's own mount
                        // point, so the spawn Y is discarded. The lift therefore
                        // has to live in the transformation translation instead —
                        // that is what actually clears the carved pumpkin.
                        entity.setTransformation(new Transformation(
                                new Vector3f(0.0F, lift, 0.0F),
                                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                                new Vector3f(scale, scale, scale),
                                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
                        entity.getPersistentDataContainer().set(
                                plugin.getKeys().guardianLevel(), PersistentDataType.INTEGER, level);
                    });
            guardian.addPassenger(plate); // rides along, always perfectly aligned
        } catch (Exception ignored) {
            // Nameplate is cosmetic — fall back to the vanilla plate if anything fails.
            guardian.setCustomNameVisible(true);
        }
    }

    /**
     * Height of the nameplate above the warden's feet.
     *
     * <p>Tuned to sit just above the carved pumpkin helmet it wears: high enough
     * that the pumpkin never clips the text, low enough that the plate still
     * reads as part of the warden rather than floating away from it.</p>
     */
    private double nameplateOffset() {
        return plugin.getConfig().getDouble("guardians.nameplate-offset", 1.05D);
    }

    /** Line 1 = name, line 2 = live health bar. */
    private Component nameplateText(LivingEntity guardian, int level) {
        LanguageManager lang = plugin.getLanguageManager();
        double current = Math.max(0.0D, guardian.getHealth());
        double max = healthFor(level);

        Component name = lang.parseItem("guardian.name",
                Placeholder.parsed("level", String.valueOf(level)));
        Component health = lang.parseItem("guardian.nameplate-health",
                Placeholder.parsed("health", trim(current)),
                Placeholder.parsed("max", trim(max)),
                Placeholder.parsed("bar", healthBar(current, max)),
                Placeholder.parsed("percent", String.valueOf(
                        (int) Math.round(max <= 0 ? 0 : (current / max) * 100.0D))));

        return name.append(Component.newline()).append(health);
    }

    /** Renders the ■■■□□ health meter straight from language.yml. */
    private String healthBar(double current, double max) {
        LanguageManager lang = plugin.getLanguageManager();
        String filled = orDefault(lang.raw("guardian.bar-filled"), "|");
        String empty = orDefault(lang.raw("guardian.bar-empty"), "|");
        int segments = Math.max(4, plugin.getConfig().getInt("guardians.nameplate-bar-segments", 10));
        int lit = max <= 0 ? 0 : (int) Math.round((current / max) * segments);
        lit = Math.max(0, Math.min(segments, lit));

        StringBuilder bar = new StringBuilder();
        bar.append(filled.repeat(lit));
        bar.append(empty.repeat(segments - lit));
        return bar.toString();
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * Refreshes line two after the warden takes a hit.
     * Must run on the thread owning the entity.
     */
    public void refreshNameplate(LivingEntity guardian, double healthOverride) {
        int level = levelOf(guardian);
        if (level <= 0) {
            return;
        }
        for (Entity passenger : guardian.getPassengers()) {
            if (passenger instanceof TextDisplay plate) {
                LanguageManager lang = plugin.getLanguageManager();
                double max = healthFor(level);
                double current = Math.max(0.0D, healthOverride);
                Component name = lang.parseItem("guardian.name",
                        Placeholder.parsed("level", String.valueOf(level)));
                Component health = lang.parseItem("guardian.nameplate-health",
                        Placeholder.parsed("health", trim(current)),
                        Placeholder.parsed("max", trim(max)),
                        Placeholder.parsed("bar", healthBar(current, max)),
                        Placeholder.parsed("percent", String.valueOf(
                                (int) Math.round(max <= 0 ? 0 : (current / max) * 100.0D))));
                plate.text(name.append(Component.newline()).append(health));
                return;
            }
        }
    }

    /** Applies the level-scaled stats, gear and nameplate. */
    private void dress(Zombie zombie, int level) {
        zombie.getPersistentDataContainer().set(
                plugin.getKeys().guardianLevel(), PersistentDataType.INTEGER, level);

        setAttribute(zombie, level, "max_health", "generic.max_health", healthFor(level));
        setAttribute(zombie, level, "attack_damage", "generic.attack_damage", damageFor(level));
        setAttribute(zombie, level, "movement_speed", "generic.movement_speed", speedFor(level));
        // Follow range has to cover the leash distance so an engaged warden can
        // keep chasing; the inner aggro ring is what decides when it starts.
        setAttribute(zombie, level, "follow_range", "generic.follow_range",
                Math.max(16.0D, leashRadius()));

        zombie.setHealth(Math.max(1.0D, healthFor(level)));
        zombie.setAdult();
        zombie.setShouldBurnInDay(false);
        // Must stay loaded: a silent vanilla despawn would strand the nameplate
        // entity behind. The post's own watcher retires it properly instead.
        zombie.setRemoveWhenFarAway(false);
        zombie.setPersistent(false);
        // The vanilla nameplate is replaced by a two-line TextDisplay (see attachNameplate).
        zombie.setCustomNameVisible(false);
        zombie.customName(plugin.getLanguageManager().parseItem("guardian.name",
                Placeholder.parsed("level", String.valueOf(level))));

        EntityEquipment gear = zombie.getEquipment();
        if (gear != null) {
            gear.setItemInMainHand(new ItemStack(pickHoe(level)));
            gear.setHelmet(new ItemStack(material("CARVED_PUMPKIN", "LEATHER_HELMET")));
            gear.setChestplate(new ItemStack(material("LEATHER_CHESTPLATE", "AIR")));
            gear.setItemInMainHandDropChance(0.0F);
            gear.setHelmetDropChance(0.0F);
            gear.setChestplateDropChance(0.0F);
        }
    }

    /** Tool quality climbs with level — purely cosmetic flavour. */
    private Material pickHoe(int level) {
        String name = level >= 40 ? "NETHERITE_HOE"
                : level >= 30 ? "DIAMOND_HOE"
                : level >= 20 ? "IRON_HOE"
                : level >= 10 ? "STONE_HOE"
                : "WOODEN_HOE";
        return material(name, "WOODEN_HOE");
    }

    private Material material(String primary, String fallback) {
        Material hit = Material.matchMaterial(primary);
        if (hit != null) {
            return hit;
        }
        Material backup = Material.matchMaterial(fallback);
        return backup != null ? backup : Material.AIR;
    }

    /**
     * Attribute keys were renamed in 1.21.3 ({@code generic.max_health} →
     * {@code max_health}), so both spellings are tried through the registry.
     */
    private void setAttribute(LivingEntity entity, int level, String modernKey, String legacyKey, double value) {
        Attribute attribute = resolveAttribute(modernKey, legacyKey);
        if (attribute == null) {
            return;
        }
        AttributeInstance instance = entity.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private Attribute resolveAttribute(String... keys) {
        for (String key : keys) {
            try {
                Attribute hit = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
                if (hit != null) {
                    return hit;
                }
            } catch (Throwable ignored) {
                // registry shape differs on this build — try the next spelling
            }
        }
        return null;
    }

    // ─── Identity & loot ───

    /** @return the guardian level stamped on this entity, or {@code -1}. */
    public int levelOf(Entity entity) {
        Integer level = entity.getPersistentDataContainer()
                .get(plugin.getKeys().guardianLevel(), PersistentDataType.INTEGER);
        return level == null ? -1 : level;
    }

    public boolean isGuardian(Entity entity) {
        return levelOf(entity) > 0;
    }

    /** The level-stamped ingredient a slain guardian leaves behind. */
    public ItemStack createDrop(int level) {
        Material material = material(
                plugin.getConfig().getString("guardians.drop-material", "GOLD_NUGGET"), "GOLD_NUGGET");
        int base = Math.max(1, plugin.getConfig().getInt("guardians.drop-amount-base", 1));
        int per = Math.max(0, plugin.getConfig().getInt("guardians.drop-amount-per-10-levels", 1));
        int amount = Math.min(64, base + (level / 10) * per);

        ItemStack drop = new ItemStack(material, amount);
        ItemMeta meta = drop.getItemMeta();
        meta.displayName(plugin.getLanguageManager().parseItem("guardian.drop-name",
                Placeholder.parsed("level", String.valueOf(level))));
        meta.lore(plugin.getLanguageManager().parseItemList("guardian.drop-lore",
                Placeholder.parsed("level", String.valueOf(level))));
        meta.getPersistentDataContainer().set(
                plugin.getKeys().guardianLevel(), PersistentDataType.INTEGER, level);
        drop.setItemMeta(meta);
        return drop;
    }

    /** The {@code /farmeregg} item — right-click a block to deploy a guardian. */
    public ItemStack createEgg(int rawLevel, int amount) {
        int level = clampLevel(rawLevel);
        Material material = material(
                plugin.getConfig().getString("guardians.egg-material", "ZOMBIE_SPAWN_EGG"), "EGG");
        ItemStack egg = new ItemStack(material, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = egg.getItemMeta();
        meta.displayName(plugin.getLanguageManager().parseItem("guardian.egg-name",
                Placeholder.parsed("level", String.valueOf(level))));
        meta.lore(plugin.getLanguageManager().parseItemList("guardian.egg-lore",
                Placeholder.parsed("level", String.valueOf(level)),
                Placeholder.parsed("health", trim(healthFor(level))),
                Placeholder.parsed("damage", trim(damageFor(level)))));
        meta.getPersistentDataContainer().set(
                plugin.getKeys().guardianEgg(), PersistentDataType.INTEGER, level);
        egg.setItemMeta(meta);
        return egg;
    }

    /** @return the level stamped on a guardian egg item, or {@code -1}. */
    public int eggLevel(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return -1;
        }
        Integer level = item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().guardianEgg(), PersistentDataType.INTEGER);
        return level == null ? -1 : level;
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format("%.1f", value);
    }

    // ─── Persistence ───

    @SuppressWarnings("unused")
    private static class PointDTO {
        String id;
        String world;
        double x, y, z;
        int level;
    }

    @SuppressWarnings("unused")
    private static class GuardianFile {
        int version = 1;
        List<PointDTO> points = new ArrayList<>();
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            GuardianFile data = gson.fromJson(reader, GuardianFile.class);
            if (data == null || data.points == null) {
                return;
            }
            for (PointDTO dto : data.points) {
                SpawnPoint point = new SpawnPoint(dto.id, dto.world, dto.x, dto.y, dto.z, clampLevel(dto.level));
                points.put(dto.id, point);
                try {
                    int number = Integer.parseInt(dto.id.replace("post-", ""));
                    idCounter.updateAndGet(current -> Math.max(current, number));
                } catch (NumberFormatException ignored) {
                    // custom id — leave the counter alone
                }
            }
            plugin.getLogger().info("Loaded " + points.size() + " Farmer Guardian post(s) from guardians.json");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load guardians.json", e);
        }
    }

    public synchronized void save() {
        GuardianFile data = new GuardianFile();
        for (SpawnPoint point : points.values()) {
            PointDTO dto = new PointDTO();
            dto.id = point.id;
            dto.world = point.world;
            dto.x = point.x;
            dto.y = point.y;
            dto.z = point.z;
            dto.level = point.level;
            data.points.add(dto);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("guardians.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(data, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save guardians.json", e);
        }
    }

    private void despawn(SpawnPoint point) {
        LivingEntity live = findLive(point);
        if (live != null) {
            Location anchor = point.location();
            if (anchor != null) {
                plugin.getSched().runAt(plugin, anchor, () -> retire(live));
            }
        }
        point.liveGuardian = null;
    }

    /**
     * Removes a warden <b>together with its floating nameplate</b>.
     *
     * <p>{@code Entity#remove()} only dismounts passengers, it never deletes
     * them — which used to leave the name/health plate hovering in mid-air after
     * the warden was gone. Every removal path funnels through here.</p>
     */
    public void retire(Entity guardian) {
        if (guardian == null) {
            return;
        }
        // Copy first: removing a passenger mutates the live collection.
        for (Entity passenger : List.copyOf(guardian.getPassengers())) {
            removeQuietly(passenger);
        }
        removeQuietly(guardian);
    }

    /** Deletes an entity, tolerating one that is already gone. */
    private void removeQuietly(Entity entity) {
        try {
            if (entity != null && entity.isValid()) {
                entity.remove();
            }
        } catch (Throwable ignored) {
            // already removed, or its region is shutting down
        }
    }

    /**
     * Safety net for nameplates that lost their warden anyway — a chunk reload,
     * a world unload, an external {@code /kill}, or a crash before shutdown.
     *
     * <p>Sweeps every loaded world for {@link TextDisplay}s carrying the guardian
     * stamp and deletes any that are no longer riding a living warden.</p>
     */
    public int sweepOrphanNameplates() {
        // Entered on the global region thread: snapshot only the chunks that
        // can physically hold a nameplate. Wardens are leashed to their post
        // (despawn radius), so a plate only ever exists in the 3x3 chunk area
        // around a post — sweeping EVERY loaded chunk on a large server meant
        // thousands of region tasks every 30 seconds for zero results.
        java.util.Set<String> scheduled = new java.util.HashSet<>();
        for (SpawnPoint point : points.values()) {
            Location anchor = point.location();
            if (anchor == null) {
                continue;
            }
            World world = anchor.getWorld();
            if (world == null) {
                continue;
            }
            int centreX = anchor.getBlockX() >> 4;
            int centreZ = anchor.getBlockZ() >> 4;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int cx = centreX + dx;
                    int cz = centreZ + dz;
                    // isChunkLoaded first: World#getChunkAt() itself force-loads.
                    if (!world.isChunkLoaded(cx, cz)) {
                        continue;
                    }
                    if (!scheduled.add(world.getName() + ":" + cx + ":" + cz)) {
                        continue; // shared between nearby posts
                    }
                    Chunk chunk = world.getChunkAt(cx, cz);
                    Location taskAnchor = new Location(world, (cx << 4) + 8,
                            world.getMinHeight(), (cz << 4) + 8);
                    plugin.getSched().runAt(plugin, taskAnchor, () -> {
                        try {
                            for (Entity entity : chunk.getEntities()) {
                                if (!(entity instanceof TextDisplay plate) || levelOf(plate) <= 0) {
                                    continue;
                                }
                                Entity vehicle = plate.getVehicle();
                                if (vehicle == null || vehicle.isDead() || !vehicle.isValid()
                                        || levelOf(vehicle) <= 0) {
                                    removeQuietly(plate);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    });
                }
            }
        }
        return scheduled.size();
    }

    /** Starts the periodic orphan sweep (also catches plates left by a crash). */
    public void startOrphanSweeper() {
        long seconds = Math.max(5L, plugin.getConfig().getLong("guardians.orphan-sweep-seconds", 30L));
        plugin.getSched().runAsyncRepeating(plugin,
                () -> plugin.getSched().runGlobal(plugin, this::sweepOrphanNameplates),
                seconds * 1000L, seconds * 1000L);
    }

    /** Retires every live guardian (plugin disable). */
    public void shutdown() {
        for (SpawnPoint point : points.values()) {
            stopWatcher(point);
            despawn(point);
        }
        // Nameplates are non-persistent; the region-safe startup sweep catches
        // anything left by a crash. Do not scan chunks from the disable thread.
    }

    /** Unused helper kept for symmetry with EntityType lookups. */
    @SuppressWarnings("unused")
    private EntityType guardianType() {
        return EntityType.ZOMBIE;
    }
}
