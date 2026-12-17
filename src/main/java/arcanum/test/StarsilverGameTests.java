package arcanum.test;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.gear.StarsilverGear;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Набор Звёздного серебра (п. 4.109). Ночь передаётся явно: менять время суток в тестовом мире нельзя — тесты идут
 * параллельно, и ночь задела бы ночных зверей в соседних тестах.
 */
@GameTestHolder(ArcanumMod.ID)
@PrefixGameTestTemplate(false)
public final class StarsilverGameTests {
    private StarsilverGameTests() {}

    private static void wear(Mob mob) {
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Reg.STARSILVER_ARMOR_ITEMS.get(ArmorItem.Type.HELMET).get()));
        mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Reg.STARSILVER_ARMOR_ITEMS.get(ArmorItem.Type.CHESTPLATE).get()));
        mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Reg.STARSILVER_ARMOR_ITEMS.get(ArmorItem.Type.LEGGINGS).get()));
        mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Reg.STARSILVER_ARMOR_ITEMS.get(ArmorItem.Type.BOOTS).get()));
    }

    /** Ночь — с заката до рассвета, на любые сутки; инструменты — уровня железа, броня — между железом и алмазом. */
    @GameTest(template = "empty")
    public static void starsilverTierAndNight(GameTestHelper helper) {
        helper.assertTrue(StarsilverGear.nightTime(13000) && StarsilverGear.nightTime(22999) && StarsilverGear.nightTime(18000 + 24000 * 5),
                "ночь: 13000–22999 любых суток");
        helper.assertFalse(StarsilverGear.nightTime(6000) || StarsilverGear.nightTime(23000) || StarsilverGear.nightTime(12999),
                "день и рассвет — не ночь");
        ItemStack pick = new ItemStack(Reg.STARSILVER_PICKAXE.get());
        helper.assertTrue(pick.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState()), "кирка добывает алмазы");
        helper.assertFalse(pick.isCorrectToolForDrops(Blocks.OBSIDIAN.defaultBlockState()), "обсидиан — только алмазной и выше");
        helper.assertTrue(pick.getMaxDamage() == 750, "прочность 750 (железо 250, алмаз 1561)");
        int chest = Reg.STARSILVER_ARMOR_ITEMS.get(ArmorItem.Type.CHESTPLATE).get().getDefense();
        helper.assertTrue(chest == 7, "нагрудник: защита " + chest + ", нужно 7");
        helper.succeed();
    }

    /** Ночью каждая часть лат — +4 % к шагу, шлем — тихое ночное зрение; днём всё своё снимается, чужое зелье — нет. */
    @GameTest(template = "empty")
    public static void starsilverNightArmor(GameTestHelper helper) {
        Mob mob = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(2, 2, 2));
        wear(mob);
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        double base = speed.getValue();
        helper.assertTrue(StarsilverGear.apply(mob, true) == 4, "ночью действуют все 4 части");
        double gain = speed.getValue() / base - 1;
        helper.assertTrue(Math.abs(gain - 0.16) < 1e-3, "шаг ночью +" + gain + ", нужно +16 %");
        MobEffectInstance vision = mob.getEffect(MobEffects.NIGHT_VISION);
        helper.assertTrue(vision != null && vision.isAmbient() && !vision.isVisible(), "под шлемом — тихое ночное зрение");
        helper.assertTrue(StarsilverGear.apply(mob, false) == 0, "днём части не действуют");
        helper.assertTrue(Math.abs(speed.getValue() - base) < 1e-6, "днём прибавка к шагу снята");
        helper.assertFalse(mob.hasEffect(MobEffects.NIGHT_VISION), "днём своё ночное зрение погашено");
        mob.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 3600));
        StarsilverGear.apply(mob, false);
        helper.assertTrue(mob.hasEffect(MobEffects.NIGHT_VISION), "выпитое зелье ночного зрения днём не гасится");
        mob.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
        mob.removeEffect(MobEffects.NIGHT_VISION);
        helper.assertTrue(StarsilverGear.apply(mob, true) == 3, "без шлема — 3 части");
        helper.assertFalse(mob.hasEffect(MobEffects.NIGHT_VISION), "ночное зрение — только под шлемом");
        helper.succeed();
    }

    /** Меч: нежить и порченые получают +50 % урона, ночью ко всем — ещё +1. */
    @GameTest(template = "empty")
    public static void starsilverSwordSmite(GameTestHelper helper) {
        var zombie = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 1));
        var pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(3, 2, 1));
        var beast = helper.spawnWithNoFreeWill(Reg.CORRUPTED_BEAST.get(), new BlockPos(1, 2, 3));
        helper.assertTrue(StarsilverGear.swordBonus(zombie, 6f, false) == 3f, "нежить днём: +3 к 6");
        helper.assertTrue(StarsilverGear.swordBonus(zombie, 6f, true) == 4f, "нежить ночью: +4 к 6");
        helper.assertTrue(StarsilverGear.swordBonus(beast, 6f, false) == 3f, "порченый: +3 к 6");
        helper.assertTrue(StarsilverGear.swordBonus(pig, 6f, false) == 0f, "свинья днём: без прибавки");
        helper.assertTrue(StarsilverGear.swordBonus(pig, 6f, true) == 1f, "свинья ночью: +1");
        helper.succeed();
    }
}
