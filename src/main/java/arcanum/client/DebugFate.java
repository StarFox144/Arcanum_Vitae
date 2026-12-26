package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.accessory.Accessories;
import arcanum.core.Reg;
import arcanum.fate.Fated;
import arcanum.fate.Reweaving;
import arcanum.fate.Reweaving.FateFx;
import arcanum.fate.logic.FateMath;
import arcanum.fate.logic.FateMath.Boss;
import arcanum.fate.logic.FateMath.Pattern;
import com.mojang.authlib.GameProfile;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=fate} (п. 4.144), {@code -PdebugArg=} — части через «+»: {@code coil} — боссы с нитью вокруг тела,
 * {@code fx} — узоры по кадрам, {@code worn} — реликвии на манекене, {@code win} — подсказки, журнал, гайд.
 */
final class DebugFate {
    private DebugFate() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(6400, 200, 5600);
    private static final Vec3 C = Vec3.atBottomCenterOf(O);

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, needFrames;
    private static RemotePlayer dummy;
    /** Номер босса-подопытного на сервере. */
    private static volatile int subject = -1;

    private static boolean part(String name) {
        return ARG.isEmpty() || ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugFate::yard);
            if (part("coil")) coils(mc);
            if (part("fx")) effects(mc);
            if (part("worn")) worn(mc);
            if (part("win")) windows(mc);
        }
        if (t < 100 || mc.level == null || !drawn(mc) || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            DebugShots.finish("fate");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static long meshWait;

    /** Площадка дошла до клиента и построена: без сетки участка игра не рисует и стоящих на нём. Дольше двух минут не ждём. */
    private static boolean drawn(Minecraft mc) {
        if (meshWait == 0) meshWait = Util.getMillis() + 120_000;
        if (step >= 0 || Util.getMillis() > meshWait) return true;
        return mc.levelRenderer.isSectionCompiled(O) && mc.levelRenderer.isSectionCompiled(O.below()) && mc.levelRenderer.hasRenderedAllSections();
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        PLAN.add(new Step(() -> server(mc, r), wait, null));
    }

    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)), after, name));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        DebugShots.lookFrom(sp, C.x + x, C.y + y, C.z + z, C.x + tx, C.y + ty, C.z + tz);
    }

    private static LivingEntity boss(ServerLevel level, EntityType<? extends LivingEntity> type, double x, double z, int coil, Pattern... patterns) {
        LivingEntity e = type.create(level);
        if (e instanceof Mob m) m.setNoAi(true);
        e.moveTo(C.x + x, C.y, C.z + z, 0, 0);
        e.yBodyRot = e.yHeadRot = 0;
        switch (e) {
            case arcanum.boss.MadMage m -> m.setArena(O.offset((int) x, 0, (int) z), null);
            case arcanum.boss.ThresholdGuardian g -> g.setHome(O.offset((int) x, 0, (int) z), null);
            default -> {
            }
        }
        level.addFreshEntity(e);
        if (coil > 0) Reweaving.weave(level, e, coil, List.of(patterns), false);
        return e;
    }

    private static void sweep(ServerLevel level) {
        level.getEntitiesOfClass(Entity.class, new AABB(O).inflate(50), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
    }

    // ---------- нить вокруг тела ----------

    private static void coils(Minecraft mc) {
        run(mc, (sp, level) -> {
            sweep(level);
            boss(level, Reg.MAD_MAGE.get(), -9, 0, 1);
            boss(level, Reg.THRESHOLD_GUARDIAN.get(), 0, 0, 3);
            boss(level, Reg.HIVE_QUEEN.get(), 10, 0, 5);
            look(sp, 0, 3, 13, 0, 2, 0);
        }, 5000);
        look(mc, "coil_all", 0, 3.4, 14, 0, 2, 0, 2500);
        look(mc, "coil_mage", -8.2, 1.7, 4.2, -9, 1.2, 0, 1500);
        look(mc, "coil_guardian", 1, 2.4, 7.5, 0, 2, 0, 1500);
        look(mc, "coil_queen", 9, 2.2, 6.5, 10, 1.6, 0, 1500);
        run(mc, (sp, level) -> level.setDayTime(18000), 1500);
        look(mc, "coil_night", 0, 3.4, 14, 0, 2, 0, 2500);
        look(mc, "coil_night_mage", -8.2, 1.7, 4.2, -9, 1.2, 0, 1500);
        run(mc, (sp, level) -> level.setDayTime(5000), 1000);
    }

    // ---------- узоры ----------

    private static void dummy(Minecraft mc, double x, double z, float yaw) {
        if (dummy == null) {
            dummy = new RemotePlayer(mc.level, new GameProfile(UUID.nameUUIDFromBytes("arcanum-fate".getBytes()), "Mannequin")) {
                @Override
                public net.minecraft.client.resources.PlayerSkin getSkin() {
                    var skin = DebugHold.debugSkin();
                    return skin != null ? skin : super.getSkin();
                }
            };
            mc.level.addEntity(dummy);
        }
        dummy.setPos(C.x + x, C.y, C.z + z);
        dummy.xo = dummy.xOld = dummy.getX();
        dummy.yo = dummy.yOld = dummy.getY();
        dummy.zo = dummy.zOld = dummy.getZ();
        dummy.setYRot(yaw);
        dummy.yRotO = dummy.yBodyRot = dummy.yBodyRotO = dummy.yHeadRot = dummy.yHeadRotO = yaw;
    }

    /** Эффект — прямо на клиенте, через ms после его начала — кадр. */
    private static void frames(Minecraft mc, String name, Runnable fx, long... ms) {
        for (int i = 0; i < ms.length; i++) {
            PLAN.add(new Step(fx, ms[i], name + "_" + (i + 1)));
            PLAN.add(new Step(() -> {}, 1600, null));
        }
    }

    private static void effects(Minecraft mc) {
        Vec3 mid = C.add(-3.5, 1.1, 0), chest = C.add(4, 1.1, 0);
        run(mc, (sp, level) -> {
            sweep(level);
            subject = boss(level, Reg.MAD_MAGE.get(), -3.5, 0, 0).getId();
            look(sp, 0.4, 2.6, 7.5, 0.2, 1.1, 0);
        }, 4000);
        PLAN.add(new Step(() -> dummy(mc, 4, 0, 90), 1200, null));
        frames(mc, "tether", () -> FateArt.play(mc.level, FateFx.TETHER, mid, new Vec3(subject, dummy.getId(), FateMath.TETHER_TICKS), 1), 600, 1800, 2900);
        frames(mc, "thorn", () -> FateArt.play(mc.level, FateFx.THORN, mid, chest.subtract(mid), 1), 150, 300);
        frames(mc, "leech", () -> FateArt.play(mc.level, FateFx.LEECH, chest, mid.subtract(chest), 1), 300, 600);
        frames(mc, "echo", () -> FateArt.play(mc.level, FateFx.ECHO, C.add(4, 0, 0), new Vec3(FateMath.ECHO_DELAY, 0, 0), (float) FateMath.ECHO_RADIUS), 300, 900);
        frames(mc, "echo_hit", () -> FateArt.play(mc.level, FateFx.ECHO_HIT, C.add(4, 0, 0), Vec3.ZERO, (float) FateMath.ECHO_RADIUS), 150, 350);
        frames(mc, "knot", () -> FateArt.play(mc.level, FateFx.KNOT, chest, mid.subtract(chest), 1), 250, 500, 700);
        frames(mc, "spool", () -> FateArt.play(mc.level, FateFx.SPOOL, C.add(4, 0, 0), new Vec3(dummy.getId(), 0, 0), 1.4f), 400, 900);
        frames(mc, "cocoon", () -> FateArt.play(mc.level, FateFx.COIL, mid, new Vec3(subject, 1, 0), 3), 1200);
        frames(mc, "glance", () -> FateArt.play(mc.level, FateFx.GLANCE, mid.add(0.8, 0, 0.2), new Vec3(1, 0, 0), 1), 150);
        frames(mc, "break", () -> FateArt.play(mc.level, FateFx.BREAK, mid, new Vec3(subject, 0, 0), 2f), 150, 400, 800);
        for (int i = 1; i <= 2; i++) {
            long ms = i == 1 ? 900 : 1500;
            PLAN.add(new Step(() -> server(mc, (sp, level) -> {
                if (level.getEntity(subject) instanceof LivingEntity e) Reweaving.needle(level, e, C.add(4, 0, 0));
            }), ms, "needle_" + i));
            PLAN.add(new Step(() -> {}, 1600, null));
        }
        // глазами игрока: привязь и эхо под ногами
        run(mc, (sp, level) -> look(sp, 4, 1.7, 5, -3.5, 1.2, 0), 1500);
        PLAN.add(new Step(() -> FateArt.play(mc.level, FateFx.TETHER, mid, new Vec3(subject, mc.player.getId(), FateMath.TETHER_TICKS), 1), 1500, "tether_fp"));
        PLAN.add(new Step(() -> {}, 2500, null));
        PLAN.add(new Step(() -> FateArt.play(mc.level, FateFx.ECHO, C.add(4, 0, 5), new Vec3(FateMath.ECHO_DELAY, 0, 0), (float) FateMath.ECHO_RADIUS), 700, "echo_fp"));
        PLAN.add(new Step(() -> {}, 1500, null));
        PLAN.add(new Step(() -> FateArt.play(mc.level, FateFx.SPOOL, C, new Vec3(mc.player.getId(), 0, 0), 1.4f), 500, "spool_fp"));
        // полоса витка
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                sweep(level);
                LivingEntity e = boss(level, Reg.MAD_MAGE.get(), -3.5, 0, 4, Pattern.NEEDLES, Pattern.LEECH, Pattern.WARD);
                Reweaving.cocoon(level, e, Reweaving.of(e));
                look(sp, 0.4, 2.6, 7.5, -2, 1.1, 0);
            });
        }, 3500, "bar"));
        PLAN.add(new Step(() -> mc.options.hideGui = true, 300, null));
    }

    // ---------- реликвии на теле ----------

    private static ItemStack relic(Boss b) {
        return new ItemStack(Reg.RELICS.get(b).get());
    }

    private static void wear(ItemStack neck, ItemStack right, ItemStack left) {
        Accessories.of(dummy).setAll(List.of(ItemStack.EMPTY, neck, right, left));
    }

    private static void worn(Minecraft mc) {
        run(mc, (sp, level) -> {
            sweep(level);
            look(sp, 0, 1.6, 2.4, 0, 1.2, 0);
        }, 1500);
        PLAN.add(new Step(() -> {
            dummy(mc, 0, 0, 0);
            wear(relic(Boss.MOTHER), relic(Boss.GUARDIAN), relic(Boss.CHOIR));
        }, 1000, null));
        look(mc, "worn_a", 0, 1.5, 2.2, 0, 1.0, 0, 1500);
        look(mc, "worn_tear", 0.15, 1.35, 0.95, 0, 1.12, 0, 1200);
        look(mc, "worn_band", -1.15, 0.95, 0.85, -0.4, 0.75, 0.05, 1200);
        look(mc, "worn_fork", 1.15, 0.95, 0.85, 0.4, 0.75, 0.05, 1200);
        PLAN.add(new Step(() -> wear(relic(Boss.WEAVER), relic(Boss.QUEEN), relic(Boss.MAGE)), 800, null));
        look(mc, "worn_b", 0, 1.5, 2.2, 0, 1.0, 0, 1500);
        look(mc, "worn_spindle", 0.15, 1.35, 0.95, 0, 1.12, 0, 1200);
        look(mc, "worn_signet", -1.15, 0.95, 0.85, -0.4, 0.75, 0.05, 1200);
        look(mc, "worn_loop", 1.15, 0.95, 0.85, 0.4, 0.75, 0.05, 1200);
    }

    // ---------- окна ----------

    private static ItemStack sewn(ItemStack s, int n) {
        for (int i = 0; i < n; i++) Fated.sew(s, new ItemStack(Reg.FATE_THREAD.get(), 16));
        return s;
    }

    private static void tip(Minecraft mc, String name, ItemStack s) {
        PLAN.add(new Step(() -> mc.setScreen(new net.minecraft.client.gui.screens.Screen(net.minecraft.network.chat.Component.empty()) {
            @Override
            public void render(net.minecraft.client.gui.GuiGraphics g, int mx, int my, float partial) {
                super.render(g, mx, my, partial);
                g.renderTooltip(font, s, 40, 60);
            }
        }), 1200, name));
    }

    private static void windows(Minecraft mc) {
        PLAN.add(new Step(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                sp.getInventory().clearContent();
                int i = 0;
                for (ItemStack s : List.of(new ItemStack(Reg.FATE_KNOT.get(), 3), new ItemStack(Reg.FATE_THREAD.get(), 15), relic(Boss.GUARDIAN), relic(Boss.MOTHER), relic(Boss.CHOIR), relic(Boss.WEAVER), relic(Boss.QUEEN), relic(Boss.MAGE))) sp.getInventory().setItem(i++, s);
            });
        }, 800, null));
        PLAN.add(new Step(() -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)), 1500, "inventory"));
        tip(mc, "tip_sword", sewn(new ItemStack(Items.NETHERITE_SWORD), 5));
        tip(mc, "tip_staff", sewn(new ItemStack(Reg.STAFF.get()), 3));
        tip(mc, "tip_knot", new ItemStack(Reg.FATE_KNOT.get()));
        tip(mc, "tip_tear", relic(Boss.MOTHER));
        for (String e : List.of("", "fate_knot", "fate_threads")) {
            PLAN.add(new Step(() -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("underside"), e.isEmpty() ? null : ArcanumMod.rl("underside/" + e))), 2200, "journal_" + e));
        }
        PLAN.add(new Step(() -> {
            mc.setScreen(new GuideScreen());
            if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("fate"));
        }, 2000, "guide_1"));
        PLAN.add(new Step(() -> {
            if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("fate") + 1);
        }, 2000, "guide_2"));
        PLAN.add(new Step(() -> mc.setScreen(null), 300, null));
    }

    private static void yard(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        if (sp.serverLevel() != level) sp.teleportTo(level, O.getX(), O.getY() + 4, O.getZ(), 0, 0);
        for (int x = -18; x <= 18; x++) for (int z = -14; z <= 16; z++) {
            for (int y = 8; y >= 0; y--) if (!level.getBlockState(O.offset(x, y, z)).isAir()) level.setBlock(O.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(O.offset(x, -1, z), (Math.floorMod(x * 7 + z * 13, 5) == 0 ? Blocks.DEEPSLATE_TILES : Blocks.POLISHED_DEEPSLATE).defaultBlockState(), 2);
        }
        sweep(level);
        look(sp, 0, 3, 13, 0, 2, 0);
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
