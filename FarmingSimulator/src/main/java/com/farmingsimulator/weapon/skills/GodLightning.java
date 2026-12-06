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
import org.bukkit.potion.PotionEffectType;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * <b>God Lightning</b> — the storm caller.
 *
 * <p>A radiant ring snaps open around the wielder. Everything caught inside is
 * <i>frozen solid</i> — rooted, frosted and unable to retaliate — while bolts
 * hammer the circle for three full seconds. Four amethyst shards orbit the
 * caster as floating conduits, rising and spinning as the storm builds.</p>
 *
 * <p>Passive: while the weapon carries this skill every swing leaves a white
 * crescent trail (see {@code WeaponSkillListener}).</p>
 */
public final class GodLightning {

    private static final Color CORE = Color.fromRGB(0xE8, 0xF4, 0xFF);
    private static final Color ARC = Color.fromRGB(0x7F, 0xC8, 0xFF);

    private GodLightning() {
    }

    public static void cast(FarmingSimulator plugin, Player caster, WeaponSkill skill, double power) {
        Location centre = caster.getLocation().clone();
        World world = centre.getWorld();
        if (world == null) {
            return;
        }

        final double radius = plugin.skills().radius(skill);
        final int duration = plugin.skills().duration(skill);
        final double damage = plugin.skills().damage(skill) * power;

        SkillVfx.play(centre, "ITEM_TRIDENT_THUNDER", 1.0F, 1.4F);
        SkillVfx.play(centre, "BLOCK_BEACON_ACTIVATE", 0.9F, 1.8F);

        // Four amethyst conduits orbiting the caster.
        Material conduit = SkillVfx.material("AMETHYST_SHARD", "QUARTZ", "DIAMOND");
        List<ItemDisplay> orbs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ItemDisplay orb = SkillVfx.display(world,
                    centre.clone().add(0, 1.0D, 0), conduit, 0.7F, true, CORE);
            if (orb != null) {
                orbs.add(orb);
            }
        }

        final Particle flash = SkillVfx.particle("ELECTRIC_SPARK", "END_ROD");
        final Particle frost = SkillVfx.particle("SNOWFLAKE", "CLOUD");

        new SkillRunner(plugin, centre, duration) {
            /** Victim list refreshed every 3 ticks — never a scan per tick. */
            private List<LivingEntity> victimCache = new ArrayList<>();

            @Override
            protected boolean step(int t) {
                if (!caster.isOnline()) {
                    return false;
                }

                // Expanding then steady ring, drawn every tick for a solid look.
                double growth = Math.min(1.0D, t / 8.0D);
                double live = radius * growth;
                SkillVfx.ring(world, centre, live, 56, CORE, 1.1F);
                SkillVfx.ring(world, centre, live * 0.72D, 40, ARC, 0.8F);

                // Conduits orbit, climb and spin.
                for (int i = 0; i < orbs.size(); i++) {
                    double angle = (Math.PI * 2 / orbs.size()) * i + t * 0.22D;
                    float lift = (float) (1.0D + Math.sin(t * 0.18D + i) * 0.35D);
                    SkillVfx.orient(orbs.get(i), new Vector3f(
                                    (float) (Math.cos(angle) * radius * 0.45D),
                                    lift,
                                    (float) (Math.sin(angle) * radius * 0.45D)),
                            new AxisAngle4f((float) (t * 0.3D), 0.0F, 1.0F, 0.0F), 0.7F);
                }

                // Freeze everything inside the circle, every tick so it never lapses.
                // World#getNearbyEntities is a full region scan: refresh the
                // victim list every 3 ticks instead of every tick — the freeze
                // still applies continuously to the cached list, and one stale
                // frame during a 3-second storm is imperceptible.
                if (t % 3 == 0) {
                    victimCache = SkillVfx.targets(plugin, caster, centre, live);
                }
                List<LivingEntity> caught = victimCache;
                for (LivingEntity victim : caught) {
                    SkillVfx.effect(victim, SkillVfx.potion("slowness", "slow"), 25, 6);
                    SkillVfx.effect(victim, SkillVfx.potion("mining_fatigue", "slow_digging"), 25, 3);
                    SkillVfx.effect(victim, SkillVfx.potion("jump_boost", "jump"), 25, 128);
                    try {
                        victim.setFreezeTicks(Math.min(victim.getMaxFreezeTicks(),
                                victim.getFreezeTicks() + 12));
                    } catch (Throwable ignored) {
                        // older build without the freeze API
                    }
                    SkillVfx.spawn(world, frost, victim.getLocation().add(0, 1.0D, 0), 6,
                            0.3D, 0.6D, 0.3D, 0.01D);
                }

                // Bolts land every half second.
                if (t % 10 == 0 && t > 6) {
                    for (int strike = 0; strike < 2; strike++) {
                        double angle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                        double distance = ThreadLocalRandom.current().nextDouble(live);
                        Location spot = centre.clone().add(
                                Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
                        world.strikeLightningEffect(spot);
                        SkillVfx.spawn(world, flash, spot.clone().add(0, 1.0D, 0), 30,
                                0.2D, 1.2D, 0.2D, 0.08D);
                        SkillVfx.dust(world, spot.clone().add(0, 0.5D, 0), CORE, 1.4F, 20, 0.5D);
                    }
                    SkillVfx.play(centre, "ENTITY_LIGHTNING_BOLT_THUNDER", 0.6F, 1.6F);

                    for (LivingEntity victim : caught) {
                        SkillVfx.hurt(victim, caster, damage);
                    }
                }
                return true;
            }

            @Override
            protected void finish() {
                orbs.forEach(SkillVfx::remove);
                SkillVfx.play(centre, "BLOCK_BEACON_DEACTIVATE", 0.7F, 1.6F);
            }
        }.start();
    }
}
