package arcanum.boss;

import arcanum.boss.logic.BossMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.staff.ElementSigils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * п. 4.94: камень Стража Порога в полёте — <b>валун</b> (глыба, вырванная из пола) или <b>плита</b> сброшенного доспеха
 * (залп фазы 3). Летит по дуге из точки в точку за заданное число тиков (сервер ставит место каждый тик, клиент
 * сглаживает), кувыркается и сыплет крошкой; упав — бьёт всех в радиусе (кроме конструктов), разбивается, валун ещё
 * и поднимает вокруг три шипа. На месте падения всё время полёта видна метка. В мире не сохраняется.
 */
public class GuardianBoulder extends Entity {
    private static final EntityDataAccessor<Boolean> PLATE = SynchedEntityData.defineId(GuardianBoulder.class, EntityDataSerializers.BOOLEAN);
    private Vec3 from = Vec3.ZERO, to = Vec3.ZERO;
    private int flight = 1, age;
    private double arcHeight;
    @Nullable
    private UUID owner;

    public GuardianBoulder(EntityType<? extends GuardianBoulder> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** Камень от Стража: из from в to за flight тиков по дуге высоты arc; plate — плита доспеха (меньше, слабее). */
    public static GuardianBoulder launch(ServerLevel level, ThresholdGuardian owner, Vec3 from, Vec3 to, int flight, double arc, boolean plate) {
        GuardianBoulder b = new GuardianBoulder(Reg.GUARDIAN_BOULDER.get(), level);
        b.from = from;
        b.to = to;
        b.flight = Math.max(1, flight);
        b.arcHeight = arc;
        b.owner = owner.getUUID();
        b.entityData.set(PLATE, plate);
        b.setPos(from.x, from.y, from.z);
        level.addFreshEntity(b);
        Fx.send(level, Fx.Kind.AIM, to.add(0, 0.02, 0), Vec3.ZERO, plate ? 0x9A7AD0 : 0x8A7A64, (float) (plate ? BossMath.PLATE_RADIUS : BossMath.BOULDER_RADIUS));
        return b;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PLATE, false);
    }

    /** Плита доспеха, а не валун (для отрисовки). */
    public boolean plate() {
        return entityData.get(PLATE);
    }

    /** Куда упадёт (для тестов и отладки). */
    public Vec3 target() {
        return to;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) {
            if (random.nextInt(plate() ? 3 : 2) == 0) {
                level().addParticle(new BlockParticleOption(ParticleTypes.FALLING_DUST, Blocks.DEEPSLATE.defaultBlockState()),
                        getX() + (random.nextDouble() - 0.5) * 0.6, getY() + 0.3, getZ() + (random.nextDouble() - 0.5) * 0.6, 0, 0, 0);
            }
            if (plate() && random.nextInt(2) == 0) {
                level().addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (190 << 24) | ThresholdGuardian.VIOLET), getX(), getY() + 0.2, getZ(), 0, 0.01, 0);
            }
            return;
        }
        age++;
        double t = (double) age / flight;
        Vec3 p = from.lerp(to, Math.min(1, t)).add(0, BossMath.arc(t, arcHeight), 0);
        setPos(p.x, p.y, p.z);
        if (age % 4 == 0 && !plate()) Fx.send(level, Fx.Kind.AIM, to.add(0, 0.02, 0), Vec3.ZERO, 0x8A7A64, (float) BossMath.BOULDER_RADIUS);
        if (age >= flight) land(level);
        else if (age > 200) discard();
    }

    private void land(ServerLevel level) {
        boolean plate = plate();
        double radius = plate ? BossMath.PLATE_RADIUS : BossMath.BOULDER_RADIUS;
        Entity src = owner == null ? null : level.getEntity(owner);
        LivingEntity boss = src instanceof LivingEntity l ? l : null;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(to, to).inflate(radius + 0.5, 2.5, radius + 0.5),
                e -> e.isAlive() && !(e instanceof Construct) && !(e instanceof Player p && (p.isSpectator() || p.getAbilities().invulnerable)))) {
            if (Math.hypot(e.getX() - to.x, e.getZ() - to.z) > radius + 0.3) continue;
            e.hurt(boss != null ? damageSources().mobAttack(boss) : damageSources().fallingBlock(this), plate ? BossMath.PLATE_DAMAGE : BossMath.BOULDER_DAMAGE);
            Vec3 away = e.position().subtract(to).multiply(1, 0, 1);
            away = away.lengthSqr() < 1e-4 ? Vec3.ZERO : away.normalize();
            e.setDeltaMovement(e.getDeltaMovement().add(away.x * (plate ? 0.4 : 0.8), plate ? 0.3 : 0.5, away.z * (plate ? 0.4 : 0.8)));
            e.hurtMarked = true;
        }
        Fx.send(level, Fx.Kind.SHATTER, to, Vec3.ZERO, plate ? ThresholdGuardian.VIOLET : 0x9A8A74, (float) radius);
        BlockPos at = BlockPos.containing(to);
        level.playSound(null, at, plate ? SoundEvents.DEEPSLATE_TILES_BREAK : SoundEvents.DEEPSLATE_BREAK, SoundSource.HOSTILE, 2f, plate ? 0.9f : 0.55f);
        level.playSound(null, at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, plate ? 0.5f : 1f, plate ? 1.4f : 0.8f);
        if (!plate) {
            for (int i = 0; i < 3; i++) {
                double a = Math.PI * 2 * i / 3 + random.nextDouble();
                ElementSigils.raiseSpike(level, to.x + Math.cos(a) * 1.6, Math.floor(to.y + 0.01), to.z + Math.sin(a) * 1.6, 0.8f + random.nextFloat() * 0.3f,
                        Blocks.COBBLED_DEEPSLATE.defaultBlockState(), Blocks.AMETHYST_BLOCK.defaultBlockState(), 20);
            }
        }
        discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
