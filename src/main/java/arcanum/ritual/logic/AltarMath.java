package arcanum.ritual.logic;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Формулы Ритуального алтаря (раздел 11) без классов Minecraft — их проверяет {@code AltarTest}.
 * S = 10 + Sсим + Sстаб − Sрецепт − Sскверна; шанс сбоя в секунду P = clamp(0.25 − S · 0.025, 0, 0.25).
 */
public final class AltarMath {
    private AltarMath() {}

    public static final double BASE = 10;
    public static final double PAIR_BONUS = 2;
    public static final double UNPAIRED_PENALTY = 3;
    public static final double STABILIZER_MAX = 12;
    public static final double CORRUPTION_DIVISOR = 20;

    /** Стоимость запуска посохом (11.2), до скидки навершия. */
    public static final float ACTIVATION_ETHER = 25f;
    /** Матрица — на 2 блока выше центрального пьедестала. */
    public static final int MATRIX_HEIGHT = 2;
    /** Внешние пьедесталы: на высоте центрального, в 2–5 блоках от него (поле 11×11). */
    public static final int PEDESTAL_MIN = 2;
    public static final int PEDESTAL_MAX = 5;
    /** Откуда матрица тянет эссенции (банки и т. п.). */
    public static final int DRAW_RADIUS = 12;
    /** Сколько единиц одной эссенции берётся из одного источника за шаг (раз в 10 тиков). */
    public static final int DRAW_PER_STEP = 4;
    /** Сколько ритуал ждёт вернувшегося компонента или недостающих эссенций (11.4: «таймаут 30 сек»). */
    public static final int WAIT_TIMEOUT_TICKS = 30 * 20;

    /** Длительность: 5 сек + 1 сек за каждые 4 единицы эссенций рецепта (11.2), в тиках. */
    public static int durationTicks(int essenceUnits) {
        return (5 + Math.max(0, essenceUnits) / 4) * 20;
    }

    /**
     * Вклад расстановки внешних пьедесталов: +2 за пару, симметричную относительно центра (dx, dz) ↔ (−dx, −dz),
     * −3 за пьедестал без пары.
     */
    public static double symmetry(List<int[]> offsets) {
        Set<Long> all = new HashSet<>();
        for (int[] o : offsets) all.add(key(o[0], 0, o[1]));
        int paired = 0, unpaired = 0;
        for (int[] o : offsets) {
            if (all.contains(key(-o[0], 0, -o[1]))) paired++;
            else unpaired++;
        }
        return paired / 2 * PAIR_BONUS - unpaired * UNPAIRED_PENALTY;
    }

    /**
     * Стабилизаторы: учитываются только те, у которых есть зеркальный стабилизатор той же силы в (−dx, dy, −dz).
     * Каждый элемент — {dx, dy, dz, сила × 2} (сила в половинках: свеча — 1, череп — 2, кристалл Порядка — 4).
     */
    public static double stabilizers(List<int[]> placed) {
        Set<Long> all = new HashSet<>();
        for (int[] s : placed) all.add(key(s[0], s[1], s[2]) * 31 + s[3]);
        double sum = 0;
        for (int[] s : placed) {
            if (all.contains(key(-s[0], s[1], -s[2]) * 31 + s[3])) sum += s[3] / 2.0;
        }
        return Math.min(STABILIZER_MAX, sum);
    }

    public static double stability(double symmetry, double stabilizers, int difficulty, double corruption) {
        return BASE + symmetry + stabilizers - difficulty - corruption / CORRUPTION_DIVISOR;
    }

    /** Шанс сбоя за секунду; при S ≥ 10 сбоев нет. */
    public static double failChance(double s) {
        return Math.max(0, Math.min(0.25, 0.25 - s * 0.025));
    }

    /** События сбоя (11.4) и их веса. «Катастрофа» возможна только при S &lt; −5. */
    public enum Failure {
        SCATTER(30), BURST(25), STRIKE(15), VISION(10), SUMMON(10), DEVOUR(7), CATASTROPHE(3);

        public final int weight;

        Failure(int weight) {
            this.weight = weight;
        }

        public static boolean allowed(Failure f, double s) {
            return f != CATASTROPHE || s < -5;
        }

        /** Взвешенный выбор по {@code roll} из [0, 1). */
        public static Failure pick(double roll, double s) {
            int total = 0;
            for (Failure f : values()) if (allowed(f, s)) total += f.weight;
            double target = roll * total;
            for (Failure f : values()) {
                if (!allowed(f, s)) continue;
                target -= f.weight;
                if (target < 0) return f;
            }
            return BURST;
        }
    }

    /** «Выброс Скверны»: +10…30 в чанк. */
    public static double burst(double roll) {
        return 10 + 20 * roll;
    }

    /** «Удар»: 4–8 магического урона. */
    public static float strike(double roll) {
        return (float) (4 + 4 * roll);
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 64) << 16) | ((long) (y + 64) << 8) | (z + 64);
    }
}
