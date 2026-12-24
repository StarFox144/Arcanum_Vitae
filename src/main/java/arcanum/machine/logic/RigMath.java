package arcanum.machine.logic;

/** Счёт Рудного зова (п. 4.134) без классов игры: цена и время руды по её крепости и глубине, обход слоёв, подъём глыбы. */
public final class RigMath {
    private RigMath() {}

    /** Полуширина слышимого квадрата в блоках: 25 на 25 вокруг колодца. */
    public static final int RADIUS = 12;
    /** Сколько тактов отдыхать, когда вся порода уже обойдена. */
    public static final int REST = 1200;
    /** С какой доли работы глыба показывается из колодца. */
    public static final float RISE = 0.55f;

    /** Эфир за глыбу: железо 2, в глубинном сланце 2.5, древние обломки 11. */
    public static float cost(float hardness) {
        return Math.round((1f + Math.max(0f, Math.min(60f, hardness)) / 3f) * 10f) / 10f;
    }

    /** Время: чем крепче и глубже, тем дольше. */
    public static int time(float hardness, int depth) {
        return 80 + Math.round(8 * Math.max(0f, Math.min(60f, hardness))) + Math.max(0, Math.min(320, depth)) / 2;
    }

    /** Квадратов в одном слое. */
    public static int cells() {
        int w = 2 * RADIUS + 1;
        return w * w;
    }

    /** i-я клетка слоя, от середины к краям по квадратным кольцам: {dx, dz}. Ближняя руда идёт первой. */
    public static int[] cell(int i) {
        if (i == 0) return new int[]{0, 0};
        int r = (int) Math.ceil((Math.sqrt(i + 1) - 1) / 2);
        int side = 2 * r, k = i - (2 * r - 1) * (2 * r - 1), s = k / side, t = k % side;
        return switch (s) {
            case 0 -> new int[]{-r + t, -r};
            case 1 -> new int[]{r, -r + t};
            case 2 -> new int[]{r - t, r};
            default -> new int[]{-r, r - t};
        };
    }

    /** Высота глыбы над дном колодца, 0…1, при доле работы k: сперва её не видно, потом она всплывает и замирает наверху. */
    public static float rise(float k) {
        float t = Math.max(0f, Math.min(1f, (k - RISE) / (0.94f - RISE)));
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    // ---------- образцы: из чего эта руда ----------

    private static final String[] CUT_FRONT = {"deepslate_", "nether_", "raw_", "crushed_"}, CUT_BACK = {"_ore", "_ingot", "_nugget", "_fragment", "_lazuli", "_dust", "_shard", "_stone"};
    private static final java.util.Set<String> KINDS = java.util.Set.of("ores", "raw_materials", "ingots", "gems", "dusts", "nuggets");

    /** Имя вещества из имени предмета: deepslate_iron_ore, raw_iron и iron_ingot → iron. */
    public static String matter(String path) {
        for (String s : CUT_FRONT) if (path.startsWith(s) && path.length() > s.length()) path = path.substring(s.length());
        for (String s : CUT_BACK) if (path.endsWith(s) && path.length() > s.length()) path = path.substring(0, path.length() - s.length());
        return path.equals("quicksilver") ? "mercury" : path;
    }

    /** Имя вещества из общей метки: ores/iron, ingots/iron → iron; для прочих меток — null. */
    public static String matterOfTag(String path) {
        int cut = path.indexOf('/');
        return cut > 0 && KINDS.contains(path.substring(0, cut)) ? path.substring(cut + 1) : null;
    }
}
