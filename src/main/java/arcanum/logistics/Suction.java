package arcanum.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.util.Map;

/**
 * Блок сети эссенций с тягой (12.3): трубки, насосы, банки, Матрица алтаря. Карта — «эссенция → сила», ключ
 * {@link arcanum.logistics.logic.SuctionMath#ANY} — любая. Хранилище без тяги (дистиллятор, чужие моды) — источник с тягой 0.
 */
public interface Suction {
    /** Тяга со стороны {@code side} этого блока (той, где стоит спрашивающий сосед). */
    Map<String, Integer> suction(Direction side);

    /** Спящую трубку или насос будят, когда у соседа изменились тяга или содержимое. */
    default void wake() {}

    /** Разбудить трубки и насосы вокруг блока: у него изменились тяга или содержимое. */
    static void wakeAround(Level level, BlockPos pos) {
        if (level == null || level.isClientSide) return;
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (level.isLoaded(n) && level.getBlockEntity(n) instanceof Suction s) s.wake();
        }
    }
}
