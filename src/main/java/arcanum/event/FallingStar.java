package arcanum.event;

import arcanum.core.Reg;
import arcanum.event.logic.EventMath;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.function.Consumer;

/**
 * Звезда, что летит к земле (п. 4.142): прямая линия от неба до места; след рисует клиент. Сама сущность всё время стоит там,
 * куда звезда упадёт: начало пути — в полусотне блоков в стороне, где чанки могут и не обновляться.
 */
public class FallingStar extends Entity {
    /** От места падения — к началу пути. */
    private static final EntityDataAccessor<Vector3f> PATH = SynchedEntityData.defineId(FallingStar.class, EntityDataSerializers.VECTOR3);
    /** Откуда звезда берётся: выше места и в стороне от него. */
    private static final double HEIGHT = 78, SIDE = 46;
    /** Клиент подставляет сюда рисование следа. */
    public static Consumer<FallingStar> trail = s -> {};

    public FallingStar(EntityType<? extends FallingStar> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    public static FallingStar create(ServerLevel level, BlockPos at, double angle) {
        FallingStar s = new FallingStar(Reg.FALLING_STAR.get(), level);
        s.moveTo(Vec3.atBottomCenterOf(at.above()));
        s.entityData.set(PATH, new Vector3f((float) (Math.cos(angle) * SIDE), (float) HEIGHT, (float) (Math.sin(angle) * SIDE)));
        return s;
    }

    /** Где звезда через t тактов после появления. */
    public Vec3 at(double t) {
        double k = Math.min(1, t / EventMath.STAR_FLIGHT);
        return position().add(new Vec3(entityData.get(PATH)).scale(1 - k * (0.55 + 0.45 * k))); // к земле разгоняется
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(PATH, new Vector3f());
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel server) {
            if (tickCount >= EventMath.STAR_FLIGHT) {
                BlockPos at = blockPosition().below();
                discard();
                Starfall.land(server, at);
            }
        } else trail.accept(this);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return true;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
