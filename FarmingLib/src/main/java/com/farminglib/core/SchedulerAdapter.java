package com.farminglib.core;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

/**
 * Unified scheduling facade.
 *
 * <p>On Folia, every world-mutating task runs through the
 * {@code RegionScheduler} bound to the target {@link Location}; on legacy
 * Paper/Spigot the same calls are routed to the classic {@code BukkitScheduler}.
 * Plugin logic never touches {@code Bukkit.getScheduler()} directly for
 * block or region work.</p>
 */
public interface SchedulerAdapter {

    /** Cancellable handle for repeating work (rainbow shimmer, expiry sweeps…). */
    interface TaskHandle {
        void cancel();
    }

    /** Run a task on the global region thread (world registries, loaded-chunk snapshots). */
    void runGlobal(Plugin plugin, Runnable task);

    /** Repeat work on the global region thread. */
    TaskHandle runGlobalFixedRate(Plugin plugin, Runnable task, long initialTicks, long periodTicks);

    /** Run a task on the thread that owns the given location, as soon as possible. */
    void runAt(Plugin plugin, Location location, Runnable task);

    /** Run a task on the thread that owns the given location, after {@code delayTicks}. */
    void runLater(Plugin plugin, Location location, Runnable task, long delayTicks);

    /** Repeat a task on the thread that owns the given location. */
    TaskHandle runAtFixedRate(Plugin plugin, Location location, Runnable task, long initialTicks, long periodTicks);

    /** Repeat a task on the thread that owns the given entity (GUI tickers, etc.). */
    TaskHandle runAtFixedRateFor(Plugin plugin, Entity entity, Runnable task, long initialTicks, long periodTicks);

    /** Run a task on an asynchronous worker thread (never touch the world here). */
    void runAsync(Plugin plugin, Runnable task);

    /** Run an asynchronous task after {@code delayMillis}. */
    void runAsyncLater(Plugin plugin, Runnable task, long delayMillis);

    /** Repeat an asynchronous task every {@code periodMillis} after {@code initialMillis}. */
    void runAsyncRepeating(Plugin plugin, Runnable task, long initialMillis, long periodMillis);

    /** Cancel every task this plugin has scheduled. */
    void shutdown(Plugin plugin);

    /** @return true when running under Folia's regionized multithreading. */
    boolean isFolia();
}
