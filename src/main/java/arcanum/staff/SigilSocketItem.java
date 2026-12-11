package arcanum.staff;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Гнездо печати (п. 4.61): посоху — ещё одно место под печать. Ставится как печать — Shift + ПКМ посохом, гнездо во
 * второй руке. Три ступени: латунное — до 5 гнёзд, звёздное — до 7, эфирное — до 10 ({@link StaffData#MAX_SLOTS}).
 */
public class SigilSocketItem extends Item {
    /** До скольких гнёзд это гнездо может довести посох. */
    public final int limit;

    public SigilSocketItem(int limit, Properties properties) {
        super(properties);
        this.limit = limit;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.sigil_socket", limit).withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.arcanum.sigil_socket.hint").withStyle(ChatFormatting.DARK_GRAY));
    }
}
