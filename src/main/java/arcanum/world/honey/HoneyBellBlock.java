package arcanum.world.honey;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Медовый колокольчик (п. 4.102): поникшие колокольцы со светящимся нектаром; капли нектара падают с них. */
public class HoneyBellBlock extends FlowerBlock {
    public static final MapCodec<HoneyBellBlock> CODEC = simpleCodec(HoneyBellBlock::new);

    public HoneyBellBlock(Properties properties) {
        super(MobEffects.REGENERATION, 5f, properties);
    }

    @Override
    public MapCodec<? extends FlowerBlock> codec() {
        return CODEC;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (random.nextInt(10) == 0) {
            var off = state.getOffset(level, pos);
            level.addParticle(ParticleTypes.FALLING_NECTAR, pos.getX() + 0.5 + off.x + (random.nextDouble() - 0.5) * 0.3,
                    pos.getY() + 0.45, pos.getZ() + 0.5 + off.z + (random.nextDouble() - 0.5) * 0.3, 0, 0, 0);
        }
    }
}
