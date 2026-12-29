package arcanum;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Все переводы мода (п. 4.165) — русский, английский и украинский — говорят об одном и том же и не ломают подстановок. */
class TranslationTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/arcanum");
    private static final Pattern SLOT = Pattern.compile("%(?:\\d+\\$)?[sd%]");
    /** Русские буквы, которых нет в украинском: признак непереведённого слова. */
    private static final Pattern RUSSIAN = Pattern.compile("[ыэёъЫЭЁЪ]");

    @Test
    void everyLanguageHasTheSameKeysAndSlots() throws IOException {
        JsonObject ru = json("lang/ru_ru.json");
        for (String code : List.of("en_us", "uk_ua")) {
            JsonObject other = json("lang/" + code + ".json");
            assertEquals(ru.keySet(), other.keySet(), "ключи ru_ru и " + code + " должны совпадать");
            for (String key : ru.keySet()) {
                String a = ru.get(key).getAsString(), b = other.get(key).getAsString();
                assertFalse(b.isBlank() && !a.isBlank(), code + " " + key + ": пусто");
                assertEquals(slots(a), slots(b), code + " " + key + ": подстановки");
            }
        }
    }

    @Test
    void ukrainianIsTranslatedEverywhere() throws IOException {
        for (String file : List.of("lang/uk_ua.json", "guide/uk_ua.json")) {
            List<String> texts = new ArrayList<>();
            collect(json(file), texts);
            assertTrue(texts.size() > 400, file);
            for (String t : texts) {
                assertFalse(RUSSIAN.matcher(t).find(), file + ": русское слово в «" + t + "»");
                for (String paragraph : t.split("\n")) assertEquals(1, paragraph.split("\\*\\*", -1).length % 2, file + ": непарное ** в «" + t + "»");
            }
        }
    }

    /** Книга на украинском устроена как русская: те же главы, предметы и блоки по порядку. */
    @Test
    void ukrainianGuideHasTheSameShape() throws IOException {
        assertEquals(shape(json("guide/ru_ru.json")), shape(json("guide/uk_ua.json")));
    }

    private static List<String> slots(String s) {
        List<String> found = new ArrayList<>();
        Matcher m = SLOT.matcher(s);
        while (m.find()) found.add(m.group());
        found.sort(null);
        return found;
    }

    private static void collect(JsonElement e, List<String> out) {
        if (e.isJsonObject()) e.getAsJsonObject().entrySet().forEach(x -> collect(x.getValue(), out));
        else if (e.isJsonArray()) e.getAsJsonArray().forEach(x -> collect(x, out));
        else if (e.getAsJsonPrimitive().isString()) out.add(e.getAsString());
    }

    private static List<String> shape(JsonObject book) {
        List<String> out = new ArrayList<>();
        for (JsonElement c : book.getAsJsonArray("chapters")) {
            JsonObject chapter = c.getAsJsonObject();
            out.add(chapter.get("id").getAsString() + " " + chapter.get("icon").getAsString());
            JsonArray content = chapter.getAsJsonArray("content");
            for (JsonElement b : content) out.add(!b.isJsonObject() ? "text" : b.getAsJsonObject().has("items") ? b.toString() : b.getAsJsonObject().keySet().toString());
        }
        return out;
    }

    private static JsonObject json(String file) throws IOException {
        return JsonParser.parseString(Files.readString(ASSETS.resolve(file), StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
