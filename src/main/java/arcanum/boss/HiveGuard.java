package arcanum.boss;

import arcanum.boss.logic.HiveMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.hive.HiveCenserBlock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;

/**
 * Страж улья (п. 4.125): пчела-солдат в восковом шлеме. Кружит вокруг цели и налетает с жалом; дым дымаря его усыпляет — он
 * падает и спит, пока не проснётся или не разбудят ударом. Без Королевы стражи разлетаются.
 */
public class HiveGuard extends Monster implements BossAnims.Posed, GeoEntity {
    private static final EntityDataAccessor<Boolean> ASLEEP = SynchedEntityData.defineId(HiveGuard.class, EntityDataSerializers.BOOLEAN);
    public static final int NAP = 100;
    private static final double REACH = 1.7;

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    @Nullable
    private UUID queen;
    private int nap, lonely, sting, rest;

    public HiveGuard(EntityType<? extends HiveGuard> type, Level level) {
        super(type, level);
        xpReward = 3;
        setNoGravity(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 14).add(Attributes.ATTACK_DAMAGE, 3).add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FLYING_SPEED, 0.6).add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ASLEEP, false);
    }

    @Override
    protected void registerGoals() {
        targetSelector.addGoal(1, new HurtByTargetGoal(this, HiveQueen.class, HiveGuard.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    public void setQueen(HiveQueen q) {
        queen = q.getUUID();
    }

    public boolean servesQueen(HiveQueen q) {
        return q.getUUID().equals(queen);
    }

    public boolean asleep() {
        return entityData.get(ASLEEP);
    }

    /** Уснуть на {@code ticks} (дым). */
    public void doze(int ticks) {
        if (!asleep()) {
            entityData.set(ASLEEP, true);
            playSound(Reg.sfx("entity.hive_guard.doze"), 1f, getVoicePitch());
        }
        nap = Math.max(nap, ticks);
    }

    /** Королевы больше нет — рой разлетается золотыми искрами. */
    public void scatter() {
        if (level() instanceof ServerLevel level) {
            BossStage.motes(level, position().add(0, 0.4, 0), HiveQueen.HONEY, 12, 0.3, 0.08);
            level.playSound(null, blockPosition(), Reg.sfx("entity.hive_guard.death"), SoundSource.HOSTILE, 0.7f, 1.3f);
        }
        discard();
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel level)) return;
        if (HiveCenserBlock.smoky(level, position())) doze(NAP);
        if (asleep()) {
            if (--nap > 0) return;
            entityData.set(ASLEEP, false);
        }
        if (queen != null && tickCount % 20 == 0) {
            lonely = level.getEntity(queen) instanceof HiveQueen q && q.isAlive() ? 0 : lonely + 1;
            if (lonely > 4) {
                scatter();
                return;
            }
        }
        LivingEntity target = getTarget();
        if (sting > 0 && --sting == 0 && target != null && distanceTo(target) < REACH + 0.6) stab(target);
        if (rest > 0) rest--;
        fly(level, target);
    }

    private void fly(ServerLevel level, @Nullable LivingEntity target) {
        Vec3 want;
        double top = 0.24;
        if (target == null || !target.isAlive()) {
            Vec3 c = queen != null && level.getEntity(queen) instanceof HiveQueen q ? q.position().add(0, 1.6, 0) : position();
            double a = tickCount * 0.05 + getId();
            want = c.add(Math.cos(a) * 2.6, Math.sin(tickCount * 0.11) * 0.4, Math.sin(a) * 2.6);
        } else {
            double a = tickCount * 0.06 * (getId() % 2 == 0 ? 1 : -1) + getId() * 1.7;
            boolean charge = rest == 0;
            Vec3 t = target.position().add(0, target.getBbHeight() * 0.55, 0);
            want = charge ? t : t.add(Math.cos(a) * 3.2, 0.8 + Math.sin(tickCount * 0.13 + getId()) * 0.4, Math.sin(a) * 3.2);
            top = charge ? 0.4 : 0.28;
            float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
            setYRot(Mth.approachDegrees(getYRot(), yaw, 20));
            yBodyRot = yHeadRot = getYRot();
            if (charge && sting == 0 && distanceTo(target) < REACH) {
                BossAnims.play(this, "attack");
                sting = BossAnims.lead(this, 0.3);
                rest = 34 + random.nextInt(20);
            }
        }
        Vec3 v = want.subtract(position());
        double len = v.length();
        if (len > 1e-3) v = v.scale(Math.min(top, len * 0.2) / len);
        setDeltaMovement(getDeltaMovement().scale(0.72).add(v.scale(0.4)));
    }

    public void stab(LivingEntity target) {
        if (!target.hurt(damageSources().mobAttack(this), (float) getAttributeValue(Attributes.ATTACK_DAMAGE))) return;
        target.addEffect(Fx.hex(MobEffects.POISON, 30, 0));
        playSound(Reg.sfx("entity.hive_guard.sting"), 0.9f, getVoicePitch());
    }

    @Override
    public void aiStep() {
        super.aiStep();
        setNoGravity(!asleep() && !isDeadOrDying());
        if (level().isClientSide && asleep() && tickCount % 12 == 0) level().addParticle(Fx.puff(0xD8D2C4, 0.5f), getX(), getY() + 0.5, getZ(), 0, 0.03, 0);
    }

    @Override
    public void travel(Vec3 input) {
        if (isControlledByLocalInstance()) {
            move(MoverType.SELF, getDeltaMovement());
            Vec3 v = getDeltaMovement();
            setDeltaMovement(isNoGravity() ? v.scale(0.88) : new Vec3(v.x * 0.7, (v.y - 0.06) * 0.98, v.z * 0.7));
        }
        calculateEntityAnimation(false);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hit = super.hurt(source, amount);
        if (hit && asleep() && source.getEntity() != null) { // удар будит
            nap = 0;
            entityData.set(ASLEEP, false);
        }
        return hit;
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return true;
    }

    // ---------- голос ----------

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return asleep() ? null : Reg.sfx("entity.hive_guard.ambient");
    }

    @Override
    public int getAmbientSoundInterval() {
        return 70;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.hive_guard.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.hive_guard.death");
    }

    // ---------- сохранение ----------

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (queen != null) tag.putUUID("Queen", queen);
        tag.putInt("Nap", asleep() ? nap : 0);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        queen = tag.hasUUID("Queen") ? tag.getUUID("Queen") : null;
        nap = tag.getInt("Nap");
        entityData.set(ASLEEP, nap > 0);
    }

    // ---------- GeckoLib ----------

    @Nullable
    @Override
    public String pose() {
        return asleep() ? "sleep" : null;
    }

    @Override
    public double pace() {
        return 1;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "hive_guard");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }
}
