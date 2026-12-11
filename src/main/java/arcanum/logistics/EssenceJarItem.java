package arcanum.logistics;

import arcanum.core.Reg;
import arcanum.logistics.logic.JarMath;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Банка в инвентаре: подсказка с содержимым; ступень заполнения для модели — {@link #fillStep}. */
public class EssenceJarItem extends BlockItem {
    public EssenceJarItem(Block block, Properties properties) {
        super(block, properties);
    }

    public static JarData data(ItemStack stack) {
        JarData d = stack.get(Reg.JAR_DATA.get());
        return d == null ? JarData.EMPTY : d;
    }

    public static int fillStep(ItemStack stack) {
        return JarMath.fillStep(data(stack).amount());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(EssenceJarBlock.describe(data(stack)).copy().withStyle(ChatFormatting.GRAY));
    }
}
