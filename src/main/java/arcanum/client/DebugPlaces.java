package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.world.PlacesOfPower;
import arcanum.world.PlacesOfPower.Kind;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=sites} (п. 4.141), {@code -PdebugArg=} — места через «+»: {@code hut}, {@code circle},
 * {@code observatory}. Каждое ищется в нетронутых чанках настоящего мира и снимается снаружи и внутри.
 */
final class DebugPlaces {
    private DebugPlaces() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "hut+circle+observatory");

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static volatile BlockPos o;
    /** Сервер нашёл место и построил чанки вокруг: только отсюда идёт отсчёт до первого кадра. */
    private static volatile boolean ready = true;
    private static int step = -1;
    private static long wait, needFrames;
    private static double yaw;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            for (Kind k : new Kind[]{Kind.HUT, Kind.CIRCLE, Kind.OBSERVATORY})
                if (("+" + ARG + "+").contains("+" + k.name().toLowerCase() + "+")) plan(mc, k);
        }
        if (t < 100 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (!ready || o != null && meshWait > 0 && !drawn(mc)) {
            wait = Util.getMillis() + 500;
            return;
        }
        meshWait = 0;
        if (++step >= PLAN.size()) {
            DebugShots.finish("sites");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    /** До какого времени ждать клиент (мс); 0 — не ждать. */
    private static long meshWait;

    /** Чанки вокруг места дошли до клиента, и ни один не ждёт постройки; дольше двух минут не ждём. */
    private static boolean drawn(Minecraft mc) {
        if (Util.getMillis() > meshWait) return true;
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (!mc.level.getChunkSource().hasChunk((o.getX() >> 4) + x, (o.getZ() >> 4) + z)) return false;
        return mc.levelRenderer.isSectionCompiled(o.above(2)) && mc.levelRenderer.hasRenderedAllSections();
    }

    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        if (o == null) return;
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5, c = Math.cos(yaw), s = Math.sin(yaw);
        DebugShots.lookFrom(sp, cx + x * c - z * s, o.getY() + y, cz + x * s + z * c, cx + tx * c - tz * s, o.getY() + ty, cz + tx * s + tz * c);
    }

    private static void time(Minecraft mc, int day) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> level.setDayTime(day)), 400, null));
    }

    private static void plan(Minecraft mc, Kind kind) {
        PLAN.add(new Step(() -> {
            ready = false;
            server(mc, (sp, level) -> {
                try {
                    find(sp, level, kind);
                } finally {
                    ready = true;
                }
            });
        }, 500, null));
        PLAN.add(new Step(() -> meshWait = Util.getMillis() + 120000, 4000, null)); // свежие чанки доезжают до клиента не сразу
        PLAN.add(new Step(() -> {}, 3000, null));
        switch (kind) {
            case HUT -> {
                look(mc, "hut_front", -6, 6, -20, 0, 4.5, 0, 5000);
                look(mc, "hut_side", 19, 8, -9, 1, 5, 1, 4000);
                look(mc, "hut_back", 13, 10, 18, 1, 6, 1, 4000);
                look(mc, "hut_left", -18, 7, 4, 0, 5, 0, 4000);
                look(mc, "hut_top", -13, 24, -15, 0, 3, 0, 4000);
                look(mc, "hut_door", 0.6, 2.2, -9.5, 0, 2.6, 0, 3000);
                look(mc, "hut_garden", 2.5, 3.8, -8, 6.5, 0.4, -3, 3000);
                look(mc, "hut_room", 1, 2.7, -2.1, -1.6, 1.6, 2, 3000);
                look(mc, "hut_hearth", 2.6, 2.8, -1.8, -4, 1.4, 1.4, 3000);
                look(mc, "hut_window", -2.4, 2.8, 2, 3, 1.8, -1, 3000);
                look(mc, "hut_loft", 2.6, 8, 1.2, -1.6, 6.4, 3, 3000);
                look(mc, "hut_cellar", 3, -3, -1.6, -1, -4.2, 2, 3000);
            }
            case CIRCLE -> {
                look(mc, "circle_front", -3, 5, -24, 0, 2.5, 0, 5000);
                look(mc, "circle_side", 20, 9, -10, 0, 2, 0, 4000);
                look(mc, "circle_top", -10, 24, -13, 0, 0, 0, 4000);
                look(mc, "circle_gate", 0, 2.7, -14, 0, 3, 0, 4000);
                look(mc, "circle_in", 0.6, 3.6, 7.6, 0, 1.4, -4, 3000);
                look(mc, "circle_altar", 3.2, 3.4, -3.4, 0, 1.4, 0, 3000);
                time(mc, 14500);
                look(mc, "circle_night", -3.5, 4.5, -13, 0, 1.6, 0, 4000);
                time(mc, 5000);
            }
            default -> {
                PLAN.add(new Step(() -> server(mc, (sp, level) -> {
                    sp.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 100000, 0, false, false));
                    sp.addEffect(new MobEffectInstance(MobEffects.CONDUIT_POWER, 100000, 0, false, false));
                }), 500, null));
                look(mc, "sea_front", -6, 8, -21, 0, 7, 0, 5000);
                look(mc, "sea_side", 19, 12, 6, 0, 8, 0, 4000);
                look(mc, "sea_top", -8, 27, -12, 0, 8, 0, 4000);
                look(mc, "sea_door", 0.5, 2.8, -13, 0, 3, 0, 4000);
                look(mc, "sea_hall", -1.5, 3.4, -4.6, 1, 1.6, 3, 3000);
                look(mc, "sea_ladder", 0.5, 2.6, 2.6, 4, 4, 0, 3000);
                PLAN.add(new Step(() -> server(mc, (sp, level) -> sp.removeEffect(MobEffects.NIGHT_VISION)), 500, null));
                look(mc, "sea_study", 3.4, 9, 2, -3, 8, -1, 3000);
                look(mc, "sea_desk", -3.4, 9, 2.6, 4, 8, -3, 3000);
                look(mc, "sea_scope", 2.8, 8.4, 4.6, 0, 11.5, -1.4, 3000);
                look(mc, "sea_dome", -2.4, 7.8, 2.4, 0.4, 16, -1, 3000);
            }
        }
    }

    /** Ближайшее место этого вида в нетронутых чанках. */
    private static void find(ServerPlayer sp, ServerLevel from, Kind kind) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        o = null;
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(24000 + (int) (s % 89) * 900, 80, -24000 - (int) (s / 89 % 89) * 900 - kind.ordinal() * 9000);
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getHolderOrThrow(ResourceKey.<Structure>create(Registries.STRUCTURE, ArcanumMod.rl(kind.id)));
        long t0 = System.nanoTime();
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), origin, 60, false);
        if (hit == null) {
            ArcanumMod.LOG.error("Arcanum debug: no {} near {}", kind.id, origin);
            return;
        }
        BlockPos p = hit.getFirst();
        var start = level.getChunk(p.getX() >> 4, p.getZ() >> 4, ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (start == null || !(start.getPieces().get(0) instanceof PlacesOfPower.MagicPiece piece)) return;
        BlockPos c = piece.center();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) level.getChunk((c.getX() >> 4) + x, (c.getZ() >> 4) + z);
        ArcanumMod.LOG.info("Arcanum debug: {} at {} from {} ({} blocks away) in {} ms, biome {}, sea level {}", kind.id, c, origin, (int) Math.sqrt(c.distSqr(origin)), (System.nanoTime() - t0) / 1000000,
                level.getBiome(c).unwrapKey().map(k -> k.location().toString()).orElse("?"), level.getSeaLevel());
        BlockPos g = piece.at(0, 0, -10).subtract(c);
        yaw = Math.atan2(g.getX(), -g.getZ());
        o = c;
        look(sp, 0, 14, -24, 0, 4, 0);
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
