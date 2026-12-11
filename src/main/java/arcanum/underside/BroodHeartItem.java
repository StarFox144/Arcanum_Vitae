package arcanum.underside;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Сердце Выводка (п. 4.82) — ключ к Чертогу Матери, собранный из трёх частей, что роняют её дочери. ПКМ по рамке из
 * Эфирного камня в обычном мире открывает портал прямо в прихожую чертога (в Изнанке — домой, как Ключ). Само Сердце
 * при этом не тратится — оно тратится, когда его вкладывают в Колыбель Матери.
 */
public class BroodHeartItem extends Item {
    public BroodHeartItem(Properties properties) {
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
        UndersideKeyItem.open(server, inside, home ? null : MotherChamber.TARGET);
        if (player != null) {
            player.displayClientMessage(Component.translatable(home ? "message.arcanum.brood_heart_home" : "message.arcanum.brood_heart_portal"), true);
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
        tooltip.add(Component.translatable("tooltip.arcanum.brood_heart").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.brood_heart.cradle").withStyle(ChatFormatting.DARK_GREEN));
    }
}
