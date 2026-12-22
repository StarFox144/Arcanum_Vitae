package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.golem.GolemCore;
import arcanum.golem.GolemEntity;
import arcanum.golem.GolemMaterial;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=golems} (п. 4.113): восемь големов в ряд — все тела и все ядра. Виды ряда и каждого вплотную,
 * груз в руке, ходьба, дела и причуды покадрово (игра 1 тик в секунду, все восемь сразу — каждый кадр показывает восемь
 * анимаций), поза без эфира, гибель; за спинами — оболочки. {@code -PdebugArg=acts} — сразу к движениям.
 */
final class DebugGolems {
    private DebugGolems() {}

    private static final GolemMaterial[] BODY = {GolemMaterial.CLAY, GolemMaterial.STRAW, GolemMaterial.STONE, GolemMaterial.CLAY, GolemMaterial.WOOD,
            GolemMaterial.IRON, GolemMaterial.STARSILVER, GolemMaterial.ETHER_STEEL};
    /** Груз: предмет и блоки, у стража — пусто. */
    private static final Item[] CARGO = {Items.APPLE, Items.WHEAT, null, Items.IRON_INGOT, Items.OAK_LOG, Items.SPRUCE_SAPLING, Items.REDSTONE, null};
    /** Дела по порядку ядер: подборщик, жнец, страж, носильщик, дровосек, пастух, алхимик, чистильщик. */
    private static final String[][] ACTS = {
            {"take", "reap", "strike", "give", "chop", "feed", "pour", "sweep"},
            {"wave", "plant", "cheer", "stretch", "dust", "tinker", "toss", "wake"}};
    private static final double[][] AT = {{0.1, 0.2, 0.35, 0.5, 0.75}, {0.2, 0.4, 0.7, 1.1, 1.6}};
    private static final boolean ACTS_ONLY = System.getProperty("arcanum.debugArg", "").equals("acts");
    private static final double GAP = 2.4;

    private static BlockPos base;
    private static final int[] IDS = new int[BODY.length];
    private static int stage = -1;
    private static long next, needFrames;
    private static String shot;

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugGolems::build);
        }
        if (t < 220) return;
        long now = Util.getMillis();
        if (stage < 0) {
            stage = ACTS_ONLY ? 100 : 0;
            next = 0;
        }
        if (now < next || DebugShots.pending() || DebugShots.frames < needFrames) return;
        if (shot != null) { // камера на месте и кадр уже отрисован
            DebugShots.shotAfter(shot, 0);
            shot = null;
            return;
        }
        int n = BODY.length;
        if (stage < 3) { // ряд: спереди, вполоборота, сзади
            int a = stage == 0 ? 0 : stage == 1 ? 38 : 180;
            server(mc, (sp, level) -> row(sp, a, a == 38 ? 11.5 : 10.5));
            frame(new String[]{"row_front", "row_34", "row_back"}[stage]);
            return;
        }
        if (stage < 3 + 2 * n) { // вплотную: спереди и сзади
            int i = (stage - 3) / 2, a = (stage - 3) % 2 == 0 ? 26 : 155;
            server(mc, (sp, level) -> close(sp, i, a));
            frame("close_" + GolemCore.values()[i].id + (a < 90 ? "_front" : "_back"));
            return;
        }
        if (stage == 3 + 2 * n) stage = 100;
        switch (stage) {
            case 100 -> { // шаг: ряд идёт на зрителя
                server(mc, (sp, level) -> {
                    row(sp, 30, 13);
                    for (GolemEntity g : all(level)) {
                        g.setNoAi(false);
                        g.goalSelector.removeAllGoals(x -> true);
                        g.targetSelector.removeAllGoals(x -> true);
                    }
                });
                after(1000, () -> {}, 1500);
                needFrames = DebugShots.frames + 3;
            }
            case 1000 -> { // путь строится только у стоящего на земле — через пару тиков после включения ИИ
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(4f);
                    for (GolemEntity g : all(level)) g.getNavigation().moveTo(g.getX(), g.getY(), g.getZ() + 6, 1.0);
                });
                for (int k = 0; k < 6; k++) DebugShots.shotAfter("walk_" + k, 1600 + k * 700L);
                after(101, () -> {}, 5600);
            }
            case 101 -> {
                server(mc, (sp, level) -> {
                    for (int i = 0; i < IDS.length; i++) if (level.getEntity(IDS[i]) instanceof GolemEntity g) place(g, i);
                    row(sp, 0, 10.5);
                    level.getServer().tickRateManager().setTickRate(20f);
                });
                after(102, () -> {}, 2500);
                needFrames = DebugShots.frames + 3;
            }
            case 102, 103 -> { // дела и причуды: 1 тик в секунду
                int set = stage - 102;
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(1f));
                for (int i = 0; i < n; i++)
                    if (mc.level.getEntity(IDS[i]) instanceof GolemEntity g) g.triggerAnim(BossAnims.ACTION, ACTS[set][i]);
                for (double at : AT[set]) DebugShots.shotAfter((set == 0 ? "work_" : "fidget_") + Math.round(at * 100), Math.round((3 + 20 * at) * 1000));
                after(set == 0 ? 104 : 105, () -> {}, Math.round((3 + 20 * AT[set][AT[set].length - 1] + 1.5) * 1000));
            }
            case 104 -> {
                server(mc, (sp, level) -> { // причуды — с пустыми руками
                    level.getServer().tickRateManager().setTickRate(20f);
                    for (GolemEntity g : all(level)) {
                        g.getInventory().clearContent();
                        g.showCargo();
                    }
                });
                after(103, () -> {}, 2500);
                needFrames = DebugShots.frames + 3;
            }
            case 105 -> { // без эфира
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(20f);
                    for (GolemEntity g : all(level)) {
                        CompoundTag tag = new CompoundTag();
                        g.addAdditionalSaveData(tag);
                        tag.putBoolean("Drained", true);
                        g.readAdditionalSaveData(tag);
                    }
                });
                after(1060, () -> {}, 4500);
                shot = "drained";
            }
            case 1060 -> {
                server(mc, (sp, level) -> row(sp, 38, 11.5));
                stage = 106;
                frame("drained_34");
            }
            case 107 -> { // гибель
                server(mc, (sp, level) -> {
                    row(sp, 0, 10.5);
                    level.getServer().tickRateManager().setTickRate(2f);
                    for (GolemEntity g : all(level)) g.kill();
                });
                for (int k = 1; k <= 4; k++) DebugShots.shotAfter("death_" + k, 1200 + k * 2000L);
                after(1080, () -> {}, 10500);
            }
            case 1080 -> {
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f));
                after(108, () -> {}, 3500);
            }
            case 108 -> { // оболочки за спинами
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(20f);
                    level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, sp.getBoundingBox().inflate(40)).forEach(net.minecraft.world.entity.Entity::discard);
                    shells(sp, 3, 0, 7.5);
                });
                frame("shells");
            }
            case 109 -> {
                server(mc, (sp, level) -> shells(sp, 1, 25, 3.6));
                frame("shells_a");
            }
            case 110 -> {
                server(mc, (sp, level) -> shells(sp, 5, 25, 3.6));
                frame("shells_b");
            }
            case 111 -> {
                stage = 112;
                DebugShots.finish("golems");
            }
            default -> {}
        }
    }

    /** Снять после переезда камеры: не раньше, чем через секунду и три отрисованных кадра. */
    private static void frame(String name) {
        shot = name;
        after(stage + 1, () -> {}, 1000);
        needFrames = DebugShots.frames + 3;
    }

    private static void after(int to, Runnable run) {
        after(to, run, 0);
    }

    private static void after(int to, Runnable run, long ms) {
        run.run();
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

    private static java.util.List<GolemEntity> all(ServerLevel level) {
        java.util.List<GolemEntity> out = new java.util.ArrayList<>();
        for (int id : IDS) if (level.getEntity(id) instanceof GolemEntity g) out.add(g);
        return out;
    }

    private static void place(GolemEntity g, int i) {
        g.setNoAi(true);
        g.getNavigation().stop();
        g.setDeltaMovement(0, 0, 0);
        g.moveTo(base.getX() + 0.5 + i * GAP, base.getY() + 1, base.getZ() + 0.5, 0f, 0f);
        g.setYHeadRot(0f);
        g.setYBodyRot(0f);
    }

    /** Взгляд на середину ряда: around — угол обхода от лица. */
    private static void row(ServerPlayer sp, int around, double dist) {
        double cx = base.getX() + 0.5 + (BODY.length - 1) * GAP / 2, cz = base.getZ() + 0.5, a = Math.toRadians(around);
        DebugShots.lookFrom(sp, cx - Math.sin(a) * dist, base.getY() + 3.0, cz + Math.cos(a) * dist, cx, base.getY() + 1.8, cz);
    }

    private static void close(ServerPlayer sp, int i, int around) {
        double cx = base.getX() + 0.5 + i * GAP, cz = base.getZ() + 0.5, a = Math.toRadians(around);
        DebugShots.lookFrom(sp, cx - Math.sin(a) * 2.5, base.getY() + 2.4, cz + Math.cos(a) * 2.5, cx, base.getY() + 1.85, cz);
    }

    private static void shells(ServerPlayer sp, int i, int around, double dist) {
        double cx = base.getX() + 0.5 + i * GAP, cz = base.getZ() - 3.5, a = Math.toRadians(around);
        DebugShots.lookFrom(sp, cx - Math.sin(a) * dist, base.getY() + 2.8, cz + Math.cos(a) * dist, cx, base.getY() + 1.4, cz);
    }

    private static void build(ServerPlayer sp, ServerLevel level) {
        level.setDayTime(6000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        base = BlockPos.containing(sp.getX() + 40, 236, sp.getZ() - 40);
        for (int dx = -6; dx <= BODY.length * GAP + 5; dx++) for (int dz = -8; dz <= 16; dz++) {
            level.setBlockAndUpdate(base.offset(dx, 0, dz), Reg.STEADFAST_MASONRY.get().defaultBlockState());
            for (int dy = 1; dy <= 8; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
        }
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        for (int i = 0; i < BODY.length; i++) {
            GolemEntity g = Reg.GOLEM.get().create(level);
            if (g == null) continue;
            g.setup(BODY[i], GolemCore.values()[i], null, base.above());
            place(g, i);
            if (CARGO[i] != null) g.getInventory().addItem(new ItemStack(CARGO[i], 3));
            g.showCargo();
            level.addFreshEntity(g);
            IDS[i] = g.getId();
        }
        GolemMaterial[] all = GolemMaterial.values();
        for (int i = 0; i < all.length; i++)
            level.setBlockAndUpdate(base.offset((int) Math.round(i * GAP), 1, -4), Reg.GOLEM_SHELLS.get(all[i]).get().defaultBlockState()
                    .setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH).setValue(arcanum.golem.GolemShellBlock.CORE, i == 0 ? 0 : i + 1));
        row(sp, 0, 10.5);
        ArcanumMod.LOG.info("Arcanum debug: golems — {}", IDS.length);
    }
}
