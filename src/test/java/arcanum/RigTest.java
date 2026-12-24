package arcanum;

import arcanum.machine.logic.MachineMath;
import arcanum.machine.logic.RigMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Счёт Рудного зова (п. 4.134). */
class RigTest {
    @Test
    void layerIsWalkedOnceFromTheMiddle() {
        Set<Long> seen = new HashSet<>();
        int far = 0;
        for (int i = 0; i < RigMath.cells(); i++) {
            int[] c = RigMath.cell(i);
            int r = Math.max(Math.abs(c[0]), Math.abs(c[1]));
            assertTrue(r <= RigMath.RADIUS, "вышли за край: " + i);
            assertTrue(r >= far, "кольца не по порядку: " + i);
            far = r;
            assertTrue(seen.add((long) c[0] << 32 ^ c[1] & 0xFFFFFFFFL), "клетка дважды: " + i);
        }
        assertEquals(RigMath.cells(), seen.size());
        assertEquals(RigMath.RADIUS, far);
    }

    @Test
    void harderAndDeeperCostsMore() {
        assertEquals(2f, RigMath.cost(3f), 1e-4);
        assertEquals(2.5f, RigMath.cost(4.5f), 1e-4);
        assertEquals(11f, RigMath.cost(30f), 1e-4);
        assertTrue(RigMath.cost(1e9f) <= MachineMath.CAPACITY, "руда не должна стоить больше запаса");
        assertTrue(RigMath.cost(-1f) >= 1f);
        assertTrue(RigMath.time(3, 10) < RigMath.time(3, 60) && RigMath.time(3, 60) < RigMath.time(30, 60));
        assertEquals(134, RigMath.time(3, 60));
    }

    @Test
    void oreRisesOnlyAtTheEnd() {
        assertEquals(0f, RigMath.rise(0));
        assertEquals(0f, RigMath.rise(RigMath.RISE));
        assertEquals(1f, RigMath.rise(1), 1e-5);
        float was = 0;
        for (float k = 0; k <= 1; k += 0.01f) {
            float now = RigMath.rise(k);
            assertTrue(now >= was - 1e-6, "глыба пошла вниз");
            was = now;
        }
    }

    @Test
    void samplesNameTheSameMatter() {
        for (String s : new String[]{"iron_ore", "deepslate_iron_ore", "raw_iron", "iron_ingot", "iron_nugget", "crushed_iron"}) assertEquals("iron", RigMath.matter(s), s);
        assertEquals("gold", RigMath.matter("nether_gold_ore"));
        assertEquals("coal", RigMath.matter("coal"));
        assertEquals("lapis", RigMath.matter("lapis_lazuli"));
        assertEquals("star", RigMath.matter("star_fragment"));
        assertEquals("star", RigMath.matter("star_ore"));
        assertEquals("mercury", RigMath.matter("quicksilver"));
        assertEquals("mercury", RigMath.matter("mercury_stone"));
        assertEquals("ash_iron", RigMath.matter("ash_iron_ingot"));
        assertEquals("iron", RigMath.matterOfTag("ores/iron"));
        assertEquals("redstone", RigMath.matterOfTag("dusts/redstone"));
        assertNull(RigMath.matterOfTag("ores_in_ground/stone"));
        assertNull(RigMath.matterOfTag("ores"));
    }
}
