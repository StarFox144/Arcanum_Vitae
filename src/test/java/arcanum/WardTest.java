package arcanum;

import arcanum.logistics.logic.JarMath;
import arcanum.ward.logic.WardMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты защиты от Скверны тира 2 (раздел 15, п. 4.10 плана). */
class WardTest {

    @Test
    void totemTakesProportionallyUpToRate() {
        double[] take = WardMath.absorb(new double[]{100, 50, 0, 50}, WardMath.perStep(1), 500);
        assertArrayEquals(new double[]{0.25, 0.125, 0, 0.125}, take, 1e-9, "самый грязный чанк отдаёт больше всех");
        double sum = 0;
        for (double t : take) sum += t;
        assertEquals(WardMath.TOTEM_RATE, sum, 1e-9, "всего 0.5 в секунду со всей площади");
    }

    @Test
    void totemIsLimitedByRoomAndSupply() {
        double[] byRoom = WardMath.absorb(new double[]{10, 10}, 0.5, 0.2);
        assertEquals(0.2, byRoom[0] + byRoom[1], 1e-9, "не больше свободного места");
        double[] bySupply = WardMath.absorb(new double[]{0.04, 0.06, -3}, 0.5, 500);
        assertArrayEquals(new double[]{0.04, 0.06, 0}, bySupply, 1e-9, "почти чистые чанки отдают всё, но не уходят в минус");
        assertArrayEquals(new double[]{0, 0}, WardMath.absorb(new double[]{5, 5}, 0.5, 0), 1e-9, "полный тотем не берёт");
    }

    @Test
    void totemTimings() {
        assertEquals(1000, WardMath.TOTEM_CAPACITY / WardMath.perStep(1), 1e-9, "полный тотем — ~17 минут в очень грязной зоне");
        assertEquals(5 * 60 * 20, WardMath.BURST_TICKS, "полный тотем лопается через 5 минут");
        assertEquals(9, (2 * WardMath.TOTEM_RADIUS + 1) * (2 * WardMath.TOTEM_RADIUS + 1), "площадь 3×3 чанка");
        assertTrue(WardMath.full(WardMath.TOTEM_CAPACITY));
        assertFalse(WardMath.full(WardMath.TOTEM_CAPACITY - 1));
    }

    @Test
    void dischargeGivesHalfAndReturnsTheRest() {
        assertEquals(JarMath.CAPACITY, WardMath.dischargeYield(WardMath.TOTEM_CAPACITY), "полный тотем — ровно одна банка Скверны");
        assertEquals(10, WardMath.dischargeYield(21.9));
        assertEquals(0, WardMath.dischargeYield(-5));
        assertEquals(20, WardMath.dischargeLeftover(10), 1e-9, "невлезшая эссенция возвращается Скверной в исходном объёме");
    }

    @Test
    void wardBlocksOnlyIncomingBlight() {
        assertEquals(0, WardMath.warded(1.5, true, false), "в чанк с оберегом не приходит");
        assertEquals(-1.5, WardMath.warded(-1.5, true, false), "из чанка с оберегом уходит");
        assertEquals(0, WardMath.warded(-1.5, false, true), "к соседу с оберегом не уходит");
        assertEquals(1.5, WardMath.warded(1.5, false, true), "от соседа с оберегом приходит");
        assertEquals(0, WardMath.warded(2, true, true));
    }
}
