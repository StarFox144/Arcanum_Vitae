package arcanum.boss.logic;

import java.util.function.IntUnaryOperator;

import arcanum.core.SigilArt;

/** Числа боя с Безумным магом (п. 4.140). Без классов игры — их проверяют модульные тесты. */
public final class MageMath {
    private MageMath() {}

    /** Между Королевой Улья (240) и Стражем Порога (360): маг стоит на полпути до Изнанки. */
    public static final float HEALTH = 300;
    public static final float SECOND = 0.6f, THIRD = 0.3f;
    /** Арена: радиус пола внутри стен; маг держится ближе к середине. */
    public static final double ARENA = 12, ROAM = 8.5;
    /** Без игроков рядом столько тиков — бой начинается заново. */
    public static final int RESET_IDLE = 200;
    /** Теория за победу. */
    public static final int REWARD_THEORY = 18;

    /** Фаза по здоровью: 1, 2 (двойники) или 3 (Хоровод печатей). */
    public static int phase(float health, float max) {
        return health <= max * THIRD ? 3 : health <= max * SECOND ? 2 : 1;
    }

    // ---------- удары ----------
    public enum Move { PAGES, THEFT, CAST, BLINK, RUNES, DOUBLES, ROUND }

    /** Пауза между ударами по фазам. */
    public static final int[] GAP = {36, 30, 22};

    /** Листопад: веера бумажных лезвий; страницу можно отбить ударом. */
    public static final float PAGE_DAMAGE = 4, PAGE_STEP = 11;
    public static final double PAGE_SPEED = 0.9;
    public static final int PAGE_WAVES = 3, PAGE_EVERY = 9;

    /** Рывок сквозь тень: на старом месте остаётся рунная ловушка. */
    public static final double BLINK_MIN = 5, TRAP_RADIUS = 1.6;
    public static final int TRAP_ARM = 20, TRAP_LIFE = 160;
    public static final float TRAP_DAMAGE = 6;

    /** Руны на полу: загораются под ногами одна за другой. */
    public static final int RUNE_WARN = 24, RUNE_EVERY = 10;
    public static final double RUNE_RADIUS = 1.8;
    public static final float RUNE_DAMAGE = 7;

    /** Сколько страниц в одном веере. */
    public static int pages(int phase) {
        return phase >= 3 ? 7 : phase == 2 ? 5 : 3;
    }

    /** Сколько рун подряд. */
    public static int runes(int phase) {
        return 3 + phase;
    }

    /** Отклонения страниц веера от цели (градусы): нечётное число — средняя летит точно. */
    public static float[] fan(int count) {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) out[i] = (i - (count - 1) / 2f) * PAGE_STEP;
        return out;
    }

    /**
     * Следующий удар: из доступных в этой фазе, не тот же самый подряд. {@code cards} — сколько печатей маг уже держит:
     * с пустыми руками он крадёт, с полными — колдует; {@code doubles} — живы ли двойники; {@code roll} — случайное число [0, n).
     */
    public static Move next(int phase, Move last, int cards, boolean doubles, IntUnaryOperator roll) {
        int[] w = new int[Move.values().length];
        w[Move.PAGES.ordinal()] = 4;
        w[Move.THEFT.ordinal()] = cards == 0 ? 6 : cards < CARDS_MAX ? 2 : 0;
        w[Move.CAST.ordinal()] = cards == 0 ? 0 : 7;
        w[Move.BLINK.ordinal()] = 2;
        w[Move.RUNES.ordinal()] = 3;
        w[Move.DOUBLES.ordinal()] = phase >= 2 && !doubles ? 4 : 0;
        w[Move.ROUND.ordinal()] = phase >= 3 && !doubles ? 4 : 0;
        if (last != null) w[last.ordinal()] = 0;
        int sum = 0;
        for (int v : w) sum += v;
        int r = roll.applyAsInt(sum);
        for (Move m : Move.values()) {
            r -= w[m.ordinal()];
            if (r < 0) return m;
        }
        return Move.PAGES;
    }

    // ---------- кража печати ----------
    /** Нить тянется столько тиков; рвётся за столбом, на расстоянии или от урона по магу. */
    public static final int THEFT_TICKS = 44, THEFT_BLIND = 6;
    public static final double THEFT_RANGE = 16;
    public static final float THEFT_BREAK = 12;
    /** На сколько украденная печать молчит у игрока и сколько печатей маг держит разом. */
    public static final int LOCK_TICKS = 400, CARDS_MAX = 3;
    /** Нить порвалась — маг оглушён; урон по оглушённому. */
    public static final int STAGGER = 50;
    public static final float STAGGER_FACTOR = 1.5f;

    /** Держится ли нить: {@code blind} — сколько тиков подряд игрока не видно, {@code hurt} — урон по магу с её начала. */
    public static boolean holds(double distance, int blind, float hurt) {
        return distance <= THEFT_RANGE && blind < THEFT_BLIND && hurt < THEFT_BREAK;
    }

    // ---------- украденные печати ----------
    /** Чем маг бьёт в ответ; warn — сколько тиков видно метку до удара. */
    public enum Spell {
        METEOR(26, 9), LANCE(22, 7), CHAIN(18, 6), GUST(16, 3), SPIKES(20, 7), VORTEX(26, 8);

        public final int warn;
        public final float damage;

        Spell(int warn, float damage) {
            this.warn = warn;
            this.damage = damage;
        }
    }

    /** Из своей книги, если у игрока нет посоха: по одной печати на каждое заклинание. */
    public static final String[] BOOK = {"meteor", "frost_lance", "chain_lightning", "gust", "stone_spikes", "vortex"};

    /** Каким заклинанием становится печать — по её стихии; незнакомая печать — вихрь пустоты. */
    public static Spell spell(String sigil) {
        SigilArt.Element el = SigilArt.of(sigil);
        if (el == null) return Spell.VORTEX;
        return switch (el) {
            case FIRE, LIGHT -> Spell.METEOR;
            case FROST -> Spell.LANCE;
            case STORM -> Spell.CHAIN;
            case WIND, ETHER -> Spell.GUST;
            case STONE, GOLD, LIFE -> Spell.SPIKES;
            case VOID, BLOOD -> Spell.VORTEX;
        };
    }

    // ---------- зеркальные двойники ----------
    /** Двойники стоят кольцом вместе с магом; у настоящего посох в правой руке, у ложных — в левой, как в зеркале. */
    public static final double DOUBLES_RING = 6.5, SHATTER_RADIUS = 2.6;
    public static final float SHATTER_DAMAGE = 5;
    public static final int DOUBLES_TICKS = 220;

    /** Сколько ложных двойников. */
    public static int doubles(int phase) {
        return phase >= 3 ? 4 : 3;
    }

    /** Место {@code i} из {@code n} в кольце, повёрнутом на {@code turn} радиан: {x, z} от середины арены. */
    public static double[] ring(int i, int n, double turn) {
        double a = turn + Math.PI * 2 * i / n;
        return new double[]{Math.cos(a) * DOUBLES_RING, Math.sin(a) * DOUBLES_RING};
    }

    // ---------- Хоровод печатей ----------
    /**
     * Пол поделён на шесть секторов. Они загораются по очереди, потом в том же порядке бьёт весь пол, кроме одного: на
     * первом ударе безопасен первый загоревшийся, на втором — второй. Середина опасна всегда — отсидеться в ней нельзя.
     */
    public static final int SECTORS = 6, SHOW_EVERY = 18, SHOW_PAUSE = 24, BEAT_EVERY = 34;
    public static final double HUB = 1.6;
    /** Цвета секторов: огонь, лёд, жизнь, золото, кровь, пустота — различимы и друг рядом с другом. */
    public static final int[] COLORS = {0xFF8A30, 0xBFEFFF, 0x7CE05A, 0xFFD25A, 0xE03A4C, 0xA066F0};
    public static final float ROUND_DAMAGE = 10;

    /** Сектор под точкой (от середины арены): 0…5; −1 — середина. */
    public static int sector(double x, double z) {
        if (Math.hypot(x, z) < HUB) return -1;
        double a = Math.atan2(z, x);
        if (a < 0) a += Math.PI * 2;
        return Math.min(SECTORS - 1, (int) (a / (Math.PI * 2 / SECTORS)));
    }

    /** Угол середины сектора (радианы). */
    public static double angle(int sector) {
        return (sector + 0.5) * Math.PI * 2 / SECTORS;
    }

    /** Сколько шагов в Хороводе: каждый следующий за бой длиннее, но не больше пяти. */
    public static int steps(int danced) {
        return Math.min(5, 3 + Math.max(0, danced));
    }

    /** Порядок секторов: следующий всегда другой и не дальше чем через один — до него можно добежать за удар. */
    public static int[] sequence(int steps, IntUnaryOperator roll) {
        int[] out = new int[steps];
        int[] hops = {1, 2, SECTORS - 2, SECTORS - 1};
        for (int i = 0; i < steps; i++) out[i] = i == 0 ? roll.applyAsInt(SECTORS) : (out[i - 1] + hops[roll.applyAsInt(hops.length)]) % SECTORS;
        return out;
    }

    /** На каком тике Хоровода загорается шаг {@code i}. */
    public static int showAt(int i) {
        return i * SHOW_EVERY;
    }

    /** На каком тике Хоровода бьёт шаг {@code i} из {@code steps}. */
    public static int beatAt(int i, int steps) {
        return steps * SHOW_EVERY + SHOW_PAUSE + (i + 1) * BEAT_EVERY;
    }

    /** Сколько длится весь Хоровод. */
    public static int roundTicks(int steps) {
        return beatAt(steps - 1, steps) + 20;
    }

    // ---------- трофей ----------
    /** Гримуар безумца: случайная печать посоха без эфира, но с временным Искажением и перезарядкой. */
    public static final int GRIMOIRE_COOLDOWN = 160, GRIMOIRE_WARP = 2;
}
