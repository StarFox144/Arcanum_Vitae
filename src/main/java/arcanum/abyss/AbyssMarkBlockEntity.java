package arcanum.abyss;

import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/** Воронка, нить, печать и алтарь Бездны (п. 4.145): всё, что рисует клиент; алтарь ещё помнит свой дар. */
public class AbyssMarkBlockEntity extends BlockEntity {
    private int boon = -1;

    public AbyssMarkBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ABYSS_MARK_BE.get(), pos, state);
    }

    @Nullable
    public Boon boon() {
        return boon < 0 || boon >= Boon.values().length ? null : Boon.values()[boon];
    }

    public void setBoon(@Nullable Boon b) {
        boon = b == null ? -1 : b.ordinal();
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Boon", boon);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        boon = tag.contains("Boon") ? tag.getInt("Boon") : -1;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
