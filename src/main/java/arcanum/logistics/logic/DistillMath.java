package arcanum.logistics.logic;

/**
 * Числа дистилляции (разделы 12.2 и 13.1) без классов Minecraft. Дистиллятор разделяет предмет на его эссенции
 * целиком, как растворение в тигле, но платит временем и эфиром ауры, а «отходы» уходят Скверной в чанк.
 */
public final class DistillMath {
    private DistillMath() {}

    /** 1 предмет за 3 секунды. */
    public static final int TICKS_PER_ITEM = 60;
    /** Эфир ауры чанка за предмет. */
    public static final float ETHER_PER_ITEM = 1f;
    /** Доля отходов: без фильтра 5 %, с работающим фильтром 1 % (от единиц эссенций предмета). */
    public static final double WASTE = 0.05;
    public static final double FILTERED_WASTE = 0.01;
    /** Сколько Скверны фильтр-колонна держит, пока не забьётся. */
    public static final double FILTER_CAPACITY = 100;
    /** Скверны на один «Шлак Скверны» при чистке фильтра. */
    public static final double SLAG_PER_ITEM = 10;
    /** Сколько единиц эссенций дистиллятор держит у себя, если их некуда отдать; дальше он стоит. */
    public static final int BUFFER_LIMIT = 64;

    /** Скверна в чанк за предмет с {@code units} единицами эссенций. */
    public static double waste(int units, boolean filtered) {
        return units * (filtered ? FILTERED_WASTE : WASTE);
    }

    /** Сколько Скверны задержал фильтр (разница между отходами без фильтра и с ним). */
    public static double trapped(int units) {
        return units * (WASTE - FILTERED_WASTE);
    }

    /** Фильтр работает, пока не забит. */
    public static boolean filters(double fill) {
        return fill < FILTER_CAPACITY;
    }

    /** Сколько Шлака выпадет при чистке фильтра с заполнением {@code fill} (остаток остаётся в фильтре). */
    public static int slag(double fill) {
        return (int) Math.floor(Math.max(0, fill) / SLAG_PER_ITEM);
    }
}
