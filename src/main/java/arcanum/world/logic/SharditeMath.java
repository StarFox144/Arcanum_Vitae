package arcanum.world.logic;

import java.util.List;

/**
 * Правила генерации Шардита (раздел 17.1) без классов Minecraft — их проверяет {@code WorldTest}.
 * Стихия кластера зависит от места: Пламя — у лавы, Вода — у водоносов, Воздух — высоко, Хаос — глубоко,
 * в остальных пещерах — Земля или Порядок поровну.
 */
public final class SharditeMath {
    private SharditeMath() {}

    /** Шесть первичных эссенций — по одному виду Шардита на каждую, в порядке раздела 3.3. */
    public static final List<String> PRIMARY = List.of("ignis", "aqua", "terra", "ventus", "ordo", "chaos");

    /** Диапазон высот по 17.1 (его же задаёт placed_feature). */
    public static final int MIN_Y = -40;
    public static final int MAX_Y = 60;
    /** «Высоко» и «глубоко» внутри этого диапазона. */
    public static final int HIGH_Y = 30;
    public static final int DEEP_Y = -20;
    /**
     * На каком расстоянии ищется лава и вода вокруг места кластера. Лава в пещерах выше Y −54 редка (замер
     * `/arcanum worldgen` с радиусом 4 дал 4 кластера Пламени на 49 чанков), поэтому для неё радиус больше.
     */
    public static final int LAVA_RADIUS = 8;
    public static final int WATER_RADIUS = 4;
    /** Сколько кристаллов в одной «жиле» (кластеры на стенах вокруг одной точки). */
    public static final int MIN_CRYSTALS = 3;
    public static final int MAX_CRYSTALS = 6;

    /**
     * Какую эссенцию получит кластер. Лава важнее воды (у лавовых озёр часто есть вода сверху),
     * обе важнее высоты. {@code roll} — случайное число из [0, 1) для пещер без признаков.
     */
    public static String pick(boolean nearLava, boolean nearWater, int y, double roll) {
        if (nearLava) return "ignis";
        if (nearWater) return "aqua";
        if (y >= HIGH_Y) return "ventus";
        if (y <= DEEP_Y) return "chaos";
        return roll < 0.5 ? "terra" : "ordo";
    }

    /** Размер жилы: от {@link #MIN_CRYSTALS} до {@link #MAX_CRYSTALS} включительно. */
    public static int crystals(double roll) {
        int span = MAX_CRYSTALS - MIN_CRYSTALS + 1;
        return MIN_CRYSTALS + Math.min(span - 1, (int) (roll * span));
    }
}
