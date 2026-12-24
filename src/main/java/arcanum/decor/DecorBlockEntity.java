package arcanum.decor;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

/** Подвижная мебель без вещей (п. 4.128): свечи, люстра, сфера, телескоп. У телескопа помнит, куда наведена труба. */
public class DecorBlockEntity extends BlockEntity {
    /** Куда смотрит труба телескопа (градусы, как у игрока); NaN — по стороне, которой поставлен. */
    private float aim = Float.NaN;
    /** Плавный поворот трубы — только у клиента. */
    public float shownAim = Float.NaN;

    public DecorBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.DECOR_BE.get(), pos, state);
    }

    public float aim() {
        return aim;
    }

    public void aim(float yaw) {
        aim = yaw;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        aim = tag.contains("aim") ? tag.getFloat("aim") : Float.NaN;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!Float.isNaN(aim)) tag.putFloat("aim", aim);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
