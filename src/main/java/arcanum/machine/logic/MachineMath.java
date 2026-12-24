package arcanum.machine.logic;

/** Счёт больших машин (п. 4.132) без классов игры: запас эфира, скорость, порция, раскрутка, сборка. */
public final class MachineMath {
    private MachineMath() {}

    /** Запас эфира машины. */
    public static final float CAPACITY = 100f;
    /** Раз в секунду: сколько берёт из чанка (пока в нём больше доли базы) и сколько даёт проснувшееся сердце башни рядом. */
    public static final float DRAW = 1f, TOWER = 1.5f, SPARE = 0.3f;
    /** Эссенция-помощник: запас, на сколько работ хватает единицы, во сколько раз она ускоряет. */
    public static final int HELP_CAPACITY = 16, HELP_JOBS = 4, HELP_SPEED = 2;
    /** Сколько предметов за одну работу: у жерновов два катка, в горн входит восемь. */
    public static final int MILL_BATCH = 2, SMELT_BATCH = 8;
    /** Плавка порции: время и цена одного предмета. */
    public static final int SMELT_TICKS = 160;
    public static final float SMELT_ETHER = 0.15f;
    /** Такты сборки машины после установки; раз в столько тактов машина отдаёт готовое в сундук перед собой. */
    public static final int ASSEMBLE = 46, EJECT = 8;

    /** Сколько тактов длится работа с помощником и без. */
    public static int ticks(int base, boolean helped) {
        return Math.max(1, helped ? (base + HELP_SPEED - 1) / HELP_SPEED : base);
    }

    /** Порция: сколько предметов взять, если лежит count, а на каждый нужно each эфира из запаса ether. */
    public static int batch(int count, int max, float each, float ether) {
        int n = Math.min(count, max);
        if (each > 0) n = Math.min(n, (int) Math.floor(ether / each + 1e-4));
        return Math.max(0, n);
    }

    /** Сколько взять из чанка, чтобы не осушить его: только то, что выше доли базы. */
    public static float draw(float stored, float chunk, float base) {
        float free = chunk - base * SPARE;
        return Math.max(0f, Math.min(Math.min(DRAW, CAPACITY - stored), free));
    }

    /** Раскрутка: к цели плавно — тяжёлый камень не встаёт сразу. */
    public static float ramp(float now, float goal, float up, float down) {
        return now < goal ? Math.min(goal, now + up) : Math.max(goal, now - down);
    }

    /** Рост части i из n при сборке (0 — нет, 1 — стоит): снизу вверх, с лёгким перелётом. */
    public static float part(float age, int i, int n) {
        float span = ASSEMBLE * 0.45f, start = (ASSEMBLE - span) * (n <= 1 ? 0 : i / (float) (n - 1));
        float t = Math.max(0f, Math.min(1f, (age - start) / span));
        if (t >= 1f) return 1f;
        float u = 1f - t;
        return Math.max(0f, 1f - u * u * u * (1f - 1.9f * t));
    }

    /** Полных единиц из целого и доли: 1.6 → одна наверняка и ещё одна с вероятностью 0.6. roll — случайное 0…1. */
    public static int roll(float expected, float roll) {
        int sure = (int) Math.floor(expected + 1e-5);
        return sure + (roll < expected - sure - 1e-5 ? 1 : 0);
    }
}
