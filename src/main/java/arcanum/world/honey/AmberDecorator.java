package arcanum.world.honey;

import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;

import java.util.List;

/**
 * Янтарь на стволе (п. 4.102): с вероятностью probability у дерева на нижних блоках ствола (до высоты 4) в одну-две
 * стороны налипают натёки янтаря — смола, застывшая каплями.
 */
public class AmberDecorator extends TreeDecorator {
    public static final MapCodec<AmberDecorator> CODEC = Codec.floatRange(0f, 1f).fieldOf("probability")
            .xmap(AmberDecorator::new, d -> d.probability);

    private final float probability;

    public AmberDecorator(float probability) {
        this.probability = probability;
    }

    @Override
    protected TreeDecoratorType<?> type() {
        return Reg.AMBER_DECORATOR.get();
    }

    @Override
    public void place(Context context) {
        RandomSource random = context.random();
        if (random.nextFloat() >= probability) return;
        List<BlockPos> logs = context.logs();
        if (logs.isEmpty()) return;
        int base = logs.get(0).getY();
        int placed = 0, want = 1 + random.nextInt(3);
        for (int tries = 0; tries < 12 && placed < want; tries++) {
            BlockPos log = logs.get(random.nextInt(logs.size()));
            if (log.getY() - base > 4) continue;
            Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            BlockPos at = log.relative(side);
            if (!context.isAir(at)) continue;
            context.setBlock(at, Reg.AMBER_CLUSTER.get().defaultBlockState().setValue(AmethystClusterBlock.FACING, side));
            placed++;
        }
    }
}
