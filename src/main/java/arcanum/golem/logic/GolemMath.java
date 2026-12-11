package arcanum.golem.logic;

/** Числа и проверки големов (раздел 16) без зависимостей от Minecraft — для модульных тестов. */
public final class GolemMath {
    private GolemMath() {}

    /** Зона работы до печатей зон: квадрат 21×21 вокруг дома (место, где голема оживили). */
    public static final int ZONE = 10;
    /** По высоте зона — от 2 блоков ниже дома до 3 выше. */
    public static final int ZONE_DOWN = 2;
    public static final int ZONE_UP = 3;
    /** Склад ищется в кубе с этим радиусом вокруг дома. */
    public static final int STORE_RADIUS = 3;

    /** 16.6: 1 эфир в минуту из ауры чанка. */
    public static final int FEED_INTERVAL = 1200;
    public static final float FEED_COST = 1f;
    /** 16.6: в истощённом чанке — 50 % скорости. */
    public static final double DRAINED_FACTOR = 0.5;
    /** 16.6: поиск работы раз в 20 тиков, с фазой по id сущности. */
    public static final int SEARCH_INTERVAL = 20;
    /** Пауза у цели перед действием (сорвать, положить); в истощённом чанке — вдвое дольше. */
    public static final int WORK_DELAY = 10;
    /** Скорость голема с множителем 1.0 (как у Железного голема). */
    public static final double BASE_SPEED = 0.25;
    /** Регенерация Звёздного серебра: раз в 5 сек 2 HP за 1 эфир. */
    public static final int REGEN_INTERVAL = 100;
    public static final float REGEN_HEAL = 2f;

    public static double moveSpeed(double materialFactor) {
        return BASE_SPEED * materialFactor;
    }

    public static int workDelay(boolean drained) {
        return drained ? WORK_DELAY * 2 : WORK_DELAY;
    }

    /**
     * Первый поиск работы: со сдвигом 0–19 тиков по id сущности, дальше — каждые 20 тиков. Так у каждого голема своя
     * фаза, и 30 големов не ищут путь в один тик (25.3).
     */
    public static int firstSearch(int tickCount, int entityId) {
        return tickCount + Math.floorMod(entityId, SEARCH_INTERVAL);
    }

    /** Точка внутри зоны дома. */
    public static boolean inZone(int hx, int hy, int hz, int x, int y, int z, int radius) {
        return Math.abs(x - hx) <= radius && Math.abs(z - hz) <= radius && y >= hy - ZONE_DOWN && y <= hy + ZONE_UP;
    }

    /** Дровосек рубит дерево не больше чем из стольких брёвен. */
    public static final int MAX_TREE = 128;
    /** Сколько мест без саженца Дровосек помнит, чтобы засадить их позже. */
    public static final int PLANT_SPOTS = 16;
    /** Сколько расходников (соль, корм, сырьё) голем берёт со склада за раз. */
    public static final int SUPPLY_STACK = 16;

    public enum Herd { NONE, BREED, CULL }

    /**
     * Пастух (16.3) для одного вида в зоне: забить лишнего, если стадо больше лимита и забой включён; покормить, если
     * стадо меньше лимита и кормёжка даст пару (готовый взрослый и ещё один готовый или уже влюблённый).
     *
     * @param total  особей вида в зоне (с детёнышами)
     * @param ready  взрослых, которых можно покормить
     * @param inLove уже влюблённых
     */
    public static Herd herd(int total, int ready, int inLove, int limit, boolean cull) {
        if (cull && total > limit) return Herd.CULL;
        if (total < limit && ready >= 1 && ready + inLove >= 2) return Herd.BREED;
        return Herd.NONE;
    }

    /**
     * Алхимик (16.3): сколько штук бросить в тигель, чтобы не было перелива (раствор + состав × n ≤ ёмкость)
     * и на каждую хватило воды.
     */
    public static int throwable(int count, int perItem, int solution, int capacity, int water, int waterPerItem) {
        if (count <= 0 || perItem <= 0 || waterPerItem <= 0) return 0;
        int byRoom = (capacity - solution) / perItem;
        int byWater = water / waterPerItem;
        return Math.max(0, Math.min(count, Math.min(byRoom, byWater)));
    }

    /** Алхимик доливает воду, когда её меньше трети. */
    public static boolean lowWater(int water, int max) {
        return water < max / 3;
    }

    // ---------- Улучшения (16.5) ----------

    /** Улучшений на голема (у Эфирной стали будет 3). */
    public static final int UPGRADE_SLOTS = 2;
    /** «Скорость»: +25 %. */
    public static final double SPEED_BONUS = 0.25;
    /** «Самостоятельность»: чиниться при здоровье ниже 30 %, по 4 HP за 1 эфир раз в секунду, пока не полное. */
    public static final float REPAIR_BELOW = 0.3f;
    public static final float REPAIR_HEAL = 4f;
    public static final int REPAIR_INTERVAL = 20;

    /** Слотов инвентаря: «Сила» — вдвое. */
    public static int slots(int base, boolean strength) {
        return strength ? base * 2 : base;
    }

    /** «Зрение»: радиус поиска ×2. */
    public static int searchScale(boolean vision) {
        return vision ? 2 : 1;
    }

    public static boolean canUpgrade(int installed, int slots) {
        return installed < slots;
    }

    public static boolean needsRepair(float health, float max) {
        return health < max * REPAIR_BELOW;
    }

    /** Лимит golem.maxPerPlayer; 0 — без ограничения. */
    public static boolean canOwnMore(int owned, int max) {
        return max <= 0 || owned < max;
    }
}
