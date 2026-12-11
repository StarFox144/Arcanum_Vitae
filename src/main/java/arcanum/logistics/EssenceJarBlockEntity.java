package arcanum.logistics;

import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.logistics.logic.JarMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Optional;

/** Банка эссенции (12.2): до 250 единиц одной эссенции, ярлык пускает только свою. Цвет содержимого = цвет эссенции. */
public class EssenceJarBlockEntity extends BlockEntity implements EssenceHandler, Suction {
    @Nullable private ResourceLocation essence;
    private int amount;
    @Nullable private ResourceLocation label;

    public EssenceJarBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ESSENCE_JAR_BE.get(), pos, state);
    }

    public JarData data() {
        return new JarData(Optional.ofNullable(amount > 0 ? essence : null), amount, Optional.ofNullable(label));
    }

    public void setData(JarData d) {
        essence = d.essence().orElse(null);
        amount = essence == null ? 0 : d.amount();
        label = d.label().orElse(null);
        changed();
    }

    @Nullable
    public ResourceLocation essence() {
        return amount > 0 ? essence : null;
    }

    public int amount() {
        return amount;
    }

    @Nullable
    public ResourceLocation label() {
        return label;
    }

    /** Ярлык по текущей эссенции, а если он уже есть — снять. Возвращает новый ярлык (или null). */
    @Nullable
    public ResourceLocation toggleLabel() {
        label = label != null ? null : essence();
        changed();
        return label;
    }

    @Override
    public int insert(ResourceLocation incoming, int offered, boolean simulate) {
        int ok = JarMath.accepts(str(essence()), amount, str(label), incoming.toString(), offered);
        if (ok > 0 && !simulate) {
            essence = incoming;
            amount += ok;
            changed();
        }
        return ok;
    }

    @Override
    public int extract(ResourceLocation wanted, int want, boolean simulate) {
        if (want <= 0 || amount <= 0 || !wanted.equals(essence)) return 0;
        int ok = Math.min(want, amount);
        if (!simulate) {
            amount -= ok;
            if (amount == 0) essence = null;
            changed();
        }
        return ok;
    }

    @Override
    public EssenceList contents() {
        ResourceLocation e = essence();
        return e == null ? EssenceList.EMPTY : new EssenceList(Map.of(e, amount));
    }

    private static String str(@Nullable ResourceLocation id) {
        return id == null ? null : id.toString();
    }

    /** Тяга банки (12.3): полная — 0, с ярлыком — 48 к своей эссенции, иначе 32 (пустая — к любой). */
    @Override
    public Map<String, Integer> suction(net.minecraft.core.Direction side) {
        return arcanum.logistics.logic.SuctionMath.jar(str(essence()), amount, str(label), JarMath.CAPACITY);
    }

    /** Сохранить, обновить ступень заполнения модели и отправить клиенту (цвет и HUD Монокля). */
    private void changed() {
        setChanged();
        if (level == null || level.isClientSide) return;
        Suction.wakeAround(level, worldPosition);
        BlockState state = getBlockState();
        int step = JarMath.fillStep(amount);
        if (state.hasProperty(EssenceJarBlock.FILL) && state.getValue(EssenceJarBlock.FILL) != step) {
            level.setBlock(worldPosition, state.setValue(EssenceJarBlock.FILL, step), 3);
        } else {
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    // ---------- Предмет: содержимое переносится вместе с банкой ----------

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (amount > 0 || label != null) components.set(Reg.JAR_DATA.get(), data());
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput input) {
        super.applyImplicitComponents(input);
        JarData d = input.get(Reg.JAR_DATA.get());
        if (d != null) {
            essence = d.essence().orElse(null);
            amount = essence == null ? 0 : d.amount();
            label = d.label().orElse(null);
        }
    }

    @Override
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove("essence");
        tag.remove("amount");
        tag.remove("label");
    }

    // ---------- Сохранение и синхронизация ----------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (essence() != null) {
            tag.putString("essence", essence.toString());
            tag.putInt("amount", amount);
        }
        if (label != null) tag.putString("label", label.toString());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        essence = tag.contains("essence") ? ResourceLocation.tryParse(tag.getString("essence")) : null;
        amount = essence == null ? 0 : Math.max(0, Math.min(JarMath.CAPACITY, tag.getInt("amount")));
        label = tag.contains("label") ? ResourceLocation.tryParse(tag.getString("label")) : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        super.onDataPacket(net, pkt, registries);
        // Цвет содержимого — из блок-сущности: перерисовываем блок.
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 8);
    }
}
