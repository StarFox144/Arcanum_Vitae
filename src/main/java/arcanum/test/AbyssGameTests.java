package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.abyss.Abyss;
import arcanum.abyss.AbyssAltarBlock;
import arcanum.abyss.AbyssFoes;
import arcanum.abyss.AbyssMarkBlockEntity;
import arcanum.abyss.AbyssRecord;
import arcanum.abyss.AbyssSealBlock;
import arcanum.abyss.AbyssWellBlock;
import arcanum.abyss.AbyssWellBlockEntity;
import arcanum.abyss.Descent;
import arcanum.abyss.Stage;
import arcanum.abyss.logic.AbyssLayout.Room;
import arcanum.abyss.logic.AbyssMath;
import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.boss.ThresholdGuardian;
import arcanum.core.Reg;
import arcanum.fate.Reweaving;
import arcanum.underside.LossChestBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Бездонный лабиринт (п. 4.145). Измерения из данных в игровых тестах нет, поэтому спуск строится в небе обычного мира. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class AbyssGameTests {
    private AbyssGameTests() {}

    /** Угол площадки: ровно по границе чанка, высоко над чужими постройками. */
    private static BlockPos sky(GameTestHelper helper) {
        BlockPos c = helper.absolutePos(BlockPos.ZERO);
        return new BlockPos((c.getX() & ~15) + 96, c.getY() + 140, c.getZ() & ~15);
    }

    private static void hold(ServerLevel level, BlockPos base, boolean on) {
        for (int pad = 0; pad < 2; pad++) for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++)
            ArcanumGameTests.hold(level, (base.getX() >> 4) + x, (base.getZ() >> 4) + pad * (Descent.PAD_STEP >> 4) + z, on);
    }

    private static Descent open(GameTestHelper helper, BlockPos well, int floor, long seed) {
        ServerLevel level = helper.getLevel();
        BlockPos base = sky(helper);
        Abyss.reset();
        hold(level, base, true);
        Descent d = Abyss.openAt(level, base, GlobalPos.of(level.dimension(), well), floor, seed);
        d.rush();
        return d;
    }

    private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
        return MageGameTests.player(helper, at, null);
    }

    private static void close(GameTestHelper helper, Descent d, ServerPlayer... players) {
        ServerLevel level = helper.getLevel();
        BlockPos base = sky(helper);
        Abyss.drop(d);
        for (ServerPlayer p : players) p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        for (int pad = 0; pad < 2; pad++) for (BlockPos p : BlockPos.betweenClosed(base.offset(0, -6, pad * Descent.PAD_STEP), base.offset(79, 31, pad * Descent.PAD_STEP + 79)))
            if (!level.getBlockState(p).isAir()) {
                level.removeBlockEntity(p);
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
            }
        hold(level, base, false);
        helper.succeed();
    }

    /** Ждать условия, проверяя раз в два тика. */
    private static void until(GameTestHelper helper, BooleanSupplier ready, Runnable then) {
        if (ready.getAsBoolean()) then.run();
        else helper.runAfterDelay(2, () -> until(helper, ready, then));
    }

    private static void ticking(GameTestHelper helper, Descent d, Runnable then) {
        ServerLevel level = helper.getLevel();
        BlockPos o = d.stage().cell(0);
        until(helper, () -> {
            for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) if (!level.isPositionEntityTicking(o.offset(x * 16 + 8, 0, z * 16 + 8))) return false;
            return true;
        }, then);
    }

    private static Vec3 floorOf(Stage s, int cell, double x, double z) {
        return Vec3.atLowerCornerOf(s.cell(cell)).add(x, 1, z);
    }

    private static int count(ServerPlayer p, Item item) {
        return p.getInventory().countItem(item);
    }

    private static List<Mob> foes(ServerLevel level, AABB in) {
        return level.getEntitiesOfClass(Mob.class, in, m -> m.isAlive() && m.getTags().contains(AbyssFoes.TAG));
    }

    /** Шесть видов этажей: от входа пешком доходишь до каждой комнаты, печати, сундука, алтаря и люка — и обратно. */
    @GameTest(template = "empty", batch = "abyss_walk", timeoutTicks = 400)
    public static void abyssFloorsAreWalkable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int[] floors = {1, 3, 6, 8, 11, 13, 16, 18, 21, 24, 26, 28};
        walk(helper, level, floors, 0);
    }

    private static void walk(GameTestHelper helper, ServerLevel level, int[] floors, int k) {
        Descent d = open(helper, helper.absolutePos(BlockPos.ZERO), floors[k], 900 + k);
        Stage s = d.stage();
        String at = "этаж " + s.floor + " (" + s.theme.id + ")";
        BlockPos start = null;
        BlockPos in = s.cell(s.layout.entrance());
        for (BlockPos p : BlockPos.betweenClosed(in.offset(5, 1, 5), in.offset(10, 2, 10))) if (start == null && level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) start = p.immutable();
        helper.assertTrue(start != null, at + ": у входа негде встать");
        Set<BlockPos> seen = MageGameTests.walk(level, start);
        for (int i = 0; i < s.layout.count(); i++) {
            Room room = s.layout.room(i);
            BlockPos c = s.cell(i);
            long inside = seen.stream().filter(p -> p.getX() > c.getX() && p.getX() < c.getX() + 15 && p.getZ() > c.getZ() && p.getZ() < c.getZ() + 15).count();
            helper.assertTrue(inside > 25, at + ": комната " + room + " почти недоступна: " + inside);
            BlockPos aim = switch (room) {
                case SEAL -> s.seal(i);
                case TREASURE -> c.offset(7, 2, 7);
                default -> null;
            };
            if (aim != null) helper.assertTrue(seen.stream().anyMatch(p -> p.distSqr(aim) <= 9), at + ": к середине " + room + " не подойти");
            if (room == Room.TREASURE) helper.assertTrue(level.getBlockEntity(aim) instanceof RandomizableContainerBlockEntity b && b.getLootTable() != null, at + ": в сокровищнице сундук с добычей");
            if (room == Room.EXIT) helper.assertTrue(seen.stream().anyMatch(p -> p.distSqr(c.offset(7, 1, 7)) <= 12), at + ": к люку не подойти");
            if (room == Room.SHRINE) {
                int altars = 0;
                for (BlockPos p : BlockPos.betweenClosed(c.offset(1, 1, 1), c.offset(14, 3, 14))) if (level.getBlockState(p).getBlock() instanceof AbyssAltarBlock) {
                    altars++;
                    BlockPos a = p.immutable();
                    helper.assertTrue(seen.stream().anyMatch(q -> q.distSqr(a) <= 5), at + ": к алтарю не подойти");
                    helper.assertTrue(level.getBlockEntity(p) instanceof AbyssMarkBlockEntity be && be.boon() != null, at + ": алтарь пуст");
                }
                helper.assertTrue(altars == 3, at + ": алтарей " + altars);
            }
        }
        // с этажа не выпасть: под полом и вокруг комнат всё глухо
        for (BlockPos p : seen) helper.assertTrue(s.cellAt(Vec3.atBottomCenterOf(p)) >= 0, at + ": дорога увела за стены в " + p.subtract(s.cell(0)));
        if (k + 1 == floors.length) {
            close(helper, d);
            return;
        }
        Abyss.drop(d);
        helper.runAfterDelay(1, () -> walk(helper, level, floors, k + 1));
    }

    /** Печать: проёмы закрылись, волна вышла, после неё печать сломана, осколки у всех; последняя печать открывает люк вниз. */
    @GameTest(template = "empty", batch = "abyss_seal", timeoutTicks = 900)
    public static void abyssSealOpensWayDown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Descent d = open(helper, helper.absolutePos(BlockPos.ZERO), 1, 5);
        Stage s = d.stage();
        ServerPlayer p = player(helper, s.landing());
        int cell = s.layout.all(Room.SEAL).getFirst();
        ticking(helper, d, () -> {
            Vec3 spot = floorOf(s, cell, 3.5, 8);
            p.moveTo(spot.x, spot.y, spot.z, 0, 0);
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(d.fighting() && level.getBlockState(s.seal(cell)).getValue(AbyssSealBlock.MOOD) == AbyssSealBlock.Mood.ACTIVE, "печать проснулась");
                helper.assertTrue(foes(level, s.room(cell)).isEmpty(), "сначала предупреждение, враги — потом");
            });
            until(helper, () -> !foes(level, s.room(cell).inflate(2)).isEmpty(), () -> {
                int shut = 0;
                for (BlockPos g : BlockPos.betweenClosed(s.cell(cell), s.cell(cell).offset(15, 4, 15))) if (level.getBlockState(g).is(Reg.ABYSS_VEIL.get())) shut++;
                helper.assertTrue(shut >= 16, "проёмы закрыты: " + shut);
                List<Mob> foes = foes(level, s.room(cell).inflate(2));
                helper.assertTrue(foes.size() >= AbyssMath.crowd(1, 1, false), "вышла вся волна: " + foes.size());
                helper.assertTrue(count(p, Reg.ABYSS_SHARD.get()) == 0, "осколки — только за победу");
                foes.forEach(Entity::kill);
                until(helper, () -> !d.fighting() || !foes(level, s.room(cell).inflate(6)).isEmpty() && sweep(level, s, cell), () -> {
                    helper.assertTrue(level.getBlockState(s.seal(cell)).getValue(AbyssSealBlock.MOOD) == AbyssSealBlock.Mood.BROKEN, "печать сломана");
                    helper.assertTrue(count(p, Reg.ABYSS_SHARD.get()) == AbyssMath.shards(1, 0), "осколок за печать: " + count(p, Reg.ABYSS_SHARD.get()));
                    for (BlockPos g : BlockPos.betweenClosed(s.cell(cell), s.cell(cell).offset(15, 4, 15))) helper.assertTrue(!level.getBlockState(g).is(Reg.ABYSS_VEIL.get()), "проёмы открыты");
                    d.breakSeals();
                    BlockPos hatch = s.cell(s.layout.exit()).offset(7, 0, 7);
                    helper.assertTrue(!level.getBlockState(hatch).isAir(), "люк ждёт, пока достроится следующий этаж");
                    until(helper, () -> level.getBlockState(hatch).isAir(), () -> {
                        p.moveTo(hatch.getX() + 1, hatch.getY() - 3.2, hatch.getZ() + 1, 0, 0);
                        until(helper, () -> d.floor() == 2, () -> {
                            helper.assertTrue(d.stage().cellAt(p.position()) == d.stage().layout.entrance(), "игрок у входа второго этажа");
                            helper.assertTrue(AbyssRecord.of(p).best() == 2, "запись: глубже всего — второй");
                            close(helper, d, p);
                        });
                    });
                });
            });
        });
    }

    private static boolean sweep(ServerLevel level, Stage s, int cell) {
        foes(level, s.room(cell).inflate(6)).forEach(Entity::kill); // слизь делится — добить осколки
        return false;
    }

    /** Ушли из боя — печать снова спит, врагов нет, проёмы открыты. */
    @GameTest(template = "empty", batch = "abyss_flee", timeoutTicks = 400)
    public static void abyssFightEndsWithoutPlayers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Descent d = open(helper, helper.absolutePos(BlockPos.ZERO), 2, 6);
        Stage s = d.stage();
        ServerPlayer p = player(helper, s.landing());
        int cell = s.layout.all(Room.SEAL).getFirst();
        ticking(helper, d, () -> {
            Vec3 spot = floorOf(s, cell, 3.5, 8);
            p.moveTo(spot.x, spot.y, spot.z, 0, 0);
            until(helper, () -> !foes(level, s.room(cell).inflate(2)).isEmpty(), () -> {
                Vec3 away = floorOf(s, s.layout.entrance(), 4.5, 4.5);
                p.moveTo(away.x, away.y, away.z, 0, 0);
                until(helper, () -> !d.fighting(), () -> {
                    helper.assertTrue(level.getBlockState(s.seal(cell)).getValue(AbyssSealBlock.MOOD) == AbyssSealBlock.Mood.SLEEPING, "печать снова спит");
                    helper.assertTrue(foes(level, s.room(cell)).isEmpty(), "враги ушли");
                    for (BlockPos g : BlockPos.betweenClosed(s.cell(cell), s.cell(cell).offset(15, 4, 15))) helper.assertTrue(!level.getBlockState(g).is(Reg.ABYSS_VEIL.get()), "проёмы открыты");
                    close(helper, d, p);
                });
            });
        });
    }

    /** Дары: один на выбор, действуют сразу, кончаются со спуском; спуск переживает сохранение. */
    @GameTest(template = "empty", batch = "abyss_boon", timeoutTicks = 400)
    public static void abyssBoonsLastOneDescent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Descent d = open(helper, helper.absolutePos(BlockPos.ZERO), 1, 11);
        Stage s = d.stage();
        int cell = s.layout.all(Room.SHRINE).getFirst();
        Vec3 spot = floorOf(s, cell, 2.5, 12.5);
        ServerPlayer p = player(helper, spot);
        ticking(helper, d, () -> {
            BlockPos altar = null;
            for (BlockPos q : BlockPos.betweenClosed(s.cell(cell).offset(1, 1, 1), s.cell(cell).offset(14, 3, 14))) if (altar == null && level.getBlockState(q).getBlock() instanceof AbyssAltarBlock) altar = q.immutable();
            Boon b = ((AbyssMarkBlockEntity) level.getBlockEntity(altar)).boon();
            use(p, altar);
            helper.assertTrue(d.boon(b) == 1, "дар " + b.id + " взят");
            helper.assertTrue(((AbyssMarkBlockEntity) level.getBlockEntity(altar)).boon() == null, "алтари опустели");
            use(p, altar);
            int all = 0;
            for (Boon x : Boon.values()) all += d.boon(x);
            helper.assertTrue(all == 1, "второй раз не дают: " + all);
            float drained = 1;
            for (int i = 0; i < d.boon(Boon.THRIFT); i++) drained *= 0.88f;
            helper.assertTrue(Math.abs(Abyss.costFactor(p) - drained) < 0.01, "цена печатей: " + Abyss.costFactor(p));
            helper.assertTrue(Math.abs(p.getMaxHealth() - 20 - 4 * d.boon(Boon.VIGOR)) < 0.01, "здоровье: " + p.getMaxHealth());
            close(helper, d, p);
            helper.assertTrue(Abyss.of(p) == null && Abyss.costFactor(p) == 1, "после спуска дары не действуют");
        });
    }

    private static void use(ServerPlayer p, BlockPos at) {
        p.gameMode.useItemOn(p, p.level(), ItemStack.EMPTY, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
    }

    /** Стены Бездны не ломаются и не застраиваются, факел поставить можно. */
    @GameTest(template = "empty", batch = "abyss_walls", timeoutTicks = 200)
    public static void abyssWallsHold(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Descent d = open(helper, helper.absolutePos(BlockPos.ZERO), 1, 12);
        Stage s = d.stage();
        Vec3 spot = floorOf(s, s.layout.entrance(), 3.5, 3.5);
        ServerPlayer p = player(helper, spot);
        ticking(helper, d, () -> {
            BlockPos floor = BlockPos.containing(spot).below();
            p.gameMode.destroyBlock(floor);
            helper.assertTrue(!level.getBlockState(floor).isAir(), "пол устоял");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 4));
            BlockPos free = floor.offset(1, 0, 0);
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(free).add(0, 0.5, 0), Direction.UP, free, false));
            helper.assertTrue(!level.getBlockState(free.above()).is(Blocks.COBBLESTONE), "камень не поставить");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.TORCH, 4));
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(free).add(0, 0.5, 0), Direction.UP, free, false));
            helper.assertTrue(level.getBlockState(free.above()).is(Blocks.TORCH), "а факел — можно: " + level.getBlockState(free.above()));
            level.explode(null, spot.x, spot.y + 1, spot.z, 6, net.minecraft.world.level.Level.ExplosionInteraction.TNT);
            helper.assertTrue(!level.getBlockState(floor).isAir(), "взрыв стен не берёт");
            close(helper, d, p);
        });
    }

    /** Колодец роняет в начатый спуск, нить возвращает на колодец, и тот не тянет обратно, пока не сойдёшь. Погиб — вещи ждут рядом. */
    @GameTest(template = "empty", batch = "abyss_well", timeoutTicks = 900)
    public static void abyssWellThereAndBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos well = MageGameTests.yard(helper);
        level.setBlock(well, Reg.ABYSS_WELL.get().defaultBlockState(), 3);
        Descent d = open(helper, well, 1, 14);
        Stage s = d.stage();
        Vec3 top = Vec3.atBottomCenterOf(well).add(0, AbyssWellBlock.HEIGHT / 16.0, 0), aside = Vec3.atBottomCenterOf(well.offset(4, 0, 0));
        ServerPlayer p = player(helper, aside);
        ticking(helper, d, () -> MageGameTests.whenReady(helper, well, () -> {
            AbyssWellBlockEntity be = (AbyssWellBlockEntity) level.getBlockEntity(well);
            helper.assertTrue(be.charge() == 0, "рядом с колодцем — ничего");
            p.moveTo(top.x, top.y, top.z, 0, 0);
            until(helper, () -> Abyss.of(p) == d, () -> {
                helper.assertTrue(s.cellAt(p.position()) == s.layout.entrance(), "упали ко входу");
                BlockPos thread = null;
                BlockPos in = s.cell(s.layout.entrance());
                for (BlockPos q : BlockPos.betweenClosed(in, in.offset(15, 5, 15))) if (level.getBlockState(q).is(Reg.ABYSS_THREAD.get())) thread = q.immutable();
                helper.assertTrue(thread != null, "у входа висит нить домой");
                Vec3 near = Vec3.atBottomCenterOf(thread);
                p.moveTo(near.x + 1, near.y, near.z, 0, 0);
                use(p, thread);
                helper.assertTrue(Abyss.of(p) == null && p.position().distanceTo(top) < 1.5, "нить вывела на колодец: " + p.position().subtract(top));
                p.moveTo(top.x, top.y, top.z, 0, 0);
                helper.runAfterDelay(AbyssWellBlockEntity.CHARGE + 10, () -> {
                    helper.assertTrue(Abyss.of(p) == null, "вернувшегося колодец не трогает");
                    helper.assertTrue(!Abyss.live(well), "все ушли — спуск окончен");
                    Descent again = open(helper, well, 1, 15);
                    p.moveTo(aside.x, aside.y, aside.z, 0, 0);
                    helper.runAfterDelay(4, () -> p.moveTo(top.x, top.y, top.z, 0, 0));
                    until(helper, () -> Abyss.of(p) == again, () -> fall(helper, level, again, p, well));
                });
            });
        }));
    }

    private static void fall(GameTestHelper helper, ServerLevel level, Descent d, ServerPlayer p, BlockPos well) {
        p.getInventory().clearContent();
        p.getInventory().add(new ItemStack(Items.DIAMOND, 7));
        p.getAbilities().invulnerable = false;
        p.die(level.damageSources().fellOutOfWorld());
        int diamonds = 0;
        for (BlockPos q : BlockPos.betweenClosed(well.offset(-7, -2, -7), well.offset(7, 2, 7))) if (level.getBlockEntity(q) instanceof LossChestBlockEntity c) {
            helper.assertTrue(p.getUUID().equals(c.owner()), "сундук — хозяина");
            for (ItemStack i : c.items()) if (i.is(Items.DIAMOND)) diamonds += i.getCount();
        }
        helper.assertTrue(diamonds == 7, "вещи ждут у колодца: " + diamonds);
        MageGameTests.clear(level, well);
        for (BlockPos q : BlockPos.betweenClosed(well.offset(-7, -2, -7), well.offset(7, 2, 7))) if (level.getBlockEntity(q) != null) {
            level.removeBlockEntity(q);
            level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
        }
        close(helper, d, p);
    }

    /** Десятый этаж: Страж на первом витке; победа даёт сундук, нить, осколки, Око и право начинать с одиннадцатого. */
    @GameTest(template = "empty", batch = "abyss_grand", timeoutTicks = 1200)
    public static void abyssGrandMasterFalls(GameTestHelper helper) {
        master(helper, 10, 21);
    }

    /** Пятый этаж: голос или дочь на малой арене. */
    @GameTest(template = "empty", batch = "abyss_master", timeoutTicks = 1200)
    public static void abyssMasterFalls(GameTestHelper helper) {
        master(helper, 5, 22);
    }

    private static void master(GameTestHelper helper, int floor, long seed) {
        ServerLevel level = helper.getLevel();
        Descent d = open(helper, helper.absolutePos(BlockPos.ZERO), floor, seed);
        Stage s = d.stage();
        int arena = s.layout.all(Room.ARENA).getFirst();
        AABB in = s.room(arena);
        ServerPlayer p = player(helper, s.landing());
        ticking(helper, d, () -> {
            Vec3 spot = new Vec3(in.minX + 2.5, s.cell(0).getY() + 1, in.getCenter().z);
            p.moveTo(spot.x, spot.y, spot.z, 0, 0);
            until(helper, () -> !bosses(level, in).isEmpty(), () -> {
                LivingEntity boss = bosses(level, in).getFirst();
                if (AbyssMath.grand(floor)) {
                    helper.assertTrue(boss instanceof ThresholdGuardian && Reweaving.of(boss) != null && Reweaving.of(boss).coil == 1, "великий хозяин — Страж на первом витке: " + boss);
                    helper.assertTrue(boss.getMaxHealth() > new ThresholdGuardian(Reg.THRESHOLD_GUARDIAN.get(), level).getMaxHealth(), "и крепче обычного");
                }
                helper.assertTrue(boss.getTags().contains(AbyssFoes.TAG), "хозяин помечен");
                until(helper, () -> {
                    if (boss.isRemoved()) return true;
                    boss.invulnerableTime = 0;
                    if (boss.isAlive()) boss.hurt(level.damageSources().genericKill(), 1_000_000);
                    return false;
                }, () -> until(helper, () -> AbyssRecord.of(p).mastered() == floor, () -> {
                    int chests = 0, threads = 0;
                    for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(in.minX, in.minY, in.minZ), BlockPos.containing(in.maxX, in.minY + 4, in.maxZ))) {
                        if (level.getBlockState(q).is(Blocks.CHEST)) chests++;
                        if (level.getBlockState(q).is(Reg.ABYSS_THREAD.get())) threads++;
                    }
                    helper.assertTrue(chests == 1 && threads == 1, "сундук и нить: " + chests + ", " + threads);
                    helper.assertTrue(count(p, Reg.ABYSS_SHARD.get()) == AbyssMath.shards(floor, 0) + (AbyssMath.grand(floor) ? 8 : 4), "осколки: " + count(p, Reg.ABYSS_SHARD.get()));
                    helper.assertTrue(count(p, Reg.ABYSS_EYE.get()) == (floor == AbyssMath.GRAND ? 1 : 0), "Око — за великого");
                    helper.assertTrue(AbyssRecord.of(p).unlocked(floor + 1) && !AbyssRecord.of(p).unlocked(floor + 6), "можно начать сразу за ним");
                    BlockPos hatch = s.cell(s.layout.exit()).offset(7, 0, 7);
                    until(helper, () -> level.getBlockState(hatch).isAir(), () -> close(helper, d, p));
                }));
            });
        });
    }

    private static List<LivingEntity> bosses(ServerLevel level, AABB in) {
        return level.getEntitiesOfClass(LivingEntity.class, in.inflate(3), e -> !(e instanceof ServerPlayer) && e.getTags().contains(AbyssFoes.TAG));
    }

    /** Случайности самой игры мешают сравнивать: зомби-ребёнок в полтора раза быстрее взрослого, «вожак» — до четырёх раз живучее. */
    private static void plain(Mob m) {
        m.setBaby(false);
        m.getAttribute(Attributes.MAX_HEALTH).removeModifier(net.minecraft.resources.ResourceLocation.withDefaultNamespace("leader_zombie_bonus"));
    }

    /** С глубиной враг крепче, страж печати — втрое живучее, «Ярость» ускоряет. */
    @GameTest(template = "empty", batch = "abyss_foes", timeoutTicks = 200)
    public static void abyssFoesGrowWithDepth(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = MageGameTests.yard(helper);
        MageGameTests.whenReady(helper, c, () -> {
            for (AbyssMath.Theme t : AbyssMath.Theme.values()) {
                for (var type : AbyssFoes.kinds(t)) {
                    Mob a = AbyssFoes.spawn(level, type, Vec3.atBottomCenterOf(c), 1, false, false, null), b = AbyssFoes.spawn(level, type, Vec3.atBottomCenterOf(c), 21, false, true, null);
                    helper.assertTrue(a != null && b != null, "живёт на этаже: " + type);
                    plain(a);
                    plain(b);
                    boolean cube = a instanceof net.minecraft.world.entity.monster.Slime; // размер случаен, а с ним и здоровье, и скорость
                    helper.assertTrue(cube || b.getMaxHealth() > a.getMaxHealth() * 2, type + ": " + a.getMaxHealth() + " → " + b.getMaxHealth());
                    helper.assertTrue(cube || b.getAttributeValue(Attributes.MOVEMENT_SPEED) > a.getAttributeValue(Attributes.MOVEMENT_SPEED), type + ": «Ярость» ускоряет");
                    a.discard();
                    b.discard();
                }
                Mob e = AbyssFoes.spawn(level, AbyssFoes.elite(t), Vec3.atBottomCenterOf(c), 1, true, false, null), n = AbyssFoes.spawn(level, AbyssFoes.elite(t), Vec3.atBottomCenterOf(c), 1, false, false, null);
                helper.assertTrue(Math.abs(e.getMaxHealth() / n.getMaxHealth() - 3) < 0.05 && e.getScale() > n.getScale(), "страж печати крупнее и втрое живучее: " + t);
                e.discard();
                n.discard();
            }
            MageGameTests.finish(helper, c);
        });
    }
}
