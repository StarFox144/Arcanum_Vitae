package arcanum.decor;

import arcanum.core.Milestones;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.DismountHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Невидимое сиденье кресла и скамьи (п. 4.128): живёт, пока на нём сидят и мебель на месте. */
public class Seat extends Entity {
    /** Мебель, на которую садятся; число — высота подушки над полом блока. */
    public interface Sittable {
        double seatHeight();
    }

    public Seat(EntityType<? extends Seat> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** Посадить; false — занято, далеко или игрок уже на чём-то сидит. */
    public static boolean sit(Level level, BlockPos pos, Player player) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof Sittable place) || player.isPassenger() || player.isSecondaryUseActive()) return false;
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 9 || !level.getEntitiesOfClass(Seat.class, new AABB(pos)).isEmpty()) return false;
        if (level.isClientSide) return true;
        Seat seat = Reg.SEAT.get().create(level);
        if (seat == null) return false;
        Direction look = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        // подушка чуть впереди середины: спина не уходит в спинку
        seat.moveTo(pos.getX() + 0.5 + look.getStepX() * 0.06, pos.getY() + place.seatHeight(), pos.getZ() + 0.5 + look.getStepZ() * 0.06, look.toYRot(), 0);
        level.addFreshEntity(seat);
        if (!player.startRiding(seat)) {
            seat.discard();
            return false;
        }
        player.setYRot(look.toYRot());
        Milestones.award(player, "rest");
        return true;
    }

    /** Сел — смотришь вперёд, а не в спинку: поворот игрока решает его клиент. */
    @Override
    protected void addPassenger(Entity rider) {
        super.addPassenger(rider);
        if (!level().isClientSide) return;
        rider.setYRot(getYRot());
        rider.yRotO = getYRot();
        rider.setXRot(0);
        rider.xRotO = 0;
        rider.setYHeadRot(getYRot());
        rider.setYBodyRot(getYRot());
    }

    /** Туловище — вдоль сиденья, голова поворачивается не дальше плеча (как в лодке). */
    private void face(Entity rider) {
        rider.setYBodyRot(getYRot());
        float off = Mth.wrapDegrees(rider.getYRot() - getYRot()), back = Mth.clamp(off, -105f, 105f) - off;
        rider.yRotO += back;
        rider.setYRot(rider.getYRot() + back);
        rider.setYHeadRot(rider.getYRot());
    }

    @Override
    protected void positionRider(Entity rider, MoveFunction move) {
        super.positionRider(rider, move);
        face(rider);
    }

    @Override
    public void onPassengerTurned(Entity rider) {
        face(rider);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && (!isVehicle() || !(level().getBlockState(blockPosition()).getBlock() instanceof Sittable))) discard();
    }

    /** Встать перед мебелью; если там стена — рядом, иначе на сиденье. */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity rider) {
        Direction look = Direction.fromYRot(getYRot());
        for (Direction d : new Direction[]{look, look.getClockWise(), look.getCounterClockWise()}) {
            Vec3 v = DismountHelper.findSafeDismountLocation(rider.getType(), level(), blockPosition().relative(d), false);
            if (v != null) return v;
        }
        return position().add(0, 0.1, 0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}

    @Override
    public boolean isPickable() {
        return false;
    }
}
