package arcanum.staff;

import net.minecraft.world.item.ItemStack;

/** Предмет-хранилище эфира: посох или Эфирная батарея. Нужен стойке, руническому верстаку и инструментам. */
public final class EtherStore {
    private EtherStore() {}

    public static boolean holds(ItemStack stack) {
        return stack.getItem() instanceof StaffItem || stack.getItem() instanceof EtherBatteryItem;
    }

    public static float ether(ItemStack stack) {
        if (stack.getItem() instanceof StaffItem) return StaffItem.data(stack).ether();
        if (stack.getItem() instanceof EtherBatteryItem) return EtherBatteryItem.ether(stack);
        return 0f;
    }

    public static float capacity(ItemStack stack) {
        if (stack.getItem() instanceof StaffItem) return StaffItem.data(stack).capacity();
        if (stack.getItem() instanceof EtherBatteryItem) return EtherBatteryItem.CAPACITY;
        return 0f;
    }

    public static void set(ItemStack stack, float value) {
        if (stack.getItem() instanceof StaffItem) StaffItem.setData(stack, StaffItem.data(stack).withEther(value));
        else if (stack.getItem() instanceof EtherBatteryItem) EtherBatteryItem.setEther(stack, value);
    }

    /** Цена рецепта верстака: скидку даёт только навершие посоха, у батареи её нет. */
    public static float craftCost(ItemStack stack, float ether) {
        return stack.getItem() instanceof StaffItem ? StaffItem.data(stack).craftCost(ether) : ether;
    }
}
