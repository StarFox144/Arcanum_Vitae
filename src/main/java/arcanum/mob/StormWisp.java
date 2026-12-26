package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomFlyingGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;

/**
 * Грозовик (п. 4.75): враждебная тучка с сердцем-молнией. Появляется в грозу под открытым небом и ночью высоко
 * в горах (от Y 100). Держится в 6–9 блоках от цели, на 3 выше её глаз, кружит; заряжается секунду (ядро
 * разгорается, кольца раскручиваются) и бьёт молнией: 4 урона (мокрым — 6), разряд перескакивает ещё на одно
 * существо рядом (2 урона). Молний не боится — удар настоящей молнии его лечит. Умирая, разряжается во все стороны.
 */
public class StormWisp extends Monster implements GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    public static final int CHARGE_TICKS = 20, COOLDOWN = 50;
    public static final float ZAP_DAMAGE = 4f, WET_BONUS = 2f, CHAIN_DAMAGE = 2f;
    public static final double ZAP_RANGE = 16, CHAIN_RANGE = 4, KEEP_DISTANCE = 7.5;
    public static final int COLOR = 0x9AD8FF;
    /** Высота ядра над ногами (в модели — 6.5 пикселя). */
    public static final double CORE_Y = 0.42;

    private int charge, cooldown = COOLDOWN;

    public StormWisp(EntityType<? extends StormWisp> type, Level level) {
        super(type, level);
        moveControl = new FlyingMoveControl(this, 12, true);
        setNoGravity(true);
        xpReward = 8;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 14)
                .add(Attributes.FLYING_SPEED, 0.55)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 2)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "storm_wisp");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        FlyingPathNavigation nav = new FlyingPathNavigation(this, level);
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        nav.setCanPassDoors(true);
        return nav;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(2, new ZapGoal());
        goalSelector.addGoal(6, new WaterAvoidingRandomFlyingGoal(this, 0.7));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 12f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    public boolean isCharging() {
        return charge > 0;
    }

    /** Держаться на расстоянии и стрелять молниями. */
    final class ZapGoal extends Goal {
        ZapGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            LivingEntity t = getTarget();
            return t != null && t.isAlive() && distanceToSqr(t) < ZAP_RANGE * ZAP_RANGE * 2.25;
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void stop() {
            charge = 0;
        }

        @Override
        public void tick() {
            LivingEntity t = getTarget();
            if (t == null) return;
            getLookControl().setLookAt(t, 30f, 30f);
            if (tickCount % 10 == 0) {
                Vec3 away = position().subtract(t.position()).multiply(1, 0, 1);
                away = away.lengthSqr() < 1e-3 ? new Vec3(1, 0, 0) : away.normalize();
                Vec3 side = new Vec3(-away.z, 0, away.x).scale(Math.sin(tickCount * 0.03) * 3); // кружит вокруг цели
                Vec3 spot = t.position().add(away.scale(KEEP_DISTANCE)).add(side).add(0, t.getEyeHeight() + 3 + Math.sin(tickCount * 0.05), 0);
                getMoveControl().setWantedPosition(spot.x, spot.y, spot.z, 1.0);
            }
            if (charge > 0) {
                if (--charge == 0) zap(t);
            } else if (--cooldown <= 0 && hasLineOfSight(t) && distanceTo(t) < ZAP_RANGE) {
                charge = CHARGE_TICKS;
                BossAnims.play(StormWisp.this, "charge");
                playSound(Reg.sfx("entity.storm_wisp.charge"), 1f, 1f);
            }
        }
    }

    /** Удар молнией по цели и перескок на ещё одно существо рядом. Возвращает, попал ли. */
    public boolean zap(LivingEntity target) {
        cooldown = COOLDOWN + random.nextInt(30);
        if (!(level() instanceof ServerLevel level) || !hasLineOfSight(target) || distanceTo(target) > ZAP_RANGE + 2) return false;
        BossAnims.play(this, "zap");
        Vec3 from = position().add(0, CORE_Y, 0), to = target.getBoundingBox().getCenter();
        Fx.send(level, Fx.Kind.ARC, from, to.subtract(from), COLOR, 1f);
        playSound(Reg.sfx("entity.storm_wisp.zap"), 1.4f, 0.9f + random.nextFloat() * 0.2f);
        float damage = ZAP_DAMAGE + (target.isInWaterRainOrBubble() ? WET_BONUS : 0f);
        boolean hit = target.hurt(damageSources().source(DamageTypes.LIGHTNING_BOLT, this), damage);
        LivingEntity next = null;
        double best = CHAIN_RANGE * CHAIN_RANGE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(CHAIN_RANGE),
                e -> e != target && e != this && e.isAlive() && !(e instanceof StormWisp) && !e.isSpectator())) {
            double d = e.distanceToSqr(target);
            if (d < best) {
                best = d;
                next = e;
            }
        }
        if (next != null) {
            Vec3 c = next.getBoundingBox().getCenter();
            Fx.send(level, Fx.Kind.ARC, to, c.subtract(to), COLOR, 1f);
            next.hurt(damageSources().source(DamageTypes.LIGHTNING_BOLT, this), CHAIN_DAMAGE);
        }
        return hit;
    }

    /**
     * Разряд вокруг (п. 4.101): кто подобрался ближе 2.5 блока (кроме грозовиков) — молния в каждого (до четырёх),
     * 2 урона и отбросить; раз в 4 секунды.
     */
    public static final double NOVA_RANGE = 2.5;
    public static final float NOVA_DAMAGE = 2f;
    public static final int NOVA_COOLDOWN = 80;
    private int novaCooldown;

    /** Разрядиться сейчас; возвращает, скольких задело. Публичный — для игровых тестов. */
    public int nova(ServerLevel level) {
        novaCooldown = NOVA_COOLDOWN;
        BossAnims.play(this, "nova");
        playSound(Reg.sfx("entity.storm_wisp.nova"), 1.6f, 0.9f + random.nextFloat() * 0.2f);
        Vec3 from = position().add(0, CORE_Y, 0);
        Fx.send(level, Fx.Kind.BURST, from, COLOR, 0.8f);
        int hit = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(NOVA_RANGE), this::novaPrey)) {
            if (hit >= 4) break;
            Vec3 to = e.getBoundingBox().getCenter();
            Fx.send(level, Fx.Kind.ARC, from, to.subtract(from), COLOR, 0.8f);
            if (e.hurt(damageSources().source(DamageTypes.LIGHTNING_BOLT, this), NOVA_DAMAGE)) {
                e.knockback(0.8, getX() - e.getX(), getZ() - e.getZ());
                hit++;
            }
        }
        return hit;
    }

    private boolean novaPrey(LivingEntity e) {
        return e != this && e.isAlive() && !(e instanceof StormWisp) && !e.isSpectator() && e.distanceToSqr(this) <= (NOVA_RANGE + 0.5) * (NOVA_RANGE + 0.5)
                && !(e instanceof Player p && p.isCreative());
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (novaCooldown > 0) novaCooldown--;
        else if (tickCount % 5 == 0 && getTarget() != null && level() instanceof ServerLevel level
                && !level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(NOVA_RANGE), this::novaPrey).isEmpty()) nova(level);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (source.is(DamageTypeTags.IS_LIGHTNING)) return false; // грозе своя молния не страшна
        return super.hurt(source, amount);
    }

    @Override
    public void thunderHit(ServerLevel level, LightningBolt bolt) {
        heal(getMaxHealth());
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
        if (level() instanceof ServerLevel level) { // разряд во все стороны
            Vec3 from = position().add(0, CORE_Y, 0);
            for (int i = 0; i < 4; i++) {
                double a = Mth.TWO_PI * (i + random.nextDouble() * 0.5) / 4;
                Vec3 d = new Vec3(Math.cos(a) * 2.5, -0.5 - random.nextDouble(), Math.sin(a) * 2.5);
                Fx.send(level, Fx.Kind.ARC, from, d, COLOR, 0.6f);
            }
            Fx.send(level, Fx.Kind.BURST, from, COLOR, 1f);
        }
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (!level().isClientSide) return;
        if (random.nextInt(isCharging() ? 2 : 10) == 0) {
            level().addParticle(arcanum.core.Fx.spark(0xBFE4FF, 1f), getRandomX(0.6), getY() + CORE_Y + (random.nextDouble() - 0.5) * 0.6, getRandomZ(0.6),
                    (random.nextDouble() - 0.5) * 0.1, (random.nextDouble() - 0.5) * 0.1, (random.nextDouble() - 0.5) * 0.1);
        }
        if (random.nextInt(isCharging() ? 4 : 40) == 0) { // мелкий разряд из ядра
            double a = random.nextDouble() * Mth.TWO_PI;
            Vec3 d = new Vec3(Math.cos(a), (random.nextDouble() - 0.7) * 1.2, Math.sin(a)).scale(0.6 + random.nextDouble() * 0.6);
            level().addParticle(ColorParticleOption.create(Reg.BOLT_FX.get(), 0x38 << 24 | COLOR), true, getX(), getY() + CORE_Y, getZ(), d.x, d.y, d.z);
        }
    }

    /**
     * Естественное появление — по правилам монстров и под открытым небом: в грозу где угодно, иначе только высоко
     * (от Y 100) — в горах ночью.
     */
    public static boolean checkSpawn(EntityType<StormWisp> type, ServerLevelAccessor level, MobSpawnType reason, BlockPos pos, RandomSource rnd) {
        if (!Monster.checkMonsterSpawnRules(type, level, reason, pos, rnd)) return false;
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        return level.canSeeSky(pos) && (arcanum.event.WorldEvents.stormy(level.getLevel()) || pos.getY() >= 100);
    }

    @Override
    public int getAmbientSoundInterval() {
        return 160;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return Reg.sfx("entity.storm_wisp.ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return Reg.sfx("entity.storm_wisp.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return Reg.sfx("entity.storm_wisp.death");
    }
}
