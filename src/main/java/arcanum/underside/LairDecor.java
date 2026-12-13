package arcanum.underside;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BellAttachType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DripstoneThickness;

import java.util.Random;

/**
 * Убранство арены лабиринта (п. 4.95) — по хозяйке: три дочери Матери и три голоса Хора. Комната 16×16×12
 * (стены — 0 и 15, пол — y 0, свод — y 11), колонны в (3, 3), (12, 3), (3, 12), (12, 12), Сердце в (8, 1, 8).
 * Пол и стены не трогаем (Незыблемая кладка — из лабиринта не выкопаться): убранство стоит на полу (ковры, мох,
 * лишайник, лепестки — по ним можно ходить, кристаллы не упираются), у стен и в углах (друзы, корни, кладки,
 * клумбы), под сводом (сталактиты, корни, споровые цветы, лозы, колокола) и на стенах (лишайник, лозы, стяги).
 * Середина (5…10) и подходы к проёмам (6…9 у стен) свободны. Светильники — свои у каждой: на цепи под сводом.
 */
public final class LairDecor {
    private LairDecor() {
    }

    /** Хозяйка арены: дочери (по {@code BossMath.daughterVariant}) и голоса (по {@code BossMath.voiceVariant}). */
    public enum Theme { CAUSTIC, MIRE, BROOD, SILENCER, HERALD, HEALER }

    /** Куда ставить блок (в комнате — локальные координаты 0…15). */
    @FunctionalInterface
    public interface Put {
        void at(int x, int y, int z, BlockState state);
    }

    static final int[][] PILLARS = {{3, 3}, {12, 3}, {3, 12}, {12, 12}};
    static final int[][] LAMPS = {{5, 5}, {10, 5}, {5, 10}, {10, 10}};
    /** Углы: клетки у угла комнаты (x, z — 1 или 2 от стены). */
    static final int[][] CORNERS = {{1, 1, 1, 1}, {14, 1, -1, 1}, {1, 14, 1, -1}, {14, 14, -1, -1}};

    public static void decorate(Theme theme, Put put, long seed) {
        Random rnd = new Random(seed ^ 0x5DEECE66DL ^ theme.ordinal());
        switch (theme) {
            case CAUSTIC -> caustic(put, rnd);
            case MIRE -> mire(put, rnd);
            case BROOD -> brood(put, rnd);
            case SILENCER -> silencer(put, rnd);
            case HERALD -> herald(put, rnd);
            case HEALER -> healer(put, rnd);
        }
    }

    // ---------- общее ----------

    /** Подход к проёму (оставить пустым). */
    static boolean door(int x, int z) {
        boolean midX = x >= 5 && x <= 10, midZ = z >= 5 && z <= 10;
        return midX && (z <= 2 || z >= 13) || midZ && (x <= 2 || x >= 13);
    }

    /** Середина арены — бой. */
    static boolean middle(int x, int z) {
        return x >= 5 && x <= 10 && z >= 5 && z <= 10;
    }

    static boolean pillar(int x, int z) {
        for (int[] p : PILLARS) if (p[0] == x && p[1] == z) return true;
        return false;
    }

    static boolean lamp(int x, int z) {
        for (int[] p : LAMPS) if (p[0] == x && p[1] == z) return true;
        return false;
    }

    /** Клетка у стены (внутри комнаты), не у проёма и не угол. */
    static boolean rim(int x, int z) {
        boolean edge = x == 1 || x == 14 || z == 1 || z == 14;
        return edge && !door(x, z) && !corner(x, z);
    }

    static boolean corner(int x, int z) {
        return (x <= 2 || x >= 13) && (z <= 2 || z >= 13);
    }

    /** Мягкий шум для пятен (0…1). */
    static double noise(int x, int z, double phase) {
        return 0.5 + 0.25 * Math.sin(x * 0.9 + phase) * Math.cos(z * 0.8 - phase * 0.7) + 0.25 * Math.sin((x + z) * 0.55 + phase * 1.3);
    }

    /** Светильник на цепи под сводом вместо фонаря душ. */
    static void lamps(Put put, BlockState lamp, boolean hanging) {
        lamps(put, lamp, hanging, 9);
    }

    /** Светильники на цепях с потолка, сам светильник — на высоте y. */
    static void lamps(Put put, BlockState lamp, boolean hanging, int y) {
        for (int[] p : LAMPS) {
            for (int cy = y + 1; cy <= 10; cy++) put.at(p[0], cy, p[1], Blocks.CHAIN.defaultBlockState());
            put.at(p[0], y, p[1], hanging ? lamp.setValue(LanternBlock.HANGING, true) : lamp);
        }
    }

    /** Лишайник / жилка (многогранник) на стороне face соседнего блока. */
    static BlockState face(Block block, Direction face) {
        return block.defaultBlockState().setValue(switch (face) {
            case DOWN -> BlockStateProperties.DOWN;
            case UP -> BlockStateProperties.UP;
            case NORTH -> BlockStateProperties.NORTH;
            case SOUTH -> BlockStateProperties.SOUTH;
            case WEST -> BlockStateProperties.WEST;
            case EAST -> BlockStateProperties.EAST;
        }, true);
    }

    /** Сторона стены для клетки у неё (или null). */
    static Direction wallSide(int x, int z) {
        if (x == 1) return Direction.WEST;
        if (x == 14) return Direction.EAST;
        if (z == 1) return Direction.NORTH;
        if (z == 14) return Direction.SOUTH;
        return null;
    }

    /** Свечи: n штук, зажжены. */
    static BlockState candles(Block candle, int n) {
        return candle.defaultBlockState().setValue(CandleBlock.CANDLES, Math.max(1, Math.min(4, n))).setValue(CandleBlock.LIT, true);
    }

    /** Пятна лишайника/жилок на стенах (y 2…9) и под сводом. */
    static void veins(Put put, Random rnd, Block block, double wall, double ceiling) {
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            Direction side = wallSide(x, z);
            if (side != null && !(x == 1 && z == 1)) {
                for (int y = 2; y <= 9; y++) {
                    if (door(x, z) && y <= 5 || corner(x, z) && y <= 3) continue;
                    if (rnd.nextDouble() < wall * noise(x + y, z - y, 1.7)) put.at(x, y, z, face(block, side));
                }
            }
            if (!pillar(x, z) && !lamp(x, z) && rnd.nextDouble() < ceiling * noise(x, z, 4.1)) put.at(x, 10, z, face(block, Direction.UP));
        }
    }

    // ---------- Едкая: кислотный грот ----------

    static void caustic(Put put, Random rnd) {
        lamps(put, Blocks.VERDANT_FROGLIGHT.defaultBlockState(), false);
        BlockState lime = Blocks.LIME_STAINED_GLASS.defaultBlockState(), green = Blocks.GREEN_STAINED_GLASS.defaultBlockState();
        // друзы в углах: светящееся ядро, вокруг — стёкла лесенкой (3, 2, 2, 1)
        for (int[] c : CORNERS) {
            int x = c[0], z = c[1], sx = c[2], sz = c[3];
            put.at(x, 1, z, Blocks.VERDANT_FROGLIGHT.defaultBlockState());
            put.at(x, 2, z, lime);
            put.at(x, 3, z, green);
            put.at(x + sx, 1, z, green);
            put.at(x + sx, 2, z, lime);
            put.at(x, 1, z + sz, lime);
            put.at(x, 2, z + sz, green);
            put.at(x + sx, 1, z + sz, Blocks.SLIME_BLOCK.defaultBlockState());
            put.at(x + 2 * sx, 1, z, Blocks.GREEN_CANDLE.defaultBlockState().setValue(CandleBlock.CANDLES, 3).setValue(CandleBlock.LIT, true));
        }
        // у колонн — кристаллы по диагоналям и студень у подножия
        for (int[] p : PILLARS) {
            int k = 0;
            for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) {
                put.at(p[0] + dx, 1, p[1] + dz, k % 2 == 0 ? lime : green);
                if (k == (p[0] + p[1]) % 4) put.at(p[0] + dx, 2, p[1] + dz, green);
                k++;
            }
        }
        // у стен: студень и свечи вразброс
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (!rim(x, z)) continue;
            double n = rnd.nextDouble();
            if (n < 0.22) put.at(x, 1, z, Blocks.SLIME_BLOCK.defaultBlockState());
            else if (n < 0.34) put.at(x, 1, z, candles(Blocks.LIME_CANDLE, 1 + rnd.nextInt(3)));
        }
        // пол: светящийся лишайник пятнами
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (pillar(x, z) || corner(x, z) || rim(x, z) || door(x, z)) continue;
            if (noise(x, z, 0.4) > 0.72 && rnd.nextDouble() < 0.7) put.at(x, 1, z, face(Blocks.GLOW_LICHEN, Direction.DOWN));
        }
        veins(put, rnd, Blocks.GLOW_LICHEN, 0.25, 0.25);
        // сталактиты: капельник под сводом (1–2 блока)
        for (int i = 0; i < 14; i++) {
            int x = 2 + rnd.nextInt(12), z = 2 + rnd.nextInt(12);
            if (pillar(x, z) || lamp(x, z)) continue;
            boolean two = rnd.nextBoolean();
            BlockState tip = Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(PointedDripstoneBlock.TIP_DIRECTION, Direction.DOWN)
                    .setValue(PointedDripstoneBlock.THICKNESS, DripstoneThickness.TIP);
            if (two) {
                put.at(x, 10, z, tip.setValue(PointedDripstoneBlock.THICKNESS, DripstoneThickness.FRUSTUM));
                put.at(x, 9, z, tip);
            } else put.at(x, 10, z, tip);
        }
    }

    // ---------- Тинная: топь ----------

    static void mire(Put put, Random rnd) {
        lamps(put, Blocks.SHROOMLIGHT.defaultBlockState(), false);
        // пол: мох пятнами (кроме середины — там реже)
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (pillar(x, z) || corner(x, z)) continue;
            double n = noise(x, z, 2.2) + (middle(x, z) ? -0.15 : 0.05);
            if (n > 0.55) put.at(x, 1, z, Blocks.MOSS_CARPET.defaultBlockState());
        }
        // углы: мангровые корни над илом, по краю — папоротник на мху
        for (int[] c : CORNERS) {
            int x = c[0], z = c[1], sx = c[2], sz = c[3];
            put.at(x, 1, z, Blocks.MUDDY_MANGROVE_ROOTS.defaultBlockState());
            put.at(x, 2, z, Blocks.MANGROVE_ROOTS.defaultBlockState());
            put.at(x, 3, z, Blocks.MANGROVE_ROOTS.defaultBlockState());
            put.at(x + sx, 1, z, Blocks.MANGROVE_ROOTS.defaultBlockState());
            put.at(x, 1, z + sz, Blocks.MUD.defaultBlockState());
            put.at(x, 2, z + sz, Blocks.MANGROVE_ROOTS.defaultBlockState());
            put.at(x + sx, 1, z + sz, Blocks.MOSS_BLOCK.defaultBlockState());
            put.at(x + sx, 2, z + sz, Blocks.FERN.defaultBlockState());
        }
        // у колонн — корни по диагоналям
        for (int[] p : PILLARS) {
            for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) {
                put.at(p[0] + dx, 1, p[1] + dz, (dx + dz) == 0 ? Blocks.MANGROVE_ROOTS.defaultBlockState() : Blocks.MOSS_CARPET.defaultBlockState());
            }
        }
        // у стен: кочки мха с папоротником
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (!rim(x, z)) continue;
            if (rnd.nextDouble() < 0.3) {
                put.at(x, 1, z, Blocks.MOSS_BLOCK.defaultBlockState());
                if (rnd.nextBoolean()) put.at(x, 2, z, Blocks.FERN.defaultBlockState());
            }
        }
        veins(put, rnd, Blocks.GLOW_LICHEN, 0.12, 0.1);
        // под сводом: свисающие корни и лозы
        for (int i = 0; i < 26; i++) {
            int x = 1 + rnd.nextInt(14), z = 1 + rnd.nextInt(14);
            if (pillar(x, z) || lamp(x, z)) continue;
            put.at(x, 10, z, Blocks.HANGING_ROOTS.defaultBlockState());
        }
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            Direction side = wallSide(x, z);
            if (side == null || door(x, z) || rnd.nextDouble() > 0.18) continue;
            int len = 2 + rnd.nextInt(4);
            BlockState vine = Blocks.VINE.defaultBlockState().setValue(switch (side) {
                case WEST -> BlockStateProperties.WEST;
                case EAST -> BlockStateProperties.EAST;
                case NORTH -> BlockStateProperties.NORTH;
                default -> BlockStateProperties.SOUTH;
            }, true);
            for (int y = 10; y > 10 - len; y--) put.at(x, y, z, vine);
        }
    }

    // ---------- Плодовитая: колыбель ----------

    static void brood(Put put, Random rnd) {
        lamps(put, Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState(), false);
        BlockState azalea = Blocks.FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        // пол: розовые лепестки пятнами
        Direction[] dirs = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (pillar(x, z) || corner(x, z)) continue;
            double n = noise(x, z, 3.3);
            if (n > 0.58 && rnd.nextDouble() < 0.85) put.at(x, 1, z, Blocks.PINK_PETALS.defaultBlockState()
                    .setValue(PinkPetalsBlock.AMOUNT, 1 + Math.min(3, (int) ((n - 0.58) * 9))).setValue(PinkPetalsBlock.FACING, dirs[rnd.nextInt(4)]));
        }
        // углы: кладки яиц под цветущей азалией, жемчужное «яйцо»-светильник
        for (int[] c : CORNERS) {
            int x = c[0], z = c[1], sx = c[2], sz = c[3];
            put.at(x, 1, z, Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState());
            put.at(x, 2, z, azalea);
            put.at(x + sx, 1, z, Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS, 3 + rnd.nextInt(2)));
            put.at(x, 1, z + sz, Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS, 2 + rnd.nextInt(3)));
            put.at(x + sx, 1, z + sz, azalea);
            put.at(x + 2 * sx, 1, z, Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS, 1 + rnd.nextInt(2)));
            put.at(x, 1, z + 2 * sz, candles(Blocks.PINK_CANDLE, 2 + rnd.nextInt(2)));
        }
        // у колонн: азалия и свечи
        for (int[] p : PILLARS) {
            int k = 0;
            for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) {
                put.at(p[0] + dx, 1, p[1] + dz, k % 2 == 0 ? azalea : candles(Blocks.PINK_CANDLE, 3));
                k++;
            }
        }
        // у стен: кладки и свечи вразброс
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (!rim(x, z)) continue;
            double n = rnd.nextDouble();
            if (n < 0.16) put.at(x, 1, z, Blocks.TURTLE_EGG.defaultBlockState().setValue(TurtleEggBlock.EGGS, 1 + rnd.nextInt(4)));
            else if (n < 0.26) put.at(x, 1, z, candles(Blocks.MAGENTA_CANDLE, 1 + rnd.nextInt(3)));
            else if (n < 0.34) put.at(x, 1, z, azalea);
        }
        // под сводом: споровые цветы (сыплют розовую пыльцу)
        for (int i = 0; i < 10; i++) {
            int x = 2 + rnd.nextInt(12), z = 2 + rnd.nextInt(12);
            if (pillar(x, z) || lamp(x, z)) continue;
            put.at(x, 10, z, Blocks.SPORE_BLOSSOM.defaultBlockState());
        }
    }

    // ---------- Глушитель: безмолвная крипта ----------

    static void silencer(Put put, Random rnd) {
        lamps(put, Blocks.SOUL_LANTERN.defaultBlockState(), true, 6); // души светят слабее — ниже к полу
        // пол: скалк-жилки пятнами, в углах — курганы скалка со свечами
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (pillar(x, z) || corner(x, z) || door(x, z)) continue;
            if (noise(x, z, 5.1) > 0.62 && rnd.nextDouble() < 0.8) put.at(x, 1, z, face(Blocks.SCULK_VEIN, Direction.DOWN));
        }
        for (int[] c : CORNERS) {
            int x = c[0], z = c[1], sx = c[2], sz = c[3];
            put.at(x, 1, z, Blocks.SCULK.defaultBlockState());
            put.at(x, 2, z, Blocks.SCULK.defaultBlockState());
            put.at(x, 3, z, candles(Blocks.BLACK_CANDLE, 3));
            put.at(x + sx, 1, z, Blocks.SCULK.defaultBlockState());
            put.at(x + sx, 2, z, candles(Blocks.GRAY_CANDLE, 2));
            put.at(x, 1, z + sz, Blocks.SCULK.defaultBlockState());
            put.at(x, 2, z + sz, candles(Blocks.BLACK_CANDLE, 1));
            put.at(x + sx, 1, z + sz, face(Blocks.SCULK_VEIN, Direction.DOWN));
        }
        // у колонн и стен: свечи, скалк вразброс
        for (int[] p : PILLARS) {
            put.at(p[0] + 1, 1, p[1] + 1, candles(Blocks.GRAY_CANDLE, 2));
            put.at(p[0] - 1, 1, p[1] - 1, candles(Blocks.BLACK_CANDLE, 3));
        }
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (!rim(x, z)) continue;
            double n = rnd.nextDouble();
            if (n < 0.2) put.at(x, 1, z, Blocks.SCULK.defaultBlockState());
            else if (n < 0.3) put.at(x, 1, z, candles(Blocks.BLACK_CANDLE, 1 + rnd.nextInt(4)));
        }
        veins(put, rnd, Blocks.SCULK_VEIN, 0.3, 0.2);
        // под сводом: немые верёвки колоколов — цепи разной длины
        for (int i = 0; i < 8; i++) {
            int x = 2 + rnd.nextInt(12), z = 2 + rnd.nextInt(12);
            if (pillar(x, z) || lamp(x, z) || middle(x, z)) continue;
            int len = 2 + rnd.nextInt(4);
            for (int y = 10; y > 10 - len; y--) put.at(x, y, z, Blocks.CHAIN.defaultBlockState());
        }
    }

    // ---------- Вестник: зал фанфар ----------

    static void herald(Put put, Random rnd) {
        lamps(put, Blocks.LANTERN.defaultBlockState(), true);
        // пол: два кольца ковров вокруг Сердца — золотое и белое
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (pillar(x, z)) continue;
            double d = Math.hypot(x - 7.5, z - 7.5);
            if (d >= 3.4 && d <= 4.3) put.at(x, 1, z, Blocks.YELLOW_CARPET.defaultBlockState());
            else if (d >= 5.6 && d <= 6.3) put.at(x, 1, z, Blocks.WHITE_CARPET.defaultBlockState());
        }
        // углы: колокол на золотом постаменте
        for (int[] c : CORNERS) {
            int x = c[0], z = c[1], sx = c[2], sz = c[3];
            put.at(x, 1, z, Blocks.GOLD_BLOCK.defaultBlockState());
            put.at(x, 2, z, Blocks.BELL.defaultBlockState().setValue(BellBlock.ATTACHMENT, BellAttachType.FLOOR)
                    .setValue(BellBlock.FACING, sx > 0 == sz > 0 ? Direction.NORTH : Direction.EAST));
            put.at(x + sx, 1, z, candles(Blocks.YELLOW_CANDLE, 3));
            put.at(x, 1, z + sz, candles(Blocks.WHITE_CANDLE, 2));
        }
        // стяги на стенах (жёлтые и белые), по два на стену, мимо проёмов
        int k = 0;
        for (int along : new int[]{3, 12}) {
            put.at(1, 6, along, banner(k++, Direction.EAST));
            put.at(14, 6, along, banner(k++, Direction.WEST));
            put.at(along, 6, 1, banner(k++, Direction.SOUTH));
            put.at(along, 6, 14, banner(k++, Direction.NORTH));
        }
        // у колонн: свечи
        for (int[] p : PILLARS) for (int dx = -1; dx <= 1; dx += 2) {
            put.at(p[0] + dx, 1, p[1] - dx, candles(dx > 0 ? Blocks.YELLOW_CANDLE : Blocks.WHITE_CANDLE, 2 + rnd.nextInt(3)));
        }
        // под сводом: колокола посреди стен
        for (int[] b : new int[][]{{7, 3}, {12, 7}, {8, 12}, {3, 8}}) {
            put.at(b[0], 10, b[1], Blocks.BELL.defaultBlockState().setValue(BellBlock.ATTACHMENT, BellAttachType.CEILING));
        }
    }

    static BlockState banner(int k, Direction facing) {
        Block b = k % 2 == 0 ? Blocks.YELLOW_WALL_BANNER : Blocks.WHITE_WALL_BANNER;
        return b.defaultBlockState().setValue(WallBannerBlock.FACING, facing);
    }

    // ---------- Целитель: сад-святилище ----------

    static void healer(Put put, Random rnd) {
        lamps(put, Blocks.SEA_LANTERN.defaultBlockState(), false);
        Block[] flowers = {Blocks.LILY_OF_THE_VALLEY, Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER, Blocks.WHITE_TULIP};
        // пол: мох пятнами
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (pillar(x, z) || corner(x, z)) continue;
            if (noise(x, z, 6.3) + (middle(x, z) ? -0.12 : 0) > 0.62) put.at(x, 1, z, Blocks.MOSS_CARPET.defaultBlockState());
        }
        // углы: цветущая азалия на мху, белые свечи
        for (int[] c : CORNERS) {
            int x = c[0], z = c[1], sx = c[2], sz = c[3];
            put.at(x, 1, z, Blocks.MOSS_BLOCK.defaultBlockState());
            put.at(x, 2, z, Blocks.FLOWERING_AZALEA.defaultBlockState());
            put.at(x + sx, 1, z, Blocks.MOSS_BLOCK.defaultBlockState());
            put.at(x + sx, 2, z, flowers[rnd.nextInt(flowers.length)].defaultBlockState());
            put.at(x, 1, z + sz, Blocks.MOSS_BLOCK.defaultBlockState());
            put.at(x, 2, z + sz, flowers[rnd.nextInt(flowers.length)].defaultBlockState());
            put.at(x + sx, 1, z + sz, candles(Blocks.WHITE_CANDLE, 3));
        }
        // у стен: клумбы — мох с цветами
        for (int x = 1; x <= 14; x++) for (int z = 1; z <= 14; z++) {
            if (!rim(x, z) || rnd.nextDouble() > 0.45) continue;
            put.at(x, 1, z, Blocks.MOSS_BLOCK.defaultBlockState());
            put.at(x, 2, z, flowers[rnd.nextInt(flowers.length)].defaultBlockState());
        }
        // у колонн: свечи и мох
        for (int[] p : PILLARS) {
            int k = 0;
            for (int dx = -1; dx <= 1; dx += 2) for (int dz = -1; dz <= 1; dz += 2) {
                put.at(p[0] + dx, 1, p[1] + dz, k++ % 2 == 0 ? candles(Blocks.WHITE_CANDLE, 2) : Blocks.MOSS_CARPET.defaultBlockState());
            }
        }
        // под сводом: светящиеся лозы с ягодами
        for (int i = 0; i < 16; i++) {
            int x = 1 + rnd.nextInt(14), z = 1 + rnd.nextInt(14);
            if (pillar(x, z) || lamp(x, z)) continue;
            int len = 1 + rnd.nextInt(4);
            for (int j = 0; j < len; j++) {
                boolean tip = j == len - 1;
                BlockState s = (tip ? Blocks.CAVE_VINES : Blocks.CAVE_VINES_PLANT).defaultBlockState()
                        .setValue(BlockStateProperties.BERRIES, rnd.nextInt(3) > 0);
                put.at(x, 10 - j, z, s);
            }
        }
        veins(put, rnd, Blocks.GLOW_LICHEN, 0.08, 0.06);
    }
}
