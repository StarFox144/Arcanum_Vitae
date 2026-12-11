package arcanum.underside;

import arcanum.core.Config;
import arcanum.underside.logic.LabyrinthMath;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

/**
 * Какие лабиринты уже заняты Ключами и когда пройдены (18.2). Ключ — чанк начала лабиринта; значение — время
 * прохождения в мс (0 — ещё не пройден). Хранится в данных Верхнего мира: так он есть, даже когда Изнанка не загружена.
 */
public final class LabyrinthData extends SavedData {
    private static final String NAME = "arcanum_labyrinths";
    private static final Factory<LabyrinthData> FACTORY = new Factory<>(LabyrinthData::new, LabyrinthData::load, null);

    private final Map<Long, Long> passedAt = new HashMap<>();

    public static LabyrinthData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    public static long resetMs() {
        return Config.LABYRINTH_RESET_MINUTES.get() * 60_000L;
    }

    public boolean claimed(long start) {
        return passedAt.containsKey(start);
    }

    public void claim(long start) {
        if (passedAt.putIfAbsent(start, 0L) == null) setDirty();
    }

    /** Отметить прохождение (первое — остальные не сдвигают час). */
    public void pass(long start, long nowMs) {
        Long was = passedAt.get(start);
        if (was == null || was == 0L) {
            passedAt.put(start, nowMs);
            setDirty();
        }
    }

    public long passedAt(long start) {
        return passedAt.getOrDefault(start, 0L);
    }

    public boolean closed(long start, long nowMs) {
        return LabyrinthMath.closed(passedAt(start), nowMs, resetMs());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        passedAt.forEach((start, at) -> {
            CompoundTag e = new CompoundTag();
            e.putLong("Start", start);
            e.putLong("PassedAt", at);
            list.add(e);
        });
        tag.put("Labyrinths", list);
        return tag;
    }

    private static LabyrinthData load(CompoundTag tag, HolderLookup.Provider registries) {
        LabyrinthData data = new LabyrinthData();
        for (Tag t : tag.getList("Labyrinths", Tag.TAG_COMPOUND)) {
            CompoundTag e = (CompoundTag) t;
            data.passedAt.put(e.getLong("Start"), e.getLong("PassedAt"));
        }
        return data;
    }
}
