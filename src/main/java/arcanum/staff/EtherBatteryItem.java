package arcanum.staff;

import arcanum.core.Reg;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Эфирная батарея (8.2, тир 3): переносной запас на 500 эфира. Заряжается на Ауральной стойке, как посох;
 * из инвентаря сама доливает посох в главной руке (10 эфира в секунду). В руническом верстаке встаёт вместо посоха
 * (10.2: «вместо посоха можно вставить Эфирную батарею»).
 */
public class EtherBatteryItem extends Item {
    public static final float CAPACITY = 500f;
    public static final float RATE = 10f;

    public EtherBatteryItem(Properties properties) {
        super(properties);
    }

    public static float ether(ItemStack stack) {
        return stack.getOrDefault(Reg.STORED_ETHER.get(), 0f);
    }

    public static void setEther(ItemStack stack, float value) {
        stack.set(Reg.STORED_ETHER.get(), Math.max(0f, Math.min(CAPACITY, value)));
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (level.isClientSide || !(entity instanceof Player player) || level.getGameTime() % 20 != 0) return;
        topUp(stack, player.getMainHandItem());
    }

    /** Секунда перелива: до {@link #RATE} эфира из батареи в посох. Возвращает, сколько перелито. */
    public static float topUp(ItemStack battery, ItemStack staff) {
        float stored = ether(battery);
        if (stored <= 0f || !(staff.getItem() instanceof StaffItem)) return 0f;
        StaffData d = StaffItem.data(staff);
        float give = Math.min(RATE, Math.min(stored, d.capacity() - d.ether()));
        if (give <= 1e-4f) return 0f;
        StaffItem.setData(staff, d.withEther(d.ether() + give));
        setEther(battery, stored - give);
        return give;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13f * ether(stack) / CAPACITY);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x9A80FF;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.arcanum.ether_battery.ether", String.format("%.0f", ether(stack)), (int) CAPACITY)
                .withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.arcanum.ether_battery").withStyle(ChatFormatting.DARK_GRAY));
    }
}
