package arcanum;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Мебель мага (п. 4.128): у каждой вещи есть вид, добыча, рецепт и имя, теги ведут на настоящее. */
class DecorTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/arcanum"), DATA = Path.of("src/main/resources/data");
    private static final List<String> IDS = List.of("mage_armchair", "mage_bench", "starry_rug", "floating_candles", "ether_chandelier", "armillary_sphere", "telescope",
            "display_case", "wall_shelf", "silverwood_bookshelf", "honeywood_bookshelf", "veilwood_bookshelf", "moon_marble", "moon_marble_stairs", "moon_marble_slab",
            "moon_marble_bricks", "moon_marble_brick_stairs", "moon_marble_brick_slab", "moon_marble_brick_wall", "moon_marble_pillar", "chiseled_moon_marble");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void everyPieceIsWired() throws IOException {
        StringBuilder results = new StringBuilder();
        try (Stream<Path> files = Files.walk(DATA.resolve("arcanum/recipe"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                JsonElement r = json(p).get("result");
                if (r != null) results.append(r).append('\n');
            }
        }
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json")), en = json(ASSETS.resolve("lang/en_us.json"));
        for (String id : IDS) {
            assertTrue(Files.exists(ASSETS.resolve("blockstates/" + id + ".json")), id + ": нет состояний");
            assertTrue(Files.exists(ASSETS.resolve("models/item/" + id + ".json")), id + ": нет модели предмета");
            assertTrue(Files.exists(DATA.resolve("arcanum/loot_table/blocks/" + id + ".json")), id + ": нет добычи");
            assertTrue(results.toString().contains("\"arcanum:" + id + "\""), id + ": нечем сделать");
            assertTrue(ru.has("block.arcanum." + id) && en.has("block.arcanum." + id), id + ": нет имени");
        }
    }

    @Test
    void blockstatesPointToModels() throws IOException {
        Pattern model = Pattern.compile("\"model\"\\s*:\\s*\"arcanum:([^\"]+)\"");
        for (String id : IDS) {
            Matcher m = model.matcher(Files.readString(ASSETS.resolve("blockstates/" + id + ".json")));
            int n = 0;
            while (m.find()) {
                n++;
                assertTrue(Files.exists(ASSETS.resolve("models/" + m.group(1) + ".json")), id + ": нет модели " + m.group(1));
            }
            assertTrue(n > 0, id + ": пустые состояния");
        }
    }

    /** Части, которые крутит DecorRenderer, запечены: без них сфера и телескоп были бы розово-чёрными. */
    @Test
    void movingPartsAreBaked() {
        for (String part : List.of("floating_candle", "ether_chandelier_ring", "ether_chandelier_ring_dim", "armillary_equator", "armillary_meridian",
                "armillary_ecliptic", "armillary_sun", "armillary_moon", "telescope_tube"))
            assertTrue(Files.exists(ASSETS.resolve("models/block/" + part + ".json")), "нет части " + part);
    }

    /** Золото ковра лежит выше ворса: разводка совпадающих граней однажды утопила кайму, и её не было видно (п. 4.141). */
    @Test
    void rugTrimLiesOnTop() throws IOException {
        for (int mask = 0; mask < 16; mask++) {
            double pile = -1, gold = -1;
            for (JsonElement e : json(ASSETS.resolve("models/block/starry_rug_" + mask + ".json")).getAsJsonArray("elements")) {
                JsonObject up = e.getAsJsonObject().getAsJsonObject("faces").getAsJsonObject("up");
                if (up == null) continue;
                double top = e.getAsJsonObject().getAsJsonArray("to").get(1).getAsDouble();
                if (up.get("texture").getAsString().equals("#gold")) gold = top;
                else pile = top;
            }
            assertTrue(pile > 0 && gold > pile + 0.005, "ковёр " + mask + ": ворс " + pile + ", золото " + gold);
        }
    }

    @Test
    void starSignsAreRealStructures() throws IOException {
        var values = json(DATA.resolve("arcanum/tags/worldgen/structure/star_signs.json")).getAsJsonArray("values");
        assertTrue(values.size() >= 3, "звёздам не на что указать");
        for (JsonElement v : values) {
            String id = v.getAsString();
            assertTrue(id.startsWith("arcanum:") && Files.exists(DATA.resolve("arcanum/worldgen/structure/" + id.substring(8) + ".json")), "нет места " + id);
        }
    }
}
