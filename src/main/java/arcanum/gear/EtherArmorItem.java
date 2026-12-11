package arcanum.gear;

import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;
import arcanum.ArcanumMod;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.List;

/**
 * Латы Эфирной стали (20.2): защита как у алмаза; шлем — встроенный Монокль Прозрения (см. Scanning.hasMonocle),
 * ботинки — шаг на 1 блок (STEP_HEIGHT +0.4 к ванильным 0.6).
 */
public class EtherArmorItem extends ArmorItem implements GeoItem {
    // GeckoLib (п. 4.51): 3D-модель с анимацией — GearAnims, рисует GearRenderers
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        GearAnims.registerArmor(this, controllers, "ether_steel_armor");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    private static final AttributeModifier STEP = new AttributeModifier(ArcanumMod.rl("ether_steel_step"), 0.4,
            AttributeModifier.Operation.ADD_VALUE);
    private ItemAttributeModifiers modifiers;

    public EtherArmorItem(Holder<ArmorMaterial> material, Type type, Properties properties) {
        super(material, type, properties);
    }

    @Override
    public ItemAttributeModifiers getDefaultAttributeModifiers() {
        if (modifiers == null) {
            ItemAttributeModifiers base = super.getDefaultAttributeModifiers();
            modifiers = getType() == Type.BOOTS ? base.withModifierAdded(Attributes.STEP_HEIGHT, STEP, EquipmentSlotGroup.FEET) : base;
        }
        return modifiers;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (getType() == Type.HELMET) {
            tooltip.add(Component.translatable("tooltip.arcanum.ether_steel_helmet").withStyle(net.minecraft.ChatFormatting.GRAY));
        } else if (getType() == Type.BOOTS) {
            tooltip.add(Component.translatable("tooltip.arcanum.ether_steel_boots").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
    }
}
