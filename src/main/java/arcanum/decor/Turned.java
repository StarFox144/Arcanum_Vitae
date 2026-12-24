package arcanum.decor;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

/** Форма мебели для четырёх сторон: задаётся лицом на север (как модели), остальные — поворотом. */
final class Turned {
    private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

    /** Бруски по шесть чисел в пикселях: x0, y0, z0, x1, y1, z1. */
    Turned(double... boxes) {
        VoxelShape s = Shapes.empty();
        for (int i = 0; i < boxes.length; i += 6) s = Shapes.or(s, Block.box(boxes[i], boxes[i + 1], boxes[i + 2], boxes[i + 3], boxes[i + 4], boxes[i + 5]));
        Direction d = Direction.NORTH;
        for (int i = 0; i < 4; i++) {
            shapes.put(d, s.optimize());
            VoxelShape[] next = {Shapes.empty()};
            for (AABB b : s.toAabbs()) next[0] = Shapes.or(next[0], Shapes.box(1 - b.maxZ, b.minY, b.minX, 1 - b.minZ, b.maxY, b.maxX));
            s = next[0];
            d = d.getClockWise();
        }
    }

    VoxelShape get(Direction facing) {
        return shapes.get(facing);
    }
}
