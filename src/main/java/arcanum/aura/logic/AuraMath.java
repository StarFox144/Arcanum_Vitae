package arcanum.aura.logic;

/**
 * Формулы ауры (раздел 7.2 плана v1.0 с правкой п. 2.8 v1.1). Чистая математика без классов Minecraft.
 * <p>
 * Один «цикл» — 40 тиков (2 сек). Все функции принимают дробное число циклов n, поэтому тикер может
 * обработать чанк позже срока (бюджет, выгрузка) и получить тот же результат, что и при пошаговой симуляции
 * регенерации — без «догоняющей» симуляции каждого шага (раздел 25.1).
 * <p>
 * capacity — эффективная база чанка: естественная база × (1 + бонус узла).
 */
public final class AuraMath {
    private AuraMath() {}

    public static final int CYCLE_TICKS = 40;
    /** Доля разницы до базы, восполняемая за цикл. */
    public static final double REGEN = 0.02;
    /** Доля разницы эфира, перетекающая по ребру за цикл. */
    public static final double DIFFUSION = 0.05;
    /**
     * Сколько циклов обмена учитывается за раз. Коэффициент ребра k = 0.05 · min(n, 4) ≤ 0.2 &lt; 0.5:
     * разница эфира на ребре после обмена умножается на (1 − 2k) ≥ 0.6, то есть уменьшается, не меняя знак, —
     * эфир не «перескакивает» туда-обратно, сколько бы ребер чанка ни обработали подряд.
     */
    public static final double MAX_EXCHANGE_CYCLES = 4;
    /** Перелив начинается с 1.5 × capacity; 10 % излишка за цикл становится Скверной. */
    public static final double OVERFLOW_START = 1.5;
    public static final double OVERFLOW_RATE = 0.1;
    /** Жёсткий потолок эфира — 2 × capacity. */
    public static final double CAP = 2.0;
    /** Диапазон естественной базы (таблица 7.1). */
    public static final double MIN_BASE = 50, MAX_BASE = 500;
    /** Шум базы ±30 %. */
    public static final double NOISE_AMPLITUDE = 0.3;
    /** Размер ячейки шума в чанках: «сильные» и «слабые» места шириной в несколько чанков. */
    public static final int NOISE_CELL = 4;

    /** Скверна мешает восстановлению: k = 1 / (1 + corruption / capacity). */
    public static double kcorr(double corruption, double capacity) {
        return capacity <= 0 ? 0 : 1.0 / (1.0 + Math.max(0, corruption) / capacity);
    }

    /**
     * Регенерация за n циклов в замкнутой форме: каждое умножение (1 − r) — один цикл
     * ether += (capacity − ether) · r. Эфир выше базы так же плавно опускается к ней.
     */
    public static double regen(double ether, double capacity, double corruption, double regenMultiplier, double cycles) {
        if (cycles <= 0) return ether;
        double r = Math.min(1.0, REGEN * kcorr(corruption, capacity) * regenMultiplier);
        return capacity + (ether - capacity) * Math.pow(1.0 - r, cycles);
    }

    /**
     * Обмен по ребру (A, B): сколько эфира перетекает из B в A. Применяется как A += Δ, B −= Δ,
     * поэтому сумма эфира сохраняется точно, и результат не зависит от порядка обхода ребер.
     */
    public static double exchange(double etherA, double etherB, double cycles) {
        double k = DIFFUSION * Math.min(Math.max(cycles, 0), MAX_EXCHANGE_CYCLES);
        return (etherB - etherA) * k;
    }

    /**
     * Перелив за n циклов. Возвращает {новый эфир, добавка Скверны}.
     * Выше 1.5 × capacity излишек тает на 10 % за цикл и превращается в Скверну 1:1;
     * всё выше 2 × capacity срезается сразу, из срезанного 10 % становится Скверной.
     */
    public static double[] overflow(double ether, double capacity, double cycles) {
        double corruption = 0;
        double cap = CAP * capacity;
        if (ether > cap) {
            corruption += (ether - cap) * OVERFLOW_RATE;
            ether = cap;
        }
        double start = OVERFLOW_START * capacity;
        if (ether > start && cycles > 0) {
            double excess = ether - start;
            double converted = excess * (1.0 - Math.pow(1.0 - OVERFLOW_RATE, cycles));
            ether -= converted;
            corruption += converted;
        }
        return new double[]{Math.max(0, ether), corruption};
    }

    /** Естественная база чанка: база биома × (1 ± 30 % шума), в пределах 50…500, затем множитель конфига. */
    public static double base(double biomeBase, double noise, double multiplier) {
        double b = biomeBase * (1.0 + NOISE_AMPLITUDE * Math.max(-1, Math.min(1, noise)));
        return Math.max(MIN_BASE, Math.min(MAX_BASE, b)) * multiplier;
    }

    /** Гладкий шум значений по координатам чанка, результат в [−1, 1]. Детерминирован для сида мира. */
    public static double noise(long seed, int chunkX, int chunkZ) {
        int cx = Math.floorDiv(chunkX, NOISE_CELL), cz = Math.floorDiv(chunkZ, NOISE_CELL);
        double fx = smooth((Math.floorMod(chunkX, NOISE_CELL) + 0.5) / NOISE_CELL);
        double fz = smooth((Math.floorMod(chunkZ, NOISE_CELL) + 0.5) / NOISE_CELL);
        double a = lattice(seed, cx, cz), b = lattice(seed, cx + 1, cz);
        double c = lattice(seed, cx, cz + 1), d = lattice(seed, cx + 1, cz + 1);
        double top = a + (b - a) * fx, bottom = c + (d - c) * fx;
        return top + (bottom - top) * fz;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    /** Значение в узле решётки: [−1, 1]. */
    private static double lattice(long seed, int x, int z) {
        long h = seed ^ 0x9E3779B97F4A7C15L;
        h ^= x * 0xC2B2AE3D27D4EB4FL;
        h = Long.rotateLeft(h, 31) * 0x165667B19E3779F9L;
        h ^= z * 0x27D4EB2F165667C5L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return ((h >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
    }
}
