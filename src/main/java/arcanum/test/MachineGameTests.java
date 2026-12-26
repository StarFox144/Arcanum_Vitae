package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.logistics.EssenceHandler;
import arcanum.logistics.EssenceJarBlockEntity;
import arcanum.logistics.JarData;
import arcanum.machine.MachineBlock;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineBlockEntity.Status;
import arcanum.machine.MachineKind;
import arcanum.machine.Machines;
import arcanum.machine.logic.MachineMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.Optional;

/** Большие машины (п. 4.132): установка и слом, помол и плавка, воронки и сундук, трубки, эфир, красный камень, сохранение. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class MachineGameTests {
    private MachineGameTests() {}

    static final int UP = 60;

    private static void force(ServerLevel level, BlockPos at, boolean on) {
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) ArcanumGameTests.hold(level, (at.getX() >> 4) + x, (at.getZ() >> 4) + z, on);
    }

    /** Площадка 13×13 в небе над тестом; возвращает место хозяина машины, лицом на юг. */
    /** Земля без эфира: шаги теста идут в одном такте игры, и попади он на такт зарядки, машина пила бы из чанка на каждом шаге. */
    private static void dry(ServerLevel level, BlockPos c) {
        for (int x = -6; x <= 6; x += 6) for (int z = -6; z <= 6; z += 6) {
            BlockPos p = c.offset(x, 0, z);
            arcanum.aura.ChunkAura.set(level, p, arcanum.aura.ChunkAura.get(level, p).withEther(0));
        }
    }

    static BlockPos yard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).offset(0, UP, 0);
        force(level, c, true);
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) {
            level.setBlock(c.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 0; y <= 6; y++) level.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        dry(level, c);
        return c;
    }

    static MachineBlockEntity build(GameTestHelper helper, BlockPos at, MachineBlock block) {
        ServerLevel level = helper.getLevel();
        var state = block.defaultBlockState().setValue(MachineBlock.FACING, Direction.SOUTH);
        level.setBlock(at, state, Block.UPDATE_ALL);
        block.setPlacedBy(level, at, state, null, ItemStack.EMPTY);
        MachineBlockEntity be = Machines.at(level, at);
        helper.assertTrue(be != null, "машина не встала");
        return be;
    }

    static void end(GameTestHelper helper, BlockPos at) {
        ServerLevel level = helper.getLevel();
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) for (int y = -1; y <= 6; y++) level.setBlock(at.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(16)).forEach(Entity::discard);
        force(level, at, false);
    }

    static int count(ItemStackHandler h, Item item) {
        int n = 0;
        for (int i = 0; i < h.getSlots(); i++) if (h.getStackInSlot(i).is(item)) n += h.getStackInSlot(i).getCount();
        return n;
    }

    static void run(MachineBlockEntity be, int ticks) {
        for (int i = 0; i < ticks; i++) be.serverTick();
    }

    static ResourceLocation e(String id) {
        return ArcanumMod.rl(id);
    }

    /** Предмет ставит всю постройку, без места не ставится; ломаешь угол — рушится целиком и отдаёт один предмет и всё, что внутри. */
    @GameTest(template = "empty")
    public static void machineStandsAndFalls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 3.5, 180, 0);
        ItemStack s = new ItemStack(Reg.ETHER_FURNACE_ITEM.get());
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        BlockHitResult hit = new BlockHitResult(Vec3.atBottomCenterOf(at), Direction.UP, at.below(), false);
        level.setBlock(at.offset(1, 3, -2), Blocks.STONE.defaultBlockState(), 2);
        p.gameMode.useItemOn(p, level, s, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(s.getCount() == 1 && Machines.at(level, at) == null, "машина встала в занятое место");
        level.setBlock(at.offset(1, 3, -2), Blocks.AIR.defaultBlockState(), 2);
        p.gameMode.useItemOn(p, level, s, InteractionHand.MAIN_HAND, hit);
        MachineBlockEntity be = Machines.at(level, at);
        helper.assertTrue(s.isEmpty() && be != null && be.facing() == Direction.SOUTH, "машина не встала");
        int parts = 0;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-1, 0, -2), at.offset(1, 3, 0))) {
            if (level.getBlockState(q).is(Reg.MACHINE_PART.get())) parts++;
            helper.assertTrue(Machines.at(level, q) == be, "клетка " + q.subtract(at) + " не знает хозяина");
        }
        helper.assertTrue(parts == 35, "частей " + parts);
        be.input().setStackInSlot(0, new ItemStack(Items.RAW_GOLD, 7));
        level.destroyBlock(at.offset(-1, 2, -2), true);
        int left = 0;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-1, 0, -2), at.offset(1, 3, 0))) if (!level.getBlockState(q).isAir()) left++;
        int own = 0, gold = 0;
        for (ItemEntity i : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(8))) {
            if (i.getItem().is(Reg.ETHER_FURNACE_ITEM.get())) own += i.getItem().getCount();
            if (i.getItem().is(Items.RAW_GOLD)) gold += i.getItem().getCount();
        }
        helper.assertTrue(left == 0 && own == 1 && gold == 7, "осталось клеток " + left + ", выпало машин " + own + ", золота " + gold);
        end(helper, at);
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        helper.succeed();
    }

    /** Жернова: из сырого железа порций больше, чем было кусков, но не больше чем вдвое; эфир тратится; ненужное в гнездо не лезет. */
    @GameTest(template = "empty")
    public static void millstonesYieldMore(GameTestHelper helper) {
        BlockPos at = yard(helper);
        MachineBlockEntity be = build(helper, at, Reg.MILLSTONES.get());
        be.add(MachineMath.CAPACITY);
        be.input().setStackInSlot(0, new ItemStack(Items.RAW_IRON, 40));
        helper.assertTrue(!be.io().insertItem(1, new ItemStack(Items.STICK), false).isEmpty(), "жернова взяли палку");
        run(be, 85 * 20 + 40);
        int got = count(be.output(), Reg.CRUSHED_IRON.get());
        helper.assertTrue(count(be.input(), Items.RAW_IRON) == 0 && got > 44 && got <= 80, "из 40 кусков вышло " + got + ", осталось " + count(be.input(), Items.RAW_IRON));
        float spent = MachineMath.CAPACITY - be.ether();
        helper.assertTrue(spent > 14 && spent < 17, "эфира ушло " + spent);
        helper.assertTrue(be.status() == Status.IDLE && be.signal() > 0, "после работы: " + be.status());
        end(helper, at);
        helper.succeed();
    }

    /** Воронка сверху кормит жернова, те сыплют в горн перед собой, а горн — в сундук: слитки без единого касания. */
    @GameTest(template = "empty", timeoutTicks = 900, batch = "machines_line")
    public static void hopperLineMakesIngots(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper).offset(0, 0, -2);
        for (int x = -2; x <= 2; x++) for (int z = -4; z <= 6; z++) level.setBlock(at.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
        MachineBlockEntity mill = build(helper, at, Reg.MILLSTONES.get());
        BlockPos kiln = at.offset(0, 0, 3), chest = kiln.south();
        MachineBlockEntity furnace = build(helper, kiln, Reg.ETHER_FURNACE.get());
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        mill.add(50);
        furnace.add(50);
        BlockPos hopper = at.offset(0, 3, -1);
        level.setBlock(hopper, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN), Block.UPDATE_ALL);
        ((BaseContainerBlockEntity) level.getBlockEntity(hopper)).setItem(0, new ItemStack(Items.RAW_COPPER, 4));
        helper.succeedWhen(() -> {
            int n = 0;
            BaseContainerBlockEntity c = (BaseContainerBlockEntity) level.getBlockEntity(chest);
            for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(Items.COPPER_INGOT)) n += c.getItem(i).getCount();
            helper.assertTrue(n >= 4 && count(mill.output(), Reg.CRUSHED_COPPER.get()) == 0 && count(furnace.input(), Reg.CRUSHED_COPPER.get()) == 0,
                    "слитков в сундуке " + n + ", жернова " + mill.status() + ", горн " + furnace.status());
            end(helper, at.offset(0, 0, 2));
        });
    }

    /** Горн плавит по восемь за раз. */
    @GameTest(template = "empty")
    public static void furnaceSmeltsBatches(GameTestHelper helper) {
        BlockPos at = yard(helper);
        MachineBlockEntity be = build(helper, at, Reg.ETHER_FURNACE.get());
        be.add(20);
        be.input().setStackInSlot(2, new ItemStack(Items.RAW_IRON, 12));
        run(be, MachineMath.SMELT_TICKS + 2);
        helper.assertTrue(count(be.output(), Items.IRON_INGOT) == 8, "за первую плавку " + count(be.output(), Items.IRON_INGOT));
        run(be, MachineMath.SMELT_TICKS + 4);
        helper.assertTrue(count(be.output(), Items.IRON_INGOT) == 12 && Math.abs(be.ether() - (20 - 12 * MachineMath.SMELT_ETHER)) < 0.6f, "всего " + count(be.output(), Items.IRON_INGOT) + ", эфира " + be.ether());
        end(helper, at);
        helper.succeed();
    }

    /** Сплав ждёт эссенций, тянет их сам, а железо в одиночку не плавит: оно занято сплавом. */
    @GameTest(template = "empty")
    public static void furnaceMakesAlloy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        MachineBlockEntity be = build(helper, at, Reg.ETHER_FURNACE.get());
        be.add(60);
        be.input().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 2));
        be.input().setStackInSlot(1, new ItemStack(Reg.STAR_FRAGMENT.get(), 1));
        run(be, 5);
        helper.assertTrue(be.status() == Status.NO_ESSENCE && be.wanted().size() == 3, "без эссенций: " + be.status() + " " + be.wanted());
        BlockPos side = at.offset(-1, 1, -1);
        EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, side, Direction.WEST);
        helper.assertTrue(h != null, "часть машины не принимает эссенции");
        helper.assertTrue(h.insert(e("aqua"), 5, false) == 0, "горн взял лишнюю эссенцию");
        for (String id : new String[]{"metallum", "lux", "magia"}) helper.assertTrue(h.insert(e(id), 2, false) == 2, "не взял " + id);
        run(be, 260);
        helper.assertTrue(count(be.output(), Reg.STARSILVER_INGOT.get()) == 4 && count(be.input(), Items.IRON_INGOT) == 0 && be.stored(e("lux")) == 0,
                "серебра " + count(be.output(), Reg.STARSILVER_INGOT.get()) + ", " + be.status());
        end(helper, at);
        helper.succeed();
    }

    /** Помощница приходит по трубке из банки, и работа идёт вдвое быстрее. */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "machines_tube")
    public static void tubeBringsHelper(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        MachineBlockEntity be = build(helper, at, Reg.MILLSTONES.get());
        be.add(40);
        BlockPos jar = at.offset(-3, 0, -1), tube = at.offset(-2, 0, -1);
        level.setBlock(jar, Reg.ESSENCE_JAR.get().defaultBlockState(), Block.UPDATE_ALL);
        ((EssenceJarBlockEntity) level.getBlockEntity(jar)).setData(new JarData(Optional.of(e("motus")), 20, Optional.empty()));
        level.setBlock(tube, Reg.TUBE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(tube, Block.updateFromNeighbourShapes(level.getBlockState(tube), level, tube), Block.UPDATE_ALL);
        helper.succeedWhen(() -> {
            helper.assertTrue(be.help() >= 8, "помощницы пришло " + be.help());
            int before = be.help();
            be.input().setStackInSlot(0, new ItemStack(Items.RAW_IRON, 2));
            run(be, 42);
            helper.assertTrue(count(be.output(), Reg.CRUSHED_IRON.get()) >= 2, "с помощницей за 42 такта вышло " + count(be.output(), Reg.CRUSHED_IRON.get()) + " " + be.status());
            helper.assertTrue(be.help() == before - 1, "капель ушло " + (before - be.help()));
            end(helper, at);
        });
    }

    /** Без эфира стоит, под сигналом красного камня стоит, без него работает. */
    @GameTest(template = "empty", timeoutTicks = 300, batch = "machines_power")
    public static void machineStopsAndGoes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        ChunkAura.drain(level, at, 100000);
        MachineBlockEntity be = build(helper, at, Reg.MILLSTONES.get());
        be.input().setStackInSlot(0, new ItemStack(Items.BONE, 4));
        run(be, 3);
        helper.assertTrue(be.status() == Status.NO_ETHER, "без эфира: " + be.status());
        level.setBlock(at.offset(2, 0, -1), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        be.add(50);
        helper.runAfterDelay(45, () -> {
            helper.assertTrue(be.status() == Status.STOPPED && count(be.output(), Items.BONE_MEAL) == 0, "под сигналом: " + be.status());
            level.setBlock(at.offset(2, 0, -1), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        });
        helper.runAfterDelay(200, () -> {
            helper.assertTrue(count(be.output(), Items.BONE_MEAL) >= 20, "после сигнала костной муки " + count(be.output(), Items.BONE_MEAL) + " " + be.status());
            end(helper, at);
            helper.succeed();
        });
    }

    /** Запас, гнёзда, ход работы и эссенции переживают сохранение; забитый выход останавливает работу, сырьё цело. */
    @GameTest(template = "empty")
    public static void machineRemembers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        MachineBlockEntity be = build(helper, at, Reg.MILLSTONES.get());
        be.add(30);
        be.insert(e("motus"), 6, false);
        be.input().setStackInSlot(1, new ItemStack(Items.RAW_GOLD, 9));
        run(be, 20);
        float done = be.done(0);
        CompoundTag tag = be.saveWithFullMetadata(level.registryAccess());
        MachineBlockEntity copy = (MachineBlockEntity) net.minecraft.world.level.block.entity.BlockEntity.loadStatic(at, be.getBlockState(), tag, level.registryAccess());
        helper.assertTrue(copy != null && copy.kind() == MachineKind.MILLSTONES && copy.help() == 5 && copy.helped() && Math.abs(copy.done(0) - done) < 1e-4 && done > 0.4f
                && Math.abs(copy.ether() - be.ether()) < 1e-3 && copy.input().getStackInSlot(1).getCount() == 9, "после загрузки: " + tag);
        for (int i = 0; i < be.output().getSlots(); i++) be.output().setStackInSlot(i, new ItemStack(Items.DIRT, 64));
        run(be, 200);
        helper.assertTrue(be.status() == Status.FULL && be.input().getStackInSlot(1).getCount() == 9, "с забитым выходом: " + be.status() + ", сырья " + be.input().getStackInSlot(1).getCount());
        end(helper, at);
        helper.succeed();
    }

    /** Брошенное в раструб проваливается в жернова. */
    @GameTest(template = "empty", timeoutTicks = 100, batch = "machines_throw")
    public static void thrownItemsFallIn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        MachineBlockEntity be = build(helper, at, Reg.MILLSTONES.get());
        ItemEntity i = new ItemEntity(level, at.getX() + 0.5, at.getY() + 3.2, at.getZ() - 0.5, new ItemStack(Items.GRAVEL, 5), 0, 0, 0);
        level.addFreshEntity(i);
        helper.succeedWhen(() -> {
            helper.assertTrue(!i.isAlive() && count(be.input(), Items.GRAVEL) + 2 >= 5, "гравий не провалился: " + i.position() + " " + count(be.input(), Items.GRAVEL));
            end(helper, at);
        });
    }
}
