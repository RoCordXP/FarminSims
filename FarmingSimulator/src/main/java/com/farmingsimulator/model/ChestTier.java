package com.farmingsimulator.model;

import org.bukkit.Color;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The three grades of supply chest that fall from the sky.
 *
 * <table>
 *   <caption>Payouts and glow</caption>
 *   <tr><th>Tier</th><th>Farm Coins</th><th>Glow</th></tr>
 *   <tr><td>NORMAL</td><td>1-10</td><td>grey</td></tr>
 *   <tr><td>RARE</td><td>20-30</td><td>blue</td></tr>
 *   <tr><td>LEGENDARY</td><td>30-50, plus jackpots</td><td>red</td></tr>
 * </table>
 *
 * <p>Legendary carries two jackpot rolls on top of its base range:
 * <b>1% for 100 coins</b> and <b>0.01% for 1000 coins</b>.</p>
 */
public enum ChestTier {

    NORMAL("Normal Supply", 1, 10, Color.fromRGB(0xBD, 0xC3, 0xC7)),
    RARE("Rare Supply", 20, 30, Color.fromRGB(0x3F, 0x8E, 0xFF)),
    LEGENDARY("Legendary Supply", 30, 50, Color.fromRGB(0xFF, 0x3B, 0x3B));

    private final String defaultName;
    private final int minCoins;
    private final int maxCoins;
    private final Color glow;

    ChestTier(String defaultName, int minCoins, int maxCoins, Color glow) {
        this.defaultName = defaultName;
        this.minCoins = minCoins;
        this.maxCoins = maxCoins;
        this.glow = glow;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public String defaultName() {
        return defaultName;
    }

    public int minCoins() {
        return minCoins;
    }

    public int maxCoins() {
        return maxCoins;
    }

    /** Outline colour while the chest sits on the ground waiting to be claimed. */
    public Color glow() {
        return glow;
    }

    /** The result of opening a chest, so the message can celebrate a jackpot. */
    public record Payout(int coins, boolean jackpot, boolean megaJackpot) {
    }

    /**
     * Rolls the reward.
     *
     * @param min         lower bound, from config
     * @param max         upper bound, from config
     * @param jackpot     percent chance of the 100-coin jackpot (legendary only)
     * @param jackpotCoins how much that jackpot pays
     * @param mega        percent chance of the 1000-coin mega jackpot
     * @param megaCoins   how much the mega jackpot pays
     */
    public Payout roll(int min, int max, double jackpot, int jackpotCoins,
                       double mega, int megaCoins) {
        if (this == LEGENDARY) {
            double dice = ThreadLocalRandom.current().nextDouble() * 100.0D;
            if (dice < mega) {
                return new Payout(megaCoins, true, true);
            }
            if (dice < mega + jackpot) {
                return new Payout(jackpotCoins, true, false);
            }
        }
        int low = Math.min(min, max);
        int high = Math.max(min, max);
        int coins = low == high ? low : ThreadLocalRandom.current().nextInt(low, high + 1);
        return new Payout(coins, false, false);
    }

    public static Optional<ChestTier> fromKey(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        for (ChestTier tier : values()) {
            if (tier.key().equals(normalized)) {
                return Optional.of(tier);
            }
        }
        // Friendly aliases for the spellings players actually type.
        return switch (normalized) {
            case "rarly", "rarely", "rar" -> Optional.of(RARE);
            case "legend", "legendchest", "leg" -> Optional.of(LEGENDARY);
            default -> Optional.empty();
        };
    }

    public static String available() {
        return "normal, rare, legendary";
    }
}
