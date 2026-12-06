import com.farmingsimulator.model.Progression;
import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Emits the real Java calculations for the web parity check. */
public final class BalanceDump {
    public static void main(String[] args) {
        Map<String, Object> out = new LinkedHashMap<>();
        var costs = new ArrayList<double[]>();
        for (int rebirths : new int[] {-1, 0, 1, 2, 3, 4, 20, 999, Integer.MAX_VALUE}) {
            costs.add(new double[] {rebirths,
                    Progression.rebirthCost(50000, rebirths, 1, 1e15),
                    Progression.rebirthCost(5000, rebirths, 1, Integer.MAX_VALUE)});
        }
        out.put("costs", costs);
        var needs = new ArrayList<long[]>();
        for (int level : new int[] {0, 1, 25, 50, 99, 100}) {
            needs.add(new long[] {level, Progression.xpToNext(level,
                    Progression.DEFAULT_XP_BASE, Progression.DEFAULT_XP_GROWTH)});
        }
        out.put("needs", needs);
        out.put("totalXp", Progression.totalXpToMax(Progression.DEFAULT_XP_BASE, Progression.DEFAULT_XP_GROWTH));
        var gains = new ArrayList<long[]>();
        for (long xp : new long[] {0, 5, 249, 250, 10000, 100000, 247750, 999999}) {
            Progression.Gain gain = Progression.addXp(0, 0, xp, Progression.DEFAULT_XP_BASE, Progression.DEFAULT_XP_GROWTH);
            gains.add(new long[] {xp, gain.level(), gain.xp()});
        }
        out.put("gains", gains);
        System.out.println(new Gson().toJson(out));
    }
}