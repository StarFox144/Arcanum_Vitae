package arcanum.golem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Печати-метки по каналам (16.6): «список печатей канала хранится в SavedData уровня — не нужно сканировать мир».
 * Канал — это хозяин печати и цвет: големы одного игрока не трогают печати другого.
 */
public final class SealIndex extends SavedData {
    /** Хозяин печатей, поставленных не игроком (раздатчиком, командой). */
    public static final UUID NOBODY = new UUID(0L, 0L);
    private static final String NAME = "arcanum_seals";
    private static final Factory<SealIndex> FACTORY = new Factory<>(SealIndex::new, SealIndex::load, null);

    private final Map<String, EnumMap<SealKind, Set<BlockPos>>> seals = new HashMap<>();

    public static SealIndex get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    private static String key(@Nullable UUID owner, int color) {
        return (owner == null ? NOBODY : owner) + "/" + color;
    }

    public void add(@Nullable UUID owner, int color, SealKind kind, BlockPos pos) {
        if (seals.computeIfAbsent(key(owner, color), k -> new EnumMap<>(SealKind.class))
                .computeIfAbsent(kind, k -> new LinkedHashSet<>()).add(pos.immutable())) setDirty();
    }

    public void remove(@Nullable UUID owner, int color, SealKind kind, BlockPos pos) {
        var byKind = seals.get(key(owner, color));
        if (byKind == null) return;
        Set<BlockPos> set = byKind.get(kind);
        if (set != null && set.remove(pos)) {
            if (set.isEmpty()) byKind.remove(kind);
            if (byKind.isEmpty()) seals.remove(key(owner, color));
            setDirty();
        }
    }

    /** Печати канала одного вида (копия: голем может выписывать устаревшие, пока идёт по списку). */
    public List<BlockPos> get(@Nullable UUID owner, int color, SealKind kind) {
        var byKind = seals.get(key(owner, color));
        if (byKind == null) return List.of();
        Set<BlockPos> set = byKind.get(kind);
        return set == null ? List.of() : new ArrayList<>(set);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        seals.forEach((key, byKind) -> byKind.forEach((kind, set) -> set.forEach(pos -> {
            CompoundTag e = new CompoundTag();
            e.putString("Channel", key);
            e.putString("Kind", kind.id);
            e.putLong("Pos", pos.asLong());
            list.add(e);
        })));
        tag.put("Seals", list);
        return tag;
    }

    private static SealIndex load(CompoundTag tag, HolderLookup.Provider registries) {
        SealIndex index = new SealIndex();
        for (Tag t : tag.getList("Seals", Tag.TAG_COMPOUND)) {
            CompoundTag e = (CompoundTag) t;
            SealKind kind = null;
            for (SealKind k : SealKind.values()) if (k.id.equals(e.getString("Kind"))) kind = k;
            if (kind == null) continue;
            index.seals.computeIfAbsent(e.getString("Channel"), k -> new EnumMap<>(SealKind.class))
                    .computeIfAbsent(kind, k -> new LinkedHashSet<>()).add(BlockPos.of(e.getLong("Pos")));
        }
        return index;
    }
}
