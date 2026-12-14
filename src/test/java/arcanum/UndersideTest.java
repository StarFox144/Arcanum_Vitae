package arcanum;

import arcanum.underside.logic.UndersideMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Формы декора Изнанки (п. 4.99): профиль шпиля, профиль островка, запретные места у арен боссов. */
class UndersideTest {
    @Test
    void spireTapersToAPointWithAFlaredRoot() {
        double base = 2.0;
        assertTrue(UndersideMath.spireRadius(base, 0) > base, "у земли корень шире основания");
        double prev = UndersideMath.spireRadius(base, 0.15);
        for (double t = 0.2; t <= 1.0001; t += 0.05) {
            double r = UndersideMath.spireRadius(base, t);
            assertTrue(r <= prev + 1e-9, "выше — не шире: t=" + t);
            prev = r;
        }
        assertEquals(0.45, UndersideMath.spireRadius(base, 1), 1e-9, "острие — хотя бы один блок");
        assertEquals(UndersideMath.spireRadius(base, 0), UndersideMath.spireRadius(base, -1), 1e-9, "t обрезается к 0…1");
    }

    @Test
    void isletIsAnInvertedDome() {
        double r = 3.5;
        int depth = 5;
        assertEquals(r, UndersideMath.isletRadius(r, 0, depth), 1e-9);
        double prev = r;
        for (int k = 1; k <= depth; k++) {
            double rk = UndersideMath.isletRadius(r, k, depth);
            assertTrue(rk < prev && rk > 0, "сужается книзу: k=" + k);
            prev = rk;
        }
        assertEquals(0, UndersideMath.isletRadius(r, depth + 1, depth), 1e-9, "ниже дна — пусто");
    }

    @Test
    void bossArenasStayClear() {
        assertTrue(UndersideMath.reserved(0, 0), "Сердце");
        assertTrue(UndersideMath.reserved(40, -30), "у Сердца");
        assertTrue(UndersideMath.reserved(640, 640), "Чертог Матери");
        assertTrue(UndersideMath.reserved(-640, 700), "Собор Хора");
        assertFalse(UndersideMath.reserved(300, 0), "обычная Изнанка");
        assertFalse(UndersideMath.reserved(640, 800), "за краем Чертога");
    }
}
