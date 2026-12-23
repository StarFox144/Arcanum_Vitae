package arcanum;

import arcanum.familiar.logic.BondMath;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Фамильяры (п. 4.121): счёт уровней уз и полнота данных — лакомства, портреты, тексты карточки. */
class FamiliarTest {
    private static final List<String> KINDS = List.of("moon_lynx", "ether_moth", "mist_heron", "frost_stag", "void_ray");
    private static final Path RES = Path.of("src/main/resources");

    @Test
    void levelsGrowWithXp() {
        assertEquals(1, BondMath.level(0));
        int was = 1;
        for (int xp = 0; xp <= 600; xp++) {
            int l = BondMath.level(xp);
            assertTrue(l == was || l == was + 1, "уровень скачет на " + xp);
            if (l != was) assertEquals(xp, BondMath.threshold(l), "порог уровня " + l);
            float p = BondMath.progress(xp);
            assertTrue(p >= 0 && p <= 1, xp + " → " + p);
            was = l;
        }
        assertEquals(BondMath.MAX_LEVEL, was);
        assertEquals(1f, BondMath.progress(BondMath.threshold(BondMath.MAX_LEVEL)));
        assertEquals(0f, BondMath.progress(BondMath.threshold(3)));
        assertEquals(BondMath.threshold(BondMath.MAX_LEVEL), BondMath.threshold(99));
    }

    @Test
    void tamingAlwaysEnds() {
        for (int odds : new int[]{2, 3, 4}) {
            assertFalse(BondMath.tamed(0.99f, odds + 1, odds));
            assertTrue(BondMath.tamed(0.99f, odds + 2, odds));
            assertTrue(BondMath.tamed(0f, 1, odds));
        }
    }

    @Test
    void strengthGrowsWithLevel() {
        for (int l = 2; l <= BondMath.MAX_LEVEL; l++) {
            assertTrue(BondMath.rideSpeed(l, false) > BondMath.rideSpeed(l - 1, false));
            assertTrue(BondMath.flySpeed(l, true) > BondMath.flySpeed(l - 1, true));
            assertTrue(BondMath.fishInterval(l) < BondMath.fishInterval(l - 1));
            assertTrue(BondMath.health(6, 5, l) > BondMath.health(6, 5, l - 1));
        }
        assertTrue(BondMath.fishInterval(BondMath.MAX_LEVEL) > 600, "цапля не должна заваливать рыбой");
        assertTrue(BondMath.rideSpeed(1, true) > BondMath.rideSpeed(1, false), "по снегу быстрее");
        assertTrue(BondMath.flySpeed(1, true) > BondMath.flySpeed(BondMath.MAX_LEVEL, false), "в Изнанке скат быстрее, чем где-либо ещё");
        assertTrue(BondMath.rideSpeed(BondMath.MAX_LEVEL, true) < 0.3375, "не быстрее лучшей лошади");
    }

    @Test
    void everyKindHasTreatsPortraitAndTexts() throws IOException {
        for (String lang : List.of("ru_ru", "en_us")) {
            JsonObject names = json(RES.resolve("assets/arcanum/lang/" + lang + ".json"));
            for (String k : KINDS) {
                assertFalse(json(RES.resolve("data/arcanum/tags/item/familiar_treats/" + k + ".json")).getAsJsonArray("values").isEmpty(), k);
                assertTrue(Files.exists(RES.resolve("assets/arcanum/textures/gui/sprites/familiar_" + k + ".png")), k + ": нет портрета");
                for (int i = 1; i <= 3; i++) assertTrue(names.has("gui.arcanum.familiar." + k + "." + i), lang + " " + k + " " + i);
                assertTrue(names.has("gui.arcanum.familiar.order.roam." + k), lang + " " + k);
                assertTrue(names.get("gui.arcanum.familiar." + k + ".1").getAsString().contains("%s"), k + ": в первом умении — клавиша");
            }
        }
    }

    /** Все переводимые строки из кода фамильяров есть в обоих языках. */
    @Test
    void codeKeysAreTranslated() throws IOException {
        var pattern = java.util.regex.Pattern.compile("\"((?:message|gui|item|key|tooltip)\\.arcanum\\.[a-z_.]+)\"");
        List<Path> code = List.of(Path.of("src/main/java/arcanum/familiar/Familiars.java"), Path.of("src/main/java/arcanum/familiar/BondCharmItem.java"),
                Path.of("src/main/java/arcanum/client/FamiliarHud.java"), Path.of("src/main/java/arcanum/client/FamiliarScreen.java"),
                Path.of("src/main/java/arcanum/mob/EtherMoth.java"));
        for (String lang : List.of("ru_ru", "en_us")) {
            JsonObject names = json(RES.resolve("assets/arcanum/lang/" + lang + ".json"));
            for (Path p : code) {
                var m = pattern.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) if (!m.group(1).endsWith(".")) assertTrue(names.has(m.group(1)), lang + ": нет " + m.group(1) + " из " + p.getFileName());
            }
        }
    }

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
