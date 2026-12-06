package com.farmingsimulator;

import com.farmingsimulator.command.DailyCommand;
import com.farmingsimulator.command.UnbreakCommand;
import com.farmingsimulator.command.WeaponSkillCommand;
import com.farmingsimulator.command.CooldownCommand;
import com.farmingsimulator.command.GemCommands;
import com.farmingsimulator.command.EventCommands;
import com.farmingsimulator.command.CombatCommands;
import com.farmingsimulator.command.LeaderboardCommand;
import com.farmingsimulator.command.PapiInfoCommand;
import com.farmingsimulator.command.GuardianCommands;
import com.farmingsimulator.command.SellCommand;
import com.farmingsimulator.command.FarmBlockCommand;
import com.farmingsimulator.command.FarmCoinCommand;
import com.farmingsimulator.command.FarmCommand;
import com.farmingsimulator.command.FarmTuneCommand;
import com.farmingsimulator.command.FarmWandCommand;
import com.farmingsimulator.command.SkillsCommand;
import com.farmingsimulator.listener.BlockPlaceListener;
import com.farmingsimulator.listener.HarvestListener;
import com.farmingsimulator.listener.ProtectionListener;
import com.farmingsimulator.listener.DailyGuiListener;
import com.farmingsimulator.listener.GuardianListener;
import com.farmingsimulator.listener.GemListener;
import com.farmingsimulator.listener.WorldProtectionListener;
import com.farmingsimulator.listener.WeaponSkillListener;
import com.farmingsimulator.listener.WeaponStatListener;
import com.farmingsimulator.listener.ChestDropListener;
import com.farmingsimulator.listener.LeaderboardEntityListener;
import com.farmingsimulator.listener.LeaderboardListener;
import com.farmingsimulator.listener.PlayerStatsListener;
import com.farmingsimulator.listener.SellGuiListener;
import com.farmingsimulator.listener.RareCropListener;
import com.farmingsimulator.listener.SkillGuiListener;
import com.farmingsimulator.listener.WandListener;
import com.farmingsimulator.manager.DailyRewardManager;
import com.farmingsimulator.manager.GuardianManager;
import com.farmingsimulator.manager.ShopManager;
import com.farmingsimulator.manager.VaultHook;
import com.farmingsimulator.manager.ZoneService;
import com.farmingsimulator.manager.WeatherManager;
import com.farmingsimulator.manager.ChestDropManager;
import com.farmingsimulator.manager.CombatJailManager;
import com.farmingsimulator.manager.LeaderboardManager;
import com.farmingsimulator.manager.PlayerStatsManager;
import com.farmingsimulator.hook.WorldGuardHook;
import com.farmingsimulator.weapon.WeaponSkill;
import com.farmingsimulator.weapon.WeaponSkillManager;
import com.farmingsimulator.weapon.SkillConfig;
import com.farmingsimulator.manager.EconomyService;
import com.farmingsimulator.manager.FarmManager;
import com.farmingsimulator.manager.GrowthManager;
import com.farmingsimulator.manager.HarvestService;
import com.farmingsimulator.manager.LanguageManager;
import com.farmingsimulator.manager.RareCropManager;
import com.farmingsimulator.manager.SelectionManager;
import com.farmingsimulator.manager.SkillManager;
import com.farmingsimulator.manager.StorageManager;
import com.farmingsimulator.util.Compat;
import com.farmingsimulator.util.PluginKeys;
import com.farminglib.core.SchedulerAdapter;
import com.farminglib.core.Schedulers;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Objects;

/**
 * FarmingSimulator — perpetual smart farmland with crop-bound fortune hoes.
 *
 * <p>Folia-ready: every world mutation is pinned to the owning region thread
 * through {@link SchedulerAdapter}; data lives in thread-safe concurrent
 * registries backed by {@code data.json}.</p>
 */
public final class FarmingSimulator extends JavaPlugin {

    private SchedulerAdapter sched;
    private PluginKeys keys;
    private LanguageManager languageManager;
    private FarmManager farmManager;
    private GrowthManager growthManager;
    private RareCropManager rareCropManager;
    private SelectionManager selectionManager;
    private StorageManager storageManager;
    private SkillManager skillManager;
    private com.farmingsimulator.manager.ProgressionManager progressionManager;
    private com.farmingsimulator.manager.PetManager petManager;
    private com.farmingsimulator.manager.PetRollManager petRollManager;
    private com.farmingsimulator.manager.PetCrateVisuals petCrates;
    private com.farmingsimulator.manager.FarmBarManager farmBar;
    private com.farmingsimulator.manager.InventoryPagesManager inventoryPages;
    private EconomyService economyService;
    private HarvestService harvestService;
    private DailyRewardManager dailyRewardManager;
    private ShopManager shopManager;
    private GuardianManager guardianManager;
    private VaultHook vaultHook;
    private ZoneService zoneService;
    private WorldGuardHook worldGuardHook;
    private WeaponSkillManager weaponSkillManager;
    private SkillConfig skillConfig;
    private WeatherManager weatherManager;
    private ChestDropManager chestDropManager;
    private PlayerStatsManager playerStatsManager;
    private LeaderboardManager leaderboardManager;
    private CombatJailManager combatJailManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        com.farmingsimulator.manager.ProgressionConfig.migrate(this);
        Compat.report(this); // supported matrix: Minecraft 1.21.x through 26.3.x

        // The scheduler lives in FarmingLib (enabled first via depend[]).
        try {
            this.sched = com.farminglib.FarmingLib.scheduler();
        } catch (Throwable libUnavailable) {
            this.sched = Schedulers.create();
            getLogger().warning("FarmingLib scheduler unavailable (" + libUnavailable.getMessage()
                    + ") — falling back to a local instance.");
        }
        this.keys = new PluginKeys(this);
        this.languageManager = new LanguageManager(this);
        this.farmManager = new FarmManager();
        this.selectionManager = new SelectionManager();
        this.storageManager = new StorageManager(this);
        this.storageManager.load(farmManager);
        this.skillManager = new SkillManager(this);
        this.skillManager.load();
        this.progressionManager = new com.farmingsimulator.manager.ProgressionManager(this);
        this.petManager = new com.farmingsimulator.manager.PetManager(this);
        this.petManager.load();
        this.petRollManager = new com.farmingsimulator.manager.PetRollManager(this);
        this.petCrates = new com.farmingsimulator.manager.PetCrateVisuals(this);
        this.farmBar = new com.farmingsimulator.manager.FarmBarManager(this);
        this.playerStatsManager = new PlayerStatsManager(this);
        this.economyService = new EconomyService(this);
        this.rareCropManager = new RareCropManager(this);
        this.growthManager = new GrowthManager(this);
        this.harvestService = new HarvestService(this);
        this.dailyRewardManager = new DailyRewardManager(this);
        this.vaultHook = new VaultHook(this);
        this.vaultHook.setup(); // /sell pays real currency when Vault is present
        this.inventoryPages = new com.farmingsimulator.manager.InventoryPagesManager(this);
        this.inventoryPages.load();
        this.inventoryPages = new com.farmingsimulator.manager.InventoryPagesManager(this);
        this.inventoryPages.load();
        this.shopManager = new ShopManager(this);
        this.worldGuardHook = new WorldGuardHook(this);
        this.worldGuardHook.setup(); // WG regions outrank our own locks
        this.zoneService = new ZoneService(this);
        this.zoneService.load();
        this.weatherManager = new WeatherManager(this);
        this.chestDropManager = new ChestDropManager(this);
        this.chestDropManager.load();
        this.skillConfig = new SkillConfig(this);
        this.weaponSkillManager = new WeaponSkillManager(this);
        this.guardianManager = new GuardianManager(this);
        this.guardianManager.load();
        this.leaderboardManager = new LeaderboardManager(this);
        this.leaderboardManager.load();
        this.combatJailManager = new CombatJailManager(this);
        this.combatJailManager.load();

        registerCommands();
        registerListeners();
        // Cover online players when the plugin is hot-reloaded.
        getServer().getOnlinePlayers().forEach(p -> {
            playerStatsManager.joined(p);
            combatJailManager.handleJoin(p);
            inventoryPages.attach(p);
            petManager.startFollowing(p); // a /reload must not strand the pets
            petManager.recoverPetItems(p);
        });
        this.combatJailManager.start();

        // Periodic atomic persistence — survives restarts without a hitch.
        long autosaveMinutes = Math.max(1L, getConfig().getLong("settings.autosave-minutes", 5L));
        long intervalMillis = autosaveMinutes * 60_000L;
        sched.runAsyncRepeating(this, () -> {
            playerStatsManager.checkpointAll();
            storageManager.save(farmManager);
            skillManager.save();
            combatJailManager.save();
            petManager.save();
            inventoryPages.save();
        }, intervalMillis, intervalMillis);

        // Re-arm in-flight growth pipelines a few seconds after boot.
        sched.runAsyncLater(this, growthManager::resumeAll, 5_000L);
        // Attribution grows one entry per plot and is never cleaned by region
        // deletion on its own — prune ghosts every minute (concurrent maps only).
        sched.runAsyncRepeating(this, growthManager::pruneAttribution, 60_000L, 60_000L);
        // Guardian posts start watching once the worlds have settled.
        sched.runAsyncLater(this, guardianManager::startAllWatchers, 6_000L);
        // Clears any nameplate left stranded by a crash, chunk reload or /kill.
        sched.runAsyncLater(this, guardianManager::startOrphanSweeper, 8_000L);
        // A restart must never leave yesterday's mutations floating in a field:
        // purge any stranded entities, then keep a slow expiry sweeper running.
        sched.runAsyncLater(this, () -> {
            // Loaded-chunk snapshots belong on the global thread; each chunk's
            // entity scan is then dispatched to that chunk's RegionScheduler.
            sched.runGlobal(this, () -> {
                rareCropManager.purgeWorldMutations();
                chestDropManager.purgeWorldChests();
            });
            rareCropManager.startExpirySweeper();
        }, 4_000L);
        // Live events come online once the worlds are settled.
        sched.runAsyncLater(this, () -> sched.runGlobal(this, () -> {
            weatherManager.startCycle();
            chestDropManager.startClock();
            leaderboardManager.start();
            petCrates.start(); // crate blocks get their glow and hologram once the worlds are up
        }), 7_000L);

        registerPlaceholders();

        getLogger().info("FarmingSimulator v" + getDescription().getVersion() + " enabled — scheduler: "
                + (sched.isFolia() ? "Folia RegionScheduler (regionized multithreading)" : "legacy BukkitScheduler fallback"));
    }

    @Override
    public void onDisable() {
        if (inventoryPages != null) inventoryPages.shutdown();
        if (petRollManager != null) {
            petRollManager.shutdown(); // nobody may stay in spectator mode
        }
        if (petCrates != null) {
            petCrates.shutdown();
        }
        if (farmBar != null) {
            farmBar.shutdown();
        }
        if (petManager != null) {
            petManager.shutdown();
            petManager.save();
        }
        if (combatJailManager != null) {
            combatJailManager.shutdown();
        }
        if (rareCropManager != null) {
            rareCropManager.shutdown(); // mutations are non-persistent — clear them cleanly
        }
        if (guardianManager != null) {
            guardianManager.shutdown();
            guardianManager.save();
        }
        if (weatherManager != null) {
            weatherManager.shutdown();
        }
        if (chestDropManager != null) {
            chestDropManager.shutdown();
        }
        if (storageManager != null && farmManager != null) {
            storageManager.save(farmManager);
        }
        if (skillManager != null) {
            skillManager.save();
        }
        if (zoneService != null) {
            zoneService.save();
        }
        if (sched != null) {
            sched.shutdown(this);
        }
    }

    public void reloadAll() {
        reloadConfig();
        com.farmingsimulator.manager.ProgressionConfig.migrate(this);
        languageManager.reload();
        skillConfig.reload();
        growthManager.cacheConfig();
        if (leaderboardManager != null) {
            leaderboardManager.reload();
        }
    }

    private void registerCommands() {
        bind("farm", new FarmCommand(this));
        bind("farmwand", new FarmWandCommand(this));
        bind("farmblock", new FarmBlockCommand(this));
        bind("farmblocksafe", new FarmBlockCommand(this, true));
        bind("farmtune", new FarmTuneCommand(this));
        bind("skills", new SkillsCommand(this));
        bind("petinv", new com.farmingsimulator.command.PetCommands(this,
                com.farmingsimulator.command.PetCommands.Mode.INVENTORY));
        bind("petmachine", new com.farmingsimulator.command.PetCommands(this,
                com.farmingsimulator.command.PetCommands.Mode.MACHINE));
        bind("petblock", new com.farmingsimulator.command.PetCommands(this,
                com.farmingsimulator.command.PetCommands.Mode.BLOCK));
        bind("petgive", new com.farmingsimulator.command.PetCommands(this,
                com.farmingsimulator.command.PetCommands.Mode.GIVE));
        bind("machineblock", new com.farmingsimulator.command.MachineBlockCommand(this));
        bind("rebirth", new com.farmingsimulator.command.RebirthCommand(this));
        bind("setrebirth", new com.farmingsimulator.command.ProgressionCommands(this,
                com.farmingsimulator.command.ProgressionCommands.Mode.SET_REBIRTH));
        bind("multiplier", new com.farmingsimulator.command.ProgressionCommands(this,
                com.farmingsimulator.command.ProgressionCommands.Mode.MULTIPLIER));
        bind("multiplierunlimit", new com.farmingsimulator.command.ProgressionCommands(this,
                com.farmingsimulator.command.ProgressionCommands.Mode.MULTIPLIER_UNLIMIT));
        bind("multicard", new com.farmingsimulator.command.ProgressionCommands(this,
                com.farmingsimulator.command.ProgressionCommands.Mode.MULTI_CARD));
        bind("multiunlimitcard", new com.farmingsimulator.command.ProgressionCommands(this,
                com.farmingsimulator.command.ProgressionCommands.Mode.MULTI_UNLIMIT_CARD));
        bind("farmcoin", new FarmCoinCommand(this));
        bind("daily", new DailyCommand(this));
        bind("unbreak", new UnbreakCommand(this));
        bind("weaponskill", new WeaponSkillCommand(this));
        bind("cooldown", new CooldownCommand(this));
        bind("farmmem", new com.farmingsimulator.command.MemCommand(this));
        bind("farmgemutil", new GemCommands(this, GemCommands.Mode.SINGLE));
        bind("farmallgemutil", new GemCommands(this, GemCommands.Mode.COMBINED));
        bind("farmweather", new EventCommands(this, EventCommands.Mode.WEATHER));
        bind("chestwand", new EventCommands(this, EventCommands.Mode.CHEST_WAND));
        bind("chestspawntime", new EventCommands(this, EventCommands.Mode.CHEST_TIME));
        bind("chestdropstart", new EventCommands(this, EventCommands.Mode.CHEST_START));
        bind("chestdropend", new EventCommands(this, EventCommands.Mode.CHEST_END));
        bind("chestdrop", new EventCommands(this, EventCommands.Mode.CHEST_MANAGE));
        bind("farmlb", new LeaderboardCommand(this));
        bind("farmpapi", new PapiInfoCommand(this));
        bind("farmjailset", new CombatCommands(this, CombatCommands.Mode.JAIL_SET));
        bind("farmjail", new CombatCommands(this, CombatCommands.Mode.JAIL));
        bind("farmunjail", new CombatCommands(this, CombatCommands.Mode.UNJAIL));
        bind("pvp", new CombatCommands(this, CombatCommands.Mode.PVP_PROTECTION));
        bind("sell", new SellCommand(this));
        bind("sellall", new com.farmingsimulator.command.SellAllCommand(this));
        bind("pageupgrade", new com.farmingsimulator.command.PageUpgradeCommand(this));
        bind("farmeregg", new GuardianCommands(this, true));
        bind("farmerspawnset", new GuardianCommands(this, false));
    }

    private void bind(String name, TabExecutor executor) {
        PluginCommand command = Objects.requireNonNull(getCommand(name),
                "Command '" + name + "' is missing from plugin.yml");
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /**
     * Registers the PlaceholderAPI expansion when PAPI is installed.
     *
     * <p>Reflection-free but fully guarded: the expansion class is only touched
     * inside the try block, so a server without PlaceholderAPI simply logs a
     * line and carries on.</p>
     */
    private void registerPlaceholders() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            getLogger().info("PlaceholderAPI not installed — %farmingsim_...% placeholders unavailable.");
            return;
        }
        try {
            new com.farmingsimulator.hook.FarmingPlaceholders(this).register();
            // Short scoreboard namespace: %farm_chestdrop_time%
            new com.farmingsimulator.hook.FarmChestPlaceholders(this).register();
            getLogger().info("Registered PlaceholderAPI expansions: %farmingsim_...% and %farm_chestdrop_time%");
        } catch (Throwable failed) {
            getLogger().warning("Could not register the PlaceholderAPI expansions: " + failed.getMessage());
        }
    }

    private void registerListeners() {
        PluginManager manager = getServer().getPluginManager();
        manager.registerEvents(new WandListener(this), this);
        manager.registerEvents(new HarvestListener(this), this);
        manager.registerEvents(new ProtectionListener(this), this);
        manager.registerEvents(new BlockPlaceListener(this), this);
        manager.registerEvents(new RareCropListener(this), this);
        manager.registerEvents(new SkillGuiListener(this), this);
        manager.registerEvents(new DailyGuiListener(this), this);
        manager.registerEvents(new SellGuiListener(this), this);
        manager.registerEvents(new GuardianListener(this), this);
        manager.registerEvents(new WorldProtectionListener(this), this);
        manager.registerEvents(new WeaponSkillListener(this), this);
        manager.registerEvents(new ChestDropListener(this), this);
        manager.registerEvents(new PlayerStatsListener(this), this);
        manager.registerEvents(new LeaderboardListener(this), this);
        manager.registerEvents(new LeaderboardEntityListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.RebirthGuiListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.MultiCardListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.PetListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.PetGuiListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.PortablePetListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.HungerListener(this), this);
        manager.registerEvents(new com.farmingsimulator.listener.InventoryPagesListener(this), this);
        try {
            manager.registerEvents(new com.farmingsimulator.listener.PetCameraListener(this), this);
        } catch (Throwable notPaper) {
            getLogger().info("Pet crate camera lock: this server has no PlayerStopSpectatingEntityEvent — "
                    + "players can sneak out of the roll view, everything else works.");
        }
        manager.registerEvents(new GemListener(this), this);
        manager.registerEvents(new WeaponStatListener(this), this);
    }

    // ─── Accessors ───

    public SchedulerAdapter getSched() {
        return sched;
    }

    public PluginKeys getKeys() {
        return keys;
    }

    public LanguageManager getLanguageManager() {
        return languageManager;
    }

    public FarmManager getFarmManager() {
        return farmManager;
    }

    public GrowthManager getGrowthManager() {
        return growthManager;
    }

    public RareCropManager getRareCropManager() {
        return rareCropManager;
    }

    public SelectionManager getSelectionManager() {
        return selectionManager;
    }

    public StorageManager getStorageManager() {
        return storageManager;
    }

    public SkillManager getSkillManager() {
        return skillManager;
    }

    public EconomyService getEconomyService() {
        return economyService;
    }

    public com.farmingsimulator.manager.PetCrateVisuals getPetCrates() {
        return petCrates;
    }

    public com.farmingsimulator.manager.InventoryPagesManager getInventoryPages() {
        return inventoryPages;
    }

    public com.farmingsimulator.manager.FarmBarManager getFarmBar() {
        return farmBar;
    }

    public com.farmingsimulator.manager.PetManager getPets() {
        return petManager;
    }

    public com.farmingsimulator.manager.PetRollManager getPetRolls() {
        return petRollManager;
    }

    public com.farmingsimulator.manager.ProgressionManager getProgression() {
        return progressionManager;
    }

    public HarvestService getHarvestService() {
        return harvestService;
    }

    public DailyRewardManager getDailyRewardManager() {
        return dailyRewardManager;
    }

    public ShopManager getShopManager() {
        return shopManager;
    }

    public GuardianManager getGuardianManager() {
        return guardianManager;
    }

    public VaultHook getVaultHook() {
        return vaultHook;
    }

    public ZoneService getZoneService() {
        return zoneService;
    }

    public WorldGuardHook getWorldGuardHook() {
        return worldGuardHook;
    }

    public WeaponSkillManager getWeaponSkillManager() {
        return weaponSkillManager;
    }

    /** Tuning for the legendary weapon skills, loaded from skills.yml. */
    public SkillConfig skills() {
        return skillConfig;
    }

    public WeatherManager getWeatherManager() {
        return weatherManager;
    }

    public ChestDropManager getChestDropManager() {
        return chestDropManager;
    }

    public PlayerStatsManager getPlayerStatsManager() {
        return playerStatsManager;
    }

    public LeaderboardManager getLeaderboardManager() {
        return leaderboardManager;
    }

    public CombatJailManager getCombatJailManager() {
        return combatJailManager;
    }
}
