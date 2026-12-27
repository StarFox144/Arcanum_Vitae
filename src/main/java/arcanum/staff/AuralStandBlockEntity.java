package arcanum.staff;

import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.staff.logic.StaffMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Ауральная стойка (раздел 8.2): заряжает лежащий посох эфиром из ауры чанка — от 2 ед/сек, см. {@link StaffMath#standRate}.
 * Это основной «сток» ауры тира 1: чанк заметно истощается, соседние подпитывают его диффузией.
 */
public class AuralStandBlockEntity extends BlockEntity {
    private ItemStack staff = ItemStack.EMPTY;
    private int lastSyncedEther = -1;

    public AuralStandBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.AURAL_STAND_BE.get(), pos, state);
    }

    public ItemStack staff() {
        return staff;
    }

    public void setStaff(ItemStack stack) {
        staff = stack;
        sync();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, AuralStandBlockEntity be) {
        if (be.staff.isEmpty() || level.getGameTime() % 20 != Math.floorMod(pos.asLong(), 20)) return;
        // На стойке заряжается и посох, и Эфирная батарея (8.2).
        float ether = EtherStore.ether(be.staff);
        float capacity = EtherStore.capacity(be.staff);
        float want = StaffMath.chargeStep(ether, capacity, StaffMath.standRate(capacity));
        if (want <= 0f) return;
        float got = ChunkAura.drain(level, pos, want);
        if (got <= 0f) return;
        EtherStore.set(be.staff, ether + got);
        be.setChanged();
        if (level instanceof ServerLevel server && level.random.nextInt(3) == 0) {
            server.sendParticles(arcanum.core.Reg.RUNE_PARTICLE.get(), pos.getX() + 0.5, pos.getY() + 1.4, pos.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.5);
        }
        int rounded = Math.round(ether + got);
        if (rounded != be.lastSyncedEther) be.sync();
    }

    /** Влить эфир разом — молния через громоотвод (п. 4.142); false — посоха нет или он полон. */
    public boolean infuse(float amount) {
        if (staff.isEmpty()) return false;
        float ether = EtherStore.ether(staff), add = Math.min(amount, EtherStore.capacity(staff) - ether);
        if (add <= 0) return false;
        EtherStore.set(staff, ether + add);
        sync();
        return true;
    }

    private void sync() {
        setChanged();
        lastSyncedEther = staff.isEmpty() ? -1 : Math.round(EtherStore.ether(staff));
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!staff.isEmpty()) tag.put("staff", staff.save(registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        staff = tag.contains("staff") ? ItemStack.parse(registries, tag.getCompound("staff")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        CompoundTag tag = pkt.getTag();
        staff = tag.contains("staff") ? ItemStack.parse(registries, tag.getCompound("staff")).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
    }
}
