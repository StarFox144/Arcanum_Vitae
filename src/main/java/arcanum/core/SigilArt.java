package arcanum.core;

import java.util.Map;
import java.util.TreeMap;

/**
 * Чем печать показывает себя в мире (п. 4.131): стихия каждой печати, её цвет и имена рисунков {@code textures/particle/sigil}
 * (рисует {@code tools/GenSigilFx.py}). Без классов игры — по этому списку проверяет рисунки обычный модульный тест.
 */
public final class SigilArt {
    private SigilArt() {}

    /** Что показать: печать сорвалась с навершия; подействовала; закончилась; задела кого-то рядом (или отбила). */
    public static final int CAST = 0, ACT = 1, END = 2, SIDE = 3;

    public enum Element {
        FIRE(0xFF8A30), FROST(0xBFEFFF), STORM(0xA8D0FF), WIND(0xC8F8E4), STONE(0xC89A60), GOLD(0xFFD25A),
        LIFE(0x9CF07A), VOID(0xA066F0), BLOOD(0xE03A4C), LIGHT(0xFFF2B8), ETHER(0x7FE0FF);

        public final int color;

        Element(int color) {
            this.color = color;
        }

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Кадров у каждой вспышки, течения и осколка стихии. */
    public static final int POPS = 7, FLOWS = 2, BITS = 3;

    /** Рисунки на земле и на стенах: имя → сколько кадров. */
    public static final Map<String, Integer> MARKS = new TreeMap<>(Map.ofEntries(
            Map.entry("scorch", 4), Map.entry("warn", 4), Map.entry("frost", 3), Map.entry("fork", 3), Map.entry("crack", 4),
            Map.entry("meadow", 3), Map.entry("whirl", 1), Map.entry("ring", 1), Map.entry("gale", 1), Map.entry("pulse", 1), Map.entry("bound", 1), Map.entry("loop", 1),
            Map.entry("fold", 3), Map.entry("dust", 1)));

    /** Прочие мультики: имя → сколько кадров. */
    public static final Map<String, Integer> FLIPS = new TreeMap<>(Map.of("tear", 6, "fold", 7, "orb", 4, "ball", 4, "sprout", 6, "blade", 2));

    /** Стихия печати по её id; null — печати нет. */
    public static Element of(String sigil) {
        return switch (sigil) {
            case "spark", "meteor" -> Element.FIRE;
            case "stasis", "frost_lance" -> Element.FROST;
            case "chain_lightning" -> Element.STORM;
            case "gust", "wind_step", "wind_blades", "levitate" -> Element.WIND;
            case "raise", "stone_spikes", "quake" -> Element.STONE;
            case "exchange", "ore_sense" -> Element.GOLD;
            case "mend", "growth" -> Element.LIFE;
            case "rift", "transfer", "vortex" -> Element.VOID;
            case "drain" -> Element.BLOOD;
            case "lantern" -> Element.LIGHT;
            case "ward", "ether_bridge" -> Element.ETHER;
            default -> null;
        };
    }
}
