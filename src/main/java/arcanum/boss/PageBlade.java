package arcanum.boss;

import arcanum.boss.logic.MageMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Страница-лезвие Безумного мага (п. 4.140): вырвана из гримуара, летит прямо и режет. Её можно отбить ударом, как огненный
 * шар, — тогда она летит по взгляду отбившего и ранит мага вдвое сильнее, а ложного двойника разбивает.
 */
public class PageBlade extends AbstractHurtingProjectile {
    private static final int LIFE = 60;
    private int life;

    public PageBlade(EntityType<? extends PageBlade> type, Level level) {
        super(type, level);
        accelerationPower = 0;
    }

    public PageBlade(Level level, LivingEntity owner, Vec3 from, Vec3 dir) {
        this(Reg.PAGE_BLADE.get(), level);
        setOwner(owner);
        setPos(from.x, from.y, from.z);
        setDeltaMovement(dir.normalize().scale(MageMath.PAGE_SPEED));
        float yaw = (float) (net.minecraft.util.Mth.atan2(dir.x, dir.z) * net.minecraft.util.Mth.RAD_TO_DEG);
        setYRot(yaw);
        yRotO = yaw;
    }

    public boolean deflected() {
        return getOwner() instanceof Player;
    }

    @Override
    public void tick() {
        if (!level().isClientSide && ++life > LIFE) {
            discard();
            return;
        }
        super.tick();
        // первые блоки — без следа: у самых глаз он закрывал бы обзор
        if (level().isClientSide && tickCount > 2) level().addParticle(Fx.mote(deflected() ? 0xFFF2B8 : MadMage.VIOLET, 0.6f), getX(), getY() + 0.1, getZ(), 0, 0, 0);
    }

    @Override
    protected boolean shouldBurn() {
        return false;
    }

    @Override
    protected ParticleOptions getTrailParticle() {
        return Fx.mote(MadMage.VIOLET, 0.15f);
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
        return 0.5f;
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        if (e instanceof PageBlade) return false;
        if (deflected()) return super.canHitEntity(e);
        return super.canHitEntity(e) && (!(e instanceof LivingEntity l) || MadMage.foe(l));
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (level().isClientSide || !(result.getEntity() instanceof LivingEntity e)) return;
        Entity owner = getOwner();
        e.hurt(damageSources().mobProjectile(this, owner instanceof LivingEntity o ? o : null), MageMath.PAGE_DAMAGE * (deflected() ? 2 : 1));
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        level.sendParticles(Fx.puff(0xEADFC0, 0.35f), getX(), getY(), getZ(), 4, 0.12, 0.12, 0.12, 0.02);
        level.playSound(null, blockPosition(), Reg.sfx("entity.mad_mage.page_hit"), SoundSource.HOSTILE, 0.7f, 0.95f + random.nextFloat() * 0.1f);
        discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Life", life);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        life = tag.getInt("Life");
    }
}
