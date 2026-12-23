package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.mob.WanderingArcanist;
import arcanum.tower.errand.Errand;
import arcanum.tower.errand.Errands;
import arcanum.tower.logic.ErrandMath;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Разговор со странствующим арканистом (п. 4.123): слева — он сам и ваша известность, сверху — его слова, ниже —
 * карточки поручений (взятые, готовые к сдаче, предложения) и дверь к товарам. Все данные приходят с сервера.
 */
public class ArcanistScreen extends Screen {
    private static final int W = 292, H = 198, WINDOW = 74, CARD = 41, SHOWN = 3;
    private static final int INK = 0xFF3B2F20, SOFT = 0xFF6B5B45, FADED = 0xFF8A7A60, GOOD = 0xFF3C6E2E;

    private final WanderingArcanist who;
    private final long opened = Util.getMillis();
    private Net.ArcanistTalk talk;
    private int left, top, scroll;
    /** Плавная прокрутка: где лист карточек сейчас (в карточках). */
    private float at;
    private long lastFrame;
    private boolean trading;
    private final List<Button> cardButtons = new ArrayList<>();

    public ArcanistScreen(WanderingArcanist who, Net.ArcanistTalk talk) {
        super(who.getDisplayName());
        this.who = who;
        this.talk = talk;
    }

    /** Пакет с сервера: открыть или обновить открытый экран. */
    public static void onTalk(Net.ArcanistTalk p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ArcanistScreen s && s.who.getId() == p.entity()) {
            s.talk = p;
            s.rebuildWidgets();
        } else if (mc.level != null && mc.level.getEntity(p.entity()) instanceof WanderingArcanist a) mc.setScreen(new ArcanistScreen(a, p));
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        scroll = Mth.clamp(scroll, 0, Math.max(0, talk.errands().size() - SHOWN));
        addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.arcanist.trade"), b -> {
            trading = true;
            send(Errands.TRADE, null);
        }).bounds(left + 6, top + H - 48, WINDOW, 18).build(PaperButton::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.arcanist.bye"), b -> onClose()).bounds(left + 6, top + H - 26, WINDOW, 18).build(PaperButton::new));
        cards();
    }

    /** Кнопки видимых карточек. */
    private void cards() {
        cardButtons.forEach(this::removeWidget);
        cardButtons.clear();
        int active = (int) talk.errands().stream().filter(v -> v.state() != Errands.State.OFFER).count();
        for (int i = 0; i < SHOWN && scroll + i < talk.errands().size(); i++) {
            Errands.View v = talk.errands().get(scroll + i);
            int x = left + W - 64, y = cardY(i) + CARD - 18; // ниже строки «принести»
            int action = switch (v.state()) {
                case OFFER -> Errands.ACCEPT;
                case READY -> Errands.TURN_IN;
                case ACTIVE -> Errands.ABANDON;
            };
            String label = switch (v.state()) {
                case OFFER -> "accept";
                case READY -> "turn_in";
                case ACTIVE -> "abandon";
            };
            Button b = Button.builder(Component.translatable("gui.arcanum.arcanist." + label), w -> send(action, v.id())).bounds(x, y, 56, 16).build(PaperButton::new);
            b.active = v.state() != Errands.State.OFFER || active < ErrandMath.MAX_ACTIVE;
            cardButtons.add(addRenderableWidget(b));
        }
    }

    private int cardY(int i) {
        return top + 62 + i * (CARD + 2);
    }

    private void send(int action, ResourceLocation id) {
        PacketDistributor.sendToServer(new Net.ArcanistAction(who.getId(), action, id == null ? ArcanumMod.rl("none") : id));
    }

    @Override
    public void onClose() {
        send(Errands.CLOSE, null);
        super.onClose();
    }

    @Override
    public void removed() {
        if (!trading && minecraft != null && minecraft.player != null) send(Errands.CLOSE, null);
        super.removed();
    }

    @Override
    public void tick() {
        if (!who.isAlive() || who.isRemoved() || minecraft == null || minecraft.player == null || who.distanceToSqr(minecraft.player) > 100) onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int next = Mth.clamp(scroll - (int) Math.signum(dy), 0, Math.max(0, talk.errands().size() - SHOWN));
        if (next == scroll) return super.mouseScrolled(mx, my, dx, dy);
        scroll = next;
        UiMotion.page();
        cards();
        return true;
    }

    /** Карточка под курсором: её слова арканист и говорит. */
    private Errands.View hovered(double mx, double my) {
        if (mx < left + WINDOW + 14 || mx > left + W - 6) return null;
        for (int i = 0; i < SHOWN && scroll + i < talk.errands().size(); i++) if (my >= cardY(i) && my < cardY(i) + CARD) return talk.errands().get(scroll + i);
        return null;
    }

    private Component speech(double mx, double my) {
        Errands.View v = hovered(mx, my);
        if (v != null) return Component.translatable(Errand.key(v.id()) + ".text");
        if (talk.errands().stream().anyMatch(e -> e.state() == Errands.State.READY)) return Component.translatable("gui.arcanum.arcanist.speech.ready");
        return Component.translatable("gui.arcanum.arcanist.speech." + ErrandMath.tier(talk.renown()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.flat(g, opened, () -> super.renderBackground(g, mouseX, mouseY, partialTick));
        PaperUi.panel(g, left, top, W, H);
        PaperUi.ribbon(g, font, title, left - 2, top - 2);
        int x = left + 6, y = top + 18;
        g.blitSprite(ArcanumMod.rl("bestiary_frame"), x, y, WINDOW, WINDOW + 14);
        g.blitSprite(ArcanumMod.rl("bestiary_plinth"), x + 9, y + WINDOW - 4, WINDOW - 18, 12);
        portrait(g, x, y, mouseX, mouseY);
        renown(g, x, y + WINDOW + 19);

        int cx = left + WINDOW + 14, cw = W - WINDOW - 20;
        PaperUi.block(g, font, speech(mouseX, mouseY), cx, top + 19, cw, 36, INK);
        PaperUi.divider(g, cx, top + 57, cw);
        if (talk.errands().isEmpty()) PaperUi.block(g, font, Component.translatable("gui.arcanum.arcanist.none"), cx, top + 70, cw, 60, FADED);
        long now = Util.getMillis();
        float dt = lastFrame == 0 ? 1f : Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        at += (scroll - at) * Math.min(1f, dt * 14f);
        if (Math.abs(at - scroll) < 0.01f) at = scroll;
        UiMotion.scissor(g, cx - 2, top + 60, left + W - 4, top + H - 6);
        float slide = (scroll - at) * (CARD + 2);
        for (int i = -1; i <= SHOWN; i++) {
            int k = scroll + i;
            if (k >= 0 && k < talk.errands().size()) card(g, talk.errands().get(k), cx, cardY(i) + Math.round(slide), cw, mouseX, mouseY);
        }
        g.disableScissor();
        if (talk.errands().size() > SHOWN) { // бегунок
            int track = SHOWN * (CARD + 2) - 2, h = track * SHOWN / talk.errands().size();
            float to = at / (talk.errands().size() - SHOWN);
            g.fill(left + W - 5, cardY(0), left + W - 3, cardY(0) + track, 0x303B2F20);
            g.fill(left + W - 5, cardY(0) + Math.round((track - h) * to), left + W - 3, cardY(0) + Math.round((track - h) * to) + h, 0xB0826234);
        }
    }

    /** Известность: ступень словом и склянка до следующей. */
    private void renown(GuiGraphics g, int x, int y) {
        int tier = ErrandMath.tier(talk.renown()), next = ErrandMath.toNext(talk.renown());
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.arcanist.tier." + tier), x, y, WINDOW, INK, false);
        float full = next == 0 ? 1f : talk.renown() / (float) (talk.renown() + next);
        UiShapes.vial(g, x, y + 11, WINDOW, full, 0xFF6E86D8, 0f, 0);
        PaperUi.fitted(g, font, next == 0 ? Component.translatable("gui.arcanum.arcanist.renown.max", talk.renown())
                : Component.translatable("gui.arcanum.arcanist.renown", talk.renown(), talk.renown() + next), x, y + 24, WINDOW, SOFT, false);
    }

    private void card(GuiGraphics g, Errands.View v, int x, int y, int w, int mouseX, int mouseY) {
        boolean ready = v.state() == Errands.State.READY;
        PaperUi.inset(g, x, y, w, CARD);
        if (ready) g.renderOutline(x, y, w, CARD, 0xC0B88A30);
        PaperUi.slot(g, x + 5, y + 5);
        ItemStack icon = icon(v);
        g.renderItem(icon, x + 5, y + 5);
        int tx = x + 27, tw = w - 32;
        PaperUi.fitted(g, font, Component.translatable(Errand.key(v.id())), tx, y + 4, tw, INK, false);
        Component goal = Component.translatable(v.kind() == Errand.Kind.BRING ? "gui.arcanum.arcanist.bring" : "gui.arcanum.arcanist.hunt", target(v), v.count());
        PaperUi.fitted(g, font, goal, tx, y + 14, tw, SOFT, false);
        int rx = tx - 1, ry = y + CARD - 18;
        if (v.state() == Errands.State.ACTIVE) {
            Component n = Component.translatable("gui.arcanum.arcanist.progress", v.progress(), v.count());
            g.drawString(font, n, x + 5 + 8 - Math.min(font.width(n), 22) / 2, y + CARD - 13, SOFT, false);
        } else if (ready) g.drawString(font, "✔", x + 10, y + CARD - 13, GOOD, false);
        // награда
        for (ItemStack r : v.rewards()) {
            g.renderItem(r, rx, ry);
            g.renderItemDecorations(font, r, rx, ry);
            rx += 18;
        }
        int points = v.observation() + v.theory();
        if (points > 0 && rx + 26 < x + w - 60) {
            UiShapes.image(g, "hud_socket_on", rx + 1, ry + 1, 14, 14, 0xFFFFFFFF);
            Component p = Component.literal("+" + points);
            g.drawString(font, p, rx + 8 - font.width(p) / 2, ry + 4, 0xFFF4E6B0, true);
        }
    }

    private static ItemStack icon(Errands.View v) {
        String id = v.target();
        if (v.kind() == Errand.Kind.BRING) {
            if (!id.startsWith("#")) return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
            var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, ResourceLocation.parse(id.substring(1)));
            var list = BuiltInRegistries.ITEM.getTag(tag).map(s -> s.stream().toList()).orElse(List.of());
            return list.isEmpty() ? new ItemStack(Items.PAPER) : new ItemStack(list.get((int) (Util.getMillis() / 1200 % list.size())));
        }
        if (id.startsWith("#")) return new ItemStack(Items.IRON_SWORD);
        SpawnEggItem egg = SpawnEggItem.byId(BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id)));
        return new ItemStack(egg == null ? Items.IRON_SWORD : egg);
    }

    private static Component target(Errands.View v) {
        String id = v.target();
        if (id.startsWith("#")) return Component.translatable(Errand.key(v.id()) + ".goal");
        ResourceLocation rl = ResourceLocation.parse(id);
        return v.kind() == Errand.Kind.BRING ? BuiltInRegistries.ITEM.get(rl).getDescription() : BuiltInRegistries.ENTITY_TYPE.get(rl).getDescription();
    }

    /** Он сам, по пояс и крупно; смотрит на курсор. */
    private void portrait(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        float cx = x + WINDOW / 2f, dx = (float) Math.atan((cx - mouseX) / 60f), dy = (float) Math.atan((y + 30 - mouseY) / 60f);
        float body = who.yBodyRot, bodyO = who.yBodyRotO, yaw = who.getYRot(), yawO = who.yRotO, head = who.yHeadRot, headO = who.yHeadRotO, pitch = who.getXRot(), pitchO = who.xRotO;
        who.yBodyRot = who.yBodyRotO = 180f + dx * 16f;
        who.setYRot(180f + dx * 30f);
        who.yRotO = who.yHeadRot = who.yHeadRotO = who.getYRot();
        who.setXRot(-dy * 14f);
        who.xRotO = who.getXRot();
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI), tilt = new Quaternionf().rotateX(dy * 0.2f - 0.08f);
        pose.mul(tilt);
        tilt.conjugate();
        UiMotion.scissor(g, x + 3, y + 3, x + WINDOW - 3, y + WINDOW + 11);
        InventoryScreen.renderEntityInInventory(g, cx, y + WINDOW + 2f, 27f, new Vector3f(0f, 0f, 0f), pose, tilt, who);
        g.disableScissor();
        who.yBodyRot = body;
        who.yBodyRotO = bodyO;
        who.setYRot(yaw);
        who.yRotO = yawO;
        who.yHeadRot = head;
        who.yHeadRotO = headO;
        who.setXRot(pitch);
        who.xRotO = pitchO;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
        for (int i = 0; i < SHOWN && scroll + i < talk.errands().size(); i++) { // подсказки наград
            Errands.View v = talk.errands().get(scroll + i);
            int rx = left + WINDOW + 14 + 26, ry = cardY(i) + CARD - 18;
            for (ItemStack r : v.rewards()) {
                if (mouseX >= rx && mouseX < rx + 17 && mouseY >= ry && mouseY < ry + 17) g.renderTooltip(font, r, mouseX, mouseY);
                rx += 18;
            }
            if (v.observation() + v.theory() > 0 && mouseX >= rx && mouseX < rx + 17 && mouseY >= ry && mouseY < ry + 17)
                g.renderTooltip(font, Component.translatable("gui.arcanum.arcanist.points", v.observation(), v.theory()), mouseX, mouseY);
        }
    }
}
