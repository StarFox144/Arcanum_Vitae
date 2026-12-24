package arcanum;

import arcanum.brew.logic.BrewMath;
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

import static org.junit.jupiter.api.Assertions.*;

/** Зелья и медовая кухня (п. 4.126): числа настоев, рецепты Тигля, картинки, имена и подсказки. */
class BrewTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/arcanum"), DATA = Path.of("src/main/resources/data/arcanum");
    private static final List<String> BREWS = List.of("stoneskin", "phoenix", "stormblood", "ether_tide", "truesight", "honeyward", "bounce", "umbral");
    private static final List<String> DISHES = List.of("honey_gingerbread", "glazed_salmon", "forest_stew", "glowcap_soup", "jelly_treat", "caramel_comb", "evening_tea", "honey_cake");

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    @Test
    void bounceGivesBackLessThanItTook() {
        assertEquals(0, BrewMath.bounce(1), 1e-9, "с порога не прыгает");
        double last = 0;
        for (double fall = 2; fall <= 60; fall += 0.5) {
            double v = BrewMath.bounce(fall);
            assertTrue(v >= last && v <= BrewMath.BOUNCE_TOP, "скорость растёт до потолка: " + fall);
            last = v;
            // подъём с этой скоростью по ванильным правилам: тяга 0.08, сопротивление 0.98
            double h = 0, vy = v;
            while (vy > 0) {
                h += vy;
                vy = (vy - 0.08) * 0.98;
            }
            assertTrue(h < fall, "с " + fall + " отскочил на " + h + " — выше, чем падал");
        }
        assertTrue(BrewMath.bounce(20) > 1, "с двадцати блоков отскок заметный");
    }

    @Test
    void vortexPullsToTheMiddleAndLetsGo() {
        assertEquals(0, BrewMath.pull(0.3), 1e-9, "в середине не дёргает");
        assertEquals(0, BrewMath.pull(BrewMath.PULL_RADIUS + 0.1), 1e-9);
        assertTrue(BrewMath.pull(1) > BrewMath.pull(6) && BrewMath.pull(6) > 0, "у края слабее");
        assertEquals(7, BrewMath.stone(10), 1e-4);
        assertTrue(BrewMath.STORM_DAMAGE * BrewMath.STORM_JUMPS < 10, "искры — довесок, а не главный удар");
    }

    /** У каждого настоя свой рецепт со своей травой, открытый записью, что на него ссылается; эссенции влезают в Тигель. */
    @Test
    void recipesAreWired() throws IOException {
        Set<String> herbs = new HashSet<>(), mixes = new HashSet<>();
        for (String b : BREWS) {
            JsonObject r = json(DATA.resolve("recipe/crucible/brew_" + b + ".json"));
            assertEquals("arcanum:elixir_" + b, r.getAsJsonObject("result").get("id").getAsString());
            assertEquals(BrewMath.PORTIONS, r.getAsJsonObject("result").get("count").getAsInt());
            assertTrue(herbs.add(r.get("catalyst").toString()), b + ": трава уже занята другим настоем");
            assertTrue(mixes.add(r.get("essences").toString()), b + ": состав повторяется");
            int sum = 0;
            for (Map.Entry<String, JsonElement> e : r.getAsJsonObject("essences").entrySet()) sum += e.getValue().getAsInt();
            assertTrue(sum >= 12 && sum <= 40, b + ": эссенций " + sum);
            String entry = r.get("research").getAsString().replace("arcanum:", "");
            Path page = Files.walk(DATA).filter(p -> p.toString().replace('\\', '/').endsWith(entry + ".json")).findFirst().orElseThrow(() -> new AssertionError("нет записи " + entry));
            assertTrue(Files.readString(page).contains("arcanum:crucible/brew_" + b), entry + " не показывает рецепт " + b);
        }
    }

    @Test
    void everythingHasIconNameAndHint() throws IOException {
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json")), en = json(ASSETS.resolve("lang/en_us.json"));
        for (JsonObject lang : List.of(ru, en)) {
            for (String b : BREWS)
                for (String key : List.of("item.arcanum.elixir_" + b, "item.arcanum.flask_" + b, "effect.arcanum." + b, "brew.arcanum." + b, "tooltip.arcanum.elixir." + b, "tooltip.arcanum.flask." + b))
                    assertTrue(lang.has(key), "нет строки " + key);
            for (String d : DISHES) assertTrue(lang.has("item.arcanum." + d) || lang.has("block.arcanum." + d), "нет имени " + d);
            for (String key : List.of("effect.arcanum.cozy", "item.arcanum.throwing_flask", "tooltip.arcanum.throwing_flask", "tooltip.arcanum.elixir_time", "tooltip.arcanum.evening_tea",
                    "message.arcanum.brew_dumped", "message.arcanum.brew_busy", "hud.arcanum.brew", "entity.arcanum.thrown_flask"))
                assertTrue(lang.has(key), "нет строки " + key);
        }
        for (String b : BREWS) {
            assertTrue(Files.exists(ASSETS.resolve("textures/mob_effect/" + b + ".png")), "значок эффекта " + b);
            for (String i : List.of("elixir_" + b, "flask_" + b)) {
                assertTrue(Files.exists(ASSETS.resolve("models/item/" + i + ".json")), "модель " + i);
                assertTrue(Files.exists(ASSETS.resolve("textures/item/" + i + ".png")), "картинка " + i);
            }
        }
        assertTrue(Files.exists(ASSETS.resolve("textures/mob_effect/cozy.png")));
        for (String d : DISHES) assertTrue(Files.exists(ASSETS.resolve("models/item/" + d + ".json")), "модель " + d);
        for (int i = 0; i < 6; i++) assertTrue(json(ASSETS.resolve("blockstates/honey_cake.json")).toString().contains("eaten=" + i), "вид пирога без " + i + " кусков");
    }
}
