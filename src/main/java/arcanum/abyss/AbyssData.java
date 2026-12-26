package arcanum.abyss;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/** Незаконченные спуски между запусками мира (п. 4.145): хранятся в данных Верхнего мира, живут — в {@link Abyss}. */
final class AbyssData extends SavedData {
    private static final String NAME = "arcanum_abyss";
    private static final Factory<AbyssData> FACTORY = new Factory<>(AbyssData::new, AbyssData::load, null);

    /** Прочитанное с диска; забирает {@link Abyss} при старте сервера. */
    final List<CompoundTag> stored = new ArrayList<>();

    static AbyssData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Descent d : Abyss.live()) if (Abyss.is(d.level)) list.add(d.save());
        tag.put("Descents", list);
        return tag;
    }

    private static AbyssData load(CompoundTag tag, HolderLookup.Provider registries) {
        AbyssData data = new AbyssData();
        for (Tag t : tag.getList("Descents", Tag.TAG_COMPOUND)) data.stored.add((CompoundTag) t);
        return data;
    }
}
