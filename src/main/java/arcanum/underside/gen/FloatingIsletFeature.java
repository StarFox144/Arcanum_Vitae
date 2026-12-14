package arcanum.underside.gen;

import arcanum.underside.logic.UndersideMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

/**
 * Парящий островок (п. 4.99): перевёрнутый купол из камня с почвой сверху, растениями на макушке, каменной
 * «сосулькой» снизу и свисающими корнями или кристаллами. Ставится только в пустоту — с островами и арками
 * не сливается.
 */
public class FloatingIsletFeature extends Feature<FloatingIsletFeature.Config> {
    public record Config(BlockStateProvider top, BlockStateProvider soil, BlockStateProvider body,
                         BlockStateProvider decor, float decorChance, BlockStateProvider hang, float hangChance)
            implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockStateProvider.CODEC.fieldOf("top").forGetter(Config::top),
                BlockStateProvider.CODEC.fieldOf("soil").forGetter(Config::soil),
                BlockStateProvider.CODEC.fieldOf("body").forGetter(Config::body),
                BlockStateProvider.CODEC.fieldOf("decor").forGetter(Config::decor),
                Codec.floatRange(0, 1).fieldOf("decor_chance").forGetter(Config::decorChance),
                BlockStateProvider.CODEC.fieldOf("hang").forGetter(Config::hang),
                Codec.floatRange(0, 1).fieldOf("hang_chance").forGetter(Config::hangChance)).apply(i, Config::new));
    }

    public FloatingIsletFeature(Codec<Config> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> ctx) {
        WorldGenLevel level = ctx.level();
        RandomSource rnd = ctx.random();
        BlockPos o = ctx.origin();
        Config cfg = ctx.config();
        if (arcanum.underside.Underside.is(level.getLevel()) && UndersideMath.reserved(o.getX(), o.getZ())) return false;
        double r = UndersideMath.ISLET_MIN_RADIUS + rnd.nextInt(UndersideMath.ISLET_EXTRA_RADIUS) + rnd.nextDouble() * 0.6;
        int depth = (int) r + 1 + rnd.nextInt(3);
        int ri = (int) Math.ceil(r) + 1;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = -depth - 4; dy <= 2; dy++)
            for (int dx = -ri; dx <= ri; dx++)
                for (int dz = -ri; dz <= ri; dz++)
                    if (!level.isEmptyBlock(m.setWithOffset(o, dx, dy, dz))) return false;
        // Край неровный: радиус меняется по углу двумя волнами со случайной фазой.
        double p1 = rnd.nextDouble() * Math.PI * 2, p2 = rnd.nextDouble() * Math.PI * 2;
        int[][] bottom = new int[2 * ri + 1][2 * ri + 1];
        for (int[] row : bottom) java.util.Arrays.fill(row, Integer.MIN_VALUE);
        for (int k = 0; k <= depth; k++) {
            double rk = UndersideMath.isletRadius(r, k, depth);
            if (rk <= 0) break;
            for (int dx = -ri; dx <= ri; dx++)
                for (int dz = -ri; dz <= ri; dz++) {
                    double a = Math.atan2(dz, dx);
                    double edge = 1 + 0.16 * Math.sin(3 * a + p1) + 0.09 * Math.sin(5 * a + p2);
                    if (Math.hypot(dx, dz) > rk * edge + 0.25) continue;
                    m.setWithOffset(o, dx, -k, dz);
                    BlockState s = k == 0 ? cfg.top().getState(rnd, m) : k <= 1 + (dx * 31 + dz * 17 & 1) ? cfg.soil().getState(rnd, m) : cfg.body().getState(rnd, m);
                    level.setBlock(m, s, Block.UPDATE_CLIENTS);
                    bottom[dx + ri][dz + ri] = -k;
                }
        }
        // «Сосулька» снизу по центру.
        int tail = 1 + rnd.nextInt(3);
        int low = bottom[ri][ri];
        for (int i = 1; i <= tail && low != Integer.MIN_VALUE; i++) {
            m.setWithOffset(o, 0, low - i, 0);
            level.setBlock(m, cfg.body().getState(rnd, m), Block.UPDATE_CLIENTS);
            bottom[ri][ri] = low - i;
        }
        for (int dx = -ri; dx <= ri; dx++)
            for (int dz = -ri; dz <= ri; dz++) {
                if (bottom[dx + ri][dz + ri] == Integer.MIN_VALUE) continue;
                if (rnd.nextFloat() < cfg.decorChance()) {
                    m.setWithOffset(o, dx, 1, dz);
                    BlockState s = cfg.decor().getState(rnd, m);
                    if (level.isEmptyBlock(m) && s.canSurvive(level, m)) level.setBlock(m, s, Block.UPDATE_CLIENTS);
                }
                if (rnd.nextFloat() < cfg.hangChance()) {
                    m.setWithOffset(o, dx, bottom[dx + ri][dz + ri] - 1, dz);
                    BlockState s = cfg.hang().getState(rnd, m);
                    if (level.isEmptyBlock(m) && s.canSurvive(level, m)) level.setBlock(m, s, Block.UPDATE_CLIENTS);
                }
            }
        return true;
    }
}
