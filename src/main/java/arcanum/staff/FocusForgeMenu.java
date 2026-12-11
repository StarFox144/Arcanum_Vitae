package arcanum.staff;

import arcanum.core.Reg;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import javax.annotation.Nullable;

/** Окно Фокус-кузни: слот печати, слот кристалла, кнопки модификаторов (0–6) и «снять все» (10). */
public class FocusForgeMenu extends AbstractContainerMenu {
    public static final int SIGIL_X = 26, SIGIL_Y = 24, CRYSTAL_X = 26, CRYSTAL_Y = 52;
    public static final int INV_Y = 144;
    public static final int BUTTON_CLEAR = 10;

    private final IItemHandlerModifiable items;
    @Nullable
    private final FocusForgeBlockEntity be;

    public FocusForgeMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, new ItemStackHandler(2), null);
    }

    public FocusForgeMenu(int id, Inventory inventory, FocusForgeBlockEntity be) {
        this(id, inventory, be.items(), be);
    }

    private FocusForgeMenu(int id, Inventory inventory, IItemHandlerModifiable items, @Nullable FocusForgeBlockEntity be) {
        super(Reg.FOCUS_FORGE_MENU.get(), id);
        this.items = items;
        this.be = be;
        addSlot(new Filtered(items, FocusForgeBlockEntity.SIGIL, SIGIL_X, SIGIL_Y));
        addSlot(new Filtered(items, FocusForgeBlockEntity.CRYSTAL, CRYSTAL_X, CRYSTAL_Y));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + r * 9 + c, 8 + c * 18, INV_Y + r * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, c, 8 + c * 18, INV_Y + 58));
    }

    public ItemStack sigil() {
        return items.getStackInSlot(FocusForgeBlockEntity.SIGIL);
    }

    public ItemStack crystal() {
        return items.getStackInSlot(FocusForgeBlockEntity.CRYSTAL);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (be == null) return false;
        SigilMod[] all = SigilMod.values();
        if (id >= 0 && id < all.length) {
            be.apply(player, all[id]);
            return true;
        }
        if (id == BUTTON_CLEAR) {
            be.clearMods();
            return true;
        }
        return false;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < 2) {
            if (!moveItemStackTo(stack, 2, 38, true)) return ItemStack.EMPTY;
        } else if (stack.getItem() instanceof SigilItem) {
            if (!moveItemStackTo(stack, 0, 1, false)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, 1, 2, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return be == null || (!be.isRemoved() && player.distanceToSqr(be.getBlockPos().getCenter()) <= 64);
    }

    private static final class Filtered extends SlotItemHandler {
        Filtered(IItemHandlerModifiable handler, int index, int x, int y) {
            super(handler, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return getItemHandler().isItemValid(getSlotIndex(), stack);
        }
    }
}
