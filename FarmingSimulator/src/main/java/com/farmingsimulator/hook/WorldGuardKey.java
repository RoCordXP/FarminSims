package com.farmingsimulator.hook;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.hook.WorldGuardHook.Decision;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * The part that actually talks to WorldGuard.
 *
 * <p>Kept in its own class so it is <b>never verified by the JVM unless the
 * WorldGuard jar is on the classpath</b>. {@link WorldGuardHook} only
 * instantiates this after a successful {@code Class.forName} probe, which is
 * what prevents {@code NoClassDefFoundError} on servers running without
 * WorldGuard.</p>
 *
 * <p>Do not reference this class anywhere else in the plugin.</p>
 */
final class WorldGuardKey {

    private final FarmingSimulator plugin;

    WorldGuardKey(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    /** One last sanity touch — called from the probe, never cold. */
    boolean alive() {
        try {
            return WorldGuard.getInstance().getPlatform().getRegionContainer() != null;
        } catch (Throwable failed) {
            return false;
        }
    }

    /** @return true when at least one (non-global) region covers the spot. */
    boolean hasRegionAt(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        try {
            ApplicableRegionSet set = queryOf(location).getApplicableRegions(BukkitAdapter.adapt(location));
            return set.size() > 0;
        } catch (Throwable failed) {
            return false;
        }
    }

    /**
     * Resolves a flag for {@code player} at {@code location}.
     *
     * @param build {@code true} for the build flag, {@code false} for PvP
     */
    Decision query(Player player, Location location, boolean build) {
        if (location == null || location.getWorld() == null) {
            return Decision.UNMANAGED;
        }
        try {
            com.sk89q.worldedit.util.Location wgLocation = BukkitAdapter.adapt(location);
            RegionQuery query = queryOf(location);
            ApplicableRegionSet set = query.getApplicableRegions(wgLocation);
            if (set.size() == 0) {
                return Decision.UNMANAGED; // outside every region — our rules apply
            }

            StateFlag flag = build ? Flags.BUILD : Flags.PVP;
            StateFlag.State state = query.queryState(
                    wgLocation, WorldGuardPlugin.inst().wrapPlayer(player), flag);

            if (state == StateFlag.State.ALLOW) {
                return Decision.ALLOW;
            }
            if (state == StateFlag.State.DENY) {
                return Decision.DENY;
            }
            // A region covers the spot but leaves the flag unset: WorldGuard's
            // own defaults already handled it, so stay out of the way.
            return Decision.ALLOW;
        } catch (Throwable failed) {
            return Decision.UNMANAGED;
        }
    }

    private RegionQuery queryOf(Location location) {
        RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();
        return container.createQuery();
    }
}
