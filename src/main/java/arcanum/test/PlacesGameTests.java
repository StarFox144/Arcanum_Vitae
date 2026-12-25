package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.core.Reg;
import arcanum.world.PlacesOfPower;
import arcanum.world.PlacesOfPower.Kind;
import arcanum.world.places.CirclePlan;
import arcanum.world.places.ObservatoryPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Старые места силы (п. 4.141): в Хижине можно дойти до тигля, спальни и погреба, в Круге — до алтаря, а в обсерватории —
 * заплыть в затопленный зал, подняться в кабинет и не утонуть там. Каждое место проверяется во всех четырёх поворотах.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class PlacesGameTests {
    private PlacesGameTests() {}

    /** Построить место в небе (или в воде), проверить и убрать — по очереди на каждый поворот и разные зёрна. */
    private static void each(GameTestHelper helper, Kind kind, Consumer<PlacesOfPower.MagicPiece> check) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).above(70);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level.getChunk((c.getX() >> 4) + x, (c.getZ() >> 4) + z);
        for (int rot = 0; rot < 4; rot++) {
            var piece = new PlacesOfPower.MagicPiece(kind, c, rot, 41410L + rot * 7919L);
            BoundingBox box = piece.getBoundingBox();
            fill(level, box, 1, kind == Kind.OBSERVATORY ? Blocks.WATER : Blocks.AIR);
            for (int x = box.minX(); x <= box.maxX(); x++) for (int z = box.minZ(); z <= box.maxZ(); z++) level.setBlock(new BlockPos(x, c.getY(), z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            piece.build(level, box, RandomSource.create(4141 + rot));
            for (BlockPos p : BlockPos.betweenClosed(box.minX() - 1, box.minY() - 1, box.minZ() - 1, box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1)) {
                if (box.isInside(p)) continue;
                BlockState s = level.getBlockState(p);
                helper.assertTrue(s.isAir() || s.is(Blocks.WATER), "блок за пределами места: " + p.subtract(c) + " " + s);
            }
            check.accept(piece);
            fill(level, box, 1, Blocks.AIR);
        }
        level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(c).inflate(40)).forEach(net.minecraft.world.entity.Entity::discard);
    }

    private static void fill(ServerLevel level, BoundingBox b, int more, Block with) {
        for (BlockPos p : BlockPos.betweenClosed(b.minX() - more, b.minY() - more, b.minZ() - more, b.maxX() + more, b.maxY() + more, b.maxZ() + more))
            if (!level.getBlockState(p).is(with)) level.setBlock(p, with.defaultBlockState(), 2 | 16);
    }

    private static boolean open(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() || s.getBlock() instanceof DoorBlock || s.getBlock() instanceof TrapDoorBlock || s.getBlock() instanceof LadderBlock;
    }

    private static boolean ladder(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).getBlock() instanceof LadderBlock || level.getBlockState(p).getBlock() instanceof TrapDoorBlock;
    }

    private static boolean feet(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return open(level, p) || s.getBlock() instanceof StairBlock || s.getBlock() instanceof SlabBlock || s.getCollisionShape(level, p).max(Direction.Axis.Y) <= 0.5;
    }

    private static boolean stand(ServerLevel level, BlockPos p) {
        return feet(level, p) && open(level, p.above()) && (!open(level, p) || !open(level, p.below()) || ladder(level, p) || ladder(level, p.below()) || wet(level, p));
    }

    private static boolean wet(ServerLevel level, BlockPos p) {
        return !level.getFluidState(p).isEmpty();
    }

    /** Куда можно дойти: шагом, по лестницам и вплавь. */
    private static Set<BlockPos> walk(ServerLevel level, BlockPos from, BoundingBox box) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        seen.add(from);
        next.add(from);
        while (!next.isEmpty()) {
            BlockPos p = next.poll();
            for (Direction d : Direction.values()) for (int dy = -1; dy <= 1; dy++) {
                if (d.getAxis().isVertical() && (dy != 0 || !ladder(level, p) && !ladder(level, p.relative(d)) && !(wet(level, p) && wet(level, p.relative(d))))) continue;
                BlockPos q = p.relative(d).above(dy);
                if (seen.contains(q) || !box.isInside(q) || !stand(level, q)) continue;
                if (dy > 0 && !open(level, p.above(2)) || dy < 0 && !open(level, q.above(2))) continue;
                seen.add(q);
                next.add(q);
            }
        }
        return seen;
    }

    private static boolean near(Set<BlockPos> way, BlockPos p) {
        for (Direction d : Direction.values()) for (int dy = -1; dy <= 1; dy++) if (way.contains(p.relative(d).above(dy))) return true;
        return false;
    }

    private static BlockPos find(ServerLevel level, BoundingBox box, Block what) {
        for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) if (level.getBlockState(p).is(what)) return p.immutable();
        return null;
    }

    private static BlockPos start(GameTestHelper helper, PlacesOfPower.MagicPiece piece, int x, int z) {
        for (int y = 3; y >= -2; y--) if (stand(helper.getLevel(), piece.at(x, y, z))) return piece.at(x, y, z);
        helper.fail("у входа негде стоять");
        return null;
    }

    private static int shards(ServerLevel level, BoundingBox box, Set<Block> kinds, Set<BlockPos> way) {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()))
            for (var s : Reg.SHARDITE.values()) if (level.getBlockState(p).is(s.get()) && (way == null || near(way, p))) {
                n++;
                kinds.add(s.get());
            }
        return n;
    }

    @GameTest(template = "empty", batch = "site_hut", timeoutTicks = 200)
    public static void hutRoomsReachable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        each(helper, Kind.HUT, piece -> {
            BoundingBox box = piece.getBoundingBox();
            Set<BlockPos> way = walk(level, start(helper, piece, 0, -8), box);
            BlockPos pot = find(level, box, Reg.CRUCIBLE.get());
            helper.assertTrue(pot != null && level.getBlockState(pot.below()).is(Blocks.MAGMA_BLOCK) && near(way, pot), "к тиглю над жаром не подойти, клеток " + way.size());
            BlockPos chest = find(level, box, Blocks.CHEST);
            helper.assertTrue(chest != null && level.getBlockEntity(chest) instanceof ChestBlockEntity ch && Kind.HUT.loot().equals(ch.getLootTable()), "сундука отшельника нет");
            helper.assertTrue(near(way, chest) && chest.getY() > pot.getY() + 3, "по лестнице в спальню не подняться: сундук " + chest.subtract(piece.center()));
            helper.assertTrue(shards(level, box, new HashSet<>(), way) == 3, "до друз в погребе не добраться");
            helper.assertTrue(find(level, box, Blocks.GREEN_BED) != null, "кровати нет");
        });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "site_circle", timeoutTicks = 200)
    public static void circleStandsAroundNode(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        each(helper, Kind.CIRCLE, piece -> {
            BoundingBox box = piece.getBoundingBox();
            BlockPos heart = piece.at(0, 1, 0);
            helper.assertTrue(level.getBlockState(heart).is(Reg.NODE_STONE.get()), "на алтаре — Узловой камень");
            Set<BlockPos> way = walk(level, start(helper, piece, 0, -12), box);
            helper.assertTrue(near(way, heart), "сквозь ворота к алтарю не пройти, клеток " + way.size());
            Set<Block> kinds = new HashSet<>();
            int n = shards(level, box, kinds, null);
            helper.assertTrue(n == CirclePlan.INNER && kinds.size() == n, "шесть друз, все разные: " + n + ", видов " + kinds.size());
            int tall = 0; // столбы, что достают до перекладин
            for (int x = -11; x <= 11; x++) for (int z = -11; z <= 11; z++) if (Math.hypot(x, z) > 6 && !level.getBlockState(piece.at(x, 5, z)).isAir()) tall++;
            helper.assertTrue(tall >= 12, "стоячих камней мало: " + tall);
            var be = (PlacesOfPower.NodeStoneBlockEntity) level.getBlockEntity(heart);
            AuraNode node = be.awaken(level);
            helper.assertTrue(node != null && node.getY() > heart.getY() + 2 && level.noCollision(node), "узел силы висит над алтарём");
            node.discard();
        });
        helper.succeed();
    }

    /** Воздух кабинета нигде не касается воды сбоку или сверху: иначе она хлынула бы внутрь. */
    @GameTest(template = "empty", batch = "site_observatory", timeoutTicks = 200)
    public static void observatoryKeepsDry(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        each(helper, Kind.OBSERVATORY, piece -> {
            BoundingBox box = piece.getBoundingBox();
            Set<BlockPos> dry = new HashSet<>();
            ArrayDeque<BlockPos> next = new ArrayDeque<>();
            BlockPos from = piece.at(2, ObservatoryPlan.DRY + 2, 2);
            helper.assertTrue(level.getBlockState(from).isAir(), "в кабинете сухо: " + level.getBlockState(from));
            dry.add(from);
            next.add(from);
            while (!next.isEmpty()) {
                BlockPos p = next.poll();
                for (Direction d : Direction.values()) {
                    BlockPos q = p.relative(d);
                    if (wet(level, q)) helper.assertTrue(d == Direction.DOWN, "течь у " + p.subtract(piece.center()) + " со стороны " + d);
                    else if (!level.getBlockState(q).isCollisionShapeFullBlock(level, q) && !level.getBlockState(q).is(Blocks.GLASS) && dry.add(q)) next.add(q);
                }
                helper.assertTrue(dry.size() < 3000, "воздух ушёл наружу");
            }
            helper.assertTrue(dry.size() > 250, "кабинет тесный: " + dry.size());
            Set<BlockPos> way = walk(level, start(helper, piece, 0, -9), box);
            BlockPos chest = find(level, box, Blocks.CHEST);
            helper.assertTrue(chest != null && dry.contains(chest) && near(way, chest), "к сундуку не подняться, клеток " + way.size());
            for (int y = 1; y <= 4; y++) helper.assertTrue(wet(level, piece.at(1, y, 1)), "нижний зал затоплен, а на высоте " + y + " — " + level.getBlockState(piece.at(1, y, 1)));
        });
        helper.succeed();
    }
}
