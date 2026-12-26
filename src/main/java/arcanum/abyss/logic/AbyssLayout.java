package arcanum.abyss.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Планировка этажа Бездны (п. 4.145): квадратная сетка, остовное дерево и немного петель. Вход — на краю, люк — дальше всего от
 * него; печати разнесены по этажу, сокровищница — в тупике. Этаж хозяина — вход, арена и люк в ряд. Без классов Minecraft.
 */
public final class AbyssLayout {
    public static final int N = 1, E = 2, S = 4, W = 8;
    private static final int[] DIRS = {N, E, S, W};

    public enum Room { ENTRANCE, EXIT, SEAL, TREASURE, SHRINE, TRAP, MIRRORS, HALL, ARENA }

    public final int cols, rows;
    private final int[] doors, dist;
    private final Room[] rooms;
    private final int entrance, exit;

    private AbyssLayout(long seed, int size, int seals, boolean shrine, boolean bounty) {
        cols = rows = size;
        int n = size * size;
        doors = new int[n];
        dist = new int[n];
        rooms = new Room[n];
        Random rnd = new Random(seed);
        int k = rnd.nextInt(size);
        entrance = switch (rnd.nextInt(4)) {
            case 0 -> k;
            case 1 -> (size - 1) * size + k;
            case 2 -> k * size;
            default -> k * size + size - 1;
        };
        prim(rnd);
        loops(rnd);
        distances();
        int far = entrance;
        for (int i = 0; i < n; i++) if (dist[i] > dist[far]) far = i;
        exit = far;
        assign(rnd, seals, shrine, bounty);
    }

    /** Этаж хозяина: span — сторона арены в клетках (1 или 3). Клетки вокруг арены пусты (null). */
    private AbyssLayout(int span) {
        cols = span + 2;
        rows = span;
        int n = cols * rows, mid = span / 2 * cols;
        doors = new int[n];
        dist = new int[n];
        rooms = new Room[n];
        entrance = mid;
        exit = mid + cols - 1;
        Arrays.fill(dist, -1);
        for (int r = 0; r < rows; r++) for (int c = 1; c <= span; c++) {
            rooms[r * cols + c] = Room.ARENA;
            dist[r * cols + c] = 1;
        }
        rooms[entrance] = Room.ENTRANCE;
        rooms[exit] = Room.EXIT;
        dist[entrance] = 0;
        dist[exit] = 2;
        doors[entrance] = E;
        doors[exit] = W;
    }

    public static AbyssLayout generate(long seed, int floor) {
        if (AbyssMath.master(floor)) return new AbyssLayout(AbyssMath.grand(floor) ? 3 : 1);
        long s = AbyssMath.mix(seed, floor);
        return new AbyssLayout(s, AbyssMath.size(floor), AbyssMath.seals(floor), AbyssMath.shrine(floor), AbyssMath.bounty(seed, floor));
    }

    public int count() {
        return rooms.length;
    }

    public int doors(int i) {
        return doors[i];
    }

    /** Что в клетке; null — ничего (только у этажа хозяина). */
    public Room room(int i) {
        return rooms[i];
    }

    public int distance(int i) {
        return dist[i];
    }

    public int entrance() {
        return entrance;
    }

    public int exit() {
        return exit;
    }

    public int col(int i) {
        return i % cols;
    }

    public int row(int i) {
        return i / cols;
    }

    public List<Integer> all(Room kind) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < rooms.length; i++) if (rooms[i] == kind) out.add(i);
        return out;
    }

    /** Соседняя клетка в сторону dir или −1 за краем. */
    public int neighbor(int i, int dir) {
        int c = col(i), r = row(i);
        return switch (dir) {
            case N -> r > 0 ? i - cols : -1;
            case S -> r < rows - 1 ? i + cols : -1;
            case E -> c < cols - 1 ? i + 1 : -1;
            case W -> c > 0 ? i - 1 : -1;
            default -> -1;
        };
    }

    public static int opposite(int dir) {
        return dir == N ? S : dir == S ? N : dir == E ? W : E;
    }

    private void connect(int a, int dir) {
        doors[a] |= dir;
        doors[neighbor(a, dir)] |= opposite(dir);
    }

    private void prim(Random rnd) {
        boolean[] seen = new boolean[doors.length];
        List<int[]> edge = new ArrayList<>();
        seen[entrance] = true;
        for (int d : DIRS) if (neighbor(entrance, d) >= 0) edge.add(new int[]{entrance, d});
        while (!edge.isEmpty()) {
            int[] e = edge.remove(rnd.nextInt(edge.size()));
            int to = neighbor(e[0], e[1]);
            if (seen[to]) continue;
            seen[to] = true;
            connect(e[0], e[1]);
            for (int d : DIRS) {
                int next = neighbor(to, d);
                if (next >= 0 && !seen[next]) edge.add(new int[]{to, d});
            }
        }
    }

    /** Каждый шестой переход — лишний: по кругу можно обойти, а не только вернуться. */
    private void loops(Random rnd) {
        List<int[]> free = new ArrayList<>();
        for (int i = 0; i < doors.length; i++) for (int d : new int[]{E, S}) if (neighbor(i, d) >= 0 && (doors[i] & d) == 0) free.add(new int[]{i, d});
        Collections.shuffle(free, rnd);
        for (int i = 0; i < Math.min(free.size(), doors.length / 6); i++) connect(free.get(i)[0], free.get(i)[1]);
    }

    private void distances() {
        Arrays.fill(dist, -1);
        ArrayDeque<Integer> queue = new ArrayDeque<>(List.of(entrance));
        dist[entrance] = 0;
        while (!queue.isEmpty()) {
            int c = queue.poll();
            for (int d : DIRS) {
                if ((doors[c] & d) == 0) continue;
                int n = neighbor(c, d);
                if (dist[n] >= 0) continue;
                dist[n] = dist[c] + 1;
                queue.add(n);
            }
        }
    }

    private void assign(Random rnd, int seals, boolean shrine, boolean bounty) {
        rooms[entrance] = Room.ENTRANCE;
        rooms[exit] = Room.EXIT;
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < rooms.length; i++) if (rooms[i] == null) free.add(i);
        // сокровищница — в самом дальнем тупике, а нет тупиков — просто далеко
        free.sort(Comparator.comparingInt((Integer i) -> Integer.bitCount(doors[i]) == 1 ? 0 : 1).thenComparingInt(i -> -dist[i]).thenComparingInt(i -> i));
        int treasures = Math.min(bounty ? 2 : 1, free.size() - seals);
        for (int i = 0; i < treasures; i++) rooms[free.remove(0)] = Room.TREASURE;
        Collections.shuffle(free, rnd);
        // печати — подальше друг от друга: каждая следующая — где до уже поставленных дальше всего
        List<Integer> placed = new ArrayList<>(List.of(entrance));
        for (int k = 0; k < seals && !free.isEmpty(); k++) {
            int best = 0, score = -1;
            for (int j = 0; j < free.size(); j++) {
                int near = Integer.MAX_VALUE, i = free.get(j);
                for (int p : placed) near = Math.min(near, Math.abs(col(i) - col(p)) + Math.abs(row(i) - row(p)));
                if (near > score) {
                    score = near;
                    best = j;
                }
            }
            int i = free.remove(best);
            rooms[i] = Room.SEAL;
            placed.add(i);
        }
        if (shrine && !free.isEmpty()) rooms[free.remove(0)] = Room.SHRINE;
        if (cols > 3 && !free.isEmpty()) rooms[free.remove(0)] = Room.MIRRORS;
        int traps = cols - 2;
        for (int i = 0; i < traps && free.size() > 1; i++) rooms[free.remove(0)] = Room.TRAP;
        for (int i : free) rooms[i] = Room.HALL;
    }
}
