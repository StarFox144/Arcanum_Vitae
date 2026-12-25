package arcanum.world;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.core.Reg;
import arcanum.tower.MageTower;
import arcanum.underside.build.Kit;
import arcanum.underside.logic.BuildMath;
import arcanum.world.places.CirclePlan;
import arcanum.world.places.CryptPlan;
import arcanum.world.places.HermitPlan;
import arcanum.world.places.ObservatoryPlan;
import arcanum.world.places.logic.CryptMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.Random;

/**
 * Места силы обычного мира (17.3): Хижина отшельника, Каменный круг, Затонувшая обсерватория, Склеп безумного мага,
 * а с п. 4.124 — и разрушенные Врата. Планы — в {@code arcanum.world.places} (п. 4.140, 4.141).
 * Один тип структуры с видом в JSON ({@code "kind"}); комнату строит код — как комнаты лабиринта (п. 4.27), без
 * NBT-шаблонов. Где и как часто — data-pack ({@code worldgen/structure}, {@code structure_set}, теги биомов).
 */
public final class PlacesOfPower {
    private PlacesOfPower() {}

    public enum Kind {
        HUT("hermit_hut", HermitPlan.HALF - 1, HermitPlan.TOP, HermitPlan.BELOW), CIRCLE("stone_circle", CirclePlan.HALF - 1, CirclePlan.TOP, CirclePlan.BELOW),
        OBSERVATORY("sunken_observatory", ObservatoryPlan.HALF - 1, ObservatoryPlan.TOP, ObservatoryPlan.BELOW), CRYPT("mad_mage_crypt", 9, CryptMath.TOP, 6),
        GATE("broken_gate", 6, 7, 5);

        public final String id;
        /** Полуширина по x/z, высота над полом и глубина фундамента. */
        public final int half, height, below;

        Kind(String id, int half, int height, int below) {
            this.id = id;
            this.half = half;
            this.height = height;
            this.below = below;
        }

        public static Kind byId(String id) {
            for (Kind k : values()) if (k.id.equals(id)) return k;
            return HUT;
        }

        public ResourceKey<LootTable> loot() {
            return ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl("chests/" + id));
        }
    }

    // ---------- Структура ----------

    public static final class MagicStructure extends Structure {
        public static final MapCodec<MagicStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(settingsCodec(i),
                Codec.STRING.fieldOf("kind").forGetter(s -> s.kind.id)).apply(i, (st, k) -> new MagicStructure(st, Kind.byId(k))));

        private final Kind kind;

        public MagicStructure(StructureSettings settings, Kind kind) {
            super(settings);
            this.kind = kind;
        }

        public Kind kind() {
            return kind;
        }

        @Override
        protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
            return switch (kind) {
                case GATE -> gate(ctx);
                case OBSERVATORY -> spot(ctx, 7, (x, z) -> seabed(ctx, x, z));
                // Склеп: под ровной сушей должно хватить глубины на зал
                case CRYPT -> spot(ctx, 12, (x, z) -> MageTower.ground(ctx, x, z, 5, 4));
                case HUT, CIRCLE -> spot(ctx, 7, (x, z) -> MageTower.ground(ctx, x, z, 5, 3));
            };
        }

        /** Врата (п. 4.124) стоят где придётся: середина чанка, лишь бы не вода и не обрыв. */
        private Optional<GenerationStub> gate(GenerationContext ctx) {
            ChunkPos c = ctx.chunkPos();
            int x = c.getMiddleBlockX(), z = c.getMiddleBlockZ(), h = kind.half;
            int surface = height(ctx, x, z, Heightmap.Types.WORLD_SURFACE_WG), min = surface, max = surface;
            if (surface != height(ctx, x, z, Heightmap.Types.OCEAN_FLOOR_WG) || surface <= ctx.chunkGenerator().getSeaLevel()) return Optional.empty();
            for (int[] d : new int[][]{{-h, -h}, {h, -h}, {-h, h}, {h, h}}) {
                int s = height(ctx, x + d[0], z + d[1], Heightmap.Types.WORLD_SURFACE_WG);
                min = Math.min(min, s);
                max = Math.max(max, s);
            }
            if (max - min > 4) return Optional.empty();
            BlockPos center = new BlockPos(x, surface, z);
            long seed = ctx.seed() ^ c.toLong() * 0x9E3779B97F4A7C15L;
            return Optional.of(new GenerationStub(center, b -> b.addPiece(new MagicPiece(kind, center, seed))));
        }

        private static int height(GenerationContext ctx, int x, int z, Heightmap.Types map) {
            return ctx.chunkGenerator().getFirstOccupiedHeight(x, z, map, ctx.heightAccessor(), ctx.randomState());
        }

        /** Дно под обсерваторию: пологое, и воды над ним столько, чтобы купол не торчал целиком. */
        private static int seabed(GenerationContext ctx, int x, int z) {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, sum = 0, n = 0;
            for (int dx = -8; dx <= 8; dx += 8)
                for (int dz = -8; dz <= 8; dz += 8) {
                    int f = height(ctx, x + dx, z + dz, Heightmap.Types.OCEAN_FLOOR_WG);
                    lo = Math.min(lo, f);
                    hi = Math.max(hi, f);
                    sum += f;
                    n++;
                    if (hi - lo > 5 || ctx.chunkGenerator().getSeaLevel() - 1 - hi < ObservatoryPlan.DEPTH) return BuildMath.NO_GROUND;
                }
            return Math.round(sum / (float) n);
        }

        /** Подходящее место в чанке или рядом с ним; поворот и зерно — случайные. */
        private Optional<GenerationStub> spot(GenerationContext ctx, int step, java.util.function.IntBinaryOperator ground) {
            ChunkPos c = ctx.chunkPos();
            for (int i = -1; i < BuildMath.SPIRAL.length; i++) {
                int x = c.getMiddleBlockX() + (i < 0 ? 0 : BuildMath.SPIRAL[i][0] * step), z = c.getMiddleBlockZ() + (i < 0 ? 0 : BuildMath.SPIRAL[i][1] * step);
                int y = ground.applyAsInt(x, z), deep = kind == Kind.CRYPT ? CryptMath.BELOW : kind.below;
                if (y == BuildMath.NO_GROUND || y - deep <= ctx.heightAccessor().getMinBuildHeight() + 4 || y + kind.height >= ctx.heightAccessor().getMaxBuildHeight()) continue;
                BlockPos center = new BlockPos(x, y, z);
                int rot = ctx.random().nextInt(4);
                long seed = ctx.random().nextLong();
                return Optional.of(new GenerationStub(center, b -> b.addPiece(new MagicPiece(kind, center, rot, seed))));
            }
            return Optional.empty();
        }

        @Override
        public net.minecraft.world.level.levelgen.structure.StructureType<?> type() {
            return Reg.MAGIC_STRUCTURE.get();
        }
    }

    // ---------- Деталь: всё место целиком ----------

    public static final class MagicPiece extends StructurePiece implements net.neoforged.neoforge.common.world.PieceBeardifierModifier {
        private final Kind kind;
        private final BlockPos center;
        private final long seed;
        private final int rot;
        /** Место, начатое до п. 4.140–4.141: часть его чанков уже стоит по-старому, новый план к ним не подходит. */
        private final boolean outdated;

        public MagicPiece(Kind kind, BlockPos center, long seed) {
            this(kind, center, 0, seed);
        }

        public MagicPiece(Kind kind, BlockPos center, int rot, long seed) {
            super(Reg.MAGIC_PIECE.get(), 0, bounds(kind, center, rot));
            this.kind = kind;
            this.center = center;
            this.rot = rot;
            this.seed = seed;
            this.outdated = false;
        }

        private static BoundingBox bounds(Kind kind, BlockPos c, int rot) {
            if (kind == Kind.CRYPT) return turned(c, rot, -CryptMath.HALF_X, CryptMath.FRONT, CryptMath.HALF_X, CryptMath.BACK, -CryptMath.BELOW, CryptMath.TOP);
            return turned(c, rot, -kind.half - 1, -kind.half - 1, kind.half + 1, kind.half + 1, -kind.below, kind.height);
        }

        /** Коробка плана, повёрнутая вместе с ним. */
        private static BoundingBox turned(BlockPos c, int rot, int x0, int z0, int x1, int z1, int y0, int y1) {
            int[] a = BuildMath.rotate(x0, z0, rot), b = BuildMath.rotate(x1, z1, rot);
            return new BoundingBox(c.getX() + Math.min(a[0], b[0]), c.getY() + y0, c.getZ() + Math.min(a[1], b[1]),
                    c.getX() + Math.max(a[0], b[0]), c.getY() + y1, c.getZ() + Math.max(a[1], b[1]));
        }

        public MagicPiece(CompoundTag tag) {
            super(Reg.MAGIC_PIECE.get(), tag);
            kind = Kind.byId(tag.getString("Kind"));
            center = new BlockPos(tag.getInt("CX"), tag.getInt("CY"), tag.getInt("CZ"));
            seed = tag.getLong("Seed");
            rot = tag.getInt("Rot");
            outdated = kind != Kind.GATE && !tag.contains("Rot");
        }

        /** Мировая точка клетки плана. */
        public BlockPos at(int x, int y, int z) {
            int[] r = BuildMath.rotate(x, z, rot);
            return center.offset(r[0], y, r[1]);
        }

        public Kind kind() {
            return kind;
        }

        public BlockPos center() {
            return center;
        }

        // п. 4.124: рельеф подводится к полу. Без этого игра равняла его на низ фундамента — место стояло на земляном пеньке
        @Override
        public BoundingBox getBeardifierBox() {
            // у Склепа земля подводится только к ротонде: зал лежит глубоко под рельефом
            return kind == Kind.CRYPT ? turned(center, rot, -kind.half, CryptMath.FRONT, kind.half, kind.half, -kind.below, kind.height) : getBoundingBox();
        }

        @Override
        public net.minecraft.world.level.levelgen.structure.TerrainAdjustment getTerrainAdjustment() {
            return outdated ? net.minecraft.world.level.levelgen.structure.TerrainAdjustment.NONE : net.minecraft.world.level.levelgen.structure.TerrainAdjustment.BEARD_THIN; // у обсерватории (без подгонки) сюда не доходит
        }

        @Override
        public int getGroundLevelDelta() {
            return kind.below + 1;
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
            tag.putString("Kind", kind.id);
            tag.putInt("CX", center.getX());
            tag.putInt("CY", center.getY());
            tag.putInt("CZ", center.getZ());
            tag.putLong("Seed", seed);
            if (!outdated) tag.putInt("Rot", rot);
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator, RandomSource random,
                                BoundingBox box, ChunkPos chunkPos, BlockPos pivot) {
            build(level, box, random);
        }

        /** Построить место в пределах box (в тестах — целиком). */
        public void build(WorldGenLevel level, BoundingBox box, RandomSource random) {
            if (outdated) return;
            Kit kit = new Kit(level, box, center, rot, seed);
            switch (kind) {
                case HUT -> HermitPlan.build(kit, random);
                case CIRCLE -> CirclePlan.build(kit);
                case OBSERVATORY -> ObservatoryPlan.build(kit, random);
                case CRYPT -> CryptPlan.build(kit, random);
                case GATE -> gate(level, box, random, new Random(seed));
            }
        }

        private void set(WorldGenLevel level, BoundingBox box, int dx, int dy, int dz, BlockState state) {
            BlockPos p = center.offset(dx, dy, dz);
            if (box.isInside(p)) level.setBlock(p, state, 2);
        }

        private BlockState get(WorldGenLevel level, int dx, int dy, int dz) {
            return level.getBlockState(center.offset(dx, dy, dz));
        }

        private void chest(WorldGenLevel level, BoundingBox box, RandomSource random, int dx, int dy, int dz, boolean water) {
            BlockPos p = center.offset(dx, dy, dz);
            if (!box.isInside(p)) return;
            level.setBlock(p, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.WATERLOGGED, water), 2);
            RandomizableContainer.setBlockEntityLootTable(level, random, p, kind.loot());
        }

        /** Подсыпать фундамент под пол, пока снизу пусто или вода (не глубже kind.below). */
        private void foundation(WorldGenLevel level, BoundingBox box, int dx, int dz, BlockState fill) {
            for (int dy = -1; dy >= -kind.below; dy--) {
                BlockState s = get(level, dx, dy, dz);
                if (!s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced()) break;
                set(level, box, dx, dy, dz, fill);
            }
        }

        /**
         * Разрушенные врата (п. 4.124): круглая площадка, истёртая к краям, тропа к обоим лицам арки, четыре столба — от целого
         * с погасшей лампой до поваленного. Камни свода лежат рядом (их рисует GateRenderer), поэтому середина свободна.
         */
        private void gate(WorldGenLevel level, BoundingBox box, RandomSource random, Random rnd) {
            Direction facing = Direction.from2DDataValue(rnd.nextInt(4)), right = arcanum.gate.GateShape.right(facing);
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz), worn = d + rnd.nextDouble() * 1.5;
                int pick = rnd.nextInt(20), grow = rnd.nextInt(30);
                if (d > 6.2) continue;
                int side = Math.abs(dx * right.getStepX() + dz * right.getStepZ());
                foundation(level, box, dx, dz, Blocks.DIRT.defaultBlockState());
                boolean ring = d > 4.1 && d < 5.1, paved = worn < 5.3 || side <= 1 && worn < 6.6;
                net.minecraft.world.level.block.Block floor = !paved ? Blocks.GRASS_BLOCK : ring && pick < 11 ? Blocks.CALCITE : pick < 7 ? Blocks.STONE_BRICKS : pick < 12 ? Blocks.MOSSY_STONE_BRICKS
                        : pick < 15 ? Blocks.CRACKED_STONE_BRICKS : pick < 17 ? Blocks.MOSSY_COBBLESTONE : pick < 19 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK;
                set(level, box, dx, 0, dz, floor.defaultBlockState());
                for (int dy = 1; dy <= 6; dy++) set(level, box, dx, dy, dz, Blocks.AIR.defaultBlockState());
                if (d < 2.9) continue;
                if (floor == Blocks.GRASS_BLOCK && grow < 11) set(level, box, dx, 1, dz, (grow < 8 ? Blocks.SHORT_GRASS : Blocks.FERN).defaultBlockState());
                else if (floor != Blocks.GRASS_BLOCK && grow < 4) set(level, box, dx, 1, dz, Blocks.MOSS_CARPET.defaultBlockState());
            }
            int[][] posts = {{4, 3}, {-4, 3}, {4, -3}, {-4, -3}};
            int whole = rnd.nextInt(4), down = (whole + 1 + rnd.nextInt(3)) % 4;
            for (int i = 0; i < 4; i++) {
                int x = right.getStepX() * posts[i][0] + facing.getStepX() * posts[i][1], z = right.getStepZ() * posts[i][0] + facing.getStepZ() * posts[i][1];
                int tall = 1 + rnd.nextInt(2);
                set(level, box, x, 1, z, (i == down ? Blocks.MOSSY_STONE_BRICKS : Blocks.CHISELED_STONE_BRICKS).defaultBlockState());
                if (i == down) { // ствол лежит наружу, к краю площадки
                    int s = Integer.signum(posts[i][1]);
                    for (int k = 1; k <= 2; k++) set(level, box, x + facing.getStepX() * s * k - right.getStepX() * Integer.signum(posts[i][0]) * k, 1,
                            z + facing.getStepZ() * s * k - right.getStepZ() * Integer.signum(posts[i][0]) * k,
                            (k == 1 ? Blocks.CALCITE : Blocks.MOSSY_STONE_BRICK_SLAB).defaultBlockState());
                    continue;
                }
                for (int dy = 2; dy <= (i == whole ? 3 : 1 + tall); dy++) set(level, box, x, dy, z, Blocks.CALCITE.defaultBlockState());
                if (i == whole) {
                    set(level, box, x, 4, z, Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
                    set(level, box, x, 5, z, Reg.MAGE_LAMP.get().defaultBlockState());
                } else set(level, box, x, 2 + tall, z, Blocks.MOSSY_STONE_BRICK_SLAB.defaultBlockState());
            }
            // кристаллы, что выросли на пролитом эфире, и сундук путника сбоку от арки
            for (int[] b : new int[][]{{3, 0}, {-3, 1}, {4, -1}}) {
                int x = right.getStepX() * b[0] + facing.getStepX() * b[1], z = right.getStepZ() * b[0] + facing.getStepZ() * b[1];
                set(level, box, x, 0, z, Blocks.CALCITE.defaultBlockState());
                set(level, box, x, 1, z, (rnd.nextInt(3) == 0 ? Blocks.MEDIUM_AMETHYST_BUD : Blocks.SMALL_AMETHYST_BUD).defaultBlockState());
            }
            chest(level, box, random, right.getStepX() * -4 - facing.getStepX(), 1, right.getStepZ() * -4 - facing.getStepZ(), false);
            BlockPos sill = center.above();
            if (box.isInside(sill)) level.setBlock(sill, Reg.GATE.get().defaultBlockState().setValue(arcanum.gate.GateBlock.FACING, facing).setValue(arcanum.gate.GateBlock.BROKEN, true), 2);
            for (int[] c : arcanum.gate.GateShape.PARTS) {
                BlockPos p = arcanum.gate.GateShape.cell(sill, facing, c[0], c[1]);
                if (box.isInside(p)) level.setBlock(p, arcanum.gate.GatePartBlock.state(c[0], c[1], facing), 2);
            }
        }

    }

    // ---------- Узловой камень: сердце Каменного круга ----------

    /** Узловой камень (17.3: «центр — гарантированный Узел силы»): при первом тике рождает над собой обычный узел. */
    public static final class NodeStoneBlock extends BaseEntityBlock {
        public static final MapCodec<NodeStoneBlock> CODEC = simpleCodec(NodeStoneBlock::new);

        public NodeStoneBlock(Properties p) {
            super(p);
        }

        @Override
        protected MapCodec<? extends BaseEntityBlock> codec() {
            return CODEC;
        }

        @Override
        protected RenderShape getRenderShape(BlockState state) {
            return RenderShape.MODEL;
        }

        @Nullable
        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new NodeStoneBlockEntity(pos, state);
        }

        @Nullable
        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return level.isClientSide ? null : createTickerHelper(type, Reg.NODE_STONE_BE.get(), NodeStoneBlockEntity::serverTick);
        }
    }

    public static final class NodeStoneBlockEntity extends BlockEntity {
        private boolean done;

        public NodeStoneBlockEntity(BlockPos pos, BlockState state) {
            super(Reg.NODE_STONE_BE.get(), pos, state);
        }

        public boolean done() {
            return done;
        }

        public static void serverTick(Level level, BlockPos pos, BlockState state, NodeStoneBlockEntity be) {
            if (be.done || !(level instanceof ServerLevel server)) return;
            be.awaken(server);
        }

        /** Родить узел в 3 блоках над камнем, если рядом его ещё нет. Возвращает узел или null. */
        @Nullable
        public AuraNode awaken(ServerLevel level) {
            done = true;
            setChanged();
            if (!level.getEntitiesOfClass(AuraNode.class, new AABB(worldPosition).inflate(6)).isEmpty()) return null;
            AuraNode node = AuraNode.create(level, NodeType.ORDINARY, NodeType.Brightness.NORMAL, level.random);
            node.moveTo(worldPosition.getX() + 0.5, worldPosition.getY() + 3.25, worldPosition.getZ() + 0.5, 0f, 0f);
            level.addFreshEntity(node);
            return node;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putBoolean("Done", done);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            done = tag.getBoolean("Done");
        }
    }
}
