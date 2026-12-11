package arcanum.boss;

import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Щупальце Матери (п. 4.88): сначала пол на месте пузырится (1 сек, щупальца не видно и не задеть), затем оно
 * вырывается — 6 урона и подброс тем, кто над ним; стоит 3.5 сек, поворачивается к ближнему и раз в 0.75 сек хлещет
 * вокруг (2.6 блока, 3 урона, отброс), затем уходит в пол. 30 здоровья, Пламя бьёт вдвое; срубленное растекается.
 */
public class SlimeTendril extends Mob implements GeoEntity {
    /** 0 — пол пузырится, 1 — стоит, 2 — уходит. */
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(SlimeTendril.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    @Nullable
    private UUID mother;
    private int age;

    public SlimeTendril(EntityType<? extends SlimeTendril> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        xpReward = 0;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, BossMath.TENDRIL_HEALTH).add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1).add(Attributes.ATTACK_DAMAGE, BossMath.TENDRIL_SWING_DAMAGE);
    }

    public static SlimeTendril create(ServerLevel level, @Nullable LivingEntity mother, Vec3 at) {
        SlimeTendril t = new SlimeTendril(Reg.SLIME_TENDRIL.get(), level);
        t.moveTo(at.x, at.y, at.z, level.random.nextFloat() * 360f, 0f);
        t.setYBodyRot(t.getYRot());
        t.setYHeadRot(t.getYRot());
        t.mother = mother == null ? null : mother.getUUID();
        return t;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(STATE, 0);
    }

    public int state() {
        return entityData.get(STATE);
    }

    /** Вырвалось из пола (видно, можно рубить). */
    public boolean risen() {
        return state() >= 1;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "slime_tendril");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (state() == 0 && random.nextInt(2) == 0) { // пол пузырится
                double a = random.nextDouble() * Mth.TWO_PI, r = random.nextDouble() * 1.1;
                level().addParticle(ParticleTypes.ITEM_SLIME, getX() + Math.cos(a) * r, getY() + 0.1, getZ() + Math.sin(a) * r, 0, 0.12, 0);
                level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (170 << 24) | 0xC888E0), getX() + Math.cos(a) * r, getY() + 0.15,
                        getZ() + Math.sin(a) * r, 0, 0.03, 0);
            } else if (state() == 1 && random.nextInt(4) == 0) { // с кончика капает
                level().addParticle(ParticleTypes.FALLING_OBSIDIAN_TEAR, getX() + (random.nextDouble() - 0.5) * 0.6, getY() + 2.2 + random.nextDouble(),
                        getZ() + (random.nextDouble() - 0.5) * 0.6, 0, 0, 0);
            }
            return;
        }
        if (!(level() instanceof ServerLevel level) || !isAlive()) return;
        age++;
        setDeltaMovement(0, Math.min(0, getDeltaMovement().y), 0);
        int w = BossMath.TENDRIL_WARN, life = BossMath.TENDRIL_LIFE;
        if (age == 1) Fx.send(level, Fx.Kind.MARK, position().add(0, 0.06, 0), Vec3.ZERO, 0xC888E0, 1.2f);
        if (age < w) {
            if (age % 5 == 0) level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.1, getZ(), 6, 0.5, 0.05, 0.5, 0.08);
            return;
        }
        if (age == w) rise(level);
        if (age > w && age < w + life) {
            LivingEntity near = nearestFoe(level, BossMath.TENDRIL_REACH + 2);
            if (near != null) { // поворачивается к ближнему
                float yaw = (float) (Mth.atan2(near.getZ() - getZ(), near.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
                setYRot(Mth.approachDegrees(getYRot(), yaw, 12f));
                yBodyRot = getYRot();
                yHeadRot = getYRot();
            }
            if ((age - w) % BossMath.TENDRIL_SWING == BossMath.TENDRIL_SWING - 6) BossAnims.play(this, "slam");
            if ((age - w) % BossMath.TENDRIL_SWING == 0) swing(level);
        }
        if (age == w + life) {
            entityData.set(STATE, 2);
            BossAnims.play(this, "sink");
            level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.HOSTILE, 1.2f, 0.6f);
        }
        if (age >= w + life + 14) discard();
    }

    /** Вырваться из пола: урон и подброс тем, кто над ним. */
    public int rise(ServerLevel level) {
        entityData.set(STATE, 1);
        age = Math.max(age, BossMath.TENDRIL_WARN);
        BossAnims.play(this, "rise");
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.TENDRIL_RISE_RADIUS, 1, BossMath.TENDRIL_RISE_RADIUS), this::foe)) {
            if (Math.hypot(e.getX() - getX(), e.getZ() - getZ()) > BossMath.TENDRIL_RISE_RADIUS + e.getBbWidth() / 2) continue;
            e.hurt(source(), BossMath.TENDRIL_RISE_DAMAGE);
            e.setDeltaMovement(e.getDeltaMovement().x * 0.3, 0.85, e.getDeltaMovement().z * 0.3);
            e.hurtMarked = true;
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
            hit++;
        }
        Fx.send(level, Fx.Kind.GEYSER, position(), Vec3.ZERO, 0xC888E0, 2.4f);
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 0.5, getZ(), 30, 0.5, 0.6, 0.5, 0.2);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_BLOCK_BREAK, SoundSource.HOSTILE, 1.8f, 0.5f);
        level.playSound(null, blockPosition(), SoundEvents.HONEY_BLOCK_BREAK, SoundSource.HOSTILE, 1.4f, 0.6f);
        return hit;
    }

    /** Хлёст вокруг: 3 урона и отброс в TENDRIL_REACH. */
    public int swing(ServerLevel level) {
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BossMath.TENDRIL_REACH, 1.5, BossMath.TENDRIL_REACH), this::foe)) {
            double dx = e.getX() - getX(), dz = e.getZ() - getZ(), d = Math.hypot(dx, dz);
            if (d > BossMath.TENDRIL_REACH + e.getBbWidth() / 2) continue;
            e.hurt(source(), BossMath.TENDRIL_SWING_DAMAGE);
            if (d > 1e-3) e.knockback(0.6, -dx / d, -dz / d);
            hit++;
        }
        float yaw = getYRot() * Mth.DEG_TO_RAD;
        Vec3 tip = position().add(-Math.sin(yaw) * 1.6, 1.0, Math.cos(yaw) * 1.6);
        level.sendParticles(ParticleTypes.ITEM_SLIME, tip.x, tip.y, tip.z, 10, 0.5, 0.2, 0.5, 0.12);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_ATTACK, SoundSource.HOSTILE, 1.2f, 0.7f);
        return hit;
    }

    private DamageSource source() {
        Entity m = mother == null || !(level() instanceof ServerLevel l) ? null : l.getEntity(mother);
        return m instanceof LivingEntity lm ? damageSources().mobAttack(lm) : damageSources().mobAttack(this);
    }

    private boolean foe(LivingEntity e) {
        if (e == this || !e.isAlive() || e instanceof SlimeTendril || e instanceof SlimeBubble) return false;
        if (e instanceof Player p) return !p.isSpectator() && !p.isCreative();
        return !(e instanceof SlimeMaiden) && !(e instanceof net.minecraft.world.entity.monster.Slime) && !(e instanceof Echo);
    }

    @Nullable
    private LivingEntity nearestFoe(ServerLevel level, double r) {
        LivingEntity best = null;
        double bd = r * r;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(r), this::foe)) {
            double d = e.distanceToSqr(this);
            if (d < bd) {
                bd = d;
                best = e;
            }
        }
        return best;
    }

    /** Пока пол пузырится — не задеть; Пламя — вдвое; от неё и её созданий — нет. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!risen() || source.is(DamageTypeTags.IS_FALL)) return false;
        if (source.getEntity() instanceof SlimeMaiden || source.getEntity() instanceof SlimeTendril) return false;
        if (source.is(DamageTypeTags.IS_FIRE) || source.getDirectEntity() instanceof arcanum.staff.SparkProjectile) amount *= BossMath.FIRE_MULTIPLIER;
        return super.hurt(source, amount);
    }

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.SPLASH, position().add(0, 1, 0), Vec3.ZERO, 0xC888E0, 1.8f);
            level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY() + 1, getZ(), 40, 0.4, 1.0, 0.4, 0.15);
            level.playSound(null, blockPosition(), SoundEvents.SLIME_DEATH, SoundSource.HOSTILE, 1.6f, 0.5f);
        }
    }

    @Override
    protected void tickDeath() {
        if (++deathTime >= 16 && !level().isClientSide()) remove(RemovalReason.KILLED);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    public boolean isPickable() {
        return risen() && super.isPickable();
    }

    @Override
    protected void registerGoals() {
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    /** Её ли щупальце. */
    public boolean of(Entity m) {
        return m.getUUID().equals(mother);
    }

    /** Для тестов: тиков от появления. */
    public int age() {
        return age;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Age", age);
        if (mother != null) tag.putUUID("Mother", mother);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        age = tag.getInt("Age");
        if (tag.hasUUID("Mother")) mother = tag.getUUID("Mother");
        if (age >= BossMath.TENDRIL_WARN) entityData.set(STATE, 1);
    }
}
