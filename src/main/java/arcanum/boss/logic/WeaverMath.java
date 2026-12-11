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
}
