package arcanum.gate.logic;

/** Счёт Врат (п. 4.124) без классов игры: цена перехода, ход открытия, форма проёма, поворот выходящего. */
public final class GateMath {
    private GateMath() {}

    /** Сколько троп держат одни врата: по руне на каждый боковой камень свода. */
    public static final int LINKS = 6;
    public static final float CAPACITY = 120f, MAX_COST = 80f;
    /** Как врата копят эфир сами: из чанка раз в секунду (пока в нём больше доли базы) и рядом с проснувшимся сердцем башни. */
    public static final float TRICKLE = 0.25f, TOWER = 0.5f, SPARE = 0.35f;
    /** Такты: руны загораются, проход стоит открытым, завеса гаснет, камни собираются в арку. */
    public static final int OPENING = 34, OPEN = 240, CLOSING = 14, ASSEMBLE = 70;
    /** Слитков, чтобы поднять упавшие камни разрушенных врат. */
    public static final int REPAIR = 4;
    /** Проём в пикселях: полуширина (она же радиус свода), высота прямой части, порог. */
    public static final double HALF = 24, SPRING = 40, SILL = 3;

    /** Цена перехода: в своём мире растёт с корнем расстояния, в чужой — отдельная плата за границу миров. */
    public static float cost(double distance, boolean sameWorld) {
        double d = Math.sqrt(Math.max(0, distance));
        return (float) Math.min(MAX_COST, Math.round(sameWorld ? 6 + 0.6 * d : 30 + 0.2 * d));
    }

    /** Сколько взять из посоха: сколько влезет, но не крохи. */
    public static float pour(float staff, float stored) {
        float take = Math.min(staff, CAPACITY - stored);
        return take < 0.5f ? 0f : take;
    }

    /** Точка (px от середины порога) внутри проёма: прямые бока и полукруглый свод, m — запас внутрь. */
    public static boolean inside(double x, double y, double m) {
        double r = HALF - m;
        if (y < SILL + m || Math.abs(x) > r) return false;
        return y <= SPRING || x * x + (y - SPRING) * (y - SPRING) <= r * r;
    }

    /** До края проёма от его середины (0, cy) по направлению угла a — для завесы, растущей из середины. */
    public static double reach(double a, double cy) {
        double lo = 0, hi = 2 * SPRING;
        for (int i = 0; i < 22; i++) {
            double m = (lo + hi) / 2;
            if (inside(Math.cos(a) * m, cy + Math.sin(a) * m, 0)) lo = m;
            else hi = m;
        }
        return lo;
    }

    /** Поворот вышедшего: каким боком вошёл, таким и выходит — всегда лицом наружу от вторых врат. */
    public static float exitYaw(float yaw, float fromFacing, float toFacing, boolean throughFront) {
        float in = throughFront ? fromFacing + 180 : fromFacing;
        return wrap(yaw - in + toFacing);
    }

    public static float wrap(float deg) {
        float d = deg % 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** Полёт камня i из n при сборке: 0 — лежит, 1 — на месте; камни встают один за другим снизу вверх, с лёгким недолётом. */
    public static float stone(float t, int i, int n) {
        float start = 0.72f * i / Math.max(1, n), k = (t - start) / 0.28f;
        if (k <= 0) return 0;
        if (k >= 1) return 1;
        float u = 1 - k;
        return 1 - u * u * u + 0.12f * (float) Math.sin(Math.PI * k) * u;
    }
}
