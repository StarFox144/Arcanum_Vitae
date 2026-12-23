package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts.Sigil;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Посох в руке: клавиша R — следующая печать, Shift + R — предыдущая (раздел 2.11 v1.1: F занята ванилью), а также
 * колесо мыши с зажатым Shift (п. 4.61). В левом верхнем углу (п. 4.119) — стеклянная сфера с эфиром: уровень плавно
 * опускается, волна качается, светлый след показывает, сколько только что потрачено; рядом имя активной печати, запас и
 * цена, ниже — круглые гнёзда печатей. Перезарядка сходит с активной печати тёмным сектором.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class StaffHud {
    private StaffHud() {}

    public static final KeyMapping NEXT_SIGIL = new KeyMapping("key.arcanum.next_sigil", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R, "key.categories.arcanum");

    @SubscribeEvent
    static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (NEXT_SIGIL.consumeClick()) {
            if (mc.player == null || !(mc.player.getMainHandItem().getItem() instanceof StaffItem)) continue;
            PacketDistributor.sendToServer(new Net.SelectSigil(Screen.hasShiftDown() ? -1 : 1));
        }
    }

    /** Shift + колесо мыши с посохом в руке — сменить печать (не листать панель быстрого доступа). */
    @SubscribeEvent
    static void onScroll(net.neoforged.neoforge.client.event.InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.options.keyShift.isDown()) return;
        if (!(mc.player.getMainHandItem().getItem() instanceof StaffItem) || event.getScrollDeltaY() == 0) return;
        if (StaffItem.data(mc.player.getMainHandItem()).sigils().size() < 2) return;
        PacketDistributor.sendToServer(new Net.SelectSigil(event.getScrollDeltaY() > 0 ? -1 : 1));
        event.setCanceled(true);
    }

    private static final int ORB = 34, SOCKET = 16, STEP = 15;
    private static final int ETHER = 0x6CC8FF, EMPTY = 0xF07A9A;
    private static final UiShapes.Glide LEVEL = new UiShapes.Glide();
    private static String lastSigil = "";
    private static long changed;

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        ItemStack staff = mc.player.getMainHandItem();
        if (!(staff.getItem() instanceof StaffItem)) return;
        StaffData d = StaffItem.data(staff);
        int x = 3, y = MonocleHud.bottom(mc) + 3; // под плашкой ауры Монокля, если она есть
        long now = Util.getMillis();
        Sigil sigil = d.activeSigil();
        String id = sigil == null ? "" : sigil.id;
        if (!id.equals(lastSigil)) {
            lastSigil = id;
            changed = now;
        }
        float swap = UiMotion.ease(changed, 220);
        boolean poor = sigil != null && d.ether() + 1e-4f < d.cost(sigil);

        // Плашка: имя печати, под ним запас эфира и цена — красная, если эфира не хватает (п. 4.68)
        Component name = sigil == null ? Component.translatable("hud.arcanum.staff_no_sigil").withStyle(ChatFormatting.GRAY)
                : Component.translatable("sigil.arcanum." + sigil.id).withColor(0xF4D07A);
        Component ether = Component.literal(String.format("%.1f", d.ether())).withColor(poor ? 0xFF9AA8 : 0xA8E0FF)
                .append(Component.literal("/" + Math.round(d.capacity())).withColor(0x7FA8C8));
        if (sigil != null) ether = Component.empty().append(ether).append(Component.literal("  −" + String.format("%.1f", d.cost(sigil)))
                .withColor(poor ? 0xFF6A6A : 0xB8B0C8));
        int text = Math.max(mc.font.width(name), mc.font.width(ether));
        RenderSystem.enableBlend();
        g.blitSprite(ArcanumMod.rl("hud_plate"), x + 16, y - 1, text + 29, 26);
        RenderSystem.disableBlend();
        int a = Math.max(8, (int) (255 * swap)) << 24;
        g.pose().pushPose();
        g.pose().translate((1f - swap) * -5f, 0f, 0f);
        g.drawString(mc.font, name, x + ORB + 4, y + 3, a | 0xFFFFFF, true);
        g.pose().popPose();
        g.drawString(mc.font, ether, x + ORB + 4, y + 14, 0xFFFFFFFF, true);

        orb(g, x, y, d, poor, (now % 600_000L) / 1000f);

        // Гнёзда: вставленные печати — значками, активная — в золоте, с ореолом
        int sy = y + 25;
        int active = d.sigils().isEmpty() ? -1 : Math.floorMod(d.active(), d.sigils().size());
        float cooldown = mc.player.getCooldowns().getCooldownPercent(staff.getItem(), delta.getGameTimeDeltaPartialTick(true));
        for (int i = 0; i < d.slotCount(); i++) {
            float cx = x + ORB + 1 + SOCKET / 2f + i * STEP, cy = sy + SOCKET / 2f;
            boolean on = i == active;
            float size = SOCKET * (on ? 1f + 0.16f * Mth.sin(swap * Mth.PI) : 0.94f);
            if (on) {
                float glow = (0.55f + 0.2f * Mth.sin((now % 600_000L) / 380f)) * (cooldown > 0f ? 0.35f : 1f);
                UiShapes.image(g, "hud_socket_glow", cx - 12, cy - 12, 24, 24, UiShapes.alpha(0xFFFFFF, glow + 0.45f * (1f - swap)));
            }
            UiShapes.image(g, on ? "hud_socket_on" : "hud_socket", cx - size / 2, cy - size / 2, size, size, 0xFFFFFFFF);
            if (i >= d.sigils().size()) continue;
            Sigil s = Sigil.byId(arcanum.staff.logic.SigilMath.sigilOf(d.sigils().get(i)));
            if (s == null) continue;
            float k = size / SOCKET * (on ? 0.66f : 0.6f);
            g.pose().pushPose();
            g.pose().translate(cx - 8 * k, cy - 8 * k, 0);
            g.pose().scale(k, k, 1f);
            g.renderItem(arcanum.staff.SigilItem.stack(s, java.util.List.of()), 0, 0);
            g.pose().popPose();
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            if (on && cooldown > 0f) {
                UiShapes.arc(g, cx, cy, 0f, 6.2f, 1f - cooldown, 1f, 0xB0100C18);
                UiShapes.arc(g, cx, cy, 6.1f, 7.1f, 0f, 1f - cooldown, 0xFFFFF0B8);
            } else if (!on) {
                UiShapes.dot(g, cx, cy, 5.8f, 0x50100C18);
            }
            g.pose().popPose();
        }
    }

    /** Сфера с эфиром: дно, след потраченного, две волны, пузырьки, пенка по кромке и стекло в латуни. */
    private static void orb(GuiGraphics g, int x, int y, StaffData d, boolean poor, float time) {
        LEVEL.to(d.capacity() <= 0 ? 0f : Mth.clamp(d.ether() / d.capacity(), 0f, 1f));
        UiShapes.image(g, "hud_orb_back", x, y, ORB, ORB, 0xFFFFFFFF);
        if (poor) UiShapes.dot(g, x + ORB / 2f, y + ORB / 2f, ORB / 2f - 4f, UiShapes.alpha(0xE04060, 0.32f + 0.2f * Mth.sin(time * 5f))); // пустое стекло тлеет красным
        float ix = x + 4, iy = y + 4, size = ORB - 8, level = 0.04f + 0.92f * LEVEL.value, lag = 0.04f + 0.92f * LEVEL.lag;
        int color = poor ? FastColor.ARGB32.lerp(0.5f + 0.5f * Mth.sin(time * 5f), 0xFFA05080, 0xFF000000 | EMPTY) : 0xFF000000 | ETHER;
        float stir = 0.5f + 3f * Math.min(0.5f, LEVEL.lag - LEVEL.value);
        if (LEVEL.lag - LEVEL.value > 0.004f) UiShapes.liquid(g, "hud_orb_liquid", ix, iy, size, lag, stir, time * 3f, 0x70E8F8FF);
        if (LEVEL.value > 0f) {
            UiShapes.liquid(g, "hud_orb_liquid", ix, iy, size, Math.min(1f, level + 0.03f), stir * 1.2f, time * 2.1f + 2f, UiShapes.alpha(color, 0.5f));
            UiShapes.liquid(g, "hud_orb_liquid", ix, iy, size, level, stir, -time * 2.6f, color);
            float r = size / 2f, top = size * (1f - level) - r, half = Mth.sqrt(Math.max(0f, (r - 1.2f) * (r - 1.2f) - top * top));
            for (int i = 0; i < 3; i++) { // пузырьки поднимаются от дна и тают у кромки
                float t = Mth.frac(time * (0.22f + 0.07f * i) + i * 0.37f), by = Mth.lerp(t, r - 3f, top + 1.5f);
                float bx = (i - 1) * 4.4f + Mth.sin(time * 1.7f + i * 2f) * 1.3f;
                if (by < r - 2f && bx * bx + by * by < (r - 2f) * (r - 2f)) UiShapes.dot(g, ix + r + bx, iy + r + by, 0.5f + 0.35f * t, UiShapes.alpha(0xFFFFFF, 0.6f * (1f - t * t)));
            }
            if (half > 1f) {
                float[] foam = new float[26];
                for (int i = 0; i < 13; i++) {
                    float u = 0.5f + (i / 6f - 1f) * half / size;
                    foam[i * 2] = ix + u * size;
                    foam[i * 2 + 1] = iy + r + top + stir * (Mth.sin(u * 8f - time * 2.6f) + 0.5f * Mth.sin(u * 15f + time * 4.4f));
                }
                UiShapes.line(g, foam, 0.7f, 0xB0FFFFFF);
            }
        }
        UiShapes.image(g, "hud_orb", x, y, ORB, ORB, 0xFFFFFFFF);
    }
}
