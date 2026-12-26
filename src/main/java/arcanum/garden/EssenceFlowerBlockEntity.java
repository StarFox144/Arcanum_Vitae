package arcanum.garden;

import arcanum.ArcanumMod;
import arcanum.core.Reg;
import arcanum.garden.logic.GardenMath;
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

/** Какой эссенции цветок и какого сорта (п. 4.143). Цвет лепестков берётся отсюда. */
public class EssenceFlowerBlockEntity extends BlockEntity {
    private ResourceLocation essence = ArcanumMod.rl("ignis");
    private int quality = 1;

    public EssenceFlowerBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ESSENCE_FLOWER_BE.get(), pos, state);
    }

    public ResourceLocation essence() {
        return essence;
    }

    public int quality() {
        return quality;
    }

    public void set(ResourceLocation essence, int quality) {
        this.essence = essence;
        this.quality = Math.max(1, Math.min(GardenMath.BEST, quality));
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput input) {
        super.applyImplicitComponents(input);
        essence = input.getOrDefault(Reg.ESSENCE_COMPONENT.get(), essence);
        quality = Math.max(1, Math.min(GardenMath.BEST, input.getOrDefault(Reg.QUALITY.get(), 1)));
    }

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        components.set(Reg.ESSENCE_COMPONENT.get(), essence);
        components.set(Reg.QUALITY.get(), quality);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("essence", essence.toString());
        tag.putInt("quality", quality);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("essence"));
        if (id != null && !id.getPath().isEmpty()) essence = id;
        quality = Math.max(1, Math.min(GardenMath.BEST, tag.getInt("quality")));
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
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 8); // лепестки — в новый цвет
    }
}
