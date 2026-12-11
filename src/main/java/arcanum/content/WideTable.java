package arcanum.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Стол в два блока (веха «Арт», п. 4.42; в v1.0 — «стол + чернильница»): главная половина держит хранилище и меню,
 * вторая стоит справа от неё, если смотреть на стол спереди (по часовой от направления стола). Ставится целиком,
 * если есть место, и ломается целиком: предмет выпадает один раз — из главной половины.
 */
public final class WideTable {
    private WideTable() {}

    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty SIDE = BooleanProperty.create("side");

    /** Столешница и четыре ножки по углам — одинаково для обеих половин. */
    public static VoxelShape shape(double topY0, double topY1) {
        return Shapes.or(Block.box(0, topY0, 0, 16, topY1, 16),
                Block.box(1, 0, 1, 3, topY0, 3), Block.box(13, 0, 1, 15, topY0, 3),
                Block.box(1, 0, 13, 3, topY0, 15), Block.box(13, 0, 13, 15, topY0, 15));
    }

    public static BlockPos other(BlockPos pos, BlockState state) {
        Direction right = state.getValue(FACING).getClockWise();
        return state.getValue(SIDE) ? pos.relative(right.getOpposite()) : pos.relative(right);
    }

    /** Где главная половина (с хранилищем) для любой из двух. */
    public static BlockPos main(BlockPos pos, BlockState state) {
        return state.hasProperty(SIDE) && state.getValue(SIDE) ? other(pos, state) : pos;
    }

    /** Состояние главной половины: стол смотрит на игрока; null, если справа нет места под вторую. */
    @Nullable
    public static BlockState placement(Block block, BlockPlaceContext ctx) {
        Direction facing = ctx.getHorizontalDirection().getOpposite();
        BlockPos side = ctx.getClickedPos().relative(facing.getClockWise());
        if (!ctx.getLevel().getBlockState(side).canBeReplaced(ctx)) return null;
        return block.defaultBlockState().setValue(FACING, facing).setValue(SIDE, false);
    }

    public static void placeSide(Level level, BlockPos pos, BlockState state) {
        if (!level.isClientSide && !state.getValue(SIDE)) level.setBlock(other(pos, state), state.setValue(SIDE, true), Block.UPDATE_ALL);
    }

    /** Игрок ломает половину: вторую убрать; если сломали вторую, главная ломается «по-настоящему» и роняет предмет. */
    public static void playerBreaks(Level level, BlockPos pos, BlockState state, Player player) {
        if (level.isClientSide) return;
        BlockPos o = other(pos, state);
        BlockState os = level.getBlockState(o);
        if (!os.is(state.getBlock()) || os.getValue(SIDE) == state.getValue(SIDE)) return;
        if (state.getValue(SIDE)) level.destroyBlock(o, !player.isCreative(), player);
        else level.setBlock(o, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
    }

    /** Половина исчезла не от игрока (взрыв, поршень, команда): вторую тоже убрать. Если исчезла вторая — главная
     *  ломается с добычей (у второй своей добычи нет), иначе стол пропал бы бесследно. */
    public static void removed(Level level, BlockPos pos, BlockState state, BlockState newState) {
        if (level.isClientSide || newState.is(state.getBlock())) return;
        BlockPos o = other(pos, state);
        BlockState os = level.getBlockState(o);
        if (!os.is(state.getBlock()) || os.getValue(SIDE) == state.getValue(SIDE)) return;
        if (state.getValue(SIDE)) level.destroyBlock(o, true);
        else level.setBlock(o, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
    }
}
