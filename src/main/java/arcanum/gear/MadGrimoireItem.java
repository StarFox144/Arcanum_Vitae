package arcanum.gear;

import arcanum.boss.MadMage;
import arcanum.boss.logic.MageMath;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.staff.Casting;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.staff.StaffParts;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.logic.SigilMath;
import arcanum.warp.Warp;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/**
 * Гримуар безумца (п. 4.140) — трофей Безумного мага: читает случайную печать из посоха хозяина. Эфира не берёт, но каждый раз
 * оставляет временное Помутнение. Печати удержания и «за блок» книга не читает: ими надо управлять самому.
 */
public class MadGrimoireItem extends Item {
    public MadGrimoireItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
        if (!(player instanceof ServerPlayer sp)) return InteractionResultHolder.success(stack);
        Sigil sigil = read(sp);
        if (sigil == null) {
            sp.displayClientMessage(Component.translatable("message.arcanum.grimoire_silent"), true);
            return InteractionResultHolder.fail(stack);
        }
        player.getCooldowns().addCooldown(this, MageMath.GRIMOIRE_COOLDOWN);
        player.awardStat(Stats.ITEM_USED.get(this));
        return InteractionResultHolder.success(stack);
    }

    /** Прочесть случайную печать; {@code null} — посоха нет или ни одна не сработала (тогда и цены нет). */
    @org.jetbrains.annotations.Nullable
    public static Sigil read(ServerPlayer player) {
        ItemStack staff = staff(player);
        if (staff.isEmpty()) return null;
        StaffData data = StaffItem.data(staff);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < data.sigils().size(); i++) {
            Sigil s = Sigil.byId(SigilMath.sigilOf(data.sigils().get(i)));
            if (s != null && s.mode == StaffParts.Mode.ONCE) order.add(i);
        }
        Util.shuffle(order, player.getRandom());
        for (int i : order) {
            ItemStack page = staff.copy(); // колдует копия: настоящий посох эфира не тратит
            StaffItem.setData(page, data.withActive(i).withEther(data.capacity()));
            Sigil sigil = StaffItem.data(page).activeSigil();
            if (sigil == null || data.capacity() < data.cost(sigil) || !Casting.cast(player, page)) continue;
            Warp.addEvent(player, MageMath.GRIMOIRE_WARP);
            ServerLevel level = player.serverLevel();
            level.playSound(null, player.blockPosition(), Reg.sfx("item.madman_grimoire.read"), SoundSource.PLAYERS, 1f, 1f);
            Fx.send(level, Fx.Kind.BLOCK, player.position().add(0, 1.1, 0), player.getLookAngle(), MadMage.VIOLET, 0.7f);
            return sigil;
        }
        return null;
    }

    /** Посох, из которого книга читает: в другой руке, а если нет — первый в инвентаре. */
    private static ItemStack staff(Player player) {
        for (InteractionHand hand : InteractionHand.values()) if (player.getItemInHand(hand).getItem() instanceof StaffItem) return player.getItemInHand(hand);
        for (ItemStack s : player.getInventory().items) if (s.getItem() instanceof StaffItem) return s;
        return ItemStack.EMPTY;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.madman_grimoire").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.madman_grimoire.cost", MageMath.GRIMOIRE_WARP).withStyle(ChatFormatting.DARK_PURPLE));
    }
}
