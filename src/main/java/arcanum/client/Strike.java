package arcanum.client;

/**
 * Удары оружием (п. 4.129): у каждого вида оружия — своя серия приёмов. Каждый приём — ключевые кадры в двух видах:
 * <ul>
 *   <li><b>первое лицо</b>: ход, сдвиг x (к центру экрана — минус), y, z (от камеры — минус), поворот вокруг вертикали
 *       (°, &lt; 0 — остриём вправо), крен в плоскости экрана (°, &gt; 0 — клинок ложится влево), наклон вперёд
 *       (°, &lt; 0 — остриём от камеры);</li>
 *   <li><b>третье лицо</b>: ход, добавка к руке x (&lt; 0 — вверх), y (&lt; 0 — к середине тела), z, наклон оружия в кулаке
 *       (рад, &lt; 0 — остриём вперёд вдоль руки), вес второй руки на рукояти 0…1.</li>
 * </ul>
 * Между кадрами — гладкий сплайн ({@link HandAnimations#spline}); первый и последний кадры — поза покоя (их не пишут; у
 * вращений последний — целый оборот). Просмотр без игры: {@code python tools/strike_sheet.py out.png [УДАР …]}.
 */
enum Strike {
    /** Ванильный взмах: кирка, лопата и добыча блоков любым оружием. */
    TOOL(6, Sound.NONE, null, "", ""),
    /** Ванильная дуга чуть шире — запасной удар. */
    SLASH(8, Sound.LIGHT, arc(35, 1, 0.75f, 1, 3), "", ".22 -1.9 .3 .15 0 0 | .48 -.9 -.4 0 -.3 0 | .64 -.3 -.7 0 -.6 0"),

    // ---------- клеймор Эфирной стали: широко и тяжело, двумя руками ----------
    HEW(11, Sound.HEAVY, arc(35, 1, 0.9f, 2, 4),
            ".26 -.04 .24 -.12 -14 -16 6 | .5 -.4 .12 -.28 8 50 -48 | .66 -.62 -.06 -.18 22 78 -52",
            ".26 -2.2 .35 .2 -.2 .6 | .5 -.9 -.5 0 -.4 1 | .66 -.25 -.8 0 -.8 .8"),
    RISE(10, Sound.HEAVY, arc(-35, -1, 0.85f, 2, 4),
            ".24 -.5 .06 -.1 20 70 -44 | .5 -.22 .14 -.28 -2 16 -44 | .68 0 .3 -.16 -20 -24 -4",
            ".24 .15 -.8 0 -.9 .6 | .52 -1.2 -.15 0 -.4 1 | .68 -2.1 .45 .2 .1 .5"),
    SWEEP(8, Sound.LIGHT, arc(6, 1, 0.8f, 1, 3),
            ".18 .16 .12 .02 -30 46 0 | .45 -.32 .1 -.14 0 54 0 | .62 -.72 .1 -.2 30 62 -22 | .82 -.36 .04 -.2 12 30 -26",
            ".2 -.9 .8 .1 -.9 .4 | .45 -1.15 -.1 0 -1.3 .8 | .64 -.95 -1 0 -1.2 .6"),
    CLEAVE(13, Sound.HEAVY, arc(90, 1, 0.95f, 4, 3),
            ".34 -.16 .3 -.1 0 -4 10 | .54 -.3 -.12 -.32 0 4 -98 | .7 -.3 -.15 -.28 0 4 -92",
            ".34 -2.7 -.15 0 0 1 | .54 -.7 -.3 0 -.6 1 | .7 -.6 -.3 0 -.7 1"),

    // ---------- пустотная катана: выхват и быстрые росчерки ----------
    DRAW(7, Sound.LIGHT, arc(4, -1, 0.85f, 1, 3),
            ".18 -.56 .1 -.06 56 40 -50 | .44 -.16 .06 -.28 2 12 -74 | .62 .1 .1 -.14 -44 -12 -62",
            ".18 -.5 -1.1 0 -.7 .3 | .44 -1.1 -.1 0 -1.3 0 | .62 -1.15 .8 .15 -1.2 0"),
    KESA(6, Sound.LIGHT, arc(42, 1, 0.8f, 1, 3),
            ".2 -.06 .22 -.08 -12 -14 2 | .46 -.36 .1 -.28 6 44 -58 | .64 -.56 -.02 -.18 18 68 -54",
            ".2 -2 .3 .15 0 0 | .46 -.9 -.4 0 -.5 0 | .62 -.25 -.75 0 -.8 0"),
    RETURN(6, Sound.LIGHT, arc(-40, -1, 0.8f, 1, 3),
            ".2 -.5 .08 -.1 22 68 -46 | .46 -.16 .06 -.26 -4 12 -58 | .64 .08 .18 -.12 -26 -24 -24",
            ".2 .1 -.7 0 -.8 0 | .46 -1.2 -.1 0 -.5 0 | .62 -1.9 .5 .2 -.1 0"),
    SPLIT(10, Sound.LIGHT, arc(90, 1, 1f, 3, 2),
            ".26 -.24 .22 -.1 0 -2 6 | .42 -.26 .25 -.1 0 -2 10 | .56 -.34 -.08 -.38 0 2 -100 | .74 -.34 -.1 -.36 0 2 -96",
            ".26 -2.5 -.1 0 0 .8 | .42 -2.6 -.1 0 0 .8 | .56 -.75 -.25 0 -.9 1 | .74 -.7 -.25 0 -.9 1"),

    // ---------- лунный меч: дуги полумесяцем и колесо ----------
    CRESCENT(8, Sound.LIGHT, arc(14, 1, 0.9f, 1, 4),
            ".2 0 .06 -.06 -34 -28 -30 | .42 -.2 .2 -.24 0 20 -50 | .64 -.68 .12 -.14 32 74 -34",
            ".2 -.7 .8 .2 -.7 0 | .42 -1.6 .05 .1 -.8 0 | .62 -.9 -.95 0 -1 0"),
    CRESCENT_BACK(8, Sound.LIGHT, arc(14, -1, 0.9f, 1, 4),
            ".2 -.62 .1 -.06 34 72 -34 | .44 -.2 .2 -.24 0 14 -50 | .64 0 .08 -.12 -36 -34 -30",
            ".2 -.7 -1 0 -.8 0 | .44 -1.6 -.1 0 -.8 0 | .64 -.9 .8 .2 -.9 0"),
    MOON_WHEEL(12, Sound.LIGHT, spin(20, 1, 0.75f, 1, 3),
            ".14 -.24 .08 -.2 0 -20 -24 | .42 -.36 .14 -.34 0 -170 -34 | .7 -.32 .1 -.3 0 -318 -28 | 1 0 0 0 0 -360 0",
            ".14 -1 -.2 0 -.4 0 | .72 -1.15 -.3 0 -5.7 0 | 1 0 0 0 -6.2832 0"),

    // ---------- крис: уколы и короткие порезы ----------
    STAB(6, Sound.PIERCE, pierce(1.5f, 1),
            ".22 .02 -.03 .08 0 0 -10 | .46 -.1 .05 -.42 0 0 -38 | .62 -.1 .05 -.4 0 0 -36",
            ".22 .5 .15 0 .1 0 | .44 -1.15 -.25 0 -1.45 0 | .6 -1.1 -.25 0 -1.4 0"),
    BACKHAND(6, Sound.LIGHT, arc(-8, -1, 0.6f, 1, 3),
            ".22 -.44 0 -.04 46 40 -40 | .5 -.12 .06 -.28 -2 4 -68 | .68 .08 .04 -.12 -38 -18 -50",
            ".22 -.8 -1 0 -.8 0 | .5 -1.15 0 0 -1.2 0 | .66 -1 .7 .1 -1.1 0"),
    TWIN(9, Sound.PIERCE, pierce(1.5f, 1, 4),
            ".12 .03 -.02 .06 0 0 -8 | .28 -.06 .08 -.36 8 0 -40 | .42 -.02 0 -.06 0 0 -18 | .62 -.18 0 -.48 -8 0 -42 | .74 -.18 0 -.46 -8 0 -40",
            ".12 .35 .1 0 .1 0 | .28 -1.1 -.1 0 -1.4 0 | .42 -.2 .1 0 -.4 0 | .62 -1.2 -.35 0 -1.5 0 | .76 -1.15 -.35 0 -1.45 0"),

    // ---------- копьё: выпады и широкий взмах древком ----------
    THRUST(10, Sound.PIERCE, pierce(3f, 2),
            ".22 .02 -.03 .12 0 0 -16 | .46 -.12 .06 -.6 0 0 -56 | .62 -.12 .06 -.57 0 0 -53",
            ".24 .6 .1 0 .2 .5 | .46 -1.15 -.3 0 -1.5 1 | .64 -1.1 -.3 0 -1.45 1"),
    LOW_THRUST(10, Sound.PIERCE, pierce(3f, 2),
            ".24 .06 -.2 .1 -6 14 -56 | .5 -.24 .1 -.56 5 0 -50 | .64 -.24 .1 -.53 5 0 -48",
            ".24 .7 .1 0 -.1 .5 | .5 -1 -.3 0 -1 1 | .64 -1 -.3 0 -.95 1"),
    POLE_SWEEP(12, Sound.HEAVY, arc(5, 1, 1.35f, 2, 4),
            ".24 .18 .02 .02 -46 -10 -50 | .48 -.24 .06 -.28 2 8 -72 | .66 -.52 .04 -.12 48 20 -58",
            ".24 -.7 .95 .15 -1 .5 | .48 -1 -.1 0 -1.3 1 | .66 -.8 -1.05 0 -1.2 1"),
    SKEWER(11, Sound.PIERCE, pierce(2.6f, 3),
            ".32 -.12 .34 -.06 0 0 -62 | .54 -.26 .02 -.5 2 0 -104 | .7 -.26 0 -.48 2 0 -101",
            ".32 -2.3 0 0 -2.9 .8 | .54 -.9 -.25 0 -2.1 1 | .7 -.85 -.25 0 -2 1"),

    // ---------- коса: жатва в обе стороны и крюк на себя ----------
    REAP(12, Sound.HEAVY, arc(10, 1, 1.3f, 2, 4),
            ".2 .24 .08 .04 -36 52 0 | .46 -.36 -.02 -.16 0 62 0 | .64 -.86 .02 -.18 36 66 -16 | .84 -.42 0 -.2 14 32 -24",
            ".22 -.6 .95 .2 -.9 .8 | .46 -.9 0 0 -1.2 1 | .66 -.7 -1.1 0 -1.1 1"),
    REAP_BACK(12, Sound.HEAVY, arc(8, -1, 1.3f, 2, 4),
            ".22 -.78 .08 -.08 38 62 -8 | .48 -.26 .02 -.24 0 46 -34 | .66 .16 .06 -.1 -40 2 -26",
            ".22 -.6 -1.1 0 -1 1 | .48 -.9 -.1 0 -1.2 1 | .66 -.7 .95 .2 -1 .6"),
    HOOK(13, Sound.HEAVY, arc(90, 1, 1.1f, 3, 4),
            ".3 -.14 .26 -.16 0 -6 4 | .5 -.3 .02 -.46 0 2 -84 | .72 -.24 -.14 -.08 0 4 -72",
            ".3 -2.5 0 .05 -.2 1 | .5 -1.1 -.2 0 -1 1 | .72 -.3 -.2 0 -.6 1"),

    // ---------- молот: сверху, сбоку и снизу ----------
    SLAM(14, Sound.HEAVY, arc(90, 1, 0.95f, 4, 4),
            ".34 -.1 .18 -.12 0 8 12 | .58 -.12 -.18 -.28 0 -8 -108 | .72 -.1 -.15 -.24 0 -6 -100",
            ".34 -2.8 -.1 0 .1 1 | .58 -.45 -.3 0 -.7 1 | .74 -.4 -.3 0 -.75 1"),
    SMASH(14, Sound.HEAVY, arc(8, 1, 1f, 4, 4),
            ".3 -.02 .16 -.14 -26 -18 -8 | .56 -.36 .1 -.32 6 46 -54 | .72 -.64 .02 -.22 30 68 -50 | .88 -.24 .02 -.18 10 26 -30",
            ".34 -.8 1 .15 -.8 .5 | .56 -1.1 -.2 0 -1.3 1 | .72 -.9 -1 0 -1.2 1"),
    UPPERCUT(13, Sound.HEAVY, arc(-90, 1, 0.9f, 3, 4),
            ".3 0 -.34 0 0 -6 -84 | .56 -.28 .1 -.34 4 0 -46 | .72 -.24 .3 -.2 8 -4 -10",
            ".3 .5 -.1 0 -.6 1 | .56 -1.3 -.25 0 -.7 1 | .72 -2.4 -.2 0 -.1 .8"),

    // ---------- глефа Порога ----------
    TWIRL(13, Sound.HEAVY, spin(20, -1, 1.05f, 1, 3),
            ".12 -.24 .1 -.24 0 20 -30 | .4 -.4 .16 -.42 0 168 -44 | .7 -.36 .12 -.36 0 318 -36 | 1 0 0 0 0 360 0",
            ".12 -.9 -.2 0 .3 1 | .72 -1.1 -.3 0 5.7 1 | 1 0 0 0 6.2832 0"),

    // ---------- студенистый хлыст ----------
    LASH(7, Sound.WHIP, arc(40, 1, 1.45f, 1, 3),
            ".2 -.08 .24 -.1 -14 -18 6 | .46 -.36 .12 -.28 8 42 -58 | .64 -.54 0 -.18 18 62 -54",
            ".2 -2.1 .4 .2 .2 0 | .44 -1.1 -.3 0 -.9 0 | .62 -.6 -.7 0 -1 0"),
    LASH_BACK(7, Sound.WHIP, arc(-22, -1, 1.45f, 1, 3),
            ".2 -.54 .06 -.06 30 66 -40 | .46 -.18 .08 -.26 0 12 -62 | .64 .1 .12 -.12 -34 -22 -40",
            ".2 -.5 -.9 0 -.5 0 | .46 -1.3 0 0 -1 0 | .64 -1.5 .7 .2 -.8 0"),
    CRACK(9, Sound.WHIP, arc(80, 1, 1.5f, 2, 2),
            ".34 -.1 .24 -.12 0 -10 8 | .5 -.3 .02 -.44 0 2 -88 | .6 -.3 .08 -.34 0 2 -66 | .72 -.26 .04 -.3 0 0 -58",
            ".34 -2.7 0 .1 .3 0 | .5 -1.1 -.2 0 -1.3 0 | .62 -1.4 -.2 0 -1 0"),

    // ---------- набатный кистень: раскрутить над головой и обрушить ----------
    WHIRL(15, Sound.CHAIN, arc(90, 1, 1f, 5, 3),
            ".14 -.1 .22 -.12 -12 -16 0 | .27 -.34 .28 -.22 10 18 -14 | .4 -.14 .3 -.12 -14 -20 0 | .6 -.3 -.1 -.36 0 2 -100 | .74 -.28 -.08 -.32 0 2 -92",
            ".14 -2.3 .2 .2 .1 0 | .27 -2.6 -.3 0 .1 0 | .4 -2.3 .25 .2 .1 0 | .6 -.6 -.3 0 -.7 .8 | .75 -.5 -.3 0 -.7 .8"),

    // ---------- рапира Ткача ----------
    LUNGE(9, Sound.PIERCE, pierce(2.6f, 2),
            ".2 .03 -.04 .1 0 0 -24 | .42 -.24 .08 -.66 3 0 -60 | .6 -.24 .08 -.62 3 0 -58",
            ".2 .7 .15 0 .2 0 | .42 -1.25 -.3 0 -1.6 0 | .6 -1.2 -.3 0 -1.55 0"),
    FLICK(7, Sound.LIGHT, arc(30, -1, 0.5f, 1, 3),
            ".2 -.2 .04 -.14 20 24 -42 | .4 -.12 .12 -.22 -20 -14 -48 | .62 -.18 .04 -.34 6 2 -58",
            ".2 -.6 -.5 0 -.6 0 | .4 -.9 .3 .1 -.9 0 | .6 -1 -.1 0 -1.2 0"),

    // ---------- топоры ----------
    CHOP(10, Sound.HEAVY, arc(90, 1, 0.8f, 2, 3),
            ".24 -.08 .12 -.14 0 8 4 | .52 -.12 -.12 -.22 0 -8 -96 | .64 -.1 -.1 -.2 0 -6 -88",
            ".26 -2.4 0 .1 0 .6 | .52 -.6 -.25 0 -.6 .8 | .66 -.55 -.25 0 -.6 .8"),
    HACK(10, Sound.HEAVY, arc(50, 1, 0.8f, 2, 3),
            ".26 -.06 .24 -.12 -18 -18 4 | .52 -.38 .08 -.28 8 42 -66 | .66 -.46 0 -.22 12 48 -62",
            ".26 -1.7 .8 .25 -.3 0 | .52 -.8 -.5 0 -.7 .6 | .66 -.6 -.6 0 -.8 .6");

    /** Звук взмаха (null — молча): чем тяжелее оружие, тем ниже. */
    enum Sound {
        NONE(null), LIGHT("weapon.swing"), HEAVY("weapon.swing_heavy"), PIERCE("weapon.swing_pierce"), WHIP("weapon.whip"), CHAIN("weapon.chain");

        final String event;

        Sound(String event) {
            this.event = event;
        }
    }

    /**
     * След клинка: дуга (наклон к горизонту в градусах, сторона начала 1 — справа, радиус) или укол (length &gt; 0 — тонкий
     * росчерк вперёд); at — на каких тиках удара появляется, life — за сколько тиков пробегает; full — вторая половина круга.
     */
    record Trail(float tilt, float from, float radius, float length, int life, boolean full, int... at) {}

    static Trail arc(float tilt, float from, float radius, int at, int life) {
        return new Trail(tilt, from, radius, 0f, life, false, at);
    }

    static Trail spin(float tilt, float from, float radius, int at, int life) {
        return new Trail(tilt, from, radius, 0f, life, true, at, at + life);
    }

    static Trail pierce(float length, int... at) {
        return new Trail(0f, 1f, 0f, length, 3, false, at);
    }

    final int ticks;
    final Sound sound;
    final Trail trail;
    /** Кадры первого лица (7 чисел) и третьего (6 чисел); null — ванильная дуга. */
    final float[][] first, third;

    Strike(int ticks, Sound sound, Trail trail, String first, String third) {
        this.ticks = ticks;
        this.sound = sound;
        this.trail = trail;
        this.first = parse(first, 7);
        this.third = parse(third, 6);
    }

    /**
     * Темп удара: доля времени → доля движения. Замах и бросок идут быстрее, возврат — медленнее: удар приходит почти
     * сразу за щелчком (урон-то нанесён в тот же миг), а вес виден в проводке. Добыча — ровно.
     */
    float pace(float t) {
        return first == null ? t : t + 0.5f * t * (1f - t);
    }

    static float[][] parse(String text, int width) {
        if (text.isEmpty()) return null;
        String[] rows = text.split("\\|");
        java.util.List<float[]> out = new java.util.ArrayList<>();
        out.add(new float[width]);
        for (String row : rows) {
            String[] n = row.trim().split("\\s+");
            if (n.length != width) throw new IllegalArgumentException("нужно " + width + " чисел: " + row);
            float[] v = new float[width];
            for (int i = 0; i < width; i++) v[i] = Float.parseFloat(n[i]);
            out.add(v);
        }
        if (out.getLast()[0] < 1f) {
            float[] end = new float[width];
            end[0] = 1f;
            out.add(end);
        }
        return out.toArray(new float[0][]);
    }

    /** Приёмы оружия: серия подряд, удар в падении (крит сверху) и удар с разбега. */
    record Set(Strike air, Strike rush, Strike... combo) {}

    static final Set TOOLS = new Set(TOOL, TOOL, TOOL);
    private static final Set SWORD = new Set(CLEAVE, SLASH, SLASH, SWEEP);
    private static final java.util.Map<String, Set> SETS = java.util.Map.ofEntries(
            java.util.Map.entry("ether_steel_sword", new Set(CLEAVE, SWEEP, HEW, RISE, SWEEP, CLEAVE)),
            java.util.Map.entry("void_matter_sword", new Set(SPLIT, DRAW, DRAW, KESA, RETURN, SPLIT)),
            java.util.Map.entry("starsilver_sword", new Set(MOON_WHEEL, CRESCENT, CRESCENT, CRESCENT_BACK, MOON_WHEEL)),
            java.util.Map.entry("luminite_dagger", new Set(TWIN, STAB, STAB, BACKHAND, TWIN, KESA)),
            java.util.Map.entry("storm_quartz_spear", new Set(SKEWER, THRUST, THRUST, LOW_THRUST, POLE_SWEEP)),
            java.util.Map.entry("blightglass_scythe", new Set(HOOK, REAP, REAP, REAP_BACK, HOOK)),
            java.util.Map.entry("ash_iron_hammer", new Set(SLAM, SMASH, SLAM, SMASH, UPPERCUT)),
            java.util.Map.entry("threshold_spear", new Set(SKEWER, THRUST, POLE_SWEEP, TWIRL, THRUST)),
            java.util.Map.entry("jelly_whip", new Set(CRACK, LASH, LASH, LASH_BACK, CRACK)),
            java.util.Map.entry("toll_flail", new Set(SLAM, WHIRL, WHIRL, SMASH, SLAM)),
            java.util.Map.entry("needle_rapier", new Set(LUNGE, LUNGE, STAB, FLICK, TWIN, LUNGE)),
            java.util.Map.entry("ether_steel_axe", new Set(CHOP, HACK, CHOP, HACK)),
            java.util.Map.entry("void_matter_axe", new Set(CHOP, HACK, HACK, RISE, CHOP)),
            java.util.Map.entry("starsilver_axe", new Set(CHOP, HACK, HACK, CHOP, SWEEP)),
            java.util.Map.entry("amber_axe", new Set(HOOK, CHOP, CHOP, HOOK)));

    /** Приёмы предмета по имени (без пространства имён). */
    static Set of(String name) {
        return SETS.getOrDefault(name, name.endsWith("_sword") ? SWORD : TOOLS);
    }

    static java.util.Set<String> weapons() {
        return SETS.keySet();
    }
}
