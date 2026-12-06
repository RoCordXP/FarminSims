package com.farmingsimulator.model;

/**
 * The daily gift calendar — pure Farm Coins, identical every month.
 *
 * <table>
 *   <caption>Payout schedule</caption>
 *   <tr><th>Day</th><th>Base</th><th>Bonus</th><th>Total</th></tr>
 *   <tr><td>any</td><td>5</td><td>—</td><td><b>5</b></td></tr>
 *   <tr><td>10</td><td>5</td><td>+5</td><td><b>10</b></td></tr>
 *   <tr><td>20</td><td>5</td><td>+10</td><td><b>15</b></td></tr>
 *   <tr><td>30</td><td>5</td><td>+15</td><td><b>20</b></td></tr>
 * </table>
 *
 * <p>Deliberately flat and predictable: a steady trickle of currency with three
 * milestone spikes to reward players who keep showing up all month.</p>
 */
public final class DailyCalendar {

    /** Coins handed out on an ordinary day. */
    public static final int BASE_COINS = 5;

    private DailyCalendar() {
    }

    /** Extra coins layered on top of the base payout for milestone days. */
    public static int bonusFor(int day) {
        return switch (day) {
            case 10 -> 5;
            case 20 -> 10;
            case 30 -> 15;
            default -> 0;
        };
    }

    public static boolean isMilestone(int day) {
        return bonusFor(day) > 0;
    }

    /**
     * Builds the reward for a calendar day.
     *
     * @param day 1-31
     */
    public static DailyReward rewardFor(int day) {
        int bonus = bonusFor(day);
        return new DailyReward(day, BASE_COINS, bonus, bonus > 0);
    }

    /** How many days the calendar renders for a month (always the real length). */
    public static int daysIn(int year, int month) {
        return java.time.YearMonth.of(year, month).lengthOfMonth();
    }
}
