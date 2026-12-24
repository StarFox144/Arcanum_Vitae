package arcanum;

import arcanum.machine.logic.ArmMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Руки Сборочного стана и нить нитевода (п. 4.133). */
class ArmTest {
    /** Рука достаёт до любой точки в пределах длины, кисть смотрит вниз, локоть сгибается вверх. */
    @Test
    void handReachesThePoint() {
        for (double x = -20; x <= 20; x += 2.5) for (double y = -8; y <= 10; y += 2) for (double z = -22; z <= -3; z += 2.5) {
            double len = Math.sqrt(x * x + y * y + z * z);
            if (len > ArmMath.UPPER + ArmMath.FORE - 0.5 || len < 2) continue;
            var p = ArmMath.solve(x, y, z);
            double[] w = ArmMath.wrist(p);
            String at = x + " " + y + " " + z;
            assertEquals(x, w[0], 1e-3, at);
            assertEquals(y, w[1], 1e-3, at);
            assertEquals(z, w[2], 1e-3, at);
            assertEquals(0, p.pitch() + p.elbow() + p.hand(), 1e-5, "кисть не отвесна: " + at);
            assertTrue(p.elbow() <= 0, "локоть вниз: " + at);
        }
    }

    /** До слишком далёкой точки рука только тянется: направление верное, звенья не рвутся. */
    @Test
    void farPointOnlyStretches() {
        double[] w = ArmMath.wrist(ArmMath.solve(30, 10, -40));
        double len = Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
        assertTrue(len <= ArmMath.UPPER + ArmMath.FORE && len > ArmMath.UPPER + ArmMath.FORE - 1, "длина " + len);
        assertEquals(30.0 / 40, -w[0] / w[2], 1e-3);
    }

    /** Детали сносят по очереди, к началу шитья все в середине; нить не касается пола и едет с одной скоростью. */
    @Test
    void partsComeInTurnAndThreadHangs() {
        for (int n = 1; n <= 6; n++) for (int i = 0; i < n; i++) {
            assertEquals(1, ArmMath.carried(ArmMath.GATHER, i, n), 1e-4);
            assertEquals(0, ArmMath.carried(ArmMath.GATHER * i / n, i, n), 1e-4);
        }
        for (int d = 1; d <= 16; d++) {
            assertTrue(ArmMath.sag(d) <= 0.9 && ArmMath.sag(d) >= ArmMath.sag(d - 1), "провис " + d);
            assertTrue(ArmMath.ride(d) >= 6 && Math.abs(ArmMath.ride(16) - 73) <= 1);
        }
    }
}
