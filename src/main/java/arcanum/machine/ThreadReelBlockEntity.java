package arcanum.machine;

import arcanum.core.Reg;
import arcanum.machine.logic.ArmMath;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Нитевод (п. 4.133). Берёт вещи из блока, на котором сидит, и отправляет их по эфирной нити соседу; тот кладёт их в свой
 * блок, а если класть некуда — передаёт дальше по своей нити. Вещи на нити настоящие: оборвите её, и они упадут.
 */
public class ThreadReelBlockEntity extends BlockEntity implements GeoBlockEntity {
    /** Дальность нити; сколько вещей за раз и как часто; сколько связок держит одна нить. */
    public static final int REACH = 16, PORTION = 4, EVERY = 10, LOAD = 8;

    /** Связка вещей в пути: сколько тактов уже едет из time. */
    public static final class Ride {
        public ItemStack stack;
        public int age;

        Ride(ItemStack stack, int age) {
            this.stack = stack;
            this.age = age;
        }
    }

    /** Кто из игроков сейчас ведёт нить и от какого нитевода. */
    private static final Map<UUID, GlobalPos> LEADING = new HashMap<>();

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    @Nullable
    private BlockPos target;
    private ItemStack filter = ItemStack.EMPTY;
    private final List<Ride> rides = new ArrayList<>();
    /** Игрок, что держит свободный конец (id сущности), −1 — никто. */
    private int leader = -1, leadTime;
    private boolean stuck, changed;
    /** Поворот катушки на клиенте. */
    public float spin, lastSpin, speed;

    public ThreadReelBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.THREAD_REEL_BE.get(), pos, state);
    }

    // ---------- что видно ----------

    public Direction facing() {
        return getBlockState().getValue(ThreadReelBlock.FACING);
    }

    @Nullable
    public BlockPos target() {
        return target;
    }

    public ItemStack filter() {
        return filter;
    }

    public List<Ride> rides() {
        return rides;
    }

    public int leader() {
        return leader;
    }

    public boolean stuck() {
        return stuck;
    }

    /** Глазок, через который уходит нить. */
    public static Vec3 eye(BlockPos pos, Direction facing) {
        return Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(facing.getNormal()).scale(12.6 / 16 - 0.5));
    }

    @Nullable
    private ThreadReelBlockEntity other() {
        return level != null && target != null && level.isLoaded(target) && level.getBlockEntity(target) instanceof ThreadReelBlockEntity be ? be : null;
    }

    public int time() {
        return target == null ? 1 : ArmMath.ride(Math.sqrt(target.distSqr(worldPosition)));
    }

    // ---------- нить в руках игрока ----------

    void placed(ServerPlayer player) {
        GlobalPos from = LEADING.get(player.getUUID());
        if (from != null) touched(player);
    }

    void touched(ServerPlayer player) {
        if (player.isSecondaryUseActive()) {
            clear(player);
            return;
        }
        GlobalPos from = LEADING.remove(player.getUUID());
        ThreadReelBlockEntity a = from != null && from.dimension() == level.dimension() && level.isLoaded(from.pos()) && level.getBlockEntity(from.pos()) instanceof ThreadReelBlockEntity be ? be : null;
        if (a != null && a.leader != player.getId()) a = null; // нить давно отпущена
        if (a != null) a.lead(-1);
        if (a == null || a == this) {
            if (a == this) {
                say(player, "dropped");
                return;
            }
            LEADING.put(player.getUUID(), GlobalPos.of(level.dimension(), worldPosition));
            lead(player.getId());
            say(player, "take", REACH);
            sound("block.reel.pull", 0.5f, 1f);
        } else if (!a.link(worldPosition)) say(player, "far", REACH);
        else {
            say(player, "linked");
            arcanum.core.Milestones.award(player, "thread_link");
            sound("block.reel.link", 0.7f, 1f);
        }
    }

    private void lead(int id) {
        leader = id;
        leadTime = 0;
        sync();
    }

    private void clear(ServerPlayer player) {
        boolean had = target != null || !filter.isEmpty();
        spill();
        target = null;
        filter = ItemStack.EMPTY;
        sync();
        say(player, had ? "cleared" : "nothing");
        if (had) sound("block.reel.pull", 0.5f, 0.8f);
    }

    /** Протянуть нить отсюда к другому нитеводу. Встречная нить при этом снимается: вещи не должны ходить по кругу. */
    public boolean link(BlockPos to) {
        if (to.equals(worldPosition) || to.distSqr(worldPosition) > REACH * REACH || !(level.getBlockEntity(to) instanceof ThreadReelBlockEntity b)) return false;
        if (worldPosition.equals(b.target)) {
            b.spill();
            b.target = null;
            b.sync();
        }
        if (!to.equals(target)) spill();
        target = to.immutable();
        stuck = false;
        sync();
        return true;
    }

    void setFilter(ServerPlayer player, ItemStack stack) {
        filter = stack.copyWithCount(1);
        sync();
        player.displayClientMessage(Component.translatable("message.arcanum.reel.filter", stack.getHoverName()).withStyle(ChatFormatting.AQUA), true);
        sound("block.reel.pull", 0.4f, 1.3f);
    }

    /** Для тестов и отладочных сцен. */
    public void setFilter(ItemStack stack) {
        filter = stack.copyWithCount(1);
        sync();
    }

    private void say(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable("message.arcanum.reel." + key, args).withStyle(ChatFormatting.AQUA), true);
    }

    private void sound(String name, float volume, float pitch) {
        level.playSound(null, worldPosition, Reg.sfx(name), SoundSource.BLOCKS, volume, pitch);
    }

    // ---------- работа ----------

    @Nullable
    private IItemHandler store() {
        BlockPos at = worldPosition.relative(facing().getOpposite());
        return level.isLoaded(at) ? level.getCapability(Capabilities.ItemHandler.BLOCK, at, facing()) : null;
    }

    public void serverTick() {
        if (leader >= 0 && ++leadTime % 10 == 0) {
            Player p = level.getEntity(leader) instanceof Player q ? q : null;
            if (p == null || !p.isAlive() || leadTime > 1200 || p.distanceToSqr(Vec3.atCenterOf(worldPosition)) > (REACH + 4) * (REACH + 4)) {
                if (p != null) LEADING.remove(p.getUUID());
                lead(-1);
            }
        }
        if (target != null) {
            ThreadReelBlockEntity to = other();
            if (to != null) carry(to);
            else if (level.isLoaded(target)) { // соседа сломали
                spill();
                target = null;
                stuck = false;
                changed = true;
            }
        }
        if (changed) sync();
    }

    private void carry(ThreadReelBlockEntity to) {
        int time = time();
        boolean was = stuck;
        stuck = false;
        for (int i = 0; i < rides.size(); i++) {
            Ride r = rides.get(i);
            if (r.age < time) {
                r.age++;
                continue;
            }
            ItemStack rest = to.take(r.stack);
            if (rest.getCount() != r.stack.getCount()) changed = true;
            r.stack = rest;
            if (rest.isEmpty()) rides.remove(i--);
            else stuck = true;
        }
        if (was != stuck) changed = true;
        long beat = level.getGameTime() + Math.floorMod(worldPosition.asLong(), EVERY);
        if (beat % EVERY == 0 && !stuck && rides.size() < LOAD && !level.hasNeighborSignal(worldPosition)) pull(to);
    }

    /** Взять связку из своего блока, если соседу есть куда её деть. */
    private void pull(ThreadReelBlockEntity to) {
        IItemHandler h = store();
        if (h == null) return;
        for (int i = 0; i < h.getSlots(); i++) {
            ItemStack give = h.extractItem(i, PORTION, true);
            if (give.isEmpty() || !filter.isEmpty() && !ItemStack.isSameItem(filter, give)) continue;
            int ok = to.free(give, 0);
            if (ok <= 0) continue;
            ItemStack got = h.extractItem(i, ok, false);
            if (got.isEmpty()) continue;
            rides.add(new Ride(got, 0));
            changed = true;
            return;
        }
    }

    /** Сколько из этой связки поместится: в свой блок или, если класть некуда, дальше по нити. */
    private int free(ItemStack stack, int hops) {
        IItemHandler h = store();
        if (h != null) return stack.getCount() - ItemHandlerHelper.insertItemStacked(h, stack.copy(), true).getCount();
        ThreadReelBlockEntity next = other();
        return next == null || hops > 16 || stuck || rides.size() >= LOAD ? 0 : next.free(stack, hops + 1);
    }

    /** Связка доехала. Возвращает то, что не поместилось. */
    private ItemStack take(ItemStack stack) {
        IItemHandler h = store();
        if (h != null) return ItemHandlerHelper.insertItemStacked(h, stack, false);
        if (target == null || stuck || rides.size() >= LOAD) return stack;
        rides.add(new Ride(stack, 0));
        changed = true;
        return ItemStack.EMPTY;
    }

    private void spill() {
        if (level == null || level.isClientSide) return;
        for (Ride r : rides) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, r.stack);
        rides.clear();
    }

    void fall() {
        spill();
    }

    // ---------- клиент ----------

    public void clientTick() {
        int time = time();
        boolean moving = false;
        for (Ride r : rides) if (r.age < time) {
            r.age++;
            moving = true;
        }
        speed += ((moving || leader >= 0 ? 1f : 0f) - speed) * 0.15f;
        lastSpin = spin;
        spin += speed * 0.35f;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // катушку крутит ThreadReelRenderer
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    // ---------- сохранение ----------

    private void sync() {
        changed = false;
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (target != null) tag.put("target", NbtUtils.writeBlockPos(target));
        if (!filter.isEmpty()) tag.put("filter", filter.save(registries));
        ListTag list = new ListTag();
        for (Ride r : rides) {
            CompoundTag t = new CompoundTag();
            t.put("item", r.stack.save(registries));
            t.putInt("age", r.age);
            list.add(t);
        }
        tag.put("rides", list);
        tag.putBoolean("stuck", stuck);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        target = NbtUtils.readBlockPos(tag, "target").orElse(null);
        filter = ItemStack.parseOptional(registries, tag.getCompound("filter"));
        rides.clear();
        for (Tag t : tag.getList("rides", Tag.TAG_COMPOUND)) {
            ItemStack s = ItemStack.parseOptional(registries, ((CompoundTag) t).getCompound("item"));
            if (!s.isEmpty()) rides.add(new Ride(s, ((CompoundTag) t).getInt("age")));
        }
        stuck = tag.getBoolean("stuck");
        leader = tag.contains("leader") ? tag.getInt("leader") : -1;
    }

    /** Кто держит конец нити, знают только клиенты: в мире это не сохраняется. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        tag.putInt("leader", leader);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
