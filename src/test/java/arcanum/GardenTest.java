package arcanum;

import arcanum.essence.logic.EssenceTree;
import arcanum.garden.logic.GardenMath;
import arcanum.garden.logic.RoomScan;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Магический сад (п. 4.143): рост, урожай, скрещивание, формы, комната теплицы. */
class GardenTest {
    private static EssenceTree tree() throws IOException {
        Map<String, List<String>> parents = new HashMap<>();
        try (Stream<Path> files = Files.list(Path.of("src/main/resources/data/arcanum/arcanum/essence"))) {
            for (Path f : files.toList()) {
                String json = Files.readString(f), row = json.contains("\"parents\"") ? json.substring(json.indexOf("\"parents\"") + 9) : "[]";
                List<String> ps = new ArrayList<>();
                Matcher m = Pattern.compile("arcanum:[a-z_]+").matcher(row.substring(0, row.indexOf(']')));
                while (m.find()) ps.add(m.group());
                parents.put("arcanum:" + f.getFileName().toString().replace(".json", ""), ps);
            }
        }
        return new EssenceTree(parents);
    }

    @Test
    void growthPaysOff() {
        for (int tier = 1; tier <= 4; tier++) {
            double g = GardenMath.growth(tier, false, false);
            assertTrue(g > 0.2 && g < 0.5, "шанс роста " + g);
            assertTrue(GardenMath.growth(tier, true, false) > 1.9 * g, "теплица ускоряет вдвое");
            assertTrue(GardenMath.growth(tier + 1, false, false) < g, "старшие растут дольше");
            assertTrue(GardenMath.cost(tier, true) < GardenMath.cost(tier, false), "в теплице дешевле");
            // от листьев до цветка: 3–15 минут
            double minutes = (GardenMath.RIPE - GardenMath.AFTER) / g * 68.27 / 60;
            assertTrue(minutes > 3 && minutes < 15, "урожай раз в " + minutes);
        }
        for (double r = 0; r < 1; r += 0.1) {
            assertEquals(1, GardenMath.harvest(1, r));
            assertTrue(GardenMath.harvest(2, r) >= 1 && GardenMath.harvest(2, r) <= 2);
            assertTrue(GardenMath.harvest(3, r) >= 2 && GardenMath.harvest(3, r) <= 3);
        }
    }

    /** Из шести первичных скрещиванием можно вывести все эссенции: у каждой составной родители дают именно её. */
    @Test
    void everyEssenceCanBeBred() throws IOException {
        EssenceTree t = tree();
        assertEquals(42, t.ids().size());
        for (String id : t.ids()) {
            List<String> p = t.parents(id);
            if (p.isEmpty()) continue;
            assertEquals(id, GardenMath.child(t, p.get(0), p.get(1)));
            assertEquals(id, GardenMath.child(t, p.get(1), p.get(0)));
            assertEquals(id, GardenMath.cross(t, p.get(0), 1, p.get(1), 1, 0.39, 0).essence());
        }
        java.util.Set<String> have = new java.util.HashSet<>(GardenMath.FORMS);
        for (int step = 0; step < 6; step++) for (String id : t.ids()) if (!t.parents(id).isEmpty() && have.containsAll(t.parents(id))) have.add(id);
        assertEquals(t.ids(), have);
    }

    @Test
    void crossingRules() throws IOException {
        EssenceTree t = tree();
        String fire = "arcanum:ignis", water = "arcanum:aqua", steam = "arcanum:vapor", mind = "arcanum:mens";
        assertNull(GardenMath.cross(t, steam, 3, mind, 3, 0, 0), "чужие не дают ничего");
        assertEquals(new GardenMath.Child(fire, 2), GardenMath.cross(t, fire, 1, fire, 1, 0.9, 0.1), "сорт растёт");
        assertEquals(new GardenMath.Child(fire, 1), GardenMath.cross(t, fire, 1, fire, 1, 0.9, 0.9));
        assertEquals(new GardenMath.Child(fire, 3), GardenMath.cross(t, fire, 3, fire, 3, 0.9, 0.1), "лучше дивного не бывает");
        assertEquals(steam, GardenMath.cross(t, fire, 1, water, 1, 0.1, 0.1).essence());
        assertEquals(3, GardenMath.cross(t, fire, 3, water, 3, 0.1, 0.1).quality(), "сорт передаётся");
        assertEquals(fire, GardenMath.cross(t, fire, 1, water, 1, 0.6, 0.1).essence());
        assertEquals(water, GardenMath.cross(t, fire, 1, water, 1, 0.95, 0.1).essence());
        assertTrue(GardenMath.novelty(3, 3) > GardenMath.novelty(1, 1) && GardenMath.novelty(3, 3) <= 0.8);
    }

    @Test
    void formsAreSpread() throws IOException {
        EssenceTree t = tree();
        int[] n = new int[GardenMath.FORMS.size()];
        for (String id : t.ids()) {
            assertTrue(GardenMath.shaped(id), "без формы: " + id);
            n[GardenMath.form(t, id)]++;
        }
        for (int i = 0; i < n.length; i++) assertTrue(n[i] >= 6 && n[i] <= 8, "форма " + i + ": " + n[i]);
        for (int i = 0; i < n.length; i++) assertEquals(i, GardenMath.form(t, GardenMath.FORMS.get(i)), "первичная — своей формы");
        Map<String, List<String>> odd = new HashMap<>();
        for (String id : t.ids()) odd.put(id, t.parents(id));
        odd.put("other:slime", List.of("arcanum:aqua", "arcanum:venenum"));
        assertEquals(0, GardenMath.form(new EssenceTree(odd), "other:slime"), "чужая — по составу");
    }

    /** Коробка w×h×d; крыша из стекла там, где roof(x, z). */
    private static RoomScan.World box(int w, int h, java.util.function.BiPredicate<Integer, Integer> glass, boolean hole) {
        return (x, y, z) -> {
            if (y >= -1 && y < h && Math.abs(x) <= w && Math.abs(z) <= w) return RoomScan.Cell.OPEN;
            if (hole && x == w + 1 && y == 0 && z == 0) return RoomScan.Cell.OPEN;
            if (x > w + 1) return RoomScan.Cell.OPEN;
            return y == h && glass.test(x, z) ? RoomScan.Cell.GLASS : RoomScan.Cell.WALL;
        };
    }

    @Test
    void greenhouseRooms() {
        var fine = RoomScan.scan(box(3, 3, (x, z) -> true, false));
        assertEquals(RoomScan.Verdict.FINE, fine.verdict());
        assertEquals(7 * 7 * 4, fine.air().size());
        assertEquals(RoomScan.Verdict.OPEN, RoomScan.scan(box(3, 3, (x, z) -> true, true)).verdict(), "дыра в стене");
        assertEquals(RoomScan.Verdict.DARK, RoomScan.scan(box(3, 3, (x, z) -> x == 0, false)).verdict(), "глухая крыша");
        assertEquals(RoomScan.Verdict.FINE, RoomScan.scan(box(3, 3, (x, z) -> x <= 0, false)).verdict(), "половины стекла хватает");
        assertEquals(RoomScan.Verdict.SMALL, RoomScan.scan(box(0, 1, (x, z) -> true, false)).verdict());
        for (int[] c : new int[][]{{0, 0, 0}, {-300, 40, 511}, {17, -512, -3}}) assertArrayEquals(c, RoomScan.unpack(RoomScan.pack(c[0], c[1], c[2])));
    }
}
