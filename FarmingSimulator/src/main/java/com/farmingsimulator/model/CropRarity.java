package com.farmingsimulator.model;

import org.bukkit.Color;

import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Rare crop mutations that can blossom the moment a crop reaches maturity.
 *
 * <table>
 *   <caption>Default odds &amp; payouts — deliberately scarce, so finding one
 *   feels like a genuine event rather than routine</caption>
 *   <tr><th>Rarity</th><th>Chance</th><th>Roughly one every</th><th>Yield</th><th>Glow</th></tr>
 *   <tr><td>SILVER</td><td>2%</td><td>50 plots</td><td>×5</td><td>static white</td></tr>
 *   <tr><td>GOLD</td><td>1%</td><td>100 plots</td><td>×10</td><td>static gold</td></tr>
 *   <tr><td>RAINBOW</td><td>0.25%</td><td>400 plots</td><td>×15</td><td>continuously cycling hue</td></tr>
 * </table>
 *
 * <p>Fractional percentages are fully supported by {@link #roll(double, double, double)}.</p>
 *
 * <p>Each mutation materialises as a floating {@code ItemDisplay} + {@code Interaction}
 * pair. Click it to claim the multiplied harvest; leave it for 60 seconds and it
 * quietly fades back into an ordinary crop.</p>
 */
public enum CropRarity {

    SILVER(2.0D, 5, Color.fromRGB(0xEE, 0xF4, 0xFF), false),
    GOLD(1.0D, 10, Color.fromRGB(0xFF, 0xC4, 0x00), false),
    RAINBOW(0.25D, 15, null, true),

    // ── Weather-exclusive tiers ──
    // These never appear from the ordinary roll; they are unlocked only while
    // their matching storm is overhead, which is what makes a weather front
    // worth dropping everything for.
    /** Candy Storm only — ×20 yield, sugary pink glow. */
    CANDY(12.0D, 20, Color.fromRGB(0xFF, 0x7A, 0xD9), false),
    /** Radioactive Fallout only — ×25 yield, toxic green glow. */
    RADIOACTIVE(10.0D, 25, Color.fromRGB(0x7C, 0xFF, 0x1F), false),
    /** Snowfall only — x18 yield, icy blue glow. */
    SNOW(11.0D, 18, Color.fromRGB(0xBD, 0xEB, 0xFF), false),
    /** Lava Rain only — x24 yield, molten orange glow. */
    LAVA(9.0D, 24, Color.fromRGB(0xFF, 0x6A, 0x00), false),
    /** Natural Rain only — x14 yield, leaf green glow. */
    NATURAL(13.0D, 14, Color.fromRGB(0x5F, 0xD3, 0x5F), false);

    private final double defaultChance;
    private final int defaultMultiplier;
    private final Color glowColor;
    private final boolean animated;

    CropRarity(double defaultChance, int defaultMultiplier, Color glowColor, boolean animated) {
        this.defaultChance = defaultChance;
        this.defaultMultiplier = defaultMultiplier;
        this.glowColor = glowColor;
        this.animated = animated;
    }

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public double defaultChance() {
        return defaultChance;
    }

    public int defaultMultiplier() {
        return defaultMultiplier;
    }

    /** Static glow tint, or {@code null} for RAINBOW (its hue is driven per tick). */
    public Color glowColor() {
        return glowColor;
    }

    /** @return true when the glow colour must be re-written every shimmer tick. */
    public boolean animated() {
        return animated;
    }

    public static Optional<CropRarity> fromKey(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        for (CropRarity rarity : values()) {
            if (rarity.key().equals(normalized)) {
                return Optional.of(rarity);
            }
        }
        return Optional.empty();
    }

    /**
     * Rolls a mutation from rarest to most common so the odds never overlap.
     *
     * @param rainbowChance percentage (0-100) for RAINBOW
     * @param goldChance    percentage (0-100) for GOLD
     * @param silverChance  percentage (0-100) for SILVER
     * @return the mutation, or {@code null} for an ordinary crop
     */
    /** True for tiers that only drop while their weather front is active. */
    public boolean weatherOnly() {
        return ordinal() >= CANDY.ordinal(); // every tier declared after the ordinary three
    }

    public static CropRarity roll(double rainbowChance, double goldChance, double silverChance) {
        double roll = ThreadLocalRandom.current().nextDouble() * 100.0D;
        if (roll < rainbowChance) {
            return RAINBOW;
        }
        if (roll < rainbowChance + goldChance) {
            return GOLD;
        }
        if (roll < rainbowChance + goldChance + silverChance) {
            return SILVER;
        }
        return null;
    }

    /**
     * Smoothly cycling hue used by the RAINBOW shimmer task.
     * HSV→RGB is computed inline so the plugin never touches {@code java.desktop}
     * (headless / minimal JREs stay fully supported).
     */
    public static Color rainbowColor(int tick) {
        double hue = (tick % 120) / 120.0D;          // full loop every 120 shimmer steps
        double sector = hue * 6.0D;
        int index = (int) Math.floor(sector) % 6;
        double fraction = sector - Math.floor(sector);
        int peak = 255;
        int rise = (int) Math.round(fraction * 255.0D);
        int fall = 255 - rise;
        return switch (index) {
            case 0 -> Color.fromRGB(peak, rise, 0);
            case 1 -> Color.fromRGB(fall, peak, 0);
            case 2 -> Color.fromRGB(0, peak, rise);
            case 3 -> Color.fromRGB(0, fall, peak);
            case 4 -> Color.fromRGB(rise, 0, peak);
            default -> Color.fromRGB(peak, 0, fall);
        };
    }
}
