package arcanum.brew.logic;

/** Числа настоев и кухни (п. 4.126) — без классов Minecraft. */
public final class BrewMath {
    private BrewMath() {}

    /** Порций в полном Тигле. */
    public static final int PORTIONS = 3;

    // ---------- эликсиры ----------
    public static final double STONE_CUT = 0.3, STONE_SLOW = 0.1;
    public static final float PHOENIX_HEALTH = 12f, PHOENIX_BURN = 6f;
    public static final double PHOENIX_RADIUS = 4;
    public static final int STORM_JUMPS = 2;
    public static final float STORM_DAMAGE = 3f;
    public static final double STORM_RANGE = 5;
    /** Эфир в секунду от Эфирного прилива. */
    public static final float TIDE_RATE = 1f;
    public static final double SIGHT_RANGE = 24;
    public static final int WARD_STICK = 60;
    /** Отскок: ниже этого падения не подбрасывает; доля высоты, что возвращается. */
    public static final double BOUNCE_FROM = 1.5, BOUNCE_BACK = 0.62, BOUNCE_TOP = 1.7;
    /** Ближе этого мобы чуют и невидимку. */
    public static final double CLOAK_NEAR = 3;

    // ---------- колбы ----------
    public static final double SPLASH = 3.5;
    public static final int PETRIFY = 80;
    public static final float FIRE_DAMAGE = 7f;
    public static final int FIRE_TICKS = 100;
    public static final int CHAIN = 5;
    public static final float CHAIN_DAMAGE = 5f;
    public static final double CHAIN_JUMP = 6;
    public static final double PULL_RADIUS = 7;
    public static final int PULL_TICKS = 50;
    public static final int FLASH_TICKS = 120;
    public static final double LAUNCH = 1.05;
    public static final int GLOOM_TICKS = 100;

    /** Во сколько раз слабеет урон под Каменной кожей. */
    public static float stone(float damage) {
        return (float) (damage * (1 - STONE_CUT));
    }

    /** Скорость вверх после падения с высоты {@code fall}: v = √(2gh) по ванильному тяготению 0.08, но не выше потолка. */
    public static double bounce(double fall) {
        return fall < BOUNCE_FROM ? 0 : Math.min(BOUNCE_TOP, Math.sqrt(2 * 0.08 * fall * BOUNCE_BACK) * 1.05);
    }

    /** Тяга воронки к середине на расстоянии {@code d}: у края слабее, в самой середине отпускает. */
    public static double pull(double d) {
        if (d < 0.6 || d > PULL_RADIUS) return 0;
        return 0.16 * (1.15 - d / PULL_RADIUS);
    }
}
