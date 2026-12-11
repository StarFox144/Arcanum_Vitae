package arcanum.infusion;

import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.TreeMap;

/** Компонент {@code arcanum:infusions}: наложенные свойства и их уровень (пока у всех — 1). */
public record InfusionData(Map<ResourceLocation, Integer> levels) {
    public static final InfusionData EMPTY = new InfusionData(Map.of());

    public static final Codec<InfusionData> CODEC = Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, 10))
            .xmap(InfusionData::new, InfusionData::levels);
    public static final StreamCodec<ByteBuf, InfusionData> STREAM_CODEC = ByteBufCodecs
            .<ByteBuf, ResourceLocation, Integer, Map<ResourceLocation, Integer>>map(java.util.HashMap::new, ResourceLocation.STREAM_CODEC, ByteBufCodecs.VAR_INT)
            .map(InfusionData::new, InfusionData::levels);

    public InfusionData {
        levels = Map.copyOf(levels);
    }

    public static InfusionData of(ItemStack stack) {
        InfusionData d = stack.get(Reg.INFUSIONS.get());
        return d == null ? EMPTY : d;
    }

    public static boolean has(ItemStack stack, Infusion infusion) {
        return of(stack).levels.containsKey(infusion.id());
    }

    /** Копия предмета (1 штука) с наложенным свойством и блеском, как у зачарованного. */
    public static ItemStack infuse(ItemStack stack, Infusion infusion) {
        ItemStack out = stack.copyWithCount(1);
        Map<ResourceLocation, Integer> levels = new TreeMap<>(of(stack).levels);
        levels.put(infusion.id(), 1);
        out.set(Reg.INFUSIONS.get(), new InfusionData(levels));
        out.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return out;
    }
}
