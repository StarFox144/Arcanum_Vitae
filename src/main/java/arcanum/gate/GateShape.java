package arcanum.gate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Клетки арки 5×5 (п. 4.124): x — вправо, если смотреть вдоль лица врат, от −2 до 2; y — от 0 (порог) до 4 (свод).
 * Хозяин — клетка (0, 0), остальные занимает невидимая часть; проём 3×4 остаётся пустым.
 */
public final class GateShape {
    private GateShape() {}

    public static final int SIDE = 2, TOP = 4;
    /** Все клетки, кроме хозяина, и пустые клетки проёма: {x, y}. */
    public static final List<int[]> PARTS = new ArrayList<>(), HOLE = new ArrayList<>();
    private static final VoxelShape[][] SHAPES = new VoxelShape[4][(2 * SIDE + 1) * (TOP + 1)];

    static {
        for (int y = 0; y <= TOP; y++)
            for (int x = -SIDE; x <= SIDE; x++) {
                if (x == 0 && y == 0) continue;
                (hole(x, y) ? HOLE : PARTS).add(new int[]{x, y});
            }
        for (Direction d : Direction.Plane.HORIZONTAL)
            for (int y = 0; y <= TOP; y++) for (int x = -SIDE; x <= SIDE; x++) SHAPES[d.get2DDataValue()][index(x, y)] = hole(x, y) ? Shapes.empty() : shape(x, y, d);
    }

    private static int index(int x, int y) {
        return y * (2 * SIDE + 1) + x + SIDE;
    }

    /** Клетка проёма: здесь только завеса. */
    public static boolean hole(int x, int y) {
        return y >= 1 && (Math.abs(x) <= 1 && y <= 2 || x == 0 && y == 3);
    }

    /** Сторона «вправо» для арки, глядящей на facing. */
    public static Direction right(Direction facing) {
        return facing.getCounterClockWise();
    }

    public static BlockPos cell(BlockPos master, Direction facing, int x, int y) {
        return master.relative(right(facing), x).above(y);
    }

    public static VoxelShape of(int x, int y, Direction facing) {
        return SHAPES[facing.get2DDataValue()][index(x, y)];
    }

    private static VoxelShape shape(int x, int y, Direction f) {
        int ax = Math.abs(x);
        double s = Math.signum(x);
        if (ax <= 1 && y == 0) return box(f, 0, 0, 1, 3 / 16.0, s);                                   // порог
        if (ax == 2 && y <= 2) return box(f, 0, 0, 1, 1, s);                                          // столб
        if (ax == 2 && y == 3) return Shapes.or(box(f, 0, 0, 14 / 16.0, 0.5, s), box(f, 0, 0.5, 10 / 16.0, 1, s)); // плечо свода
        if (ax == 1 && y == 3) return box(f, 0.55, 0.35, 1, 1, s);                                    // внутренний угол под сводом
        if (ax == 2) return box(f, 0, 0, 5 / 16.0, 5 / 16.0, s);
        return box(f, 0, 0, 1, ax == 0 ? 15 / 16.0 : 11 / 16.0, s);                                   // верх свода
    }

    /** a0…a1 — доля клетки от середины арки наружу (для средней клетки — слева направо), толщина камня 14/16. */
    private static VoxelShape box(Direction f, double a0, double y0, double a1, double y1, double side) {
        double r0 = side >= 0 ? a0 : 1 - a1, r1 = side >= 0 ? a1 : 1 - a0;
        Direction r = right(f);
        double lo = 1 / 16.0, hi = 15 / 16.0;
        if (r.getAxis() == Direction.Axis.X) {
            boolean plus = r.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            return Shapes.box(plus ? r0 : 1 - r1, y0, lo, plus ? r1 : 1 - r0, y1, hi);
        }
        boolean plus = r.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        return Shapes.box(lo, y0, plus ? r0 : 1 - r1, hi, y1, plus ? r1 : 1 - r0);
    }

    /** Весь объём арки. */
    public static AABB bounds(BlockPos master, Direction facing) {
        return AABB.encapsulatingFullBlocks(cell(master, facing, -SIDE, 0), cell(master, facing, SIDE, TOP));
    }

    /** Тонкий слой завесы, которого надо коснуться. */
    public static AABB film(BlockPos master, Direction facing) {
        double cx = master.getX() + 0.5, cz = master.getZ() + 0.5;
        boolean alongX = right(facing).getAxis() == Direction.Axis.X;
        double wx = alongX ? 1.35 : 0.2, wz = alongX ? 0.2 : 1.35;
        return new AABB(cx - wx, master.getY() + 0.2, cz - wz, cx + wx, master.getY() + 3.8, cz + wz);
    }
}
