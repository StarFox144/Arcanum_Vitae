package arcanum.tower.logic;

/**
 * Расчёты Башни мага (п. 4.123) без Minecraft: силуэт (радиус стен по высоте, кровля-«шляпа» с загнутым кончиком),
 * лестница с площадками на каждом этаже, сглаживание склона вокруг террасы и зарядка от проснувшегося сердца.
 */
public final class TowerMath {
    private TowerMath() {}

    /** Полы: зал, библиотека, лаборатория, кабинет, комната сердца; карниз — на EAVE. */
    public static final int HALL = 0, LIBRARY = 6, LAB = 12, STUDY = 18, HEART = 24, EAVE = 30, STOREY = 6;
    public static final int[] FLOORS = {LIBRARY, LAB, STUDY, HEART};
    /** Середина лестничной башенки по x и её радиус. */
    public static final int TURRET_X = 8;
    public static final double TURRET_R = 2.4;

    /** Радиус стен на высоте y: зал и комната сердца шире ствола. */
    public static double wallRadius(int y) {
        return y < LIBRARY || y >= HEART ? 7 : 6;
    }

    /** Кровля-«шляпа»: радиусы слоёв снизу вверх — широкие поля, крутая тулья, тонкий кончик. */
    public static final double[] HAT = {8.6, 7.7, 6.9, 6.2, 5.6, 5.1, 4.6, 4.2, 3.8, 3.4, 3.0, 2.7, 2.4, 2.1, 1.8, 1.5, 1.2, 0.9, 0.6};
    public static final double[] TURRET_HAT = {3.5, 2.8, 2.2, 1.7, 1.2, 0.7};
    public static final double[] ORIEL_HAT = {3.3, 2.6, 1.9, 1.2, 0.7};

    /** Насколько слой i кровли сдвинут вбок: кончик шляпы загнут. */
    public static int hatShift(int i) {
        return i < 11 ? 0 : i < 16 ? 1 : 2;
    }

    /**
     * Клетка слоя кровли: 0 — снаружи, 1 — ступень ската, 2 — сплошной блок под следующим слоем, 3 — пустота внутри.
     * d — расстояние до середины своего слоя, up — до середины следующего (его радиус upR; у верхнего слоя 0).
     */
    public static int hatCell(double d, double r, double up, double upR) {
        if (d > r + 0.35) return 0;
        if (up > upR + 0.35) return 1;
        return d > r - 1.25 || up > upR - 1.25 ? 2 : 3;
    }

    /**
     * Лестница башенки: 8 клеток круга на этаж — 6 ступеней и площадка в 2 клетки у двери. Для клетки i (0..7) —
     * высота блока над полом этажа (1..6 — ступень, 6 — и площадка следующего этажа).
     */
    public static int stairRise(int i) {
        return Math.min(6, i + 1);
    }

    public static boolean landing(int i) {
        return i >= 6;
    }

    /** Терраса: до TERRACE — ровно, дальше до EDGE земля плавно возвращается к своей высоте. */
    public static final double TERRACE = 12.4, EDGE = 17.4;

    /** Высота земли вокруг башни: ground — своя (относительно пола), d — расстояние до середины. */
    public static int terrace(int ground, double d) {
        if (d <= TERRACE) return 0;
        if (d >= EDGE) return ground;
        double t = (d - TERRACE) / (EDGE - TERRACE);
        return (int) Math.round(ground * t * t * (3 - 2 * t));
    }

    /** Сколько осколков нужно сердцу: по одному каждой первичной стихии. */
    public static final int SHARDS = 6;
    public static final float WAKE_ETHER = 40f;
    /** Радиус покровительства проснувшегося сердца и зарядка посохов в нём, эфир в секунду. */
    public static final int REACH = 32;
    public static final float CHARGE = 0.5f;
    /** Пробуждение: такт, на котором загорается слой ламп y (от земли вверх), и общая длина. */
    public static final int WAKE_TICKS = 120;

    /** Какой слой ламп зажигать на такте t пробуждения: снизу вверх от −below до above; −∞ — ещё рано. */
    public static int wakeLayer(int t, int below, int above) {
        double k = Math.min(1, Math.max(0, (t - 20) / (double) (WAKE_TICKS - 40)));
        return t < 20 ? Integer.MIN_VALUE : (int) Math.floor(-below + (below + above) * k);
    }

    /** Сколько эфира взять из посоха, если уже влито poured: не больше остатка и целыми каплями от 1. */
    public static float pour(float ether, float poured) {
        float take = Math.min(ether, WAKE_ETHER - poured);
        return take < 1f && take < WAKE_ETHER - poured ? 0f : Math.max(0f, take);
    }

    /** Все ли шесть бит осколков собраны. */
    public static boolean complete(int mask) {
        return (mask & 0x3F) == 0x3F;
    }
}
