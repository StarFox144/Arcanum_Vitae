package arcanum.mixin;

import arcanum.brew.Brew;
import arcanum.brew.BrewEffects;
import arcanum.brew.logic.BrewMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** «Око сумерек» (п. 4.126): выпивший видит живых сквозь стены — их контур рисуется только у него. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    public LocalPlayer player;

    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void arcanum$truesight(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (player != null && entity != player && entity instanceof LivingEntity && !(entity instanceof net.minecraft.world.entity.decoration.ArmorStand)
                && BrewEffects.has(player, Brew.TRUESIGHT) && entity.distanceToSqr(player) < BrewMath.SIGHT_RANGE * BrewMath.SIGHT_RANGE) cir.setReturnValue(true);
    }
}
