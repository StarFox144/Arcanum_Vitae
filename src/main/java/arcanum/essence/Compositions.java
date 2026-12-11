package arcanum.essence;

import arcanum.ArcanumMod;
import arcanum.core.Config;
import arcanum.essence.logic.AutoCalc;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Составы предметов и мобов (раздел 3.5 плана).
 * Ручные назначения: data/&lt;ns&gt;/arcanum/essences/items|entities/*.json — один объект
 * {"target", "essences", "priority"} либо {"entries": [ ... ]} с несколькими такими объектами.
 * Всё, чему состав не назначен, выводится из рецептов (AutoCalc), включая кузнечные.
 * Тег-бонусы: data/&lt;ns&gt;/arcanum/essences/bonuses/*.json в том же формате прибавляются
 * к рассчитанному составу (ручные назначения бонусом не меняются).
 */
public final class Compositions extends SimpleJsonResourceReloadListener {
    public static final Compositions INSTANCE = new Compositions();

    /** Клиентская копия таблицы, приходит пакетом SyncCompositions. */
    private static volatile Map<Item, EssenceList> clientItems = Map.of();

    private record Raw(String target, Map<ResourceLocation, Integer> essences, int priority) {}

    private List<Raw> rawItems = List.of();
    private List<Raw> rawEntities = List.of();
    private List<Raw> rawBonuses = List.of();
    private Map<Item, EssenceList> items; // null — нужно пересчитать
    private Map<EntityType<?>, EssenceList> entities;
    private int manualCount;

    private Compositions() {
        super(new Gson(), "arcanum/essences");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        List<Raw> newItems = new ArrayList<>();
        List<Raw> newEntities = new ArrayList<>();
        List<Raw> newBonuses = new ArrayList<>();
        for (var e : files.entrySet()) {
            String path = e.getKey().getPath();
            List<Raw> into = path.startsWith("entities/") ? newEntities : path.startsWith("items/") ? newItems
                    : path.startsWith("bonuses/") ? newBonuses : null;
            if (into == null) {
                ArcanumMod.LOG.warn("Состав {} лежит вне папок items/, entities/ и bonuses/ — пропущен", e.getKey());
                continue;
            }
            try {
                JsonObject obj = GsonHelper.convertToJsonObject(e.getValue(), "composition");
                if (obj.has("entries")) {
                    for (JsonElement el : GsonHelper.getAsJsonArray(obj, "entries")) into.add(parse(el.getAsJsonObject()));
                } else {
                    into.add(parse(obj));
                }
            } catch (RuntimeException ex) {
                ArcanumMod.LOG.error("Не удалось прочитать состав {}: {}", e.getKey(), ex.getMessage());
            }
        }
        synchronized (this) {
            rawItems = newItems;
            rawEntities = newEntities;
            rawBonuses = newBonuses;
            items = null;
            entities = null;
        }
    }

    private static Raw parse(JsonObject obj) {
        Map<ResourceLocation, Integer> essences = new HashMap<>();
        for (var en : GsonHelper.getAsJsonObject(obj, "essences").entrySet()) {
            int amount = en.getValue().getAsInt();
            if (amount > 0) essences.put(ResourceLocation.parse(en.getKey()), amount);
        }
        return new Raw(GsonHelper.getAsString(obj, "target"), essences, GsonHelper.getAsInt(obj, "priority", 0));
    }

    // ---------- Доступ ----------

    public static EssenceList get(Level level, ItemStack stack) {
        return stack.isEmpty() ? EssenceList.EMPTY : get(level, stack.getItem());
    }

    public static EssenceList get(Level level, Item item) {
        if (level.isClientSide) return clientItems.getOrDefault(item, EssenceList.EMPTY);
        MinecraftServer server = level.getServer();
        return server == null ? EssenceList.EMPTY : INSTANCE.items(server).getOrDefault(item, EssenceList.EMPTY);
    }

    public static EssenceList get(Level level, EntityType<?> type) {
        MinecraftServer server = level.getServer();
        if (server == null) server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? EssenceList.EMPTY : INSTANCE.entities(server).getOrDefault(type, EssenceList.EMPTY);
    }

    public static void setClientItems(Map<Item, EssenceList> map) {
        clientItems = Map.copyOf(map);
    }

    public synchronized Map<Item, EssenceList> items(MinecraftServer server) {
        if (items == null) build(server);
        return items;
    }

    public synchronized Map<EntityType<?>, EssenceList> entities(MinecraftServer server) {
        if (entities == null) build(server);
        return entities;
    }

    public synchronized int manualCount() {
        return manualCount;
    }

    // ---------- Построение таблицы ----------

    private void build(MinecraftServer server) {
        long start = System.nanoTime();
        Set<ResourceLocation> validEssences = Essences.registry(server.registryAccess())
                .map(r -> r.keySet()).orElse(Set.of());

        Map<Item, Map<String, Integer>> manual = new HashMap<>();
        // Сначала теги (по возрастанию приоритета — старший приоритет перезаписывает младший),
        // затем конкретные предметы: назначение на предмет всегда сильнее назначения на тег.
        List<Raw> sorted = new ArrayList<>(rawItems);
        sorted.sort(Comparator.comparingInt(Raw::priority));
        for (Raw raw : sorted) {
            if (!raw.target().startsWith("#")) continue;
            Map<String, Integer> comp = toStrings(raw, validEssences);
            TagKey<Item> tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(raw.target().substring(1)));
            for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) manual.put(h.value(), comp);
        }
        for (Raw raw : sorted) {
            if (raw.target().startsWith("#")) continue;
            ResourceLocation id = ResourceLocation.tryParse(raw.target());
            if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
                ArcanumMod.LOG.warn("Состав назначен несуществующему предмету {}", raw.target());
                continue;
            }
            manual.put(BuiltInRegistries.ITEM.get(id), toStrings(raw, validEssences));
        }
        manualCount = manual.size();

        List<AutoCalc.Rec<Item>> recs = new ArrayList<>();
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            Recipe<?> recipe = holder.value();
            List<Ingredient> slots;
            if (recipe instanceof SmithingTransformRecipe smithing) {
                // У кузнечных рецептов getIngredients() пуст (PLAN v1.1, п. 3.2): шаблон, основа и добавка
                // читаются напрямую — поля открыты через META-INF/accesstransformer.cfg. Шаблон расходуется.
                slots = List.of(smithing.template, smithing.base, smithing.addition);
            } else if (isCountedType(recipe.getType())) {
                slots = recipe.getIngredients();
            } else {
                continue;
            }
            ItemStack result;
            try {
                result = recipe.getResultItem(server.registryAccess());
            } catch (RuntimeException ex) {
                continue;
            }
            if (result.isEmpty()) continue;
            List<List<Item>> ingredients = new ArrayList<>();
            for (Ingredient ing : slots) {
                if (ing.isEmpty()) continue;
                List<Item> options = new ArrayList<>();
                for (ItemStack s : ing.getItems()) if (!s.isEmpty()) options.add(s.getItem());
                ingredients.add(options);
            }
            if (!ingredients.isEmpty()) recs.add(new AutoCalc.Rec<>(result.getItem(), result.getCount(), ingredients));
        }

        AutoCalc.Params params = new AutoCalc.Params(Config.AUTOCALC_LOSS.get(), 6, 64, 16, 8);
        Map<Item, Map<String, Integer>> auto = AutoCalc.compute(manual, recs,
                item -> item.hasCraftingRemainingItem() ? item.getCraftingRemainingItem() : null, params);

        Map<Item, Map<String, Integer>> bonuses = collectBonuses(validEssences);
        Map<Item, Map<String, Integer>> computed = new HashMap<>(auto);
        bonuses.forEach((item, bonus) -> {
            if (manual.containsKey(item)) return; // ручной состав — окончательный
            computed.put(item, AutoCalc.applyBonus(computed.getOrDefault(item, Map.of()), bonus, params));
        });

        Map<Item, EssenceList> out = new HashMap<>();
        manual.forEach((k, v) -> { if (!v.isEmpty()) out.put(k, toList(v)); });
        computed.forEach((k, v) -> { if (!v.isEmpty()) out.put(k, toList(v)); });
        items = Map.copyOf(out);

        Map<EntityType<?>, EssenceList> ents = new HashMap<>();
        for (Raw raw : rawEntities) {
            ResourceLocation id = ResourceLocation.tryParse(raw.target());
            if (id == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
                ArcanumMod.LOG.warn("Состав назначен несуществующему мобу {}", raw.target());
                continue;
            }
            ents.put(BuiltInRegistries.ENTITY_TYPE.get(id), toList(toStrings(raw, validEssences)));
        }
        entities = Map.copyOf(ents);

        ArcanumMod.LOG.info("Arcanum: составы предметов — {} вручную, {} рассчитано по рецептам, {} с тег-бонусом, {} мобов ({} мс)",
                manualCount, auto.size(), bonuses.size(), ents.size(), (System.nanoTime() - start) / 1_000_000);
    }

    /** Бонусы с нескольких тегов одного предмета складываются (топор — и инструмент, и оружие). */
    private Map<Item, Map<String, Integer>> collectBonuses(Set<ResourceLocation> validEssences) {
        Map<Item, Map<String, Integer>> out = new HashMap<>();
        for (Raw raw : rawBonuses) {
            Map<String, Integer> comp = toStrings(raw, validEssences);
            List<Item> targets = new ArrayList<>();
            if (raw.target().startsWith("#")) {
                TagKey<Item> tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(raw.target().substring(1)));
                for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) targets.add(h.value());
            } else {
                ResourceLocation id = ResourceLocation.tryParse(raw.target());
                if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
                    ArcanumMod.LOG.warn("Тег-бонус назначен несуществующему предмету {}", raw.target());
                    continue;
                }
                targets.add(BuiltInRegistries.ITEM.get(id));
            }
            for (Item item : targets) {
                Map<String, Integer> acc = out.computeIfAbsent(item, k -> new HashMap<>());
                comp.forEach((k, v) -> acc.merge(k, v, Integer::sum));
            }
        }
        return out;
    }

    private static boolean isCountedType(RecipeType<?> type) {
        return type == RecipeType.CRAFTING || type == RecipeType.SMELTING || type == RecipeType.BLASTING
                || type == RecipeType.SMOKING || type == RecipeType.CAMPFIRE_COOKING || type == RecipeType.STONECUTTING;
    }

    private static Map<String, Integer> toStrings(Raw raw, Set<ResourceLocation> valid) {
        Map<String, Integer> m = new HashMap<>();
        raw.essences().forEach((k, v) -> {
            if (valid.contains(k)) m.put(k.toString(), v);
            else ArcanumMod.LOG.warn("Состав {} ссылается на неизвестную эссенцию {}", raw.target(), k);
        });
        return m;
    }

    private static EssenceList toList(Map<String, Integer> m) {
        Map<ResourceLocation, Integer> out = new HashMap<>();
        m.forEach((k, v) -> out.put(ResourceLocation.parse(k), v));
        return new EssenceList(out);
    }
}
