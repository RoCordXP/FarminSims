package com.farmingsimulator.weapon;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.model.WeaponArchetype;
import com.farmingsimulator.util.WeaponEnchants;
import com.farmingsimulator.util.WeaponStats;
import com.farmingsimulator.weapon.skills.BoneEruption;
import com.farmingsimulator.weapon.skills.GodLightning;
import com.farmingsimulator.weapon.skills.SoulHarvest;
import com.farmingsimulator.weapon.skills.TwinFang;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reads, writes and fires the legendary weapon skills.
 *
 * <p>Skills live on the item in one packed PDC string under {@code weapon_skills}
 * ({@code "god_lightning;soul_harvest"}), so a single weapon can carry several.
 * A right-click unleashes <b>every</b> skill on the weapon that is off cooldown,
 * which is what makes a fully-forged legendary feel like one.</p>
 *
 * <p>Cooldowns are tracked per player <i>and</i> per skill, in memory only —
 * they are meant to be a combat pacing tool, not persistent state.</p>
 */
public class WeaponSkillManager {

    private final FarmingSimulator plugin;

    /** player → (skill → epoch millis when it becomes ready again). */
    private final Map<UUID, Map<WeaponSkill, Long>> cooldowns = new ConcurrentHashMap<>();

    public WeaponSkillManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    // ─── Item binding ───

    /** @return every skill stamped on {@code item}, in the order they were added. */
    public Set<WeaponSkill> read(ItemStack item) {
        Set<WeaponSkill> skills = new LinkedHashSet<>();
        if (item == null || !item.hasItemMeta()) {
            return skills;
        }
        String packed = item.getItemMeta().getPersistentDataContainer()
                .get(plugin.getKeys().weaponSkills(), PersistentDataType.STRING);
        if (packed == null || packed.isBlank()) {
            return skills;
        }
        for (String entry : packed.split(";")) {
            WeaponSkill.fromKey(entry).ifPresent(skills::add);
        }
        return skills;
    }

    public boolean has(ItemStack item, WeaponSkill skill) {
        return read(item).contains(skill);
    }

    /**
     * Adds {@code skill} to the item in the player's main hand and refreshes
     * its lore block.
     *
     * @return false when the weapon already had that skill
     */
    public boolean add(ItemStack item, WeaponSkill skill) {
        Set<WeaponSkill> skills = new LinkedHashSet<>(read(item));
        if (!skills.add(skill)) {
            return false;
        }
        write(item, skills);
        return true;
    }

    /** @return false when the weapon did not have that skill. */
    public boolean remove(ItemStack item, WeaponSkill skill) {
        Set<WeaponSkill> skills = new LinkedHashSet<>(read(item));
        if (!skills.remove(skill)) {
            return false;
        }
        write(item, skills);
        return true;
    }

    public void clear(ItemStack item) {
        write(item, new LinkedHashSet<>());
    }

    /** Stamps the PDC and rebuilds the "Legendary Skills" lore section. */
    /**
     * Forges the item: PDC skills, then the archetype's balanced enchantment
     * loadout and MMOItems-style stat block, then a lore layout of
     * <b>skills → enchantments → stats</b>.
     */
    private void write(ItemStack item, Set<WeaponSkill> skills) {
        ItemMeta pdcMeta = item.getItemMeta();
        if (pdcMeta == null) {
            return;
        }
        if (skills.isEmpty()) {
            pdcMeta.getPersistentDataContainer().remove(plugin.getKeys().weaponSkills());
        } else {
            StringBuilder packed = new StringBuilder();
            for (WeaponSkill skill : skills) {
                if (!packed.isEmpty()) {
                    packed.append(';');
                }
                packed.append(skill.key());
            }
            pdcMeta.getPersistentDataContainer().set(
                    plugin.getKeys().weaponSkills(), PersistentDataType.STRING, packed.toString());
        }
        item.setItemMeta(pdcMeta);

        WeaponArchetype archetype = WeaponArchetype.of(item.getType());

        // Forge enchantments + stats the moment a weapon becomes legendary.
        if (!skills.isEmpty()
                && plugin.getConfig().getBoolean("legendary.enabled", true)
                && plugin.getConfig().getBoolean("legendary.apply-on-forging", true)) {
            WeaponEnchants.apply(plugin, item, archetype);
            WeaponStats.apply(plugin, item, archetype, skills);
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        LanguageManager lang = plugin.getLanguageManager();

        // A forged weapon takes a proper name — archetype label + real material.
        if (!skills.isEmpty()) {
            meta.displayName(weaponName(lang, archetype, item.getType()));
        }

        List<Component> lore = new ArrayList<>();

        // 1) Legendary skills (the heart of the weapon).
        if (!skills.isEmpty()) {
            lore.add(Component.empty());
            lore.add(lang.parseItem("weaponskill.lore-header"));
            for (WeaponSkill skill : skills) {
                lore.add(lang.parseItem("weaponskill.lore-entry",
                        Placeholder.parsed("skill", displayName(skill)),
                        Placeholder.parsed("cooldown", String.valueOf(plugin.skills().cooldown(skill)))));
            }
            if (archetype.affinity() != null && skills.contains(archetype.affinity())) {
                lore.add(lang.parseItem("weapon.lore-affinity",
                        Placeholder.parsed("skill", displayName(archetype.affinity()))));
            }
        }

        // 2) Enchantments — one per line, "Sharpness: XL", then Unbreakable.
        List<WeaponEnchants.EnchantLine> enchants = WeaponEnchants.describeLines(item);
        if (!enchants.isEmpty()) {
            lore.add(Component.empty());
            lore.add(lang.parseItem("weapon.lore-enchants-header"));
            for (WeaponEnchants.EnchantLine line : enchants) {
                lore.add(lang.parseItem("weapon.lore-enchants",
                        Placeholder.parsed("enchant", line.name()),
                        Placeholder.parsed("level", line.level())));
            }
            lore.add(lang.parseItem("weapon.lore-unbreakable"));
        }

        // 3) MMOItems-style stats, e.g. "+25% PvP Damage".
        List<WeaponStats.StatLine> stats = WeaponStats.describe(plugin, item);
        if (!stats.isEmpty()) {
            lore.add(Component.empty());
            lore.add(lang.parseItem("weapon.lore-stats-header"));
            for (WeaponStats.StatLine line : stats) {
                lore.add(lang.parseItem("weapon.lore-stat",
                        Placeholder.parsed("stat", line.name()),
                        Placeholder.parsed("value", line.value())));
            }
        }

        if (lore.isEmpty()) {
            meta.lore(null);
            meta.setEnchantmentGlintOverride(null);
            item.setItemMeta(meta);
            return;
        }
        if (!skills.isEmpty()) {
            lore.add(Component.empty());
            lore.add(lang.parseItem("weaponskill.lore-hint"));
        }
        meta.lore(lore);
        meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
    }
    /**
     * The forged weapon's display name: an archetype label paired with the real
     * material, e.g. "Bʟᴀᴅᴇ · Netherite Sword". Fully configurable.
     */
    private net.kyori.adventure.text.Component weaponName(LanguageManager lang,
                                                          WeaponArchetype archetype,
                                                          org.bukkit.Material material) {
        String label = lang.raw("weapon.archetype-names." + archetype.key());
        if (label.isEmpty()) {
            label = archetype.name();
        }
        StringBuilder pretty = new StringBuilder();
        for (String part : material.name().split("_")) {
            if (part.isEmpty()) {
                continue;
            }
            if (!pretty.isEmpty()) {
                pretty.append(' ');
            }
            pretty.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase(java.util.Locale.ROOT));
        }
        return lang.parseItem("weapon.name-template",
                Placeholder.parsed("archetype", label),
                Placeholder.parsed("material", pretty.toString()));
    }

    /** Localised skill name from language.yml, falling back to the enum label. */
    public String displayName(WeaponSkill skill) {
        String name = plugin.getLanguageManager().raw("weaponskill.names." + skill.key());
        return name.isEmpty() ? skill.defaultName() : name;
    }

    // ─── Cooldowns ───

    /** Seconds left, rounded up, or 0 when ready. */
    public long cooldownLeft(Player player, WeaponSkill skill) {
        Map<WeaponSkill, Long> table = cooldowns.get(player.getUniqueId());
        if (table == null) {
            return 0L;
        }
        Long readyAt = table.get(skill);
        if (readyAt == null) {
            return 0L;
        }
        long remaining = readyAt - System.currentTimeMillis();
        return remaining <= 0L ? 0L : (long) Math.ceil(remaining / 1000.0D);
    }

    private void arm(Player player, WeaponSkill skill) {
        cooldowns.computeIfAbsent(player.getUniqueId(), uuid -> new ConcurrentHashMap<>())
                .put(skill, System.currentTimeMillis() + plugin.skills().cooldown(skill) * 1000L);
    }

    public void forget(UUID player) {
        cooldowns.remove(player);
    }

    /**
     * Clears every skill cooldown for one player.
     *
     * @return how many skills were actually on cooldown
     */
    public int resetAll(Player player) {
        Map<WeaponSkill, Long> table = cooldowns.remove(player.getUniqueId());
        if (table == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        return (int) table.values().stream().filter(readyAt -> readyAt > now).count();
    }

    /** Clears a single skill's cooldown. @return true when it was on cooldown. */
    public boolean reset(Player player, WeaponSkill skill) {
        Map<WeaponSkill, Long> table = cooldowns.get(player.getUniqueId());
        if (table == null) {
            return false;
        }
        Long readyAt = table.remove(skill);
        return readyAt != null && readyAt > System.currentTimeMillis();
    }

    /** Clears cooldowns for every online player. @return players affected. */
    public int resetEveryone() {
        int cleared = 0;
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Map<WeaponSkill, Long>> entry : cooldowns.entrySet()) {
            boolean hadAny = entry.getValue().values().stream().anyMatch(readyAt -> readyAt > now);
            if (hadAny) {
                cleared++;
            }
        }
        cooldowns.clear();
        return cleared;
    }

    /** Every skill currently cooling down for a player, with seconds remaining. */
    public Map<WeaponSkill, Long> activeCooldowns(Player player) {
        Map<WeaponSkill, Long> table = cooldowns.get(player.getUniqueId());
        Map<WeaponSkill, Long> live = new java.util.LinkedHashMap<>();
        if (table == null) {
            return live;
        }
        for (WeaponSkill skill : WeaponSkill.values()) {
            long left = cooldownLeft(player, skill);
            if (left > 0L) {
                live.put(skill, left);
            }
        }
        return live;
    }

    // ─── Activation ───

    /**
     * Fires every ready skill on the weapon.
     *
     * @return the number of skills that actually went off
     */
    public int activate(Player player, ItemStack weapon) {
        Set<WeaponSkill> skills = read(weapon);
        if (skills.isEmpty()) {
            return 0;
        }
        int fired = 0;
        long shortest = Long.MAX_VALUE;

        for (WeaponSkill skill : skills) {
            long left = cooldownLeft(player, skill);
            if (left > 0L) {
                shortest = Math.min(shortest, left);
                continue;
            }
            arm(player, skill);
            perform(player, skill, weapon);
            fired++;
        }

        if (fired == 0 && shortest != Long.MAX_VALUE) {
            plugin.getLanguageManager().actionbar(player, "weaponskill.cooldown",
                    Placeholder.parsed("seconds", String.valueOf(shortest)));
        }
        return fired;
    }

    /** Dispatches one skill to its executor. */
    private void perform(Player player, WeaponSkill skill, ItemStack weapon) {
        double power = plugin.skills().globalPower();

        switch (skill) {
            case GOD_LIGHTNING -> GodLightning.cast(plugin, player, skill, power);
            case BONE_ERUPTION -> BoneEruption.cast(plugin, player, skill, power);
            case SOUL_HARVEST -> SoulHarvest.cast(plugin, player, skill, power);
            case TWIN_FANG -> {
                // The only skill that inspects the other hand: matching blades
                // in both hands unlock the full crossing performance.
                boolean dual = has(player.getInventory().getItemInMainHand(), WeaponSkill.TWIN_FANG)
                        && has(player.getInventory().getItemInOffHand(), WeaponSkill.TWIN_FANG);
                TwinFang.cast(plugin, player, skill, power, dual);
                plugin.getLanguageManager().actionbar(player,
                        dual ? "weaponskill.twin-fang-dual" : "weaponskill.twin-fang-solo");
                return;
            }
        }
        plugin.getLanguageManager().actionbar(player, "weaponskill.cast",
                Placeholder.parsed("skill", displayName(skill)));
    }
}
