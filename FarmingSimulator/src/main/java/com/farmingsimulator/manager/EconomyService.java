package com.farmingsimulator.manager;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.model.PlayerProfile;
import com.farmingsimulator.util.SoundUtil;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;

/**
 * Mints Farm Coins from harvesting and announces the drop.
 *
 * <p>Coins are a virtual balance rather than an item, so they never clutter an
 * inventory and can be granted to offline players by staff.</p>
 */
public class EconomyService {

    private final FarmingSimulator plugin;

    public EconomyService(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    /**
     * Rolls the coin dice for one harvest and pays out if it lands.
     *
     * @param rarityMultiplier 1 for an ordinary crop, or the mutation's multiplier
     */
    public void rollHarvestCoins(Player player, int rarityMultiplier) {
        if (!plugin.getConfig().getBoolean("farm-coins.enabled", true)) {
            return;
        }
        // The farming multiplier scales how many coins drop, not just how often.
        int minted = plugin.getProgression().scaleDrop(player.getUniqueId(),
                plugin.getSkillManager().rollCoinDrop(player.getUniqueId(), rarityMultiplier));
        if (minted <= 0) {
            return;
        }
        PlayerProfile profile = plugin.getSkillManager().profile(player.getUniqueId());
        int balance = profile.addCoins(minted);

        LanguageManager lang = plugin.getLanguageManager();
        lang.actionbar(player, "coins.found",
                Placeholder.parsed("amount", String.valueOf(minted)),
                Placeholder.parsed("coins", String.valueOf(balance)));
        SoundUtil.play(player, plugin, lang, "coin-drop");
    }
}
