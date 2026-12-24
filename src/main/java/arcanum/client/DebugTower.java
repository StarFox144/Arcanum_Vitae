package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.tower.MageTower;
import arcanum.tower.TowerHeartBlockEntity;
import arcanum.tower.TowerPlan;
import arcanum.underside.build.Palette;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=tower} (п. 4.123): находит башню мага в свежих чанках, снимает её снаружи и по этажам, будит
 * сердце и снимает ночью. {@code -PdebugArg=wild|inside|furniture|wake|palettes} — только эта часть.
 */
final class DebugTower {
    private DebugTower() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static MageTower.TowerPiece tower;
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ARG.isEmpty() || ARG.contains(name);
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugTower::find);
            plan(mc);
        }
        if (t < 200 || tower == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            DebugShots.finish("tower");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static void run(Runnable r, long wait) {
        PLAN.add(new Step(r, wait, null));
    }

    /** Кадр: камера (x, y, z) плана на точку (tx, ty, tz). */
    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        Vec3 a = point(x, y, z), b = point(tx, ty, tz);
        DebugShots.lookFrom(sp, a.x, a.y, a.z, b.x, b.y, b.z);
    }

    private static Vec3 point(double x, double y, double z) {
        BlockPos o = tower.at(0, 0, 0), ex = tower.at(1, 0, 0).subtract(o), ez = tower.at(0, 0, 1).subtract(o);
        return new Vec3(o.getX() + 0.5 + ex.getX() * x + ez.getX() * z, o.getY() + y, o.getZ() + 0.5 + ex.getZ() * x + ez.getZ() * z);
    }

    private static void inside(Minecraft mc, String suffix) {
        look(mc, "hall" + suffix, 4, 3.6, -4, -3, 1, 4, 2500);
        look(mc, "library" + suffix, 3.6, 9.8, -2.6, -3, 8, 3, 2500);
        look(mc, "lab" + suffix, 3.6, 15.8, 1, -5, 13, -1.5, 2500);
        look(mc, "study" + suffix, 3.6, 21.8, -1.5, -3, 19, 3, 2500);
        look(mc, "heart" + suffix, 4.6, 28.2, -3.6, -1.5, 26, 1.2, 2500);
        look(mc, "heart_close" + suffix, 1.9, 27.4, -2.0, 0, 26.7, 0, 2500);
    }

    private static void plan(Minecraft mc) {
        run(() -> {}, 12000); // свежие чанки
        if (part("wild")) {
            look(mc, "front", 20, 16, -40, 0, 22, 0, 12000);
            look(mc, "back", -30, 30, 32, 0, 24, 0, 14000);
            look(mc, "side", 36, 12, 10, 0, 22, 0, 6000);
            look(mc, "gate", 1, 3.6, -21, 0, 8, 0, 4000);
            look(mc, "door", 0.8, 2.6, -13, 0, 4.4, -7, 4000);
            look(mc, "roof", -15, 40, -15, 0, 36, 0, 4000);
            look(mc, "garden", 12.4, 5.5, 3, 4, 0.5, 10, 4000);
        }
        if (part("inside")) inside(mc, "");
        if (part("furniture")) {
            int y = arcanum.tower.logic.TowerMath.LIBRARY + 1;
            run(() -> server(mc, (sp, level) -> {
                BlockPos p = tower.at(0, y, -8);
                ArcanumMod.LOG.info("Arcanum debug: balcony {} stars: {}", level.getBlockState(p), arcanum.decor.TelescopeBlock.blind(level, p));
            }), 200);
            look(mc, "balcony", 5, y + 3.4, -14, 0, y + 0.6, -8, 16000);
            look(mc, "balcony_close", 1.5, y + 1.7, -7.4, 0, y + 0.6, -8.4, 2500);
            look(mc, "study_desk", -1.5, 21.2, 0.5, 0.2, 20, -4, 2500);
        }
        if (part("wake")) {
            run(() -> server(mc, (sp, level) -> level.setDayTime(18000)), 1500);
            look(mc, "night_sleep", 20, 16, -40, 0, 22, 0, 4000);
            run(() -> server(mc, (sp, level) -> {
                if (!(level.getBlockEntity(tower.at(0, TowerPlan.HEART_Y, 0)) instanceof TowerHeartBlockEntity heart)) return;
                for (String e : TowerHeartBlockEntity.ELEMENTS.subList(0, 5)) heart.offer(sp, new ItemStack(Reg.SHARDS.get(e).get()));
            }), 1500);
            look(mc, "shards", 1.9, 27.4, -2.0, 0, 26.5, 0, 2500);
            run(() -> server(mc, (sp, level) -> {
                if (!(level.getBlockEntity(tower.at(0, TowerPlan.HEART_Y, 0)) instanceof TowerHeartBlockEntity heart)) return;
                heart.offer(sp, new ItemStack(Reg.SHARDS.get("chaos").get()));
                heart.offer(sp, StaffItem.assemble(StaffParts.Shaft.values()[0], StaffParts.Cap.values()[0], "", 50));
            }), 100);
            look(mc, "waking", 20, 16, -40, 0, 22, 0, 2500);
            run(() -> {}, 9000);
            look(mc, "night_awake", 20, 16, -40, 0, 22, 0, 4000);
            inside(mc, "_lit");
            run(() -> server(mc, (sp, level) -> level.setDayTime(3000)), 1500);
        }
        if (part("palettes")) {
            for (Palette p : new Palette[]{Palette.TOWER_SNOW, Palette.TOWER_SAND}) {
                String n = p.name().toLowerCase(java.util.Locale.ROOT);
                run(() -> server(mc, (sp, level) -> {
                    BlockPos at = tower.center().offset(p == Palette.TOWER_SNOW ? 70 : -70, 0, 60);
                    level.getChunk(at);
                    int y = 0; // не ниже склона перед камерой
                    for (int i = 0; i <= 4; i++) {
                        level.getChunk(at.offset(i * 5, 0, -i * 10));
                        y = Math.max(y, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, at.getX() + i * 5, at.getZ() - i * 10) - 1);
                    }
                    tower = new MageTower.TowerPiece(p, at.atY(y), 0, 77 + p.ordinal(), 1);
                    tower.build(level, tower.getBoundingBox(), RandomSource.create(5));
                    look(sp, 20, 16, -40, 0, 22, 0);
                }), 9000);
                look(mc, n, 20, 16, -40, 0, 22, 0, 6000);
                look(mc, n + "_door", 3.2, 2.6, -13.5, 0, 4, -7, 4000);
            }
        }
    }

    /** Ближайшая башня к точке в нетронутых чанках. */
    private static void find(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(3000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(14000 + (int) (s % 97) * 700, 80, -14000 - (int) (s / 97 % 97) * 700);
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var holder = registry.getHolderOrThrow(ResourceKey.<Structure>create(Registries.STRUCTURE, ArcanumMod.rl("mage_tower")));
        long t0 = System.nanoTime();
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level, net.minecraft.core.HolderSet.direct(holder), origin, 40, false);
        if (hit == null) {
            ArcanumMod.LOG.error("Arcanum debug: no mage tower near {}", origin);
            return;
        }
        BlockPos p = hit.getFirst();
        var start = level.getChunk(p.getX() >> 4, p.getZ() >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (start == null || !(start.getPieces().get(0) instanceof MageTower.TowerPiece piece)) return;
        ArcanumMod.LOG.info("Arcanum debug: tower {} at {} from {} in {} ms, biome {}", piece.palette(), piece.center(), origin, (System.nanoTime() - t0) / 1000000,
                level.getBiome(piece.center()).unwrapKey().map(k -> k.location().toString()).orElse("?"));
        tower = piece;
        // игрок мог остаться в Изнанке после прошлой сцены: lookFrom двигает только внутри измерения
        if (sp.serverLevel() != level) sp.teleportTo(level, p.getX(), 150, p.getZ(), 0, 0);
        look(sp, 20, 16, -40, 0, 22, 0);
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
