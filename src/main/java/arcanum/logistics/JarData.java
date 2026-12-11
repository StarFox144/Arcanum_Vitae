package arcanum.logistics;

import arcanum.logistics.logic.JarMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/** Содержимое Банки эссенции — и в блоке, и в предмете (Data Component {@code arcanum:jar}): разбитая банка не теряет эссенцию. */
public record JarData(Optional<ResourceLocation> essence, int amount, Optional<ResourceLocation> label) {
    public static final JarData EMPTY = new JarData(Optional.empty(), 0, Optional.empty());

    public static final Codec<JarData> CODEC = RecordCodecBuilder.create(i -> i.group(
            ResourceLocation.CODEC.optionalFieldOf("essence").forGetter(JarData::essence),
            Codec.intRange(0, JarMath.CAPACITY).optionalFieldOf("amount", 0).forGetter(JarData::amount),
            ResourceLocation.CODEC.optionalFieldOf("label").forGetter(JarData::label)).apply(i, JarData::new));

    public static final StreamCodec<ByteBuf, JarData> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), JarData::essence,
            ByteBufCodecs.VAR_INT, JarData::amount,
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), JarData::label,
            JarData::new);

    public boolean isEmpty() {
        return amount <= 0 || essence.isEmpty();
    }
}
