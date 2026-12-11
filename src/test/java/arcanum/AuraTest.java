package arcanum;

import arcanum.aura.logic.AuraMath;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты формул ауры (раздел 7.2 плана, правка п. 2.8 v1.1). */
class AuraTest {

    /** Обмен по ребрам в любом порядке не создаёт и не уничтожает эфир (п. 2.8 v1.1). */
    @Test
    void diffusionConservesEtherInAnyOrder() {
        int n = 8;
        double[][] ether = new double[n][n];
        Random rnd = new Random(7);
        double before = 0;
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                ether[x][z] = rnd.nextDouble() * 300;
                before += ether[x][z];
            }
        }
        // Ребра «восток» и «юг» каждого чанка, порядок обхода случайный — как при round-robin с бюджетом.
        List<int[]> edges = new ArrayList<>();
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                if (x + 1 < n) edges.add(new int[]{x, z, x + 1, z});
                if (z + 1 < n) edges.add(new int[]{x, z, x, z + 1});
            }
        }
        for (int round = 0; round < 1000; round++) {
            Collections.shuffle(edges, rnd);
            for (int[] e : edges) {
                double cycles = 0.5 + rnd.nextDouble() * 6; // и задержки, и «догоняние» после выгрузки
                double d = AuraMath.exchange(ether[e[0]][e[1]], ether[e[2]][e[3]], cycles);
                ether[e[0]][e[1]] += d;
                ether[e[2]][e[3]] -= d;
            }
        }
        double after = 0, min = Double.MAX_VALUE, max = 0;
        for (double[] row : ether) {
            for (double v : row) {
                after += v;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        assertEquals(before, after, 1e-6, "сумма эфира должна сохраняться");
        assertTrue(max - min < 1.0, "за 1000 кругов эфир должен почти выровняться: разброс " + (max - min));
    }

    /** Одно ребро никогда не «перескакивает»: разница уменьшается, но знак не меняется. */
    @Test
    void exchangeNeverOvershoots() {
        for (double cycles : new double[]{0.1, 1, 4, 100}) {
            double a = 0, b = 100;
            double d = AuraMath.exchange(a, b, cycles);
            assertTrue(d > 0 && a + d <= b - d, "cycles=" + cycles);
        }
    }

    /** Таблица 21.1: от нуля до 90 % базы — около 115 циклов по 2 сек (≈ 3.8 мин); точно 0.98ⁿ = 0.1 при n ≈ 114. */
    @Test
    void regenMatchesBalanceTable() {
        assertTrue(AuraMath.regen(0, 150, 0, 1, 113) < 135);
        assertTrue(AuraMath.regen(0, 150, 0, 1, 114) >= 135);
    }

    /** Замкнутая форма равна пошаговой симуляции — «догоняние» после выгрузки честное. */
    @Test
    void regenClosedFormEqualsStepping() {
        double stepped = 20;
        for (int i = 0; i < 37; i++) stepped = AuraMath.regen(stepped, 250, 40, 1.0, 1);
        assertEquals(stepped, AuraMath.regen(20, 250, 40, 1.0, 37), 1e-9);
        // Дробные циклы складываются так же, как целые.
        assertEquals(AuraMath.regen(20, 250, 0, 1, 3), AuraMath.regen(AuraMath.regen(20, 250, 0, 1, 1.25), 250, 0, 1, 1.75), 1e-9);
    }

    /** Скверна замедляет восстановление: при corruption = base — ровно вдвое (k = 1/2). */
    @Test
    void corruptionSlowsRegen() {
        double clean = AuraMath.regen(0, 150, 0, 1, 1);
        double dirty = AuraMath.regen(0, 150, 150, 1, 1);
        assertEquals(clean / 2, dirty, 1e-9);
        assertEquals(0, AuraMath.regen(0, 150, 0, 0, 10), 1e-9, "множитель 0 отключает регенерацию");
    }

    /** Эфир выше базы тоже возвращается к ней. */
    @Test
    void regenPullsOverchargeDown() {
        assertTrue(AuraMath.regen(280, 150, 0, 1, 1) < 280);
        assertTrue(AuraMath.regen(280, 150, 0, 1, 1) > 150);
    }

    /** Перелив: выше 1.5 × base излишек уходит в Скверну 1:1, выше 2 × base — срезается. */
    @Test
    void overflowTurnsExcessIntoCorruption() {
        double[] none = AuraMath.overflow(200, 150, 1);
        assertEquals(200, none[0], 1e-9);
        assertEquals(0, none[1], 1e-9);

        double[] one = AuraMath.overflow(275, 150, 1); // излишек 50 над 225
        assertEquals(270, one[0], 1e-9);
        assertEquals(5, one[1], 1e-9);
        assertEquals(275, one[0] + one[1], 1e-9, "в пределах потолка эфир и Скверна сохраняются вместе");

        double[] capped = AuraMath.overflow(1000, 150, 0);
        assertEquals(300, capped[0], 1e-9, "потолок 2 × base");
        assertEquals(70, capped[1], 1e-9, "10 % срезанного");
    }

    /** База: шум ±30 %, пределы 50…500, затем множитель конфига. */
    @Test
    void baseRespectsNoiseAndLimits() {
        assertEquals(195, AuraMath.base(150, 1, 1), 1e-9);
        assertEquals(105, AuraMath.base(150, -1, 1), 1e-9);
        assertEquals(500, AuraMath.base(400, 1, 1), 1e-9);
        assertEquals(50, AuraMath.base(60, -1, 1), 1e-9);
        assertEquals(1000, AuraMath.base(400, 1, 2), 1e-9);
    }

    /** Шум детерминирован, лежит в [−1, 1], плавно меняется между соседними чанками и различается по сиду. */
    @Test
    void noiseIsDeterministicSmoothAndBounded() {
        double maxStep = 0;
        boolean differsBySeed = false;
        for (int x = -40; x < 40; x++) {
            for (int z = -40; z < 40; z++) {
                double v = AuraMath.noise(12345L, x, z);
                assertTrue(v >= -1 && v <= 1, "шум вне диапазона: " + v);
                assertEquals(v, AuraMath.noise(12345L, x, z));
                maxStep = Math.max(maxStep, Math.abs(v - AuraMath.noise(12345L, x + 1, z)));
                differsBySeed |= Math.abs(v - AuraMath.noise(999L, x, z)) > 1e-6;
            }
        }
        assertTrue(maxStep < 0.8, "соседние чанки не должны прыгать от минимума к максимуму: " + maxStep);
        assertTrue(differsBySeed);
    }
}
