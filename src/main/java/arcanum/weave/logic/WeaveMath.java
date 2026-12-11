package arcanum.weave.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Мини-игра «Плетение» (раздел 6 v1.0, решения п. 4.12 плана v1.1). Чистая логика без классов Minecraft:
 * гекс-сетка, генерация поля с проверкой решаемости (6.4), проверка решения (6.5) и качество (6.6).
 * Тот же код считает и на сервере (генерация, проверка), и на клиенте (подсветка связей, искажённые клетки).
 */
public final class WeaveMath {
    private WeaveMath() {}

    /** Сложность (6.7, конфиг research.weaveDifficulty). */
    public enum Difficulty { EASY, NORMAL, HARD }

    public static final int MIN_RADIUS = 3, MAX_RADIUS = 5;
    public static final int MIN_ANCHORS = 2, MAX_ANCHORS = 5;
    /** «Изящное решение»: клеток не больше минимального пути + 2 (6.6). */
    public static final int ELEGANT_SLACK = 2;
    public static final double INSIGHT_BASE = 0.10, INSIGHT_NO_REPEATS = 0.05, INSIGHT_PER_RESONANCE = 0.10, INSIGHT_MAX = 0.6;

    // ---------- Гекс-сетка в осевых координатах (q, r), «острый верх» ----------

    public static final int[][] DIRS = {{1, 0}, {1, -1}, {0, -1}, {-1, 0}, {-1, 1}, {0, 1}};

    public static final class Grid {
        public final int radius;
        public final int[] q, r;
        /** Соседи по 6 направлениям; −1 — за краем. */
        public final int[][] dirs;
        /** Существующие соседи. */
        public final int[][] nbr;
        private final Map<Long, Integer> index = new HashMap<>();

        Grid(int radius) {
            this.radius = radius;
            List<int[]> cells = new ArrayList<>();
            for (int cq = -radius; cq <= radius; cq++) {
                for (int cr = Math.max(-radius, -cq - radius); cr <= Math.min(radius, -cq + radius); cr++) {
                    index.put(key(cq, cr), cells.size());
                    cells.add(new int[]{cq, cr});
                }
            }
            q = new int[cells.size()];
            r = new int[cells.size()];
            for (int i = 0; i < cells.size(); i++) {
                q[i] = cells.get(i)[0];
                r[i] = cells.get(i)[1];
            }
            dirs = new int[q.length][6];
            nbr = new int[q.length][];
            for (int i = 0; i < q.length; i++) {
                List<Integer> list = new ArrayList<>(6);
                for (int d = 0; d < 6; d++) {
                    int n = cell(q[i] + DIRS[d][0], r[i] + DIRS[d][1]);
                    dirs[i][d] = n;
                    if (n >= 0) list.add(n);
                }
                nbr[i] = list.stream().mapToInt(Integer::intValue).toArray();
            }
        }

        private static long key(int q, int r) {
            return ((long) q << 32) ^ (r & 0xFFFFFFFFL);
        }

        public int size() {
            return q.length;
        }

        /** Клетка по координатам или −1. */
        public int cell(int cq, int cr) {
            Integer i = index.get(key(cq, cr));
            return i == null ? -1 : i;
        }

        public int ring(int c) {
            return Math.max(Math.abs(q[c]), Math.max(Math.abs(r[c]), Math.abs(q[c] + r[c])));
        }

        public int dist(int a, int b) {
            return (Math.abs(q[a] - q[b]) + Math.abs(r[a] - r[b]) + Math.abs(q[a] + r[a] - q[b] - r[b])) / 2;
        }
    }

    private static final Map<Integer, Grid> GRIDS = new HashMap<>();

    public static synchronized Grid grid(int radius) {
        return GRIDS.computeIfAbsent(radius, Grid::new);
    }

    // ---------- Граф эссенций по индексам ----------

    public static final class Graph {
        public final List<String> ids;
        public final int[][] parents;
        public final int[][] children;
        public final int[] tier;
        /** Сама эссенция, её родители и дети — все, с кем она связана. */
        final int[][] rel;
        private final Map<String, Integer> index = new HashMap<>();

        /** @param parentsById родители по id (у первичных — пустой список); порядок индексов — по алфавиту id */
        public Graph(Map<String, List<String>> parentsById) {
            ids = List.copyOf(new TreeMap<>(parentsById).keySet());
            for (int i = 0; i < ids.size(); i++) index.put(ids.get(i), i);
            parents = new int[ids.size()][];
            List<List<Integer>> kids = new ArrayList<>();
            for (int i = 0; i < ids.size(); i++) kids.add(new ArrayList<>());
            for (int i = 0; i < ids.size(); i++) {
                List<String> ps = parentsById.getOrDefault(ids.get(i), List.of());
                parents[i] = ps.stream().filter(index::containsKey).mapToInt(index::get).toArray();
                for (int p : parents[i]) kids.get(p).add(i);
            }
            children = new int[ids.size()][];
            rel = new int[ids.size()][];
            tier = new int[ids.size()];
            for (int i = 0; i < ids.size(); i++) {
                children[i] = kids.get(i).stream().mapToInt(Integer::intValue).toArray();
                int[] all = new int[1 + parents[i].length + children[i].length];
                all[0] = i;
                System.arraycopy(parents[i], 0, all, 1, parents[i].length);
                System.arraycopy(children[i], 0, all, 1 + parents[i].length, children[i].length);
                rel[i] = all;
            }
            for (int i = 0; i < ids.size(); i++) tier[i] = tierOf(i, 0);
        }

        private int tierOf(int i, int depth) {
            if (parents[i].length == 0 || depth > 16) return 1;
            int t = 0;
            for (int p : parents[i]) t = Math.max(t, tierOf(p, depth + 1));
            return t + 1;
        }

        public int index(String id) {
            Integer i = index.get(id);
            return i == null ? -1 : i;
        }

        public int size() {
            return ids.size();
        }

        /** Правило родства 6.2: родитель, потомок или та же эссенция. */
        public boolean related(int a, int b) {
            if (a < 0 || b < 0) return false;
            if (a == b) return true;
            for (int p : parents[a]) if (p == b) return true;
            for (int p : parents[b]) if (p == a) return true;
            return false;
        }
    }

    // ---------- Поле ----------

    public static final class Field {
        public final long seed;
        public final Grid grid;
        public final int[] anchorCells;
        /** Эссенция якоря в клетке, −1 — не якорь. */
        public final int[] anchorEss;
        public final boolean[] voids;
        public final boolean[] distorted;
        /** Решение генератора (клетка → эссенция); его длина — «минимальный путь» для «Изящного решения». */
        public final Map<Integer, Integer> solution;
        /** Генератор не нашёл решения с пустотами за 20 попыток и снял их (6.4.5). */
        public final boolean voidsRemoved;

        public Field(long seed, Grid grid, int[] anchorCells, int[] anchorEss, boolean[] voids, boolean[] distorted,
                     Map<Integer, Integer> solution, boolean voidsRemoved) {
            this.seed = seed;
            this.grid = grid;
            this.anchorCells = anchorCells;
            this.anchorEss = anchorEss;
            this.voids = voids;
            this.distorted = distorted;
            this.solution = solution;
            this.voidsRemoved = voidsRemoved;
        }

        public boolean free(int c) {
            return c >= 0 && c < grid.size() && !voids[c] && anchorEss[c] < 0;
        }
    }

    /** Искажённые клетки (6.4.4): в EASY нет; в NORMAL — с радиуса 5 (тир 3); в HARD — с радиуса 4 (тир 2, 6.7). */
    public static boolean distortionOn(Difficulty d, int radius) {
        return switch (d) {
            case EASY -> false;
            case NORMAL -> radius >= 5;
            case HARD -> radius >= 4;
        };
    }

    /**
     * Генерация поля (6.4): якоря по краю на расстоянии ≥ 3 (в EASY — ближе к центру и ≥ 2), 10–20 % пустот,
     * искажённые клетки; проверка решаемости решателем; если решения нет за 20 попыток — пустоты снимаются.
     * null — якоря не соединить эссенциями из {@code pool} даже без пустот.
     */
    public static Field generate(long seed, int radius, int[] anchors, Set<Integer> pool, Difficulty d, Graph g) {
        Grid grid = grid(Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, radius)));
        int n = grid.size();
        for (int reroll = 0; reroll < 60; reroll++) {
            Random rng = new Random(mix(seed, 0x51ED_0000L + reroll));
            int ringR = d == Difficulty.EASY ? grid.radius - 1 : grid.radius;
            int minD = d == Difficulty.EASY ? 2 : 3;
            List<Integer> ring = new ArrayList<>();
            for (int c = 0; c < n; c++) if (grid.ring(c) == ringR) ring.add(c);
            Collections.shuffle(ring, rng);
            List<Integer> pos = new ArrayList<>();
            for (int c : ring) {
                if (pos.size() >= anchors.length) break;
                boolean far = true;
                for (int p : pos) if (grid.dist(c, p) < minD) far = false;
                if (far) pos.add(c);
            }
            if (pos.size() < anchors.length) continue;
            int[] anchorCells = pos.stream().mapToInt(Integer::intValue).toArray();
            int[] anchorEss = new int[n];
            Arrays.fill(anchorEss, -1);
            for (int k = 0; k < anchors.length; k++) anchorEss[anchorCells[k]] = anchors[k];
            List<Integer> free = new ArrayList<>();
            for (int c = 0; c < n; c++) if (anchorEss[c] < 0) free.add(c);
            for (int attempt = 0; attempt <= 20; attempt++) {
                boolean[] voids = new boolean[n], distorted = new boolean[n];
                if (d != Difficulty.EASY && attempt < 20) {
                    double frac = 0.10 + rng.nextDouble() * 0.10;
                    List<Integer> shuffled = new ArrayList<>(free);
                    Collections.shuffle(shuffled, rng);
                    for (int i = 0; i < Math.round(free.size() * frac); i++) voids[shuffled.get(i)] = true;
                }
                if (distortionOn(d, grid.radius)) {
                    List<Integer> rest = new ArrayList<>();
                    for (int c : free) if (!voids[c]) rest.add(c);
                    Collections.shuffle(rest, rng);
                    for (int i = 0; i < Math.round(rest.size() * 0.10); i++) distorted[rest.get(i)] = true;
                }
                Field f = new Field(seed, grid, anchorCells, anchorEss, voids, distorted, Map.of(), false);
                Map<Integer, Integer> sol = solve(f, g, pool);
                if (sol != null) return new Field(seed, grid, anchorCells, anchorEss, voids, distorted, sol, d != Difficulty.EASY && attempt == 20);
            }
        }
        return null;
    }

    /**
     * Решатель: жадное дерево Штейнера — от первого якоря BFS по парам (клетка, эссенция) до ближайшего ещё не
     * присоединённого якоря, путь добавляется в дерево. Искажённые клетки и пустоты обходит. null — решения нет.
     */
    public static Map<Integer, Integer> solve(Field f, Graph g, Set<Integer> pool) {
        Map<Integer, Integer> tree = new LinkedHashMap<>();
        tree.put(f.anchorCells[0], f.anchorEss[f.anchorCells[0]]);
        Set<Integer> remaining = new HashSet<>();
        for (int k = 1; k < f.anchorCells.length; k++) remaining.add(f.anchorCells[k]);
        Map<Integer, Integer> placed = new LinkedHashMap<>();
        while (!remaining.isEmpty()) {
            int[][] res = connect(f, g, pool, tree, remaining, false);
            if (res != null && !distinctCells(res)) res = connect(f, g, pool, tree, remaining, true);
            if (res == null) return null;
            for (int i = 1; i < res.length; i++) {
                tree.put(res[i][0], res[i][1]);
                placed.put(res[i][0], res[i][1]);
            }
            tree.put(res[0][0], f.anchorEss[res[0][0]]);
            remaining.remove(res[0][0]);
        }
        return placed;
    }

    private static boolean distinctCells(int[][] res) {
        Set<Integer> seen = new HashSet<>();
        for (int i = 1; i < res.length; i++) if (!seen.add(res[i][0])) return false;
        return true;
    }

    /** res[0] = {якорь-цель}, res[1..] = {клетка, эссенция} пути. */
    private static int[][] connect(Field f, Graph g, Set<Integer> pool, Map<Integer, Integer> tree, Set<Integer> remaining, boolean perCell) {
        int n = f.grid.size(), e = g.size();
        int[] par = new int[n * e];
        Arrays.fill(par, -2);
        boolean[] seen = perCell ? new boolean[n] : null;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (var t : tree.entrySet()) {
            int s = t.getKey() * e + t.getValue();
            par[s] = -1;
            queue.add(s);
        }
        while (!queue.isEmpty()) {
            int s = queue.poll(), c = s / e, es = s % e;
            for (int nb : f.grid.nbr[c]) {
                if (f.voids[nb] || f.distorted[nb] || tree.containsKey(nb)) continue;
                int ae = f.anchorEss[nb];
                if (ae >= 0) {
                    if (remaining.contains(nb) && g.related(es, ae)) {
                        List<int[]> path = new ArrayList<>();
                        path.add(new int[]{nb, ae});
                        int t = s;
                        while (par[t] != -1) {
                            path.add(new int[]{t / e, t % e});
                            t = par[t];
                        }
                        return path.toArray(new int[0][]);
                    }
                    continue;
                }
                if (perCell && seen[nb]) continue;
                boolean any = false;
                for (int x : g.rel[es]) {
                    if (!pool.contains(x)) continue;
                    int t = nb * e + x;
                    if (par[t] != -2) continue;
                    par[t] = s;
                    queue.add(t);
                    any = true;
                }
                if (perCell && any) seen[nb] = true;
            }
        }
        return null;
    }

    // ---------- Выкладка и проверка (6.5) ----------

    /**
     * Искажённая клетка (6.4.4): положенная эссенция становится одним из своих родителей — всегда одним и тем же для
     * этого поля, клетки и эссенции, поэтому клиент показывает то же, что посчитает сервер. У первичной — она сама.
     */
    public static int distort(long seed, int cell, int ess, Graph g) {
        int[] ps = g.parents[ess];
        if (ps.length == 0) return ess;
        return ps[(int) Math.floorMod(mix(seed, 0xD157L * 31 + cell * 131L + ess), ps.length)];
    }

    /** Эссенция, которая на самом деле окажется в клетке. */
    public static int actual(Field f, int cell, int chosen, Graph g) {
        return f.distorted[cell] ? distort(f.seed, cell, chosen, g) : chosen;
    }

    /** Ошибка выкладки или null: клетки свободны (не пустота, не якорь), эссенции известны игроку. */
    public static String invalid(Field f, Map<Integer, Integer> chosen, Set<Integer> pool) {
        for (var p : chosen.entrySet()) {
            if (!f.free(p.getKey())) return "cell " + p.getKey();
            if (!pool.contains(p.getValue())) return "essence " + p.getValue();
        }
        return null;
    }

    public record Result(boolean solved, List<Integer> missing, int used, int minLen, boolean elegant, int repeats,
                         int resonances, int distortedUsed, double insightChance) {}

    /** Эссенция в клетке: якорь или выложенная (уже с учётом искажения), −1 — пусто. */
    public static int at(Field f, Map<Integer, Integer> placed, int c) {
        int a = f.anchorEss[c];
        return a >= 0 ? a : placed.getOrDefault(c, -1);
    }

    /** Связная сеть от первого якоря по родственным соседям. */
    public static Set<Integer> component(Field f, Map<Integer, Integer> placed, Graph g) {
        Set<Integer> seen = new HashSet<>();
        ArrayDeque<Integer> stack = new ArrayDeque<>();
        seen.add(f.anchorCells[0]);
        stack.push(f.anchorCells[0]);
        while (!stack.isEmpty()) {
            int c = stack.pop(), e = at(f, placed, c);
            for (int nb : f.grid.nbr[c]) {
                if (seen.contains(nb)) continue;
                int x = at(f, placed, nb);
                if (x >= 0 && g.related(e, x)) {
                    seen.add(nb);
                    stack.push(nb);
                }
            }
        }
        return seen;
    }

    /** Проверка решения (6.5) и качество (6.6). {@code placed} — уже с учётом искажённых клеток. */
    public static Result check(Field f, Map<Integer, Integer> placed, Graph g) {
        Set<Integer> comp = component(f, placed, g);
        List<Integer> missing = new ArrayList<>();
        for (int a : f.anchorCells) if (!comp.contains(a)) missing.add(a);
        int minLen = f.solution.size();
        if (!missing.isEmpty()) return new Result(false, missing, 0, minLen, false, 0, 0, 0, 0);
        int used = 0, distortedUsed = 0, repeats = 0, resonances = 0;
        for (int c : placed.keySet()) {
            if (!comp.contains(c)) continue;
            used++;
            if (f.distorted[c]) distortedUsed++;
        }
        for (int c : comp) {
            for (int nb : f.grid.nbr[c]) if (nb > c && comp.contains(nb) && at(f, placed, c) == at(f, placed, nb)) repeats++;
        }
        for (int c = 0; c < f.grid.size(); c++) if (resonance(f, placed, g, c)) resonances++;
        double chance = Math.min(INSIGHT_MAX, INSIGHT_BASE + (repeats == 0 ? INSIGHT_NO_REPEATS : 0) + INSIGHT_PER_RESONANCE * resonances);
        return new Result(true, List.of(), used, minLen, used <= minLen + ELEGANT_SLACK, repeats, resonances, distortedUsed, chance);
    }

    /** Резонанс (6.6): все 6 соседей клетки заняты и каждая пара соседних по кругу родственна. */
    public static boolean resonance(Field f, Map<Integer, Integer> placed, Graph g, int c) {
        if (f.voids[c]) return false;
        int[] ring = f.grid.dirs[c];
        for (int k = 0; k < 6; k++) {
            if (ring[k] < 0 || at(f, placed, ring[k]) < 0) return false;
        }
        for (int k = 0; k < 6; k++) {
            if (!g.related(at(f, placed, ring[k]), at(f, placed, ring[(k + 1) % 6]))) return false;
        }
        return true;
    }

    /** Подсказка (6.7): клетка решения генератора, которой ещё нет на поле, — сначала рядом с сетью. {клетка, эссенция} или null. */
    public static int[] hint(Field f, Map<Integer, Integer> placed, Graph g) {
        Set<Integer> comp = component(f, placed, g);
        int[] best = null;
        boolean bestNear = false;
        for (var s : f.solution.entrySet()) {
            int c = s.getKey();
            if (at(f, placed, c) == s.getValue()) continue;
            boolean near = false;
            for (int nb : f.grid.nbr[c]) if (comp.contains(nb)) near = true;
            if (best == null || (near && !bestNear)) {
                best = new int[]{c, s.getValue()};
                bestNear = near;
            }
        }
        return best;
    }

    // ---------- Зерно (6.4.3: хэш(UUID игрока, ID записи, номер попытки)) ----------

    public static long seed(UUID player, String entryKey, int attempt) {
        long h = player.getMostSignificantBits() ^ Long.rotateLeft(player.getLeastSignificantBits(), 21);
        for (int i = 0; i < entryKey.length(); i++) h = (h ^ entryKey.charAt(i)) * 0x100000001B3L;
        return mix(h, attempt);
    }

    /** Перемешивание 64 бит (SplitMix64). */
    public static long mix(long a, long b) {
        long z = a + b * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
