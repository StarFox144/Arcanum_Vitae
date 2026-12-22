package arcanum.golem;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Улучшение голема (16.5): ПКМ по своему голему ставит его (одно такое на голема, не больше 2, у Эфирной стали — 3). */
public class GolemUpgradeItem extends Item {
    public final GolemUpgrade upgrade;

    public GolemUpgradeItem(GolemUpgrade upgrade, Properties properties) {
        super(properties);
        this.upgrade = upgrade;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof GolemEntity golem)) return InteractionResult.PASS;
        if (player.level().isClientSide) return InteractionResult.SUCCESS;
        if (!golem.isOwner(player) && !player.isCreative()) return InteractionResult.PASS;
        Component name = Component.translatable("golem.arcanum.upgrade." + upgrade.id);
        if (golem.has(upgrade)) {
            player.displayClientMessage(Component.translatable("message.arcanum.golem_upgrade_has", golem.getName(), name), true);
        } else if (!golem.addUpgrade(upgrade)) {
            player.displayClientMessage(Component.translatable("message.arcanum.golem_upgrade_full", golem.getName(), golem.upgradeSlots()), true);
        } else {
            stack.consume(1, player);
            golem.motion("cheer");
            golem.playSound(SoundEvents.SMITHING_TABLE_USE, 0.8f, 1.2f);
            player.displayClientMessage(Component.translatable("message.arcanum.golem_upgrade_added", golem.getName(), name), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.golem_upgrade." + upgrade.id).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.golem_upgrade").withStyle(ChatFormatting.DARK_GRAY));
    }
}
