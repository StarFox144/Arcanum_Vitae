package arcanum.essence.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Автоматический расчёт состава предметов по рецептам (раздел 3.5 плана).
 * E(item) = floor(loss * sum(E(ingredient)) / count), выбирается рецепт с минимальной суммой.
 * Чистая логика без классов Minecraft: ключ предмета — любой тип K.
 */
public final class AutoCalc {
    private AutoCalc() {}

    /** Рецепт: результат, количество, и для каждого слота — список взаимозаменяемых предметов. */
    public record Rec<K>(K result, int count, List<List<K>> ingredients) {}

    public record Params(double loss, int maxKinds, int maxAmount, int strictPasses, int lenientPasses) {
        public static final Params DEFAULT = new Params(0.75, 6, 64, 16, 8);
    }

    public static int total(Map<String, Integer> m) {
        int s = 0;
        for (int v : m.values()) s += v;
        return s;
    }

    /**
     * @param manual    вручную назначенные составы (не пересчитываются)
     * @param recipes   все рецепты
     * @param remainder предмет-контейнер, который возвращается после крафта (ведро), либо null
     * @return составы только для автоматически рассчитанных предметов
     */
    public static <K> Map<K, Map<String, Integer>> compute(Map<K, Map<String, Integer>> manual, List<Rec<K>> recipes,
                                                          Function<K, K> remainder, Params params) {
        Map<K, Map<String, Integer>> known = new HashMap<>(manual);
        Map<K, List<Rec<K>>> byResult = new LinkedHashMap<>();
        for (Rec<K> r : recipes) {
            if (r.count() <= 0 || manual.containsKey(r.result())) continue;
            byResult.computeIfAbsent(r.result(), k -> new ArrayList<>()).add(r);
        }
        // Строгие проходы: рецепт считается, только если известен состав каждого ингредиента.
        // Так предмет не получит заниженный состав из-за того, что ингредиент ещё не посчитан.
        runPasses(known, byResult, remainder, params, params.strictPasses(), true);
        // Мягкие проходы: ингредиенты без состава считаются пустыми. Результат может быть
        // только занижен, поэтому эксплойтов это не создаёт.
        runPasses(known, byResult, remainder, params, params.lenientPasses(), false);

        Map<K, Map<String, Integer>> auto = new HashMap<>();
        for (K k : byResult.keySet()) {
            Map<String, Integer> v = known.get(k);
            if (v != null && !v.isEmpty()) auto.put(k, v);
        }
        return auto;
    }

    /**
     * Тег-бонус (PLAN v1.1, п. 3.3): «смысловые» эссенции поверх рассчитанного состава —
     * меч получает Оружие, броня Защиту. Суммы ограничены maxAmount; если видов больше maxKinds,
     * отбрасываются мельчайшие эссенции базы, а эссенции бонуса остаются всегда.
     */
    public static Map<String, Integer> applyBonus(Map<String, Integer> base, Map<String, Integer> bonus, Params params) {
        Map<String, Integer> merged = new HashMap<>(base);
        bonus.forEach((k, v) -> { if (v > 0) merged.merge(k, v, Integer::sum); });
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(merged.entrySet());
        entries.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(e -> bonus.getOrDefault(e.getKey(), 0) > 0 ? 0 : 1)
                .thenComparing(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed())
                .thenComparing(Map.Entry::getKey));
        List<Map.Entry<String, Integer>> kept = new ArrayList<>(entries.subList(0, Math.min(entries.size(), params.maxKinds())));
        // Порядок вывода — как у compute: по убыванию количества.
        kept.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey));
        Map<String, Integer> out = new LinkedHashMap<>();
        for (var e : kept) out.put(e.getKey(), Math.min(e.getValue(), params.maxAmount()));
        return out;
    }

    private static <K> void runPasses(Map<K, Map<String, Integer>> known, Map<K, List<Rec<K>>> byResult,
                                      Function<K, K> remainder, Params params, int passes, boolean strict) {
        for (int pass = 0; pass < passes; pass++) {
            boolean changed = false;
            for (var e : byResult.entrySet()) {
                Map<String, Integer> old = known.get(e.getKey());
                if (!strict && old != null) continue; // мягкий режим только заполняет пробелы
                Map<String, Integer> best = null;
                int bestSum = Integer.MAX_VALUE;
                for (Rec<K> rec : e.getValue()) {
                    Map<String, Integer> candidate = evaluate(rec, known, remainder, params, strict);
                    if (candidate == null) continue;
                    int sum = total(candidate);
                    if (sum > 0 && sum < bestSum) {
                        best = candidate;
                        bestSum = sum;
                    }
                }
                if (best != null && (old == null || bestSum < total(old))) {
                    known.put(e.getKey(), best);
                    changed = true;
                }
            }
            if (!changed) break;
        }
    }

    private static <K> Map<String, Integer> evaluate(Rec<K> rec, Map<K, Map<String, Integer>> known,
                                                     Function<K, K> remainder, Params params, boolean strict) {
        Map<String, Integer> sum = new HashMap<>();
        boolean any = false;
        for (List<K> options : rec.ingredients()) {
            if (options.isEmpty()) continue;
            Map<String, Integer> cheapest = null;
            K cheapestKey = null;
            int cheapestSum = Integer.MAX_VALUE;
            for (K option : options) {
                if (option.equals(rec.result())) continue; // рецепт «из себя» ничего не говорит о составе
                Map<String, Integer> m = known.get(option);
                if (m == null) continue;
                int s = total(m);
                if (s < cheapestSum) {
                    cheapest = m;
                    cheapestKey = option;
                    cheapestSum = s;
                }
            }
            if (cheapest == null) {
                if (strict) return null;
                continue;
            }
            any = true;
            for (var en : cheapest.entrySet()) sum.merge(en.getKey(), en.getValue(), Integer::sum);
            // Возвращаемый контейнер (ведро из-под молока и т.п.) в состав результата не входит.
            K rem = remainder.apply(cheapestKey);
            Map<String, Integer> remComp = rem == null ? null : known.get(rem);
            if (remComp != null) {
                for (var en : remComp.entrySet()) sum.merge(en.getKey(), -en.getValue(), Integer::sum);
            }
        }
        if (!any) return null;

        List<Map.Entry<String, Integer>> scaled = new ArrayList<>();
        for (var en : sum.entrySet()) {
            int v = (int) Math.floor(params.loss() * en.getValue() / rec.count());
            if (v > 0) scaled.add(Map.entry(en.getKey(), Math.min(v, params.maxAmount())));
        }
        // Оставляем крупнейшие; при равенстве — по идентификатору, чтобы результат был детерминирован.
        scaled.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                .thenComparing(Map.Entry::getKey));
        Map<String, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < scaled.size() && i < params.maxKinds(); i++) {
            out.put(scaled.get(i).getKey(), scaled.get(i).getValue());
        }
        return out;
    }
}
