package arcanum.ward;

import arcanum.aura.ChunkAura;
import arcanum.core.Reg;
import arcanum.ward.logic.WardMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * Тотем-поглотитель (раздел 15, тир 2): раз в секунду забирает до 0.5 Скверны с площади 3×3 чанка в свой запас.
 * Полный тотем {@link WardMath#BURST_TICKS} тиков предупреждает частицами и звуком, затем лопается: всё накопленное
 * уходит в его чанк, сам тотем разрушается. Разрядить — положить на центральный пьедестал алтаря (рецепт с
 * {@code "discharge": true}). Снятый тотем уносит запас с собой (компонент {@code arcanum:absorbed}).
 */
public class AbsorberTotemBlockEntity extends BlockEntity {
    private float stored;
    private int fullTicks;
    private int clock;

    public AbsorberTotemBlockEntity(BlockPos pos, BlockState state) {
        super(Reg.ABSORBER_TOTEM_BE.get(), pos, state);
    }

    public float stored() {
        return stored;
    }

    public int fullTicks() {
        return fullTicks;
    }

    /** Сколько тиков осталось до разрыва, если тотем полон; иначе −1. */
    public int ticksToBurst() {
        return WardMath.full(stored) ? Math.max(0, WardMath.BURST_TICKS - fullTicks) : -1;
    }

    /** Для игровых тестов и команд. */
    public void setStored(float value, int fullTicks) {
        this.stored = (float) Math.max(0, Math.min(WardMath.TOTEM_CAPACITY, value));
        this.fullTicks = WardMath.full(this.stored) ? Math.max(0, fullTicks) : 0;
        changed();
    }

    // ---------- Тик ----------

    public static void serverTick(Level level, BlockPos pos, BlockState state, AbsorberTotemBlockEntity be) {
        if (!(level instanceof ServerLevel server)) return;
        if (WardMath.full(be.stored)) {
            be.fullTicks++;
            if (be.fullTicks % 40 == 0) server.sendParticles(ParticleTypes.LARGE_SMOKE,
                    pos.getX() + 0.5, pos.getY() + 1.1, pos.getZ() + 0.5, 4, 0.2, 0.1, 0.2, 0.01);
            if (be.fullTicks % 200 == 0) level.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 0.6f, 0.6f);
            if (be.fullTicks >= WardMath.BURST_TICKS) be.burst(server);
            else if (be.fullTicks % 20 == 0) be.setChanged();
            return;
        }
        if (++be.clock >= 20) {
            be.clock = 0;
            be.absorb(server, 1.0);
        }
    }

    /** Поглотить Скверну за {@code seconds} секунд; возвращает поглощённое. Публичный — для игровых тестов. */
    public double absorb(ServerLevel level, double seconds) {
        ChunkPos center = new ChunkPos(worldPosition);
        List<LevelChunk> chunks = new ArrayList<>();
        int r = WardMath.TOTEM_RADIUS;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                LevelChunk c = level.getChunkSource().getChunkNow(center.x + dx, center.z + dz);
                if (c != null) chunks.add(c);
            }
        }
        double[] corruption = new double[chunks.size()];
        for (int i = 0; i < chunks.size(); i++) corruption[i] = ChunkAura.get(level, chunks.get(i)).corruption();
        double[] take = WardMath.absorb(corruption, WardMath.perStep(seconds), WardMath.TOTEM_CAPACITY - stored);
        double total = 0;
        for (int i = 0; i < chunks.size(); i++) {
            if (take[i] <= 0) continue;
            ChunkAura a = ChunkAura.get(level, chunks.get(i));
            ChunkAura.set(chunks.get(i), a.withCorruption((float) (a.corruption() - take[i])));
            total += take[i];
        }
        if (total <= 0) return 0;
        boolean wasFull = WardMath.full(stored);
        stored = (float) Math.min(WardMath.TOTEM_CAPACITY, stored + total);
        level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), worldPosition.getX() + 0.5, worldPosition.getY() + 0.9, worldPosition.getZ() + 0.5,
                2, 0.25, 0.3, 0.25, 0);
        if (!wasFull && WardMath.full(stored)) {
            fullTicks = 0;
            tell(level, Component.translatable("message.arcanum.totem_full", WardMath.BURST_TICKS / 20 / 60));
            level.playSound(null, worldPosition, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 1f, 0.8f);
        }
        changed();
        return total;
    }

    /** Полный тотем лопнул: накопленное — в его чанк, сам тотем исчезает без дропа. */
    public void burst(ServerLevel level) {
        ChunkAura a = ChunkAura.get(level, worldPosition);
        ChunkAura.set(level, worldPosition, a.withCorruption(a.corruption() + stored));
        tell(level, Component.translatable("message.arcanum.totem_burst", String.format("%.0f", stored)));
        stored = 0;
        fullTicks = 0;
        BlockPos pos = worldPosition;
        level.removeBlock(pos, false);
        level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 2f, Level.ExplosionInteraction.NONE);
        level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, 40, 0.6, 0.6, 0.6, 0.1);
    }

    private void tell(ServerLevel level, Component message) {
        for (Player p : level.getEntitiesOfClass(Player.class, new AABB(worldPosition).inflate(24))) p.displayClientMessage(message, false);
    }

    /** Сохранить, обновить состояние «полон» и отправить клиенту (HUD Монокля). */
    private void changed() {
        setChanged();
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        boolean full = WardMath.full(stored);
        if (state.hasProperty(AbsorberTotemBlock.FULL) && state.getValue(AbsorberTotemBlock.FULL) != full) {
            level.setBlock(worldPosition, state.setValue(AbsorberTotemBlock.FULL, full), 3);
        } else {
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    // ---------- Предмет: запас переносится вместе с тотемом ----------

    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (stored > 0) components.set(Reg.ABSORBED.get(), stored);
    }

    @Override
    protected void applyImplicitComponents(DataComponentInput input) {
        super.applyImplicitComponents(input);
        Float v = input.get(Reg.ABSORBED.get());
        stored = v == null ? 0f : (float) Math.max(0, Math.min(WardMath.TOTEM_CAPACITY, v));
        fullTicks = 0;
    }

    @Override
    public void removeComponentsFromTag(CompoundTag tag) {
        tag.remove("stored");
    }

    // ---------- Сохранение и синхронизация ----------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("stored", stored);
        tag.putInt("full_ticks", fullTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        stored = (float) Math.max(0, Math.min(WardMath.TOTEM_CAPACITY, tag.getFloat("stored")));
        fullTicks = tag.getInt("full_ticks");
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
