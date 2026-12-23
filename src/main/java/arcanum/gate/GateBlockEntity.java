package arcanum.gate;

import arcanum.aura.ChunkAura;
import arcanum.core.Fx;
import arcanum.core.Reg;
import arcanum.gate.logic.GateMath;
import arcanum.tower.TowerHeartBlockEntity;
import arcanum.tower.logic.TowerMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/** Состояние врат: имя, цвет, запас эфира, камни на местах, открыт ли проход и куда. Тропы — в {@link GateNetwork}. */
public class GateBlockEntity extends BlockEntity implements GeoBlockEntity {
    public enum Phase {
        IDLE, OPENING, OPEN, CLOSING
    }

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private String name = "";
    private int color;
    private float ether;
    private int repair;
    /** Время мира: когда арку поставили и когда подняли последние камни; далёкое прошлое — всё уже стоит. */
    private long born = Long.MIN_VALUE / 2, raised = Long.MIN_VALUE / 2;
    private Phase phase = Phase.IDLE;
    private long since;
    @Nullable
    private GlobalPos target;
    private int targetColor;
    /** Цвета троп — руны на боковых камнях свода. */
    private int[] links = new int[0];
    private boolean known;
    /** Врата из руин: камень потемнел и оброс мхом — таким он и остаётся после починки. */
    private boolean old;

    public GateBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.GATE_BE.get(), pos, state);
        old = state.getValue(GateBlock.BROKEN);
        repair = old ? 0 : GateMath.REPAIR;
    }

    // ---------- что видно снаружи ----------

    public String gateName() {
        return name;
    }

    public int color() {
        return color != 0 ? color : Gates.defaultColor(level);
    }

    public float ether() {
        return ether;
    }

    /** Поднято ли REPAIR порций камней из REPAIR. */
    public int repair() {
        return repair;
    }

    public boolean whole() {
        return repair >= GateMath.REPAIR;
    }

    public boolean old() {
        return old;
    }

    public Phase phase() {
        return phase;
    }

    @Nullable
    public GlobalPos target() {
        return target;
    }

    public int targetColor() {
        return targetColor;
    }

    public int[] links() {
        return links;
    }

    public Direction facing() {
        return getBlockState().getValue(GateBlock.FACING);
    }

    /** Сколько тактов идёт нынешняя фаза. */
    public float phaseAge(float partial) {
        return level == null ? 0 : level.getGameTime() - since + partial;
    }

    public float bornAge(float partial) {
        return level == null ? 1e6f : Math.min(1e6f, level.getGameTime() - born + partial);
    }

    public float raisedAge(float partial) {
        return level == null ? 1e6f : Math.min(1e6f, level.getGameTime() - raised + partial);
    }

    public GlobalPos here() {
        return GlobalPos.of(level.dimension(), worldPosition);
    }

    // ---------- жизнь арки ----------

    /** Поставили новую: камни собираются в арку на глазах. */
    void placed(String custom) {
        name = custom;
        color = Gates.defaultColor(level);
        born = level.getGameTime();
        level.playSound(null, worldPosition.above(2), Reg.sfx("block.gate.raise"), SoundSource.BLOCKS, 1.4f, 1f);
        remember();
    }

    /** Поднять ещё одну порцию упавших камней; true — арка снова цела. */
    boolean mend() {
        repair++;
        raised = level.getGameTime();
        level.playSound(null, worldPosition.above(2), Reg.sfx("block.gate.raise"), SoundSource.BLOCKS, 0.9f, 1.15f + 0.05f * repair);
        if (whole()) {
            level.setBlock(worldPosition, getBlockState().setValue(GateBlock.BROKEN, false), Block.UPDATE_ALL);
            color = Gates.defaultColor(level);
            remember();
        }
        sync();
        return whole();
    }

    void rename(String to) {
        name = to;
        remember();
    }

    void paint(int to) {
        color = to;
        remember();
    }

    /** Записать себя в сеть и перечитать тропы; соседям по тропам — новый цвет рун. */
    private void remember() {
        if (!(level instanceof ServerLevel server) || !whole()) return;
        known = true;
        GateNetwork.Gate g = GateNetwork.get(server.getServer()).put(here(), name, color());
        for (GlobalPos p : g.links()) GateNetwork.refresh(server.getServer(), p);
        readLinks();
    }

    void readLinks() {
        if (!(level instanceof ServerLevel server)) return;
        GateNetwork net = GateNetwork.get(server.getServer());
        GateNetwork.Gate g = net.gate(here());
        links = g == null ? new int[0] : g.links().stream().mapToInt(p -> net.gate(p) == null ? 0x808080 : net.gate(p).color()).toArray();
        sync();
    }

    /** Арка рухнула: тропы рвутся, их руны выпадают. */
    void fall() {
        if (!(level instanceof ServerLevel server)) return;
        shut(true);
        List<GlobalPos> with = GateNetwork.get(server.getServer()).remove(here());
        for (GlobalPos p : with) GateNetwork.refresh(server.getServer(), p);
        if (!with.isEmpty()) Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.6, worldPosition.getZ() + 0.5, new ItemStack(Reg.PATH_RUNE.get(), with.size()));
    }

    // ---------- эфир ----------

    void add(float amount) {
        int was = (int) ether;
        ether = Math.min(GateMath.CAPACITY, Math.max(0, ether + amount));
        if ((int) ether != was) sync();
        else setChanged();
    }

    private void charge(ServerLevel server) {
        if (ether >= GateMath.CAPACITY) return;
        float got = TowerHeartBlockEntity.near(server, worldPosition, TowerMath.REACH) != null ? GateMath.TOWER : 0f;
        ChunkAura aura = ChunkAura.get(server, worldPosition);
        if (aura.ether() > aura.base() * GateMath.SPARE) got += ChunkAura.drain(server, worldPosition, GateMath.TRICKLE);
        if (got > 0) add(got);
    }

    // ---------- проход ----------

    /** Открыть проход к to: начинают загораться руны. */
    void open(GlobalPos to, int toColor) {
        target = to;
        targetColor = toColor;
        phase(Phase.OPENING);
    }

    private void phase(Phase p) {
        phase = p;
        since = level.getGameTime();
        BlockState s = getBlockState();
        boolean lit = p == Phase.OPEN;
        if (s.getValue(GateBlock.LIT) != lit) level.setBlock(worldPosition, s.setValue(GateBlock.LIT, lit), Block.UPDATE_ALL);
        sync();
    }

    /** Закрыть; both — и вторые врата тоже. */
    void shut(boolean both) {
        if (phase == Phase.IDLE || phase == Phase.CLOSING) return;
        GlobalPos to = target;
        phase(Phase.CLOSING);
        level.playSound(null, worldPosition.above(2), Reg.sfx("block.gate.close"), SoundSource.BLOCKS, 1.1f, 1f);
        if (both && to != null && level instanceof ServerLevel server) {
            GateBlockEntity other = Gates.loaded(server.getServer(), to);
            if (other != null && here().equals(other.target)) other.shut(false);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, GateBlockEntity be) {
        ServerLevel server = (ServerLevel) level;
        if (!be.whole()) return;
        if (!be.known) be.remember();
        long now = level.getGameTime();
        if (now % 20 == Math.floorMod(pos.asLong(), 20)) be.charge(server);
        int age = (int) (now - be.since);
        switch (be.phase) {
            case IDLE -> {
            }
            case OPENING -> {
                if (age % 5 == 1 && age < 30) level.playSound(null, pos.above(2), Reg.sfx("block.gate.rune"), SoundSource.BLOCKS, 0.8f, 0.8f + 0.09f * (age / 5));
                if (age < GateMath.OPENING) return;
                be.phase(Phase.OPEN);
                Vec3 mid = Vec3.atBottomCenterOf(pos).add(0, 2, 0);
                level.playSound(null, pos.above(2), Reg.sfx("block.gate.open"), SoundSource.BLOCKS, 1.4f, 1f);
                server.sendParticles(Fx.mote(be.targetColor, 1.6f), mid.x, mid.y, mid.z, 40, 0.8, 1.1, 0.8, 0.05);
            }
            case OPEN -> {
                if (be.target == null || age >= GateMath.OPEN) {
                    be.shut(true);
                    return;
                }
                ServerLevel there = server.getServer().getLevel(be.target.dimension());
                if (there == null) {
                    be.shut(false);
                    return;
                }
                if (age % 100 == 0) Gates.hold(there, be.target.pos());
                be.carry(server, there);
            }
            case CLOSING -> {
                if (age < GateMath.CLOSING) return;
                be.target = null;
                be.phase(Phase.IDLE);
            }
        }
    }

    /** Всех, кто коснулся завесы, — ко вторым вратам. */
    private void carry(ServerLevel from, ServerLevel there) {
        AABB film = GateShape.film(worldPosition, facing());
        List<Entity> in = from.getEntities((Entity) null, film, e -> !e.isSpectator() && e.canUsePortal(false) && !Gates.rooted(e));
        for (Entity e : in) {
            if (e.isRemoved()) continue;
            if (e.isOnPortalCooldown()) {
                e.setPortalCooldown(Gates.COOLDOWN); // стоит в завесе — ещё не вышел
                continue;
            }
            GateBlockEntity exit = Gates.at(there, target.pos());
            if (exit == null || !exit.whole()) {
                shut(false);
                return;
            }
            Gates.pass(from, this, there, exit, e);
        }
    }

    // ---------- вид ----------

    public static void clientTick(Level level, BlockPos pos, BlockState state, GateBlockEntity be) {
        arcanum.client.GateFx.tick(level, pos, be);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // позы костей считает GateRenderer: сборка арки, починка, руны
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    // ---------- сохранение ----------

    void sync() {
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("name", name);
        tag.putInt("color", color);
        tag.putFloat("ether", ether);
        tag.putInt("repair", repair);
        tag.putBoolean("old", old);
        tag.putLong("born", born);
        tag.putLong("raised", raised);
        tag.putString("phase", phase.name());
        tag.putLong("since", since);
        if (target != null) tag.put("target", GateNetwork.write(target));
        tag.putInt("target_color", targetColor);
        tag.putIntArray("links", links);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        name = tag.getString("name");
        color = tag.getInt("color");
        ether = tag.getFloat("ether");
        if (tag.contains("repair")) repair = tag.getInt("repair");
        if (tag.contains("old")) old = tag.getBoolean("old");
        if (tag.contains("born")) born = tag.getLong("born");
        if (tag.contains("raised")) raised = tag.getLong("raised");
        phase = Phase.IDLE;
        for (Phase p : Phase.values()) if (p.name().equals(tag.getString("phase"))) phase = p;
        since = tag.getLong("since");
        target = tag.contains("target") ? GateNetwork.read(tag.getCompound("target")) : null;
        targetColor = tag.getInt("target_color");
        links = tag.getIntArray("links");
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
