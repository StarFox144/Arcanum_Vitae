package arcanum.essence.logic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Чистая (без классов Minecraft) модель дерева эссенций: родители, уровни, родство.
 * Используется и игрой, и модульными тестами.
 */
public final class EssenceTree {
    /** Родители эссенции: пустой список у первичных, ровно два элемента у составных. */
    private final Map<String, List<String>> parents;
    private final Map<String, Integer> tierCache = new HashMap<>();

    public EssenceTree(Map<String, List<String>> parents) {
        this.parents = Map.copyOf(parents);
    }

    public Set<String> ids() {
        return parents.keySet();
    }

    public List<String> parents(String id) {
        return parents.getOrDefault(id, List.of());
    }

    public boolean isPrimal(String id) {
        return parents(id).isEmpty();
    }

    /** Уровень: 1 у первичных, иначе 1 + максимум уровней родителей. -1 при цикле или неизвестном родителе. */
    public int tier(String id) {
        return tier(id, new HashSet<>());
    }

    private int tier(String id, Set<String> inProgress) {
        Integer cached = tierCache.get(id);
        if (cached != null) return cached;
        if (!parents.containsKey(id) || !inProgress.add(id)) return -1;
        int result = 1;
        for (String p : parents(id)) {
            int t = tier(p, inProgress);
            if (t < 0) {
                result = -1;
                break;
            }
            result = Math.max(result, t + 1);
        }
        inProgress.remove(id);
        tierCache.put(id, result);
        return result;
    }

    /** Правило родства «Плетения»: A — родитель B, B — родитель A, или A = B. */
    public boolean related(String a, String b) {
        return a.equals(b) || parents(a).contains(b) || parents(b).contains(a);
    }

    /** Список проблем в данных. Пустой список — дерево корректно. */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        Map<String, String> pairs = new HashMap<>();
        for (var e : parents.entrySet()) {
            String id = e.getKey();
            List<String> ps = e.getValue();
            if (ps.size() != 0 && ps.size() != 2) {
                errors.add(id + ": должно быть 0 или 2 родителя, а не " + ps.size());
                continue;
            }
            for (String p : ps) {
                if (!parents.containsKey(p)) errors.add(id + ": неизвестный родитель " + p);
            }
            if (ps.size() == 2) {
                if (ps.get(0).equals(ps.get(1))) errors.add(id + ": родители совпадают");
                String key = ps.get(0).compareTo(ps.get(1)) < 0 ? ps.get(0) + "+" + ps.get(1) : ps.get(1) + "+" + ps.get(0);
                String other = pairs.put(key, id);
                if (other != null) errors.add(id + " и " + other + ": одинаковая формула " + key);
            }
            if (tier(id) < 0) errors.add(id + ": цикл или обрыв в цепочке родителей");
        }
        return errors;
    }
}
