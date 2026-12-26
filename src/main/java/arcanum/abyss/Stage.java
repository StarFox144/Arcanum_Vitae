package arcanum.abyss;

import arcanum.abyss.logic.AbyssLayout;
import arcanum.abyss.logic.AbyssLayout.Room;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Curse;
import arcanum.abyss.logic.AbyssMath.Theme;
import arcanum.core.Reg;
import arcanum.underside.LabyrinthRoomPiece;
import arcanum.underside.logic.LabyrinthLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Один построенный этаж Бездны (п. 4.145): планировка, где он стоит, что на нём уже сделано. Строится по клетке за тик. */
public final class Stage {
    /** Сетка площадки — 5×5 клеток; под полом ещё шесть слоёв колодца, над полом — до свода великого зала. */
    static final int SPAN = 5, DEEP = 6;

    final ServerLevel level;
    final BlockPos origin;
    public final int floor;
    final long seed;
    public final AbyssLayout layout;
    public final Theme theme;
    public final List<Curse> curses;
    /** Сломанные печати, пройденные комнаты (битами), взят ли дар, открыт ли люк, побеждён ли хозяин. */
    int broken, visited;
    boolean gifted, open, mastered;

    private final Deque<Runnable> jobs = new ArrayDeque<>();

    Stage(ServerLevel level, BlockPos origin, long seed, int floor) {
        this.level = level;
        this.origin = origin;
        this.seed = seed;
        this.floor = floor;
        layout = AbyssLayout.generate(seed, floor);
        theme = AbyssMath.theme(floor);
        curses = AbyssMath.curses(seed, floor);
    }

    static ResourceKey<LootTable> loot(String id) {
        return ResourceKey.create(Registries.LOOT_TABLE, arcanum.ArcanumMod.rl("chests/abyss_" + id));
    }

    public boolean has(Curse c) {
        return curses.contains(c);
    }

    // ---------- где что ----------

    public BlockPos cell(int i) {
        return origin.offset(layout.col(i) * AbyssMath.CELL, 0, layout.row(i) * AbyssMath.CELL);
    }

    /** Номер клетки под точкой; −1 — вне этажа. */
    public int cellAt(Vec3 p) {
        int c = (int) Math.floor((p.x - origin.getX()) / AbyssMath.CELL), r = (int) Math.floor((p.z - origin.getZ()) / AbyssMath.CELL);
        if (c < 0 || r < 0 || c >= layout.cols || r >= layout.rows || p.y < origin.getY() - DEEP || p.y > origin.getY() + AbyssHalls.TOP + 1) return -1;
        int i = r * layout.cols + c;
        return layout.room(i) == null ? -1 : i;
    }

    public AABB bounds() {
        return new AABB(origin.getX(), origin.getY() - DEEP, origin.getZ(), origin.getX() + SPAN * 16, origin.getY() + AbyssHalls.TOP + 2, origin.getZ() + SPAN * 16);
    }

    /** Комната изнутри; у арены — вся арена. */
    public AABB room(int i) {
        if (layout.room(i) != Room.ARENA) return box(cell(i), 16, AbyssRooms.TOP);
        return box(cell(layout.all(Room.ARENA).getFirst()), layout.rows * 16, AbyssHalls.TOP);
    }

    private static AABB box(BlockPos p, int side, int top) {
        return new AABB(p.getX() + 1, p.getY() - 1, p.getZ() + 1, p.getX() + side - 1, p.getY() + top, p.getZ() + side - 1);
    }

    /** Куда прилетает входящий: под сводом входной комнаты, над мягким кругом. */
    public Vec3 landing() {
        return Vec3.atBottomCenterOf(cell(layout.entrance())).add(7.5, 7, 7.5);
    }

    /** Середина арены, на полу. */
    BlockPos heart() {
        int side = layout.rows * 16;
        return cell(layout.all(Room.ARENA).getFirst()).offset(side / 2, 1, side / 2);
    }

    /** Клетки проёмов комнаты (в плоскости её стен): их закрывают на время боя. */
    List<BlockPos> gates(int i) {
        List<BlockPos> out = new ArrayList<>();
        BlockPos p;
        int side = 16, mid = 0, doors;
        if (layout.room(i) == Room.ARENA) {
            p = cell(layout.all(Room.ARENA).getFirst());
            side = layout.rows * 16;
            mid = layout.rows / 2 * 16;
            doors = AbyssLayout.W | AbyssLayout.E;
        } else {
            p = cell(i);
            doors = layout.doors(i);
        }
        for (int a = AbyssRooms.DOOR_FROM; a <= AbyssRooms.DOOR_TO; a++) for (int y = 1; y <= AbyssRooms.DOOR_HEIGHT; y++) {
            if ((doors & AbyssLayout.N) != 0) out.add(p.offset(mid + a, y, 0));
            if ((doors & AbyssLayout.S) != 0) out.add(p.offset(mid + a, y, side - 1));
            if ((doors & AbyssLayout.W) != 0) out.add(p.offset(0, y, mid + a));
            if ((doors & AbyssLayout.E) != 0) out.add(p.offset(side - 1, y, mid + a));
        }
        return out;
    }

    public BlockPos seal(int i) {
        return cell(i).offset(7, 2, 7);
    }

    // ---------- стройка ----------

    public boolean ready() {
        return jobs.isEmpty();
    }

    /** Поставить в очередь весь этаж: сперва убрать прежний, потом клетка за клеткой. */
    void plan() {
        jobs.clear();
        jobs.add(this::sweep);
        for (int c = 0; c < SPAN; c++) for (int r = 0; r < SPAN; r++) {
            BlockPos at = origin.offset(c * 16, 0, r * 16);
            int i = c < layout.cols && r < layout.rows ? r * layout.cols + c : -1;
            boolean used = i >= 0 && layout.room(i) != null;
            jobs.add(() -> wipe(at));
            if (used) jobs.add(() -> build(i));
        }
    }

    boolean work() {
        Runnable job = jobs.poll();
        if (job != null) job.run();
        return jobs.isEmpty();
    }

    /** Прежние жильцы и брошенные вещи исчезают вместе с этажом. */
    void sweep() {
        for (Entity e : level.getEntities((Entity) null, bounds(), e -> !(e instanceof net.minecraft.world.entity.player.Player) && !pet(e))) e.discard();
    }

    /** Метка этажа: у вещи или моба с прошлого спуска на этом же месте она другая. */
    long mark() {
        return AbyssMath.mix(seed, floor);
    }

    static boolean pet(Entity e) {
        return e instanceof net.minecraft.world.entity.OwnableEntity o && o.getOwnerUUID() != null;
    }

    private void wipe(BlockPos at) {
        var chunk = level.getChunk(at);
        boolean any = false;
        for (int y = at.getY() - DEEP; y <= at.getY() + AbyssHalls.TOP + 1 && !any; y += 8) any = !chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir();
        any |= !chunk.getSection(chunk.getSectionIndex(at.getY() + AbyssHalls.TOP + 1)).hasOnlyAir();
        if (!any) return;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = -DEEP; y <= AbyssHalls.TOP + 1; y++) set(at.offset(x, y, z), air);
    }

    /** Без соседских обновлений; содержимое прежних сундуков не высыпается. */
    void set(BlockPos p, BlockState s) {
        BlockState was = level.getBlockState(p);
        if (was == s) return;
        if (was.hasBlockEntity()) level.removeBlockEntity(p);
        level.setBlock(p, s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS);
    }

    private void build(int i) {
        BlockPos at = cell(i);
        Room room = layout.room(i);
        long own = AbyssMath.mix(seed ^ 0x5EA1L, floor * 64 + i);
        boolean dark = has(Curse.DARK);
        BlockState trim = AbyssRooms.palette(theme).trim();
        AbyssRooms.Put put = (x, y, z, s) -> set(at.offset(x, y, z), dark ? snuff(s, trim) : s);
        if (room == Room.ARENA) {
            if (layout.rows == 1) AbyssHalls.small(level, at, master(), own);
            else AbyssHalls.grand(put, theme, layout.col(i) - 1, layout.row(i));
            return;
        }
        int inner = 0;
        for (int d : new int[]{AbyssLayout.N, AbyssLayout.E, AbyssLayout.S, AbyssLayout.W}) {
            int n = layout.neighbor(i, d);
            if (n >= 0 && layout.room(n) != null) inner |= d;
        }
        AbyssRooms.build(put, theme, room, layout.doors(i), inner, own);
        switch (room) {
            case TREASURE -> chest(at.offset(7, 2, 7), "" + AbyssMath.tier(floor), own);
            case SHRINE -> altars(at);
            case MIRRORS -> {
                var box = new BoundingBox(at.getX(), at.getY(), at.getZ(), at.getX() + 15, at.getY() + 7, at.getZ() + 15);
                new LabyrinthRoomPiece(LabyrinthLayout.Room.PUZZLE, layout.doors(i), 0, own, 0, box, LabyrinthLayout.Puzzle.MIRRORS.ordinal())
                        .build(level, box, RandomSource.create(own));
            }
            default -> {
            }
        }
    }

    /** Хозяин малой арены: 0…2 — дочери, 3…5 — голоса. */
    int master() {
        int turn = Math.floorMod(floor / AbyssMath.GRAND, 6) / 2 % 3;
        return AbyssMath.masterOf(floor) == AbyssMath.Master.VOICE ? 3 + turn : turn;
    }

    void chest(BlockPos p, String table, long own) {
        set(p, Blocks.CHEST.defaultBlockState());
        RandomizableContainer.setBlockEntityLootTable(level, RandomSource.create(own), p, loot(table));
    }

    private static final int[][] ALTARS = {{5, 7}, {7, 5}, {10, 7}};

    private void altars(BlockPos at) {
        var offer = AbyssMath.offer(seed, floor);
        for (int k = 0; k < 3; k++) {
            if (level.getBlockEntity(at.offset(ALTARS[k][0], 1, ALTARS[k][1])) instanceof AbyssMarkBlockEntity be) be.setBoon(offer.get(k));
        }
    }

    /** Дар взят — остальные алтари гаснут. */
    void spend() {
        gifted = true;
        for (int i : layout.all(Room.SHRINE)) for (int[] a : ALTARS) {
            BlockPos p = cell(i).offset(a[0], 1, a[1]);
            if (level.getBlockEntity(p) instanceof AbyssMarkBlockEntity be) be.setBoon(null);
        }
    }

    /** Проклятие темноты: огни погашены. */
    private static BlockState snuff(BlockState s, BlockState trim) {
        if (s.getBlock() instanceof CandleBlock) return s.setValue(CandleBlock.LIT, false);
        if (s.getBlock() instanceof LanternBlock || s.is(Blocks.END_ROD)) return Blocks.AIR.defaultBlockState();
        if (s.is(Blocks.SEA_LANTERN) || s.is(Blocks.SHROOMLIGHT) || s.is(Blocks.PEARLESCENT_FROGLIGHT) || s.is(Reg.PRISMATITE_BLOCK.get())) return trim;
        return s;
    }

    void hatch() {
        open = true;
        BlockPos p = cell(layout.exit());
        for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) level.setBlock(p.offset(x, 0, z), Blocks.AIR.defaultBlockState(), 3);
    }

    /** Свободное место на полу комнаты, не ближе min к игрокам. */
    Vec3 spot(int i, List<? extends Entity> away, double min, boolean tall) {
        AABB in = room(i).deflate(1.5, 0, 1.5);
        Vec3 best = in.getCenter();
        double score = -1;
        for (int k = 0; k < 40; k++) {
            int x = (int) Math.floor(in.minX + level.random.nextDouble() * in.getXsize()), z = (int) Math.floor(in.minZ + level.random.nextDouble() * in.getZsize());
            for (int y = origin.getY() + 1; y <= origin.getY() + 3; y++) {
                BlockPos p = new BlockPos(x, y, z);
                if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP) || !clear(p) || !clear(p.above()) || tall && !clear(p.above(2))) continue;
                Vec3 v = Vec3.atBottomCenterOf(p);
                double d = 99;
                for (Entity e : away) d = Math.min(d, Math.sqrt(e.distanceToSqr(v)));
                if (d >= min) return v;
                if (d > score) {
                    score = d;
                    best = v;
                }
                break;
            }
        }
        return best;
    }

    private boolean clear(BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() && s.getFluidState().isEmpty();
    }
}
