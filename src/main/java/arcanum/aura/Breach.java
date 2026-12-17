package arcanum.aura;

import arcanum.ArcanumMod;
import arcanum.aura.logic.CorruptionMath;
import arcanum.aura.logic.CorruptionMath.Stage;
import arcanum.core.Config;
import arcanum.core.Reg;
import arcanum.mob.CorruptedMobs;
import arcanum.mob.Tumor;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * «Прорыв» (13.2: r &gt; 1.0): чанк становится биомом «Пустошь Скверны», в нём случаются «Пульс» (волна порченых
 * мобов и Опухоль) и «Рана» (Скверна соседних чанков ×1.5). Биом меняется от поверхности на 16 блоков вглубь и выше —
 * пещеры остаются своими; когда чанк очищен до стадии «Чисто», возвращается биом генератора мира.
 * Конфиг {@code corruption.biomeSpread} выключает смену биома и «Рану».
 */
public final class Breach {
    private Breach() {}

    public static final ResourceKey<Biome> WASTELAND = ResourceKey.create(Registries.BIOME, ArcanumMod.rl("blight_wasteland"));
    /** «Пульс»: в среднем раз в 10 минут. */
    public static final double PULSE_SECONDS = 600;
    /** «Рана»: в среднем раз в 5 минут. */
    public static final double WOUND_SECONDS = 300;
    /** «Рана»: во сколько раз растёт Скверна соседних чанков. */
    public static final float WOUND_FACTOR = 1.5f;
    /** Скверностекло (п. 4.108): в среднем раз в 2 минуты в чанке Прорыва прорастает друза. */
    public static final double BLIGHTGLASS_SECONDS = 120;
    /** Глубина Пустоши под поверхностью, блоков. */
    public static final int DEPTH = 16;

    /** Из тикера ауры для каждого чанка (в том числе чистого — чтобы вернуть биом). */
    public static void tickChunk(ServerLevel level, LevelChunk chunk, Stage stage, double cycles) {
        boolean biomes = Config.CORRUPTION_BIOME_SPREAD.get();
        if (stage == Stage.BREACH) {
            RandomSource rnd = level.random;
            if (biomes && !isWasteland(chunk)) convert(level, chunk);
            if (biomes && rnd.nextDouble() < CorruptionMath.chancePer(cycles, WOUND_SECONDS)) wound(level, chunk);
            if (rnd.nextDouble() < CorruptionMath.chancePer(cycles, PULSE_SECONDS)) pulse(level, chunk);
            if (rnd.nextDouble() < CorruptionMath.chancePer(cycles, BLIGHTGLASS_SECONDS)) growBlightglass(level, chunk);
        } else if (stage == Stage.CLEAN && isWasteland(chunk)) {
            restore(level, chunk);
        }
    }

    private static int surfaceQuartY(ChunkAccess chunk) {
        return chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) >> 2;
    }

    public static boolean isWasteland(ChunkAccess chunk) {
        var cp = chunk.getPos();
        return chunk.getNoiseBiome((cp.getMinBlockX() >> 2) + 2, surfaceQuartY(chunk), (cp.getMinBlockZ() >> 2) + 2).is(WASTELAND);
    }

    /** Сделать чанк Пустошью (от поверхности − 16 и выше); false — биома нет в мире (снят датапаком). */
    public static boolean convert(ServerLevel level, LevelChunk chunk) {
        var reg = level.registryAccess().registryOrThrow(Registries.BIOME);
        var holder = reg.getHolder(WASTELAND).orElse(null);
        if (holder == null) return false;
        int fromQuart = (chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) - DEPTH) >> 2;
        chunk.fillBiomesFromNoise((x, y, z, sampler) -> y >= fromQuart ? holder : chunk.getNoiseBiome(x, y, z),
                level.getChunkSource().randomState().sampler());
        finish(level, chunk);
        var cp = chunk.getPos();
        level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), cp.getMiddleBlockX(), chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8) + 1,
                cp.getMiddleBlockZ(), 60, 6, 2, 6, 0.05);
        return true;
    }

    /**
     * Друза скверностекла на поверхности чанка: до 8 случайных столбцов, нужен воздух над прочной верхней гранью.
     * Друзы остаются и после очистки чанка — добыча за риск. Возвращает позицию или null.
     */
    public static BlockPos growBlightglass(ServerLevel level, LevelChunk chunk) {
        RandomSource rnd = level.random;
        var cp = chunk.getPos();
        for (int i = 0; i < 8; i++) {
            int lx = rnd.nextInt(16), lz = rnd.nextInt(16);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz) + 1;
            BlockPos pos = new BlockPos(cp.getMinBlockX() + lx, y, cp.getMinBlockZ() + lz);
            BlockPos below = pos.below();
            if (!level.getBlockState(pos).isAir()
                    || !level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)) continue;
            level.setBlock(pos, arcanum.core.Reg.BLIGHTGLASS_CLUSTER.get().defaultBlockState(), 3);
            return pos;
        }
        return null;
    }

    /** Вернуть биом генератора там, где сейчас Пустошь. */
    public static void restore(ServerLevel level, LevelChunk chunk) {
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        chunk.fillBiomesFromNoise((x, y, z, sampler) -> {
            Holder<Biome> now = chunk.getNoiseBiome(x, y, z);
            return now.is(WASTELAND) ? source.getNoiseBiome(x, y, z, sampler) : now;
        }, level.getChunkSource().randomState().sampler());
        finish(level, chunk);
    }

    private static void finish(ServerLevel level, LevelChunk chunk) {
        chunk.setUnsaved(true);
        level.getChunkSource().chunkMap.resendBiomesForChunks(List.of(chunk));
    }

    /** «Рана»: Скверна четырёх соседних загруженных чанков ×1.5 (чанки с Оберегом чистоты не принимают). */
    public static int wound(ServerLevel level, LevelChunk chunk) {
        var cp = chunk.getPos();
        int hit = 0;
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : dirs) {
            LevelChunk n = level.getChunkSource().getChunkNow(cp.x + d[0], cp.z + d[1]);
            if (n == null || arcanum.ward.Wards.isWarded(n)) continue;
            ChunkAura a = ChunkAura.get(level, n);
            if (a.corruption() <= 0f) continue;
            ChunkAura.set(n, a.withCorruption(a.corruption() * WOUND_FACTOR));
            hit++;
        }
        if (hit > 0) {
            BlockPos center = new BlockPos(cp.getMiddleBlockX(), chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8), cp.getMiddleBlockZ());
            level.playSound(null, center, arcanum.core.Reg.sfx("corruption.breach"), SoundSource.AMBIENT, 1.2f, 0.5f);
            tell(level, center, Component.translatable("message.arcanum.breach_wound").withStyle(ChatFormatting.DARK_PURPLE));
        }
        return hit;
    }

    /**
     * «Пульс»: 2–3 ползучие слизи и Опухоль (если в чанке её ещё нет) на поверхности чанка. Уважает doMobSpawning,
     * мирную сложность и {@code corruption.mobs}. Возвращает число появившихся мобов.
     */
    public static int pulse(ServerLevel level, LevelChunk chunk) {
        if (!CorruptedMobs.canSpawn(level)) return 0;
        RandomSource rnd = level.random;
        var cp = chunk.getPos();
        AABB box = new AABB(cp.getMinBlockX(), level.getMinBuildHeight(), cp.getMinBlockZ(), cp.getMaxBlockX() + 1, level.getMaxBuildHeight(), cp.getMaxBlockZ() + 1);
        int spawned = 0;
        if (level.getEntitiesOfClass(Tumor.class, box).isEmpty() && at(level, chunk, rnd, Reg.TUMOR.get(), 0)) spawned++;
        int slimes = 2 + rnd.nextInt(2);
        for (int i = 0; i < slimes; i++) if (at(level, chunk, rnd, Reg.CREEPING_SLIME.get(), 1 + rnd.nextInt(2))) spawned++;
        if (spawned > 0) {
            BlockPos center = new BlockPos(cp.getMiddleBlockX(), chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8), cp.getMiddleBlockZ());
            level.playSound(null, center, Reg.TUMOR_PULSE.get(), SoundSource.HOSTILE, 3f, 0.7f);
            tell(level, center, Component.translatable("message.arcanum.breach_pulse").withStyle(ChatFormatting.DARK_PURPLE));
        }
        return spawned;
    }

    private static boolean at(ServerLevel level, LevelChunk chunk, RandomSource rnd, net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob> type, int size) {
        for (int attempt = 0; attempt < 6; attempt++) {
            int lx = rnd.nextInt(16), lz = rnd.nextInt(16);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz) + 1;
            var cp = chunk.getPos();
            if (CorruptedMobs.spawn(level, type, new Vec3(cp.getMinBlockX() + lx + 0.5, y, cp.getMinBlockZ() + lz + 0.5), size) != null) return true;
        }
        return false;
    }

    private static void tell(ServerLevel level, BlockPos center, Component message) {
        for (ServerPlayer p : level.players()) {
            if (p.blockPosition().distSqr(center) < 48 * 48) p.displayClientMessage(message, true);
        }
    }
}
