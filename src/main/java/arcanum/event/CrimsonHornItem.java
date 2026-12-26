package arcanum.event;

import arcanum.core.Config;
import arcanum.core.Reg;
import arcanum.event.logic.EventMath;
import arcanum.mob.CorruptedMobs;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Багровый рог (п. 4.142): протрубить после заката — и ночь станет багровой. */
public class CrimsonHornItem extends Item {
    /** Сколько тактов трубить и когда рог отзывается (такты суток). */
    private static final int BLOW = 40, FROM = 12500, TO = 18000;

    public CrimsonHornItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) {
            String no = refusal(server);
            if (no != null) {
                player.displayClientMessage(Component.translatable("message.arcanum.crimson_horn." + no).withStyle(ChatFormatting.RED), true);
                return InteractionResultHolder.fail(stack);
            }
            level.playSound(null, player.blockPosition(), Reg.sfx("item.crimson_horn.blow"), SoundSource.RECORDS, 6f, 1f);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    /** Почему рог молчит; {@code null} — готов. */
    @Nullable
    public static String refusal(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD || !Config.CRIMSON_NIGHT.get() || !CorruptedMobs.canSpawn(level)) return "silent";
        if (WorldEvents.now(level) != null) return "busy";
        long t = Math.floorMod(level.getDayTime(), (long) EventMath.DAY);
        return t < FROM || t > TO ? "day" : null;
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
        if (level instanceof ServerLevel server && refusal(server) == null) {
            WorldEvents.of(server).begin(server, EventMath.Kind.CRIMSON);
            if (user instanceof Player p) p.awardStat(Stats.ITEM_USED.get(this));
            stack.hurtAndBreak(1, user, LivingEntity.getSlotForHand(user.getUsedItemHand()));
        }
        return stack;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return BLOW;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.TOOT_HORN;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.crimson_horn").withStyle(ChatFormatting.GRAY));
    }
}
