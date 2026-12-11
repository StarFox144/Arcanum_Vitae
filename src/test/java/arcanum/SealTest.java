package arcanum;

import arcanum.golem.SealKind;
import arcanum.golem.logic.SealMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Модульные тесты печатей-меток (16.4, п. 4.19 плана). */
class SealTest {

    @Test
    void keepAndRequest() {
        assertEquals(8, SealMath.extractable(10, 2), "отправка оставляет N");
        assertEquals(0, SealMath.extractable(2, 5), "меньше N — брать нечего");
        assertEquals(10, SealMath.extractable(10, -3), "отрицательное N — как 0");
        assertEquals(3, SealMath.need(0, 3));
        assertEquals(0, SealMath.need(7, 3), "запрос уже выполнен");
    }

    @Test
    void zoneFromCorners() {
        int[] box = SealMath.zone(new int[][]{{10, 64, 20}, {0, 66, 5}}, 10, 2, 3);
        assertArrayEquals(new int[]{0, 62, 5, 10, 69, 20}, box, "рамка по углам; по высоте −2…+3 от печатей");
        assertArrayEquals(new int[]{-10, 62, -10, 10, 67, 10}, SealMath.zone(new int[][]{{0, 64, 0}}, 10, 2, 3),
                "одна печать — квадрат вокруг неё");
        int[] big = SealMath.zone(new int[][]{{0, 64, 0}, {100, 64, 3}}, 10, 2, 3);
        assertEquals(SealMath.MAX_ZONE_SIDE - 1, big[3] - big[0], "сторона обрезается до 48");
        assertEquals(3, big[5], "короткая сторона не меняется");
        assertNull(SealMath.zone(new int[0][], 10, 2, 3));
    }

    @Test
    void receiveChoice() {
        assertEquals(1, SealMath.bestReceive(new int[]{0, 5, 3}, new double[]{1, 50, 2}), "высший приоритет важнее расстояния");
        assertEquals(2, SealMath.bestReceive(new int[]{4, 4, 4}, new double[]{9, 5, 1}), "при равенстве — ближайшая");
        assertEquals(2, SealMath.bestReceive(new int[]{-1, -1, 0}, new double[]{1, 1, 99}), "неподходящие пропускаются");
        assertEquals(-1, SealMath.bestReceive(new int[]{-1}, new double[]{1}));
    }

    @Test
    void kindRanges() {
        assertEquals(9, SealKind.RECEIVE.clamp(15), "приоритет 0–9");
        assertEquals(0, SealKind.RECEIVE.clamp(-4));
        assertEquals(1, SealKind.REQUEST.clamp(0), "запрос — хотя бы 1");
        assertEquals(999, SealKind.SEND.clamp(5000));
        assertEquals(16, SealKind.REQUEST.defaultValue);
        assertEquals(16, SealMath.CHANNELS, "16 цветов красителя");
    }
}
