package arcanum;

import arcanum.underside.logic.BuildMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Геометрия построек Изнанки (п. 4.100): выбор пола, повороты плана, винтовая лестница, круг башни, подбрюшье. */
class BuildMathTest {
    @Test
    void floorIsTheMedianOfAFlatSpot() {
        assertEquals(101, BuildMath.floor(new int[]{100, 103, 101, 99, 101}, 4, 24));
        assertEquals(BuildMath.NO_GROUND, BuildMath.floor(new int[]{100, 106, 101}, 4, 24), "склон круче разброса");
        assertEquals(BuildMath.NO_GROUND, BuildMath.floor(new int[]{100, 0, 101}, 200, 24), "край острова над пустотой");
        assertEquals(BuildMath.NO_GROUND, BuildMath.floor(new int[0], 4, 24));
    }

    @Test
    void rotationTurnsThePlanByQuarters() {
        assertArrayEquals(new int[]{3, -5}, BuildMath.rotate(3, -5, 0));
        assertArrayEquals(new int[]{5, 3}, BuildMath.rotate(3, -5, 1));
        assertArrayEquals(new int[]{-3, 5}, BuildMath.rotate(3, -5, 2));
        assertArrayEquals(new int[]{-5, -3}, BuildMath.rotate(3, -5, 3));
        assertArrayEquals(BuildMath.rotate(3, -5, 1), BuildMath.rotate(3, -5, 5), "поворот по модулю 4");
        // фасад (−z плана) после поворотов смотрит на север, восток, юг, запад
        assertArrayEquals(new int[]{0, -1}, BuildMath.rotate(0, -1, 0));
        assertArrayEquals(new int[]{1, 0}, BuildMath.rotate(0, -1, 1));
        assertArrayEquals(new int[]{0, 1}, BuildMath.rotate(0, -1, 2));
        assertArrayEquals(new int[]{-1, 0}, BuildMath.rotate(0, -1, 3));
    }

    @Test
    void spiralStairsClimbAroundThePillar() {
        for (int i = 0; i < 24; i++) {
            int[] s = BuildMath.spiralStep(i), n = BuildMath.spiralStep(i + 1);
            assertTrue(Math.max(Math.abs(s[0]), Math.abs(s[1])) == 1, "ступень вокруг столба: " + i);
            assertEquals(n[0] - s[0], s[2], "ход к следующей ступени по x: " + i);
            assertEquals(n[1] - s[1], s[3], "ход по z: " + i);
            assertEquals(1, Math.abs(s[2]) + Math.abs(s[3]), "соседние ступени — через сторону, не по диагонали: " + i);
        }
        assertArrayEquals(BuildMath.spiralStep(3), BuildMath.spiralStep(11), "виток — восемь ступеней");
    }

    @Test
    void towerRingIsOneBlockThickAndSymmetric() {
        double r = 4;
        assertEquals(2, BuildMath.towerCell(0, 0, r));
        assertEquals(1, BuildMath.towerCell(4, 0, r));
        assertEquals(1, BuildMath.towerCell(3, 3, r), "углы круга — тоже стена");
        assertEquals(0, BuildMath.towerCell(5, 0, r));
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++) {
                int c = BuildMath.towerCell(x, z, r);
                assertEquals(c, BuildMath.towerCell(-x, z, r));
                assertEquals(c, BuildMath.towerCell(z, x, r));
                if (c == 2) // внутри — со всех четырёх сторон стена или пол, но не пустота: кольцо без дыр
                    for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
                        assertTrue(BuildMath.towerCell(x + d[0], z + d[1], r) > 0, "дыра в стене у " + x + "," + z);
            }
    }

    @Test
    void plinthIsDeepUnderTheMiddleAndShallowAtTheEdge() {
        assertEquals(12, BuildMath.plinthDepth(0, 8, 12));
        assertEquals(2, BuildMath.plinthDepth(8, 8, 12));
        assertEquals(2, BuildMath.plinthDepth(20, 8, 12), "за краем — не меньше двух");
        int prev = 99;
        for (double d = 0; d <= 8; d += 0.5) {
            int k = BuildMath.plinthDepth(d, 8, 12);
            assertTrue(k <= prev, "к краю мельче");
            prev = k;
        }
    }

    @Test
    void hashIsStableAndInRange() {
        double a = BuildMath.hash01(42, 10, 64, -7);
        assertEquals(a, BuildMath.hash01(42, 10, 64, -7));
        assertTrue(a >= 0 && a < 1);
        int low = 0;
        for (int x = 0; x < 1000; x++) if (BuildMath.hash01(7, x, 0, 0) < 0.5) low++;
        assertTrue(low > 400 && low < 600, "равномерно: " + low);
    }

    /** Этажи башни любой высоты: от 5 до 7 блоков, верхний пол — на высоте башни; окно не выше потолка (п. 4.162). */
    @Test
    void towerStoreysAreTallEnough() {
        for (int h = 11; h <= 24; h++) {
            int[] f = BuildMath.towerFloors(h);
            assertEquals(h, f[f.length - 1]);
            for (int i = 0; i < f.length; i++) {
                int low = i == 0 ? 0 : f[i - 1], room = f[i] - low;
                assertTrue(room >= 5 && room <= 7, "башня " + h + ": этаж " + i + " высотой " + room);
                int w = BuildMath.windowRow(low, f[i]);
                assertTrue(w >= low + 1 && w + 1 < f[i], "башня " + h + ": окно этажа " + i + " на " + w);
            }
        }
        assertEquals(-1, BuildMath.windowRow(10, 12), "в щели окон нет");
    }
}
