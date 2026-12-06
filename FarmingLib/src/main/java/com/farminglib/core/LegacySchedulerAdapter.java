package com.farminglib.core;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

/**
 * Fallback implementation for classic single-threaded platforms
 * (Paper / Purpur / Spigot). This class deliberately references
 * <b>no</b> Folia classes so it is loadable everywhere.
 */
public final class LegacySchedulerAdapter implements SchedulerAdapter {

    @Override
    public void runGlobal(Plugin plugin, Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public TaskHandle runGlobalFixedRate(Plugin plugin, Runnable task, long initialTicks, long periodTicks) {
        var scheduled = Bukkit.getScheduler().runTaskTimer(plugin, task,
                Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return scheduled::cancel;
    }

    @Override
    public void runAt(Plugin plugin, Location location, Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    @Override
    public void runLater(Plugin plugin, Location location, Runnable task, long delayTicks) {
        Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(1L, delayTicks));
    }

    @Override
    public TaskHandle runAtFixedRate(Plugin plugin, Location location, Runnable task, long initialTicks, long periodTicks) {
        var scheduled = Bukkit.getScheduler().runTaskTimer(plugin, task,
                Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return scheduled::cancel;
    }

    @Override
    public TaskHandle runAtFixedRateFor(Plugin plugin, Entity entity, Runnable task, long initialTicks, long periodTicks) {
        var scheduled = Bukkit.getScheduler().runTaskTimer(plugin, task,
                Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return scheduled::cancel;
    }

    @Override
    public void runAsync(Plugin plugin, Runnable task) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    @Override
    public void runAsyncLater(Plugin plugin, Runnable task, long delayMillis) {
        long ticks = Math.max(1L, (long) Math.ceil(delayMillis / 50.0D));
        Bukkit.getScheduler().runTaskLaterAsynchronously(plugin, task, ticks);
    }

    @Override
    public void runAsyncRepeating(Plugin plugin, Runnable task, long initialMillis, long periodMillis) {
        long initialTicks = Math.max(1L, (long) Math.ceil(initialMillis / 50.0D));
        long periodTicks = Math.max(1L, (long) Math.ceil(periodMillis / 50.0D));
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task, initialTicks, periodTicks);
    }

    @Override
    public void shutdown(Plugin plugin) {
        Bukkit.getScheduler().cancelTasks(plugin);
    }

    @Override
    public boolean isFolia() {
        return false;
    }
}
