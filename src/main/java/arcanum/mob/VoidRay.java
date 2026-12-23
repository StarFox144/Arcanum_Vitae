package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.familiar.Bond;
import arcanum.familiar.Familiar;
import arcanum.familiar.FamiliarKind;
import arcanum.familiar.Familiars;
import arcanum.familiar.logic.BondMath;
import arcanum.underside.Underside;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * Скат Изнанки (п. 4.75): огромный плоский летун между островами Изнанки. Широкими кругами парит вокруг своей
 * точки, меняя радиус, высоту и направление; волной идут крылья. Нейтрален: ударили — пикирует на обидчика
 * (6 урона и Тьма на 4 секунды), после удара набирает высоту, кружит над ним и пикирует снова, пока не остынет
 * (20 секунд). Появляется возле игроков в Изнанке, над открытой пустотой (см. {@link Fauna}). Приручённый и в упряжи
 * (п. 4.121) носит хозяина между островами: летит, куда тот смотрит.
 */
public class VoidRay extends FlyingMob implements GeoEntity, Familiar, BossAnims.Posed {
    private static final EntityDataAccessor<CompoundTag> BOND = SynchedEntityData.defineId(VoidRay.class, EntityDataSerializers.COMPOUND_TAG);
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public static final float RAM_DAMAGE = 6f;
    public static final int DARKNESS_TICKS = 80, ANGER_TICKS = 400, DIVE_TICKS = 50, DIVE_COOLDOWN = 70;
    public static final double GLIDE_SPEED = 0.3, DIVE_SPEED = 0.85;
    public static final int SPOT = 0xC8A8FF;

    private Vec3 anchor;
    private double radius = 14, height;
    private float angle;
    private int turn = 1, angerTicks, diveTicks, diveCooldown;

    public VoidRay(EntityType<? extends VoidRay> type, Level level) {
        super(type, level);
        xpReward = 6;
        angle = random.nextFloat() * Mth.TWO_PI;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 30).add(Attributes.FOLLOW_RANGE, 40).add(Attributes.ATTACK_DAMAGE, RAM_DAMAGE);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "void_ray");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    // ---------- узы (п. 4.121) ----------

    private final Bond bond = new Bond(this, BOND);

    @Override
    public FamiliarKind familiarKind() {
        return FamiliarKind.VOID_RAY;
    }

    @Override
    public Bond bond() {
        return bond;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BOND, new CompoundTag());
    }

    @Nullable
    @Override
    public String pose() {
        return isBonded() && getDeltaMovement().lengthSqr() < 0.004 && (isVehicle() || !bond.roams()) ? "hover" : null;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        InteractionResult r = Familiars.interact(this, player, hand);
        return r != null ? r : super.mobInteract(player, hand);
    }

    public static final int DASH_TICKS = 18, CATCH_COOLDOWN = 200;
    /** Насколько рывок быстрее обычного полёта. */
    public static final double DASH_BOOST = 2.3;
    private int catchCooldown;

    /** Верхом — рывок по взгляду, с пятого уровня ещё и волна Пустоты под собой; пешему — пике на указанную цель. */
    @Override
    public boolean familiarAbility(ServerPlayer owner, @Nullable LivingEntity target) {
        if (isVehicle()) {
            bond.dash(DASH_TICKS);
            BossAnims.play(this, "roll");
            playSound(Reg.sfx("entity.void_ray.dive"), 1.2f, 1.1f);
            if (level() instanceof ServerLevel server) {
                Fx.send(server, Fx.Kind.DASH, position().add(0, 0.3, 0), owner.getLookAngle().scale(7), SPOT, 1.1f);
                if (bond.has(5)) wake(server);
            }
            return true;
        }
        if (target == null || !arcanum.familiar.FamiliarGoals.prey(this, target) || distanceToSqr(target) > 32 * 32) return false;
        if (bond.stays()) bond.order(Bond.Order.FOLLOW);
        setTarget(target);
        angerTicks = DIVE_TICKS * 2;
        diveCooldown = 0;
        return true;
    }

    /** Волна Пустоты на землю под скатом (до 14 блоков вниз). */
    private void wake(ServerLevel server) {
        var hit = server.clip(new net.minecraft.world.level.ClipContext(position(), position().add(0, -14, 0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.ANY, this));
        if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS) return;
        pulseAt = hit.getLocation();
        pulse(server);
    }

    /** С третьего уровня подхватывает падающего хозяина — даже над пустотой. */
    @Override
    public void bondTick(@Nullable ServerPlayer owner) {
        if (!isNoGravity()) setNoGravity(true);
        if (catchCooldown > 0) catchCooldown--;
        if (owner == null || catchCooldown > 0 || !bond.has(3) || !bond.saddled() || !bond.follows() || isVehicle() || owner.isPassenger()) return;
        if (owner.fallDistance > 7 && !owner.isFallFlying() && !owner.getAbilities().flying && distanceToSqr(owner) < 64 * 64 && !Familiars.arenaNear(owner)) rescue(owner);
    }

    /** Поднырнуть под падающего и принять на спину. Публичный — для игровых тестов. */
    public boolean rescue(ServerPlayer owner) {
        catchCooldown = CATCH_COOLDOWN;
        moveTo(owner.getX(), owner.getY() - 0.8, owner.getZ(), owner.getYRot(), 0f);
        setTarget(null);
        owner.resetFallDistance();
        owner.setDeltaMovement(Vec3.ZERO);
        if (!owner.startRiding(this, true)) return false;
        playSound(Reg.sfx("entity.void_ray.pulse"), 1.6f, 1.2f);
        if (level() instanceof ServerLevel server) Fx.send(server, Fx.Kind.BURST, position(), SPOT, 1f);
        return true;
    }

    // ---------- верхом ----------

    /** Седло: высота над низом ската и сдвиг вперёд. */
    public static final double SEAT_Y = 0.55, SEAT_Z = 0.0;

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return new Vec3(0, SEAT_Y * scale, SEAT_Z * scale).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    @Nullable
    @Override
    public LivingEntity getControllingPassenger() {
        return bond != null && bond.saddled() && getFirstPassenger() instanceof Player p && bond.ownedBy(p) ? p : super.getControllingPassenger();
    }

    @Override
    protected void tickRidden(Player p, Vec3 in) {
        super.tickRidden(p, in);
        float turn = Mth.wrapDegrees(p.getYRot() - getYRot());
        setYRot(getYRot() + turn * 0.28f);
        setXRot(Mth.clamp(getXRot() + (p.getXRot() * 0.7f - getXRot()) * 0.2f, -40f, 50f));
        yBodyRot = yHeadRot = getYRot();
    }

    @Override
    public void travel(Vec3 in) {
        if (getControllingPassenger() instanceof Player p && isControlledByLocalInstance()) glide(p);
        else super.travel(in);
    }

    /** Полёт по взгляду: вперёд — W, медленно назад — S, крен вбок — A и D, вверх — пробел; отпустил — парит. */
    private void glide(Player p) {
        double sp = BondMath.flySpeed(bond.level(), Underside.is(level()));
        Vec3 look = p.getLookAngle();
        Vec3 want = look.scale(p.zza > 0 ? 1 : p.zza < 0 ? -0.35 : 0);
        Vec3 side = Vec3.directionFromRotation(0, p.getYRot() - 90); // влево
        want = want.add(side.scale(Math.signum(p.xxa) * 0.45));
        if (p.jumping) want = want.add(0, 0.65, 0);
        if (want.lengthSqr() > 1) want = want.normalize();
        want = bond.dashing() ? look.scale(sp * DASH_BOOST)
                : want.lengthSqr() < 1e-4 ? new Vec3(0, Math.sin(tickCount * 0.08) * 0.012, 0) : want.scale(sp);
        Vec3 v = getDeltaMovement();
        setDeltaMovement(v.add(want.subtract(v).scale(bond.dashing() ? 0.35 : 0.13)));
        move(MoverType.SELF, getDeltaMovement());
        resetFallDistance();
        calculateEntityAnimation(false);
    }

    /** Приручённый без седока: у хозяина под рукой, на месте или кругами над домом. */
    private void tamedFlight() {
        LivingEntity owner = getOwner();
        BlockPos home = bond.home();
        Vec3 spot;
        double speed = GLIDE_SPEED;
        if (bond.follows() && owner != null) {
            double d = distanceTo(owner);
            if (d > 40) Familiars.catchUp(this, owner, true);
            // парит низко сбоку, чтобы можно было сесть; хозяин отошёл — догоняет
            Vec3 side = Vec3.directionFromRotation(0, owner.getYRot() + 115).scale(3.4);
            spot = owner.position().add(side).add(0, 0.9 + Math.sin(tickCount * 0.05) * 0.15, 0);
            if (d < 7 && spot.distanceTo(position()) < 4.5) spot = new Vec3(getX(), spot.y, getZ()); // уже рядом — не кружит за взглядом
            speed = Mth.clamp(d * 0.06, 0.12, 0.8);
        } else if (bond.roams() && home != null) {
            angle += (float) (GLIDE_SPEED / 9);
            spot = new Vec3(home.getX() + 0.5 + Math.cos(angle) * 9, home.getY() + 5 + Math.sin(tickCount * 0.02) * 2, home.getZ() + 0.5 + Math.sin(angle) * 9);
        } else {
            if (home == null) bond.home(home = blockPosition());
            spot = Vec3.atBottomCenterOf(home).add(0, 0.7 + Math.sin(tickCount * 0.05) * 0.12, 0);
            speed = 0.2;
        }
        steer(spot, speed);
    }

    /** Плавно к точке; разворот по ходу, а у самой точки — прежний. */
    private void steer(Vec3 spot, double speed) {
        Vec3 d = spot.subtract(position()), v = getDeltaMovement();
        double far = d.length();
        Vec3 want = far < 1e-3 ? Vec3.ZERO : d.scale(Math.min(speed, far * 0.12) / far);
        if (horizontalCollision) want = want.add(0, 0.25, 0);
        Vec3 nv = v.add(want.subtract(v).scale(0.15));
        setDeltaMovement(nv);
        if (nv.horizontalDistanceSqr() > 0.002) {
            float yaw = (float) (Mth.atan2(nv.z, nv.x) * Mth.RAD_TO_DEG) - 90f;
            setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * 0.15f);
        }
        float pitch = nv.length() < 0.06 ? 0 : (float) (-Mth.atan2(nv.y, Math.sqrt(nv.horizontalDistanceSqr())) * Mth.RAD_TO_DEG);
        setXRot(Mth.clamp(getXRot() + (pitch - getXRot()) * 0.15f, -30f, 30f));
        yBodyRot = yHeadRot = getYRot();
    }

    public boolean isDiving() {
        return diveTicks > 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && !isVehicle() && source.getEntity() instanceof LivingEntity le && !(le instanceof VoidRay)
                && !(le instanceof Player p && (p.getAbilities().instabuild || p.isSpectator()))) {
            setTarget(le);
            angerTicks = ANGER_TICKS;
        }
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        Familiars.serverTick(this);
        if (isVehicle() && isBonded()) return;
        if (isBonded() && (getTarget() == null || bond.stays())) {
            tamedFlight();
            return;
        }
        Player lurer = isBonded() ? null : Familiars.lurer(this);
        if (lurer != null) { // крадущийся с лакомством: спускается и парит перед ним
            setTarget(null);
            steer(lurer.position().add(Vec3.directionFromRotation(0, lurer.getYRot()).scale(2.6)).add(0, 0.6, 0), GLIDE_SPEED);
            anchor = position();
            height = getY() + 4;
            return;
        }
        if (anchor == null) {
            anchor = position();
            height = getY();
        }
        LivingEntity t = getTarget();
        if (t != null && (!t.isAlive() || --angerTicks <= 0 || distanceToSqr(t) > 48 * 48)) {
            setTarget(null);
            t = null;
            diveTicks = 0;
        }
        Vec3 want;
        if (t != null && diveCooldown <= 0) {
            if (diveTicks == 0) {
                diveTicks = DIVE_TICKS;
                BossAnims.play(this, "dive");
                playSound(Reg.sfx("entity.void_ray.dive"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
            }
            want = t.getBoundingBox().getCenter().subtract(position()).normalize().scale(DIVE_SPEED);
            if (getBoundingBox().inflate(0.4).intersects(t.getBoundingBox())) {
                ram(t);
                diveCooldown = DIVE_COOLDOWN;
                diveTicks = 0;
            } else if (--diveTicks <= 0) {
                diveCooldown = DIVE_COOLDOWN / 2;
            }
        } else {
            if (diveCooldown > 0) diveCooldown--;
            if (t != null && pulseCooldown-- <= 0 && pulseAt == null && level() instanceof net.minecraft.server.level.ServerLevel server) markPulse(server, t);
            if (t != null) { // кружит над обидчиком, набирая высоту для нового пике
                anchor = new Vec3(t.getX(), t.getY() + 9, t.getZ());
                radius = 8;
                height = anchor.y;
            } else {
                if (random.nextInt(500) == 0) turn = -turn;
                if (random.nextInt(300) == 0) {
                    radius = 8 + random.nextDouble() * 14;
                    height = anchor.y + random.nextInt(12) - 5;
                }
            }
            angle += turn * (float) (GLIDE_SPEED / Math.max(4, radius));
            Vec3 spot = new Vec3(anchor.x + Math.cos(angle) * radius, height + Math.sin(tickCount * 0.02) * 2, anchor.z + Math.sin(angle) * radius);
            if (!level().noCollision(this, getBoundingBox().move(getDeltaMovement().scale(8)))) height += 1.5; // впереди остров — выше
            want = spot.subtract(position());
            if (want.lengthSqr() > 1) want = want.normalize();
            want = want.scale(GLIDE_SPEED);
        }
        Vec3 v = getDeltaMovement();
        Vec3 nv = v.add(want.subtract(v).scale(0.15));
        setDeltaMovement(nv);
        if (nv.horizontalDistanceSqr() > 1e-4) {
            float yaw = (float) (Mth.atan2(nv.z, nv.x) * Mth.RAD_TO_DEG) - 90f;
            setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * 0.2f);
        }
        float pitch = (float) (-Mth.atan2(nv.y, Math.sqrt(nv.horizontalDistanceSqr())) * Mth.RAD_TO_DEG);
        setXRot(Mth.clamp(getXRot() + (pitch - getXRot()) * 0.2f, -35f, 45f));
        yBodyRot = getYRot();
        yHeadRot = getYRot();
    }

    // ---------- волна Пустоты (п. 4.101) ----------

    /**
     * Кружа над обидчиком, скат отмечает место у него под ногами (круг на земле), на взмахе крыльев (1.25 с) туда падает волна
     * Пустоты: кто остался в 2.5 блоках — 3 урона и Замедление II на 3 секунды. Раз в 7 секунд; успел отойти — цел.
     */
    public static final double PULSE_RADIUS = 2.5;
    public static final float PULSE_DAMAGE = 3f;
    public static final int PULSE_DELAY = 25, PULSE_COOLDOWN = 140;
    private static final int VOID = 0x8A5AE0;
    private Vec3 pulseAt;
    private int pulseCooldown = 60, pulseTimer;

    /** Отметить место волны под {@code t}. Публичный — для игровых тестов. */
    public void markPulse(net.minecraft.server.level.ServerLevel server, LivingEntity t) {
        pulseAt = t.position();
        pulseTimer = PULSE_DELAY;
        pulseCooldown = PULSE_COOLDOWN;
        BossAnims.play(this, "pulse"); // крылья чашей вверх, дрожат — и бьют вниз (п. 4.114)
        arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.AIM, pulseAt.add(0, 0.05, 0), VOID, (float) PULSE_RADIUS);
        playSound(Reg.sfx("entity.void_ray.pulse"), 2f, 0.9f + random.nextFloat() * 0.2f);
    }

    /** Обрушить волну на отмеченное место сейчас; возвращает, скольких задело. Публичный — для игровых тестов. */
    public int pulse(net.minecraft.server.level.ServerLevel server) {
        Vec3 at = pulseAt;
        pulseAt = null;
        if (at == null) return 0;
        arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.PILLAR, at, VOID, 4f);
        arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.SLAM, at, VOID, 0.8f);
        int hit = 0;
        for (LivingEntity e : server.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(at, at).inflate(PULSE_RADIUS, 2, PULSE_RADIUS),
                e -> e != this && e.isAlive() && !(e instanceof VoidRay) && e.position().distanceToSqr(at) <= PULSE_RADIUS * PULSE_RADIUS + 1
                        && !(e instanceof Player p && (p.getAbilities().instabuild || p.isSpectator())))) {
            if (e.hurt(damageSources().indirectMagic(this, this), PULSE_DAMAGE)) {
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1), this);
                hit++;
            }
        }
        return hit;
    }

    /** Таран: урон, Тьма и отброс; искры Пустоты. */
    public boolean ram(LivingEntity target) {
        boolean hit = target.hurt(damageSources().mobAttack(this), RAM_DAMAGE);
        if (hit) {
            target.addEffect(Fx.hex(MobEffects.DARKNESS, DARKNESS_TICKS, 0), this);
            Vec3 push = getDeltaMovement().multiply(1, 0, 1);
            if (push.lengthSqr() > 1e-4) target.knockback(0.8, -push.x, -push.z);
            if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.BURST, target.getBoundingBox().getCenter(), SPOT, 0.9f);
        }
        setDeltaMovement(getDeltaMovement().scale(-0.3).add(0, 0.4, 0)); // отскок вверх
        BossAnims.play(this, "rebound"); // кувырок через хвост
        return hit;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (pulseAt != null && !level().isClientSide && --pulseTimer <= 0 && level() instanceof net.minecraft.server.level.ServerLevel server) pulse(server);
        if (level().isClientSide && random.nextInt(isDiving() ? 1 : 4) == 0) { // след из искр Пустоты с кончиков крыльев
            double a = getYRot() * Mth.DEG_TO_RAD, s = random.nextBoolean() ? 1.5 : -1.5;
            level().addParticle(ParticleTypes.REVERSE_PORTAL, getX() + Math.cos(a) * s, getY() + 0.25, getZ() + Math.sin(a) * s, 0, 0, 0);
        }
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        bond.save(tag);
        if (anchor != null) {
            tag.putDouble("anchor_x", anchor.x);
            tag.putDouble("anchor_y", anchor.y);
            tag.putDouble("anchor_z", anchor.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        bond.load(tag);
        if (tag.contains("anchor_x")) {
            anchor = new Vec3(tag.getDouble("anchor_x"), tag.getDouble("anchor_y"), tag.getDouble("anchor_z"));
            height = anchor.y;
        }
    }

    @Override
    public int getAmbientSoundInterval() {
        return 300;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.void_ray.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.void_ray.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.void_ray.death");
    }

    @Override
    protected float getSoundVolume() {
        return 2f;
    }
}
