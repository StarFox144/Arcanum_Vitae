"""Рисунки печатей (п. 4.131): у каждой стихии свой язык — вспышка, отметина на земле, поток, осколки.

Кладёт в textures/particle/sigil/ цветные пиксельные спрайты (игра их не перекрашивает):
  pop_<стихия>_<0..6>   48×48 — вспышка по кадрам, лицом к камере;
  mark_<имя>_<кадр>     64×64 или 128×128 — рисунок на земле: показывает место и радиус действия;
  flow_<стихия>_<0..1>  64×16 — поток: по u бесшовный, течёт вдоль ленты;
  bit_<стихия>_<0..2>    8×8  — осколки, капли, листья;
  facet_<стихия>        16×32 — грань кристалла: низ у основания, верх у острия;
  tear_<0..5> 32×48 — прореха Разлома; fold_<0..6> 32×64 — складка Переноса; orb_<0..3> 48×48 — ядро Воронки;
  ball_<0..3> 32×32 — огненный шар Искры; sprout_<0..5> 16×16 — ростки; veil 32×32 — плёнка Оберега;
  surge_<0..1> 96×32 — вал студня Матери (гребень сверху), surge_wash 96×32 — мокрый след за ним; оба бесшовны по x.
Просмотр: python tools/GenSigilFx.py --sheet out.png [начало имени …]
"""
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from GenStrikeFx import CHIPS, PAL, Canvas, fan, noise  # noqa: E402

OUT = pathlib.Path("src/main/resources/assets/arcanum/textures/particle/sigil")

# кромка, светлый, основной, глубокий, тёмный
EL = {
    "fire": PAL["ember"],
    "frost": (0xFFFFFF, 0xE0F8FF, 0xA0DCFF, 0x5CA4E8, 0x2C5CB0),
    "storm": PAL["storm"],
    "wind": (0xFFFFFF, 0xE8FFF4, 0xB0F0D8, 0x70C4AC, 0x387C70),
    "stone": (0xFFE4B0, 0xD0B088, 0x9C7C58, 0x6C5238, 0x382818),
    "gold": (0xFFFFF0, 0xFFF0A0, 0xF8C848, 0xC88824, 0x744810),
    "life": (0xFFFFE4, 0xE0FFA8, 0x98E860, 0x48AC44, 0x1C6034),
    "void": PAL["void"],
    "blood": (0xFFE4DC, 0xFF8C80, 0xE03040, 0x94162C, 0x480816),
    "light": (0xFFFFFF, 0xFFFAD0, 0xFFE088, 0xF0A848, 0xA86420),
    "ether": PAL["ether"],
}
ELEMENTS = list(EL)
PETAL = (0xFFFFFF, 0xFFD0E4, 0xFF9CC4)


def polar(c, cx=None, cy=None):
    cx = c.w / 2 if cx is None else cx
    cy = c.h / 2 if cy is None else cy
    return np.hypot(c.x - cx, c.y - cy), np.arctan2(c.y - cy, c.x - cx)


def pol(c, r, a):
    return c.w / 2 + math.cos(a) * r, c.h / 2 + math.sin(a) * r


def shard(c, a, r0, r1, w, cols, al=255):
    """Осколок-ромб вдоль луча a: светлая и тёмная грань."""
    x0, y0 = pol(c, r0, a)
    x1, y1 = pol(c, r1, a)
    mx, my = pol(c, r0 + (r1 - r0) * 0.38, a)
    nx, ny = -math.sin(a) * w, math.cos(a) * w
    c.poly([(x0, y0), (mx + nx, my + ny), (x1, y1)], cols[0], al)
    c.poly([(x0, y0), (mx - nx, my - ny), (x1, y1)], cols[1], al)


def leaf(c, x, y, a, ln, w, col, vein):
    dx, dy = math.cos(a), math.sin(a)
    c.poly([(x - dx * ln, y - dy * ln), (x - dx * ln * 0.2 - dy * w, y - dy * ln * 0.2 + dx * w), (x + dx * ln, y + dy * ln),
            (x - dx * ln * 0.2 + dy * w, y - dy * ln * 0.2 - dx * w)], col)
    if vein:
        c.line([(x - dx * ln * 0.7, y - dy * ln * 0.7), (x + dx * ln * 0.6, y + dy * ln * 0.6)], 1, vein)


def rock(c, x, y, z, tw, r, cols):
    """Камень: неровный многоугольник, сверху свет, снизу тень."""
    q = [(x + math.cos(tw + w) * z * r.uniform(0.8, 1.25), y + math.sin(tw + w) * z * r.uniform(0.75, 1.1)) for w in np.linspace(0, 5.3, 6)]
    c.poly(q, cols[3])
    c.poly([(x - z * 0.1 + (X - x) * 0.72, y - z * 0.22 + (Y - y) * 0.62) for X, Y in q], cols[2])
    c.poly([(x - z * 0.2 + (X - x) * 0.4, y - z * 0.42 + (Y - y) * 0.3) for X, Y in q], cols[1])


def dot(c, x, y, col, al=255):
    c.put((np.abs(c.x - x) < 0.6) & (np.abs(c.y - y) < 0.6), col, al)


def arc(c, a0, a1, r0, r1, w, cols, al=(230, 255)):
    """Завиток: спиральная дуга, к концам сходит на нет; светлая середина."""
    n = max(10, int(abs(a1 - a0) * max(r0, r1) / 2))
    pts = [(pol(c, r0 + (r1 - r0) * i / n, a0 + (a1 - a0) * i / n), math.sin(math.pi * (i / n) ** 1.25)) for i in range(n + 1)]
    for k, (col, ww) in enumerate(zip(cols, (1.0, 0.45))):
        for (p, s), (q, _) in zip(pts, pts[1:]):
            if w * ww * s > 0.45:
                c.line([p, q], max(1, w * ww * s * 2), col, al[k])


# ---------- вспышки ----------

def pop(st, f):
    c = Canvas(48, 48)
    e, l, a, d, k = EL[st]
    t = (f + 0.6) / 7
    ease = 1 - (1 - t) ** 2.4
    R, A = polar(c)
    seed = 900 + ELEMENTS.index(st) * 13
    flash = 8 * (1 - t) ** 1.4 if f < 3 else 0
    if st == "fire":
        n = noise(seed, 48, 48, 7, 7) * 0.62 + noise(seed + 1, 48, 48, 3, 3) * 0.38
        up = np.hypot(c.x - 24, (c.y - 24 + 5 * t) * (1 - 0.12 * t))
        rad = 8 + 15 * ease
        lick = 1 + 0.16 * np.sin(A * 7 + f * 0.9) + 0.1 * np.sin(A * 11 - f)
        heat = 1.38 - up / (rad * lick) * 0.98 + (n - 0.5) * 1.35 - t * 0.8
        for th, col, al in ((0.1, k, 205), (0.28, d, 240), (0.48, a, 255), (0.72, l, 255), (0.98, e, 255)):
            c.put((R < 23.6) & (heat > th), col, al)
        c.cut((n < t * 0.98 - 0.34) | (R < rad * (t - 0.45) * 1.05))
        ang, r = fan(seed, 13)
        for i, q in enumerate(ang):
            x, y = pol(c, min(23, rad * r.uniform(1.0, 1.35)), q)
            if r.rand() > t * 0.7:
                dot(c, x, y - 2 * t, (l, a, e)[i % 3])
    elif st == "frost":
        ang, r = fan(seed, 13)
        for i, q in enumerate(ang):
            ln = r.uniform(0.5, 1.0) * 23
            r1, r0 = ln * min(1, ease * 1.15), ln * max(0, (t - 0.25) / 0.75) ** 0.9
            if r1 - r0 > 1:
                shard(c, q, r0, r1, r.uniform(1.7, 3.0) * (1 - 0.5 * t), ((l, d), (e, a), (a, d))[i % 3])
        n = noise(seed + 2, 48, 48, 3, 3)
        c.put((np.abs(R - 6 - 15 * ease) < 2.6) & (n > 0.66 + 0.1 * t), e, 235)  # морозная пыль
        c.disc(24, 24, flash, l)
        c.disc(24, 24, flash * 0.62, e)
    elif st == "storm":
        ang, r = fan(seed + f * 5, 8)
        for i, q in enumerate(ang):
            r0, r1 = 20 * max(0, t - 0.3), (12 + 11.5 * ease) * r.uniform(0.7, 1)
            pts = []
            for j in range(7):
                rr = r0 + (r1 - r0) * j / 6
                pts.append(pol(c, rr, q + (r.uniform(-2.6, 2.6) / max(6, rr) if j else 0)))
            c.line(pts, 3 * (1.1 - t), a)
            c.line(pts, 1.1, e if f < 4 else l)
            if f < 5:
                x, y = pts[3]
                s = 1 if i % 2 else -1
                c.line([(x, y), (x + math.cos(q + 0.8 * s) * 4, y + math.sin(q + 0.8 * s) * 4), (x + math.cos(q + 0.3 * s) * 7, y + math.sin(q + 0.3 * s) * 7)], 1, l)
        c.disc(24, 24, flash, l)
        c.disc(24, 24, flash * 0.65, e)
    elif st == "wind":
        ang, r = fan(seed, 4, 0.2)
        for i, q in enumerate(ang):  # завитки раскручиваются наружу
            r0 = 2 + 9 * ease
            arc(c, q + t * 1.5, q + t * 1.5 + 1.9, r0, r0 + 6 + 5 * ease, 3.2 * (1.2 - t), ((a, e), (d, l))[i % 2])
            arc(c, q + 0.6 + t * 1.9, q + 1.9 + t * 1.9, r0 * 0.6, r0 * 0.6 + 4 + 4 * ease, 1.7 * (1.12 - t), (l, e))
        c.disc(24, 24, flash * 0.6, e)
    elif st == "stone":
        n = noise(seed, 48, 48, 5, 5)
        rad = 7 + 14 * ease
        c.put((np.abs(R - rad * 0.8) < 6.5 * (1.1 - t)) & (n > 0.34 + 0.4 * t), a, 215)
        c.put((np.abs(R - rad * 0.76) < 4 * (1.1 - t)) & (n > 0.5 + 0.34 * t), l, 225)
        ang, r = fan(seed + 1, 10)
        for i, q in enumerate(ang):
            z = r.uniform(1.5, 3.6) * (1.12 - 0.5 * t)
            x, y = pol(c, min(21, rad * r.uniform(0.55, 1.12)), q + t * 0.2)
            rock(c, x, y - 2 * math.sin(math.pi * t), z, q + t * r.uniform(-3, 3), r, (e, l, a, d))
        c.put(R < flash * (0.15 + 1.5 * n), l, 255)  # вспышка рваная: ровный кружок в середине читался бы глазом
        c.put(R < flash * (1.45 * n - 0.2), e, 255)
    elif st == "gold":
        for i in range(2):  # два встречных завитка — одно меняется на другое
            q = 0.7 + math.pi * i + t * 2.6
            r0 = 5 + 8 * ease
            arc(c, q, q + 2.5, r0 + 5 * ease, r0 * 0.75, 3.4 * (1.05 - t), (a, e))
        ang, r = fan(seed, 11)
        for i, q in enumerate(ang):
            x, y = pol(c, min(22, (5 + 16 * ease) * r.uniform(0.6, 1.1)), q + t * 1.2)
            z = r.uniform(1.3, 2.4) * (1.1 - 0.6 * t)
            w = q + 0.5
            leaf(c, x, y, w, z * 1.5, max(0.9, z * 0.6), (l, a, e)[i % 3], None)
        c.disc(24, 24, flash * 0.75, l)
        c.disc(24, 24, flash * 0.45, e)
    elif st == "life":
        ang, r = fan(seed, 10, 0.25)
        for i, q in enumerate(ang):
            q += t * 1.25
            x, y = pol(c, 4 + 16.5 * ease * r.uniform(0.62, 1.05), q)
            s = 1.12 - 0.55 * t
            if i % 4 == 3:  # лепесток
                c.disc(x, y, 1.9 * s, PETAL[2])
                c.disc(x - 0.5, y - 0.5, 1.2 * s, PETAL[1])
            else:
                leaf(c, x, y, q + 1.0, 5.4 * s, 2.3 * s, (a, d, l)[i % 3], (l, a, e)[i % 3])
        c.disc(24, 24, flash * 0.9, l)
        c.disc(24, 24, flash * 0.55, e)
    elif st == "void":
        sw = 20 * (1 - t * 0.8) if f < 5 else 0
        n = noise(seed, 48, 48, 5, 5)
        arm = np.cos(3 * A + R * 0.4 + f * 1.3) + (n - 0.5) * 0.9
        body = (R < sw) & (arm > 0.05 + R / 34)
        c.put(body, d, 235)
        c.put(body & (arm > 0.45 + R / 46), a, 245)
        c.put(body & (arm > 0.88), l, 255)
        c.put((R < 6.5 * (1 - t) + 1) & (f < 5), k, 250)
        if f >= 2:
            ang, r = fan(seed + 1, 11)
            for i, q in enumerate(ang):
                rr, tw = r.uniform(8, 21) * min(1, (t - 0.18) * 1.6), r.uniform(0, 6) + t * 2
                x, y = pol(c, rr, q + 0.3)
                sz = r.uniform(2, 4.4) * (1.25 - t * 0.85)
                bit = [(x + math.cos(tw + w) * sz * h, y + math.sin(tw + w) * sz * h) for w, h in ((0, 1.3), (1.9, 0.7), (3.3, 0.9), (4.8, 0.6))]
                c.poly(bit, (k, d, k, a)[i % 4])
                c.line(bit[:2], 1, l)
    elif st == "blood":
        ang, r = fan(seed, 9, 0.45)
        rad = 4.5 + 9 * ease
        lob = sum(np.exp(-(np.angle(np.exp(1j * (A - q))) ** 2) / r.uniform(0.02, 0.09)) * r.uniform(0.15, 1.0) for q in ang)
        n = noise(seed + 4, 48, 48, 5, 5)
        edge = rad * (0.5 + np.minimum(lob, 1.05)) * (1 - 0.35 * t)
        m = (R < edge) & (n > t * 1.25 - 0.42)
        c.put(m, k, 235)
        c.put(m & (R < edge - 1.1), d, 245)
        c.put(m & (R < edge * 0.68), a, 250)
        c.put(m & (np.hypot(c.x - 21, c.y - 20) < rad * 0.3) & (n > 0.45), l, 250)
        for i, q in enumerate(ang):  # брызги: каждая сама по себе, капля остриём к середине
            for far in (1.0, 1.45):
                rr = min(22, rad * far * r.uniform(1.0, 1.5))
                z = r.uniform(0.9, 2.3) * (1.1 - 0.5 * t)
                x, y = pol(c, rr, q + r.uniform(-0.3, 0.3))
                if f:
                    c.disc(x, y, z, d)
                    c.disc(x, y, z * 0.72, a)
                    if z > 1.4:
                        dot(c, x - 0.6, y - 0.6, l)
    elif st == "light":
        ang, r = fan(seed, 9)
        for i, q in enumerate(ang):  # лепестки света и неровные лучи между ними
            ln = (7 + 11 * ease) * r.uniform(0.8, 1.08)
            r0 = ln * max(0, t - 0.3) * 1.2
            if ln - r0 > 1.5:
                x, y = pol(c, (r0 + ln) / 2, q)
                leaf(c, x, y, q, (ln - r0) / 2, 3.1 * (1.1 - t), (a, l)[i % 2], None)
                leaf(c, x, y, q, (ln - r0) / 2 * 0.7, 1.5 * (1.1 - t), e, None)
            q2, l2 = q + 0.36, 23 * min(1, ease * 1.1) * r.uniform(0.7, 1)
            if f < 5:
                c.line([pol(c, l2 * (0.45 + 0.4 * t), q2), pol(c, l2, q2)], 1.1, l)
        c.disc(24, 24, flash, l)
        c.disc(24, 24, flash * 0.65, e)
    elif st == "ether":
        ang, r = fan(seed, 10)
        for i, q in enumerate(ang):
            ln = r.uniform(0.6, 1.0) * 23
            r1, r0 = ln * min(1, ease * 1.15), ln * max(0, (t - 0.2) / 0.8) ** 0.85
            if r1 - r0 > 1:
                shard(c, q, r0, r1, r.uniform(1.5, 2.6) * (1 - 0.5 * t), ((l, a), (e, l), (a, d))[i % 3])
        for i in range(3):
            q = i * 2.1 + t * 1.4
            arc(c, q, q + 1.2, 6 + 13 * ease, 6 + 13 * ease, 1.7 * (1.05 - t), (a, l))
        c.disc(24, 24, flash * 0.9, l)
        c.disc(24, 24, flash * 0.55, e)
    return c.image()


# ---------- отметины на земле ----------

def crack_paths(seed, n, R, forks=2):
    """Ломаные трещины из середины: [(точки, толщина)], ветвятся."""
    r = np.random.RandomState(seed)
    ang, _ = fan(seed, n, 0.3)
    out = []

    def grow(x, y, a, ln, w, depth):
        pts = [(x, y)]
        done = 0
        while done < ln:
            step = r.uniform(3.5, 7.5)
            a2 = a + r.uniform(-0.62, 0.62)
            x += math.cos(a2) * step
            y += math.sin(a2) * step
            done += step
            pts.append((x, y))
            if depth and r.rand() < 0.3:
                grow(x, y, a2 + r.choice([-1, 1]) * r.uniform(0.5, 0.95), (ln - done) * r.uniform(0.35, 0.7), w * 0.62, depth - 1)
        out.append((pts, w))

    for q in ang:
        grow(0.0, 0.0, q, R * r.uniform(0.72, 1.0), 1.0, forks)
    return out


def draw_cracks(c, paths, reach, w, col, al=255):
    """Трещины, проросшие на долю reach радиуса: к концу тоньше."""
    cx, cy, lim = c.w / 2, c.h / 2, c.w / 2 * reach
    for pts, k in paths:
        for p, q in zip(pts, pts[1:]):
            rr = math.hypot(*q)
            if rr > lim:
                break
            ww = w * k * (1.08 - rr / (c.w / 2) * 0.85)
            if ww > 0.35:
                c.line([(p[0] + cx, p[1] + cy), (q[0] + cx, q[1] + cy)], max(1, ww), col, al)


def mark(name, f):
    if name == "scorch":  # выжженное пятно, в трещинах жар; остывает по кадрам
        c = Canvas(128, 128)
        R, A = polar(c)
        e, l, a, d, k = EL["fire"]
        n = noise(31, 128, 128, 15, 15) * 0.6 + noise(32, 128, 128, 6, 6) * 0.4
        lob = 1 + 0.1 * np.sin(A * 5 + 1) + 0.08 * np.sin(A * 9 + 2)
        q = R / (60 * lob) + (n - 0.5) * 0.55
        c.put(q < 0.98, 0x2A1C18, 120)
        c.put(q < 0.8, 0x1C1210, 190)
        c.put(q < 0.5, 0x120A0A, 225)
        paths = crack_paths(33, 9, 56)
        if f < 3:
            draw_cracks(c, paths, 0.94, (4.4, 3.2, 2)[f], (d, d, k)[f], (235, 220, 200)[f])
            draw_cracks(c, paths, (0.86, 0.68, 0.45)[f], (2.6, 1.6, 1)[f], (a, a, d)[f])
            if f < 2:
                draw_cracks(c, paths, (0.6, 0.34)[f], 1.3, (e, l)[f])
        r = np.random.RandomState(40 + f)
        for i in range((40, 24, 8)[min(f, 2)]):  # тлеющие угольки
            x, y = pol(c, r.uniform(6, 56), r.uniform(0, 6.28))
            dot(c, x, y, (l, a, d)[(i + f) % 3])
        return c
    if name == "warn":  # куда упадёт камень: огненный вал по краю, языки внутрь; кадры — пламя живёт
        c = Canvas(128, 128)
        R, A = polar(c)
        e, l, a, d, k = EL["fire"]
        r = np.random.RandomState(51)
        tongue = np.full(R.shape, 1.6)
        for i in range(30):  # каждый язык живёт сам: то вытягивается, то опадает, и клонится в свою сторону
            q0, wd, h, ph, lean = r.uniform(0, 6.283), r.uniform(0.05, 0.16), r.uniform(4, 15), r.uniform(0, 6.283), r.uniform(-0.012, 0.012)
            hh = h * (0.62 + 0.38 * math.sin(ph + f * 1.571))
            da = np.angle(np.exp(1j * (A - q0 - lean * (61.5 - R))))
            tongue = np.maximum(tongue, hh * np.clip(1 - np.abs(da) / wd, 0, 1) ** 0.7)
        n = noise(50 + f, 128, 128, 5, 5)
        depth = 61.5 - R + 1.2 * np.sin(A * 7 + f)
        tongue = tongue * (0.8 + 0.4 * n)
        c.put((depth > 0) & (depth < tongue + 2.6), d, 225)
        c.put((depth > 0) & (depth < tongue * 0.74 + 1.9), a, 245)
        c.put((depth > 0.5) & (depth < tongue * 0.42 + 1.3), l, 252)
        c.put((depth > 0.8) & (depth < 0.9 + tongue * 0.16), e, 255)
        for i in range(26):  # искры летят к середине
            x, y = pol(c, r.uniform(26, 50) - 3 * f, r.uniform(0, 6.283))
            dot(c, x, y, (l, a, d)[i % 3])
        return c
    if name == "frost":  # ледяной папоротник расползается по полу
        c = Canvas(64, 64)
        e, l, a, d, k = EL["frost"]
        R, A = polar(c)
        reach = (0.5, 0.8, 1.0)[f]
        n = noise(61, 64, 64, 8, 8)
        c.put((R / 30 + (n - 0.5) * 0.7) < reach * 0.92, a, 105)
        c.put((R / 30 + (n - 0.5) * 0.7) < reach * 0.6, l, 135)
        ang, r = fan(62, 9, 0.28)
        for q in ang:
            ln = 29 * r.uniform(0.75, 1) * reach
            bend = r.uniform(-0.3, 0.3)
            pts = [pol(c, ln * i / 8, q + bend * i / 8) for i in range(9)]
            c.line(pts, 1.3, l)
            for i in range(2, 8):  # перья ветви
                fr = ln * 0.3 * (1 - i / 9)
                for s in (-1, 1):
                    x, y = pts[i]
                    aa = q + bend * i / 8 + s * 0.85
                    c.line([(x, y), (x + math.cos(aa) * fr, y + math.sin(aa) * fr)], 1, e if (i + s) % 3 else a)
        return c
    if name == "fork":  # след молнии: ветвистый ожог
        c = Canvas(64, 64)
        e, l, a, d, k = EL["storm"]
        paths = crack_paths(71 + f, 6, 29, 3)
        draw_cracks(c, paths, 1.0, 2.6, d, 170)
        draw_cracks(c, paths, 0.92, 1.4, a, 235)
        draw_cracks(c, paths, 0.7, 1, e)
        return c
    if name == "crack":  # трещины Сотрясения растут, в глубине янтарный жар
        c = Canvas(128, 128)
        e, l, a, d, k = EL["stone"]
        paths = crack_paths(81, 11, 63, 2)
        reach = (0.35, 0.65, 0.97, 0.97)[f]
        draw_cracks(c, paths, reach, 5.0, 0x241A12, 235)
        if f < 3:
            draw_cracks(c, paths, reach * 0.95, 2.8, 0xD87820)
            draw_cracks(c, paths, reach * 0.72, 1.4, 0xFFE090)
        else:
            draw_cracks(c, paths, reach * 0.5, 1.6, 0x9C5418, 220)
        return c
    if name == "meadow":  # круг травы и цветов: растёт изнутри
        c = Canvas(128, 128)
        e, l, a, d, k = EL["life"]
        R, A = polar(c)
        reach = (0.55, 0.85, 1.0)[f]
        n = noise(91, 128, 128, 11, 11)
        c.put(R / 60 + (n - 0.5) * 0.6 < reach * 0.86, d, 70)
        r = np.random.RandomState(92)
        items = []
        for i in range(150):
            rr = 61 * math.sqrt(r.uniform(0.015, 0.94))
            items.append((rr, r.uniform(0, 6.283), r.uniform(0, 6.283), r.uniform(0.7, 1.15), r.randint(0, 9)))
        for rr, q, tw, s, kind in items:
            if rr > 61 * reach:
                continue
            x, y = pol(c, rr, q)
            if kind == 0:  # цветок: четыре лепестка враскос вокруг середины, все разного размера
                for j in range(5):
                    w = tw + j * 1.2566
                    c.disc(x + math.cos(w) * 1.9 * s, y + math.sin(w) * 1.9 * s, 1.25 * s, PETAL[1 + (rr > 30)])
                c.disc(x, y, 0.9, 0xFFE070)
            elif kind < 6:
                leaf(c, x, y, tw, 3.8 * s, 1.5 * s, (a, d, a, d, l)[kind - 1], (l, a, e, a, e)[kind - 1])
            else:
                dot(c, x, y, l if kind % 2 else e)
        return c
    if name == "whirl":  # диск Воронки: рукава закручены к середине (вращает игра)
        c = Canvas(128, 128)
        e, l, a, d, k = EL["void"]
        R, A = polar(c)
        n = noise(101, 128, 128, 9, 9)
        u = R / 62
        arm = np.cos(3 * A - 7.5 * np.sqrt(u + 0.02) * 2.0) + (n - 0.5) * 1.1
        fade = np.clip((1 - u) * 1.9, 0, 1)
        m = (u < 1) & (arm > 0.12 + 0.75 * u ** 2)
        c.put(u < 0.62, k, (150 * np.clip(1.2 - u / 0.62, 0, 1)).astype(int))
        c.put(m, d, (225 * fade).astype(int))
        c.put(m & (arm > 0.55 + 0.6 * u ** 2), a, (240 * fade).astype(int))
        c.put(m & (arm > 1.0 + 0.3 * u ** 2), l, (255 * fade).astype(int))
        c.put(u < 0.17 + 0.05 * (n - 0.5), k, 255)
        r = np.random.RandomState(103)
        for i in range(46):
            x, y = pol(c, r.uniform(14, 58), r.uniform(0, 6.283))
            dot(c, x, y, e if i % 3 == 0 else l, 230)
        return c
    if name == "ring":  # диск вокруг чёрного шара: в середине дыра, рукава закручены (вращает игра)
        c = Canvas(128, 128)
        e, l, a, d, k = EL["void"]
        R, A = polar(c)
        n = noise(105, 128, 128, 8, 8)
        u = R / 62
        arm = np.cos(2 * A - 11 * u) * 0.75 + np.cos(5 * A - 17 * u + 1) * 0.35 + (n - 0.5) * 1.2
        w = np.clip((u - 0.4) / 0.6, 0, 1)
        body = (u > 0.4 + 0.02 * np.sin(A * 7)) & (u < 1)
        c.put(body & (arm > -0.35 + 1.5 * w), d, (235 * (1 - 0.5 * w)).astype(int))
        c.put(body & (arm > 0.0 + 1.35 * w), a, (250 * (1 - 0.35 * w)).astype(int))
        c.put(body & (arm > 0.42 + 1.1 * w), l, 250)
        c.put(body & (u < 0.47) & (arm > -0.5), l, 255)
        c.put(body & (u < 0.435) & (arm > -0.9), e, 255)
        r = np.random.RandomState(106)
        for i in range(30):
            x, y = pol(c, r.uniform(36, 60), r.uniform(0, 6.283))
            dot(c, x, y, l if i % 3 else e, 230)
        return c
    if name == "gale":  # завихрение ветра под ногами (вращает игра)
        c = Canvas(64, 64)
        cols = EL["wind"]
        for i in range(3):
            q = i * 2.094
            arc(c, q, q + 2.7, 27, 9, 3.0, (cols[2], cols[0]), (200, 245))
            arc(c, q + 0.7, q + 2.2, 29, 21, 1.4, (cols[1], cols[0]), (190, 230))
        return c
    if name == "pulse":  # волна Чутья: бегущая кромка с золотой пылью позади
        c = Canvas(128, 128)
        e, l, a, d, k = EL["gold"]
        R, A = polar(c)
        n = noise(111, 128, 128, 6, 6)
        edge = 62 + 0.7 * np.sin(A * 9) + 0.5 * np.sin(A * 14 + 2)
        q = edge - R
        r = np.random.RandomState(112)
        t = 0.0
        while t < 6.2:  # за кромкой тянутся штрихи пыли разной длины — видно, что волна бежит наружу
            ln = r.uniform(3, 15) * (1.6 if r.rand() < 0.2 else 1)
            for j in range(int(ln)):
                x, y = pol(c, 60 - j, t + 0.0009 * j * j)
                dot(c, x, y, a if j < ln * 0.55 else d, int(225 * (1 - j / ln) ** 0.8) + 20)
            t += r.uniform(0.05, 0.17)
        c.put((q > 0) & (q < 2.3), a, 190)
        c.put((q > 0) & (q < 1.7) & (n > 0.3), l, 245)
        c.put((q > 0) & (q < 1.0), e, 255)
        for i in range(26):
            x, y = pol(c, r.uniform(40, 57), r.uniform(0, 6.283))
            dot(c, x, y, (e, l, a)[i % 3])
        return c
    if name == "loop":  # петля Узла судьбы: витой золотой шнур по кругу, от него тонкие ворсинки
        c = Canvas(128, 128)
        e, l, a, d, k = EL["gold"]
        R, A = polar(c)
        mid, amp, turns = 57.5, 2.1, 26
        c.put(np.abs(R - mid) < 4.6, k, 70)
        for q, (al, col) in enumerate(((255, (d, a)), (255, (a, l)))):  # две пряди: задняя темнее
            s = np.sin(A * turns + q * math.pi)
            off = np.abs(R - mid - amp * s)
            c.put(off < 2.0, col[0], al)
            c.put(off < 1.0, col[1], al)
        front = np.cos(A * turns)
        c.put((np.abs(R - mid - amp * np.sin(A * turns)) < 1.2) & (front > 0.2), e, 255)
        r = np.random.RandomState(144)
        for i in range(34):  # ворс наружу и внутрь
            t = r.uniform(0, 6.283)
            s = 1 if i % 3 else -1
            for j in range(int(r.uniform(2, 5))):
                x, y = pol(c, mid + s * (4 + j), t + 0.03 * j)
                dot(c, x, y, a if j < 2 else d, 210 - 40 * j)
        return c
    if name == "bound":  # граница Оберега: три ряда бегущих мазков, неровных
        c = Canvas(128, 128)
        e, l, a, d, k = EL["ether"]
        r = np.random.RandomState(121)
        for rad, count, w, cols in ((60.5, 9, 1.8, (l, e)), (56.5, 13, 1.1, (a, l)), (52, 7, 0.9, (d, a))):
            q = r.uniform(0, 6)
            for i in range(count):
                span = 6.283 / count * r.uniform(0.5, 0.92)
                arc(c, q, q + span, rad, rad - r.uniform(0, 1.6), w, cols, (225, 255))
                q += 6.283 / count
        R, A = polar(c)
        n = noise(122, 128, 128, 7, 7)
        c.put((R < 61) & (R > 44) & (n > 0.62) & (c.a[..., 3] == 0), a, 70)
        return c
    if name == "fold":  # пол под Переносом: нити пустоты втягиваются в точку
        c = Canvas(64, 64)
        e, l, a, d, k = EL["void"]
        ang, r = fan(131, 9, 0.3)
        reach = (1.0, 0.72, 0.4)[f]
        for i, q in enumerate(ang):
            r1 = 30 * reach * r.uniform(0.8, 1)
            arc(c, q + 1.1, q, r1 * 0.18, r1, 1.7, ((a, l), (d, a), (a, e))[i % 3])
        R, A = polar(c)
        c.put(R < 5.5 * reach + 1, k, 235)
        return c
    if name == "dust":  # вал пыли: кольцо клубов (растёт в игре)
        c = Canvas(128, 128)
        e, l, a, d, k = EL["stone"]
        R, A = polar(c)
        n = noise(141, 128, 128, 7, 7) * 0.6 + noise(142, 128, 128, 3.5, 3.5) * 0.4
        q = np.abs(R - 54.5) / 7.5
        c.put(q < 0.55 + (n - 0.42) * 1.9, d, 120)
        c.put(q < 0.42 + (n - 0.46) * 1.9, a, 190)
        c.put(q < 0.3 + (n - 0.52) * 2.0, l, 215)
        c.put(q < 0.16 + (n - 0.62) * 2.0, e, 225)
        return c
    raise KeyError(name)


MARKS = {"scorch": 4, "warn": 4, "frost": 3, "fork": 3, "crack": 4, "meadow": 3, "whirl": 1, "ring": 1, "gale": 1, "pulse": 1, "bound": 1, "loop": 1, "fold": 3, "dust": 1}


# ---------- потоки ----------

def tile_noise(seed, w, h, sx, sy):
    """Шум, бесшовный по x."""
    r = np.random.RandomState(seed)
    gx, gy = max(2, round(w / sx)), int(h / sy) + 3
    g = r.rand(gy, gx)
    g = np.concatenate([g, g[:, :2]], axis=1)
    x, y = np.meshgrid(np.arange(w) * gx / w, np.arange(h) / sy)
    x0, y0 = x.astype(int), y.astype(int)
    fx, fy = x - x0, y - y0
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    return (g[y0, x0] * (1 - fx) + g[y0, x0 + 1] * fx) * (1 - fy) + (g[y0 + 1, x0] * (1 - fx) + g[y0 + 1, x0 + 1] * fx) * fy


def flow(st, f):
    c = Canvas(64, 16)
    e, l, a, d, k = EL[st]
    seed = 1500 + ELEMENTS.index(st) * 9
    T = 2 * math.pi / 64
    v = np.abs(c.y - 8) / 8
    if st == "storm":
        for q, (w, col, amp) in enumerate(((3.4, a, 4.2), (1.3, e, 4.2), (1.0, l, 6.4))):
            r = np.random.RandomState(seed + f * 7 + (q == 2) * 3)
            ys = [8 + r.uniform(-amp, amp) for _ in range(9)]
            ys[-1] = ys[0]
            c.line([(i * 8, y) for i, y in enumerate(ys)], w, col, (170, 255, 220)[q])
        return c.image()
    n = tile_noise(seed + f, 64, 16, 9, 3)
    if st in ("blood", "life", "void", "fire"):
        mid = 8 + 1.4 * np.sin(c.x * T * 2 + f)
        w = 4.4 + 1.7 * np.sin(c.x * T * 3 + 1 + f * 2) + 2.4 * (n - 0.5)
        s = np.abs(c.y - mid) / np.maximum(w, 0.5)
        c.put(s < 1, k if st != "life" else d, 225)
        c.put(s < 0.82, d if st != "life" else a, 240)
        c.put(s < 0.55, a if st != "life" else l, 250)
        c.put((s < 0.28 + 0.2 * (n - 0.4)), l if st != "life" else e, 255)
        if st == "blood":  # сгустки бегут внутри, сверху блик
            for x in (9, 31, 50):
                c.disc(x, 8 + 1.4 * math.sin(x * T * 2 + f), 3.0, d)
                c.disc(x - 0.8, 7 + 1.4 * math.sin(x * T * 2 + f), 1.3, l)
        elif st == "life":
            for x, s1 in ((6, -1), (21, 1), (37, -1), (53, 1)):
                leaf(c, x, 8 + s1 * 5.4, -0.5 * s1, 3.6, 1.5, a, l)
        elif st == "void":
            c.put(s < 0.3, k, 255)
            c.put((s >= 0.3) & (s < 0.46), e, 250)
        return c.image()
    if st == "wind":  # раздельные струи: верхняя тоньше, все бесшовны
        for y0, amp, per, ph, w, col, al in ((8, 1.2, 1, 0, 2.6, a, 190), (8, 1.2, 1, 0, 1.1, e, 245), (4, 1.0, 2, 1, 1.0, l, 205), (12.4, 1.1, 1, 2.5, 1.2, l, 215)):
            gap = tile_noise(seed + int(y0), 64, 16, 12, 40)[0]
            for x in range(64):
                if gap[x] > 0.3 or w > 2:
                    y = y0 + amp * math.sin(x * T * per + ph + f)
                    c.put((np.abs(c.x - x - 0.5) < 0.6) & (np.abs(c.y - y) < w * (0.4 + 0.6 * gap[x])), col, al)
        return c.image()
    # frost, ether, light, gold, stone — грани вдоль потока
    t = 0.62 + 0.3 * np.sin(c.x * T * 4 + f) * np.sin(c.x * T + 1)
    s = v / np.maximum(t, 0.15)
    c.put(s < 1, d, 170)
    c.put(s < 0.76, a, 225)
    c.put(s < 0.48, l, 250)
    c.put(s < 0.24, e, 255)
    saw = ((c.x + (c.y - 8) * 0.8 + 4 * f) % 16) / 16
    c.cut((s > 0.5 + 0.5 * saw) & (s < 1.05))
    c.put((n > 0.7) & (s < 0.9), e, 250)
    return c.image()


# ---------- осколки ----------

BITS = {
    "frost": ("....0...|...01...|...012..|..0112..|..0122..|...122..|....2...|........", "........|.00.....|.0112...|..01122.|...1222.|.....2..|........|........",
              "........|..0.....|..01....|..0112..|...122..|....2...|........|........"),
    "wind": ("........|......0.|.....01.|...011..|.0112...|.12.....|........|........", "........|.....00.|...01...|..1.....|.1......|..2.....|........|........",
             "........|........|.....0..|..0011..|.112....|........|........|........"),
    "stone": ("........|..111...|.11122..|.122233.|.222333.|..3334..|........|........", "........|........|..011...|..1223..|.12233..|..333...|........|........",
              "........|........|........|...12...|..1233..|...33...|........|........"),
    "gold": ("........|....00..|...0011.|..00112.|..0112..|.0122...|.122....|........", "........|........|....01..|...012..|..012...|..12....|........|........",
             "........|........|.....0..|...001..|..0112..|..22....|........|........"),
    "life": ("......1.|....111.|...1102.|..11022.|..1022..|.1022...|.222....|3.......", "........|...PP...|..PWWQ..|..PWQQ..|...QQ...|........|........|........",
             "........|...11...|..1021..|..1022..|...22...|...3....|........|........"),
    "blood": ("...1....|...2....|..122...|..1222..|.12223..|.22233..|..333...|........", "........|...2....|..122...|..2223..|...33...|........|........|........",
              "........|........|........|...12...|...23...|........|........|........"),
    "light": ("........|..11....|.1001...|.10001..|..1001..|...11...|........|........", "........|........|..11....|..100...|...01...|........|........|........",
              "........|........|........|...0....|...11...|........|........|........"),
}
CHIP_OF = {"fire": "ember", "storm": "storm", "void": "void", "ether": "ether"}


def bit(st, i):
    rows = (BITS.get(st) or CHIPS[CHIP_OF[st]])[i].split("|")
    pal = EL[st]
    a = np.zeros((8, 8, 4), np.uint8)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row[:8]):
            if ch == ".":
                continue
            col = {"P": PETAL[1], "Q": PETAL[2], "W": PETAL[0]}.get(ch)
            col = pal[int(ch)] if col is None else col
            a[y, x] = ((col >> 16) & 255, (col >> 8) & 255, col & 255, 255)
    return Image.fromarray(a, "RGBA")


def facet(st):
    """Грань кристалла: светлые рёбра, косые внутренние плоскости, к основанию темнее."""
    c = Canvas(16, 32)
    e, l, a, d, k = EL[st]
    u = c.y / 32
    c.put(u >= 0, a, 225)
    c.put(u > 0.66, d, 235)
    c.put(u > 0.9, k, 245)
    c.put(u < 0.3, l, 230)
    band = (c.x * 1.1 + c.y * 0.7) % 14
    c.put((band < 3.4) & (u < 0.86), l, 235)
    c.put((band < 1.1) & (u < 0.8), e, 250)
    c.put((c.x < 1) | (c.x > 15), e, 250)
    n = noise(1777 + ELEMENTS.index(st), 16, 32, 4, 4)
    c.put((n > 0.76) & (u > 0.35), d, 235)
    return c.image()


# ---------- особые ----------

def tear(f):
    """Прореха Разлома: косая рваная щель раскрывается, в ней чернота и дальние искры, потом схлопывается."""
    c = Canvas(32, 48)
    e, l, a, d, k = EL["void"]
    open_ = (0.14, 0.6, 1.0, 0.86, 0.45, 0.12)[f]
    ys = [3, 9, 14, 21, 26, 33, 39, 45]
    mid = [20.5, 18.6, 19.2, 15.6, 16.6, 13.2, 13.8, 11]
    left = [0, 2.2, 5.6, 5.0, 8.6, 4.6, 3.2, 0]
    right = [0, 3.6, 3.4, 8.4, 6.0, 6.6, 2.0, 0]
    for grow, col, al in ((3.0, d, 150), (1.9, a, 235), (0.9, e, 255), (0.0, k, 255)):
        g = grow * (0.45 + 0.55 * open_)
        pts = [(m - q * open_ - g * (0 < i < 7), y - g * (i == 0) + g * (i == 7)) for i, (m, q, y) in enumerate(zip(mid, left, ys))]
        pts += [(m + q * open_ + g * (0 < i < 7), y) for i, (m, q, y) in reversed(list(enumerate(zip(mid, right, ys))))]
        c.poly(pts, col, al)
    r = np.random.RandomState(201)
    if open_ > 0.4:
        inside = (c.a[..., 0] == (k >> 16) & 255) & (c.a[..., 3] == 255)
        n = noise(202, 32, 48, 6, 6)
        c.put(inside & (n > 0.62), 0x34145C)
        for i in range(12):
            y = r.uniform(12, 36)
            x = np.interp(y, ys, mid) + r.uniform(-4.5, 4.5) * open_
            if inside[int(y), int(x)]:
                dot(c, x, y, (l, a, e)[i % 3])
    if f in (1, 2, 3):  # щель ползёт дальше из острых концов
        c.line([(20.5, 3), (23, 1.2), (24, -1)], 1, l)
        c.line([(11, 45), (9.4, 46.4), (9.8, 48)], 1, l)
    return c.image()


def fold(f):
    """Складка Переноса: силуэт света сжимается в нить, нить вспыхивает и рвётся."""
    c = Canvas(32, 64)
    e, l, a, d, k = EL["void"]
    half = (10.5, 8.0, 5.2, 2.8, 1.5, 1.0, 0.6)[f]
    top = (10, 6, 3, 1, 1, 1, 1)[f]
    n = noise(210 + f, 32, 64, 5, 9)
    u = (c.y - top) / (62 - top)
    body = np.sin(np.pi * np.clip(u, 0, 1)) ** 0.45 * half
    x = np.abs(c.x - 16 - 1.4 * np.sin(c.y * 0.23 + f) * (half > 2))
    m = (u > 0) & (u < 1)
    c.put(m & (x < body + 1.6 * n * (f < 5)), d, 190)
    c.put(m & (x < body * 0.8), a, 225)
    c.put(m & (x < body * 0.52), l, 245)
    c.put(m & (x < body * 0.26 + 0.55), e, 255)
    if f < 3:
        c.cut(m & (noise(230 + f, 32, 64, 14, 2.4) > 0.72) & (x > body * 0.35))  # рябь
    if f >= 5:
        c.cut(noise(240 + f, 32, 64, 40, 5) < 0.4 + 0.16 * (f - 4))
    r = np.random.RandomState(250 + f)
    for i in range(12):
        s = r.uniform(3, 14)
        dot(c, 16 + r.choice([-1, 1]) * s, r.uniform(6, 60), (l, a, e)[i % 3], 235)
    return c.image()


def orb(f):
    """Ядро Воронки — чёрное солнце: ровный чёрный шар и корона, языки которой закручены все в одну сторону."""
    c = Canvas(48, 48)
    e, l, a, d, k = EL["void"]
    R, A = polar(c)
    halo = noise(260 + f, 48, 48, 5, 5)
    out = np.clip((R - 13) / 10, 0, 1)
    turn = A + out * 1.3 - f * math.pi / 14  # семь языков: за четыре кадра — ровно на язык
    lick = 0.5 + 0.5 * np.cos(7 * turn)
    c.put(out < 0.24 + 0.72 * lick * (0.55 + 0.75 * halo), d, 205)
    c.put(out < 0.17 + 0.5 * lick * (0.5 + 0.75 * halo), a, 240)
    c.put(out < 0.13 + 0.24 * lick, l, 250)
    c.put(R < 14.3, e, 255)
    c.put(R < 13.1, k, 255)
    c.put((R < 12) & (np.hypot(c.x - 21.5, c.y - 21) > 12.2), 0x24103C, 255)
    return c.image()


def ball(f):
    """Огненный шар Искры: ядро и языки, живёт четырьмя кадрами."""
    c = Canvas(32, 32)
    e, l, a, d, k = EL["fire"]
    R, A = polar(c)
    n = noise(270 + f, 32, 32, 4, 4)
    lick = 1 + 0.07 * np.sin(A * 3 + f * 1.57) + 0.06 * np.sin(A * 7 - f * 3.14)
    heat = 1.5 - R / (11.2 * lick) + (n - 0.5) * 0.95
    for th, col in ((0.2, d), (0.45, a), (0.78, l), (1.05, e)):
        c.put(heat > th, col, 255 if th > 0.3 else 225)
    r = np.random.RandomState(280 + f)
    for i in range(6):
        x, y = pol(c, r.uniform(12, 15), r.uniform(0, 6.28))
        dot(c, x, y, (l, a)[i % 2])
    return c.image()


# стебли: (наклон, длина, изгиб, цветок); цветок: 0 — нет, 1 — розовый, 2 — жёлтый, 3 — почка
SPROUTS = (((-0.62, 9, -0.5, 0), (-0.2, 12, -0.25, 0), (0.16, 8, 0.5, 0), (0.5, 11, 0.45, 0)),
           ((-0.5, 7, -0.5, 0), (0.08, 12, 0.22, 1), (0.6, 7, 0.5, 0)),
           ((-0.75, 7, -0.6, 0), (-0.3, 10, 0.5, 0), (0.05, 6, 0.3, 0), (0.42, 13, -0.35, 0), (0.85, 7, 0.4, 0)),
           ((-0.4, 9, -0.35, 2), (0.0, 6, 0.5, 0), (0.36, 12, 0.2, 2), (0.8, 6, 0.4, 0)),
           ((-0.3, 7, -0.7, 3), (0.24, 10, 0.55, 3)),
           ((-0.55, 11, 0.35, 0), (-0.1, 8, -0.4, 0), (0.3, 12, 0.5, 1), (0.66, 8, 0.3, 0)))


def sprout(i):
    c = Canvas(16, 16)
    e, l, a, d, k = EL["life"]
    for j, (lean, ln, bend, fl) in enumerate(SPROUTS[i]):
        pts = []
        x, y, q = 8.0 + (j - 1.5) * 0.7, 15.6, lean * 0.45
        for step in range(ln + 1):
            pts.append((x, y))
            q += (lean * 0.9 + bend * 0.5) / ln
            x += math.sin(q)
            y -= math.cos(q)
        for step, (p, w) in enumerate(zip(pts, pts[1:])):
            h = step / ln
            c.line([p, w], 1.0, d if h < 0.4 else a if h < 0.8 else l)
        x, y = pts[-1]
        if fl in (1, 2):
            main, edge, core = (PETAL[1], PETAL[2], 0xFFE070) if fl == 1 else (0xFFE070, 0xF8B830, 0xFFFFE4)
            c.disc(x + 0.3, y + 0.4, 2.1, edge)
            c.disc(x - 0.2, y - 0.2, 1.6, main)
            dot(c, x, y, core)
        elif fl == 3:
            leaf(c, x, y, q - 1.57, 2.6, 1.7, l, None)
            leaf(c, x - 1.2, y + 1.4, q - 2.4, 2.2, 1.2, a, None)
    return c.image()


def blade(f):
    """Серп ветра: верхняя кромка острая и светлая, к середине полосы рвутся в пряди; кадр 1 — рассыпается."""
    a = np.zeros((16, 64, 4), np.uint8)
    e, l, m, d, k = EL["wind"]
    n = tile_noise(410 + f, 64, 16, 6, 7)
    for x in range(64):
        t = abs((x + 0.5) / 32 - 1)
        top = 1.0 + 2.5 * t ** 2
        w = 13.0 * max(0.0, 1 - t ** 2.4) ** 0.8
        for y in range(16):
            q = (y - top) / max(w, 0.01)
            if q < 0 or q > 1:
                continue
            slit = (x * 0.8 + y * 2.6 + 4 * math.sin(x * 0.21)) % (17 if f == 0 else 11)
            if q > 0.6 and n[y, x] < 0.3 or q > 0.25 and slit < (1.6 if f == 0 else 5.0) * q:
                continue
            col, al = (e, 255) if (y - top) < 1.6 else (l, 245) if q < 0.34 else (m, 215) if q < 0.66 else (d, 165)
            a[y, x] = ((col >> 16) & 255, (col >> 8) & 255, col & 255, al)
    return Image.fromarray(a, "RGBA")


def veil():
    """Плёнка Оберега: мягкие перетекающие разводы, без сетки; бесшовна по x."""
    a = np.zeros((32, 32, 4), np.uint8)
    n = tile_noise(301, 32, 32, 8, 5) * 0.6 + tile_noise(302, 32, 32, 5, 3) * 0.4
    for lo, col, al in ((0.0, 0x7CDCF6, 90), (0.46, 0xA8ECFF, 140), (0.58, 0xD8FAFF, 200), (0.7, 0xFFFFFF, 255)):
        a[n > lo] = ((col >> 16) & 255, (col >> 8) & 255, col & 255, al)
    return Image.fromarray(a, "RGBA")


def crest(x, f):
    """Высота гребня вала над верхним краем рисунка: пологие валы, бесшовны на 96 точек."""
    k = 2 * math.pi / 96
    return 5.6 - 2.3 * np.sin(x * k * 2 + 1.1 - f * 0.9) - 1.5 * np.sin(x * k * 3 + 0.4 + f * 0.8) - 0.5 * np.sin(x * k * 7 + f * 1.6)


def surge(f):
    """Вал студня: светлый гребень валиками, в толще — наклонные струи и пузыри, к полу темнее."""
    c = Canvas(96, 32)
    e, l, a, d, k = PAL["jelly"]
    top = crest(c.x, f)
    deep = (c.y - top) / (32 - top)
    n = tile_noise(411, 96, 32, 12, 9) * 0.6 + tile_noise(412, 96, 32, 6, 5) * 0.4
    body = c.y > top
    c.put(body, d, 225)
    c.put(body & (deep + (n - 0.5) * 0.5 < 0.72), a, 215)
    c.put(body & (deep + (n - 0.5) * 0.6 < 0.3), l, 225)
    c.put(body & (c.y - top < 2.6), e, 245)
    c.put(body & (deep > 0.86 + (n - 0.5) * 0.3), k, 235)
    flow = np.sin((c.x + c.y * 0.9 + 14 * f) * 2 * math.pi / 32 + (n - 0.5) * 5)                # струи вдоль вала
    c.put(body & (flow > 0.86) & (deep > 0.3) & (deep < 0.85), l, 220)
    r = np.random.default_rng(413)
    for i in range(9):
        x, y, z = (i * 10.7 + r.uniform(0, 5) + f * 3) % 96, r.uniform(13, 27), r.uniform(1.2, 2.7)
        for ox in (-96, 0, 96):
            q = np.hypot(c.x - x - ox, c.y - y)
            c.put(body & (q < z), a, 190)
            c.put(body & (q < z) & (c.x - x - ox < 0) & (c.y - y < 0), e, 245)                  # блик пузыря
    return c.image()


def surge_wash():
    """Мокрый след за валом: у вала сплошной студень, дальше рвётся на лужицы и сходит на нет."""
    c = Canvas(96, 32)
    e, l, a, d, k = PAL["jelly"]
    n = tile_noise(421, 96, 32, 12, 8) * 0.6 + tile_noise(422, 96, 32, 6, 4) * 0.4
    far = c.y / 32
    film = n - far * 0.95
    c.put(film > -0.28, k, 120)
    c.put(film > -0.18, d, 150)
    c.put(film > 0.12, a, 170)
    c.put(film > 0.42, l, 200)
    c.put((film > -0.28) & (film < -0.23), a, 150)                                              # светлая кромка лужиц
    return c.image()


# ---------- запись ----------

def cord():
    """Витой золотой шнур: две пряди обвивают друг друга, рисунок бесшовен вдоль ленты (64×16)."""
    c = Canvas(64, 16)
    e, l, a, d, k = EL["gold"]
    w = c.x * 2 * math.pi / 32
    a1, a2 = 8 + 3.1 * np.sin(w), 8 - 3.1 * np.sin(w)
    front = np.cos(w) > 0                                             # какая прядь сейчас сверху
    for back in (True, False):
        for y0, top in ((a1, front), (a2, ~front)):
            m = (top != back)
            off = np.abs(c.y - y0)
            c.put(m & (off < 3.7), k, 235)
            c.put(m & (off < 3.0), d, 255)
            c.put(m & (off < 2.3), a, 255)
            c.put(m & (c.y - y0 < 0.4) & (c.y - y0 > -1.7), l, 255)
            c.put(m & (c.y - y0 < -0.4) & (c.y - y0 > -1.4) & ((c.x + 2 * y0) % 8 < 4), e, 255)
    return c.image()


def everything():
    for st in ELEMENTS:
        for f in range(7):
            yield f"pop_{st}_{f}", lambda st=st, f=f: pop(st, f)
        for f in range(2):
            yield f"flow_{st}_{f}", lambda st=st, f=f: flow(st, f)
        for i in range(3):
            yield f"bit_{st}_{i}", lambda st=st, i=i: bit(st, i)
    for name, n in MARKS.items():
        for f in range(n):
            yield f"mark_{name}_{f}", lambda name=name, f=f: mark(name, f).image()
    for st in ("frost", "void", "ether"):
        yield f"facet_{st}", lambda st=st: facet(st)
    for n, fn, count in (("tear", tear, 6), ("fold", fold, 7), ("orb", orb, 4), ("ball", ball, 4), ("sprout", sprout, 6), ("blade", blade, 2)):
        for f in range(count):
            yield f"{n}_{f}", lambda fn=fn, f=f: fn(f)
    yield "veil", veil
    yield "cord", cord
    for f in range(2):
        yield f"surge_{f}", lambda f=f: surge(f)
    yield "surge_wash", surge_wash


def write():
    """Записать всё; вернуть имена текстур для GenArt (OWNED)."""
    OUT.mkdir(parents=True, exist_ok=True)
    out = []
    for name, make in everything():
        p = OUT / f"{name}.png"
        make().save(p)
        out.append(p.relative_to(OUT.parent.parent).with_suffix("").as_posix())
    return out


def sheet(path, only):
    items = [(n, m()) for n, m in everything() if not only or any(n.startswith(o) for o in only)]
    cell, cols = 148, 14
    rows = (len(items) + cols - 1) // cols
    im = Image.new("RGB", (cell * cols, cell * rows), (52, 56, 62))
    from PIL import ImageDraw
    dr = ImageDraw.Draw(im)
    for i, (n, s) in enumerate(items):
        x, y = i % cols * cell, i // cols * cell
        if (i // cols + i % cols) % 2:
            dr.rectangle([x, y, x + cell - 1, y + cell - 1], fill=(104, 112, 118))
        k = max(1, min(132 // s.width, 132 // s.height))
        b = s.resize((s.width * k, s.height * k), 0)
        im.paste(b, (x + (cell - b.width) // 2, y + 13 + (cell - 13 - b.height) // 2), b)
        dr.text((x + 2, y + 1), n, fill=(255, 255, 160))
    im.save(path)
    print(im.size, len(items))


if __name__ == "__main__":
    if len(sys.argv) > 2 and sys.argv[1] == "--sheet":
        sheet(sys.argv[2], sys.argv[3:])
    else:
        print(len(write()), "sprites")
