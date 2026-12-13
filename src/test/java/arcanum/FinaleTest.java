package arcanum;

import arcanum.boss.logic.WeaverMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Финал (п. 4.29): Ткач Миров и арена Сердца Изнанки. */
class FinaleTest {
    @Test
    void weaverPhases() {
        assertEquals(1, WeaverMath.phase(800, 800));
        assertEquals(1, WeaverMath.phase(481, 800));
        assertEquals(2, WeaverMath.phase(480, 800), "60 % — уже поле Плетения");
        assertEquals(2, WeaverMath.phase(241, 800));
        assertEquals(3, WeaverMath.phase(240, 800), "30 % — эхо боссов");
        assertEquals(3, WeaverMath.phase(0, 800));
        assertEquals(3, WeaverMath.THREAD_INTERVAL.length, "частота нитей — на каждую фазу");
    }

    @Test
    void threadsCutButCanBeJumped() {
        double[] c = WeaverMath.chord(0, Math.PI); // через центр вдоль оси x
        assertEquals(WeaverMath.THREAD_RING, c[0], 1e-9);
        assertEquals(-WeaverMath.THREAD_RING, c[2], 1e-9);
        assertTrue(WeaverMath.touches(c, 0, 0.3, 0), "стоящего на нити режет");
        assertTrue(WeaverMath.touches(c, 5, -0.5, 0.2));
        assertFalse(WeaverMath.touches(c, 0, 0.3, 0.7), "перепрыгнувшего — нет");
        assertFalse(WeaverMath.touches(c, 0, 2, 0), "в стороне — нет");
        assertFalse(WeaverMath.touches(c, 15.5, 0, 0), "за концом нити — нет");
        assertEquals(5, WeaverMath.segmentDistance(0, 0, 10, 0, 5, 5), 1e-9);
        assertEquals(5, WeaverMath.segmentDistance(0, 0, 10, 0, -3, 4), 1e-9, "до ближнего конца");
        assertEquals(0, WeaverMath.segmentDistance(2, 2, 2, 2, 2, 2), 1e-9, "отрезок-точка");
    }

    @Test
    void threadsLieParallel() {
        double[] c = WeaverMath.parallelChord(0.3, 5);
        assertEquals(WeaverMath.THREAD_RING, Math.hypot(c[0], c[1]), 1e-9, "конец на окружности");
        assertEquals(WeaverMath.THREAD_RING, Math.hypot(c[2], c[3]), 1e-9);
        assertEquals(5, WeaverMath.segmentDistance(c[0], c[1], c[2], c[3], 0, 0), 1e-9, "смещение от центра");
        assertEquals(5, Math.abs(WeaverMath.across(c[0], c[1], 0.3)), 1e-9, "оба конца на одном смещении");
        assertEquals(5, Math.abs(WeaverMath.across(c[2], c[3], 0.3)), 1e-9);
        // свободное смещение — не ближе THREAD_GAP к живым нитям
        for (double roll : new double[]{0, 0.3, 0.7, 0.99}) {
            double o = WeaverMath.freeOffset(new double[]{-2, 5}, roll);
            assertTrue(Math.abs(o + 2) >= WeaverMath.THREAD_GAP && Math.abs(o - 5) >= WeaverMath.THREAD_GAP, "свободно: " + o);
            assertTrue(Math.abs(o) <= WeaverMath.THREAD_SPAN);
        }
        assertEquals(-10, WeaverMath.freeOffset(new double[0], 0), 1e-9);
        // две почти параллельные нити (ось повернулась дважды) на свободных смещениях не пересекаются на арене
        double a = 0, b = 2 * WeaverMath.THREAD_TURN;
        double[] p = WeaverMath.parallelChord(a, -2), q = WeaverMath.parallelChord(b, -2 + WeaverMath.THREAD_GAP);
        assertFalse(crosses(p, q), "нити не перекрещиваются");
    }

    /** Пересекаются ли отрезки p и q на плоскости. */
    private static boolean crosses(double[] p, double[] q) {
        double d1 = side(q[0], q[1], q[2], q[3], p[0], p[1]), d2 = side(q[0], q[1], q[2], q[3], p[2], p[3]);
        double d3 = side(p[0], p[1], p[2], p[3], q[0], q[1]), d4 = side(p[0], p[1], p[2], p[3], q[2], q[3]);
        return d1 * d2 < 0 && d3 * d4 < 0;
    }

    private static double side(double x1, double z1, double x2, double z2, double px, double pz) {
        return (x2 - x1) * (pz - z1) - (z2 - z1) * (px - x1);
    }

    @Test
    void shuttleSnareStripesAndRifts() {
        // челнок: назад — пролетев дальность или полжизни
        assertFalse(WeaverMath.shuttleTurns(5, 10));
        assertTrue(WeaverMath.shuttleTurns(WeaverMath.SHUTTLE_RANGE, 10), "пролетел дальность");
        assertTrue(WeaverMath.shuttleTurns(2, WeaverMath.SHUTTLE_LIFE / 2), "летит слишком долго");
        assertTrue(WeaverMath.SHUTTLE_REFLECT_DAMAGE > WeaverMath.SHUTTLE_DAMAGE * 4, "отбить выгодно");
        // петля
        assertTrue(WeaverMath.inSnare(0, 0, 0));
        assertTrue(WeaverMath.inSnare(1.0, 1.0, 0.3));
        assertFalse(WeaverMath.inSnare(1.5, 1.5, 0), "за краем петли");
        assertFalse(WeaverMath.inSnare(0, 0, 2), "высоко над петлёй");
        // полосы: пять, через 3 блока, между ними — безопасно
        double[] o = WeaverMath.stripeOffsets(0);
        assertEquals(WeaverMath.WARP_STRIPES, o.length);
        assertEquals(-6, o[0], 1e-9);
        assertEquals(6, o[4], 1e-9);
        assertTrue(WeaverMath.onStripe(3.2, 0, 0), "на полосе");
        assertFalse(WeaverMath.onStripe(1.5, 0, 0), "между полосами");
        assertTrue(WeaverMath.onStripe(4.2, 1, 0), "сдвиг двигает полосы");
        assertFalse(WeaverMath.onStripe(3.2, 1, 0), "и безопасный пол между ними");
        assertFalse(WeaverMath.onStripe(3, 0, 1.5), "в прыжке выше полосы");
        assertTrue(WeaverMath.WARP_GAP - 2 * WeaverMath.WARP_HALF >= 1.5, "между полосами есть где встать");
        assertEquals(WeaverMath.FLOOR_RADIUS - 0.5, WeaverMath.stripeHalfLength(0), 1e-9);
        assertEquals(0, WeaverMath.stripeHalfLength(40), 1e-9, "за краем арены полосы нет");
        // разрыв: у ядра тянет сильнее, за радиусом — нет
        assertTrue(WeaverMath.riftPull(2) > WeaverMath.riftPull(6));
        assertEquals(0, WeaverMath.riftPull(WeaverMath.RIFT_PULL + 0.5), 1e-9);
        assertTrue(WeaverMath.riftPull(6.5) < 0.1, "у края можно уйти шагом");
    }

    @Test
    void weavingFieldFitsTheArena() {
        Set<Long> cells = new HashSet<>();
        for (int k = 0; k < WeaverMath.LINKS; k++) {
            int[][] l = WeaverMath.linkCells(k);
            assertEquals(3, l.length);
            for (int[] c : l) {
                assertTrue(cells.add(((long) c[0] << 32) | (c[1] & 0xffffffffL)), "клетки не совпадают");
                double d = Math.hypot(c[0], c[1]);
                assertTrue(d <= WeaverMath.FLOOR_RADIUS - 2, "клетка на полу арены: " + d);
                assertTrue(Math.abs(c[0]) > 5 || Math.abs(c[1]) > 5, "не в поле алтаря 11×11");
                assertFalse(Math.abs(c[0]) <= 2 && c[1] >= WeaverMath.ARRIVAL[1] - 1, "не у рамки домой");
            }
            assertEquals(2, Math.abs(l[1][0] - l[0][0]) + Math.abs(l[1][1] - l[0][1]), "узел — через клетку от якоря");
            assertEquals(2, Math.abs(l[2][0] - l[1][0]) + Math.abs(l[2][1] - l[1][1]));
        }
    }

    @Test
    void altarOfTheHeartIsSymmetric() {
        Set<String> offsets = new HashSet<>();
        for (int[] p : WeaverMath.PEDESTALS) {
            double d = Math.hypot(p[0], p[1]);
            assertTrue(d >= 2 && d <= 5.5, "пьедестал в 2–5 блоках: " + d);
            offsets.add(p[0] + "," + p[1]);
        }
        for (int[] p : WeaverMath.PEDESTALS) assertTrue(offsets.contains(-p[0] + "," + -p[1]), "у каждого пьедестала есть пара напротив");
        assertEquals(8, offsets.size());
        assertTrue(WeaverMath.ORBIT_RADIUS > 5, "Ткач кружит над краем поля алтаря, не над Матрицей");
    }

    /** П. 4.98: прялка обходит круг после тления, бьёт по полу и пропускает прыгнувших. */
    @Test
    void weaverReel() {
        assertEquals(1.0, WeaverMath.reelAngle(1.0, 0), 1e-9);
        assertEquals(1.0, WeaverMath.reelAngle(1.0, WeaverMath.REEL_WARN), 1e-9, "пока тлеет — стоит");
        assertEquals(1.0 + Math.PI, WeaverMath.reelAngle(1.0, WeaverMath.REEL_WARN + WeaverMath.REEL_SWEEP / 2), 1e-9);
        assertEquals(1.0 + 2 * Math.PI, WeaverMath.reelAngle(1.0, WeaverMath.REEL_WARN + WeaverMath.REEL_SWEEP + 20), 1e-9, "ровно круг");
        assertTrue(WeaverMath.reelSweeps(0, 0.3, 5 * Math.cos(0.15), 5 * Math.sin(0.15), 0), "нить прошла по ногам");
        assertFalse(WeaverMath.reelSweeps(0, 0.3, 5 * Math.cos(1.0), 5 * Math.sin(1.0), 0), "нить ещё не дошла");
        assertFalse(WeaverMath.reelSweeps(0, 0.3, 5 * Math.cos(0.15), 5 * Math.sin(0.15), 1.2), "перепрыгнул");
        assertFalse(WeaverMath.reelSweeps(0, 0.3, 0.5, 0, 0), "у самой оси нити нет");
        assertFalse(WeaverMath.reelSweeps(0, 0.3, WeaverMath.REEL_LENGTH + 1, 0, 0), "за краем арены");
        // переход через 2π: от 6,1 до 6,5 рад задевает точку под углом 0,1
        assertTrue(WeaverMath.reelSweeps(6.1, 6.5, 5 * Math.cos(0.1), 5 * Math.sin(0.1), 0), "угол заворачивает");
        // за весь круг — задета любая точка пола в кольце
        for (int k = 0; k < 16; k++) {
            double a = k * Math.PI / 8;
            assertTrue(WeaverMath.reelSweeps(0, 2 * Math.PI, 7 * Math.cos(a), 7 * Math.sin(a), 0.2), "круг: " + k);
        }
        assertTrue(WeaverMath.REEL_CLEAR < 1.0, "перепрыгнуть можно обычным прыжком (1,25)");
    }

    /** П. 4.98: прорехи полога — одинаковы по зерну, на поле арены и не слипаются. */
    @Test
    void weaverCanopy() {
        assertEquals(2, WeaverMath.canopyCount(0));
        assertEquals(2, WeaverMath.canopyCount(1));
        assertEquals(4, WeaverMath.canopyCount(3));
        assertEquals(4, WeaverMath.canopyCount(9));
        for (int n = 2; n <= 4; n++) {
            for (long seed = 0; seed < 300; seed++) {
                double[][] h = WeaverMath.canopyHoles(seed, n);
                assertArrayEquals(h[0], WeaverMath.canopyHoles(seed, n)[0], 1e-12, "детерминировано");
                assertEquals(n, h.length);
                for (int i = 0; i < n; i++) {
                    double d = Math.hypot(h[i][0], h[i][1]);
                    assertTrue(d >= WeaverMath.CANOPY_MIN_R - 1e-9 && d <= WeaverMath.CANOPY_MAX_R + 1e-9, "радиус " + d);
                    assertTrue(d + WeaverMath.CANOPY_HOLE <= WeaverMath.FLOOR_RADIUS, "прореха на полу");
                    for (int j = i + 1; j < n; j++)
                        assertTrue(Math.hypot(h[i][0] - h[j][0], h[i][1] - h[j][1]) >= WeaverMath.CANOPY_GAP, "прорехи врозь: " + seed);
                }
            }
        }
        double[][] h = WeaverMath.canopyHoles(4242, 3);
        assertTrue(WeaverMath.inHole(h, h[1][0] + 1, h[1][1]));
        assertFalse(WeaverMath.inHole(h, 0, 0), "у алтаря прорех нет");
    }

    /** П. 4.98: игла бьёт в круг у метки и не достаёт высоко. */
    @Test
    void weaverNeedles() {
        assertTrue(WeaverMath.needleHits(0, 0, 0));
        assertTrue(WeaverMath.needleHits(1.0, 0.5, 1));
        assertFalse(WeaverMath.needleHits(1.5, 0.5, 0), "отошёл от метки");
        assertFalse(WeaverMath.needleHits(0, 0, 3), "над иглой");
        assertTrue(WeaverMath.NEEDLE_GAP * WeaverMath.NEEDLE_COUNT >= 40, "серия длится пару секунд — можно бежать");
        assertTrue(WeaverMath.NEEDLE_DELAY >= 15, "метку видно заранее");
    }
}
