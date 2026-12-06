package com.farmingsimulator.util;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

public interface SchedulerAdapter {

    interface TaskHandle {
        void cancel();
    }

    void runGlobal(Plugin plugin, Runnable task);

    TaskHandle runGlobalFixedRate(Plugin plugin, Runnable task, long initialTicks, long periodTicks);

    void runAt(Plugin plugin, Location location, Runnable task);

    void runLater(Plugin plugin, Location location, Runnable task, long delayTicks);

    TaskHandle runAtFixedRate(Plugin plugin, Location location, Runnable task, long initialTicks, long periodTicks);

    TaskHandle runAtFixedRateFor(Plugin plugin, Entity entity, Runnable task, long initialTicks, long periodTicks);

    void runAsync(Plugin plugin, Runnable task);

    void runAsyncLater(Plugin plugin, Runnable task, long delayMillis);

    void runAsyncRepeating(Plugin plugin, Runnable task, long initialMillis, long periodMillis);

    void shutdown(Plugin plugin);

    boolean isFolia();
}
