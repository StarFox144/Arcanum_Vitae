package arcanum.golem.logic;

/** Правила печатей-меток (16.4) без классов Minecraft — для модульных тестов. */
public final class SealMath {
    private SealMath() {}

    /** Голем видит печати своего канала не дальше этого от дома (по горизонтали). */
    public static final int RANGE = 32;
    /** Сторона зоны из печатей не больше 48 блоков — иначе поиск работы стал бы слишком дорогим. */
    public static final int MAX_ZONE_SIDE = 48;
    /** Сколько каналов (цветов красителя). */
    public static final int CHANNELS = 16;

    /** Сколько можно забрать из контейнера с печатью отправки в режиме «оставлять N». */
    public static int extractable(int count, int keep) {
        return Math.max(0, count - Math.max(0, keep));
    }

    /** Сколько не хватает до запрошенного (печать запроса). */
    public static int need(int have, int amount) {
        return Math.max(0, amount - have);
    }

    /**
     * Зона из печатей: рамка по всем точкам. Одна печать — квадрат радиуса lone вокруг неё. По высоте — от down ниже
     * самой низкой печати до up выше самой высокой. Сторона обрезается до {@link #MAX_ZONE_SIDE} от минимального угла.
     *
     * @return {minX, minY, minZ, maxX, maxY, maxZ} включительно; null — точек нет
     */
    public static int[] zone(int[][] points, int lone, int down, int up) {
        if (points.length == 0) return null;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] p : points) {
            minX = Math.min(minX, p[0]);
            minY = Math.min(minY, p[1]);
            minZ = Math.min(minZ, p[2]);
            maxX = Math.max(maxX, p[0]);
            maxY = Math.max(maxY, p[1]);
            maxZ = Math.max(maxZ, p[2]);
        }
        if (points.length == 1) {
            minX -= lone;
            maxX += lone;
            minZ -= lone;
            maxZ += lone;
        }
        maxX = Math.min(maxX, minX + MAX_ZONE_SIDE - 1);
        maxZ = Math.min(maxZ, minZ + MAX_ZONE_SIDE - 1);
        return new int[]{minX, minY - down, minZ, maxX, maxY + up, maxZ};
    }

    /**
     * Какую печать приёма выбрать: с наибольшим приоритетом, при равенстве — ближайшую.
     *
     * @param priority приоритет каждой печати; отрицательный — печать не подходит (фильтр, нет места)
     * @return номер печати или −1
     */
    public static int bestReceive(int[] priority, double[] distance) {
        int best = -1;
        for (int i = 0; i < priority.length; i++) {
            if (priority[i] < 0) continue;
            if (best < 0 || priority[i] > priority[best] || (priority[i] == priority[best] && distance[i] < distance[best])) best = i;
        }
        return best;
    }
}
