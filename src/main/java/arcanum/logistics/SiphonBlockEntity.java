package arcanum.logistics;

import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Reg;
import arcanum.logistics.logic.DistillMath;
import arcanum.logistics.logic.SuctionMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * Сифон (12.2): стоит между Тиглем и Дистиллятором (любые две стороны) и раз в цикл дистиллятора (3 сек) переливает
 * {@link SuctionMath#SIPHON_PORTION} единиц раствора — по одной из самой большой доли. Дистиллятор берёт за порцию
 * 1 эфир и даёт обычные отходы, как за предмет.
 */
public class SiphonBlockEntity extends BlockEntity {
    public enum Status { NO_CRUCIBLE, NO_DISTILLER, EMPTY, BLOCKED, WORKING }

    private int clock;
    private Status status = Status.NO_CRUCIBLE;

    public SiphonBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.SIPHON_BE.get(), pos, state);
    }

    public Status status() {
        return status;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SiphonBlockEntity be) {
        if (++be.clock < DistillMath.TICKS_PER_ITEM) return;
        be.clock = 0;
        be.cycle();
    }

    /** Один цикл; возвращает перелитые единицы. Публичный — для игровых тестов. */
    public int cycle() {
        if (level == null || level.isClientSide) return 0;
        CrucibleBlockEntity crucible = null;
        DistillerBlockEntity distiller = null;
        BlockPos distillerPos = null;
        for (Direction d : Direction.values()) {
            BlockPos n = worldPosition.relative(d);
            if (!level.isLoaded(n)) continue;
            BlockEntity be = level.getBlockEntity(n);
            if (be instanceof CrucibleBlockEntity c && crucible == null) crucible = c;
            if (be instanceof DistillerBlockEntity dist && distiller == null) {
                distiller = dist;
                distillerPos = n;
            }
        }
        int moved = 0;
        Status next;
        if (crucible == null) next = Status.NO_CRUCIBLE;
        else if (distiller == null) next = Status.NO_DISTILLER;
        else if (crucible.total() <= 0) next = Status.EMPTY;
        else {
            moved = distiller.distillSolution(level, distillerPos, crucible, SuctionMath.SIPHON_PORTION);
            next = moved > 0 ? Status.WORKING : Status.BLOCKED;
        }
        if (moved > 0 && level instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.DRIPPING_WATER, worldPosition.getX() + 0.5, worldPosition.getY() + 0.3,
                    worldPosition.getZ() + 0.5, 2, 0.15, 0.05, 0.15, 0);
        }
        if (next != status) {
            status = next;
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
        }
        return moved;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("status", status.name());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        try {
            status = Status.valueOf(tag.getString("status"));
        } catch (IllegalArgumentException e) {
            status = Status.NO_CRUCIBLE;
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
