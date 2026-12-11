package arcanum.ritual;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.ward.AbsorberTotemItem;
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
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Рецепт Ритуального алтаря (раздел 11.5):
 * {"type": "arcanum:altar", "research": ..., "center": {...}, "components": [{...}, ...], "essences": {...},
 * "difficulty": 5, "result": {...}}. Компоненты лежат на внешних пьедесталах в любом порядке; лишних быть не должно.
 * <p>
 * {@code "discharge": true} — разрядка Тотема-поглотителя (раздел 15): основа должна держать Скверну
 * (компонент {@code arcanum:absorbed}), результат — та же основа без запаса, а Матрица разливает
 * половину запаса эссенцией Скверны по банкам вокруг.
 */
public record AltarRecipe(Optional<ResourceLocation> research, Ingredient center, List<Ingredient> components,
                          EssenceList essences, int difficulty, ItemStack result, boolean discharge,
                          Optional<ResourceLocation> infusion, Optional<ResourceLocation> effect) implements Recipe<AltarRecipe.Input> {
    public static final int MAX_COMPONENTS = 12;

    /** Предметы на пьедесталах: центр и внешние (пустые пьедесталы не передаются). */
    public record Input(ItemStack center, List<ItemStack> outer) implements RecipeInput {
        @Override
        public ItemStack getItem(int index) {
            return index == 0 ? center : outer.get(index - 1);
        }

        @Override
        public int size() {
            return 1 + outer.size();
        }
    }

    @Override
    public boolean matches(Input input, Level level) {
        return centerMatches(input.center()) && componentsMatch(components, input.outer());
    }

    /** Подходит ли основа: для разрядки ещё и тотем не пустой. */
    public boolean centerMatches(ItemStack stack) {
        if (!center.test(stack) || (discharge && AbsorberTotemItem.absorbed(stack) <= 0f)) return false;
        // Наложение свойств (11.5): свойство известно, и на предмете его ещё нет.
        if (infusion.isEmpty()) return true;
        arcanum.infusion.Infusion inf = arcanum.infusion.Infusion.byId(infusion.get());
        return inf != null && !arcanum.infusion.InfusionData.has(stack, inf);
    }

    /** Каждый предмет — ровно одному ингредиенту и наоборот (перебор с возвратом: компонентов не больше 12). */
    public static boolean componentsMatch(List<Ingredient> wanted, List<ItemStack> have) {
        if (wanted.size() != have.size()) return false;
        return assign(wanted, have, 0, new boolean[have.size()]);
    }

    private static boolean assign(List<Ingredient> wanted, List<ItemStack> have, int i, boolean[] used) {
        if (i == wanted.size()) return true;
        for (int j = 0; j < have.size(); j++) {
            if (used[j] || !wanted.get(i).test(have.get(j))) continue;
            used[j] = true;
            if (assign(wanted, have, i + 1, used)) return true;
            used[j] = false;
        }
        return false;
    }

    @Override
    public ItemStack assemble(Input input, HolderLookup.Provider registries) {
        if (discharge) return AbsorberTotemItem.withAbsorbed(input.center().copyWithCount(1), 0f);
        if (effect.isPresent()) return ItemStack.EMPTY; // ритуал-действие (Очищение): основа расходуется
        if (infusion.isPresent()) {
            arcanum.infusion.Infusion inf = arcanum.infusion.Infusion.byId(infusion.get());
            if (inf != null) return arcanum.infusion.InfusionData.infuse(input.center(), inf);
        }
        return result.copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return true;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return examples().isEmpty() ? result : examples().get(0);
    }

    /** Что получится — для JEI и страниц журнала: у наложения свойств это каждый подходящий центр со свойством. */
    public List<ItemStack> examples() {
        if (effect.isPresent()) return List.of();
        if (infusion.isEmpty()) return List.of(result);
        arcanum.infusion.Infusion inf = arcanum.infusion.Infusion.byId(infusion.get());
        if (inf == null) return List.of(result);
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack s : center.getItems()) out.add(arcanum.infusion.InfusionData.infuse(s, inf));
        return out;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> list = NonNullList.create();
        list.add(center);
        list.addAll(components);
        return list;
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return Reg.ALTAR_SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return Reg.ALTAR_TYPE.get();
    }

    public static final class Serializer implements RecipeSerializer<AltarRecipe> {
        private static final MapCodec<AltarRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.optionalFieldOf("research").forGetter(AltarRecipe::research),
                Ingredient.CODEC_NONEMPTY.fieldOf("center").forGetter(AltarRecipe::center),
                Ingredient.CODEC_NONEMPTY.listOf(0, MAX_COMPONENTS).optionalFieldOf("components", List.of())
                        .forGetter(AltarRecipe::components),
                EssenceList.CODEC.optionalFieldOf("essences", EssenceList.EMPTY).forGetter(AltarRecipe::essences),
                Codec.intRange(1, 20).fieldOf("difficulty").forGetter(AltarRecipe::difficulty),
                ItemStack.STRICT_CODEC.optionalFieldOf("result", ItemStack.EMPTY).forGetter(AltarRecipe::result),
                Codec.BOOL.optionalFieldOf("discharge", false).forGetter(AltarRecipe::discharge),
                ResourceLocation.CODEC.optionalFieldOf("infusion").forGetter(AltarRecipe::infusion),
                ResourceLocation.CODEC.optionalFieldOf("effect").forGetter(AltarRecipe::effect)
        ).apply(i, AltarRecipe::new));

        /** Девять полей — больше, чем принимает {@code StreamCodec.composite}, поэтому вручную. */
        private static final StreamCodec<RegistryFriendlyByteBuf, AltarRecipe> STREAM_CODEC = StreamCodec.of(
                (buf, r) -> {
                    ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).encode(buf, r.research());
                    Ingredient.CONTENTS_STREAM_CODEC.encode(buf, r.center());
                    Ingredient.CONTENTS_STREAM_CODEC.apply(ByteBufCodecs.list(MAX_COMPONENTS)).encode(buf, r.components());
                    EssenceList.STREAM_CODEC.encode(buf, r.essences());
                    ByteBufCodecs.VAR_INT.encode(buf, r.difficulty());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, r.result());
                    ByteBufCodecs.BOOL.encode(buf, r.discharge());
                    ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).encode(buf, r.infusion());
                    ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).encode(buf, r.effect());
                },
                buf -> new AltarRecipe(
                        ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).decode(buf),
                        Ingredient.CONTENTS_STREAM_CODEC.decode(buf),
                        Ingredient.CONTENTS_STREAM_CODEC.apply(ByteBufCodecs.list(MAX_COMPONENTS)).decode(buf),
                        EssenceList.STREAM_CODEC.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).decode(buf),
                        ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC).decode(buf)));

        @Override
        public MapCodec<AltarRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, AltarRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }

    /** Копия списка, чтобы record не держал изменяемый список из кодека. */
    public AltarRecipe {
        components = List.copyOf(new ArrayList<>(components));
    }
}
