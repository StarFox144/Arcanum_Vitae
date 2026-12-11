package arcanum.underside;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/** Клетка портала помнит, в какой лабиринт её открыл Ключ (чанк начала); без записи — к островам. */
public class UndersidePortalBlockEntity extends BlockEntity {
    @Nullable
    private Long start;

    public UndersidePortalBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.UNDERSIDE_PORTAL_BE.get(), pos, state);
    }

    @Nullable
    public Long start() {
        return start;
    }

    public void setStart(@Nullable Long start) {
        this.start = start;
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (start != null) tag.putLong("Labyrinth", start);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        start = tag.contains("Labyrinth") ? tag.getLong("Labyrinth") : null;
    }
}
