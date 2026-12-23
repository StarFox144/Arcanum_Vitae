package arcanum.underside.build;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.underside.logic.BuildMath;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Планы построек Изнанки (п. 4.100). Координаты плана: середина пола — (0, 0, 0), фасад смотрит на −z (север),
 * y 0 — пол. Решения плана — из plan (своё зерно постройки), добыча сундуков — из loot (зерно чанка).
 */
public final class Builds {
    private Builds() {}

    public static final ResourceKey<LootTable> HOUSE_LOOT = loot("underside_house"), TOWER_LOOT = loot("underside_tower"),
            CASTLE_LOOT = loot("underside_castle"), RUINS_LOOT = loot("underside_ruins");

    private static ResourceKey<LootTable> loot(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl("chests/" + name));
    }

    private static BlockState log(Block b, Direction.Axis axis) {
        BlockState s = b.defaultBlockState();
        return s.hasProperty(RotatedPillarBlock.AXIS) ? s.setValue(RotatedPillarBlock.AXIS, axis) : s;
    }

    private static BlockState d(Block b) {
        return b.defaultBlockState();
    }

    // ---------- Дом ----------

    /** Полудлина дома по z: 4 или 5 (длинный дом). */
    public static int houseHalf(int variant) {
        return (variant & 1) != 0 ? 5 : 4;
    }

    /**
     * Дом хутора: каменный цоколь, стены верхнего материала в каркасе с балкой поверху, двускатная кровля с коньком,
     * фронтоны с круглым окошком, труба с дымком над очагом; внутри — стол со стульями, полки, сундук, бочка,
     * лампа под потолком; у крыльца — фонари на столбиках и цветники под окнами.
     */
    public static void house(Kit k, Palette p, RandomSource plan, RandomSource loot, int variant) {
        int hz = houseHalf(variant);
        boolean chimney = (variant & 2) == 0;
        BlockState masonry = d(p.masonry.get()), upper = d(p.upper.get()), planks = d(p.planks.get());
        k.clear(-6, 1, -hz - 3, 6, 14, hz + 2);
        k.plinth(-4, -hz - 2, 4, hz + 1, 10, d(p.base.get()));
        // двор: почва, дорожка к двери
        for (int x = -4; x <= 4; x++) for (int z = -hz - 2; z <= hz + 1; z++) k.set(x, 0, z, d(p.soil.get()));
        k.set(0, 0, -hz - 1, d(p.floor.get()));
        k.set(0, 0, -hz - 2, d(p.floor.get()));
        // пол и стены
        k.fill(-3, 0, -hz, 3, 0, hz, masonry);
        k.fill(-2, 0, -hz + 1, 2, 0, hz - 1, planks);
        for (int y = 1; y <= 4; y++)
            for (int x = -3; x <= 3; x++)
                for (int z = -hz; z <= hz; z++) {
                    boolean sideX = Math.abs(x) == 3, sideZ = Math.abs(z) == hz;
                    if (!sideX && !sideZ) {
                        k.set(x, y, z, Blocks.AIR.defaultBlockState());
                        continue;
                    }
                    boolean corner = sideX && sideZ, post = sideX && z == 0 || sideZ && Math.abs(x) == 3;
                    BlockState s;
                    if (corner || post) s = log(p.frame.get(), Direction.Axis.Y);
                    else if (y == 1) s = masonry;
                    else if (y == 4) s = log(p.frame.get(), sideX ? Direction.Axis.Z : Direction.Axis.X); // балка
                    else s = upper;
                    k.set(x, y, z, s);
                }
        // окна: по два на боках, у двери и над ней
        for (int sx : new int[]{-3, 3})
            for (int z : hz == 5 ? new int[]{-3, 3} : new int[]{-2, 2})
                for (int y = 2; y <= 3; y++) k.set(sx, y, z, d(p.window.get()));
        for (int x : new int[]{-2, 2}) for (int y = 2; y <= 3; y++) k.set(x, y, -hz, d(p.window.get()));
        for (int y = 2; y <= 3; y++) k.set(0, y, hz, d(p.window.get()));
        k.door(0, 1, -hz, p.door.get(), Direction.SOUTH);
        k.set(0, 3, -hz, upper);
        // потолок-чердак и фронтоны
        k.fill(-3, 5, -hz, 3, 5, hz, planks);
        for (int z : new int[]{-hz, hz}) {
            for (int x = -3; x <= 3; x++) k.set(x, 5, z, log(p.frame.get(), Direction.Axis.X));
            for (int y = 6; y <= 7; y++) for (int x = y - 8; x <= 8 - y; x++) k.set(x, y, z, upper); // под скатами
            k.set(0, 6, z, d(p.window.get()));
        }
        // кровля: скаты ступенями к коньку, свес на блок вперёд и назад
        for (int s = 0; s <= 3; s++) {
            int y = 5 + s, x = 4 - s;
            for (int z = -hz - 1; z <= hz + 1; z++) {
                k.set(x, y, z, Kit.stairs(p.roofStairs.get(), Direction.WEST, false));
                k.set(-x, y, z, Kit.stairs(p.roofStairs.get(), Direction.EAST, false));
            }
        }
        for (int z = -hz - 1; z <= hz + 1; z++) {
            k.set(0, 8, z, d(p.roof.get()));
            k.set(0, 9, z, Kit.slab(p.roofSlab.get(), false));
        }
        // свесы карниза: перевёрнутые ступени под крайними
        for (int z = -hz - 1; z <= hz + 1; z += 2 * hz + 2) {
            k.set(3, 5, z, Kit.stairs(p.roofStairs.get(), Direction.WEST, true));
            k.set(-3, 5, z, Kit.stairs(p.roofStairs.get(), Direction.EAST, true));
        }
        // убранство
        int back = hz - 1;
        k.set(-2, 1, back, Blocks.BOOKSHELF);
        k.set(-2, 2, back, Blocks.BOOKSHELF);
        k.set(-1, 1, back, Blocks.CRAFTING_TABLE);
        k.chest(0, 1, back, Direction.NORTH, HOUSE_LOOT, loot);
        k.barrel(1, 1, back, null, loot);
        k.set(2, 1, back, Kit.facing(chimney ? Blocks.FURNACE : Blocks.SMOKER, Direction.NORTH));
        k.set(-2, 1, 0, Kit.slab(p.plankSlab.get(), true)); // стол
        k.set(-2, 2, 0, Reg.POTTED_GLOWCAP.get());
        k.set(-2, 1, -1, Kit.stairs(p.plankStairs.get(), Direction.NORTH, false));
        k.set(-2, 1, 1, Kit.stairs(p.plankStairs.get(), Direction.SOUTH, false));
        k.set(2, 1, -1, Kit.facing(Blocks.LECTERN, Direction.WEST));
        k.set(2, 1, 1, Blocks.CARTOGRAPHY_TABLE);
        for (int z = -hz + 1; z <= back - 1; z++) for (int x = -1; x <= 1; x++) k.set(x, 1, z, d(p.carpet.get()));
        k.set(0, 4, 0, Kit.hanging(p.lantern.get()));
        if (hz == 5) k.set(0, 4, -3, Kit.hanging(p.lantern.get()));
        // труба с дымком над очагом
        if (chimney) {
            for (int y = 2; y <= 10; y++) k.set(2, y, back, masonry);
            k.set(2, 11, back, Kit.fire(p.fire.get()));
        }
        // крыльцо: фонари на столбиках, цветники под окнами
        for (int x : new int[]{-3, 3}) {
            k.set(x, 1, -hz - 1, d(p.fence.get()));
            k.set(x, 2, -hz - 1, d(p.lantern.get()));
        }
        for (int x : new int[]{-2, -1, 1, 2}) k.set(x, 1, -hz - 1, d((x & 1) == 0 ? p.plant.get() : p.plant2.get()));
    }

    // ---------- Круглая башня (сторожевая и угловая в замке) ----------

    /**
     * Круглая башня радиуса r с серединой (cx, cz): стены от y 1 до top−1, полы на floors (с проёмом над винтовой
     * лестницей вокруг столба), окна-бойницы по четырём сторонам, винтовая лестница до последнего пола.
     */
    static void roundTower(Kit k, Palette p, int cx, int cz, double r, int top, int[] floors, boolean door, Direction doorSide) {
        int ri = (int) Math.ceil(r + 0.4);
        BlockState masonry = d(p.masonry.get()), alt = d(p.upper.get());
        for (int x = -ri; x <= ri; x++)
            for (int z = -ri; z <= ri; z++) {
                int cell = BuildMath.towerCell(x, z, r);
                if (cell == 0) continue;
                k.set(cx + x, 0, cz + z, d(p.floor.get()));
                for (int y = 1; y < top; y++) {
                    if (cell == 1) {
                        double n = k.noise(cx + x, y, cz + z);
                        k.set(cx + x, y, cz + z, n < 0.12 ? alt : masonry);
                    } else k.set(cx + x, y, cz + z, Blocks.AIR.defaultBlockState());
                }
                boolean stairwell = Math.abs(x) <= 1 && Math.abs(z) <= 1;
                for (int f : floors) if (cell == 2 && !stairwell) k.set(cx + x, f, cz + z, d(p.planks.get()));
            }
        // пояс вставок над каждым полом
        for (int f : floors)
            for (int x = -ri; x <= ri; x++)
                for (int z = -ri; z <= ri; z++)
                    if (BuildMath.towerCell(x, z, r) == 1 && f < top) k.set(cx + x, f, cz + z, d(p.accent.get()));
        // бойницы
        int rr = (int) Math.round(r);
        for (int y = 3; y < top - 1; y += 5)
            for (int[] w : new int[][]{{rr, 0}, {-rr, 0}, {0, rr}, {0, -rr}}) {
                k.set(cx + w[0], y, cz + w[1], d(p.window.get()));
                k.set(cx + w[0], y + 1, cz + w[1], d(p.window.get()));
            }
        // столб и винтовая лестница до последнего пола
        int last = floors.length == 0 ? top - 1 : floors[floors.length - 1];
        for (int y = 1; y <= last; y++) k.set(cx, y, cz, log(p.frame.get(), Direction.Axis.Y));
        for (int i = 0; i < last; i++) {
            int[] s = BuildMath.spiralStep(i);
            Direction up = s[2] > 0 ? Direction.EAST : s[2] < 0 ? Direction.WEST : s[3] > 0 ? Direction.SOUTH : Direction.NORTH;
            k.set(cx + s[0], 1 + i, cz + s[1], Kit.stairs(p.stoneStairs.get(), up, false));
        }
        if (door) {
            int[] dv = switch (doorSide) {
                case SOUTH -> new int[]{0, rr};
                case EAST -> new int[]{rr, 0};
                case WEST -> new int[]{-rr, 0};
                default -> new int[]{0, -rr};
            };
            k.set(cx + dv[0], 1, cz + dv[1], Blocks.AIR.defaultBlockState());
            k.set(cx + dv[0], 2, cz + dv[1], Blocks.AIR.defaultBlockState());
            k.set(cx + dv[0], 3, cz + dv[1], d(p.accent.get()));
        }
    }

    /** Фонарь на цепи из-под вершины конуса радиуса r, начатого на y0 (конус внутри полый). */
    public static void coneLamp(Kit k, Palette p, int cx, int y0, int cz, double r) {
        int layers = (int) Math.floor(r - 0.6) + 1;
        for (int y = y0; y < y0 + layers; y++) k.set(cx, y, cz, Blocks.CHAIN.defaultBlockState());
        k.set(cx, y0 - 1, cz, Kit.hanging(p.lantern.get()));
    }

    /** Направление к середине круга от клетки (x, z) — куда смотрят ступени конусов и кронштейнов. */
    public static Direction inward(int x, int z) {
        return Math.abs(x) >= Math.abs(z) ? (x > 0 ? Direction.WEST : Direction.EAST) : (z > 0 ? Direction.NORTH : Direction.SOUTH);
    }

    /** Клетки кольца шириной в блок сразу снаружи стены башни радиуса r. */
    public static boolean outerRing(int x, int z, double r) {
        return BuildMath.towerCell(x, z, r + 1) == 1 && BuildMath.towerCell(x, z, r) == 0;
    }

    /** Цоколь-юбка у подножия: блок основания и над ним ступень скатом к стене; перед дверью (−z) — проход. */
    public static void skirt(Kit k, Palette p, int cx, int cz, double r, boolean doorNorth) {
        int ri = (int) Math.ceil(r + 1.4);
        for (int x = -ri; x <= ri; x++)
            for (int z = -ri; z <= ri; z++) {
                if (!outerRing(x, z, r) || doorNorth && Math.abs(x) <= 1 && z < 0) continue;
                k.foundation(cx + x, cz + z, 4, d(p.base.get()));
                k.set(cx + x, 0, cz + z, d(p.base.get()));
                k.set(cx + x, 1, cz + z, Kit.stairs(p.stoneStairs.get(), inward(x, z), false));
            }
    }

    /**
     * Корона башни: на y−2 — кольцо перевёрнутых ступеней-кронштейнов, на y−1 — площадка шире стены на блок,
     * на y — сплошной парапет, на y+1 — зубцы через клетку.
     */
    static void crown(Kit k, Palette p, int cx, int cz, double r, int y) {
        int ri = (int) Math.ceil(r + 1.4);
        for (int x = -ri; x <= ri; x++)
            for (int z = -ri; z <= ri; z++) {
                int cell = BuildMath.towerCell(x, z, r);
                boolean ring = outerRing(x, z, r);
                if (cell == 0 && !ring) continue;
                boolean stairwell = Math.abs(x) <= 1 && Math.abs(z) <= 1 && !(x == 0 && z == 0);
                if (ring) {
                    k.set(cx + x, y - 2, cz + z, Kit.stairs(p.stoneStairs.get(), inward(x, z), true));
                    k.set(cx + x, y - 1, cz + z, d(p.masonry.get()));
                    k.set(cx + x, y, cz + z, d(p.masonry.get()));
                    if (((x + z) & 1) == 0) k.set(cx + x, y + 1, cz + z, d(p.masonry.get()));
                } else if (!stairwell) k.set(cx + x, y - 1, cz + z, cell == 1 ? d(p.accent.get()) : d(p.floor.get()));
            }
    }

    /** Знамёна на четырёх сторонах круглой башни на высоте около y (ниже — если там бойница). */
    static void towerBanners(Kit k, Palette p, int cx, int cz, double r, int y) {
        while ((y - 3) % 5 == 0 || (y - 3) % 5 == 1) y--;
        int rr = (int) Math.round(r) + 1;
        k.banner(cx + rr, y, cz, p.banner.get(), Direction.EAST);
        k.banner(cx - rr, y, cz, p.banner.get(), Direction.WEST);
        k.banner(cx, y, cz + rr, p.banner.get(), Direction.SOUTH);
        k.banner(cx, y, cz - rr, p.banner.get(), Direction.NORTH);
    }

    /** Высота сторожевой башни (пол верхней площадки) — из зерна постройки. */
    public static int towerHeight(long seed) {
        return 16 + RandomSource.create(seed ^ 0x7A11L).nextInt(6);
    }

    /**
     * Сторожевая башня: круглая, 16–21 блок, винтовая лестница вокруг столба, средний этаж с книгами;
     * наверху — смотровая площадка с зубцами и жаровней или комната под конической кровлей со шпилем.
     */
    public static void tower(Kit k, Palette p, RandomSource plan, RandomSource loot, int variant) {
        int h = towerHeight(k.seed);
        boolean cone = (variant & 1) != 0;
        double r = 4;
        int mid = h / 2;
        k.clear(-7, 1, -7, 7, h + 12, 7);
        // подножие и фундамент
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) if (x * x + z * z <= 30) k.set(x, 0, z, d(p.soil.get()));
        k.plinth(-5, -5, 5, 5, 14, d(p.base.get()));
        roundTower(k, p, 0, 0, r, cone ? h + 4 : h, new int[]{mid, h}, true, Direction.NORTH);
        k.door(0, 1, -4, p.door.get(), Direction.SOUTH);
        skirt(k, p, 0, 0, r, true);
        towerBanners(k, p, 0, 0, r, h - 3);
        // низ: склад; середина: книги и пюпитр
        k.chest(-2, 1, 2, Direction.EAST, TOWER_LOOT, loot);
        k.barrel(2, 1, 2, null, loot);
        k.barrel(2, 2, 2, null, loot);
        k.set(-2, 1, -2, Blocks.GRINDSTONE);
        k.set(0, mid - 1, -3, Kit.hanging(p.lantern.get()));
        for (int[] b : new int[][]{{-3, 0}, {3, 0}, {-2, 2}, {2, 2}, {-2, -2}})
            for (int y = mid + 1; y <= mid + 2; y++) k.set(b[0], y, b[1], Blocks.BOOKSHELF);
        k.set(2, mid + 1, -2, Kit.facing(Blocks.LECTERN, Direction.WEST));
        k.set(0, h - 1, 3, Kit.hanging(p.lantern.get()));
        if (cone) {
            // верхняя комната под конусом: окна, сундук, карта
            k.chest(-2, h + 1, 2, Direction.EAST, TOWER_LOOT, loot);
            k.set(2, h + 1, 2, Blocks.CARTOGRAPHY_TABLE);
            k.cone(0, h + 4, 0, r + 1.5, p, true);
            coneLamp(k, p, 0, h + 4, 0, r + 1.5);
        } else {
            crown(k, p, 0, 0, r, h + 1);
            k.set(0, h + 1, 0, Kit.fire(p.fire.get())); // жаровня на столбе
            k.chest(-2, h + 1, 2, Direction.EAST, TOWER_LOOT, loot);
        }
    }

    // ---------- Замок ----------

    public static final int CASTLE_WALL = 14, WALK_Y = 6, KEEP_TOP = 18;

    /**
     * Замок Изнанки: двойная стена 29×29 с ходом поверху и зубцами, четыре угловые башни под шатрами, ворота с
     * аркой между двумя бастионами и знамёнами, лестницы на стену; двор с дорожкой, фонтаном, садами и фонарями;
     * донжон 13×11 в три этажа (зал с троном и столом, библиотека, сокровищница), зубцы на крыше и высокая
     * башня-шпиль над ним.
     */
    public static void castle(Kit k, Palette p, RandomSource plan, RandomSource loot, int variant) {
        int s = CASTLE_WALL;
        BlockState masonry = d(p.masonry.get());
        k.clear(-19, 1, -19, 19, 42, 19);
        k.plinth(-18, -18, 18, 18, 16, d(p.base.get()));
        // двор и основание стен
        for (int x = -18; x <= 18; x++)
            for (int z = -18; z <= 18; z++) {
                boolean in = Math.abs(x) < s - 1 && Math.abs(z) < s - 1;
                k.set(x, 0, z, in ? d(p.soil.get()) : masonry);
            }
        // стены: тело до хода, внешний парапет с зубцами
        for (int x = -s; x <= s; x++)
            for (int z = -s; z <= s; z++) {
                int m = Math.max(Math.abs(x), Math.abs(z));
                if (m < s - 1) continue;
                for (int y = 1; y <= WALK_Y; y++) k.set(x, y, z, k.noise(x, y, z) < 0.1 ? d(p.upper.get()) : masonry);
                if (m == s) {
                    k.set(x, WALK_Y + 1, z, masonry);
                    if (((x + z) & 1) == 0) k.set(x, WALK_Y + 2, z, masonry);
                }
            }
        // угловые башни: этаж у хода по стене, верхний пол, шатёр
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1}) {
                int cx = sx * s, cz = sz * s;
                roundTower(k, p, cx, cz, 4, 15, new int[]{WALK_Y, 12}, false, Direction.NORTH);
                for (int y = WALK_Y + 1; y <= WALK_Y + 2; y++) { // проходы со стены в башню
                    k.set(cx - sx * 4, y, cz, Blocks.AIR.defaultBlockState());
                    k.set(cx - sx * 4, y, cz - sz, Blocks.AIR.defaultBlockState());
                    k.set(cx, y, cz - sz * 4, Blocks.AIR.defaultBlockState());
                    k.set(cx - sx, y, cz - sz * 4, Blocks.AIR.defaultBlockState());
                }
                k.cone(cx, 15, cz, 5.5, p, true);
                coneLamp(k, p, cx, 15, cz, 5.5);
            }
        // ворота: арка в стене, бастионы по бокам, знамёна
        for (int z = -s; z <= -s + 1; z++) {
            for (int x = -1; x <= 1; x++) for (int y = 1; y <= 4; y++) k.set(x, y, z, Blocks.AIR.defaultBlockState());
            k.set(-1, 4, z, Kit.stairs(p.stoneStairs.get(), Direction.WEST, true));
            k.set(1, 4, z, Kit.stairs(p.stoneStairs.get(), Direction.EAST, true));
            k.set(0, 5, z, d(p.accent.get()));
        }
        for (int sx : new int[]{-1, 1}) {
            for (int x = 2; x <= 4; x++)
                for (int z = -s - 2; z <= -s; z++)
                    for (int y = 1; y <= 10; y++) k.set(sx * x, y, z, y == 6 ? d(p.accent.get()) : masonry);
            for (int x = 2; x <= 4; x++) for (int z = -s - 2; z <= -s; z++) if (((x + z) & 1) == 0) k.set(sx * x, 11, z, masonry);
            k.banner(sx * 3, 7, -s - 3, p.banner.get(), Direction.NORTH);
            for (int y = 1; y <= 2; y++) k.set(sx * 2, y, -s - 3, d(p.fence.get())); // фонари у ворот
            k.set(sx * 2, 3, -s - 3, d(p.lantern.get()));
        }
        // лестницы на ход по стене у ворот
        for (int sx : new int[]{-1, 1})
            for (int i = 0; i < WALK_Y; i++) {
                int x = sx * (4 + i);
                for (int y = 1; y <= i; y++) k.set(x, y, -s + 2, masonry);
                k.set(x, 1 + i, -s + 2, Kit.stairs(p.stoneStairs.get(), sx < 0 ? Direction.WEST : Direction.EAST, false));
            }
        // двор: дорожка, фонтан, сады, фонари
        for (int z = -s + 2; z <= 0; z++) for (int x = -1; x <= 1; x++) k.set(x, 0, z, d(p.floor.get()));
        int fz = -6;
        for (int x = -3; x <= 3; x++) for (int z = fz - 3; z <= fz + 3; z++) k.set(x, 0, z, d(p.floor.get()));
        for (int x = -2; x <= 2; x++)
            for (int z = fz - 2; z <= fz + 2; z++) {
                boolean rim = Math.abs(x) == 2 || Math.abs(z) == 2;
                if (rim) {
                    k.set(x, 0, z, masonry);
                    k.set(x, 1, z, Kit.slab(p.stoneSlab.get(), false));
                } else {
                    k.set(x, -1, z, masonry);
                    k.set(x, 0, z, Blocks.WATER.defaultBlockState());
                }
            }
        k.set(0, 0, fz, masonry);
        k.set(0, 1, fz, masonry);
        k.set(0, 2, fz, d(p.accent.get()));
        k.set(0, 3, fz, d(p.lantern.get()));
        boolean bushes = p == Palette.MOSS || p == Palette.VEIL;
        for (int sx : new int[]{-1, 1})
            for (int[] bed : new int[][]{{-11, -8}, {-4, -2}}) {
                for (int x = 6; x <= 10; x++)
                    for (int z = bed[0]; z <= bed[1]; z++) {
                        k.set(sx * x, 0, z, d(p.soil.get()));
                        if (k.noise(sx * x, 1, z) < 0.6) k.set(sx * x, 1, z, d(k.noise(sx * x, 2, z) < 0.5 ? p.plant.get() : p.plant2.get()));
                    }
                if (bushes) {
                    int bz = (bed[0] + bed[1]) / 2;
                    k.set(sx * 8, 1, bz, Reg.VEIL_LEAVES.get().defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
                    k.set(sx * 8, 2, bz, Reg.VEIL_LEAVES.get().defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
                }
            }
        for (int[] lp : new int[][]{{-3, -11}, {3, -11}, {-3, -1}, {3, -1}}) {
            k.set(lp[0], 1, lp[1], d(p.fence.get()));
            k.set(lp[0], 2, lp[1], d(p.fence.get()));
            k.set(lp[0], 3, lp[1], d(p.lantern.get()));
        }
        keep(k, p, loot);
    }

    /** Донжон замка: x −6..6, z 1..11, этажи на y 0, 6, 12, крыша на 18 с зубцами и башней-шпилем. */
    private static void keep(Kit k, Palette p, RandomSource loot) {
        BlockState masonry = d(p.masonry.get()), planks = d(p.planks.get());
        int x0 = -6, x1 = 6, z0 = 1, z1 = 11;
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++) {
                boolean wall = x == x0 || x == x1 || z == z0 || z == z1, corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                k.set(x, 0, z, d(p.floor.get()));
                for (int y = 1; y < KEEP_TOP; y++) {
                    BlockState s;
                    if (!wall) s = y % 6 == 0 ? planks : Blocks.AIR.defaultBlockState();
                    else if (corner) s = log(p.frame.get(), Direction.Axis.Y);
                    else if (y % 6 == 0) s = d(p.accent.get());
                    else s = k.noise(x, y, z) < 0.08 ? d(p.upper.get()) : masonry;
                    k.set(x, y, z, s);
                }
                k.set(x, KEEP_TOP, z, wall ? masonry : planks);
                if (wall) {
                    k.set(x, KEEP_TOP + 1, z, masonry);
                    if (((x + z) & 1) == 0 || corner) k.set(x, KEEP_TOP + 2, z, masonry);
                }
            }
        // окна каждого этажа
        for (int f = 0; f < 3; f++) {
            int y = f * 6 + 2;
            for (int z : new int[]{3, 6, 9})
                for (int x : new int[]{x0, x1}) for (int dy = 0; dy <= 1; dy++) k.set(x, y + dy, z, d(p.window.get()));
            for (int x : new int[]{-3, 3})
                for (int z : new int[]{z0, z1}) for (int dy = 0; dy <= 1; dy++) k.set(x, y + dy, z, d(p.window.get()));
        }
        k.door(0, 1, z0, p.door.get(), Direction.SOUTH);
        portal(k, p, z0 - 1);
        for (int x : new int[]{-5, 5}) k.banner(x, 4, z0 - 1, p.banner.get(), Direction.NORTH);
        // лестницы между этажами и на крышу
        flight(k, p, -5, 1);
        flight(k, p, 5, 7);
        flight(k, p, -5, 13);
        // зал: стол со стульями, трон, знамёна, люстры, ковровая дорожка
        for (int z = 4; z <= 7; z++) {
            k.set(0, 1, z, Kit.slab(p.plankSlab.get(), true));
            k.set(-1, 1, z, Kit.stairs(p.plankStairs.get(), Direction.WEST, false));
            k.set(1, 1, z, Kit.stairs(p.plankStairs.get(), Direction.EAST, false));
        }
        for (int z = 2; z <= 3; z++) for (int x = -1; x <= 1; x++) k.set(x, 1, z, d(p.carpet.get()));
        for (int x : new int[]{-3, 3}) // колонны зала
            for (int z : new int[]{3, 8}) {
                for (int y = 1; y <= 4; y++) k.set(x, y, z, log(p.frame.get(), Direction.Axis.Y));
                k.set(x, 5, z, d(p.accent.get()));
            }
        // помост с троном: ступень, площадка, подлокотники, ковёр
        for (int x = -1; x <= 1; x++) k.set(x, 1, 8, Kit.stairs(p.stoneStairs.get(), Direction.SOUTH, false));
        for (int x = -2; x <= 2; x++) for (int z = 9; z <= 10; z++) k.set(x, 1, z, d(p.floor.get()));
        for (int x = -2; x <= 2; x++) k.set(x, 2, 9, d(p.carpet.get()));
        k.set(0, 2, 10, Kit.stairs(p.stoneStairs.get(), Direction.SOUTH, false));
        k.set(-1, 2, 10, Kit.slab(p.stoneSlab.get(), false));
        k.set(1, 2, 10, Kit.slab(p.stoneSlab.get(), false));
        k.set(-2, 2, 10, Reg.POTTED_GLOWCAP.get());
        k.set(2, 2, 10, Reg.POTTED_GLOWCAP.get());
        for (int x : new int[]{-2, 2}) k.banner(x, 4, 10, p.banner.get(), Direction.NORTH);
        k.set(0, 4, 10, d(p.accent.get()));
        for (int z : new int[]{4, 7}) {
            k.set(0, 5, z, Blocks.CHAIN.defaultBlockState());
            k.set(0, 4, z, Kit.hanging(p.lantern.get()));
        }
        // библиотека
        for (int x = -4; x <= 4; x++) for (int y = 7; y <= 9; y++) k.set(x, y, 10, Blocks.BOOKSHELF);
        for (int z = 8; z <= 9; z++) for (int y = 7; y <= 9; y++) {
            k.set(-5, y, z, Blocks.BOOKSHELF);
            k.set(5, y, z, Blocks.BOOKSHELF);
        }
        k.set(0, 7, 6, Kit.facing(Blocks.LECTERN, Direction.NORTH));
        k.set(0, 7, 8, Blocks.ENCHANTING_TABLE);
        k.chest(-3, 7, 2, Direction.SOUTH, CASTLE_LOOT, loot);
        k.set(0, 11, 4, Kit.hanging(p.lantern.get()));
        k.set(0, 11, 8, Kit.hanging(p.lantern.get()));
        // сокровищница
        k.chest(-2, 13, 10, Direction.NORTH, CASTLE_LOOT, loot);
        k.chest(2, 13, 10, Direction.NORTH, CASTLE_LOOT, loot);
        k.set(0, 13, 10, Blocks.GOLD_BLOCK);
        k.barrel(-4, 13, 10, null, loot);
        k.barrel(4, 13, 10, null, loot);
        for (int x : new int[]{-1, 1}) k.banner(x, 15, 10, p.banner.get(), Direction.NORTH);
        k.set(0, 17, 6, Kit.hanging(p.lantern.get()));
        // башня-шпиль на крыше
        int tz = 6;
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            int c = BuildMath.towerCell(x, z, 3);
            if (c == 0) continue;
            k.set(x, KEEP_TOP, tz + z, c == 1 ? masonry : d(p.floor.get()));
            for (int y = 1; y < 7; y++) k.set(x, KEEP_TOP + y, tz + z, c == 1 ? masonry : Blocks.AIR.defaultBlockState());
        }
        k.set(0, KEEP_TOP + 1, tz - 3, Blocks.AIR.defaultBlockState());
        k.set(0, KEEP_TOP + 2, tz - 3, Blocks.AIR.defaultBlockState());
        for (int[] w : new int[][]{{3, 0}, {-3, 0}, {0, 3}}) k.set(w[0], KEEP_TOP + 4, tz + w[1], d(p.window.get()));
        k.chest(0, KEEP_TOP + 1, tz + 2, Direction.NORTH, CASTLE_LOOT, loot);
        k.cone(0, KEEP_TOP + 7, tz, 4.5, p, true);
        coneLamp(k, p, 0, KEEP_TOP + 7, tz, 4.5);
    }

    /**
     * Портал перед дверью донжона (фасад на z = front + 1): две колонны, арка из перевёрнутых ступеней, над ней
     * кладка с резным камнем и фронтон из ступеней кровли; под аркой — фонарь.
     */
    private static void portal(Kit k, Palette p, int front) {
        BlockState masonry = d(p.masonry.get());
        for (int z = front - 1; z <= front; z++) {
            for (int x : new int[]{-2, 2}) for (int y = 1; y <= 3; y++) k.set(x, y, z, d(p.stoneWall.get()));
            for (int x = -1; x <= 1; x++) for (int y = 1; y <= 3; y++) k.set(x, y, z, Blocks.AIR.defaultBlockState());
            k.set(-1, 3, z, Kit.stairs(p.stoneStairs.get(), Direction.WEST, true));
            k.set(1, 3, z, Kit.stairs(p.stoneStairs.get(), Direction.EAST, true));
            for (int x = -2; x <= 2; x++) k.set(x, 4, z, masonry);
            k.set(-2, 5, z, Kit.stairs(p.roofStairs.get(), Direction.EAST, false));
            k.set(2, 5, z, Kit.stairs(p.roofStairs.get(), Direction.WEST, false));
            for (int x = -1; x <= 1; x++) k.set(x, 5, z, masonry);
            k.set(-1, 6, z, Kit.stairs(p.roofStairs.get(), Direction.EAST, false));
            k.set(1, 6, z, Kit.stairs(p.roofStairs.get(), Direction.WEST, false));
            k.set(0, 6, z, d(p.roof.get()));
            k.set(0, 7, z, Kit.slab(p.roofSlab.get(), false));
        }
        k.set(0, 5, front - 1, d(p.accent.get()));
        k.set(0, 3, front - 1, Kit.hanging(p.lantern.get()));
        for (int x = -1; x <= 1; x++) k.set(x, 0, front - 1, d(p.floor.get()));
    }

    /** Марш лестницы вдоль стены x на 6 ступеней от y0 (к +z) и проём в полу над ним. */
    private static void flight(Kit k, Palette p, int x, int y0) {
        for (int i = 0; i < 6; i++) {
            k.set(x, y0 + i, 2 + i, Kit.stairs(p.plankStairs.get(), Direction.SOUTH, false));
            for (int y = y0; y < y0 + i; y++) k.set(x, y, 2 + i, d(p.planks.get()));
        }
        for (int z = 2; z <= 6; z++) k.set(x, y0 + 5, z, Blocks.AIR.defaultBlockState());
    }

    // ---------- Руины ----------

    /**
     * Руины: обломок круглой башни, два-три куска стен с проёмами, рваный верх, выбитые блоки, остатки пола,
     * обвалившиеся камни вокруг, мох и кристаллы на гребнях и полузасыпанный сундук.
     */
    public static void ruins(Kit k, Palette p, RandomSource plan, RandomSource loot, int variant) {
        BlockState masonry = d(p.masonry.get()), alt = d(p.upper.get());
        k.clear(-10, 1, -10, 10, 11, 10);
        // остатки пола
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++) {
                k.foundation(x, z, 5, d(p.base.get()));
                // пятна плит 2×2, гуще к середине — не «шахматка» из одиночных клеток
                if (k.noise(x >> 1, 0, z >> 1) * 0.7 + Math.hypot(x, z) / 7.0 * 0.5 < 0.62) k.set(x, 0, z, d(p.floor.get()));
            }
        // обломок башни
        int tx = plan.nextBoolean() ? 5 : -5, tz = plan.nextBoolean() ? 5 : -5, th = 4 + plan.nextInt(5);
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++) {
                if (BuildMath.towerCell(x, z, 3) != 1) continue;
                k.foundation(tx + x, tz + z, 6, d(p.base.get()));
                int top = th - (int) (k.noise(tx + x, 99, tz + z) * 4);
                for (int y = 0; y <= top; y++) if (k.noise(tx + x, y, tz + z) > 0.15) k.set(tx + x, y, tz + z, k.noise(tx + x, y + 50, tz + z) < 0.3 ? alt : masonry);
            }
        // куски стен
        int walls = 2 + plan.nextInt(2);
        for (int w = 0; w < walls; w++) {
            boolean alongX = plan.nextBoolean();
            int len = 5 + plan.nextInt(5), off = plan.nextInt(9) - 4, start = plan.nextInt(5) - 6, wh = 3 + plan.nextInt(3);
            int gap = start + 1 + plan.nextInt(Math.max(1, len - 2));
            for (int i = 0; i < len; i++) {
                int x = alongX ? start + i : off, z = alongX ? off : start + i;
                int top = wh - (int) (k.noise(x, 77, z) * 3) - (i == 0 || i == len - 1 ? 1 : 0);
                k.foundation(x, z, 5, d(p.base.get()));
                for (int y = 1; y <= top; y++) {
                    if ((alongX ? x : z) == gap && y >= 2 && y <= 3) continue; // оконный проём
                    if (k.noise(x, y, z) < 0.12) continue;
                    k.set(x, y, z, i % 4 == 0 ? log(p.frame.get(), Direction.Axis.Y) : k.noise(x, y + 30, z) < 0.25 ? alt : masonry);
                }
                if (top >= 1) {
                    double n = k.noise(x, top + 1, z);
                    if (p == Palette.CRYSTAL) {
                        if (n < 0.35) k.set(x, top + 1, z, d(Blocks.AMETHYST_CLUSTER));
                    } else if (p != Palette.ASH && n < 0.5) k.set(x, top + 1, z, d(Blocks.MOSS_CARPET));
                }
            }
        }
        // обвал вокруг
        for (int i = 0; i < 14; i++) {
            int x = plan.nextInt(17) - 8, z = plan.nextInt(17) - 8;
            if (!k.get(x, 1, z).isAir()) continue;
            k.set(x, 1, z, plan.nextInt(3) == 0 ? Kit.slab(p.stoneSlab.get(), false) : plan.nextBoolean() ? masonry : d(p.base.get()));
        }
        // заросли
        for (int x = -7; x <= 7; x++)
            for (int z = -7; z <= 7; z++)
                if (k.get(x, 1, z).isAir() && k.noise(x, 5, z) < 0.18) {
                    k.set(x, 0, z, d(p.soil.get()));
                    k.set(x, 1, z, d(k.noise(x, 6, z) < 0.5 ? p.plant.get() : p.plant2.get()));
                }
        // полузасыпанный сундук
        int cx = plan.nextInt(5) - 2, cz = plan.nextInt(5) - 2;
        k.chest(cx, 0, cz, Direction.Plane.HORIZONTAL.getRandomDirection(plan), RUINS_LOOT, loot);
        k.set(cx + 1, 1, cz, Kit.slab(p.stoneSlab.get(), false));
        k.set(cx, 1, cz + 1, d(p.base.get()));
    }
}
