package com.farmingsimulator.weapon;

import com.farmingsimulator.FarmingSimulator;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;

/**
 * Loads {@code skills.yml} — the dedicated tuning file for legendary weapon
 * skills, kept separate from config.yml so balancing never means touching
 * farming settings.
 *
 * <p>Every lookup falls back to the enum default, so deleting a key (or the
 * whole file) simply restores stock values rather than breaking anything.</p>
 */
public class SkillConfig {

    private final FarmingSimulator plugin;
    private volatile YamlConfiguration file;

    public SkillConfig(FarmingSimulator plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        File target = new File(plugin.getDataFolder(), "skills.yml");
        if (!target.exists()) {
            plugin.saveResource("skills.yml", false);
        }
        this.file = YamlConfiguration.loadConfiguration(target);
    }

    /** Global damage multiplier applied to every skill. */
    public double globalPower() {
        return file.getDouble("global-power", 1.0D);
    }

    public boolean slashEffect() {
        return file.getBoolean("slash-effect", true);
    }

    public double slashLength() {
        return file.getDouble("slash-length", 2.0D);
    }

    public int cooldown(WeaponSkill skill) {
        return Math.max(0, file.getInt(path(skill, "cooldown-seconds"), skill.defaultCooldown()));
    }

    public double damage(WeaponSkill skill) {
        return Math.max(0.0D, file.getDouble(path(skill, "damage"), skill.defaultDamage()));
    }

    public double radius(WeaponSkill skill) {
        return Math.max(1.0D, file.getDouble(path(skill, "radius"), skill.defaultRadius()));
    }

    public int duration(WeaponSkill skill) {
        return Math.max(5, file.getInt(path(skill, "duration-ticks"), skill.defaultDuration()));
    }

    /** Any extra per-skill number, e.g. {@code spears} or {@code wisps}. */
    public int option(WeaponSkill skill, String key, int fallback) {
        return file.getInt(path(skill, key), fallback);
    }

    public double option(WeaponSkill skill, String key, double fallback) {
        return file.getDouble(path(skill, key), fallback);
    }

    private String path(WeaponSkill skill, String key) {
        return "skills." + skill.key() + "." + key;
    }
}
