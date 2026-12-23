package arcanum;

import arcanum.tower.logic.ErrandMath;
import arcanum.tower.logic.TowerMath;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Башня мага, поручения, дома алхимика (п. 4.123): расчёты и данные без игры. */
class TowerTest {
    private static final Path RES = Path.of("src/main/resources");

    @Test
    void hatNarrowsToTip() {
        for (double[] hat : List.of(TowerMath.HAT, TowerMath.TURRET_HAT, TowerMath.ORIEL_HAT))
            for (int i = 1; i < hat.length; i++) assertTrue(hat[i] < hat[i - 1], "слой " + i);
        assertTrue(TowerMath.HAT[0] > TowerMath.wallRadius(TowerMath.HEART) + 1, "поля шире стен");
        for (int i = 1; i < TowerMath.HAT.length; i++) {
            int step = TowerMath.hatShift(i) - TowerMath.hatShift(i - 1);
            assertTrue(step == 0 || step == 1, "кончик гнётся по блоку");
            // сдвинутый слой держится на нижнем
            assertTrue(step <= TowerMath.HAT[i - 1], "слой " + i + " висит");
        }
    }

    @Test
    void stairsClimbOneStorey() {
        for (int i = 0; i < 8; i++) {
            int rise = TowerMath.stairRise(i);
            assertTrue(rise >= 1 && rise <= TowerMath.STOREY);
            if (i > 0) assertTrue(rise - TowerMath.stairRise(i - 1) <= 1, "ступень " + i);
        }
        assertEquals(TowerMath.STOREY, TowerMath.stairRise(7));
        assertTrue(TowerMath.landing(7) && !TowerMath.landing(0));
        for (int i = 1; i < TowerMath.FLOORS.length; i++) assertEquals(TowerMath.STOREY, TowerMath.FLOORS[i] - TowerMath.FLOORS[i - 1]);
    }

    @Test
    void terraceBlendsIntoGround() {
        assertEquals(0, TowerMath.terrace(9, 5));
        assertEquals(9, TowerMath.terrace(9, 18));
        int last = 0;
        for (double d = TowerMath.TERRACE; d <= TowerMath.EDGE; d += 0.25) {
            int h = TowerMath.terrace(9, d);
            assertTrue(h >= last && h - last <= 1, "уступ на " + d);
            last = h;
        }
    }

    @Test
    void lampsLightFromGroundUp() {
        int below = 40, above = 10, last = Integer.MIN_VALUE;
        for (int t = 1; t <= TowerMath.WAKE_TICKS; t++) {
            int layer = TowerMath.wakeLayer(t, below, above);
            assertTrue(layer >= last, "такт " + t);
            last = layer;
        }
        assertEquals(above, last);
        assertTrue(TowerMath.complete(63) && !TowerMath.complete(31));
    }

    @Test
    void renownTiers() {
        assertEquals(0, ErrandMath.tier(0));
        assertEquals(0, ErrandMath.tier(1));
        assertEquals(1, ErrandMath.tier(2));
        assertEquals(2, ErrandMath.tier(5));
        assertEquals(2, ErrandMath.tier(500));
        assertEquals(2, ErrandMath.toNext(0));
        assertEquals(1, ErrandMath.toNext(4));
        assertEquals(0, ErrandMath.toNext(5));
    }

    @Test
    void offersAreStableAndFair() {
        Map<String, Integer> w = new TreeMap<>();
        for (int i = 0; i < 10; i++) w.put("e" + i, i == 0 ? 0 : i == 9 ? 30 : 10);
        int[] seen = new int[10];
        for (long seed = 0; seed < 4000; seed++) {
            List<String> o = ErrandMath.offers(seed * 7919, w, 3);
            assertEquals(3, new HashSet<>(o).size());
            assertEquals(o, ErrandMath.offers(seed * 7919, w, 3));
            o.forEach(id -> seen[id.charAt(1) - '0']++);
        }
        assertEquals(0, seen[0], "вес 0 не предлагают");
        for (int i = 1; i < 9; i++) assertTrue(seen[i] > 900 && seen[i] < 1700, "e" + i + ": " + seen[i]);
        assertTrue(seen[9] > 2 * seen[1] * 0.8, "тяжёлое чаще: " + seen[9] + " против " + seen[1]);
        // новая запись не меняет порядок прежних
        List<String> before = ErrandMath.offers(5, w, 10);
        w.put("zz", 10);
        List<String> after = ErrandMath.offers(5, w, 11).stream().filter(s -> !s.equals("zz")).toList();
        assertEquals(before, after);
    }

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void errandsHaveTextsAndRealTargets() throws IOException {
        JsonObject ru = json(RES.resolve("assets/arcanum/lang/ru_ru.json")), en = json(RES.resolve("assets/arcanum/lang/en_us.json"));
        List<Path> files;
        try (var s = Files.list(RES.resolve("data/arcanum/arcanum/errand"))) {
            files = s.toList();
        }
        assertTrue(files.size() >= 15);
        int easy = 0;
        for (Path f : files) {
            String id = f.getFileName().toString().replace(".json", "");
            JsonObject d = json(f);
            for (JsonObject lang : List.of(ru, en)) {
                assertTrue(lang.has("errand.arcanum." + id), id + ": название");
                assertTrue(lang.has("errand.arcanum." + id + ".text"), id + ": слова");
                if (d.get("target").getAsString().startsWith("#")) assertTrue(lang.has("errand.arcanum." + id + ".goal"), id + ": цель");
            }
            if (!d.has("renown")) easy++;
            assertTrue(d.getAsJsonArray("rewards").size() >= 1 && d.getAsJsonArray("rewards").size() <= 3, id + ": награды влезают в карточку");
            Set<String> items = new HashSet<>();
            for (JsonElement r : d.getAsJsonArray("rewards")) items.add(r.getAsJsonObject().get("id").getAsString());
            if (d.get("kind").getAsString().equals("bring") && !d.get("target").getAsString().startsWith("#")) items.add(d.get("target").getAsString());
            for (String item : items) if (item.startsWith("arcanum:"))
                assertTrue(Files.exists(RES.resolve("assets/arcanum/models/item/" + item.substring(8) + ".json")), id + ": нет предмета " + item);
            if (d.get("kind").getAsString().equals("hunt") && d.get("target").getAsString().startsWith("arcanum:"))
                assertTrue(ru.has("entity.arcanum." + d.get("target").getAsString().substring(8)), id + ": нет существа");
        }
        assertTrue(easy >= ErrandMath.OFFERS + ErrandMath.MAX_ACTIVE, "новичку есть что предложить и после трёх взятых");
    }
}
