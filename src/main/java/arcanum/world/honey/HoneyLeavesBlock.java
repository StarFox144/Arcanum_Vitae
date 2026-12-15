package arcanum.world.honey;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Листва медового дерева (п. 4.102): золотая, с неё изредка капает мёд. */
public class HoneyLeavesBlock extends LeavesBlock {
    public static final MapCodec<HoneyLeavesBlock> CODEC = simpleCodec(HoneyLeavesBlock::new);

    public HoneyLeavesBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends LeavesBlock> codec() {
        return CODEC;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        super.animateTick(state, level, pos, random);
        if (random.nextInt(24) == 0 && level.isEmptyBlock(pos.below())) {
            level.addParticle(ParticleTypes.DRIPPING_HONEY, pos.getX() + 0.15 + random.nextDouble() * 0.7, pos.getY() - 0.05,
                    pos.getZ() + 0.15 + random.nextDouble() * 0.7, 0, 0, 0);
        }
    }
}
