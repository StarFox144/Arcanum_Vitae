package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.logistics.EssenceJarBlockEntity;
import arcanum.logistics.JarData;
import arcanum.machine.MachineBlock;
import arcanum.machine.MachineBlockEntity;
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
 */
final class DebugMachines {
    private DebugMachines() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(5600, 200, 5600), MILL = O.offset(-4, 0, 0), KILN = O.offset(4, 0, 0), LINE = O.offset(0, 0, -13);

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
        if (part("window")) windows(mc);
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
