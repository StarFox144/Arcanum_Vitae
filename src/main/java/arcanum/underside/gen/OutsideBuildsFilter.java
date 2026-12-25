package arcanum.underside.gen;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Фильтр {@code arcanum:outside_builds} (п. 4.100): декор Изнанки не ставится в постройках и в 4 блоках от них.
 * Без него соседний чанк, украшенный позже, заливал двор замка лужей или ронял крону на кровлю: постройка своего
 * чанка к тому времени уже стоит.
 */
public class OutsideBuildsFilter extends PlacementFilter {
    public static final OutsideBuildsFilter INSTANCE = new OutsideBuildsFilter();
    public static final MapCodec<OutsideBuildsFilter> CODEC = MapCodec.unit(() -> INSTANCE);
    public static final TagKey<Structure> BUILDS = TagKey.create(Registries.STRUCTURE, ArcanumMod.rl("underside_builds"));
    private static final int[][] AROUND = {{0, 0}, {4, 0}, {-4, 0}, {0, 4}, {0, -4}};

    @Override
    protected boolean shouldPlace(PlacementContext ctx, RandomSource random, BlockPos pos) {
        for (int[] o : AROUND) if (inside(ctx.getLevel(), pos.offset(o[0], 0, o[1]), BUILDS)) return false;
        return true;
    }

    /** Занята ли точка постройкой из тега. Знает это только генерация: в готовом мире — всегда нет. */
    public static boolean inside(WorldGenLevel level, BlockPos pos, TagKey<Structure> builds) {
        return level instanceof WorldGenRegion region
                && region.getLevel().structureManager().forWorldGenRegion(region).getStructureWithPieceAt(pos, builds).isValid();
    }

    @Override
    public PlacementModifierType<?> type() {
        return Reg.OUTSIDE_BUILDS.get();
    }
}
