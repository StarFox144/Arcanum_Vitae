package arcanum.tower;

import arcanum.core.Reg;
import arcanum.underside.build.Kit;
import arcanum.underside.build.Palette;
import arcanum.underside.logic.BuildMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.neoforge.common.Tags;

import java.util.Optional;

/** Башня мага в обычном мире (п. 4.123): структура ищет ровное сухое место, деталь строит план {@link TowerPlan}. */
public final class MageTower {
    private MageTower() {}

    /** Разброс высот под башней: терраса сгладит до пяти блоков. */
    static final int SPREAD = 5;

    public static final class TowerStructure extends Structure {
        public static final MapCodec<TowerStructure> CODEC = simpleCodec(TowerStructure::new);

        public TowerStructure(StructureSettings settings) {
            super(settings);
        }

        @Override
        protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
            ChunkPos c = ctx.chunkPos();
            WorldgenRandom random = ctx.random();
            for (int i = -1; i < BuildMath.SPIRAL.length; i++) {
                int x = c.getMiddleBlockX() + (i < 0 ? 0 : BuildMath.SPIRAL[i][0] * 12), z = c.getMiddleBlockZ() + (i < 0 ? 0 : BuildMath.SPIRAL[i][1] * 12);
                // биом дешевле рельефа: чужие места отпадают сразу (карта арканиста ищет башню по сотням чанков)
                if (!ctx.validBiome().test(ctx.biomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(ctx.chunkGenerator().getSeaLevel() + 12),
                        QuartPos.fromBlock(z), ctx.randomState().sampler()))) continue;
                int floor = ground(ctx, x, z, 6, SPREAD);
                if (floor == BuildMath.NO_GROUND || floor + TowerPlan.ABOVE >= ctx.heightAccessor().getMaxBuildHeight()) continue;
                BlockPos center = new BlockPos(x, floor, z);
                Holder<Biome> biome = ctx.biomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(floor + 2), QuartPos.fromBlock(z), ctx.randomState().sampler());
                Palette palette = palette(biome);
                int rot = random.nextInt(4), variant = random.nextInt(4);
                long seed = random.nextLong();
                return Optional.of(new GenerationStub(center, b -> b.addPiece(new TowerPiece(palette, center, rot, seed, variant))));
            }
            return Optional.empty();
        }

        @Override
        public StructureType<?> type() {
            return Reg.MAGE_TOWER_STRUCTURE.get();
        }
    }

    /** 25 точек участка (в шагах): сперва середина и углы — на склоне и в воде они отказывают первыми. */
    private static final int[][] SAMPLES = samples();

    private static int[][] samples() {
        int[][] out = new int[25][];
        for (int i = 0; i < 25; i++) out[i] = new int[]{i / 5 - 2, i % 5 - 2};
        java.util.Arrays.sort(out, java.util.Comparator.comparingInt(c -> c[0] == 0 && c[1] == 0 ? 0 : Math.abs(c[0] * c[1]) == 4 ? 1 : 2));
        return out;
    }

    /** Пол по 25 точкам участка с шагом {@code step}: суша выше моря (вода стоит ровно на его уровне), без обрывов. Для башни и улья (п. 4.125). */
    public static int ground(Structure.GenerationContext ctx, int x, int z, int step, int spread) {
        int[] h = new int[SAMPLES.length];
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, sea = ctx.chunkGenerator().getSeaLevel() - 1;
        for (int i = 0; i < h.length; i++) {
            h[i] = ctx.chunkGenerator().getFirstOccupiedHeight(x + SAMPLES[i][0] * step, z + SAMPLES[i][1] * step, Heightmap.Types.WORLD_SURFACE_WG,
                    ctx.heightAccessor(), ctx.randomState());
            lo = Math.min(lo, h[i]);
            hi = Math.max(hi, h[i]);
            if (lo <= sea || hi - lo > spread) return BuildMath.NO_GROUND;
        }
        return BuildMath.floor(h, spread, sea);
    }

    /** Материалы башни по биому: пески, снега, остальное — каменный кирпич со мхом. */
    public static Palette palette(Holder<Biome> biome) {
        if (biome.is(Tags.Biomes.IS_DESERT) || biome.is(Tags.Biomes.IS_BADLANDS)) return Palette.TOWER_SAND;
        if (biome.is(Tags.Biomes.IS_SNOWY) || biome.is(Tags.Biomes.IS_ICY)) return Palette.TOWER_SNOW;
        return Palette.TOWER_GREEN;
    }

    public static final class TowerPiece extends StructurePiece {
        private final Palette palette;
        private final BlockPos center;
        private final int rot, variant;
        private final long seed;

        public TowerPiece(Palette palette, BlockPos center, int rot, long seed, int variant) {
            super(Reg.MAGE_TOWER_PIECE.get(), 0, new BoundingBox(center.getX() - TowerPlan.HALF, center.getY() - TowerPlan.BELOW, center.getZ() - TowerPlan.HALF,
                    center.getX() + TowerPlan.HALF, center.getY() + TowerPlan.ABOVE, center.getZ() + TowerPlan.HALF));
            this.palette = palette;
            this.center = center;
            this.rot = rot;
            this.seed = seed;
            this.variant = variant;
        }

        public TowerPiece(CompoundTag tag) {
            super(Reg.MAGE_TOWER_PIECE.get(), tag);
            palette = Palette.byId(tag.getInt("Palette"));
            center = new BlockPos(tag.getInt("CX"), tag.getInt("CY"), tag.getInt("CZ"));
            rot = tag.getInt("Rot");
            seed = tag.getLong("Seed");
            variant = tag.getInt("Variant");
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
            tag.putInt("Palette", palette.ordinal());
            tag.putInt("CX", center.getX());
            tag.putInt("CY", center.getY());
            tag.putInt("CZ", center.getZ());
            tag.putInt("Rot", rot);
            tag.putLong("Seed", seed);
            tag.putInt("Variant", variant);
        }

        public Palette palette() {
            return palette;
        }

        public BlockPos center() {
            return center;
        }

        public int variant() {
            return variant;
        }

        /** Мировая точка клетки плана. */
        public BlockPos at(int x, int y, int z) {
            int[] r = BuildMath.rotate(x, z, rot);
            return center.offset(r[0], y, r[1]);
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator, RandomSource random,
                                BoundingBox box, ChunkPos chunk, BlockPos pivot) {
            build(level, box, random);
        }

        /** Построить в пределах box (в тестах — целиком). */
        public void build(WorldGenLevel level, BoundingBox box, RandomSource random) {
            TowerPlan.build(new Kit(level, box, center, rot, seed), palette, random, variant);
        }
    }
}
