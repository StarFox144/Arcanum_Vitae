package arcanum.mob;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.aura.ChunkAura;
import arcanum.aura.Corruption;
import arcanum.core.Config;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.level.Level;

/**
 * Ползучая слизь (13.4): делится на меньшие, как обычная слизь, и, приземляясь, портит траву, листву и брёвна под
 * собой (30 %, если включена порча блоков). При смерти — Скверна по размеру. Пока нет биома «Пустошь Скверны», она
 * приходит в чанки со стадией «Прорыв» и ночью — в загрязнённые.
 */
public class CreepingSlime extends Slime implements GeoEntity {
    // ---------- GeckoLib (п. 4.54): анимации — arcanum.boss.BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        arcanum.boss.BossAnims.register(this, controllers, "creeping_slime");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public static final float CORRUPT_CHANCE = 0.3f;
    private boolean wasGrounded;

    public CreepingSlime(EntityType<? extends Slime> type, Level level) {
        super(type, level);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (onGround() && !wasGrounded && random.nextFloat() < CORRUPT_CHANCE) corruptBelow();
        } else if (isAlive() && tickCount > 2 && onGround() != wasGrounded) {
            // п. 4.114: оторвалась — тянется вверх, шлёпнулась — расплёскивает ложноножки (клиент видит это сам)
            if (onGround()) triggerAnim(arcanum.boss.BossAnims.ACTION, "land");
            else if (getDeltaMovement().y > 0.1) triggerAnim(arcanum.boss.BossAnims.ACTION, "hop");
        }
        wasGrounded = onGround();
    }

    /** Обожгла — накрывает гребнем вперёд (п. 4.114). */
    @Override
    protected void dealDamage(net.minecraft.world.entity.LivingEntity target) {
        float before = target.getHealth() + target.getAbsorptionAmount();
        super.dealDamage(target);
        if (target.getHealth() + target.getAbsorptionAmount() < before) arcanum.boss.BossAnims.play(this, "lunge");
    }

    /** Испортить блок под собой; публичный — для игровых тестов. */
    public boolean corruptBelow() {
        return Config.CORRUPTION_BLOCK_SPREAD.get() && Corruption.corrupt(level(), blockPosition().below());
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        if (wasAlive && !level().isClientSide) ChunkAura.addCorruption(level(), blockPosition(), getSize());
    }

    @Override
    protected ParticleOptions getParticleType() {
        return arcanum.core.Reg.CORRUPTION_PARTICLE.get();
    }
}
