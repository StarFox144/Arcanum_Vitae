package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.boss.BossStage;
import arcanum.boss.ChoirSinger;
import arcanum.boss.MotherOfSlime;
import arcanum.boss.SlimeDaughter;
import arcanum.boss.ThresholdGuardian;
import arcanum.boss.ThresholdSentinel;
import arcanum.boss.WorldWeaver;
import arcanum.core.Reg;
import arcanum.ritual.RitualEffects;
import arcanum.underside.ChoirCathedral;
import arcanum.underside.LabyrinthHeartBlockEntity;
import arcanum.underside.LabyrinthRoomPiece;
import arcanum.underside.MotherChamber;
import arcanum.underside.Underside;
import arcanum.underside.WorldHeart;
import arcanum.underside.logic.LabyrinthLayout;
import arcanum.underside.logic.LabyrinthMath;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Сцена {@code -PdebugScreen=bossarena -PdebugArg=guardian,mother,choir,weaver,mire,voice} (п. 4.120): настоящий бой на
 * настоящей арене. Босса будит игрок в выживании тем же путём, что и в игре (подошёл к Ядру или Сердцу, вложил предмет,
 * провёл Великий ритуал); дальше — снимки появления, бой со своим ИИ и сменой фаз, гибель от удара игрока. В лог —
 * неуязвим ли при появлении, не застревал ли в блоках, где упала добыча, что стало с ядром и какие блоки арены изменились.
 * Дочери: caustic, mire, brood; голос лабиринта — voice.
 */
final class DebugBossArena {
    private DebugBossArena() {}

    private static final String[] PLAN = System.getProperty("arcanum.debugArg", "guardian,mother,choir,weaver").split(",");
    private static final int FIGHT = Integer.getInteger("arcanum.fightTicks", 520);

    private enum Phase { SETUP, WAKE, ARISE, FIGHT, KILL, DEATH, AFTER }

    private static int boss = -1;
    private static Phase phase;
    private static long wait, start, seen, asked;
    private static int last;
    /** Сервер закончил шаг, который задал клиент. */
    private static volatile boolean ready;
    private static BlockPos center = BlockPos.ZERO, lookAt = BlockPos.ZERO;
    /** Точки боя (ноги игрока): первая — та, откуда видно появление. */
    private static final List<Vec3> stands = new ArrayList<>();
    private static final Map<BlockPos, BlockState> before = new HashMap<>();
    private static int stuck, checks, far;
    private static float probe;

    static void tick(Minecraft mc, int t) {
        if (mc.level == null || mc.player == null) return;
        if (t == 0) {
            mc.options.hideGui = true;
            mc.options.renderDistance().set(6); // иначе клиент отстаёт от боя на секунды
            next(mc);
            return;
        }
        if (phase == null) return;
        aim(mc);
        if (!ready || Util.getMillis() < wait) return;
        int now = (int) (mc.level.getGameTime() - start);
        String name = PLAN[boss];
        int arise = BossStage.ariseTicks(model(name)) + (name.equals("choir") ? 20 : 0), death = BossStage.deathTicks(model(name));
        switch (phase) {
            case SETUP -> {
                // пока клиент не дорисовал чанки вокруг, начало сцены снималось бы в пустоте (не дольше минуты)
                boolean drawn = !(mc.screen instanceof ReceivingLevelScreen) && mc.levelRenderer.hasRenderedAllSections();
                if (!drawn) seen = Util.getMillis(); // «всё нарисовано» бывает и до прихода чанков — ждём, пока так продержится
                if (DebugShots.pending() || Util.getMillis() < seen + 2500 && Util.getMillis() < wait + 60000) return;
                asked = Util.getMillis();
                go(mc, Phase.WAKE, 0, DebugBossArena::wake);
            }
            case WAKE -> { // ядро и сердце просыпаются раз в секунду — ждём, пока босс появится
                if (bosses(mc).isEmpty()) {
                    if (Util.getMillis() > asked + 20000) {
                        asked = Util.getMillis();
                        server(mc, DebugBossArena::why);
                    }
                    return;
                }
                start = mc.level.getGameTime();
                last = -1;
                phase = Phase.ARISE;
                server(mc, (sp, level) -> level.getServer().tickRateManager().setTickRate(3f));
            }
            case ARISE -> {
                for (int i = 0; i < 6; i++) at(name + "_arise_" + i, 2 + i * arise / 5, now);
                if (last < arise / 2 && now >= arise / 2) server(mc, DebugBossArena::probe);
                last = now;
                if (now > arise + 3) go(mc, Phase.FIGHT, 0, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(20f);
                    Mob b = first(level);
                    log("{} after arise health {}/{} (probe {})", name, b == null ? -1 : b.getHealth(), b == null ? -1 : b.getMaxHealth(), probe);
                    stuck = checks = far = 0;
                });
            }
            case FIGHT -> {
                for (int i = 0; i < 8; i++) at(name + "_fight_" + i, 30 + i * (FIGHT - 40) / 8, now);
                int from = last;
                last = now;
                server(mc, (sp, level) -> fight(sp, level, from, now));
                if (now >= FIGHT && !DebugShots.pending()) go(mc, Phase.KILL, 300, DebugBossArena::settle);
            }
            case KILL -> {
                if (DebugShots.pending()) return;
                start = mc.level.getGameTime();
                last = -1;
                phase = Phase.DEATH;
                server(mc, (sp, level) -> {
                    level.getServer().tickRateManager().setTickRate(3f);
                    kill(sp, level);
                });
            }
            case DEATH -> {
                int all = death + (name.equals("choir") ? 40 : 0);
                for (int i = 0; i < 7; i++) at(name + "_death_" + i, 2 + i * (all - 2) / 6, now);
                if (now > last && now % 10 == 0 && name.equals("choir")) server(mc, DebugBossArena::kill);
                last = now;
                if (now > all + 4 && !DebugShots.pending()) go(mc, Phase.AFTER, 3500, (sp, level) -> level.getServer().tickRateManager().setTickRate(20f));
            }
            case AFTER -> {
                if (last != -2) {
                    last = -2;
                    server(mc, DebugBossArena::report);
                    DebugShots.shotAfter(name + "_after", 600);
                    wait = Util.getMillis() + 1500;
                } else next(mc);
            }
        }
    }

    private static void at(String name, int tick, int now) {
        if (tick > last && tick <= now) DebugShots.shotAfter(name, 0);
    }

    private static void go(Minecraft mc, Phase to, long ms, BiConsumer<ServerPlayer, ServerLevel> run) {
        phase = to;
        ready = false;
        wait = Util.getMillis() + ms;
        last = -1;
        server(mc, (sp, level) -> {
            try {
                run.accept(sp, level);
            } catch (RuntimeException e) {
                ArcanumMod.LOG.error("Arcanum debug: bossarena failed", e);
                boss = PLAN.length;
                phase = Phase.AFTER; // дальше — сразу конец сцены
                last = -2;
            }
            start = sp.serverLevel().getGameTime();
            wait = Math.max(wait, Util.getMillis() + Math.min(ms, 6000)); // арена строится и минуту: клиенту всё равно нужно время после переноса
            ready = true;
        });
    }

    private static void next(Minecraft mc) {
        if (++boss >= PLAN.length) {
            phase = null;
            server(mc, (sp, level) -> {
                level.getServer().tickRateManager().setTickRate(20f);
                sp.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
                sp.setGameMode(GameType.CREATIVE);
            });
            DebugShots.finish("bossarena");
            return;
        }
        go(mc, Phase.SETUP, PLAN[boss].equals("guardian") ? 14000 : 9000, DebugBossArena::setup);
    }

    private static String model(String name) {
        return switch (name) {
            case "guardian" -> "threshold_guardian";
            case "mother" -> "mother_of_slime";
            case "choir", "voice" -> "choir_herald";
            case "weaver" -> "world_weaver";
            case "hive" -> "hive_queen";
            default -> "slime_daughter_mire";
        };
    }

    /** Взгляд — на босса (на первого живого голоса), а пока его нет — туда, где он появится. */
    private static void aim(Minecraft mc) {
        Vec3 to = Vec3.atCenterOf(lookAt).add(0, 2, 0);
        List<Mob> all = bosses(mc);
        if (!all.isEmpty()) {
            double x = 0, y = 0, z = 0;
            for (Mob m : all) {
                x += m.getX();
                y += m.getY() + m.getBbHeight() * 0.5;
                z += m.getZ();
            }
            to = new Vec3(x / all.size(), y / all.size(), z / all.size());
        }
        Vec3 d = to.subtract(mc.player.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot()));
        mc.player.setXRot(Mth.clamp(pitch, -60, 60));
    }

    private static boolean isBoss(LivingEntity e) {
        return e instanceof ThresholdGuardian g && !g.echo() || e instanceof MotherOfSlime m && !m.echo() || e instanceof SlimeDaughter
                || e instanceof ChoirSinger s && !s.echo() || e instanceof WorldWeaver || e instanceof arcanum.boss.HiveQueen;
    }

    private static List<Mob> bosses(Minecraft mc) {
        List<Mob> out = new ArrayList<>();
        for (var e : mc.level.entitiesForRendering()) if (e instanceof Mob m && isBoss(m)) out.add(m);
        return out;
    }

    private static List<Mob> bosses(ServerLevel level) {
        return level.getEntitiesOfClass(Mob.class, new AABB(center).inflate(48), DebugBossArena::isBoss);
    }

    private static Mob first(ServerLevel level) {
        List<Mob> all = bosses(level);
        return all.isEmpty() ? null : all.get(0);
    }

    // ---------- арены ----------

    private static void setup(ServerPlayer sp, ServerLevel level) {
        var server = level.getServer();
        server.tickRateManager().setTickRate(20f);
        server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        String name = PLAN[boss];
        ServerLevel over = server.getLevel(Level.OVERWORLD), under = server.getLevel(Underside.LEVEL);
        over.setDayTime(5500);
        over.setWeatherParameters(1200000, 0, false, false);
        stands.clear();
        before.clear();
        sp.setGameMode(GameType.CREATIVE); // до пробуждения ядро не должно его заметить
        ServerLevel at = name.equals("guardian") || name.equals("hive") ? over : under;
        switch (name) {
            case "guardian" -> threshold(over);
            case "hive" -> { // Королева Улья (п. 4.125): улей в небе
                center = DebugHive.raise(over, new BlockPos(6480, 232, 6400)).below();
                lookAt = center.above();
                stand(center, 1, new double[][]{{0, -9}, {-8, 4}, {8, 3}, {0, 9}});
            }
            case "mother" -> {
                center = MotherChamber.CENTER;
                MotherChamber.ensure(under, center);
                lookAt = center.offset(0, 1, -9);
                stand(center, 1, new double[][]{{3, 3}, {-6, 5}, {7, -2}, {0, 8}});
            }
            case "choir" -> {
                center = ChoirCathedral.CENTER;
                ChoirCathedral.ensure(under, center);
                lookAt = ChoirCathedral.hall(center);
                stand(center, 1, new double[][]{{0, 11}, {-5, 6}, {5, 8}, {0, 2}});
            }
            case "weaver" -> {
                center = WorldHeart.CENTER;
                WorldHeart.ensure(under, center);
                lookAt = center.above(4);
                stand(center, 1, new double[][]{{4, 11}, {-9, 5}, {8, -6}, {0, 10}});
            }
            default -> lair(under, name);
        }
        for (Mob m : at.getEntitiesOfClass(Mob.class, new AABB(center).inflate(48), m -> isBoss(m) || m instanceof ThresholdSentinel)) m.discard();
        for (ItemEntity i : at.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(48))) i.discard();
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-20, -1, -20), center.offset(20, 14, 20))) before.put(p.immutable(), at.getBlockState(p));
        sp.removeAllEffects();
        sp.getInventory().clearContent();
        sp.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        sp.setHealth(sp.getMaxHealth());
        place(sp, at, 0);
        log("arena {} centre {} in {}", name, center, at.dimension().location());
    }

    private static void stand(BlockPos c, int dy, double[][] at) {
        for (double[] d : at) stands.add(new Vec3(c.getX() + 0.5 + d[0], c.getY() + dy, c.getZ() + 0.5 + d[1]));
    }

    private static void place(ServerPlayer sp, ServerLevel level, int i) {
        Vec3 v = stands.get(i % stands.size());
        sp.stopRiding();
        if (i > 0) v = arcanum.boss.Footing.near(level, sp, Vec3.atBottomCenterOf(center.above()), v); // не в колонну: кадр был бы чёрным
        sp.teleportTo(level, v.x, v.y, v.z, sp.getYRot(), sp.getXRot());
    }

    /** Настоящий «Порог» из генерации мира: ближайший к нетронутому месту, у каждого запуска — своё. */
    private static void threshold(ServerLevel level) {
        long t = System.currentTimeMillis() / 1000;
        BlockPos from = new BlockPos(20000 + (int) (t % 97) * 512, 80, -20000 - (int) (t / 97 % 89) * 512);
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var holder = reg.getHolderOrThrow(ResourceKey.create(Registries.STRUCTURE, ArcanumMod.rl("threshold")));
        var found = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(holder), from, 100, false);
        if (found == null) throw new IllegalStateException("no threshold near " + from);
        BlockPos at = found.getFirst();
        var piece = level.getChunk(at.getX() >> 4, at.getZ() >> 4).getStartForStructure(holder.value());
        if (piece == null) throw new IllegalStateException("no threshold start at " + at);
        var box = piece.getBoundingBox();
        for (int cx = (box.minX() >> 4) - 1; cx <= (box.maxX() >> 4) + 1; cx++) for (int cz = (box.minZ() >> 4) - 1; cz <= (box.maxZ() >> 4) + 1; cz++) level.getChunk(cx, cz);
        // по блокам: сущность блока в только что созданном чанке появляется позже
        for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            if (level.getBlockState(p).is(Reg.THRESHOLD_CORE.get())) center = p.immutable();
        }
        lookAt = center.above();
        stand(center, 1, new double[][]{{4, 10}, {-10, 5}, {8, -8}, {0, 12}});
        log("threshold at {} biome {}", center, level.getBiome(center).getRegisteredName());
    }

    /** Комната босса лабиринта: в Изнанке высоко над островами, как в сцене lair. */
    private static void lair(ServerLevel level, String name) {
        int theme = switch (name) {
            case "caustic" -> 0;
            case "mire" -> 1;
            case "brood" -> 2;
            default -> 3 + 1;
        };
        BlockPos min = new BlockPos(-1200 + theme * 32, 200, -1200);
        for (int cx = -1; cx <= 2; cx++) for (int cz = -1; cz <= 2; cz++) level.getChunk((min.getX() >> 4) + cx, (min.getZ() >> 4) + cz);
        var box = new BoundingBox(min.getX(), min.getY(), min.getZ(), min.getX() + 15, min.getY() + LabyrinthMath.ARENA_HEIGHT - 1, min.getZ() + 15);
        new LabyrinthRoomPiece(LabyrinthLayout.Room.BOSS, LabyrinthLayout.S, 0, 4242 + theme, DebugShots.lairStart(theme), box, theme < 3 ? 0 : 1).build(level, box, level.random);
        for (BlockPos p : BlockPos.betweenClosed(min, min.offset(15, 14, 15))) {
            if (level.getBlockEntity(p) instanceof LabyrinthHeartBlockEntity) center = p.immutable();
        }
        lookAt = center.offset(0, 0, -2);
        stand(center, 0, new double[][]{{3.5, 4.5}, {-4.5, 3.5}, {4.5, -3.5}, {0, 5}});
    }

    /** Разбудить так, как это делает игрок. */
    private static void wake(ServerPlayer sp, ServerLevel level) {
        level.getServer().tickRateManager().setTickRate(3f); // фоновое окно рисует кадр в секунду — появление не успеть снять
        sp.setGameMode(GameType.SURVIVAL);
        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 20 * 600, 4, true, false));
        String name = PLAN[boss];
        log("wake {} at {}: player {}, {}, difficulty {}, block {}", name, center, sp.position(), level.dimension().location(), level.getDifficulty(), level.getBlockState(center));
        // клиент закрывают сразу после сцены: в сохранении мог остаться босс посреди прошлого боя
        if (name.equals("mother") || name.equals("choir")) for (Mob m : bosses(level)) {
            log("left from an older run: {} hp {}", m.getName().getString(), m.getHealth());
            m.discard();
        }
        switch (name) {
            case "mother" -> use(sp, level, MotherChamber.cradle(center), Reg.BROOD_HEART.get());
            case "choir" -> use(sp, level, ChoirCathedral.lectern(center), Reg.CHOIR_BELL.get());
            case "hive" -> use(sp, level, center, Reg.HONEY_BELL_ITEM.get());
            case "weaver" -> {
                var told = RitualEffects.apply(RitualEffects.GREAT_RITUAL, level, WorldHeart.altarCenter(center));
                log("great ritual: {}", told.getString());
            }
            default -> { // Ядро и Сердце чувствуют игрока сами
            }
        }
    }

    /** Босс не появился за 20 секунд — в лог то, от чего зависит пробуждение. */
    private static void why(ServerPlayer sp, ServerLevel level) {
        log("nobody yet: player {} {} in {}, {} from the centre, time {}, centre {} entity {} ticking {}, bosses on the server {}",
                sp.position(), sp.gameMode.getGameModeForPlayer(), level.dimension().location(),
                Math.sqrt(sp.distanceToSqr(Vec3.atCenterOf(center))), level.getGameTime(), level.getBlockState(center),
                level.getBlockEntity(center), level.shouldTickBlocksAt(center), bosses(level).size());
    }

    private static void use(ServerPlayer sp, ServerLevel level, BlockPos pos, Item item) {
        sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false);
        var result = sp.gameMode.useItemOn(sp, level, sp.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        log("used {} on {}: {}, left {}", item, level.getBlockState(pos).getBlock(), result, sp.getMainHandItem().getCount());
        sp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /** Удар посреди появления: босс обязан быть неуязвим. */
    private static void probe(ServerPlayer sp, ServerLevel level) {
        for (Mob m : bosses(level)) {
            float was = m.getHealth();
            boolean hit = m.hurt(level.damageSources().playerAttack(sp), 40f);
            probe = was - m.getHealth();
            log("probe {} hit={} lost {} at {} inside blocks {}", m.getName().getString(), hit, probe, m.position(), inBlocks(level, m));
        }
    }

    private static boolean inBlocks(ServerLevel level, Mob m) {
        return !level.noCollision(m, m.getBoundingBox().deflate(0.25));
    }

    private static void fight(ServerPlayer sp, ServerLevel level, int from, int now) {
        List<Mob> all = bosses(level);
        for (Mob m : all) {
            checks++;
            if (inBlocks(level, m)) stuck++;
            if (m.position().distanceTo(Vec3.atCenterOf(center)) > 22) far++;
        }
        int third = FIGHT / 3;
        for (int k = 1; k <= 2; k++) {
            if (from >= k * third || now < k * third) continue;
            for (Mob m : all) m.setHealth(m.getMaxHealth() * (k == 1 ? 0.55f : 0.25f)); // вторая и третья фазы
        }
        if (from / 65 != now / 65) place(sp, level, now / 65);
        Vec3 c = Vec3.atCenterOf(center);
        if (sp.getY() < c.y - 6 || sp.position().distanceTo(c) > 26) {
            log("player thrown out to {}", sp.position());
            place(sp, level, 0);
        }
        if (now / 100 != from / 100) for (Mob m : all) {
            log("fight {} {} at {} home {} hp {} target {} in blocks {}", now, m.getName().getString(), m.position(), String.format("%.1f", m.position().distanceTo(c)),
                    m.getHealth(), m.getTarget() != null, inBlocks(level, m));
        }
    }

    /** Перед последним ударом: игрок — на первое место, у босса почти нет здоровья. */
    private static void settle(ServerPlayer sp, ServerLevel level) {
        List<Mob> all = bosses(level);
        log("{} fight: checks {}, in blocks {}, far {}, player hp {}", PLAN[boss], checks, stuck, far, sp.getHealth());
        for (Mob m : all) m.setHealth(1f);
        place(sp, level, 0);
    }

    private static void kill(ServerPlayer sp, ServerLevel level) {
        List<Mob> all = bosses(level);
        for (Mob m : all) {
            if (!m.isAlive()) continue;
            if (m instanceof ChoirSinger s && !s.solo() && !s.mayFall()) continue;
            boolean hit = m.hurt(level.damageSources().playerAttack(sp), 60f);
            log("kill {} hit={} alive={} at {} in blocks {}", m.getName().getString(), hit, m.isAlive(), m.position(), inBlocks(level, m));
            if (m.isAlive() && !(m instanceof ChoirSinger)) m.kill(); // щит или Врата в этот миг — добить, снять гибель
            if (m instanceof ChoirSinger) return; // голоса падают по одному
        }
    }

    private static void report(ServerPlayer sp, ServerLevel level) {
        String name = PLAN[boss];
        log("{} left alive {}", name, bosses(level).size());
        for (ItemEntity i : level.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(48))) {
            BlockPos under = i.blockPosition().below();
            log("{} drop {} x{} at {} on {} fluid {}", name, i.getItem().getItem(), i.getItem().getCount(), i.position(), level.getBlockState(under).getBlock(),
                    level.getFluidState(i.blockPosition()).getType());
        }
        log("{} heart block {}", name, level.getBlockState(center));
        Map<String, Integer> diff = new HashMap<>();
        before.forEach((p, s) -> {
            BlockState now = level.getBlockState(p);
            if (!now.equals(s)) diff.merge(s.getBlock().getName().getString() + " -> " + now.getBlock().getName().getString(), 1, Integer::sum);
        });
        log("{} changed blocks {}", name, diff);
    }

    private static void log(String text, Object... args) {
        ArcanumMod.LOG.info("Arcanum debug: bossarena " + text, args);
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
