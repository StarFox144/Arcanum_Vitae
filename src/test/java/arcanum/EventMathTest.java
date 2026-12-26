package arcanum;

import arcanum.event.logic.EventMath;
import arcanum.event.logic.EventMath.Kind;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** События мира (п. 4.142): жребий, небо, кратер, волны багровой ночи. */
class EventMathTest {
    /** Тысяча лет расписания: событие раз в 2,5–4,5 дня, подряд не повторяется, багровая ночь — только в мире со Скверной. */
    @Test
    void scheduleIsSteady() {
        for (boolean dark : new boolean[]{false, true}) {
            Random r = new Random(4142);
            Map<Kind, Integer> seen = new EnumMap<>(Kind.class);
            Kind last = null;
            int quiet = 0, events = 0, days = 100000;
            for (int d = 0; d < days; d++) {
                if (r.nextDouble() >= EventMath.chance(quiet, 1)) {
                    quiet++;
                    continue;
                }
                Kind k = EventMath.pick(r.nextDouble(), last, dark);
                assertNotEquals(last, k, "дважды подряд");
                seen.merge(k, 1, Integer::sum);
                last = k;
                quiet = 0;
                events++;
            }
            double every = days / (double) events;
            assertTrue(every > 2.5 && every < 4.5, "событие раз в " + every + " дня");
            assertEquals(dark, seen.containsKey(Kind.CRIMSON));
            for (int n : seen.values()) assertTrue(n > events * 0.15, "редкое событие: " + seen);
        }
        assertEquals(0, EventMath.chance(5, 0), "частота 0 выключает");
        assertTrue(EventMath.chance(100, 10) <= 0.75);
    }

    /** Буря кончается засветло, ночные события — до рассвета и начинаются, когда уже темно. */
    @Test
    void eventsFitTheirTimeOfDay() {
        for (double roll : new double[]{0, 0.5, 1}) {
            assertTrue(EventMath.start(Kind.STORM, roll) >= 0 && EventMath.start(Kind.STORM, roll) + Kind.STORM.length <= 12000, "буря — днём");
            for (Kind k : new Kind[]{Kind.STARFALL, Kind.CRIMSON}) {
                int t = EventMath.start(k, roll);
                assertTrue(t >= 13000 && t + k.length <= 23000, k + " не успевает до рассвета");
            }
        }
    }

    @Test
    void skyFadesSmoothly() {
        int n = Kind.STORM.length;
        assertEquals(0, EventMath.strength(0, n));
        assertEquals(0, EventMath.strength(n, n));
        assertEquals(1, EventMath.strength(n / 2.0, n), 1e-9);
        double was = 0;
        for (int t = 0; t <= n; t++) {
            double now = EventMath.strength(t, n);
            assertTrue(Math.abs(now - was) < 0.01 && now >= 0 && now <= 1, "скачок на такте " + t);
            was = now;
        }
    }

    /** Чаша: глубже всего посередине, к краю мельчает, за краем земля цела. */
    @Test
    void craterIsABowl() {
        for (double noise : new double[]{0, 0.5, 1}) {
            int was = EventMath.crater(0, noise);
            assertEquals(3, was);
            for (double d = 0; d < 6; d += 0.1) {
                int now = EventMath.crater(d, noise);
                assertTrue(now <= was && now >= 0, "яма растёт к краю");
                was = now;
            }
            assertEquals(0, EventMath.crater(EventMath.CRATER_R, noise));
        }
    }

    /** Волны растут от первой к последней и от числа защитников; ревенант — только в последней. */
    @Test
    void wavesGrow() {
        for (int players = 1; players <= 6; players++) {
            int was = 0;
            for (int i = 0; i < EventMath.WAVES; i++) {
                EventMath.Wave w = EventMath.wave(i, players);
                assertTrue(w.total() > was, "волна " + i + " не больше прежней: " + w);
                assertEquals(i == EventMath.WAVES - 1, w.revenants() > 0);
                assertTrue(w.total() >= EventMath.wave(i, Math.max(1, players - 1)).total());
                was = w.total();
            }
            assertTrue(was <= 24, "на " + players + " защитников слишком много: " + was);
        }
    }

    /** Одинокий зверь у стены не гасит сердце раньше, чем за полминуты; целая последняя волна — за считаные секунды. */
    @Test
    void heartHoldsForAWhile() {
        double lone = EventMath.RESOLVE / (double) EventMath.bite(20) * EventMath.GNAW / 20;
        assertTrue(lone >= 30, "зверь гасит сердце за " + lone + " с");
        assertTrue(EventMath.bite(80) > EventMath.bite(30) && EventMath.bite(30) > EventMath.bite(10));
        // вся ночь вмещает осаду: четыре волны и передышки до предела
        assertTrue(EventMath.WAVES * (EventMath.WAVE_LIMIT + EventMath.PAUSE) < Kind.CRIMSON.length);
    }
}
