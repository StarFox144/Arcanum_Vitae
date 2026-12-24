package arcanum;

import arcanum.machine.logic.BuildPlan;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Узоры больших машин (п. 4.136): их можно сложить руками, и лицо у каждого одно. */
class BuildPlanTest {
    @Test
    void layersAreWhole() {
        for (BuildPlan p : BuildPlan.values()) {
            for (int y = 0; y < p.height(); y++) {
                int solid = 0;
                for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) if (p.solid(x, y, z)) solid++;
                assertTrue(y == 0 ? solid == 9 : solid > 0, p + ": слой " + y + ", блоков " + solid);
            }
            assertTrue(p.count().size() >= 6, p + ": разных блоков " + p.count().size());
            assertTrue(p.blocks() >= 12 && p.blocks() <= 24, p + ": блоков " + p.blocks());
            assertEquals(p.height() * 9, p.cells());
        }
        assertEquals(4, BuildPlan.FURNACE.height());
    }

    /** Каждый блок касается другого из своего или нижнего слоя: леса для постройки не нужны. */
    @Test
    void nothingHangsAlone() {
        for (BuildPlan p : BuildPlan.values())
            for (int y = 1; y < p.height(); y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) {
                if (!p.solid(x, y, z)) continue;
                boolean held = p.solid(x, y - 1, z) || y + 1 < p.height() && p.solid(x, y + 1, z);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int a = x + d[0], b = z + d[1];
                    held |= Math.abs(a) <= 1 && b >= 0 && b <= 2 && p.solid(a, y, b);
                }
                assertTrue(held, p + ": висит " + x + "," + y + "," + z);
            }
    }

    /** Повёрнутый узор не совпадает сам с собой: машина всегда знает, где у неё лицо; слева и справа — одно и то же. */
    @Test
    void faceIsOneAndSidesMatch() {
        for (BuildPlan p : BuildPlan.values())
            for (int turn = 1; turn < 4; turn++) {
                boolean same = true;
                for (int y = 0; y < p.height(); y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) {
                    int a = x, b = z - 1;
                    for (int i = 0; i < turn; i++) {
                        int t = a;
                        a = -b;
                        b = t;
                    }
                    same &= p.at(x, y, z) == p.at(a, y, b + 1);
                    assertEquals(p.at(x, y, z), p.at(-x, y, z), p + ": бока разные");
                }
                assertFalse(same, p + ": поворот " + turn + " неотличим");
            }
    }

    @Test
    void flightGoesUpAndEnds() {
        assertEquals(0f, BuildPlan.flight(0f, 0, 0, 1));
        assertTrue(BuildPlan.start(0, 0, 1) < BuildPlan.start(1, 0, 0) && BuildPlan.start(1, 0, 0) < BuildPlan.start(1, 1, 0));
        for (int y = 0; y < 4; y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) assertEquals(1f, BuildPlan.flight(BuildPlan.last(), x, y, z), 1e-4);
        assertTrue(BuildPlan.last() < BuildPlan.MERGE + 46, "блоки летят дольше, чем растёт машина");
    }
}
