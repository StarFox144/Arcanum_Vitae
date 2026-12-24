package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.machine.MachineBlockEntity.Status;
import arcanum.machine.OreCallerBlockEntity;
import arcanum.machine.logic.RigMath;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.function.Consumer;

import static arcanum.test.MachineGameTests.build;
import static arcanum.test.MachineGameTests.count;
import static arcanum.test.MachineGameTests.end;
import static arcanum.test.MachineGameTests.run;
import static arcanum.test.MachineGameTests.yard;

/** Рудный зов (п. 4.134). Машина слышит 25 на 25 блоков, поэтому у каждого теста свой пакет: чужих руд рядом нет. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class CallerGameTests {
    private CallerGameTests() {}

    /** Глыба руды в кубе породы 3×3×3. */
    private static BlockPos vein(ServerLevel level, BlockPos at, Block ore, Block rock) {
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) level.setBlock(p, (p.equals(at) ? ore : rock).defaultBlockState(), 2);
        return at;
    }

    private static void clear(ServerLevel level, BlockPos... veins) {
        for (BlockPos v : veins) for (BlockPos p : BlockPos.betweenClosed(v.offset(-1, -1, -1), v.offset(1, 1, 1))) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
    }

    /** Верхняя жила первой, руда выходит целым блоком, на её месте порода; руда за краем слышимого остаётся. */
    @GameTest(template = "empty", batch = "caller1")
    public static void callerPullsOre(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        BlockPos near = vein(level, at.offset(3, -6, 2), Blocks.IRON_ORE, Blocks.STONE), deep = vein(level, at.offset(-RigMath.RADIUS, -14, RigMath.RADIUS), Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.DEEPSLATE),
                far = vein(level, at.offset(RigMath.RADIUS + 1, -5, 0), Blocks.GOLD_ORE, Blocks.STONE);
        var be = (OreCallerBlockEntity) build(helper, at, Reg.ORE_CALLER.get());
        ChunkAura.drain(level, at, 100000); // run гоняет машину внутри одного такта: попади он на зарядку, эфир набрался бы из ауры
        run(be, 60);
        helper.assertTrue(near.equals(be.target()) && be.status() == Status.NO_ETHER && be.depth() == 6, "без эфира: " + be.target() + " " + be.status());
        be.add(100);
        run(be, RigMath.time(3, 6) + 4);
        helper.assertTrue(count(be.output(), Items.IRON_ORE) == 1 && level.getBlockState(near).is(Blocks.STONE), "железо: " + count(be.output(), Items.IRON_ORE) + ", на его месте " + level.getBlockState(near) + ", " + be.status());
        run(be, RigMath.time(4.5f, 14) + 60);
        helper.assertTrue(count(be.output(), Items.DEEPSLATE_DIAMOND_ORE) == 1 && level.getBlockState(deep).is(Blocks.DEEPSLATE), "алмаз: " + count(be.output(), Items.DEEPSLATE_DIAMOND_ORE) + ", " + level.getBlockState(deep) + ", " + be.status());
        helper.assertTrue(level.getBlockState(far).is(Blocks.GOLD_ORE), "достала руду за краем");
        clear(level, near, deep, far);
        end(helper, at);
        helper.succeed();
    }

    /** Образцы: слиток, самоцвет и сырой металл называют свою руду; чужая остаётся в земле; без образцов идёт всё. Воронка образцов не кладёт. */
    @GameTest(template = "empty", batch = "caller2")
    public static void callerObeysSamples(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        BlockPos lapis = vein(level, at.offset(0, -5, 0), Blocks.LAPIS_ORE, Blocks.STONE), emerald = vein(level, at.offset(4, -10, -4), Blocks.EMERALD_ORE, Blocks.STONE);
        var be = (OreCallerBlockEntity) build(helper, at, Reg.ORE_CALLER.get());
        be.add(100);
        for (Item good : List.of(Items.RAW_IRON, Items.IRON_INGOT, Items.EMERALD, Items.LAPIS_LAZULI, Items.REDSTONE, Items.DIAMOND_ORE, Items.QUARTZ, Items.COAL, Reg.ASH_IRON_INGOT.get()))
            helper.assertTrue(be.accepts(new ItemStack(good)), "не образец: " + good);
        for (Item bad : List.of(Items.STICK, Items.STONE, Items.BRICK, Items.APPLE)) helper.assertTrue(!be.accepts(new ItemStack(bad)), "лишний образец: " + bad);
        helper.assertTrue(be.io().insertItem(0, new ItemStack(Items.EMERALD), false).getCount() == 1, "воронка положила образец");
        be.input().setStackInSlot(0, new ItemStack(Items.EMERALD));
        run(be, RigMath.time(3, 10) + 60);
        helper.assertTrue(count(be.output(), Items.EMERALD_ORE) == 1 && level.getBlockState(lapis).is(Blocks.LAPIS_ORE), "изумрудов " + count(be.output(), Items.EMERALD_ORE) + ", " + be.status() + " " + be.ore());
        run(be, 500);
        helper.assertTrue(be.status() == Status.DRY && count(be.input(), Items.EMERALD) == 1, "порода пуста, а машина: " + be.status() + " " + be.ore());
        be.input().setStackInSlot(0, ItemStack.EMPTY);
        run(be, RigMath.time(3, 5) + 40);
        helper.assertTrue(count(be.output(), Items.LAPIS_ORE) == 1 && level.getBlockState(lapis).is(Blocks.STONE), "без образцов: " + count(be.output(), Items.LAPIS_ORE) + ", " + be.status());
        clear(level, lapis, emerald);
        end(helper, at);
        helper.succeed();
    }

    /** Чужую землю машина не трогает: запретили ломать — руда на месте, а зовёт она следующую жилу. */
    @GameTest(template = "empty", batch = "caller3")
    public static void callerRespectsProtection(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        BlockPos closed = vein(level, at.offset(0, -5, 0), Blocks.COPPER_ORE, Blocks.STONE), open = vein(level, at.offset(-5, -9, 3), Blocks.COAL_ORE, Blocks.STONE);
        var be = (OreCallerBlockEntity) build(helper, at, Reg.ORE_CALLER.get());
        be.add(100);
        Consumer<BlockEvent.BreakEvent> guard = e -> {
            if (e.getPos().equals(closed) && e.getPlayer() instanceof FakePlayer) e.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, guard);
        try {
            run(be, RigMath.time(3, 5) + RigMath.time(3, 9) + 80);
        } finally {
            NeoForge.EVENT_BUS.unregister(guard);
        }
        helper.assertTrue(level.getBlockState(closed).is(Blocks.COPPER_ORE) && count(be.output(), Items.COPPER_ORE) == 0, "забрала запретное: " + level.getBlockState(closed));
        helper.assertTrue(count(be.output(), Items.COAL_ORE) == 1 && level.getBlockState(open).is(Blocks.STONE), "дальше не пошла: " + be.target() + " " + be.status());
        clear(level, closed, open);
        end(helper, at);
        helper.succeed();
    }
}
