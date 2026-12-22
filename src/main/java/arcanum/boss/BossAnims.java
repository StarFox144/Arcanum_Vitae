package arcanum.boss;

import net.minecraft.world.entity.LivingEntity;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;

import java.util.List;
import java.util.Map;

/**
 * Анимации существ на GeckoLib — боссов (п. 4.50) и порченых мобов (п. 4.54). Ключевые кадры —
 * {@code animations/entity/<имя>.animation.json} из {@code tools/GenGeo.py}; здесь — какие из них когда играют.
 * Четыре контроллера, позже записанный перекрывает раньше записанный по тем костям, которые трогает:
 * <ul>
 *   <li>{@code main} — покой или ходьба (по движению), при смерти — падение (держит последний кадр);</li>
 *   <li>{@code ambient} — всегда: короны, орбиты, нимб, станок, лоскуты, щупальца (не дёргаются при смене покоя
 *       и ходьбы);</li>
 *   <li>{@code action} — удары и заклинания (запускает сервер, {@link #play}) и «причуды» — вой, обнюхивание,
 *       дирижирование хором (запускает клиент, пока существо стоит без дела);</li>
 *   <li>{@code react} — вздрагивание при ударе (клиент, по hurtTime).</li>
 * </ul>
 * В ярости (здоровье ниже {@link #RAGE_HEALTH}) всё на треть быстрее; смерть — быстрее, чтобы уложиться в 20 тиков.
 */
public final class BossAnims {
    private BossAnims() {}

    public static final String ACTION = "action", REACT = "react";
    public static final float RAGE_HEALTH = 0.3f;

    /**
     * Что умеет существо: ходит ли, действия по сигналу сервера, причуды. Совпадает с ENTITIES в GenGeo. Позы
     * (п. 4.101) — особые состояния вместо покоя и ходьбы ({@link Posed}): у каждой анимация входа «<поза>_in» и цикл «<поза>».
     */
    public record Spec(boolean walks, List<String> actions, List<String> fidgets, List<String> poses) {
        public Spec(boolean walks, List<String> actions, List<String> fidgets) {
            this(walks, actions, fidgets, List.of());
        }
    }

    /**
     * Существо в особой позе (п. 4.101): висит вниз головой, зарылось в тину, рассыпалось пеплом. Пока {@link #pose()}
     * не null, основной контроллер играет вход в позу и затем её цикл вместо покоя и ходьбы.
     */
    public interface Posed {
        @org.jetbrains.annotations.Nullable
        String pose();

        /** Темп движений; 0 — обычный: в ярости (мало здоровья) на треть быстрее. У голема (п. 4.113) — по эфиру. */
        default double pace() {
            return 0;
        }

        /** Причуды, уместные сейчас: голем с грузом в руке не машет ею и не потягивается (п. 4.113). */
        default List<String> fidgets(List<String> all) {
            return all;
        }
    }

    /** Голем (п. 4.113): семь тел — семь моделей с общими ключами «animation.golem.*». */
    private static final Spec GOLEM = new Spec(true, List.of("strike", "chop", "reap", "plant", "pour", "toss", "take", "give", "sweep",
            "feed", "cheer", "wake"), List.of("wave", "dust", "tinker", "stretch"), List.of("drained"));

    public static final Map<String, Spec> SPECS = Map.ofEntries(
            // п. 4.86: цепь, луч из ядра, рёв (смена фазы); у привратника — своя модель, удар копьём и щит;
            // п. 4.94: разлом, бросок валуна, уход во Врата и выход из них, прыжок, залп плит
            Map.entry("threshold_guardian", new Spec(true, List.of("attack", "slam", "dash", "chain", "sweep", "roar", "fissure", "throw",
                    "gate", "emerge", "leap", "volley"), List.of("flex"))),
            Map.entry("threshold_sentinel", new Spec(true, List.of("attack", "guard"), List.of("flex"))),
            // п. 4.96: прилив и зов колонн
            Map.entry("mother_of_slime", new Spec(true, List.of("lash", "spit", "embrace", "birth", "melt", "rise", "rain", "tide", "columns",
                    "bubble", "tendril", "lure", "geyser", "phase"), List.of("preen", "cradle", "twirl"))),
            Map.entry("slime_bubble", new Spec(false, List.of(), List.of())),
            Map.entry("slime_tendril", new Spec(false, List.of("rise", "slam", "sink"), List.of())),
            // п. 4.83: у каждой дочери своя модель; ключи анимаций у них общие — см. ANIM_PREFIX
            Map.entry("slime_daughter_caustic", new Spec(true, List.of("lash", "cast", "leap", "slam", "rain", "twirl"), List.of("preen"))),
            Map.entry("slime_daughter_mire", new Spec(true, List.of("lash", "cast", "leap", "slam", "rain", "twirl"), List.of("preen"))),
            Map.entry("slime_daughter_brood", new Spec(true, List.of("lash", "cast", "leap", "slam", "rain", "twirl"), List.of("preen"))),
            // п. 4.85: у каждого голоса Хора своя модель; ключи анимаций общие — «animation.choir_singer.*»;
            // п. 4.95: веер нот и особая песнь голоса (столпы тишины, фанфара, цветущие круги)
            Map.entry("choir_silencer", new Spec(false, List.of("cast", "note", "call", "chorus", "rise", "volley", "song", "toll"), List.of("hymn"))),
            Map.entry("choir_herald", new Spec(false, List.of("cast", "note", "call", "chorus", "rise", "volley", "song", "toll"), List.of("hymn"))),
            Map.entry("choir_healer", new Spec(false, List.of("cast", "note", "call", "chorus", "rise", "volley", "song", "toll"), List.of("hymn"))),
            // п. 4.87: челнок, петля, полосы Основы, разрыв, рёв на смене фазы
            Map.entry("world_weaver", new Spec(false, List.of("whip", "weave", "throw", "snare", "warp", "rend", "roar", "reel", "canopy", "needles"), List.of("spin"))),
            Map.entry("corrupted_beast", new Spec(true, List.of("attack", "pounce"), List.of("howl", "sniff"))),
            Map.entry("whisperer", new Spec(true, List.of("attack"), List.of("whisper"))),
            Map.entry("tumor", new Spec(false, List.of("spawn", "quiver", "lash"), List.of())),
            Map.entry("creeping_slime", new Spec(false, List.of(), List.of("jiggle"))),
            // существа мира (п. 4.75); у летунов «ходьба» — полёт с места на место
            Map.entry("ether_moth", new Spec(true, List.of(), List.of("flutter"))),
            Map.entry("shardback", new Spec(true, List.of("hide", "charge"), List.of("graze", "shake"))),
            Map.entry("storm_wisp", new Spec(true, List.of("charge", "zap"), List.of("rumble"))),
            Map.entry("grove_keeper", new Spec(true, List.of("slam", "snare"), List.of("root", "tend"))),
            Map.entry("void_ray", new Spec(true, List.of("dive"), List.of("roll"))),
            // обитатели Изнанки (п. 4.101): по одному на край
            Map.entry("mossback", new Spec(true, List.of("graze", "bellow"), List.of("sniff", "shake"))),
            Map.entry("veil_stalker", new Spec(true, List.of("attack", "pounce", "veil"), List.of("twitch", "listen"), List.of("hang"))),
            Map.entry("prism_jelly", new Spec(true, List.of("charge", "shoot", "pulse"), List.of("chime", "spin"))),
            Map.entry("ash_revenant", new Spec(true, List.of("cleave", "sweep", "reform", "roar"), List.of("flare", "salute"), List.of("ash"))),
            Map.entry("mire_lurker", new Spec(true, List.of("tongue", "bite", "spit", "emerge"), List.of("croak", "blink"), List.of("submerged"))),
            // звери дальних земель (п. 4.102); позы: скарабей спит, цапля летит, рысь — нет (пелена — прозрачность)
            Map.entry("honey_bruin", new Spec(true, List.of("roar", "swipe", "throw", "raid", "feast"), List.of("scratch", "sniff"))),
            Map.entry("sun_scarab", new Spec(true, List.of("flare", "ram", "jab"), List.of("polish", "wiggle"), List.of("sleep"))),
            Map.entry("frost_stag", new Spec(true, List.of("breath", "ram", "toss"), List.of("bugle", "paw"))),
            Map.entry("mist_heron", new Spec(true, List.of("fish", "bow"), List.of("preen", "stretch"), List.of("fly"))),
            Map.entry("moon_lynx", new Spec(true, List.of("swipe", "maul", "pounce", "hiss"), List.of("groom", "stalk"))),
            Map.entry("golem_straw", GOLEM), Map.entry("golem_clay", GOLEM), Map.entry("golem_wood", GOLEM), Map.entry("golem_stone", GOLEM),
            Map.entry("golem_iron", GOLEM), Map.entry("golem_starsilver", GOLEM), Map.entry("golem_ether_steel", GOLEM));

    /**
     * Модели с общими ключами анимаций (GenGeo ANIM_PREFIX): у трёх дочерей Матери — «animation.slime_daughter.*», каждая
     * в файле своей модели. Контроллеры тогда не зависят от вида дочери (вид приходит с данными сущности позже).
     */
    public static final Map<String, String> ANIM_PREFIX = Map.ofEntries(Map.entry("slime_daughter_caustic", "slime_daughter"),
            Map.entry("slime_daughter_mire", "slime_daughter"), Map.entry("slime_daughter_brood", "slime_daughter"),
            Map.entry("choir_silencer", "choir_singer"), Map.entry("choir_herald", "choir_singer"), Map.entry("choir_healer", "choir_singer"),
            Map.entry("golem_straw", "golem"), Map.entry("golem_clay", "golem"), Map.entry("golem_wood", "golem"), Map.entry("golem_stone", "golem"),
            Map.entry("golem_iron", "golem"), Map.entry("golem_starsilver", "golem"), Map.entry("golem_ether_steel", "golem"));

    /** Имя в ключах анимаций модели: «animation.<имя>.<анимация>». */
    public static String animName(String model) {
        return ANIM_PREFIX.getOrDefault(model, model);
    }

    /** Вариант существа по UUID (окрас, рога, размер): одинаково на сервере и клиенте, в мире не хранится. */
    public static int variant(net.minecraft.world.entity.Entity e, int salt, int n) {
        long h = e.getUUID().getLeastSignificantBits() ^ (e.getUUID().getMostSignificantBits() * 31 + salt * 0x9E3779B97F4A7C15L);
        return Math.floorMod(Long.hashCode(h * 0xC2B2AE3D27D4EB4FL), n);
    }

    public static <T extends LivingEntity & GeoEntity> void register(T boss, AnimatableManager.ControllerRegistrar controllers, String name) {
        register(boss, controllers, name, null);
    }

    /** {@code extra} — ещё один контроллер между ambient и action: перекрывает покой и ходьбу, но уступает делу (груз в руке голема). */
    public static <T extends LivingEntity & GeoEntity> void register(T boss, AnimatableManager.ControllerRegistrar controllers, String name,
                                                                     @org.jetbrains.annotations.Nullable AnimationController<T> extra) {
        Spec spec = SPECS.get(name);
        String prefix = "animation." + animName(name) + ".";
        RawAnimation idle = RawAnimation.begin().thenLoop(prefix + "idle");
        RawAnimation walk = spec.walks() ? RawAnimation.begin().thenLoop(prefix + "walk") : idle;
        RawAnimation death = RawAnimation.begin().thenPlayAndHold(prefix + "death");
        RawAnimation ambient = RawAnimation.begin().thenLoop(prefix + "ambient");
        Map<String, RawAnimation> poses = new java.util.HashMap<>();
        for (String p : spec.poses()) poses.put(p, RawAnimation.begin().thenPlay(prefix + p + "_in").thenLoop(prefix + p));
        AnimationController<T> main = new AnimationController<>(boss, "main", 5, state -> {
            if (boss.isDeadOrDying()) return state.setAndContinue(death);
            if (boss instanceof Posed posed && posed.pose() != null && poses.containsKey(posed.pose()))
                return state.setAndContinue(poses.get(posed.pose()));
            return state.setAndContinue(state.isMoving() ? walk : idle);
        });
        AnimationController<T> amb = new AnimationController<>(boss, "ambient", 0, state -> state.setAndContinue(ambient));
        AnimationController<T> action = new AnimationController<>(boss, ACTION, 3, state -> PlayState.STOP);
        for (String a : spec.actions()) action.triggerableAnim(a, RawAnimation.begin().thenPlay(prefix + a));
        for (String a : spec.fidgets()) action.triggerableAnim(a, RawAnimation.begin().thenPlay(prefix + a));
        AnimationController<T> react = new AnimationController<>(boss, REACT, 1, state -> PlayState.STOP);
        react.triggerableAnim("hurt", RawAnimation.begin().thenPlay(prefix + "hurt"));
        main.setAnimationSpeedHandler(BossAnims::speed);
        action.setAnimationSpeedHandler(BossAnims::speed);
        controllers.add(main, amb);
        if (extra != null) controllers.add(extra);
        controllers.add(action, react);
    }

    static double speed(LivingEntity boss) {
        if (boss.isDeadOrDying()) return 1.4;
        if (boss instanceof Posed p && p.pace() > 0) return p.pace();
        return boss.getHealth() < boss.getMaxHealth() * RAGE_HEALTH ? 1.35 : 1.0;
    }

    /**
     * За сколько тиков до события запускать действие, чтобы его ключевой кадр (через {@code seconds} от начала
     * анимации) пришёлся на само событие: 3 тика перехода контроллера + время до кадра с учётом ярости.
     */
    public static int lead(LivingEntity boss, double seconds) {
        return 3 + (int) Math.round(seconds * 20 / speed(boss));
    }

    /** Сыграть действие (удар, заклинание) у всех, кто видит существо. Вызывать на сервере. */
    public static void play(GeoEntity boss, String action) {
        boss.triggerAnim(ACTION, action);
    }
}
