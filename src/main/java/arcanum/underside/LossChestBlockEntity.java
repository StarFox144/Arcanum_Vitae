package arcanum.underside;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Сундук потерь (18.3): 54 слота и владелец. Сам BE — не Container, поэтому воронки и чужие механизмы его не видят;
 * окно работает через {@link #view()}. Опустевший сундук исчезает, когда окно закрыто.
 */
public class LossChestBlockEntity extends BlockEntity {
    public static final int SLOTS = 54;
    private final NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
    @Nullable
    private UUID owner;

    public LossChestBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.LOSS_CHEST_BE.get(), pos, state);
    }

    @Nullable
    public UUID owner() {
        return owner;
    }

    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    public boolean canOpen(Player player) {
        return owner == null || owner.equals(player.getUUID()) || player.getAbilities().instabuild || player.hasPermissions(2);
    }

    public boolean isEmptyAll() {
        for (ItemStack s : items) if (!s.isEmpty()) return false;
        return true;
    }

    public int freeSlots() {
        int n = 0;
        for (ItemStack s : items) if (s.isEmpty()) n++;
        return n;
    }

    /** Сложить что влезет; возвращает то, что не влезло. */
    public List<ItemStack> add(List<ItemStack> stacks) {
        List<ItemStack> rest = new java.util.ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            boolean placed = false;
            for (int i = 0; i < SLOTS; i++) {
                if (items.get(i).isEmpty()) {
                    items.set(i, stack.copy());
                    placed = true;
                    break;
                }
            }
            if (!placed) rest.add(stack);
        }
        setChanged();
        return rest;
    }

    public List<ItemStack> items() {
        return items;
    }

    /** Вид для ChestMenu: те же слоты, а закрытие пустого сундука убирает блок. */
    public Container view() {
        return new Container() {
            @Override
            public int getContainerSize() {
                return SLOTS;
            }

            @Override
            public boolean isEmpty() {
                return isEmptyAll();
            }

            @Override
            public ItemStack getItem(int slot) {
                return items.get(slot);
            }

            @Override
            public ItemStack removeItem(int slot, int amount) {
                ItemStack out = ContainerHelper.removeItem(items, slot, amount);
                if (!out.isEmpty()) setChanged();
                return out;
            }

            @Override
            public ItemStack removeItemNoUpdate(int slot) {
                return ContainerHelper.takeItem(items, slot);
            }

            @Override
            public void setItem(int slot, ItemStack stack) {
                items.set(slot, stack);
                setChanged();
            }

            @Override
            public void setChanged() {
                LossChestBlockEntity.this.setChanged();
            }

            @Override
            public boolean stillValid(Player player) {
                return !isRemoved() && player.distanceToSqr(worldPosition.getCenter()) < 64;
            }

            @Override
            public void stopOpen(Player player) {
                if (level != null && !level.isClientSide && isEmptyAll() && !isRemoved()) level.removeBlock(worldPosition, false);
            }

            @Override
            public void clearContent() {
                items.clear();
            }
        };
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        if (owner != null) tag.putUUID("Owner", owner);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
    }
}
