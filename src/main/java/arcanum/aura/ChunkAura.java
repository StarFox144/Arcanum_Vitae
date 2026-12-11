package arcanum.aura;

import arcanum.aura.logic.AuraMath;
import arcanum.core.Config;
import arcanum.core.Reg;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Аура чанка (раздел 7.1 плана).
 *
 * @param ether      текущий эфир, 0 … 2 × capacity
 * @param base       естественная база: биом × шум ±30 %, 50…500 (× множитель конфига)
 * @param corruption Скверна
 * @param boost      бонус узла к базе: +0.5 у Обычного, +1.0 у Яркого, +0.2 у Тусклого
 * @param lastTick   игровое время последней обработки тикером; −1 — ещё не обрабатывался
 * @param version    0 — база ещё не рассчитана (новый чанк или сохранение версии 0.1, где у всех было 150)
 */
public record ChunkAura(float ether, float base, float corruption, float boost, long lastTick, int version) {
    public static final int VERSION = 1;
    public static final ChunkAura DEFAULT = new ChunkAura(150f, 150f, 0f, 0f, -1L, 0);

    public static final Codec<ChunkAura> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.FLOAT.fieldOf("ether").forGetter(ChunkAura::ether),
            Codec.FLOAT.fieldOf("base").forGetter(ChunkAura::base),
            Codec.FLOAT.fieldOf("corruption").forGetter(ChunkAura::corruption),
            Codec.FLOAT.optionalFieldOf("boost", 0f).forGetter(ChunkAura::boost),
            Codec.LONG.optionalFieldOf("last_tick", -1L).forGetter(ChunkAura::lastTick),
            Codec.INT.optionalFieldOf("v", 0).forGetter(ChunkAura::version)
    ).apply(i, ChunkAura::new));

    /** Эффективная база с учётом узла: к ней стремится эфир. */
    public float capacity() {
        return base * (1f + boost);
    }

    public ChunkAura withCorruption(float value) {
        return new ChunkAura(ether, base, Math.max(0f, value), boost, lastTick, version);
    }

    public ChunkAura withEther(float value) {
        return new ChunkAura(Math.max(0f, Math.min(value, (float) AuraMath.CAP * capacity())), base, corruption, boost, lastTick, version);
    }

    public ChunkAura withBoost(float value) {
        return new ChunkAura(ether, base, corruption, Math.max(0f, value), lastTick, version);
    }

    ChunkAura withState(float ether, float corruption, long tick) {
        return new ChunkAura(Math.max(0f, ether), base, Math.max(0f, corruption), boost, tick, version);
    }

    // ---------- Доступ ----------

    /** На сервере аура всегда возвращается инициализированной (база рассчитана по биому). */
    public static ChunkAura get(Level level, BlockPos pos) {
        LevelChunk chunk = level.getChunkAt(pos);
        return level instanceof ServerLevel server ? get(server, chunk) : chunk.getData(Reg.CHUNK_AURA.get());
    }

    public static ChunkAura get(ServerLevel level, LevelChunk chunk) {
        ChunkAura aura = chunk.getData(Reg.CHUNK_AURA.get());
        if (aura.version() >= VERSION) return aura;
        aura = initialize(level, chunk, aura);
        chunk.setData(Reg.CHUNK_AURA.get(), aura);
        chunk.setUnsaved(true);
        return aura;
    }

    public static void set(Level level, BlockPos pos, ChunkAura aura) {
        set(level.getChunkAt(pos), aura);
    }

    public static void set(LevelChunk chunk, ChunkAura aura) {
        chunk.setData(Reg.CHUNK_AURA.get(), aura);
        chunk.setUnsaved(true);
    }

    /**
     * База по биому в центре чанка на высоте поверхности и шуму от сида мира. Эфир — полный:
     * так ведут себя и новые чанки, и чанки из сохранений 0.1 (у них эфир был равен базе 150).
     * Скверна и бонус узла сохраняются.
     */
    private static ChunkAura initialize(ServerLevel level, LevelChunk chunk, ChunkAura old) {
        var cp = chunk.getPos();
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
        var biome = level.getBiome(new BlockPos(cp.getMiddleBlockX(), Math.max(level.getMinBuildHeight(), y), cp.getMiddleBlockZ()));
        float base = naturalBase(level.getSeed(), biome, cp.x, cp.z);
        float capacity = base * (1f + old.boost());
        return new ChunkAura(capacity, base, old.corruption(), old.boost(), level.getGameTime(), VERSION);
    }

    /**
     * Естественная база чанка: биом × шум от сида мира × множитель конфига. Одна формула и для ауры в игре,
     * и для генерации мира (фильтр {@code arcanum:aura_base}), поэтому их результаты совпадают.
     */
    public static float naturalBase(long seed, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome, int chunkX, int chunkZ) {
        double noise = AuraMath.noise(seed, chunkX, chunkZ);
        return (float) AuraMath.base(AuraBiomes.INSTANCE.baseFor(biome), noise, Config.AURA_BASE_MULTIPLIER.get());
    }

    /** Добавляет Скверну в чанк с учётом множителя из конфига. Возвращает фактически добавленное. */
    public static float addCorruption(Level level, BlockPos pos, float amount) {
        float real = (float) (amount * Config.CORRUPTION_MULTIPLIER.get() * arcanum.underside.Underside.corruptionFactor(level));
        if (real <= 0f || level.isClientSide) return 0f;
        ChunkAura aura = get(level, pos);
        set(level, pos, aura.withCorruption(aura.corruption() + real));
        return real;
    }

    /**
     * Забирает до want эфира из чанка (раздел 22.5) — для стойки посохов и устройств следующих этапов.
     * Возвращает, сколько удалось взять.
     */
    public static float drain(Level level, BlockPos pos, float want) {
        if (level.isClientSide || want <= 0f) return 0f;
        ChunkAura aura = get(level, pos);
        float got = Math.min(want, aura.ether());
        if (got > 0f) set(level, pos, aura.withEther(aura.ether() - got));
        return got;
    }
}
