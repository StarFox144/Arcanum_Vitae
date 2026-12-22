package arcanum.mob;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.aura.ChunkAura;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Порченый зверь (13.4): животное в чанке со стадией «Порча» и выше. Агрессивен, здоровья на 50 % больше, чем у
 * исходного животного, при смерти выделяет Скверну в чанк. До вехи «Арт» рисуется моделью коровы с порченой текстурой.
 */
public class CorruptedBeast extends Monster implements GeoEntity {
    // ---------- GeckoLib (п. 4.54): анимации — arcanum.boss.BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        arcanum.boss.BossAnims.register(this, controllers, "corrupted_beast");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    /** Скверна в чанк при смерти. */
    public static final float CORRUPTION_ON_DEATH = 5f;
    /** Здоровье относительно исходного животного. */
    public static final float HEALTH_FACTOR = 1.5f;

    public CorruptedBeast(EntityType<? extends CorruptedBeast> type, Level level) {
        super(type, level);
        this.xpReward = 5;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 15)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.ATTACK_DAMAGE, 3)
                .add(Attributes.FOLLOW_RANGE, 20);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.1, false));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    /** Здоровье по исходному животному: ×1.5 его максимума. */
    public void setHealthFrom(float sourceMaxHealth) {
        var attr = getAttribute(Attributes.MAX_HEALTH);
        if (attr != null) attr.setBaseValue(Math.max(1f, sourceMaxHealth * HEALTH_FACTOR));
        setHealth(getMaxHealth());
    }

    @Override
    public void die(DamageSource source) {
        boolean wasAlive = !isRemoved() && !dead;
        super.die(source);
        if (wasAlive && !level().isClientSide) ChunkAura.addCorruption(level(), blockPosition(), CORRUPTION_ON_DEATH);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.sfx("entity.corrupted_beast.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.corrupted_beast.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.corrupted_beast.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.94f + random.nextFloat() * 0.12f; // п. 4.101: голос записан в своей высоте
    }

    // ---------- прыжок и вой (п. 4.101) ----------

    /** Прыжок на добычу: с 4–9 блоков, когда стоит на земле и видит цель; раз в 5 секунд. */
    public static final double POUNCE_MIN = 4, POUNCE_MAX = 9;
    public static final int POUNCE_COOLDOWN = 100;
    public static final float POUNCE_DAMAGE = 5f;
    /** Вой: впервые раненый ниже половины здоровья зовёт стаю — Скорость II и Сила I на 8 секунд порченым в 12 блоках. */
    public static final double HOWL_RADIUS = 12;
    public static final int HOWL_TICKS = 160;
    private static final int PURPLE = 0xB060E0;
    private int pounceCooldown = 40, pounceTimer = -1, leapTicks = -1, howlRing = -1;
    private boolean howled;

    @Override
    public void aiStep() {
        super.aiStep();
        if (!(level() instanceof net.minecraft.server.level.ServerLevel server)) return;
        if (pounceCooldown > 0) pounceCooldown--;
        if (howlRing >= 0 && tickCount % 2 == 0) { // вой расходится кольцом по земле
            arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.WAVE, position().add(0, 0.1, 0), new net.minecraft.world.phys.Vec3(1 + howlRing * 0.9, 0, 0), PURPLE, 0.6f);
            if (++howlRing > 6) howlRing = -1;
        }
        net.minecraft.world.entity.LivingEntity target = getTarget();
        if (pounceTimer < 0 && leapTicks < 0 && pounceCooldown == 0 && target != null && target.isAlive() && onGround() && hasLineOfSight(target)) {
            double d = distanceTo(target);
            if (d >= POUNCE_MIN && d <= POUNCE_MAX) startPounce();
        }
        if (pounceTimer > 0) {
            if (target != null) getLookControl().setLookAt(target, 60f, 60f);
            if (--pounceTimer == 0) leap(target);
        }
        if (leapTicks >= 0) {
            leapTicks++;
            if (target != null && target.isAlive() && getBoundingBox().inflate(0.5).intersects(target.getBoundingBox())) {
                if (target.hurt(damageSources().mobAttack(this), POUNCE_DAMAGE))
                    target.knockback(0.7, getX() - target.getX(), getZ() - target.getZ());
                server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), target.getX(), target.getY() + 0.8, target.getZ(), 14, 0.3, 0.3, 0.3, 0.06);
                leapTicks = -1;
            } else if ((onGround() && leapTicks > 3) || leapTicks > 30) {
                arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.DUST, position(), getLookAngle(), PURPLE, 0.8f);
                leapTicks = -1;
            }
        }
    }

    /** Присесть для прыжка; толчок — через {@link arcanum.boss.BossAnims#lead} (кадр 0.3 с). Публичный — для игровых тестов. */
    public void startPounce() {
        pounceCooldown = POUNCE_COOLDOWN;
        pounceTimer = arcanum.boss.BossAnims.lead(this, 0.3);
        getNavigation().stop();
        arcanum.boss.BossAnims.play(this, "pounce");
    }

    public boolean leaping() {
        return leapTicks >= 0;
    }

    private void leap(net.minecraft.world.entity.LivingEntity target) {
        net.minecraft.world.phys.Vec3 to = target != null ? target.position().subtract(position()) : getLookAngle().scale(5);
        double len = Math.sqrt(to.x * to.x + to.z * to.z);
        double speed = Math.min(1.25, 0.3 + len * 0.13);
        if (len > 1e-3) setDeltaMovement(to.x / len * speed, 0.5, to.z / len * speed);
        hasImpulse = true;
        leapTicks = 0;
        playSound(arcanum.core.Reg.sfx("entity.corrupted_beast.pounce"), 1.2f, getVoicePitch());
        if (level() instanceof net.minecraft.server.level.ServerLevel server)
            arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.DUST, position(), getLookAngle(), PURPLE, 1f);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !howled && isAlive() && getHealth() < getMaxHealth() * 0.5f && level() instanceof net.minecraft.server.level.ServerLevel server)
            howl(server, source.getEntity() instanceof net.minecraft.world.entity.LivingEntity foe ? foe : null);
        return hurt;
    }

    /** Вой: стая в {@link #HOWL_RADIUS} блоках злится и ускоряется; возвращает, скольких задело (с собой). Публичный — для тестов. */
    public int howl(net.minecraft.server.level.ServerLevel server, net.minecraft.world.entity.LivingEntity foe) {
        howled = true;
        arcanum.boss.BossAnims.play(this, "howl");
        playSound(arcanum.core.Reg.sfx("entity.corrupted_beast.howl"), 3f, getVoicePitch());
        var pack = server.getEntitiesOfClass(CorruptedBeast.class, getBoundingBox().inflate(HOWL_RADIUS), net.minecraft.world.entity.LivingEntity::isAlive);
        for (CorruptedBeast b : pack) {
            b.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, HOWL_TICKS, 1));
            b.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DAMAGE_BOOST, HOWL_TICKS, 0));
            if (foe != null && b != this && b.getTarget() == null) b.setTarget(foe);
            if (b != this) server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), b.getX(), b.getY() + 1, b.getZ(), 8, 0.3, 0.4, 0.3, 0.02);
        }
        howlRing = 0;
        server.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), getX(), getEyeY(), getZ(), 20, 0.2, 0.3, 0.2, 0.08);
        return pack.size();
    }

    public boolean howled() {
        return howled;
    }

    @Override
    public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Howled", howled);
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        howled = tag.getBoolean("Howled");
    }

    /** Бросок с распахнутой пастью или удар лапой наискось (п. 4.114) — у всех, кто видит зверя. */
    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        arcanum.boss.BossAnims.play(this, random.nextInt(5) < 2 ? "claw" : "attack");
        return super.doHurtTarget(target);
    }
}
