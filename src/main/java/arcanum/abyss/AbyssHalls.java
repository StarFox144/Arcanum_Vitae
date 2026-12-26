package arcanum.abyss;

import arcanum.abyss.AbyssRooms.Palette;
import arcanum.abyss.AbyssRooms.Put;
import arcanum.abyss.logic.AbyssLayout;
import arcanum.abyss.logic.AbyssMath.Theme;
import arcanum.boss.logic.BossMath;
import arcanum.core.Reg;
import arcanum.underside.LabyrinthRoomPiece;
import arcanum.underside.logic.LabyrinthLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Арены хозяев Бездны (п. 4.145). Малая — та же комната с убранством дочери или голоса, что в лабиринтах Изнанки. Великая —
 * восьмиугольный зал 48×48 под куполом: восемь столбов, рёбра от них сходятся к замку свода, материалы — от пятёрки этажей.
 */
public final class AbyssHalls {
    private AbyssHalls() {}

    /** Сторона великого зала, верх свода. */
    public static final int SIDE = 48, TOP = 20;
    private static final double MID = 23.5;
    private static final int COLUMNS = 8;
    private static final double RING = 16.5;

    /** Малая арена: kind 0…2 — дочери, 3…5 — голоса. Проёмы — на запад и на восток. */
    public static void small(ServerLevel level, BlockPos at, int kind, long seed) {
        boolean voice = kind >= 3;
        long start = 0;
        while ((voice ? BossMath.voiceVariant(start) : BossMath.daughterVariant(start)) != kind % 3) start++;
        var box = new BoundingBox(at.getX(), at.getY(), at.getZ(), at.getX() + 15, at.getY() + 11, at.getZ() + 15);
        new LabyrinthRoomPiece(LabyrinthLayout.Room.BOSS, AbyssLayout.W | AbyssLayout.E, 0, seed, start, box,
                (voice ? LabyrinthLayout.Boss.CHOIR : LabyrinthLayout.Boss.DAUGHTER).ordinal()).build(level, box, RandomSource.create(seed));
        level.removeBlockEntity(at.offset(8, 1, 8)); // Сердце лабиринта здесь ни к чему
        level.setBlock(at.offset(8, 1, 8), Blocks.AIR.defaultBlockState(), 2);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) level.setBlock(at.offset(x, -1, z), Reg.STEADFAST_MASONRY.get().defaultBlockState(), 2);
    }

    /** Клетка (col, row) великого зала; put — в координатах клетки. */
    public static void grand(Put put, Theme theme, int col, int row) {
        Palette p = AbyssRooms.palette(theme);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = -1; y <= TOP; y++) {
            put.at(x, y, z, state(p, theme, col * 16 + x, y, row * 16 + z));
        }
    }

    /** До стены восьмиугольника изнутри (больше нуля — внутри). */
    private static double inside(double dx, double dz) {
        return Math.min(22.6 - Math.max(Math.abs(dx), Math.abs(dz)), (32 - Math.abs(dx) - Math.abs(dz)) * 0.7071);
    }

    private static double ceiling(double r) {
        return 11 + 8.4 * Math.sqrt(Math.max(0, 1 - r * r / (25.5 * 25.5)));
    }

    /** Одна из восьми точек кольца радиуса q; shift — в долях шага между столбами (0,5 — напротив столбов). */
    private static boolean spot(double dx, double dz, double q, double shift) {
        double step = 2 * Math.PI / COLUMNS, a = (Math.round(Math.atan2(dz, dx) / step - shift) + shift) * step;
        double ox = dx - Math.cos(a) * q, oz = dz - Math.sin(a) * q;
        return ox > -0.49 && ox < 0.51 && oz > -0.49 && oz < 0.51;
    }

    /** Угол до ближайшего из восьми столбов, в блоках по дуге. */
    private static double arc(double dx, double dz) {
        double step = 2 * Math.PI / COLUMNS, a = Math.atan2(dz, dx) - step / 2;
        return Math.abs(a - Math.round(a / step) * step) * Math.hypot(dx, dz);
    }

    static BlockState state(Palette p, Theme theme, int x, int y, int z) {
        double dx = x - MID, dz = z - MID, r = Math.hypot(dx, dz), in = inside(dx, dz);
        boolean way = Math.abs(dz) < 2;                                     // от входа к люку
        if (y < 0) return p.wall();
        if (in <= 0) {
            if (way && Math.abs(dx) > 20 && y >= 1 && y <= AbyssRooms.DOOR_HEIGHT) return AbyssRooms.s(Blocks.AIR);
            if (y == 1 || y == 9) return p.trim();
            if (y == 5 && in > -0.9 && Math.floorMod((int) Math.round((Math.atan2(dz, dx) + Math.PI) * 11), 9) == 4 && !(Math.abs(dz) < 4)) return light(p, theme);
            return AbyssRooms.noise(x + z, y * 2, 3.1) > 0.74 ? p.old() : p.wall();
        }
        if (y == 0) {
            if (way) return p.path();
            if (r < 8.5 + 1.6 * AbyssRooms.noise(x, z, 5)) return p.path();
            return AbyssRooms.noise(x, z, 1.4) > 0.62 ? p.worn() : in < 1 ? p.trim() : p.floor();
        }
        double top = ceiling(r);
        double near = arc(dx, dz);
        if (y >= top) return near < 0.8 || r < 2.5 ? p.trim() : p.vault();
        if (y >= top - 1.4 && near < 0.8 && r > 4) return p.trim();          // ребро свода
        double column = Math.hypot(near, r - RING);
        if (Math.abs(r - RING) < 1.6 && near < 1.6) {
            if (y <= 1 || y >= top - 2.6) return p.trim();
            if (near < 1.05 && Math.abs(r - RING) < 1.05) return p.pillar();
            if (y == 2 || y >= top - 3.6) return stairTo(p, dx, dz, r, y != 2);
        }
        if (column > 3 && in < 1.1 && !(Math.abs(dz) < 5)) return edge(theme, x, y, z);
        // светильники: кольцом между столбами и серединой
        if (y >= 9 && spot(dx, dz, 10.5, 0)) return y == 9 ? (p.hangs() ? p.lamp().setValue(LanternBlock.HANGING, true) : p.lamp()) : AbyssRooms.s(Blocks.CHAIN);
        if (y == 1 && spot(dx, dz, RING - 2.6, 0.5)) return p.lamp();        // у подножия столбов, чтобы пол был виден
        return AbyssRooms.s(Blocks.AIR);
    }

    /** Ступень капители или подножия: спинкой к столбу. */
    private static BlockState stairTo(Palette p, double dx, double dz, double r, boolean top) {
        double step = 2 * Math.PI / COLUMNS, a = Math.round((Math.atan2(dz, dx) - step / 2) / step) * step + step / 2;
        double tx = Math.cos(a) * RING - dx, tz = Math.sin(a) * RING - dz;
        Direction d = Math.abs(tx) > Math.abs(tz) ? (tx > 0 ? Direction.EAST : Direction.WEST) : (tz > 0 ? Direction.SOUTH : Direction.NORTH);
        return p.stairs().defaultBlockState().setValue(StairBlock.FACING, d).setValue(StairBlock.HALF, top ? Half.TOP : Half.BOTTOM);
    }

    private static BlockState light(Palette p, Theme theme) {
        return p.hangs() ? AbyssRooms.s(theme == Theme.EMBER ? Blocks.SHROOMLIGHT : Blocks.SEA_LANTERN) : p.lamp();
    }

    /** Убранство у стен — пятнами, чтобы середина осталась пустой. */
    private static BlockState edge(Theme theme, int x, int y, int z) {
        double n = AbyssRooms.noise(x * 2, z * 2, theme.ordinal() * 2.1 + 0.7);
        int h = hash(x, z);
        if (y == 1 && n > 0.56) return switch (theme) {
            case VAULT -> h % 3 == 0 ? AbyssRooms.candles(Blocks.GRAY_CANDLE, 1 + h % 4) : h % 3 == 1 ? AbyssRooms.s(Blocks.DECORATED_POT) : AbyssRooms.s(Reg.SILVERWOOD_BOOKSHELF.get());
            case SUNKEN -> AbyssRooms.s(h % 2 == 0 ? Reg.JELLY_BULB.get() : Blocks.DARK_PRISMARINE);
            case ROOTS -> AbyssRooms.s(h % 2 == 0 ? Blocks.MANGROVE_ROOTS : Blocks.FLOWERING_AZALEA);
            case EMBER -> h % 2 == 0 ? AbyssRooms.axis(Blocks.BASALT, Direction.Axis.Y) : AbyssRooms.candles(Blocks.RED_CANDLE, 1 + h % 4);
            case CRYSTAL -> AbyssRooms.s(h % 2 == 0 ? Blocks.AMETHYST_BLOCK : Reg.PRISMATITE_BLOCK.get());
            case HOLLOW -> h % 2 == 0 ? AbyssRooms.s(Blocks.CRYING_OBSIDIAN) : AbyssRooms.candles(Blocks.PURPLE_CANDLE, 1 + h % 4);
        };
        if (y == 2 && n > 0.62) return switch (theme) {
            case ROOTS -> h % 2 == 0 ? AbyssRooms.s(Blocks.MOSS_CARPET) : AbyssRooms.s(Blocks.AIR);
            case EMBER -> h % 2 == 0 ? AbyssRooms.axis(Blocks.BASALT, Direction.Axis.Y) : AbyssRooms.s(Blocks.AIR);
            case CRYSTAL -> Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP);
            case HOLLOW -> h % 2 == 0 ? AbyssRooms.s(Blocks.END_ROD) : AbyssRooms.s(Blocks.AIR);
            default -> AbyssRooms.s(Blocks.AIR);
        };
        return AbyssRooms.s(Blocks.AIR);
    }

    private static int hash(int x, int z) {
        int h = x * 73856093 ^ z * 19349663;
        return (h ^ h >>> 13) & 0xFFFF;
    }
}
