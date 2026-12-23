package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.familiar.Bond;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.logic.BondMath;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Карточка фамильяра (п. 4.121): живой портрет на постаменте, здоровье, уровень, приказы, три умения (открываются с первого,
 * третьего и пятого уровня), снять седло и отпустить на волю.
 */
public class FamiliarScreen extends Screen {
    private static final int W = 252, H = 186, WINDOW = 66, INK = 0xFF3B2F20, SOFT = 0xFF6B5B45, FADED = 0xFF8A7A60;
    private static final ResourceLocation HEART = ResourceLocation.withDefaultNamespace("hud/heart/full");

    private final Familiar familiar;
    private final long opened = Util.getMillis();
    private final PaperButton[] orders = new PaperButton[3];
    private Button saddle, free;
    /** Когда нажали «отпустить» в первый раз: второе нажатие — подтверждение. */
    private long asked;
    private int left, top;

    public FamiliarScreen(Familiar familiar) {
        super(familiar.beast().getDisplayName());
        this.familiar = familiar;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        FamiliarKind k = familiar.familiarKind();
        int x = left + 84, w = 54;
        for (int i = 0; i < 3; i++) {
            Bond.Order o = Bond.Order.of(i);
            Component label = Component.translatable(o == Bond.Order.ROAM ? "gui.arcanum.familiar.order.roam." + k.id : "gui.arcanum.familiar.order." + o.id());
            int action = i;
            orders[i] = (PaperButton) addRenderableWidget(Button.builder(label, b -> send(action)).bounds(x + i * (w + 2), top + 30, w, 18).build(PaperButton::new));
        }
        saddle = addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.familiar.unsaddle"), b -> send(4))
                .bounds(left + 84, top + H - 22, 82, 18).build(PaperButton::new));
        free = addRenderableWidget(Button.builder(Component.translatable("gui.arcanum.familiar.release"), b -> {
            if (Util.getMillis() - asked < 4000) {
                send(3);
                onClose();
            } else asked = Util.getMillis();
        }).bounds(left + 168, top + H - 22, 82, 18).build(PaperButton::new));
        refresh();
    }

    private void send(int action) {
        PacketDistributor.sendToServer(new Net.FamiliarOrder(familiar.beast().getId(), action));
    }

    private void refresh() {
        Bond b = familiar.bond();
        for (int i = 0; i < 3; i++) orders[i].selected(b.order().ordinal() == i);
        saddle.visible = b.saddled();
        free.setMessage(Component.translatable(Util.getMillis() - asked < 4000 ? "gui.arcanum.familiar.release_sure" : "gui.arcanum.familiar.release"));
    }

    @Override
    public void tick() {
        Mob mob = familiar.beast();
        if (!mob.isAlive() || mob.isRemoved() || minecraft == null || minecraft.player == null || !familiar.bond().ownedBy(minecraft.player)
                || mob.distanceToSqr(minecraft.player) > 24 * 24) onClose();
        else refresh();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.flat(g, opened, () -> super.renderBackground(g, mouseX, mouseY, partialTick));
        PaperUi.panel(g, left, top, W, H);
        PaperUi.ribbon(g, font, title, left - 2, top - 2);
        Bond b = familiar.bond();
        Mob mob = familiar.beast();
        FamiliarKind k = familiar.familiarKind();
        int x = left + 6, y = top + 18;
        g.blitSprite(ArcanumMod.rl("bestiary_frame"), x, y, WINDOW, WINDOW);
        g.blitSprite(ArcanumMod.rl("bestiary_plinth"), x + 9, y + WINDOW - 18, 48, 12);
        portrait(g, mob, x, y);
        // здоровье и уровень
        int ty = y + WINDOW + 7;
        g.blitSprite(HEART, x, ty, 9, 9);
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.familiar.health", (int) Math.ceil(mob.getHealth()), Math.round(mob.getMaxHealth())), x + 12, ty + 1, WINDOW - 12, INK, false);
        ty += 15;
        PaperUi.fitted(g, font, Component.translatable("gui.arcanum.familiar.level", b.level()), x, ty, WINDOW, INK, false);
        ty += 11;
        UiShapes.vial(g, x, ty, WINDOW, BondMath.progress(b.xp()), 0xFF000000 | k.color, 0f, 0);
        ty += 13;
        Component xp = b.level() >= BondMath.MAX_LEVEL ? Component.translatable("gui.arcanum.familiar.max")
                : Component.translatable("gui.arcanum.familiar.xp", b.xp() - BondMath.threshold(b.level()), BondMath.threshold(b.level() + 1) - BondMath.threshold(b.level()));
        PaperUi.fitted(g, font, xp, x, ty, WINDOW, SOFT, false);
        // приказ и умения
        int rx = left + 84, rw = W - 88;
        g.drawString(font, Component.translatable("gui.arcanum.familiar.order"), rx, top + 19, SOFT, false);
        PaperUi.divider(g, rx, top + 56, rw);
        int[] need = {1, BondMath.SECOND, BondMath.MASTERY};
        for (int i = 0; i < 3; i++) {
            int ay = top + 64 + i * 33;
            boolean has = b.level() >= need[i];
            UiShapes.image(g, has ? "hud_socket_on" : "hud_socket", rx, ay + 3, 18, 18, 0xFFFFFFFF);
            Component num = Component.literal(String.valueOf(need[i]));
            g.drawString(font, num, rx + 9 - font.width(num) / 2, ay + 8, has ? 0xFFF4D07A : 0xFFB8A888, true);
            String key = "gui.arcanum.familiar." + k.id + "." + (i + 1);
            Component text = i == 0 ? Component.translatable(key, FamiliarHud.ABILITY.getTranslatedKeyMessage()) : Component.translatable(key);
            PaperUi.block(g, font, text, rx + 23, ay, rw - 23, 31, has ? INK : FADED);
        }
    }

    /** Сам зверь на постаменте: поворачивается, поза и движения — настоящие. */
    private void portrait(GuiGraphics g, Mob mob, int x, int y) {
        float spin = 180f + 35f * (float) Math.sin(Util.getMillis() / 1000f * 0.6f);
        float body = mob.yBodyRot, bodyO = mob.yBodyRotO, yaw = mob.getYRot(), yawO = mob.yRotO, head = mob.yHeadRot, headO = mob.yHeadRotO, pitch = mob.getXRot(), pitchO = mob.xRotO;
        mob.yBodyRot = mob.yBodyRotO = mob.yRotO = mob.yHeadRot = mob.yHeadRotO = spin;
        mob.setYRot(spin);
        mob.setXRot(0f);
        mob.xRotO = 0f;
        float scale = Math.min(40f / Math.max(mob.getBbHeight(), 0.4f), 30f / Math.max(mob.getBbWidth(), 0.4f));
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI), tilt = new Quaternionf().rotateX(-0.22f);
        pose.mul(tilt);
        tilt.conjugate();
        UiMotion.scissor(g, x + 3, y + 3, x + WINDOW - 3, y + WINDOW - 3);
        InventoryScreen.renderEntityInInventory(g, x + WINDOW / 2f, y + WINDOW - 13f, scale, new Vector3f(0f, 0f, 0f), pose, tilt, mob);
        g.disableScissor();
        mob.yBodyRot = body;
        mob.yBodyRotO = bodyO;
        mob.setYRot(yaw);
        mob.yRotO = yawO;
        mob.yHeadRot = head;
        mob.yHeadRotO = headO;
        mob.setXRot(pitch);
        mob.xRotO = pitchO;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        UiMotion.begin(g, this, opened);
        super.render(g, mouseX, mouseY, partialTick);
        UiMotion.end(g);
    }
}
