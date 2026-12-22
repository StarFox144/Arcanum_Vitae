package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.world.logic.SharditeMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.material.Fluid;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Друзник (п. 4.75): нейтральный пещерный панцирник. На панцире растёт друза Шардита той стихии, что и у Шардита
 * на месте рождения (у лавы — Пламя, у воды — Вода, высоко — Воздух, глубоко — Хаос, иначе Земля или Порядок; 17.1).
 * Бродит медленно и никого не трогает. Ударили — прячется в панцирь на 3 секунды (урон ×0.2), потом бросается
 * на обидчика и злится 20 секунд. Из него выпадают осколки его стихии.
 */
public class Shardback extends PathfinderMob implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Byte> ELEMENT = SynchedEntityData.defineId(Shardback.class, EntityDataSerializers.BYTE);

    public static final int HIDE_TICKS = 60, HIDE_COOLDOWN = 160, ANGER_TICKS = 400;
    /** Доля урона, которую он получает, спрятавшись. */
    public static final float HIDDEN_DAMAGE = 0.2f;

    private int hiding, hideCooldown, calmAt;

    public Shardback(EntityType<? extends Shardback> type, Level level) {
        super(type, level);
        xpReward = 5;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 30)
                .add(Attributes.ARMOR, 8)
                .add(Attributes.MOVEMENT_SPEED, 0.17)
                .add(Attributes.ATTACK_DAMAGE, 5)
                .add(Attributes.ATTACK_KNOCKBACK, 1.5)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.6)
                .add(Attributes.FOLLOW_RANGE, 16);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "shardback");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ELEMENT, (byte) SharditeMath.PRIMARY.indexOf("terra"));
    }

    /** Номер стихии в {@link SharditeMath#PRIMARY} — и окраса в рендере. */
    public int elementIndex() {
        return Math.floorMod(entityData.get(ELEMENT), SharditeMath.PRIMARY.size());
    }

    public String element() {
        return SharditeMath.PRIMARY.get(elementIndex());
    }

    public void setElement(String essence) {
        int i = SharditeMath.PRIMARY.indexOf(essence);
        if (i >= 0) entityData.set(ELEMENT, (byte) i);
    }

    public boolean isHiding() {
        return hiding > 0;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new HideGoal());
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.4, true));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
    }

    /** Спрятавшись, стоит на месте и не оборачивается. */
    final class HideGoal extends Goal {
        HideGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return isHiding();
        }

        @Override
        public void start() {
            getNavigation().stop();
        }

        @Override
        public void tick() {
            getNavigation().stop();
            setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide) return super.hurt(source, amount);
        if (isHiding() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) amount *= HIDDEN_DAMAGE;
        boolean hurt = super.hurt(source, amount);
        if (hurt && source.getEntity() instanceof LivingEntity) {
            calmAt = tickCount + ANGER_TICKS;
            if (!isHiding() && hideCooldown <= 0 && isAlive()) startHiding();
        }
        return hurt;
    }

    public void startHiding() {
        hiding = HIDE_TICKS;
        hideCooldown = HIDE_COOLDOWN;
        getNavigation().stop();
        BossAnims.play(this, "hide");
        playSound(Reg.sfx("entity.shardback.hide"), 1f, 0.9f + random.nextFloat() * 0.2f);
    }

    /**
     * Выход из панциря злым (п. 4.101): друза выстреливает осколками — 3 урона всем не своим в 3 блоках и печать
     * стихии: Пламя поджигает, Вода замедляет, Земля подбрасывает, Воздух поднимает в воздух, Порядок ослабляет,
     * Хаос — что-то одно из этого.
     */
    public static final double BURST_RADIUS = 3;
    public static final float BURST_DAMAGE = 3f;

    /** Выстрелить осколками сейчас; возвращает, скольких задело. Публичный — для игровых тестов. */
    public int burst(net.minecraft.server.level.ServerLevel server) {
        BossAnims.play(this, "burst");
        int c = COLORS[elementIndex()];
        playSound(Reg.sfx("entity.shardback.burst"), 1.3f, 0.9f + random.nextFloat() * 0.2f);
        arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.SHATTER, position().add(0, 0.6, 0), c, (float) BURST_RADIUS * 0.6f);
        server.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xC0 << 24 | c), getX(), getY() + 1.0, getZ(), 30, 0.4, 0.3, 0.4, 0.25);
        int hit = 0;
        for (LivingEntity e : server.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(BURST_RADIUS, 1, BURST_RADIUS),
                e -> e != this && e.isAlive() && !(e instanceof Shardback) && e.distanceToSqr(this) <= (BURST_RADIUS + 0.6) * (BURST_RADIUS + 0.6)
                        && !(e instanceof net.minecraft.world.entity.player.Player p && (p.isCreative() || p.isSpectator())))) {
            if (!e.hurt(damageSources().mobAttack(this), BURST_DAMAGE)) continue;
            hit++;
            String el = element().equals("chaos") ? SharditeMath.PRIMARY.get(random.nextInt(5)) : element();
            switch (el) {
                case "ignis" -> e.igniteForSeconds(3f);
                case "aqua" -> e.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 80, 1), this);
                case "terra" -> {
                    e.knockback(1.0, getX() - e.getX(), getZ() - e.getZ());
                    e.push(0, 0.35, 0);
                }
                case "ventus" -> e.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.LEVITATION, 30, 0), this);
                default -> e.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WEAKNESS, 100, 0), this);
            }
            e.hurtMarked = true;
        }
        return hit;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (hiding > 0 && --hiding == 0 && getTarget() != null && level() instanceof net.minecraft.server.level.ServerLevel server) burst(server);
        if (hideCooldown > 0) hideCooldown--;
        if (getTarget() != null && tickCount > calmAt) setTarget(null);
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        BossAnims.play(this, "charge");
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof LivingEntity le) {
            le.knockback(0.6, Mth.sin(getYRot() * Mth.DEG_TO_RAD), -Mth.cos(getYRot() * Mth.DEG_TO_RAD));
        }
        return hit;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide && random.nextInt(14) == 0) { // искорки с друзы
            int c = COLORS[elementIndex()];
            level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0x60 << 24 | c), getRandomX(0.5), getY() + 0.9 + random.nextDouble() * 0.4,
                    getRandomZ(0.5), 0, 0.02, 0);
        }
    }

    /** Цвет искр друзы — по стихии, как свечение кристаллов в GenArt (SHARD_GLOW). */
    public static final int[] COLORS = {0xF06A30, 0x4AA0F0, 0x8ABA4A, 0xF0EAB0, 0xF4F4FF, 0x9A6AD8};

    @Override
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty, MobSpawnType reason, @Nullable SpawnGroupData data) {
        setElement(pickElement(level, blockPosition(), random));
        return super.finalizeSpawn(level, difficulty, reason, data);
    }

    /** Стихия по месту — тем же правилом, что Шардит (17.1). */
    public static String pickElement(LevelReader level, BlockPos pos, RandomSource rnd) {
        return SharditeMath.pick(near(level, pos, FluidTags.LAVA, SharditeMath.LAVA_RADIUS), near(level, pos, FluidTags.WATER, SharditeMath.WATER_RADIUS),
                pos.getY(), rnd.nextDouble());
    }

    private static boolean near(LevelReader level, BlockPos at, TagKey<Fluid> tag, int r) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx += 2) for (int dy = -r; dy <= r; dy += 2) for (int dz = -r; dz <= r; dz += 2) {
            if (level.getFluidState(m.setWithOffset(at, dx, dy, dz)).is(tag)) return true;
        }
        return false;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        int n = 1 + random.nextInt(2) + (recentlyHit ? random.nextInt(2) : 0);
        spawnAtLocation(new ItemStack(Reg.SHARDS.get(element()).get(), n));
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("element", element());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("element")) setElement(tag.getString("element"));
    }

    /** Естественное появление: пещеры Y −40…60 (как Шардит), на камне, без неба и в темноте. */
    public static boolean checkSpawn(EntityType<Shardback> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return pos.getY() >= SharditeMath.MIN_Y && pos.getY() <= SharditeMath.MAX_Y && !level.canSeeSky(pos)
                && level.getBlockState(pos.below()).is(BlockTags.BASE_STONE_OVERWORLD)
                && level.getBrightness(LightLayer.BLOCK, pos) <= 7 && Mob.checkMobSpawnRules(type, level, reason, pos, rnd);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 200;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.shardback.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.shardback.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.shardback.death");
    }
}
