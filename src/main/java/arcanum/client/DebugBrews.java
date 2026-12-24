package arcanum.client;

import arcanum.brew.Brew;
import arcanum.brew.BrewEffects;
import arcanum.brew.Kitchen;
import arcanum.brew.ThrownFlask;
import arcanum.content.CrucibleBlockEntity;
import arcanum.core.Reg;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=brews} (п. 4.126), {@code -PdebugArg=} — части через «+»: {@code pot} — настой в Тигле и плашка
 * Монокля; {@code flasks} — разрывы всех колб по тикам (или одна по имени настоя); {@code food} — пирог и блюда в руке;
 * {@code drink} — выпитые настои: значки, контуры сквозь стену, вспышка Феникса.
 */
final class DebugBrews {
    private DebugBrews() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "pot+flasks+food+drink");

    private record Step(Runnable run, long after, String shot, int tick) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static volatile BlockPos o;
    private static int step = -1;
    private static long wait, needFrames;
    private static volatile long mark;

    private static boolean part(String name) {
        return ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugBrews::place);
            plan(mc);
        }
        if (t < 100 || o == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (step + 1 < PLAN.size() && PLAN.get(step + 1).tick >= 0 && since(mc) < PLAN.get(step + 1).tick) return;
        if (++step >= PLAN.size()) {
            server(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(20);
                sp.removeAllEffects();
            });
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            DebugShots.finish("brews");
            return;
        }
        Step s = PLAN.get(step);
        if (s.tick >= 0) {
            DebugShots.shotAfter(s.shot + "_" + since(mc), 0);
            return;
        }
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
    }

    private static long since(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return server == null || mark < 0 ? -1 : server.overworld().getGameTime() - mark;
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        PLAN.add(new Step(() -> server(mc, r), wait, null, -1));
    }

    private static void shot(Minecraft mc, String name, long after, BiConsumer<ServerPlayer, ServerLevel> r) {
        PLAN.add(new Step(() -> server(mc, r), after, name, -1));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5;
        DebugShots.lookFrom(sp, cx + x, o.getY() + y, cz + z, cx + tx, o.getY() + ty, cz + tz);
    }

    private static void plan(Minecraft mc) {
        run(mc, (sp, level) -> look(sp, 0, 2, 7, 0, 1, 0), 25000);
        if (part("pot")) {
            for (Brew b : new Brew[]{Brew.PHOENIX, Brew.ETHER_TIDE, Brew.HONEYWARD, Brew.UMBRAL})
                shot(mc, "pot_" + b.id, 2600, (sp, level) -> {
                    pot(level, b, 3);
                    look(sp, 1.3, 2.1, 1.9, 0, 0.8, 0);
                });
            shot(mc, "pot_low", 2600, (sp, level) -> {
                pot(level, Brew.STONESKIN, 1);
                look(sp, 0.9, 2.6, 1.3, 0, 0.6, 0);
            });
            PLAN.add(new Step(() -> mc.options.hideGui = false, 200, null, -1));
            shot(mc, "pot_hud", 2600, (sp, level) -> {
                pot(level, Brew.TRUESIGHT, 2);
                sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.MONOCLE.get()));
                sp.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get()));
                look(sp, 1.3, 2.1, 1.9, 0, 0.8, 0);
            });
            run(mc, (sp, level) -> {
                sp.getInventory().clearContent();
                level.removeBlock(o, false);
                level.setBlockAndUpdate(o.below(), Blocks.GRASS_BLOCK.defaultBlockState());
            }, 400);
            PLAN.add(new Step(() -> mc.options.hideGui = true, 200, null, -1));
        }
        for (Brew b : Brew.ALL) {
            if (!part("flasks") && !part(b.id)) continue;
            run(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(20);
                tidy(level);
                sp.setHealth(sp.getMaxHealth());
                for (double[] at : new double[][]{{0, 0}, {-2.2, -0.8}, {2.1, -1.2}, {-0.6, -2.6}, {4.6, -2}}) dummy(level, at[0], at[1], b == Brew.ETHER_TIDE || b == Brew.BOUNCE);
                look(sp, 1.2, 2.6, 8.4, 0, 1, -0.6);
            }, 1500);
            PLAN.add(new Step(() -> {
                mark = -1;
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(2);
                    ThrownFlask f = new ThrownFlask(level, sp);
                    f.setItem(new ItemStack(Reg.FLASKS.get(b).get()));
                    f.setPos(o.getX() - 0.6, o.getY() + 1.9, o.getZ() + 3.4);
                    f.setDeltaMovement(0.12, 0.02, -0.52);
                    level.addFreshEntity(f);
                    mark = level.getServer().overworld().getGameTime();
                });
            }, 100, null, -1));
            for (int t : b == Brew.ETHER_TIDE || b == Brew.UMBRAL ? new int[]{3, 8, 14, 34} : new int[]{3, 7, 9, 14, 24}) PLAN.add(new Step(null, 0, "flask_" + b.id, t));
        }
        run(mc, (sp, level) -> {
            level.getServer().tickRateManager().setTickRate(20);
            tidy(level);
        }, 800);
        if (part("food")) {
            shot(mc, "cakes", 2500, (sp, level) -> {
                for (int i = 0; i < 6; i++) {
                    BlockPos p = o.offset(-4 + i % 3 * 2, 0, -i / 3 * 2);
                    level.setBlockAndUpdate(p.offset(2, 0, 0), Reg.HONEY_CAKE.get().defaultBlockState().setValue(Kitchen.HoneyCake.EATEN, i));
                }
                look(sp, 0, 3.2, 3.6, 0, 0, -0.8);
            });
            shot(mc, "cake_close", 1800, (sp, level) -> look(sp, -1.2, 1.3, 1.3, -2, 0.2, 0));
            shot(mc, "cake_cut", 1800, (sp, level) -> look(sp, 1.1, 1.4, 1.3, 0.2, 0.2, 0));
            PLAN.add(new Step(() -> mc.options.hideGui = false, 200, null, -1));
            int n = 0;
            for (Kitchen.Dish d : Kitchen.Dish.values()) hand(mc, "dish_" + n++, new ItemStack(Reg.DISHES.get(d).get()));
            hand(mc, "dish_elixir", new ItemStack(Reg.ELIXIRS.get(Brew.PHOENIX).get()));
            hand(mc, "dish_flask", new ItemStack(Reg.FLASKS.get(Brew.ETHER_TIDE).get()));
        }
        if (part("drink")) {
            PLAN.add(new Step(() -> mc.options.hideGui = false, 200, null, -1));
            shot(mc, "truesight", 2500, (sp, level) -> {
                tidy(level);
                sp.getInventory().clearContent();
                for (int x = -4; x <= 4; x++) for (int y = 0; y < 4; y++) level.setBlockAndUpdate(o.offset(x, y, 1), Blocks.STONE_BRICKS.defaultBlockState());
                dummy(level, -2, -2, false);
                dummy(level, 1.5, -4, false);
                BrewEffects.drink(sp, Brew.TRUESIGHT);
                look(sp, 0, 1.7, 6, 0, 1.2, 0);
            });
            run(mc, (sp, level) -> {
                tidy(level);
                for (Brew b : Brew.ALL) if (b != Brew.UMBRAL) sp.addEffect(BrewEffects.instance(b));
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(Reg.COZY, 2400, 0, false, false, true));
            }, 1200);
            PLAN.add(new Step(() -> mc.setScreen(new InventoryScreen(mc.player)), 1800, "effects", -1));
            PLAN.add(new Step(() -> mc.setScreen(null), 300, null, -1));
            run(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(20);
                tidy(level);
                sp.removeAllEffects();
                look(sp, 1.2, 2.6, 8.4, 0, 1, -0.6);
            }, 1500);
            PLAN.add(new Step(() -> {
                mark = -1;
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(2);
                    Mob hero = dummy(level, 0, 0, false);
                    dummy(level, 2.4, -1, true);
                    dummy(level, -2, -1.6, true);
                    BrewEffects.drink(hero, Brew.PHOENIX);
                    hero.hurt(level.damageSources().generic(), 5000);
                    mark = level.getServer().overworld().getGameTime();
                });
            }, 100, null, -1));
            for (int t : new int[]{2, 5, 9, 16}) PLAN.add(new Step(null, 0, "phoenix", t));
            run(mc, (sp, level) -> tidy(level), 300);
        }
    }

    private static void hand(Minecraft mc, String name, ItemStack stack) {
        shot(mc, name, 1500, (sp, level) -> {
            tidy(level);
            sp.setItemInHand(InteractionHand.MAIN_HAND, stack);
            look(sp, 0, 1.7, 5, 0, 1.2, -4);
        });
    }

    private static void pot(ServerLevel level, Brew b, int portions) {
        level.setBlockAndUpdate(o.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(o, Reg.CRUCIBLE.get().defaultBlockState());
        if (level.getBlockEntity(o) instanceof CrucibleBlockEntity be) {
            be.init(CrucibleBlockEntity.MAX_WATER, null);
            be.setBrew(b, portions);
        }
    }

    private static Mob dummy(ServerLevel level, double x, double z, boolean free) {
        Mob m = EntityType.HUSK.create(level);
        m.setNoAi(!free);
        m.goalSelector.removeAllGoals(g -> true);
        m.targetSelector.removeAllGoals(g -> true);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
        m.setHealth(400);
        m.moveTo(o.getX() + 0.5 + x, o.getY(), o.getZ() + 0.5 + z, 0, 0);
        m.setSilent(true);
        level.addFreshEntity(m);
        return m;
    }

    private static void tidy(ServerLevel level) {
        level.getEntitiesOfClass(Entity.class, new AABB(o).inflate(20), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-8, 0, -8), o.offset(8, 5, 8))) if (!level.getBlockState(p).isAir()) level.removeBlock(p, false);
    }

    private static void place(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        BlockPos c = new BlockPos(7200, 232, 6400);
        sp.teleportTo(level, c.getX() + 0.5, c.getY() + 3, c.getZ() + 7, 180, 0);
        for (int x = -14; x <= 14; x++) for (int z = -14; z <= 14; z++) {
            level.setBlock(c.offset(x, -2, z), Blocks.DIRT.defaultBlockState(), 2);
            level.setBlock(c.offset(x, -1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        }
        for (int x = -14; x <= 14; x++) for (int y = 0; y < 5; y++) level.setBlock(c.offset(x, y, -9), (y == 4 ? Blocks.OAK_LEAVES : Blocks.STRIPPED_OAK_LOG).defaultBlockState(), 2);
        o = c;
        tidy(level);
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
