package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.machine.AssemblyStandBlockEntity;
import arcanum.machine.Blueprint;
import arcanum.machine.BlueprintItem;
import arcanum.machine.BlueprintMenu;
import arcanum.machine.MachineBlockEntity.Status;
import arcanum.machine.Machines;
import arcanum.machine.ThreadReelBlock;
import arcanum.machine.ThreadReelBlockEntity;
import arcanum.machine.logic.MachineMath;
import arcanum.research.PlayerKnowledge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import static arcanum.test.MachineGameTests.build;
import static arcanum.test.MachineGameTests.count;
import static arcanum.test.MachineGameTests.e;
import static arcanum.test.MachineGameTests.end;
import static arcanum.test.MachineGameTests.run;
import static arcanum.test.MachineGameTests.yard;

/** Сборочный стан, чертёж и нитевод (п. 4.133). */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class AssemblyGameTests {
    private AssemblyGameTests() {}

    /** Раскладка 3×3 по строке из девяти знаков: точка — пусто. */
    private static List<ItemStack> grid(String cells, Object... key) {
        List<ItemStack> out = new ArrayList<>();
        for (char c : cells.toCharArray()) {
            ItemStack s = ItemStack.EMPTY;
            for (int i = 0; i < key.length; i += 2) if ((char) key[i] == c) s = new ItemStack((Item) key[i + 1]);
            out.add(s);
        }
        return out;
    }

    private static ItemStack blueprint(GameTestHelper helper, List<ItemStack> grid) {
        Blueprint.Search s = Blueprint.search(helper.getLevel(), null, grid);
        helper.assertTrue(s.holder() != null, "рецепт не найден: " + s.verdict());
        ItemStack paper = new ItemStack(Reg.BLUEPRINT.get());
        paper.set(Reg.BLUEPRINT_DATA.get(), Blueprint.of(s.holder().id(), grid, s.result()));
        return paper;
    }

    private static final String CHEST = "pppp.pppp";

    /** Без чертежа стоит; по чертежу сундука берёт любые доски, чужого не берёт, тратит полединицы эфира. */
    @GameTest(template = "empty")
    public static void standCraftsWithSubstitutes(GameTestHelper helper) {
        BlockPos at = yard(helper);
        var be = (AssemblyStandBlockEntity) build(helper, at, Reg.ASSEMBLY_STAND.get());
        be.add(10);
        run(be, 3);
        helper.assertTrue(be.status() == Status.NO_PLAN && !be.accepts(new ItemStack(Items.OAK_PLANKS)), "без чертежа: " + be.status());
        be.plan().setStackInSlot(0, blueprint(helper, grid(CHEST, 'p', Items.OAK_PLANKS)));
        helper.assertTrue(be.accepts(new ItemStack(Items.BIRCH_PLANKS)) && !be.accepts(new ItemStack(Items.STICK)) && !be.accepts(new ItemStack(Items.OAK_LOG)), "разбор чертежа неверен");
        be.input().setStackInSlot(0, new ItemStack(Items.OAK_PLANKS, 5));
        run(be, 3);
        helper.assertTrue(be.status() == Status.IDLE, "пяти досок мало: " + be.status());
        be.input().setStackInSlot(4, new ItemStack(Items.BIRCH_PLANKS, 4));
        run(be, AssemblyStandBlockEntity.CRAFT_TICKS + 3);
        int left = count(be.input(), Items.OAK_PLANKS) + count(be.input(), Items.BIRCH_PLANKS);
        helper.assertTrue(count(be.output(), Items.CHEST) == 1 && left == 1, "сундуков " + count(be.output(), Items.CHEST) + ", досок осталось " + left + ", " + be.status());
        helper.assertTrue(Math.abs(be.ether() - (10 - AssemblyStandBlockEntity.CRAFT_ETHER)) < 0.6f, "эфира " + be.ether());
        end(helper, at);
        helper.succeed();
    }

    /** Торт: вёдра возвращаются вместе с готовым; воронка не забивает гнёзда одной деталью. */
    @GameTest(template = "empty")
    public static void standReturnsBuckets(GameTestHelper helper) {
        BlockPos at = yard(helper);
        var be = (AssemblyStandBlockEntity) build(helper, at, Reg.ASSEMBLY_STAND.get());
        be.add(10);
        be.plan().setStackInSlot(0, blueprint(helper, grid("mmmseswww", 'm', Items.MILK_BUCKET, 's', Items.SUGAR, 'e', Items.EGG, 'w', Items.WHEAT)));
        ItemStack rest = new ItemStack(Items.WHEAT, 64);
        for (int n = 0; n < 4; n++) for (int i = 0; i < 9 && !rest.isEmpty(); i++) rest = be.io().insertItem(i, rest.isEmpty() ? new ItemStack(Items.WHEAT, 64) : rest, false);
        for (int i = 0; i < 9; i++) be.io().insertItem(i, new ItemStack(Items.WHEAT, 64), false);
        int slots = 0;
        for (int i = 0; i < 9; i++) if (be.input().getStackInSlot(i).is(Items.WHEAT)) slots++;
        helper.assertTrue(slots == 2, "пшеница заняла гнёзд " + slots);
        for (int k = 0; k < 3; k++) {
            ItemStack milk = new ItemStack(Items.MILK_BUCKET);
            for (int i = 0; i < 9 && !milk.isEmpty(); i++) milk = be.io().insertItem(i, milk, false);
            helper.assertTrue(milk.isEmpty(), "ведро " + k + " не вошло");
        }
        for (ItemStack s : List.of(new ItemStack(Items.SUGAR, 2), new ItemStack(Items.EGG))) {
            ItemStack in = s;
            for (int i = 0; i < 9 && !in.isEmpty(); i++) in = be.io().insertItem(i, in, false);
            helper.assertTrue(in.isEmpty(), "не вошло: " + s);
        }
        run(be, AssemblyStandBlockEntity.CRAFT_TICKS + 3);
        helper.assertTrue(count(be.output(), Items.CAKE) == 1 && count(be.output(), Items.BUCKET) == 3 && count(be.input(), Items.MILK_BUCKET) == 0,
                "тортов " + count(be.output(), Items.CAKE) + ", вёдер " + count(be.output(), Items.BUCKET) + ", " + be.status());
        end(helper, at);
        helper.succeed();
    }

    private static final Object[] REEL = {'c', Items.COPPER_INGOT, 't', Items.STRING, 'e', Items.ENDER_PEARL};

    /** Рунический рецепт: неизученный не записать; стан тянет эссенции вместо кристаллов и берёт эфир рецепта. */
    @GameTest(template = "empty")
    public static void standWeavesRunic(GameTestHelper helper) {
        BlockPos at = yard(helper);
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        List<ItemStack> grid = grid("ctctetctc", REEL);
        helper.assertTrue(Blueprint.search(helper.getLevel(), p, grid).verdict() == Blueprint.Verdict.UNKNOWN, "неизученный рецепт записался");
        PlayerKnowledge.of(p).doneEntries.add(e("machines/thread_reel"));
        Blueprint.Search s = Blueprint.search(helper.getLevel(), p, grid);
        helper.assertTrue(s.verdict() == Blueprint.Verdict.RUNIC && s.result().is(Reg.THREAD_REEL_ITEM.get()), "изученный: " + s.verdict());
        ItemStack paper = new ItemStack(Reg.BLUEPRINT.get());
        paper.set(Reg.BLUEPRINT_DATA.get(), Blueprint.of(s.holder().id(), grid, s.result()));
        var be = (AssemblyStandBlockEntity) build(helper, at, Reg.ASSEMBLY_STAND.get());
        be.add(40);
        be.plan().setStackInSlot(0, paper);
        be.input().setStackInSlot(0, new ItemStack(Items.COPPER_INGOT, 4));
        be.input().setStackInSlot(1, new ItemStack(Items.STRING, 4));
        be.input().setStackInSlot(2, new ItemStack(Items.ENDER_PEARL));
        run(be, 5);
        helper.assertTrue(be.status() == Status.NO_ESSENCE && be.wanted().getOrDefault(e("motus"), 0) == AssemblyStandBlockEntity.CRYSTAL_UNITS, "ждёт: " + be.status() + " " + be.wanted());
        helper.assertTrue(be.insert(e("motus"), 8, false) == 8, "эссенция не вошла");
        run(be, AssemblyStandBlockEntity.RUNIC_TICKS + 5);
        helper.assertTrue(count(be.output(), Reg.THREAD_REEL_ITEM.get()) == 4 && be.stored(e("motus")) == 0 && Math.abs(be.ether() - 34) < 1.1f,
                "нитеводов " + count(be.output(), Reg.THREAD_REEL_ITEM.get()) + ", эфира " + be.ether() + ", " + be.status());
        end(helper, at);
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        helper.succeed();
    }

    /** Окно чертежа: образы вещей, а не сами вещи; рецепт записан сразу, стёрт — чистый лист. Касанием лист ложится на пюпитр. */
    @GameTest(template = "empty")
    public static void blueprintIsWritten(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper);
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 3.5, 180, 0);
        p.getInventory().selected = 0;
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.BLUEPRINT.get()));
        p.getInventory().setItem(9, new ItemStack(Items.OAK_PLANKS, 10));
        BlueprintMenu menu = new BlueprintMenu(1, p.getInventory(), InteractionHand.MAIN_HAND);
        menu.setCarried(new ItemStack(Items.OAK_PLANKS, 3));
        for (int i : new int[]{0, 3}) menu.clicked(i, 0, ClickType.PICKUP, p);
        Blueprint b = BlueprintItem.of(p.getMainHandItem());
        helper.assertTrue(b != null && b.result().is(Items.STICK) && b.result().getCount() == 4 && menu.getCarried().getCount() == 3, "палки не записаны: " + menu.verdict());
        menu.setCarried(ItemStack.EMPTY);
        menu.clicked(3, 0, ClickType.PICKUP, p);
        b = BlueprintItem.of(p.getMainHandItem());
        helper.assertTrue(b != null && b.result().is(Items.OAK_BUTTON), "одна доска — кнопка: " + menu.verdict());
        menu.quickMoveStack(p, BlueprintMenu.INV);
        helper.assertTrue(p.getInventory().getItem(9).getCount() == 10 && !menu.grid().get(1).isEmpty(), "shift забрал вещи");
        menu.fill(grid("d.d.d.d.d", 'd', Items.DIRT));
        helper.assertTrue(menu.verdict() == Blueprint.Verdict.NONE && BlueprintItem.of(p.getMainHandItem()) == null, "записан несуществующий рецепт");
        PlayerKnowledge.of(p).doneEntries.add(e("machines/thread_reel"));
        helper.assertTrue(!arcanum.core.Milestones.has(p, "runic_blueprint"), "достижение за рунический чертёж выдано рано");
        menu.fill(grid("ctctetctc", REEL));
        helper.assertTrue(menu.verdict() == Blueprint.Verdict.RUNIC && arcanum.core.Milestones.has(p, "runic_blueprint"), "рунический чертёж: " + menu.verdict());
        menu.fill(grid(CHEST, 'p', Items.BIRCH_PLANKS));
        helper.assertTrue(BlueprintItem.of(p.getMainHandItem()) != null, "сундук не записан");
        menu.clicked(BlueprintMenu.INV + 27, 0, ClickType.PICKUP, p);
        helper.assertTrue(menu.getCarried().isEmpty() && p.getMainHandItem().getItem() instanceof BlueprintItem, "чертёж забрали из руки при открытом окне");
        var be = (AssemblyStandBlockEntity) build(helper, at, Reg.ASSEMBLY_STAND.get());
        var hit = new net.minecraft.world.phys.BlockHitResult(at.getCenter(), Direction.SOUTH, at, false);
        p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(be.print() != null && be.print().result().is(Items.CHEST), "лист не лёг на пюпитр");
        level.destroyBlock(at.offset(1, 1, -1), true);
        int papers = 0;
        for (ItemEntity i : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(8))) if (BlueprintItem.of(i.getItem()) != null) papers += i.getItem().getCount();
        helper.assertTrue(papers == 1 && Machines.at(level, at) == null, "после слома чертежей выпало " + papers);
        end(helper, at);
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        helper.succeed();
    }

    // ---------- нитевод ----------

    private static ThreadReelBlockEntity reel(ServerLevel level, BlockPos at, Direction facing) {
        level.setBlock(at, Reg.THREAD_REEL.get().defaultBlockState().setValue(ThreadReelBlock.FACING, facing), Block.UPDATE_ALL);
        return (ThreadReelBlockEntity) level.getBlockEntity(at);
    }

    private static BaseContainerBlockEntity chest(ServerLevel level, BlockPos at, ItemStack... items) {
        level.setBlock(at, Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
        var c = (BaseContainerBlockEntity) level.getBlockEntity(at);
        for (int i = 0; i < items.length; i++) c.setItem(i, items[i]);
        return c;
    }

    private static int in(BaseContainerBlockEntity c, Item item) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount();
        return n;
    }

    private static int riding(ThreadReelBlockEntity r) {
        return r.rides().stream().mapToInt(x -> x.stack.getCount()).sum();
    }

    /** Из сундука в сундук через угол, только образец; ничего не теряется. */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "machines_reel")
    public static void reelsCarryAroundCorner(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper), a = at.offset(-5, 0, 4), b = at.offset(4, 0, -4), post = at.offset(4, 0, 4);
        var from = chest(level, a, new ItemStack(Items.IRON_INGOT, 14), new ItemStack(Items.DIRT, 20));
        var to = chest(level, b);
        level.setBlock(post, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        ThreadReelBlockEntity ra = reel(level, a.above(), Direction.UP), rp = reel(level, post.above(), Direction.UP), rb = reel(level, b.south(), Direction.SOUTH);
        helper.assertTrue(ra.link(rp.getBlockPos()) && rp.link(rb.getBlockPos()) && !ra.link(at.offset(-5, 1, 40)), "нить не протянулась");
        ra.setFilter(new ItemStack(Items.IRON_INGOT));
        helper.succeedWhen(() -> {
            int sum = in(from, Items.IRON_INGOT) + in(to, Items.IRON_INGOT) + riding(ra) + riding(rp);
            if (sum != 14) throw new IllegalStateException("железа стало " + sum);
            helper.assertTrue(in(to, Items.IRON_INGOT) == 14, "дошло " + in(to, Items.IRON_INGOT) + ", в пути " + riding(ra) + "+" + riding(rp));
            helper.assertTrue(in(from, Items.DIRT) == 20 && in(to, Items.DIRT) == 0, "образец пропустил землю");
            end(helper, at);
        });
    }

    /** Полный сундук: ничего не берут зря; сигнал красного камня держит; сломанный нитевод роняет то, что ехало. */
    @GameTest(template = "empty", timeoutTicks = 400, batch = "machines_reel_stop")
    public static void reelsWaitAndSpill(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper), a = at.offset(-5, 0, 0), b = at.offset(5, 0, 0);
        var from = chest(level, a, new ItemStack(Items.GOLD_INGOT, 40));
        var to = chest(level, b);
        for (int i = 0; i < to.getContainerSize(); i++) to.setItem(i, new ItemStack(Items.DIRT, 64));
        ThreadReelBlockEntity ra = reel(level, a.above(), Direction.UP), rb = reel(level, b.above(), Direction.UP);
        ra.link(rb.getBlockPos());
        helper.startSequence()
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(in(from, Items.GOLD_INGOT) == 40 && ra.rides().isEmpty(), "в полный сундук уехало " + riding(ra));
                    level.setBlock(a.above(2), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                    to.setItem(0, ItemStack.EMPTY);
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertTrue(in(from, Items.GOLD_INGOT) == 40, "под сигналом уехало");
                    level.setBlock(a.above(2), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                })
                .thenIdle(25)
                .thenExecute(() -> {
                    int on = riding(ra);
                    helper.assertTrue(on >= 4, "без сигнала на нити " + on);
                    level.destroyBlock(rb.getBlockPos(), false);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    int fell = 0;
                    for (ItemEntity i : level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(10))) if (i.getItem().is(Items.GOLD_INGOT)) fell += i.getItem().getCount();
                    helper.assertTrue(ra.target() == null && ra.rides().isEmpty() && fell + in(from, Items.GOLD_INGOT) + in(to, Items.GOLD_INGOT) == 40,
                            "упало " + fell + ", осталось " + in(from, Items.GOLD_INGOT) + ", доехало " + in(to, Items.GOLD_INGOT));
                    var copy = (ThreadReelBlockEntity) BlockEntity.loadStatic(ra.getBlockPos(), ra.getBlockState(), ra.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
                    helper.assertTrue(copy != null && copy.target() == null && copy.leader() == -1, "после загрузки");
                    level.setBlock(a, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                    helper.assertTrue(level.getBlockState(a.above()).isAir(), "нитевод висит без опоры");
                    end(helper, at);
                })
                .thenSucceed();
    }

    /** Нитевод тянет готовое из машины и кормит другую: жернова — нить — стан. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "machines_reel_line")
    public static void reelFeedsStand(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = yard(helper), box = at.offset(-5, 0, 4);
        var be = (AssemblyStandBlockEntity) build(helper, at, Reg.ASSEMBLY_STAND.get());
        be.add(MachineMath.CAPACITY);
        be.plan().setStackInSlot(0, blueprint(helper, grid("i..i..s..", 'i', Items.IRON_INGOT, 's', Items.STICK)));
        chest(level, box, new ItemStack(Items.COBBLESTONE, 5), new ItemStack(Items.IRON_INGOT, 4), new ItemStack(Items.STICK, 2));
        ThreadReelBlockEntity ra = reel(level, box.above(), Direction.UP), rb = reel(level, at.offset(2, 1, -1), Direction.EAST);
        helper.assertTrue(ra.link(rb.getBlockPos()), "нить не протянулась");
        BlockPos out = at.south();
        var to = chest(level, out);
        helper.succeedWhen(() -> {
            helper.assertTrue(in(to, Items.IRON_SWORD) == 2, "мечей " + in(to, Items.IRON_SWORD) + ", стан " + be.status() + ", железа в стане " + count(be.input(), Items.IRON_INGOT) + ", в пути " + riding(ra));
            end(helper, at);
        });
    }
}
