package arcanum.boss.logic;

/**
 * Ткач Миров (19.4) и его арена — Сердце Изнанки. Числа и геометрия без классов Minecraft. Координаты арены —
 * от её центра: x на восток, z на юг, пол — y = 0, игроки стоят на y = 1.
 */
public final class WeaverMath {
    private WeaverMath() {}

    public static final float HEALTH = 800f;
    /** Фазы: 100–60 % — нити; 60–30 % — поле Плетения (щит, пока не связаны три нити); 30–0 % — эхо боссов. */
    public static final float PHASE_2 = 0.60f;
    public static final float PHASE_3 = 0.30f;
    /** Эхо прошлых боссов — 30 % их здоровья. */
    public static final float ECHO_FRACTION = 0.3f;

    /** Нити: новая раз в 2 / 3 / 1.5 сек по фазам; секунду тлеет, 3 сек режет. */
    public static final int[] THREAD_INTERVAL = {40, 60, 30};
    public static final int THREAD_WARN = 20;
    public static final int THREAD_LIFE = 80;
    public static final float THREAD_DAMAGE = 4f;
    public static final int THREAD_WARP = 1;
    /** Нить натянута на высоте 0.6 над полом: перепрыгнуть можно. */
    public static final double THREAD_HEIGHT = 0.6;
    public static final double THREAD_WIDTH = 0.6;
    /** Концы нитей — на окружности этого радиуса. */
    public static final double THREAD_RING = 14;

    /** Удар нитью по ближайшему игроку. */
    public static final int WHIP_INTERVAL = 80;
    public static final float WHIP_DAMAGE = 5f;

    /** Поле Плетения: 3 нити; эссенции падают на арену раз в 8 сек. */
    public static final int LINKS = 3;
    public static final int DROP_INTERVAL = 160;
    public static final int MAX_LOOSE_CRYSTALS = 8;
    public static final float WRONG_LINK_DAMAGE = 2f;

    /** Ткач парит по кругу радиуса 6 в 2 блоках над полом. */
    public static final double ORBIT_RADIUS = 6, HOVER = 2;
    public static final int ORBIT_TICKS = 800;
    public static final double RANGE = 32;
    public static final int RESET_IDLE = 400;

    /** Арена: диск радиуса 16, руны на 9 и 15, рамка домой на юге, точка прибытия — перед ней. */
    public static final int FLOOR_RADIUS = 16;
    public static final int CLEAR_HEIGHT = 24;
    public static final int[] ARRIVAL = {0, 12};
    public static final int FRAME_Z = 14;
    /** Пьедесталы алтаря — 8 в 3 блоках от центрального, Матрица — в 2 блоках над ним. */
    public static final int[][] PEDESTALS = {{3, 0}, {-3, 0}, {0, 3}, {0, -3}, {2, 2}, {2, -2}, {-2, 2}, {-2, -2}};
    /** п. 4.87: Великий станок — вертикальное кольцо радиуса 5 на севере арены (центр на высоте 6), нити — цепи. */
    public static final int LOOM_Z = -15, LOOM_Y = 6, LOOM_R = 5;

    /** Клетка (dx, dy от пола) в плоскости станка: 2 — кольцо, 1 — внутри (нити и полотно), 0 — снаружи. */
    public static int loomCell(int dx, int dy) {
        double d = Math.hypot(dx, dy - LOOM_Y);
        return d >= LOOM_R - 0.5 && d < LOOM_R + 0.5 ? 2 : d < LOOM_R - 0.5 ? 1 : 0;
    }

    public static int phase(float health, float max) {
        float f = max <= 0 ? 0 : health / max;
        return f > PHASE_2 ? 1 : f > PHASE_3 ? 2 : 3;
    }

    /**
     * Клетки нити k (0–2) поля Плетения: {якорь A, узел, якорь C}, каждая — {dx, dz}. Три нити — на радиусе 10–11
     * под 30°, 150° и 270°, клетки в ряд через одну; рамка домой на юге им не мешает.
     */
    public static int[][] linkCells(int k) {
        return switch (k) {
            case 0 -> new int[][]{{10, 4}, {10, 6}, {10, 8}};
            case 1 -> new int[][]{{-10, 8}, {-10, 6}, {-10, 4}};
            default -> new int[][]{{-2, -11}, {0, -11}, {2, -11}};
        };
    }

    /** Концы нити: хорда окружности THREAD_RING по двум углам (радианы). {x1, z1, x2, z2}. */
    public static double[] chord(double a, double b) {
        return new double[]{Math.cos(a) * THREAD_RING, Math.sin(a) * THREAD_RING, Math.cos(b) * THREAD_RING, Math.sin(b) * THREAD_RING};
    }

    /**
     * п. 4.87: нити ложатся параллельно — ось плетения поворачивается на THREAD_TURN с каждой нитью, новая нить — на
     * свободном смещении (не ближе THREAD_GAP к живым). Живые нити почти параллельны и не перекрещиваются на арене.
     */
    public static final double THREAD_TURN = 0.12, THREAD_GAP = 4, THREAD_SPAN = 10;

    /** Нить по оси theta (радианы, направление (cos, sin) в x–z) на смещении offset от центра: концы на окружности THREAD_RING. */
    public static double[] parallelChord(double theta, double offset) {
        double dx = Math.cos(theta), dz = Math.sin(theta), nx = -dz, nz = dx;
        double h = Math.sqrt(Math.max(0, THREAD_RING * THREAD_RING - offset * offset));
        return new double[]{nx * offset - dx * h, nz * offset - dz * h, nx * offset + dx * h, nz * offset + dz * h};
    }

    /** Смещение точки (dx, dz) от центра поперёк оси theta (знак — по нормали (−sin, cos)). */
    public static double across(double dx, double dz, double theta) {
        return -dx * Math.sin(theta) + dz * Math.cos(theta);
    }

    /**
     * Свободное смещение для новой нити: целые от −THREAD_SPAN до THREAD_SPAN не ближе THREAD_GAP ко всем used; из
     * подходящих — по roll ∈ [0, 1); если подходящих нет — самое далёкое от занятых.
     */
    public static double freeOffset(double[] used, double roll) {
        java.util.List<Integer> ok = new java.util.ArrayList<>();
        int best = 0;
        double bestGap = -1;
        for (int o = (int) -THREAD_SPAN; o <= THREAD_SPAN; o++) {
            double gap = Double.MAX_VALUE;
            for (double u : used) gap = Math.min(gap, Math.abs(o - u));
            if (gap >= THREAD_GAP) ok.add(o);
            if (gap > bestGap) {
                bestGap = gap;
                best = o;
            }
        }
        if (ok.isEmpty()) return best;
        return ok.get(Math.min(ok.size() - 1, (int) (roll * ok.size())));
    }

    /** Расстояние от точки (px, pz) до отрезка (x1, z1)–(x2, z2) на плоскости. */
    public static double segmentDistance(double x1, double z1, double x2, double z2, double px, double pz) {
        double dx = x2 - x1, dz = z2 - z1;
        double len = dx * dx + dz * dz;
        double t = len <= 0 ? 0 : Math.max(0, Math.min(1, ((px - x1) * dx + (pz - z1) * dz) / len));
        double cx = x1 + t * dx - px, cz = z1 + t * dz - pz;
        return Math.sqrt(cx * cx + cz * cz);
    }

    /**
     * Задевает ли нить на высоте floor + THREAD_HEIGHT того, кто стоит ногами на feetY над полом floor: близко
     * по плоскости и не перепрыгнул (ступни ниже нити).
     */
    public static boolean touches(double[] c, double px, double pz, double feetAboveFloor) {
        if (feetAboveFloor > THREAD_HEIGHT - 0.05 || feetAboveFloor < -0.5) return false;
        return segmentDistance(c[0], c[1], c[2], c[3], px, pz) < THREAD_WIDTH;
    }

    // ---------- п. 4.87: челнок, петля, основа, разрыв ----------

    /** Челнок: раз в 7 сек в самого дальнего игрока; 0.7 блока за тик, до 18 блоков (или 3.5 сек) — и назад к Ткачу. */
    public static final int SHUTTLE_INTERVAL = 140;
    public static final double SHUTTLE_SPEED = 0.7, SHUTTLE_RANGE = 18;
    public static final int SHUTTLE_LIFE = 140;
    public static final float SHUTTLE_DAMAGE = 5f;
    public static final int SHUTTLE_SLOW = 60;
    /** Отбитый ударом челнок летит в Ткача: 30 урона (щит поля его не держит) и 3 сек без плетения. */
    public static final float SHUTTLE_REFLECT_DAMAGE = 30f;
    public static final int STAGGER = 60;

    /** Пора ли челноку назад: пролетел дальность или половину жизни. */
    public static boolean shuttleTurns(double flown, int age) {
        return flown >= SHUTTLE_RANGE || age >= SHUTTLE_LIFE / 2;
    }

    /** Петля: раз в 9 сек под ногами до 4 игроков; через 1.5 сек затягивается — 3 урона и 1.5 сек на месте. */
    public static final int SNARE_INTERVAL = 180, SNARE_WARN = 30, SNARE_ROOT = 30, SNARE_MAX = 4;
    public static final double SNARE_RADIUS = 1.6;
    public static final float SNARE_DAMAGE = 3f;

    /** Внутри ли петли (смещение от её центра; dy — ступни над полом). */
    public static boolean inSnare(double dx, double dz, double dy) {
        return dy > -0.5 && dy < 1.5 && dx * dx + dz * dz <= SNARE_RADIUS * SNARE_RADIUS;
    }

    /**
     * Основа (фаза 2–3): раз в 8 сек — 5 полос через 3 блока через всю арену, вдоль оси нитей (никогда
     * крест-накрест с ними); 1.5 сек тлеют, 1 сек жгут — 5 урона. Между полосами — 1.6 блока безопасного пола.
     */
    public static final int WARP_INTERVAL = 160, WARP_WARN = 30, WARP_BURN = 20, WARP_STRIPES = 5;
    public static final double WARP_GAP = 3, WARP_HALF = 0.7;
    public static final float WARP_DAMAGE = 5f;

    /** Смещения полос поперёк их направления (от центра арены): через WARP_GAP, сдвинуты на shift. */
    public static double[] stripeOffsets(double shift) {
        double[] out = new double[WARP_STRIPES];
        for (int i = 0; i < WARP_STRIPES; i++) out[i] = (i - (WARP_STRIPES - 1) / 2.0) * WARP_GAP + shift;
        return out;
    }

    /** Стоит ли на полосе тот, кто в across от центра поперёк полос и feetAboveFloor над полом. */
    public static boolean onStripe(double across, double shift, double feetAboveFloor) {
        if (feetAboveFloor > 1.0 || feetAboveFloor < -0.5) return false;
        for (double o : stripeOffsets(shift)) if (Math.abs(across - o) <= WARP_HALF) return true;
        return false;
    }

    /** Половина длины полосы со смещением o — по краю диска арены. */
    public static double stripeHalfLength(double o) {
        double r = FLOOR_RADIUS - 0.5;
        return Math.abs(o) >= r ? 0 : Math.sqrt(r * r - o * o);
    }

    /** Разрыв (фаза 3): раз в 10 сек, не больше двух; 6 сек тянет всех в 7 блоках; в 1.5 блока — 3 урона в сек и +1 Помутнения. */
    public static final int RIFT_INTERVAL = 200, RIFT_LIFE = 120, RIFT_MAX = 2;
    public static final double RIFT_PULL = 7, RIFT_CORE = 1.5;
    public static final float RIFT_DAMAGE = 3f;

    /** Сила притяжения разрыва за тик на расстоянии d (по плоскости): у края слабее шага, у ядра — не уйти. */
    public static double riftPull(double d) {
        if (d > RIFT_PULL || d < 0.3) return 0;
        return 0.035 + 0.09 * (1 - d / RIFT_PULL);
    }

    // ---------- п. 4.98: прялка, полог, иглы ----------

    /** Прялка: нить от середины арены по щиколотку тлеет на месте REEL_WARN тиков, потом за REEL_SWEEP обходит круг. */
    public static final int REEL_INTERVAL = 360, REEL_WARN = 30, REEL_SWEEP = 60, REEL_FIRST = 240;
    public static final double REEL_LENGTH = FLOOR_RADIUS + 0.5, REEL_HEIGHT = 0.45, REEL_CLEAR = 0.9, REEL_INNER = 1.2, REEL_WIDTH = 0.7;
    /** Высота Ткача над полом во время прялки — над Матрицей алтаря (она в 2–3 блоках над полом), а не в ней. */
    public static final double REEL_HOVER = 4.2;
    public static final float REEL_DAMAGE = 6f;

    /** Угол нити (радианы, от +x к +z) на тике age хода: до конца тления — стартовый, потом ровно круг. */
    public static double reelAngle(double start, int age) {
        if (age <= REEL_WARN) return start;
        return start + Math.PI * 2 * Math.min(1.0, (age - REEL_WARN) / (double) REEL_SWEEP);
    }

    /** Прошла ли нить, повернувшись от угла from до to (to ≥ from), по точке (dx, dz от середины; ноги над полом). */
    public static boolean reelSweeps(double from, double to, double dx, double dz, double feetAboveFloor) {
        if (feetAboveFloor > REEL_CLEAR || feetAboveFloor < -1) return false;
        double r = Math.hypot(dx, dz);
        if (r < REEL_INNER || r > REEL_LENGTH) return false;
        double pad = REEL_WIDTH / r, rel = Math.atan2(dz, dx) - (from - pad);
        rel -= Math.floor(rel / (Math.PI * 2)) * Math.PI * 2;
        return rel <= (to - from) + 2 * pad;
    }

    /** Полог: звёздное полотно падает на всю арену через CANOPY_WARN тиков; спасают только прорехи радиуса CANOPY_HOLE. */
    public static final int CANOPY_INTERVAL = 420, CANOPY_WARN = 60, CANOPY_FIRST = 140;
    public static final double CANOPY_HOLE = 2.2, CANOPY_MIN_R = 6, CANOPY_MAX_R = 10.5, CANOPY_HEIGHT = 12, CANOPY_GAP = 6;
    public static final float CANOPY_DAMAGE = 8f;

    /** Сколько прорех: на одну больше, чем игроков, но от двух до четырёх. */
    public static int canopyCount(int players) {
        return Math.max(2, Math.min(4, players + 1));
    }

    /**
     * Прорехи по зерну — одинаково на сервере и у клиента (он рисует полотно с дырами сам): по кругу равными долями с
     * разбросом в четверть доли, радиус 6–10,5. Так соседние прорехи не ближе CANOPY_GAP, а на алтарь и катушки не
     * попадают.
     */
    public static double[][] canopyHoles(long seed, int n) {
        java.util.Random r = new java.util.Random(seed);
        double base = r.nextDouble() * Math.PI * 2;
        double[][] out = new double[n][2];
        for (int i = 0; i < n; i++) {
            double a = base + Math.PI * 2 * i / n + (r.nextDouble() - 0.5) * (Math.PI / (2 * n));
            double d = CANOPY_MIN_R + r.nextDouble() * (CANOPY_MAX_R - CANOPY_MIN_R);
            out[i][0] = Math.cos(a) * d;
            out[i][1] = Math.sin(a) * d;
        }
        return out;
    }

    /** В прорехе ли точка (dx, dz от середины). */
    public static boolean inHole(double[][] holes, double dx, double dz) {
        for (double[] h : holes) if (Math.hypot(dx - h[0], dz - h[1]) <= CANOPY_HOLE) return true;
        return false;
    }

    /** Иглы: каждому игроку (до NEEDLE_MAX) — NEEDLE_COUNT игл туда, где он стоит; метка через NEEDLE_GAP, удар через NEEDLE_DELAY. */
    public static final int NEEDLE_INTERVAL = 300, NEEDLE_COUNT = 5, NEEDLE_GAP = 9, NEEDLE_DELAY = 18, NEEDLE_MAX = 4, NEEDLE_FIRST = 100;
    public static final double NEEDLE_RADIUS = 1.3, NEEDLE_HEIGHT = 14;
    public static final float NEEDLE_DAMAGE = 4f;

    /** Задела ли игла точку (dx, dz от места удара; ноги над полом). */
    public static boolean needleHits(double dx, double dz, double feetAboveFloor) {
        return dx * dx + dz * dz <= NEEDLE_RADIUS * NEEDLE_RADIUS && feetAboveFloor > -1 && feetAboveFloor < 2.5;
    }
}
