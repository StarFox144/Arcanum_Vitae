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
    public static final double CATHEDRAL_ORBIT = 6.5;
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
}
