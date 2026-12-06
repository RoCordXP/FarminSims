package com.farmingsimulator.util;

import org.bukkit.Material;

/**
 * Defensive {@link Material} resolution.
 *
 * <p>Future Minecraft releases (all the way to 26.3) may rename enum constants.
 * Every material the plugin touches flows through here with a fallback chain,
 * so a rename degrades gracefully instead of blowing up a listener.</p>
 */
public final class Materials {

    /** Smart soil block. {@code SOIL} is the pre-1.13 name, kept as documentation of intent. */
    public static final Material FARMLAND = resolve("FARMLAND", "SOIL");
    /** Selection wand base item. */
    public static final Material WAND_ITEM = resolve("BLAZE_ROD");
    /** Bonemeal, for the suppressed-fertilizer check. */
    public static final Material BONE_MEAL = resolve("BONE_MEAL");
    /** Air, used when clearing crops on region removal. */
    public static final Material AIR = resolve("AIR", "CAVE_AIR", "VOID_AIR");
    /** Sweet berry bush — contact damage/slow is suppressed on managed plots. */
    public static final Material SWEET_BERRY_BUSH = resolve("SWEET_BERRY_BUSH", "BERRY_BUSH");

    private Materials() {
    }

    /**
     * Lenient resolution: returns the first known alias, or {@code null} when the
     * server simply does not have this block (older or newer release).
     */
    public static Material resolveOrNull(String... names) {
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            Material hit = Material.matchMaterial(name);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    /**
     * Resolves the first matching name; never returns null.
     *
     * @throws IllegalStateException only when no alias exists at all
     *                               (a fundamentally incompatible server)
     */
    public static Material resolve(String primary, String... fallbacks) {
        Material hit = Material.matchMaterial(primary);
        if (hit != null) {
            return hit;
        }
        for (String fallback : fallbacks) {
            hit = Material.matchMaterial(fallback);
            if (hit != null) {
                return hit;
            }
        }
        throw new IllegalStateException(
                "FarmingSimulator: none of the material aliases exist on this server: " + primary);
    }

    /** Plausible future aliases for crop blocks (e.g. "CARROT_CROPS"). */
    public static Material cropBlock(String... names) {
        return resolve(names[0], tail(names));
    }

    public static Material yieldItem(String... names) {
        return resolve(names[0], tail(names));
    }

    private static String[] tail(String[] names) {
        String[] rest = new String[Math.max(0, names.length - 1)];
        System.arraycopy(names, 1, rest, 0, rest.length);
        return rest;
    }
}
