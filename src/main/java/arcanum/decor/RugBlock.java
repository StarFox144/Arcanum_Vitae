package arcanum.decor;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Звёздный ковёр (п. 4.128): соседние куски одного цвета срастаются, кайма идёт только по краю. */
public class RugBlock extends Block {
    public static final MapCodec<RugBlock> CODEC = simpleCodec(RugBlock::new);
    private static final VoxelShape SHAPE = box(0, 0, 0, 16, 1, 16);

    public RugBlock(Properties p) {
        super(p);
        BlockState s = stateDefinition.any().setValue(SeatBlock.COLOR, DyeColor.BLUE);
        for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d), false);
        registerDefaultState(s);
    }

    @Override
    protected MapCodec<RugBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(SeatBlock.COLOR, PipeBlock.NORTH, PipeBlock.EAST, PipeBlock.SOUTH, PipeBlock.WEST);
    }

    private static boolean joins(BlockState a, BlockState b) {
        return b.is(a.getBlock()) && b.getValue(SeatBlock.COLOR) == a.getValue(SeatBlock.COLOR);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState s = defaultBlockState();
        DyeColor own = ctx.getItemInHand().getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).get(SeatBlock.COLOR);
        if (own != null) s = s.setValue(SeatBlock.COLOR, own);
        // без пометки о цвете новый кусок берёт цвет соседа: кладут обычно ковёр побольше
        else for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState n = ctx.getLevel().getBlockState(ctx.getClickedPos().relative(d));
            if (n.is(this)) s = s.setValue(SeatBlock.COLOR, n.getValue(SeatBlock.COLOR));
        }
        for (Direction d : Direction.Plane.HORIZONTAL)
            s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d), joins(s, ctx.getLevel().getBlockState(ctx.getClickedPos().relative(d))));
        return s;
    }

    @Override
    protected BlockState updateShape(BlockState s, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos from) {
        if (!canSurvive(s, level, pos)) return Blocks.AIR.defaultBlockState();
        // свой цвет мог смениться красителем — сверить все четыре стороны
        for (Direction d : Direction.Plane.HORIZONTAL)
            s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d), joins(s, d == dir ? other : level.getBlockState(pos.relative(d))));
        return s;
    }

    /** Постройки поворачиваются: стороны каймы — вместе с ними. */
    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        BlockState out = s;
        for (Direction d : Direction.Plane.HORIZONTAL)
            out = out.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(r.rotate(d)), s.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d)));
        return out;
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        BlockState out = s;
        for (Direction d : Direction.Plane.HORIZONTAL)
            out = out.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(m.mirror(d)), s.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d)));
        return out;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return !level.isEmptyBlock(pos.below());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!SeatBlock.dye(stack, state, level, pos, player)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide) {
            BlockState now = level.getBlockState(pos);
            level.setBlock(pos, Block.updateFromNeighbourShapes(now, level, pos), Block.UPDATE_ALL);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }
}
