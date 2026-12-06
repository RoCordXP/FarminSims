package com.farminglib;

import com.farminglib.core.SchedulerAdapter;
import com.farminglib.core.Schedulers;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * FarmingLib — shared infrastructure for FarmingSimulator-family plugins.
 *
 * <h3>What lives here, and why</h3>
 * <p>Only the primitives that historically caused server stalls or leaks:</p>
 * <ul>
 *   <li><b>Scheduler facade</b> — Folia RegionScheduler vs legacy BukkitScheduler,
 *       chosen once at enable. Nothing else in the family calls
 *       {@code Bukkit.getScheduler()} for world work directly.</li>
 *   <li><b>AsyncChunks</b> — the {@code whenLoaded} helper that replaced every
 *       synchronous {@code Chunk#load()} (which could stall the main thread for
 *       10+ seconds while a chunk generated).</li>
 *   <li><b>TaskRunner</b> — the self-cancelling repeating loop. Returning from a
 *       Bukkit repeating task does <b>not</b> stop it; this engine guarantees
 *       {@code finish()} runs exactly once and the handle is cancelled, which is
 *       what stopped leaked tasks from accumulating.</li>
 * </ul>
 *
 * <p>Game logic, data models and GUIs stay in the consuming plugin — a library
 * split only pays for itself when the code is genuinely shared infrastructure.</p>
 */
public final class FarmingLib extends JavaPlugin {

    private static FarmingLib instance;
    private SchedulerAdapter scheduler;

    /** The library instance, or null when it is not enabled. */
    public static FarmingLib getInstance() {
        return instance;
    }

    /**
     * The shared scheduler facade.
     *
     * @throws IllegalStateException when FarmingLib is not enabled — callers must
     *                               declare {@code depend: [FarmingLib]}
     */
    public static SchedulerAdapter scheduler() {
        if (instance == null || instance.scheduler == null) {
            throw new IllegalStateException(
                    "FarmingLib is not enabled — add 'depend: [FarmingLib]' to plugin.yml");
        }
        return instance.scheduler;
    }

    @Override
    public void onEnable() {
        instance = this;
        this.scheduler = Schedulers.create();
        getLogger().info("FarmingLib enabled — scheduler: "
                + (scheduler.isFolia() ? "Folia RegionScheduler" : "legacy BukkitScheduler"));
    }

    @Override
    public void onDisable() {
        if (scheduler != null) {
            scheduler.shutdown(this);
        }
        instance = null;
    }
}
