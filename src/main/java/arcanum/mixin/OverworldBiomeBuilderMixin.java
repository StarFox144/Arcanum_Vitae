package arcanum.mixin;

import arcanum.world.honey.HoneyForest;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.OverworldBiomeBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Медовый лес в обычном мире (п. 4.102): в таблице «средних» биомов тёплый край со средней влажностью при
 * положительной «странности» (где ванилла ставит вариант равнин) отдаётся медовому лесу. Таблица строится, когда
 * создаётся источник биомов обычного мира (при загрузке мира), так что биом из датапака уже есть.
 */
@Mixin(OverworldBiomeBuilder.class)
public abstract class OverworldBiomeBuilderMixin {
    @Inject(method = "pickMiddleBiome", at = @At("HEAD"), cancellable = true)
    private void arcanum$honeyForest(int temperature, int humidity, Climate.Parameter weirdness, CallbackInfoReturnable<ResourceKey<Biome>> cir) {
        if (HoneyForest.replaces(temperature, humidity, weirdness.max())) cir.setReturnValue(HoneyForest.BIOME);
    }
}
