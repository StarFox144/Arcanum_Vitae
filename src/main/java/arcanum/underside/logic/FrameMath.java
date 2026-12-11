package arcanum.underside.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Рамка портала Изнанки (18.1: «рамка Эфирного камня»): пустые клетки в вертикальной плоскости, со всех четырёх
 * сторон замкнутые рамкой. Форма любая, но не больше 21×21 (как у портала Незера) и не ниже 2 клеток.
 * Без классов Minecraft: плоскость задаётся координатами (u, v), v — высота.
 */
public final class FrameMath {
    private FrameMath() {}

    public static final int MAX = 21;
    public static final int MIN_HEIGHT = 2;

    public interface Cell {
        boolean test(int u, int v);
    }

    /** Внутренность от клетки (u0, v0) или null, если рамка не замкнута, слишком велика или клетка не пуста. */
    public static List<int[]> interior(int u0, int v0, Cell empty, Cell frame) {
        if (!empty.test(u0, v0)) return null;
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        List<int[]> out = new ArrayList<>();
        queue.add(new int[]{u0, v0});
        seen.add(key(u0, v0));
        int minU = u0, maxU = u0, minV = v0, maxV = v0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            out.add(c);
            minU = Math.min(minU, c[0]);
            maxU = Math.max(maxU, c[0]);
            minV = Math.min(minV, c[1]);
            maxV = Math.max(maxV, c[1]);
            if (maxU - minU + 1 > MAX || maxV - minV + 1 > MAX) return null;
            for (int[] d : dirs) {
                int u = c[0] + d[0], v = c[1] + d[1];
                if (seen.contains(key(u, v))) continue;
                if (frame.test(u, v)) continue;
                if (!empty.test(u, v)) return null; // дыра закрыта не рамкой
                seen.add(key(u, v));
                queue.add(new int[]{u, v});
            }
        }
        return maxV - minV + 1 >= MIN_HEIGHT ? out : null;
    }

    private static long key(int u, int v) {
        return ((long) u << 32) ^ (v & 0xFFFFFFFFL);
    }
}
