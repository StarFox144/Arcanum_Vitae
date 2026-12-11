package arcanum.underside;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Пьедестал «Эссенциального замка»: ПКМ кристаллом эссенции — вставить, пустой рукой — забрать кристалл или узнать,
 * чего ждёт пьедестал. Неразрушим.
 */
public class LockPedestalBlock extends BaseEntityBlock {
    public static final MapCodec<LockPedestalBlock> CODEC = simpleCodec(LockPedestalBlock::new);
    private static final VoxelShape SHAPE = Shapes.or(Block.box(2, 0, 2, 14, 3, 14), Block.box(4, 3, 4, 12, 12, 12), Block.box(3, 12, 3, 13, 14, 13));

    public LockPedestalBlock(Properties properties) {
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
        return new LockPedestalBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!(stack.getItem() instanceof arcanum.content.EssenceCrystalItem)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof LockPedestalBlockEntity be && player instanceof ServerPlayer sp) {
            arcanum.research.ResearchLogic.grant(sp, Labyrinths.PUZZLES_RESEARCH);
            if (be.insert((ServerLevel) level, sp, stack)) return ItemInteractionResult.CONSUME;
            sp.displayClientMessage(be.solved() ? Component.translatable("message.arcanum.lock_open") : be.requirement(), true);
        }
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof LockPedestalBlockEntity be && player instanceof ServerPlayer sp) {
            arcanum.research.ResearchLogic.grant(sp, Labyrinths.PUZZLES_RESEARCH);
            if (!be.item().isEmpty()) {
                ItemStack out = be.take();
                if (!sp.getInventory().add(out)) sp.drop(out, false);
            } else {
                sp.displayClientMessage(be.solved() ? Component.translatable("message.arcanum.lock_open") : be.requirement(), true);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof LockPedestalBlockEntity be && !be.item().isEmpty()) {
            net.minecraft.world.Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, be.item());
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
