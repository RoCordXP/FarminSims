package com.farmingsimulator.weapon;

import java.util.Locale;
import java.util.Optional;

/**
 * The four legendary weapon skills.
 *
 * <p>Every tunable number lives here as a default and can be overridden per
 * skill under {@code weapon-skills.<key>} in config.yml.</p>
 *
 * <table>
 *   <caption>Design summary</caption>
 *   <tr><th>Skill</th><th>Fantasy</th><th>Signature</th></tr>
 *   <tr><td>GOD_LIGHTNING</td><td>storm caller</td>
 *       <td>freezing ring + repeated strikes, white slash trails on every swing</td></tr>
 *   <tr><td>BONE_ERUPTION</td><td>necromancer</td>
 *       <td>bones erupt from the soil, home in, slow the victim</td></tr>
 *   <tr><td>TWIN_FANG</td><td>dual blades</td>
 *       <td>half power with one sword, a full crossing X-slash with two</td></tr>
 *   <tr><td>SOUL_HARVEST</td><td>soul reaper</td>
 *       <td>orbiting souls seek enemies then return, healing the wielder</td></tr>
 * </table>
 */
public enum WeaponSkill {

    GOD_LIGHTNING("God Lightning", 18, 7.0D, 6.0D, 60),
    BONE_ERUPTION("Bone Eruption", 14, 6.0D, 8.0D, 50),
    TWIN_FANG("Twin Fang", 12, 6.5D, 5.5D, 30),
    SOUL_HARVEST("Soul Harvest", 20, 8.0D, 10.0D, 70);

    private final String defaultName;
    private final int defaultCooldown;
    private final double defaultDamage;
    private final double defaultRadius;
    private final int defaultDuration;

    WeaponSkill(String defaultName, int defaultCooldown,
                double defaultDamage, double defaultRadius, int defaultDuration) {
        this.defaultName = defaultName;
        this.defaultCooldown = defaultCooldown;
        this.defaultDamage = defaultDamage;
        this.defaultRadius = defaultRadius;
        this.defaultDuration = defaultDuration;
    }

    /** PDC / config key, e.g. {@code "god_lightning"}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String defaultName() {
        return defaultName;
    }

    /** Cooldown in seconds. */
    public int defaultCooldown() {
        return defaultCooldown;
    }

    /** Damage per hit (per strike / per bone / per soul). */
    public double defaultDamage() {
        return defaultDamage;
    }

    /** Effective radius in blocks. */
    public double defaultRadius() {
        return defaultRadius;
    }

    /** How long the performance lasts, in ticks. */
    public int defaultDuration() {
        return defaultDuration;
    }

    public static Optional<WeaponSkill> fromKey(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        for (WeaponSkill skill : values()) {
            if (skill.key().equals(normalized)) {
                return Optional.of(skill);
            }
        }
        return Optional.empty();
    }
}
