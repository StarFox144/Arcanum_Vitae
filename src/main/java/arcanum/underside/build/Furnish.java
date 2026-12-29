package arcanum.underside.build;

import arcanum.core.Reg;
import arcanum.decor.MovingBlock;
import arcanum.decor.SeatBlock;
import arcanum.decor.ShowBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.WoolCarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

/** Мебель мага (п. 4.128) в планах построек: сразу сросшаяся, повёрнутая и окрашенная в цвет палитры (п. 4.162). */
public final class Furnish {
    private Furnish() {}

    /** Цвет палитры — по её ковру. */
    public static DyeColor color(Palette p) {
        return p.carpet.get() instanceof WoolCarpetBlock c ? c.getColor() : DyeColor.BLUE;
    }

    /** Блок этого цвета: wool, bed и другие цветные семейства. */
    public static Block dyed(DyeColor c, String kind) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(c.getName() + "_" + kind));
    }

    public static BlockState armchair(Palette p, Direction look) {
        return Kit.facing(Reg.MAGE_ARMCHAIR.get(), look).setValue(SeatBlock.COLOR, color(p));
    }

    /** Скамья на n мест; (x, z) — левое место для сидящего, дальше — вправо от него. */
    public static void bench(Kit k, Palette p, int x, int y, int z, Direction look, int n) {
        BlockState s = Kit.facing(Reg.MAGE_BENCH.get(), look).setValue(SeatBlock.COLOR, color(p));
        Direction right = look.getClockWise();
        for (int i = 0; i < n; i++)
            k.set(x + right.getStepX() * i, y, z + right.getStepZ() * i, s.setValue(SeatBlock.Bench.LEFT, i > 0).setValue(SeatBlock.Bench.RIGHT, i < n - 1));
    }

    /** Где лежит ковёр: кайма идёт по краю этого множества клеток. */
    public interface Cells {
        boolean at(int x, int z);
    }

    /** Звёздный ковёр цвета палитры на клетках из прямоугольника (x0, z0)–(x1, z1), которые есть в cells. */
    public static void rug(Kit k, Palette p, int x0, int z0, int x1, int z1, int y, Cells cells) {
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++) {
                if (!cells.at(x, z)) continue;
                BlockState s = Reg.STARRY_RUG.get().defaultBlockState().setValue(SeatBlock.COLOR, color(p));
                for (Direction d : Direction.Plane.HORIZONTAL)
                    s = s.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d), cells.at(x + d.getStepX(), z + d.getStepZ()));
                k.set(x, y, z, s);
            }
    }

    public static void rug(Kit k, Palette p, int x0, int z0, int x1, int z1, int y) {
        rug(k, p, x0, z0, x1, z1, y, (x, z) -> x >= x0 && x <= x1 && z >= z0 && z <= z1);
    }

    /** Кровать цвета палитры: изножье в (x, z), изголовье — на клетку дальше в сторону head. */
    public static void bed(Kit k, Palette p, int x, int y, int z, Direction head) {
        BlockState s = dyed(color(p), "bed").defaultBlockState().setValue(BedBlock.FACING, head);
        k.set(x, y, z, s.setValue(BedBlock.PART, BedPart.FOOT));
        k.set(x + head.getStepX(), y, z + head.getStepZ(), s.setValue(BedBlock.PART, BedPart.HEAD));
    }

    /** Эфирная люстра под потолком (ceiling — y блоков потолка). */
    public static void chandelier(Kit k, int x, int ceiling, int z, boolean lit) {
        k.set(x, ceiling - 1, z, Reg.ETHER_CHANDELIER.get().defaultBlockState().setValue(MovingBlock.LIT, lit));
    }

    public static void candles(Kit k, int x, int y, int z, int count, boolean lit) {
        k.set(x, y, z, Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, count).setValue(MovingBlock.LIT, lit));
    }

    /** Фонарь на цепи: сам он на y, цепь — до потолка. */
    public static void lamp(Kit k, Palette p, int x, int y, int z, int ceiling) {
        for (int c = y + 1; c < ceiling; c++) k.set(x, c, z, Blocks.CHAIN);
        k.set(x, y, z, Kit.hanging(p.lantern.get()));
    }

    /** Витрина, полка или аквариум с вещами. */
    public static void show(Kit k, int x, int y, int z, BlockState state, ItemLike... items) {
        k.set(x, y, z, state);
        if (k.inside(x, y, z) && k.level.getBlockEntity(k.at(x, y, z)) instanceof ShowBlockEntity be)
            for (int i = 0; i < items.length && i < be.items().size(); i++) be.items().set(i, new ItemStack(items[i]));
    }

    /** Полка на стене за клеткой, лицом в look. */
    public static void shelf(Kit k, int x, int y, int z, Direction look, ItemLike... items) {
        show(k, x, y, z, Kit.facing(Reg.WALL_SHELF.get(), look), items);
    }

    /** Столешница. */
    public static BlockState table(Palette p) {
        return Kit.slab(p.plankSlab.get(), true);
    }
}
