package arcanum.research;

import arcanum.ArcanumMod;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Записи журнала из data/&lt;ns&gt;/arcanum/research/&lt;вкладка&gt;/*.json. На клиент уходят тем же JSON. */
public final class ResearchManager extends SimpleJsonResourceReloadListener {
    public static final ResearchManager INSTANCE = new ResearchManager();

    private static final List<String> TAB_ORDER = List.of("basics", "alchemy", "artifacts", "machines", "golems", "underside", "forbidden");

    private volatile Map<ResourceLocation, ResearchEntry> server = Map.of();
    private volatile Map<ResourceLocation, String> serverJson = Map.of();
    private static volatile Map<ResourceLocation, ResearchEntry> client = Map.of();

    private ResearchManager() {
        super(new Gson(), "arcanum/research");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, String> json = new TreeMap<>();
        files.forEach((id, el) -> json.put(id, el.toString()));
        Map<ResourceLocation, ResearchEntry> parsed = parseAll(json);
        // Валидатор данных (раздел 26 плана): родители должны существовать.
        for (ResearchEntry entry : parsed.values()) {
            for (ResourceLocation parent : entry.parents()) {
                if (!parsed.containsKey(parent)) {
                    ArcanumMod.LOG.error("Запись {} ссылается на несуществующего родителя {}", entry.id(), parent);
                }
            }
        }
        server = parsed;
        serverJson = Map.copyOf(json);
        ArcanumMod.LOG.info("Arcanum: загружено записей журнала — {}", parsed.size());
    }

    private static Map<ResourceLocation, ResearchEntry> parseAll(Map<ResourceLocation, String> json) {
        Map<ResourceLocation, ResearchEntry> out = new HashMap<>();
        json.forEach((id, text) -> {
            try {
                out.put(id, ResearchEntry.parse(id, JsonParser.parseString(text).getAsJsonObject()));
            } catch (RuntimeException ex) {
                ArcanumMod.LOG.error("Не удалось прочитать запись журнала {}: {}", id, ex.getMessage());
            }
        });
        return Map.copyOf(out);
    }

    public Map<ResourceLocation, String> json() {
        return serverJson;
    }

    public static void setClient(Map<ResourceLocation, String> json) {
        client = parseAll(json);
    }

    public static Map<ResourceLocation, ResearchEntry> entries(Level level) {
        return level.isClientSide ? client : INSTANCE.server;
    }

    public static Map<ResourceLocation, ResearchEntry> serverEntries() {
        return INSTANCE.server;
    }

    /** Вкладки в порядке журнала: сначала известные по плану, затем остальные по алфавиту. */
    public static List<ResourceLocation> tabs(Map<ResourceLocation, ResearchEntry> entries) {
        Set<ResourceLocation> set = new LinkedHashSet<>();
        for (ResearchEntry e : entries.values()) set.add(e.tab());
        List<ResourceLocation> list = new ArrayList<>(set);
        list.sort(Comparator.<ResourceLocation>comparingInt(t -> {
            int i = TAB_ORDER.indexOf(t.getPath());
            return i < 0 ? TAB_ORDER.size() : i;
        }).thenComparing(ResourceLocation::toString));
        return list;
    }
}
