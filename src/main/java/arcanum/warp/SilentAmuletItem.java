package arcanum.warp;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Безмолвный амулет (15, 20.3): где угодно в инвентаре — временное Помутнение от событий вполовину, а фон Изнанки
 * (+1 раз в 2 мин, 18.3) не действует. Слота безделушек нет (Curios в моде нет), поэтому хватает носить с собой.
 */
public class SilentAmuletItem extends Item {
    public SilentAmuletItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.silent_amulet").withStyle(ChatFormatting.GRAY));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
