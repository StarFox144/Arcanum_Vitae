package arcanum.boss;

import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Пузырь Матери (п. 4.88): переливчатый шар студня, плывёт к цели. Кого коснётся — заключает в себя: держит 2 сек
 * (Левитация — поднимает, Замедление — не уйти), затем лопается — 4 урона и Тошнота. Любой удар по пузырю лопает его
 * без вреда; живёт 10 сек. Модель — GeckoLib (slime_bubble), поймав, пузырь раздувается вокруг пойманного.
 */
public class SlimeBubble extends Mob implements GeoEntity {
    private static final EntityDataAccessor<Boolean> HOLDING = SynchedEntityData.defineId(SlimeBubble.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    @Nullable
    private UUID mother, target, held;
    private int life, holdTicks;
    private float phase, inflate, inflateO;

    public SlimeBubble(EntityType<? extends SlimeBubble> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
        setPersistenceRequired();
        xpReward = 0;
        phase = random.nextFloat() * Mth.TWO_PI;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 1).add(Attributes.MOVEMENT_SPEED, 0).add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    /** Пузырь Матери у точки at, плывёт к target. */
    public static SlimeBubble create(ServerLevel level, MotherOfSlime mother, Vec3 at, @Nullable LivingEntity target) {
        SlimeBubble b = new SlimeBubble(Reg.SLIME_BUBBLE.get(), level);
        b.moveTo(at.x, at.y - 0.5, at.z, mother.getYRot(), 0f);
        b.mother = mother.getUUID();
        b.target = target == null ? null : target.getUUID();
        return b;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(HOLDING, false);
    }

    /** Клиент: насколько раздут вокруг пойманного (0…1). */
    public float inflate(float partialTick) {
        return Mth.lerp(partialTick, inflateO, inflate);
    }

    /** Держит кого-то (клиент раздувает модель). */
    public boolean holding() {
        return entityData.get(HOLDING);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        BossAnims.register(this, controllers, "slime_bubble");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            inflateO = inflate;
            inflate = Mth.approach(inflate, holding() ? 1f : 0f, 0.15f);
            if (random.nextInt(holding() ? 2 : 4) == 0) {
                double r = holding() ? 1.1 : 0.5, a = random.nextDouble() * Mth.TWO_PI, b = random.nextDouble() * Math.PI;
                int c = random.nextBoolean() ? 0xE8C8FF : random.nextBoolean() ? 0xB8FFE8 : 0xFFC8E8;
                level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (150 << 24) | c), getX() + Math.cos(a) * Math.sin(b) * r,
                        getY() + getBbHeight() / 2 + Math.cos(b) * r, getZ() + Math.sin(a) * Math.sin(b) * r, 0, 0.004, 0);
            }
            return;
        }
        if (!(level() instanceof ServerLevel level)) return;
        life++;
        LivingEntity h = heldEntity(level);
        if (h != null) {
            holdTicks++;
            h.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 3, 0, false, false));
            h.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 3, 5, false, false));
            setPos(h.getX(), h.getY() + h.getBbHeight() / 2 - getBbHeight() / 2, h.getZ());
            setDeltaMovement(Vec3.ZERO);
            if (holdTicks >= BossMath.BUBBLE_HOLD) pop(level, true);
            return;
        }
        if (held != null) { // пойманный исчез — лопнуть
            pop(level, false);
            return;
        }
        if (life > BossMath.BUBBLE_LIFE) {
            pop(level, false);
            return;
        }
        LivingEntity t = target == null ? null : (LivingEntity) level.getEntity(target);
        if (t == null || !t.isAlive() || t instanceof Player p && (p.isCreative() || p.isSpectator())) t = nearestFoe(level);
        Vec3 c = position().add(0, getBbHeight() / 2, 0);
        Vec3 drift = Vec3.ZERO;
        if (t != null) {
            target = t.getUUID();
            Vec3 to = t.position().add(0, t.getBbHeight() * 0.55, 0).subtract(c);
            if (to.lengthSqr() > 1e-4) drift = to.normalize().scale(BossMath.BUBBLE_SPEED);
        }
        // покачивается: волна вверх-вниз и чуть вбок
        double bob = Math.sin(life * 0.15 + phase) * 0.03;
        // скорость применит travel() в следующем тике (без тяжести и столкновений — noPhysics)
        setDeltaMovement(drift.add(Math.cos(life * 0.09 + phase) * 0.015, bob, Math.sin(life * 0.09 + phase) * 0.015));
        // поймать первого, кого коснулся
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(0.2), this::catchable)) {
            Vec3 ec = e.position().add(0, e.getBbHeight() / 2, 0);
            if (ec.distanceTo(c) <= BossMath.BUBBLE_CATCH + e.getBbWidth() / 2 + getBbWidth() / 2) {
                grab(level, e);
                break;
            }
        }
    }

    /** Кого пузырь ловит: игроков (не творческих) и чужих существ — не дев, не слизей и не её созданий. */
    private boolean catchable(LivingEntity e) {
        if (e == this || !e.isAlive() || e instanceof SlimeBubble || e instanceof SlimeTendril) return false;
        if (e instanceof Player p) return !p.isSpectator() && !p.isCreative();
        return !(e instanceof SlimeMaiden) && !(e instanceof net.minecraft.world.entity.monster.Slime) && !(e instanceof Echo);
    }

    @Nullable
    private LivingEntity nearestFoe(ServerLevel level) {
        Player best = null;
        double bd = 24 * 24;
        for (Player p : level.players()) {
            if (p.isSpectator() || p.isCreative() || !p.isAlive()) continue;
            double d = p.distanceToSqr(this);
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    @Nullable
    private LivingEntity heldEntity(ServerLevel level) {
        if (held == null) return null;
        Entity e = level.getEntity(held);
        return e instanceof LivingEntity l && l.isAlive() && !l.isRemoved() ? l : null;
    }

    /** Заключить в себя (для тестов — публично). */
    public void grab(ServerLevel level, LivingEntity e) {
        held = e.getUUID();
        holdTicks = 0;
        entityData.set(HOLDING, true);
        e.setDeltaMovement(0, 0.1, 0);
        e.hurtMarked = true;
        level.playSound(null, blockPosition(), SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.HOSTILE, 1.4f, 0.7f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1.2f, 1.4f);
        if (e instanceof Player p) p.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.arcanum.mother_bubble"), true);
    }

    /** Лопнуть: hurt — с уроном пойманному (время вышло), иначе — без вреда (удар, срок, пойманный пропал). */
    public void pop(ServerLevel level, boolean hurt) {
        if (isRemoved()) return;
        LivingEntity h = heldEntity(level);
        if (hurt && h != null) {
            Entity src = mother == null ? null : level.getEntity(mother);
            h.hurt(src instanceof LivingEntity m ? damageSources().mobAttack(m) : damageSources().magic(), BossMath.BUBBLE_DAMAGE);
            h.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 80, 0));
        }
        if (h != null) h.removeEffect(MobEffects.LEVITATION);
        Vec3 c = position().add(0, getBbHeight() / 2, 0);
        Fx.send(level, Fx.Kind.SPLASH, c, new Vec3(0, 0, 0), 0xD8A8F8, holding() ? 1.6f : 0.9f);
        level.sendParticles(ParticleTypes.BUBBLE_POP, c.x, c.y, c.z, holding() ? 24 : 12, 0.5, 0.5, 0.5, 0.02);
        level.playSound(null, blockPosition(), SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, SoundSource.HOSTILE, 2f, 0.8f);
        level.playSound(null, blockPosition(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 1.4f, 1.2f);
        discard();
    }

    /** Любой удар (не от неё самой) лопает пузырь без вреда пойманному. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved()) return false;
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_FALL) || source.is(net.minecraft.tags.DamageTypeTags.IS_DROWNING)) return false;
        Entity by = source.getEntity();
        if (by instanceof SlimeMaiden || by instanceof SlimeTendril) return false;
        if (level() instanceof ServerLevel level) pop(level, false);
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    protected void registerGoals() {
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public boolean shouldShowName() {
        return false;
    }

    /** Её ли пузырь. */
    public boolean of(Entity m) {
        return m.getUUID().equals(mother);
    }

    /** Для тестов. */
    public boolean holds(LivingEntity e) {
        return e.getUUID().equals(held);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Life", life);
        if (mother != null) tag.putUUID("Mother", mother);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        life = tag.getInt("Life");
        if (tag.hasUUID("Mother")) mother = tag.getUUID("Mother");
    }
}
