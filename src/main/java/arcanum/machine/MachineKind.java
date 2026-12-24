package arcanum.machine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Вид большой машины (п. 4.132): размер, гнёзда, форма. Клетки машины — x от −1 до 1 (вправо по модели), y от 0, z от 0 до 2
 * (назад от лица); хозяин — передняя средняя клетка (0, 0, 0).
 */
public enum MachineKind {
    MILLSTONES("rune_millstones", 3, 3, 6, "motus", 0x5FE0D0, new double[][]{
            {-23, 0, 2, 23, 15, 30}, {-19, 0, -3, 19, 15, 35}, {-13, 0, -7, 13, 15, 39}, {-23.5, 0, -7.5, -15.5, 16, 0.5},
            {-15, 15, 1, 15, 34, 31}, {-12, 34, 4, 12, 47, 28}}),
    FURNACE("ether_furnace", 4, 6, 6, "ignis", 0xFF9A4A, new double[][]{
            {-21.5, 0, 2, 21.5, 26, 30}, {-17.5, 0, -2, 17.5, 26, 34}, {-13, 0, -7.5, 13, 28, 38}, {-23.5, 0, -7.5, -15.5, 16, 0.5}, {13.5, 0, -8, 24, 12, 3.5},
            {-16, 26, 0, 16, 36, 32}, {-10, 36, 6, 10, 46, 26}, {-8, 46, 8, 8, 64, 24}});

    /** Полуширина и глубина в клетках. */
    public static final int SIDE = 1, DEPTH = 2, MAX_TOP = 3;

    public final String id;
    public final int height, inputs, outputs;
    /** Эссенция-помощник: с ней машина работает вдвое быстрее. */
    public final String helper;
    public final int color;
    private final VoxelShape[][] shapes = new VoxelShape[4][];

    MachineKind(String id, int height, int inputs, int outputs, String helper, int color, double[][] boxes) {
        this.id = id;
        this.height = height;
        this.inputs = inputs;
        this.outputs = outputs;
        this.helper = helper;
        this.color = color;
        for (Direction f : Direction.Plane.HORIZONTAL) {
            VoxelShape[] cells = new VoxelShape[3 * 3 * height];
            for (int y = 0; y < height; y++) for (int z = 0; z <= DEPTH; z++) for (int x = -SIDE; x <= SIDE; x++) cells[index(x, y, z)] = slice(boxes, x, y, z, f);
            shapes[f.get2DDataValue()] = cells;
        }
    }

    private static int index(int x, int y, int z) {
        return (y * 3 + z) * 3 + x + SIDE;
    }

    /** Куда смотрит +x модели (как у врат: GeckoLib зеркалит x) у машины, глядящей на facing. */
    public static Direction right(Direction facing) {
        return facing.getCounterClockWise();
    }

    public static BlockPos cell(BlockPos master, Direction facing, int x, int y, int z) {
        return master.relative(right(facing), x).relative(facing.getOpposite(), z).above(y);
    }

    public boolean has(int x, int y, int z) {
        return Math.abs(x) <= SIDE && y >= 0 && y < height && z >= 0 && z <= DEPTH;
    }

    public VoxelShape shape(int x, int y, int z, Direction facing) {
        return has(x, y, z) ? shapes[facing.get2DDataValue()][index(x, y, z)] : Shapes.empty();
    }

    /** Кусок формы, попавший в клетку: брусья в пикселях модели режутся по её границам и поворачиваются. */
    private static VoxelShape slice(double[][] boxes, int x, int y, int z, Direction f) {
        VoxelShape out = Shapes.empty();
        double ox = x * 16 - 8, oy = y * 16, oz = z * 16 - 8;
        for (double[] b : boxes) {
            double x0 = Math.max(0, (b[0] - ox) / 16), x1 = Math.min(1, (b[3] - ox) / 16), y0 = Math.max(0, (b[1] - oy) / 16), y1 = Math.min(1, (b[4] - oy) / 16),
                    z0 = Math.max(0, (b[2] - oz) / 16), z1 = Math.min(1, (b[5] - oz) / 16);
            if (x1 - x0 < 1e-3 || y1 - y0 < 1e-3 || z1 - z0 < 1e-3) continue;
            out = Shapes.or(out, switch (f) {
                case EAST -> Shapes.box(1 - z1, y0, 1 - x1, 1 - z0, y1, 1 - x0);
                case SOUTH -> Shapes.box(x0, y0, 1 - z1, x1, y1, 1 - z0);
                case WEST -> Shapes.box(z0, y0, x0, z1, y1, x1);
                default -> Shapes.box(1 - x1, y0, z0, 1 - x0, y1, z1);
            });
        }
        return out.optimize();
    }

    /** Весь объём машины. */
    public AABB bounds(BlockPos master, Direction facing) {
        return AABB.encapsulatingFullBlocks(cell(master, facing, -SIDE, 0, 0), cell(master, facing, SIDE, height - 1, DEPTH));
    }
}
