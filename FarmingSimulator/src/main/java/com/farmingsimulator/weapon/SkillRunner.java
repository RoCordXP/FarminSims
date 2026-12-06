package com.farmingsimulator.weapon;

import com.farmingsimulator.FarmingSimulator;
import com.farminglib.core.TaskRunner;
import org.bukkit.Location;

/**
 * Thin bridge so every weapon skill keeps its familiar entry point while the
 * self-cancelling engine itself lives in <b>FarmingLib</b> — the shared library
 * where all stall-prone primitives (scheduling, chunk arrival, task loops)
 * are isolated from game logic.
 */
public abstract class SkillRunner extends TaskRunner {

    protected SkillRunner(FarmingSimulator plugin, Location anchor, int duration) {
        super(plugin, plugin.getSched(), anchor, duration);
    }

    /** Typed view of the owning plugin (the lib only exposes the Bukkit API). */
    protected FarmingSimulator farm() {
        return (FarmingSimulator) plugin();
    }
}
