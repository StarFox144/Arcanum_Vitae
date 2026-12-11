package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.mob.EtherMoth;
import arcanum.mob.GroveKeeper;
import arcanum.mob.Shardback;
import arcanum.mob.StormWisp;
import arcanum.mob.VoidRay;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Игровые тесты существ мира (п. 4.75). Шаблон «empty» — 5×5×5: все точки внутри 0…4. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class FaunaGameTests {
    private FaunaGameTests() {}

    private static ServerPlayer survivor(GameTestHelper helper, BlockPos at) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.moveTo(helper.absolutePos(at).getBottomCenter());
        return player;
    }

    /** Друзник: удар — прячется, второй удар проходит на 20 %; умирая, роняет осколки своей стихии. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void shardbackHidesAndDropsElement(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = survivor(helper, new BlockPos(3, 1, 3));
        Shardback sb = helper.spawn(Reg.SHARDBACK.get(), new BlockPos(1, 1, 1));
        sb.setElement("ignis");
        helper.assertTrue(!sb.isHiding(), "сначала не прячется");
        sb.hurt(level.damageSources().playerAttack(player), 6f);
        helper.assertTrue(sb.isHiding(), "после удара прячется в панцирь");
        sb.invulnerableTime = 0;
        float before = sb.getHealth();
        sb.hurt(level.damageSources().playerAttack(player), 10f);
        float taken = before - sb.getHealth();
        helper.assertTrue(taken > 0 && taken <= 10f * Shardback.HIDDEN_DAMAGE + 0.01f, "в панцире урон ×0.2: прошло " + taken);
        helper.assertTrue(sb.getLastHurtByMob() == player, "запоминает обидчика"); // цель ставит HurtByTargetGoal на следующем тике
        var at = sb.position();
        sb.kill();
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(at, at).inflate(2),
                e -> e.getItem().is(Reg.SHARDS.get("ignis").get()));
        helper.assertTrue(!drops.isEmpty(), "нет осколков Пламени");
        helper.succeed();
    }

    /** Стихия Друзника — по месту, как у Шардита: у лавы — Пламя. */
    @GameTest(template = "empty")
    public static void shardbackElementFollowsPlace(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 1, 3), Blocks.LAVA);
        String e = Shardback.pickElement(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)), net.minecraft.util.RandomSource.create(1));
        helper.assertTrue(e.equals("ignis"), "у лавы ожидалось Пламя, а не " + e);
        helper.succeed();
    }

    /** Грозовик: молния бьёт цель и перескакивает на соседа; своей стихии не боится. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void stormWispZapsAndChains(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = survivor(helper, new BlockPos(3, 1, 3));
        StormWisp wisp = helper.spawn(Reg.STORM_WISP.get(), new BlockPos(1, 3, 1));
        wisp.setNoAi(true);
        var pig = helper.spawn(EntityType.PIG, new BlockPos(4, 1, 3));
        pig.setNoAi(true);
        helper.assertTrue(!wisp.hurt(level.damageSources().lightningBolt(), 5f), "молния Грозовику не страшна");
        helper.runAfterDelay(70, () -> { // после защиты нового игрока
            float hp = player.getHealth(), pigHp = pig.getHealth();
            boolean los = wisp.hasLineOfSight(player);
            double dist = wisp.distanceTo(player);
            boolean hit = wisp.zap(player);
            if (level.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) {
                helper.assertTrue(hit && player.getHealth() < hp, "молния не попала: " + hp + " → " + player.getHealth() + ", видит " + los
                        + ", до цели " + dist + ", сложность " + level.getDifficulty() + ", неуязв. " + player.getAbilities().invulnerable
                        + " " + player.invulnerableTime + ", свинья " + pigHp + " → " + pig.getHealth());
            }
            helper.assertTrue(pig.getHealth() < pigHp, "разряд не перескочил на свинью");
            helper.succeed();
        });
    }

    /** Хранитель рощи: рубка дерева рядом злит, корни замедляют, а без цели он растит траву и саженцы. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void groveKeeperAngersAndTends(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.GRASS_BLOCK);
        ServerPlayer player = survivor(helper, new BlockPos(4, 1, 4));
        GroveKeeper keeper = helper.spawn(Reg.GROVE_KEEPER.get(), new BlockPos(2, 1, 2));
        keeper.setNoAi(true);
        boolean tended = false;
        for (int i = 0; i < 12 && !tended; i++) tended = keeper.tend();
        helper.assertTrue(tended, "не нашёл, что растить, на траве 5×5");
        BlockPos log = helper.absolutePos(new BlockPos(4, 1, 0));
        level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
        NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, log, level.getBlockState(log), player));
        helper.assertTrue(keeper.isAngryAt(player) && keeper.getTarget() == player, "рубка дерева рядом не разозлила");
        keeper.snare();
        helper.assertTrue(player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "корни не замедлили");
        helper.succeed();
    }

    /** Скат: таран — урон и Тьма; удар по скату делает обидчика целью. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void voidRayRams(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = survivor(helper, new BlockPos(2, 1, 2));
        VoidRay ray = helper.spawn(Reg.VOID_RAY.get(), new BlockPos(2, 3, 2));
        ray.setNoAi(true);
        ray.hurt(level.damageSources().playerAttack(player), 1f);
        helper.assertTrue(ray.getTarget() == player, "удар по скату не сделал обидчика целью");
        helper.runAfterDelay(70, () -> {
            ray.ram(player);
            helper.assertTrue(player.hasEffect(MobEffects.DARKNESS), "таран не окутал Тьмой");
            helper.succeed();
        });
    }

    /** Мотылёк летит к свету: среди новых целей есть места у светокамня. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void etherMothSeeksLight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(4, 2, 4), Blocks.GLOWSTONE);
        EtherMoth moth = helper.spawn(Reg.ETHER_MOTH.get(), new BlockPos(1, 2, 1));
        moth.setNoAi(true);
        helper.assertTrue(moth.isNoGravity(), "мотылёк должен летать");
        helper.runAfterDelay(20, () -> { // свет разошёлся
            int lit = 0;
            for (int i = 0; i < 40; i++) {
                moth.pickTarget();
                if (moth.flightTarget() != null && level.getBrightness(LightLayer.BLOCK, moth.flightTarget()) >= 10) lit++;
            }
            helper.assertTrue(lit >= 5, "к свету полетел " + lit + " раз из 40");
            helper.succeed();
        });
    }

    /** У лабиринта и под островом скат не появляется: нужен открытый воздух над точкой. */
    @GameTest(template = "empty")
    public static void voidRayNeedsOpenAir(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var ray = arcanum.mob.Fauna.spawnRayNear(level, helper.absolutePos(new BlockPos(2, 1, 2)).getCenter(), net.minecraft.util.RandomSource.create(5));
        helper.assertTrue(ray == null || level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, ray.getBlockX(), ray.getBlockZ())
                <= ray.getY(), "скат появился под блоками");
        if (ray != null) ray.discard();
        helper.succeed();
    }
}
