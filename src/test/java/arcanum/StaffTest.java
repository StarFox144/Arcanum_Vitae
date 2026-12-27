package arcanum;

import arcanum.staff.logic.StaffMath;
import arcanum.staff.logic.StaffMath.CoreMatch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты формул посоха (раздел 8.1 плана). */
class StaffTest {

    @Test
    void costCombinesCapAndCore() {
        assertEquals(2f, StaffMath.cost(2f, 0.0, CoreMatch.NONE), 1e-6);
        assertEquals(1.8f, StaffMath.cost(2f, 0.10, CoreMatch.NONE), 1e-6, "золотое навершие: −10 %");
        assertEquals(1.5f, StaffMath.cost(2f, 0.0, CoreMatch.MATCH), 1e-6, "сердечник своей эссенции: −25 %");
        assertEquals(1.35f, StaffMath.cost(2f, 0.10, CoreMatch.MATCH), 1e-6, "скидки умножаются");
        assertEquals(2.7f, StaffMath.cost(3f, 0.0, CoreMatch.BALANCED), 1e-6, "сбалансированный: −10 %");
    }

    @Test
    void powerOnlyFromMatchingCore() {
        assertEquals(1.15f, StaffMath.power(CoreMatch.MATCH), 1e-6);
        assertEquals(1f, StaffMath.power(CoreMatch.BALANCED), 1e-6);
        assertEquals(1f, StaffMath.power(CoreMatch.NONE), 1e-6);
    }

    @Test
    void affordableCountsShiftCrafts() {
        assertEquals(3, StaffMath.affordable(45f, 15f, 64));
        assertEquals(2, StaffMath.affordable(44.9f, 15f, 64));
        assertEquals(64, StaffMath.affordable(0f, 0f, 64), "рецепт без эфира ограничен только лимитом");
        assertEquals(3, StaffMath.affordable(4.05f, 1.35f, 64), "погрешность float не должна съедать последний крафт");
    }

    @Test
    void chargeNeverOverfills() {
        assertEquals(2f, StaffMath.chargeStep(10f, 25f, 2f), 1e-6);
        assertEquals(0.5f, StaffMath.chargeStep(24.5f, 25f, 2f), 1e-6);
        assertEquals(0f, StaffMath.chargeStep(25f, 25f, 2f), 1e-6);
    }

    /** Полная зарядка дубового посоха на стойке — ~13 секунд, как в таблице 21.1 («тир 1 (25) — ~13 сек»). */
    @Test
    void oakStaffChargesInAboutThirteenSeconds() {
        float ether = 0;
        int seconds = 0;
        while (ether < 25f && seconds < 100) {
            ether += StaffMath.chargeStep(ether, 25f, 2f);
            seconds++;
        }
        assertEquals(13, seconds);
    }

    /** П. 4.147: малые посохи заряжаются как раньше, а самый большой — не дольше 100 секунд вместо восьми минут. */
    @Test
    void standFillsAnyStaffWithinHundredSeconds() {
        for (var shaft : arcanum.staff.StaffParts.Shaft.values()) {
            float rate = StaffMath.standRate(shaft.capacity);
            assertTrue(rate >= 2f && shaft.capacity / rate <= 100f, shaft.id + ": " + shaft.capacity / rate);
        }
        assertEquals(2f, StaffMath.standRate(120f), 1e-6);
        assertEquals(10f, StaffMath.standRate(1000f), 1e-6);
    }

    /** Древко Серебрянника (8.1): ёмкость 75, в руке 0.25 эфира/сек — пустой посох полон за 5 минут. */
    @Test
    void silverwoodShaftFillsInHandInFiveMinutes() {
        var shaft = arcanum.staff.StaffParts.Shaft.SILVERWOOD;
        assertEquals(75f, shaft.capacity, 1e-6);
        float ether = 0f;
        int seconds = 0;
        while (ether < shaft.capacity && seconds < 10_000) {
            ether += StaffMath.chargeStep(ether, shaft.capacity, shaft.handCharge);
            seconds++;
        }
        assertEquals(300, seconds);
        assertEquals(0f, arcanum.staff.StaffParts.Shaft.OAK.handCharge, "дуб сам не заряжается");
        assertEquals(0f, arcanum.staff.StaffParts.Shaft.BONE.handCharge, "кость сам не заряжается");
    }

    /** Номер древка выбирает слой модели (arcanum:shaft в models/item/staff.json): порядок менять нельзя. */
    @Test
    void shaftOrderMatchesModelOverrides() {
        assertEquals(0, arcanum.staff.StaffParts.Shaft.OAK.ordinal());
        assertEquals(1, arcanum.staff.StaffParts.Shaft.BONE.ordinal());
        assertEquals(2, arcanum.staff.StaffParts.Shaft.SILVERWOOD.ordinal());
        assertEquals(3, arcanum.staff.StaffParts.Shaft.STARSILVER.ordinal());
        assertEquals(4, arcanum.staff.StaffParts.Shaft.ETHER_STEEL.ordinal());
        assertEquals(3, arcanum.staff.StaffParts.Cap.ETHER_STEEL.ordinal());
    }

    /** Эфирная сталь (8.1): древко 250 и без отката, навершие −30 % и +1 слот модификатора. */
    @Test
    void etherSteelParts() {
        var shaft = arcanum.staff.StaffParts.Shaft.ETHER_STEEL;
        assertEquals(250f, shaft.capacity);
        assertEquals(true, shaft.steady(), "не ломается от сбоев");
        assertEquals(false, arcanum.staff.StaffParts.Shaft.STARSILVER.steady());
        var cap = arcanum.staff.StaffParts.Cap.ETHER_STEEL;
        assertEquals(0.30, cap.discount, 1e-9);
        assertEquals(1, cap.bonusSlots);
        assertEquals(0, arcanum.staff.StaffParts.Cap.STARSILVER.bonusSlots);
        assertEquals(1.4f, StaffMath.cost(2f, cap.discount, CoreMatch.NONE), 1e-6, "печать за 2 эфира — за 1.4");
    }
}
