package com.farminglib.core;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Non-blocking chunk arrival.
 *
 * <p>{@code Chunk#load()} is <b>synchronous</b> and can stall the main thread
 * for 10+ seconds while a chunk generates — the cause of every
 * "server has not responded" hang this library exists to prevent. Every
 * consumer routes its chunk-dependent work through {@link #whenLoaded}: if the
 * chunk is already loaded the task runs immediately, otherwise Paper's
 * {@code getChunkAtAsync} completes first and the task is re-dispatched onto
 * the owning region thread.</p>
 */
public final class AsyncChunks {

    private AsyncChunks() {
    }

    /**
     * Runs {@code task} once the chunk at {@code location} is guaranteed loaded.
     * Never blocks, never force-generates synchronously.
     */
    public static void whenLoaded(Plugin plugin, SchedulerAdapter sched,
                                  Location location, Runnable task) {
        if (location == null || sched == null) {
            return;
        }
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        int cx = location.getBlockX() >> 4;
        int cz = location.getBlockZ() >> 4;
        if (world.isChunkLoaded(cx, cz)) {
            task.run();
            return;
        }
        try {
            world.getChunkAtAsync(cx, cz).whenComplete((chunk, error) -> {
                if (error == null && chunk != null && chunk.isLoaded()) {
                    sched.runAt(plugin, location, task);
                }
            });
        } catch (Throwable legacyApi) {
            // No async chunk API: last resort on the owning thread.
            sched.runAt(plugin, location, task);
        }
    }
}
