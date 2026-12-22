package arcanum.mob;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.warp.Warp;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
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
 * Шепчущий (13.4): приходит ночью в чанки с r &gt; 0.6 и по событию Помутнения «Явление». Невидим без Монокля
 * (решает рендер на клиенте), удар даёт +1 временное Помутнение (14.1). С рассветом под открытым небом растворяется.
 */
public class Whisperer extends Monster implements GeoEntity {
    // ---------- GeckoLib (п. 4.54): анимации — arcanum.boss.BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        arcanum.boss.BossAnims.register(this, controllers, "whisperer");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    public static final int WARP_PER_HIT = 1;

    public Whisperer(EntityType<? extends Whisperer> type, Level level) {
        super(type, level);
        this.xpReward = 8;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 16)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.ATTACK_DAMAGE, 2)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new FloatGoal(this));
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, false));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        arcanum.boss.BossAnims.play(this, random.nextBoolean() ? "attack" : "rake"); // правой сверху или левой наотмашь (п. 4.114)
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof ServerPlayer player) Warp.addEvent(player, WARP_PER_HIT);
        return hit;
    }

    // ---------- шаг за спину и проклятие шёпотом (п. 4.101) ----------

    /** Ударили — с шансом 50 % тает дымом и возникает в 2 блоках за спиной обидчика; не чаще раза в 5 секунд. */
    public static final float BLINK_CHANCE = 0.5f;
    public static final int BLINK_COOLDOWN = 100;
    /** Проклятие: цель в 3–10 блоках на виду — тянет к ней ладони и шепчет; на толчке ладоней (0.72 с) Тошнота 6 с и Слабость 5 с. */
    public static final double CURSE_MIN = 3, CURSE_MAX = 10;
    public static final int CURSE_COOLDOWN = 200, CURSE_DELAY = 17;
    private static final int VIOLET = 0xB088FF;
    private int blinkCooldown, curseCooldown = 80, curseTimer = -1;
    private net.minecraft.world.entity.LivingEntity cursed;

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && isAlive() && blinkCooldown == 0 && source.getEntity() instanceof net.minecraft.world.entity.LivingEntity foe
                && random.nextFloat() < BLINK_CHANCE) blinkBehind(foe);
        return hurt;
    }

    /** Возникнуть за спиной {@code foe}; false — там нет места. Публичный — для игровых тестов. */
    public boolean blinkBehind(net.minecraft.world.entity.LivingEntity foe) {
        if (!(level() instanceof ServerLevel server)) return false;
        net.minecraft.world.phys.Vec3 look = foe.getLookAngle();
        net.minecraft.world.phys.Vec3 back = new net.minecraft.world.phys.Vec3(-look.x, 0, -look.z);
        if (back.lengthSqr() < 1e-4) back = new net.minecraft.world.phys.Vec3(0, 0, 1);
        back = back.normalize();
        for (double dist : new double[]{2.0, 1.5, 2.6}) {
            net.minecraft.world.phys.Vec3 to = foe.position().add(back.scale(dist));
            net.minecraft.world.phys.Vec3 from = position();
            if (!randomTeleport(to.x, to.y, to.z, false)) continue;
            blinkCooldown = BLINK_COOLDOWN;
            server.sendParticles(ParticleTypes.LARGE_SMOKE, from.x, from.y + 1, from.z, 14, 0.25, 0.6, 0.25, 0.02);
            arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.TELEPORT, position(), VIOLET, 0.6f);
            playSound(arcanum.core.Reg.sfx("entity.whisperer.blink"), 1f, getVoicePitch());
            lookAt(foe, 360f, 360f);
            setYHeadRot(getYRot());
            arcanum.boss.BossAnims.play(this, "appear"); // разворачивается из нити дыма (п. 4.114)
            return true;
        }
        return false;
    }

    /** Начать проклятие на {@code target}. Публичный — для игровых тестов. */
    public void startCurse(net.minecraft.world.entity.LivingEntity target) {
        cursed = target;
        curseCooldown = CURSE_COOLDOWN;
        curseTimer = CURSE_DELAY;
        getNavigation().stop();
        arcanum.boss.BossAnims.play(this, "curse");
        playSound(arcanum.core.Reg.sfx("entity.whisperer.curse"), 1.4f, getVoicePitch());
    }

    private void curse(ServerLevel server, net.minecraft.world.entity.LivingEntity target) {
        if (target == null || !target.isAlive() || distanceTo(target) > CURSE_MAX + 2) return;
        target.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.CONFUSION, 120, 0), this);
        target.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WEAKNESS, 100, 0), this);
        // шёпот тянется к цели: огоньки по линии от ладони
        net.minecraft.world.phys.Vec3 a = getEyePosition(), b = target.getEyePosition();
        for (int k = 0; k <= 10; k++) {
            net.minecraft.world.phys.Vec3 p = a.lerp(b, k / 10.0);
            server.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(arcanum.core.Reg.GLOW_FX.get(), (170 << 24) | VIOLET),
                    p.x, p.y, p.z, 1, 0.05, 0.05, 0.05, 0);
        }
        server.sendParticles(ParticleTypes.ENCHANT, b.x, b.y, b.z, 16, 0.3, 0.3, 0.3, 0.6);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level() instanceof ServerLevel s && isAlive()) {
            if (blinkCooldown > 0) blinkCooldown--;
            if (curseCooldown > 0) curseCooldown--;
            var target = getTarget();
            if (curseTimer < 0 && curseCooldown == 0 && target != null && target.isAlive() && hasLineOfSight(target)) {
                double d = distanceTo(target);
                if (d >= CURSE_MIN && d <= CURSE_MAX) startCurse(target);
            }
            if (curseTimer > 0) {
                if (cursed != null) getLookControl().setLookAt(cursed, 60f, 60f);
                if (--curseTimer == 0) {
                    curse(s, cursed);
                    curseTimer = -1;
                    cursed = null;
                }
            }
        }
        if (level() instanceof ServerLevel server && tickCount % 20 == 0 && server.isDay() && server.canSeeSky(blockPosition())) {
            server.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 1, getZ(), 8, 0.3, 0.5, 0.3, 0.02);
            discard();
        } else if (level().isClientSide && random.nextInt(30) == 0) {
            // Едва заметный след для тех, кто без Монокля.
            level().addParticle(ParticleTypes.SMOKE, getRandomX(0.4), getY() + 1.6, getRandomZ(0.4), 0, 0.01, 0);
        }
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return arcanum.core.Reg.WHISPERER_AMBIENT.get();
    }

    /** Прежний шёпот записан выше — играет в своей высоте, а не в голосе (п. 4.101). */
    @Override
    public void playAmbientSound() {
        playSound(getAmbientSound(), getSoundVolume(), 0.5f + random.nextFloat() * 0.2f);
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.whisperer.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.whisperer.death");
    }

    @Override
    public float getVoicePitch() {
        return 0.94f + random.nextFloat() * 0.12f; // п. 4.101: голос записан в своей высоте
    }
}
