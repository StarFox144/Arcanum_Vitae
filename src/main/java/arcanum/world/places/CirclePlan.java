package arcanum.world.places;

import arcanum.core.Reg;
import arcanum.underside.build.Kit;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static arcanum.world.places.Site.*;

/**
 * Каменный круг (п. 4.141): вал и ров, кольцо грубых камней с перекладинами — часть рухнула, — внутри шесть светлых камней, на
 * каждом друза своей стихии, и алтарь с Узловым камнем, над которым висит узел силы.
 * План: вход к −z, y 0 — земля.
 */
public final class CirclePlan {
    private CirclePlan() {}

    public static final int HALF = 14, TOP = 10, BELOW = 6;
    /** Камней в кольце, его радиус и радиус внутреннего круга. */
    public static final int STONES = 10, INNER = 6;
    private static final double RING = 8.4, HEART = 4.6;

    public static void build(Kit k) {
        ground(k);
        ring(k);
        inner(k);
        altar(k);
        approach(k);
    }

    /** Дикий камень: у земли мох, выше — андезит и туф. */
    private static BlockState rock(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z), moss = 0.42 - y * 0.06;
        return d(n < moss ? Blocks.MOSSY_COBBLESTONE : n < 0.62 ? Blocks.STONE : n < 0.84 ? Blocks.ANDESITE : Blocks.TUFF);
    }

    private static void ground(Kit k) {
        for (int x = -HALF; x <= HALF; x++)
            for (int z = -HALF; z <= HALF; z++) {
                double q = dist(x, z), n = k.noise(x, 0, z), edge = q + n * 0.7;
                if (edge > 13.4) continue;
                boolean gap = Math.abs(x) <= 1;
                k.clear(x, 1, z, x, TOP, z);
                k.foundation(x, z, BELOW, d(Blocks.DIRT));
                boolean ditch = !gap && q > 10.4 && q <= 11.6, bank = !gap && q > 11.6 && edge <= 12.9;
                if (ditch) {
                    k.set(x, 0, z, AIR);
                    k.set(x, -1, z, n < 0.5 ? Blocks.COARSE_DIRT : n < 0.7 ? Blocks.ROOTED_DIRT : Blocks.GRASS_BLOCK);
                    continue;
                }
                boolean trod = gap && z < -2 || Math.abs(q - 6.4) < 0.7 && n < 0.7;
                k.set(x, 0, z, trod ? d(n < 0.25 ? Blocks.MOSSY_COBBLESTONE : n < 0.4 ? Blocks.GRAVEL : Blocks.DIRT_PATH) : d(n > 0.94 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK));
                if (bank) {
                    k.set(x, 0, z, Blocks.DIRT);
                    k.set(x, 1, z, Blocks.GRASS_BLOCK);
                }
                double g = k.noise(x, 1, z);
                if (trod || q < 3.4 || g > 0.3) continue;
                k.set(x, bank ? 2 : 1, z, g < 0.17 ? Blocks.SHORT_GRASS : g < 0.2 ? Blocks.FERN : g < 0.23 ? Blocks.OXEYE_DAISY : g < 0.26 ? Blocks.AZURE_BLUET : g < 0.28 ? Blocks.ALLIUM : Blocks.CORNFLOWER);
            }
    }

    /** Угол камня: вход оставлен посередине между первым и последним. */
    private static double turn(int i) {
        return Math.toRadians((i + 0.5) * 360.0 / STONES);
    }

    /** 0 — цел, 1 — обломан, 2 — упал. Ворота и пара напротив целы всегда, и ещё по камню с каждого бока: иначе круга не узнать. */
    private static int state(Kit k, int i) {
        if (i == 0 || i == STONES - 1 || i == 4 || i == 5) return 0;
        int side = i < 5 ? 1 : 6;
        if (i == side + (int) (k.noise(side, 41, 7) * 3)) return 0;
        double n = k.noise(i, 40, 7);
        return n < 0.45 ? 0 : n < 0.75 ? 1 : 2;
    }

    private static void ring(Kit k) {
        for (int i = 0; i < STONES; i++) {
            double a = turn(i), sx = Math.sin(a), cz = -Math.cos(a), x = sx * RING, z = cz * RING;
            int st = state(k, i);
            if (st == 2) { // лежит вершиной наружу, рядом — яма от него
                for (int t = -1; t <= 3; t++) for (int w = 0; w <= 1; w++) {
                    int bx = (int) Math.round(x + sx * (t - 2) * 0.95 - cz * w), bz = (int) Math.round(z + cz * (t - 2) * 0.95 + sx * w);
                    k.set(bx, 1, bz, rock(k, bx, 1, bz));
                    if (k.noise(bx, 2, bz) < 0.35) k.set(bx, 2, bz, Blocks.MOSS_CARPET);
                }
                continue;
            }
            int tall = st == 1 ? 2 : 5;
            stone(k, x, z, -cz, sx, 1, tall, st == 1);
        }
        // перекладины: над воротами и там, где целы оба соседа
        for (int i = 0; i < STONES; i++) {
            int j = (i + 1) % STONES;
            if (state(k, i) != 0 || state(k, j) != 0 || i % 2 == 0 && i != 4) continue;
            double x0 = Math.sin(turn(i)) * RING, z0 = -Math.cos(turn(i)) * RING, x1 = Math.sin(turn(j)) * RING, z1 = -Math.cos(turn(j)) * RING;
            double len = dist(x1 - x0, z1 - z0), ux = (x1 - x0) / len, uz = (z1 - z0) / len;
            for (double t = -1.1; t <= len + 1.1; t += 0.4)
                for (double w = -0.5; w <= 0.5; w += 1) {
                    int bx = (int) Math.round(x0 + ux * t - uz * w), bz = (int) Math.round(z0 + uz * t + ux * w);
                    k.set(bx, 6, bz, rock(k, bx, 4, bz));
                    if (k.noise(bx, 7, bz) < 0.3) k.set(bx, 7, bz, Blocks.MOSS_CARPET);
                }
        }
    }

    /** Камень-столб: плита два на полтора блока поперёк (tx, tz), кверху уже; обломанный кончается ступенью. */
    private static void stone(Kit k, double x, double z, double tx, double tz, int from, int top, boolean broken) {
        for (int y = from - 2; y <= top; y++) {
            double wide = y <= 2 ? 1.3 : 1.05;
            for (int bx = (int) Math.floor(x - 2); bx <= x + 2; bx++)
                for (int bz = (int) Math.floor(z - 2); bz <= z + 2; bz++) {
                    double along = (bx - x) * tx + (bz - z) * tz, across = (bx - x) * -tz + (bz - z) * tx;
                    if (Math.abs(along) > wide || Math.abs(across) > 0.72) continue;
                    boolean cap = broken && y == top;
                    if (cap && k.noise(bx, y, bz) < 0.4) continue;
                    k.set(bx, y, bz, cap ? Kit.stairs(k.noise(bx, 9, bz) < 0.5 ? Blocks.ANDESITE_STAIRS : Blocks.MOSSY_COBBLESTONE_STAIRS, inward(bx, bz), false) : rock(k, bx, y, bz));
                }
        }
    }

    /** Шесть светлых камней: на макушке — друза, у каждого камня своя стихия. */
    private static void inner(Kit k) {
        String[] elements = Reg.SHARDITE.keySet().toArray(new String[0]);
        int shift = (int) (k.noise(3, 50, 3) * INNER);
        for (int i = 0; i < INNER; i++) {
            double a = Math.toRadians(i * 360.0 / INNER + 30);
            int x = (int) Math.round(Math.sin(a) * HEART), z = (int) Math.round(-Math.cos(a) * HEART), h = 2 + (i % 2);
            k.set(x, 0, z, Blocks.MOSSY_COBBLESTONE);
            for (int y = 1; y < h; y++) k.set(x, y, z, Reg.MOON_MARBLE_PILLAR.get());
            k.set(x, h, z, Reg.CHISELED_MOON_MARBLE.get());
            Block shard = Reg.SHARDITE.get(elements[(i + shift) % elements.length]).get();
            k.set(x, h + 1, z, shard.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP));
        }
    }

    private static void altar(Kit k) {
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++) {
                int m = Math.max(Math.abs(x), Math.abs(z));
                k.set(x, 0, z, d(k.noise(x, 0, z) < 0.4 ? Blocks.MOSSY_STONE_BRICKS : Blocks.STONE_BRICKS));
                if (m == 2 && Math.abs(x) != Math.abs(z)) k.set(x, 1, z, Kit.stairs(k.noise(x, 1, z) < 0.4 ? Blocks.MOSSY_STONE_BRICK_STAIRS : Blocks.STONE_BRICK_STAIRS, inward(x, z), false));
                else if (m < 2) k.set(x, 1, z, Reg.MOON_MARBLE_BRICKS.get());
            }
        k.set(0, 1, 0, Reg.NODE_STONE.get());
        for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) k.set(sx, 2, sz, wax(sx == sz ? Blocks.WHITE_CANDLE : Blocks.CANDLE, 2 + (sx + sz + 2) / 2));
    }

    /** Дорога к входу и одинокий камень перед ним, как палец. */
    private static void approach(Kit k) {
        for (int s : new int[]{-1, 1}) {
            stone(k, s * 2.6, -12.6, 1, 0, 1, s < 0 ? 3 : 1, s > 0);
            onGround(k, s * 3, -10, wax(Blocks.CANDLE, s < 0 ? 3 : 1));
        }
    }
}
