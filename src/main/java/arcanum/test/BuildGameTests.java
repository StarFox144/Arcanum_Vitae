package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineKind;
import arcanum.machine.MachinePattern;
import arcanum.machine.Machines;
import arcanum.research.PlayerKnowledge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/** Постройка больших машин (п. 4.136): узор из блоков, удар молотка, отказы, замены блоков, журнал и достижения. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class BuildGameTests {
    private BuildGameTests() {}

    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private static ServerPlayer builder(GameTestHelper helper, BlockPos at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 4.5, 180, 0);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.ARCHITECT_MALLET.get()));
        for (MachineKind k : MachineKind.values()) PlayerKnowledge.of(p).doneEntries.add(MachinePattern.of(k).research);
        return p;
    }

    private static void leave(ServerPlayer p, GameTestHelper helper, BlockPos at) {
        p.teleportTo(at.getX() + 4000, at.getY(), at.getZ());
        MachineGameTests.end(helper, at);
    }

    private static void lay(ServerLevel level, BlockPos master, Direction f, MachineKind kind) {
        MachinePattern p = MachinePattern.of(kind);
        for (int y = 0; y < p.plan.height(); y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            BlockState s = p.look(x, y, z, f);
            level.setBlock(MachineKind.cell(master, f, x, y, z), s == null ? Blocks.AIR.defaultBlockState() : s, QUIET);
        }
    }

    private static void strike(ServerPlayer p, BlockPos at) {
        ItemStack s = p.getMainHandItem();
        p.getCooldowns().removeCooldown(s.getItem());
        p.gameMode.useItemOn(p, p.level(), s, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.SOUTH, at, false));
    }

    /** Клетка с блоком: первая от хозяина вглубь. */
    private static BlockPos solid(MachineKind kind, BlockPos master, Direction f, int n) {
        MachinePattern p = MachinePattern.of(kind);
        for (int y = p.plan.height() - 1; y >= 0; y--) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++)
            if (p.cell(x, y, z) != null && n-- == 0) return MachineKind.cell(master, f, x, y, z);
        return master;
    }

    private static List<ItemEntity> drops(ServerLevel level, BlockPos at) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(9));
    }

    private static void raises(GameTestHelper helper, MachineKind kind) {
        ServerLevel level = helper.getLevel();
        BlockPos at = MachineGameTests.yard(helper);
        ServerPlayer p = builder(helper, at);
        int hit = 0;
        for (Direction f : Direction.Plane.HORIZONTAL) {
            lay(level, at, f, kind);
            // бьют по разным блокам, машина от этого не меняется
            strike(p, solid(kind, at, f, hit++));
            MachineBlockEntity be = Machines.at(level, at);
            helper.assertTrue(be != null, kind + " лицом на " + f + ": машина не сложилась");
            helper.assertTrue(be.kind() == kind && be.facing() == f, kind + " лицом на " + f + ": вышло " + be.kind() + " на " + be.facing());
            for (int y = 0; y < kind.height; y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++)
                helper.assertTrue(Machines.at(level, MachineKind.cell(at, f, x, y, z)) == be, kind + ": клетка " + x + " " + y + " " + z + " не часть машины");
            helper.assertTrue(drops(level, at).isEmpty(), kind + " лицом на " + f + ": выпали лишние вещи " + drops(level, at).stream().map(i -> i.getItem().toString()).toList());
            helper.assertTrue(p.getMainHandItem().getCount() == 1, "молоток потратился");
            level.destroyBlock(at, true);
            List<ItemEntity> left = drops(level, at);
            helper.assertTrue(left.size() == 1 && left.getFirst().getItem().is(MachinePattern.block(kind).asItem()), kind + ": после слома лежит " + left.size());
            left.forEach(Entity::discard);
        }
        helper.assertTrue(PlayerKnowledge.of(p).crafted.contains(ArcanumMod.rl(kind.id)), "журнал не засчитал машину");
        for (String id : new String[]{"machine"}) {
            var adv = level.getServer().getAdvancements().get(ArcanumMod.rl(id));
            helper.assertTrue(adv != null && p.getAdvancements().getOrStartProgress(adv).isDone(), "достижение " + id + " не выдано");
        }
        leave(p, helper, at);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void malletRaisesMillstones(GameTestHelper helper) {
        raises(helper, MachineKind.MILLSTONES);
    }

    @GameTest(template = "empty")
    public static void malletRaisesFurnace(GameTestHelper helper) {
        raises(helper, MachineKind.FURNACE);
    }

    @GameTest(template = "empty")
    public static void malletRaisesStand(GameTestHelper helper) {
        raises(helper, MachineKind.ASSEMBLY);
    }

    @GameTest(template = "empty")
    public static void malletRaisesCaller(GameTestHelper helper) {
        raises(helper, MachineKind.CALLER);
    }

    /** Без блока, с лишним блоком и без записи в журнале машина не складывается, а постройка остаётся целой. */
    @GameTest(template = "empty")
    public static void malletRefuses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = MachineGameTests.yard(helper);
        ServerPlayer p = builder(helper, at);
        Direction f = Direction.SOUTH;
        for (MachineKind k : MachineKind.values()) {
            MachinePattern m = MachinePattern.of(k);
            BlockPos top = solid(k, at, f, 0);
            lay(level, at, f, k);
            level.setBlock(top, Blocks.AIR.defaultBlockState(), QUIET);
            strike(p, solid(k, at, f, 1));
            helper.assertTrue(Machines.at(level, at) == null, k + ": сложилась без верхнего блока");
            level.setBlock(top, Blocks.DIAMOND_BLOCK.defaultBlockState(), QUIET);
            strike(p, solid(k, at, f, 1));
            helper.assertTrue(Machines.at(level, at) == null, k + ": сложилась с чужим блоком");
            lay(level, at, f, k);
            BlockPos hole = null;
            for (int x = -1; x <= 1 && hole == null; x++) for (int y = 0; y < k.height && hole == null; y++) for (int z = 0; z <= 2 && hole == null; z++) if (m.cell(x, y, z) == null) hole = MachineKind.cell(at, f, x, y, z);
            level.setBlock(hole, Blocks.GLASS.defaultBlockState(), QUIET);
            strike(p, at);
            helper.assertTrue(Machines.at(level, at) == null, k + ": сложилась с лишним блоком");
            level.setBlock(hole, Blocks.SHORT_GRASS.defaultBlockState(), QUIET); // трава не мешает
            PlayerKnowledge.of(p).doneEntries.remove(m.research);
            strike(p, at);
            helper.assertTrue(Machines.at(level, at) == null, k + ": сложилась без записи в журнале");
            helper.assertTrue(m.fit(level, at, f).whole(), k + ": отказ испортил постройку");
            PlayerKnowledge.of(p).doneEntries.add(m.research);
            strike(p, at);
            helper.assertTrue(Machines.at(level, at) != null, k + ": не сложилась после отказов");
            level.destroyBlock(at, false);
            drops(level, at).forEach(Entity::discard);
        }
        leave(p, helper, at);
        helper.succeed();
    }

    /** Годятся любое волшебное дерево, любая шерсть, любая самоцветная глыба и окисленная медь, а обычное дерево — нет; вещи из воронки не пропадают, а окна блоков молоток не открывает. */
    @GameTest(template = "empty")
    public static void malletTakesVariants(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = MachineGameTests.yard(helper);
        ServerPlayer p = builder(helper, at);
        Direction f = Direction.SOUTH;
        lay(level, at, f, MachineKind.ASSEMBLY);
        swap(level, at, f, MachineKind.ASSEMBLY, Reg.SILVERWOOD_PLANKS.get(), Blocks.OAK_PLANKS);
        strike(p, at);
        helper.assertTrue(Machines.at(level, at) == null, "стан сложился из обычных досок");
        swap(level, at, f, MachineKind.ASSEMBLY, Blocks.OAK_PLANKS, Reg.HONEYWOOD_PLANKS.get());
        swap(level, at, f, MachineKind.ASSEMBLY, Reg.SILVERWOOD_LOG.get(), Reg.VEILWOOD_LOG.get());
        swap(level, at, f, MachineKind.ASSEMBLY, Blocks.LIGHT_BLUE_WOOL, Blocks.RED_WOOL);
        swap(level, at, f, MachineKind.ASSEMBLY, Blocks.PISTON, Blocks.STICKY_PISTON);
        strike(p, at);
        helper.assertTrue(Machines.at(level, at) != null, "стан из других пород не сложился");
        level.destroyBlock(at, false);

        lay(level, at, f, MachineKind.CALLER);
        swap(level, at, f, MachineKind.CALLER, Blocks.WATER_CAULDRON, Blocks.CAULDRON);
        swap(level, at, f, MachineKind.CALLER, Reg.STORM_QUARTZ_BLOCK.get(), Reg.AMBER_BLOCK.get());
        strike(p, at);
        helper.assertTrue(Machines.at(level, at) != null, "зов с пустым котлом не сложился");
        level.destroyBlock(at, false);

        lay(level, at, f, MachineKind.MILLSTONES);
        swap(level, at, f, MachineKind.MILLSTONES, Blocks.CUT_COPPER, Blocks.WAXED_OXIDIZED_CUT_COPPER);
        BlockPos hopper = null;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-1, 0, -2), at.offset(1, 2, 0))) if (level.getBlockState(q).is(Blocks.HOPPER)) hopper = q.immutable();
        helper.assertTrue(hopper != null && level.getBlockEntity(hopper) instanceof HopperBlockEntity, "нет воронки");
        ((HopperBlockEntity) level.getBlockEntity(hopper)).setItem(0, new ItemStack(Items.RAW_IRON, 9));
        drops(level, at).forEach(Entity::discard);
        strike(p, hopper);
        helper.assertTrue(p.containerMenu == p.inventoryMenu, "молоток открыл окно воронки");
        helper.assertTrue(Machines.at(level, at) != null, "жернова со старой медью не сложились");
        int iron = drops(level, at).stream().filter(i -> i.getItem().is(Items.RAW_IRON)).mapToInt(i -> i.getItem().getCount()).sum();
        helper.assertTrue(iron == 9 && drops(level, at).stream().allMatch(i -> i.getItem().is(Items.RAW_IRON)), "из воронки высыпалось " + iron);
        leave(p, helper, at);
        helper.succeed();
    }

    private static void swap(ServerLevel level, BlockPos at, Direction f, MachineKind kind, Block from, Block to) {
        for (int y = 0; y < kind.height; y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            BlockPos q = MachineKind.cell(at, f, x, y, z);
            if (level.getBlockState(q).is(from)) level.setBlock(q, to.defaultBlockState(), QUIET);
        }
    }

    /** Свёрнутая машина уже работает: пока камни складываются, она не теряет запас и собирается до конца. */
    @GameTest(template = "empty", batch = "build_merge", timeoutTicks = 160)
    public static void malletMergeEnds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = MachineGameTests.yard(helper);
        ServerPlayer p = builder(helper, at);
        lay(level, at, Direction.SOUTH, MachineKind.MILLSTONES);
        strike(p, at);
        MachineBlockEntity be = Machines.at(level, at);
        helper.assertTrue(be != null && be.husk(0) != null | be.husk(1) != null | be.husk(4) != null, "нечему складываться: блоки не запомнились");
        helper.runAfterDelay(120, () -> {
            MachineBlockEntity b = Machines.at(level, at);
            helper.assertTrue(b != null && !b.getUpdateTag(level.registryAccess()).contains("husk"), "блоки постройки остались в машине навсегда");
            leave(p, helper, at);
            helper.succeed();
        });
    }
}
