package arcanum.boss.logic;

/** Числа боссов (19.1–19.3) без классов Minecraft — для модульных тестов. */
public final class BossMath {
    private BossMath() {}

    public static final float GUARDIAN_HEALTH = 360f;
    /** Границы фаз по доле здоровья: 100–60 %, 60–25 %, 25–0 %. */
    public static final float PHASE_2 = 0.60f;
    public static final float PHASE_3 = 0.25f;
    /** Второй призыв стражей — на 80 % здоровья. */
    public static final float SECOND_SUMMON = 0.80f;
    /** «+50 % за каждого дополнительного» игрока рядом (19, «Все боссы»). */
    public static final double EXTRA_PLAYER = 0.5;
    public static final double PLAYER_RADIUS = 32;

    /**
     * Удар по земле (п. 4.86 — ударная волна): раз в 6 сек (в ярости — 4.5) от Стража по полу бежит кольцо, 0.55 блока
     * за тик до 9; кто на полу в кольце — 7 урона и подброс (перепрыгни). В ярости — два кольца подряд.
     */
    public static final int SLAM_INTERVAL = 120, SLAM_INTERVAL_RAGE = 90, SLAM_SECOND = 12;
    public static final double SLAM_RADIUS = 9, SLAM_SPEED = 0.55;
    public static final float SLAM_DAMAGE = 7f;
    /** Руны арены: 8 по кругу радиуса 6; новая раз в 2 сек — секунду тлеет, 2 сек жжёт по 4 урона в секунду. */
    public static final int RUNE_COUNT = 8;
    public static final int RUNE_RING = 6;
    public static final int RUNE_INTERVAL = 40;
    public static final int RUNE_WARN = 20;
    public static final int RUNE_BURN = 40;
    public static final float RUNE_DAMAGE = 4f;
    public static final double RUNE_SIZE = 1.5;
    /** Кристаллы-якоря — по углам арены на вершинах столбов. */
    public static final int ANCHOR_OFFSET = 8;
    public static final int ANCHOR_HEIGHT = 5;
    public static final int ANCHOR_HITS = 3;
    /** Фаза 3: +50 % скорости и рывок раз в 4 сек. */
    public static final double RAGE_SPEED = 0.5;
    public static final int DASH_INTERVAL = 80;
    /** Дальше этого от центра арены Страж не уходит. */
    public static final double LEASH = 20;
    /** Без игроков рядом 20 сек — бой сбрасывается. */
    public static final int RESET_IDLE = 400;
    public static final int REWARD_THEORY = 20;

    // ---------- п. 4.86: Цепь Порога, луч из ядра, обвал, связь привратников, сброшенный доспех ----------

    /** Цепь Порога: раз в 7 сек, если цель дальше 6 и ближе 16, — притянуть её к себе (и Замедление). */
    public static final int CHAIN_INTERVAL = 140, CHAIN_LEAD = 8;
    public static final double CHAIN_MIN = 6, CHAIN_RANGE = 16;
    /** Луч из ядра (фаза 2, пока стоят якоря): низко над полом, 10 блоков, оборот за 3 сек; задетый на полу — 6 урона. */
    public static final int SWEEP_INTERVAL = 180, SWEEP_TICKS = 60;
    public static final double SWEEP_LENGTH = 10, SWEEP_THICK = 0.9;
    public static final float SWEEP_DAMAGE = 6f;
    /** Обвал (фаза 3): раз в 5 сек — до 4 меток у игроков, через секунду на них падают камни: 8 урона в 1.5 блока. */
    public static final int ROCKFALL_INTERVAL = 100, ROCKFALL_WARN = 20, ROCKFALL_COUNT = 4;
    public static final double ROCKFALL_RADIUS = 1.5;
    public static final float ROCKFALL_DAMAGE = 8f;
    /** Связь привратников: каждый живой в 16 блоках забирает 25 % урона по Стражу, вместе — не больше 50 %. */
    public static final double LINK_RANGE = 16, LINK_SHARE = 0.25, LINK_MAX = 0.5;
    /** Фаза 3: доспех сброшен — броня −8. */
    public static final double SHED_ARMOR = 8;

    // ---------- п. 4.94: разлом, валун, шаг сквозь Врата, прыжок, залп плит; выбор удара ----------

    /** Пол арены «Порог» (п. 4.94): круг радиуса 17; удары, что переносят Стража или камни, держатся в пределах 15. */
    public static final double ARENA_RADIUS = 15;
    /**
     * Большие удары не наслаиваются: раз в GUARDIAN_GAP тиков (в ярости — короче, в фазе 2 — длиннее) Страж выбирает
     * один из доступных ({@link #guardianMoves}), не повторяя прошлый.
     */
    public static final int GUARDIAN_GAP = 64, GUARDIAN_GAP_RAGE = 44, GUARDIAN_GAP_SHIELD = 80;
    /**
     * Разлом: топот — по полу к цели бежит светящаяся трещина (FISSURE_WARN тиков), затем из неё по блоку за тик
     * вырастают каменные шипы с кристаллами на 14 блоков: 8 урона и подброс (уйди в сторону). В ярости — три трещины веером.
     */
    public static final int FISSURE_WARN = 16, FISSURE_LENGTH = 14;
    public static final double FISSURE_HALF_WIDTH = 0.9, FISSURE_FAN = 24;
    public static final float FISSURE_DAMAGE = 8f;
    /**
     * Валун: Страж вырывает глыбу из пола и бросает в дальнего (от 7 блоков) по дуге; там, куда упадёт, видна метка.
     * Полёт 22 тика, высота дуги 5; удар — 10 урона в 2.5 блока и отброс.
     */
    public static final int BOULDER_FLIGHT = 22;
    public static final double BOULDER_MIN = 7, BOULDER_RANGE = 22, BOULDER_ARC = 5, BOULDER_RADIUS = 2.5;
    public static final float BOULDER_DAMAGE = 10f;
    /**
     * Шаг сквозь Врата: Страж уходит в арку за спиной, за спиной цели открывается портал (метка видна GATE_SINK тиков),
     * оттуда он выходит с ударом: 8 урона в 3 блока и волна по полу. Не чаще раза в 13 сек.
     */
    public static final int GATE_SINK = 24, GATE_COOLDOWN = 260;
    public static final double GATE_MIN = 5, GATE_BEHIND = 3, GATE_RADIUS = 3;
    public static final float GATE_DAMAGE = 8f;
    /**
     * Прыжок (фаза 3): присед — прыжок к цели по высокой дуге (метка у цели видна весь прыжок) — приземление: 12 урона
     * в 4 блока, отброс, вокруг вырастает венец шипов радиуса 3 и бежит волна.
     */
    public static final double LEAP_HEIGHT = 7, LEAP_RADIUS = 4, LEAP_CROWN = 3;
    public static final float LEAP_DAMAGE = 12f;
    /** Залп плит (фаза 3): сброшенные плиты доспеха летят в игроков одна за другой — 5 урона в 1.3 блока каждая. */
    public static final int VOLLEY_COUNT = 5, VOLLEY_GAP = 4, PLATE_FLIGHT = 14;
    public static final double PLATE_ARC = 2, PLATE_RADIUS = 1.3;
    public static final float PLATE_DAMAGE = 5f;

    /** Большие удары Стража. */
    public enum GuardianMove { SLAM, FISSURE, CHAIN, BOULDER, GATE, LEAP, VOLLEY }

    /**
     * Какие большие удары доступны: фаза, расстояние до цели, видна ли она, готов ли шаг сквозь Врата. В фазе 2 Страж
     * стоит под щитом якорей — только разлом и валун (луч из ядра идёт своим счётом); в фазе 3 — ещё прыжок и залп.
     */
    public static java.util.List<GuardianMove> guardianMoves(int phase, double dist, boolean sees, boolean gateReady) {
        var moves = new java.util.ArrayList<GuardianMove>();
        if (phase != 2) moves.add(GuardianMove.SLAM);
        moves.add(GuardianMove.FISSURE);
        if (phase != 2 && sees && dist > CHAIN_MIN && dist <= CHAIN_RANGE) moves.add(GuardianMove.CHAIN);
        if (sees && dist >= BOULDER_MIN && dist <= BOULDER_RANGE) moves.add(GuardianMove.BOULDER);
        if (phase != 2 && gateReady && dist >= GATE_MIN) moves.add(GuardianMove.GATE);
        if (phase == 3) {
            moves.add(GuardianMove.LEAP);
            moves.add(GuardianMove.VOLLEY);
        }
        return moves;
    }

    /** Точка на дуге броска: доля полёта t (0…1), высота дуги h над прямой — 4·h·t·(1 − t). */
    public static double arc(double t, double h) {
        double c = Math.max(0, Math.min(1, t));
        return 4 * h * c * (1 - c);
    }

    /**
     * Задевает ли трещина разлома точку (dx, dz) от её начала: трещина смотрит по yaw (0 — юг, +z), уже выросла на reach
     * блоков, ширина — FISSURE_HALF_WIDTH в обе стороны.
     */
    public static boolean onFissure(double dx, double dz, double yaw, double reach) {
        double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
        double along = dx * fx + dz * fz, across = Math.abs(-dx * fz + dz * fx);
        return along > -0.5 && along <= reach + 0.5 && across <= FISSURE_HALF_WIDTH;
    }

    /** Направления трещин разлома (градусы к направлению на цель): одна, в ярости — три веером. */
    public static double[] fissureLanes(int phase) {
        return phase == 3 ? new double[]{-FISSURE_FAN, 0, FISSURE_FAN} : new double[]{0};
    }

    /**
     * Куда выйти из Врат: на GATE_BEHIND за спиной цели (от Стража через цель), но не дальше ARENA_RADIUS от центра
     * (cx, cz). Возвращает {x, z}.
     */
    public static double[] gateSpot(double gx, double gz, double tx, double tz, double cx, double cz) {
        double dx = tx - gx, dz = tz - gz, len = Math.hypot(dx, dz);
        if (len < 1e-3) {
            dx = 1;
            dz = 0;
            len = 1;
        }
        double x = tx + dx / len * GATE_BEHIND, z = tz + dz / len * GATE_BEHIND;
        double ox = x - cx, oz = z - cz, d = Math.hypot(ox, oz);
        if (d > ARENA_RADIUS) {
            x = cx + ox / d * ARENA_RADIUS;
            z = cz + oz / d * ARENA_RADIUS;
        }
        return new double[]{x, z};
    }

    /** Точку броска — в пределах арены: если дальше ARENA_RADIUS от центра, придвинуть к нему. Возвращает {x, z}. */
    public static double[] clampToArena(double x, double z, double cx, double cz) {
        return clampTo(x, z, cx, cz, ARENA_RADIUS);
    }

    /** Точка (x, z), притянутая внутрь круга радиуса r вокруг (cx, cz). */
    public static double[] clampTo(double x, double z, double cx, double cz, double r) {
        double ox = x - cx, oz = z - cz, d = Math.hypot(ox, oz);
        if (d <= r) return new double[]{x, z};
        return new double[]{cx + ox / d * r, cz + oz / d * r};
    }

    /** Доля урона, что доходит до Стража при n живых привратниках рядом. */
    public static float linkFactor(int sentinels) {
        return (float) (1 - Math.min(LINK_MAX, Math.max(0, sentinels) * LINK_SHARE));
    }

    /** Поворот луча через age тиков от начала — градусы (полный оборот за SWEEP_TICKS). */
    public static double sweepAngle(int age) {
        return 360.0 * Math.max(0, age) / SWEEP_TICKS;
    }

    /**
     * Задевает ли луч точку (dx, dz) от Стража: луч смотрит по yaw (градусы Minecraft: 0 — юг, +z), длина и толщина —
     * SWEEP_LENGTH, SWEEP_THICK; height — над полом (подпрыгнувший пропускает луч под собой).
     */
    public static boolean inSweep(double dx, double dz, double yaw, double height) {
        double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
        double along = dx * fx + dz * fz, across = Math.abs(-dx * fz + dz * fx);
        return along > 0 && along <= SWEEP_LENGTH && across <= SWEEP_THICK && height < JUMP_CLEAR;
    }

    public static int phase(float health, float max) {
        float f = max <= 0 ? 0 : health / max;
        return f > PHASE_2 ? 1 : f > PHASE_3 ? 2 : 3;
    }

    public static float scaledHealth(float base, int players, double multiplier) {
        return (float) (base * multiplier * (1 + EXTRA_PLAYER * Math.max(0, players - 1)));
    }

    // ---------- Матерь Слизи и её дочери (19.2, п. 4.82) ----------

    /** Матерь — женщина из студня в своём чертоге в Изнанке: 500 здоровья (+50 % за каждого лишнего игрока). */
    public static final float MOTHER_HEALTH = 500f;
    /** Дочь Матери — мини-босс арены лабиринта: 160 здоровья. */
    public static final float DAUGHTER_HEALTH = 160f;
    /** Фазы Матери: ниже 60 % — выводок и растворение в полу, ниже 30 % — слизистый дождь и ярость. */
    public static final float MOTHER_PHASE_2 = 0.6f, MOTHER_PHASE_3 = 0.3f;
    /** Уязвимы к Пламени (огонь, Искра) — урон ×2 — и к Свету: огонёк Фонаря в 4 блоках жжёт по 2 в секунду. */
    public static final float FIRE_MULTIPLIER = 2f;
    public static final double LIGHT_RADIUS = 4;
    public static final float LIGHT_DAMAGE = 2f;
    /** Порченая слизь: живёт 20–35 сек, не дальше OOZE_RADIUS от центра арены (у чертога — CHAMBER_OOZE). */
    public static final int OOZE_LIFE_MIN = 400, OOZE_LIFE_MAX = 700;
    public static final double OOZE_RADIUS = 7, CHAMBER_OOZE = 14;
    /** Дальше этого от центра арены не уходят: арена лабиринта — 16×16, зал чертога — круг радиуса 16. */
    public static final double ARENA_LEASH = 9, CHAMBER_LEASH = 14;
    public static final int MOTHER_REWARD_ESSENCE = 64;
    /** Хлыст: рука тянется плетью на 5 блоков в дуге ±55° перед ней. */
    public static final double LASH_RANGE = 5.0, LASH_HALF_ANGLE = 55;
    public static final float LASH_DAMAGE = 8f, DAUGHTER_LASH_DAMAGE = 6f;
    /** Сгусток слизи: прямое попадание и брызги в 1.5 блока; на полу — порченая слизь. */
    public static final float GLOB_DAMAGE = 4f, GLOB_SPLASH = 2f;
    public static final double GLOB_SPLASH_RADIUS = 1.5;
    /** Объятие: держит в себе до 4 сек; вырваться — нанести ей 30 урона (снаружи или изнутри); 2 урона раз в полсекунды. */
    public static final int EMBRACE_TICKS = 80, EMBRACE_HURT_INTERVAL = 10;
    public static final float EMBRACE_BREAK = 30f, EMBRACE_DAMAGE = 2f;
    /** Выводок: не больше 6 детей сразу; ребёнок, добравшийся до Матери, лечит её на 15. */
    public static final int BROOD_MAX = 6;
    public static final float BROOD_HEAL = 15f;
    /** Растворение: уходит в пол и выныривает под игроком — 9 урона и подброс в 3 блоках. */
    public static final float ERUPT_DAMAGE = 9f;
    public static final double ERUPT_RADIUS = 3;
    /** Слизистый дождь: сгустки падают с потолка 3 секунды, по одному на 5 тиков; 5 урона. */
    public static final int RAIN_TICKS = 60, RAIN_INTERVAL = 5;
    public static final float RAIN_DAMAGE = 5f;
    /** Тинная дочь: тянет к себе игроков в 9 блоках. Плодовитая: детей не больше 4. */
    public static final double MIRE_PULL_RADIUS = 9;
    public static final int DAUGHTER_BROOD_MAX = 4;
    /** Чертог пуст (никого в 32 блоках) столько тиков — Матерь уходит в колыбель, Сердце Выводка возвращается. */
    public static final int CHAMBER_IDLE_RESET = 600;

    /** Фаза Матери по доле здоровья: 1 — выше 60 %, 2 — до 30 %, 3 — ниже. */
    public static int motherPhase(float health, float max) {
        float f = max <= 0 ? 0 : health / max;
        return f > MOTHER_PHASE_2 ? 1 : f > MOTHER_PHASE_3 ? 2 : 3;
    }

    /**
     * Попадает ли хлыст: цель на (dx, dz) от неё (плоскость), смотрит она по yaw (градусы Minecraft: 0 — юг, +z).
     * Дальность — LASH_RANGE (у дочерей — та же), дуга — ±LASH_HALF_ANGLE.
     */
    public static boolean inLash(double dx, double dz, float yaw) {
        return inCone(dx, dz, yaw, LASH_RANGE, LASH_HALF_ANGLE);
    }

    /** Попадает ли точка (dx, dz) от существа в конус перед ним: взгляд yaw (градусы Minecraft), дальность, полуугол. */
    public static boolean inCone(double dx, double dz, float yaw, double range, double halfAngle) {
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > range || d < 1e-6) return d < 1e-6;
        double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
        return (dx * fx + dz * fz) / d >= Math.cos(Math.toRadians(halfAngle));
    }

    /** Вырвался ли пойманный: держит дольше EMBRACE_TICKS или ей нанесли EMBRACE_BREAK урона. */
    public static boolean embraceBroken(int ticks, float damageTaken) {
        return ticks >= EMBRACE_TICKS || damageTaken >= EMBRACE_BREAK;
    }

    // ---------- п. 4.88: новые удары Матери ----------

    /**
     * Пузыри (весь бой): раз в 9 сек по три, на арене не больше пяти; плывут к цели по 0.12 блока за тик, живут 10 сек.
     * Задевший — в пузыре 2 сек (поднимает, не уйти), затем пузырь лопается: 4 урона и Тошнота. Удар по пузырю лопает
     * его без вреда.
     */
    public static final int BUBBLE_COOLDOWN = 180, BUBBLE_COUNT = 3, BUBBLE_MAX = 5, BUBBLE_LIFE = 200, BUBBLE_HOLD = 40;
    public static final double BUBBLE_SPEED = 0.12, BUBBLE_CATCH = 0.75;
    public static final float BUBBLE_DAMAGE = 4f;
    /**
     * Щупальца (весь бой): под тремя игроками (у одного — вокруг него) пол пузырится 1 сек, затем вырастает щупальце —
     * 6 урона и подброс в 1.4 блока; стоит 3.5 сек и раз в 0.75 сек хлещет вокруг на 2.6 блока (3 урона, отброс); 30
     * здоровья (Пламя — вдвое), срубленное растекается.
     */
    public static final int TENDRIL_COOLDOWN = 240, TENDRIL_MAX = 3, TENDRIL_WARN = 20, TENDRIL_LIFE = 70, TENDRIL_SWING = 15;
    public static final double TENDRIL_RISE_RADIUS = 1.4, TENDRIL_REACH = 2.6;
    public static final float TENDRIL_RISE_DAMAGE = 6f, TENDRIL_SWING_DAMAGE = 3f, TENDRIL_HEALTH = 30f;
    /**
     * Зов (фаза 2–3): 2.5 сек от неё расходятся розовые кольца; кто в 18 блоках смотрит на неё (взгляд не дальше 28° от
     * неё), того тянет к ней по 0.2 блока за тик; дотянутого — объятие. Отвести взгляд — и тяга отпускает.
     */
    public static final int LURE_TICKS = 50, LURE_COOLDOWN = 420;
    public static final double LURE_RANGE = 18, LURE_CONE = 28, LURE_PULL = 0.2, LURE_GRAB = 2.4;
    /**
     * Гейзеры (фаза 3): лужи порченой слизи на арене (до 10, ближние к игрокам — первыми; если луж меньше трёх — под
     * самими игроками) взрываются по очереди через 0.2 сек: 1 сек пузырятся, затем столб — 6 урона и подброс в 1.2
     * блока; лужа уходит.
     */
    public static final int GEYSER_COOLDOWN = 300, GEYSER_MAX = 10, GEYSER_MIN_POOLS = 3, GEYSER_WARN = 20, GEYSER_STEP = 4;
    public static final double GEYSER_RADIUS = 1.2;
    public static final float GEYSER_DAMAGE = 6f;
    /**
     * п. 4.96. Прилив (фаза 2+): вал студня сходится от стен к середине — от радиуса арены + 1.5 до 2 по 0.45 блока за
     * тик; кто на полу на гребне — 7 урона, Замедление III на 3 сек, тянет к середине. Спасают прыжок и кувшинки (высота
     * блока).
     */
    public static final int TIDE_COOLDOWN = 380;
    public static final double TIDE_EXTRA = 1.5, TIDE_END = 2, TIDE_SPEED = 0.45;
    public static final float TIDE_DAMAGE = 7f;
    /** Зов колонн: колонны Чертога (вне Чертога — точки на краю арены) бьют сгустками по игрокам, до шести, 5 урона и лужа. */
    public static final int COLUMNS_COOLDOWN = 240, COLUMN_SHOTS = 6, COLUMN_FLIGHT = 22;
    public static final double COLUMN_HEIGHT = 5;
    public static final float COLUMN_DAMAGE = 5f;

    /** Радиус вала прилива через age тиков от начала (арена радиуса leash). */
    public static double tideRadius(int age, double leash) {
        return leash + TIDE_EXTRA - age * TIDE_SPEED;
    }

    /**
     * Скорость броска по дуге: из from в to за ticks тиков при гравитации gravity и сопротивлении drag (доля скорости,
     * что остаётся за тик) — как летят снаряды Minecraft: шаг на v, затем v·drag и минус gravity по y. Возвращает {vx, vy, vz}.
     */
    public static double[] lob(double fx, double fy, double fz, double tx, double ty, double tz, int ticks, double gravity, double drag) {
        double sum = 0, fall = 0, k = 1;
        for (int i = 0; i < ticks; i++) {
            sum += k;                       // путь от начальной скорости: v·(1 + d + d² + …)
            fall += gravity * (sum - k);    // на i-м шаге гравитация уже отняла g·(1 + d + … + d^(i−1))
            k *= drag;
        }
        // смещение за ticks шагов = v·sum − fall (по y)
        return new double[]{(tx - fx) / sum, (ty - fy + fall) / sum, (tz - fz) / sum};
    }

    /** Смотрит ли на неё: взгляд (lx, ly, lz) и направление от глаз к ней (tx, ty, tz) — не дальше LURE_CONE градусов. */
    public static boolean lookingAt(double lx, double ly, double lz, double tx, double ty, double tz) {
        double ll = Math.sqrt(lx * lx + ly * ly + lz * lz), tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (ll < 1e-6 || tl < 1e-6) return false;
        return (lx * tx + ly * ty + lz * tz) / (ll * tl) >= Math.cos(Math.toRadians(LURE_CONE));
    }

    /**
     * Порядок гейзеров: индексы луж (x, z) по расстоянию до ближнего игрока, не больше max. Без игроков — как есть.
     */
    public static int[] geyserOrder(double[][] pools, double[][] players, int max) {
        Integer[] idx = new Integer[pools.length];
        double[] d = new double[pools.length];
        for (int i = 0; i < pools.length; i++) {
            idx[i] = i;
            double best = Double.MAX_VALUE;
            for (double[] p : players) best = Math.min(best, Math.hypot(pools[i][0] - p[0], pools[i][1] - p[1]));
            d[i] = players.length == 0 ? i : best;
        }
        java.util.Arrays.sort(idx, (a, b) -> Double.compare(d[a], d[b]));
        int n = Math.min(max, pools.length);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = idx[i];
        return out;
    }

    /** Какая из трёх дочерей у лабиринта: по его началу (одинаково при каждой загрузке). */
    public static int daughterVariant(long labyrinthStart) {
        long h = labyrinthStart * 0x9E3779B97F4A7C15L;
        return Math.floorMod((int) (h ^ (h >>> 29)), 3);
    }

    // ---------- п. 4.95: дочери — прыжок с брызгами; Едкая — друзы и кислотный дождь; Тинная — трясина и камышовая
    //            волна; Плодовитая — кладка и вихрь пыльцы ----------

    /** Пол арены лабиринта — 14×14 вокруг Сердца: куда дочь прыгает и где ложатся её удары — не дальше 6 блоков от центра. */
    public static final double LAIR_RADIUS = 6;
    /**
     * Прыжок (все дочери): присела — прыжок по дуге к цели (метка видна весь полёт) — шлепок: 7 урона в 2.6 блока,
     * от места по полу бежит кольцо брызг до 6 блоков (4 урона, перепрыгни). Цель — от 4 до 12 блоков.
     */
    public static final int DAUGHTER_LEAP_FLIGHT = 16;
    public static final double DAUGHTER_LEAP_MIN = 4, DAUGHTER_LEAP_RANGE = 12, DAUGHTER_LEAP_ARC = 3.5, DAUGHTER_LEAP_RADIUS = 2.6;
    public static final float DAUGHTER_LEAP_DAMAGE = 7f;
    public static final double SPLASH_RING_MAX = 6, RING_STEP = 0.5;
    public static final float SPLASH_RING_DAMAGE = 4f;
    /** Едкая — друзы: ладони в пол, к цели веером бегут три полосы (CRYSTAL_WARN тиков), из них — кислотные кристаллы на 8 блоков: 6 урона и Отравление. */
    public static final int CRYSTAL_WARN = 12, CRYSTAL_LENGTH = 8;
    public static final double CRYSTAL_FAN = 26;
    public static final float CRYSTAL_DAMAGE = 6f;
    /** Едкая — кислотный дождь: над каждым врагом круг (ACID_WARN тиков), затем 2.5 сек капает кислота: 2 урона раз в 10 тиков и Отравление. */
    public static final int ACID_WARN = 20, ACID_TICKS = 50;
    public static final double ACID_RADIUS = 2.2;
    public static final float ACID_DAMAGE = 2f;
    /** Тинная — трясина: под каждым врагом бурлит ил (BOG_WARN тиков) — выплеск: 6 урона, подброс и вязнет на 2 сек. */
    public static final int BOG_WARN = 22, BOG_ROOT = 40;
    public static final double BOG_RADIUS = 1.8;
    public static final float BOG_DAMAGE = 6f;
    /** Тинная — камышовая волна: от неё кругом бежит кольцо камыша до 7 блоков — 6 урона и подброс (перепрыгни). */
    public static final double REED_MAX = 7;
    public static final float REED_DAMAGE = 6f;
    /** Плодовитая — кладка: три яйца-пузыря с зародышем; через 5 сек из каждого вылупляется слизень, удар лопает яйцо. */
    public static final int EGG_COUNT = 3, EGG_HATCH = 100;
    /** Плодовитая — вихрь пыльцы: лепестки кругом в 6 блоках — 3 урона, Слабость, Тошнота и отброс наружу. */
    public static final double POLLEN_RADIUS = 6;
    public static final float POLLEN_DAMAGE = 3f;

    /** Ходы дочери (кроме хлыста — он у всех в ближнем бою): прыжок у всех, остальное — по виду. */
    public enum DaughterMove { LEAP, CRYSTALS, ACID, BOG, REEDS, EGGS, POLLEN, SPIT, PULL, BIRTH }

    /**
     * Что дочь kind (0 — Едкая, 1 — Тинная, 2 — Плодовитая) может начать на расстоянии dist: прыжок — к цели от 4 до
     * 12 блоков; свои силы — Едкая: сгустки (от 3), друзы (до 10), дождь; Тинная: тяга (2.5–9), трясина, камыш (до 6);
     * Плодовитая: роды и кладка (пока детей меньше 4), пыльца (до 5).
     */
    public static java.util.List<DaughterMove> daughterMoves(int kind, double dist, int brood) {
        var m = new java.util.ArrayList<DaughterMove>();
        if (dist >= DAUGHTER_LEAP_MIN && dist <= DAUGHTER_LEAP_RANGE) m.add(DaughterMove.LEAP);
        switch (kind) {
            case 0 -> {
                if (dist >= 3) m.add(DaughterMove.SPIT);
                if (dist <= 10) m.add(DaughterMove.CRYSTALS);
                m.add(DaughterMove.ACID);
            }
            case 1 -> {
                if (dist > 2.5 && dist < MIRE_PULL_RADIUS) m.add(DaughterMove.PULL);
                m.add(DaughterMove.BOG);
                if (dist <= REED_MAX - 1) m.add(DaughterMove.REEDS);
            }
            default -> {
                if (brood < DAUGHTER_BROOD_MAX) {
                    m.add(DaughterMove.BIRTH);
                    m.add(DaughterMove.EGGS);
                }
                if (dist <= POLLEN_RADIUS - 1) m.add(DaughterMove.POLLEN);
            }
        }
        return m;
    }

    // ---------- Безмолвный Хор (19.3) ----------

    public static final float CHOIR_HEALTH = 180f;
    /** п. 4.85: голос-солист — мини-босс арены лабиринта (один из трёх). */
    public static final float SOLO_HEALTH = 170f;
    /** Глушитель гасит печати в этом радиусе от себя. */
    public static final double CHOIR_SILENCE_RADIUS = 24;
    /** Целитель: раз в 3 сек +6 HP остальным. */
    public static final int HEAL_INTERVAL = 60;
    public static final float HEAL_AMOUNT = 6f;
    /** Вестник: раз в 6 сек +1 временного Помутнения всем у арены. */
    public static final int HERALD_INTERVAL = 120;
    public static final int HERALD_WARP = 1;
    /** Нота: раз в 3.5 сек каждая фигура бьёт ближайшего игрока на 4 (магия). */
    public static final int NOTE_INTERVAL = 70;
    public static final float NOTE_DAMAGE = 4f;
    public static final double CHOIR_RANGE = 24;
    /** Фигуры парят по кругу радиуса 4 в 1.5 блока над полом (достать мечом можно), круг — за 30 сек. */
    public static final double ORBIT_RADIUS = 4, HOVER = 1.5;
    public static final int ORBIT_TICKS = 600;

    // ---------- п. 4.85: песни голосов, ноты-снаряды, хорал, Собор ----------

    /** В Соборе Хор кружит шире — над серединой нефа. */
    public static final double CATHEDRAL_ORBIT = 8;
    /** …и вытянут вдоль него (п. 4.120): по кругу голоса пролетали сквозь колонны. Просвет между ними — 5,5 от оси, крыло — 1,9. */
    public static final double CATHEDRAL_ORBIT_X = 3.5, CATHEDRAL_CLEAR = 5.5, CHOIR_WING = 1.9;
    /** Нота: 0.42 блока за тик, доворачивает к цели, живёт 5 сек; отбитая ударом — бьёт голос вдвое. */
    public static final double NOTE_SPEED = 0.42, NOTE_TURN = 0.1;
    public static final int NOTE_LIFE = 100;
    /** Глушитель: волна тишины — кольцо по полу от него, 0.5 блока за тик до 10; задетый — 5 урона и 5 сек без печатей. */
    public static final int HUSH_INTERVAL = 160, HUSH_SILENCE = 100;
    public static final double HUSH_RADIUS = 10, HUSH_SPEED = 0.5;
    public static final float HUSH_DAMAGE = 5f;
    /** Вестник: вопль — конус к цели 8 блоков ±35°: 7 урона, отброс, Тьма на 3 сек. */
    public static final int SHRIEK_INTERVAL = 140;
    public static final double SHRIEK_RANGE = 8, SHRIEK_HALF_ANGLE = 35;
    public static final float SHRIEK_DAMAGE = 7f;
    /** Целитель: покров — самая раненая фигура (у солиста — сам) неуязвима 3.5 сек; иначе колыбельная в 10 блоках. */
    public static final int SANCTUARY_INTERVAL = 220, SANCTUARY_TICKS = 70;
    public static final double LULLABY_RADIUS = 10;
    /** Покров — если доля здоровья ниже этой (у солиста — ниже SOLO_SANCTUARY). */
    public static final double SANCTUARY_BELOW = 0.75, SOLO_SANCTUARY = 0.6;
    /** Солист-Целитель лечит себя: раз в 3 сек +4. */
    public static final float SOLO_HEAL = 4f;
    /** Хорал: раз в 20 сек (пока поют двое и больше) — три кольца от середины нефа, 0.4 блока за тик до 16; кто не подпрыгнул — 6 урона. */
    public static final int CHORUS_INTERVAL = 400, CHORUS_RINGS = 3, CHORUS_GAP = 18, CHORUS_LEAD = 14;
    public static final double CHORUS_SPEED = 0.4, CHORUS_RADIUS = 16;
    public static final float CHORUS_DAMAGE = 6f;
    /** Ширина кольца волны; кто выше пола на JUMP_CLEAR — перепрыгнул. */
    public static final double RING_BAND = 0.9, JUMP_CLEAR = 0.6;

    // ---------- п. 4.95: новые песни голосов (солисты лабиринта и Собор) ----------

    /** Веер нот: каждая третья нота — пять сразу веером через 24° (доворачивают к цели и сходятся на ней). */
    public static final int VOLLEY_EVERY = 3, VOLLEY_NOTES = 5;
    public static final float VOLLEY_SPREAD = 24f;
    /** Особая песнь голоса — раз в 11–16 сек (в Соборе реже: там поют трое). */
    public static final int SONG_INTERVAL_SILENCER = 220, SONG_INTERVAL_HERALD = 300, SONG_INTERVAL_HEALER = 320;
    public static final double CATHEDRAL_SONG_SLOWER = 1.5;
    /** Глушитель: столпы тишины — метки под игроками и рядом, потом столп: 6 урона в 1.6 блока и 4 сек без печатей. */
    public static final int PILLAR_COUNT = 4, PILLAR_SILENCE = 80;
    public static final double PILLAR_RADIUS = 1.6, PILLAR_SCATTER = 3.5;
    public static final float PILLAR_DAMAGE = 6f;
    /** Вестник: фанфара — 2 сек набирает воздух, потом бьёт всех в 18 блоках, кого видит: 9 урона, отброс, Тьма. За колонной — цел. */
    public static final double FANFARE_RANGE = 18;
    public static final float FANFARE_DAMAGE = 9f;
    /** Целитель: цветущие круги — три круга 8 сек, каждый раз в секунду +3 ей; кто простоял в круге секунду — растоптал. */
    public static final int BLOOM_COUNT = 3, BLOOM_TICKS = 160, BLOOM_PULSE = 20, BLOOM_TRAMPLE = 20;
    public static final double BLOOM_RADIUS = 1.4, BLOOM_RING = 4.5;
    public static final float BLOOM_HEAL = 3f;

    /** Повороты нот веера: count лучей через spread градусов, посередине — yaw. */
    public static float[] volleyYaws(float yaw, int count, float spread) {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) out[i] = yaw + (i - (count - 1) / 2f) * spread;
        return out;
    }

    /** Места цветущих кругов: count точек поровну на кольце радиуса ring вокруг (cx, cz), первая — под углом a0. */
    public static double[][] bloomSpots(double cx, double cz, int count, double ring, double a0) {
        double[][] out = new double[count][];
        for (int i = 0; i < count; i++) {
            double a = a0 + Math.PI * 2 * i / count;
            out[i] = new double[]{cx + Math.cos(a) * ring, cz + Math.sin(a) * ring};
        }
        return out;
    }

    // ---------- п. 4.97: полный Хор в Соборе — орган, Безмолвный колокол, плач витражей ----------

    /**
     * Орган: шесть дорожек по 3 блока вдоль нефа от труб; через ORGAN_WARN тиков (дорожки светятся) по чётным катится
     * звуковая стена (ORGAN_SPEED блока за тик), ещё через ORGAN_GAP — по нечётным: 7 урона и отброс вдоль нефа.
     * Спасение — шаг вбок на тёмную дорожку, потом обратно.
     */
    public static final int ORGAN_INTERVAL = 460, ORGAN_WARN = 26, ORGAN_GAP = 34, ORGAN_LANES = 6;
    public static final double ORGAN_LANE = 3, ORGAN_SPEED = 1.5;
    public static final float ORGAN_DAMAGE = 7f;
    /**
     * Безмолвный колокол: качнулся трижды (TOLL_WARN тиков), по полу светится граница — круг TOLL_RADIUS под ним; затем
     * удар: кто в круге — 9 урона, отброс от середины, 5 сек без печатей. Спасение — выбежать из круга.
     */
    public static final int TOLL_INTERVAL = 620, TOLL_WARN = 50, TOLL_HUSH = 100;
    public static final double TOLL_RADIUS = 8.5;
    public static final float TOLL_DAMAGE = 9f;
    /** Плач витражей: пал голос — каждое окно его цвета выпускает два осколка-ноты в ближнего игрока (через 6 тиков). */
    public static final int LAMENT_SHARDS = 2, LAMENT_GAP = 6;

    /** Смещение середины дорожки органа lane поперёк нефа (дорожки поровну по обе стороны оси). */
    public static double organOffset(int lane) {
        return organOffset(lane, ORGAN_LANES);
    }

    public static double organOffset(int lane, int lanes) {
        return (lane - (lanes - 1) / 2.0) * ORGAN_LANE;
    }

    /** На какой дорожке органа тот, кто в across блоках поперёк оси (−1 — вне дорожек). */
    public static int organLane(double across) {
        return organLane(across, ORGAN_LANES);
    }

    public static int organLane(double across, int lanes) {
        int lane = (int) Math.floor(across / ORGAN_LANE + lanes / 2.0);
        return lane >= 0 && lane < lanes ? lane : -1;
    }

    /** Звучит ли дорожка lane в волне parity (0 — первая волна, чётные дорожки; 1 — вторая, нечётные). */
    public static boolean organSounds(int lane, int parity) {
        return lane >= 0 && lane % 2 == parity;
    }

    /** Где фронт звуковой стены органа через age тиков после начала волны (−1 — ещё светятся дорожки). */
    public static double organFront(int age) {
        return age < ORGAN_WARN ? -1 : (age - ORGAN_WARN) * ORGAN_SPEED;
    }

    /** Накрывает ли удар колокола того, кто в dist от середины круга. */
    public static boolean tollHits(double dist, double radius) {
        return dist < radius;
    }

    /** Радиус кольца волны через age тиков. */
    public static double ringRadius(int age, double speed) {
        return Math.max(0, age) * speed;
    }

    /** Задевает ли кольцо радиуса radius того, кто в dist от его середины и на height над полом. */
    public static boolean ringHits(double dist, double radius, double height) {
        return Math.abs(dist - radius) <= RING_BAND && height < JUMP_CLEAR;
    }

    /** Кого укрыть покровом: номер фигуры с наименьшей долей здоровья ниже below; −1 — все целы. */
    public static int mostWounded(float[] health, float[] max, double below) {
        int best = -1;
        double bestF = below;
        for (int i = 0; i < health.length; i++) {
            if (max[i] <= 0) continue;
            double f = health[i] / max[i];
            if (f < bestF) {
                bestF = f;
                best = i;
            }
        }
        return best;
    }

    /** Какой голос Хора стережёт арену лабиринта: по его началу (одинаково при каждой загрузке, иначе, чем дочери). */
    public static int voiceVariant(long labyrinthStart) {
        long h = (labyrinthStart ^ 0x5DEECE66DL) * 0xC2B2AE3D27D4EB4FL;
        return Math.floorMod((int) (h ^ (h >>> 31)), 3);
    }

    /**
     * Порядок Хора: Глушитель (0), Вестник (1), Целитель (2). Голос может умолкнуть, только когда умолкли все
     * раньше него; иначе Хор подхватывает его и он встаёт с полным здоровьем.
     */
    public static boolean mayFall(int voice, boolean[] alive) {
        for (int i = 0; i < voice && i < alive.length; i++) if (alive[i]) return false;
        return true;
    }

    /** Смещение руны i от центра арены: {dx, dz}. Та же формула ставит плиты рун в структуре «Порог». */
    public static int[] runeOffset(int i) {
        double a = 2 * Math.PI * i / RUNE_COUNT;
        return new int[]{(int) Math.round(Math.cos(a) * RUNE_RING), (int) Math.round(Math.sin(a) * RUNE_RING)};
    }

    /**
     * Углы (x, y, z) поворота, заданного кватернионом, в порядке ZYX, как у костей GeckoLib (п. 4.118). Своё разложение: у JOML
     * ошибка в углах, когда поворот вокруг вертикали больше прямого, а ровно на 90° (лепестки по бокам юбки) x и z
     * неразличимы — тогда z остаётся прежним ({@code keep}).
     */
    public static double[] angles(double x, double y, double z, double w, double keep) {
        double r00 = 1 - 2 * (y * y + z * z), r10 = 2 * (x * y + w * z), r20 = 2 * (x * z - w * y), r21 = 2 * (y * z + w * x), r22 = 1 - 2 * (x * x + y * y);
        if (Math.hypot(r21, r22) > 2e-3) return new double[]{Math.atan2(r21, r22), Math.asin(Math.max(-1, Math.min(1, -r20))), Math.atan2(r10, r00)};
        double r01 = 2 * (x * y - w * z), r11 = 1 - 2 * (x * x + z * z);
        return r20 < 0 ? new double[]{keep + Math.atan2(r01, r11), Math.PI / 2, keep} : new double[]{-keep + Math.atan2(-r01, r11), -Math.PI / 2, keep};
    }
}
