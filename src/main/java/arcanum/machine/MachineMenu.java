package arcanum.machine;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;

/** Окно большой машины: слева сырьё, справа готовое. Ход работы и запасы экран берёт прямо у машины. */
public class MachineMenu extends AbstractContainerMenu {
    public static final int IN_X = 14, OUT_X = 108, SLOT_Y = 40, INV_Y = 108, PLAN_X = 80, PLAN_Y = SLOT_Y + 28;

    public final MachineBlockEntity machine;
    private final int own;
    /** Насколько ниже инвентарь: у стана три ряда сырья. */
    public final int drop;

    public MachineMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, client(inventory, buf.readBlockPos()));
    }

    private static MachineBlockEntity client(Inventory inventory, BlockPos pos) {
        if (inventory.player.level().getBlockEntity(pos) instanceof MachineBlockEntity be) return be;
        throw new IllegalStateException("no machine at " + pos);
    }

    public MachineMenu(int id, Inventory inventory, MachineBlockEntity be) {
        super(Reg.MACHINE_MENU.get(), id);
        this.machine = be;
        MachineKind k = be.kind();
        boolean client = inventory.player.level().isClientSide;
        ItemStackHandler in = client ? new ItemStackHandler(k.inputs) : be.input(), out = client ? new ItemStackHandler(k.outputs) : be.output();
        int rows = (k.inputs + 2) / 3;
        drop = rows > 2 ? 18 : 0;
        for (int i = 0; i < k.inputs; i++) addSlot(new SlotItemHandler(in, i, IN_X + i % 3 * 18, SLOT_Y + (rows == 1 ? 9 : 0) + i / 3 * 18) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return machine.accepts(stack);
            }
        });
        for (int i = 0; i < k.outputs; i++) addSlot(new SlotItemHandler(out, i, OUT_X + i % 3 * 18, SLOT_Y + drop / 2 + i / 3 * 18) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }

            @Override
            public void onTake(Player player, ItemStack stack) {
                super.onTake(player, stack);
                if (player instanceof ServerPlayer sp) machine.payXp(sp);
            }
        });
        if (be instanceof AssemblyStandBlockEntity stand) addSlot(new SlotItemHandler(client ? new ItemStackHandler(1) {
            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }
        } : stand.plan(), 0, PLAN_X, PLAN_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return BlueprintItem.of(stack) != null;
            }
        });
        own = slots.size();
        for (int r = 0; r < 3; r++) for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + r * 9 + c, 8 + c * 18, INV_Y + drop + r * 18));
        for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, c, 8 + c * 18, INV_Y + drop + 58));
    }

    public int inputs() {
        return machine.kind().inputs;
    }

    private boolean plan(ItemStack stack) {
        return machine instanceof AssemblyStandBlockEntity && BlueprintItem.of(stack) != null;
    }

    public int own() {
        return own;
    }

    @Override
    public boolean stillValid(Player player) {
        return !machine.isRemoved() && player.position().distanceToSqr(Vec3.atCenterOf(machine.getBlockPos().relative(machine.facing().getOpposite()))) < 81;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), copy = stack.copy();
        if (index < own ? !moveItemStackTo(stack, own, own + 36, true) : !moveItemStackTo(stack, plan(stack) ? own - 1 : 0, plan(stack) ? own : inputs(), false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        if (index >= inputs() && index < own) slot.onTake(player, copy);
        return copy;
    }
}
