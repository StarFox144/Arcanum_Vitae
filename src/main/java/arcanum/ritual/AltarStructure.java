package arcanum.ritual;

import arcanum.ArcanumMod;
import arcanum.ritual.logic.AltarMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Снимок алтаря (11.1): центральный пьедестал в {@link AltarMath#MATRIX_HEIGHT} блоках под матрицей, внешние
 * пьедесталы на его высоте в 2–5 блоках, стабилизаторы в поле 11×11 на высоте пьедесталов и до двух блоков выше.
 * Стабилизаторы задаются тегами блоков {@code arcanum:altar_stabilizers/*} (раздел 23.1: «стабилизаторы алтаря»).
 */
public record AltarStructure(BlockPos center, @Nullable PedestalBlockEntity centerPedestal,
                             List<PedestalBlockEntity> outer, double symmetry, double stabilizers) {
    public static final TagKey<Block> CANDLES = tag("candles");
    public static final TagKey<Block> SKULLS = tag("skulls");
    public static final TagKey<Block> CRYSTALS = tag("crystals");

    private static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK, ArcanumMod.rl("altar_stabilizers/" + name));
    }

    public static AltarStructure scan(Level level, BlockPos matrix) {
        BlockPos center = matrix.below(AltarMath.MATRIX_HEIGHT);
        PedestalBlockEntity c = level.getBlockEntity(center) instanceof PedestalBlockEntity p ? p : null;
        List<PedestalBlockEntity> outer = new ArrayList<>();
        List<int[]> offsets = new ArrayList<>();
        List<int[]> stabs = new ArrayList<>();
        int r = AltarMath.PEDESTAL_MAX;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0) continue;
                double dist = Math.sqrt(dx * dx + dz * dz);
                BlockPos p = center.offset(dx, 0, dz);
                if (dist >= AltarMath.PEDESTAL_MIN && dist <= r + 0.5 && level.getBlockEntity(p) instanceof PedestalBlockEntity pe) {
                    outer.add(pe);
                    offsets.add(new int[]{dx, dz});
                }
                for (int dy = 0; dy <= 2; dy++) {
                    int v = stabilizerHalves(level.getBlockState(center.offset(dx, dy, dz)));
                    if (v > 0) stabs.add(new int[]{dx, dy, dz, v});
                }
            }
        }
        return new AltarStructure(center, c, outer, AltarMath.symmetry(offsets), AltarMath.stabilizers(stabs));
    }

    /** Сила стабилизатора в половинках: свеча — 1 (0.5), череп — 2 (1), кристалл Порядка — 4 (2). */
    public static int stabilizerHalves(BlockState state) {
        if (state.is(CRYSTALS)) return 4;
        if (state.is(SKULLS)) return 2;
        if (state.is(CANDLES)) return 1;
        return 0;
    }

    public ItemStack centerItem() {
        return centerPedestal == null ? ItemStack.EMPTY : centerPedestal.item();
    }

    public AltarRecipe.Input input() {
        List<ItemStack> items = new ArrayList<>();
        for (PedestalBlockEntity p : outer) if (!p.item().isEmpty()) items.add(p.item());
        return new AltarRecipe.Input(centerItem(), items);
    }

    public double stability(int difficulty, double corruption) {
        return AltarMath.stability(symmetry, stabilizers, difficulty, corruption);
    }
}
