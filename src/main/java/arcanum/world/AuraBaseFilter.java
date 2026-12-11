package arcanum.world;

import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

/**
 * Фильтр генерации {@code arcanum:aura_base}: пропускает точку, только если естественная база ауры её чанка
 * не ниже {@code min_base}. База считается той же формулой, что и в игре ({@link ChunkAura#naturalBase}),
 * поэтому «лес с высокой аурой» из раздела 17.2 — это ровно те чанки, где Монокль потом покажет высокую базу.
 */
public class AuraBaseFilter extends PlacementFilter {
    public static final MapCodec<AuraBaseFilter> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.doubleRange(0, 10_000).fieldOf("min_base").forGetter(f -> f.minBase)).apply(i, AuraBaseFilter::new));

    private final double minBase;

    public AuraBaseFilter(double minBase) {
        this.minBase = minBase;
    }

    public double minBase() {
        return minBase;
    }

    @Override
    protected boolean shouldPlace(PlacementContext ctx, RandomSource random, BlockPos pos) {
        var level = ctx.getLevel();
        // Как у ауры чанка (ChunkAura.initialize): биом в центре чанка на высоте поверхности, а не в точке размещения —
        // иначе для подземной руды брался пещерный биом (база 150) вместо джунглей над ней.
        int mx = (pos.getX() & ~15) + 8, mz = (pos.getZ() & ~15) + 8;
        int y = Math.max(level.getMinBuildHeight(), ctx.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, mx, mz));
        return ChunkAura.naturalBase(level.getSeed(), level.getBiome(new BlockPos(mx, y, mz)), pos.getX() >> 4, pos.getZ() >> 4) >= minBase;
    }

    @Override
    public PlacementModifierType<?> type() {
        return Reg.AURA_BASE_FILTER.get();
    }
}
