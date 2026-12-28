package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossAnims;
import arcanum.core.Reg;
import arcanum.mob.LivingTome;
import arcanum.mob.WanderingArcanist;
import arcanum.tower.Alchemist;
import arcanum.tower.errand.ErrandLog;
import arcanum.tower.errand.ErrandManager;
import arcanum.tower.errand.Errands;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=arcanist} (п. 4.123): странствующий арканист, живой том, разговор и торговля, житель-алхимик
 * и его дома. {@code -PdebugArg=who|moves|tome|talk|village|world} — только эта часть (через запятую).
 */
final class DebugArcanist {
    private DebugArcanist() {}

    private static final String ARG = System.getProperty("arcanum.debugArg", "");

    private record Step(Runnable run, long after, String shot) {}

    private static final List<Step> PLAN = new ArrayList<>();
    private static final int[] IDS = new int[4];
    private static BlockPos base, village;
    private static int step = -1;
    private static long wait, needFrames;

    private static boolean part(String name) {
        return ARG.isEmpty() || List.of(ARG.split(",")).contains(name);
    }

    static void tick(Minecraft mc, int t) {
        if (t == 0) {
            mc.options.hideGui = true;
            server(mc, DebugArcanist::build);
            plan(mc);
        }
        if (t == 120) server(mc, DebugArcanist::settle);
        if (t < 200 || mc.level == null || DebugShots.pending() || Util.getMillis() < wait || DebugShots.frames < needFrames) return;
        if (++step >= PLAN.size()) {
            DebugShots.finish("arcanist");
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

    /** Кадр вокруг точки площадки: угол 0 — спереди. */
    private static void around(Minecraft mc, String name, double x, double y, double z, int angle, double dist, long after) {
        shot(name, after, () -> server(mc, (sp, level) -> around(sp, base.getX() + x, base.getY() + y, base.getZ() + z, angle, dist)));
    }

    private static void around(ServerPlayer sp, double x, double y, double z, int angle, double dist) {
        double a = Math.toRadians(angle);
        DebugShots.lookFrom(sp, x + Math.sin(a) * dist, y + dist * 0.12, z + Math.cos(a) * dist, x, y, z);
    }

    private static void play(Minecraft mc, int i, String anim) {
        server(mc, (sp, level) -> {
            if (level.getEntity(IDS[i]) instanceof Mob m) BossAnims.play((software.bernie.geckolib.animatable.GeoEntity) m, anim);
        });
    }

    private static void plan(Minecraft mc) {
        run(() -> {}, 2500);
        if (part("who")) {
            for (int a : new int[]{0, 40, 90, 180}) around(mc, "who_" + a, 1.5, 1.1, 0.5, a, 4.2, 1600);
            for (int i = 0; i < 2; i++) for (int a : new int[]{0, 50}) around(mc, "face_" + i + "_" + a, 0.5 + i * 2.5, 1.62, 0.5, a, 1.35, 1500);
            around(mc, "pack", 0.5, 1.1, 0.5, 145, 2.4, 1500);
        }
        if (part("moves")) {
            run(() -> server(mc, (sp, level) -> around(sp, base.getX() + 1.5, base.getY() + 1.1, base.getZ() + 0.5, 25, 4.2)), 1500);
            String[][] m = {{"greet", "600"}, {"talk", "700"}, {"yes", "500"}, {"no", "500"}, {"present", "900"}, {"beard", "1200"}, {"stargaze", "1500"}, {"shrug_pack", "900"}, {"tap", "700"}, {"vanish", "350"}, {"arrive", "350"}};
            for (String[] a : m) {
                shot("move_" + a[0], Long.parseLong(a[1]), () -> {
                    play(mc, 0, a[0]);
                    play(mc, 1, a[0]);
                });
                run(() -> {}, 1800);
            }
        }
        if (part("tome")) {
            around(mc, "tome_shut", 9.25, 0.4, 0.5, 30, 2.2, 1600);
            run(() -> server(mc, (sp, level) -> {
                for (int i = 2; i < 4; i++) if (level.getEntity(IDS[i]) instanceof LivingTome t) {
                    t.wake();
                    t.setPos(base.getX() + 8.5 + (i - 2) * 1.5, base.getY() + 1.1, base.getZ() + 0.5);
                }
            }), 100);
            around(mc, "tome_wake", 9.25, 1.3, 0.5, 30, 2.4, 250);
            for (int a : new int[]{0, 40, 90, 180}) around(mc, "tome_" + a, 9.25, 1.35, 0.5, a, 2.3, 1600);
            run(() -> server(mc, (sp, level) -> around(sp, base.getX() + 9.25, base.getY() + 1.35, base.getZ() + 0.5, 35, 2.4)), 1200);
            for (String[] a : new String[][]{{"bite", "300"}, {"ink", "550"}, {"riffle", "700"}, {"shake", "400"}}) {
                shot("tome_" + a[0], Long.parseLong(a[1]), () -> {
                    play(mc, 2, a[0]);
                    play(mc, 3, a[0]);
                });
                run(() -> {}, 1500);
            }
            shot("tome_splash", 350, () -> server(mc, (sp, level) -> {
                if (level.getEntity(IDS[2]) instanceof LivingTome t) t.splash();
            }));
        }
        if (part("talk")) {
            run(() -> server(mc, (sp, level) -> {
                Errands.setLog(sp, ErrandLog.EMPTY);
                sp.getInventory().clearContent();
                around(sp, base.getX() + 0.5, base.getY() + 1.4, base.getZ() + 0.5, 0, 3);
            }), 1800);
            shot("talk_new", 2500, () -> server(mc, (sp, level) -> arcanist(level).interact(sp, net.minecraft.world.InteractionHand.MAIN_HAND)));
            shot("talk_active", 2500, () -> server(mc, (sp, level) -> {
                WanderingArcanist who = arcanist(level);
                var ids = Errands.offers(sp, who.visit());
                for (ResourceLocation id : ids) Errands.accept(sp, who.visit(), id);
                // одно готово: вещи в сумке или счёт охоты
                ResourceLocation id = ids.get(0);
                var e = ErrandManager.INSTANCE.all().get(id);
                ErrandLog log = Errands.log(sp);
                if (e.kind() == arcanum.tower.errand.Errand.Kind.HUNT) for (int i = 0; i < e.count(); i++) log = log.advance(id, e.count());
                else {
                    var stack = e.tagged() ? new ItemStack(Reg.SHARDS.get("aqua").get(), e.count())
                            : new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse(e.target())), e.count());
                    sp.getInventory().add(stack);
                }
                Errands.setLog(sp, log.withRenown(3));
                Errands.show(sp, who);
            }));
            shot("talk_done", 2500, () -> server(mc, (sp, level) -> {
                WanderingArcanist who = arcanist(level);
                Errands.setLog(sp, Errands.log(sp).withRenown(4));
                Errands.onAction(sp, who.getId(), Errands.TURN_IN, Errands.log(sp).active().get(0).id());
            }));
            shot("trade", 7000, /* первая лавка ищет башню для карты: до двух с лишним секунд */ () -> server(mc, (sp, level) -> Errands.onAction(sp, arcanist(level).getId(), Errands.TRADE, ArcanumMod.rl("none"))));
            run(() -> mc.setScreen(null), 800);
        }
        if (part("village")) {
            run(() -> mc.setScreen(null), 500);
            run(() -> server(mc, DebugArcanist::houses), 6000);
            for (int i = 0; i < 5; i++) {
                double x = i * 14 + 4.5;
                String n = Alchemist.STYLES.get(i);
                shot(n + "_front", 2200, () -> server(mc, (sp, level) -> DebugShots.lookFrom(sp, base.getX() + x - 6, base.getY() + 4.2, base.getZ() - 26.5, base.getX() + x + 1, base.getY() + 3, base.getZ() - 34)));
                if (i == 0 || i == 1) shot(n + "_back", 2200, () -> server(mc, (sp, level) -> DebugShots.lookFrom(sp, base.getX() + x + 9, base.getY() + 6, base.getZ() - 42, base.getX() + x, base.getY() + 3.5, base.getZ() - 34)));
                shot(n + "_inside", 2200, () -> server(mc, (sp, level) -> DebugShots.lookFrom(sp, base.getX() + x - 1.3, base.getY() + 3.0, base.getZ() - 32.7, base.getX() + x + 2.5, base.getY() + 1.7, base.getZ() - 35.6)));
            }
            shot("alchemist", 2200, () -> server(mc, (sp, level) -> around(sp, base.getX() + 14.5, base.getY() + 1.4, base.getZ() + 0.5, 25, 2.6)));
            around(mc, "alchemist_back", 14.5, 1.2, 0.5, 160, 3, 1800);
        }
        if (part("world")) {
            run(() -> mc.setScreen(null), 500);
            run(() -> server(mc, DebugArcanist::findVillage), 15000);
            shot("village_street", 30000, () -> server(mc, (sp, level) -> {
                if (village != null) DebugShots.lookFrom(sp, village.getX() - 13, village.getY() + 9, village.getZ() - 9, village.getX(), village.getY() + 3, village.getZ());
            }));
            shot("village_other", 5000, () -> server(mc, (sp, level) -> {
                if (village != null) DebugShots.lookFrom(sp, village.getX() + 13, village.getY() + 9, village.getZ() + 9, village.getX(), village.getY() + 3, village.getZ());
            }));
            run(() -> server(mc, DebugArcanist::countVillages), 100000);
        }
    }

    private static WanderingArcanist arcanist(ServerLevel level) {
        return (WanderingArcanist) level.getEntity(IDS[0]);
    }

    /** Пять домов в ряд, как их поставит деревня. */
    private static void houses(ServerPlayer sp, ServerLevel level) {
        for (int i = 0; i < 5; i++) {
            var template = level.getStructureManager().getOrCreate(ArcanumMod.rl("village/" + Alchemist.STYLES.get(i) + "_alchemist"));
            BlockPos at = base.offset(i * 14, 0, -38);
            template.placeInWorld(level, at, at, new StructurePlaceSettings().setKnownShape(true)
                    .addProcessor(net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor.STRUCTURE_AND_AIR)
                    .addProcessor(net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor.INSTANCE), RandomSource.create(4), 2);
        }
        Villager v = EntityType.VILLAGER.create(level);
        if (v == null) return;
        v.setVillagerData(v.getVillagerData().setProfession(Alchemist.ALCHEMIST.get()).setLevel(3));
        v.setVillagerXp(100);
        v.setNoAi(true);
        v.moveTo(base.getX() + 14.5, base.getY(), base.getZ() + 0.5, 0, 0);
        v.setYHeadRot(0);
        v.setYBodyRot(0);
        level.addFreshEntity(v);
    }

    /** Сколько деревень с домом алхимика. */
    private static void countVillages(ServerPlayer sp, ServerLevel level) {
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        int seen = 0, with = 0;
        var state = level.getChunkSource().getGeneratorState();
        long t0 = System.nanoTime();
        for (String style : Alchemist.STYLES) {
            var holder = registry.getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, ResourceLocation.withDefaultNamespace("village_" + style)));
            int n = 0, w = 0;
            for (int k = 0; k < 4000 && n < 12; k++) {
                int cx = k % 63 * 7 - 220, cz = k / 63 * 7 - 220; // биом не важен: нужен состав деревни, а поиск места занимал минуты
                var start = holder.value().generate(level.registryAccess(), level.getChunkSource().getGenerator(), level.getChunkSource().getGenerator().getBiomeSource(),
                        state.randomState(), level.getStructureManager(), level.getSeed() + k, new net.minecraft.world.level.ChunkPos(cx, cz), 0, level, b -> true);
                if (!start.isValid()) continue;
                n++;
                if (start.getPieces().stream().anyMatch(p -> p.toString().contains("alchemist"))) w++;
            }
            var pool = level.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL).get(ResourceLocation.withDefaultNamespace("village/" + style + "/houses"));
            ArcanumMod.LOG.info("Arcanum debug: village_{} — {} of {} with an alchemist, pool {}", style, w, n, pool == null ? 0 : pool.templates.size());
            seen += n;
            with += w;
        }
        ArcanumMod.LOG.info("Arcanum debug: villages with an alchemist {} of {} in {} ms", with, seen, (System.nanoTime() - t0) / 1000000);
    }

    /** Настоящая деревня с домом алхимика в свежих чанках — для съёмки. */
    private static void findVillage(ServerPlayer sp, ServerLevel level) {
        long s = System.currentTimeMillis() / 1000;
        BlockPos origin = new BlockPos(-16000 - (int) (s % 89) * 600, 80, 15000 + (int) (s / 89 % 89) * 600);
        for (int i = 0; i < 8 && village == null; i++) {
            BlockPos near = level.findNearestMapStructure(net.minecraft.tags.StructureTags.VILLAGE, origin.offset(i * 1500, 0, 0), 30, false);
            if (near == null) continue;
            var chunk = level.getChunk(near.getX() >> 4, near.getZ() >> 4, net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS);
            for (var start : chunk.getAllStarts().values()) for (var p : start.getPieces()) if (p.toString().contains("alchemist")) village = p.getBoundingBox().getCenter();
        }
        ArcanumMod.LOG.info("Arcanum debug: village house at {}", village);
        if (village != null) DebugShots.lookFrom(sp, village.getX() - 13, village.getY() + 9, village.getZ() - 9, village.getX(), village.getY() + 3, village.getZ());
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

    private static void build(ServerPlayer sp, ServerLevel from) {
        ServerLevel level = from.getServer().overworld();
        BlockPos spawn = level.getSharedSpawnPos();
        level.setDayTime(3000);
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        level.setWeatherParameters(1200000, 0, false, false);
        level.getServer().setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        base = new BlockPos(spawn.getX() - 60, 210, spawn.getZ() + 150);
        sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        sp.teleportTo(level, base.getX() + 0.5, base.getY() + 3, base.getZ() + 12.5, 180f, 0f);
        for (int dx = -14; dx <= 72; dx++) for (int dz = -46; dz <= 10; dz++) {
            for (int dy = 0; dy <= 12; dy++) level.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(base.offset(dx, -2, dz), Blocks.STONE.defaultBlockState(), 2);
            level.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
        }
        sp.getAbilities().flying = true;
        sp.onUpdateAbilities();
        around(sp, base.getX() + 1.5, base.getY() + 1.1, base.getZ() + 0.5, 0, 4.2);
        ArcanumMod.LOG.info("Arcanum debug: arcanist {}", ARG);
    }

    /**
     * Существа — отдельно от площадки и позже неё (п. 4.149): в только что загруженном краю мира их уносило вместе с чанком, и они
     * возвращались под другими номерами.
     */
    private static void settle(ServerPlayer sp, ServerLevel level) {
        level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(base).inflate(90, 30, 60)).forEach(net.minecraft.world.entity.Entity::discard);
        for (int i = 0; i < 4; i++) {
            Mob m = i < 2 ? Reg.WANDERING_ARCANIST.get().create(level) : Reg.LIVING_TOME.get().create(level);
            if (m == null) continue;
            for (int t = 0; t < 60 && BossAnims.variant(m, 1, 2) != i % 2; t++) m.setUUID(java.util.UUID.randomUUID());
            m.setNoAi(true);
            m.setPersistenceRequired();
            m.moveTo(base.getX() + (i < 2 ? 0.5 + i * 2.5 : 8.5 + (i - 2) * 1.5), base.getY(), base.getZ() + 0.5, 0, 0);
            m.setYHeadRot(0);
            m.setYBodyRot(0);
            m.setOnGround(true);
            if (m instanceof LivingTome tome) tome.setAsleep(true);
            level.addFreshEntity(m);
            IDS[i] = m.getId();
        }
    }
}
