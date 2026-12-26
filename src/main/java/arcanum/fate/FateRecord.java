package arcanum.fate;

import arcanum.core.Reg;
import arcanum.fate.logic.FateMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.entity.player.Player;

/** Лучшие витки игрока по боссам (п. 4.144). Переживает смерть. */
public record FateRecord(Map<String, Integer> coils) {
    public static final FateRecord EMPTY = new FateRecord(Map.of());
    public static final Codec<FateRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("coils", Map.of()).forGetter(FateRecord::coils)).apply(i, FateRecord::new));

    public static FateRecord of(Player player) {
        return player.getData(Reg.FATE_RECORD.get());
    }

    public int best(FateMath.Boss boss) {
        return coils.getOrDefault(boss.id(), 0);
    }

    FateRecord with(FateMath.Boss boss, int coil) {
        if (coil <= best(boss)) return this;
        Map<String, Integer> m = new HashMap<>(coils);
        m.put(boss.id(), coil);
        return new FateRecord(Map.copyOf(m));
    }
}
