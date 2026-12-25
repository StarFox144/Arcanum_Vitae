package arcanum.world.places.logic;

import arcanum.underside.logic.BuildMath;

/**
 * Размеры Склепа безумного мага (п. 4.140) без Minecraft. План: фасад к −z, y 0 — земля. Ротонда над землёй, под ней колодец
 * с лестницей в два витка, коридор с кельями и круглый зал с пюпитром посередине.
 */
public final class CryptMath {
    private CryptMath() {}

    /** Пол зала ниже земли, середина зала по z. */
    public static final int DEPTH = 24, HALL_Z = 27;
    /** Коробка плана: полуширина, перед, зад, верх и низ (вниз от земли). */
    public static final int HALF_X = 16, FRONT = -14, BACK = HALL_Z + 16, TOP = 16, BELOW = DEPTH + 3;
    /** Зал: внутренний радиус, толщина стен, высота стены до свода и высота свода. */
    public static final double HALL_R = 12.4, HALL_SHELL = 2.8;
    public static final int HALL_WALL = 6;
    public static final double DOME = 6.6;
    /** Ротонда: наружный радиус стены, толщина, верх стены, высота купола. */
    public static final double ROTUNDA_R = 8.4, ROTUNDA_THICK = 1.1;
    public static final int ROTUNDA_WALL = 6;
    public static final double ROTUNDA_DOME = 8;

    public static final int SIDES = 8, STEPS = 3;

    /** Ступень лестницы: клетка перил (px, pz), первая и вторая клетки марша, высота; dir — куда идёт спуск (0 +x, 1 +z, 2 −x, 3 −z). */
    public record Step(int px, int pz, int ax, int az, int bx, int bz, int y, int dir) {}

    /** Ступень j (0..2) марша s (0..7): марши идут по четырём сторонам колодца, каждый на три блока вниз. */
    public static Step step(int s, int j) {
        int t = j - 1, y = -STEPS * s - j, dir = Math.floorMod(s, 4);
        int[] p = BuildMath.rotate(t, -1, dir), a = BuildMath.rotate(t, -2, dir), b = BuildMath.rotate(t, -3, dir);
        return new Step(p[0], p[1], a[0], a[1], b[0], b[1], y, dir);
    }

    /** Угол площадки после марша s: знаки x и z; высота площадки — {@code −3·(s + 1)}. */
    public static int[] landing(int s) {
        return BuildMath.rotate(1, -1, Math.floorMod(s, 4));
    }

    /** Клетка зала: h — высота над полом (1 — первая клетка воздуха), d — от середины. 2 — внутри, 1 — кладка, 0 — снаружи. */
    public static int hall(int h, double d) {
        if (h <= 0) return h > -2 && d <= HALL_R + HALL_SHELL ? 1 : 0;
        double up = h - HALL_WALL;
        if (up <= 0) return d <= HALL_R ? 2 : d <= HALL_R + HALL_SHELL ? 1 : 0;
        if (ellipse(d, up, HALL_R, DOME) <= 1) return 2;
        return ellipse(d, up, HALL_R + HALL_SHELL, DOME + 1.8) <= 1 ? 1 : 0;
    }

    /** Клетка ротонды: y — над землёй. 2 — внутри, 1 — кладка, 0 — снаружи. */
    public static int rotunda(int y, double d) {
        double up = y - ROTUNDA_WALL, in = ROTUNDA_R - ROTUNDA_THICK;
        if (up <= 0) return d <= in ? 2 : d <= ROTUNDA_R ? 1 : 0;
        if (ellipse(d, up, in, ROTUNDA_DOME - 1) <= 1) return 2;
        return ellipse(d, up, ROTUNDA_R, ROTUNDA_DOME) <= 1 ? 1 : 0;
    }

    private static double ellipse(double d, double up, double r, double h) {
        return (d / r) * (d / r) + (up / h) * (up / h);
    }

    /** Угол клетки зала (градусы 0..360): 0 — вход, дальше по часовой стрелке, если смотреть сверху. */
    public static double angle(double x, double z) {
        double a = Math.toDegrees(Math.atan2(x, -z));
        return a < 0 ? a + 360 : a;
    }

    public static final int BAYS = 12;

    /** Пролёт стены (0 — вход, 6 — ниша напротив). */
    public static int bay(double angle) {
        return Math.floorMod((int) Math.round(angle / (360.0 / BAYS)), BAYS);
    }

    /** Отступ клетки от середины своего пролёта, в блоках по дуге. */
    public static double off(double angle, double d) {
        double step = 360.0 / BAYS, o = angle - Math.round(angle / step) * step;
        return Math.toRadians(o) * d;
    }

    /** Углы колонн (вход свободен) и их расстояние от середины. */
    public static final int PILLARS = 6;
    public static final double PILLAR_R = 9.9;

    /** Угол клетки 2×2 колонны i: меньшие x и z (от середины зала). */
    public static int[] pillar(int i) {
        double a = Math.toRadians(30 + 60 * i);
        return new int[]{(int) Math.round(Math.sin(a) * PILLAR_R - 0.5), (int) Math.round(-Math.cos(a) * PILLAR_R - 0.5)};
    }

    /** Высота сломанной колонны; 0 — цела. */
    public static int broken(int i) {
        return i == 1 ? 4 : i == 4 ? 2 : 0;
    }

    /** Спираль на полу: одна линия от стены к пюпитру — безумец чертил её шагами. */
    public static boolean spiral(double x, double z) {
        double d = Math.hypot(x, z);
        if (d < 2.2 || d > 11.2) return false;
        double turn = angle(x, z) / 360, r = (d - 1.2) / 4.0 - turn;
        double f = r - Math.floor(r);
        return f < 0.3;
    }

    /** Провал купола: угол середины (градусы) и полуширина; выше стены. */
    public static final double GAP = 130, GAP_HALF = 34;

    public static boolean gap(int y, double angle, double noise) {
        if (y < ROTUNDA_WALL + 2) return false;
        double o = Math.abs(((angle - GAP) % 360 + 540) % 360 - 180);
        return o < GAP_HALF + (noise - 0.5) * 22 + (y - ROTUNDA_WALL) * 2;
    }
}
