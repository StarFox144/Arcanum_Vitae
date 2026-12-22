package arcanum.client;

import arcanum.accessory.Accessories;
import arcanum.gear.EtherArmorItem;
import arcanum.gear.VoidGear;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Аксессуары на персонаже (п. 4.63, 4.67). Надетый вид — 3D-модель вида HEAD предмета (GenArt accessory_worn_models),
 * в инвентаре и в руке остаётся значок.
 * <ul>
 *   <li>Голова (Монокль, Корона Безмолвия) — как предмет в слоте шлема, только без шлема: шлем их закрывает,
 *   у шлема Эфирной стали Монокль встроен.</li>
 *   <li>Шея — амулет: цепочка от верха груди к подвеске с камнем; поверх рубашки или ванильной кирасы (выдвинут
 *   вперёд); под кирасами мода не виден — у них на груди свои детали.</li>
 *   <li>Кольца — ободок с камнем на крайнем пальце, камень снаружи: первое гнездо — правая рука, второе — левая
 *   (у неё своя, зеркальная модель — вид NONE).</li>
 * </ul>
 * Модели амулета и кольца — в пикселях скина: (8, 16, 8) — шея или плечевой шарнир, y вверх, лицо — к −z, x — справа
 * налево (зеркально осям части тела).
 */
final class AccessoryLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private final ItemInHandRenderer items;

    AccessoryLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent, ItemInHandRenderer items) {
        super(parent);
        this.items = items;
    }

    /**
     * Из пространства части тела (блоки, y вниз) — в пространство модели аксессуара (пиксели, (8, 16, 8) — начало).
     * Поворот, а не зеркало (п. 4.115): отражение по одной оси выворачивало модель наизнанку — видны были задние грани.
     */
    private static void toPartSpace(PoseStack pose) {
        pose.scale(-1f, -1f, 1f);
        pose.translate(0f, -0.5f, 0f);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player, float limbSwing,
                       float limbSwingAmount, float partial, float age, float headYaw, float headPitch) {
        if (player.isInvisible()) return;
        var h = Accessories.of(player);
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        ItemStack head = h.getStackInSlot(0);
        if (!head.isEmpty() && player.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
            pose.pushPose();
            model.getHead().translateAndRotate(pose);
            CustomHeadLayer.translateToHead(pose, false);
            items.renderItem(player, head, ItemDisplayContext.HEAD, false, pose, buffers, light);
            pose.popPose();
        }
        ItemStack neck = h.getStackInSlot(1);
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        boolean ownChest = chest.getItem() instanceof EtherArmorItem || chest.getItem() instanceof VoidGear.Armor
                || chest.getItem() instanceof arcanum.gear.StarsilverGear.Armor
                || chest.getItem() instanceof arcanum.gear.GeoArmorItem g && g.coversBody;
        if (!neck.isEmpty() && !ownChest) {
            pose.pushPose();
            model.body.translateAndRotate(pose);
            if (!chest.isEmpty()) pose.translate(0f, 0f, -1.05f / 16f); // поверх ванильной кирасы (она на 1 пиксель шире)
            toPartSpace(pose);
            items.renderItem(player, neck, ItemDisplayContext.HEAD, false, pose, buffers, light);
            pose.popPose();
        }
        boolean slim = ArmorFit.slimArms(player);
        for (int slot = 2; slot <= 3; slot++) {
            ItemStack ring = h.getStackInSlot(slot);
            if (ring.isEmpty()) continue;
            boolean left = slot == 3;
            ModelPart arm = left ? model.leftArm : model.rightArm;
            pose.pushPose();
            arm.translateAndRotate(pose);
            // модель — для широкой правой руки (x −3…1); левая — x −1…3, тонкие — на пиксель уже (−2…1 и −1…2)
            float shift = left ? (slim ? 1.25f : 2f) : (slim ? 0.25f : 0f);
            pose.translate(shift / 16f, 0f, 0f);
            if (slim) pose.scale(0.75f, 1f, 1f);
            toPartSpace(pose);
            items.renderItem(player, ring, left ? ItemDisplayContext.NONE : ItemDisplayContext.HEAD, false, pose, buffers, light);
            pose.popPose();
        }
    }
}
