package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.research.ResearchLogic;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/**
 * Интерфейс в стиле «старая бумага + чернила» (27.1; веха «Арт», п. 4.38): спрайты GUI-атласа из
 * {@code textures/gui/sprites} — лист пергамента с двойной чернильной рамкой (nine-slice), слоты, узлы журнала. Рисует их {@code tools/GenUi.py} (п. 4.119).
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

    /** Чернильный росчерк с завитками на концах и камнем в оправе посередине. */
    public static void divider(GuiGraphics g, int x, int y, int w) {
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blitSprite(ArcanumMod.rl("divider"), x, y - 4, w, 9);
        // Середина nine-slice повторяется плиткой — камень рисуется отдельно, один раз.
        if (w >= 60) g.blitSprite(ArcanumMod.rl("divider_gem"), x + w / 2 - 8, y - 4, 17, 9);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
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

    /** Вставка под инвентарь окна: место под подпись над первым рядом, по середине верхнего края — камень (п. 4.119). */
    public static void inventory(GuiGraphics g, int x, int invY, int w) {
        inset(g, x, invY - 14, w, 90);
        UiShapes.image(g, "divider_gem", x + w / 2 - 8, invY - 18, 17, 9, 0xFFFFFFFF);
    }

    /**
     * Края листа с прокруткой: строки тают у рамки, а уголки листа рисуются поверх текста. x, y, w, h — содержимое,
     * margin — тот же, что у {@link #panel}.
     */
    public static void edges(GuiGraphics g, int x, int y, int w, int h, int margin, boolean above, boolean below) {
        int paper = 0xEADDB8, fade = 12;
        g.pose().pushPose();
        g.pose().translate(0, 0, 360); // выше значков предметов и моделей бестиария
        if (above) {
            // у самой рамки строка уже невидима: под уголком от неё оставались бы обрезанные буквы
            g.fill(x, y, x + w, y + 5, 0xFF000000 | paper);
            g.fillGradient(x, y + 5, x + w, y + 5 + fade, 0xFF000000 | paper, paper);
        }
        if (below) {
            g.fill(x, y + h - 5, x + w, y + h, 0xFF000000 | paper);
            g.fillGradient(x, y + h - 5 - fade, x + w, y + h - 5, paper, 0xFF000000 | paper);
        }
        float c = 16f, u = c / 128f, x0 = x - margin, y0 = y - margin, x1 = x + w + margin - c, y1 = y + h + margin - c;
        if (above) {
            UiShapes.part(g, "paper", x0, y0, c, c, 0f, 0f, u, u, 0xFFFFFFFF);
            UiShapes.part(g, "paper", x1, y0, c, c, 1f - u, 0f, 1f, u, 0xFFFFFFFF);
        }
        if (below) {
            UiShapes.part(g, "paper", x0, y1, c, c, 0f, 1f - u, u, 1f, 0xFFFFFFFF);
            UiShapes.part(g, "paper", x1, y1, c, c, 1f - u, 1f - u, 1f, 1f, 0xFFFFFFFF);
        }
        g.pose().popPose();
    }

    /**
     * Строка в отведённой ширине (п. 4.120): длинная сжимается, но не мельче 0,72, а что и тогда не влезло — с
     * многоточием. Русские подписи длиннее английских, обрезанных слов быть не должно. Возвращает занятую ширину.
     */
    public static int fitted(GuiGraphics g, Font font, Component text, int x, int y, int maxW, int color, boolean shadow) {
        int w = font.width(text);
        if (w <= maxW) {
            g.drawString(font, text, x, y, color, shadow);
            return w;
        }
        float s = Math.max(0.72f, maxW / (float) w);
        FormattedCharSequence line = text.getVisualOrderText();
        if (w * s > maxW + 0.5f) {
            var cut = font.substrByWidth(text, (int) (maxW / s) - font.width("…"));
            line = Language.getInstance().getVisualOrder(FormattedText.composite(cut, FormattedText.of("…")));
        }
        scaled(g, font, line, x, y + 4f * (1f - s), s, color, shadow);
        return maxW;
    }

    /** Абзац в прямоугольнике w×h: если строк слишком много, шрифт мельчает (не мельче 0,7). Возвращает занятую высоту. */
    public static int block(GuiGraphics g, Font font, Component text, int x, int y, int w, int h, int color) {
        float s = 1f;
        var lines = font.split(text, w);
        while (lines.size() * 9 * s > h && s > 0.7f) {
            s -= 0.05f;
            lines = font.split(text, (int) (w / s));
        }
        float at = y;
        for (var line : lines) {
            if (at + 8 * s > y + h + 1) break;
            if (s == 1f) g.drawString(font, line, x, (int) at, color, false);
            else scaled(g, font, line, x, at, s, color, false);
            at += 9 * s;
        }
        return Math.round(at) - y;
    }

    private static void scaled(GuiGraphics g, Font font, FormattedCharSequence line, float x, float y, float s, int color, boolean shadow) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0f);
        g.pose().scale(s, s, 1f);
        g.drawString(font, line, 0, 0, color, shadow);
        g.pose().popPose();
    }

    /** Слот предмета 16×16 в (x, y). */
    public static void slot(GuiGraphics g, int x, int y) {
        g.blitSprite(SLOT, x - 1, y - 1, 18, 18);
    }

    /** Подсветка гнезда под мышью: тёплое сияние от краёв вместо ванильного белого квадрата (п. 4.119). */
    public static void slotHover(GuiGraphics g, net.minecraft.world.inventory.Slot slot) {
        if (!slot.isHighlightable()) return;
        g.pose().pushPose();
        g.pose().translate(0f, 0f, 200f);
        UiShapes.image(g, "slot_hover", slot.x - 1, slot.y - 1, 18, 18, 0xFFFFFFFF);
        g.pose().popPose();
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
