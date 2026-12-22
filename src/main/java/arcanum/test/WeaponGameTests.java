package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.accessory.Accessories;
import arcanum.core.Reg;
import arcanum.gear.PrismBow;
import arcanum.gear.ThrownSpear;
import arcanum.gear.Weapons;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Оружие п. 4.111: удар кинжала в спину, цепная молния копья и бросок, взмах косы с вампиризмом, удар молота о землю,
 * износ янтаря, янтарный оберег, стихии призматитового лука. Волны и дуги задевают соседей — у каждого теста свой пакет.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class WeaponGameTests {
    private WeaponGameTests() {}

    private static Mob zombie(GameTestHelper helper, double x, double z, float yaw) {
        Mob m = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(0, 2, 0));
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        m.moveTo(at.x, at.y, at.z, yaw, 0f);
        m.setYHeadRot(yaw);
        m.yBodyRot = yaw;
        return m;
    }

    /** Игрок на выживании (у тестового по умолчанию творческий режим) в точке (x, z) площадки, лицом по yaw. */
    private static ServerPlayer player(GameTestHelper helper, double x, double z, float yaw) {
        ServerPlayer p = helper.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.SURVIVAL);
        Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
        p.moveTo(at.x, at.y, at.z, yaw, 0f);
        p.setYHeadRot(yaw);
        return p;
    }

    /**
     * Убрать своих: мобы за площадкой и тестовые игроки иначе остаются в мире и попадают под взмах и волну следующих
     * пакетов (п. 4.86) — мобов убрать, игроков увести далеко.
     */
    private static void finish(GameTestHelper helper, net.minecraft.world.entity.Entity... es) {
        for (var e : es) {
            if (e instanceof ServerPlayer p) p.teleportTo(p.getX() + 4000, 300, p.getZ() + 4000);
            else e.discard();
        }
        helper.succeed();
    }

    /** Кинжал: удар сзади — вдвое (бонус равен урону), спереди и сбоку — без бонуса; раненый светится. */
    @GameTest(template = "empty", batch = "weapon_dagger")
    public static void daggerBackstab(GameTestHelper helper) {
        Mob target = zombie(helper, 3.5, 3.5, 0f); // смотрит на +z
        Mob back = zombie(helper, 3.5, 1.5, 0f), front = zombie(helper, 3.5, 5.5, 180f), side = zombie(helper, 5.5, 3.5, 90f);
        helper.assertTrue(Weapons.behind(back, target), "сзади — в спину");
        helper.assertFalse(Weapons.behind(front, target), "спереди — не в спину");
        helper.assertFalse(Weapons.behind(side, target), "сбоку — не в спину");
        var dagger = (Weapons.Dagger) Reg.LUMINITE_DAGGER.get();
        helper.assertTrue(dagger.getAttackDamageBonus(target, 4f, target.damageSources().mobAttack(back)) == 4f, "в спину — урон вдвое");
        helper.assertTrue(dagger.getAttackDamageBonus(target, 4f, target.damageSources().mobAttack(front)) == 0f, "в лицо — без бонуса");
        dagger.postHurtEnemy(new ItemStack(dagger), target, back);
        helper.assertTrue(target.hasEffect(MobEffects.GLOWING), "раненый светится");
        finish(helper, target, back, front, side);
    }

    /** Молния копья: перескакивает на ближайших по цепочке, не дальше радиуса и не больше заданного числа. */
    @GameTest(template = "empty", batch = "weapon_chain")
    public static void spearChain(GameTestHelper helper) {
        ServerPlayer owner = player(helper, 0.5, 0.5, 0f);
        Mob first = zombie(helper, 1.5, 3.5, 0f), second = zombie(helper, 4.5, 3.5, 0f), third = zombie(helper, 7.5, 3.5, 0f);
        Mob far = zombie(helper, 16.5, 3.5, 0f);
        float h2 = second.getHealth(), h3 = third.getHealth(), hf = far.getHealth();
        List<LivingEntity> hit = ThrownSpear.chain(helper.getLevel(), first, owner, first, ThrownSpear.ARCS, ThrownSpear.ARC_DAMAGE,
                ThrownSpear.ARC_RANGE);
        helper.assertTrue(hit.size() == 2 && hit.get(0) == second && hit.get(1) == third, "цепочка: второй, затем третий — " + hit);
        helper.assertTrue(second.getHealth() < h2 && third.getHealth() < h3, "задетые ранены");
        helper.assertTrue(far.getHealth() == hf, "дальний (9 блоков от третьего) цел");
        helper.assertFalse(hit.contains(owner), "хозяина молния не бьёт");
        finish(helper, owner, first, second, third, far);
    }

    /** Бросок: зажатое копьё летит (сущность в мире), коротко зажатое — нет; у выжившего копьё уходит из рук. */
    @GameTest(template = "empty", batch = "weapon_throw")
    public static void spearThrow(GameTestHelper helper) {
        ServerPlayer p = player(helper, 2.5, 2.5, 0f);
        ItemStack spear = new ItemStack(Reg.STORM_QUARTZ_SPEAR.get());
        p.setItemInHand(InteractionHand.MAIN_HAND, spear);
        var item = (Weapons.Spear) spear.getItem();
        int full = item.getUseDuration(spear, p);
        item.releaseUsing(spear, helper.getLevel(), p, full - 3);
        helper.assertTrue(thrown(helper).isEmpty(), "3 тика — рано, копьё не летит");
        item.releaseUsing(spear, helper.getLevel(), p, full - Weapons.Spear.THROW_TICKS);
        List<ThrownSpear> out = thrown(helper);
        helper.assertTrue(out.size() == 1, "копьё брошено, в мире " + out.size());
        helper.assertTrue(out.get(0).getDeltaMovement().length() > 1.5, "летит быстро");
        helper.assertTrue(out.get(0).spearItem().is(Reg.STORM_QUARTZ_SPEAR.get()), "в полёте — то самое копьё");
        helper.assertTrue(p.getMainHandItem().isEmpty(), "из рук ушло");
        out.forEach(ThrownSpear::discard);
        finish(helper, p);
    }

    private static List<ThrownSpear> thrown(GameTestHelper helper) {
        return helper.getLevel().getEntitiesOfClass(ThrownSpear.class, new net.minecraft.world.phys.AABB(helper.absolutePos(BlockPos.ZERO)).inflate(12));
    }

    /** Коса: взмах задевает всех в дуге 110° впереди в 3,5 блока, кроме главной цели; сзади и далеко — нет. */
    @GameTest(template = "empty", batch = "weapon_reap")
    public static void scytheReap(GameTestHelper helper) {
        ServerPlayer p = player(helper, 3.5, 1.5, 0f); // смотрит на +z
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.BLIGHTGLASS_SCYTHE.get()));
        Mob main = zombie(helper, 3.5, 3.5, 180f), left = zombie(helper, 2.0, 3.8, 180f), right = zombie(helper, 5.0, 3.8, 180f);
        Mob behind = zombie(helper, 3.5, -0.5, 0f), far = zombie(helper, 3.5, 6.5, 180f);
        float hm = main.getHealth(), hb = behind.getHealth(), hf = far.getHealth();
        int n = Weapons.reap(p, main);
        helper.assertTrue(n >= 2, "задеты двое по бокам, вышло " + n);
        helper.assertTrue(left.getHealth() < left.getMaxHealth() && right.getHealth() < right.getMaxHealth(), "бока ранены");
        helper.assertTrue(main.getHealth() == hm, "главную цель бьёт сам удар, не взмах");
        helper.assertTrue(behind.getHealth() == hb && far.getHealth() == hf, "сзади и в 5 блоках — целы");
        finish(helper, p, main, left, right, behind, far);
    }

    /** Коса пьёт: косарь лечится на 20 % нанесённого урона; убийство косой копит Искажение (проверяется событием). */
    @GameTest(template = "empty", batch = "weapon_lifesteal")
    public static void scytheLifesteal(GameTestHelper helper) {
        ServerPlayer p = player(helper, 2.5, 1.5, 0f);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.BLIGHTGLASS_SCYTHE.get()));
        p.setHealth(10f);
        Mob target = zombie(helper, 2.5, 3.0, 180f);
        target.hurt(p.damageSources().playerAttack(p), 5f);
        float healed = p.getHealth() - 10f;
        helper.assertTrue(healed > 0.5f && healed <= 5f * Weapons.LIFESTEAL + 1e-4f, "лечение " + healed + " — до 20% урона");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Reg.LUMINITE_DAGGER.get()));
        float before = p.getHealth();
        Mob other = zombie(helper, 4.5, 3.0, 180f);
        other.hurt(p.damageSources().playerAttack(p), 5f);
        helper.assertTrue(p.getHealth() == before, "кинжал кровь не пьёт");
        finish(helper, p, target, other);
    }

    /** Молот: волна бьёт и поджигает всех в 4,5 блока (ближних сильнее), дальних не трогает; хозяина — тоже. */
    @GameTest(template = "empty", batch = "weapon_slam")
    public static void hammerSlam(GameTestHelper helper) {
        ServerPlayer p = player(helper, 1.5, 1.5, 0f);
        Mob near = zombie(helper, 1.5, 3.5, 0f), mid = zombie(helper, 5.0, 1.5, 0f), far = zombie(helper, 7.5, 7.5, 0f);
        float hn = near.getHealth(), hm = mid.getHealth(), hf = far.getHealth(), hp = p.getHealth();
        int n = Weapons.slam(helper.getLevel(), p);
        helper.assertTrue(n >= 2, "задеты двое, вышло " + n);
        float lostNear = hn - near.getHealth(), lostMid = hm - mid.getHealth();
        helper.assertTrue(lostNear > lostMid && lostMid > 0f, "ближнему больнее: " + lostNear + " против " + lostMid);
        helper.assertTrue(near.isOnFire() && mid.isOnFire(), "задетые горят");
        helper.assertTrue(near.getDeltaMovement().y > 0.2, "волна подбрасывает");
        helper.assertTrue(far.getHealth() == hf && !far.isOnFire(), "в 8 блоках — цел");
        helper.assertTrue(p.getHealth() == hp, "сам себя не бьёт");
        finish(helper, p, near, mid, far);
    }

    /** Янтарь бережёт: около 30 % износа не тратится; инструменты — в своих тегах, кинжал и коса — мечи. */
    @GameTest(template = "empty", batch = "weapon_amber")
    public static void amberWear(GameTestHelper helper) {
        RandomSource r = RandomSource.create(7);
        int spent = Weapons.amberWear(10000, r);
        helper.assertTrue(spent > 6700 && spent < 7300, "из 10000 потрачено " + spent + ", нужно около 7000");
        helper.assertTrue(Weapons.amberWear(0, r) == 0, "нет износа — нечего тратить");
        helper.assertTrue(new ItemStack(Reg.AMBER_PICKAXE.get()).is(ItemTags.PICKAXES), "кирка — в теге кирок");
        helper.assertTrue(new ItemStack(Reg.AMBER_AXE.get()).is(ItemTags.AXES), "топор — в теге топоров");
        helper.assertTrue(new ItemStack(Reg.AMBER_SHOVEL.get()).is(ItemTags.SHOVELS), "лопата — в теге лопат");
        helper.assertTrue(new ItemStack(Reg.LUMINITE_DAGGER.get()).is(ItemTags.SWORDS)
                && new ItemStack(Reg.BLIGHTGLASS_SCYTHE.get()).is(ItemTags.SWORDS), "кинжал и коса — мечи (чары меча)");
        helper.assertTrue(new ItemStack(Reg.PRISMATITE_BOW.get()).is(ItemTags.BOW_ENCHANTABLE), "на лук ложатся чары лука");
        helper.succeed();
    }

    /** Оберег: враги в 5 блоках замедлены, мирные и дальние — нет; ударивший носителя вязнет (Медлительность II). */
    @GameTest(template = "empty", batch = "weapon_charm", timeoutTicks = 120)
    public static void amberCharm(GameTestHelper helper) {
        ServerPlayer p = player(helper, 1.5, 1.5, 0f);
        ItemStack charm = new ItemStack(Reg.AMBER_CHARM.get());
        TagKey<Item> neck = TagKey.create(Registries.ITEM, ArcanumMod.rl("accessories/neck"));
        helper.assertTrue(charm.is(neck), "оберег носят на шее");
        Mob near = zombie(helper, 1.5, 4.5, 0f), far = zombie(helper, 8.5, 8.5, 0f);
        Mob pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(2, 2, 3));
        int n = Weapons.charmPulse(p);
        helper.assertTrue(n == 1, "замедлен один враг, вышло " + n);
        helper.assertTrue(near.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "ближний враг вязнет");
        helper.assertFalse(far.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "дальний — нет");
        helper.assertFalse(pig.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "свинья — не враг");
        Accessories.of(p).setAll(List.of(ItemStack.EMPTY, charm, ItemStack.EMPTY, ItemStack.EMPTY));
        // у нового игрока 60 тиков неуязвимости — ударить после них
        helper.runAfterDelay(65, () -> {
            p.hurt(p.damageSources().mobAttack(far), 1f);
            var slow = far.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            helper.assertTrue(slow != null && slow.getAmplifier() == 1, "ударивший вязнет: Медлительность II");
            finish(helper, p, near, far, pig);
        });
    }

    /**
     * Лук: стихии по кругу огонь → лёд → гроза; огонь поджигает, лёд сковывает и замедляет, гроза перескакивает на
     * соседа; эфир берётся из посоха в инвентаре, без эфира стрела обычная.
     */
    @GameTest(template = "empty", batch = "weapon_bow")
    public static void prismBow(GameTestHelper helper) {
        ServerPlayer p = player(helper, 0.5, 0.5, 0f);
        ItemStack bow = new ItemStack(Reg.PRISMATITE_BOW.get());
        helper.assertTrue(PrismBow.next(bow) == PrismBow.Element.FIRE, "первая — огненная");
        var level = helper.getLevel();
        Mob a = zombie(helper, 3.5, 3.5, 0f), b = zombie(helper, 5.5, 3.5, 0f), c = zombie(helper, 3.5, 6.5, 0f);
        Arrow arrow = new Arrow(level, p, new ItemStack(net.minecraft.world.item.Items.ARROW), bow);
        PrismBow.strike(level, PrismBow.Element.FIRE, a, arrow, p);
        helper.assertTrue(a.isOnFire(), "огонь поджигает");
        PrismBow.strike(level, PrismBow.Element.FROST, c, arrow, p);
        var slow = c.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(slow != null && slow.getAmplifier() == 1 && c.isFullyFrozen(), "лёд сковывает и замедляет");
        float hb = b.getHealth();
        PrismBow.strike(level, PrismBow.Element.STORM, a, arrow, p);
        helper.assertTrue(b.getHealth() < hb, "гроза перескочила на соседа");
        // эфир: без посоха — нечем платить; с посохом — 4 эфира за стрелу
        helper.assertFalse(PrismBow.spendEther(p, PrismBow.ETHER_COST), "без посоха эфира нет");
        ItemStack staff = StaffItem.assemble(StaffParts.Shaft.SILVERWOOD, StaffParts.Cap.STARSILVER, "arcanum:ignis", 10f);
        p.getInventory().setItem(5, staff);
        helper.assertTrue(PrismBow.spendEther(p, PrismBow.ETHER_COST), "с посохом — платит");
        float left = StaffItem.data(p.getInventory().getItem(5)).ether();
        helper.assertTrue(Math.abs(left - 6f) < 1e-4f, "в посохе осталось " + left + ", нужно 6");
        Arrow shot = new Arrow(level, p, new ItemStack(net.minecraft.world.item.Items.ARROW), bow);
        double base = shot.getBaseDamage();
        ((PrismBow) bow.getItem()).customArrow(shot, new ItemStack(net.minecraft.world.item.Items.ARROW), bow);
        helper.assertTrue(PrismBow.element(shot) == PrismBow.Element.FIRE, "стрела заряжена огнём");
        helper.assertTrue(Math.abs(shot.getBaseDamage() - base * PrismBow.DAMAGE_MULT) < 1e-6, "урон стрелы ×1,25");
        helper.assertTrue(PrismBow.next(bow) == PrismBow.Element.FROST, "следующая — ледяная");
        Arrow plain = new Arrow(level, p, new ItemStack(net.minecraft.world.item.Items.ARROW), bow);
        ((PrismBow) bow.getItem()).customArrow(plain, new ItemStack(net.minecraft.world.item.Items.ARROW), bow);
        helper.assertTrue(PrismBow.element(plain) == null && PrismBow.next(bow) == PrismBow.Element.FROST,
                "эфир кончился (2 < 4) — стрела обычная, очередь не сдвинулась");
        finish(helper, p, a, b, c, arrow, shot, plain);
    }
}
