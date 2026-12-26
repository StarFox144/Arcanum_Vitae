package arcanum.event.logic;

/**
 * Расчёты событий мира (п. 4.142) без Minecraft: когда что случается, как долго длится, сила неба, форма кратера и волны
 * багровой ночи.
 */
public final class EventMath {
    private EventMath() {}

    public static final int DAY = 24000;

    /** События: эфирная буря — днём, звездопад и багровая ночь — ночью. Такты — от начала суток. */
    public enum Kind {
        STORM("ether_storm", 1000, 7000, 4800),
        STARFALL("starfall", 13600, 14200, 6000),
        CRIMSON("crimson_night", 13000, 13000, 9600);

        public final String id;
        /** Когда начинается: от earliest до latest тактов суток; сколько тактов длится. */
        public final int earliest, latest, length;

        Kind(String id, int earliest, int latest, int length) {
            this.id = id;
            this.earliest = earliest;
            this.latest = latest;
            this.length = length;
        }

        public static Kind byId(String id) {
            for (Kind k : values()) if (k.id.equals(id)) return k;
            return null;
        }
    }

    // ---------- Жребий ----------

    /** Шанс события на рассвете: 15 % и ещё 12 % за каждый тихий день; больше 75 % не бывает. */
    public static double chance(int quietDays, double frequency) {
        return Math.min(0.75, (0.15 + 0.12 * Math.max(0, quietDays)) * Math.max(0, frequency));
    }

    /**
     * Какое событие: roll 0…1. Дважды подряд одно и то же не выпадает; багровая ночь — только если мир её заслужил
     * (кто-то уже разбудил башню или изучил Скверну).
     */
    public static Kind pick(double roll, Kind last, boolean crimson) {
        double[] w = {4, 3.5, crimson ? 2.5 : 0};
        if (last != null) w[last.ordinal()] = 0;
        double sum = w[0] + w[1] + w[2], at = roll * sum;
        for (Kind k : Kind.values()) {
            if (w[k.ordinal()] > 0 && at < w[k.ordinal()]) return k;
            at -= w[k.ordinal()];
        }
        return last == Kind.STORM ? Kind.STARFALL : Kind.STORM;
    }

    /** Такт суток, с которого событие начнётся; roll 0…1. */
    public static int start(Kind kind, double roll) {
        return kind.earliest + (int) Math.round((kind.latest - kind.earliest) * roll);
    }

    // ---------- Небо ----------

    /** За сколько тактов небо меняется в начале и в конце. */
    public static final int FADE = 200;

    /** Сила события на небе 0…1: плавно растёт и плавно гаснет. */
    public static double strength(double age, int length) {
        if (age <= 0 || age >= length) return 0;
        double k = Math.min(1, Math.min(age, length - age) / FADE);
        return k * k * (3 - 2 * k);
    }

    // ---------- Буря ----------

    /** Во сколько раз быстрее восстанавливается аура. */
    public static final double STORM_REGEN = 4;
    /** Эфир в секунду, что посох набирает под открытым небом. */
    public static final float STORM_CHARGE = 0.4f;
    /** Молния бьёт в среднем раз в столько тактов на игрока. */
    public static final int BOLT_EVERY = 160;
    /** Как далеко молния ищет узел силы и насколько близко к игроку бьёт в землю. */
    public static final int BOLT_REACH = 48, BOLT_NEAR = 9;

    // ---------- Звездопад ----------

    /** Звезда падает на землю раз в столько тактов на игрока: от и до. */
    public static final int STAR_MIN = 500, STAR_MAX = 1000;
    public static final int STAR_NEAR = 18, STAR_FAR = 44;
    /** Сколько тактов звезда летит от неба до земли. */
    public static final int STAR_FLIGHT = 50;
    public static final double CRATER_R = 3.4, CRATER_DEPTH = 2.2;

    /** Глубина чаши кратера в клетке на расстоянии d от середины; 0 — земля цела. noise 0…1 рвёт край. */
    public static int crater(double d, double noise) {
        double r = CRATER_R - noise * 0.7;
        if (d >= r) return 0;
        if (d < 1.5) return (int) Math.ceil(CRATER_DEPTH); // ровное дно три на три: звезду видно, а не прячет ямка
        return (int) Math.ceil((1 - d * d / (r * r)) * CRATER_DEPTH);
    }

    // ---------- Багровая ночь ----------

    /** Кто приходит в волне: звери, ползучие слизи, шепчущие, ревенант. */
    public record Wave(int beasts, int slimes, int whisperers, int revenants) {
        public int total() {
            return beasts + slimes + whisperers + revenants;
        }
    }

    public static final int WAVES = 4;
    /** Передышка между волнами и предел одной волны: не добили — следующая придёт сама. Последнюю нужно добить или дождаться рассвета. */
    public static final int PAUSE = 160, WAVE_LIMIT = 1800;
    /** Откуда выходят порченые. */
    public static final double RING_MIN = 22, RING_MAX = 30;

    /** Волна i (0…3) для стольких защитников. */
    public static Wave wave(int i, int players) {
        int p = Math.max(0, Math.min(3, players - 1));
        return switch (i) {
            case 0 -> new Wave(4 + 2 * p, 0, 0, 0);
            case 1 -> new Wave(3 + p, 3 + p, 0, 0);
            case 2 -> new Wave(4 + p, 1, 3 + p, 0);
            default -> new Wave(4 + 2 * p, 2 + p, 2 + p, 1 + p / 2);
        };
    }

    /** Стойкость сердца: столько выдержит оно; моб у сердца грызёт раз в GNAW тактов. */
    public static final int RESOLVE = 100, GNAW = 20;

    /** Сколько стойкости отнимает укус: здоровяк больнее. */
    public static int bite(double maxHealth) {
        return maxHealth >= 60 ? 5 : maxHealth >= 25 ? 3 : 2;
    }

    /** Стойкость, что сердце возвращает после отбитой волны. */
    public static final int MEND = 15;
}
