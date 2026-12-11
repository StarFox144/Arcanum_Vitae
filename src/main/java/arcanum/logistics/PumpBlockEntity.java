package arcanum.logistics;

import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.logistics.logic.SuctionMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.TreeMap;

/**
 * Насос-всасыватель (12.2; правка v1.1 — направленный). Тяга со стороны входа = тяга за выходом − 1 + 32; с выхода и
 * боков не тянет. Раз в {@link SuctionMath#STEP_TICKS} тиков отдаёт 1 единицу в выход, если там её ждут, и берёт
 * 1 единицу из хранилища-«нетрубки» на входе (трубки на входе отдают в насос сами). Спит, как трубка.
 */
public class PumpBlockEntity extends BlockEntity implements EssenceHandler, Suction {
    @Nullable private ResourceLocation essence;
    private int amount;
    private Map<String, Integer> boosted = new TreeMap<>();
    private boolean awake = true;
    private int idle;
    private int syncedTop = -1;
    private int top;

    public PumpBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.PUMP_BE.get(), pos, state);
    }

    public Direction front() {
        return getBlockState().getValue(PumpBlock.FACING);
    }

    /** Сильнейшая тяга на входе — для HUD. */
    public int top() {
        return top;
    }

    @Nullable
    public ResourceLocation essence() {
        return amount > 0 ? essence : null;
    }

    public int amount() {
        return amount;
    }

    @Override
    public void wake() {
        awake = true;
        idle = 0;
    }

    @Override
    public Map<String, Integer> suction(Direction side) {
        return side == front().getOpposite() ? boosted : Map.of();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, PumpBlockEntity be) {
        if (!be.awake) return;
        if (Math.floorMod(level.getGameTime() + pos.hashCode(), SuctionMath.STEP_TICKS) != 0) return;
        be.step();
    }

    /** Один шаг насоса; публичный — для игровых тестов. */
    public boolean step() {
        if (level == null || level.isClientSide) return false;
        Direction front = front();
        BlockPos out = worldPosition.relative(front);
        Map<String, Integer> frontSuction = Map.of();
        if (level.isLoaded(out) && level.getBlockEntity(out) instanceof Suction s) frontSuction = s.suction(front.getOpposite());
        Map<String, Integer> next = SuctionMath.boost(frontSuction);
        boolean changed = !next.equals(boosted);
        if (changed) {
            boosted = new TreeMap<>(next);
            Suction.wakeAround(level, worldPosition);
        }
        boolean moved = push(out, front, frontSuction) | pull(front.getOpposite());
        if (moved) setChanged();
        if (changed || moved) {
            idle = 0;
            sync();
        } else if (++idle >= 2) {
            awake = false;
        }
        return changed || moved;
    }

    private boolean push(BlockPos out, Direction front, Map<String, Integer> frontSuction) {
        if (amount <= 0 || essence == null || SuctionMath.of(frontSuction, essence.toString()) <= 0) return false;
        EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, out, front.getOpposite());
        if (h == null) return false;
        int put = h.insert(essence, 1, false);
        if (put <= 0) return false;
        amount -= put;
        if (amount <= 0) {
            amount = 0;
            essence = null;
        }
        return true;
    }

    private boolean pull(Direction back) {
        if (amount >= SuctionMath.TUBE_CAPACITY || boosted.isEmpty()) return false;
        BlockPos in = worldPosition.relative(back);
        if (!level.isLoaded(in)) return false;
        BlockEntity be = level.getBlockEntity(in);
        if (be instanceof TubeBlockEntity || be instanceof PumpBlockEntity) return false;
        EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, in, back.getOpposite());
        if (h == null) return false;
        Map<String, Integer> src = be instanceof Suction s ? s.suction(back.getOpposite()) : Map.of();
        ResourceLocation what = null;
        int bestOwn = 0;
        for (var e : h.contents().map().entrySet()) {
            ResourceLocation id = e.getKey();
            if (e.getValue() <= 0 || (amount > 0 && !id.equals(essence))) continue;
            int own = SuctionMath.of(boosted, id.toString());
            if (own > bestOwn && SuctionMath.canPull(own, SuctionMath.of(src, id.toString()))) {
                bestOwn = own;
                what = id;
            }
        }
        if (what == null) return false;
        int got = h.extract(what, 1, false);
        if (got <= 0) return false;
        essence = what;
        amount += got;
        return true;
    }

    public void spill() {
        if (level != null && !level.isClientSide && amount > 0) ChunkAura.addCorruption(level, worldPosition, amount * 0.5f);
        amount = 0;
        essence = null;
    }

    // ---------- EssenceHandler: принимает только со входа (так зарегистрирована capability) ----------

    @Override
    public int insert(ResourceLocation id, int offered, boolean simulate) {
        if (offered <= 0 || (amount > 0 && !id.equals(essence))) return 0;
        int ok = Math.min(offered, SuctionMath.TUBE_CAPACITY - amount);
        if (ok > 0 && !simulate) {
            essence = id;
            amount += ok;
            wake();
            setChanged();
        }
        return Math.max(0, ok);
    }

    @Override
    public int extract(ResourceLocation id, int want, boolean simulate) {
        if (want <= 0 || amount <= 0 || !id.equals(essence)) return 0;
        int ok = Math.min(want, amount);
        if (!simulate) {
            amount -= ok;
            if (amount == 0) essence = null;
            wake();
            setChanged();
        }
        return ok;
    }

    @Override
    public EssenceList contents() {
        return amount > 0 && essence != null ? new EssenceList(Map.of(essence, amount)) : EssenceList.EMPTY;
    }

    private void sync() {
        int value = 0;
        for (int v : boosted.values()) value = Math.max(value, v);
        top = value;
        if (value == syncedTop || level == null) return;
        syncedTop = value;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (essence() != null) {
            tag.putString("essence", essence.toString());
            tag.putInt("amount", amount);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        essence = tag.contains("essence") ? ResourceLocation.tryParse(tag.getString("essence")) : null;
        amount = essence == null ? 0 : Math.max(0, Math.min(SuctionMath.TUBE_CAPACITY, tag.getInt("amount")));
        if (tag.contains("top")) top = tag.getInt("top");
        awake = true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        tag.putInt("top", top);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
