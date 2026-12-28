package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.mob.MistHeron;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import software.bernie.geckolib.animatable.GeoEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=beast} (п. 4.158): одно существо крупно, любое движение на точном кадре.
 * {@code -PdebugArg=sun_scarab@40:idle-20,sleep@90-100,death-35-100;mist_heron@60x1.3:fly-40} — существа через «;», движения
 * через запятую, кадры в сотых секунды через дефис, угол после «@», приближение после «x»; {@code night;} в начале — ночь.
 * Мир клиента замирает на нужном тике и ждёт отрисованный кадр: снимок точен и в окне, рисующем кадр в полторы секунды.
 */
final class DebugBeast {
    private DebugBeast() {}

    /** Движение: имя, угол, кадры (тики). */
    private record Act(String name, int yaw, int[] at) {}

    private record Group(String mob, double zoom, List<Act> acts) {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "creeping_slime@30:idle-20");
    private static final boolean NIGHT = ARG.startsWith("night;");
    private static final List<Group> GROUPS = parse(NIGHT ? ARG.substring(6) : ARG);

    private static BlockPos base;
    private static int id = -1, group = -1, act, shot;
    private static Step step = Step.SPAWN;
    private static int run;
    private static long needFrames;

    private enum Step {SPAWN, LOOK, START, BLEND, PLAY, SHOOT, NEXT}

    private static List<Group> parse(String s) {
        List<Group> out = new ArrayList<>();
        for (String g : s.split(";")) {
            String[] head = g.substring(0, g.indexOf(':')).split("x(?=[0-9.]+$)"), who = head[0].split("@");
            int yaw = who.length > 1 ? Integer.parseInt(who[1]) : 30;
            List<Act> acts = new ArrayList<>();
            for (String a : g.substring(g.indexOf(':') + 1).split(",")) {
                String[] p = a.split("-"), n = p[0].split("@");
                int[] at = new int[Math.max(1, p.length - 1)];
                for (int i = 1; i < p.length; i++) at[i - 1] = Math.round(Integer.parseInt(p[i]) / 5f);
                acts.add(new Act(n[0], n.length > 1 ? Integer.parseInt(n[1]) : yaw, at));
            }
            out.add(new Group(who[0], head.length > 1 ? Double.parseDouble(head[1]) : 1, acts));
        }
        return out;
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            mc.options.fov().set(36);
            server(mc, DebugBeast::build);
        }
        if (t < 200 || mc.level == null) return;
        if (run > 0) { // мир идёт ещё столько-то тиков, потом замирает
            if (--run == 0) freeze(mc, true);
            return;
        }
        if (DebugShots.pending() || DebugShots.frames < needFrames) return;
        LivingEntity e = mc.level.getEntity(id) instanceof LivingEntity l ? l : null;
        Group g = group >= 0 && group < GROUPS.size() ? GROUPS.get(group) : null;
        Act a = g == null ? null : g.acts.get(Math.min(act, g.acts.size() - 1));
        switch (step) {
            case SPAWN -> {
                freeze(mc, false);
                if (++group >= GROUPS.size()) {
                    mc.options.fov().set(70);
                    BossAnims.debugMain = BossAnims.debugPose = null;
                    DebugShots.finish("beast");
                    return;
                }
                act = 0;
                id = -1;
                server(mc, (sp, level) -> spawn(level, GROUPS.get(group).mob));
                step = Step.LOOK;
            }
            case LOOK -> {
                if (e == null) return;
                freeze(mc, false);
                BossAnims.debugMain = BossAnims.debugPose = null;
                if (e.getHealth() <= 0) { // после гибели — свежее существо
                    e.setHealth(e.getMaxHealth());
                    e.deathTime = 0;
                }
                server(mc, (sp, level) -> look(sp, level, a.yaw, g.zoom));
                run = 30;
                needFrames = DebugShots.frames + 3;
                step = Step.START;
            }
            case START -> {
                if (e == null) return;
                boolean fly = a.name.equals("fly");
                if (e instanceof MistHeron h) h.setFlying(fly);
                shot = 0;
                if (a.name.equals("walk") || a.name.equals("run")) BossAnims.debugMain = a.name;
                else if (a.name.equals("death")) e.setHealth(0);
                else if (pose(g, a)) BossAnims.debugPose = a.name;
                else if (!a.name.equals("idle") && e instanceof GeoEntity geo) geo.triggerAnim(BossAnims.ACTION, a.name);
                needFrames = DebugShots.frames + 2; // контроллер замечает движение только на отрисованном кадре
                step = Step.BLEND;
            }
            case BLEND -> { // переход из покоя: у удара 3 тика, у позы, ходьбы и гибели — 5
                go(mc, pose(g, a) || List.of("walk", "run", "death").contains(a.name) ? 5 : 3);
                step = Step.PLAY;
            }
            case PLAY -> {
                go(mc, a.at[shot] - (shot == 0 ? 0 : a.at[shot - 1]));
                step = Step.SHOOT;
            }
            case SHOOT -> {
                DebugShots.shotAfter(g.mob + "_" + a.name + "_" + a.yaw + "_" + a.at[shot] * 5, 0);
                step = ++shot < a.at.length ? Step.PLAY : Step.NEXT;
            }
            case NEXT -> step = ++act < g.acts.size() ? Step.LOOK : Step.SPAWN;
        }
    }

    private static boolean pose(Group g, Act a) {
        BossAnims.Spec spec = BossAnims.SPECS.get(g.mob);
        return spec != null && spec.poses().contains(a.name);
    }

    private static void go(Minecraft mc, int ticks) {
        if (ticks > 0) {
            freeze(mc, false);
            run = ticks;
        }
        needFrames = DebugShots.frames + 3;
    }

    private static void freeze(Minecraft mc, boolean on) {
        if (mc.level != null) mc.level.tickRateManager().setFrozen(on);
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

    private static void spawn(ServerLevel level, String name) {
        for (Entity old : level.getEntities((Entity) null, new net.minecraft.world.phys.AABB(base).inflate(12), x -> x instanceof Mob)) old.discard();
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.fromNamespaceAndPath(ArcanumMod.ID, name));
        if (!(type.create(level) instanceof Mob m)) return;
        if (m instanceof Slime s) s.setSize(2, true);
        m.setNoAi(true);
        m.setSilent(true);
        m.setNoGravity(true);
        boolean air = BossAnims.FLYERS.contains(name) && !(m instanceof MistHeron);
        m.moveTo(base.getX() + 0.5, base.getY() + (air ? 1.7 : 1), base.getZ() + 0.5, 0f, 0f);
        m.setYHeadRot(0f);
        m.setYBodyRot(0f);
        m.setPersistenceRequired();
        level.addFreshEntity(m);
        id = m.getId();
    }

    private static void look(ServerPlayer sp, ServerLevel level, int around, double zoom) {
        if (!(level.getEntity(id) instanceof Mob m)) return;
        double size = Math.max(m.getBbHeight(), m.getBbWidth() * 1.25), d = (size * 2.7 + 0.9) / zoom, a = Math.toRadians(around);
        double y = m.getY() + m.getBbHeight() * 0.48;
        DebugShots.lookFrom(sp, m.getX() - Math.sin(a) * d, y + d * 0.2, m.getZ() + Math.cos(a) * d, m.getX(), y, m.getZ());
    }

    private static void build(ServerPlayer sp, ServerLevel level) {
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.setDayTime(NIGHT ? 17000 : 5000);
        level.setWeatherParameters(1200000, 0, false, false);
        base = BlockPos.containing(sp.getX() + 40, 236, sp.getZ() - 90);
        for (int dx = -14; dx <= 14; dx++) for (int dz = -14; dz <= 14; dz++) {
            for (int dy = 0; dy <= 10; dy++) level.setBlockAndUpdate(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
            if (dx * dx + dz * dz < 190) level.setBlockAndUpdate(base.offset(dx, 0, dz), Blocks.GRASS_BLOCK.defaultBlockState());
        }
        if (NIGHT) for (int[] q : new int[][]{{-3, 2}, {3, 2}}) level.setBlockAndUpdate(base.offset(q[0], 1, q[1]), Blocks.LANTERN.defaultBlockState());
        else level.setBlockAndUpdate(base.above(9), Blocks.TINTED_GLASS.defaultBlockState()); // шепчущий днём под небом тает
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        sp.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.MONOCLE.get())); // без него шепчущего не видно
        DebugShots.lookFrom(sp, base.getX(), base.getY() + 3, base.getZ() + 6, base.getX(), base.getY() + 1.5, base.getZ());
    }
}
