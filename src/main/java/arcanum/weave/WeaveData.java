package arcanum.weave;

import arcanum.essence.Essences;
import arcanum.essence.logic.EssenceTree;
import arcanum.weave.logic.WeaveMath;
import arcanum.weave.logic.WeaveMath.Field;
import arcanum.weave.logic.WeaveMath.Graph;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Поле и выкладка Плетения ↔ CompoundTag для пакетов (общий для сервера и клиента; эссенции — по id, а не по индексам). */
public final class WeaveData {
    private WeaveData() {}

    private static EssenceTree cachedTree;
    private static Graph cachedGraph;

    /** Граф эссенций текущего мира (кэш по дереву: оно пересоздаётся при /reload и входе в мир). */
    public static synchronized Graph graph(RegistryAccess access) {
        EssenceTree tree = Essences.tree(access);
        if (tree != cachedTree || cachedGraph == null) {
            Map<String, List<String>> parents = new HashMap<>();
            for (String id : tree.ids()) parents.put(id, tree.parents(id));
            cachedGraph = new Graph(parents);
            cachedTree = tree;
        }
        return cachedGraph;
    }

    public static CompoundTag field(String entry, String key, Field f, Graph g, int attempt) {
        CompoundTag t = new CompoundTag();
        t.putString("kind", "field");
        t.putString("entry", entry);
        t.putString("key", key);
        t.putInt("radius", f.grid.radius);
        t.putLong("seed", f.seed);
        t.putIntArray("anchors", f.anchorCells);
        ListTag ess = new ListTag();
        for (int c : f.anchorCells) ess.add(StringTag.valueOf(g.ids.get(f.anchorEss[c])));
        t.put("anchor_ess", ess);
        t.putIntArray("voids", indices(f.voids));
        t.putIntArray("distorted", indices(f.distorted));
        t.putInt("min_len", f.solution.size());
        t.putInt("attempt", attempt);
        t.putBoolean("voids_removed", f.voidsRemoved);
        return t;
    }

    /** Поле на клиенте: без решения генератора (его длина — в «min_len»). null — эссенция якоря неизвестна клиенту. */
    public static Field field(CompoundTag t, Graph g) {
        WeaveMath.Grid grid = WeaveMath.grid(t.getInt("radius"));
        int n = grid.size();
        int[] anchors = t.getIntArray("anchors");
        ListTag ess = t.getList("anchor_ess", Tag.TAG_STRING);
        int[] anchorEss = new int[n];
        java.util.Arrays.fill(anchorEss, -1);
        for (int k = 0; k < anchors.length; k++) {
            int e = g.index(ess.getString(k));
            if (e < 0 || anchors[k] < 0 || anchors[k] >= n) return null;
            anchorEss[anchors[k]] = e;
        }
        boolean[] voids = flags(t.getIntArray("voids"), n), distorted = flags(t.getIntArray("distorted"), n);
        return new Field(t.getLong("seed"), grid, anchors, anchorEss, voids, distorted, Map.of(), t.getBoolean("voids_removed"));
    }

    public static CompoundTag placed(Map<Integer, Integer> chosen, Graph g) {
        CompoundTag t = new CompoundTag();
        int[] cells = new int[chosen.size()];
        ListTag ess = new ListTag();
        int i = 0;
        for (var p : chosen.entrySet()) {
            cells[i++] = p.getKey();
            ess.add(StringTag.valueOf(g.ids.get(p.getValue())));
        }
        t.putIntArray("cells", cells);
        t.put("ess", ess);
        return t;
    }

    /** Выкладка из пакета; неизвестная эссенция — индекс −1 (сервер отклонит). Повтор клетки — последняя запись. */
    public static Map<Integer, Integer> placed(CompoundTag t, Graph g) {
        int[] cells = t.getIntArray("cells");
        ListTag ess = t.getList("ess", Tag.TAG_STRING);
        Map<Integer, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < cells.length && i < ess.size() && i < 512; i++) out.put(cells[i], g.index(ess.getString(i)));
        return out;
    }

    private static int[] indices(boolean[] flags) {
        int n = 0;
        for (boolean b : flags) if (b) n++;
        int[] out = new int[n];
        int k = 0;
        for (int i = 0; i < flags.length; i++) if (flags[i]) out[k++] = i;
        return out;
    }

    private static boolean[] flags(int[] idx, int n) {
        boolean[] out = new boolean[n];
        for (int i : idx) if (i >= 0 && i < n) out[i] = true;
        return out;
    }
}
