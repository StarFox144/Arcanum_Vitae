package arcanum.client;

import arcanum.ArcanumMod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Путеводитель арканиста (п. 4.69) — книга в кожаном переплёте с латунными уголками, разворот из двух пергаментных
 * страниц. Первая страница — титул, дальше — оглавление (строки кликаются) и главы: каждая с новой страницы, абзацы
 * перетекают со страницы на страницу, над продолжением — колонтитул главы. Листать: стрелки внизу, колесо, ←/→,
 * PageUp/PageDown; красная закладка и Home — к оглавлению. Книга помнит разворот до конца сеанса.
 */
public class GuideScreen extends Screen {
    static final int BW = 324, BH = 204, PW = 150, PH = 188, LX = 9, RX = 165, PY = 8;
    static final int TX = 12, TW = 126, TOP = 12, BOTTOM = PH - 22, CONT_TOP = TOP + 12, ROW = 14;
    static final int INK = 0xFF3B2F20, FADED = 0xFF7A6A50, RED = 0xFF000000 | GuideBook.RED_INK;

    private static int lastSpread;
    private static String lastLang = "";

    private final long opened = net.minecraft.Util.getMillis();
    private GuideBook book;
    private final List<Page> pages = new ArrayList<>();
    private final List<Integer> chapterStart = new ArrayList<>();
    private int spread;
    private int bx, by;
    private ItemStack hovered = ItemStack.EMPTY;
    private Component hoveredText;

    sealed interface Elem permits Line, Head, Items, Tip, Toc {}

    record Line(FormattedCharSequence text, int color, boolean center) implements Elem {}

    record Head(ItemStack icon, List<FormattedCharSequence> title) implements Elem {}

    record Items(List<ItemStack> items) implements Elem {}

    record Tip(List<FormattedCharSequence> lines) implements Elem {}

    /** Строка оглавления: название главы — в одну или две строки, номер страницы — у последней. */
    record Toc(int chapter, List<FormattedCharSequence> title) implements Elem {}

    record Placed(int y, int h, Elem e) {}

    static final class Page {
        final List<Placed> elems = new ArrayList<>();
        final String header;
        final boolean title;

        Page(String header, boolean title) {
            this.header = header;
            this.title = title;
        }
    }

    public GuideScreen() {
        super(Component.translatable("item.arcanum.guide_book"));
    }

    /** Для отладочной сцены: открыть сразу на развороте. */
    static GuideScreen at(int spread) {
        lastSpread = spread;
        return new GuideScreen();
    }

    @Override
    protected void init() {
        book = GuideBook.load();
        layout();
        String lang = minecraft.getLanguageManager().getSelected();
        if (!lang.equals(lastLang)) {
            if (!lastLang.isEmpty()) lastSpread = 0;
            lastLang = lang;
        }
        spread = Mth.clamp(lastSpread, 0, spreads() - 1);
        bx = (width - BW) / 2;
        by = (height - BH) / 2;
    }

    /** Разворот, на котором начинается глава (отладочная сцена). */
    int spreadOf(String chapterId) {
        for (int i = 0; i < book.chapters.size(); i++) if (book.chapters.get(i).id().equals(chapterId)) return chapterStart.get(i) / 2;
        return 0;
    }

    void show(int to) {
        turn(to);
    }

    int spreads() {
        return Math.max(1, (pages.size() + 1) / 2);
    }

    int pageCount() {
        return pages.size();
    }

    // ---------- Вёрстка ----------

    private void layout() {
        pages.clear();
        chapterStart.clear();
        pages.add(new Page("", true));
        int n = book.chapters.size(), idx = 0;
        boolean first = true;
        while (idx < n || first) {
            Page p = new Page(first ? "" : book.contents, false);
            int y = first ? TOP + 18 : CONT_TOP;
            if (first) p.elems.add(new Placed(TOP, 12, new Line(GuideBook.heading(book.contents).getVisualOrderText(), RED, true)));
            for (; idx < n; idx++) {
                List<FormattedCharSequence> title = font.split(Component.literal(book.chapters.get(idx).title()), TW - 16 - font.width("000") - 8);
                int h = title.size() * 9 + 5;
                if (y + h > BOTTOM + 4) break;
                p.elems.add(new Placed(y, h, new Toc(idx, title)));
                y += h;
            }
            pages.add(p);
            first = false;
            // под последними строками оглавления — как листать
            if (idx >= n && !book.help.isEmpty()) {
                List<FormattedCharSequence> lines = font.split(GuideBook.markup(book.help), TW - 12);
                int h = lines.size() * 9 + 8;
                if (y + 8 + h <= BOTTOM) p.elems.add(new Placed(y + 8, h, new Tip(lines)));
            }
        }
        for (GuideBook.Chapter c : book.chapters) {
            chapterStart.add(pages.size());
            layoutChapter(c);
        }
    }

    private void layoutChapter(GuideBook.Chapter c) {
        Page p = new Page("", false);
        pages.add(p);
        List<FormattedCharSequence> title = font.split(GuideBook.heading(c.title()), TW - 22);
        int hh = Math.max(18, title.size() * 10) + 8;
        p.elems.add(new Placed(TOP, hh, new Head(c.icon(), title)));
        int y = TOP + hh + 4;
        for (JsonElement e : c.content()) {
            if (e.isJsonPrimitive()) {
                for (FormattedCharSequence line : font.split(GuideBook.markup(e.getAsString()), TW)) {
                    if (y + 9 > BOTTOM) {
                        p = next(c);
                        y = CONT_TOP;
                    }
                    p.elems.add(new Placed(y, 9, new Line(line, INK, false)));
                    y += 9;
                }
                y += 4;
                continue;
            }
            JsonObject o = e.getAsJsonObject();
            if (o.has("h")) {
                List<FormattedCharSequence> lines = font.split(GuideBook.heading(o.get("h").getAsString()), TW);
                if (y + lines.size() * 10 + 20 > BOTTOM) { // подзаголовок не остаётся один внизу страницы
                    p = next(c);
                    y = CONT_TOP;
                } else if (y > CONT_TOP) {
                    y += 3;
                }
                for (FormattedCharSequence line : lines) {
                    p.elems.add(new Placed(y, 10, new Line(line, RED, false)));
                    y += 10;
                }
                y += 1;
            } else if (o.has("items")) {
                List<ItemStack> row = new ArrayList<>();
                for (JsonElement id : o.getAsJsonArray("items")) row.add(GuideBook.item(id.getAsString()));
                for (int i = 0; i < row.size(); i += 7) {
                    if (y + 20 > BOTTOM) {
                        p = next(c);
                        y = CONT_TOP;
                    }
                    p.elems.add(new Placed(y, 20, new Items(row.subList(i, Math.min(row.size(), i + 7)))));
                    y += 21;
                }
                y += 2;
            } else if (o.has("tip")) {
                List<FormattedCharSequence> lines = font.split(GuideBook.markup(o.get("tip").getAsString()), TW - 12);
                int h = lines.size() * 9 + 8;
                if (y + h > BOTTOM) {
                    p = next(c);
                    y = CONT_TOP;
                }
                p.elems.add(new Placed(y, h, new Tip(lines)));
                y += h + 5;
            }
        }
    }

    private Page next(GuideBook.Chapter c) {
        Page p = new Page(c.title(), false);
        pages.add(p);
        return p;
    }

    // ---------- Листание ----------

    private void turn(int to) {
        to = Mth.clamp(to, 0, spreads() - 1);
        if (to == spread) return;
        spread = to;
        lastSpread = to;
        UiMotion.page();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        switch (key) {
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_PAGE_DOWN -> turn(spread + 1);
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_PAGE_UP -> turn(spread - 1);
            case GLFW.GLFW_KEY_HOME -> turn(0);
            case GLFW.GLFW_KEY_END -> turn(spreads() - 1);
            default -> {
                if (minecraft != null && minecraft.options.keyInventory.matches(key, scan)) {
                    onClose();
                    return true;
                }
                return super.keyPressed(key, scan, mods);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (dy != 0) turn(spread + (dy < 0 ? 1 : -1));
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            if (spread > 0 && inPrev(mx, my)) {
                turn(spread - 1);
                return true;
            }
            if (spread < spreads() - 1 && inNext(mx, my)) {
                turn(spread + 1);
                return true;
            }
            if (inMark(mx, my)) {
                turn(0);
                return true;
            }
            for (int side = 0; side < 2; side++) {
                int index = spread * 2 + side;
                if (index >= pages.size()) continue;
                int px = bx + (side == 0 ? LX : RX), py = by + PY;
                for (Placed pl : pages.get(index).elems) {
                    if (pl.e() instanceof Toc t && mx >= px + TX - 2 && mx < px + TX + TW + 2 && my >= py + pl.y() && my < py + pl.y() + pl.h()) {
                        turn(chapterStart.get(t.chapter()) / 2);
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    private boolean inPrev(double mx, double my) {
        int x = bx + LX + 8, y = by + PY + PH - 15;
        return mx >= x - 3 && mx < x + 21 && my >= y - 4 && my < y + 11;
    }

    private boolean inNext(double mx, double my) {
        int x = bx + RX + PW - 26, y = by + PY + PH - 15;
        return mx >= x - 3 && mx < x + 21 && my >= y - 4 && my < y + 11;
    }

    private boolean inMark(double mx, double my) {
        int x = bx + RX + PW - 22, y = by + 1;
        return mx >= x && mx < x + 11 && my >= y && my < y + 34;
    }

    // ---------- Отрисовка ----------

    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.blitSprite(ArcanumMod.rl("book_cover"), bx, by, BW, BH);
        // корешок между страницами: тёмная кожа и блик по середине
        g.fill(bx + LX + PW, by + 5, bx + RX, by + BH - 5, 0xFF240A08);
        g.fill(bx + BW / 2 - 1, by + 5, bx + BW / 2 + 1, by + BH - 5, 0xFF4A1A16);
        for (int side = 0; side < 2; side++) {
            int px = bx + (side == 0 ? LX : RX), py = by + PY;
            // стопка листов под страницей — край книги
            g.fill(px + (side == 0 ? 2 : 0), py + PH, px + PW - (side == 0 ? 0 : 2), py + PH + 2, 0xFFB8A57E);
            g.fill(px + (side == 0 ? 4 : 0), py + PH + 2, px + PW - (side == 0 ? 0 : 4), py + PH + 3, 0xFF8A7A5A);
            g.blitSprite(ArcanumMod.rl("paper_plain"), px, py, PW, PH);
            // тень у корешка: страница уходит в переплёт
            for (int i = 0; i < 10; i++) {
                int a = (int) (70 * (1 - i / 10f) * (1 - i / 10f));
                int x = side == 0 ? px + PW - 1 - i : px + i;
                g.fill(x, py, x + 1, py + PH, a << 24 | 0x3B2F20);
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        hovered = ItemStack.EMPTY;
        hoveredText = null;
        for (int side = 0; side < 2; side++) drawPage(g, spread * 2 + side, bx + (side == 0 ? LX : RX), by + PY, mouseX, mouseY);
        drawControls(g, mouseX, mouseY);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
        else if (hoveredText != null) g.renderTooltip(font, hoveredText, mouseX, mouseY);
        UiMotion.end(g);
    }

    private void drawControls(GuiGraphics g, int mx, int my) {
        int y = by + PY + PH - 15;
        if (spread > 0) {
            int x = bx + LX + 8;
            boolean on = inPrev(mx, my);
            if (on) g.fill(x - 3, y - 3, x + 21, y + 10, 0x30A0702A);
            g.pose().pushPose();
            g.pose().translate(x + 18, y, 0);
            g.pose().scale(-1f, 1f, 1f);
            g.setColor(1f, 1f, 1f, on ? 1f : 0.75f);
            g.blitSprite(ArcanumMod.rl("ink_arrow"), 0, 0, 18, 7);
            g.setColor(1f, 1f, 1f, 1f);
            g.pose().popPose();
        }
        if (spread < spreads() - 1) {
            int x = bx + RX + PW - 26;
            boolean on = inNext(mx, my);
            if (on) g.fill(x - 3, y - 3, x + 21, y + 10, 0x30A0702A);
            g.setColor(1f, 1f, 1f, on ? 1f : 0.75f);
            g.blitSprite(ArcanumMod.rl("ink_arrow"), x, y, 18, 7);
            g.setColor(1f, 1f, 1f, 1f);
        }
        int mxk = bx + RX + PW - 22;
        boolean onMark = inMark(mx, my);
        g.blitSprite(ArcanumMod.rl("book_bookmark"), mxk, by + 1 + (onMark ? 2 : 0), 11, 34);
        if (onMark) hoveredText = Component.literal(book.contents);
    }

    private void drawPage(GuiGraphics g, int index, int px, int py, int mx, int my) {
        if (index >= pages.size()) {
            if (index == pages.size()) { // концовка на пустой последней странице
                String end = "✦  ✦  ✦";
                g.drawString(font, end, px + PW / 2 - font.width(end) / 2, py + PH / 2 - 10, 0xFF9A6A10, false);
                Component motto = Component.literal(book.subtitle).withStyle(ChatFormatting.ITALIC);
                g.drawString(font, motto, px + PW / 2 - font.width(motto) / 2, py + PH / 2 + 4, FADED, false);
            }
            return;
        }
        Page p = pages.get(index);
        if (p.title) {
            drawTitle(g, px, py);
            return;
        }
        if (!p.header.isEmpty()) {
            String h = font.plainSubstrByWidth(p.header, TW - 10);
            g.drawString(font, h, px + PW / 2 - font.width(h) / 2, py + 6, FADED, false);
            g.fill(px + TX + 20, py + 16, px + TX + TW - 20, py + 17, 0x603B2F20);
        }
        for (Placed pl : p.elems) {
            int y = py + pl.y();
            switch (pl.e()) {
                case Line l -> g.drawString(font, l.text(), l.center() ? px + PW / 2 - font.width(l.text()) / 2 : px + TX, y, l.color(), false);
                case Head h -> {
                    item(g, h.icon(), px + TX, y + 1, mx, my);
                    int ty = y + (18 - h.title().size() * 10) / 2 + 1;
                    for (FormattedCharSequence t : h.title()) {
                        g.drawString(font, t, px + TX + 22, ty, RED, false);
                        ty += 10;
                    }
                    PaperUi.divider(g, px + TX, y + pl.h() - 2, TW);
                }
                case Items it -> {
                    int x0 = px + TX + (TW - it.items().size() * 18) / 2 + 1;
                    for (int i = 0; i < it.items().size(); i++) {
                        PaperUi.slot(g, x0 + i * 18, y + 2);
                        item(g, it.items().get(i), x0 + i * 18, y + 2, mx, my);
                    }
                }
                case Tip t -> {
                    g.fill(px + TX - 3, y, px + TX + TW + 3, y + pl.h(), 0x38C8A060);
                    g.fill(px + TX - 3, y, px + TX - 1, y + pl.h(), 0xFFB8902A);
                    g.drawString(font, "✦", px + TX + 1, y + 4, 0xFF9A6A10, false);
                    int ty = y + 4;
                    for (FormattedCharSequence line : t.lines()) {
                        g.drawString(font, line, px + TX + 10, ty, INK, false);
                        ty += 9;
                    }
                }
                case Toc t -> {
                    GuideBook.Chapter c = book.chapters.get(t.chapter());
                    boolean on = mx >= px + TX - 2 && mx < px + TX + TW + 2 && my >= y && my < y + pl.h();
                    if (on) g.fill(px + TX - 2, y, px + TX + TW + 2, y + pl.h(), 0x30A0702A);
                    g.pose().pushPose();
                    g.pose().translate(px + TX, y + 1, 0);
                    g.pose().scale(0.75f, 0.75f, 1f);
                    g.renderItem(c.icon(), 0, 0);
                    g.pose().popPose();
                    String num = String.valueOf(chapterStart.get(t.chapter()));
                    int nx = px + TX + TW - font.width(num), ty = y + 3;
                    for (int i = 0; i < t.title().size(); i++, ty += 9) {
                        g.drawString(font, t.title().get(i), px + TX + 16, ty, on ? RED : INK, false);
                    }
                    ty -= 9;
                    int end = px + TX + 16 + font.width(t.title().get(t.title().size() - 1));
                    for (int dx = end + 3; dx < nx - 3; dx += 3) g.fill(dx, ty + 7, dx + 1, ty + 8, FADED);
                    g.drawString(font, num, nx, ty, FADED, false);
                }
            }
        }
        String num = "— " + index + " —";
        g.drawString(font, num, px + PW / 2 - font.width(num) / 2, py + PH - 13, FADED, false);
    }

    /** Титул: книга крупно, название (по ширине страницы, при нужде — в две строки), подзаголовок, вступление. */
    private void drawTitle(GuiGraphics g, int px, int py) {
        int cx = px + PW / 2;
        g.pose().pushPose();
        g.pose().translate(cx - 20, py + 10, 0);
        g.pose().scale(2.5f, 2.5f, 1f);
        g.renderItem(new ItemStack(arcanum.core.Reg.GUIDE_BOOK.get()), 0, 0);
        g.pose().popPose();
        Component title = GuideBook.heading(book.title);
        float k = Math.min(1.35f, TW / (float) font.width(title));
        List<FormattedCharSequence> lines = k >= 1.05f ? List.of(title.getVisualOrderText()) : font.split(title, (int) (TW / 1.2f));
        if (lines.size() > 1) k = 1.2f;
        int y = py + 56;
        for (FormattedCharSequence line : lines) {
            g.pose().pushPose();
            g.pose().translate(cx, y, 0);
            g.pose().scale(k, k, 1f);
            g.drawString(font, line, -font.width(line) / 2, 0, RED, false);
            g.pose().popPose();
            y += Math.round(10 * k);
        }
        Component sub = Component.literal(book.subtitle).withStyle(ChatFormatting.ITALIC);
        g.drawString(font, sub, cx - font.width(sub) / 2, y + 3, FADED, false);
        PaperUi.divider(g, px + TX + 10, y + 16, TW - 20);
        y += 23;
        for (FormattedCharSequence line : font.split(Component.literal(book.intro), TW)) {
            g.drawString(font, line, cx - font.width(line) / 2, y, INK, false);
            y += 9;
        }
    }

    private void item(GuiGraphics g, ItemStack stack, int x, int y, int mx, int my) {
        g.renderItem(stack, x, y);
        if (mx >= x && mx < x + 16 && my >= y && my < y + 16) hovered = stack;
    }
}
