package arcanum.tower.errand;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Поручения игрока (п. 4.123): взятые с прогрессом охоты, известность у арканистов и у кого из гостей какое уже выполнено
 * (тот же гость одно поручение дважды не даёт). Неизменяемый: каждое действие возвращает новый журнал.
 */
public record ErrandLog(List<Active> active, int renown, Map<ResourceLocation, Long> done) {
    public static final ErrandLog EMPTY = new ErrandLog(List.of(), 0, Map.of());

    public record Active(ResourceLocation id, int progress) {
        static final Codec<Active> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(Active::id),
                Codec.INT.optionalFieldOf("progress", 0).forGetter(Active::progress)).apply(i, Active::new));
    }

    public static final Codec<ErrandLog> CODEC = RecordCodecBuilder.create(i -> i.group(
            Active.CODEC.listOf().optionalFieldOf("active", List.of()).forGetter(ErrandLog::active),
            Codec.INT.optionalFieldOf("renown", 0).forGetter(ErrandLog::renown),
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.LONG).optionalFieldOf("done", Map.of()).forGetter(ErrandLog::done)
    ).apply(i, ErrandLog::new));

    public ErrandLog {
        active = List.copyOf(active);
        done = Map.copyOf(done);
    }

    public boolean has(ResourceLocation id) {
        return active.stream().anyMatch(a -> a.id().equals(id));
    }

    public int progress(ResourceLocation id) {
        return active.stream().filter(a -> a.id().equals(id)).mapToInt(Active::progress).findFirst().orElse(0);
    }

    public ErrandLog accept(ResourceLocation id) {
        List<Active> list = new ArrayList<>(active);
        list.add(new Active(id, 0));
        return new ErrandLog(list, renown, done);
    }

    public ErrandLog drop(ResourceLocation id) {
        return new ErrandLog(active.stream().filter(a -> !a.id().equals(id)).toList(), renown, done);
    }

    public ErrandLog advance(ResourceLocation id, int limit) {
        return new ErrandLog(active.stream().map(a -> a.id().equals(id) ? new Active(id, Math.min(limit, a.progress() + 1)) : a).toList(), renown, done);
    }

    public ErrandLog finish(ResourceLocation id, long visit) {
        Map<ResourceLocation, Long> d = new HashMap<>(done);
        d.put(id, visit);
        return new ErrandLog(drop(id).active, renown + 1, d);
    }

    public ErrandLog withRenown(int value) {
        return new ErrandLog(active, Math.max(0, value), done);
    }
}
