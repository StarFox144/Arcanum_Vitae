package arcanum.client;

import arcanum.core.Reg;
import arcanum.decor.MovingBlock;
import arcanum.decor.Seat;
import arcanum.decor.SeatBlock;
import arcanum.decor.ShowBlock;
import arcanum.decor.ShowBlockEntity;
import arcanum.decor.TelescopeBlock;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=decor} (п. 4.128): кабинет мага из новой мебели и каждая вещь вблизи. {@code -PdebugArg=} — части
 * через «+»: {@code room} — кабинет днём и ночью; {@code seats} — кресло, скамья, цвета, поза сидящего; {@code light} — свечи и
 * люстра; {@code sky} — сфера и телескоп; {@code show} — витрина, полка, шкафы, мрамор; {@code moves} — движения
 * по кадрам (п. 4.139); {@code icons} — значки в инвентаре.
 */
final class DebugDecor {
    private DebugDecor() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "room+seats+light+sky+show+icons");

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static volatile BlockPos o;
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugDecor::place);
            plan(mc);
        }
        if (t < 100 || o == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            DebugShots.finish("decor");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static void client(Runnable r, long wait) {
        PLAN.add(new Step(r, wait, null));
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        client(() -> server(mc, r), wait);
    }

    private static void shot(Minecraft mc, String name, long after, BiConsumer<ServerPlayer, ServerLevel> r) {
        PLAN.add(new Step(() -> server(mc, r), after, name));
    }

    private static void view(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz) {
        shot(mc, name, 1400, (sp, level) -> look(sp, x, y, z, tx, ty, tz));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5;
        DebugShots.lookFrom(sp, cx + x, o.getY() + y, cz + z, cx + tx, o.getY() + ty, cz + tz);
    }

    private static void plan(Minecraft mc) {
        run(mc, (sp, level) -> {
            room(level);
            look(sp, 0, 2.4, 7.5, 0, 1.4, -2);
        }, 25000);
        if (part("room")) {
            view(mc, "room", 0, 2.4, 6.2, 0, 1.5, -3);
            view(mc, "room_left", 4.6, 2.6, 4, -2.5, 1.1, -3);
            view(mc, "room_right", -4.6, 2.6, 4, 2.5, 1.1, -3);
            shot(mc, "room_night", 3500, (sp, level) -> {
                level.setDayTime(18000);
                look(sp, 0, 2.4, 6.2, 0, 1.5, -3);
            });
            run(mc, (sp, level) -> level.setDayTime(5000), 1200);
        }
        if (part("seats")) {
            view(mc, "armchair", -1.7, 1.75, 0.2, -3, 0.7, -2);
            view(mc, "rug_corner", 2.2, 1.3, 1.6, 2.4, 0, 0.2);
            view(mc, "armchair_back", -4.4, 1.6, -3.6, -3, 0.7, -2);
            view(mc, "bench", 3.2, 1.6, 2.6, 3, 0.5, 0);
            view(mc, "rug", 0, 4.4, 1.6, 0, 0, -0.6);
            for (String side : new String[]{"front", "back"}) {
                run(mc, (sp, level) -> {
                    if (side.equals("front")) {
                        look(sp, -3, 1.6, -0.4, -3, 1, -2);
                        Seat.sit(level, o.offset(-3, 0, -2), sp);
                    }
                }, 900);
                PLAN.add(new Step(() -> mc.options.setCameraType(side.equals("front") ? CameraType.THIRD_PERSON_FRONT : CameraType.THIRD_PERSON_BACK), 1200, "sit_" + side));
            }
            client(() -> mc.options.setCameraType(CameraType.FIRST_PERSON), 100);
            run(mc, (sp, level) -> {
                sp.stopRiding();
                clear(level);
                DyeColor[] all = DyeColor.values();
                for (int i = 0; i < 16; i++) {
                    int x = -7 + i % 8 * 2, z = -i / 8 * 3;
                    put(level, x, 0, z, Reg.MAGE_ARMCHAIR.get().defaultBlockState().setValue(SeatBlock.COLOR, all[i]).setValue(SeatBlock.Armchair.FACING, Direction.SOUTH));
                    for (int dx = 0; dx < 2; dx++) put(level, x + dx, 0, z + 1, Reg.STARRY_RUG.get().defaultBlockState().setValue(SeatBlock.COLOR, all[i]));
                }
            }, 1200);
            view(mc, "colors", 0, 4.6, 6.4, 0, 0.2, -1.4);
            view(mc, "colors_close", -4.4, 2.4, 3.4, -4.4, 0.4, -0.4);
            run(mc, (sp, level) -> room(level), 1500);
        }
        if (part("light")) {
            view(mc, "candles", -0.6, 2.3, 1.2, -1.6, 2.3, -1);
            shot(mc, "candles_all", 1600, (sp, level) -> {
                clear(level);
                for (int i = 1; i <= 4; i++) {
                    BlockState s = Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, i);
                    put(level, i * 2 - 5, 1, 0, s);
                    put(level, i * 2 - 5, 0, 1, s.setValue(MovingBlock.LIT, false));
                }
                look(sp, 0, 1.9, 4.2, 0, 0.9, 0);
            });
            run(mc, (sp, level) -> room(level), 1500);
            view(mc, "chandelier", 0.9, 1.6, 1.6, 0, 3.1, -0.9);
            shot(mc, "chandelier_night", 3000, (sp, level) -> {
                level.setDayTime(18000);
                look(sp, 1.4, 2.9, 1.8, 0, 3.2, -1);
            });
            shot(mc, "chandelier_dim", 1600, (sp, level) -> put(level, 0, 3, -1, Reg.ETHER_CHANDELIER.get().defaultBlockState().setValue(MovingBlock.LIT, false)));
            run(mc, (sp, level) -> {
                put(level, 0, 3, -1, Reg.ETHER_CHANDELIER.get().defaultBlockState());
                level.setDayTime(5000);
            }, 1200);
        }
        if (part("sky")) {
            view(mc, "sphere", 1.7, 1.9, -1.6, 1, 1.5, -3);
            shot(mc, "sphere_night", 3000, (sp, level) -> {
                level.setDayTime(15000);
                look(sp, 0.3, 1.9, -1.7, 1, 1.5, -3);
            });
            view(mc, "telescope", 7.6, 1.6, 2.2, 6.2, 0.6, 0.8);
            view(mc, "telescope_side", 4.7, 1.4, 1.8, 6.2, 0.6, 0.8);
            client(() -> mc.options.hideGui = false, 200);
            run(mc, (sp, level) -> {
                BlockPos p = o.offset(6, 0, 1);
                double a = level.getTimeOfDay(1f) * Math.PI * 2;
                look(sp, 6, 1.75, 2.2, 6 + 20 * Math.sin(a), 1.75 - 20 * Math.cos(a), 2.2);
                TelescopeBlock.read(sp, p);
            }, 1500);
            PLAN.add(new Step(() -> Scope.look(o.offset(6, 0, 1)), 1500, "scope_moon"));
            client(() -> {
                Scope.look(o.offset(6, 0, 1));
                mc.options.hideGui = true;
            }, 800);
            run(mc, (sp, level) -> level.setDayTime(5000), 1200);
        }
        if (part("show")) {
            view(mc, "case", 4.9, 1.7, -2.2, 4, 0.7, -3.4);
            view(mc, "shelf", -1, 1.9, -2.4, -1, 1.6, -4.4);
            view(mc, "bookshelves", 0.2, 1.7, -1.4, -0.6, 1.2, -4.6);
            shot(mc, "marble", 1600, (sp, level) -> {
                clear(level);
                marble(level);
                look(sp, 0.4, 3.0, 5.6, 0, 1.0, -0.6);
            });
            view(mc, "marble_close", -1.4, 1.8, 2.4, -2.4, 1.1, -1);
            run(mc, (sp, level) -> room(level), 1000);
        }
        if (part("moves")) { // п. 4.139: по кадрам — свечи и люстра гаснут и загораются, сферу раскрутили, к витрине подошли
            run(mc, (sp, level) -> {
                clear(level);
                level.setDayTime(18000);
                put(level, -1, 1, 0, Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, 4));
                put(level, 1, 2, 0, Blocks.DARK_OAK_PLANKS.defaultBlockState());
                put(level, 1, 1, 0, Reg.ETHER_CHANDELIER.get().defaultBlockState());
                look(sp, 0, 1.7, 2.6, 0, 1.3, 0);
            }, 2500);
            for (boolean lit : new boolean[]{false, true}) {
                run(mc, (sp, level) -> {
                    for (int x = -1; x <= 1; x += 2) {
                        BlockPos p = o.offset(x, 1, 0);
                        level.setBlockAndUpdate(p, level.getBlockState(p).setValue(MovingBlock.LIT, lit));
                    }
                }, 100);
                for (int k = 0; k < 3; k++) PLAN.add(new Step(() -> {}, 250, "light_" + (lit ? "on" : "off") + k));
                client(() -> {}, 2500);
            }
            run(mc, (sp, level) -> {
                clear(level);
                level.setDayTime(5000);
                put(level, 0, 0, 0, Reg.ARMILLARY_SPHERE.get().defaultBlockState());
                look(sp, 0.6, 1.5, 1.5, 0, 0.6, 0);
            }, 1500);
            run(mc, (sp, level) -> level.blockEvent(o, Reg.ARMILLARY_SPHERE.get(), 1, 0), 100);
            for (int k = 0; k < 3; k++) PLAN.add(new Step(() -> {}, 200, "spin" + k));
            run(mc, (sp, level) -> {
                show(level, 0, 0, 0, Reg.DISPLAY_CASE.get().defaultBlockState(), new ItemStack(Items.NETHER_STAR));
                look(sp, 0, 1.4, 4.4, 0, 0.6, 0);
            }, 1500);
            view(mc, "case_far", 0, 1.4, 4.4, 0, 0.6, 0);
            view(mc, "case_near", 0, 1.4, 1.7, 0, 0.6, 0);
        }
        if (part("icons")) {
            run(mc, (sp, level) -> {
                sp.setGameMode(GameType.SURVIVAL); // в творческом вместо сумки открылась бы вкладка
                sp.getInventory().clearContent();
                int i = 9;
                for (var item : Reg.DECOR_ITEMS.values()) sp.getInventory().setItem(i++ % 36, new ItemStack(item.get()));
            }, 800);
            client(() -> mc.options.hideGui = false, 100);
            PLAN.add(new Step(() -> mc.setScreen(new InventoryScreen(mc.player)), 1500, "icons"));
            client(() -> mc.setScreen(null), 300);
            run(mc, (sp, level) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
            }, 500);
            String[] held = {"mage_armchair", "telescope", "floating_candles", "ether_chandelier"};
            for (int i = 0; i < held.length; i++) {
                String id = held[i];
                shot(mc, "held_" + id, 1200, (sp, level) -> {
                    sp.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Reg.DECOR_ITEMS.get(id).get()));
                    look(sp, 0, 1.7, 9, 0, 1.7, 14);
                });
            }
            run(mc, (sp, level) -> sp.getInventory().clearContent(), 200);
        }
    }

    private static void put(ServerLevel level, int x, int y, int z, BlockState s) {
        level.setBlockAndUpdate(o.offset(x, y, z), s);
    }

    private static void show(ServerLevel level, int x, int y, int z, BlockState s, ItemStack... items) {
        put(level, x, y, z, s);
        if (level.getBlockEntity(o.offset(x, y, z)) instanceof ShowBlockEntity be) for (int i = 0; i < items.length; i++) be.set(i, items[i]);
    }

    /** Кабинет: мраморный пол и стена, шкафы, полка с вещами, ковёр, кресла у ковра, люстра на балке. */
    private static void room(ServerLevel level) {
        clear(level);
        for (int x = -7; x <= 7; x++) for (int z = -5; z <= 4; z++)
            put(level, x, -1, z, ((x == -7 || x == 7 || z == -5 || z == 4) ? Reg.MOON_MARBLE : Reg.MOON_MARBLE_BRICKS).get().defaultBlockState());
        for (int x = -7; x <= 7; x++) for (int y = 0; y < 4; y++) {
            boolean pillar = x == -7 || x == -5 || x == 5 || x == 7;
            put(level, x, y, -5, pillar ? Reg.MOON_MARBLE_PILLAR.get().defaultBlockState() : (y == 3 && x % 2 == 0 ? Reg.CHISELED_MOON_MARBLE : Reg.MOON_MARBLE_BRICKS).get().defaultBlockState());
        }
        Block[] shelves = {Reg.SILVERWOOD_BOOKSHELF.get(), Reg.HONEYWOOD_BOOKSHELF.get(), Reg.VEILWOOD_BOOKSHELF.get()};
        for (int i = 0; i < 3; i++) for (int y = 0; y < 3; y++) put(level, -4 + i, y, -5, shelves[i].defaultBlockState());
        show(level, -1, 1, -4, Reg.WALL_SHELF.get().defaultBlockState().setValue(ShowBlock.WallShelf.FACING, Direction.SOUTH),
                new ItemStack(Reg.DECOR_ITEMS.get("moon_marble").get()), new ItemStack(Items.ENCHANTED_BOOK), new ItemStack(Items.POTION));
        show(level, 0, 2, -4, Reg.WALL_SHELF.get().defaultBlockState().setValue(ShowBlock.WallShelf.FACING, Direction.SOUTH),
                new ItemStack(Items.AMETHYST_SHARD), new ItemStack(Items.CLOCK), new ItemStack(Reg.ELIXIRS.get(arcanum.brew.Brew.PHOENIX).get()));
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 0; z++) put(level, x, 0, z, Reg.STARRY_RUG.get().defaultBlockState());
        put(level, -3, 0, -2, Reg.MAGE_ARMCHAIR.get().defaultBlockState().setValue(SeatBlock.Armchair.FACING, Direction.SOUTH));
        put(level, -4, 0, 0, Reg.MAGE_ARMCHAIR.get().defaultBlockState().setValue(SeatBlock.Armchair.FACING, Direction.EAST).setValue(SeatBlock.COLOR, DyeColor.BLUE));
        for (int x = 2; x <= 4; x++) put(level, x, 0, 1, Reg.MAGE_BENCH.get().defaultBlockState().setValue(SeatBlock.Bench.FACING, Direction.SOUTH).setValue(SeatBlock.COLOR, DyeColor.RED));
        for (int x = -7; x <= 7; x++) put(level, x, 4, -1, Blocks.STRIPPED_DARK_OAK_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.X));
        put(level, 0, 3, -1, Reg.ETHER_CHANDELIER.get().defaultBlockState());
        put(level, -2, 2, -1, Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, 3));
        put(level, 2, 2, -2, Reg.FLOATING_CANDLES.get().defaultBlockState().setValue(MovingBlock.FloatingCandles.CANDLES, 4));
        put(level, 3, 3, 0, Reg.FLOATING_CANDLES.get().defaultBlockState());
        put(level, 1, 0, -3, Blocks.DARK_OAK_PLANKS.defaultBlockState());
        put(level, 1, 1, -3, Reg.ARMILLARY_SPHERE.get().defaultBlockState());
        show(level, 4, 0, -3, Reg.DISPLAY_CASE.get().defaultBlockState(), new ItemStack(Items.NETHER_STAR));
        show(level, 6, 0, -3, Reg.DISPLAY_CASE.get().defaultBlockState(), new ItemStack(Reg.MONOCLE.get()));
        put(level, 6, 0, 1, Reg.TELESCOPE.get().defaultBlockState().setValue(TelescopeBlock.FACING, Direction.EAST));
    }

    /** Мрамор: стена кирпича с резным поясом, колонны, лестница, ограда, плиты. */
    private static void marble(ServerLevel level) {
        for (int x = -5; x <= 5; x++) for (int y = 0; y < 4; y++)
            put(level, x, y, -3, (y == 2 ? Reg.CHISELED_MOON_MARBLE : y == 3 ? Reg.MOON_MARBLE : Reg.MOON_MARBLE_BRICKS).get().defaultBlockState());
        for (int x : new int[]{-4, 0, 4}) for (int y = 0; y < 4; y++) put(level, x, y, -2, Reg.MOON_MARBLE_PILLAR.get().defaultBlockState());
        var facing = net.minecraft.world.level.block.StairBlock.FACING;
        for (int x = -3; x < 0; x++) {
            put(level, x, 0, -1, Reg.MOON_MARBLE_BRICK_STAIRS.get().defaultBlockState().setValue(facing, Direction.NORTH));
            put(level, x, 0, -2, Reg.MOON_MARBLE_BRICKS.get().defaultBlockState());
            put(level, x, 1, -2, Reg.MOON_MARBLE_STAIRS.get().defaultBlockState().setValue(facing, Direction.NORTH));
        }
        for (int x = 1; x < 4; x++) {
            put(level, x, 0, -1, Reg.MOON_MARBLE_BRICK_SLAB.get().defaultBlockState());
            put(level, x, 0, -2, Reg.MOON_MARBLE_SLAB.get().defaultBlockState());
            put(level, x + 1, 0, 1, Reg.MOON_MARBLE_BRICK_WALL.get().defaultBlockState());
        }
        for (int x = 1; x < 4; x++) level.getBlockState(o.offset(x + 1, 0, 1)).updateNeighbourShapes(level, o.offset(x + 1, 0, 1), 3);
    }

    private static void clear(ServerLevel level) {
        level.getEntitiesOfClass(Entity.class, new AABB(o).inflate(20), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (int pass = 0; pass < 2; pass++)
            for (BlockPos p : BlockPos.betweenClosed(o.offset(-9, 0, -9), o.offset(9, 6, 9))) if (!level.getBlockState(p).isAir()) level.setBlock(p.immutable(), Blocks.AIR.defaultBlockState(), 2 | 16);
        level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(o).inflate(20)).forEach(Entity::discard);
    }

    private static void place(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        BlockPos c = new BlockPos(7328, 232, 6400);
        sp.teleportTo(level, c.getX() + 0.5, c.getY() + 3, c.getZ() + 7, 180, 0);
        for (int x = -14; x <= 14; x++) for (int z = -14; z <= 14; z++) {
            level.setBlock(c.offset(x, -2, z), Blocks.DIRT.defaultBlockState(), 2);
            level.setBlock(c.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        }
        o = c;
        clear(level);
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
