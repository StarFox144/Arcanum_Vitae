package arcanum;

import arcanum.underside.logic.FrameMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Модульные тесты рамки портала Изнанки (18.1, п. 4.26 плана). */
class UndersideTest {

    /** Плоскость из строк: '#' — Эфирный камень, '.' — воздух, 'x' — что-то другое. Строка 0 — верх. */
    private static List<int[]> run(int u0, int v0, String... rows) {
        Set<Long> frame = new HashSet<>(), empty = new HashSet<>();
        int h = rows.length;
        for (int r = 0; r < h; r++) {
            for (int u = 0; u < rows[r].length(); u++) {
                int v = h - 1 - r;
                char c = rows[r].charAt(u);
                if (c == '#') frame.add(key(u, v));
                if (c == '.') empty.add(key(u, v));
            }
        }
        // Всё за пределами рисунка — воздух: незамкнутая рамка «утечёт» наружу.
        int width = rows[0].length();
        FrameMath.Cell isEmpty = (u, v) -> u < 0 || v < 0 || u >= width || v >= h || empty.contains(key(u, v));
        FrameMath.Cell isFrame = (u, v) -> frame.contains(key(u, v));
        return FrameMath.interior(u0, v0, isEmpty, isFrame);
    }

    private static long key(int u, int v) {
        return ((long) u << 32) ^ (v & 0xFFFFFFFFL);
    }

    @Test
    void classicFrame() {
        List<int[]> cells = run(1, 1,
                "####",
                "#..#",
                "#..#",
                "#..#",
                "####");
        assertNotNull(cells);
        assertEquals(6, cells.size(), "внутри 2×3");
    }

    @Test
    void cornersNotNeeded() {
        List<int[]> cells = run(1, 1,
                ".##.",
                "#..#",
                "#..#",
                "#..#",
                ".##.");
        assertNotNull(cells, "углы рамке не нужны");
        assertEquals(6, cells.size());
    }

    @Test
    void openFrameFails() {
        assertNull(run(1, 1,
                "#..#",
                "#..#",
                "#..#",
                "####"), "без перекладины портал утечёт вверх");
        assertNull(run(1, 1,
                "####",
                "#..x",
                "#..#",
                "####"), "дыра закрыта не Эфирным камнем");
    }

    @Test
    void sizeLimits() {
        assertNull(run(1, 1,
                "###",
                "#.#",
                "###"), "1 клетка в высоту — мало");
        assertNotNull(run(1, 1,
                "###",
                "#.#",
                "#.#",
                "###"), "1×2 — уже можно");
        String wall = "#".repeat(24);
        String row = "#" + ".".repeat(22) + "#";
        assertNull(run(1, 1, wall, row, row, row, wall), "шире 21 — нельзя");
        String row21 = "#" + ".".repeat(21) + "#";
        String wall21 = "#".repeat(23);
        List<int[]> wide = run(1, 1, wall21, row21, row21, wall21);
        assertNotNull(wide, "ровно 21 — можно");
        assertEquals(42, wide.size());
    }

    @Test
    void anyShape() {
        List<int[]> cells = run(1, 1,
                "#####.",
                "#...##",
                "#.#..#",
                "#....#",
                "######");
        assertNotNull(cells, "фигурная рамка тоже годится");
        assertEquals(10, cells.size());
    }

    @Test
    void startMustBeEmpty() {
        assertNull(run(0, 0,
                "###",
                "#.#",
                "#.#",
                "###"), "клетка старта — сама рамка");
    }
}
