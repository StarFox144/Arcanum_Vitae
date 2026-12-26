package arcanum.gear;

import arcanum.core.Fx;
import arcanum.core.Reg;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Брошенное копьё грозового кварца (п. 4.111): летит как трезубец (урон 9), втыкается и ждёт хозяина; попав, бьёт
 * молнией ближних к цели — цепью до {@link #ARCS} (в грозу под открытым небом — {@link #STORM_ARCS}), каждый следующий
 * в {@link #ARC_RANGE} блоках от прошлого, по {@link #ARC_DAMAGE}. Игроков молния не трогает. В полёте искрит.
 */
public class ThrownSpear extends AbstractArrow {
    public static final float DAMAGE = 9f, ARC_DAMAGE = 4f, ARC_RANGE = 5f;
    public static final int ARCS = 3, STORM_ARCS = 6;
    private boolean dealtDamage;

    public ThrownSpear(EntityType<? extends ThrownSpear> type, Level level) {
        super(type, level);
    }

    public ThrownSpear(Level level, LivingEntity owner, ItemStack stack) {
        super(Reg.THROWN_SPEAR.get(), owner, level, stack, null);
    }

    @Override
    protected ItemStack getDefaultPickupItem() {
        return new ItemStack(Reg.STORM_QUARTZ_SPEAR.get());
    }

    /** Предмет, которым брошено: для рендера (тот же вид, те же чары) и чар урона. */
    @Override
    public ItemStack getWeaponItem() {
        return getPickupItemStackOrigin();
    }

    public ItemStack spearItem() {
        return getPickupItemStackOrigin();
    }

    public boolean flying() {
        return !inGround;
    }

    @Override
    public void tick() {
        if (inGroundTime > 4) dealtDamage = true;
        super.tick();
        if (level().isClientSide && !inGround && tickCount > 1) {
            Vec3 v = getDeltaMovement();
            for (int i = 0; i < 2; i++) {
                double t = random.nextDouble();
                level().addParticle(arcanum.core.Fx.spark(0xBFE4FF, 0.9f), getX() - v.x * t, getY() - v.y * t, getZ() - v.z * t,
                        (random.nextDouble() - 0.5) * 0.1, (random.nextDouble() - 0.5) * 0.1, (random.nextDouble() - 0.5) * 0.1);
            }
        }
    }

    @Override
    protected EntityHitResult findHitEntity(Vec3 from, Vec3 to) {
        return dealtDamage ? null : super.findHitEntity(from, to);
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        Entity target = result.getEntity();
        Entity owner = getOwner();
        DamageSource src = damageSources().trident(this, owner == null ? this : owner);
        float dmg = DAMAGE;
        if (level() instanceof ServerLevel level) dmg = EnchantmentHelper.modifyDamage(level, getWeaponItem(), target, src, dmg);
        dealtDamage = true;
        if (target.hurt(src, dmg)) {
            if (target.getType() == EntityType.ENDERMAN) return;
            if (level() instanceof ServerLevel level) {
                EnchantmentHelper.doPostAttackEffectsWithItemSource(level, target, src, getWeaponItem());
                boolean storm = arcanum.event.WorldEvents.stormy(level) && level.canSeeSky(target.blockPosition());
                chain(level, target, owner, this, storm ? STORM_ARCS : ARCS, ARC_DAMAGE, ARC_RANGE);
                Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
                arcanum.core.FxEvents.strike(level, at, getDeltaMovement(), arcanum.core.WeaponStyle.STORM, false, true, true, 1.3f);
            }
            if (target instanceof LivingEntity living) {
                doKnockback(living, src);
                doPostHurtEffects(living);
            }
        }
        setDeltaMovement(getDeltaMovement().multiply(-0.01, -0.1, -0.01));
        playSound(SoundEvents.TRIDENT_HIT, 1f, 1.2f);
    }

    /**
     * Цепная молния: от {@code first} к ближайшему подходящему в {@code range} блоках, оттуда — к следующему, до
     * {@code max} раз; каждый получает {@code damage}. Игроков и союзников бросившего не задевает. Возвращает задетых.
     */
    public static List<LivingEntity> chain(ServerLevel level, Entity first, Entity owner, Entity source, int max, float damage, float range) {
        List<LivingEntity> hit = new ArrayList<>();
        Set<Entity> done = new HashSet<>();
        done.add(first);
        if (owner != null) done.add(owner);
        Entity from = first;
        for (int i = 0; i < max; i++) {
            Entity cur = from;
            LivingEntity next = level.getEntitiesOfClass(LivingEntity.class, cur.getBoundingBox().inflate(range),
                            e -> !done.contains(e) && !(e instanceof net.minecraft.world.entity.player.Player) && Weapons.fair(owner, e)
                                    && e.distanceTo(cur) <= range)
                    .stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(cur))).orElse(null);
            if (next == null) break;
            done.add(next);
            Vec3 a = cur.position().add(0, cur.getBbHeight() * 0.6, 0), b = next.position().add(0, next.getBbHeight() * 0.6, 0);
            Fx.send(level, Fx.Kind.ARC, a, b.subtract(a), Weapons.STORM_COLOR, 1f);
            next.hurt(level.damageSources().indirectMagic(source, owner == null ? source : owner), damage);
            hit.add(next);
            from = next;
        }
        if (!hit.isEmpty()) {
            level.playSound(null, first.blockPosition(), Reg.sfx("entity.storm_wisp.zap"), SoundSource.PLAYERS, 1f, 1.15f);
        }
        return hit;
    }

    @Override
    protected SoundEvent getDefaultHitGroundSoundEvent() {
        return SoundEvents.TRIDENT_HIT_GROUND;
    }

    @Override
    public void tickDespawn() {
        if (pickup != Pickup.ALLOWED) super.tickDespawn();   // поднять можно — лежит, пока не заберут (как трезубец)
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        dealtDamage = tag.getBoolean("DealtDamage");
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("DealtDamage", dealtDamage);
    }
}
