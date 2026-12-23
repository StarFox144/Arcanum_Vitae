package arcanum.gate;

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
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import org.jetbrains.annotations.Nullable;

/** Врата (п. 4.124): порог арки — хозяин всего сооружения. Саму арку рисует GateRenderer, столбы и свод держат {@link GatePartBlock}. */
public class GateBlock extends BaseEntityBlock {
    public static final MapCodec<GateBlock> CODEC = simpleCodec(GateBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    /** Разрушенные: часть камней лежит на земле, поднимет их Звёздное серебро. */
    public static final BooleanProperty BROKEN = BooleanProperty.create("broken");
    /** Проход открыт: завеса освещает всё вокруг. */
    public static final BooleanProperty LIT = net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT;

    public GateBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(BROKEN, false).setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, BROKEN, LIT);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return GateShape.of(0, 0, state.getValue(FACING));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation r) {
        return state.setValue(FACING, r.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror m) {
        return state.rotate(m.getRotation(state.getValue(FACING)));
    }

    // ---------- установка: арке нужно место 5×5 ----------

    public static boolean fits(LevelReader level, BlockPos pos, Direction facing, @Nullable BlockPlaceContext ctx) {
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() + GateShape.TOP >= level.getMaxBuildHeight()) return false;
        for (var cells : java.util.List.of(GateShape.PARTS, GateShape.HOLE))
            for (int[] c : cells) {
                BlockPos p = GateShape.cell(pos, facing, c[0], c[1]);
                BlockState s = level.getBlockState(p);
                if (!(ctx != null ? s.canBeReplaced(ctx) || s.canBeReplaced() : s.canBeReplaced())) return false;
            }
        return true;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction f = ctx.getHorizontalDirection().getOpposite();
        if (fits(ctx.getLevel(), ctx.getClickedPos(), f, ctx)) return defaultBlockState().setValue(FACING, f);
        if (ctx.getPlayer() != null) ctx.getPlayer().displayClientMessage(Component.translatable("message.arcanum.gate.no_room"), true);
        return null;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (level.isClientSide) return;
        raise(level, pos, state.getValue(FACING), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof GateBlockEntity be) be.placed(stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME) ? stack.getHoverName().getString() : "");
    }

    /** Поставить невидимые части арки; проём очистить от травы. */
    public static void raise(net.minecraft.world.level.LevelAccessor level, BlockPos pos, Direction facing, int flags) {
        for (int[] c : GateShape.HOLE) {
            BlockPos p = GateShape.cell(pos, facing, c[0], c[1]);
            if (!level.getBlockState(p).isAir()) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), flags);
        }
        for (int[] c : GateShape.PARTS) level.setBlock(GateShape.cell(pos, facing, c[0], c[1]), GatePartBlock.state(c[0], c[1], facing), flags);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof GateBlockEntity be) be.fall();
            super.onRemove(state, level, pos, newState, moved);
            for (int[] c : GateShape.PARTS) {
                BlockPos p = GateShape.cell(pos, state.getValue(FACING), c[0], c[1]);
                if (level.getBlockState(p).is(Reg.GATE_PART.get())) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            return;
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    // ---------- касания ----------

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        return Gates.useItem(stack, level, pos, player);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return Gates.use(level, pos, player);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GateBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, Reg.GATE_BE.get(), level.isClientSide ? GateBlockEntity::clientTick : GateBlockEntity::serverTick);
    }
}
