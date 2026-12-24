package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.gate.GateBlock;
import arcanum.gate.GateBlockEntity;
import arcanum.gate.GateNetwork;
import arcanum.gate.GatePartBlock;
import arcanum.gate.GateShape;
import arcanum.gate.Gates;
import arcanum.gate.logic.GateMath;
import arcanum.research.PlayerKnowledge;
import arcanum.research.Scanning;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Врата (п. 4.124): установка и слом, тропы, цена, переход существ и вещей, починка руин, путь в другой мир. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class GateGameTests {
    private GateGameTests() {}

    private static final int UP = 40;

    private static void force(ServerLevel level, BlockPos at, boolean on) {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) ArcanumGameTests.hold(level, (at.getX() >> 4) + x, (at.getZ() >> 4) + z, on);
    }

    /** Площадка 11×11 в небе над тестом: соседние тесты и пол мира не мешают. */
    private static BlockPos yard(GameTestHelper helper, int dz) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).offset(0, UP, dz);
        force(level, c, true);
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            level.setBlock(c.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 0; y <= 5; y++) level.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        return c;
    }

    private static ServerPlayer player(GameTestHelper helper, BlockPos at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 180, 0);
        return p;
    }

    private static ItemStack hold(ServerPlayer p, ItemStack s) {
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        return s;
    }

    private static void touch(ServerPlayer p, BlockPos at) {
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
    }

    /** Поставить врата предметом, как игрок: лицом к нему. */
    private static GateBlockEntity place(GameTestHelper helper, ServerPlayer p, BlockPos at) {
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 3.5, 180, 0);
        ItemStack s = hold(p, new ItemStack(Reg.GATE_ITEM.get()));
        touch(p, at.below());
        helper.assertTrue(s.isEmpty() && Gates.at(p.level(), at) != null, "врата не встали");
        return Gates.at(p.level(), at);
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        return p.getInventory().countItem(item);
    }

    private static void end(GameTestHelper helper, ServerPlayer p, BlockPos... gates) {
        for (BlockPos g : gates) {
            helper.getLevel().destroyBlock(g, false);
            force(helper.getLevel(), g, false);
        }
        helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(gates[0]).inflate(40)).forEach(Entity::discard);
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
    }

    /** Две связанные арки в 16 блоках друг от друга, первая заряжена. */
    private static GateBlockEntity[] pair(GameTestHelper helper, ServerPlayer p, BlockPos a, BlockPos b) {
        GateBlockEntity one = place(helper, p, a), two = place(helper, p, b);
        ItemStack rune = hold(p, new ItemStack(Reg.PATH_RUNE.get()));
        touch(p, a);
        helper.assertTrue(rune.has(Reg.GATE_MARK.get()), "руна не запомнила врата");
        touch(p, b);
        helper.assertTrue(p.getMainHandItem().isEmpty() && one.links().length == 1 && two.links().length == 1, "тропа не легла");
        hold(p, StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 40f));
        touch(p, a);
        helper.assertTrue(Math.abs(one.ether() - 40) < 0.5f && StaffItem.data(p.getMainHandItem()).ether() < 0.5f, "посох зарядил врата: " + one.ether());
        hold(p, ItemStack.EMPTY);
        return new GateBlockEntity[]{one, two};
    }

    /** Место 5×5: занято — не ставится; встала — все клетки держит; сломал любой камень — арка ушла целиком и выпала один раз. */
    @GameTest(template = "empty", batch = "gate_place", timeoutTicks = 100)
    public static void gateStandsAndFalls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper, 0);
        ServerPlayer p = player(helper, at.south(3));
        level.setBlock(at.offset(1, 4, 0), Blocks.STONE.defaultBlockState(), 2);
        ItemStack s = hold(p, new ItemStack(Reg.GATE_ITEM.get()));
        touch(p, at.below());
        helper.assertTrue(s.getCount() == 1 && level.getBlockState(at).isAir(), "без места врата не встают");
        level.setBlock(at.offset(1, 4, 0), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(at.above(), Blocks.SHORT_GRASS.defaultBlockState(), 2);
        GateBlockEntity be = place(helper, p, at);
        helper.assertTrue(be.facing() == Direction.SOUTH && be.whole() && !be.old(), "лицом к игроку: " + be.facing());
        for (int[] c : GateShape.PARTS) {
            BlockPos q = GateShape.cell(at, be.facing(), c[0], c[1]);
            var part = level.getBlockState(q);
            helper.assertTrue(part.is(Reg.GATE_PART.get()) && GatePartBlock.master(part, q).equals(at), "клетка " + c[0] + "," + c[1]);
        }
        for (int[] c : GateShape.HOLE) helper.assertTrue(level.getBlockState(GateShape.cell(at, be.facing(), c[0], c[1])).isAir(), "проём свободен");
        helper.assertTrue(GateNetwork.get(level.getServer()).gate(be.here()) != null, "сеть знает врата");
        // Монокль: столб — те же врата
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
        Scanning.scanBlock(p, GateShape.cell(at, be.facing(), 2, 1));
        helper.assertTrue(PlayerKnowledge.of(p).scannedBlocks.contains(ArcanumMod.rl("path_gate")), "столб засчитан как врата");
        hold(p, new ItemStack(Items.IRON_PICKAXE));
        helper.assertTrue(p.gameMode.destroyBlock(GateShape.cell(at, be.facing(), -2, 1)), "столб ломается");
        for (int[] c : GateShape.PARTS) helper.assertTrue(level.getBlockState(GateShape.cell(at, Direction.SOUTH, c[0], c[1])).isAir(), "осталась клетка " + c[0] + "," + c[1]);
        int drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(6)).stream().filter(i -> i.getItem().is(Reg.GATE_ITEM.get())).mapToInt(i -> i.getItem().getCount()).sum();
        helper.assertTrue(drops == 1, "врат выпало " + drops);
        helper.assertTrue(level.getBlockState(at).isAir() && GateNetwork.get(level.getServer()).gate(be.here()) == null, "и сеть их забыла");
        end(helper, p, at);
        helper.succeed();
    }

    /** Тропа двусторонняя, вторую такую не проложить, разрыв возвращает руну, а падение арки роняет её руны. */
    @GameTest(template = "empty", batch = "gate_link", timeoutTicks = 100)
    public static void gatesLink(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos a = yard(helper, 0), b = yard(helper, 16);
        ServerPlayer p = player(helper, a.south(3));
        GateBlockEntity[] g = pair(helper, p, a, b);
        ItemStack again = hold(p, new ItemStack(Reg.PATH_RUNE.get()));
        touch(p, a);
        touch(p, b);
        helper.assertTrue(again.getCount() == 1 && g[0].links().length == 1, "та же тропа второй раз не нужна");
        hold(p, ItemStack.EMPTY);
        p.moveTo(a.getX() + 0.5, a.getY(), a.getZ() + 3.5);
        Gates.onAction(p, new Gates.Action(a, Gates.RENAME, 0, "Дом"));
        helper.assertTrue(g[0].gateName().equals("Дом") && Gates.view(p, g[1]).paths().get(0).name().equals("Дом"), "имя видно со второго конца");
        hold(p, new ItemStack(Items.RED_DYE));
        touch(p, a);
        helper.assertTrue(g[1].links()[0] == g[0].color() && g[0].color() != Gates.defaultColor(level), "руна на том конце сменила цвет");
        hold(p, ItemStack.EMPTY);
        Gates.onAction(p, new Gates.Action(a, Gates.UNLINK, 0, ""));
        helper.assertTrue(count(p, Reg.PATH_RUNE.get()) == 1 && g[0].links().length == 0 && g[1].links().length == 0, "разрыв вернул руну");
        ItemStack rune = p.getInventory().getItem(p.getInventory().findSlotMatchingItem(new ItemStack(Reg.PATH_RUNE.get()))).copyWithCount(1);
        p.getInventory().clearContent();
        hold(p, rune);
        touch(p, a);
        touch(p, b);
        helper.assertTrue(g[1].links().length == 1, "связаны снова");
        level.destroyBlock(a, true);
        helper.assertTrue(g[1].links().length == 0, "без первых врат тропы нет");
        int runes = level.getEntitiesOfClass(ItemEntity.class, new AABB(a).inflate(4)).stream().filter(i -> i.getItem().is(Reg.PATH_RUNE.get())).mapToInt(i -> i.getItem().getCount()).sum();
        helper.assertTrue(runes == 1, "рун выпало " + runes);
        end(helper, p, a, b);
        helper.succeed();
    }

    /** Открытие: без эфира нельзя; руны, завеса, переход зверя, вещи и игрока; назад сразу не затягивает; через 12 секунд всё гаснет. */
    @GameTest(template = "empty", batch = "gate_travel", timeoutTicks = 420)
    public static void gateCarriesTravellers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos a = yard(helper, 0), b = yard(helper, 16);
        ServerPlayer p = player(helper, a.south(3));
        GateBlockEntity[] g = pair(helper, p, a, b);
        float before = g[1].ether();
        helper.assertTrue(Gates.open(p, g[1], g[0].here()) != null && g[1].phase() == GateBlockEntity.Phase.IDLE, "пустые врата не открываются: " + before);
        level.setBlock(b.above(), Blocks.STONE.defaultBlockState(), 2);
        helper.assertTrue(Gates.open(p, g[0], g[1].here()) != null, "второй проём завален");
        level.setBlock(b.above(), Blocks.AIR.defaultBlockState(), 2);
        helper.assertTrue(Gates.open(p, g[0], g[1].here()) == null, "врата открываются");
        float cost = Gates.cost(g[0].here(), g[1].here());
        helper.assertTrue(Math.abs(g[0].ether() - (40 - cost)) < 1.5f, "заплачено " + cost + ", осталось " + g[0].ether());
        p.moveTo(a.getX() + 0.5, a.getY(), a.getZ() + 4.5, 180, 0);
        Pig early = pig(level, a);
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(early.distanceToSqr(Vec3.atBottomCenterOf(a)) < 4, "пока руны горят, прохода нет");
            early.discard();
        });
        Pig[] pig = new Pig[1];
        ItemEntity[] thing = new ItemEntity[1];
        helper.runAfterDelay(GateMath.OPENING + 4, () -> {
            helper.assertTrue(g[0].phase() == GateBlockEntity.Phase.OPEN && g[1].phase() == GateBlockEntity.Phase.OPEN, "открыты обе: " + g[0].phase() + ", " + g[1].phase());
            helper.assertTrue(level.getBlockState(a).getValue(GateBlock.LIT), "завеса светит");
            pig[0] = pig(level, a);
            pig[0].setYRot(180);
            thing[0] = new ItemEntity(level, a.getX() + 0.5, a.getY() + 1, a.getZ() + 0.5, new ItemStack(Items.APPLE), 0, 0, 0);
            level.addFreshEntity(thing[0]);
        });
        helper.runAfterDelay(GateMath.OPENING + 10, () -> {
            var there = new AABB(b).inflate(4);
            helper.assertTrue(there.contains(pig[0].position()), "свинья не прошла: " + pig[0].position());
            helper.assertTrue(pig[0].getZ() > b.getZ() + 0.9, "вышла перед лицом врат: " + pig[0].position());
            helper.assertTrue(!level.getEntitiesOfClass(ItemEntity.class, there, i -> i.getItem().is(Items.APPLE)).isEmpty(), "яблоко не прошло");
            p.moveTo(a.getX() + 0.5, a.getY() + 0.2, a.getZ() + 0.5, 180, 0);
        });
        helper.runAfterDelay(GateMath.OPENING + 18, () -> {
            helper.assertTrue(p.distanceToSqr(Vec3.atBottomCenterOf(b)) < 9, "игрок не прошёл: " + p.position());
            helper.assertTrue(Math.abs(GateMath.wrap(p.getYRot() - Direction.SOUTH.toYRot())) < 1, "смотрит от врат: " + p.getYRot());
        });
        helper.runAfterDelay(GateMath.OPENING + 60, () -> helper.assertTrue(new AABB(b).inflate(4).contains(pig[0].position()), "свинью затянуло обратно"));
        helper.runAfterDelay(GateMath.OPENING + GateMath.OPEN + GateMath.CLOSING + 20, () -> {
            helper.assertTrue(g[0].phase() == GateBlockEntity.Phase.IDLE && g[1].phase() == GateBlockEntity.Phase.IDLE, "закрылись обе");
            helper.assertTrue(!level.getBlockState(a).getValue(GateBlock.LIT), "и погасли");
            pig[0].discard();
            end(helper, p, a, b);
            helper.succeed();
        });
    }

    private static Pig pig(ServerLevel level, BlockPos gate) {
        Pig pig = EntityType.PIG.create(level);
        pig.setNoAi(true);
        pig.moveTo(gate.getX() + 0.5, gate.getY() + 0.2, gate.getZ() + 0.5, 0, 0);
        level.addFreshEntity(pig);
        return pig;
    }

    /** Руина: четыре слитка поднимают свод, и врата входят в сеть; рядом с живым боссом проход не открыть. */
    @GameTest(template = "empty", batch = "gate_mend", timeoutTicks = 100)
    public static void brokenGateMends(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos a = yard(helper, 0), b = yard(helper, 16);
        level.setBlock(a, Reg.GATE.get().defaultBlockState().setValue(GateBlock.FACING, Direction.SOUTH).setValue(GateBlock.BROKEN, true), Block.UPDATE_ALL);
        GateBlock.raise(level, a, Direction.SOUTH, Block.UPDATE_ALL);
        ServerPlayer p = player(helper, a.south(3));
        GateBlockEntity be = Gates.at(level, a);
        BlockPos crown = GateShape.cell(a, Direction.SOUTH, 0, 4);
        helper.assertTrue(level.getBlockState(crown).getCollisionShape(level, crown).isEmpty(), "свод лежит на земле");
        hold(p, new ItemStack(Reg.PATH_RUNE.get()));
        touch(p, a);
        helper.assertTrue(!p.getMainHandItem().has(Reg.GATE_MARK.get()), "разрушенные врата руна не помнит");
        ItemStack silver = hold(p, new ItemStack(Reg.STARSILVER_INGOT.get(), 6));
        for (int i = 0; i < GateMath.REPAIR; i++) {
            helper.assertTrue(!be.whole(), "ещё не цела на " + i);
            touch(p, GateShape.cell(a, Direction.SOUTH, 2, 1));
        }
        helper.assertTrue(silver.getCount() == 2 && be.whole() && be.old() && !level.getBlockState(a).getValue(GateBlock.BROKEN), "свод поднят, слитков осталось " + silver.getCount());
        helper.assertTrue(!level.getBlockState(crown).getCollisionShape(level, crown).isEmpty(), "свод снова держит");
        place(helper, p, b);
        hold(p, new ItemStack(Reg.PATH_RUNE.get()));
        touch(p, b);
        touch(p, a);
        be.getLevel();
        helper.assertTrue(be.links().length == 1, "старые врата связаны");
        hold(p, StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 40f));
        touch(p, a);
        var boss = Reg.THRESHOLD_GUARDIAN.get().create(level);
        boss.setNoAi(true);
        boss.moveTo(a.getX() + 20.5, a.getY(), a.getZ() + 0.5);
        level.addFreshEntity(boss);
        helper.assertTrue(Gates.open(p, be, Gates.at(level, b).here()) != null && be.phase() == GateBlockEntity.Phase.IDLE, "от живого босса врата не уводят");
        boss.discard();
        helper.assertTrue(Gates.open(p, be, Gates.at(level, b).here()) == null, "без него — открыты");
        end(helper, p, a, b);
        helper.succeed();
    }

    /** Путь в другой мир: дороже, вторые врата просыпаются в спящем чанке, зверь выходит уже там. */
    @GameTest(template = "empty", batch = "gate_worlds", timeoutTicks = 900)
    public static void gateLeadsToAnotherWorld(GameTestHelper helper) {
        ServerLevel level = helper.getLevel(), nether = level.getServer().getLevel(Level.NETHER);
        if (nether == null) { // сервер тестов без Незера — проверять нечего
            helper.succeed();
            return;
        }
        BlockPos a = yard(helper, 0), n = new BlockPos(8, 80, 8);
        force(nether, n, true);
        nether.getChunk(n);
        for (BlockPos q : BlockPos.betweenClosed(n.offset(-4, 0, -4), n.offset(4, 5, 4))) nether.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
        for (BlockPos q : BlockPos.betweenClosed(n.offset(-4, -1, -4), n.offset(4, -1, 4))) nether.setBlock(q, Blocks.NETHERRACK.defaultBlockState(), 2);
        nether.setBlock(n, Reg.GATE.get().defaultBlockState().setValue(GateBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        GateBlock.raise(nether, n, Direction.EAST, Block.UPDATE_ALL);
        ServerPlayer p = player(helper, a.south(3));
        GateBlockEntity one = place(helper, p, a), two = Gates.at(nether, n);
        GateNetwork net = GateNetwork.get(level.getServer());
        net.put(two.here(), "Пекло", 0xFF9A5C);
        helper.assertTrue(net.link(one.here(), two.here()) == GateNetwork.Link.OK, "тропа между мирами");
        var path = Gates.view(p, one).paths().get(0);
        helper.assertTrue(path.cost() >= 30 && path.name().equals("Пекло"), "цена " + path.cost());
        hold(p, StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 50f));
        touch(p, a);
        hold(p, StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 50f));
        touch(p, a);
        helper.assertTrue(Gates.open(p, one, two.here()) == null, "открываются при " + one.ether());
        // мир тестов живёт между запусками: в Незере могла остаться свинья прошлого раза, поэтому считаем только свою
        String mine = "gate_" + java.util.UUID.randomUUID();
        helper.runAfterDelay(GateMath.OPENING + 10, () -> pig(level, a).addTag(mine));
        helper.runAfterDelay(GateMath.OPENING + 40, () -> helper.assertTrue(level.getEntitiesOfClass(Pig.class, new AABB(a).inflate(4)).isEmpty(), "свинья осталась"));
        helper.succeedWhen(() -> { // соседние чанки Незера ещё строятся: до этого существа в них не видны
            helper.assertTrue(helper.getTick() > GateMath.OPENING + 40, "ещё идёт");
            var all = nether.getEntitiesOfClass(Pig.class, new AABB(n).inflate(6));
            var pigs = all.stream().filter(g -> g.getTags().contains(mine)).toList();
            helper.assertTrue(pigs.size() == 1 && pigs.get(0).getX() > n.getX() + 0.9, "своих свиней в Незере " + pigs.size() + " из " + all.size());
            all.forEach(Entity::discard);
            nether.destroyBlock(n, false);
            force(nether, n, false);
            end(helper, p, a);
        });
    }
}
