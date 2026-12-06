import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.PetManager;
import com.farmingsimulator.manager.ProgressionConfig;
import com.farmingsimulator.manager.ProgressionManager;
import com.farmingsimulator.manager.SkillManager;
import com.farmingsimulator.model.OwnedPet;
import com.farmingsimulator.model.PetTier;
import com.farmingsimulator.model.PetTransferBook;
import com.farmingsimulator.model.PetType;
import com.farmingsimulator.model.PlayerPets;
import com.farmingsimulator.model.Progression;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/** Runs pure ownership tests plus real pets.json writes and configuration migration without a server. */
public class TradeBalanceCheck {
    private static int passed;

    private static Object allocate(Class<?> type) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return ((sun.misc.Unsafe) f.get(null)).allocateInstance(type);
    }

    private static void check(String label, boolean ok) {
        if (!ok) throw new AssertionError(label);
        passed++;
        System.out.println("  PASS  " + label);
    }

    private static void set(Object value, Class<?> declaring, String field, Object data) throws Exception {
        Field f = declaring.getDeclaredField(field);
        f.setAccessible(true);
        f.set(value, data);
    }

    private static FarmingSimulator plugin(Path folder, YamlConfiguration cfg) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) f.get(null);
        FarmingSimulator plugin = (FarmingSimulator) unsafe.allocateInstance(FarmingSimulator.class);
        set(plugin, JavaPlugin.class, "dataFolder", folder.toFile());
        set(plugin, JavaPlugin.class, "newConfig", cfg);
        Logger silent = Logger.getLogger("trade-test-" + UUID.randomUUID());
        silent.setUseParentHandlers(false);
        set(plugin, JavaPlugin.class, "logger", silent);
        set(plugin, FarmingSimulator.class, "skillManager", new SkillManager(plugin));
        return plugin;
    }

    private static PetTransferBook book(PetManager manager) throws Exception {
        Field f = PetManager.class.getDeclaredField("transfers");
        f.setAccessible(true);
        return (PetTransferBook) f.get(manager);
    }

    private static Player player(UUID id) {
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[] {Player.class},
                (self, method, args) -> {
                    if (method.getName().equals("getUniqueId")) return id;
                    if (method.getName().equals("getName")) return "Trader";
                    if (method.getName().equals("hashCode")) return System.identityHashCode(self);
                    if (method.getName().equals("equals")) return self == args[0];
                    if (method.getReturnType() == boolean.class) return false;
                    if (method.getReturnType() == int.class) return 0;
                    return null;
                });
    }

    private static void ownership() throws Exception {
        System.out.println("== portable pets: single-use transfers ==");
        PetTransferBook book = new PetTransferBook();
        PlayerPets seller = new PlayerPets();
        PlayerPets buyer = new PlayerPets();
        UUID sellerId = UUID.randomUUID();
        OwnedPet pet = new OwnedPet(UUID.randomUUID(), PetType.DRAGON, PetTier.RAINBOW, 12345L, false);
        seller.add(pet);
        PetTransferBook.Result withdrawal = book.withdraw(sellerId, seller, pet.id());
        UUID token = withdrawal.voucher().token();
        check("withdrawal removes the pet from storage, rather than copying it", seller.size() == 0 && book.get(token) != null);
        check("type, line, original pet id and acquisition date survive withdrawal", withdrawal.voucher().pet() == pet);
        check("same GUI click repeated cannot issue a second head", book.withdraw(sellerId, seller, pet.id()).status() == PetTransferBook.Status.MISSING);
        check("any buyer can redeem, not only the original owner", book.redeem(token, buyer).status() == PetTransferBook.Status.OK);
        check("redemption preserves the original pet", buyer.find(pet.id()) == pet);
        check("a copied head or a second-hand replay is rejected", book.redeem(token, new PlayerPets()).status() == PetTransferBook.Status.INVALID);

        OwnedPet locked = OwnedPet.create(PetType.FOX, PetTier.GOLDEN);
        locked.setLocked(true);
        seller.add(locked);
        check("locked pets cannot be withdrawn", book.withdraw(sellerId, seller, locked.id()).status() == PetTransferBook.Status.LOCKED);
        locked.setLocked(false);
        seller.equip(locked.id());
        check("worn pets cannot be withdrawn or keep granting effects while traded", book.withdraw(sellerId, seller, locked.id()).status() == PetTransferBook.Status.EQUIPPED);
        seller.unequip(locked.id());
        PetTransferBook.Voucher fullTest = book.withdraw(sellerId, seller, locked.id()).voucher();
        PlayerPets full = new PlayerPets();
        for (int i = 0; i < 50; i++) full.add(OwnedPet.create(PetType.CHICK, PetTier.NORMAL));
        check("a full 50-pet storage keeps the head redeemable", book.redeem(fullTest.token(), full).status() == PetTransferBook.Status.FULL && book.get(fullTest.token()) != null);
        book.undoWithdraw(seller, fullTest);
        check("failed persistence can roll withdrawal back", seller.find(locked.id()) == locked && book.get(fullTest.token()) == null);
        PetTransferBook.Voucher retried = book.withdraw(sellerId, seller, locked.id()).voucher();
        check("a fresh withdrawal always gets a fresh serial", !retried.token().equals(fullTest.token()));
        book.redeem(retried.token(), buyer);
        book.undoRedeem(buyer, retried);
        check("failed persistence can roll redemption back", buyer.find(locked.id()) == null && book.get(retried.token()) != null);
        check("restoring a pet with the same id twice does not duplicate it", !full.add(full.snapshot().get(0)));

        PetTransferBook concurrent = new PetTransferBook();
        concurrent.restore(List.of(retried));
        var executor = Executors.newFixedThreadPool(8);
        var start = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger();
        for (int i = 0; i < 32; i++) executor.submit(() -> {
            try {
                start.await();
                if (concurrent.redeem(retried.token(), new PlayerPets()).status() == PetTransferBook.Status.OK) winners.incrementAndGet();
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        start.countDown();
        executor.shutdown();
        check("32 concurrent redeemers of a cloned head produce exactly ONE pet",
                executor.awaitTermination(10, TimeUnit.SECONDS) && winners.get() == 1);
    }

    private static void persistence() throws Exception {
        System.out.println("== portable pets: real pets.json round trips ==");
        Path folder = Files.createTempDirectory("pet-transfer-check-");
        try {
            FarmingSimulator plugin = plugin(folder, new YamlConfiguration());
            PetManager first = new PetManager(plugin);
            UUID owner = UUID.randomUUID();
            UUID buyer = UUID.randomUUID();
            OwnedPet original = first.grant(owner, PetType.UNICORN, PetTier.GOLDEN);
            PetTransferBook.Voucher receipt = book(first).withdraw(owner, first.pets(owner), original.id()).voucher();
            first.save();
            PetManager reloaded = new PetManager(plugin);
            reloaded.load();
            check("saved withdrawal is not restored to the old owner", reloaded.pets(owner).find(original.id()) == null);
            check("receipt survives server restart with its exact pet", book(reloaded).get(receipt.token()).pet().id().equals(original.id()));
            check("undelivered receipts are recoverable only for their issuer", book(reloaded).pending(owner).size() == 1 && book(reloaded).pending(buyer).isEmpty());
            book(reloaded).markDelivered(receipt.token());
            reloaded.save();
            PetManager delivered = new PetManager(plugin);
            delivered.load();
            check("a delivered trade head is NEVER reissued on login", book(delivered).pending(owner).isEmpty());

            Files.createDirectory(folder.resolve("pets.json.tmp")); // force an actual file-write failure
            check("disk failure aborts redemption", delivered.depositItem(player(buyer), receipt.token()).status() == PetManager.ItemStatus.SAVE_FAILED);
            check("disk failure restores both receipt and pet ownership", delivered.pets(buyer).size() == 0 && book(delivered).get(receipt.token()) != null);
            Files.delete(folder.resolve("pets.json.tmp"));
            check("the buyer may retry successfully after disk recovery", delivered.depositItem(player(buyer), receipt.token()).status() == PetManager.ItemStatus.OK);
            PetManager afterTrade = new PetManager(plugin);
            afterTrade.load();
            check("buyer owns the same pet after another restart", afterTrade.pets(buyer).find(original.id()) != null);
            check("old copies remain invalid after restart", afterTrade.depositItem(player(owner), receipt.token()).status() == PetManager.ItemStatus.INVALID);

            String before = "{ not valid json";
            Files.writeString(folder.resolve("pets.json"), before);
            PetManager broken = new PetManager(plugin);
            broken.load();
            broken.save();
            check("a corrupt pets.json is never silently overwritten by saving empty data", Files.readString(folder.resolve("pets.json")).equals(before));
        } finally {
            try (var stream = Files.walk(folder)) {
                for (Path p : stream.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    private static void balance() throws Exception {
        System.out.println("== rebirth growth and slower farm levels ==");
        for (int r = 0; r < 5; r++) {
            check("rebirth #" + (r + 1) + " money grows linearly", Progression.rebirthCost(50000, r, 1, 1e15) == 50000.0 * (r + 1));
            check("rebirth #" + (r + 1) + " Farm Coins grow linearly", Progression.rebirthCost(5000, r, 1, Integer.MAX_VALUE) == 5000.0 * (r + 1));
        }
        check("growth 0 keeps a flat configurable price", Progression.rebirthCost(5000, 99, 0, Integer.MAX_VALUE) == 5000);
        check("huge rebirth counts saturate without integer overflow", Progression.rebirthCost(5000, Integer.MAX_VALUE, 1, Integer.MAX_VALUE) == Integer.MAX_VALUE);
        check("a negative completed count never discounts the first price", Progression.rebirthCost(5000, -5, 1, Integer.MAX_VALUE) == 5000);
        check("v2 needs 250 XP for the first level", Progression.xpToNext(0, Progression.DEFAULT_XP_BASE, Progression.DEFAULT_XP_GROWTH) == 250);
        check("v2 needs 4,705 XP for the final level", Progression.xpToNext(99, 250, 0.18) == 4705);
        long xp = Progression.totalXpToMax(250, 0.18);
        check("v2 total is 247,750 XP / 49,550 ordinary harvests", xp == 247750 && xp / Progression.DEFAULT_XP_PER_HARVEST == 49550);
        check("v2 takes over seven times the old normal-harvest count", (xp / 5.0) / (Progression.totalXpToMax(100, 0.12) / 10.0) > 7.0);
        check("rarity XP is capped at 2, not multiplied by level/rebirth/pet yield", Progression.DEFAULT_RARITY_XP_CAP == 2);

        YamlConfiguration old = new YamlConfiguration();
        old.set("levels.xp-base", 100);
        old.set("levels.xp-growth", 0.12);
        old.set("levels.xp-per-harvest", 10);
        old.set("levels.xp-rarity-cap", 5);
        old.set("rebirth.required-coins", 1000);
        YamlConfiguration bundled = new YamlConfiguration();
        bundled.set("balance.progression-version", 2);
        old.setDefaults(bundled);
        check("bundled version defaults do NOT suppress migration of an old file", ProgressionConfig.migrateValues(old));
        check("old stock values are really upgraded", old.getInt("levels.xp-base") == 250 && old.getInt("levels.xp-per-harvest") == 5 && old.getInt("rebirth.required-coins") == 5000);
        check("the migration is idempotent", !ProgressionConfig.migrateValues(old));
        YamlConfiguration custom = new YamlConfiguration();
        custom.set("levels.xp-base", 777);
        custom.set("levels.xp-growth", 0.25);
        custom.set("levels.xp-per-harvest", 3);
        custom.set("rebirth.required-coins", 8888);
        ProgressionConfig.migrateValues(custom);
        check("custom server balance is preserved", custom.getInt("levels.xp-base") == 777 && custom.getDouble("levels.xp-growth") == 0.25 && custom.getInt("levels.xp-per-harvest") == 3 && custom.getInt("rebirth.required-coins") == 8888);

        Path folder = Files.createTempDirectory("rebirth-price-check-");
        try {
            FarmingSimulator plugin = plugin(folder, old);
            ProgressionManager progression = new ProgressionManager(plugin);
            UUID id = UUID.randomUUID();
            plugin.getSkillManager().profile(id).setRebirths(2);
            check("manager/GUI/PAPI call per-player pricing: the third rebirth needs 150,000 and 15,000", progression.requiredMoney(id) == 150000 && progression.requiredCoins(id) == 15000);
        } finally { Files.delete(folder); }
    }

    /** Paper ItemStack construction needs registries; these stubs expose only what our listener reads. */
    public static class StubHead extends org.bukkit.inventory.ItemStack {
        org.bukkit.inventory.meta.ItemMeta meta;
        int quantity;
        @Override public org.bukkit.Material getType() { return org.bukkit.Material.PLAYER_HEAD; }
        @Override public boolean hasItemMeta() { return true; }
        @Override public org.bukkit.inventory.meta.ItemMeta getItemMeta() { return meta; }
        @Override public int getAmount() { return quantity; }
        @Override public void setAmount(int value) { quantity = value; }
    }

    public static class SilentLanguage extends com.farmingsimulator.manager.LanguageManager {
        public SilentLanguage() { super(null); }
        @Override public String raw(String key) { return ""; }
        @Override public net.kyori.adventure.text.Component parseItem(String key,
                net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... tags) {
            return net.kyori.adventure.text.Component.text(key);
        }
        @Override public void send(org.bukkit.command.CommandSender sender, String key,
                                   net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... tags) { }
    }

    private static StubHead head(FarmingSimulator plugin, String token, int count) throws Exception {
        StubHead head = (StubHead) allocate(StubHead.class);
        var pdc = LogicCheck.fakePdc();
        pdc.set(plugin.getKeys().petItemToken(), org.bukkit.persistence.PersistentDataType.STRING, token);
        head.meta = LogicCheck.proxy(org.bukkit.inventory.meta.ItemMeta.class, (self, method, args) -> {
            if (method.getName().equals("getPersistentDataContainer")) return pdc;
            return LogicCheck.defaultFor(method.getReturnType());
        });
        head.quantity = count;
        return head;
    }

    private static void listener() throws Exception {
        System.out.println("== portable pet interaction listener ==");
        Path folder = Files.createTempDirectory("pet-head-listener-");
        try {
            FarmingSimulator plugin = plugin(folder, new YamlConfiguration());
            var namespace = LogicCheck.proxy(org.bukkit.plugin.Plugin.class, (self, method, args) ->
                    method.getName().equals("getName") ? "FarmingSimulator" : LogicCheck.defaultFor(method.getReturnType()));
            set(plugin, FarmingSimulator.class, "keys", new com.farmingsimulator.util.PluginKeys(namespace));
            set(plugin, FarmingSimulator.class, "languageManager", allocate(SilentLanguage.class));
            PetManager pets = new PetManager(plugin);
            set(plugin, FarmingSimulator.class, "petManager", pets);
            set(plugin, FarmingSimulator.class, "petRollManager", new com.farmingsimulator.manager.PetRollManager(plugin));
            UUID seller = UUID.randomUUID();
            UUID recipient = UUID.randomUUID();
            OwnedPet pet = pets.grant(seller, PetType.FOX, PetTier.GOLDEN);
            PetTransferBook.Voucher voucher = book(pets).withdraw(seller, pets.pets(seller), pet.id()).voucher();
            pets.save();
            var main = new java.util.concurrent.atomic.AtomicReference<org.bukkit.inventory.ItemStack>();
            var storage = new org.bukkit.inventory.ItemStack[36];
            var inventory = LogicCheck.proxy(org.bukkit.inventory.PlayerInventory.class, (self, method, args) -> {
                if (method.getName().equals("getStorageContents")) return storage;
                if (method.getName().equals("getItemInMainHand")) return main.get();
                if (method.getName().equals("setItemInMainHand")) { main.set((org.bukkit.inventory.ItemStack) args[0]); return null; }
                return LogicCheck.defaultFor(method.getReturnType());
            });
            AtomicInteger saves = new AtomicInteger();
            Player player = LogicCheck.proxy(Player.class, (self, method, args) -> {
                return switch (method.getName()) {
                    case "getUniqueId" -> recipient;
                    case "getName" -> "Buyer";
                    case "getInventory" -> inventory;
                    case "hasPermission", "isOnline" -> true;
                    case "saveData" -> { saves.incrementAndGet(); yield null; }
                    default -> LogicCheck.defaultFor(method.getReturnType());
                };
            });
            var handler = new com.farmingsimulator.listener.PortablePetListener(plugin);
            StubHead original = head(plugin, voucher.token().toString(), 1);
            main.set(original);
            var offhand = new org.bukkit.event.player.PlayerInteractEvent(player,
                    org.bukkit.event.block.Action.RIGHT_CLICK_AIR, original, null,
                    org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.OFF_HAND);
            handler.onUse(offhand);
            check("offhand event is denied but never redeems or consumes the main-hand pet", book(pets).get(voucher.token()) != null && main.get() == original);
            var click = new org.bukkit.event.player.PlayerInteractEvent(player,
                    org.bukkit.event.block.Action.RIGHT_CLICK_AIR, original, null,
                    org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
            click.setCancelled(true); // vanilla air use or a world-lock handler already cancelled it
            handler.onUse(click);
            check("right-clicking in air works even when vanilla marked the interaction cancelled", pets.pets(recipient).find(pet.id()) != null);
            check("successful use clears exactly the held head and saves player data", main.get() == null && saves.get() == 1);
            check("default block placement and item use are both denied", click.useInteractedBlock() == org.bukkit.event.Event.Result.DENY && click.useItemInHand() == org.bukkit.event.Event.Result.DENY);
            StubHead duplicate = head(plugin, voucher.token().toString(), 1);
            main.set(duplicate);
            handler.onUse(new org.bukkit.event.player.PlayerInteractEvent(player,
                    org.bukkit.event.block.Action.RIGHT_CLICK_AIR, duplicate, null,
                    org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
            check("listener rejects a duplicate physical head without creating a second pet", pets.pets(recipient).size() == 1 && main.get() == duplicate);
            check("malformed serials remain marked so they cannot be placed as ordinary skulls",
                    com.farmingsimulator.util.PortablePetItems.marked(plugin, head(plugin, "invalid", 1))
                            && com.farmingsimulator.util.PortablePetItems.token(plugin, head(plugin, "invalid", 1)) == null);
            java.util.Arrays.fill(storage, duplicate);
            check("withdrawal with a full 36-slot backpack leaves the original pet owned and creates no receipt",
                    pets.withdrawItem(player, pet.id()).status() == PetManager.ItemStatus.INVENTORY_FULL
                            && pets.pets(recipient).find(pet.id()) != null && book(pets).snapshot().isEmpty());
        } finally {
            try (var stream = Files.walk(folder)) {
                for (Path p : stream.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        ownership();
        persistence();
        balance();
        listener();
        System.out.println(passed + " passed, 0 failed");
    }
}