package arcanum.underside;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Аналой Хора (п. 4.85): каменная подставка с раскрытой книгой песен на алтарной части Собора, неразрушимая. Позвонить
 * у неё в Колокольчик Хора — Хор нисходит под своды (колокольчик тратится); пока Хор поёт, второй не примет. Пустой
 * рукой — подсказка.
 */
public class ChoirLecternBlock extends Block {
    private static final VoxelShape SHAPE = Shapes.or(Block.box(3, 0, 3, 13, 2, 13), Block.box(6, 2, 6, 10, 11, 10), Block.box(1, 11, 2, 15, 15, 14));

    public ChoirLecternBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Reg.CHOIR_BELL.get())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!(level instanceof ServerLevel server)) return ItemInteractionResult.SUCCESS;
        if (!ChoirCathedral.choir(server, pos).isEmpty()) {
            player.displayClientMessage(Component.translatable("message.arcanum.lectern_busy"), true);
            return ItemInteractionResult.FAIL;
        }
        if (ChoirCathedral.awaken(server, pos).isEmpty()) return ItemInteractionResult.FAIL;
        if (!player.getAbilities().instabuild) stack.shrink(1);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.arcanum.lectern_hint"), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource r) {
        if (r.nextInt(3) == 0) {
            int[] colors = {0xB8C4E0, 0xB070E0, 0x8EE0B0};
            level.addParticle(ColorParticleOption.create(Reg.GLOW_FX.get(), (150 << 24) | colors[r.nextInt(3)]),
                    pos.getX() + 0.3 + r.nextDouble() * 0.4, pos.getY() + 1.0, pos.getZ() + 0.3 + r.nextDouble() * 0.4, 0, 0.02, 0);
        }
        if (r.nextInt(8) == 0) {
            level.addParticle(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 0, 0.03, 0);
        }
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return ItemStack.EMPTY;
    }
}
