package arcanum.underside.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Числа лабиринтов Изнанки (18.2) без классов Minecraft: геометрия комнат, зерно планировки, порядок поиска ячеек
 * и закрытие пройденного лабиринта через час.
 */
public final class LabyrinthMath {
    private LabyrinthMath() {}

    /** Комната — чанк 16×16; лабиринт 9×9 комнат = 144×144 блока. */
    public static final int ROOM = 16;
    /** Пол на этой высоте; обычная комната — 8 блоков (пол, 6 воздуха, потолок), арена — 12. */
    public static final int FLOOR_Y = 64;
    public static final int ROOM_HEIGHT = 8;
    public static final int ARENA_HEIGHT = 12;
    /** Проём двери: 4 блока шириной (6–9 по оси стены) и 4 высотой. */
    public static final int DOOR_FROM = 6, DOOR_TO = 9, DOOR_HEIGHT = 4;
    /** Лабиринт отсчитывается от чанка начала структуры: −4…+4 чанка (структура не может уходить дальше 8). */
    public static final int HALF = LabyrinthLayout.SIZE / 2;
    /** «Закрывается через 1 час реального времени» (18.2). */
    public static final long RESET_MS = 60L * 60L * 1000L;

    /** Зерно планировки по зерну мира и чанку начала — одинаково при генерации и при поиске входа. */
    public static long layoutSeed(long worldSeed, int chunkX, int chunkZ) {
        long h = worldSeed ^ 0x5DEECE66DL;
        h = h * 31 + chunkX * 0x9E3779B97F4A7C15L;
        h = h * 31 + chunkZ * 0xC2B2AE3D27D4EB4FL;
        return h ^ (h >>> 29);
    }

    /** Первый чанк (северо-западный) лабиринта с началом в чанке (chunkX, chunkZ). */
    public static int originChunk(int startChunk) {
        return startChunk - HALF;
    }

    /** Блок-координата северо-западного угла комнаты по колонке/ряду. */
    public static int roomMin(int startChunk, int cell) {
        return (originChunk(startChunk) + cell) * ROOM;
    }

    /**
     * Точка прибытия во входной комнате (локально 8, 1, 10): посреди комнаты, лицом на север — рамка домой стоит
     * у южной стены.
     */
    public static int[] entrance(int startChunkX, int startChunkZ, int entranceCell) {
        int x = roomMin(startChunkX, LabyrinthLayout.col(entranceCell)) + 8;
        int z = roomMin(startChunkZ, LabyrinthLayout.row(entranceCell)) + 10;
        return new int[]{x, FLOOR_Y + 1, z};
    }

    /** Пройденный лабиринт закрыт, когда с прохождения прошёл час (0 — не пройден). */
    public static boolean closed(long passedAtMs, long nowMs, long resetMs) {
        return passedAtMs > 0 && nowMs - passedAtMs >= resetMs;
    }

    /** Регионы размещения в квадрате radius вокруг (rx, rz) — от ближних к дальним. */
    public static List<int[]> regionsByDistance(int rx, int rz, int radius) {
        List<int[]> out = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) out.add(new int[]{rx + dx, rz + dz});
        out.sort(Comparator.comparingLong((int[] r) -> (long) (r[0] - rx) * (r[0] - rx) + (long) (r[1] - rz) * (r[1] - rz))
                .thenComparingInt(r -> r[0]).thenComparingInt(r -> r[1]));
        return out;
    }
}
