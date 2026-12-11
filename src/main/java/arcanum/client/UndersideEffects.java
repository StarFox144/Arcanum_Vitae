package arcanum.client;

import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.world.phys.Vec3;

/** Небо и туман Изнанки (18): неба нет, густой фиолетовый туман цвета биома, ровный тусклый свет. */
public class UndersideEffects extends DimensionSpecialEffects {
    public UndersideEffects() {
        super(Float.NaN, false, SkyType.NONE, false, true);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return fogColor;
    }

    @Override
    public boolean isFoggyAt(int x, int z) {
        return true;
    }
}
