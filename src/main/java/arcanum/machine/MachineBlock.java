package arcanum.machine;

import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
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
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/** Большая машина (п. 4.132): передняя средняя клетка — хозяин всей постройки 3×3; остальные держит {@link MachinePartBlock}. */
public class MachineBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    /** Работает: светит вокруг. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    private final MachineKind kind;
    private final MapCodec<MachineBlock> codec;

    public MachineBlock(MachineKind kind, Properties p) {
        super(p);
        this.kind = kind;
        this.codec = simpleCodec(q -> new MachineBlock(kind, q));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));
    }

    public MachineKind kind() {
        return kind;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return codec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, LIT);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return kind.shape(0, 0, 0, state.getValue(FACING));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation r) {
        return state.setValue(FACING, r.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror m) {
        return state.rotate(m.getRotation(state.getValue(FACING)));
    }

    // ---------- установка ----------

    private static void cells(MachineKind kind, BlockPos pos, Direction f, Consumer<int[]> each) {
        for (int y = 0; y < kind.height; y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++)
            if (x != 0 || y != 0 || z != 0) each.accept(new int[]{x, y, z});
    }

    public static boolean fits(MachineKind kind, LevelReader level, BlockPos pos, Direction f, @Nullable BlockPlaceContext ctx) {
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() + kind.height > level.getMaxBuildHeight()) return false;
        boolean[] ok = {true};
        cells(kind, pos, f, c -> {
            BlockState s = level.getBlockState(MachineKind.cell(pos, f, c[0], c[1], c[2]));
            ok[0] &= s.canBeReplaced() || ctx != null && s.canBeReplaced(ctx);
        });
        return ok[0];
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction f = ctx.getHorizontalDirection().getOpposite();
        if (fits(kind, ctx.getLevel(), ctx.getClickedPos(), f, ctx)) return defaultBlockState().setValue(FACING, f);
        if (ctx.getPlayer() != null) ctx.getPlayer().displayClientMessage(Component.translatable("message.arcanum.machine.no_room", kind.height), true);
        return null;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (level.isClientSide) return;
        raise(level, pos, state.getValue(FACING), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof MachineBlockEntity be) be.placed();
    }

    /** Поставить невидимые клетки машины. */
    public void raise(LevelAccessor level, BlockPos pos, Direction f, int flags) {
        cells(kind, pos, f, c -> level.setBlock(MachineKind.cell(pos, f, c[0], c[1], c[2]), MachinePartBlock.state(c[0], c[1], c[2], f), flags));
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!state.is(now.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof MachineBlockEntity be) be.fall();
            super.onRemove(state, level, pos, now, moved);
            Direction f = state.getValue(FACING);
            cells(kind, pos, f, c -> {
                BlockPos p = MachineKind.cell(pos, f, c[0], c[1], c[2]);
                BlockState s = level.getBlockState(p);
                if (s.is(Reg.MACHINE_PART.get()) && MachinePartBlock.master(s, p).equals(pos)) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            });
            return;
        }
        super.onRemove(state, level, pos, now, moved);
    }

    // ---------- касания, сигнал ----------

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return Machines.useItem(stack, level, pos, player);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return Machines.use(level, pos, player);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof MachineBlockEntity be ? be.signal() : 0;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return switch (kind) {
            case MILLSTONES -> new MillstonesBlockEntity(pos, state);
            case FURNACE -> new EtherFurnaceBlockEntity(pos, state);
            case ASSEMBLY -> new AssemblyStandBlockEntity(pos, state);
            case CALLER -> new OreCallerBlockEntity(pos, state);
            case REAPER -> new ReaperBlockEntity(pos, state);
        };
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? (l, p, s, be) -> ((MachineBlockEntity) be).clientTick() : (l, p, s, be) -> ((MachineBlockEntity) be).serverTick();
    }
}
