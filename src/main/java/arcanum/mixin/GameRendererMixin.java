package arcanum.mixin;

import arcanum.client.Shaders;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Полумрак Изнанки и Бездны при шейдерах (п. 4.149). Наборы шейдеров не знают рассеянного света чужих измерений и считают их пещерой:
 * всё, что дальше факела, чёрное. Силу ночного зрения они спрашивают здесь, и вместо нуля получают долю, равную этому свету.
 * Сама игра без эффекта сюда не заходит, поэтому без шейдеров ничего не меняется.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = "getNightVisionScale", at = @At("HEAD"), cancellable = true)
    private static void arcanum$gloom(LivingEntity living, float partial, CallbackInfoReturnable<Float> cir) {
        if (living.hasEffect(MobEffects.NIGHT_VISION)) return;
        float gloom = Shaders.gloom(living.level());
        if (gloom > 0f) cir.setReturnValue(gloom);
    }
}
