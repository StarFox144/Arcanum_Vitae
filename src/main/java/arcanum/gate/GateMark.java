package arcanum.gate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Что помнит путевая руна: врата, их имя и цвет на миг касания. */
public record GateMark(GlobalPos at, String name, int color) {
    public static final Codec<GateMark> CODEC = RecordCodecBuilder.create(i -> i.group(GlobalPos.CODEC.fieldOf("at").forGetter(GateMark::at),
            Codec.STRING.optionalFieldOf("name", "").forGetter(GateMark::name), Codec.INT.optionalFieldOf("color", 0xA98CFF).forGetter(GateMark::color)).apply(i, GateMark::new));
    public static final StreamCodec<ByteBuf, GateMark> STREAM = StreamCodec.composite(GlobalPos.STREAM_CODEC, GateMark::at,
            ByteBufCodecs.STRING_UTF8, GateMark::name, ByteBufCodecs.INT, GateMark::color, GateMark::new);
}
