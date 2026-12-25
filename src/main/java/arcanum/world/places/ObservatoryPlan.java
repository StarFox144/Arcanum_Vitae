package arcanum.world.places;

import arcanum.core.Reg;
import arcanum.decor.SeatBlock;
import arcanum.underside.build.Kit;
import arcanum.world.PlacesOfPower;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

import static arcanum.world.places.Site.*;

/**
 * Затонувшая обсерватория (п. 4.141): круглая башня из призмарина на дне. Нижний зал затоплен, а наверху под медно-стеклянным
 * куполом остался воздух: по лестнице сквозь пол можно вынырнуть в сухой кабинет с большим телескопом и звёздными картами.
 * План: вход к −z, y 0 — дно, пол кабинета — y 6.
 */
public final class ObservatoryPlan {
    private ObservatoryPlan() {}

    public static final int HALF = 11, TOP = 18, BELOW = 6;
    /** Пол сухого кабинета; ниже — вода. */
    public static final int DRY = 6;
    /** Меньше воды над дном — не строим: купол торчал бы над морем. */
    public static final int DEPTH = 14;
    private static final double OUT = 7.5, IN = 6.4;
    private static final int SPRING = 9;
    private static final double RISE = 7;
    private static final ResourceKey<LootTable> LOOT = PlacesOfPower.Kind.OBSERVATORY.loot();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();

    public static void build(Kit k, RandomSource loot) {
        base(k);
        tower(k);
        dome(k);
        flooded(k);
        study(k, loot);
        telescope(k);
        wreck(k);
    }

    private static BlockState brick(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z), age = 0.45 - y * 0.03;
        return d(n < age ? Blocks.PRISMARINE : n > 0.93 ? Blocks.DARK_PRISMARINE : Blocks.PRISMARINE_BRICKS);
    }

    private static double angle(int x, int z) {
        double a = Math.toDegrees(Math.atan2(x, -z));
        return a < 0 ? a + 360 : a;
    }

    /** Отступ от ближайшей из восьми осей, в блоках по дуге; shift — сдвиг осей в градусах. */
    private static double arc(int x, int z, double shift) {
        double a = angle(x, z) - shift;
        return Math.abs(Math.toRadians(a - Math.round(a / 45) * 45) * dist(x, z));
    }

    /** Ступенчатое основание; вода внутри и над ним — на месте склона дна. */
    private static void base(Kit k) {
        for (int x = -10; x <= 10; x++)
            for (int z = -10; z <= 10; z++) {
                double q = dist(x, z);
                if (q > 10.2) continue;
                k.foundation(x, z, BELOW, d(Blocks.PRISMARINE));
                k.set(x, 0, z, brick(k, x, 0, z));
                for (int y = 1; y <= 5; y++) if (k.inside(x, y, z) && !k.get(x, y, z).is(Blocks.WATER)) k.set(x, y, z, WATER);
                if (q > OUT && q <= 8.7 && !(Math.abs(x) <= 1 && z < 0)) k.set(x, 1, z, wet(Kit.stairs(Blocks.PRISMARINE_BRICK_STAIRS, inward(x, z), false)));
            }
    }

    private static void tower(Kit k) {
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++) {
                double q = dist(x, z);
                if (q > 8.6) continue;
                double pier = arc(x, z, 22.5), bay = arc(x, z, 0);
                int side = (int) (Math.round(angle(x, z) / 45) % 8);
                for (int y = 1; y <= SPRING; y++) {
                    if (q <= IN) {
                        if (y == DRY) k.set(x, y, z, q > 5.4 ? d(Blocks.DARK_PRISMARINE) : k.noise(x, y, z) < 0.12 ? d(Blocks.PRISMARINE_BRICKS) : d(Blocks.DARK_PRISMARINE));
                        else if (y > DRY) k.set(x, y, z, AIR);
                        continue;
                    }
                    if (q > OUT) { // карниз под куполом и пояс у пола кабинета
                        if (y == SPRING || y == DRY) {
                            BlockState s = Kit.stairs(y == SPRING ? Blocks.WAXED_OXIDIZED_CUT_COPPER_STAIRS : Blocks.DARK_PRISMARINE_STAIRS, inward(x, z), true);
                            if (k.inside(x, y, z)) k.set(x, y, z, k.get(x, y, z).is(Blocks.WATER) ? wet(s) : s);
                        }
                        continue;
                    }
                    if (side == 0 && Math.abs(x) <= 1 && y <= 4) continue; // вход: здесь стоит вода
                    if (y >= 2 && y <= 4 && side % 2 == 1 && bay < (y == 4 ? 0.6 : 1.1)) continue; // проёмы нижнего зала давно без стёкол
                    boolean window = y > DRY && y < SPRING && bay < 1.4;
                    k.set(x, y, z, window ? d(Blocks.LIGHT_BLUE_STAINED_GLASS) : y == SPRING || y == DRY ? d(Blocks.WAXED_OXIDIZED_CUT_COPPER) : pier < 0.8 ? d(Blocks.DARK_PRISMARINE) : brick(k, x, y, z));
                }
            }
        for (int s : new int[]{-1, 1}) k.set(s, 4, -7, wet(Kit.stairs(Blocks.PRISMARINE_BRICK_STAIRS, s < 0 ? Direction.WEST : Direction.EAST, true)));
    }

    private static double shell(double q, double up, double r, double h) {
        return (q / r) * (q / r) + (up / h) * (up / h);
    }

    /** Купол: медные рёбра и пояса, между ними стекло. Щелей нет — внутри сухо. */
    private static void dome(Kit k) {
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++)
                for (int y = SPRING + 1; y <= SPRING + (int) RISE + 1; y++) {
                    double q = dist(x, z), up = y - SPRING;
                    if (shell(q, up, IN, RISE - 1) <= 1) k.set(x, y, z, AIR);
                    else if (shell(q, up, OUT, RISE) <= 1) {
                        boolean rib = arc(x, z, 22.5) < 0.62 || q < 1.6;
                        k.set(x, y, z, rib ? k.noise(x, y, z) < 0.3 ? Blocks.WAXED_WEATHERED_CUT_COPPER : Blocks.WAXED_OXIDIZED_CUT_COPPER : k.noise(x, y, z) < 0.1 ? Blocks.LIGHT_BLUE_STAINED_GLASS : Blocks.GLASS);
                    }
                }
        k.set(0, SPRING + 8, 0, wetIfWater(k, 0, SPRING + 8, 0, Blocks.LIGHTNING_ROD.defaultBlockState()));
    }

    private static BlockState wetIfWater(Kit k, int x, int y, int z, BlockState s) {
        return k.inside(x, y, z) && k.get(x, y, z).is(Blocks.WATER) ? wet(s) : s;
    }

    /** Нижний зал: столбы, лестница наверх, на полу — созвездие из морских фонарей. */
    private static void flooded(Kit k) {
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(30 + 60 * i);
            int x = (int) Math.round(Math.sin(a) * 4.6), z = (int) Math.round(-Math.cos(a) * 4.6);
            for (int y = 1; y < DRY; y++) k.set(x, y, z, y == 1 || y == DRY - 1 ? d(Blocks.CHISELED_STONE_BRICKS) : d(Blocks.DARK_PRISMARINE));
        }
        // ковш: семь звёзд, соединять их предстоит самому
        for (int[] s : new int[][]{{-4, 1}, {-2, 0}, {-1, 1}, {1, 1}, {1, 3}, {3, 3}, {4, 1}}) k.set(s[0], 0, s[1] - 1, Blocks.SEA_LANTERN);
        for (int y = 1; y <= DRY; y++) {
            BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST);
            k.set(5, y, 0, y < DRY ? d(Blocks.PRISMARINE_BRICKS) : d(Blocks.DARK_PRISMARINE));
            k.set(4, y, 0, y < DRY ? wet(ladder) : ladder);
        }
        k.set(-5, 1, 1, Blocks.BARREL);
        k.set(-5, 1, 2, Blocks.CHISELED_BOOKSHELF);
        k.set(-3, 1, 4, Blocks.MOSSY_COBBLESTONE);
        k.set(2, 1, 5, wet(Kit.stairs(Blocks.DARK_PRISMARINE_STAIRS, Direction.EAST, false)));
        for (int[] g : new int[][]{{-2, -4}, {3, -3}, {-3, 2}, {2, 4}, {0, -5}, {-4, -2}}) if (k.noise(g[0], 1, g[1]) < 0.8) k.set(g[0], 1, g[1], Blocks.SEAGRASS);
    }

    /** Сухой кабинет: карты, книги, армиллярная сфера и кресло у окуляра. */
    private static void study(Kit k, RandomSource loot) {
        int f = DRY + 1;
        rug(k, -1, 2, 1, 4, f, DyeColor.BLUE);
        k.set(0, f, 5, Kit.facing(Reg.MAGE_ARMCHAIR.get(), Direction.NORTH).setValue(SeatBlock.COLOR, DyeColor.BLUE));
        k.chest(-5, f, 1, Direction.EAST, LOOT, loot);
        k.set(-5, f, 2, Blocks.BOOKSHELF);
        k.set(-5, f + 1, 2, Reg.VEILWOOD_BOOKSHELF.get());
        k.set(-5, f, -1, Blocks.CARTOGRAPHY_TABLE);
        k.set(-5, f, 0, Blocks.BOOKSHELF);
        k.set(-5, f + 1, 0, wax(Blocks.CANDLE, 3));
        k.set(-3, f, -4, Blocks.POLISHED_DEEPSLATE);
        k.set(-3, f + 1, -4, Reg.ARMILLARY_SPHERE.get());
        k.set(3, f, -4, Kit.facing(Blocks.LECTERN, Direction.SOUTH));
        k.set(4, f, -3, Blocks.BOOKSHELF);
        k.set(4, f, 3, Blocks.BOOKSHELF);
        k.set(4, f + 1, 3, Blocks.CHISELED_BOOKSHELF);
        k.set(3, f, 4, Blocks.BOOKSHELF);
        k.set(3, f + 1, 4, Blocks.POTTED_BLUE_ORCHID);
        k.set(-3, f, 4, Blocks.DECORATED_POT);
        for (int[] c : new int[][]{{-3, 3, 3}, {3, 2, 3}, {3, 3, -3}, {-4, 2, -2}}) k.set(c[0], f + c[1], c[2], candles(3 + (c[1] & 1)));
    }

    /** Большой телескоп: медная труба под 45° — грани сглажены ступенями — смотрит сквозь купол, стык с ним глухой. */
    private static void telescope(Kit k) {
        int y0 = DRY + 3, z0 = 3;
        for (int x = -1; x <= 1; x++)
            for (int y = DRY + 1; y <= TOP; y++)
                for (int z = -7; z <= 5; z++) {
                    int side = y - y0 + z - z0; // отступ от оси трубы: больше нуля — верхняя грань
                    double along = (y - y0 - z + z0) / 2.0;
                    int half = along < 4.5 ? 1 : 2; // к объективу труба шире
                    if (along < 0 || along > 7.5 || Math.abs(side) > half || x != 0 && along < 1.5) continue;
                    boolean band = along < 0.6 || along >= 1.5 && along < 2.1 || along >= 4.5 && along < 5.1 || along > 6.9;
                    BlockState s;
                    if (along > 6.9 && Math.abs(side) < 2 && x == 0) s = d(Blocks.LIGHT_BLUE_STAINED_GLASS);
                    else if (Math.abs(side) < half || y > SPRING && shell(dist(x, z), y - SPRING, IN, RISE - 1) > 1 && shell(dist(x, z), y - SPRING, OUT, RISE) <= 1) // в толще купола — цельный блок: ступень пустила бы воду
                        s = d(band ? Blocks.WAXED_WEATHERED_CUT_COPPER : Blocks.WAXED_CUT_COPPER);
                    else {
                        s = Kit.stairs(band ? Blocks.WAXED_WEATHERED_CUT_COPPER_STAIRS : Blocks.WAXED_CUT_COPPER_STAIRS, side > 0 ? Direction.NORTH : Direction.SOUTH, side < 0);
                        s = wetIfWater(k, x, y, z, s);
                    }
                    k.set(x, y, z, s);
                }
        for (int y = 3; y <= 4; y++) k.set(0, DRY + y, 0, Blocks.POLISHED_DEEPSLATE_WALL);
        // станина: каменная тумба и две медные щеки
        k.set(0, DRY + 1, 0, Blocks.POLISHED_DEEPSLATE);
        k.set(0, DRY + 2, 0, Blocks.CHISELED_DEEPSLATE);
        for (int s : new int[]{-1, 1}) {
            k.set(s, DRY + 1, 0, Kit.stairs(Blocks.POLISHED_DEEPSLATE_STAIRS, s < 0 ? Direction.EAST : Direction.WEST, false));
        }
    }

    /** Снаружи: обломки колоннады, кораллы и трава. */
    private static void wreck(Kit k) {
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(22.5 + 45 * i);
            int x = (int) Math.round(Math.sin(a) * 9.4), z = (int) Math.round(-Math.cos(a) * 9.4), h = 1 + (int) (k.noise(i, 60, 1) * 5);
            for (int y = 1; y <= h; y++) k.set(x, y, z, y == 1 ? d(Blocks.CHISELED_STONE_BRICKS) : brick(k, x, 1, z));
            if (h < 4) k.set(x, h + 1, z, wet(Kit.slab(Blocks.PRISMARINE_BRICK_SLAB, false)));
            else k.set(x, h + 1, z, Blocks.SEA_LANTERN);
        }
        Block[] coral = {Blocks.BRAIN_CORAL_BLOCK, Blocks.TUBE_CORAL_BLOCK, Blocks.HORN_CORAL_BLOCK};
        for (int i = 0; i < 14; i++) {
            double a = Math.toRadians(i * 25.7 + 8), r = 8.9 + k.noise(i, 61, 2) * 1.1;
            int x = (int) Math.round(Math.sin(a) * r), z = (int) Math.round(-Math.cos(a) * r);
            if (Math.abs(x) <= 2 && z < 0 || !k.inside(x, 1, z) || !k.get(x, 1, z).is(Blocks.WATER)) continue;
            double n = k.noise(x, 1, z);
            k.set(x, 1, z, n < 0.25 ? d(coral[i % 3]) : n < 0.75 ? d(Blocks.SEAGRASS) : wet(Kit.slab(Blocks.PRISMARINE_SLAB, false)));
        }
    }
}
