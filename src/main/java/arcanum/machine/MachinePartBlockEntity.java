package arcanum.machine;

import arcanum.core.Reg;
import arcanum.logistics.Suction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** Клетка машины для соседей: воронка, печать голема и трубка эссенций видят через неё гнёзда и тягу хозяина. */
public class MachinePartBlockEntity extends BlockEntity implements Suction {
    public MachinePartBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.MACHINE_PART_BE.get(), pos, state);
    }

    @Nullable
    public MachineBlockEntity machine() {
        if (level == null) return null;
        BlockPos m = MachinePartBlock.master(getBlockState(), worldPosition);
        return level.isLoaded(m) && level.getBlockEntity(m) instanceof MachineBlockEntity be ? be : null;
    }

    @Override
    public Map<String, Integer> suction(Direction side) {
        MachineBlockEntity m = machine();
        return m == null ? Map.of() : m.suction(side);
    }
}
