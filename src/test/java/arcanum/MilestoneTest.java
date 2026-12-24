package arcanum;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Достижения, музыка и пластинки (п. 4.127): дерево без обрывов, у каждого есть имя, значок и способ его получить. */
class MilestoneTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/arcanum"), DATA = Path.of("src/main/resources/data/arcanum"),
            CODE = Path.of("src/main/java/arcanum");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static Map<String, JsonObject> tree() throws IOException {
        Map<String, JsonObject> out = new TreeMap<>();
        try (Stream<Path> files = Files.list(DATA.resolve("advancement"))) {
            for (Path p : files.toList()) out.put(p.getFileName().toString().replace(".json", ""), json(p));
        }
        return out;
    }

    private static String code() throws IOException {
        StringBuilder all = new StringBuilder();
        try (Stream<Path> files = Files.walk(CODE)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) all.append(Files.readString(p));
        }
        return all.toString();
    }

    @Test
    void everyAdvancementHangsOnTheRoot() throws IOException {
        Map<String, JsonObject> tree = tree();
        assertTrue(tree.size() >= 40, "достижений " + tree.size());
        for (String name : tree.keySet()) {
            Set<String> seen = new HashSet<>();
            for (String at = name; !at.equals("root"); ) {
                assertTrue(seen.add(at), "круг в дереве: " + name);
                assertTrue(tree.containsKey(at), name + ": нет предка " + at);
                at = tree.get(at).get("parent").getAsString().replace("arcanum:", "");
            }
        }
    }

    @Test
    void everyAdvancementHasTextsAndIcon() throws IOException {
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json")), en = json(ASSETS.resolve("lang/en_us.json"));
        for (var e : tree().entrySet()) {
            for (String part : new String[]{"title", "description"}) {
                String key = "advancements.arcanum." + e.getKey() + "." + part;
                assertTrue(ru.has(key) && en.has(key), "нет строки " + key);
            }
            String icon = e.getValue().getAsJsonObject("display").getAsJsonObject("icon").get("id").getAsString().replace("arcanum:", "");
            assertTrue(Files.exists(ASSETS.resolve("models/item/" + icon + ".json")), e.getKey() + ": нет предмета " + icon);
        }
    }

    /** Условие «impossible» выполняет только код: без вызова достижение получить нельзя. */
    @Test
    void codeAwardsWhatTheGameCannotSee() throws IOException {
        String code = code();
        for (var e : tree().entrySet()) {
            JsonObject criteria = e.getValue().getAsJsonObject("criteria");
            for (String c : criteria.keySet()) {
                if (!criteria.getAsJsonObject(c).get("trigger").getAsString().equals("minecraft:impossible")) continue;
                assertTrue(code.contains(", \"" + e.getKey() + "\""), "никто не выдаёт " + e.getKey());
                if (!c.equals("done")) assertTrue(code.contains("\"" + c + "\""), e.getKey() + ": код не знает шага " + c);
            }
        }
    }

    /** Предметы, биомы и постройки из условий есть в моде. */
    @Test
    void conditionsNameRealThings() throws IOException {
        for (var e : tree().entrySet()) {
            for (var c : e.getValue().getAsJsonObject("criteria").entrySet()) {
                String text = c.getValue().toString();
                var m = java.util.regex.Pattern.compile("\"(items|biomes|structures)\":\"arcanum:([a-z_]+)\"").matcher(text);
                while (m.find()) {
                    Path p = switch (m.group(1)) {
                        case "items" -> ASSETS.resolve("models/item/" + m.group(2) + ".json");
                        case "biomes" -> DATA.resolve("worldgen/biome/" + m.group(2) + ".json");
                        default -> DATA.resolve("worldgen/structure/" + m.group(2) + ".json");
                    };
                    assertTrue(Files.exists(p), e.getKey() + ": нет " + p);
                }
            }
        }
    }

    @Test
    void musicPlaysWhereItIsNamed() throws IOException {
        JsonObject sounds = json(ASSETS.resolve("sounds.json"));
        int biomes = 0;
        try (Stream<Path> files = Files.list(DATA.resolve("worldgen/biome"))) {
            for (Path p : files.toList()) {
                JsonObject effects = json(p).getAsJsonObject("effects");
                if (!effects.has("music")) continue;
                String id = effects.getAsJsonObject("music").get("sound").getAsString();
                if (!id.startsWith("arcanum:")) continue;
                biomes++;
                assertTrue(sounds.has(id.substring(8)), p.getFileName() + ": нет звука " + id);
            }
        }
        assertTrue(biomes >= 6, "музыка в " + biomes + " биомах");
        for (var e : sounds.entrySet()) {
            if (!e.getKey().startsWith("music")) continue;
            for (var s : e.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                JsonObject o = s.getAsJsonObject();
                assertTrue(o.get("stream").getAsBoolean(), e.getKey() + ": музыку играют потоком");
                Path ogg = ASSETS.resolve("sounds/" + o.get("name").getAsString().replace("arcanum:", "") + ".ogg");
                assertTrue(Files.size(ogg) > 100_000, "пустая запись " + ogg);
            }
        }
    }

    /** Пластинка: запись моно (иначе проигрыватель слышно одинаково везде), длина указана, добыть её где-то можно. */
    @Test
    void everyDiscCanBeFoundAndPlayed() throws IOException {
        StringBuilder ways = new StringBuilder(Files.readString(CODE.resolve("tower/ArcanistTrades.java")));
        try (Stream<Path> files = Files.list(DATA.resolve("loot_table/chests"))) {
            for (Path p : files.toList()) ways.append(Files.readString(p));
        }
        JsonObject sounds = json(ASSETS.resolve("sounds.json"));
        try (Stream<Path> files = Files.list(DATA.resolve("jukebox_song"))) {
            for (Path p : files.toList()) {
                String name = p.getFileName().toString().replace(".json", "");
                JsonObject song = json(p);
                assertTrue(song.get("length_in_seconds").getAsDouble() > 60, name + ": слишком короткая");
                assertTrue(ways.indexOf("music_disc_" + name) >= 0, "негде взять " + name);
                String track = sounds.getAsJsonObject("music_disc." + name).getAsJsonArray("sounds").get(0).getAsJsonObject().get("name").getAsString();
                byte[] ogg = Files.readAllBytes(ASSETS.resolve("sounds/" + track.replace("arcanum:", "") + ".ogg"));
                String head = new String(ogg, 0, 200, java.nio.charset.StandardCharsets.ISO_8859_1);
                assertEquals(1, ogg[head.indexOf("\u0001vorbis") + 11], name + ": не моно");
            }
        }
    }
}
