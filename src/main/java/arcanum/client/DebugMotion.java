package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.mob.EtherMoth;
import arcanum.mob.Tumor;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=motion -PdebugArg=a|b} (п. 4.114): восемь существ в два яруса, новые движения покадрово —
 * в каждом наборе все восемь играют своё сразу (игра 1–2 тика в секунду). {@code a} — слизь, мотылёк, шепчущий, опухоль,
 * грозовик, друзник, привратник, скат; {@code b} — звери: ещё ходьба и галоп на месте сбоку, затем настоящий бег
 * (в журнал — скорость и темп шага). {@code -PdebugArg=b:run} — только ходьба и бег. {@code -PdebugArg=b:close:5-rub-100-210}
 * — вблизи существо 5, движение rub, снимки на 1,0 и 2,1 с (несколько — через запятую, угол обзора 0–359 — {@code 5-rub@60-100}; walk и run — шаг на месте).
 */
final class DebugMotion {
    private DebugMotion() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "a");
    private static final boolean A = ARG.startsWith("a");

    /** Набор: имя снимков, тиков в секунду, моменты (с), движения по порядку существ (null — покой). */
    private record Set(String name, float tps, double[] at, String... acts) {}

    private static List<EntityType<? extends Mob>> kinds() {
        return A ? List.of(Reg.CREEPING_SLIME.get(), Reg.ETHER_MOTH.get(), Reg.WHISPERER.get(), Reg.TUMOR.get(),
                Reg.STORM_WISP.get(), Reg.SHARDBACK.get(), Reg.THRESHOLD_SENTINEL.get(), Reg.VOID_RAY.get())
                : List.of(Reg.CORRUPTED_BEAST.get(), Reg.MOON_LYNX.get(), Reg.MIST_HERON.get(), Reg.VEIL_STALKER.get(),
                Reg.FROST_STAG.get(), Reg.HONEY_BRUIN.get(), Reg.MOSSBACK.get(), Reg.GROVE_KEEPER.get());
    }

    private static final double[] SHORT = {0.12, 0.25, 0.4, 0.7, 1.1}, LONG = {0.5, 1.0, 1.5, 2.1, 2.7};
    private static final Set[] SETS = A ? new Set[]{
            new Set("s1", 1f, SHORT, "hop", "dust", "rake", "burp", "nova", "burst", "bash", "rebound"),
            new Set("s2", 1f, new double[]{0.15, 0.4, 0.7, 0.9, 1.15}, "land", "loop", "curse", "gulp", "fizz", "stretch", "tap", "pulse"),
            new Set("s3", 1f, new double[]{0.05, 0.15, 0.25, 0.5}, "lunge", "flutter", "appear", null, null, null, null, null),
            new Set("s4", 2f, LONG, "peek", null, "beckon", "peer", "swirl", "peek", "scan", "soar"),
            new Set("s5", 2f, new double[]{0.3, 0.7, 1.1, 1.5, 2.0}, "burp", null, "twitch", null, null, null, null, "roll")}
            : new Set[]{
            new Set("s1", 1f, new double[]{0.18, 0.35, 0.6, 1.0, 1.4}, "claw", "knead", "dance", "whet", "shake", null, "stomp", "swipe"),
            new Set("s2", 2f, LONG, "snarl", "stretch", null, null, "graze", "rub", "sit", "listen"),
            new Set("s3", 2f, new double[]{0.6, 1.0, 1.6, 2.2}, "scratch", null, null, null, null, null, null, "bask")};
    private static final double GAP = 3.4, UP = 4.3, DIST = 13;
    private static final int[] CLOSE = {0, 1, 2, 7};
    private static final String[] PICKS = ARG.contains(":close:") ? ARG.substring(ARG.indexOf(":close:") + 7).split(",") : new String[0];

    private static BlockPos base;
    private static final int[] IDS = new int[8];
    private static int stage = -1;
    private static long next, needFrames;
    private static String shot;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            mc.options.fov().set(36); // издалека и узко: существа крупнее, перспектива не кривит
            server(mc, DebugMotion::build);
        }
        if (t < 220) return;
        long now = Util.getMillis();
        if (stage < 0) {
            stage = PICKS.length > 0 ? 200 : ARG.endsWith(":run") ? 50 : 0;
            next = 0;
        }
        if (now < next || DebugShots.pending() || DebugShots.frames < needFrames) return;
        if (shot != null) {
            DebugShots.shotAfter(shot, 0);
            shot = null;
            return;
        }
        if (stage < 3) {
            int a = new int[]{0, 40, 180}[stage];
            server(mc, (sp, level) -> look(sp, a, DIST));
            frame(new String[]{"front", "side", "back"}[stage]);
            return;
        }
        int closes = A ? 2 * CLOSE.length : 0;
        if (stage >= 100 && stage < 100 + closes) { // новые модели вплотную
            int i = CLOSE[(stage - 100) / 2], a = stage % 2 == 0 ? 28 : 150;
            server(mc, (sp, level) -> close(sp, i, a, i == 7 ? 8 : 5));
            frame("close_" + i + (a < 90 ? "_front" : "_back"));
            return;
        }
        if (stage >= 200 && stage < 200 + 2 * PICKS.length) {
            String[] p = PICKS[(stage - 200) / 2].split("-");
            int i = Integer.parseInt(p[0]);
            String act = p[1].contains("@") ? p[1].substring(0, p[1].indexOf('@')) : p[1];
            int a = p[1].contains("@") ? Integer.parseInt(p[1].substring(p[1].indexOf('@') + 1)) : 28;
            boolean gait = act.equals("walk") || act.equals("run");
            if (stage % 2 == 0) {
                BossAnims.debugMain = gait ? act : null;
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(gait ? 20f : 1f);
                    close(sp, i, a, i >= 4 && !A ? 8.5 : 6);
                });
                after(stage + 1, 1500);
                needFrames = DebugShots.frames + 3;
            } else {
                if (gait) server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(1f));
                else play(mc, i, act);
                int last = 0;
                for (int k = 2; k < p.length; k++) {
                    last = Integer.parseInt(p[k]);
                    DebugShots.shotAfter(i + "_" + act + "_" + a + "_" + last, Math.round(3000 + 200.0 * last));
                }
                after(stage + 1, Math.round(5000 + 200.0 * last));
            }
            return;
        }
        if (stage >= 200 && stage == 200 + 2 * PICKS.length) {
            BossAnims.debugMain = null;
            after(90, 500);
            return;
        }
        if (stage == 3 && closes > 0) stage = 100;
        else if (stage == 3 || stage == 100 + closes) {
            server(mc, (sp, level) -> look(sp, 24, DIST));
            after(10, 1200);
            return;
        }
        if (stage >= 10 && stage < 10 + 2 * SETS.length) { // чётные — пуск, нечётные — вернуть темп и дать договорить
            Set s = SETS[(stage - 10) / 2];
            if ((stage - 10) % 2 == 0) {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(s.tps));
                for (int i = 0; i < 8; i++) if (s.acts[i] != null) play(mc, i, s.acts[i]);
                for (double at : s.at) DebugShots.shotAfter(s.name + "_" + Math.round(at * 100), Math.round((3 + 20 * at) * 1000 / s.tps));
                after(stage + 1, Math.round((3 + 20 * s.at[s.at.length - 1] + 1.5) * 1000 / s.tps));
            } else {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f));
                after(stage + 1, 2200);
                needFrames = DebugShots.frames + 2;
            }
            return;
        }
        if (stage == 10 + 2 * SETS.length) stage = A ? 30 : 50;
        switch (stage) {
            case 30 -> { // позы: опухоль прорастает, мотылёк садится и сидит
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(1f);
                    if (level.getEntity(IDS[3]) instanceof Tumor tm) tm.finalizeSpawn(level, level.getCurrentDifficultyAt(tm.blockPosition()), MobSpawnType.EVENT, null);
                    if (level.getEntity(IDS[1]) instanceof EtherMoth m) m.settle(spot(1));
                });
                for (int at : new int[]{4, 9, 14, 19, 24, 29, 36}) DebugShots.shotAfter("grow_" + at, at * 1000L + 2000);
                after(31, 40000);
            }
            case 31 -> {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(3f));
                server(mc, (sp, level) -> close(sp, 1, 35, 4));
                for (int k = 0; k < 5; k++) DebugShots.shotAfter("perch_" + k, 2500 + k * 5000L);
                after(320, 24500);
            }
            case 320 -> {
                server(mc, (sp, level) -> look(sp, 24, DIST));
                after(32, 1500);
                needFrames = DebugShots.frames + 3;
            }
            case 32 -> { // гибель всех
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(2f);
                    for (Mob m : all(level)) m.kill();
                });
                for (int k = 1; k <= 4; k++) DebugShots.shotAfter("death_" + k, 1000 + k * 2000L);
                after(90, 10500);
            }
            case 50 -> { // звери боком: ходьба и бег на месте
                BossAnims.debugMain = "walk";
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(20f);
                    for (int i = 0; i < 8; i++) if (level.getEntity(IDS[i]) instanceof Mob m) place(m, i, -62f);
                    look(sp, 0, DIST);
                });
                after(51, 3500);
                needFrames = DebugShots.frames + 3;
            }
            case 51 -> {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(1f));
                for (int k = 0; k < 5; k++) DebugShots.shotAfter("walk_" + k, 2000 + k * 4000L);
                after(52, 19500);
            }
            case 52 -> {
                BossAnims.debugMain = "run";
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f));
                after(53, 2500);
            }
            case 53 -> {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(1f));
                for (int k = 0; k < 7; k++) DebugShots.shotAfter("run_" + k, 2000 + k * 1700L);
                after(54, 13500);
            }
            case 54 -> { // настоящий бег: скорость и темп — в журнал
                BossAnims.debugMain = null;
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(20f);
                    for (int i = 0; i < 8; i++) if (level.getEntity(IDS[i]) instanceof Mob m) {
                        place(m, i, 0f);
                        m.setNoAi(false);
                        m.goalSelector.removeAllGoals(x -> true);
                        m.targetSelector.removeAllGoals(x -> true);
                    }
                    look(sp, 50, 17);
                });
                after(55, 1800);
            }
            case 55, 58 -> {
                double speed = stage == 55 ? 0.8 : 1.3;
                int dir = stage == 55 ? 7 : -7;
                server(mc, (sp, level) -> {
                    for (Mob m : all(level)) m.getNavigation().moveTo(m.getX(), m.getY(), m.getZ() + dir, speed);
                });
                String n = stage == 55 ? "stroll" : "chase";
                DebugShots.shotAfter(n + "_a", 700);
                DebugShots.shotAfter(n + "_b", 1300);
                BossAnims.debugLog = 40;
                after(stage + 1, 4200);
            }
            case 56 -> after(58, 600);
            case 59 -> after(90, 300);
            case 90 -> {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f));
                after(91, 800);
            }
            case 91 -> {
                stage = 92;
                mc.options.fov().set(70);
                DebugShots.finish("motion");
            }
            default -> {}
        }
    }

    private static void play(Minecraft mc, int i, String act) {
        if (mc.level != null && mc.level.getEntity(IDS[i]) instanceof software.bernie.geckolib.animatable.GeoEntity g) g.triggerAnim(BossAnims.ACTION, act);
    }

    private static void frame(String name) {
        shot = name;
        after(stage + 1, 1000);
        needFrames = DebugShots.frames + 3;
    }

    private static void after(int to, long ms) {
        stage = to;
        next = Util.getMillis() + ms;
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

    private static List<Mob> all(ServerLevel level) {
        List<Mob> out = new ArrayList<>();
        for (int id : IDS) if (level.getEntity(id) instanceof Mob m) out.add(m);
        return out;
    }

    /** Место существа: четыре внизу, четыре на верхней ступени позади. */
    private static BlockPos spot(int i) {
        return base.offset((int) Math.round(i % 4 * GAP), i < 4 ? 1 : 1 + (int) UP, i < 4 ? 0 : -5);
    }

    private static void place(Mob m, int i, float yaw) {
        m.setNoAi(true);
        m.getNavigation().stop();
        m.setDeltaMovement(0, 0, 0);
        BlockPos p = spot(i);
        double lift = m.getType() == Reg.VOID_RAY.get() || m.getType() == Reg.STORM_WISP.get() || m.getType() == Reg.ETHER_MOTH.get() ? 1.1 : 0;
        if (lift > 0) m.setNoGravity(true);
        m.moveTo(p.getX() + 0.5, p.getY() + lift, p.getZ() + 0.5, yaw, 0f);
        m.setYHeadRot(yaw);
        m.setYBodyRot(yaw);
    }

    private static void look(ServerPlayer sp, int around, double dist) {
        double cx = base.getX() + 0.5 + 1.5 * GAP, cz = base.getZ() - 2, a = Math.toRadians(around);
        DebugShots.lookFrom(sp, cx - Math.sin(a) * dist, base.getY() + 4.6, cz + Math.cos(a) * dist, cx, base.getY() + 3.55, cz);
    }

    private static void close(ServerPlayer sp, int i, int around, double dist) {
        BlockPos p = spot(i);
        double a = Math.toRadians(around), y = p.getY() + (i == 2 ? 1.15 : i == 0 ? 0.55 : i == 7 ? 1.4 : i == 1 ? 0.9 : 1);
        DebugShots.lookFrom(sp, p.getX() + 0.5 - Math.sin(a) * dist, y + dist * 0.22, p.getZ() + 0.5 + Math.cos(a) * dist, p.getX() + 0.5, y, p.getZ() + 0.5);
    }

    private static void build(ServerPlayer sp, ServerLevel level) {
        level.setDayTime(5000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        base = BlockPos.containing(sp.getX() + 40, 236, sp.getZ() - 90);
        for (int dx = -7; dx <= 18; dx++) for (int dz = -16; dz <= 14; dz++) {
            for (int dy = 0; dy <= 12; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(base.offset(dx, 0, dz), Blocks.SMOOTH_STONE.defaultBlockState());
            if (dz <= -3) level.setBlockAndUpdate(base.offset(dx, (int) UP, dz), Blocks.SMOOTH_STONE.defaultBlockState());
        }
        if (A) level.setBlockAndUpdate(spot(2).above(5), Blocks.TINTED_GLASS.defaultBlockState()); // днём под небом шепчущий тает
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get())); // без него шепчущего не видно
        var kinds = kinds();
        for (int i = 0; i < 8; i++) {
            Mob m = kinds.get(i).create(level);
            if (m == null) continue;
            if (m instanceof Slime s) s.setSize(2, true);
            place(m, i, 0f);
            m.setPersistenceRequired();
            level.addFreshEntity(m);
            IDS[i] = m.getId();
        }
        look(sp, 0, DIST);
        ArcanumMod.LOG.info("Arcanum debug: motion {} — {}", ARG, IDS.length);
    }
}
