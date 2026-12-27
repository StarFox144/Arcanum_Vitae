package arcanum.research;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Запись журнала (формат — приложение А.2 плана).
 * Тексты лежат в lang-файлах: research.&lt;ns&gt;.&lt;путь через точки&gt; — заголовок,
 * ...desc — вступление, journal.&lt;ns&gt;.&lt;страница через точки&gt; — страницы стадий.
 */
public record ResearchEntry(ResourceLocation id, ResourceLocation tab, int x, int y, ResourceLocation icon,
                            List<ResourceLocation> parents, boolean hidden, List<Stage> stages,
                            Map<String, Integer> rewardPoints) {

    public record Stage(List<Requirement> requirements, List<Page> pages) {}

    /**
     * Страница стадии (раздел 5.5 плана). В JSON: строка "ns:путь" — текст из lang-файла;
     * {"recipe": "ns:id"} — один рецепт (верстак, печь, тигель); {"recipes": "ns:запись"} — все рецепты
     * тигля, привязанные к записи (например, 42 кристалла одной таблицей); {"entity": "ns:id"} — страница бестиария:
     * живая модель существа и его характеристики (п. 4.43); {"build": "ns:id"} — из каких блоков складывают машину (п. 4.136).
     */
    public record Page(PageType type, ResourceLocation id) {}

    public enum PageType { TEXT, RECIPE, RECIPES, ENTITY, BUILD }

    /**
     * Требование стадии. Типы:
     * points (category, kind, amount) — очки, расходуются;
     * scan (target: id предмета/блока, #тег предметов или entity:id);
     * scan_count (amount) — всего изучено объектов;
     * essence (target) — эссенция постигнута;
     * essence_count (amount, tier) — постигнуто эссенций уровня не ниже tier;
     * item (target, amount, consume) — предмет в инвентаре;
     * craft (target) — предмет хотя бы раз создан; «#тег» — любой предмет тега;
     * warp (amount, kind) — Помутнение не меньше amount; kind — temporary, sticky или permanent, без него — общее.
     * weave (anchors, radius) — решить Плетение на Столе исследователя (раздел 6); target = «запись#стадия»,
     * kind = «радиус;якорь,якорь…». С конфигом research.skipWeave — оплата Теорией: 1 за якорь, но не меньше 2.
     */
    public record Requirement(String type, String target, String kind, int amount, boolean consume) {}

    /** Плетение из требования weave: ключ «запись#стадия», радиус поля и якоря. */
    public record WeaveSpec(String key, ResourceLocation entry, int stage, int radius, List<ResourceLocation> anchors) {
        public static WeaveSpec of(Requirement r) {
            int hash = r.target().lastIndexOf('#');
            ResourceLocation entry = ResourceLocation.parse(r.target().substring(0, hash));
            int stage = Integer.parseInt(r.target().substring(hash + 1));
            String[] parts = r.kind().split(";", 2);
            List<ResourceLocation> anchors = new ArrayList<>();
            for (String a : parts[1].split(",")) if (!a.isBlank()) anchors.add(ResourceLocation.parse(a));
            return new WeaveSpec(r.target(), entry, stage, Integer.parseInt(parts[0]), List.copyOf(anchors));
        }
    }

    /** Плетение текущей стадии записи (первое требование weave) или null. */
    @javax.annotation.Nullable
    public WeaveSpec weave(int stage) {
        if (stage < 0 || stage >= stages.size()) return null;
        for (Requirement r : stages.get(stage).requirements()) if (r.type().equals("weave")) return WeaveSpec.of(r);
        return null;
    }

    private static boolean skipWeave() {
        try {
            return arcanum.core.Config.SKIP_WEAVE.get();
        } catch (IllegalStateException e) {
            return false; // конфиг ещё не загружен
        }
    }

    public String titleKey() {
        return "research." + id.getNamespace() + "." + id.getPath().replace('/', '.');
    }

    public String descKey() {
        return titleKey() + ".desc";
    }

    public static String pageKey(ResourceLocation page) {
        return "journal." + page.getNamespace() + "." + page.getPath().replace('/', '.');
    }

    public static ResearchEntry parse(ResourceLocation id, JsonObject obj) {
        ResourceLocation tab = ResourceLocation.parse(GsonHelper.getAsString(obj, "tab"));
        JsonArray pos = GsonHelper.getAsJsonArray(obj, "position");
        ResourceLocation icon = ResourceLocation.parse(GsonHelper.getAsString(GsonHelper.getAsJsonObject(obj, "icon"), "item"));
        List<ResourceLocation> parents = new ArrayList<>();
        for (JsonElement el : GsonHelper.getAsJsonArray(obj, "parents", new JsonArray())) {
            parents.add(ResourceLocation.parse(el.getAsString()));
        }
        List<Stage> stages = new ArrayList<>();
        for (JsonElement el : GsonHelper.getAsJsonArray(obj, "stages", new JsonArray())) {
            JsonObject st = el.getAsJsonObject();
            List<Requirement> reqs = new ArrayList<>();
            for (JsonElement r : GsonHelper.getAsJsonArray(st, "requirements", new JsonArray())) {
                reqs.add(parseRequirement(r.getAsJsonObject(), tab, id, stages.size()));
            }
            List<Page> pages = new ArrayList<>();
            for (JsonElement p : GsonHelper.getAsJsonArray(st, "pages", new JsonArray())) {
                pages.add(parsePage(p));
            }
            stages.add(new Stage(List.copyOf(reqs), List.copyOf(pages)));
        }
        Map<String, Integer> rewards = new LinkedHashMap<>();
        if (obj.has("rewards")) {
            JsonObject points = GsonHelper.getAsJsonObject(GsonHelper.getAsJsonObject(obj, "rewards"), "points", new JsonObject());
            for (var cat : points.entrySet()) {
                for (var kind : cat.getValue().getAsJsonObject().entrySet()) {
                    rewards.put(PlayerKnowledge.pointsKey(ResourceLocation.parse(cat.getKey()), kind.getKey()),
                            kind.getValue().getAsInt());
                }
            }
        }
        return new ResearchEntry(id, tab, pos.get(0).getAsInt(), pos.get(1).getAsInt(), icon, List.copyOf(parents),
                GsonHelper.getAsBoolean(obj, "hidden", false), List.copyOf(stages), rewards);
    }

    private static Page parsePage(JsonElement p) {
        if (p.isJsonPrimitive()) return new Page(PageType.TEXT, ResourceLocation.parse(p.getAsString()));
        JsonObject o = p.getAsJsonObject();
        if (o.has("recipe")) return new Page(PageType.RECIPE, ResourceLocation.parse(GsonHelper.getAsString(o, "recipe")));
        if (o.has("recipes")) return new Page(PageType.RECIPES, ResourceLocation.parse(GsonHelper.getAsString(o, "recipes")));
        if (o.has("entity")) return new Page(PageType.ENTITY, ResourceLocation.parse(GsonHelper.getAsString(o, "entity")));
        if (o.has("build")) return new Page(PageType.BUILD, ResourceLocation.parse(GsonHelper.getAsString(o, "build")));
        if (o.has("text")) return new Page(PageType.TEXT, ResourceLocation.parse(GsonHelper.getAsString(o, "text")));
        throw new IllegalArgumentException("неизвестный тип страницы: " + o);
    }

    private static Requirement parseRequirement(JsonObject r, ResourceLocation tab, ResourceLocation id, int stage) {
        String type = GsonHelper.getAsString(r, "type");
        if (type.equals("weave")) {
            JsonArray anchors = GsonHelper.getAsJsonArray(r, "anchors", new JsonArray());
            if (skipWeave()) return new Requirement("points", tab.toString(), PlayerKnowledge.THEORY, Math.max(2, anchors.size()), true);
            List<String> ids = new ArrayList<>();
            for (JsonElement a : anchors) ids.add(ResourceLocation.parse(a.getAsString()).toString());
            int radius = Math.max(3, Math.min(5, GsonHelper.getAsInt(r, "radius", 3)));
            return new Requirement("weave", id + "#" + stage, radius + ";" + String.join(",", ids), 1, false);
        }
        String target = switch (type) {
            case "points" -> GsonHelper.getAsString(r, "category", tab.toString());
            // Помутнение в диапазоне (14.3): верхняя граница — в target, пусто — без неё.
            case "warp" -> r.has("max") ? String.valueOf(GsonHelper.getAsInt(r, "max")) : "";
            case "essence" -> GsonHelper.getAsString(r, "essence", GsonHelper.getAsString(r, "target", ""));
            case "item", "craft" -> GsonHelper.getAsString(r, "item", GsonHelper.getAsString(r, "target", ""));
            default -> GsonHelper.getAsString(r, "target", "");
        };
        String kind = switch (type) {
            case "essence_count" -> String.valueOf(GsonHelper.getAsInt(r, "tier", 2));
            default -> GsonHelper.getAsString(r, "kind", PlayerKnowledge.OBSERVATION);
        };
        int amount = GsonHelper.getAsInt(r, "amount", GsonHelper.getAsInt(r, "count", 1));
        return new Requirement(type, target, kind, amount, GsonHelper.getAsBoolean(r, "consume", type.equals("points")));
    }
}
