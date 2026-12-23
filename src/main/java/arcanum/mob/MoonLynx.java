package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.familiar.Bond;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarGoals;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.Familiars;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;

/**
 * Лунная рысь (п. 4.102): ночная охотница лесов и тайги — серебристая, в пятнах лунного света, с кисточками на
 * ушах, бакенбардами и светлыми глазами-полумесяцами. Враждебна. В темноте (свет от блоков ниже 9 и не днём под
 * небом) крадётся под пеленой — видны лишь мерцание и глаза; первый удар из-под пелены вдвое сильнее. С 4–8 блоков
 * прыгает на добычу. На свету спрятаться не может: шипит, сбрасывает пелену и отступает в тень — факел у ног
 * держит её на расстоянии. Приручённая (п. 4.121) дерётся рядом с хозяином и света не боится; велели сторожить —
 * держит в страхе чудищ вокруг места.
 */
public class MoonLynx extends Monster implements GeoEntity, Familiar, BossAnims.Posed {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Boolean> VEILED = SynchedEntityData.defineId(MoonLynx.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<CompoundTag> BOND = SynchedEntityData.defineId(MoonLynx.class, EntityDataSerializers.COMPOUND_TAG);

    public static final int LIGHT_LIMIT = 9, RETREAT_TICKS = 60, RETREAT_COOLDOWN = 40, REVEAL_TICKS = 100, POUNCE_COOLDOWN = 80;
    public static final float AMBUSH_MULT = 2f;
    public static final double POUNCE_MIN = 4, POUNCE_MAX = 8;
    public static final int MOON = 0xCFE0FF;

    private int retreatTicks, retreatCooldown, revealTicks, pounceCooldown = 20, pounceTicks;
    /** Хозяин велел прыгнуть: столько тиков прыжок возможен и на свету, и с 12 блоков. */
    private int pounceAsked;
    private final Bond bond = new Bond(this, BOND);

    public MoonLynx(EntityType<? extends MoonLynx> type, Level level) {
        super(type, level);
        xpReward = 8;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 22)
                .add(Attributes.ARMOR, 1)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.ATTACK_DAMAGE, 4)
                .add(Attributes.FOLLOW_RANGE, 28)
                .add(Attributes.SAFE_FALL_DISTANCE, 6);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "moon_lynx");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VEILED, false);
        builder.define(BOND, new CompoundTag());
    }

    /** Под пеленой: почти невидима. */
    public boolean isVeiled() {
        return entityData.get(VEILED);
    }

    public boolean isRetreating() {
        return retreatTicks > 0;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new RetreatGoal());
        goalSelector.addGoal(1, new FamiliarGoals.Lured(this, 0.9));
        goalSelector.addGoal(2, new PounceGoal());
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.25, true));
        goalSelector.addGoal(4, new FamiliarGoals.Stay(this));
        goalSelector.addGoal(4, new FamiliarGoals.Follow(this, 1.25, 8, 3, 18));
        goalSelector.addGoal(4, FamiliarGoals.tame(this, new MoveTowardsRestrictionGoal(this, 1)));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 10f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new FamiliarGoals.Defend(this));
        targetSelector.addGoal(3, FamiliarGoals.wild(this, new NearestAttackableTargetGoal<>(this, Player.class, true)));
        targetSelector.addGoal(3, FamiliarGoals.tame(this, new NearestAttackableTargetGoal<>(this, Mob.class, 10, true, false,
                e -> bond.roams() && e instanceof Enemy && isWithinRestriction(e.blockPosition()) && FamiliarGoals.prey(this, e))));
    }

    // ---------- узы (п. 4.121) ----------

    @Override
    public FamiliarKind familiarKind() {
        return FamiliarKind.MOON_LYNX;
    }

    @Override
    public Bond bond() {
        return bond;
    }

    @Nullable
    @Override
    public String pose() {
        return bond.stays() && onGround() && getTarget() == null && getDeltaMovement().horizontalDistanceSqr() < 1e-4 ? "sit" : null;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        InteractionResult r = Familiars.interact(this, player, hand);
        return r != null ? r : super.mobInteract(player, hand);
    }

    /** Успокоенную лакомством не разозлить: пока сыта, цели не берёт. */
    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (target != null && bond != null && !bond.tamed() && bond.calmed()) return;
        super.setTarget(target);
    }

    /** Прыжок по указанной цели — из любого места в 12 блоках, хоть на свету; с пятого уровня цель ещё и светится. */
    @Override
    public boolean familiarAbility(ServerPlayer owner, @Nullable LivingEntity target) {
        if (target == null || !FamiliarGoals.prey(this, target)) return false;
        if (bond.stays()) bond.order(Bond.Order.FOLLOW);
        setTarget(target);
        pounceCooldown = 0;
        pounceAsked = 60;
        if (bond.has(5)) target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 120), this);
        playSound(Reg.sfx("entity.moon_lynx.hiss"), 1.2f, getVoicePitch());
        return true;
    }

    /** С третьего уровня делится пеленой: хозяин крадётся в темноте рядом — и его не видно. */
    @Override
    public void bondTick(@Nullable ServerPlayer owner) {
        if (owner == null || tickCount % 10 != 0 || !sharesVeil(owner)) return;
        owner.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 40, 0, true, false, true), this);
    }

    private boolean sharesVeil(@Nullable LivingEntity owner) {
        return owner != null && bond.has(3) && bond.follows() && owner.isShiftKeyDown() && distanceToSqr(owner) < 64 && !lit(level(), owner.blockPosition());
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return !isBonded();
    }

    @Override
    public boolean isPreventingPlayerRest(Player player) {
        return !isBonded();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        bond.save(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        bond.load(tag);
    }

    /** Светло ли в точке: свет от блоков не меньше LIGHT_LIMIT или день под открытым небом. */
    public static boolean lit(Level level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos) >= LIGHT_LIMIT || (level.isDay() && level.canSeeSky(pos));
    }

    public boolean inLight() {
        return lit(level(), blockPosition()) || lit(level(), blockPosition().above());
    }

    /** Накинуть пелену. */
    public void veil() {
        if (isVeiled()) return;
        entityData.set(VEILED, true);
        playSound(Reg.sfx("entity.moon_lynx.veil"), 0.8f, getVoicePitch());
        shimmerBurst(10);
    }

    /** Сбросить пелену; hiss — с шипением (на свету). */
    public void reveal(boolean hiss) {
        if (!isVeiled()) return;
        entityData.set(VEILED, false);
        revealTicks = REVEAL_TICKS;
        shimmerBurst(18);
        if (hiss) {
            BossAnims.play(this, "hiss");
            playSound(Reg.sfx("entity.moon_lynx.hiss"), 1.4f, getVoicePitch());
        }
    }

    private void shimmerBurst(int n) {
        if (level() instanceof ServerLevel server)
            server.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xB0 << 24 | MOON), getX(), getY() + getBbHeight() * 0.5, getZ(),
                    n, getBbWidth() * 0.5, getBbHeight() * 0.4, getBbWidth() * 0.5, 0.04);
    }

    /** Отступить в тень: прочь от цели, в самое тёмное из нескольких мест. Публичный — для игровых тестов. */
    public void startRetreat() {
        retreatTicks = RETREAT_TICKS;
        retreatCooldown = RETREAT_TICKS + RETREAT_COOLDOWN;
        reveal(true);
        LivingEntity t = getTarget();
        Vec3 from = t != null ? t.position() : position();
        Vec3 best = null;
        int bestLight = 99;
        for (int i = 0; i < 6; i++) {
            Vec3 p = DefaultRandomPos.getPosAway(this, 12, 5, from);
            if (p == null) continue;
            int l = level().getBrightness(LightLayer.BLOCK, BlockPos.containing(p));
            if (l < bestLight) {
                bestLight = l;
                best = p;
            }
        }
        if (best != null) getNavigation().moveTo(best.x, best.y, best.z, 1.5);
    }

    final class RetreatGoal extends Goal {
        RetreatGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return isRetreating();
        }

        @Override
        public boolean canContinueToUse() {
            return isRetreating() && !getNavigation().isDone();
        }

        @Override
        public void stop() {
            retreatTicks = 0;
        }
    }

    /** Прыжок на добычу с 4–8 блоков: дугой, удар при касании. */
    final class PounceGoal extends Goal {
        PounceGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            if (t == null || !t.isAlive() || pounceCooldown > 0 || !onGround() || isRetreating()) return false;
            double d = distanceTo(t);
            if (pounceAsked > 0) return d <= 12 && hasLineOfSight(t);
            return d >= POUNCE_MIN && d <= POUNCE_MAX && hasLineOfSight(t) && (isBonded() || !lit(level(), t.blockPosition()));
        }

        @Override
        public void start() {
            pounce(getTarget());
        }

        @Override
        public boolean canContinueToUse() {
            return pounceTicks > 0 && !onGround();
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t != null && pounceTicks > 0 && distanceToSqr(t) < 2.6) {
                doHurtTarget(t);
                pounceTicks = 0;
            }
        }
    }

    /** Прыгнуть на цель сейчас. Публичный — для игровых тестов. */
    public void pounce(LivingEntity t) {
        pounceCooldown = POUNCE_COOLDOWN;
        pounceAsked = 0;
        pounceTicks = 24;
        Vec3 to = t.position().subtract(position());
        Vec3 flat = new Vec3(to.x, 0, to.z);
        double d = flat.length();
        Vec3 dir = d > 1e-3 ? flat.scale(1 / d) : Vec3.directionFromRotation(0, getYRot());
        setDeltaMovement(dir.scale(Math.min(1.25, 0.35 + d * 0.12)).add(0, 0.5, 0));
        lookAt(t, 360f, 30f);
        BossAnims.play(this, "pounce");
        playSound(Reg.sfx("entity.moon_lynx.pounce"), 1.3f, getVoicePitch());
    }

    /** Удар лапой; из-под пелены — вдвое сильнее, и пелена спадает. */
    @Override
    public boolean doHurtTarget(Entity target) {
        boolean ambush = isVeiled();
        BossAnims.play(this, ambush ? "maul" : "swipe");
        playSound(Reg.sfx("entity.moon_lynx.swipe"), 1.0f, getVoicePitch());
        if (ambush) reveal(false);
        if (!ambush) return super.doHurtTarget(target);
        float dmg = (float) getAttributeValue(Attributes.ATTACK_DAMAGE) * AMBUSH_MULT;
        boolean hit = target.hurt(damageSources().mobAttack(this), dmg);
        if (hit) {
            if (target instanceof LivingEntity le) {
                Vec3 d = le.position().subtract(position()).normalize();
                le.knockback(0.5, -d.x, -d.z);
            }
            setLastHurtMob(target);
            if (level() instanceof ServerLevel server)
                server.sendParticles(ColorParticleOption.create(Reg.SPARK_FX.get(), 0xB0 << 24 | MOON), target.getX(), target.getY(0.6), target.getZ(), 12, 0.3, 0.3, 0.3, 0.2);
        }
        return hit;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && isVeiled()) reveal(false);
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (retreatTicks > 0) retreatTicks--;
        if (retreatCooldown > 0) retreatCooldown--;
        if (revealTicks > 0) revealTicks--;
        if (pounceCooldown > 0) pounceCooldown--;
        if (pounceTicks > 0) pounceTicks--;
        if (pounceAsked > 0) pounceAsked--;
        Familiars.serverTick(this);
        boolean lit = inLight();
        if (isBonded()) { // под пеленой — только на охоте и рядом с крадущимся хозяином
            LivingEntity t = getTarget();
            if (!lit && revealTicks <= 0 && (t != null ? distanceTo(t) > 3 : sharesVeil(getOwner()))) veil();
            else if (isVeiled() && (lit || t == null && !sharesVeil(getOwner()))) reveal(false);
            return;
        }
        if (lit) {
            if (isVeiled()) reveal(getTarget() != null);
            if (getTarget() != null && retreatCooldown <= 0) startRetreat();
        } else if (!isVeiled() && revealTicks <= 0) {
            LivingEntity t = getTarget();
            if (t == null || distanceTo(t) > 3) veil();
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // мерцание пелены: редкие лунные искры по контуру
        if (level().isClientSide && isVeiled() && random.nextInt(3) == 0)
            level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0x70 << 24 | MOON), getRandomX(0.6), getY() + random.nextDouble() * getBbHeight(),
                    getRandomZ(0.6), 0, 0.01, 0);
    }

    /** Под пеленой её почти не слышно. */
    @Override
    protected float getSoundVolume() {
        return isVeiled() ? 0.35f : 1f;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 320;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.moon_lynx.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.moon_lynx.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.moon_lynx.death");
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(Reg.sfx("entity.moon_lynx.step"), isVeiled() ? 0.12f : 0.35f, 0.9f + random.nextFloat() * 0.2f);
    }

    @Override
    public float getVoicePitch() {
        return 0.94f + random.nextFloat() * 0.12f;
    }

    /** Естественное появление: ночью в темноте, как у чудищ. */
    public static boolean checkSpawn(EntityType<MoonLynx> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        return Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd);
    }
}
