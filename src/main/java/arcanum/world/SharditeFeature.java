package arcanum.world;

import arcanum.core.Reg;
import arcanum.world.logic.SharditeMath;
import com.mojang.serialization.Codec;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/**
 * Жила Шардита (раздел 17.1): несколько кластеров на каменных гранях вокруг одной точки в пещере.
 * placed_feature выбирает точки (8 на чанк, Y −40…60); здесь — поиск пустоты у камня рядом с точкой
 * и выбор эссенции по окружению ({@link SharditeMath#pick}).
 */
public class SharditeFeature extends Feature<NoneFeatureConfiguration> {
    /** Насколько далеко от точки placed_feature ищется пустота у камня. */
    private static final int SEARCH = 6;
    private static final int SEARCH_TRIES = 32;
    /**
     * Подземелья, где дикие друзы не растут (п. 4.140): чанк, украшенный раньше соседнего, сажал друзу в готовый зал на
     * камень, который сосед потом вынимал, — и она оставалась висеть в воздухе.
     */
    private static final TagKey<net.minecraft.world.level.levelgen.structure.Structure> HALLS =
            TagKey.create(net.minecraft.core.registries.Registries.STRUCTURE, arcanum.ArcanumMod.rl("no_wild_shardite"));

    public SharditeFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        WorldGenLevel level = ctx.level();
        RandomSource rnd = ctx.random();
        BlockPos spot = findSpot(level, ctx.origin(), rnd);
        if (spot == null) return false;
        String essence = SharditeMath.pick(near(level, spot, FluidTags.LAVA, SharditeMath.LAVA_RADIUS),
                near(level, spot, FluidTags.WATER, SharditeMath.WATER_RADIUS), spot.getY(), rnd.nextDouble());
        return grow(level, spot, Reg.SHARDITE.get(essence).get(), SharditeMath.crystals(rnd.nextDouble()), rnd) > 0;
    }

    /** Ставит до {@code count} кластеров на камень вокруг {@code spot}; возвращает, сколько поставлено. */
    public static int grow(WorldGenLevel level, BlockPos spot, SharditeBlock block, int count, RandomSource rnd) {
        int placed = 0;
        for (int i = 0; i < count * 6 && placed < count; i++) {
            BlockPos p = i == 0 ? spot : spot.offset(rnd.nextInt(5) - 2, rnd.nextInt(5) - 2, rnd.nextInt(5) - 2);
            if (!isOpen(level.getBlockState(p))) continue;
            Direction face = supportFace(level, p, rnd);
            if (face == null || arcanum.underside.gen.OutsideBuildsFilter.inside(level, p, HALLS)) continue;
            boolean water = level.getFluidState(p).is(Fluids.WATER);
            BlockState state = block.defaultBlockState()
                    .setValue(AmethystClusterBlock.FACING, face)
                    .setValue(AmethystClusterBlock.WATERLOGGED, water);
            level.setBlock(p, state, Block.UPDATE_CLIENTS);
            placed++;
        }
        return placed;
    }

    /** Ближайшая к точке пустота (воздух или вода-источник), у которой есть каменная грань. */
    private static BlockPos findSpot(WorldGenLevel level, BlockPos origin, RandomSource rnd) {
        for (int i = 0; i < SEARCH_TRIES; i++) {
            BlockPos p = i == 0 ? origin : origin.offset(rnd.nextInt(2 * SEARCH + 1) - SEARCH,
                    rnd.nextInt(2 * SEARCH + 1) - SEARCH, rnd.nextInt(2 * SEARCH + 1) - SEARCH);
            if (p.getY() < level.getMinBuildHeight() + 1 || p.getY() > level.getMaxBuildHeight() - 2) continue;
            if (isOpen(level.getBlockState(p)) && supportFace(level, p, rnd) != null) return p;
        }
        return null;
    }

    private static boolean isOpen(BlockState state) {
        return state.isAir() || state.is(net.minecraft.world.level.block.Blocks.WATER) && state.getFluidState().isSource();
    }

    /** Случайное направление, в котором кластер «смотрит» от каменной грани; null — опоры нет. */
    private static Direction supportFace(WorldGenLevel level, BlockPos p, RandomSource rnd) {
        for (Direction face : Util.shuffledCopy(Direction.values(), rnd)) {
            BlockPos support = p.relative(face.getOpposite());
            BlockState s = level.getBlockState(support);
            if (s.is(BlockTags.BASE_STONE_OVERWORLD) && s.isFaceSturdy(level, support, face)) return face;
        }
        return null;
    }

    /** Есть ли жидкость с тегом в кубе радиуса {@code r} (с шагом 2 — лава и вода лежат пятнами). */
    private static boolean near(WorldGenLevel level, BlockPos spot, TagKey<Fluid> tag, int r) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx += 2) {
            for (int dy = -r; dy <= r; dy += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (level.getFluidState(m.setWithOffset(spot, dx, dy, dz)).is(tag)) return true;
                }
            }
        }
        return false;
    }
}
