package arcanum.hive;

import arcanum.core.Fx;
import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Королевская сота (п. 4.125) посреди Великого улья: запечатана воском, внутри спит Королева. Будит её подношение — медовый
 * колокольчик. После победы сота пуста; царское молочко запечатывает её снова. Не ломается.
 */
public class RoyalCellBlock extends BaseEntityBlock {
    public static final MapCodec<RoyalCellBlock> CODEC = simpleCodec(RoyalCellBlock::new);
    public static final BooleanProperty SEALED = BooleanProperty.create("sealed");

    public RoyalCellBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SEALED, true));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SEALED);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        boolean sealed = state.getValue(SEALED);
        if (sealed ? !stack.is(Reg.HONEY_BELL_ITEM.get()) : !stack.is(Reg.ROYAL_JELLY.get())) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof RoyalCellBlockEntity cell) {
            if (sealed) {
                if (level.getDifficulty() == Difficulty.PEACEFUL) {
                    player.displayClientMessage(Component.translatable("message.arcanum.cell.peaceful"), true);
                    return ItemInteractionResult.CONSUME;
                }
                if (cell.wake(server) != null) stack.consume(1, player);
            } else if (cell.seal(server)) {
                stack.consume(1, player);
                player.displayClientMessage(Component.translatable("message.arcanum.cell.sealed"), true);
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server && server.getBlockEntity(pos) instanceof RoyalCellBlockEntity cell) {
            if (cell.queenAlive(server)) return InteractionResult.PASS;
            player.displayClientMessage(Component.translatable(state.getValue(SEALED) ? "message.arcanum.cell.asleep" : "message.arcanum.cell.empty"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        double x = pos.getX() + random.nextDouble(), z = pos.getZ() + random.nextDouble();
        if (state.getValue(SEALED)) {
            level.addParticle(Fx.mote(0xFFC24A, 0.7f), x, pos.getY() + 1.3, z, 0, 0.02 + random.nextDouble() * 0.02, 0);
            if (random.nextInt(24) == 0) level.playLocalSound(pos, Reg.sfx("block.royal_cell.hum"), SoundSource.BLOCKS, 0.7f, 0.9f + random.nextFloat() * 0.15f, false);
        } else if (random.nextInt(4) == 0) level.addParticle(ParticleTypes.LANDING_HONEY, x, pos.getY() + 1.1, z, 0, 0, 0);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RoyalCellBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || state.getValue(SEALED) ? null : createTickerHelper(type, Reg.ROYAL_CELL_BE.get(), RoyalCellBlockEntity::serverTick);
    }
}
