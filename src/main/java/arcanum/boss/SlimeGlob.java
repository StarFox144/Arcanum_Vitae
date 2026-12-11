package arcanum.boss;

import arcanum.boss.logic.BossMath;
import arcanum.core.Reg;
import arcanum.underside.CorruptedOozeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Сгусток слизи (п. 4.82): его мечут Матерь Слизи и Едкая дочь, он же падает с потолка в слизистом дожде. Прямое
 * попадание — урон (у едкого — ещё Отравление), вокруг — брызги, на полу остаётся порченая слизь. Дев и слизней
 * не задевает. Виден как ком слизи (ванильный рисовальщик брошенного предмета).
 */
public class SlimeGlob extends ThrowableItemProjectile {
    private float damage = BossMath.GLOB_DAMAGE;
    private boolean acid;

    public SlimeGlob(EntityType<? extends SlimeGlob> type, Level level) {
        super(type, level);
    }

    public SlimeGlob(Level level, LivingEntity owner, float damage, boolean acid) {
        super(Reg.SLIME_GLOB.get(), owner, level);
        this.damage = damage;
        this.acid = acid;
    }

    /** Сгусток, падающий отвесно (слизистый дождь Матери). */
    public static SlimeGlob falling(Level level, LivingEntity owner, double x, double y, double z, float damage) {
        SlimeGlob g = new SlimeGlob(level, owner, damage, false);
        g.setPos(x, y, z);
        g.setDeltaMovement(0, -0.5, 0);
        return g;
    }

    @Override
    protected Item getDefaultItem() {
        return Items.SLIME_BALL;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.04;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && tickCount % 2 == 0) {
            level().addParticle(new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.SLIME_BALL)), getX(), getY(), getZ(),
                    -getDeltaMovement().x * 0.2, -getDeltaMovement().y * 0.2, -getDeltaMovement().z * 0.2);
        }
    }

    private boolean spared(Entity e) {
        return e instanceof SlimeMaiden || e instanceof Slime || e == getOwner();
    }

    @Override
    protected boolean canHitEntity(Entity e) {
        return super.canHitEntity(e) && !spared(e);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!(result.getEntity() instanceof LivingEntity e) || spared(e)) return;
        e.hurt(damageSources().mobProjectile(this, getOwner() instanceof LivingEntity o ? o : null), damage);
        if (acid) e.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 1));
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        Entity direct = result instanceof EntityHitResult er ? er.getEntity() : null;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(position(), position()).inflate(BossMath.GLOB_SPLASH_RADIUS),
                e -> e != direct && !spared(e) && e.isAlive())) {
            e.hurt(damageSources().mobProjectile(this, getOwner() instanceof LivingEntity o ? o : null), BossMath.GLOB_SPLASH);
            if (acid) e.addEffect(new MobEffectInstance(MobEffects.POISON, 40, 0));
        }
        BlockPos at = BlockPos.containing(position().add(0, 0.2, 0));
        if (!CorruptedOozeBlock.place(level, at)) CorruptedOozeBlock.place(level, at.above());
        level.sendParticles(ParticleTypes.ITEM_SLIME, getX(), getY(), getZ(), 14, 0.3, 0.2, 0.3, 0.12);
        if (acid) level.sendParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 0.2, getZ(), 5, 0.3, 0.2, 0.3, 0.02);
        level.playSound(null, at, SoundEvents.SLIME_SQUISH, SoundSource.HOSTILE, 1f, 0.7f + random.nextFloat() * 0.3f);
        discard();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putFloat("Damage", damage);
        tag.putBoolean("Acid", acid);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        damage = tag.getFloat("Damage");
        acid = tag.getBoolean("Acid");
    }
}
