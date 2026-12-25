package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.MadMage;
import arcanum.boss.MageDouble;
import arcanum.boss.logic.MageMath;
import arcanum.core.Reg;
import arcanum.staff.StaffParts.Sigil;
import arcanum.world.PlacesOfPower;
import arcanum.world.places.MadLecternBlock;
import arcanum.world.places.logic.CryptMath;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=mage} (п. 4.140), {@code -PdebugArg=} — части через «+»: {@code real} — Склеп из генерации мира
 * снаружи и весь путь вниз; остальное — в Склепе, построенном в небе: {@code hall} — зал; {@code look} — маг и двойник вблизи;
 * {@code moves}, {@code spells}, {@code moves2} — удары по тикам; {@code stage} — появление и гибель; {@code book} — гримуар в руке.
 */
final class DebugMage {
    private DebugMage() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "hall+look");

    private record Step(Runnable run, long after, String shot, int tick) {}

    private static final List<Step> PLAN = new ArrayList<>();
    /** Начало координат сцены: в {@code real} — земля под ротондой, в остальных — клетка пюпитра. */
    private static volatile BlockPos o;
    private static int step = -1;
    private static long wait, needFrames;
    private static volatile long mark;
    private static volatile int mageId;
    /** Поворот настоящего Склепа: точки сцены заданы так, будто вход к −z. */
    private static double yaw;

    private static boolean part(String name) {
        return ("+" + ARG + "+").contains("+" + name + "+");
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, part("real") ? DebugMage::real : DebugMage::sky);
            plan(mc);
        }
        if (t < 100 || o == null || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (step + 1 < PLAN.size() && PLAN.get(step + 1).tick >= 0 && since(mc) < PLAN.get(step + 1).tick) return;
        if (++step >= PLAN.size()) {
            server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(20));
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            DebugShots.finish("mage");
            return;
        }
        Step s = PLAN.get(step);
        if (s.tick >= 0) {
            DebugShots.shotAfter(s.shot + "_" + since(mc), 0); // в имени — тик, что вышел на деле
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

    private static void look(Minecraft mc, String name, double x, double y, double z, double tx, double ty, double tz, long after) {
        PLAN.add(new Step(() -> server(mc, (sp, level) -> look(sp, x, y, z, tx, ty, tz)), after, name, -1));
    }

    private static void look(ServerPlayer sp, double x, double y, double z, double tx, double ty, double tz) {
        double cx = o.getX() + 0.5, cz = o.getZ() + 0.5, c = Math.cos(yaw), s = Math.sin(yaw);
        DebugShots.lookFrom(sp, cx + x * c - z * s, o.getY() + y, cz + x * s + z * c, cx + tx * c - tz * s, o.getY() + ty, cz + tx * s + tz * c);
    }

    private static String group = "";

    /** Удар: камера, начало на сервере, снимки на тиках (игра идёт два тика в секунду). */
    private static void act(Minecraft mc, String name, double[] cam, BiConsumer<MadMage, ServerLevel> start, int... ticks) {
        if (!part(group) && !part(name)) return;
        run(mc, (sp, level) -> {
            level.getServer().tickRateManager().setTickRate(20);
            tidy(level);
            turn(mage(level, true));
            look(sp, cam[0], cam[1], cam[2], cam[3], cam[4], cam[5]);
        }, 1600);
        PLAN.add(new Step(() -> {
            mark = -1;
            server(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(2);
                MadMage m = mage(level, false);
                if (m != null) start.accept(m, level);
                mark = level.getServer().overworld().getGameTime();
            });
        }, 100, null, -1));
        for (int t : ticks) PLAN.add(new Step(null, 0, name, t));
    }

    private static final double[] SIDE = {-5.6, 2.6, 5.6, 0, 1.6, 2}, HIGH = {-3.2, 8.5, 8, 0.5, 0, 3.5}, FRONT = {0.4, 2.4, 5.6, 0, 2, 0}, FAR = {3.2, 4.4, 11, -0.3, 1.2, 2},
            OVER = {0, 10.4, -1.4, 0, 0, 0}; // между колоннами, мимо свечей и полок

    private static void plan(Minecraft mc) {
        if (part("real")) {
            int f = -CryptMath.DEPTH, h = CryptMath.HALL_Z;
            run(mc, (sp, level) -> look(sp, 0, 12, -34, 0, 4, 0), 45000); // свежие чанки доезжают до клиента не сразу
            look(mc, "real_front", -9, 6, -30, 0, 5, 0, 8000);
            look(mc, "real_side", 26, 11, -16, 0, 5, 0, 5000);
            look(mc, "real_back", 20, 9, 22, 0, 6, 0, 5000);
            look(mc, "real_top", -14, 30, -20, 0, 2, 0, 5000);
            look(mc, "real_door", 1, 2.4, -19, 0, 3, 0, 4000);
            look(mc, "real_in", -5.2, 3, -5.2, 2, 0, 2, 3000);
            look(mc, "real_dome", 0, 2.6, -6, 1.5, 12, 2, 3000);
            look(mc, "real_well", -2.4, 2.4, -2.4, 1.5, -12, 1.5, 3000);
            look(mc, "real_stairs", 2.5, -8, 2.6, -2.5, -14, -1, 3000);
            look(mc, "real_bottom", -2.4, f + 2.6, -2.4, 0.5, f + 2.4, 5, 3000);
            look(mc, "real_corridor", 0, f + 2.6, 4.6, 0, f + 2, 14, 3000);
            look(mc, "real_study", -3.2, f + 2.8, 7, -6.5, f + 2, 11, 3000);
            look(mc, "real_lab", 3.2, f + 2.8, 7, 7, f + 1.4, 11, 3000);
            run(mc, (sp, level) -> level.getEntities(sp, sp.getBoundingBox().inflate(40)).forEach(e -> arcanum.ArcanumMod.LOG.info("Arcanum debug: here {} at {} {}", e.getType().toShortString(), e.position(), e instanceof net.minecraft.world.entity.item.ItemEntity i ? i.getItem() : "")), 200);
            look(mc, "real_hall", 0, f + 2.8, h - 11.4, 0, f + 3.2, h + 4, 3000);
            look(mc, "real_hall_high", -7.5, f + 9, h - 6.5, 2, f + 1, h + 3, 3000);
            look(mc, "real_hall_back", 3, f + 3, h + 9.6, -1, f + 3, h - 6, 3000);
            return;
        }
        run(mc, (sp, level) -> look(sp, 0, 3, -10, 0, 2, 0), 20000);
        if (part("hall")) {
            look(mc, "hall", 0, 2.4, -11, 0, 3, 4, 2500);
            look(mc, "hall_left", -5, 3, -4, -12, 2.6, 2, 1500);
            look(mc, "hall_apse", 0, 2.6, 4.5, 0, 2, 12, 1500);
            look(mc, "hall_up", 0, 1.8, -5, 0, 12, 2, 1500);
            look(mc, "hall_floor", 0, 10.4, -1, 0, 0, 0, 1500);
            look(mc, "lectern", 1.6, 1.9, -2.2, 0, 0.7, 0, 1500);
            run(mc, (sp, level) -> level.setBlockAndUpdate(o, level.getBlockState(o).setValue(MadLecternBlock.BOOK, false)), 500);
            look(mc, "lectern_empty", 1.6, 1.9, -2.2, 0, 0.7, 0, 1500);
        }
        if (part("look")) {
            run(mc, (sp, level) -> {
                tidy(level);
                turn(mage(level, true));
            }, 2500);
            look(mc, "mage_front", 0.3, 2.6, 4.8, 0, 2.3, 0, 1500);
            look(mc, "mage_34", -3.4, 2.8, 3.6, 0, 2.2, 0, 1500);
            look(mc, "mage_side", 4.8, 2.6, 0.6, 0, 2.2, 0, 1500);
            look(mc, "mage_back", 1.4, 3, -4.6, 0, 2.2, 0, 1500);
            look(mc, "mage_face", 0.2, 3.3, 2.3, 0, 3.2, 0, 1500);
            run(mc, (sp, level) -> { // у ложных посох в левой руке
                MadMage m = mage(level, false);
                m.doubles(level);
                for (MageDouble d : m.mirrors(level)) turn(d);
                turn(m);
            }, 2000);
            look(mc, "mage_and_double", 0, 4.5, 11.5, 0, 1.6, 0, 1500);
        }
        group = "moves";
        {
            act(mc, "pages", SIDE, (m, l) -> m.pages(l, dummy(l, 0, 8)), 5, 9, 12, 18, 24, 32);
            act(mc, "theft", SIDE, (m, l) -> m.theft(l, thief(l)), 6, 18, 32, 42, 46, 52);
            act(mc, "blink", FAR, (m, l) -> m.blink(l, dummy(l, 5, 5)), 3, 6, 9, 14, 20);
            act(mc, "runes", HIGH, (m, l) -> m.runes(l, dummy(l, 3, 4)), 6, 12, 20, 28, 34, 40);
            act(mc, "stagger", SIDE, (m, l) -> m.stagger(l), 3, 8, 20, 40, 54);
        }
        group = "spells";
        {
            for (Sigil s : new Sigil[]{Sigil.METEOR, Sigil.FROST_LANCE, Sigil.CHAIN_LIGHTNING, Sigil.GUST, Sigil.STONE_SPIKES, Sigil.VORTEX}) {
                String name = MageMath.spell(s.id).name().toLowerCase(java.util.Locale.ROOT);
                act(mc, name, FAR, (m, l) -> m.spell(l, s, dummy(l, 3, 6)), 6, 10, 18, 26, 32, 38, 46);
            }
        }
        group = "moves2";
        {
            act(mc, "doubles", FAR, (m, l) -> m.doubles(l), 6, 14, 22, 34, 50);
            act(mc, "round", OVER, (m, l) -> m.round(l), 26, 46, 66, 104, 116, 126, 130, 134, 152, 164);
        }
        group = "stage";
        {
            act(mc, "arise", FRONT, (m, l) -> {
                m.discard();
                MadMage n = make(l);
                n.setNoAi(false);
                n.arise();
            }, 3, 10, 16, 22, 30, 40, 48, 56);
            act(mc, "death", FRONT, (m, l) -> m.kill(), 4, 10, 18, 28, 38, 48, 54, 60, 66);
        }
        if (part("book")) {
            run(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(20);
                tidy(level);
                sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.MADMAN_GRIMOIRE.get()));
                look(sp, 0, 1.7, -9, 0, 1.4, 0);
            }, 2000);
            PLAN.add(new Step(() -> mc.options.hideGui = false, 1500, "book_fp", -1));
            PLAN.add(new Step(() -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT), 1500, "book_front", -1));
            PLAN.add(new Step(() -> mc.options.setCameraType(CameraType.FIRST_PERSON), 300, null, -1));
        }
    }

    // ---------- существа ----------

    private static void turn(Mob m) {
        m.setYRot(0);
        m.setYBodyRot(0);
        m.setYHeadRot(0);
    }

    private static MadMage make(ServerLevel level) {
        MadMage m = Reg.MAD_MAGE.get().create(level);
        m.moveTo(o.getX() + 0.5, o.getY() + MadMage.REST, o.getZ() + 0.5, 0, 0);
        m.setArena(o, o);
        turn(m);
        m.setSilent(true);
        level.addFreshEntity(m);
        mageId = m.getId();
        return m;
    }

    private static MadMage mage(ServerLevel level, boolean fresh) {
        if (!fresh) return level.getEntity(mageId) instanceof MadMage m ? m : null;
        MadMage m = make(level);
        m.setNoAi(true);
        return m;
    }

    private static Mob dummy(ServerLevel level, double x, double z) {
        Mob m = EntityType.HUSK.create(level);
        m.setNoAi(true);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
        m.setHealth(400);
        m.moveTo(o.getX() + 0.5 + x, o.getY(), o.getZ() + 0.5 + z, 180, 0);
        m.setSilent(true);
        level.addFreshEntity(m);
        return m;
    }

    /** У кого красть: невидимый игрок с посохом там же, где стоит кадавр. */
    private static LivingEntity thief(ServerLevel level) {
        dummy(level, 0, 7);
        var p = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        p.setPos(o.getX() + 0.5, o.getY(), o.getZ() + 7.5);
        p.setHealth(20);
        ItemStack staff = new ItemStack(Reg.STAFF.get());
        arcanum.staff.StaffItem.setData(staff, arcanum.staff.StaffItem.data(staff).withSigil(Sigil.METEOR));
        p.setItemInHand(InteractionHand.MAIN_HAND, staff);
        return p;
    }

    private static void tidy(ServerLevel level) {
        level.getEntitiesOfClass(Entity.class, new AABB(o).inflate(30), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
    }

    // ---------- место ----------

    private static void rules(ServerPlayer sp, ServerLevel level) {
        level.setDayTime(5000);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        sp.setGameMode(GameType.CREATIVE);
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
    }

    /** Склеп в небе; возвращает клетку пюпитра. */
    static BlockPos raise(ServerLevel level, BlockPos c) {
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 4; z++) level.getChunk((c.getX() >> 4) + x, (c.getZ() >> 4) + z);
        var piece = new PlacesOfPower.MagicPiece(PlacesOfPower.Kind.CRYPT, c, 0, 4140L);
        piece.build(level, piece.getBoundingBox(), RandomSource.create(4140));
        return piece.at(0, -CryptMath.DEPTH + 1, CryptMath.HALL_Z);
    }

    private static void sky(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        rules(sp, level);
        BlockPos c = new BlockPos(6400, 250, 7000);
        sp.teleportTo(level, c.getX() + 0.5, c.getY() - 20, c.getZ() + 18, 0, 0);
        BlockPos at = raise(level, c);
        o = at;
        tidy(level);
        look(sp, 0, 3, -10, 0, 2, 0);
    }

    /** Ближайший Склеп в нетронутых чанках. */
    private static void real(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        rules(sp, level);
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(-18000 - (int) (s % 97) * 900, 80, 18000 + (int) (s / 97 % 97) * 900);
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var holder = registry.getHolderOrThrow(ResourceKey.<Structure>create(Registries.STRUCTURE, ArcanumMod.rl("mad_mage_crypt")));
        long t0 = System.nanoTime();
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), origin, 60, false);
        if (hit == null) {
            ArcanumMod.LOG.error("Arcanum debug: no crypt near {}", origin);
            return;
        }
        BlockPos p = hit.getFirst();
        var start = level.getChunk(p.getX() >> 4, p.getZ() >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS).getStartForStructure(holder.value());
        if (start == null || !(start.getPieces().get(0) instanceof PlacesOfPower.MagicPiece piece)) return;
        BlockPos c = piece.center();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) level.getChunk((c.getX() >> 4) + x, (c.getZ() >> 4) + z);
        BlockPos book = piece.at(0, -CryptMath.DEPTH + 1, CryptMath.HALL_Z);
        ArcanumMod.LOG.info("Arcanum debug: crypt at {} from {} ({} blocks away) in {} ms, biome {}, lectern {}", c, origin, (int) Math.sqrt(c.distSqr(origin)), (System.nanoTime() - t0) / 1000000,
                level.getBiome(c).unwrapKey().map(k -> k.location().toString()).orElse("?"), level.getBlockState(book).getBlock());
        BlockPos g = piece.at(0, 0, -10).subtract(c);
        yaw = Math.atan2(g.getX(), -g.getZ());
        o = c;
        look(sp, 0, 12, -34, 0, 4, 0);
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
