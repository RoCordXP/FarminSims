package com.farmingsimulator.weapon.skills;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.weapon.SkillRunner;
import com.farmingsimulator.weapon.SkillVfx;
import com.farmingsimulator.weapon.WeaponSkill;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Soul Harvest</b> — the reaper's showpiece, rebuilt.
 *
 * <h3>Four clean acts</h3>
 * <ol>
 *   <li><b>Summon</b> — a double sigil etches itself into the ground while
 *       wisps rise out of it one at a time, each with its own little chime.</li>
 *   <li><b>Orbit</b> — the wisps circle the reaper on a tilted ring, bobbing
 *       gently, waiting to be loosed.</li>
 *   <li><b>Reap</b> — one by one they peel away, dive at a target, strike, and
 *       curve home carrying a stolen fragment.</li>
 *   <li><b>Return</b> — a single closing bloom, then silence.</li>
 * </ol>
 *
 * <p>Particle output is deliberately lean: the sigil redraws on a slow cadence,
 * trails emit a single speck, and nothing is drawn at all once the performance
 * is over — the runner cancels itself, which is what the previous version
 * failed to do.</p>
 */
public final class SoulHarvest {

    private static final Color SOUL_BLUE = Color.fromRGB(0x4F, 0xE3, 0xFF);
    private static final Color SOUL_VIOLET = Color.fromRGB(0xA8, 0x6B, 0xFF);
    private static final Color SOUL_PALE = Color.fromRGB(0xD9, 0xE8, 0xFF);

    /** Where a wisp is in its life. */
    private enum Stage { RISING, ORBIT, DIVING, RETURNING, SPENT }

    private static final class Wisp {
        final ItemDisplay display;
        final double phase;
        Stage stage = Stage.RISING;
        Location position;
        LivingEntity prey;
        boolean carrying;

        Wisp(ItemDisplay display, Location position, double phase) {
            this.display = display;
            this.position = position;
            this.phase = phase;
        }
    }

    private SoulHarvest() {
    }

    public static void cast(FarmingSimulator plugin, Player caster, WeaponSkill skill, double power) {
        Location origin = caster.getLocation().clone();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        final double radius = plugin.skills().radius(skill);
        final int duration = plugin.skills().duration(skill);
        final double damage = plugin.skills().damage(skill) * power;
        final int wispCount = Math.max(3, plugin.skills().option(skill, "wisps", 5));
        final double healPerSoul = plugin.skills().option(skill, "heal-per-soul", 1.5D);

        final Material wispItem = SkillVfx.material("SOUL_LANTERN", "SKELETON_SKULL", "GLOWSTONE_DUST");
        final Particle soulFire = SkillVfx.particle("SOUL_FIRE_FLAME", "FLAME");
        final Particle soulPuff = SkillVfx.particle("SOUL", "SMOKE");

        SkillVfx.play(origin, "PARTICLE_SOUL_ESCAPE", 1.0F, 0.75F);
        SkillVfx.play(origin, "BLOCK_SCULK_CATALYST_BLOOM", 0.9F, 0.8F);

        final List<Wisp> wisps = new ArrayList<>();
        final int[] collected = {0};

        // Timeline: wisps rise over the first act, orbit, then dive in sequence.
        final int riseEnd = Math.min(16, duration / 4);
        final int orbitEnd = Math.min(riseEnd + 14, duration / 2);

        new SkillRunner(plugin, origin, duration) {
            @Override
            protected boolean step(int t) {
                if (!caster.isOnline()) {
                    return false;
                }
                Location anchor = caster.getLocation();

                // ── The sigil: two counter-rotating rings, redrawn sparingly ──
                if (t % 4 == 0) {
                    double spin = t * 0.06D;
                    sigil(world, anchor, radius * 0.34D, 12, spin, SOUL_VIOLET, 1.1F);
                    sigil(world, anchor, radius * 0.5D, 16, -spin * 0.7D, SOUL_BLUE, 0.85F);
                }

                // ── Act 1: wisps rise out of the sigil, one at a time ──
                if (t < riseEnd && wisps.size() < wispCount && t % 3 == 0) {
                    double phase = (Math.PI * 2 / wispCount) * wisps.size();
                    Location birth = anchor.clone().add(
                            Math.cos(phase) * radius * 0.3D, 0.1D, Math.sin(phase) * radius * 0.3D);
                    ItemDisplay display = SkillVfx.display(world, birth, wispItem, 0.5F, true, SOUL_BLUE);
                    if (display != null) {
                        wisps.add(new Wisp(display, birth, phase));
                        SkillVfx.spawn(world, soulPuff, birth, 4, 0.12D, 0.05D, 0.12D, 0.02D);
                        SkillVfx.play(birth, "BLOCK_AMETHYST_BLOCK_CHIME", 0.6F, 1.5F + wisps.size() * 0.1F);
                    }
                }

                boolean anyAlive = false;
                for (int i = 0; i < wisps.size(); i++) {
                    Wisp wisp = wisps.get(i);
                    if (wisp.stage == Stage.SPENT || wisp.display == null || !wisp.display.isValid()) {
                        continue;
                    }
                    anyAlive = true;

                    switch (wisp.stage) {
                        case RISING -> {
                            // Float up out of the ground, then settle into orbit.
                            double climb = Math.min(1.25D, (wisp.position.getY()
                                    - anchor.getY()) + 0.14D);
                            wisp.position = anchor.clone().add(
                                    Math.cos(wisp.phase) * radius * 0.3D,
                                    climb,
                                    Math.sin(wisp.phase) * radius * 0.3D);
                            move(wisp, t);
                            if (climb >= 1.2D) {
                                wisp.stage = Stage.ORBIT;
                            }
                        }
                        case ORBIT -> {
                            // A tilted, gently bobbing ring around the reaper.
                            double angle = wisp.phase + t * 0.14D;
                            double bob = Math.sin(t * 0.16D + wisp.phase) * 0.28D;
                            wisp.position = anchor.clone().add(
                                    Math.cos(angle) * radius * 0.42D,
                                    1.25D + bob,
                                    Math.sin(angle) * radius * 0.42D);
                            move(wisp, t);
                            // Loosed in sequence so the reap reads as a volley.
                            if (t >= orbitEnd + i * 4) {
                                wisp.prey = SkillVfx.nearest(farm(), caster, anchor, radius);
                                if (wisp.prey != null) {
                                    wisp.stage = Stage.DIVING;
                                    SkillVfx.play(wisp.position, "ENTITY_VEX_CHARGE", 0.7F, 1.3F);
                                }
                            }
                        }
                        case DIVING -> {
                            LivingEntity prey = wisp.prey;
                            if (prey == null || prey.isDead() || !prey.isValid()) {
                                wisp.stage = Stage.RETURNING;
                                break;
                            }
                            Location aim = prey.getLocation().add(0, 1.1D, 0);
                            Vector step = aim.toVector().subtract(wisp.position.toVector());
                            if (step.length() < 1.0D) {
                                SkillVfx.hurt(prey, caster, damage);
                                SkillVfx.effect(prey, SkillVfx.potion("wither"), 60, 0);
                                wisp.carrying = true;
                                wisp.stage = Stage.RETURNING;
                                SkillVfx.spawn(world, soulPuff, aim, 7, 0.22D, 0.3D, 0.22D, 0.03D);
                                SkillVfx.dust(world, aim, SOUL_VIOLET, 1.5F, 5, 0.3D);
                                SkillVfx.play(aim, "ENTITY_VEX_DEATH", 0.85F, 0.8F);
                                break;
                            }
                            glide(wisp, step, 0.85D, t);
                        }
                        case RETURNING -> {
                            Location home = anchor.clone().add(0, 1.3D, 0);
                            Vector back = home.toVector().subtract(wisp.position.toVector());
                            if (back.length() < 0.9D) {
                                if (wisp.carrying) {
                                    collected[0]++;
                                    SkillVfx.dust(world, home, SOUL_PALE, 1.3F, 4, 0.2D);
                                    SkillVfx.play(home, "ENTITY_EXPERIENCE_ORB_PICKUP", 0.65F, 0.6F);
                                }
                                SkillVfx.remove(wisp.display);
                                wisp.stage = Stage.SPENT;
                                break;
                            }
                            glide(wisp, back, 0.72D, t);
                        }
                        default -> {
                        }
                    }

                    // One speck of trail per wisp, every other tick.
                    if (t % 2 == 0 && wisp.stage != Stage.SPENT) {
                        SkillVfx.spawn(world, soulFire, wisp.position, 1, 0.02D, 0.02D, 0.02D, 0.0D);
                        SkillVfx.dust(world, wisp.position,
                                wisp.carrying ? SOUL_VIOLET : SOUL_BLUE, 0.75F, 1, 0.03D);
                    }
                }

                // Every wisp is home and the summon act is over — wrap up early.
                return !(t > orbitEnd && !anyAlive);
            }

            @Override
            protected void finish() {
                // Runs exactly once, then the task is cancelled for good.
                wisps.forEach(w -> SkillVfx.remove(w.display));
                if (!caster.isOnline()) {
                    return;
                }
                Location anchor = caster.getLocation();
                int souls = collected[0];
                if (souls <= 0) {
                    SkillVfx.play(anchor, "BLOCK_SCULK_CATALYST_BREAK", 0.6F, 1.1F);
                    return;
                }
                heal(caster, souls * healPerSoul);

                // A single closing bloom — not a per-tick loop.
                Location heart = anchor.clone().add(0, 1.1D, 0);
                for (int ring = 1; ring <= 3; ring++) {
                    SkillVfx.ring(world, anchor, 0.6D * ring, 16,
                            ring % 2 == 0 ? SOUL_VIOLET : SOUL_BLUE, 1.0F);
                }
                SkillVfx.dust(world, heart, SOUL_PALE, 1.5F, 10, 0.4D);
                SkillVfx.spawn(world, SkillVfx.particle("SOUL", "SMOKE"), heart, 8,
                        0.3D, 0.4D, 0.3D, 0.02D);
                SkillVfx.play(anchor, "ENTITY_PLAYER_LEVELUP", 0.8F, 1.7F);
                SkillVfx.play(anchor, "BLOCK_AMETHYST_BLOCK_RESONATE", 0.8F, 1.2F);
            }
        }.start();
    }

    // ─── Helpers ───

    /** A ring of discrete runes rather than a solid circle — cheaper and sharper. */
    private static void sigil(World world, Location centre, double radius, int runes,
                              double spin, Color color, float size) {
        for (int i = 0; i < runes; i++) {
            double angle = (Math.PI * 2 / runes) * i + spin;
            Location spot = centre.clone().add(
                    Math.cos(angle) * radius, 0.06D, Math.sin(angle) * radius);
            SkillVfx.dust(world, spot, color, size, 1, 0.0D);
        }
    }

    /** Teleports the display and keeps it spinning smoothly. */
    private static void move(Wisp wisp, int tick) {
        wisp.display.teleport(wisp.position);
        SkillVfx.orient(wisp.display, new Vector3f(),
                new AxisAngle4f(tick * 0.2F, 0.0F, 1.0F, 0.0F), 0.5F);
    }

    /** Moves along {@code step}, facing the direction of travel. */
    private static void glide(Wisp wisp, Vector step, double speed, int tick) {
        Vector delta = step.clone().normalize().multiply(Math.min(speed, step.length()));
        wisp.position = wisp.position.clone().add(delta);
        wisp.display.teleport(wisp.position);
        float yaw = (float) Math.atan2(-delta.getX(), delta.getZ());
        SkillVfx.orient(wisp.display, new Vector3f(),
                new AxisAngle4f(yaw, 0.0F, 1.0F, 0.0F), 0.5F);
    }

    private static void heal(Player caster, double amount) {
        try {
            double max = caster.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
            caster.setHealth(Math.min(caster.getHealth() + amount, max));
        } catch (Throwable ignored) {
            // attribute renamed on this build — skip the heal rather than throw
        }
    }
}
