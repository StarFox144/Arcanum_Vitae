package arcanum.abyss;

import arcanum.abyss.logic.AbyssLayout;
import arcanum.abyss.logic.AbyssLayout.Room;
import arcanum.abyss.logic.AbyssMath.Theme;
import arcanum.core.Reg;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;

import java.util.Random;

/**
 * Комнаты этажа Бездны (п. 4.145). Клетка 16×16: стены — 0 и 15, пол — y 0, под ним ещё слой, свод бочкой до y 10. Общий костяк
 * один (проёмы с аркой, пилястры, рёбра свода, дорожки к проёмам), а материалы, ниши и убранство — свои у каждой из шести пятёрок
 * этажей. Поставить можно куда угодно: блоки идут через {@link Put} в координатах комнаты.
 */
public final class AbyssRooms {
    private AbyssRooms() {}

    @FunctionalInterface
    public interface Put {
        void at(int x, int y, int z, BlockState state);
    }

    public static final int TOP = 10, DOOR_FROM = 6, DOOR_TO = 9, DOOR_HEIGHT = 4;

    /** Материалы этажа: пол, вкрапления, дорожка; стена, её старые камни, пояс; столб; свод и его рёбра. */
    record Palette(BlockState floor, BlockState worn, BlockState path, BlockState wall, BlockState old, BlockState trim, BlockState pillar, BlockState vault,
                   Block stairs, BlockState lamp, boolean hangs) {}

    static Palette palette(Theme t) {
        return switch (t) {
            case VAULT -> new Palette(s(Blocks.DEEPSLATE_TILES), s(Blocks.CRACKED_DEEPSLATE_TILES), s(Reg.POLISHED_UNDERSIDE_STONE.get()), s(Blocks.DEEPSLATE_BRICKS),
                    s(Blocks.CRACKED_DEEPSLATE_BRICKS), s(Blocks.POLISHED_DEEPSLATE), s(Blocks.CHISELED_DEEPSLATE), s(Blocks.DEEPSLATE_BRICKS), Blocks.DEEPSLATE_BRICK_STAIRS,
                    s(Blocks.LANTERN), true);
            case SUNKEN -> new Palette(s(Blocks.PRISMARINE_BRICKS), s(Blocks.PRISMARINE), s(Reg.MOON_MARBLE.get()), s(Blocks.PRISMARINE_BRICKS), s(Blocks.PRISMARINE),
                    s(Blocks.DARK_PRISMARINE), axis(Reg.MOON_MARBLE_PILLAR.get(), Direction.Axis.Y), s(Blocks.DARK_PRISMARINE), Blocks.DARK_PRISMARINE_STAIRS, s(Blocks.SEA_LANTERN), false);
            case ROOTS -> new Palette(s(Blocks.PACKED_MUD), s(Blocks.MOSS_BLOCK), s(Blocks.MUD_BRICKS), s(Blocks.MUD_BRICKS), s(Blocks.PACKED_MUD), s(Reg.VEILWOOD_PLANKS.get()),
                    axis(Reg.VEILWOOD_LOG.get(), Direction.Axis.Y), s(Blocks.PACKED_MUD), Blocks.MUD_BRICK_STAIRS, s(Blocks.SHROOMLIGHT), false);
            case EMBER -> new Palette(s(Blocks.POLISHED_BLACKSTONE_BRICKS), s(Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS), s(Blocks.SMOOTH_BASALT), s(Blocks.POLISHED_BLACKSTONE_BRICKS),
                    s(Blocks.BLACKSTONE), s(Blocks.RED_NETHER_BRICKS), axis(Blocks.POLISHED_BASALT, Direction.Axis.Y), s(Blocks.POLISHED_BLACKSTONE_BRICKS), Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS,
                    s(Blocks.LANTERN), true);
            case CRYSTAL -> new Palette(s(Reg.MOON_MARBLE.get()), s(Blocks.CALCITE), s(Reg.MOON_MARBLE_BRICKS.get()), s(Reg.MOON_MARBLE_BRICKS.get()), s(Blocks.CALCITE), s(Blocks.AMETHYST_BLOCK),
                    axis(Reg.MOON_MARBLE_PILLAR.get(), Direction.Axis.Y), s(Reg.MOON_MARBLE_BRICKS.get()), Reg.MOON_MARBLE_STAIRS.get(), s(Reg.PRISMATITE_BLOCK.get()), false);
            case HOLLOW -> new Palette(s(Blocks.END_STONE_BRICKS), s(Blocks.END_STONE), s(Blocks.PURPUR_BLOCK), s(Blocks.OBSIDIAN), s(Blocks.CRYING_OBSIDIAN), s(Blocks.PURPUR_BLOCK),
                    axis(Blocks.PURPUR_PILLAR, Direction.Axis.Y), s(Blocks.OBSIDIAN), Blocks.PURPUR_STAIRS, s(Blocks.PEARLESCENT_FROGLIGHT), false);
        };
    }

    static BlockState s(Block b) {
        return b.defaultBlockState();
    }

    static BlockState axis(Block b, Direction.Axis a) {
        return b.defaultBlockState().setValue(RotatedPillarBlock.AXIS, a);
    }

    private static BlockState stair(Palette p, Direction back, boolean top) {
        return p.stairs.defaultBlockState().setValue(StairBlock.FACING, back).setValue(StairBlock.HALF, top ? Half.TOP : Half.BOTTOM);
    }

    static BlockState candles(Block b, int n) {
        return b.defaultBlockState().setValue(CandleBlock.CANDLES, Mth.clamp(n, 1, 4)).setValue(CandleBlock.LIT, true);
    }

    static BlockState face(Block b, Direction d) {
        return b.defaultBlockState().setValue(switch (d) {
            case DOWN -> BlockStateProperties.DOWN;
            case UP -> BlockStateProperties.UP;
            case NORTH -> BlockStateProperties.NORTH;
            case SOUTH -> BlockStateProperties.SOUTH;
            case WEST -> BlockStateProperties.WEST;
            case EAST -> BlockStateProperties.EAST;
        }, true);
    }

    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    /** Мягкие пятна вместо шахматной ряби (0…1). */
    static double noise(int x, int z, double k) {
        return 0.5 + 0.27 * Math.sin(x * 0.7 + k) * Math.cos(z * 0.62 - k * 0.7) + 0.23 * Math.sin((x - z) * 0.41 + k * 1.9);
    }

    /** Клетка проёма в стене dir (в плоскости стены): 6…9, арка скругляет верхние углы. */
    static boolean way(int i) {
        return i >= DOOR_FROM && i <= DOOR_TO;
    }

    /** Подход к проёму: не заставлять. */
    static boolean lane(int doors, int x, int z) {
        boolean mx = x >= 5 && x <= 10, mz = z >= 5 && z <= 10;
        return mx && z <= 7 && (doors & AbyssLayout.N) != 0 || mx && z >= 8 && (doors & AbyssLayout.S) != 0
                || mz && x <= 7 && (doors & AbyssLayout.W) != 0 || mz && x >= 8 && (doors & AbyssLayout.E) != 0;
    }

    /** Построить комнату. inner — в какой стороне есть соседняя комната (там стена двойная, и в ней бывает ниша). */
    public static void build(Put put, Theme theme, Room room, int doors, int inner, long seed) {
        Palette p = palette(theme);
        Random rnd = new Random(seed);
        boolean alongZ = (Integer.bitCount(doors & (AbyssLayout.N | AbyssLayout.S)) >= Integer.bitCount(doors & (AbyssLayout.E | AbyssLayout.W)));
        shell(put, p, room, doors, seed, alongZ);
        pilasters(put, p, doors, alongZ);
        if (room != Room.TRAP) lamps(put, p, room, alongZ);
        Dress d = new Dress(put, p, theme, doors, inner, rnd, alongZ);
        d.niches();
        d.floor(room);
        d.walls();
        d.ceiling(room);
        switch (room) {
            case ENTRANCE -> entrance(put, p);
            case SEAL -> dais(put, p, rnd);
            case EXIT -> pit(put, p);
            case TREASURE -> treasure(put, p, theme);
            case SHRINE -> shrine(put, p, theme);
            case TRAP -> trap(put, rnd, doors);
            case HALL -> hall(put, p, theme, doors, rnd);
            case MIRRORS -> {
            }
        }
    }

    // ---------- костяк ----------

    private static void shell(Put put, Palette p, Room room, int doors, long seed, boolean alongZ) {
        BlockState air = Blocks.AIR.defaultBlockState();
        double k = (seed & 1023) * 0.013;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            boolean edge = x == 0 || x == 15 || z == 0 || z == 15;
            int side = alongZ ? Math.min(x, 15 - x) : Math.min(z, 15 - z);          // до боковой стены, над ней свод ниже
            int roof = edge ? 1 : side == 1 ? 8 : side == 2 ? 9 : TOP;
            put.at(x, -1, z, p.wall);
            put.at(x, 0, z, floor(p, doors, x, z, k));
            for (int y = 1; y <= TOP; y++) {
                BlockState b;
                if (edge) b = door(doors, x, y, z) ? air : frame(doors, x, y, z) ? p.trim : wall(p, x, y, z, k);
                else b = y >= roof ? p.vault : air;
                put.at(x, y, z, b);
            }
            if (!edge && side <= 2) { // уступ свода — перевёрнутой ступенью
                Direction back = alongZ ? (x < 8 ? Direction.WEST : Direction.EAST) : (z < 8 ? Direction.NORTH : Direction.SOUTH);
                put.at(x, roof - 1, z, stair(p, back, true));
            }
        }
        arch(put, p, doors);
    }

    private static BlockState wall(Palette p, int x, int y, int z, double k) {
        if (y == 1 || y == 7) return p.trim;
        return noise(x + z, y * 2, k) > 0.76 ? p.old : p.wall;
    }

    /** Дорожки от проёмов к середине и круг посреди комнаты; остальное — пол с потёртостями. */
    private static BlockState floor(Palette p, int doors, int x, int z, double k) {
        double r = Math.hypot(x - 7.5, z - 7.5);
        if (r < 4.9 && r > 3.9) return p.trim;
        if (r <= 3.9 || lane(doors, x, z) && way(alongDoor(doors, x, z))) return p.path;
        return noise(x, z, k + 2) > 0.66 ? p.worn : p.floor;
    }

    /** Поперёк какой стороны считать дорожку: у проёмов N/S — x, у W/E — z. */
    private static int alongDoor(int doors, int x, int z) {
        boolean ns = (doors & (z < 8 ? AbyssLayout.N : AbyssLayout.S)) != 0 && way(x);
        return ns ? x : z;
    }

    static boolean door(int doors, int x, int y, int z) {
        if (y > DOOR_HEIGHT) return false;
        return z == 0 && way(x) && (doors & AbyssLayout.N) != 0 || z == 15 && way(x) && (doors & AbyssLayout.S) != 0
                || x == 0 && way(z) && (doors & AbyssLayout.W) != 0 || x == 15 && way(z) && (doors & AbyssLayout.E) != 0;
    }

    private static boolean frame(int doors, int x, int y, int z) {
        if (y > DOOR_HEIGHT + 1) return false;
        return (z == 0 && (doors & AbyssLayout.N) != 0 || z == 15 && (doors & AbyssLayout.S) != 0) && x >= DOOR_FROM - 1 && x <= DOOR_TO + 1
                || (x == 0 && (doors & AbyssLayout.W) != 0 || x == 15 && (doors & AbyssLayout.E) != 0) && z >= DOOR_FROM - 1 && z <= DOOR_TO + 1;
    }

    /** Верхние углы проёмов — перевёрнутыми ступенями: проём читается аркой. */
    private static void arch(Put put, Palette p, int doors) {
        if ((doors & AbyssLayout.N) != 0) corners(put, p, 0, true);
        if ((doors & AbyssLayout.S) != 0) corners(put, p, 15, true);
        if ((doors & AbyssLayout.W) != 0) corners(put, p, 0, false);
        if ((doors & AbyssLayout.E) != 0) corners(put, p, 15, false);
    }

    private static void corners(Put put, Palette p, int wall, boolean alongX) {
        if (alongX) {
            put.at(DOOR_FROM, DOOR_HEIGHT, wall, stair(p, Direction.WEST, true));
            put.at(DOOR_TO, DOOR_HEIGHT, wall, stair(p, Direction.EAST, true));
        } else {
            put.at(wall, DOOR_HEIGHT, DOOR_FROM, stair(p, Direction.NORTH, true));
            put.at(wall, DOOR_HEIGHT, DOOR_TO, stair(p, Direction.SOUTH, true));
        }
    }

    /** Две арки поперёк свода: столбы у стен и рёбра под сводом. */
    private static final int[] RIBS = {3, 12};

    private static void pilasters(Put put, Palette p, int doors, boolean alongZ) {
        for (int r : RIBS) for (int i = 1; i <= 14; i++) {
            int d = Math.min(i, 15 - i);
            Direction back = alongZ ? (i < 8 ? Direction.WEST : Direction.EAST) : (i < 8 ? Direction.NORTH : Direction.SOUTH);
            if (d == 1) for (int y = 1; y <= 7; y++) rib(put, alongZ, i, y, r, y == 1 || y == 7 ? p.trim : p.pillar);
            else if (d == 2) rib(put, alongZ, i, 8, r, stair(p, back, true));
            else if (d == 3) rib(put, alongZ, i, 9, r, stair(p, back, true));
            else rib(put, alongZ, i, 9, r, p.trim);
            if (d == 2) rib(put, alongZ, i, 7, r, stair(p, back, true));
        }
    }

    private static void rib(Put put, boolean alongZ, int i, int y, int r, BlockState b) {
        if (alongZ) put.at(i, y, r, b);
        else put.at(r, y, i, b);
    }

    private static void lamps(Put put, Palette p, Room room, boolean alongZ) {
        int low = room == Room.SHRINE ? 7 : 6;
        for (int r : RIBS) for (int i : new int[]{5, 10}) {
            int x = alongZ ? i : r, z = alongZ ? r : i;
            for (int y = low + 1; y <= 8; y++) put.at(x, y, z, Blocks.CHAIN.defaultBlockState());
            put.at(x, low, z, p.hangs ? p.lamp.setValue(LanternBlock.HANGING, true) : p.lamp);
        }
    }

    // ---------- убранство ----------

    /** Ниши, пол у стен, лишайник, подвесы — по пятёрке этажей. */
    private record Dress(Put put, Palette p, Theme theme, int doors, int inner, Random rnd, boolean alongZ) {
        boolean rib(int x, int z) {
            int a = alongZ ? z : x;
            return a == RIBS[0] || a == RIBS[1];
        }

        boolean free(int x, int z) {
            return !lane(doors, x, z) && !rib(x, z);
        }

        /** Ниши 2×3 в двойных стенах, где нет проёма: по одной с каждой стороны от середины. */
        void niches() {
            for (int k = 0; k < 4; k++) {
                int bit = 1 << k;
                if ((inner & bit) == 0 || (doors & bit) != 0 || rnd.nextInt(4) == 0) continue;
                for (int c : new int[]{6, 8}) {
                    for (int w = 0; w < 2; w++) for (int y = 2; y <= 4; y++) {
                        int[] q = cell(k, c + w, 0);
                        put.at(q[0], y, q[1], y == 4 ? stair(p, SIDES[k], true) : y == 2 ? base(rnd) : fill(w, k));
                    }
                }
            }
        }

        /** Клетка у стены k: i — вдоль неё, depth — насколько от стены внутрь. */
        private int[] cell(int k, int i, int depth) {
            return switch (k) {
                case 0 -> new int[]{i, depth};
                case 1 -> new int[]{15 - depth, i};
                case 2 -> new int[]{i, 15 - depth};
                default -> new int[]{depth, i};
            };
        }

        private BlockState base(Random r) {
            return switch (theme) {
                case VAULT -> r.nextInt(3) == 0 ? s(Reg.SILVERWOOD_BOOKSHELF.get()) : s(Blocks.BOOKSHELF);
                case SUNKEN -> s(r.nextBoolean() ? Blocks.TUBE_CORAL_BLOCK : Blocks.BRAIN_CORAL_BLOCK);
                case ROOTS -> s(Blocks.MOSS_BLOCK);
                case EMBER -> s(Blocks.MAGMA_BLOCK);
                case CRYSTAL -> s(Reg.PRISMATITE_BLOCK.get());
                case HOLLOW -> s(Blocks.CRYING_OBSIDIAN);
            };
        }

        private BlockState fill(int w, int k) {
            return switch (theme) {
                case VAULT -> candles(w == 0 ? Blocks.GRAY_CANDLE : Blocks.LIGHT_GRAY_CANDLE, 2 + rnd.nextInt(3));
                case SUNKEN -> s(Blocks.AIR);
                case ROOTS -> w == 0 ? s(Reg.GLOWCAP.get()) : s(Blocks.FERN);
                case EMBER -> s(Blocks.AIR);
                case CRYSTAL -> Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP);
                case HOLLOW -> w == 0 ? s(Blocks.END_ROD) : s(Blocks.AIR);
            };
        }

        void floor(Room room) {
            boolean calm = room == Room.HALL || room == Room.ENTRANCE || room == Room.SHRINE;
            if (theme == Theme.SUNKEN) canals();
            for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
                if (!free(x, z) || theme == Theme.SUNKEN && canal(x, z)) continue;
                boolean rim = x == 1 || x == 14 || z == 1 || z == 14, corner = (x <= 2 || x >= 13) && (z <= 2 || z >= 13);
                double n = rnd.nextDouble(), m = noise(x, z, theme.ordinal() * 1.7);
                switch (theme) {
                    case VAULT -> {
                        if (corner && n < 0.5) put.at(x, 1, z, s(n < 0.2 ? Blocks.BARREL : n < 0.32 ? Blocks.DECORATED_POT : Blocks.COBWEB));
                        else if (rim && n < 0.14) put.at(x, 1, z, candles(Blocks.GRAY_CANDLE, 1 + rnd.nextInt(3)));
                        else if (calm && !rim && m > 0.78) put.at(x, 1, z, s(Blocks.GRAY_CARPET));
                    }
                    case SUNKEN -> {
                        if (rim && n < 0.12) put.at(x, 1, z, s(Reg.JELLY_BULB.get()));
                    }
                    case ROOTS -> {
                        if (corner) {
                            put.at(x, 1, z, s(Blocks.MANGROVE_ROOTS));
                            if (x == 1 || x == 14 || n < 0.4) put.at(x, 2, z, n < 0.6 ? s(Blocks.MANGROVE_ROOTS) : Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
                        } else if (m > 0.55 && n < 0.8) put.at(x, 1, z, s(Blocks.MOSS_CARPET));
                    }
                    case EMBER -> {
                        if (corner) {
                            int h = 1 + (int) (n * 3) + (x == 1 || x == 14 ? 1 : 0);
                            for (int y = 1; y <= h; y++) put.at(x, y, z, axis(Blocks.BASALT, Direction.Axis.Y));
                        } else if (rim && n < 0.16) put.at(x, 0, z, s(Blocks.MAGMA_BLOCK));
                        else if (rim && n < 0.24) put.at(x, 1, z, candles(Blocks.RED_CANDLE, 1 + rnd.nextInt(3)));
                    }
                    case CRYSTAL -> {
                        if (corner) {
                            put.at(x, 1, z, s(n < 0.45 ? Blocks.AMETHYST_BLOCK : n < 0.7 ? Reg.PRISMATITE_BLOCK.get() : Blocks.CALCITE));
                            put.at(x, 2, z, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP));
                        } else if (rim && n < 0.18) put.at(x, 1, z, (n < 0.09 ? Blocks.MEDIUM_AMETHYST_BUD : Blocks.LARGE_AMETHYST_BUD).defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP));
                    }
                    case HOLLOW -> {
                        if (corner && n < 0.6) {
                            put.at(x, 1, z, s(Blocks.CRYING_OBSIDIAN));
                            if (n < 0.25) put.at(x, 2, z, s(Blocks.END_ROD));
                        } else if (rim && n < 0.12) put.at(x, 1, z, candles(Blocks.PURPLE_CANDLE, 1 + rnd.nextInt(3)));
                    }
                }
            }
        }

        private boolean canal(int x, int z) {
            int a = alongZ ? x : z;
            return a == 2 || a == 13;
        }

        /** Затопленные залы: вдоль боковых стен — желоба с водой, в них травы и огурцы-огоньки. */
        private void canals() {
            for (int i = 1; i <= 14; i++) for (int c : new int[]{2, 13}) {
                int x = alongZ ? c : i, z = alongZ ? i : c;
                if (lane(doors, x, z) || rib(x, z)) continue;
                put.at(x, 0, z, s(Blocks.WATER));
                int n = rnd.nextInt(6);
                if (n == 0) put.at(x, 0, z, Blocks.SEA_PICKLE.defaultBlockState().setValue(SeaPickleBlock.PICKLES, 1 + rnd.nextInt(3)).setValue(SeaPickleBlock.WATERLOGGED, true));
                else if (n <= 2) put.at(x, 0, z, s(Blocks.SEAGRASS));
            }
        }

        /** Налёт на стенах: лишайник, жилы, лозы — пятнами, не полосой. */
        void walls() {
            double k = rnd.nextDouble() * 6;
            for (int side = 0; side < 4; side++) for (int i = 1; i <= 14; i++) for (int y = 2; y <= 6; y++) {
                int[] q = cell(side, i, 1);
                if (rib(q[0], q[1]) || (doors & 1 << side) != 0 && i >= 5 && i <= 10 && y <= 5) continue;
                if ((q[0] == 1 || q[0] == 14) && (q[1] == 1 || q[1] == 14)) continue;
                boolean niche = (inner & 1 << side) != 0 && i >= 6 && i <= 9 && y <= 4;
                if (niche || noise(i + side * 5, y * 3, k) < 0.68 || rnd.nextInt(3) == 0) continue;
                Block b = switch (theme) {
                    case VAULT -> Blocks.SCULK_VEIN;
                    case SUNKEN, ROOTS -> Blocks.GLOW_LICHEN;
                    case EMBER, CRYSTAL, HOLLOW -> null;
                };
                if (b != null) put.at(q[0], y, q[1], face(b, SIDES[side]));
                else if (theme == Theme.CRYSTAL && rnd.nextInt(3) == 0) put.at(q[0], y, q[1], Blocks.LARGE_AMETHYST_BUD.defaultBlockState().setValue(AmethystClusterBlock.FACING, SIDES[side].getOpposite()));
            }
        }

        void ceiling(Room room) {
            for (int n = 0; n < 12; n++) {
                int x = 4 + rnd.nextInt(8), z = 4 + rnd.nextInt(8), len = 1 + rnd.nextInt(3);
                if (rib(x, z) || room == Room.ENTRANCE && Math.hypot(x - 7.5, z - 7.5) < 3) continue;
                switch (theme) {
                    case VAULT -> {
                        for (int y = 9; y > 9 - len; y--) put.at(x, y, z, s(Blocks.CHAIN));
                    }
                    case SUNKEN, CRYSTAL -> {
                        if (n < 5) put.at(x, 9, z, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.DOWN));
                    }
                    case ROOTS -> put.at(x, 9, z, s(n < 3 ? Blocks.SPORE_BLOSSOM : Blocks.HANGING_ROOTS));
                    case EMBER -> {
                        for (int y = 9; y > 9 - len; y--) put.at(x, y, z, axis(Blocks.BASALT, Direction.Axis.Y));
                    }
                    case HOLLOW -> {
                        if (n < 5) put.at(x, 9, z, Blocks.END_ROD.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.DOWN));
                    }
                }
            }
        }
    }

    // ---------- что в комнате ----------

    /** Вход: в своде — шахта, из которой падают, под ней мягкий круг; рядом нить домой. */
    private static void entrance(Put put, Palette p) {
        for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) {
            boolean corner = (x == 6 || x == 9) && (z == 6 || z == 9);
            put.at(x, TOP, z, corner ? p.vault : s(Blocks.BLACK_CONCRETE));
            put.at(x, 0, z, corner ? p.trim : s(Reg.UNDERSIDE_MOSS.get()));
        }
        put.at(8, 1, 7, s(Reg.ABYSS_THREAD.get()));
    }

    /** Печать: восьмиугольное возвышение посреди комнаты, печать на нём, четыре низких столба — за ними можно укрыться. */
    private static void dais(Put put, Palette p, Random rnd) {
        for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) {
            boolean cx = x == 6 || x == 9, cz = z == 6 || z == 9;
            if (cx && cz) continue;
            put.at(x, 1, z, cx ? stair(p, x == 6 ? Direction.EAST : Direction.WEST, false) : cz ? stair(p, z == 6 ? Direction.SOUTH : Direction.NORTH, false) : p.trim);
        }
        put.at(7, 2, 7, s(Reg.ABYSS_SEAL.get()));
        for (int[] c : new int[][]{{4, 4}, {11, 4}, {4, 11}, {11, 11}}) {
            int h = 2 + rnd.nextInt(2);
            for (int y = 1; y <= h; y++) put.at(c[0], y, c[1], y == h ? p.trim : p.pillar);
        }
    }

    /** Люк: в круге пола — колодец 4×4 под обсидиановой крышкой, её середина слезится; внизу — разрыв, что ведёт ниже. */
    private static void pit(Put put, Palette p) {
        for (int x = 5; x <= 10; x++) for (int z = 5; z <= 10; z++) {
            boolean in = x >= 6 && x <= 9 && z >= 6 && z <= 9;
            for (int y = -5; y <= -1; y++) put.at(x, y, z, !in ? p.wall : y == -5 ? s(Blocks.BLACK_CONCRETE) : s(Blocks.AIR));
            boolean mid = x >= 7 && x <= 8 && z >= 7 && z <= 8;
            put.at(x, 0, z, mid ? s(Blocks.CRYING_OBSIDIAN) : in ? s(Blocks.OBSIDIAN) : p.trim);
        }
        put.at(7, -4, 7, s(Reg.ABYSS_RIFT.get())); // одна на весь колодец: рисует воронку 4×4
    }

    private static void treasure(Put put, Palette p, Theme theme) {
        for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) {
            boolean cx = x == 6 || x == 9, cz = z == 6 || z == 9;
            if (cx && cz) put.at(x, 1, z, candles(Blocks.YELLOW_CANDLE, 3));
            else put.at(x, 1, z, cx ? stair(p, x == 6 ? Direction.EAST : Direction.WEST, false) : cz ? stair(p, z == 6 ? Direction.SOUTH : Direction.NORTH, false) : s(Blocks.GOLD_BLOCK));
        }
        put.at(5, 0, 5, s(Reg.TRAP_RUNE.get()));
        put.at(10, 0, 10, s(Reg.TRAP_RUNE.get()));
        put.at(5, 0, 10, s(Reg.TRAP_RUNE.get()));
        put.at(10, 0, 5, s(Reg.TRAP_RUNE.get()));
    }

    /** Три алтаря дара полукругом. */
    private static void shrine(Put put, Palette p, Theme theme) {
        for (int x = 4; x <= 11; x++) for (int z = 4; z <= 11; z++) if (Math.hypot(x - 7.5, z - 7.5) < 3.2) put.at(x, 0, z, p.trim);
        for (int[] c : new int[][]{{5, 7}, {10, 7}, {7, 5}}) put.at(c[0], 1, c[1], s(Reg.ABYSS_ALTAR.get()));
        for (int[] c : new int[][]{{4, 5}, {11, 5}, {5, 10}, {10, 10}}) put.at(c[0], 1, c[1], candles(Blocks.WHITE_CANDLE, 3));
    }

    /** Ловушка: темно, руны вразброс — между ними всегда есть проход. */
    private static void trap(Put put, Random rnd, int doors) {
        int n = 0;
        boolean[][] put0 = new boolean[16][16];
        for (int i = 0; i < 60 && n < 14; i++) {
            int x = 2 + rnd.nextInt(12), z = 2 + rnd.nextInt(12);
            boolean near = false;
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) near |= put0[x + dx][z + dz];
            if (near) continue;
            put0[x][z] = true;
            put.at(x, 0, z, s(Reg.TRAP_RUNE.get()));
            put.at(x, 1, z, s(Blocks.AIR));
            n++;
        }
        for (int[] c : new int[][]{{4, 7}, {11, 8}}) put.at(c[0], 1, c[1], candles(Blocks.BLACK_CANDLE, 1));
    }

    /** Проходной зал: колоннада, садик у чаши или завал. */
    private static void hall(Put put, Palette p, Theme theme, int doors, Random rnd) {
        switch (rnd.nextInt(3)) {
            case 0 -> {
                for (int[] c : new int[][]{{5, 5}, {10, 5}, {5, 10}, {10, 10}}) for (int y = 1; y <= 9; y++) put.at(c[0], y, c[1], y == 1 || y == 9 ? p.trim : p.pillar);
            }
            case 1 -> {
                for (int x = 6; x <= 9; x++) for (int z = 6; z <= 9; z++) {
                    boolean cx = x == 6 || x == 9, cz = z == 6 || z == 9;
                    if (cx && cz) continue;
                    if (cx || cz) put.at(x, 1, z, p.trim);
                    else {
                        put.at(x, 0, z, theme == Theme.EMBER ? s(Blocks.MAGMA_BLOCK) : theme == Theme.ROOTS ? s(Blocks.MOSS_BLOCK) : s(Blocks.PRISMARINE));
                        put.at(x, 1, z, theme == Theme.EMBER || theme == Theme.HOLLOW ? s(Blocks.AIR) : theme == Theme.ROOTS ? s(Blocks.FLOWERING_AZALEA) : s(Blocks.WATER));
                    }
                }
            }
            default -> {
                for (int i = 0; i < 26; i++) {
                    int x = 4 + (int) (rnd.nextGaussian() * 1.6 + 3.5), z = 4 + (int) (rnd.nextGaussian() * 1.6 + 3.5);
                    if (x < 3 || x > 12 || z < 3 || z > 12) continue;
                    put.at(x, 1, z, rnd.nextInt(3) == 0 ? stair(p, SIDES[rnd.nextInt(4)], false) : p.old);
                }
            }
        }
    }
}
