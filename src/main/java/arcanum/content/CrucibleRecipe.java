package arcanum.content;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Optional;

/**
 * Рецепт тигля (раздел 9.4 плана): катализатор, брошенный в кипящий раствор, забирает
 * нужные эссенции и превращается в результат. research — запись журнала, которую должен знать игрок.
 */
public record CrucibleRecipe(Optional<ResourceLocation> research, Ingredient catalyst, EssenceList essences,
                             ItemStack result, int priority) implements Recipe<CrucibleRecipe.Input> {

    public record Input(ItemStack stack) implements RecipeInput {
        @Override
        public ItemStack getItem(int index) {
            return stack;
        }

        @Override
        public int size() {
            return 1;
        }
    }

    /** Хватает ли эссенций в растворе. */
    public boolean fits(Map<ResourceLocation, Integer> solution) {
        for (var e : essences.map().entrySet()) {
            if (solution.getOrDefault(e.getKey(), 0) < e.getValue()) return false;
        }
        return true;
    }

    @Override
    public boolean matches(Input input, Level level) {
        return catalyst.test(input.stack());
    }

    @Override
    public ItemStack assemble(Input input, HolderLookup.Provider registries) {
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

    /** Не показывать в ванильной книге рецептов: у тигля нет меню. */
    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Reg.CRUCIBLE_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return Reg.CRUCIBLE_TYPE.get();
    }

    public static final class Serializer implements RecipeSerializer<CrucibleRecipe> {
        private static final MapCodec<CrucibleRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.optionalFieldOf("research").forGetter(CrucibleRecipe::research),
                Ingredient.CODEC_NONEMPTY.fieldOf("catalyst").forGetter(CrucibleRecipe::catalyst),
                EssenceList.CODEC.fieldOf("essences").forGetter(CrucibleRecipe::essences),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(CrucibleRecipe::result),
                Codec.INT.optionalFieldOf("priority", 0).forGetter(CrucibleRecipe::priority)
        ).apply(i, CrucibleRecipe::new));

        private static final StreamCodec<RegistryFriendlyByteBuf, CrucibleRecipe> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), CrucibleRecipe::research,
                Ingredient.CONTENTS_STREAM_CODEC, CrucibleRecipe::catalyst,
                EssenceList.STREAM_CODEC, CrucibleRecipe::essences,
                ItemStack.STREAM_CODEC, CrucibleRecipe::result,
                ByteBufCodecs.VAR_INT, CrucibleRecipe::priority,
                CrucibleRecipe::new);

        @Override
        public MapCodec<CrucibleRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, CrucibleRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
