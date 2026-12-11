package arcanum.essence;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Неизменяемый набор «эссенция → количество». */
public record EssenceList(Map<ResourceLocation, Integer> map) {
    public static final EssenceList EMPTY = new EssenceList(Map.of());

    public static final Codec<EssenceList> CODEC =
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.INT).xmap(EssenceList::new, EssenceList::map);

    public static final StreamCodec<ByteBuf, EssenceList> STREAM_CODEC = ByteBufCodecs
            .<ByteBuf, ResourceLocation, Integer, Map<ResourceLocation, Integer>>map(HashMap::new, ResourceLocation.STREAM_CODEC, ByteBufCodecs.VAR_INT)
            .map(EssenceList::new, EssenceList::map);

    public EssenceList {
        map = Map.copyOf(map);
    }

    public boolean isEmpty() {
        return map.isEmpty();
    }

    public int total() {
        int s = 0;
        for (int v : map.values()) s += v;
        return s;
    }

    public int get(ResourceLocation id) {
        return map.getOrDefault(id, 0);
    }

    /** Записи по убыванию количества (стабильный порядок для подсказок и HUD). */
    public List<Map.Entry<ResourceLocation, Integer>> sorted() {
        List<Map.Entry<ResourceLocation, Integer>> list = new ArrayList<>(map.entrySet());
        list.sort(Comparator.<Map.Entry<ResourceLocation, Integer>>comparingInt(Map.Entry::getValue).reversed()
                .thenComparing(e -> e.getKey().toString()));
        return list;
    }
}
