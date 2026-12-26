package arcanum.fate.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Узлы судьбы (п. 4.144): числа без классов Minecraft. Босса, чью судьбу перевязали, видно по золотой нити вокруг тела; чем
 * выше виток, тем он крепче и злее и тем больше узоров вплетено в бой.
 */
public final class FateMath {
    private FateMath() {}

    public static final int COILS = 5;

    /** Узор — приём, который нить добавляет любому боссу. */
    public enum Pattern {
        /** иглы падают на игроков */
        NEEDLES,
        /** часть урона вблизи возвращается */
        THORNS,
        /** босс лечится от ударов по игроку */
        LEECH,
        /** там, куда пришёлся удар, через миг бьёт эхо */
        ECHO,
        /** нить тянет к боссу тех, кто далеко */
        TETHER,
        /** кокон на 75, 50 и 25 % здоровья */
        WARD;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Боссы, которых можно перевязать, и реликвия каждого. */
    public enum Boss {
        GUARDIAN("threshold_band"), MOTHER("mother_tear"), CHOIR("choir_fork"), WEAVER("weaver_spindle"), QUEEN("queen_signet"), MAGE("madman_loop");

        public final String relic;

        Boss(String relic) {
            this.relic = relic;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    // ---------- босс ----------

    /** Доля урона, которая доходит до босса: на I витке 71 %, на V — треть. */
    public static float taken(int coil) {
        return 1f / (1f + 0.4f * coil);
    }

    /** Во сколько раз больнее бьёт босс. */
    public static float dealt(int coil) {
        return 1f + 0.2f * coil;
    }

    public static int patternCount(int coil) {
        return switch (coil) {
            case 1 -> 1;
            case 2 -> 2;
            case 3, 4 -> 3;
            default -> 4;
        };
    }

    /** Узоры боя: разные, по зерну; порядок — как в {@link Pattern}. */
    public static List<Pattern> patterns(long seed, int coil) {
        List<Pattern> all = new ArrayList<>(List.of(Pattern.values()));
        Collections.shuffle(all, new Random(seed * 0x9E3779B97F4A7C15L + 77));
        List<Pattern> out = new ArrayList<>(all.subList(0, patternCount(coil)));
        Collections.sort(out);
        return out;
    }

    /** Виток следующего боя: на один выше лучшей победы; крадучись — на один ниже этого. */
    public static int nextCoil(int best, boolean lower) {
        return Math.max(1, Math.min(COILS, best + 1) - (lower ? 1 : 0));
    }

    /** Меньше — узел уже не вплести: бой начался. */
    public static final float FRESH = 0.9f;

    // ---------- узоры ----------

    public static final int NEEDLE_DELAY = 24;
    public static final double NEEDLE_RADIUS = 1.6, NEEDLE_HEIGHT = 14;
    public static final float NEEDLE_DAMAGE = 6f;

    public static int needleEvery(int coil) {
        return 130 - 12 * coil;
    }

    public static final float THORNS_SHARE = 0.2f, THORNS_MAX = 7f;

    public static float thorns(float damage) {
        return Math.min(THORNS_MAX, damage * THORNS_SHARE);
    }

    public static float leech(float damage, float maxHealth) {
        return Math.min(maxHealth * 0.02f, damage * 1.5f);
    }

    public static final int ECHO_DELAY = 22, ECHO_REST = 30;
    public static final double ECHO_RADIUS = 2.2;
    public static final float ECHO_DAMAGE = 5f;

    public static final int TETHER_TICKS = 64;
    public static final double TETHER_SLACK = 8, TETHER_RANGE = 26;
    public static final float TETHER_DAMAGE = 4f;

    public static int tetherEvery(int coil) {
        return 280 - 20 * coil;
    }

    /** Скорость рывка: чем дальше стоял, тем сильнее дёрнет, но не через всю арену. */
    public static double tug(double distance) {
        return Math.min(2.2, 0.35 + distance * 0.1);
    }

    /** Коконов за бой. */
    public static final int WARDS = 3;
    public static final float WARD_SHARE = 0.07f;

    /** Сколько коконов уже должно было раскрыться при такой доле здоровья. */
    public static int wardsDue(float health) {
        return health <= 0.25f ? 3 : health <= 0.5f ? 2 : health <= 0.75f ? 1 : 0;
    }

    // ---------- награды ----------

    /** Нитей судьбы каждому победителю. */
    public static int threads(int coil) {
        return coil + 1;
    }

    /** Шанс получить реликвию ещё раз; за первую победу над перевязанным боссом она есть всегда. */
    public static float relicAgain(int coil) {
        return 0.1f * coil;
    }

    public static final int SEWN_MAX = 5;

    /** Нитей на следующую ступень вещи, у которой их уже level. */
    public static int sewCost(int level) {
        return level + 1;
    }

    /** Нитей на вещь от нуля до ступени level. */
    public static int sewTotal(int level) {
        int n = 0;
        for (int i = 0; i < level; i++) n += sewCost(i);
        return n;
    }

    /** Посох: печати дешевле и сильнее на 4 % за ступень. */
    public static final float STAFF_STEP = 0.04f;

    // ---------- реликвии ----------

    public static final int BAND_COOLDOWN = 400, TEAR_COOLDOWN = 1200, SPINDLE_COOLDOWN = 12000, SIGNET_COOLDOWN = 200;
    public static final float BAND_FROM = 4f, TEAR_BELOW = 0.3f, TEAR_HEAL = 8f, SPINDLE_HEALTH = 8f, LOOP_CHANCE = 1f / 6;
    public static final double TEAR_RADIUS = 5;
    public static final int FORK_EVERY = 5, SIGNET_BEES = 2, LOOP_DELAY = 8;

    public static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> Integer.toString(n);
        };
    }
}
