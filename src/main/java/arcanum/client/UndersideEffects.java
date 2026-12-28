package arcanum.client;

import arcanum.ArcanumMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Небо и туман Изнанки (18): неба нет, густой туман цвета края (п. 4.99), ровный тусклый свет.
 * Погоды под островами нет: Изнанка делит её с Верхним миром, и гроза наверху гасила туман краёв вчетверо
 * и сыпала дождь в пустоту — дождь не рисуется и не тикает, затемнение тумана снимается.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public class UndersideEffects extends DimensionSpecialEffects {
    public UndersideEffects() {
        super(Float.NaN, false, SkyType.NONE, false, true);
    }

    /**
     * Облаков здесь нет. Но набор шейдеров читает «нет облаков» (NaN) как обычные 192 блока и рисовал их прямо над аренами (п. 4.149):
     * ему называем высоту, до которой не достаёт ни один луч взгляда.
     */
    @Override
    public float getCloudHeight() {
        return Shaders.on() ? 1.0e8f : Float.NaN;
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return fogColor;
    }

    @Override
    public boolean isFoggyAt(int x, int z) {
        return true;
    }

    @Override
    public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick, LightTexture lightTexture, double camX, double camY, double camZ) {
        return true;
    }

    @Override
    public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
        return true;
    }

    /** Возвращает туману яркость, которую ванильный расчёт срезал за дождь (×(1−0,5r), синий ×(1−0,4r)) и грозу (×(1−0,5t)). */
    @SubscribeEvent
    static void onFogColor(ViewportEvent.ComputeFogColor event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !(level.effects() instanceof UndersideEffects) || event.getCamera().getFluidInCamera() != FogType.NONE) return;
        float pt = (float) event.getPartialTick();
        float rain = level.getRainLevel(pt), thunder = level.getThunderLevel(pt);
        if (rain <= 0 && thunder <= 0) return;
        float t = 1f - thunder * 0.5f;
        float rg = (1f - rain * 0.5f) * t, b = (1f - rain * 0.4f) * t;
        if (rg <= 0.05f || b <= 0.05f) return;
        event.setRed(Math.min(1f, event.getRed() / rg));
        event.setGreen(Math.min(1f, event.getGreen() / rg));
        event.setBlue(Math.min(1f, event.getBlue() / b));
    }
}
