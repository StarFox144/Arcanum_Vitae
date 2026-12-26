package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.core.Reg;
import arcanum.event.CrimsonNight;
import arcanum.event.EtherStorm;
import arcanum.event.FallenStarBlock;
import arcanum.event.Starfall;
import arcanum.event.WorldEvents;
import arcanum.event.logic.EventMath;
import arcanum.tower.MageTower;
import arcanum.tower.TowerHeartBlock;
import arcanum.tower.TowerHeartBlockEntity;
import arcanum.tower.TowerPlan;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=events} (п. 4.142), {@code -PdebugArg=} — части через «+»: {@code storm}, {@code star},
 * {@code crimson}. Всё снимается у настоящей башни мага, найденной в нетронутых чанках.
 */
final class DebugEvents {
    private DebugEvents() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "storm+star+crimson");

    /** until — чего ждать после run, прежде чем пойдёт отсчёт after: сервер в новых чанках отстаёт на секунды. */
    private record Step(Runnable run, long after, String shot, java.util.function.BooleanSupplier until) {
        private Step(Runnable run, long after, String shot) {
            this(run, after, shot, null);
        }
    }

    private static final List<Step> PLAN = new ArrayList<>();
    /** Подножие башни посередине и её сердце. */
    private static volatile BlockPos o, heart;
    private static volatile BlockPos star;
    private static volatile boolean ready = true;
    private static int step = -1;
    private static long wait, needFrames, meshWait, heldSince;
    private static Step held;
    private static AuraNode node;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            plan(mc);
        }
        if (t < 100 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (held != null) {
            if (!held.until.getAsBoolean()) {
                if (Util.getMillis() < heldSince + 40000) return;
                ArcanumMod.LOG.error("Arcanum debug: never came: {}", held.shot);
            }
            start(held);
            held = null;
            return;
        }
        if (!ready || o != null && meshWait > 0 && !drawn(mc)) {
            wait = Util.getMillis() + 500;
            return;
        }
        meshWait = 0;
        if (++step >= PLAN.size()) {
            DebugShots.finish("events");
            return;
        }
        Step s = PLAN.get(step);
        heldSince = Util.getMillis();
        s.run.run();
        if (s.until != null) held = s;
        else start(s);
    }

    private static void start(Step s) {
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    /** Отклик сервера на последний шаг уже дошёл до клиента. */
    private static boolean came() {
        return WorldFx.lastPlayed > heldSince;
    }

    private static boolean drawn(Minecraft mc) {
        if (Util.getMillis() > meshWait) return true;
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (!mc.level.getChunkSource().hasChunk((o.getX() >> 4) + x, (o.getZ() >> 4) + z)) return false;
        return mc.levelRenderer.isSectionCompiled(o.above(2)) && mc.levelRenderer.hasRenderedAllSections();
    }

    private static boolean has(String part) {
        return ("+" + ARG + "+").contains("+" + part + "+");
    }

    private static void act(Minecraft mc, long after, BiConsumer<ServerPlayer, ServerLevel> run) {
        PLAN.add(new Step(() -> server(mc, run), after, null));
    }

    /** Камера в стороне от башни на dy над землёй и кронами; взгляд — на точку относительно подножия. */
    private static void look(Minecraft mc, String name, double x, double dy, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, level, x, dy, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, ServerLevel level, double x, double dy, double z, double tx, double ty, double tz) {
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5;
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(cx + x), (int) Math.floor(cz + z));
        DebugShots.lookFrom(sp, cx + x, Math.max(top, o.getY()) + dy, cz + z, cx + tx, o.getY() + ty, cz + tz);
    }

    private static void plan(Minecraft mc) {
        PLAN.add(new Step(() -> {
            ready = false;
            server(mc, (sp, level) -> {
                try {
                    find(sp, level);
                } finally {
                    ready = true;
                }
            });
        }, 500, null));
        PLAN.add(new Step(() -> meshWait = Util.getMillis() + 120000, 3000, null));
        if (has("storm")) {
            act(mc, 16000, (sp, level) -> WorldEvents.of(level).begin(level, EventMath.Kind.STORM));
            look(mc, "storm_tower", -34, 5, -26, 0, 26, 0, 4000);
            look(mc, "storm_sky", 20, 4, 24, 60, 45, 70, 3000);
            act(mc, 2500, (sp, level) -> {
                node = AuraNode.create(level, NodeType.ORDINARY, NodeType.Brightness.STRONG, level.random);
                BlockPos at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, o.offset(-20, 0, -14));
                int top = crowns(level, at, 18);
                node.moveTo(at.getX() + 0.5, top + 2.5, at.getZ() + 0.5);
                level.addFreshEntity(node);
                DebugShots.lookFrom(sp, node.getX() - 16, top + 4, node.getZ() - 12, node.getX(), top + 11, node.getZ());
            });
            PLAN.add(new Step(() -> {
                FxParticles.Bolt.hold = 60;
                server(mc, (sp, level) -> EtherStorm.strike(level, node));
            }, 400, "storm_bolt", DebugEvents::came));
            PLAN.add(new Step(() -> FxParticles.Bolt.hold = 1, 7000, null));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> see(sp, level, node.position().add(0, 0.6, 0), 5, 1.2, 0)), 3000, "storm_node"));
            act(mc, 6000, (sp, level) -> {
                node.discard();
                WorldEvents.of(level).end(level, true);
            });
        }
        if (has("star")) {
            act(mc, 16000, (sp, level) -> {
                WorldEvents.of(level).begin(level, EventMath.Kind.STARFALL);
                level.setDayTime(level.getDayTime() - level.getDayTime() % 24000 + 15500);
            });
            for (int i = 0; i < 3; i++) look(mc, "star_sky" + i, -30, 6, 28, 10 + 30 * i, 62, -40, 2500);
            act(mc, 2500, (sp, level) -> {
                star = null;
                for (int i = 0; i < 400 && star == null; i++) {
                    star = Starfall.spot(level, o.offset(30, 0, -30), level.random);
                    if (star != null && i < 360 && !open(level, star, sp)) star = null; // чтобы листва не закрыла кадр
                }
                if (star == null) ArcanumMod.LOG.error("Arcanum debug: no spot for a star near {}", o);
                else {
                    int top = crowns(level, star.offset(-15, 0, -14), 18);
                    DebugShots.lookFrom(sp, star.getX() - 26, top + 5, star.getZ() - 24, star.getX(), Math.max(star.getY(), top - 12) + 9, star.getZ());
                }
            });
            PLAN.add(new Step(() -> server(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(4);
                if (star != null) Starfall.launch(level, star, level.random);
            }), 0, "star_fall", () -> EventSky.flight() > EventMath.STAR_FLIGHT * 0.45f));
            PLAN.add(new Step(() -> {}, 0, "star_low", () -> EventSky.flight() > EventMath.STAR_FLIGHT * 0.8f));
            PLAN.add(new Step(() -> {}, 500, "star_hit", DebugEvents::came));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20)), 5000, null));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> {
                if (star == null) return;
                DebugShots.lookFrom(sp, star.getX() - 6, star.getY() + 6, star.getZ() - 5, star.getX() + 0.5, star.getY() - 1.5, star.getZ() + 0.5);
            }), 3000, "star_crater"));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> closeup(sp, level, true)), 2500, "star_hot"));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> closeup(sp, level, false)), 2500, "star_cool"));
            act(mc, 6000, (sp, level) -> WorldEvents.of(level).end(level, true));
        }
        if (has("crimson")) {
            act(mc, 15000, (sp, level) -> {
                WorldEvents.of(level).begin(level, EventMath.Kind.CRIMSON);
                level.setDayTime(level.getDayTime() - level.getDayTime() % 24000 + 14600);
                look(sp, level, -30, 5, 4, 60, 40, 0);
            });
            look(mc, "crimson_moon", 36, 7, 6, 130, 62, 0, 2500);
            look(mc, "crimson_sky", 28, 5, -26, -30, 24, 34, 2500);
            PLAN.add(new Step(() -> mc.options.hideGui = false, 200, null));
            look(mc, "crimson_bar", -24, 7, 20, 0, 6, 0, 2500);
            PLAN.add(new Step(() -> mc.options.hideGui = true, 200, null));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> front(sp, level, 7)), 2500, "crimson_pack"));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> front(sp, level, 13)), 3500, "crimson_walls"));
            for (int i = 0; i < 6; i++) act(mc, 5000, (sp, level) -> march(level));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> { // укус вплотную: сердце сверху, зверь у стены
                var siege = WorldEvents.of(level).crimson.siege(heart);
                List<Mob> pack = pack(level);
                if (siege != null && !pack.isEmpty()) siege.drain(level, pack.get(0));
            }), 700, "crimson_drain"));
            PLAN.add(new Step(() -> server(mc, (sp, level) -> {
                look(sp, level, -22, 9, -22, 0, 12, 0);
                WorldEvents.of(level).end(level, true);
            }), 1200, "crimson_dawn"));
        }
    }

    /** С места съёмки кратер виден, а над ним чистое небо. */
    private static boolean open(ServerLevel level, BlockPos at, ServerPlayer sp) {
        var from = new net.minecraft.world.phys.Vec3(at.getX() - 6, at.getY() + 7.6, at.getZ() - 5);
        return level.canSeeSky(at.above()) && level.getBlockState(BlockPos.containing(from)).isAir()
                && level.clip(new net.minecraft.world.level.ClipContext(from, at.above().getCenter(), net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE, sp)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    /** Найти место, откуда цель видна: dist в стороне и up выше неё; взгляд поднят на lift. */
    private static void see(ServerPlayer sp, ServerLevel level, net.minecraft.world.phys.Vec3 at, double dist, double up, double lift) {
        for (double k : new double[]{1, 0.8, 1.2, 0.6}) for (double h : new double[]{up, up + 1.5, up + 3, up + 5}) for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * i / 16 + 0.6;
            var from = at.add(Math.cos(a) * dist * k, h, Math.sin(a) * dist * k);
            if (!level.getBlockState(BlockPos.containing(from)).isAir() || !level.getBlockState(BlockPos.containing(from).below()).isAir()) continue;
            var hit = level.clip(new net.minecraft.world.level.ClipContext(from, at, net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, sp));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS && hit.getLocation().distanceToSqr(at) > 0.9) continue;
            DebugShots.lookFrom(sp, from.x, from.y, from.z, at.x, at.y + lift, at.z);
            return;
        }
        ArcanumMod.LOG.error("Arcanum debug: no clear view of {}", at);
        DebugShots.lookFrom(sp, at.x - dist * 0.7, at.y + up, at.z - dist * 0.7, at.x, at.y + lift, at.z);
    }

    private static void closeup(ServerPlayer sp, ServerLevel level, boolean hot) {
        if (star == null) return;
        for (int y = 1; y >= -5; y--) {
            BlockPos p = star.above(y);
            if (!level.getBlockState(p).is(Reg.FALLEN_STAR.get())) continue;
            level.setBlockAndUpdate(p, level.getBlockState(p).setValue(FallenStarBlock.HOT, hot));
            see(sp, level, p.getCenter(), 2.6, 1.9, 0);
            return;
        }
        ArcanumMod.LOG.error("Arcanum debug: no star block at {}", star);
    }

    /** Верх самых высоких крон в квадрате r вокруг места. */
    private static int crowns(ServerLevel level, BlockPos at, int r) {
        int top = at.getY();
        for (int x = -r; x <= r; x += 2) for (int z = -r; z <= r; z += 2) top = Math.max(top, level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX() + x, at.getZ() + z));
        return top;
    }

    private static void march(ServerLevel level) {
        ArcanumMod.LOG.info("Arcanum debug: march {}", pack(level).stream().map(x -> x.getType().toShortString() + " " + Math.round(x.position().distanceTo(o.getCenter())) + "m " + x.blockPosition().subtract(o).toShortString()).toList());
    }

    private static List<Mob> pack(ServerLevel level) {
        return level.getEntitiesOfClass(Mob.class, new AABB(o).inflate(70), m -> m.getPersistentData().getBoolean(CrimsonNight.TAG))
                .stream().sorted(Comparator.comparingDouble(m -> m.distanceToSqr(o.getCenter()))).toList();
    }

    /** Встать между башней и ближним порченым, лицом к нему. */
    private static void front(ServerPlayer sp, ServerLevel level, double d) {
        List<Mob> pack = pack(level);
        if (pack.isEmpty()) {
            ArcanumMod.LOG.error("Arcanum debug: no raiders at {}", o);
            return;
        }
        Mob m = pack.get(pack.size() - 1);
        see(sp, level, m.position().add(0, 0.9, 0), d, 1.6, 0);
        march(level);
    }

    private static void find(ServerPlayer sp, ServerLevel level) {
        var rules = level.getGameRules();
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, level.getServer());
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        level.setDayTime(5000);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(-30000 - (int) (s % 83) * 900, 80, 26000 + (int) (s / 83 % 83) * 900);
        var holder = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getHolderOrThrow(ResourceKey.<Structure>create(Registries.STRUCTURE, ArcanumMod.rl("mage_tower")));
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), origin, 60, false);
        if (hit == null) {
            ArcanumMod.LOG.error("Arcanum debug: no tower near {}", origin);
            return;
        }
        BlockPos p = hit.getFirst();
        var start = level.getChunk(p.getX() >> 4, p.getZ() >> 4, ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (start == null || !(start.getPieces().get(0) instanceof MageTower.TowerPiece piece)) return;
        BlockPos h = piece.at(0, TowerPlan.HEART_Y, 0), foot = piece.at(0, 0, 0);
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) level.getChunk((foot.getX() >> 4) + x, (foot.getZ() >> 4) + z);
        if (level.getBlockEntity(h) instanceof TowerHeartBlockEntity be) {
            CompoundTag tag = be.saveWithoutMetadata(level.registryAccess());
            tag.putInt("shards", 63);
            tag.putBoolean("awake", true);
            be.loadWithComponents(tag, level.registryAccess());
            be.onLoad();
            level.setBlockAndUpdate(h, level.getBlockState(h).setValue(TowerHeartBlock.LIT, true));
        } else ArcanumMod.LOG.error("Arcanum debug: no heart at {}", h);
        heart = h;
        o = foot;
        ArcanumMod.LOG.info("Arcanum debug: tower at {}, heart {}, biome {}", foot, h, level.getBiome(foot).unwrapKey().map(k -> k.location().toString()).orElse("?"));
        look(sp, level, -34, 6, -26, 0, 14, 0);
    }

    private static void server(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> run) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null && (o != null || !ready)) run.accept(sp, sp.serverLevel());
        });
    }
}
