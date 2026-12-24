package arcanum.decor;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.jetbrains.annotations.Nullable;

/** Мебель, на которой вещи лежат напоказ (п. 4.128): стеклянная витрина и настенная полка. */
public abstract class ShowBlock extends BaseEntityBlock implements ShowBlockEntity.Shows {
    protected ShowBlock(Properties p) {
        super(p);
    }

    /** На какое место показывает игрок. */
    protected abstract int slot(BlockState state, BlockPos pos, BlockHitResult hit);

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ShowBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        // такую же мебель в руке не выставляют, а ставят рядом
        if (stack.is(asItem())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (stack.isEmpty() || !player.mayBuild()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return swap(state, level, pos, player, stack, hit) ? ItemInteractionResult.sidedSuccess(level.isClientSide) : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return player.mayBuild() && swap(state, level, pos, player, ItemStack.EMPTY, hit) ? InteractionResult.sidedSuccess(level.isClientSide) : InteractionResult.PASS;
    }

    private boolean swap(BlockState state, Level level, BlockPos pos, Player player, ItemStack stack, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof ShowBlockEntity be) || !be.swap(slot(state, pos, hit), player, stack)) return false;
        if (!level.isClientSide)
            level.playSound(null, pos, stack.isEmpty() ? SoundEvents.ITEM_FRAME_REMOVE_ITEM : SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8f, 1.1f);
        return true;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!state.is(now.getBlock()) && level.getBlockEntity(pos) instanceof ShowBlockEntity be) {
            Containers.dropContents(level, pos, be.items());
            level.updateNeighbourForOutputSignal(pos, this);
        }
        super.onRemove(state, level, pos, now, moved);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof ShowBlockEntity be ? be.filled() * 15 / slots() : 0;
    }

    /** Витрина: вещь парит под стеклянным колпаком и поворачивается. */
    public static class DisplayCase extends ShowBlock {
        public static final MapCodec<DisplayCase> CODEC = simpleCodec(DisplayCase::new);
        private static final VoxelShape SHAPE = box(1.5, 0, 1.5, 14.5, 16, 14.5);

        public DisplayCase(Properties p) {
            super(p);
        }

        @Override
        protected MapCodec<DisplayCase> codec() {
            return CODEC;
        }

        @Override
        public int slots() {
            return 1;
        }

        @Override
        protected int slot(BlockState state, BlockPos pos, BlockHitResult hit) {
            return 0;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE;
        }
    }

    /** Полка: три места в ряд, висит на стене. */
    public static class WallShelf extends ShowBlock {
        public static final MapCodec<WallShelf> CODEC = simpleCodec(WallShelf::new);
        public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
        private static final Turned SHAPE = new Turned(0, 4, 9, 16, 14, 16);

        public WallShelf(Properties p) {
            super(p);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
        }

        @Override
        protected MapCodec<WallShelf> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(FACING);
        }

        @Override
        public int slots() {
            return 3;
        }

        @Override
        protected BlockState rotate(BlockState s, Rotation r) {
            return s.setValue(FACING, r.rotate(s.getValue(FACING)));
        }

        @Override
        protected BlockState mirror(BlockState s, Mirror m) {
            return s.rotate(m.getRotation(s.getValue(FACING)));
        }

        /** Места считаются слева направо для того, кто смотрит на полку. */
        @Override
        protected int slot(BlockState state, BlockPos pos, BlockHitResult hit) {
            Direction right = state.getValue(FACING).getCounterClockWise();
            var v = hit.getLocation().subtract(pos.getX() + 0.5, 0, pos.getZ() + 0.5);
            double along = v.x * right.getStepX() + v.z * right.getStepZ() + 0.5;
            return Math.clamp((int) Math.floor(along * 3), 0, 2);
        }

        @Nullable
        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            for (Direction d : ctx.getNearestLookingDirections()) {
                if (!d.getAxis().isHorizontal()) continue;
                BlockState s = defaultBlockState().setValue(FACING, d.getOpposite());
                if (s.canSurvive(ctx.getLevel(), ctx.getClickedPos())) return s;
            }
            return null;
        }

        @Override
        protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            Direction f = state.getValue(FACING);
            return level.getBlockState(pos.relative(f.getOpposite())).isFaceSturdy(level, pos.relative(f.getOpposite()), f);
        }

        @Override
        protected BlockState updateShape(BlockState s, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos from) {
            return dir == s.getValue(FACING).getOpposite() && !canSurvive(s, level, pos) ? Blocks.AIR.defaultBlockState() : s;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE.get(state.getValue(FACING));
        }
    }
}
