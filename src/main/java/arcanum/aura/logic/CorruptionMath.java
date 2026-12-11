package arcanum.aura.logic;

/**
 * Формулы Скверны (раздел 13 плана v1.0 с правкой п. 2.9 v1.1). Чистая математика без классов Minecraft.
 * «База» здесь — эффективная база чанка (с бонусом узла), та же, что в регенерации эфира.
 */
public final class CorruptionMath {
    private CorruptionMath() {}

    /** Стадии по r = Скверна / база (таблица 13.2). */
    public enum Stage {
        CLEAN(0.0), SPOTS(0.1), POLLUTED(0.3), ROT(0.6), BREACH(1.0);

        public final double from;

        Stage(double from) {
            this.from = from;
        }

        public boolean atLeast(Stage other) {
            return ordinal() >= other.ordinal();
        }
    }

    public static double ratio(double corruption, double capacity) {
        return capacity <= 0 ? 0 : Math.max(0, corruption) / capacity;
    }

    public static Stage stage(double corruption, double capacity) {
        double r = ratio(corruption, capacity);
        Stage result = Stage.CLEAN;
        for (Stage s : Stage.values()) if (r >= s.from) result = s;
        return result;
    }

    // ---------- Распространение между чанками (13.3) ----------

    /** Коэффициент диффузии Скверны за цикл — в пять раз медленнее эфира. */
    public static final double SPREAD = 0.01;
    /** Скверна течёт только из чанка, где r выше этого порога. */
    public static final double SPREAD_MIN_RATIO = 0.3;

    /**
     * Обмен Скверной по ребру (A, B): сколько приходит в A (отрицательное — уходит из A в B).
     * Течёт только от большего к меньшему и только если у источника r &gt; 0.3. Сумма сохраняется.
     */
    public static double spread(double cA, double capA, double cB, double capB, double cycles) {
        double k = SPREAD * Math.min(Math.max(cycles, 0), AuraMath.MAX_EXCHANGE_CYCLES);
        if (cA > cB && ratio(cA, capA) > SPREAD_MIN_RATIO) return -(cA - cB) * k;
        if (cB > cA && ratio(cB, capB) > SPREAD_MIN_RATIO) return (cB - cA) * k;
        return 0;
    }

    // ---------- Порченые блоки и очищение (13.3, 15, п. 2.9 v1.1) ----------

    /** Случайный тик при randomTickSpeed = 3 приходится на блок в среднем раз в 4096 / 3 тиков (≈ 68 сек). */
    public static final double RANDOM_TICK_SECONDS = 4096.0 / 3 / 20;
    /** Порченый блок за срабатывание случайного тика (п. 2.9 v1.1: ≈ 0.007 в секунду). */
    public static final double BLOCK_PER_RANDOM_TICK = 0.5;
    /** Потолок вклада порченых блоков в Скверну одного чанка, в секунду. */
    public static final double BLOCK_CAP_PER_SECOND = 0.5;
    /** Шанс, что порченый блок заразит соседний блок того же типа при стадии «Порча» (13.3). */
    public static final double BLOCK_SPREAD_CHANCE = 0.05;
    /** Цветок Чистоты поглощает 0.02 Скверны в секунду (раздел 15). */
    public static final double FLOWER_PER_SECOND = 0.02;

    /** Сколько убирает цветок за одно срабатывание случайного тика, чтобы в среднем выходило 0.02/сек. */
    public static double flowerPerRandomTick() {
        return FLOWER_PER_SECOND * RANDOM_TICK_SECONDS;
    }

    /** Средняя скорость порченого блока в секунду. */
    public static double blockPerSecond() {
        return BLOCK_PER_RANDOM_TICK / RANDOM_TICK_SECONDS;
    }

    /**
     * Сколько ещё можно добавить в чанк в эту секунду с учётом потолка.
     *
     * @param alreadyThisSecond сколько порченые блоки уже добавили в текущую секунду
     */
    public static double capped(double amount, double alreadyThisSecond) {
        return Math.max(0, Math.min(amount, BLOCK_CAP_PER_SECOND - alreadyThisSecond));
    }

    // ---------- Последствия стадий (13.2) ----------

    /** «Загрязнение»: раз в 30 сек в среднем травяной блок или листва чанка портится. */
    public static final double POLLUTE_SECONDS = 30;
    /** «Порча»: раз в 20 сек в среднем увядает растение. */
    public static final double WITHER_SECONDS = 20;

    /** Вероятность события за обработку чанка, если прошло cycles циклов по 2 сек. */
    public static double chancePer(double cycles, double periodSeconds) {
        return Math.min(1.0, Math.max(0, cycles) * AuraMath.CYCLE_TICKS / 20.0 / periodSeconds);
    }
}
