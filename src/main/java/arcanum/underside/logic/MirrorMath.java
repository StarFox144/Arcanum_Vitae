package arcanum.underside.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * «Зеркальный зал» (18.4): луч света из Светоча в западной стене нужно довести призмами до Приёмника в другой стене.
 * Призмы стоят на сетке 5×5 (локальные координаты 2, 4 … 10), каждая — диагональное зеркало «/» или «\»; игрок их
 * поворачивает. Светоч и Приёмник — только на местах 2, 4 и 10 вдоль стены: там не бывает проёмов (6–9) и не мешает
 * хранилище в углу (11–13). Без классов Minecraft: одна и та же раскладка и при генерации, и в тестах.
 */
public final class MirrorMath {
    private MirrorMath() {}

    public static final int GRID = 5;
    /** Места вдоль стены, где могут стоять Светоч и Приёмник (индексы узлов сетки). */
    public static final int[] WALL_SLOTS = {0, 1, 4};
    public static final int MIN_MIRRORS = 3, MAX_MIRRORS = 6;
    public static final int MIN_DECOYS = 3, MAX_DECOYS = 5;
    /** Хранилище в углу комнаты — луч через него не проходит. */
    public static final int VAULT_FROM = 11, VAULT_TO = 13;

    /** Направления: 0 — восток (+x), 1 — юг (+z), 2 — запад, 3 — север. */
    public static final int[] DX = {1, 0, -1, 0}, DZ = {0, 1, 0, -1};

    public static int coord(int node) {
        return 2 + 2 * node;
    }

    /**
     * Отражение: «/» (true) поворачивает восток на север, север на восток, запад на юг, юг на запад;
     * «\» (false) — восток на юг, юг на восток, запад на север, север на запад.
     */
    public static int reflect(int dir, boolean slash) {
        return slash ? 3 - dir : dir ^ 1;
    }

    /** Призма: место (локальные x, z), решение и начальный поворот. */
    public record Mirror(int x, int z, boolean solution, boolean initial) {}

    /**
     * Раскладка зала: Светоч в (0, emitterZ) светит на восток, Приёмник — в стене (receiverX, receiverZ); призмы
     * пути и ложные.
     */
    public record Layout(int emitterZ, int receiverX, int receiverZ, List<Mirror> mirrors) {
        public Map<Long, Boolean> initial() {
            Map<Long, Boolean> m = new HashMap<>();
            for (Mirror r : mirrors) m.put(key(r.x, r.z), r.initial);
            return m;
        }

        public Map<Long, Boolean> solution() {
            Map<Long, Boolean> m = new HashMap<>();
            for (Mirror r : mirrors) m.put(key(r.x, r.z), r.solution);
            return m;
        }
    }

    public static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    /** Итог трассировки: куда упёрся луч (локальные x, z стены или препятствия) и через какие клетки прошёл. */
    public record Trace(int endX, int endZ, List<Long> cells) {
        public boolean hits(int x, int z) {
            return endX == x && endZ == z;
        }
    }

    /** Луч от Светоча по клеткам комнаты 16×16: стены — на 0 и 15, хранилище непрозрачно. */
    public static Trace trace(int emitterZ, Map<Long, Boolean> mirrors) {
        int x = 0, z = emitterZ, dir = 0;
        List<Long> cells = new ArrayList<>();
        for (int step = 0; step < 256; step++) {
            x += DX[dir];
            z += DZ[dir];
            if (x <= 0 || x >= 15 || z <= 0 || z >= 15) return new Trace(x, z, cells);
            if (x >= VAULT_FROM && x <= VAULT_TO && z >= VAULT_FROM && z <= VAULT_TO) return new Trace(x, z, cells);
            cells.add(key(x, z));
            Boolean m = mirrors.get(key(x, z));
            if (m != null) dir = reflect(dir, m);
        }
        return new Trace(x, z, cells);
    }

    /** Раскладка по зерну комнаты: путь с 3–6 поворотами, 3–5 ложных призм, начальные повороты не решают зал. */
    public static Layout generate(long seed) {
        Random rnd = new Random(seed);
        for (int attempt = 0; attempt < 200; attempt++) {
            int row = WALL_SLOTS[rnd.nextInt(WALL_SLOTS.length)];
            List<int[]> path = new ArrayList<>();
            boolean[] used = new boolean[GRID * GRID];
            int[] exit = walk(rnd, 0, row, 0, used, path, row);
            if (exit == null) continue;
            int emitterZ = coord(row);
            List<Mirror> mirrors = new ArrayList<>();
            for (int[] p : path) mirrors.add(new Mirror(coord(p[0]), coord(p[1]), p[2] == 1, false));
            List<Integer> free = new ArrayList<>();
            for (int i = 0; i < GRID * GRID; i++) if (!used[i]) free.add(i);
            Collections.shuffle(free, rnd);
            int decoys = MIN_DECOYS + rnd.nextInt(MAX_DECOYS - MIN_DECOYS + 1);
            for (int i = 0; i < decoys && i < free.size(); i++) {
                int c = free.get(i);
                boolean s = rnd.nextBoolean();
                mirrors.add(new Mirror(coord(c % GRID), coord(c / GRID), s, s));
            }
            // Сначала решение должно сходиться (ложные призмы не на пути), потом — путаем повороты.
            Map<Long, Boolean> solution = new HashMap<>();
            for (Mirror m : mirrors) solution.put(key(m.x, m.z), m.solution);
            if (!trace(emitterZ, solution).hits(exit[0], exit[1])) continue;
            List<Mirror> scrambled = new ArrayList<>();
            for (int i = 0; i < mirrors.size(); i++) {
                Mirror m = mirrors.get(i);
                scrambled.add(i < path.size() ? new Mirror(m.x, m.z, m.solution, rnd.nextBoolean()) : m);
            }
            Layout layout = new Layout(emitterZ, exit[0], exit[1], scrambled);
            for (int i = 0; trace(emitterZ, layout.initial()).hits(exit[0], exit[1]) && i < path.size(); i++) {
                Mirror m = scrambled.get(i);
                scrambled.set(i, new Mirror(m.x, m.z, m.solution, !m.initial));
                layout = new Layout(emitterZ, exit[0], exit[1], scrambled);
            }
            if (trace(emitterZ, layout.initial()).hits(exit[0], exit[1])) continue;
            return layout;
        }
        throw new IllegalStateException("зеркальный зал не сложился: " + seed);
    }

    /**
     * Случайный путь по сетке из узла (i, j) с направлением dir: в каждом узле — прямо или поворот (призма).
     * Узел — не больше одного раза. Возвращает стену выхода {x, z} или null.
     */
    private static int[] walk(Random rnd, int i, int j, int dir, boolean[] used, List<int[]> path, int emitterRow) {
        used[j * GRID + i] = true;
        List<Integer> options = new ArrayList<>(List.of(0, 1, 2));
        Collections.shuffle(options, rnd);
        for (int o : options) {
            int nd = dir;
            int tilt = -1;
            if (o > 0) {
                boolean slash = o == 1;
                if (path.size() >= MAX_MIRRORS) continue;
                nd = reflect(dir, slash);
                tilt = slash ? 1 : 0;
            }
            if (tilt >= 0) path.add(new int[]{i, j, tilt});
            int ni = i + DX[nd], nj = j + DZ[nd];
            int[] result = null;
            if (ni < 0 || ni >= GRID || nj < 0 || nj >= GRID) {
                if (path.size() >= MIN_MIRRORS) result = exitAt(nd, i, j, emitterRow);
            } else if (!used[nj * GRID + ni]) {
                result = walk(rnd, ni, nj, nd, used, path, emitterRow);
            }
            if (result != null) return result;
            if (tilt >= 0) path.remove(path.size() - 1);
        }
        used[j * GRID + i] = false;
        return null;
    }

    /** Место Приёмника в стене, если луч уходит из сетки в разрешённом месте. */
    private static int[] exitAt(int dir, int i, int j, int emitterRow) {
        int slot = dir == 0 || dir == 2 ? j : i;
        boolean allowed = false;
        for (int s : WALL_SLOTS) allowed |= s == slot;
        if (!allowed) return null;
        return switch (dir) {
            case 0 -> new int[]{15, coord(j)};
            case 1 -> new int[]{coord(i), 15};
            case 2 -> j == emitterRow ? null : new int[]{0, coord(j)};
            default -> new int[]{coord(i), 0};
        };
    }
}
