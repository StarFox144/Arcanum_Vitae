package arcanum.machine;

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
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Невидимая клетка большой машины: столкновения, касания и вход для воронок, големов и трубок с любой стороны; ломают её — рушится вся машина. */
public class MachinePartBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final IntegerProperty X = IntegerProperty.create("x", 0, 2 * MachineKind.SIDE), Y = IntegerProperty.create("y", 0, MachineKind.MAX_TOP),
            Z = IntegerProperty.create("z", 0, MachineKind.DEPTH);

    public MachinePartBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(X, 0).setValue(Y, 0).setValue(Z, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, X, Y, Z);
    }

    public static BlockState state(int x, int y, int z, Direction f) {
        return Reg.MACHINE_PART.get().defaultBlockState().setValue(FACING, f).setValue(X, x + MachineKind.SIDE).setValue(Y, y).setValue(Z, z);
    }

    /** Хозяин машины, которой принадлежит клетка. */
    public static BlockPos master(BlockState s, BlockPos pos) {
        Direction f = s.getValue(FACING);
        return pos.relative(MachineKind.right(f), MachineKind.SIDE - s.getValue(X)).relative(f, s.getValue(Z)).below(s.getValue(Y));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState s, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return level.getBlockState(master(s, pos)).getBlock() instanceof MachineBlock m
                ? m.kind().shape(s.getValue(X) - MachineKind.SIDE, s.getValue(Y), s.getValue(Z), s.getValue(FACING)) : Shapes.block();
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
        return s.rotate(m.getRotation(s.getValue(FACING))).setValue(X, 2 * MachineKind.SIDE - s.getValue(X));
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState s, Player player) {
        BlockPos m = master(s, pos);
        if (!level.isClientSide && level.getBlockState(m).getBlock() instanceof MachineBlock)
            level.destroyBlock(m, !player.getAbilities().instabuild && player.hasCorrectToolForDrops(s), player);
        return super.playerWillDestroy(level, pos, s, player);
    }

    /** Взрыв или команда: без одной клетки машина не стоит. */
    @Override
    protected void onRemove(BlockState s, Level level, BlockPos pos, BlockState now, boolean moved) {
        super.onRemove(s, level, pos, now, moved);
        if (s.is(now.getBlock()) || level.isClientSide) return;
        BlockPos m = master(s, pos);
        if (level.getBlockState(m).getBlock() instanceof MachineBlock) level.destroyBlock(m, true);
    }

    @Override
    public ItemStack getCloneItemStack(BlockState s, HitResult target, LevelReader level, BlockPos pos, Player player) {
        return new ItemStack(level.getBlockState(master(s, pos)).getBlock());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return Machines.useItem(stack, level, master(s, pos), player);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return Machines.use(level, master(s, pos), player);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState s, Level level, BlockPos pos) {
        return level.getBlockEntity(master(s, pos)) instanceof MachineBlockEntity be ? be.signal() : 0;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MachinePartBlockEntity(pos, state);
    }
}
