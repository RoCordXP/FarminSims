package com.farmingsimulator.hook;

import com.farmingsimulator.FarmingSimulator;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Optional WorldGuard bridge.
 *
 * <p>WorldGuard is treated as the <b>higher authority</b>: wherever one of its
 * regions covers a location, its flags decide whether a player may build or
 * fight, and FarmingSimulator's own locks step aside entirely.</p>
 *
 * <h3>Why this class never references WorldGuard in a signature</h3>
 * <p>The JVM <b>resolves method signatures the moment a class is verified</b>,
 * regardless of whether the code path is ever entered. A method declared as
 * {@code queryBuild(Player, Location, StateFlag...)} therefore throws
 * {@code NoClassDefFoundError} on the very first call — even behind an
 * {@code active} guard — because the loader tries to link {@code StateFlag}
 * while loading this class. That is exactly the crash that was seen.</p>
 *
 * <p>The fix keeps every single WorldGuard type <b>inside the method bodies of
 * {@link WorldGuardKey}, a separate hook class that is only ever instantiated
 * after the jar has been verified present on the classpath</b>. Until then the
 * JVM never loads it, so servers without WorldGuard run perfectly.</p>
 */
public class WorldGuardHook {

    /** Tri-state answer so callers never touch WorldGuard's own types. */
    public enum Decision {
        /** A region explicitly permits the action. */
        ALLOW,
        /** A region explicitly forbids the action. */
        DENY,
        /** No region covers this spot — FarmingSimulator decides instead. */
        UNMANAGED
    }

    private final FarmingSimulator plugin;
    private WorldGuardKey worldGuard; // null until WorldGuard is proven present

    public WorldGuardHook(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    /**
     * Registers the bridge — only when the plugin is both installed <b>and</b>
     * its classes are loadable.
     */
    public void setup() {
        if (!plugin.getConfig().getBoolean("protection.worldguard.respect-regions", true)) {
            plugin.getLogger().info("WorldGuard deferral disabled in config.");
            return;
        }
        if (plugin.getServer().getPluginManager().getPlugin("WorldGuard") == null) {
            plugin.getLogger().info("WorldGuard not installed — using built-in protection only.");
            return;
        }
        // Verify the API jar is actually reachable BEFORE touching the hook class.
        try {
            Class.forName("com.sk89q.worldguard.WorldGuard", false, getClass().getClassLoader());
            this.worldGuard = new WorldGuardKey(plugin);
            plugin.getLogger().info("Hooked into WorldGuard — its regions now override "
                    + "FarmingSimulator's build lock and PvP zoning.");
        } catch (Throwable unavailable) {
            plugin.getLogger().warning("WorldGuard is present but its API is not reachable ("
                    + unavailable.getMessage() + ") — using built-in protection only.");
        }
    }

    public boolean isActive() {
        return worldGuard != null && worldGuard.alive();
    }

    /** @return true when at least one WG region covers the spot. */
    public boolean hasRegionAt(Location location) {
        return isActive() && worldGuard.hasRegionAt(location);
    }

    /** Can {@code player} break or place blocks here, according to WorldGuard? */
    public Decision queryBuild(Player player, Location location) {
        return isActive() ? worldGuard.query(player, location, true) : Decision.UNMANAGED;
    }

    /** Can {@code player} fight here, according to WorldGuard? */
    public Decision queryPvp(Player player, Location location) {
        return isActive() ? worldGuard.query(player, location, false) : Decision.UNMANAGED;
    }
}
