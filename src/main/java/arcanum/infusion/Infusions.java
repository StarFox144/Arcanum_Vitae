package arcanum.infusion;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Действие наложенных свойств (11.5). Урон и броня — через событие модификаторов атрибутов, поэтому они видны
 * в подсказке предмета, как у ванильных; починка от эфира — из тика игрока ({@link #repairTick}).
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class Infusions {
    private Infusions() {}

    @SubscribeEvent
    static void onAttributes(ItemAttributeModifierEvent event) {
        ItemStack stack = event.getItemStack();
        InfusionData d = stack.get(arcanum.core.Reg.INFUSIONS.get());
        if (d == null || d.levels().isEmpty()) return;
        if (d.levels().containsKey(Infusion.AETHER_EDGE.id())) {
            event.addModifier(Attributes.ATTACK_DAMAGE, new AttributeModifier(Infusion.AETHER_EDGE.id(), Infusion.EDGE_DAMAGE,
                    AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        }
        if (d.levels().containsKey(Infusion.WARDING.id())) {
            // У каждой части доспеха свой id модификатора, иначе четыре части считались бы за одну.
            EquipmentSlot slot = stack.getItem() instanceof ArmorItem armor ? armor.getEquipmentSlot() : EquipmentSlot.CHEST;
            ResourceLocation id = ArcanumMod.rl("warding_" + slot.getName());
            EquipmentSlotGroup group = EquipmentSlotGroup.bySlot(slot);
            event.addModifier(Attributes.ARMOR, new AttributeModifier(id, Infusion.WARDING_ARMOR, AttributeModifier.Operation.ADD_VALUE), group);
            event.addModifier(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(id, Infusion.WARDING_TOUGHNESS, AttributeModifier.Operation.ADD_VALUE), group);
        }
    }

    @SubscribeEvent
    static void onTooltip(ItemTooltipEvent event) {
        InfusionData d = event.getItemStack().get(arcanum.core.Reg.INFUSIONS.get());
        if (d == null) return;
        int at = Math.min(1, event.getToolTip().size());
        for (ResourceLocation id : d.levels().keySet()) {
            Infusion inf = Infusion.byId(id);
            if (inf == null) continue;
            event.getToolTip().add(at++, Component.translatable(inf.translationKey()).withStyle(ChatFormatting.AQUA));
            event.getToolTip().add(at++, Component.translatable(inf.translationKey() + ".desc").withStyle(ChatFormatting.DARK_AQUA));
        }
    }

    /**
     * Починка от эфира (каждые {@link Infusion#REPAIR_TICKS} тиков): каждый повреждённый предмет игрока со свойством
     * починки получает 1 прочность за 1 эфир чанка, где стоит игрок. Возвращает, сколько предметов починено.
     */
    public static int repairTick(ServerPlayer player) {
        int repaired = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !s.isDamaged() || !repairs(s)) continue;
            if (ChunkAura.drain(player.level(), player.blockPosition(), Infusion.REPAIR_ETHER) < Infusion.REPAIR_ETHER) break;
            s.setDamageValue(s.getDamageValue() - 1);
            repaired++;
        }
        return repaired;
    }

    private static boolean repairs(ItemStack stack) {
        InfusionData d = stack.get(arcanum.core.Reg.INFUSIONS.get());
        if (d == null) return false;
        for (ResourceLocation id : d.levels().keySet()) {
            Infusion inf = Infusion.byId(id);
            if (inf != null && inf.repairs) return true;
        }
        return false;
    }
}
