package arcanum.logistics;

import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.essence.Compositions;
import arcanum.essence.EssenceList;
import arcanum.logistics.logic.DistillMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

/**
 * Дистиллятор (12.2): раз в 3 секунды разделяет предмет из своего слота на эссенции за 1 эфир ауры чанка и раздаёт
 * их в соседние банки. Отходы — 5 % единиц эссенций Скверной в чанк, с фильтр-колонной сверху — 1 %.
 * Если раздать некуда, держит до {@link DistillMath#BUFFER_LIMIT} единиц и останавливается.
 */
public class DistillerBlockEntity extends BlockEntity implements EssenceHandler {
    public enum Status { IDLE, WORKING, NO_ETHER, FULL, UNKNOWN_ITEM }

    private final ItemStackHandler input = new ItemStackHandler(1) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return level == null || !Compositions.get(level, stack).isEmpty();
        }

        @Override
        protected void onContentsChanged(int slot) {
            sync();
        }
    };
    private final Map<ResourceLocation, Integer> buffer = new TreeMap<>();
    private int progress;
    private Status status = Status.IDLE;

    public DistillerBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.DISTILLER_BE.get(), pos, state);
    }

    public ItemStackHandler input() {
        return input;
    }

    public Status status() {
        return status;
    }

    public EssenceList buffer() {
        return new EssenceList(buffer);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, DistillerBlockEntity be) {
        boolean dirty = false;
        if (!be.buffer.isEmpty() && level.getGameTime() % 10 == 0) dirty = be.push(level, pos);
        Status before = be.status;
        ItemStack in = be.input.getStackInSlot(0);
        if (in.isEmpty()) {
            be.progress = 0;
            be.status = Status.IDLE;
        } else if (be.bufferTotal() >= DistillMath.BUFFER_LIMIT) {
            be.status = Status.FULL;
        } else {
            EssenceList comp = Compositions.get(level, in);
            if (comp.isEmpty()) {
                be.status = Status.UNKNOWN_ITEM;
            } else if (be.progress < DistillMath.TICKS_PER_ITEM) {
                be.progress++;
                be.status = Status.WORKING;
            } else if (ChunkAura.get(level, pos).ether() < DistillMath.ETHER_PER_ITEM) {
                be.status = Status.NO_ETHER;
            } else {
                be.distill(level, pos, comp);
                dirty = true;
            }
        }
        if (dirty || before != be.status) be.sync();
    }

    private void distill(Level level, BlockPos pos, EssenceList comp) {
        input.extractItem(0, 1, false);
        separate(level, pos, comp);
    }

    /**
     * Сифон (12.2): порция раствора соседнего тигля — так же за 1 эфир и с теми же отходами, что предмет.
     * Возвращает, сколько единиц взято; 0 — буфер полон, нет эфира или раствор пуст.
     */
    public int distillSolution(Level level, BlockPos pos, arcanum.content.CrucibleBlockEntity crucible, int portion) {
        if (bufferTotal() >= DistillMath.BUFFER_LIMIT || ChunkAura.get(level, pos).ether() < DistillMath.ETHER_PER_ITEM) return 0;
        EssenceList taken = crucible.drawSolution(portion);
        if (taken.isEmpty()) return 0;
        separate(level, pos, taken);
        sync();
        return taken.total();
    }

    private void separate(Level level, BlockPos pos, EssenceList comp) {
        ChunkAura.drain(level, pos, DistillMath.ETHER_PER_ITEM);
        comp.map().forEach((id, n) -> buffer.merge(id, n, Integer::sum));
        int units = comp.total();
        FilterColumnBlockEntity filter = level.getBlockEntity(pos.above()) instanceof FilterColumnBlockEntity f ? f : null;
        boolean filtered = filter != null && filter.filters();
        ChunkAura.addCorruption(level, pos, (float) DistillMath.waste(units, filtered));
        if (filtered) filter.addFill(DistillMath.trapped(units));
        progress = 0;
        status = Status.WORKING;
        push(level, pos);
    }

    /** Раздать буфер в соседние хранилища эссенций (банки; позже — трубки). */
    private boolean push(Level level, BlockPos pos) {
        boolean moved = false;
        for (Direction d : Direction.values()) {
            if (buffer.isEmpty()) break;
            EssenceHandler target = level.getCapability(EssenceHandler.BLOCK, pos.relative(d), d.getOpposite());
            if (target == null || target == this) continue;
            for (var e : new ArrayList<>(buffer.entrySet())) {
                int n = target.insert(e.getKey(), e.getValue(), false);
                if (n <= 0) continue;
                if (!moved && level.random.nextInt(3) == 0)
                    level.playSound(null, worldPosition, arcanum.core.Reg.sfx("block.distiller.drip"), net.minecraft.sounds.SoundSource.BLOCKS, 0.4f, 1f);
                moved = true;
                if (n >= e.getValue()) buffer.remove(e.getKey());
                else buffer.put(e.getKey(), e.getValue() - n);
            }
        }
        return moved;
    }

    private int bufferTotal() {
        int t = 0;
        for (int v : buffer.values()) t += v;
        return t;
    }

    /** Разрушенный дистиллятор: эссенции из буфера — наполовину Скверной в чанк (как слив тигля, 9.5). */
    public void spill(Level level, BlockPos pos) {
        int units = bufferTotal();
        if (units > 0) ChunkAura.addCorruption(level, pos, units * 0.5f);
        buffer.clear();
    }

    // ---------- EssenceHandler: брать можно только готовое из буфера ----------

    @Override
    public int insert(ResourceLocation essence, int amount, boolean simulate) {
        return 0;
    }

    @Override
    public int extract(ResourceLocation essence, int amount, boolean simulate) {
        int have = buffer.getOrDefault(essence, 0);
        int ok = Math.min(have, Math.max(0, amount));
        if (ok > 0 && !simulate) {
            if (ok == have) buffer.remove(essence);
            else buffer.put(essence, have - ok);
            sync();
        }
        return ok;
    }

    @Override
    public EssenceList contents() {
        return buffer();
    }

    // ---------- Сохранение и синхронизация ----------

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            Suction.wakeAround(level, worldPosition); // в буфере новое — трубки рядом могут забрать
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("input", input.serializeNBT(registries));
        CompoundTag buf = new CompoundTag();
        buffer.forEach((k, v) -> buf.putInt(k.toString(), v));
        tag.put("buffer", buf);
        tag.putInt("progress", progress);
        tag.putString("status", status.name());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        input.deserializeNBT(registries, tag.getCompound("input"));
        buffer.clear();
        CompoundTag buf = tag.getCompound("buffer");
        for (String key : buf.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null && buf.getInt(key) > 0) buffer.put(id, buf.getInt(key));
        }
        progress = tag.getInt("progress");
        try {
            status = Status.valueOf(tag.getString("status"));
        } catch (IllegalArgumentException e) {
            status = Status.IDLE;
        }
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
