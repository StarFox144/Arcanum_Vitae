package arcanum.underside.logic;

import arcanum.essence.logic.EssenceTree;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * «Эссенциальный замок» (18.4) — мини-Плетение в мире: три пьедестала, в крайние — кристаллы заданных эссенций A и C,
 * в средний — любой кристалл B, родственный обоим по правилу Плетения (один — родитель другого). A и C — эссенции
 * уровней 1–2 и не родственны между собой, так что без среднего звена цепь не замкнуть; хотя бы одно звено — не выше
 * уровня 3. Без классов Minecraft.
 */
public final class LockMath {
    private LockMath() {}

    public static final int MAX_END_TIER = 2;
    public static final int MAX_LINK_TIER = 3;

    /** Звенья B между a и c (без самих a и c), отсортированные. */
    public static List<String> links(EssenceTree tree, String a, String c) {
        List<String> out = new ArrayList<>();
        for (String b : sorted(tree)) {
            if (b.equals(a) || b.equals(c)) continue;
            if (tree.related(a, b) && tree.related(b, c)) out.add(b);
        }
        return out;
    }

    /** Концы цепи {A, C} по зерну замка; null, если дерево слишком мало. */
    public static String[] chain(EssenceTree tree, long seed) {
        List<String> ends = new ArrayList<>();
        for (String id : sorted(tree)) {
            int t = tree.tier(id);
            if (t >= 1 && t <= MAX_END_TIER) ends.add(id);
        }
        List<String[]> pairs = new ArrayList<>();
        for (String a : ends) {
            for (String c : ends) {
                if (a.equals(c) || tree.related(a, c)) continue;
                boolean ok = false;
                for (String b : links(tree, a, c)) ok |= tree.tier(b) <= MAX_LINK_TIER;
                if (ok) pairs.add(new String[]{a, c});
            }
        }
        if (pairs.isEmpty()) return null;
        return pairs.get(new Random(seed).nextInt(pairs.size()));
    }

    /** Замкнута ли цепь: крайние — требуемые, средний родствен обоим и не совпадает с ними. */
    public static boolean solved(EssenceTree tree, String[] required, String a, String b, String c) {
        if (required == null || a == null || b == null || c == null) return false;
        return a.equals(required[0]) && c.equals(required[1]) && !b.equals(a) && !b.equals(c)
                && tree.related(a, b) && tree.related(b, c);
    }

    private static List<String> sorted(EssenceTree tree) {
        List<String> ids = new ArrayList<>(tree.ids());
        ids.sort(String::compareTo);
        return ids;
    }
}
