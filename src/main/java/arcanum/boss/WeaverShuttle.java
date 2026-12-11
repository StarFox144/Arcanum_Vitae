package arcanum.boss;

import arcanum.boss.logic.WeaverMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Челнок Ткача (п. 4.87): золотой челнок на нити. Летит 0.7 блока за тик в самого дальнего игрока, через 18 блоков
 * (или от стены, или задев цель) поворачивает и возвращается в руку Ткача — задевает и на обратном пути, каждого
 * раз. Попал — 5 урона магией и Замедление II. Челнок можно отбить ударом (он в теге redirectable_projectile) —
 * тогда он летит в Ткача: 30 урона мимо щита и 3 сек без плетения. Виден частицами и нитью к руке Ткача.
 */
public class WeaverShuttle extends AbstractHurtingProjectile {
    private static final EntityDataAccessor<Boolean> BACK = SynchedEntityData.defineId(WeaverShuttle.class, EntityDataSerializers.BOOLEAN);
    private static final int GOLD = 0xF8D860;
    @Nullable
    private UUID weaver;
    private int life;
    private double flown;
    private final Set<UUID> hit = new HashSet<>();

    public WeaverShuttle(EntityType<? extends WeaverShuttle> type, Level level) {
        super(type, level);
        accelerationPower = 0;
    }

    public WeaverShuttle(Level level, WorldWeaver owner, LivingEntity target) {
        this(Reg.WEAVER_SHUTTLE.get(), level);
        setOwner(owner);
        weaver = owner.getUUID();
        Vec3 from = owner.handPos();
        setPos(from.x, from.y, from.z);
        setDeltaMovement(target.getBoundingBox().getCenter().subtract(from).normalize().scale(WeaverMath.SHUTTLE_SPEED));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BACK, false);
    }

    /** Отбит игроком: летит в Ткача. */
    public boolean deflected() {
        return getOwner() instanceof Player;
    }

    /** Возвращается к Ткачу. */
    public boolean returning() {
        return entityData.get(BACK);
    }

    public void turnBack() {
        entityData.set(BACK, true);
    }

    /** Бросил ли его этот Ткач. */
    public boolean thrownBy(WorldWeaver w) {
        return w.getUUID().equals(weaver);
    }

    @Nullable
    public WorldWeaver weaver() {
        return weaver != null && level() instanceof ServerLevel level && level.getEntity(weaver) instanceof WorldWeaver w && w.isAlive() ? w : null;
    }

    @Override
    public void tick() {
        if (!level().isClientSide) {
            if (++life > WeaverMath.SHUTTLE_LIFE) {
                discard();
                return;
            }
            WorldWeaver w = weaver();
            Vec3 v = getDeltaMovement();
            if (deflected()) {
                // отбитый — доворачивает в Ткача (попасть рукой точно не нужно); у самого Ткача бьёт сразу — луч
                // попадания, начатый внутри его коробки, коробку не засчитывает
                if (w != null && w.getBoundingBox().inflate(0.6).contains(position()) && level() instanceof ServerLevel sl) {
                    w.struckByShuttle(sl, this, getOwner());
                    burst(sl);
                    discard();
                    return;
                }
                if (w != null) {
                    Vec3 want = w.getBoundingBox().getCenter().subtract(position()).normalize().scale(0.9);
                    setDeltaMovement(v.scale(0.6).add(want.scale(0.4)).normalize().scale(0.9));
                }
            } else if (!returning()) {
                flown += v.length();
                if (WeaverMath.shuttleTurns(flown, life)) turnBack();
            } else {
                if (w == null) {
                    discard();
                    return;
                }
                Vec3 to = w.handPos().subtract(position());
                if (to.length() < 1.3) { // поймал
                    w.setShuttleOut(false);
                    discard();
                    return;
                }
                Vec3 want = to.normalize().scale(WeaverMath.SHUTTLE_SPEED * 1.15);
                setDeltaMovement(v.scale(0.5).add(want.scale(0.5)).normalize().scale(WeaverMath.SHUTTLE_SPEED * 1.15));
            }
            hurtMarked = true;
            // нить от руки Ткача до челнока
            if (w != null && !deflected() && life % 3 == 0 && level() instanceof ServerLevel level) {
                Vec3 hand = w.handPos();
                Fx.send(level, Fx.Kind.RAY, hand, position().add(0, 0.3, 0).subtract(hand), 0xE8C870, 0.18f);
            }
        } else {
            Vec3 at = position().add(0, 0.3, 0);
            level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (235 << 24) | GOLD), at.x, at.y, at.z, 0, 0, 0);
            // след: три гаснущих огонька позади — челнок виден и на быстром лёте
            Vec3 back = getDeltaMovement();
            for (int k = 1; k <= 3; k++) {
                Vec3 t = at.subtract(back.scale(k * 0.33));
                level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), ((200 - k * 50) << 24) | GOLD), t.x, t.y, t.z, 0, 0, 0);
            }
            // челнок вертится: две искры по кругу вокруг оси полёта
            Vec3 d = getDeltaMovement().lengthSqr() < 1e-6 ? new Vec3(0, 0, 1) : getDeltaMovement().normalize();
            Vec3 side = d.cross(new Vec3(0, 1, 0));
            if (side.lengthSqr() < 1e-4) side = new Vec3(1, 0, 0);
            side = side.normalize();
            Vec3 up = side.cross(d).normalize();
            double a = tickCount * 0.9;
            for (int k = 0; k < 2; k++) {
                double b = a + k * Math.PI;
                Vec3 p = at.add(side.scale(Math.cos(b) * 0.35)).add(up.scale(Math.sin(b) * 0.35));
                level().addParticle(ColorParticleOption.create(Reg.SPARK_FX.get(), (230 << 24) | (k == 0 ? 0xFFF4C0 : GOLD)), p.x, p.y, p.z, 0, 0, 0);
            }
            if (random.nextInt(3) == 0) level().addParticle(ParticleTypes.END_ROD, at.x, at.y, at.z,
                    (random.nextDouble() - 0.5) * 0.03, (random.nextDouble() - 0.5) * 0.03, (random.nextDouble() - 0.5) * 0.03);
        }
        super.tick();
    }

    @Override
    protected boolean shouldBurn() {
        return false;
    }

    @Override
    protected ParticleOptions getTrailParticle() {
        return ColorParticleOption.create(Reg.GLOW_FX.get(), (110 << 24) | GOLD);
    }

    @Override
    protected float getInertia() {
        return 1f;
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public float getPickRadius() {
        return 0.8f;
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        if (e instanceof WeaverShuttle) return false;
        if (deflected()) return e instanceof WorldWeaver && super.canHitEntity(e);
        if (e instanceof WorldWeaver || (e instanceof Echo x && x.echo()) || hit.contains(e.getUUID())) return false;
        if (e instanceof Player p && (p.isSpectator() || p.getAbilities().invulnerable)) return false;
        return e instanceof LivingEntity && super.canHitEntity(e);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (level().isClientSide || !(level() instanceof ServerLevel level)) return;
        Entity e = result.getEntity();
        if (deflected()) {
            if (e instanceof WorldWeaver w) w.struckByShuttle(level, this, getOwner());
            burst(level);
            discard();
            return;
        }
        if (!(e instanceof LivingEntity le) || !hit.add(e.getUUID())) return;
        WorldWeaver w = weaver();
        le.hurt(damageSources().indirectMagic(this, w), WeaverMath.SHUTTLE_DAMAGE);
        le.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, WeaverMath.SHUTTLE_SLOW, 1));
        level.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 0.3, getZ(), 6, 0.15, 0.15, 0.15, 0.08);
        level.playSound(null, blockPosition(), SoundEvents.TRIDENT_HIT, SoundSource.HOSTILE, 1f, 1.3f);
        turnBack();
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        if (level().isClientSide || !(level() instanceof ServerLevel level)) return;
        if (deflected()) {
            burst(level);
            discard();
            return;
        }
        // о стену — назад; на обратном пути челнок идёт сквозь (его тянет нить)
        if (!returning()) {
            turnBack();
            level.playSound(null, blockPosition(), SoundEvents.TRIDENT_HIT_GROUND, SoundSource.HOSTILE, 1f, 1.2f);
        }
    }

    private void burst(ServerLevel level) {
        level.sendParticles(ColorParticleOption.create(Reg.GLOW_FX.get(), (220 << 24) | GOLD), getX(), getY() + 0.3, getZ(), 12, 0.3, 0.3, 0.3, 0.06);
        level.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 0.3, getZ(), 8, 0.1, 0.1, 0.1, 0.1);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 1f, 0.8f);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Life", life);
        tag.putDouble("Flown", flown);
        tag.putBoolean("Back", returning());
        if (weaver != null) tag.putUUID("Weaver", weaver);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        life = tag.getInt("Life");
        flown = tag.getDouble("Flown");
        entityData.set(BACK, tag.getBoolean("Back"));
        weaver = tag.hasUUID("Weaver") ? tag.getUUID("Weaver") : null;
    }
}
