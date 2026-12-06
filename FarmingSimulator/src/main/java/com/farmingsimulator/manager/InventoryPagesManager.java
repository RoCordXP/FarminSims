package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * Main-inventory pages: 25 item slots per page, Previous/Next buttons at main-bag
 * positions 19 and 27 (Bukkit slots 27/35). Hotbar, armour and offhand are shared.
 * Farming and pickups fill the next OWNED page; /sellall reads every owned page.
 */
public final class InventoryPagesManager {
    public static final int MAX_PAGES = 10;
    public static final int PREVIOUS = 27;
    public static final int NEXT = 35;
    private static final int FIRST = 9;
    private static final int WIDTH = 27;

    public enum Upgrade { OK, MAXED, COINS, MONEY, NO_ECONOMY, SAVE_FAILED }
    public record Removed(int amount, long value) { }

    private static final class Account {
        int unlocked = 1;
        int active;
        boolean attached;
        int layout = -1;
        final List<ItemStack[]> pages = new ArrayList<>();
        final List<ItemStack> overflow = new ArrayList<>();
        Account() { pages.add(null); }
    }

    private final FarmingSimulator plugin;
    private final Path file;
    private final Gson gson = new GsonBuilder().create();
    private final Map<UUID, Account> accounts = new HashMap<>();
    private final NamespacedKey navKey;
    private final NamespacedKey activeKey;
    private boolean healthy = true;
    private boolean queued;

    public InventoryPagesManager(FarmingSimulator plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("inventory-pages.json");
        this.navKey = new NamespacedKey(plugin, "inventory_page_button");
        this.activeKey = new NamespacedKey(plugin, "inventory_active_page");
    }

    private Account account(UUID id) { return accounts.computeIfAbsent(id, key -> new Account()); }
    public synchronized int unlocked(UUID id) { return account(id).unlocked; }
    public synchronized int active(UUID id) { return account(id).active; }
    public synchronized boolean available() { return healthy; }
    private int maxPages() { return Math.max(1, Math.min(MAX_PAGES, plugin.getConfig().getInt("inventory-pages.max-pages", MAX_PAGES))); }
    public long coinPrice(UUID id) {
        long base = Math.max(0L, plugin.getConfig().getLong("inventory-pages.base-coins", 2000L));
        return Math.min(Integer.MAX_VALUE, base * unlocked(id));
    }
    public double moneyPrice(UUID id) {
        double base = Math.max(0, plugin.getConfig().getDouble("inventory-pages.base-money", 10000));
        return Math.min(1e15, base * unlocked(id));
    }

    public boolean isButton(ItemStack item) {
        return !empty(item) && item.getType() == Material.BARRIER && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(navKey, PersistentDataType.STRING);
    }

    private ItemStack button(boolean next, Account a) {
        ItemStack item = new ItemStack(Material.BARRIER);
        var meta = item.getItemMeta();
        meta.displayName(Component.text((next ? "Next >" : "< Previous") + "  [" + (a.active + 1) + "/" + a.unlocked + "]",
                net.kyori.adventure.text.format.NamedTextColor.GREEN));
        meta.lore(List.of(Component.text(next && a.active + 1 >= a.unlocked && a.unlocked < maxPages()
                ? "Click to unlock another page with /pageupgrade" : "Click to change inventory page")));
        meta.getPersistentDataContainer().set(navKey, PersistentDataType.STRING, next ? "next" : "previous");
        item.setItemMeta(meta);
        return item;
    }

    /** Installs the two buttons; reports whether a displaced item had to be buffered. */
    private boolean installButtons(Player player, Account a) {
        boolean moved = false;
        int layout = a.active * 100 + a.unlocked;
        for (int slot : new int[] {PREVIOUS, NEXT}) {
            ItemStack displaced = player.getInventory().getItem(slot);
            if (!empty(displaced) && !isButton(displaced)) { a.overflow.add(displaced.clone()); moved = true; }
            player.getInventory().setItem(slot, button(slot == NEXT, a));
        }
        a.layout = layout;
        return moved;
    }

    public synchronized void attach(Player player) {
        if (!healthy) return;
        Account a = account(player.getUniqueId());
        if (!a.attached) {
            Integer marker = player.getPersistentDataContainer().get(activeKey, PersistentDataType.INTEGER);
            a.active = Math.max(0, Math.min(a.unlocked - 1, marker == null ? 0 : marker));
            a.pages.set(a.active, null); // player.dat holds the live page
            a.attached = true;
            player.getPersistentDataContainer().set(activeKey, PersistentDataType.INTEGER, a.active);
        }
        boolean displaced = installButtons(player, a);
        boolean buffered = !a.overflow.isEmpty();
        flushOverflow(player, a);
        if (displaced || buffered) queueSave();
    }

    /** Saves both pages, swaps the live page, then retires its copy from the page file. */
    public synchronized boolean switchPage(Player player, int target) {
        attach(player);
        Account a = account(player.getUniqueId());
        if (!healthy || target < 0 || target >= a.unlocked || target == a.active) return false;
        int old = a.active;
        ItemStack[] source = livePage(player);
        ItemStack[] destination = clonePage(a.pages.get(target));
        a.pages.set(old, source);
        a.pages.set(target, destination);
        if (!writeState()) { a.pages.set(old, null); return false; }
        try {
            applyPage(player, destination);
            a.active = target;
            player.getPersistentDataContainer().set(activeKey, PersistentDataType.INTEGER, target);
            installButtons(player, a);
            player.saveData();
            a.pages.set(target, null);
            flushOverflow(player, a);
            writeState();
            return true;
        } catch (RuntimeException failed) {
            applyPage(player, source);
            a.active = old;
            a.pages.set(old, null);
            player.getPersistentDataContainer().set(activeKey, PersistentDataType.INTEGER, old);
            installButtons(player, a);
            writeState();
            plugin.getLogger().warning("Could not switch inventory page: " + failed.getMessage());
            return false;
        }
    }

    private ItemStack[] livePage(Player p) {
        ItemStack[] out = new ItemStack[WIDTH];
        for (int i = 0; i < WIDTH; i++) {
            ItemStack item = p.getInventory().getItem(FIRST + i);
            if (!empty(item) && !isButton(item)) out[i] = item.clone();
        }
        return out;
    }
    private void applyPage(Player p, ItemStack[] page) {
        for (int i = 0; i < WIDTH; i++) p.getInventory().setItem(FIRST + i, page[i] == null ? null : page[i].clone());
    }

    /** Fills the visible page, then every other OWNED page. Returns how many were placed. */
    public synchronized int give(Player player, ItemStack item, int amount) {
        if (amount <= 0 || isButton(item) || !healthy) return 0;
        attach(player);
        Account a = account(player.getUniqueId());
        ItemStack[] live = player.getInventory().getStorageContents();
        int left = insert(live, item, amount, true);
        player.getInventory().setStorageContents(live);
        boolean hiddenChanged = false;
        for (int page = 0; page < a.unlocked && left > 0; page++) {
            if (page == a.active) continue;
            ItemStack[] contents = a.pages.get(page);
            if (contents == null) { contents = new ItemStack[WIDTH]; a.pages.set(page, contents); }
            int before = left;
            left = insert(contents, item, left, false);
            hiddenChanged |= before != left;
        }
        if (hiddenChanged) queueSave();
        return amount - left;
    }

    private int insert(ItemStack[] slots, ItemStack item, int amount, boolean live) {
        int left = amount;
        int max = Math.max(1, item.getMaxStackSize());
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < slots.length && left > 0; i++) {
                if (live ? (i == PREVIOUS || i == NEXT) : (i == PREVIOUS - FIRST || i == NEXT - FIRST)) continue;
                ItemStack stack = slots[i];
                if (pass == 0 && !empty(stack) && !isButton(stack) && stack.isSimilar(item)) {
                    int add = Math.min(left, Math.max(0, max - stack.getAmount()));
                    ItemStack copy = stack.clone(); copy.setAmount(stack.getAmount() + add); slots[i] = copy; left -= add;
                } else if (pass == 1 && empty(stack)) {
                    int add = Math.min(left, max);
                    ItemStack copy = item.clone(); copy.setAmount(add); slots[i] = copy; left -= add;
                }
            }
        }
        return left;
    }

    /** Items displaced by the two reserved buttons are buffered and returned when space exists. */
    private void flushOverflow(Player player, Account a) {
        if (a.overflow.isEmpty()) return;
        List<ItemStack> pending = new ArrayList<>(a.overflow);
        a.overflow.clear();
        for (ItemStack stack : pending) {
            ItemStack[] live = player.getInventory().getStorageContents();
            int left = insert(live, stack, stack.getAmount(), true);
            player.getInventory().setStorageContents(live);
            for (int page = 0; page < a.unlocked && left > 0; page++) {
                if (page == a.active) continue;
                ItemStack[] slots = a.pages.get(page);
                if (slots == null) { slots = new ItemStack[WIDTH]; a.pages.set(page, slots); }
                left = insert(slots, stack, left, false);
            }
            if (left > 0) { ItemStack rest = stack.clone(); rest.setAmount(left); a.overflow.add(rest); }
        }
    }

    public synchronized long count(Player player, Predicate<ItemStack> matches) {
        Account a = account(player.getUniqueId());
        long n = 0;
        for (ItemStack item : player.getInventory().getStorageContents())
            if (!empty(item) && !isButton(item) && matches.test(item)) n += item.getAmount();
        for (int page = 0; page < a.unlocked; page++) {
            if (page == a.active || a.pages.get(page) == null) continue;
            for (ItemStack item : a.pages.get(page)) if (!empty(item) && matches.test(item)) n += item.getAmount();
        }
        for (ItemStack item : a.overflow) if (!empty(item) && matches.test(item)) n += item.getAmount();
        return n;
    }

    /** One traversal across the live page, hidden pages and overflow; nothing is dropped. */
    public synchronized Removed remove(Player player, Predicate<ItemStack> matches, int requested, ToLongFunction<ItemStack> value) {
        if (!healthy || requested <= 0) return new Removed(0, 0);
        attach(player);
        Account a = account(player.getUniqueId());
        long[] result = {0, 0};
        ItemStack[] live = player.getInventory().getStorageContents();
        ItemStack[] original = Arrays.stream(live).map(s -> s == null ? null : s.clone()).toArray(ItemStack[]::new);
        List<ItemStack[]> backup = a.pages.stream().map(p -> p == null ? null : clonePage(p)).toList();
        List<ItemStack> backupExtra = a.overflow.stream().map(ItemStack::clone).toList();
        consume(live, matches, requested, value, result);
        player.getInventory().setStorageContents(live);
        for (int page = 0; page < a.unlocked; page++) {
            if (page != a.active && a.pages.get(page) != null) consume(a.pages.get(page), matches, requested, value, result);
        }
        ItemStack[] extra = a.overflow.toArray(ItemStack[]::new);
        consume(extra, matches, requested, value, result);
        a.overflow.clear();
        for (ItemStack stack : extra) if (!empty(stack)) a.overflow.add(stack);
        if (result[0] > 0) {
            try {
                player.saveData();
                if (!writeState()) throw new IllegalStateException("Page file was not saved");
            } catch (RuntimeException failed) { // restore bag, hidden pages and overflow
                player.getInventory().setStorageContents(original);
                a.pages.clear(); a.pages.addAll(backup);
                a.overflow.clear(); a.overflow.addAll(backupExtra);
                player.saveData();
                return new Removed(0, 0);
            }
        }
        return new Removed((int) result[0], result[1]);
    }

    private void consume(ItemStack[] slots, Predicate<ItemStack> matches, int requested, ToLongFunction<ItemStack> value, long[] result) {
        for (int i = 0; i < slots.length && result[0] < requested; i++) {
            ItemStack stack = slots[i];
            if (empty(stack) || isButton(stack) || !matches.test(stack)) continue;
            int take = (int) Math.min(stack.getAmount(), requested - result[0]);
            result[0] += take;
            result[1] += Math.max(0, value.applyAsLong(stack)) * take;
            if (take == stack.getAmount()) slots[i] = null;
            else { ItemStack rest = stack.clone(); rest.setAmount(stack.getAmount() - take); slots[i] = rest; }
        }
    }

    public synchronized Upgrade upgrade(Player player) {
        if (!healthy) return Upgrade.SAVE_FAILED;
        Account a = account(player.getUniqueId());
        if (a.unlocked >= maxPages()) return Upgrade.MAXED;
        int coins = (int) coinPrice(player.getUniqueId());
        double money = moneyPrice(player.getUniqueId());
        var profile = plugin.getSkillManager().profile(player.getUniqueId());
        if (profile.coins() < coins) return Upgrade.COINS;
        if (money > 0 && !plugin.getVaultHook().isActive()) return Upgrade.NO_ECONOMY;
        if (plugin.getVaultHook().balance(player) < money) return Upgrade.MONEY;
        if (!profile.trySpend(coins)) return Upgrade.COINS;
        if (money > 0 && !plugin.getVaultHook().withdraw(player, money)) { profile.refundCoins(coins); return Upgrade.MONEY; }
        a.unlocked++;
        a.pages.add(new ItemStack[WIDTH]);
        if (!writeState()) {
            a.unlocked--; a.pages.remove(a.pages.size() - 1);
            profile.refundCoins(coins);
            if (money > 0) plugin.getVaultHook().deposit(player, money);
            return Upgrade.SAVE_FAILED;
        }
        attach(player);
        plugin.getSched().runAsync(plugin, () -> plugin.getSkillManager().save());
        return Upgrade.OK;
    }

    public synchronized void detach(Player player) {
        Account a = accounts.get(player.getUniqueId());
        if (a == null) return;
        for (int slot : new int[] {PREVIOUS, NEXT}) if (isButton(player.getInventory().getItem(slot))) player.getInventory().setItem(slot, null);
        a.attached = false;
        player.getPersistentDataContainer().set(activeKey, PersistentDataType.INTEGER, a.active);
        writeState();
    }

    public void shutdown() { for (Player player : Bukkit.getOnlinePlayers()) detach(player); save(); }
    public synchronized void save() { writeState(); }
    private void queueSave() {
        if (queued) return;
        queued = true;
        long delay = Math.max(1000L, plugin.getConfig().getLong("inventory-pages.autosave-delay-ms", 5000L));
        plugin.getSched().runAsyncLater(plugin, () -> { synchronized (this) { queued = false; writeState(); } }, delay);
    }

    private static boolean empty(ItemStack item) { return item == null || item.getType() == Material.AIR || item.getAmount() <= 0; }
    private static ItemStack[] clonePage(ItemStack[] page) {
        ItemStack[] out = new ItemStack[WIDTH];
        if (page != null) for (int i = 0; i < Math.min(WIDTH, page.length); i++) out[i] = page[i] == null ? null : page[i].clone();
        return out;
    }
    private static List<String> encode(ItemStack[] page) {
        List<String> out = new ArrayList<>();
        if (page != null) for (ItemStack item : page) out.add(empty(item) ? null : Base64.getEncoder().encodeToString(item.serializeAsBytes()));
        return out;
    }
    private static ItemStack[] decode(List<String> page) {
        ItemStack[] out = new ItemStack[WIDTH];
        if (page != null) for (int i = 0; i < Math.min(WIDTH, page.size()); i++) if (page.get(i) != null) out[i] = ItemStack.deserializeBytes(Base64.getDecoder().decode(page.get(i)));
        return out;
    }

    private static class Saved { String uuid; int unlocked = 1; int active; List<List<String>> pages = new ArrayList<>(); List<String> overflow = new ArrayList<>(); }
    private static class PageFile { int version = 1; List<Saved> players = new ArrayList<>(); }

    public synchronized void load() {
        if (!Files.exists(file)) return;
        try (var reader = Files.newBufferedReader(file)) {
            PageFile in = gson.fromJson(reader, PageFile.class);
            if (in == null || in.players == null) throw new IllegalArgumentException("Empty page file");
            for (Saved s : in.players) {
                Account a = new Account();
                a.unlocked = Math.max(1, Math.min(MAX_PAGES, s.unlocked));
                a.active = Math.max(0, Math.min(a.unlocked - 1, s.active));
                a.pages.clear();
                for (int i = 0; i < a.unlocked; i++) a.pages.add(i < s.pages.size() ? decode(s.pages.get(i)) : new ItemStack[WIDTH]);
                for (String text : s.overflow) if (text != null) a.overflow.add(ItemStack.deserializeBytes(Base64.getDecoder().decode(text)));
                accounts.put(UUID.fromString(s.uuid), a);
            }
        } catch (Exception failed) {
            healthy = false;
            plugin.getLogger().severe("Cannot load inventory-pages.json; page operations disabled, original file kept: " + failed);
        }
    }

    private boolean writeState() {
        if (!healthy) return false;
        try {
            PageFile out = new PageFile();
            for (var entry : accounts.entrySet()) {
                Account a = entry.getValue();
                Saved s = new Saved();
                s.uuid = entry.getKey().toString(); s.unlocked = a.unlocked; s.active = a.active;
                for (ItemStack[] page : a.pages) s.pages.add(encode(page));
                for (ItemStack item : a.overflow) s.overflow.add(Base64.getEncoder().encodeToString(item.serializeAsBytes()));
                out.players.add(s);
            }
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("inventory-pages.json.tmp");
            try (var writer = Files.newBufferedWriter(tmp)) { gson.toJson(out, writer); }
            try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException unavailable) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
            return true;
        } catch (Exception failed) { plugin.getLogger().warning("Cannot save inventory pages: " + failed); return false; }
    }
}
