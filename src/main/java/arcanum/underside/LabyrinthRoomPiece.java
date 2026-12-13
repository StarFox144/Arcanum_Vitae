package arcanum.underside;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.core.Reg;
import arcanum.underside.logic.LabyrinthLayout;
import arcanum.underside.logic.LabyrinthLayout.Room;
import arcanum.underside.logic.LabyrinthMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.Random;

/**
 * Одна комната лабиринта (18.2) — ровно один чанк 16×16. Пол, стены и потолок — Незыблемая кладка, проёмы 4×4
 * в сторону соседей по планировке. Наполнение — по типу комнаты; случайность — своя, от зерна комнаты, чтобы комната
 * не зависела от порядка генерации чанков.
 */
public class LabyrinthRoomPiece extends StructurePiece {
    public static final ResourceKey<LootTable> TREASURY = loot("chests/labyrinth_treasury");
    public static final ResourceKey<LootTable> PUZZLE = loot("chests/labyrinth_puzzle");

    private final Room room;
    private final int doors;
    private final int cell;
    private final long seed;
    private final long start;
    /** Вид головоломки (LabyrinthLayout.Puzzle) или босса арены (LabyrinthLayout.Boss); у прочих — 0. */
    private final int variant;

    public LabyrinthRoomPiece(Room room, int doors, int cell, long seed, long start, BoundingBox box, int variant) {
        super(Reg.LABYRINTH_ROOM_PIECE.get(), 0, box);
        this.room = room;
        this.doors = doors;
        this.cell = cell;
        this.seed = seed;
        this.start = start;
        this.variant = variant;
    }

    public LabyrinthRoomPiece(CompoundTag tag) {
        super(Reg.LABYRINTH_ROOM_PIECE.get(), tag);
        room = Room.byId(tag.getString("Room"));
        doors = tag.getInt("Doors");
        cell = tag.getInt("Cell");
        seed = tag.getLong("Seed");
        start = tag.getLong("Start");
        variant = tag.getInt("Variant");
    }

    private static ResourceKey<LootTable> loot(String path) {
        return ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl(path));
    }

    public Room room() {
        return room;
    }

    public int doors() {
        return doors;
    }

    public int cell() {
        return cell;
    }

    public long seed() {
        return seed;
    }

    public int variant() {
        return variant;
    }

    @javax.annotation.Nullable
    public LabyrinthLayout.Puzzle puzzle() {
        return room == Room.PUZZLE ? LabyrinthLayout.Puzzle.values()[Math.floorMod(variant, LabyrinthLayout.Puzzle.values().length)] : null;
    }

    public LabyrinthLayout.Boss boss() {
        return LabyrinthLayout.Boss.values()[Math.floorMod(variant, LabyrinthLayout.Boss.values().length)];
    }

    /** Чья арена (п. 4.95): дочь — по {@link arcanum.boss.logic.BossMath#daughterVariant}, голос — по voiceVariant. */
    public LairDecor.Theme theme() {
        return boss() == LabyrinthLayout.Boss.CHOIR
                ? LairDecor.Theme.values()[3 + arcanum.boss.logic.BossMath.voiceVariant(start)]
                : LairDecor.Theme.values()[arcanum.boss.logic.BossMath.daughterVariant(start)];
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putString("Room", room.id);
        tag.putInt("Doors", doors);
        tag.putInt("Cell", cell);
        tag.putLong("Seed", seed);
        tag.putLong("Start", start);
        tag.putInt("Variant", variant);
    }

    private int height() {
        return room == Room.BOSS ? LabyrinthMath.ARENA_HEIGHT : LabyrinthMath.ROOM_HEIGHT;
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator, RandomSource random,
                            BoundingBox box, ChunkPos chunkPos, BlockPos pivot) {
        build(level, box, random);
    }

    /** Построить комнату в пределах box (в тестах — целиком). */
    public void build(WorldGenLevel level, BoundingBox box, RandomSource random) {
        BlockState masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState();
        BlockState rune = Reg.STEADFAST_RUNE.get().defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        int top = height() - 1;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            set(level, box, x, 0, z, masonry);
            set(level, box, x, top, z, masonry);
            boolean edge = x == 0 || x == 15 || z == 0 || z == 15;
            for (int y = 1; y < top; y++) {
                if (!edge || door(x, y, z)) set(level, box, x, y, z, air);
                else set(level, box, x, y, z, y == 3 && (x + z) % 4 == 0 && room != Room.TRAP ? rune : masonry);
            }
        }
        Random rnd = new Random(seed);
        switch (room) {
            case ENTRANCE -> entrance(level, box);
            case CORRIDOR -> corridor(level, box, rnd);
            case FORK -> fork(level, box);
            case HALL -> hall(level, box, rnd);
            case TRAP -> trap(level, box, rnd);
            case TREASURY -> treasury(level, box, random);
            case PUZZLE -> {
                switch (puzzle()) {
                    case SILENCE -> puzzle(level, box, random);
                    case LOCK -> lock(level, box, random);
                    case MIRRORS -> mirrors(level, box, random);
                }
            }
            case BOSS -> arena(level, box);
        }
    }

    /** Проём: 4 блока посреди стены (6–9) и 4 в высоту — только в сторону соседа по планировке. */
    private boolean door(int x, int y, int z) {
        if (y > LabyrinthMath.DOOR_HEIGHT) return false;
        boolean alongX = x >= LabyrinthMath.DOOR_FROM && x <= LabyrinthMath.DOOR_TO;
        boolean alongZ = z >= LabyrinthMath.DOOR_FROM && z <= LabyrinthMath.DOOR_TO;
        return (z == 0 && alongX && (doors & LabyrinthLayout.N) != 0)
                || (z == 15 && alongX && (doors & LabyrinthLayout.S) != 0)
                || (x == 0 && alongZ && (doors & LabyrinthLayout.W) != 0)
                || (x == 15 && alongZ && (doors & LabyrinthLayout.E) != 0);
    }

    private void set(WorldGenLevel level, BoundingBox box, int x, int y, int z, BlockState state) {
        BlockPos p = new BlockPos(boundingBox.minX() + x, boundingBox.minY() + y, boundingBox.minZ() + z);
        if (box.isInside(p)) level.setBlock(p, state, 2);
    }

    private BlockPos at(int x, int y, int z) {
        return new BlockPos(boundingBox.minX() + x, boundingBox.minY() + y, boundingBox.minZ() + z);
    }

    private void lantern(WorldGenLevel level, BoundingBox box, int x, int z) {
        set(level, box, x, height() - 2, z, Blocks.SOUL_LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
    }

    private void pillar(WorldGenLevel level, BoundingBox box, int x, int z) {
        for (int y = 1; y < height() - 1; y++) {
            set(level, box, x, y, z, y == 3 ? Reg.STEADFAST_RUNE.get().defaultBlockState() : Reg.STEADFAST_MASONRY.get().defaultBlockState());
        }
    }

    /** Вход: рамка домой у южной стены (внутри 2×3, низ — Эфирный камень вместо пола), два фонаря. */
    private void entrance(WorldGenLevel level, BoundingBox box) {
        BlockState stone = Reg.ETHER_STONE.get().defaultBlockState();
        for (int x = 7; x <= 8; x++) {
            set(level, box, x, 0, 14, stone);
            set(level, box, x, 4, 14, stone);
        }
        for (int y = 1; y <= 3; y++) {
            set(level, box, 6, y, 14, stone);
            set(level, box, 9, y, 14, stone);
        }
        lantern(level, box, 4, 8);
        lantern(level, box, 11, 8);
        pillar(level, box, 2, 2);
        pillar(level, box, 13, 2);
    }

    private void corridor(WorldGenLevel level, BoundingBox box, Random rnd) {
        if (rnd.nextBoolean()) lantern(level, box, 8, 8);
        int webs = rnd.nextInt(3);
        int[][] corners = {{1, 1}, {14, 1}, {1, 14}, {14, 14}};
        for (int i = 0; i < webs; i++) {
            int[] c = corners[rnd.nextInt(4)];
            set(level, box, c[0], height() - 2, c[1], Blocks.COBWEB.defaultBlockState());
        }
    }

    private void fork(WorldGenLevel level, BoundingBox box) {
        for (int x = 7; x <= 8; x++) for (int z = 7; z <= 8; z++) pillar(level, box, x, z);
        lantern(level, box, 4, 4);
        lantern(level, box, 11, 11);
    }

    private void hall(WorldGenLevel level, BoundingBox box, Random rnd) {
        for (int[] p : new int[][]{{4, 4}, {11, 4}, {4, 11}, {11, 11}}) pillar(level, box, p[0], p[1]);
        for (int i = 3; i <= 12; i++) {
            set(level, box, i, 0, 8, Reg.STEADFAST_RUNE.get().defaultBlockState());
            set(level, box, 8, 0, i, Reg.STEADFAST_RUNE.get().defaultBlockState());
        }
        if (rnd.nextInt(3) > 0) lantern(level, box, 8, 8);
    }

    /** Ловушка: 8–12 рунных плит в полу (вспыхивают под игроком), паутина, без света. */
    private void trap(WorldGenLevel level, BoundingBox box, Random rnd) {
        int runes = 8 + rnd.nextInt(5);
        for (int i = 0; i < runes; i++) {
            set(level, box, 2 + rnd.nextInt(12), 0, 2 + rnd.nextInt(12), Reg.TRAP_RUNE.get().defaultBlockState());
        }
        for (int i = 0; i < 3; i++) set(level, box, 1 + rnd.nextInt(14), 1 + rnd.nextInt(2), 1 + rnd.nextInt(14), Blocks.COBWEB.defaultBlockState());
    }

    /** Сокровищница (тупик): сундук на рунном постаменте посреди комнаты, две руны-ловушки рядом. */
    private void treasury(WorldGenLevel level, BoundingBox box, RandomSource random) {
        set(level, box, 8, 0, 8, Reg.STEADFAST_RUNE.get().defaultBlockState());
        chest(level, box, random, 8, 1, 8, TREASURY);
        set(level, box, 6, 0, 8, Reg.TRAP_RUNE.get().defaultBlockState());
        set(level, box, 10, 0, 8, Reg.TRAP_RUNE.get().defaultBlockState());
        lantern(level, box, 8, 4);
    }

    /**
     * Головоломка «Тишина» (18.4): Безмолвный узел посреди комнаты гасит посохи (радиус 8 — вся комната), рассадник
     * порченых зверей — только ближний бой. Награда — сундук в углу.
     */
    private void puzzle(WorldGenLevel level, BoundingBox box, RandomSource random) {
        BlockPos spawner = at(3, 1, 12);
        if (box.isInside(spawner)) {
            level.setBlock(spawner, Blocks.SPAWNER.defaultBlockState(), 2);
            if (level.getBlockEntity(spawner) instanceof SpawnerBlockEntity sp) sp.setEntityId(Reg.CORRUPTED_BEAST.get(), random);
        }
        chest(level, box, random, 12, 1, 3, PUZZLE);
        BlockPos center = at(8, 3, 8);
        if (box.isInside(center)) {
            AuraNode node = AuraNode.create(level.getLevel(), NodeType.SILENT, NodeType.Brightness.values()[0], random);
            node.moveTo(center.getX() + 0.5, center.getY() + 0.25, center.getZ() + 0.5, 0f, 0f);
            level.addFreshEntity(node);
        }
    }

    /**
     * Хранилище головоломки: короб 3×3 из кладки в юго-восточном углу (11–13), внутри сундук; проход на север закрыт
     * двумя Печатями хранилища — их снимает решённая головоломка.
     */
    private void vault(WorldGenLevel level, BoundingBox box, RandomSource random) {
        BlockState masonry = Reg.STEADFAST_MASONRY.get().defaultBlockState();
        for (int x = 11; x <= 13; x++) for (int z = 11; z <= 13; z++) {
            for (int y = 1; y <= 3; y++) {
                boolean inside = x == 12 && z == 12;
                set(level, box, x, y, z, inside ? Blocks.AIR.defaultBlockState() : y == 3 && (x + z) % 2 == 0 ? Reg.STEADFAST_RUNE.get().defaultBlockState() : masonry);
            }
            set(level, box, x, 4, z, masonry);
        }
        set(level, box, 12, 1, 11, Reg.VAULT_SEAL.get().defaultBlockState());
        set(level, box, 12, 2, 11, Reg.VAULT_SEAL.get().defaultBlockState());
        chest(level, box, random, 12, 1, 12, PUZZLE);
    }

    /**
     * «Эссенциальный замок» (18.4): три пьедестала в ряд, рунная цепь между ними. В крайние — кристаллы заданных
     * эссенций, в средний — звено, родственное обоим; цепь замкнулась — хранилище открыто.
     */
    private void lock(WorldGenLevel level, BoundingBox box, RandomSource random) {
        int[] xs = {4, 7, 10};
        for (int x = 4; x <= 10; x++) set(level, box, x, 0, 5, Reg.STEADFAST_RUNE.get().defaultBlockState());
        for (int i = 0; i < 3; i++) {
            BlockPos p = at(xs[i], 1, 5);
            if (!box.isInside(p)) continue;
            level.setBlock(p, Reg.LOCK_PEDESTAL.get().defaultBlockState(), 2);
            if (level.getBlockEntity(p) instanceof LockPedestalBlockEntity be) be.setup(i, seed);
        }
        vault(level, box, random);
        lantern(level, box, 7, 8);
        lantern(level, box, 4, 11);
    }

    /**
     * «Зеркальный зал» (18.4): Светоч в западной стене, Приёмник в другой, призмы на сетке 5×5 — повороты по
     * {@link arcanum.underside.logic.MirrorMath#generate}, начальные — путаные. Луч дошёл — хранилище открыто.
     */
    private void mirrors(WorldGenLevel level, BoundingBox box, RandomSource random) {
        var layout = arcanum.underside.logic.MirrorMath.generate(seed);
        set(level, box, 0, 1, layout.emitterZ(), Reg.BEAM_EMITTER.get().defaultBlockState()
                .setValue(BeamEmitterBlock.FACING, net.minecraft.core.Direction.EAST));
        set(level, box, layout.receiverX(), 1, layout.receiverZ(), Reg.BEAM_RECEIVER.get().defaultBlockState());
        for (var m : layout.mirrors()) {
            set(level, box, m.x(), 0, m.z(), Reg.STEADFAST_RUNE.get().defaultBlockState());
            set(level, box, m.x(), 1, m.z(), Reg.MIRROR.get().defaultBlockState().setValue(MirrorBlock.SLASH, m.initial()));
        }
        vault(level, box, random);
        lantern(level, box, 7, 7);
    }

    /**
     * Арена (самая дальняя комната): выше остальных, колонны по стенам, Сердце лабиринта в центре; с п. 4.95 —
     * убранство по хозяйке ({@link LairDecor}): кислотный грот, топь, колыбель, безмолвная крипта, зал фанфар, сад.
     */
    private void arena(WorldGenLevel level, BoundingBox box) {
        for (int[] p : new int[][]{{3, 3}, {12, 3}, {3, 12}, {12, 12}}) pillar(level, box, p[0], p[1]);
        for (int[] p : new int[][]{{5, 5}, {10, 5}, {5, 10}, {10, 10}}) lantern(level, box, p[0], p[1]);
        LairDecor.decorate(theme(), (x, y, z, s) -> set(level, box, x, y, z, s), seed);
        BlockPos heart = at(8, 1, 8);
        if (box.isInside(heart)) {
            level.setBlock(heart, Reg.LABYRINTH_HEART.get().defaultBlockState(), 2);
            if (level.getBlockEntity(heart) instanceof LabyrinthHeartBlockEntity h) {
                h.setStart(start);
                h.setBoss(boss());
            }
        }
    }

    private void chest(WorldGenLevel level, BoundingBox box, RandomSource random, int x, int y, int z, ResourceKey<LootTable> table) {
        BlockPos p = at(x, y, z);
        if (!box.isInside(p)) return;
        level.setBlock(p, Blocks.CHEST.defaultBlockState(), 2);
        RandomizableContainer.setBlockEntityLootTable(level, random, p, table);
    }
}
