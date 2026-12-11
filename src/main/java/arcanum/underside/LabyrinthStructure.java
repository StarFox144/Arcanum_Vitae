package arcanum.underside;

import arcanum.core.Reg;
import arcanum.underside.logic.LabyrinthLayout;
import arcanum.underside.logic.LabyrinthMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Лабиринт Изнанки (18.2): 9×9 комнат по чанку, начало структуры — в центральном чанке. Планировка — из зерна мира
 * и чанка начала ({@link LabyrinthMath#layoutSeed}), так что вход находится без генерации.
 */
public class LabyrinthStructure extends Structure {
    public static final MapCodec<LabyrinthStructure> CODEC = simpleCodec(LabyrinthStructure::new);

    public LabyrinthStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        ChunkPos c = ctx.chunkPos();
        long seed = ctx.seed();
        BlockPos center = new BlockPos(c.getMiddleBlockX(), LabyrinthMath.FLOOR_Y, c.getMiddleBlockZ());
        return Optional.of(new GenerationStub(center, builder -> pieces(seed, c).forEach(builder::addPiece)));
    }

    /** Все 81 комната лабиринта с началом в чанке start. */
    public static List<LabyrinthRoomPiece> pieces(long worldSeed, ChunkPos start) {
        long layoutSeed = LabyrinthMath.layoutSeed(worldSeed, start.x, start.z);
        LabyrinthLayout layout = LabyrinthLayout.generate(layoutSeed);
        List<LabyrinthRoomPiece> out = new ArrayList<>();
        for (int i = 0; i < LabyrinthLayout.SIZE * LabyrinthLayout.SIZE; i++) {
            int x = LabyrinthMath.roomMin(start.x, LabyrinthLayout.col(i));
            int z = LabyrinthMath.roomMin(start.z, LabyrinthLayout.row(i));
            int h = layout.room(i) == LabyrinthLayout.Room.BOSS ? LabyrinthMath.ARENA_HEIGHT : LabyrinthMath.ROOM_HEIGHT;
            BoundingBox box = new BoundingBox(x, LabyrinthMath.FLOOR_Y, z, x + 15, LabyrinthMath.FLOOR_Y + h - 1, z + 15);
            int variant = layout.room(i) == LabyrinthLayout.Room.PUZZLE ? layout.puzzle(i).ordinal()
                    : layout.room(i) == LabyrinthLayout.Room.BOSS ? layout.bossKind().ordinal() : 0;
            out.add(new LabyrinthRoomPiece(layout.room(i), layout.doors(i), i, layoutSeed * 31 + i, start.toLong(), box, variant));
        }
        return out;
    }

    @Override
    public StructureType<?> type() {
        return Reg.LABYRINTH_STRUCTURE.get();
    }
}
