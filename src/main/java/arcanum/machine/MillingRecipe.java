package arcanum.machine;

import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Помол в Рунных жерновах (п. 4.132):
 * {"type": "arcanum:milling", "ingredient": …, "result": {…}, "extra": [{"item": {…}, "chance": 0.6}], "ether": 0.5, "time": 80}.
 */
public record MillingRecipe(Ingredient ingredient, ItemStack result, List<Extra> extra, float ether, int time) implements Recipe<SingleRecipeInput> {
    /** Прибавка с вероятностью. */
    public record Extra(ItemStack item, float chance) {
        static final Codec<Extra> CODEC = RecordCodecBuilder.create(i -> i.group(ItemStack.STRICT_CODEC.fieldOf("item").forGetter(Extra::item),
                Codec.floatRange(0f, 1f).fieldOf("chance").forGetter(Extra::chance)).apply(i, Extra::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Extra> STREAM = StreamCodec.composite(ItemStack.STREAM_CODEC, Extra::item, ByteBufCodecs.FLOAT, Extra::chance, Extra::new);
    }

    @Override
    public boolean matches(SingleRecipeInput input, Level level) {
        return ingredient.test(input.item());
    }

    @Override
    public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) {
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return true;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return result;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        return NonNullList.of(Ingredient.EMPTY, ingredient);
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Reg.MILLING_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return Reg.MILLING_TYPE.get();
    }

    public static final class Serializer implements RecipeSerializer<MillingRecipe> {
        private static final MapCodec<MillingRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(MillingRecipe::ingredient),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(MillingRecipe::result),
                Extra.CODEC.listOf().optionalFieldOf("extra", List.of()).forGetter(MillingRecipe::extra),
                Codec.FLOAT.optionalFieldOf("ether", 0.4f).forGetter(MillingRecipe::ether),
                Codec.INT.optionalFieldOf("time", 80).forGetter(MillingRecipe::time)).apply(i, MillingRecipe::new));
        private static final StreamCodec<RegistryFriendlyByteBuf, MillingRecipe> STREAM = StreamCodec.composite(
                Ingredient.CONTENTS_STREAM_CODEC, MillingRecipe::ingredient, ItemStack.STREAM_CODEC, MillingRecipe::result,
                Extra.STREAM.apply(ByteBufCodecs.list()), MillingRecipe::extra, ByteBufCodecs.FLOAT, MillingRecipe::ether, ByteBufCodecs.VAR_INT, MillingRecipe::time,
                MillingRecipe::new);

        @Override
        public MapCodec<MillingRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, MillingRecipe> streamCodec() {
            return STREAM;
        }
    }
}
