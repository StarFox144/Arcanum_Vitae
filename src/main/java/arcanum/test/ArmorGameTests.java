package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.gear.ArcanistGear;
import arcanum.gear.AshGear;
import arcanum.gear.BeastTrophies;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;
import java.util.function.Supplier;

/**
 * Броня п. 4.110: Мантия арканиста (дешевле эфир и короче откат), Пепельные латы (огонь, угли-шипы), трофеи зверей
 * (иней, удар из засады, мех Медовика). Носит зомби — у тестового игрока всегда творческий режим (п. 4.86).
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class ArmorGameTests {
    private ArmorGameTests() {}

    private static void wear(Mob mob, Map<ArmorItem.Type, ? extends Supplier<? extends ArmorItem>> set) {
        for (var e : set.entrySet()) mob.setItemSlot(e.getKey().getSlot(), new ItemStack(e.getValue().get()));
    }

    /** Мантия: −5 % эфира и −8 % отката за часть; без отката — без отката, откат не меньше тика. */
    @GameTest(template = "empty")
    public static void arcanistMantle(GameTestHelper helper) {
        Mob mob = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 2));
        helper.assertTrue(ArcanistGear.pieces(mob) == 0 && ArcanistGear.costFactor(mob) == 1f, "без мантии — полная цена");
        wear(mob, Reg.ARCANIST_ARMOR_ITEMS);
        helper.assertTrue(ArcanistGear.pieces(mob) == 4, "надеты 4 части, видно " + ArcanistGear.pieces(mob));
        helper.assertTrue(Math.abs(ArcanistGear.costFactor(mob) - 0.8f) < 1e-5, "полный набор — эфир ×0,8");
        helper.assertTrue(ArcanistGear.cooldown(mob, 40) == 27, "откат 40 → 27 тиков, вышло " + ArcanistGear.cooldown(mob, 40));
        helper.assertTrue(ArcanistGear.cooldown(mob, 0) == 0, "печать без отката остаётся без отката");
        helper.assertTrue(ArcanistGear.cooldown(4, 1) == 1, "откат не меньше тика");
        mob.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        helper.assertTrue(ArcanistGear.pieces(mob) == 3, "без берета — 3 части");
        mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Reg.ASH_ARMOR_ITEMS.get(ArmorItem.Type.CHESTPLATE).get()));
        helper.assertTrue(ArcanistGear.pieces(mob) == 2, "чужая кираса — не часть мантии");
        helper.succeed();
    }

    /** Латы: каждая часть гасит четверть огненного урона, полный набор — весь; защита как у алмаза. */
    @GameTest(template = "empty")
    public static void ashPlateFire(GameTestHelper helper) {
        Mob full = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        Mob half = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(4, 2, 4));
        wear(full, Reg.ASH_ARMOR_ITEMS);
        half.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.ASH_ARMOR_ITEMS.get(ArmorItem.Type.HELMET).get()));
        half.setItemSlot(EquipmentSlot.FEET, new ItemStack(Reg.ASH_ARMOR_ITEMS.get(ArmorItem.Type.BOOTS).get()));
        helper.assertTrue(AshGear.fireFactor(2) == 0.5f && AshGear.fireFactor(4) == 0f, "огонь: 2 части — половина, 4 — ничего");
        float h0 = full.getHealth();
        full.hurt(full.damageSources().inFire(), 4f);
        helper.assertTrue(full.getHealth() == h0, "в полных латах огонь не ранит");
        float h1 = half.getHealth();
        half.hurt(half.damageSources().onFire(), 4f);
        float lost = h1 - half.getHealth();
        helper.assertTrue(lost > 0f && lost < 4f, "две части — огонь слабее, потеряно " + lost);
        int chest = Reg.ASH_ARMOR_ITEMS.get(ArmorItem.Type.CHESTPLATE).get().getDefense();
        helper.assertTrue(chest == 8, "кираса: защита " + chest + ", нужно 8");
        helper.succeed();
    }

    /** Угли-шипы: кто бьёт носящего, вспыхивает и обжигается; чем больше частей — тем сильнее. */
    @GameTest(template = "empty")
    public static void ashPlateEmbers(GameTestHelper helper) {
        Mob knight = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 2));
        Mob pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 2));
        wear(knight, Reg.ASH_ARMOR_ITEMS);
        float h0 = pig.getHealth();
        knight.hurt(knight.damageSources().mobAttack(pig), 1f);
        helper.assertTrue(pig.isOnFire(), "обидчик вспыхнул");
        helper.assertTrue(pig.getHealth() < h0, "обидчик обжёгся о латы");
        helper.succeed();
    }

    /** Венец оленя: обидчик в инее (Медлительность II), холод не берёт — венец в теге freeze_immune_wearables. */
    @GameTest(template = "empty")
    public static void frostAntlerHelm(GameTestHelper helper) {
        Mob mob = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 2));
        Mob pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 2));
        ItemStack helm = new ItemStack(Reg.FROST_ANTLER_HELM.get());
        helper.assertTrue(helm.is(ItemTags.FREEZE_IMMUNE_WEARABLES), "венец спасает от холода");
        mob.setItemSlot(EquipmentSlot.HEAD, helm);
        mob.hurt(mob.damageSources().mobAttack(pig), 1f);
        var slow = pig.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(slow != null && slow.getAmplifier() == 1, "обидчик замедлен (Медлительность II)");
        helper.succeed();
    }

    /** Капюшон рыси: крадучись — удар ×1,5 и заметность вдвое меньше; стоя — как обычно. */
    @GameTest(template = "empty")
    public static void lynxHood(GameTestHelper helper) {
        Mob mob = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 2));
        Mob bare = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(5, 2, 5));
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.LYNX_HOOD.get()));
        helper.assertTrue(BeastTrophies.ambush(mob) == 1f, "стоя — обычный удар");
        for (Mob m : new Mob[]{mob, bare}) {
            m.setPose(Pose.CROUCHING);
            m.setShiftKeyDown(true);
        }
        helper.assertTrue(BeastTrophies.ambush(mob) == 1.5f, "крадучись в капюшоне — удар ×1,5");
        helper.assertTrue(BeastTrophies.ambush(bare) == 1f, "без капюшона — без засады");
        double hidden = mob.getVisibilityPercent(null), plain = bare.getVisibilityPercent(null);
        helper.assertTrue(Math.abs(hidden / plain - 0.5) < 1e-6, "заметность в капюшоне " + hidden + " против " + plain);
        helper.succeed();
    }

    /**
     * Накидка Медовика: меньше 30 % здоровья — Регенерация II, не чаще раза в минуту; пчёлы не нападают. Носит
     * пиглин: на нежить (зомби) регенерация не действует.
     */
    @GameTest(template = "empty")
    public static void bruinMantle(GameTestHelper helper) {
        Mob mob = helper.spawnWithNoFreeWill(EntityType.PIGLIN, new BlockPos(2, 2, 2));
        Mob other = helper.spawnWithNoFreeWill(EntityType.PIGLIN, new BlockPos(5, 2, 5));
        mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Reg.BRUIN_MANTLE.get()));
        mob.setHealth(mob.getMaxHealth() * 0.5f);
        helper.assertFalse(BeastTrophies.mend(mob, 1000), "половина здоровья — рано");
        mob.setHealth(mob.getMaxHealth() * 0.25f);
        helper.assertTrue(BeastTrophies.mend(mob, 1000), "четверть здоровья — мех лечит");
        var regen = mob.getEffect(MobEffects.REGENERATION);
        helper.assertTrue(regen != null && regen.getAmplifier() == 1, "Регенерация II");
        helper.assertFalse(BeastTrophies.mend(mob, 1500), "через 25 секунд — ещё рано");
        helper.assertTrue(BeastTrophies.mend(mob, 1000 + BeastTrophies.BRUIN_COOLDOWN), "через минуту — снова");
        var bee = helper.spawnWithNoFreeWill(EntityType.BEE, new BlockPos(3, 3, 3));
        bee.setTarget(mob);
        helper.assertTrue(bee.getTarget() == null, "пчела не нападает на мех Медовика");
        bee.setTarget(other);
        helper.assertTrue(bee.getTarget() == other, "на других — как обычно");
        helper.succeed();
    }

    /** Трофеи и комплекты крафтятся (добыча зверей — DataTest.beastTrophyDrops). */
    @GameTest(template = "empty")
    public static void armorRecipesAndDrops(GameTestHelper helper) {
        var level = helper.getLevel();
        var recipes = level.getRecipeManager();
        for (String id : new String[]{"frost_antler_helm", "lynx_hood", "bruin_mantle", "ash_iron_helmet", "ash_iron_chestplate",
                "ash_iron_leggings", "ash_iron_boots"})
            helper.assertTrue(recipes.byKey(ResourceLocation.fromNamespaceAndPath(ArcanumMod.ID, id)).isPresent(), "нет рецепта " + id);
        for (String id : new String[]{"arcanist_cap", "arcanist_mantle", "arcanist_trousers", "arcanist_boots"})
            helper.assertTrue(recipes.byKey(ResourceLocation.fromNamespaceAndPath(ArcanumMod.ID, "runic/" + id)).isPresent(),
                    "нет рунного рецепта " + id);
        helper.succeed();
    }
}
