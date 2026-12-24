package arcanum.decor;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Предмет мебели (п. 4.128): подсказывает то, чего по виду не понять. */
public class DecorItem extends BlockItem {
    public DecorItem(Block block, Properties p) {
        super(block, p);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> out, TooltipFlag flag) {
        super.appendHoverText(stack, ctx, out, flag);
        BlockState s = getBlock().defaultBlockState();
        String key = s.hasProperty(SeatBlock.COLOR) ? "dyeable" : getBlock() instanceof TelescopeBlock ? "telescope"
                : getBlock() instanceof MovingBlock.FloatingCandles ? "floating_candles" : null;
        if (key != null) out.add(Component.translatable("tooltip.arcanum." + key).withStyle(ChatFormatting.GRAY));
    }
}
