package arcanum.mixin;

import arcanum.client.IconMotion;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteTicker;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Мерцающие значки мода движутся, только пока их видно (п. 4.113, {@link IconMotion}). */
@Mixin(SpriteContents.class)
public abstract class SpriteContentsMixin implements IconMotion.Seen {
    @Shadow
    @Final
    private ResourceLocation name;
    @Unique
    private long arcanum$tick = -1000;

    @Override
    public void arcanum$see(long tick) {
        arcanum$tick = tick;
    }

    @Override
    public long arcanum$seen() {
        return arcanum$tick;
    }

    @Inject(method = "createTicker", at = @At("RETURN"), cancellable = true)
    private void arcanum$onlyWhenSeen(CallbackInfoReturnable<SpriteTicker> cir) {
        SpriteTicker ticker = cir.getReturnValue();
        if (ticker != null && IconMotion.applies(name.getNamespace(), name.getPath())) cir.setReturnValue(new IconMotion.Ticker(ticker, this));
    }
}
