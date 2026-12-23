package arcanum.tower.errand;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Optional;

/**
 * Поручение странствующего арканиста (п. 4.123): {@code data/<ns>/arcanum/errand/*.json}. Принести предметы или одолеть
 * существ; цель — id или #тег. Предлагается с известности {@code renown} и после записи журнала {@code research}.
 * Название и слова арканиста — в переводах: {@code errand.<ns>.<путь>} и {@code errand.<ns>.<путь>.text}.
 */
public record Errand(Kind kind, String target, int count, int renown, Optional<ResourceLocation> research, int weight,
                     List<ItemStack> rewards, int observation, int theory) {
    public enum Kind implements StringRepresentable {
        BRING, HUNT;

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final Codec<Errand> CODEC = RecordCodecBuilder.create(i -> i.group(
            Kind.CODEC.fieldOf("kind").forGetter(Errand::kind),
            Codec.STRING.fieldOf("target").forGetter(Errand::target),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("count", 1).forGetter(Errand::count),
            ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("renown", 0).forGetter(Errand::renown),
            ResourceLocation.CODEC.optionalFieldOf("research").forGetter(Errand::research),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("weight", 10).forGetter(Errand::weight),
            ItemStack.CODEC.listOf().optionalFieldOf("rewards", List.of()).forGetter(Errand::rewards),
            ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("observation", 0).forGetter(Errand::observation),
            ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("theory", 0).forGetter(Errand::theory)
    ).apply(i, Errand::new));

    public static String key(ResourceLocation id) {
        return "errand." + id.getNamespace() + "." + id.getPath().replace('/', '.');
    }

    public boolean tagged() {
        return target.startsWith("#");
    }

    private ResourceLocation targetId() {
        return ResourceLocation.parse(tagged() ? target.substring(1) : target);
    }

    public boolean wants(ItemStack stack) {
        if (kind != Kind.BRING || stack.isEmpty()) return false;
        return tagged() ? stack.is(TagKey.create(Registries.ITEM, targetId())) : BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(targetId());
    }

    public boolean hunts(EntityType<?> type) {
        if (kind != Kind.HUNT) return false;
        return tagged() ? type.is(TagKey.create(Registries.ENTITY_TYPE, targetId())) : EntityType.getKey(type).equals(targetId());
    }

    /** Есть ли такая цель: опечатку в данных лучше увидеть в журнале сервера, чем в игре. */
    public boolean known() {
        return tagged() || (kind == Kind.BRING ? BuiltInRegistries.ITEM.containsKey(targetId()) : BuiltInRegistries.ENTITY_TYPE.containsKey(targetId()));
    }
}
