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
        return 0.7f + random.nextFloat() * 0.2f;
    }

    /** Бросок с распахнутой пастью — у всех, кто видит зверя. */
    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        arcanum.boss.BossAnims.play(this, "attack");
        return super.doHurtTarget(target);
    }
}
