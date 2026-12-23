package arcanum.boss.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/** Числа боя с Королевой Улья (п. 4.125). Без классов игры — их проверяют модульные тесты. */
public final class HiveMath {
    private HiveMath() {}

    public static final float HEALTH = 240;
    public static final float SECOND = 0.6f, THIRD = 0.25f;
    /** Арена: радиус пола внутри стен; Королева держится ближе к середине. */
    public static final double ARENA = 15, ROAM = 11, HOVER = 1.3;
    /** Без игроков рядом столько тиков — бой начинается заново. */
    public static final int RESET_IDLE = 200;
    /** Теория за победу. */
    public static final int REWARD_THEORY = 15;

    /** Фаза по здоровью: 1, 2 (воск) или 3 (ярость). */
    public static int phase(float health, float max) {
        return health <= max * THIRD ? 3 : health <= max * SECOND ? 2 : 1;
    }

    // ---------- удары ----------
    public enum Move { JAB, VOLLEY, GLOBS, DIVE, SWARM, GALE, COMB, STORM }

    /** Пауза между ударами по фазам. */
    public static final int[] GAP = {34, 28, 20};
    public static final double JAB_REACH = 4.4;
    public static final float JAB_DAMAGE = 8;
    public static final int JAB_POISON = 80;
    public static final float STING_DAMAGE = 4;
    public static final double STING_SPEED = 1.15;
    public static final float FAN_STEP = 13;
    public static final int GLOBS = 3;
    public static final float GLOB_DAMAGE = 5;
    public static final double GLOB_SPLASH = 1.8;
    /** Пике: взлёт, прицел с меткой на полу, падение. */
    public static final int DIVE_RISE = 18, DIVE_AIM = 12, DIVE_FALL = 6, DIVE_REST = 14;
    public static final double DIVE_HEIGHT = 7.5, DIVE_RADIUS = 2.3, DIVE_WAVE = 6.5, DIVE_WAVE_SPEED = 0.45;
    public static final float DIVE_DAMAGE = 12, DIVE_WAVE_DAMAGE = 5;
    public static final int SWARM_MAX = 6;
    /** Вихрь: крылья толкают от середины, пока игрок не за столбом. */
    public static final int GALE_FROM = 12, GALE_TO = 56;
    public static final double GALE_PUSH = 0.105, GALE_RANGE = 17;
    /** Танец сот: сколько тиков ячейка горит, прежде чем ударит. */
    public static final int COMB_WARN = 40, COMB_SECOND = 26;
    public static final double COMB_CELL = 2.7;
    public static final float COMB_DAMAGE = 9;
    /** Буря роя: кольцо пчёл сжимается от стен к Королеве, потом она бьёт в середину. */
    public static final int STORM_WARN = 20, STORM_TICKS = 72, STORM_BITE = 10;
    public static final double STORM_OUT = 15.5, STORM_IN = 4.2;
    public static final float STORM_DAMAGE = 3;

    /** Сколько пике подряд. */
    public static int dives(int phase) {
        return Math.max(1, Math.min(3, phase));
    }

    /** Сколько жал в одном веере (вееров три). */
    public static int stings(int phase) {
        return phase >= 2 ? 5 : 3;
    }

    /** Сколько стражей призвать, если живых уже {@code alive}. */
    public static int swarm(int phase, int alive) {
        return Math.max(0, Math.min(2 + phase, SWARM_MAX - alive));
    }

    /** Где кольцо бури на тике {@code age} (от начала предупреждения); снаружи — больно. */
    public static double stormRadius(int age) {
        double k = Math.max(0, Math.min(1, (age - STORM_WARN) / (double) (STORM_TICKS - STORM_WARN)));
        return STORM_OUT + (STORM_IN - STORM_OUT) * k * k * (3 - 2 * k);
    }

    /**
     * Следующий удар: из доступных в этой фазе, не тот же самый подряд; {@code near} — цель рядом (тогда чаще укол),
     * {@code alive} — сколько стражей живо, {@code roll} — случайное число [0, n).
     */
    public static Move next(int phase, Move last, boolean near, int alive, IntUnaryOperator roll) {
        int[] w = new int[Move.values().length];
        w[Move.JAB.ordinal()] = near ? 7 : 2;
        w[Move.VOLLEY.ordinal()] = near ? 2 : 5;
        w[Move.GLOBS.ordinal()] = 3;
        w[Move.DIVE.ordinal()] = 4;
        w[Move.SWARM.ordinal()] = alive >= 3 ? 0 : 3;
        w[Move.GALE.ordinal()] = 2;
        w[Move.COMB.ordinal()] = phase >= 2 ? 5 : 2;
        w[Move.STORM.ordinal()] = phase >= 3 ? 4 : 0;
        if (last != null) w[last.ordinal()] = 0;
        int sum = 0;
        for (int v : w) sum += v;
        int r = roll.applyAsInt(sum);
        for (Move m : Move.values()) {
            r -= w[m.ordinal()];
            if (r < 0) return m;
        }
        return Move.VOLLEY;
    }

    // ---------- восковой покров ----------
    /** Урон по покрову, сколько тиков дыма его плавит, когда нарастает снова, оглушение и урон по оглушённой. */
    public static final float SHELL_FACTOR = 0.25f, STAGGER_FACTOR = 1.5f;
    public static final int SHELL_MELT = 40, SHELL_REGROW = 600, STAGGER = 80;
    /** Дымарь: радиус дыма, сколько дымит и сколько потом остывает. */
    public static final double SMOKE_RADIUS = 3.4;
    public static final int SMOKE_TICKS = 200, ASH_TICKS = 500;

    // ---------- пол из сот ----------
    /** Номер ячейки (осевые координаты q, r) под точкой; ячейка — шестиугольник остриём к северу. */
    public static int[] cell(double x, double z) {
        double q = (Math.sqrt(3) / 3 * x - z / 3) / COMB_CELL, r = 2.0 / 3 * z / COMB_CELL;
        double y = -q - r;
        int rq = (int) Math.round(q), rr = (int) Math.round(r), ry = (int) Math.round(y);
        double dq = Math.abs(rq - q), dr = Math.abs(rr - r), dy = Math.abs(ry - y);
        if (dq > dy && dq > dr) rq = -ry - rr;
        else if (dr >= dy) rr = -rq - ry;
        return new int[]{rq, rr};
    }

    /** Середина ячейки. */
    public static double[] centre(int q, int r) {
        return new double[]{COMB_CELL * Math.sqrt(3) * (q + r / 2.0), COMB_CELL * 1.5 * r};
    }

    /** Все ячейки, чья середина на арене. */
    public static List<int[]> cells(double radius) {
        List<int[]> out = new ArrayList<>();
        int n = (int) Math.ceil(radius / COMB_CELL) + 1;
        for (int r = -n; r <= n; r++) for (int q = -2 * n; q <= 2 * n; q++) {
            double[] c = centre(q, r);
            if (Math.hypot(c[0], c[1]) <= radius) out.add(new int[]{q, r});
        }
        return out;
    }

    /**
     * Какая из трёх «красок» у ячейки: соседи всегда разных цветов, поэтому, пока горят один или два цвета, рядом с
     * каждой горящей есть безопасная.
     */
    public static int tint(int q, int r) {
        return Math.floorMod(q - r, 3);
    }

    /** Горит ли ячейка в волне: первая — две краски из трёх, вторая — та, что была безопасной. */
    public static boolean burns(int q, int r, int safe, int wave) {
        return (tint(q, r) == safe) == (wave == 1);
    }

    // ---------- раскладка веера ----------
    /** Отклонения жал веера от цели (градусы): нечётное число — среднее летит точно. */
    public static float[] fan(int count) {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) out[i] = (i - (count - 1) / 2f) * FAN_STEP;
        return out;
    }

    /** Закрывает ли столб (круг радиуса {@code r} в точке p) отрезок от Королевы (0, 0) до цели t: за ним вихрь не достаёт. */
    public static boolean shelters(double px, double pz, double tx, double tz, double r) {
        double len = tx * tx + tz * tz;
        if (len < 1e-6) return false;
        double k = (px * tx + pz * tz) / len;
        return k > 0 && k < 1 && Math.hypot(px - tx * k, pz - tz * k) <= r;
    }
}
