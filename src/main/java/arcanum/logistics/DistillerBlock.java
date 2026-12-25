package arcanum.logistics;

import arcanum.core.Reg;
import arcanum.essence.Compositions;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Дистиллятор (12.2). ПКМ предметом — положить его в дистиллятор (только предметы с эссенциями), ПКМ пустой
 * рукой — забрать обратно. Воронки кладут предметы сами. Готовые эссенции уходят в соседние Банки.
 */
public class DistillerBlock extends BaseEntityBlock {
    public static final MapCodec<DistillerBlock> CODEC = simpleCodec(DistillerBlock::new);

    public DistillerBlock(Properties properties) {
        super(properties);
    }

    /** Форма из модели (веха «Арт»): топка, котёл и горловина под фильтр-колонну. */
    private static final VoxelShape SHAPE = Shapes.or(box(0, 0, 0, 16, 6, 16), box(2, 6, 2, 14, 12, 14), box(5, 12, 5, 11, 16, 11));

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DistillerBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Reg.DISTILLER_BE.get(), DistillerBlockEntity::serverTick);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof DistillerBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (Compositions.get(level, stack).isEmpty()) {
            player.displayClientMessage(Component.translatable("message.arcanum.distiller_nothing", stack.getHoverName()), true);
            return ItemInteractionResult.CONSUME;
        }
        ItemStack rest = be.input().insertItem(0, stack.copy(), false);
        int moved = stack.getCount() - rest.getCount();
        if (moved > 0 && !player.getAbilities().instabuild) stack.shrink(moved);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof DistillerBlockEntity be)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        ItemStack taken = be.input().extractItem(0, 64, false);
        if (!taken.isEmpty()) {
            if (!player.addItem(taken)) player.drop(taken, false);
        } else {
            player.displayClientMessage(Component.translatable("hud.arcanum.distiller." + be.status().name().toLowerCase()), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof DistillerBlockEntity be) {
            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), be.input().getStackInSlot(0));
            be.spill(level, pos);
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
