package arcanum;

import arcanum.boss.logic.BossMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты Стража Порога (19.1, п. 4.25 плана). */
class BossTest {

    @Test
    void phases() {
        assertEquals(1, BossMath.phase(300, 300));
        assertEquals(1, BossMath.phase(181, 300), "выше 60 % — фаза 1");
        assertEquals(2, BossMath.phase(180, 300), "60 % — уже фаза 2");
        assertEquals(2, BossMath.phase(76, 300));
        assertEquals(3, BossMath.phase(75, 300), "25 % — фаза 3");
        assertEquals(3, BossMath.phase(1, 300));
    }

    @Test
    void healthScaling() {
        assertEquals(300f, BossMath.scaledHealth(300, 1, 1.0), 1e-4, "один игрок — 300");
        assertEquals(450f, BossMath.scaledHealth(300, 2, 1.0), 1e-4, "+50 % за каждого лишнего");
        assertEquals(600f, BossMath.scaledHealth(300, 3, 1.0), 1e-4);
        assertEquals(150f, BossMath.scaledHealth(300, 1, 0.5), 1e-4, "множитель конфига");
        assertEquals(300f, BossMath.scaledHealth(300, 0, 1.0), 1e-4, "никого — как один");
    }

    /** Руны — 8 разных клеток на кольце радиуса 6 (их же структура выкладывает резной плиткой). */
    @Test
    void runeRing() {
        Set<String> cells = new HashSet<>();
        for (int i = 0; i < BossMath.RUNE_COUNT; i++) {
            int[] o = BossMath.runeOffset(i);
            double d = Math.hypot(o[0], o[1]);
            assertTrue(d > 5 && d < 7, "руна на кольце: " + d);
            assertTrue(cells.add(o[0] + "," + o[1]), "руны не совпадают");
        }
        assertEquals(8, cells.size());
        assertTrue(BossMath.ANCHOR_OFFSET * Math.sqrt(2) < 11.4, "якоря — внутри арены радиуса 11");
    }

    /** Разложение поворота кости на углы (п. 4.118): и за прямым углом, и ровно на нём (лепестки по бокам юбки) — тот же поворот. */
    @Test
    void boneAnglesKeepTheTurn() {
        for (int y = -180; y <= 360; y += 15) for (int x = -170; x <= 170; x += 17) for (int z = -170; z <= 170; z += 34) {
            double[] q = turn(Math.toRadians(x), Math.toRadians(y), Math.toRadians(z));
            double[] a = BossMath.angles(q[0], q[1], q[2], q[3], Math.toRadians(z));
            double[] b = turn(a[0], a[1], a[2]);
            double dot = Math.abs(q[0] * b[0] + q[1] * b[1] + q[2] * b[2] + q[3] * b[3]);
            assertTrue(Math.toDegrees(2 * Math.acos(Math.min(1, dot))) < 0.3, "x " + x + ", y " + y + ", z " + z);
        }
    }

    /** Кватернион (x, y, z, w) поворота Rz · Ry · Rx. */
    private static double[] turn(double x, double y, double z) {
        double sx = Math.sin(x / 2), cx = Math.cos(x / 2), sy = Math.sin(y / 2), cy = Math.cos(y / 2), sz = Math.sin(z / 2), cz = Math.cos(z / 2);
        return new double[]{sx * cy * cz - cx * sy * sz, cx * sy * cz + sx * cy * sz, cx * cy * sz - sx * sy * cz, cx * cy * cz + sx * sy * sz};
    }
}
