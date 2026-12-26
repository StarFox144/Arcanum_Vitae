package arcanum.machine.logic;

/** Счёт Рунного жнеца (п. 4.143) без классов игры: поле, цена, полёт серпов. Расстояния полёта — в пикселях модели. */
public final class ReaperMath {
    private ReaperMath() {}

    /** Полуширина поля от середины машины: 11 на 11 блоков, сама она занимает 3 на 3 посередине. */
    public static final int RADIUS = 5, FIRST = 9, CELLS = (2 * RADIUS + 1) * (2 * RADIUS + 1);
    public static final int SICKLES = 3;
    public static final int REAP_TICKS = 36, SOW_TICKS = 24;
    public static final float FLOWER_ETHER = 1.5f, CROP_ETHER = 0.4f, SOW_ETHER = 0.2f;
    /** Доли пути: долетел, срезал. */
    public static final float THERE = 0.38f, CUT = 0.62f;

    /** Где серп между домом (0) и целью (1) при доле работы k. */
    public static float reach(float k) {
        if (k <= 0 || k >= 1) return 0;
        float t = k < THERE ? k / THERE : k < CUT ? 1 : (1 - k) / (1 - CUT);
        return t * t * (3 - 2 * t);
    }

    /** Насколько дуга полёта поднята над прямой, 0…1: ноль у дома и у цели. */
    public static float arc(float k) {
        float r = reach(k);
        return 4 * r * (1 - r);
    }

    /** Оборот серпа вокруг стебля во время среза, доля круга 0…1. */
    public static float sweep(float k) {
        float t = Math.max(0, Math.min(1, (k - THERE) / (CUT - THERE)));
        return t * t * (3 - 2 * t);
    }

    /** Дом i-го серпа: кружит у навершия мачты; {x, y, z, угол в радианах}. */
    public static float[] home(int i, float time) {
        double a = time * 0.03 + i * Math.PI * 2 / SICKLES;
        return new float[]{(float) Math.cos(a) * 15, 38 + 1.6f * (float) Math.sin(time * 0.06 + i * 2.1), 16 + (float) Math.sin(a) * 15, (float) a};
    }
}
