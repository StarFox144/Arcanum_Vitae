package arcanum.golem;

import arcanum.core.Reg;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Окно печати (16.4, открывается «Посохом голема»): 9 слотов фильтра — «призраки» (клик предметом кладёт его копию,
 * пустой рукой — убирает), число вида печати и цвет-канал. Кнопки — через ванильный clickMenuButton.
 */
public class SealMenu extends AbstractContainerMenu {
    public static final int FILTER_X = 8, FILTER_Y = 30;
    public static final int INV_Y = 120;
    /** Кнопки: 0–15 — цвет, 100–103 — число −10, −1, +1, +10. */
    public static final int BUTTON_VALUE = 100;
    private static final int[] STEPS = {-10, -1, 1, 10};

    private final Container filter;
    /** data[0] — число, data[1] — цвет, data[2] — вид печати. */
    private final ContainerData data;
    @Nullable
    private final GolemSealBlockEntity be;

    /** Клиент: фильтр и числа придут синхронизацией. */
    public SealMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, new SimpleContainer(GolemSealBlockEntity.FILTER_SIZE), new SimpleContainerData(3), null);
    }

    public SealMenu(int id, Inventory inventory, GolemSealBlockEntity be) {
        this(id, inventory, be.filter(), new ContainerData() {
            @Override
            public int get(int i) {
                return switch (i) {
                    case 0 -> be.value();
                    case 1 -> be.color();
                    default -> be.kind().ordinal();
                };
            }

            @Override
            public void set(int i, int v) {}

            @Override
            public int getCount() {
                return 3;
            }
        }, be);
    }

    private SealMenu(int id, Inventory inventory, Container filter, ContainerData data, @Nullable GolemSealBlockEntity be) {
        super(Reg.SEAL_MENU.get(), id);
        this.filter = filter;
        this.data = data;
        this.be = be;
        for (int i = 0; i < GolemSealBlockEntity.FILTER_SIZE; i++) addSlot(new Ghost(filter, i, FILTER_X + i * 18, FILTER_Y));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + r * 9 + c, 8 + c * 18, INV_Y + r * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, c, 8 + c * 18, INV_Y + 58));
        addDataSlots(data);
    }

    public SealKind kind() {
        int k = data.get(2);
        SealKind[] all = SealKind.values();
        return k >= 0 && k < all.length ? all[k] : SealKind.SEND;
    }

    public int value() {
        return data.get(0);
    }

    public int color() {
        return data.get(1);
    }

    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        if (slotId >= 0 && slotId < GolemSealBlockEntity.FILTER_SIZE) {
            if (type == ClickType.PICKUP || type == ClickType.QUICK_MOVE) {
                ItemStack carried = getCarried();
                filter.setItem(slotId, carried.isEmpty() ? ItemStack.EMPTY : carried.copyWithCount(1));
            }
            return;
        }
        super.clicked(slotId, button, type, player);
    }

    /** Shift-клик из инвентаря кладёт копию предмета в первый пустой слот фильтра. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < GolemSealBlockEntity.FILTER_SIZE) return ItemStack.EMPTY;
        ItemStack stack = slots.get(index).getItem();
        if (stack.isEmpty()) return ItemStack.EMPTY;
        for (int i = 0; i < GolemSealBlockEntity.FILTER_SIZE; i++) {
            if (ItemStack.isSameItem(filter.getItem(i), stack)) return ItemStack.EMPTY;
        }
        for (int i = 0; i < GolemSealBlockEntity.FILTER_SIZE; i++) {
            if (filter.getItem(i).isEmpty()) {
                filter.setItem(i, stack.copyWithCount(1));
                break;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (be == null || !be.mayEdit(player)) return false;
        if (id >= 0 && id < 16) {
            var level = be.getLevel();
            if (level != null) level.setBlockAndUpdate(be.getBlockPos(), be.getBlockState().setValue(GolemSealBlock.COLOR, id));
            return true;
        }
        if (id >= BUTTON_VALUE && id < BUTTON_VALUE + STEPS.length) {
            be.setValue(be.value() + STEPS[id - BUTTON_VALUE]);
            return true;
        }
        return false;
    }

    public static int step(int button) {
        return STEPS[button];
    }

    @Override
    public boolean stillValid(Player player) {
        return be == null || (!be.isRemoved() && player.distanceToSqr(be.getBlockPos().getCenter()) <= 64);
    }

    /** Слот фильтра: предмет в нём — только образец, взять или положить его как обычно нельзя. */
    static final class Ghost extends Slot {
        Ghost(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }
}
