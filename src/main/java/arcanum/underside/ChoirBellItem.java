package arcanum.underside;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Колокольчик Хора (п. 4.85) — ключ к Собору Хора, отлитый из трёх Отзвуков, что роняют голоса-солисты лабиринтов.
 * ПКМ по рамке из Эфирного камня в обычном мире открывает портал прямо в прихожую Собора (в Изнанке — домой, как
 * Ключ). Сам колокольчик при этом не тратится — он тратится, когда в него звонят у Аналоя Хора.
 */
public class ChoirBellItem extends Item {
    public ChoirBellItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos clicked = ctx.getClickedPos();
        if (!level.getBlockState(clicked).is(Reg.ETHER_STONE.get())) return InteractionResult.PASS;
        Player player = ctx.getPlayer();
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        if (!Underside.portalAllowed(level)) {
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.key_silent"), true);
            return InteractionResult.FAIL;
        }
        BlockPos inside = clicked.relative(ctx.getClickedFace());
        boolean frame = UndersideKeyItem.interior(server, inside, Direction.Axis.X) != null || UndersideKeyItem.interior(server, inside, Direction.Axis.Z) != null;
        if (!frame) {
            if (player != null) player.displayClientMessage(Component.translatable("message.arcanum.key_no_frame"), true);
            return InteractionResult.FAIL;
        }
        boolean home = Underside.is(level);
        UndersideKeyItem.open(server, inside, home ? null : ChoirCathedral.TARGET);
        server.playSound(null, clicked, SoundEvents.BELL_BLOCK, SoundSource.PLAYERS, 1f, 1.18f);
        if (player != null) {
            player.displayClientMessage(Component.translatable(home ? "message.arcanum.choir_bell_home" : "message.arcanum.choir_bell_portal"), true);
            player.getCooldowns().addCooldown(this, Underside.PORTAL_TICKS);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.choir_bell").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.choir_bell.lectern").withStyle(ChatFormatting.LIGHT_PURPLE));
    }
}
