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
            {-23, 0, 7, 23, 15, 25}, {-18.33, 0, 2.33, 18.33, 15, 29.67}, {-13.67, 0, -2.33, 13.67, 15, 34.33}, {-9, 0, -7, 9, 15, 39}, {-24, 0, -8, -16, 15, 0},
            {-15, 15, 1, 15, 34, 31}, {-12, 34, 9, 12, 47, 23}, {-9, 34, 4, 9, 47, 28}}),
    FURNACE("ether_furnace", 4, 6, 6, "ignis", 0xFF9A4A, new double[][]{
            {-23, 0, 7, 23, 23, 25}, {-18.33, 0, 2.33, 18.33, 23, 29.67}, {-13.67, 0, -2.33, 13.67, 23, 34.33}, {-9, 0, -7, 9, 23, 39}, {-13, 0, -8, 13, 32, -1}, {-24, 0, -8, -16, 15, 0}, {14, 0, -8, 24, 11, 2},
            {-19, 23, 9, 19, 28, 23}, {-13, 23, 3, 13, 28, 29}, {-7, 23, -3, 7, 28, 35}, {-15, 28, 11, 15, 33, 21}, {-10, 28, 6, 10, 33, 26}, {-5, 28, 1, 5, 33, 31}, {-11, 33, 11, 11, 38, 21}, {-5, 33, 5, 5, 38, 27}, {-8, 38, 8, 8, 59, 24}}),
    ASSEMBLY("assembly_stand", 3, 9, 6, "ordo", 0xA9C8FF, new double[][]{
            {-23, 0, 7, 23, 4, 25}, {-18.33, 0, 2.33, 18.33, 4, 29.67}, {-13.67, 0, -2.33, 13.67, 4, 34.33}, {-9, 0, -7, 9, 4, 39}, {-24, 0, -8, -16, 15, 0}, {14, 0, -8, 24, 15, 2}, {-5, 0, -8, 5, 9, 0},
            {-8, 4, 8, 8, 14, 24}, {-14, 14, 10, 14, 17.4, 22}, {-10, 14, 6, 10, 17.4, 26}, {-6, 14, 2, 6, 17.4, 30}, {-22, 4, 24, -14, 42, 32}, {14, 4, 24, 22, 42, 32}, {-14, 27, 20, 14, 43, 36}}),
    CALLER("ore_caller", 3, 3, 6, "terra", 0xA8E67A, new double[][]{
            {-23, 0, 7, 23, 5, 25}, {-18.33, 0, 2.33, 18.33, 5, 29.67}, {-13.67, 0, -2.33, 13.67, 5, 34.33}, {-9, 0, -7, 9, 5, 39}, {-9, 5, 1, 9, 13, 5}, {-9, 5, 27, 9, 13, 31}, {-15, 5, 10, -11, 13, 22}, {11, 5, 10, 15, 13, 22},
            {-13, 5, 5, -9, 13, 10}, {9, 5, 5, 13, 13, 10}, {-13, 5, 22, -9, 13, 27}, {9, 5, 22, 13, 13, 27}, {-5, 0, -8, 5, 10, 2}, {-24, 0, -8, -16, 15, 0}, {14, 0, -8, 24, 9, 2},
            {-7, 5, 28, 7, 44, 38}, {13, 5, 15, 21, 34, 27}, {-21, 5, 15, -13, 34, 27}, {-6, 23, 10, 6, 47, 22}}),
    REAPER("rune_reaper", 3, 6, 6, "herba", 0xB6F07A, new double[][]{
            {-23, 0, 7, 23, 7, 25}, {-18.33, 0, 2.33, 18.33, 7, 29.67}, {-13.67, 0, -2.33, 13.67, 7, 34.33}, {-9, 0, -7, 9, 7, 39}, {-6, 7, 10, 6, 31, 22}, {-5, 31, 11, 5, 47, 21}, {-6, 0, -8, 6, 11, 2}, {-24, 0, -8, -16, 15, 0},
            {14, 0, -8, 24, 11, 2}, {-15, 5, 24, -7, 24, 32}, {7, 5, 25, 15, 24, 33}});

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
