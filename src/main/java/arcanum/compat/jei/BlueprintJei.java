package arcanum.compat.jei;

import arcanum.client.BlueprintScreen;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.machine.Blueprint;
import arcanum.machine.BlueprintMenu;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Чертёж и JEI (п. 4.133): кнопка «+» у рецепта переносит раскладку на лист, вещь из списка можно перетащить в клетку. */
final class BlueprintJei {
    private BlueprintJei() {}

    static void register(IRecipeTransferRegistration r) {
        r.addRecipeTransferHandler(new Transfer<>(RecipeTypes.CRAFTING), RecipeTypes.CRAFTING);
        r.addRecipeTransferHandler(new Transfer<>(ArcanumJeiPlugin.RUNIC), ArcanumJeiPlugin.RUNIC);
    }

    /** Обе категории рисуют сетку девятью клетками по порядку, пустые — тоже клетки. */
    private record Transfer<R>(RecipeType<R> type) implements IRecipeTransferHandler<BlueprintMenu, R> {
        @Override
        public Class<? extends BlueprintMenu> getContainerClass() {
            return BlueprintMenu.class;
        }

        @Override
        public Optional<MenuType<BlueprintMenu>> getMenuType() {
            return Optional.of(Reg.BLUEPRINT_MENU.get());
        }

        @Override
        public RecipeType<R> getRecipeType() {
            return type;
        }

        @Nullable
        @Override
        @SuppressWarnings("removal")
        public IRecipeTransferError transferRecipe(BlueprintMenu menu, R recipe, IRecipeSlotsView slots, Player player, boolean max, boolean doTransfer) {
            if (doTransfer) {
                List<ItemStack> grid = new ArrayList<>();
                for (IRecipeSlotView v : slots.getSlotViews(RecipeIngredientRole.INPUT))
                    if (grid.size() < Blueprint.CELLS) grid.add(v.getDisplayedItemStack().map(s -> s.copyWithCount(1)).orElse(ItemStack.EMPTY));
                PacketDistributor.sendToServer(new Net.BlueprintFill(grid));
            }
            return null;
        }
    }

    /** Перетаскивание из списка JEI в клетки. */
    static final class Drag implements IGhostIngredientHandler<BlueprintScreen> {
        @Override
        public <I> List<Target<I>> getTargetsTyped(BlueprintScreen screen, ITypedIngredient<I> ingredient, boolean doStart) {
            if (ingredient.getIngredient(VanillaTypes.ITEM_STACK).isEmpty()) return List.of();
            List<Target<I>> out = new ArrayList<>();
            BlueprintMenu menu = screen.getMenu();
            for (int i = 0; i < Blueprint.CELLS; i++) {
                int cell = i;
                Rect2i area = new Rect2i(screen.getGuiLeft() + menu.slots.get(i).x, screen.getGuiTop() + menu.slots.get(i).y, 16, 16);
                out.add(new Target<>() {
                    @Override
                    public Rect2i getArea() {
                        return area;
                    }

                    @Override
                    public void accept(I what) {
                        if (!(what instanceof ItemStack s)) return;
                        List<ItemStack> grid = new ArrayList<>(menu.grid());
                        grid.set(cell, s.copyWithCount(1));
                        PacketDistributor.sendToServer(new Net.BlueprintFill(grid));
                    }
                });
            }
            return out;
        }

        @Override
        public void onComplete() {}
    }
}
