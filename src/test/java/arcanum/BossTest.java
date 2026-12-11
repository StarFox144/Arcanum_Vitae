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
}
