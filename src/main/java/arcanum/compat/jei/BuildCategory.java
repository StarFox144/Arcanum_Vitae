package arcanum.compat.jei;

import arcanum.ArcanumMod;
import arcanum.client.BuildPicture;
import arcanum.core.Reg;
import arcanum.machine.MachineKind;
import arcanum.machine.MachinePattern;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Страница JEI «Постройка машин» (п. 4.136): слева постройка складывается слой за слоем, справа блоки, внизу молоток и машина. */
final class BuildCategory implements IRecipeCategory<MachineKind> {
    private static final int W = 160, H = 90, FRAME = 80, COLS = 4;

    private final IDrawable icon;
    private final IDrawableStatic arrow;

    BuildCategory(IGuiHelper gui) {
        icon = gui.createDrawableItemLike(Reg.ARCHITECT_MALLET.get());
        arrow = gui.getRecipeArrow();
    }

    @Override
    public RecipeType<MachineKind> getRecipeType() {
        return ArcanumJeiPlugin.BUILD;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("jei.arcanum.build");
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public int getWidth() {
        return W;
    }

    @Override
    public int getHeight() {
        return H;
    }

    @Override
    public ResourceLocation getRegistryName(MachineKind kind) {
        return ArcanumMod.rl("build/" + kind.id);
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, MachineKind kind, IFocusGroup focuses) {
        MachinePattern p = MachinePattern.of(kind);
        int n = p.materials().size();
        for (int i = 0; i < n; i++)
            builder.addSlot(RecipeIngredientRole.INPUT, FRAME + 8 + i % COLS * 18, 5 + i / COLS * 18).setStandardSlotBackground().addItemStacks(p.choices(i));
        builder.addSlot(RecipeIngredientRole.CATALYST, FRAME + 8, 65).setStandardSlotBackground().addItemLike(Reg.ARCHITECT_MALLET.get());
        builder.addSlot(RecipeIngredientRole.OUTPUT, W - 21, 65).setOutputSlotBackground().addItemStack(new ItemStack(MachinePattern.block(kind)));
    }

    @Override
    public void draw(MachineKind kind, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        g.blitSprite(ArcanumMod.rl("bestiary_frame"), 0, 0, FRAME, H);
        BuildPicture.draw(g, kind, FRAME / 2f, H / 2f, kind == MachineKind.FURNACE ? 13f : 14.5f);
        arrow.draw(g, FRAME + 30, 65);
    }
}
