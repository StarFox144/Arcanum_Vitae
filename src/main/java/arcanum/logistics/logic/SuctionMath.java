package arcanum.logistics.logic;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Модель «тяги» в трубках эссенций (раздел 12.3 v1.0 с правками п. 4.10 плана v1.1). Чистая математика без классов Minecraft.
 * <p>
 * Тяга блока — карта «эссенция → сила 0…128»; ключ {@link #ANY} — «любая». Трубка берёт тягу соседей минус 1 и раз
 * в {@link #STEP_TICKS} тиков отдаёт 1 единицу соседу с наибольшей тягой к своей эссенции, если она строго больше
 * своей; из «нетрубок» (банки, дистиллятор) трубка сама берёт 1 единицу, если её тяга строго больше тяги источника.
 * Эссенция течёт от слабой тяги к сильной — как вода с горы.
 */
public final class SuctionMath {
    private SuctionMath() {}

    /** «Любая эссенция». */
    public static final String ANY = "*";
    public static final int MAX = 128;
    /** Банка без ярлыка — пустая (любая эссенция) или со своей эссенцией. */
    public static final int JAR = 32;
    /** Банка с ярлыком: сильнее обычной, поэтому трубки сами сортируют эссенции по ярлыкам (правка v1.1). */
    public static final int LABELED_JAR = 48;
    /** Матрица алтаря во время ритуала — к недостающим эссенциям. */
    public static final int ALTAR = 64;
    /** Насос прибавляет к тяге со стороны входа. */
    public static final int PUMP = 32;
    /** Шаг трубки: раз в 5 тиков. */
    public static final int STEP_TICKS = 5;
    /** Сколько трубка держит (одной эссенции). */
    public static final int TUBE_CAPACITY = 4;
    /** Сифон за цикл дистиллятора (3 сек) переносит столько единиц раствора тигля. */
    public static final int SIPHON_PORTION = 5;

    /** Тяга к эссенции с учётом «любой». */
    public static int of(Map<String, Integer> suction, String essence) {
        return Math.max(suction.getOrDefault(essence, 0), suction.getOrDefault(ANY, 0));
    }

    /** Тяга трубки по соседям: по каждому ключу — максимум соседей минус 1; нулевые ключи выбрасываются. */
    public static Map<String, Integer> propagate(List<Map<String, Integer>> neighbors) {
        Map<String, Integer> out = new TreeMap<>();
        for (Map<String, Integer> m : neighbors) {
            for (var e : m.entrySet()) {
                int v = Math.min(MAX, e.getValue()) - 1;
                if (v > 0) out.merge(e.getKey(), v, Math::max);
            }
        }
        return out;
    }

    /**
     * Тяга банки (12.3): полная — нулевая (из неё можно брать), с ярлыком — 48 к своей эссенции,
     * пустая без ярлыка — 32 к любой, с эссенцией без ярлыка — 32 к своей.
     */
    public static Map<String, Integer> jar(String stored, int amount, String label, int capacity) {
        if (amount >= capacity) return Map.of();
        if (label != null) return Map.of(label, LABELED_JAR);
        if (stored == null || amount <= 0) return Map.of(ANY, JAR);
        return Map.of(stored, JAR);
    }

    /** Матрица во время ритуала: 64 к каждой недостающей эссенции. */
    public static Map<String, Integer> altar(Collection<String> needed) {
        Map<String, Integer> out = new TreeMap<>();
        for (String e : needed) out.put(e, ALTAR);
        return out;
    }

    /**
     * Насос (правка v1.1: направленный): тяга со стороны входа = тяга выхода − 1 + 32, не больше 128.
     * Со стороны выхода и с боков насос не тянет — иначе тяга шла бы по кругу и эссенция застревала в насосе.
     */
    public static Map<String, Integer> boost(Map<String, Integer> front) {
        Map<String, Integer> out = new TreeMap<>();
        for (var e : front.entrySet()) {
            if (e.getValue() > 0) out.put(e.getKey(), Math.min(MAX, e.getValue() - 1 + PUMP));
        }
        return out;
    }

    /** Фильтрующая трубка: тянет и пропускает только свою эссенцию. */
    public static Map<String, Integer> filtered(Map<String, Integer> suction, String filter) {
        int v = of(suction, filter);
        return v > 0 ? Map.of(filter, v) : Map.of();
    }

    /**
     * Кому отдать: индекс соседа с наибольшей тягой, строго большей своей; −1 — некому.
     * При равенстве — первый по порядку (порядок сторон фиксирован).
     */
    public static int pushTarget(int own, int[] neighbors) {
        int best = -1, bestValue = own;
        for (int i = 0; i < neighbors.length; i++) {
            if (neighbors[i] > bestValue) {
                bestValue = neighbors[i];
                best = i;
            }
        }
        return best;
    }

    /** Можно ли взять у источника: своя тяга к эссенции строго больше его тяги. */
    public static boolean canPull(int own, int source) {
        return own > 0 && own > source;
    }
}
