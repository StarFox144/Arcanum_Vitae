package arcanum.staff;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Плита Эфирного моста (п. 4.80): светящийся полупрозрачный блок без предмета и добычи. Тает сам: за 2 секунды до
 * конца начинает мерцать (FADING), затем рассыпается искрами. Запланированный тик хранится с чанком — мост растает и
 * после перезапуска.
 */
public class EtherBridgeBlock extends TransparentBlock {
    public static final MapCodec<EtherBridgeBlock> CODEC = simpleCodec(EtherBridgeBlock::new);
    public static final BooleanProperty FADING = BooleanProperty.create("fading");
    /** Сколько тиков плита мерцает перед тем, как растаять. */
    public static final int FADE_TICKS = 40;

    public EtherBridgeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FADING, false));
    }

    @Override
    protected MapCodec<? extends TransparentBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FADING);
    }

    /** Поставленная плита растает через life тиков (последние FADE_TICKS — мерцая). */
    public static void schedule(ServerLevel level, BlockPos pos, int life) {
        level.scheduleTick(pos, level.getBlockState(pos).getBlock(), Math.max(1, life - FADE_TICKS));
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(FADING)) {
            level.setBlock(pos, state.setValue(FADING, true), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, this, FADE_TICKS);
            return;
        }
        level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
        level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 0.5f, 1.18f);
        level.removeBlock(pos, false);
    }

    /** Соседние плиты не рисуют общую грань — мост выглядит сплошным, как стекло. */
    @Override
    protected boolean skipRendering(BlockState state, BlockState adjacent, Direction side) {
        return adjacent.is(this) || super.skipRendering(state, adjacent, side);
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return ItemStack.EMPTY;
    }
}
