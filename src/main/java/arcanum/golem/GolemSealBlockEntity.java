package arcanum.golem;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Данные печати: хозяин (канал — его и цвета), фильтр из 9 «призрачных» предметов и число вида печати. */
public class GolemSealBlockEntity extends BlockEntity implements MenuProvider {
    public static final int FILTER_SIZE = 9;

    @Nullable
    private UUID owner;
    private int value;
    private final SimpleContainer filter = new SimpleContainer(FILTER_SIZE) {
        @Override
        public void setChanged() {
            super.setChanged();
            GolemSealBlockEntity.this.setChanged();
        }
    };

    public GolemSealBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.GOLEM_SEAL_BE.get(), pos, state);
        value = kind().defaultValue;
    }

    public SealKind kind() {
        return getBlockState().getBlock() instanceof GolemSealBlock seal ? seal.kind : SealKind.SEND;
    }

    public int color() {
        return getBlockState().getValue(GolemSealBlock.COLOR);
    }

    public UUID owner() {
        return owner == null ? SealIndex.NOBODY : owner;
    }

    /** Новый хозяин — печать переезжает в его канал того же цвета. */
    public void setOwner(UUID owner) {
        if (level instanceof ServerLevel server) {
            SealIndex index = SealIndex.get(server);
            index.remove(owner(), color(), kind(), worldPosition);
            index.add(owner, color(), kind(), worldPosition);
        }
        this.owner = owner;
        setChanged();
    }

    public boolean mayEdit(Player player) {
        return owner == null || owner.equals(player.getUUID()) || player.isCreative();
    }

    public int value() {
        return value;
    }

    public void setValue(int value) {
        this.value = kind().clamp(value);
        setChanged();
    }

    public SimpleContainer filter() {
        return filter;
    }

    public List<ItemStack> filterItems() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < FILTER_SIZE; i++) if (!filter.getItem(i).isEmpty()) out.add(filter.getItem(i));
        return out;
    }

    /** Пустой фильтр пропускает всё; иначе — предметы того же вида (без учёта прочности и чар). */
    public boolean accepts(ItemStack stack) {
        boolean empty = true;
        for (int i = 0; i < FILTER_SIZE; i++) {
            ItemStack f = filter.getItem(i);
            if (f.isEmpty()) continue;
            empty = false;
            if (ItemStack.isSameItem(f, stack)) return true;
        }
        return empty;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putInt("Value", value);
        ContainerHelper.saveAllItems(tag, filter.getItems(), registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        value = tag.contains("Value") ? kind().clamp(tag.getInt("Value")) : kind().defaultValue;
        filter.clearContent();
        ContainerHelper.loadAllItems(tag, filter.getItems(), registries);
    }

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new SealMenu(id, inventory, this);
    }
}
