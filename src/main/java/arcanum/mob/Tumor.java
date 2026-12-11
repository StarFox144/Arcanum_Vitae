package arcanum.mob;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.core.Reg;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Опухоль (13.4): появляется с событием «Пульс» «Прорыва». Неподвижный «блок-моб» — не ходит, не толкается, не
 * отбрасывается и не исчезает вдали от игрока; раз в 30 секунд выпускает маленькую ползучую слизь (не больше 4 рядом),
 * пока её не убьют. Дроп — Шлак Скверны.
 */
public class Tumor extends Monster implements GeoEntity {
    // ---------- GeckoLib (п. 4.54): анимации — arcanum.boss.BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        arcanum.boss.BossAnims.register(this, controllers, "tumor");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public static final int SPAWN_TICKS = 600;
    public static final int MAX_SLIMES = 4;

    public Tumor(EntityType<? extends Tumor> type, Level level) {
        super(type, level);
        this.xpReward = 10;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30)
                .add(Attributes.ARMOR, 4)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1)
                .add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.ATTACK_DAMAGE, 0);
    }

    @Override
    protected void registerGoals() {
        // Не ходит и не нападает: опасна слизью, которую выпускает.
    }

    @Override
    public void aiStep() {
        super.aiStep();
        setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
        if (level() instanceof ServerLevel server && tickCount % SPAWN_TICKS == SPAWN_TICKS - 1) spawnSlime(server);
        if (level().isClientSide && random.nextInt(8) == 0) {
            level().addParticle(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), getRandomX(0.6), getY() + getBbHeight(), getRandomZ(0.6), 0, 0.02, 0);
        }
    }

    /** Выпустить маленькую ползучую слизь рядом; публичный — для игровых тестов. null — рядом уже 4 или места нет. */
    public CreepingSlime spawnSlime(ServerLevel server) {
        int near = server.getEntitiesOfClass(CreepingSlime.class, new AABB(blockPosition()).inflate(8), Entity::isAlive).size();
        if (near >= MAX_SLIMES) return null;
        for (int attempt = 0; attempt < 6; attempt++) {
            Vec3 at = position().add(random.nextInt(5) - 2, 0.5, random.nextInt(5) - 2);
            if (CorruptedMobs.spawn(server, Reg.CREEPING_SLIME.get(), at, 1) instanceof CreepingSlime s) {
                arcanum.boss.BossAnims.play(this, "spawn"); // масса вздувается и выталкивает слизь
                server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), getX(), getY() + 1, getZ(), 12, 0.4, 0.4, 0.4, 0.05);
                playSound(SoundEvents.SLIME_SQUISH, 1f, 0.5f);
                return s;
            }
        }
        return null;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.TUMOR_PULSE.get();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.tumor.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.tumor.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.4f;
    }
}
