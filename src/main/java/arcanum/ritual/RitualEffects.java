package arcanum.ritual;

import arcanum.ArcanumMod;
import arcanum.aura.Breach;
import arcanum.aura.ChunkAura;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Ритуалы-действия алтаря (поле {@code "effect"} рецепта): вместо предмета они меняют мир. Сейчас один —
 * Ритуал Очищения (раздел 15, тир 3).
 */
public final class RitualEffects {
    private RitualEffects() {}

    public static final ResourceLocation PURIFICATION = ArcanumMod.rl("purification");
    /** Великий ритуал (19.4): призывает Ткача Миров — только в Сердце Изнанки. */
    public static final ResourceLocation GREAT_RITUAL = ArcanumMod.rl("great_ritual");
    /** Очищение оставляет 30 % Скверны (−70 %, раздел 15). */
    public static final float PURIFY_KEEP = 0.3f;
    /** Радиус в чанках: 1 — площадь 3×3. */
    public static final int PURIFY_RADIUS = 1;

    public static boolean known(ResourceLocation effect) {
        return PURIFICATION.equals(effect) || GREAT_RITUAL.equals(effect);
    }

    public static String translationKey(ResourceLocation effect) {
        return "ritual_effect." + effect.getNamespace() + "." + effect.getPath();
    }

    /** Применить действие ритуала у центра алтаря; возвращает сообщение для игроков рядом. */
    public static Component apply(ResourceLocation effect, ServerLevel level, BlockPos center) {
        if (PURIFICATION.equals(effect)) {
            int chunks = purify(level, center);
            return Component.translatable("message.arcanum.ritual.purified", chunks);
        }
        if (GREAT_RITUAL.equals(effect)) {
            if (refuse(level, center) != null) return refuse(level, center);
            var weaver = arcanum.underside.WorldHeart.summonWeaver(level, center.below());
            if (weaver != null) weaver.arise(); // п. 4.118: сплетается из нити, упавшей с неба
            return Component.translatable("message.arcanum.ritual.weaver_summoned");
        }
        return Component.literal(effect.toString());
    }

    /**
     * Почему ритуал-действие нельзя начать здесь (null — можно): Великий ритуал — только на алтаре Сердца Изнанки
     * и пока там нет живого Ткача.
     */
    @javax.annotation.Nullable
    public static Component refuse(ResourceLocation effect, net.minecraft.world.level.Level level, BlockPos center) {
        if (!GREAT_RITUAL.equals(effect)) return null;
        return level instanceof ServerLevel server ? refuse(server, center) : null;
    }

    @javax.annotation.Nullable
    public static Component refuse(ServerLevel level, BlockPos center) {
        if (!arcanum.underside.WorldHeart.inside(level, center)) return Component.translatable("message.arcanum.ritual.great_outside");
        if (arcanum.underside.WorldHeart.weaver(level, arcanum.underside.WorldHeart.CENTER) != null) return Component.translatable("message.arcanum.ritual.great_busy");
        return null;
    }

    /**
     * Ритуал Очищения: в чанках 3×3 вокруг алтаря Скверна −70 %, Пустошь Скверны возвращает свой биом сразу.
     * Возвращает число очищенных загруженных чанков.
     */
    public static int purify(ServerLevel level, BlockPos center) {
        ChunkPos cp = new ChunkPos(center);
        int n = 0;
        for (int dx = -PURIFY_RADIUS; dx <= PURIFY_RADIUS; dx++) {
            for (int dz = -PURIFY_RADIUS; dz <= PURIFY_RADIUS; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz);
                if (chunk == null) continue;
                ChunkAura a = ChunkAura.get(level, chunk);
                ChunkAura.set(chunk, a.withCorruption(a.corruption() * PURIFY_KEEP));
                if (Breach.isWasteland(chunk)) Breach.restore(level, chunk);
                n++;
            }
        }
        level.sendParticles(arcanum.core.Reg.ESSENCE_PARTICLE.get(), center.getX() + 0.5, center.getY() + 1.5, center.getZ() + 0.5, 120, 6, 2, 6, 0.05);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, center.getX() + 0.5, center.getY() + 1, center.getZ() + 0.5, 60, 10, 1, 10, 0);
        level.playSound(null, center, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.5f, 1.2f);
        return n;
    }
}
