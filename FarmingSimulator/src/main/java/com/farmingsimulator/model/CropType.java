package com.farmingsimulator.model;

import com.farmingsimulator.util.Materials;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Everything the simulator can plant, grouped by the ground it needs.
 *
 * <ul>
 *   <li>{@link SoilKind#FARMLAND} — the classic tilled crops.</li>
 *   <li>{@link SoilKind#SOUL_SAND} — Nether Wart, exactly like vanilla.</li>
 *   <li>{@link SoilKind#GROUND} — every flower, planted on grass or dirt.</li>
 * </ul>
 *
 * <p>Materials resolve through forward-compatible alias chains and may be
 * {@code null} on servers that do not know a given block (e.g. Pale Garden
 * eyeblossoms before 1.21.5). Unsupported entries are simply filtered out by
 * {@link #supported()}, so the plugin never fails to load on older builds.</p>
 */
public enum CropType {

    // ─── Tilled farmland ───
    WHEAT("WHEAT", SoilKind.FARMLAND, Form.AGEABLE, "WHEAT"),
    CARROTS("CARROT", SoilKind.FARMLAND, Form.AGEABLE, "CARROTS", "CARROT_CROPS"),
    POTATOES("POTATO", SoilKind.FARMLAND, Form.AGEABLE, "POTATOES", "POTATO_CROPS"),
    BEETROOTS("BEETROOT", SoilKind.FARMLAND, Form.AGEABLE, "BEETROOTS", "BEETROOT_CROPS"),
    SWEET_BERRIES("SWEET_BERRIES", SoilKind.FARMLAND, Form.AGEABLE, "SWEET_BERRY_BUSH"),
    MELON("MELON", SoilKind.FARMLAND, Form.AGEABLE, "MELON_STEM"),
    PUMPKIN("PUMPKIN", SoilKind.FARMLAND, Form.AGEABLE, "PUMPKIN_STEM"),
    TORCHFLOWER("TORCHFLOWER", SoilKind.FARMLAND, Form.AGEABLE, "TORCHFLOWER_CROP"),

    // ─── Soul sand (Nether Wart grows nowhere else, just like vanilla) ───
    NETHER_WART("NETHER_WART", SoilKind.SOUL_SAND, Form.AGEABLE, "NETHER_WART", "NETHER_WARTS"),

    // ─── Flowers: grass block / dirt ───
    DANDELION("DANDELION", SoilKind.GROUND, Form.FLOWER, "DANDELION"),
    POPPY("POPPY", SoilKind.GROUND, Form.FLOWER, "POPPY"),
    BLUE_ORCHID("BLUE_ORCHID", SoilKind.GROUND, Form.FLOWER, "BLUE_ORCHID"),
    ALLIUM("ALLIUM", SoilKind.GROUND, Form.FLOWER, "ALLIUM"),
    AZURE_BLUET("AZURE_BLUET", SoilKind.GROUND, Form.FLOWER, "AZURE_BLUET"),
    RED_TULIP("RED_TULIP", SoilKind.GROUND, Form.FLOWER, "RED_TULIP"),
    ORANGE_TULIP("ORANGE_TULIP", SoilKind.GROUND, Form.FLOWER, "ORANGE_TULIP"),
    WHITE_TULIP("WHITE_TULIP", SoilKind.GROUND, Form.FLOWER, "WHITE_TULIP"),
    PINK_TULIP("PINK_TULIP", SoilKind.GROUND, Form.FLOWER, "PINK_TULIP"),
    OXEYE_DAISY("OXEYE_DAISY", SoilKind.GROUND, Form.FLOWER, "OXEYE_DAISY"),
    CORNFLOWER("CORNFLOWER", SoilKind.GROUND, Form.FLOWER, "CORNFLOWER"),
    LILY_OF_THE_VALLEY("LILY_OF_THE_VALLEY", SoilKind.GROUND, Form.FLOWER, "LILY_OF_THE_VALLEY"),
    WITHER_ROSE("WITHER_ROSE", SoilKind.GROUND, Form.FLOWER, "WITHER_ROSE"),
    OPEN_EYEBLOSSOM("OPEN_EYEBLOSSOM", SoilKind.GROUND, Form.FLOWER, "OPEN_EYEBLOSSOM"),
    CLOSED_EYEBLOSSOM("CLOSED_EYEBLOSSOM", SoilKind.GROUND, Form.FLOWER, "CLOSED_EYEBLOSSOM"),

    // ─── Tall flowers: two blocks, placed as a proper bisected pair ───
    SUNFLOWER("SUNFLOWER", SoilKind.GROUND, Form.TALL_FLOWER, "SUNFLOWER"),
    LILAC("LILAC", SoilKind.GROUND, Form.TALL_FLOWER, "LILAC"),
    ROSE_BUSH("ROSE_BUSH", SoilKind.GROUND, Form.TALL_FLOWER, "ROSE_BUSH"),
    PEONY("PEONY", SoilKind.GROUND, Form.TALL_FLOWER, "PEONY"),
    PITCHER_PLANT("PITCHER_PLANT", SoilKind.GROUND, Form.TALL_FLOWER, "PITCHER_PLANT");

    /** What a crop needs underneath it. */
    public enum SoilKind {
        /** Tilled farmland — hydrated forever, trample-proof. */
        FARMLAND("FARMLAND", "FARMLAND", "SOIL"),
        /** Soul sand, the only valid bed for Nether Wart. */
        SOUL_SAND("SOUL_SAND", "SOUL_SAND", "SOUL_SOIL"),
        /** Grass or dirt, where flowers belong. */
        GROUND("GRASS_BLOCK", "GRASS_BLOCK", "DIRT", "COARSE_DIRT", "ROOTED_DIRT", "PODZOL", "MYCELIUM", "MOSS_BLOCK");

        private final Material item;
        private final List<Material> accepted = new ArrayList<>();

        SoilKind(String itemName, String... acceptedNames) {
            this.item = Materials.resolveOrNull(itemName);
            for (String name : acceptedNames) {
                Material material = Materials.resolveOrNull(name);
                if (material != null && !accepted.contains(material)) {
                    accepted.add(material);
                }
            }
        }

        /** The block handed out by {@code /farmblock} for this soil kind. */
        public Material item() {
            return item;
        }

        /** Every block type that counts as valid soil (scanned by {@code /farm create}). */
        public List<Material> accepted() {
            return accepted;
        }

        public boolean matches(Material material) {
            return material != null && accepted.contains(material);
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** How a crop physically grows. */
    public enum Form {
        /** Classic {@code Ageable} crop that ripens through stages. */
        AGEABLE,
        /** Single-block flower — always "ripe" the moment it is planted. */
        FLOWER,
        /** Two-block flower placed as a bisected lower + upper pair. */
        TALL_FLOWER
    }

    private final Material yieldType;
    private final Material blockType;
    private final SoilKind soil;
    private final Form form;

    CropType(String yieldName, SoilKind soil, Form form, String blockName, String... blockAliases) {
        this.blockType = Materials.resolveOrNull(concat(blockName, blockAliases));
        this.yieldType = Materials.resolveOrNull(yieldName);
        this.soil = soil;
        this.form = form;
    }

    private static String[] concat(String first, String[] rest) {
        String[] all = new String[rest.length + 1];
        all[0] = first;
        System.arraycopy(rest, 0, all, 1, rest.length);
        return all;
    }

    /** PDC / config key, e.g. {@code "blue_orchid"}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Material blockType() {
        return blockType;
    }

    public Material yieldType() {
        return yieldType;
    }

    public SoilKind soil() {
        return soil;
    }

    public Form form() {
        return form;
    }

    /** False when this server build does not know the block (older/newer release). */
    public boolean supported() {
        return blockType != null && yieldType != null && soil.item() != null;
    }

    public boolean isFlower() {
        return form == Form.FLOWER || form == Form.TALL_FLOWER;
    }

    public boolean isTall() {
        return form == Form.TALL_FLOWER;
    }

    /** True for stem crops (Melon, Pumpkin) whose loose fruit block is suppressed. */
    public boolean stemCrop() {
        return blockType != null && blockType.name().endsWith("_STEM");
    }

    // ─── Lookups ───

    /** Every crop this server can actually plant. */
    public static List<CropType> supportedValues() {
        return Arrays.stream(values()).filter(CropType::supported).toList();
    }

    public static Optional<CropType> fromKey(String input) {
        if (input == null) {
            return Optional.empty();
        }
        String normalized = input.trim().toLowerCase(Locale.ROOT);
        for (CropType type : values()) {
            if (!type.supported()) {
                continue;
            }
            if (type.key().equals(normalized)) {
                return Optional.of(type);
            }
            // singular alias: "carrots" also accepts "carrot"
            if (type.yieldType.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }

    /** @param material a planted <i>block</i> material */
    public static boolean isCropBlock(Material material) {
        return material != null && Arrays.stream(values())
                .anyMatch(type -> type.supported() && type.blockType == material);
    }

    /** @return true when {@code material} is the fruit block of a stem crop. */
    public static boolean isStemFruit(Material material) {
        return material != null && Arrays.stream(values())
                .anyMatch(type -> type.supported() && type.stemCrop() && type.yieldType == material);
    }

    /** Comma separated list for chat feedback. */
    public static String available() {
        return supportedValues().stream().map(CropType::key).collect(Collectors.joining(", "));
    }
}
