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
        arcanum.boss.BossAnims.play(this, "attack");
        boolean hit = super.doHurtTarget(target);
        if (hit && target instanceof ServerPlayer player) Warp.addEvent(player, WARP_PER_HIT);
        return hit;
    }

    @Override
    public void aiStep() {
        super.aiStep();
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
        return 0.5f + random.nextFloat() * 0.2f;
    }
}
