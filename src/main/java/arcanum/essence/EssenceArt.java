package arcanum.essence;

import java.util.List;

/**
 * Где в атласе знаков лежит иконка эссенции (веха «Арт», п. 4.33). Порядок — как в {@code tools/GenAssets.java};
 * последняя клетка — «неизвестная эссенция». Тот же атлас — шрифт {@code arcanum:essences}: клетка i — символ U+E000+i.
 * Эссенции из чужих data-pack'ов знака не имеют и рисуются цветным квадратом.
 */
public final class EssenceArt {
    private EssenceArt() {}

    public static final List<String> ORDER = List.of(
            "ignis", "aqua", "terra", "ventus", "ordo", "chaos",
            "vita", "lux", "gelum", "saxum", "motus", "vacuum", "venenum", "potentia", "cinis", "vapor", "pulvis", "tempestas",
            "herba", "bestia", "metallum", "vitrum", "mors", "umbra", "mens", "machina", "fames", "tutela", "telum", "iter", "magia",
            "homo", "faber", "anima", "larva", "corruptio", "alienum", "tempus", "avaritia", "sensus", "esca", "pannus");

    public static final int UNKNOWN = ORDER.size();
    public static final int CELL = 9, COLUMNS = 8;
    public static final int ROWS = (UNKNOWN + 1 + COLUMNS - 1) / COLUMNS;
    public static final char FIRST_CHAR = '';

    /** Клетка атласа для эссенции {@code namespace:path} или −1, если своего знака нет. */
    public static int index(String namespace, String path) {
        return namespace.equals("arcanum") ? ORDER.indexOf(path) : -1;
    }

    public static char glyph(int index) {
        return (char) (FIRST_CHAR + index);
    }
}
