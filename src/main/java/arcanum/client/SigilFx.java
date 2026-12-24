package arcanum.client;

import arcanum.client.SigilShapes.Bit;
import arcanum.client.SigilShapes.Crystal;
import arcanum.client.SigilShapes.Cutter;
import arcanum.client.SigilShapes.Decal;
import arcanum.client.SigilShapes.Dome;
import arcanum.client.SigilShapes.Flip;
import arcanum.client.SigilShapes.Flow;
import arcanum.client.SigilShapes.Fn;
import arcanum.client.SigilShapes.Path;
import arcanum.client.SigilShapes.Place;
import arcanum.client.SigilShapes.Plate;
import arcanum.client.SigilShapes.Shape;
import arcanum.core.Reg;
import arcanum.core.SigilArt;
import arcanum.core.SigilArt.Element;
import arcanum.staff.BattleSigils;
import arcanum.staff.SparkProjectile;
import arcanum.staff.StaffParts.Sigil;
import arcanum.staff.UtilitySigils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static arcanum.client.SigilShapes.bit;
import static arcanum.client.SigilShapes.easeOut;
import static arcanum.client.SigilShapes.fade;
import static arcanum.client.SigilShapes.fixed;
import static arcanum.client.SigilShapes.loop;
import static arcanum.client.SigilShapes.on;
import static arcanum.client.SigilShapes.once;
import static arcanum.client.SigilShapes.spring;
import static arcanum.client.SigilShapes.surface;

/**
 * Эффекты печатей (п. 4.131): по одному взгляду видно, что произошло и где — у каждой печати свой рисунок стихии, а площадь
 * действия нарисована на земле в настоящую величину. Сервер шлёт {@link arcanum.core.Fx#sigil}: печать, что с ней
 * ({@link SigilArt#CAST} … {@link SigilArt#SIDE}), место, направление и силу; смысл полей — у каждого метода ниже.
 */
final class SigilFx {
    private SigilFx() {}

    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Fn ONE = (t, left) -> 1f, ZERO = (t, left) -> 0f;

    /** Что держится, пока держат печать: купол, лёд, поток крови, вихрь под ногами, воронка. */
    private static final Map<String, List<Shape>> HELD = new HashMap<>();

    static void play(ClientLevel level, int packed, Vec3 at, Vec3 dir, float s) {
        int index = packed & 255, phase = packed >> 8 & 255;
        if (index >= Sigil.values().length) return;
        Sigil sigil = Sigil.values()[index];
        Element el = SigilArt.of(sigil.id);
        if (el == null) return;
        Show f = new Show(level, el, level.random);
        if (phase == SigilArt.CAST) {
            cast(f, at, dir, sigil.tier);
            return;
        }
        boolean act = phase == SigilArt.ACT, side = phase == SigilArt.SIDE;
        switch (sigil) {
            case SPARK -> spark(f, at, dir, s);
            case RIFT -> {
                if (side) riftRay(f, at, dir);
                else rift(f, at, dir);
            }
            case GUST -> gust(f, at, dir, s);
            case LANTERN -> lantern(f, at);
            case EXCHANGE -> {
                if (act) exchange(f, at, dir, s);
                else frame(f, at, dir, s);
            }
            case STASIS -> stasis(f, at, dir, s);
            case WIND_STEP -> windStep(f, at, dir);
            case WARD -> {
                if (side) deflect(f, at, dir);
                else ward(f, at, dir, s);
            }
            case CHAIN_LIGHTNING -> chain(f, at, dir, (int) s);
            case RAISE -> {
                if (act) raiseBlock(f, at, (int) s);
                else raiseColumn(f, at, dir);
            }
            case TRANSFER -> transfer(f, at, dir.x > 0.5);
            case FROST_LANCE -> {
                if (side) splinter(f, at);
                else lance(f, at, dir, s);
            }
            case MEND -> {
                if (side) purify(f, at);
                else mend(f, at, dir, s);
            }
            case STONE_SPIKES -> spike(f, at, s);
            case VORTEX -> {
                if (act) vortex(f, at, s);
                else collapse(f, at, s);
            }
            case WIND_BLADES -> {
                if (act) blade(f, at, dir, s);
                else {
                    f.pop(at, 0.75f, 8);
                    f.bits(at, 6, 0.16, 1f);
                }
            }
            case QUAKE -> quake(f, at, s);
            case DRAIN -> drain(f, at, dir, s);
            case METEOR -> {
                if (act) meteor(f, at, dir, s);
                else crater(f, at, s);
            }
            case GROWTH -> growth(f, at, s);
            case ORE_SENSE -> oreSense(f, at, s);
            case LEVITATE -> levitate(f, at, dir);
            case ETHER_BRIDGE -> bridge(f, at);
        }
    }

    // ---------- кисти ----------

    /** Мир, стихия и случай — чтобы не таскать их через каждый вызов. */
    private record Show(ClientLevel level, Element el, RandomSource r) {
        <P extends Particle> P add(P p) {
            Minecraft.getInstance().particleEngine.add(p);
            return p;
        }

        Show as(Element other) {
            return new Show(level, other, r);
        }

        Flip pop(Vec3 at, float half, int life) {
            Flip p = new Flip(level, fixed(at), life, "pop_" + el.id(), 1f, once(SigilArt.POPS), (t, left) -> half * (0.8f + 0.2f * easeOut(t / 4f)), ONE);
            p.turn = r.nextFloat() * Mth.TWO_PI;
            return add(p);
        }

        void flare(Vec3 at, float half, int life) {
            add(new FxParticles.Flare(level, at.x, at.y, at.z, el.color, half, life));
            add(new FxParticles.Flare(level, at.x, at.y, at.z, 0xFFFFFF, half * 0.42f, Math.max(2, life - 2)));
        }

        /** Осколки во все стороны, чуть вверх. */
        void bits(Vec3 at, int n, double speed, float scale) {
            for (int i = 0; i < n; i++) bit(level, el, at, WorldFx.jitter(r, speed).add(0, speed * 0.5, 0), scale);
        }

        /** Осколки, что стягиваются к месту с расстояния dist. */
        void gather(Place to, double dist, int n, float pull, float scale) {
            for (int i = 0; i < n; i++) {
                Vec3 d = WorldFx.jitter(r, 1);
                d = d.lengthSqr() < 1e-3 ? UP : d.normalize();
                Vec3 from = to.at(0).add(d.scale(dist * (0.7 + 0.5 * r.nextDouble())));
                Vec3 swirl = d.cross(UP).scale(0.09);
                add(new Bit(level, el, from, swirl, scale).to(to, pull, 26));
            }
        }

        void puffs(Vec3 at, int n, double spread, int rgb, float size) {
            for (int i = 0; i < n; i++) {
                Vec3 o = WorldFx.jitter(r, spread);
                WorldFx.spawn(level, Reg.PUFF_FX.get(), rgb, at.add(o), new Vec3(o.x * 0.06, 0.02 + r.nextDouble() * 0.03, o.z * 0.06), size);
            }
        }

        void glows(Vec3 at, int n, double spread, double rise, float size) {
            for (int i = 0; i < n; i++) {
                Vec3 o = WorldFx.jitter(r, spread);
                MagicLight.glow(level, i % 4 == 0 ? 0xFFFFFF : el.color, at.x + o.x, at.y + o.y, at.z + o.z, 0, rise * (0.6 + 0.8 * r.nextDouble()), 0, size);
            }
        }

        /** Рисунок на земле радиуса max. */
        Decal mark(Place at, double max, int life, String name, Fn frame, Fn radius, Fn alpha, Fn spin) {
            return add(new Decal(level, at, max, life, name, frame, radius, alpha, spin));
        }

        /** Течение стихии и его свет; box — середина, reach — насколько далеко оно от неё уходит. */
        Flow flow(Place box, float reach, int life, Path path, int n, float half, float repeat, float speed, Fn head, Fn tail, Fn alpha) {
            add(new Flow(level, box, reach, life, el, path, n, half, repeat, speed, head, tail, alpha, true));
            return add(new Flow(level, box, reach, life, el, path, n, half, repeat, speed, head, tail, alpha, false));
        }

        float ground(Vec3 at) {
            return surface(level, Mth.floor(at.x), Mth.floor(at.z), at.y);
        }
    }

    private static Entity entity(ClientLevel level, double id) {
        return level.getEntity((int) Math.round(id));
    }

    /** Держащаяся печать: продлить, что уже есть; false — рисовать заново. */
    private static boolean keep(String key, int ticks) {
        List<Shape> old = HELD.get(key);
        if (old == null) return false;
        boolean any = false;
        for (Shape p : old) {
            if (!p.in(Minecraft.getInstance().level)) continue;
            p.keep(ticks);
            any = true;
        }
        if (!any) HELD.remove(key);
        return any;
    }

    private static void hold(String key, Shape... shapes) {
        HELD.values().removeIf(l -> l.stream().noneMatch(p -> p.in(Minecraft.getInstance().level)));
        HELD.put(key, List.of(shapes));
    }

    // ---------- из посоха ----------

    /** Печать сорвалась с навершия: at — у навершия, dir — взгляд. Чем старше ступень, тем пышнее. */
    private static void cast(Show f, Vec3 at, Vec3 dir, int tier) {
        Vec3 d = SpellFx.unit(dir, UP);
        f.flare(at, 0.4f + 0.14f * tier, 5 + tier);
        f.pop(at.add(d.scale(0.12)), 0.2f + 0.06f * tier, 7);
        for (int i = 0; i < 3 + 2 * tier; i++) {
            bit(f.level, f.el, at, d.scale(0.1 + f.r.nextDouble() * 0.14).add(WorldFx.jitter(f.r, 0.05)), 0.75f);
        }
        if (tier < 2) return;
        Vec3[] b = SpellFx.basis(d);
        for (int i = 0; i < tier - 1; i++) { // стихия обвивает навершие и срывается вперёд
            double a0 = Math.PI * i;
            f.flow(fixed(at), 1.4f, 9, (u, t) -> {
                double a = a0 + u * 5.2 + t * 0.12, rr = 0.3 * (1 - 0.5 * u);
                return at.add(b[0].scale(Math.cos(a) * rr)).add(b[1].scale(Math.sin(a) * rr)).add(d.scale(-0.25 + u * 0.9));
            }, 16, 0.045f, 1.5f, 0.1f, (t, left) -> t / 5f, (t, left) -> (t - 3.5f) / 5f, ONE);
        }
    }

    // ---------- Искра ----------

    /** След летящей искры: огненный хвост и капли пламени. Зовёт сам снаряд каждый такт. */
    static void sparkTrail(SparkProjectile e) {
        ClientLevel level = (ClientLevel) e.level();
        Show f = new Show(level, Element.FIRE, level.random);
        if (e.tickCount == 1) {
            Vec3 v = e.getDeltaMovement();
            Vec3 d = SpellFx.unit(v, UP);
            double full = Math.min(3.2, v.length() * 2.2);
            Place here = on(e, e.getBbHeight() / 2);
            for (boolean glow : new boolean[]{true, false}) {
                Flow tail = f.add(new Flow(level, here, 4f, 70, Element.FIRE, (u, t) -> {
                    double back = (1 - u) * Math.min(full, 0.4 + t * v.length());
                    double w = (1 - u) * 0.1 * Math.sin(u * 9 + t * 0.9);
                    return here.at(t).subtract(d.scale(back)).add(0, w, 0);
                }, 14, 0.24f, 1.2f, -0.2f, ONE, ZERO, fade(1, 4, 1f), glow));
                tail.whileTrue = e::isAlive;
            }
        }
        Vec3 at = e.position().add(0, e.getBbHeight() / 2, 0);
        for (int i = 0; i < 2; i++) bit(level, Element.FIRE, at.add(WorldFx.jitter(f.r, 0.12)), WorldFx.jitter(f.r, 0.03).add(0, 0.015, 0), 0.9f);
        if (e.tickCount % 3 == 0) f.puffs(at, 1, 0.08, 0x4A3A34, 0.5f);
    }

    /** Попадание: dir — нормаль стены или пола (ноль — попала в существо), s — 1, с Расширением 1.4. */
    private static void spark(Show f, Vec3 at, Vec3 dir, float s) {
        Vec3 c = at.add(dir.scale(0.25));
        f.flare(c, 1.5f * s, 8);
        f.pop(c, 0.95f * s, 10);
        for (int i = 0; i < 2; i++) {
            Vec3 o = WorldFx.jitter(f.r, 0.45 * s);
            StrikeFx.later(1 + i, () -> f.pop(c.add(o), 0.55f * s, 9));
        }
        f.bits(c, Math.round(13 * s), 0.2, 1.2f);
        f.puffs(c.add(0, 0.2, 0), 4, 0.4 * s, 0x4A3E3A, 0.8f);
        scorch(f, at, dir, 0.85 * s, 70);
        WorldFx.shake(at, 0.16f * s, 3, 10);
    }

    /** Подпалина на полу или на стене: жар в трещинах остывает. */
    private static void scorch(Show f, Vec3 at, Vec3 n, double radius, int life) {
        if (n.lengthSqr() < 0.1) return;
        Fn cool = (t, left) -> Math.min(3, (int) (t / (t + left) * 4.6f)), grow = (t, left) -> (float) radius * easeOut(t / 3f);
        if (n.y > 0.5) f.mark(fixed(at.add(0, 0.05, 0)), radius, life, "scorch", cool, grow, fade(0, 14, 1f), null);
        else f.add(new Plate(f.level, fixed(at.add(n.scale(0.03))), n, life, "mark_scorch", cool, grow, fade(0, 14, 1f), ZERO).onWall());
    }

    // ---------- Разлом ----------

    /** Трещина от навершия к блоку. */
    private static void riftRay(Show f, Vec3 at, Vec3 span) {
        WorldFx.spawn(f.level, Reg.BOLT_FX.get(), f.el.color, at, span, 0.55f);
        f.flow(fixed(at.add(span.scale(0.5))), (float) span.length(), 7, (u, t) -> at.add(span.scale(u)), 12, 0.09f, (float) span.length() * 0.6f, 0.25f,
                (t, left) -> t / 2.5f, (t, left) -> (t - 2f) / 5f, ONE);
    }

    /** Блок исчез: на его месте прореха раскрывается и смыкается, втягивая крошки. */
    private static void rift(Show f, Vec3 at, Vec3 n) {
        Flip tear = new Flip(f.level, fixed(at), 13, "tear", 1.5f, once(6), (t, left) -> 0.52f, ONE);
        tear.turn = (f.r.nextFloat() - 0.5f) * 0.5f;
        f.add(tear);
        f.flare(at, 0.9f, 7);
        f.gather(fixed(at), 0.75, 7, 0.02f, 1f);
        StrikeFx.later(9, () -> {
            f.flare(at, 0.5f, 5);
            f.bits(at, 5, 0.09, 0.9f);
        });
    }

    // ---------- Порыв ----------

    /** Конус ветра: dir — весь путь, s — тангенс половины угла. Вихри катятся вперёд и растут — виден весь размах. */
    private static void gust(Show f, Vec3 at, Vec3 dir, float s) {
        double range = dir.length();
        Vec3 n = SpellFx.unit(dir, new Vec3(0, 0, 1));
        Vec3[] b = SpellFx.basis(n);
        for (int i = 0; i < 4; i++) {
            float phase = i * 1.3f;
            StrikeFx.later(i * 2, () -> f.add(new Plate(f.level, t -> at.add(n.scale(0.7 + (range - 0.7) * easeOut(t / 14f))), n, 13, "mark_gale", ZERO,
                    (t, left) -> (float) (0.3 + (range * s * 0.62 - 0.3) * easeOut(t / 14f)), fade(1, 7, 0.75f), (t, left) -> phase + t * 0.42f)));
        }
        for (int i = 0; i < 7; i++) {
            double a0 = Mth.TWO_PI * i / 7 + f.r.nextDouble() * 0.6, k = (0.3 + 0.6 * f.r.nextDouble()) * s;
            float wait = f.r.nextInt(5);
            f.flow(fixed(at.add(dir.scale(0.5))), (float) range, 16, (u, t) -> {
                double d = 0.7 + u * (range - 0.7), a = a0 + u * 1.9;
                return at.add(n.scale(d)).add(b[0].scale(Math.cos(a) * d * k)).add(b[1].scale(Math.sin(a) * d * k * 0.75));
            }, 22, 0.1f, 2f, 0.05f, (t, left) -> (t - wait) / 8f, (t, left) -> (t - wait - 4.5f) / 8f, ONE);
        }
        for (int i = 0; i < 12; i++) {
            Vec3 o = b[0].scale((f.r.nextDouble() - 0.5) * s).add(b[1].scale((f.r.nextDouble() - 0.5) * s));
            bit(f.level, f.el, at.add(n.scale(0.8)).add(o.scale(0.5)), n.scale(0.3 + f.r.nextDouble() * 0.3).add(o.scale(0.3)), 1f);
        }
        for (double d = 1.5; d < range; d += 0.8) { // пыль и трава под ветром
            Vec3 p = at.add(n.scale(d)).add(b[0].scale((f.r.nextDouble() - 0.5) * d * s * 1.4));
            float y = f.ground(p);
            if (Float.isNaN(y) || y > p.y + 0.4 || y < p.y - 2.4) continue;
            Vec3 q = new Vec3(p.x, y + 0.12, p.z);
            StrikeFx.later((int) (d * 0.8), () -> WorldFx.spawn(f.level, Reg.PUFF_FX.get(), 0xD8E4DC, q, new Vec3(n.x * 0.16, 0.03, n.z * 0.16), 0.7f));
            var below = f.level.getBlockState(BlockPos.containing(q.x, y - 0.1, q.z));
            if (below.is(net.minecraft.tags.BlockTags.DIRT)) bit(f.level, Element.LIFE, q, new Vec3(n.x * 0.22, 0.12, n.z * 0.22), 0.9f);
        }
    }

    // ---------- Огонёк ----------

    private static void lantern(Show f, Vec3 at) {
        f.flare(at, 1.7f, 12);
        f.pop(at, 0.8f, 11);
        for (int i = 0; i < 10; i++) {
            double a = Mth.TWO_PI * i / 10;
            bit(f.level, f.el, at, new Vec3(Math.cos(a) * 0.05, 0.02 + f.r.nextDouble() * 0.05, Math.sin(a) * 0.05), 0.8f);
        }
        f.glows(at, 8, 0.5, 0.02, 1.1f);
    }

    // ---------- Замена ----------

    /** Блок сменился: золото вспыхивает на его грани (dir — нормаль); s — шагов от середины, края меняются позже. */
    private static void exchange(Show f, Vec3 at, Vec3 dir, float s) {
        Vec3 c = at.add(SpellFx.unit(dir, UP).scale(0.56));
        StrikeFx.later(1 + (int) (s * 2), () -> {
            f.pop(c, 0.42f, 9);
            f.flare(c, 0.55f, 6);
            f.bits(c, 6, 0.09, 0.9f);
        });
    }

    /** Золотая рамка обегает всё, что сменилось: at — середина, s — половина стороны. */
    private static void frame(Show f, Vec3 at, Vec3 dir, float s) {
        Vec3 n = SpellFx.unit(dir, UP), c = at.add(n.scale(0.54));
        // стороны рамки — вдоль граней блока
        Vec3 a = Math.abs(n.y) > 0.5 ? new Vec3(1, 0, 0) : new Vec3(-n.z, 0, n.x), b = n.cross(a);
        double h = s + 0.06;
        for (int i = 0; i < 2; i++) {
            double from = 0.5 * i;
            f.flow(fixed(c), s * 1.5f + 0.5f, 17, (u, t) -> {
                double k = Mth.frac(from + u * 0.46 + t * 0.045) * 4, side = Math.floor(k), w = (k - side) * 2 - 1;
                double x = side == 0 ? w : side == 1 ? 1 : side == 2 ? -w : -1, y = side == 0 ? -1 : side == 1 ? w : side == 2 ? 1 : -w;
                return c.add(a.scale(x * h)).add(b.scale(y * h));
            }, 48, 0.075f, 1.5f, 0.05f, (t, left) -> t / 5f, ZERO, fade(1, 6, 1f));
        }
    }

    // ---------- Стазис ----------

    /** Цель вмерзает в лёд: dir — (номер существа, ширина, срок в тактах), s — рост. Держат — лёд стоит. */
    private static void stasis(Show f, Vec3 at, Vec3 dir, float s) {
        int ticks = Math.max(10, (int) dir.z) + 2;
        String key = "ice" + (int) dir.x;
        if (keep(key, ticks)) return;
        Entity e = entity(f.level, dir.x);
        Place feet = e == null ? fixed(at) : on(e, 0);
        double w = Math.max(0.4, dir.y);
        int n = 7;
        Shape[] all = new Shape[n + 1];
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * (i + 0.6 * f.r.nextDouble()) / n;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a)), o = out.scale(w * 0.5 + 0.12);
            float len = s * (i % 2 == 0 ? 0.72f + 0.22f * f.r.nextFloat() : 0.36f + 0.2f * f.r.nextFloat());
            Vec3 axis = UP.add(out.scale(i % 2 == 0 ? 0.12 : 0.5));
            all[i] = f.add(new Crystal(f.level, t -> feet.at(t).add(o), axis, len, 0.12f + 0.07f * (float) w + 0.03f * s, ticks, f.el, i * 0.35f));
            if (e != null) all[i].whileTrue = e::isAlive;
        }
        double r = w * 0.5 + 0.95;
        all[n] = f.mark(t -> feet.at(t).add(0, 0.05, 0), r, ticks + 12, "frost", (t, left) -> Math.min(2, (int) (t / 2f)), (t, left) -> (float) r, fade(0, 12, 0.95f), null);
        Vec3 mid = at.add(0, s * 0.5, 0);
        f.pop(mid, 0.55f + s * 0.25f, 9);
        f.flare(mid, 0.9f + s * 0.3f, 8);
        f.bits(at.add(0, 0.3, 0), 8, 0.12, 1f);
        all[n].each = t -> { // иней осыпается, пока время стоит
            if (t % 3 != 0) return;
            Vec3 p = feet.at(t).add((f.r.nextDouble() - 0.5) * (w + 0.9), s * (0.6 + 0.6 * f.r.nextDouble()), (f.r.nextDouble() - 0.5) * (w + 0.9));
            MagicLight.glow(f.level, 0xE8F8FF, p.x, p.y, p.z, 0, -0.012, 0, 0.6f);
        };
        hold(key, all);
    }

    // ---------- Шаг ветра ----------

    /** Рывок от at на dir: вихрь под ногами, где стоял и где встал, между ними — струи. */
    private static void windStep(Show f, Vec3 at, Vec3 dir) {
        double len = dir.length();
        Vec3 n = SpellFx.unit(dir, new Vec3(0, 0, 1)), side = SpellFx.basis(n)[0], end = at.add(dir);
        Fn grow = (t, left) -> 1.35f * easeOut(t / 6f);
        f.mark(fixed(at.add(0, 0.05, 0)), 1.4, 16, "gale", ZERO, grow, fade(0, 9, 1f), (t, left) -> t * 0.4f);
        StrikeFx.later(2, () -> f.mark(fixed(end.add(0, 0.05, 0)), 1.4, 18, "gale", ZERO, grow, fade(0, 10, 1f), (t, left) -> -t * 0.4f));
        f.pop(at.add(0, 0.8, 0), 0.9f, 9);
        for (int i = 0; i < 6; i++) {
            double h = 0.2 + 1.35 * i / 5, off = (f.r.nextDouble() - 0.5) * 0.9, a0 = f.r.nextDouble() * 6;
            float wait = f.r.nextFloat() * 2f;
            f.flow(fixed(at.add(dir.scale(0.5))), (float) len, 13, (u, t) -> at.add(dir.scale(u)).add(side.scale(off + 0.12 * Math.sin(a0 + u * 7))).add(0, h + 0.1 * Math.cos(a0 + u * 6), 0),
                    18, 0.11f, (float) len * 0.35f, 0.08f, (t, left) -> (t - wait) / 3.5f, (t, left) -> (t - wait - 2f) / 7f, fade(0, 4, 1f));
        }
        for (double k = 0.5; k < len; k += 0.9) {
            Vec3 p = at.add(n.scale(k)).add(0, 0.15, 0);
            WorldFx.spawn(f.level, Reg.PUFF_FX.get(), 0xE4F0E8, p, n.scale(0.05).add(WorldFx.jitter(f.r, 0.02)), 0.55f);
        }
        f.bits(at.add(0, 0.5, 0), 8, 0.14, 1f);
    }

    // ---------- Оберег ----------

    /** Купол вокруг игрока: dir.x — номер существа, s — радиус щита. Граница на земле — ровно по радиусу. */
    private static void ward(Show f, Vec3 at, Vec3 dir, float s) {
        String key = "ward" + (int) dir.x;
        if (keep(key, 27)) return;
        Entity e = entity(f.level, dir.x);
        Place feet = e == null ? fixed(at) : on(e, 0);
        Dome dome = f.add(new Dome(f.level, feet, s, 27));
        Decal rim = f.mark(t -> feet.at(t).add(0, 0.05, 0), s + 0.1, 27, "bound", ZERO, (t, left) -> s * 1.04f * easeOut(t / 7f), fade(2, 7, 0.95f), (t, left) -> t * 0.02f);
        dome.each = t -> {
            if (t % 4 != 0) return;
            double a = f.r.nextDouble() * Mth.TWO_PI;
            Vec3 p = feet.at(t).add(Math.cos(a) * s, 0.1, Math.sin(a) * s);
            MagicLight.glow(f.level, f.el.color, p.x, p.y, p.z, 0, 0.03, 0, 0.9f);
        };
        if (e != null) dome.whileTrue = rim.whileTrue = e::isAlive;
        for (int i = 0; i < 2; i++) {
            double a0 = Math.PI * i;
            f.flow(feet, s + 1, 12, (u, t) -> {
                double a = a0 + u * 3.4 + t * 0.1;
                return feet.at(t).add(Math.cos(a) * s, 0.1 + u * 0.5, Math.sin(a) * s);
            }, 22, 0.12f, 2f, 0.08f, (t, left) -> t / 6f, (t, left) -> (t - 5f) / 6f, ONE);
        }
        hold(key, dome, rim);
    }

    /** Снаряд погас о купол: at — где, dir.x — чей щит. По плёнке расходится рябь. */
    private static void deflect(Show f, Vec3 at, Vec3 dir) {
        Entity e = entity(f.level, dir.x);
        Vec3 c = at;
        List<Shape> held = HELD.get("ward" + (int) dir.x);
        if (held != null && e != null && held.get(0) instanceof Dome dome && dome.isAlive()) {
            Vec3 out = SpellFx.unit(at.subtract(e.position().add(0, 0.8, 0)), UP);
            dome.ripple(out);
            c = e.position().add(out.scale(dome.reach - 0.5f));
        }
        f.pop(c, 0.6f, 8);
        f.flare(c, 0.9f, 7);
        f.bits(c, 8, 0.13, 1f);
    }

    // ---------- Цепь молний ----------

    /** Звено от at на dir; s — которое по счёту: разряд виден скачками, от цели к цели. */
    private static void chain(Show f, Vec3 at, Vec3 dir, int s) {
        StrikeFx.later(s * 2, () -> {
            Vec3 end = at.add(dir);
            WorldFx.spawn(f.level, Reg.BOLT_FX.get(), f.el.color, at, dir, 1.35f);
            WorldFx.spawn(f.level, Reg.BOLT_FX.get(), 0xFFFFFF, at, dir, 0.6f);
            f.flare(end, 1.5f, 8);
            f.pop(end, 1.0f, 9);
            StrikeFx.later(2, () -> f.pop(end.add(WorldFx.jitter(f.r, 0.25)), 0.75f, 7));
            f.bits(end, 7, 0.2, 1.1f);
            float y = f.ground(end);
            if (!Float.isNaN(y)) {
                f.mark(fixed(new Vec3(end.x, y + 0.05, end.z)), 1.15, 18, "fork", loop(3, 2.5f), (t, left) -> 1.1f, fade(0, 8, 1f), null);
            }
            if (s == 0) WorldFx.shake(end, 0.35f, 3, 14);
        });
    }

    // ---------- Возведение ----------

    private static void raiseBlock(Show f, Vec3 at, int index) {
        StrikeFx.later(index, () -> {
            f.pop(at, 0.8f, 8);
            f.puffs(at.add(0, -0.3, 0), 2, 0.5, 0x8A7A66, 0.8f);
            for (int i = 0; i < 4; i++) {
                double a = f.r.nextDouble() * Mth.TWO_PI;
                bit(f.level, f.el, at.add(Math.cos(a) * 0.6, 0, Math.sin(a) * 0.6), new Vec3(Math.cos(a) * 0.08, 0.14, Math.sin(a) * 0.08), 1.1f);
            }
        });
    }

    /** Весь столб разом: at — основание, dir — куда и на сколько вырос. Две каменные струи обвивают его. */
    private static void raiseColumn(Show f, Vec3 at, Vec3 dir) {
        double len = dir.length();
        Vec3 n = SpellFx.unit(dir, UP);
        Vec3[] b = SpellFx.basis(n);
        for (int i = 0; i < 2; i++) {
            double a0 = Math.PI * i;
            f.flow(fixed(at.add(dir.scale(0.5))), (float) len + 1, 18, (u, t) -> {
                double a = a0 + u * (2 + len);
                return at.add(dir.scale(u * 1.05)).add(b[0].scale(Math.cos(a) * 0.86)).add(b[1].scale(Math.sin(a) * 0.86));
            }, 12 + (int) (len * 6), 0.12f, (float) len * 0.6f, 0.06f, (t, left) -> t / 8f, (t, left) -> (t - 7f) / 10f, ONE);
        }
        if (n.y > 0.5) f.mark(fixed(at.add(0, 0.05, 0)), 1.8, 14, "dust", ZERO, (t, left) -> 0.5f + 1.3f * easeOut(t / 10f), fade(0, 8, 1f), null);
        WorldFx.shake(at, 0.2f, 3, 9);
    }

    // ---------- Перенос ----------

    /** Складка пространства: in — появился, иначе ушёл. Столб сворачивается в нить (или разворачивается из неё). */
    private static void transfer(Show f, Vec3 at, boolean in) {
        Vec3 mid = at.add(0, 1.1, 0);
        int life = 16;
        Fn fold = in ? (t, left) -> Math.max(0, 6 - (int) (t / life * 7)) : once(7);
        Flip column = new Flip(f.level, fixed(at), life, "fold", 2f, fold, (t, left) -> 0.72f, fade(0, in ? 5 : 1, 1f));
        column.upright = column.bottom = true;
        f.add(column);
        f.flare(mid, 1.7f, 10);
        Fn ring = in ? (t, left) -> Math.max(0, 2 - (int) (t / 6)) : (t, left) -> Math.min(2, (int) (t / 7));
        f.mark(fixed(at.add(0, 0.05, 0)), 1.9, 24, "fold", ring, (t, left) -> 1.8f, fade(1, 8, 1f), (t, left) -> (in ? -0.22f : 0.22f) * t);
        for (int i = 0; i < 3; i++) {
            double a0 = Mth.TWO_PI * i / 3;
            f.flow(fixed(mid), 3f, 17, (u, t) -> {
                double k = in ? u : 1 - u, a = a0 + k * 3.6 + t * 0.1;
                return at.add(Math.cos(a) * (0.25 + 1.4 * k), 0.15 + 2.0 * (1 - k), Math.sin(a) * (0.25 + 1.4 * k));
            }, 24, 0.1f, 2f, 0.06f, (t, left) -> t / 7f, (t, left) -> (t - 5f) / 9f, ONE);
        }
        if (in) f.bits(mid, 16, 0.16, 1.1f);
        else f.gather(fixed(mid), 1.9, 18, 0.02f, 1.1f);
        f.glows(mid, 10, 0.7, 0.04, 1.1f);
    }

    // ---------- Ледяное копьё ----------

    private static final double LANCE_SPEED = 4.5;

    /** Глыба льда летит от at на dir; s — 1, с Расширением 1.5. На конце — ёж кристаллов и иней. */
    private static void lance(Show f, Vec3 at, Vec3 dir, float s) {
        double len = dir.length();
        if (len < 0.3) return;
        Vec3 n = dir.scale(1 / len), end = at.add(dir);
        int fly = Math.max(1, (int) Math.ceil(len / LANCE_SPEED));
        Crystal spear = new Crystal(f.level, t -> at.add(n.scale(Math.min(len, t * LANCE_SPEED))), n, 0.95f * s, 0.17f * s, fly, f.el, 0);
        spear.spear = true;
        spear.shatter = false;
        f.add(spear);
        f.flow(fixed(at.add(dir.scale(0.5))), (float) len, fly + 9, (u, t) -> at.add(dir.scale(u)), 16, 0.2f * s, (float) len * 0.45f, 0.1f,
                (t, left) -> (float) (t * LANCE_SPEED / len), (t, left) -> (t - fly) / 8f, fade(0, 6, 1f));
        for (double k = 0.8; k < len - 1; k += 0.8) {
            Vec3 p = at.add(n.scale(k));
            StrikeFx.later((int) (k / LANCE_SPEED), () -> {
                bit(f.level, f.el, p.add(WorldFx.jitter(f.r, 0.15)), WorldFx.jitter(f.r, 0.04), 0.7f);
                WorldFx.spawn(f.level, Reg.PUFF_FX.get(), 0xDCF2FC, p, WorldFx.jitter(f.r, 0.015), 0.4f);
            });
        }
        StrikeFx.later(fly, () -> {
            f.flare(end, 1.4f * s, 9);
            f.pop(end.subtract(n.scale(0.3)), 1.05f * s, 10);
            BlockHitResult hit = f.level.clip(new ClipContext(end.subtract(n.scale(0.4)), end.add(n.scale(0.5)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty()));
            boolean wall = hit.getType() == HitResult.Type.BLOCK;
            Vec3 face = wall ? Vec3.atLowerCornerOf(hit.getDirection().getNormal()) : n.scale(-1), foot = wall ? hit.getLocation() : end;
            Vec3[] b = SpellFx.basis(face);
            int count = wall ? 6 : 5;
            for (int i = 0; i < count; i++) {
                double a = Mth.TWO_PI * (i + 0.5 * f.r.nextDouble()) / count;
                Vec3 out = b[0].scale(Math.cos(a)).add(b[1].scale(Math.sin(a)));
                f.add(new Crystal(f.level, fixed(foot.add(out.scale(0.1 * s))), face.scale(0.75).add(out.scale(0.55 + 0.5 * f.r.nextDouble())),
                        (0.5f + 0.4f * f.r.nextFloat()) * s, 0.09f * s, wall ? 26 : 12, f.el, i * 0.3f));
            }
            Fn grow = (t, left) -> 1.4f * s * easeOut(t / 5f), frames = (t, left) -> Math.min(2, (int) (t / 2.5f));
            if (wall && face.y > 0.5) f.mark(fixed(foot.add(0, 0.05, 0)), 1.5 * s, 70, "frost", frames, grow, fade(0, 20, 0.95f), null);
            else if (wall) f.add(new Plate(f.level, fixed(foot.add(face.scale(0.03))), face, 70, "mark_frost", frames, grow, fade(0, 20, 0.95f), ZERO).onWall());
            f.bits(end.subtract(n.scale(0.2)), Math.round(10 * s), 0.17, 1.1f);
            WorldFx.shake(end, 0.18f * s, 2, 8);
        });
    }

    private static void splinter(Show f, Vec3 at) {
        StrikeFx.later(4, () -> {
            f.pop(at, 0.6f, 8);
            f.bits(at, 6, 0.12, 0.9f);
        });
    }

    // ---------- Исцеление ----------

    /** Живые струи обвивают тело снизу вверх: dir.x — номер существа, s — радиус круга на земле. */
    private static void mend(Show f, Vec3 at, Vec3 dir, float s) {
        Entity e = entity(f.level, dir.x);
        Place feet = e == null ? fixed(at) : on(e, 0);
        double h = e == null ? 1.8 : e.getBbHeight(), w = (e == null ? 0.6 : e.getBbWidth()) * 0.5 + 0.42;
        for (int i = 0; i < 2; i++) {
            double a0 = Math.PI * i;
            f.flow(feet, (float) h + 1, 30, (u, t) -> {
                double a = a0 + u * 7.5 + t * 0.13, q = w * (1 - 0.2 * u) * (1 - Math.pow(u, 3)); // над головой сходятся в одну точку
                return feet.at(t).add(Math.cos(a) * q, 0.1 + u * (h + 0.4), Math.sin(a) * q);
            }, 34, 0.13f, 3f, 0.06f, (t, left) -> t / 13f, (t, left) -> (t - 11f) / 15f, ONE);
        }
        double r = Math.max(1.0, s);
        f.mark(fixed(at.add(0, 0.05, 0)), r + 0.2, 60, "meadow", (t, left) -> Math.min(2, (int) (t / 3f)), (t, left) -> (float) (r * (0.55 + 0.5 * easeOut(t / 9f))),
                fade(0, 18, 0.95f), null);
        sprouts(f, at, r * 0.92, 4 + (int) (r * 3), 58);
        Vec3 mid = at.add(0, h * 0.55, 0);
        f.flare(mid, 1.2f, 10);
        StrikeFx.later(9, () -> f.pop(feet.at(0).add(0, h + 0.25, 0), 0.6f, 11));
        for (int i = 0; i < 9; i++) {
            double a = f.r.nextDouble() * Mth.TWO_PI, q = r * Math.sqrt(f.r.nextDouble());
            bit(f.level, f.el, at.add(Math.cos(a) * q, 0.15, Math.sin(a) * q), new Vec3(0, 0.07 + f.r.nextDouble() * 0.06, 0), 0.95f);
        }
        f.glows(at.add(0, 0.4, 0), 8, Math.min(1.2, r * 0.6), 0.05, 1f);
    }

    /** Ростки проклёвываются из земли в круге радиуса r. */
    private static void sprouts(Show f, Vec3 at, double r, int n, int life) {
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * i * 0.618, q = r * Math.sqrt((i + 0.6) / n);
            Vec3 p = at.add(Math.cos(a) * q, 0, Math.sin(a) * q);
            float y = f.ground(p.add(0, 0.05, 0));
            if (Float.isNaN(y)) continue;
            int kind = f.r.nextInt(6), wait = (int) (q * 2.2);
            float size = 0.2f + 0.07f * f.r.nextFloat();
            Vec3 foot = new Vec3(p.x, y, p.z);
            StrikeFx.later(wait, () -> {
                Flip s = new Flip(f.level, fixed(foot), life - wait, "sprout", 1f, (t, left) -> kind, (t, left) -> size * spring(t / 6f) * Math.min(1f, left / 6f), ONE);
                s.upright = s.bottom = true;
                f.add(s);
            });
        }
    }

    /** Нежить обожжена светом исцеления. */
    private static void purify(Show f, Vec3 at) {
        Show light = f.as(Element.LIGHT);
        light.flare(at, 1.4f, 10);
        light.pop(at, 0.95f, 10);
        light.bits(at, 10, 0.13, 1f);
    }

    // ---------- Каменные шипы ----------

    private static void spike(Show f, Vec3 at, float s) {
        f.mark(fixed(at.add(0, 0.03, 0)), 1.1 * s, 34, "crack", (t, left) -> t < 2 ? 0 : t < 5 ? 1 : t < 14 ? 2 : 3, (t, left) -> 1.05f * s, fade(0, 12, 1f), null);
        f.pop(at.add(0, 0.45, 0), 0.8f * s, 9);
        for (int i = 0; i < 7; i++) {
            double a = f.r.nextDouble() * Mth.TWO_PI;
            bit(f.level, f.el, at.add(Math.cos(a) * 0.3, 0.15, Math.sin(a) * 0.3), new Vec3(Math.cos(a) * 0.1, 0.24 + f.r.nextDouble() * 0.16, Math.sin(a) * 0.1), 1.2f);
        }
        f.puffs(at.add(0, 0.15, 0), 3, 0.5, 0x8A7A66, 0.8f);
        WorldFx.shake(at, 0.14f, 2, 8);
    }

    // ---------- Воронка ----------

    private static String at(Vec3 p) {
        return Mth.floor(p.x * 4) + "," + Mth.floor(p.y * 4) + "," + Mth.floor(p.z * 4);
    }

    /** Чёрное солнце, к которому стекается всё вокруг; s — радиус тяги, он же круг на земле. Сервер шлёт каждые 10 тактов. */
    private static void vortex(Show f, Vec3 c, float s) {
        String key = "vortex" + at(c);
        if (keep(key, 16)) return;
        Fn alive = fade(3, 4, 1f);
        // чёрное солнце; диск вокруг него с дырой посередине — шар не режет, спереди проходит перед ним, сзади за ним
        Flip orb = f.add(new Flip(f.level, fixed(c), 16, "orb", 1f, loop(4, 2.5f),
                (t, left) -> (1.25f + 0.07f * Mth.sin(t * 0.5f)) * spring(t / 8f) * Math.min(1f, left / 3f), ONE));
        Plate disc = f.add(new Plate(f.level, fixed(c), new Vec3(0.2, 1, 0.12), 16, "mark_ring", ZERO, (t, left) -> 2.35f * spring(t / 9f), alive, (t, left) -> t * 0.2f));
        float y = f.ground(c);
        boolean near = !Float.isNaN(y) && y > c.y - 3.3;
        Shape floor = !near ? disc
                : f.mark(fixed(new Vec3(c.x, y + 0.05, c.z)), s, 16, "whirl", ZERO, (t, left) -> s * easeOut(t / 12f), (t, left) -> 0.95f * alive.at(t, left), (t, left) -> t * 0.07f);
        Show stone = f.as(Element.STONE);
        orb.each = t -> {
            f.gather(fixed(c), s * 0.75, 2, 0.028f, 1.15f);
            if (near) { // земля крошится и уходит вверх, в шар
                double a = f.r.nextDouble() * Mth.TWO_PI, q = s * (0.25 + 0.6 * f.r.nextDouble());
                Vec3 g = new Vec3(c.x + Math.cos(a) * q, y + 0.1, c.z + Math.sin(a) * q);
                f.add(new Bit(f.level, stone.el, g, new Vec3(-Math.sin(a) * 0.1, 0.12, Math.cos(a) * 0.1), 1.5f).to(fixed(c), 0.022f, 34));
                if (t % 3 == 0) WorldFx.spawn(f.level, Reg.PUFF_FX.get(), 0x5A4470, g, new Vec3(-Math.cos(a) * 0.07, 0.05, -Math.sin(a) * 0.07), 0.8f);
            }
            if (t % 3 != 0) return;
            double a0 = f.r.nextDouble() * Mth.TWO_PI, lift = f.r.nextDouble() * 2.4 - 0.7, r0 = s * (0.6 + 0.35 * f.r.nextDouble());
            f.flow(fixed(c), s, 18, (u, q) -> {
                double k = 1 - u, a = a0 + u * 4.2;
                return c.add(Math.cos(a) * r0 * k, lift * k, Math.sin(a) * r0 * k);
            }, 20, 0.19f, 2f, 0.05f, (q, left) -> q / 11f, (q, left) -> (q - 6f) / 11f, ONE);
        };
        f.flare(c, 2.2f, 12);
        WorldFx.shake(c, 0.25f, 4, 14);
        hold(key, orb, disc, floor);
    }

    /** Схлопнулась: всё к середине, вспышка, и осколки врассыпную. */
    private static void collapse(Show f, Vec3 c, float s) {
        List<Shape> held = HELD.remove("vortex" + at(c));
        if (held != null) held.forEach(p -> p.end(3));
        f.gather(fixed(c), 1.6, 14, 0.06f, 1.2f);
        StrikeFx.later(2, () -> {
            f.flare(c, 3.2f, 11);
            f.pop(c, 2.3f, 12);
            StrikeFx.later(2, () -> f.pop(c, 1.5f, 10));
            f.bits(c, 26, 0.34, 1.4f);
            f.add(new Plate(f.level, fixed(c), UP, 12, "mark_fold", ZERO, (t, left) -> s * 0.6f * easeOut(t / 9f), fade(0, 9, 1f), (t, left) -> t * 0.12f));
            WorldFx.shake(c, 0.5f, 4, 16);
        });
    }

    // ---------- Клинки ветра ----------

    private static void blade(Show f, Vec3 at, Vec3 dir, float s) {
        if (dir.length() < 0.2) return;
        f.add(new Cutter(f.level, at, dir, s, true));
        Cutter c = f.add(new Cutter(f.level, at, dir, s, false));
        Vec3 n = dir.normalize(), side = SpellFx.unit(n.cross(UP), new Vec3(1, 0, 0));
        double len = dir.length();
        c.each = t -> {
            double d = t * BattleSigils.BLADE_SPEED;
            Vec3 p = at.add(n.scale(Math.min(len, d)));
            if (d < len) {
                double k = (f.r.nextBoolean() ? 1 : -1) * s;
                bit(f.level, f.el, p.add(side.scale(k)).add(n.scale(-0.7 * s)), n.scale(-0.03).add(WorldFx.jitter(f.r, 0.02)), 0.8f);
            } else if (d - BattleSigils.BLADE_SPEED < len) {
                f.pop(p, 0.65f, 8);
                f.bits(p, 5, 0.13, 1f);
            }
        };
        for (int i = 0; i < 2; i++) { // струи следом за кромкой
            double k = (i == 0 ? 0.55 : -0.55) * s;
            int life = (int) (len / BattleSigils.BLADE_SPEED) + 6;
            f.flow(fixed(at.add(dir.scale(0.5))), (float) len, life, (u, t) -> at.add(dir.scale(u)).add(side.scale(k * (1 + 0.15 * Math.sin(u * 20)))), 24, 0.09f, (float) len * 0.35f, 0f,
                    (t, left) -> (float) ((t * BattleSigils.BLADE_SPEED - 0.7) / len), (t, left) -> (float) ((t * BattleSigils.BLADE_SPEED - 3.6) / len), fade(1, 4, 0.8f));
        }
    }

    // ---------- Сотрясение ----------

    /** Земля трескается до радиуса s, и от середины бежит вал пыли — с той же скоростью, что и сам удар на сервере. */
    private static void quake(Show f, Vec3 c, float s) {
        int run = Math.max(3, (int) Math.ceil(s / BattleSigils.QUAKE_STEP));
        Vec3 at = c.add(0, 0.05, 0);
        f.mark(fixed(at), s, run + 46, "crack", (t, left) -> t < run * 0.25f ? 0 : t < run * 0.6f ? 1 : t < run + 12 ? 2 : 3, (t, left) -> s, fade(0, 18, 1f), null);
        Decal ring = f.mark(fixed(at), s * 1.08, run + 5, "dust", ZERO, (t, left) -> (float) Math.min(s * 1.08, 0.4 + (t + 1) * BattleSigils.QUAKE_STEP), fade(0, 6, 1f), (t, left) -> t * 0.01f);
        ring.each = t -> {
            double q = (t + 1) * BattleSigils.QUAKE_STEP;
            if (q > s) return;
            int n = 4 + (int) (q * 2.2);
            for (int i = 0; i < n; i++) {
                double a = Mth.TWO_PI * (i + f.r.nextDouble()) / n;
                Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a)), p = c.add(out.scale(q));
                float y = f.ground(p.add(0, 0.05, 0));
                if (Float.isNaN(y)) continue;
                Vec3 g = new Vec3(p.x, y + 0.1, p.z);
                if (i % 2 == 0) WorldFx.spawn(f.level, Reg.PUFF_FX.get(), 0x9A8468, g, out.scale(0.07).add(0, 0.05, 0), 0.85f);
                else bit(f.level, f.el, g, out.scale(0.07).add(0, 0.2 + f.r.nextDouble() * 0.16, 0), 1.25f);
            }
        };
        f.pop(c.add(0, 0.35, 0), 1.3f, 10);
        f.flare(c.add(0, 0.3, 0), 1.6f, 7);
        WorldFx.shake(c, 0.65f, 4, 16);
    }

    // ---------- Иссушение ----------

    /** Кровь струится из цели к навершию: dir — (номер бьющего, номер цели, 0), s — толщина. Сервер шлёт, пока держат. */
    private static void drain(Show f, Vec3 at, Vec3 dir, float s) {
        String key = "drain" + (int) dir.x + ":" + (int) dir.y;
        if (keep(key, 8)) return;
        Entity who = entity(f.level, dir.x), whom = entity(f.level, dir.y);
        if (who == null || whom == null) return;
        Place from = on(whom, whom.getBbHeight() * 0.55), tip = t -> {
            float p = Mth.frac(t);
            Vec3 look = who.getViewVector(p), side = SpellFx.unit(look.cross(UP), new Vec3(1, 0, 0));
            return who.getEyePosition(p).add(look.scale(1.05)).add(side.scale(0.32)).add(0, -0.28, 0);
        };
        Shape[] all = new Shape[4];
        for (int i = 0; i < 2; i++) {
            double a0 = Math.PI * i;
            float half = (i == 0 ? 0.17f : 0.1f) * s;
            Path path = (u, t) -> {
                Vec3 a = from.at(t), b = tip.at(t), d = b.subtract(a);
                Vec3[] q = SpellFx.basis(SpellFx.unit(d, UP));
                double bow = Math.sin(Math.PI * u), w = a0 + u * 8 - t * 0.35, r = 0.2 * s * bow;
                return a.add(d.scale(u)).add(0, -0.25 * bow, 0).add(q[0].scale(Math.cos(w) * r)).add(q[1].scale(Math.sin(w) * r));
            };
            for (int g = 0; g < 2; g++) {
                all[i * 2 + g] = f.add(new Flow(f.level, from, 16f, 8, f.el, path, 30, half, 4f, 0.16f, (t, left) -> t / 4f, (t, left) -> left < 4 ? 1f - left / 4f : 0f, ONE, g == 0));
                all[i * 2 + g].whileTrue = () -> who.isAlive() && whom.isAlive();
            }
        }
        all[3].each = t -> {
            Vec3 a = from.at(t);
            if (t % 9 == 1) f.pop(a, 0.6f * s, 9);
            if (t % 2 == 0) f.add(new Bit(f.level, f.el, a.add(WorldFx.jitter(f.r, 0.3)), WorldFx.jitter(f.r, 0.05), 1f).to(tip, 0.035f, 22));
            if (t % 5 == 0) {
                Vec3 b = tip.at(t);
                f.add(new FxParticles.Flare(f.level, b.x, b.y, b.z, f.el.color, 0.32f, 6));
            }
        };
        hold(key, all);
    }

    // ---------- Звездопад ----------

    /** Метка на земле (радиус удара s) и камень: at — куда упадёт, dir — откуда летит. Внутренний круг сжимается к удару. */
    private static void meteor(Show f, Vec3 at, Vec3 dir, float s) {
        int fall = BattleSigils.METEOR_FALL;
        Vec3 g = at.add(0, 0.06, 0);
        f.mark(fixed(g), s, fall + 2, "warn", loop(4, 2.5f), (t, left) -> s * spring(t / 5f), fade(2, 2, 1f), null);
        f.mark(fixed(g.add(0, 0.01, 0)), s, fall + 1, "warn", loop(4, 2f), (t, left) -> s * (1f - 0.92f * Math.min(1f, t / fall)), fade(3, 2, 0.9f), null);
        Place fly = t -> at.add(dir.scale(1 - Math.pow(Mth.clamp(t / fall, 0f, 1f), 1.35)));
        Vec3 start = at.add(dir);
        WorldFx.spawn(f.level, Reg.METEOR_FX.get(), f.el.color, start, dir.scale(-1));
        Vec3 back = dir.normalize();
        Flip ball = f.add(new Flip(f.level, t -> fly.at(t).subtract(back.scale(0.25)), fall, "ball", 1f, loop(4, 1.6f), (t, left) -> 1.35f, (t, left) -> 0.92f));
        for (int i = 0; i < 3; i++) {
            double a0 = Mth.TWO_PI * i / 3;
            Vec3[] b = SpellFx.basis(back);
            for (boolean glow : new boolean[]{true, false}) {
                f.add(new Flow(f.level, fly, 9f, fall, f.el, (u, t) -> {
                    double k = 1 - u, d = k * (3 + 4 * Math.min(1, t / fall)), a = a0 + k * 4 + t * 0.4;
                    return fly.at(t).add(back.scale(d)).add(b[0].scale(Math.cos(a) * 0.45 * (1 - k * 0.6))).add(b[1].scale(Math.sin(a) * 0.45 * (1 - k * 0.6)));
                }, 20, 0.42f, 1.6f, -0.14f, ONE, ZERO, fade(2, 1, 1f), glow));
            }
        }
        ball.each = t -> {
            Vec3 p = fly.at(t);
            for (int i = 0; i < 2; i++) bit(f.level, f.el, p.add(WorldFx.jitter(f.r, 0.5)), back.scale(0.12).add(WorldFx.jitter(f.r, 0.06)), 1.5f);
            f.puffs(p.add(back.scale(1.2)), 1, 0.4, 0x4A3E3A, 1.4f);
            if (t % 3 == 0) { // угли поднимаются по краю метки
                double a = f.r.nextDouble() * Mth.TWO_PI;
                Vec3 e = at.add(Math.cos(a) * s * 0.95, 0.1, Math.sin(a) * s * 0.95);
                MagicLight.glow(f.level, f.el.color, e.x, e.y, e.z, 0, 0.05, 0, 1.1f);
            }
        };
    }

    /** Удар: огненный шар во весь радиус s, вал пыли, остывающий кратер. */
    private static void crater(Show f, Vec3 at, float s) {
        Vec3 mid = at.add(0, s * 0.3, 0);
        f.flare(mid, s * 0.95f, 11);
        f.pop(mid, s * 0.72f, 14);
        for (int i = 0; i < 5; i++) {
            double a = Mth.TWO_PI * (i + 0.4 * f.r.nextDouble()) / 5;
            Vec3 p = at.add(Math.cos(a) * s * 0.5, s * (0.12 + 0.2 * f.r.nextDouble()), Math.sin(a) * s * 0.5);
            StrikeFx.later(1 + i % 3 * 2, () -> f.pop(p, s * (0.26f + 0.1f * f.r.nextFloat()), 12));
        }
        StrikeFx.later(4, () -> f.pop(at.add(0, s * 0.72, 0), s * 0.42f, 13));
        scorch(f, at.add(0, 0.01, 0), UP, s * 0.95, 190);
        Show stone = f.as(Element.STONE);
        f.mark(fixed(at.add(0, 0.08, 0)), s * 1.5, 14, "dust", ZERO, (t, left) -> s * (0.4f + 1.1f * easeOut(t / 11f)), fade(0, 8, 1f), (t, left) -> t * 0.01f);
        for (int i = 0; i < 34; i++) {
            double a = f.r.nextDouble() * Mth.TWO_PI, v = 0.12 + f.r.nextDouble() * 0.28;
            Vec3 out = new Vec3(Math.cos(a) * v, 0.24 + f.r.nextDouble() * 0.34, Math.sin(a) * v);
            bit(f.level, i % 2 == 0 ? f.el : stone.el, at.add(out.x * 3, 0.3, out.z * 3), out, 1.6f);
        }
        for (int i = 0; i < 14; i++) {
            double a = Mth.TWO_PI * i / 14;
            WorldFx.spawn(f.level, Reg.PUFF_FX.get(), 0x6A5A50, at.add(Math.cos(a) * s * 0.4, 0.2, Math.sin(a) * s * 0.4), new Vec3(Math.cos(a) * 0.16, 0.05, Math.sin(a) * 0.16), 1.5f);
        }
        StrikeFx.later(6, () -> f.puffs(at.add(0, s * 0.4, 0), 9, s * 0.35, 0x3E3632, 1.9f));
        for (int k = 0; k < 6; k++) { // кратер ещё тлеет
            StrikeFx.later(14 + k * 12, () -> f.glows(at.add(0, 0.2, 0), 4, s * 0.5, 0.035, 1.1f));
        }
        WorldFx.shake(at, 1f, 8, 34);
    }

    // ---------- Цветение ----------

    /** Луг разрастается до радиуса s, из земли лезут ростки. */
    private static void growth(Show f, Vec3 at, float s) {
        float r = s + 0.5f;
        f.mark(fixed(at.add(0, 0.05, 0)), r, 80, "meadow", (t, left) -> Math.min(2, (int) (t / 3.5f)), (t, left) -> r * (0.35f + 0.65f * easeOut(t / 12f)), fade(0, 24, 1f), null);
        sprouts(f, at.add(0, 0.1, 0), r * 0.9, 8 + (int) (s * 7), 78);
        for (int i = 0; i < 2; i++) {
            double a0 = Math.PI * i;
            f.flow(fixed(at), r + 1.5f, 22, (u, t) -> {
                double a = a0 + u * 4.6, q = r * (0.15 + 0.8 * u);
                return at.add(Math.cos(a) * q, 0.25 + 0.5 * Math.sin(Math.PI * u), Math.sin(a) * q);
            }, 30, 0.13f, 3f, 0.05f, (t, left) -> t / 11f, (t, left) -> (t - 9f) / 12f, ONE);
        }
        f.pop(at.add(0, 0.7, 0), 0.8f, 11);
        for (int i = 0; i < 10 + (int) (s * 5); i++) {
            double a = f.r.nextDouble() * Mth.TWO_PI, q = r * Math.sqrt(f.r.nextDouble());
            bit(f.level, f.el, at.add(Math.cos(a) * q, 0.2, Math.sin(a) * q), new Vec3(0, 0.1 + f.r.nextDouble() * 0.1, 0), 1.05f);
        }
    }

    // ---------- Чутьё недр ----------

    /** Золотой вал бежит по земле вровень с самим поиском (руды загораются, когда он их прошёл); s — радиус. */
    private static void oreSense(Show f, Vec3 at, float s) {
        int run = (int) Math.ceil(s / UtilitySigils.ORE_WAVE);
        for (int i = 0; i < 2; i++) {
            float peak = i == 0 ? 1f : 0.6f;
            double lift = 0.05 + 0.02 * i;
            StrikeFx.later(i * 4, () -> f.mark(fixed(at.add(0, lift, 0)), s, run + 5, "pulse", ZERO, (t, left) -> (float) Math.min(s, 0.5 + t * UtilitySigils.ORE_WAVE),
                    fade(0, 6, peak), (t, left) -> t * 0.015f));
        }
        f.pop(at.add(0, 0.25, 0), 0.9f, 10);
        for (int i = 0; i < 12; i++) { // золото уходит в землю
            double a = Mth.TWO_PI * i / 12;
            Vec3 p = at.add(Math.cos(a) * 1.1, 1.3 + f.r.nextDouble() * 0.5, Math.sin(a) * 1.1);
            f.add(new Bit(f.level, f.el, p, new Vec3(-Math.sin(a) * 0.08, 0, Math.cos(a) * 0.08), 1f).to(fixed(at.add(0, -0.2, 0)), 0.02f, 24));
        }
    }

    // ---------- Парение ----------

    /** Вихрь под ногами держит в воздухе: dir.x — номер существа. */
    private static void levitate(Show f, Vec3 at, Vec3 dir) {
        String key = "lift" + (int) dir.x;
        if (keep(key, 14)) return;
        Entity e = entity(f.level, dir.x);
        Place feet = e == null ? fixed(at) : on(e, 0.06);
        Fn fade = fade(2, 6, 1f);
        Plate top = f.add(new Plate(f.level, feet, UP, 14, "mark_gale", ZERO, (t, left) -> 0.85f * spring(t / 6f), fade, (t, left) -> t * 0.34f));
        Plate low = f.add(new Plate(f.level, t -> feet.at(t).add(0, -0.5, 0), UP, 14, "mark_gale", ZERO, (t, left) -> 0.55f * spring(t / 8f), (t, left) -> 0.7f * fade.at(t, left),
                (t, left) -> -t * 0.4f));
        top.each = t -> {
            if (t % 4 == 0) {
                double a0 = f.r.nextDouble() * Mth.TWO_PI;
                f.flow(feet, 2.5f, 13, (u, q) -> {
                    double a = a0 + u * 5;
                    return feet.at(q).add(Math.cos(a) * (0.3 + 0.55 * u), -1.4 + 1.4 * u, Math.sin(a) * (0.3 + 0.55 * u));
                }, 18, 0.09f, 2f, 0.06f, (q, left) -> q / 7f, (q, left) -> (q - 4f) / 8f, ONE);
            }
            if (t % 3 == 0) bit(f.level, f.el, feet.at(t).add(WorldFx.jitter(f.r, 0.4)), new Vec3(0, -0.06, 0), 0.8f);
        };
        if (e != null) top.whileTrue = low.whileTrue = e::isAlive;
        hold(key, top, low);
    }

    // ---------- Эфирный мост ----------

    /** Плита встала: осколки эфира сходятся в неё, и по верху проходит вспышка. */
    private static void bridge(Show f, Vec3 at) {
        Vec3 top = at.add(0, 0.55, 0);
        f.pop(top, 0.6f, 9);
        f.flare(at, 0.8f, 7);
        f.gather(fixed(at), 0.95, 5, 0.03f, 1f);
        f.bits(top, 3, 0.07, 0.9f);
    }
}
