package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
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

/**
 * Скат Изнанки (п. 4.75): огромный плоский летун между островами Изнанки. Широкими кругами парит вокруг своей
 * точки, меняя радиус, высоту и направление; волной идут крылья. Нейтрален: ударили — пикирует на обидчика
 * (6 урона и Тьма на 4 секунды), после удара набирает высоту, кружит над ним и пикирует снова, пока не остынет
 * (20 секунд). Появляется возле игроков в Изнанке, над открытой пустотой (см. {@link Fauna}).
 */
public class VoidRay extends FlyingMob implements GeoEntity {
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

    public boolean isDiving() {
        return diveTicks > 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && source.getEntity() instanceof LivingEntity le && !(le instanceof VoidRay)
                && !(le instanceof Player p && (p.getAbilities().instabuild || p.isSpectator()))) {
            setTarget(le);
            angerTicks = ANGER_TICKS;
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
            target.addEffect(new MobEffectInstance(MobEffects.DARKNESS, DARKNESS_TICKS, 0), this);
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
