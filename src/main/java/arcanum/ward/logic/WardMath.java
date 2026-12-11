package arcanum.ward.logic;

/**
 * Защита от Скверны тира 2 (раздел 15 v1.0, решения п. 4.10 плана v1.1). Чистая математика без классов Minecraft.
 * <ul>
 *   <li>Тотем-поглотитель: 0.5 Скверны в секунду со всей площади 3×3 чанка (радиус 1 чанк), запас 500.
 *       Полный тотем 5 минут предупреждает, потом лопается — всё накопленное уходит в его чанк.</li>
 *   <li>Разрядка на алтаре: половина накопленного становится эссенцией Скверны, вторая половина сгорает в ритуале.</li>
 *   <li>Оберег чистоты: чанк с оберегом не принимает Скверну от соседей, своя копится и уходит как обычно.</li>
 * </ul>
 */
public final class WardMath {
    private WardMath() {}

    /** Сколько тотем поглощает за секунду со всей своей площади. */
    public static final double TOTEM_RATE = 0.5;
    /** Запас тотема. */
    public static final double TOTEM_CAPACITY = 500;
    /** Радиус площади тотема в чанках: 1 — сам чанк и восемь соседей. */
    public static final int TOTEM_RADIUS = 1;
    /** Сколько тиков полный тотем ждёт разрядки, прежде чем лопнуть (5 минут). */
    public static final int BURST_TICKS = 5 * 60 * 20;
    /** Доля накопленной Скверны, которая при разрядке становится эссенцией Скверны. */
    public static final double DISCHARGE_YIELD = 0.5;

    /**
     * Сколько забрать из каждого чанка площади: всего не больше {@code want} и не больше свободного места,
     * пропорционально Скверне чанков — сильнее чистится самый грязный, но чистые соседи не уходят в минус.
     *
     * @param corruption Скверна чанков площади
     * @param want       сколько тотем может взять за этот шаг
     * @param room       свободное место в тотеме
     */
    public static double[] absorb(double[] corruption, double want, double room) {
        double[] take = new double[corruption.length];
        double total = 0;
        for (double c : corruption) total += Math.max(0, c);
        double limit = Math.min(Math.max(0, want), Math.max(0, room));
        if (total <= 0 || limit <= 0) return take;
        double share = Math.min(1.0, limit / total);
        for (int i = 0; i < corruption.length; i++) take[i] = Math.max(0, corruption[i]) * share;
        return take;
    }

    /** Сколько тотем берёт за {@code seconds} секунд. */
    public static double perStep(double seconds) {
        return TOTEM_RATE * Math.max(0, seconds);
    }

    public static boolean full(double stored) {
        return stored >= TOTEM_CAPACITY - 1e-6;
    }

    /** Единиц эссенции Скверны при разрядке. */
    public static int dischargeYield(double stored) {
        return (int) Math.floor(Math.max(0, stored) * DISCHARGE_YIELD);
    }

    /** Сколько Скверны вернуть в чанк, если банки приняли не всё: невлезшая эссенция пересчитывается обратно. */
    public static double dischargeLeftover(int essenceLeft) {
        return Math.max(0, essenceLeft) / DISCHARGE_YIELD;
    }

    /**
     * Фильтр Оберега для обмена Скверной по ребру (A, B): {@code delta} — сколько приходит в A
     * (отрицательное — уходит в B). В чанк с оберегом Скверна не приходит; из него — уходит как обычно.
     */
    public static double warded(double delta, boolean aWarded, boolean bWarded) {
        if (delta > 0 && aWarded) return 0;
        if (delta < 0 && bWarded) return 0;
        return delta;
    }
}
