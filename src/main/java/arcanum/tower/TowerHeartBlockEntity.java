package arcanum.tower;

import arcanum.aura.ChunkAura;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.staff.EtherStore;
import arcanum.staff.StaffData;
import arcanum.staff.StaffItem;
import arcanum.tower.logic.TowerMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Хранит принятые осколки, хозяина и ход пробуждения; проснувшись — покровительствует округе. */
public class TowerHeartBlockEntity extends BlockEntity {
    /** Порядок осколков: бит i маски — стихия i. */
    public static final List<String> ELEMENTS = List.of("ignis", "aqua", "terra", "ventus", "ordo", "chaos");
    /** Лампы ищем в этих пределах от сердца: по сторонам, вниз и вверх. */
    private static final int LAMP_SIDE = 18, LAMP_BELOW = 30, LAMP_ABOVE = 8;
    private static final Map<ResourceKey<Level>, Set<BlockPos>> AWAKE = new java.util.concurrent.ConcurrentHashMap<>(); // спрашивает и генерация мира — из своих потоков

    private int shards;
    /** Сколько эфира уже влито: дубовый посох держит 25, поэтому сердце копит вливания. */
    private float poured;
    private boolean awake;
    private int waking;
    private int lampLayer = Integer.MIN_VALUE;
    @Nullable
    private UUID owner;
    private String ownerName = "";

    public TowerHeartBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.TOWER_HEART_BE.get(), pos, state);
    }

    public int shards() {
        return shards;
    }

    public boolean awake() {
        return awake;
    }

    /** Такт пробуждения (0 — не просыпается). */
    public int waking() {
        return waking;
    }

    @Nullable
    public UUID owner() {
        return owner;
    }

    public String ownerName() {
        return ownerName;
    }

    // ---------- Проснувшиеся сердца поблизости ----------

    /** Ближайшее проснувшееся сердце в radius блоках; null — такого нет. */
    @Nullable
    public static BlockPos near(Level level, BlockPos pos, int radius) {
        Set<BlockPos> set = AWAKE.get(level.dimension());
        if (set == null) return null;
        BlockPos best = null;
        for (BlockPos p : set) if (p.distSqr(pos) <= (double) radius * radius && (best == null || p.distSqr(pos) < best.distSqr(pos))) best = p;
        return best;
    }

    private void remember(boolean on) {
        if (level == null || level.isClientSide) return;
        Set<BlockPos> set = AWAKE.computeIfAbsent(level.dimension(), k -> java.util.concurrent.ConcurrentHashMap.newKeySet());
        if (on) set.add(worldPosition.immutable());
        else set.remove(worldPosition);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (awake) remember(true);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        remember(false);
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        remember(false);
    }

    // ---------- Подношение ----------

    /** Стихия осколка: 0..5 или −1. */
    public static int element(ItemStack stack) {
        for (int i = 0; i < ELEMENTS.size(); i++) if (stack.is(Reg.SHARDS.get(ELEMENTS.get(i)).get())) return i;
        return -1;
    }

    public boolean accepts(ItemStack stack) {
        return !awake && (element(stack) >= 0 || stack.getItem() instanceof StaffItem);
    }

    /** Отдать осколок или влить эфир посоха; говорит игроку, чего ещё не хватает. */
    public void offer(Player player, ItemStack stack) {
        if (level == null || awake || waking > 0) return;
        int e = element(stack);
        if (e >= 0) {
            if ((shards & 1 << e) != 0) {
                player.displayClientMessage(Component.translatable("message.arcanum.tower_heart.have", stack.getHoverName()), true);
                return;
            }
            shards |= 1 << e;
            stack.consume(1, player);
            level.playSound(null, worldPosition, SoundEvents.AMETHYST_CLUSTER_PLACE, SoundSource.BLOCKS, 1f, 0.8f + 0.1f * Integer.bitCount(shards));
            sync();
            describe(player);
            return;
        }
        if (!TowerMath.complete(shards)) {
            describe(player);
            return;
        }
        StaffData d = StaffItem.data(stack);
        if (!player.getAbilities().instabuild) {
            float take = TowerMath.pour(d.ether(), poured);
            if (take > 0) {
                StaffItem.setData(stack, d.withEther(d.ether() - take));
                poured += take;
            }
            if (poured + 1e-3f < TowerMath.WAKE_ETHER) {
                if (take > 0) level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 0.7f + 0.6f * poured / TowerMath.WAKE_ETHER);
                player.displayClientMessage(Component.translatable("message.arcanum.tower_heart.ether", (int) poured, Math.round(TowerMath.WAKE_ETHER)), true);
                sync();
                return;
            }
        }
        poured = 0;
        owner = player.getUUID();
        ownerName = player.getGameProfile().getName();
        waking = 1;
        lampLayer = Integer.MIN_VALUE;
        level.playSound(null, worldPosition, Reg.sfx("block.tower_heart.wake"), SoundSource.BLOCKS, 2f, 1f);
        sync();
    }

    public void describe(Player player) {
        Component text;
        if (awake) text = Component.translatable("message.arcanum.tower_heart.awake", ownerName);
        else if (waking > 0) return;
        else if (TowerMath.complete(shards)) text = Component.translatable("message.arcanum.tower_heart.ready", (int) Math.ceil(TowerMath.WAKE_ETHER - poured));
        else {
            Component list = Component.empty();
            for (int i = 0; i < ELEMENTS.size(); i++) {
                if ((shards & 1 << i) != 0) continue;
                Component name = Component.translatable("essence.arcanum." + ELEMENTS.get(i));
                list = list.getString().isEmpty() ? name : Component.empty().append(list).append(", ").append(name);
            }
            text = Component.translatable("message.arcanum.tower_heart.needs", list);
        }
        player.displayClientMessage(text, true);
    }

    /** Багровая ночь одолела (п. 4.142): сердце засыпает. Осколки при нём, но эфир нужно влить заново. */
    public void overcome() {
        if (level == null || level.isClientSide || !awake) return;
        awake = false;
        poured = 0;
        remember(false);
        level.setBlock(worldPosition, getBlockState().setValue(TowerHeartBlock.LIT, false), Block.UPDATE_ALL);
        sync();
    }

    /** Сердце сняли: осколки остаются владельцу, проснувшееся засыпает. */
    void dropShards() {
        if (level == null) return;
        for (int i = 0; i < ELEMENTS.size(); i++)
            if ((shards & 1 << i) != 0) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5,
                    new ItemStack(Reg.SHARDS.get(ELEMENTS.get(i)).get()));
        shards = 0;
        poured = 0;
    }

    // ---------- Такт ----------

    public static void serverTick(Level level, BlockPos pos, BlockState state, TowerHeartBlockEntity be) {
        ServerLevel server = (ServerLevel) level;
        if (be.waking > 0) {
            be.wakeTick(server, pos, state);
            return;
        }
        if (!be.awake || level.getGameTime() % 20 != Math.floorMod(pos.asLong(), 20)) return;
        double reach = TowerMath.REACH * TowerMath.REACH;
        for (Player player : server.players()) {
            if (player.blockPosition().distSqr(pos) > reach) continue;
            float left = TowerMath.CHARGE;
            for (int i = 0; i < player.getInventory().getContainerSize() && left > 1e-3f; i++) {
                ItemStack s = player.getInventory().getItem(i);
                if (!(s.getItem() instanceof StaffItem)) continue;
                float ether = EtherStore.ether(s), add = Math.min(left, EtherStore.capacity(s) - ether);
                if (add <= 0) continue;
                EtherStore.set(s, ether + add);
                left -= add;
            }
        }
        if (level.getGameTime() % 100 < 20 && ChunkAura.get(level, pos).corruption() > 0) ChunkAura.addCorruption(level, pos, -0.5f);
    }

    private void wakeTick(ServerLevel server, BlockPos pos, BlockState state) {
        int t = waking++;
        Vec3 at = Vec3.atCenterOf(pos);
        if (t % 24 == 1) Fx.circle(server, at.add(0, -0.4, 0), new Vec3(0, 1, 0), 0xA98CFF, 1.5f + t / 40f);
        if (t % 6 == 0) server.sendParticles(Fx.mote(t % 12 == 0 ? 0xFFD98A : 0xA98CFF, 1.2f), at.x, at.y + 0.3, at.z, 3, 0.8, 0.6, 0.8, 0.02);
        int layer = TowerMath.wakeLayer(t, LAMP_BELOW, LAMP_ABOVE);
        if (layer != Integer.MIN_VALUE)
            for (int y = lampLayer == Integer.MIN_VALUE ? -LAMP_BELOW : lampLayer + 1; y <= layer; y++) light(server, pos, y);
        lampLayer = layer;
        if (t < TowerMath.WAKE_TICKS) {
            if (t % 20 == 0) setChanged();
            return;
        }
        waking = 0;
        awake = true;
        remember(true);
        server.setBlock(pos, state.setValue(TowerHeartBlock.LIT, true), Block.UPDATE_ALL);
        Fx.send(server, Fx.Kind.RITUAL, at, 0xC9B4FF, 1.4f);
        server.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.4f, 1.2f);
        if (owner != null && server.getPlayerByUUID(owner) instanceof net.minecraft.server.level.ServerPlayer p) Towers.awakened(p, pos);
        sync();
    }

    /** Зажечь лампы и очаги одного слоя. */
    private static void light(ServerLevel level, BlockPos heart, int dy) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = -LAMP_SIDE; x <= LAMP_SIDE; x++)
            for (int z = -LAMP_SIDE; z <= LAMP_SIDE; z++) {
                p.set(heart.getX() + x, heart.getY() + dy, heart.getZ() + z);
                if (!level.isLoaded(p)) continue;
                BlockState s = level.getBlockState(p);
                if (!(s.getBlock() instanceof MageLampBlock || s.getBlock() instanceof CampfireBlock
                        || s.getBlock() instanceof arcanum.decor.MovingBlock && s.hasProperty(BlockStateProperties.LIT)) || s.getValue(BlockStateProperties.LIT)) continue;
                level.setBlock(p, s.setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
                level.sendParticles(Fx.mote(0xFFE2A0, 1.4f), p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 6, 0.25, 0.25, 0.25, 0.03);
                level.playSound(null, p, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.6f, 0.9f + level.random.nextFloat() * 0.5f);
            }
    }

    // ---------- Сохранение ----------

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("shards", shards);
        tag.putFloat("poured", poured);
        tag.putBoolean("awake", awake);
        tag.putInt("waking", waking);
        if (owner != null) tag.putUUID("owner", owner);
        tag.putString("owner_name", ownerName);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        shards = tag.getInt("shards");
        poured = tag.getFloat("poured");
        awake = tag.getBoolean("awake");
        waking = tag.getInt("waking");
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        ownerName = tag.getString("owner_name");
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
}
