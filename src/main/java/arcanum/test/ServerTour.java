package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.abyss.Abyss;
import arcanum.abyss.Descent;
import arcanum.angling.FlyingCarpet;
import arcanum.accessory.Accessories;
import arcanum.core.Reg;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Мод на отдельном сервере (п. 4.156): {@code gradlew runServer runGuest -PserverTour=all}. Сервер без окна и без классов
 * клиента, к нему заходит настоящий клиент (гость из сцены {@code duo}) и по строкам «[duo] …» щёлкает и снимает.
 * Части через «+»: {@code blocks, items, sigils, mobs, fly, worlds, again}. Полёт на сервере запрещён, как по умолчанию.
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
final class ServerTour {
    private ServerTour() {}

    private static final String ARG = System.getProperty("arcanum.serverTour", "");
    private static final Path ACK = Path.of("../guest/duo_ack.txt");
    private static final BlockPos O = new BlockPos(7600, 200, 5200);

    private record Step(String name, long after, BiConsumer<ServerPlayer, ServerLevel> run) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static int step = -1, sent, lost;
    private static long wait, limit;
    private static boolean started, over;

    private static boolean part(String name) {
        return ARG.equals("all") || ("+" + ARG + "+").contains("+" + name + "+");
    }

    private static void log(String text, Object... args) {
        ArcanumMod.LOG.info("Arcanum debug: tour " + text, args);
    }

    private static void add(String name, long after, BiConsumer<ServerPlayer, ServerLevel> run) {
        PLAN.add(new Step(name, after, run));
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal("[duo] " + ++sent + " " + text));
    }

    private static boolean acked() {
        try {
            return sent == 0 || Files.exists(ACK) && Integer.parseInt(Files.readString(ACK).trim()) >= sent;
        } catch (java.io.IOException | NumberFormatException e) {
            return false;
        }
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (ARG.isEmpty() || over || !server.isDedicatedServer()) return;
        if (!started) {
            started = true;
            try {
                Files.deleteIfExists(ACK);
            } catch (java.io.IOException e) {
                ArcanumMod.LOG.error("Arcanum debug: tour ack", e);
            }
            yard(server.overworld());
            plan();
            log("ready, {} steps", PLAN.size());
        }
        long now = Util.getMillis();
        if (server.getPlayerList().getPlayerCount() == 0) {
            if (step > 0 && lost++ == 0) log("guest is gone at «{}»", PLAN.get(Math.min(step, PLAN.size() - 1)).name);
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
        if (now < wait || !p.isAlive() && now < limit || !acked() && now < limit) return;
        if (step >= 0 && now >= limit && !acked()) {
            log("step «{}» timed out", PLAN.get(step).name);
            sent = 0;
        }
        lost = 0;
        if (++step >= PLAN.size()) {
            over = true;
            log("done");
            server.halt(false);
            return;
        }
        Step s = PLAN.get(step);
        try {
            s.run.accept(p, p.serverLevel());
        } catch (RuntimeException | LinkageError e) {
            ArcanumMod.LOG.error("Arcanum debug: tour step «{}» failed", s.name, e);
        }
        wait = now + s.after;
        limit = wait + 30_000;
    }

    private static void plan() {
        add("hello", 4000, (p, l) -> tell(p, "hello"));
        add("dress", 2500, (p, l) -> {
            dress(p);
            stand(p, l, 0, 0, 0, 1.2, 4);
        });
        shot("look");
        if (part("blocks")) blocks();
        if (part("items")) items();
        if (part("sigils")) sigils();
        if (part("mobs")) mobs();
        if (part("fly")) fly();
        if (part("worlds")) worlds();
        if (part("again")) again();
        add("end", 1500, (p, l) -> {
            tell(p, "end");
            sent = 0; // гость уже закрывается и не ответит
        });
    }

    private static void shot(String name) {
        add("shot " + name, 900, (p, l) -> tell(p, "shot tour_" + name + " 200"));
    }

    private static void yard(ServerLevel l) {
        l.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        l.setDayTime(5000);
        l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, l.getServer());
        l.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, l.getServer());
        l.setWeatherParameters(1200000, 0, false, false);
        l.setDefaultSpawnPos(O.offset(0, 0, 2), 0);
        floor(l);
    }

    private static void floor(ServerLevel l) {
        l.getEntitiesOfClass(Entity.class, new AABB(O).inflate(40), e -> !(e instanceof Player)).forEach(Entity::discard);
        for (int x = -14; x <= 14; x++) for (int z = -14; z <= 14; z++) for (int y = 9; y >= -3; y--) {
            var s = y > 0 || y == 0 ? Blocks.AIR : y == -1 ? Blocks.GRASS_BLOCK : Blocks.DIRT;
            if (!l.getBlockState(O.offset(x, y, z)).is(s)) l.setBlock(O.offset(x, y, z), s.defaultBlockState(), 2);
        }
    }

    private static Vec3 at(double x, double y, double z) {
        return new Vec3(O.getX() + 0.5 + x, O.getY() + y, O.getZ() + 0.5 + z);
    }

    /** Встать у z (на земле) и смотреть в точку перед собой. */
    private static void stand(ServerPlayer p, ServerLevel any, double x, double z, double tx, double ty, double tz) {
        p.stopRiding();
        p.setGameMode(GameType.SURVIVAL);
        Vec3 v = at(x, 0, z), d = at(tx, ty, tz).subtract(v.add(0, p.getEyeHeight(), 0));
        p.teleportTo(any.getServer().overworld(), v.x, v.y, v.z, (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
        p.fallDistance = 0;
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ArcanumMod.rl(id)));
    }

    private static void dress(ServerPlayer p) {
        p.getInventory().clearContent();
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        int i = 0;
        for (String s : new String[]{"boots", "leggings", "chestplate", "helmet"}) p.getInventory().armor.set(i++, item("ether_steel_" + s));
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20 * 1200, 4, true, false));
    }

    // ---------- части ----------

    /** Каждый блок мода: поставить, щёлкнуть пустой рукой, закрыть окно, сломать. */
    private static void blocks() {
        add("blocks", 1200, (p, l) -> {
            dress(p);
            stand(p, l, 0, 0.4, 0, 0.5, 3);
        });
        BlockPos at = O.offset(0, 0, 3);
        for (Block b : mine(BuiltInRegistries.BLOCK)) {
            String id = BuiltInRegistries.BLOCK.getKey(b).getPath();
            // щелчок — отдельным шагом: строка в чате обгоняет и блок, и вещь в руке
            add("block " + id, 160, (p, l) -> {
                l.setBlockAndUpdate(at, b.defaultBlockState());
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            });
            add("click " + id, 250, (p, l) -> tell(p, "click use"));
            add("open " + id, 100, (p, l) -> {
                if (p.containerMenu != p.inventoryMenu) {
                    log("block {} opens {}", id, p.containerMenu.getClass().getSimpleName());
                    p.closeContainer();
                }
                tell(p, "close");
                p.setHealth(p.getMaxHealth());
                l.destroyBlock(at, true, p);
                l.getEntitiesOfClass(Entity.class, new AABB(O).inflate(30), e -> !(e instanceof Player)).forEach(Entity::discard);
                if (p.position().distanceTo(at(0, 0, 0.4)) > 0.6 || p.level() != l.getServer().overworld()) stand(p, l, 0, 0.4, 0, 0.5, 3);
            });
        }
        add("clean", 800, (p, l) -> floor(l.getServer().overworld()));
    }

    /** Каждый предмет мода: взять в руку и нажать «использовать» — в воздух и по блоку. */
    private static void items() {
        add("items", 1200, (p, l) -> {
            dress(p);
            stand(p, l, 0, 0.4, 0, 0.5, 3);
        });
        for (Item i : mine(BuiltInRegistries.ITEM)) {
            String id = BuiltInRegistries.ITEM.getKey(i).getPath();
            add("item " + id, 160, (p, l) -> {
                p.getInventory().clearContent();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(i));
            });
            add("use " + id, 250, (p, l) -> tell(p, "click use"));
            add("used " + id, 60, (p, l) -> {
                if (p.containerMenu != p.inventoryMenu) {
                    log("item {} opens {}", id, p.containerMenu.getClass().getSimpleName());
                    p.closeContainer();
                }
                p.stopUsingItem();
                p.getCooldowns().removeCooldown(i);
                tell(p, "close");
                p.setHealth(p.getMaxHealth());
                ServerLevel o = l.getServer().overworld();
                o.getEntitiesOfClass(Entity.class, new AABB(O).inflate(30), e -> !(e instanceof Player)).forEach(Entity::discard);
                for (BlockPos b : BlockPos.betweenClosed(O.offset(-3, 0, -2), O.offset(3, 4, 6))) if (!o.getBlockState(b).isAir()) o.setBlock(b, Blocks.AIR.defaultBlockState(), 2);
                if (p.level() != o || p.position().distanceTo(at(0, 0, 0.4)) > 0.6) stand(p, l, 0, 0.4, 0, 0.5, 3);
            });
        }
        add("clean", 800, (p, l) -> {
            floor(l.getServer().overworld());
            dress(p);
        });
    }

    private static void sigils() {
        for (Sigil s : Sigil.values()) {
            add("sigil " + s.id, 1600, (p, l) -> {
                ServerLevel o = l.getServer().overworld();
                floor(o);
                stand(p, l, 0, -2, 0, 1.1, 4);
                Mob m = EntityType.HUSK.create(o);
                m.moveTo(at(0, 0, 4));
                m.setNoAi(true);
                m.setPersistenceRequired();
                o.addFreshEntity(m);
                ItemStack staff = StaffItem.assemble(StaffParts.Shaft.ETHER_STEEL, StaffParts.Cap.STARSILVER, "arcanum:ordo", 250f);
                StaffData d = StaffItem.data(staff).withSlots(StaffData.MAX_SLOTS).withSigil(s);
                StaffItem.setData(staff, d.withActive(0).withEther(d.capacity()));
                p.setItemInHand(InteractionHand.MAIN_HAND, staff);
                tell(p, "hello");
            });
            add("cast " + s.id, 1400, (p, l) -> tell(p, "click use"));
        }
        shot("sigils");
    }

    /** Каждое существо мода живёт рядом с игроком пять секунд. */
    private static void mobs() {
        for (EntityType<?> t : mine(BuiltInRegistries.ENTITY_TYPE)) {
            String id = EntityType.getKey(t).getPath();
            add("mob " + id, 5000, (p, l) -> {
                ServerLevel o = l.getServer().overworld();
                floor(o);
                stand(p, l, 0, -4, 0, 1.4, 4);
                p.setItemInHand(InteractionHand.MAIN_HAND, item("ether_steel_sword"));
                Entity e = t.create(o);
                if (!(e instanceof Mob m)) return;
                m.moveTo(at(0, 0.1, 4).x, at(0, 0.1, 4).y, at(0, 0.1, 4).z, 180, 0);
                m.finalizeSpawn(o, o.getCurrentDifficultyAt(O), net.minecraft.world.entity.MobSpawnType.COMMAND, null);
                o.addFreshEntity(m);
                m.setTarget(p);
                m.hurt(o.damageSources().playerAttack(p), 1f);
                p.setHealth(p.getMaxHealth());
            });
            add("gone " + id, 300, (p, l) -> {
                p.setHealth(p.getMaxHealth());
                p.stopRiding();
                l.getEntitiesOfClass(Mob.class, new AABB(O).inflate(60)).forEach(Entity::kill);
            });
        }
        add("clean", 800, (p, l) -> floor(l.getServer().overworld()));
    }

    /** Ковёр и парение дольше четырёх секунд: сервер без разрешения на полёт выгоняет тех, кто висит в воздухе. */
    private static void fly() {
        add("carpet", 1500, (p, l) -> {
            ServerLevel o = l.getServer().overworld();
            dress(p);
            stand(p, l, 0, 0, 0, 1.4, 4);
            FlyingCarpet c = Reg.FLYING_CARPET.get().create(o);
            c.moveTo(at(0, 4, 0).x, at(0, 4, 0).y, at(0, 4, 0).z, 0, 0);
            c.color(DyeColor.BLUE);
            o.addFreshEntity(c);
            p.startRiding(c, true);
        });
        add("hold jump", 1500, (p, l) -> tell(p, "hold jump"));
        add("hang", 9000, (p, l) -> tell(p, "release jump"));
        shot("carpet");
        add("forward", 7000, (p, l) -> tell(p, "hold forward"));
        add("land", 1200, (p, l) -> {
            log("carpet: still here at {}, rides {}", p.position(), p.getVehicle() != null);
            tell(p, "release forward");
            if (p.getVehicle() != null) p.getVehicle().discard();
            stand(p, l, 0, 0, 0, 1.4, 4);
        });
    }

    /** Измерения мода и перезагрузка наборов данных. */
    private static void worlds() {
        add("underside", 9000, (p, l) -> {
            ServerLevel u = l.getServer().getLevel(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, ArcanumMod.rl("underside")));
            log("underside {}", u);
            if (u == null) return;
            p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 400, 0, true, false));
            p.setGameMode(GameType.SPECTATOR);
            p.teleportTo(u, 300, 130, 300, 30, 20);
            tell(p, "hello");
        });
        shot("underside");
        add("descent", 6000, (p, l) -> {
            ServerLevel o = l.getServer().overworld();
            p.setGameMode(GameType.SURVIVAL);
            o.setBlockAndUpdate(O, Reg.ABYSS_WELL.get().defaultBlockState());
            Descent d = Abyss.open(l.getServer(), GlobalPos.of(o.dimension(), O), 1, 4156L);
            d.rush();
            Abyss.enter(p, d);
            tell(p, "hello");
        });
        shot("abyss");
        add("home", 3000, (p, l) -> {
            log("in {} descent {}", p.level().dimension().location(), Abyss.of(p) != null);
            Abyss.leave(p);
            tell(p, "hello");
        });
        add("reload", 9000, (p, l) -> {
            log("home in {}", p.level().dimension().location());
            l.getServer().getCommands().performPrefixedCommand(l.getServer().createCommandSourceStack(), "reload");
        });
        add("after reload", 800, (p, l) -> tell(p, "report"));
    }

    /** Выйти и вернуться: знания, вещи и украшения на месте. */
    private static void again() {
        add("before", 800, (p, l) -> {
            dress(p);
            stand(p, l, 0, 0, 0, 1.4, 4);
            Accessories.of(p).setStackInSlot(1, item("reserve_amulet"));
            PlayerKnowledge.of(p).addPoints(arcanum.research.Scanning.BASICS, PlayerKnowledge.THEORY, 7);
            log("before leaving: theory {} neck {}", PlayerKnowledge.of(p).theory(arcanum.research.Scanning.BASICS), Accessories.of(p).getStackInSlot(1));
            tell(p, "report");
        });
        add("rejoin", 9000, (p, l) -> tell(p, "rejoin"));
        add("back", 1500, (p, l) -> {
            log("came back: theory {} neck {} chest {}", PlayerKnowledge.of(p).theory(arcanum.research.Scanning.BASICS), Accessories.of(p).getStackInSlot(1),
                    p.getInventory().armor.get(2));
            tell(p, "report");
        });
    }

    private static <T> List<T> mine(net.minecraft.core.Registry<T> r) {
        List<T> all = new ArrayList<>();
        for (T t : r) {
            ResourceLocation id = r.getKey(t);
            if (id != null && id.getNamespace().equals(ArcanumMod.ID)) all.add(t);
        }
        return all;
    }
}
