package arcanum.mob;

import arcanum.aura.AuraNode;
import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.familiar.Bond;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.Familiars;
import arcanum.familiar.MothLightBlock;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * Эфирный мотылёк (п. 4.75): мирный ночной летун лесов и равнин. Порхает невысоко над землёй, а с шансом летит
 * к свету — к узлу силы или самому яркому месту рядом (фонари, светящиеся блоки) — и вьётся вокруг него. С крыльев
 * сыплется светящаяся пыльца цвета окраса. Окрасы (золотой, лазурный, фиалковый) — по UUID. Приручённый (п. 4.121)
 * освещает хозяину дорогу и водит к узлам силы.
 */
public class EtherMoth extends AmbientCreature implements GeoEntity, BossAnims.Posed, Familiar {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    /** Цвет пыльцы — в том же порядке, что окрасы в рендере. */
    public static final int[] DUST = {0xFFE290, 0x9CF0FF, 0xE0A8FF};
    /** Скорость полёта, блоков за тик (у летучей мыши — 0.5). */
    public static final double SPEED = 0.22;
    /** С этим шансом новая цель — свет (узел силы, светлое место), иначе — случайная точка невысоко над землёй. */
    public static final float LIGHT_CHANCE = 0.55f;

    @Nullable
    private BlockPos target;
    private int retarget;

    public EtherMoth(EntityType<? extends EtherMoth> type, Level level) {
        super(type, level);
        setNoGravity(true);
        xpReward = 1;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 4).add(Attributes.FOLLOW_RANGE, 16);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "ether_moth");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    // ---------- посадка (п. 4.114) ----------

    /** С этим шансом летит не на свет, а отдохнуть: садится на верх блока или листвы и складывает крылья на 5–12 секунд. */
    public static final float PERCH_CHANCE = 0.3f;
    public static final int PERCH_MIN = 100, PERCH_MAX = 240;
    /** Ближе этого идущий в рост игрок вспугивает сидящего; крадущийся — нет, можно рассмотреть. */
    public static final double SCARE_RANGE = 3.5;
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> PERCHED =
            net.minecraft.network.syncher.SynchedEntityData.defineId(EtherMoth.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    private boolean landing;
    private int perchTicks;

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(PERCHED, false);
        data.define(BOND, new net.minecraft.nbt.CompoundTag());
    }

    // ---------- узы (п. 4.121) ----------

    private static final net.minecraft.network.syncher.EntityDataAccessor<net.minecraft.nbt.CompoundTag> BOND =
            net.minecraft.network.syncher.SynchedEntityData.defineId(EtherMoth.class, net.minecraft.network.syncher.EntityDataSerializers.COMPOUND_TAG);
    /** Дальше стольких блоков узел мотылёк не чует; ближе стольких — хозяин и сам его видит. */
    public static final double NODE_RANGE = 96, NODE_NEAR = 8;
    public static final int GUIDE_TICKS = 1200;
    private final Bond bond = new Bond(this, BOND);
    @Nullable
    private BlockPos light, guide;
    private int guideTicks;

    @Override
    public FamiliarKind familiarKind() {
        return FamiliarKind.ETHER_MOTH;
    }

    @Override
    public Bond bond() {
        return bond;
    }

    @Override
    protected net.minecraft.world.InteractionResult mobInteract(net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
        var r = Familiars.interact(this, player, hand);
        return r != null ? r : super.mobInteract(player, hand);
    }

    @Override
    public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        bond.save(tag);
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        bond.load(tag);
        setNoGravity(true);
    }

    /** Где сейчас стоит его свет. */
    @Nullable
    public BlockPos lightPos() {
        return light;
    }

    /** Переставить свет за собой: на солнце он не нужен. */
    private void shine() {
        if (tickCount % 4 != 0) return;
        BlockPos at = blockPosition();
        boolean day = level().isDay() && level().canSeeSky(at);
        boolean lit = light != null && level().getBlockState(light).is(Reg.MOTH_LIGHT.get());
        if (lit && !day && light.closerToCenterThan(position(), MothLightBlock.REACH)) return;
        BlockPos old = lit ? light : null;
        light = null;
        if (!day && level().getBlockState(at).isAir()) {
            light = at;
            level().setBlock(at, Reg.MOTH_LIGHT.get().defaultBlockState(), 2);
        }
        if (old != null) level().setBlock(old, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && light != null && level().getBlockState(light).is(Reg.MOTH_LIGHT.get()))
            level().setBlock(light, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
        super.remove(reason);
    }

    /** Лететь к точке со скоростью до {@code speed}. */
    private void flyTo(Vec3 to, double speed) {
        if (isPerched()) entityData.set(PERCHED, false);
        Vec3 d = to.subtract(position()), v = getDeltaMovement();
        double far = d.length();
        Vec3 want = far < 1e-3 ? Vec3.ZERO : d.scale(Math.min(speed, far * 0.25) / far);
        want = want.add(0, Math.sin(tickCount * 0.55) * 0.03, 0);
        if (horizontalCollision) want = want.add(0, 0.2, 0);
        setDeltaMovement(v.add(want.subtract(v).scale(0.25)));
        face();
    }

    /** Узел силы, к которому стоит вести: ближайший дальше NODE_NEAR от хозяина. */
    @Nullable
    private AuraNode scent(LivingEntity owner) {
        AuraNode best = null;
        double bd = NODE_RANGE * NODE_RANGE;
        for (AuraNode n : level().getEntitiesOfClass(AuraNode.class, owner.getBoundingBox().inflate(NODE_RANGE))) {
            double d = n.distanceToSqr(owner);
            if (d > NODE_NEAR * NODE_NEAR && d < bd) {
                bd = d;
                best = n;
            }
        }
        return best;
    }

    /** Приём: повести хозяина к ближайшему узлу силы. */
    @Override
    public boolean familiarAbility(net.minecraft.server.level.ServerPlayer owner, @Nullable LivingEntity target) {
        AuraNode node = scent(owner);
        if (node == null) {
            owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.arcanum.familiar.no_nodes"), true);
            return false;
        }
        guide = node.blockPosition();
        guideTicks = GUIDE_TICKS;
        BossAnims.play(this, "loop");
        playSound(Reg.sfx("familiar.order"), 0.8f, 1.4f);
        owner.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.arcanum.familiar.guiding", getDisplayName(),
                (int) Math.sqrt(node.distanceToSqr(owner))), true);
        return true;
    }

    @Nullable
    public BlockPos guiding() {
        return guide;
    }

    /** Летит впереди хозяина к узлу, поджидая его. */
    private void guideStep(LivingEntity owner) {
        Vec3 goal = Vec3.atCenterOf(guide).add(0, 0.6, 0), eye = owner.getEyePosition();
        double far = goal.distanceTo(eye);
        if (far < NODE_NEAR - 2 || --guideTicks <= 0) {
            if (far < NODE_NEAR - 2 && level() instanceof net.minecraft.server.level.ServerLevel server) {
                Fx.send(server, Fx.Kind.UNLOCK, goal, familiarKind().color, 0.8f);
                Familiars.gain(this, 8);
            }
            guide = null;
            return;
        }
        flyTo(eye.add(goal.subtract(eye).scale(Math.min(1, 6 / far))).add(0, 0.4, 0), 0.55);
        if (tickCount % 3 == 0 && level() instanceof net.minecraft.server.level.ServerLevel server)
            server.sendParticles(Fx.spark(familiarKind().color, 0.7f), getX(), getY() + 0.3, getZ(), 2, 0.05, 0.05, 0.05, 0.01);
    }

    /** Третий уровень: раз в 10 секунд приносит посоху хозяина эфир из ауры; пятый — ещё и слизывает Скверну. */
    @Override
    public void bondTick(@Nullable net.minecraft.server.level.ServerPlayer owner) {
        shine();
        if (owner == null || !bond.follows() || tickCount % 200 != 0 || distanceToSqr(owner) > 144) return;
        if (level().isNight()) Familiars.gain(this, 1);
        if (bond.has(3)) for (int i = 0; i < owner.getInventory().getContainerSize(); i++) {
            var staff = owner.getInventory().getItem(i);
            if (!(staff.getItem() instanceof StaffItem)) continue;
            var d = StaffItem.data(staff);
            if (d.ether() > d.capacity() - 1) continue;
            float got = arcanum.aura.ChunkAura.drain(level(), blockPosition(), 1 + (bond.level() - 3) * 0.5f);
            if (got > 0) {
                StaffItem.setData(staff, d.withEther(d.ether() + got));
                BossAnims.play(this, "dust");
            }
            break;
        }
        if (bond.has(5)) {
            var aura = arcanum.aura.ChunkAura.get(level(), blockPosition());
            if (aura.corruption() > 0) arcanum.aura.ChunkAura.set(level(), blockPosition(), aura.withCorruption(Math.max(0, aura.corruption() - 0.5f)));
        }
    }

    /** Полёт приручённого; false — гуляет как дикий, только у своего места. */
    private boolean tamedFlight() {
        LivingEntity owner = getOwner();
        if (guide != null && owner != null) {
            guideStep(owner);
            return true;
        }
        guide = null;
        BlockPos home = bond.home();
        if (bond.stays()) {
            if (home == null) bond.home(home = blockPosition());
            if (isPerched()) {
                setDeltaMovement(Vec3.ZERO);
                if (!canPerch(level(), blockPosition())) entityData.set(PERCHED, false);
            } else if (canPerch(level(), home)) {
                Vec3 spot = Vec3.atBottomCenterOf(home);
                if (spot.distanceToSqr(position()) < 0.08) settle(home);
                else flyTo(spot, SPEED);
            } else flyTo(Vec3.atCenterOf(home), SPEED);
            return true;
        }
        if (bond.roams()) {
            if (home != null && !home.closerToCenterThan(position(), Bond.ROAM_RANGE)) {
                flyTo(Vec3.atCenterOf(home).add(0, 1.5, 0), SPEED);
                return true;
            }
            return false;
        }
        if (owner == null) {
            flyTo(position(), SPEED);
            return true;
        }
        if (distanceToSqr(owner) > 20 * 20) Familiars.catchUp(this, owner, true);
        // у плеча: сбоку от взгляда, чтобы не мельтешить перед глазами
        double a = Math.toRadians(owner.getYRot() + 160 + 25 * Math.sin(tickCount * 0.03));
        Vec3 spot = owner.getEyePosition().add(Math.cos(a) * 1.6, 0.3 + Math.sin(tickCount * 0.07) * 0.2, Math.sin(a) * 1.6);
        flyTo(spot, 0.7);
        return true;
    }

    public boolean isPerched() {
        return entityData.get(PERCHED);
    }

    @Override
    public String pose() {
        return isPerched() ? "perch" : null;
    }

    /** Можно ли сесть в {@code p}: воздух над полным верхом блока или над листвой. */
    public static boolean canPerch(Level level, BlockPos p) {
        BlockState below = level.getBlockState(p.below());
        return level.isEmptyBlock(p) && below.getFluidState().isEmpty()
                && (below.is(net.minecraft.tags.BlockTags.LEAVES) || below.isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP));
    }

    /** Лететь садиться в {@code p}. Публичный — для игровых тестов и отладочной сцены. */
    public void landAt(BlockPos p) {
        target = p.immutable();
        landing = true;
        retarget = 160;
    }

    /** Сесть сейчас. Публичный — для игровых тестов и отладочной сцены. */
    public void settle(BlockPos p) {
        landing = false;
        perchTicks = PERCH_MIN + random.nextInt(PERCH_MAX - PERCH_MIN);
        setPos(getX(), p.getY(), getZ());
        setDeltaMovement(Vec3.ZERO);
        entityData.set(PERCHED, true);
    }

    /** Взлететь: вспугнули, ранили, выбили блок или отдохнул. */
    public void takeOff() {
        if (!isPerched()) return;
        entityData.set(PERCHED, false);
        target = blockPosition().above(2);
        retarget = 30;
        setDeltaMovement(getDeltaMovement().add(0, 0.25, 0));
        BossAnims.play(this, "flutter");
    }

    private boolean scared() {
        if (isBonded()) return false;
        return lampBearer() != null || !level().getEntitiesOfClass(net.minecraft.world.entity.player.Player.class, getBoundingBox().inflate(SCARE_RANGE),
                p -> !p.isSpectator() && !p.isCrouching() && p.distanceToSqr(this) < SCARE_RANGE * SCARE_RANGE).isEmpty();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && isAlive()) takeOff();
        return hurt;
    }

    @Nullable
    public BlockPos flightTarget() {
        return target;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {}

    @Override
    protected void pushEntities() {}

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (isDeadOrDying()) setNoGravity(false); // падает со сложенными крыльями
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide && isAlive() && random.nextInt(isPerched() ? 12 : 3) == 0) {
            int c = DUST[BossAnims.variant(this, 1, DUST.length)];
            level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0x50 << 24 | c), getRandomX(0.6), getY() + 0.3 + random.nextDouble() * 0.2,
                    getRandomZ(0.6), 0, -0.015, 0);
        }
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        Familiars.serverTick(this);
        if (isBonded() && tamedFlight()) return;
        if (tickCount % POLLEN_INTERVAL == 0) {
            var lamp = lampBearer();
            if (lamp != null && lamp.distanceToSqr(this) < 9) {
                lamp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, POLLEN_TICKS, 0, true, true), this);
                BossAnims.play(this, "dust"); // завис стоймя и трясёт крыльями — пыльца облачком (п. 4.114)
                if (level() instanceof net.minecraft.server.level.ServerLevel server) server.sendParticles(
                        ColorParticleOption.create(Reg.SPARK_FX.get(), 0xA0 << 24 | DUST[BossAnims.variant(this, 1, DUST.length)]),
                        getX(), getY() + 0.3, getZ(), 24, 0.35, 0.15, 0.35, 0.02);
            }
        }
        if (isPerched()) {
            if (--perchTicks <= 0 || !canPerch(level(), blockPosition()) || tickCount % 5 == 0 && scared()) takeOff();
            else {
                setDeltaMovement(Vec3.ZERO);
                return;
            }
        }
        if (landing && target != null) {
            Vec3 spot = Vec3.atBottomCenterOf(target);
            double d2 = spot.distanceToSqr(position());
            if (!canPerch(level(), target) || --retarget <= 0) {
                landing = false;
                target = null;
            } else if (d2 < 0.06 || onGround() && d2 < 0.8) {
                settle(target);
                return;
            } else { // над местом сбрасывает ход и опускается
                Vec3 to = spot.subtract(position());
                Vec3 v = getDeltaMovement(), want = to.normalize().scale(Math.min(SPEED, 0.05 + 0.14 * Math.sqrt(d2)));
                setDeltaMovement(v.add(want.subtract(v).scale(0.25)));
                face();
                return;
            }
        }
        if (target != null && !level().isEmptyBlock(target)) target = null;
        if (target == null || --retarget <= 0 || target.closerToCenterThan(position(), 1.2)) pickTarget();
        Vec3 to = Vec3.atCenterOf(target).subtract(position());
        Vec3 v = getDeltaMovement();
        Vec3 want = to.lengthSqr() < 1e-4 ? Vec3.ZERO : to.normalize().scale(SPEED);
        want = want.add(0, Math.sin(tickCount * 0.55) * 0.05, 0); // порхание вверх-вниз
        Vec3 nv = v.add(want.subtract(v).scale(0.12));
        setDeltaMovement(nv);
        face();
    }

    /** Развернуться по ходу полёта. */
    private void face() {
        Vec3 nv = getDeltaMovement();
        if (nv.horizontalDistanceSqr() > 1e-4) {
            float yaw = (float) (Mth.atan2(nv.z, nv.x) * Mth.RAD_TO_DEG) - 90f;
            setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * 0.3f);
        }
        yBodyRot = getYRot();
        yHeadRot = getYRot();
    }

    // ---------- мотылёк на огонёк (п. 4.101) ----------

    /** Игрок в 12 блоках с огнём в руке (факел, фонарь — блок, светящийся от 10) притягивает мотылька: вьётся у головы. */
    public static final double LAMP_RANGE = 12;
    /** Кто вьётся рядом (до 3 блоков) — раз в 10 секунд осыпает пыльцой: Ночное зрение на 15 секунд. */
    public static final int POLLEN_INTERVAL = 200, POLLEN_TICKS = 300;

    public static boolean holdsLight(net.minecraft.world.entity.player.Player p) {
        for (var stack : new net.minecraft.world.item.ItemStack[]{p.getMainHandItem(), p.getOffhandItem()})
            if (stack.getItem() instanceof net.minecraft.world.item.BlockItem bi && bi.getBlock().defaultBlockState().getLightEmission() >= 10) return true;
        return false;
    }

    /** Ближайший игрок с огнём в руке или null. */
    public net.minecraft.world.entity.player.Player lampBearer() {
        if (isBonded()) return null;
        var lurer = Familiars.lurer(this); // крадущийся с лакомством манит не хуже огонька
        if (lurer != null) return lurer;
        net.minecraft.world.entity.player.Player best = null;
        double bd = LAMP_RANGE * LAMP_RANGE;
        for (var p : level().players()) {
            if (p.isSpectator() || !holdsLight(p)) continue;
            double d = p.distanceToSqr(this);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    /** Новая цель полёта: огонёк в руке игрока, свет рядом (с шансом) или точка в 1–6 блоках над землёй. */
    public void pickTarget() {
        retarget = 60 + random.nextInt(60);
        BlockPos here = blockPosition();
        var lamp = lampBearer();
        if (lamp != null) for (int i = 0; i < 6; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = 0.8 + random.nextDouble() * 0.8;
            BlockPos p = BlockPos.containing(lamp.getX() + Math.cos(a) * r, lamp.getEyeY() + 0.3 + random.nextDouble() * 0.8, lamp.getZ() + Math.sin(a) * r);
            if (level().isEmptyBlock(p)) {
                target = p;
                retarget = 15 + random.nextInt(15);
                return;
            }
        }
        if (random.nextFloat() < PERCH_CHANCE) for (int i = 0; i < 10; i++) {
            int x = here.getX() + random.nextInt(13) - 6, z = here.getZ() + random.nextInt(13) - 6;
            BlockPos p = new BlockPos(x, level().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), z);
            if (Math.abs(p.getY() - here.getY()) <= 10 && canPerch(level(), p)) {
                landAt(p);
                return;
            }
        }
        if (random.nextFloat() < LIGHT_CHANCE) {
            var nodes = level().getEntitiesOfClass(AuraNode.class, getBoundingBox().inflate(16));
            if (!nodes.isEmpty()) {
                BlockPos p = nodes.get(random.nextInt(nodes.size())).blockPosition().offset(random.nextInt(5) - 2, random.nextInt(3), random.nextInt(5) - 2);
                if (level().isEmptyBlock(p)) {
                    target = p;
                    return;
                }
            }
            BlockPos best = null;
            int bestLight = 9;
            for (int i = 0; i < 24; i++) {
                BlockPos p = here.offset(random.nextInt(21) - 10, random.nextInt(9) - 4, random.nextInt(21) - 10);
                int light = level().getBrightness(LightLayer.BLOCK, p);
                if (light > bestLight && level().isEmptyBlock(p)) {
                    best = p;
                    bestLight = light;
                }
            }
            if (best != null) {
                target = best;
                return;
            }
        }
        for (int i = 0; i < 8; i++) {
            BlockPos p = here.offset(random.nextInt(13) - 6, random.nextInt(5) - 2, random.nextInt(13) - 6);
            int ground = level().getHeight(Heightmap.Types.MOTION_BLOCKING, p.getX(), p.getZ());
            if (p.getY() > ground + 6) p = p.atY(ground + 2 + random.nextInt(4));
            if (p.getY() <= ground) p = p.atY(ground + 1 + random.nextInt(2));
            if (level().isEmptyBlock(p)) {
                target = p;
                return;
            }
        }
        target = here.above();
    }

    /** Естественное появление: ночью под открытым небом (с яйца, спавнера и команды — где угодно). */
    public static boolean checkSpawn(EntityType<EtherMoth> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return level.getLevel().isNight() && level.canSeeSky(pos) && level.getFluidState(pos).isEmpty();
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.ether_moth.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.ether_moth.death");
    }

    @Override
    protected float getSoundVolume() {
        return 0.4f;
    }
}
