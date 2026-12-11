package arcanum;

import arcanum.staff.StaffParts;
import arcanum.warp.logic.WarpMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Остаток тира 4 (п. 4.30): Запретное, Провал и Зов, Пустотная материя, навершие и Посох Ткача. */
class ForbiddenTest {
    @Test
    void alienMarksAreStableAndRare() {
        int marked = 0;
        Set<Integer> kinds = new HashSet<>();
        for (int i = 0; i < 3000; i++) {
            String key = "arcanum:basics/page_" + i + "/1";
            int m = WarpMath.alienMark(key);
            assertEquals(m, WarpMath.alienMark(key), "пометка всегда одна и та же");
            assertTrue(m >= -1 && m < 8);
            if (m >= 0) {
                marked++;
                kinds.add(m);
            }
        }
        assertTrue(marked > 750 && marked < 1250, "пометка — примерно на каждой третьей странице: " + marked);
        assertEquals(8, kinds.size(), "встречаются все пометки");
    }

    @Test
    void warpRangeRequirement() {
        assertTrue(WarpMath.inRange(20, 20, 80));
        assertTrue(WarpMath.inRange(80, 20, 80));
        assertFalse(WarpMath.inRange(19, 20, 80), "слишком ясный ум");
        assertFalse(WarpMath.inRange(81, 20, 80), "слишком безумный");
        assertTrue(WarpMath.inRange(500, 10, -1), "без верхней границы");
    }

    @Test
    void bossesOpenTheForbiddenTab() {
        // Страж Порога, Матерь Слизи и Хор дважды (5 осколков на Великий ритуал и Корону) — вкладка открыта.
        int permanent = WarpMath.BOSS_PERMANENT_THRESHOLD + WarpMath.BOSS_PERMANENT_TIER4 * 3;
        assertTrue(permanent >= WarpMath.FORBIDDEN_TAB, "к Великому ритуалу Запретное уже видно: " + permanent);
        assertTrue(WarpMath.BOSS_PERMANENT_THRESHOLD + WarpMath.BOSS_PERMANENT_TIER4 < WarpMath.FORBIDDEN_TAB, "но не после первого же босса");
        assertTrue(WarpMath.BOSS_FORBIDDEN_TIER4 * 3 >= 6, "Запретного знания хватает на Пустотную материю");
    }

    @Test
    void tierFourStaffParts() {
        assertEquals(500f, StaffParts.Shaft.VOID.capacity);
        assertTrue(StaffParts.Shaft.VOID.feedsOnCorruption() && StaffParts.Shaft.VOID.steady());
        assertEquals(1000f, StaffParts.Shaft.WEAVER.capacity);
        assertTrue(StaffParts.Shaft.WEAVER.handCharge > 0 && StaffParts.Shaft.WEAVER.steady() && !StaffParts.Shaft.WEAVER.feedsOnCorruption());
        assertFalse(StaffParts.Shaft.STARSILVER.steady());
        assertEquals(0.40, StaffParts.Cap.SILENT.discount, 1e-9);
        assertEquals(1, StaffParts.Cap.SILENT.bonusSlots);
        // Номера — слои модели посоха (arcanum:shaft, arcanum:cap): новые детали — в конце.
        assertEquals(5, StaffParts.Shaft.VOID.ordinal());
        assertEquals(6, StaffParts.Shaft.WEAVER.ordinal());
        assertEquals(4, StaffParts.Cap.SILENT.ordinal());
        assertEquals(10, StaffParts.VOID_FEED_ETHER / StaffParts.VOID_FEED_CORRUPTION, 1e-4, "0.1 Скверны — 1 эфир");
    }
}
