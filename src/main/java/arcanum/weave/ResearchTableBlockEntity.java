package arcanum.weave;

import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Стол исследователя (6.3): держит Пергамент (1 на попытку Плетения) и Перо с чернилами (1 прочности за клетку).
 */
public class ResearchTableBlockEntity extends BlockEntity {
    private ItemStack parchment = ItemStack.EMPTY;
    private ItemStack quill = ItemStack.EMPTY;

    public ResearchTableBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.RESEARCH_TABLE_BE.get(), pos, state);
    }

    public ItemStack parchment() {
        return parchment;
    }

    public ItemStack quill() {
        return quill;
    }

    /** Сколько клеток ещё напишет перо. */
    public int ink() {
        return quill.isEmpty() ? 0 : quill.getMaxDamage() - quill.getDamageValue();
    }

    /** Положить пергамент или перо из руки; возвращает остаток в руке. */
    public ItemStack insert(ItemStack held) {
        if (held.is(Reg.PARCHMENT.get())) {
            if (parchment.isEmpty()) {
                parchment = held.split(held.getMaxStackSize());
            } else {
                int room = parchment.getMaxStackSize() - parchment.getCount();
                parchment.grow(held.split(room).getCount());
            }
            changed();
        } else if (held.is(Reg.QUILL.get()) && quill.isEmpty()) {
            quill = held.split(1);
            changed();
        }
        return held;
    }

    /** Забрать всё (Shift + ПКМ пустой рукой или разрушение стола). */
    public ItemStack[] takeAll() {
        ItemStack[] out = {parchment, quill};
        parchment = ItemStack.EMPTY;
        quill = ItemStack.EMPTY;
        changed();
        return out;
    }

    /** Хватит ли на попытку из {@code cells} клеток. */
    public boolean canAfford(int cells) {
        return !parchment.isEmpty() && ink() >= cells;
    }

    /** Потратить 1 пергамент и {@code cells} чернил; исписанное перо ломается. */
    public void consume(int cells) {
        parchment.shrink(1);
        if (parchment.isEmpty()) parchment = ItemStack.EMPTY;
        if (!quill.isEmpty() && cells > 0) {
            int damage = quill.getDamageValue() + cells;
            if (damage >= quill.getMaxDamage()) {
                quill = ItemStack.EMPTY;
                if (level != null) level.playSound(null, worldPosition, SoundEvents.ITEM_BREAK, SoundSource.BLOCKS, 0.8f, 1.2f);
            } else {
                quill.setDamageValue(damage);
            }
        }
        changed();
    }

    /** Для игровых тестов. */
    public void set(ItemStack parchment, ItemStack quill) {
        this.parchment = parchment;
        this.quill = quill;
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!parchment.isEmpty()) tag.put("parchment", parchment.save(registries));
        if (!quill.isEmpty()) tag.put("quill", quill.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        parchment = tag.contains("parchment") ? ItemStack.parse(registries, tag.getCompound("parchment")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
        quill = tag.contains("quill") ? ItemStack.parse(registries, tag.getCompound("quill")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
