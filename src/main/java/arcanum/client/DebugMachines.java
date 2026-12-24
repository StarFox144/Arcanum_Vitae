package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.logistics.EssenceJarBlockEntity;
import arcanum.logistics.JarData;
import arcanum.machine.MachineBlock;
import arcanum.machine.MachineBlockEntity;
import arcanum.machine.MachineKind;
import arcanum.machine.MachinePattern;
import arcanum.machine.Machines;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=machines} (п. 4.132): площадка в небе — сборка машин, работа с разных сторон днём и ночью, линия
 * «воронка — жернова — горн — сундук», окна, плашка Монокля, страницы JEI, вкладка журнала. {@code -PdebugArg=build|mill|furnace|line|window} — часть.
 * Стан и нитевод (п. 4.133): {@code stand} — работа стана, {@code thread} — нити, {@code draw} — окна чертежа и стана.
 * Постройка молотком (п. 4.136): {@code mallet} — чертёж и плашка, {@code merge} — готовые постройки и сборка по кадрам, {@code plans} — журнал и JEI.
 * Рудный зов (п. 4.134): {@code caller} — работа, срез породы и линия «руда — жернова — горн — сундук», {@code rigwin} — окна.
 */
final class DebugMachines {
    private DebugMachines() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(5600, 200, 5600), MILL = O.offset(-4, 0, 0), KILN = O.offset(4, 0, 0), LINE = O.offset(0, 0, -13), STAND = O.offset(0, 0, 6);

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ARG.isEmpty() || ARG.contains(name);
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugMachines::yard);
            plan(mc);
        }
        if (t < 120 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20));
            DebugShots.finish("machines");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        PLAN.add(new Step(() -> server(mc, r), wait, null));
    }

    /** Кадр от машины: x — вправо для смотрящего на неё, z — перед лицом. */
    private static void look(Minecraft mc, String name, BlockPos at, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, at, x, y, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, BlockPos at, double x, double y, double z, double tx, double ty, double tz) {
        Vec3 a = Vec3.atBottomCenterOf(at);
        DebugShots.lookFrom(sp, a.x + x, a.y + y, a.z + z, a.x + tx, a.y + ty, a.z + tz);
    }

    private static void rate(Minecraft mc, float tps) {
        run(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(tps), 200);
    }

    private static MachineBlockEntity put(ServerLevel level, BlockPos at, MachineBlock block) {
        var state = block.defaultBlockState().setValue(MachineBlock.FACING, Direction.SOUTH);
        level.setBlock(at, state, Block.UPDATE_ALL);
        block.setPlacedBy(level, at, state, null, ItemStack.EMPTY);
        return Machines.at(level, at);
    }

    /** Работы надолго: гнёзда полны, эфира вдоволь. */
    private static void feed(ServerLevel level, BlockPos at, boolean help, Item... items) {
        MachineBlockEntity be = Machines.at(level, at);
        if (be == null) return;
        be.add(100);
        for (int i = 0; i < be.input().getSlots(); i++) be.input().setStackInSlot(i, i < items.length ? new ItemStack(items[i], 64) : ItemStack.EMPTY);
        for (int i = 0; i < be.output().getSlots(); i++) be.output().setStackInSlot(i, ItemStack.EMPTY);
        if (help) be.insert(be.helper(), 16, false);
    }

    private static void views(Minecraft mc, String n, BlockPos at, double top) {
        look(mc, n + "_front", at, 0, 2.2, 5.6, 0, top * 0.46, -1, 1800);
        look(mc, n + "_34", at, 4.2, 3.2, 3.8, 0, top * 0.42, -1, 1500);
        look(mc, n + "_left", at, -4.6, 2.6, 2.6, 0, top * 0.42, -1, 1500);
        look(mc, n + "_back", at, -3, 3.4, -6.4, 0, top * 0.42, -1, 1500);
        look(mc, n + "_top", at, 1.6, top + 2.6, 2.2, 0, top * 0.6, -1, 1500);
        look(mc, n + "_near", at, 0.5, 1.6, 2.4, 0, 1.2, -1, 1500);
    }

    private static void plan(Minecraft mc) {
        run(mc, (sp, level) -> look(sp, O, 0, 3, 8, 0, 1.6, 0), 6000);
        if (part("mallet")) mallet(mc);
        if (part("merge")) merge(mc);
        if (part("plans")) plans(mc);
        if (!ARG.isEmpty() && ARG.replaceAll("mallet|merge|plans|[,+]", "").isEmpty()) return;
        if (part("build")) {
            rate(mc, 4);
            run(mc, (sp, level) -> {
                put(level, MILL, Reg.MILLSTONES.get());
                put(level, KILN, Reg.ETHER_FURNACE.get());
            }, 2200);
            for (int i = 1; i <= 4; i++) look(mc, "build_" + i, O, 0, 3, 7.4, 0, 1.7, 0, 2000);
            rate(mc, 20);
        } else run(mc, (sp, level) -> {
            put(level, MILL, Reg.MILLSTONES.get());
            put(level, KILN, Reg.ETHER_FURNACE.get());
        }, 4500);
        run(mc, (sp, level) -> {}, 2500);
        if (part("mill")) {
            views(mc, "mill_idle", MILL, 3);
            run(mc, (sp, level) -> feed(level, MILL, false, Items.RAW_IRON, Items.BONE, Items.RAW_COPPER), 4000);
            views(mc, "mill_work", MILL, 3);
            run(mc, (sp, level) -> feed(level, MILL, true, Items.RAW_GOLD), 3000);
            look(mc, "mill_fast", MILL, 2.8, 3.4, 3.4, 0, 1.4, -1, 1500);
        }
        if (part("furnace")) {
            views(mc, "kiln_idle", KILN, 4);
            run(mc, (sp, level) -> feed(level, KILN, false, Items.RAW_IRON, Items.RAW_GOLD), 4000);
            views(mc, "kiln_work", KILN, 4);
            run(mc, (sp, level) -> feed(level, KILN, true, Items.RAW_IRON), 3000);
            look(mc, "kiln_fast", KILN, 2.8, 3, 3.6, 0, 1.6, -1, 1500);
        }
        if (part("mill") || part("furnace")) {
            run(mc, (sp, level) -> {
                level.setDayTime(18000);
                feed(level, MILL, true, Items.RAW_IRON, Items.BONE);
                feed(level, KILN, true, Items.RAW_IRON, Items.RAW_GOLD);
            }, 4000);
            look(mc, "night_both", O, 0, 3, 7.4, 0, 1.7, 0, 1500);
            look(mc, "night_mill", MILL, 2.6, 2.6, 3.4, 0, 1.4, -1, 1500);
            look(mc, "night_kiln", KILN, -2.6, 2.4, 3.6, 0, 1.6, -1, 1500);
            run(mc, (sp, level) -> level.setDayTime(5000), 1500);
        }
        if (part("line")) {
            run(mc, DebugMachines::line, 6000);
            for (int i = 1; i <= 3; i++) look(mc, "line_" + i, LINE, 7.5, 4.6, 5.5, 0, 1.2, 1, 5000);
            look(mc, "line_chest", LINE, 2.6, 2.4, 7.4, 0, 0.8, 3.6, 1500);
            look(mc, "line_jar", LINE, -5.4, 2.4, 2.6, -1.6, 0.8, -1, 1500);
        }
        if (part("stand")) stand(mc);
        if (part("thread")) threads(mc);
        if (part("draw")) draw(mc);
        if (part("caller")) caller(mc);
        if (part("rigwin")) rigWindows(mc);
        if (ARG.contains("gem")) gem(mc);
        if (part("window")) windows(mc);
    }

    // ---------- постройка молотком (п. 4.136) ----------

    private static BlockPos site(int i) {
        return O.offset(-9 + 6 * i, 0, -13);
    }

    /** Поставить блоки постройки; layers — сколько слоёв снизу. */
    private static void lay(ServerLevel level, BlockPos at, MachineKind kind, int layers) {
        MachinePattern p = MachinePattern.of(kind);
        for (int y = 0; y < p.plan.height(); y++) for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
            var s = y < layers ? p.look(x, y, z, Direction.SOUTH) : null;
            level.setBlock(MachineKind.cell(at, Direction.SOUTH, x, y, z), s == null ? Blocks.AIR.defaultBlockState() : s, 2 | 16);
        }
    }

    private static void ghost(Minecraft mc, int i, String shot) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, site(i), 1.9, 1.75, 4.6, 0, 1.35, -1)), 1200, null));
        PLAN.add(new Step(() -> BuildGhost.show(MachineKind.values()[i], site(i), Direction.SOUTH), 2200, shot));
    }

    private static void mallet(Minecraft mc) {
        run(mc, (sp, level) -> {
            sp.getInventory().clearContent();
            sp.getInventory().selected = 0;
            sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
            sp.getInventory().setItem(0, new ItemStack(Reg.ARCHITECT_MALLET.get()));
        }, 500);
        PLAN.add(new Step(() -> mc.options.hideGui = false, 200, null));
        for (int i = 0; i < 4; i++) ghost(mc, i, "ghost_" + MachineKind.values()[i].id);
        // недостроено, и один блок чужой
        for (int i : new int[]{0, 1}) {
            run(mc, (sp, level) -> {
                lay(level, site(i), MachineKind.values()[i], 1);
                level.setBlock(site(i).offset(0, 1, -1), Blocks.DIRT.defaultBlockState(), 3);
                level.setBlock(site(i).offset(-1, 1, 0), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }, 600);
            ghost(mc, i, "half_" + MachineKind.values()[i].id);
        }
        run(mc, (sp, level) -> level.setDayTime(18000), 1200);
        ghost(mc, 3, "ghost_night");
        run(mc, (sp, level) -> level.setDayTime(5000), 800);
        PLAN.add(new Step(() -> {
            BuildGhost.clear();
            mc.options.hideGui = true;
        }, 200, null));
    }

    private static void merge(Minecraft mc) {
        run(mc, (sp, level) -> {
            for (int i = 0; i < 4; i++) lay(level, site(i), MachineKind.values()[i], 4);
        }, 1500);
        for (int i = 0; i < 4; i++) {
            String n = MachineKind.values()[i].id;
            look(mc, "whole_" + n, site(i), 3.2, 3.2, 4.2, 0, 1.3, -1, 1400);
            look(mc, "whole_" + n + "_front", site(i), 0, 2, 5.2, 0, 1.4, -1, 1200);
        }
        for (int i = 0; i < 4; i++) {
            int at = i;
            MachineKind kind = MachineKind.values()[i];
            run(mc, (sp, level) -> look(sp, site(at), 2.6, 2.9, 4.8, 0, 1.5, -1), 900);
            rate(mc, 4);
            run(mc, (sp, level) -> MachinePattern.raise(sp, level, MachinePattern.of(kind).fit(level, site(at), Direction.SOUTH)), 600);
            for (int k = 1; k <= 9; k++) look(mc, "merge_" + kind.id + "_" + k, site(at), 2.6, 2.9, 4.8, 0, 1.5, -1, 900);
            rate(mc, 20);
        }
        run(mc, (sp, level) -> look(sp, O.offset(0, 0, -13), 0, 5, 11, 0, 1.2, 0), 2500);
        look(mc, "merge_done", O.offset(0, 0, -13), 0, 5, 11, 0, 1.2, 0, 1500);
    }

    private static void plans(Minecraft mc) {
        PLAN.add(new Step(() -> mc.options.hideGui = false, 200, null));
        for (String e : new String[]{"millstones", "ether_furnace", "assembly_stand", "ore_caller"}) {
            PLAN.add(new Step(() -> {
                ClientHooks.knowledge.doneEntries.add(ArcanumMod.rl("machines/" + e));
                mc.setScreen(JournalScreen.demo(ArcanumMod.rl("machines"), ArcanumMod.rl("machines/" + e)));
            }, 2000, "plan_" + e));
            PLAN.add(new Step(() -> mc.screen.mouseScrolled(0, 0, 0, -11), 6500, "plan_" + e + "_down"));
        }
        PLAN.add(new Step(() -> {
            mc.setScreen(GuideScreen.at(0));
            if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("machines"));
        }, 2500, "guide_plans"));
        if (ModList.get().isLoaded("jei")) PLAN.add(new Step(() -> {
            mc.setScreen(new InventoryScreen(mc.player));
            arcanum.compat.jei.DebugJei.show("build");
        }, 7000, "jei_build"));
        PLAN.add(new Step(() -> {
            mc.setScreen(null);
            mc.options.hideGui = true;
        }, 500, null));
    }

    // ---------- стан и нитевод (п. 4.133) ----------

    /** Чертёж по раскладке: девять вещей, null — пусто. */
    private static ItemStack print(ServerLevel level, Item... cells) {
        List<ItemStack> grid = new ArrayList<>();
        for (int i = 0; i < 9; i++) grid.add(i < cells.length && cells[i] != null ? new ItemStack(cells[i]) : ItemStack.EMPTY);
        var s = arcanum.machine.Blueprint.search(level, null, grid);
        ItemStack paper = new ItemStack(Reg.BLUEPRINT.get());
        if (s.holder() != null) paper.set(Reg.BLUEPRINT_DATA.get(), arcanum.machine.Blueprint.of(s.holder().id(), grid, s.result()));
        return paper;
    }

    private static final Item[] CLOCK = {null, Items.GOLD_INGOT, null, Items.GOLD_INGOT, Items.REDSTONE, Items.GOLD_INGOT, null, Items.GOLD_INGOT, null};
    private static final Item[] DISPENSER = {Items.COBBLESTONE, Items.COBBLESTONE, Items.COBBLESTONE, Items.COBBLESTONE, Items.BOW, Items.COBBLESTONE, Items.COBBLESTONE, Items.REDSTONE, Items.COBBLESTONE};
    private static final Item[] BREWER = {null, Items.BLAZE_ROD, null, Items.COBBLESTONE, Items.COBBLESTONE, Items.COBBLESTONE, null, null, null};
    private static final Item[] JUKE = {Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.DIAMOND, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS};
    private static final Item[] ENCHANT = {null, Items.BOOK, null, Items.DIAMOND, Items.OBSIDIAN, Items.DIAMOND, Items.OBSIDIAN, Items.OBSIDIAN, Items.OBSIDIAN};

    private static arcanum.machine.AssemblyStandBlockEntity bench(ServerLevel level, BlockPos at) {
        if (!(Machines.at(level, at) instanceof arcanum.machine.AssemblyStandBlockEntity be)) {
            put(level, at, Reg.ASSEMBLY_STAND.get());
            return (arcanum.machine.AssemblyStandBlockEntity) Machines.at(level, at);
        }
        return be;
    }

    /** Чертёж и вдоволь деталей; full = false — детали лежат, но одной не хватает. */
    private static void order(ServerLevel level, BlockPos at, boolean full, Item... cells) {
        var be = bench(level, at);
        for (int i = 0; i < be.input().getSlots(); i++) be.input().setStackInSlot(i, ItemStack.EMPTY);
        for (int i = 0; i < be.output().getSlots(); i++) be.output().setStackInSlot(i, ItemStack.EMPTY);
        be.add(100);
        be.plan().setStackInSlot(0, print(level, cells));
        List<Item> kinds = java.util.Arrays.stream(cells).filter(java.util.Objects::nonNull).distinct().toList();
        for (int i = 0; i < kinds.size() - (full ? 0 : 1); i++) be.input().setStackInSlot(i, new ItemStack(kinds.get(i), kinds.get(i).getDefaultMaxStackSize()));
    }

    private static void stand(Minecraft mc) {
        rate(mc, 4);
        run(mc, (sp, level) -> bench(level, STAND), 1500);
        for (int i = 1; i <= 3; i++) look(mc, "stand_build_" + i, STAND, 3.4, 2.8, 4.6, 0, 1.3, -1, 2200);
        rate(mc, 20);
        run(mc, (sp, level) -> {}, 3500);
        views(mc, "stand_idle", STAND, 3);
        run(mc, (sp, level) -> order(level, STAND, false, DISPENSER), 1500);
        look(mc, "stand_parts", STAND, 1.4, 3.4, 2.6, 0, 1.0, -1, 1500);
        run(mc, (sp, level) -> order(level, STAND, true, ENCHANT), 200);
        rate(mc, 4); // вчетверо… впятеро медленнее: видно каждый жест
        for (int i = 1; i <= 12; i++) look(mc, "stand_work_" + (i < 10 ? "0" : "") + i, STAND, i % 2 == 0 ? 2.6 : -1.6, 3.2, 3.0, 0, 1.3, -1, 1700);
        rate(mc, 20);
        run(mc, (sp, level) -> order(level, STAND, true, CLOCK), 2500);
        views(mc, "stand_run", STAND, 3);
        run(mc, (sp, level) -> {
            level.setDayTime(18000);
            order(level, STAND, true, JUKE);
        }, 3000);
        look(mc, "stand_night", STAND, 2.8, 2.8, 3.6, 0, 1.3, -1, 1500);
        run(mc, (sp, level) -> level.setDayTime(5000), 1000);
    }

    private static void reel(ServerLevel level, BlockPos at, Direction facing) {
        level.setBlock(at, Reg.THREAD_REEL.get().defaultBlockState().setValue(arcanum.machine.ThreadReelBlock.FACING, facing), Block.UPDATE_ALL);
    }

    private static void link(ServerLevel level, BlockPos a, BlockPos b) {
        if (level.getBlockEntity(a) instanceof arcanum.machine.ThreadReelBlockEntity r) r.link(b);
    }

    private static final BlockPos SRC = O.offset(-9, 0, 8), POST = O.offset(-9, 0, -6), END = O.offset(5, 0, -6);

    private static void threads(Minecraft mc) {
        run(mc, (sp, level) -> {
            level.setBlock(SRC, Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
            Item[] many = {Items.IRON_INGOT, Items.APPLE, Items.DIAMOND_PICKAXE, Items.AMETHYST_SHARD, Items.OAK_LOG, Items.LANTERN, Items.GOLDEN_CARROT, Items.EMERALD};
            if (level.getBlockEntity(SRC) instanceof BaseContainerBlockEntity b) for (int i = 0; i < 27; i++) b.setItem(i, new ItemStack(many[i % many.length], Math.min(64, many[i % many.length].getDefaultMaxStackSize())));
            for (int y = 0; y < 3; y++) level.setBlock(POST.above(y), Blocks.POLISHED_ANDESITE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(END, Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
            reel(level, SRC.above(), Direction.UP);
            reel(level, POST.above(3), Direction.UP);
            reel(level, END.above(), Direction.UP);
            reel(level, POST.above(1).south(), Direction.SOUTH);
            link(level, SRC.above(), POST.above(3));
            link(level, POST.above(3), END.above());
            look(sp, SRC, 5, 3.4, 3.5, 0, 1.2, -5);
        }, 6000);
        look(mc, "thread_far", SRC, 7, 4, 4.5, 1, 1.4, -6, 1500);
        look(mc, "thread_start", SRC, 1.8, 2.2, 1.8, 0, 1.3, -1.2, 1500);
        look(mc, "thread_side", SRC, 3.6, 2.0, -5, 0, 1.9, -6, 1500);
        look(mc, "thread_post", POST, 2.6, 3.8, 2.6, 0, 2.6, 0, 1500);
        look(mc, "thread_end", END, -2.2, 2.2, 2.2, 0, 1.2, 0, 1500);
        run(mc, (sp, level) -> {
            level.setDayTime(18000);
            if (level.getBlockEntity(SRC.above()) instanceof arcanum.machine.ThreadReelBlockEntity r) r.setFilter(new ItemStack(Items.EMERALD));
        }, 5000);
        look(mc, "thread_night", SRC, 6, 3.4, 3.5, 0, 1.6, -5, 1500);
        look(mc, "thread_filter", SRC, 1.2, 1.9, 1.3, 0, 1.4, 0, 1500);
        run(mc, (sp, level) -> level.setDayTime(5000), 800);
        // нить в руке: коснуться и отойти
        run(mc, (sp, level) -> {
            look(sp, POST, 0.4, 0, 3, 0, 1.5, 0.6);
            sp.getInventory().clearContent();
            var hit = new net.minecraft.world.phys.BlockHitResult(POST.above(1).south().getCenter(), Direction.SOUTH, POST.above(1).south(), false);
            sp.gameMode.useItemOn(sp, level, ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        }, 1200);
        look(mc, "thread_hand", POST, 3.4, 0.6, 5.5, 0, 1.4, 0.6, 1500);
        PLAN.add(new Step(() -> mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT), 1500, "thread_hand_tp"));
        PLAN.add(new Step(() -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON), 300, null));
        run(mc, (sp, level) -> { // отпустить нить: коснуться того же нитевода
            look(sp, POST, 0.4, 0, 3, 0, 1.5, 0.6);
            var hit = new net.minecraft.world.phys.BlockHitResult(POST.above(1).south().getCenter(), Direction.SOUTH, POST.above(1).south(), false);
            sp.gameMode.useItemOn(sp, level, ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        }, 500);
    }

    private static void draw(Minecraft mc) {
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                order(level, STAND, false, ENCHANT);
                sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
                sp.getInventory().clearContent();
                sp.getInventory().selected = 0;
                sp.getInventory().setItem(0, new ItemStack(Reg.BLUEPRINT.get(), 3));
                sp.getInventory().setItem(1, print(level, CLOCK));
                sp.getInventory().setItem(2, print(level, JUKE));
                sp.getInventory().setItem(3, new ItemStack(Reg.THREAD_REEL_ITEM.get(), 4));
                sp.getInventory().setItem(4, new ItemStack(Reg.ASSEMBLY_STAND_ITEM.get()));
                look(sp, STAND, 0.6, 1.7, 3.6, 0, 1.3, -0.4);
            });
        }, 3000, "monocle_stand"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> Reg.BLUEPRINT.get().use(level, sp, net.minecraft.world.InteractionHand.MAIN_HAND)), 2000, "blueprint_empty"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            if (sp.containerMenu instanceof arcanum.machine.BlueprintMenu m) m.fill(java.util.Arrays.stream(ENCHANT).map(i -> i == null ? ItemStack.EMPTY : new ItemStack(i)).toList());
        }), 1500, "blueprint_ok"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            if (sp.containerMenu instanceof arcanum.machine.BlueprintMenu m) m.fill(java.util.stream.Stream.of(Items.COPPER_INGOT, Items.STRING, Items.COPPER_INGOT, Items.STRING, Items.ENDER_PEARL, Items.STRING, Items.COPPER_INGOT, Items.STRING, Items.COPPER_INGOT).map(ItemStack::new).toList());
        }), 1500, "blueprint_unknown"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            arcanum.research.PlayerKnowledge.of(sp).doneEntries.add(ArcanumMod.rl("machines/thread_reel"));
            if (sp.containerMenu instanceof arcanum.machine.BlueprintMenu m) m.fill(m.grid());
        }), 1500, "blueprint_runic"));
        PLAN.add(new Step(() -> {
            if (mc.player != null) mc.player.closeContainer();
        }, 400, null));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> sp.openMenu(Machines.at(level, STAND), STAND)), 2000, "window_stand_parts"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> ((arcanum.machine.AssemblyStandBlockEntity) Machines.at(level, STAND)).plan().setStackInSlot(0, ItemStack.EMPTY)), 1500, "window_stand_noplan"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> order(level, STAND, true, JUKE)), 2500, "window_stand_work"));
        PLAN.add(new Step(() -> {
            if (mc.player != null) mc.player.closeContainer();
        }, 400, null));
        for (String e : new String[]{"thread_reel", "assembly_stand"})
            PLAN.add(new Step(() -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("machines"), ArcanumMod.rl("machines/" + e))), 2200, "journal_" + e));
        PLAN.add(new Step(() -> {
            mc.setScreen(null);
            mc.options.hideGui = true;
        }, 500, null));
    }

    // ---------- рудный зов (п. 4.134) ----------

    private static final BlockPos CALL = O.offset(9, 0, -8);
    private static final Block[] ORES = {Blocks.IRON_ORE, Blocks.COPPER_ORE, Blocks.GOLD_ORE, Blocks.REDSTONE_ORE, Blocks.EMERALD_ORE};

    /** Кусок породы под площадкой, жилы видны на срезе. */
    private static void rockBelow(ServerLevel level) {
        for (int x = -5; x <= 5; x++) for (int z = -4; z <= 5; z++) for (int y = -2; y >= -10; y--) {
            int h = Math.floorMod(x * 73 + z * 151 + y * 211, 97);
            Block b = h < 15 ? ORES[h % ORES.length] : h < 24 ? Blocks.ANDESITE : Blocks.STONE;
            level.setBlock(CALL.offset(x, y, z), b.defaultBlockState(), 2);
        }
    }

    private static arcanum.machine.OreCallerBlockEntity rig(ServerLevel level) {
        if (!(Machines.at(level, CALL) instanceof arcanum.machine.OreCallerBlockEntity)) put(level, CALL, Reg.ORE_CALLER.get());
        return (arcanum.machine.OreCallerBlockEntity) Machines.at(level, CALL);
    }

    private static void caller(Minecraft mc) {
        rate(mc, 4);
        run(mc, (sp, level) -> rig(level), 1500);
        for (int i = 1; i <= 3; i++) look(mc, "caller_build_" + i, CALL, 3.4, 2.8, 4.6, 0, 1.3, -1, 2200);
        rate(mc, 20);
        run(mc, (sp, level) -> {}, 3500);
        views(mc, "caller_idle", CALL, 3);
        run(mc, (sp, level) -> {
            rockBelow(level);
            var be = rig(level);
            be.add(100);
            be.input().setStackInSlot(0, ItemStack.EMPTY); // услышать породу заново
        }, 3000);
        look(mc, "caller_well", CALL, 0.4, 3.6, 1.6, 0, 0.6, -1, 1200);
        rate(mc, 4);
        for (int i = 1; i <= 9; i++) look(mc, "caller_work_" + i, CALL, i % 2 == 0 ? 2.8 : -2.2, 2.6, 3.2, 0, 1.2, -0.8, 2600);
        rate(mc, 20);
        run(mc, (sp, level) -> rig(level).add(100), 500);
        views(mc, "caller_run", CALL, 3);
        look(mc, "caller_cut_1", CALL, 11, -3, 7, 0, -5, 0, 1500);
        look(mc, "caller_cut_2", CALL, 11, -3, 7, 0, -5, 0, 15000);
        // вся линия: жернова, горн, сундук
        run(mc, (sp, level) -> {
            put(level, CALL.south(3), Reg.MILLSTONES.get());
            put(level, CALL.south(6), Reg.ETHER_FURNACE.get());
            level.setBlock(CALL.south(7), Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
            for (int i : new int[]{0, 3, 6}) {
                MachineBlockEntity m = Machines.at(level, CALL.south(i));
                m.add(100);
                m.insert(m.helper(), 16, false);
            }
        }, 14000);
        run(mc, (sp, level) -> {
            for (int i : new int[]{0, 3, 6}) Machines.at(level, CALL.south(i)).add(100);
        }, 10000);
        look(mc, "caller_line_1", CALL, -7.5, 4.8, 3, 0, 1.2, 2.5, 1500);
        look(mc, "caller_line_2", CALL, -5, 3, 11, 0, 1.2, 3, 1500);
        run(mc, (sp, level) -> level.setDayTime(18000), 2500);
        look(mc, "caller_line_night", CALL, -7.5, 4.8, 3, 0, 1.2, 2.5, 1500);
        look(mc, "caller_night", CALL, 2.8, 2.8, 3.6, 0, 1.3, -1, 1500);
        run(mc, (sp, level) -> level.setDayTime(5000), 1000);
    }

    /** Отвес вблизи: стоит, зовёт, ночью. */
    private static void gem(Minecraft mc) {
        run(mc, (sp, level) -> {
            rockBelow(level);
            var be = rig(level);
            be.add(100);
            be.input().setStackInSlot(0, new ItemStack(Items.QUARTZ));
        }, 5000);
        look(mc, "gem_idle", CALL, 0.5, 1.6, 2.4, 0, 1.4, -1, 1200);
        run(mc, (sp, level) -> rig(level).input().setStackInSlot(0, ItemStack.EMPTY), 2500);
        for (int i = 1; i <= 4; i++) look(mc, "gem_work_" + i, CALL, i % 2 == 0 ? 2.4 : 0.5, 1.7, 2.4, 0, 1.4, -1, 1500);
        run(mc, (sp, level) -> level.setDayTime(18000), 1500);
        look(mc, "gem_night", CALL, 2.4, 1.9, 2.6, 0, 1.4, -1, 1500);
        run(mc, (sp, level) -> level.setDayTime(5000), 500);
    }

    private static void rigWindows(Minecraft mc) {
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                rockBelow(level);
                var be = rig(level);
                be.add(60);
                be.input().setStackInSlot(0, new ItemStack(Items.RAW_IRON));
                be.input().setStackInSlot(1, new ItemStack(Items.EMERALD));
                sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
                sp.getInventory().clearContent();
                sp.getInventory().setItem(0, new ItemStack(Reg.ORE_CALLER_ITEM.get()));
                look(sp, CALL, 0.6, 1.7, 3.6, 0, 1.3, -0.4);
            });
        }, 6500, "monocle_caller"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> sp.openMenu(Machines.at(level, CALL), CALL)), 2000, "window_caller"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            var be = rig(level);
            be.input().setStackInSlot(0, new ItemStack(Items.QUARTZ));
            be.input().setStackInSlot(1, ItemStack.EMPTY);
        }), 6000, "window_caller_dry"));
        PLAN.add(new Step(() -> {
            if (mc.player != null) mc.player.closeContainer();
        }, 400, null));
        for (String e : new String[]{"", "ore_caller"})
            PLAN.add(new Step(() -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("machines"), e.isEmpty() ? null : ArcanumMod.rl("machines/" + e))), 2200, "journal_rig_" + (e.isEmpty() ? "tab" : e)));
        PLAN.add(new Step(() -> {
            mc.setScreen(GuideScreen.at(0));
            if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("machines"));
        }, 2200, "guide_rig"));
        PLAN.add(new Step(() -> {
            mc.setScreen(null);
            mc.options.hideGui = true;
        }, 500, null));
    }

    private static void windows(Minecraft mc) {
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
                feed(level, MILL, true, Items.RAW_IRON, Items.BONE);
                feed(level, KILN, false);
                MachineBlockEntity k = Machines.at(level, KILN);
                k.input().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 16));
                k.input().setStackInSlot(1, new ItemStack(Reg.STAR_FRAGMENT.get(), 8));
                k.insert(ArcanumMod.rl("lux"), 1, false);
                look(sp, MILL, 0.6, 1.7, 3.4, 0, 1.2, -0.4);
            });
        }, 3000, "monocle_mill"));
        look(mc, "monocle_kiln", KILN, 0.6, 1.7, 3.6, 0, 1.4, -0.4, 2000);
        run(mc, (sp, level) -> look(sp, MILL, 0.6, 1.7, 3.4, 0, 1.2, -0.4), 800);
        PLAN.add(new Step(() -> server(mc, (sp, level) -> sp.openMenu(Machines.at(level, MILL), MILL)), 2500, "window_mill"));
        PLAN.add(new Step(() -> {
            if (mc.player != null) mc.player.closeContainer();
        }, 400, null));
        run(mc, (sp, level) -> look(sp, KILN, 0.6, 1.7, 3.6, 0, 1.4, -0.4), 800);
        PLAN.add(new Step(() -> server(mc, (sp, level) -> sp.openMenu(Machines.at(level, KILN), KILN)), 2500, "window_kiln_wait"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            MachineBlockEntity k = Machines.at(level, KILN);
            for (String e : new String[]{"metallum", "lux", "magia"}) k.insert(ArcanumMod.rl(e), 16, false);
            k.insert(k.helper(), 16, false);
        }), 3000, "window_kiln_work"));
        PLAN.add(new Step(() -> {
            if (mc.player != null) mc.player.closeContainer();
        }, 600, null));
        for (String e : new String[]{"", "millstones", "crushed_metal", "ether_furnace", "alloys"})
            PLAN.add(new Step(() -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("machines"), e.isEmpty() ? null : ArcanumMod.rl("machines/" + e))), 2500, "journal_" + (e.isEmpty() ? "tab" : e)));
        PLAN.add(new Step(() -> {
            mc.setScreen(GuideScreen.at(0));
            if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("machines"));
        }, 2500, "guide"));
        if (ModList.get().isLoaded("jei")) for (String c : new String[]{"milling", "alloying"}) PLAN.add(new Step(() -> {
            mc.setScreen(new InventoryScreen(mc.player));
            arcanum.compat.jei.DebugJei.show(c);
        }, 3000, "jei_" + c));
        PLAN.add(new Step(() -> {
            mc.setScreen(null);
            mc.options.hideGui = true;
        }, 500, null));
    }

    /** Воронка кормит жернова, те — горн, горн — сундук; помощница приходит из банки по трубке. */
    private static void line(ServerPlayer sp, ServerLevel level) {
        put(level, LINE, Reg.MILLSTONES.get()).add(100);
        BlockPos kiln = LINE.offset(0, 0, 3);
        put(level, kiln, Reg.ETHER_FURNACE.get()).add(100);
        level.setBlock(kiln.south(), Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        BlockPos hopper = LINE.offset(0, 3, -1);
        level.setBlock(hopper, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN), Block.UPDATE_ALL);
        level.setBlock(hopper.above(), Blocks.BARREL.defaultBlockState().setValue(net.minecraft.world.level.block.BarrelBlock.FACING, Direction.UP), Block.UPDATE_ALL);
        if (level.getBlockEntity(hopper.above()) instanceof BaseContainerBlockEntity b) for (int i = 0; i < 6; i++) b.setItem(i, new ItemStack(i % 2 == 0 ? Items.RAW_IRON : Items.RAW_COPPER, 64));
        jar(level, LINE.offset(-3, 0, -1), "motus");
        tube(level, LINE.offset(-2, 0, -1));
        jar(level, kiln.offset(-3, 0, -1), "ignis");
        tube(level, kiln.offset(-2, 0, -1));
        look(sp, LINE, 7.5, 4.6, 5.5, 0, 1.2, 1);
    }

    private static void jar(ServerLevel level, BlockPos at, String essence) {
        level.setBlock(at, Reg.ESSENCE_JAR.get().defaultBlockState(), Block.UPDATE_ALL);
        if (level.getBlockEntity(at) instanceof EssenceJarBlockEntity j) j.setData(new JarData(Optional.of(ArcanumMod.rl(essence)), 200, Optional.empty()));
    }

    private static void tube(ServerLevel level, BlockPos at) {
        level.setBlock(at, Reg.TUBE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(at, Block.updateFromNeighbourShapes(level.getBlockState(at), level, at), Block.UPDATE_ALL);
    }

    private static void yard(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        if (sp.serverLevel() != level) sp.teleportTo(level, O.getX(), O.getY() + 4, O.getZ(), 0, 0);
        for (int x = -14; x <= 14; x++) for (int z = -20; z <= 12; z++) {
            for (int y = 7; y >= 0; y--) if (!level.getBlockState(O.offset(x, y, z)).isAir()) level.setBlock(O.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            boolean edge = Math.abs(x) == 14 || z == -20 || z == 12;
            level.setBlock(O.offset(x, -1, z), (edge ? Blocks.SPRUCE_LOG : Math.floorMod(x * 31 + z * 17, 7) == 0 ? Blocks.ANDESITE : Blocks.SMOOTH_STONE).defaultBlockState(), 2);
        }
        level.getEntitiesOfClass(Entity.class, new AABB(O).inflate(24), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        look(sp, O, 0, 3, 8, 0, 1.6, 0);
    }

    private static void server(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> run) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null) run.accept(sp, sp.serverLevel());
        });
    }
}
