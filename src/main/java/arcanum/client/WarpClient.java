package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Клиентские события Помутнения (14.2, 14.4 — их видит только этот игрок). Ложная тень — силуэт из частиц, который
 * тает, если подойти ближе 5 блоков (до вехи «Арт» вместо моба-призрака). Слепая ярость — инвентарь не открывается.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class WarpClient {
    private WarpClient() {}

    private static final class Shadow {
        final Vec3 at;
        int left;

        Shadow(Vec3 at, int left) {
            this.at = at;
            this.left = left;
        }
    }

    private static final List<Shadow> SHADOWS = new ArrayList<>();
    private static int rageTicks;

    public static void onVisual(Net.WarpVisual p) {
        if (p.kind() == Net.WarpVisual.SHADOW) SHADOWS.add(new Shadow(new Vec3(p.x(), p.y(), p.z()), p.ticks()));
        else if (p.kind() == Net.WarpVisual.RAGE) rageTicks = Math.max(rageTicks, p.ticks());
    }

    public static boolean raging() {
        return rageTicks > 0;
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (rageTicks > 0) rageTicks--;
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            if (mc.level == null) SHADOWS.clear();
            return;
        }
        RandomSource rnd = mc.level.random;
        for (Iterator<Shadow> it = SHADOWS.iterator(); it.hasNext(); ) {
            Shadow s = it.next();
            boolean near = mc.player.position().distanceTo(s.at) < 5;
            if (--s.left <= 0 || near) {
                // Тает: облачко на месте силуэта.
                for (int i = 0; i < 12; i++) {
                    mc.level.addParticle(ParticleTypes.SMOKE, s.at.x + rnd.nextGaussian() * 0.2, s.at.y + rnd.nextDouble() * 1.8,
                            s.at.z + rnd.nextGaussian() * 0.2, 0, 0.03, 0);
                }
                it.remove();
                continue;
            }
            // Силуэт ростом с человека: плотный столб тёмных частиц, «голова» сверху.
            for (int i = 0; i < 3; i++) {
                double h = rnd.nextDouble() * 1.5;
                mc.level.addParticle(ParticleTypes.SQUID_INK, s.at.x + rnd.nextGaussian() * 0.12, s.at.y + h,
                        s.at.z + rnd.nextGaussian() * 0.12, 0, 0, 0);
            }
            mc.level.addParticle(ParticleTypes.SQUID_INK, s.at.x + rnd.nextGaussian() * 0.08, s.at.y + 1.65 + rnd.nextDouble() * 0.2,
                    s.at.z + rnd.nextGaussian() * 0.08, 0, 0, 0);
        }
    }

    @SubscribeEvent
    static void onScreen(ScreenEvent.Opening event) {
        if (rageTicks <= 0) return;
        if (event.getNewScreen() instanceof InventoryScreen || event.getNewScreen() instanceof CreativeModeInventoryScreen) {
            event.setCanceled(true);
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable("warp.arcanum.event.rage_inventory"), true);
        }
    }
}
