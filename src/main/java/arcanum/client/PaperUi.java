package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.research.ResearchLogic;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Интерфейс в стиле «старая бумага + чернила» (27.1; веха «Арт», п. 4.38): спрайты GUI-атласа из
 * {@code textures/gui/sprites} — лист пергамента с двойной чернильной рамкой (nine-slice), слоты, узлы журнала.
 */
public final class PaperUi {
    private PaperUi() {}

    public static final ResourceLocation PAPER = ArcanumMod.rl("paper");
    public static final ResourceLocation SLOT = ArcanumMod.rl("slot");
    public static final ResourceLocation SLOT_RESULT = ArcanumMod.rl("slot_result");
    public static final ResourceLocation WARP_EYE = ArcanumMod.rl("warp_eye");
    /** Рамка листа уходит на 8 пикселей наружу от содержимого: чернила ложатся по краю, текст их не задевает. */
    public static final int MARGIN = 8;

    /** Лист под содержимым x…x+w, y…y+h. */
    public static void panel(GuiGraphics g, int x, int y, int w, int h) {
        panel(g, x, y, w, h, MARGIN);
    }

    /** То же с другим отступом: при 5 чернильная рамка ложится вплотную к содержимому (журналу некуда расти вниз). */
    public static void panel(GuiGraphics g, int x, int y, int w, int h, int margin) {
        g.blitSprite(PAPER, x - margin, y - margin, w + 2 * margin, h + 2 * margin);
    }

    /** Лента под название окна: красная ткань с вырезанными концами; подпись — светлая (п. 4.43). */
    public static void ribbon(GuiGraphics g, net.minecraft.client.gui.Font font, net.minecraft.network.chat.Component title, int x, int y) {
        int w = font.width(title) + 22;
        g.blitSprite(ArcanumMod.rl("ribbon"), x, y, w, 14);
        g.drawString(font, title, x + 11, y + 3, 0xFFF4E6C8, true);
    }

    /** Чернильный разделитель с завитками на концах и ромбом посередине. */
    public static void divider(GuiGraphics g, int x, int y, int w) {
        g.blitSprite(ArcanumMod.rl("divider"), x, y - 3, w, 7);
        // Середина nine-slice повторяется плиткой — ромб рисуется отдельно, один раз.
        if (w >= 40) g.blitSprite(ArcanumMod.rl("divider_gem"), x + w / 2 - 4, y - 3, 9, 7);
    }

    /** Вставка тёмного пергамента — под инвентарь игрока. */
    public static void inset(GuiGraphics g, int x, int y, int w, int h) {
        g.setColor(0.86f, 0.8f, 0.7f, 1f);
        g.blitSprite(ArcanumMod.rl("paper_plain"), x, y, w, h);
        g.setColor(1f, 1f, 1f, 1f);
    }

    /** Бледная иллюстрация (рунный круг, наковальня, роза ветров, печать) с центром в (cx, cy). */
    public static void sketch(GuiGraphics g, String name, int cx, int cy, int w, int h) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blitSprite(ArcanumMod.rl(name), cx - w / 2, cy - h / 2, w, h);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    /** Слот предмета 16×16 в (x, y). */
    public static void slot(GuiGraphics g, int x, int y) {
        g.blitSprite(SLOT, x - 1, y - 1, 18, 18);
    }

    public static void resultSlot(GuiGraphics g, int x, int y) {
        g.blitSprite(SLOT_RESULT, x - 5, y - 5, 26, 26);
    }

    /** Узел записи журнала размером 22 с рамкой 2: набросок (видна), чернила (доступна), золото с сургучом (изучена). */
    public static void node(GuiGraphics g, ResearchLogic.State state, int x, int y) {
        String name = switch (state) {
            case DONE -> "node_done";
            case AVAILABLE -> "node_available";
            default -> "node_visible";
        };
        g.blitSprite(ArcanumMod.rl(name), x - 2, y - 2, 26, 26);
    }
}
