package arcanum;

import arcanum.boss.logic.MageMath;
import arcanum.world.places.logic.CryptMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Склеп безумного мага (п. 4.140): лестница, зал и колонны сходятся с боем. */
class CryptTest {
    @Test
    void stairsReachTheHallFloor() {
        int y = 0;
        for (int s = 0; s < CryptMath.SIDES; s++) {
            for (int j = 0; j < CryptMath.STEPS; j++) {
                CryptMath.Step t = CryptMath.step(s, j);
                assertEquals(y, t.y(), "каждая ступень на блок ниже: " + s + "/" + j);
                y--;
                assertEquals(1, Math.max(Math.abs(t.px()), Math.abs(t.pz())), "перила — вокруг середины колодца");
                assertEquals(2, Math.max(Math.abs(t.ax()), Math.abs(t.az())));
                assertEquals(3, Math.max(Math.abs(t.bx()), Math.abs(t.bz())));
                int[] d = {1, 0, 0, 1, -1, 0, 0, -1};
                if (j > 0) {
                    CryptMath.Step p = CryptMath.step(s, j - 1);
                    assertEquals(p.ax() + d[t.dir() * 2], t.ax(), "спуск идёт по dir");
                    assertEquals(p.az() + d[t.dir() * 2 + 1], t.az());
                }
            }
            assertEquals(-3 * (s + 1), y, "после марша — площадка");
        }
        assertEquals(-CryptMath.DEPTH, y, "последняя площадка — пол зала");
        assertArrayEquals(new int[]{-1, -1}, CryptMath.landing(CryptMath.SIDES - 1), "два полных витка: внизу тот же угол");
        assertArrayEquals(new int[]{1, -1}, CryptMath.landing(0));
        // над каждой ступенью — рост с запасом: следующий марш той же стороны на 12 ниже
        assertEquals(12, CryptMath.step(0, 0).y() - CryptMath.step(4, 0).y());
        // выход в коридор (z > 0) — под последним маршем той стороны остаётся три клетки
        for (int j = 0; j < 3; j++) assertTrue(CryptMath.step(6, j).y() - (-CryptMath.DEPTH) >= 4, "под маршем можно пройти");
    }

    @Test
    void hallFitsTheFight() {
        assertTrue(CryptMath.HALL_R >= MageMath.ARENA, "Хоровод умещается в зал");
        for (int h = 1; h <= CryptMath.HALL_WALL; h++) assertEquals(2, CryptMath.hall(h, MageMath.ARENA));
        for (int h = 1; h <= 9; h++) assertEquals(2, CryptMath.hall(h, MageMath.ROAM), "маг летает, не задевая свода: " + h);
        assertEquals(1, CryptMath.hall(0, 0));
        // оболочка сплошная: внутренняя клетка никогда не соседствует с наружной
        for (int h = 0; h < 16; h++)
            for (int x = 0; x <= 17; x++)
                for (int z = 0; z <= 17; z++) {
                    if (CryptMath.hall(h, Math.hypot(x, z)) != 2) continue;
                    assertNotEquals(0, CryptMath.hall(h + 1, Math.hypot(x, z)), "дыра в своде " + x + " " + h + " " + z);
                    assertNotEquals(0, CryptMath.hall(h, Math.hypot(x + 1, z)));
                    assertNotEquals(0, CryptMath.hall(h, Math.hypot(x, z + 1)));
                }
        // колонны: не у входа, не на пути мага и не вплотную к стене
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < CryptMath.PILLARS; i++) {
            int[] p = CryptMath.pillar(i);
            for (int dx = 0; dx < 2; dx++)
                for (int dz = 0; dz < 2; dz++) {
                    assertTrue(seen.add((p[0] + dx) + " " + (p[1] + dz)));
                    double near = Math.hypot(Math.max(0, Math.abs(p[0] + dx) - 0.5), Math.max(0, Math.abs(p[1] + dz) - 0.5));
                    assertTrue(near > MageMath.ROAM - 0.6, "колонна " + i + " мешает магу: " + near);
                    assertTrue(Math.hypot(p[0] + dx, p[1] + dz) < CryptMath.HALL_R - 0.6, "за колонной можно пройти");
                    assertFalse(Math.abs(p[0] + dx) <= 2 && p[1] + dz < 0, "вход свободен");
                }
        }
    }

    @Test
    void everythingIsInsideTheBox() {
        for (int h = -1; h < 20; h++)
            for (int d = 0; d < 20; d++) {
                if (CryptMath.hall(h, d) == 0) continue;
                assertTrue(d <= CryptMath.HALF_X && CryptMath.HALL_Z + d <= CryptMath.BACK);
                assertTrue(h - CryptMath.DEPTH >= -CryptMath.BELOW && h - CryptMath.DEPTH < -4, "свод зала — под землёй");
            }
        for (int y = 1; y < 24; y++) if (CryptMath.rotunda(y, 0) != 0) assertTrue(y < CryptMath.TOP);
        assertEquals(1, CryptMath.rotunda(3, 8), "стена ротонды");
        assertEquals(2, CryptMath.rotunda(3, 7), "вокруг колодца можно пройти");
    }

    @Test
    void baysAndSpiral() {
        assertEquals(0, CryptMath.bay(CryptMath.angle(0, -12)), "вход — к лестнице");
        assertEquals(3, CryptMath.bay(CryptMath.angle(12, 0)));
        assertEquals(6, CryptMath.bay(CryptMath.angle(0, 12)));
        assertEquals(9, CryptMath.bay(CryptMath.angle(-12, 0)));
        assertEquals(0, CryptMath.off(CryptMath.angle(12, 0), 12), 1e-9);
        int dark = 0, all = 0;
        for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) if (Math.hypot(x, z) <= 11.2) {
            all++;
            if (CryptMath.spiral(x, z)) dark++;
        }
        assertTrue(dark > all * 0.2 && dark < all * 0.4, "спираль — линия, а не пол: " + dark + "/" + all);
        assertFalse(CryptMath.gap(CryptMath.ROTUNDA_WALL, CryptMath.GAP, 0.5), "стена под провалом цела");
        assertTrue(CryptMath.gap(CryptMath.ROTUNDA_WALL + 3, CryptMath.GAP, 0.5));
        assertFalse(CryptMath.gap(CryptMath.ROTUNDA_WALL + 3, CryptMath.GAP + 180, 0.5));
    }
}
