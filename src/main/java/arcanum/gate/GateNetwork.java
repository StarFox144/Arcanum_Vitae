package arcanum.gate;

import arcanum.gate.logic.GateMath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

/**
 * Все врата мира и тропы между ними (п. 4.124). Лежит в данных Верхнего мира, поэтому список целей виден и тогда, когда
 * вторые врата в незагруженном чанке. Тропа всегда двусторонняя: одна руна — один путь туда и обратно.
 */
public final class GateNetwork extends SavedData {
    private static final String NAME = "arcanum_gates";
    private static final Factory<GateNetwork> FACTORY = new Factory<>(GateNetwork::new, GateNetwork::load, null);

    public static final class Gate {
        public final GlobalPos at;
        String name = "";
        int color;
        final Set<GlobalPos> links = new LinkedHashSet<>();

        Gate(GlobalPos at) {
            this.at = at;
        }

        public String name() {
            return name;
        }

        public int color() {
            return color;
        }

        public List<GlobalPos> links() {
            return List.copyOf(links);
        }
    }

    public enum Link {
        OK, SELF, HAVE, FULL, FULL_THERE, GONE
    }

    private final Map<GlobalPos, Gate> gates = new LinkedHashMap<>();

    public static GateNetwork get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    @Nullable
    public Gate gate(GlobalPos at) {
        return gates.get(at);
    }

    /** Записать врата (или обновить имя и цвет уже записанных). */
    public Gate put(GlobalPos at, String name, int color) {
        Gate g = gates.computeIfAbsent(at, Gate::new);
        if (!g.name.equals(name) || g.color != color) {
            g.name = name;
            g.color = color;
            setDirty();
        }
        return g;
    }

    public Link link(GlobalPos a, GlobalPos b) {
        Gate from = gates.get(a), to = gates.get(b);
        if (a.equals(b)) return Link.SELF;
        if (from == null || to == null) return Link.GONE;
        if (from.links.contains(b)) return Link.HAVE;
        if (from.links.size() >= GateMath.LINKS) return Link.FULL;
        if (to.links.size() >= GateMath.LINKS) return Link.FULL_THERE;
        from.links.add(b);
        to.links.add(a);
        setDirty();
        return Link.OK;
    }

    public boolean unlink(GlobalPos a, GlobalPos b) {
        Gate from = gates.get(a), to = gates.get(b);
        boolean had = from != null && from.links.remove(b);
        if (to != null) had |= to.links.remove(a);
        if (had) setDirty();
        return had;
    }

    /** Врат больше нет: рвёт все их тропы и говорит, с кем они были связаны. */
    public List<GlobalPos> remove(GlobalPos at) {
        Gate g = gates.remove(at);
        if (g == null) return List.of();
        List<GlobalPos> with = new ArrayList<>(g.links);
        for (GlobalPos p : with) {
            Gate o = gates.get(p);
            if (o != null) o.links.remove(at);
        }
        setDirty();
        return with;
    }

    /** Обновить вид врат, если их чанк загружен: руны на своде показывают цвета троп. */
    public static void refresh(MinecraftServer server, GlobalPos at) {
        ServerLevel level = server.getLevel(at.dimension());
        if (level != null && level.isLoaded(at.pos()) && level.getBlockEntity(at.pos()) instanceof GateBlockEntity be) be.readLinks();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Gate g : gates.values()) {
            CompoundTag t = write(g.at);
            t.putString("Name", g.name);
            t.putInt("Color", g.color);
            ListTag links = new ListTag();
            for (GlobalPos p : g.links) links.add(write(p));
            t.put("Links", links);
            list.add(t);
        }
        tag.put("Gates", list);
        return tag;
    }

    private static GateNetwork load(CompoundTag tag, HolderLookup.Provider registries) {
        GateNetwork n = new GateNetwork();
        for (Tag e : tag.getList("Gates", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) e;
            GlobalPos at = read(t);
            if (at == null) continue;
            Gate g = new Gate(at);
            g.name = t.getString("Name");
            g.color = t.getInt("Color");
            for (Tag l : t.getList("Links", Tag.TAG_COMPOUND)) {
                GlobalPos p = read((CompoundTag) l);
                if (p != null) g.links.add(p);
            }
            n.gates.put(at, g);
        }
        return n;
    }

    static CompoundTag write(GlobalPos p) {
        CompoundTag t = new CompoundTag();
        t.putString("Dim", p.dimension().location().toString());
        t.putLong("Pos", p.pos().asLong());
        return t;
    }

    @Nullable
    static GlobalPos read(CompoundTag t) {
        ResourceLocation dim = ResourceLocation.tryParse(t.getString("Dim"));
        return dim == null || !t.contains("Pos") ? null : GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dim), BlockPos.of(t.getLong("Pos")));
    }
}
