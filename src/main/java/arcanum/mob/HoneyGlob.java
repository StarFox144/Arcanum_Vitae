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
 * Ком мёда Медовика (п. 4.102): летит дугой, тянет за собой медовые капли; попал — 3 урона и Замедление II на
 * 4 секунды, вокруг на 1,5 блока — Замедление I. Медовиков не задевает.
 */
public class HoneyGlob extends ThrowableItemProjectile {
    public static final float DAMAGE = 3f, SPLASH = 1.5f;
    public static final int SLOW_TICKS = 80;

    public HoneyGlob(EntityType<? extends HoneyGlob> type, Level level) {
        super(type, level);
    }

    public HoneyGlob(Level level, LivingEntity owner) {
        super(Reg.HONEY_GLOB.get(), owner, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.HONEYCOMB;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.03;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            level().addParticle(ParticleTypes.FALLING_HONEY, getX(), getY(), getZ(), 0, 0, 0);
            if (tickCount % 2 == 0)
                level().addParticle(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.HONEYCOMB)), getX(), getY(), getZ(), 0, 0, 0);
        }
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        return super.canHitEntity(e) && !(e instanceof HoneyBruin);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (result.getEntity() instanceof LivingEntity e && e.hurt(damageSources().mobProjectile(this, getOwner() instanceof LivingEntity o ? o : null), DAMAGE))
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 1));
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(position(), position()).inflate(SPLASH),
                e -> !(e instanceof HoneyBruin) && e.isAlive()))
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS / 2, 0));
        Fx.send(level, Fx.Kind.SPLASH, position(), HoneyBruin.HONEY, 0.8f);
        level.sendParticles(ParticleTypes.FALLING_HONEY, getX(), getY() + 0.3, getZ(), 14, 0.5, 0.2, 0.5, 0);
        level.playSound(null, getX(), getY(), getZ(), Reg.sfx("entity.honey_bruin.splat"), getSoundSource(), 1f, 0.9f + random.nextFloat() * 0.2f);
        discard();
    }
}
