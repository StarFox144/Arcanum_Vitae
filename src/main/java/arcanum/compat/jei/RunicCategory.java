package arcanum.compat.jei;

import arcanum.client.ClientHooks;
import arcanum.client.EssenceChips;
import arcanum.core.Reg;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry;
import arcanum.research.ResearchManager;
import arcanum.runic.RunicRecipe;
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
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;
import java.util.Map;

/** Категория JEI «Рунический верстак»: сетка 3×3, результат, эфир из посоха и кристаллы эссенций. */
final class RunicCategory implements IRecipeCategory<RecipeHolder<RunicRecipe>> {
    private static final int W = 150, H = 66;
    private static final int CHIP_X = 112;
    private static final int INK = 0xFF404040;

    private final IDrawable icon;
    private final IDrawableStatic arrow;

    RunicCategory(IGuiHelper gui) {
        this.icon = gui.createDrawableItemLike(Reg.RUNIC_WORKBENCH.get());
        this.arrow = gui.getRecipeArrow();
    }

    @Override
    public RecipeType<RecipeHolder<RunicRecipe>> getRecipeType() {
        return ArcanumJeiPlugin.RUNIC;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("block.arcanum.runic_workbench");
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
    public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<RunicRecipe> holder, IFocusGroup focuses) {
        RunicRecipe r = holder.value();
        List<Ingredient> ings = r.pattern().ingredients();
        int width = r.pattern().width(), height = r.pattern().height();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                var slot = builder.addSlot(RecipeIngredientRole.INPUT, 1 + col * 18, 1 + row * 18).setStandardSlotBackground();
                if (col < width && row < height) slot.addIngredients(ings.get(row * width + col));
            }
        }
        builder.addSlot(RecipeIngredientRole.OUTPUT, 89, 19).addItemStack(r.result()).setOutputSlotBackground();
    }

    @Override
    public void draw(RecipeHolder<RunicRecipe> holder, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        Font font = Minecraft.getInstance().font;
        PlayerKnowledge k = ClientHooks.knowledge;
        RunicRecipe r = holder.value();
        arrow.draw(g, 62, 19);
        if (r.ether() > 0f) g.drawString(font, Component.translatable("gui.arcanum.runic.ether", String.format("%.0f", r.ether())), 58, 6, INK, false);
        List<Map.Entry<ResourceLocation, Integer>> crystals = r.crystals().sorted();
        for (int i = 0; i < crystals.size(); i++) {
            EssenceChips.draw(g, font, crystals.get(i).getKey(), crystals.get(i).getValue(), CHIP_X, 2 + i * 10, k, INK);
        }
        r.research().ifPresent(id -> {
            boolean done = k.isDone(id);
            Component line = Component.translatable(done ? "jei.arcanum.research_done" : "jei.arcanum.research_needed", researchName(id));
            g.drawString(font, font.plainSubstrByWidth(line.getString(), W), 0, H - 9, done ? 0xFF3A7A36 : 0xFF9A3B2E, false);
        });
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, RecipeHolder<RunicRecipe> holder, IRecipeSlotsView slots, double mouseX, double mouseY) {
        PlayerKnowledge k = ClientHooks.knowledge;
        Font font = Minecraft.getInstance().font;
        List<Map.Entry<ResourceLocation, Integer>> crystals = holder.value().crystals().sorted();
        for (int i = 0; i < crystals.size(); i++) {
            var e = crystals.get(i);
            int y = 2 + i * 10;
            int w = EssenceChips.width(font, e.getKey(), e.getValue(), k);
            if (mouseX >= CHIP_X && mouseX < CHIP_X + w && mouseY >= y - 1 && mouseY < y + EssenceChips.HEIGHT) {
                tooltip.add(EssenceChips.name(e.getKey(), k));
                return;
            }
        }
    }

    private static Component researchName(ResourceLocation id) {
        Minecraft mc = Minecraft.getInstance();
        ResearchEntry entry = mc.level == null ? null : ResearchManager.entries(mc.level).get(id);
        return entry == null ? Component.literal(id.toString()) : Component.translatable(entry.titleKey());
    }
}
