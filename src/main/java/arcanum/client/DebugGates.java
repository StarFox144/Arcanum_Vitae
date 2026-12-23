package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.gate.GateBlock;
import arcanum.gate.GateBlockEntity;
import arcanum.gate.GateNetwork;
import arcanum.gate.Gates;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.world.PlacesOfPower;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=gates} (п. 4.124): площадка в небе — сборка арки, руны, завеса разных цветов, разрушенные врата и их
 * починка, окно врат и плашка Монокля; затем настоящая руина в свежих чанках. {@code -PdebugArg=build|film|old|window|ruin} — часть.
 */
final class DebugGates {
    private DebugGates() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static BlockPos o;
    private static Direction front = Direction.SOUTH;
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ARG.isEmpty() || ARG.contains(name);
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugGates::yard);
            plan(mc);
        }
        if (t < 120 || o == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20));
            DebugShots.finish("gates");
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

    /** Кадр: x — вправо, если смотреть вдоль лица врат, y — вверх, z — перед лицом. */
    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        Vec3 a = point(x, y, z), b = point(tx, ty, tz);
        DebugShots.lookFrom(sp, a.x, a.y, a.z, b.x, b.y, b.z);
    }

    private static Vec3 point(double x, double y, double z) {
        Direction r = front.getCounterClockWise();
        return new Vec3(o.getX() + 0.5 + r.getStepX() * x + front.getStepX() * z, o.getY() + y, o.getZ() + 0.5 + r.getStepZ() * x + front.getStepZ() * z);
    }

    private static void rate(Minecraft mc, float tps) {
        run(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(tps), 200);
    }

    private static final BlockPos SECOND = new BlockPos(11, 0, -9), OLD = new BlockPos(-11, 0, -9);

    private static void plan(Minecraft mc) {
        run(mc, (sp, level) -> look(sp, 0, 3, 9, 0, 2.4, 0), 6000);
        if (part("build")) {
            rate(mc, 4);
            run(mc, (sp, level) -> put(level, o, Direction.SOUTH, "Дом"), 3000);
            for (int i = 1; i <= 4; i++) look(mc, "build_" + i, 0, 3, 8, 0, 2.2, 0, 2600);
            rate(mc, 20);
        } else run(mc, (sp, level) -> put(level, o, Direction.SOUTH, "Дом"), 4500);
        run(mc, (sp, level) -> {
            put(level, o.offset(SECOND), Direction.WEST, "Башня");
            ruined(level, o.offset(OLD));
            links(sp, level);
        }, 6000);
        if (part("film")) {
            look(mc, "front", 0, 2.6, 7, 0, 2.4, 0, 1500);
            look(mc, "side", 5.5, 3.4, 5, 0, 2.2, 0, 1500);
            look(mc, "crown", 1.6, 3.6, 2.6, 0, 4.2, 0, 1500);
            look(mc, "foot", 3.4, 1.2, 2.6, 1.8, 0.8, 0, 1500);
            rate(mc, 4);
            run(mc, (sp, level) -> Gates.open(sp, Gates.at(level, o), here(level, SECOND)), 100);
            look(mc, "opening_1", 0, 2.6, 7, 0, 2.4, 0, 3000);
            look(mc, "opening_2", 0, 2.6, 7, 0, 2.4, 0, 3500);
            look(mc, "open_front", 0, 2.6, 7, 0, 2.4, 0, 4000);
            look(mc, "open_side", 5, 3, 4.5, 0, 2.2, 0, 1500);
            look(mc, "open_near", 0.4, 2, 2.4, 0, 2, 0, 1500);
            look(mc, "open_back", -4, 3, -6, 0, 2.2, 0, 1500);
            look(mc, "open_second", 7, 3, -5, 11, 2.2, -9, 1500);
            run(mc, (sp, level) -> level.setDayTime(18000), 1500);
            look(mc, "night_front", 0, 2.6, 8, 0, 2.4, 0, 1500);
            look(mc, "night_wide", -4, 6, 13, 1, 1.6, -2, 1500);
            rate(mc, 20);
            run(mc, (sp, level) -> look(sp, 0, 2.6, 6, 0, 2.4, 0), 1000);
            run(mc, (sp, level) -> Gates.onAction(sp, new Gates.Action(o, Gates.CLOSE, 0, "")), 3000);
            look(mc, "night_shut", 0, 2.6, 7, 0, 2.4, 0, 1500);
            run(mc, (sp, level) -> {
                level.setDayTime(5000);
                paint(sp, level, o.offset(SECOND), Items.ORANGE_DYE);
                Gates.open(sp, Gates.at(level, o), here(level, SECOND));
            }, 4500);
            look(mc, "open_orange", 0, 2.6, 7, 0, 2.4, 0, 1200);
            run(mc, (sp, level) -> {
                var pig = EntityType.PIG.create(level);
                pig.setNoAi(true);
                pig.moveTo(o.getX() + 0.5, o.getY() + 0.2, o.getZ() + 0.5, 180, 0);
                level.addFreshEntity(pig);
            }, 1200);
            look(mc, "pig_there", 5, 3, -5, 11, 1.5, -9, 1200);
        }
        if (part("old")) {
            look(mc, "old_front", -11, 3, -2, -11, 1.8, -9, 1500);
            look(mc, "old_side", -5.5, 4, -4, -11, 1.4, -9, 1500);
            for (int i = 1; i <= 4; i++) {
                run(mc, (sp, level) -> touch(sp, level, o.offset(OLD), new ItemStack(Reg.STARSILVER_INGOT.get())), 5000);
                look(mc, "mend_" + i, -11, 3, -2, -11, 1.8, -9, 800);
            }
            look(mc, "old_whole", -6.5, 3.4, -4, -11, 2.2, -9, 1500);
        }
        if (part("window")) {
            PLAN.add(new Step(() -> {
                mc.options.hideGui = false;
                server(mc, (sp, level) -> {
                    sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
                    look(sp, 0, 1.7, 5, 1.9, 1.6, 0);
                });
            }, 2500, "hud"));
            run(mc, (sp, level) -> {
                look(sp, 0, 1.7, 5, 0, 2, 0);
                Net.send(sp, Gates.view(sp, Gates.at(level, o)).shown());
            }, 1500);
            PLAN.add(new Step(() -> {}, 1500, "window"));
            PLAN.add(new Step(() -> mc.setScreen(null), 500, null));
            run(mc, (sp, level) -> {
                look(sp, -11, 1.7, -4, -11, 2, -9);
                if (!Gates.at(level, o.offset(OLD)).whole()) for (int i = 0; i < 4; i++) touch(sp, level, o.offset(OLD), new ItemStack(Reg.STARSILVER_INGOT.get()));
                Net.send(sp, Gates.view(sp, Gates.at(level, o.offset(OLD))).shown());
            }, 1500);
            PLAN.add(new Step(() -> {}, 1500, "window_empty"));
            PLAN.add(new Step(() -> {
                mc.setScreen(null);
                mc.options.hideGui = true;
            }, 500, null));
        }
        if (part("ruin")) {
            run(mc, DebugGates::ruin, 60000); // свежие чанки доезжают до клиента не сразу
            look(mc, "ruin_front", 2, 4.5, 11, 0, 1.4, 0, 6000);
            look(mc, "ruin_side", 9, 6, 6, 0, 1, 0, 3000);
            look(mc, "ruin_top", 0, 15, 5, 0, 0, 0, 3000);
            look(mc, "ruin_back", -7, 3.5, -9, 0, 1.4, 0, 3000);
            look(mc, "ruin_near", 1, 2, 5, 0, 1.4, 0, 3000);
        }
    }

    private static GlobalPos here(ServerLevel level, BlockPos at) {
        return GlobalPos.of(level.dimension(), o.offset(at));
    }

    private static void put(ServerLevel level, BlockPos at, Direction f, String name) {
        var state = Reg.GATE.get().defaultBlockState().setValue(GateBlock.FACING, f);
        level.setBlock(at, state, Block.UPDATE_ALL);
        ItemStack s = new ItemStack(Reg.GATE_ITEM.get());
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(name));
        Reg.GATE.get().setPlacedBy(level, at, state, null, s);
    }

    private static void ruined(ServerLevel level, BlockPos at) {
        level.setBlock(at, Reg.GATE.get().defaultBlockState().setValue(GateBlock.FACING, Direction.SOUTH).setValue(GateBlock.BROKEN, true), Block.UPDATE_ALL);
        GateBlock.raise(level, at, Direction.SOUTH, Block.UPDATE_ALL);
    }

    private static void touch(ServerPlayer sp, ServerLevel level, BlockPos at, ItemStack with) {
        sp.setItemInHand(InteractionHand.MAIN_HAND, with);
        level.getBlockState(at).useItemOn(with, level, sp, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
        sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    private static void paint(ServerPlayer sp, ServerLevel level, BlockPos at, net.minecraft.world.item.Item dye) {
        touch(sp, level, at, new ItemStack(dye));
    }

    /** Тропы первых врат: вторые рядом и четыре далёкие — только записи в сети. */
    private static void links(ServerPlayer sp, ServerLevel level) {
        paint(sp, level, o.offset(SECOND), Items.MAGENTA_DYE);
        touch(sp, level, o, StaffItem.assemble(StaffParts.Shaft.values()[0], StaffParts.Cap.values()[0], "", 25));
        GateNetwork web = GateNetwork.get(level.getServer());
        GlobalPos me = GlobalPos.of(level.dimension(), o);
        web.link(me, here(level, SECOND));
        Object[][] far = {{level.dimension(), 1240, "Деревня у моря", 0xF2C14E}, {Level.NETHER, 90, "Крепость", 0xFF7A4C}, {arcanum.underside.Underside.LEVEL, 300, "Замок шпилей", 0xB890FF}, {Level.END, 40, "", 0xF2E6A8}};
        for (Object[] f : far) {
            @SuppressWarnings("unchecked") GlobalPos p = GlobalPos.of((ResourceKey<Level>) f[0], o.offset((int) f[1], 0, 400));
            web.put(p, (String) f[2], (int) f[3]);
            web.link(me, p);
        }
        GateNetwork.refresh(level.getServer(), me);
    }

    /** Лужайка в небе: трава, дорожка и пара берёз для масштаба. */
    private static void yard(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(5000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        BlockPos c = new BlockPos(5200, 200, 5200);
        if (sp.serverLevel() != level) sp.teleportTo(level, c.getX(), c.getY() + 4, c.getZ(), 0, 0);
        GateNetwork web = GateNetwork.get(level.getServer());
        for (int x = -20; x <= 20; x++) for (int z = -18; z <= 14; z++) {
            for (int y = 7; y >= 0; y--) if (!level.getBlockState(c.offset(x, y, z)).isAir()) level.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            boolean path = Math.abs(x) <= 1 && z > 0;
            level.setBlock(c.offset(x, -1, z), (path ? (x * 7 + z * 3) % 4 == 0 ? Blocks.MOSSY_STONE_BRICKS : Blocks.STONE_BRICKS : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
            level.setBlock(c.offset(x, -2, z), Blocks.DIRT.defaultBlockState(), 2);
            if (!path && Math.floorMod(x * 31 + z * 17, 11) == 0 && Math.abs(z) > 2) level.setBlock(c.offset(x, 0, z), Blocks.SHORT_GRASS.defaultBlockState(), 2);
        }
        // записи прошлых прогонов этой же сцены
        web.remove(GlobalPos.of(level.dimension(), c));
        level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, new net.minecraft.world.phys.AABB(c).inflate(24), e -> !(e instanceof ServerPlayer)).forEach(net.minecraft.world.entity.Entity::discard);
        front = Direction.SOUTH;
        o = c;
        look(sp, 0, 3, 9, 0, 2.4, 0);
    }

    /** Ближайшая руина в нетронутых чанках. */
    private static void ruin(ServerPlayer sp, ServerLevel level) {
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(-14000 - (int) (s % 97) * 700, 80, 14000 + (int) (s / 97 % 97) * 700);
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var holder = registry.getHolderOrThrow(ResourceKey.<Structure>create(Registries.STRUCTURE, ArcanumMod.rl("broken_gate")));
        long t0 = System.nanoTime();
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level, net.minecraft.core.HolderSet.direct(holder), origin, 40, false);
        if (hit == null) {
            ArcanumMod.LOG.error("Arcanum debug: no broken gate near {}", origin);
            return;
        }
        BlockPos p = hit.getFirst();
        var start = level.getChunk(p.getX() >> 4, p.getZ() >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (start == null || !(start.getPieces().get(0) instanceof PlacesOfPower.MagicPiece piece)) return;
        BlockPos sill = piece.center().above();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) level.getChunk((sill.getX() >> 4) + x, (sill.getZ() >> 4) + z);
        GateBlockEntity be = Gates.at(level, sill);
        ArcanumMod.LOG.info("Arcanum debug: broken gate at {} from {} in {} ms, biome {}, gate {} whole {}", sill, origin, (System.nanoTime() - t0) / 1000000,
                level.getBiome(sill).unwrapKey().map(k -> k.location().toString()).orElse("?"), be != null, be != null && be.whole());
        o = sill;
        if (be != null) front = be.facing();
        look(sp, 2, 4.5, 11, 0, 1.4, 0);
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
