package arcanum;

import arcanum.golem.GolemCore;
import arcanum.golem.GolemMaterial;
import arcanum.golem.GolemUpgrade;
import arcanum.golem.logic.GolemMath;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Модульные тесты големов (раздел 16, п. 4.18 плана). */
class GolemTest {

    /** Тела — ровно по таблице 16.2. */
    @Test
    void bodiesMatchTable() {
        Object[][] table = {
                {GolemMaterial.STRAW, 10f, 1.2, 1, 0.0},
                {GolemMaterial.CLAY, 20f, 1.0, 2, 2.0},
                {GolemMaterial.WOOD, 18f, 1.1, 2, 1.0},
                {GolemMaterial.STONE, 35f, 0.8, 3, 6.0},
                {GolemMaterial.IRON, 50f, 0.9, 4, 10.0},
                {GolemMaterial.STARSILVER, 40f, 1.2, 6, 8.0},
                {GolemMaterial.ETHER_STEEL, 80f, 1.0, 8, 14.0},
        };
        assertEquals(table.length, GolemMaterial.values().length);
        for (Object[] row : table) {
            GolemMaterial m = (GolemMaterial) row[0];
            assertEquals((float) row[1], m.health, m.id);
            assertEquals((double) row[2], m.speed, 1e-9, m.id);
            assertEquals((int) row[3], m.slots, m.id);
            assertEquals((double) row[4], m.armor, 1e-9, m.id);
            assertTrue(m.damage >= 2 && m.damage <= 9, m.id + ": урон Стража");
            assertEquals(m == GolemMaterial.ETHER_STEEL ? 3 : 2, m.upgradeSlots(), m.id + ": улучшений (16.2: 2 → 3 у Эфирной стали)");
        }
        assertTrue(GolemMaterial.STRAW.flammable() && !GolemMaterial.CLAY.flammable(), "горит только солома");
        assertTrue(GolemMaterial.STONE.sinks() && !GolemMaterial.IRON.sinks(), "тонет только камень");
        assertTrue(GolemMaterial.STARSILVER.auraRegen() && !GolemMaterial.IRON.auraRegen(), "лечится от ауры только Звёздное серебро");
    }

    @Test
    void idsRoundTrip() {
        Set<String> ids = new HashSet<>();
        for (GolemMaterial m : GolemMaterial.values()) {
            assertSame(m, GolemMaterial.byId(m.id));
            assertTrue(ids.add(m.id));
        }
        for (GolemCore c : GolemCore.values()) {
            assertSame(c, GolemCore.byId(c.id));
            assertTrue(ids.add(c.id));
        }
        assertSame(GolemMaterial.CLAY, GolemMaterial.byId("unknown"), "неизвестный материал из старого сохранения — глина");
    }

    @Test
    void etherAndSpeed() {
        assertEquals(1200, GolemMath.FEED_INTERVAL, "1 эфир в минуту (16.6)");
        assertEquals(1f, GolemMath.FEED_COST);
        assertEquals(0.5, GolemMath.DRAINED_FACTOR, 1e-9, "в истощённом чанке — 50 % скорости");
        assertEquals(0.25, GolemMath.moveSpeed(GolemMaterial.CLAY.speed), 1e-9);
        assertEquals(0.3, GolemMath.moveSpeed(GolemMaterial.STRAW.speed), 1e-9);
        assertEquals(2 * GolemMath.workDelay(false), GolemMath.workDelay(true), "и работает вдвое медленнее");
    }

    /** Поиск работы раз в 20 тиков со своей фазой (25.3): у 20 големов подряд фазы не совпадают. */
    @Test
    void searchPhasesSpread() {
        Set<Integer> phases = new HashSet<>();
        for (int id = 0; id < GolemMath.SEARCH_INTERVAL; id++) {
            int first = GolemMath.firstSearch(100, id);
            assertTrue(first >= 100 && first < 100 + GolemMath.SEARCH_INTERVAL);
            phases.add(first % GolemMath.SEARCH_INTERVAL);
        }
        assertEquals(GolemMath.SEARCH_INTERVAL, phases.size());
        assertEquals(103, GolemMath.firstSearch(100, -17), "отрицательный id тоже даёт фазу 0–19");
    }

    @Test
    void shepherdDecides() {
        assertEquals(GolemMath.Herd.BREED, GolemMath.herd(2, 2, 0, 8, false), "двое готовых и место в стаде — кормить");
        assertEquals(GolemMath.Herd.BREED, GolemMath.herd(3, 1, 1, 8, false), "один готов, второй уже влюблён — пара есть");
        assertEquals(GolemMath.Herd.NONE, GolemMath.herd(3, 1, 0, 8, false), "одного кормить бессмысленно");
        assertEquals(GolemMath.Herd.NONE, GolemMath.herd(8, 4, 0, 8, false), "стадо полно");
        assertEquals(GolemMath.Herd.NONE, GolemMath.herd(12, 4, 0, 8, false), "лишние, но забой выключен");
        assertEquals(GolemMath.Herd.CULL, GolemMath.herd(9, 4, 0, 8, true), "лишний и забой включён");
        assertEquals(GolemMath.Herd.NONE, GolemMath.herd(8, 0, 0, 8, true), "ровно норма — никого");
    }

    @Test
    void crucibleFeeding() {
        assertEquals(16, GolemMath.throwable(16, 2, 0, 500, 1000, 5), "всё влезает");
        assertEquals(5, GolemMath.throwable(16, 2, 490, 500, 1000, 5), "не больше места до ёмкости");
        assertEquals(3, GolemMath.throwable(16, 2, 0, 500, 15, 5), "не больше, чем хватит воды");
        assertEquals(0, GolemMath.throwable(16, 2, 600, 500, 1000, 5), "тигель уже переполнен");
        assertEquals(0, GolemMath.throwable(16, 0, 0, 500, 1000, 5), "без эссенций не бросать");
        assertTrue(GolemMath.lowWater(332, 1000) && !GolemMath.lowWater(333, 1000), "доливать, когда меньше трети (1000 / 3 = 333)");
    }

    /** Улучшения (16.5): 9 штук, не больше 2 на голема; Сила — слотов ×2, Зрение — радиус ×2, чинка ниже 30 %. */
    @Test
    void upgrades() {
        assertEquals(9, GolemUpgrade.values().length);
        Set<String> ids = new HashSet<>();
        for (GolemUpgrade u : GolemUpgrade.values()) {
            assertTrue(ids.add(u.id));
            assertSame(u, GolemUpgrade.byId(u.id));
        }
        assertEquals(null, GolemUpgrade.byId("wings"), "неизвестное улучшение из старого сохранения пропускается");
        assertEquals(2, GolemMath.UPGRADE_SLOTS);
        assertTrue(GolemMath.canUpgrade(1, 2) && !GolemMath.canUpgrade(2, 2));
        assertEquals(12, GolemMath.slots(GolemMaterial.STARSILVER.slots, true));
        assertEquals(1, GolemMath.slots(GolemMaterial.STRAW.slots, false));
        assertEquals(2, GolemMath.searchScale(true));
        assertEquals(1, GolemMath.searchScale(false));
        assertEquals(0.25, GolemMath.SPEED_BONUS, 1e-9, "Скорость +25 %");
        assertTrue(GolemMath.needsRepair(5.9f, 20f) && !GolemMath.needsRepair(6f, 20f), "чинка ниже 30 %");
    }

    @Test
    void zoneAndLimit() {
        assertTrue(GolemMath.inZone(0, 64, 0, 10, 64, -10, GolemMath.ZONE), "угол квадрата 21×21");
        assertFalse(GolemMath.inZone(0, 64, 0, 11, 64, 0, GolemMath.ZONE));
        assertTrue(GolemMath.inZone(0, 64, 0, 0, 62, 0, GolemMath.ZONE) && GolemMath.inZone(0, 64, 0, 0, 67, 0, GolemMath.ZONE));
        assertFalse(GolemMath.inZone(0, 64, 0, 0, 61, 0, GolemMath.ZONE) || GolemMath.inZone(0, 64, 0, 0, 68, 0, GolemMath.ZONE));
        assertTrue(GolemMath.inZone(5, 0, 5, 7, 0, 3, 2) && !GolemMath.inZone(5, 0, 5, 8, 0, 5, 2), "зона меньшего радиуса");
        assertTrue(GolemMath.canOwnMore(31, 32));
        assertFalse(GolemMath.canOwnMore(32, 32));
        assertTrue(GolemMath.canOwnMore(1000, 0), "0 — без лимита");
    }
}
