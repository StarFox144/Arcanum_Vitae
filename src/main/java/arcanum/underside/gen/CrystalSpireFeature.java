package arcanum.underside.gen;

import arcanum.underside.flora.UndersideTags;
import arcanum.underside.logic.UndersideMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;

/**
 * Шпиль Изнанки (п. 4.99): плавно сужающийся, чуть изогнутый столб на земле острова (или сосулька под ним,
 * {@code hanging}). Низ — из {@code base}, тело — из {@code shell} со спиральной полосой {@code band}, на острие —
 * {@code crown}; с {@code buds} по бокам растут аметистовые почки. Растёт только в пустоту и останавливается,
 * упёршись во что-то твёрдое. {@code size} растягивает высоту (толщина растёт как корень из него).
 */
public class CrystalSpireFeature extends Feature<CrystalSpireFeature.Config> {
    public record Config(boolean hanging, BlockStateProvider base, BlockStateProvider shell, BlockStateProvider band,
                         BlockStateProvider crown, boolean buds, float size) implements FeatureConfiguration {
        public static final Codec<Config> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.fieldOf("hanging").forGetter(Config::hanging),
                BlockStateProvider.CODEC.fieldOf("base").forGetter(Config::base),
                BlockStateProvider.CODEC.fieldOf("shell").forGetter(Config::shell),
                BlockStateProvider.CODEC.fieldOf("band").forGetter(Config::band),
                BlockStateProvider.CODEC.fieldOf("crown").forGetter(Config::crown),
                Codec.BOOL.fieldOf("buds").forGetter(Config::buds),
                Codec.floatRange(0.5f, 2.5f).optionalFieldOf("size", 1f).forGetter(Config::size)).apply(i, Config::new));
    }

    public CrystalSpireFeature(Codec<Config> codec) {
        super(codec);
    }

    private static boolean open(BlockState s) {
        return s.isAir() || s.canBeReplaced();
    }

    @Override
    public boolean place(FeaturePlaceContext<Config> ctx) {
        WorldGenLevel level = ctx.level();
        RandomSource rnd = ctx.random();
        BlockPos o = ctx.origin();
        Config cfg = ctx.config();
        if (arcanum.underside.Underside.is(level.getLevel()) && UndersideMath.reserved(o.getX(), o.getZ())) return false;
        Direction grow = cfg.hanging() ? Direction.DOWN : Direction.UP;
        if (!open(level.getBlockState(o)) || !level.getBlockState(o.relative(grow.getOpposite())).is(UndersideTags.GROUND)) return false;
        int h = Math.round((cfg.hanging() ? 5 + rnd.nextInt(8) : UndersideMath.SPIRE_MIN_HEIGHT + rnd.nextInt(UndersideMath.SPIRE_EXTRA_HEIGHT)) * cfg.size());
        double base = (UndersideMath.SPIRE_MIN_RADIUS + rnd.nextDouble() * UndersideMath.SPIRE_EXTRA_RADIUS) * (cfg.hanging() ? 0.75 : 1)
                * Math.sqrt(cfg.size());
        double lx = (rnd.nextDouble() - 0.5) * 0.5, lz = (rnd.nextDouble() - 0.5) * 0.5;
        double twist = rnd.nextDouble() * Math.PI * 2;
        int dir = grow.getStepY();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        double cx = 0, cz = 0;
        int top = -1;
        for (int i = 0; i < h; i++) {
            double t = i / (double) (h - 1);
            double r = UndersideMath.spireRadius(base, t);
            cx = o.getX() + 0.5 + lx * i * t / cfg.size(); // наклон верхушки — как у обычного шпиля, не дальше соседнего чанка
            cz = o.getZ() + 0.5 + lz * i * t / cfg.size();
            int y = o.getY() + dir * i;
            if (!open(level.getBlockState(m.set(Math.floor(cx), y, Math.floor(cz))))) break;
            int ri = (int) Math.ceil(r) + 1;
            for (int dx = -ri; dx <= ri; dx++)
                for (int dz = -ri; dz <= ri; dz++) {
                    int px = (int) Math.floor(cx) + dx, pz = (int) Math.floor(cz) + dz;
                    double ddx = px + 0.5 - cx, ddz = pz + 0.5 - cz;
                    if (Math.hypot(ddx, ddz) > r) continue;
                    m.set(px, y, pz);
                    if (!open(level.getBlockState(m))) continue;
                    double a = Math.atan2(ddz, ddx);
                    BlockStateProvider p = t < 0.16 ? cfg.base() : Math.sin(a + i * 0.62 + twist) > 0.62 ? cfg.band() : cfg.shell();
                    level.setBlock(m, p.getState(rnd, m), Block.UPDATE_CLIENTS);
                    if (i == 0) root(level, rnd, cfg, m.immutable(), grow.getOpposite());
                }
            top = i;
        }
        if (top < 2) return top >= 0;
        m.set(Math.floor(cx), o.getY() + dir * (top + 1), Math.floor(cz));
        if (open(level.getBlockState(m))) level.setBlock(m, facing(cfg.crown().getState(rnd, m), grow), Block.UPDATE_CLIENTS);
        if (cfg.buds()) buds(level, rnd, o, top, base, lx, lz, dir);
        return true;
    }

    /** Нижнее кольцо на неровной земле: дотягивает столб до опоры (не выше 4 блоков), чтобы шпиль не висел над обрывом. */
    private static void root(WorldGenLevel level, RandomSource rnd, Config cfg, BlockPos from, Direction toGround) {
        BlockPos.MutableBlockPos m = from.mutable();
        for (int k = 0; k < 4; k++) {
            m.move(toGround);
            if (!open(level.getBlockState(m))) return;
            level.setBlock(m, cfg.base().getState(rnd, m), Block.UPDATE_CLIENTS);
        }
    }

    /** Почки аметиста на боках: от поверхности шпиля наружу, «лицом» от него. */
    private static void buds(WorldGenLevel level, RandomSource rnd, BlockPos o, int top, double base, double lx, double lz, int dir) {
        BlockState[] kinds = {Blocks.SMALL_AMETHYST_BUD.defaultBlockState(), Blocks.MEDIUM_AMETHYST_BUD.defaultBlockState(),
                Blocks.LARGE_AMETHYST_BUD.defaultBlockState(), Blocks.AMETHYST_CLUSTER.defaultBlockState()};
        int n = 3 + rnd.nextInt(5);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int k = 0; k < n; k++) {
            int i = 1 + rnd.nextInt(Math.max(1, top - 1));
            double t = i / (double) top;
            double r = UndersideMath.spireRadius(base, t);
            double a = rnd.nextDouble() * Math.PI * 2;
            double cx = o.getX() + 0.5 + lx * i * t + Math.cos(a) * (r + 0.7);
            double cz = o.getZ() + 0.5 + lz * i * t + Math.sin(a) * (r + 0.7);
            m.set(Math.floor(cx), o.getY() + dir * i, Math.floor(cz));
            Direction face = Direction.getNearest(Math.cos(a), 0, Math.sin(a));
            if (!level.getBlockState(m).isAir() || level.getBlockState(m.relative(face.getOpposite())).isAir()) continue;
            level.setBlock(m, facing(kinds[rnd.nextInt(kinds.length)], face), Block.UPDATE_CLIENTS);
        }
    }

    private static BlockState facing(BlockState s, Direction d) {
        return s.hasProperty(BlockStateProperties.FACING) ? s.setValue(BlockStateProperties.FACING, d) : s;
    }
}
