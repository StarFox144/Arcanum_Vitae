package arcanum.ward;

import arcanum.core.Reg;
import arcanum.ward.logic.WardMath;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Тотем в инвентаре: запас Скверны в подсказке. В инвентаре полный тотем не лопается — отсчёт идёт только в мире. */
public class AbsorberTotemItem extends BlockItem {
    public AbsorberTotemItem(Block block, Properties properties) {
        super(block, properties);
    }

    public static float absorbed(ItemStack stack) {
        Float v = stack.get(Reg.ABSORBED.get());
        return v == null ? 0f : v;
    }

    public static ItemStack withAbsorbed(ItemStack stack, float value) {
        if (value > 0) stack.set(Reg.ABSORBED.get(), (float) Math.min(WardMath.TOTEM_CAPACITY, value));
        else stack.remove(Reg.ABSORBED.get());
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        float v = absorbed(stack);
        tooltip.add(AbsorberTotemBlock.describe(v, -1).copy().withStyle(ChatFormatting.GRAY));
        if (WardMath.full(v)) tooltip.add(Component.translatable("tooltip.arcanum.totem.discharge").withStyle(ChatFormatting.DARK_PURPLE));
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return absorbed(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13f * (float) (absorbed(stack) / WardMath.TOTEM_CAPACITY));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x9A3BC0;
    }
}
