package arcanum.machine;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Молоток зодчего (п. 4.136): удар по готовой постройке собирает из неё большую машину. По пустому месту он показывает
 * призрачный чертёж (живёт на клиенте, {@code BuildGhost}): крадучись — следующая машина, в воздух — убрать.
 */
public class MalletItem extends Item {
    public MalletItem(Properties p) {
        super(p);
    }

    /** Раньше окон блоков: воронку, печь и пюпитр в постройке бьют, а не открывают. */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext ctx) {
        if (ctx.getPlayer() == null) return InteractionResult.PASS;
        return ctx.getPlayer().isSecondaryUseActive() || MachinePattern.used(ctx.getLevel().getBlockState(ctx.getClickedPos())) ? strike(ctx) : InteractionResult.PASS;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        return ctx.getPlayer() == null ? InteractionResult.PASS : strike(ctx);
    }

    private static InteractionResult strike(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        BlockPos pos = ctx.getClickedPos();
        if (level.isClientSide) {
            if (player.isSecondaryUseActive()) arcanum.client.BuildGhost.next();
            else arcanum.client.BuildGhost.strike(pos, ctx.getClickedFace());
            return InteractionResult.SUCCESS;
        }
        if (!player.isSecondaryUseActive() && player instanceof ServerPlayer sp && MachinePattern.used(level.getBlockState(pos))) {
            MachinePattern.Fit fit = MachinePattern.nearest(level, pos, player.getDirection().getOpposite());
            if (fit != null && fit.whole() && MachinePattern.raise(sp, (ServerLevel) level, fit) != null)
                level.playSound(null, pos, Reg.sfx("item.mallet.strike"), SoundSource.PLAYERS, 1f, 1f);
        }
        player.getCooldowns().addCooldown(ctx.getItemInHand().getItem(), 6);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) {
            if (player.isSecondaryUseActive()) arcanum.client.BuildGhost.next();
            else if (!arcanum.client.BuildGhost.clear()) return InteractionResultHolder.pass(player.getItemInHand(hand));
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        for (int i = 1; i <= 3; i++) tooltip.add(Component.translatable(getDescriptionId() + ".hint" + i).withStyle(ChatFormatting.GRAY));
    }
}
