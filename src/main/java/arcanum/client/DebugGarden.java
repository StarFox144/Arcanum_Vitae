package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.garden.EssenceFlowerBlock;
import arcanum.garden.Garden;
import arcanum.garden.GreenhouseSunBlock;
import arcanum.machine.MachineBlock;
import arcanum.machine.Machines;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=garden} (п. 4.143), {@code -PdebugArg=} — части через «+»: {@code beds} — все формы и стадии,
 * {@code brush} — скрещивание, {@code house} — теплица, {@code reaper} — жнец на поле, {@code win} — окна и значки.
 */
final class DebugGarden {
    private DebugGarden() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(5760, 200, 5600), HOUSE = O.offset(-26, 0, 0), FIELD = O.offset(26, 0, 0);
    /** По эссенции на форму в каждом ряду: первичные, потом составные. */
    private static final String[][] ROWS = {{"aqua", "chaos", "ignis", "ordo", "terra", "ventus"}, {"gelum", "umbra", "potentia", "vitrum", "herba", "anima"}, {"vita", "mors", "lux", "metallum", "bestia", "vacuum"}};

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ARG.isEmpty() || ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugGarden::yard);
            plan(mc);
        }
        if (t < 120 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            DebugShots.finish("garden");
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

    private static void look(Minecraft mc, String name, BlockPos at, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, at, x, y, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, BlockPos at, double x, double y, double z, double tx, double ty, double tz) {
        Vec3 a = Vec3.atBottomCenterOf(at);
        DebugShots.lookFrom(sp, a.x + x, a.y + y, a.z + z, a.x + tx, a.y + ty, a.z + tz);
    }

    private static ResourceLocation id(String s) {
        return ArcanumMod.rl(s);
    }

    private static void flower(ServerLevel level, BlockPos at, String essence, int quality, int age) {
        level.setBlock(at.below(), Reg.LIVING_SOIL.get().defaultBlockState(), 3);
        Garden.plant(level, at, id(essence), quality);
        level.setBlock(at, level.getBlockState(at).setValue(EssenceFlowerBlock.AGE, age), 3);
    }

    private static void plan(Minecraft mc) {
        run(mc, (sp, level) -> look(sp, O, 0, 4, 8, 0, 0.5, 0), 6000);
        if (part("beds")) {
            look(mc, "beds_all", O, 0, 5, 8.5, 0, 0.3, 0, 2500);
            look(mc, "beds_side", O, 7.5, 3, 5, 0, 0.3, 0, 1500);
            for (int f = 0; f < 6; f++) look(mc, "form_" + ROWS[0][f], O, -5 + 2 * f + 0.7, 1.7, 5.2, -5 + 2 * f, 0.55, 3, 1500);
            look(mc, "row_mid", O, -3, 1.9, 2.6, -2.6, 0.5, 0, 1500);
            look(mc, "row_mid2", O, 3, 1.9, 2.6, 2.6, 0.5, 0, 1500);
            look(mc, "row_back", O, -3, 2.2, -0.9, -2.6, 0.5, -3, 1500);
            look(mc, "row_back2", O, 3, 2.2, -0.9, 2.6, 0.5, -3, 1500);
            look(mc, "ages", O, 0, 1.8, -4.2, 0, 0.4, -7, 1500);
            run(mc, (sp, level) -> level.setDayTime(18000), 1500);
            look(mc, "beds_night", O, 0, 4, 7.5, 0, 0.3, 0, 1500);
            run(mc, (sp, level) -> level.setDayTime(5000), 1000);
        }
        if (part("brush")) {
            BlockPos b = O.offset(9, 0, 6);
            run(mc, (sp, level) -> {
                for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) level.setBlock(b.offset(x, -1, z), Reg.LIVING_SOIL.get().defaultBlockState(), 3);
                flower(level, b.offset(-1, 0, 0), "ignis", 2, 3);
                flower(level, b.offset(1, 0, 0), "ordo", 2, 3);
                look(sp, b, 0.6, 1.9, 3.2, 0, 0.5, 0);
            }, 3000);
            for (int i = 1; i <= 3; i++) {
                run(mc, (sp, level) -> {
                    for (int z = -1; z <= 0; z++) level.setBlock(b.offset(0, 0, z), Blocks.AIR.defaultBlockState(), 3);
                    flower(level, b.offset(-1, 0, 0), "ignis", 2, 3);
                    flower(level, b.offset(1, 0, 0), "ordo", 2, 3);
                    level.setBlock(b.offset(0, -1, 1), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    Garden.spread(level, b.offset(-1, 0, 0), level.getBlockState(b.offset(-1, 0, 0)), true);
                }, 50);
                look(mc, "brush_" + i, b, 0.6, 1.9, 3.2, 0, 0.5, 0, 250L * i);
            }
        }
        if (part("house")) {
            run(mc, (sp, level) -> {
                house(level);
                look(sp, HOUSE, 7, 4.5, 9, 0, 1.6, 0);
            }, 9000);
            look(mc, "house_out", HOUSE, 7, 4.5, 9, 0, 1.6, 0, 1500);
            look(mc, "house_in", HOUSE, 2.4, 1.9, 2.4, -1.5, 1.7, -2, 1500);
            look(mc, "house_sun", HOUSE, 1.4, 2.0, 1.6, 0, 3.0, 0, 1500);
            run(mc, (sp, level) -> level.setDayTime(18000), 1500);
            look(mc, "house_night", HOUSE, 7, 4.5, 9, 0, 1.6, 0, 1500);
            look(mc, "house_in_night", HOUSE, 2.4, 1.9, 2.4, -1.5, 1.7, -2, 1500);
            run(mc, (sp, level) -> {
                level.setDayTime(5000);
                level.setBlock(HOUSE.offset(0, 1, 4), Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(HOUSE.offset(1, 0, -1), Reg.GREENHOUSE_SUN.get().defaultBlockState(), 3);
            }, 8000);
            look(mc, "house_dark", HOUSE, 2.2, 2.0, 1.8, 0.4, 1.6, -0.6, 1500);
        }
        if (part("reaper")) reaper(mc);
        if (part("win")) windows(mc);
    }

    private static void reaper(Minecraft mc) {
        run(mc, (sp, level) -> {
            field(level);
            look(sp, FIELD, 5, 5, 8, 0, 1, -1);
        }, 7000);
        look(mc, "reaper_front", FIELD, 0, 2.6, 5.2, 0, 1.3, -1, 1500);
        look(mc, "reaper_34", FIELD, 3.6, 3.4, 3.2, 0, 1.2, -1, 1500);
        look(mc, "reaper_back", FIELD, -3, 3.2, -6, 0, 1.2, -1, 1500);
        look(mc, "reaper_top", FIELD, 1.4, 5.4, 2, 0, 1.4, -1, 1500);
        run(mc, (sp, level) -> {
            var be = Machines.at(level, FIELD);
            be.add(100);
            be.insert(be.helper(), 16, false);
            be.input().setStackInSlot(0, Garden.seed(id("ignis"), 1).copyWithCount(16));
            be.input().setStackInSlot(1, new ItemStack(Items.WHEAT_SEEDS, 32));
        }, 1500);
        for (int i = 1; i <= 6; i++) {
            run(mc, (sp, level) -> {
                var be = Machines.at(level, FIELD);
                for (int s = 0; s < be.output().getSlots(); s++) be.output().setStackInSlot(s, ItemStack.EMPTY);
            }, 50);
            look(mc, "reaper_run_" + i, FIELD, 4.6, 3.6, 5.2, 0, 0.8, -1, 700);
        }
        run(mc, (sp, level) -> level.setDayTime(18000), 1000);
        look(mc, "reaper_night", FIELD, 5.5, 4.6, 6.5, 0, 0.8, -1, 1500);
        run(mc, (sp, level) -> level.setDayTime(5000), 500);
    }

    private static void windows(Minecraft mc) {
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                sp.getInventory().clearContent();
                sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
                int i = 0;
                for (ItemStack s : List.of(Garden.seed(id("ignis"), 1), Garden.seed(id("aqua"), 2), Garden.seed(id("herba"), 3), Garden.seed(id("umbra"), 1), Garden.seed(id("lux"), 2),
                        new ItemStack(Reg.LIVING_SOIL_ITEM.get()), new ItemStack(Reg.GREENHOUSE_SUN.get()), new ItemStack(Reg.RUNE_REAPER.get()), new ItemStack(Items.BRUSH))) sp.getInventory().setItem(i++, s);
                look(sp, O, 0.4, 1.6, 5, 1, 0.5, 3);
            });
        }, 5000, "monocle_flower"));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            if (Machines.at(level, FIELD) == null) field(level);
            look(sp, FIELD, 0, 2, 3, 0, 1.2, -1);
        }), 6000, null));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> sp.openMenu(Machines.at(level, FIELD), FIELD)), 2000, "window_reaper"));
        PLAN.add(new Step(() -> {
            if (mc.player != null) mc.player.closeContainer();
        }, 400, null));
        PLAN.add(new Step(() -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)), 1500, "inventory"));
        PLAN.add(new Step(() -> {
            mc.setScreen(new GuideScreen());
            if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("garden"));
        }, 2000, "guide_garden"));
        PLAN.add(new Step(() -> mc.setScreen(null), 300, null));
    }

    // ---------- площадки ----------

    private static void house(ServerLevel level) {
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) for (int y = 0; y <= 5; y++) {
            int ax = Math.abs(x), az = Math.abs(z);
            boolean corner = ax == 4 && az == 4, wall = ax == 4 || az == 4;
            Block b = y == 5 ? (ax <= 2 && az <= 2 ? Blocks.GLASS : null) : y == 4 ? (wall ? Reg.MOON_MARBLE.get() : ax == 3 || az == 3 ? Blocks.GLASS : null) : !wall ? null : corner || y == 0 ? Reg.MOON_MARBLE.get() : Blocks.GLASS;
            level.setBlock(HOUSE.offset(x, y, z), (b == null ? Blocks.AIR : b).defaultBlockState(), 2);
        }
        for (int y = 0; y < 2; y++) level.setBlock(HOUSE.offset(0, y, 4), Blocks.SPRUCE_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, y == 0 ? net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER : net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 2);
        String[] kinds = {"herba", "ignis", "aqua", "vita", "ventus", "lux", "terra"};
        for (int i = 0; i < 7; i++) {
            flower(level, HOUSE.offset(-3, 0, i - 3), kinds[i], 1 + i % 3, 1 + i % 3);
            flower(level, HOUSE.offset(i - 3, 0, -3), kinds[6 - i], 1 + i % 3, 3);
            level.setBlock(HOUSE.offset(3, -1, i - 3), Reg.LIVING_SOIL.get().defaultBlockState(), 2);
            level.setBlock(HOUSE.offset(3, 0, i - 3), ((CropBlock) (i % 2 == 0 ? Blocks.WHEAT : Blocks.CARROTS)).getStateForAge(Math.min(7, 2 + i)), 2);
        }
        level.setBlock(HOUSE.offset(0, 4, 0), Reg.GREENHOUSE_SUN.get().defaultBlockState().setValue(GreenhouseSunBlock.HANGING, true), 3);
    }

    private static void field(ServerLevel level) {
        MachineBlock block = Reg.RUNE_REAPER.get();
        var state = block.defaultBlockState().setValue(MachineBlock.FACING, Direction.SOUTH);
        level.setBlock(FIELD, state, 3);
        block.setPlacedBy(level, FIELD, state, null, ItemStack.EMPTY);
        BlockPos c = FIELD.offset(0, 0, -1);
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            if (Math.abs(x) <= 1 && Math.abs(z) <= 1) continue;
            BlockPos p = c.offset(x, 0, z);
            if (Math.floorMod(x + z, 9) == 0) level.setBlock(p.below(), Reg.LIVING_SOIL.get().defaultBlockState(), 3);
            else if (x < 0) {
                level.setBlock(p.below(), Blocks.FARMLAND.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, 7), 2);
                level.setBlock(p, ((CropBlock) Blocks.WHEAT).getStateForAge(Math.floorMod(x * 5 + z * 3, 3) == 0 ? 7 : 4), 2);
            } else flower(level, p, ROWS[Math.floorMod(z, 3)][Math.floorMod(x * 2 + z, 6)], 1 + Math.floorMod(x, 3), Math.floorMod(x + 2 * z, 3) == 0 ? 3 : 1);
        }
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
        for (int x = -36; x <= 36; x++) for (int z = -12; z <= 11; z++) {
            for (int y = 7; y >= 0; y--) if (!level.getBlockState(O.offset(x, y, z)).isAir()) level.setBlock(O.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(O.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            level.setBlock(O.offset(x, -2, z), Blocks.DIRT.defaultBlockState(), 2);
        }
        level.getEntitiesOfClass(Entity.class, new AABB(O).inflate(50), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (int x = -36; x <= 36; x += 16) for (int z = -12; z <= 16; z += 14) ChunkAura.set(level, O.offset(x, 0, z), ChunkAura.get(level, O.offset(x, 0, z)).withEther(200));
        for (int r = 0; r < 3; r++) for (int f = 0; f < 6; f++) flower(level, O.offset(-5 + 2 * f, 0, 3 - 3 * r), ROWS[r][f], 1 + r, 3);
        for (int i = 0; i < 8; i++) flower(level, O.offset(i - 4 + (i > 3 ? 1 : 0), 0, -7), i < 4 ? "ignis" : "herba", 1, i % 4);
        look(sp, O, 0, 4, 8, 0, 0.5, 0);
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
