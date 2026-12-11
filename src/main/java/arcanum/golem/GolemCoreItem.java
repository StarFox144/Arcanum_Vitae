package arcanum.golem;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Ядро поведения голема (16.3): ПКМ по Пустой оболочке вставляет его, Пыль прозрения оживляет голема. */
public class GolemCoreItem extends Item {
    public final GolemCore core;

    public GolemCoreItem(GolemCore core, Properties properties) {
        super(properties);
        this.core = core;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.golem_core." + core.id).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.golem_core").withStyle(ChatFormatting.DARK_GRAY));
    }
}
