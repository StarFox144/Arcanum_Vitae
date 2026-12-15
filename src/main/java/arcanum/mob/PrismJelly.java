package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.underside.Underside;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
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

/**
 * Призмовая медуза (п. 4.101): парит среди кристальных шпилей Изнанки. Колокол из граней аметиста со светящимся
 * сердцем, под ним — мягкие щупальца с узелками и четыре волнистые ротовые лопасти. Плывёт толчками вокруг своей точки.
 * Нейтральна: злится на того, кто её ударил или разбил рядом аметист или Шардит. Злая держится в 6–9 блоках:
 * издалека заряжает свет (1,2 с) и пускает веер из трёх осколков-призм (4 урона и Свечение); вблизи сжимает колокол
 * и бьёт резонансом — урон и отброс всем рядом, Тошнота. Остывает через 20 секунд.
 */
public class PrismJelly extends FlyingMob implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public static final int ANGER_TICKS = 400, CHARGE_TICKS = 24, PULSE_LEAD = 14, ATTACK_COOLDOWN = 50;
    public static final float PULSE_DAMAGE = 4f, PULSE_RADIUS = 4.5f;
    public static final double DRIFT_SPEED = 0.12, PULSE_PERIOD = 40;
    public static final int GLOW = 0xD8A8FF;
    /** Разлёт веера осколков, градусов. */
    public static final float FAN = 14f;

    private Vec3 anchor;
    private double height;
    private float angle;
    private int angerTicks, cooldown = 30, charge, pulse;

    public PrismJelly(EntityType<? extends PrismJelly> type, Level level) {
        super(type, level);
        xpReward = 7;
        angle = random.nextFloat() * Mth.TWO_PI;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 22).add(Attributes.ARMOR, 4).add(Attributes.FOLLOW_RANGE, 32)
                .add(Attributes.ATTACK_DAMAGE, PULSE_DAMAGE);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "prism_jelly");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public boolean isAngry() {
        return getTarget() != null;
    }

    public boolean isCharging() {
        return charge > 0;
    }

    /** Разозлить на обидчика (удар, разбитый рядом кристалл). */
    public void anger(LivingEntity by) {
        if (by instanceof Player p && (p.isCreative() || p.isSpectator())) return;
        setTarget(by);
        angerTicks = ANGER_TICKS;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && source.getEntity() instanceof LivingEntity le && !(le instanceof PrismJelly)) {
            anger(le);
            for (PrismJelly j : level().getEntitiesOfClass(PrismJelly.class, getBoundingBox().inflate(10), j -> j != this && j.getTarget() == null))
                j.anger(le); // звон расходится: соседи тоже злятся
        }
        return hurt;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (anchor == null) {
            anchor = position();
            height = getY();
        }
        LivingEntity t = getTarget();
        if (t != null && (!t.isAlive() || --angerTicks <= 0 || distanceToSqr(t) > 32 * 32 || t instanceof Player p && (p.isCreative() || p.isSpectator()))) {
            setTarget(null);
            t = null;
            charge = pulse = 0;
        }
        if (cooldown > 0) cooldown--;
        Vec3 spot;
        if (t != null) {
            Vec3 away = position().subtract(t.position()).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : away.normalize();
            spot = t.position().add(away.scale(7.5)).add(0, 3.5, 0);
            getLookControl().setLookAt(t);
            attack(t);
        } else {
            if (random.nextInt(200) == 0) height = anchor.y + random.nextInt(9) - 4;
            angle += 0.008f;
            spot = new Vec3(anchor.x + Math.cos(angle) * 5, height, anchor.z + Math.sin(angle) * 5);
        }
        // толчками, как медуза: в начале каждого «вдоха» — рывок к точке, потом плавное торможение
        Vec3 v = getDeltaMovement().scale(0.93);
        boolean stroke = tickCount % (int) PULSE_PERIOD < 8 && !isCharging() && pulse <= 0;
        if (stroke) {
            Vec3 to = spot.subtract(position());
            if (to.lengthSqr() > 1) to = to.normalize();
            v = v.add(to.scale(DRIFT_SPEED * 0.35)).add(0, 0.012, 0);
        }
        if (!level().noCollision(this, getBoundingBox().move(v.scale(6)))) v = v.add(0, 0.03, 0);
        setDeltaMovement(v);
        if (t == null && v.horizontalDistanceSqr() > 1e-4) {
            float yaw = (float) (Mth.atan2(v.z, v.x) * Mth.RAD_TO_DEG) - 90f;
            setYRot(getYRot() + Mth.wrapDegrees(yaw - getYRot()) * 0.05f);
        }
        yBodyRot = getYRot();
    }

    private void attack(LivingEntity t) {
        if (pulse > 0) {
            if (--pulse == 0) resonance();
            return;
        }
        if (charge > 0) {
            if (--charge == 0) shoot(t);
            return;
        }
        if (cooldown > 0) return;
        double d = distanceTo(t);
        if (d < PULSE_RADIUS) {
            pulse = BossAnims.lead(this, 0.6);
            BossAnims.play(this, "pulse");
            playSound(Reg.sfx("entity.prism_jelly.charge"), 1.2f, 0.7f);
        } else if (hasLineOfSight(t)) {
            charge = CHARGE_TICKS;
            BossAnims.play(this, "charge");
            playSound(Reg.sfx("entity.prism_jelly.charge"), 1.3f, 1f);
            // свет стягивается в сердце колокола
            if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.FANFARE, getBoundingBox().getCenter(), Vec3.ZERO, GLOW, 0.8f);
        }
    }

    /** Веер из трёх осколков-призм в цель. */
    public void shoot(LivingEntity t) {
        cooldown = ATTACK_COOLDOWN + random.nextInt(20);
        BossAnims.play(this, "shoot");
        playSound(Reg.sfx("entity.prism_jelly.shoot"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
        Vec3 from = position().add(0, getBbHeight() * 0.35, 0);
        Vec3 dir = t.getBoundingBox().getCenter().subtract(from).normalize();
        for (int i = -1; i <= 1; i++) {
            Vec3 d = dir.yRot(i * FAN * Mth.DEG_TO_RAD);
            PrismShard s = new PrismShard(level(), this);
            s.setPos(from.x + d.x * 0.8, from.y + d.y * 0.8, from.z + d.z * 0.8);
            s.shoot(d.x, d.y, d.z, 0.9f, 0f);
            level().addFreshEntity(s);
        }
        if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.BURST, from, GLOW, 0.5f);
    }

    /** Резонанс: колокол сжался и ударил звоном — урон, отброс и Тошнота всем рядом. */
    public int resonance() {
        cooldown = ATTACK_COOLDOWN;
        playSound(Reg.sfx("entity.prism_jelly.pulse"), 1.8f, 1f);
        Vec3 c = getBoundingBox().getCenter();
        if (level() instanceof ServerLevel level) {
            Fx.send(level, Fx.Kind.CHORD, c, GLOW, PULSE_RADIUS);
            Fx.send(level, Fx.Kind.SHATTER, c, GLOW, 1.2f);
        }
        int hits = 0;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(PULSE_RADIUS),
                e -> e != this && !(e instanceof PrismJelly) && e.distanceToSqr(c) < PULSE_RADIUS * PULSE_RADIUS)) {
            if (e instanceof Player p && (p.isCreative() || p.isSpectator())) continue;
            if (e.hurt(damageSources().indirectMagic(this, this), PULSE_DAMAGE)) {
                hits++;
                Vec3 push = e.position().subtract(c).multiply(1, 0, 1);
                if (push.lengthSqr() > 1e-4) e.knockback(1.1, -push.x, -push.z);
                e.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0), this);
            }
        }
        return hits;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!level().isClientSide) return;
        int c = GLOW;
        if (random.nextInt(isAngry() ? 2 : 6) == 0) // блёстки с подвесок
            level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), 0x70 << 24 | c), getRandomX(0.5), getY() - 0.2 - random.nextDouble() * 0.6,
                    getRandomZ(0.5), 0, -0.02, 0);
    }

    @Override
    public boolean causeFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {}

    @Override
    public void die(DamageSource source) {
        super.die(source);
        if (level() instanceof ServerLevel level) Fx.send(level, Fx.Kind.SHATTER, getBoundingBox().getCenter(), GLOW, 1.4f);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (anchor != null) {
            tag.putDouble("anchor_x", anchor.x);
            tag.putDouble("anchor_y", anchor.y);
            tag.putDouble("anchor_z", anchor.z);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("anchor_x")) {
            anchor = new Vec3(tag.getDouble("anchor_x"), tag.getDouble("anchor_y"), tag.getDouble("anchor_z"));
            height = anchor.y;
        }
    }

    /** Естественное появление: в воздухе Изнанки (кристальные шпили), в 2…12 блоках над землёй. */
    public static boolean checkSpawn(EntityType<PrismJelly> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        if (!Underside.is(level.getLevel()) || !level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) return false;
        for (int dy = 2; dy <= 12; dy++) if (!level.getBlockState(pos.below(dy)).isAir()) return true;
        return false;
    }

    @Override
    public int getAmbientSoundInterval() {
        return 140;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.prism_jelly.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.prism_jelly.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.prism_jelly.death");
    }
}
