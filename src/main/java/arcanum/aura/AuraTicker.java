package arcanum.aura;

import arcanum.ArcanumMod;
import arcanum.aura.logic.AuraMath;
import arcanum.aura.logic.CorruptionMath;
import arcanum.core.Config;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * Тик ауры (разделы 7.2 и 25.1 плана, правка п. 2.8 v1.1).
 * <ul>
 *   <li>Список загруженных чанков ведётся по ChunkEvent.Load/Unload.</li>
 *   <li>Каждый тик обрабатывается 1/40 списка по кругу, так что чанк обновляется раз в 2 сек без пиков;
 *       жёсткий бюджет по времени из конфига, остаток переносится на следующий тик.</li>
 *   <li>Чанк восстанавливает эфир за прошедшее с прошлой обработки время (в циклах по 40 тиков) —
 *       поэтому выгруженный чанк при загрузке «догоняет» время одной формулой.</li>
 *   <li>Диффузия — обмен по ребрам: ребро с восточным и южным соседом обрабатывает чанк с меньшими
 *       координатами, A += Δ, B −= Δ. Сумма эфира при диффузии сохраняется точно.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ArcanumMod.ID)
public final class AuraTicker {
    private AuraTicker() {}

    /** Изменения меньше этого не помечают чанк для сохранения. */
    private static final float SAVE_EPSILON = 0.01f;

    private static final class LevelState {
        final LongArrayList order = new LongArrayList();
        final LongOpenHashSet loaded = new LongOpenHashSet();
        int cursor;
    }

    private static final Map<ResourceKey<Level>, LevelState> STATES = new HashMap<>();

    private static LevelState state(ServerLevel level) {
        return STATES.computeIfAbsent(level.dimension(), k -> new LevelState());
    }

    @SubscribeEvent
    static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk) {
            LevelState s = state(level);
            long key = chunk.getPos().toLong();
            if (s.loaded.add(key)) s.order.add(key);
        }
    }

    @SubscribeEvent
    static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            // Из order запись уберётся лениво, когда до неё дойдёт очередь.
            state(level).loaded.remove(event.getChunk().getPos().toLong());
        }
    }

    @SubscribeEvent
    static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) STATES.remove(level.dimension());
    }

    @SubscribeEvent
    static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) tick(level);
    }

    /** Один тик: порция чанков по кругу в пределах бюджета. */
    public static void tick(ServerLevel level) {
        LevelState s = STATES.get(level.dimension());
        if (s == null || s.order.isEmpty()) return;
        long deadline = System.nanoTime() + (long) (Config.AURA_TICK_BUDGET_MS.get() * 1_000_000);
        int quota = (s.order.size() + AuraMath.CYCLE_TICKS - 1) / AuraMath.CYCLE_TICKS;
        long now = level.getGameTime();
        while (quota > 0 && !s.order.isEmpty()) {
            if (s.cursor >= s.order.size()) s.cursor = 0;
            long key = s.order.getLong(s.cursor);
            if (!s.loaded.contains(key)) {
                // Выгруженный чанк: убираем перестановкой с последним, курсор не двигаем.
                s.order.set(s.cursor, s.order.getLong(s.order.size() - 1));
                s.order.removeLong(s.order.size() - 1);
                continue;
            }
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
            if (chunk != null) update(level, chunk, now);
            s.cursor++;
            quota--;
            if (System.nanoTime() > deadline) break;
        }
    }

    /** Обработка одного чанка: регенерация за прошедшее время, обмен с восточным и южным соседом, перелив. */
    public static void update(ServerLevel level, LevelChunk chunk, long now) {
        ChunkAura aura = ChunkAura.get(level, chunk);
        double cycles = aura.lastTick() < 0 ? 1.0 : Math.max(0, now - aura.lastTick()) / (double) AuraMath.CYCLE_TICKS;
        if (cycles <= 0) return;
        float before = aura.ether();
        double cap = aura.capacity();
        double ether = AuraMath.regen(aura.ether(), cap, aura.corruption(),
                Config.AURA_REGEN_MULTIPLIER.get() * arcanum.underside.Underside.regenFactor(level) * arcanum.event.WorldEvents.regenFactor(level), cycles);

        ChunkPos pos = chunk.getPos();
        ether = exchangeWith(level, pos.x + 1, pos.z, ether, cycles);
        ether = exchangeWith(level, pos.x, pos.z + 1, ether, cycles);
        // Скверна течёт по тем же ребрам, медленнее и только из сильно загрязнённых чанков (13.3).
        double corruption = aura.corruption();
        corruption = spreadCorruption(level, chunk, pos.x + 1, pos.z, corruption, cap, cycles);
        corruption = spreadCorruption(level, chunk, pos.x, pos.z + 1, corruption, cap, cycles);

        double[] over = AuraMath.overflow(ether, cap, cycles);
        ChunkAura next = aura.withState((float) over[0], (float) (corruption + over[1]), now);
        boolean dirty = Math.abs(next.ether() - before) > SAVE_EPSILON || over[1] > 0
                || Math.abs(next.corruption() - aura.corruption()) > SAVE_EPSILON;
        chunk.setData(arcanum.core.Reg.CHUNK_AURA.get(), next);
        if (dirty) chunk.setUnsaved(true);
        Corruption.tickChunk(level, chunk, next, cycles);
    }

    /** Обмен Скверной по ребру с загруженным соседом; возвращает новую Скверну текущего чанка. */
    private static double spreadCorruption(ServerLevel level, LevelChunk self, int x, int z, double corruption, double capacity, double cycles) {
        LevelChunk neighbor = level.getChunkSource().getChunkNow(x, z);
        if (neighbor == null) return corruption;
        ChunkAura other = ChunkAura.get(level, neighbor);
        double delta = CorruptionMath.spread(corruption, capacity, other.corruption(), other.capacity(), cycles);
        if (Math.abs(delta) < 1e-6) return corruption;
        // Оберег чистоты (раздел 15): в чанк с оберегом Скверна не приходит, из него — уходит как обычно.
        delta = arcanum.ward.logic.WardMath.warded(delta, delta > 0 && arcanum.ward.Wards.isWarded(self),
                delta < 0 && arcanum.ward.Wards.isWarded(neighbor));
        if (Math.abs(delta) < 1e-6) return corruption;
        neighbor.setData(arcanum.core.Reg.CHUNK_AURA.get(), other.withState(other.ether(), (float) (other.corruption() - delta), other.lastTick()));
        if (Math.abs(delta) > SAVE_EPSILON) neighbor.setUnsaved(true);
        return corruption + delta;
    }

    /** Обмен по ребру с загруженным соседом; возвращает новый эфир текущего чанка. */
    private static double exchangeWith(ServerLevel level, int x, int z, double ether, double cycles) {
        LevelChunk neighbor = level.getChunkSource().getChunkNow(x, z);
        if (neighbor == null) return ether;
        ChunkAura other = ChunkAura.get(level, neighbor);
        double delta = AuraMath.exchange(ether, other.ether(), cycles);
        if (Math.abs(delta) < 1e-6) return ether;
        // Сосед получает ровно столько, сколько отдал текущий: lastTick соседа не трогаем — его регенерация своя.
        ChunkAura updated = other.withState((float) (other.ether() - delta), other.corruption(), other.lastTick());
        neighbor.setData(arcanum.core.Reg.CHUNK_AURA.get(), updated);
        if (Math.abs(delta) > SAVE_EPSILON) neighbor.setUnsaved(true);
        return ether + delta;
    }

    /** Для отладки и тестов: сколько чанков сейчас в очереди измерения. */
    public static int tracked(ServerLevel level) {
        LevelState s = STATES.get(level.dimension());
        return s == null ? 0 : s.loaded.size();
    }
}
