package arcanum.mixin;

import arcanum.core.WeaponStyle;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** У оружия мода свой след удара (п. 4.130) — серый ванильный взмах поверх него не рисуется. Урон по соседям прежний. */
@Mixin(Player.class)
public abstract class PlayerMixin {
    @Inject(method = "sweepAttack", at = @At("HEAD"), cancellable = true)
    private void arcanum$ownTrail(CallbackInfo ci) {
        var id = BuiltInRegistries.ITEM.getKey(((Player) (Object) this).getMainHandItem().getItem());
        if (id.getNamespace().equals("arcanum") && WeaponStyle.of(id.getPath()) != null) ci.cancel();
    }
}
