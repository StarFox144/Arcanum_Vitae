package arcanum;

import arcanum.world.logic.SharditeMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты генерации мира (раздел 17.1 плана). */
class WorldTest {

    /** Стихия Шардита по месту: лава важнее воды, обе важнее высоты. */
    @Test
    void sharditeEssenceFollowsSurroundings() {
        assertEquals("ignis", SharditeMath.pick(true, true, 50, 0.9), "у лавы — Пламя, даже рядом с водой и высоко");
        assertEquals("aqua", SharditeMath.pick(false, true, -30, 0.9), "у воды — Вода, даже глубоко");
        assertEquals("ventus", SharditeMath.pick(false, false, SharditeMath.HIGH_Y, 0.9));
        assertEquals("chaos", SharditeMath.pick(false, false, SharditeMath.DEEP_Y, 0.1));
        assertEquals("terra", SharditeMath.pick(false, false, 10, 0.1));
        assertEquals("ordo", SharditeMath.pick(false, false, 10, 0.9));
    }

    /** Каждая из шести первичных эссенций находится в диапазоне высот Шардита. */
    @Test
    void everyPrimaryEssenceIsFindable() {
        Set<String> found = new HashSet<>();
        for (int y = SharditeMath.MIN_Y; y <= SharditeMath.MAX_Y; y++) {
            for (double roll : new double[]{0.0, 0.99}) {
                found.add(SharditeMath.pick(false, false, y, roll));
                found.add(SharditeMath.pick(true, false, y, roll));
                found.add(SharditeMath.pick(false, true, y, roll));
            }
        }
        assertEquals(Set.copyOf(SharditeMath.PRIMARY), found);
        assertTrue(SharditeMath.MIN_Y < SharditeMath.DEEP_Y && SharditeMath.DEEP_Y < SharditeMath.HIGH_Y
                && SharditeMath.HIGH_Y < SharditeMath.MAX_Y, "пороги высоты внутри диапазона");
    }

    @Test
    void veinSizeStaysInBounds() {
        assertEquals(SharditeMath.MIN_CRYSTALS, SharditeMath.crystals(0.0));
        assertEquals(SharditeMath.MAX_CRYSTALS, SharditeMath.crystals(0.999999));
        for (double r = 0; r < 1; r += 0.01) {
            int n = SharditeMath.crystals(r);
            assertTrue(n >= SharditeMath.MIN_CRYSTALS && n <= SharditeMath.MAX_CRYSTALS, "размер жилы " + n);
        }
    }
}
