package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.underside.build.Palette;
import arcanum.underside.build.UndersideBuildPiece;
import arcanum.underside.build.UndersideBuildPiece.Part;
import arcanum.underside.logic.BuildMath;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=rooms} (п. 4.162): постройки Изнанки в небе, снимки комнат изнутри.
 * {@code -PdebugArg=moss:house0+house5+tower+castle;ash:house4} — край и что в нём построить (число — вариант дома или башни).
 */
final class DebugRooms {
    private DebugRooms() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");

    /** Шаг: что сделать на сервере; shot — имя снимка, null — без него. */
    private record Step(Runnable run, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static UndersideBuildPiece piece;
    private static int step = -1, far;
    private static boolean shot;
    private static long limit;
    /** Куда сервер поставил камеру на этом шаге; null — ещё не поставил. */
    private static volatile Vec3 camera;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            far = mc.options.renderDistance().get();
            mc.options.renderDistance().set(5); // дальние чанки только задерживают съёмку
            plan(mc);
        }
        if (t < 100 || mc.level == null || mc.player == null || DebugShots.pending()) return;
        if (step >= 0) {
            if (!there(mc)) return;
            if (!shot && PLAN.get(step).shot != null) { // постройка дорисована: через пару кадров — снимок
                shot = true;
                DebugShots.shotAfter(PLAN.get(step).shot, 300);
                return;
            }
        }
        if (++step >= PLAN.size()) {
            mc.options.renderDistance().set(far);
            DebugShots.finish("rooms");
            return;
        }
        shot = false;
        camera = null;
        limit = Util.getMillis() + 25_000;
        PLAN.get(step).run.run();
    }

    /** Игрок на месте, чанки вокруг пришли и собраны (не дольше 25 с). */
    private static boolean there(Minecraft mc) {
        if (camera == null) return false;
        if (Util.getMillis() > limit) return true;
        if (Util.getMillis() < limit - 25_000 + (step > 0 && PLAN.get(step - 1).shot == null ? 9_000 : 1_500)) return false; // новую постройку клиент получает не сразу
        return mc.player.getEyePosition().distanceTo(camera) < 1 && mc.levelRenderer.isSectionCompiled(mc.player.blockPosition()) && mc.levelRenderer.hasRenderedAllSections();
    }

    /** Кадр: камера (x, y, z) плана на точку (tx, ty, tz). */
    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> aim(sp, x, y, z, tx, ty, tz)), name));
    }

    private static void aim(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        Vec3 a = point(x, y, z), b = point(tx, ty, tz);
        DebugShots.lookFrom(sp, a.x, a.y, a.z, b.x, b.y, b.z);
        camera = a;
    }

    private static Vec3 point(double x, double y, double z) {
        BlockPos o = piece.at(0, 0, 0), ex = piece.at(1, 0, 0).subtract(o), ez = piece.at(0, 0, 1).subtract(o);
        return new Vec3(o.getX() + 0.5 + ex.getX() * x + ez.getX() * z, o.getY() + y, o.getZ() + 0.5 + ex.getZ() * x + ez.getZ() * z);
    }

    private static void plan(Minecraft mc) {
        String arg = ARG.isEmpty() ? "moss:house0+house5+tower+castle" : ARG;
        for (String part : arg.split(";")) {
            String[] a = part.split(":");
            Palette p = Palette.valueOf(a[0].toUpperCase(Locale.ROOT));
            for (String what : a[1].split("\\+")) {
                String kind = what.replaceAll("[0-9]", ""), num = what.replaceAll("[^0-9]", "");
                int variant = num.isEmpty() ? 0 : Integer.parseInt(num);
                Part type = Part.valueOf(kind.toUpperCase(Locale.ROOT));
                PLAN.add(new Step(() -> server(mc, (sp, level) -> raise(sp, level, type, p, variant)), null));
                views(mc, a[0] + "_" + what, type, variant);
            }
        }
    }

    private static void views(Minecraft mc, String n, Part type, int variant) {
        switch (type) {
            case HOUSE -> {
                int hz = arcanum.underside.build.Builds.houseHalf(variant);
                look(mc, n + "_in", 0.6, 3.4, -hz + 0.9, -0.3, 1.2, hz - 1.5);
                look(mc, n + "_craft", -1.9, 3.5, hz - 1.7, 2.2, 1.6, -1.4);
            }
            case TOWER -> {
                look(mc, n + "_out", 13, 13, -19, 0, 9, 0);
                int[] f = BuildMath.towerFloors(arcanum.underside.build.Builds.towerHeight(7000 + variant));
                for (int i = 0; i < f.length; i++) {
                    int y = i == 0 ? 0 : f[i - 1];
                    look(mc, n + "_floor" + i + "a", -2.1, y + 4.2, -2.3, 2.6, y + 1.2, 2.4);
                    look(mc, n + "_floor" + i + "b", 2.3, y + 4.2, 2.1, -2.6, y + 1.2, -2.2);
                }
                int h = f[f.length - 1];
                look(mc, n + "_top", 2.6, h + 3.4, 2.4, -1.5, h + 1, -2);
            }
            case CASTLE -> {
                look(mc, n + "_hall", -2.4, 4.2, 2.3, 1.4, 2, 9.5);
                look(mc, n + "_hearth", -3.4, 3.6, 7.4, 5, 2, 5.6);
                look(mc, n + "_throne", 0.3, 3.4, 3.4, 0, 2.6, 10);
                look(mc, n + "_library", -4, 10.6, 2.4, 2, 7.6, 9);
                look(mc, n + "_library_back", 4, 10.8, 9.2, -1.6, 7.4, 3);
                look(mc, n + "_treasury", 1.1, 16.6, 2.6, 3.4, 13.4, 9.6);
                look(mc, n + "_bedroom", -4.2, 16.4, 3, -1.6, 13.4, 9);
                look(mc, n + "_spire", 1.6, 22.2, 4.4, -0.8, 19.2, 7.4);
                look(mc, n + "_yard", 3, 9, -12, -8, 1, 4);
                look(mc, n + "_shed", -7, 3.4, 2, -12, 1.2, 6.4);
                look(mc, n + "_shed_east", 7, 3.4, 2, 12, 1.2, 6.4);
                look(mc, n + "_guard", -12, 10.6, -12, -16.6, 7.4, -16.2);
                look(mc, n + "_corner", 12, 10.6, 12, 16.6, 7.4, 16.2);
                look(mc, n + "_wide", 30, 26, -36, 0, 8, 0);
            }
            case RUINS -> {
                look(mc, n + "_ruins", 9, 8, -10, 0, 1, 0);
                look(mc, n + "_ruins_close", 4, 4.5, 5, 0, 1, 0);
            }
        }
    }

    private static void raise(ServerPlayer sp, ServerLevel level, Part type, Palette p, int variant) {
        level.setDayTime(3000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        sp.removeAllEffects();
        BlockPos o = new BlockPos(2000, 160, 2000); // одно место на всех: новые чанки строятся долго
        if (piece != null) {
            var b = piece.getBoundingBox();
            for (BlockPos q : BlockPos.betweenClosed(b.minX() - 8, b.minY(), b.minZ() - 8, b.maxX() + 8, b.maxY(), b.maxZ() + 8))
                if (!level.getBlockState(q).isAir()) level.setBlock(q, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
        }
        piece = new UndersideBuildPiece(type, p, o, 0, 7000 + variant, variant);
        var box = piece.getBoundingBox();
        for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) level.getChunk(x, z);
        // лужайка под постройкой: без неё окна смотрят в пустоту
        int half = type == Part.CASTLE ? 24 : 12;
        for (BlockPos q : BlockPos.betweenClosed(o.offset(-half, 0, -half), o.offset(half, 0, half))) level.setBlock(q, p.soil.get().defaultBlockState(), 2);
        piece.build(level, box, RandomSource.create(variant));
        // вещи с полок прежней постройки
        for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(o).inflate(60))) e.discard();
        ArcanumMod.LOG.info("Arcanum debug: rooms {} {} {} at {}", type, p, variant, o);
        aim(sp, 0, 6, -half, 0, 4, 0);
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
