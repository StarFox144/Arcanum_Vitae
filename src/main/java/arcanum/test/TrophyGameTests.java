package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.gear.BossTrophies;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Трофеи боссов п. 4.112: разлом копья Порога, хлёст студенистого хлыста (притянуть и притянуться), набат кистеня
 * (удар, отброс, отбитая стрела), стежок и третий укол Иглы Ткача. Площадка 5×5 в барьерах — разлом и рывок упираются
 * в стену; волны задевают соседей — у каждого теста свой пакет.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class TrophyGameTests {
    private TrophyGameTests() {}

    private static Mob zombie(GameTestHelper helper, double x, double z) {
        Mob m = helper.spawnWithNoFreeWill(EntityType.HUSK, new BlockPos(0, 2, 0)); // кадавр: зомби горит на солнце, а тест ждёт разлом
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        m.moveTo(at.x, at.y, at.z, 180f, 0f);
        return m;
    }

    /** Игрок на выживании в точке (x, z) площадки, лицом на +z площадки (yaw 0 после поворота шаблона не меняется). */
    private static ServerPlayer player(GameTestHelper helper, double x, double z) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        p.moveTo(at.x, at.y, at.z, 0f, 0f);
        p.setYHeadRot(0f);
        return p;
    }

    /** Пол площадки на уровне ног (y 1): разлом идёт только по полу, а мир под шаблоном бывает ниже. */
    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++)
            helper.setBlock(new BlockPos(x, 1, z), net.minecraft.world.level.block.Blocks.SMOOTH_STONE);
    }

    /** Мобов убрать, тестовых игроков увести далеко — иначе они попадут под волны следующих пакетов. */
    private static void finish(GameTestHelper helper, net.minecraft.world.entity.Entity... es) {
        for (var e : es) {
            if (e instanceof ServerPlayer p) p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
            else e.discard();
        }
        helper.succeed();
    }

    /** Разлом: идёт по полу до стены, стоящего на линии ранит и подбрасывает, стоящего в стороне не трогает. */
    @GameTest(template = "empty", batch = "trophy_rift", timeoutTicks = 60)
    public static void thresholdRift(GameTestHelper helper) {
        floor(helper);
        ServerPlayer p = player(helper, 1.5, 0.5);
        Mob line = zombie(helper, 1.5, 3.0), side = zombie(helper, 4.3, 3.0);
        float hl = line.getHealth(), hs = side.getHealth();
        int len = BossTrophies.rift(helper.getLevel(), p);
        helper.assertTrue(len >= 2 && len < BossTrophies.RIFT_LENGTH, "разлом упёрся в стену: " + len);
        helper.runAfterDelay(len + 3, () -> {
            helper.assertTrue(line.getHealth() < hl, "на линии ранен: " + line.getHealth() + " из " + hl);
            helper.assertTrue(side.getHealth() == hs, "в 2,8 блока в стороне — цел");
            finish(helper, p, line, side);
        });
    }

    /** Хлёст: существо на пути притягивает к игроку (ранено, вязнет); без существа — игрока тянет к стене. */
    @GameTest(template = "empty", batch = "trophy_lash")
    public static void jellyLash(GameTestHelper helper) {
        ServerPlayer p = player(helper, 1.5, 0.5);
        Mob target = zombie(helper, 1.5, 3.5);
        float ht = target.getHealth();
        helper.assertTrue(BossTrophies.lash(helper.getLevel(), p) == BossTrophies.Lash.PULL, "зомби на пути — притянуть");
        helper.assertTrue(target.getHealth() < ht, "притянутый ранен");
        helper.assertTrue(target.getDeltaMovement().z < -0.3, "летит к игроку: " + target.getDeltaMovement());
        helper.assertTrue(target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "притянутый вязнет");
        target.discard();
        helper.assertTrue(BossTrophies.lash(helper.getLevel(), p) == BossTrophies.Lash.GRAPPLE, "впереди только стена — притянуться");
        helper.assertTrue(p.getDeltaMovement().z > 0.5, "игрока тянет к стене: " + p.getDeltaMovement());
        p.setYRot(180f);
        p.setXRot(-89f);
        helper.assertTrue(BossTrophies.lash(helper.getLevel(), p) != BossTrophies.Lash.PULL, "в небе некого тянуть");
        finish(helper, p);
    }

    /** Набат: ближних бьёт сильнее, всех в радиусе отбрасывает от игрока, дальних не трогает; чужую стрелу отбивает. */
    @GameTest(template = "empty", batch = "trophy_toll")
    public static void tollRing(GameTestHelper helper) {
        ServerPlayer p = player(helper, 2.5, 2.5);
        Mob near = zombie(helper, 2.5, 4.0), mid = zombie(helper, 7.0, 2.5), far = zombie(helper, 2.5, 11.5);
        float hn = near.getHealth(), hm = mid.getHealth(), hf = far.getHealth(), hp = p.getHealth();
        Arrow arrow = new Arrow(EntityType.ARROW, helper.getLevel());
        arrow.setOwner(near);
        arrow.moveTo(p.getX(), p.getY() + 1.4, p.getZ() + 2.0);
        arrow.setDeltaMovement(0, 0, -1.2);
        helper.getLevel().addFreshEntity(arrow);
        int n = BossTrophies.toll(helper.getLevel(), p);
        helper.assertTrue(n >= 2, "задеты двое, вышло " + n);
        float lostNear = hn - near.getHealth(), lostMid = hm - mid.getHealth();
        helper.assertTrue(lostNear > lostMid && lostMid > 0f, "ближнему больнее: " + lostNear + " против " + lostMid);
        helper.assertTrue(near.getDeltaMovement().z > 0.2 && mid.getDeltaMovement().x > 0.2, "отброшены от игрока");
        helper.assertTrue(far.getHealth() == hf, "в 9 блоках — цел");
        helper.assertTrue(p.getHealth() == hp, "сам себя не бьёт");
        helper.assertTrue(arrow.getOwner() == p && arrow.getDeltaMovement().z > 0.5, "стрела отбита: " + arrow.getDeltaMovement());
        arrow.discard();
        finish(helper, p, near, mid, far);
    }

    /** Стежок: рывок до стены, задетый на пути ранен и связан, стоящий в стороне цел. */
    @GameTest(template = "empty", batch = "trophy_stitch")
    public static void needleStitch(GameTestHelper helper) {
        ServerPlayer p = player(helper, 1.5, 0.5);
        Mob line = zombie(helper, 1.5, 2.5), side = zombie(helper, 4.4, 2.5);
        float hl = line.getHealth(), hs = side.getHealth();
        double z0 = p.getZ();
        int n = BossTrophies.stitch(helper.getLevel(), p);
        helper.assertTrue(n == 1, "задет один, вышло " + n);
        helper.assertTrue(p.getZ() - z0 > 2.0 && p.getZ() - z0 < BossTrophies.STITCH_RANGE, "рывок вперёд до стены: " + (p.getZ() - z0));
        helper.assertTrue(line.getHealth() < hl, "на пути ранен");
        MobEffectInstance slow = line.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(slow != null && slow.getAmplifier() >= 5, "на пути связан петлёй");
        helper.assertTrue(side.getHealth() == hs && !side.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "в стороне — цел");
        finish(helper, p, line, side);
    }

    /** Игла: третий укол подряд связывает, счёт начинается заново; игла — меч, остальные трофеи — под Остроту. */
    @GameTest(template = "empty", batch = "trophy_needle")
    public static void needleThirdHit(GameTestHelper helper) {
        ServerPlayer p = player(helper, 1.5, 0.5);
        Mob target = zombie(helper, 1.5, 2.5);
        var needle = new ItemStack(Reg.NEEDLE_RAPIER.get());
        needle.getItem().postHurtEnemy(needle, target, p);
        needle.getItem().postHurtEnemy(needle, target, p);
        helper.assertFalse(target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "после двух уколов — свободен");
        needle.getItem().postHurtEnemy(needle, target, p);
        MobEffectInstance slow = target.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(slow != null && slow.getAmplifier() >= 5, "третий укол — петля");
        helper.assertFalse(BossTrophies.stitchHit(helper.getLevel(), target), "счёт сброшен: четвёртый — снова первый");
        helper.assertTrue(needle.is(ItemTags.SWORDS), "игла — меч");
        for (var item : new net.minecraft.world.item.Item[]{Reg.THRESHOLD_SPEAR.get(), Reg.JELLY_WHIP.get(), Reg.TOLL_FLAIL.get()})
            helper.assertTrue(new ItemStack(item).is(ItemTags.SHARP_WEAPON_ENCHANTABLE), item + ": под Остроту");
        finish(helper, p, target);
    }
}
