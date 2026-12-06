package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.Progression;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Farm levels, the farming multiplier and rebirth.
 *
 * <p>Levels come from farming: every harvest banks XP, and a farmer climbs to
 * level 100. Each level adds {@code +0.1} to the multiplier, which scales both
 * the produce a harvest yields and the coins that drop. At level 100 a farmer
 * may <b>rebirth</b>: level, XP, money, Farm Coins and the non-permanent
 * multiplier reset, and +2.0 is added to the multiplier for good.</p>
 */
public class ProgressionManager {

    public enum RebirthResult {
        OK,
        NOT_READY,
        ECONOMY_FAILED
    }

    /** Everybody starts at ×1.0, i.e. harvests are unchanged. */
    private static final double BASE = 1.0D;

    private final FarmingSimulator plugin;

    public ProgressionManager(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    // ─── Configuration ───

    public double perLevel() {
        return plugin.getConfig().getDouble("levels.multiplier-per-level", 0.1D);
    }

    public double xpBase() {
        return Math.max(1.0D, plugin.getConfig().getDouble("levels.xp-base", Progression.DEFAULT_XP_BASE));
    }

    public double xpGrowth() {
        return Math.max(0.0D, plugin.getConfig().getDouble("levels.xp-growth", Progression.DEFAULT_XP_GROWTH));
    }

    public int xpPerHarvest() {
        return Math.max(0, plugin.getConfig().getInt("levels.xp-per-harvest", Progression.DEFAULT_XP_PER_HARVEST));
    }

    /** A rare crop pays its tier's multiplier in XP, but never more than this many times the base. */
    public int xpRarityCap() {
        return Math.max(1, plugin.getConfig().getInt("levels.xp-rarity-cap", Progression.DEFAULT_RARITY_XP_CAP));
    }

    public int requiredLevel() {
        return Math.max(1, Math.min(Progression.MAX_LEVEL,
                plugin.getConfig().getInt("rebirth.required-level", Progression.MAX_LEVEL)));
    }

    public double perRebirth() {
        return plugin.getConfig().getDouble("rebirth.multiplier-per-rebirth", 2.0D);
    }

    private boolean resetSkills() {
        return plugin.getConfig().getBoolean("rebirth.reset-skills", false);
    }

    private boolean resetMoney() {
        return plugin.getConfig().getBoolean("rebirth.reset-money", true);
    }

    // ─── The multiplier ───

    /** Added by the farmer's level — resets on rebirth. */
    public double levelPart(UUID uuid) {
        return plugin.getSkillManager().profile(uuid).farmLevel() * perLevel();
    }

    /** Permanent multiplier set by command or card, plus everything rebirth has granted. */
    public double permanentPart(UUID uuid) {
        PlayerProfile profile = plugin.getSkillManager().profile(uuid);
        return profile.permanentMultiplier() + profile.rebirths() * perRebirth();
    }

    /** What the equipped pets add. Pets survive a rebirth, so this is not reset by one. */
    public double petPart(UUID uuid) {
        var pets = plugin.getPets();
        return pets == null ? 0.0D : pets.multiplierPart(uuid);
    }

    /** The non-permanent multiplier — wiped by a rebirth. */
    public double temporaryPart(UUID uuid) {
        return plugin.getSkillManager().profile(uuid).temporaryMultiplier();
    }

    /** The merged multiplier: base, level, permanent and non-permanent, then Compound Interest. */
    public double multiplier(UUID uuid) {
        if (uuid == null) {
            return BASE;
        }
        PlayerProfile profile = plugin.getSkillManager().profile(uuid);
        return Progression.multiplier(BASE, profile.farmLevel(), perLevel(),
                profile.permanentMultiplier(), profile.rebirths(), perRebirth(),
                profile.temporaryMultiplier(), petPart(uuid),
                plugin.getSkillManager().multiplierBoostPercent(uuid));
    }

    /** What the multiplier would be right after a rebirth — shown on the rebirth button. */
    public double multiplierAfterRebirth(UUID uuid) {
        PlayerProfile profile = plugin.getSkillManager().profile(uuid);
        return Progression.multiplier(BASE, 0, perLevel(),
                profile.permanentMultiplier(), profile.rebirths() + 1, perRebirth(),
                0.0D, petPart(uuid), plugin.getSkillManager().multiplierBoostPercent(uuid));
    }

    /** Skill yield modifiers × the farming multiplier: the one factor a harvest is scaled by. */
    public double yieldFactor(UUID uuid) {
        return plugin.getSkillManager().yieldMultiplier(uuid) * multiplier(uuid);
    }

    /** Scales a dropped amount (coins) by the multiplier. Zero stays zero. */
    public int scaleDrop(UUID uuid, int amount) {
        if (amount <= 0) {
            return amount;
        }
        long scaled = Math.round(amount * multiplier(uuid));
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE / 2, scaled));
    }

    // ─── Levels ───

    public long xpNeeded(UUID uuid) {
        return Progression.xpToNext(plugin.getSkillManager().profile(uuid).farmLevel(), xpBase(), xpGrowth());
    }

    /**
     * Banks the XP for one harvest. Called from {@code applyRewards}, which both
     * the ordinary harvest and the rare-crop claim go through.
     *
     * @param rarityMultiplier 1 for an ordinary crop, the tier's yield for a mutation
     */
    public void awardHarvestXp(Player player, int rarityMultiplier) {
        int perHarvest = xpPerHarvest();
        if (perHarvest <= 0) {
            return;
        }
        UUID id = player.getUniqueId();
        double raw = perHarvest * Math.min(Math.max(1, rarityMultiplier), xpRarityCap())
                * plugin.getSkillManager().farmXpMultiplier(id);
        long gain = Math.max(1L, Math.round(raw));
        Progression.Gain result = plugin.getSkillManager().profile(id)
                .addFarmXp(gain, xpBase(), xpGrowth());
        if (result.levelsGained() > 0) {
            announceLevelUp(player, result);
        }
    }

    private void announceLevelUp(Player player, Progression.Gain gain) {
        LanguageManager lang = plugin.getLanguageManager();
        boolean maxed = gain.level() >= Progression.MAX_LEVEL;
        var level = Placeholder.parsed("level", String.valueOf(gain.level()));
        var max = Placeholder.parsed("max", String.valueOf(Progression.MAX_LEVEL));
        var gained = Placeholder.parsed("gained", String.valueOf(gain.levelsGained()));
        var multiplier = Placeholder.parsed("multiplier",
                Progression.format(multiplier(player.getUniqueId())));
        lang.send(player, maxed ? "progression.max-level" : "progression.level-up",
                level, max, gained, multiplier);
        lang.title(player, "progression.level-up-title", "progression.level-up-subtitle",
                level, max, gained, multiplier);
        SoundUtil.play(player, plugin, lang, "level-up");
    }

    // ─── Rebirth ───

    /**
     * Performs a rebirth if the farmer has reached the required level.
     *
     * <p>Resets Farm Coins, Vault money, level, XP and the non-permanent
     * multiplier; the permanent multiplier stays, and the rebirth count (worth
     * +2.0 each) goes up. Skills are kept unless {@code rebirth.reset-skills}.</p>
     */
    public RebirthResult rebirth(Player player) {
        UUID id = player.getUniqueId();
        PlayerProfile profile = plugin.getSkillManager().profile(id);
        if (!status(player).ready()) {
            return RebirthResult.NOT_READY;
        }

        // Checked first, applied once: a second click finds level 0 and is refused.
        double withdrawn = 0.0D;
        if (resetMoney() && plugin.getVaultHook().isActive()) {
            withdrawn = plugin.getVaultHook().withdrawAll(player);
            if (withdrawn <= 0.0D && requiredMoney(id) > 0.0D) return RebirthResult.ECONOMY_FAILED;
        }
        profile.applyRebirth(resetSkills());

        LanguageManager lang = plugin.getLanguageManager();
        var count = Placeholder.parsed("count", String.valueOf(profile.rebirths()));
        var bonus = Placeholder.parsed("bonus", Progression.format(perRebirth()));
        var multiplier = Placeholder.parsed("multiplier", Progression.format(multiplier(id)));
        var money = Placeholder.parsed("money", plugin.getVaultHook().format(withdrawn));
        lang.send(player, "rebirth.success", count, bonus, multiplier, money);
        lang.title(player, "rebirth.title", "rebirth.subtitle", count, bonus, multiplier);
        SoundUtil.play(player, plugin, lang, "rebirth");

        if (plugin.getConfig().getBoolean("rebirth.broadcast", true)) {
            var name = Placeholder.parsed("player", player.getName());
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.getUniqueId().equals(id)) {
                    lang.send(online, "rebirth.broadcast", name, count);
                }
            }
        }

        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
        var boards = plugin.getLeaderboardManager();
        if (boards != null) {
            boards.contentChanged(); // money and farm-coin tops just changed
        }
        return RebirthResult.OK;
    }

    // ─── Rebirth requirements: level, money and Farm Coins ───

    /** Base cost for the first rebirth. */
    public double requiredMoney() {
        return Math.max(0.0D, plugin.getConfig().getDouble("rebirth.required-money", 50_000.0D));
    }

    /** Farm Coins a farmer must hold to be reborn. */
    public int requiredCoins() {
        return Math.max(0, plugin.getConfig().getInt("rebirth.required-coins", 5000));
    }

    private double requirementGrowth() {
        return Math.max(0.0D, plugin.getConfig().getDouble("rebirth.requirement-growth", 1.0D));
    }

    public double requiredMoney(UUID uuid) {
        return Progression.rebirthCost(requiredMoney(), plugin.getSkillManager().profile(uuid).rebirths(),
                requirementGrowth(), 1.0e15D);
    }

    public int requiredCoins(UUID uuid) {
        return (int) Progression.rebirthCost(requiredCoins(), plugin.getSkillManager().profile(uuid).rebirths(),
                requirementGrowth(), Integer.MAX_VALUE);
    }

    /** The farmer's money, or 0 on a server with no economy. */
    public double money(Player player) {
        return plugin.getVaultHook().isActive() ? plugin.getVaultHook().balance(player) : 0.0D;
    }

    /** Which requirements the farmer meets right now. */
    public Progression.RebirthStatus status(Player player) {
        PlayerProfile profile = plugin.getSkillManager().profile(player.getUniqueId());
        return Progression.rebirthStatus(profile.farmLevel(), requiredLevel(),
                money(player), requiredMoney(profile.uuid()), plugin.getVaultHook().isActive(),
                profile.coins(), requiredCoins(profile.uuid()));
    }

    /** Every placeholder the rebirth panel and its messages use — current values, needed values, ✔ / ✘ marks. */
    public TagResolver[] requirementTags(Player player) {
        UUID id = player.getUniqueId();
        PlayerProfile profile = plugin.getSkillManager().profile(id);
        Progression.RebirthStatus status = status(player);
        boolean economy = plugin.getVaultHook().isActive();
        String yes = "<green>✔</green>";
        String no = "<red>✘</red>";
        return new TagResolver[] {
                Placeholder.parsed("level", String.valueOf(profile.farmLevel())),
                Placeholder.parsed("required", String.valueOf(requiredLevel())),
                Placeholder.parsed("max", String.valueOf(Progression.MAX_LEVEL)),
                Placeholder.parsed("rebirths", String.valueOf(profile.rebirths())),
                Placeholder.parsed("bonus", Progression.format(perRebirth())),
                Placeholder.parsed("multiplier", Progression.format(multiplier(id))),
                Placeholder.parsed("after", Progression.format(multiplierAfterRebirth(id))),
                Placeholder.parsed("permanent", Progression.format(permanentPart(id))),
                Placeholder.parsed("money", economy ? plugin.getVaultHook().format(money(player)) : "n/a"),
                Placeholder.parsed("required_money", economy ? plugin.getVaultHook().format(requiredMoney(id)) : "n/a"),
                Placeholder.parsed("coins", String.valueOf(profile.coins())),
                Placeholder.parsed("required_coins", String.valueOf(requiredCoins(id))),
                Placeholder.parsed("next_rebirth", String.valueOf((long) profile.rebirths() + 1L)),
                Placeholder.parsed("level_mark", status.levelOk() ? yes : no),
                // No economy → no money to ask for: shown as a dash, never a red cross.
                Placeholder.parsed("money_mark", !economy ? "<gray>—</gray>" : status.moneyOk() ? yes : no),
                Placeholder.parsed("coins_mark", status.coinsOk() ? yes : no)
        };
    }

    // ─── Admin setters ───

    public void setRebirths(UUID uuid, int count) {
        plugin.getSkillManager().profile(uuid).setRebirths(count);
    }

    public void setPermanent(UUID uuid, double amount) {
        plugin.getSkillManager().profile(uuid).setPermanentMultiplier(amount);
    }

    public void setTemporary(UUID uuid, double amount) {
        plugin.getSkillManager().profile(uuid).setTemporaryMultiplier(amount);
    }

    public void addPermanent(UUID uuid, double amount) {
        plugin.getSkillManager().profile(uuid).addPermanentMultiplier(amount);
    }

    public void addTemporary(UUID uuid, double amount) {
        plugin.getSkillManager().profile(uuid).addTemporaryMultiplier(amount);
    }
}
