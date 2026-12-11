package arcanum.underside.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Планировка лабиринта Изнанки (18.2): сетка 9×9 комнат, случайное остовное дерево по алгоритму Прима и ещё 15 %
 * переходов для петель. Вход — комната на южном краю, арена босса — самая дальняя от входа. Без классов Minecraft:
 * одна и та же планировка по зерну получается и при генерации, и при поиске входа.
 */
public final class LabyrinthLayout {
    public static final int SIZE = 9;
    public static final double LOOPS = 0.15;
    public static final int N = 1, E = 2, S = 4, W = 8;
    /** Сколько комнат каждого особого типа (остальные — коридоры и развилки по числу дверей). */
    public static final int TREASURIES = 3, PUZZLES = 3, TRAPS = 8, HALLS = 6;

    /** Головоломки 18.4: в каждом лабиринте по одной каждого вида. */
    public enum Puzzle { SILENCE, LOCK, MIRRORS }

    /** Босс арены (19.2–19.3): половина лабиринтов — Матерь Слизи, половина — Безмолвный Хор. */
    /** Босс арены: дочь Матери Слизи (п. 4.82; номер прежней Матери — чтобы планировки не поменялись) или Хор. */
    public enum Boss { DAUGHTER, CHOIR }

    public enum Room {
        ENTRANCE("entrance"), CORRIDOR("corridor"), FORK("fork"), HALL("hall"), TRAP("trap"),
        TREASURY("treasury"), PUZZLE("puzzle"), BOSS("boss");

        public final String id;

        Room(String id) {
            this.id = id;
        }

        public static Room byId(String id) {
            for (Room r : values()) if (r.id.equals(id)) return r;
            return CORRIDOR;
        }
    }

    private final int[] doors = new int[SIZE * SIZE];
    private final Room[] rooms = new Room[SIZE * SIZE];
    private final int[] dist = new int[SIZE * SIZE];
    private final int entrance;
    private final int boss;
    private final int extraEdges;
    private final Puzzle[] puzzles = new Puzzle[SIZE * SIZE];
    private final Boss bossKind;

    private LabyrinthLayout(long seed) {
        Random rnd = new Random(seed);
        entrance = index(2 + rnd.nextInt(SIZE - 4), SIZE - 1);
        prim(rnd);
        extraEdges = loops(rnd);
        distances();
        int far = entrance;
        for (int i = 0; i < dist.length; i++) if (dist[i] > dist[far]) far = i;
        boss = far;
        assign(rnd);
        // После раздачи комнат — чтобы виды головоломок и босс не сдвигали остальную планировку.
        List<Puzzle> kinds = new ArrayList<>(List.of(Puzzle.values()));
        Collections.shuffle(kinds, rnd);
        int k = 0;
        for (int i = 0; i < rooms.length; i++) if (rooms[i] == Room.PUZZLE) puzzles[i] = kinds.get(k++ % kinds.size());
        bossKind = Boss.values()[rnd.nextInt(Boss.values().length)];
    }

    public static LabyrinthLayout generate(long seed) {
        return new LabyrinthLayout(seed);
    }

    public static int index(int col, int row) {
        return row * SIZE + col;
    }

    public static int col(int index) {
        return index % SIZE;
    }

    public static int row(int index) {
        return index / SIZE;
    }

    public int doors(int index) {
        return doors[index];
    }

    public Room room(int index) {
        return rooms[index];
    }

    public int distance(int index) {
        return dist[index];
    }

    public int entrance() {
        return entrance;
    }

    public int boss() {
        return boss;
    }

    public int extraEdges() {
        return extraEdges;
    }

    /** Вид головоломки в комнате-головоломке; null у остальных комнат. */
    public Puzzle puzzle(int index) {
        return puzzles[index];
    }

    public Boss bossKind() {
        return bossKind;
    }

    public static int degree(int doors) {
        return Integer.bitCount(doors);
    }

    /** Соседняя клетка через дверь dir или −1 за краем. */
    public static int neighbor(int index, int dir) {
        int c = col(index), r = row(index);
        return switch (dir) {
            case N -> r > 0 ? index(c, r - 1) : -1;
            case S -> r < SIZE - 1 ? index(c, r + 1) : -1;
            case E -> c < SIZE - 1 ? index(c + 1, r) : -1;
            case W -> c > 0 ? index(c - 1, r) : -1;
            default -> -1;
        };
    }

    public static int opposite(int dir) {
        return switch (dir) {
            case N -> S;
            case S -> N;
            case E -> W;
            default -> E;
        };
    }

    private static final int[] DIRS = {N, E, S, W};

    private void connect(int a, int dir) {
        int b = neighbor(a, dir);
        doors[a] |= dir;
        doors[b] |= opposite(dir);
    }

    /** Случайный Прим: из входа, каждый раз — случайное ребро от посещённой клетки к новой. */
    private void prim(Random rnd) {
        boolean[] seen = new boolean[SIZE * SIZE];
        List<int[]> frontier = new ArrayList<>();
        seen[entrance] = true;
        for (int d : DIRS) if (neighbor(entrance, d) >= 0) frontier.add(new int[]{entrance, d});
        while (!frontier.isEmpty()) {
            int[] edge = frontier.remove(rnd.nextInt(frontier.size()));
            int to = neighbor(edge[0], edge[1]);
            if (seen[to]) continue;
            seen[to] = true;
            connect(edge[0], edge[1]);
            for (int d : DIRS) {
                int n = neighbor(to, d);
                if (n >= 0 && !seen[n]) frontier.add(new int[]{to, d});
            }
        }
    }

    /** 15 % от числа рёбер дерева — новые двери между соседями, ещё не соединёнными. */
    private int loops(Random rnd) {
        List<int[]> candidates = new ArrayList<>();
        for (int i = 0; i < SIZE * SIZE; i++) {
            for (int d : new int[]{E, S}) {
                if (neighbor(i, d) >= 0 && (doors[i] & d) == 0) candidates.add(new int[]{i, d});
            }
        }
        Collections.shuffle(candidates, rnd);
        int want = (int) Math.round(LOOPS * (SIZE * SIZE - 1));
        int added = 0;
        for (int[] c : candidates) {
            if (added >= want) break;
            connect(c[0], c[1]);
            added++;
        }
        return added;
    }

    private void distances() {
        Arrays.fill(dist, -1);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        dist[entrance] = 0;
        queue.add(entrance);
        while (!queue.isEmpty()) {
            int c = queue.poll();
            for (int d : DIRS) {
                if ((doors[c] & d) == 0) continue;
                int n = neighbor(c, d);
                if (dist[n] < 0) {
                    dist[n] = dist[c] + 1;
                    queue.add(n);
                }
            }
        }
    }

    /**
     * Сокровищницы — в самых дальних тупиках, головоломки — дальше трети пути, ловушки — в проходных комнатах,
     * залы — где угодно; остальное по числу дверей: 3–4 — развилка, иначе коридор.
     */
    private void assign(Random rnd) {
        rooms[entrance] = Room.ENTRANCE;
        rooms[boss] = Room.BOSS;
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < rooms.length; i++) if (rooms[i] == null) free.add(i);

        List<Integer> deadEnds = new ArrayList<>(free.stream().filter(i -> degree(doors[i]) == 1).toList());
        deadEnds.sort(Comparator.comparingInt((Integer i) -> -dist[i]).thenComparingInt(i -> i));
        take(free, deadEnds, Room.TREASURY, TREASURIES);
        if (count(Room.TREASURY) < TREASURIES) take(free, shuffled(free, rnd), Room.TREASURY, TREASURIES - count(Room.TREASURY));

        int maxDist = dist[boss];
        take(free, shuffled(free.stream().filter(i -> dist[i] * 3 >= maxDist).toList(), rnd), Room.PUZZLE, PUZZLES);
        take(free, shuffled(free.stream().filter(i -> degree(doors[i]) == 2).toList(), rnd), Room.TRAP, TRAPS);
        take(free, shuffled(free, rnd), Room.HALL, HALLS);
        for (int i : free) rooms[i] = degree(doors[i]) >= 3 ? Room.FORK : Room.CORRIDOR;
    }

    private static List<Integer> shuffled(List<Integer> list, Random rnd) {
        List<Integer> out = new ArrayList<>(list);
        Collections.shuffle(out, rnd);
        return out;
    }

    private void take(List<Integer> free, List<Integer> from, Room type, int amount) {
        int taken = 0;
        for (int i : from) {
            if (taken >= amount) break;
            if (rooms[i] != null) continue;
            rooms[i] = type;
            free.remove(Integer.valueOf(i));
            taken++;
        }
    }

    public int count(Room type) {
        int n = 0;
        for (Room r : rooms) if (r == type) n++;
        return n;
    }
}
