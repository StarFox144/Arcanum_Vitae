package arcanum.brew;

import arcanum.brew.logic.BrewMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.gear.Weapons;
import arcanum.hive.HoneyFilmBlock;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Летящая колба (п. 4.126): тянет за собой капли настоя, разбивается обо всё. */
public class ThrownFlask extends ThrowableItemProjectile {
    public ThrownFlask(EntityType<? extends ThrownFlask> type, Level level) {
        super(type, level);
    }

    public ThrownFlask(Level level, LivingEntity owner) {
        super(Reg.THROWN_FLASK.get(), owner, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Reg.FLASKS.get(Brew.STONESKIN).get();
    }

    public Brew brew() {
        return getItem().getItem() instanceof FlaskItem f ? f.brew : Brew.STONESKIN;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.045;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && tickCount > 2) {
            level().addParticle(Fx.spark(brew().color, 0.7f), getX(), getY() + 0.1, getZ(), 0, 0.01, 0);
            if (tickCount % 2 == 0) level().addParticle(Fx.mote(brew().color, 0.8f), getX(), getY() + 0.1, getZ(), 0, 0, 0);
        }
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level)) return;
        level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, getItem().isEmpty() ? new ItemStack(getDefaultItem()) : getItem()), getX(), getY(), getZ(), 10, 0.1, 0.1, 0.1, 0.12);
        level.playSound(null, getX(), getY(), getZ(), Reg.sfx("item.flask.shatter"), SoundSource.PLAYERS, 1f, 0.9f + random.nextFloat() * 0.2f);
        burst(level, result.getLocation(), getOwner(), brew());
        discard();
    }

    // ---------- что делает настой, разлетаясь ----------

    private static List<LivingEntity> near(ServerLevel level, Vec3 at, double r, @Nullable Entity owner) {
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(r + 1),
                e -> Weapons.fair(owner, e) && e.getBoundingBox().distanceToSqr(at) <= r * r);
    }

    /** @return скольких существ задело */
    public static int burst(ServerLevel level, Vec3 at, @Nullable Entity owner, Brew brew) {
        List<LivingEntity> foes = near(level, at, BrewMath.SPLASH, owner);
        LivingEntity by = owner instanceof LivingEntity l ? l : null;
        int c = brew.color;
        level.playSound(null, at.x, at.y, at.z, Reg.sfx("item.flask." + brew.id), SoundSource.PLAYERS, 1.2f, 1f);
        switch (brew) {
            case STONESKIN -> {
                for (LivingEntity e : foes) {
                    // боссов камень не держит — только вязнут
                    boolean boss = BrewEffects.boss(e);
                    e.addEffect(boss ? Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, BrewMath.PETRIFY, 1) : Fx.hex(Reg.STASIS, BrewMath.PETRIFY, 0), by);
                    Fx.send(level, Fx.Kind.CAGE, e.position(), c, e.getBbHeight());
                }
                Fx.send(level, Fx.Kind.SHATTER, at, Vec3.ZERO, c, 1.4f);
            }
            case PHOENIX -> {
                for (LivingEntity e : foes) {
                    e.hurt(level.damageSources().indirectMagic(owner == null ? e : owner, by), BrewMath.FIRE_DAMAGE);
                    e.setRemainingFireTicks(Math.max(e.getRemainingFireTicks(), BrewMath.FIRE_TICKS));
                }
                Fx.send(level, Fx.Kind.FIREBURST, at.add(0, 0.3, 0), c, 2f);
            }
            case STORMBLOOD -> {
                LivingEntity first = foes.stream().min(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(at))).orElse(null);
                Fx.send(level, Fx.Kind.BURST, at, c, 1.2f);
                if (first == null) break;
                Vec3 to = first.getBoundingBox().getCenter();
                Fx.send(level, Fx.Kind.ARC, at.add(0, 3, 0), to.subtract(at.add(0, 3, 0)), c, 1.2f);
                first.hurt(level.damageSources().indirectMagic(owner == null ? first : owner, by), BrewMath.CHAIN_DAMAGE);
                return crowd(owner, 1 + BrewEffects.arc(level, by == null ? first : by, first, BrewMath.CHAIN - 1, BrewMath.CHAIN_DAMAGE, BrewMath.CHAIN_JUMP));
            }
            case ETHER_TIDE -> {
                BrewCloud.add(level, new BrewCloud(brew, at, owner, BrewMath.PULL_TICKS));
                Fx.send(level, Fx.Kind.VORTEX, at.add(0, 0.6, 0), c, (float) BrewMath.PULL_RADIUS * 0.6f);
            }
            case TRUESIGHT -> {
                for (LivingEntity e : near(level, at, BrewMath.SPLASH * 1.6, owner)) {
                    e.addEffect(new MobEffectInstance(MobEffects.GLOWING, BrewMath.FLASH_TICKS * 2, 0, false, false), by);
                    e.addEffect(Fx.hex(MobEffects.BLINDNESS, BrewMath.FLASH_TICKS, 0), by);
                    if (e instanceof Mob m && !BrewEffects.boss(e)) m.setTarget(null);
                }
                Fx.send(level, Fx.Kind.BOSS_DEATH, at.add(0, 0.6, 0), c, 0.6f);
            }
            case HONEYWARD -> {
                for (LivingEntity e : foes) e.addEffect(Fx.hex(MobEffects.MOVEMENT_SLOWDOWN, BrewMath.PETRIFY, 2), by);
                BlockPos o = BlockPos.containing(at.x, at.y + 0.2, at.z);
                for (BlockPos p : BlockPos.betweenClosed(o.offset(-3, -2, -3), o.offset(3, 1, 3)))
                    if (spills(p.distSqr(new BlockPos(o.getX(), p.getY(), o.getZ())), level.random.nextFloat())) HoneyFilmBlock.place(level, p);
                Fx.send(level, Fx.Kind.SPLASH, at, c, 1.8f);
            }
            case BOUNCE -> {
                for (LivingEntity e : foes) {
                    Vec3 out = e.position().subtract(at).multiply(1, 0, 1);
                    out = out.lengthSqr() < 1e-4 ? Vec3.ZERO : out.normalize().scale(0.35);
                    double k = 1 - 0.8 * Math.min(1, e.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE));
                    e.setDeltaMovement(out.x * k, BrewMath.LAUNCH * k, out.z * k);
                    e.hurtMarked = true;
                }
                Fx.send(level, Fx.Kind.SPLASH, at, c, 1.6f);
                Fx.send(level, Fx.Kind.GEYSER, at, c, 1.1f);
            }
            case UMBRAL -> {
                BrewCloud.add(level, new BrewCloud(brew, at, owner, BrewMath.GLOOM_TICKS));
                Fx.send(level, Fx.Kind.VORTEX, at.add(0, 0.4, 0), c, (float) BrewMath.SPLASH);
            }
        }
        return crowd(owner, foes.size());
    }

    /** п. 4.127: трое одним броском — достижение. */
    private static int crowd(@Nullable Entity owner, int hit) {
        if (hit >= 3) arcanum.core.Milestones.award(owner, "flask_crowd");
        return hit;
    }

    /** Край лужи неровный: середина залита всегда, углы и языки — как плеснёт. */
    private static boolean spills(double d2, float roll) {
        return d2 <= 5 || d2 <= 8 && roll < 0.45f || d2 <= 9 && roll < 0.3f;
    }
}
