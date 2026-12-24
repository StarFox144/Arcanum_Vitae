package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.boss.HiveGuard;
import arcanum.boss.HiveQueen;
import arcanum.boss.logic.HiveMath;
import arcanum.boss.logic.HiveShape;
import arcanum.core.Reg;
import arcanum.gear.BossTrophies;
import arcanum.hive.GreatHive;
import arcanum.hive.HiveCenserBlock;
import arcanum.hive.HoneyFilmBlock;
import arcanum.hive.RoyalCellBlock;
import arcanum.hive.RoyalCellBlockEntity;
import arcanum.research.PlayerKnowledge;
import arcanum.research.ResearchLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Королева Улья (п. 4.125): улей построен и проходим, сота будит Королеву и запечатывается снова; удары (укол, пике, соты,
 * вихрь, буря), восковой покров в дыму, сонные стражи, пятна мёда и рой скипетра. Всё — на площадке высоко над тестом.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class HiveGameTests {
    private HiveGameTests() {}

    private static final int UP = 60;

    private static void force(ServerLevel level, BlockPos at, boolean on) {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) ArcanumGameTests.hold(level, (at.getX() >> 4) + x, (at.getZ() >> 4) + z, on);
    }

    /** Ровная каменная арена радиуса 17 в небе. */
    private static BlockPos yard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).above(UP);
        force(level, c, true);
        level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(30), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (int x = -17; x <= 17; x++) for (int z = -17; z <= 17; z++) {
            level.setBlock(c.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 0; y <= 12; y++) if (!level.getBlockState(c.offset(x, y, z)).isAir()) level.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        return c;
    }

    /**
     * Свежие чанки начинают оживлять существ не сразу: тест — когда вся площадка уже «тикает». Первые десять тиков ответ старый:
     * прошлый тест только что отпустил эти же чанки, и они сперва засыпают.
     */
    private static void whenReady(GameTestHelper helper, BlockPos c, Runnable run) {
        helper.runAfterDelay(10, () -> awake(helper, c, run));
    }

    private static void awake(GameTestHelper helper, BlockPos c, Runnable run) {
        ServerLevel level = helper.getLevel();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) if (!level.isPositionEntityTicking(c.offset(x * 17, 0, z * 17))) {
            helper.runAfterDelay(2, () -> awake(helper, c, run));
            return;
        }
        run.run();
    }

    /** Королева без ИИ: удары начинает тест, а {@code tick} их доводит. */
    private static HiveQueen queen(ServerLevel level, BlockPos c, double x, double y, double z) {
        HiveQueen q = Reg.HIVE_QUEEN.get().create(level);
        q.setNoAi(true);
        q.moveTo(c.getX() + 0.5 + x, c.getY() + y, c.getZ() + 0.5 + z, 0, 0);
        q.yBodyRot = 0;
        q.setArena(c, null);
        level.addFreshEntity(q);
        return q;
    }

    private static Mob husk(ServerLevel level, BlockPos c, double x, double z) {
        Mob m = EntityType.HUSK.create(level);
        m.setNoAi(true);
        m.setPersistenceRequired(); // иначе исчезнет: тестовый игрок прошлых проверок стоит дальше 128 блоков
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        m.setHealth(200);
        m.getAttribute(Attributes.ARMOR).setBaseValue(0);
        m.moveTo(c.getX() + 0.5 + x, c.getY(), c.getZ() + 0.5 + z, 0, 0);
        level.addFreshEntity(m);
        return m;
    }

    /** Для сообщения об ошибке: жив ли участник и сколько тиков прожил. */
    private static String state(LivingEntity e) {
        return "; " + e.getType().toShortString() + " тиков " + e.tickCount + (e.isRemoved() ? " убран " + e.getRemovalReason() : "") + " в " + e.position();
    }

    private static float lost(LivingEntity e) {
        return e.getMaxHealth() - e.getHealth();
    }

    private static void finish(GameTestHelper helper, BlockPos c, ServerPlayer... players) {
        ServerLevel level = helper.getLevel();
        level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(34), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        for (ServerPlayer p : players) p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        force(level, c, false);
        helper.succeed();
    }

    private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(at.x, at.y, at.z, 180, 0);
        return p;
    }

    private static void touch(ServerPlayer p, BlockPos at) {
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
    }

    /** Весь путь: улей построен, вход открыт, колокольчик будит, победа даёт скипетр, молочко и запись, молочко запечатывает соту. */
    @GameTest(template = "empty", batch = "hive_whole", timeoutTicks = 600)
    public static void hiveStandsAndQueenWakes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).above(UP);
        force(level, c, true);
        level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(40), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
        whenReady(helper, c, () -> {
            var piece = new GreatHive.HivePiece(c, 0, 4125L);
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-HiveShape.HALF, -HiveShape.BELOW, -HiveShape.HALF), c.offset(HiveShape.HALF, HiveShape.ABOVE, HiveShape.HALF)))
                if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            piece.build(level, piece.getBoundingBox(), RandomSource.create(4125));
            BlockPos cell = c.below();
            helper.assertTrue(level.getBlockState(cell).is(Reg.ROYAL_CELL.get()) && level.getBlockState(cell).getValue(RoyalCellBlock.SEALED), "сота на месте и запечатана");
            for (int i = 0; i < HiveShape.CENSERS; i++) {
                int[] p = HiveShape.censer(i);
                helper.assertTrue(level.getBlockState(piece.at(p[0], 0, p[1])).is(Reg.HIVE_CENSER.get()), "дымарь " + i);
            }
            for (int z = -HiveShape.HALF; z <= -2; z++) for (int x = -1; x <= 1; x++) for (int y = 0; y < 3; y++) {
                var s = level.getBlockState(piece.at(x, y, z));
                helper.assertTrue(s.getCollisionShape(level, piece.at(x, y, z)).isEmpty(), "вход закрыт: " + x + " " + y + " " + z + " — " + s);
            }
            for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) if (Math.hypot(x, z) < 12)
                helper.assertTrue(level.getBlockState(piece.at(x, -1, z)).isFaceSturdy(level, piece.at(x, -1, z), Direction.UP) || x == 0 && z == 0, "дыра в полу: " + x + " " + z);
            int[] chests = {0};
            BlockPos.betweenClosedStream(piece.getBoundingBox()).forEach(p -> {
                if (level.getBlockEntity(p) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity) chests[0]++;
            });
            helper.assertTrue(chests[0] >= 2, "сундуков в кладовых: " + chests[0]);

            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c.offset(0, 0, -5)));
            p.getAbilities().invulnerable = true; // бой тут не проверяется — игрок не должен погибнуть
            ResearchLogic.grant(p, ArcanumMod.rl("basics/great_hive"));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.HONEY_BELL_ITEM.get(), 2));
            touch(p, cell);
            List<HiveQueen> queens = level.getEntitiesOfClass(HiveQueen.class, new AABB(c).inflate(6));
            helper.assertTrue(queens.size() == 1, "Королева вышла: " + queens.size());
            HiveQueen q = queens.get(0);
            helper.assertTrue(!level.getBlockState(cell).getValue(RoyalCellBlock.SEALED) && q.arising(), "сота вскрыта, идёт сцена появления");
            q.hurt(level.damageSources().playerAttack(p), 20);
            helper.assertTrue(q.getHealth() == q.getMaxHealth(), "пока поднимается — неуязвима");
            touch(p, cell);
            helper.assertTrue(level.getEntitiesOfClass(HiveQueen.class, new AABB(c).inflate(6)).size() == 1, "вторую не разбудить");
            helper.runAfterDelay(90, () -> {
                helper.assertTrue(!q.arising() && q.getY() > c.getY() + 0.3, "поднялась и парит: " + (q.getY() - c.getY()));
                q.swarm(level);
                helper.assertTrue(!q.guards(level).isEmpty(), "стражи пришли");
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                q.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
                helper.assertTrue(q.isDeadOrDying(), "повержена");
                helper.assertTrue(q.guards(level).isEmpty(), "стражи разлетелись");
                helper.assertTrue(PlayerKnowledge.of(p).isDone(HiveQueen.PASSED), "запись «Королева Улья»");
                var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(c).inflate(12));
                helper.assertTrue(drops.stream().anyMatch(e -> e.getItem().is(Reg.SWARM_SCEPTER.get())), "скипетр");
                helper.assertTrue(drops.stream().filter(e -> e.getItem().is(Reg.ROYAL_JELLY.get())).mapToInt(e -> e.getItem().getCount()).sum() >= 2, "царское молочко");
                helper.assertTrue(level.getBlockEntity(cell) instanceof RoyalCellBlockEntity be && be.beaten(), "сота знает о победе");
            });
            helper.runAfterDelay(200, () -> {
                helper.assertTrue(q.isRemoved(), "сцена гибели кончилась");
                helper.assertTrue(!level.getBlockState(cell).getValue(RoyalCellBlock.SEALED), "сама после победы не запечатывается");
                p.moveTo(c.getX() + 0.5, c.getY(), c.getZ() - 4.5, 0, 0);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.ROYAL_JELLY.get(), 1));
                touch(p, cell);
                helper.assertTrue(level.getBlockState(cell).getValue(RoyalCellBlock.SEALED) && p.getMainHandItem().isEmpty(), "молочко запечатало соту");
                finish(helper, c, p);
            });
        });
    }

    /** Укол достаёт только того, кто впереди; пике бьёт по метке, волна — вокруг, на полу остаётся мёд. */
    @GameTest(template = "empty", batch = "hive_strikes", timeoutTicks = 360)
    public static void queenStingsAndDives(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            HiveQueen q = queen(level, c, 0, 0.6, 0);
            Mob front = husk(level, c, 0, 2.6), back = husk(level, c, 0, -3), far = husk(level, c, 10, 5);
            q.jab(level);
            helper.runAfterDelay(20, () -> {
                helper.assertTrue(lost(front) > 0 && front.hasEffect(MobEffects.POISON) || front.getType().is(net.minecraft.tags.EntityTypeTags.UNDEAD) && lost(front) > 0, "укол впереди: " + lost(front) + state(q) + state(front));
                helper.assertTrue(lost(back) == 0 && lost(far) == 0, "сзади и вдали — цел");
                front.discard();
                back.moveTo(far.getX() + 4.5, c.getY(), far.getZ(), 0, 0);
                q.begin(level, HiveMath.Move.DIVE, far);
                helper.assertTrue(q.diving(), "взлетела");
            });
            int hit = 20 + HiveMath.DIVE_RISE + HiveMath.DIVE_AIM + HiveMath.DIVE_FALL;
            helper.runAfterDelay(hit - 3, () -> helper.assertTrue(lost(far) == 0, "до удара есть время уйти"));
            helper.runAfterDelay(hit + 4, () -> {
                helper.assertTrue(lost(far) >= HiveMath.DIVE_DAMAGE * 0.9f, "под жалом: " + lost(far));
                helper.assertTrue(q.position().distanceTo(far.position()) < 4, "ударила по метке");
            });
            helper.runAfterDelay(hit + 20, () -> {
                helper.assertTrue(lost(back) >= HiveMath.DIVE_WAVE_DAMAGE * 0.9f && lost(back) < HiveMath.DIVE_DAMAGE * 0.9f, "волна слабее удара: " + lost(back));
                long film = BlockPos.betweenClosedStream(c.offset(5, 0, 0), c.offset(16, 0, 10)).filter(p -> level.getBlockState(p).is(Reg.HONEY_FILM.get())).count();
                helper.assertTrue(film >= 1, "на полу мёд: " + film);
                finish(helper, c);
            });
        });
    }

    /** «Танец сот»: горящая ячейка бьёт, соседняя безопасная — нет; за столбом вихрь не достаёт. */
    @GameTest(template = "empty", batch = "hive_comb", timeoutTicks = 320)
    public static void combLeavesSafeCellAndPillarsShelter(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            HiveQueen q = queen(level, c, 0, HiveMath.HOVER, 0);
            double[] a = HiveMath.centre(1, 0), b = HiveMath.centre(-1, 0);
            int safe = HiveMath.tint(-1, 0);
            helper.assertTrue(HiveMath.burns(1, 0, safe, 0) && !HiveMath.burns(-1, 0, safe, 0), "ячейки разных красок");
            Mob hot = husk(level, c, a[0], a[1]), cool = husk(level, c, b[0], b[1]);
            q.burst(level, safe, 0);
            helper.assertTrue(lost(hot) >= HiveMath.COMB_DAMAGE * 0.9f && lost(cool) == 0, "первая волна: " + lost(hot) + " / " + lost(cool));
            hot.discard();
            q.burst(level, safe, 1);
            helper.assertTrue(lost(cool) > 0, "вторая волна бьёт туда, где было безопасно");
            cool.discard();
            for (int y = 0; y < 4; y++) level.setBlockAndUpdate(c.offset(6, y, 0), Blocks.SMOOTH_STONE.defaultBlockState());
            Mob open = husk(level, c, 0, 8), hidden = husk(level, c, 8, 0);
            open.setNoAi(false);
            hidden.setNoAi(false);
            Vec3 from = q.position().add(0, 1.4, 0);
            helper.assertTrue(q.sheltered(level, from, hidden) && !q.sheltered(level, from, open), "столб закрывает");
            open.targetSelector.removeAllGoals(g -> true);
            open.goalSelector.removeAllGoals(g -> true);
            hidden.targetSelector.removeAllGoals(g -> true);
            hidden.goalSelector.removeAllGoals(g -> true);
            double z0 = open.getZ(), x0 = hidden.getX();
            q.gale(level);
            helper.runAfterDelay(50, () -> {
                helper.assertTrue(open.getZ() - z0 > 1.5, "вихрь толкает: " + (open.getZ() - z0) + state(q) + state(open));
                helper.assertTrue(Math.abs(hidden.getX() - x0) < 0.4, "за столбом стоит: " + (hidden.getX() - x0));
                finish(helper, c);
            });
        });
    }

    /** Покров вчетверо смягчает урон, в дыму тает и лопается — Королева оглушена, удары по ней больнее; стражи в дыму спят. */
    @GameTest(template = "empty", batch = "hive_wax", timeoutTicks = 460)
    public static void smokeMeltsWaxAndLullsGuards(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            HiveQueen q = queen(level, c, 0, 0.6, 1.5);
            q.setShell(true);
            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c.offset(0, 0, -6)));
            p.getAbilities().invulnerable = true;
            float full = q.getHealth();
            q.hurt(level.damageSources().playerAttack(p), 20);
            float waxed = full - q.getHealth();
            helper.assertTrue(waxed > 0 && waxed < 6, "сквозь покров: " + waxed);
            level.setBlockAndUpdate(c, Reg.HIVE_CENSER.get().defaultBlockState());
            helper.assertTrue(HiveCenserBlock.light(level, c) && !HiveCenserBlock.light(level, c), "дымарь горит, второй раз не раздуть");
            HiveGuard near = Reg.HIVE_GUARD.get().create(level), off = Reg.HIVE_GUARD.get().create(level);
            for (HiveGuard g : new HiveGuard[]{near, off}) {
                g.setQueen(q);
                g.moveTo(c.getX() + 0.5 + (g == near ? 1.5 : 11), c.getY() + 1, c.getZ() + 0.5, 0, 0);
                level.addFreshEntity(g);
            }
            helper.runAfterDelay(12, () -> {
                helper.assertTrue(near.asleep() && !off.asleep(), "в дыму спит, вдали — нет");
                helper.assertTrue(q.melt() > 0 && q.shell(), "покров тает: " + q.melt());
                near.hurt(level.damageSources().playerAttack(p), 1);
                helper.assertTrue(!near.asleep(), "удар будит");
            });
            helper.runAfterDelay(HiveMath.SHELL_MELT + 8, () -> {
                helper.assertTrue(!q.shell() && q.stunned(), "покров лопнул, Королева оглушена");
                float was = q.getHealth();
                q.invulnerableTime = 0;
                q.hurt(level.damageSources().playerAttack(p), 20);
                float open = was - q.getHealth();
                helper.assertTrue(open > waxed * 5, "по оглушённой: " + open + " против " + waxed);
            });
            helper.runAfterDelay(HiveMath.SHELL_MELT + HiveMath.STAGGER + 20, () -> {
                helper.assertTrue(!q.stunned(), "очнулась");
                finish(helper, c, p);
            });
        });
    }

    /** Буря роя: у стен больно, в середине — нет, а в конце Королева бьёт в саму середину. */
    @GameTest(template = "empty", batch = "hive_storm", timeoutTicks = 400)
    public static void stormClosesIn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            HiveQueen q = queen(level, c, 0, HiveMath.HOVER, 0);
            Mob rim = husk(level, c, 13, 0), ring = husk(level, c, 0, 3.6), mid = husk(level, c, 0.5, -0.8);
            q.storm(level);
            helper.runAfterDelay(HiveMath.STORM_WARN - 2, () -> helper.assertTrue(lost(rim) == 0, "сначала предупреждение"));
            helper.runAfterDelay(HiveMath.STORM_TICKS - 2, () -> {
                helper.assertTrue(lost(rim) >= HiveMath.STORM_DAMAGE * 1.5f, "в рое больно: " + lost(rim));
                helper.assertTrue(lost(ring) == 0 && lost(mid) == 0, "внутри кольца цело");
            });
            helper.runAfterDelay(HiveMath.STORM_TICKS + HiveMath.DIVE_RISE + HiveMath.DIVE_AIM + HiveMath.DIVE_FALL + 5, () -> {
                helper.assertTrue(lost(mid) >= HiveMath.DIVE_DAMAGE * 0.9f, "удар в середину: " + lost(mid));
                helper.assertTrue(lost(ring) <= HiveMath.DIVE_WAVE_DAMAGE + 0.5f, "у кольца — только волна: " + lost(ring));
                finish(helper, c);
            });
        });
    }

    /** Рой скипетра жалит того, на кого смотрит игрок, и сам исчезает; без врагов заряд цел. */
    @GameTest(template = "empty", batch = "hive_scepter", timeoutTicks = 440)
    public static void scepterSwarmStings(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c.offset(0, 0, 4)));
            helper.assertTrue(BossTrophies.swarm(level, p).isEmpty(), "никого нет — рой не вылетает");
            Mob prey = husk(level, c, 0, -3);
            var bees = BossTrophies.swarm(level, p);
            helper.assertTrue(bees.size() == BossTrophies.BEES && bees.stream().allMatch(b -> b.getTarget() == prey), "пчёлы летят к врагу");
            helper.runAfterDelay(BossTrophies.BEE_LIFE + 5, () -> {
                helper.assertTrue(lost(prey) > 0, "ужалили: " + lost(prey));
                helper.assertTrue(bees.stream().allMatch(Entity::isRemoved), "рой растаял");
                finish(helper, c, p);
            });
        });
    }

    /** Пятно мёда: ложится на крепкий пол, высыхает само, без опоры пропадает. */
    @GameTest(template = "empty", batch = "hive_film", timeoutTicks = 580)
    public static void honeyFilmDries(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            helper.assertTrue(HoneyFilmBlock.place(level, c) && !HoneyFilmBlock.place(level, c), "пятно одно на клетку");
            helper.assertTrue(!HoneyFilmBlock.place(level, c.above(3)), "в воздухе не держится");
            helper.assertTrue(HoneyFilmBlock.place(level, c.east()), "рядом — можно");
            helper.assertTrue(!level.getBlockState(c).equals(level.getBlockState(c.east())), "соседние пятна на разной высоте");
            level.setBlockAndUpdate(c.east().below(), Blocks.AIR.defaultBlockState());
            helper.assertTrue(level.getBlockState(c.east()).isAir(), "без пола пропало");
            helper.runAfterDelay(HoneyFilmBlock.LIFE_MAX + 5, () -> {
                helper.assertTrue(level.getBlockState(c).isAir(), "высохло");
                finish(helper, c);
            });
        });
    }
}
