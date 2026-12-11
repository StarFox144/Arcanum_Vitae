package arcanum.ritual;

import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.staff.StaffItem;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Матрица Ритуального алтаря (11.1): ставится в двух блоках над центральным пьедесталом. ПКМ посохом — начать
 * ритуал (25 эфира, со скидкой навершия), пустой рукой — узнать стабильность и ход ритуала.
 */
public class RitualMatrixBlock extends BaseEntityBlock {
    public static final MapCodec<RitualMatrixBlock> CODEC = simpleCodec(RitualMatrixBlock::new);
    private static final VoxelShape SHAPE = Block.box(4, 3, 4, 12, 13, 12);

    public RitualMatrixBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RitualMatrixBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Reg.RITUAL_MATRIX_BE.get(), RitualMatrixBlockEntity::serverTick);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!(stack.getItem() instanceof StaffItem)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!(level.getBlockEntity(pos) instanceof RitualMatrixBlockEntity be)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        player.displayClientMessage(be.start((ServerPlayer) player, stack), true);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level.getBlockEntity(pos) instanceof RitualMatrixBlockEntity be)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (be.phase() != RitualMatrixBlockEntity.Phase.IDLE) {
            player.displayClientMessage(Component.translatable("hud.arcanum.ritual." + be.phase().name().toLowerCase(),
                    be.preview().getHoverName(), Math.round(be.progress() * 100)), true);
        } else {
            AltarStructure st = AltarStructure.scan(level, pos);
            double s0 = st.stability(0, ChunkAura.get(level, pos).corruption());
            player.displayClientMessage(Component.translatable("message.arcanum.ritual.idle", String.format("%.1f", s0),
                    st.outer().size()), true);
        }
        return InteractionResult.CONSUME;
    }
}
