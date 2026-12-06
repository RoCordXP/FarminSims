package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.BlockKey;
import com.farmingsimulator.model.CropRarity;
import com.farmingsimulator.model.CropType;
import com.farmingsimulator.model.FarmBlockData;
import com.farmingsimulator.util.HoeBindings;
import com.farmingsimulator.util.ItemFactory;
import com.farmingsimulator.util.Materials;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The single, authoritative harvest routine.
 *
 * <p>Everything that can reap a managed crop funnels through here — the
 * {@code BlockBreakEvent} listener, and the fall-back path used when a player
 * clicks a rare mutation they are not allowed to claim. Keeping one
 * implementation guarantees a crop is <b>always</b> harvestable, no matter what
 * entity happens to be floating in front of it.</p>
 *
 * <p>Must be invoked on the region thread owning the block.</p>
 */
public class HarvestService {

    /** Outcome of a harvest attempt, so callers can react without duplicating messages. */
    public enum Result {
        SUCCESS,
        NOT_MANAGED,
        NOT_GROWN,
        NO_PERMISSION,
        WRONG_TOOL
    }

    /**
     * What {@link #give} actually did with a harvest.
     *
     * @param given how many items reached the inventory
     * @param lost  how many did not fit and were discarded (never dropped,
     *              unless {@code settings.drop-overflow} is switched on)
     */
    public record Give(int given, int lost) {
        public boolean overflowed() {
            return lost > 0;
        }
    }

    private final FarmingSimulator plugin;

    public HarvestService(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    /**
     * Harvests the managed crop sitting on {@code soil}.
     *
     * @param announce when false, success feedback is suppressed (the rare-crop
     *                 path prints its own richer message)
     */
    public Result harvest(Player player, Block soil, boolean announce) {
        BlockKey soilKey = BlockKey.of(soil);
        FarmBlockData data = plugin.getFarmManager().getBlock(soilKey).orElse(null);
        if (data == null) {
            return Result.NOT_MANAGED;
        }
        CropType crop = data.crop();
        Block cropBlock = soil.getRelative(BlockFace.UP);
        if (cropBlock.getType() != crop.blockType()) {
            return Result.NOT_MANAGED;
        }
        // Flowers carry no age — they are ripe the instant they are planted.
        Ageable age = cropBlock.getBlockData() instanceof Ageable a ? a : null;
        if (age == null && !crop.isFlower()) {
            return Result.NOT_MANAGED;
        }

        LanguageManager lang = plugin.getLanguageManager();
        String cropName = ItemFactory.displayName(plugin, crop);

        if (!player.hasPermission("farmingsimulator.harvest")) {
            lang.send(player, "messages.no-permission", Placeholder.parsed("permission", "farmingsimulator.harvest"));
            SoundUtil.play(player, plugin, lang, "error");
            return Result.NO_PERMISSION;
        }
        if (age != null && age.getAge() < age.getMaximumAge()) {
            lang.actionbar(player, "harvest.not-grown");
            SoundUtil.play(player, plugin, lang, "harvest-denied");
            return Result.NOT_GROWN;
        }

        // The hoe simply has to carry this crop's enchantment; level only scales the bonus.
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (!HoeBindings.canHarvest(plugin, tool, crop)) {
            lang.actionbar(player, "harvest.tool-denied");
            SoundUtil.play(player, plugin, lang, "harvest-denied");
            return Result.WRONG_TOOL;
        }
        int toolFortune = Math.max(0, HoeBindings.levelFor(plugin, tool, crop));

        // A mutation the player owns still pays its multiplier when broken by hand.
        CropRarity rarity = plugin.getRareCropManager().claimableAt(soilKey, player.getUniqueId())
                .map(spawn -> spawn.rarity())
                .orElse(null);
        int multiplier = rarity == null ? 1 : plugin.getRareCropManager().multiplier(rarity);

        int baseYield = plugin.getConfig().getInt("crops." + crop.key() + ".base-yield", 1);
        double skillYield = plugin.getProgression().yieldFactor(player.getUniqueId());
        int amount = computeYield(baseYield, toolFortune, multiplier, skillYield);

        Give result = give(player, crop, amount);

        if (announce) {
            if (rarity != null) {
                // A full bag overrides the rare banner on the actionbar so the
                // player always learns that produce was thrown away.
                if (result.overflowed()) {
                    announceDiscard(player, cropName, result);
                } else {
                    lang.actionbar(player, "rare.harvested",
                            Placeholder.parsed("amount", String.valueOf(amount)),
                            Placeholder.parsed("crop", cropName),
                            Placeholder.parsed("rarity", plugin.getRareCropManager().rarityName(rarity)),
                            Placeholder.parsed("multiplier", String.valueOf(multiplier)));
                }
                SoundUtil.play(player, plugin, lang, "rare-harvest");
            } else if (result.overflowed()) {
                announceDiscard(player, cropName, result);
                SoundUtil.play(player, plugin, lang, "harvest-success");
            } else {
                lang.actionbar(player, "harvest.success",
                        Placeholder.parsed("amount", String.valueOf(amount)),
                        Placeholder.parsed("crop", cropName));
                SoundUtil.play(player, plugin, lang, "harvest-success");
            }
        }

        // Instant reset: crops drop back to a seedling, flowers are cleared away
        // (including the upper half of tall ones). Either way the 2-second burst re-arms.
        if (age != null) {
            age.setAge(0);
            cropBlock.setBlockData(age, false);
        } else {
            if (crop.isTall()) {
                Block upper = cropBlock.getRelative(BlockFace.UP);
                if (upper.getType() == crop.blockType()) {
                    upper.setType(Materials.AIR, false);
                }
            }
            cropBlock.setType(Materials.AIR, false);
        }

        applyRewards(player, multiplier);
        // Farm coins, yield and XP all moved — push the tops now rather than at
        // the next periodic refresh, so "your rank" answers the harvest.
        LeaderboardManager boards = plugin.getLeaderboardManager();
        if (boards != null) {
            boards.contentChanged();
        }
        plugin.getRareCropManager().despawn(soilKey);
        plugin.getGrowthManager().attribute(soilKey, player.getUniqueId());
        plugin.getGrowthManager().replant(soilKey);
        return Result.SUCCESS;
    }

    /**
     * Rolls the final produce count.
     *
     * <p>Fortune is uncapped by design (levels in the hundreds or thousands are
     * perfectly valid), so every step runs in {@code long} arithmetic and the
     * result is clamped to {@code settings.max-yield-per-harvest}. That keeps a
     * Fortune 1000 Rainbow harvest from trying to spawn a six-figure item pile.</p>
     */
    public int computeYield(int baseYield, int fortuneLevel, int rarityMultiplier, double skillMultiplier) {
        long bonus = 0L;
        if (fortuneLevel > 0) {
            // Uniform roll in [0, fortune*2], computed as a long so huge levels never overflow.
            long span = (long) fortuneLevel * 2L + 1L;
            bonus = ThreadLocalRandom.current().nextLong(span);
        }
        long total = Math.max(1L, (long) baseYield + bonus);
        total = total * Math.max(1, rarityMultiplier);
        total = Math.round(total * Math.max(0.0D, skillMultiplier));

        long ceiling = Math.max(1L, plugin.getConfig().getLong("settings.max-yield-per-harvest", 20000L));
        return (int) Math.max(1L, Math.min(total, ceiling));
    }

    /**
     * Pushes the produce into the inventory — and ONLY as much as fits.
     *
     * <p>Whatever does not fit is discarded: it is neither added nor dropped.
     * Dropping the overflow was the lag source — a farmer holding the click on a
     * full bag spawned a pile of item entities per harvest, every harvest, until
     * the chunk choked. Now a full inventory costs one pass over 36 slots and
     * zero entities. Set {@code settings.drop-overflow: true} to restore the old
     * spill-at-your-feet behaviour.</p>
     *
     * <p>The room is measured first, so a full bag never even attempts
     * {@code addItem} (which allocates a stack and a result map per call).</p>
     */
    public Give give(Player player, CropType crop, int amount) {
        if (amount <= 0) {
            return new Give(0, 0);
        }
        int given = plugin.getInventoryPages().give(player, new ItemStack(crop.yieldType()), amount);
        return new Give(given, amount - given);
    }

    /**
     * How many items of {@code type} the storage slots (hotbar + main, not
     * armour or off-hand) can still absorb: free slots count a full stack,
     * matching stacks count their remaining headroom.
     */
    @SuppressWarnings("unused")
    private static int roomFor(PlayerInventory inventory, Material type) {
        ItemStack[] storage = inventory.getStorageContents();
        Material[] held = new Material[storage.length];
        int[] amounts = new int[storage.length];
        boolean[] plain = new boolean[storage.length];
        for (int i = 0; i < storage.length; i++) {
            ItemStack slot = storage[i];
            if (slot != null) {
                held[i] = slot.getType();
                amounts[i] = slot.getAmount();
                plain[i] = !slot.hasItemMeta();
            }
        }
        return roomFor(held, amounts, plain, type);
    }

    /**
     * Pure arithmetic over the slots, split out so it can be checked without a
     * server. A matching stack only absorbs more when it carries no item meta —
     * the same rule {@code addItem} uses to decide whether two stacks merge, and
     * the same as {@code isSimilar(new ItemStack(type))} without allocating a probe.
     *
     * @param held    material in each slot, {@code null} for an empty slot
     * @param amounts stack size in each slot
     * @param plain   whether the stack in that slot has no item meta
     */
    static int roomFor(Material[] held, int[] amounts, boolean[] plain, Material type) {
        int max = Math.max(1, type.getMaxStackSize());
        long room = 0L;
        for (int i = 0; i < held.length; i++) {
            Material in = held[i];
            // The three air constants rather than Material#isAir(): same answer, no registry lookup.
            if (in == null || in == Material.AIR || in == Material.CAVE_AIR || in == Material.VOID_AIR) {
                room += max;
            } else if (in == type && plain[i]) {
                room += Math.max(0, max - amounts[i]);
            }
        }
        return (int) Math.min(room, Integer.MAX_VALUE);
    }

    /** Actionbar for a harvest that did not (fully) fit: says what arrived and what was thrown away. */
    public void announceDiscard(Player player, String cropName, Give result) {
        if (!plugin.getConfig().getBoolean("settings.inventory-full-notify", true)) {
            return;
        }
        LanguageManager lang = plugin.getLanguageManager();
        lang.actionbar(player, result.given() > 0 ? "harvest.success-discard" : "harvest.inventory-full",
                Placeholder.parsed("given", String.valueOf(result.given())),
                Placeholder.parsed("lost", String.valueOf(result.lost())),
                Placeholder.parsed("crop", cropName));
    }

    /** XP (scaled by Eternal Bloom), exhaustion (Bountiful Harvest) and coin roll. */
    public void applyRewards(Player player, int multiplier) {
        int xp = plugin.getConfig().getInt("settings.harvest-xp", 0);
        if (xp > 0) {
            int granted = (int) Math.round(xp * multiplier
                    * plugin.getSkillManager().xpMultiplier(player.getUniqueId()));
            if (granted > 0) {
                player.giveExp(granted);
            }
        }
        float exhaustion = plugin.getSkillManager().exhaustionPerHarvest(player.getUniqueId());
        if (exhaustion > 0.0F) {
            double capPerMinute = plugin.getConfig()
                    .getDouble("settings.bountiful-exhaustion-max-per-minute", 2.0D);
            float allowed = claim(windowFor(player.getUniqueId()), exhaustion, capPerMinute,
                    System.currentTimeMillis());
            if (allowed > 0.0F) {
                player.setExhaustion(player.getExhaustion() + allowed);
            }
        }
        plugin.getProgression().awardHarvestXp(player, multiplier);
        // A smart harvest CANCELS the vanilla block break, so the mined counter (which ignores
        // cancelled breaks) never saw it — a farmer's Top Miners never moved. Count it here.
        if (plugin.getConfig().getBoolean("leaderboard.count-harvest-as-mined", true)) {
            plugin.getSkillManager().profile(player.getUniqueId()).addBlocksMined(1L);
        }
        plugin.getFarmBar().touch(player); // shows the level / multiplier bar and marks the farmer as farming
        plugin.getEconomyService().rollHarvestCoins(player, multiplier);
        LeaderboardManager boards = plugin.getLeaderboardManager();
        if (boards != null) {
            boards.contentChanged(); // throttled — mined and farm coins just moved
        }
    }

    /** Rolling per-player window of exhaustion handed out by harvesting. */
    static final class Window {
        long startMs;
        float granted;
    }

    private final Map<UUID, Window> exhaustionWindows = new ConcurrentHashMap<>();

    private Window windowFor(UUID uuid) {
        if (exhaustionWindows.size() > 512) {
            exhaustionWindows.clear(); // bounded — a stale window only grants more later
        }
        return exhaustionWindows.computeIfAbsent(uuid, key -> new Window());
    }

    /**
     * How much exhaustion may actually be handed out right now.
     *
     * <p>The per-harvest cost is charged on <b>every</b> harvest, and a large field
     * lets a player harvest several times a second — so the documented "an eighth
     * of a hunger point" became an entire bar in seconds. This caps the total the
     * plugin may cause per player per minute instead of per harvest: the penalty
     * stays noticeable, but farming alone can no longer empty the bar.</p>
     *
     * @param window       the player's rolling window (mutated in place)
     * @param wanted       what one harvest would cost without the cap
     * @param capPerMinute ceiling per 60 s window; {@code <= 0} disables the cap
     * @param now          injectable clock, so this is testable without a server
     * @return the amount to apply, never more than what is left in the window
     */
    static float claim(Window window, float wanted, double capPerMinute, long now) {
        if (capPerMinute <= 0.0D) {
            return wanted; // operator opted out of the cap
        }
        if (window.startMs == 0L || now - window.startMs >= 60_000L) {
            window.startMs = now;
            window.granted = 0.0F;
        }
        float left = (float) Math.max(0.0D, capPerMinute - window.granted);
        float take = Math.min(wanted, left);
        window.granted += take;
        return take;
    }
}
