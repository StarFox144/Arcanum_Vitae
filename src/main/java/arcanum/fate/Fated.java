package arcanum.fate;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.fate.logic.FateMath;
import arcanum.staff.StaffItem;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import org.jetbrains.annotations.Nullable;

/** Судьба, вшитая в вещь (п. 4.144): до пяти ступеней на оружии, броне, луке или посохе — любых, не только мода. */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Fated {
    private Fated() {}

    public enum Kind { WEAPON, BOW, ARMOR, STAFF }

    public static int level(ItemStack stack) {
        return stack.getOrDefault(Reg.FATED.get(), 0);
    }

    @Nullable
    private static Kind kind(ItemStack stack, ItemAttributeModifiers base) {
        if (stack.isEmpty()) return null;
        if (stack.getItem() instanceof StaffItem) return Kind.STAFF;
        if (stack.getItem() instanceof ArmorItem) return Kind.ARMOR;
        if (stack.getItem() instanceof ProjectileWeaponItem) return Kind.BOW;
        for (var e : base.modifiers()) if (e.attribute().is(Attributes.ATTACK_DAMAGE) && e.modifier().amount() > 0 && e.slot().test(net.minecraft.world.entity.EquipmentSlot.MAINHAND)) return Kind.WEAPON;
        return null;
    }

    @Nullable
    public static Kind kind(ItemStack stack) {
        return kind(stack, stack.getAttributeModifiers());
    }

    public static boolean takes(ItemStack stack) {
        return stack.getMaxStackSize() == 1 && kind(stack) != null;
    }

    /** Вшить следующую ступень; false — уже пятая или нитей мало. */
    public static boolean sew(ItemStack gear, ItemStack thread) {
        int level = level(gear), cost = FateMath.sewCost(level);
        if (level >= FateMath.SEWN_MAX || thread.getCount() < cost) return false;
        thread.shrink(cost);
        gear.set(Reg.FATED.get(), level + 1);
        return true;
    }

    /** Оружие: +1 к урону за ступень, броня: +1 к здоровью (полсердца). */
    @SubscribeEvent
    static void onAttributes(ItemAttributeModifierEvent event) {
        ItemStack stack = event.getItemStack();
        int level = level(stack);
        if (level <= 0) return;
        Kind kind = kind(stack, event.getDefaultModifiers());
        if (kind == Kind.WEAPON) {
            event.addModifier(Attributes.ATTACK_DAMAGE, new AttributeModifier(ArcanumMod.rl("fated"), level, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        } else if (kind == Kind.ARMOR && stack.getItem() instanceof ArmorItem armor) {
            var slot = armor.getType().getSlot();
            event.addModifier(Attributes.MAX_HEALTH, new AttributeModifier(ArcanumMod.rl("fated_" + slot.getName()), level, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.bySlot(slot));
        }
    }

    /** Лук, арбалет и брошенное оружие: +1 к урону снаряда за ступень. */
    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent event) {
        if (event.getSource().getDirectEntity() instanceof AbstractArrow arrow && arrow.getWeaponItem() != null) event.setAmount(event.getAmount() + level(arrow.getWeaponItem()));
    }

    public static float costFactor(ItemStack staff) {
        return 1f - FateMath.STAFF_STEP * level(staff);
    }

    public static float powerFactor(ItemStack staff) {
        return 1f + FateMath.STAFF_STEP * level(staff);
    }

    @SubscribeEvent
    static void onTooltip(ItemTooltipEvent event) {
        int level = level(event.getItemStack());
        if (level <= 0) return;
        Kind kind = kind(event.getItemStack());
        if (kind == null) return;
        String what = kind.name().toLowerCase(java.util.Locale.ROOT);
        Object amount = kind == Kind.STAFF ? Math.round(FateMath.STAFF_STEP * 100 * level) : level;
        event.getToolTip().add(Math.min(1, event.getToolTip().size()),
                Component.translatable("fate.arcanum.sewn", FateMath.roman(level), Component.translatable("fate.arcanum.sewn." + what, amount)).withStyle(ChatFormatting.GOLD));
    }
}
