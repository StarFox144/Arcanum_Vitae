package arcanum.logistics;

import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Трубка эссенций (12.2–12.3). Соединяется с другими трубками, насосом (только вдоль его оси) и любым блоком
 * с хранилищем эссенций ({@link EssenceHandler}). Перенос — в {@link TubeBlockEntity}.
 * Подклассы: {@link ValveBlock} (выключается редстоуном) и {@link FilterTubeBlock} (пропускает одну эссенцию).
 */
public class TubeBlock extends BaseEntityBlock {
    public static final MapCodec<TubeBlock> CODEC = simpleCodec(TubeBlock::new);
    public static final Map<Direction, BooleanProperty> SIDES = PipeBlock.PROPERTY_BY_DIRECTION;
    private static final VoxelShape CORE = Block.box(5, 5, 5, 11, 11, 11);
    private static final Map<Direction, VoxelShape> ARMS = Map.of(
            Direction.DOWN, Block.box(6, 0, 6, 10, 5, 10), Direction.UP, Block.box(6, 11, 6, 10, 16, 10),
            Direction.NORTH, Block.box(6, 6, 0, 10, 10, 5), Direction.SOUTH, Block.box(6, 6, 11, 10, 10, 16),
            Direction.WEST, Block.box(0, 6, 6, 5, 10, 10), Direction.EAST, Block.box(11, 6, 6, 16, 10, 10));
    private final Map<BlockState, VoxelShape> shapes = new ConcurrentHashMap<>();

    public TubeBlock(Properties properties) {
        super(properties);
        // Все логические свойства по умолчанию выключены (у клапана — ещё и «запитан»).
        BlockState s = stateDefinition.any();
        for (Property<?> p : s.getProperties()) if (p instanceof BooleanProperty b) s = s.setValue(b, false);
        registerDefaultState(s);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        for (BooleanProperty p : SIDES.values()) builder.add(p);
    }

    /** Есть ли соединение со стороны d (по свойству состояния). */
    public static boolean connected(BlockState state, Direction d) {
        return state.getBlock() instanceof TubeBlock && state.getValue(SIDES.get(d));
    }

    /** Соединяется ли трубка в pos с соседом со стороны d. */
    public static boolean canConnect(LevelAccessor level, BlockPos pos, Direction d) {
        BlockPos n = pos.relative(d);
        BlockState ns = level.getBlockState(n);
        if (ns.getBlock() instanceof TubeBlock) return true;
        if (ns.getBlock() instanceof PumpBlock) return ns.getValue(PumpBlock.FACING).getAxis() == d.getAxis();
        return level instanceof Level l && l.isLoaded(n) && l.getCapability(EssenceHandler.BLOCK, n, d.getOpposite()) != null;
    }

    protected BlockState withConnections(LevelAccessor level, BlockPos pos, BlockState state) {
        for (Direction d : Direction.values()) state = state.setValue(SIDES.get(d), canConnect(level, pos, d));
        return state;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return withConnections(ctx.getLevel(), ctx.getClickedPos(), defaultBlockState());
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return state.setValue(SIDES.get(dir), canConnect(level, pos, dir));
    }

    /** Поставленная не игроком (команда, тест, структура) трубка тоже сразу соединяется с соседями. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (old.is(state.getBlock())) return;
        BlockState updated = refresh(level, pos, state);
        if (updated != state) level.setBlock(pos, updated, 3);
    }

    /** Состояние по окружению: соединения (у клапана — ещё сигнал редстоуна). */
    protected BlockState refresh(Level level, BlockPos pos, BlockState state) {
        return withConnections(level, pos, state);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        // Блок-сущность соседа (банка, дистиллятор) появляется после обновления формы — проверяем соединения ещё раз.
        BlockState updated = withConnections(level, pos, state);
        if (updated != state) level.setBlock(pos, updated, 3);
        if (level.getBlockEntity(pos) instanceof TubeBlockEntity be) be.wake();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.computeIfAbsent(state, s -> {
            VoxelShape shape = CORE;
            for (Direction d : Direction.values()) if (s.getValue(SIDES.get(d))) shape = Shapes.or(shape, ARMS.get(d));
            return shape;
        });
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TubeBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Reg.TUBE_BE.get(), TubeBlockEntity::serverTick);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof TubeBlockEntity be) be.spill();
        super.onRemove(state, level, pos, newState, moved);
    }
}
