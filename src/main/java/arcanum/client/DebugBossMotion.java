package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.boss.BossStage;
import arcanum.boss.ChoirSinger;
import arcanum.boss.SlimeDaughter;
import arcanum.core.Reg;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=bossmotion -PdebugArg=guardian:arise+death,weaver:stagger+sway} (п. 4.118): боссы по одному на
 * пустой площадке, игра 2 тика в секунду, снимки — по тикам сцены (в имени — тик). Боссы: guardian, sentinel, mother,
 * daughters, choir, weaver. Что показать: {@code arise} — появление, {@code death} — гибель, {@code stagger} — оглушение,
 * {@code hit} — вздрагивание, {@code sway} — рывок вбок, остановка и поворот (инерция волос, подолов, лент);
 * {@code swayoff} — то же без инерции.
 */
final class DebugBossMotion {
    private DebugBossMotion() {}

    private static final String[] PLAN = System.getProperty("arcanum.debugArg", "guardian:arise+death").split(",");
    /** Площадка; у каждого показа — свой кусок, чтобы следы прошлого (лужи, осколки) не мешали. */
    private static BlockPos base;
    private static final List<Integer> ids = new ArrayList<>();
    private static int part = -1, act = -1, last;
    private static final long IDLE = -1, STARTING = -2;
    private static long start = IDLE, wait;
    private static boolean ready;

    private record View(double height, double dist) {}

    private static View view(String boss) {
        return switch (boss) {
            case "guardian" -> new View(6.6, 15);
            case "sentinel" -> new View(2.6, 7);
            case "mother" -> new View(4.6, 11);
            case "daughters" -> new View(3.2, 11);
            case "choir" -> new View(5.4, 13.5);
            default -> new View(6.6, 14);
        };
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            mc.options.fov().set(44);
            server(mc, DebugBossMotion::build);
        }
        if (t < 200 || mc.level == null) return;
        String[] p = part < 0 ? null : PLAN[part].split(":");
        String[] acts = p == null ? null : p[1].split("\\+");
        if (start == IDLE) {
            if (Util.getMillis() < wait || DebugShots.pending()) return;
            // следующий показ
            if (p != null && act + 1 < acts.length) act++;
            else {
                if (++part >= PLAN.length) {
                    server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f));
                    mc.options.fov().set(70);
                    Sway.off = false;
                    DebugShots.finish("bossmotion");
                    return;
                }
                act = 0;
                p = PLAN[part].split(":");
                acts = p[1].split("\\+");
            }
            String boss = p[0], what = acts[act];
            boolean fresh = act == 0;
            ready = false;
            Sway.off = what.equals("swayoff");
            server(mc, (sp, level) -> begin(sp, level, boss, what, fresh));
            start = STARTING;
            wait = Util.getMillis() + 1500;
            return;
        }
        if (start == STARTING) {
            if (!ready || Util.getMillis() < wait) return;
            start = mc.level.getGameTime();
            last = -1;
            return;
        }
        int now = (int) (mc.level.getGameTime() - start);
        String boss = p[0], what = acts[act];
        int[] at = moments(boss, what);
        for (int k : at) if (k > last && k <= now) DebugShots.shotAfter(boss + "_" + what + "_" + (k < 10 ? "0" : "") + k, 0);
        if (what.startsWith("sway")) server(mc, (sp, level) -> drive(level, now));
        last = now;
        if (now > at[at.length - 1] + 2) {
            start = IDLE;
            wait = Util.getMillis() + 1200;
        }
    }

    private static int[] moments(String boss, String what) {
        String model = switch (boss) {
            case "guardian" -> "threshold_guardian";
            case "sentinel" -> "threshold_sentinel";
            case "mother" -> "mother_of_slime";
            case "daughters" -> "slime_daughter_mire";
            case "choir" -> "choir_herald";
            default -> "world_weaver";
        };
        int all = switch (what) {
            case "arise" -> BossStage.ariseTicks(model) + (boss.equals("choir") ? 20 : 0);
            case "death" -> BossStage.deathTicks(model);
            case "stagger" -> 62;
            case "hit" -> 14;
            default -> 48;
        };
        int step = what.equals("hit") ? 2 : what.startsWith("sway") ? 5 : 6;
        int[] out = new int[all / step + 1];
        for (int i = 0; i < out.length; i++) out[i] = i * step + 1;
        return out;
    }

    private static void begin(ServerPlayer sp, ServerLevel level, String boss, String what, boolean fresh) {
        level.getServer().tickRateManager().setTickRate(20f);
        View v = view(boss);
        BlockPos c = base.offset(part * 26, 1, 0);
        double a = Math.toRadians(22), h = v.height;
        DebugShots.lookFrom(sp, c.getX() + 0.5 - Math.sin(a) * v.dist, c.getY() + h * 0.62, c.getZ() + 0.5 + Math.cos(a) * v.dist, c.getX() + 0.5, c.getY() + h * 0.47, c.getZ() + 0.5);
        if (fresh) {
            ids.clear();
            for (Mob m : spawn(level, boss, c)) {
                ids.add(m.getId());
                m.setPersistenceRequired();
                m.setYRot(0);
                m.setYBodyRot(0);
                m.setYHeadRot(0);
            }
        }
        int i = 0;
        for (Mob m : mobs(level)) {
            m.setSilent(true);
            switch (what) {
                case "arise" -> {
                    if (m instanceof arcanum.boss.ThresholdGuardian g) g.arise();
                    else if (m instanceof arcanum.boss.MotherOfSlime x) x.arise();
                    else if (m instanceof SlimeDaughter d) d.arise();
                    else if (m instanceof ChoirSinger s) s.arise(i * 10);
                    else if (m instanceof arcanum.boss.WorldWeaver w) w.arise();
                }
                case "death" -> m.kill();
                case "hit" -> {
                    m.setNoAi(true);
                    m.hurt(level.damageSources().magic(), 4f);
                }
                case "stagger" -> {
                    m.setNoAi(true);
                    if (m instanceof software.bernie.geckolib.animatable.GeoEntity g) g.triggerAnim(BossAnims.ACTION, "stagger");
                }
                default -> m.setNoAi(true);
            }
            i++;
        }
        level.getServer().tickRateManager().setTickRate(2f);
        ready = true;
    }

    private static List<Mob> spawn(ServerLevel level, String boss, BlockPos c) {
        List<Mob> out = new ArrayList<>();
        switch (boss) {
            case "guardian" -> {
                var g = Reg.THRESHOLD_GUARDIAN.get().create(level);
                g.setHome(c, null);
                out.add(g);
            }
            case "sentinel" -> out.add(Reg.THRESHOLD_SENTINEL.get().create(level));
            case "mother" -> {
                var m = Reg.MOTHER_OF_SLIME.get().create(level);
                m.setArena(c, null, arcanum.boss.logic.BossMath.CHAMBER_LEASH);
                out.add(m);
            }
            case "daughters" -> {
                for (var k : SlimeDaughter.Kind.values()) {
                    var d = Reg.SLIME_DAUGHTER.get().create(level);
                    d.setKind(k);
                    d.setArena(c, null);
                    out.add(d);
                }
            }
            case "choir" -> {
                for (var k : ChoirSinger.Voice.values()) {
                    var s = Reg.CHOIR_SINGER.get().create(level);
                    s.setVoice(k);
                    out.add(s);
                }
            }
            default -> out.add(Reg.WORLD_WEAVER.get().create(level));
        }
        for (int i = 0; i < out.size(); i++) {
            Mob m = out.get(i);
            double dx = out.size() == 1 ? 0 : (i - 1) * (boss.equals("choir") ? 5.2 : 4.0);
            double lift = boss.equals("choir") || boss.equals("weaver") ? 0.6 : 0;
            m.moveTo(c.getX() + 0.5 + dx, c.getY() + lift, c.getZ() + 0.5, 0, 0);
            level.addFreshEntity(m);
        }
        return out;
    }

    /** Рывок вбок (16 тиков), стоп, поворот кругом (с 26-го), стоп. */
    private static void drive(ServerLevel level, int now) {
        for (Mob m : mobs(level)) {
            BlockPos c = base.offset(part * 26, 1, 0);
            double dx = -3.5 + 7 * Mth.clamp(now / 16.0, 0, 1);
            float yaw = 180f * Mth.clamp((now - 26) / 8f, 0f, 1f);
            if (ids.size() > 1) {
                dx += (ids.indexOf(m.getId()) - 1) * 3.4;
            }
            m.setPos(c.getX() + 0.5 + dx, m.getY(), c.getZ() + 0.5);
            m.setYRot(yaw);
            m.setYBodyRot(yaw);
            m.setYHeadRot(yaw);
        }
    }

    private static List<Mob> mobs(ServerLevel level) {
        List<Mob> out = new ArrayList<>();
        for (int id : ids) if (level.getEntity(id) instanceof Mob m) out.add(m);
        return out;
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

    private static void build(ServerPlayer sp, ServerLevel level) {
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setDayTime(5500);
        level.setWeatherParameters(1200000, 0, false, false);
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        base = BlockPos.containing(sp.getX() + 60, 244, sp.getZ() + 80);
        for (int dx = -12; dx <= (PLAN.length - 1) * 26 + 12; dx++) for (int dz = -12; dz <= 12; dz++) {
            for (int dy = 1; dy <= 11; dy++) if (!level.getBlockState(base.offset(dx, dy, dz)).isAir()) level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base.offset(dx, 0, dz), Blocks.SMOOTH_STONE.defaultBlockState());
        }
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        DebugShots.lookFrom(sp, base.getX(), base.getY() + 4, base.getZ() + 14, base.getX(), base.getY() + 3, base.getZ());
        ArcanumMod.LOG.info("Arcanum debug: bossmotion {}", String.join(",", PLAN));
    }
}
