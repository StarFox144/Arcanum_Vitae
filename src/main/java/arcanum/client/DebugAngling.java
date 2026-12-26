package arcanum.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import arcanum.ArcanumMod;
import arcanum.angling.Angling;
import arcanum.angling.CatchLog;
import arcanum.angling.FishItem;
import arcanum.angling.FlyingCarpet;
import arcanum.angling.StarHook;
import arcanum.angling.logic.FishMath.Fish;
import arcanum.core.Reg;
import arcanum.decor.ShowBlockEntity;
import arcanum.underside.Underside;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Сцена {@code -PdebugScreen=angling} (п. 4.146), {@code -PdebugArg=} — части через «+»: {@code carpet} — ковёр лежит, раскатывается,
 * летит; {@code rod} — рыбалка по кадрам в пруду; {@code void} — то же в пустоте Изнанки; {@code fish} — все двенадцать рыб вблизи;
 * {@code tank} — аквариумы; {@code win} — книга улова, инвентарь, журнал, гайд.
 */
final class DebugAngling {
    private DebugAngling() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(6800, 200, 5200);
    private static BlockPos deep = new BlockPos(6800, 110, 5200);

    private record Step(Runnable run, long after, String shot, BooleanSupplier ready) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, needFrames, limit;
    private static ArmorStand camera;
    /** Ковёр в кадре держит заданный ход и крен. */
    private static float pace = -1, bank;
    private static float roll = -1;

    private static boolean part(String name) {
        return ARG.isEmpty() || ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugAngling::yard);
            pause(9000);
            if (part("carpet")) carpet(mc);
            if (part("rod")) rod(mc, false);
            if (part("fish")) fish(mc);
            if (part("tank")) tank(mc);
            if (part("win")) windows(mc);
            if (part("void")) rod(mc, true);
        }
        if (mc.level != null && pace >= 0) for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof FlyingCarpet c) {
                c.pace = c.paceO = pace;
                c.bank = c.bankO = bank;
                if (roll >= 0) c.unrolled = c.unrolledO = roll;
            }
        if (t < 100 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (step >= 0 && step < PLAN.size() && PLAN.get(step).ready != null && !PLAN.get(step).ready.getAsBoolean()) {
            if (Util.getMillis() < limit) return;
            ArcanumMod.LOG.info("Arcanum debug: angling step {} timed out", step);
        }
        if (++step >= PLAN.size()) {
            freeze(mc, false);
            mc.setCameraEntity(mc.player);
            DebugShots.finish("angling");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        if (s.shot != null) DebugShots.shotAfter(s.shot, s.after);
        else wait = Util.getMillis() + s.after;
        needFrames = DebugShots.frames + 2;
        limit = Util.getMillis() + 25_000;
    }

    private static void client(Runnable r, long wait) {
        PLAN.add(new Step(r, wait, null, null));
    }

    private static void run(Minecraft mc, BiConsumer<ServerPlayer, ServerLevel> r, long wait) {
        client(() -> server(mc, r), wait);
    }

    private static void pause(long ms) {
        client(() -> {}, ms);
    }

    private static void shot(String name, long after, Runnable r) {
        PLAN.add(new Step(r, after, name, null));
    }

    private static void view(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz) {
        shot(name, 1300, () -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        double cx = O.getX() + 0.5, cz = O.getZ() + 0.5;
        DebugShots.lookFrom(sp, cx + x, O.getY() + y, cz + z, cx + tx, O.getY() + ty, cz + tz);
    }

    private static void freeze(Minecraft mc, boolean on) {
        if (mc.level != null) mc.level.tickRateManager().setFrozen(on);
        server(mc, (sp, level) -> level.getServer().tickRateManager().setFrozen(on));
    }

    /** Окно в фоне рисует кадр раз в секунду с лишним: борьбу снимаем замедленной, иначе сервер убегает вперёд. */
    private static void rate(Minecraft mc, float perSecond) {
        if (mc.level != null) mc.level.tickRateManager().setTickRate(perSecond);
        server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(perSecond));
    }

    // ---------- площадка ----------

    private static void yard(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        from.getServer().tickRateManager().setFrozen(false);
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        if (sp.serverLevel() != level) sp.teleportTo(level, O.getX(), O.getY() + 4, O.getZ() + 4, 180, 0);
        level.getEntitiesOfClass(Entity.class, new AABB(O).inflate(40), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        // пруд к северу, лужайка к югу
        for (int x = -12; x <= 12; x++) for (int z = -16; z <= 12; z++) {
            for (int y = 8; y >= 0; y--) put(level, x, y, z, Blocks.AIR.defaultBlockState());
            boolean pond = z <= -2 && Math.hypot(x / 9.0, (z + 9) / 7.0) < 1;
            put(level, x, -4, z, Blocks.SAND.defaultBlockState());
            for (int y = -3; y <= -1; y++) put(level, x, y, z, (pond ? Blocks.WATER : y == -1 ? Blocks.GRASS_BLOCK : Blocks.DIRT).defaultBlockState());
        }
        look(sp, 0, 2.6, 5, 0, 0.4, 0);
    }

    private static void put(ServerLevel level, int x, int y, int z, BlockState s) {
        if (!level.getBlockState(O.offset(x, y, z)).equals(s)) level.setBlock(O.offset(x, y, z), s, 2);
    }

    private static void sweep(ServerLevel level) {
        for (var l : level.getServer().getAllLevels()) l.getEntitiesOfClass(Entity.class, new AABB(O).inflate(40), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
    }

    // ---------- ковёр ----------

    private static FlyingCarpet lay(ServerLevel level, double x, double y, double z, float yaw, DyeColor c) {
        FlyingCarpet f = Reg.FLYING_CARPET.get().create(level);
        f.moveTo(O.getX() + 0.5 + x, O.getY() + y, O.getZ() + 0.5 + z, yaw, 0);
        f.color(c);
        level.addFreshEntity(f);
        return f;
    }

    private static void carpet(Minecraft mc) {
        run(mc, (sp, level) -> {
            lay(level, 0, 0.1, 0, 0, DyeColor.BLUE);
            lay(level, -3, 0.1, 0.4, 25, DyeColor.RED);
            lay(level, 3, 0.1, 0.4, -25, DyeColor.GREEN);
        }, 1500);
        view(mc, "carpet_lying", 0, 2.4, 4.0, 0, 0, 0.2);
        view(mc, "carpet_close", 1.3, 1.1, 1.9, 0, 0.1, 0.3);
        view(mc, "carpet_edge", 1.6, 0.35, 0.9, 0, 0.12, 0);
        for (int i = 0; i < 3; i++) {
            float k = 0.15f + 0.3f * i;
            shot("carpet_unroll_" + i, 1200, () -> {
                pace = bank = 0;
                roll = k;
                server(mc, (sp, level) -> look(sp, 1.8, 1.5, 2.2, 0, 0.1, 0));
            });
        }
        run(mc, (sp, level) -> {
            sweep(level);
            FlyingCarpet c = lay(level, 0, 2.2, 0, 0, DyeColor.BLUE);
            look(sp, 0, 2.4, 0, 0, 2.4, 5);
            sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            sp.startRiding(c, true);
        }, 1800);
        String[] names = {"back", "front", "side", "bank", "under", "night"};
        double[][] cam = {{160, 4.2, 1.6}, {20, 4.0, 0.9}, {90, 4.0, 0.7}, {150, 4.4, 1.5}, {40, 3.6, -1.5}, {150, 4.6, 1.3}};
        for (int i = 0; i < names.length; i++) {
            int n = i;
            shot("fly_" + names[i], 2200, () -> {
                roll = -1;
                pace = n == 4 ? 0.3f : 0.85f;
                bank = n == 3 ? 20 : 0;
                if (n == 5) server(mc, (sp, level) -> level.setDayTime(15000));
                watch(mc, (float) cam[n][0], cam[n][1], cam[n][2]);
            });
        }
        shot("fly_eyes", 1800, () -> {
            server(mc, (sp, level) -> level.setDayTime(5000));
            mc.setCameraEntity(mc.player);
            mc.player.setXRot(38);
        });
        run(mc, (sp, level) -> {
            sp.stopRiding();
            sweep(level);
        }, 600);
        client(() -> pace = -1, 100);
    }

    /** Камера вокруг игрока: угол от его взгляда, расстояние, насколько выше. */
    private static void watch(Minecraft mc, float around, double dist, double up) {
        if (mc.player == null || mc.level == null) return;
        if (camera == null || camera.level() != mc.level) camera = new ArmorStand(EntityType.ARMOR_STAND, mc.level);
        Entity v = mc.player.getVehicle() != null ? mc.player.getVehicle() : mc.player;
        double a = Math.toRadians(v.getYRot() + around);
        Vec3 at = v.position().add(0, 0.6, 0), from = at.add(-Math.sin(a) * dist, up, Math.cos(a) * dist), d = at.subtract(from);
        float yaw = (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f, pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        camera.moveTo(from.x, from.y - camera.getEyeHeight(), from.z, yaw, pitch);
        camera.setYHeadRot(yaw);
        camera.yHeadRotO = camera.yRotO = yaw;
        camera.xRotO = pitch;
        mc.setCameraEntity(camera);
    }

    // ---------- рыбалка ----------

    /** Дождаться нужного такта у поплавка, заморозить мир и снять. */
    private static void when(Minecraft mc, String name, Predicate<StarHook> at, Runnable before) {
        client(() -> {
            freeze(mc, false);
            before.run();
        }, 50);
        PLAN.add(new Step(() -> {}, 0, null, () -> {
            StarHook h = mc.player == null ? null : StarHook.of(mc.player);
            if (h == null || !at.test(h)) return false;
            freeze(mc, true);
            return true;
        }));
        shot(name, 1300, () -> {});
    }

    private static void rod(Minecraft mc, boolean dry) {
        String pre = dry ? "void_" : "rod_";
        run(mc, (sp, from) -> {
            sweep(from);
            ServerLevel level = dry ? from.getServer().getLevel(Underside.LEVEL) : from.getServer().overworld();
            if (level == null) return;
            if (dry) {
                deep = brink(level);
                for (int x = -3; x <= 3; x++) for (int z = 0; z <= 4; z++) level.setBlock(deep.offset(x, -1, z), Reg.UNDERSIDE_MOSS.get().defaultBlockState(), 2);
                sp.teleportTo(level, deep.getX() + 0.5, deep.getY(), deep.getZ() + 0.8, 180, 24);
            } else sp.teleportTo(level, O.getX() + 0.5, O.getY(), O.getZ() - 1.2, 180, 24);
            sp.getAbilities().flying = false;
            sp.onUpdateAbilities();
            sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.SILVER_ROD.get()));
        }, dry ? 14000 : 2500);
        shot(pre + "held", 1200, () -> mc.options.hideGui = false);
        client(() -> server(mc, (sp, level) -> Reg.SILVER_ROD.get().use(level, sp, InteractionHand.MAIN_HAND)), 100);
        if (!dry) when(mc, pre + "cast", h -> h.state() == StarHook.FLY && h.age >= 4 || h.state() == StarHook.FLOAT, () -> {});
        when(mc, pre + "float", h -> h.state() == StarHook.FLOAT && h.age > 24, () -> {});
        Fish f = dry ? Fish.VOID_STURGEON : Fish.STORM_EEL, g = dry ? Fish.VEILTAIL : Fish.HONEY_CARP;
        client(() -> rate(mc, 4), 1500);
        when(mc, pre + "bite", h -> h.state() == StarHook.BITE && h.age >= 6, () -> bite(mc, g));
        when(mc, pre + "calm", h -> h.state() == StarHook.FIGHT && h.age > 6 && h.temper() == 0, () -> fight(mc, 0.1f, 0.4f, true));
        when(mc, pre + "leap", h -> h.state() == StarHook.FIGHT && h.wild >= 7, () -> fight(mc, 0.55f, 0.6f, false));
        when(mc, pre + "tight", h -> h.state() == StarHook.FIGHT && h.tension() > 0.7f, () -> fight(mc, 0.98f, 0.75f, false));
        for (int i = 0; i < 2; i++) {
            float around = i == 0 ? 140 : 75;
            shot(pre + (i == 0 ? "behind" : "beside"), 1600, () -> {
                mc.options.hideGui = true;
                watch(mc, around, 5, i(around));
            });
        }
        client(() -> {
            mc.setCameraEntity(mc.player);
            mc.options.hideGui = false;
        }, 100);
        when(mc, pre + "land_a", h -> h.state() == StarHook.LAND && h.age >= 5, () -> fight(mc, 0.2f, 1.2f, false));
        if (!dry) when(mc, pre + "land_b", h -> h.state() == StarHook.LAND && h.age >= 11, () -> {});
        client(() -> freeze(mc, false), 5000);
        client(() -> rate(mc, 20), 1500);
        client(() -> server(mc, (sp, level) -> Reg.SILVER_ROD.get().use(level, sp, InteractionHand.MAIN_HAND)), 3500);
        client(() -> rate(mc, 4), 1500);
        when(mc, pre + "big", h -> h.state() == StarHook.FIGHT && h.wild >= 6, () -> {
            bite(mc, f);
            server(mc, (sp, level) -> {
                StarHook h = StarHook.of(sp);
                if (h != null) h.strike();
            });
        });
        shot(pre + "big_beside", 1600, () -> {
            mc.options.hideGui = true;
            watch(mc, 60, 6, 1.4);
        });
        client(() -> {
            mc.setCameraEntity(mc.player);
            freeze(mc, false);
            rate(mc, 20);
        }, 300);
        run(mc, (sp, level) -> sweep(level), 300);
    }

    /** Место, где к северу на три чанка одна пустота. */
    private static BlockPos brink(ServerLevel level) {
        int cx = O.getX() >> 4, cz = O.getZ() >> 4;
        for (int r = 0; r < 9; r++) for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) {
            if (Math.max(Math.abs(x), Math.abs(z)) != r) continue;
            boolean empty = true;
            for (int k = 0; k < 3 && empty; k++) for (int i = 0; i < 16 && empty; i += 5) for (int j = 0; j < 16 && empty; j += 5)
                empty = level.getChunk(cx + x, cz + z - k).getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, i, j) <= level.getMinBuildHeight();
            if (empty) return new BlockPos(((cx + x) << 4) + 8, 110, ((cz + z) << 4) + 10);
        }
        ArcanumMod.LOG.info("Arcanum debug: no empty void nearby");
        return deep;
    }

    private static double i(float around) {
        return around > 100 ? 1.8 : 1.0;
    }

    private static void bite(Minecraft mc, Fish f) {
        server(mc, (sp, level) -> {
            StarHook h = StarHook.of(sp);
            if (h != null) h.force(new Angling.Bite(f, (f.min + f.max) / 2, ItemStack.EMPTY));
        });
    }

    private static void fight(Minecraft mc, float tension, float progress, boolean first) {
        server(mc, (sp, level) -> {
            StarHook h = StarHook.of(sp);
            if (h == null) return;
            if (first) h.strike();
            if (h.fight() == null) return;
            h.fight().tension = tension;
            h.fight().progress = progress;
        });
    }

    // ---------- рыбы вблизи ----------

    private static void fish(Minecraft mc) {
        run(mc, (sp, level) -> {
            sweep(level);
            for (int i = 0; i < 12; i++) {
                int x = (i % 4) * 2 - 3, y = 2 - i / 4;
                put(level, x, y, 2, Reg.AQUARIUM.get().defaultBlockState());
                Fish f = Fish.values()[i];
                if (level.getBlockEntity(O.offset(x, y, 2)) instanceof ShowBlockEntity be) be.swap(1, sp, FishItem.of(f, f.max));
            }
        }, 1500);
        for (int r = 0; r < 3; r++) {
            double y = 2.45 - r;
            view(mc, "fish_" + r, 0, y, 5.9, 0, y, 2);
        }
        for (int i = 0; i < 12; i += 3) view(mc, "fish_close_" + i, (i % 4) * 2 - 3 + 0.4, 2.7 - i / 4, 3.7, (i % 4) * 2 - 3, 2.45 - i / 4, 2);
        run(mc, (sp, level) -> yard(sp, level), 1200);
    }

    // ---------- аквариумы ----------

    private static void tank(Minecraft mc) {
        run(mc, (sp, level) -> {
            sweep(level);
            for (int[] p : new int[][]{{-4, 0}, {-1, 0}, {0, 0}, {1, 0}, {3, 0}, {4, 0}, {3, 1}, {4, 1}, {3, 2}, {4, 2}}) {
                BlockPos at = O.offset(p[0], 0, p[1]);
                level.setBlock(at, Reg.AQUARIUM.get().defaultBlockState(), 3);
                level.getBlockState(at).updateNeighbourShapes(level, at, 3);
                BlockState s = Reg.AQUARIUM.get().defaultBlockState();
                for (Direction d : Direction.Plane.HORIZONTAL) s = s.setValue(arcanum.angling.AquariumBlock.JOINED.get(d), level.getBlockState(at.relative(d)).is(Reg.AQUARIUM.get()));
                level.setBlock(at, s, 3);
                if (level.getBlockEntity(at) instanceof ShowBlockEntity be)
                    for (int i = 0; i < 3; i++) if (i < 2 || p[0] < 2) {
                        Fish f = Fish.values()[Math.floorMod(p[0] * 5 + p[1] * 3 + i * 4 + 2, 12)];
                        be.swap(i, sp, FishItem.of(f, (f.min + f.max) / 2));
                    }
            }
        }, 1800);
        view(mc, "tank_all", 0, 2.4, 5.6, 0, 0.3, 0.4);
        view(mc, "tank_one", -3.4, 1.0, 1.9, -4, 0.45, 0);
        view(mc, "tank_row", 0.4, 1.0, 2.1, 0, 0.45, 0);
        view(mc, "tank_top", 3.5, 2.4, 3.2, 3.5, 0.3, 1);
        view(mc, "tank_corner", 1.7, 0.9, 3.4, 3.5, 0.45, 1.2);
        shot("tank_night", 2500, () -> server(mc, (sp, level) -> {
            level.setDayTime(15000);
            look(sp, 0.4, 1.0, 2.1, 0, 0.45, 0);
        }));
        run(mc, DebugAngling::yard, 1500);
    }

    // ---------- окна ----------

    private static void windows(Minecraft mc) {
        client(() -> {
            mc.options.hideGui = false;
            server(mc, (sp, level) -> {
                sp.getInventory().clearContent();
                int i = 0;
                for (Fish f : Fish.values()) sp.getInventory().setItem(i++, FishItem.of(f, i % 3 == 0 ? f.max : f.min));
                ItemStack red = new ItemStack(Reg.FLYING_CARPET_ITEM.get());
                red.set(DataComponents.BASE_COLOR, DyeColor.RED);
                for (ItemStack s : List.of(new ItemStack(Reg.FLYING_CARPET_ITEM.get()), red, new ItemStack(Reg.SILVER_ROD.get()), new ItemStack(Reg.AQUARIUM.get()), new ItemStack(Reg.DISHES.get(arcanum.brew.Kitchen.Dish.FRIED).get()),
                        new ItemStack(Reg.DISHES.get(arcanum.brew.Kitchen.Dish.CHOWDER).get()), new ItemStack(Items.FISHING_ROD), new ItemStack(Items.SALMON))) sp.getInventory().setItem(i++, s);
            });
        }, 900);
        shot("inventory", 1500, () -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
        shot("hand_fish", 1200, () -> {
            mc.setScreen(null);
            mc.player.getInventory().selected = 0;
        });
        Map<String, CatchLog.Entry> some = new HashMap<>();
        for (Fish f : Fish.values()) if (f.ordinal() % 5 != 3) some.put(f.id, new CatchLog.Entry(1 + f.ordinal() * 3, f.ordinal() % 4 == 0 ? f.max : (f.min + f.max) / 2));
        shot("book", 1500, () -> CatchBookScreen.open(new CatchLog(some)));
        shot("book_empty", 1500, () -> CatchBookScreen.open(CatchLog.EMPTY));
        shot("journal", 2200, () -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("basics"), null)));
        shot("journal_carpet", 2200, () -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("basics"), ArcanumMod.rl("basics/flying_carpet"))));
        shot("journal_angling", 2200, () -> mc.setScreen(JournalScreen.demo(ArcanumMod.rl("basics"), ArcanumMod.rl("basics/angling"))));
        for (int i = 0; i < 2; i++) {
            int k = i;
            shot("guide_" + (i + 1), 2000, () -> {
                mc.setScreen(new GuideScreen());
                if (mc.screen instanceof GuideScreen gs) gs.show(gs.spreadOf("angling") + k);
            });
        }
        client(() -> {
            mc.setScreen(null);
            mc.options.hideGui = true;
        }, 300);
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
