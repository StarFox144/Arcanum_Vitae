package arcanum.client;

import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * «Фишка» эссенции в рецепте: знак эссенции и количество, имя — во всплывающей подсказке.
 * Эссенция, которую игрок ещё не постиг, показывается серым знаком «?» — рецепт не раскрывает дерево раньше времени.
 * Общая для журнала и для JEI.
 */
public final class EssenceChips {
    private EssenceChips() {}

    public static final int HEIGHT = 9;
    private static final int COL_UNKNOWN = 0xFF8C8272;

    public static String label(ResourceLocation id, int amount, PlayerKnowledge k) {
        return "×" + amount;
    }

    public static int width(Font font, ResourceLocation id, int amount, PlayerKnowledge k) {
        return 10 + font.width(label(id, amount, k));
    }

    /** Рисует фишку, возвращает её правый край. */
    public static int draw(GuiGraphics g, Font font, ResourceLocation id, int amount, int x, int y, PlayerKnowledge k, int ink) {
        boolean known = k.knownEssences.contains(id);
        EssenceIcons.draw(g, known ? id : null, x, y - 1);
        String label = label(id, amount, k);
        g.drawString(font, label, x + 10, y, known ? ink : COL_UNKNOWN, false);
        return x + 10 + font.width(label);
    }

    public static Component name(ResourceLocation id, PlayerKnowledge k) {
        return k.knownEssences.contains(id) ? Essences.name(id)
                : Component.translatable("tooltip.arcanum.unknown").withStyle(ChatFormatting.GRAY);
    }
}
