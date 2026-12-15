package arcanum.world.honey;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Медовая лужа (п. 4.102): неровное пятно радиуса 2–4 в земле — блоки мёда вровень с травой, по краю — кайма из сот,
 * местами с выступающими сотами, вокруг — медовые колокольчики. Только на ровной траве (перепад до 1 блока).
 */
public class HoneyPuddleFeature extends Feature<NoneFeatureConfiguration> {
    public HoneyPuddleFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        WorldGenLevel level = ctx.level();
        RandomSource random = ctx.random();
        BlockPos origin = ctx.origin();
        while (origin.getY() > level.getMinBuildHeight() + 2 && level.isEmptyBlock(origin.below())) origin = origin.below();
        BlockPos ground = origin.below();
        if (!level.getBlockState(ground).is(BlockTags.DIRT)) return false;
        double r = 2.0 + random.nextDouble() * 2.0;
        double sx = 0.8 + random.nextDouble() * 0.5, sz = 0.8 + random.nextDouble() * 0.5;
        int R = (int) Math.ceil(r * 1.4) + 1;
        // ровно ли: все точки пятна — на высоте ground ± 1
        for (int dx = -R; dx <= R; dx += 2)
            for (int dz = -R; dz <= R; dz += 2) {
                BlockPos top = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, ground.offset(dx, 0, dz));
                if (Math.abs(top.getY() - 1 - ground.getY()) > 1) return false;
            }
        boolean any = false;
        for (int dx = -R; dx <= R; dx++)
            for (int dz = -R; dz <= R; dz++) {
                double d = Math.sqrt((dx / sx) * (dx / sx) + (dz / sz) * (dz / sz)) + random.nextDouble() * 0.6;
                BlockPos at = ground.offset(dx, 0, dz);
                BlockState here = level.getBlockState(at);
                if (!here.is(BlockTags.DIRT) || !level.isEmptyBlock(at.above()) && !level.getBlockState(at.above()).canBeReplaced()) continue;
                if (d <= r) {
                    level.setBlock(at, Blocks.HONEY_BLOCK.defaultBlockState(), 2);
                    level.setBlock(at.below(), Blocks.HONEYCOMB_BLOCK.defaultBlockState(), 2);
                    if (!level.isEmptyBlock(at.above())) level.setBlock(at.above(), Blocks.AIR.defaultBlockState(), 2);
                    any = true;
                } else if (d <= r + 1.0) {
                    level.setBlock(at, Blocks.HONEYCOMB_BLOCK.defaultBlockState(), 2);
                    if (random.nextInt(7) == 0 && level.isEmptyBlock(at.above()))
                        level.setBlock(at.above(), Blocks.HONEYCOMB_BLOCK.defaultBlockState(), 2);
                } else if (d <= r + 2.6 && random.nextInt(5) == 0 && level.isEmptyBlock(at.above())
                        && arcanum.core.Reg.HONEY_BELL.get().defaultBlockState().canSurvive(level, at.above())) {
                    level.setBlock(at.above(), arcanum.core.Reg.HONEY_BELL.get().defaultBlockState(), 2);
                }
            }
        return any;
    }
}
