package arcanum.client;

import static arcanum.client.SigilShapes.easeOut;
import static arcanum.client.SigilShapes.fade;
import static arcanum.client.SigilShapes.fixed;
import static arcanum.client.SigilShapes.on;

import arcanum.client.SigilShapes.Fn;
import arcanum.client.SigilShapes.Place;
import arcanum.core.Reg;
import arcanum.core.SigilArt.Element;
import arcanum.fate.Reweaving.FateFx;
import arcanum.fate.logic.FateMath;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Золотая нить Узлов судьбы (п. 4.144): витой шнур обвивает босса, тянется к игроку, замыкает петлю на полу под эхо и рвётся
 * вместе с коконом. Всё — один и тот же шнур, поэтому по нему и видно: этот бой перевязан.
 */
final class FateArt {
    private FateArt() {}

    private static final Fn ONE = (t, left) -> 1f, ZERO = (t, left) -> 0f;
    private static final int GOLD = 0xF8D860;
    /** Поворот нити вокруг тела, рад/тик: от времени мира, чтобы сменяющие друг друга витки шли без скачка. */
    private static final double SPIN = 0.035;

    static void play(ClientLevel level, int kind, Vec3 at, Vec3 dir, float s) {
        SigilFx.Show f = new SigilFx.Show(level, Element.GOLD, level.random);
        switch (kind) {
            case FateFx.COIL -> {
                Entity e = SigilFx.entity(level, dir.x);
                if (e != null) coil(f, e, Math.max(1, Math.round(s)), dir.y > 0.5);
            }
            case FateFx.TETHER -> tether(f, dir);
            case FateFx.THORN -> {
                cord(f, fixed(at.add(dir.scale(0.5))), (float) dir.length(), 9, (u, t) -> at.add(dir.scale(u)), 10, 0.09f * s, (float) dir.length(), 0,
                        (t, left) -> t / 4f, (t, left) -> (t - 4f) / 5f, ONE);
                f.flare(at.add(dir), 0.5f, 6);
                f.bits(at.add(dir), 4, 0.1, 0.7f);
            }
            case FateFx.LEECH -> {
                Vec3 side = SpellFx.unit(dir.cross(new Vec3(0, 1, 0)), new Vec3(1, 0, 0));
                f.as(Element.BLOOD).flow(fixed(at.add(dir.scale(0.5))), (float) dir.length(), 20, (u, t) -> at.add(dir.scale(u))
                        .add(side.scale(Math.sin(u * 7 + t * 0.2) * 0.25 * Math.sin(Math.PI * u))).add(0, Math.sin(Math.PI * u) * 0.5, 0), 22, 0.12f,
                        (float) dir.length() * 0.5f, 0.05f, (t, left) -> t / 12f, (t, left) -> (t - 7f) / 12f, ONE);
            }
            case FateFx.BREAK -> {
                Gate g = COILS.remove((int) Math.round(dir.x));
                if (g != null) g.shut = true;
                shatter(f, at, SigilFx.entity(level, dir.x), s);
            }
            case FateFx.KNOT -> knot(f, at, dir);
            case FateFx.ECHO -> loop(f, at, s, Math.max(6, (int) dir.x));
            case FateFx.ECHO_HIT -> burst(f, at, s);
            case FateFx.SPOOL -> {
                Entity e = SigilFx.entity(level, dir.x);
                if (e != null) spool(f, e, s);
            }
            case FateFx.GLANCE -> {
                f.pop(at, 0.5f, 8);
                f.bits(at, 5, 0.12, 0.8f);
                f.glows(at, 2, 0.1, 0.01, 0.9f);
            }
            default -> {
            }
        }
    }

    /** Шнур и его свет: рисунок — витая нить, а не поток стихии. */
    static SigilShapes.Flow cord(SigilFx.Show f, Place box, float reach, int life, SigilShapes.Path path, int n, float half, float repeat, float speed, Fn head, Fn tail, Fn alpha) {
        SigilShapes.Flow cord = f.flow(box, reach, life, path, n, half, repeat, speed, head, tail, alpha);
        cord.art = "sigil/cord";
        return cord;
    }

    /** Затвор: прежние витки гаснут, как только пришли новые, — больше двух обмоток разом не бывает и при рывках связи. */
    private static final class Gate {
        boolean shut;
        private float from = -1;

        float at(float t) {
            if (!shut) return 1;
            if (from < 0) from = t;
            return Math.max(0, 1 - (t - from) / 12f);
        }
    }

    private static final java.util.Map<Integer, Gate> COILS = new java.util.HashMap<>();

    /** Нить вокруг тела: на высоких витках — две и три, босса всегда видно; кокон — клубок: пасмы лежат вкось, каждая по-своему. */
    private static void coil(SigilFx.Show f, Entity e, int coil, boolean ward) {
        double h = e.getBbHeight(), w = e.getBbWidth() * 0.5 + (ward ? 0.62 : 0.75);
        Gate gate = new Gate();
        if (COILS.size() > 32) COILS.clear();
        Gate old = COILS.put(e.getId(), gate);
        if (old != null) old.shut = true;
        Place feet = on(e, 0);
        double phase = f.level().getGameTime() * SPIN;
        Fn soft = fade(12, 12, ward ? 1f : 0.9f), alpha = (t, left) -> soft.at(t, left) * gate.at(t);
        if (ward) {
            double hh = h * 0.56 + 0.1;
            for (int i = 0; i < 5; i++) for (int k = -1; k <= 1; k++) {
                double az = 2.4 * i, tilt = (i % 2 == 0 ? 1 : -1) * (0.3 + 0.17 * i), lift = k * 0.17, a0 = i * 1.3 + k * 0.08;
                cord(f, feet, (float) h + 1.5f, 62, (u, t) -> {
                    double a = a0 + u * Mth.TWO_PI * 0.985, b = az + phase * 0.6 + t * SPIN * 0.6, y = Math.sin(a) * Math.sin(tilt) + lift, q = Math.sqrt(Math.max(0.05, 1 - y * y * 0.8));
                    double x = Math.cos(a), z = Math.sin(a) * Math.cos(tilt), n = q / Math.max(0.2, Math.sqrt(x * x + z * z));
                    x *= n;
                    z *= n;
                    return feet.at(t).add((x * Math.cos(b) - z * Math.sin(b)) * w, h * 0.5 + y * hh, (x * Math.sin(b) + z * Math.cos(b)) * w);
                }, 44, 0.085f, (float) (w * 6), 0.03f, ONE, ZERO, alpha);
            }
        } else {
            int n = 1 + coil / 2;
            for (int i = 0; i < n; i++) {
                double a0 = Mth.TWO_PI * i / n + phase;
                cord(f, feet, (float) h + 1.5f, 62, (u, t) -> {
                    double a = a0 + t * SPIN + u * 1.2 * Mth.TWO_PI, q = w * (0.72 + 0.4 * Math.sin(Math.PI * (0.12 + 0.8 * u)));
                    return feet.at(t).add(Math.cos(a) * q, 0.12 + u * h * 0.98 + 0.06 * Math.sin(t * 0.08 + u * 9), Math.sin(a) * q);
                }, 40, 0.075f + 0.008f * coil, (float) (w * 6), 0.03f, ONE, ZERO, alpha);
            }
        }
        for (int i = 0; i < 2 + coil; i++) {
            double a = f.r().nextDouble() * Mth.TWO_PI;
            MagicLight.glow(f.level(), GOLD, e.getX() + Math.cos(a) * w, e.getY() + h * f.r().nextDouble(), e.getZ() + Math.sin(a) * w, 0, 0.01, 0, 0.7f);
        }
    }

    /** Привязь: провисший шнур от босса к груди игрока; к концу натягивается, как струна. На полу — докуда можно остаться. */
    private static void tether(SigilFx.Show f, Vec3 dir) {
        Entity boss = SigilFx.entity(f.level(), dir.x), p = SigilFx.entity(f.level(), dir.y);
        if (boss == null || p == null) return;
        int life = Math.max(8, (int) dir.z);
        double h = boss.getBbHeight() * 0.55;
        Place mid = on(boss, h);
        cord(f, mid, 30, life, (u, t) -> {
            float part = Mth.frac(t);
            Vec3 a = boss.getPosition(part).add(0, h, 0), b = p.getPosition(part).add(0, p.getBbHeight() * 0.62, 0), d = b.subtract(a);
            double loose = 1 - easeOut(t / life), arch = Math.sin(Math.PI * u);
            Vec3 side = new Vec3(-d.z, 0, d.x).normalize();
            return a.add(d.scale(u)).add(0, -arch * (0.15 + 1.1 * loose), 0).add(side.scale(arch * Math.sin(t * 0.5 + u * 6) * 0.12 * (0.3 + loose)));
        }, 40, 0.1f, 9, 0.04f, (t, left) -> t / 8f, ZERO, (t, left) -> Math.min(1f, left / 3f));
        // шнур по полу лежит тонким и у самых ног: рисунок на земле такого размера распался бы на крупные клетки
        double r = FateMath.TETHER_SLACK;
        Vec3 c = boss.position();
        int n = 112;
        double[] y = new double[n + 1];
        for (int i = 0; i <= n; i++) {
            double a = Mth.TWO_PI * i / n;
            float g = f.ground(c.add(Math.cos(a) * r, 0.8, Math.sin(a) * r));
            y[i] = (Float.isNaN(g) ? c.y : g) + 0.09;
        }
        cord(f, fixed(c), (float) r + 1, life, (u, t) -> {
            double k = Mth.clamp(u, 0, 1) * n, a = u * Mth.TWO_PI * 1.01;
            int i = Math.min(n - 1, (int) k);
            return new Vec3(c.x + Math.cos(a) * r, Mth.lerp(k - i, y[i], y[i + 1]), c.z + Math.sin(a) * r);
        }, n, 0.085f, 44, 0.012f, (t, left) -> t / 9f, ZERO, fade(4, 10, 1f));
    }

    /** Кокон лопнул: обрывки шнура разлетаются и опадают. */
    private static void shatter(SigilFx.Show f, Vec3 at, Entity e, float h) {
        double w = e == null ? 1.2 : e.getBbWidth() * 0.5 + 0.6;
        for (int i = 0; i < 14; i++) {
            double a = Mth.TWO_PI * i / 14 + f.r().nextDouble() * 0.4, y = (f.r().nextDouble() - 0.5) * h * 0.9, len = 0.5 + 0.4 * f.r().nextDouble();
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a)), from = at.add(out.scale(w)).add(0, y, 0), v = out.scale(0.16 + 0.12 * f.r().nextDouble()).add(0, 0.14 * f.r().nextDouble(), 0);
            Vec3 along = new Vec3(-out.z, 0.4 * (f.r().nextDouble() - 0.5), out.x);
            double curl = 2 + 3 * f.r().nextDouble();
            cord(f, t -> from.add(v.scale(t)), 1.4f, 20 + f.r().nextInt(8), (u, t) -> {
                double k = (u - 0.5) * len, b = u * curl + t * 0.16;
                return from.add(v.scale(t)).add(0, -0.011 * t * t, 0).add(along.scale(k * Math.cos(b * 0.6))).add(out.scale(0.18 * Math.sin(b))).add(0, 0.18 * Math.cos(b), 0);
            }, 9, 0.09f, 1.4f, 0, ONE, ZERO, fade(0, 9, 1f));
        }
        f.flare(at, 1.6f, 9);
        f.bits(at, 14, 0.22, 1.1f);
        WorldFx.spawn(f.level(), Reg.RING_FX.get(), GOLD, at, new Vec3(w + 2.4, 0, 0));
        WorldFx.shake(at, 0.3f, 4, 16);
    }

    /** Узел брошен: три шнура летят, свиваясь, и ложатся на босса. */
    private static void knot(SigilFx.Show f, Vec3 at, Vec3 dir) {
        double len = dir.length();
        Vec3 d = SpellFx.unit(dir, new Vec3(0, 0, 1)), a1 = SpellFx.unit(d.cross(new Vec3(0, 1, 0)), new Vec3(1, 0, 0)), a2 = d.cross(a1);
        for (int i = 0; i < 3; i++) {
            double a0 = Mth.TWO_PI * i / 3;
            cord(f, fixed(at.add(dir.scale(0.5))), (float) len, 22, (u, t) -> {
                double a = a0 + u * len * 0.9 + t * 0.12, q = 0.42 * Math.sin(Math.PI * Math.min(1, 0.05 + u));
                return at.add(dir.scale(u)).add(a1.scale(Math.cos(a) * q)).add(a2.scale(Math.sin(a) * q));
            }, 40, 0.08f, (float) len, 0.05f, (t, left) -> t / 9f, (t, left) -> (t - 9f) / 11f, ONE);
        }
        f.flare(at.add(d.scale(0.3)), 0.5f, 6);
        StrikeFx.later(9, () -> {
            f.flare(at.add(dir), 2f, 12);
            f.bits(at.add(dir), 16, 0.26, 1.2f);
        });
    }

    /** Эхо: петля затягивается на полу; сошлась — удар. */
    private static void loop(SigilFx.Show f, Vec3 at, float r, int ticks) {
        f.mark(fixed(at.add(0, 0.05, 0)), r + 1.6, ticks + 2, "loop", ZERO, (t, left) -> r + 1.4f * (1f - easeOut(t / ticks)), fade(4, 2, 0.6f), (t, left) -> t * 0.05f);
        cord(f, fixed(at), r + 1f, ticks + 2, (u, t) -> {
            double a = u * Mth.TWO_PI * 0.98 + t * 0.05;
            return at.add(Math.cos(a) * r, 0.16 + 0.05 * Math.sin(a * 3 + t * 0.3), Math.sin(a) * r);
        }, 36, 0.09f, r * 5, 0.02f, (t, left) -> t / ticks, ZERO, ONE);
    }

    private static void burst(SigilFx.Show f, Vec3 at, float r) {
        f.pop(at.add(0, 0.7, 0), r * 0.7f, 10);
        f.flare(at.add(0, 0.5, 0), r * 0.7f, 9);
        WorldFx.spawn(f.level(), Reg.RING_FX.get(), GOLD, at.add(0, 0.08, 0), new Vec3(r + 0.5, 0, 0));
        for (int i = 0; i < 7; i++) {
            double a = Mth.TWO_PI * i / 7 + f.r().nextDouble() * 0.3, q = r * 0.92, top = 1.1 + 0.8 * f.r().nextDouble();
            Vec3 foot = at.add(Math.cos(a) * q, 0, Math.sin(a) * q), lean = new Vec3(Math.cos(a) * 0.35, 0, Math.sin(a) * 0.35);
            cord(f, fixed(foot.add(0, top * 0.5, 0)), 2f, 14, (u, t) -> foot.add(lean.scale(u * u)).add(0.1 * Math.sin(u * 6 + a), u * top * easeOut(t / 5f), 0.1 * Math.cos(u * 6 + a)),
                    10, 0.1f, (float) top * 1.4f, 0.04f, ONE, (t, left) -> (t - 5f) / 9f, fade(0, 7, 1f));
        }
        f.bits(at.add(0, 0.3, 0), 8, 0.2, 1f);
        WorldFx.shake(at, 0.22f, 3, 10);
    }

    /** Нить обвивает снизу вверх и уходит вслед за собой: вещь прошита, веретено отмотало смерть назад. */
    private static void spool(SigilFx.Show f, Entity e, float s) {
        Place feet = on(e, 0);
        double h = e.getBbHeight(), w = e.getBbWidth() * 0.5 + 0.35 + 0.15 * s;
        int n = s > 1 ? 3 : 1;
        for (int i = 0; i < n; i++) {
            double a0 = Mth.TWO_PI * i / n;
            cord(f, feet, (float) h + 1f, 30, (u, t) -> {
                double a = a0 + u * Mth.TWO_PI * 2.4 - t * 0.12;
                return feet.at(t).add(Math.cos(a) * w, 0.1 + u * (h + 0.1), Math.sin(a) * w);
            }, 48, 0.05f + 0.03f * s, 8, 0.04f, (t, left) -> t / 14f, (t, left) -> (t - 13f) / 16f, ONE);
        }
        f.glows(e.position().add(0, h * 0.5, 0), (int) (6 * s), 0.6, 0.03, 0.9f);
    }
}
