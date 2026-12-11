package arcanum.golem;

import arcanum.core.Config;
import arcanum.golem.logic.GolemMath;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Кто чьими големами владеет (16.6: лимит golem.maxPerPlayer). Хранится в данных Верхнего мира, поэтому считает
 * и големов в незагруженных чанках. Голем выписывается, когда погибает или его разбирают.
 */
public final class GolemIndex extends SavedData {
    private static final String NAME = "arcanum_golems";
    private static final Factory<GolemIndex> FACTORY = new Factory<>(GolemIndex::new, GolemIndex::load, null);

    private final Map<UUID, Set<UUID>> byOwner = new HashMap<>();

    public static GolemIndex get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    public int count(UUID owner) {
        Set<UUID> set = byOwner.get(owner);
        return set == null ? 0 : set.size();
    }

    public boolean canOwnMore(UUID owner) {
        return GolemMath.canOwnMore(count(owner), Config.GOLEM_MAX_PER_PLAYER.get());
    }

    public void add(UUID owner, UUID golem) {
        if (byOwner.computeIfAbsent(owner, k -> new HashSet<>()).add(golem)) setDirty();
    }

    public void remove(UUID owner, UUID golem) {
        Set<UUID> set = byOwner.get(owner);
        if (set != null && set.remove(golem)) {
            if (set.isEmpty()) byOwner.remove(owner);
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag owners = new ListTag();
        byOwner.forEach((owner, golems) -> {
            CompoundTag o = new CompoundTag();
            o.putUUID("Owner", owner);
            ListTag list = new ListTag();
            golems.forEach(g -> list.add(NbtUtils.createUUID(g)));
            o.put("Golems", list);
            owners.add(o);
        });
        tag.put("Owners", owners);
        return tag;
    }

    private static GolemIndex load(CompoundTag tag, HolderLookup.Provider registries) {
        GolemIndex index = new GolemIndex();
        for (Tag t : tag.getList("Owners", Tag.TAG_COMPOUND)) {
            CompoundTag o = (CompoundTag) t;
            if (!o.hasUUID("Owner")) continue;
            Set<UUID> set = new HashSet<>();
            for (Tag g : o.getList("Golems", Tag.TAG_INT_ARRAY)) set.add(NbtUtils.loadUUID(g));
            if (!set.isEmpty()) index.byOwner.put(o.getUUID("Owner"), set);
        }
        return index;
    }
}
