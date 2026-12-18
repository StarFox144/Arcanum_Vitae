package arcanum.gear;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * Броня на GeckoLib с общей моделью набора (п. 4.110): Мантия арканиста, Пепельные латы, трофеи зверей.
 * Модель — {@code geo/armor/<model>.geo.json}, анимации — {@code animations/armor/<model>.animation.json}.
 * <ul>
 *   <li>{@code openFace} — у шлема лицо открыто: голова и второй слой скина видны (берет, капюшон рыси, венец);
 *   {@link #hood()} — второй слой всё же прятать (капюшон и шапка закрывают голову с боков и сзади).</li>
 *   <li>{@code coversBody} — нагрудник закрывает торс и руки целиком (под ним тело не рисуется); у накидки Медовика —
 *   нет: мех лежит на плечах и спине, торс виден.</li>
 * </ul>
 */
public class GeoArmorItem extends ArmorItem implements GeoItem {
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    public final String model;
    public final boolean openFace;
    public final boolean coversBody;
    /** Капюшон закрывает голову с боков и сзади: второй слой скина (пряди, шапки) не рисуется — торчал из-за колпака. */
    public boolean hidesHat;
    private final List<String> tips;

    public GeoArmorItem(Holder<ArmorMaterial> material, Type type, Properties properties, String model, boolean openFace,
                        boolean coversBody, String... tips) {
        super(material, type, properties);
        this.model = model;
        this.openFace = openFace;
        this.coversBody = coversBody;
        this.tips = List.of(tips);
    }

    /** Капюшон или шапка с наушами: прятать второй слой скина (п. 4.110, капюшон рыси, венец). */
    public GeoArmorItem hood() {
        hidesHat = true;
        return this;
    }

    /** Сколько частей набора {@code model} надето. */
    public static int pieces(LivingEntity e, String model) {
        int n = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            if (e.getItemBySlot(slot).getItem() instanceof GeoArmorItem g && g.model.equals(model)) n++;
        }
        return n;
    }

    /** Надет ли в слоте предмет с этой моделью. */
    public static boolean wearing(LivingEntity e, EquipmentSlot slot, String model) {
        return e.getItemBySlot(slot).getItem() instanceof GeoArmorItem g && g.model.equals(model);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        GearAnims.registerArmor(this, controllers, model);
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        for (String key : tips) {
            tooltip.add(Component.translatable("tooltip.arcanum." + key).withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }
}
