package arcanum.ward;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;

import javax.annotation.Nullable;

/**
 * Есть ли в чанке Оберег чистоты (раздел 15). Оберег — блок-сущность, поэтому проверка проходит по списку
 * блок-сущностей чанка, а не по блокам: это дёшево и всегда совпадает с миром (сломали оберег — сущность
 * исчезла из чанка сама). Вызывается только когда Скверна действительно течёт в чанк.
 */
public final class Wards {
    private Wards() {}

    public static boolean isWarded(@Nullable ChunkAccess chunk) {
        if (!(chunk instanceof LevelChunk lc)) return false;
        for (BlockEntity be : lc.getBlockEntities().values()) {
            if (be instanceof PurityWardBlockEntity && !be.isRemoved()) return true;
        }
        return false;
    }

    public static boolean isWarded(Level level, BlockPos pos) {
        return level.isLoaded(pos) && isWarded(level.getChunkAt(pos));
    }
}
