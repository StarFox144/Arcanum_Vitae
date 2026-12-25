package arcanum.boss;

import arcanum.boss.logic.MageMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.UUID;

/**
 * Зеркальный двойник Безумного мага (п. 4.140): та же модель, но посох в левой руке — как в зеркале. Стоит на месте и колдует
 * вместе с хозяином; от любого удара разлетается осколками и ранит тех, кто рядом. Без хозяина исчезает, в мире не сохраняется.
 */
public class MageDouble extends Monster implements BossAnims.Posed, GeoEntity {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    @Nullable
    private UUID mage;

    public MageDouble(EntityType<? extends MageDouble> type, Level level) {
        super(type, level);
        xpReward = 0;
        setNoGravity(true);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 1).add(Attributes.MOVEMENT_SPEED, 0).add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    @Override
    protected void registerGoals() {}

    public void setMage(MadMage owner) {
        mage = owner.getUUID();
        setTarget(owner.getTarget());
    }

    public boolean serves(MadMage owner) {
        return owner.getUUID().equals(mage);
    }

    @Nullable
    private MadMage master() {
        return mage != null && level() instanceof ServerLevel level && level.getEntity(mage) instanceof MadMage m && m.isAlive() ? m : null;
    }

    @Override
    public void tick() {
        super.tick();
        setDeltaMovement(Vec3.ZERO);
        if (level().isClientSide) return;
        MadMage m = master();
        if (m == null || !m.mirrored()) {
            vanish();
            return;
        }
        LivingEntity target = m.getTarget();
        if (target == null) return;
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (isRemoved() || !(level() instanceof ServerLevel level) || source.getEntity() instanceof MadMage || source.getEntity() instanceof MageDouble) return false;
        shatter(level);
        return true;
    }

    /** Ложный: осколки зеркала во все стороны. */
    private void shatter(ServerLevel level) {
        Vec3 at = position();
        discard(); // раньше урона, чтобы осколки не разбили его второй раз
        Fx.send(level, Fx.Kind.SHATTER, at, Vec3.ZERO, 0xD8E4F8, 1.8f);
        Fx.send(level, Fx.Kind.HIT, at.add(0, 1.3, 0), new Vec3(0, -1, 0), MadMage.VIOLET, 1.6f);
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.shatter"), SoundSource.HOSTILE, 1.6f, 0.95f + random.nextFloat() * 0.1f);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(MageMath.SHATTER_RADIUS, 2.5, MageMath.SHATTER_RADIUS), MadMage::foe))
            if (e.position().subtract(at).horizontalDistance() <= MageMath.SHATTER_RADIUS) e.hurt(damageSources().indirectMagic(this, this), MageMath.SHATTER_DAMAGE);
    }

    /** Исчезает без вреда: настоящего нашли или время вышло. */
    public void vanish() {
        if (level() instanceof ServerLevel level) level.sendParticles(Fx.mote(MadMage.VIOLET, 0.8f), getX(), getY() + 1.2, getZ(), 12, 0.35, 0.7, 0.35, 0.03);
        discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (mage != null) tag.putUUID("Mage", mage);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        mage = tag.hasUUID("Mage") ? tag.getUUID("Mage") : null;
    }

    // ---------- GeckoLib ----------

    @Nullable
    @Override
    public String pose() {
        return null;
    }

    @Override
    public double pace() {
        return 1;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "mage_double");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }
}
