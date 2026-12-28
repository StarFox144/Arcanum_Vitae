package arcanum.client;

import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import arcanum.ArcanumMod;
import arcanum.abyss.Abyss;
import arcanum.abyss.Descent;
import arcanum.accessory.Accessories;
import arcanum.angling.FlyingCarpet;
import arcanum.angling.StarHook;
import arcanum.boss.HiveQueen;
import arcanum.core.Reg;

import arcanum.mob.WanderingArcanist;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.Casting;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.staff.StaffParts.Sigil;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;

/**
 * Игра вдвоём (п. 4.148): {@code gradlew runClient runGuest -PquickPlay=<мир> -PdebugScreen=duo}. Хозяин открывает мир только для этого
 * же компьютера (127.0.0.1), гость — второй настоящий клиент — заходит к нему. Сценой управляет хозяин: гостю он шлёт строки
 * «[duo] …», гость по ним щёлкает, снимает и докладывает, что видит сам. {@code -PdebugArg=} — части через «+»:
 * {@code look, cast, carpet, fish, table, trade, boss, abyss, leave}.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
final class DebugDuo {
    private DebugDuo() {}

    private static final int PORT = 25599;
    private static final String CALL = "[duo] ";
    private static final boolean GUEST = System.getProperty("arcanum.debugScreen", "").equals("duo_guest");
    private static final String ARG = System.getProperty("arcanum.debugArg", "");
    private static final BlockPos O = new BlockPos(7600, 200, 5200);

    private interface Both {
        void run(ServerPlayer host, ServerPlayer guest, ServerLevel level);
    }

    private record Step(String name, Runnable run, long after, BooleanSupplier ready) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1;
    private static long wait, limit;
    private static volatile boolean flag;
    private static volatile int sent;
    /** Игра хозяина живёт в run/, гостя — в run/guest/. */
    private static final Path ACK = Path.of(GUEST ? "duo_ack.txt" : "guest/duo_ack.txt");

    private static boolean part(String name) {
        return ARG.isEmpty() || ("+" + ARG + "+").contains("+" + name + "+");
    }

    private static void log(String text, Object... args) {
        ArcanumMod.LOG.info("Arcanum debug: duo " + text, args);
    }

    // ---------- хозяин ----------

    static void tick(Minecraft mc, int t) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) return;
        if (t == 0) {
            mc.options.hideGui = false;
            server.execute(() -> {
                try {
                    Files.deleteIfExists(ACK);
                    server.setUsesAuthentication(false); // гость без учётной записи; наружу порт не смотрит
                    server.getConnection().startTcpServerListener(InetAddress.getByName("127.0.0.1"), PORT);
                    log("open on {}", PORT);
                } catch (java.io.IOException e) {
                    ArcanumMod.LOG.error("Arcanum debug: duo cannot open", e);
                }
                yard(server);
            });
            until("guest here", () -> server.getPlayerList().getPlayerCount() > 1, 480_000);
            both("hello", 0, (h, g, l) -> tell(g, "hello"));
            until("host here", () -> !(mc.screen instanceof ReceivingLevelScreen), 60_000);
            both("dress", 3000, (h, g, l) -> {
                dress(h, true);
                dress(g, false);
                stand(h, 0, 0, 0, 0, 1.4, 4);
                stand(g, 0, 0, 4, 0, 1.4, 0);
            });
            if (part("look")) look();
            if (part("cast")) cast();
            if (part("carpet")) carpet(mc);
            if (part("fish")) fish(mc);
            if (part("table")) table(mc);
            if (part("trade")) trade(mc);
            if (part("boss")) boss(mc);
            if (part("abyss")) abyss(mc);
            if (part("leave")) leave(mc);
            both("end", 1500, (h, g, l) -> tell(g, "end"));
        }
        if (step >= 0 && step < PLAN.size()) {
            Step s = PLAN.get(step);
            if (Util.getMillis() < wait || DebugShots.pending()) return;
            if (s.ready != null && !s.ready.getAsBoolean()) {
                if (Util.getMillis() < limit) return;
                log("step «{}» timed out", s.name);
            }
        }
        if (++step >= PLAN.size()) {
            DebugShots.finish("duo");
            return;
        }
        Step s = PLAN.get(step);
        s.run.run();
        wait = Util.getMillis() + s.after;
        limit = wait + (s.ready == null ? 0 : 60_000);
    }

    private static void host(String name, long after, Runnable r) {
        PLAN.add(new Step(name, r, after, null));
    }

    private static void until(String name, BooleanSupplier ready, long max) {
        PLAN.add(new Step(name, () -> {}, 0, new BooleanSupplier() {
            long end;

            @Override
            public boolean getAsBoolean() {
                if (end == 0) end = Util.getMillis() + max;
                limit = end;
                return ready.getAsBoolean();
            }
        }));
    }

    private static void both(String name, long after, Both r) {
        PLAN.add(new Step(name, () -> {
            flag = false;
            MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
            server.execute(() -> {
                ServerPlayer h = hostOf(server), g = guestOf(server);
                try {
                    if (h != null && g != null) r.run(h, g, h.serverLevel());
                    else log("«{}»: host {} guest {}", name, h != null, g != null);
                } catch (RuntimeException e) {
                    ArcanumMod.LOG.error("Arcanum debug: duo step «{}» failed", name, e);
                }
                flag = true;
            });
        }, after, () -> flag && acked()));
    }

    /** Гость сделал всё, что ему сказано (снимок сохранён, мир догружен): он пишет номер последней строки в файл рядом. */
    private static boolean acked() {
        try {
            return sent == 0 || Files.exists(ACK) && Integer.parseInt(Files.readString(ACK).trim()) >= sent;
        } catch (java.io.IOException | NumberFormatException e) {
            return false;
        }
    }

    private static ServerPlayer hostOf(MinecraftServer s) {
        for (ServerPlayer p : s.getPlayerList().getPlayers()) if (s.isSingleplayerOwner(p.getGameProfile())) return p;
        return null;
    }

    private static ServerPlayer guestOf(MinecraftServer s) {
        for (ServerPlayer p : s.getPlayerList().getPlayers()) if (!s.isSingleplayerOwner(p.getGameProfile())) return p;
        return null;
    }

    private static void tell(ServerPlayer g, String text) {
        g.sendSystemMessage(Component.literal(CALL + ++sent + " " + text));
    }

    /** Снимки у обоих сразу. */
    private static void shots(String name, long ms) {
        both("shot " + name, 900, (h, g, l) -> tell(g, "shot " + name + "_guest " + ms));
        host("shot " + name, 600, () -> DebugShots.shotAfter(name + "_host", 0));
    }

    private static void yard(MinecraftServer server) {
        ServerLevel level = server.overworld();
        server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        server.setPvpAllowed(true);
        server.tickRateManager().setTickRate(20f);
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.setWeatherParameters(1200000, 0, false, false);
        level.setDefaultSpawnPos(O.offset(0, 0, 2), 0);
        level.getEntitiesOfClass(Entity.class, new AABB(O).inflate(40), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (int x = -14; x <= 14; x++) for (int z = -20; z <= 14; z++) {
            for (int y = 9; y >= 0; y--) if (!level.getBlockState(O.offset(x, y, z)).isAir()) level.setBlock(O.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            boolean pond = z <= -6 && Math.hypot(x / 10.0, (z + 13) / 7.0) < 1;
            level.setBlock(O.offset(x, -4, z), Blocks.SANDSTONE.defaultBlockState(), 2);
            for (int y = -3; y <= -1; y++) level.setBlock(O.offset(x, y, z), (pond ? Blocks.WATER : y == -1 ? Blocks.GRASS_BLOCK : Blocks.DIRT).defaultBlockState(), 2);
        }
        ServerPlayer h = hostOf(server);
        if (h != null) stand(h, 0, 0, 0, 0, 1.4, 4);
    }

    private static Vec3 at(double x, double y, double z) {
        return new Vec3(O.getX() + 0.5 + x, O.getY() + y, O.getZ() + 0.5 + z);
    }

    private static void stand(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        ServerLevel level = p.server.overworld();
        p.stopRiding();
        if (!p.isAlive()) return;
        p.setGameMode(GameType.SURVIVAL);
        Vec3 v = at(x, y, z), d = at(tx, ty, tz).subtract(v.add(0, p.getEyeHeight(), 0));
        p.teleportTo(level, v.x, v.y, v.z, (float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
        p.fallDistance = 0;
    }

    private static ItemStack staff(Sigil... sigils) {
        ItemStack s = StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.STARSILVER, "arcanum:ordo", 250f);
        StaffData d = StaffItem.data(s).withSlots(StaffData.MAX_SLOTS);
        for (Sigil i : sigils) d = d.withSigil(i);
        StaffItem.setData(s, d.withActive(0).withEther(d.capacity()));
        return s;
    }

    private static ItemStack item(String id) {
        return new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ArcanumMod.rl(id)));
    }

    private static void dress(ServerPlayer p, boolean host) {
        p.getInventory().clearContent();
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        String set = host ? "ether_steel" : "starsilver";
        p.setItemSlot(EquipmentSlot.HEAD, item(set + "_helmet"));
        p.setItemSlot(EquipmentSlot.CHEST, item(set + "_chestplate"));
        p.setItemSlot(EquipmentSlot.LEGS, item(set + "_leggings"));
        p.setItemSlot(EquipmentSlot.FEET, item(set + "_boots"));
        p.setItemInHand(InteractionHand.MAIN_HAND, host ? staff(Sigil.VORTEX) : item("ether_steel_sword"));
        p.getFoodData().setFoodLevel(20);
    }

    // ---------- части ----------

    private static void look() {
        shots("look", 400);
        both("report", 800, (h, g, l) -> tell(g, "report"));
    }

    /** Печати хозяина глазами гостя; потом — удары по другу при запрете PvP. */
    private static void cast() {
        both("place", 1500, (h, g, l) -> {
            stand(h, 0, 0, 0, 0, 1, 8);
            stand(g, 5, 0, 3, 0, 1, 5);
            for (int i = -1; i <= 1; i++) {
                Mob m = EntityType.HUSK.create(l);
                m.moveTo(at(i * 2, 0, 8));
                m.setNoAi(true);
                m.setPersistenceRequired();
                m.setInvulnerable(true);
                l.addFreshEntity(m);
            }
        });
        for (Sigil s : new Sigil[]{Sigil.VORTEX, Sigil.CHAIN_LIGHTNING, Sigil.QUAKE, Sigil.METEOR}) {
            both("cast " + s.id, 250, (h, g, l) -> {
                if (s == Sigil.METEOR) stand(h, 0, 0, 0, 0, 0, 8);
                h.setItemInHand(InteractionHand.MAIN_HAND, staff(s));
                h.swing(InteractionHand.MAIN_HAND, true);
                log("cast {} → {}", s.id, Casting.cast(h, h.getMainHandItem()));
                tell(g, "shot cast_" + s.id + "_guest " + (s == Sigil.METEOR ? 1500 : 350));
            });
            host("wait", 3500, () -> {});
        }
        both("fire at friend", 1200, (h, g, l) -> {
            l.getEntitiesOfClass(Mob.class, new AABB(O).inflate(20)).forEach(Entity::discard);
            stand(h, 0, 0, 0, 0, 1.0, 5);
            stand(g, 0, 0, 5, 0, 1.4, 0);
            g.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        });
        for (boolean pvp : new boolean[]{false, true}) for (Sigil s : new Sigil[]{Sigil.SPARK, Sigil.FROST_LANCE, Sigil.DRAIN, Sigil.GUST, Sigil.STASIS}) {
            both("pvp " + pvp + " " + s.id, 1200, (h, g, l) -> {
                l.getServer().setPvpAllowed(pvp);
                stand(h, 0, 0, 0, 0, 1.0, 5);
                stand(g, 0, 0, 5, 0, 1.4, 0);
                g.setHealth(g.getMaxHealth());
                g.removeAllEffects();
                g.clearFire();
                h.setItemInHand(InteractionHand.MAIN_HAND, staff(s));
                Casting.cast(h, h.getMainHandItem());
            });
            both("result", 300, (h, g, l) -> log("pvp {} {}: friend hp {} fire {} effects {} moved {}", pvp, s.id, g.getHealth(), g.getRemainingFireTicks(),
                    g.getActiveEffects().stream().map(e -> e.getEffect().getRegisteredName()).toList(), String.format("%.2f", g.position().distanceTo(at(0, 0, 5)))));
        }
    }

    /** Ковёр на двоих: гость садится щелчком, хозяин ведёт. */
    private static void carpet(Minecraft mc) {
        both("carpet", 1800, (h, g, l) -> {
            l.getServer().setPvpAllowed(true);
            FlyingCarpet c = Reg.FLYING_CARPET.get().create(l);
            c.moveTo(at(0, 0.3, 0).x, at(0, 0.3, 0).y, at(0, 0.3, 0).z, 0, 0);
            c.color(DyeColor.BLUE);
            l.addFreshEntity(c);
            stand(g, 2.4, 0, 0, 0, 0.35, 0);
            stand(h, -2.4, 0, 0, 0, 0.35, 0);
            h.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            g.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.startRiding(c, true);
        });
        both("guest sits", 1800, (h, g, l) -> tell(g, "click use"));
        both("who rides", 300, (h, g, l) -> {
            log("carpet riders {} guest rides {}", h.getVehicle() == null ? -1 : h.getVehicle().getPassengers().size(), g.getVehicle() != null);
            if (g.getVehicle() == null && h.getVehicle() != null) g.startRiding(h.getVehicle(), true);
            tell(g, "look 180");
            tell(g, "camera back");
            tell(g, "track on");
        });
        host("fly", 3500, () -> {
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            mc.player.setXRot(-12);
            mc.options.keyUp.setDown(true);
        });
        shots("carpet_fly", 0);
        host("turn", 2500, () -> mc.player.setYRot(mc.player.getYRot() + 70));
        shots("carpet_turn", 0);
        both("track", 700, (h, g, l) -> {
            log("carpet at {} host {} guest {}", h.getVehicle() == null ? null : h.getVehicle().position(), h.position(), g.position());
            tell(g, "track off");
        });
        host("stop", 1200, () -> mc.options.keyUp.setDown(false));
        both("host leaves", 1500, (h, g, l) -> {
            Entity c = h.getVehicle();
            h.stopRiding();
            stand(h, 0, 0, 4, 0, 1.4, 0);
            log("host left: pilot now {}", c == null ? null : c.getControllingPassenger() == g ? "guest" : c.getControllingPassenger());
            tell(g, "hold forward");
            tell(g, "track on");
        });
        both("guest flies", 3500, (h, g, l) -> log("guest pilots from {}", g.position()));
        both("guest flown", 800, (h, g, l) -> {
            log("guest piloted to {}", g.position());
            tell(g, "release forward");
            tell(g, "track off");
            tell(g, "camera first");
            if (g.getVehicle() != null) g.getVehicle().discard();
            stand(g, 0, 0, 4, 0, 1.4, 0);
        });
        host("camera", 500, () -> mc.options.setCameraType(CameraType.FIRST_PERSON));
    }

    /** Две удочки в одном пруду. */
    private static void fish(Minecraft mc) {
        both("rods", 1500, (h, g, l) -> {
            stand(h, -2, 0, -4, -3, -1, -12);
            stand(g, 2, 0, -4, 3, -1, -12);
            h.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.SILVER_ROD.get()));
            g.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.SILVER_ROD.get()));
        });
        both("guest casts", 0, (h, g, l) -> tell(g, "click use"));
        host("host casts", 3500, () -> KeyMapping.click(mc.options.keyUse.getKey()));
        both("hooks", 300, (h, g, l) -> {
            StarHook a = StarHook.of(h), b = StarHook.of(g);
            log("hooks host {} guest {} different {}", a == null ? null : a.position(), b == null ? null : b.position(), a != b);
            tell(g, "report");
        });
        shots("fish", 0);
        both("pull", 1500, (h, g, l) -> {
            if (StarHook.of(h) != null) StarHook.of(h).retrieve();
            log("host pulled out: guest hook still {}", StarHook.of(g) != null);
        });
        both("pull too", 800, (h, g, l) -> {
            if (StarHook.of(g) != null) StarHook.of(g).retrieve();
        });
    }

    /** Один рунический верстак на двоих. */
    private static void table(Minecraft mc) {
        BlockPos at = O.offset(0, 0, 3);
        both("table", 1500, (h, g, l) -> {
            l.setBlockAndUpdate(at, Reg.RUNIC_WORKBENCH.get().defaultBlockState());
            stand(h, 0, 0, 0.8, 0, 0.6, 3);
            stand(g, 0, 0, 5.2, 0, 0.6, 3);
            h.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            g.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            h.getInventory().add(new ItemStack(net.minecraft.world.item.Items.AMETHYST_SHARD, 8));
        });
        both("guest opens", 900, (h, g, l) -> tell(g, "click use"));
        host("host opens", 1500, () -> KeyMapping.click(mc.options.keyUse.getKey()));
        both("host puts", 1500, (h, g, l) -> {
            log("menus host {} guest {}", h.containerMenu.getClass().getSimpleName(), g.containerMenu.getClass().getSimpleName());
            if (h.containerMenu != h.inventoryMenu) h.containerMenu.getSlot(4).set(new ItemStack(net.minecraft.world.item.Items.AMETHYST_SHARD, 3));
        });
        both("guest sees", 800, (h, g, l) -> {
            log("server slot 4 for guest: {}", g.containerMenu.slots.size() > 4 ? g.containerMenu.getSlot(4).getItem() : null);
            tell(g, "report");
        });
        shots("table", 0);
        both("close", 700, (h, g, l) -> {
            h.closeContainer();
            g.closeContainer();
            l.destroyBlock(at, false);
        });
    }

    /** Арканист говорит с одним, другому — «занят»; потом наоборот. */
    private static void trade(Minecraft mc) {
        both("arcanist", 2000, (h, g, l) -> {
            WanderingArcanist a = Reg.WANDERING_ARCANIST.get().create(l);
            a.moveTo(at(0, 0, 2));
            a.setNoAi(true);
            l.addFreshEntity(a);
            stand(h, 0, 0, 0, 0, 1.2, 2);
            stand(g, 0, 0, 4, 0, 1.2, 2);
        });
        host("host talks", 1500, () -> KeyMapping.click(mc.options.keyUse.getKey()));
        both("guest talks", 1500, (h, g, l) -> tell(g, "click use"));
        shots("trade_busy", 0);
        both("who", 300, (h, g, l) -> {
            for (var a : l.getEntitiesOfClass(WanderingArcanist.class, new AABB(O).inflate(20))) log("arcanist talks with host {} guest {}", a.talkingWith(h), a.talkingWith(g));
            tell(g, "report");
        });
        host("host closes", 1200, () -> {
            if (mc.screen != null) mc.screen.onClose();
        });
        both("guest again", 1500, (h, g, l) -> tell(g, "click use"));
        shots("trade_guest", 0);
        both("bye", 700, (h, g, l) -> {
            for (var a : l.getEntitiesOfClass(WanderingArcanist.class, new AABB(O).inflate(20))) {
                log("arcanist talks with host {} guest {}", a.talkingWith(h), a.talkingWith(g));
                a.discard();
            }
            tell(g, "close");
        });
    }

    /** Королева Улья против двоих: здоровье, выбор цели, гибель и возвращение одного, награда обоим. */
    private static void boss(Minecraft mc) {
        BlockPos[] hive = {null};
        both("hive", 9000, (h, g, l) -> {
            hive[0] = DebugHive.raise(l, new BlockPos(6480, 232, 6400)).below();
            Vec3 c = Vec3.atBottomCenterOf(hive[0].above());
            l.getEntitiesOfClass(Mob.class, new AABB(hive[0]).inflate(48)).forEach(Entity::discard);
            for (ServerPlayer p : List.of(h, g)) {
                dress(p, p == h);
                p.setItemInHand(InteractionHand.MAIN_HAND, item("ether_steel_sword"));
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20 * 600, 3, true, false));
                p.teleportTo(l, c.x + (p == h ? -6 : 6), c.y, c.z + 5, p == h ? -130 : 130, 0);
                PlayerKnowledge k = PlayerKnowledge.of(p);
                log("{} theory before {}", p.getGameProfile().getName(), k.theory(arcanum.research.Scanning.BASICS));
            }
        });
        both("bell", 12000, (h, g, l) -> {
            h.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.HONEY_BELL_ITEM.get()));
            var r = h.gameMode.useItemOn(h, l, h.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(hive[0]), Direction.UP, hive[0], false));
            log("bell {}", r);
            h.setItemInHand(InteractionHand.MAIN_HAND, item("ether_steel_sword"));
        });
        shots("boss_start", 0);
        both("health", 300, (h, g, l) -> queen(l, hive[0], q -> log("queen max health {} for two", q.getMaxHealth())));
        for (int i = 0; i < 6; i++) {
            int n = i;
            both("fight", 2500, (h, g, l) -> queen(l, hive[0], q -> {
                (n % 2 == 0 ? h : g).attack(q);
                q.hurt(l.damageSources().playerAttack(n % 2 == 0 ? h : g), 8f);
                log("fight {}: hp {} target {} phase at {}", n, q.getHealth(), q.getTarget() == null ? null : q.getTarget().getName().getString(), q.position());
            }));
            if (i == 2) shots("boss_fight", 0);
        }
        both("guest dies", 2500, (h, g, l) -> {
            g.kill();
            log("guest killed");
        });
        shots("boss_dead", 0);
        both("boss goes on", 2000, (h, g, l) -> queen(l, hive[0], q -> log("with one dead: hp {} max {} target {}", q.getHealth(), q.getMaxHealth(),
                q.getTarget() == null ? null : q.getTarget().getName().getString())));
        both("respawn", 2500, (h, g, l) -> tell(g, "respawn"));
        both("back", 2500, (h, g, l) -> {
            Vec3 c = Vec3.atBottomCenterOf(hive[0].above());
            log("guest alive {} at {} accessories kept {}", g.isAlive(), g.position(), Accessories.stacks(g).stream().filter(s -> !s.isEmpty()).count());
            g.teleportTo(l, c.x + 6, c.y, c.z + 5, 130, 0);
        });
        both("last blow", 9000, (h, g, l) -> queen(l, hive[0], q -> {
            q.setHealth(1f);
            q.hurt(l.damageSources().playerAttack(h), 60f);
            if (q.isAlive()) q.kill();
        }));
        both("reward", 500, (h, g, l) -> {
            for (ServerPlayer p : List.of(h, g)) {
                log("{} theory after {} entry {}", p.getGameProfile().getName(), PlayerKnowledge.of(p).theory(arcanum.research.Scanning.BASICS),
                        PlayerKnowledge.of(p).isDone(HiveQueen.PASSED));
            }
        });
        shots("boss_after", 0);
    }

    private static void queen(ServerLevel l, BlockPos at, java.util.function.Consumer<HiveQueen> r) {
        var all = l.getEntitiesOfClass(HiveQueen.class, new AABB(at).inflate(48));
        if (all.isEmpty()) log("no queen");
        for (HiveQueen q : all) r.accept(q);
    }

    /** Спуск вдвоём: один колодец — один спуск, погибший возвращается, оставшийся идёт дальше. */
    private static void abyss(Minecraft mc) {
        both("well", 2500, (h, g, l) -> {
            ServerLevel over = l.getServer().overworld();
            over.setBlockAndUpdate(O, Reg.ABYSS_WELL.get().defaultBlockState());
            for (ServerPlayer p : List.of(h, g)) {
                dress(p, p == h);
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20 * 600, 4, true, false));
            }
            Descent d = Abyss.open(l.getServer(), GlobalPos.of(over.dimension(), O), 1, 4148L);
            d.rush();
            Abyss.enter(h, d);
        });
        both("guest follows", 4000, (h, g, l) -> {
            Descent d = Abyss.from(GlobalPos.of(l.getServer().overworld().dimension(), O));
            log("descent of the well is the host's: {}", d != null && d == Abyss.of(h));
            Abyss.enter(g, d);
            tell(g, "hello");
        });
        shots("abyss", 0);
        both("inside", 500, (h, g, l) -> {
            Descent d = Abyss.of(h);
            log("inside: {} players, floor {}, guest in the same {}", d == null ? -1 : d.players().size(), d == null ? -1 : d.floor(), d != null && d == Abyss.of(g));
            tell(g, "report");
        });
        both("guest dies", 2500, (h, g, l) -> g.kill());
        both("respawn", 3500, (h, g, l) -> tell(g, "respawn"));
        both("after death", 500, (h, g, l) -> log("guest now in {} at {}; host still inside {}", g.level().dimension().location(), g.position(), Abyss.of(h) != null));
        both("again", 3500, (h, g, l) -> {
            Descent d = Abyss.from(GlobalPos.of(l.getServer().overworld().dimension(), O));
            if (d != null) Abyss.enter(g, d);
        });
        both("guest quits inside", 6000, (h, g, l) -> tell(g, "rejoin"));
        until("guest back", () -> mc.getSingleplayerServer().getPlayerList().getPlayerCount() > 1, 60_000);
        both("rejoined", 3000, (h, g, l) -> log("rejoined in {} descent {}", g.level().dimension().location(), Abyss.of(g) != null && Abyss.of(g) == Abyss.of(h)));
        both("home", 4000, (h, g, l) -> {
            Abyss.leave(h);
            Abyss.leave(g);
        });
        both("closed", 500, (h, g, l) -> log("home: host {} guest {} descent open {}", h.level().dimension().location(), g.level().dimension().location(), Abyss.live(O)));
    }

    /** Гость пропадает посреди дела: на ковре, с удочкой, за разговором; знания и вещи — на месте. */
    private static void leave(Minecraft mc) {
        both("riding", 1500, (h, g, l) -> {
            ServerLevel over = l.getServer().overworld();
            over.setBlockAndUpdate(O, Blocks.AIR.defaultBlockState());
            dress(h, true);
            dress(g, false);
            FlyingCarpet c = Reg.FLYING_CARPET.get().create(over);
            c.moveTo(at(0, 2, 0).x, at(0, 2, 0).y, at(0, 2, 0).z, 0, 0);
            c.color(DyeColor.RED);
            over.addFreshEntity(c);
            stand(h, -2, 0, 0, 0, 2, 0);
            stand(g, 2, 0, 0, 0, 2, 0);
            h.startRiding(c, true);
            g.startRiding(c, true);
            Accessories.of(g).setStackInSlot(1, item("reserve_amulet"));
            PlayerKnowledge.of(g).addPoints(arcanum.research.Scanning.BASICS, PlayerKnowledge.THEORY, 7);
            log("before leaving: theory {} items {}", PlayerKnowledge.of(g).theory(arcanum.research.Scanning.BASICS), g.getInventory().items.stream().filter(s -> !s.isEmpty()).count());
        });
        both("guest quits on carpet", 6000, (h, g, l) -> tell(g, "rejoin"));
        until("guest back", () -> mc.getSingleplayerServer().getPlayerList().getPlayerCount() > 1, 60_000);
        both("rejoined", 2500, (h, g, l) -> {
            log("rejoined: riding {} at {} carpet riders {} theory {} items {} neck {}", g.getVehicle(), g.position(), h.getVehicle() == null ? -1 : h.getVehicle().getPassengers().size(),
                    PlayerKnowledge.of(g).theory(arcanum.research.Scanning.BASICS), g.getInventory().items.stream().filter(s -> !s.isEmpty()).count(), Accessories.of(g).getStackInSlot(1));
            log("carpets in the world {}", l.getEntitiesOfClass(FlyingCarpet.class, new AABB(O).inflate(60)).size());
            tell(g, "report");
            if (h.getVehicle() != null) h.getVehicle().discard();
            stand(h, 0, 0, 0, 0, 1.4, 4);
            stand(g, 2, 0, -4, 3, -1, -12);
            g.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.SILVER_ROD.get()));
        });
        both("guest casts", 3000, (h, g, l) -> tell(g, "click use"));
        both("guest quits fishing", 6000, (h, g, l) -> {
            log("hook out {}", StarHook.of(g) != null);
            tell(g, "rejoin");
        });
        until("guest back", () -> mc.getSingleplayerServer().getPlayerList().getPlayerCount() > 1, 60_000);
        both("no stray hooks", 1500, (h, g, l) -> log("hooks left {} guest hook {}", l.getEntitiesOfClass(StarHook.class, new AABB(O).inflate(60)).size(), StarHook.of(g)));
    }

    // ---------- гость ----------

    private static int heard, told;
    private static long knocked;
    private static boolean track;
    private static double worst, sum;
    private static int count;
    private static Vec3 last;

    /** Не в мире — стучимся к хозяину каждые три секунды. */
    static void knock(Minecraft mc) {
        if (mc.level != null || mc.getOverlay() != null) return;
        if (mc.screen instanceof ConnectScreen) return;
        if (!(mc.screen instanceof TitleScreen) && !(mc.screen instanceof DisconnectedScreen) && mc.screen != null && knocked != 0) return;
        if (Util.getMillis() - knocked < 3000) return;
        knocked = Util.getMillis();
        mc.options.pauseOnLostFocus = false;
        String to = "127.0.0.1:" + PORT;
        ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(to), new ServerData("duo", to, ServerData.Type.OTHER), false, null);
    }

    static void guestTick(Minecraft mc) {
        if (heard > told && mc.player != null && !(mc.screen instanceof ReceivingLevelScreen) && !DebugShots.pending()) {
            try {
                Files.writeString(ACK, Integer.toString(told = heard));
            } catch (java.io.IOException e) {
                ArcanumMod.LOG.error("Arcanum debug: duo ack", e);
            }
        }
        if (!track || mc.player == null) return;
        Entity v = mc.player.getVehicle();
        Vec3 now = mc.player.position();
        if (v != null && last != null) {
            double off = now.subtract(v.position()).horizontalDistance();
            worst = Math.max(worst, off);
            sum += now.distanceTo(last);
            count++;
        }
        last = now;
    }

    @SubscribeEvent
    static void onCall(ClientChatReceivedEvent.System event) {
        String s = event.getMessage().getString();
        if (!GUEST || !s.startsWith(CALL)) return;
        event.setCanceled(true);
        Minecraft mc = Minecraft.getInstance();
        String[] n = s.substring(CALL.length()).split(" ", 2), w = n[1].split(" ");
        heard = Integer.parseInt(n[0]);
        switch (w[0]) {
            case "hello" -> log("guest is here");
            case "shot" -> DebugShots.shotAfter(w[1], Long.parseLong(w[2]));
            case "look" -> mc.player.setYRot(mc.player.getYRot() + Float.parseFloat(w[1]));
            case "click" -> {
                log("guest clicks at {}", aim(mc));
                KeyMapping.click(key(mc, w[1]).getKey());
            }
            case "hold" -> key(mc, w[1]).setDown(true);
            case "release" -> key(mc, w[1]).setDown(false);
            case "camera" -> mc.options.setCameraType(w[1].equals("back") ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
            case "close" -> {
                if (mc.screen != null) mc.screen.onClose();
            }
            case "respawn" -> {
                if (mc.player != null) mc.player.respawn();
                mc.setScreen(null);
            }
            case "track" -> {
                track = w[1].equals("on");
                if (!track) log("guest track: ticks {} path {} worst seat offset {}", count, String.format("%.2f", sum), String.format("%.2f", worst));
                worst = sum = count = 0;
                last = null;
            }
            case "rejoin" -> {
                knocked = Util.getMillis() + 1500;
                mc.execute(() -> {
                    if (mc.level != null) mc.level.disconnect();
                    mc.disconnect(new TitleScreen());
                });
            }
            case "report" -> report(mc);
            case "end" -> DebugShots.finish("duo_guest");
            default -> log("guest: unknown {}", s);
        }
    }

    private static String aim(Minecraft mc) {
        if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult b && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK)
            return "BLOCK " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(b.getBlockPos()).getBlock());
        return mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult h ? h.getEntity().getName().getString() : String.valueOf(mc.hitResult == null ? null : mc.hitResult.getType());
    }

    private static KeyMapping key(Minecraft mc, String name) {
        return switch (name) {
            case "use" -> mc.options.keyUse;
            case "attack" -> mc.options.keyAttack;
            case "sneak" -> mc.options.keyShift;
            case "jump" -> mc.options.keyJump;
            default -> mc.options.keyUp;
        };
    }

    /** Что видит гость у себя: другой игрок, его вещи, поплавки, окно. */
    private static void report(Minecraft mc) {
        for (Player p : mc.level.players()) {
            log("guest sees {} at {} hand {} chest {} accessories {} rides {} hook {}", p.getGameProfile().getName(), p.position(), p.getMainHandItem(), p.getItemBySlot(EquipmentSlot.CHEST),
                    Accessories.stacks(p).stream().filter(s -> !s.isEmpty()).toList(), p.getVehicle(), StarHook.of(p) != null);
        }
        Map<String, Integer> all = new HashMap<>();
        for (Entity e : mc.level.entitiesForRendering()) all.merge(EntityType.getKey(e.getType()).getPath(), 1, Integer::sum);
        log("guest entities {} screen {} dimension {}", all, mc.screen == null ? null : mc.screen.getClass().getSimpleName(), mc.level.dimension().location());
        if (mc.player.containerMenu.slots.size() > 4 && mc.screen != null) log("guest slot 4: {}", mc.player.containerMenu.getSlot(4).getItem());
        log("guest theory {}", ClientHooks.knowledge.theory(arcanum.research.Scanning.BASICS));
    }
}
