package arcanum.machine;

import arcanum.runic.RunicRecipe;
import arcanum.warp.Warp;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.NonNullList;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Чертёж (п. 4.133): рецепт и раскладка 3×3, по которой Сборочный стан собирает предмет сам. Десятая клетка — что выйдет. */
public record Blueprint(ResourceLocation recipe, ItemContainerContents items) {
    public static final int CELLS = 9;
    public static final Codec<Blueprint> CODEC = RecordCodecBuilder.create(i -> i.group(ResourceLocation.CODEC.fieldOf("recipe").forGetter(Blueprint::recipe),
            ItemContainerContents.CODEC.fieldOf("items").forGetter(Blueprint::items)).apply(i, Blueprint::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, Blueprint> STREAM = StreamCodec.composite(ResourceLocation.STREAM_CODEC, Blueprint::recipe,
            ItemContainerContents.STREAM_CODEC, Blueprint::items, Blueprint::new);

    public static Blueprint of(ResourceLocation recipe, List<ItemStack> grid, ItemStack result) {
        NonNullList<ItemStack> all = NonNullList.withSize(CELLS + 1, ItemStack.EMPTY);
        for (int i = 0; i < CELLS; i++) all.set(i, grid.get(i).copyWithCount(1));
        all.set(CELLS, result.copy());
        return new Blueprint(recipe, ItemContainerContents.fromItems(all));
    }

    private NonNullList<ItemStack> all() {
        NonNullList<ItemStack> all = NonNullList.withSize(CELLS + 1, ItemStack.EMPTY);
        items.copyInto(all);
        return all;
    }

    /** Девять клеток раскладки (копии). */
    public List<ItemStack> grid() {
        return List.copyOf(all().subList(0, CELLS));
    }

    public ItemStack result() {
        return all().get(CELLS);
    }

    /** Сам рецепт; null — его больше нет или он не для стана. */
    @Nullable
    public RecipeHolder<?> holder(Level level) {
        RecipeHolder<?> h = level.getRecipeManager().byKey(recipe).orElse(null);
        return h != null && fit(h) ? h : null;
    }

    private static boolean fit(RecipeHolder<?> h) {
        return h.value() instanceof CraftingRecipe c ? !c.isSpecial() : h.value() instanceof RunicRecipe;
    }

    @SuppressWarnings("unchecked")
    static Recipe<CraftingInput> recipe(RecipeHolder<?> h) {
        return (Recipe<CraftingInput>) h.value();
    }

    static boolean matches(RecipeHolder<?> h, List<ItemStack> grid, Level level) {
        return recipe(h).matches(CraftingInput.of(3, 3, grid), level);
    }

    /** Ответ поиска: рецепт и результат или причина отказа. */
    public record Search(@Nullable RecipeHolder<?> holder, ItemStack result, Verdict verdict) {}

    public enum Verdict {
        EMPTY, NONE, OK, RUNIC, UNKNOWN, FORBIDDEN
    }

    /** Что можно записать по такой раскладке: рецепт верстака или рунический, если запись о нём изучена. */
    public static Search search(Level level, @Nullable Player writer, List<ItemStack> grid) {
        if (grid.stream().allMatch(ItemStack::isEmpty)) return new Search(null, ItemStack.EMPTY, Verdict.EMPTY);
        CraftingInput in = CraftingInput.of(3, 3, grid);
        RecipeHolder<?> found = null;
        for (var h : level.getRecipeManager().getAllRecipesFor(arcanum.core.Reg.RUNIC_TYPE.get())) if (h.value().matches(in, level)) found = h;
        if (found == null) {
            var h = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, in, level);
            if (h.isPresent() && fit(h.get())) found = h.get();
        }
        if (found == null) return new Search(null, ItemStack.EMPTY, Verdict.NONE);
        ItemStack result = recipe(found).assemble(in, level.registryAccess());
        if (result.isEmpty()) return new Search(null, ItemStack.EMPTY, Verdict.NONE);
        if (found.value() instanceof RunicRecipe r && r.research().isPresent() && (writer == null || !arcanum.research.PlayerKnowledge.of(writer).isDone(r.research().get())))
            return new Search(null, result, Verdict.UNKNOWN);
        if (Warp.forbidden(result)) return new Search(null, result, Verdict.FORBIDDEN); // запретное стан не плетёт: за него платит рассудок мастера
        return new Search(found, result, found.value() instanceof RunicRecipe ? Verdict.RUNIC : Verdict.OK);
    }
}
