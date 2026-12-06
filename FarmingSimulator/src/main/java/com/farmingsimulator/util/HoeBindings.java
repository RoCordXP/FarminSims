package com.farmingsimulator.util;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.CropType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Multi-crop hoe bindings.
 *
 * <p>A single hoe can now carry <b>any number</b> of crop → fortune pairs,
 * serialised into one PDC string under {@code farm_crops}:</p>
 *
 * <pre>wheat:1;carrots:2;beetroots:4</pre>
 *
 * <p>Legacy single-crop hoes stamped with {@code farm_crop} + {@code farm_fortune}
 * are still read transparently, so tools forged before the upgrade keep working.</p>
 */
public final class HoeBindings {

    private HoeBindings() {
    }

    /** @return ordered crop → fortune map (never null, possibly empty). */
    public static Map<CropType, Integer> read(FarmingSimulator plugin, ItemStack item) {
        Map<CropType, Integer> bindings = new LinkedHashMap<>();
        if (!ItemFactory.isHoe(item) || !item.hasItemMeta()) {
            return bindings;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();

        String packed = pdc.get(plugin.getKeys().hoeCrops(), PersistentDataType.STRING);
        if (packed != null && !packed.isBlank()) {
            for (String entry : packed.split(";")) {
                String[] pair = entry.split(":");
                if (pair.length != 2) {
                    continue;
                }
                CropType crop = CropType.fromKey(pair[0]).orElse(null);
                if (crop == null) {
                    continue;
                }
                try {
                    bindings.put(crop, Integer.parseInt(pair[1].trim()));
                } catch (NumberFormatException ignored) {
                    // malformed level — skip this pair only
                }
            }
        }

        // Backwards compatibility with v1.0/v1.1 single-crop hoes.
        String legacyCrop = pdc.get(plugin.getKeys().farmCrop(), PersistentDataType.STRING);
        Integer legacyFortune = pdc.get(plugin.getKeys().farmFortune(), PersistentDataType.INTEGER);
        if (legacyCrop != null && legacyFortune != null) {
            CropType crop = CropType.fromKey(legacyCrop).orElse(null);
            if (crop != null) {
                bindings.putIfAbsent(crop, legacyFortune);
            }
        }
        return bindings;
    }

    /** Writes the bindings into the meta (both the packed key and a legacy mirror). */
    public static void write(FarmingSimulator plugin, ItemMeta meta, Map<CropType, Integer> bindings) {
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (bindings.isEmpty()) {
            pdc.remove(plugin.getKeys().hoeCrops());
            pdc.remove(plugin.getKeys().farmCrop());
            pdc.remove(plugin.getKeys().farmFortune());
            return;
        }
        StringBuilder packed = new StringBuilder();
        for (Map.Entry<CropType, Integer> entry : bindings.entrySet()) {
            if (!packed.isEmpty()) {
                packed.append(';');
            }
            packed.append(entry.getKey().key()).append(':').append(entry.getValue());
        }
        pdc.set(plugin.getKeys().hoeCrops(), PersistentDataType.STRING, packed.toString());

        // Mirror the first binding onto the legacy keys so older integrations keep reading.
        Map.Entry<CropType, Integer> first = bindings.entrySet().iterator().next();
        pdc.set(plugin.getKeys().farmCrop(), PersistentDataType.STRING, first.getKey().key());
        pdc.set(plugin.getKeys().farmFortune(), PersistentDataType.INTEGER, first.getValue());
    }

    /** @return the fortune level bound for {@code crop}, or {@code -1} when unbound. */
    public static int levelFor(FarmingSimulator plugin, ItemStack item, CropType crop) {
        Integer level = read(plugin, item).get(crop);
        return level == null ? -1 : level;
    }

    /**
     * Harvest gate.
     *
     * <p>The only requirement is that the hoe <b>carries an enchantment entry for
     * this crop</b> — the bound level is never compared against a minimum. Levels
     * exist purely to scale the fortune yield bonus, so a {@code wheat 1} hoe can
     * reap wheat just as happily as a {@code wheat 10} one (it simply earns less).</p>
     */
    public static boolean canHarvest(FarmingSimulator plugin, ItemStack item, CropType crop) {
        return levelFor(plugin, item, crop) >= 0;
    }
}
