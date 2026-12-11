package arcanum.runic;

import arcanum.content.EssenceCrystalItem;
import arcanum.core.Reg;
import arcanum.staff.StaffItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;

/** Рунический верстак хранит содержимое сетки, посох и кристаллы между открытиями (раздел 10.1). */
public class RunicWorkbenchBlockEntity extends BlockEntity implements MenuProvider {
    private int version;

    private final ItemStackHandler items = new ItemStackHandler(RunicCrafting.SLOTS) {
        @Override
        protected void onContentsChanged(int slot) {
            version++;
            setChanged();
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return RunicWorkbenchBlockEntity.isValid(slot, stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot == RunicCrafting.STAFF ? 1 : 64;
        }
    };

    public RunicWorkbenchBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.RUNIC_WORKBENCH_BE.get(), pos, state);
    }

    public static boolean isValid(int slot, ItemStack stack) {
        if (slot == RunicCrafting.STAFF) return arcanum.staff.EtherStore.holds(stack);
        if (slot >= RunicCrafting.CRYSTALS) return stack.is(Reg.ESSENCE_CRYSTAL.get()) && EssenceCrystalItem.essenceOf(stack) != null;
        return true;
    }

    public ItemStackHandler items() {
        return items;
    }

    /** Растёт при каждом изменении содержимого — меню по нему понимает, что пора пересчитать рецепт. */
    public int version() {
        return version;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.arcanum.runic_workbench");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new RunicWorkbenchMenu(id, inventory, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("items", items.serializeNBT(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("items")) items.deserializeNBT(registries, tag.getCompound("items"));
    }
}
