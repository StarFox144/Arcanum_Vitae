package arcanum.boss;

import arcanum.boss.logic.BossMath;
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
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Нота Хора (п. 4.85): светящийся сгусток звука цвета голоса. Летит 0.42 блока за тик и доворачивает к цели,
 * через 5 сек гаснет. Попала — 4 урона магией и след голоса: Глушитель — 2 сек без печатей, Вестник — Тьма,
 * Целитель — Замедление. Ноту можно отбить ударом (как огненный шар) — тогда она летит по взгляду отбившего и бьёт
 * голос Хора вдвое. Видна только частицами (рендерер пустой).
 */
public class ChoirNote extends AbstractHurtingProjectile {
    private static final EntityDataAccessor<Integer> VOICE = SynchedEntityData.defineId(ChoirNote.class, EntityDataSerializers.INT);
    @Nullable
    private UUID target;
    private int life;

    public ChoirNote(EntityType<? extends ChoirNote> type, Level level) {
        super(type, level);
        accelerationPower = 0;
    }

    public ChoirNote(Level level, ChoirSinger owner, LivingEntity target) {
        this(Reg.CHOIR_NOTE.get(), level);
        setOwner(owner);
        entityData.set(VOICE, owner.voice().ordinal());
        Vec3 from = owner.getEyePosition().add(owner.getLookAngle().scale(0.6));
        setPos(from.x, from.y - 0.2, from.z);
        this.target = target.getUUID();
        setDeltaMovement(target.getEyePosition().subtract(position()).normalize().scale(BossMath.NOTE_SPEED));
    }

    /** п. 4.97: осколок витража — нота цвета voice из точки from (владелец — живой голос Хора). */
    public ChoirNote(Level level, ChoirSinger owner, Vec3 from, LivingEntity target, ChoirSinger.Voice voice) {
        this(Reg.CHOIR_NOTE.get(), level);
        setOwner(owner);
        entityData.set(VOICE, voice.ordinal());
        setPos(from.x, from.y, from.z);
        this.target = target.getUUID();
        setDeltaMovement(target.getEyePosition().subtract(from).normalize().scale(BossMath.NOTE_SPEED));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(VOICE, 0);
    }

    public ChoirSinger.Voice voice() {
        return ChoirSinger.Voice.values()[Math.floorMod(entityData.get(VOICE), ChoirSinger.Voice.values().length)];
    }

    /** Отбита игроком: летит обратно и бьёт голоса. */
    public boolean deflected() {
        return getOwner() instanceof Player;
    }

    @Override
    public void tick() {
        if (!level().isClientSide) {
            if (++life > BossMath.NOTE_LIFE) {
                discard();
                return;
            }
            if (!deflected() && target != null && level() instanceof ServerLevel level && level.getEntity(target) instanceof LivingEntity t && t.isAlive()) {
                Vec3 want = t.getEyePosition().subtract(0, 0.3, 0).subtract(position()).normalize().scale(BossMath.NOTE_SPEED);
                Vec3 v = getDeltaMovement();
                setDeltaMovement(v.scale(1 - BossMath.NOTE_TURN).add(want.scale(BossMath.NOTE_TURN)).normalize().scale(BossMath.NOTE_SPEED));
                hurtMarked = true;
            }
        } else {
            int c = voice().tint & 0xFFFFFF;
            level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (230 << 24) | c), getX(), getY() + 0.15, getZ(), 0, 0, 0);
            if (random.nextInt(2) == 0) level().addParticle(ParticleTypes.END_ROD, getX(), getY() + 0.15, getZ(),
                    (random.nextDouble() - 0.5) * 0.04, (random.nextDouble() - 0.5) * 0.04, (random.nextDouble() - 0.5) * 0.04);
        }
        super.tick();
    }

    @Override
    protected boolean shouldBurn() {
        return false;
    }

    @Override
    protected ParticleOptions getTrailParticle() {
        return ColorParticleOption.create(Reg.GLOW_FX.get(), (120 << 24) | (voice().tint & 0xFFFFFF));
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
        return 0.6f;
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        if (e instanceof ChoirNote) return false;
        if (!deflected() && e instanceof ChoirSinger) return false;
        return super.canHitEntity(e);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!(result.getEntity() instanceof LivingEntity e) || level().isClientSide) return;
        Entity owner = getOwner();
        if (deflected()) {
            e.hurt(damageSources().indirectMagic(this, owner), BossMath.NOTE_DAMAGE * 2);
            return;
        }
        if (e.hurt(damageSources().indirectMagic(this, owner instanceof LivingEntity o ? o : null), BossMath.NOTE_DAMAGE) || e instanceof Player) {
            switch (voice()) {
                case SILENCER -> ChoirSinger.hush(e, 40);
                case HERALD -> e.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 40));
                case HEALER -> e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0));
            }
        }
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        int c = voice().tint & 0xFFFFFF;
        level.sendParticles(ColorParticleOption.create(Reg.GLOW_FX.get(), (220 << 24) | c), getX(), getY(), getZ(), 8, 0.2, 0.2, 0.2, 0.04);
        level.sendParticles(ParticleTypes.END_ROD, getX(), getY(), getZ(), 5, 0.1, 0.1, 0.1, 0.06);
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 0.8f, 1.2f + voice().ordinal() * 0.2f);
        discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Voice", entityData.get(VOICE));
        tag.putInt("Life", life);
        if (target != null) tag.putUUID("Target", target);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(VOICE, tag.getInt("Voice"));
        life = tag.getInt("Life");
        target = tag.hasUUID("Target") ? tag.getUUID("Target") : null;
    }
}
