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
import java.util.List;
import java.util.Set;

/**
 * <b>Twin Fang</b> — the dual-blade art, and the only skill that reads the
 * <i>other</i> hand.
 *
 * <h3>One blade — Crescent Fang (50%)</h3>
 * <p>A single jade crescent sweeps forward. One blade display rides the arc,
 * half the damage, half the reach.</p>
 *
 * <h3>Two blades — Crossing Fang (100%)</h3>
 * <p>Hold the skill in <b>both hands</b> and the art completes: two blades
 * carve an X through the air in opposite directions, the palette deepens into
 * emerald and venom lime, the slash lands twice, and the finish detonates a
 * shockwave ring that staggers everything caught in the cross.</p>
 */
public final class TwinFang {

    /** Single blade — a calm jade crescent. */
    private static final Color SOLO = Color.fromRGB(0x4F, 0xE3, 0x8A);
    /** Twin blades, first fang — deep emerald. */
    private static final Color DUAL_A = Color.fromRGB(0x2E, 0xD1, 0x55);
    /** Twin blades, second fang — bright venom lime, so the X reads clearly. */
    private static final Color DUAL_B = Color.fromRGB(0xB6, 0xFF, 0x4F);

    private TwinFang() {
    }

    /**
     * @param dual true when the player wields the skill in both hands — this is
     *             what unlocks the full performance
     */
    public static void cast(FarmingSimulator plugin, Player caster, WeaponSkill skill,
                            double power, boolean dual) {
        Location origin = caster.getLocation().clone().add(0, 1.1D, 0);
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        final double radius = plugin.skills().radius(skill) * (dual ? 1.45D : 1.0D);
        final double damage = plugin.skills().damage(skill) * power * (dual ? 1.0D : 0.5D);
        final int duration = dual ? plugin.skills().duration(skill) : plugin.skills().duration(skill) / 2;
        final int sweeps = dual ? 2 : 1;

        final Vector facing = caster.getLocation().getDirection().setY(0).normalize();
        final Material bladeItem = SkillVfx.material(
                dual ? "NETHERITE_SWORD" : "DIAMOND_SWORD", "IRON_SWORD", "STICK");

        final Particle sweepParticle = SkillVfx.particle("SWEEP_ATTACK", "CRIT");
        // Green-tinted sparks keep the whole art in one palette.
        final Particle spark = SkillVfx.particle("HAPPY_VILLAGER", "COMPOSTER", "CRIT");

        SkillVfx.play(origin, dual ? "ENTITY_PLAYER_ATTACK_CRIT" : "ENTITY_PLAYER_ATTACK_SWEEP",
                1.0F, dual ? 0.8F : 1.3F);
        if (dual) {
            SkillVfx.play(origin, "ITEM_TRIDENT_RIPTIDE_3", 0.9F, 1.1F);
        }

        // One blade display per sweep, each riding its own arc.
        List<ItemDisplay> blades = new ArrayList<>();
        for (int i = 0; i < sweeps; i++) {
            ItemDisplay blade = SkillVfx.display(world, origin, bladeItem, 1.3F, true,
                    dual ? (i == 0 ? DUAL_A : DUAL_B) : SOLO);
            if (blade != null) {
                blades.add(blade);
            }
        }

        final Set<LivingEntity> hit = new HashSet<>();

        new SkillRunner(plugin, origin, duration) {
            @Override
            protected boolean step(int t) {
                if (!caster.isOnline()) {
                    return false;
                }
                double progress = Math.min(1.0D, t / (double) Math.max(1, duration - 6));

                for (int i = 0; i < blades.size(); i++) {
                    // Sweep 0 runs left→right, sweep 1 mirrors it for the X.
                    int direction = (i == 0) ? 1 : -1;
                    double angle = (progress - 0.5D) * Math.PI * 1.15D * direction;
                    double tilt = dual ? (i == 0 ? 0.55D : -0.55D) : 0.25D;

                    Vector side = new Vector(-facing.getZ(), 0, facing.getX());
                    Vector offset = facing.clone().multiply(Math.cos(angle) * radius * 0.75D)
                            .add(side.clone().multiply(Math.sin(angle) * radius))
                            .add(new Vector(0, Math.sin(progress * Math.PI) * radius * tilt, 0));
                    Location spot = origin.clone().add(offset);

                    ItemDisplay blade = blades.get(i);
                    blade.teleport(spot);
                    SkillVfx.orient(blade, new Vector3f(),
                            new AxisAngle4f((float) (angle * 2.2D + i * Math.PI),
                                    0.25F, 0.0F, 1.0F), 1.3F);

                    Color trail = dual ? (i == 0 ? DUAL_A : DUAL_B) : SOLO;
                    SkillVfx.arc(world, origin, facing.clone().multiply(direction),
                            radius * progress, 26, tilt, trail, 1.2F);
                    SkillVfx.dust(world, spot, trail, 1.5F, 6, 0.12D);
                    SkillVfx.spawn(world, spark, spot, 3, 0.06D, 0.06D, 0.06D, 0.02D);
                }

                // The blades bite at the midpoint of the sweep.
                if (t == duration / 2) {
                    SkillVfx.spawn(world, sweepParticle, origin.clone().add(
                            facing.clone().multiply(radius * 0.6D)), dual ? 6 : 3,
                            0.6D, 0.3D, 0.6D, 0.0D);
                    for (LivingEntity victim : SkillVfx.targets(plugin, caster, origin, radius)) {
                        if (!hit.add(victim)) {
                            continue;
                        }
                        SkillVfx.hurt(victim, caster, damage);
                        if (dual) {
                            // The second fang lands a beat later for the combo feel.
                            SkillVfx.effect(victim, SkillVfx.potion("weakness"), 80, 1);
                            victim.setVelocity(victim.getLocation().toVector()
                                    .subtract(origin.toVector()).setY(0.42D).normalize()
                                    .multiply(0.55D));
                        }
                    }
                }

                // Dual finisher: a crimson shockwave ring.
                if (dual && t == duration - 4) {
                    SkillVfx.play(origin, "ENTITY_GENERIC_EXPLODE", 0.8F, 1.6F);
                    SkillVfx.play(origin, "BLOCK_AZALEA_LEAVES_BREAK", 1.0F, 0.8F);
                    for (int r = 1; r <= 3; r++) {
                        SkillVfx.ring(world, caster.getLocation(), radius * (r / 3.0D),
                                48, r % 2 == 0 ? DUAL_B : DUAL_A, 1.3F);
                    }
                    for (LivingEntity victim : SkillVfx.targets(plugin, caster,
                            caster.getLocation(), radius)) {
                        SkillVfx.hurt(victim, caster, damage * 0.6D);
                        SkillVfx.effect(victim, SkillVfx.potion("slowness", "slow"), 60, 2);
                    }
                }
                return true;
            }

            @Override
            protected void finish() {
                blades.forEach(SkillVfx::remove);
            }
        }.start();
    }
}
