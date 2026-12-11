package arcanum.golem;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Посох голема (16.4): ПКМ по печати — окно настройки, Shift+ПКМ по печати — взять её канал, Shift+ПКМ в воздух —
 * следующий канал, ПКМ по своему голему — привязать к каналу посоха (повторно — отвязать).
 */
public class GolemStaffItem extends Item {
    public GolemStaffItem(Properties properties) {
        super(properties);
    }

    public static int channel(ItemStack stack) {
        return stack.getOrDefault(Reg.GOLEM_CHANNEL.get(), 0);
    }

    public static void setChannel(ItemStack stack, int channel) {
        stack.set(Reg.GOLEM_CHANNEL.get(), Math.floorMod(channel, 16));
    }

    public static Component channelName(int channel) {
        DyeColor color = DyeColor.byId(channel);
        return Component.translatable("color.minecraft." + color.getName())
                .withStyle(s -> s.withColor(color.getTextureDiffuseColor() & 0xFFFFFF));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockState state = level.getBlockState(context.getClickedPos());
        Player player = context.getPlayer();
        if (!(state.getBlock() instanceof GolemSealBlock seal) || player == null) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player.isSecondaryUseActive()) {
            int channel = state.getValue(GolemSealBlock.COLOR);
            setChannel(context.getItemInHand(), channel);
            player.displayClientMessage(Component.translatable("message.arcanum.golem_staff_channel", channelName(channel)), true);
        } else if (level.getBlockEntity(context.getClickedPos()) instanceof GolemSealBlockEntity be && player instanceof ServerPlayer sp) {
            if (!be.mayEdit(player)) {
                player.displayClientMessage(Component.translatable("message.arcanum.seal_not_yours"), true);
            } else {
                sp.openMenu(be, context.getClickedPos());
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isSecondaryUseActive()) return InteractionResultHolder.pass(stack);
        if (!level.isClientSide) {
            setChannel(stack, channel(stack) + 1);
            player.displayClientMessage(Component.translatable("message.arcanum.golem_staff_channel", channelName(channel(stack))), true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof GolemEntity golem)) return InteractionResult.PASS;
        if (player.level().isClientSide) return InteractionResult.SUCCESS;
        if (!golem.isOwner(player) && !player.isCreative()) return InteractionResult.PASS;
        if (player.isSecondaryUseActive() && golem.core() == GolemCore.SHEPHERD) {
            golem.cull = !golem.cull;
            player.displayClientMessage(Component.translatable(golem.cull ? "message.arcanum.golem_cull_on" : "message.arcanum.golem_cull_off",
                    golem.getName()), true);
            return InteractionResult.CONSUME;
        }
        int channel = channel(stack);
        if (golem.channel() == channel) {
            golem.setChannel(-1);
            player.displayClientMessage(Component.translatable("message.arcanum.golem_unbound", golem.getName()), true);
        } else {
            golem.setChannel(channel);
            player.displayClientMessage(Component.translatable("message.arcanum.golem_bound", golem.getName(), channelName(channel)), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.golem_staff.channel", channelName(channel(stack))).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.golem_staff").withStyle(ChatFormatting.DARK_GRAY));
    }
}
