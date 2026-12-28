package arcanum.boss.logic;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Числа движений боссов (п. 4.118): длины сцен появления и гибели и какие части качаются по инерции. Без классов игры —
 * чтобы модульные тесты сверяли их с моделями и анимациями.
 */
public final class BossMotion {
    private BossMotion() {}

    /** Сколько тиков длится гибель; ключ — имя в анимациях (у трёх дочерей и трёх голосов оно общее). */
    public static final Map<String, Integer> DEATH = Map.of("threshold_guardian", 74, "threshold_sentinel", 32, "mother_of_slime", 68,
            "slime_daughter", 42, "choir_singer", 48, "world_weaver", 86, "hive_queen", 80, "mad_mage", 72);
    /** Сколько тиков длится появление. Привратники появляются сразу. */
    public static final Map<String, Integer> ARISE = Map.of("threshold_guardian", 66, "mother_of_slime", 60, "slime_daughter", 36,
            "choir_singer", 44, "world_weaver", 70, "hive_queen", 66, "mad_mage", 58);
    /** Переход контроллера к первому кадру гибели (см. BossAnims.register). */
    public static final int BLEND = 5;

    /**
     * Модели с общими ключами анимаций (GenGeo ANIM_PREFIX): у трёх дочерей Матери — «animation.slime_daughter.*», каждая
     * в файле своей модели. Контроллеры тогда не зависят от вида дочери (вид приходит с данными сущности позже).
     */
    public static final Map<String, String> ANIM_PREFIX = Map.ofEntries(Map.entry("slime_daughter_caustic", "slime_daughter"),
            Map.entry("mage_double", "mad_mage"), Map.entry("slime_daughter_mire", "slime_daughter"), Map.entry("slime_daughter_brood", "slime_daughter"),
            Map.entry("choir_silencer", "choir_singer"), Map.entry("choir_herald", "choir_singer"), Map.entry("choir_healer", "choir_singer"),
            Map.entry("golem_straw", "golem"), Map.entry("golem_clay", "golem"), Map.entry("golem_wood", "golem"), Map.entry("golem_stone", "golem"),
            Map.entry("golem_iron", "golem"), Map.entry("golem_starsilver", "golem"), Map.entry("golem_ether_steel", "golem"));

    /** Имя сцен: у трёх дочерей и трёх голосов оно общее. */
    public static String animName(String model) {
        return ANIM_PREFIX.getOrDefault(model, model);
    }

    public static int deathTicks(String model) {
        return DEATH.getOrDefault(animName(model), 20);
    }

    public static int ariseTicks(String model) {
        return ARISE.getOrDefault(animName(model), 0);
    }

    /** Тик гибели, на который приходится кадр анимации «death» (секунды). */
    public static int at(double seconds) {
        return BLEND + (int) Math.round(seconds * 20);
    }

    /**
     * Как ведёт себя часть: упругость (рад/тик), затухание (0…1 — чем меньше, тем дольше качается), предел отклонения
     * (градусы) и сколько в ней веса: 0 — стоит, как в анимации, 1 — всегда висит отвесно. turn — какую долю поворота
     * тела часть проходит сразу (п. 4.120): завеса нитей вокруг подола при отставании закручивалась и читалась сеткой.
     */
    public record Part(Pattern bones, float stiff, float damp, float max, float hang, float turn) {
        Part(String bones, double stiff, double damp, double max, double hang) {
            this(bones, stiff, damp, max, hang, 0);
        }

        Part(String bones, double stiff, double damp, double max, double hang, double turn) {
            this(Pattern.compile(bones), (float) stiff, (float) damp, (float) max, (float) hang, (float) turn);
        }
    }

    private static final List<Part> MAIDEN = List.of(
            new Part("gown", 0.62, 0.42, 6, 0), new Part("petal_\\d+", 0.5, 0.36, 16, 0), new Part("hem_\\d+", 0.46, 0.34, 13, 0),
            new Part("train", 0.3, 0.5, 22, 0), new Part("train_mid|train_tip", 0.28, 0.45, 26, 0),
            new Part("veil", 0.46, 0.5, 11, 0.45), new Part("veil_mid|veil_tip", 0.4, 0.46, 13, 0.35),
            new Part("hair_back", 0.55, 0.5, 14, 0.62), new Part("hair_\\d+", 0.42, 0.36, 26, 0.3), new Part("hairtip_\\d+", 0.38, 0.32, 34, 0.25),
            new Part("lock_[rl]", 0.42, 0.34, 34, 0.7), new Part("locktip_[rl]", 0.38, 0.3, 38, 0.4),
            new Part("ponytail", 0.36, 0.34, 40, 0.45), new Part("ponytip", 0.34, 0.3, 44, 0.3), new Part("braid_\\d+", 0.38, 0.34, 32, 0.45),
            new Part("strand_\\d+", 0.44, 0.34, 34, 0.7), new Part("pendant", 0.6, 0.3, 26, 0.8), new Part("sdrip_[rl]", 0.5, 0.34, 34, 0.65),
            new Part("sleeve_[rl]", 0.55, 0.4, 14, 0.2), new Part("reed_\\d+", 0.75, 0.2, 14, 0), new Part("sac_[rl]|belly", 0.8, 0.3, 7, 0));
    private static final List<Part> VOICE = List.of(
            new Part("skirt", 0.5, 0.45, 8, 0), new Part("hem_\\d+", 0.4, 0.34, 20, 0.1), new Part("ribbon_\\d+", 0.36, 0.3, 38, 0.4),
            new Part("hood_back", 0.45, 0.4, 16, 0.2), new Part("hair_\\d+", 0.42, 0.34, 30, 0.6), new Part("hairtip_\\d+", 0.38, 0.3, 36, 0.3), new Part("cuff_[rl]", 0.44, 0.32, 57, 0.8), new Part("snuffer", 0.4, 0.13, 57, 0.95),
            new Part("banner", 0.42, 0.26, 46, 0.9), new Part("wing2?_[rl]", 0.42, 0.5, 9, 0), new Part("wingtip_[rl]", 0.36, 0.42, 16, 0));
    /** Мягкие части по модели. */
    public static final Map<String, List<Part>> PARTS = with(List.of("threshold_sentinel"), List.of(new Part("cape", 0.4, 0.36, 26, 0.5), new Part("capetip", 0.34, 0.3, 32, 0.35), new Part("tabard_f", 0.42, 0.34, 24, 0.55),
                    new Part("tabardtip_f", 0.36, 0.3, 26, 0.35), new Part("pennant", 0.36, 0.26, 30, 0.35), new Part("pennanttip", 0.32, 0.24, 36, 0.3)), with(List.of("mad_mage", "mage_double"), List.of(
                    new Part("skirt", 0.5, 0.45, 9, 0), new Part("rag_\\d+", 0.38, 0.32, 26, 0.15), new Part("beard|beard_tip", 0.42, 0.34, 22, 0.5),
                    new Part("hair_\\d+", 0.42, 0.34, 26, 0.35), new Part("hood", 0.45, 0.4, 14, 0.2), new Part("cuff_[rl]", 0.46, 0.34, 20, 0.4)), Map.of(
            "mother_of_slime", MAIDEN, "slime_daughter_caustic", MAIDEN, "slime_daughter_mire", MAIDEN, "slime_daughter_brood", MAIDEN,
            "choir_silencer", VOICE, "choir_herald", VOICE, "choir_healer", VOICE,
            "world_weaver", List.of(new Part("skirt", 0.5, 0.45, 8, 0), new Part("hem_\\d+", 0.4, 0.34, 18, 0.1), new Part("strand_\\d+", 0.36, 0.36, 17, 0.4, 0.92),
                    new Part("strandtip_\\d+", 0.34, 0.34, 22, 0.3, 0.92), new Part("sash_tail", 0.42, 0.32, 34, 0.7), new Part("loom", 0.6, 0.35, 5, 0),
                    new Part("cuff_[rl]", 0.44, 0.32, 57, 0.8), new Part("braid_[rl]", 0.42, 0.3, 30, 0.6), new Part("fabric_[12]", 0.42, 0.36, 16, 0.35)),
            "threshold_guardian", List.of(new Part("chain_[rl]", 0.42, 0.2, 50, 0.92), new Part("pcrys_[abc]_[rl]", 1.0, 0.25, 4, 0),
                    new Part("tabard_[fb]", 0.42, 0.34, 24, 0.55), new Part("tabardtip_[fb]", 0.36, 0.3, 26, 0.35), new Part("lamp_[rl]", 0.4, 0.14, 42, 0.95),
                    new Part("vine_\\d", 0.34, 0.2, 34, 0.8), new Part("plait_[rml]", 0.6, 0.38, 12, 0.2)),
            "hive_queen", List.of(new Part("abd1", 0.5, 0.42, 9, 0), new Part("abd2", 0.42, 0.38, 13, 0), new Part("abd3", 0.38, 0.34, 17, 0),
                    new Part("antenna2_[rl]", 0.55, 0.24, 20, 0), new Part("collar", 0.7, 0.4, 6, 0)))));

    private static Map<String, List<Part>> with(List<String> models, List<Part> parts, Map<String, List<Part>> rest) {
        Map<String, List<Part>> all = new java.util.HashMap<>(rest);
        for (String m : models) all.put(m, parts);
        return Map.copyOf(all);
    }

    public static Part part(String model, String bone) {
        for (Part p : PARTS.getOrDefault(model, List.of())) if (p.bones().matcher(bone).matches()) return p;
        return null;
    }
}
