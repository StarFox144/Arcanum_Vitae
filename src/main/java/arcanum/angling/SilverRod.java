package arcanum.angling;

import arcanum.core.Net;
import arcanum.core.Reg;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;

/**
 * Серебряная удочка (п. 4.146): забросить, подсечь, а потом тянуть — держать правую кнопку и отпускать на рывках.
 * Крадучись — книга улова.
 */
public class SilverRod extends Item {
    public SilverRod(Properties p) {
        super(p);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
        ItemStack rod = p.getItemInHand(hand);
        StarHook hook = StarHook.of(p);
        if (hook == null) {
            if (p.isSecondaryUseActive()) {
                if (p instanceof ServerPlayer sp) Net.send(sp, new Net.CatchBook(CatchLog.of(sp)));
                return InteractionResultHolder.sidedSuccess(rod, level.isClientSide);
            }
            if (level instanceof ServerLevel sl) {
                level.addFreshEntity(new StarHook(p, level, EnchantmentHelper.getFishingLuckBonus(sl, rod, p),
                        Math.round(EnchantmentHelper.getFishingTimeReduction(sl, rod, p) / 5)));
                level.playSound(null, p.getX(), p.getY(), p.getZ(), Reg.sfx("rod.cast"), SoundSource.PLAYERS, 0.6f, 0.95f + level.random.nextFloat() * 0.1f);
            }
            p.getCooldowns().addCooldown(this, 12);
            p.awardStat(Stats.ITEM_USED.get(this));
            return InteractionResultHolder.sidedSuccess(rod, level.isClientSide);
        }
        if (hook.state() == StarHook.BITE || hook.state() == StarHook.FIGHT) {
            if (!level.isClientSide) hook.strike();
            p.startUsingItem(hand);
            return InteractionResultHolder.consume(rod);
        }
        if (hook.state() == StarHook.LAND) return InteractionResultHolder.pass(rod);
        if (!level.isClientSide) hook.retrieve();
        p.getCooldowns().addCooldown(this, 10);
        return InteractionResultHolder.sidedSuccess(rod, level.isClientSide);
    }

    @Override
    public int getUseDuration(ItemStack s, LivingEntity e) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack s) {
        return UseAnim.NONE;
    }

    /** Подмотка меняет прочность — рука от этого дёргаться не должна. */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack old, ItemStack now, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(old, now);
    }

    @Override
    public int getEnchantmentValue(ItemStack s) {
        return 14;
    }

    @Override
    public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> out, TooltipFlag flag) {
        out.add(Component.translatable("tooltip.arcanum.silver_rod").withStyle(ChatFormatting.GRAY));
        out.add(Component.translatable("tooltip.arcanum.silver_rod.book").withStyle(ChatFormatting.DARK_GRAY));
    }

    static ItemStack held(Player p) {
        return p.getMainHandItem().getItem() instanceof SilverRod ? p.getMainHandItem()
                : p.getOffhandItem().getItem() instanceof SilverRod ? p.getOffhandItem() : ItemStack.EMPTY;
    }

    static boolean reeling(Player p) {
        return p.isUsingItem() && p.getUseItem().getItem() instanceof SilverRod;
    }
}
