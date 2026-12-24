package arcanum.client;

import arcanum.core.Net;
import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry;
import arcanum.research.ResearchEntry.Requirement;
import arcanum.research.ResearchLogic;
import arcanum.research.ResearchLogic.State;
import arcanum.research.ResearchManager;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Экран Журнала Странника (раздел 5 плана): вкладки, холст записей с перетаскиванием
 * и страница записи со списком требований. Все решения принимает сервер — экран только рисует.
 */
public class JournalScreen extends Screen {
    private static final int CELL = 34;
    private static final int NODE = 22;
    private static final int COL_PAPER = 0xF0E9DDC0;
    private static final int COL_PAPER_DARK = 0xFFCDBE96;
    private static final int COL_INK = 0xFF3B2F20;
    private static final int COL_INK_SOFT = 0xFF6B5B45;
    private static final int COL_DONE = 0xFF4E8C4A;
    private static final int COL_AVAILABLE = 0xFFD8A22A;
    private static final int COL_VISIBLE = 0xFF8C8272;

    private static ResourceLocation lastTab;
    private static final ResourceLocation NODE_HALO = arcanum.ArcanumMod.rl("node_halo");

    /** Движение (п. 4.55): когда открыт журнал, когда перевёрнута страница (и в какую сторону), наведение на узлы. */
    private final long opened = net.minecraft.Util.getMillis();
    private long turned;
    private int turnDir;
    private boolean greeted;
    private final Map<ResourceLocation, Float> nodeHover = new java.util.HashMap<>();
    private long lastFrame;

    private ResourceLocation tab;
    private ResourceLocation openEntry;
    private double panX, panY;
    /** Где карта вкладки стоит сразу после открытия и для какой вкладки это посчитано. */
    private double homeX, homeY;
    @javax.annotation.Nullable
    private ResourceLocation homed;
    private int scroll;
    private int contentHeight;
    private int left, top, panelW, panelH;

    public JournalScreen() {
        super(Component.translatable("item.arcanum.journal"));
    }

    /** Для снимков (DebugShots): журнал на вкладке tab, сразу с открытой записью entry (или без неё). */
    public static JournalScreen demo(ResourceLocation tab, @javax.annotation.Nullable ResourceLocation entry) {
        lastTab = tab;
        JournalScreen s = new JournalScreen();
        s.openEntry = entry;
        return s;
    }

    private Map<ResourceLocation, ResearchEntry> entries() {
        return ResearchManager.entries(minecraft.level);
    }

    private PlayerKnowledge knowledge() {
        return ClientHooks.knowledge;
    }

    /** Вызывается при приходе новых данных с сервера. */
    public void refresh() {
        if (minecraft != null) rebuildWidgets();
    }

    @Override
    protected void init() {
        panelW = Math.min(width - 20, 420);
        // сверху — вкладки (28), снизу — рамка и строка очков (18): в самом маленьком окне она уходила за край (п. 4.120)
        panelH = Math.min(height - 46, 240);
        left = (width - panelW) / 2;
        top = (height - panelH + 11) / 2;

        List<ResourceLocation> tabs = new java.util.ArrayList<>(ResearchManager.tabs(entries()));
        // Запретная вкладка видна только с постоянного Помутнения 10 (14.3).
        if (knowledge() == null || knowledge().warp.permanent < arcanum.warp.logic.WarpMath.FORBIDDEN_TAB) tabs.remove(arcanum.research.ResearchLogic.FORBIDDEN_TAB);
        if (tab == null || !tabs.contains(tab)) tab = lastTab != null && tabs.contains(lastTab) ? lastTab : (tabs.isEmpty() ? null : tabs.get(0));
        if (openEntry != null && !entries().containsKey(openEntry)) openEntry = null;
        if (tab != null && !tab.equals(homed)) home();
        else clampPan();
        if (!greeted) {
            greeted = true;
            UiMotion.sound("ui.open", 1f, 0.7f);
        }

        if (openEntry == null) {
            int x = left;
            // в узком окне вкладки делят ширину листа: последняя уходила за край экрана (п. 4.120)
            int full = 0;
            for (ResourceLocation t : tabs) full += font.width(Component.translatable("research.tab." + t.getNamespace() + "." + t.getPath())) + 14;
            float squeeze = Math.min(1f, (panelW - 2f * (tabs.size() - 1)) / Math.max(1, full));
            for (ResourceLocation t : tabs) {
                Component label = Component.translatable("research.tab." + t.getNamespace() + "." + t.getPath());
                int w = (int) ((font.width(label) + 14) * squeeze);
                PaperButton b = new PaperButton(Button.builder(label, btn -> {
                    tab = t;
                    lastTab = t;
                    turn(1);
                    rebuildWidgets();
                }).bounds(x, top - 22, w, 20)).selected(t.equals(tab));
                addRenderableWidget(b);
                x += w + 2;
            }
        } else {
            ResearchEntry entry = entries().get(openEntry);
            addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.back"), btn -> {
                openEntry = null;
                scroll = 0;
                turn(-1);
                rebuildWidgets();
            }).bounds(left, top - 22, 60, 20).build(PaperButton::new));
            State state = ResearchLogic.state(entry, knowledge(), minecraft.player);
            if (state == State.AVAILABLE || state == State.VISIBLE) {
                boolean multi = entry.stages().size() > 1;
                Component label = Component.translatable(multi && knowledge().stage(openEntry) < entry.stages().size() - 1
                        ? "gui.arcanum.next_stage" : "gui.arcanum.study");
                Button study = Button.builder(label, btn -> {
                    PacketDistributor.sendToServer(new Net.ResearchAdvance(openEntry));
                    btn.active = false;
                }).bounds(left + panelW - 110, top - 22, 110, 20).build(PaperButton::new);
                study.active = state == State.AVAILABLE;
                addRenderableWidget(study);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Перевернуть страницу: шелест и сдвиг содержимого (dir 1 — новая приходит справа, −1 — слева). */
    private void turn(int dir) {
        turned = net.minecraft.Util.getMillis();
        turnDir = dir;
        UiMotion.page();
    }

    /** Затемнение — во весь экран, проявляется вместе с окном (п. 4.55). */
    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }

    // ---------- Отрисовка ----------

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        PaperUi.panel(g, left, top, panelW, panelH, 5);
        if (openEntry == null) PaperUi.sketch(g, "compass_rose", left + panelW / 2 + (int) (panX - homeX), top + panelH / 2 + (int) (panY - homeY), 192, 192);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        renderJournal(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
    }

    private void renderJournal(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (tab == null) {
            g.drawCenteredString(font, Component.translatable("gui.arcanum.no_entries"), width / 2, height / 2, 0xFFFFFFFF);
            return;
        }
        UiMotion.scissor(g, left, top, left + panelW, top + panelH);
        RecipePages pages = null;
        float turn = UiMotion.ease(turned, 200);
        g.pose().pushPose();
        if (turn < 1f) g.pose().translate((1f - turn) * 18f * turnDir, 0f, 0f);
        if (openEntry == null) renderCanvas(g, mouseX, mouseY);
        else renderEntry(g, pages = new RecipePages(mouseX, mouseY, inPanel(mouseX, mouseY)));
        g.pose().popPose();
        g.disableScissor();
        if (openEntry != null) PaperUi.edges(g, left, top, panelW, panelH, 5, scroll > 0, contentHeight - scroll > panelH);
        if (pages != null && pages.tooltip != null) g.renderComponentTooltip(font, pages.tooltip, mouseX, mouseY);
        if (openEntry == null) renderFooter(g);
    }

    /**
     * Поставить карту вкладки так, чтобы её записи были видны (п. 4.120): вся помещается — по середине листа, широкая —
     * от первой записи. Раньше лист всегда открывался в нуле сетки, и «Изнанка» выглядела пустой.
     */
    private void home() {
        homed = tab;
        int[] b = bounds();
        panX = homeX = b == null ? 0 : fit(b[0], b[1], b[4], panelW);
        panY = homeY = b == null ? 0 : fit(b[2], b[3], b[5], panelH);
    }

    /** Края карты в пикселях: x от и до, y от и до, первая (самая левая) запись. null — записей нет. */
    @javax.annotation.Nullable
    private int[] bounds() {
        int[] b = null;
        for (ResearchEntry e : visibleEntries()) {
            int x = e.x() * CELL, y = e.y() * CELL;
            if (b == null) b = new int[]{x, x, y, y, x, y};
            if (x < b[4] || x == b[4] && Math.abs(y) < Math.abs(b[5])) {
                b[4] = x;
                b[5] = y;
            }
            b[0] = Math.min(b[0], x);
            b[1] = Math.max(b[1], x);
            b[2] = Math.min(b[2], y);
            b[3] = Math.max(b[3], y);
        }
        return b;
    }

    private static int fit(int from, int to, int first, int size) {
        int half = size / 2 - NODE;
        if (to - from <= 2 * half) return -(from + to) / 2;
        return Math.max(half - to, Math.min(-half - from, -first));
    }

    /** Карту нельзя утащить так, чтобы на листе не осталось ни одной записи. */
    private void clampPan() {
        int[] b = tab == null ? null : bounds();
        if (b == null) return;
        int hw = panelW / 2 - NODE, hh = panelH / 2 - NODE;
        panX = Math.max(-hw - b[1], Math.min(hw - b[0], panX));
        panY = Math.max(-hh - b[3], Math.min(hh - b[2], panY));
    }

    private int nodeX(ResearchEntry e) {
        return left + panelW / 2 + (int) panX + e.x() * CELL - NODE / 2;
    }

    private int nodeY(ResearchEntry e) {
        return top + panelH / 2 + (int) panY + e.y() * CELL - NODE / 2;
    }

    private List<ResearchEntry> visibleEntries() {
        List<ResearchEntry> list = new ArrayList<>();
        for (ResearchEntry e : entries().values()) {
            if (e.tab().equals(tab) && ResearchLogic.state(e, knowledge(), minecraft.player) != State.HIDDEN) list.add(e);
        }
        return list;
    }

    private void renderCanvas(GuiGraphics g, int mouseX, int mouseY) {
        List<ResearchEntry> list = visibleEntries();
        Map<ResourceLocation, ResearchEntry> all = entries();
        // Связи «родитель → потомок»: путь пером со скруглённым углом; изученные — золотом, доступные — с бегущей искрой.
        for (ResearchEntry e : list) {
            State state = ResearchLogic.state(e, knowledge(), minecraft.player);
            for (ResourceLocation parentId : e.parents()) {
                ResearchEntry p = all.get(parentId);
                if (p == null || !list.contains(p)) continue; // скрытый родитель: линия шла бы из пустоты
                link(g, nodeX(p) + NODE / 2f, nodeY(p) + NODE / 2f, nodeX(e) + NODE / 2f, nodeY(e) + NODE / 2f, state, e.x() * 0.31f + e.y() * 0.17f);
            }
        }
        ResearchEntry hovered = null;
        long now = net.minecraft.Util.getMillis();
        float dt = lastFrame == 0 ? 1f : Math.min(0.1f, (now - lastFrame) / 1000f), time = (now % 600_000L) / 1000f;
        lastFrame = now;
        for (ResearchEntry e : list) {
            State state = ResearchLogic.state(e, knowledge(), minecraft.player);
            int x = nodeX(e), y = nodeY(e);
            boolean over = mouseX >= x && mouseX < x + NODE && mouseY >= y && mouseY < y + NODE && inPanel(mouseX, mouseY);
            if (over) hovered = e;
            // Наведение: узел плавно приподнимается (×1,14 за 0,1 с), гаснет медленнее.
            float h = nodeHover.getOrDefault(e.id(), 0f);
            h = over ? Math.min(1f, h + dt / (0.1f * UiMotion.slow)) : Math.max(0f, h - dt / (0.16f * UiMotion.slow));
            nodeHover.put(e.id(), h);
            // Доступная запись дышит золотым ореолом — видно, что её можно изучать.
            if (state == State.AVAILABLE) {
                float pulse = 0.45f + 0.3f * net.minecraft.util.Mth.sin(time * 2.6f + (e.x() * 3 + e.y()) * 0.9f) + 0.25f * h;
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                g.setColor(1f, 1f, 1f, Math.min(1f, pulse));
                g.blitSprite(NODE_HALO, x - 11, y - 11, NODE + 22, NODE + 22);
                g.setColor(1f, 1f, 1f, 1f);
                com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            }
            g.pose().pushPose();
            if (h > 0f) {
                float s = 1f + 0.14f * h * (2f - h), c = NODE / 2f;
                g.pose().translate(x + c, y + c, 0f);
                g.pose().scale(s, s, 1f);
                g.pose().translate(-x - c, -y - c, 0f);
            }
            PaperUi.node(g, state, x, y);
            g.renderItem(new ItemStack(BuiltInRegistries.ITEM.get(e.icon())), x + 3, y + 3);
            g.pose().popPose();
        }
        if (hovered != null) {
            State state = ResearchLogic.state(hovered, knowledge(), minecraft.player);
            List<Component> tip = new ArrayList<>();
            tip.add(Component.translatable(hovered.titleKey()));
            tip.add(Component.translatable("gui.arcanum.state." + state.name().toLowerCase())
                    .withStyle(state == State.DONE ? ChatFormatting.GREEN : state == State.AVAILABLE ? ChatFormatting.GOLD : ChatFormatting.GRAY));
            g.disableScissor();
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
            UiMotion.scissor(g, left, top, left + panelW, top + panelH);
        }
    }

    /** Связь двух записей. shift — сдвиг искры, чтобы соседние связи мигали не в такт. */
    private static void link(GuiGraphics g, float x0, float y0, float x1, float y1, State state, float shift) {
        float[] path = UiShapes.elbow(x0, y0, x1, y1, 18f);
        if (state == State.DONE) {
            UiShapes.line(g, path, 2.6f, 0xFF4A3216);
            UiShapes.line(g, path, 1.3f, 0xFFD8A83C);
        } else if (state == State.AVAILABLE) {
            UiShapes.line(g, path, 1.8f, COL_INK);
            float t = net.minecraft.util.Mth.frac((net.minecraft.Util.getMillis() % 600_000L) / 2400f + shift);
            float a = net.minecraft.util.Mth.sin(t * net.minecraft.util.Mth.PI);
            float[] at = UiShapes.along(path, t);
            UiShapes.dot(g, at[0], at[1], 4.2f, UiShapes.alpha(0xE8A82C, 0.35f * a));
            UiShapes.dot(g, at[0], at[1], 1.7f, UiShapes.alpha(0xFFF0B0, a));
        } else {
            UiShapes.line(g, path, 1.2f, 0x90806A4C);
        }
    }

    private void renderFooter(GuiGraphics g) {
        PlayerKnowledge k = knowledge();
        Component text = Component.translatable("gui.arcanum.points",
                k.points(tab, PlayerKnowledge.OBSERVATION), k.points(tab, PlayerKnowledge.THEORY), k.scanCount(), k.knownEssences.size());
        int room = panelW;
        // Помутнение (14.1): видно в журнале, когда оно есть, со значком «глаза с трещинами».
        var w = k.warp;
        if (w.total() > 0) {
            Component warp = Component.translatable("gui.arcanum.warp", w.total(), w.temporary, w.sticky, w.permanent);
            // вместе не помещаются — от Помутнения остаются числа, слово заменяет глаз
            if (font.width(text) + font.width(warp) + 22 > panelW) warp = Component.literal(w.total() + " · " + w.temporary + "/" + w.sticky + "/" + w.permanent);
            int wx = left + panelW - font.width(warp);
            room -= font.width(warp) + 22;
            g.drawString(font, warp, wx, top + panelH + 7, 0xFFC090F0, true);
            g.blitSprite(PaperUi.WARP_EYE, wx - 13, top + panelH + 5, 11, 11);
        }
        PaperUi.fitted(g, font, text, left, top + panelH + 7, room, 0xFFE0D8C0, true);
    }

    /** После Зова (14.2) на некоторых страницах — чужая пометка: косой фиолетовый почерк. Возвращает новый y. */
    private int alienMark(GuiGraphics g, String pageKey, int x, int y, int w, PlayerKnowledge k) {
        if (k == null || !k.isDone(arcanum.warp.Warp.CALL_RESEARCH)) return y;
        int mark = arcanum.warp.logic.WarpMath.alienMark(pageKey);
        if (mark < 0) return y;
        return drawWrapped(g, Component.translatable("journal.arcanum.alien." + mark).withStyle(ChatFormatting.ITALIC), x + 10, y + 3, w - 10, 0xFF7A2E9A);
    }

    private void renderEntry(GuiGraphics g, RecipePages pages) {
        ResearchEntry entry = entries().get(openEntry);
        PlayerKnowledge k = knowledge();
        int x = left + 8;
        int w = panelW - 16;
        int y = top + 8 - scroll;

        g.renderItem(new ItemStack(BuiltInRegistries.ITEM.get(entry.icon())), x, y);
        g.drawString(font, Component.translatable(entry.titleKey()).withStyle(ChatFormatting.BOLD), x + 20, y + 4, COL_INK, false);
        y += 22;
        y = drawWrapped(g, Component.translatable(entry.descKey()), x, y, w, COL_INK) + 6;

        boolean done = k.isDone(openEntry);
        int stage = done ? entry.stages().size() : k.stage(openEntry);

        // Страницы пройденных стадий.
        for (int i = 0; i < stage && i < entry.stages().size(); i++) {
            for (ResearchEntry.Page page : entry.stages().get(i).pages()) {
                PaperUi.divider(g, x, y, w);
                y += 5;
                y = switch (page.type()) {
                    case TEXT -> alienMark(g, page.id().toString(), x, drawWrapped(g, Component.translatable(ResearchEntry.pageKey(page.id())), x, y, w, COL_INK), w, k);
                    case RECIPE -> pages.recipe(g, page.id(), x, y, w, k);
                    case RECIPES -> pages.crucibleList(g, page.id(), x, y, w, k);
                    case ENTITY -> BestiaryPage.draw(g, page.id(), x, y + 2, w);
                    case BUILD -> pages.build(g, page.id(), x, y + 2, w);
                } + 6;
            }
        }

        // Требования текущей стадии.
        if (!done && stage < entry.stages().size()) {
            PaperUi.divider(g, x, y, w);
            y += 5;
            MutableComponent header = Component.translatable("gui.arcanum.requirements");
            if (entry.stages().size() > 1) header.append(" ").append(Component.translatable("gui.arcanum.stage", stage + 1, entry.stages().size()));
            g.drawString(font, header.withStyle(ChatFormatting.BOLD), x, y, COL_INK_SOFT, false);
            y += 12;
            for (Requirement r : entry.stages().get(stage).requirements()) {
                boolean ok = ResearchLogic.met(r, k, minecraft.player);
                Component line = Component.literal(ok ? "✔ " : "✘ ").append(describe(r, k));
                y = drawWrapped(g, line, x + 4, y, w - 4, ok ? COL_DONE : 0xFF9A3B2E) + 2;
            }
        } else if (done) {
            PaperUi.divider(g, x, y, w);
            y += 5;
            g.drawString(font, Component.translatable("gui.arcanum.state.done"), x, y, COL_DONE, false);
            y += 12;
        }
        contentHeight = y + scroll - top;
    }

    private int drawWrapped(GuiGraphics g, Component text, int x, int y, int w, int color) {
        // Абзацы в lang-файлах разделяются переводом строки, **выделение** — как в книге-гайде.
        for (String paragraph : text.getString().split("\n")) {
            for (FormattedCharSequence line : font.split(GuideBook.markup(paragraph).withStyle(text.getStyle()), w)) {
                g.drawString(font, line, x, y, color, false);
                y += 10;
            }
        }
        return y;
    }

    private Component describe(Requirement r, PlayerKnowledge k) {
        int have = ResearchLogic.progress(r, k, minecraft.player);
        switch (r.type()) {
            case "points": {
                ResourceLocation cat = ResourceLocation.parse(r.target());
                return Component.translatable("requirement.arcanum.points",
                        Component.translatable("knowledge.arcanum." + r.kind()),
                        Component.translatable("research.tab." + cat.getNamespace() + "." + cat.getPath()),
                        Math.min(have, r.amount()), r.amount());
            }
            case "scan":
                return Component.translatable("requirement.arcanum.scan", targetName(r.target()));
            case "scan_count":
                return Component.translatable("requirement.arcanum.scan_count", Math.min(have, r.amount()), r.amount());
            case "essence":
                return Component.translatable("requirement.arcanum.essence", essenceName(ResourceLocation.parse(r.target()), k));
            case "essence_count":
                return Component.translatable("requirement.arcanum.essence_count", r.kind(), Math.min(have, r.amount()), r.amount());
            case "item":
                return Component.translatable(r.consume() ? "requirement.arcanum.item_consume" : "requirement.arcanum.item",
                        targetName(r.target()), Math.min(have, r.amount()), r.amount());
            case "craft":
                return Component.translatable("requirement.arcanum.craft", targetName(r.target()));
            case "staff_capacity":
                return Component.translatable("requirement.arcanum.staff_capacity", r.amount(), Math.min(have, r.amount()));
            case "warp":
                if (!r.target().isEmpty()) return Component.translatable("requirement.arcanum.warp_range", r.amount(), r.target(), have);
                return Component.translatable("requirement.arcanum.warp", r.amount(), Math.min(have, r.amount()));
            case "weave": {
                MutableComponent names = Component.empty();
                var spec = ResearchEntry.WeaveSpec.of(r);
                for (int i = 0; i < spec.anchors().size(); i++) {
                    if (i > 0) names.append(", ");
                    names.append(essenceName(spec.anchors().get(i), k));
                }
                return Component.translatable("requirement.arcanum.weave", names);
            }
            default:
                return Component.literal(r.type());
        }
    }

    private Component essenceName(ResourceLocation id, PlayerKnowledge k) {
        return k.knownEssences.contains(id) || k.noticedEssences.contains(id) ? Essences.name(id)
                : Component.translatable("tooltip.arcanum.unknown");
    }

    private Component targetName(String target) {
        if (target.startsWith("#")) {
            String key = "tag.item." + target.substring(1).replace(':', '.').replace('/', '.');
            return I18n.exists(key) ? Component.translatable(key) : Component.literal(target);
        }
        if (target.startsWith("entity:#")) {
            String key = "tag.entity_type." + target.substring(8).replace(':', '.').replace('/', '.');
            return I18n.exists(key) ? Component.translatable(key) : Component.literal(target);
        }
        if (target.startsWith("entity:")) {
            return BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(target.substring(7))).getDescription();
        }
        ResourceLocation id = ResourceLocation.parse(target);
        if (BuiltInRegistries.ITEM.containsKey(id)) return new ItemStack(BuiltInRegistries.ITEM.get(id)).getHoverName();
        return BuiltInRegistries.BLOCK.get(id).getName();
    }

    // ---------- Ввод ----------

    private boolean inPanel(double mx, double my) {
        return mx >= left && mx < left + panelW && my >= top && my < top + panelH;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (openEntry == null && tab != null && button == 0 && inPanel(mouseX, mouseY)) {
            for (ResearchEntry e : visibleEntries()) {
                int x = nodeX(e), y = nodeY(e);
                if (mouseX >= x && mouseX < x + NODE && mouseY >= y && mouseY < y + NODE) {
                    openEntry = e.id();
                    scroll = 0;
                    turn(1);
                    rebuildWidgets();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (openEntry == null && inPanel(mouseX, mouseY)) {
            panX += dragX;
            panY += dragY;
            clampPan();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (openEntry != null) {
            int max = Math.max(0, contentHeight - panelH + 8);
            scroll = (int) Math.max(0, Math.min(max, scroll - scrollY * 12));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
}
