package arcanum.world;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.core.Reg;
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
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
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
 * а с п. 4.124 — и разрушенные Врата.
 * Один тип структуры с видом в JSON ({@code "kind"}); комнату строит код — как комнаты лабиринта (п. 4.27), без
 * NBT-шаблонов. Где и как часто — data-pack ({@code worldgen/structure}, {@code structure_set}, теги биомов).
 */
public final class PlacesOfPower {
    private PlacesOfPower() {}

    public enum Kind {
        HUT("hermit_hut", 4, 7, 4), CIRCLE("stone_circle", 6, 5, 6), OBSERVATORY("sunken_observatory", 5, 11, 5), CRYPT("mad_mage_crypt", 6, 6, 6),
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
            ChunkPos c = ctx.chunkPos();
            int x = c.getMiddleBlockX(), z = c.getMiddleBlockZ();
            ChunkGenerator gen = ctx.chunkGenerator();
            int surface = gen.getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, ctx.heightAccessor(), ctx.randomState());
            int floor = gen.getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, ctx.heightAccessor(), ctx.randomState());
            int y;
            switch (kind) {
                case OBSERVATORY -> {
                    if (surface - floor < 8) return Optional.empty(); // нужна глубина хотя бы в 8 блоков
                    y = floor;
                }
                case CRYPT -> {
                    if (surface - floor > 0) return Optional.empty();
                    y = Math.max(ctx.heightAccessor().getMinBuildHeight() + 12, Math.min(30, surface - 24));
                }
                default -> {
                    if (surface != floor || surface <= gen.getSeaLevel()) return Optional.empty(); // не в воде
                    int h = kind.half;
                    int min = surface, max = surface;
                    for (int[] d : new int[][]{{-h, -h}, {h, -h}, {-h, h}, {h, h}}) {
                        int s = gen.getFirstOccupiedHeight(x + d[0], z + d[1], Heightmap.Types.WORLD_SURFACE_WG, ctx.heightAccessor(), ctx.randomState());
                        min = Math.min(min, s);
                        max = Math.max(max, s);
                    }
                    if (max - min > 4) return Optional.empty(); // на обрыве не строим
                    y = surface;
                }
            }
            BlockPos center = new BlockPos(x, y, z);
            long seed = ctx.seed() ^ c.toLong() * 0x9E3779B97F4A7C15L;
            return Optional.of(new GenerationStub(center, b -> b.addPiece(new MagicPiece(kind, center, seed))));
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

        public MagicPiece(Kind kind, BlockPos center, long seed) {
            super(Reg.MAGIC_PIECE.get(), 0, new BoundingBox(center.getX() - kind.half - 1, center.getY() - kind.below, center.getZ() - kind.half - 1,
                    center.getX() + kind.half + 1, center.getY() + kind.height, center.getZ() + kind.half + 1));
            this.kind = kind;
            this.center = center;
            this.seed = seed;
        }

        public MagicPiece(CompoundTag tag) {
            super(Reg.MAGIC_PIECE.get(), tag);
            kind = Kind.byId(tag.getString("Kind"));
            center = new BlockPos(tag.getInt("CX"), tag.getInt("CY"), tag.getInt("CZ"));
            seed = tag.getLong("Seed");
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
            return getBoundingBox();
        }

        @Override
        public net.minecraft.world.level.levelgen.structure.TerrainAdjustment getTerrainAdjustment() {
            return net.minecraft.world.level.levelgen.structure.TerrainAdjustment.BEARD_THIN; // у мест без подгонки (склеп, обсерватория) сюда не доходит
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
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator, RandomSource random,
                                BoundingBox box, ChunkPos chunkPos, BlockPos pivot) {
            build(level, box, random);
        }

        /** Построить место в пределах box (в тестах — целиком). */
        public void build(WorldGenLevel level, BoundingBox box, RandomSource random) {
            Random rnd = new Random(seed);
            switch (kind) {
                case HUT -> hut(level, box, random);
                case CIRCLE -> circle(level, box, rnd);
                case OBSERVATORY -> observatory(level, box, random);
                case CRYPT -> crypt(level, box, random, rnd);
                case GATE -> gate(level, box, random, rnd);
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

        /** Хижина отшельника: домик 7×7 из дуба, внутри тигель, полка книг и сундук с Шардитом и обрывками журнала. */
        private void hut(WorldGenLevel level, BoundingBox box, RandomSource random) {
            BlockState planks = Blocks.SPRUCE_PLANKS.defaultBlockState(), log = Blocks.OAK_LOG.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                foundation(level, box, dx, dz, Blocks.COBBLESTONE.defaultBlockState());
                set(level, box, dx, 0, dz, planks);
                boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3, corner = Math.abs(dx) == 3 && Math.abs(dz) == 3;
                for (int dy = 1; dy <= 3; dy++) set(level, box, dx, dy, dz, corner ? log : edge ? planks : air);
            }
            // Ступенчатая крыша и свободный воздух над ней.
            for (int layer = 0; layer < 3; layer++) {
                int r = 4 - layer;
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) set(level, box, dx, 4 + layer, dz, Blocks.DARK_OAK_PLANKS.defaultBlockState());
            }
            set(level, box, 0, 1, 3, air);
            set(level, box, 0, 2, 3, air);
            for (int[] w : new int[][]{{3, 0}, {-3, 0}, {0, -3}}) set(level, box, w[0], 2, w[1], Blocks.GLASS_PANE.defaultBlockState());
            set(level, box, -2, 1, -2, Reg.CRUCIBLE.get().defaultBlockState());
            chest(level, box, random, 2, 1, -2, false);
            set(level, box, -2, 1, 2, Blocks.BOOKSHELF.defaultBlockState());
            set(level, box, -2, 2, 2, Blocks.BOOKSHELF.defaultBlockState());
            set(level, box, 2, 1, 2, Blocks.CRAFTING_TABLE.defaultBlockState());
            set(level, box, 0, 3, 0, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        }

        /** Каменный круг: ровная площадка, 8 камней по кругу радиуса 5, в центре — Узловой камень (рождает узел силы). */
        private void circle(WorldGenLevel level, BoundingBox box, Random rnd) {
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                if (dx * dx + dz * dz > 40) continue;
                foundation(level, box, dx, dz, Blocks.DIRT.defaultBlockState());
                if (!get(level, dx, 0, dz).is(Blocks.GRASS_BLOCK)) set(level, box, dx, 0, dz, Blocks.GRASS_BLOCK.defaultBlockState());
                for (int dy = 1; dy <= 4; dy++) set(level, box, dx, dy, dz, Blocks.AIR.defaultBlockState());
            }
            for (int i = 0; i < 8; i++) {
                double a = Math.PI * 2 * i / 8;
                int dx = (int) Math.round(Math.cos(a) * 5), dz = (int) Math.round(Math.sin(a) * 5);
                int h = 2 + rnd.nextInt(2);
                for (int dy = 1; dy <= h; dy++) {
                    set(level, box, dx, dy, dz, (rnd.nextInt(3) == 0 ? Blocks.MOSSY_STONE_BRICKS : Blocks.STONE_BRICKS).defaultBlockState());
                }
                if (rnd.nextBoolean()) set(level, box, dx, h + 1, dz, Blocks.MOSSY_COBBLESTONE_SLAB.defaultBlockState());
            }
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) set(level, box, dx, 0, dz, Blocks.MOSSY_STONE_BRICKS.defaultBlockState());
            set(level, box, 0, 0, 0, Reg.NODE_STONE.get().defaultBlockState());
        }

        /** Затонувшая обсерватория: башня из призмарина на дне с куполом из стекла; внутри — вода, сундук со звёздными картами. */
        private void observatory(WorldGenLevel level, BoundingBox box, RandomSource random) {
            BlockState wall = Blocks.PRISMARINE_BRICKS.defaultBlockState(), glass = Blocks.GLASS.defaultBlockState();
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > 5.3) continue;
                foundation(level, box, dx, dz, Blocks.PRISMARINE.defaultBlockState());
                set(level, box, dx, 0, dz, Blocks.DARK_PRISMARINE.defaultBlockState());
                if (d > 4.3) for (int dy = 1; dy <= 6; dy++) set(level, box, dx, dy, dz, dy == 3 || dy == 4 ? glass : wall);
                // Внутри башни — только вода: склон дна не должен влезать в зал.
                else for (int dy = 1; dy <= 9; dy++) set(level, box, dx, dy, dz, Blocks.WATER.defaultBlockState());
            }
            for (int layer = 0; layer < 4; layer++) {
                double r = 4.6 - layer * 1.3;
                for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d <= r && d > r - 1.3) set(level, box, dx, 7 + layer, dz, glass);
                }
            }
            for (int[] l : new int[][]{{3, 0}, {-3, 0}, {0, 3}, {0, -3}}) set(level, box, l[0], 0, l[1], Blocks.SEA_LANTERN.defaultBlockState());
            // «Телескоп»: медный блок с громоотводом, смотрит в купол.
            set(level, box, 0, 1, 0, Blocks.WAXED_COPPER_BLOCK.defaultBlockState());
            set(level, box, 0, 2, 0, Blocks.LIGHTNING_ROD.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
            chest(level, box, random, 2, 1, -2, true);
        }

        /** Склеп безумного мага: зал 11×11 из глубинного кирпича, руны-ловушки в полу, рассадник Шепчущих, два сундука. */
        private void crypt(WorldGenLevel level, BoundingBox box, RandomSource random, Random rnd) {
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                boolean edge = Math.abs(dx) == 6 || Math.abs(dz) == 6;
                for (int dy = 0; dy <= 5; dy++) {
                    BlockState s;
                    if (dy == 0 || dy == 5 || edge) s = (rnd.nextInt(4) == 0 ? Blocks.CRACKED_DEEPSLATE_BRICKS : Blocks.DEEPSLATE_BRICKS).defaultBlockState();
                    else s = Blocks.AIR.defaultBlockState();
                    set(level, box, dx, dy, dz, s);
                }
            }
            for (int i = 0; i < 7; i++) set(level, box, -4 + rnd.nextInt(9), 0, -4 + rnd.nextInt(9), Reg.TRAP_RUNE.get().defaultBlockState());
            BlockPos spawner = center.above();
            if (box.isInside(spawner)) {
                level.setBlock(spawner, Blocks.SPAWNER.defaultBlockState(), 2);
                if (level.getBlockEntity(spawner) instanceof SpawnerBlockEntity sp) sp.setEntityId(Reg.WHISPERER.get(), random);
            }
            chest(level, box, random, -4, 1, 4, false);
            chest(level, box, random, 4, 1, -4, false);
            for (int[] c : new int[][]{{-5, -5}, {5, 5}, {-5, 5}, {5, -5}}) set(level, box, c[0], 1, c[1], Blocks.SOUL_LANTERN.defaultBlockState());
            for (int i = 0; i < 6; i++) set(level, box, -5 + rnd.nextInt(11), 4, -5 + rnd.nextInt(11), Blocks.COBWEB.defaultBlockState());
            set(level, box, 0, 1, -5, Blocks.SKELETON_SKULL.defaultBlockState());
            set(level, box, -5, 1, 0, Blocks.CANDLE.defaultBlockState());
            set(level, box, 5, 1, 0, Blocks.CANDLE.defaultBlockState());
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
