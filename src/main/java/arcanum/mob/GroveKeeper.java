package arcanum.mob;

import arcanum.aura.ChunkAura;
import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.UUID;

/**
 * Хранитель рощи (п. 4.75): нейтральное ходячее дерево лесов с высокой аурой — там же, где растёт Серебрянник
 * (база чанка от 170). Бродит, днём под небом заживляет раны, изредка подходит к саженцу, ростку или траве и
 * растит их, как костной мукой. Рубят дерево в 16 блоках или бьют его — злится 30 секунд: вблизи бьёт обеими
 * руками сверху (9 урона, подбрасывает), издали — корни из-под земли (3 урона и Замедление IV на 2.5 секунды).
 */
public class GroveKeeper extends PathfinderMob implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public static final int ANGER_TICKS = 600, SLAM_COOLDOWN = 40, SNARE_COOLDOWN = 160, TEND_INTERVAL = 600, SNARE_SLOW_TICKS = 50;
    public static final double ALARM_RANGE = 16, SLAM_RANGE = 3.8, SNARE_RANGE = 12;
    public static final float SLAM_DAMAGE = 9f, SNARE_DAMAGE = 3f;
    /** База ауры чанка, начиная с которой он появляется (как Серебрянник). */
    public static final double MIN_AURA_BASE = 170;

    @Nullable
    private UUID angryAt;
    private int angerTicks, slamCooldown, snareCooldown, tendIn = TEND_INTERVAL, pendingSlam, pendingSnare;

    public GroveKeeper(EntityType<? extends GroveKeeper> type, Level level) {
        super(type, level);
        xpReward = 15;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 60)
                .add(Attributes.ARMOR, 6)
                .add(Attributes.MOVEMENT_SPEED, 0.22)
                .add(Attributes.ATTACK_DAMAGE, SLAM_DAMAGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9)
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "grove_keeper");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new KeeperAttackGoal());
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.6));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this).setAlertOthers(GroveKeeper.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 10, true, false,
                p -> angerTicks > 0 && p.getUUID().equals(angryAt)));
    }

    public boolean isAngryAt(Player player) {
        return angerTicks > 0 && player.getUUID().equals(angryAt);
    }

    /** Разозлиться на игрока (рубит деревья рядом или ударил). */
    public void anger(Player player) {
        if (player.getAbilities().instabuild || player.isSpectator()) return; // творческий режим не злит
        angryAt = player.getUUID();
        angerTicks = ANGER_TICKS;
        setTarget(player);
    }

    /**
     * Укорениться (п. 4.101): раненый ниже 40 % пускает корни на 3 секунды — Сопротивление III, +1 здоровья каждые
     * 10 тиков, кора колет того, кто бьёт вплотную (2 урона); раз в 30 секунд.
     */
    public static final int ROOT_TICKS = 60, ROOT_COOLDOWN = 600;
    public static final float BARK_THORNS = 2f;
    private int rootTicks, rootCooldown;

    /** Пустить корни сейчас. Публичный — для игровых тестов. */
    public void takeRoot() {
        rootTicks = ROOT_TICKS;
        rootCooldown = ROOT_COOLDOWN;
        pendingSlam = 0;
        pendingSnare = 0;
        getNavigation().stop();
        BossAnims.play(this, "root");
        addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, ROOT_TICKS, 2));
        playSound(Reg.sfx("entity.grove_keeper.root"), 1.6f, 0.95f + random.nextFloat() * 0.1f);
        if (level() instanceof net.minecraft.server.level.ServerLevel server) Fx.send(server, Fx.Kind.GROWTH, position(), 0x7AB84A, 2.4f);
    }

    public boolean rooted() {
        return rootTicks > 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && source.getEntity() instanceof Player p) anger(p);
        if (hurt && !level().isClientSide && isAlive()) {
            if (rooted() && source.getDirectEntity() instanceof LivingEntity att && att != this && att.distanceToSqr(this) < 16)
                att.hurt(damageSources().thorns(this), BARK_THORNS);
            else if (rootCooldown <= 0 && getHealth() < getMaxHealth() * 0.4f) takeRoot();
        }
        return hurt;
    }

    /** Вблизи — удар сверху, издали — корни; иначе идти к цели. */
    final class KeeperAttackGoal extends Goal {
        KeeperAttackGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive();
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
            if (pendingSlam > 0 || pendingSnare > 0 || rooted()) {
                getNavigation().stop();
                return;
            }
            double d2 = distanceToSqr(t);
            if (d2 < SLAM_RANGE * SLAM_RANGE && slamCooldown <= 0) {
                boolean swipe = random.nextInt(5) < 2; // п. 4.114: рукой наотмашь — отбрасывает вбок, а не вверх
                BossAnims.play(GroveKeeper.this, swipe ? "swipe" : "slam");
                pendingSlam = BossAnims.lead(GroveKeeper.this, swipe ? 0.55 : 0.75);
                swiping = swipe;
                slamCooldown = SLAM_COOLDOWN;
            } else if (d2 > 16 && d2 < SNARE_RANGE * SNARE_RANGE && snareCooldown <= 0 && hasLineOfSight(t)) {
                BossAnims.play(GroveKeeper.this, "snare");
                pendingSnare = BossAnims.lead(GroveKeeper.this, 0.6);
                snareCooldown = SNARE_COOLDOWN;
            } else if (tickCount % 10 == 0) {
                getNavigation().moveTo(t, 1.1);
            }
        }
    }

    private boolean swiping;

    /** Взмах рукой наотмашь (п. 4.114): тот же урон, но цель сносит вбок, по ходу руки. Публичный — для игровых тестов. */
    public boolean swipe() {
        LivingEntity t = getTarget();
        if (!(level() instanceof ServerLevel level)) return false;
        Vec3 look = Vec3.directionFromRotation(0, getYRot()), side = new Vec3(look.z, 0, -look.x); // рука идёт справа налево
        for (int k = -2; k <= 2; k++) { // листья срываются по дуге взмаха
            Vec3 at = position().add(look.scale(1.8 - 0.15 * k * k)).add(side.scale(-0.7 * k)).add(0, 1.4 - 0.12 * k, 0);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, net.minecraft.world.level.block.Blocks.OAK_LEAVES.defaultBlockState()), at.x, at.y, at.z, 6, 0.2, 0.2, 0.2, 0.1);
        }
        playSound(net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, 1.2f, 0.6f);
        if (t == null || !t.isAlive() || distanceToSqr(t) > (SLAM_RANGE + 1) * (SLAM_RANGE + 1)) return false;
        boolean hit = t.hurt(damageSources().mobAttack(this), SLAM_DAMAGE);
        if (hit) {
            Vec3 push = side.scale(0.75).add(look.scale(0.35));
            t.push(push.x, 0.25, push.z);
            t.hurtMarked = true;
        }
        return hit;
    }

    /** Удар обеими руками: по цели в досягаемости — урон и подброс. */
    public boolean slam() {
        LivingEntity t = getTarget();
        if (!(level() instanceof ServerLevel level)) return false;
        Vec3 front = position().add(Vec3.directionFromRotation(0, getYRot()).scale(1.6));
        Fx.send(level, Fx.Kind.SLAM, front, 0x6A5038, 1f);
        playSound(Reg.sfx("fx.slam"), 1.2f, 0.8f);
        if (t == null || !t.isAlive() || distanceToSqr(t) > (SLAM_RANGE + 1) * (SLAM_RANGE + 1)) return false;
        boolean hit = t.hurt(damageSources().mobAttack(this), SLAM_DAMAGE);
        if (hit) {
            Vec3 push = t.position().subtract(position()).multiply(1, 0, 1);
            push = push.lengthSqr() < 1e-4 ? Vec3.ZERO : push.normalize().scale(0.8);
            t.push(push.x, 0.55, push.z);
            t.hurtMarked = true;
        }
        return hit;
    }

    /** Корни из-под земли под целью: урон и сильное замедление. */
    public boolean snare() {
        LivingEntity t = getTarget();
        if (!(level() instanceof ServerLevel level) || t == null || !t.isAlive() || distanceToSqr(t) > (SNARE_RANGE + 2) * (SNARE_RANGE + 2)) return false;
        Fx.send(level, Fx.Kind.SPIKE, t.position().add(0, 0.02, 0), 0x5A7A3A, 1.1f);
        BlockState ground = level.getBlockState(t.blockPosition().below());
        if (!ground.isAir()) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), t.getX(), t.getY() + 0.1, t.getZ(), 24, 0.5, 0.1, 0.5, 0.15);
        playSound(Reg.sfx("entity.grove_keeper.snare"), 1f, 1f);
        boolean hit = t.hurt(damageSources().mobAttack(this), SNARE_DAMAGE);
        t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SNARE_SLOW_TICKS, 3), this);
        return hit;
    }

    /** Растит ближайший саженец, росток или траву (как костная мука). Возвращает, нашлось ли что растить. */
    public boolean tend() {
        if (!(level() instanceof ServerLevel level)) return false;
        BlockPos at = blockPosition();
        for (int i = 0; i < 24; i++) {
            BlockPos p = at.offset(random.nextInt(13) - 6, random.nextInt(5) - 2, random.nextInt(13) - 6);
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof BonemealableBlock b && b.isValidBonemealTarget(level, p, s)) {
                BossAnims.play(this, "tend");
                getLookControl().setLookAt(Vec3.atCenterOf(p));
                if (BoneMealItem.growCrop(new ItemStack(Items.BONE_MEAL), level, p)) level.levelEvent(1505, p, 15);
                return true;
            }
        }
        return false;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (angerTicks > 0 && --angerTicks == 0) {
            angryAt = null;
            if (getTarget() instanceof Player) setTarget(null);
        }
        if (slamCooldown > 0) slamCooldown--;
        if (snareCooldown > 0) snareCooldown--;
        if (rootCooldown > 0) rootCooldown--;
        if (rootTicks > 0) {
            rootTicks--;
            getNavigation().stop();
            setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
            if (rootTicks % 10 == 0) heal(1f);
            if (rootTicks % 6 == 0 && level() instanceof net.minecraft.server.level.ServerLevel server)
                server.sendParticles(net.minecraft.core.particles.ParticleTypes.COMPOSTER, getX(), getY() + 0.2, getZ(), 6, 0.9, 0.1, 0.9, 0);
        }
        if (pendingSlam > 0 && --pendingSlam == 0) {
            if (swiping) swipe();
            else slam();
        }
        if (pendingSnare > 0 && --pendingSnare == 0) snare();
        if (tickCount % 40 == 0 && level().isDay() && getHealth() < getMaxHealth() && level().canSeeSky(blockPosition().above(3))) heal(1f);
        if (getTarget() == null && --tendIn <= 0) {
            tendIn = TEND_INTERVAL + random.nextInt(400);
            tend();
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (angryAt != null && angerTicks > 0) {
            tag.putUUID("angry_at", angryAt);
            tag.putInt("anger", angerTicks);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("angry_at")) {
            angryAt = tag.getUUID("angry_at");
            angerTicks = tag.getInt("anger");
        }
    }

    /** Естественное появление: на траве в светлом месте, только в чанках с базой ауры от 170 (как Серебрянник). */
    public static boolean checkSpawn(EntityType<GroveKeeper> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        if (!level.getBlockState(pos.below()).is(BlockTags.ANIMALS_SPAWNABLE_ON) || level.getRawBrightness(pos, 0) <= 8) return false;
        return ChunkAura.naturalBase(level.getLevel().getSeed(), level.getBiome(pos), pos.getX() >> 4, pos.getZ() >> 4) >= MIN_AURA_BASE;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 240;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.grove_keeper.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.grove_keeper.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.grove_keeper.death");
    }

    @Override
    protected float getSoundVolume() {
        return 1.3f;
    }

    @Override
    public float getVoicePitch() {
        return 0.7f + random.nextFloat() * 0.15f;
    }
}
