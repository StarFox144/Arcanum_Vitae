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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Трубка эссенций (12.3). Раз в {@link SuctionMath#STEP_TICKS} тиков: тяга = тяга соседей − 1; 1 единица своей
 * эссенции — соседу с наибольшей тягой, если она строго больше своей; 1 единица из соседнего хранилища-«нетрубки»
 * (банка, дистиллятор), если своя тяга к ней строго больше его. Держит до {@link SuctionMath#TUBE_CAPACITY} единиц
 * одной эссенции.
 * <p>
 * «Спящий режим» (12.3): если шаг ничего не изменил, трубка засыпает и не считает, пока её не разбудят — изменение
 * тяги соседа, вставка или забор эссенции, обновление соседнего блока, изменение банки, дистиллятора или Матрицы рядом.
 */
public class TubeBlockEntity extends BlockEntity implements EssenceHandler, Suction {
    @Nullable private ResourceLocation essence;
    private int amount;
    @Nullable private ResourceLocation filter;
    private Map<String, Integer> suction = new TreeMap<>();
    private boolean awake = true;
    private int idle;
    /** Что видит клиент (HUD): эссенция, фильтр и сильнейшая тяга; шлём, только когда это меняется. */
    private String synced = "";
    // Для клиента:
    private String topKey = "";
    private int topValue;

    public TubeBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.TUBE_BE.get(), pos, state);
    }

    @Nullable
    public ResourceLocation essence() {
        return amount > 0 ? essence : null;
    }

    public int amount() {
        return amount;
    }

    @Nullable
    public ResourceLocation filter() {
        return filter;
    }

    public boolean awake() {
        return awake;
    }

    /** Сильнейшая тяга (для HUD): ключ — эссенция или {@link SuctionMath#ANY}. */
    public String topKey() {
        return topKey;
    }

    public int topValue() {
        return topValue;
    }

    public void setFilter(@Nullable ResourceLocation value) {
        filter = getBlockState().getBlock() instanceof FilterTubeBlock ? value : null;
        wake();
        setChanged();
        syncIfChanged(true);
    }

    private boolean closed() {
        return ValveBlock.closed(state());
    }

    /**
     * Состояние из мира, а не из кэша блок-сущности: трубка, поставленная не игроком, меняет соединения в onPlace
     * ещё до создания сущности, и кэш остаётся без соединений до следующего изменения блока.
     */
    private BlockState state() {
        return level != null ? level.getBlockState(worldPosition) : getBlockState();
    }

    @Override
    public void wake() {
        awake = true;
        idle = 0;
    }

    @Override
    public Map<String, Integer> suction(Direction side) {
        return closed() ? Map.of() : suction;
    }

    // ---------- Шаг ----------

    public static void serverTick(Level level, BlockPos pos, BlockState state, TubeBlockEntity be) {
        if (!be.awake) return;
        if (Math.floorMod(level.getGameTime() + pos.hashCode(), SuctionMath.STEP_TICKS) != 0) return;
        be.step();
    }

    /** Один шаг; возвращает, изменилось ли что-нибудь. Публичный — для игровых тестов. */
    public boolean step() {
        if (level == null || level.isClientSide) return false;
        BlockState state = state();
        Map<String, Integer> next;
        if (closed()) {
            next = Map.of();
        } else {
            List<Map<String, Integer>> around = new ArrayList<>(6);
            for (Direction d : Direction.values()) {
                if (!TubeBlock.connected(state, d)) continue;
                BlockPos n = worldPosition.relative(d);
                if (level.isLoaded(n) && level.getBlockEntity(n) instanceof Suction s) around.add(s.suction(d.getOpposite()));
            }
            next = SuctionMath.propagate(around);
            if (filter != null) next = SuctionMath.filtered(next, filter.toString());
        }
        boolean changed = !next.equals(suction);
        if (changed) {
            suction = new TreeMap<>(next);
            Suction.wakeAround(level, worldPosition);
        }
        boolean moved = !closed() && (push(state) | pull(state));
        if (moved) setChanged();
        if (changed || moved) {
            idle = 0;
            syncIfChanged(false);
        } else if (++idle >= 2) {
            awake = false;
        }
        return changed || moved;
    }

    /** Отдать 1 единицу соседу с наибольшей тягой к своей эссенции (строго больше своей). */
    private boolean push(BlockState state) {
        if (amount <= 0 || essence == null) return false;
        String key = essence.toString();
        int best = SuctionMath.of(suction, key);
        EssenceHandler target = null;
        for (Direction d : Direction.values()) {
            if (!TubeBlock.connected(state, d)) continue;
            BlockPos n = worldPosition.relative(d);
            if (!level.isLoaded(n) || !(level.getBlockEntity(n) instanceof Suction s)) continue;
            int v = SuctionMath.of(s.suction(d.getOpposite()), key);
            if (v <= best) continue;
            EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, n, d.getOpposite());
            if (h == null || h.insert(essence, 1, true) <= 0) continue;
            best = v;
            target = h;
        }
        if (target == null) return false;
        ResourceLocation id = essence;
        int put = target.insert(id, 1, false);
        if (put <= 0) return false;
        amount -= put;
        if (amount <= 0) {
            amount = 0;
            essence = null;
        }
        return true;
    }

    /** Взять 1 единицу из соседнего хранилища-«нетрубки», если своя тяга к эссенции строго больше его. */
    private boolean pull(BlockState state) {
        if (amount >= SuctionMath.TUBE_CAPACITY || suction.isEmpty()) return false;
        EssenceHandler from = null;
        ResourceLocation what = null;
        int bestOwn = 0;
        for (Direction d : Direction.values()) {
            if (!TubeBlock.connected(state, d)) continue;
            BlockPos n = worldPosition.relative(d);
            if (!level.isLoaded(n)) continue;
            BlockEntity be = level.getBlockEntity(n);
            if (be instanceof TubeBlockEntity || be instanceof PumpBlockEntity) continue; // трубки и насосы отдают сами
            EssenceHandler h = level.getCapability(EssenceHandler.BLOCK, n, d.getOpposite());
            if (h == null) continue;
            Map<String, Integer> src = be instanceof Suction s ? s.suction(d.getOpposite()) : Map.of();
            for (var e : h.contents().map().entrySet()) {
                ResourceLocation id = e.getKey();
                if (e.getValue() <= 0 || !accepts(id)) continue;
                int own = SuctionMath.of(suction, id.toString());
                if (own <= bestOwn || !SuctionMath.canPull(own, SuctionMath.of(src, id.toString()))) continue;
                bestOwn = own;
                from = h;
                what = id;
            }
        }
        if (from == null) return false;
        int got = from.extract(what, 1, false);
        if (got <= 0) return false;
        essence = what;
        amount += got;
        return true;
    }

    private boolean accepts(ResourceLocation id) {
        if (filter != null && !filter.equals(id)) return false;
        return amount <= 0 || id.equals(essence);
    }

    /** Сломанная трубка: содержимое — наполовину Скверной в чанк (как у дистиллятора). */
    public void spill() {
        if (level != null && !level.isClientSide && amount > 0) ChunkAura.addCorruption(level, worldPosition, amount * 0.5f);
        amount = 0;
        essence = null;
    }

    // ---------- EssenceHandler ----------

    @Override
    public int insert(ResourceLocation id, int offered, boolean simulate) {
        if (offered <= 0 || closed() || !accepts(id)) return 0;
        int ok = Math.min(offered, SuctionMath.TUBE_CAPACITY - amount);
        if (ok > 0 && !simulate) {
            essence = id;
            amount += ok;
            wake();
            setChanged();
            syncIfChanged(false);
        }
        return Math.max(0, ok);
    }

    @Override
    public int extract(ResourceLocation id, int want, boolean simulate) {
        if (want <= 0 || amount <= 0 || closed() || !id.equals(essence)) return 0;
        int ok = Math.min(want, amount);
        if (!simulate) {
            amount -= ok;
            if (amount == 0) essence = null;
            wake();
            setChanged();
            syncIfChanged(false);
        }
        return ok;
    }

    @Override
    public EssenceList contents() {
        return amount > 0 && essence != null ? new EssenceList(Map.of(essence, amount)) : EssenceList.EMPTY;
    }

    // ---------- Сохранение и синхронизация ----------

    private void syncIfChanged(boolean force) {
        if (level == null || level.isClientSide) return;
        String top = "";
        int value = 0;
        for (var e : suction.entrySet()) {
            if (e.getValue() > value) {
                value = e.getValue();
                top = e.getKey();
            }
        }
        topKey = top;
        topValue = value;
        String now = essence() + "|" + filter + "|" + top + "|" + value;
        if (!force && now.equals(synced)) return;
        synced = now;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (essence() != null) {
            tag.putString("essence", essence.toString());
            tag.putInt("amount", amount);
        }
        if (filter != null) tag.putString("filter", filter.toString());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        essence = tag.contains("essence") ? ResourceLocation.tryParse(tag.getString("essence")) : null;
        amount = essence == null ? 0 : Math.max(0, Math.min(SuctionMath.TUBE_CAPACITY, tag.getInt("amount")));
        filter = tag.contains("filter") ? ResourceLocation.tryParse(tag.getString("filter")) : null;
        if (tag.contains("top")) {
            topKey = tag.getString("top");
            topValue = tag.getInt("top_value");
        }
        awake = true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        tag.putString("top", topKey);
        tag.putInt("top_value", topValue);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        super.onDataPacket(net, pkt, registries);
        // Цвет пояска фильтрующей трубки — из блок-сущности: перерисовываем блок.
        if (level != null && getBlockState().getBlock() instanceof FilterTubeBlock) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 8);
    }
}
