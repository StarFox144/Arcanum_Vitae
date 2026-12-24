package arcanum.machine;

import arcanum.essence.EssenceList;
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
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.crafting.SizedIngredient;

import java.util.List;

/**
 * Сплав в Эфирном горне (п. 4.132): предметы и, если нужно, эссенции из трубок.
 * {"type": "arcanum:alloying", "ingredients": [{"item": …, "count": 4}, …], "essences": {…}, "result": {…}, "ether": 6, "time": 200}.
 */
public record AlloyRecipe(List<SizedIngredient> ingredients, EssenceList essences, ItemStack result, float ether, int time) implements Recipe<AlloyRecipe.Load> {
    /** Содержимое гнёзд горна. */
    public record Load(List<ItemStack> stacks) implements RecipeInput {
        @Override
        public ItemStack getItem(int index) {
            return stacks.get(index);
        }

        @Override
        public int size() {
            return stacks.size();
        }
    }

    /** Сколько взять из каждого гнезда; null — чего-то не хватает. */
    @org.jetbrains.annotations.Nullable
    public int[] plan(List<ItemStack> stacks) {
        int[] take = new int[stacks.size()];
        for (SizedIngredient need : ingredients) {
            int left = need.count();
            for (int i = 0; i < take.length && left > 0; i++) {
                ItemStack s = stacks.get(i);
                if (s.isEmpty() || !need.ingredient().test(s)) continue;
                int n = Math.min(left, s.getCount() - take[i]);
                take[i] += n;
                left -= n;
            }
            if (left > 0) return null;
        }
        return take;
    }

    @Override
    public boolean matches(Load input, Level level) {
        return plan(input.stacks) != null;
    }

    @Override
    public ItemStack assemble(Load input, HolderLookup.Provider registries) {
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
        NonNullList<Ingredient> out = NonNullList.create();
        for (SizedIngredient s : ingredients) out.add(s.ingredient());
        return out;
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Reg.ALLOY_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return Reg.ALLOY_TYPE.get();
    }

    public static final class Serializer implements RecipeSerializer<AlloyRecipe> {
        private static final MapCodec<AlloyRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                SizedIngredient.FLAT_CODEC.listOf(1, 6).fieldOf("ingredients").forGetter(AlloyRecipe::ingredients),
                EssenceList.CODEC.optionalFieldOf("essences", EssenceList.EMPTY).forGetter(AlloyRecipe::essences),
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(AlloyRecipe::result),
                Codec.FLOAT.optionalFieldOf("ether", 4f).forGetter(AlloyRecipe::ether),
                Codec.INT.optionalFieldOf("time", 200).forGetter(AlloyRecipe::time)).apply(i, AlloyRecipe::new));
        private static final StreamCodec<RegistryFriendlyByteBuf, AlloyRecipe> STREAM = StreamCodec.composite(
                SizedIngredient.STREAM_CODEC.apply(ByteBufCodecs.list()), AlloyRecipe::ingredients, EssenceList.STREAM_CODEC, AlloyRecipe::essences,
                ItemStack.STREAM_CODEC, AlloyRecipe::result, ByteBufCodecs.FLOAT, AlloyRecipe::ether, ByteBufCodecs.VAR_INT, AlloyRecipe::time, AlloyRecipe::new);

        @Override
        public MapCodec<AlloyRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, AlloyRecipe> streamCodec() {
            return STREAM;
        }
    }
}
