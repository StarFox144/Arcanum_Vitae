package arcanum.boss.logic;

/** Формы Великого улья (п. 4.125) без классов игры: купол-сапетка, корни-рёбра, окна-соты, столбы и дымари. */
public final class HiveShape {
    private HiveShape() {}

    /** Половина участка, глубина фундамента и высота над полом. */
    public static final int HALF = 23, BELOW = 6, ABOVE = 26;
    /** Купол: наружный радиус у пола, высота, толщина стены. */
    public static final double OUTER = 17.6, WALL = 2.1;
    public static final int TOP = 21;
    /** Око в своде и вход (к −z): полуширина и высота арки. */
    public static final double EYE = 3.4;
    public static final int GATE_HALF = 3, GATE_TOP = 6;
    public static final int PILLARS = 6, CENSERS = 4;
    public static final double PILLAR_AT = 12, CENSER_AT = 9;
    /** Боковые кладовые: угол от входа и радиус их куполов. */
    public static final double[] ROOMS = {Math.toRadians(118), Math.toRadians(-118)};
    public static final double ROOM_AT = 17.6, ROOM_R = 4.6;

    /** Наружный радиус купола на высоте y: внизу почти отвесный, сверху круглый; витки плетёнки выступают на полблока. */
    public static double outer(double y) {
        if (y > TOP) return 0;
        double k = Math.max(0, y) / TOP, r = OUTER * Math.pow(1 - Math.pow(k, 2.6), 0.55);
        return r + 0.55 * Math.abs(Math.sin(Math.PI * (y + 0.5) / 3));
    }

    /** Внутренний радиус: ровный, без витков. */
    public static double inner(double y) {
        double top = TOP - WALL;
        if (y > top) return 0;
        return (OUTER - WALL) * Math.pow(1 - Math.pow(Math.max(0, y) / top, 2.6), 0.55);
    }

    public enum Part { OUT, WALL, IN }

    public static Part part(int x, int y, int z) {
        double d = Math.hypot(x, z);
        if (d <= inner(y)) return Part.IN;
        return d <= outer(y) ? Part.WALL : Part.OUT;
    }

    /** Угол от входа (−z), по часовой, в (−π, π]. */
    public static double angle(double x, double z) {
        return Math.atan2(x, -z);
    }

    /** Арка входа: проём с округлым верхом. */
    public static boolean gate(int x, int y, int z) {
        if (z >= 0 || y < 0 || Math.abs(x) > GATE_HALF) return false;
        double k = x / (GATE_HALF + 0.6);
        return y < GATE_TOP * Math.sqrt(1 - k * k) + 0.5;
    }

    /** Столб i: середина (целые клетки); первый и последний стоят по сторонам от входа. */
    public static int[] pillar(int i) {
        double a = Math.PI * 2 * (i + 0.5) / PILLARS;
        return new int[]{(int) Math.round(Math.sin(a) * PILLAR_AT), (int) Math.round(-Math.cos(a) * PILLAR_AT)};
    }

    /** Дымарь i — по диагоналям между столбами и серединой. */
    public static int[] censer(int i) {
        double a = Math.PI * 2 * (i + 0.5) / CENSERS;
        return new int[]{(int) Math.round(Math.sin(a) * CENSER_AT), (int) Math.round(-Math.cos(a) * CENSER_AT)};
    }

    /** Окна-соты: {угол, высота, радиус}; вразнобой, над входом нет ни одного. */
    public static final double[][] WINDOWS = {
            {0.62, 9.5, 2.3}, {1.15, 6.0, 1.7}, {1.28, 11.8, 1.6}, {2.62, 8.5, 2.5}, {3.1, 12.6, 1.7},
            {-0.7, 11.0, 1.8}, {-1.12, 7.4, 2.4}, {-1.5, 12.8, 1.4}, {-2.72, 7.2, 1.8}, {-2.5, 12.2, 2.0}};

    /** 0 — не окно, 1 — восковая рамка, 2 — янтарь. Окно — шестиугольник остриём вверх. */
    public static int window(int x, int y, int z) {
        double a = angle(x, z);
        for (double[] w : WINDOWS) {
            double da = Math.atan2(Math.sin(a - w[0]), Math.cos(a - w[0]));
            double u = Math.abs(da * OUTER), v = Math.abs(y - w[1]);
            double h = Math.max(u, u * 0.5 + v * 0.866);
            if (h <= w[2] - 0.35) return 2;
            if (h <= w[2] + 0.65) return 1;
        }
        return 0;
    }

    /** Корни медового дерева, обнявшие купол: {угол у земли, увод вверху, фаза, высота}. */
    public static final double[][] ROOTS = {
            {0.42, 0.35, 0.4, 17}, {1.55, -0.3, 1.9, 15}, {2.45, 0.42, 3.3, 18}, {-3.0, -0.35, 0.9, 16}, {-1.62, 0.38, 2.6, 17}, {-0.55, -0.22, 4.1, 14}};

    /** Угол корня i на высоте y. */
    public static double root(int i, double y) {
        double[] r = ROOTS[i];
        return r[0] + r[1] * (y / r[3]) + 0.09 * Math.sin(y * 0.55 + r[2]);
    }

    /** Толщина корня: у земли толстый, к верхушке сходит на нет. */
    public static double girth(int i, double y) {
        return 1.75 - 1.05 * Math.max(0, y) / ROOTS[i][3];
    }

    /** Какой «краской» выложен пол: та же раскладка шестиугольников, что у «Танца сот» ({@link HiveMath#tint}); −1 — шов у края. */
    public static int floor(int x, int z) {
        int[] c = HiveMath.cell(x, z);
        return HiveMath.tint(c[0], c[1]);
    }
}
