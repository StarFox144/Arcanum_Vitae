package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Инеевый олень (п. 4.102): стадный олень снежных краёв, серебристо-голубая шерсть с белой гривой, рога — ветви
 * из голубого льда, светящиеся изнутри. Не мёрзнет, а где идёт по воде — она под копытами схватывается льдом.
 * Нейтральный, стадо держится вместе. Ударили — всё стадо злится: олень выдыхает конус инея (6 блоков: 2 урона,
 * промерзание, как в рыхлом снегу, и Замедление II), потом опускает рога и бросается (6 урона, отбрасывает).
 * Разводят сладкими ягодами.
 */
public class FrostStag extends WildAnimal {
    public static final int BREATH_TICKS = 36, BREATH_FROM = 24, BREATH_TO = 8, BREATH_COOLDOWN = 140, SLOW_TICKS = 80;
    public static final int RAM_WINDUP = 12, RAM_DASH = 14, RAM_COOLDOWN = 90, FREEZE_PER_PULSE = 40;
    public static final double BREATH_RANGE = 6.5, BREATH_COS = 0.82, RAM_SPEED = 0.8;
    public static final float BREATH_DAMAGE = 2f, RAM_DAMAGE = 6f;
    public static final int ICE = 0xBFEFFF;

    private int breathCooldown = 30, ramCooldown = 50;

    public FrostStag(EntityType<? extends FrostStag> type, Level level) {
        super(type, level);
        xpReward = 4;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 28)
                .add(Attributes.ARMOR, 2)
                .add(Attributes.MOVEMENT_SPEED, 0.27)
                .add(Attributes.ATTACK_DAMAGE, 5)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.3)
                .add(Attributes.FOLLOW_RANGE, 20);
    }

    @Override
    protected String beastName() {
        return "frost_stag";
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new BusyGoal());
        goalSelector.addGoal(2, new BreathGoal());
        goalSelector.addGoal(3, new RamGoal());
        goalSelector.addGoal(4, new MeleeAttackGoal(this, 1.3, true));
        goalSelector.addGoal(5, new BreedGoal(this, 1.0));
        goalSelector.addGoal(6, new TemptGoal(this, 1.1, s -> s.is(Items.SWEET_BERRIES), false));
        goalSelector.addGoal(7, new FollowParentGoal(this, 1.1));
        goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(9, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(10, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers());
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false, this::isAngryAt));
        targetSelector.addGoal(3, new ResetUniversalAngerTargetGoal<>(this, false));
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return stack.is(Items.SWEET_BERRIES);
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return Reg.FROST_STAG.get().create(level);
    }

    /** Не мёрзнет в рыхлом снегу. */
    @Override
    public boolean canFreeze() {
        return false;
    }

    final class BreathGoal extends Goal {
        BreathGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !busy() && !isBaby() && breathCooldown <= 0 && targetWithin(0, BREATH_RANGE - 0.5);
        }

        @Override
        public void start() {
            startBreath();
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
            return !busy() && !isBaby() && ramCooldown <= 0 && onGround() && targetWithin(4, 14);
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

    public void startBreath() {
        breathCooldown = BREATH_COOLDOWN;
        startMove("breath", BREATH_TICKS);
        playVoice("snort", 1.2f);
    }

    /** Откуда идёт дыхание: морда. */
    public Vec3 muzzle() {
        Vec3 look = Vec3.directionFromRotation(0, yHeadRot);
        return position().add(0, getBbHeight() * 0.72, 0).add(look.scale(getBbWidth() * 0.75));
    }

    /** Один выдох инея: всех в конусе — промерзание, на первом выдохе ещё урон и Замедление. Возвращает, скольких задел. */
    public int breathPulse(boolean first) {
        Vec3 from = muzzle();
        LivingEntity t = getTarget();
        Vec3 dir = t != null ? t.getEyePosition().subtract(from).normalize() : Vec3.directionFromRotation(getXRot(), yHeadRot);
        int hit = 0;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(from, from).inflate(BREATH_RANGE),
                e -> e != this && e.isAlive() && !(e instanceof FrostStag) && !(e instanceof Player p && (p.isCreative() || p.isSpectator())))) {
            Vec3 to = e.position().add(0, e.getBbHeight() * 0.5, 0).subtract(from);
            double d = to.length();
            if (d > BREATH_RANGE || (d > 0.8 && dir.dot(to.scale(1 / d)) < BREATH_COS)) continue;
            hit++;
            e.setTicksFrozen(Math.min(e.getTicksRequiredToFreeze() + 80, e.getTicksFrozen() + FREEZE_PER_PULSE));
            if (first) {
                e.hurt(damageSources().freeze(), BREATH_DAMAGE);
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 1), this);
            }
        }
        if (level() instanceof ServerLevel server) {
            if (first) Fx.send(server, Fx.Kind.GUST, from, dir.scale(BREATH_RANGE), ICE, 1.1f);
            for (int i = 0; i < 6; i++) {
                double k = 0.3 + random.nextDouble() * 0.7;
                Vec3 p = from.add(dir.scale(BREATH_RANGE * k));
                server.sendParticles(ParticleTypes.SNOWFLAKE, p.x, p.y, p.z, 2, 0.3 * k, 0.3 * k, 0.3 * k, 0.02);
            }
            server.sendParticles(ParticleTypes.SNOWFLAKE, from.x, from.y, from.z, 6, 0.1, 0.1, 0.1, 0.12);
        }
        return hit;
    }

    @Override
    protected void moveTick(String move, int t) {
        switch (move) {
            case "breath" -> {
                if (t == BREATH_FROM + 2) playVoice("breath", 1.5f);
                if (t <= BREATH_FROM && t >= BREATH_TO && (BREATH_FROM - t) % 4 == 0) breathPulse(t == BREATH_FROM);
            }
            case "ram" -> ramTick(t, RAM_DASH, RAM_SPEED, RAM_DAMAGE, 1.4);
            default -> {
            }
        }
    }

    @Override
    protected int ramColor() {
        return ICE;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        BossAnims.play(this, "toss");
        return super.doHurtTarget(target);
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (breathCooldown > 0) breathCooldown--;
        if (ramCooldown > 0) ramCooldown--;
        if (onGround() && getDeltaMovement().horizontalDistanceSqr() > 1e-4) freezeWaterAround();
    }

    /** Вода под копытами схватывается тающим льдом (как от зачарования «Ледоход»), радиус 2. */
    public int freezeWaterAround() {
        BlockPos at = blockPosition().below();
        int frozen = 0;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-2, 0, -2), at.offset(2, 0, 2))) {
            if (p.distToCenterSqr(getX(), p.getY() + 0.5, getZ()) > 6.25) continue;
            BlockState s = level().getBlockState(p);
            if (!s.is(Blocks.WATER) || !s.getFluidState().isSourceOfType(Fluids.WATER) || !level().getBlockState(p.above()).isAir()) continue;
            level().setBlockAndUpdate(p, Blocks.FROSTED_ICE.defaultBlockState());
            level().scheduleTick(p, Blocks.FROSTED_ICE, Mth.nextInt(random, 60, 120));
            frozen++;
        }
        return frozen;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // пар дыхания и изморозь с рогов
        if (level().isClientSide) {
            if (tickCount % 50 == 0) {
                Vec3 m = muzzle();
                for (int i = 0; i < 3; i++)
                    level().addParticle(ParticleTypes.WHITE_SMOKE, m.x, m.y, m.z, getLookAngle().x * 0.03, 0.01, getLookAngle().z * 0.03);
            }
            if (!isBaby() && random.nextInt(16) == 0)
                level().addParticle(ParticleTypes.SNOWFLAKE, getRandomX(0.5), getY() + getBbHeight() * 1.15, getRandomZ(0.5), 0, -0.02, 0);
        }
    }

    @Override
    public int getAmbientSoundInterval() {
        return 240;
    }

    /** Естественное появление: дёрн, снег, лёд — под небом при свете. */
    public static boolean checkSpawn(EntityType<FrostStag> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        BlockState below = level.getBlockState(pos.below());
        boolean ground = below.is(BlockTags.ANIMALS_SPAWNABLE_ON) || below.is(BlockTags.SNOW) || below.is(BlockTags.ICE) || below.is(Blocks.STONE);
        return ground && level.getRawBrightness(pos, 0) > 8 && Mob.checkMobSpawnRules(type, level, reason, pos, rnd);
    }
}
