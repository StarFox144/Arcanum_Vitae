package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.HiveGuard;
import arcanum.boss.HiveQueen;
import arcanum.boss.logic.HiveMath;
import arcanum.boss.logic.HiveShape;
import arcanum.core.Reg;
import arcanum.hive.GreatHive;
import arcanum.hive.HiveCenserBlock;
import arcanum.hive.HoneyFilmBlock;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=hive} (п. 4.125), {@code -PdebugArg=} — части через «+»: {@code real} — улей из генерации мира
 * снаружи и внутри; остальное — в улье, построенном в небе: {@code hall} — зал, сота, дымарь, мёд; {@code look} — Королева и
 * страж вблизи; {@code moves}, {@code moves2} — удары по тикам; {@code stage} — появление и гибель; {@code scepter} — скипетр.
 */
final class DebugHive {
    private DebugHive() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "hall+look");

    /** {@code tick} ≥ 0 — ждать этого тика от последнего {@link #mark}; иначе — просто после предыдущего шага. */
    private record Step(Runnable run, long after, String shot, int tick) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static volatile BlockPos o;
    private static int step = -1;
    private static long wait, needFrames;
    /** Тик сервера, на котором начался удар: клиентские часы отстают, а игра в сцене идёт два тика в секунду. */
    private static volatile long mark;
    private static volatile int queenId;

    private static boolean part(String name) {
        return ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, part("real") ? DebugHive::real : DebugHive::sky);
            plan(mc);
        }
        if (t < 100 || o == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (step + 1 < PLAN.size() && PLAN.get(step + 1).tick >= 0 && since(mc) < PLAN.get(step + 1).tick) return;
        if (++step >= PLAN.size()) {
            server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20));
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            DebugShots.finish("hive");
            return;
        }
        Step s = PLAN.get(step);
        if (s.tick >= 0) {
            DebugShots.shotAfter(s.shot + "_" + since(mc), 0); // в имени — тик, что вышел на деле
            return;
        }
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static long since(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return server == null || mark < 0 ? -1 : server.overworld().getGameTime() - mark;
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        PLAN.add(new Step(() -> server(mc, r), wait, null, -1));
    }

    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)), after, name, -1));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5, c = Math.cos(yaw), s = Math.sin(yaw);
        DebugShots.lookFrom(sp, cx + x * c - z * s, o.getY() + y, cz + x * s + z * c, cx + tx * c - tz * s, o.getY() + ty, cz + tx * s + tz * c);
    }

    /** К какой части сцены относятся следующие удары. */
    private static String group = "";

    /** Удар: камера, начало на сервере, снимки на тиках (игра идёт два тика в секунду). */
    private static void act(Minecraft mc, String name, double[] cam, BiConsumer<HiveQueen, ServerLevel> start, int... ticks) {
        if (!part(group) && !part(name)) return; // «gale+death» — снять только эти удары
        run(mc, (sp, level) -> {
            level.getServer().tickRateManager().setTickRate(20);
            tidy(level);
            HiveQueen q = queen(level, true);
            q.setYRot(0);
            q.setYBodyRot(0);
            q.setYHeadRot(0);
            look(sp, cam[0], cam[1], cam[2], cam[3], cam[4], cam[5]);
        }, 1600);
        PLAN.add(new Step(() -> {
            mark = -1;
            server(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(2);
                HiveQueen q = queen(level, false);
                if (q != null) start.accept(q, level);
                mark = level.getServer().overworld().getGameTime();
            });
        }, 100, null, -1));
        for (int t : ticks) PLAN.add(new Step(null, 0, name, t));
    }

    private static final double[] SIDE = {-6.4, 3.4, 5.6, 0, 2.3, 1.4}, HIGH = {-2, 11, 11.5, 0, 0.4, 0.6}, FRONT = {0.5, 3, 8, 0, 2.3, 0}, FAR = {-4.5, 4.6, 10.5, 0.6, 3.4, 0};

    private static void plan(Minecraft mc) {
        if (part("real")) {
            run(mc, (sp, level) -> look(sp, 0, 16, -40, 0, 8, 0), 60000); // свежие чанки доезжают до клиента не сразу
            look(mc, "real_front", -10, 9, -38, 0, 8, 0, 9000);
            look(mc, "real_side", 36, 18, -14, 0, 8, 0, 6000);
            look(mc, "real_top", 20, 40, -26, 0, 8, 0, 6000);
            look(mc, "real_back", -26, 8, 28, 0, 9, 0, 6000);
            look(mc, "real_gate", 1.5, 2.2, -27, 0, 3.4, -12, 5000);
            look(mc, "real_in", 0, 3, -12, 0, 4, 6, 5000);
            look(mc, "real_in_up", 0, 1.8, -8, 0, 14, 4, 4000);
            return;
        }
        run(mc, (sp, level) -> look(sp, 0, 3, -12, 0, 2, 0), 25000);
        if (part("hall")) {
            look(mc, "hall", 0, 3.2, -13, 0, 3.4, 4, 2500);
            look(mc, "hall_high", -9, 13, -9, 1, 0, 2, 2000);
            look(mc, "hall_up", 0, 1.8, -6, 0, 16, 2, 2000);
            look(mc, "cell", -2.2, 2.6, -2.8, 0, 0, 0, 2000);
            int[] c = HiveShape.censer(0), p = HiveShape.pillar(1);
            look(mc, "censer", c[0] * 0.72, 1.9, c[1] * 0.72, c[0], 0.4, c[1], 2000);
            look(mc, "pillar", p[0] * 0.45, 3, p[1] * 0.45 - 3, p[0], 3, p[1], 2000);
            run(mc, (sp, level) -> HiveCenserBlock.light(level, at(c)), 3500);
            look(mc, "censer_smoke", c[0] * 0.2, 3, c[1] * 0.2, c[0], 1.4, c[1], 1500);
            run(mc, (sp, level) -> {
                for (int[] f : new int[][]{{3, -6}, {4, -6}, {3, -5}, {-3, -5}, {-4, -7}, {-3, -7}, {-4, -5}, {0, -7}}) HoneyFilmBlock.place(level, o.offset(f[0], 0, f[1]));
            }, 1000);
            look(mc, "film", 0, 3.4, -10.5, 0, 0, -5.8, 2000);
            run(mc, (sp, level) -> level.setBlockAndUpdate(o.below(), Reg.ROYAL_CELL.get().defaultBlockState().setValue(arcanum.hive.RoyalCellBlock.SEALED, false)), 1000);
            look(mc, "cell_open", -2.2, 2.6, -2.8, 0, 0, 0, 1500);
            run(mc, (sp, level) -> level.setBlockAndUpdate(o.below(), Reg.ROYAL_CELL.get().defaultBlockState()), 500);
        }
        if (part("look")) {
            run(mc, (sp, level) -> {
                HiveQueen q = queen(level, true);
                turn(q);
            }, 2500);
            look(mc, "queen_front", 0.5, 3, 7.4, 0, 2.6, 0, 1500);
            look(mc, "queen_side", 7.4, 3.2, 1.2, 0, 2.5, 0, 1500);
            look(mc, "queen_34", -5, 3.6, 5.8, 0, 2.5, 0, 1500);
            look(mc, "queen_back", 1.8, 4, -7, 0, 2.5, 0, 1500);
            look(mc, "queen_face", 0.4, 4.6, 3.6, 0, 4.3, 0, 1500);
            run(mc, (sp, level) -> queen(level, false).setShell(true), 1200);
            look(mc, "queen_shell", -5, 3.6, 5.8, 0, 2.5, 0, 1500);
            run(mc, (sp, level) -> {
                tidy(level);
                guard(level, -1.4, 0.9, false);
                guard(level, 1.4, 0, true);
            }, 2500);
            look(mc, "guards", 0, 1.7, 3.6, 0, 0.8, 0, 1500);
            look(mc, "guard_side", -4.2, 1.6, 0.4, -1.4, 1.1, 0, 1500);
            look(mc, "guard_back", -1, 2, -2.6, -1.4, 1.1, 0, 1500);
        }
        group = "moves";
        {
            act(mc, "jab", SIDE, (q, l) -> q.jab(l), 3, 6, 9, 11, 15);
            act(mc, "volley", SIDE, (q, l) -> q.volley(l, dummy(l, 0, 9)), 7, 11, 13, 17, 23);
            act(mc, "globs", SIDE, (q, l) -> q.globs(l, dummy(l, 0, 8)), 6, 11, 15, 22, 30);
            act(mc, "dive", FAR, (q, l) -> q.begin(l, HiveMath.Move.DIVE, dummy(l, 4, 3)), 6, 14, 24, 33, 37, 40, 46);
            act(mc, "call", SIDE, (q, l) -> q.call(l), 5, 11, 14, 22, 32);
        }
        group = "moves2";
        {
            act(mc, "gale", FAR, (q, l) -> q.gale(l), 8, 20, 34, 50);
            act(mc, "comb", HIGH, (q, l) -> q.comb(l), 6, 20, 36, 41, 43, 47);
            act(mc, "storm", HIGH, (q, l) -> q.storm(l), 10, 26, 44, 66);
            act(mc, "wax", SIDE, (q, l) -> q.wax(l), 8, 18, 30, 42);
            act(mc, "stagger", SIDE, (q, l) -> {
                q.setShell(true);
                q.breakShell(l);
            }, 3, 8, 16, 40, 70);
        }
        group = "stage";
        {
            act(mc, "arise", FRONT, (q, l) -> {
                q.discard();
                HiveQueen n = make(l, 0);
                n.setNoAi(false);
                n.arise();
            }, 3, 12, 18, 21, 28, 36, 44, 54, 64);
            act(mc, "death", FRONT, (q, l) -> q.kill(), 4, 12, 20, 28, 40, 52, 64, 68);
        }
        if (part("scepter")) {
            run(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(20);
                tidy(level);
                sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.SWARM_SCEPTER.get()));
                look(sp, 0, 1.7, -10, 0, 1.4, 0);
            }, 2500);
            PLAN.add(new Step(() -> mc.options.hideGui = false, 1500, "scepter_fp", -1));
            PLAN.add(new Step(() -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT), 1500, "scepter_front", -1));
            PLAN.add(new Step(() -> {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                server(mc, (sp, level) -> {
                    dummy(level, 0, -1);
                    level.getServer().tickRateManager().setTickRate(4);
                    arcanum.gear.BossTrophies.swarm(level, sp);
                });
            }, 1500, "scepter_swarm_a", -1));
            PLAN.add(new Step(() -> {}, 2500, "scepter_swarm_b", -1));
        }
    }

    // ---------- существа ----------

    private static BlockPos at(int[] c) {
        return o.offset(c[0], 0, c[1]);
    }

    private static void turn(Mob m) {
        m.setYRot(0);
        m.setYBodyRot(0);
        m.setYHeadRot(0);
    }

    private static HiveQueen make(ServerLevel level, double up) {
        HiveQueen q = Reg.HIVE_QUEEN.get().create(level);
        q.moveTo(o.getX() + 0.5, o.getY() + up, o.getZ() + 0.5, 0, 0);
        q.setArena(o, o.below());
        turn(q);
        q.setSilent(true);
        level.addFreshEntity(q);
        queenId = q.getId();
        return q;
    }

    private static HiveQueen queen(ServerLevel level, boolean fresh) {
        if (!fresh && level.getEntity(queenId) instanceof HiveQueen q) return q;
        if (!fresh) return null;
        HiveQueen q = make(level, 0.9);
        q.setNoAi(true);
        return q;
    }

    private static void guard(ServerLevel level, double x, double y, boolean asleep) {
        HiveGuard g = Reg.HIVE_GUARD.get().create(level);
        g.moveTo(o.getX() + 0.5 + x, o.getY() + y, o.getZ() + 0.5, 0, 0);
        g.setNoAi(true);
        turn(g);
        if (asleep) g.doze(100000);
        level.addFreshEntity(g);
    }

    /** Мишень: стойка для брони не «существо» для ударов, поэтому кадавр без ИИ. */
    private static Mob dummy(ServerLevel level, double x, double z) {
        Mob m = EntityType.HUSK.create(level);
        m.setNoAi(true);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
        m.setHealth(400);
        m.moveTo(o.getX() + 0.5 + x, o.getY(), o.getZ() + 0.5 + z, 180, 0);
        m.setSilent(true);
        level.addFreshEntity(m);
        return m;
    }

    private static void tidy(ServerLevel level) {
        level.getEntitiesOfClass(Entity.class, new AABB(o).inflate(30), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-15, 0, -15), o.offset(15, 0, 15))) if (level.getBlockState(p).is(Reg.HONEY_FILM.get())) level.removeBlock(p, false);
    }

    // ---------- место ----------

    private static void rules(ServerPlayer sp, ServerLevel level) {
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
    }

    /** Улей в небе на травяной площадке. */
    static BlockPos raise(ServerLevel level, BlockPos c) {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level.getChunk((c.getX() >> 4) + x, (c.getZ() >> 4) + z);
        var piece = new GreatHive.HivePiece(c, 0, 4125L);
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-HiveShape.HALF - 2, -HiveShape.BELOW, -HiveShape.HALF - 2), c.offset(HiveShape.HALF + 2, HiveShape.ABOVE, HiveShape.HALF + 2))) {
            var s = p.getY() < c.getY() - 1 ? Blocks.DIRT : p.getY() == c.getY() - 1 ? Blocks.GRASS_BLOCK : Blocks.AIR;
            if (!level.getBlockState(p).is(s)) level.setBlock(p, s.defaultBlockState(), 2);
        }
        piece.build(level, piece.getBoundingBox(), RandomSource.create(4125));
        return c;
    }

    private static void sky(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        rules(sp, level);
        BlockPos c = new BlockPos(6400, 232, 6400); // выше облаков (192)
        sp.teleportTo(level, c.getX() + 0.5, c.getY() + 3, c.getZ() - 12, 0, 0);
        raise(level, c);
        o = c;
        tidy(level);
        look(sp, 0, 3, -12, 0, 2, 0);
    }

    /** Ближайший улей в нетронутых чанках. */
    private static void real(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        rules(sp, level);
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(18000 + (int) (s % 97) * 900, 80, 18000 + (int) (s / 97 % 97) * 900);
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var holder = registry.getHolderOrThrow(ResourceKey.<Structure>create(Registries.STRUCTURE, ArcanumMod.rl("great_hive")));
        long t0 = System.nanoTime();
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), origin, 60, false);
        if (hit == null) {
            ArcanumMod.LOG.error("Arcanum debug: no great hive near {}", origin);
            return;
        }
        BlockPos p = hit.getFirst();
        var start = level.getChunk(p.getX() >> 4, p.getZ() >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (start == null || !(start.getPieces().get(0) instanceof GreatHive.HivePiece piece)) return;
        BlockPos c = piece.center();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) level.getChunk((c.getX() >> 4) + x, (c.getZ() >> 4) + z);
        ArcanumMod.LOG.info("Arcanum debug: great hive at {} from {} ({} blocks away) in {} ms, biome {}, cell {}", c, origin, (int) Math.sqrt(c.distSqr(origin)), (System.nanoTime() - t0) / 1000000,
                level.getBiome(c).unwrapKey().map(k -> k.location().toString()).orElse("?"), level.getBlockState(c.below()).getBlock());
        int[] g = {piece.at(0, 0, -HiveShape.HALF).getX() - c.getX(), piece.at(0, 0, -HiveShape.HALF).getZ() - c.getZ()};
        ArcanumMod.LOG.info("Arcanum debug: gate faces {} {}", g[0], g[1]);
        o = c;
        yaw = Math.atan2(g[0], -g[1]);
        look(sp, 0, 16, -40, 0, 8, 0);
    }

    /** Поворот настоящего улья: точки сцены заданы так, будто вход к −z. */
    private static double yaw;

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
