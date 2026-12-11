package arcanum.logistics;

import arcanum.core.Reg;
import arcanum.logistics.logic.DistillMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Фильтр-колонна (12.2): копит задержанную Скверну, пока не забьётся ({@link DistillMath#FILTER_CAPACITY}). */
public class FilterColumnBlockEntity extends BlockEntity {
    private double fill;

    public FilterColumnBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.FILTER_COLUMN_BE.get(), pos, state);
    }

    public double fill() {
        return fill;
    }

    public boolean filters() {
        return DistillMath.filters(fill);
    }

    public void addFill(double amount) {
        setFill(Math.min(DistillMath.FILTER_CAPACITY, fill + amount));
    }

    /** Чистка: столько Шлака, сколько набралось целых порций; остаток остаётся в фильтре. */
    public int clean() {
        int slag = DistillMath.slag(fill);
        if (slag > 0) setFill(fill - slag * DistillMath.SLAG_PER_ITEM);
        return slag;
    }

    private void setFill(double value) {
        fill = Math.max(0, value);
        setChanged();
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        boolean clogged = !filters();
        if (state.hasProperty(FilterColumnBlock.CLOGGED) && state.getValue(FilterColumnBlock.CLOGGED) != clogged) {
            level.setBlock(worldPosition, state.setValue(FilterColumnBlock.CLOGGED, clogged), 3);
        } else {
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("fill", fill);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        fill = tag.getDouble("fill");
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
