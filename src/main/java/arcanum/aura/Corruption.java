package arcanum.aura;

import arcanum.aura.logic.CorruptionMath;
import arcanum.aura.logic.CorruptionMath.Stage;
import arcanum.core.Config;
import arcanum.core.Reg;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * Скверна в мире (раздел 13): порченые блоки, их случайный тик, последствия стадий чанка.
 * Числа — {@link CorruptionMath}. Порча блоков отключается конфигом corruption.blockSpread.
 */
public final class Corruption {
    private Corruption() {}

    // ---------- Порченые варианты блоков ----------

    /** Порченый вариант блока или null, если блок не портится. Ось бревна сохраняется. */
    @Nullable
    public static BlockState corruptedOf(BlockState s) {
        if (s.is(Blocks.GRASS_BLOCK)) return Reg.CORRUPTED_GRASS.get().defaultBlockState();
        if (s.is(BlockTags.LEAVES)) return Reg.CORRUPTED_LEAVES.get().defaultBlockState();
        if (s.is(BlockTags.LOGS_THAT_BURN)) {
            BlockState log = Reg.CORRUPTED_LOG.get().defaultBlockState();
            return s.hasProperty(RotatedPillarBlock.AXIS) ? log.setValue(RotatedPillarBlock.AXIS, s.getValue(RotatedPillarBlock.AXIS)) : log;
        }
        return null;
    }

    /**
     * Очищенный вариант порченого блока или null. Порода дерева не запоминается — бревно и листва
     * возвращаются дубовыми (листва — постоянной, чтобы не осыпалась).
     */
    @Nullable
    public static BlockState cleansedOf(BlockState s) {
        if (s.is(Reg.CORRUPTED_GRASS.get())) return Blocks.GRASS_BLOCK.defaultBlockState();
        if (s.is(Reg.CORRUPTED_LEAVES.get())) return Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        if (s.is(Reg.CORRUPTED_LOG.get())) {
            return Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, s.getValue(RotatedPillarBlock.AXIS));
        }
        return null;
    }

    public static boolean corrupt(Level level, BlockPos pos) {
        BlockState target = corruptedOf(level.getBlockState(pos));
        if (target == null) return false;
        level.setBlock(pos, target, 3);
        return true;
    }

    public static boolean cleanse(Level level, BlockPos pos) {
        BlockState target = cleansedOf(level.getBlockState(pos));
        if (target == null) return false;
        level.setBlock(pos, target, 3);
        return true;
    }

    // ---------- Случайный тик порченого блока (13.3, п. 2.9) ----------

    /** Сколько порченые блоки уже добавили в чанк в текущую секунду: ключ — измерение + чанк. */
    private static final Map<String, double[]> GENERATED = new HashMap<>();

    /** Вызывается из randomTick порченых блоков: выделяет Скверну и при стадии «Порча» заражает соседа. */
    public static void onCorruptedRandomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        long second = level.getGameTime() / 20;
        String key = level.dimension().location() + "@" + ChunkPos.asLong(pos);
        double[] slot = GENERATED.computeIfAbsent(key, k -> new double[]{-1, 0});
        if (slot[0] != second) {
            slot[0] = second;
            slot[1] = 0;
        }
        double add = CorruptionMath.capped(CorruptionMath.BLOCK_PER_RANDOM_TICK, slot[1]);
        if (add > 0) slot[1] += ChunkAura.addCorruption(level, pos, (float) add);
        if (GENERATED.size() > 4096) GENERATED.clear(); // ключи прошлых секунд не нужны

        if (!Config.CORRUPTION_BLOCK_SPREAD.get()) return;
        ChunkAura aura = ChunkAura.get(level, pos);
        if (!CorruptionMath.stage(aura.corruption(), aura.capacity()).atLeast(Stage.ROT)) return;
        if (random.nextDouble() >= CorruptionMath.BLOCK_SPREAD_CHANCE) return;
        BlockPos n = pos.offset(random.nextInt(3) - 1, random.nextInt(3) - 1, random.nextInt(3) - 1);
        if (n.equals(pos) || !level.isLoaded(n)) return;
        // Через границу в чанк с Оберегом чистоты порча не переходит (раздел 15).
        if (ChunkPos.asLong(n) != ChunkPos.asLong(pos) && arcanum.ward.Wards.isWarded(level, n)) return;
        BlockState target = corruptedOf(level.getBlockState(n));
        if (target != null && target.is(state.getBlock())) level.setBlock(n, target, 3);
    }

    /** Цветок Чистоты: случайный тик убирает Скверну так, чтобы в среднем выходило 0.02 в секунду (раздел 15). */
    public static void onPurityFlowerTick(ServerLevel level, BlockPos pos) {
        ChunkAura aura = ChunkAura.get(level, pos);
        if (aura.corruption() <= 0f) return;
        float left = Math.max(0f, aura.corruption() - (float) CorruptionMath.flowerPerRandomTick());
        ChunkAura.set(level, pos, aura.withCorruption(left));
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 3, 0.2, 0.2, 0.2, 0);
    }

    // ---------- Последствия стадий чанка (13.2), из тикера ауры ----------

    /** Обработка чанка тикером: частицы, порча травы и листвы, увядание растений. */
    public static void tickChunk(ServerLevel level, LevelChunk chunk, ChunkAura aura, double cycles) {
        Stage stage = CorruptionMath.stage(aura.corruption(), aura.capacity());
        Breach.tickChunk(level, chunk, stage, cycles); // «Прорыв» и возврат биома очищенному чанку
        if (stage == Stage.CLEAN) return;
        arcanum.mob.CorruptedMobs.tickChunk(level, chunk, stage, cycles);
        RandomSource rnd = level.random;
        int particles = stage.ordinal();
        for (int i = 0; i < particles; i++) {
            BlockPos p = surface(chunk, rnd, Heightmap.Types.MOTION_BLOCKING);
            level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), p.getX() + rnd.nextDouble(), p.getY() + 0.2, p.getZ() + rnd.nextDouble(), 1, 0, 0.1, 0, 0);
        }
        if (stage.atLeast(Stage.POLLUTED) && Config.CORRUPTION_BLOCK_SPREAD.get()
                && rnd.nextDouble() < CorruptionMath.chancePer(cycles, CorruptionMath.POLLUTE_SECONDS)) {
            pollute(level, chunk, rnd);
        }
        if (stage.atLeast(Stage.ROT) && rnd.nextDouble() < CorruptionMath.chancePer(cycles, CorruptionMath.WITHER_SECONDS)) {
            wither(level, chunk, rnd);
        }
    }

    /** «Загрязнение»: верхний травяной блок или листва случайного столбца становится порченым. */
    public static boolean pollute(ServerLevel level, LevelChunk chunk, RandomSource rnd) {
        for (int attempt = 0; attempt < 6; attempt++) {
            boolean leaves = rnd.nextBoolean();
            BlockPos top = surface(chunk, rnd, leaves ? Heightmap.Types.MOTION_BLOCKING : Heightmap.Types.MOTION_BLOCKING_NO_LEAVES).below();
            BlockState s = level.getBlockState(top);
            if (!s.is(Blocks.GRASS_BLOCK) && !s.is(BlockTags.LEAVES)) continue;
            if (corrupt(level, top)) {
                level.sendParticles(arcanum.core.Reg.CORRUPTION_PARTICLE.get(), top.getX() + 0.5, top.getY() + 1.1, top.getZ() + 0.5, 6, 0.3, 0.1, 0.3, 0);
                return true;
            }
        }
        return false;
    }

    /** «Порча»: цветок или трава на поверхности увядает — сухой куст на земле, иначе просто исчезает. */
    public static boolean wither(ServerLevel level, LevelChunk chunk, RandomSource rnd) {
        for (int attempt = 0; attempt < 6; attempt++) {
            BlockPos p = surface(chunk, rnd, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES);
            BlockState s = level.getBlockState(p);
            boolean plant = s.is(BlockTags.SMALL_FLOWERS) || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN);
            if (!plant) continue;
            BlockState replacement = level.getBlockState(p.below()).is(BlockTags.DIRT) ? Blocks.DEAD_BUSH.defaultBlockState() : Blocks.AIR.defaultBlockState();
            level.setBlock(p, replacement, 3);
            level.playSound(null, p, arcanum.core.Reg.sfx("corruption.spread"), SoundSource.BLOCKS, 0.4f, 0.6f);
            return true;
        }
        return false;
    }

    /** Случайная точка поверхности чанка: блок, над которым стоит указанная карта высот. */
    private static BlockPos surface(LevelChunk chunk, RandomSource rnd, Heightmap.Types type) {
        int lx = rnd.nextInt(16), lz = rnd.nextInt(16);
        int y = chunk.getHeight(type, lx, lz) + 1;
        return new BlockPos(chunk.getPos().getMinBlockX() + lx, y, chunk.getPos().getMinBlockZ() + lz);
    }
}
