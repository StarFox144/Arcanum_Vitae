package arcanum.compat.jei;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.essence.Essence;
import arcanum.essence.Essences;
import arcanum.garden.Garden;
import arcanum.garden.logic.GardenMath;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/** Страница JEI «Скрещивание цветов» (п. 4.143): два родителя, кисть, живая почва и дитя с шансом новой эссенции. */
final class CrossingCategory implements IRecipeCategory<CrossingCategory.Crossing> {
    record Crossing(ResourceLocation first, ResourceLocation second, ResourceLocation child) {}

    private static final int W = 142, H = 48;

    private final IDrawable icon;
    private final IDrawableStatic arrow, plus;

    CrossingCategory(IGuiHelper gui) {
        icon = gui.createDrawableItemLike(Items.BRUSH);
        arrow = gui.getRecipeArrow();
        plus = gui.getRecipePlusSign();
    }

    static List<Crossing> all(Level level) {
        List<Crossing> out = new ArrayList<>();
        Registry<Essence> reg = Essences.registry(level.registryAccess()).orElse(null);
        if (reg == null) return out;
        for (var e : reg.entrySet()) {
            List<ResourceLocation> p = e.getValue().parents();
            if (p.size() == 2) out.add(new Crossing(p.get(0), p.get(1), e.getKey().location()));
        }
        out.sort(java.util.Comparator.comparingInt((Crossing c) -> Garden.tier(level, c.child)).thenComparing(c -> c.child.toString()));
        return out;
    }

    @Override
    public RecipeType<Crossing> getRecipeType() {
        return ArcanumJeiPlugin.CROSSING;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("jei.arcanum.crossing");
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
    public ResourceLocation getRegistryName(Crossing c) {
        return ArcanumMod.rl("crossing/" + c.child.getPath());
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Crossing c, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, 4, 6).setStandardSlotBackground().addItemStack(Garden.seed(c.first, 1));
        builder.addSlot(RecipeIngredientRole.INPUT, 40, 6).setStandardSlotBackground().addItemStack(Garden.seed(c.second, 1));
        builder.addSlot(RecipeIngredientRole.CATALYST, 62, 6).setStandardSlotBackground().addItemStack(new ItemStack(Items.BRUSH));
        builder.addSlot(RecipeIngredientRole.OUTPUT, 116, 6).setOutputSlotBackground().addItemStack(Garden.seed(c.child, 1));
        builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).addItemStack(arcanum.content.EssenceCrystalItem.of(c.child));
        builder.addInvisibleIngredients(RecipeIngredientRole.CATALYST).addItemStack(new ItemStack(Reg.LIVING_SOIL_ITEM.get()));
    }

    @Override
    public void draw(Crossing c, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        plus.draw(g, 24, 8);
        arrow.draw(g, 84, 6);
        Component text = Component.translatable("jei.arcanum.crossing.chance", Math.round(GardenMath.novelty(1, 1) * 100), Math.round(GardenMath.novelty(GardenMath.BEST, GardenMath.BEST) * 100));
        var font = Minecraft.getInstance().font;
        float k = Math.min(1, (W - 8f) / font.width(text));
        g.pose().pushPose();
        g.pose().translate(W / 2f - font.width(text) * k / 2, 33, 0);
        g.pose().scale(k, k, 1);
        g.drawString(font, text, 0, 0, 0xFF4A3B2A, false);
        g.pose().popPose();
    }
}
