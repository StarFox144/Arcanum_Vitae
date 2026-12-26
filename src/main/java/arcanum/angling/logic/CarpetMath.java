package arcanum.angling.logic;

/** Ковёр-самолёт (п. 4.146): скорость, пища из чанков и волна по ткани. Без Minecraft — проверяется тестами. */
public final class CarpetMath {
    private CarpetMath() {}

    /** Раз в столько тиков ковёр в полёте отпивает эфир чанка. */
    public static final int SIP_TICKS = 40;
    public static final float SIP = 0.8f;
    /** Меньше этого в чанке — ковёр не пьёт и теряет высоту. */
    public static final float SPARE = 12f;
    /** Ширина и длина ткани, в блоках. */
    public static final double WIDTH = 1.5, LENGTH = 2.25;

    /** Блоков за тик: против ветра Изнанки ковёр вялый, голодный — тем более. */
    public static double speed(boolean underside, boolean hungry) {
        return (underside ? 0.36 : 0.62) * (hungry ? 0.45 : 1);
    }

    public static boolean fed(float chunk) {
        return chunk >= SPARE;
    }

    /**
     * Высота ткани над серединой, в блоках: u — вдоль (0 — перед, 1 — зад), v — поперёк, pace — 0 на месте … 1 на полном ходу.
     * Волна бежит спереди назад и растёт к заднему краю; углы чуть приподняты.
     */
    public static double wave(double u, double v, double time, double pace) {
        double run = Math.sin(u * 7.5 - time * (0.09 + 0.22 * pace)) * (0.028 + 0.05 * pace) * (0.35 + 0.65 * u);
        double sway = Math.sin(u * 3.1 + v * 4 - time * 0.07) * 0.016;
        double corner = Math.pow(Math.abs(u * 2 - 1), 4) * Math.pow(Math.abs(v * 2 - 1), 3) * 0.09;
        return run + sway + corner;
    }
}
