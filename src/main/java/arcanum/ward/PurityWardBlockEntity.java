package arcanum.ward;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Метка Оберега чистоты в чанке: данных нет, важен сам факт сущности (см. {@link Wards}). */
public class PurityWardBlockEntity extends BlockEntity {
    public PurityWardBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.PURITY_WARD_BE.get(), pos, state);
    }
}
