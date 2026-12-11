package arcanum.staff;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Деталь посоха: древко, навершие или сбалансированный сердечник. Собираются на руническом верстаке. */
public class StaffPartItem extends Item {
    private final String hintKey;

    public StaffPartItem(String hintKey, Properties properties) {
        super(properties);
        this.hintKey = hintKey;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(hintKey).withStyle(ChatFormatting.GRAY));
    }
}
