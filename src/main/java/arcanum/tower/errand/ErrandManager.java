package arcanum.tower.errand;

import arcanum.ArcanumMod;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.Map;
import java.util.TreeMap;

/** Поручения из data/&lt;ns&gt;/arcanum/errand/*.json; клиенту уходят только показанные — в пакете разговора. */
public final class ErrandManager extends SimpleJsonResourceReloadListener {
    public static final ErrandManager INSTANCE = new ErrandManager();
    private volatile Map<ResourceLocation, Errand> errands = Map.of();

    private ErrandManager() {
        super(new Gson(), "arcanum/errand");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, Errand> out = new TreeMap<>();
        files.forEach((id, json) -> Errand.CODEC.parse(JsonOps.INSTANCE, json)
                .resultOrPartial(err -> ArcanumMod.LOG.error("Не удалось прочитать поручение {}: {}", id, err)).ifPresent(e -> {
                    if (e.known()) out.put(id, e);
                    else ArcanumMod.LOG.error("Поручение {}: нет цели {}", id, e.target());
                }));
        errands = out;
        ArcanumMod.LOG.info("Arcanum: загружено поручений — {}", out.size());
    }

    public Map<ResourceLocation, Errand> all() {
        return errands;
    }
}
