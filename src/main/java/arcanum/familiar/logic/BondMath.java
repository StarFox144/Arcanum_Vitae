package arcanum.familiar.logic;

/**
 * Уровни уз с фамильяром (п. 4.121) — чистый счёт без классов игры. Пять уровней; на третьем открывается второе
 * умение, на пятом — мастерство.
 */
public final class BondMath {
    private BondMath() {}

    public static final int MAX_LEVEL = 5, SECOND = 3, MASTERY = 5;
    /** Сколько опыта нужно для уровня 1, 2, … */
    private static final int[] XP = {0, 40, 120, 260, 480};

    public static int level(int xp) {
        int l = 1;
        for (int i = 1; i < XP.length; i++) if (xp >= XP[i]) l = i + 1;
        return l;
    }

    /** Опыт, с которого начинается уровень. */
    public static int threshold(int level) {
        return XP[Math.max(1, Math.min(MAX_LEVEL, level)) - 1];
    }

    /** Доля пути до следующего уровня; на последнем — 1. */
    public static float progress(int xp) {
        int l = level(xp);
        if (l >= MAX_LEVEL) return 1f;
        int from = threshold(l), to = threshold(l + 1);
        return (xp - from) / (float) (to - from);
    }

    /** Прибавка здоровья: сразу при приручении и ещё по perLevel за уровень. */
    public static double health(double atOnce, double perLevel, int level) {
        return atOnce + perLevel * (level - 1);
    }

    /** Скорость верхом по земле (атрибут скорости: ×43.2 — блоков в секунду); по снегу и льду — ещё на пятую часть. */
    public static double rideSpeed(int level, boolean snow) {
        return (0.225 + 0.012 * (level - 1)) * (snow ? 1.2 : 1);
    }

    /** Скорость полёта верхом на скате, блоков за тик; вне Изнанки воздух держит его хуже. */
    public static double flySpeed(int level, boolean underside) {
        return (0.46 + 0.04 * (level - 1)) * (underside ? 1 : 0.62);
    }

    /** Приручился ли: с вероятностью 1/odds за угощение, но не позже угощения odds + 2. */
    public static boolean tamed(float roll, int fed, int odds) {
        return roll < 1f / odds || fed >= odds + 2;
    }

    /** Как часто цапля приносит улов, тиков. */
    public static int fishInterval(int level) {
        return 1600 - 160 * (level - 1);
    }
}
