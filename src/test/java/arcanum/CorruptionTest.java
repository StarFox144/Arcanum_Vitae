package arcanum;

import arcanum.aura.logic.CorruptionMath;
import arcanum.aura.logic.CorruptionMath.Stage;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты формул Скверны (раздел 13 плана, правка п. 2.9 v1.1). */
class CorruptionTest {

    @Test
    void stagesFollowTable13_2() {
        assertEquals(Stage.CLEAN, CorruptionMath.stage(14, 150));
        assertEquals(Stage.SPOTS, CorruptionMath.stage(15, 150));
        assertEquals(Stage.POLLUTED, CorruptionMath.stage(45, 150));
        assertEquals(Stage.ROT, CorruptionMath.stage(90, 150));
        assertEquals(Stage.BREACH, CorruptionMath.stage(150, 150));
        assertTrue(Stage.ROT.atLeast(Stage.POLLUTED) && !Stage.SPOTS.atLeast(Stage.POLLUTED));
    }

    /** Скверна течёт только от большего к меньшему и только из чанка с r &gt; 0.3. */
    @Test
    void spreadOnlyFromHeavilyBlightedChunks() {
        assertTrue(CorruptionMath.spread(100, 150, 0, 150, 1) < 0, "из A в B");
        assertTrue(CorruptionMath.spread(0, 150, 100, 150, 1) > 0, "из B в A");
        assertEquals(0, CorruptionMath.spread(40, 150, 0, 150, 1), 1e-12, "r = 0.27 — не течёт");
        assertEquals(-1.0, CorruptionMath.spread(100, 150, 0, 150, 1), 1e-9, "коэффициент 0.01 за цикл");
        assertEquals(-4.0, CorruptionMath.spread(100, 150, 0, 150, 100), 1e-9, "не больше 4 циклов за раз");
    }

    /** Как и эфир, Скверна при распространении сохраняется: ребра в любом порядке. */
    @Test
    void spreadConservesCorruption() {
        int n = 6;
        double[][] c = new double[n][n];
        double cap = 150;
        Random rnd = new Random(11);
        double before = 0;
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) { c[x][z] = rnd.nextDouble() * 200; before += c[x][z]; }
        for (int round = 0; round < 300; round++) {
            for (int k = 0; k < 2 * n * n; k++) {
                int x = rnd.nextInt(n), z = rnd.nextInt(n);
                boolean east = rnd.nextBoolean();
                int x2 = east ? x + 1 : x, z2 = east ? z : z + 1;
                if (x2 >= n || z2 >= n) continue;
                double d = CorruptionMath.spread(c[x][z], cap, c[x2][z2], cap, 1 + rnd.nextDouble());
                c[x][z] += d;
                c[x2][z2] -= d;
            }
        }
        double after = 0, max = 0;
        for (double[] row : c) for (double v : row) { after += v; max = Math.max(max, v); }
        assertEquals(before, after, 1e-6);
        assertTrue(max < 200, "распространение выравнивает Скверну");
    }

    /** П. 2.9 v1.1: один Цветок Чистоты компенсирует около трёх порченых блоков. */
    @Test
    void oneFlowerOffsetsAboutThreeBlocks() {
        double three = 3 * CorruptionMath.blockPerSecond();
        assertEquals(CorruptionMath.FLOWER_PER_SECOND, three, 0.15 * CorruptionMath.FLOWER_PER_SECOND);
        assertEquals(0.02, CorruptionMath.flowerPerRandomTick() / CorruptionMath.RANDOM_TICK_SECONDS, 1e-12);
    }

    @Test
    void blockContributionIsCappedPerSecond() {
        assertEquals(0.5, CorruptionMath.capped(0.5, 0), 1e-12);
        assertEquals(0.2, CorruptionMath.capped(0.5, 0.3), 1e-12);
        assertEquals(0.0, CorruptionMath.capped(0.5, 0.5), 1e-12);
    }

    @Test
    void stageEventsHaveExpectedPeriod() {
        // 15 циклов по 2 сек = 30 сек: событие «Загрязнения» почти наверняка.
        assertEquals(1.0, CorruptionMath.chancePer(15, CorruptionMath.POLLUTE_SECONDS), 1e-12);
        assertEquals(2.0 / 30, CorruptionMath.chancePer(1, CorruptionMath.POLLUTE_SECONDS), 1e-12);
    }
}
