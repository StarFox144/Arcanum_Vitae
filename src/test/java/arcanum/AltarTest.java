package arcanum;

import arcanum.ritual.logic.AltarMath;
import arcanum.ritual.logic.AltarMath.Failure;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты формул алтаря (раздел 11.3–11.4 плана). */
class AltarTest {

    @Test
    void symmetryRewardsPairsAndPunishesLoners() {
        assertEquals(0, AltarMath.symmetry(List.of()), 1e-9);
        assertEquals(2, AltarMath.symmetry(List.of(new int[]{3, 0}, new int[]{-3, 0})), 1e-9, "одна пара");
        assertEquals(4, AltarMath.symmetry(List.of(new int[]{3, 0}, new int[]{-3, 0}, new int[]{0, 3}, new int[]{0, -3})), 1e-9);
        assertEquals(-3, AltarMath.symmetry(List.of(new int[]{3, 0})), 1e-9, "одиночка");
        assertEquals(-1, AltarMath.symmetry(List.of(new int[]{3, 0}, new int[]{-3, 0}, new int[]{2, 2})), 1e-9, "пара и одиночка");
        assertEquals(-6, AltarMath.symmetry(List.of(new int[]{3, 0}, new int[]{-3, 1})), 1e-9,
                "сдвинутые на клетку — не пара, а два одиночки");
    }

    @Test
    void onlyMirroredStabilizersCountAndAreCapped() {
        // Две свечи напротив друг друга (по 0.5) и одинокий череп.
        double s = AltarMath.stabilizers(List.of(new int[]{4, 0, 0, 1}, new int[]{-4, 0, 0, 1}, new int[]{0, 1, 4, 2}));
        assertEquals(1.0, s, 1e-9);
        // Череп напротив свечи — разная сила, не пара.
        assertEquals(0, AltarMath.stabilizers(List.of(new int[]{4, 0, 0, 2}, new int[]{-4, 0, 0, 1})), 1e-9);
        // 10 пар кристаллов Порядка (по 2) — упираются в потолок 12.
        java.util.ArrayList<int[]> many = new java.util.ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            many.add(new int[]{i, 0, 5, 4});
            many.add(new int[]{-i, 0, -5, 4});
            many.add(new int[]{5, 1, i, 4});
            many.add(new int[]{-5, 1, -i, 4});
        }
        assertEquals(AltarMath.STABILIZER_MAX, AltarMath.stabilizers(many), 1e-9);
    }

    @Test
    void stabilityFormulaAndFailChance() {
        assertEquals(10 + 4 + 2 - 5 - 1, AltarMath.stability(4, 2, 5, 20), 1e-9);
        assertEquals(0, AltarMath.failChance(10), 1e-12, "при S ≥ 10 сбоев нет");
        assertEquals(0, AltarMath.failChance(25), 1e-12);
        assertEquals(0.125, AltarMath.failChance(5), 1e-12);
        assertEquals(0.25, AltarMath.failChance(-20), 1e-12, "не больше 25 % в секунду");
    }

    @Test
    void durationGrowsWithEssences() {
        assertEquals(100, AltarMath.durationTicks(0));
        assertEquals(100 + 4 * 20, AltarMath.durationTicks(18), "18 единиц — +4 секунды");
    }

    @Test
    void failureWeightsFollowTable11_4() {
        Map<Failure, Integer> calm = new EnumMap<>(Failure.class);
        Map<Failure, Integer> wild = new EnumMap<>(Failure.class);
        int n = 100_000;
        for (int i = 0; i < n; i++) {
            double roll = (i + 0.5) / n;
            calm.merge(Failure.pick(roll, 0), 1, Integer::sum);
            wild.merge(Failure.pick(roll, -10), 1, Integer::sum);
        }
        assertFalse(calm.containsKey(Failure.CATASTROPHE), "катастрофа только при S < −5");
        assertTrue(wild.containsKey(Failure.CATASTROPHE));
        assertEquals(0.30, wild.get(Failure.SCATTER) / (double) n, 0.001);
        assertEquals(0.03, wild.get(Failure.CATASTROPHE) / (double) n, 0.001);
        assertEquals(30 / 97.0, calm.get(Failure.SCATTER) / (double) n, 0.001, "без катастрофы веса нормируются на 97");
    }

    @Test
    void burstAndStrikeRanges() {
        assertEquals(10, AltarMath.burst(0), 1e-9);
        assertEquals(30, AltarMath.burst(1), 1e-9);
        assertEquals(4f, AltarMath.strike(0), 1e-6);
        assertEquals(8f, AltarMath.strike(1), 1e-6);
    }
}
