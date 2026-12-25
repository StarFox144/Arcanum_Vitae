package arcanum.world.places;

import arcanum.core.Reg;
import arcanum.decor.MovingBlock;
import arcanum.decor.SeatBlock;
import arcanum.underside.build.Kit;
import arcanum.world.PlacesOfPower;
import arcanum.world.places.logic.CryptMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Склеп безумного мага (п. 4.140). Над землёй — ротонда лунного мрамора с проломленным куполом и портиком, вокруг старые
 * могилы. Под ней колодец в 24 блока: лестница вьётся вдоль стен, посередине висят свечи. Внизу коридор с рунами-ловушками,
 * келья мага и келья его опытов, дальше — круглый зал: стены в книгах, спираль на полу, над ней кружат оторванные полки,
 * а в самой середине стоит пюпитр с гримуаром. Размеры — {@link CryptMath}.
 */
public final class CryptPlan {
    private CryptPlan() {}

    private static final int F = -CryptMath.DEPTH, HZ = CryptMath.HALL_Z;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final ResourceKey<LootTable> LOOT = PlacesOfPower.Kind.CRYPT.loot();

    public static void build(Kit k, RandomSource loot) {
        grounds(k);
        rotunda(k);
        portico(k);
        well(k);
        corridor(k);
        study(k, loot);
        lab(k, loot);
        hall(k, loot);
        graves(k);
    }

    private static BlockState d(Block b) {
        return b.defaultBlockState();
    }

    // ---------- Кладка ----------

    /** Лунный мрамор наверху: у земли он темнее, местами в трещинах и мху. */
    private static BlockState marble(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z), age = 0.2 - y * 0.018;
        if (n < age * 0.5) return d(Blocks.MOSSY_STONE_BRICKS);
        if (n < age) return d(Blocks.STONE_BRICKS);
        return d(n > 0.86 ? Reg.MOON_MARBLE.get() : Reg.MOON_MARBLE_BRICKS.get());
    }

    /** Тёмная кладка подземелья. */
    private static BlockState dark(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z);
        return d(n < 0.12 ? Blocks.CRACKED_DEEPSLATE_BRICKS : n < 0.2 ? Blocks.DEEPSLATE_TILES : Blocks.DEEPSLATE_BRICKS);
    }

    private static BlockState candles(int count) {
        return Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, count).setValue(MovingBlock.LIT, true);
    }

    private static BlockState wax(Block candle, int count) {
        return candle.defaultBlockState().setValue(CandleBlock.CANDLES, count).setValue(CandleBlock.LIT, true);
    }

    private static BlockState skull(int turn) {
        return Blocks.SKELETON_SKULL.defaultBlockState().setValue(SkullBlock.ROTATION, Math.floorMod(turn, 16));
    }

    private static BlockState shelf(double n) {
        return d(n < 0.05 ? Blocks.COBWEB : n < 0.4 ? Reg.VEILWOOD_BOOKSHELF.get() : n < 0.55 ? Blocks.CHISELED_BOOKSHELF : Blocks.BOOKSHELF);
    }

    private static double dist(double x, double z) {
        return Math.sqrt(x * x + z * z);
    }

    /** Сторона, в которую смотрит внутренняя грань клетки (x, z) круга с серединой (0, 0). */
    private static Direction inward(int x, int z) {
        return Math.abs(x) >= Math.abs(z) ? (x > 0 ? Direction.WEST : Direction.EAST) : (z > 0 ? Direction.NORTH : Direction.SOUTH);
    }

    // ---------- Над землёй ----------

    private static void grounds(Kit k) {
        int r = 10;
        for (int x = -r; x <= r; x++)
            for (int z = CryptMath.FRONT + 1; z <= r; z++) {
                double q = dist(x, z);
                boolean porch = Math.abs(x) <= 6 && z <= -8;
                if (q > 9.4 && !porch) continue;
                k.clear(x, 1, z, x, CryptMath.TOP, z);
                k.foundation(x, z, 6, d(Blocks.STONE_BRICKS));
                double n = k.noise(x, 0, z);
                k.set(x, 0, z, q <= 7.4 ? d(n < 0.14 ? Blocks.DEEPSLATE_TILES : Blocks.POLISHED_DEEPSLATE) : marble(k, x, 0, z));
            }
    }

    private static void rotunda(Kit k) {
        for (int x = -10; x <= 10; x++)
            for (int z = -10; z <= 10; z++) {
                double q = dist(x, z), a = CryptMath.angle(x, z);
                if (q > 9.6) continue;
                // восемь пилястр; между ними высокие окна, спереди — вход
                double o = a - Math.round(a / 45) * 45, arc = Math.toRadians(o) * q;
                int side = (int) (Math.round(a / 45) % 8);
                double p = a - (Math.floor(a / 45) + 0.5) * 45, parc = Math.abs(Math.toRadians(p) * q);
                for (int y = 1; y < CryptMath.TOP; y++) {
                    int c = CryptMath.rotunda(y, q);
                    if (c == 1) {
                        if (CryptMath.gap(y, a, k.noise(x, y, z))) continue;
                        if (y > CryptMath.ROTUNDA_WALL) {
                            boolean rib = parc < 0.75 && q > 2.4;
                            k.set(x, y, z, rib ? d(Reg.MOON_MARBLE_BRICKS.get()) : d(Reg.ARCANE_SHINGLES.get()));
                            continue;
                        }
                        if (side == 0 && Math.abs(x) <= 1 && z < 0 && y <= 4) continue; // вход
                        if (side != 0 && Math.abs(arc) < 0.8 && y >= 2 && y <= 5) {
                            if (y < 5 && k.noise(side, 0, 77) < 0.55 + y * 0.05) continue; // стёкла выбиты
                            k.set(x, y, z, Blocks.PURPLE_STAINED_GLASS);
                            continue;
                        }
                        k.set(x, y, z, parc < 0.8 ? d(Reg.MOON_MARBLE_PILLAR.get()) : y == CryptMath.ROTUNDA_WALL ? d(Reg.CHISELED_MOON_MARBLE.get()) : marble(k, x, y, z));
                    } else if (c == 0 && q <= 9.35) {
                        // цоколь и карниз
                        if (y == CryptMath.ROTUNDA_WALL && !CryptMath.gap(8, a, k.noise(x, y, z))) k.set(x, y, z, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), inward(x, z), true));
                        else if (y == 1 && !(Math.abs(x) <= 2 && z < 0)) k.set(x, y, z, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), inward(x, z), false));
                    }
                }
            }
        // арка входа
        for (int s : new int[]{-1, 1}) for (int z = -8; z <= -7; z++) k.set(s, 4, z, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), s < 0 ? Direction.WEST : Direction.EAST, true));
        // обломки купола снаружи, под проломом
        for (int[] b : new int[][]{{9, 6, 1}, {10, 7, 0}, {8, 8, 0}, {11, 5, 0}, {10, 4, 1}}) {
            int y = ground(k, b[0], b[1]);
            if (y == Integer.MIN_VALUE) continue;
            k.set(b[0], y + 1, b[1], b[2] == 1 ? d(Reg.ARCANE_SHINGLES.get()) : Kit.stairs(Reg.ARCANE_SHINGLE_STAIRS.get(), Direction.from2DDataValue(b[0] + b[1]), false));
        }
        // плющ в проломе и на задней стене
        vines(k, 6, 7, 5, 3, Direction.SOUTH);
        vines(k, -3, 8, 6, 5, Direction.NORTH);
        vines(k, 3, 9, 5, 3, Direction.NORTH);
        // внутри: свечи у стен, урны и паутина
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(67.5 + 75 * i);
            int x = (int) Math.round(Math.sin(a) * 6.2), z = (int) Math.round(-Math.cos(a) * 6.2);
            k.set(x, 1, z, i % 2 == 0 ? d(Blocks.DECORATED_POT) : wax(Blocks.PURPLE_CANDLE, 3));
        }
        // перила вокруг колодца; проём — у верхней площадки
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++)
                if (Math.max(Math.abs(x), Math.abs(z)) == 4 && !(x <= -2 && z == -4) && !(z <= -2 && x == -4)) k.set(x, 1, z, Reg.MOON_MARBLE_BRICK_WALL.get());
    }

    /** Лозы вниз по стене: клетка (x, z) — снаружи, блок — с противоположной стороны от facing. */
    private static void vines(Kit k, int x, int z, int top, int length, Direction facing) {
        for (int i = 0; i < length; i++) {
            int y = top - i;
            if (!k.inside(x, y, z) || !k.get(x, y, z).isAir()) return;
            Direction at = facing.getOpposite();
            if (!k.near(x + at.getStepX(), y, z + at.getStepZ(), 0) || k.get(x + at.getStepX(), y, z + at.getStepZ()).isAir()) return;
            k.set(x, y, z, Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(at), true));
        }
    }

    /** Портик: четыре колонны, одна сломана, и треугольный фронтон. */
    private static void portico(Kit k) {
        BlockState brick = d(Reg.MOON_MARBLE_BRICKS.get());
        for (int x : new int[]{-5, -2, 2, 5}) {
            boolean broken = x == 5;
            k.set(x, 1, -12, Reg.CHISELED_MOON_MARBLE.get());
            for (int y = 2; y <= (broken ? 3 : 5); y++) k.set(x, y, -12, Reg.MOON_MARBLE_PILLAR.get());
            if (broken) k.set(x, 4, -12, Kit.slab(Reg.MOON_MARBLE_SLAB.get(), false));
        }
        for (int x = -6; x <= 3; x++)
            for (int z = -13; z <= -8; z++) {
                if (dist(x, z) <= CryptMath.ROTUNDA_R) continue;
                boolean front = z == -13;
                if (x == 3 && k.noise(x, 6, z) < 0.5) continue; // край у сломанной колонны обвалился
                k.set(x, 6, z, front ? Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), Direction.SOUTH, true) : brick);
                int slope = 9 - Math.max(0, (Math.abs(x) + 1) / 2); // двускатная крыша
                for (int y = 7; y <= slope; y++) {
                    boolean top = y == slope;
                    if (top && z > -13) k.set(x, y, z, x == 0 ? d(Reg.ARCANE_SHINGLES.get()) : Kit.stairs(Reg.ARCANE_SHINGLE_STAIRS.get(), x < 0 ? Direction.EAST : Direction.WEST, false));
                    else if (z == -12) k.set(x, y, z, brick);
                }
            }
        k.set(0, 7, -12, Reg.CHISELED_MOON_MARBLE.get());
        // упавший барабан колонны и обломок фронтона
        k.set(7, 1, -11, Reg.MOON_MARBLE_PILLAR.get().defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.X));
        k.set(6, 1, -10, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), Direction.EAST, false));
        for (int s : new int[]{-1, 1}) k.set(3 * s, 1, -10, wax(Blocks.PURPLE_CANDLE, s < 0 ? 3 : 2));
        k.set(0, 5, -10, Reg.MAGE_LAMP.get().defaultBlockState().setValue(LanternBlock.HANGING, true));
    }

    /** Верх земли у клетки: первый твёрдый блок от y 5 вниз; {@code MIN_VALUE} — вне своего чанка или обрыв. */
    private static int ground(Kit k, int x, int z) {
        if (!k.inside(x, 0, z)) return Integer.MIN_VALUE;
        for (int y = 5; y >= -5; y--) {
            BlockState s = k.get(x, y, z);
            if (!s.isAir() && !s.canBeReplaced() && !s.is(net.minecraft.tags.BlockTags.LEAVES)) return s.getFluidState().isEmpty() ? y : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /** Старые могилы: камень и холмик; каждая клетка сама находит свою землю. */
    private static void graves(Kit k) {
        int[][] at = {{-11, -8, 0}, {-13, -3, 1}, {-11, 2, 2}, {11, -9, 3}, {13, -4, 1}, {12, 1, 0}, {-9, 8, 3}, {3, 12, 2}};
        for (int[] g : at) {
            int y = ground(k, g[0], g[1]);
            if (y != Integer.MIN_VALUE) {
                if (g[2] == 0) {
                    k.set(g[0], y + 1, g[1], Reg.CHISELED_MOON_MARBLE.get());
                    k.set(g[0], y + 2, g[1], Kit.slab(Reg.MOON_MARBLE_SLAB.get(), false));
                } else if (g[2] == 1) k.set(g[0], y + 1, g[1], Reg.MOON_MARBLE_BRICK_WALL.get());
                else if (g[2] == 2) k.set(g[0], y + 1, g[1], Kit.stairs(Blocks.MOSSY_STONE_BRICK_STAIRS, Direction.SOUTH, false));
                else {
                    k.set(g[0], y + 1, g[1], Blocks.MOSSY_STONE_BRICK_WALL);
                    k.set(g[0], y + 2, g[1], skull(8));
                }
            }
            for (int i = 1; i <= 2; i++) {
                int m = ground(k, g[0], g[1] - i);
                if (m == Integer.MIN_VALUE) continue;
                k.set(g[0], m, g[1] - i, i == 1 ? Blocks.PODZOL : Blocks.COARSE_DIRT);
                if (i == 2 && g[2] % 2 == 0) k.set(g[0], m + 1, g[1] - i, g[2] == 0 ? wax(Blocks.PURPLE_CANDLE, 1) : d(Blocks.WITHER_ROSE));
            }
        }
    }

    // ---------- Колодец ----------

    private static void well(Kit k) {
        for (int x = -5; x <= 5; x++)
            for (int z = -5; z <= 5; z++) {
                int m = Math.max(Math.abs(x), Math.abs(z));
                for (int y = F - 1; y <= (m <= 3 ? 0 : -1); y++) {
                    if (m > 3) {
                        boolean band = Math.floorMod(y, 6) == 0; // светлый пояс каждые шесть блоков
                        k.set(x, y, z, m == 4 && band ? d(Reg.MOON_MARBLE_BRICKS.get()) : dark(k, x, y, z));
                    } else k.set(x, y, z, y > F ? AIR : y == F ? d(k.noise(x, y, z) < 0.15 ? Blocks.DEEPSLATE_TILES : Blocks.POLISHED_DEEPSLATE) : dark(k, x, y, z));
                }
            }
        // верхняя площадка — продолжение пола ротонды
        for (int x = -3; x <= -2; x++) for (int z = -3; z <= -2; z++) k.set(x, 0, z, Blocks.POLISHED_DEEPSLATE);
        BlockState edge = d(Reg.MOON_MARBLE_BRICKS.get());
        Direction[] up = {Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH};
        for (int s = 0; s < CryptMath.SIDES; s++) {
            for (int j = 0; j < CryptMath.STEPS; j++) {
                CryptMath.Step t = CryptMath.step(s, j);
                BlockState stair = Kit.stairs(Blocks.POLISHED_DEEPSLATE_STAIRS, up[t.dir()], false);
                k.set(t.ax(), t.y(), t.az(), stair);
                k.set(t.bx(), t.y(), t.bz(), stair);
                k.set(t.px(), t.y(), t.pz(), edge);
                k.set(t.px(), t.y() + 1, t.pz(), edge);
            }
            int[] c = CryptMath.landing(s);
            int y = -CryptMath.STEPS * (s + 1);
            if (y > F) for (int i = 2; i <= 3; i++) for (int j = 2; j <= 3; j++) k.set(c[0] * i, y, c[1] * j, Blocks.POLISHED_DEEPSLATE);
            // ниша в стене над серединой марша
            CryptMath.Step mid = CryptMath.step(s, 1);
            int nx = Integer.signum(mid.bx()) * 4, nz = Integer.signum(mid.bz()) * 4, ny = mid.y() + 2;
            k.set(nx, ny + 1, nz, AIR);
            k.set(nx, ny, nz, s % 3 == 0 ? wax(Blocks.PURPLE_CANDLE, 3) : s % 3 == 1 ? skull(mid.dir() * 4) : wax(Blocks.CANDLE, 2));
        }
        // свечи висят прямо в воздухе посреди колодца
        for (int y = 3, i = 0; y > F + 3; y -= 4, i++) k.set(0, y, 0, candles(2 + i % 3));
        k.set(0, F + 1, 0, Blocks.DECORATED_POT);
    }

    // ---------- Коридор и кельи ----------

    private static void corridor(Kit k) {
        for (int z = 4; z <= 14; z++) {
            boolean arch = z == 5 || z == 9 || z == 13;
            for (int x = -2; x <= 2; x++)
                for (int y = F - 1; y <= F + 5; y++) {
                    if (z < 6 && Math.abs(x) == 2) continue; // стена колодца уже стоит
                    boolean in = Math.abs(x) <= 1 && y > F && y <= F + 4;
                    k.set(x, y, z, in ? AIR : y == F ? d(k.noise(x, y, z) < 0.2 ? Blocks.CRACKED_DEEPSLATE_TILES : Blocks.POLISHED_DEEPSLATE) : dark(k, x, y, z));
                }
            if (arch) for (int s : new int[]{-1, 1}) {
                k.set(s, F + 4, z, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), s < 0 ? Direction.WEST : Direction.EAST, true));
                for (int y = F + 1; y <= F + 4; y++) k.set(2 * s, y, z, Reg.MOON_MARBLE_PILLAR.get());
            }
        }
        for (int[] r : new int[][]{{0, 6}, {-1, 8}, {1, 10}, {0, 12}}) k.set(r[0], F, r[1], Reg.TRAP_RUNE.get());
        k.set(0, F + 4, 7, candles(3));
        k.set(0, F + 4, 11, candles(2));
        k.set(-1, F + 4, 6, Blocks.COBWEB);
        k.set(1, F + 4, 12, Blocks.COBWEB);
    }

    /** Пустая комната: x от x0 до x1, z 7..11, высотой 4, дверь в коридор на z 9... */
    private static void room(Kit k, int sign) {
        for (int i = 2; i <= 8; i++)
            for (int z = 5; z <= 12; z++)
                for (int y = F - 1; y <= F + 5; y++) {
                    int x = sign * i;
                    boolean in = i >= 3 && i <= 7 && z >= 6 && z <= 11 && y > F && y <= F + 4;
                    if (i == 2 && !(z >= 7 && z <= 8 && y > F && y <= F + 2)) continue; // стена коридора; в ней дверь
                    if (i <= 5 && z <= 5) continue; // стена колодца
                    k.set(x, y, z, in || i == 2 ? AIR : y == F ? d(sign < 0 ? Reg.VEILWOOD_PLANKS.get() : Blocks.DEEPSLATE_TILES) : dark(k, x, y, z));
                }
        for (int z = 7; z <= 8; z++) k.set(2 * sign, F, z, Blocks.POLISHED_DEEPSLATE);
    }

    /** Келья мага: книги до потолка, кресло, ковёр — и вторая такая же комната, вверх ногами. */
    private static void study(Kit k, RandomSource loot) {
        room(k, -1);
        for (int z = 6; z <= 11; z++) for (int y = F + 1; y <= F + 4; y++) k.set(-7, y, z, shelf(k.noise(-7, y, z)));
        for (int x = -6; x <= -5; x++) for (int y = F + 1; y <= F + 3; y++) k.set(x, y, 11, shelf(k.noise(x, y, 11)));
        for (int x = -5; x <= -4; x++) for (int z = 8; z <= 9; z++) {
            BlockState s = Reg.STARRY_RUG.get().defaultBlockState().setValue(SeatBlock.COLOR, DyeColor.PURPLE);
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                int nx = x + dir.getStepX(), nz = z + dir.getStepZ();
                s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(dir), nx >= -5 && nx <= -4 && nz >= 8 && nz <= 9);
            }
            k.set(x, F + 1, z, s);
        }
        k.set(-3, F + 1, 11, Kit.facing(Reg.MAGE_ARMCHAIR.get(), Direction.NORTH).setValue(SeatBlock.COLOR, DyeColor.PURPLE));
        k.chest(-6, F + 1, 6, Direction.SOUTH, LOOT, loot);
        k.set(-5, F + 1, 6, Kit.facing(Blocks.LECTERN, Direction.SOUTH));
        k.set(-4, F + 1, 11, wax(Blocks.PURPLE_CANDLE, 4));
        k.set(-3, F + 1, 6, Blocks.DECORATED_POT);
        // отражение на потолке: стол со стульями
        k.set(-4, F + 4, 9, Blocks.DARK_OAK_FENCE);
        k.set(-4, F + 3, 9, Kit.slab(Blocks.DARK_OAK_SLAB, true));
        k.set(-4, F + 4, 8, Kit.stairs(Blocks.DARK_OAK_STAIRS, Direction.NORTH, true));
        k.set(-4, F + 4, 10, Kit.stairs(Blocks.DARK_OAK_STAIRS, Direction.SOUTH, true));
        k.set(-6, F + 4, 8, candles(3));
    }

    /** Келья опытов: рассадник Шепчущих, сквернь и друзы. */
    private static void lab(Kit k, RandomSource loot) {
        room(k, 1);
        for (int x = 3; x <= 7; x++) for (int z = 6; z <= 11; z++) if (k.noise(x, F, z) < 0.35) k.set(x, F, z, Reg.BLIGHTGLASS_BLOCK.get());
        k.set(5, F + 1, 9, Blocks.SPAWNER);
        if (k.inside(5, F + 1, 9) && k.level.getBlockEntity(k.at(5, F + 1, 9)) instanceof SpawnerBlockEntity sp) sp.setEntityId(Reg.WHISPERER.get(), loot);
        k.chest(7, F + 1, 11, Direction.NORTH, LOOT, loot);
        k.set(7, F + 1, 6, Blocks.CAULDRON);
        k.set(6, F + 1, 6, Reg.BLIGHTGLASS_CLUSTER.get());
        k.set(7, F + 1, 9, Reg.BLIGHTGLASS_CLUSTER.get());
        k.set(3, F + 1, 11, Blocks.BONE_BLOCK);
        k.set(3, F + 2, 11, skull(6));
        k.set(4, F + 1, 11, wax(Blocks.PURPLE_CANDLE, 2));
        k.set(7, F + 4, 7, Blocks.COBWEB);
        k.set(3, F + 4, 11, Blocks.COBWEB);
        k.set(6, F + 4, 9, candles(2));
    }

    // ---------- Зал ----------

    private static void hall(Kit k, RandomSource loot) {
        for (int x = -CryptMath.HALF_X; x <= CryptMath.HALF_X; x++)
            for (int dz = -CryptMath.HALF_X; dz <= CryptMath.HALF_X; dz++) {
                double q = dist(x, dz), a = CryptMath.angle(x, dz);
                int z = HZ + dz;
                for (int h = -1; h <= 16; h++) {
                    int c = CryptMath.hall(h, q), y = F + h;
                    if (c == 0) continue;
                    if (c == 2) k.set(x, y, z, AIR);
                    else if (h == 0) k.set(x, y, z, floor(k, x, dz, q));
                    else if (h < 0) k.set(x, y, z, dark(k, x, y, z));
                    else if (h > CryptMath.HALL_WALL) k.set(x, y, z, vault(k, x, y, z, q, a));
                    else k.set(x, y, z, wall(k, x, h, dz, q, a));
                }
            }
        for (int i = 0; i < CryptMath.PILLARS; i++) pillar(k, i);
        // вход из коридора
        for (int z = 11; z <= 15; z++)
            for (int x = -1; x <= 1; x++) {
                for (int y = F + 1; y <= F + 4; y++) k.set(x, y, z, AIR);
                k.set(x, F, z, x == 0 && z == 12 ? d(Reg.TRAP_RUNE.get()) : d(Blocks.POLISHED_DEEPSLATE));
            }
        for (int s : new int[]{-1, 1}) {
            k.set(s, F + 4, 13, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), s < 0 ? Direction.WEST : Direction.EAST, true));
            k.set(s, F + 4, 15, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), s < 0 ? Direction.WEST : Direction.EAST, true));
        }
        niches(k, loot);
        shelvesAdrift(k);
        k.set(0, F + CryptMath.HALL_WALL + (int) CryptMath.DOME, HZ, Reg.ETHER_CHANDELIER.get().defaultBlockState().setValue(MovingBlock.LIT, true));
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(60 * i);
            k.set((int) Math.round(Math.sin(a) * 6.5), F + 6 + i % 2, HZ + (int) Math.round(-Math.cos(a) * 6.5), candles(3 + i % 2));
            k.set((int) Math.round(Math.sin(a) * 11), F + 5 - i % 2, HZ + (int) Math.round(-Math.cos(a) * 11), candles(4)); // у стен, между колоннами
        }
        k.set(0, F + 1, HZ, Reg.MAD_LECTERN.get().defaultBlockState().setValue(MadLecternBlock.FACING, Direction.NORTH));
    }

    private static BlockState floor(Kit k, int x, int dz, double q) {
        double n = k.noise(x, F, HZ + dz);
        if (q > 11.4) return d(n < 0.2 ? Blocks.CRACKED_DEEPSLATE_TILES : Blocks.DEEPSLATE_TILES);
        if (CryptMath.spiral(x, dz)) return d(Blocks.POLISHED_DEEPSLATE);
        return d(q < 2.2 ? Reg.MOON_MARBLE.get() : n < 0.1 ? Blocks.CALCITE : n > 0.8 ? Reg.MOON_MARBLE.get() : Reg.MOON_MARBLE_BRICKS.get());
    }

    /** Свод: короткие рёбра от колонн держат светлое кольцо, в нём — ночное небо со звёздами. До середины рёбра не доходят: крест. */
    private static BlockState vault(Kit k, int x, int y, int z, double q, double a) {
        double o = a - 30 - Math.round((a - 30) / 60) * 60, n = k.noise(x, y, z);
        if (q > SKY + 1.2 && Math.abs(Math.toRadians(o) * q) < 0.9 || q > SKY && q <= SKY + 1.2) return d(Reg.MOON_MARBLE_BRICKS.get());
        if (q <= SKY) return d(n < 0.045 ? Reg.LUMINITE_BLOCK.get() : n < 0.1 ? Blocks.AMETHYST_BLOCK : Reg.ARCANE_SHINGLES.get());
        return d(n < 0.05 ? Blocks.AMETHYST_BLOCK : n < 0.3 ? Blocks.DEEPSLATE_TILES : Reg.ARCANE_SHINGLES.get());
    }

    /** Радиус неба в своде зала. */
    private static final double SKY = 6.6;

    /** Пролёты: чётные — книжные стены, нечётные — ниши, шестой — большая ниша напротив входа. */
    private static BlockState wall(Kit k, int x, int h, int dz, double q, double a) {
        int bay = CryptMath.bay(a), y = F + h, z = HZ + dz;
        double off = Math.abs(CryptMath.off(a, q));
        if (h == CryptMath.HALL_WALL) return d(Reg.MOON_MARBLE_BRICKS.get());
        if (q <= CryptMath.HALL_R + 1.1) {
            if (off > 2.5) return d(Reg.MOON_MARBLE_PILLAR.get());
            if (bay == 6 && off <= 1.6 && h <= 4) return AIR;
            if (bay % 2 == 1 && off <= 1.3 && h >= 1 && h <= 3) return AIR;
            if (bay % 2 == 0 && bay != 0 && bay != 6) return shelf(k.noise(x, y, z));
        }
        if (bay == 6 && off <= 1.6 && h <= 4) return q <= CryptMath.HALL_R + 2 ? d(h >= 2 ? Blocks.PURPLE_STAINED_GLASS : Reg.MOON_MARBLE_BRICKS.get()) : d(Reg.LUMINITE_BLOCK.get());
        return dark(k, x, y, z);
    }

    private static void pillar(Kit k, int i) {
        int[] p = CryptMath.pillar(i);
        int broken = CryptMath.broken(i);
        for (int dx = 0; dx < 2; dx++)
            for (int dz = 0; dz < 2; dz++) {
                int x = p[0] + dx, z = HZ + p[1] + dz;
                double q = dist(x, p[1] + dz);
                int top = broken > 0 ? broken - (dx + dz) % 2 : 14;
                for (int h = 1; h <= top && CryptMath.hall(h, q) == 2; h++)
                    k.set(x, F + h, z, h == 1 || h == CryptMath.HALL_WALL ? d(Reg.CHISELED_MOON_MARBLE.get()) : d(Reg.MOON_MARBLE_PILLAR.get()));
            }
        if (broken > 0) {
            // обломки — у стены, чтобы не мешать бою
            int sx = Integer.signum(p[0]), sz = Integer.signum(p[1]);
            k.set(p[0] + (sx > 0 ? 2 : -1), F + 1, HZ + p[1] + (sz > 0 ? 0 : 1), Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), Direction.NORTH, false));
            return;
        }
        // капитель под пятой свода
        for (int dx = -1; dx <= 2; dx++)
            for (int dz = -1; dz <= 2; dz++) {
                boolean ex = dx < 0 || dx > 1, ez = dz < 0 || dz > 1;
                if (ex == ez) continue;
                int x = p[0] + dx, z = HZ + p[1] + dz;
                if (CryptMath.hall(CryptMath.HALL_WALL, dist(x, p[1] + dz)) != 2) continue;
                k.set(x, F + CryptMath.HALL_WALL, z, Kit.stairs(Reg.MOON_MARBLE_BRICK_STAIRS.get(), ex ? (dx < 0 ? Direction.EAST : Direction.WEST) : dz < 0 ? Direction.SOUTH : Direction.NORTH, true));
            }
    }

    private static void niches(Kit k, RandomSource loot) {
        for (int bay = 1; bay < CryptMath.BAYS; bay++) {
            double a = Math.toRadians(bay * 30);
            if (bay == 6) {
                k.chest(0, F + 1, HZ + 13, Direction.NORTH, LOOT, loot);
                for (int s : new int[]{-1, 1}) k.set(s, F + 1, HZ + 13, wax(Blocks.PURPLE_CANDLE, 4));
                continue;
            }
            if (bay % 2 == 0) continue;
            int x = (int) Math.round(Math.sin(a) * 13), dz = (int) Math.round(-Math.cos(a) * 13);
            int what = bay / 2 % 3;
            k.set(x, F + 1, HZ + dz, what == 0 ? d(Reg.CHISELED_MOON_MARBLE.get()) : what == 1 ? d(Blocks.DECORATED_POT) : wax(Blocks.CANDLE, 4));
            if (what == 0) k.set(x, F + 2, HZ + dz, skull((int) Math.round(bay * 30 / 22.5)));
        }
        for (int bay = 2; bay < CryptMath.BAYS; bay += 2) {
            if (bay == 6) continue;
            double a = Math.toRadians(bay * 30 + 9);
            k.set((int) Math.round(Math.sin(a) * 11.6), F + 1, HZ + (int) Math.round(-Math.cos(a) * 11.6), wax(Blocks.PURPLE_CANDLE, 1 + bay % 4));
        }
    }

    /** Полки, сорванные со стен безумием, висят под сводом. */
    private static void shelvesAdrift(Kit k) {
        int[][] at = {{5, 8, -4}, {6, 8, -4}, {6, 9, -4}, {-6, 9, -2}, {-6, 9, -3}, {-3, 8, 7}, {-4, 8, 7}, {-4, 9, 7}, {4, 10, 4}, {5, 10, 4}, {-5, 10, 3}};
        for (int[] p : at) if (CryptMath.hall(p[1], dist(p[0], p[2])) == 2) k.set(p[0], F + p[1], HZ + p[2], (p[0] + p[1]) % 3 == 0 ? Reg.VEILWOOD_BOOKSHELF.get() : Blocks.BOOKSHELF);
    }

    /** Мировая точка пюпитра — середина арены. */
    public static BlockPos lectern(Kit k) {
        return k.at(0, F + 1, HZ);
    }
}
