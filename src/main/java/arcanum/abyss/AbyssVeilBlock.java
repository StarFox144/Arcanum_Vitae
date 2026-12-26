package arcanum.abyss;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Завеса (п. 4.145): затягивает проёмы, пока идёт бой у печати или с хозяином. Проём 4×4 — одна общая картинка,
 * PART говорит, какой её кусок у этого блока; AXIS — поперёк чего она стоит.
 */
public class AbyssVeilBlock extends Block {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    /** Столбец (по x или z) + 4 × ряд снизу. */
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 15);
    private static final VoxelShape ACROSS_Z = box(0, 0, 6, 16, 16, 10), ACROSS_X = box(6, 0, 0, 10, 16, 16);

    public AbyssVeilBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Z).setValue(PART, 0));
    }

    /** Кусок завесы для клетки проёма; rel — от угла этажа, поэтому стены комнат стоят на 0 и 15 по модулю 16. */
    BlockState at(BlockPos rel) {
        int z = rel.getZ() & 15;
        boolean across = z == 0 || z == 15;
        int a = (across ? rel.getX() : rel.getZ()) - AbyssRooms.DOOR_FROM & 3, y = rel.getY() - 1 & 3;
        return defaultBlockState().setValue(AXIS, across ? Direction.Axis.Z : Direction.Axis.X).setValue(PART, a + 4 * y);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, PART);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(AXIS) == Direction.Axis.Z ? ACROSS_Z : ACROSS_X;
    }
}
