package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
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
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Мохоспин (п. 4.101): мирный травоед Моховых островов Изнанки. Широкая спина — целый садик: мох, светогрибы,
 * папоротник; длинная морда с хоботком, уши-листья, хвост-вайя. Бродит стадом и пасётся на мху. Ножницами с него
 * состригают мох (ковёр мха и светогрибы); мох отрастает, когда мохоспин попасётся. Ударили — трубит, и всё стадо
 * в 12 блоках убегает от обидчика. Кормят и разводят светогрибами.
 */
public class Mossback extends Animal implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Boolean> SHEARED = SynchedEntityData.defineId(Mossback.class, EntityDataSerializers.BOOLEAN);

    public static final int GRAZE_TICKS = 40, FLEE_TICKS = 100, HERD_RADIUS = 12;

    private int grazing, fleeTicks;
    @Nullable
    private LivingEntity fleeFrom;

    public Mossback(EntityType<? extends Mossback> type, Level level) {
        super(type, level);
        xpReward = 3;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 24)
                .add(Attributes.ARMOR, 2)
                .add(Attributes.MOVEMENT_SPEED, 0.2)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.4)
                .add(Attributes.FOLLOW_RANGE, 16);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "mossback");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SHEARED, false);
    }

    public boolean isSheared() {
        return entityData.get(SHEARED);
    }

    public void setSheared(boolean sheared) {
        entityData.set(SHEARED, sheared);
    }

    public boolean isGrazing() {
        return grazing > 0;
    }

    public boolean isFleeing() {
        return fleeTicks > 0;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new FleeGoal());
        goalSelector.addGoal(2, new BreedGoal(this, 1.0));
        goalSelector.addGoal(3, new TemptGoal(this, 1.1, s -> s.is(Reg.GLOWCAP_ITEM.get()), false));
        goalSelector.addGoal(4, new FollowParentGoal(this, 1.1));
        goalSelector.addGoal(5, new GrazeGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 6f));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return stack.is(Reg.GLOWCAP_ITEM.get());
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return Reg.MOSSBACK.get().create(level);
    }

    /** Мох для выпаса: мох Изнанки, ванильный мох, трава. */
    public static boolean isPasture(BlockState state) {
        return state.is(Reg.UNDERSIDE_MOSS.get()) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_CARPET);
    }

    /** Пасётся: опускает морду к мху; через 2 секунды съел — мох на спине отрос, детёныш подрос. */
    final class GrazeGoal extends Goal {
        GrazeGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            if (isFleeing() || !onGround() || getRandom().nextInt(isSheared() ? 120 : isBaby() ? 400 : 900) != 0) return false;
            return isPasture(level().getBlockState(blockPosition().below())) || isPasture(level().getBlockState(blockPosition()));
        }

        @Override
        public void start() {
            grazing = GRAZE_TICKS;
            getNavigation().stop();
            BossAnims.play(Mossback.this, "graze");
        }

        @Override
        public boolean canContinueToUse() {
            return grazing > 0 && !isFleeing();
        }

        @Override
        public void stop() {
            grazing = 0;
        }

        @Override
        public void tick() {
            getNavigation().stop();
            if (--grazing == 4) ate();
        }
    }

    /** Съел мох: отрастил свой, детёныш подрос; на месте — крошки мха. */
    public void ate() {
        BlockPos below = blockPosition().below();
        BlockState state = level().getBlockState(below);
        if (level() instanceof ServerLevel level) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, isPasture(state) ? state : Blocks.MOSS_BLOCK.defaultBlockState()),
                    getX() + getLookAngle().x * 1.1, getY() + 0.2, getZ() + getLookAngle().z * 1.1, 10, 0.25, 0.1, 0.25, 0.05);
            gameEvent(GameEvent.EAT);
        }
        playSound(Reg.sfx("entity.mossback.graze"), 0.8f, 0.9f + random.nextFloat() * 0.2f);
        setSheared(false);
        if (isBaby()) ageUp(60);
    }

    /** Бежит от обидчика (своего или стада): прочь на 16 блоков, по дороге — снова прочь. */
    final class FleeGoal extends Goal {
        FleeGoal() {
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return isFleeing();
        }

        @Override
        public void start() {
            run();
        }

        @Override
        public void tick() {
            if (getNavigation().isDone()) run();
        }

        @Override
        public void stop() {
            fleeFrom = null;
        }

        private void run() {
            Vec3 from = fleeFrom != null ? fleeFrom.position() : position().add(random.nextGaussian(), 0, random.nextGaussian());
            Vec3 to = DefaultRandomPos.getPosAway(Mossback.this, 16, 7, from);
            if (to != null) getNavigation().moveTo(to.x, to.y, to.z, 1.7);
        }
    }

    /** Испугаться обидчика: бежать от него FLEE_TICKS тиков. */
    public void spook(@Nullable LivingEntity from) {
        fleeFrom = from;
        fleeTicks = FLEE_TICKS;
        grazing = 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && isAlive()) {
            LivingEntity by = source.getEntity() instanceof LivingEntity le ? le : null;
            spook(by);
            BossAnims.play(this, "bellow");
            playSound(Reg.sfx("entity.mossback.bellow"), 1.6f, isBaby() ? 1.4f : 0.9f + random.nextFloat() * 0.15f);
            for (Mossback m : level().getEntitiesOfClass(Mossback.class, new AABB(blockPosition()).inflate(HERD_RADIUS), m -> m != this))
                m.spook(by);
        }
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (fleeTicks > 0) fleeTicks--;
    }

    /** Ножницы: состричь мох со спины (ковёр мха, светогрибы, иногда — дёрн мха Изнанки). */
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.is(Items.SHEARS)) {
            if (!readyForShearing()) return InteractionResult.PASS;
            if (!level().isClientSide) {
                shear(SoundSource.PLAYERS);
                gameEvent(GameEvent.SHEAR, player);
                stack.hurtAndBreak(1, player, getSlotForHand(hand));
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
    }

    public boolean readyForShearing() {
        return isAlive() && !isSheared() && !isBaby();
    }

    public void shear(SoundSource source) {
        level().playSound(null, this, Reg.sfx("entity.mossback.shear"), source, 1f, 1f);
        setSheared(true);
        RandomSource r = getRandom();
        spawnAtLocation(new ItemStack(Items.MOSS_CARPET, 2 + r.nextInt(3)), 1f);
        spawnAtLocation(new ItemStack(Reg.GLOWCAP_ITEM.get(), 1 + r.nextInt(2)), 1f);
        if (r.nextInt(3) == 0) spawnAtLocation(new ItemStack(Reg.UNDERSIDE_MOSS_ITEM.get()), 1f);
        if (level() instanceof ServerLevel level)
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MOSS_BLOCK.defaultBlockState()), getX(), getY() + 1.2, getZ(),
                    24, 0.6, 0.2, 0.6, 0.1);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // со светогрибов на спине изредка слетают споры
        if (level().isClientSide && !isSheared() && random.nextInt(18) == 0) {
            level().addParticle(ParticleTypes.SPORE_BLOSSOM_AIR, getRandomX(0.6), getY() + getBbHeight() * 0.95, getRandomZ(0.6), 0, 0.01, 0);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("sheared", isSheared());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setSheared(tag.getBoolean("sheared"));
    }

    /** Естественное появление: Изнанка, на мху или траве (света не ждёт — Изнанка всегда в сумерках). */
    public static boolean checkSpawn(EntityType<Mossback> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return Underside.is(level.getLevel()) && isPasture(level.getBlockState(pos.below())) && Mob.checkMobSpawnRules(type, level, reason, pos, rnd);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 220;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.mossback.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.mossback.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.mossback.death");
    }

    @Override
    public float getVoicePitch() {
        return isBaby() ? 1.5f : super.getVoicePitch();
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(Reg.sfx("entity.mossback.step"), 0.5f, 0.9f + random.nextFloat() * 0.2f);
    }
}
