package arcanum.runic;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.Level;

import java.util.Optional;

/**
 * Рецепт рунического верстака (раздел 10.3 плана):
 * {"type": "arcanum:runic", "research": ..., "ether": 20, "crystals": {"arcanum:ordo": 1}, "pattern": [...], "key": {...}, "result": {...}}.
 * Эфир берётся из посоха в слоте верстака (со скидкой навершия), кристаллы — из шести кристальных слотов.
 * Рецепт с ether = 0 работает и без посоха (п. 2.14 v1.1): иначе первый посох нельзя было бы собрать.
 */
public record RunicRecipe(Optional<ResourceLocation> research, float ether, EssenceList crystals,
                          ShapedRecipePattern pattern, ItemStack result) implements Recipe<CraftingInput> {

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return pattern.matches(input);
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width >= pattern.width() && height >= pattern.height();
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return result;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        return pattern.ingredients();
    }

    /** Не показывать в ванильной книге рецептов: у верстака своё меню. */
    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Reg.RUNIC_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return Reg.RUNIC_TYPE.get();
    }

    public static final class Serializer implements RecipeSerializer<RunicRecipe> {
        private static final MapCodec<RunicRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.optionalFieldOf("research").forGetter(RunicRecipe::research),
                Codec.FLOAT.optionalFieldOf("ether", 0f).forGetter(RunicRecipe::ether),
                EssenceList.CODEC.optionalFieldOf("crystals", EssenceList.EMPTY).forGetter(RunicRecipe::crystals),
                ShapedRecipePattern.MAP_CODEC.forGetter(RunicRecipe::pattern),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(RunicRecipe::result)
        ).apply(i, RunicRecipe::new));

        private static final StreamCodec<RegistryFriendlyByteBuf, RunicRecipe> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), RunicRecipe::research,
                ByteBufCodecs.FLOAT, RunicRecipe::ether,
                EssenceList.STREAM_CODEC, RunicRecipe::crystals,
                ShapedRecipePattern.STREAM_CODEC, RunicRecipe::pattern,
                ItemStack.STREAM_CODEC, RunicRecipe::result,
                RunicRecipe::new);

        @Override
        public MapCodec<RunicRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, RunicRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
