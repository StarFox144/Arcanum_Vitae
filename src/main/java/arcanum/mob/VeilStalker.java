package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.navigation.WallClimberNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Вуалевый ловчий (п. 4.101): охотник крон вуальника. Долговязый, с длинными руками-крючьями, фарфоровой маской
 * с четырьмя глазами и вуалями, свисающими с рук. Лазает по стволам, как паук. Без добычи поднимается на своей нити
 * под ветви или свод (3–10 блоков) и висит там вниз головой. Кто пройдёт под ним, не крадучись, — на того он падает:
 * 7 урона и Слепота. Внизу дерётся крючьями. Раненый (меньше 60 %) растворяется в воздухе — 3 секунды невидим,
 * отбегает и снова поднимается в крону ждать. Крадущегося он не замечает.
 */
public class VeilStalker extends Monster implements GeoEntity, BossAnims.Posed {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Byte> FLAGS = SynchedEntityData.defineId(VeilStalker.class, EntityDataSerializers.BYTE);
    private static final int CLIMBING = 1, HANGING = 2;

    public static final float DROP_DAMAGE = 7f;
    public static final int BLIND_TICKS = 50, VEIL_TICKS = 60, VEIL_COOLDOWN = 300, HANG_COOLDOWN = 160;
    public static final int HANG_MIN = 3, HANG_MAX = 10;
    /** Под ним — в стольких блоках по горизонтали и до 14 вниз — добыча будет замечена. */
    public static final double NOTICE_RADIUS = 3.5, NOTICE_DEPTH = 14;
    public static final double ASCEND_SPEED = 0.22;
    public static final int GLOW = 0x9AD8FF;

    /** Высота, до которой поднимается (низ свода над ним); NaN — не поднимается. */
    private double ascendTo = Double.NaN;
    private int veilCooldown, hangCooldown = 60, fleeTicks;
    private boolean pouncing;

    public VeilStalker(EntityType<? extends VeilStalker> type, Level level) {
        super(type, level);
        xpReward = 8;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 26)
                .add(Attributes.ARMOR, 2)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 5)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "veil_stalker");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FLAGS, (byte) 0);
    }

    private boolean flag(int f) {
        return (entityData.get(FLAGS) & f) != 0;
    }

    private void setFlag(int f, boolean on) {
        byte b = entityData.get(FLAGS);
        entityData.set(FLAGS, (byte) (on ? b | f : b & ~f));
    }

    /** Висит под сводом или поднимается к нему. */
    public boolean isHanging() {
        return flag(HANGING);
    }

    public boolean isAscending() {
        return !Double.isNaN(ascendTo);
    }

    public boolean isPouncing() {
        return pouncing;
    }

    @Nullable
    @Override
    public String pose() {
        return isHanging() ? "hang" : null;
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        return new WallClimberNavigation(this, level);
    }

    @Override
    public boolean onClimbable() {
        return flag(CLIMBING) && !isHanging();
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new HangGoal());
        goalSelector.addGoal(2, new FleeGoal());
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.15, false));
        goalSelector.addGoal(5, new AscendGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, p -> !isHanging() && !p.isShiftKeyDown()));
    }

    /** Висит: не двигается, ждёт добычу под собой. */
    final class HangGoal extends Goal {
        HangGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return isHanging();
        }

        @Override
        public void start() {
            getNavigation().stop();
        }

        @Override
        public void tick() {
            getNavigation().stop();
            if (isAscending()) return;
            LivingEntity prey = preyBelow();
            if (prey != null) drop(prey);
        }
    }

    /** Без добычи изредка поднимается к своду над собой, если тот в HANG_MIN…HANG_MAX блоках. */
    final class AscendGoal extends Goal {
        AscendGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return !isHanging() && getTarget() == null && hangCooldown <= 0 && onGround() && getRandom().nextInt(60) == 0
                    && startAscent();
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }
    }

    /** После вуали — отбегает от обидчика, пока невидим. */
    final class FleeGoal extends Goal {
        FleeGoal() {
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return fleeTicks > 0 && !isHanging();
        }

        @Override
        public void start() {
            LivingEntity from = getTarget();
            Vec3 to = DefaultRandomPos.getPosAway(VeilStalker.this, 12, 6, from != null ? from.position() : position());
            if (to != null) getNavigation().moveTo(to.x, to.y, to.z, 1.5);
        }

        @Override
        public void stop() {
            hangCooldown = 0;
            setTarget(null);
        }
    }

    /**
     * Свод над головой: первый непустой блок в HANG_MIN…HANG_MAX над макушкой, у которого низ держит (полный блок
     * или листва), и столб до него свободен. Возвращает высоту низа этого блока или NaN.
     */
    public double ceilingAbove() {
        BlockPos.MutableBlockPos m = blockPosition().mutable();
        int top = (int) Math.ceil(getY() + getBbHeight());
        for (int dy = 0; dy <= HANG_MAX; dy++) {
            m.set(getBlockX(), top + dy, getBlockZ());
            BlockState s = level().getBlockState(m);
            if (s.isAir()) continue;
            boolean holds = s.is(BlockTags.LEAVES) || s.isFaceSturdy(level(), m, Direction.DOWN);
            if (!holds) return Double.NaN;
            double rise = m.getY() - (getY() + getBbHeight());
            if (rise < HANG_MIN - 1) return Double.NaN;
            return m.getY();
        }
        return Double.NaN;
    }

    /** Начать подъём к своду; false — свода нет. */
    public boolean startAscent() {
        double c = ceilingAbove();
        if (Double.isNaN(c)) return false;
        ascendTo = c - getBbHeight();
        setFlag(HANGING, true);
        setNoGravity(true);
        getNavigation().stop();
        setTarget(null);
        playSound(Reg.sfx("entity.veil_stalker.climb"), 0.8f, 0.9f + random.nextFloat() * 0.2f);
        return true;
    }

    /** Сразу повиснуть под сводом (появление в кроне); false — свода нет. */
    public boolean hangNow() {
        double c = ceilingAbove();
        if (Double.isNaN(c)) return false;
        setPos(getX(), c - getBbHeight(), getZ());
        setFlag(HANGING, true);
        setNoGravity(true);
        setDeltaMovement(Vec3.ZERO);
        return true;
    }

    /** Добыча под ним: игрок (не крадётся, не творческий) или любой, кто бил его, — в цилиндре под ним, на виду. */
    @Nullable
    public LivingEntity preyBelow() {
        AABB box = new AABB(getX() - NOTICE_RADIUS, getY() - NOTICE_DEPTH, getZ() - NOTICE_RADIUS, getX() + NOTICE_RADIUS, getY(), getZ() + NOTICE_RADIUS);
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Player p : level().getEntitiesOfClass(Player.class, box, p -> !p.isSpectator() && !p.isCreative() && !p.isShiftKeyDown() && hasLineOfSight(p))) {
            double d = p.distanceToSqr(this);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    /** Упасть на добычу: отпустить нить, прыжок к ней. */
    public void drop(LivingEntity prey) {
        setFlag(HANGING, false);
        ascendTo = Double.NaN;
        setNoGravity(false);
        pouncing = true;
        setTarget(prey);
        Vec3 to = prey.position().subtract(position());
        setDeltaMovement(to.x * 0.12, -0.4, to.z * 0.12);
        BossAnims.play(this, "pounce");
        playSound(Reg.sfx("entity.veil_stalker.drop"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (veilCooldown > 0) veilCooldown--;
        if (hangCooldown > 0) hangCooldown--;
        if (fleeTicks > 0) fleeTicks--;
        setFlag(CLIMBING, horizontalCollision && !isHanging());
        if (isAscending()) {
            if (getY() >= ascendTo - 0.02 || verticalCollision && getDeltaMovement().y >= 0) {
                setPos(getX(), Math.min(getY(), ascendTo), getZ());
                ascendTo = Double.NaN;
                setDeltaMovement(Vec3.ZERO);
            } else {
                setDeltaMovement(0, ASCEND_SPEED, 0);
            }
        } else if (isHanging()) {
            setDeltaMovement(Vec3.ZERO);
            if (Double.isNaN(ceilingAbove()) && level().getBlockState(BlockPos.containing(getX(), getY() + getBbHeight() + 0.1, getZ())).isAir()) {
                setFlag(HANGING, false); // свод пропал (срубили ветку) — падает
                setNoGravity(false);
            }
        }
        if (pouncing) {
            LivingEntity t = getTarget();
            if (t != null && getBoundingBox().inflate(0.6, 0.2, 0.6).intersects(t.getBoundingBox())) {
                land(t);
            } else if (onGround()) {
                pouncing = false;
                if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.DUST, position(), GLOW, 0.8f);
            }
        }
    }

    /** Приземлился на добычу: урон, Слепота, вуаль брызгами. */
    public boolean land(LivingEntity t) {
        pouncing = false;
        boolean hit = t.hurt(damageSources().mobAttack(this), DROP_DAMAGE);
        if (hit) {
            t.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLIND_TICKS, 0), this);
            if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.BURST, t.getBoundingBox().getCenter(), GLOW, 0.8f);
        }
        return hit;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        BossAnims.play(this, "attack");
        return super.doHurtTarget(target);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (!hurt || level().isClientSide || !isAlive()) return hurt;
        if (isHanging() && !isAscending() && source.getEntity() instanceof LivingEntity le) {
            drop(le); // сбили с нити — падает на обидчика
        } else if (veilCooldown <= 0 && getHealth() < getMaxHealth() * 0.6f && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            veil();
        }
        return hurt;
    }

    /** Вуаль: растворяется в воздухе на 3 секунды и отбегает, потом снова уходит в крону. */
    public void veil() {
        veilCooldown = VEIL_COOLDOWN;
        fleeTicks = VEIL_TICKS;
        addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, VEIL_TICKS, 0, false, false));
        BossAnims.play(this, "veil");
        playSound(Reg.sfx("entity.veil_stalker.veil"), 1.2f, 1f);
        if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.TELEPORT, position(), GLOW, 0.9f);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!level().isClientSide) return;
        if (isInvisible()) { // невидимый — лишь редкие блёстки вуали
            if (random.nextInt(3) == 0) level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0x50 << 24 | GLOW),
                    getRandomX(0.6), getRandomY(), getRandomZ(0.6), 0, -0.01, 0);
        } else if (isHanging() && random.nextInt(6) == 0) { // нить вверх, к своду
            level().addParticle(ParticleTypes.END_ROD, getX(), getY() + getBbHeight() + random.nextDouble() * 0.4, getZ(), 0, 0.01, 0);
        }
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        SpawnGroupData d = super.finalizeSpawn(level, difficulty, reason, data);
        if (reason == MobSpawnType.NATURAL || reason == MobSpawnType.CHUNK_GENERATION) hangNow();
        return d;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("hanging", isHanging() && !isAscending());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.getBoolean("hanging")) {
            setFlag(HANGING, true);
            setNoGravity(true);
        }
    }

    /** Естественное появление: Изнанка, в темноте, как обычные чудища. */
    public static boolean checkSpawn(EntityType<VeilStalker> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return Underside.is(level.getLevel()) && Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 160;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.veil_stalker.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.veil_stalker.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.veil_stalker.death");
    }

    @Override
    protected float getSoundVolume() {
        return isHanging() ? 0.5f : 1f; // в кроне — тише: выдаёт себя лишь шорохом
    }
}
