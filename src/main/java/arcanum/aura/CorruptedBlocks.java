package arcanum.aura;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Блоки Скверны и очищения (разделы 13.3 и 15): порченые трава, листва и бревно, Цветок Чистоты.
 * Порченые блоки не осыпаются и не гниют сами — они «рубцы», которые убирает только очищение.
 */
public final class CorruptedBlocks {
    private CorruptedBlocks() {}

    /** Порченая трава: выделяет Скверну, при стадии «Порча» заражает соседнюю траву. */
    public static class Grass extends Block {
        public static final MapCodec<Grass> CODEC = simpleCodec(Grass::new);

        public Grass(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends Block> codec() {
            return CODEC;
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            Corruption.onCorruptedRandomTick(state, level, pos, random);
            // Трупник (17.2) растёт на порченой земле.
            if (level.getBlockState(pos).is(this)) arcanum.world.WorldFinds.sproutCorpseFlower(level, pos, random);
        }

        @Override
        public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
            if (random.nextInt(12) == 0) {
                level.addParticle(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), pos.getX() + random.nextDouble(), pos.getY() + 1.05, pos.getZ() + random.nextDouble(), 0, 0.02, 0);
            }
        }
    }

    /** Порченая листва: не опадает, выделяет Скверну, заражает листву рядом. */
    public static class Leaves extends Block {
        public static final MapCodec<Leaves> CODEC = simpleCodec(Leaves::new);

        public Leaves(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends Block> codec() {
            return CODEC;
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            Corruption.onCorruptedRandomTick(state, level, pos, random);
        }
    }

    /** Порченое бревно: сохраняет ось, выделяет Скверну, заражает брёвна рядом. */
    public static class Log extends RotatedPillarBlock {
        public static final MapCodec<Log> CODEC = simpleCodec(Log::new);

        public Log(Properties properties) {
            super(properties);
        }

        @Override
        public MapCodec<? extends RotatedPillarBlock> codec() {
            return CODEC;
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            Corruption.onCorruptedRandomTick(state, level, pos, random);
        }
    }

    /**
     * Цветок Чистоты (раздел 15): растёт только на обычной земле (порченая трава не входит в тег dirt),
     * поглощает в среднем 0.02 Скверны в секунду в своём чанке.
     */
    public static class PurityFlower extends FlowerBlock {
        public static final MapCodec<PurityFlower> CODEC = simpleCodec(PurityFlower::new);

        public PurityFlower(Properties properties) {
            super(MobEffects.REGENERATION, 7f, properties);
        }

        @Override
        public MapCodec<? extends FlowerBlock> codec() {
            return CODEC;
        }

        @Override
        protected boolean isRandomlyTicking(BlockState state) {
            return true;
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            Corruption.onPurityFlowerTick(level, pos);
        }
    }
}
