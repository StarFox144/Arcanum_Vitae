package arcanum.decor;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

/** Витрина и полка (п. 4.128): вещи напоказ, по одной на место. */
public class ShowBlockEntity extends BlockEntity {
    /** Мебель с местами под вещи. */
    public interface Shows {
        int slots();
    }

    private final NonNullList<ItemStack> items;

    public ShowBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.SHOW_BE.get(), pos, state);
        items = NonNullList.withSize(state.getBlock() instanceof Shows s ? s.slots() : 1, ItemStack.EMPTY);
    }

    public ItemStack item(int slot) {
        return slot >= 0 && slot < items.size() ? items.get(slot) : ItemStack.EMPTY;
    }

    public NonNullList<ItemStack> items() {
        return items;
    }

    /** Сколько мест занято — для компаратора. */
    public int filled() {
        int n = 0;
        for (ItemStack s : items) if (!s.isEmpty()) n++;
        return n;
    }

    /** Поменять вещь на месте с той, что в руке: положить, забрать или обменять. */
    public boolean swap(int slot, Player player, ItemStack hand) {
        ItemStack old = item(slot);
        if (slot < 0 || slot >= items.size() || old.isEmpty() && hand.isEmpty()) return false;
        if (level != null && !level.isClientSide) {
            items.set(slot, hand.isEmpty() ? ItemStack.EMPTY : hand.consumeAndReturn(1, player));
            if (!old.isEmpty()) net.neoforged.neoforge.items.ItemHandlerHelper.giveItemToPlayer(player, old);
            changed();
        }
        return true;
    }

    public void set(int slot, ItemStack stack) {
        items.set(slot, stack);
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
