package arcanum.client;

import arcanum.abyss.AbyssFx;
import arcanum.abyss.logic.AbyssMath.Boon;
import arcanum.client.SigilShapes.Fn;
import arcanum.core.Reg;
import arcanum.core.SigilArt.Element;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static arcanum.client.SigilShapes.easeOut;
import static arcanum.client.SigilShapes.fade;
import static arcanum.client.SigilShapes.fixed;
import static arcanum.client.SigilShapes.on;

/** Эффекты Бездонного лабиринта (п. 4.145): всё лиловое тянет вниз, всё золотое — домой. Неподвижное рисует {@link AbyssMarks}. */
final class AbyssArt {
    private AbyssArt() {}

    private static final Fn ONE = (t, left) -> 1f, ZERO = (t, left) -> 0f;
    private static final int VIOLET = 0xA066F0;
    /** Колодцы, что сейчас затягивают: до какого такта мира. */
    private static final Map<BlockPos, Long> PULLS = new HashMap<>();

    static float pull(BlockPos well, long now) {
        Long end = PULLS.get(well);
        return end == null || now > end ? 0 : 1 - Math.max(0, end - 10 - now) / 40f;
    }

    static void play(ClientLevel level, int kind, Vec3 at, Vec3 dir, float s) {
        SigilFx.Show f = new SigilFx.Show(level, Element.VOID, level.random);
        switch (kind) {
            case AbyssFx.PULL -> pull(f, at, Math.max(10, (int) dir.x));
            case AbyssFx.FALL -> fall(f, at, dir.y);
            case AbyssFx.RISE -> rise(f, at, Math.max(6, (int) dir.x), s);
            case AbyssFx.GATE_SHUT -> gate(f, at, true);
            case AbyssFx.GATE_OPEN -> gate(f, at, false);
            case AbyssFx.SEAL_BREAK -> seal(f, at);
            case AbyssFx.HATCH -> hatch(f, at, s);
            case AbyssFx.BOON -> {
                Entity e = SigilFx.entity(level, dir.x);
                if (e != null) boon(f, e, Boon.values()[Mth.clamp((int) dir.y, 0, Boon.values().length - 1)]);
            }
            case AbyssFx.STORM -> storm(f, at, Math.max(6, (int) dir.x), s);
            case AbyssFx.HOME -> home(f, at);
            default -> {
            }
        }
    }

    /** Колодец затягивает: струи закручиваются к середине и уходят вниз, над краем встаёт вихрь пыли. */
    private static void pull(SigilFx.Show f, Vec3 at, int ticks) {
        if (PULLS.size() > 32) PULLS.clear();
        PULLS.put(BlockPos.containing(at.subtract(0, 0.2, 0)), f.level().getGameTime() + ticks + 10);
        for (int i = 0; i < 5; i++) {
            double a0 = Mth.TWO_PI * i / 5, lift = 0.5 + 0.35 * (i % 3);
            int k = i;
            StrikeFx.later(i * 4, () -> f.flow(fixed(at), 2.6f, ticks - k * 4 + 4, (u, t) -> {
                double a = a0 + u * 6.4 + t * 0.12, q = 2.2 * Math.pow(1 - u, 1.4) + 0.06;
                return at.add(Math.cos(a) * q, lift * (1 - u) - 0.3 * u, Math.sin(a) * q);
            }, 30, 0.12f, 3f, 0.06f, (t, left) -> t / 14f, (t, left) -> 1 - left / 10f, fade(4, 6, 0.9f)));
        }
        for (int t = 0; t < ticks; t += 3) StrikeFx.later(t, () -> f.gather(fixed(at.add(0, -0.1, 0)), 1.9, 2, 0.05f, 0.8f));
    }

    /** Упали на этаж: столб тает сверху вниз, пол вздрагивает кольцом. */
    private static void fall(SigilFx.Show f, Vec3 at, double drop) {
        Vec3 foot = at.add(0, drop, 0);
        for (int i = 0; i < 4; i++) {
            double a0 = Mth.TWO_PI * i / 4;
            f.flow(fixed(at.add(0, drop / 2, 0)), (float) -drop, 26, (u, t) -> {
                double a = a0 + u * 5 + t * 0.05, q = 1.5 + 0.5 * u;
                return at.add(Math.cos(a) * q, drop * u, Math.sin(a) * q);
            }, 30, 0.13f, 3f, 0.08f, (t, left) -> t / 12f, (t, left) -> (t - 10f) / 15f, fade(3, 8, 0.85f));
        }
        StrikeFx.later(8, () -> {
            float y = f.ground(foot);
            Vec3 g = Float.isNaN(y) ? foot : new Vec3(foot.x, y, foot.z);
            f.mark(fixed(g.add(0, 0.05, 0)), 3.4, 26, "whirl", ZERO, (t, left) -> 3.2f * easeOut(t / 12f), fade(2, 14, 0.8f), (t, left) -> t * 0.1f);
            WorldFx.spawn(f.level(), Reg.RING_FX.get(), VIOLET, g.add(0, 0.1, 0), new Vec3(4, 0, 0));
            f.puffs(g.add(0, 0.2, 0), 6, 1.4, 0x5A4470, 0.9f);
        });
    }

    /** Из пола лезет враг: воронка раскрывается, крошка летит вверх, в конце — выброс. */
    private static void rise(SigilFx.Show f, Vec3 at, int ticks, float s) {
        double r = 1.15 * s;
        f.mark(fixed(at.add(0, 0.05, 0)), r + 0.2, ticks + 10, "whirl", ZERO, (t, left) -> (float) r * easeOut(t / 10f), fade(3, 9, 1f), (t, left) -> t * 0.16f);
        for (int t = 4; t < ticks; t += 4) StrikeFx.later(t, () -> {
            double a = f.r().nextDouble() * Mth.TWO_PI, q = r * 0.6 * f.r().nextDouble();
            SigilShapes.bit(f.level(), Element.VOID, at.add(Math.cos(a) * q, 0.1, Math.sin(a) * q), new Vec3(0, 0.1 + 0.08 * f.r().nextDouble(), 0), 0.8f);
        });
        StrikeFx.later(ticks - 1, () -> {
            f.pop(at.add(0, 0.7 * s, 0), 0.8f * s, 9);
            f.bits(at.add(0, 0.4, 0), Math.round(6 * s), 0.16, 0.9f);
            f.puffs(at.add(0, 0.3, 0), 3, 0.5 * s, 0x5A4470, 0.8f);
        });
    }

    /** Столбик решётки: струя снизу вверх — закрылось, сверху вниз — открылось. */
    private static void gate(SigilFx.Show f, Vec3 at, boolean shut) {
        double y0 = shut ? -1.5 : 2.4, y1 = shut ? 2.4 : -1.5;
        f.flow(fixed(at), 3f, 16, (u, t) -> at.add(0.12 * Math.sin(u * 6 + t * 0.3), y0 + (y1 - y0) * u, 0.12 * Math.cos(u * 6 + t * 0.3)), 14, 0.2f, 1.5f, 0.08f,
                (t, left) -> t / 7f, (t, left) -> (t - 6f) / 9f, ONE);
        f.bits(at.add(0, shut ? 1.5 : -1, 0), shut ? 2 : 5, 0.1, 0.8f);
        if (!shut) f.puffs(at, 1, 0.3, 0x5A4470, 0.7f);
    }

    /** Печать лопнула: вспышка, осколки во все стороны, волна по полу, а сила уходит вверх тремя струями. */
    private static void seal(SigilFx.Show f, Vec3 at) {
        f.flare(at, 2.6f, 12);
        f.pop(at, 1.5f, 12);
        f.bits(at, 26, 0.3, 1.4f);
        WorldFx.spawn(f.level(), Reg.RING_FX.get(), VIOLET, at.subtract(0, 0.3, 0), new Vec3(6.5, 0, 0));
        for (int i = 0; i < 3; i++) {
            double a0 = Mth.TWO_PI * i / 3;
            f.flow(fixed(at.add(0, 2, 0)), 4.5f, 24, (u, t) -> {
                double a = a0 + u * 4 + t * 0.06, q = 0.35 + 0.5 * Math.sin(Math.PI * Math.min(1, u * 1.2)) * (1 - 0.6 * u);
                return at.add(Math.cos(a) * q, -0.6 + 4.6 * u, Math.sin(a) * q);
            }, 22, 0.2f, 2f, 0.05f, (t, left) -> easeOut(t / 12f), (t, left) -> (t - 8f) / 15f, ONE);
        }
        WorldFx.shake(at, 0.4f, 6, 18);
    }

    /** Люк провалился: дно уходит, из проёма бьёт столб и осыпаются края. */
    private static void hatch(SigilFx.Show f, Vec3 at, float half) {
        for (int i = 0; i < 6; i++) {
            double a0 = Mth.TWO_PI * i / 6;
            f.flow(fixed(at.add(0, 2, 0)), 6f, 34, (u, t) -> {
                double a = a0 + u * 4.5 + t * 0.08, q = half * (0.55 + 0.75 * u);
                return at.add(Math.cos(a) * q, -2.5 + 7 * u, Math.sin(a) * q);
            }, 30, 0.2f, 3f, 0.07f, (t, left) -> t / 14f, (t, left) -> (t - 14f) / 19f, fade(2, 10, 1f));
        }
        for (int i = 0; i < 12; i++) {
            double a = Mth.TWO_PI * i / 12, q = half + 0.4;
            Vec3 e = at.add(Math.cos(a) * q, 0.6, Math.sin(a) * q);
            f.puffs(e, 1, 0.3, 0x4A3C5C, 1.1f);
            if (i % 2 == 0) f.as(Element.STONE).bits(e, 3, 0.12, 1.1f);
        }
        f.flare(at.add(0, 0.5, 0), 3.4f, 14);
        WorldFx.spawn(f.level(), Reg.RING_FX.get(), VIOLET, at.add(0, 0.7, 0), new Vec3(half + 4, 0, 0));
        WorldFx.shake(at, 0.55f, 8, 26);
    }

    /** Стихия дара — по его цвету. */
    static Element element(Boon b) {
        return switch (b) {
            case MIGHT -> Element.FIRE;
            case SKIN -> Element.STONE;
            case VIGOR, THIRST -> Element.BLOOD;
            case SPRING -> Element.LIFE;
            case HASTE -> Element.WIND;
            case THRIFT -> Element.ETHER;
            case GREED -> Element.GOLD;
        };
    }

    private static void boon(SigilFx.Show void_, Entity e, Boon b) {
        SigilFx.Show f = void_.as(element(b));
        SigilShapes.Place feet = on(e, 0);
        double h = e.getBbHeight(), w = e.getBbWidth() * 0.5 + 0.45;
        for (int i = 0; i < 3; i++) {
            double a0 = Mth.TWO_PI * i / 3;
            f.flow(feet, (float) h + 1.2f, 34, (u, t) -> {
                double a = a0 + u * Mth.TWO_PI * 1.6 - t * 0.1, q = w * (1.25 - 0.45 * u);
                return feet.at(t).add(Math.cos(a) * q, 0.08 + u * (h + 0.2), Math.sin(a) * q);
            }, 40, 0.1f, 4, 0.05f, (t, left) -> t / 15f, (t, left) -> (t - 14f) / 19f, ONE);
        }
        f.glows(e.position().add(0, h * 0.5, 0), 8, 0.6, 0.03, 0.9f);
        WorldFx.spawn(f.level(), Reg.RING_FX.get(), element(b).color, e.position().add(0, 0.1, 0), new Vec3(2.2, 0, 0));
    }

    /** Гроза: круг стоит, пока не ударит; разряды бегают по нему всё чаще. */
    private static void storm(SigilFx.Show void_, Vec3 at, int ticks, float r) {
        SigilFx.Show f = void_.as(Element.STORM);
        f.mark(fixed(at.add(0, 0.05, 0)), r + 0.3, ticks + 3, "bound", ZERO, (t, left) -> r, fade(3, 3, 1f), (t, left) -> t * 0.12f);
        f.mark(fixed(at.add(0, 0.06, 0)), r + 0.3, ticks + 1, "bound", ZERO, (t, left) -> r * (1 - 0.85f * Math.min(1, t / ticks)), fade(3, 2, 0.8f), (t, left) -> -t * 0.18f);
        for (int t = 4; t < ticks; t += 3) StrikeFx.later(t, () -> {
            double a = f.r().nextDouble() * Mth.TWO_PI;
            SigilShapes.bit(f.level(), Element.STORM, at.add(Math.cos(a) * r, 0.1, Math.sin(a) * r), new Vec3(0, 0.07, 0), 0.7f);
        });
        StrikeFx.later(ticks, () -> {
            f.mark(fixed(at.add(0, 0.05, 0)), r + 0.6, 26, "fork", (t, left) -> (int) (t / 3) % 3, (t, left) -> r + 0.4f, fade(0, 14, 1f), null);
            f.pop(at.add(0, 0.5, 0), r * 0.7f, 9);
            f.bits(at.add(0, 0.2, 0), 8, 0.2, 1f);
            WorldFx.shake(at, 0.25f, 3, 12);
        });
    }

    /** Нить уносит домой: золотой шнур обвивает и выдёргивает вверх. */
    private static void home(SigilFx.Show void_, Vec3 at) {
        SigilFx.Show f = void_.as(Element.GOLD);
        for (int i = 0; i < 3; i++) {
            double a0 = Mth.TWO_PI * i / 3;
            FateArt.cord(f, fixed(at.add(0, 2, 0)), 5f, 34, (u, t) -> {
                double a = a0 + u * 9 + t * 0.14, q = 0.85 * (1 - u * u) + 0.03;
                return at.add(Math.cos(a) * q, 0.06 + 5.5 * u * u, Math.sin(a) * q);
            }, 46, 0.09f, 8, 0.06f, (t, left) -> t / 13f, (t, left) -> (t - 14f) / 19f, ONE);
        }
        f.flare(at.add(0, 1, 0), 1.6f, 10);
        f.glows(at.add(0, 1, 0), 10, 0.7, 0.06, 1f);
        f.bits(at.add(0, 0.6, 0), 8, 0.14, 0.9f);
    }
}
