package arcanum;

import arcanum.underside.logic.LabyrinthLayout;
import arcanum.underside.logic.LabyrinthLayout.Room;
import arcanum.underside.logic.LabyrinthMath;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты лабиринтов Изнанки (18.2, п. 4.27 плана). */
class LabyrinthTest {
    private static final int CELLS = LabyrinthLayout.SIZE * LabyrinthLayout.SIZE;
    private static final int[] DIRS = {LabyrinthLayout.N, LabyrinthLayout.E, LabyrinthLayout.S, LabyrinthLayout.W};

    @Test
    void everyRoomReachableAndDoorsSymmetric() {
        for (long seed = 0; seed < 200; seed++) {
            LabyrinthLayout l = LabyrinthLayout.generate(seed);
            int edges = 0;
            for (int i = 0; i < CELLS; i++) {
                for (int d : DIRS) {
                    if ((l.doors(i) & d) == 0) continue;
                    int n = LabyrinthLayout.neighbor(i, d);
                    assertTrue(n >= 0, "дверь наружу из " + i + " (зерно " + seed + ")");
                    assertTrue((l.doors(n) & LabyrinthLayout.opposite(d)) != 0, "дверь без пары");
                    edges++;
                }
            }
            edges /= 2;
            assertEquals(CELLS - 1 + l.extraEdges(), edges, "дерево Прима + петли");
            assertEquals(12, l.extraEdges(), "15 % от 80 рёбер дерева — 12 петель");
            boolean[] seen = new boolean[CELLS];
            ArrayDeque<Integer> q = new ArrayDeque<>(List.of(l.entrance()));
            seen[l.entrance()] = true;
            int count = 1;
            while (!q.isEmpty()) {
                int c = q.poll();
                for (int d : DIRS) {
                    if ((l.doors(c) & d) == 0) continue;
                    int n = LabyrinthLayout.neighbor(c, d);
                    if (!seen[n]) {
                        seen[n] = true;
                        count++;
                        q.add(n);
                    }
                }
            }
            assertEquals(CELLS, count, "все комнаты достижимы от входа");
        }
    }

    @Test
    void entranceBossAndRooms() {
        for (long seed = 0; seed < 200; seed++) {
            LabyrinthLayout l = LabyrinthLayout.generate(seed);
            assertEquals(LabyrinthLayout.SIZE - 1, LabyrinthLayout.row(l.entrance()), "вход — на южном краю");
            int max = 0;
            for (int i = 0; i < CELLS; i++) max = Math.max(max, l.distance(i));
            assertEquals(max, l.distance(l.boss()), "арена — самая дальняя от входа");
            assertNotEquals(l.entrance(), l.boss());
            assertEquals(Room.ENTRANCE, l.room(l.entrance()));
            assertEquals(Room.BOSS, l.room(l.boss()));
            assertEquals(1, l.count(Room.ENTRANCE));
            assertEquals(1, l.count(Room.BOSS));
            assertEquals(LabyrinthLayout.TREASURIES, l.count(Room.TREASURY));
            assertEquals(LabyrinthLayout.PUZZLES, l.count(Room.PUZZLE));
            assertEquals(LabyrinthLayout.HALLS, l.count(Room.HALL));
            assertTrue(l.count(Room.TRAP) <= LabyrinthLayout.TRAPS && l.count(Room.TRAP) >= LabyrinthLayout.TRAPS - 2, "ловушки");
            for (int i = 0; i < CELLS; i++) {
                if (l.room(i) == Room.FORK) assertTrue(LabyrinthLayout.degree(l.doors(i)) >= 3, "развилка — от 3 дверей");
                if (l.room(i) == Room.TRAP) assertEquals(2, LabyrinthLayout.degree(l.doors(i)), "ловушка — проходная комната");
            }
        }
    }

    @Test
    void treasuriesInFarDeadEnds() {
        LabyrinthLayout l = LabyrinthLayout.generate(42);
        int deadEnds = 0;
        for (int i = 0; i < CELLS; i++) {
            if (LabyrinthLayout.degree(l.doors(i)) == 1 && l.room(i) != Room.BOSS && l.room(i) != Room.ENTRANCE) deadEnds++;
        }
        assertTrue(deadEnds >= 3, "тупиков хватает: " + deadEnds);
        for (int i = 0; i < CELLS; i++) {
            if (l.room(i) == Room.TREASURY) assertEquals(1, LabyrinthLayout.degree(l.doors(i)), "сокровищница — в тупике");
        }
    }

    @Test
    void deterministic() {
        LabyrinthLayout a = LabyrinthLayout.generate(1818), b = LabyrinthLayout.generate(1818), c = LabyrinthLayout.generate(1819);
        boolean differs = false;
        for (int i = 0; i < CELLS; i++) {
            assertEquals(a.doors(i), b.doors(i));
            assertEquals(a.room(i), b.room(i));
            if (a.doors(i) != c.doors(i)) differs = true;
        }
        assertTrue(differs, "другое зерно — другой лабиринт");
        assertEquals(LabyrinthMath.layoutSeed(7, 3, -5), LabyrinthMath.layoutSeed(7, 3, -5));
        assertNotEquals(LabyrinthMath.layoutSeed(7, 3, -5), LabyrinthMath.layoutSeed(7, -5, 3));
        assertNotEquals(LabyrinthMath.layoutSeed(7, 3, -5), LabyrinthMath.layoutSeed(8, 3, -5));
    }

    @Test
    void geometry() {
        assertEquals(-4 * 16, LabyrinthMath.roomMin(0, 0), "лабиринт — от −4 чанков");
        assertEquals(4 * 16, LabyrinthMath.roomMin(0, 8), "до +4 чанков");
        int entrance = LabyrinthLayout.index(3, 8);
        int[] p = LabyrinthMath.entrance(10, 20, entrance);
        assertEquals((10 - 4 + 3) * 16 + 8, p[0]);
        assertEquals(LabyrinthMath.FLOOR_Y + 1, p[1]);
        assertEquals((20 - 4 + 8) * 16 + 10, p[2]);
    }

    @Test
    void closesAnHourAfterPassing() {
        long hour = LabyrinthMath.RESET_MS;
        assertFalse(LabyrinthMath.closed(0, 10 * hour, hour), "не пройден — не закрыт");
        assertFalse(LabyrinthMath.closed(1000, 1000 + hour - 1, hour));
        assertTrue(LabyrinthMath.closed(1000, 1000 + hour, hour));
    }

    @Test
    void regionsNearestFirst() {
        var list = LabyrinthMath.regionsByDistance(5, -3, 2);
        assertEquals(25, list.size());
        assertTrue(list.get(0)[0] == 5 && list.get(0)[1] == -3, "сначала своя ячейка");
        long prev = -1;
        for (int[] r : list) {
            long d = (long) (r[0] - 5) * (r[0] - 5) + (long) (r[1] + 3) * (r[1] + 3);
            assertTrue(d >= prev, "по возрастанию расстояния");
            prev = d;
        }
    }
}
