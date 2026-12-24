package arcanum.gate;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** Путевая руна (п. 4.124): коснулась одних врат — помнит их; коснулась вторых — вросла в свод и связала обе арки. */
public class PathRuneItem extends Item {
    public PathRuneItem(Properties properties) {
        super(properties);
    }

    /** Крадучись в воздух: забыть врата. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack s = player.getItemInHand(hand);
        if (!player.isSecondaryUseActive() || !s.has(Reg.GATE_MARK.get())) return InteractionResultHolder.pass(s);
        s.remove(Reg.GATE_MARK.get());
        player.playSound(SoundEvents.GRINDSTONE_USE, 0.5f, 1.13f);
        return InteractionResultHolder.sidedSuccess(s, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> out, TooltipFlag flag) {
        GateMark m = s.get(Reg.GATE_MARK.get());
        if (m == null) out.add(Component.translatable("tooltip.arcanum.path_rune.blank").withStyle(ChatFormatting.GRAY));
        else {
            out.add(Component.translatable("tooltip.arcanum.path_rune.mark", Gates.title(m.name(), m.at().pos())).withStyle(st -> st.withColor(m.color())));
            out.add(Component.translatable("tooltip.arcanum.path_rune.hint").withStyle(ChatFormatting.GRAY));
        }
    }
}
