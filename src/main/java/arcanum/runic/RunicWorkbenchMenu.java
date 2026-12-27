package arcanum.runic;

import arcanum.core.Reg;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

import javax.annotation.Nullable;

/**
 * Меню рунического верстака (раздел 10). Рецепт пересчитывается на сервере при каждом изменении содержимого;
 * стоимость, эфир посоха и причина «нельзя скрафтить» идут на клиент через ContainerData.
 * Shift-клик по результату крафтит, пока хватает эфира и ингредиентов.
 */
public class RunicWorkbenchMenu extends AbstractContainerMenu {
    // Координаты слотов (левый верхний угол предмета) — общие с экраном.
    public static final int CRYSTAL_X = 17, CRYSTAL_Y = 8;
    public static final int GRID_X = 35, GRID_Y = 30;
    public static final int STAFF_X = 107, STAFF_Y = 66;
    public static final int RESULT_X = 134, RESULT_Y = 48;
    public static final int INV_Y = 104;
    public static final int RESULT_SLOT = RunicCrafting.SLOTS;
    private static final int INV_START = RESULT_SLOT + 1, INV_END = INV_START + 36;

    /** data[0] — стоимость ×10, data[1] — эфир посоха ×10, data[2] — Status.ordinal(). */
    private final ContainerData data;
    private final IItemHandlerModifiable items;
    @Nullable private final RunicWorkbenchBlockEntity be;
    private final ContainerLevelAccess access;
    private final Player player;
    private final ResultContainer result = new ResultContainer();
    private long lastFx = -1;
    private RunicCrafting.Match match = RunicCrafting.Match.NONE;
    private int seenVersion = -1;

    /** Клиент: содержимое придёт синхронизацией слотов. */
    public RunicWorkbenchMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, new ItemStackHandler(RunicCrafting.SLOTS), null, ContainerLevelAccess.NULL);
    }

    public RunicWorkbenchMenu(int id, Inventory inventory, RunicWorkbenchBlockEntity be) {
        this(id, inventory, be.items(), be, ContainerLevelAccess.create(be.getLevel(), be.getBlockPos()));
    }

    private RunicWorkbenchMenu(int id, Inventory inventory, IItemHandlerModifiable items, @Nullable RunicWorkbenchBlockEntity be,
                               ContainerLevelAccess access) {
        super(Reg.RUNIC_MENU.get(), id);
        this.items = items;
        this.be = be;
        this.access = access;
        this.player = inventory.player;
        this.data = new SimpleContainerData(3);

        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                addSlot(new SlotItemHandler(items, RunicCrafting.GRID + r * 3 + c, GRID_X + c * 18, GRID_Y + r * 18));
            }
        }
        addSlot(new FilteredSlot(items, RunicCrafting.STAFF, STAFF_X, STAFF_Y));
        for (int i = 0; i < 6; i++) addSlot(new FilteredSlot(items, RunicCrafting.CRYSTALS + i, CRYSTAL_X + i * 18, CRYSTAL_Y));
        addSlot(new OutputSlot(result, 0, RESULT_X, RESULT_Y));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + r * 9 + c, 8 + c * 18, INV_Y + r * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, c, 8 + c * 18, INV_Y + 58));
        addDataSlots(data);
        refresh();
    }

    // ---------- Данные для экрана ----------

    public float cost() {
        return data.get(0) / 10f;
    }

    public float staffEther() {
        return data.get(1) / 10f;
    }

    public RunicCrafting.Status status() {
        int i = data.get(2);
        return i >= 0 && i < RunicCrafting.Status.values().length ? RunicCrafting.Status.values()[i] : RunicCrafting.Status.NONE;
    }

    // ---------- Пересчёт ----------

    private void refresh() {
        if (be == null || be.getLevel() == null || be.getLevel().isClientSide) return;
        seenVersion = be.version();
        match = RunicCrafting.find(be.getLevel(), player, items);
        result.setItem(0, match.result().copy());
        data.set(0, Math.round(match.ether() * 10));
        ItemStack staff = items.getStackInSlot(RunicCrafting.STAFF);
        data.set(1, arcanum.staff.EtherStore.holds(staff) ? Math.round(arcanum.staff.EtherStore.ether(staff) * 10) : -1);
        data.set(2, match.status().ordinal());
    }

    @Override
    public void broadcastChanges() {
        if (be != null && be.version() != seenVersion) refresh();
        super.broadcastChanges();
    }

    /** За верстаком может стоять и второй игрок: если он в этот же тик забрал результат, старый счёт уже неверен (п. 4.148). */
    @Override
    public void clicked(int slot, int button, net.minecraft.world.inventory.ClickType type, Player who) {
        if (be != null && be.version() != seenVersion) refresh();
        super.clicked(slot, button, type, who);
    }

    private boolean craftOnce() {
        if (be == null || !match.canCraft()) return false;
        RunicCrafting.consume(items, match, player);
        if (player instanceof ServerPlayer sp) {
            arcanum.core.ServerEvents.markCrafted(sp, net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(match.result().getItem()));
            arcanum.warp.Warp.crafted(sp, match.result());
            if (sp.serverLevel().getGameTime() != lastFx) { // п. 4.76: вспышка рунного круга (раз в тик при Shift-клике)
                lastFx = sp.serverLevel().getGameTime();
                arcanum.core.Fx.send(sp.serverLevel(), arcanum.core.Fx.Kind.CRAFT,
                        net.minecraft.world.phys.Vec3.atCenterOf(be.getBlockPos()).add(0, 0.6, 0), 0x7FE0FF, 1f);
            }
        }
        refresh();
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        return be == null || stillValid(access, player, Reg.RUNIC_WORKBENCH.get());
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        if (index == RESULT_SLOT) {
            // Shift-клик: крафтим, пока хватает эфира и ингредиентов и есть место в инвентаре.
            for (int guard = 0; guard < 64 && match.canCraft(); guard++) {
                ItemStack out = match.result().copy();
                if (!moveItemStackTo(out, INV_START, INV_END, true)) break; // места нет совсем
                if (!out.isEmpty()) player.drop(out, false);             // поместилось частично
                craftOnce();
            }
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < RESULT_SLOT) {
            if (!moveItemStackTo(stack, INV_START, INV_END, true)) return ItemStack.EMPTY;
        } else {
            // Из инвентаря: посох — в слот посоха, кристаллы — в кристальные слоты, остальное — в сетку.
            boolean moved = false;
            if (RunicWorkbenchBlockEntity.isValid(RunicCrafting.STAFF, stack)) moved = moveItemStackTo(stack, 9, 10, false);
            else if (RunicWorkbenchBlockEntity.isValid(RunicCrafting.CRYSTALS, stack)) moved = moveItemStackTo(stack, 10, 16, false);
            if (!moved && !moveItemStackTo(stack, 0, 9, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    private static final class FilteredSlot extends SlotItemHandler {
        FilteredSlot(IItemHandlerModifiable handler, int index, int x, int y) {
            super(handler, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return RunicWorkbenchBlockEntity.isValid(getSlotIndex(), stack);
        }
    }

    /** Результат: забрать можно, только если рецепт выполним; при взятии списываются ингредиенты и эфир. */
    private final class OutputSlot extends Slot {
        OutputSlot(ResultContainer container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return match.canCraft() || (player.level().isClientSide && status() == RunicCrafting.Status.OK);
        }

        @Override
        public void onTake(Player player, ItemStack stack) {
            if (!player.level().isClientSide) craftOnce();
            super.onTake(player, stack);
        }
    }
}
