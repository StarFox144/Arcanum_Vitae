package arcanum.gate;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Невидимая клетка арки Врат: столкновения, прицел и касания; ломают её — рушится вся арка. */
public class GatePartBlock extends Block {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final IntegerProperty X = IntegerProperty.create("x", 0, 2 * GateShape.SIDE), Y = IntegerProperty.create("y", 0, GateShape.TOP);

    public GatePartBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(X, 0).setValue(Y, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, X, Y);
    }

    public static BlockState state(int x, int y, Direction facing) {
        return Reg.GATE_PART.get().defaultBlockState().setValue(FACING, facing).setValue(X, x + GateShape.SIDE).setValue(Y, y);
    }

    /** Порог арки, которой принадлежит клетка. */
    public static BlockPos master(BlockState s, BlockPos pos) {
        return pos.relative(GateShape.right(s.getValue(FACING)), GateShape.SIDE - s.getValue(X)).below(s.getValue(Y));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // у разрушенных врат свод лежит на земле: над столбами пусто
        if (s.getValue(Y) >= GateShape.TOP - 1) {
            BlockState m = level.getBlockState(master(s, pos));
            if (m.is(Reg.GATE.get()) && m.getValue(GateBlock.BROKEN)) return net.minecraft.world.phys.shapes.Shapes.empty();
        }
        return GateShape.of(s.getValue(X) - GateShape.SIDE, s.getValue(Y), s.getValue(FACING));
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState s, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected float getShadeBrightness(BlockState s, BlockGetter level, BlockPos pos) {
        return 1f;
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        return s.rotate(m.getRotation(s.getValue(FACING))).setValue(X, 2 * GateShape.SIDE - s.getValue(X));
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState s, Player player) {
        BlockPos m = master(s, pos);
        if (!level.isClientSide && level.getBlockState(m).is(Reg.GATE.get())) level.destroyBlock(m, !player.getAbilities().instabuild && player.hasCorrectToolForDrops(s), player);
        return super.playerWillDestroy(level, pos, s, player);
    }

    /** Взрыв или команда: без одного камня арка не стоит. */
    @Override
    protected void onRemove(BlockState s, Level level, BlockPos pos, BlockState now, boolean moved) {
        super.onRemove(s, level, pos, now, moved);
        if (s.is(now.getBlock()) || level.isClientSide) return;
        BlockPos m = master(s, pos);
        if (level.getBlockState(m).is(Reg.GATE.get())) level.destroyBlock(m, true);
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(Reg.GATE_ITEM.get());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return Gates.useItem(stack, level, master(s, pos), player);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return Gates.use(level, master(s, pos), player);
    }
}
