package com.farmingsimulator.model;

/**
 * One day's payout on the daily calendar — Farm Coins only.
 *
 * @param day       day of the month, 1-31
 * @param base      the flat daily payout
 * @param bonus     extra coins for milestone days (10 / 20 / 30)
 * @param milestone true when {@code bonus} is greater than zero
 */
public record DailyReward(int day, int base, int bonus, boolean milestone) {

    /** Everything the player actually receives. */
    public int total() {
        return base + bonus;
    }

    public boolean hasBonus() {
        return bonus > 0;
    }
}
