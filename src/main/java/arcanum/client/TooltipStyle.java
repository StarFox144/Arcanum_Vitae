package arcanum.client;

import arcanum.ArcanumMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;

/**
 * Подсказки предметов мода в своём оформлении (п. 4.43): тёмный чернильный фон и рамка от латунного золота к лиловому
 * эфиру — их видно среди ванильных подсказок с первого взгляда.
 */
@EventBusSubscriber(modid = ArcanumMod.ID, value = Dist.CLIENT)
public final class TooltipStyle {
    private TooltipStyle() {}

    @SubscribeEvent
    static void onColor(RenderTooltipEvent.Color event) {
        var stack = event.getItemStack();
        if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(ArcanumMod.ID)) return;
        event.setBackgroundStart(0xF0201424);
        event.setBackgroundEnd(0xF0140C18);
        event.setBorderStart(0xD0D8B050);
        event.setBorderEnd(0xC07A4AA8);
    }
}
