package arcanum.compat.jei;

import arcanum.client.ClientHooks;
import arcanum.client.EssenceChips;
import arcanum.content.CrucibleRecipe;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry;
import arcanum.research.ResearchManager;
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
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.List;
import java.util.Map;

/**
 * Категория JEI «Тигель»: катализатор слева, эссенции раствора в середине (до 3 в ряд, 2 ряда), результат справа.
 * Под рецептом — запись журнала, без которой он не сработает. Неизвестные игроку эссенции — серые «?».
 */
final class CrucibleCategory implements IRecipeCategory<RecipeHolder<CrucibleRecipe>> {
    private static final int W = 150, H = 46;
    private static final int CHIPS_X = 26, CHIPS_W = 94, CHIP_ROW = 12, PER_ROW = 3;
    private static final int INK = 0xFF404040;

    private final IDrawable icon;
    private final IDrawableStatic arrow;

    CrucibleCategory(IGuiHelper gui) {
        this.icon = gui.createDrawableItemLike(Items.CAULDRON);
        this.arrow = gui.getRecipeArrow();
    }

    @Override
    public RecipeType<RecipeHolder<CrucibleRecipe>> getRecipeType() {
        return ArcanumJeiPlugin.CRUCIBLE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("jei.arcanum.crucible");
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
    public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<CrucibleRecipe> holder, IFocusGroup focuses) {
        CrucibleRecipe r = holder.value();
        builder.addSlot(RecipeIngredientRole.CATALYST, 1, 7).addIngredients(r.catalyst()).setStandardSlotBackground();
        builder.addSlot(RecipeIngredientRole.OUTPUT, W - 17, 7).addItemStack(r.result()).setOutputSlotBackground();
    }

    @Override
    public void draw(RecipeHolder<CrucibleRecipe> holder, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PlayerKnowledge k = ClientHooks.knowledge;
        CrucibleRecipe r = holder.value();
        List<Map.Entry<ResourceLocation, Integer>> list = r.essences().sorted();
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            EssenceChips.draw(g, font, e.getKey(), e.getValue(), chipX(i), chipY(i), k, INK);
        }
        arrow.draw(g, W - 42, 7);
        r.research().ifPresent(id -> {
            boolean done = k.isDone(id);
            Component line = Component.translatable(done ? "jei.arcanum.research_done" : "jei.arcanum.research_needed", researchName(id));
            g.drawString(font, font.plainSubstrByWidth(line.getString(), W), 0, H - 9, done ? 0xFF3A7A36 : 0xFF9A3B2E, false);
        });
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, RecipeHolder<CrucibleRecipe> holder, IRecipeSlotsView slots, double mouseX, double mouseY) {
        PlayerKnowledge k = ClientHooks.knowledge;
        Font font = Minecraft.getInstance().font;
        List<Map.Entry<ResourceLocation, Integer>> list = holder.value().essences().sorted();
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            int x = chipX(i), y = chipY(i);
            int w = EssenceChips.width(font, e.getKey(), e.getValue(), k);
            if (mouseX >= x && mouseX < x + w && mouseY >= y - 1 && mouseY < y + EssenceChips.HEIGHT) {
                tooltip.add(EssenceChips.name(e.getKey(), k));
                return;
            }
        }
    }

    private static int chipX(int i) {
        return CHIPS_X + (i % PER_ROW) * (CHIPS_W / PER_ROW);
    }

    private static int chipY(int i) {
        return 4 + (i / PER_ROW) * CHIP_ROW;
    }

    private static Component researchName(ResourceLocation id) {
        Minecraft mc = Minecraft.getInstance();
        ResearchEntry entry = mc.level == null ? null : ResearchManager.entries(mc.level).get(id);
        return entry == null ? Component.literal(id.toString()) : Component.translatable(entry.titleKey());
    }
}
