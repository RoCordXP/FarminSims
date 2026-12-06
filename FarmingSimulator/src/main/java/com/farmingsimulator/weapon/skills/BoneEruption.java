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
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * <b>Bone Eruption</b> — the necromancer's calling card.
 *
 * <p>Bone spears tear up out of the soil in a widening ring, hang for a beat,
 * then lock onto the nearest living thing and streak toward it. Each impact
 * shatters into bone meal dust, bites for damage and leaves the victim limping
 * under a heavy slow.</p>
 */
public final class BoneEruption {

    private static final Color PALE = Color.fromRGB(0xE6, 0xE0, 0xC8);
    private static final Color SICK = Color.fromRGB(0x9A, 0xB0, 0x7A);

    /** One spear: its display, its flight state and whether it already hit. */
    private static final class Spear {
        final ItemDisplay display;
        Location position;
        LivingEntity target;
        boolean launched;
        boolean spent;

        Spear(ItemDisplay display, Location position) {
            this.display = display;
            this.position = position;
        }
    }

    private BoneEruption() {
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
        final int count = Math.max(4, plugin.skills().option(skill, "spears", 8));

        final Material boneItem = SkillVfx.material("BONE", "STICK");
        final Particle crumble = SkillVfx.particle("BLOCK_CRUMBLE", "CRIT");
        final Particle soul = SkillVfx.particle("SOUL", "SMOKE");

        SkillVfx.play(origin, "ENTITY_SKELETON_HURT", 1.0F, 0.6F);
        SkillVfx.play(origin, "BLOCK_ROOTED_DIRT_BREAK", 1.0F, 0.7F);

        final List<Spear> spears = new ArrayList<>();
        final Set<LivingEntity> struck = new HashSet<>();

        new SkillRunner(plugin, origin, duration) {
            @Override
            protected boolean step(int t) {
                if (!caster.isOnline()) {
                    return false;
                }

                // Phase 1 — spears burst out of the ground, one every other tick.
                if (t < count * 2 && t % 2 == 0) {
                    int index = t / 2;
                    double angle = (Math.PI * 2 / count) * index;
                    double distance = 1.8D + (radius - 1.8D) * (index / (double) count);
                    Location spot = origin.clone().add(
                            Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
                    spot.setY(world.getHighestBlockYAt(spot) + 0.1D);

                    ItemDisplay bone = SkillVfx.display(world, spot, boneItem, 1.1F, true, PALE);
                    if (bone != null) {
                        spears.add(new Spear(bone, spot));
                    }
                    SkillVfx.spawn(world, crumble, spot, 18, 0.25D, 0.1D, 0.25D, 0.06D);
                    SkillVfx.dust(world, spot, PALE, 1.3F, 12, 0.3D);
                    SkillVfx.play(spot, "ENTITY_SKELETON_STEP", 1.0F, 0.5F);
                }

                // Phase 2 — rise, aim, then home in.
                Iterator<Spear> iterator = spears.iterator();
                while (iterator.hasNext()) {
                    Spear spear = iterator.next();
                    if (spear.spent || spear.display == null || !spear.display.isValid()) {
                        continue;
                    }
                    int age = t - spears.indexOf(spear) * 2;

                    if (!spear.launched) {
                        // Climb out of the earth, spinning upright.
                        float lift = Math.min(1.4F, age * 0.18F);
                        SkillVfx.orient(spear.display, new Vector3f(0.0F, lift, 0.0F),
                                new AxisAngle4f(age * 0.35F, 0.2F, 1.0F, 0.0F), 1.1F);
                        if (age >= 8) {
                            spear.target = SkillVfx.nearest(plugin, caster,
                                    spear.position, radius * 2.2D);
                            spear.launched = true;
                            SkillVfx.play(spear.position, "ENTITY_ARROW_SHOOT", 0.8F, 0.7F);
                        }
                        continue;
                    }

                    LivingEntity target = spear.target;
                    if (target == null || target.isDead() || !target.isValid()) {
                        SkillVfx.remove(spear.display);
                        spear.spent = true;
                        iterator.remove();
                        continue;
                    }

                    // Homing flight — a fast, readable arc toward the chest.
                    Location aim = target.getLocation().add(0, 1.0D, 0);
                    Vector step = aim.toVector().subtract(spear.position.toVector());
                    double remaining = step.length();
                    if (remaining < 1.1D) {
                        SkillVfx.hurt(target, caster, damage);
                        SkillVfx.effect(target, SkillVfx.potion("slowness", "slow"), 100, 2);
                        struck.add(target);
                        SkillVfx.spawn(world, crumble, aim, 24, 0.3D, 0.3D, 0.3D, 0.1D);
                        SkillVfx.dust(world, aim, SICK, 1.5F, 18, 0.4D);
                        SkillVfx.play(aim, "ENTITY_SKELETON_DEATH", 0.9F, 1.2F);
                        SkillVfx.remove(spear.display);
                        spear.spent = true;
                        iterator.remove();
                        continue;
                    }

                    step.normalize().multiply(Math.min(0.85D, remaining));
                    spear.position = spear.position.clone().add(step);
                    spear.display.teleport(spear.position);

                    // Point the bone along its flight path.
                    float yaw = (float) Math.atan2(-step.getX(), step.getZ());
                    SkillVfx.orient(spear.display, new Vector3f(),
                            new AxisAngle4f(yaw, 0.0F, 1.0F, 0.0F), 1.1F);
                    if (t % 2 == 0) {
                        SkillVfx.spawn(world, soul, spear.position, 1, 0.03D, 0.03D, 0.03D, 0.0D);
                        SkillVfx.dust(world, spear.position, PALE, 0.85F, 1, 0.05D);
                    }
                }
                // Finish early once every spear has landed or expired.
                return !(t > count * 2 + 10 && spears.isEmpty());
            }

            @Override
            protected void finish() {
                spears.forEach(s -> SkillVfx.remove(s.display));
                spears.clear();
            }
        }.start();
    }
}
