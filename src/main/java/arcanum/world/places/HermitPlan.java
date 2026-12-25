package arcanum.world.places;

import arcanum.core.Reg;
import arcanum.decor.SeatBlock;
import arcanum.underside.build.Kit;
import arcanum.world.PlacesOfPower;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.loot.LootTable;

import static arcanum.world.places.Site.*;

/**
 * Хижина отшельника (п. 4.141): кривой домик под крутой крышей, который прирос к старому дубу. Внутри — тигель над жаром, очаг,
 * книги и спальня под коньком, в погребе — друзы Шардита. Снаружи огород с пугалом, колодец и поленница.
 * План: фасад к −z, y 0 — пол; дом x −4…4, z −3…4.
 */
public final class HermitPlan {
    private HermitPlan() {}

    public static final int HALF = 12, TOP = 18, BELOW = 6;
    private static final ResourceKey<LootTable> LOOT = PlacesOfPower.Kind.HUT.loot();

    public static void build(Kit k, RandomSource loot) {
        yard(k);
        garden(k); // до крыши: иначе «земля» под свесом — сам свес, и грядки вырастут на нём
        cellar(k);
        walls(k);
        roof(k);
        chimney(k);
        rooms(k, loot);
        porch(k);
        oak(k);
    }

    // ---------- Кладка ----------

    private static BlockState cobble(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z);
        return d(n < 0.35 ? Blocks.MOSSY_COBBLESTONE : n < 0.55 ? Blocks.STONE_BRICKS : Blocks.COBBLESTONE);
    }

    /** Побелка: светлая, местами до камня. */
    private static BlockState plaster(Kit k, int x, int y, int z) {
        double n = k.noise(x, y, z);
        return d(n < 0.12 ? Blocks.DIORITE : n < 0.55 ? Blocks.MUSHROOM_STEM : Blocks.CALCITE);
    }

    private static BlockState beam(Direction.Axis axis) {
        return log(Blocks.STRIPPED_SPRUCE_LOG, axis);
    }

    // ---------- Двор ----------

    private static void yard(Kit k) {
        for (int x = -10; x <= 10; x++)
            for (int z = -11; z <= 9; z++) {
                double q = dist(x, z * 0.95) + k.noise(x, 3, z) * 1.2;
                if (q > 10.2) continue;
                k.clear(x, 1, z, x, 12, z);
                k.foundation(x, z, BELOW, d(Blocks.DIRT));
                double n = k.noise(x, 0, z);
                boolean path = z <= -4 && Math.abs(x - (z < -7 ? 1 : 0)) <= 1 && n < 0.86;
                k.set(x, 0, z, path ? d(n < 0.2 ? Blocks.MOSSY_COBBLESTONE : n < 0.34 ? Blocks.GRAVEL : Blocks.DIRT_PATH) : d(n > 0.93 ? Blocks.COARSE_DIRT : Blocks.GRASS_BLOCK));
                if (path || q > 9.6 || Math.abs(x) <= 5 && z >= -5 && z <= 5) continue;
                double g = k.noise(x, 1, z);
                if (g < 0.24) k.set(x, 1, z, g < 0.17 ? Blocks.SHORT_GRASS : g < 0.2 ? Blocks.FERN : g < 0.22 ? Blocks.OXEYE_DAISY : Blocks.CORNFLOWER);
            }
    }

    // ---------- Дом ----------

    private static void walls(Kit k) {
        for (int x = -4; x <= 4; x++)
            for (int z = -3; z <= 4; z++) {
                boolean ex = Math.abs(x) == 4, ez = z == -3 || z == 4;
                k.foundation(x, z, BELOW, d(Blocks.COBBLESTONE));
                k.set(x, 0, z, ex || ez ? cobble(k, x, 0, z) : d(k.noise(x, 0, z) < 0.2 ? Blocks.DARK_OAK_PLANKS : Blocks.SPRUCE_PLANKS));
                for (int y = 1; y <= 9; y++) {
                    int roof = 10 - Math.abs(x); // выше — уже крыша
                    if (y >= roof) break;
                    if (!ex && !ez) {
                        k.set(x, y, z, AIR);
                        continue;
                    }
                    BlockState s;
                    if (y == 1) s = cobble(k, x, y, z);
                    else if (ex && ez || ez && x == 0 && y > 4) s = beam(Direction.Axis.Y);
                    else if (y == 5) s = beam(ex ? Direction.Axis.Z : Direction.Axis.X);
                    else if (ex && z == 0 && y < 5) s = beam(Direction.Axis.Y);
                    else s = plaster(k, x, y, z);
                    k.set(x, y, z, s);
                }
            }
        // окна: два по фасаду, два сбоку, круглое — под коньком
        for (int s : new int[]{-1, 1}) {
            for (int y = 2; y <= 3; y++) k.set(s * 3, y, -3, Blocks.GLASS_PANE);
            k.set(s * 3, 4, -4, Kit.stairs(Blocks.SPRUCE_STAIRS, Direction.SOUTH, true)); // козырёк
            k.set(s * 3, 1, -4, leaves(s < 0 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES));
        }
        for (int y = 2; y <= 3; y++) for (int z = -2; z <= -1; z++) k.set(4, y, z, Blocks.GLASS_PANE);
        for (int z = 1; z <= 2; z++) k.set(4, 3, z, Blocks.GLASS_PANE);
        for (int y = 6; y <= 7; y++) k.set(0, y, -3, Blocks.YELLOW_STAINED_GLASS);
        for (int s : new int[]{-1, 1}) k.set(s, 7, 4, Blocks.GLASS_PANE);
        // ставни
        for (int s : new int[]{-1, 1}) for (int y = 2; y <= 3; y++) k.set(s * 2, y, -4, Blocks.SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.NORTH).setValue(TrapDoorBlock.OPEN, true));
        k.set(0, 1, -3, AIR);
        k.door(0, 1, -3, Blocks.SPRUCE_DOOR, Direction.SOUTH);
        k.set(0, 3, -3, beam(Direction.Axis.X));
        k.set(0, 4, -3, plaster(k, 0, 4, -3));
    }

    /** Крутая крыша коньком к фасаду; свесы, заплаты светлой ели и мох. */
    private static void roof(Kit k) {
        for (int z = -5; z <= 6; z++)
            for (int x = -6; x <= 6; x++) {
                int a = Math.abs(x), y = 10 - a;
                double n = k.noise(x, y, z);
                Block b = n < 0.07 ? Blocks.MOSSY_COBBLESTONE_STAIRS : n < 0.2 ? Blocks.SPRUCE_STAIRS : Blocks.DARK_OAK_STAIRS;
                k.clear(x, y, z, x, 12, z);
                if (a == 0) {
                    k.set(0, y, z, Blocks.DARK_OAK_PLANKS);
                    k.set(0, y + 1, z, z == -5 ? Kit.stairs(Blocks.DARK_OAK_STAIRS, Direction.NORTH, false) : Kit.slab(Blocks.DARK_OAK_SLAB, false)); // конёк задран над фасадом
                    continue;
                }
                k.set(x, y, z, Kit.stairs(b, x < 0 ? Direction.EAST : Direction.WEST, false));
                if ((z == -5 || z == 6) && a < 6) k.set(x, y - 1, z, Kit.stairs(Blocks.SPRUCE_STAIRS, x < 0 ? Direction.WEST : Direction.EAST, true)); // резная доска по краю
            }
        k.set(0, 9, -5, log(Blocks.STRIPPED_SPRUCE_LOG, Direction.Axis.Z));
        k.set(0, 8, -5, Kit.hanging(Blocks.LANTERN));
        for (int[] m : new int[][]{{-3, -2}, {-4, 2}, {2, 0}, {3, 3}, {-2, 5}}) k.set(m[0], 11 - Math.abs(m[0]), m[1], Blocks.MOSS_CARPET);
    }

    /** Очаг у левой стены и кирпичная труба; костёр наверху прячется за карнизом, видно только дым. */
    private static void chimney(Kit k) {
        for (int z = 0; z <= 2; z++) k.foundation(-5, z, BELOW, d(Blocks.COBBLESTONE));
        for (int y = 0; y <= 11; y++)
            for (int z = 0; z <= 2; z++) {
                if (y > 3 && z != 1) continue;
                k.set(-5, y, z, y < 3 ? cobble(k, -5, y, z) : d(Blocks.BRICKS));
            }
        for (int z : new int[]{0, 2}) {
            k.set(-5, 4, z, Kit.stairs(Blocks.BRICK_STAIRS, z == 0 ? Direction.SOUTH : Direction.NORTH, false));
            for (int y = 1; y <= 3; y++) k.set(-4, y, z, y == 3 ? d(Blocks.BRICKS) : cobble(k, -4, y, z));
        }
        k.set(-4, 0, 1, Blocks.BRICKS);
        k.set(-4, 1, 1, Kit.fire(Blocks.CAMPFIRE));
        k.set(-4, 2, 1, AIR);
        k.set(-4, 3, 1, Blocks.BRICKS);
        k.set(-3, 3, 1, Kit.slab(Blocks.SPRUCE_SLAB, false)); // полка над очагом
        k.set(-5, 12, 1, Kit.fire(Blocks.CAMPFIRE));
        for (Direction s : Direction.Plane.HORIZONTAL) // медный ободок вплотную к трубе: широкий карниз издали читался крестом
            k.set(-5 + s.getStepX(), 12, 1 + s.getStepZ(), Blocks.WAXED_WEATHERED_COPPER_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, s).setValue(TrapDoorBlock.OPEN, true));
    }

    private static void rooms(Kit k, RandomSource loot) {
        // тигель над жаром, рядом котёл с водой и рабочий угол
        k.set(-2, 0, 3, Blocks.MAGMA_BLOCK);
        k.set(-2, 1, 3, Reg.CRUCIBLE.get());
        k.set(-3, 1, 3, Blocks.BARREL);
        k.set(-3, 2, 3, wax(Blocks.CANDLE, 3));
        k.set(-3, 1, -2, Blocks.WATER_CAULDRON.defaultBlockState().setValue(BlockStateProperties.LEVEL_CAULDRON, 3));
        for (int x = 0; x <= 3; x++) for (int y = 1; y <= 2; y++) k.set(x, y, 3, x == 1 && y == 2 ? Blocks.CHISELED_BOOKSHELF : Blocks.BOOKSHELF);
        k.set(3, 1, 0, Blocks.CARTOGRAPHY_TABLE);
        k.set(3, 1, 1, Kit.facing(Blocks.LECTERN, Direction.WEST));
        k.set(3, 2, 0, Blocks.POTTED_FERN);
        k.set(3, 1, -2, Blocks.CRAFTING_TABLE);
        k.set(2, 1, 1, Kit.facing(Reg.MAGE_ARMCHAIR.get(), Direction.EAST).setValue(SeatBlock.COLOR, DyeColor.GREEN));
        rug(k, -2, -1, 0, 1, 1, DyeColor.GREEN);
        // балка с лампой; с настила свисают пучки трав
        for (int x = -3; x <= 3; x++) k.set(x, 5, -1, beam(Direction.Axis.X));
        k.set(-1, 4, -1, lamp(true));
        // спальня под коньком: настил над задней половиной, лестница сквозь него
        for (int x = -3; x <= 3; x++) for (int z = 1; z <= 3; z++) k.set(x, 5, z, k.noise(x, 5, z) < 0.25 ? Blocks.DARK_OAK_PLANKS : Blocks.SPRUCE_PLANKS);
        for (int y = 1; y <= 4; y++) k.set(1, y, 1, beam(Direction.Axis.Y));
        for (int y = 1; y <= 5; y++) k.set(1, y, 0, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        for (int[] h : new int[][]{{-3, 2}, {-1, 2}, {0, 2}, {2, 2}, {3, 2}}) if (k.noise(h[0], 4, h[1]) < 0.75) k.set(h[0], 4, h[1], Blocks.HANGING_ROOTS);
        BlockState bed = Blocks.GREEN_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        k.set(-1, 6, 2, bed.setValue(BedBlock.PART, BedPart.FOOT));
        k.set(-1, 6, 3, bed.setValue(BedBlock.PART, BedPart.HEAD));
        k.set(-2, 6, 3, Blocks.SPRUCE_PLANKS);
        k.set(-2, 7, 3, wax(Blocks.CANDLE, 2));
        k.chest(1, 6, 3, Direction.NORTH, LOOT, loot);
        k.set(2, 6, 3, Blocks.BOOKSHELF);
        k.set(0, 9, 2, candles(2));
    }

    /** Погреб: люк в углу, полки с припасами и друзы, что отшельник растил на известняке. */
    private static void cellar(Kit k) {
        for (int x = -2; x <= 4; x++)
            for (int z = -3; z <= 3; z++)
                for (int y = -6; y <= -1; y++) {
                    boolean in = x > -2 && x < 4 && z > -3 && z < 3 && y > -6 && y < -1;
                    k.set(x, y, z, in ? AIR : y == -6 ? d(k.noise(x, y, z) < 0.4 ? Blocks.GRAVEL : Blocks.PACKED_MUD) : cobble(k, x, y, z));
                }
        // земляная ниша с друзами
        String[] elements = Reg.SHARDITE.keySet().toArray(new String[0]);
        for (int i = 0; i < 3; i++) {
            int x = -1 + i * 2, z = 2;
            k.set(x, -5, z, Blocks.CALCITE);
            k.set(x, -4, z, Reg.SHARDITE.get(elements[(int) (k.noise(i, -4, 91) * elements.length) % elements.length]).get());
        }
        k.set(0, -5, 2, Kit.slab(Blocks.SPRUCE_SLAB, true));
        k.set(2, -5, 2, Kit.slab(Blocks.SPRUCE_SLAB, true));
        k.set(-1, -5, -2, Blocks.BARREL);
        k.set(-1, -4, -2, Blocks.BARREL);
        k.set(-1, -5, -1, Blocks.HAY_BLOCK);
        k.set(1, -3, 0, candles(2));
    }

    private static void porch(Kit k) {
        // люк и лестница в погреб — справа от двери
        for (int y = -5; y <= -1; y++) k.set(3, y, -1, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
        k.set(3, 0, -1, Blocks.SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.WEST).setValue(BlockStateProperties.HALF, net.minecraft.world.level.block.state.properties.Half.TOP));
        for (int x = -1; x <= 1; x++) for (int z = -5; z <= -4; z++) k.set(x, 0, z, Blocks.SPRUCE_PLANKS);
        k.set(-1, 1, -5, Kit.facing(Reg.MAGE_BENCH.get(), Direction.NORTH).setValue(SeatBlock.COLOR, DyeColor.BROWN));
    }

    /** Старый дуб в заднем правом углу: корни обнимают дом, крона накрывает конёк. */
    private static void oak(Kit k) {
        for (int y = -3; y <= 12; y++) {
            double r = Math.max(1.05, 1.95 - y * 0.07) + (y < 2 ? (2 - y) * 0.22 : 0), cx = 6.6 - y * 0.12, cz = 5.6 - y * 0.06;
            for (int x = 3; x <= 11; x++)
                for (int z = 2; z <= 10; z++)
                    if (dist(x - cx, z - cz) <= r && !(x <= 3 && z <= 3 && y >= 0 && y <= 9)) k.set(x, y, z, y > 1 && k.noise(x, y, z) < 0.06 ? Blocks.STRIPPED_OAK_WOOD : Blocks.OAK_WOOD);
        }
        limb(k, 7.5, 1, 6, 10, -1, 7.5, 0.9, 0.55, Blocks.OAK_WOOD);
        limb(k, 6.5, 1, 6.5, 5, -1, 9.5, 0.9, 0.55, Blocks.OAK_WOOD);
        limb(k, 7.5, 1, 4.5, 9.5, -1, 1.5, 0.8, 0.5, Blocks.OAK_WOOD);
        limb(k, 5.4, 11, 5, 1, 14, 6, 0.8, 0.5, Blocks.OAK_WOOD);
        limb(k, 5.6, 9, 5, 9.5, 12.5, 2, 0.8, 0.5, Blocks.OAK_WOOD);
        limb(k, 5.6, 10, 5.4, 8.5, 13.5, 8.5, 0.8, 0.5, Blocks.OAK_WOOD);
        limb(k, 5.2, 12, 4.8, 4, 15, 1.5, 0.8, 0.5, Blocks.OAK_WOOD);
        crown(k, 5, 15.2, 4.5, 4.4, 2.6, Blocks.OAK_LEAVES);
        crown(k, 0.5, 14.6, 6.5, 3.4, 2.1, Blocks.OAK_LEAVES);
        crown(k, 9, 13.3, 2, 3, 2, Blocks.OAK_LEAVES);
        crown(k, 8.4, 14.2, 8.2, 3.3, 2.1, Blocks.OAK_LEAVES);
        crown(k, 3.5, 15.6, 0.8, 3, 1.9, Blocks.OAK_LEAVES);
        // фонарь на ветке
        k.set(9, 11, 1, Blocks.OAK_WOOD);
        for (int y = 9; y <= 10; y++) k.set(9, y, 1, Blocks.CHAIN);
        k.set(9, 8, 1, lamp(true));
    }

    /** Огород с пугалом, колодец, поленница и остатки ограды; каждая вещь сама находит свою землю. */
    private static void garden(Kit k) {
        for (int x = 5; x <= 8; x++)
            for (int z = -7; z <= -4; z++) {
                int y = ground(k, x, z);
                if (y == NONE) continue;
                boolean bed = z % 2 == 0;
                k.set(x, y, z, bed ? d(Blocks.ROOTED_DIRT) : d(Blocks.DIRT_PATH));
                if (!bed) {
                    k.set(x, y + 1, z, AIR);
                    continue;
                }
                double n = k.noise(x, 2, z);
                k.set(x, y + 1, z, n < 0.35 ? Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 3) : n < 0.6 ? d(Reg.NIGHT_BLOOM.get()) : n < 0.75 ? d(Reg.PURITY_FLOWER.get()) : n < 0.9 ? d(Blocks.ALLIUM) : AIR);
            }
        onGround(k, 9, -5, d(Blocks.OAK_FENCE), d(Blocks.HAY_BLOCK), Kit.facing(Blocks.CARVED_PUMPKIN, Direction.WEST));
        onGround(k, 5, -3, d(Blocks.PUMPKIN));
        // колодец
        int w = ground(k, -7, -5);
        if (w != NONE) {
            for (int x = -8; x <= -6; x++)
                for (int z = -6; z <= -4; z++) {
                    boolean mid = x == -7 && z == -5;
                    for (int y = -3; y <= 0; y++) k.set(x, w + y, z, mid && y > -3 ? d(Blocks.WATER) : cobble(k, x, y, z));
                    k.set(x, w + 1, z, mid ? AIR : x != -7 && z != -5 ? d(Blocks.COBBLESTONE_WALL) : k.noise(x, 1, z) < 0.5 ? Kit.slab(Blocks.MOSSY_COBBLESTONE_SLAB, false) : Kit.slab(Blocks.COBBLESTONE_SLAB, false));
                }
            for (int z : new int[]{-6, -4}) for (int y = 2; y <= 3; y++) for (int x : new int[]{-8, -6}) k.set(x, w + y, z, Blocks.OAK_FENCE);
            for (int x = -8; x <= -6; x++) for (int z = -6; z <= -4; z++) k.set(x, w + (x == -7 ? 5 : 4), z, x == -7 ? Kit.slab(Blocks.DARK_OAK_SLAB, false) : Kit.stairs(Blocks.DARK_OAK_STAIRS, x < -7 ? Direction.EAST : Direction.WEST, false));
            k.set(-7, w + 4, -5, log(Blocks.STRIPPED_SPRUCE_LOG, Direction.Axis.Z));
            k.set(-7, w + 3, -5, Blocks.CHAIN);
        }
        // поленница под свесом и чурбак
        for (int z = 3; z <= 5; z++) {
            onGround(k, -6, z, log(Blocks.OAK_LOG, Direction.Axis.X), log(z == 4 ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG, Direction.Axis.X));
            onGround(k, -7, z, log(Blocks.OAK_LOG, Direction.Axis.X));
        }
        onGround(k, -8, 1, log(Blocks.STRIPPED_OAK_LOG, Direction.Axis.Y));
        // ограда с проломами
        int px = 0, pz = -9;
        for (int i = 1; i <= 120; i++) {
            double a = Math.toRadians(i * 3);
            int x = (int) Math.round(Math.sin(a) * 9.2), z = (int) Math.round(-Math.cos(a) * 9.2);
            if (x == px && z == pz) continue;
            boolean gap = Math.abs(x) <= 2 && z < 0 || x > 3 && z > 1 || k.noise(i / 11, 5, 7) < 0.3; // проломы пролётами, а не через столбик
            if (!gap) {
                if (x != px && z != pz) onGround(k, px, z, d(Blocks.OAK_FENCE)); // наискось жерди не сцепились бы
                onGround(k, x, z, d(i % 8 == 0 ? Blocks.MOSSY_COBBLESTONE_WALL : Blocks.OAK_FENCE));
            }
            px = x;
            pz = z;
        }
        onGround(k, 3, -9, d(Blocks.OAK_FENCE), d(Blocks.OAK_FENCE), d(Blocks.LANTERN));
    }
}
