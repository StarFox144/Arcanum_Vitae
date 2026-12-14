package arcanum.underside.build;

import arcanum.core.Reg;
import arcanum.underside.build.UndersideBuildPiece.Part;
import arcanum.underside.logic.BuildMath;
import arcanum.underside.logic.UndersideMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Постройки Изнанки (п. 4.100): хутор из домов, сторожевая башня, замок, руины. Место — ровный участок острова
 * (разброс высот под постройкой мал), не у арен боссов; материалы — по краю (биому) под серединой.
 */
public class UndersideBuildStructure extends Structure {
    public enum Kind implements StringRepresentable {
        HAMLET(Part.HOUSE, 5, 3, 0), TOWER(Part.TOWER, 5, 3, 12), CASTLE(Part.CASTLE, 17, 8, 16), RUINS(Part.RUINS, 7, 5, 0);

        public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);
        /** Главная часть, полуразмер участка для выборки высот, допустимый разброс, шаг поиска соседних мест. */
        public final Part part;
        public final int footprint, spread, search;

        Kind(Part part, int footprint, int spread, int search) {
            this.part = part;
            this.footprint = footprint;
            this.spread = spread;
            this.search = search;
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final MapCodec<UndersideBuildStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            settingsCodec(i), Kind.CODEC.fieldOf("kind").forGetter(s -> s.kind)).apply(i, UndersideBuildStructure::new));

    /** Ниже этого пол не ищется: там пустота под островами. */
    public static final int MIN_FLOOR = 24;
    /** Расстояние от середины хутора до соседних домов (клетки расчистки не перекрываются). */
    public static final int HAMLET_RING = 17;

    private final Kind kind;

    public UndersideBuildStructure(StructureSettings settings, Kind kind) {
        super(settings);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        ChunkPos c = ctx.chunkPos();
        WorldgenRandom random = ctx.random();
        int maxY = ctx.heightAccessor().getMaxBuildHeight();
        List<int[]> spots = new ArrayList<>();
        spots.add(new int[]{0, 0});
        if (kind.search > 0)
            for (int[] d : BuildMath.SPIRAL) spots.add(new int[]{d[0] * kind.search, d[1] * kind.search});
        for (int[] o : spots) {
            int x = c.getMiddleBlockX() + o[0], z = c.getMiddleBlockZ() + o[1];
            if (nearArena(x, z, kind.part.half + 8)) continue;
            int floor = ground(ctx, x, z, kind.footprint, kind == Kind.CASTLE ? 2 : 1, kind.spread);
            if (floor == BuildMath.NO_GROUND || floor + kind.part.above >= maxY) continue;
            BlockPos center = new BlockPos(x, floor, z);
            Palette palette = paletteAt(ctx, x, floor + 2, z);
            int rot = random.nextInt(4);
            long seed = random.nextLong();
            int variant = random.nextInt(16);
            List<UndersideBuildPiece> extra = kind == Kind.HAMLET ? hamlet(ctx, random, center, palette) : List.of();
            return Optional.of(new GenerationStub(center, builder -> {
                builder.addPiece(new UndersideBuildPiece(kind.part, palette, center, rot, seed, variant));
                extra.forEach(builder::addPiece);
            }));
        }
        return Optional.empty();
    }

    /** Соседи хутора: от одного до трёх домов по сторонам, каждый лицом к середине. */
    private static List<UndersideBuildPiece> hamlet(GenerationContext ctx, WorldgenRandom random, BlockPos center, Palette palette) {
        List<UndersideBuildPiece> out = new ArrayList<>();
        int want = 1 + random.nextInt(3), start = random.nextInt(4);
        // сторона → поворот, при котором фасад (−z плана) смотрит к середине
        int[][] sides = {{0, -1, 2}, {1, 0, 3}, {0, 1, 0}, {-1, 0, 1}};
        for (int i = 0; i < 4 && out.size() < want; i++) {
            int[] s = sides[(start + i) % 4];
            int jitter = random.nextInt(5) - 2;
            int x = center.getX() + s[0] * HAMLET_RING + (s[0] == 0 ? jitter : 0);
            int z = center.getZ() + s[1] * HAMLET_RING + (s[1] == 0 ? jitter : 0);
            long seed = random.nextLong();
            int variant = random.nextInt(16);
            if (nearArena(x, z, Part.HOUSE.half + 8)) continue;
            int floor = ground(ctx, x, z, Kind.HAMLET.footprint, 1, Kind.HAMLET.spread);
            if (floor == BuildMath.NO_GROUND || Math.abs(floor - center.getY()) > 6) continue;
            out.add(new UndersideBuildPiece(Part.HOUSE, palette, new BlockPos(x, floor, z), s[2], seed, variant));
        }
        return out;
    }

    /** Пол участка: медиана высот по сетке (2·rings+1)² точек на полуразмере half, если остров ровный. */
    static int ground(GenerationContext ctx, int x, int z, int half, int rings, int spread) {
        int n = 2 * rings + 1;
        int[] heights = new int[n * n];
        int i = 0;
        for (int a = -rings; a <= rings; a++)
            for (int b = -rings; b <= rings; b++)
                heights[i++] = ctx.chunkGenerator().getFirstOccupiedHeight(x + a * half / rings, z + b * half / rings,
                        Heightmap.Types.WORLD_SURFACE_WG, ctx.heightAccessor(), ctx.randomState());
        return BuildMath.floor(heights, spread, MIN_FLOOR);
    }

    /** Рядом арена боссов (середина или углы участка в запасе вокруг неё). */
    static boolean nearArena(int x, int z, int margin) {
        return UndersideMath.reserved(x, z) || UndersideMath.reserved(x - margin, z - margin) || UndersideMath.reserved(x + margin, z - margin)
                || UndersideMath.reserved(x - margin, z + margin) || UndersideMath.reserved(x + margin, z + margin);
    }

    static Palette paletteAt(GenerationContext ctx, int x, int y, int z) {
        return ctx.biomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), ctx.randomState().sampler())
                .unwrapKey().map(k -> Palette.forBiome(k.location().getPath())).orElse(Palette.MOSS);
    }

    @Override
    public StructureType<?> type() {
        return Reg.UNDERSIDE_BUILD_STRUCTURE.get();
    }
}
