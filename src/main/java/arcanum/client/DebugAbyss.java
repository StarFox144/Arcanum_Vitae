package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.abyss.Abyss;
import arcanum.abyss.AbyssFx;
import arcanum.abyss.AbyssWellBlock;
import arcanum.abyss.Descent;
import arcanum.abyss.Stage;
import arcanum.abyss.logic.AbyssLayout;
import arcanum.abyss.logic.AbyssLayout.Room;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.abyss.logic.AbyssMath.Curse;
import arcanum.accessory.Accessories;
import arcanum.core.Reg;
import com.mojang.authlib.GameProfile;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Сцена {@code -PdebugScreen=abyss} (п. 4.145), {@code -PdebugArg=} — части через «+»: {@code rooms} — комнаты шести видов этажей,
 * {@code halls} — арены хозяев, {@code fight} — бой у печати по кадрам, {@code fx} — колодец, люк, алтари, нить, Око,
 * {@code win} — журнал, гайд, инвентарь.
 */
final class DebugAbyss {
    private DebugAbyss() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(6400, 200, 5200);
    private static final Vec3 C = Vec3.atBottomCenterOf(O);

    private record Step(Runnable run, long after, String shot, BooleanSupplier ready) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, needFrames, meshWait;
    private static RemotePlayer dummy;
    private static volatile Descent cur;
    /** Сервер переставил игрока: пока новое место не дошло и не построено, не снимать. */
    private static volatile boolean moved;
    /** Место камеры в бою: мобы толкают игрока, а снимать надо с одной точки. */
    private static Vec3 pin;
    private static float pinYaw, pinPitch;

    private static boolean part(String name) {
        return ARG.isEmpty() || ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            mc.options.fov().set(80);
            server(mc, DebugAbyss::yard);
            if (part("rooms")) rooms(mc);
            if (part("halls")) halls(mc);
            if (part("fight")) fight(mc);
            if (part("fx")) effects(mc);
            if (part("win")) windows(mc);
        }
        if (pin != null && mc.player != null) {
            mc.player.setPos(pin);
            mc.player.setDeltaMovement(Vec3.ZERO);
            mc.player.setYRot(pinYaw);
            mc.player.setXRot(pinPitch);
        }
        if (t < 100 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (step >= 0 && step < PLAN.size() && PLAN.get(step).ready != null && !PLAN.get(step).ready.getAsBoolean()) return;
        if (++step >= PLAN.size()) {
            DebugShots.finish("abyss");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
        meshWait = Util.getMillis() + 25_000;
    }

    /** Окрестность игрока построена; дольше 25 секунд не ждём. */
    private static boolean drawn(Minecraft mc) {
        if (Util.getMillis() > meshWait) return true;
        return moved && mc.levelRenderer.isSectionCompiled(mc.player.blockPosition()) && mc.levelRenderer.hasRenderedAllSections();
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        PLAN.add(new Step(() -> server(mc, r), wait, null, null));
    }

    private static void go(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        PLAN.add(new Step(() -> {
            moved = false;
            server(mc, (sp, level) -> {
                r.accept(sp, level);
                moved = true;
            });
        }, wait, null, () -> drawn(mc)));
    }

    private static void pause(long ms) {
        PLAN.add(new Step(() -> {}, ms, null, null));
    }

    // ---------- этажи ----------

    /** Зерно, при котором на этаже светло и есть все нужные комнаты. */
    private static long seed(int floor, Room... want) {
        for (long s = 1; s < 4000; s++) {
            var c = AbyssMath.curses(s, floor);
            if (c.contains(Curse.DARK) || c.contains(Curse.STORM)) continue;
            AbyssLayout l = AbyssLayout.generate(s, floor);
            boolean all = true;
            for (Room r : want) all &= !l.all(r).isEmpty();
            if (all) return s;
        }
        return 1;
    }

    private static void descend(ServerPlayer sp, int floor, long seed) {
        var server = sp.server;
        Descent old = cur;
        Descent d = Abyss.open(server, GlobalPos.of(server.overworld().dimension(), O), floor, seed);
        d.rush();
        cur = d;
        Abyss.enter(sp, d);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        if (old != null) Abyss.drop(old);
    }

    private static void at(ServerPlayer sp, Vec3 cell, double x, double y, double z, double tx, double ty, double tz) {
        DebugShots.lookFrom(sp, cell.x + x, cell.y + y, cell.z + z, cell.x + tx, cell.y + ty, cell.z + tz);
    }

    private static void look(Minecraft mc, String name, Function<Stage, Integer> room, double x, double y, double z, double tx, double ty, double tz, long after) {
        go(mc, (sp, level) -> {
            Integer i = room.apply(cur.stage());
            if (i != null) at(sp, Vec3.atLowerCornerOf(cur.stage().cell(i)), x, y, z, tx, ty, tz);
        }, 700);
        PLAN.add(new Step(() -> {}, after, name, null));
    }

    private static Function<Stage, Integer> room(Room r, int k) {
        return s -> {
            var all = s.layout.all(r);
            return all.isEmpty() ? null : all.get(k % all.size());
        };
    }

    private static void rooms(Minecraft mc) {
        for (AbyssMath.Theme t : AbyssMath.Theme.values()) {
            int floor = t.ordinal() * AbyssMath.STEP + 1;
            long seed = seed(floor, Room.HALL, Room.TRAP, Room.SHRINE);
            go(mc, (sp, level) -> descend(sp, floor, seed), 2500);
            look(mc, t.id + "_in", room(Room.ENTRANCE, 0), 2.6, 4.6, 2.6, 9.5, 1.2, 9.5, 600);
            look(mc, t.id + "_seal", room(Room.SEAL, 0), 13.4, 4.6, 2.6, 6.5, 1.2, 9.5, 600);
            look(mc, t.id + "_hall", room(Room.HALL, 0), 2.6, 4.6, 13.4, 9.5, 1.2, 6.5, 600);
            look(mc, t.id + "_trap", room(Room.TRAP, 0), 2.6, 4.6, 2.6, 9.5, 0.6, 9.5, 600);
            if (t.ordinal() < 3) {
                look(mc, t.id + "_treasure", room(Room.TREASURE, 0), 13.4, 4.6, 13.4, 6.5, 1.2, 6.5, 600);
                look(mc, t.id + "_shrine", room(Room.SHRINE, 0), 7.5, 3.0, 13.4, 7.5, 1.6, 6, 600);
            } else look(mc, t.id + "_exit", room(Room.EXIT, 0), 2.6, 4.6, 2.6, 9.5, 0.6, 9.5, 600);
        }
    }

    private static void halls(Minecraft mc) {
        for (int floor : new int[]{5, 10, 20, 30}) {
            go(mc, (sp, level) -> descend(sp, floor, 3), 2500);
            boolean grand = AbyssMath.grand(floor);
            double side = grand ? 48 : 16;
            look(mc, "hall" + floor + "_in", room(Room.ARENA, 0), 2.5, 3.2, side / 2, side * 0.6, 3.5, side / 2, 700);
            look(mc, "hall" + floor + "_corner", room(Room.ARENA, 0), grand ? 11.5 : 7.5, grand ? 10 : 5, grand ? 11.5 : 2.2, side * 0.6, 1, side * 0.6, 700);
            if (grand) look(mc, "hall" + floor + "_up", room(Room.ARENA, 0), side / 2, 3, side * 0.75, side / 2, 16, side * 0.4, 700);
        }
    }

    // ---------- бой ----------

    private static void fight(Minecraft mc) {
        long seed = seed(6, Room.SHRINE);
        go(mc, (sp, level) -> descend(sp, 6, seed), 2500);
        look(mc, "fight_0", room(Room.SEAL, 0), 7.6, 3.6, 13.9, 8, 1.5, 6.5, 500);
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            pin = mc.player.position();
            pinYaw = mc.player.getYRot();
            pinPitch = mc.player.getXRot();
            server(mc, (sp, level) -> {
                sp.setGameMode(GameType.SURVIVAL);
                sp.getAbilities().invulnerable = true;
                sp.getAbilities().mayfly = true;
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
            });
        }, 500, "fight_1", null));
        for (int i = 2; i <= 7; i++) PLAN.add(new Step(() -> {}, 450, "fight_" + i, null));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> kill(level)), 2600, "fight_wave2", null));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            sp.setGameMode(GameType.CREATIVE); // мобы больше не толкают камеру
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            Integer i = room(Room.SEAL, 0).apply(cur.stage());
            at(sp, Vec3.atLowerCornerOf(cur.stage().cell(i)), 7.6, 3.6, 13.9, 8, 1.5, 6.5);
        }), 500, null, null));
        PLAN.add(new Step(() -> server(mc, (sp, level) -> kill(level)), 250, "fight_break1", null));
        PLAN.add(new Step(() -> {}, 150, "fight_break1b", null));
        PLAN.add(new Step(() -> {}, 350, "fight_break2", null));
        PLAN.add(new Step(() -> {}, 1500, "fight_after", null));
        PLAN.add(new Step(() -> {
            mc.options.hideGui = true;
            pin = null;
            server(mc, (sp, level) -> {
                sp.setGameMode(GameType.CREATIVE);
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
            });
        }, 400, null, null));
    }

    private static void kill(ServerLevel level) {
        level.getEntitiesOfClass(Mob.class, cur.stage().bounds(), m -> true).forEach(Entity::kill);
    }

    // ---------- колодец, люк, алтари, нить, Око ----------

    private static void effects(Minecraft mc) {
        if (PLAN.isEmpty()) pause(3000);
        go(mc, (sp, level) -> overworld(sp, 0, 2.6, 4.6, 0, 0.6, 0), 2500);
        PLAN.add(new Step(() -> {}, 700, "well", null));
        go(mc, (sp, level) -> overworld(sp, 0.6, 3.4, 1.6, 0, 0.6, 0), 700);
        PLAN.add(new Step(() -> {}, 700, "well_top", null));
        go(mc, (sp, level) -> overworld(sp, 0, 2.6, 4.6, 0, 0.8, 0), 700);
        Vec3 top = C.add(0, AbyssWellBlock.HEIGHT / 16.0, 0);
        frames(mc, "pull", AbyssFx.PULL, top, new Vec3(40, 0, 0), 1, 500, 1100, 1800);
        frames(mc, "home", AbyssFx.HOME, top, Vec3.ZERO, 1, 300, 800, 1300);
        Vec3 side = C.add(6, 0, 0);
        go(mc, (sp, level) -> overworld(sp, 6, 2.2, 4.8, 6, 1, 0), 700);
        frames(mc, "rise", AbyssFx.RISE, side, new Vec3(24, 0, 0), 1, 400, 1000, 1300);
        frames(mc, "storm", AbyssFx.STORM, side, new Vec3(26, 0, 0), 1.7f, 400, 1100, 1400);
        PLAN.add(new Step(() -> dummy(mc, 6, 0, 0), 600, null, null));
        for (Boon b : new Boon[]{Boon.MIGHT, Boon.SPRING}) for (long ms : new long[]{500, 1100}) {
            PLAN.add(new Step(() -> AbyssArt.play(mc.level, AbyssFx.BOON, dummy.position(), new Vec3(dummy.getId(), b.ordinal(), 0), 1), ms, "boon_" + b.id + "_" + ms, null));
            pause(1500);
        }
        PLAN.add(new Step(() -> Accessories.of(dummy).setAll(List.of(ItemStack.EMPTY, new ItemStack(Reg.ABYSS_EYE.get()), ItemStack.EMPTY, ItemStack.EMPTY)), 500, null, null));
        go(mc, (sp, level) -> overworld(sp, 6, 1.5, 2.1, 6, 1.0, 0), 500);
        PLAN.add(new Step(() -> {}, 500, "eye_worn", null));
        go(mc, (sp, level) -> overworld(sp, 6.15, 1.35, 0.95, 6, 1.12, 0), 500);
        PLAN.add(new Step(() -> {}, 500, "eye_close", null));
        go(mc, (sp, level) -> overworld(sp, 4.9, 1.3, -0.9, 6, 1.1, 0), 500);
        PLAN.add(new Step(() -> {}, 500, "eye_back", null));

        // этаж с алтарями: имя, подсказка, взятый дар; падение, нить, люк
        long seed = seed(1, Room.SHRINE);
        go(mc, (sp, level) -> descend(sp, 1, seed), 2500);
        look(mc, "altar_all", room(Room.SHRINE, 0), 7.5, 2.7, 13.2, 7.5, 1.8, 6, 700);
        look(mc, "altar_aim", room(Room.SHRINE, 0), 7.5, 2.7, 8.6, 7.5, 1.6, 5.5, 700);
        look(mc, "thread", room(Room.ENTRANCE, 0), 3, 2.6, 12.6, 9, 2.4, 6, 1500);
        for (long ms : new long[]{300, 700, 1200}) {
            PLAN.add(new Step(() -> server(mc, (sp, level) -> AbyssFx.send(level, AbyssFx.FALL, cur.stage().landing(), new Vec3(0, -6, 0), 1)), ms, "fall_" + ms, null));
            pause(1400);
        }
        look(mc, "hatch_shut", room(Room.EXIT, 0), 2.6, 5, 2.6, 9, 0.4, 9, 700);
        PLAN.add(new Step(() -> server(mc, (sp, level) -> {
            sp.setGameMode(GameType.SURVIVAL);
            sp.getAbilities().invulnerable = true;
            sp.getAbilities().mayfly = true;
            sp.getAbilities().flying = true;
            sp.onUpdateAbilities();
            cur.breakSeals();
        }), 1700, "hatch_1", null));
        for (int i = 2; i <= 4; i++) PLAN.add(new Step(() -> {}, 450, "hatch_" + i, null));
        pause(2500);
        PLAN.add(new Step(() -> {}, 500, "hatch_open", null));
        look(mc, "hatch_top", room(Room.EXIT, 0), 8, 5.4, 11.5, 8, 0, 8, 900);
        // «Тьма»: тот же вид этажа без огней
        long dark = darkSeed();
        go(mc, (sp, level) -> descend(sp, 3, dark), 2500);
        PLAN.add(new Step(() -> mc.options.hideGui = false, 1200, "dark_in", null));
        look(mc, "dark_seal", room(Room.SEAL, 0), 7.6, 3.4, 13.9, 8, 1.6, 6.5, 900);
        PLAN.add(new Step(() -> mc.options.hideGui = true, 300, null, null));
    }

    private static long darkSeed() {
        for (long s = 1; s < 4000; s++) if (AbyssMath.curses(s, 3).contains(Curse.DARK)) return s;
        return 1;
    }

    private static void frames(Minecraft mc, String name, int kind, Vec3 at, Vec3 dir, float s, long... ms) {
        for (int i = 0; i < ms.length; i++) {
            PLAN.add(new Step(() -> AbyssArt.play(mc.level, kind, at, dir, s), ms[i], name + "_" + (i + 1), null));
            pause(1700);
        }
    }

    private static void dummy(Minecraft mc, double x, double z, float yaw) {
        dummy = new RemotePlayer(mc.level, new GameProfile(UUID.nameUUIDFromBytes("arcanum-abyss".getBytes()), "Mannequin")) {
            @Override
            public net.minecraft.client.resources.PlayerSkin getSkin() {
                var skin = DebugHold.debugSkin();
                return skin != null ? skin : super.getSkin();
            }
        };
        mc.level.addEntity(dummy);
        dummy.setPos(C.x + x, C.y, C.z + z);
        dummy.xo = dummy.xOld = dummy.getX();
        dummy.yo = dummy.yOld = dummy.getY();
        dummy.zo = dummy.zOld = dummy.getZ();
        dummy.setYRot(yaw);
        dummy.yRotO = dummy.yBodyRot = dummy.yBodyRotO = dummy.yHeadRot = dummy.yHeadRotO = yaw;
    }

    // ---------- окна ----------

    private static void windows(Minecraft mc) {
        if (PLAN.isEmpty()) pause(3000);
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                sp.getInventory().clearContent();
                int i = 0;
                for (ItemStack s : List.of(new ItemStack(Reg.ABYSS_WELL.get()), new ItemStack(Reg.ABYSS_SHARD.get(), 24), new ItemStack(Reg.ABYSS_EYE.get()))) sp.getInventory().setItem(i++, s);
            });
        }, 800, null, null));
        PLAN.add(new Step(() -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)), 1500, "inventory", null));
        PLAN.add(new Step(() -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("underside"), null)), 2200, "journal", null));
        PLAN.add(new Step(() -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("underside"), ArcanumMod.rl("underside/abyss"))), 2200, "journal_abyss", null));
        for (int i = 0; i < 2; i++) {
            int k = i;
            PLAN.add(new Step(() -> {
                mc.setScreen(new GuideScreen());
                if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("abyss") + k);
            }, 2000, "guide_" + (i + 1), null));
        }
        PLAN.add(new Step(() -> mc.setScreen(null), 300, null, null));
    }

    // ---------- площадка ----------

    private static void overworld(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        ServerLevel level = sp.server.overworld();
        if (sp.serverLevel() != level) sp.teleportTo(level, C.x, C.y + 4, C.z + 4, 180, 0);
        DebugShots.lookFrom(sp, C.x + x, C.y + y, C.z + z, C.x + tx, C.y + ty, C.z + tz);
    }

    private static void yard(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        from.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        level.setDayTime(13500);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        if (sp.serverLevel() != level) sp.teleportTo(level, O.getX(), O.getY() + 4, O.getZ() + 4, 180, 0);
        for (int x = -12; x <= 14; x++) for (int z = -10; z <= 10; z++) {
            for (int y = 8; y >= 0; y--) if (!level.getBlockState(O.offset(x, y, z)).isAir()) level.setBlock(O.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(O.offset(x, -1, z), (Math.floorMod(x * 7 + z * 13, 5) == 0 ? Blocks.DEEPSLATE_TILES : Blocks.POLISHED_DEEPSLATE).defaultBlockState(), 2);
        }
        level.setBlock(O, Reg.ABYSS_WELL.get().defaultBlockState(), 3);
        level.getEntitiesOfClass(Entity.class, new AABB(O).inflate(40), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        overworld(sp, 0, 2.6, 4.6, 0, 0.6, 0);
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
