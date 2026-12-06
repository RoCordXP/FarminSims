package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.model.SkillType;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * Farm Coin wallet + skill engine, persisted to {@code players.json}.
 *
 * <p>Coins trickle in from ordinary harvesting at a low chance and are the only
 * currency for the five skills. Every skill upgrade sharpens one aspect of
 * farming while dulling another, so a maxed-out farmer is a <i>specialist</i>,
 * never strictly better at everything.</p>
 */
public class SkillManager {

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Map<UUID, PlayerProfile> profiles = new ConcurrentHashMap<>();

    public SkillManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("players.json");
    }

    // ─── Profiles ───

    public PlayerProfile profile(UUID uuid) {
        return profiles.computeIfAbsent(uuid, PlayerProfile::new);
    }

    public int coins(UUID uuid) {
        return profile(uuid).coins();
    }

    public int level(UUID uuid, SkillType skill) {
        return profile(uuid).level(skill);
    }

    /** Thread-safe snapshot of every known farmer, used by the leaderboard engine. */
    public List<PlayerProfile> profiles() {
        return new ArrayList<>(profiles.values());
    }

    /**
     * Attempts to buy the next level of {@code skill}.
     *
     * @return the new level, or {@code -1} when maxed, {@code -2} when too poor
     */
    public int upgrade(UUID uuid, SkillType skill) {
        PlayerProfile profile = profile(uuid);
        int current = profile.level(skill);
        if (current >= skill.maxLevel()) {
            return -1;
        }
        int cost = skill.costFor(current + 1);
        if (!profile.trySpend(cost)) {
            return -2;
        }
        profile.setLevel(skill, current + 1);
        return current + 1;
    }

    // ─── Coin drops ───

    /** Base chance (percent) for a harvest to mint a coin, before Midas Touch. */
    public double baseCoinChance() {
        return plugin.getConfig().getDouble("farm-coins.drop-chance", 4.0D);
    }

    /**
     * Rolls for a coin drop on a normal harvest.
     *
     * @return the number of coins minted (0 or more)
     */
    public int rollCoinDrop(UUID uuid, int rarityMultiplier) {
        double chance = baseCoinChance() * coinChanceMultiplier(uuid);
        int minted = 0;
        // Rare mutations roll the coin dice once per multiplier tier, capped so a
        // Rainbow never floods the wallet.
        int rolls = Math.max(1, Math.min(rarityMultiplier, 5));
        for (int i = 0; i < rolls; i++) {
            if (ThreadLocalRandom.current().nextDouble() * 100.0D < chance) {
                minted++;
            }
        }
        return minted;
    }

    // ─── Skill modifiers ───

    /** GREEN_THUMB shortens regrowth; FORTUNE_SEEKER and MARKET_SAVVY lengthen it. */
    public long growthDelayTicks(UUID uuid, long baseTicks) {
        if (uuid == null) {
            return baseTicks;
        }
        PlayerProfile profile = profile(uuid);
        double faster = profile.level(SkillType.GREEN_THUMB) * SkillType.GREEN_THUMB.perkPerLevel();
        double slower = profile.level(SkillType.FORTUNE_SEEKER) * SkillType.FORTUNE_SEEKER.penaltyPerLevel()
                + profile.level(SkillType.MARKET_SAVVY) * SkillType.MARKET_SAVVY.penaltyPerLevel();
        long result = Math.round(baseTicks - faster + slower);
        return Math.max(5L, result); // never below a quarter second
    }

    /**
     * Produce modifier. BOUNTIFUL_HARVEST always adds; STORM_CHASER adds while a
     * weather front is overhead and subtracts under clear skies; MIDAS_TOUCH and
     * QUICK_LEARNER shave it.
     */
    public double yieldMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        PlayerProfile profile = profile(uuid);
        WeatherManager weather = plugin.getWeatherManager();
        boolean stormy = weather != null && weather.isActive();
        int chaser = profile.level(SkillType.STORM_CHASER);
        double gain = profile.level(SkillType.BOUNTIFUL_HARVEST) * SkillType.BOUNTIFUL_HARVEST.perkPerLevel()
                + (stormy ? chaser * SkillType.STORM_CHASER.perkPerLevel() : 0.0D);
        double loss = profile.level(SkillType.MIDAS_TOUCH) * SkillType.MIDAS_TOUCH.penaltyPerLevel()
                + profile.level(SkillType.QUICK_LEARNER) * SkillType.QUICK_LEARNER.penaltyPerLevel()
                + (stormy ? 0.0D : chaser * SkillType.STORM_CHASER.penaltyPerLevel());
        return Math.max(0.1D, 1.0D + (gain - loss) / 100.0D);
    }

    /** FORTUNE_SEEKER raises mutation odds; GREEN_THUMB and COMPOUND_INTEREST lower them. */
    public double mutationChanceMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        PlayerProfile profile = profile(uuid);
        double gain = profile.level(SkillType.FORTUNE_SEEKER) * SkillType.FORTUNE_SEEKER.perkPerLevel();
        double loss = profile.level(SkillType.GREEN_THUMB) * SkillType.GREEN_THUMB.penaltyPerLevel()
                + profile.level(SkillType.COMPOUND_INTEREST) * SkillType.COMPOUND_INTEREST.penaltyPerLevel();
        return Math.max(0.0D, 1.0D + (gain - loss) / 100.0D);
    }

    /** MIDAS_TOUCH multiplies the coin drop chance; IRON_STOMACH takes some of it back. */
    public double coinChanceMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        PlayerProfile profile = profile(uuid);
        double gain = profile.level(SkillType.MIDAS_TOUCH) * SkillType.MIDAS_TOUCH.perkPerLevel();
        double loss = profile.level(SkillType.IRON_STOMACH) * SkillType.IRON_STOMACH.penaltyPerLevel();
        return Math.max(0.0D, 1.0D + (gain - loss) / 100.0D);
    }

    /** ETERNAL_BLOOM drains harvest XP (the vanilla experience orbs). */
    public double xpMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        double loss = profile(uuid).level(SkillType.ETERNAL_BLOOM) * SkillType.ETERNAL_BLOOM.penaltyPerLevel();
        return Math.max(0.0D, 1.0D - loss / 100.0D);
    }

    /** ETERNAL_BLOOM keeps mutations alive longer (extra seconds). */
    public long mutationLifetimeBonus(UUID uuid) {
        if (uuid == null) {
            return 0L;
        }
        return Math.round(profile(uuid).level(SkillType.ETERNAL_BLOOM) * SkillType.ETERNAL_BLOOM.perkPerLevel());
    }

    /** QUICK_LEARNER: more farm-level XP per harvest. */
    public double farmXpMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        return 1.0D + profile(uuid).level(SkillType.QUICK_LEARNER) * SkillType.QUICK_LEARNER.perkPerLevel() / 100.0D;
    }

    /** IRON_STOMACH: the fraction of farming hunger that still applies (1.0 = all of it). */
    public double exhaustionMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        double cut = profile(uuid).level(SkillType.IRON_STOMACH) * SkillType.IRON_STOMACH.perkPerLevel();
        return Math.max(0.0D, 1.0D - cut / 100.0D);
    }

    /** MARKET_SAVVY: crops sell for more. */
    public double sellPriceMultiplier(UUID uuid) {
        if (uuid == null) {
            return 1.0D;
        }
        return 1.0D + profile(uuid).level(SkillType.MARKET_SAVVY) * SkillType.MARKET_SAVVY.perkPerLevel() / 100.0D;
    }

    /** COMPOUND_INTEREST: percent applied on top of the whole farming multiplier. */
    public double multiplierBoostPercent(UUID uuid) {
        if (uuid == null) {
            return 0.0D;
        }
        return profile(uuid).level(SkillType.COMPOUND_INTEREST) * SkillType.COMPOUND_INTEREST.perkPerLevel();
    }

    /**
     * BOUNTIFUL_HARVEST makes farming slightly hungry work — but deliberately
     * tiny. Vanilla costs 4.0 exhaustion for one full hunger point, so the old
     * 1.0-per-level value drained a whole hunger bar in a handful of harvests.
     * The default is 0.1 per level, fully tunable in config.yml, and IRON_STOMACH
     * cuts it further.
     */
    public float exhaustionPerHarvest(UUID uuid) {
        if (uuid == null) {
            return 0.0F;
        }
        double perLevel = plugin.getConfig().getDouble(
                "settings.bountiful-exhaustion-per-level", 0.1D);
        double raw = profile(uuid).level(SkillType.BOUNTIFUL_HARVEST) * perLevel;
        // Hard cap: never drain more than a fifth of one hunger point per harvest.
        return (float) (Math.min(0.8D, Math.max(0.0D, raw)) * exhaustionMultiplier(uuid));
    }

    // ─── Persistence ───

    @SuppressWarnings("unused")
    private static class ProfileDTO {
        String uuid;
        int coins;
        long lifetimeEarned;
        String lastKnownName;
        String skinUrl;
        long blocksMined;
        long kills;
        long deaths;
        long playtimeMillis;
        int newbieSecondsLeft;
        boolean newbieInitialized;
        Boolean newbieProtectionActive;
        Map<String, Integer> skills = new HashMap<>();
        // Daily calendar state
        String dailyMonth;
        List<Integer> dailyDays = new ArrayList<>();
        String lastClaim;
        int streak;
        int totalClaims;
        // Farm level / rebirth / multipliers (absent in old files -> zero, which is correct)
        int farmLevel;
        long farmXp;
        int rebirths;
        double permanentMultiplier;
        double temporaryMultiplier;
    }

    @SuppressWarnings("unused")
    private static class PlayerFile {
        int version = 1;
        List<ProfileDTO> players = new ArrayList<>();
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            PlayerFile data = gson.fromJson(reader, PlayerFile.class);
            if (data == null || data.players == null) {
                return;
            }
            for (ProfileDTO dto : data.players) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(dto.uuid);
                } catch (IllegalArgumentException invalid) {
                    continue;
                }
                PlayerProfile profile = profile(uuid);
                profile.setCoins(dto.coins);
                profile.setLifetimeEarned(dto.lifetimeEarned);
                profile.setLastKnownName(dto.lastKnownName);
                profile.setSkinUrl(dto.skinUrl);
                profile.setBlocksMined(dto.blocksMined);
                profile.setKills(dto.kills);
                profile.setDeaths(dto.deaths);
                profile.setPlaytimeMillis(dto.playtimeMillis);
                profile.setNewbieSecondsLeft(dto.newbieSecondsLeft);
                profile.setNewbieInitialized(dto.newbieInitialized);
                profile.setNewbieProtectionActive(dto.newbieProtectionActive == null || dto.newbieProtectionActive);
                if (dto.skills != null) {
                    dto.skills.forEach((key, lvl) ->
                            SkillType.fromKey(key).ifPresent(skill -> profile.setLevel(skill, lvl)));
                }
                profile.restoreDaily(dto.dailyMonth, dto.dailyDays, dto.lastClaim, dto.streak, dto.totalClaims);
                profile.restoreProgress(dto.farmLevel, dto.farmXp, dto.rebirths,
                        dto.permanentMultiplier, dto.temporaryMultiplier);
            }
            plugin.getLogger().info("Loaded " + profiles.size() + " farmer profile(s) from players.json");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load players.json — starting fresh", e);
        }
    }

    public synchronized void save() {
        PlayerFile data = new PlayerFile();
        for (PlayerProfile profile : profiles.values()) {
            ProfileDTO dto = new ProfileDTO();
            dto.uuid = profile.uuid().toString();
            dto.coins = profile.coins();
            dto.lifetimeEarned = profile.lifetimeEarned();
            dto.lastKnownName = profile.lastKnownName();
            dto.skinUrl = profile.skinUrl();
            dto.blocksMined = profile.blocksMined();
            dto.kills = profile.kills();
            dto.deaths = profile.deaths();
            dto.playtimeMillis = profile.playtimeMillis();
            dto.newbieSecondsLeft = profile.newbieSecondsLeft();
            dto.newbieInitialized = profile.newbieInitialized();
            dto.newbieProtectionActive = profile.newbieProtectionActive();
            profile.snapshot().forEach((skill, lvl) -> {
                if (lvl > 0) {
                    dto.skills.put(skill.key(), lvl);
                }
            });
            dto.dailyMonth = profile.dailyMonthKey();
            dto.dailyDays = new ArrayList<>(profile.claimedDays());
            dto.lastClaim = profile.lastClaimDate();
            dto.streak = profile.streak();
            dto.totalClaims = profile.totalClaims();
            dto.farmLevel = profile.farmLevel();
            dto.farmXp = profile.farmXp();
            dto.rebirths = profile.rebirths();
            dto.permanentMultiplier = profile.permanentMultiplier();
            dto.temporaryMultiplier = profile.temporaryMultiplier();
            data.players.add(dto);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("players.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(data, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save players.json", e);
        }
    }
}
