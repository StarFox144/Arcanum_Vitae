package arcanum.garden.logic;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** Комната теплицы (п. 4.143) без Minecraft: заливка воздуха от светоча; замкнута ли она и сколько в крыше стекла. */
public final class RoomScan {
    private RoomScan() {}

    public enum Cell { OPEN, WALL, GLASS }

    @FunctionalInterface
    public interface World {
        Cell at(int x, int y, int z);
    }

    /** Больше — уже не теплица, а улица; меньше — сундук. */
    public static final int MAX = 2400, MIN = 12;
    /** Какой доле крыши быть стеклянной. */
    public static final double GLASS = 0.5;

    public enum Verdict { FINE, OPEN, SMALL, DARK }

    /** Клетки воздуха — смещения от светоча, упакованные {@link #pack}. */
    public record Room(Verdict verdict, Set<Integer> air, double glass) {}

    public static int pack(int x, int y, int z) {
        return (x + 512) << 20 | (y + 512) << 10 | (z + 512);
    }

    public static int[] unpack(int p) {
        return new int[]{(p >> 20 & 1023) - 512, (p >> 10 & 1023) - 512, (p & 1023) - 512};
    }

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    public static Room scan(World world) {
        Set<Integer> air = new HashSet<>();
        ArrayDeque<Integer> next = new ArrayDeque<>();
        int start = pack(0, 0, 0), roof = 0, glass = 0;
        air.add(start);
        next.add(start);
        while (!next.isEmpty()) {
            int[] c = unpack(next.poll());
            for (int[] d : SIDES) {
                int x = c[0] + d[0], y = c[1] + d[1], z = c[2] + d[2];
                Cell kind = world.at(x, y, z);
                if (kind == Cell.OPEN) {
                    if (air.size() >= MAX) return new Room(Verdict.OPEN, Set.of(), 0);
                    if (air.add(pack(x, y, z))) next.add(pack(x, y, z));
                } else if (d[1] == 1) {
                    roof++;
                    if (kind == Cell.GLASS) glass++;
                }
            }
        }
        double share = roof == 0 ? 0 : glass / (double) roof;
        return new Room(air.size() < MIN ? Verdict.SMALL : share < GLASS ? Verdict.DARK : Verdict.FINE, air, share);
    }
}
