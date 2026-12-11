package arcanum.essence.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Чистая логика раствора тигля: цвет смеси и переполнение. */
public final class Mixing {
    private Mixing() {}

    /** Смесь цветов 0xRRGGBB, взвешенная по количеству. При нулевом весе возвращает fallback. */
    public static int mixColor(int[] colors, int[] weights, int fallback) {
        long r = 0, g = 0, b = 0, w = 0;
        for (int i = 0; i < colors.length; i++) {
            int wi = Math.max(0, weights[i]);
            r += (long) ((colors[i] >> 16) & 0xFF) * wi;
            g += (long) ((colors[i] >> 8) & 0xFF) * wi;
            b += (long) (colors[i] & 0xFF) * wi;
            w += wi;
        }
        if (w == 0) return fallback;
        return (int) (((r / w) << 16) | ((g / w) << 8) | (b / w));
    }

    /**
     * Срезает раствор до лимита. Излишек снимается с самых крупных эссенций по одной единице.
     * @return сколько единиц выплеснулось
     */
    public static <K extends Comparable<K>> int spillOverflow(Map<K, Integer> solution, int limit) {
        int total = 0;
        for (int v : solution.values()) total += v;
        int excess = total - limit;
        if (excess <= 0) return 0;
        int spilled = 0;
        while (spilled < excess) {
            List<Map.Entry<K, Integer>> entries = new ArrayList<>(solution.entrySet());
            entries.sort(Comparator.<Map.Entry<K, Integer>>comparingInt(Map.Entry::getValue).reversed()
                    .thenComparing(Map.Entry::getKey));
            Map.Entry<K, Integer> top = entries.get(0);
            int second = entries.size() > 1 ? entries.get(1).getValue() : 0;
            int take = Math.min(excess - spilled, Math.max(1, top.getValue() - second));
            int left = top.getValue() - take;
            if (left <= 0) solution.remove(top.getKey());
            else solution.put(top.getKey(), left);
            spilled += take;
        }
        return spilled;
    }
}
