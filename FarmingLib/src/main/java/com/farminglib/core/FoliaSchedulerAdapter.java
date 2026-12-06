package com.farminglib.core;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;

/**
 * Folia implementation. All block mutations are pinned to the
 * {@code RegionScheduler} of the owning chunk, guaranteeing thread
 * safety under regionized multithreading. No global tick, no main thread.
 *
 * <p>This class is only ever loaded when Folia is detected at runtime,
 * so referencing the Folia API here is safe (the API interfaces are
 * present on Paper 1.20+ and the class is never initialised on Spigot).</p>
 */
public final class FoliaSchedulerAdapter implements SchedulerAdapter {

    @Override
    public void runGlobal(Plugin plugin, Runnable task) {
        Bukkit.getGlobalRegionScheduler().run(plugin, scheduledTask -> task.run());
    }

    @Override
    public TaskHandle runGlobalFixedRate(Plugin plugin, Runnable task, long initialTicks, long periodTicks) {
        var scheduled = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin,
                scheduledTask -> task.run(), Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return scheduled::cancel;
    }

    @Override
    public void runAt(Plugin plugin, Location location, Runnable task) {
        Bukkit.getRegionScheduler().run(plugin, location, scheduledTask -> task.run());
    }

    @Override
    public void runLater(Plugin plugin, Location location, Runnable task, long delayTicks) {
        Bukkit.getRegionScheduler().runDelayed(plugin, location, scheduledTask -> task.run(), Math.max(1L, delayTicks));
    }

    @Override
    public TaskHandle runAtFixedRate(Plugin plugin, Location location, Runnable task, long initialTicks, long periodTicks) {
        var scheduled = Bukkit.getRegionScheduler().runAtFixedRate(plugin, location,
                scheduledTask -> task.run(), Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return scheduled::cancel;
    }

    @Override
    public TaskHandle runAtFixedRateFor(Plugin plugin, Entity entity, Runnable task, long initialTicks, long periodTicks) {
        var scheduled = entity.getScheduler().runAtFixedRate(plugin,
                scheduledTask -> task.run(), null, Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return scheduled == null ? () -> { } : scheduled::cancel;
    }

    @Override
    public void runAsync(Plugin plugin, Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, scheduledTask -> task.run());
    }

    @Override
    public void runAsyncLater(Plugin plugin, Runnable task, long delayMillis) {
        Bukkit.getAsyncScheduler().runDelayed(plugin, scheduledTask -> task.run(), Math.max(1L, delayMillis), TimeUnit.MILLISECONDS);
    }

    @Override
    public void runAsyncRepeating(Plugin plugin, Runnable task, long initialMillis, long periodMillis) {
        Bukkit.getAsyncScheduler().runAtFixedRate(plugin, scheduledTask -> task.run(),
                Math.max(1L, initialMillis), Math.max(1L, periodMillis), TimeUnit.MILLISECONDS);
    }

    @Override
    public void shutdown(Plugin plugin) {
        // RegionScheduler tasks are owned by their regions and are dropped automatically
        // on plugin disable; only the global and async schedulers expose bulk cancellation.
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
        Bukkit.getAsyncScheduler().cancelTasks(plugin);
    }

    @Override
    public boolean isFolia() {
        return true;
    }
}
