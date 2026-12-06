package com.farmingsimulator.manager;

import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.model.FarmBlockData;
import com.farmingsimulator.model.FarmRegion;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * JSON persistence for regions + smart soil blocks ({@code plugins/FarmingSimulator/data.json}).
 *
 * <p>Saving is atomic (write to a temp file, then move) and can be invoked from
 * any thread. Loading happens once during enable.</p>
 */
public class StorageManager {

    private final JavaPlugin plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public StorageManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("data.json");
    }

    // ─── DTOs serialized by Gson ───

    @SuppressWarnings("unused")
    private static class DataFile {
        int version;
        List<RegionDTO> regions = new ArrayList<>();
        List<BlockDTO> blocks = new ArrayList<>();
    }

    @SuppressWarnings("unused")
    private static class RegionDTO {
        String name;
        String world;
        int minX, minY, minZ, maxX, maxY, maxZ;
        String crop;
        String owner;
        long createdAt;
    }

    @SuppressWarnings("unused")
    private static class BlockDTO {
        String world;
        int x, y, z;
        String crop;
        String region;
        long createdAt;
        boolean safe;
    }

    // ─── IO ───

    public void load(FarmManager manager) {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            DataFile data = gson.fromJson(reader, DataFile.class);
            if (data == null) {
                return;
            }
            if (data.regions != null) {
                for (RegionDTO dto : data.regions) {
                    CropType.fromKey(dto.crop).ifPresent(crop -> {
                        UUID owner = parseUuid(dto.owner);
                        manager.addRegion(new FarmRegion(dto.name, dto.world,
                                dto.minX, dto.minY, dto.minZ, dto.maxX, dto.maxY, dto.maxZ,
                                crop, owner, dto.createdAt));
                    });
                }
            }
            if (data.blocks != null) {
                for (BlockDTO dto : data.blocks) {
                    CropType.fromKey(dto.crop).ifPresent(crop ->
                            manager.registerBlock(new FarmBlockData(
                                    new BlockKey(dto.world, dto.x, dto.y, dto.z),
                                    crop, dto.region, dto.createdAt, dto.safe)));
                }
            }
            plugin.getLogger().info("Loaded " + manager.regions().size() + " region(s) and "
                    + manager.blockMap().size() + " smart soil block(s) from data.json");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to load data.json — starting with a clean registry", e);
        }
    }

    public synchronized void save(FarmManager manager) {
        DataFile data = new DataFile();
        data.version = 1;
        for (FarmRegion region : manager.regions()) {
            RegionDTO dto = new RegionDTO();
            dto.name = region.name();
            dto.world = region.world();
            dto.minX = region.minX();
            dto.minY = region.minY();
            dto.minZ = region.minZ();
            dto.maxX = region.maxX();
            dto.maxY = region.maxY();
            dto.maxZ = region.maxZ();
            dto.crop = region.crop().key();
            dto.owner = region.owner() == null ? null : region.owner().toString();
            dto.createdAt = region.createdAt();
            data.regions.add(dto);
        }
        for (FarmBlockData block : manager.blockMap().values()) {
            BlockDTO dto = new BlockDTO();
            dto.world = block.key().world();
            dto.x = block.key().x();
            dto.y = block.key().y();
            dto.z = block.key().z();
            dto.crop = block.crop().key();
            dto.region = block.region();
            dto.createdAt = block.createdAt();
            dto.safe = block.safe();
            data.blocks.add(dto);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("data.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(data, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Failed to save data.json", e);
        }
    }

    private UUID parseUuid(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
