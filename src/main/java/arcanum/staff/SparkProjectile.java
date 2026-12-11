package arcanum.staff;

import arcanum.core.Reg;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/** Снаряд печати «Искра» (раздел 8.3): летит прямо, 4 урона (× сила), поджигает цель. Блоки не поджигает. */
public class SparkProjectile extends ThrowableProjectile {
    public static final float DAMAGE = 4f;
    private static final int LIFETIME = 60;

    private float damage = DAMAGE;
    /** Расширение: брызги 50 % урона в 1.5 блока. Тишина: урон без виновника — цель не злится на игрока. */
    private boolean splash;
    private boolean silent;

    public SparkProjectile(EntityType<? extends SparkProjectile> type, Level level) {
        super(type, level);
    }

    public SparkProjectile(Level level, LivingEntity shooter, float power) {
        super(Reg.SPARK.get(), shooter, level);
        this.damage = DAMAGE * power;
    }

    public void setMods(boolean splash, boolean silent) {
        this.splash = splash;
        this.silent = silent;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected double getDefaultGravity() {
        return 0.0;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            // п. 4.61: пылающий шлейф — крупные огненные искры, светлое ядро, дымок
            var spark = arcanum.core.Reg.SPARK_FX.get();
            for (int i = 0; i < 3; i++) {
                int c = i == 0 ? 0xFFF0B0 : 0xFF7A30;
                level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(spark, (i == 0 ? 0xC0 : 0xA0) << 24 | c),
                        true, getX() + (random.nextDouble() - 0.5) * 0.15, getY() + 0.1 + (random.nextDouble() - 0.5) * 0.15,
                        getZ() + (random.nextDouble() - 0.5) * 0.15, (random.nextDouble() - 0.5) * 0.04, 0.02, (random.nextDouble() - 0.5) * 0.04);
            }
            // п. 4.74: живое пламя по следу — видно, что летит огонь
            level().addParticle(net.minecraft.core.particles.ParticleTypes.FLAME, true, getX(), getY() + 0.1, getZ(),
                    (random.nextDouble() - 0.5) * 0.02, 0.01, (random.nextDouble() - 0.5) * 0.02);
            if (random.nextBoolean()) level().addParticle(net.minecraft.core.particles.ParticleTypes.SMALL_FLAME, true,
                    getX() - getDeltaMovement().x * 0.5, getY() + 0.1 - getDeltaMovement().y * 0.5, getZ() - getDeltaMovement().z * 0.5, 0, 0.02, 0);
            if (tickCount % 3 == 0) level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(
                    arcanum.core.Reg.PUFF_FX.get(), 0x60000000 | 0x4A3A34), true, getX(), getY() + 0.1, getZ(), 0, 0.01, 0);
        } else if (tickCount > LIFETIME) {
            discard();
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        Entity target = result.getEntity();
        if (level().isClientSide) return;
        var source = silent ? damageSources().magic() : damageSources().indirectMagic(this, getOwner());
        target.hurt(source, damage);
        target.igniteForSeconds(4f);
        if (splash) {
            for (var e : level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, target.getBoundingBox().inflate(1.5),
                    e -> e != target && e != getOwner() && e.isAlive())) {
                e.hurt(source, damage * 0.5f);
            }
        }
    }

    @Override
    protected void onHit(net.minecraft.world.phys.HitResult result) {
        super.onHit(result);
        if (!level().isClientSide) {
            // п. 4.74: огненный взрыв — пламя, лава, дым; с Расширением — взрыв
            arcanum.core.Fx.send((net.minecraft.server.level.ServerLevel) level(), arcanum.core.Fx.Kind.FIREBURST, position(),
                    0xFF7A30, splash ? 1.4f : 1f);
            discard();
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("damage", damage);
        tag.putBoolean("splash", splash);
        tag.putBoolean("silent", silent);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        damage = tag.contains("damage") ? tag.getFloat("damage") : DAMAGE;
        splash = tag.getBoolean("splash");
        silent = tag.getBoolean("silent");
    }
}
