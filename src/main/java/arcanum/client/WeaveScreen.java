package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.essence.Essences;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchEntry;
import arcanum.research.ResearchLogic;
import arcanum.research.ResearchManager;
import arcanum.weave.ResearchTableBlockEntity;
import arcanum.weave.WeaveData;
import arcanum.weave.logic.WeaveMath;
import arcanum.weave.logic.WeaveMath.Field;
import arcanum.weave.logic.WeaveMath.Graph;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Экран Плетения (раздел 6) у Стола исследователя: список нерешённых Плетений и гекс-поле. Клиент только рисует
 * и заранее проверяет связность (той же {@link WeaveMath}); решает сервер. ЛКМ — положить выбранную эссенцию,
 * ПКМ — убрать. Знаки на клетках — первые буквы названий; формы иконок для цветовой слепоты (6.7) — в «Арте».
 */
public class WeaveScreen extends Screen {
    private static final ResourceLocation HEX = ArcanumMod.rl("textures/gui/weave_hex.png");
    private static final ResourceLocation RING = ArcanumMod.rl("textures/gui/weave_hex_ring.png");
    private static final int TEX_W = 56, TEX_H = 64;
    private static final int COL_PAPER = 0xF0E9DDC0, COL_INK = 0xFF3B2F20, COL_SOFT = 0xFF6B5B45;
    private static final int COL_GOLD = 0xFFD8A22A, COL_GOLD_DIM = 0xFF9A8A60, COL_BAD = 0xFFB03A2D, COL_VOID = 0xFF3A3631;
    private static final int PALETTE_W = 132, CHIP = 14;

    @Nullable private static WeaveScreen current;

    private final BlockPos table;
    @Nullable private ResourceLocation entry;
    private String key = "";
    @Nullable private Field field;
    private Graph graph;
    private int minLen;
    private final Map<Integer, Integer> chosen = new LinkedHashMap<>();
    private int selected = -1;
    private int hintCell = -1, hintEss = -1;
    private Component status = Component.empty();
    @Nullable private CompoundTag result;
    private int left, top, panelW, panelH;
    /** Угол слева от поля уже этого — задание встаёт строкой над полем. */
    private static final int GOAL_W = 58;
    private boolean goalAbove;
    private double cellSize;
    private double cx, cy;
    private List<Integer> paletteOrder = List.of();
    @Nullable private Button finishButton;

    public WeaveScreen(BlockPos table) {
        super(Component.translatable("gui.arcanum.weave"));
        this.table = table;
    }

    public static void open(BlockPos table) {
        Minecraft.getInstance().setScreen(new WeaveScreen(table));
    }

    private boolean demo;

    /** Пробное поле без сервера — для снимка GUI ({@link DebugShots}): радиус 4, HARD, половина решения выложена. */
    public static void openDemo(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        WeaveScreen s = new WeaveScreen(pos);
        s.demo = true;
        s.graph = WeaveData.graph(mc.level.registryAccess());
        Set<Integer> all = new java.util.HashSet<>();
        for (int i = 0; i < s.graph.size(); i++) all.add(i);
        int[] anchors = {s.graph.index("arcanum:aqua"), s.graph.index("arcanum:metallum"), s.graph.index("arcanum:lux")};
        s.field = WeaveMath.generate(7, 4, anchors, all, WeaveMath.Difficulty.HARD, s.graph);
        if (s.field == null) return;
        s.minLen = s.field.solution.size();
        s.entry = ArcanumMod.rl("demo");
        int n = 0;
        for (var p : s.field.solution.entrySet()) if (n++ % 2 == 0) s.chosen.put(p.getKey(), p.getValue());
        s.selected = s.graph.index("arcanum:ordo");
        s.status = Component.literal("demo");
        mc.setScreen(s);
    }

    /** Ответ сервера: поле, итог, подсказка или ошибка. */
    public static void onReply(CompoundTag t) {
        WeaveScreen s = current;
        if (s == null || Minecraft.getInstance().screen != s) return;
        Minecraft mc = Minecraft.getInstance();
        switch (t.getString("kind")) {
            case "field" -> {
                s.graph = WeaveData.graph(mc.level.registryAccess());
                s.field = WeaveData.field(t, s.graph);
                s.entry = ResourceLocation.tryParse(t.getString("entry"));
                s.key = t.getString("key");
                s.minLen = t.getInt("min_len");
                s.chosen.clear();
                s.hintCell = -1;
                s.result = null;
                s.status = t.getBoolean("voids_removed") ? Component.translatable("gui.arcanum.weave.voids_removed") : Component.empty();
                s.rebuildWidgets();
            }
            case "hint" -> {
                s.hintCell = t.getInt("cell");
                s.hintEss = s.graph == null ? -1 : s.graph.index(t.getString("ess"));
                s.status = Component.translatable("gui.arcanum.weave.hint_shown");
            }
            case "result" -> {
                s.result = t;
                if (!t.getBoolean("solved")) {
                    s.status = Component.translatable("gui.arcanum.weave.failed");
                    // Новая попытка — новое поле: просим его сразу.
                    if (s.entry != null) PacketDistributor.sendToServer(new Net.WeaveOpen(s.table, s.entry));
                } else {
                    s.field = null;
                }
                s.rebuildWidgets();
            }
            case "error" -> s.status = Component.Serializer.fromJson(t.getString("text"), mc.level.registryAccess());
            default -> {}
        }
    }

    @Override
    protected void init() {
        current = this;
        finishButton = null;
        panelW = Math.min(width - 20, 440);
        panelH = Math.min(height - 50, 250);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2 + 12;
        if (graph == null && minecraft.level != null) graph = WeaveData.graph(minecraft.level.registryAccess());
        if (field == null) {
            int y = top + 30;
            for (var p : pending()) {
                ResearchEntry e = p;
                Button b = Button.builder(Component.translatable(e.titleKey()), btn -> {
                    PacketDistributor.sendToServer(new Net.WeaveOpen(table, e.id()));
                    status = Component.translatable("gui.arcanum.weave.loading");
                }).bounds(left + 10, y, Math.min(200, panelW - 20), 20).build(PaperButton::new);
                addRenderableWidget(b);
                y += 22;
                if (y > top + panelH - 24) break;
            }
            return;
        }
        int bx = left + panelW - PALETTE_W;
        // в узком окне три кнопки слева делят место над полем поровну, иначе «Подсказка» ложится на «Очистить» (п. 4.120)
        int third = (bx - left - 6) / 3;
        boolean tight = third < 76;
        int backW = tight ? third : 60, clearW = tight ? third : 70, hintW = tight ? third : 90;
        addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.back"), b -> {
            field = null;
            result = null;
            status = Component.empty();
            rebuildWidgets();
        }).bounds(left, top - 22, backW, 20).build(PaperButton::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.weave.clear"), b -> {
            chosen.clear();
            hintCell = -1;
        }).bounds(left + backW + (tight ? 2 : 4), top - 22, clearW, 20).build(PaperButton::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.weave.hint"), b -> send(Net.WeaveAction.HINT))
                .bounds(bx - hintW - 2, top - 22, hintW, 20).build(PaperButton::new));
        finishButton = Button.builder(Component.translatable("gui.arcanum.weave.finish"), b -> send(Net.WeaveAction.FINISH))
                .bounds(bx, top - 22, PALETTE_W, 20).build(PaperButton::new);
        addRenderableWidget(finishButton);
        paletteOrder = palette();
        if (selected < 0 && !paletteOrder.isEmpty()) selected = paletteOrder.get(0);
    }

    private void send(int action) {
        if (field == null || entry == null || demo) return;
        PacketDistributor.sendToServer(new Net.WeaveAction(action, table, entry, WeaveData.placed(chosen, graph)));
    }

    /** Записи, у текущей стадии которых есть нерешённое Плетение. */
    private List<ResearchEntry> pending() {
        List<ResearchEntry> out = new ArrayList<>();
        if (minecraft.level == null || minecraft.player == null) return out;
        PlayerKnowledge k = ClientHooks.knowledge;
        for (ResearchEntry e : ResearchManager.entries(minecraft.level).values()) {
            ResearchLogic.State s = ResearchLogic.state(e, k, minecraft.player);
            if (s == ResearchLogic.State.HIDDEN || s == ResearchLogic.State.DONE) continue;
            ResearchEntry.WeaveSpec spec = e.weave(k.stage(e.id()));
            if (spec != null && !k.weavesSolved.contains(spec.key())) out.add(e);
        }
        out.sort(Comparator.comparing(e -> e.id().toString()));
        return out;
    }

    /** Постигнутые эссенции по уровню, затем по id. */
    private List<Integer> palette() {
        List<Integer> out = new ArrayList<>();
        if (demo) {
            for (int i = 0; i < graph.size(); i++) out.add(i);
        } else {
            for (ResourceLocation id : ClientHooks.knowledge.knownEssences) {
                int i = graph.index(id.toString());
                if (i >= 0) out.add(i);
            }
        }
        out.sort(Comparator.<Integer>comparingInt(i -> graph.tier[i]).thenComparing(i -> graph.ids.get(i)));
        return out;
    }

    // ---------- Поле ----------

    private Map<Integer, Integer> actual() {
        Map<Integer, Integer> out = new HashMap<>();
        chosen.forEach((c, e) -> out.put(c, WeaveMath.actual(field, c, e, graph)));
        return out;
    }

    private void layoutBoard() {
        layoutBoard(0);
        goalAbove = goalRoom() < GOAL_W;
        if (goalAbove) layoutBoard(11);
    }

    private void layoutBoard(int skip) {
        int boardW = panelW - PALETTE_W - 12, boardH = panelH - 34 - skip;
        int r = field.grid.radius;
        cellSize = Math.min(boardW / (Math.sqrt(3) * (2 * r + 1)), boardH / (3.0 * r + 2));
        cx = left + 6 + boardW / 2.0;
        cy = top + 6 + skip + boardH / 2.0;
    }

    /** Ширина угла слева от верхнего ряда клеток. */
    private int goalRoom() {
        return (int) (cx - cellSize * Math.sqrt(3) * (field.grid.radius / 2.0 + 1.1)) - left - 8;
    }

    private double px(int c) {
        return cx + cellSize * Math.sqrt(3) * (field.grid.q[c] + field.grid.r[c] / 2.0);
    }

    private double py(int c) {
        return cy + cellSize * 1.5 * field.grid.r[c];
    }

    /** Клетка под курсором (кубическое округление) или −1. */
    private int cellAt(double mx, double my) {
        if (field == null) return -1;
        double x = (mx - cx) / cellSize, y = (my - cy) / cellSize;
        double q = Math.sqrt(3) / 3 * x - y / 3, r = 2.0 / 3 * y, s = -q - r;
        long rq = Math.round(q), rr = Math.round(r), rs = Math.round(s);
        double dq = Math.abs(rq - q), dr = Math.abs(rr - r), ds = Math.abs(rs - s);
        if (dq > dr && dq > ds) rq = -rr - rs;
        else if (dr > ds) rr = -rq - rs;
        return field.grid.cell((int) rq, (int) rr);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (field == null) return false;
        int chip = chipAt(mx, my);
        if (chip >= 0) {
            selected = chip;
            return true;
        }
        int c = cellAt(mx, my);
        if (c < 0 || !field.free(c)) return false;
        result = null;
        if (button == 1) chosen.remove(c);
        else if (selected >= 0) {
            chosen.put(c, selected);
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    arcanum.core.Reg.sfx("weave.place"), 0.9f + 0.2f * (float) Math.random()));
        }
        if (c == hintCell) hintCell = -1;
        return true;
    }

    // ---------- Отрисовка ----------

    /** Появление окна (п. 4.55). */
    private final long opened = net.minecraft.Util.getMillis();

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        renderWeave(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
    }

    /** Затемнение — во весь экран, проявляется вместе с окном (п. 4.55). */
    @Override
    protected void renderMenuBackground(GuiGraphics g) {
        UiMotion.flat(g, opened, () -> super.renderMenuBackground(g));
    }

    private void renderWeave(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        ResearchTableBlockEntity t = minecraft.level != null && minecraft.level.getBlockEntity(table) instanceof ResearchTableBlockEntity be ? be : null;
        if (field == null) {
            renderList(g, t);
        } else {
            renderBoard(g, mouseX, mouseY);
            renderPalette(g, mouseX, mouseY);
            renderFooter(g, t);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        PaperUi.panel(g, left - 2, top - 2, panelW + 4, panelH + 4);
    }

    private void renderList(GuiGraphics g, @Nullable ResearchTableBlockEntity t) {
        g.drawString(font, Component.translatable("gui.arcanum.weave.list"), left + 10, top + 8, COL_INK, false);
        if (pending().isEmpty()) g.drawString(font, Component.translatable("gui.arcanum.weave.none"), left + 10, top + 30, COL_SOFT, false);
        renderSupplies(g, t, top + panelH - 22);
        if (result != null && result.getBoolean("solved")) renderResult(g, left + 220, top + 30);
        else g.drawString(font, status, left + 10, top + panelH - 11, COL_SOFT, false);
    }

    private void renderSupplies(GuiGraphics g, @Nullable ResearchTableBlockEntity t, int y) {
        Component s = t == null ? Component.translatable("gui.arcanum.weave.no_table")
                : Component.translatable("gui.arcanum.weave.supplies", t.parchment().getCount(), t.ink());
        g.drawString(font, s, left + 10, y, COL_SOFT, false);
    }

    private void renderResult(GuiGraphics g, int x, int y) {
        CompoundTag r = result;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("gui.arcanum.weave.solved").withStyle(ChatFormatting.DARK_GREEN));
        lines.add(Component.translatable(r.getBoolean("elegant") ? "gui.arcanum.weave.elegant" : "gui.arcanum.weave.not_elegant",
                r.getInt("used"), r.getInt("min_len") + WeaveMath.ELEGANT_SLACK));
        lines.add(Component.translatable(r.getInt("repeats") == 0 ? "gui.arcanum.weave.no_repeats" : "gui.arcanum.weave.repeats", r.getInt("repeats")));
        if (r.getInt("resonances") > 0) lines.add(Component.translatable("gui.arcanum.weave.resonance", r.getInt("resonances")));
        if (r.getInt("distorted") > 0) lines.add(Component.translatable("gui.arcanum.weave.distorted_used", r.getInt("distorted")));
        lines.add(Component.translatable(r.getBoolean("insight") ? "gui.arcanum.weave.insight" : "gui.arcanum.weave.no_insight", r.getInt("chance")));
        for (Component c : lines) {
            for (var line : font.split(c, Math.max(80, left + panelW - x - 6))) {
                g.drawString(font, line, x, y, COL_INK, false);
                y += 10;
            }
        }
    }

    private void renderBoard(GuiGraphics g, int mouseX, int mouseY) {
        layoutBoard();
        Map<Integer, Integer> placed = actual();
        Set<Integer> comp = WeaveMath.component(field, placed, graph);
        int hover = cellAt(mouseX, mouseY);
        int w = (int) Math.round(Math.sqrt(3) * cellSize) + 1, h = (int) Math.round(2 * cellSize) + 1;
        var known = Minecraft.getInstance().level.registryAccess();
        for (int c = 0; c < field.grid.size(); c++) {
            int x = (int) Math.round(px(c) - w / 2.0), y = (int) Math.round(py(c) - h / 2.0);
            int e = WeaveMath.at(field, placed, c);
            int color = field.voids[c] ? COL_VOID : e >= 0 ? 0xFF000000 | Essences.color(known, ResourceLocation.parse(graph.ids.get(e))) : 0xFFF8EFD6;
            tinted(g, HEX, x, y, w, h, color);
            if (field.anchorEss[c] >= 0) tinted(g, RING, x, y, w, h, comp.contains(c) ? COL_GOLD : COL_INK);
            else if (field.distorted[c]) tinted(g, RING, x, y, w, h, 0xFF3A5795);
            if (c == hintCell) tinted(g, RING, x, y, w, h, 0xFF92ABE3);
            if (c == hover && field.free(c)) tinted(g, RING, x, y, w, h, 0xFF94701F);
        }
        // Связи: золотая точка — родственные соседи (яркая — в сети от первого якоря), красная — разрыв.
        for (int c = 0; c < field.grid.size(); c++) {
            int e = WeaveMath.at(field, placed, c);
            if (e < 0) continue;
            for (int n : field.grid.nbr[c]) {
                if (n < c) continue;
                int f = WeaveMath.at(field, placed, n);
                if (f < 0) continue;
                float mx = (float) (px(c) + px(n)) / 2f, my = (float) (py(c) + py(n)) / 2f;
                boolean kin = graph.related(e, f), linked = kin && comp.contains(c) && comp.contains(n);
                int col = kin ? (linked ? COL_GOLD : COL_GOLD_DIM) : COL_BAD;
                // бусина на стыке: в сети от первого якоря — дышит золотым светом
                if (linked) UiShapes.dot(g, mx, my, 4.4f, UiShapes.alpha(0xF4C24A, 0.3f + 0.15f * net.minecraft.util.Mth.sin((net.minecraft.Util.getMillis() % 600_000L) / 420f + c)));
                UiShapes.dot(g, mx, my, 2.7f, 0xFF2C2014);
                UiShapes.dot(g, mx, my, 2f, col);
                UiShapes.dot(g, mx - 0.5f, my - 0.6f, 0.6f, 0xC0FFFFFF);
            }
        }
        // Знаки эссенций (подсказка — полупрозрачным знаком на пустой клетке).
        for (int c = 0; c < field.grid.size(); c++) {
            int e = WeaveMath.at(field, placed, c);
            int shown = e >= 0 ? e : (c == hintCell ? hintEss : -1);
            if (shown < 0) continue;
            int ix = (int) Math.round(px(c)) - EssenceIcons.SIZE / 2, iy = (int) Math.round(py(c)) - EssenceIcons.SIZE / 2;
            if (e < 0) {
                RenderSystem.enableBlend();
                g.setColor(1f, 1f, 1f, 0.55f);
            }
            EssenceIcons.draw(g, ResourceLocation.parse(graph.ids.get(shown)), ix, iy);
            g.setColor(1f, 1f, 1f, 1f);
        }
        if (hover >= 0) {
            int e = WeaveMath.at(field, placed, hover);
            List<Component> tip = new ArrayList<>();
            if (field.voids[hover]) tip.add(Component.translatable("gui.arcanum.weave.void"));
            else if (e >= 0) tip.add(describe(e));
            if (field.distorted[hover]) tip.add(Component.translatable("gui.arcanum.weave.distorted").withStyle(ChatFormatting.BLUE));
            if (!tip.isEmpty()) g.renderComponentTooltip(font, tip, mouseX, mouseY);
        }
        // Задание: какие якоря соединить.
        MutableComponent goal = Component.empty();
        for (int i = 0; i < field.anchorCells.length; i++) {
            if (i > 0) goal.append(", ");
            goal.append(Essences.name(ResourceLocation.parse(graph.ids.get(field.anchorEss[field.anchorCells[i]]))));
        }
        // цель — в углу слева от поля: переносится, чтобы не лечь на верхние клетки; угол узок — строкой над полем
        Component task = Component.translatable("gui.arcanum.weave.goal", goal);
        int line = top + 2;
        if (goalAbove) PaperUi.fitted(g, font, task, left + 4, line, panelW - PALETTE_W - 12, COL_INK, false);
        else for (var part : font.split(task, goalRoom())) {
            g.drawString(font, part, left + 4, line, COL_INK, false);
            line += 9;
        }
        // «Завершить» доступно, когда сеть уже замкнута: сервер проверит то же самое.
        if (finishButton != null) finishButton.active = comp.containsAll(java.util.Arrays.stream(field.anchorCells).boxed().toList());
    }

    private void tinted(GuiGraphics g, ResourceLocation tex, int x, int y, int w, int h, int argb) {
        g.setColor(((argb >> 16) & 255) / 255f, ((argb >> 8) & 255) / 255f, (argb & 255) / 255f, ((argb >>> 24) & 255) / 255f);
        g.blit(tex, x, y, w, h, 0, 0, TEX_W, TEX_H, TEX_W, TEX_H);
        g.setColor(1f, 1f, 1f, 1f);
    }

    /** «Пламя · уровень 1 · из неё: …» — для подсказки и карточки выбранной эссенции (потомки видны, решение п. 4.12). */
    private Component describe(int e) {
        MutableComponent c = Essences.name(ResourceLocation.parse(graph.ids.get(e))).copy().withStyle(ChatFormatting.WHITE);
        if (graph.parents[e].length > 0) {
            c.append(Component.literal(" = ").withStyle(ChatFormatting.GRAY));
            for (int i = 0; i < graph.parents[e].length; i++) {
                if (i > 0) c.append(Component.literal(" + ").withStyle(ChatFormatting.GRAY));
                c.append(Essences.name(ResourceLocation.parse(graph.ids.get(graph.parents[e][i]))).copy().withStyle(ChatFormatting.GRAY));
            }
        }
        return c;
    }

    private Component children(int e) {
        MutableComponent c = Component.empty();
        int n = 0;
        for (int k : graph.children[e]) {
            if (!demo && !ClientHooks.knowledge.knownEssences.contains(ResourceLocation.parse(graph.ids.get(k)))) continue;
            if (n++ > 0) c.append(", ");
            c.append(Essences.name(ResourceLocation.parse(graph.ids.get(k))));
        }
        return n == 0 ? Component.translatable("gui.arcanum.weave.no_children") : Component.translatable("gui.arcanum.weave.children", c);
    }

    // ---------- Палитра ----------

    private int chipX(int i) {
        return left + panelW - PALETTE_W + (i % 9) * CHIP;
    }

    private int chipY(int i) {
        return top + 17 + (i / 9) * CHIP;
    }

    private int chipAt(double mx, double my) {
        for (int i = 0; i < paletteOrder.size(); i++) {
            int x = chipX(i), y = chipY(i);
            if (mx >= x && mx < x + CHIP - 1 && my >= y && my < y + CHIP - 1) return paletteOrder.get(i);
        }
        return -1;
    }

    private void renderPalette(GuiGraphics g, int mouseX, int mouseY) {
        int x0 = left + panelW - PALETTE_W;
        if (selected >= 0) {
            PaperUi.fitted(g, font, Component.literal(describe(selected).getString()), x0, top + 4, PALETTE_W, COL_INK, false);
            // потомки — под палитрой: список бывает в пять строк, над ней он обрывался на запятой (п. 4.120)
            int y = chipY(paletteOrder.size() - 1) + CHIP + 5;
            PaperUi.block(g, font, children(selected), x0, y, PALETTE_W, top + panelH - 27 - y, COL_SOFT);
        }
        var access = Minecraft.getInstance().level.registryAccess();
        int hovered = -1;
        for (int i = 0; i < paletteOrder.size(); i++) {
            int e = paletteOrder.get(i), x = chipX(i), y = chipY(i);
            int color = 0xFF000000 | Essences.color(access, ResourceLocation.parse(graph.ids.get(e)));
            if (e == selected) UiShapes.image(g, "chip_ring", x - 2, y - 2, CHIP + 3, CHIP + 3, 0xFFFFFFFF);
            UiShapes.image(g, "chip", x, y, CHIP - 1, CHIP - 1, color);
            EssenceIcons.draw(g, ResourceLocation.parse(graph.ids.get(e)), x + (CHIP - 1 - EssenceIcons.SIZE) / 2, y + (CHIP - 1 - EssenceIcons.SIZE) / 2);
            if (mouseX >= x && mouseX < x + CHIP - 1 && mouseY >= y && mouseY < y + CHIP - 1) hovered = e;
        }
        if (paletteOrder.isEmpty()) g.drawString(font, Component.translatable("gui.arcanum.weave.no_essences"), x0, top + 17, COL_SOFT, false);
        if (hovered >= 0) g.renderComponentTooltip(font, List.of(describe(hovered), children(hovered)), mouseX, mouseY);
    }

    private void renderFooter(GuiGraphics g, @Nullable ResearchTableBlockEntity t) {
        Component stats = Component.translatable("gui.arcanum.weave.stats", chosen.size(), minLen + WeaveMath.ELEGANT_SLACK);
        PaperUi.fitted(g, font, stats, left + 4, top + panelH - 22, panelW - PALETTE_W - 12, COL_SOFT, false);
        Component supplies = t == null ? Component.translatable("gui.arcanum.weave.no_table")
                : Component.translatable("gui.arcanum.weave.supplies", t.parchment().getCount(), t.ink());
        int color = t != null && t.canAfford(chosen.size()) ? COL_SOFT : COL_BAD;
        int y = top + panelH - 22;
        for (var line : font.split(supplies, PALETTE_W)) {
            g.drawString(font, line, left + panelW - PALETTE_W, y, color, false);
            y += 9;
        }
        PaperUi.fitted(g, font, status, left + 4, top + panelH - 11, panelW - PALETTE_W - 12, COL_SOFT, false);
    }

    @Override
    public void removed() {
        if (current == this) current = null;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
