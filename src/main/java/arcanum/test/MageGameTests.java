package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.boss.BossStage;
import arcanum.boss.MadMage;
import arcanum.boss.MageDouble;
import arcanum.boss.PageBlade;
import arcanum.boss.SigilTheft;
import arcanum.boss.logic.MageMath;
import arcanum.core.Reg;
import arcanum.gear.MadGrimoireItem;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.Casting;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts.Sigil;
import arcanum.warp.Warp;
import arcanum.world.PlacesOfPower;
import arcanum.world.places.MadLecternBlock;
import arcanum.world.places.logic.CryptMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Безумный маг и его Склеп (п. 4.140): от входа до пюпитра можно дойти, пыль будит мага, победа и новая книга; кража печати и
 * три способа порвать нить, страницы, руны, ловушка скачка, двойники, Хоровод, заклинания и трофейный гримуар.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class MageGameTests {
    private MageGameTests() {}

    private static final int UP = 60;

    private static void force(ServerLevel level, BlockPos at, int r) {
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) ArcanumGameTests.hold(level, (at.getX() >> 4) + x, (at.getZ() >> 4) + z, true);
    }

    /** Ровная каменная арена радиуса 17 в небе. */
    private static BlockPos yard(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).above(UP);
        force(level, c, 2);
        clear(level, c);
        for (int x = -17; x <= 17; x++) for (int z = -17; z <= 17; z++) {
            level.setBlock(c.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 2);
            for (int y = 0; y <= 12; y++) if (!level.getBlockState(c.offset(x, y, z)).isAir()) level.setBlock(c.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
        }
        return c;
    }

    private static void clear(ServerLevel level, BlockPos c) {
        level.getEntitiesOfClass(Entity.class, new AABB(c).inflate(50), e -> !(e instanceof ServerPlayer)).forEach(Entity::discard);
    }

    /** Свежие чанки оживают не сразу: тест — когда вся площадка уже «тикает» (см. HiveGameTests). */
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

    /** Маг без ИИ: удары начинает тест, а {@code tick} их доводит. */
    private static MadMage mage(ServerLevel level, BlockPos c, double x, double z) {
        MadMage m = Reg.MAD_MAGE.get().create(level);
        m.setNoAi(true);
        m.moveTo(c.getX() + 0.5 + x, c.getY() + 0.35, c.getZ() + 0.5 + z, 0, 0);
        m.yBodyRot = 0;
        m.setArena(c, null);
        level.addFreshEntity(m);
        return m;
    }

    private static Mob husk(ServerLevel level, BlockPos c, double x, double z) {
        Mob m = EntityType.HUSK.create(level);
        m.setNoAi(true);
        m.setPersistenceRequired();
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        m.setHealth(200);
        m.getAttribute(Attributes.ARMOR).setBaseValue(0);
        m.moveTo(c.getX() + 0.5 + x, c.getY(), c.getZ() + 0.5 + z, 0, 0);
        level.addFreshEntity(m);
        return m;
    }

    private static float lost(LivingEntity e) {
        return e.getMaxHealth() - e.getHealth();
    }

    private static ServerPlayer player(GameTestHelper helper, Vec3 at, Sigil sigil) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.getAbilities().invulnerable = true; // бой проверяется на кадаврах — игрок не должен погибнуть
        p.moveTo(at.x, at.y, at.z, 180, 0);
        if (sigil != null) p.setItemInHand(InteractionHand.MAIN_HAND, staff(sigil));
        return p;
    }

    /** Стальной посох с одной печатью и полным запасом. */
    private static ItemStack staff(Sigil sigil) {
        ItemStack s = new ItemStack(Reg.STAFF.get());
        StaffData d = StaffItem.data(s).withSigil(sigil);
        StaffItem.setData(s, d.withEther(d.capacity()));
        return s;
    }

    private static void finish(GameTestHelper helper, BlockPos c, ServerPlayer... players) {
        clear(helper.getLevel(), c);
        for (ServerPlayer p : players) p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        helper.succeed();
    }

    private static void touch(ServerPlayer p, BlockPos at) {
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
    }

    // ---------- Склеп ----------

    /** Клетка, где помещаются ноги: пусто, ступень или плита. */
    private static boolean feet(ServerLevel level, BlockPos p) {
        var s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() || s.getBlock() instanceof StairBlock || s.getBlock() instanceof SlabBlock || s.getCollisionShape(level, p).max(Direction.Axis.Y) <= 0.5;
    }

    private static boolean open(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    private static boolean stand(ServerLevel level, BlockPos p) {
        return feet(level, p) && open(level, p.above()) && (!open(level, p) || !open(level, p.below()));
    }

    /** Все клетки, куда можно дойти пешком туда и обратно (шаг вверх и вниз — один блок). */
    private static Set<BlockPos> walk(ServerLevel level, BlockPos from) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        next.add(from);
        seen.add(from);
        while (!next.isEmpty() && seen.size() < 20000) {
            BlockPos p = next.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) for (int dy = -1; dy <= 1; dy++) {
                BlockPos q = p.relative(d).above(dy);
                if (seen.contains(q) || !stand(level, q)) continue;
                if (dy > 0 && !open(level, p.above(2)) || dy < 0 && !open(level, q.above(2))) continue;
                seen.add(q);
                next.add(q);
            }
        }
        return seen;
    }

    /** Весь путь: Склеп построен и проходим, пыль будит мага, победа даёт трофей и запись, книга с пером возвращает гримуар. */
    @GameTest(template = "empty", batch = "mage_whole", timeoutTicks = 900)
    public static void cryptStandsAndMageWakes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(new BlockPos(2, 1, 2)).above(UP);
        force(level, c, 4);
        clear(level, c);
        whenReady(helper, c, () -> {
            var piece = new PlacesOfPower.MagicPiece(PlacesOfPower.Kind.CRYPT, c, 0, 4140L);
            piece.build(level, piece.getBoundingBox(), RandomSource.create(4140));
            int f = -CryptMath.DEPTH + 1, h = CryptMath.HALL_Z;
            BlockPos lectern = piece.at(0, f, h);
            helper.assertTrue(level.getBlockState(lectern).is(Reg.MAD_LECTERN.get()) && level.getBlockState(lectern).getValue(MadLecternBlock.BOOK), "пюпитр с книгой: " + level.getBlockState(lectern));
            for (int x = -11; x <= 11; x++) for (int z = -11; z <= 11; z++) if (Math.hypot(x, z) < 11) {
                BlockPos p = piece.at(x, f - 1, h + z);
                helper.assertTrue(!open(level, p) || level.getBlockState(p).is(Reg.TRAP_RUNE.get()), "дыра в полу зала: " + x + " " + z + " — " + level.getBlockState(p));
            }
            BlockPos door = piece.at(0, 1, -11);
            for (int y = 3; y >= -2 && !stand(level, door); y--) door = piece.at(0, y, -11);
            helper.assertTrue(stand(level, door), "у входа негде стоять");
            Set<BlockPos> way = walk(level, door);
            int low = way.stream().mapToInt(BlockPos::getY).min().orElse(0) - c.getY();
            helper.assertTrue(way.contains(piece.at(0, f, h - 2)), "от входа до пюпитра не дойти: клеток " + way.size() + ", ниже всего " + low + " из " + f);
            int chests = 0;
            for (BlockPos p : BlockPos.betweenClosed(piece.at(-15, f, 0), piece.at(15, f + 2, CryptMath.BACK))) {
                if (!(level.getBlockEntity(p) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity)) continue;
                chests++;
                boolean near = false;
                for (Direction d : Direction.Plane.HORIZONTAL) near |= way.contains(p.relative(d));
                helper.assertTrue(near, "к сундуку не подойти: " + p.subtract(c));
            }
            helper.assertTrue(chests == 3, "сундуков " + chests);

            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(piece.at(0, f, h - 6)), null);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.INSIGHT_DUST.get(), 2));
            touch(p, lectern);
            List<MadMage> mages = level.getEntitiesOfClass(MadMage.class, new AABB(lectern).inflate(5));
            helper.assertTrue(mages.size() == 1, "маг вышел из книги: " + mages.size());
            MadMage m = mages.get(0);
            m.setNoAi(true);
            helper.assertTrue(p.getMainHandItem().getCount() == 1, "пыль потрачена");
            helper.assertTrue(level.noCollision(m), "маг застрял в пюпитре");
            helper.assertTrue(!level.getBlockState(lectern).getValue(MadLecternBlock.BOOK), "книга ушла вместе с магом");
            helper.assertTrue(!m.hurt(level.damageSources().playerAttack(p), 20), "пока соткётся — неуязвим");
            touch(p, lectern);
            helper.assertTrue(level.getEntitiesOfClass(MadMage.class, new AABB(lectern).inflate(5)).size() == 1, "второго не разбудить");
            helper.runAfterDelay(BossStage.ARISE.get("mad_mage") + 5, () -> {
                helper.assertTrue(m.isAlive() && m.arrival() != 2, "маг соткался");
                m.setHealth(1);
                m.hurt(level.damageSources().playerAttack(p), 50);
                helper.assertTrue(m.isDeadOrDying(), "маг повержен");
                List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(lectern).inflate(8));
                helper.assertTrue(drops.stream().anyMatch(e -> e.getItem().is(Reg.MADMAN_GRIMOIRE.get())) && drops.stream().anyMatch(e -> e.getItem().is(Reg.FORBIDDEN_SCROLL.get())), "трофей и свиток: " + drops);
                helper.assertTrue(PlayerKnowledge.of(p).isDone(MadMage.PASSED), "запись «Безумный маг»");
                helper.runAfterDelay(260, () -> { // дольше, чем пюпитр ждёт пропавшего мага
                    helper.assertTrue(!level.getBlockState(lectern).getValue(MadLecternBlock.BOOK), "после победы пюпитр пуст");
                    p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WRITABLE_BOOK));
                    touch(p, lectern);
                    helper.assertTrue(level.getBlockState(lectern).getValue(MadLecternBlock.BOOK) && p.getMainHandItem().isEmpty(), "новая книга легла на пюпитр");
                    for (BlockPos q : BlockPos.betweenClosed(piece.at(-16, -27, -14), piece.at(16, 16, 43))) if (!level.getBlockState(q).isAir()) level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
                    finish(helper, c, p);
                });
            });
        });
    }

    // ---------- кража печати ----------

    /** Нить дотянулась — печать молчит, маг держит её карту; оглушили — вернулась. */
    @GameTest(template = "empty", batch = "mage_theft", timeoutTicks = 300)
    public static void theftSilencesSigilUntilStagger(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c.offset(0, 0, 7)), Sigil.FROST_LANCE);
            helper.assertTrue(SigilTheft.target(p) == Sigil.FROST_LANCE, "есть что красть");
            m.theft(level, p);
            helper.assertTrue(m.stealing(), "нить натянута");
            helper.runAfterDelay(MageMath.THEFT_TICKS + 3, () -> {
                helper.assertTrue(!m.stealing() && !m.stunned() && m.card(0) == Sigil.FROST_LANCE, "карта у мага: " + m.card(0));
                helper.assertTrue(SigilTheft.locked(p, Sigil.FROST_LANCE) && !SigilTheft.locked(p, Sigil.METEOR), "молчит только украденная");
                helper.assertTrue(StaffItem.data(p.getMainHandItem()).activeSigil() == Sigil.FROST_LANCE, "сама печать осталась в посохе");
                helper.assertTrue(!Casting.cast(p, p.getMainHandItem()), "украденной печатью не ударить");
                helper.assertTrue(SigilTheft.target(p) == null, "дважды не украсть");
                m.stagger(level);
                helper.assertTrue(m.stunned() && m.card(0) == null && !SigilTheft.locked(p, Sigil.FROST_LANCE), "оглушили — печать вернулась");
                helper.assertTrue(Casting.cast(p, p.getMainHandItem()), "и снова работает");
                float before = m.getHealth();
                m.invulnerableTime = 0;
                m.hurt(level.damageSources().magic(), 10);
                helper.assertTrue(Math.abs(before - m.getHealth() - 10 * MageMath.STAGGER_FACTOR) < 0.2, "по оглушённому больнее: " + (before - m.getHealth()));
                helper.runAfterDelay(MageMath.STAGGER + 2, () -> {
                    helper.assertTrue(!m.stunned(), "очнулся");
                    finish(helper, c, p);
                });
            });
        });
    }

    /** Нить рвётся за столбом, на расстоянии и от урона — и каждый раз маг оглушён, а печать цела. */
    @GameTest(template = "empty", batch = "mage_thread", timeoutTicks = 400)
    public static void threadBreaksThreeWays(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c.offset(0, 0, 7)), Sigil.METEOR);
            m.theft(level, p);
            helper.runAfterDelay(6, () -> {
                helper.assertTrue(m.stealing(), "без причины не рвётся");
                for (int x = -3; x <= 3; x++) for (int y = 0; y < 5; y++) level.setBlock(c.offset(x, y, 4), Blocks.STONE.defaultBlockState(), 2);
                helper.runAfterDelay(MageMath.THEFT_BLIND + 3, () -> {
                    helper.assertTrue(!m.stealing() && m.stunned() && !SigilTheft.locked(p, Sigil.METEOR), "столб рвёт нить");
                    for (int x = -3; x <= 3; x++) for (int y = 0; y < 5; y++) level.setBlock(c.offset(x, y, 4), Blocks.AIR.defaultBlockState(), 2);
                    helper.runAfterDelay(MageMath.STAGGER, () -> {
                        m.setPos(c.getX() + 0.5, c.getY() + 0.35, c.getZ() + 0.5);
                        m.theft(level, p);
                        p.moveTo(c.getX() + 0.5, c.getY(), c.getZ() + 0.5 + MageMath.THEFT_RANGE + 1, 180, 0);
                        helper.runAfterDelay(3, () -> {
                            helper.assertTrue(!m.stealing() && m.stunned(), "расстояние рвёт нить");
                            p.moveTo(c.getX() + 0.5, c.getY(), c.getZ() + 7.5, 180, 0);
                            helper.runAfterDelay(MageMath.STAGGER + 2, () -> {
                                m.theft(level, p);
                                m.invulnerableTime = 0;
                                m.hurt(level.damageSources().magic(), MageMath.THEFT_BREAK + 1);
                                helper.runAfterDelay(3, () -> {
                                    helper.assertTrue(!m.stealing() && m.stunned() && !SigilTheft.locked(p, Sigil.METEOR), "урон рвёт нить");
                                    finish(helper, c, p);
                                });
                            });
                        });
                    });
                });
            });
        });
    }

    // ---------- удары ----------

    /** Страницы режут цель; отбитая летит по взгляду, ранит мага вдвое и разбивает двойника. */
    @GameTest(template = "empty", batch = "mage_pages", timeoutTicks = 300)
    public static void pagesCutAndTurnBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            Mob h = husk(level, c, 0, 8);
            m.pages(level, h);
            helper.runAfterDelay(60, () -> {
                helper.assertTrue(lost(h) >= MageMath.PAGE_DAMAGE, "листопад задел: " + lost(h));
                h.discard();
                ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c.offset(0, 0, 8)), null);
                PageBlade blade = new PageBlade(level, m, p.getEyePosition().add(0, -0.4, -2), new Vec3(0, 0, 1));
                level.addFreshEntity(blade);
                p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, m.position().add(0, 1.3, 0));
                float before = m.getHealth();
                p.attack(blade);
                helper.assertTrue(blade.deflected() && blade.getDeltaMovement().z < 0, "страница летит обратно: " + blade.getDeltaMovement());
                helper.runAfterDelay(20, () -> {
                    float dealt = before - m.getHealth();
                    helper.assertTrue(dealt > MageMath.PAGE_DAMAGE && dealt <= MageMath.PAGE_DAMAGE * 2 + 0.01f, "отбитая ранит мага: " + dealt);
                    finish(helper, c, p);
                });
            });
        });
    }

    /** Руны рвутся под стоящим, скачок уносит мага и оставляет ловушку. */
    @GameTest(template = "empty", batch = "mage_runes", timeoutTicks = 300)
    public static void runesAndBlinkTrap(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            Mob h = husk(level, c, 0, 5);
            m.runes(level, h);
            helper.runAfterDelay(70, () -> {
                helper.assertTrue(lost(h) >= MageMath.RUNE_DAMAGE, "руна под ногами: " + lost(h));
                Mob near = husk(level, c, 2, 0);
                near.setHealth(200);
                Vec3 was = m.position();
                m.blink(level, near);
                helper.runAfterDelay(16, () -> {
                    helper.assertTrue(m.position().distanceTo(near.position()) >= MageMath.BLINK_MIN - 0.3 && level.noCollision(m), "ускользнул: " + m.position().subtract(was));
                    near.moveTo(was.x, c.getY(), was.z, 0, 0);
                    float before = near.getHealth();
                    helper.runAfterDelay(MageMath.TRAP_ARM + 4, () -> {
                        helper.assertTrue(before - near.getHealth() >= MageMath.TRAP_DAMAGE - 0.01f, "ловушка на старом месте: " + (before - near.getHealth()));
                        finish(helper, c);
                    });
                });
            });
        });
    }

    /** Ложный двойник разлетается осколками, удар по настоящему оглушает его и развеивает остальных. */
    @GameTest(template = "empty", batch = "mage_doubles", timeoutTicks = 300)
    public static void doublesShatterAndRealOneFalls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c), null);
            m.doubles(level);
            List<MageDouble> all = m.mirrors(level);
            helper.assertTrue(m.mirrored() && all.size() == MageMath.doubles(1), "двойников " + all.size());
            for (MageDouble d : all) helper.assertTrue(d.position().distanceTo(m.position()) > 3, "стоят порознь");
            MageDouble d = all.get(0);
            Mob h = husk(level, c, d.getX() - c.getX() - 0.5, d.getZ() - c.getZ() + 0.5);
            d.hurt(level.damageSources().playerAttack(p), 1);
            helper.assertTrue(d.isRemoved() && lost(h) >= MageMath.SHATTER_DAMAGE, "осколки ранят стоящего рядом: " + lost(h));
            helper.runAfterDelay(5, () -> {
                helper.assertTrue(m.mirrored() && m.mirrors(level).size() == MageMath.doubles(1) - 1, "остальные стоят: " + m.mirrors(level).size());
                m.invulnerableTime = 0;
                m.hurt(level.damageSources().playerAttack(p), 4);
                helper.assertTrue(m.stunned() && !m.mirrored() && m.mirrors(level).isEmpty(), "нашли настоящего");
                finish(helper, c, p);
            });
        });
    }

    /** Хоровод: на первом ударе цел только тот, кто стоит в первом загоревшемся секторе; середина не спасает. */
    @GameTest(template = "empty", batch = "mage_round", timeoutTicks = 400)
    public static void roundSparesOnlyLitSector(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            m.setPos(c.getX() + 0.5, c.getY() + 4, c.getZ() + 0.5);
            List<Mob> all = new ArrayList<>();
            for (int i = 0; i < MageMath.SECTORS; i++) all.add(husk(level, c, Math.cos(MageMath.angle(i)) * 6, Math.sin(MageMath.angle(i)) * 6));
            Mob mid = husk(level, c, 0.4, 0.4);
            m.round(level);
            int[] order = m.roundOrder();
            helper.assertTrue(order.length == MageMath.steps(0), "шагов " + order.length);
            helper.runAfterDelay(16 + MageMath.beatAt(0, order.length) - 4, () -> {
                for (Mob h : all) helper.assertTrue(lost(h) == 0, "до удара никого не тронул");
                helper.runAfterDelay(8, () -> {
                    for (int i = 0; i < all.size(); i++) helper.assertTrue(lost(all.get(i)) > 0 != (i == order[0]), "сектор " + i + ", безопасный " + order[0] + ": " + lost(all.get(i)));
                    helper.assertTrue(lost(mid) > 0, "середина не спасает");
                    finish(helper, c);
                });
            });
        });
    }

    /** Каждая печать из книги мага доходит до цели. */
    @GameTest(template = "empty", batch = "mage_spells", timeoutTicks = 900)
    public static void everySpellLands(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> spell(helper, level, c, 0));
    }

    private static void spell(GameTestHelper helper, ServerLevel level, BlockPos c, int i) {
        if (i >= MageMath.BOOK.length) {
            finish(helper, c);
            return;
        }
        MadMage m = mage(level, c, 0, 0);
        Mob h = husk(level, c, 0, 6);
        m.spell(level, Sigil.byId(MageMath.BOOK[i]), h);
        helper.runAfterDelay(66, () -> {
            helper.assertTrue(lost(h) >= MageMath.spell(MageMath.BOOK[i]).damage - 0.01f, "печать " + MageMath.BOOK[i] + " не дошла: " + lost(h));
            clear(level, c);
            // шипы уходят в пол сами — ждём, чтобы не мешали следующему
            helper.runAfterDelay(30, () -> spell(helper, level, c, i + 1));
        });
    }

    // ---------- трофей ----------

    /** Гримуар читает печать посоха без эфира, но с Помутнением; без посоха молчит и цены не берёт. */
    @GameTest(template = "empty", batch = "mage_grimoire", timeoutTicks = 200)
    public static void grimoireReadsStaffForFree(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            ServerPlayer p = player(helper, Vec3.atBottomCenterOf(c), null);
            int warp = Warp.of(p).temporary;
            helper.assertTrue(MadGrimoireItem.read(p) == null && Warp.of(p).temporary == warp, "без посоха книга молчит");
            p.setItemInHand(InteractionHand.OFF_HAND, staff(Sigil.FROST_LANCE));
            float ether = StaffItem.data(p.getOffhandItem()).ether();
            helper.assertTrue(MadGrimoireItem.read(p) == Sigil.FROST_LANCE, "прочла печать посоха");
            helper.assertTrue(StaffItem.data(p.getOffhandItem()).ether() == ether, "эфир цел");
            helper.assertTrue(Warp.of(p).temporary == warp + MageMath.GRIMOIRE_WARP, "Помутнение: " + (Warp.of(p).temporary - warp));
            finish(helper, c, p);
        });
    }
}
