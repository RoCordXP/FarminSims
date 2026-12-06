package com.farmingsimulator.command;

import com.farmingsimulator.FarmingSimulator;
import com.farmingsimulator.manager.LanguageManager;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /farmpapi} — a complete, readable catalogue of every placeholder this
 * plugin exposes, plus a short explanation of what PlaceholderAPI does.
 *
 * <p>The technical descriptions are intentionally kept in code: they are an API
 * reference, not player-facing copy, and they must stay byte-identical to the
 * real implementation.</p>
 */
public class PapiInfoCommand implements TabExecutor {

    /** Short namespace — countdowns for scoreboards/chat. */
    private static final String[][] FARM_ENTRIES = {
            {"%farm_chestdrop_time%", "Time until the next supply drop (HH:mm:ss)"},
    };

    /** Full statistics namespace. */
    private static final String[][] STATS_ENTRIES = {
            {"%farmingsim_coin%", "Farm Coin balance"},
            {"%farmingsim_coins_earned%", "Lifetime Farm Coins earned"},
            {"%farmingsim_balance%", "Market balance (Vault currency, or coins)"},
            {"%farmingsim_currency%", "Currency name the market pays in"},
            {"%farmingsim_bag_value%", "What every crop in your bag is worth"},
            {"%farmingsim_mastery%", "Total skill levels acquired"},
            {"%farmingsim_mastery_max%", "Total possible skill levels"},
            {"%farmingsim_level%", "Farm level (0-100)"},
            {"%farmingsim_weather%", "All currently active weather fronts"},
            {"%farmingsim_weather_count%", "Number of simultaneous weather fronts"},
            {"%farmingsim_inventory_page%", "Current main-inventory page"},
            {"%farmingsim_inventory_pages%", "Number of unlocked inventory pages"},
            {"%farmingsim_level_max%", "The level cap (100)"},
            {"%farmingsim_xp%", "XP banked toward the next level"},
            {"%farmingsim_xp_needed%", "XP the next level costs (0 at the cap)"},
            {"%farmingsim_rebirth%", "How many times you have been reborn"},
            {"%farmingsim_rebirth_required_money%", "Money needed for your NEXT rebirth"},
            {"%farmingsim_rebirth_required_coins%", "Farm Coins needed for your NEXT rebirth"},
            {"%farmingsim_multiplier%", "Your farming multiplier: permanent + non-permanent merged"},
            {"%farmingsim_multiplier_permanent%", "The half a rebirth keeps"},
            {"%farmingsim_multiplier_temporary%", "The non-permanent half a rebirth wipes"},
            {"%farmingsim_multiplier_level%", "What your level contributes (+0.1 each)"},
            {"%farmingsim_multiplier_pet%", "What your equipped pets add to the multiplier"},
            {"%farmingsim_pets%", "How many pets you own (max 50)"},
            {"%farmingsim_pet_slots%", "Pets equipped out of 3"},
            {"%farmingsim_pet_1%", "Name of the pet in slot 1 (also _2, _3)"},
            {"%farmingsim_pet_index%", "Collection: pets and lines discovered out of 24"},
            {"%farmingsim_skill_green_thumb%", "Level of any skill (swap the name)"},
            {"%farmingsim_skill_midas_touch_cost%", "Cost of its next level, or MAX"},
            {"%farmingsim_streak%", "Current daily login streak"},
            {"%farmingsim_daily_claims%", "Total daily gifts claimed"},
            {"%farmingsim_daily_countdown%", "Time until the 00:00 calendar reset"},
            {"%farmingsim_daily_available%", "Yes when today's gift is claimable"},
            {"%farmingsim_daily_reward%", "Coins paid out by today's gift"},
            {"%farmingsim_zone%", "Where you stand: Farm / Peace / Wild"},
            {"%farmingsim_pvp%", "Yes when PvP is live on your soil"},
            {"%farmingsim_price_wheat%", "Market price of any crop (swap the crop)"},
            {"%farmingsim_held_melon%", "How many of that crop you carry"},
            {"%farmingsim_mined%", "Blocks mined"},
            {"%farmingsim_kills%", "Mob kills"},
            {"%farmingsim_deaths%", "Deaths"},
            {"%farmingsim_playtime_seconds%", "Persistent playtime in seconds"},
            {"%farmingsim_regions%", "Registered farm regions"},
            {"%farmingsim_soil_blocks%", "Registered smart soil blocks"},
            {"%farmingsim_mutations%", "Live rare mutations on the server"},
            {"%farmingsim_guardian_posts%", "Farmer Guardian patrol posts"},
    };

    private final FarmingSimulator plugin;

    public PapiInfoCommand(FarmingSimulator plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        LanguageManager lang = plugin.getLanguageManager();
        lang.send(sender, "papi.header");

        Plugin papi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI");
        boolean installed = papi != null;
        lang.send(sender, installed ? "papi.installed" : "papi.missing",
                Placeholder.parsed("version", installed ? papi.getDescription().getVersion() : "-"));

        lang.send(sender, "papi.section-farm");
        for (String[] entry : FARM_ENTRIES) {
            lang.send(sender, "papi.entry",
                    Placeholder.parsed("placeholder", entry[0]),
                    Placeholder.parsed("description", entry[1]));
        }

        lang.send(sender, "papi.section-stats");
        for (String[] entry : STATS_ENTRIES) {
            lang.send(sender, "papi.entry",
                    Placeholder.parsed("placeholder", entry[0]),
                    Placeholder.parsed("description", entry[1]));
        }

        lang.send(sender, "papi.usage");
        lang.send(sender, "papi.footer");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return FarmCommand.filter(new ArrayList<>(List.of(
                    "refresh", "list", "reload")), args[0].toLowerCase(Locale.ROOT));
        }
        return List.of();
    }
}
