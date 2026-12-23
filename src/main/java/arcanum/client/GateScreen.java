package arcanum.client;

import java.util.ArrayList;
import java.util.List;

import arcanum.ArcanumMod;
import arcanum.gate.GateBlockEntity;
import arcanum.gate.Gates;
import arcanum.gate.logic.GateMath;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.GlobalPos;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Окно Врат (п. 4.124): слева — сами врата, в проёме проступает цвет тропы под курсором; справа — имя и список троп. */
public class GateScreen extends Screen {
    private static final int W = 300, H = 190, WINDOW = 106, ROW = 21;
    private static final int INK = 0xFF3B2F20, SOFT = 0xFF6B5B45, FADED = 0xFF8A7A60, BAD = 0xFF9A3322;

    private final GateBlockEntity gate;
    private final long opened = Util.getMillis();
    private Gates.View view;
    private int left, top;
    private EditBox name;
    /** Строка, у которой ждём второго нажатия «разорвать». */
    private int cutting = -1;
    private float film;
    private int filmColor;
    private long lastFrame;

    public GateScreen(GateBlockEntity gate, Gates.View view) {
        super(Gates.title(view.name(), view.pos()));
        this.gate = gate;
        this.view = view;
        filmColor = view.color();
    }

    /** Пакет с сервера: открыть, обновить или — когда проход открылся — закрыть окно, чтобы не мешало войти. */
    public static void onView(Gates.View v) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof GateScreen s && s.view.pos().equals(v.pos())) {
            boolean go = v.open() && !s.view.open();
            s.view = v;
            s.cutting = -1;
            if (go) s.onClose();
            else s.rebuildWidgets();
        } else if (v.show() && mc.level != null && Gates.at(mc.level, v.pos()) instanceof GateBlockEntity be) mc.setScreen(new GateScreen(be, v));
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        int x = left + WINDOW + 14, w = W - WINDOW - 22;
        String was = name == null ? view.name() : name.getValue();
        name = new EditBox(font, x + 5, top + 26, w - 10, 12, Component.translatable("gui.arcanum.gate.name"));
        name.setBordered(false);
        name.setTextShadow(false);
        name.setTextColor(INK & 0xFFFFFF);
        name.setMaxLength(32);
        name.setValue(was);
        name.setHint(Gates.title("", view.pos()).copy().withStyle(s -> s.withColor(FADED & 0xFFFFFF)));
        addRenderableWidget(name);
        if (view.open()) addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.gate.close"), b -> send(Gates.CLOSE, 0, ""))
                .bounds(left + 8, top + H - 26, WINDOW - 2, 18).build(PaperButton::new));
        for (int i = 0; i < view.paths().size(); i++) {
            int row = i, y = rowY(i);
            Button go = Button.builder(Component.translatable("gui.arcanum.gate.open"), b -> send(Gates.OPEN, row, "")).bounds(left + W - 78, y + 2, 52, 16).build(PaperButton::new);
            go.active = !view.open() && (view.paths().get(i).cost() <= view.ether() || creative());
            addRenderableWidget(go);
            addRenderableWidget(Button.builder(Component.literal(cutting == i ? "?" : "×"), b -> {
                if (cutting == row) send(Gates.UNLINK, row, "");
                else {
                    cutting = row;
                    rebuildWidgets();
                }
            }).bounds(left + W - 24, y + 2, 16, 16).build(PaperButton::new));
        }
    }

    private static boolean creative() {
        var p = Minecraft.getInstance().player;
        return p != null && p.getAbilities().instabuild;
    }

    private int rowY(int i) {
        return top + 57 + i * ROW;
    }

    private void send(int action, int index, String text) {
        PacketDistributor.sendToServer(new Gates.Action(view.pos(), action, index, text));
    }

    /** Имя уходит на сервер, когда его дописали: Enter или закрытие окна. */
    private void rename() {
        if (name != null && !name.getValue().strip().equals(view.name())) send(Gates.RENAME, 0, name.getValue().strip());
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (name.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            rename();
            name.setFocused(false);
            setFocused(null);
            return true;
        }
        if (!name.isFocused() && minecraft != null && minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        rename();
        super.onClose();
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.player == null || gate.isRemoved() || minecraft.player.distanceToSqr(Vec3.atCenterOf(view.pos())) > 64) onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int hovered(double mx, double my) {
        if (mx < left + WINDOW + 12 || mx > left + W - 6) return -1;
        for (int i = 0; i < view.paths().size(); i++) if (my >= rowY(i) && my < rowY(i) + ROW - 1) return i;
        return -1;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.flat(g, opened, () -> super.renderBackground(g, mouseX, mouseY, partialTick));
        PaperUi.panel(g, left, top, W, H);
        PaperUi.ribbon(g, font, Component.translatable("block.arcanum.path_gate"), left - 2, top - 2);
        int hover = hovered(mouseX, mouseY);
        long now = Util.getMillis();
        float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean show = hover >= 0 || view.open();
        if (hover >= 0) filmColor = film < 0.05f ? view.paths().get(hover).color() : DeviceFx.mix(filmColor, view.paths().get(hover).color(), Math.min(1, dt * 9));
        else if (view.open()) filmColor = gate.targetColor();
        film = Mth.clamp(film + (show ? dt * 5 : -dt * 4), 0, 1);

        // врата: стоят на постаменте, в проёме — цвет тропы
        int x = left + 7, y = top + 20, fh = 116;
        g.blitSprite(ArcanumMod.rl("bestiary_frame"), x, y, WINDOW, fh);
        g.blitSprite(ArcanumMod.rl("bestiary_plinth"), x + 5, y + fh - 17, WINDOW - 10, 12);
        UiMotion.scissor(g, x + 3, y + 3, x + WINDOW - 3, y + fh - 3);
        GateRenderer.inGui(g, gate, x + WINDOW / 2f, y + fh - 15, 17.5f, 14 * Mth.sin((now - opened) / 2600f), filmColor, film * film * (3 - 2 * film));
        g.disableScissor();
        // запас эфира
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.gate.ether", (int) view.ether(), (int) GateMath.CAPACITY), x, y + fh + 5, WINDOW, SOFT, false);
        float cost = hover < 0 ? 0 : view.paths().get(hover).cost();
        UiShapes.vial(g, x, y + fh + 15, WINDOW, view.ether() / GateMath.CAPACITY, 0xFF000000 | view.color(), 0f, 0);
        if (cost > 0) { // сколько уйдёт на переход
            boolean poor = cost > view.ether() && !creative();
            PaperUi.fitted(g, font, Component.translatable("gui.arcanum.gate.cost", (int) cost), x, y + fh + 28, WINDOW, poor ? BAD : INK, false);
        }

        int cx = left + WINDOW + 14, cw = W - WINDOW - 22;
        PaperUi.inset(g, cx, top + 20, cw, 20);
        PaperUi.divider(g, cx, top + 44, cw);
        if (view.paths().isEmpty()) {
            PaperUi.block(g, font, Component.translatable("gui.arcanum.gate.none"), cx + 2, top + 60, cw - 4, 100, SOFT);
            return;
        }
        for (int i = 0; i < view.paths().size(); i++) row(g, view.paths().get(i), cx, rowY(i), cw, i == hover);
    }

    private void row(GuiGraphics g, Gates.Path p, int x, int y, int w, boolean hover) {
        PaperUi.inset(g, x, y, w, ROW - 1);
        if (hover) g.renderOutline(x, y, w, ROW - 1, 0xC0B88A30);
        // самоцвет в цвет тех врат
        UiShapes.image(g, "hud_socket_on", x + 3, y + 3, 14, 14, 0xFFFFFFFF);
        UiShapes.dot(g, x + 10, y + 10, 4.2f, 0xFF000000 | DeviceFx.mix(p.color(), 0x000000, 0.35f));
        UiShapes.dot(g, x + 10, y + 10, 3.4f, 0xFF000000 | p.color());
        UiShapes.dot(g, x + 8.8f, y + 8.6f, 1.2f, 0xE0FFFFFF);
        int tw = w - 100;
        PaperUi.fitted(g, font, Gates.title(p.name(), p.at().pos()), x + 21, y + 2, tw, INK, false);
        boolean poor = p.cost() > view.ether() && !creative();
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.gate.where", where(p.at()), p.cost()), x + 21, y + 11, tw, poor ? BAD : SOFT, false);
    }

    /** Свой мир — расстояние, чужой — его имя. */
    private Component where(GlobalPos at) {
        if (minecraft != null && minecraft.level != null && at.dimension() == minecraft.level.dimension()) {
            double dx = at.pos().getX() - view.pos().getX(), dz = at.pos().getZ() - view.pos().getZ();
            return Component.translatable("gui.arcanum.gate.blocks", Math.round(Math.sqrt(dx * dx + dz * dz)));
        }
        ResourceLocation id = at.dimension().location();
        String key = "gui.arcanum.gate.world." + id.getNamespace() + "." + id.getPath();
        return Language.getInstance().has(key) ? Component.translatable(key) : Component.literal(id.getPath().replace('_', ' '));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
        for (int i = 0; i < view.paths().size(); i++) {
            int y = rowY(i) + 2;
            if (mouseX >= left + W - 24 && mouseX < left + W - 8 && mouseY >= y && mouseY < y + 16) {
                List<Component> tip = new ArrayList<>();
                tip.add(Component.translatable(cutting == i ? "gui.arcanum.gate.cut.sure" : "gui.arcanum.gate.cut"));
                g.renderComponentTooltip(font, tip, mouseX, mouseY);
            }
        }
    }
}
