package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.boss.BossStage;
import arcanum.boss.ChoirSinger;
import arcanum.boss.SlimeDaughter;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Появление и гибель боссов по ступеням (п. 4.118): пока босс появляется, он неуязвим и ничего не делает, потом — обычный
 * бой; гибель длится столько, сколько сцена, но добыча падает сразу, а ударить умирающего нельзя.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class BossStageGameTests {
    private BossStageGameTests() {}

    private static <T extends Mob> T place(GameTestHelper helper, T m, double lift) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        BlockPos at = helper.absolutePos(new BlockPos(2, 1, 2));
        m.moveTo(at.getX() + 0.5, at.getY() + lift, at.getZ() + 0.5, 0f, 0f);
        helper.getLevel().addFreshEntity(m);
        return m;
    }

    private static SlimeDaughter daughter(GameTestHelper helper, SlimeDaughter.Kind kind) {
        var d = Reg.SLIME_DAUGHTER.get().create(helper.getLevel());
        d.setKind(kind);
        d.setArena(helper.absolutePos(new BlockPos(2, 1, 2)), null);
        return place(helper, d, 0);
    }

    private static void clear(GameTestHelper helper) {
        for (var item : helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(helper.absolutePos(BlockPos.ZERO)).inflate(8))) item.discard();
    }

    /** Дочь выныривает: неуязвима и неподвижна всё появление, затем уязвима. */
    @GameTest(template = "empty", batch = "boss_stage_arise", timeoutTicks = 100)
    public static void daughterArises(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, SlimeDaughter.Kind.CAUSTIC);
        d.arise();
        int all = BossStage.ariseTicks("slime_daughter_caustic");
        helper.assertTrue(d.arising() && d.arrival() == 1, "появляется");
        helper.assertTrue(!d.hurt(level.damageSources().magic(), 10f), "неуязвима, пока появляется");
        float[] full = new float[1];
        helper.runAfterDelay(4, () -> full[0] = d.getHealth()); // в первый тик здоровье пересчитано по числу игроков
        helper.runAfterDelay(all - 6, () -> {
            helper.assertTrue(d.arising(), "к концу сцены ещё появляется");
            helper.assertTrue(!d.hurt(level.damageSources().magic(), 10f) && d.getHealth() == full[0], "и всё ещё неуязвима: " + d.getHealth() + " из " + full[0]);
        });
        helper.runAfterDelay(all + 4, () -> {
            helper.assertTrue(!d.arising(), "сцена кончилась");
            helper.assertTrue(d.hurt(level.damageSources().magic(), 10f) && d.getHealth() < full[0], "теперь её можно ранить");
            d.discard();
            helper.succeed();
        });
    }

    /** Страж встаёт и топает: снег с пола «Порога» сметён (п. 4.120), наверху — на колоннах — остался. */
    @GameTest(template = "empty", batch = "boss_stage_snow", timeoutTicks = 120)
    public static void guardianSweepsSnow(GameTestHelper helper) {
        var g = Reg.THRESHOLD_GUARDIAN.get().create(helper.getLevel());
        g.setHome(helper.absolutePos(new BlockPos(2, 1, 2)), null);
        place(helper, g, 0);
        BlockPos[] floor = {new BlockPos(0, 1, 0), new BlockPos(4, 1, 1), new BlockPos(2, 1, 2), new BlockPos(1, 1, 4)};
        for (BlockPos p : floor) helper.setBlock(p, Blocks.SNOW);
        BlockPos high = new BlockPos(0, 6, 4);
        helper.setBlock(high.below(), Blocks.STONE);
        helper.setBlock(high, Blocks.SNOW);
        g.arise();
        helper.runAfterDelay(30, () -> helper.assertBlockPresent(Blocks.SNOW, floor[1]));
        helper.runAfterDelay(BossStage.ariseTicks("threshold_guardian") + 4, () -> {
            for (BlockPos p : floor) helper.assertBlockNotPresent(Blocks.SNOW, p);
            helper.assertBlockPresent(Blocks.SNOW, high);
            g.discard();
            helper.succeed();
        });
    }

    /** Прыжок и Врата к цели, прижавшейся к колонне (п. 4.120): Страж встаёт рядом, а не внутри колонны. */
    @GameTest(template = "empty_tall", batch = "boss_stage_footing", timeoutTicks = 60)
    public static void guardianKeepsOutOfColumns(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        for (int y = 1; y < 5; y++) helper.setBlock(new BlockPos(4, y, 4), Blocks.STONE);
        var g = Reg.THRESHOLD_GUARDIAN.get().create(level);
        g.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 1))));
        var target = net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 3)));
        helper.assertFalse(arcanum.boss.Footing.fits(level, g, target), "вплотную к колонне он не помещается");
        var at = arcanum.boss.Footing.near(level, g, g.position(), target);
        helper.assertTrue(arcanum.boss.Footing.fits(level, g, at), "место свободно: " + at);
        helper.assertTrue(at.distanceTo(target) < 1.6 && Math.abs(at.y - target.y) < 0.01, "и рядом с целью, на полу: " + at);
        g.discard();
        helper.succeed();
    }

    /** Сердце лабиринта ждёт конца сцены гибели (п. 4.120): сундук не вырастает в умирающей дочери. */
    @GameTest(template = "empty", batch = "boss_stage_heart", timeoutTicks = 160)
    public static void heartWaitsForTheDeathScene(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        BlockPos rel = new BlockPos(2, 1, 3);
        helper.setBlock(rel, Reg.LABYRINTH_HEART.get());
        var heart = (arcanum.underside.LabyrinthHeartBlockEntity) helper.getBlockEntity(rel);
        heart.setStart(helper.absolutePos(rel).asLong() ^ 0x1207L);
        heart.setBoss(arcanum.underside.logic.LabyrinthLayout.Boss.DAUGHTER);
        var player = helper.makeMockServerPlayerInLevel(); // без игрока рядом Сердце считает простой, а не бой
        BlockPos at = helper.absolutePos(new BlockPos(4, 1, 4));
        player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        heart.wake(level);
        var boss = heart.bosses(level).get(0);
        ((Mob) boss).setNoAi(true);
        BlockPos chest = rel.north(2);
        int all = BossStage.deathTicks("slime_daughter_mire");
        helper.runAfterDelay(2, boss::kill);
        helper.runAfterDelay(2 + all - 4, () -> {
            helper.assertTrue(!boss.isRemoved(), "сцена ещё идёт");
            helper.assertBlockNotPresent(Blocks.CHEST, chest);
        });
        helper.runAfterDelay(2 + all + 26, () -> { // Сердце смотрит раз в секунду
            helper.assertBlockPresent(Blocks.CHEST, chest);
            player.discard();
            clear(helper);
            helper.succeed();
        });
    }

    /** Голос с задержкой: сначала не виден (arrival 2), затем появляется. */
    @GameTest(template = "empty", batch = "boss_stage_wait", timeoutTicks = 120)
    public static void voiceWaitsItsTurn(GameTestHelper helper) {
        var s = Reg.CHOIR_SINGER.get().create(helper.getLevel());
        s.setVoice(ChoirSinger.Voice.values()[1]);
        place(helper, s, 0.5);
        s.arise(20);
        helper.assertTrue(s.arrival() == 2, "ждёт очереди");
        helper.runAfterDelay(26, () -> helper.assertTrue(s.arrival() == 1, "вступил: " + s.arrival()));
        helper.runAfterDelay(26 + BossStage.ariseTicks("choir_herald"), () -> {
            helper.assertTrue(!s.arising(), "появился");
            s.discard();
            helper.succeed();
        });
    }

    /** Гибель дочери: добыча сразу, тело — до конца сцены, удар по умирающей не проходит. */
    @GameTest(template = "empty", batch = "boss_stage_death", timeoutTicks = 100)
    public static void daughterDiesInStages(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var d = daughter(helper, SlimeDaughter.Kind.MIRE);
        d.setNoAi(true);
        int all = BossStage.deathTicks("slime_daughter_mire");
        helper.runAfterDelay(2, () -> {
            d.kill();
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(d.blockPosition()).inflate(4)).stream().anyMatch(i -> i.getItem().is(Reg.MIRE_KNOT.get())), "добыча — сразу");
            helper.assertTrue(!d.hurt(level.damageSources().magic(), 5f), "умирающую не ранить");
        });
        helper.runAfterDelay(2 + all - 6, () -> helper.assertTrue(!d.isRemoved() && d.isDeadOrDying(), "сцена ещё идёт"));
        helper.runAfterDelay(2 + all + 4, () -> {
            helper.assertTrue(d.isRemoved(), "после сцены тела нет");
            clear(helper);
            helper.succeed();
        });
    }

    /** Привратник рассыпается быстрее, чем боссы, но дольше ванильных 20 тиков. */
    @GameTest(template = "empty", batch = "boss_stage_sentinel", timeoutTicks = 80)
    public static void sentinelCrumbles(GameTestHelper helper) {
        var s = place(helper, Reg.THRESHOLD_SENTINEL.get().create(helper.getLevel()), 0);
        s.setNoAi(true);
        s.kill();
        helper.runAfterDelay(24, () -> helper.assertTrue(!s.isRemoved(), "ещё рассыпается"));
        helper.runAfterDelay(BossStage.deathTicks("threshold_sentinel") + 3, () -> {
            helper.assertTrue(s.isRemoved(), "рассыпался");
            clear(helper);
            helper.succeed();
        });
    }
}
