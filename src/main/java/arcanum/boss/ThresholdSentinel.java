package arcanum.boss;

import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Привратник (19.1; п. 4.86 — своя модель): каменный страж со щитом-плитой и рунным копьём, Страж Порога зовёт их по
 * двое. Пока привратник жив и рядом со Стражем, связь забирает часть урона по Стражу. Ударенный спереди иногда
 * поднимает щит — полторы секунды урон спереди вдвое меньше.
 */
public class ThresholdSentinel extends Monster implements Construct, BossStage.Staged, GeoEntity {
    // ---------- GeckoLib (п. 4.50): анимации — BossAnims, ключевые кадры — tools/GenGeo.py ----------
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "threshold_sentinel");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    private int attackAnim, guard;

    public ThresholdSentinel(EntityType<? extends ThresholdSentinel> type, Level level) {
        super(type, level);
        xpReward = 10;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30)
                .add(Attributes.ATTACK_DAMAGE, 6)
                .add(Attributes.MOVEMENT_SPEED, 0.23)
                .add(Attributes.ARMOR, 6)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5)
                .add(Attributes.FOLLOW_RANGE, 24);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.0, true));
        goalSelector.addGoal(6, new WaterAvoidingRandomStrollGoal(this, 0.6));
        goalSelector.addGoal(7, new LookAtPlayerGoal(this, Player.class, 8f));
        targetSelector.addGoal(1, new HurtByTargetGoal(this, ThresholdGuardian.class, ThresholdSentinel.class));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (attackAnim > 0) attackAnim--;
        if (guard > 0) guard--;
    }

    /** Толчок щитом сильнее обычного удара. */
    public static final double BASH_KNOCKBACK = 0.9;

    /** Щит поднят: урон спереди (по взгляду ±60°) — вдвое меньше. */
    public boolean guarding() {
        return guard > 0;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && source.getSourcePosition() != null && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            net.minecraft.world.phys.Vec3 to = source.getSourcePosition().subtract(position()).multiply(1, 0, 1);
            boolean front = to.lengthSqr() > 1e-4 && to.normalize().dot(net.minecraft.world.phys.Vec3.directionFromRotation(0f, yBodyRot)) > 0.5;
            if (front && guard > 0) {
                amount *= 0.5f;
                playSound(SoundEvents.SHIELD_BLOCK, 1f, 0.6f);
            } else if (front && guard == 0 && random.nextFloat() < 0.35f) {
                guard = 30;
                BossAnims.play(this, "guard");
            }
        }
        return super.hurt(source, amount);
    }

    @Override
    public boolean doHurtTarget(Entity entity) {
        attackAnim = 10;
        level().broadcastEntityEvent(this, (byte) 4);
        // п. 4.114: каждый третий удар — щитом: шаг вперёд и толчок, цель отлетает
        boolean bash = random.nextInt(3) == 0;
        BossAnims.play(this, bash ? "bash" : "attack");
        boolean hit = super.doHurtTarget(entity);
        if (hit && bash && entity instanceof net.minecraft.world.entity.LivingEntity le) {
            le.knockback(BASH_KNOCKBACK, getX() - le.getX(), getZ() - le.getZ());
            playSound(SoundEvents.SHIELD_BLOCK, 0.9f, 0.7f);
        }
        return hit;
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 4) attackAnim = 10;
        else super.handleEntityEvent(id);
    }

    @Override
    public int attackAnimationTick() {
        return attackAnim;
    }

    /** Гибель по ступеням (п. 4.118): колено, копьё в пол — и рассыпается. */
    @Override
    protected void tickDeath() {
        BossStage.tickDeath(this, "threshold_sentinel", (level, t) -> {
            var stone = new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,
                    net.minecraft.world.level.block.Blocks.DEEPSLATE_TILES.defaultBlockState());
            if (t == BossStage.at(0.25)) level.sendParticles(stone, getX(), getY() + 0.1, getZ(), 14, 0.4, 0.05, 0.4, 0.05);
            if (t == BossStage.at(0.8)) {
                arcanum.core.Fx.send(level, arcanum.core.Fx.Kind.SHATTER, position(), net.minecraft.world.phys.Vec3.ZERO, ThresholdGuardian.VIOLET, 1.3f);
                level.sendParticles(stone, getX(), getY() + 0.7, getZ(), 30, 0.45, 0.5, 0.45, 0.12);
            }
            if (t > BossStage.at(0.8) && t % 2 == 0) BossStage.motes(level, position().add(0, 0.4, 0), 0xC090FF, 3, 0.4, 0.04);
        });
    }

    @Override
    public boolean isPickable() {
        return super.isPickable() && !isDeadOrDying();
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return arcanum.core.Reg.sfx("entity.threshold_sentinel.hurt");
    }

    @Override
    protected SoundEvent getDeathSound() {
        return arcanum.core.Reg.sfx("entity.threshold_sentinel.death");
    }
}
