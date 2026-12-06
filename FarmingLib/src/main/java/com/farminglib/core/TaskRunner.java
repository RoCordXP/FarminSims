package com.farminglib.core;

import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A self-cancelling repeating task loop.
 *
 * <p><b>Why this exists.</b> A raw {@code runAtFixedRate} keeps firing forever;
 * returning early from inside the runnable does <i>not</i> stop it. Skill and
 * effect code that returned from its "finished" branch leaked one permanent
 * task per activation — endlessly replaying particles, sounds and heals.</p>
 *
 * <p>This engine owns the {@link SchedulerAdapter.TaskHandle}, guarantees
 * {@link #finish()} runs exactly once, and cancels the underlying task the
 * moment the loop ends — by reaching its duration, the owner logging off, or an
 * unexpected error.</p>
 */
public abstract class TaskRunner {

    private final Plugin plugin;
    private final SchedulerAdapter sched;
    private final Location anchor;
    private final int duration;
    private final AtomicReference<SchedulerAdapter.TaskHandle> handle = new AtomicReference<>();
    private final AtomicBoolean finished = new AtomicBoolean();
    private int tick;

    protected TaskRunner(Plugin plugin, SchedulerAdapter sched, Location anchor, int duration) {
        this.plugin = plugin;
        this.sched = sched;
        this.anchor = anchor;
        this.duration = duration;
    }

    /** One frame. Return {@code false} to stop early. */
    protected abstract boolean step(int tick);

    /** Cleanup — guaranteed to run exactly once. */
    protected abstract void finish();

    protected Plugin plugin() {
        return plugin;
    }

    protected SchedulerAdapter sched() {
        return sched;
    }

    protected int duration() {
        return duration;
    }

    /** Begins the loop on the region thread that owns {@code anchor}. */
    public void start() {
        SchedulerAdapter.TaskHandle task = sched.runAtFixedRate(plugin, anchor, () -> {
            if (finished.get()) {
                return;
            }
            int current = tick++;
            boolean keepGoing;
            try {
                keepGoing = current <= duration && step(current);
            } catch (Throwable error) {
                plugin.getLogger().warning("TaskRunner tick failed: " + error);
                keepGoing = false;
            }
            if (!keepGoing) {
                stop();
            }
        }, 1L, 1L);
        handle.set(task);

        // The loop may already have ended before the handle was stored.
        if (finished.get()) {
            cancelTask();
        }
    }

    /** Ends now: runs {@link #finish()} once, then cancels the task. */
    public void stop() {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        try {
            finish();
        } catch (Throwable error) {
            plugin.getLogger().warning("TaskRunner cleanup failed: " + error);
        }
        cancelTask();
    }

    private void cancelTask() {
        SchedulerAdapter.TaskHandle task = handle.getAndSet(null);
        if (task != null) {
            try {
                task.cancel();
            } catch (Throwable ignored) {
                // task already finished
            }
        }
    }
}
