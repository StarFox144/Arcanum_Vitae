package arcanum.compat.jei;

import arcanum.client.ClientHooks;
import arcanum.client.EssenceChips;
import arcanum.core.Reg;
import arcanum.machine.AlloyRecipe;
import arcanum.machine.MillingRecipe;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.ItemLike;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Страницы JEI больших машин (п. 4.132): помол в жерновах и сплавы в горне. */
final class MachineCategories {
    private MachineCategories() {}

    private static final int INK = 0xFF404040, SOFT = 0xFF7A6A50;

    private static Component ether(float v) {
        String s = v == Math.round(v) ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "");
        return Component.translatable("jei.arcanum.machine.ether", s);
    }

    private abstract static class Base<T extends net.minecraft.world.item.crafting.Recipe<?>> implements IRecipeCategory<RecipeHolder<T>> {
        final IDrawable icon;
        final IDrawableStatic arrow;
        final String title;
        final int w, h;

        Base(IGuiHelper gui, ItemLike item, String title, int w, int h) {
            this.icon = gui.createDrawableItemLike(item);
            this.arrow = gui.getRecipeArrow();
            this.title = title;
            this.w = w;
            this.h = h;
        }

        @Override
        public Component getTitle() {
            return Component.translatable(title);
        }

        @Override
        public IDrawable getIcon() {
            return icon;
        }

        @Override
        public int getWidth() {
            return w;
        }

        @Override
        public int getHeight() {
            return h;
        }
    }

    /** Сырьё → главное и прибавки, под каждой прибавкой её вероятность. */
    static final class Milling extends Base<MillingRecipe> {
        Milling(IGuiHelper gui) {
            super(gui, Reg.MILLSTONES_ITEM.get(), "jei.arcanum.milling", 132, 42);
        }

        @Override
        public RecipeType<RecipeHolder<MillingRecipe>> getRecipeType() {
            return ArcanumJeiPlugin.MILLING;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<MillingRecipe> holder, IFocusGroup focuses) {
            MillingRecipe r = holder.value();
            builder.addSlot(RecipeIngredientRole.INPUT, 1, 5).setStandardSlotBackground().addIngredients(r.ingredient());
            builder.addSlot(RecipeIngredientRole.OUTPUT, 58, 5).setOutputSlotBackground().addItemStack(r.result());
            for (int i = 0; i < r.extra().size(); i++) {
                float c = r.extra().get(i).chance();
                builder.addSlot(RecipeIngredientRole.OUTPUT, 85 + i * 24, 5).setStandardSlotBackground().addItemStack(r.extra().get(i).item())
                        .addRichTooltipCallback((view, tip) -> tip.add(Component.translatable("jei.arcanum.machine.chance", Math.round(c * 100))));
            }
        }

        @Override
        public void draw(RecipeHolder<MillingRecipe> holder, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
            Font font = Minecraft.getInstance().font;
            MillingRecipe r = holder.value();
            arrow.draw(g, 25, 5);
            g.drawString(font, ether(r.ether()), 0, 32, INK, false);
            for (int i = 0; i < r.extra().size(); i++) {
                String s = Math.round(r.extra().get(i).chance() * 100) + "%";
                g.drawString(font, s, 93 + i * 24 - font.width(s) / 2, 25, SOFT, false);
            }
        }
    }

    /** До шести предметов в два ряда, эссенции из трубок и слиток. */
    static final class Alloying extends Base<AlloyRecipe> {
        private static final int CHIP_X = 118;

        Alloying(IGuiHelper gui) {
            super(gui, Reg.ETHER_FURNACE_ITEM.get(), "jei.arcanum.alloying", 160, 50);
        }

        @Override
        public RecipeType<RecipeHolder<AlloyRecipe>> getRecipeType() {
            return ArcanumJeiPlugin.ALLOYING;
        }

        @Override
        public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<AlloyRecipe> holder, IFocusGroup focuses) {
            AlloyRecipe r = holder.value();
            for (int i = 0; i < 6; i++) {
                var slot = builder.addSlot(RecipeIngredientRole.INPUT, 1 + i % 3 * 18, 1 + i / 3 * 18).setStandardSlotBackground();
                if (i < r.ingredients().size()) slot.addItemStacks(List.of(r.ingredients().get(i).getItems()));
            }
            builder.addSlot(RecipeIngredientRole.OUTPUT, 91, 10).setOutputSlotBackground().addItemStack(r.result());
        }

        @Override
        public void draw(RecipeHolder<AlloyRecipe> holder, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
            Font font = Minecraft.getInstance().font;
            AlloyRecipe r = holder.value();
            arrow.draw(g, 60, 10);
            g.drawString(font, ether(r.ether()), 0, 41, INK, false);
            List<Map.Entry<ResourceLocation, Integer>> list = r.essences().sorted();
            for (int i = 0; i < list.size(); i++) EssenceChips.draw(g, font, list.get(i).getKey(), list.get(i).getValue(), CHIP_X, 1 + i * 11, ClientHooks.knowledge, INK);
        }

        @Override
        public void getTooltip(ITooltipBuilder tooltip, RecipeHolder<AlloyRecipe> holder, IRecipeSlotsView slots, double mouseX, double mouseY) {
            Font font = Minecraft.getInstance().font;
            var k = ClientHooks.knowledge;
            List<Map.Entry<ResourceLocation, Integer>> list = holder.value().essences().sorted();
            for (int i = 0; i < list.size(); i++) {
                int y = 1 + i * 11;
                if (mouseX >= CHIP_X && mouseX < CHIP_X + EssenceChips.width(font, list.get(i).getKey(), list.get(i).getValue(), k) && mouseY >= y - 1 && mouseY < y + EssenceChips.HEIGHT)
                    tooltip.add(EssenceChips.name(list.get(i).getKey(), k));
            }
        }
    }
}
