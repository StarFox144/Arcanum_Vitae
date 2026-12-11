package arcanum.weave;

import arcanum.client.ClientHooks;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Стол исследователя (6.3). ПКМ пергаментом или пером — положить; ПКМ пустой рукой — открыть Плетение;
 * Shift + ПКМ пустой рукой — забрать всё. Стол в два блока (п. 4.42, «стол + чернильница» из v1.0): хранилище — в главной
 * половине, вторая переадресует к ней.
 */
public class ResearchTableBlock extends BaseEntityBlock {
    public static final MapCodec<ResearchTableBlock> CODEC = simpleCodec(ResearchTableBlock::new);
    private static final VoxelShape SHAPE = arcanum.content.WideTable.shape(12, 14);

    public ResearchTableBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(arcanum.content.WideTable.FACING, net.minecraft.core.Direction.NORTH)
                .setValue(arcanum.content.WideTable.SIDE, false));
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        builder.add(arcanum.content.WideTable.FACING, arcanum.content.WideTable.SIDE);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext ctx) {
        return arcanum.content.WideTable.placement(this, ctx);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable net.minecraft.world.entity.LivingEntity placer,
                            net.minecraft.world.item.ItemStack stack) {
        arcanum.content.WideTable.placeSide(level, pos, state);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        arcanum.content.WideTable.playerBreaks(level, pos, state, player);
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        return state.setValue(arcanum.content.WideTable.FACING, rotation.rotate(state.getValue(arcanum.content.WideTable.FACING)));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(arcanum.content.WideTable.SIDE) ? null : new ResearchTableBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        pos = arcanum.content.WideTable.main(pos, state);
        if (!(level.getBlockEntity(pos) instanceof ResearchTableBlockEntity table)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!stack.is(arcanum.core.Reg.PARCHMENT.get()) && !stack.is(arcanum.core.Reg.QUILL.get())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) table.insert(stack);
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        pos = arcanum.content.WideTable.main(pos, state);
        if (!(level.getBlockEntity(pos) instanceof ResearchTableBlockEntity table)) return InteractionResult.PASS;
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide) {
                for (ItemStack s : table.takeAll()) if (!s.isEmpty() && !player.getInventory().add(s)) player.drop(s, false);
                player.displayClientMessage(Component.translatable("message.arcanum.table_emptied"), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (level.isClientSide) ClientHooks.openWeave(pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof ResearchTableBlockEntity table) {
            for (ItemStack s : table.takeAll()) Containers.dropItemStack(level, pos.getX(), pos.getY() + 1, pos.getZ(), s);
        }
        arcanum.content.WideTable.removed(level, pos, state, newState);
        super.onRemove(state, level, pos, newState, moved);
    }
}
