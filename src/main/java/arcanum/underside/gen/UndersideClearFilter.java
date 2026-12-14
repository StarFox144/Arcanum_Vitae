package arcanum.underside.gen;

import arcanum.core.Reg;
import arcanum.underside.logic.UndersideMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

/** Фильтр {@code arcanum:underside_clear}: крупный декор Изнанки не ставится там, где код строит арены боссов. */
public class UndersideClearFilter extends PlacementFilter {
    public static final UndersideClearFilter INSTANCE = new UndersideClearFilter();
    public static final MapCodec<UndersideClearFilter> CODEC = MapCodec.unit(() -> INSTANCE);

    @Override
    protected boolean shouldPlace(PlacementContext ctx, RandomSource random, BlockPos pos) {
        return !UndersideMath.reserved(pos.getX(), pos.getZ());
    }

    @Override
    public PlacementModifierType<?> type() {
        return Reg.UNDERSIDE_CLEAR.get();
    }
}
