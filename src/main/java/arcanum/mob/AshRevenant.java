package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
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
 * Пепельный ревенант (п. 4.101): пустой доспех из чернёного железа, внутри которого горит душевой огонь — он светит
 * сквозь трещины и щель забрала, искрами душ вьётся у ворота; на плечах — рваный алый плащ, в руках — двуручный меч
 * из чернокамня с огненной кромкой. Бродит по Пепельной пустоши и замкам Изнанки. Медленный, но бьёт тяжело:
 * <ul>
 *   <li>вблизи — широкий взмах (7 урона и поджог всем в полукруге перед ним, отброс);</li>
 *   <li>с 2,5–8 блоков — рубит сверху: по земле перед ним бежит трещина душевого огня (9 урона и поджог по всей
 *       линии длиной 8 блоков);</li>
 *   <li>в первый раз «погибнув», рассыпается пеплом (3,5 секунды неуязвим) и встаёт с половиной здоровья, с рёвом,
 *       отталкивая всех рядом. Второй раз — гибнет насовсем.</li>
 * </ul>
 */
public class AshRevenant extends Monster implements GeoEntity, BossAnims.Posed {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Boolean> ASH = SynchedEntityData.defineId(AshRevenant.class, EntityDataSerializers.BOOLEAN);

    public static final float SWEEP_DAMAGE = 7f, CLEAVE_DAMAGE = 9f, REFORM_DAMAGE = 4f;
    public static final double SWEEP_RANGE = 3.2, CLEAVE_MIN = 2.5, CLEAVE_MAX = 8, CLEAVE_LENGTH = 8, CLEAVE_WIDTH = 1.3, REFORM_RADIUS = 4;
    public static final int SWEEP_COOLDOWN = 45, CLEAVE_COOLDOWN = 110, ASH_TICKS = 70, FIRE_SECONDS = 4;
    public static final int SOUL = 0x5AE0FF;

    private enum Move { SWEEP, CLEAVE }

    @Nullable
    private Move pending;
    private int pendingTicks, sweepCooldown, cleaveCooldown = 40, ashTicks;
    private boolean reformed;

    public AshRevenant(EntityType<? extends AshRevenant> type, Level level) {
        super(type, level);
        xpReward = 14;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 50)
                .add(Attributes.ARMOR, 10)
                .add(Attributes.ARMOR_TOUGHNESS, 2)
                .add(Attributes.MOVEMENT_SPEED, 0.23)
                .add(Attributes.ATTACK_DAMAGE, SWEEP_DAMAGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.8)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "ash_revenant");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ASH, false);
    }

    /** Рассыпался пеплом и собирается снова. */
    public boolean isAsh() {
        return entityData.get(ASH);
    }

    public boolean hasReformed() {
        return reformed;
    }

    @Nullable
    @Override
    public String pose() {
        return isAsh() ? "ash" : null;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new AshGoal());
        goalSelector.addGoal(2, new FightGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.6));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 10f));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    /** Пеплом — лежит, ничего не делает. */
    final class AshGoal extends Goal {
        AshGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return isAsh();
        }

        @Override
        public void tick() {
            getNavigation().stop();
        }
    }

    /** Бой: идёт к цели; вблизи — взмах, с середины — рубит трещиной огня. Удар — с задержкой под замах анимации. */
    final class FightGoal extends Goal {
        FightGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive() && !isAsh();
        }

        @Override
        public void stop() {
            pending = null;
            getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            getLookControl().setLookAt(t, 30f, 30f);
            if (pending != null) {
                getNavigation().stop();
                faceTowards(t);
                if (--pendingTicks <= 0) {
                    if (pending == Move.SWEEP) sweep();
                    else cleave();
                    pending = null;
                }
                return;
            }
            double d = distanceTo(t);
            if (d < SWEEP_RANGE && sweepCooldown <= 0) {
                start(Move.SWEEP, "sweep", 0.45);
            } else if (d >= CLEAVE_MIN && d <= CLEAVE_MAX && cleaveCooldown <= 0 && hasLineOfSight(t)) {
                start(Move.CLEAVE, "cleave", 0.75);
            } else if (d > 2.2) {
                getNavigation().moveTo(t, 1.0);
            } else {
                getNavigation().stop();
            }
        }

        private void start(Move move, String anim, double keySeconds) {
            pending = move;
            pendingTicks = BossAnims.lead(AshRevenant.this, keySeconds);
            getNavigation().stop();
            BossAnims.play(AshRevenant.this, anim);
            playSound(Reg.sfx("entity.ash_revenant.swing"), 1.3f, move == Move.CLEAVE ? 0.7f : 1f);
        }
    }

    private void faceTowards(LivingEntity t) {
        double dx = t.getX() - getX(), dz = t.getZ() - getZ();
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    private Vec3 forward() {
        float a = getYRot() * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(a), 0, Mth.cos(a));
    }

    private boolean spared(LivingEntity e) {
        return e == this || e instanceof AshRevenant || !e.isAlive() || e instanceof Player p && (p.isCreative() || p.isSpectator());
    }

    /** Широкий взмах: всем в полукруге перед ним — урон, поджог, отброс. */
    public int sweep() {
        sweepCooldown = SWEEP_COOLDOWN;
        Vec3 fwd = forward();
        int hits = 0;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(SWEEP_RANGE, 0.5, SWEEP_RANGE))) {
            if (spared(e)) continue;
            Vec3 to = e.position().subtract(position()).multiply(1, 0, 1);
            if (to.length() > SWEEP_RANGE + e.getBbWidth() / 2 || to.lengthSqr() > 0.04 && to.normalize().dot(fwd) < -0.15) continue;
            if (e.hurt(damageSources().mobAttack(this), SWEEP_DAMAGE)) {
                hits++;
                e.igniteForSeconds(FIRE_SECONDS - 1);
                e.knockback(0.9, -to.x, -to.z);
            }
        }
        playSound(Reg.sfx("entity.ash_revenant.slash"), 1.4f, 0.9f + random.nextFloat() * 0.15f);
        if (level() instanceof ServerLevel level) {
            Vec3 at = position().add(0, 1.1, 0).add(fwd.scale(0.6));
            Fx.send(level, Fx.Kind.BLADE, at, fwd.scale(SWEEP_RANGE), SOUL, 1.6f);
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, at.x, at.y, at.z, 24, 1.4, 0.3, 1.4, 0.04);
        }
        return hits;
    }

    /** Удар сверху: трещина душевого огня по земле перед ним — урон и поджог всем на линии. */
    public int cleave() {
        cleaveCooldown = CLEAVE_COOLDOWN + random.nextInt(30);
        Vec3 fwd = forward();
        Vec3 a = position().add(fwd.scale(1.2)), b = a.add(fwd.scale(CLEAVE_LENGTH));
        int hits = 0;
        AABB box = new AABB(a, b).inflate(CLEAVE_WIDTH, 1.5, CLEAVE_WIDTH);
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, box)) {
            if (spared(e)) continue;
            Vec3 p = e.position();
            double k = Mth.clamp(p.subtract(a).dot(fwd) / CLEAVE_LENGTH, 0, 1);
            Vec3 on = a.add(fwd.scale(k * CLEAVE_LENGTH));
            if (on.multiply(1, 0, 1).distanceTo(p.multiply(1, 0, 1)) > CLEAVE_WIDTH + e.getBbWidth() / 2) continue;
            if (e.hurt(damageSources().mobAttack(this), CLEAVE_DAMAGE)) {
                hits++;
                e.igniteForSeconds(FIRE_SECONDS);
                e.setDeltaMovement(e.getDeltaMovement().add(0, 0.45, 0));
                e.hurtMarked = true;
            }
        }
        playSound(Reg.sfx("entity.ash_revenant.cleave"), 1.8f, 0.9f + random.nextFloat() * 0.1f);
        if (level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.FISSURE, a.add(0, 0.05, 0), fwd.scale(CLEAVE_LENGTH), SOUL, 1f);
            Fx.send(level, Fx.Kind.SLAM, a, SOUL, 0.7f);
            for (int i = 0; i <= 8; i++) {
                Vec3 p = a.add(fwd.scale(CLEAVE_LENGTH * i / 8.0));
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.x, p.y + 0.2, p.z, 6, 0.3, 0.4, 0.3, 0.03);
            }
        }
        return hits;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isAsh() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return false;
        return super.hurt(source, amount);
    }

    /** Первая «смерть» — рассыпается пеплом; вторая — настоящая. */
    @Override
    public void die(DamageSource source) {
        if (!reformed && !isAsh() && !level().isClientSide && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            collapse();
            return;
        }
        super.die(source);
    }

    public void collapse() {
        reformed = true;
        setHealth(1f);
        entityData.set(ASH, true);
        ashTicks = ASH_TICKS;
        pending = null;
        getNavigation().stop();
        clearFire(); // звук — getDeathSound (его играет hurt перед die)
        if (level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.DUST, position(), 0x8A8288, 1.4f);
            level.sendParticles(ParticleTypes.WHITE_ASH, getX(), getY() + 1, getZ(), 60, 0.6, 0.8, 0.6, 0.05);
        }
    }

    /** Встаёт из пепла: половина здоровья, рёв и толчок всем рядом. */
    public int reform() {
        entityData.set(ASH, false);
        setHealth(getMaxHealth() * 0.5f);
        BossAnims.play(this, "reform");
        playSound(Reg.sfx("entity.ash_revenant.reform"), 2f, 1f);
        int hits = 0;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(REFORM_RADIUS))) {
            if (spared(e) || e.distanceTo(this) > REFORM_RADIUS) continue;
            if (e.hurt(damageSources().mobAttack(this), REFORM_DAMAGE)) hits++;
            Vec3 to = e.position().subtract(position());
            e.knockback(1.3, -to.x, -to.z);
        }
        if (level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.SLAM, position(), SOUL, 1.2f);
            Fx.send(level, Fx.Kind.PILLAR, position(), SOUL, 3f);
        }
        return hits;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (sweepCooldown > 0) sweepCooldown--;
        if (cleaveCooldown > 0) cleaveCooldown--;
        if (isAsh()) {
            setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
            if (--ashTicks <= 0) reform();
            else if (ashTicks % 10 == 0 && level() instanceof ServerLevel level) // пепел стягивается обратно
                level.sendParticles(ParticleTypes.SOUL, getX(), getY() + 0.3, getZ(), 3, 0.5, 0.1, 0.5, 0.02);
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!level().isClientSide) return;
        if (isAsh()) {
            if (random.nextInt(2) == 0) level().addParticle(ParticleTypes.WHITE_ASH, getRandomX(0.8), getY() + random.nextDouble() * 0.4, getRandomZ(0.8), 0, 0.02, 0);
        } else if (random.nextInt(4) == 0) {
            // искры души у ворота и из трещин доспеха (п. 4.101): язык пламени душ над шлемом читался свечой
            double a = yBodyRot * Mth.DEG_TO_RAD + (random.nextDouble() - 0.5) * Math.PI;
            double r = 0.22 + random.nextDouble() * 0.12;
            level().addParticle(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.GLOW_FX.get(), (150 << 24) | SOUL),
                    getX() + Mth.sin((float) a) * r, getY() + getBbHeight() * (0.74 + random.nextDouble() * 0.08), getZ() - Mth.cos((float) a) * r,
                    0, 0.015, 0);
            if (random.nextInt(3) == 0) level().addParticle(ParticleTypes.ASH, getRandomX(0.5), getRandomY(), getRandomZ(0.5), 0, 0, 0);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("reformed", reformed);
        if (isAsh()) tag.putInt("ash", ashTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        reformed = tag.getBoolean("reformed");
        if (tag.contains("ash")) {
            entityData.set(ASH, true);
            ashTicks = tag.getInt("ash");
        }
    }

    /** Естественное появление: Изнанка, в темноте, как обычные чудища. */
    public static boolean checkSpawn(EntityType<AshRevenant> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return Underside.is(level.getLevel()) && Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return isAsh() ? null : Reg.sfx("entity.ash_revenant.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.ash_revenant.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx(reformed ? "entity.ash_revenant.death" : "entity.ash_revenant.collapse");
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(Reg.sfx("entity.ash_revenant.step"), 0.6f, 0.9f + random.nextFloat() * 0.2f);
    }
}
