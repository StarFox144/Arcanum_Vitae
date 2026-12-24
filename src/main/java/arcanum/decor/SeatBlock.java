package arcanum.decor;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Кресло и скамья (п. 4.128): лицо — куда смотрит сидящий; обивка красится красителем, соседние скамьи срастаются. */
public abstract class SeatBlock extends HorizontalDirectionalBlock implements Seat.Sittable {
    public static final EnumProperty<DyeColor> COLOR = EnumProperty.create("color", DyeColor.class);

    protected SeatBlock(Properties p) {
        super(p);
    }

    @Override
    public double seatHeight() {
        return 0.5;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        // с такой же мебелью в руке не садятся, а продолжают ряд
        if (stack.is(asItem())) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return dye(stack, state, level, pos, player) ? ItemInteractionResult.sidedSuccess(level.isClientSide) : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    /** Перекрасить обивку или ковёр; тот же цвет краситель не тратит. */
    static boolean dye(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player) {
        if (!(stack.getItem() instanceof DyeItem dye) || state.getValue(COLOR) == dye.getDyeColor() || !player.mayBuild()) return false;
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(COLOR, dye.getDyeColor()), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1f, 1f);
            stack.consume(1, player);
        }
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return Seat.sit(level, pos, player) ? InteractionResult.sidedSuccess(level.isClientSide) : InteractionResult.PASS;
    }

    /** Кресло мага: высокая спинка, подлокотники. */
    public static class Armchair extends SeatBlock {
        public static final MapCodec<Armchair> CODEC = simpleCodec(Armchair::new);
        private static final Turned SHAPE = new Turned(1, 0, 1, 15, 8, 15, 1, 8, 12, 15, 21, 15, 1, 8, 2, 3.5, 12, 12, 12.5, 8, 2, 15, 12, 12);

        public Armchair(Properties p) {
            super(p);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(COLOR, DyeColor.PURPLE));
        }

        @Override
        protected MapCodec<Armchair> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(FACING, COLOR);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE.get(state.getValue(FACING));
        }
    }

    /** Скамья: рядом стоящие с тем же лицом — одна длинная. LEFT и RIGHT — с точки зрения сидящего. */
    public static class Bench extends SeatBlock {
        public static final MapCodec<Bench> CODEC = simpleCodec(Bench::new);
        public static final BooleanProperty LEFT = BooleanProperty.create("left"), RIGHT = BooleanProperty.create("right");
        private static final Turned SHAPE = new Turned(0, 0, 2, 16, 8, 14.5, 0, 8, 12.5, 16, 16, 14.5);

        public Bench(Properties p) {
            super(p);
            registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(COLOR, DyeColor.PURPLE).setValue(LEFT, false).setValue(RIGHT, false));
        }

        @Override
        protected MapCodec<Bench> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
            b.add(FACING, COLOR, LEFT, RIGHT);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return joined(super.getStateForPlacement(ctx), ctx.getLevel(), ctx.getClickedPos());
        }

        private BlockState joined(BlockState s, BlockGetter level, BlockPos pos) {
            Direction f = s.getValue(FACING);
            return s.setValue(LEFT, same(level.getBlockState(pos.relative(f.getCounterClockWise())), f)).setValue(RIGHT, same(level.getBlockState(pos.relative(f.getClockWise())), f));
        }

        private boolean same(BlockState other, Direction facing) {
            return other.is(this) && other.getValue(FACING) == facing;
        }

        @Override
        protected BlockState updateShape(BlockState s, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos from) {
            Direction f = s.getValue(FACING);
            if (dir == f.getCounterClockWise()) return s.setValue(LEFT, same(other, f));
            if (dir == f.getClockWise()) return s.setValue(RIGHT, same(other, f));
            return s;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return SHAPE.get(state.getValue(FACING));
        }
    }
}
