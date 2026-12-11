package arcanum;

import arcanum.logistics.logic.DistillMath;
import arcanum.logistics.logic.JarMath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты дистилляции и банок (раздел 12 плана). */
class LogisticsTest {

    @Test
    void jarHoldsOneEssenceUpToCapacity() {
        assertEquals(JarMath.CAPACITY, JarMath.accepts(null, 0, null, "ignis", 300), "пустая банка — до 250");
        assertEquals(50, JarMath.accepts("ignis", 200, null, "ignis", 100), "дольёт только до 250");
        assertEquals(0, JarMath.accepts("ignis", 10, null, "aqua", 5), "чужую эссенцию не примет");
        assertEquals(5, JarMath.accepts("ignis", 0, null, "aqua", 5), "опустевшая банка без ярлыка примет любую");
    }

    @Test
    void labelRestrictsEvenEmptyJar() {
        assertEquals(0, JarMath.accepts(null, 0, "aqua", "ignis", 5));
        assertEquals(5, JarMath.accepts(null, 0, "aqua", "aqua", 5));
    }

    @Test
    void fillStepCoversWholeRange() {
        assertEquals(0, JarMath.fillStep(0));
        assertEquals(1, JarMath.fillStep(1), "хоть капля — уже видно");
        assertEquals(JarMath.FILL_STEPS, JarMath.fillStep(JarMath.CAPACITY));
        int prev = 0;
        for (int a = 0; a <= JarMath.CAPACITY; a++) {
            int s = JarMath.fillStep(a);
            assertTrue(s >= prev && s <= JarMath.FILL_STEPS, "ступень растёт монотонно: " + a);
            prev = s;
        }
    }

    /** 13.1: без фильтра 5 % в Скверну, с фильтром 1 %, разница копится в фильтре. */
    @Test
    void filterCutsWasteAndFillsUp() {
        assertEquals(1.0, DistillMath.waste(20, false), 1e-9);
        assertEquals(0.2, DistillMath.waste(20, true), 1e-9);
        assertEquals(0.8, DistillMath.trapped(20), 1e-9);
        // Железный слиток (4 единицы): фильтр забивается примерно через 625 слитков — полчаса непрерывной работы.
        double fill = 0;
        int items = 0;
        while (DistillMath.filters(fill)) {
            fill += DistillMath.trapped(4);
            items++;
        }
        assertEquals(625, items, 1);
        assertTrue(items * DistillMath.TICKS_PER_ITEM / 20 / 60 >= 30, "фильтр живёт не меньше получаса работы");
    }

    @Test
    void cleaningGivesWholeSlagOnly() {
        assertEquals(0, DistillMath.slag(9.9));
        assertEquals(9, DistillMath.slag(99.9));
        assertEquals(10, DistillMath.slag(DistillMath.FILTER_CAPACITY));
    }
}
