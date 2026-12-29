package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.decor.SeatBlock;
import arcanum.decor.ShowBlockEntity;
import arcanum.underside.build.Builds;
import arcanum.underside.build.Palette;
import arcanum.underside.build.UndersideBuildPiece;
import arcanum.underside.build.UndersideBuildPiece.Part;
import arcanum.underside.logic.BuildMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Комнаты построек Изнанки (п. 4.162): мебель на месте и нигде не загораживает дорогу к сундукам, постели и лестнице. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class RoomGameTests {
    private RoomGameTests() {}

    private static UndersideBuildPiece build(GameTestHelper helper, Part part, Palette p, BlockPos rel, int rot, long seed, int variant) {
        var piece = new UndersideBuildPiece(part, p, helper.absolutePos(rel), rot, seed, variant);
        piece.build(helper.getLevel(), piece.getBoundingBox(), RandomSource.create(seed));
        return piece;
    }

    private static void wipe(ServerLevel level, UndersideBuildPiece piece) {
        var b = piece.getBoundingBox();
        for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()))
            if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
        // вещи с полок и витрин
        for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, net.minecraft.world.phys.AABB.of(b).inflate(4))) e.discard();
    }

    /** Сквозь клетку можно пройти: пусто, дверь или что-то не выше ковра. */
    private static boolean open(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof DoorBlock) return true;
        VoxelShape c = s.getCollisionShape(level, p);
        return c.isEmpty() || c.max(Direction.Axis.Y) <= 0.13;
    }

    /** На клетке можно стоять в полный рост; ступени и полублоки под ногами считаются полом. */
    private static boolean stand(ServerLevel level, BlockPos p) {
        if (!open(level, p) || !open(level, p.above())) return false;
        BlockState below = level.getBlockState(p.below());
        VoxelShape c = below.getCollisionShape(level, p.below());
        return !c.isEmpty() && c.max(Direction.Axis.Y) >= 0.5 && c.max(Direction.Axis.Y) <= 1;
    }

    /** Все клетки, куда игрок дойдёт от start пешком: на блок вверх — только по ступеням, вниз — не больше двух. */
    private static Set<BlockPos> walk(ServerLevel level, UndersideBuildPiece piece, BlockPos start) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        if (stand(level, start)) queue.add(start);
        seen.add(start);
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            for (Direction d : Direction.Plane.HORIZONTAL)
                for (int dy = 1; dy >= -2; dy--) {
                    BlockPos q = p.relative(d).above(dy);
                    if (!piece.getBoundingBox().isInside(q) || seen.contains(q) || !stand(level, q)) continue;
                    if (dy == 1) {
                        BlockState step = level.getBlockState(q.below());
                        if (!(step.getBlock() instanceof StairBlock || step.getBlock() instanceof SlabBlock) || !open(level, p.above(2))) continue;
                    }
                    if (dy < 0 && !(open(level, p.relative(d)) && open(level, p.relative(d).above()))) continue;
                    seen.add(q.immutable());
                    queue.add(q.immutable());
                }
        }
        return seen;
    }

    private static boolean reached(Set<BlockPos> seen, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL)
            for (int dy = -1; dy <= 1; dy++) if (seen.contains(p.relative(d).above(dy))) return true;
        return false;
    }

    /** До каждого сундука с добычей и каждой постели можно дойти; возвращает, сколько сундуков в постройке. */
    private static int reachable(GameTestHelper helper, UndersideBuildPiece piece, Set<BlockPos> seen, String name) {
        ServerLevel level = helper.getLevel();
        int[] chests = {0};
        each(piece, p -> {
            boolean chest = level.getBlockEntity(p) instanceof ChestBlockEntity;
            boolean want = chest || level.getBlockState(p).getBlock() instanceof BedBlock || level.getBlockState(p).is(Reg.TELESCOPE.get());
            if (chest) chests[0]++;
            if (want) helper.assertTrue(reached(seen, p) || chestNextToBed(level, seen, p), name + ": не дойти до " + level.getBlockState(p).getBlock() + " в " + plan(piece, p));
            return false;
        });
        return chests[0];
    }

    /** Изголовье кровати может стоять в углу: хватит подхода к изножью. */
    private static boolean chestNextToBed(ServerLevel level, Set<BlockPos> seen, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getBlock() instanceof BedBlock && reached(seen, p.relative(BedBlock.getConnectedDirection(s)));
    }

    private static String plan(UndersideBuildPiece piece, BlockPos p) {
        BlockPos o = p.subtract(piece.center());
        int[] r = BuildMath.rotate(o.getX(), o.getZ(), 4 - piece.rot());
        return r[0] + " " + o.getY() + " " + r[1];
    }

    private static int each(UndersideBuildPiece piece, Predicate<BlockPos> what) {
        var b = piece.getBoundingBox();
        int c = 0;
        for (BlockPos p : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) if (what.test(p.immutable())) c++;
        return c;
    }

    /** Десять домов — по два ремесла на край, короткие и длинные, с трубой и без: постель, скамья, ковёр, полки с вещами, проход. */
    @GameTest(template = "empty", batch = "underside_rooms_house", timeoutTicks = 100)
    public static void houseRooms(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int i = 0;
        for (Palette p : Palette.UNDERSIDE)
            for (int craft = 0; craft < 2; craft++) {
                int variant = craft * 4 | (i + craft) % 4;
                var h = build(helper, Part.HOUSE, p, new BlockPos(1 + i % 5 * 18, 90, 1 + i / 5 * 18), i % 4, 4000 + i, variant);
                String name = "дом " + p + " " + variant;
                var seen = walk(level, h, h.at(0, 1, -Builds.houseHalf(variant) - 1));
                helper.assertTrue(reachable(helper, h, seen, name) == 1, name + ": один сундук");
                helper.assertTrue(each(h, q -> level.getBlockState(q).is(Reg.MAGE_BENCH.get())) == Builds.houseHalf(variant) - 2, name + ": скамья у стола");
                helper.assertTrue(each(h, q -> level.getBlockState(q).is(Reg.STARRY_RUG.get())) >= 9, name + ": ковёр");
                helper.assertTrue(each(h, q -> level.getBlockState(q).is(Reg.WALL_SHELF.get()) && level.getBlockEntity(q) instanceof ShowBlockEntity be && be.filled() == 3) == 3,
                        name + ": три полки с вещами");
                wipe(level, h);
                i++;
            }
        helper.succeed();
    }

    /** Башни обеих кровель во всех краях: три-четыре этажа, на каждый можно подняться, у стен есть чем заняться. */
    @GameTest(template = "empty", batch = "underside_rooms_tower", timeoutTicks = 100)
    public static void towerRooms(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int i = 0;
        for (Palette p : Palette.UNDERSIDE) {
            int variant = i | (i & 1) << 2;
            var t = build(helper, Part.TOWER, p, new BlockPos(1 + i * 20, 90, 1), i % 4, 4100 + i, variant);
            String name = "башня " + p + " " + variant;
            var seen = walk(level, t, t.at(0, 1, -5));
            helper.assertTrue(reachable(helper, t, seen, name) == 2, name + ": два сундука");
            int h = Builds.towerHeight(t.seed());
            for (int f : BuildMath.towerFloors(h)) for (int[] c : new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}})
                helper.assertTrue(seen.contains(t.at(c[0], f + 1, c[1])), name + ": вокруг лестницы на полу " + f + " не обойти");
            wipe(level, t);
            i++;
        }
        helper.succeed();
    }

    /** Замок: от ворот — в донжон до самого шпиля, на стену и во все четыре угловые башни; четыре сундука на своих местах. */
    @GameTest(template = "empty", batch = "underside_rooms_castle", timeoutTicks = 200)
    public static void castleRooms(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (Palette p : List.of(Palette.ASH, Palette.MIRE)) {
            var c = build(helper, Part.CASTLE, p, new BlockPos(1, 90, 1), p.ordinal() % 4, 4200 + p.ordinal(), 0);
            String name = "замок " + p;
            var seen = walk(level, c, c.at(0, 1, -16));
            helper.assertTrue(reachable(helper, c, seen, name) == 4, name + ": четыре сундука");
            helper.assertTrue(level.getBlockState(c.at(0, 2, 10)).is(Reg.MAGE_ARMCHAIR.get()) && seen.contains(c.at(0, 2, 9)), name + ": к трону можно подойти");
            helper.assertTrue(seen.contains(c.at(0, 19, 5)), name + ": комната в шпиле");
            for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1})
                for (int y : new int[]{1, 7, 13}) helper.assertTrue(seen.contains(c.at(14 * sx + 2, y, 14 * sz)) || seen.contains(c.at(14 * sx - 2, y, 14 * sz)),
                        name + ": угловая башня " + sx + " " + sz + ", пол " + (y - 1));
            helper.assertTrue(each(c, q -> level.getBlockState(q).getBlock() instanceof SeatBlock) >= 30, name + ": есть где сесть");
            wipe(level, c);
        }
        helper.succeed();
    }
}
