package arcanum.client;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Удары оружием (п. 4.129): кадры начинаются и кончаются в покое, серии у оружия разные. */
class StrikeTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/arcanum");

    private static void atRest(Strike st, float[][] k, int column, float turn) {
        assertEquals(0f, k[0][0], st + ": первый кадр");
        assertEquals(1f, k[k.length - 1][0], st + ": последний кадр");
        for (int i = 1; i < k.length; i++) assertTrue(k[i][0] > k[i - 1][0], st + ": кадры по порядку");
        for (int j = 1; j < k[0].length; j++) {
            assertEquals(0f, k[0][j], st + ": начинает из покоя");
            float end = k[k.length - 1][j];
            if (j == column) end = Math.abs(end) % turn;
            assertTrue(Math.abs(end) < 1e-3f || j == column && turn - end < 1e-3f, st + ": кончает в покое, столбец " + j);
        }
    }

    @Test
    void strikesStartAndEndAtRest() {
        for (Strike st : Strike.values()) {
            if (st.first != null) atRest(st, st.first, 5, 360f);          // крен может пройти полный оборот
            if (st.third != null) atRest(st, st.third, 4, 6.2832f);       // и наклон в кулаке тоже
            assertTrue(st == Strike.TOOL || st.third != null, st + ": есть поза от третьего лица");
            if (st.body != null) atRest(st, st.body, 1, 360f);            // тело может обернуться кругом (п. 4.130)
        }
    }

    @Test
    void timingIsSane() {
        for (Strike st : Strike.values()) {
            float last = 0f;
            for (int i = 1; i <= 20; i++) {
                float p = st.pace(i / 20f);
                assertTrue(p > last && p <= 1.0001f, st + ": темп идёт вперёд");
                last = p;
            }
            assertEquals(1f, last, 1e-4f);
            if (st.trail == null) continue;
            for (int at : st.trail.at()) assertTrue(at >= 1 && at < st.ticks, st + ": след внутри удара");
            assertTrue(st.contact() >= 1f && st.contact() < st.ticks * 0.75f, st + ": касание — на броске, а не на возврате: " + st.contact());
            assertEquals(st.turns(), st.trail.ring() && st != Strike.COIL, st + ": круговой след — у оборота всем телом");
        }
    }

    @Test
    void everyWeaponHasItsOwnCombo() throws Exception {
        Set<List<Strike>> seen = new HashSet<>();
        for (String w : Strike.weapons()) {
            assertTrue(Files.exists(ASSETS.resolve("geo/item/" + w + ".geo.json")), w + ": такого оружия нет");
            Strike.Set set = Strike.of(w);
            assertNotNull(set.air());
            assertNotNull(set.rush());
            assertTrue(set.finisher(set.combo()[set.combo().length - 1], set.combo().length - 1), w + ": последний удар — коронный");
            assertTrue(!set.finisher(set.combo()[0], 0), w + ": первый удар — обычный");
            int different = new LinkedHashSet<>(Arrays.asList(set.combo())).size();
            assertTrue(different >= (w.endsWith("_axe") ? 2 : 3), w + ": приёмов в серии " + different);
            assertTrue(seen.add(List.of(set.combo())) || w.endsWith("_axe"), w + ": серия как у другого оружия");
        }
    }

    @Test
    void swingSoundsExist() throws Exception {
        String sounds = Files.readString(ASSETS.resolve("sounds.json"));
        for (Strike.Sound s : Strike.Sound.values())
            if (s.event != null) assertTrue(sounds.contains("\"" + s.event + "\""), s.event);
    }
}
