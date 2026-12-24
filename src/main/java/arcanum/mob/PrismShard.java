package arcanum.mob;

import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Осколок-призма Призмовой медузы (п. 4.101): летит прямо, без падения, со светящимся следом; попал — 4 урона
 * и Свечение на 5 секунд (подсвеченного видно сквозь стены). Медуз не задевает. Через 3 секунды гаснет сам.
 */
public class PrismShard extends ThrowableItemProjectile {
    public static final float DAMAGE = 4f;
    public static final int LIFE = 60, GLOWING_TICKS = 100;

    public PrismShard(EntityType<? extends PrismShard> type, Level level) {
        super(type, level);
    }

    public PrismShard(Level level, LivingEntity owner) {
        super(Reg.PRISM_SHARD.get(), owner, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.AMETHYST_SHARD;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.0;
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && tickCount > LIFE) discard();
        if (level().isClientSide) {
            for (int i = 0; i < 2; i++) {
                double k = i * 0.5;
                level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xA0 << 24 | PrismJelly.GLOW),
                        getX() - getDeltaMovement().x * k, getY() - getDeltaMovement().y * k, getZ() - getDeltaMovement().z * k, 0, 0, 0);
            }
        }
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        return super.canHitEntity(e) && !(e instanceof PrismJelly);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!(result.getEntity() instanceof LivingEntity e)) return;
        if (e.hurt(damageSources().mobProjectile(this, getOwner() instanceof LivingEntity o ? o : null), DAMAGE))
            e.addEffect(new MobEffectInstance(MobEffects.GLOWING, GLOWING_TICKS, 0));
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        Fx.send(level, Fx.Kind.SHATTER, position(), PrismJelly.GLOW, 0.5f);
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 0.8f, 1.03f + random.nextFloat() * 0.3f);
        discard();
    }
}
