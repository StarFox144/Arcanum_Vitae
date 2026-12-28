package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.core.Net;
import arcanum.core.Reg;
import arcanum.familiar.Bond;
import arcanum.familiar.BondCharmItem;
import arcanum.familiar.Familiar;
import arcanum.familiar.Familiars;
import arcanum.familiar.logic.BondMath;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=familiars} (п. 4.121): пятеро приручённых в ошейниках, под седлом и упряжью; посадка верхом
 * со стороны; езда по воде и полёт (скорость — в журнал); карточки; медальоны на экране; кулоны; переход в Изнанку.
 * {@code -PdebugArg=look|ride|cards|under} — только эта часть.
 */
final class DebugFamiliars {
    private DebugFamiliars() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final int LYNX = 0, MOTH = 1, HERON = 2, STAG = 3, RAY = 4;

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static final int[] IDS = new int[5];
    private static BlockPos base;
    private static int step = -1;
    private static long wait, needFrames;
    private static ArmorStand camera;

    private static boolean part(String name) {
        return ARG.isEmpty() || ARG.contains(name);
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugFamiliars::build);
            plan(mc);
        }
        if (t == 120) server(mc, DebugFamiliars::settle);
        if (t < 200 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            keys(mc, false, false);
            mc.setCameraEntity(mc.player);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            DebugShots.finish("familiars");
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

    private static void shot(String name, long after, Runnable r) {
        PLAN.add(new Step(r, after, name));
    }

    private static void plan(Minecraft mc) {
        if (part("look")) {
            int[] around = {0, 45, 90, 180};
            for (int a : around) shot("all_" + a, 1800, () -> server(mc, (sp, level) -> around(sp, base.getX() + 7.5, base.getY() + 2, base.getZ() + 0.5, a, 11)));
            for (int i = 0; i < 5; i++) for (int a : new int[]{35, 100}) {
                int k = i;
                double dist = i == MOTH ? 2.6 : i == RAY || i == STAG ? 5.2 : 3.6, up = i == STAG ? 2.3 : i == HERON ? 2.0 : i == MOTH || i == RAY ? 2.2 : 1.6;
                shot("close_" + i + "_" + a, 1800, () -> server(mc, (sp, level) -> around(sp, base.getX() + 0.5 + k * 3.5, base.getY() + up, base.getZ() + 0.5, a, dist)));
            }
        }
        if (part("ride")) {
            for (int k : new int[]{STAG, RAY}) {
                String n = k == STAG ? "stag" : "ray";
                run(() -> server(mc, (sp, level) -> {
                    Mob m = mob(level, k);
                    m.setNoAi(false); // без ИИ нет ни льда под копытами, ни рывка
                    sp.getAbilities().flying = false;
                    sp.onUpdateAbilities();
                    sp.stopRiding();
                    sp.teleportTo(level, m.getX() + 1, m.getY(), m.getZ() + 1, 0f, 0f);
                    boolean ok = Familiars.mount((Familiar) m, sp);
                    ArcanumMod.LOG.info("Arcanum debug: mount {} — {}", n, ok);
                }), 2500);
                for (int a : new int[]{60, 0, 180}) shot("seat_" + n + "_" + a, 1800, () -> watch(mc, a, 4.5, 1.4));
                run(() -> {
                    mc.setCameraEntity(mc.player);
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                    keys(mc, true, false);
                    if (k == RAY && mc.player != null) mc.player.setXRot(-14f);
                    speed(mc, n + " start");
                }, 1500);
                run(() -> speed(mc, n + " walk 1"), 1000);
                shot("go_" + n, 300, () -> speed(mc, n + " walk 2"));
                run(() -> PacketDistributor.sendToServer(new Net.FamiliarAbility(-1)), 300);
                shot("dash_" + n, 150, () -> speed(mc, n + " dash"));
                run(() -> speed(mc, n + " dash end"), 1200);
                shot("eyes_" + n, 900, () -> {
                    keys(mc, false, false);
                    mc.options.hideGui = false;
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                });
                run(() -> {
                    mc.options.hideGui = true;
                    server(mc, (sp, level) -> {
                        sp.stopRiding();
                        mob(level, k).setNoAi(true);
                        sp.getAbilities().flying = true;
                        sp.onUpdateAbilities();
                        place(level, k);
                    });
                }, 1200);
            }
        }
        if (part("cards")) {
            run(() -> server(mc, (sp, level) -> around(sp, base.getX() + 7.5, base.getY() + 2, base.getZ() + 0.5, 0, 8)), 2500);
            for (int i = 0; i < 5; i++) {
                int k = i;
                shot("card_" + i, 2500, () -> {
                    if (mc.level.getEntity(IDS[k]) instanceof Familiar f) mc.setScreen(new FamiliarScreen(f));
                });
            }
            shot("charms", 1500, () -> {
                mc.setScreen(null);
                mc.options.hideGui = false;
                server(mc, (sp, level) -> {
                    for (int i = 0; i < 5; i++) sp.getInventory().setItem(i, BondCharmItem.capture((Familiar) mob(level, i), i == 1));
                    sp.getInventory().setItem(5, new ItemStack(Reg.BOND_CHARM.get()));
                    sp.getInventory().setItem(6, new ItemStack(Reg.RAY_HARNESS.get()));
                    for (int i = 0; i < 3; i++) ((Familiar) mob(level, i)).bond().startCooldown(i * 100);
                });
            });
            shot("inventory", 1500, () -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            run(() -> {
                mc.setScreen(null);
                mc.options.hideGui = true;
            }, 400);
        }
        if (part("under")) {
            run(() -> server(mc, (sp, level) -> {
                for (int i = 0; i < 5; i++) {
                    Mob m = mob(level, i);
                    m.setNoAi(false);
                    ((Familiar) m).bond().order(Bond.Order.FOLLOW);
                }
                sp.getAbilities().flying = true;
                sp.onUpdateAbilities();
                ServerLevel under = level.getServer().getLevel(arcanum.underside.Underside.LEVEL);
                if (under != null) {
                    BlockPos at = new BlockPos(5000, 150, 5000);
                    for (int dx = -9; dx <= 9; dx++) for (int dz = -9; dz <= 9; dz++) under.setBlockAndUpdate(at.offset(dx, 0, dz), Blocks.MOSS_BLOCK.defaultBlockState());
                    sp.teleportTo(under, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 0f, 10f);
                }
            }), 9000);
            shot("under", 1500, () -> server(mc, (sp, level) -> {
                var with = Familiars.followers(sp, 24);
                ArcanumMod.LOG.info("Arcanum debug: in {} followers {} — {}", level.dimension().location(), with.size(), with.stream().map(f -> f.familiarKind().id).toList());
            }));
        }
    }

    // ---------- камера ----------

    /** Посмотреть на игрока верхом со стороны: камера — невидимая стойка. */
    private static void watch(Minecraft mc, int around, double dist, double up) {
        if (mc.player == null || mc.level == null) return;
        if (camera == null) camera = new ArmorStand(EntityType.ARMOR_STAND, mc.level);
        Entity v = mc.player.getVehicle() != null ? mc.player.getVehicle() : mc.player;
        double a = Math.toRadians(v.getYRot() + around);
        Vec3 at = v.position().add(0, up, 0), from = at.add(-Math.sin(a) * dist, 0.7, Math.cos(a) * dist), d = at.subtract(from);
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f, pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
        camera.moveTo(from.x, from.y - camera.getEyeHeight(), from.z, yaw, pitch);
        camera.setYHeadRot(yaw);
        camera.yHeadRotO = camera.yRotO = yaw;
        camera.xRotO = pitch;
        mc.setCameraEntity(camera);
    }

    private static void around(ServerPlayer sp, double x, double y, double z, int around, double dist) {
        double a = Math.toRadians(around);
        DebugShots.lookFrom(sp, x - Math.sin(a) * dist, y + dist * 0.18, z + Math.cos(a) * dist, x, y, z);
    }

    private static void keys(Minecraft mc, boolean forward, boolean jump) {
        mc.options.keyUp.setDown(forward);
        mc.options.keyJump.setDown(jump);
    }

    private static Vec3 lastPos;
    private static long lastTick;

    /** Сколько блоков в секунду с прошлого замера. */
    private static void speed(Minecraft mc, String what) {
        if (mc.player == null || mc.level == null) return;
        Vec3 p = mc.player.position();
        long now = mc.player.tickCount; // тики клиента: в фоновом окне он отстаёт от часов сервера
        if (lastPos != null && now > lastTick) ArcanumMod.LOG.info("Arcanum debug: {} — {} blocks/s, vehicle {}, y {}", what,
                String.format("%.1f", p.distanceTo(lastPos) * 20 / (now - lastTick)), mc.player.getVehicle() != null, String.format("%.1f", p.y));
        lastPos = p;
        lastTick = now;
    }

    // ---------- мир ----------

    private static void server(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> run) {
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return;
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null) run.accept(sp, sp.serverLevel());
        });
    }

    private static Mob mob(ServerLevel level, int i) {
        return (Mob) level.getEntity(IDS[i]);
    }

    private static void place(ServerLevel level, int i) {
        Mob m = mob(level, i);
        double lift = i == MOTH ? 1.4 : i == RAY ? 1.2 : 0;
        m.setDeltaMovement(Vec3.ZERO);
        m.moveTo(base.getX() + 0.5 + i * 3.5, base.getY() + 1 + lift, base.getZ() + 0.5, 0f, 0f);
        m.setYHeadRot(0f);
        m.setYBodyRot(0f);
        m.setOnGround(lift == 0); // без ИИ сам не узнает, что стоит, — а сидят и дремлют только на земле
    }

    private static void build(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld(); // мир мог сохраниться в Изнанке
        BlockPos spawn = level.getSharedSpawnPos();
        level.setDayTime(3000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        base = new BlockPos(spawn.getX() + 40, 236, spawn.getZ() - 90);
        sp.teleportTo(level, base.getX() + 0.5, base.getY() + 3, base.getZ() + 12.5, 180f, 0f);
        for (int dx = -14; dx <= 28; dx++) for (int dz = -14; dz <= 60; dz++) {
            for (int dy = 0; dy <= 9; dy++) level.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
            boolean water = dz > 14 && dz < 50 && dx > -13 && dx < 27; // дорога оленя: берег, вода, берег
            level.setBlock(base.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 2);
            level.setBlock(base.offset(dx, 0, dz), (water ? Blocks.WATER : dz > 6 ? Blocks.SNOW_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
        }
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        around(sp, base.getX() + 7.5, base.getY() + 2, base.getZ() + 0.5, 0, 11);
        ArcanumMod.LOG.info("Arcanum debug: familiars {}", ARG);
    }

    /**
     * Существа — отдельно от площадки и позже неё (п. 4.149): в только что загруженном краю мира их уносило вместе с чанком, и они
     * возвращались под другими номерами.
     */
    private static void settle(ServerPlayer sp, ServerLevel level) {
        level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(base).inflate(40, 12, 70)).forEach(Entity::discard);
        List<EntityType<? extends Mob>> kinds = List.of(Reg.MOON_LYNX.get(), Reg.ETHER_MOTH.get(), Reg.MIST_HERON.get(), Reg.FROST_STAG.get(), Reg.VOID_RAY.get());
        for (int i = 0; i < 5; i++) {
            Mob m = kinds.get(i).create(level);
            if (m == null) continue;
            // первый (светлый) окрас: на тёмном ошейник теряется
            for (int t = 0; t < 40 && arcanum.boss.BossAnims.variant(m, 1, 2) != 0; t++) m.setUUID(java.util.UUID.randomUUID());
            m.setNoAi(true);
            m.setPersistenceRequired();
            IDS[i] = m.getId();
            m.moveTo(base.getX() + 0.5 + i * 3.5, base.getY() + 1, base.getZ() + 0.5, 0f, 0f);
            level.addFreshEntity(m);
            place(level, i);
            Familiar f = (Familiar) m;
            f.bond().adopt(sp);
            f.bond().gain(BondMath.threshold(new int[]{5, 2, 4, 1, 3}[i]) + 15);
            if (Familiars.saddleItem(f.familiarKind()) != null) f.bond().saddle(true);
            if (i == LYNX || i == HERON) f.bond().order(Bond.Order.STAY); // сидит и отдыхает
        }
    }
}
