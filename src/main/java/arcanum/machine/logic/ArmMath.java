package arcanum.machine.logic;

/** Рука Сборочного стана (п. 4.133): плечо и предплечье достают до точки, локоть смотрит вверх. Без классов Minecraft. */
public final class ArmMath {
    private ArmMath() {}

    /** Длины звеньев в пикселях модели — как в GenArt (ARM_A, ARM_B). */
    public static final float UPPER = 15f, FORE = 14f;

    /** Повороты костей: yaw и pitch плеча, сгиб локтя, наклон кисти, чтобы пальцы смотрели вниз. Углы в радианах. */
    public record Pose(float yaw, float pitch, float elbow, float hand) {}

    /** dx, dy, dz — от плеча до запястья в пикселях модели (x вправо, z назад). Слишком дальнюю точку рука просто тянется достать. */
    public static Pose solve(double dx, double dy, double dz) {
        double flat = Math.hypot(dx, dz), len = Math.sqrt(flat * flat + dy * dy);
        double l = Math.max(Math.abs(UPPER - FORE) + 0.5, Math.min(UPPER + FORE - 0.3, len));
        double lift = Math.atan2(dy, flat);
        double shoulder = Math.acos(clamp((UPPER * UPPER + l * l - FORE * FORE) / (2 * UPPER * l)));
        double inner = Math.acos(clamp((UPPER * UPPER + FORE * FORE - l * l) / (2 * UPPER * FORE)));
        double pitch = lift + shoulder, elbow = -(Math.PI - inner);
        return new Pose((float) Math.atan2(dx, -dz), (float) pitch, (float) elbow, (float) -(pitch + elbow));
    }

    /** Обратная проверка: где окажется запястье при такой позе. */
    public static double[] wrist(Pose p) {
        double a = p.pitch, b = p.pitch + p.elbow, flat = UPPER * Math.cos(a) + FORE * Math.cos(b);
        return new double[]{flat * Math.sin(p.yaw), UPPER * Math.sin(a) + FORE * Math.sin(b), -flat * Math.cos(p.yaw)};
    }

    private static double clamp(double v) {
        return Math.max(-1, Math.min(1, v));
    }

    /** Плавный ход 0…1. */
    public static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    // ---------- ход работы ----------

    /** Доля работы, за которую руки сносят детали к середине; потом шьют нитью. */
    public static final float GATHER = 0.6f, SEW = 0.94f;

    /** Насколько деталь i из n уже донесена: 0 — лежит у края, 1 — в середине. */
    public static float carried(float k, int i, int n) {
        float w = GATHER / Math.max(1, n);
        return Math.max(0, Math.min(1, (k - i * w) / w));
    }

    /** Провис нити между нитеводами, в блоках: чем длиннее, тем глубже, но не до земли. */
    public static double sag(double length) {
        return Math.min(0.9, 0.012 * length * length + 0.02 * length);
    }

    /** Сколько тактов вещь едет по нити такой длины. */
    public static int ride(double length) {
        return Math.max(6, (int) Math.round(length / SPEED));
    }

    /** Скорость вещи на нити, блоков за такт. */
    public static final double SPEED = 0.22;
}
