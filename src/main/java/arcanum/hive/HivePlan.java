package arcanum.hive;

import arcanum.ArcanumMod;
import arcanum.boss.logic.HiveShape;
import arcanum.boss.logic.HiveShape.Part;
import arcanum.core.Reg;
import arcanum.underside.build.Kit;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Великий улей (п. 4.125): плетёный восковой купол, который обняли корни медового дерева. Внутри арена: пол из больших
 * шестиугольников (те же, что загораются в «Танце сот»), шесть янтарных столбов, четыре дымаря, в середине — Королевская сота.
 * По бокам две кладовые. Вход — к −z.
 */
public final class HivePlan {
    private HivePlan() {}

    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl("chests/great_hive"));

    public static void build(Kit k, RandomSource random) {
        ground(k);
        shell(k);
        rooms(k);
        gate(k);
        floor(k);
        pillars(k);
        drips(k);
        roots(k);
        k.set(0, -1, 0, Reg.ROYAL_CELL.get());
        for (int i = 0; i < HiveShape.CENSERS; i++) {
            int[] c = HiveShape.censer(i);
            k.set(c[0], 0, c[1], Reg.HIVE_CENSER.get());
        }
        chests(k, random);
    }

    private static BlockState wax(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z);
        // витки: впадина темнее и сотовая, выступ гладкий
        boolean groove = Math.floorMod(y, 3) == 2;
        if (groove) return n < 0.55 ? Reg.HONEYCOMB_TILES.get().defaultBlockState() : Blocks.HONEYCOMB_BLOCK.defaultBlockState();
        return n < 0.07 ? Blocks.HONEYCOMB_BLOCK.defaultBlockState() : Reg.HIVE_WAX.get().defaultBlockState();
    }

    /** Земля: фундамент под куполом и утоптанная глина вокруг, чтобы деревья не проросли сквозь стены. */
    private static void ground(Kit k) {
        BlockState mud = Blocks.PACKED_MUD.defaultBlockState();
        int h = HiveShape.HALF;
        for (int x = -h; x <= h; x++)
            for (int z = -h; z <= h; z++) {
                double d = Math.hypot(x, z);
                if (d > h) continue;
                if (d <= HiveShape.OUTER + 0.8) {
                    k.foundation(x, z, HiveShape.BELOW, mud);
                    k.set(x, -1, z, mud);
                    continue;
                }
                if (d > h - 1.5 + k.noise(x, 0, z) * 1.5) continue;
                double n = k.noise(x, 1, z);
                k.foundation(x, z, 3, mud);
                k.set(x, -1, z, n < 0.2 ? Blocks.HONEYCOMB_BLOCK.defaultBlockState() : n < 0.32 ? Reg.HIVE_WAX.get().defaultBlockState() : mud);
                k.clear(x, 0, z, x, 6, z);
            }
    }

    private static void shell(Kit k) {
        int h = (int) Math.ceil(HiveShape.OUTER) + 1;
        BlockState air = Blocks.AIR.defaultBlockState(), amber = Reg.AMBER_BLOCK.get().defaultBlockState(), tiles = Reg.HONEYCOMB_TILES.get().defaultBlockState();
        for (int y = 0; y <= HiveShape.TOP; y++)
            for (int x = -h; x <= h; x++)
                for (int z = -h; z <= h; z++) {
                    Part p = HiveShape.part(x, y, z);
                    if (p == Part.OUT) continue;
                    if (p == Part.IN || y >= HiveShape.TOP - 5 && Math.hypot(x, z) <= HiveShape.EYE) {
                        k.set(x, y, z, air);
                        continue;
                    }
                    int w = y >= 3 ? HiveShape.window(x, y, z) : 0;
                    k.set(x, y, z, w == 2 ? amber : w == 1 ? tiles : wax(k, x, y, z));
                }
        // венец ока: светлые соты и янтарь
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++) {
                double d = Math.hypot(x, z);
                if (d <= HiveShape.EYE || d > HiveShape.EYE + 1.6) continue;
                int y = HiveShape.TOP;
                while (y > 10 && HiveShape.part(x, y, z) != Part.WALL) y--;
                k.set(x, y + 1, z, k.noise(x, y, z) < 0.35 ? Reg.HONEYCOMB_LAMP.get().defaultBlockState() : Reg.HIVE_WAX.get().defaultBlockState());
            }
    }

    /** Две кладовые: малые купола, вросшие в стену, с проходом в арену. */
    private static void rooms(Kit k) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (double a : HiveShape.ROOMS) {
            double cx = Math.sin(a) * HiveShape.ROOM_AT, cz = -Math.cos(a) * HiveShape.ROOM_AT, r = HiveShape.ROOM_R;
            int x0 = (int) Math.floor(cx - r - 1), x1 = (int) Math.ceil(cx + r + 1), z0 = (int) Math.floor(cz - r - 1), z1 = (int) Math.ceil(cz + r + 1);
            for (int x = x0; x <= x1; x++)
                for (int z = z0; z <= z1; z++)
                    for (int y = 0; y <= 6; y++) {
                        if (Math.hypot(x, z) <= HiveShape.inner(y)) continue;
                        double out = Math.sqrt(sq(x - cx) + sq(z - cz) + sq(y * 0.86)), in = Math.sqrt(sq(x - cx) + sq(z - cz) + sq(y * 1.02));
                        // коридор от кладовой к арене
                        double u = x * Math.sin(a) - z * Math.cos(a), v = Math.abs(x * Math.cos(a) + z * Math.sin(a));
                        boolean path = u > 0 && u < HiveShape.ROOM_AT && v <= 1.6 && y <= (v <= 0.8 ? 3 : 2);
                        if (in <= r - 1.3 || path) k.set(x, y, z, air);
                        else if (out <= r && Math.hypot(x, z) > HiveShape.outer(y)) k.set(x, y, z, wax(k, x, y, z));
                    }
            for (int x = x0; x <= x1; x++)
                for (int z = z0; z <= z1; z++)
                    if (Math.hypot(x - cx, z - cz) <= r) {
                        k.foundation(x, z, HiveShape.BELOW, Blocks.PACKED_MUD.defaultBlockState());
                        k.set(x, -1, z, Reg.HONEYCOMB_TILES.get());
                    }
            int lx = (int) Math.round(cx), lz = (int) Math.round(cz);
            k.set(lx, 4, lz, Reg.HONEYCOMB_LAMP.get());
        }
    }

    private static double sq(double v) {
        return v * v;
    }

    /** Арка входа с восковыми губами и светом по бокам. */
    private static void gate(Kit k) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int z = -HiveShape.HALF + 2; z <= -12; z++)
            for (int x = -HiveShape.GATE_HALF - 1; x <= HiveShape.GATE_HALF + 1; x++)
                for (int y = 0; y <= HiveShape.GATE_TOP + 1; y++) {
                    boolean open = HiveShape.gate(x, y, z), rim = !open && (HiveShape.gate(x - 1, y, z) || HiveShape.gate(x + 1, y, z) || HiveShape.gate(x, y - 1, z) && y > 0);
                    double d = Math.hypot(x, z);
                    if (open) k.set(x, y, z, air);
                    else if (rim && d > HiveShape.inner(y) && d <= HiveShape.OUTER + 1.9) k.set(x, y, z, y >= 5 && x == 0 ? Reg.HONEYCOMB_LAMP.get() : Reg.HONEYCOMB_TILES.get());
                }
        for (int z = -HiveShape.HALF + 2; z <= -15; z++)
            for (int x = -2; x <= 2; x++) k.set(x, -1, z, k.noise(x, 2, z) < 0.5 ? Reg.HONEYCOMB_TILES.get() : Reg.HIVE_WAX.get());
        for (int s = -1; s <= 1; s += 2) {
            k.set(s * 5, 0, -20, Reg.HIVE_WAX.get());
            k.set(s * 5, 1, -20, Reg.HONEYCOMB_LAMP.get());
        }
    }

    /** Пол арены: три «краски» шестиугольников — по ним видно, какая ячейка сейчас ударит. */
    private static void floor(Kit k) {
        BlockState[] tint = {Reg.HIVE_WAX.get().defaultBlockState(), Blocks.HONEYCOMB_BLOCK.defaultBlockState(), Reg.HONEYCOMB_TILES.get().defaultBlockState()};
        int r = (int) Math.ceil(HiveShape.OUTER);
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++)
                if (Math.hypot(x, z) <= HiveShape.inner(0) + 0.5) k.set(x, -1, z, tint[HiveShape.floor(x, z)]);
    }

    /** Янтарные столбы: круглые, внизу и вверху расходятся воском, внутри свет. */
    private static void pillars(Kit k) {
        for (int i = 0; i < HiveShape.PILLARS; i++) {
            int[] c = HiveShape.pillar(i);
            int top = 0;
            while (top < HiveShape.TOP && Math.hypot(c[0], c[1]) + 1 <= HiveShape.inner(top)) top++;
            for (int y = 0; y <= top + 1; y++) {
                boolean flare = y == 0 || y >= top - 1;
                double r = flare ? 1.9 : 1.2;
                for (int x = -2; x <= 2; x++)
                    for (int z = -2; z <= 2; z++) {
                        if (Math.hypot(x, z) > r || HiveShape.part(c[0] + x, y, c[1] + z) != Part.IN) continue;
                        boolean core = x == 0 && z == 0;
                        BlockState s = core ? Reg.HONEYCOMB_LAMP.get().defaultBlockState()
                                : flare || k.noise(c[0] + x, y, c[1] + z) < 0.16 ? Reg.HIVE_WAX.get().defaultBlockState() : Reg.AMBER_BLOCK.get().defaultBlockState();
                        k.set(c[0] + x, y, c[1] + z, s);
                    }
            }
        }
    }

    /** Со свода свисают соты и мёд; над серединой чисто — там око и Королева. */
    private static void drips(Kit k) {
        int r = (int) Math.ceil(HiveShape.OUTER);
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++) {
                double d = Math.hypot(x, z);
                if (d < 5.5 || d > 14.5 || k.noise(x, 40, z) > 0.055) continue;
                int y = HiveShape.TOP;
                while (y > 6 && HiveShape.part(x, y, z) != Part.IN) y--;
                if (y < 11) continue;
                int len = 1 + (int) (k.noise(x, 41, z) * 4);
                for (int i = 0; i < len; i++) k.set(x, y - i, z, i == 0 || k.noise(x, 42 + i, z) < 0.5 ? Blocks.HONEYCOMB_BLOCK : Blocks.HONEY_BLOCK);
                k.set(x, y - len, z, Reg.AMBER_CLUSTER.get().defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.DOWN));
            }
    }

    /** Корни медового дерева по куполу: толстые у земли, наверху — пучки листвы. */
    private static void roots(Kit k) {
        BlockState log = Reg.HONEYWOOD_LOG.get().defaultBlockState();
        BlockState leaves = Reg.HONEY_LEAVES.get().defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int i = 0; i < HiveShape.ROOTS.length; i++) {
            double top = HiveShape.ROOTS[i][3];
            for (double y = -2; y <= top; y += 0.5) {
                double a = HiveShape.root(i, y), g = HiveShape.girth(i, y), d = HiveShape.outer(Math.max(0, y)) + g * 0.35 + (y < 1 ? (1 - y) * 0.7 : 0);
                double cx = Math.sin(a) * d, cz = -Math.cos(a) * d;
                int n = (int) Math.ceil(g);
                for (int x = (int) Math.floor(cx) - n; x <= Math.ceil(cx) + n; x++)
                    for (int z = (int) Math.floor(cz) - n; z <= Math.ceil(cz) + n; z++) {
                        if (Math.hypot(x - cx, z - cz) > g || Math.hypot(x, z) <= HiveShape.inner(Math.max(0, y)) + 1 || Math.hypot(x, z) > HiveShape.HALF - 0.5) continue;
                        k.set(x, (int) Math.floor(y), z, y > top * 0.75 ? log.setValue(RotatedPillarBlock.AXIS, Math.abs(cx) > Math.abs(cz) ? Direction.Axis.X : Direction.Axis.Z) : log);
                    }
            }
            double a = HiveShape.root(i, top), d = HiveShape.outer(top) + 0.5;
            int cx = (int) Math.round(Math.sin(a) * d), cz = (int) Math.round(-Math.cos(a) * d), cy = (int) top;
            for (int x = -3; x <= 3; x++)
                for (int z = -3; z <= 3; z++)
                    for (int y = -1; y <= 2; y++) {
                        int px = cx + x, py = cy + y, pz = cz + z;
                        if (Math.sqrt(x * x + z * z + y * y * 2.2) > 2.5 + k.noise(px, py, pz) * 0.9 || HiveShape.part(px, py, pz) != Part.OUT) continue;
                        if (Math.hypot(px, pz) <= HiveShape.EYE + 2) continue;
                        k.set(px, py, pz, leaves);
                    }
        }
        // пара диких гнёзд на корнях у входа
        k.set(6, 2, -20, Blocks.BEE_NEST.defaultBlockState().setValue(BeehiveBlock.FACING, Direction.NORTH).setValue(BeehiveBlock.HONEY_LEVEL, 5));
        k.set(6, 1, -20, Reg.HONEYWOOD_LOG.get());
        k.set(6, 0, -20, Reg.HONEYWOOD_LOG.get());
    }

    private static void chests(Kit k, RandomSource random) {
        for (double a : HiveShape.ROOMS) {
            int x = (int) Math.round(Math.sin(a) * (HiveShape.ROOM_AT + 2)), z = (int) Math.round(-Math.cos(a) * (HiveShape.ROOM_AT + 2));
            k.chest(x, 0, z, Math.abs(x) > Math.abs(z) ? x > 0 ? Direction.WEST : Direction.EAST : z > 0 ? Direction.NORTH : Direction.SOUTH, LOOT, random);
            Block[] stock = {Blocks.HONEYCOMB_BLOCK, Blocks.HONEY_BLOCK, Reg.HIVE_WAX.get()};
            for (int i = 0; i < 3; i++) {
                double b = a + (i == 1 ? 0.17 : -0.17) * (i == 2 ? 0.9 : 1), d = HiveShape.ROOM_AT + (i == 2 ? -0.2 : 1.2);
                int sx = (int) Math.round(Math.sin(b) * d), sz = (int) Math.round(-Math.cos(b) * d);
                if (sx != x || sz != z) k.set(sx, 0, sz, stock[i]);
            }
        }
    }
}
