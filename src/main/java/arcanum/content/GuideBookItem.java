package arcanum.content;

import arcanum.client.ClientHooks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Путеводитель арканиста (п. 4.69): книга-справочник обо всём моде, без требований журнала. Даётся один раз при первом
 * входе (настройка {@code [progression] giveGuideBook}); новый — книга и осколок аметиста на верстаке.
 */
public class GuideBookItem extends Item {
    /** Метка в сохраняемых между смертями данных игрока: путеводитель уже выдан. */
    public static final String GIVEN_KEY = "arcanum_guide_given";

    public GuideBookItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) ClientHooks.openGuide();
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.guide_book").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.arcanum.guide_book.hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** Первый вход в мир: положить путеводитель в инвентарь (или под ноги), если его ещё не выдавали. */
    public static void giveOnce(ServerPlayer player) {
        if (!arcanum.core.Config.GIVE_GUIDE.get()) return;
        var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.getBoolean(GIVEN_KEY)) return;
        persisted.putBoolean(GIVEN_KEY, true);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
        ItemStack book = new ItemStack(arcanum.core.Reg.GUIDE_BOOK.get());
        if (!player.getInventory().add(book)) player.drop(book, false);
    }
}
