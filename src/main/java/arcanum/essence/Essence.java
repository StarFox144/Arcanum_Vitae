package arcanum.essence;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * Определение эссенции. Загружается из data-pack'а как динамический реестр:
 * data/&lt;ns&gt;/arcanum/essence/&lt;id&gt;.json — и автоматически синхронизируется с клиентом.
 * Поле tier в JSON справочное: фактический уровень всегда считается по родителям.
 */
public record Essence(int color, List<ResourceLocation> parents, Optional<ResourceLocation> icon, Optional<Integer> tier) {
    private static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(s -> {
        try {
            return DataResult.success(Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xFFFFFF);
        } catch (NumberFormatException e) {
            return DataResult.error(() -> "Некорректный цвет: " + s);
        }
    }, i -> String.format("#%06X", i));

    public static final Codec<Essence> CODEC = RecordCodecBuilder.create(i -> i.group(
            COLOR.fieldOf("color").forGetter(Essence::color),
            ResourceLocation.CODEC.listOf().optionalFieldOf("parents", List.of()).forGetter(Essence::parents),
            ResourceLocation.CODEC.optionalFieldOf("icon").forGetter(Essence::icon),
            Codec.INT.optionalFieldOf("tier").forGetter(Essence::tier)
    ).apply(i, Essence::new));
}
