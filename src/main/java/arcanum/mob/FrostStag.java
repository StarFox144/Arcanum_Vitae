package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.familiar.Bond;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarGoals;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.Familiars;
import arcanum.familiar.logic.BondMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PlayerRideableJumping;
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
 * Разводят сладкими ягодами. Приручённого (п. 4.121) можно оседлать: по снегу и льду быстрее всех, вода под копытами
 * замерзает, приём — таран.
 */
public class FrostStag extends WildAnimal implements Familiar, PlayerRideableJumping, BossAnims.Posed {
    private static final EntityDataAccessor<CompoundTag> BOND = SynchedEntityData.defineId(FrostStag.class, EntityDataSerializers.COMPOUND_TAG);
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
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BOND, new CompoundTag());
    }

    // ---------- узы (п. 4.121) ----------

    private final Bond bond = new Bond(this, BOND);

    @Override
    public FamiliarKind familiarKind() {
        return FamiliarKind.FROST_STAG;
    }

    @Override
    public Bond bond() {
        return bond;
    }

    @Nullable
    @Override
    public String pose() {
        return bond != null && bond.stays() && onGround() && !busy() && getTarget() == null && getDeltaMovement().horizontalDistanceSqr() < 1e-4 ? "rest" : null;
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        InteractionResult r = Familiars.interact(this, player, hand);
        return r != null ? r : super.mobInteract(player, hand);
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

    /** Верхом — рывок рогами вперёд; пешему хозяину — таран по указанной цели. */
    public static final int DASH_TICKS = 16;
    public static final double DASH_BOOST = 2.1;
    private final java.util.Set<Integer> struck = new java.util.HashSet<>();
    private boolean dashed;
    private float jumpPending;

    @Override
    public boolean familiarAbility(ServerPlayer owner, @Nullable LivingEntity target) {
        if (isVehicle()) {
            struck.clear();
            dashed = true;
            bond.dash(DASH_TICKS);
            BossAnims.play(this, "charge");
            playVoice("ram", 1.4f);
            if (level() instanceof ServerLevel server)
                Fx.send(server, Fx.Kind.DASH, position().add(0, 0.4, 0), Vec3.directionFromRotation(0, getYRot()).scale(5), ICE, 1f);
            return true;
        }
        if (target == null || busy() || !FamiliarGoals.prey(this, target) || distanceToSqr(target) > 18 * 18) return false;
        if (bond.stays()) bond.order(Bond.Order.FOLLOW);
        setTarget(target);
        startRam(target, RAM_WINDUP, RAM_DASH);
        return true;
    }

    /** Верхом на рывке: кто на пути — на рога, каждого по разу; с третьего уровня рывок кончается выдохом инея. */
    @Override
    public void bondTick(@Nullable ServerPlayer owner) {
        if (!dashed) return;
        if (!isVehicle() || !bond.dashing()) {
            dashed = false;
            if (isVehicle() && bond.has(3)) {
                playVoice("breath", 1.5f);
                breathPulse(true);
            }
            return;
        }
        trample();
    }

    /** Сбить всех перед грудью; возвращает, скольких. Публичный — для игровых тестов. */
    public int trample() {
        Vec3 dir = Vec3.directionFromRotation(0, getYRot());
        int n = 0;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(0.7, 0.2, 0.7).move(dir.scale(0.7)),
                e -> e != this && e.isAlive() && !hasPassenger(e) && !Familiars.allied(this, e) && !struck.contains(e.getId()))) {
            struck.add(e.getId());
            if (!e.hurt(damageSources().mobAttack(this), RAM_DAMAGE + bond.level())) continue;
            e.knockback(1.5, -dir.x, -dir.z);
            e.push(0, 0.35, 0);
            e.hurtMarked = true;
            playVoice("ram_hit", 1.2f);
            if (level() instanceof ServerLevel server) Fx.send(server, Fx.Kind.SLAM, e.position(), ICE, 0.6f);
            n++;
        }
        return n;
    }

    // ---------- верхом ----------

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return bond != null && bond.saddled() && getFirstPassenger() instanceof Player p && bond.ownedBy(p) ? p : super.getControllingPassenger();
    }

    /** Копыта на снегу или льду (в том числе на том, что сам наморозил). */
    public boolean onSnow() {
        BlockState at = level().getBlockState(blockPosition()), below = level().getBlockState(super.getBlockPosBelowThatAffectsMyMovement());
        return at.is(BlockTags.SNOW) || below.is(BlockTags.SNOW) || below.is(BlockTags.ICE);
    }

    /** На льду не скользит: берёт сцепление воздуха над спиной, то есть обычное. */
    @Override
    public BlockPos getBlockPosBelowThatAffectsMyMovement() {
        BlockPos p = super.getBlockPosBelowThatAffectsMyMovement();
        return level().getBlockState(p).is(BlockTags.ICE) ? blockPosition().above(2) : p;
    }

    @Override
    protected void tickRidden(Player p, Vec3 in) {
        super.tickRidden(p, in);
        setRot(p.getYRot(), p.getXRot() * 0.5f);
        yRotO = yBodyRot = yHeadRot = getYRot();
        if (!isControlledByLocalInstance()) return;
        if (isInWater()) { // с седоком не тонет: выплывает к поверхности
            Vec3 v = getDeltaMovement();
            setDeltaMovement(v.x, Math.min(0.16, v.y + 0.06), v.z);
        }
        if (!onGround()) return;
        if (jumpPending > 0) {
            Vec3 v = getDeltaMovement(), dir = Vec3.directionFromRotation(0, getYRot()).scale(in.z > 0 ? 0.3 * jumpPending : 0);
            setDeltaMovement(v.x + dir.x, 0.42 + 0.36 * jumpPending, v.z + dir.z);
            hasImpulse = true;
        }
        jumpPending = 0;
    }

    @Override
    protected Vec3 getRiddenInput(Player p, Vec3 in) {
        if (bond.dashing()) return new Vec3(0, 0, 1);
        return new Vec3(p.xxa * 0.5f, 0, p.zza <= 0 ? p.zza * 0.25f : p.zza);
    }

    @Override
    protected float getRiddenSpeed(Player p) {
        return (float) (BondMath.rideSpeed(bond.level(), onSnow()) * (bond.dashing() ? DASH_BOOST : 1));
    }

    @Override
    public float maxUpStep() {
        return isVehicle() && bond.has(5) ? Math.max(1.6f, super.maxUpStep()) : super.maxUpStep();
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return new Vec3(0, SEAT_Y * scale, SEAT_Z * scale).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    /** Седло: высота над землёй и сдвиг вперёд от середины. */
    public static final double SEAT_Y = 1.3, SEAT_Z = -0.05;

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        if (bond.has(5)) return false;
        return super.causeFallDamage(distance, isBonded() ? multiplier * 0.4f : multiplier, source);
    }

    @Override
    public void onPlayerJump(int power) {
        if (bond.saddled() && !bond.dashing()) jumpPending = power >= 90 ? 1f : 0.4f + 0.4f * Math.max(0, power) / 90f;
    }

    @Override
    public boolean canJump() {
        return bond.saddled();
    }

    @Override
    public void handleStartJump(int power) {
        playSound(net.minecraft.sounds.SoundEvents.HORSE_JUMP, 0.4f, 1.1f);
    }

    @Override
    public void handleStopJump() {}

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(0, new FamiliarGoals.Ridden(this));
        goalSelector.addGoal(1, new BusyGoal());
        goalSelector.addGoal(2, new BreathGoal());
        goalSelector.addGoal(3, new RamGoal());
        goalSelector.addGoal(4, new MeleeAttackGoal(this, 1.3, true));
        goalSelector.addGoal(5, new BreedGoal(this, 1.0));
        goalSelector.addGoal(5, new FamiliarGoals.Lured(this, 1.0));
        goalSelector.addGoal(6, new FamiliarGoals.Stay(this));
        goalSelector.addGoal(6, new FamiliarGoals.Follow(this, 1.4, 8, 4, 18));
        goalSelector.addGoal(6, FamiliarGoals.tame(this, new net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal(this, 1)));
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
        FrostStag kid = Reg.FROST_STAG.get().create(level);
        // у приручённой пары с одним хозяином и детёныш его
        if (kid != null && other instanceof FrostStag o && getOwner() instanceof Player p && o.bond().ownedBy(p)) kid.bond().adopt(p);
        return kid;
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
            case "ram" -> {
                ramTick(t, RAM_DASH, RAM_SPEED, RAM_DAMAGE, 1.4);
                if (t == 1 && isBonded()) setTarget(null); // приказ исполнен
            }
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
        Familiars.serverTick(this);
        // под седоком сервер ни скорости, ни сдвига за тик не знает (место приходит пакетом, и xo с ним равняется) —
        // помнит место прошлого тика сам
        boolean moved = position().distanceToSqr(iceAt) > 1e-4;
        iceAt = position();
        if (isVehicle() ? moved : onGround() && getDeltaMovement().horizontalDistanceSqr() > 1e-4) freezeWaterAround();
    }

    private Vec3 iceAt = Vec3.ZERO;

    /**
     * Вода под копытами схватывается тающим льдом (как от зачарования «Ледоход»): радиус 2, под седоком — 4: скачет
     * быстро. Всплыл верхом у поверхности — мёрзнет вода вокруг, и он выходит на лёд.
     */
    public int freezeWaterAround() {
        int r = isVehicle() ? 4 : 2;
        BlockPos at = isInWater() && isVehicle() ? blockPosition() : blockPosition().below();
        int frozen = 0;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-r, 0, -r), at.offset(r, 0, r))) {
            if (p.distToCenterSqr(getX(), p.getY() + 0.5, getZ()) > r * r + 2.25) continue;
            BlockState s = level().getBlockState(p);
            if (!s.is(Blocks.WATER) || !s.getFluidState().isSourceOfType(Fluids.WATER) || !level().getBlockState(p.above()).isAir()) continue;
            if (getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p))) continue;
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
