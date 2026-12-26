package arcanum;

import arcanum.fate.logic.FateMath;
import arcanum.fate.logic.FateMath.Boss;
import arcanum.fate.logic.FateMath.Pattern;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Узлы судьбы (п. 4.144): витки, узоры, награды. */
class FateTest {
    @Test
    void eachCoilIsHarderAndPaysMore() {
        for (int c = 1; c <= FateMath.COILS; c++) {
            assertTrue(FateMath.taken(c) < FateMath.taken(c - 1), "крепче");
            assertTrue(FateMath.dealt(c) > FateMath.dealt(c - 1), "злее");
            assertTrue(FateMath.threads(c) > FateMath.threads(c - 1), "нитей больше");
            assertTrue(FateMath.needleEvery(c) < FateMath.needleEvery(c - 1) && FateMath.needleEvery(c) > 2 * FateMath.NEEDLE_DELAY, "иглы чаще, но между ними есть передышка");
            assertTrue(FateMath.tetherEvery(c) > 2 * FateMath.TETHER_TICKS, "между привязями есть передышка");
        }
        assertEquals(1f, FateMath.taken(0));
        assertEquals(1f, FateMath.dealt(0));
        assertEquals(1f / 3, FateMath.taken(5), 1e-4);
    }

    @Test
    void patternsAreDistinctAndAllHappen() {
        Set<Pattern> seen = EnumSet.noneOf(Pattern.class);
        Set<List<Pattern>> sets = new HashSet<>();
        for (int c = 1; c <= FateMath.COILS; c++) {
            for (long seed = 0; seed < 200; seed++) {
                List<Pattern> p = FateMath.patterns(seed, c);
                assertEquals(FateMath.patternCount(c), p.size());
                assertEquals(p.size(), new HashSet<>(p).size(), "узоры не повторяются");
                assertEquals(p, FateMath.patterns(seed, c), "одно зерно — один бой");
                seen.addAll(p);
                if (c == 5) sets.add(p);
            }
        }
        assertEquals(EnumSet.allOf(Pattern.class), seen);
        assertEquals(15, sets.size(), "все четвёрки из шести");
    }

    @Test
    void coilsOpenOneByOne() {
        assertEquals(1, FateMath.nextCoil(0, false));
        assertEquals(1, FateMath.nextCoil(0, true));
        assertEquals(3, FateMath.nextCoil(2, false));
        assertEquals(2, FateMath.nextCoil(2, true));
        assertEquals(5, FateMath.nextCoil(5, false));
        assertEquals(4, FateMath.nextCoil(5, true));
    }

    @Test
    void cocoonsOpenAtQuarters() {
        assertEquals(0, FateMath.wardsDue(0.76f));
        assertEquals(1, FateMath.wardsDue(0.75f));
        assertEquals(2, FateMath.wardsDue(0.5f));
        assertEquals(FateMath.WARDS, FateMath.wardsDue(0.1f));
        assertTrue(FateMath.WARD_SHARE * FateMath.WARDS < 0.25f, "коконы длят бой, но не удваивают");
    }

    @Test
    void sewingCostsFifteen() {
        assertEquals(15, FateMath.sewTotal(FateMath.SEWN_MAX));
        int won = 0;
        for (int c = 1; c <= FateMath.COILS; c++) won += FateMath.threads(c);
        assertTrue(won >= FateMath.sewTotal(FateMath.SEWN_MAX), "один босс до пятого витка — одна вещь до пятой ступени: " + won);
        assertTrue(FateMath.threads(1) > 1, "победа окупает следующий узел");
    }

    /** Удары узоров не убивают разом и слабеют у потолка. */
    @Test
    void patternsAreFair() {
        assertEquals(FateMath.THORNS_MAX, FateMath.thorns(500));
        assertEquals(2f, FateMath.thorns(10), 1e-4);
        assertEquals(16f, FateMath.leech(100, 800), 1e-4);
        assertTrue(FateMath.tug(9) > 1 && FateMath.tug(60) <= 2.2, "дёргает, но не через всю арену");
        assertTrue(FateMath.NEEDLE_DAMAGE < 10 && FateMath.ECHO_DAMAGE < 10 && FateMath.TETHER_DAMAGE < 10);
    }

    @Test
    void everyBossHasItsRelic() {
        Set<String> relics = new HashSet<>();
        for (Boss b : Boss.values()) {
            assertTrue(relics.add(b.relic), "у каждого своя: " + b.relic);
            assertTrue(Files.exists(Path.of("src/main/resources/assets/arcanum/textures/item/" + b.relic + ".png")), b.relic);
            assertTrue(Files.exists(Path.of("src/main/resources/assets/arcanum/models/item/" + b.relic + "_worn.json")), b.relic);
        }
        assertEquals(6, relics.size());
    }
}
