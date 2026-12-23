package arcanum.compat.jei;

import arcanum.client.ClientHooks;
import arcanum.client.EssenceChips;
import arcanum.client.PaperUi;
import arcanum.core.Reg;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry;
import arcanum.research.ResearchManager;
import arcanum.ritual.AltarRecipe;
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

import java.util.List;
import java.util.Map;

/**
 * Категория JEI «Ритуальный алтарь»: основа в центре, компоненты по кругу (до 12), результат справа;
 * под ними — эссенции, сложность и нужная запись журнала.
 */
final class AltarCategory implements IRecipeCategory<RecipeHolder<AltarRecipe>> {
    private static final int W = 176, H = 110;
    private static final int CX = 40, CY = 36, RADIUS = 30;
    private static final int CHIPS_Y = 80, PER_ROW = 4, CHIP_W = 42;
    /** Правая колонка: сложность и действие ритуала под результатом. */
    private static final int TEXT_X = 86, TEXT_W = W - TEXT_X;
    private static final int INK = 0xFF404040;

    private final IDrawable icon;
    private final IDrawableStatic arrow;

    AltarCategory(IGuiHelper gui) {
        this.icon = gui.createDrawableItemLike(Reg.RITUAL_MATRIX_ITEM.get());
        this.arrow = gui.getRecipeArrow();
    }

    @Override
    public RecipeType<RecipeHolder<AltarRecipe>> getRecipeType() {
        return ArcanumJeiPlugin.ALTAR;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("jei.arcanum.altar");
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
    public void setRecipe(IRecipeLayoutBuilder builder, RecipeHolder<AltarRecipe> holder, IFocusGroup focuses) {
        AltarRecipe r = holder.value();
        builder.addSlot(RecipeIngredientRole.INPUT, CX - 8, CY - 8).addIngredients(r.center()).setStandardSlotBackground();
        int n = r.components().size();
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n - Math.PI / 2;
            int x = CX - 8 + (int) Math.round(Math.cos(a) * RADIUS);
            int y = CY - 8 + (int) Math.round(Math.sin(a) * RADIUS);
            builder.addSlot(RecipeIngredientRole.INPUT, x, y).addIngredients(r.components().get(i)).setStandardSlotBackground();
        }
        // у ритуала-действия (Очищение, Великий ритуал) предмета нет — пустого гнезда тоже
        if (!r.examples().isEmpty()) builder.addSlot(RecipeIngredientRole.OUTPUT, W - 22, CY - 18).addItemStacks(r.examples()).setOutputSlotBackground();
    }

    @Override
    public void draw(RecipeHolder<AltarRecipe> holder, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PlayerKnowledge k = ClientHooks.knowledge;
        AltarRecipe r = holder.value();
        if (!r.examples().isEmpty()) arrow.draw(g, W - 54, CY - 18);
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.altar.difficulty", r.difficulty()), TEXT_X, CY + 7, TEXT_W, INK, false);
        int ty = CY + 18, th = CHIPS_Y - 2 - ty;
        if (r.discharge()) PaperUi.block(g, font, Component.translatable("gui.arcanum.altar.discharge"), TEXT_X, ty, TEXT_W, th, 0xFF6A2A7A);
        if (r.effect().isPresent()) {
            var text = Component.translatable("gui.arcanum.altar.effect", Component.translatable(arcanum.ritual.RitualEffects.translationKey(r.effect().get())));
            PaperUi.block(g, font, text, TEXT_X, ty, TEXT_W, th, 0xFF2A6A3A);
        }
        List<Map.Entry<ResourceLocation, Integer>> list = r.essences().sorted();
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            EssenceChips.draw(g, font, e.getKey(), e.getValue(), chipX(i), chipY(i), k, INK);
        }
        r.research().ifPresent(id -> {
            boolean done = k.isDone(id);
            Component line = Component.translatable(done ? "jei.arcanum.research_done" : "jei.arcanum.research_needed", researchName(id));
            PaperUi.fitted(g, font, line, 0, H - 9, W, done ? 0xFF3A7A36 : 0xFF9A3B2E, false);
        });
    }

    @Override
    public void getTooltip(ITooltipBuilder tooltip, RecipeHolder<AltarRecipe> holder, IRecipeSlotsView slots, double mouseX, double mouseY) {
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
        return (i % PER_ROW) * CHIP_W;
    }

    private static int chipY(int i) {
        return CHIPS_Y + (i / PER_ROW) * 11;
    }

    private static Component researchName(ResourceLocation id) {
        Minecraft mc = Minecraft.getInstance();
        ResearchEntry entry = mc.level == null ? null : ResearchManager.entries(mc.level).get(id);
        return entry == null ? Component.literal(id.toString()) : Component.translatable(entry.titleKey());
    }
}
