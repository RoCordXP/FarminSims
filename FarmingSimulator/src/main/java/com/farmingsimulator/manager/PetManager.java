package com.farmingsimulator.manager;

import com.farminglib.core.SchedulerAdapter.TaskHandle;
import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropRarity;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetFollow;
import com.farmingsimulator.model.PetMap;
import com.farmingsimulator.model.PetRarity;
import com.farmingsimulator.model.PetRules;
import com.farmingsimulator.model.PetTier;
import com.farmingsimulator.model.PetType;
import com.farmingsimulator.model.PetTransferBook;
import com.farmingsimulator.model.PlayerPets;
import com.farmingsimulator.model.Progression;
import com.farmingsimulator.util.PetItems;
import com.farmingsimulator.util.PortablePetItems;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The pet system's heart: ownership, equipping, following, effects, selling,
 * fusing — and what an equipped pet adds to the farming multiplier.
 *
 * <h3>How a pet follows</h3>
 * <p>Each equipped pet is an {@code ItemDisplay} wearing a skin head, <b>riding the
 * owner</b>. A passenger moves with its vehicle for free on the client, so following
 * costs no teleports and no per-tick movement packets however many players have
 * pets — the only periodic work is a handful of cheap checks every four ticks
 * (turn to face the owner's way, refresh effects, notice a pet that was shaken off).</p>
 *
 * <p>Pet entities are never persistent and every one carries a marker, so a leftover
 * can always be told from a live pet and removed — the same lesson the leaderboard
 * boards taught.</p>
 */
public class PetManager {

    /** Potion effects are refreshed every ~2 s with this duration, so they lapse seconds after unequipping. */
    public static final int EFFECT_TICKS = 100;

    public enum SellStatus {
        OK,
        MISSING,
        LOCKED,
        EQUIPPED
    }

    public record Sold(SellStatus status, OwnedPet pet, long coins) {
    }

    public enum FuseStatus {
        SUCCESS,
        FAILED,
        INVALID
    }

    public record Fused(FuseStatus status, PetRules.FuseCheck check, OwnedPet result, int consumed, double chance) {
    }

    /** One owner's live pets. */
    private static final class Follower {
        final UUID owner;
        final List<ItemDisplay> displays = new ArrayList<>();
        final Set<PotionEffectType> applied = new HashSet<>();
        TaskHandle task;
        long runs;
        long elapsed;
        String signature = "";
        volatile boolean dirty;
        /** The owner's yaw as ONE continuous number — see PetFollow.unwrap for why it must not wrap. */
        double unwrapped;
        /** Yaw seen on the previous run, and yaw at the last keyframe sent (NaN until the first). */
        double lastSeen = Double.NaN;
        double lastSent = Double.NaN;

        Follower(UUID owner) {
            this.owner = owner;
        }
    }

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Map<UUID, PlayerPets> data = new ConcurrentHashMap<>();
    private final PetTransferBook transfers = new PetTransferBook();
    private boolean loadHealthy = true;
    private final Map<BlockKey, PetMap> crates = new ConcurrentHashMap<>();
    /** Glow blocks stamped by {@code /machineblock}: where, and in which colour. */
    private final Map<BlockKey, Integer> machineBlocks = new ConcurrentHashMap<>();
    /** The colour each player last stamped, kept briefly: placing the last block of a stack leaves no item to read. */
    private final Map<java.util.UUID, Integer> pendingGlow = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Follower> followers = new ConcurrentHashMap<>();
    private final Map<String, PotionEffectType> effectCache = new ConcurrentHashMap<>();

    public PetManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("pets.json");
    }

    // ─── Configuration (every value has a default, so an old config.yml keeps working) ───

    public boolean enabled() {
        return plugin.getConfig().getBoolean("pets.enabled", true);
    }

    private double cfg(String path, double fallback) {
        return plugin.getConfig().getDouble(path, fallback);
    }

    public int cost(PetMap map) {
        return Math.max(0, plugin.getConfig().getInt("pets.maps." + map.key() + ".cost", map.cost()));
    }

    public int requiredRebirths(PetMap map) {
        return Math.max(0, plugin.getConfig().getInt("pets.maps." + map.key() + ".required-rebirths", map.requiredRebirths()));
    }

    public double weight(PetRarity rarity) {
        return Math.max(0.0D, cfg("pets.odds." + rarity.key(), rarity.weight()));
    }

    public double goldenChance() {
        return cfg("pets.crate.golden-chance", 2.0D);
    }

    public double rainbowChance() {
        return cfg("pets.crate.rainbow-chance", 0.2D);
    }

    /** Guarantee: a crate pays a legendary at the latest on this roll. 0 turns pity off. */
    public int pityThreshold() {
        return plugin.getConfig().getInt("pets.crate.pity-legendary", 40);
    }

    public double typeMultiplier(PetType type) {
        return cfg("pets.types." + type.key() + ".multiplier", type.baseMultiplier());
    }

    public double tierMultiplier(PetTier tier) {
        return cfg("pets.tiers." + tier.key() + ".multiplier", tier.multiplierFactor());
    }

    public int tierEffectBonus(PetTier tier) {
        return plugin.getConfig().getInt("pets.tiers." + tier.key() + ".effect-bonus", tier.effectBonus());
    }

    public String texture(PetType type) {
        String custom = plugin.getConfig().getString("pets.types." + type.key() + ".texture", "");
        return custom == null || custom.isBlank() ? type.texture() : custom;
    }

    public boolean sellConfirm() {
        return plugin.getConfig().getBoolean("pets.sell.confirm", true);
    }

    /** What an equipped pet adds to the multiplier. */
    public double petMultiplier(OwnedPet pet) {
        return PetRules.multiplier(typeMultiplier(pet.type()), tierMultiplier(pet.tier()));
    }

    /** Farm Coins a pet sells for. */
    public long sellValue(OwnedPet pet) {
        double base = cfg("pets.sell." + pet.type().rarity().key(), pet.type().rarity().sellBase());
        double map = cfg("pets.maps." + pet.type().map().key() + ".sell-factor", pet.type().map().sellFactor());
        double tier = cfg("pets.tiers." + pet.tier().key() + ".sell-factor", pet.tier().sellFactor());
        return PetRules.sellValue(base, map, tier);
    }

    // ─── Ownership ───

    public PlayerPets pets(UUID uuid) {
        return data.computeIfAbsent(uuid, key -> new PlayerPets());
    }

    /** Adds a pet to the farmer's collection, or returns {@code null} when the 50-pet limit is reached. */
    public OwnedPet grant(UUID owner, PetType type, PetTier tier) {
        OwnedPet pet = OwnedPet.create(type, tier);
        return pets(owner).add(pet) ? pet : null;
    }

    /** What the farmer's equipped pets add to the multiplier — merged into the one number everybody sees. */
    public double multiplierPart(UUID uuid) {
        PlayerPets owned = data.get(uuid);
        if (owned == null) {
            return 0.0D;
        }
        double sum = 0.0D;
        for (OwnedPet pet : owned.equippedSnapshot()) {
            sum += petMultiplier(pet);
        }
        return sum;
    }

    public PlayerPets.EquipResult equip(Player player, UUID petId) {
        PlayerPets.EquipResult result = pets(player.getUniqueId()).equip(petId);
        if (result == PlayerPets.EquipResult.EQUIPPED) {
            refresh(player);
        }
        return result;
    }

    public boolean unequip(Player player, UUID petId) {
        boolean changed = pets(player.getUniqueId()).unequip(petId);
        if (changed) {
            refresh(player);
        }
        return changed;
    }

    // Transfers serialize with save(), so a receipt and its pet ownership share one atomic file update.
    public enum ItemStatus { OK, MISSING, LOCKED, EQUIPPED, INVENTORY_FULL, STORAGE_FULL, INVALID, SAVE_FAILED }
    public record ItemResult(ItemStatus status, OwnedPet pet) { }

    public synchronized ItemResult withdrawItem(Player player, UUID petId) {
        if (!loadHealthy) return new ItemResult(ItemStatus.SAVE_FAILED, null);
        int slot = freeStorageSlot(player);
        if (slot < 0) return new ItemResult(ItemStatus.INVENTORY_FULL, null);
        PlayerPets source = pets(player.getUniqueId());
        PetTransferBook.Result result = transfers.withdraw(player.getUniqueId(), source, petId);
        if (result.status() != PetTransferBook.Status.OK) {
            return new ItemResult(ItemStatus.valueOf(result.status().name()), null);
        }
        PetTransferBook.Voucher voucher = result.voucher();
        ItemStack head;
        try {
            head = PortablePetItems.create(plugin, voucher);
        } catch (RuntimeException failed) {
            transfers.undoWithdraw(source, voucher);
            return new ItemResult(ItemStatus.SAVE_FAILED, voucher.pet());
        }
        if (!writeState()) {
            transfers.undoWithdraw(source, voucher);
            return new ItemResult(ItemStatus.SAVE_FAILED, voucher.pet());
        }
        // Pending delivery was saved first. A crash before delivery can be recovered on next login.
        player.getInventory().setItem(slot, head);
        try {
            player.saveData();
            transfers.markDelivered(voucher.token());
            writeState();
        } catch (RuntimeException failed) {
            plugin.getLogger().warning("Pet item delivery remains pending for " + player.getName());
        }
        return new ItemResult(ItemStatus.OK, voucher.pet());
    }

    /** Saves ownership and removes the receipt before the listener consumes the held head. */
    public synchronized ItemResult depositItem(Player player, UUID token) {
        if (!loadHealthy) return new ItemResult(ItemStatus.SAVE_FAILED, null);
        if (token == null) return new ItemResult(ItemStatus.INVALID, null);
        PetTransferBook.Voucher voucher = transfers.get(token);
        if (voucher == null) return new ItemResult(ItemStatus.INVALID, null);
        for (PlayerPets inventory : data.values()) {
            if (inventory.find(voucher.pet().id()) != null) return new ItemResult(ItemStatus.INVALID, null);
        }
        PlayerPets target = pets(player.getUniqueId());
        PetTransferBook.Result result = transfers.redeem(token, target);
        if (result.status() == PetTransferBook.Status.FULL) return new ItemResult(ItemStatus.STORAGE_FULL, voucher.pet());
        if (result.status() != PetTransferBook.Status.OK) return new ItemResult(ItemStatus.INVALID, null);
        if (!writeState()) {
            transfers.undoRedeem(target, voucher);
            return new ItemResult(ItemStatus.SAVE_FAILED, voucher.pet());
        }
        return new ItemResult(ItemStatus.OK, voucher.pet());
    }

    /** Retry only unsaved physical deliveries, never already-delivered trade items. */
    public synchronized void recoverPetItems(Player player) {
        if (!loadHealthy) return;
        for (PetTransferBook.Voucher voucher : transfers.pending(player.getUniqueId())) {
            boolean held = false;
            for (ItemStack stack : player.getInventory().getContents()) {
                if (voucher.token().equals(PortablePetItems.token(plugin, stack))) {
                    held = true;
                    break;
                }
            }
            if (!held) {
                int slot = freeStorageSlot(player);
                if (slot < 0) return; // keep pending; /petinv and the next login retry
                player.getInventory().setItem(slot, PortablePetItems.create(plugin, voucher));
            }
            player.saveData();
            transfers.markDelivered(voucher.token());
            writeState();
        }
    }

    private static int freeStorageSlot(Player player) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (contents[slot] == null || contents[slot].getType() == org.bukkit.Material.AIR) return slot;
        }
        return -1;
    }

    /** Sells a pet for Farm Coins. Locked and equipped pets are refused. */
    public Sold sell(Player player, UUID petId) {
        UUID id = player.getUniqueId();
        PlayerPets owned = pets(id);
        OwnedPet pet = owned.find(petId);
        if (pet == null) {
            return new Sold(SellStatus.MISSING, null, 0L);
        }
        if (pet.locked()) {
            return new Sold(SellStatus.LOCKED, pet, 0L);
        }
        if (owned.isEquipped(petId)) {
            return new Sold(SellStatus.EQUIPPED, pet, 0L);
        }
        if (!owned.remove(petId)) {
            return new Sold(SellStatus.MISSING, null, 0L);
        }
        long value = sellValue(pet);
        plugin.getSkillManager().profile(id).addCoins((int) Math.min(Integer.MAX_VALUE / 2L, value));
        pushLeaderboards();
        saveAsync();
        return new Sold(SellStatus.OK, pet, value);
    }

    /**
     * The Pet Machine. Five pets of one type and line upgrade for certain; fewer
     * upgrade with {@code count / 5} odds, and whatever does not make it is lost.
     */
    public Fused fuse(Player player, List<UUID> ids) {
        PlayerPets owned = pets(player.getUniqueId());
        List<OwnedPet> inputs = new ArrayList<>();
        for (UUID petId : new LinkedHashSet<>(ids)) {
            OwnedPet pet = owned.find(petId);
            if (pet == null || pet.locked() || owned.isEquipped(petId)) {
                return new Fused(FuseStatus.INVALID, null, null, 0, 0.0D);
            }
            inputs.add(pet);
        }
        PetRules.FuseCheck check = PetRules.checkFusion(inputs);
        if (check != PetRules.FuseCheck.OK) {
            return new Fused(FuseStatus.INVALID, check, null, 0, 0.0D);
        }

        double chance = PetRules.fusionChance(inputs.size());
        PetType type = inputs.get(0).type();
        PetTier next = inputs.get(0).tier().next();
        boolean success = ThreadLocalRandom.current().nextDouble() < chance;

        for (OwnedPet pet : inputs) {
            owned.remove(pet.id());
        }
        OwnedPet result = null;
        if (success) {
            result = OwnedPet.create(type, next); // at least one slot was just freed, so it always fits
            owned.add(result);
        }
        saveAsync();
        return new Fused(success ? FuseStatus.SUCCESS : FuseStatus.FAILED, PetRules.FuseCheck.OK, result,
                inputs.size(), chance);
    }

    // ─── Crates ───

    public void addCrate(Block block, PetMap map) {
        BlockKey key = BlockKey.of(block);
        crates.put(key, map);
        if (plugin.getPetCrates() != null) {
            plugin.getPetCrates().refresh(key, map); // the block glows and the hologram appears at once
        }
        saveAsync();
    }

    public boolean removeCrate(Block block) {
        BlockKey key = BlockKey.of(block);
        boolean removed = crates.remove(key) != null;
        if (removed) {
            if (plugin.getPetCrates() != null) {
                plugin.getPetCrates().remove(key);
            }
            saveAsync();
        }
        return removed;
    }

    public PetMap crateAt(Block block) {
        return crates.isEmpty() ? null : crates.get(BlockKey.of(block));
    }

    public Map<BlockKey, PetMap> crates() {
        return Map.copyOf(crates);
    }

    // ─── Glow blocks (/machineblock) ───

    /** Remembers the colour an admin just stamped, so a stack running out still places a glow block. */
    public void setPendingGlow(java.util.UUID player, Integer color) {
        if (color == null) {
            pendingGlow.remove(player);
        } else {
            pendingGlow.put(player, color);
        }
    }

    /** The colour to fall back on when the placed item carries none; consumed by the placement. */
    public Integer consumePendingGlow(java.util.UUID player) {
        return pendingGlow.remove(player);
    }

    public void addMachineBlock(Block block, int color) {
        BlockKey key = BlockKey.of(block);
        machineBlocks.put(key, color);
        if (plugin.getPetCrates() != null) {
            plugin.getPetCrates().refreshMachine(key, color); // the glow and the hologram appear at once
        }
        saveAsync();
    }

    public boolean removeMachineBlock(Block block) {
        BlockKey key = BlockKey.of(block);
        boolean removed = machineBlocks.remove(key) != null;
        if (removed) {
            if (plugin.getPetCrates() != null) {
                plugin.getPetCrates().remove(key);
            }
            saveAsync();
        }
        return removed;
    }

    /** The colour this block was stamped with, or {@code null} when it is not a glow block. */
    public Integer machineBlockAt(Block block) {
        return machineBlocks.isEmpty() ? null : machineBlocks.get(BlockKey.of(block));
    }

    public Map<BlockKey, Integer> machineBlocks() {
        return Map.copyOf(machineBlocks);
    }

    // ─── Following ───

    /** (Re)creates the farmer's pets around them. Safe to call whenever; it always starts clean. */
    public void startFollowing(Player player) {
        if (!enabled() || !player.isOnline() || player.isDead()) {
            return;
        }
        stopFollowing(player.getUniqueId());
        Follower follower = new Follower(player.getUniqueId());
        followers.put(follower.owner, follower);
        spawnAll(player, follower);
        follower.task = plugin.getSched().runAtFixedRateFor(plugin, player,
                () -> tick(player, follower), period(), period());
    }

    /** Removes the farmer's pet displays, stops the task and strips the effects the pets granted. */
    public void stopFollowing(UUID owner) {
        Follower follower = followers.remove(owner);
        if (follower == null) {
            return;
        }
        cancel(follower.task);
        for (ItemDisplay display : follower.displays) {
            try {
                display.remove();
            } catch (Throwable ignored) {
                // already gone
            }
        }
        follower.displays.clear();
        Player player = Bukkit.getPlayer(owner);
        if (player != null) {
            stripEffects(player, follower.applied);
        }
    }

    public boolean isFollowing(UUID owner) {
        return followers.containsKey(owner);
    }

    /** Tells the follower task to rebuild on its next run — equipped pets changed. */
    public void refresh(Player player) {
        Follower follower = followers.get(player.getUniqueId());
        if (follower == null) {
            startFollowing(player);
        } else {
            follower.dirty = true;
        }
    }

    // ─── Follow settings ───

    /** Ticks between follow checks. Two is five keyframes a second while turning, which the client smooths into motion. */
    private long period() {
        return Math.max(1L, plugin.getConfig().getLong("pets.follow.update-ticks", 2L));
    }

    /** How long the client glides to each keyframe — a little over the period, so keyframes overlap and never stall. */
    private int glide() {
        return Math.max(1, plugin.getConfig().getInt("pets.follow.interpolation-ticks", (int) period() + 1));
    }

    private PetFollow.Layout layout() {
        PetFollow.Layout d = PetFollow.Layout.defaults();
        return new PetFollow.Layout(
                cfg("pets.follow.side", d.side()), cfg("pets.follow.back", d.back()),
                cfg("pets.follow.up", d.up()), cfg("pets.follow.rear-back", d.rearBack()),
                cfg("pets.follow.rear-up", d.rearUp()), cfg("pets.follow.scale", d.scale()),
                cfg("pets.follow.bob", d.bob()),
                Math.max(1, plugin.getConfig().getInt("pets.follow.bob-ticks", d.bobTicks())),
                cfg("pets.follow.yaw-offset", d.yawOffset()));
    }

    /** True once every {@code everyTicks} game ticks, counted in follow runs. */
    private boolean due(Follower follower, long everyTicks) {
        return follower.runs % Math.max(1L, everyTicks / period()) == 0;
    }

    /**
     * One pet's full pose for an owner looking along {@code yaw}: where it floats and which way its head points.
     *
     * <p>Both live in the <i>transformation</i>, never in the entity's own yaw. The client glides a display's
     * transformation between keyframes; the entity's yaw it does not — turning the entity moved the pets in hard
     * steps, which is what looked choppy. The entity itself is spawned facing 0 and never turned.</p>
     */
    private static Transformation transformation(PetFollow.Layout layout, int slot, int count,
                                                 double yaw, double unwrapped, long tick) {
        double[] at = PetFollow.world(yaw, PetFollow.spot(slot, count, layout));
        double y = at[1] + PetFollow.bob(tick, layout.bob(), layout.bobTicks(), slot);
        float scale = (float) layout.scale();
        return new Transformation(new Vector3f((float) at[0], (float) y, (float) at[2]),
                new AxisAngle4f((float) PetFollow.heading(unwrapped, layout.yawOffset()), 0.0F, 1.0F, 0.0F),
                new Vector3f(scale, scale, scale), new AxisAngle4f(0.0F, 0.0F, 0.0F, 1.0F));
    }

    private void tick(Player player, Follower follower) {
        if (followers.get(follower.owner) != follower || !player.isOnline()) {
            cancel(follower.task);
            return;
        }
        follower.runs++;
        follower.elapsed += period();

        // Keep the owner's yaw as one continuous number on EVERY run, even when nothing is sent.
        double raw = player.getLocation().getYaw();
        double previous = follower.lastSeen;
        follower.unwrapped = Double.isNaN(previous) ? raw : PetFollow.unwrap(follower.unwrapped, previous, raw);
        follower.lastSeen = raw;

        List<OwnedPet> equipped = pets(follower.owner).equippedSnapshot();
        String signature = signature(equipped);

        boolean mounted = true;
        for (ItemDisplay display : follower.displays) {
            if (!display.isValid() || !player.equals(display.getVehicle())) {
                mounted = false;
                break;
            }
        }
        // Equipped pets changed, a pet was shaken off (a teleport ejects passengers), or the angle has grown
        // so large a float would lose precision (thousands of full turns): rebuild from a clean heading.
        if (follower.dirty || !signature.equals(follower.signature) || (!mounted && due(follower, 6))
                || Math.abs(follower.unwrapped) > 3000.0D) {
            follower.dirty = false;
            for (ItemDisplay display : follower.displays) {
                try {
                    display.remove();
                } catch (Throwable ignored) {
                    // already gone
                }
            }
            follower.displays.clear();
            spawnAll(player, follower);
            applyEffects(player, follower, equipped);
            return;
        }
        if (follower.displays.isEmpty()) {
            if (due(follower, 20)) {
                applyEffects(player, follower, equipped); // strips whatever was left over
            }
            return;
        }

        // A keyframe only when it is worth one: the owner turned, or has just stopped turning, or the bob is due.
        // A farmer standing still sends nothing but the slow bob.
        PetFollow.Layout layout = layout();
        boolean turning = PetFollow.shouldSend(follower.lastSent, previous, raw, cfg("pets.follow.yaw-threshold", 1.0D));
        boolean bobbing = layout.bob() > 0.0D && due(follower, 10);
        if (turning || bobbing) {
            follower.lastSent = raw;
            // A turn glides over a few ticks; a bob-only keyframe glides across the whole gap to the next.
            int duration = turning ? glide() : Math.max(glide(), 10);
            long arrival = follower.elapsed + duration; // sample the bob where the pet WILL be, not where it is
            for (int slot = 0; slot < follower.displays.size(); slot++) {
                ItemDisplay display = follower.displays.get(slot);
                display.setInterpolationDelay(0);
                display.setInterpolationDuration(duration);
                display.setTransformation(transformation(layout, slot, equipped.size(), raw, follower.unwrapped, arrival));
            }
        }
        // Rainbow pets cycle their glow.
        if (due(follower, 4)) {
            for (int slot = 0; slot < follower.displays.size() && slot < equipped.size(); slot++) {
                if (equipped.get(slot).tier().animated()) {
                    follower.displays.get(slot).setGlowColorOverride(CropRarity.rainbowColor((int) follower.elapsed));
                }
            }
        }
        if (due(follower, 10)) {
            applyEffects(player, follower, equipped);
        }
    }

    private void spawnAll(Player player, Follower follower) {
        // A leftover from a previous run of the plugin (a reload) would otherwise ride along forever.
        for (Entity passenger : player.getPassengers()) {
            if (passenger.getPersistentDataContainer().has(plugin.getKeys().petEntity(), PersistentDataType.BYTE)
                    && !isLive(passenger)) {
                passenger.remove();
            }
        }
        List<OwnedPet> equipped = pets(follower.owner).equippedSnapshot();
        follower.signature = signature(equipped);

        // A fresh display has no interpolation history, so start from a clean heading.
        double raw = player.getLocation().getYaw();
        follower.unwrapped = raw;
        follower.lastSeen = raw;
        follower.lastSent = raw;
        PetFollow.Layout layout = layout();

        for (int slot = 0; slot < equipped.size(); slot++) {
            OwnedPet pet = equipped.get(slot);
            Transformation start = transformation(layout, slot, equipped.size(), raw, follower.unwrapped, follower.elapsed);
            ItemDisplay display = player.getWorld().spawn(player.getLocation(), ItemDisplay.class, entity -> {
                entity.setItemStack(PetItems.head(texture(pet.type())));
                entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.HEAD);
                entity.setBillboard(Display.Billboard.FIXED);
                entity.setPersistent(false);
                entity.setViewRange((float) cfg("pets.follow.view-range", 48.0D) / 64.0F);
                entity.setInterpolationDelay(0);
                entity.setInterpolationDuration(0);
                entity.setTransformation(start);
                // The entity is NEVER turned: spawning at the owner's location gave it the owner's yaw, so reset it.
                // All turning lives in the transformation, which the client can interpolate.
                entity.setRotation(0.0F, 0.0F);
                // The glow shows which line the pet is on — white, gold, or a cycling rainbow.
                entity.setGlowing(true);
                entity.setGlowColorOverride(Color.fromRGB(pet.tier().glowRgb()));
                entity.getPersistentDataContainer().set(plugin.getKeys().petEntity(), PersistentDataType.BYTE, (byte) 1);
                entity.getPersistentDataContainer().set(plugin.getKeys().petOwner(), PersistentDataType.STRING,
                        follower.owner.toString());
            });
            if (player.addPassenger(display)) {
                follower.displays.add(display);
            } else {
                display.remove(); // never leave a head standing in the world
            }
        }
        // Fewer pets mounted than equipped: forget the signature so the next run tries again.
        if (follower.displays.size() != equipped.size()) {
            follower.signature = "retry";
        }
    }

    private static String signature(List<OwnedPet> equipped) {
        StringBuilder out = new StringBuilder();
        for (OwnedPet pet : equipped) {
            out.append(pet.id()).append(',');
        }
        return out.toString();
    }

    // ─── Effects ───

    private void applyEffects(Player player, Follower follower, List<OwnedPet> equipped) {
        Map<PotionEffectType, Integer> wanted = new HashMap<>();
        int cap = Math.max(0, plugin.getConfig().getInt("pets.effects.max-amplifier", 3));
        for (OwnedPet pet : equipped) {
            for (PetType.Effect effect : pet.type().effects()) {
                PotionEffectType type = effectType(effect.key());
                if (type == null) {
                    continue;
                }
                int amplifier = Math.min(cap, effect.amplifier() + tierEffectBonus(pet.tier()));
                wanted.merge(type, amplifier, Math::max);
            }
        }
        for (Map.Entry<PotionEffectType, Integer> entry : wanted.entrySet()) {
            PotionEffectType type = entry.getKey();
            int amplifier = entry.getValue();
            PotionEffect existing = player.getPotionEffect(type);
            // Never clobber something stronger or longer that came from elsewhere (a beacon, a potion).
            if (existing != null && (existing.getAmplifier() > amplifier
                    || (existing.getAmplifier() == amplifier && existing.getDuration() > EFFECT_TICKS + 20))) {
                continue;
            }
            player.addPotionEffect(new PotionEffect(type, EFFECT_TICKS, amplifier, true, false, true));
        }
        Set<PotionEffectType> stale = new HashSet<>(follower.applied);
        stale.removeAll(wanted.keySet());
        stripEffects(player, stale);
        follower.applied.clear();
        follower.applied.addAll(wanted.keySet());
    }

    /** Removes only effects that look like ours (short, ambient) — never a long vanilla potion. */
    private void stripEffects(Player player, Collection<PotionEffectType> types) {
        for (PotionEffectType type : types) {
            PotionEffect current = player.getPotionEffect(type);
            if (current != null && current.getDuration() <= EFFECT_TICKS + 20) {
                player.removePotionEffect(type);
            }
        }
    }

    private PotionEffectType effectType(String key) {
        PotionEffectType cached = effectCache.get(key);
        if (cached != null) {
            return cached;
        }
        PotionEffectType resolved = Registry.POTION_EFFECT_TYPE.get(NamespacedKey.minecraft(key));
        if (resolved != null) {
            effectCache.put(key, resolved);
        }
        return resolved;
    }

    // ─── Strays ───

    private boolean isLive(Entity entity) {
        UUID id = entity.getUniqueId();
        for (Follower follower : followers.values()) {
            for (ItemDisplay display : follower.displays) {
                if (display.getUniqueId().equals(id)) {
                    return true;
                }
            }
        }
        return (plugin.getPetRolls() != null && plugin.getPetRolls().owns(id))
                || (plugin.getPetCrates() != null && plugin.getPetCrates().owns(id));
    }

    /** Removes pet entities nobody owns — leftovers of a reload or an old build. */
    public int purgeStray(Collection<? extends Entity> entities) {
        int removed = 0;
        for (Entity entity : entities) {
            if (!entity.getPersistentDataContainer().has(plugin.getKeys().petEntity(), PersistentDataType.BYTE)
                    || isLive(entity)) {
                continue;
            }
            try {
                entity.remove();
                removed++;
            } catch (Throwable ignored) {
                // already gone
            }
        }
        return removed;
    }

    // ─── Names, icons ───

    public String petName(PetType type) {
        String name = plugin.getLanguageManager().raw("pets.names." + type.key());
        return name.isEmpty() ? type.defaultName() : name;
    }

    /** The pet's name as its line shows it: plain, golden, or rainbow. */
    public Component displayName(OwnedPet pet) {
        return plugin.getLanguageManager().parseItem("pets.display-" + pet.tier().key(),
                Placeholder.parsed("name", petName(pet.type())));
    }

    public Component tierLabel(PetTier tier) {
        return plugin.getLanguageManager().parseItem("pets.tiers." + tier.key());
    }

    public Component rarityLabel(PetRarity rarity) {
        return plugin.getLanguageManager().parseItem("pets.rarities." + rarity.key());
    }

    private String effectName(String key) {
        String name = plugin.getLanguageManager().raw("pets.effects." + key);
        return name.isEmpty() ? key.replace('_', ' ') : name;
    }

    /**
     * The icon every pet GUI draws: the pet's skin head, named for its line, with
     * rarity, multiplier, effects and value in the lore.
     */
    public ItemStack icon(OwnedPet pet, boolean equipped, boolean hints) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = PetItems.head(texture(pet.type()));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(displayName(pet));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.empty());
        // One header line — "Legendary · Rainbow" — instead of two, then the numbers, then a quiet footer.
        lore.add(lang.parseItem("pets.lore-header",
                Placeholder.component("rarity", rarityLabel(pet.type().rarity())),
                Placeholder.component("tier", tierLabel(pet.tier()))));
        lore.add(lang.parseItem("pets.lore-multiplier",
                Placeholder.parsed("multiplier", Progression.format(petMultiplier(pet)))));
        int cap = Math.max(0, plugin.getConfig().getInt("pets.effects.max-amplifier", 3));
        for (PetType.Effect effect : pet.type().effects()) {
            int level = Math.min(cap, effect.amplifier() + tierEffectBonus(pet.tier())) + 1;
            lore.add(lang.parseItem("pets.lore-effect",
                    Placeholder.parsed("effect", effectName(effect.key())),
                    Placeholder.parsed("level", PetRules.roman(level))));
        }
        lore.add(Component.empty());
        lore.add(lang.parseItem("pets.lore-value", Placeholder.parsed("value", String.valueOf(sellValue(pet)))));
        lore.add(lang.parseItem("pets.lore-map", Placeholder.parsed("map", lang.raw("pets.maps." + pet.type().map().key()))));
        if (equipped) {
            lore.add(lang.parseItem("pets.lore-equipped"));
        }
        if (pet.locked()) {
            lore.add(lang.parseItem("pets.lore-locked"));
        }
        if (hints) {
            lore.add(Component.empty());
            lore.addAll(lang.parseItemList("pets.hint-inventory-v2"));
        }
        meta.lore(lore);
        if (equipped) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        return item;
    }

    /** A crate preview of a pet — the normal line, with its odds of coming out. */
    public ItemStack preview(PetType type) {
        LanguageManager lang = plugin.getLanguageManager();
        ItemStack item = icon(new OwnedPet(new UUID(0L, 0L), type, PetTier.NORMAL, 0L, false), false, false);
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = new ArrayList<>(meta.lore() == null ? List.<Component>of() : meta.lore());
        double chance = PetRules.chancePercent(type, weight(PetRarity.NORMAL), weight(PetRarity.RARE),
                weight(PetRarity.LEGENDARY));
        lore.add(Component.empty());
        lore.add(lang.parseItem("pets.lore-chance",
                Placeholder.parsed("chance", String.format(java.util.Locale.ROOT, "%.1f", chance))));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    // ─── Persistence ───

    @SuppressWarnings("unused")
    private static class PetDTO {
        String id;
        String type;
        String tier;
        long at;
        boolean locked;
    }

    @SuppressWarnings("unused")
    private static class PlayerDTO {
        String uuid;
        List<PetDTO> pets = new ArrayList<>();
        List<String> equipped = new ArrayList<>();
        int[] pity;
        int rolls;
        List<String> discovered = new ArrayList<>();
    }

    @SuppressWarnings("unused")
    private static class MachineDTO {
        String world;
        int x;
        int y;
        int z;
        int glow;
    }

    @SuppressWarnings("unused")
    private static class CrateDTO {
        String world;
        int x;
        int y;
        int z;
        String map;
    }

    @SuppressWarnings("unused")
    private static class PetFile {
        int version = 2;
        List<PlayerDTO> players = new ArrayList<>();
        List<CrateDTO> crates = new ArrayList<>();
        List<MachineDTO> machineBlocks = new ArrayList<>();
        List<ItemVoucherDTO> itemVouchers = new ArrayList<>();
    }

    @SuppressWarnings("unused")
    private static class ItemVoucherDTO {
        String token;
        String issuer;
        PetDTO pet;
        boolean delivered;
    }

    public void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file)) {
            PetFile saved = gson.fromJson(reader, PetFile.class);
            if (saved == null) {
                loadHealthy = false;
                return;
            }
            if (saved.players != null) {
                for (PlayerDTO dto : saved.players) {
                    try {
                        UUID uuid = UUID.fromString(dto.uuid);
                        List<OwnedPet> pets = new ArrayList<>();
                        for (PetDTO pet : dto.pets) {
                            PetType type = PetType.fromKey(pet.type).orElse(null);
                            PetTier tier = PetTier.fromKey(pet.tier).orElse(PetTier.NORMAL);
                            if (type != null) {
                                pets.add(new OwnedPet(UUID.fromString(pet.id), type, tier, pet.at, pet.locked));
                            }
                        }
                        List<UUID> equipped = new ArrayList<>();
                        for (String id : dto.equipped) {
                            equipped.add(UUID.fromString(id));
                        }
                        pets(uuid).restore(pets, equipped, dto.pity, dto.discovered, dto.rolls);
                    } catch (IllegalArgumentException invalid) {
                        // one corrupt farmer must not cost everybody their pets
                    }
                }
            }
            if (saved.crates != null) {
                for (CrateDTO crate : saved.crates) {
                    PetMap map = PetMap.fromKey(crate.map).orElse(null);
                    if (map != null && crate.world != null) {
                        crates.put(new BlockKey(crate.world, crate.x, crate.y, crate.z), map);
                    }
                }
            }
            if (saved.machineBlocks != null) {
                for (MachineDTO block : saved.machineBlocks) {
                    if (block.world != null) {
                        machineBlocks.put(new BlockKey(block.world, block.x, block.y, block.z), block.glow);
                    }
                }
            }
            List<PetTransferBook.Voucher> vouchers = new ArrayList<>();
            if (saved.itemVouchers != null) {
                for (ItemVoucherDTO dto : saved.itemVouchers) {
                    try {
                        PetType type = PetType.fromKey(dto.pet.type).orElseThrow();
                        PetTier tier = PetTier.fromKey(dto.pet.tier).orElseThrow();
                        OwnedPet pet = new OwnedPet(UUID.fromString(dto.pet.id), type, tier, dto.pet.at, false);
                        boolean alreadyOwned = data.values().stream().anyMatch(bag -> bag.find(pet.id()) != null);
                        if (!alreadyOwned) vouchers.add(new PetTransferBook.Voucher(UUID.fromString(dto.token),
                                UUID.fromString(dto.issuer), pet, dto.delivered));
                    } catch (RuntimeException invalid) {
                        plugin.getLogger().warning("Skipping invalid pet-item receipt in pets.json");
                    }
                }
            }
            transfers.restore(vouchers);
            loadHealthy = true;
            plugin.getLogger().info("Loaded pets for " + data.size() + " farmer(s) and " + crates.size()
                    + " crate block(s) from pets.json");
        } catch (Exception failed) {
            loadHealthy = false;
            plugin.getLogger().log(Level.SEVERE, "Failed to load pets.json; pet saving/transfers disabled to protect the file", failed);
        }
    }

    public synchronized void save() {
        writeState();
    }

    private boolean writeState() {
        if (!loadHealthy) return false;
        PetFile out = new PetFile();
        for (Map.Entry<UUID, PlayerPets> entry : data.entrySet()) {
            PlayerPets owned = entry.getValue();
            if (owned.size() == 0 && owned.rolls() == 0 && owned.discoveredCount() == 0) {
                continue;
            }
            PlayerDTO dto = new PlayerDTO();
            dto.uuid = entry.getKey().toString();
            for (OwnedPet pet : owned.snapshot()) {
                PetDTO p = new PetDTO();
                p.id = pet.id().toString();
                p.type = pet.type().key();
                p.tier = pet.tier().key();
                p.at = pet.obtainedAt();
                p.locked = pet.locked();
                dto.pets.add(p);
            }
            for (OwnedPet pet : owned.equippedSnapshot()) {
                dto.equipped.add(pet.id().toString());
            }
            dto.pity = new int[PetMap.values().length];
            for (PetMap map : PetMap.values()) {
                dto.pity[map.ordinal()] = owned.pity(map);
            }
            dto.rolls = owned.rolls();
            dto.discovered = new ArrayList<>(owned.discoveredSnapshot());
            out.players.add(dto);
        }
        for (Map.Entry<BlockKey, PetMap> entry : crates.entrySet()) {
            CrateDTO crate = new CrateDTO();
            crate.world = entry.getKey().world();
            crate.x = entry.getKey().x();
            crate.y = entry.getKey().y();
            crate.z = entry.getKey().z();
            crate.map = entry.getValue().key();
            out.crates.add(crate);
        }
        for (Map.Entry<BlockKey, Integer> entry : machineBlocks.entrySet()) {
            MachineDTO block = new MachineDTO();
            block.world = entry.getKey().world();
            block.x = entry.getKey().x();
            block.y = entry.getKey().y();
            block.z = entry.getKey().z();
            block.glow = entry.getValue();
            out.machineBlocks.add(block);
        }
        for (PetTransferBook.Voucher voucher : transfers.snapshot()) {
            ItemVoucherDTO dto = new ItemVoucherDTO();
            dto.token = voucher.token().toString();
            dto.issuer = voucher.issuer().toString();
            dto.delivered = voucher.delivered();
            dto.pet = new PetDTO();
            dto.pet.id = voucher.pet().id().toString();
            dto.pet.type = voucher.pet().type().key();
            dto.pet.tier = voucher.pet().tier().key();
            dto.pet.at = voucher.pet().obtainedAt();
            out.itemVouchers.add(dto);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("pets.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                gson.toJson(out, writer);
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException failed) {
            plugin.getLogger().log(Level.WARNING, "Failed to save pets.json", failed);
            return false;
        }
    }

    public void saveAsync() {
        plugin.getSched().runAsync(plugin, this::save);
    }

    /** Plugin disable: take every pet off its owner. */
    public void shutdown() {
        for (UUID owner : new ArrayList<>(followers.keySet())) {
            try {
                stopFollowing(owner);
            } catch (Throwable ignored) {
                // shutting down
            }
        }
    }

    // ─── Helpers ───

    private void pushLeaderboards() {
        var boards = plugin.getLeaderboardManager();
        if (boards != null) {
            boards.contentChanged(); // Farm Coins just changed
        }
    }

    private static void cancel(TaskHandle handle) {
        if (handle != null) {
            try {
                handle.cancel();
            } catch (Throwable ignored) {
                // already finished
            }
        }
    }
}
