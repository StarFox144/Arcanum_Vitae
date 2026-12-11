package arcanum;

import arcanum.staff.SigilMod;
import arcanum.staff.logic.SigilMath;
import arcanum.staff.logic.SigilMath.Refusal;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Модульные тесты модификаторов печатей (8.3, п. 4.23 плана). */
class SigilModTest {

    @Test
    void rulesOfTheForge() {
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.POWER, "spark"));
        assertEquals(Refusal.NONE, SigilMath.check(List.of(SigilMod.POWER, SigilMod.POWER), SigilMod.POWER, "spark"), "Сила — до ×3");
        assertEquals(Refusal.FULL, SigilMath.check(List.of(SigilMod.POWER, SigilMod.POWER, SigilMod.POWER), SigilMod.ECONOMY, "spark"),
                "больше трёх на печать не встаёт");
        assertEquals(Refusal.STACK, SigilMath.check(List.of(SigilMod.WIDEN), SigilMod.WIDEN, "rift"), "остальные — по одному");
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.LUCK, "spark"), "Удача — только Разлому");
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.WIDEN, "lantern"), "у Фонаря нет Расширения");
        assertEquals(Refusal.INCOMPATIBLE, SigilMath.check(List.of(SigilMod.LUCK), SigilMod.SILK_TOUCH, "rift"), "Удача ↔ Шёлк");
        assertEquals(Refusal.INCOMPATIBLE, SigilMath.check(List.of(SigilMod.SILK_TOUCH), SigilMod.LUCK, "rift"));
    }

    /** Новые печати тиров 2–3: что к ним подходит. */
    @Test
    void activeSurvivesRemoval() {
        assertEquals(1, SigilMath.activeAfterRemove(2, 0, 3), "вынули левее — номер активной сдвигается");
        assertEquals(2, SigilMath.activeAfterRemove(2, 3, 3), "вынули правее — активная та же");
        assertEquals(2, SigilMath.activeAfterRemove(2, 2, 3), "вынули активную — активной становится вставшая на её место");
        assertEquals(1, SigilMath.activeAfterRemove(2, 2, 2), "вынули последнюю активную — активна новая последняя");
        assertEquals(0, SigilMath.activeAfterRemove(0, 0, 0), "пустой посох");
    }

    @Test
    void elementSigilMods() {
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.PRECISION, "mend"), "Исцеление не целится");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "mend"), "Исцеление с Расширением — союзникам");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "stone_spikes"));
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.PRECISION, "frost_lance"));
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.LUCK, "vortex"));
    }

    /** Печати п. 4.80: Парение нечем расширять и некуда целить; Сотрясение и Чутьё недр не целятся. */
    @Test
    void battleAndWayfarerSigilMods() {
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.WIDEN, "levitate"));
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.PRECISION, "levitate"));
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.PRECISION, "quake"));
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.PRECISION, "ore_sense"));
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "wind_blades"), "пять серпов");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "drain"), "луч ветвится");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.PRECISION, "meteor"), "прямо во врага");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "ether_bridge"), "мост в три ряда");
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.LUCK, "quake"));
    }

    @Test
    void newSigils() {
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.LUCK, "exchange"), "Замена ломает блоки — Удача подходит");
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.WIDEN, "stasis"));
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.WIDEN, "transfer"));
        assertEquals(Refusal.NOT_FOR_SIGIL, SigilMath.check(List.of(), SigilMod.PRECISION, "ward"));
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "chain_lightning"), "Цепь — больше целей");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.WIDEN, "raise"), "Возведение — стена");
        assertEquals(Refusal.NONE, SigilMath.check(List.of(), SigilMod.SILENCE, "wind_step"));
    }

    @Test
    void costAndPower() {
        assertEquals(1.25 * 1.25, SigilMath.costFactor(List.of(SigilMod.POWER, SigilMod.POWER)), 1e-9);
        assertEquals(1.3 * 1.3, SigilMath.powerFactor(List.of(SigilMod.POWER, SigilMod.POWER)), 1e-9);
        assertEquals(0.85, SigilMath.costFactor(List.of(SigilMod.ECONOMY)), 1e-9, "Экономия −15 % цены");
        assertEquals(0.9, SigilMath.powerFactor(List.of(SigilMod.ECONOMY)), 1e-9, "и −10 % силы");
        assertEquals(1.4, SigilMath.costFactor(List.of(SigilMod.WIDEN)), 1e-9, "Расширение +40 %");
        assertEquals(1.0, SigilMath.costFactor(List.of()), 1e-9);
    }

    @Test
    void slotsAndEncoding() {
        assertEquals(2, SigilMath.slots(0), "2 + бонус навершия");
        assertEquals(3, SigilMath.slots(1));
        var mods = List.of(SigilMod.POWER, SigilMod.WIDEN, SigilMod.PRECISION);
        assertEquals(List.of(SigilMod.POWER, SigilMod.WIDEN), SigilMath.active(mods, 2), "действуют первые по числу слотов");
        assertEquals(mods, SigilMath.active(mods, 3));
        String entry = SigilMath.encode("rift", mods);
        assertEquals("rift|power,widen,precision", entry);
        assertEquals("rift", SigilMath.sigilOf(entry));
        assertEquals(mods, SigilMath.modsOf(entry));
        assertEquals("spark", SigilMath.encode("spark", List.of()), "без модификаторов — как раньше");
        assertEquals(List.of(), SigilMath.modsOf("spark"));
        assertEquals(List.of(SigilMod.POWER), SigilMath.modsOf("spark|power,unknown"), "неизвестный модификатор пропускается");
    }
}
