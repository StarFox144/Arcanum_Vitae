package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.decor.TelescopeBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

import org.jetbrains.annotations.Nullable;

/** Взгляд в телескоп (п. 4.128): приближение, круглая рамка, медленная мышь. Отойти — Shift, шаг прочь или щелчок ещё раз. */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class Scope {
    private static final ResourceLocation FRAME = ArcanumMod.rl("textures/gui/scope.png");
    private static final float ZOOM = 0.13f;
    @Nullable
    private static BlockPos at;
    private static float open, openO;

    private Scope() {}

    public static void look(BlockPos pos) {
        at = pos.equals(at) ? null : pos.immutable();
    }

    static boolean looking() {
        return at != null;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (at != null && (mc.player == null || mc.level == null || mc.player.isShiftKeyDown() || mc.player.hurtTime > 0
                || mc.player.distanceToSqr(at.getCenter()) > 9 || !(mc.level.getBlockState(at).getBlock() instanceof TelescopeBlock))) at = null;
        openO = open;
        open += ((at != null ? 1f : 0f) - open) * 0.4f;
        if (at == null && open < 0.01f) open = 0;
    }

    private static float open(double partial) {
        return Mth.lerp((float) partial, openO, open);
    }

    @SubscribeEvent
    static void onFov(ViewportEvent.ComputeFov event) {
        float k = open(event.getPartialTick());
        if (k > 0.005f && event.usedConfiguredFov()) event.setFOV(event.getFOV() * Mth.lerp(k, 1f, ZOOM));
    }

    @SubscribeEvent
    static void onTurn(CalculatePlayerTurnEvent event) {
        if (at != null) event.setMouseSensitivity(event.getMouseSensitivity() * 0.35);
    }

    @SubscribeEvent
    static void onHand(RenderHandEvent event) {
        if (open > 0.05f) event.setCanceled(true);
    }

    /** Рамка наплывает вместе с приближением; поля по бокам — чёрные. */
    @SubscribeEvent
    static void onGui(RenderGuiEvent.Pre event) {
        float k = open(event.getPartialTick().getGameTimeDeltaPartialTick(true));
        if (k < 0.3f || !Minecraft.getInstance().options.getCameraType().isFirstPerson()) return;
        var g = event.getGuiGraphics();
        int w = g.guiWidth(), h = g.guiHeight();
        float size = Math.min(w, h) * Mth.lerp(k, 1.9f, 1.04f);
        int s = Mth.floor(size), x = (w - s) / 2, y = (h - s) / 2;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(FRAME, x, y, -90, 0f, 0f, s, s, s, s);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        g.fill(0, y + s, w, h, -90, 0xFF000000);
        g.fill(0, 0, w, y, -90, 0xFF000000);
        g.fill(0, y, x, y + s, -90, 0xFF000000);
        g.fill(x + s, y, w, y + s, -90, 0xFF000000);
    }
}
