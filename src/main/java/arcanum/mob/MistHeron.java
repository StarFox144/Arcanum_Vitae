package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.familiar.Bond;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarGoals;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.Familiars;
import arcanum.familiar.logic.BondMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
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
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.UUID;

/**
 * Туманная цапля (п. 4.102): высокая серо-сизая цапля болот, мангровых рощ и рек, с длинными туманными перьями на
 * спине и хохолком. Мирная. Бродит по мелководью и бьёт клювом рыбу. Подойдёшь не крадучись — взлетает в клубе
 * тумана и улетает на 20 блоков. Подойти крадучись с рыбой и дать её — поклонится: Подводное дыхание на минуту,
 * Грация дельфина на 30 секунд и перо; раз в две минуты. Приручённая (п. 4.121) рыбачит у воды и приносит улов хозяину.
 */
public class MistHeron extends WildAnimal implements BossAnims.Posed, Familiar {
    private static final EntityDataAccessor<Boolean> FLYING = SynchedEntityData.defineId(MistHeron.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<CompoundTag> BOND = SynchedEntityData.defineId(MistHeron.class, EntityDataSerializers.COMPOUND_TAG);

    public static final int FISH_TICKS = 40, FISH_AT = 18, BOW_TICKS = 40, BLESS_AT = 18, GIFT_COOLDOWN = 2400, FLIGHT_MAX = 160;
    public static final int BREATH_TICKS = 1200, GRACE_TICKS = 600;
    public static final double SPOOK_RADIUS = 7, FLIGHT_MIN = 18, FLIGHT_MAX_DIST = 26, FLIGHT_SPEED = 0.42;
    public static final int MIST = 0xD8E4EC;

    private int giftCooldown, flightTicks, spookCooldown;
    @Nullable
    private Vec3 flyTo;
    private double cruiseY;
    @Nullable
    private UUID giftTo;

    public MistHeron(EntityType<? extends MistHeron> type, Level level) {
        super(type, level);
        xpReward = 2;
        setPathfindingMalus(PathType.WATER, 0f);
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 12)
                .add(Attributes.MOVEMENT_SPEED, 0.24)
                .add(Attributes.FOLLOW_RANGE, 16);
    }

    @Override
    protected String beastName() {
        return "mist_heron";
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FLYING, false);
        builder.define(BOND, new CompoundTag());
    }

    // ---------- узы (п. 4.121) ----------

    private final Bond bond = new Bond(this, BOND);

    @Override
    public FamiliarKind familiarKind() {
        return FamiliarKind.MIST_HERON;
    }

    @Override
    public Bond bond() {
        return bond;
    }

    /** Первый улов — вскоре после приручения; дальше — по BondMath.fishInterval. */
    private int fishWait = 200, mistCooldown;
    @Nullable
    private BlockPos fishing;

    /** Приём: благословение воды — на себя оно действует тем дольше, чем крепче узы. */
    @Override
    public boolean familiarAbility(ServerPlayer owner, @Nullable LivingEntity target) {
        if (busy() || isFlying() || distanceToSqr(owner) > 100) return false;
        bow(owner);
        return true;
    }

    /** Пятый уровень: раненого хозяина укрывает туманом — враги теряют его из виду. */
    @Override
    public void bondTick(@Nullable ServerPlayer owner) {
        if (fishWait > 0) fishWait--;
        if (mistCooldown > 0) mistCooldown--;
        if (owner == null || mistCooldown > 0 || !bond.has(5) || owner.hurtTime <= 0 || owner.getHealth() > owner.getMaxHealth() * 0.35f || distanceToSqr(owner) > 256) return;
        mistCooldown = 1200;
        cover(owner);
    }

    /** Укрыть туманом: невидимость на 6 секунд, преследователи в 14 блоках сбиты со следа. */
    public int cover(ServerPlayer owner) {
        owner.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 120, 0, true, false, true), this);
        int lost = 0;
        for (Mob m : level().getEntitiesOfClass(Mob.class, owner.getBoundingBox().inflate(14), m -> m.getTarget() == owner)) {
            m.setTarget(null);
            m.getNavigation().stop();
            lost++;
        }
        playVoice("takeoff", 1.4f);
        if (level() instanceof ServerLevel server) {
            Fx.send(server, Fx.Kind.GUST, owner.position().add(0, 1.4, 0), new Vec3(0, -1.6, 0), MIST, 1.4f);
            server.sendParticles(Fx.puff(MIST, 1.6f), owner.getX(), owner.getY() + 0.8, owner.getZ(), 26, 1.3, 0.5, 1.3, 0.02);
        }
        return lost;
    }

    /** Место для рыбалки в 8 блоках: стоячая вода с воздухом над ней и твёрдым берегом или мелким дном. */
    @Nullable
    private BlockPos water() {
        BlockPos base = bond.home() != null ? bond.home() : blockPosition();
        for (int i = 0; i < 24; i++) {
            BlockPos p = base.offset(random.nextInt(17) - 8, random.nextInt(5) - 3, random.nextInt(17) - 8);
            if (level().getFluidState(p).is(FluidTags.WATER) && level().getBlockState(p.above()).isAir()) return p;
        }
        return null;
    }

    /** Приручённая у воды: подойти, прицелиться, ударить клювом. */
    final class CatchGoal extends Goal {
        private int time;

        CatchGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return bond.tamed() && fishWait <= 0 && !busy() && !isFlying() && getRandom().nextInt(20) == 0 && (fishing = water()) != null;
        }

        @Override
        public void start() {
            time = 160;
            getNavigation().moveTo(fishing.getX() + 0.5, fishing.getY() + 1, fishing.getZ() + 0.5, 1);
        }

        @Override
        public boolean canContinueToUse() {
            return fishing != null && !busy() && !isFlying() && time > 0;
        }

        @Override
        public void tick() {
            getLookControl().setLookAt(Vec3.atCenterOf(fishing));
            if (position().distanceTo(Vec3.atCenterOf(fishing)) < 2.4) startCatch();
            else if (--time > 0 && getNavigation().isDone()) time = 0;
        }

        @Override
        public void stop() {
            if (!busy()) {
                fishing = null;
                fishWait = 100; // не дошла — попробует в другом месте
            }
        }
    }

    /** Встать к воде и ударить. */
    private void startCatch() {
        fishWait = BondMath.fishInterval(bond.level());
        lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.FEET, Vec3.atCenterOf(fishing));
        yBodyRot = yHeadRot = getYRot();
        startMove("fish", FISH_TICKS);
    }

    /** Улов: рыба, с третьего уровня — изредка сокровище; летит в руки хозяину, если он рядом. Публичный — для игровых тестов. */
    @Nullable
    public ItemStack haul() {
        if (!(level() instanceof ServerLevel server)) return null;
        boolean treasure = bond.has(3) && random.nextFloat() < 0.08f + 0.04f * (bond.level() - 3);
        var table = server.getServer().reloadableRegistries().getLootTable(treasure ? net.minecraft.world.level.storage.loot.BuiltInLootTables.FISHING_TREASURE
                : net.minecraft.world.level.storage.loot.BuiltInLootTables.FISHING_FISH);
        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(server)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, position())
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.TOOL, new ItemStack(Items.FISHING_ROD))
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.FISHING);
        ItemStack got = table.getRandomItems(params).stream().findFirst().orElse(new ItemStack(Items.COD));
        Vec3 beak = position().add(getLookAngle().multiply(1, 0, 1).normalize().scale(0.6)).add(0, getBbHeight() * 0.85, 0);
        var item = new net.minecraft.world.entity.item.ItemEntity(server, beak.x, beak.y, beak.z, got.copy());
        LivingEntity owner = getOwner();
        if (owner != null && owner.distanceToSqr(this) < 20 * 20) {
            Vec3 d = owner.position().subtract(beak);
            item.setDeltaMovement(d.x * 0.1, d.y * 0.1 + Math.sqrt(d.length()) * 0.08, d.z * 0.1);
        } else item.setDeltaMovement(0, 0.15, 0);
        server.addFreshEntity(item);
        if (treasure) Fx.send(server, Fx.Kind.BLOOM, beak, 0xF4D07A, 0.6f);
        Familiars.gain(this, treasure ? 12 : 6);
        return got;
    }

    public boolean isFlying() {
        return entityData.get(FLYING);
    }

    private void setFlying(boolean on) {
        entityData.set(FLYING, on);
    }

    @Nullable
    @Override
    public String pose() {
        return isFlying() ? "fly" : bond != null && bond.stays() && onGround() && !busy() && getDeltaMovement().horizontalDistanceSqr() < 1e-4 ? "rest" : null;
    }

    /** Рыба для цапли. */
    public static boolean isFish(ItemStack s) {
        return s.is(ItemTags.FISHES) && !s.is(Items.PUFFERFISH);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new BusyGoal());
        goalSelector.addGoal(2, new FlightGoal());
        goalSelector.addGoal(3, new FamiliarGoals.Lured(this, 1.0));
        goalSelector.addGoal(3, FamiliarGoals.wild(this, new TemptGoal(this, 1.0, MistHeron::isFish, false)));
        goalSelector.addGoal(4, FamiliarGoals.wild(this, new FishGoal()));
        goalSelector.addGoal(3, new CatchGoal());
        goalSelector.addGoal(4, new FamiliarGoals.Stay(this));
        goalSelector.addGoal(4, new FamiliarGoals.Follow(this, 1.35, 7, 3, 999)); // отстала — летит (customServerAiStep)
        goalSelector.addGoal(4, FamiliarGoals.tame(this, new net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal(this, 1)));
        goalSelector.addGoal(5, new RandomStrollGoal(this, 0.8));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    /** Длинные ноги: бредёт по воде глубиной в блок, не всплывая. */
    @Override
    public double getFluidJumpThreshold() {
        return getBbHeight() * 0.55;
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override
    public boolean canFallInLove() {
        return false;
    }

    @Nullable
    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return null;
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    // ---------- полёт ----------

    /** Держит в воздухе, пока летит. */
    final class FlightGoal extends Goal {
        FlightGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return isFlying();
        }

        @Override
        public void tick() {
            getNavigation().stop();
        }
    }

    /** Взлететь от угрозы (from может быть null — прочь куда-нибудь): клуб тумана, курс на 18–26 блоков. */
    public void takeOff(@Nullable LivingEntity from) {
        if (isFlying()) return;
        endMove();
        Vec3 away = from != null ? position().subtract(from.position()) : Vec3.directionFromRotation(0, random.nextFloat() * 360f);
        away = new Vec3(away.x, 0, away.z);
        if (away.lengthSqr() < 1e-4) away = new Vec3(1, 0, 0);
        double ang = Math.atan2(away.z, away.x) + (random.nextDouble() - 0.5) * 0.9;
        double dist = FLIGHT_MIN + random.nextDouble() * (FLIGHT_MAX_DIST - FLIGHT_MIN);
        double x = getX() + Math.cos(ang) * dist, z = getZ() + Math.sin(ang) * dist;
        int y = level().getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
        flyTo = new Vec3(x, y, z);
        cruiseY = Math.max(getY(), y) + 5 + random.nextInt(4);
        flightTicks = 0;
        setFlying(true);
        setNoGravity(true);
        getNavigation().stop();
        setDeltaMovement(getDeltaMovement().add(0, 0.55, 0));
        playVoice("takeoff", 1.4f);
        if (level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.3, getZ(), 26, 0.8, 0.15, 0.8, 0.06);
            server.sendParticles(ParticleTypes.POOF, getX(), getY() + 0.8, getZ(), 10, 0.5, 0.4, 0.5, 0.02);
            Fx.send(server, Fx.Kind.GUST, position().add(0, 1.2, 0), new Vec3(0, -1.6, 0), MIST, 0.9f);
        }
    }

    /** Полететь к точке — за хозяином или домой. */
    public void flyTo(Vec3 to) {
        takeOff(null);
        flyTo = to;
        cruiseY = Math.max(getY(), to.y) + 3;
    }

    /** Глубокая ли вода в точке: садиться некуда. */
    private boolean deep(BlockPos p) {
        return level().getFluidState(p).is(FluidTags.WATER) && level().getFluidState(p.below()).is(FluidTags.WATER);
    }

    /** Приручённая летит за хозяином: курс — на него; над глубиной не садится, а кружит. */
    private void chase() {
        LivingEntity owner = bond.follows() ? getOwner() : null;
        if (owner != null && flightTicks % 5 == 0) {
            if (distanceToSqr(owner) > 40 * 40) Familiars.catchUp(this, owner, true);
            double a = flightTicks * 0.05;
            boolean water = deep(owner.blockPosition()) || deep(owner.blockPosition().below());
            flyTo = owner.position().add(Math.cos(a) * (water ? 4 : 2), water ? 3.5 : 0, Math.sin(a) * (water ? 4 : 2));
            cruiseY = owner.getY() + 4;
        }
        if (flyTo != null && deep(BlockPos.containing(flyTo.x, flyTo.y - 0.5, flyTo.z))) flyTo = flyTo.add(0, 3, 0);
    }

    private void flightTick() {
        flightTicks++;
        if (isBonded()) chase();
        if (flyTo == null || flightTicks > FLIGHT_MAX && !isBonded()) {
            land();
            return;
        }
        Vec3 to = flyTo.subtract(position());
        double flat = Math.hypot(to.x, to.z);
        double wantY = flat > 6 ? cruiseY : flyTo.y + 0.2;
        double vy = Mth.clamp((wantY - getY()) * 0.08, -0.25, 0.3);
        if (horizontalCollision) vy = 0.35;
        Vec3 h = flat > 1e-3 ? new Vec3(to.x / flat, 0, to.z / flat).scale(Math.min(FLIGHT_SPEED, flat * 0.2 + 0.08)) : Vec3.ZERO;
        setDeltaMovement(h.x, vy, h.z);
        if (flat > 0.2) {
            setYRot((float) (Mth.atan2(h.z, h.x) * Mth.RAD_TO_DEG) - 90f);
            yBodyRot = getYRot();
            yHeadRot = getYRot();
        }
        if (flat < 1.2 && (onGround() || getY() - flyTo.y < 0.6 || isInWater()) && !(isBonded() && (deep(blockPosition()) || deep(blockPosition().below())))) land();
        if (level() instanceof ServerLevel server && flightTicks % 3 == 0)
            server.sendParticles(ParticleTypes.CLOUD, getX(), getY() + 0.6, getZ(), 1, 0.2, 0.1, 0.2, 0.0);
    }

    private void land() {
        setFlying(false);
        setNoGravity(false);
        flyTo = null;
        spookCooldown = 60;
    }

    // ---------- рыбалка и дар ----------

    /** Стоит по колено в воде (вода у ног, над ней — не вода). */
    public boolean wading() {
        BlockPos at = blockPosition();
        return level().getFluidState(at).is(FluidTags.WATER) && !level().getFluidState(at.above()).is(FluidTags.WATER);
    }

    final class FishGoal extends Goal {
        FishGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return !busy() && !isFlying() && wading() && getRandom().nextInt(160) == 0;
        }

        @Override
        public void start() {
            startMove("fish", FISH_TICKS);
        }

        @Override
        public boolean canContinueToUse() {
            return false;
        }
    }

    /** Удар клювом в воду: всплеск; в половине случаев — рыбка (её чешуйки и глоток). */
    private void strike() {
        Vec3 beak = position().add(getLookAngle().multiply(1, 0, 1).normalize().scale(0.9));
        if (level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.SPLASH, beak.x, getY() + 0.3, beak.z, 14, 0.2, 0.05, 0.2, 0.1);
            if (random.nextBoolean())
                server.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(random.nextBoolean() ? Items.COD : Items.SALMON)),
                        beak.x, getY() + 0.6, beak.z, 5, 0.1, 0.1, 0.1, 0.05);
        }
        playVoice("fish", 1.0f);
        if (isBonded() && fishing != null) haul();
        fishing = null;
    }

    /** Рыба из рук крадущегося: поклон, дар — дыхание под водой, грация дельфина, перо. */
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        InteractionResult r = Familiars.interact(this, player, hand);
        if (r != null) return r;
        ItemStack stack = player.getItemInHand(hand);
        if (!isBonded() && isFish(stack)) {
            if (giftCooldown > 0 || isFlying() || busy()) return InteractionResult.PASS;
            if (!level().isClientSide) {
                stack.consume(1, player);
                bow(player);
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
    }

    /** Поклониться игроку; дар — на BLESS_AT. Публичный — для игровых тестов. */
    public void bow(Player player) {
        giftTo = player.getUUID();
        giftCooldown = GIFT_COOLDOWN;
        lookAt(player, 360f, 30f);
        startMove("bow", BOW_TICKS);
        playVoice("content", 1.0f);
    }

    public boolean giftedRecently() {
        return giftCooldown > 0;
    }

    private void bless() {
        Player p = giftTo == null ? null : level().getPlayerByUUID(giftTo);
        giftTo = null;
        if (p == null || p.distanceToSqr(this) > 64) return;
        float longer = isBonded() ? 1.5f + 0.375f * (bond.level() - 1) : 1;
        p.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, (int) (BREATH_TICKS * longer), 0), this);
        p.addEffect(new MobEffectInstance(MobEffects.DOLPHINS_GRACE, (int) (GRACE_TICKS * longer), 0), this);
        if (!isBonded()) spawnAtLocation(new ItemStack(Items.FEATHER), 0.6f);
        playVoice("bless", 1.2f);
        if (level() instanceof ServerLevel server) {
            Fx.send(server, Fx.Kind.BLOOM, p.position().add(0, 0.1, 0), 0x9FD8F0, 1.0f);
            server.sendParticles(ParticleTypes.BUBBLE_POP, p.getX(), p.getY() + 1.0, p.getZ(), 16, 0.4, 0.6, 0.4, 0.02);
        }
    }

    @Override
    protected void moveTick(String move, int t) {
        switch (move) {
            case "fish" -> {
                if (t == FISH_AT) strike();
            }
            case "bow" -> {
                if (t == BLESS_AT) bless();
            }
            default -> {
            }
        }
    }

    // ---------- испуг ----------

    /** Пугает игрок, подошедший не крадучись и без рыбы в руках. */
    public boolean scares(Player p) {
        return !isBonded() && p.isAlive() && !p.isSpectator() && !p.isCreative() && !p.isShiftKeyDown()
                && !isFish(p.getMainHandItem()) && !isFish(p.getOffhandItem()) && p.distanceToSqr(this) < SPOOK_RADIUS * SPOOK_RADIUS;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && isAlive()) takeOff(source.getEntity() instanceof LivingEntity le ? le : null);
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (giftCooldown > 0) giftCooldown--;
        if (spookCooldown > 0) spookCooldown--;
        Familiars.serverTick(this);
        if (isFlying()) {
            flightTick();
            return;
        }
        if (isBonded() && tickCount % 10 == 0 && !busy()) {
            LivingEntity owner = getOwner();
            if (bond.follows() && owner != null && !owner.isSpectator() && distanceToSqr(owner) > 13 * 13) flyTo(owner.position());
            else if (!bond.follows() && bond.home() != null && !bond.home().closerToCenterThan(position(), Bond.ROAM_RANGE + 6)) flyTo(Vec3.atBottomCenterOf(bond.home()));
        }
        // глубокая вода — тоже улетает
        if (isInWater() && getFluidHeight(FluidTags.WATER) > getBbHeight() * 0.7) takeOff(null);
        else if (spookCooldown <= 0 && !busy() && tickCount % 4 == 0) {
            Player p = level().getNearestPlayer(this, SPOOK_RADIUS);
            if (p != null && scares(p)) takeOff(p);
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        // туман стелется от перьев
        if (level().isClientSide && random.nextInt(isFlying() ? 3 : 14) == 0)
            level().addParticle(ParticleTypes.WHITE_SMOKE, getRandomX(0.6), getY() + getBbHeight() * (0.4 + random.nextDouble() * 0.3), getRandomZ(0.6),
                    0, isFlying() ? -0.02 : 0.005, 0);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("gift_cooldown", giftCooldown);
        bond.save(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        giftCooldown = tag.getInt("gift_cooldown");
        bond.load(tag);
        setFlying(false);
        setNoGravity(false);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 300;
    }

    @Override
    protected void playStepSound(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        if (isInWater()) playSound(voice("wade"), 0.35f, 0.9f + random.nextFloat() * 0.2f);
        else super.playStepSound(pos, state);
    }

    /** Естественное появление: на земле у воды при свете. */
    public static boolean checkSpawn(EntityType<MistHeron> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return level.getRawBrightness(pos, 0) > 8 && Mob.checkMobSpawnRules(type, level, reason, pos, rnd);
    }
}
