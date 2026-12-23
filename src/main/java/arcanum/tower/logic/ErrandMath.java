package arcanum.tower.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Расчёты поручений арканиста (п. 4.123): ступени известности и выбор предложений без хранения в мире. */
public final class ErrandMath {
    private ErrandMath() {}

    /** Сколько поручений держать разом и сколько предлагает один арканист. */
    public static final int MAX_ACTIVE = 3, OFFERS = 3;
    /** С какой известности открываются товары второй и третьей ступени. */
    private static final int[] TIERS = {0, 2, 5};
    public static final int LAST_TIER = TIERS.length - 1;

    public static int tier(int renown) {
        int t = 0;
        while (t < LAST_TIER && renown >= TIERS[t + 1]) t++;
        return t;
    }

    /** Сколько ещё поручений до следующей ступени; 0 — ступень последняя. */
    public static int toNext(int renown) {
        int t = tier(renown);
        return t == LAST_TIER ? 0 : TIERS[t + 1] - renown;
    }

    /**
     * Какие n поручений предложит гость с этим зерном: чем больше вес, тем чаще; от состава списка зависит только место
     * новых записей, а порядок прежних не меняется — поэтому хранить выбор не нужно.
     */
    public static List<String> offers(long seed, Map<String, Integer> weights, int n) {
        record Key(String id, double at) {}
        List<Key> keys = new ArrayList<>();
        weights.forEach((id, w) -> {
            if (w > 0) keys.add(new Key(id, -Math.log(1 - hash01(seed, id)) / w));
        });
        keys.sort(Comparator.comparingDouble(Key::at).thenComparing(Key::id));
        return keys.stream().limit(n).map(Key::id).toList();
    }

    static double hash01(long seed, String id) {
        long h = seed;
        for (int i = 0; i < id.length(); i++) h = (h ^ id.charAt(i)) * 0x100000001B3L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return ((h ^ h >>> 31) >>> 11) * 0x1.0p-53;
    }
}
