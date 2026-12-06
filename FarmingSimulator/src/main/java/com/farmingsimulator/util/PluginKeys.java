package com.farmingsimulator.util;

import org.bukkit.NamespacedKey;
import org.bukkit.plugin.Plugin;

/**
 * Central registry of every {@link NamespacedKey} the plugin stamps into
 * item {@code PersistentDataContainer}s.
 *
 * <ul>
 *   <li>{@code farm_crop}        — STRING, e.g. {@code "wheat"} (tuned hoes)</li>
 *   <li>{@code farm_fortune}     — INTEGER, minimum fortune carried by a hoe</li>
 *   <li>{@code farm_wand}        — BYTE = 1, marks the selection wand</li>
 *   <li>{@code farm_block_crop}  — STRING, crop bound to a smart farm block item</li>
 * </ul>
 */
public final class PluginKeys {

    private final NamespacedKey farmCrop;
    private final NamespacedKey farmFortune;
    private final NamespacedKey farmWand;
    private final NamespacedKey farmBlockCrop;
    private final NamespacedKey hoeCrops;
    private final NamespacedKey rareMarker;
    private final NamespacedKey guardianLevel;
    private final NamespacedKey guardianEgg;
    private final NamespacedKey farmBlockSafe;
    private final NamespacedKey weaponSkills;
    private final NamespacedKey chestWand;
    private final NamespacedKey chestTier;
    private final NamespacedKey farmGem;
    private final NamespacedKey farmAllGem;
    private final NamespacedKey leaderboardEntity;
    private final NamespacedKey multiCardKind;
    private final NamespacedKey multiCardAmount;
    private final NamespacedKey petEntity;
    private final NamespacedKey petOwner;
    private final NamespacedKey petRollGamemode;
    private final NamespacedKey machineGlow;
    private final NamespacedKey petItemToken;

    public PluginKeys(Plugin plugin) {
        this.farmCrop = new NamespacedKey(plugin, "farm_crop");
        this.farmFortune = new NamespacedKey(plugin, "farm_fortune");
        this.farmWand = new NamespacedKey(plugin, "farm_wand");
        this.farmBlockCrop = new NamespacedKey(plugin, "farm_block_crop");
        this.hoeCrops = new NamespacedKey(plugin, "farm_crops");
        this.rareMarker = new NamespacedKey(plugin, "rare_crop");
        this.guardianLevel = new NamespacedKey(plugin, "guardian_level");
        this.guardianEgg = new NamespacedKey(plugin, "guardian_egg");
        this.farmBlockSafe = new NamespacedKey(plugin, "farm_block_safe");
        this.weaponSkills = new NamespacedKey(plugin, "weapon_skills");
        this.chestWand = new NamespacedKey(plugin, "chest_wand");
        this.chestTier = new NamespacedKey(plugin, "chest_tier");
        this.farmGem = new NamespacedKey(plugin, "farm_gem");
        this.farmAllGem = new NamespacedKey(plugin, "farm_all_gem");
        this.leaderboardEntity = new NamespacedKey(plugin, "leaderboard_entity");
        this.multiCardKind = new NamespacedKey(plugin, "multi_card_kind");
        this.multiCardAmount = new NamespacedKey(plugin, "multi_card_amount");
        this.petEntity = new NamespacedKey(plugin, "pet_entity");
        this.petOwner = new NamespacedKey(plugin, "pet_owner");
        this.petRollGamemode = new NamespacedKey(plugin, "pet_roll_gamemode");
        this.machineGlow = new NamespacedKey(plugin, "machine_glow");
        this.petItemToken = new NamespacedKey(plugin, "pet_item_token");
    }

    /** STRING UUID: a server-recorded, single-use receipt for a withdrawn pet head. */
    public NamespacedKey petItemToken() {
        return petItemToken;
    }

    /** BYTE = 1, marks every pet display and crate-cutscene entity so a stray one can be told from a live one. */
    public NamespacedKey petEntity() {
        return petEntity;
    }

    /** STRING, the UUID of the player a pet entity belongs to. */
    public NamespacedKey petOwner() {
        return petOwner;
    }

    /** STRING on a PLACEABLE ITEM: the glow colour a /machineblock-stamped block wears when placed. */
    public NamespacedKey machineGlow() {
        return machineGlow;
    }

    /** STRING on a PLAYER, the game mode to restore if a crate roll was interrupted by a crash. */
    public NamespacedKey petRollGamemode() {
        return petRollGamemode;
    }

    /** STRING, "permanent" or "temporary" — which half of the multiplier a card feeds. */
    public NamespacedKey multiCardKind() {
        return multiCardKind;
    }

    /** DOUBLE, how much a multiplier card adds when used. */
    public NamespacedKey multiCardAmount() {
        return multiCardAmount;
    }

    /** BYTE = 1, marks any leaderboard display entity for external-kill detection. */
    public NamespacedKey leaderboardEntity() {
        return leaderboardEntity;
    }

    /** STRING, packed infinite stones: {@code "infinite_ember;infinite_soul"}. */
    public NamespacedKey farmGem() {
        return farmGem;
    }

    /** BYTE = 1, marks an item carrying the combined five-stone skill. */
    public NamespacedKey farmAllGem() {
        return farmAllGem;
    }

    /** STRING, the tier stamped on a /chestwand item. */
    public NamespacedKey chestWand() {
        return chestWand;
    }

    /** STRING, the tier stamped on a landed chest's hitbox. */
    public NamespacedKey chestTier() {
        return chestTier;
    }

    /** STRING, packed legendary skills: {@code "god_lightning;soul_harvest"}. */
    public NamespacedKey weaponSkills() {
        return weaponSkills;
    }

    /** BYTE = 1, marks a peace-soil farm block item given by /farmblocksafe. */
    public NamespacedKey farmBlockSafe() {
        return farmBlockSafe;
    }

    /** INTEGER, the level stamped on a Farmer Guardian entity and its drop. */
    public NamespacedKey guardianLevel() {
        return guardianLevel;
    }

    /** INTEGER, the level stamped on a /farmeregg item. */
    public NamespacedKey guardianEgg() {
        return guardianEgg;
    }

    /** STRING, packed multi-crop bindings: {@code "wheat:1;carrots:2"}. */
    public NamespacedKey hoeCrops() {
        return hoeCrops;
    }

    /** STRING, stamped on rare ItemDisplay / Interaction entities. */
    public NamespacedKey rareMarker() {
        return rareMarker;
    }

    public NamespacedKey farmCrop() {
        return farmCrop;
    }

    public NamespacedKey farmFortune() {
        return farmFortune;
    }

    public NamespacedKey farmWand() {
        return farmWand;
    }

    public NamespacedKey farmBlockCrop() {
        return farmBlockCrop;
    }
}
