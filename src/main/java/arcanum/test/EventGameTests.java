package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.aura.AuraNode;
import arcanum.aura.NodeType;
import arcanum.core.Reg;
import arcanum.event.CrimsonHornItem;
import arcanum.event.CrimsonNight;
import arcanum.event.EtherStorm;
import arcanum.event.FallenStarBlock;
import arcanum.event.Starfall;
import arcanum.event.StormBottleItem;
import arcanum.event.WorldEvents;
import arcanum.event.logic.EventMath;
import arcanum.event.logic.EventMath.Kind;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.AuralStandBlockEntity;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.tower.TowerHeartBlock;
import arcanum.tower.TowerHeartBlockEntity;
import arcanum.tower.logic.TowerMath;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** События мира (п. 4.142): эфирная буря, звездопад, багровая ночь, расписание. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class EventGameTests {
    private EventGameTests() {}

    private static ServerPlayer player(GameTestHelper helper, BlockPos abs) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        p.moveTo(abs.getBottomCenter());
        p.getInventory().clearContent();
        return p;
    }

    private static void away(ServerPlayer p) {
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
    }

    /** Площадка в стороне и выше чужих построек, под открытым небом; blocks — слой земли толщиной 5. */
    private static BlockPos ground(GameTestHelper helper, int dx, int r, Block block) {
        ServerLevel level = helper.getLevel();
        BlockPos c = helper.absolutePos(BlockPos.ZERO).offset(dx, 0, 5200).atY(90);
        ArcanumGameTests.forceAround(helper, c, r + 2, true);
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -5, -r), c.offset(r, -1, r))) level.setBlock(p, block.defaultBlockState(), 2 | 16);
        return c;
    }

    private static void clear(GameTestHelper helper, BlockPos c, int r) {
        ServerLevel level = helper.getLevel();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-r, -6, -r), c.offset(r, 12, r))) if (!level.getBlockState(p).isAir()) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2 | 16 | 32);
        ArcanumGameTests.forceAround(helper, c, r + 2, false);
    }

    /** Молния в узел: полный запас, кристаллы, искры; пустая бутылка забирает бурю, и узел гаснет. */
    @GameTest(template = "empty", batch = "event_storm", timeoutTicks = 100)
    public static void stormFillsNodeAndBottle(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = ground(helper, 5200, 6, Blocks.STONE);
        ServerPlayer p = player(helper, c.offset(3, 0, 0));
        AuraNode node = AuraNode.create(level, NodeType.ORDINARY, NodeType.Brightness.NORMAL, level.random);
        node.moveTo(c.getBottomCenter().add(0, 1, 0));
        level.addFreshEntity(node);
        EtherStorm.strike(level, node);
        helper.assertTrue(node.charged(), "узел искрит");
        AABB near = node.getBoundingBox().inflate(6);
        int crystals = level.getEntitiesOfClass(ItemEntity.class, near, e -> e.getItem().is(Reg.ESSENCE_CRYSTAL.get())).size();
        helper.assertTrue(crystals >= 1, "кристаллов из узла " + crystals);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE, 2));
        node.interact(p, InteractionHand.MAIN_HAND);
        helper.assertTrue(p.getInventory().countItem(Reg.STORM_BOTTLE.get()) == 1 && p.getInventory().countItem(Items.GLASS_BOTTLE) == 1, "буря в бутылке");
        helper.assertTrue(!node.charged(), "узел отдал заряд");
        // откупорена: посох полон, чудовища рядом ранены, бутылка цела
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 0f);
        p.getInventory().setItem(5, staff);
        List<Mob> foes = new java.util.ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Mob z = net.minecraft.world.entity.EntityType.HUSK.create(level);
            z.moveTo(c.offset(-2 + 4 * i, 0, 3).getBottomCenter());
            z.setNoAi(true);
            level.addFreshEntity(z);
            foes.add(z);
        }
        int hit = StormBottleItem.uncork(level, p);
        helper.assertTrue(hit == 2 && foes.stream().allMatch(m -> m.getHealth() < m.getMaxHealth()), "молнии достали " + hit);
        helper.assertTrue(StaffItem.data(p.getInventory().getItem(5)).ether() > 20, "посох заряжен");
        foes.forEach(Mob::discard);
        node.discard();
        level.getEntitiesOfClass(ItemEntity.class, near).forEach(ItemEntity::discard);
        away(p);
        clear(helper, c, 6);
        helper.succeed();
    }

    /** Громоотвод забирает молнию себе, стойка под ним заряжает посох; сама буря ускоряет ауру и зовёт грозу. */
    @GameTest(template = "empty", batch = "event_rod", timeoutTicks = 100)
    public static void lightningRodChargesStand(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = ground(helper, 5300, 8, Blocks.STONE);
        level.setBlock(c, Reg.AURAL_STAND.get().defaultBlockState(), 3);
        level.setBlock(c.offset(0, 3, 0), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(c.offset(0, 4, 0), Blocks.LIGHTNING_ROD.defaultBlockState(), 3);
        var stand = (AuralStandBlockEntity) level.getBlockEntity(c);
        stand.setStaff(StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", 0f));
        EtherStorm.strike(level, c.offset(6, 0, 4));
        float got = StaffItem.data(stand.staff()).ether();
        helper.assertTrue(got >= 40, "посох на стойке получил " + got);
        helper.assertTrue(level.getBlockState(c.offset(0, 4, 0)).getValue(net.minecraft.world.level.block.LightningRodBlock.POWERED), "громоотвод сработал");
        double calm = WorldEvents.regenFactor(level);
        WorldEvents w = WorldEvents.of(level);
        w.begin(level, Kind.STORM);
        try {
            helper.assertTrue(calm == 1 && WorldEvents.regenFactor(level) == EventMath.STORM_REGEN && WorldEvents.stormy(level), "буря ускоряет ауру");
        } finally {
            w.end(level, true);
        }
        helper.assertTrue(WorldEvents.now(level) == null && !WorldEvents.stormy(level), "буря ушла");
        clear(helper, c, 8);
        helper.succeed();
    }

    /** Звезда выбивает чашу в природной земле и лежит на дне; у сундука земля цела; руками её не взять. */
    @GameTest(template = "empty", batch = "event_star", timeoutTicks = 200)
    public static void starDigsCrater(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = ground(helper, 5400, 12, Blocks.DIRT);
        BlockPos top = c.below();
        helper.assertTrue(Starfall.fits(level, top), "ровная земля годится");
        helper.assertTrue(!Starfall.fits(level, top.offset(9, 0, 0)), "у обрыва звезда не падает");
        level.setBlock(c.offset(3, 0, 3), Blocks.CHEST.defaultBlockState(), 3);
        helper.assertTrue(!Starfall.fits(level, top), "у сундука звезда не падает");
        Starfall.land(level, top);
        helper.assertTrue(level.getBlockState(c).is(Reg.FALLEN_STAR.get()) && level.getBlockState(top).is(Blocks.DIRT), "у постройки звезда ложится сверху, земля цела");
        level.setBlock(c, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(c.offset(3, 0, 3), Blocks.AIR.defaultBlockState(), 3);
        Starfall.launch(level, top, level.random);
        helper.succeedWhen(() -> {
            BlockPos star = null;
            for (int y = 0; y >= -4; y--) if (level.getBlockState(c.offset(0, y, 0)).is(Reg.FALLEN_STAR.get())) star = c.offset(0, y, 0);
            helper.assertTrue(star != null, "звезда ещё летит");
            helper.assertTrue(star.getY() < c.getY() - 1 && level.getBlockState(star).getValue(FallenStarBlock.HOT), "лежит на дне, горячая: " + star.subtract(c));
            int dug = 0;
            for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) if (level.getBlockState(top.offset(x, 0, z)).isAir()) dug++;
            helper.assertTrue(dug >= 15 && dug <= 45, "вырыто клеток " + dug);
            for (int[] e : new int[][]{{7, 0}, {-7, 0}, {0, 7}, {0, -7}}) helper.assertTrue(level.getBlockState(top.offset(e[0], 0, e[1])).is(Blocks.DIRT), "земля поодаль цела");
            var hot = Block.getDrops(level.getBlockState(star), level, star, null, null, new ItemStack(Items.IRON_PICKAXE));
            int shards = hot.stream().filter(s -> s.is(Reg.STAR_FRAGMENT.get())).mapToInt(ItemStack::getCount).sum();
            helper.assertTrue(shards >= 2 && shards <= 4, "осколков в горячей " + shards);
            var cold = Block.getDrops(level.getBlockState(star).setValue(FallenStarBlock.HOT, false), level, star, null, null, new ItemStack(Items.IRON_PICKAXE));
            helper.assertTrue(cold.stream().mapToInt(ItemStack::getCount).sum() == 1, "в остывшей один");
            clear(helper, c, 12);
        });
    }

    /** Проснувшееся сердце на столбе посреди площадки. */
    private static TowerHeartBlockEntity heart(ServerLevel level, BlockPos at) {
        level.setBlock(at, Reg.TOWER_HEART.get().defaultBlockState().setValue(TowerHeartBlock.LIT, true), 3);
        var be = (TowerHeartBlockEntity) level.getBlockEntity(at);
        CompoundTag tag = be.saveWithoutMetadata(level.registryAccess());
        tag.putInt("shards", 63);
        tag.putBoolean("awake", true);
        be.loadWithComponents(tag, level.registryAccess());
        be.onLoad();
        return be;
    }

    private static List<Mob> raiders(ServerLevel level, BlockPos c) {
        return level.getEntitiesOfClass(Mob.class, new AABB(c).inflate(60), m -> m.isAlive() && m.getPersistentData().getBoolean(CrimsonNight.TAG));
    }

    /** Осада целиком: четыре волны идут к сердцу, после последней — награда; рассвет убирает порченых. */
    @GameTest(template = "empty", batch = "event_siege", timeoutTicks = 1400)
    public static void towerSiegeIsWon(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = ground(helper, 5600, 34, Blocks.STONE), at = c.offset(0, 8, 0);
        TowerHeartBlockEntity be = heart(level, at);
        helper.assertTrue(at.equals(TowerHeartBlockEntity.near(level, c, 20)), "сердце слышно");
        ServerPlayer p = player(helper, c.offset(3, 0, 3));
        p.setInvulnerable(true);
        PlayerKnowledge.of(p);
        WorldEvents w = WorldEvents.of(level);
        long time = level.getDayTime();
        w.begin(level, Kind.CRIMSON);
        helper.assertTrue(level.isNight() || level.getDayTime() % 24000 >= 12500, "настала ночь");
        int[] seen = new int[EventMath.WAVES];
        float[] low = {EventMath.RESOLVE};
        int[] idle = {0};
        double[] dug = {0};
        helper.onEachTick(() -> {
            var s = w.crimson.siege(at);
            if (s == null || s.over()) return;
            low[0] = Math.min(low[0], s.resolve());
            List<Mob> mobs = raiders(level, c);
            if (s.wave() < 0 || mobs.isEmpty()) {
                idle[0] = 0;
                return;
            }
            seen[s.wave()] = Math.max(seen[s.wave()], mobs.size());
            if (s.wave() == 1 && dug[0] == 0) { // застрявший за тридевять земель вылезает у башни
                Mob far = mobs.get(0);
                far.teleportTo(c.getX() + 31.5, c.getY(), c.getZ() + 0.5);
                CrimsonNight.dig(level, far, at);
                dug[0] = Math.hypot(far.getX() - at.getX() - 0.5, far.getZ() - at.getZ() - 0.5);
            }
            if (++idle[0] >= (s.wave() == 0 ? 200 : 25)) for (Mob m : mobs) m.hurt(level.damageSources().playerAttack(p), 10000f); // первой дают дойти
        });
        helper.succeedWhen(() -> {
            var s = w.crimson.siege(at);
            helper.assertTrue(s != null && s.over(), "осада идёт: волна " + (s == null ? "нет осады" : s.wave() + ", живых " + s.left()));
            try {
                for (int i = 0; i < seen.length; i++) helper.assertTrue(seen[i] >= EventMath.wave(i, 1).total() - 1, "в волне " + i + " пришло " + seen[i]);
                helper.assertTrue(low[0] < EventMath.RESOLVE, "первая волна не добралась до сердца");
                helper.assertTrue(be.awake(), "сердце устояло");
                helper.assertTrue(dug[0] > CrimsonNight.DRAIN && dug[0] < CrimsonNight.DRAIN + 9, "застрявший вылез в " + dug[0] + " от сердца");
                helper.assertTrue(p.getInventory().countItem(Reg.CRIMSON_TEAR.get()) >= 1 && p.getInventory().countItem(Reg.INSIGHT_DUST.get()) >= 1, "награда у защитника");
            } finally {
                w.end(level, true);
                level.setDayTime(time);
                away(p);
                level.removeBlock(at, false);
                level.getEntitiesOfClass(ItemEntity.class, new AABB(c).inflate(50)).forEach(ItemEntity::discard);
                clear(helper, c, 34);
            }
            helper.assertTrue(raiders(level, c).isEmpty(), "на рассвете порченые рассыпались");
        });
    }

    /** Сердце иссякло: засыпает, но осколки при нём, и эфир будит его снова; рог зовёт ночь только после заката. */
    @GameTest(template = "empty", batch = "event_heart", timeoutTicks = 260)
    public static void drainedHeartSleepsAndWakes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = ground(helper, 5800, 6, Blocks.STONE), at = c.offset(0, 2, 0);
        TowerHeartBlockEntity be = heart(level, at);
        ServerPlayer p = player(helper, c.offset(2, 0, 2));
        WorldEvents w = WorldEvents.of(level);
        long time = level.getDayTime();
        var spawning = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean was = spawning.get();
        spawning.set(true, level.getServer());
        try {
            level.setDayTime(time - time % 24000 + 6000);
            helper.assertTrue("day".equals(CrimsonHornItem.refusal(level)), "днём рог молчит: " + CrimsonHornItem.refusal(level));
            level.setDayTime(time - time % 24000 + 14000);
            helper.assertTrue(CrimsonHornItem.refusal(level) == null, "ночью рог готов: " + CrimsonHornItem.refusal(level));
            ItemStack horn = new ItemStack(Reg.CRIMSON_HORN.get());
            p.setItemInHand(InteractionHand.MAIN_HAND, horn);
            horn.getItem().finishUsingItem(horn, level, p);
            helper.assertTrue(WorldEvents.now(level) == Kind.CRIMSON && horn.getDamageValue() == 1, "рог позвал красную луну");
            helper.assertTrue("busy".equals(CrimsonHornItem.refusal(level)), "второй раз рог не зовёт");
            BlockPos bed = c.offset(-3, 0, 0);
            level.setBlock(bed, Blocks.RED_BED.defaultBlockState(), 3);
            p.moveTo(bed.getX() + 1.5, bed.getY(), bed.getZ() + 0.5);
            helper.assertTrue(p.startSleepInBed(bed).left().isPresent() && !p.isSleeping(), "под красной луной уснул");
            var siege = w.crimson.start(level, at);
            Mob beast = Reg.CORRUPTED_BEAST.get().create(level);
            beast.setNoAi(true);
            beast.moveTo(c.offset(4, 0, 0).getBottomCenter());
            beast.getPersistentData().putBoolean(CrimsonNight.TAG, true);
            level.addFreshEntity(beast);
            int bites = 0;
            while (!siege.over() && bites++ < 100) siege.drain(level, beast);
            helper.assertTrue(siege.over() && bites >= 20, "сердце погасло после укусов: " + bites);
            helper.assertTrue(!be.awake() && TowerMath.complete(be.shards()) && !level.getBlockState(at).getValue(TowerHeartBlock.LIT), "спит, осколки при нём");
            helper.assertTrue(TowerHeartBlockEntity.near(level, at, 20) == null, "погасшее не бережёт");
            w.end(level, true);
            helper.assertTrue(!beast.isAlive(), "порченый рассыпался вместе с ночью");
        } finally {
            if (WorldEvents.now(level) != null) w.end(level, false);
            spawning.set(was, level.getServer());
            level.setDayTime(time);
        }
        be.offer(p, StaffItem.assemble(StaffParts.Shaft.BONE, StaffParts.Cap.values()[0], "", TowerMath.WAKE_ETHER));
        helper.assertTrue(be.waking() > 0, "эфир будит снова");
        helper.succeedWhen(() -> {
            helper.assertTrue(be.awake(), "просыпается");
            away(p);
            level.removeBlock(at, false);
            clear(helper, c, 6);
        });
    }

    /** Слёзы падают с порченых этой ночи, добитых игроком, и не падают с обычных. */
    @GameTest(template = "empty", batch = "event_tears", timeoutTicks = 60)
    public static void crimsonTearsDrop(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = ground(helper, 5900, 5, Blocks.STONE);
        ServerPlayer p = player(helper, c.offset(3, 0, 3));
        int[] tears = new int[2];
        AABB box = new AABB(c).inflate(8);
        for (int k = 0; k < 2; k++) {
            for (int i = 0; i < 60; i++) {
                Mob m = Reg.WHISPERER.get().create(level);
                m.moveTo(c.getBottomCenter());
                if (k == 0) m.getPersistentData().putBoolean(CrimsonNight.TAG, true);
                level.addFreshEntity(m);
                m.hurt(level.damageSources().playerAttack(p), 10000f);
                m.discard();
            }
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, box)) {
                if (e.getItem().is(Reg.CRIMSON_TEAR.get())) tears[k] += e.getItem().getCount();
                e.discard();
            }
        }
        away(p);
        clear(helper, c, 5);
        helper.assertTrue(tears[0] >= 2 && tears[0] <= 30, "слёз с шестидесяти порченых " + tears[0]);
        helper.assertTrue(tears[1] == 0, "слёз с обычных " + tears[1]);
        helper.succeed();
    }

    /** Расписание само начинает события: за сорок рассветов — не одно, и подряд они не повторяются. */
    @GameTest(template = "empty", batch = "event_schedule", timeoutTicks = 60)
    public static void eventsComeByThemselves(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = player(helper, helper.absolutePos(new BlockPos(1, 1, 1)));
        PlayerKnowledge.of(p).doneEntries.add(ArcanumMod.rl("basics/awakening"));
        PlayerKnowledge.of(p).doneEntries.add(ArcanumMod.rl("basics/corruption"));
        var weather = level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE);
        var spawning = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        boolean w0 = weather.get(), s0 = spawning.get();
        long time = level.getDayTime();
        WorldEvents w = WorldEvents.of(level);
        Set<Kind> seen = EnumSet.noneOf(Kind.class);
        int events = 0;
        Kind last = null;
        try {
            weather.set(false, level.getServer());
            level.setDayTime(100 * 24000L);
            w.schedule(level);
            helper.assertTrue(WorldEvents.now(level) == null, "без смены погоды небо спокойно");
            weather.set(true, level.getServer());
            spawning.set(true, level.getServer());
            for (int d = 101; d < 141; d++) {
                for (int t = 0; t < 24000 && WorldEvents.now(level) == null; t += 200) {
                    level.setDayTime(d * 24000L + t);
                    w.schedule(level);
                }
                Kind k = WorldEvents.now(level);
                if (k == null) continue;
                helper.assertTrue(k != last, "дважды подряд: " + k);
                long at = level.getDayTime() % 24000;
                helper.assertTrue(at >= k.earliest && at <= k.latest + 400, k + " началось в " + at);
                seen.add(k);
                events++;
                last = k;
                w.end(level, true);
            }
        } finally {
            if (WorldEvents.now(level) != null) w.end(level, false);
            weather.set(w0, level.getServer());
            spawning.set(s0, level.getServer());
            level.setDayTime(time);
            away(p);
        }
        helper.assertTrue(events >= 5 && events <= 25, "событий за сорок дней " + events);
        helper.assertTrue(seen.size() >= 2, "виды: " + seen);
        helper.succeed();
    }
}
