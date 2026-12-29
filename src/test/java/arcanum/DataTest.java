package arcanum;

import arcanum.essence.logic.EssenceTree;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Data-тесты (раздел 26 плана): проверяют сами JSON-файлы мода, без запуска игры.
 * Ловят битые ссылки между эссенциями, записями журнала, рецептами и переводами.
 */
class DataTest {
    private static final Path DATA = Path.of("src/main/resources/data/arcanum");
    private static final Path ASSETS = Path.of("src/main/resources/assets/arcanum");

    private static final Map<String, JsonObject> essences = new TreeMap<>();
    private static final Map<String, JsonObject> research = new TreeMap<>();
    private static final Map<String, JsonObject> crucibleRecipes = new TreeMap<>();
    /** Имена существ из ENTITIES.register("…") в Reg.java и русский перевод — для страниц бестиария. */
    private static final Set<String> ENTITY_IDS = new HashSet<>();
    private static JsonObject RU;

    @BeforeAll
    static void load() throws IOException {
        read(DATA.resolve("arcanum/essence"), essences);
        read(DATA.resolve("arcanum/research"), research);
        read(DATA.resolve("recipe/crucible"), crucibleRecipes);
        var m = java.util.regex.Pattern.compile("\\bENTITIES\\.register\\(\"([a-z_]+)\"")
                .matcher(Files.readString(Path.of("src/main/java/arcanum/core/Reg.java"), StandardCharsets.UTF_8));
        while (m.find()) ENTITY_IDS.add(m.group(1));
        RU = json(ASSETS.resolve("lang/ru_ru.json"));
    }

    private static void read(Path dir, Map<String, JsonObject> into) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String rel = dir.relativize(p).toString().replace('\\', '/');
                into.put("arcanum:" + rel.substring(0, rel.length() - 5), json(p));
            }
        }
    }

    private static JsonObject json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static EssenceTree tree() {
        Map<String, List<String>> parents = new HashMap<>();
        essences.forEach((id, obj) -> {
            List<String> ps = new ArrayList<>();
            obj.getAsJsonArray("parents").forEach(e -> ps.add(e.getAsString()));
            parents.put(id, ps);
        });
        return new EssenceTree(parents);
    }

    /** п. 4.100: весь декор краёв Изнанки обходит постройки, а постройки — лабиринты; у каждой структуры своя добыча. */
    @Test
    void undersideDecorAvoidsBuildingsAndBuildingsHaveLoot() throws IOException {
        Set<String> used = new HashSet<>();
        try (Stream<Path> biomes = Files.list(DATA.resolve("worldgen/biome"))) {
            for (Path b : biomes.filter(f -> f.getFileName().toString().startsWith("underside")).toList()) {
                List<String> ids = new ArrayList<>();
                collectStrings(json(b).get("features"), ids);
                used.addAll(ids);
            }
        }
        assertFalse(used.isEmpty());
        for (String id : used) {
            JsonObject placed = json(DATA.resolve("worldgen/placed_feature/" + id.substring(id.indexOf(':') + 1) + ".json"));
            boolean filtered = false;
            for (JsonElement m : placed.getAsJsonArray("placement"))
                filtered |= "arcanum:outside_builds".equals(m.getAsJsonObject().get("type").getAsString());
            assertTrue(filtered, id + ": нет фильтра outside_builds");
        }
        for (String kind : new String[]{"hamlet", "tower", "castle", "ruins"}) {
            JsonObject st = json(DATA.resolve("worldgen/structure/underside_" + kind + ".json"));
            assertEquals(kind, st.get("kind").getAsString());
            assertEquals("top_layer_modification", st.get("step").getAsString(), kind + ": строится после декора");
        }
        for (String set : new String[]{"hamlets", "towers", "castles", "ruins"}) {
            JsonObject placement = json(DATA.resolve("worldgen/structure_set/underside_" + set + ".json")).getAsJsonObject("placement");
            assertEquals("arcanum:labyrinths", placement.getAsJsonObject("exclusion_zone").get("other_set").getAsString(), set);
        }
        for (String loot : new String[]{"house", "tower", "castle", "ruins"})
            assertTrue(Files.exists(DATA.resolve("loot_table/chests/underside_" + loot + ".json")), loot);
    }

    /** П. 4.149: большие места обычного мира не встают вплотную, а запреты не ходят по кругу (игра проверяет их рекурсией). */
    @Test
    void bigPlacesKeepTheirDistance() throws IOException {
        Map<String, String> avoids = new HashMap<>();
        try (Stream<Path> files = Files.list(DATA.resolve("worldgen/structure_set"))) {
            for (Path p : files.toList()) {
                JsonObject zone = json(p).getAsJsonObject("placement").getAsJsonObject("exclusion_zone");
                if (zone == null) continue;
                String other = zone.get("other_set").getAsString().substring("arcanum:".length());
                assertTrue(Files.exists(DATA.resolve("worldgen/structure_set/" + other + ".json")), p + ": нет набора " + other);
                avoids.put(p.getFileName().toString().replace(".json", ""), other);
            }
        }
        for (String set : List.of("great_hives", "mad_mage_crypt", "threshold", "hermit_hut", "stone_circle", "broken_gate"))
            assertTrue(avoids.containsKey(set), set + ": может встать вплотную к другому месту");
        for (String set : avoids.keySet()) {
            int steps = 0;
            for (String at = set; at != null; at = avoids.get(at)) assertTrue(++steps <= avoids.size() + 1, set + ": запреты по кругу");
        }
    }

    private static void collectStrings(JsonElement el, List<String> out) {
        if (el == null) return;
        if (el.isJsonPrimitive()) out.add(el.getAsString());
        else if (el.isJsonArray()) el.getAsJsonArray().forEach(x -> collectStrings(x, out));
    }

    @Test
    void essenceTreeIsValid() {
        EssenceTree tree = tree();
        assertEquals(List.of(), tree.validate());
        assertEquals(42, essences.size());
        Map<Integer, Integer> byTier = new TreeMap<>();
        for (String id : tree.ids()) byTier.merge(tree.tier(id), 1, Integer::sum);
        // 6 первичных + 12 + 13 + 11, глубина дерева не больше 4 (раздел 3.3 плана).
        assertEquals(Map.of(1, 6, 2, 12, 3, 13, 4, 11), byTier);
        essences.forEach((id, obj) -> assertEquals(tree.tier(id), obj.get("tier").getAsInt(), "tier у " + id));
    }

    @Test
    void essenceColorsAreUnique() {
        Set<String> colors = new HashSet<>();
        essences.forEach((id, obj) -> assertTrue(colors.add(obj.get("color").getAsString()), "цвет повторяется: " + id));
    }

    @Test
    void compositionsReferenceKnownEssences() throws IOException {
        for (String kind : List.of("items", "entities", "bonuses")) {
            Set<String> targets = new HashSet<>();
            List<JsonElement> entries = new ArrayList<>();
            try (Stream<Path> files = Files.list(DATA.resolve("arcanum/essences/" + kind))) {
                for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) json(p).getAsJsonArray("entries").forEach(entries::add);
            }
            for (JsonElement el : entries) {
                JsonObject entry = el.getAsJsonObject();
                String target = entry.get("target").getAsString();
                assertTrue(targets.add(target), "состав назначен дважды: " + target);
                JsonObject ess = entry.getAsJsonObject("essences");
                assertTrue(ess.size() >= 1 && ess.size() <= 6, target);
                for (var e : ess.entrySet()) {
                    assertTrue(essences.containsKey(e.getKey()), target + " → неизвестная эссенция " + e.getKey());
                    int amount = e.getValue().getAsInt();
                    assertTrue(amount >= 1 && amount <= 64, target);
                }
            }
        }
    }

    @Test
    void researchGraphIsConsistent() {
        Set<String> positions = new HashSet<>();
        research.forEach((id, obj) -> {
            obj.getAsJsonArray("parents").forEach(p ->
                    assertTrue(research.containsKey(p.getAsString()), id + " → нет родителя " + p.getAsString()));
            String tab = obj.get("tab").getAsString();
            assertTrue(id.startsWith(tab + "/"), id + " лежит не в папке своей вкладки");
            assertTrue(positions.add(tab + obj.getAsJsonArray("position")), id + ": позиция занята другой записью");
            for (JsonElement st : obj.getAsJsonArray("stages")) {
                for (JsonElement r : st.getAsJsonObject().getAsJsonArray("requirements")) {
                    JsonObject req = r.getAsJsonObject();
                    if (req.get("type").getAsString().equals("essence")) {
                        assertTrue(essences.containsKey(req.get("essence").getAsString()), id);
                    }
                    if (req.get("type").getAsString().equals("scan")) {
                        // «entity:», «#» или просто id: любая другая приставка роняет журнал при разборе (п. 4.124)
                        String target = req.get("target").getAsString();
                        boolean entity = target.startsWith("entity:");
                        String bare = (entity ? target.substring(7) : target).replaceFirst("^#", "");
                        assertTrue(bare.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"), id + ": цель изучения " + target);
                        String name = bare.substring(bare.indexOf(':') + 1);
                        if (bare.startsWith("arcanum:") && !target.contains("#")) assertTrue(entity ? RU.has("entity.arcanum." + name)
                                : RU.has("item.arcanum." + name) || RU.has("block.arcanum." + name), id + ": нет такой цели изучения " + target);
                    }
                    if (req.get("type").getAsString().equals("weave")) {
                        // Плетение (6.4): 2–5 якорей из известных эссенций, напрямую не родственных (иначе задача в одну пару), радиус 3–5.
                        List<String> anchors = new ArrayList<>();
                        req.getAsJsonArray("anchors").forEach(a -> anchors.add(a.getAsString()));
                        assertTrue(anchors.size() >= 2 && anchors.size() <= 5, id + ": якорей должно быть 2–5");
                        EssenceTree t = tree();
                        for (String a : anchors) {
                            assertTrue(essences.containsKey(a), id + " → неизвестный якорь " + a);
                            for (String b : anchors) if (!a.equals(b)) assertTrue(!t.related(a, b), id + ": якоря " + a + " и " + b + " родственны напрямую");
                        }
                        int radius = req.has("radius") ? req.get("radius").getAsInt() : 3;
                        assertTrue(radius >= 3 && radius <= 5, id + ": радиус поля 3–5");
                    }
                }
            }
        });
        // Нет циклов по родителям: от любой записи можно дойти до корня.
        for (String id : research.keySet()) {
            Set<String> seen = new HashSet<>();
            List<String> stack = new ArrayList<>(List.of(id));
            while (!stack.isEmpty()) {
                String cur = stack.remove(stack.size() - 1);
                research.get(cur).getAsJsonArray("parents").forEach(p -> {
                    assertTrue(!p.getAsString().equals(id), "цикл в записях: " + id);
                    if (seen.add(p.getAsString())) stack.add(p.getAsString());
                });
            }
        }
    }

    @Test
    void crucibleRecipesAreSound() {
        assertTrue(crucibleRecipes.size() >= 43);
        crucibleRecipes.forEach((id, obj) -> {
            assertEquals("arcanum:crucible", obj.get("type").getAsString());
            // Каждый рецепт привязан к существующему исследованию (раздел 26 плана).
            assertTrue(research.containsKey(obj.get("research").getAsString()), id + " → нет записи");
            int total = 0;
            for (var e : obj.getAsJsonObject("essences").entrySet()) {
                assertTrue(essences.containsKey(e.getKey()), id + " → неизвестная эссенция " + e.getKey());
                total += e.getValue().getAsInt();
            }
            assertTrue(total > 0 && total <= 500, id + ": стоимость должна помещаться в тигель");
        });
    }

    /** Рецепты рунического верстака: записи и эссенции существуют, символы шаблона описаны в key, результат — предмет мода с переводом. */
    @Test
    void runicRecipesAreSound() throws IOException {
        Map<String, JsonObject> runic = new TreeMap<>();
        read(DATA.resolve("recipe/runic"), runic);
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json"));
        assertTrue(runic.size() >= 10, "ожидались рецепты тира 1");
        runic.forEach((id, r) -> {
            if (r.has("research")) assertTrue(research.containsKey(r.get("research").getAsString()), id + " → нет записи " + r.get("research"));
            if (r.has("crystals")) {
                for (var e : r.getAsJsonObject("crystals").entrySet()) {
                    assertTrue(essences.containsKey(e.getKey()), id + " → неизвестная эссенция " + e.getKey());
                    assertTrue(e.getValue().getAsInt() > 0, id);
                }
            }
            double ether = r.has("ether") ? r.get("ether").getAsDouble() : 0;
            assertTrue(ether >= 0 && ether <= 50, id + ": эфир рецепта тира 1 должен помещаться в посох (≤ 50)");
            JsonObject key = r.getAsJsonObject("key");
            for (JsonElement row : r.getAsJsonArray("pattern")) {
                for (char c : row.getAsString().toCharArray()) {
                    assertTrue(c == ' ' || key.has(String.valueOf(c)), id + ": символ '" + c + "' не описан в key");
                }
            }
            String result = r.getAsJsonObject("result").get("id").getAsString();
            String path = result.substring(result.indexOf(':') + 1);
            assertTrue(ru.has("item.arcanum." + path) || ru.has("block.arcanum." + path), id + " → нет перевода результата " + result);
        });
    }

    /** Рецепты алтаря (11.5): запись существует, сложность 1–20, не больше 12 компонентов, эссенции известны. */
    @Test
    void altarRecipesAreSound() throws IOException {
        Map<String, JsonObject> altar = new TreeMap<>();
        read(DATA.resolve("recipe/altar"), altar);
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json"));
        assertTrue(altar.size() >= 2, "ожидались рецепты алтаря");
        altar.forEach((id, r) -> {
            assertTrue(r.has("research") && research.containsKey(r.get("research").getAsString()), id + " → нет записи " + r.get("research"));
            int difficulty = r.get("difficulty").getAsInt();
            assertTrue(difficulty >= 1 && difficulty <= 20, id + ": сложность вне 1–20");
            assertTrue(r.has("center"), id + ": нет основы");
            int components = r.has("components") ? r.getAsJsonArray("components").size() : 0;
            assertTrue(components <= 12, id + ": больше 12 внешних пьедесталов");
            int units = 0;
            for (var e : r.getAsJsonObject("essences").entrySet()) {
                assertTrue(essences.containsKey(e.getKey()), id + " → неизвестная эссенция " + e.getKey());
                units += e.getValue().getAsInt();
            }
            assertTrue(units > 0, id + ": ритуал без эссенций");
            if (r.has("effect")) {
                // Ритуал-действие (Очищение): предмета нет, у действия должно быть название.
                String eff = r.get("effect").getAsString();
                assertTrue(ru.has("ritual_effect.arcanum." + eff.substring(eff.indexOf(':') + 1)), id + " → нет перевода действия " + eff);
                assertTrue(!r.has("result"), id + ": у ритуала-действия результата быть не должно");
                return;
            }
            if (r.has("infusion")) {
                // Наложение свойств (11.5): результат — сам центр со свойством; свойство должно иметь название и описание.
                String inf = r.get("infusion").getAsString();
                String key = "infusion.arcanum." + inf.substring(inf.indexOf(':') + 1);
                assertTrue(ru.has(key) && ru.has(key + ".desc"), id + " → нет перевода свойства " + inf);
                assertTrue(!r.has("result"), id + ": у наложения свойств результата быть не должно");
                for (JsonElement c : r.getAsJsonArray("components")) {
                    JsonObject o = c.getAsJsonObject();
                    if (o.has("components") && o.getAsJsonObject("components").has("arcanum:essence")) {
                        String ess = o.getAsJsonObject("components").get("arcanum:essence").getAsString();
                        assertTrue(essences.containsKey(ess), id + " → кристалл неизвестной эссенции " + ess);
                    }
                }
                return;
            }
            String result = r.getAsJsonObject("result").get("id").getAsString();
            String path = result.substring(result.indexOf(':') + 1);
            assertTrue(ru.has("item.arcanum." + path) || ru.has("block.arcanum." + path), id + " → нет перевода результата " + result);
        });
    }

    /** База ауры по биомам: значения в пределах таблицы 7.1, цели — id или #тег. */
    @Test
    void auraBiomesAreSane() throws IOException {
        JsonObject file = json(DATA.resolve("arcanum/aura_biomes/vanilla.json"));
        Set<String> targets = new HashSet<>();
        for (JsonElement el : file.getAsJsonArray("entries")) {
            JsonObject e = el.getAsJsonObject();
            String target = e.get("target").getAsString();
            assertTrue(targets.add(target), "биом назначен дважды: " + target);
            assertTrue(target.replace("#", "").contains(":"), "цель без namespace: " + target);
            double base = e.get("base").getAsDouble();
            assertTrue(base >= 50 && base <= 500, target + ": база вне 50…500");
        }
    }

    /** Цепочка генерации узлов: модификатор биомов → placed_feature → configured_feature. */
    @Test
    void nodeWorldgenIsLinked() throws IOException {
        Path mods = DATA.resolve("neoforge/biome_modifier");
        int count = 0;
        try (Stream<Path> files = Files.list(mods)) {
            for (Path p : files.toList()) {
                JsonObject mod = json(p);
                if (mod.get("type").getAsString().equals("neoforge:add_spawns")) { // спавн существ мира (п. 4.75)
                    for (JsonElement sp : mod.getAsJsonArray("spawners")) {
                        String type = sp.getAsJsonObject().get("type").getAsString();
                        assertTrue(Files.exists(DATA.resolve("loot_table/entities/" + type.substring("arcanum:".length()) + ".json")),
                                p.getFileName() + " → нет моба (дропа) " + type);
                    }
                    biomeTagsExist(mod.get("biomes"));
                    continue;
                }
                String placed = mod.get("features").getAsString();
                Path placedFile = DATA.resolve("worldgen/placed_feature/" + placed.substring("arcanum:".length()) + ".json");
                assertTrue(Files.exists(placedFile), p.getFileName() + " → нет " + placed);
                String configured = json(placedFile).get("feature").getAsString();
                assertTrue(Files.exists(DATA.resolve("worldgen/configured_feature/" + configured.substring("arcanum:".length()) + ".json")),
                        placed + " → нет " + configured);
                biomeTagsExist(mod.get("biomes"));
                count++;
            }
        }
        assertTrue(count >= 2, "ожидались модификаторы биомов для узлов");
    }

    /** Биомы модификатора — строка, список или составной фильтр NeoForge (and/or/not, п. 4.102): теги мода в нём существуют. */
    private static void biomeTagsExist(JsonElement biomes) {
        if (biomes == null || biomes.isJsonNull()) return;
        if (biomes.isJsonArray()) {
            for (JsonElement e : biomes.getAsJsonArray()) biomeTagsExist(e);
        } else if (biomes.isJsonObject()) {
            for (var e : biomes.getAsJsonObject().entrySet()) if (!e.getKey().equals("type")) biomeTagsExist(e.getValue());
        } else {
            String b = biomes.getAsString();
            if (b.startsWith("#arcanum:")) {
                assertTrue(Files.exists(DATA.resolve("tags/worldgen/biome/" + b.substring("#arcanum:".length()) + ".json")), "нет тега " + b);
            }
        }
    }

    /** {"recipe": id} должен указывать на файл рецепта мода, {"recipes": запись} — на запись, к которой привязаны рецепты тигля. */
    @Test
    void recipePagesPointToRealData() {
        int pages = 0;
        for (var en : research.entrySet()) {
            for (JsonElement st : en.getValue().getAsJsonArray("stages")) {
                for (JsonElement p : st.getAsJsonObject().getAsJsonArray("pages")) {
                    if (p.isJsonPrimitive()) continue;
                    JsonObject page = p.getAsJsonObject();
                    pages++;
                    if (page.has("recipe")) {
                        String id = page.get("recipe").getAsString();
                        assertTrue(id.startsWith("arcanum:"), en.getKey() + ": проверяются только рецепты мода, " + id);
                        Path file = DATA.resolve("recipe/" + id.substring("arcanum:".length()) + ".json");
                        assertTrue(Files.exists(file), en.getKey() + " → нет рецепта " + id);
                    } else if (page.has("build")) {
                        // Постройка машины (п. 4.136): у неё нет рецепта, узор лежит в коде.
                        String id = page.get("build").getAsString();
                        assertTrue(List.of("arcanum:rune_millstones", "arcanum:ether_furnace", "arcanum:assembly_stand", "arcanum:ore_caller", "arcanum:rune_reaper").contains(id), en.getKey() + " → нет постройки " + id);
                        assertTrue(!Files.exists(DATA.resolve("recipe/runic/" + id.substring("arcanum:".length()) + ".json")), "машину строят, рецепт лишний: " + id);
                    } else if (page.has("recipes")) {
                        String target = page.get("recipes").getAsString();
                        assertTrue(research.containsKey(target), en.getKey() + " → нет записи " + target);
                        boolean any = crucibleRecipes.values().stream()
                                .anyMatch(r -> r.has("research") && r.get("research").getAsString().equals(target));
                        assertTrue(any, en.getKey() + " → к записи " + target + " не привязан ни один рецепт тигля");
                    } else if (page.has("entity")) {
                        // Страница бестиария (п. 4.43): существо мода с названием в обоих языках.
                        String id = page.get("entity").getAsString();
                        assertTrue(id.startsWith("arcanum:"), en.getKey() + ": бестиарий — только существа мода, " + id);
                        String name = id.substring("arcanum:".length());
                        assertTrue(ENTITY_IDS.contains(name), en.getKey() + " → нет существа " + id);
                        assertTrue(RU.has("entity.arcanum." + name), en.getKey() + " → нет названия " + id);
                    } else {
                        assertTrue(page.has("text"), en.getKey() + ": неизвестный тип страницы " + page);
                    }
                }
            }
        }
        assertTrue(pages >= 5, "страниц-рецептов меньше ожидаемого: " + pages);
    }

    @Test
    void translationsAreComplete() throws IOException {
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json"));
        JsonObject en = json(ASSETS.resolve("lang/en_us.json"));
        assertEquals(ru.keySet(), en.keySet(), "ключи ru_ru и en_us должны совпадать");
        for (String id : essences.keySet()) {
            assertTrue(ru.has("essence.arcanum." + id.substring("arcanum:".length())), "нет названия эссенции " + id);
        }
        Set<String> tabs = new HashSet<>();
        research.forEach((id, obj) -> {
            String key = "research.arcanum." + id.substring("arcanum:".length()).replace('/', '.');
            assertTrue(ru.has(key), "нет заголовка " + key);
            assertTrue(ru.has(key + ".desc"), "нет описания " + key);
            tabs.add(obj.get("tab").getAsString());
            for (JsonElement st : obj.getAsJsonArray("stages")) {
                st.getAsJsonObject().getAsJsonArray("pages").forEach(p -> {
                    if (!p.isJsonPrimitive()) return; // страницы-рецепты проверяет recipePagesPointToRealData
                    String page = "journal.arcanum." + p.getAsString().substring("arcanum:".length()).replace('/', '.');
                    assertTrue(ru.has(page), "нет текста страницы " + page);
                });
            }
        });
        for (String tab : tabs) assertTrue(ru.has("research.tab.arcanum." + tab.substring("arcanum:".length())), tab);
    }

    /** Выделение **так** закрыто в каждом тексте: иначе жирным станет всё до конца абзаца. */
    @Test
    void boldMarksArePaired() throws IOException {
        for (String lang : new String[]{"ru_ru", "en_us"}) {
            for (var e : json(ASSETS.resolve("lang/" + lang + ".json")).entrySet()) {
                for (String paragraph : e.getValue().getAsString().split("\n"))
                    assertTrue(paragraph.split("\\*\\*", -1).length % 2 == 1, lang + " " + e.getKey() + ": непарное выделение");
            }
        }
    }

    /**
     * Ресурсы ссылаются только на существующие файлы: состояния блоков → модели, модели → родители и текстуры.
     * У каждого блока с loot-таблицей есть состояние и название. Нужен, пока текстуры — заглушки (п. 4.5 плана):
     * при замене арта сломанная ссылка показала бы в игре чёрно-фиолетовый куб без единой ошибки сборки.
     */
    @Test
    void modelsAndTexturesExist() throws IOException {
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json"));
        int checked = 0;
        try (Stream<Path> files = Files.list(ASSETS.resolve("blockstates"))) {
            for (Path p : files.toList()) {
                List<String> models = new ArrayList<>();
                collect(json(p), "model", models);
                assertTrue(!models.isEmpty(), p.getFileName() + ": нет моделей");
                for (String m : models) {
                    if (m.startsWith("arcanum:")) assertTrue(Files.exists(modelFile(m)), p.getFileName() + " → нет модели " + m);
                }
                checked++;
            }
        }
        for (String dir : new String[]{"models/block", "models/item"}) {
            try (Stream<Path> files = Files.list(ASSETS.resolve(dir))) {
                for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                    JsonObject model = json(p);
                    if (model.has("parent") && model.get("parent").getAsString().startsWith("arcanum:")) {
                        String parent = model.get("parent").getAsString();
                        assertTrue(Files.exists(modelFile(parent)), p.getFileName() + " → нет родителя " + parent);
                    }
                    if (!model.has("textures")) continue;
                    for (var t : model.getAsJsonObject("textures").entrySet()) {
                        String tex = t.getValue().getAsString();
                        if (!tex.startsWith("arcanum:")) continue;
                        Path png = ASSETS.resolve("textures/" + tex.substring("arcanum:".length()) + ".png");
                        assertTrue(Files.exists(png), p.getFileName() + " → нет текстуры " + tex);
                    }
                    checked++;
                }
            }
        }
        try (Stream<Path> files = Files.list(DATA.resolve("loot_table/blocks"))) {
            for (Path p : files.toList()) {
                String name = p.getFileName().toString().replace(".json", "");
                assertTrue(Files.exists(ASSETS.resolve("blockstates/" + name + ".json")), "у блока " + name + " нет состояния");
                assertTrue(ru.has("block.arcanum." + name), "у блока " + name + " нет названия");
            }
        }
        assertTrue(checked > 40, "проверено подозрительно мало файлов: " + checked);
    }


    /**
     * Знаки эссенций (веха «Арт», п. 4.33): у каждой эссенции мода есть клетка в атласе, порядок совпадает
     * с {@code EssenceArt.ORDER}, клетки не пустые, а шрифт {@code arcanum:essences} отдаёт клетке i символ U+E000+i.
     */
    @Test
    void essenceIconsCoverAllEssences() throws IOException {
        Set<String> ids = new HashSet<>();
        essences.keySet().forEach(id -> ids.add(id.substring("arcanum:".length())));
        assertEquals(ids, new HashSet<>(arcanum.essence.EssenceArt.ORDER), "знаки и эссенции не совпадают");
        assertEquals(ids.size(), arcanum.essence.EssenceArt.ORDER.size(), "в порядке знаков есть повтор");
        int cell = arcanum.essence.EssenceArt.CELL, cols = arcanum.essence.EssenceArt.COLUMNS;
        var atlas = javax.imageio.ImageIO.read(ASSETS.resolve("textures/font/essences.png").toFile());
        int k = atlas.getWidth() / (cell * cols);  // п. 4.43: атлас может быть вдвое плотнее (Scale2x), размер в шрифте прежний
        assertTrue(k >= 1 && atlas.getWidth() == cell * cols * k, "ширина атласа " + atlas.getWidth());
        assertEquals(cell * arcanum.essence.EssenceArt.ROWS * k, atlas.getHeight());
        for (int i = 0; i <= arcanum.essence.EssenceArt.UNKNOWN; i++) {
            int opaque = 0;
            for (int y = 0; y < cell * k; y++)
                for (int x = 0; x < cell * k; x++) if ((atlas.getRGB((i % cols) * cell * k + x, (i / cols) * cell * k + y) >>> 24) > 0) opaque++;
            assertTrue(opaque >= 12 * k * k, "клетка " + i + " почти пустая: " + opaque);
        }
        var provider = json(ASSETS.resolve("font/essences.json")).getAsJsonArray("providers").get(0).getAsJsonObject();
        assertEquals("arcanum:font/essences.png", provider.get("file").getAsString());
        assertEquals(cell, provider.get("height").getAsInt(), "высота знака в шрифте должна совпадать с клеткой — без масштаба");
        var rows = provider.getAsJsonArray("chars");
        assertEquals(arcanum.essence.EssenceArt.ROWS, rows.size());
        for (int r = 0; r < rows.size(); r++) {
            String row = rows.get(r).getAsString();
            assertEquals(cols, row.length());
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                char expected = i <= arcanum.essence.EssenceArt.UNKNOWN ? arcanum.essence.EssenceArt.glyph(i) : '\0';
                assertEquals(expected, row.charAt(c), "клетка " + i);
            }
        }
    }

    /**
     * Веха «Арт», п. 4.34: грань модели не берёт UV за краями спрайта. Деталь, вылезающая за блок (ручки тигля),
     * без явного UV считает его по координатам, выходит за 0…16 и рисует пиксели соседнего спрайта атласа.
     * Ещё — манифест tools/art_manifest.txt: всё, что пишет GenArt, на месте, упразднённые заглушки удалены.
     */
    /**
     * Модели из Blender (п. 4.44, загрузчик neoforge:obj): OBJ и MTL на месте, у каждого материала есть текстура
     * в JSON-модели, грани — треугольники или четырёхугольники (больше игра молча обрезает), вершины — около блока,
     * UV — внутри спрайта.
     */
    @Test
    void objModelsAreValid() throws IOException {
        int models = 0;
        List<Map.Entry<String, JsonObject>> found = new ArrayList<>();
        // броня из OBJ (models/armor) с п. 4.51 — на GeckoLib, её проверяет gearGeoModelsMatchAnimations
        for (String dir : new String[]{"models/block", "models/item"}) {
            try (Stream<Path> files = Files.list(ASSETS.resolve(dir))) {
                for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                    JsonObject model = json(p);
                    // OBJ — сама модель или её основа в neoforge:separate_transforms (оружие: 3D в руке, значок в GUI)
                    if (model.has("base") && model.get("base").isJsonObject()) found.add(Map.entry(p.getFileName() + "#base", model.getAsJsonObject("base")));
                    // посохи — neoforge:composite из OBJ-частей (древко, навершие, сердечник)
                    if (model.has("children") && model.get("children").isJsonObject())
                        for (var ch : model.getAsJsonObject("children").entrySet())
                            if (ch.getValue().isJsonObject()) found.add(Map.entry(p.getFileName() + "#" + ch.getKey(), ch.getValue().getAsJsonObject()));
                    found.add(Map.entry(p.getFileName().toString(), model));
                }
            }
        }
        for (var entry : found) {
            {
                JsonObject model = entry.getValue();
                if (!model.has("loader") || !model.get("loader").getAsString().equals("neoforge:obj")) continue;
                models++;
                String name = entry.getKey();
                assertTrue(model.has("flip_v") && model.get("flip_v").getAsBoolean(), name + ": развёртка Blender требует flip_v");
                String obj = model.get("model").getAsString();
                assertTrue(obj.startsWith("arcanum:"), name + ": " + obj);
                Path objFile = ASSETS.resolve(obj.substring("arcanum:".length()));
                assertTrue(Files.exists(objFile), name + " → нет " + obj);
                List<String> lines = Files.readAllLines(objFile, StandardCharsets.UTF_8);
                String lib = lines.stream().filter(l -> l.startsWith("mtllib ")).findFirst().orElseThrow().substring(7).trim();
                Path mtl = objFile.resolveSibling(lib);
                assertTrue(Files.exists(mtl), name + " → нет " + lib);
                Map<String, String> maps = new HashMap<>();
                String current = null;
                for (String l : Files.readAllLines(mtl, StandardCharsets.UTF_8)) {
                    if (l.startsWith("newmtl ")) current = l.substring(7).trim();
                    if (l.startsWith("map_Kd ")) maps.put(current, l.substring(7).trim());
                }
                JsonObject tex = model.getAsJsonObject("textures");
                for (String l : lines) {
                    String[] t = l.trim().split("\s+");
                    switch (t[0]) {
                        case "usemtl" -> {
                            String map = maps.get(t[1]);
                            assertNotNull(map, name + ": материал " + t[1] + " не описан в " + lib);
                            assertTrue(map.startsWith("#") && tex.has(map.substring(1)), name + ": нет текстуры " + map);
                        }
                        case "f" -> assertTrue(t.length == 4 || t.length == 5, name + ": грань из " + (t.length - 1) + " вершин");
                        case "v" -> {
                            for (int i = 1; i <= 3; i++) {
                                double c = Double.parseDouble(t[i]);
                                // как у JSON-моделей: −16…32
                                assertTrue(c >= -1.0 && c <= 2.0, name + ": вершина далеко за блоком " + l);
                            }
                        }
                        case "vt" -> {
                            for (int i = 1; i <= 2; i++) {
                                double c = Double.parseDouble(t[i]);
                                assertTrue(c >= -1e-4 && c <= 1 + 1e-4, name + ": UV вне спрайта " + l);
                            }
                        }
                        default -> {}
                    }
                }
            }
        }
        assertTrue(models >= 4, "ожидались модели тигля из Blender");
    }

    @Test
    void modelUvStaysInsideSprite() throws IOException {
        int faces = 0;
        try (Stream<Path> files = Files.list(ASSETS.resolve("models/block"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                JsonObject model = json(p);
                if (!model.has("elements")) continue;
                for (JsonElement el : model.getAsJsonArray("elements")) {
                    JsonObject e = el.getAsJsonObject();
                    var from = e.getAsJsonArray("from");
                    var to = e.getAsJsonArray("to");
                    double x0 = from.get(0).getAsDouble(), y0 = from.get(1).getAsDouble(), z0 = from.get(2).getAsDouble();
                    double x1 = to.get(0).getAsDouble(), y1 = to.get(1).getAsDouble(), z1 = to.get(2).getAsDouble();
                    for (var f : e.getAsJsonObject("faces").entrySet()) {
                        JsonObject face = f.getValue().getAsJsonObject();
                        double[] uv;
                        if (face.has("uv")) {
                            var a = face.getAsJsonArray("uv");
                            uv = new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble(), a.get(3).getAsDouble()};
                        } else {
                            uv = switch (f.getKey()) {
                                case "down" -> new double[]{x0, 16 - z1, x1, 16 - z0};
                                case "up" -> new double[]{x0, z0, x1, z1};
                                case "north" -> new double[]{16 - x1, 16 - y1, 16 - x0, 16 - y0};
                                case "south" -> new double[]{x0, 16 - y1, x1, 16 - y0};
                                case "west" -> new double[]{z0, 16 - y1, z1, 16 - y0};
                                default -> new double[]{16 - z1, 16 - y1, 16 - z0, 16 - y0};
                            };
                        }
                        for (double v : uv)
                            assertTrue(v >= -1e-6 && v <= 16 + 1e-6, p.getFileName() + ": грань " + f.getKey() + " берёт UV за спрайтом: "
                                    + java.util.Arrays.toString(uv));
                        faces++;
                    }
                }
            }
        }
        assertTrue(faces > 5, "проверено подозрительно мало граней: " + faces); // многие модели теперь OBJ (п. 4.44)
        List<String> manifest = Files.readAllLines(Path.of("tools/art_manifest.txt"), StandardCharsets.UTF_8);
        int owned = 0;
        for (String line : manifest) {
            if (line.isBlank() || line.startsWith("#")) continue;
            Path png = ASSETS.resolve("textures/" + line.trim() + ".png");
            if (Files.exists(png)) owned++;
        }
        assertTrue(owned > 40, "текстур арта подозрительно мало: " + owned);
    }

    /**
     * Веха «Арт», п. 4.36: посох — в инвентаре плоские слои, в руке и на стойке 3D-модель (neoforge:separate_transforms).
     * Переопределения покрывают все сочетания древка и навершия (7 × 5, кроме «по умолчанию»). С п. 4.52 3D-модель
     * рисует StaffRenderer (основа — builtin/entity): для каждого сочетания должна быть модель staff3d_<древко>_<навершие>.
     */
    @Test
    void staffModelsCoverAllCombos() throws IOException {
        JsonObject root = json(ASSETS.resolve("models/item/staff.json"));
        assertEquals("neoforge:separate_transforms", root.get("loader").getAsString());
        int shafts = arcanum.staff.StaffParts.Shaft.values().length, caps = arcanum.staff.StaffParts.Cap.values().length;
        var overrides = root.getAsJsonArray("overrides");
        assertEquals(shafts * caps - 1, overrides.size(), "переопределений посоха");
        for (JsonElement o : overrides) {
            String model = o.getAsJsonObject().get("model").getAsString();
            JsonObject combo = json(modelFile(model));
            String base = combo.getAsJsonObject("base").get("parent").getAsString();
            assertEquals("minecraft:builtin/entity", base, model + ": 3D рисует StaffRenderer");
            assertTrue(combo.getAsJsonObject("perspectives").has("gui"), model + ": в инвентаре должен быть плоский значок");
        }
        for (var shaft : arcanum.staff.StaffParts.Shaft.values())
            for (var cap : arcanum.staff.StaffParts.Cap.values()) {
                String m = "arcanum:item/staff3d_" + shaft.id + "_" + cap.id;
                assertTrue(Files.exists(modelFile(m)), "нет 3D-модели посоха " + m);
            }
        JsonObject monocle = json(ASSETS.resolve("models/item/monocle.json"));
        assertTrue(monocle.getAsJsonObject("perspectives").has("head"), "Монокль на голове — своя 3D-модель");
    }

    /**
     * Снаряжение без «сыплющихся» пикселей (п. 4.66). GeckoLib раскладывает развёртку коробки по размерам, округлённым
     * вниз, а GenArt красит острова по округлённым вверх: у деталей в долю пикселя грани брали цвет на стыке текселей
     * и в прозрачных углах. Поэтому у всех кубов geo-моделей — развёртка по граням, а текстуры снаряжения — по сетке
     * пикселей модели (каждый блок 2×2 текселя одного цвета). У пиксельного оружия (п. 4.122, кости {@code *_px}) кубик
     * модели и есть пиксель спрайта, а п. 4.130 сливает соседние в бруски: на грани столько текселей, сколько пикселей в бруске.
     */
    @Test
    void gearHasFaceUvAndWholePixels() throws IOException {
        java.util.Set<String> sprites = new java.util.HashSet<>();
        for (String kind : new String[]{"item", "armor", "entity"}) {
            try (Stream<Path> files = Files.list(ASSETS.resolve("geo/" + kind))) {
                for (Path f : files.filter(p -> p.toString().endsWith(".geo.json")).toList()) {
                    var geo = json(f).getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
                    for (var b : geo.getAsJsonArray("bones")) {
                        var cubes = b.getAsJsonObject().getAsJsonArray("cubes");
                        if (cubes == null) continue;
                        boolean pixel = b.getAsJsonObject().get("name").getAsString().endsWith("_px");
                        if (pixel) sprites.add(f.getFileName().toString().replace(".geo.json", ""));
                        double px = Double.MAX_VALUE; // пиксель спрайта — самый узкий брусок
                        if (pixel) for (var c : cubes) px = Math.min(px, c.getAsJsonObject().getAsJsonArray("size").get(0).getAsDouble());
                        for (var c : cubes) {
                            assertTrue(c.getAsJsonObject().get("uv").isJsonObject(), f.getFileName() + ": развёртка коробки у куба " + c);
                            if (pixel)
                                for (var face : c.getAsJsonObject().getAsJsonObject("uv").entrySet()) {
                                    var uv = face.getValue().getAsJsonObject().getAsJsonArray("uv_size");
                                    var size = c.getAsJsonObject().getAsJsonArray("size");
                                    double w = Math.round(size.get(0).getAsDouble() / px), h = Math.round(size.get(1).getAsDouble() / px);
                                    boolean side = face.getKey().equals("east") || face.getKey().equals("west"), front = face.getKey().equals("north") || face.getKey().equals("south");
                                    assertEquals(side ? 1 : w, Math.abs(uv.get(0).getAsDouble()), f.getFileName() + ": тексель на пиксель, " + face);
                                    assertEquals(side || front ? h : 1, Math.abs(uv.get(1).getAsDouble()), f.getFileName() + ": тексель на пиксель, " + face);
                                }
                            assertFalse(c.getAsJsonObject().has("mirror"), f.getFileName() + ": mirror не нужен при развёртке по граням");
                        }
                    }
                }
            }
        }
        try (Stream<Path> files = Files.list(ASSETS.resolve("textures/geo"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".png")).toList()) {
                if (sprites.contains(f.getFileName().toString().replaceAll("(_glow)?\\.png$", ""))) continue;
                var img = javax.imageio.ImageIO.read(f.toFile());
                int mixed = 0;
                for (int y = 0; y + 1 < img.getHeight(); y += 2)
                    for (int x = 0; x + 1 < img.getWidth(); x += 2) {
                        int c = img.getRGB(x, y);
                        if (img.getRGB(x + 1, y) != c || img.getRGB(x, y + 1) != c || img.getRGB(x + 1, y + 1) != c) mixed++;
                    }
                assertEquals(0, mixed, f.getFileName() + ": детали мельче пикселя модели");
            }
        }
    }

    /**
     * Аксессуары (п. 4.63): у каждого вида гнезда (голова, шея, кольцо) есть тег с предметами мода, у каждого
     * предмета из тега — модель, у гнезда — силуэт 16×16 для пустой клетки.
     */
    /**
     * Путеводитель арканиста (п. 4.69): текст на обоих языках с одинаковыми главами в одном порядке; у каждой главы есть
     * заголовок и содержимое; блоки — абзацы, {"h"}, {"items"} или {"tip"}; предметы мода из глав и значков существуют
     * (у них есть модель и название); выделение ** парное.
     */
    @Test
    void guideBookIsComplete() throws IOException {
        JsonObject ru = json(ASSETS.resolve("guide/ru_ru.json"));
        JsonObject en = json(ASSETS.resolve("guide/en_us.json"));
        JsonObject names = json(ASSETS.resolve("lang/en_us.json"));
        List<String> ruIds = new ArrayList<>(), enIds = new ArrayList<>();
        for (JsonObject book : List.of(ru, en)) {
            for (String key : new String[]{"title", "subtitle", "intro", "contents", "help"}) assertTrue(book.has(key), "нет " + key);
            List<String> ids = book == ru ? ruIds : enIds;
            for (JsonElement ce : book.getAsJsonArray("chapters")) {
                JsonObject c = ce.getAsJsonObject();
                String id = c.get("id").getAsString();
                ids.add(id);
                List<String> items = new ArrayList<>(List.of(c.get("icon").getAsString()));
                assertFalse(c.get("title").getAsString().isBlank(), id + ": пустой заголовок");
                assertTrue(c.getAsJsonArray("content").size() > 0, id + ": пустая глава");
                for (JsonElement b : c.getAsJsonArray("content")) {
                    String text;
                    if (b.isJsonPrimitive()) {
                        text = b.getAsString();
                    } else {
                        JsonObject o = b.getAsJsonObject();
                        assertTrue(o.size() == 1 && (o.has("h") || o.has("tip") || o.has("items")), id + ": неизвестный блок " + o);
                        if (o.has("items")) {
                            o.getAsJsonArray("items").forEach(i -> items.add(i.getAsString()));
                            continue;
                        }
                        text = o.has("h") ? o.get("h").getAsString() : o.get("tip").getAsString();
                    }
                    assertEquals(0, text.split("\\*\\*", -1).length % 2 - 1, id + ": непарное ** в «" + text + "»");
                }
                for (String item : items) {
                    if (!item.startsWith("arcanum:")) continue;
                    String name = item.substring("arcanum:".length());
                    assertTrue(Files.exists(ASSETS.resolve("models/item/" + name + ".json")), id + ": нет предмета " + item);
                    assertTrue(names.has("item.arcanum." + name) || names.has("block.arcanum." + name), id + ": нет названия " + item);
                }
            }
        }
        assertEquals(ruIds, enIds, "главы путеводителя на двух языках должны совпадать");
        assertTrue(ruIds.size() >= 20, "глав: " + ruIds.size());
    }

    @Test
    void accessorySlotsHaveTagsAndIcons() throws IOException {
        for (String kind : new String[]{"head", "neck", "ring"}) { // Accessories.Kind (класс тянет Minecraft)
            var tag = json(DATA.resolve("tags/item/accessories/" + kind + ".json")).getAsJsonArray("values");
            assertTrue(tag.size() > 0, "пустой тег гнезда " + kind);
            for (var v : tag) {
                String id = v.getAsString();
                assertTrue(id.startsWith("arcanum:"), id);
                assertTrue(Files.exists(ASSETS.resolve("models/item/" + id.substring(8) + ".json")), "нет модели у " + id);
            }
            var icon = javax.imageio.ImageIO.read(ASSETS.resolve("textures/gui/accessory_" + kind + ".png").toFile());
            // гнездо 16×16; картинка может быть подробнее в целое число раз (п. 4.119)
            assertTrue(icon.getWidth() >= 16 && icon.getWidth() % 16 == 0, kind + ": " + icon.getWidth());
            assertEquals(icon.getWidth(), icon.getHeight(), kind);
        }
    }

    /**
     * Кристалл эссенции (п. 4.62): на каждую эссенцию мода — переопределение модели по свойству arcanum:essence с порогом
     * посередине между номерами (номер + 1) / 64 соседних эссенций; у модели два слоя — кристалл (красится) и метка
     * со знаком; метки — 32×32 и не пустые. Знаки в атласе — клетки 18×18 (вдвое плотнее шрифта).
     */
    @Test
    void essenceCrystalsCarryTheirGlyph() throws IOException {
        var order = arcanum.essence.EssenceArt.ORDER;
        var overrides = json(ASSETS.resolve("models/item/essence_crystal.json")).getAsJsonArray("overrides");
        assertEquals(order.size(), overrides.size(), "переопределений кристалла");
        assertTrue(order.size() + 1 < 64, "номера меток не помещаются в 0…1");
        for (int i = 0; i < order.size(); i++) {
            var o = overrides.get(i).getAsJsonObject();
            float at = o.getAsJsonObject("predicate").get("arcanum:essence").getAsFloat();
            assertTrue(at > i / 64f && at < (i + 1) / 64f + 1e-6f, "порог у " + order.get(i) + ": " + at);
            String model = o.get("model").getAsString();
            assertEquals("arcanum:item/essence_crystal_" + order.get(i), model);
            var textures = json(ASSETS.resolve("models/item/essence_crystal_" + order.get(i) + ".json")).getAsJsonObject("textures");
            assertEquals("arcanum:item/essence_crystal", textures.get("layer0").getAsString());
            String badge = textures.get("layer1").getAsString();
            var img = javax.imageio.ImageIO.read(ASSETS.resolve("textures/" + badge.substring("arcanum:".length()) + ".png").toFile());
            assertEquals(32, img.getWidth(), badge);
            assertEquals(32, img.getHeight(), badge);
            int opaque = 0;
            for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) if ((img.getRGB(x, y) >>> 24) > 0) opaque++;
            assertTrue(opaque > 100 && opaque < 400, badge + ": метка в углу, а не на весь значок (" + opaque + ")");
        }
        var atlas = javax.imageio.ImageIO.read(ASSETS.resolve("textures/font/essences.png").toFile());
        assertEquals(arcanum.essence.EssenceArt.CELL * arcanum.essence.EssenceArt.COLUMNS * 2, atlas.getWidth(), "клетки знаков 18×18");
    }

    /**
     * Значки посохов (п. 4.56, tools/GenIcons.py): в инвентаре — тело и сердечник своего сочетания. Инструменты
     * (п. 4.122, tools/GenPixelGear.py) — спрайт 16×16, он же, объёмный, в руке: размер — как у ванильного.
     */
    @Test
    void gearIconsComeFromModels() throws IOException {
        for (var shaft : arcanum.staff.StaffParts.Shaft.values())
            for (var cap : arcanum.staff.StaffParts.Cap.values()) {
                String model = shaft.id.equals("oak") && cap.id.equals("copper") ? "staff" : "staff_" + shaft.id + "_" + cap.id;
                JsonObject gui = json(ASSETS.resolve("models/item/" + model + ".json")).getAsJsonObject("perspectives")
                        .getAsJsonObject("gui").getAsJsonObject("textures");
                assertEquals("arcanum:item/staff_icon_" + shaft.id + "_" + cap.id, gui.get("layer0").getAsString(), model);
                assertEquals("arcanum:item/staff_icon_core_" + cap.id, gui.get("layer1").getAsString(), model + ": сердечник — слой 1");
            }
        for (String prefix : List.of("ether_steel", "void_matter", "starsilver"))
            for (String kind : List.of("sword", "pickaxe", "axe", "shovel")) {
                String name = prefix + "_" + kind;
                JsonObject m = json(ASSETS.resolve("models/item/" + name + ".json"));
                // Хват ванильный: рукоять (начало координат модели) — в середине кулака (0, −2, 2). Инструменты — размером
                // с ванильные (длина по диагонали спрайта от 19.8 × 0.85 пикселя), мечи — крупные, в полтора раза длиннее.
                double length = geoLength(ASSETS.resolve("geo/item/" + name + ".geo.json"));
                JsonObject tp = m.getAsJsonObject("base").getAsJsonObject("display").getAsJsonObject("thirdperson_righthand");
                var t = tp.getAsJsonArray("translation");
                assertEquals(0, t.get(0).getAsDouble(), 0.2, name + ": рукоять в кулаке (x)");
                assertEquals(-2, t.get(1).getAsDouble(), 0.2, name + ": рукоять в кулаке (вперёд)");
                assertEquals(2, t.get(2).getAsDouble(), 0.2, name + ": рукоять в кулаке (вверх)");
                double ratio = length * tp.getAsJsonArray("scale").get(0).getAsDouble() / (19.8 * 0.85);
                boolean sword = kind.equals("sword");
                assertTrue(ratio >= (sword ? 1.4 : 0.75) && ratio <= (sword ? 1.7 : 1.2), name + ": в руке " + ratio + " ванильного");
            }
    }

    /** Оружие п. 4.111 и длина в руке относительно ванильного спрайта: кинжал короче меча, копьё и коса длиннее. */
    private static final Map<String, double[]> ORE_WEAPONS = Map.of(
            "luminite_dagger", new double[]{0.9, 1.15}, "storm_quartz_spear", new double[]{1.9, 2.3},
            "blightglass_scythe", new double[]{1.6, 2.0}, "ash_iron_hammer", new double[]{1.5, 1.8},
            "prismatite_bow", new double[]{1.2, 1.5}, "amber_pickaxe", new double[]{0.75, 1.2},
            "amber_axe", new double[]{0.75, 1.2}, "amber_shovel", new double[]{0.75, 1.2});

    /**
     * Оружие из новых руд (п. 4.111): у каждого — анимированный значок, рецепт рунного верстака за исследованием
     * ore_weapons (и страница рецепта в нём), имя и подсказка; длина в руке — в своих пределах, рукоять в кулаке.
     */
    @Test
    void oreWeapons() throws IOException {
        JsonObject research = json(DATA.resolve("arcanum/research/artifacts/ore_weapons.json"));
        String pages = research.toString();
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json")), en = json(ASSETS.resolve("lang/en_us.json"));
        java.util.List<String> all = new java.util.ArrayList<>(ORE_WEAPONS.keySet());
        all.add("amber_charm");
        for (String name : all) {
            assertTrue(Files.exists(ASSETS.resolve("textures/item/" + name + ".png")), name + ": нет значка");
            JsonObject recipe = json(DATA.resolve("recipe/runic/" + name + ".json"));
            assertEquals("arcanum:runic", recipe.get("type").getAsString(), name);
            assertEquals("arcanum:artifacts/ore_weapons", recipe.get("research").getAsString(), name + ": рецепт за исследованием");
            assertEquals("arcanum:" + name, recipe.getAsJsonObject("result").get("id").getAsString(), name);
            assertTrue(pages.contains("arcanum:runic/" + name), name + ": рецепта нет в журнале");
            for (JsonObject lang : new JsonObject[]{ru, en}) assertTrue(lang.has("item.arcanum." + name), name + ": нет имени");
        }
        for (String key : new String[]{"tooltip.arcanum.luminite_dagger", "tooltip.arcanum.storm_quartz_spear", "tooltip.arcanum.blightglass_scythe",
                "tooltip.arcanum.ash_iron_hammer", "tooltip.arcanum.prismatite_bow", "tooltip.arcanum.prismatite_bow.next",
                "tooltip.arcanum.amber_tool", "tooltip.arcanum.amber_charm", "element.arcanum.arrow.fire", "element.arcanum.arrow.frost",
                "element.arcanum.arrow.storm", "entity.arcanum.thrown_spear", "journal.arcanum.artifacts.ore_weapons.4"})
            for (JsonObject lang : new JsonObject[]{ru, en}) assertTrue(lang.has(key), "нет перевода " + key);
        for (var e : ORE_WEAPONS.entrySet()) {
            String name = e.getKey();
            JsonObject m = json(ASSETS.resolve("models/item/" + name + ".json"));
            JsonObject tp = m.getAsJsonObject("base").getAsJsonObject("display").getAsJsonObject("thirdperson_righthand");
            double ratio = geoLength(ASSETS.resolve("geo/item/" + name + ".geo.json")) * tp.getAsJsonArray("scale").get(0).getAsDouble() / (19.8 * 0.85);
            assertTrue(ratio >= e.getValue()[0] && ratio <= e.getValue()[1], name + ": в руке " + ratio + " ванильного");
            if (!name.equals("prismatite_bow")) { // у лука — ванильный хват лука
                var t = tp.getAsJsonArray("translation");
                assertEquals(-2, t.get(1).getAsDouble(), 0.2, name + ": рукоять в кулаке (вперёд)");
                assertEquals(2, t.get(2).getAsDouble(), 0.2, name + ": рукоять в кулаке (вверх)");
            }
        }
        assertTrue(Files.readString(DATA.resolve("tags/item/accessories/neck.json")).contains("arcanum:amber_charm"), "оберег — на шею");
    }

    /** Трофеи боссов (п. 4.112), босс (файл кода) и длина в руке относительно ванильного спрайта. */
    private static final Map<String, String> BOSS_TROPHIES = Map.of("threshold_spear", "ThresholdGuardian", "jelly_whip", "MotherOfSlime",
            "toll_flail", "ChoirSinger", "needle_rapier", "WorldWeaver", "swarm_scepter", "HiveQueen");
    private static final Map<String, double[]> TROPHY_LENGTH = Map.of("threshold_spear", new double[]{1.9, 2.3},
            "jelly_whip", new double[]{1.3, 1.6}, "toll_flail", new double[]{1.1, 1.5}, "needle_rapier", new double[]{1.5, 1.8}, "swarm_scepter", new double[]{1.1, 1.7});

    /**
     * Трофеи боссов (п. 4.112): падают только с босса (рецептов нет), у каждого — анимированный значок из модели,
     * имя и подсказка, абзац в книге; длина в руке — в своих пределах, рукоять в кулаке; зачаровываются как оружие.
     */
    @Test
    void bossTrophies() throws IOException {
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json")), en = json(ASSETS.resolve("lang/en_us.json"));
        String guideRu = Files.readString(ASSETS.resolve("guide/ru_ru.json")), guideEn = Files.readString(ASSETS.resolve("guide/en_us.json"));
        for (var e : BOSS_TROPHIES.entrySet()) {
            String name = e.getKey();
            assertFalse(Files.exists(DATA.resolve("recipe/runic/" + name + ".json")), name + ": трофей не крафтится");
            for (JsonObject lang : new JsonObject[]{ru, en}) {
                assertTrue(lang.has("item.arcanum." + name), name + ": нет имени");
                assertTrue(lang.has("tooltip.arcanum." + name), name + ": нет подсказки");
            }
            assertTrue(guideRu.contains("arcanum:" + name) && guideEn.contains("arcanum:" + name), name + ": нет в книге");
            String boss = Files.readString(Path.of("src/main/java/arcanum/boss/" + e.getValue() + ".java"));
            assertTrue(boss.contains("Reg." + name.toUpperCase(java.util.Locale.ROOT) + ".get()"), name + ": не падает с " + e.getValue());
            JsonObject tp = json(ASSETS.resolve("models/item/" + name + ".json")).getAsJsonObject("base").getAsJsonObject("display")
                    .getAsJsonObject("thirdperson_righthand");
            double ratio = geoLength(ASSETS.resolve("geo/item/" + name + ".geo.json")) * tp.getAsJsonArray("scale").get(0).getAsDouble() / (19.8 * 0.85);
            double[] r = TROPHY_LENGTH.get(name);
            assertTrue(ratio >= r[0] && ratio <= r[1], name + ": в руке " + ratio + " ванильного");
            var t = tp.getAsJsonArray("translation");
            assertEquals(-2, t.get(1).getAsDouble(), 0.2, name + ": рукоять в кулаке (вперёд)");
            assertEquals(2, t.get(2).getAsDouble(), 0.2, name + ": рукоять в кулаке (вверх)");
        }
        assertTrue(Files.readString(Path.of("src/main/resources/data/minecraft/tags/item/swords.json")).contains("arcanum:needle_rapier"),
                "игла — меч (Острота, Разящий клинок)");
        String sharp = Files.readString(Path.of("src/main/resources/data/minecraft/tags/item/enchantable/sharp_weapon.json"));
        for (String n : new String[]{"threshold_spear", "jelly_whip", "toll_flail", "swarm_scepter"})
            assertTrue(sharp.contains("arcanum:" + n), n + ": зачаровывается Остротой");
    }

    /** Добыча зверей дальних земель (п. 4.110): рог, шкура, мех — только от игрока, Добыча прибавляет шанс. */
    @Test
    void beastTrophyDrops() throws IOException {
        for (String[] pair : new String[][]{{"frost_stag", "frost_antler"}, {"moon_lynx", "lynx_pelt"}, {"honey_bruin", "bruin_fur"}}) {
            String text = Files.readString(DATA.resolve("loot_table/entities/" + pair[0] + ".json"));
            assertTrue(text.contains("\"arcanum:" + pair[1] + "\""), pair[0] + ": в добыче нет " + pair[1]);
            assertEquals(1, text.split("arcanum:" + pair[1], -1).length - 1, pair[0] + ": " + pair[1] + " — ровно один раз");
            assertTrue(text.contains("minecraft:killed_by_player"), pair[0] + ": трофей — только от игрока");
        }
    }

    /**
     * Длина оружия в модели (п. 4.122): пиксели спрайта лежат кубами в костях {@code *_px} (у лука — кадр покоя), рукоять
     * и клинок — по диагонали; парящие осколки и искры не в счёт.
     */
    private static double geoLength(Path geo) throws IOException {
        double best = 0;
        for (int side : new int[]{1, -1}) {
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (JsonElement el : bones(geo)) {
                JsonObject b = el.getAsJsonObject();
                String bone = b.get("name").getAsString();
                if (!b.has("cubes") || !bone.endsWith("_px") || bone.matches("pull_[123]_px")) continue;
                for (JsonElement c : b.getAsJsonArray("cubes")) {
                    var at = c.getAsJsonObject().getAsJsonArray("origin");
                    double w = c.getAsJsonObject().getAsJsonArray("size").get(0).getAsDouble(), h = c.getAsJsonObject().getAsJsonArray("size").get(1).getAsDouble();
                    double x = side * (at.get(0).getAsDouble() + w / 2), y = at.get(1).getAsDouble() + h / 2;
                    lo = Math.min(lo, (x + y - (w + h) / 2) / Math.sqrt(2));
                    hi = Math.max(hi, (x + y + (w + h) / 2) / Math.sqrt(2));
                }
            }
            best = Math.max(best, hi - lo);
        }
        return best;
    }

    private static com.google.gson.JsonArray bones(Path geo) throws IOException {
        return json(geo).getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones");
    }

    /**
     * Пиксельное оружие (п. 4.122, 4.130): значок — полоса кадров с mcmeta, у инструментов 16×16, у боевого оружия 48×48; в руке — тот же спрайт кубами в пиксель;
     * слой света — 12 кадров волны столбиком (GearRenderers.FRAMES), и они разные; есть парящая магия; у лука — четыре
     * кадра натяжения, видимые BowPose по одному.
     */
    @Test
    void pixelWeapons() throws IOException {
        java.util.Set<String> all = new java.util.TreeSet<>(ORE_WEAPONS.keySet());
        all.addAll(BOSS_TROPHIES.keySet());
        for (String prefix : List.of("ether_steel", "void_matter", "starsilver"))
            for (String kind : List.of("sword", "pickaxe", "axe", "shovel")) all.add(prefix + "_" + kind);
        assertEquals(25, all.size());
        for (String name : all) {
            var icon = javax.imageio.ImageIO.read(ASSETS.resolve("textures/item/" + name + ".png").toFile());
            boolean tool = name.endsWith("_pickaxe") || name.endsWith("_axe") || name.endsWith("_shovel");
            assertEquals(tool ? 16 : 48, icon.getWidth(), name + ": размер значка");
            assertEquals(icon.getWidth() * 12, icon.getHeight(), name + ": 12 кадров значка");
            assertTrue(Files.exists(ASSETS.resolve("textures/item/" + name + ".png.mcmeta")), name + ": руны значка светятся волной");
            var base = javax.imageio.ImageIO.read(ASSETS.resolve("textures/geo/" + name + ".png").toFile());
            var glow = javax.imageio.ImageIO.read(ASSETS.resolve("textures/geo/" + name + "_glow.png").toFile());
            assertEquals(base.getWidth(), glow.getWidth(), name + ": развёртка света");
            assertEquals(base.getHeight() * 12, glow.getHeight(), name + ": 12 кадров света");
            boolean moves = false;
            for (int y = 0; y < base.getHeight() && !moves; y++)
                for (int x = 0; x < base.getWidth(); x++) moves |= glow.getRGB(x, y) != glow.getRGB(x, y + base.getHeight() * 6);
            assertTrue(moves, name + ": по рунам бежит волна света");
            java.util.Set<String> bones = new java.util.HashSet<>();
            for (JsonElement b : bones(ASSETS.resolve("geo/item/" + name + ".geo.json"))) bones.add(b.getAsJsonObject().get("name").getAsString());
            assertTrue(bones.stream().anyMatch(b -> b.startsWith("orbit_") || b.startsWith("mote_")), name + ": нет магии вокруг");
            if (name.equals("prismatite_bow"))
                for (int i = 0; i < 4; i++) assertTrue(bones.contains("pull_" + i), "у лука нет кадра натяжения " + i);
        }
    }

    /**
     * Скин под бронёй (п. 4.122): внешний слой головы (глаза, очки, волосы) виден в открытом окне шлема. В armor_fit.json
     * (tools/GenArmorFit.py) у каждого шлема — четыре стороны 8×8; спереди должны быть открыты строки глаз.
     */
    @Test
    void helmetsKeepTheFaceOpen() throws IOException {
        JsonObject fit = json(ASSETS.resolve("armor_fit.json"));
        for (String helm : List.of("ether_steel_armor", "void_armor", "starsilver_armor", "arcanist_armor", "ash_armor", "frost_antler_helm", "lynx_hood")) {
            assertTrue(fit.has(helm), helm + ": нет окна лица");
            var front = fit.getAsJsonObject(helm).getAsJsonArray("front");
            assertEquals(8, front.size(), helm);
            for (int row = 3; row <= 5; row++)
                for (int col = 1; col <= 6; col++)
                    assertEquals('.', front.get(row).getAsString().charAt(col), helm + ": глаза скина закрыты, строка " + row + ", столбец " + col);
        }
    }

    /** Анимированные значки (п. 4.56): полоса из квадратных кадров, у каждого — .mcmeta с frametime. */
    @Test
    void animatedItemTexturesAreValid() throws IOException {
        int animated = 0;
        try (Stream<Path> files = Files.list(ASSETS.resolve("textures/item"))) {
            for (Path meta : files.filter(p -> p.toString().endsWith(".png.mcmeta")).toList()) {
                Path png = meta.resolveSibling(meta.getFileName().toString().replace(".mcmeta", ""));
                assertTrue(Files.exists(png), meta.getFileName() + ": нет картинки");
                var img = javax.imageio.ImageIO.read(png.toFile());
                assertTrue(img.getHeight() % img.getWidth() == 0 && img.getHeight() / img.getWidth() >= 2,
                        png.getFileName() + ": не полоса квадратных кадров " + img.getWidth() + "×" + img.getHeight());
                int frametime = json(meta).getAsJsonObject("animation").get("frametime").getAsInt();
                assertTrue(frametime >= 1, meta.getFileName() + ": frametime");
                animated++;
            }
        }
        assertTrue(animated >= 100, "анимированных значков подозрительно мало: " + animated);
    }

    /**
     * Интерфейс (п. 4.119): у каждого имени спрайта в коде есть картинка (опечатка видна только в игре — лиловым
     * квадратом), а рамка nine-slice описана в пропорциях картинки и оставляет середину.
     */
    @Test
    void guiSpritesExistAndFitTheirBorders() throws IOException {
        Path sprites = ASSETS.resolve("textures/gui/sprites");
        // имена внутри вызова рисования: blitSprite(…rl("имя")…), UiShapes.*(g, "имя" / условие ? "а" : "б"
        var call = java.util.regex.Pattern.compile("(?:blitSprite\\(|UiShapes\\.(?:image|part|sector|liquid)\\(g, )([^;]*?)(?:, [a-z0-9]|\\);)");
        var name = java.util.regex.Pattern.compile("\"([a-z][a-z0-9_/]*)\"");
        Set<String> used = new HashSet<>();
        try (Stream<Path> files = Files.list(Path.of("src/main/java/arcanum/client"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                var m = call.matcher(Files.readString(f));
                while (m.find()) {
                    var n = name.matcher(m.group(1));
                    while (n.find()) {
                        if (n.group(1).endsWith("_")) { // имя собирается из начала и вида: "familiar_" + kind.id
                            String head = n.group(1);
                            try (Stream<Path> all = Files.list(sprites)) {
                                assertTrue(all.anyMatch(p -> p.getFileName().toString().startsWith(head)), f.getFileName() + ": нет спрайтов " + head + "*");
                            }
                            continue;
                        }
                        used.add(n.group(1));
                        assertTrue(Files.exists(sprites.resolve(n.group(1) + ".png")), f.getFileName() + ": нет спрайта " + n.group(1));
                    }
                }
                // общие части окон заданы постоянными: static final ResourceLocation PAPER = ArcanumMod.rl("paper")
                if (!Set.of("PaperUi.java", "PaperButton.java", "UiShapes.java", "JournalScreen.java").contains(f.getFileName().toString())) continue;
                var c = java.util.regex.Pattern.compile("rl\\(\"([a-z0-9_/]+)\"\\)").matcher(Files.readString(f));
                while (c.find()) {
                    used.add(c.group(1));
                    assertTrue(Files.exists(sprites.resolve(c.group(1) + ".png")), f.getFileName() + ": нет спрайта " + c.group(1));
                }
            }
        }
        assertTrue(used.size() >= 25 && used.containsAll(Set.of("hud_orb", "hud_socket_on", "book_page", "divider")), "разбор кода нашёл мало спрайтов: " + used);
        int framed = 0;
        try (Stream<Path> files = Files.walk(sprites)) {
            for (Path meta : files.filter(p -> p.toString().endsWith(".png.mcmeta")).toList()) {
                JsonObject gui = json(meta).getAsJsonObject("gui");
                if (gui == null || !gui.getAsJsonObject("scaling").get("type").getAsString().equals("nine_slice")) continue;
                JsonObject sc = gui.getAsJsonObject("scaling");
                var img = javax.imageio.ImageIO.read(meta.resolveSibling(meta.getFileName().toString().replace(".mcmeta", "")).toFile());
                int w = sc.get("width").getAsInt(), h = sc.get("height").getAsInt();
                // картинка может быть подробнее окна в целое число раз
                assertTrue(img.getWidth() % w == 0 && img.getHeight() * w == img.getWidth() * h, meta.getFileName() + ": размер " + img.getWidth() + "×" + img.getHeight());
                JsonElement b = sc.get("border");
                int x = b.isJsonObject() ? b.getAsJsonObject().get("left").getAsInt() + b.getAsJsonObject().get("right").getAsInt() : b.getAsInt() * 2;
                int y = b.isJsonObject() ? b.getAsJsonObject().get("top").getAsInt() + b.getAsJsonObject().get("bottom").getAsInt() : b.getAsInt() * 2;
                assertTrue(x < w && y < h, meta.getFileName() + ": рамка съела середину");
                framed++;
            }
        }
        assertTrue(framed >= 10, "nine-slice подозрительно мало: " + framed);
    }

    /**
     * Веха «Арт», п. 4.37: исходники моделей мобов (models/entity/*.json, из них GenGeo пишет geo/). Развёртка каждого куба лежит
     * внутри текстуры и не налезает на чужую, текстура с тем же именем есть и нужного размера.
     */
    @Test
    void entityModelsFitTextures() throws IOException {
        int models = 0;
        try (Stream<Path> files = Files.list(ASSETS.resolve("models/entity"))) {
            for (Path p : files.toList()) {
                JsonObject model = json(p);
                int tw = model.getAsJsonArray("texture").get(0).getAsInt(), th = model.getAsJsonArray("texture").get(1).getAsInt();
                boolean[][] used = new boolean[th][tw];
                List<JsonObject> parts = new ArrayList<>();
                model.getAsJsonArray("parts").forEach(e -> parts.add(e.getAsJsonObject()));
                for (int i = 0; i < parts.size(); i++) {
                    JsonObject part = parts.get(i);
                    part.getAsJsonArray("children").forEach(e -> parts.add(e.getAsJsonObject()));
                    for (JsonElement c : part.getAsJsonArray("cubes")) {
                        JsonObject cube = c.getAsJsonObject();
                        int u = cube.getAsJsonArray("uv").get(0).getAsInt(), v = cube.getAsJsonArray("uv").get(1).getAsInt();
                        var size = cube.getAsJsonArray("size");
                        int w = (int) Math.ceil(size.get(0).getAsDouble()), h = (int) Math.ceil(size.get(1).getAsDouble()),
                                d = (int) Math.ceil(size.get(2).getAsDouble());
                        int uw = 2 * (w + d), uh = d + h;
                        assertTrue(u + uw <= tw && v + uh <= th, p.getFileName() + ": развёртка " + part.get("name").getAsString() + " за текстурой");
                        for (int y = v; y < v + uh; y++)
                            for (int x = u; x < u + uw; x++) {
                                assertTrue(!used[y][x], p.getFileName() + ": развёртки налезают у " + part.get("name").getAsString());
                                used[y][x] = true;
                            }
                    }
                }
                String name = p.getFileName().toString().replace(".json", "");
                // у Стража текстура зовётся иначе, чем модель; у големов (п. 4.113) у каждого тела свои модель и текстура
                String tex = name.equals("threshold_guardian") ? "construct_guardian"
                        : name.equals("threshold_sentinel") ? "construct_sentinel" // у привратника — своя модель (п. 4.86)
                        : name.equals("shardback") ? "shardback_terra" : name; // у Друзника окрас — по стихии (п. 4.75)
                Path png = ASSETS.resolve("textures/entity/" + tex + ".png");
                assertTrue(Files.exists(png), name + ": нет текстуры " + png.getFileName());
                var img = javax.imageio.ImageIO.read(png.toFile());
                // Текстура может быть плотнее заявленной (п. 4.42: мобы — вдвое), но кратно и с тем же соотношением сторон.
                int k = img.getWidth() / tw;
                assertTrue(k >= 1 && img.getWidth() == tw * k && img.getHeight() == th * k, name + ": текстура " + img.getWidth() + "×"
                        + img.getHeight() + " не кратна " + tw + "×" + th);
                models++;
            }
        }
        assertEquals(51, models, "исходников существ на GeckoLib (рунный жнец — п. 4.143, маг и двойник — п. 4.140, рудный зов — п. 4.134, стан и нитевод — п. 4.133, жернова и горн — п. 4.132, Королева Улья и страж улья — п. 4.125, врата — п. 4.124, арканист и живой том — п. 4.123, семь тел голема — п. 4.113, боссы, порченые мобы — п. 4.54, существа мира — п. 4.75, три дочери Матери — п. 4.83, три голоса Хора — п. 4.85, привратник — п. 4.86, пузырь и щупальце Матери — п. 4.88, пять обитателей Изнанки — п. 4.101, пять зверей дальних земель — п. 4.102)");
    }

    /**
     * Боссы на GeckoLib (п. 4.50): у каждой анимации все кости есть в модели, у костей — существующие родители,
     * голову анимации не трогают (её поворачивает взгляд, хореография — у neck), текстура и слой _glow на месте.
     * Ошибка здесь в игре даёт не крах, а молча неподвижного или разобранного на части босса.
     */
    /**
     * Магический свет (п. 4.76): у блоков со светящимся слоем есть текстура слоя с анимацией «дыхания», слой — в полную
     * яркость (neoforge_data) и чуть больше блока (иначе совпадёт с гранью основы и замерцает); ореол, рунный круг
     * и огонёк на месте.
     */
    @Test
    void magicLightAssetsExist() throws IOException {
        int glowing = 0;
        try (Stream<Path> files = Files.list(ASSETS.resolve("models/block"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                JsonObject m = json(p);
                if (!m.has("elements") || !m.has("textures") || !m.getAsJsonObject("textures").has("glow")) continue;
                String tex = m.getAsJsonObject("textures").get("glow").getAsString().replace("arcanum:", "");
                assertTrue(Files.exists(ASSETS.resolve("textures/" + tex + ".png")), p.getFileName() + ": нет " + tex);
                assertTrue(Files.exists(ASSETS.resolve("textures/" + tex + ".png.mcmeta")), p.getFileName() + ": слой не анимирован");
                JsonObject layer = null;
                for (JsonElement el : m.getAsJsonArray("elements"))
                    if (el.getAsJsonObject().has("neoforge_data")) {
                        layer = el.getAsJsonObject();
                        break;
                    }
                assertNotNull(layer, p.getFileName() + ": нет светящегося слоя");
                if (tex.startsWith("block/flora/")) {
                    // объёмные растения и друзы (п. 4.116) светятся сами, а не слоем поверх основы: яркость у каждой модели
                    // своя, но заметная ночью, и светящийся брусок не повторяет обычный (иначе грани замерцают)
                    java.util.Set<String> plain = new java.util.HashSet<>();
                    for (boolean lit : new boolean[]{false, true})
                        for (JsonElement el : m.getAsJsonArray("elements")) {
                            JsonObject o = el.getAsJsonObject();
                            if (o.has("neoforge_data") != lit) continue;
                            String box = o.get("from") + "|" + o.get("to") + "|" + o.get("rotation");
                            if (!lit) {
                                plain.add(box);
                                continue;
                            }
                            int light = o.getAsJsonObject("neoforge_data").get("block_light").getAsInt();
                            assertTrue(light >= 10 && light <= 15, p.getFileName() + ": яркость " + light);
                            assertFalse(plain.contains(box), p.getFileName() + ": светящийся брусок совпал с обычным " + box);
                        }
                    glowing++;
                    continue;
                }
                assertEquals(15, layer.getAsJsonObject("neoforge_data").get("block_light").getAsInt(), p.getFileName() + ": слой не светится");
                // куб — слой чуть больше блока; крест (п. 4.99) — тонкая пластина по обе стороны плоскости растения
                var from = layer.getAsJsonArray("from");
                var to = layer.getAsJsonArray("to");
                boolean apart = from.get(0).getAsDouble() < 0;
                for (int i = 0; i < 3; i++) {
                    double w = to.get(i).getAsDouble() - from.get(i).getAsDouble();
                    if (w > 0 && w < 0.2) apart = true;
                }
                assertTrue(apart, p.getFileName() + ": слой совпадает с гранью основы");
                glowing++;
            }
        }
        assertTrue(glowing >= 8, "блоков со светящимся слоем: " + glowing);
        for (String t : new String[]{"fx/halo", "fx/rune_circle", "particle/glow_0"})
            assertTrue(Files.exists(ASSETS.resolve("textures/" + t + ".png")), "нет текстуры " + t);
        assertTrue(Files.exists(ASSETS.resolve("particles/glow.json")), "нет описания частицы glow");
    }

    /** Пары «существо, окрасы» — больше десяти, Map.of столько не берёт. */
    private static Map<String, String[]> skins(Object... kv) {
        Map<String, String[]> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], (String[]) kv[i + 1]);
        return m;
    }

    @Test
    void bossGeoModelsMatchAnimations() throws IOException {
        // существо → окрасы (первый — основной); действия и причуды — как BossAnims.SPECS
        Map<String, String[]> textures = skins(
                "threshold_guardian", new String[]{"construct_guardian"}, "threshold_sentinel", new String[]{"construct_sentinel"},
                "mother_of_slime", new String[]{"mother_of_slime"}, "choir_silencer", new String[]{"choir_silencer"},
                "choir_herald", new String[]{"choir_herald"}, "choir_healer", new String[]{"choir_healer"},
                "slime_daughter_caustic", new String[]{"slime_daughter_caustic"}, "slime_daughter_mire", new String[]{"slime_daughter_mire"},
                "slime_daughter_brood", new String[]{"slime_daughter_brood"},
                "world_weaver", new String[]{"world_weaver"},
                "hive_queen", new String[]{"hive_queen"}, "hive_guard", new String[]{"hive_guard"}, // п. 4.125
                "mad_mage", new String[]{"mad_mage"}, "mage_double", new String[]{"mage_double"}, // п. 4.140
                "corrupted_beast", new String[]{"corrupted_beast", "corrupted_beast_ash", "corrupted_beast_blight"},
                "whisperer", new String[]{"whisperer", "whisperer_violet"}, "tumor", new String[]{"tumor"},
                "creeping_slime", new String[]{"creeping_slime"},
                // п. 4.88: пузырь и щупальце Матери
                "slime_bubble", new String[]{"slime_bubble"}, "slime_tendril", new String[]{"slime_tendril"},
                // существа мира (п. 4.75); у Друзника окрас по стихии — первый для проверки свечения
                "ether_moth", new String[]{"ether_moth", "ether_moth_azure", "ether_moth_violet"},
                "shardback", new String[]{"shardback_terra", "shardback_ignis", "shardback_aqua", "shardback_ventus", "shardback_ordo", "shardback_chaos"},
                "storm_wisp", new String[]{"storm_wisp", "storm_wisp_violet"},
                "grove_keeper", new String[]{"grove_keeper", "grove_keeper_oak", "grove_keeper_autumn"},
                "void_ray", new String[]{"void_ray", "void_ray_abyss"},
                // обитатели Изнанки (п. 4.101)
                "mossback", new String[]{"mossback", "mossback_lichen", "mossback_rust"},
                "veil_stalker", new String[]{"veil_stalker", "veil_stalker_pale"},
                "prism_jelly", new String[]{"prism_jelly", "prism_jelly_rose"},
                "ash_revenant", new String[]{"ash_revenant", "ash_revenant_bronze"},
                "mire_lurker", new String[]{"mire_lurker", "mire_lurker_bog"},
                // звери дальних земель (п. 4.102)
                "honey_bruin", new String[]{"honey_bruin", "honey_bruin_dark", "honey_bruin_pale"},
                "sun_scarab", new String[]{"sun_scarab", "sun_scarab_ruby", "sun_scarab_azure"},
                "frost_stag", new String[]{"frost_stag", "frost_stag_dusk"},
                "mist_heron", new String[]{"mist_heron", "mist_heron_slate"},
                "moon_lynx", new String[]{"moon_lynx", "moon_lynx_shadow"},
                // башня мага (п. 4.123)
                "wandering_arcanist", new String[]{"wandering_arcanist", "wandering_arcanist_ochre"},
                "living_tome", new String[]{"living_tome", "living_tome_teal"},
                // големы (п. 4.113): тело и текстура — по материалу
                "golem_straw", new String[]{"golem_straw"}, "golem_clay", new String[]{"golem_clay"}, "golem_wood", new String[]{"golem_wood"},
                "golem_stone", new String[]{"golem_stone"}, "golem_iron", new String[]{"golem_iron"},
                "golem_starsilver", new String[]{"golem_starsilver"}, "golem_ether_steel", new String[]{"golem_ether_steel"});
        assertEquals(arcanum.boss.BossAnims.SPECS.keySet(), textures.keySet(), "существа на GeckoLib");
        for (var e : textures.entrySet()) {
            String boss = e.getKey();
            var spec = arcanum.boss.BossAnims.SPECS.get(boss);
            JsonObject geometry = json(ASSETS.resolve("geo/entity/" + boss + ".geo.json"))
                    .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            Set<String> bones = new HashSet<>();
            for (JsonElement b : geometry.getAsJsonArray("bones")) bones.add(b.getAsJsonObject().get("name").getAsString());
            for (JsonElement b : geometry.getAsJsonArray("bones")) {
                JsonObject bone = b.getAsJsonObject();
                if (bone.has("parent")) assertTrue(bones.contains(bone.get("parent").getAsString()),
                        boss + ": у кости " + bone.get("name").getAsString() + " нет родителя");
            }
            JsonObject anims = json(ASSETS.resolve("animations/entity/" + boss + ".animation.json")).getAsJsonObject("animations");
            List<String> need = new ArrayList<>(List.of("ambient", "idle", "death", "hurt"));
            if (spec.walks()) need.add("walk");
            need.addAll(spec.actions());
            need.addAll(spec.fidgets());
            for (String pose : spec.poses()) need.addAll(List.of(pose + "_in", pose));  // п. 4.101: позы — вход и петля
            for (String must : need)
                assertTrue(anims.has("animation." + arcanum.boss.BossAnims.animName(boss) + "." + must), boss + ": нет анимации " + must);
            for (var a : anims.entrySet()) {
                assertTrue(a.getKey().startsWith("animation." + arcanum.boss.BossAnims.animName(boss) + "."), boss + ": чужая анимация " + a.getKey());
                for (String bone : a.getValue().getAsJsonObject().getAsJsonObject("bones").keySet()) {
                    assertTrue(bones.contains(bone), a.getKey() + ": нет кости " + bone);
                    assertTrue(!bone.equals("head"), a.getKey() + ": голову поворачивает взгляд — анимировать neck");
                }
            }
            for (String tex : e.getValue())
                assertTrue(Files.exists(ASSETS.resolve("textures/entity/" + tex + ".png")), boss + ": нет текстуры " + tex);
            assertTrue(Files.exists(ASSETS.resolve("textures/entity/" + e.getValue()[0] + "_glow.png")), boss + ": нет свечения");
        }
    }

    /**
     * Появление и гибель боссов (п. 4.118): длины сцен из tools/boss_stages.py и тики из BossMotion — одно и то же; появление
     * кончается в позе покоя (иначе босс дёрнется), а «ambient» не ведёт те же кости, что «idle» и «walk»: у боссов он
     * играет первым, и сцена обязана его перекрыть.
     */
    @Test
    void bossStagesMatchTicks() throws IOException {
        for (String boss : List.of("threshold_guardian", "threshold_sentinel", "mother_of_slime", "slime_daughter_caustic", "slime_daughter_mire",
                "slime_daughter_brood", "choir_silencer", "choir_herald", "choir_healer", "world_weaver", "hive_queen", "mad_mage")) {
            JsonObject anims = json(ASSETS.resolve("animations/entity/" + boss + ".animation.json")).getAsJsonObject("animations");
            String prefix = "animation." + arcanum.boss.BossAnims.animName(boss) + ".";
            double death = anims.getAsJsonObject(prefix + "death").get("animation_length").getAsDouble();
            int ticks = arcanum.boss.logic.BossMotion.deathTicks(boss), need = arcanum.boss.logic.BossMotion.at(death);
            assertTrue(ticks >= need && ticks <= need + 8, boss + ": гибель " + ticks + " тиков, сцена — " + need);
            Set<String> amb = channels(anims.getAsJsonObject(prefix + "ambient"));
            for (String a : List.of("idle", "walk")) {
                if (!anims.has(prefix + a)) continue;
                Set<String> both = channels(anims.getAsJsonObject(prefix + a));
                both.retainAll(amb);
                assertTrue(both.isEmpty(), boss + ": «ambient» и «" + a + "» ведут одно и то же: " + both);
            }
            if (!anims.has(prefix + "arise")) {
                assertEquals(0, arcanum.boss.logic.BossMotion.ariseTicks(boss), boss + ": нет сцены появления");
                continue;
            }
            JsonObject arise = anims.getAsJsonObject(prefix + "arise"), idle = anims.getAsJsonObject(prefix + "idle").getAsJsonObject("bones");
            assertEquals(Math.round(arise.get("animation_length").getAsDouble() * 20), arcanum.boss.logic.BossMotion.ariseTicks(boss), boss + ": длина появления");
            for (var bone : arise.getAsJsonObject("bones").entrySet()) for (var ch : bone.getValue().getAsJsonObject().entrySet()) {
                double[] end = vector(ch.getValue().getAsJsonObject(), true), rest = ch.getKey().equals("scale") ? new double[]{1, 1, 1} : new double[3];
                if (idle.has(bone.getKey()) && idle.getAsJsonObject(bone.getKey()).has(ch.getKey()))
                    rest = vector(idle.getAsJsonObject(bone.getKey()).getAsJsonObject(ch.getKey()), false);
                double far = 0;
                for (int i = 0; i < 3; i++) far = Math.max(far, Math.abs(end[i] - rest[i]));
                assertTrue(far <= (ch.getKey().equals("scale") ? 0.06 : 3.5), boss + ": появление кончается не в покое — " + bone.getKey() + "." + ch.getKey()
                        + " " + java.util.Arrays.toString(end) + " вместо " + java.util.Arrays.toString(rest));
            }
        }
    }

    private static Set<String> channels(JsonObject anim) {
        Set<String> out = new HashSet<>();
        for (var b : anim.getAsJsonObject("bones").entrySet()) for (String ch : b.getValue().getAsJsonObject().keySet()) out.add(b.getKey() + "." + ch);
        return out;
    }

    /** Первый или последний ключ дорожки. */
    private static double[] vector(JsonObject frames, boolean last) {
        double at = last ? -1 : 1e9;
        com.google.gson.JsonArray v = null;
        for (var f : frames.entrySet()) {
            double t = Double.parseDouble(f.getKey());
            if (last ? t > at : t < at) {
                at = t;
                v = f.getValue().getAsJsonObject().getAsJsonArray("vector");
            }
        }
        return new double[]{v.get(0).getAsDouble(), v.get(1).getAsDouble(), v.get(2).getAsDouble()};
    }

    /** Инерция мягких частей (п. 4.118): у каждой модели из Sway находятся её кости, а каждое правило кому-то нужно. */
    @Test
    void swayPartsExist() throws IOException {
        Set<String> used = new HashSet<>(), all = new HashSet<>();
        for (var e : arcanum.boss.logic.BossMotion.PARTS.entrySet()) {
            int found = 0;
            for (var p : e.getValue()) all.add(p.bones().pattern());
            for (JsonElement b : json(ASSETS.resolve("geo/entity/" + e.getKey() + ".geo.json")).getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")) {
                var p = arcanum.boss.logic.BossMotion.part(e.getKey(), b.getAsJsonObject().get("name").getAsString());
                if (p == null) continue;
                found++;
                used.add(p.bones().pattern());
                assertTrue(p.stiff() > 0 && p.stiff() <= 1.2f && p.damp() > 0.1f && p.damp() < 1 && p.max() < 60 && p.hang() >= 0 && p.hang() < 1, e.getKey() + ": " + p);
            }
            assertTrue(found >= 2, e.getKey() + ": качается только " + found);
        }
        all.removeAll(used);
        assertTrue(all.isEmpty(), "нет таких костей: " + all);
    }

    /**
     * Походка (п. 4.114): скорости из BossAnims.GAITS — те, на которых ступни не скользят: 4 · высота бедра · sin(размах) /
     * длина цикла. Поменяли размах или модель в GenGeo — таблица обязана поменяться следом.
     */
    @Test
    void gaitsMatchStrides() throws IOException {
        Map<String, Double> scales = Map.of("grove_keeper", 0.85, "threshold_guardian", 1.6, "threshold_sentinel", 1.1); // как в ClientSetup
        for (var e : arcanum.boss.BossAnims.GAITS.entrySet()) {
            String name = e.getKey(), prefix = "animation." + arcanum.boss.BossAnims.animName(name) + ".";
            Map<String, Double> hips = new java.util.HashMap<>();
            Map<String, double[]> pivots = new java.util.HashMap<>();
            for (JsonElement b : json(ASSETS.resolve("geo/entity/" + name + ".geo.json")).getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones")) {
                JsonObject bone = b.getAsJsonObject();
                if (bone.has("pivot")) pivots.put(bone.get("name").getAsString(), new double[]{bone.getAsJsonArray("pivot").get(1).getAsDouble(), bone.getAsJsonArray("pivot").get(2).getAsDouble()});
                if (bone.get("name").getAsString().startsWith("leg_")) hips.put(bone.get("name").getAsString(), bone.getAsJsonArray("pivot").get(1).getAsDouble() / 16);
            }
            JsonObject anims = json(ASSETS.resolve("animations/entity/" + name + ".animation.json")).getAsJsonObject("animations");
            for (String gait : e.getValue().runAt() > 0 ? List.of("walk", "run") : List.of("walk")) {
                JsonObject a = anims.getAsJsonObject(prefix + gait);
                assertTrue(a != null, name + ": нет анимации " + gait);
                double sum = 0;
                int n = 0;
                if (SOLVED_LEGS.contains(name)) for (String leg : hips.keySet()) {
                    sum += groundSpeed(name + "." + gait, leg.substring(4), pivots, a.getAsJsonObject("bones"));
                    n++;
                }
                else for (var bone : a.getAsJsonObject("bones").entrySet()) {
                    if (!hips.containsKey(bone.getKey()) || !bone.getValue().getAsJsonObject().has("rotation")) continue;
                    double lo = 1e9, hi = -1e9;
                    for (var f : bone.getValue().getAsJsonObject().getAsJsonObject("rotation").entrySet()) {
                        double x = f.getValue().getAsJsonObject().getAsJsonArray("vector").get(0).getAsDouble();
                        lo = Math.min(lo, x);
                        hi = Math.max(hi, x);
                    }
                    sum += 4 * hips.get(bone.getKey()) * scales.getOrDefault(name, 1.0) * Math.sin(Math.toRadians((hi - lo) / 2)) / a.get("animation_length").getAsDouble();
                    n++;
                }
                double want = sum / n, have = gait.equals("run") ? e.getValue().run() : e.getValue().walk();
                assertEquals(want, have, want * 0.08, name + "." + gait + ": скорость шага");
            }
        }
    }

    /** Звери п. 4.160–4.161: ноги считает решатель, стопа едет по земле ровно — мерим её путь, а не размах бедра. */
    private static final Set<String> SOLVED_LEGS = Set.of("corrupted_beast", "moon_lynx", "frost_stag", "honey_bruin", "mossback", "mire_lurker");

    /** Скорость стопы, пока она на земле, блоков в секунду: бедро → голень → стопа (→ пальцы) по кадрам анимации; ниже земли стопа не уходит. */
    private static double groundSpeed(String what, String leg, Map<String, double[]> pivots, JsonObject bones) {
        List<String> chain = java.util.stream.Stream.of("leg_", "shin_", "paw_", "toe_").map(k -> k + leg).filter(pivots::containsKey).toList();
        double path = 0, time = 0, lastT = 0, lastY = 9, lastZ = 0;
        for (var key : bones.getAsJsonObject(chain.get(0)).getAsJsonObject("rotation").keySet().stream().sorted(java.util.Comparator.comparingDouble(Double::parseDouble)).toList()) {
            var shift = bones.getAsJsonObject(chain.get(0)).getAsJsonObject("position").getAsJsonObject(key).getAsJsonArray("vector");
            double y = pivots.get(chain.get(0))[0] + shift.get(1).getAsDouble(), z = pivots.get(chain.get(0))[1] + shift.get(2).getAsDouble(), turn = 0;
            for (int i = 0; i < chain.size(); i++) {
                double[] from = pivots.get(chain.get(i)), to = i + 1 < chain.size() ? pivots.get(chain.get(i + 1)) : new double[]{0, from[1]};
                turn += Math.toRadians(bones.getAsJsonObject(chain.get(i)).getAsJsonObject("rotation").getAsJsonObject(key).getAsJsonArray("vector").get(0).getAsDouble());
                double dy = to[0] - from[0], dz = to[1] - from[1];
                y += dy * Math.cos(turn) + dz * Math.sin(turn);
                z += dz * Math.cos(turn) - dy * Math.sin(turn);
            }
            assertTrue(y > -0.35, what + ": стопа " + leg + " под землёй на " + key + " с: " + y);
            double t = Double.parseDouble(key);
            if (y < 0.05 && lastY < 0.05) {
                path += z - lastZ;
                time += t - lastT;
            }
            lastT = t;
            lastY = y;
            lastZ = z;
        }
        assertTrue(time > 0.03, what + ": стопа " + leg + " не касается земли");
        return path / time / 16;
    }

    /** Темп шага: в границах, на пороге бега существо не сбивается с шага на бег и обратно. */
    @Test
    void gaitPaceAndGallopThreshold() {
        var g = arcanum.boss.BossAnims.GAITS.get("moon_lynx");
        assertEquals(1.0, arcanum.boss.BossAnims.pace(g, g.walk(), false, 1), 1e-9);
        assertEquals(1.0, arcanum.boss.BossAnims.pace(g, g.run(), true, 1), 1e-9);
        assertEquals(arcanum.boss.BossAnims.PACE_MIN, arcanum.boss.BossAnims.pace(g, 0.01, false, 1), 1e-9);
        assertEquals(arcanum.boss.BossAnims.PACE_MAX, arcanum.boss.BossAnims.pace(g, 50, false, 1), 1e-9);
        assertTrue(arcanum.boss.BossAnims.pace(g, 1.0, false, 0.55) > arcanum.boss.BossAnims.pace(g, 1.0, false, 1), "детёныш семенит");
        double edge = g.runAt() * 0.9;
        assertTrue(!arcanum.boss.BossAnims.gallops(g, edge, false), "ещё идёт");
        assertTrue(arcanum.boss.BossAnims.gallops(g, edge, true), "уже бежит — не сбивается");
        assertTrue(!arcanum.boss.BossAnims.gallops(arcanum.boss.BossAnims.GAITS.get("shardback"), 9, true), "друзник не бегает");
        for (var e : arcanum.boss.BossAnims.GAITS.entrySet()) { // у порога бега ни шаг, ни бег не упираются в предел темпа — ноги не скользят
            var k = e.getValue();
            if (k.runAt() <= 0) continue;
            assertTrue(k.runAt() / k.walk() <= arcanum.boss.BossAnims.PACE_MAX, e.getKey() + ": шаг не успевает до бега");
            assertTrue(k.runAt() * 0.75 / k.run() >= arcanum.boss.BossAnims.PACE_MIN, e.getKey() + ": бег слишком медленный у порога");
        }
    }

    /**
     * Големы (п. 4.113): в модели каждого тела лежат вещи всех восьми ядер, кости ладони, ядра и лица, а у материала есть
     * модель. Лишняя или пропавшая вещь в игре видна сразу у всех големов этого ядра.
     */
    @Test
    void golemBodiesCarryEveryKit() throws IOException {
        for (var material : arcanum.golem.GolemMaterial.values()) {
            String name = "golem_" + material.name().toLowerCase(java.util.Locale.ROOT);
            assertTrue(arcanum.boss.BossAnims.SPECS.containsKey(name), name + ": нет в BossAnims");
            Set<String> bones = new HashSet<>();
            int cubes = 0;
            for (JsonElement b : json(ASSETS.resolve("geo/entity/" + name + ".geo.json")).getAsJsonArray("minecraft:geometry").get(0)
                    .getAsJsonObject().getAsJsonArray("bones")) {
                bones.add(b.getAsJsonObject().get("name").getAsString());
                if (b.getAsJsonObject().has("cubes")) cubes += b.getAsJsonObject().getAsJsonArray("cubes").size();
            }
            for (var core : arcanum.golem.GolemCore.values()) assertTrue(bones.contains("kit_" + core.id), name + ": нет вещи ядра " + core.id);
            for (String bone : List.of("held", "tool", "core", "top", "pack", "cargo", "blink_r", "blink_l", "brow_r", "brow_l", "look_r", "look_l"))
                assertTrue(bones.contains(bone), name + ": нет кости " + bone);
            assertTrue(cubes < 1000, name + ": " + cubes + " кубов — на ферме из тридцати големов это тяжело");
        }
    }

    /**
     * Живые устройства (п. 4.53): fx/<модель>.json от GenArt — движущиеся детали, которые рисует DeviceFx. Тип —
     * mote, ring или spin, текстура есть, координаты около блока (у широких столов — до двух блоков).
     * Устройства, для которых DeviceFx ищет детали, свой файл имеют.
     */
    @Test
    void deviceFxFilesAreValid() throws IOException {
        for (String model : new String[]{"crucible", "altar_pedestal", "ritual_matrix", "focus_forge", "filter_column",
                "research_table", "runic_workbench", "ether_lamp", "distiller", "aural_stand", "purity_ward", "absorber_totem"}) {
            assertTrue(Files.exists(ASSETS.resolve("fx/" + model + ".json")), "нет fx/" + model + ".json");
        }
        List<Path> files;
        try (Stream<Path> all = Files.list(ASSETS.resolve("fx"))) {
            files = all.filter(f -> f.toString().endsWith(".json")).sorted().toList();
        }
        for (Path p : files) {
            String model = p.getFileName().toString().replace(".json", "");
            var fx = json(p).getAsJsonArray("fx");
            assertTrue(fx.size() > 0, model + ": пусто");
            for (JsonElement el : fx) {
                JsonObject o = el.getAsJsonObject();
                String kind = o.get("kind").getAsString();
                assertTrue(Set.of("mote", "ring", "spin", "gem").contains(kind), model + ": тип " + kind);
                String sprite = o.get("sprite").getAsString();
                assertTrue(sprite.startsWith("arcanum:block/"), model + ": " + sprite);
                assertTrue(Files.exists(ASSETS.resolve("textures/" + sprite.substring("arcanum:".length()) + ".png")), model + ": нет " + sprite);
                for (String key : new String[]{"from", "to"}) {
                    if (!o.has(key)) continue;
                    for (JsonElement v : o.getAsJsonArray(key)) {
                        double d = v.getAsDouble();
                        assertTrue(d >= -8 && d <= 34, model + ": координата " + d);
                    }
                }
            }
        }
    }

    /**
     * Оружие, инструменты и броня на GeckoLib (п. 4.51): модель, петля idle с костями из модели, у костей —
     * существующие родители, текстура и _glow; у брони — все кости, которые GeckoLib сопоставляет с позой игрока,
     * и ветви chest_plate и belt; у оружия модель предмета — 3D (builtin/entity) везде, кроме инвентаря.
     */
    @Test
    void gearGeoModelsMatchAnimations() throws IOException {
        // предмет с объёмной моделью, которого нет в списке, в руке просто не рисуется (так пропал Скипетр Роя, п. 4.125)
        String drawn = Files.readString(Path.of("src/main/java/arcanum/client/GearRenderers.java"));
        drawn = drawn.substring(drawn.indexOf("TOOLS = List.of("));
        drawn = drawn.substring(0, drawn.indexOf(";")).replace("Reg.VOID_", "Reg.VOID_MATTER_") + " Reg.PRISMATITE_BOW,";
        try (Stream<Path> models = Files.list(Path.of("src/main/resources/assets/arcanum/geo/item"))) {
            for (Path m : (Iterable<Path>) models::iterator) {
                String id = m.getFileName().toString().replace(".geo.json", "").toUpperCase(java.util.Locale.ROOT);
                assertTrue(drawn.matches("(?s).*Reg\\." + id + "[,)].*"), id + " нет в GearRenderers.TOOLS — в руке его не видно");
            }
        }
        List<String> tools = new ArrayList<>();
        for (String set : new String[]{"ether_steel", "void_matter", "starsilver"})
            for (String kind : new String[]{"sword", "pickaxe", "axe", "shovel"}) tools.add(set + "_" + kind);
        Map<String, String> all = new TreeMap<>();
        for (String t : tools) all.put(t, "item");
        for (String w : ORE_WEAPONS.keySet()) all.put(w, "item"); // п. 4.111
        for (String w : BOSS_TROPHIES.keySet()) all.put(w, "item"); // п. 4.112
        all.put("ether_steel_armor", "armor");
        all.put("void_armor", "armor");
        all.put("starsilver_armor", "armor");
        // п. 4.110: полные комплекты и трофеи-одиночки (у трофея своя часть, прочие кости пустые)
        Set<String> trophies = Set.of("frost_antler_helm", "lynx_hood", "bruin_mantle");
        for (String a : List.of("arcanist_armor", "ash_armor")) all.put(a, "armor");
        for (String a : trophies) all.put(a, "armor");
        for (var e : all.entrySet()) {
            String name = e.getKey(), kind = e.getValue();
            JsonObject geometry = json(ASSETS.resolve("geo/" + kind + "/" + name + ".geo.json"))
                    .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
            Set<String> bones = new HashSet<>();
            for (JsonElement b : geometry.getAsJsonArray("bones")) bones.add(b.getAsJsonObject().get("name").getAsString());
            for (JsonElement b : geometry.getAsJsonArray("bones")) {
                JsonObject bone = b.getAsJsonObject();
                if (bone.has("parent")) assertTrue(bones.contains(bone.get("parent").getAsString()),
                        name + ": у кости " + bone.get("name").getAsString() + " нет родителя");
            }
            JsonObject anims = json(ASSETS.resolve("animations/" + kind + "/" + name + ".animation.json")).getAsJsonObject("animations");
            JsonObject idle = anims.getAsJsonObject("animation." + name + ".idle");
            assertNotNull(idle, name + ": нет петли idle");
            for (String bone : idle.getAsJsonObject("bones").keySet()) assertTrue(bones.contains(bone), name + ": нет кости " + bone);
            // у капюшона рыси светящихся деталей нет — и слоя свечения тоже (ArmorRenderer.hasGlow)
            for (String suffix : name.equals("lynx_hood") ? new String[]{""} : new String[]{"", "_glow"})
                assertTrue(Files.exists(ASSETS.resolve("textures/geo/" + name + suffix + ".png")), name + ": нет текстуры " + suffix);
            if (kind.equals("armor")) {
                for (String b : new String[]{"armorHead", "armorBody", "armorRightArm", "armorLeftArm", "armorRightLeg",
                        "armorLeftLeg", "armorRightBoot", "armorLeftBoot", "chest_plate", "belt"})
                    assertTrue(bones.contains(b), name + ": нет кости " + b);
                // п. 4.59: на ходу — своя петля (GearAnims.registerArmor), кости — из этой же модели
                JsonObject walk = anims.getAsJsonObject("animation." + name + ".walk");
                assertNotNull(walk, name + ": нет петли walk");
                for (String bone : walk.getAsJsonObject("bones").keySet()) assertTrue(bones.contains(bone), name + ": walk — нет кости " + bone);
                int min = trophies.contains(name) ? 12 : 24;
                assertTrue(bones.size() >= min, name + ": костей " + bones.size() + " — броня должна быть подробной");
                int cubes = 0;
                for (JsonElement b : geometry.getAsJsonArray("bones"))
                    if (b.getAsJsonObject().has("cubes")) cubes += b.getAsJsonObject().getAsJsonArray("cubes").size();
                assertTrue(cubes >= 60, name + ": кубов " + cubes + " — броня должна быть объёмной");
            } else {
                JsonObject model = json(ASSETS.resolve("models/item/" + name + ".json"));
                assertEquals("neoforge:separate_transforms", model.get("loader").getAsString(), name);
                assertEquals("minecraft:builtin/entity", model.getAsJsonObject("base").get("parent").getAsString(), name);
                String sprite = model.getAsJsonObject("perspectives").getAsJsonObject("gui").getAsJsonObject("textures")
                        .get("layer0").getAsString();
                assertTrue(Files.exists(ASSETS.resolve("textures/" + sprite.substring("arcanum:".length()) + ".png")), name + ": нет значка");
            }
        }
    }

    /**
     * Элементы моделей мода (блоки и предметы) такие, какие игра принимает: поворот только 0, ±22.5, ±45 и границы
     * −16…32. Ошибка здесь не ломает сборку, а молча даёт куб «нет модели» в игре (п. 4.42: так было с книгой на столе).
     */
    @Test
    void modelElementsAreValid() throws IOException {
        int checked = 0;
        for (String dir : new String[]{"models/block", "models/item"}) {
            try (Stream<Path> files = Files.list(ASSETS.resolve(dir))) {
                for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                    JsonObject model = json(p);
                    if (!model.has("elements")) continue;
                    for (JsonElement el : model.getAsJsonArray("elements")) {
                        JsonObject e = el.getAsJsonObject();
                        for (String key : new String[]{"from", "to"}) {
                            for (JsonElement v : e.getAsJsonArray(key)) {
                                double d = v.getAsDouble();
                                assertTrue(d >= -16 && d <= 32, p.getFileName() + ": " + key + " за границами −16…32: " + d);
                            }
                        }
                        int faces = e.getAsJsonObject("faces").size();
                        assertTrue(faces >= 1 && faces <= 6, p.getFileName() + ": у элемента " + faces + " граней (нужно 1…6)");
                        if (e.has("rotation")) {
                            double a = e.getAsJsonObject("rotation").get("angle").getAsDouble();
                            assertTrue(a == 0 || Math.abs(a) == 22.5 || Math.abs(a) == 45, p.getFileName() + ": недопустимый поворот " + a);
                        }
                        checked++;
                    }
                }
            }
        }
        assertTrue(checked > 5, "проверено подозрительно мало элементов: " + checked); // многие модели теперь OBJ (п. 4.44)
    }

    /** sounds.json ссылается только на существующие .ogg, у субтитров есть перевод (звуки — из tools/GenSounds.py). */
    @Test
    void soundsExist() throws IOException {
        JsonObject sounds = json(ASSETS.resolve("sounds.json"));
        JsonObject ru = json(ASSETS.resolve("lang/ru_ru.json"));
        assertTrue(sounds.size() >= 3, "ожидались звуки мода");
        sounds.entrySet().forEach(e -> {
            JsonObject ev = e.getValue().getAsJsonObject();
            if (ev.has("subtitle")) assertTrue(ru.has(ev.get("subtitle").getAsString()), e.getKey() + " → нет перевода субтитра");
            for (JsonElement s : ev.getAsJsonArray("sounds")) {
                String name = s.isJsonPrimitive() ? s.getAsString() : s.getAsJsonObject().get("name").getAsString();
                Path ogg = ASSETS.resolve("sounds/" + name.substring(name.indexOf(':') + 1) + ".ogg");
                assertTrue(Files.exists(ogg), e.getKey() + " → нет файла " + ogg);
            }
        });
    }

    /** Каждый звук, который код берёт через {@code sfx("…")}, объявлен в Reg и есть в sounds.json (иначе — исключение в игре). */
    @Test
    void usedSoundsAreDeclared() throws IOException {
        JsonObject sounds = json(ASSETS.resolve("sounds.json"));
        String reg = Files.readString(Path.of("src/main/java/arcanum/core/Reg.java"), StandardCharsets.UTF_8);
        var call = java.util.regex.Pattern.compile("sfx\\(\"([a-z0-9_.]+)\"\\)");
        Set<String> used = new HashSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                var m = call.matcher(Files.readString(f, StandardCharsets.UTF_8));
                while (m.find()) used.add(m.group(1));
            }
        }
        assertTrue(used.contains("fx.slam") && used.contains("ui.click"), "не найдены вызовы звуков отклика мира: " + used);
        for (String name : used) {
            assertTrue(sounds.has(name), "sounds.json: нет звука " + name);
            assertTrue(reg.contains("\"" + name + "\""), "Reg: звук " + name + " не зарегистрирован");
        }
    }

    /** Удары (п. 4.130): у каждого стиля оружия есть все рисунки, а у каждого оружия — стиль. */
    @Test
    void strikeArtCoversEveryStyle() throws IOException {
        for (var style : arcanum.core.WeaponStyle.values()) {
            for (String[] kind : new String[][]{{"slash", "3", "64", "16"}, {"pierce", "2", "64", "16"}, {"burst", "6", "32", "32"}, {"chip", "3", "8", "8"}}) {
                if (style == arcanum.core.WeaponStyle.PRISM && (kind[0].equals("slash") || kind[0].equals("pierce"))) continue; // лук не рубит
                for (int i = 0; i < Integer.parseInt(kind[1]); i++) {
                    Path png = ASSETS.resolve("textures/particle/strike/" + kind[0] + "_" + style.id() + "_" + i + ".png");
                    assertTrue(Files.exists(png), "нет рисунка " + png);
                    var img = javax.imageio.ImageIO.read(png.toFile());
                    assertEquals(kind[2] + "x" + kind[3], img.getWidth() + "x" + img.getHeight(), png.getFileName().toString());
                }
            }
            for (int flags = 0; flags < 8; flags++) {
                int packed = style.pack((flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0);
                assertEquals(style, arcanum.core.WeaponStyle.unpack(packed));
                assertEquals((flags & 2) != 0, (packed & arcanum.core.WeaponStyle.HEAVY) != 0);
            }
        }
        try (Stream<Path> files = Files.list(ASSETS.resolve("geo/item"))) {
            for (Path f : files.toList()) {
                String name = f.getFileName().toString().replace(".geo.json", "");
                if (Files.readString(f).contains("_px\"")) assertTrue(arcanum.core.WeaponStyle.of(name) != null, name + ": нет стиля удара");
            }
        }
        assertEquals(arcanum.core.WeaponStyle.VOID, arcanum.core.WeaponStyle.of("void_matter_sword"));
        assertEquals(null, arcanum.core.WeaponStyle.of("iron_sword"));
    }

    /** У каждой печати есть стихия, у стихии и у каждого мультика — все кадры, и они не пустые (п. 4.131). */
    @Test
    void sigilArtCoversEverySigil() throws IOException {
        var names = new java.util.TreeSet<String>();
        List<String> sigils;
        try (Stream<Path> files = Files.list(ASSETS.resolve("models/item"))) { // сам список печатей — класс игры, тут его нет
            sigils = files.map(f -> f.getFileName().toString()).filter(n -> n.startsWith("sigil_") && !n.equals("sigil_table.json"))
                    .map(n -> n.substring(6, n.length() - 5)).toList();
        }
        assertEquals(23, sigils.size());
        for (String sigil : sigils) {
            var el = arcanum.core.SigilArt.of(sigil);
            assertTrue(el != null, sigil + ": нет стихии");
            for (int i = 0; i < arcanum.core.SigilArt.POPS; i++) names.add("pop_" + el.id() + "_" + i);
            for (int i = 0; i < arcanum.core.SigilArt.FLOWS; i++) names.add("flow_" + el.id() + "_" + i);
            for (int i = 0; i < arcanum.core.SigilArt.BITS; i++) names.add("bit_" + el.id() + "_" + i);
        }
        assertEquals(null, arcanum.core.SigilArt.of("no_such_sigil"));
        arcanum.core.SigilArt.MARKS.forEach((name, n) -> {
            for (int i = 0; i < n; i++) names.add("mark_" + name + "_" + i);
        });
        arcanum.core.SigilArt.FLIPS.forEach((name, n) -> {
            for (int i = 0; i < n; i++) names.add(name + "_" + i);
        });
        for (String name : names) {
            Path png = ASSETS.resolve("textures/particle/sigil/" + name + ".png");
            assertTrue(Files.exists(png), "нет рисунка " + png);
            var img = javax.imageio.ImageIO.read(png.toFile());
            boolean any = false;
            for (int y = 0; y < img.getHeight() && !any; y++) for (int x = 0; x < img.getWidth() && !any; x++) any = img.getRGB(x, y) >>> 24 > 40;
            assertTrue(any, name + ": пустой рисунок");
        }
    }

    /** Описания частиц (particles/*.json) ссылаются только на существующие кадры textures/particle (п. 4.55). */
    @Test
    void particleDescriptionsPointToSprites() throws IOException {
        int frames = 0;
        try (Stream<Path> files = Files.list(ASSETS.resolve("particles"))) {
            for (Path f : files.toList()) {
                for (JsonElement t : json(f).getAsJsonArray("textures")) {
                    String id = t.getAsString();
                    Path png = ASSETS.resolve("textures/particle/" + id.substring(id.indexOf(':') + 1) + ".png");
                    assertTrue(Files.exists(png), f.getFileName() + " → нет кадра " + png);
                    frames++;
                }
            }
        }
        for (String fx : List.of("spark", "glyph", "ring", "puff"))
            assertTrue(Files.exists(ASSETS.resolve("particles/" + fx + ".json")), "нет частицы отклика мира " + fx);
        assertTrue(frames >= 28, "кадров частиц подозрительно мало: " + frames);
    }

    private static Path modelFile(String arcanumId) {
        return ASSETS.resolve("models/" + arcanumId.substring("arcanum:".length()) + ".json");
    }

    private static void collect(JsonElement el, String key, List<String> out) {
        if (el.isJsonObject()) {
            for (var e : el.getAsJsonObject().entrySet()) {
                if (e.getKey().equals(key) && e.getValue().isJsonPrimitive()) out.add(e.getValue().getAsString());
                else collect(e.getValue(), key, out);
            }
        } else if (el.isJsonArray()) {
            el.getAsJsonArray().forEach(x -> collect(x, key, out));
        }
    }
}
