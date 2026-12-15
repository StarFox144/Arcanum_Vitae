package arcanum.mixin;

import arcanum.world.honey.HoneyForest;
import net.minecraft.core.HolderLookup;
import net.minecraft.data.registries.VanillaRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ванильные реестры из кода (п. 4.102): пока они строятся, медовый лес в таблицу биомов не попадает — его там нет,
 * и ключ без биома роняет сборку (см. HoneyForest.vanillaLookup).
 */
@Mixin(VanillaRegistries.class)
public abstract class VanillaRegistriesMixin {
    @Inject(method = "createLookup", at = @At("HEAD"))
    private static void arcanum$enter(CallbackInfoReturnable<HolderLookup.Provider> cir) {
        HoneyForest.vanillaLookup(true);
    }

    @Inject(method = "createLookup", at = @At("RETURN"))
    private static void arcanum$leave(CallbackInfoReturnable<HolderLookup.Provider> cir) {
        HoneyForest.vanillaLookup(false);
    }
}
