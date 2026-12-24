package arcanum.tower;

import arcanum.ArcanumMod;
import arcanum.content.WideTable;
import arcanum.core.Reg;
import arcanum.decor.MovingBlock;
import arcanum.decor.SeatBlock;
import arcanum.decor.ShowBlockEntity;
import arcanum.mob.LivingTome;
import arcanum.tower.logic.TowerMath;
import arcanum.underside.build.Builds;
import arcanum.underside.build.Kit;
import arcanum.underside.build.Palette;
import arcanum.underside.logic.BuildMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WoolCarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * План Башни мага (п. 4.123): зал, библиотека с балконом, лаборатория с эркером, кабинет и комната сердца под
 * кровлей-«шляпой»; лестница — в отдельной башенке с востока, вокруг — терраса с садом и низкой оградой.
 * Середина пола зала — (0, 0, 0), вход — с −z. Склон вокруг террасы сглаживается, лишнего холма не остаётся.
 */
public final class TowerPlan {
    private TowerPlan() {}

    /** Полуширина участка, глубина фундамента и высота от пола зала. */
    public static final int HALF = 18, BELOW = 12, ABOVE = 54;
    /** Середина эркера по x, середина и радиус балкона, такт вида сверху у ворот. */
    static final int ORIEL_X = -7, BALCONY_Z = -6, GATE = 14;
    static final double ORIEL_R = 2.4, BALCONY_R = 3.7;

    public static final ResourceKey<LootTable> LOOT = loot("mage_tower"), HEART_LOOT = loot("mage_tower_heart");

    private static ResourceKey<LootTable> loot(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE, ArcanumMod.rl("chests/" + name));
    }

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private static BlockState d(Block b) {
        return b.defaultBlockState();
    }

    private static double dist(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }

    /** Клетка главного ствола на высоте y: 0 — снаружи, 1 — стена, 2 — внутри. */
    static int main(int x, int y, int z) {
        return BuildMath.towerCell(x, z, TowerMath.wallRadius(y));
    }

    static int turret(int x, int z) {
        return BuildMath.towerCell(x - TowerMath.TURRET_X, z, TowerMath.TURRET_R);
    }

    static int oriel(int x, int z) {
        return BuildMath.towerCell(x - ORIEL_X, z, ORIEL_R);
    }

    static boolean balcony(int x, int z) {
        return dist(x, z - BALCONY_Z) <= BALCONY_R && BuildMath.towerCell(x, z, 6) == 0;
    }

    public static void build(Kit k, Palette p, RandomSource loot, int variant) {
        int[][] ground = terrain(k, p);
        trim(k);
        body(k, p);
        turret(k, p);
        hallRoof(k, p);
        orielRoom(k, p);
        porch(k, p);
        windows(k, p);
        hats(k, p, variant);
        hall(k, p, loot);
        library(k, p, loot);
        lab(k, p, loot);
        study(k, p, loot);
        heartRoom(k, p, loot, variant);
        garden(k, p, ground);
        if (p == Palette.TOWER_GREEN) ivy(k);
    }

    // ---------- Земля ----------

    /** Своя высота земли в клетке относительно пола зала: сквозь листву, стволы и траву. */
    private static int groundY(Kit k, int x, int z) {
        BlockPos.MutableBlockPos p = k.at(x, 0, z).mutable();
        int floor = p.getY();
        p.setY(k.level.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX(), p.getZ()));
        while (p.getY() > floor - BELOW) {
            BlockState s = k.level.getBlockState(p);
            if (!s.isAir() && !s.canBeReplaced() && s.getFluidState().isEmpty() && !s.is(BlockTags.LEAVES) && !s.is(BlockTags.LOGS)
                    && !(s.getBlock() instanceof HugeMushroomBlock) && !s.getCollisionShape(k.level, p).isEmpty()) break;
            p.move(Direction.DOWN);
        }
        return p.getY() - floor;
    }

    /** Терраса и плавный склон вокруг неё; возвращает высоту земли по клеткам (где чанк свой). */
    private static int[][] terrain(Kit k, Palette p) {
        int[][] out = new int[2 * HALF + 1][2 * HALF + 1];
        BlockState soil = d(p.soil.get()), under = p.soil.get() == Blocks.SAND ? d(Blocks.SANDSTONE) : d(Blocks.DIRT);
        for (int x = -HALF; x <= HALF; x++)
            for (int z = -HALF; z <= HALF; z++) {
                double r = dist(x, z);
                if (r > TowerMath.EDGE || !k.inside(x, 0, z)) continue;
                int g = groundY(k, x, z), t = TowerMath.terrace(g, r);
                boolean lane = Math.abs(x) <= 3 && z < 0; // дорожка к воротам свободна до самого края
                boolean yard = r <= GATE + 0.5 || lane;
                if (!yard && k.get(x, g + 1, z).is(BlockTags.LOGS)) { // дерево за оградой остаётся на своём месте
                    out[x + HALF][z + HALF] = g;
                    continue;
                }
                out[x + HALF][z + HALF] = t;
                BlockState top = r <= TowerMath.TERRACE || t != g ? soil : null;
                for (int y = t + 1; y <= ABOVE; y++) {
                    BlockState s = k.get(x, y, z);
                    if (!s.isAir() && !(s.is(BlockTags.LEAVES) && r > CROWNS && !(lane && y <= t + 5)) && !(s.is(BlockTags.LOGS) && !yard)) k.set(x, y, z, AIR);
                }
                if (top == null) continue;
                for (int y = Math.min(g, t) - 2; y < t; y++) if (y > -BELOW) k.set(x, y, z, under);
                k.set(x, t, z, top);
            }
        return out;
    }

    /** Ближе этого к башне кроны срезаны; дальше листва без ствола опадёт сама. */
    static final double CROWNS = 12.5;
    private static final int REACH = 6;

    /**
     * Башня встаёт после деревьев: кроны над двором убираем и у соседних чанков (дерево могло дотянуться), а листве
     * вокруг велим пересчитать расстояние до ствола — осиротевшая опадёт.
     */
    private static void trim(Kit k) {
        int m = HALF + REACH;
        for (int x = -m; x <= m; x++)
            for (int z = -m; z <= m; z++) {
                double r = dist(x, z);
                if (r > EDGE_CROWNS || !k.near(x, 0, z, REACH)) continue;
                for (int y = 1; y <= 34; y++) {
                    BlockPos at = k.at(x, y, z);
                    BlockState s = k.level.getBlockState(at);
                    if (!s.is(BlockTags.LEAVES)) continue;
                    if (r <= CROWNS) k.level.setBlock(at, AIR, 2);
                    else if (k.level.getChunk(at) instanceof ProtoChunk chunk) chunk.markPosForPostprocessing(at);
                }
            }
    }

    private static final double EDGE_CROWNS = TowerMath.EDGE + REACH;

    // ---------- Тело ----------

    /** Светлый поясок — только под лабораторией и комнатой сердца, иначе ствол выйдет полосатым. */
    private static boolean band(int y) {
        return y == TowerMath.LAB || y == TowerMath.HEART;
    }

    /** Цельное стекло того же цвета, что и панели палитры: в круглой стене панели не сходятся углами. */
    private static BlockState glass(Palette p) {
        return d(p == Palette.TOWER_SNOW ? Blocks.CYAN_STAINED_GLASS : p == Palette.TOWER_SAND ? Blocks.BLUE_STAINED_GLASS : Blocks.LIGHT_BLUE_STAINED_GLASS);
    }

    private static BlockState masonry(Kit k, Palette p, int x, int y, int z) {
        double n = k.noise(x, y, z);
        return n < (y < 4 ? 0.3 : 0.1) ? d(p.upper.get()) : d(p.masonry.get());
    }

    private static void body(Kit k, Palette p) {
        for (int x = -10; x <= 10; x++)
            for (int z = -8; z <= 8; z++) {
                if (main(x, 0, z) != 0 || turret(x, z) != 0) k.foundation(x, z, BELOW - 1, d(p.base.get()));
            }
        Builds.skirt(k, p, TowerMath.TURRET_X, 0, TowerMath.TURRET_R, false);
        Builds.skirt(k, p, 0, 0, 7, true);
        for (int x = -7; x <= 7; x++)
            for (int z = -7; z <= 7; z++) {
                double r = dist(x, z);
                for (int y = 0; y < TowerMath.EAVE; y++) {
                    int c = main(x, y, z);
                    if (c == 0) continue;
                    boolean floor = y % TowerMath.STOREY == 0;
                    if (c == 1) k.set(x, y, z, band(y) ? d(p.accent.get()) : masonry(k, p, x, y, z));
                    else if (y == 0) k.set(x, y, z, d(p.floor.get()));
                    else if (floor) k.set(x, y, z, r > 4.4 ? log(p, x, z) : d(p.planks.get()));
                    else k.set(x, y, z, AIR);
                }
                // выступ комнаты сердца держат два ряда кронштейнов
                if (Builds.outerRing(x, z, 6)) k.set(x, 23, z, Kit.stairs(p.stoneStairs.get(), Builds.inward(x, z), true));
            }
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++)
                if (Builds.outerRing(x, z, 7)) k.set(x, TowerMath.EAVE - 1, z, Kit.stairs(p.stoneStairs.get(), Builds.inward(x, z), true));
    }

    /** Венец пола: брёвна по касательной к стене. */
    private static BlockState log(Palette p, int x, int z) {
        BlockState s = d(p.frame.get());
        return s.hasProperty(RotatedPillarBlock.AXIS) ? s.setValue(RotatedPillarBlock.AXIS, Math.abs(x) >= Math.abs(z) ? Direction.Axis.Z : Direction.Axis.X) : s;
    }

    /** Лестничная башенка: столб, 6 ступеней и площадка у двери на каждый этаж; наверху она открыта в комнату сердца. */
    private static void turret(Kit k, Palette p) {
        int tx = TowerMath.TURRET_X, top = 28;
        for (int x = tx - 3; x <= tx + 3; x++)
            for (int z = -3; z <= 3; z++) {
                int c = turret(x, z);
                if (c == 0) continue;
                for (int y = 0; y < top; y++) {
                    if (c == 1) {
                        if (x < 7 && y >= TowerMath.HEART) continue; // верхняя площадка — прямо в комнату
                        k.set(x, y, z, band(y) ? d(p.accent.get()) : masonry(k, p, x, y, z));
                    } else k.set(x, y, z, y == 0 ? d(p.floor.get()) : AIR);
                }
            }
        for (int y = 1; y <= TowerMath.HEART; y++) k.set(tx, y, 0, d(p.frame.get()));
        for (int f = 0; f < TowerMath.HEART; f += TowerMath.STOREY)
            for (int i = 0; i < 8; i++) {
                int[] s = BuildMath.spiralStep(i);
                int y = f + TowerMath.stairRise(i);
                Direction up = s[2] > 0 ? Direction.EAST : s[2] < 0 ? Direction.WEST : s[3] > 0 ? Direction.SOUTH : Direction.NORTH;
                k.set(tx + s[0], y, s[1], TowerMath.landing(i) ? d(p.floor.get()) : Kit.stairs(p.stoneStairs.get(), up, false));
            }
        // двери с площадок на этажи
        for (int f = 0; f < TowerMath.HEART; f += TowerMath.STOREY) {
            k.set(6, f + 1, 0, AIR);
            k.set(6, f + 2, 0, AIR);
            if (f > 0) k.set(6, f, 0, d(p.floor.get()));
        }
        for (int y = TowerMath.HEART + 1; y < top; y++) for (int z = -1; z <= 1; z++) k.set(7, y, z, AIR);
        k.set(6, TowerMath.HEART, 0, d(p.floor.get()));
        // узкие окна по винту
        for (int y = 4; y < top - 2; y += 6) {
            k.set(tx + 2, y, 0, d(p.window.get()));
            k.set(tx + 2, y + 1, 0, d(p.window.get()));
            k.set(tx, y + 2, 2, d(p.window.get()));
            k.set(tx, y + 3, 2, d(p.window.get()));
        }
    }

    /** Юбка-кровля над залом: там, где ствол уже зала. */
    private static void hallRoof(Kit k, Palette p) {
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++) {
                if (balcony(x, z) || turret(x, z) != 0) continue;
                BlockState s = Kit.stairs(p.roofStairs.get(), Builds.inward(x, z), false);
                if (Builds.outerRing(x, z, 7)) k.set(x, 5, z, s);
                else if (Builds.outerRing(x, z, 6)) k.set(x, 6, z, s);
            }
    }

    /** Эркер лаборатории на западе: свой пол на кронштейнах, стёкла на три стороны, маленькая «шляпа». */
    private static void orielRoom(Kit k, Palette p) {
        int f = TowerMath.LAB;
        for (int x = ORIEL_X - 3; x <= ORIEL_X + 3; x++)
            for (int z = -3; z <= 3; z++) {
                int c = oriel(x, z);
                double r = dist(x - ORIEL_X, z);
                if (main(x, f, z) != 0) continue;
                Direction in = Math.abs(z) > Math.abs(x - ORIEL_X) ? (z > 0 ? Direction.NORTH : Direction.SOUTH) : Direction.EAST;
                if (r <= 2.3) k.set(x, f - 1, z, Kit.stairs(p.stoneStairs.get(), in, true));
                if (r <= 1.2) k.set(x, f - 2, z, Kit.stairs(p.stoneStairs.get(), Direction.EAST, true));
                if (c == 0) continue;
                k.set(x, f, z, c == 1 ? d(p.accent.get()) : d(p.planks.get()));
                for (int y = f + 1; y <= f + 4; y++) {
                    boolean glass = c == 1 && y >= f + 2 && y <= f + 3;
                    k.set(x, y, z, c == 2 ? AIR : glass ? glass(p) : y == f + 4 ? d(p.frame.get()) : d(p.masonry.get()));
                }
            }
        for (int z = -1; z <= 1; z++) for (int y = f + 1; y <= f + 3; y++) k.set(-6, y, z, AIR);
        hat(k, p, ORIEL_X, f + 5, 0, TowerMath.ORIEL_HAT, 0, 0, (x, y, z) -> BuildMath.towerCell(x, z, 6) != 0);
        k.set(ORIEL_X, f + 5, 0, Blocks.CHAIN);
        k.set(ORIEL_X, f + 6, 0, Blocks.CHAIN);
        k.set(ORIEL_X, f + 4, 0, Kit.hanging(p.lantern.get()));
    }

    /** Перемычка над дверью: бревно вдоль фасада. */
    private static BlockState beam(Palette p) {
        BlockState s = d(p.frame.get());
        return s.hasProperty(RotatedPillarBlock.AXIS) ? s.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X) : s;
    }

    /** Крыльцо на двух столбах, над ним балкон библиотеки с перилами. */
    private static void porch(Kit k, Palette p) {
        for (int x = -4; x <= 4; x++)
            for (int z = -10; z <= -5; z++) {
                if (!balcony(x, z)) continue;
                double r = dist(x, z - BALCONY_Z);
                boolean rim = r > BALCONY_R - 1;
                k.set(x, TowerMath.LIBRARY, z, rim ? d(p.accent.get()) : d(p.floor.get()));
                k.set(x, TowerMath.LIBRARY + 1, z, rim ? d(p.stoneWall.get()) : AIR);
                k.set(x, TowerMath.LIBRARY + 2, z, AIR);
                if (rim && main(x, 5, z) == 0) k.set(x, 5, z, Kit.stairs(p.stoneStairs.get(), Builds.inward(x, z), true));
                else if (main(x, 5, z) == 0) k.set(x, 5, z, AIR);
            }
        for (int x : new int[]{-2, 2}) {
            for (int y = 1; y <= 4; y++) k.set(x, y, -9, d(p.stoneWall.get()));
            k.foundation(x, -9, 5, d(p.base.get()));
            k.set(x, 0, -9, d(p.base.get()));
        }
        for (int x = -1; x <= 1; x++) for (int z = -9; z <= -8; z++) k.set(x, 0, z, d(p.floor.get()));
        k.set(0, 5, -8, Kit.hanging(p.lantern.get()));
        // парадная дверь под аркой и дверь на балкон
        k.door(0, 1, -7, p.door.get(), Direction.SOUTH);
        for (int x = -2; x <= 2; x++) k.set(x, 3, -7, beam(p));
        for (int s : new int[]{-1, 1}) {
            k.set(s, 1, -7, d(p.frame.get()));
            k.set(s, 2, -7, d(p.frame.get()));
        }
        k.door(0, TowerMath.LIBRARY + 1, -6, p.door.get(), Direction.SOUTH);
        for (int s : new int[]{-1, 1}) for (int y = 7; y <= 8; y++) k.set(s, y, -6, d(p.frame.get()));
        for (int x = -1; x <= 1; x++) k.set(x, 9, -6, d(p.accent.get()));
        for (int s : new int[]{-1, 1}) k.set(3 * s, TowerMath.LIBRARY + 2, -8, d(p.lantern.get()));
        k.set(0, TowerMath.LIBRARY + 1, -8, Kit.facing(Reg.TELESCOPE.get(), Direction.NORTH));
    }

    /**
     * Окно на стороне side: полуширина w, низ y0, высота h. Стекло — ровный прямоугольник (панели не соединяются со
     * ступенями и не сходятся с углом круглой стены), арку рисуют ступени снаружи; у широких — ещё и боковые столбики.
     */
    private static void window(Kit k, Palette p, Direction side, int r, int w, int y0, int h, boolean trim) {
        Direction right = side.getClockWise();
        for (int t = -w; t <= w; t++) {
            int x = side.getStepX() * r + right.getStepX() * t, z = side.getStepZ() * r + right.getStepZ() * t;
            for (int y = y0; y < y0 + h; y++) k.set(x, y, z, d(p.window.get()));
            int ox = x + side.getStepX(), oz = z + side.getStepZ();
            if (Math.abs(t) == w) k.set(ox, y0 + h - 1, oz, Kit.stairs(p.stoneStairs.get(), t > 0 ? right : right.getOpposite(), true));
            if (!trim) continue;
            k.set(ox, y0 - 1, oz, Kit.stairs(p.stoneStairs.get(), side.getOpposite(), true));
            k.set(ox, y0 + h, oz, Kit.stairs(p.roofStairs.get(), side.getOpposite(), false));
        }
        for (int s : new int[]{-1, 1}) {
            int x = side.getStepX() * r + right.getStepX() * (w + 1) * s, z = side.getStepZ() * r + right.getStepZ() * (w + 1) * s;
            if (BuildMath.towerCell(x, z, r) != 0) continue; // стекло и так упирается в стену
            k.set(x, y0 - 1, z, Kit.stairs(p.stoneStairs.get(), side.getOpposite(), true));
            for (int y = y0; y < y0 + h; y++) k.set(x, y, z, masonry(k, p, x, y, z));
        }
    }

    private static void windows(Kit k, Palette p) {
        window(k, p, Direction.WEST, 7, 1, 2, 3, false);
        window(k, p, Direction.WEST, 6, 1, 8, 3, true);
        window(k, p, Direction.SOUTH, 6, 1, 8, 3, true);
        window(k, p, Direction.SOUTH, 6, 1, 14, 3, true);
        window(k, p, Direction.NORTH, 6, 1, 14, 3, true);
        window(k, p, Direction.NORTH, 6, 1, 19, 3, false);
        window(k, p, Direction.SOUTH, 6, 1, 19, 3, false);
        for (Direction s : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST}) window(k, p, s, 7, 2, 25, 4, false);
    }

    // ---------- Кровля ----------

    private interface Skip {
        boolean at(int x, int y, int z);
    }

    /** Кровля по радиусам слоёв: скаты ступенями, внутри пусто; (bx, bz) — куда загнут кончик. */
    private static void hat(Kit k, Palette p, int cx, int y0, int cz, double[] radii, int bx, int bz, Skip skip) {
        for (int i = 0; i < radii.length; i++) {
            int s = TowerMath.hatShift(i), n = TowerMath.hatShift(i + 1);
            int mx = cx + bx * s, mz = cz + bz * s, r = (int) Math.ceil(radii[i] + 0.35), y = y0 + i;
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++) {
                    int wx = mx + x, wz = mz + z;
                    boolean last = i == radii.length - 1;
                    double up = last ? 99 : dist(x - bx * (n - s), z - bz * (n - s));
                    int c = TowerMath.hatCell(dist(x, z), radii[i], up, last ? 0 : radii[i + 1]);
                    if (c == 0 || skip.at(wx, y, wz)) continue;
                    k.set(wx, y, wz, c == 3 ? AIR : c == 2 || x == 0 && z == 0 ? d(p.roof.get()) : Kit.stairs(p.roofStairs.get(), Builds.inward(x, z), false));
                }
        }
        int s = TowerMath.hatShift(radii.length - 1), y = y0 + radii.length;
        if (skip.at(cx + bx * s, y, cz + bz * s)) return;
        k.set(cx + bx * s, y, cz + bz * s, d(p.stoneWall.get()));
        k.set(cx + bx * s, y + 1, cz + bz * s, Blocks.LIGHTNING_ROD);
    }

    /** Куда загнут кончик главной кровли. */
    static int[] bend(int variant) {
        return switch (variant & 3) {
            case 0 -> new int[]{-1, 0};
            case 1 -> new int[]{0, -1};
            case 2 -> new int[]{0, 1};
            default -> new int[]{1, 0};
        };
    }

    private static void hats(Kit k, Palette p, int variant) {
        hat(k, p, TowerMath.TURRET_X, 28, 0, TowerMath.TURRET_HAT, 0, 0, (x, y, z) -> y < TowerMath.EAVE && BuildMath.towerCell(x, z, 7) != 0);
        // фонари под карнизом: проснувшуюся башню видно ночью издалека
        for (int x : new int[]{-6, 6}) for (int z : new int[]{-6, 6}) {
            k.set(x, TowerMath.EAVE - 2, z, Blocks.CHAIN);
            k.set(x, TowerMath.EAVE - 3, z, Kit.hanging(p.lantern.get()));
        }
        int[] b = bend(variant);
        hat(k, p, 0, TowerMath.EAVE, 0, TowerMath.HAT, b[0], b[1], (x, y, z) -> false);
    }

    // ---------- Убранство ----------

    private static void hangLamp(Kit k, Palette p, int x, int y, int z, int ceiling) {
        for (int c = y + 1; c < ceiling; c++) k.set(x, c, z, Blocks.CHAIN);
        k.set(x, y, z, Kit.hanging(p.lantern.get()));
    }

    /** Погасший костёр: зажжёт его проснувшееся сердце. */
    private static BlockState coldFire(Palette p) {
        BlockState s = d(p.fire.get());
        return s.hasProperty(CampfireBlock.LIT) ? s.setValue(CampfireBlock.LIT, false) : s;
    }

    /** Звёздный ковёр цвета палитры (п. 4.128); кайма — по краю круга. */
    private static void rug(Kit k, Palette p, int f, double r) {
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            if (dist(x, z) > r) continue;
            BlockState s = Reg.STARRY_RUG.get().defaultBlockState().setValue(SeatBlock.COLOR, color(p));
            for (Direction dir : Direction.Plane.HORIZONTAL)
                s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(dir), dist(x + dir.getStepX(), z + dir.getStepZ()) <= r);
            k.set(x, f + 1, z, s);
        }
    }

    private static DyeColor color(Palette p) {
        return p.carpet.get() instanceof WoolCarpetBlock c ? c.getColor() : DyeColor.BLUE;
    }

    private static BlockState armchair(Palette p, Direction look) {
        return Kit.facing(Reg.MAGE_ARMCHAIR.get(), look).setValue(SeatBlock.COLOR, color(p));
    }

    /** Скамья из двух мест; at — левое для сидящего. */
    private static void bench(Kit k, Palette p, int x, int y, int z, Direction look) {
        BlockState s = Kit.facing(Reg.MAGE_BENCH.get(), look).setValue(SeatBlock.COLOR, color(p));
        Direction right = look.getClockWise();
        k.set(x, y, z, s.setValue(SeatBlock.Bench.RIGHT, true));
        k.set(x + right.getStepX(), y, z + right.getStepZ(), s.setValue(SeatBlock.Bench.LEFT, true));
    }

    /** Погасшая люстра под потолком и парящие свечи: их тоже зажжёт сердце. */
    private static void chandelier(Kit k, int x, int ceiling, int z) {
        k.set(x, ceiling - 1, z, Reg.ETHER_CHANDELIER.get().defaultBlockState().setValue(MovingBlock.LIT, false));
    }

    private static void candles(Kit k, int x, int y, int z, int count) {
        k.set(x, y, z, Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, count).setValue(MovingBlock.LIT, false));
    }

    /** Вещи на витрине или полке. */
    private static void show(Kit k, int x, int y, int z, BlockState state, Item... items) {
        k.set(x, y, z, state);
        if (k.inside(x, y, z) && k.level.getBlockEntity(k.at(x, y, z)) instanceof ShowBlockEntity be)
            for (int i = 0; i < items.length; i++) be.items().set(i, new ItemStack(items[i]));
    }

    private static void hall(Kit k, Palette p, RandomSource loot) {
        rug(k, p, 0, 2.6);
        chandelier(k, 0, 6, 0);
        // очаг в южной стене
        for (int x = -2; x <= 2; x++) {
            for (int y = 1; y <= 3; y++) k.set(x, y, 6, Math.abs(x) == 2 ? log(p, x, 6) : d(p.masonry.get()));
            k.set(x, 4, 6, Kit.stairs(p.stoneStairs.get(), Direction.SOUTH, false));
        }
        k.set(0, 1, 6, coldFire(p));
        k.set(0, 2, 6, AIR);
        k.set(0, 3, 6, Kit.stairs(p.stoneStairs.get(), Direction.SOUTH, true));
        // кресла у очага, стол с лампой, припасы
        k.set(-2, 1, 3, armchair(p, Direction.EAST));
        k.set(2, 1, 3, armchair(p, Direction.WEST));
        k.set(-4, 1, -2, Kit.slab(p.plankSlab.get(), true));
        k.set(-4, 1, -3, Kit.slab(p.plankSlab.get(), true));
        k.set(-4, 2, -3, d(p.lantern.get()));
        bench(k, p, -3, 1, -2, Direction.WEST);
        k.chest(-4, 1, 4, Direction.NORTH, LOOT, loot);
        k.set(-5, 1, 3, Blocks.CRAFTING_TABLE);
        k.barrel(3, 1, 5, LOOT, loot);
        k.barrel(4, 1, 4, null, loot);
        k.barrel(4, 2, 4, null, loot);
        k.set(5, 1, 3, Blocks.BOOKSHELF);
        k.set(5, 2, 3, d(p.lantern.get()));
        k.set(4, 1, -4, Kit.facing(Blocks.LOOM, Direction.WEST));
    }

    /** Клетки комнаты радиуса r вдоль стены, где может стоять мебель: не у окон, дверей и лестницы. */
    static boolean alongWall(int x, int z, double r) {
        if (BuildMath.towerCell(x, z, r) != 2) return false;
        if (Math.abs(x) <= 1 || Math.abs(z) <= 1) return false; // окна и двери — по осям
        for (Direction dir : Direction.Plane.HORIZONTAL)
            if (BuildMath.towerCell(x + dir.getStepX(), z + dir.getStepZ(), r) == 1) return true;
        return false;
    }

    private static void library(Kit k, Palette p, RandomSource loot) {
        int f = TowerMath.LIBRARY;
        for (int x = -5; x <= 5; x++)
            for (int z = -5; z <= 5; z++) {
                if (!alongWall(x, z, 6)) continue;
                for (int y = f + 1; y <= f + 4; y++) {
                    double n = k.noise(x, y, z);
                    k.set(x, y, z, n < 0.05 ? d(Blocks.COBWEB) : y == f + 4 ? Kit.slab(p.plankSlab.get(), false) : d(n < 0.3 ? Reg.SILVERWOOD_BOOKSHELF.get() : Blocks.BOOKSHELF));
                }
            }
        rug(k, p, f, 2.3);
        hangLamp(k, p, 0, f + 4, 0, f + 6);
        candles(k, -2, f + 4, -2, 3);
        candles(k, 3, f + 4, 1, 2);
        candles(k, -1, f + 5, 3, 1);
        k.set(-2, f + 1, 0, Kit.facing(Blocks.LECTERN, Direction.EAST));
        k.set(2, f + 1, 2, Kit.slab(p.plankSlab.get(), true));
        k.set(2, f + 1, 3, Kit.slab(p.plankSlab.get(), true));
        k.set(2, f + 2, 3, d(p.lantern.get()));
        k.set(1, f + 1, 2, armchair(p, Direction.EAST));
        k.chest(-2, f + 1, 3, Direction.NORTH, LOOT, loot);
        tome(k, 2, f + 2, 2); // спит на столе рядом с лампой
        tome(k, -4, f + 1, -2);
    }

    /** Спящая ожившая книга. */
    private static void tome(Kit k, int x, int y, int z) {
        if (!k.inside(x, y, z)) return;
        LivingTome t = Reg.LIVING_TOME.get().create(k.level.getLevel());
        if (t == null) return;
        BlockPos p = k.at(x, y, z);
        t.moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, (float) (k.noise(x, y, z) * 360), 0);
        t.setAsleep(true);
        t.setPersistenceRequired();
        k.level.addFreshEntity(t);
    }

    private static void lab(Kit k, Palette p, RandomSource loot) {
        int f = TowerMath.LAB;
        // тигель над утопленным в пол очагом
        k.set(-2, f, -2, coldFire(p));
        k.set(-2, f + 1, -2, Reg.CRUCIBLE.get());
        // полки с банками
        for (int[] c : new int[][]{{3, 4}, {4, 3}, {2, 5}}) {
            k.set(c[0], f + 1, c[1], Kit.slab(p.plankSlab.get(), true));
            k.set(c[0], f + 2, c[1], Reg.ESSENCE_JAR.get());
        }
        k.set(-3, f + 1, 4, Blocks.CAULDRON);
        k.set(-4, f + 1, 3, Kit.slab(p.plankSlab.get(), true));
        k.set(-4, f + 2, 3, Blocks.BREWING_STAND);
        k.set(3, f + 1, -4, Kit.slab(p.plankSlab.get(), true));
        k.set(3, f + 2, -4, Reg.POTTED_GLOWCAP.get());
        k.barrel(4, f + 1, -3, LOOT, loot);
        k.set(0, f + 1, 2, Reg.PEDESTAL.get());
        hangLamp(k, p, 0, f + 4, 0, f + 6);
        for (int[] c : new int[][]{{-3, 2}, {-1, 4}, {2, -3}, {3, 1}}) if (k.noise(c[0], f + 5, c[1]) < 0.7) k.set(c[0], f + 5, c[1], Blocks.HANGING_ROOTS);
        // подоконник эркера
        k.set(-8, f + 1, -1, Kit.stairs(p.plankStairs.get(), Direction.NORTH, false));
        k.set(-8, f + 1, 1, Kit.stairs(p.plankStairs.get(), Direction.SOUTH, false));
    }

    private static void study(Kit k, Palette p, RandomSource loot) {
        int f = TowerMath.STUDY;
        rug(k, p, f, 2.3);
        BlockState bed = d(p == Palette.TOWER_SAND ? Blocks.PURPLE_BED : Blocks.BLUE_BED).setValue(BedBlock.FACING, Direction.WEST);
        k.set(-3, f + 1, 3, bed.setValue(BedBlock.PART, BedPart.FOOT));
        k.set(-4, f + 1, 3, bed.setValue(BedBlock.PART, BedPart.HEAD));
        BlockState table = Reg.RESEARCH_TABLE.get().defaultBlockState().setValue(WideTable.FACING, Direction.NORTH);
        k.set(2, f + 1, 4, table.setValue(WideTable.SIDE, false));
        k.set(3, f + 1, 4, table.setValue(WideTable.SIDE, true));
        k.set(2, f + 1, 3, armchair(p, Direction.SOUTH));
        candles(k, 3, f + 3, 3, 2);
        for (int s : new int[]{-1, 1}) k.set(s, f + 1, -4, Reg.SILVERWOOD_BOOKSHELF.get());
        k.set(-1, f + 2, -4, Reg.ARMILLARY_SPHERE.get());
        show(k, 1, f + 2, -4, d(Reg.DISPLAY_CASE.get()), Reg.STAR_FRAGMENT.get());
        k.chest(-3, f + 1, -4, Direction.SOUTH, LOOT, loot);
        k.barrel(-4, f + 1, -3, null, loot);
        for (int y = f + 1; y <= f + 3; y++) {
            k.set(3, y, -4, Blocks.BOOKSHELF);
            k.set(4, y, -3, Blocks.BOOKSHELF);
        }
        k.set(-5, f + 1, 2, Kit.slab(p.plankSlab.get(), true));
        k.set(-5, f + 2, 2, d(p.lantern.get()));
        k.set(2, f + 1, -4, Kit.facing(Blocks.LECTERN, Direction.SOUTH));
        chandelier(k, 0, f + 6, 0);
    }

    /** Клетка сердца в плане. */
    public static final int HEART_Y = TowerMath.HEART + 2;

    private static void heartRoom(Kit k, Palette p, RandomSource loot, int variant) {
        int f = TowerMath.HEART;
        for (int x = -7; x <= 7; x++)
            for (int z = -7; z <= 7; z++) {
                double r = dist(x, z);
                if (main(x, f, z) != 2) continue;
                k.set(x, f, z, r <= 5.4 ? d(p.floor.get()) : log(p, x, z));
                int m = Math.max(Math.abs(x), Math.abs(z));
                if (m <= 1) k.set(x, f + 1, z, d(p.accent.get()));
                else if (m == 2 && Math.abs(x) + Math.abs(z) < 4) k.set(x, f + 1, z, Kit.stairs(p.stoneStairs.get(), Builds.inward(x, z), false));
            }
        k.set(0, HEART_Y, 0, Reg.TOWER_HEART.get());
        // лампы под «шляпой» на цепях разной длины
        int[][] lamps = {{3, 3, 31}, {-3, 3, 29}, {-3, -3, 31}, {3, -3, 29}};
        int[] b = bend(variant);
        for (int[] l : lamps) {
            int top = TowerMath.EAVE;
            while (top - TowerMath.EAVE < TowerMath.HAT.length - 1) {
                int i = top - TowerMath.EAVE, s = TowerMath.hatShift(i), n = TowerMath.hatShift(i + 1);
                if (TowerMath.hatCell(dist(l[0] - b[0] * s, l[1] - b[1] * s), TowerMath.HAT[i], dist(l[0] - b[0] * n, l[1] - b[1] * n), TowerMath.HAT[i + 1]) != 3) break;
                top++;
            }
            hangLamp(k, p, l[0], l[2], l[1], top);
        }
        k.chest(0, f + 1, 6, Direction.NORTH, HEART_LOOT, loot);
        k.set(-4, f + 1, 4, Blocks.CARTOGRAPHY_TABLE);
        k.set(-4, f + 1, -4, Kit.facing(Blocks.LECTERN, Direction.EAST));
        k.set(4, f + 1, 4, Blocks.BOOKSHELF);
        k.set(4, f + 1, -4, Blocks.BOOKSHELF);
    }

    // ---------- Сад ----------

    private static void garden(Kit k, Palette p, int[][] ground) {
        for (int x = -HALF; x <= HALF; x++)
            for (int z = -HALF; z <= HALF; z++) {
                double r = dist(x, z);
                if (r > TowerMath.EDGE || !k.inside(x, 0, z)) continue;
                if (BuildMath.towerCell(x, z, 8) != 0 || BuildMath.towerCell(x - TowerMath.TURRET_X, z, TowerMath.TURRET_R + 1) != 0) continue;
                int y = ground[x + HALF][z + HALF];
                double n = k.noise(x, 0, z);
                boolean path = Math.abs(x) <= 1 && z < 0;
                if (path) {
                    k.set(x, y, z, n < 0.3 ? d(p.base.get()) : n < 0.6 ? d(Blocks.GRAVEL) : p.soil.get() == Blocks.SAND ? d(p.floor.get()) : d(Blocks.DIRT_PATH));
                    continue;
                }
                boolean wall = r >= GATE - 0.6 && r < GATE + 0.4;
                if (wall && !(z < 0 && Math.abs(x) <= 2)) {
                    if (n > 0.18) {
                        k.set(x, y, z, d(p.base.get()));
                        k.set(x, y + 1, z, n < 0.5 ? d(p.upper.get()) : d(p.masonry.get()));
                        if (n > 0.75) k.set(x, y + 2, z, d(p.stoneWall.get()));
                    }
                    continue;
                }
                boolean bed = r > 9.2 && r <= 11.4 && n < 0.34;
                if (r < GATE && bed && !pond(x, z)) k.set(x, y + 1, z, d(n < 0.17 ? p.plant.get() : p.plant2.get()));
                if (pond(x, z)) {
                    k.set(x, -1, z, d(p.base.get()));
                    k.set(x, 0, z, p == Palette.TOWER_SAND || dist(x - 7, z - 8) > 1.8 ? d(p.base.get()) : d(Blocks.WATER));
                }
            }
        // ворота: столбы с лампами
        for (int s : new int[]{-2, 2}) {
            if (!k.inside(s, 0, -GATE)) continue;
            int y = ground[s + HALF][HALF - GATE];
            k.set(s, y, -GATE, d(p.base.get()));
            for (int i = 1; i <= 2; i++) k.set(s, y + i, -GATE, d(p.masonry.get()));
            k.set(s, y + 3, -GATE, d(p.stoneWall.get()));
            k.set(s, y + 4, -GATE, d(p.lantern.get()));
        }
        // лампы у грядок
        for (int[] c : new int[][]{{-8, -8}, {8, -8}, {-8, 8}}) {
            k.set(c[0], 1, c[1], d(p.stoneWall.get()));
            k.set(c[0], 2, c[1], d(p.fence.get()));
            k.set(c[0], 3, c[1], d(p.lantern.get()));
        }
        // грядка ночецветов у западной стены
        for (int z = -3; z <= 3; z++) for (int x = -12; x <= -10; x++) {
            boolean rim = x != -11 || Math.abs(z) == 3;
            k.set(x, 0, z, rim ? log(p, x, z) : d(Blocks.PODZOL));
            k.set(x, 1, z, rim ? AIR : d(Reg.NIGHT_BLOOM.get()));
        }
    }

    /** Прудик на юго-востоке террасы. */
    static boolean pond(int x, int z) {
        return dist(x - 7, z - 8) <= 2.6 && BuildMath.towerCell(x, z, 8) == 0;
    }

    /** Плющ по стволу: плети от карниза вниз. */
    private static void ivy(Kit k) {
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++)
                for (int part = 0; part < 2; part++) {
                    double r = part == 0 ? 6 : 7;
                    if (part == 1 && z < 0 && Math.abs(x) <= 4) continue; // крыльцо чистое
                    if (!Builds.outerRing(x, z, r) || k.noise(x, 100 + part, z) > 0.34) continue;
                    int y1 = part == 0 ? 22 - (int) (k.noise(x, 101, z) * 5) : 4, y0 = part == 0 ? Math.max(7, y1 - 4 - (int) (k.noise(x, 102, z) * 11)) : 2;
                    for (int y = y1; y >= y0; y--) {
                        if (!k.inside(x, y, z) || !k.get(x, y, z).isAir()) break;
                        BlockState vine = d(Blocks.VINE);
                        boolean any = false;
                        for (Direction dir : Direction.Plane.HORIZONTAL)
                            if (BuildMath.towerCell(x + dir.getStepX(), z + dir.getStepZ(), r) == 1
                                    && k.get(x + dir.getStepX(), y, z + dir.getStepZ()).isSolidRender(k.level, k.at(x, y, z))) {
                                vine = vine.setValue(VineBlock.getPropertyForFace(dir), true);
                                any = true;
                            }
                        if (any) k.set(x, y, z, vine);
                    }
                }
    }
}
