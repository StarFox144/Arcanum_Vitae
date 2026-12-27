package arcanum.staff;

import arcanum.core.Reg;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/** Снаряд печати «Искра» (раздел 8.3): летит прямо, 4 урона (× сила), поджигает цель. Блоки не поджигает. */
public class SparkProjectile extends ThrowableProjectile {
    public static final float DAMAGE = 4f;
    private static final int LIFETIME = 60;

    /** Огненный след рисует клиент (п. 4.131): SigilFx.sparkTrail, ставит ClientSetup. */
    public static java.util.function.Consumer<SparkProjectile> trail = e -> {};

    private float damage = DAMAGE;
    /** Расширение: брызги 50 % урона в 1.5 блока. Тишина: урон без виновника — цель не злится на игрока. */
    private boolean splash;
    private boolean silent;

    public SparkProjectile(EntityType<? extends SparkProjectile> type, Level level) {
        super(type, level);
    }

    public SparkProjectile(Level level, LivingEntity shooter, float power) {
        super(Reg.SPARK.get(), shooter, level);
        this.damage = DAMAGE * power;
    }

    public void setMods(boolean splash, boolean silent) {
        this.splash = splash;
        this.silent = silent;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected double getDefaultGravity() {
        return 0.0;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            trail.accept(this);
        } else if (tickCount > LIFETIME) {
            discard();
        }
    }

    /** Сквозь друга, которого бить нельзя, искра пролетает (п. 4.148). */
    @Override
    protected boolean canHitEntity(Entity target) {
        return super.canHitEntity(target) && AdvancedSigils.mayTouch(getOwner(), target);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        Entity target = result.getEntity();
        if (level().isClientSide) return;
        var source = silent ? damageSources().magic() : damageSources().indirectMagic(this, getOwner());
        target.hurt(source, damage);
        target.igniteForSeconds(4f);
        if (splash) {
            for (var e : level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, target.getBoundingBox().inflate(1.5),
                    e -> e != target && arcanum.gear.Weapons.fair(getOwner(), e))) {
                e.hurt(source, damage * 0.5f);
            }
        }
    }

    @Override
    protected void onHit(net.minecraft.world.phys.HitResult result) {
        super.onHit(result);
        if (!level().isClientSide) {
            // п. 4.131: взрыв там, где искра коснулась; на полу и стене остаётся подпалина
            var at = result.getLocation();
            var face = net.minecraft.world.phys.Vec3.ZERO;
            if (result instanceof net.minecraft.world.phys.BlockHitResult b) face = net.minecraft.world.phys.Vec3.atLowerCornerOf(b.getDirection().getNormal());
            else if (result instanceof EntityHitResult e) {
                var box = e.getEntity().getBoundingBox();
                at = box.clip(position(), box.getCenter()).orElse(position());
            }
            arcanum.core.Fx.sigil((net.minecraft.server.level.ServerLevel) level(), StaffParts.Sigil.SPARK, arcanum.core.SigilArt.ACT, at, face, splash ? 1.4f : 1f);
            discard();
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("damage", damage);
        tag.putBoolean("splash", splash);
        tag.putBoolean("silent", silent);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        damage = tag.contains("damage") ? tag.getFloat("damage") : DAMAGE;
        splash = tag.getBoolean("splash");
        silent = tag.getBoolean("silent");
    }
}
