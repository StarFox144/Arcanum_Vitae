package arcanum.client;

import arcanum.ArcanumMod;
import arcanum.gear.EtherArmorItem;
import arcanum.gear.VoidGear;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/**
 * Броня мода на любом скине (п. 4.63).
 * <ul>
 *   <li>Второй слой скина (капюшон, куртка, рукава, штанины) лежит в 0,25–0,5 пикселя от тела — там же, где оболочка
 *   нашей брони: слои рисовались «наперегонки» (мигали) и торчали в щели между деталями. Под надетой частью брони мода
 *   этот слой не рисуется: шлем — шапка, кираса — куртка и рукава, поножи или сапоги — штанины.</li>
 *   <li>Тонкие руки (3 пикселя, «Alex»): рукава и наплечники сделаны под широкую руку (4 пикселя) и висели с зазором —
 *   на тонкой руке кости рук брони сужаются до 3/4 и сдвигаются к телу ({@link #slimArms}).</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class ArmorFit {
    private ArmorFit() {}

    static boolean ours(LivingEntity e, EquipmentSlot slot) {
        var item = e.getItemBySlot(slot).getItem();
        return item instanceof EtherArmorItem || item instanceof VoidGear.Armor || item instanceof arcanum.gear.StarsilverGear.Armor
                || item instanceof arcanum.gear.GeoArmorItem;
    }

    /** Нагрудник мода закрывает торс и руки (накидка Медовика — нет: мех на плечах, торс виден). */
    static boolean coversBody(LivingEntity e) {
        return ours(e, EquipmentSlot.CHEST) && !(e.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof arcanum.gear.GeoArmorItem g
                && !g.coversBody);
    }

    @SubscribeEvent
    static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        // видимость частей PlayerRenderer выставляет перед этим событием из настроек скина — здесь только прячем
        // п. 4.65: под шлемом, кирасой и поножами мода не рисуется и сама часть тела — её целиком закрывает подкладка
        // брони (GenArt armor_bones); иначе скин проглядывал в щели между пластинами и у шеи, на любом скине
        var p = event.getEntity();
        PlayerModel<AbstractClientPlayer> m = event.getRenderer().getModel();
        // капюшон Мантии Пустоты и шлем Эфирной стали открытые (п. 4.70, 4.73): лицо видно
        if (ours(p, EquipmentSlot.HEAD) && !openHood(p)) {
            m.hat.visible = false;
            m.head.visible = false;
        }
        // п. 4.110: капюшон рыси и венец открывают лицо, но второй слой скина (пряди) торчал из-за круглого колпака;
        // п. 4.115: шлемы Эфирной стали и Звёздного серебра и капюшон Пустоты теперь тоже круглые
        // п. 4.122: глаза, очки и пряди в проёме лица, кисти и ступни возвращает слой SkinDetails
        if (hidesHat(p)) m.hat.visible = false;
        if (coversBody(p)) {
            m.jacket.visible = false;
            m.leftSleeve.visible = false;
            m.rightSleeve.visible = false;
            m.body.visible = false;
            m.leftArm.visible = false;
            m.rightArm.visible = false;
        }
        if (ours(p, EquipmentSlot.LEGS) || ours(p, EquipmentSlot.FEET)) {
            m.leftPants.visible = false;
            m.rightPants.visible = false;
        }
        if (ours(p, EquipmentSlot.LEGS)) {
            m.leftLeg.visible = false;
            m.rightLeg.visible = false;
        }
    }

    /** Круглый шлем или капюшон: второй слой головы целиком не рисуется, только клетки в проёме лица ({@link SkinDetails}). */
    static boolean hidesHat(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.HEAD).getItem() instanceof arcanum.gear.GeoArmorItem g ? g.hidesHat : openHood(e);
    }

    /** На голове — открытый капюшон Мантии Пустоты, открытый шлем Эфирной стали или Звёздного серебра: голову не прятать. */
    static boolean openHood(LivingEntity e) {
        var item = e.getItemBySlot(EquipmentSlot.HEAD).getItem();
        return item instanceof VoidGear.Armor || item instanceof EtherArmorItem || item instanceof arcanum.gear.StarsilverGear.Armor
                || item instanceof arcanum.gear.GeoArmorItem g && g.openFace;
    }

    /** У игрока тонкие руки? */
    static boolean slimArms(Entity e) {
        return e instanceof AbstractClientPlayer p && p.getSkin().model() == PlayerSkin.Model.SLIM;
    }
}
