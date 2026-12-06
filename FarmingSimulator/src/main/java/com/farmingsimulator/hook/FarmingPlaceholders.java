package com.farmingsimulator.hook;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.ZoneService;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.SkillType;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * PlaceholderAPI bridge — every placeholder uses the {@code %farmingsim_...%} prefix.
 *
 * <table>
 *   <caption>Available placeholders</caption>
 *   <tr><th>Placeholder</th><th>Returns</th></tr>
 *   <tr><td>{@code %farmingsim_coin%} / {@code _coins%}</td><td>Farm Coin balance</td></tr>
 *   <tr><td>{@code %farmingsim_coins_earned%}</td><td>lifetime coins earned</td></tr>
 *   <tr><td>{@code %farmingsim_balance%}</td><td>market balance (Vault or coins)</td></tr>
 *   <tr><td>{@code %farmingsim_currency%}</td><td>active currency name</td></tr>
 *   <tr><td>{@code %farmingsim_bag_value%}</td><td>what the carried crops are worth</td></tr>
 *   <tr><td>{@code %farmingsim_mastery%} / {@code _mastery_max%}</td><td>total skill levels</td></tr>
 *   <tr><td>{@code %farmingsim_skill_<name>%}</td><td>level of one skill</td></tr>
 *   <tr><td>{@code %farmingsim_skill_<name>_cost%}</td><td>price of its next level</td></tr>
 *   <tr><td>{@code %farmingsim_streak%}</td><td>daily login streak</td></tr>
 *   <tr><td>{@code %farmingsim_daily_countdown%}</td><td>time until 00:00 reset</td></tr>
 *   <tr><td>{@code %farmingsim_daily_available%}</td><td>yes/no — gift ready?</td></tr>
 *   <tr><td>{@code %farmingsim_daily_reward%}</td><td>today's coin payout</td></tr>
 *   <tr><td>{@code %farmingsim_zone%}</td><td>farm / peace / wild</td></tr>
 *   <tr><td>{@code %farmingsim_pvp%}</td><td>whether PvP is live where you stand</td></tr>
 *   <tr><td>{@code %farmingsim_price_<crop>%}</td><td>market price of a crop</td></tr>
 *   <tr><td>{@code %farmingsim_held_<crop>%}</td><td>how many you carry</td></tr>
 *   <tr><td>{@code %farmingsim_regions%}</td><td>registered farm regions</td></tr>
 *   <tr><td>{@code %farmingsim_soil_blocks%}</td><td>total smart soil blocks</td></tr>
 *   <tr><td>{@code %farmingsim_mutations%}</td><td>live rare mutations</td></tr>
 *   <tr><td>{@code %farmingsim_guardian_posts%}</td><td>registered patrol posts</td></tr>
 * </table>
 *
 * <p>Unknown placeholders return {@code null} so PlaceholderAPI leaves them
 * untouched rather than printing an empty string.</p>
 */
public class FarmingPlaceholders extends PlaceholderExpansion {

    private final FarmingSimulator plugin;

    public FarmingPlaceholders(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "farmingsim";
    }

    @Override
    public @NotNull String getAuthor() {
        return String.join(", ", plugin.getDescription().getAuthors());
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    /** Stay registered across PlaceholderAPI reloads. */
    @Override
    public boolean persist() {
        return true;
    }

    /**
     * Short-lived cache for the two expensive placeholders.
     *
     * <p>Scoreboards and holograms can query a placeholder every tick for every
     * viewer. {@code balance} costs a Vault lookup and {@code daily_countdown}
     * builds a LocalDateTime — caching both for one second makes a 50-player
     * scoreboard cost one computation instead of 50 per second.</p>
     */
    private record Ttl(String value, long expiresAt) { }

    private final java.util.Map<String, Ttl> ttlCache = new java.util.concurrent.ConcurrentHashMap<>();

    private String cached(String key, java.util.function.Supplier<String> compute, long ttlMillis) {
        long now = System.currentTimeMillis();
        Ttl hit = ttlCache.get(key);
        if (hit != null && now < hit.expiresAt()) {
            return hit.value();
        }
        String value = compute.get();
        if (ttlCache.size() > 512) {
            ttlCache.clear();
        }
        ttlCache.put(key, new Ttl(value, now + ttlMillis));
        return value;
    }

    @Override
    public String onRequest(OfflinePlayer offline, @NotNull String params) {
        String key = params.toLowerCase(Locale.ROOT);
        PlayerProfile profile = offline == null
                ? null
                : plugin.getSkillManager().profile(offline.getUniqueId());
        Player online = offline == null ? null : offline.getPlayer();

        // ─── Server-wide stats (no player needed) ───
        switch (key) {
            case "weather":
                return plugin.getWeatherManager().isActive() ? plugin.getWeatherManager().activeNames() : "Clear";
            case "weather_count":
                return String.valueOf(plugin.getWeatherManager().activeFronts().size());
            case "regions":
                return String.valueOf(plugin.getFarmManager().regions().size());
            case "soil_blocks":
                return String.valueOf(plugin.getFarmManager().blockMap().size());
            case "mutations":
                return String.valueOf(plugin.getRareCropManager().activeCount());
            case "guardian_posts":
                return String.valueOf(plugin.getGuardianManager().points().size());
            case "currency":
                return plugin.getShopManager().currencyName();
            case "daily_countdown":
                return cached("countdown",
                        () -> plugin.getDailyRewardManager().countdown(), 1000L);
            default:
                break;
        }

        // Crop market lookups work without a player too.
        if (key.startsWith("price_")) {
            return CropType.fromKey(key.substring("price_".length()))
                    .map(crop -> String.valueOf(plugin.getShopManager().price(crop)))
                    .orElse("0");
        }

        if (profile == null) {
            return null; // everything below needs a player
        }

        // ─── Wallet ───
        switch (key) {
            case "coin":
            case "coins":
                return String.valueOf(profile.coins());
            case "inventory_page":
                return String.valueOf(plugin.getInventoryPages().active(profile.uuid()) + 1);
            case "inventory_pages":
                return String.valueOf(plugin.getInventoryPages().unlocked(profile.uuid()));
            case "coins_earned":
                return String.valueOf(profile.lifetimeEarned());
            case "mastery":
                return String.valueOf(profile.totalLevels());
            case "mastery_max":
                return String.valueOf(maxMastery());
            case "mined":
                return String.valueOf(profile.blocksMined());
            case "kills":
                return String.valueOf(profile.kills());
            case "deaths":
                return String.valueOf(profile.deaths());
            case "playtime_seconds":
                return String.valueOf(plugin.getPlayerStatsManager().playtime(profile.uuid()) / 1000L);
            case "streak":
                return String.valueOf(profile.streak());
            case "daily_claims":
                return String.valueOf(profile.totalClaims());
            case "daily_available":
                return bool(plugin.getDailyRewardManager().canClaimToday(profile));
            // ── pets ──
            case "pets":
                return String.valueOf(plugin.getPets().pets(profile.uuid()).size());
            case "pet_slots":
                return plugin.getPets().pets(profile.uuid()).equippedSnapshot().size()
                        + "/" + com.farmingsimulator.model.PetRules.MAX_EQUIPPED;
            case "pet_index":
                return plugin.getPets().pets(profile.uuid()).discoveredCount()
                        + "/" + com.farmingsimulator.model.PetRules.INDEX_SIZE;
            case "pet_1":
            case "pet_2":
            case "pet_3": {
                var worn = plugin.getPets().pets(profile.uuid()).equippedSnapshot();
                int slot = key.charAt(key.length() - 1) - '1';
                if (slot >= worn.size()) {
                    return "-";
                }
                var pet = worn.get(slot);
                String line = pet.tier() == com.farmingsimulator.model.PetTier.NORMAL ? ""
                        : Character.toUpperCase(pet.tier().key().charAt(0)) + pet.tier().key().substring(1) + " ";
                return line + plugin.getPets().petName(pet.type());
            }
            case "multiplier_pet":
                return com.farmingsimulator.model.Progression.format(plugin.getProgression().petPart(profile.uuid()));
            // ── level, rebirth and the multiplier ──
            case "level":
                return String.valueOf(profile.farmLevel());
            case "level_max":
                return String.valueOf(com.farmingsimulator.model.Progression.MAX_LEVEL);
            case "xp":
                return String.valueOf(profile.farmXp());
            case "xp_needed":
                return String.valueOf(plugin.getProgression().xpNeeded(profile.uuid()));
            case "rebirth_required_money":
                return com.farmingsimulator.model.Progression.format(plugin.getProgression().requiredMoney(profile.uuid()));
            case "rebirth_required_coins":
                return String.valueOf(plugin.getProgression().requiredCoins(profile.uuid()));
            case "rebirth":
            case "rebirths":
                return String.valueOf(profile.rebirths());
            // The permanent and non-permanent halves, merged into the one number players see.
            case "multiplier":
                return com.farmingsimulator.model.Progression.format(plugin.getProgression().multiplier(profile.uuid()));
            case "multiplier_permanent":
                return com.farmingsimulator.model.Progression.format(plugin.getProgression().permanentPart(profile.uuid()));
            case "multiplier_temporary":
                return com.farmingsimulator.model.Progression.format(plugin.getProgression().temporaryPart(profile.uuid()));
            case "multiplier_level":
                return com.farmingsimulator.model.Progression.format(plugin.getProgression().levelPart(profile.uuid()));
            case "daily_reward": {
                int day = plugin.getDailyRewardManager().today().getDayOfMonth();
                return String.valueOf(plugin.getDailyRewardManager().rewardFor(day).total());
            }
            default:
                break;
        }

        // ─── Skills ───
        if (key.startsWith("skill_")) {
            String rest = key.substring("skill_".length());
            boolean wantCost = rest.endsWith("_cost");
            if (wantCost) {
                rest = rest.substring(0, rest.length() - "_cost".length());
            }
            SkillType skill = SkillType.fromKey(rest).orElse(null);
            if (skill == null) {
                return null;
            }
            int level = profile.level(skill);
            if (!wantCost) {
                return String.valueOf(level);
            }
            return level >= skill.maxLevel() ? "MAX" : String.valueOf(skill.costFor(level + 1));
        }

        // ─── Things that need the player to be online ───
        if (online == null) {
            return null;
        }
        switch (key) {
            case "balance":
                return cached("balance:" + offline.getUniqueId(),
                        () -> plugin.getShopManager().balanceOf(online), 1000L);
            case "bag_value":
                return plugin.getShopManager().formatValue(bagValue(online));
            case "zone": {
                ZoneService zones = plugin.getZoneService();
                if (zones.onSafeSoil(online)) {
                    return label("placeholders.zone-peace", "Peace");
                }
                return zones.inFarmZone(online)
                        ? label("placeholders.zone-farm", "Farm")
                        : label("placeholders.zone-wild", "Wild");
            }
            case "pvp": {
                ZoneService zones = plugin.getZoneService();
                boolean live = zones.inFarmZone(online) && !zones.onSafeSoil(online);
                return bool(live);
            }
            default:
                break;
        }

        if (key.startsWith("held_")) {
            return CropType.fromKey(key.substring("held_".length()))
                    .map(crop -> String.valueOf(plugin.getShopManager().countAll(online, crop)))
                    .orElse("0");
        }
        return null;
    }

    // ─── Helpers ───

    private long bagValue(Player player) {
        long total = 0L;
        for (CropType crop : CropType.supportedValues()) {
            total += (long) plugin.getShopManager().countAll(player, crop)
                    * plugin.getShopManager().price(crop);
        }
        return total;
    }

    private int maxMastery() {
        int total = 0;
        for (SkillType skill : SkillType.values()) {
            total += skill.maxLevel();
        }
        return total;
    }

    private String bool(boolean value) {
        return label(value ? "placeholders.yes" : "placeholders.no", value ? "Yes" : "No");
    }

    private String label(String key, String fallback) {
        String text = plugin.getLanguageManager().raw(key);
        return text.isEmpty() ? fallback : text;
    }
}
