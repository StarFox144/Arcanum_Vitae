package arcanum.underside.build;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * Одна постройка Изнанки (п. 4.100): дом, башня, замок или руины — целиком, по плану из {@link Builds}.
 * Всё случайное в плане — из своего зерна, поэтому каждый чанк строит свою долю одного и того же здания.
 */
public class UndersideBuildPiece extends StructurePiece {
    /** Вид постройки и её габариты от середины пола: полуширина, глубина фундамента, высота. */
    public enum Part {
        HOUSE(8, 11, 15), TOWER(8, 15, 40), CASTLE(20, 17, 42), RUINS(11, 7, 12);

        public final int half, below, above;

        Part(int half, int below, int above) {
            this.half = half;
            this.below = below;
            this.above = above;
        }

        public static Part byId(int id) {
            return values()[Math.floorMod(id, values().length)];
        }
    }

    private final Part part;
    private final Palette palette;
    private final BlockPos center;
    private final int rot;
    private final long seed;
    private final int variant;

    public UndersideBuildPiece(Part part, Palette palette, BlockPos center, int rot, long seed, int variant) {
        super(Reg.UNDERSIDE_BUILD_PIECE.get(), 0, new BoundingBox(center.getX() - part.half, center.getY() - part.below, center.getZ() - part.half,
                center.getX() + part.half, center.getY() + part.above, center.getZ() + part.half));
        this.part = part;
        this.palette = palette;
        this.center = center;
        this.rot = rot;
        this.seed = seed;
        this.variant = variant;
    }

    public UndersideBuildPiece(CompoundTag tag) {
        super(Reg.UNDERSIDE_BUILD_PIECE.get(), tag);
        part = Part.byId(tag.getInt("Part"));
        palette = Palette.byId(tag.getInt("Palette"));
        center = new BlockPos(tag.getInt("CX"), tag.getInt("CY"), tag.getInt("CZ"));
        rot = tag.getInt("Rot");
        seed = tag.getLong("Seed");
        variant = tag.getInt("Variant");
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("Part", part.ordinal());
        tag.putInt("Palette", palette.ordinal());
        tag.putInt("CX", center.getX());
        tag.putInt("CY", center.getY());
        tag.putInt("CZ", center.getZ());
        tag.putInt("Rot", rot);
        tag.putLong("Seed", seed);
        tag.putInt("Variant", variant);
    }

    public Part part() {
        return part;
    }

    public Palette palette() {
        return palette;
    }

    public BlockPos center() {
        return center;
    }

    public int rot() {
        return rot;
    }

    public int variant() {
        return variant;
    }

    public long seed() {
        return seed;
    }

    /** Мировая точка клетки плана этой постройки (для сцен и тестов). */
    public BlockPos at(int x, int y, int z) {
        int[] r = arcanum.underside.logic.BuildMath.rotate(x, z, rot);
        return center.offset(r[0], y, r[1]);
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator, RandomSource random,
                            BoundingBox box, ChunkPos chunkPos, BlockPos pivot) {
        build(level, box, random);
    }

    /** Построить в пределах box (в тестах — целиком). */
    public void build(WorldGenLevel level, BoundingBox box, RandomSource random) {
        Kit k = new Kit(level, box, center, rot, seed);
        RandomSource plan = RandomSource.create(seed);
        switch (part) {
            case HOUSE -> Builds.house(k, palette, plan, random, variant);
            case TOWER -> Builds.tower(k, palette, plan, random, variant);
            case CASTLE -> Builds.castle(k, palette, plan, random, variant);
            case RUINS -> Builds.ruins(k, palette, plan, random, variant);
        }
    }
}
