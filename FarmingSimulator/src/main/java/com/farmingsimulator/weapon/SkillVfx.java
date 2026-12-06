package com.farmingsimulator.weapon;

import com.farmingsimulator.FarmingSimulator;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared visual, audio and targeting helpers for the legendary skills.
 *
 * <p>Everything here is deliberately version-tolerant: particles, sounds and
 * potion effects are resolved through the registry with fallbacks, so a rename
 * in a future Minecraft release degrades into "no effect" rather than an
 * exception mid-combat.</p>
 */
public final class SkillVfx {

    private SkillVfx() {
    }

    // ─── Registry-safe lookups ───

    /**
     * Sentinel so ConcurrentHashMap can cache "definitely not available" without
     * allowing null values — an enum constant could never work as a sentinel
     * because every constant is itself resolvable by name.
     */
    private static final Object UNKNOWN = new Object();

    /**
     * Resolves a particle by name, trying each alias in turn.
     *
     * <p>Results are cached: ring and trail helpers call this hundreds of times
     * per second, and an unavailable name used to allocate a fresh
     * {@code IllegalArgumentException} on every single call — pure garbage
     * churn inside combat loops.</p>
     */
    public static Particle particle(String... names) {
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            Object cached = PARTICLE_CACHE.get(name);
            if (cached != null) {
                return cached == UNKNOWN ? null : (Particle) cached;
            }
            Particle resolved = null;
            try {
                resolved = Particle.valueOf(name.toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // try the next spelling
            }
            PARTICLE_CACHE.put(name, resolved == null ? UNKNOWN : (Object) resolved);
            if (resolved != null) {
                return resolved;
            }
        }
        return null;
    }

    private static final java.util.Map<String, Object> PARTICLE_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Resolves a sound by enum name, then by registry key. */
    public static Sound sound(String name) {
        try {
            return Sound.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException renamed) {
            try {
                return Registry.SOUND_EVENT.get(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
            } catch (Throwable unavailable) {
                return null;
            }
        }
    }

    /** Potion types were renamed in 1.20.5 (SLOW → SLOWNESS); try both. */
    public static PotionEffectType potion(String... names) {
        for (String name : names) {
            try {
                PotionEffectType hit = Registry.EFFECT.get(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
                if (hit != null) {
                    return hit;
                }
            } catch (Throwable ignored) {
                // registry shape differs — try the next spelling
            }
        }
        return null;
    }

    public static Material material(String... names) {
        for (String name : names) {
            Material hit = Material.matchMaterial(name);
            if (hit != null) {
                return hit;
            }
        }
        return Material.STONE;
    }

    // ─── Audio ───

    public static void play(Location at, String soundName, float volume, float pitch) {
        Sound resolved = sound(soundName);
        if (resolved != null && at.getWorld() != null) {
            at.getWorld().playSound(at, resolved, volume, pitch);
        }
    }

    // ─── Particles ───

    /** Convenience overload — routes through the typed-safe path. */
    public static void spawn(World world, Particle particle, Location at, int count,
                             double dx, double dy, double dz, double speed) {
        spawn(world, particle, at, count, dx, dy, dz, speed, null);
    }

    /** Immutable dust options, cached by colour+size — rings draw hundreds per second. */
    private static final java.util.Map<String, Particle.DustOptions> DUST_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Coloured dust, the backbone of every skill's palette. */
    public static void dust(World world, Location at, Color color, float size, int count, double spread) {
        Particle dust = particle("DUST", "REDSTONE");
        if (dust == null || world == null) {
            return;
        }
        String cacheKey = color.asRGB() + "|" + size;
        Particle.DustOptions options = DUST_CACHE.get(cacheKey);
        if (options == null) {
            options = new Particle.DustOptions(color, size);
            // Tiny by construction (max ~40 distinct colours in use), but cap it
            // anyway so a pathological palette can never grow unbounded.
            if (DUST_CACHE.size() > 256) {
                DUST_CACHE.clear();
            }
            DUST_CACHE.put(cacheKey, options);
        }
        world.spawnParticle(dust, at, count, spread, spread, spread, 0.0D, options);
    }

    /**
     * Draws a horizontal ring — every skill's ground signature.
     *
     * <p>Reuses one scratch {@link Location} instead of cloning per point: God
     * Lightning draws 96 points every tick, so the old version allocated ~5,760
     * Location objects per second of storm. Coordinates are identical, so the
     * visual does not change at all.</p>
     */
    public static void ring(World world, Location centre, double radius, int points,
                            Color color, float size) {
        if (points <= 0 || world == null) {
            return;
        }
        Location spot = centre.clone();
        double baseY = centre.getY() + 0.05D;
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2 / points) * i;
            spot.setX(centre.getX() + Math.cos(angle) * radius);
            spot.setY(baseY);
            spot.setZ(centre.getZ() + Math.sin(angle) * radius);
            dust(world, spot, color, size, 1, 0.0D);
        }
    }

    /** Draws a vertical arc — the slash trails of Twin Fang. */
    public static void arc(World world, Location origin, Vector direction, double radius,
                           int points, double tilt, Color color, float size) {
        Vector forward = direction.clone().setY(0).normalize();
        Vector side = new Vector(-forward.getZ(), 0, forward.getX());
        for (int i = 0; i <= points; i++) {
            double t = (double) i / points;
            double angle = Math.PI * (t - 0.5D);
            Vector offset = forward.clone().multiply(Math.cos(angle) * radius)
                    .add(side.clone().multiply(Math.sin(angle) * radius * tilt))
                    .add(new Vector(0, Math.sin(t * Math.PI) * radius * 0.45D, 0));
            dust(world, origin.clone().add(offset), color, size, 1, 0.0D);
        }
    }

    /**
     * The signature <b>space-tear</b> slash: a jagged rift torn through the air.
     *
     * <p>Three layers sell the illusion — a bright white core that defines the
     * cut, a coloured aura that bleeds outward, and a sparse scatter of void
     * specks spilling out of the wound. The core is deliberately drawn with a
     * slight per-point jitter so the rift looks torn rather than painted.</p>
     *
     * @param origin the midpoint of the tear, usually chest height
     * @param facing direction the slash travels
     * @param length how far the rift reaches
     * @param aura   the colour bleeding from the wound
     */
    public static void spaceTear(World world, Location origin, Vector facing,
                                 double length, Color aura) {
        if (world == null) {
            return;
        }
        Vector forward = facing.clone().setY(0);
        if (forward.lengthSquared() < 1.0E-4D) {
            forward = new Vector(0, 0, 1);
        }
        forward.normalize();
        Vector side = new Vector(-forward.getZ(), 0, forward.getX());

        java.util.concurrent.ThreadLocalRandom random = java.util.concurrent.ThreadLocalRandom.current();
        int points = 22;

        for (int i = 0; i <= points; i++) {
            double t = (double) i / points;
            double angle = Math.PI * (t - 0.5D);

            // Crescent sweep, widest in the middle, with a torn edge.
            double reach = length * Math.cos(angle * 0.85D);
            double jitter = (random.nextDouble() - 0.5D) * 0.16D;
            Vector offset = forward.clone().multiply(reach * 0.55D)
                    .add(side.clone().multiply(Math.sin(angle) * length))
                    .add(new Vector(jitter, Math.sin(t * Math.PI) * length * 0.42D + jitter, jitter));
            Location spot = origin.clone().add(offset);

            dust(world, spot, Color.WHITE, 1.35F, 1, 0.0D);            // the cut itself
            dust(world, spot, aura, 0.9F, 1, 0.07D);                   // bleeding aura

            // Void specks leak out of the rift every few points.
            if (i % 4 == 0) {
                spawn(world, particle("REVERSE_PORTAL", "PORTAL"), spot, 2, 0.05D, 0.12D, 0.05D, 0.02D, null);
            }
        }

        // A hard flash right at the heart of the tear.
        Location heart = origin.clone().add(forward.clone().multiply(length * 0.5D));
        spawn(world, particle("FLASH", "END_ROD"), heart, 1, 0.0D, 0.0D, 0.0D, 0.0D, null);
        dust(world, heart, Color.WHITE, 1.8F, 4, 0.18D);
        spawn(world, particle("SWEEP_ATTACK", "CRIT"), heart, 1, 0.0D, 0.0D, 0.0D, 0.0D, null);
    }

    /**
     * The universally safe particle spawn.
     *
     * <p>Some particles are <i>typed</i> — {@code DUST} demands a
     * {@link Particle.DustOptions}, {@code BLOCK_CRUMBLE} demands a
     * {@link org.bukkit.block.data.BlockData} — and feeding one into the
     * data-less overload throws {@code IllegalArgumentException}, which is
     * exactly the crash that was seen. This overload routes every typed
     * particle through its proper data-aware call and silently skips names the
     * registry does not know, so a skill can never break a combat tick.</p>
     */
    public static void spawn(World world, Particle particle, Location at, int count,
                             double dx, double dy, double dz, double speed, Object data) {
        if (particle == null || world == null) {
            return;
        }
        try {
            if (data != null) {
                spawnRaw(world, particle, at, count, dx, dy, dz, speed, data);
                return;
            }
            // Typed particles carry their own sensible default instead of crashing.
            if (particle == Particle.DUST) {
                spawnRaw(world, particle, at, count, dx, dy, dz, 0.0D,
                        new Particle.DustOptions(Color.WHITE, 1.0F));
            } else if (particle == Particle.BLOCK_CRUMBLE
                    || particle.name().startsWith("BLOCK_")) {
                spawnRaw(world, particle, at, count, dx, dy, dz, speed,
                        org.bukkit.block.data.BlockData.class.cast(Material.STONE.createBlockData()));
            } else if (particle == Particle.ITEM) {
                return; // no sensible default item — supply one via data
            } else {
                world.spawnParticle(particle, at, count, dx, dy, dz, speed);
            }
        } catch (Throwable silhouette) {
            // An unknown particle must never become an exception mid-combat.
        }
    }

    /** The single particle call every helper funnels through. */
    private static void spawnRaw(World world, Particle particle, Location location,
                                 int count, double dx, double dy, double dz,
                                 double speed, Object data) {
        world.spawnParticle(particle, location, count, dx, dy, dz, speed, data);
    }

    // ─── Item displays ───

    /**
     * Spawns a smooth, non-persistent {@link ItemDisplay} used as skill scenery.
     *
     * <p>Interpolation is pre-armed so later {@code setTransformation} calls glide
     * instead of snapping — that is what makes the effects feel fluid.</p>
     */
    public static ItemDisplay display(World world, Location at, Material material,
                                      float scale, boolean glowing, Color glowColor) {
        try {
            return world.spawn(at, ItemDisplay.class, entity -> {
                entity.setItemStack(new ItemStack(material));
                entity.setBillboard(Display.Billboard.FIXED);
                entity.setTransformation(new Transformation(
                        new Vector3f(),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F),
                        new Vector3f(scale, scale, scale),
                        new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
                entity.setInterpolationDuration(2);
                entity.setTeleportDuration(2); // smooth movement between ticks
                entity.setPersistent(false);
                entity.setViewRange(1.2F);
                if (glowing) {
                    entity.setGlowing(true);
                    if (glowColor != null) {
                        entity.setGlowColorOverride(glowColor);
                    }
                }
            });
        } catch (Throwable failed) {
            return null;
        }
    }

    /** Re-orients a display, letting the client interpolate the change. */
    public static void orient(ItemDisplay display, Vector3f translation, AxisAngle4f rotation, float scale) {
        if (display == null || !display.isValid()) {
            return;
        }
        display.setInterpolationDelay(0);
        display.setTransformation(new Transformation(
                translation,
                rotation,
                new Vector3f(scale, scale, scale),
                new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F)));
    }

    public static void remove(Entity entity) {
        try {
            if (entity != null && entity.isValid()) {
                entity.remove();
            }
        } catch (Throwable ignored) {
            // already gone
        }
    }

    // ─── Targeting ───

    /** Every hostile-eligible living entity within {@code radius} of {@code centre}. */
    public static List<LivingEntity> targets(FarmingSimulator plugin, Player caster,
                                             Location centre, double radius) {
        List<LivingEntity> found = new ArrayList<>();
        if (centre.getWorld() == null) {
            return found;
        }
        for (Entity entity : centre.getWorld().getNearbyEntities(centre, radius, radius, radius)) {
            if (!(entity instanceof LivingEntity living) || living.equals(caster) || living.isDead()) {
                continue;
            }
            if (living instanceof Player victim) {
                // Respect the plugin's own PvP zoning and any WorldGuard region.
                if (plugin.getZoneService().judge(caster, victim)
                        != com.farmingsimulator.manager.ZoneService.PvpVerdict.ALLOWED) {
                    continue;
                }
            }
            found.add(living);
        }
        return found;
    }

    /** Nearest valid target, or null. */
    public static LivingEntity nearest(FarmingSimulator plugin, Player caster,
                                       Location centre, double radius) {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity candidate : targets(plugin, caster, centre, radius)) {
            double distance = candidate.getLocation().distanceSquared(centre);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = candidate;
            }
        }
        return best;
    }

    /** Applies damage with proper attribution so death messages read correctly. */
    public static void hurt(LivingEntity victim, Player caster, double damage) {
        try {
            victim.damage(damage, caster);
        } catch (Throwable ignored) {
            // victim became invalid between tick and strike
        }
    }

    public static void effect(LivingEntity victim, PotionEffectType type, int ticks, int amplifier) {
        if (type != null) {
            victim.addPotionEffect(new PotionEffect(type, ticks, amplifier, false, true, true));
        }
    }
}
