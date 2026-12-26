package arcanum.machine.logic;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Узоры больших машин (п. 4.136) без классов игры. Слои снизу вверх, в слое ряды от спины к лицу, буквы слева направо для того,
 * кто смотрит машине в лицо; точка — клетка должна быть пустой. Что значат буквы — {@code MachinePattern}.
 */
public enum BuildPlan {
    /** Мраморная чаша, два точила по бокам колонны, лампа вместо цветка, воронка-лоток спереди. */
    MILLSTONES(new String[][]{{"aba", "bsb", "aha"}, {"...", "gcg", "..."}, {"...", ".l.", "..."}}),
    /** Кирпичный под с плавильной печью, купол из чародейской черепицы, внутри жар и котёл, сверху медная труба с дымарём. */
    FURNACE(new String[][]{{"dbd", "bmb", "dfd"}, {".r.", "rkr", ".t."}, {"...", ".c.", "..."}, {"...", ".p.", "..."}}),
    /** Стол с механизмом, поршни-руки, за ними два столба из волшебного дерева и моток шерсти, спереди пюпитр. */
    ASSEMBLY(new String[][]{{"dwd", "wsw", "dnd"}, {"o.o", "ixi", "..."}, {"oyo", "...", "..."}}),
    /** Колодец с водой, стоячие камни, за ним мраморная мачта, над водой каменный отвес под самоцветной глыбой. */
    CALLER(new String[][]{{"ebe", "bvb", "eqe"}, {".p.", "jrj", "..."}, {".u.", ".z.", "..."}}),
    /** Грядка живой почвы между снопами, лоток-воронка, мраморная мачта с плетнём, на ней камнерез вместо серпов. */
    REAPER(new String[][]{{"tbt", "lcl", "bhb"}, {"...", "fpf", "..."}, {"...", ".k.", "..."}});

    /** Такты, за которые блоки складываются внутрь, пока машина ещё не начала расти. */
    public static final int MERGE = 22;
    /** Сколько летит один блок. */
    public static final float FLIGHT = 15f;
    private static final char EMPTY = '.';

    private final String[][] layers;

    BuildPlan(String[][] layers) {
        this.layers = layers;
    }

    public int height() {
        return layers.length;
    }

    /** Буква клетки: x от −1 до 1 (вправо), y от 0, z от 0 (лицо) до 2 (спина). */
    public char at(int x, int y, int z) {
        return layers[y][2 - z].charAt(x + 1);
    }

    public boolean solid(int x, int y, int z) {
        return at(x, y, z) != EMPTY;
    }

    /** Номер клетки в списках: слой, ряд от лица, слева направо. */
    public static int index(int x, int y, int z) {
        return (y * 3 + z) * 3 + x + 1;
    }

    public int cells() {
        return height() * 9;
    }

    /** Каких букв сколько, в порядке появления снизу вверх. */
    public Map<Character, Integer> count() {
        Map<Character, Integer> out = new LinkedHashMap<>();
        for (int y = 0; y < height(); y++) for (int z = 0; z < 3; z++) for (int x = -1; x <= 1; x++) if (solid(x, y, z)) out.merge(at(x, y, z), 1, Integer::sum);
        return out;
    }

    public int blocks() {
        return count().values().stream().mapToInt(Integer::intValue).sum();
    }

    /** На каком такте после удара блок срывается с места: снизу вверх, середина раньше углов. */
    public static float start(int x, int y, int z) {
        return 2.5f + 5.5f * y + 2.2f * (Math.abs(x) + Math.abs(z - 1));
    }

    /** Полёт блока 0…1 на такте age после удара (0 — ещё стоит, 1 — ушёл в машину). */
    public static float flight(float age, int x, int y, int z) {
        return Math.max(0f, Math.min(1f, (age - start(x, y, z)) / FLIGHT));
    }

    /** Когда улетит последний блок самой высокой машины. */
    public static float last() {
        return start(1, 3, 0) + FLIGHT;
    }
}
