package arcanum.underside.logic;

import java.util.Arrays;

/**
 * Расчёты построек Изнанки (п. 4.100) без Minecraft: годится ли земля острова под постройку, поворот плана,
 * винтовая лестница башни, круг башни и «износ» руин — всё детерминированно от зерна, чтобы чанки сходились.
 */
public final class BuildMath {
    private BuildMath() {}

    /** Земли под точкой нет (пустота под островами). */
    public static final int NO_GROUND = Integer.MIN_VALUE;

    /**
     * Высота пола по высотам земли в точках плана: медиана, если все точки на земле (выше minY) и разброс не больше
     * maxSpread; иначе {@link #NO_GROUND} — край острова или обрыв.
     */
    public static int floor(int[] heights, int maxSpread, int minY) {
        if (heights.length == 0) return NO_GROUND;
        int[] h = heights.clone();
        Arrays.sort(h);
        if (h[0] <= minY || h[h.length - 1] - h[0] > maxSpread) return NO_GROUND;
        return h[h.length / 2];
    }

    /** Поворот точки плана (x, z) на rot четвертей по часовой (как Rotation.CLOCKWISE_90: север → восток). */
    public static int[] rotate(int x, int z, int rot) {
        return switch (Math.floorMod(rot, 4)) {
            case 1 -> new int[]{-z, x};
            case 2 -> new int[]{-x, -z};
            case 3 -> new int[]{z, -x};
            default -> new int[]{x, z};
        };
    }

    /** Клетки винтовой лестницы вокруг столба (0, 0): обход по кругу, соседние клетки — шаг вдоль оси. */
    public static final int[][] SPIRAL = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};

    /** Ступень i винтовой лестницы: клетка и направление подъёма (dx, dz) к следующей. */
    public static int[] spiralStep(int i) {
        int[] a = SPIRAL[Math.floorMod(i, SPIRAL.length)], b = SPIRAL[Math.floorMod(i + 1, SPIRAL.length)];
        return new int[]{a[0], a[1], b[0] - a[0], b[1] - a[1]};
    }

    /** Клетка в круге башни радиуса r: 0 — снаружи, 1 — стена, 2 — внутри. */
    public static int towerCell(int x, int z, double r) {
        double d = Math.sqrt(x * x + z * z);
        if (d > r + 0.4) return 0;
        return d > r - 0.6 ? 1 : 2;
    }

    /** Полы круглой башни высотой h (п. 4.162): этажи по 5–7 блоков, последний пол — сама высота h. */
    public static int[] towerFloors(int h) {
        int n = Math.max(1, h / 5);
        int[] out = new int[n];
        for (int i = 1; i <= n; i++) out[i - 1] = (int) Math.round((double) h * i / n);
        return out;
    }

    /** Нижний ряд бойниц этажа (их два подряд): на уровне глаз, но под потолком; −1 — этаж слишком низкий. */
    public static int windowRow(int floor, int ceiling) {
        int room = ceiling - floor - 1;
        return room >= 4 ? floor + 2 : room >= 2 ? floor + 1 : -1;
    }

    /** Псевдослучайное число [0, 1) клетки — одинаковое в любом чанке и при любом порядке постройки. */
    public static double hash01(long seed, int x, int y, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xC2B2AE3D27D4EB4FL) ^ (z * 0x165667B19E3779F9L);
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return (h >>> 11) * 0x1.0p-53;
    }

    /** Глубина фундамента-«подбрюшья» под точкой плана: у середины полная, к краю (dist → radius) — до 2 блоков. */
    public static int plinthDepth(double dist, double radius, int depth) {
        double t = Math.min(1, dist / Math.max(1, radius));
        return Math.max(2, (int) Math.round(depth * (1 - t * t)));
    }
}
