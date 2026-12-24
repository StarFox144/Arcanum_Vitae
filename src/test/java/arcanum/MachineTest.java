package arcanum;

import arcanum.machine.logic.MachineMath;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Большие машины (п. 4.132): счёт и рецепты помола и сплавов. */
class MachineTest {
    private static final Path DATA = Path.of("src/main/resources/data/arcanum"), ASSETS = Path.of("src/main/resources/assets/arcanum");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static Map<String, JsonObject> read(String folder) throws IOException {
        Map<String, JsonObject> out = new TreeMap<>();
        try (var s = Files.list(DATA.resolve(folder))) {
            for (Path p : s.toList()) out.put(p.getFileName().toString().replace(".json", ""), json(p));
        }
        return out;
    }

    @Test
    void batchesNeverOverspend() {
        assertEquals(2, MachineMath.batch(64, 2, 0.4f, 100));
        assertEquals(1, MachineMath.batch(64, 2, 0.4f, 0.5f));
        assertEquals(0, MachineMath.batch(64, 8, 0.15f, 0.1f));
        assertEquals(8, MachineMath.batch(9, 8, 0.15f, 1.2f), "ровно на восемь");
        assertEquals(3, MachineMath.batch(3, 8, 0, 0));
    }

    @Test
    void auraIsNeverDrainedDry() {
        float chunk = 150, stored = 0;
        for (int i = 0; i < 1000; i++) {
            float d = MachineMath.draw(stored, chunk, 150);
            assertTrue(d >= 0 && d <= MachineMath.DRAW);
            chunk -= d;
            stored = Math.max(0, stored + d - 0.5f);
        }
        assertTrue(chunk >= 150 * MachineMath.SPARE - 1e-3, "осталось " + chunk);
        assertEquals(0, MachineMath.draw(MachineMath.CAPACITY, 150, 150));
    }

    @Test
    void helperHalvesTimeAndRollsAreFair() {
        assertEquals(40, MachineMath.ticks(80, true));
        assertEquals(80, MachineMath.ticks(80, false));
        assertEquals(1, MachineMath.ticks(1, true));
        assertEquals(1, MachineMath.roll(0.5f, 0.2f));
        assertEquals(0, MachineMath.roll(0.5f, 0.7f));
        assertEquals(2, MachineMath.roll(1.6f, 0.3f));
        assertEquals(1, MachineMath.roll(1f, 0.0001f));
    }

    /** Сборка идёт снизу вверх, к концу стоит всё, рывков вниз нет. */
    @Test
    void partsRiseInOrder() {
        for (int i = 0; i < 12; i++) {
            assertEquals(0, MachineMath.part(0, i, 12), 1e-5);
            assertEquals(1, MachineMath.part(MachineMath.ASSEMBLE, i, 12), 1e-5);
        }
        for (int t = 0; t <= MachineMath.ASSEMBLE; t++) for (int i = 0; i < 12; i++) {
            float v = MachineMath.part(t, i, 12);
            assertTrue(v >= 0 && v < 1.2f, t + "/" + i + ": " + v);
        }
        assertTrue(MachineMath.part(15, 0, 12) > 0.6f && MachineMath.part(15, 11, 12) < 1e-4f);
    }

    private static void known(JsonObject lang, String id, String where) {
        assertTrue(id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"), where + ": " + id);
        if (id.startsWith("arcanum:")) assertTrue(lang.has("item." + id.replace(':', '.')) || lang.has("block." + id.replace(':', '.')), where + ": нет предмета " + id);
    }

    @Test
    void millingRecipesAreSound() throws IOException {
        JsonObject lang = json(ASSETS.resolve("lang/ru_ru.json"));
        var all = read("recipe/milling");
        assertTrue(all.size() >= 50, "рецептов " + all.size());
        all.forEach((id, r) -> {
            assertEquals("arcanum:milling", r.get("type").getAsString());
            var in = r.get("ingredient");
            for (var i : in.isJsonArray() ? in.getAsJsonArray() : List.of(in)) if (i.getAsJsonObject().has("item")) known(lang, i.getAsJsonObject().get("item").getAsString(), id);
            known(lang, r.getAsJsonObject("result").get("id").getAsString(), id);
            float ether = r.get("ether").getAsFloat();
            assertTrue(ether > 0 && 2 * ether <= MachineMath.CAPACITY && r.get("time").getAsInt() >= 20, id);
            if (r.has("extra")) r.getAsJsonArray("extra").forEach(x -> {
                float c = x.getAsJsonObject().get("chance").getAsFloat();
                assertTrue(c > 0 && c <= 1, id + ": вероятность " + c);
                known(lang, x.getAsJsonObject().getAsJsonObject("item").get("id").getAsString(), id);
            });
        });
        // молотый металл плавится обратно в слиток и в печи, и в плавильне
        for (String m : List.of("iron", "gold", "copper", "ash_iron")) for (String kind : List.of("smelting", "blasting"))
            assertTrue(Files.exists(DATA.resolve("recipe/" + m + "_ingot_from_" + kind + "_crushed_" + m + ".json")), m + " " + kind);
    }

    @Test
    void alloyRecipesAreSound() throws IOException {
        JsonObject lang = json(ASSETS.resolve("lang/ru_ru.json"));
        var all = read("recipe/alloying");
        assertTrue(all.size() >= 5);
        all.forEach((id, r) -> {
            assertEquals("arcanum:alloying", r.get("type").getAsString());
            var parts = r.getAsJsonArray("ingredients");
            assertTrue(parts.size() >= 2 && parts.size() <= 6, id);
            parts.forEach(p -> {
                assertTrue(p.getAsJsonObject().get("count").getAsInt() > 0, id);
                if (p.getAsJsonObject().has("item")) known(lang, p.getAsJsonObject().get("item").getAsString(), id);
            });
            if (r.has("essences")) r.getAsJsonObject("essences").entrySet().forEach(x -> assertTrue(Files.exists(DATA.resolve("arcanum/essence/" + x.getKey().substring(8) + ".json")), id + ": " + x.getKey()));
            known(lang, r.getAsJsonObject("result").get("id").getAsString(), id);
            assertTrue(r.get("ether").getAsFloat() <= MachineMath.CAPACITY, id);
        });
    }
}
