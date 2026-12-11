package arcanum;

import arcanum.logistics.logic.SuctionMath;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static arcanum.logistics.logic.SuctionMath.ANY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты модели «тяги» в трубках (раздел 12.3, п. 4.10 плана). */
class SuctionTest {

    @Test
    void suctionDecaysByOnePerTubeAndKeepsTheStrongest() {
        Map<String, Integer> m = SuctionMath.propagate(List.of(Map.of(ANY, 32), Map.of("ignis", 48, ANY, 10), Map.of("aqua", 1)));
        assertEquals(Map.of(ANY, 31, "ignis", 47), m, "по ключу — максимум минус 1; нулевые выброшены");
        assertEquals(47, SuctionMath.of(m, "ignis"));
        assertEquals(31, SuctionMath.of(m, "aqua"), "«любая» тянет и чужую эссенцию");
        assertTrue(SuctionMath.propagate(List.of()).isEmpty());
    }

    @Test
    void jarSuction() {
        assertEquals(Map.of(ANY, SuctionMath.JAR), SuctionMath.jar(null, 0, null, 250), "пустая — 32 к любой");
        assertEquals(Map.of("ignis", SuctionMath.JAR), SuctionMath.jar("ignis", 40, null, 250), "своя эссенция — 32 только к ней");
        assertEquals(Map.of("aqua", SuctionMath.LABELED_JAR), SuctionMath.jar(null, 0, "aqua", 250), "ярлык — 48");
        assertTrue(SuctionMath.jar("ignis", 250, "ignis", 250).isEmpty(), "полная не тянет — из неё берут");
        assertTrue(SuctionMath.LABELED_JAR > SuctionMath.JAR && SuctionMath.ALTAR > SuctionMath.LABELED_JAR,
                "ярлык сильнее обычной банки, алтарь — сильнее ярлыка");
    }

    @Test
    void pumpBoostsOnlyTowardItsInlet() {
        assertEquals(Map.of(ANY, 62), SuctionMath.boost(Map.of(ANY, 31)));
        assertEquals(Map.of("ignis", SuctionMath.MAX), SuctionMath.boost(Map.of("ignis", 120)), "не больше 128");
        assertTrue(SuctionMath.boost(Map.of()).isEmpty(), "без тяги за выходом насос не тянет");
    }

    @Test
    void filterKeepsOneEssence() {
        assertEquals(Map.of("ignis", 40), SuctionMath.filtered(Map.of(ANY, 40, "aqua", 50), "ignis"));
        assertTrue(SuctionMath.filtered(Map.of("aqua", 50), "ignis").isEmpty());
    }

    @Test
    void pushOnlyUphillAndPullOnlyFromWeaker() {
        assertEquals(1, SuctionMath.pushTarget(30, new int[]{29, 33, 31}), "к самой сильной");
        assertEquals(-1, SuctionMath.pushTarget(30, new int[]{30, 12}), "равная тяга — не отдаёт");
        assertEquals(0, SuctionMath.pushTarget(30, new int[]{31, 31}), "при равенстве — первая сторона");
        assertTrue(SuctionMath.canPull(31, 0), "из полной банки и дистиллятора");
        assertFalse(SuctionMath.canPull(31, 32), "из обычной банки рядом с другой обычной — нет");
        assertFalse(SuctionMath.canPull(0, 0));
    }

    /** Цепочка трубок между двумя банками: тяга устанавливается за длину цепочки и падает на 1 за трубку. */
    @Test
    void chainSettlesToDistanceGradient() {
        int n = 6;
        List<Map<String, Integer>> tubes = new ArrayList<>();
        for (int i = 0; i < n; i++) tubes.add(Map.of());
        Map<String, Integer> sink = SuctionMath.jar(null, 0, "ignis", 250), source = SuctionMath.jar("ignis", 250, null, 250);
        for (int step = 0; step < n + 2; step++) {
            for (int i = 0; i < n; i++) {
                Map<String, Integer> left = i == 0 ? source : tubes.get(i - 1);
                Map<String, Integer> right = i == n - 1 ? sink : tubes.get(i + 1);
                tubes.set(i, SuctionMath.propagate(List.of(left, right)));
            }
        }
        for (int i = 0; i < n; i++) assertEquals(SuctionMath.LABELED_JAR - (n - i), SuctionMath.of(tubes.get(i), "ignis"));
        assertTrue(SuctionMath.canPull(SuctionMath.of(tubes.get(0), "ignis"), 0), "первая трубка берёт из полной банки");
    }
}
