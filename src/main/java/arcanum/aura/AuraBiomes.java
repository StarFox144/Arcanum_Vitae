package arcanum.aura;

import arcanum.ArcanumMod;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * База ауры по биомам (раздел 7.1 плана): data/&lt;ns&gt;/arcanum/aura_biomes/*.json,
 * {"entries": [{"target": "#minecraft:is_jungle" | "minecraft:desert", "base": 250, "priority": 5}]}.
 * Побеждает подходящая запись с наибольшим приоритетом; при равенстве — точный id биома сильнее тега.
 * Биому без записи достаётся {@link #DEFAULT_BASE}.
 */
public final class AuraBiomes extends SimpleJsonResourceReloadListener {
    public static final AuraBiomes INSTANCE = new AuraBiomes();
    public static final double DEFAULT_BASE = 150;

    private record Entry(String target, double base, int priority) {}

    private volatile List<Entry> entries = List.of();

    private AuraBiomes() {
        super(new Gson(), "arcanum/aura_biomes");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        List<Entry> list = new ArrayList<>();
        for (var e : files.entrySet()) {
            try {
                JsonObject obj = GsonHelper.convertToJsonObject(e.getValue(), "aura_biomes");
                for (JsonElement el : GsonHelper.getAsJsonArray(obj, "entries")) {
                    JsonObject en = el.getAsJsonObject();
                    list.add(new Entry(GsonHelper.getAsString(en, "target"), GsonHelper.getAsDouble(en, "base"),
                            GsonHelper.getAsInt(en, "priority", 0)));
                }
            } catch (RuntimeException ex) {
                ArcanumMod.LOG.error("Не удалось прочитать базу ауры {}: {}", e.getKey(), ex.getMessage());
            }
        }
        // Старший приоритет первым, точные id раньше тегов — первое совпадение и есть ответ.
        list.sort(Comparator.comparingInt(Entry::priority).reversed()
                .thenComparing(en -> en.target().startsWith("#") ? 1 : 0));
        entries = List.copyOf(list);
    }

    public double baseFor(Holder<Biome> biome) {
        for (Entry e : entries) {
            if (e.target().startsWith("#")) {
                TagKey<Biome> tag = TagKey.create(Registries.BIOME, ResourceLocation.parse(e.target().substring(1)));
                if (biome.is(tag)) return e.base();
            } else if (biome.is(ResourceLocation.parse(e.target()))) {
                return e.base();
            }
        }
        return DEFAULT_BASE;
    }
}
