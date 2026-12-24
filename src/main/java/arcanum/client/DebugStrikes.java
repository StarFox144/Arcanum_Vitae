package arcanum.client;

import com.mojang.authlib.GameProfile;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=strikes} (п. 4.129): удары оружием. {@code -PdebugArg=} — части через «+»: {@code row} — ряд
 * манекенов, один приём по фазам (в кадре — весь удар), по снимку на приём; {@code eyes} — каждый приём из глаз на замахе и в
 * миг удара; {@code live} — живые серии из глаз при 4 тиках в секунду (след, перетекание); {@code left} — левша;
 * {@code hit} — настоящие удары по чучелу; {@code self} — коронные удары со стороны. Имя оружия
 * среди частей оставляет только его.
 */
final class DebugStrikes {
    private DebugStrikes() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "row+eyes+live+left+hit+self");
    private static final float[] PHASES = {0.001f, 0.14f, 0.26f, 0.38f, 0.5f, 0.66f, 0.85f};

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static final List<RemotePlayer> ROW = new ArrayList<>();
    private static volatile BlockPos o;
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            server(mc, DebugStrikes::place);
            plan(mc);
        }
        if (t < 80 || o == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            HandAnimations.debugP = -1f;
            HandAnimations.DEBUG_STRIKES.clear();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            DebugShots.finish("strikes");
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

    private static void shot(String name, long after, Runnable r) {
        PLAN.add(new Step(r, after, name));
    }

    private static void server(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null) r.accept(sp, sp.serverLevel());
        });
    }

    private static void place(ServerPlayer sp, ServerLevel level) {
        level.setDayTime(5000);
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getInventory().clearContent();
        BlockPos at = BlockPos.containing(sp.getX() - 96, 240, sp.getZ() + 64);
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-8, -1, -8), at.offset(8, -1, 8))) level.setBlockAndUpdate(q, Blocks.SMOOTH_STONE.defaultBlockState());
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-8, 0, -8), at.offset(8, 5, 8))) level.setBlockAndUpdate(q, Blocks.AIR.defaultBlockState());
        o = at;
        look(sp, 0, 0.75, 4.6);
    }

    /** Камера смотрит на север, на ряд манекенов. */
    private static void look(ServerPlayer sp, double x, double y, double z) {
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5;
        DebugShots.lookFrom(sp, cx + x, o.getY() + y + 0.9, cz + z, cx, o.getY() + 1.15, cz);
    }

    static ItemStack stack(String name) {
        return new ItemStack(BuiltInRegistries.ITEM.get(arcanum.ArcanumMod.rl(name)));
    }

    /** Ряд манекенов: стоят вполоборота к камере, бьют вправо от неё. */
    private static void row(Minecraft mc, ItemStack stack, Strike st) {
        for (int i = 0; i < PHASES.length; i++) {
            RemotePlayer e;
            if (ROW.size() <= i) {
                e = new RemotePlayer(mc.level, new GameProfile(UUID.nameUUIDFromBytes(("arcanum-strike-" + i).getBytes()), "Strike" + i));
                e.setId(-9000 - i);
                ROW.add(e);
                mc.level.addEntity(e);
            } else e = ROW.get(i);
            Vec3 at = new Vec3(o.getX() + 0.5 + (i - 3) * 1.5, o.getY(), o.getZ() + 0.5);
            e.setPos(at);
            e.setOldPosAndRot();
            float yaw = 38f; // лицом к камере и чуть вбок
            e.setYRot(yaw);
            e.yRotO = e.yBodyRot = e.yBodyRotO = e.yHeadRot = e.yHeadRotO = yaw;
            e.setItemInHand(InteractionHand.MAIN_HAND, stack);
            HandAnimations.DEBUG_STRIKES.put(e, new HandAnimations.Frozen(st, PHASES[i]));
        }
    }

    private static void hold(Minecraft mc, ItemStack stack) {
        mc.player.getInventory().selected = 0;
        mc.player.getInventory().setItem(0, stack);
        server(mc, (sp, level) -> {
            sp.getInventory().selected = 0;
            sp.getInventory().setItem(0, stack.copy());
        });
    }

    private static void plan(Minecraft mc) {
        List<String> weapons = new ArrayList<>(new java.util.TreeSet<>(Strike.weapons()));
        List<String> named = weapons.stream().filter(DebugStrikes::part).toList();
        if (!named.isEmpty()) weapons = new ArrayList<>(named);
        client(() -> {}, 2500);
        if (part("row")) {
            java.util.Set<Strike> seen = java.util.EnumSet.noneOf(Strike.class);
            client(() -> mc.options.hideGui = true, 100);
            for (String w : weapons) {
                Strike.Set set = Strike.of(w);
                List<Strike> all = new ArrayList<>(List.of(set.combo()));
                all.add(set.air());
                all.add(set.rush());
                for (Strike st : all) if (seen.add(st)) shot("row_" + st.name().toLowerCase() + "-" + w, 350, () -> row(mc, stack(w), st));
            }
            client(() -> {
                for (RemotePlayer e : ROW) e.remove(Entity.RemovalReason.DISCARDED);
                ROW.clear();
                HandAnimations.DEBUG_STRIKES.clear();
                mc.options.hideGui = false;
            }, 300);
        }
        if (part("eyes")) {
            for (String w : weapons) {
                client(() -> hold(mc, stack(w)), 1100);
                int i = 0;
                for (Strike st : new java.util.LinkedHashSet<>(List.of(Strike.of(w).combo()))) {
                    i++;
                    for (float p : new float[]{0.18f, 0.4f}) {
                        shot("eyes_" + w + "_" + i + (p < 0.3f ? "a" : "b") + "_" + st.name().toLowerCase(), 250, () -> {
                            HandAnimations.debugStrike = st;
                            HandAnimations.debugP = p;
                        });
                    }
                }
                client(() -> HandAnimations.debugP = -1f, 100);
            }
        }
        if (part("live")) live(mc, weapons, "");
        if (part("hit")) hit(mc, weapons);
        if (part("self")) self(mc, weapons);
        if (part("left")) {
            client(() -> mc.options.mainHand().set(net.minecraft.world.entity.HumanoidArm.LEFT), 1500);
            live(mc, named.isEmpty() ? List.of("ether_steel_sword", "threshold_spear") : named, "left_");
            client(() -> mc.options.mainHand().set(net.minecraft.world.entity.HumanoidArm.RIGHT), 600);
        }
    }

    /** Удары по чучелу: зомби без разума в двух с половиной блоках, 4 тика в секунду; первый удар серии и коронный. */
    private static void hit(Minecraft mc, List<String> weapons) {
        client(() -> server(mc, (sp, level) -> {
            var z = net.minecraft.world.entity.EntityType.HUSK.create(level);
            z.moveTo(o.getX() + 0.5, o.getY(), o.getZ() + 0.5, 0f, 0f);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.setSilent(true);
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1024);
            z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            z.setHealth(1024);
            level.addFreshEntity(z);
            DebugShots.lookFrom(sp, o.getX() + 0.5, o.getY() + 1.62, o.getZ() + 3.0, o.getX() + 0.5, o.getY() + 1.25, o.getZ() + 0.5);
        }), 1500);
        for (String w : weapons) {
            client(() -> hold(mc, stack(w)), 1300);
            client(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(4f)), 700);
            Strike[] combo = Strike.of(w).combo();
            for (int k = 0; k < 2; k++) {
                Strike st = k == 0 ? null : combo[combo.length - 1];
                String n = "hit_" + w + "_" + (k == 0 ? "1" : "9");
                client(() -> {
                    HandAnimations.debugNext = st;
                    mc.level.entitiesForRendering().forEach(e -> {
                        if (e instanceof net.minecraft.world.entity.monster.Husk) mc.gameMode.attack(mc.player, e);
                    });
                    mc.player.swing(InteractionHand.MAIN_HAND);
                }, 550);
                for (String q : new String[]{"a", "b", "c", "d"}) shot(n + q, q.equals("a") ? 150 : 260, () -> {});
                client(() -> {}, 1500);
            }
            client(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f)), 1200);
        }
        client(() -> server(mc, (sp, level) -> level.getEntitiesOfClass(net.minecraft.world.entity.monster.Husk.class,
                new net.minecraft.world.phys.AABB(o).inflate(12)).forEach(Entity::discard)), 500);
    }

    /** Коронные удары со стороны: камера спереди, 4 тика в секунду. */
    private static void self(Minecraft mc, List<String> weapons) {
        client(() -> server(mc, (sp, level) -> DebugShots.lookFrom(sp, o.getX() + 0.5, o.getY() + 1.62, o.getZ() + 0.5, o.getX() + 0.5, o.getY() + 1.3, o.getZ() + 6.0)), 1200);
        for (String w : weapons) {
            client(() -> {
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                hold(mc, stack(w));
            }, 1300);
            client(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(4f)), 700);
            Strike[] combo = Strike.of(w).combo();
            client(() -> {
                HandAnimations.debugNext = combo[combo.length - 1];
                mc.player.swing(InteractionHand.MAIN_HAND);
            }, 700);
            for (int i = 0; i < 6; i++) shot("self_" + w + "_" + i, 420, () -> {});
            client(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f)), 1300);
        }
        client(() -> mc.options.setCameraType(CameraType.FIRST_PERSON), 300);
    }

    /** Живые удары: игра на 4 тиках в секунду, снимок каждый тик-другой. */
    private static void live(Minecraft mc, List<String> weapons, String prefix) {
        client(() -> server(mc, (sp, level) -> {
            sp.setXRot(0f);
            look(sp, 0, 0.75, 4.6);
        }), 600);
        for (String w : weapons) {
            client(() -> hold(mc, stack(w)), 1200);
            client(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(4f)), 700);
            for (int i = 0; i < Strike.of(w).combo().length; i++) {
                int n = i + 1;
                shot(prefix + "live_" + w + "_" + n + "a", 700, () -> mc.player.swing(InteractionHand.MAIN_HAND));
                shot(prefix + "live_" + w + "_" + n + "b", 250, () -> {});
                shot(prefix + "live_" + w + "_" + n + "c", 300, () -> {});
                client(() -> {}, 700);
            }
            client(() -> server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f)), 1400);
        }
    }
}
