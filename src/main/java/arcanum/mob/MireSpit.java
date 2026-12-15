package arcanum.mob;

import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Плевок Тинника (п. 4.101): ком липкой тины летит дугой; попал — 2 урона и сильное Замедление на 4 секунды,
 * вокруг на 1,5 блока — Замедление послабее. Тинников не задевает.
 */
public class MireSpit extends ThrowableItemProjectile {
    public static final float DAMAGE = 2f, SPLASH = 1.5f;
    public static final int SLOW_TICKS = 80;

    public MireSpit(EntityType<? extends MireSpit> type, Level level) {
        super(type, level);
    }

    public MireSpit(Level level, LivingEntity owner) {
        super(Reg.MIRE_SPIT.get(), owner, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.SLIME_BALL;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.03;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && tickCount % 2 == 0)
            level().addParticle(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.SLIME_BALL)), getX(), getY(), getZ(), 0, 0, 0);
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        return super.canHitEntity(e) && !(e instanceof MireLurker);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (result.getEntity() instanceof LivingEntity e && e.hurt(damageSources().mobProjectile(this, getOwner() instanceof LivingEntity o ? o : null), DAMAGE))
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 2));
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(position(), position()).inflate(SPLASH),
                e -> !(e instanceof MireLurker) && e.isAlive()))
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS / 2, 0));
        Fx.send(level, Fx.Kind.SPLASH, position(), MireLurker.SLIME, 0.7f);
        level.playSound(null, getX(), getY(), getZ(), Reg.sfx("entity.mire_lurker.splat"), getSoundSource(), 1f, 0.9f + random.nextFloat() * 0.2f);
        discard();
    }
}
