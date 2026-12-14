package arcanum.underside.logic;

/**
 * Формы декора Изнанки (п. 4.99) без классов Minecraft: профиль кристального шпиля, профиль парящего островка,
 * места, куда декор не ставится (там код строит арены боссов).
 */
public final class UndersideMath {
    private UndersideMath() {}

    /** Шпиль: высота 8–19 блоков, радиус у земли 1,6–2,8. */
    public static final int SPIRE_MIN_HEIGHT = 8, SPIRE_EXTRA_HEIGHT = 12;
    public static final double SPIRE_MIN_RADIUS = 1.6, SPIRE_EXTRA_RADIUS = 1.2;

    /**
     * Радиус шпиля на доле высоты t (0 — земля, 1 — макушка): плавно сужается к острию, у земли чуть расширен
     * (корень врастает в остров). Не меньше 0,45 — макушка всегда хотя бы в один блок.
     */
    public static double spireRadius(double base, double t) {
        t = Math.max(0, Math.min(1, t));
        double r = base * Math.pow(1 - t, 1.35);
        if (t < 0.15) r += base * 0.35 * (1 - t / 0.15);
        return Math.max(0.45, r);
    }

    /** Островок: радиус верха 2–4, глубина конуса вниз — радиус + 1…2. */
    public static final int ISLET_MIN_RADIUS = 2, ISLET_EXTRA_RADIUS = 3;

    /** Радиус слоя островка на глубине k (0 — верх) при радиусе верха r и глубине depth: перевёрнутый купол. */
    public static double isletRadius(double r, int k, int depth) {
        if (k <= 0) return r;
        if (k > depth) return 0;
        double t = k / (double) (depth + 1);
        return r * Math.pow(1 - t, 0.75);
    }

    /** Центры арен, которые код строит по требованию (Сердце, Чертог Матери, Собор Хора), и запас вокруг них. */
    private static final int[][] RESERVED = {{0, 0, 56}, {640, 640, 88}, {-640, 640, 88}};

    /** Нельзя ли ставить тут парящий декор (островки, шпили): рядом арена боссов. */
    public static boolean reserved(int x, int z) {
        for (int[] r : RESERVED) {
            long dx = x - r[0], dz = z - r[1];
            if (dx * dx + dz * dz <= (long) r[2] * r[2]) return true;
        }
        return false;
    }
}
