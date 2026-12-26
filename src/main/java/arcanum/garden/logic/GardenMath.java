package arcanum.garden.logic;

import arcanum.essence.logic.EssenceTree;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Расчёты магического сада (п. 4.143) без Minecraft: рост, урожай, скрещивание, сорта. */
public final class GardenMath {
    private GardenMath() {}

    /** Стадии: росток, листья, бутон, цветок. После сбора куст возвращается к листьям. */
    public static final int RIPE = 3, AFTER = 1;
    /** Сорта: обычный, пышный, дивный. */
    public static final int BEST = 3;
    /** Света для роста; в теплице не нужен. */
    public static final int LIGHT = 8;

    // ---------- Рост ----------

    /** Шанс подняться на стадию за случайный такт (он приходит в среднем раз в 68 секунд). Старшие эссенции растут дольше. */
    public static double growth(int tier, boolean greenhouse, boolean storm) {
        return Math.min(1, 0.42 / (1 + 0.3 * (Math.max(1, tier) - 1)) * (greenhouse ? 2 : 1) * (storm ? 1.5 : 1));
    }

    /** Сколько эфира чанка стоит одна стадия. */
    public static float cost(int tier, boolean greenhouse) {
        return 1.5f * Math.max(1, tier) * (greenhouse ? 0.6f : 1f);
    }

    /** Кристаллов с одного цветка: обычный 1, пышный 1–2, дивный 2–3. */
    public static int harvest(int quality, double roll) {
        return switch (quality) {
            case 1 -> 1;
            case 2 -> roll < 0.5 ? 2 : 1;
            default -> roll < 0.35 ? 3 : 2;
        };
    }

    // ---------- Скрещивание ----------

    /** Шанс, что за случайный такт раскрывшийся цветок опылится сам; пчёлы и мотыльки рядом помогают. */
    public static double pollination(boolean pollinators, boolean greenhouse) {
        return 0.12 * (pollinators ? 2 : 1) * (greenhouse ? 1.5 : 1);
    }

    /** Эфир за скрещивание: кистью и само. */
    public static final float BRUSH_COST = 6, WILD_COST = 3;

    public record Child(String essence, int quality) {}

    /** Дитя двух эссенций: та, чьи родители — ровно эти две; null — такой нет. */
    public static String child(EssenceTree tree, String a, String b) {
        for (String id : tree.ids()) {
            List<String> p = tree.parents(id);
            if (p.size() == 2 && (p.get(0).equals(a) && p.get(1).equals(b) || p.get(0).equals(b) && p.get(1).equals(a))) return id;
        }
        return null;
    }

    /** Шанс, что выйдет новая эссенция, а не копия родителя: 40 % и ещё по 10 % за каждый лишний сорт. */
    public static double novelty(int qa, int qb) {
        return Math.min(0.8, 0.4 + 0.1 * (qa + qb - 2));
    }

    /**
     * Что вырастет между двумя цветками. Одинаковые дают такой же, и сорт может стать лучше; родители составной — её саму или
     * копию одного из них; чужие друг другу не дают ничего (null). roll — что именно, luck — какой сорт; оба 0…1.
     */
    public static Child cross(EssenceTree tree, String a, int qa, String b, int qb, double roll, double luck) {
        int low = Math.min(qa, qb), high = Math.max(qa, qb);
        if (a.equals(b)) {
            if (low == high) return new Child(a, luck < 0.5 ? Math.min(BEST, high + 1) : high);
            return new Child(a, luck < 0.5 ? high : low);
        }
        String c = child(tree, a, b);
        if (c == null) return null;
        double p = novelty(qa, qb);
        if (roll < p) return new Child(c, luck < 0.5 ? low : Math.max(1, low - 1));
        return roll < p + (1 - p) / 2 ? new Child(a, qa) : new Child(b, qb);
    }

    // ---------- Вид ----------

    /** Первичные эссенции по порядку форм цветка: капля, шип, язык пламени, звезда, розетка, перо. */
    public static final List<String> FORMS = List.of("arcanum:aqua", "arcanum:chaos", "arcanum:ignis", "arcanum:ordo", "arcanum:terra", "arcanum:ventus");

    /** Кто какой формы: у каждой 6–8 эссенций, иначе по составу вышло бы двенадцать розеток и три капли. */
    private static final Map<String, Integer> SHAPES = shapes(
            "aqua gelum venenum vapor vita tempestas",
            "chaos corruptio larva mors telum umbra alienum",
            "ignis cinis magia potentia fames avaritia lux",
            "ordo machina metallum tutela vitrum tempus faber",
            "terra herba saxum pulvis esca bestia homo",
            "ventus motus vacuum iter anima pannus mens sensus");

    private static Map<String, Integer> shapes(String... rows) {
        Map<String, Integer> out = new HashMap<>();
        for (int i = 0; i < rows.length; i++) for (String id : rows[i].split(" ")) out.put("arcanum:" + id, i);
        return Map.copyOf(out);
    }

    public static boolean shaped(String essence) {
        return SHAPES.containsKey(essence);
    }

    /** Форма цветка; у эссенций из чужих наборов данных — по первичной, которой в составе больше всего. */
    public static int form(EssenceTree tree, String essence) {
        Integer known = SHAPES.get(essence);
        if (known != null) return known;
        double[] w = new double[FORMS.size()];
        weigh(tree, essence, 1, w, 0);
        int best = 0;
        for (int i = 1; i < w.length; i++) if (w[i] > w[best] + 1e-9) best = i;
        return best;
    }

    private static void weigh(EssenceTree tree, String id, double share, double[] w, int depth) {
        List<String> p = tree.parents(id);
        if (p.isEmpty() || depth > 12) {
            int i = FORMS.indexOf(id);
            if (i >= 0) w[i] += share;
            return;
        }
        weigh(tree, p.get(0), share * 0.55, w, depth + 1); // первый родитель чуть весомее: ничьих не бывает
        weigh(tree, p.get(1), share * 0.45, w, depth + 1);
    }
}
