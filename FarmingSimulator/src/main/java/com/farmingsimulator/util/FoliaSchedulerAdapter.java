package com.farmingsimulator.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;

public final class FoliaSchedulerAdapter implements SchedulerAdapter {

    @Override
    public void runGlobal(Plugin plugin, Runnable task) {
        Bukkit.getGlobalRegionScheduler().run(plugin, t -> task.run());
    }

    @Override
    public TaskHandle runGlobalFixedRate(Plugin plugin, Runnable task, long initialTicks, long periodTicks) {
        var s = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin,
                t -> task.run(), Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return s::cancel;
    }

    @Override
    public void runAt(Plugin plugin, Location location, Runnable task) {
        Bukkit.getRegionScheduler().run(plugin, location, t -> task.run());
    }

    @Override
    public void runLater(Plugin plugin, Location location, Runnable task, long delayTicks) {
        Bukkit.getRegionScheduler().runDelayed(plugin, location, t -> task.run(), Math.max(1L, delayTicks));
    }

    @Override
    public TaskHandle runAtFixedRate(Plugin plugin, Location location, Runnable task, long initialTicks, long periodTicks) {
        var s = Bukkit.getRegionScheduler().runAtFixedRate(plugin, location,
                t -> task.run(), Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return s::cancel;
    }

    @Override
    public TaskHandle runAtFixedRateFor(Plugin plugin, Entity entity, Runnable task, long initialTicks, long periodTicks) {
        var s = entity.getScheduler().runAtFixedRate(plugin,
                t -> task.run(), null, Math.max(1L, initialTicks), Math.max(1L, periodTicks));
        return s == null ? () -> { } : s::cancel;
    }

    @Override
    public void runAsync(Plugin plugin, Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, t -> task.run());
    }

    @Override
    public void runAsyncLater(Plugin plugin, Runnable task, long delayMillis) {
        Bukkit.getAsyncScheduler().runDelayed(plugin, t -> task.run(),
                Math.max(1L, delayMillis), TimeUnit.MILLISECONDS);
    }

    @Override
    public void runAsyncRepeating(Plugin plugin, Runnable task, long initialMillis, long periodMillis) {
        Bukkit.getAsyncScheduler().runAtFixedRate(plugin, t -> task.run(),
                Math.max(1L, initialMillis), Math.max(1L, periodMillis), TimeUnit.MILLISECONDS);
    }

    @Override
    public void shutdown(Plugin plugin) {
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin);
        Bukkit.getAsyncScheduler().cancelTasks(plugin);
    }

    @Override
    public boolean isFolia() {
        return true;
    }
}
