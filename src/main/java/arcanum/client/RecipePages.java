package arcanum.client;

import arcanum.content.CrucibleRecipe;
import arcanum.core.Reg;
import arcanum.research.PlayerKnowledge;
import arcanum.runic.RunicRecipe;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Страницы-рецепты журнала (раздел 5.5 плана): верстак, печи и тигель.
 * Тег-ингредиенты перебираются раз в секунду. Неизвестные игроку эссенции показываются серым «?».
 * Рисует внутри ножниц журнала; подсказку под курсором экран выводит сам после снятия ножниц.
 */
final class RecipePages {
    private static final int SLOT = 18;
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_INK_SOFT = 0xFF6B5B45;
    private static final int COL_UNKNOWN = 0xFF8C8272;

    private final Minecraft mc = Minecraft.getInstance();
    private final Font font = mc.font;
    private final int mouseX, mouseY;
    private final boolean mouseActive;
    /** Подсказка под курсором, собранная за кадр. */
    List<Component> tooltip;

    RecipePages(int mouseX, int mouseY, boolean mouseActive) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.mouseActive = mouseActive;
    }

    /** Один рецепт по id. Возвращает новую координату y. */
    int recipe(GuiGraphics g, ResourceLocation id, int x, int y, int w, PlayerKnowledge k) {
        RecipeHolder<?> holder = mc.level.getRecipeManager().byKey(id).orElse(null);
        if (holder == null) {
            return text(g, Component.translatable("gui.arcanum.recipe.missing", id.toString()), x, y, COL_UNKNOWN);
        }
        Recipe<?> recipe = holder.value();
        if (recipe instanceof CrucibleRecipe crucible) {
            y = text(g, Component.translatable("gui.arcanum.recipe.crucible"), x, y, COL_INK_SOFT);
            return crucibleRow(g, crucible, x, y, w, k);
        }
        if (recipe instanceof RunicRecipe runic) {
            y = text(g, Component.translatable("gui.arcanum.recipe.runic"), x, y, COL_INK_SOFT);
            return runicGrid(g, runic, x, y, k);
        }
        if (recipe instanceof arcanum.ritual.AltarRecipe altar) {
            y = text(g, Component.translatable("gui.arcanum.recipe.altar"), x, y, COL_INK_SOFT);
            return altarRows(g, altar, x, y, k);
        }
        if (recipe instanceof CraftingRecipe crafting) {
            y = text(g, Component.translatable("gui.arcanum.recipe.crafting"), x, y, COL_INK_SOFT);
            return craftingGrid(g, crafting, x, y);
        }
        if (recipe instanceof AbstractCookingRecipe cooking) {
            y = text(g, Component.translatable("gui.arcanum.recipe.cooking"), x, y, COL_INK_SOFT);
            slot(g, cycle(cooking.getIngredients().get(0)), x, y);
            arrow(g, x + SLOT + 4, y);
            slot(g, result(cooking), x + SLOT + 24, y);
            return y + SLOT + 2;
        }
        // Прочие типы: ингредиенты в ряд и результат.
        int cx = x;
        for (Ingredient ing : recipe.getIngredients()) {
            if (ing.isEmpty()) continue;
            slot(g, cycle(ing), cx, y);
            cx += SLOT + 1;
        }
        arrow(g, cx + 3, y);
        slot(g, result(recipe), cx + 23, y);
        return y + SLOT + 2;
    }

    /** Все рецепты тигля, привязанные к записи журнала, — по строке на рецепт. */
    int crucibleList(GuiGraphics g, ResourceLocation research, int x, int y, int w, PlayerKnowledge k) {
        List<RecipeHolder<CrucibleRecipe>> list = new ArrayList<>();
        for (RecipeHolder<CrucibleRecipe> h : mc.level.getRecipeManager().getAllRecipesFor(Reg.CRUCIBLE_TYPE.get())) {
            if (h.value().research().map(research::equals).orElse(false)) list.add(h);
        }
        if (list.isEmpty()) return text(g, Component.translatable("gui.arcanum.recipe.none"), x, y, COL_UNKNOWN);
        // Сначала рецепты на известные эссенции, затем по id — порядок не прыгает между кадрами.
        list.sort(Comparator.<RecipeHolder<CrucibleRecipe>>comparingInt(h -> knownShare(h.value(), k)).reversed()
                .thenComparing(h -> h.id().toString()));
        y = text(g, Component.translatable("gui.arcanum.recipe.crucible_list", list.size()), x, y, COL_INK_SOFT);
        for (RecipeHolder<CrucibleRecipe> h : list) y = crucibleRow(g, h.value(), x, y, w, k);
        return y;
    }

    /** Постройка машины (п. 4.136): слева она складывается слой за слоем, справа — сколько каких блоков; подсказка — под курсором. */
    int build(GuiGraphics g, ResourceLocation id, int x, int y, int w) {
        arcanum.machine.MachineKind kind = null;
        for (var m : arcanum.machine.MachineKind.values()) if (m.id.equals(id.getPath())) kind = m;
        if (kind == null) return text(g, Component.translatable("gui.arcanum.recipe.missing", id.toString()), x, y, COL_UNKNOWN);
        y = text(g, Component.translatable("gui.arcanum.build.title", arcanum.machine.MachinePattern.of(kind).plan.blocks()), x, y, COL_INK_SOFT);
        int side = 96;
        g.blitSprite(arcanum.ArcanumMod.rl("bestiary_frame"), x, y, side, side);
        UiMotion.scissor(g, x + 3, y + 3, x + side - 3, y + side - 3);
        BuildPicture.draw(g, kind, x + side / 2f, y + side / 2f + 3, kind.height == 4 ? 15.5f : 17.5f);
        g.disableScissor();
        List<ItemStack> need = arcanum.machine.MachinePattern.of(kind).materials();
        int left = x + side + 8, cols = Math.max(1, Math.min(3, (w - side - 8) / (SLOT + 4)));
        for (int i = 0; i < need.size(); i++) {
            List<ItemStack> all = arcanum.machine.MachinePattern.of(kind).choices(i);
            slot(g, all.get((int) ((Util.getMillis() / 1000) % all.size())), left + i % cols * (SLOT + 4), y + i / cols * (SLOT + 4));
        }
        int ty = y + ((need.size() + cols - 1) / cols) * (SLOT + 4) + 2;
        slot(g, new ItemStack(Reg.ARCHITECT_MALLET.get()), left, ty);
        arrow(g, left + SLOT + 3, ty);
        slot(g, new ItemStack(arcanum.machine.MachinePattern.block(kind)), left + SLOT + 24, ty);
        return Math.max(y + side, ty + SLOT) + 3;
    }

    // ---------- Части ----------

    private int crucibleRow(GuiGraphics g, CrucibleRecipe r, int x, int y, int w, PlayerKnowledge k) {
        slot(g, cycle(r.catalyst()), x, y);
        int cx = x + SLOT + 4;
        g.drawString(font, "+", cx, y + 5, COL_INK_SOFT, false);
        cx += 8;
        for (Map.Entry<ResourceLocation, Integer> e : r.essences().sorted()) {
            cx = essenceChip(g, e.getKey(), e.getValue(), cx, y + 5, k) + 4;
        }
        arrow(g, cx, y);
        slot(g, r.result(), cx + 20, y);
        return y + SLOT + 2;
    }

    private int craftingGrid(GuiGraphics g, CraftingRecipe recipe, int x, int y) {
        List<Ingredient> ings = recipe.getIngredients();
        int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 3;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int i = row * width + col;
                ItemStack stack = col < width && i < ings.size() ? cycle(ings.get(i)) : ItemStack.EMPTY;
                slot(g, stack, x + col * SLOT, y + row * SLOT);
            }
        }
        arrow(g, x + 3 * SLOT + 6, y + SLOT);
        slot(g, result(recipe), x + 3 * SLOT + 26, y + SLOT);
        return y + 3 * SLOT + 2;
    }

    /** Рунический рецепт: сетка, результат; ниже — эфир из посоха и кристаллы. */
    private int runicGrid(GuiGraphics g, RunicRecipe recipe, int x, int y, PlayerKnowledge k) {
        List<Ingredient> ings = recipe.pattern().ingredients();
        int width = recipe.pattern().width(), height = recipe.pattern().height();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                ItemStack stack = col < width && row < height ? cycle(ings.get(row * width + col)) : ItemStack.EMPTY;
                slot(g, stack, x + col * SLOT, y + row * SLOT);
            }
        }
        arrow(g, x + 3 * SLOT + 6, y + SLOT);
        slot(g, recipe.result(), x + 3 * SLOT + 26, y + SLOT);
        int cx = x + 3 * SLOT + 50;
        int cy = y + 4;
        if (recipe.ether() > 0f) {
            g.drawString(font, Component.translatable("gui.arcanum.runic.ether", String.format("%.0f", recipe.ether())), cx, cy, COL_INK, false);
            cy += 12;
        }
        for (Map.Entry<ResourceLocation, Integer> e : recipe.crystals().sorted()) {
            essenceChip(g, e.getKey(), e.getValue(), cx, cy, k);
            cy += 11;
        }
        return y + 3 * SLOT + 2;
    }

    /** Рецепт алтаря: основа, компоненты (до 6 в ряд), результат; ниже — эссенции и сложность. */
    private int altarRows(GuiGraphics g, arcanum.ritual.AltarRecipe recipe, int x, int y, PlayerKnowledge k) {
        slot(g, cycle(recipe.center()), x, y);
        int cx = x + SLOT + 4;
        g.drawString(font, "+", cx, y + 5, COL_INK_SOFT, false);
        cx += 8;
        int rowStart = cx, cy = y, n = 0;
        for (Ingredient ing : recipe.components()) {
            if (n > 0 && n % 6 == 0) {
                cx = rowStart;
                cy += SLOT + 1;
            }
            slot(g, cycle(ing), cx, cy);
            cx += SLOT + 1;
            n++;
        }
        int resultX = rowStart + Math.min(6, Math.max(1, n)) * (SLOT + 1);
        arrow(g, resultX, y);
        // У наложения свойств результат — тот же предмет, что сейчас показан в центре, со свойством.
        List<ItemStack> examples = recipe.examples();
        ItemStack shown = examples.isEmpty() ? ItemStack.EMPTY : examples.get((int) ((Util.getMillis() / 1000) % examples.size()));
        slot(g, shown, resultX + 20, y);
        if (recipe.effect().isPresent()) {
            cy = text(g, Component.translatable("gui.arcanum.altar.effect",
                    Component.translatable(arcanum.ritual.RitualEffects.translationKey(recipe.effect().get()))), x, cy + SLOT + 3, COL_INK_SOFT) - SLOT - 3;
        }
        if (recipe.infusion().isPresent()) {
            var inf = arcanum.infusion.Infusion.byId(recipe.infusion().get());
            if (inf != null) cy = text(g, Component.translatable("gui.arcanum.altar.infusion", Component.translatable(inf.translationKey())), x, cy + SLOT + 3, COL_INK_SOFT) - SLOT - 3;
        }
        cy += SLOT + 3;
        int ex = x;
        for (Map.Entry<ResourceLocation, Integer> e : recipe.essences().sorted()) {
            ex = essenceChip(g, e.getKey(), e.getValue(), ex, cy, k) + 4;
        }
        cy += 12;
        cy = text(g, Component.translatable("gui.arcanum.altar.difficulty", recipe.difficulty()), x, cy, COL_INK);
        if (recipe.discharge()) cy = text(g, Component.translatable("gui.arcanum.altar.discharge"), x, cy, COL_INK_SOFT);
        return cy;
    }

    /** Цветной квадрат и количество; имя — в подсказке. Возвращает правый край. */
    private int essenceChip(GuiGraphics g, ResourceLocation id, int amount, int x, int y, PlayerKnowledge k) {
        int right = EssenceChips.draw(g, font, id, amount, x, y, k, COL_INK);
        if (hover(x, y - 1, right - x, EssenceChips.HEIGHT)) tooltip = List.of(EssenceChips.name(id, k));
        return right;
    }

    private void slot(GuiGraphics g, ItemStack stack, int x, int y) {
        PaperUi.slot(g, x + 1, y + 1);
        if (stack.isEmpty()) return;
        g.renderItem(stack, x + 1, y + 1);
        g.renderItemDecorations(font, stack, x + 1, y + 1);
        if (hover(x, y, SLOT, SLOT)) tooltip = Screen.getTooltipFromItem(mc, stack);
    }

    private void arrow(GuiGraphics g, int x, int y) {
        UiShapes.image(g, "book_arrow", x + 0.5f, y + 5f, 18f, 18f * 9 / 21, 0xFFFFFFFF); // росчерк пера вместо знака шрифта
    }

    private int text(GuiGraphics g, Component c, int x, int y, int color) {
        g.drawString(font, c, x, y, color, false);
        return y + 11;
    }

    private boolean hover(int x, int y, int w, int h) {
        return mouseActive && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private ItemStack result(Recipe<?> recipe) {
        return recipe.getResultItem(mc.level.registryAccess());
    }

    /** Тег-ингредиент: варианты по очереди, раз в секунду. */
    private static ItemStack cycle(Ingredient ing) {
        ItemStack[] items = ing.getItems();
        if (items.length == 0) return ItemStack.EMPTY;
        return items[(int) ((Util.getMillis() / 1000) % items.length)];
    }

    private static int knownShare(CrucibleRecipe r, PlayerKnowledge k) {
        int known = 0;
        for (ResourceLocation id : r.essences().map().keySet()) if (k.knownEssences.contains(id)) known++;
        return known == r.essences().map().size() ? 1 : 0;
    }
}
