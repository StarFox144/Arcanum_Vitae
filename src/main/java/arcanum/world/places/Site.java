package arcanum.world.places;

import arcanum.core.Reg;
import arcanum.decor.MovingBlock;
import arcanum.decor.SeatBlock;
import arcanum.underside.build.Kit;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Общие приёмы планов мест силы (п. 4.140, 4.141): свечи, лозы, поиск земли, кроны. */
final class Site {
    private Site() {}

    static final BlockState AIR = Blocks.AIR.defaultBlockState();
    /** Земли у клетки не нашлось: чужой чанк, обрыв или вода. */
    static final int NONE = Integer.MIN_VALUE;

    static BlockState d(Block b) {
        return b.defaultBlockState();
    }

    /** Горящие парящие свечи. */
    static BlockState candles(int count) {
        return Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, count).setValue(MovingBlock.LIT, true);
    }

    static BlockState wax(Block candle, int count) {
        return candle.defaultBlockState().setValue(CandleBlock.CANDLES, count).setValue(CandleBlock.LIT, true);
    }

    static BlockState skull(int turn) {
        return Blocks.SKELETON_SKULL.defaultBlockState().setValue(SkullBlock.ROTATION, Math.floorMod(turn, 16));
    }

    static BlockState lamp(boolean hanging) {
        return Reg.MAGE_LAMP.get().defaultBlockState().setValue(LanternBlock.HANGING, hanging);
    }

    /** Листва, что не опадёт без ствола рядом. */
    static BlockState leaves(Block b) {
        return b.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
    }

    static BlockState log(Block b, Direction.Axis axis) {
        return b.defaultBlockState().setValue(BlockStateProperties.AXIS, axis);
    }

    /** Под водой: ступени, плиты и лестницы держат воду, иначе вокруг них пузырь воздуха. */
    static BlockState wet(BlockState s) {
        return s.hasProperty(BlockStateProperties.WATERLOGGED) ? s.setValue(BlockStateProperties.WATERLOGGED, true) : s;
    }

    /** Звёздный ковёр x0…x1 × z0…z1: куски срощены, кайма только по краю. */
    static void rug(Kit k, int x0, int z0, int x1, int z1, int y, DyeColor color) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++)
            k.set(x, y, z, Reg.STARRY_RUG.get().defaultBlockState().setValue(SeatBlock.COLOR, color)
                    .setValue(PipeBlock.WEST, x > x0).setValue(PipeBlock.EAST, x < x1).setValue(PipeBlock.NORTH, z > z0).setValue(PipeBlock.SOUTH, z < z1));
    }

    static double dist(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }

    /** Сторона, в которую смотрит внутренняя грань клетки (x, z) круга с серединой (0, 0). */
    static Direction inward(int x, int z) {
        return Math.abs(x) >= Math.abs(z) ? (x > 0 ? Direction.WEST : Direction.EAST) : (z > 0 ? Direction.NORTH : Direction.SOUTH);
    }

    /** Верх земли у клетки: первый твёрдый блок от y 5 вниз; {@link #NONE} — вне своего чанка, вода или обрыв. */
    static int ground(Kit k, int x, int z) {
        if (!k.inside(x, 0, z)) return NONE;
        for (int y = 5; y >= -5; y--) {
            BlockState s = k.get(x, y, z);
            if (!s.isAir() && !s.canBeReplaced() && !s.is(BlockTags.LEAVES)) return s.getFluidState().isEmpty() ? y : NONE;
        }
        return NONE;
    }

    /** Поставить на землю у клетки, какой бы высоты она ни была. */
    static boolean onGround(Kit k, int x, int z, BlockState... up) {
        int y = ground(k, x, z);
        if (y == NONE) return false;
        for (int i = 0; i < up.length; i++) k.set(x, y + 1 + i, z, up[i]);
        return true;
    }

    /** Лозы вниз по стене: клетка (x, z) — снаружи, блок — с противоположной стороны от facing. */
    static void vines(Kit k, int x, int z, int top, int length, Direction facing) {
        Direction at = facing.getOpposite();
        for (int i = 0; i < length; i++) {
            int y = top - i;
            if (!k.inside(x, y, z) || !k.get(x, y, z).isAir()) return;
            if (!k.near(x + at.getStepX(), y, z + at.getStepZ(), 0) || k.get(x + at.getStepX(), y, z + at.getStepZ()).isAir()) return;
            k.set(x, y, z, Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(at), true));
        }
    }

    /** Ком листвы: сплюснутый шар с рваным краем; поверх построек не ложится. */
    static void crown(Kit k, double cx, double cy, double cz, double r, double h, Block leaf) {
        for (int x = (int) Math.floor(cx - r); x <= Math.ceil(cx + r); x++)
            for (int y = (int) Math.floor(cy - h); y <= Math.ceil(cy + h); y++)
                for (int z = (int) Math.floor(cz - r); z <= Math.ceil(cz + r); z++) {
                    double e = (x - cx) * (x - cx) / (r * r) + (y - cy) * (y - cy) / (h * h) + (z - cz) * (z - cz) / (r * r);
                    if (e > 1.05 - k.noise(x, y, z) * 0.35 || !k.inside(x, y, z)) continue;
                    BlockState was = k.get(x, y, z);
                    if (was.isAir() || was.canBeReplaced()) k.set(x, y, z, leaves(leaf));
                }
    }

    /** Ветка или корень: цепочка блоков от точки к точке. */
    static void limb(Kit k, double x0, double y0, double z0, double x1, double y1, double z1, double r0, double r1, Block wood) {
        double len = Math.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0));
        int n = Math.max(1, (int) Math.ceil(len * 2));
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, x = x0 + (x1 - x0) * t, y = y0 + (y1 - y0) * t, z = z0 + (z1 - z0) * t, r = r0 + (r1 - r0) * t;
            for (int bx = (int) Math.floor(x - r); bx <= Math.ceil(x + r); bx++)
                for (int by = (int) Math.floor(y - r); by <= Math.ceil(y + r); by++)
                    for (int bz = (int) Math.floor(z - r); bz <= Math.ceil(z + r); bz++)
                        if ((bx - x) * (bx - x) + (by - y) * (by - y) + (bz - z) * (bz - z) <= r * r) k.set(bx, by, bz, wood);
        }
    }
}
