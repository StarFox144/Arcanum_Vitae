package arcanum.boss;

import net.minecraft.core.BlockPos;

import javax.annotation.Nullable;

/** Босс арены лабиринта (19.2–19.3): помнит Сердце лабиринта, которое его разбудило (null — призван командой). */
public interface ArenaBoss {
    @Nullable
    BlockPos heart();

    /** Центр арены (у призванного командой — место призыва). */
    BlockPos home();

    void setArena(BlockPos home, @Nullable BlockPos heart);
}
