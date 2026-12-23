package arcanum.mob;

import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.TimeUtil;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.EnumSet;
import java.util.UUID;

/**
 * Звери дальних земель (п. 4.102): общее у медовика, скарабея, оленя и цапли. Модель на GeckoLib, свой голос
 * («entity.&lt;имя&gt;.*»), гнев как у белого медведя (ударили — злится на обидчика 20–39 секунд, стадо подхватывает),
 * приёмы по таймеру: startMove ставит анимацию и держит зверя на месте, moveTick получает оставшиеся тики.
 * Рывок (ram) общий: замах на месте, потом бросок по прямой — первого на пути бьёт и подбрасывает.
 */
public abstract class WildAnimal extends Animal implements GeoEntity, NeutralMob {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private static final UniformInt ANGER = TimeUtil.rangeOfSeconds(20, 39);

    private int angerTime;
    @Nullable
    private UUID angerTarget;
    /** Текущий приём и сколько тиков ему осталось. */
    @Nullable
    private String move;
    private int moveTicks;
    /** Рывок: направление броска и задет ли уже кто-то. */
    @Nullable
    private Vec3 ramDir;
    private boolean ramHit;

    protected WildAnimal(EntityType<? extends Animal> type, Level level) {
        super(type, level);
    }

    /** Имя модели, анимаций и звуков. */
    protected abstract String beastName();

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, beastName());
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    // ---------- гнев ----------

    @Override
    public void startPersistentAngerTimer() {
        setRemainingPersistentAngerTime(ANGER.sample(random));
    }

    @Override
    public void setRemainingPersistentAngerTime(int time) {
        angerTime = time;
    }

    @Override
    public int getRemainingPersistentAngerTime() {
        return angerTime;
    }

    @Override
    public void setPersistentAngerTarget(@Nullable UUID target) {
        angerTarget = target;
    }

    @Nullable
    @Override
    public UUID getPersistentAngerTarget() {
        return angerTarget;
    }

    /** Разозлить на цель сразу (обидели детёныша, тест). */
    public void provoke(LivingEntity by) {
        setTarget(by);
        setLastHurtByMob(by);
        setPersistentAngerTarget(by.getUUID());
        startPersistentAngerTimer();
    }

    // ---------- приёмы ----------

    /** Занят приёмом: стоит, не бродит. */
    public boolean busy() {
        return move != null;
    }

    @Nullable
    public String move() {
        return move;
    }

    /** Начать приём: анимация с тем же именем, таймер, остановка. */
    public void startMove(String name, int ticks) {
        if (isVehicle()) return; // под седоком приёмы ведёт сам зверь (FrostStag)
        move = name;
        moveTicks = ticks;
        getNavigation().stop();
        BossAnims.play(this, name);
    }

    /** Прервать приём (ранен, упал в воду). */
    protected void endMove() {
        if (move == null) return;
        String m = move;
        move = null;
        moveTicks = 0;
        ramDir = null;
        moveEnd(m);
    }

    /** Тик приёма; t — сколько тиков осталось, считая этот (от ticks до 1). */
    protected void moveTick(String move, int t) {
    }

    protected void moveEnd(String move) {
    }

    /** Держит зверя на месте, пока идёт приём (кроме рывка — там он сам задаёт скорость). */
    protected final class BusyGoal extends Goal {
        public BusyGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
        }

        @Override
        public boolean canUse() {
            return busy();
        }

        @Override
        public void tick() {
            getNavigation().stop();
            LivingEntity t = getTarget();
            if (t != null && ramDir == null) getLookControl().setLookAt(t, 30f, 30f);
        }
    }

    /**
     * Рывок (общий приём скарабея и оленя): windup тиков замах на месте мордой к цели, потом dash тиков бросок со
     * скоростью speed по прямой; первого не своего на пути — damage, отброс и подброс; стена обрывает бросок.
     */
    public void startRam(LivingEntity target, int windup, int dash) {
        ramHit = false;
        ramDir = null;
        startMove("ram", windup + dash);
        lookAt(target, 360f, 30f);
        playVoice("ram", 1.4f);
    }

    /** Тик рывка; вызывается из moveTick наследника. */
    protected void ramTick(int t, int dash, double speed, float damage, double knock) {
        LivingEntity target = getTarget();
        if (t > dash) { // замах: на месте, мордой к цели
            setDeltaMovement(getDeltaMovement().multiply(0, 1, 0));
            if (target != null) lookAt(target, 360f, 30f);
            return;
        }
        if (ramDir == null) {
            Vec3 to = target != null ? target.position().subtract(position()) : Vec3.directionFromRotation(0, getYRot());
            ramDir = new Vec3(to.x, 0, to.z).lengthSqr() < 1e-4 ? Vec3.directionFromRotation(0, getYRot()) : new Vec3(to.x, 0, to.z).normalize();
            setYRot((float) (Mth.atan2(ramDir.z, ramDir.x) * Mth.RAD_TO_DEG) - 90f);
            yBodyRot = getYRot();
            yHeadRot = getYRot();
            if (level() instanceof ServerLevel server)
                arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.DASH, position().add(0, 0.4, 0), ramDir.scale(dash * speed), ramColor(), 1f);
        }
        if (horizontalCollision && t < dash - 2) {
            endMove();
            return;
        }
        setDeltaMovement(ramDir.x * speed, getDeltaMovement().y, ramDir.z * speed);
        if (ramHit) return;
        for (LivingEntity e : level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(0.4),
                e -> e != this && e.isAlive() && e.getClass() != getClass()
                        && !(e instanceof Player p && (p.isCreative() || p.isSpectator())))) {
            if (e.hurt(damageSources().mobAttack(this), damage)) {
                e.knockback(knock, -ramDir.x, -ramDir.z);
                e.push(0, 0.35, 0);
                e.hurtMarked = true;
                ramHit = true;
                playVoice("ram_hit", 1.2f);
                if (level() instanceof ServerLevel server)
                    arcanum.core.Fx.send(server, arcanum.core.Fx.Kind.SLAM, e.position(), ramColor(), 0.6f);
                break;
            }
        }
        if (ramHit) setDeltaMovement(getDeltaMovement().multiply(0.3, 1, 0.3));
    }

    /** Цвет следа рывка. */
    protected int ramColor() {
        return 0xE8DCC0;
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (move != null) {
            int t = moveTicks--;
            moveTick(move, t);
            if (move != null && moveTicks <= 0) endMove();
        }
        if (level() instanceof ServerLevel server) updatePersistentAnger(server, true);
    }

    // ---------- голос ----------

    protected SoundEvent voice(String what) {
        return Reg.sfx("entity." + beastName() + "." + what);
    }

    /** Звук приёма (громкость vol, высота — голос зверя). */
    public void playVoice(String what, float vol) {
        playSound(voice(what), vol, getVoicePitch());
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return voice("ambient");
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return voice("hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return voice("death");
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(voice("step"), 0.45f, 0.9f + random.nextFloat() * 0.2f);
    }

    @Override
    public float getVoicePitch() {
        return isBaby() ? 1.4f + random.nextFloat() * 0.1f : 0.94f + random.nextFloat() * 0.12f;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        addPersistentAngerSaveData(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        readPersistentAngerSaveData(level(), tag);
    }

    /** Цель жива и в пределах dist по прямой видимости. */
    protected boolean targetWithin(double min, double max) {
        LivingEntity t = getTarget();
        if (t == null || !t.isAlive()) return false;
        double d = distanceTo(t);
        return d >= min && d <= max && hasLineOfSight(t);
    }
}
