package arcanum.boss;

import arcanum.boss.logic.HiveMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/** Жало Королевы Улья (п. 4.125): летит почти прямо, ранит и слегка травит, в стене торчит пару секунд. Подобрать нельзя. */
public class HiveSting extends AbstractArrow {
    private static final int STUCK = 40, LIFE = 80;

    public HiveSting(EntityType<? extends HiveSting> type, Level level) {
        super(type, level);
        pickup = Pickup.DISALLOWED;
    }

    public HiveSting(Level level, LivingEntity owner) {
        super(Reg.HIVE_STING.get(), owner, level, new ItemStack(Items.ARROW), null);
        pickup = Pickup.DISALLOWED;
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(Items.ARROW);
    }

    @Override
    protected double getDefaultGravity() {
        return 0.012;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (!inGround) level().addParticle(Fx.mote(HiveQueen.HONEY, 0.5f), getX(), getY(), getZ(), 0, 0, 0);
        } else if (inGround ? inGroundTime > STUCK : tickCount > LIFE) discard();
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        return super.canHitEntity(e) && (!(e instanceof LivingEntity l) || HiveQueen.foe(l));
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        if (!(result.getEntity() instanceof LivingEntity e)) return;
        if (e.hurt(damageSources().mobProjectile(this, getOwner() instanceof LivingEntity o ? o : null), HiveMath.STING_DAMAGE)) e.addEffect(Fx.hex(MobEffects.POISON, 40, 0));
        playSound(getDefaultHitGroundSoundEvent(), 0.8f, 1.2f);
        discard();
    }

    @Override
    protected SoundEvent getDefaultHitGroundSoundEvent() {
        return Reg.sfx("entity.hive_queen.sting_hit");
    }
}
