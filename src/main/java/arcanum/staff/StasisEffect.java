package arcanum.staff;

import arcanum.ArcanumMod;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Стазис (печать тира 2, 8.3): моб «заморожен» — скорость 0, движение гасится каждый тик (падать он может),
 * цель сбрасывается, так что и бить он не начнёт. Держится, пока игрок держит печать (эффект продлевается раз в секунду).
 */
public class StasisEffect extends MobEffect {
    public StasisEffect() {
        super(MobEffectCategory.HARMFUL, 0x7FE0FF);
        addAttributeModifier(Attributes.MOVEMENT_SPEED, ArcanumMod.rl("stasis"), -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        addAttributeModifier(Attributes.FLYING_SPEED, ArcanumMod.rl("stasis_flying"), -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return true;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        var v = entity.getDeltaMovement();
        entity.setDeltaMovement(0, Math.min(0, v.y), 0);
        if (entity instanceof Mob mob) {
            mob.getNavigation().stop();
            mob.setTarget(null);
        }
        return true;
    }
}
