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
 * В ярости (здоровье ниже {@link #RAGE_HEALTH}) всё на треть быстрее; смерть — быстрее, чтобы уложиться в 20 тиков; у
 * боссов смерть и появление — своей длины и по ступеням ({@link BossStage}, п. 4.118).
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

        /** Имя походки в {@link #GAITS}; у голема — по материалу тела. */
        default String gait(String name) {
            return name;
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
            Map.entry("threshold_sentinel", new Spec(true, List.of("attack", "guard", "bash"), List.of("flex", "tap", "scan"))),
            // п. 4.96: прилив и зов колонн
            Map.entry("mother_of_slime", new Spec(true, List.of("lash", "spit", "embrace", "birth", "melt", "rise", "rain", "tide", "columns",
                    "bubble", "tendril", "lure", "geyser", "phase"), List.of("preen", "cradle", "twirl"))),
            Map.entry("slime_bubble", new Spec(false, List.of(), List.of())),
            Map.entry("slime_tendril", new Spec(false, List.of("rise", "slam", "sink"), List.of())),
            // п. 4.83: у каждой дочери своя модель; ключи анимаций у них общие — см. BossMotion.ANIM_PREFIX
            Map.entry("slime_daughter_caustic", new Spec(true, List.of("lash", "cast", "leap", "slam", "rain", "twirl"), List.of("preen"))),
            Map.entry("slime_daughter_mire", new Spec(true, List.of("lash", "cast", "leap", "slam", "rain", "twirl"), List.of("preen"))),
            Map.entry("slime_daughter_brood", new Spec(true, List.of("lash", "cast", "leap", "slam", "rain", "twirl"), List.of("preen"))),
            // п. 4.85: у каждого голоса Хора своя модель; ключи анимаций общие — «animation.choir_singer.*»;
            // п. 4.95: веер нот и особая песнь голоса (столпы тишины, фанфара, цветущие круги)
            Map.entry("choir_silencer", new Spec(false, List.of("cast", "note", "call", "chorus", "rise", "volley", "song", "toll"), List.of("hymn"))),
            Map.entry("choir_herald", new Spec(false, List.of("cast", "note", "call", "chorus", "rise", "volley", "song", "toll"), List.of("hymn"))),
            Map.entry("choir_healer", new Spec(false, List.of("cast", "note", "call", "chorus", "rise", "volley", "song", "toll"), List.of("hymn"))),
            // п. 4.87: челнок, петля, полосы Основы, разрыв, рёв на смене фазы
            Map.entry("world_weaver", new Spec(false, List.of("whip", "weave", "throw", "snare", "warp", "rend", "roar", "reel", "canopy", "needles", "stagger"), List.of("spin"))),
            // п. 4.125: Королева Улья и её стражи; страж в дыму спит
            Map.entry("hive_queen", new Spec(true, List.of("attack", "volley", "spit", "dive", "call", "gale", "wax", "stagger", "comb", "storm", "roar"),
                    List.of("preen", "hum"))),
            // п. 4.140: Безумный маг; зеркальные двойники берут ту же модель и те же движения
            Map.entry("mad_mage", new Spec(false, List.of("pages", "cast", "blink", "runes", "doubles", "roar", "snatch"),
                    List.of("mutter", "leaf", "twitch"), List.of("steal", "dance", "dazed"))),
            Map.entry("mage_double", new Spec(false, List.of("pages", "cast", "blink", "runes", "doubles", "roar", "snatch"),
                    List.of("mutter", "leaf", "twitch"), List.of("steal", "dance", "dazed"))),
            Map.entry("hive_guard", new Spec(true, List.of("attack"), List.of("hum"), List.of("sleep"))),
            Map.entry("corrupted_beast", new Spec(true, List.of("attack", "pounce", "claw"), List.of("howl", "sniff", "snarl", "scratch", "shake", "dig"))),
            Map.entry("whisperer", new Spec(true, List.of("attack", "rake", "curse", "appear"), List.of("whisper", "beckon", "twitch", "loom", "scry"))),
            Map.entry("tumor", new Spec(false, List.of("spawn", "quiver", "lash"), List.of("gulp", "peer", "burp", "grope"), List.of("grow"))),
            Map.entry("creeping_slime", new Spec(false, List.of("hop", "land", "lunge"), List.of("jiggle", "peek", "burp", "gulp"))),
            // существа мира (п. 4.75); у летунов «ходьба» — полёт с места на место
            Map.entry("ether_moth", new Spec(true, List.of("dust"), List.of("flutter", "loop", "peer"), List.of("perch"))),
            Map.entry("shardback", new Spec(true, List.of("hide", "charge", "burst"), List.of("graze", "shake", "peek", "stretch"))),
            Map.entry("storm_wisp", new Spec(true, List.of("charge", "zap", "nova"), List.of("rumble", "swirl", "fizz"))),
            Map.entry("grove_keeper", new Spec(true, List.of("slam", "snare", "swipe"), List.of("root", "tend", "listen", "bask", "stroke", "nest"))),
            Map.entry("void_ray", new Spec(true, List.of("dive", "pulse", "rebound"), List.of("roll", "soar"), List.of("hover"))),
            // обитатели Изнанки (п. 4.101): по одному на край
            Map.entry("mossback", new Spec(true, List.of("graze", "bellow"), List.of("sniff", "shake", "sit", "stomp", "dust"))),
            Map.entry("veil_stalker", new Spec(true, List.of("attack", "pounce", "veil"), List.of("twitch", "listen", "whet", "weave", "preen"), List.of("hang"))),
            Map.entry("prism_jelly", new Spec(true, List.of("charge", "shoot", "pulse"), List.of("chime", "spin"))),
            Map.entry("ash_revenant", new Spec(true, List.of("cleave", "sweep", "reform", "roar"), List.of("flare", "salute", "kneel", "inspect"), List.of("ash"))),
            Map.entry("mire_lurker", new Spec(true, List.of("tongue", "bite", "spit", "emerge"), List.of("croak", "blink", "snap"), List.of("submerged"))),
            // звери дальних земель (п. 4.102); позы: скарабей спит, цапля летит; фамильяры по приказу «ждать» (п. 4.121)
            // садятся (рысь), ложатся (олень), дремлют на одной ноге (цапля), зависают (скат)
            Map.entry("honey_bruin", new Spec(true, List.of("roar", "swipe", "throw", "raid", "feast"), List.of("scratch", "sniff", "rub", "lookout", "shake"))),
            Map.entry("sun_scarab", new Spec(true, List.of("flare", "ram", "jab"), List.of("polish", "wiggle", "balance"), List.of("sleep"))),
            Map.entry("frost_stag", new Spec(true, List.of("breath", "ram", "toss", "charge"), List.of("bugle", "paw", "shake", "graze", "rear"), List.of("rest"))),
            Map.entry("mist_heron", new Spec(true, List.of("fish", "bow"), List.of("preen", "stretch", "dance", "clack", "ruffle"), List.of("fly", "rest"))),
            Map.entry("moon_lynx", new Spec(true, List.of("swipe", "maul", "pounce", "hiss"), List.of("groom", "stalk", "stretch", "knead", "tap"), List.of("sit"))),
            // Башня мага (п. 4.123): арканист и ожившая книга; книга спит захлопнутой
            Map.entry("wandering_arcanist", new Spec(true, List.of("greet", "talk", "yes", "no", "present", "vanish", "arrive"),
                    List.of("beard", "stargaze", "shrug_pack", "tap"))),
            Map.entry("living_tome", new Spec(true, List.of("bite", "ink", "wake"), List.of("riffle", "shake", "yawn"), List.of("shut"))),
            Map.entry("golem_straw", GOLEM), Map.entry("golem_clay", GOLEM), Map.entry("golem_wood", GOLEM), Map.entry("golem_stone", GOLEM),
            Map.entry("golem_iron", GOLEM), Map.entry("golem_starsilver", GOLEM), Map.entry("golem_ether_steel", GOLEM));

    /**
     * Походка (п. 4.114): скорость в блоках в секунду, на которой ступни в «walk» и «run» не скользят по земле
     * (4·высота бедра·sin(размах) / длина цикла, у зверей с опорой — путь стопы по земле; сверяет DataTest), и скорость, с которой существо переходит на бег
     * (0 — не умеет). Темп шага подгоняется под настоящую скорость: медленно — переступает, быстро — частит.
     */
    public record Gait(double walk, double run, double runAt) {
        public Gait(double walk) {
            this(walk, 0, 0);
        }
    }

    public static final Map<String, Gait> GAITS = Map.ofEntries(
            Map.entry("ash_revenant", new Gait(1.39)), Map.entry("corrupted_beast", new Gait(1.58, 4.40, 3.20)),
            Map.entry("frost_stag", new Gait(1.66, 4.46, 3.40)), Map.entry("grove_keeper", new Gait(0.92, 2.12, 2.0)),
            Map.entry("honey_bruin", new Gait(1.24, 3.74, 2.80)), Map.entry("mire_lurker", new Gait(0.78, 1.92, 1.50)),
            Map.entry("mist_heron", new Gait(1.02, 2.49, 2.1)), Map.entry("moon_lynx", new Gait(1.45, 4.46, 3.40)),
            Map.entry("mossback", new Gait(0.91, 2.79, 2.00)), Map.entry("shardback", new Gait(0.51)),
            Map.entry("threshold_guardian", new Gait(1.72)), Map.entry("threshold_sentinel", new Gait(0.83)),
            Map.entry("wandering_arcanist", new Gait(1.11)), Map.entry("veil_stalker", new Gait(1.51, 4.69, 3.60)), Map.entry("golem_straw", new Gait(0.90)),
            Map.entry("golem_clay", new Gait(0.69)), Map.entry("golem_wood", new Gait(0.68)), Map.entry("golem_stone", new Gait(0.42)),
            Map.entry("golem_iron", new Gait(0.55)), Map.entry("golem_starsilver", new Gait(0.88)),
            Map.entry("golem_ether_steel", new Gait(0.68)));

    /** Летуны: причуды и на лету, взмахи чаще на подъёме и реже на снижении. */
    public static final java.util.Set<String> FLYERS = java.util.Set.of("ether_moth", "void_ray", "storm_wisp", "prism_jelly", "mist_heron", "living_tome", "hive_queen", "hive_guard", "mad_mage", "mage_double");
    /** Отладочная сцена motion: у всех существ вместо покоя — «walk» или «run» на месте; null — как обычно. */
    @org.jetbrains.annotations.Nullable
    public static String debugMain;
    /** Отладочная сцена beast: поза (sleep, fly, perch…), в которой показать существо; null — как обычно. */
    @org.jetbrains.annotations.Nullable
    public static String debugPose;
    /** Отладочная сцена motion: столько ближайших тиков писать в журнал скорость и темп шага. */
    public static int debugLog;

    /** Чаще и реже этого ноги не переступают — дальше уже скольжение. */
    public static final double PACE_MIN = 0.5, PACE_MAX = 2.4;

    /** Сглаженное движение существа на клиенте: скорость по земле и вверх (блоков в секунду), идёт ли и бежит ли. */
    static final class Motion {
        private int tick = -1, logged = -1;
        double v, up;
        boolean moving, running;

        void update(LivingEntity e, Gait g) {
            if (e.tickCount == tick) return;
            tick = e.tickCount;
            double raw = Math.min(14, Math.hypot(e.getX() - e.xo, e.getZ() - e.zo) * 20);
            v += (raw - v) * 0.3;
            up += (Math.max(-10, Math.min(10, (e.getY() - e.yo) * 20)) - up) * 0.2;
            running = g != null && gallops(g, v, running);
        }
    }

    /** Бежит ли: порог с запасом, чтобы существо на границе скоростей не сбивалось с шага на бег и обратно. */
    public static boolean gallops(Gait g, double v, boolean already) {
        return g.runAt() > 0 && v > (already ? g.runAt() * 0.75 : g.runAt());
    }

    /** Темп шага для скорости {@code v}: детёныш и мелкая особь семенят. */
    public static double pace(Gait g, double v, boolean running, double size) {
        double natural = (running ? g.run() : g.walk()) * size;
        return natural <= 0 ? 1 : Math.max(PACE_MIN, Math.min(PACE_MAX, v / natural));
    }

    /**
     * Контроллер с накопленной фазой (п. 4.114). У обычного кадр = время × темп: стоит темпу измениться на ходу —
     * кадр прыгает. Здесь темп лишь ускоряет или замедляет движение с того места, где оно есть.
     */
    static final class Paced<T extends LivingEntity & GeoEntity> extends AnimationController<T> {
        private double last = Double.NaN, phase;

        Paced(T animatable, String name, int transition, AnimationController.AnimationStateHandler<T> handler) {
            super(animatable, name, transition, handler);
        }

        @Override
        protected double adjustTick(double tick) {
            if (shouldResetTick || Double.isNaN(last)) {
                last = tick;
                return phase = super.adjustTick(tick);
            }
            phase += Math.max(0, tick - last) * getAnimationSpeed();
            last = tick;
            return phase;
        }
    }

    /** Имя в ключах анимаций модели: «animation.<имя>.<анимация>». */
    public static String animName(String model) {
        return arcanum.boss.logic.BossMotion.animName(model);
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
        boolean flyer = FLYERS.contains(name);
        RawAnimation run = GAITS.containsKey(name) && GAITS.get(name).runAt() > 0 ? RawAnimation.begin().thenLoop(prefix + "run") : walk;
        // п. 4.118: боссы гибнут и появляются по ступеням (BossStage)
        boolean staged = boss instanceof BossStage.Staged;
        RawAnimation arise = BossStage.ARISE.containsKey(animName(name)) ? RawAnimation.begin().thenPlayAndHold(prefix + "arise") : idle;
        Motion motion = new Motion();
        AnimationController<T> main = new Paced<>(boss, "main", 5, state -> {
            Gait gait = GAITS.get(boss instanceof Posed p ? p.gait(name) : name);
            motion.update(boss, gait);
            motion.moving = false;
            if (boss.isDeadOrDying()) return state.setAndContinue(death);
            if (boss instanceof BossStage.Staged s) {
                state.getController().transitionLength(s.arising() ? 0 : arcanum.boss.logic.BossMotion.BLEND); // первый кадр появления — сразу, без перехода из покоя
                if (s.arising()) return state.setAndContinue(s.arrival() == 1 ? arise : idle);
            }
            if (debugPose != null && poses.containsKey(debugPose)) return state.setAndContinue(poses.get(debugPose));
            if (boss instanceof Posed posed && posed.pose() != null && poses.containsKey(posed.pose()))
                return state.setAndContinue(poses.get(posed.pose()));
            motion.moving = state.isMoving();
            if (debugMain != null) return state.setAndContinue(debugMain.equals("run") ? run : walk);
            if (debugLog > 0 && gait != null && motion.moving && boss.tickCount % 10 == 0 && motion.logged != boss.tickCount) {
                motion.logged = boss.tickCount;
                debugLog--;
                arcanum.ArcanumMod.LOG.info("Arcanum debug: gait {} v={} running={} pace={}", name, String.format("%.2f", motion.v), motion.running,
                        String.format("%.2f", pace(gait, motion.v, motion.running, 1)));
            }
            return state.setAndContinue(!motion.moving ? idle : motion.running ? run : walk);
        });
        AnimationController<T> amb = new AnimationController<>(boss, "ambient", 0, state -> state.setAndContinue(ambient));
        // гибель и появление обрывают начатый удар и вздрагивание: иначе они держали бы свои кости до конца
        AnimationController.AnimationStateHandler<T> cut = state -> !staged || !boss.isDeadOrDying() && !((BossStage.Staged) boss).arising()
                ? state.getController().isPlayingTriggeredAnimation() ? PlayState.CONTINUE : PlayState.STOP : PlayState.STOP;
        AnimationController<T> action = new AnimationController<>(boss, ACTION, 3, cut).receiveTriggeredAnimations();
        for (String a : spec.actions()) action.triggerableAnim(a, RawAnimation.begin().thenPlay(prefix + a));
        for (String a : spec.fidgets()) action.triggerableAnim(a, RawAnimation.begin().thenPlay(prefix + a));
        AnimationController<T> react = new AnimationController<>(boss, REACT, 1, cut).receiveTriggeredAnimations();
        react.triggerableAnim("hurt", RawAnimation.begin().thenPlay(prefix + "hurt"));
        main.setAnimationSpeedHandler(e -> {
            if (e.isDeadOrDying()) return speed(e);
            if (flyer) return speed(e) * Math.max(0.65, Math.min(1.9, 1 + motion.up * 0.3));
            Gait gait = GAITS.get(e instanceof Posed p ? p.gait(name) : name);
            return motion.moving && gait != null ? pace(gait, motion.v, motion.running, e.getScale() * (e.isBaby() ? 0.55 : 1)) : speed(e);
        });
        action.setAnimationSpeedHandler(BossAnims::speed);
        // у боссов ambient — первым: общих костей с покоем и ходьбой у них нет (сверяет DataTest), а сцены гибели и появления
        // ведут и то, чем обычно занят ambient, — подол, арку, станок, нимб
        if (staged) controllers.add(amb, main);
        else controllers.add(main, amb);
        if (extra != null) controllers.add(extra);
        controllers.add(action, react);
    }

    static double speed(LivingEntity boss) {
        if (boss.isDeadOrDying()) return boss instanceof BossStage.Staged ? 1.0 : 1.4;
        if (boss instanceof BossStage.Staged s && s.arising()) return 1.0;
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
