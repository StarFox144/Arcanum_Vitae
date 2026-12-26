package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.accessory.Accessories;
import arcanum.boss.ChoirSinger;
import arcanum.boss.MadMage;
import arcanum.boss.WorldWeaver;
import arcanum.core.Reg;
import arcanum.fate.Fated;
import arcanum.fate.FateItems;
import arcanum.fate.FateRecord;
import arcanum.fate.Relics;
import arcanum.fate.Reweaving;
import arcanum.fate.Weave;
import arcanum.fate.logic.FateMath;
import arcanum.fate.logic.FateMath.Boss;
import arcanum.fate.logic.FateMath.Pattern;
import arcanum.research.PlayerKnowledge;
import arcanum.staff.Casting;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static arcanum.test.MageGameTests.finish;
import static arcanum.test.MageGameTests.husk;
import static arcanum.test.MageGameTests.lost;
import static arcanum.test.MageGameTests.mage;
import static arcanum.test.MageGameTests.staff;
import static arcanum.test.MageGameTests.whenReady;
import static arcanum.test.MageGameTests.yard;

/** Узлы судьбы (п. 4.144). Узоры проверяются на кадавре: вплести судьбу можно в любое существо. */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class FateGameTests {
    private FateGameTests() {}

    private static void strike(LivingEntity target, net.minecraft.world.damagesource.DamageSource source, float damage) {
        target.invulnerableTime = 0;
        target.hurt(source, damage);
    }

    private static ServerPlayer mortal(GameTestHelper helper, Vec3 at) {
        ServerPlayer p = MageGameTests.player(helper, at, null);
        p.getAbilities().invulnerable = false;
        return p;
    }

    /** Первые три секунды после входа игрок неуязвим. */
    private static final int SOFT = 72;

    private static void at(ServerPlayer p, Vec3 v) {
        p.moveTo(v.x, v.y, v.z, 180, 0);
        p.setHealth(p.getMaxHealth());
        p.invulnerableTime = 0;
        p.removeAllEffects();
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        return p.getInventory().countItem(item);
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "fate_weave")
    public static void fateWeave(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        whenReady(helper, c, () -> {
            var src = level.damageSources().generic();
            Mob boss = husk(level, c, 0, 0), victim = husk(level, c, 4, 0);
            Reweaving.weave(level, boss, 5, List.of(Pattern.WARD), false);
            strike(boss, src, 30);
            helper.assertTrue(Math.abs(lost(boss) - 10) < 0.1, "на пятом витке доходит треть: " + lost(boss));
            strike(victim, level.damageSources().mobAttack(boss), 10);
            helper.assertTrue(Math.abs(lost(victim) - 20) < 0.1, "и бьёт вдвое больнее: " + lost(victim));
            // кокон на 75 %
            strike(boss, src, 130);
            Weave w = Reweaving.of(boss);
            helper.assertTrue(Math.abs(w.ward() - 200 * FateMath.WARD_SHARE) < 0.1, "кокон раскрылся: " + w.ward());
            float was = boss.getHealth();
            strike(boss, src, 30);
            helper.assertTrue(boss.getHealth() == was && w.ward() > 0 && w.ward() < 5, "удар увяз: " + w.ward());
            strike(boss, src, 30);
            helper.assertTrue(boss.getHealth() == was && w.ward() == 0, "кокон лопнул");
            strike(boss, src, 30);
            helper.assertTrue(boss.getHealth() < was, "и снова уязвим");
            // виток и узоры переживают сохранение
            var saved = Weave.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, w).getOrThrow();
            Weave back = Weave.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved).getOrThrow();
            helper.assertTrue(back.coil == 5 && back.patterns.equals(w.patterns) && back.group.equals(w.group), "сохранение");
            finish(helper, c);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "fate_needle")
    public static void fateNeedlesAndEcho(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        Vec3 spot = Vec3.atBottomCenterOf(c).add(0, 0, 6), away = spot.add(5, 0, 0);
        ServerPlayer p = mortal(helper, spot);
        whenReady(helper, c, () -> helper.runAfterDelay(SOFT, () -> {
            Mob boss = husk(level, c, 0, 0);
            Reweaving.weave(level, boss, 1, List.of(Pattern.ECHO), false);
            at(p, spot);
            Reweaving.needle(level, boss, p.position());
            helper.runAfterDelay(FateMath.NEEDLE_DELAY - 3, () -> helper.assertTrue(p.getHealth() == p.getMaxHealth(), "до удара — только метка"));
            helper.runAfterDelay(FateMath.NEEDLE_DELAY + 2, () -> {
                helper.assertTrue(p.getHealth() < p.getMaxHealth(), "игла ранит того, кто остался на метке");
                at(p, spot);
                Reweaving.needle(level, boss, p.position());
                at(p, away);
            });
            helper.runAfterDelay(2 * FateMath.NEEDLE_DELAY + 6, () -> {
                helper.assertTrue(p.getHealth() == p.getMaxHealth(), "кто отошёл — цел: " + p.getHealth());
                strike(p, level.damageSources().mobAttack(boss), 2); // эхо отвечает на этот удар
                at(p, away);
            });
            helper.runAfterDelay(2 * FateMath.NEEDLE_DELAY + 6 + FateMath.ECHO_DELAY + 3, () -> {
                helper.assertTrue(p.getHealth() < p.getMaxHealth(), "эхо бьёт в то же место");
                finish(helper, c, p);
            });
        }));
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "fate_thorns")
    public static void fateThornsThirstTether(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        Vec3 mid = Vec3.atBottomCenterOf(c);
        ServerPlayer p = mortal(helper, mid.add(0, 0, 3));
        whenReady(helper, c, () -> helper.runAfterDelay(SOFT, () -> {
            Mob boss = husk(level, c, 0, 0);
            Reweaving.weave(level, boss, 1, List.of(Pattern.THORNS, Pattern.LEECH), false);
            at(p, mid.add(0, 0, 3));
            strike(boss, level.damageSources().playerAttack(p), 28);
            helper.assertTrue(Math.abs(lost(p) - 4) < 0.2, "шипы вернули пятую часть от двадцати: " + lost(p));
            at(p, mid.add(0, 0, 3));
            strike(boss, level.damageSources().generic(), 28);
            helper.assertTrue(p.getHealth() == p.getMaxHealth(), "чужой удар шипы не трогают");
            float was = boss.getHealth();
            strike(p, level.damageSources().mobAttack(boss), 4);
            helper.assertTrue(boss.getHealth() > was, "жажда: босс лечится от раны игрока");
            // привязь
            Reweaving.weave(level, boss, 1, List.of(), false);
            at(p, mid.add(0, 0, 14));
            Reweaving.tie(level, boss, Reweaving.of(boss), p);
            // без узора «Привязь» её никто не ведёт — перевязываем уже с ним
            Reweaving.weave(level, boss, 1, List.of(Pattern.TETHER), false);
            Reweaving.tie(level, boss, Reweaving.of(boss), p);
            helper.runAfterDelay(FateMath.TETHER_TICKS + 3, () -> {
                helper.assertTrue(p.getHealth() < p.getMaxHealth(), "далеко — дёрнуло");
                at(p, mid.add(0, 0, 6));
                Reweaving.tie(level, boss, Reweaving.of(boss), p);
            });
            helper.runAfterDelay(2 * FateMath.TETHER_TICKS + 8, () -> {
                helper.assertTrue(p.getHealth() == p.getMaxHealth(), "близко — нить лопнула: " + p.getHealth());
                finish(helper, c, p);
            });
        }));
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "fate_choir")
    public static void fateChoirRewardsOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        ServerPlayer p = MageGameTests.player(helper, Vec3.atBottomCenterOf(c).add(0, 0, 8), null);
        whenReady(helper, c, () -> {
            var choir = new ArrayList<>(ChoirSinger.summon(level, c, null));
            choir.sort(Comparator.comparing(s -> s.voice() == ChoirSinger.Voice.SILENCER ? 0 : s.voice() == ChoirSinger.Voice.HERALD ? 1 : 2));
            choir.forEach(s -> s.setNoAi(true));
            Reweaving.weave(level, choir.get(1), 2, List.of(Pattern.THORNS), true);
            for (ChoirSinger s : choir) helper.assertTrue(Reweaving.woven(s) && Reweaving.of(s).group.equals(Reweaving.of(choir.get(0)).group), "узел берёт весь Хор");
            var src = level.damageSources().generic();
            strike(choir.get(0), src, 100000);
            strike(choir.get(1), src, 100000);
            helper.assertTrue(count(p, Reg.FATE_THREAD.get()) == 0 && FateRecord.of(p).best(Boss.CHOIR) == 0, "пока поёт хоть один — награды нет");
            strike(choir.get(2), src, 100000);
            helper.assertTrue(choir.stream().noneMatch(LivingEntity::isAlive), "все умолкли");
            helper.assertTrue(count(p, Reg.FATE_THREAD.get()) == 3, "три нити за второй виток: " + count(p, Reg.FATE_THREAD.get()));
            helper.assertTrue(count(p, Reg.RELICS.get(Boss.CHOIR).get()) == 1, "реликвия за первую победу");
            helper.assertTrue(FateRecord.of(p).best(Boss.CHOIR) == 2 && FateRecord.of(p).best(Boss.MAGE) == 0, "запись о витке");
            finish(helper, c, p);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "fate_knot")
    public static void fateKnot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        ServerPlayer p = MageGameTests.player(helper, Vec3.atBottomCenterOf(c).add(0, 0, 8), null);
        whenReady(helper, c, () -> {
            MadMage m = mage(level, c, 0, 0);
            helper.assertTrue("no_boss".equals(FateItems.Knot.refuse(p, null)), "не в кого");
            helper.assertTrue("not_yet".equals(FateItems.Knot.refuse(p, m)), "сначала Ткач");
            PlayerKnowledge.of(p).doneEntries.add(WorldWeaver.FINALE);
            m.setHealth(m.getMaxHealth() * 0.8f);
            helper.assertTrue("late".equals(FateItems.Knot.refuse(p, m)), "бой уже идёт");
            m.setHealth(m.getMaxHealth());
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Reg.FATE_KNOT.get(), 2));
            p.moveTo(c.getX() + 0.5, c.getY(), c.getZ() + 8.5, 180, 0);
            p.gameMode.useItem(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND);
            Weave w = Reweaving.of(m);
            helper.assertTrue(w != null && w.coil == 1 && w.patterns.size() == 1, "первый виток, один узор");
            helper.assertTrue(p.getMainHandItem().getCount() == 1, "узел потрачен");
            helper.assertTrue("already".equals(FateItems.Knot.refuse(p, m)), "второй раз нельзя");
            m.discard(); // все ушли — босс уснул
            helper.runAfterDelay(4, () -> {
                var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(c).inflate(6), i -> i.getItem().is(Reg.FATE_KNOT.get()));
                helper.assertTrue(drops.size() == 1, "узел вернулся на арену: " + drops.size());
                finish(helper, c, p);
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "fate_sewn")
    public static void fateSewing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = MageGameTests.player(helper, Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(2, 1, 2))), null);
        ItemStack thread = new ItemStack(Reg.FATE_THREAD.get(), 16);
        p.getInventory().setItem(9, new ItemStack(Items.IRON_SWORD));
        p.getInventory().setItem(10, new ItemStack(Items.DIAMOND_CHESTPLATE));
        p.getInventory().setItem(11, new ItemStack(Items.DIRT));
        p.getInventory().setItem(12, staff(Sigil.SPARK));
        Slot sword = p.inventoryMenu.getSlot(9), plate = p.inventoryMenu.getSlot(10), dirt = p.inventoryMenu.getSlot(11), rod = p.inventoryMenu.getSlot(12);
        helper.assertTrue(!thread.overrideStackedOnOther(dirt, ClickAction.SECONDARY, p) && !thread.overrideStackedOnOther(sword, ClickAction.PRIMARY, p), "в землю не вшить, левой кнопкой — тоже");
        for (int i = 0; i < 5; i++) helper.assertTrue(thread.overrideStackedOnOther(sword, ClickAction.SECONDARY, p), "стежок " + i);
        helper.assertTrue(Fated.level(sword.getItem()) == 5 && thread.getCount() == 1, "пять ступеней за пятнадцать нитей: осталось " + thread.getCount());
        helper.assertTrue(!Fated.sew(sword.getItem(), new ItemStack(Reg.FATE_THREAD.get(), 64)), "шестой ступени нет");
        thread.overrideStackedOnOther(plate, ClickAction.SECONDARY, p);
        helper.assertTrue(Fated.level(plate.getItem()) == 1 && thread.isEmpty(), "и кираса");
        ItemStack more = new ItemStack(Reg.FATE_THREAD.get(), 3);
        Fated.sew(rod.getItem(), more);
        Fated.sew(rod.getItem(), more);
        helper.assertTrue(Math.abs(Fated.costFactor(rod.getItem()) - 0.92f) < 1e-4 && Math.abs(Fated.powerFactor(rod.getItem()) - 1.08f) < 1e-4, "посох: 8 %");
        double plain = sum(new ItemStack(Items.IRON_SWORD), EquipmentSlot.MAINHAND, Attributes.ATTACK_DAMAGE), sharp = sum(sword.getItem(), EquipmentSlot.MAINHAND, Attributes.ATTACK_DAMAGE);
        helper.assertTrue(Math.abs(sharp - plain - 5) < 1e-3, "+5 к урону: " + plain + " и " + sharp);
        helper.assertTrue(sum(plate.getItem(), EquipmentSlot.CHEST, Attributes.MAX_HEALTH) == 1 && sum(plate.getItem(), EquipmentSlot.HEAD, Attributes.MAX_HEALTH) == 0, "+1 к здоровью, и только на теле");
        p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
        helper.succeed();
    }

    private static double sum(ItemStack stack, EquipmentSlot slot, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> what) {
        double[] n = {0};
        stack.forEachModifier(slot, (a, m) -> {
            if (a.is(what)) n[0] += m.amount();
        });
        return n[0];
    }

    private static void wear(ServerPlayer p, Boss neck, Boss ring, Boss second) {
        Accessories.of(p).setAll(List.of(ItemStack.EMPTY, relic(neck), relic(ring), relic(second)));
    }

    private static ItemStack relic(Boss b) {
        return b == null ? ItemStack.EMPTY : new ItemStack(Reg.RELICS.get(b).get());
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "fate_relics")
    public static void fateRelicsOfDefence(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        Vec3 spot = Vec3.atBottomCenterOf(c).add(0, 0, 3);
        ServerPlayer p = mortal(helper, spot);
        whenReady(helper, c, () -> helper.runAfterDelay(SOFT, () -> {
            Mob foe = husk(level, c, 0, 0);
            var hit = level.damageSources().mobAttack(foe);
            // Кольцо Порога: слабый удар проходит, сильный гаснет, второй сильный — уже нет
            wear(p, null, Boss.GUARDIAN, null);
            at(p, spot);
            strike(p, hit, 2);
            helper.assertTrue(lost(p) > 0, "слабый удар кольцо не тратит");
            at(p, spot);
            strike(p, hit, 12);
            helper.assertTrue(lost(p) == 0, "сильный удар погашен: " + lost(p));
            strike(p, hit, 12);
            helper.assertTrue(lost(p) > 0, "кольцо остывает");
            // Слеза Матери
            wear(p, Boss.MOTHER, null, null);
            at(p, spot);
            p.setHealth(7);
            strike(p, hit, 2);
            helper.assertTrue(Math.abs(p.getHealth() - (5 + FateMath.TEAR_HEAL)) < 0.6, "слеза лечит: " + p.getHealth());
            // Веретено Ткача: раз спасает, второй раз — нет (проверяем по времени, игрок теста не должен умереть)
            wear(p, Boss.WEAVER, null, null);
            at(p, spot);
            strike(p, hit, 500);
            helper.assertTrue(p.isAlive() && Math.abs(p.getHealth() - FateMath.SPINDLE_HEALTH) < 0.1, "веретено вернуло к жизни: " + p.getHealth());
            helper.assertTrue(p.getCooldowns().isOnCooldown(Reg.RELICS.get(Boss.WEAVER).get()), "и остывает");
            // Перстень Королевы
            wear(p, null, Boss.QUEEN, null);
            at(p, spot);
            strike(p, hit, 1);
            var bees = level.getEntitiesOfClass(Bee.class, new AABB(c).inflate(12));
            helper.assertTrue(bees.size() == FateMath.SIGNET_BEES && bees.stream().allMatch(b -> b.getTarget() == foe), "две пчелы на обидчика: " + bees.size());
            finish(helper, c, p);
        }));
    }

    @GameTest(template = "empty", timeoutTicks = 300, batch = "fate_fork")
    public static void fateRelicsOfStaff(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos c = yard(helper);
        ServerPlayer p = MageGameTests.player(helper, Vec3.atBottomCenterOf(c).add(0, 0, 8), Sigil.SPARK);
        wear(p, null, Boss.CHOIR, null);
        whenReady(helper, c, () -> {
            Mob foe = husk(level, c, 0, 2);
            ItemStack rod = p.getMainHandItem();
            float[] spent = new float[6];
            for (int i = 0; i < 6; i++) {
                float was = StaffItem.data(rod).ether();
                p.getCooldowns().removeCooldown(rod.getItem());
                helper.assertTrue(Casting.cast(p, rod), "печать " + i);
                spent[i] = was - StaffItem.data(rod).ether();
            }
            helper.assertTrue(spent[3] > 0 && spent[4] == 0 && spent[5] > 0, "пятая печать даром: " + java.util.Arrays.toString(spent));
            // Петля: печать повторяется сама и даром
            float ether = StaffItem.data(rod).ether();
            int before = level.getEntities(p, p.getBoundingBox().inflate(20)).size();
            Relics.again(p, rod, Sigil.SPARK, 1f);
            helper.runAfterDelay(FateMath.LOOP_DELAY + 2, () -> {
                helper.assertTrue(StaffItem.data(p.getMainHandItem()).ether() >= ether, "эфир не тратится");
                helper.assertTrue(level.getEntities(p, p.getBoundingBox().inflate(20)).size() > before || lost(foe) > 0, "искра вылетела ещё раз");
                finish(helper, c, p);
            });
        });
    }
}
