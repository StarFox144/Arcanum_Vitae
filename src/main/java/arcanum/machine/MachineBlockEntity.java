package arcanum.machine;

import arcanum.ArcanumMod;
import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.essence.EssenceList;
import arcanum.logistics.EssenceHandler;
import arcanum.logistics.Suction;
import arcanum.logistics.logic.SuctionMath;
import arcanum.machine.logic.MachineMath;
import arcanum.tower.TowerHeartBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Большая машина (п. 4.132): гнёзда, запас эфира, эссенции из трубок и работа за работой, пока есть сырьё и место.
 * Что именно она делает, говорит {@link #find()} наследника; вход, выход, эфир, помощник и вид — общие.
 */
public abstract class MachineBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider, EssenceHandler, Suction {
    public enum Status {
        IDLE, WORKING, NO_ETHER, NO_ESSENCE, FULL, STOPPED, NO_PLAN, LISTENING, DRY;

        /** Просто ждёт: это не поломка и не нехватка. */
        public boolean calm() {
            return this == IDLE || this == LISTENING;
        }
    }

    /** Работа: что взять из гнёзд, что выйдет, чего это стоит. key — рецепт и гнездо: пока он тот же, ход не сбивается. */
    protected record Job(String key, int[] take, List<ItemStack> out, List<MillingRecipe.Extra> extra, int times, float ether, int time, EssenceList essences, float xp) {}

    /** Ответ find: работа или причина, почему её нет. */
    protected record Found(@Nullable Job job, Status why) {
        static final Found NOTHING = new Found(null, Status.IDLE);
    }

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    protected final MachineKind kind;
    protected final ItemStackHandler input, output;
    private final IItemHandler io = new Io();
    protected final Map<ResourceLocation, Integer> essences = new TreeMap<>();
    /** Эссенции, которых ждёт нынешний сплав. */
    protected Map<ResourceLocation, Integer> wanted = Map.of();
    protected float ether;
    private Status status = Status.IDLE;
    private String key = "";
    private int progress, total, helpJobs;
    private boolean helped, stopped, dirty = true, changed;
    private float xp;
    private int signal;
    private long born = Long.MIN_VALUE / 2;
    /** Блоки постройки (п. 4.136), пока складываются в машину: по клеткам, лицом на север. Нужны только картинке. */
    private BlockState[] husk = {};

    protected MachineBlockEntity(BlockEntityType<?> type, MachineKind kind, BlockPos pos, BlockState state) {
        super(type, pos, state);
        this.kind = kind;
        this.input = new ItemStackHandler(kind.inputs) {
            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return accepts(stack);
            }

            @Override
            public int getSlotLimit(int slot) {
                return slotLimit();
            }

            @Override
            protected void onContentsChanged(int slot) {
                inputChanged();
            }
        };
        this.output = new ItemStackHandler(kind.outputs) {
            @Override
            protected void onContentsChanged(int slot) {
                touch();
            }
        };
    }

    // ---------- что делает машина ----------

    /** Годится ли предмет хоть для чего-то. */
    public abstract boolean accepts(ItemStack stack);

    /** Лучшая работа для того, что лежит в гнёздах. Эфир и место проверяет {@link #check}. */
    protected abstract Found find();

    /** Займёт ли автоматика этой вещью ещё одно гнездо. Одно сырьё — не больше двух: иначе воронка забьёт горн железом и сплаву не останется места. */
    protected boolean room(ItemStack stack) {
        int same = 0;
        for (int i = 0; i < kind.inputs; i++) if (ItemStack.isSameItemSameComponents(input.getStackInSlot(i), stack)) same++;
        return same < 2;
    }

    protected int slotLimit() {
        return 64;
    }

    protected void inputChanged() {
        touch();
    }

    /** Последнее слово перед тем, как забрать сырьё и отдать готовое. */
    protected boolean allowed(Job job) {
        return true;
    }

    /** Работа сделана: гнёзда уже обменялись. */
    protected void finished(Job job) {}

    /** Куда можно просто бросить предмет, px модели: {x0, y0, z0, x1, y1, z1}. */
    protected abstract double[] mouth();

    /** Хватает ли работе места, эссенций и эфира. */
    protected Found check(Job job) {
        List<ItemStack> all = new ArrayList<>(job.out);
        for (MillingRecipe.Extra e : job.extra) all.add(e.item().copyWithCount(e.item().getCount() * job.times));
        if (!fits(all)) return new Found(null, Status.FULL);
        for (var e : job.essences.map().entrySet()) if (essences.getOrDefault(e.getKey(), 0) < e.getValue()) return new Found(null, Status.NO_ESSENCE);
        return ether + 1e-3f < job.ether ? new Found(null, Status.NO_ETHER) : new Found(job, Status.WORKING);
    }

    /** Поместится ли всё это в гнёзда готового. */
    protected boolean fits(List<ItemStack> stacks) {
        ItemStackHandler probe = new ItemStackHandler(output.getSlots());
        for (int i = 0; i < output.getSlots(); i++) probe.setStackInSlot(i, output.getStackInSlot(i).copy());
        for (ItemStack s : stacks) if (!ItemHandlerHelper.insertItemStacked(probe, s.copy(), false).isEmpty()) return false;
        return true;
    }

    // ---------- что видно снаружи ----------

    public MachineKind kind() {
        return kind;
    }

    public Direction facing() {
        return getBlockState().getValue(MachineBlock.FACING);
    }

    public ItemStackHandler input() {
        return input;
    }

    public ItemStackHandler output() {
        return output;
    }

    /** Гнёзда для воронок и големов: класть — в сырьё, брать — только готовое. */
    public IItemHandler io() {
        return io;
    }

    public float ether() {
        return ether;
    }

    public Status status() {
        return status;
    }

    public boolean working() {
        return status == Status.WORKING;
    }

    protected boolean stopped() {
        return stopped;
    }

    public boolean helped() {
        return helped && working();
    }

    /** Одной строкой: что машина делает или чего ей не хватает. Для окна и Монокля. */
    public Component line() {
        String s = "gui.arcanum.machine." + status.name().toLowerCase(java.util.Locale.ROOT);
        return working() ? Component.translatable(helped ? s + "_fast" : s, Math.round(done(0) * 100)) : Component.translatable(s);
    }

    /** Доля сделанного, 0…1. */
    public float done(float partial) {
        return total <= 0 ? 0 : Math.min(1f, (progress + (working() ? partial : 0)) / total);
    }

    public ResourceLocation helper() {
        return ArcanumMod.rl(kind.helper);
    }

    public int help() {
        return essences.getOrDefault(helper(), 0);
    }

    public Map<ResourceLocation, Integer> wanted() {
        return wanted;
    }

    public int stored(ResourceLocation essence) {
        return essences.getOrDefault(essence, 0);
    }

    public int signal() {
        int used = 0;
        for (int i = 0; i < output.getSlots(); i++) if (!output.getStackInSlot(i).isEmpty()) used++;
        return used == 0 ? 0 : 1 + 14 * used / output.getSlots();
    }

    public float bornAge(float partial) {
        return level == null ? 1e6f : Math.min(1e6f, level.getGameTime() - born + partial);
    }

    /** Блок постройки, который ещё летит в машину, или null. */
    @Nullable
    public BlockState husk(int cell) {
        return cell < husk.length && !husk[cell].isAir() ? husk[cell] : null;
    }

    // ---------- жизнь ----------

    /** Машину собрали молотком: сначала складываются блоки, потом растёт она сама. */
    void built(BlockState[] cells) {
        Direction f = facing();
        husk = new BlockState[cells.length];
        for (int i = 0; i < cells.length; i++) husk[i] = MachinePattern.unturned(cells[i], f);
        born = level.getGameTime() + arcanum.machine.logic.BuildPlan.MERGE;
        sync();
    }

    void placed() {
        born = level.getGameTime();
        level.playSound(null, worldPosition.above(), Reg.sfx("block.machine.raise"), SoundSource.BLOCKS, 1.2f, kind == MachineKind.FURNACE ? 0.9f : 1f);
        sync();
    }

    /** Машину сломали: всё, что внутри, высыпается, эссенции — наполовину Скверной, как из банки. */
    void fall() {
        double x = worldPosition.getX() + 0.5, y = worldPosition.getY() + 0.5, z = worldPosition.getZ() + 0.5;
        for (ItemStackHandler h : List.of(input, output))
            for (int i = 0; i < h.getSlots(); i++) {
                Containers.dropItemStack(level, x, y, z, h.getStackInSlot(i));
                h.setStackInSlot(i, ItemStack.EMPTY);
            }
        int units = essences.values().stream().mapToInt(Integer::intValue).sum();
        if (units > 0) ChunkAura.addCorruption(level, worldPosition, units * 0.5f);
        essences.clear();
        if (level instanceof ServerLevel server && xp >= 1) ExperienceOrb.award(server, worldPosition.getCenter(), (int) xp);
        xp = 0;
    }

    protected void touch() {
        dirty = changed = true;
        setChanged();
    }

    public void add(float amount) {
        ether = Math.max(0, Math.min(MachineMath.CAPACITY, ether + amount));
        touch();
    }

    public void serverTick() {
        long beat = level.getGameTime() + Math.floorMod(worldPosition.asLong(), 40);
        if (beat % 20 == 0) {
            charge();
            swallow();
            boolean stop = powered();
            if (stop != stopped) {
                stopped = stop;
                dirty = true;
            }
            boolean lit = working();
            if (getBlockState().getValue(MachineBlock.LIT) != lit) level.setBlock(worldPosition, getBlockState().setValue(MachineBlock.LIT, lit), Block.UPDATE_ALL);
        }
        if (beat % MachineMath.EJECT == 0) eject();
        if (dirty || !working() && beat % 20 == 0) {
            dirty = false;
            look();
        }
        if (working() && ++progress >= total) finish();
        if (changed && beat % 5 == 0) sync();
    }

    /** Выбрать работу или понять, чего не хватает. */
    private void look() {
        Map<ResourceLocation, Integer> before = wanted;
        wanted = Map.of();
        Found f = stopped ? new Found(null, Status.STOPPED) : find();
        if (!wanted.equals(before)) Machines.wake(this);
        if (f.job == null) {
            if (f.why != Status.STOPPED) begin("", 0);
            state(f.why);
            return;
        }
        if (!f.job.key.equals(key)) {
            begin(f.job.key, f.job.time);
        }
        state(Status.WORKING);
    }

    private void begin(String to, int time) {
        key = to;
        progress = 0;
        helped = false;
        total = 0;
        if (to.isEmpty()) return;
        if (helpJobs <= 0 && help() > 0) {
            use(helper(), 1);
            helpJobs = MachineMath.HELP_JOBS;
        }
        helped = helpJobs > 0;
        total = MachineMath.ticks(time, helped);
        changed = true;
    }

    private void state(Status to) {
        if (status == to) return;
        status = to;
        changed = true;
    }

    private void use(ResourceLocation essence, int n) {
        int left = essences.getOrDefault(essence, 0) - n;
        if (left > 0) essences.put(essence, left);
        else essences.remove(essence);
        Machines.wake(this);
    }

    private void finish() {
        String was = key;
        Found f = find();
        key = "";
        progress = 0;
        dirty = changed = true;
        if (f.job == null || !f.job.key.equals(was)) return;
        Job job = f.job;
        if (!allowed(job)) return;
        for (int i = 0; i < job.take.length; i++) if (job.take[i] > 0) input.extractItem(i, job.take[i], false);
        ether = Math.max(0, ether - job.ether);
        job.essences.map().forEach(this::use);
        for (ItemStack s : job.out) ItemHandlerHelper.insertItemStacked(output, s.copy(), false);
        for (MillingRecipe.Extra e : job.extra) {
            int n = 0;
            for (int i = 0; i < job.times; i++) n += MachineMath.roll(e.chance(), level.random.nextFloat());
            if (n > 0) ItemHandlerHelper.insertItemStacked(output, e.item().copyWithCount(e.item().getCount() * n), false);
        }
        xp += job.xp;
        if (helpJobs > 0) helpJobs--;
        finished(job);
        level.blockEvent(worldPosition, getBlockState().getBlock(), 1, 0);
        setChanged();
    }

    /** Опыт за плавку — тому, кто достал готовое руками. */
    public void payXp(ServerPlayer player) {
        int n = (int) xp;
        if (n <= 0) return;
        xp -= n;
        ExperienceOrb.award(player.serverLevel(), player.position().add(0, 0.5, 0), n);
        setChanged();
    }

    private void charge() {
        if (ether >= MachineMath.CAPACITY) return;
        float got = TowerHeartBlockEntity.near(level, worldPosition, arcanum.tower.logic.TowerMath.REACH) != null ? MachineMath.TOWER : 0f;
        ChunkAura aura = ChunkAura.get(level, worldPosition);
        float take = MachineMath.draw(ether + got, aura.ether(), aura.base());
        if (take > 0) got += ChunkAura.drain(level, worldPosition, take);
        if (got > 0) add(got);
    }

    /** Сигнал красной пыли у любой нижней клетки останавливает машину. */
    private boolean powered() {
        Direction f = facing();
        for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++)
            if (level.hasNeighborSignal(MachineKind.cell(worldPosition, f, x, 0, z))) return true;
        return false;
    }

    /** Брошенное в раструб или устье проваливается внутрь. */
    private void swallow() {
        double[] m = mouth();
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, area(m), e -> e.isAlive() && !e.getItem().isEmpty())) {
            ItemStack rest = ItemHandlerHelper.insertItemStacked(io, e.getItem().copy(), false);
            if (rest.getCount() == e.getItem().getCount()) continue;
            if (rest.isEmpty()) e.discard();
            else e.setItem(rest);
        }
    }

    /** Брус в пикселях модели → мир. */
    public AABB area(double[] m) {
        return new AABB(point(m[0], m[1], m[2]), point(m[3], m[4], m[5]));
    }

    /** Точка в пикселях модели (x — вправо по модели, z — назад, от середины хозяина) → мир. */
    public net.minecraft.world.phys.Vec3 point(double x, double y, double z) {
        Direction r = MachineKind.right(facing()), b = facing().getOpposite();
        return new net.minecraft.world.phys.Vec3(worldPosition.getX() + 0.5 + (r.getStepX() * x + b.getStepX() * z) / 16, worldPosition.getY() + y / 16,
                worldPosition.getZ() + 0.5 + (r.getStepZ() * x + b.getStepZ() * z) / 16);
    }

    /** Готовое — в сундук, печь или другую машину прямо перед лотком. */
    private void eject() {
        int slot = -1;
        for (int i = 0; i < output.getSlots() && slot < 0; i++) if (!output.getStackInSlot(i).isEmpty()) slot = i;
        if (slot < 0) return;
        BlockPos to = worldPosition.relative(facing());
        if (!level.isLoaded(to)) return;
        IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, to, facing().getOpposite());
        if (h == null) return;
        for (int i = slot; i < output.getSlots(); i++) {
            ItemStack give = output.extractItem(i, 8, true);
            if (give.isEmpty()) continue;
            int moved = give.getCount() - ItemHandlerHelper.insertItemStacked(h, give, false).getCount();
            if (moved > 0) {
                output.extractItem(i, moved, false);
                if (Machines.at(level, to) != null) for (var p : level.players())
                    if (p.distanceToSqr(worldPosition.getCenter()) < 32 * 32) arcanum.core.Milestones.award(p, "machine_relay");
                return;
            }
        }
    }

    // ---------- гнёзда для автоматики ----------

    private final class Io implements IItemHandler {
        @Override
        public int getSlots() {
            return kind.inputs + kind.outputs;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot < kind.inputs ? input.getStackInSlot(slot) : output.getStackInSlot(slot - kind.inputs);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot >= kind.inputs || stack.isEmpty()) return stack;
            if (input.getStackInSlot(slot).isEmpty() && (!accepts(stack) || !room(stack))) return stack;
            return input.insertItem(slot, stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return slot < kind.inputs ? ItemStack.EMPTY : output.extractItem(slot - kind.inputs, amount, simulate);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot < kind.inputs && accepts(stack);
        }
    }

    // ---------- эссенции ----------

    private int limit(ResourceLocation id) {
        return Math.max(id.equals(helper()) ? MachineMath.HELP_CAPACITY : 0, 2 * wanted.getOrDefault(id, 0));
    }

    @Override
    public Map<String, Integer> suction(Direction side) {
        List<String> keys = new ArrayList<>();
        if (help() < MachineMath.HELP_CAPACITY) keys.add(helper().toString());
        for (ResourceLocation id : wanted.keySet()) if (stored(id) < limit(id)) keys.add(id.toString());
        return keys.isEmpty() ? Map.of() : SuctionMath.altar(keys);
    }

    @Override
    public int insert(ResourceLocation essence, int amount, boolean simulate) {
        int ok = Math.max(0, Math.min(amount, limit(essence) - stored(essence)));
        if (ok > 0 && !simulate) {
            essences.merge(essence, ok, Integer::sum);
            touch();
            if (stored(essence) >= limit(essence)) Machines.wake(this);
        }
        return ok;
    }

    /** Лишнее (сплав сменился) можно забрать обратно в банку. */
    @Override
    public int extract(ResourceLocation essence, int amount, boolean simulate) {
        int ok = limit(essence) > 0 ? 0 : Math.min(amount, stored(essence));
        if (ok > 0 && !simulate) {
            use(essence, ok);
            touch();
        }
        return ok;
    }

    @Override
    public EssenceList contents() {
        Map<ResourceLocation, Integer> free = new TreeMap<>();
        essences.forEach((k, v) -> {
            if (limit(k) == 0) free.put(k, v);
        });
        return new EssenceList(free);
    }

    // ---------- вид на клиенте ----------

    /** Раскрутка 0…1 и накопленный угол: рисует их MachineRenderer. */
    public float power, lastPower, angle, lastAngle;
    /** Тактов со времени последней готовой порции. */
    public int sinceDone = 1000;

    public void clientTick() {
        lastPower = power;
        lastAngle = angle;
        power = MachineMath.ramp(power, working() ? helped ? 1f : 0.6f : 0f, 0.02f, 0.015f);
        angle += power;
        if (sinceDone < 1000) sinceDone++;
        if (working() && progress < total) progress++;
        arcanum.client.MachineFx.tick(this);
    }

    @Override
    public boolean triggerEvent(int id, int data) {
        if (id != 1) return super.triggerEvent(id, data);
        if (level != null && level.isClientSide) {
            sinceDone = 0;
            arcanum.client.MachineFx.done(this);
        }
        return true;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // кости двигает MachineRenderer
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    // ---------- окно ----------

    @Override
    public Component getDisplayName() {
        return getBlockState().getBlock().getName();
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new MachineMenu(id, inventory, this);
    }

    // ---------- сохранение ----------

    private void sync() {
        changed = false;
        setChanged();
        if (level == null || level.isClientSide) return;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        int now = signal();
        if (now != signal) {
            signal = now;
            for (int z = 0; z <= MachineKind.DEPTH; z++) for (int x = -MachineKind.SIDE; x <= MachineKind.SIDE; x++) {
                BlockPos p = MachineKind.cell(worldPosition, facing(), x, 0, z);
                level.updateNeighbourForOutputSignal(p, level.getBlockState(p).getBlock());
            }
        }
    }

    private static CompoundTag write(Map<ResourceLocation, Integer> map) {
        CompoundTag t = new CompoundTag();
        map.forEach((k, v) -> t.putInt(k.toString(), v));
        return t;
    }

    private static Map<ResourceLocation, Integer> read(CompoundTag t) {
        Map<ResourceLocation, Integer> out = new TreeMap<>();
        for (String k : t.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(k);
            if (id != null && t.getInt(k) > 0) out.put(id, t.getInt(k));
        }
        return out;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("input", input.serializeNBT(registries));
        tag.put("output", output.serializeNBT(registries));
        tag.put("essences", write(essences));
        tag.put("wanted", write(wanted));
        tag.putFloat("ether", ether);
        tag.putString("status", status.name());
        tag.putString("key", key);
        tag.putInt("progress", progress);
        tag.putInt("total", total);
        tag.putInt("help_jobs", helpJobs);
        tag.putBoolean("helped", helped);
        tag.putFloat("xp", xp);
        tag.putLong("born", born);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("input")) input.deserializeNBT(registries, tag.getCompound("input"));
        if (tag.contains("output")) output.deserializeNBT(registries, tag.getCompound("output"));
        essences.clear();
        essences.putAll(read(tag.getCompound("essences")));
        wanted = read(tag.getCompound("wanted"));
        ether = tag.getFloat("ether");
        status = Status.IDLE;
        for (Status s : Status.values()) if (s.name().equals(tag.getString("status"))) status = s;
        key = tag.getString("key");
        progress = tag.getInt("progress");
        total = tag.getInt("total");
        helpJobs = tag.getInt("help_jobs");
        helped = tag.getBoolean("helped");
        xp = tag.getFloat("xp");
        if (tag.contains("born")) born = tag.getLong("born");
        if (tag.contains("husk")) husk = java.util.Arrays.stream(tag.getIntArray("husk")).mapToObj(net.minecraft.world.level.block.Block::stateById).toArray(BlockState[]::new);
        dirty = true;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        if (husk.length > 0 && bornAge(0) < MachineMath.ASSEMBLE) tag.putIntArray("husk", java.util.Arrays.stream(husk).mapToInt(net.minecraft.world.level.block.Block::getId).toArray());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
