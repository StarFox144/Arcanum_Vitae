package arcanum;

import arcanum.warp.logic.WarpMath;
import arcanum.warp.logic.WarpMath.Event;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты Помутнения (раздел 14, п. 4.11 плана). */
class WarpTest {

    @Test
    void eventIntervalAndChanceFollowSection14() {
        assertEquals(2400, WarpMath.interval(0), "при W = 0 — 40 минут");
        assertEquals(2370, WarpMath.interval(1));
        assertEquals(300, WarpMath.interval(70), "с W = 70 — каждые 5 минут");
        assertEquals(300, WarpMath.interval(500), "не чаще 5 минут");
        assertEquals(0, WarpMath.chance(0), 1e-9);
        assertEquals(0.5, WarpMath.chance(50), 1e-9);
        assertTrue(WarpMath.chance(10) < WarpMath.chance(30));
        assertEquals(12, WarpMath.total(5, 4, 3));
        assertEquals(3, WarpMath.total(-2, 0, 3), "отрицательных слоёв не бывает");
    }

    @Test
    void eventsUnlockByThreshold() {
        assertNull(Event.pick(0.5, 4), "до W = 5 событий нет");
        for (double r = 0; r < 1; r += 0.01) {
            Event e = Event.pick(r, 5);
            assertTrue(e == Event.WHISPER || e == Event.FALSE_SHADOW, "при W = 5 — только шёпот и тени: " + e);
        }
        Map<Event, Integer> seen = new EnumMap<>(Event.class);
        for (double r = 0; r < 1; r += 0.001) seen.merge(Event.pick(r, 200), 1, Integer::sum);
        assertTrue(seen.containsKey(Event.LAPSE) && seen.containsKey(Event.CALL), "Провал и Зов готовы (п. 4.30): " + seen.keySet());
        for (double r = 0; r < 1; r += 0.001) {
            assertTrue(Event.pick(r, 79) != Event.CALL, "Зов — только с W = 80");
            assertTrue(Event.pick(r, 49) != Event.LAPSE, "Провал — только с W = 50");
        }
        assertTrue(seen.containsKey(Event.BLIND_RAGE) && seen.containsKey(Event.INSIGHT) && seen.containsKey(Event.APPARITION), "Явление с Шепчущим готово");
        assertTrue(seen.get(Event.WHISPER) > seen.get(Event.BLIND_RAGE), "лёгкие события чаще тяжёлых");
    }

    @Test
    void pickIsWeighted() {
        // При W = 15: шёпот 30, тень 25, видение 15, голод 15 — всего 85.
        assertEquals(Event.WHISPER, Event.pick(0.0, 15));
        assertEquals(Event.WHISPER, Event.pick(29.9 / 85, 15));
        assertEquals(Event.FALSE_SHADOW, Event.pick(30.1 / 85, 15));
        assertEquals(Event.VISION, Event.pick(55.1 / 85, 15));
        assertEquals(Event.MIND_HUNGER, Event.pick(0.9999, 15));
        assertEquals(Event.MIND_HUNGER, Event.pick(0.0, 15, java.util.Set.of(Event.MIND_HUNGER)));
    }

    @Test
    void compassPointsTheRightWay() {
        assertEquals(0, WarpMath.compass(0, -10), "север — к −Z");
        assertEquals(1, WarpMath.compass(10, -10));
        assertEquals(2, WarpMath.compass(10, 0), "восток — к +X");
        assertEquals(4, WarpMath.compass(0, 10));
        assertEquals(6, WarpMath.compass(-10, 0));
        assertEquals(7, WarpMath.compass(-10, -10));
    }

    @Test
    void sourcesAndCureMatchTheDoc() {
        assertEquals(2, WarpMath.RITUAL_VISION, "11.4: +2 временного");
        assertEquals(1, WarpMath.BACKLASH, "8.4: 1 временное");
        assertEquals(0.2, WarpMath.AURA_DRAW_CORRUPTION, 1e-9, "8.4: 0.2 Скверны за единицу");
        assertEquals(5, WarpMath.CLEAR_MIND, "15: −5 липкого");
        assertEquals(300, WarpMath.TEMPORARY_DECAY_SECONDS, "14.1: −1 каждые 5 минут");
    }
}
