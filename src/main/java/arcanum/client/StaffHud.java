package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts.Sigil;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Посох в руке: клавиша R — следующая печать, Shift + R — предыдущая (раздел 2.11 v1.1: F занята ванилью), а также
 * колесо мыши с зажатым Shift (п. 4.61); в левом верхнем углу — активная печать, эфир и ряд гнёзд посоха: вставленные
 * печати значками, активная — в золотой рамке, пустые гнёзда — тёмные клетки.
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

    static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        ItemStack staff = mc.player.getMainHandItem();
        if (!(staff.getItem() instanceof StaffItem)) return;
        StaffData d = StaffItem.data(staff);
        // Под строкой ауры Монокля, если она есть.
        int x = 4, y = 24;
        Sigil sigil = d.activeSigil();
        // цена — красным, если эфира в посохе на неё не хватает (п. 4.68)
        Component name = sigil == null ? Component.translatable("hud.arcanum.staff_no_sigil").withStyle(ChatFormatting.GRAY)
                : Component.translatable("sigil.arcanum." + sigil.id).withStyle(ChatFormatting.GOLD)
                .append(Component.literal(" · " + String.format("%.1f", d.cost(sigil)))
                        .withStyle(d.ether() + 1e-4f < d.cost(sigil) ? ChatFormatting.RED : ChatFormatting.GRAY));
        g.drawString(mc.font, name, x, y, 0xFFFFFFFF, true);
        y += 11;
        int barW = 80;
        float ratio = d.capacity() <= 0 ? 0 : d.ether() / d.capacity();
        g.fill(x - 1, y - 1, x + barW + 1, y + 4, 0xA0000000);
        g.fill(x, y, x + Math.round(barW * Math.min(1f, ratio)), y + 3, 0xFF7FC8FF);
        g.drawString(mc.font, String.format("%.1f/%d", d.ether(), Math.round(d.capacity())), x + barW + 5, y - 2, 0xFF9FD8FF, true);
        // ряд гнёзд: печати значками, активная — в золотой рамке, пустые гнёзда — тёмные клетки
        y += 8;
        int active = d.sigils().isEmpty() ? -1 : Math.floorMod(d.active(), d.sigils().size());
        float cooldown = mc.player.getCooldowns().getCooldownPercent(staff.getItem(), delta.getGameTimeDeltaPartialTick(true));
        for (int i = 0; i < d.slotCount(); i++) {
            int sx = x + i * 13;
            boolean on = i == active;
            g.fill(sx - 1, y - 1, sx + 12, y + 12, on ? 0xFFE8B838 : 0xA0302838);
            g.fill(sx, y, sx + 11, y + 11, on ? 0xC0402810 : 0x90101018);
            if (i < d.sigils().size()) {
                Sigil s = Sigil.byId(arcanum.staff.logic.SigilMath.sigilOf(d.sigils().get(i)));
                if (s == null) continue;
                g.pose().pushPose();
                g.pose().translate(sx + 0.5f, y + 0.5f, 0);
                g.pose().scale(0.625f, 0.625f, 1f);
                g.renderItem(arcanum.staff.SigilItem.stack(s, java.util.List.of()), 0, 0);
                g.pose().popPose();
                // перезарядка посоха — светлая шторка поверх активной печати, сходит сверху вниз
                if (on && cooldown > 0f) {
                    int h = Math.round(11 * cooldown);
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 200);
                    g.fill(sx, y + 11 - h, sx + 11, y + 11, 0x90FFFFFF);
                    g.pose().popPose();
                }
            }
        }
    }
}
