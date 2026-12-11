package arcanum.underside;

import arcanum.boss.MotherOfSlime;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Колыбель Матери (п. 4.82): кокон студня на троне чертога, неразрушимый. Вложить в неё Сердце Выводка — Матерь
 * поднимается из колыбели (Сердце тратится); пока Матерь жива, второе не примет. Пустой рукой — подсказка.
 */
public class MotherCradleBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    public MotherCradleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Reg.BROOD_HEART.get())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!(level instanceof ServerLevel server)) return ItemInteractionResult.SUCCESS;
        if (MotherChamber.mother(server, pos) != null) {
            player.displayClientMessage(Component.translatable("message.arcanum.cradle_busy"), true);
            return ItemInteractionResult.FAIL;
        }
        MotherOfSlime m = MotherChamber.awaken(server, pos);
        if (m == null) return ItemInteractionResult.FAIL;
        if (!player.getAbilities().instabuild) stack.shrink(1);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.arcanum.cradle_hint"), true);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource r) {
        if (r.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.ITEM_SLIME, pos.getX() + 0.2 + r.nextDouble() * 0.6, pos.getY() + 0.4 + r.nextDouble() * 0.7,
                    pos.getZ() + 0.2 + r.nextDouble() * 0.6, 0, 0.02, 0);
        }
        if (r.nextInt(5) == 0) {
            level.addParticle(net.minecraft.core.particles.ColorParticleOption.create(Reg.GLOW_FX.get(), (115 << 24) | 0x9CF070),
                    pos.getX() + 0.5 + (r.nextDouble() - 0.5) * 0.4, pos.getY() + 0.6, pos.getZ() + 0.5 + (r.nextDouble() - 0.5) * 0.4, 0, 0.01, 0);
        }
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return ItemStack.EMPTY;
    }
}
