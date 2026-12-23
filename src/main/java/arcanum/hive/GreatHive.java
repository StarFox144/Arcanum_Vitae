package arcanum.hive;

import arcanum.boss.logic.HiveShape;
import arcanum.core.Reg;
import arcanum.tower.MageTower;
import arcanum.underside.build.Kit;
import arcanum.underside.logic.BuildMath;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.neoforge.common.world.PieceBeardifierModifier;

import java.util.Optional;

/** Великий улей в медовом лесу (п. 4.125): структура ищет ровное место, деталь строит {@link HivePlan}. */
public final class GreatHive {
    private GreatHive() {}

    static final int SPREAD = 7, STEP = 8;

    public static final class HiveStructure extends Structure {
        public static final MapCodec<HiveStructure> CODEC = simpleCodec(HiveStructure::new);

        public HiveStructure(StructureSettings settings) {
            super(settings);
        }

        @Override
        protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
            ChunkPos c = ctx.chunkPos();
            WorldgenRandom random = ctx.random();
            for (int i = -1; i < BuildMath.SPIRAL.length; i++) {
                int x = c.getMiddleBlockX() + (i < 0 ? 0 : BuildMath.SPIRAL[i][0] * 14), z = c.getMiddleBlockZ() + (i < 0 ? 0 : BuildMath.SPIRAL[i][1] * 14);
                if (!ctx.validBiome().test(ctx.biomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(ctx.chunkGenerator().getSeaLevel() + 12),
                        QuartPos.fromBlock(z), ctx.randomState().sampler()))) continue;
                int floor = MageTower.ground(ctx, x, z, STEP, SPREAD);
                if (floor == BuildMath.NO_GROUND || floor + 1 + HiveShape.ABOVE >= ctx.heightAccessor().getMaxBuildHeight()) continue;
                BlockPos center = new BlockPos(x, floor + 1, z);
                int rot = random.nextInt(4);
                long seed = random.nextLong();
                return Optional.of(new GenerationStub(center, b -> b.addPiece(new HivePiece(center, rot, seed))));
            }
            return Optional.empty();
        }

        @Override
        public StructureType<?> type() {
            return Reg.GREAT_HIVE_STRUCTURE.get();
        }
    }

    /** {@code center} — клетка над полом в середине арены (в ней появляется Королева); сота лежит под ней. */
    public static final class HivePiece extends StructurePiece implements PieceBeardifierModifier {
        private final BlockPos center;
        private final int rot;
        private final long seed;

        public HivePiece(BlockPos center, int rot, long seed) {
            super(Reg.GREAT_HIVE_PIECE.get(), 0, new BoundingBox(center.getX() - HiveShape.HALF, center.getY() - HiveShape.BELOW, center.getZ() - HiveShape.HALF,
                    center.getX() + HiveShape.HALF, center.getY() + HiveShape.ABOVE, center.getZ() + HiveShape.HALF));
            this.center = center;
            this.rot = rot;
            this.seed = seed;
        }

        public HivePiece(CompoundTag tag) {
            super(Reg.GREAT_HIVE_PIECE.get(), tag);
            center = new BlockPos(tag.getInt("CX"), tag.getInt("CY"), tag.getInt("CZ"));
            rot = tag.getInt("Rot");
            seed = tag.getLong("Seed");
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
            tag.putInt("CX", center.getX());
            tag.putInt("CY", center.getY());
            tag.putInt("CZ", center.getZ());
            tag.putInt("Rot", rot);
            tag.putLong("Seed", seed);
        }

        public BlockPos center() {
            return center;
        }

        // рельеф подводится к полу, а не к низу фундамента (п. 4.124)
        @Override
        public BoundingBox getBeardifierBox() {
            return getBoundingBox();
        }

        @Override
        public TerrainAdjustment getTerrainAdjustment() {
            return TerrainAdjustment.BEARD_THIN;
        }

        @Override
        public int getGroundLevelDelta() {
            return HiveShape.BELOW;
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

        /** Построить в пределах box (в тестах и сценах — целиком). */
        public void build(WorldGenLevel level, BoundingBox box, RandomSource random) {
            HivePlan.build(new Kit(level, box, center, rot, seed), random);
        }
    }
}
