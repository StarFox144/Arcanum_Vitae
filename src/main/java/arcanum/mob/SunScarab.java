package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.BreedGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowParentGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.ResetUniversalAngerTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Солнечный скарабей (п. 4.102): жук пустынь и бесплодных земель размером с овцу, панцирь — зелёное золото
 * с переливом, на лбу рог. Днём катит перед собой светящийся солнечный шар, ночью спит, обняв его. Нейтральный.
 * Разозлённый раскрывает надкрылья — шар и крылья вспыхивают: кто смотрит на него в 12 блоках, ослеплён
 * на 4 секунды. Потом бросается рогом вперёд (7 урона, подбрасывает). Разводят светокаменной пылью.
 */
public class SunScarab extends WildAnimal implements BossAnims.Posed {
    private static final EntityDataAccessor<Boolean> SLEEPING = SynchedEntityData.defineId(SunScarab.class, EntityDataSerializers.BOOLEAN);

    public static final int FLARE_TICKS = 30, FLARE_AT = 14, FLARE_COOLDOWN = 220, BLIND_TICKS = 80;
    public static final int RAM_WINDUP = 14, RAM_DASH = 16, RAM_COOLDOWN = 100;
    public static final double FLARE_RADIUS = 12, FLARE_LOOK = 0.8, RAM_SPEED = 0.75;
    public static final float RAM_DAMAGE = 7f;
    public static final int SUN = 0xFFD050;

    private int flareCooldown = 40, ramCooldown = 40;

    public SunScarab(EntityType<? extends SunScarab> type, Level level) {
        super(type, level);
        xpReward = 4;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.ARMOR, 6)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.ATTACK_DAMAGE, 4)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.6)
                .add(Attributes.FOLLOW_RANGE, 20);
    }

    @Override
    protected String beastName() {
        return "sun_scarab";
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SLEEPING, false);
    }

    public boolean isSleeping() {
        return entityData.get(SLEEPING);
    }

    public void setSleeping(boolean on) {
        entityData.set(SLEEPING, on);
    }

    @Nullable
    @Override
    public String pose() {
        return isSleeping() ? "sleep" : null;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new BusyGoal());
        goalSelector.addGoal(2, new SleepGoal());
        goalSelector.addGoal(3, new FlareGoal());
        goalSelector.addGoal(4, new RamGoal());
        goalSelector.addGoal(5, new MeleeAttackGoal(this, 1.2, true));
        goalSelector.addGoal(6, new BreedGoal(this, 1.0));
        goalSelector.addGoal(7, new TemptGoal(this, 1.1, s -> s.is(Items.GLOWSTONE_DUST), false));
        goalSelector.addGoal(8, new FollowParentGoal(this, 1.1));
        goalSelector.addGoal(9, new WaterAvoidingRandomStrollGoal(this, 0.9));
        goalSelector.addGoal(10, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(11, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers());
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, this::isAngryAt));
        targetSelector.addGoal(3, new ResetUniversalAngerTargetGoal<>(this, false));
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return stack.is(Items.GLOWSTONE_DUST);
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return Reg.SUN_SCARAB.get().create(level);
    }

    /** Спит: не двигается, ждёт утра. */
    final class SleepGoal extends Goal {
        SleepGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return isSleeping();
        }

        @Override
        public void tick() {
            getNavigation().stop();
        }
    }

    final class FlareGoal extends Goal {
        FlareGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !busy() && !isBaby() && flareCooldown <= 0 && targetWithin(0, 10);
        }

        @Override
        public void start() {
            startFlare();
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }
    }

    final class RamGoal extends Goal {
        RamGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !busy() && !isBaby() && ramCooldown <= 0 && onGround() && targetWithin(3.5, 12);
        }

        @Override
        public void start() {
            ramCooldown = RAM_COOLDOWN;
            startRam(getTarget(), RAM_WINDUP, RAM_DASH);
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }
    }

    /** Раскрыть надкрылья: на FLARE_AT — вспышка. */
    public void startFlare() {
        flareCooldown = FLARE_COOLDOWN;
        startMove("flare", FLARE_TICKS);
        playVoice("buzz", 1.2f);
    }

    /** Вспышка сейчас: слепит тех, кто на него смотрит; возвращает, скольких. Публичный — для игровых тестов. */
    public int flare() {
        Vec3 eye = position().add(0, getBbHeight() * 0.7, 0);
        int blinded = 0;
        for (Player p : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(FLARE_RADIUS),
                p -> p.isAlive() && !p.isSpectator() && !p.isCreative() && p.distanceToSqr(this) <= FLARE_RADIUS * FLARE_RADIUS)) {
            if (!looksAt(p, eye)) continue;
            p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, BLIND_TICKS, 0), this);
            blinded++;
        }
        if (level() instanceof ServerLevel server) {
            Fx.send(server, Fx.Kind.BURST, eye, SUN, 1.6f);
            Fx.send(server, Fx.Kind.BLOOM, position().add(0, 0.1, 0), SUN, 1.2f);
            server.sendParticles(ParticleTypes.FLASH, eye.x, eye.y, eye.z, 1, 0, 0, 0, 0);
            server.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xE0 << 24 | SUN), eye.x, eye.y, eye.z, 40, 0.6, 0.4, 0.6, 0.3);
        }
        playVoice("flare", 1.6f);
        return blinded;
    }

    /** Игрок смотрит на скарабея: точка at в конусе взгляда, и скарабей ему виден. */
    public boolean looksAt(Player p, Vec3 at) {
        Vec3 to = at.subtract(p.getEyePosition());
        double d = to.length();
        if (d < 1e-3) return true;
        return p.getViewVector(1f).dot(to.scale(1 / d)) > FLARE_LOOK && p.hasLineOfSight(this);
    }

    @Override
    protected void moveTick(String move, int t) {
        switch (move) {
            case "flare" -> {
                if (t == FLARE_AT) flare();
            }
            case "ram" -> ramTick(t, RAM_DASH, RAM_SPEED, RAM_DAMAGE, 1.3);
            default -> {
            }
        }
    }

    @Override
    protected int ramColor() {
        return SUN;
    }

    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        BossAnims.play(this, "jab");
        return super.doHurtTarget(target);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && isSleeping()) setSleeping(false);
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (flareCooldown > 0) flareCooldown--;
        if (ramCooldown > 0) ramCooldown--;
        if (tickCount % 20 == 0) {
            boolean night = level().isNight();
            if (night && !isSleeping() && getTarget() == null && !busy() && onGround() && random.nextInt(4) == 0) {
                setSleeping(true);
                getNavigation().stop();
            } else if (isSleeping() && (!night || getTarget() != null)) setSleeping(false);
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // шар искрится днём, ночью тлеет
        if (level().isClientSide && random.nextInt(isSleeping() ? 30 : 8) == 0) {
            Vec3 ball = ballPos();
            level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), (isSleeping() ? 0x50 : 0xA0) << 24 | SUN),
                    ball.x + random.nextGaussian() * 0.15, ball.y + random.nextDouble() * 0.2, ball.z + random.nextGaussian() * 0.15, 0, 0.02, 0);
        }
    }

    /** Середина шара — перед мордой. */
    public Vec3 ballPos() {
        float s = isBaby() ? 0.55f : 1f;
        double yaw = Math.toRadians(yBodyRot);
        return position().add(-Math.sin(yaw) * 0.95 * s, 0.42 * s, Math.cos(yaw) * 0.95 * s);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("sleeping", isSleeping());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setSleeping(tag.getBoolean("sleeping"));
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Nullable
    @Override
    protected net.minecraft.sounds.SoundEvent getAmbientSound() {
        return isSleeping() ? voice("sleep") : super.getAmbientSound();
    }

    /** Естественное появление: песок, красный песок, терракота, под открытым небом и при свете. */
    public static boolean checkSpawn(EntityType<SunScarab> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        BlockState below = level.getBlockState(pos.below());
        return (below.is(BlockTags.SAND) || below.is(BlockTags.TERRACOTTA)) && level.canSeeSky(pos) && level.getRawBrightness(pos, 0) > 8
                && Mob.checkMobSpawnRules(type, level, reason, pos, rnd);
    }
}
