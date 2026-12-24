package arcanum.machine;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Чертёж (п. 4.133): в окне раскладывают рецепт — вещи при этом не тратятся, — и Сборочный стан собирает по нему сам. */
public class BlueprintItem extends Item {
    public BlueprintItem(Properties p) {
        super(p);
    }

    @Nullable
    public static Blueprint of(ItemStack stack) {
        return stack.getItem() instanceof BlueprintItem ? stack.get(Reg.BLUEPRINT_DATA.get()) : null;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isSecondaryUseActive()) {
            if (of(stack) == null) return InteractionResultHolder.pass(stack);
            stack.remove(Reg.BLUEPRINT_DATA.get());
            player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.6f, 1.1f);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (player instanceof ServerPlayer sp)
            sp.openMenu(new SimpleMenuProvider((id, inv, p) -> new BlueprintMenu(id, inv, hand), Component.translatable(getDescriptionId())), buf -> buf.writeBoolean(hand == InteractionHand.MAIN_HAND));
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public Component getName(ItemStack stack) {
        Blueprint b = of(stack);
        return b == null ? super.getName(stack) : Component.translatable(getDescriptionId() + ".of", b.result().getHoverName());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        Blueprint b = of(stack);
        if (b == null) {
            tooltip.add(Component.translatable(getDescriptionId() + ".blank").withStyle(ChatFormatting.GRAY));
            return;
        }
        for (ItemStack s : counted(b.grid())) tooltip.add(Component.literal(s.getCount() + " × ").append(s.getHoverName()).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable(getDescriptionId() + ".clear").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** Раскладка без повторов: каждая вещь один раз, со счётом. */
    public static List<ItemStack> counted(List<ItemStack> grid) {
        List<ItemStack> out = new ArrayList<>();
        next:
        for (ItemStack s : grid) {
            if (s.isEmpty()) continue;
            for (ItemStack o : out)
                if (ItemStack.isSameItemSameComponents(o, s)) {
                    o.grow(1);
                    continue next;
                }
            out.add(s.copyWithCount(1));
        }
        return out;
    }
}
