package arcanum.client;

import arcanum.angling.StarHook;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Рыбалка на экране (п. 4.146): клюнуло — вокруг прицела сжимается золотое кольцо, это время на подсечку; дальше под прицелом
 * леска от катушки к рыбе: провисает, когда слабая, краснеет и дрожит, когда вот-вот лопнет, а рыба подходит всё ближе.
 */
public final class AnglingHud {
    private AnglingHud() {}

    private static final int W = 104;
    private static float shown, near, pull;

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        StarHook h = StarHook.of(mc.player);
        float dt = delta.getGameTimeDeltaTicks(), partial = delta.getGameTimeDeltaPartialTick(true);
        float cx = g.guiWidth() / 2f, cy = g.guiHeight() / 2f;
        if (h != null && h.state() == StarHook.BITE) {
            float k = Mth.clamp((h.age + partial) / StarHook.BITE_TICKS, 0, 1), r = 19 - 11 * k, a = Math.min(1, (1 - k) * 4);
            UiShapes.arc(g, cx, cy, r - 1.1f, r + 1.1f, 0, 1, UiShapes.alpha(0x201408, 0.35f * a));
            UiShapes.arc(g, cx, cy, r - 0.8f, r + 0.8f, 0, 1, UiShapes.alpha(HookRenderer.mix(0xFFF0B0, 0xF0604C, k), 0.95f * a));
        }
        boolean on = h != null && h.state() == StarHook.FIGHT;
        shown = Mth.clamp(shown + (on ? dt : -dt) / 6f, 0, 1);
        if (h == null || !on) {
            near = 0.32f;
            pull = 0.3f;
            return;
        }
        near += (h.progress() - near) * Math.min(1, dt * 0.35f);
        pull += (h.tension() - pull) * Math.min(1, dt * 0.35f);
        float t = h.age + partial, x0 = cx - W / 2f, y = cy + 30, danger = Mth.clamp((pull - 0.62f) / 0.3f, 0, 1);
        // подложка — тёмная гладь
        UiShapes.arc(g, x0, y, 0, 9.5f, 0, 1, UiShapes.alpha(0x100C18, 0.55f * shown));
        float x1 = x0 + 14 + (W - 14) * (1 - near) + (h.temper() == 2 ? 1.6f * Mth.sin(t * 2.4f) : 0), yf = y + (h.temper() == 1 ? 0.9f * Mth.sin(t * 3) : 0);
        int n = 14;
        float[] pts = new float[(n + 1) * 2], back = new float[(n + 1) * 2];
        float sag = 15 * (1 - Mth.clamp(pull * 1.7f, 0, 1));
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n, bow = 4 * k * (1 - k);
            pts[i * 2] = back[i * 2] = Mth.lerp(k, x0 + 8, x1);
            pts[i * 2 + 1] = Mth.lerp(k, y, yf) + sag * bow + danger * 1.3f * bow * Mth.sin(t * 7 + i * 2);
            back[i * 2 + 1] = pts[i * 2 + 1] + 0.7f;
        }
        UiShapes.line(g, back, 2.6f, UiShapes.alpha(0x100C18, 0.6f * shown));
        UiShapes.line(g, pts, 1.3f + 0.5f * danger, UiShapes.alpha(HookRenderer.tint(pull), shown));
        // катушка: дуга натяжения вокруг неё
        UiShapes.image(g, "hud_socket", x0 - 8, y - 8, 16, 16, UiShapes.alpha(0xFFFFFF, shown));
        UiShapes.arc(g, x0, y, 8.2f, 9.8f, 0, Mth.clamp(pull, 0, 1), UiShapes.alpha(HookRenderer.tint(pull), shown));
        icon(g, new ItemStack(Reg.SILVER_ROD.get()), x0, y, 11, 0);
        Fish f = h.fish();
        float shake = h.temper() == 2 ? 16 * Mth.sin(t * 1.9f) : h.temper() == 1 ? 9 * Mth.sin(t * 3) : 4 * Mth.sin(t * 0.3f);
        icon(g, new ItemStack(f == null ? Items.BUNDLE : Reg.FISH.get(f).get()), x1 + 6, yf + 1, 18, shake);
    }

    private static void icon(GuiGraphics g, ItemStack s, float x, float y, float size, float turn) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(turn));
        g.pose().scale(size / 16f, size / 16f, 1);
        g.renderItem(s, -8, -8);
        g.pose().popPose();
    }
}
