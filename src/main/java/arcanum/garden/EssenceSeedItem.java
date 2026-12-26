package arcanum.garden;

import arcanum.core.Reg;
import arcanum.essence.Essences;
import arcanum.garden.logic.GardenMath;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemNameBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** Семя эссенцвета (п. 4.143): эссенция и сорт — в компонентах, цвет семени — цвет эссенции. */
public class EssenceSeedItem extends ItemNameBlockItem {
    public EssenceSeedItem(Block block, Properties p) {
        super(block, p);
    }

    public static int quality(ItemStack stack) {
        return Math.max(1, Math.min(GardenMath.BEST, stack.getOrDefault(Reg.QUALITY.get(), 1)));
    }

    @Override
    public InteractionResult place(BlockPlaceContext ctx) {
        return ctx.getItemInHand().has(Reg.ESSENCE_COMPONENT.get()) ? super.place(ctx) : InteractionResult.FAIL;
    }

    @Override
    public Component getName(ItemStack stack) {
        ResourceLocation essence = stack.get(Reg.ESSENCE_COMPONENT.get());
        return essence == null ? super.getName(stack) : Component.translatable("item.arcanum.essence_seed.of", Essences.name(essence));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> out, TooltipFlag flag) {
        int q = quality(stack);
        out.add(Component.translatable("tooltip.arcanum.essence_seed.quality", Component.literal("★".repeat(q)).withStyle(ChatFormatting.GOLD), Component.translatable("garden.arcanum.quality." + q)).withStyle(ChatFormatting.GRAY));
        out.add(Component.translatable("tooltip.arcanum.essence_seed.soil").withStyle(ChatFormatting.DARK_GRAY));
    }
}
