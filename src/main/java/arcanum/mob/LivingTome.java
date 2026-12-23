package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomFlyingGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;

/**
 * Ожившая книга (п. 4.123): спит захлопнутой на столе в библиотеке башни, пока не подойдут или не заденут. Проснувшись,
 * порхает вокруг, кусает обложкой и отскакивает; израненная распахивается и брызжет чернилами — Слепота вокруг.
 */
public class LivingTome extends Monster implements GeoEntity, BossAnims.Posed {
    private static final EntityDataAccessor<Boolean> ASLEEP = SynchedEntityData.defineId(LivingTome.class, EntityDataSerializers.BOOLEAN);
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public static final double WAKE_RANGE = 4.5, BITE_RANGE = 1.5, INK_RANGE = 3.2;
    /** Половины смыкаются через 0,42 с после начала укуса; чернила летят через 0,72 с. */
    public static final int BITE_TICKS = 8, INK_TICKS = 14, INK_COOLDOWN = 200, BLIND_TICKS = 70;
    public static final int COLOR = 0xE8C878, INK = 0x2A2248;

    private int bite, ink, inkCooldown, retreat;

    public LivingTome(EntityType<? extends LivingTome> type, Level level) {
        super(type, level);
        moveControl = new FlyingMoveControl(this, 20, true);
        setNoGravity(true);
        xpReward = 6;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 16)
                .add(Attributes.FLYING_SPEED, 0.6)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 3)
                .add(Attributes.FOLLOW_RANGE, 14);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ASLEEP, false);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "living_tome");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public boolean asleep() {
        return entityData.get(ASLEEP);
    }

    public void setAsleep(boolean value) {
        entityData.set(ASLEEP, value);
        if (value) setDeltaMovement(Vec3.ZERO);
    }

    @Nullable
    @Override
    public String pose() {
        return asleep() ? "shut" : null;
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        nav.setCanPassDoors(true);
        return nav;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(2, new FlutterGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomFlyingGoal(this, 0.6));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    /** Налёт: подлететь к лицу, укусить, отпорхнуть по дуге и зайти снова. */
    final class FlutterGoal extends Goal {
        FlutterGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return !asleep() && t != null && t.isAlive();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void stop() {
            bite = ink = retreat = 0;
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            getLookControl().setLookAt(t, 40f, 40f);
            if (ink > 0) {
                if (--ink == 0) splash();
                return;
            }
            if (bite > 0) {
                if (--bite == 0) {
                    if (near(t)) snap(t);
                    retreat = 24 + random.nextInt(16);
                }
                return;
            }
            if (inkCooldown <= 0 && getHealth() < getMaxHealth() * 0.5f && distanceToSqr(t) < INK_RANGE * INK_RANGE) {
                startInk();
                return;
            }
            Vec3 face = t.getEyePosition().subtract(0, 0.55, 0);
            if (retreat > 0) {
                retreat--;
                if (retreat % 8 == 0) {
                    double a = Math.atan2(getZ() - t.getZ(), getX() - t.getX()) + 0.7;
                    getMoveControl().setWantedPosition(t.getX() + Math.cos(a) * 3.6, face.y + 0.9 + Math.sin(tickCount * 0.2) * 0.4, t.getZ() + Math.sin(a) * 3.6, 1.1);
                }
            } else if (near(t)) {
                bite = BITE_TICKS;
                BossAnims.play(LivingTome.this, "bite");
            } else if (hasLineOfSight(t)) getMoveControl().setWantedPosition(face.x, face.y, face.z, 1.25);
            else if (tickCount % 10 == 0) getNavigation().moveTo(t, 1.1);
        }
    }

    private boolean near(LivingEntity t) {
        return t.getBoundingBox().inflate(BITE_RANGE, 1, BITE_RANGE).contains(getBoundingBox().getCenter());
    }

    /** Захлопнуться на цели. Публичный — для игровых тестов. */
    public boolean snap(LivingEntity t) {
        playSound(Reg.sfx("entity.living_tome.bite"), 1f, 0.9f + random.nextFloat() * 0.2f);
        return doHurtTarget(t);
    }

    private void startInk() {
        ink = INK_TICKS;
        inkCooldown = INK_COOLDOWN;
        BossAnims.play(this, "ink");
        playSound(Reg.sfx("entity.living_tome.page"), 1f, 0.7f);
    }

    /** Брызги чернил: Слепота всем рядом, кроме книг; возвращает, скольких задело. */
    public int splash() {
        if (!(level() instanceof ServerLevel level)) return 0;
        Vec3 c = getBoundingBox().getCenter();
        // свои мягкие клубы: ванильные чернила летели чёрными квадратами в пол-экрана
        level.sendParticles(Fx.puff(INK, 1.9f), c.x, c.y, c.z, 12, 0.35, 0.25, 0.35, 0.07);
        level.sendParticles(Fx.spark(0x6A5AC8, 0.8f), c.x, c.y, c.z, 12, 0.3, 0.25, 0.3, 0.14);
        Fx.send(level, Fx.Kind.BURST, c, INK, 0.9f);
        playSound(Reg.sfx("entity.living_tome.bite"), 1f, 0.6f);
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(INK_RANGE),
                e -> !(e instanceof LivingTome) && e.isAlive() && !e.isSpectator() && e.distanceToSqr(this) < INK_RANGE * INK_RANGE + 1)) {
            if (e instanceof Player p && p.isCreative()) continue;
            if (e.addEffect(Fx.hex(MobEffects.BLINDNESS, BLIND_TICKS, 0), this)) n++;
        }
        return n;
    }

    public void wake() {
        if (!asleep()) return;
        setAsleep(false);
        BossAnims.play(this, "wake");
        playSound(Reg.sfx("entity.living_tome.page"), 1.1f, 1f);
        setDeltaMovement(0, 0.22, 0);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (inkCooldown > 0) inkCooldown--;
        if (asleep() && tickCount % 10 == 0) {
            Player p = level().getNearestPlayer(getX(), getY(), getZ(), WAKE_RANGE, e -> e instanceof Player q && !q.isCreative() && !q.isSpectator() && !q.isCrouching());
            if (p != null && hasLineOfSight(p)) wake();
        }
    }

    @Override
    protected boolean isImmobile() {
        return asleep() || super.isImmobile();
    }

    @Override
    public boolean isPushable() {
        return !asleep() && super.isPushable();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide) wake();
        return super.hurt(source, source.is(net.minecraft.tags.DamageTypeTags.IS_FIRE) ? amount * 2 : amount); // бумага
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide && !asleep() && random.nextInt(8) == 0) {
            double a = random.nextDouble() * Mth.TWO_PI;
            level().addParticle(Fx.spark(COLOR, 0.7f), getX() + Math.cos(a) * 0.4, getY() + 0.3 + random.nextDouble() * 0.4, getZ() + Math.sin(a) * 0.4, 0, 0.02, 0);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Asleep", asleep());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setAsleep(tag.getBoolean("Asleep"));
    }

    @Override
    public int getAmbientSoundInterval() {
        return 120;
    }

    @Nullable
    @Override
    protected SoundEvent getAmbientSound() {
        return asleep() ? null : Reg.sfx("entity.living_tome.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.living_tome.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.living_tome.death");
    }
}
