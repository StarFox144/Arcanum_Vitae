"""Рисунки ударов оружием (п. 4.130): след клинка, росчерк укола, вспышка попадания и осколки — свои у каждого стиля.

Кладёт в textures/particle/strike/ цветные пиксельные спрайты (цвет в самом спрайте, игра его не перекрашивает):
  slash_<стиль>_<0..2>  64×16 — серп: u вдоль следа (хвост → голова), v поперёк (0 — внешняя кромка); 1 и 2 — распад;
  pierce_<стиль>_<0..1> 64×16 — росчерк укола, симметричный поперёк;
  burst_<стиль>_<0..5>  32×32 — вспышка попадания по кадрам;
  chip_<стиль>_<0..2>    8×8 — осколки, что летят со следа и из-под удара.
Стили — как в arcanum.core.WeaponStyle. Просмотр: python tools/GenStrikeFx.py --sheet out.png [стиль …]
"""
import math
import pathlib
import sys

import numpy as np
from PIL import Image

OUT = pathlib.Path("src/main/resources/assets/arcanum/textures/particle/strike")

# кромка, светлый, основной, глубокий, тёмный
PAL = {
    "ether": (0xFFFFFF, 0xC8F8FF, 0x7CDCF6, 0x3C98D8, 0x24589C),
    "void": (0xF8E4FF, 0xD69CFF, 0x9A50E0, 0x4C1E8C, 0x180828),
    "moon": (0xFFFFFF, 0xF0F4FF, 0xC4D0F0, 0x8C98CC, 0x545C94),
    "mint": (0xF4FFF4, 0xB8FFDC, 0x68E8B0, 0x2CA880, 0x186050),
    "storm": (0xFFFFFF, 0xE4F2FF, 0xA4CCFF, 0x5C84E0, 0x34449C),
    "glass": (0xFFECFF, 0xF4A8F0, 0xC85CC8, 0x7C2C8C, 0x3C1450),
    "ember": (0xFFFCDC, 0xFFDC6C, 0xFF9430, 0xDC4818, 0x741C10),
    "prism": (0xFFFFFF, 0xFFE8F8, 0xB8E8FF, 0x90B0FF, 0x7070C0),
    "gate": (0xF0DCFF, 0xC090FF, 0x8450D8, 0x6C6478, 0x3C3648),
    "jelly": (0xFFF0FA, 0xFFB8E0, 0xFF78C0, 0xD84898, 0x902468),
    "bell": (0xFFFFF0, 0xFFF0B8, 0xF0CC68, 0xC09038, 0x7C5420),
    "thread": (0xFFFFE8, 0xFFF0A0, 0xF8D048, 0xD09820, 0x885C10),
    "honey": (0xFFF8D0, 0xFFDC70, 0xF8A824, 0xC87010, 0x7C3C08),
    "amber": (0xFFF4D0, 0xFFD070, 0xF09C28, 0xB86414, 0x703808),
}
RAINBOW = (0xFF9CB0, 0xFFD890, 0xC0F8A0, 0x90ECFF, 0xB0A8FF, 0xF0A0FF)
STYLES = list(PAL)


def rgb(c):
    return (c >> 16) & 255, (c >> 8) & 255, c & 255


def noise(seed, w, h, sx, sy):
    """Гладкий шум 0…1 на сетке w×h с ячейкой sx×sy пикселей."""
    r = np.random.RandomState(seed)
    gx, gy = int(w / sx) + 3, int(h / sy) + 3
    g = r.rand(gy, gx)
    x, y = np.meshgrid(np.arange(w) / sx, np.arange(h) / sy)
    x0, y0 = x.astype(int), y.astype(int)
    fx, fy = x - x0, y - y0
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a = g[y0, x0] * (1 - fx) + g[y0, x0 + 1] * fx
    b = g[y0 + 1, x0] * (1 - fx) + g[y0 + 1, x0 + 1] * fx
    return a * (1 - fy) + b * fy


class Canvas:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.a = np.zeros((h, w, 4), np.uint8)
        self.x, self.y = np.meshgrid(np.arange(w) + 0.5, np.arange(h) + 0.5)

    def put(self, mask, color, alpha=255):
        if np.isscalar(alpha):
            alpha = np.full(mask.shape, alpha)
        self.a[mask] = np.dstack([np.full(mask.shape, v) for v in rgb(color)] + [np.clip(alpha, 0, 255)]).astype(np.uint8)[mask]

    def cut(self, mask):
        self.a[mask] = 0

    def line(self, pts, w, color, alpha=255):
        """Ломаная толщиной w пикселей."""
        for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
            dx, dy = x1 - x0, y1 - y0
            L = max(1e-6, dx * dx + dy * dy)
            t = np.clip(((self.x - x0) * dx + (self.y - y0) * dy) / L, 0, 1)
            d = np.hypot(self.x - x0 - t * dx, self.y - y0 - t * dy)
            self.put(d <= w / 2, color, alpha)

    def poly(self, pts, color, alpha=255):
        inside = np.zeros((self.h, self.w), bool)
        n = len(pts)
        for i in range(n):
            (x0, y0), (x1, y1) = pts[i], pts[(i + 1) % n]
            c = (y0 > self.y) != (y1 > self.y)
            inside ^= c & (self.x < (x1 - x0) * (self.y - y0) / (y1 - y0 + 1e-9) + x0)
        self.put(inside, color, alpha)

    def disc(self, x, y, r, color, alpha=255):
        self.put(np.hypot(self.x - x, self.y - y) <= r, color, alpha)

    def image(self):
        return Image.fromarray(self.a, "RGBA")


# ---------- след клинка ----------

def crescent(c, thick=1.0, peak=0.66):
    """Тело серпа: u, s (0 — внешняя кромка, 1 — внутренняя), маска; к хвосту и к самой голове сходит на нет."""
    u, v = c.x / c.w, c.y / c.h
    p = math.log(0.5) / math.log(peak)
    t = np.sin(np.pi * u ** p) ** 0.75 * thick
    v0 = 0.05 + 0.10 * (1 - np.sin(np.pi * u ** p))
    s = (v - v0) / np.maximum(t * 0.86, 1e-3)
    return u, s, (s >= 0) & (s <= 1) & (t * c.h * 0.86 > 0.7)


def shade(c, st, u, s, m, cuts=(0.14, 0.34, 0.62), al=(255, 245, 225, 175)):
    """Обычная раскраска поперёк: кромка, светлый, основной, глубокий; ширина белой кромки — к голове."""
    e, l, a, d, k = PAL[st]
    c.put(m, d, al[3])
    c.put(m & (s < cuts[2]), a, al[2])
    c.put(m & (s < cuts[1]), l, al[1])
    c.put(m & (s < cuts[0] * (0.5 + u)), e, al[0])


def frayed(c, st, u, s, m, seed, amount=0.65):
    """Внутренний край рвётся на продольные пряди."""
    n = noise(seed, c.w, c.h, 14, 1.6)
    c.cut(m & (s > 1 - amount * n - 0.1 * (1 - u)))


def slash(st, f):
    c = Canvas(64, 16)
    e, l, a, d, k = PAL[st]
    seed = 100 + STYLES.index(st) * 7
    u, s, m = crescent(c, {"moon": 0.72, "thread": 0.95, "storm": 0.9, "mint": 0.8}.get(st, 1.0))
    if st == "ether":
        shade(c, st, u, s, m)
        g = (c.x * 0.9 - c.y * 1.6) % 13  # грани кристалла — косые светлые плоскости
        c.put(m & (s > 0.3) & (g < 3.2), l, 215)
        teeth = 1 - np.abs(((c.x + 3) % 9) / 9 - 0.35) * 1.1  # внутренний край — кристаллы остриями внутрь
        c.cut(m & (s > 0.42 + 0.56 * teeth))
    elif st == "void":
        c.put(m, k, 235)
        n = noise(seed, 64, 16, 7, 3)
        c.put(m & (n > 0.52), d, 235)
        c.put(m & (n > 0.72), a, 230)
        rip = noise(seed + 1, 64, 16, 5, 9)
        edge = 0.55 + 0.45 * rip
        c.cut(m & (s > edge))
        c.put(m & (s > edge - 0.16) & (s <= edge), a, 240)
        c.put(m & (s < 0.26), l, 250)
        c.put(m & (s < 0.12), e, 255)
        c.cut(m & (n < 0.2) & (u < 0.75) & (s > 0.2))  # прорехи
    elif st == "moon":
        shade(c, st, u, s, m, (0.24, 0.5, 0.8), (255, 235, 185, 120))
        r = np.random.RandomState(seed)
        for _ in range(9):  # звёздная пыль под серпом
            x, y = r.randint(14, 60), r.randint(8, 15)
            c.put((np.abs(c.x - x - 0.5) < 0.6) & (np.abs(c.y - y - 0.5) < 0.6), e if r.rand() < 0.5 else l, 255)
    elif st == "mint":
        shade(c, st, u, s, m, (0.18, 0.42, 0.7))
        band = (s > 0.44) & (s < 0.58 + 0.1 * np.sin(c.x * 0.5))  # просвет между двумя росчерками
        c.cut(m & band & (u < 0.86))
        for x in (16, 27, 37, 46):  # листики срываются с внутреннего края
            y = 11 + (x % 3)
            c.poly([(x - 4, y), (x, y - 2.4), (x + 4, y + 0.6), (x, y + 2)], a)
            c.line([(x - 3, y), (x + 3, y + 0.4)], 1, l)
    elif st == "storm":
        shade(c, st, u, s, m, (0.2, 0.4, 0.6), (255, 215, 130, 70))
        r = np.random.RandomState(seed + f * 3)
        for base, w, col in ((0.62, 2.0, l), (0.62, 1.0, e), (0.86, 1.0, a)):  # молния вьётся под кромкой
            rr = np.random.RandomState(seed + f * 3 + int(base * 100))
            pts, x = [], 6
            while x < 63:
                t = math.sin(math.pi * (x / 64) ** 1.67) ** 0.75 if x < 64 else 0
                pts.append((x, 1.4 + 13 * t * base + rr.uniform(-2.2, 2.2) * t))
                x += rr.randint(3, 7)
            c.line(pts, w, col)
    elif st == "glass":
        r = np.random.RandomState(seed)
        xs, x = [2], 2
        while x < 64:
            x += r.randint(5, 10)
            xs.append(x)
        pts = [(X, -1 if i % 2 else 16 + r.uniform(-3, 0)) for i, X in enumerate(xs)]
        body = m.copy()
        tri = Canvas(64, 16)
        for i in range(len(pts) - 2):  # осколки встык, каждый со своим тоном, часть уже выпала
            if i % 5 == 3 and pts[i + 1][0] < 46:
                continue
            tri.poly(pts[i:i + 3], (a, l, d, a, l, d, k)[i % 7], (235, 220, 230)[i % 3])
        for q in range(len(pts) - 1):
            tri.line(pts[q:q + 2], 1.1, e if q % 2 else l, 245)
        c.a[body] = tri.a[body]
        c.put(m & (s < 0.17), e, 255)
    elif st == "ember":
        n = noise(seed + f, 64, 16, 5.5, 5)
        heat = 1.05 - s * 0.95 + (n - 0.5) * 0.9
        tongue = 0.5 + 0.5 * noise(seed + 9 + f, 64, 16, 6, 40)
        m &= s < tongue
        c.put(m, k, 200)
        for th, col in ((0.3, d), (0.52, a), (0.74, l), (0.98, e)):
            c.put(m & (heat > th), col, 245)
    elif st == "gate":
        shade(c, st, u, s, m, (0.16, 0.36, 0.5), (255, 245, 225, 0))
        c.cut(m & (s > 0.5))
        r = np.random.RandomState(seed)
        for i, x in enumerate((11, 19, 30, 38, 49, 56)):  # осколки свода плывут за следом
            y, q = 10.6 + (-1.8, 1.6, 0.2, 2.6, -1, 1.4)[i], (1.5, 2.9, 2.1, 3.3, 2.4, 1.7)[i]
            pts = [(x + math.cos(t) * q * r.uniform(0.8, 1.2), y + math.sin(t) * q * 0.85) for t in np.linspace(0, 5.4, 6)]
            c.poly(pts, d)
            c.poly([(X, Y - 0.9) for X, Y in pts[3:]] + [(x + 1, y - 0.5)], 0x9A92A8)
    elif st == "jelly":
        lobes = 0.62 + 0.38 * np.abs(np.sin(c.x * 0.27 + 0.6))
        m &= s < lobes
        shade(c, st, u, s, m, (0.0, 0.3, 0.7), (255, 235, 220, 215))
        c.put(m & (s > lobes - 0.16), k, 215)
        c.put(m & (s > 0.14) & (s < 0.3) & ((c.x // 1) % 17 > 4), e, 255)
        for x, y, q in ((12, 13.6, 1.1), (24, 14.2, 1.3), (35, 14.4, 1.0)):
            c.disc(x, y, q, a, 235)
    elif st == "bell":
        for lo, hi, col, al in ((0, 0.18, e, 255), (0.18, 0.32, l, 235), (0.46, 0.6, a, 210), (0.78, 0.9, d, 170)):  # звук: дуги, всё слабее
            wob = 0.05 * np.sin(c.x * 0.42)
            c.put(m & (s >= lo + wob) & (s < hi + wob) & (u > lo * 0.55), col, al)
    elif st == "thread":
        c.put(m & (s < 0.12), e, 255)
        for base, amp, fr, ph, w, col in ((0.3, 0.1, 0.5, 0, 2.4, a), (0.3, 0.1, 0.5, 2.6, 1.0, l), (0.66, 0.22, 0.17, 1.0, 1.3, d), (0.72, 0.16, 0.23, 4.0, 1.0, l)):
            pts = []  # тугой шнур под кромкой, ниже — две вольные нити
            for x in range(3, 63):
                t = math.sin(math.pi * (x / 64) ** 1.67) ** 0.75
                pts.append((x, 1.6 + 12.4 * t * (base + amp * math.sin(x * fr + ph))))
            c.line(pts, w, col)
    elif st in ("honey", "amber"):
        drip = 0.55 + 0.45 * noise(seed, 64, 16, 5, 40)
        m &= s < drip
        shade(c, st, u, s, m, (0.1, 0.32, 0.72), (255, 240, 230, 220))
        if st == "honey":
            for x, y, q in ((15, 12.4, 1.2), (28, 14.2, 1.5), (43, 14.6, 1.1), (52, 12.6, 1.6)):  # капли срываются с края
                c.disc(x, y, q, a, 240)
                c.put((np.abs(c.x - x + 0.6) < 0.6) & (np.abs(c.y - y + 0.6) < 0.6), e)
            c.put(m & (s > 0.5) & (noise(seed + 5, 64, 16, 8, 3) > 0.62), l, 235)
        else:
            c.put(m & (s > 0.4) & (((c.x - c.y * 1.4) % 11) < 2.6), l, 230)
    if f:  # распад: рвётся на пряди, дольше всех живёт кромка
        n = noise(seed + 40, 64, 16, 9, 2.2)
        c.cut((n < 0.24 + 0.25 * f - 0.12 * (s < 0.2)) | (u < 0.16 * f) | (s > 1.02 - 0.28 * f))
    return c.image()


def pierce(st, f):
    """Росчерк укола: тонкое веретено с узором стиля; остриё справа."""
    c = Canvas(64, 16)
    e, l, a, d, k = PAL[st]
    u, v = c.x / 64, np.abs(c.y - 8) / 8
    t = np.sin(np.pi * u ** 1.9) ** 0.8 * {"gate": 0.62, "jelly": 0.6, "thread": 0.3, "storm": 0.34}.get(st, 0.5)
    m = v < t
    s = v / np.maximum(t, 1e-3)
    c.put(m, d, 170)
    c.put(m & (s < 0.72), a, 220)
    c.put(m & (s < 0.45), l, 245)
    c.put(m & (s < 0.24), e, 255)
    seed = 300 + STYLES.index(st) * 5 + f
    r = np.random.RandomState(seed)
    if st == "storm":
        for sg in (-1, 1):
            pts, x = [], 5
            while x < 62:
                pts.append((x, 8 + sg * r.uniform(1.5, 6.4) * math.sin(math.pi * (x / 64) ** 1.6)))
                x += r.randint(4, 8)
            c.line(pts, 1, l if sg > 0 else a)
    elif st == "thread":
        for am, fr, ph, col in ((4.6, 0.19, 0.4, d), (3.2, 0.13, 2.4, l)):  # две вольные нити вьются вокруг иглы
            c.line([(x, 8 + am * math.sin(math.pi * (x / 64) ** 1.6) * math.sin(x * fr + ph + f)) for x in range(3, 62)], 1.3, col)
    elif st == "mint":
        for x in (18, 29, 39, 48):
            sg = 1 if x % 2 else -1
            c.poly([(x - 5, 8 + sg * 6.4), (x - 1, 8 + sg * 2.6), (x + 4, 8 + sg * 3), (x, 8 + sg * 5.8)], a)
    elif st in ("void", "glass", "ether"):
        saw = (c.x + 2 * f) % 10 / 10
        c.cut(m & (s > 0.35 + 0.65 * saw))
        if st == "void":
            c.put(m & (s < 0.2), k, 255)
            c.put(m & (s >= 0.2) & (s < 0.42), e, 255)
    elif st == "gate":
        for x in (15, 26, 37, 47):
            y = 8 + (1 if x % 2 else -1) * r.uniform(3.6, 5)
            c.poly([(x + math.cos(q) * r.uniform(1.6, 2.6), y + math.sin(q) * 1.9) for q in np.linspace(0, 5.3, 6)], d)
    elif st == "jelly":
        for x in (12, 25, 40):
            c.disc(x, 8 + r.uniform(-5, 5), 1.4, a)
    if f:
        n = noise(seed + 40, 64, 16, 10, 2)
        c.cut((n < 0.42) & (s > 0.16) | (u < 0.25))
    return c.image()


# ---------- вспышка попадания ----------

def pol(r, a, cx=16, cy=16):
    return cx + math.cos(a) * r, cy + math.sin(a) * r


def fan(seed, n, spread=0.35):
    """n направлений вокруг, неровно — чтобы не складывались ни в крест, ни в правильную звезду."""
    r = np.random.RandomState(seed)
    a0 = r.uniform(0, 6.28)
    return [a0 + (i + r.uniform(-spread, spread)) * 2 * math.pi / n for i in range(n)], r


def shard(c, a, r0, r1, w, cols, al=255):
    """Осколок-ромб вдоль луча a от r0 до r1: светлая и тёмная грань."""
    x0, y0 = pol(r0, a)
    x1, y1 = pol(r1, a)
    mx, my = pol(r0 + (r1 - r0) * 0.38, a)
    nx, ny = -math.sin(a) * w, math.cos(a) * w
    c.poly([(x0, y0), (mx + nx, my + ny), (x1, y1)], cols[0], al)
    c.poly([(x0, y0), (mx - nx, my - ny), (x1, y1)], cols[1], al)


def burst(st, f):
    c = Canvas(32, 32)
    e, l, a, d, k = PAL[st]
    t = (f + 0.6) / 6
    ease = 1 - (1 - t) ** 2.4
    R = np.hypot(c.x - 16, c.y - 16)
    A = np.arctan2(c.y - 16, c.x - 16)
    seed = 500 + STYLES.index(st) * 11
    flash = 5.2 * (1 - t) ** 1.3 if f < 3 else 0  # в конце точка посередине не остаётся
    if st in ("ether", "prism"):
        ang, r = fan(seed, 9 if st == "ether" else 11)
        for i, q in enumerate(ang):
            ln = r.uniform(0.66, 1.0) * 15.5
            r1 = ln * min(1, ease * 1.15)
            r0 = ln * max(0, (t - 0.22) / 0.78) ** 0.9
            w = r.uniform(1.4, 2.3) * (1 - 0.55 * t)
            col = (l, a) if st == "ether" else (RAINBOW[i % 6], RAINBOW[(i + 1) % 6])
            if r1 - r0 > 1:
                shard(c, q, r0, r1, w, col if i % 3 else (e, col[0]))
        c.disc(16, 16, flash, l)
        c.disc(16, 16, flash * 0.66, e)
    elif st == "void":
        # вихрь: рукава втягиваются в чёрную середину, потом выплеск осколков
        sw = 13.5 * (1 - t * 0.75) if f < 4 else 0
        n = noise(seed, 32, 32, 4, 4)
        arm = np.cos(3 * A + R * 0.55 + f * 1.3) + (n - 0.5) * 0.9
        body = (R < sw) & (arm > 0.05 + R / 22)
        c.put(body, d, 235)
        c.put(body & (arm > 0.45 + R / 30), a, 245)
        c.put(body & (arm > 0.85), l, 255)
        c.put((R < 4.4 * (1 - t) + 1) & (f < 4), k, 250)
        if f >= 2:
            ang, r = fan(seed + 1, 8)
            for i, q in enumerate(ang):
                rr, tw = r.uniform(6, 13.5) * min(1, (t - 0.2) * 1.7), r.uniform(0, 6) + t * 2
                x, y = pol(rr, q + 0.3)
                sz = r.uniform(1.6, 3.2) * (1.25 - t * 0.8)
                bit = [(x + math.cos(tw + w) * sz * h, y + math.sin(tw + w) * sz * h) for w, h in ((0, 1.3), (1.9, 0.7), (3.3, 0.9), (4.8, 0.6))]
                c.poly(bit, (k, d, k, a)[i % 4])
                c.line(bit[:2], 1, l)
    elif st == "moon":
        # полумесяц раскрывается и поворачивается, внутри рассыпана звёздная пыль
        q0 = -2.3 + 1.7 * ease
        rr = 6 + 8 * ease
        off = rr * 0.42
        cx, cy = pol(off, q0 + math.pi)
        m = (R < rr) & (np.hypot(c.x - cx, c.y - cy) > rr * (0.94 + 0.2 * t))
        c.put(m, a, 235)
        c.put(m & (R > rr * 0.68), l, 250)
        c.put(m & (R > rr * 0.86), e)
        r = np.random.RandomState(seed)
        for i in range(12):
            x, y = pol(r.uniform(3, 14) * (0.4 + 0.6 * ease), q0 + math.pi + r.uniform(-1.4, 1.4))
            if r.rand() > t * 0.7:
                c.put((np.abs(c.x - x) < 0.8) & (np.abs(c.y - y) < 0.8), e if i % 2 else l)
        if f < 2:
            c.disc(16, 16, flash * 0.8, e)
    elif st == "mint":
        ang, r = fan(seed, 7, 0.25)
        for i, q in enumerate(ang):  # листья расходятся по спирали
            q += t * 1.1
            rr = 3 + 10.5 * ease * r.uniform(0.75, 1.05)
            x, y = pol(rr, q)
            ln, w = 4.6 * (1.1 - 0.5 * t), 1.9 * (1.1 - 0.5 * t)
            dx, dy = math.cos(q + 0.9), math.sin(q + 0.9)
            c.poly([(x - dx * ln, y - dy * ln), (x - dy * w, y + dx * w), (x + dx * ln, y + dy * ln), (x + dy * w, y - dx * w)], (a, d, l)[i % 3])
            c.line([(x - dx * ln * 0.7, y - dy * ln * 0.7), (x + dx * ln * 0.7, y + dy * ln * 0.7)], 1, l if i % 3 != 2 else e)
        c.disc(16, 16, flash * 0.9, l)
        c.disc(16, 16, flash * 0.55, e)
    elif st == "storm":
        ang, r = fan(seed + f * 5, 7)
        for i, q in enumerate(ang):
            r0, r1 = 13 * max(0, t - 0.3), (8 + 7.5 * ease) * r.uniform(0.75, 1)
            pts, n = [], 5
            for j in range(n + 1):
                rr = r0 + (r1 - r0) * j / n
                pts.append(pol(rr, q + (r.uniform(-1.7, 1.7) / max(4, rr) if j else 0)))
            c.line(pts, 2.2 * (1.1 - t), a)
            c.line(pts, 1, e if f < 4 else l)
            if f < 4:
                x, y = pts[3]
                c.line([(x, y), (x + math.cos(q + 0.9) * 3.5, y + math.sin(q + 0.9) * 3.5)], 1, l)
        c.disc(16, 16, flash, l)
        c.disc(16, 16, flash * 0.65, e)
    elif st == "glass":
        ang, r = fan(seed, 12)
        for i, q in enumerate(ang):
            rr = r.uniform(4, 12.5) * (0.35 + 0.75 * ease)
            x, y = pol(rr, q)
            sz, tw = r.uniform(2.4, 4.4) * (1.15 - 0.75 * t), r.uniform(0, 6) + t * 2.5
            tri = [(x + math.cos(tw + w) * sz * h, y + math.sin(tw + w) * sz * h) for w, h in ((0, 1.25), (2.2, 0.8), (3.9, 0.95))]
            c.poly(tri, (a, l, d)[i % 3], 240)
            c.line([tri[0], tri[1]], 1, e if i % 2 else l)
        c.disc(16, 16, flash * 0.7, e)
    elif st == "ember":
        n = noise(seed, 32, 32, 5, 5) * 0.65 + noise(seed + 1, 32, 32, 2.6, 2.6) * 0.35
        rad = 5 + 10 * ease
        heat = 1.35 - R / rad * 0.95 + (n - 0.5) * 1.5 - t * 0.85
        for th, col, al in ((0.12, k, 215), (0.3, d, 240), (0.5, a, 255), (0.74, l, 255), (1.0, e, 255)):
            c.put((R < 15.6) & (heat > th), col, al)
        c.cut((n < t * 0.95 - 0.32) | (R < rad * (t - 0.45) * 1.1))
    elif st == "gate":
        ang, r = fan(seed, 8, 0.34)
        n = noise(seed, 32, 32, 3.4, 3.4)
        ring = 4 + 9 * ease
        wis = np.abs(R - ring) < 3.2 * (1 - t) + 0.6
        c.put(wis & (n > 0.42 + 0.2 * t), a, 235)
        c.put(wis & (n > 0.62 + 0.15 * t), l, 250)
        for i, q in enumerate(ang):  # камни свода разлетаются из кольца
            rr = ring * r.uniform(0.62, 1.16)
            x, y = pol(rr, q + t * 0.35)
            z = r.uniform(0.75, 1.5)
            w, h, tw = 2.0 * z, 1.5 * z, q + r.uniform(-0.8, 0.8) + t * r.uniform(-2, 2)
            ct, sn = math.cos(tw), math.sin(tw)
            q4 = [(x + ct * X * w - sn * Y * h, y + sn * X * w + ct * Y * h) for X, Y in ((-1, -0.8), (0.9, -1), (1.1, 0.7), (-0.7, 1))]
            c.poly(q4, 0x8A8298)
            c.line([q4[2], q4[3]], 1, k)
            c.line([q4[0], q4[1]], 1, 0xB4ACC4)
        if f < 3:
            c.disc(16, 16, flash * 0.8, l)
            c.disc(16, 16, flash * 0.45, e)
    elif st == "jelly":
        ang, r = fan(seed, 9)
        rad = 3.6 + 7.4 * ease
        lob = sum(np.exp(-((np.angle(np.exp(1j * (A - q)))) ** 2) / r.uniform(0.05, 0.16)) * r.uniform(0.12, 0.62) for q in ang[::2] + ang[1:3])
        edge = rad * (0.74 + np.minimum(lob, 0.75))
        hx, hy = pol(rad * 0.25, ang[0])
        m = (R < edge) & (np.hypot(c.x - hx, c.y - hy) > rad * max(0, t - 0.34) * 1.7)
        c.put(m, a, 235)
        c.put(m & (R > edge - 2.2), d, 235)
        c.put(m & (R > edge - 1.0), k, 235)
        c.put(m & (np.hypot(c.x - 13.2, c.y - 12.2) < rad * 0.42), l, 250)
        c.cut(m & (noise(seed + 3, 32, 32, 5, 5) < t * 0.85 - 0.36))
        if f < 4:
            c.disc(12.2 - t * 3, 11.4 - t * 3, 1.4, e)
        for i, q in enumerate(ang):
            x, y = pol(min(14.6, rad * r.uniform(1.2, 1.7)), q + 0.25)
            c.disc(x, y, r.uniform(0.9, 2.2) * (1.1 - t * 0.6), a if i % 2 else d)
            c.put((np.abs(c.x - x + 0.5) < 0.6) & (np.abs(c.y - y + 0.5) < 0.6), e)
    elif st == "bell":
        rad = 3.5 + 11.5 * ease
        wob = rad + 0.9 * np.sin(A * 7 + f * 1.4) * (0.4 + t)
        w = 2.8 * (1 - t) + 0.7
        gap = noise(seed, 32, 32, 6, 6) > t * 0.62 - 0.06  # волна рвётся, не остаётся ровным кольцом
        m = (np.abs(R - wob) < w) & gap
        c.put(m, d, 215)
        c.put(m & (np.abs(R - wob) < w * 0.72), a, 245)
        c.put(m & (np.abs(R - wob) < w * 0.36), e if f < 3 else l)
        ang, r = fan(seed, 7)
        for i, q in enumerate(ang):  # золотые брызги звона
            if f:
                shard(c, q, rad * r.uniform(1.0, 1.25), rad * 1.25 + 3.2 * (1.2 - t), 1.1, (e, a))
        if f == 0:
            c.disc(16, 16, rad, e)
    elif st == "thread":
        ang, r = fan(seed, 7)
        for i, q in enumerate(ang):  # нити раскручиваются и отлетают кончиками
            r0, r1 = 14 * max(0, t - 0.25) * 0.9, 15 * min(1, ease * 1.1) * r.uniform(0.8, 1)
            pts = []
            for j in range(13):
                w = j / 12
                rr = r0 + (r1 - r0) * w
                pts.append(pol(rr, q + (1.5 - 0.7 * t) * w * w + 0.2 * math.sin(w * 7 + i)))
            c.line(pts, 1.9 if f < 2 else 1.25, (a, l, d)[i % 3])
            c.disc(*pts[-1], 1.1, e)
        c.disc(16, 16, flash * 0.8, l)
        c.disc(16, 16, flash * 0.5, e)
    elif st == "honey":
        r = np.random.RandomState(seed)
        cells = [(0.1, 0.1), (1, 0.1), (0.4, 0.9), (-0.6, 0.8), (-1, -0.1), (0.5, -0.87), (-0.5, -0.95), (1.35, -0.9)]
        gap = 6.6 * (0.9 + 0.6 * ease)
        for i, (X, Y) in enumerate(cells):  # соты лопаются и разлетаются
            life = r.uniform(0.55, 1.05)
            if t > life:
                continue
            q = r.uniform(3.2, 4.5) * (1 - 0.4 * t)
            x, y = 16 + X * gap * r.uniform(0.92, 1.08), 16 + Y * gap * r.uniform(0.92, 1.08)
            hx = [(x + math.cos(w) * q, y + math.sin(w) * q) for w in np.arange(6) * math.pi / 3 + math.pi / 6 + t * r.uniform(-1, 1)]
            c.poly(hx, d)
            c.poly([(x + (U - x) * 0.72, y + (V - y) * 0.72) for U, V in hx], a if i % 2 else l)
            c.put((np.abs(c.x - x + 1) < 0.6) & (np.abs(c.y - y + 1) < 0.6), e)
        c.disc(16, 16, flash * 0.8, e)
    elif st == "amber":
        ang, r = fan(seed, 9)
        for i, q in enumerate(ang):
            rr = r.uniform(5, 13) * (0.3 + 0.8 * ease)
            x, y = pol(rr, q)
            sz = r.uniform(1.8, 3.1) * (1.15 - 0.6 * t)
            pts = [(x + math.cos(w) * sz * r.uniform(0.8, 1.2), y + math.sin(w) * sz * r.uniform(0.8, 1.1)) for w in np.linspace(0, 5.2, 6)]
            c.poly(pts, d)
            c.poly([(x - 0.4 + (U - x) * 0.66, y - 0.4 + (V - y) * 0.66) for U, V in pts], a if i % 2 else l)
            c.put((np.abs(c.x - x + 0.9) < 0.6) & (np.abs(c.y - y + 0.9) < 0.6), e)
        c.disc(16, 16, flash, l)
        c.disc(16, 16, flash * 0.6, e)
    return c.image()


# ---------- осколки ----------

CHIPS = {  # 8×8, цифры — оттенки стиля: 0 кромка … 4 тёмный
    "ether": ("...0....|..01....|..012...|.0112...|.0122...|..122...|..12....|...2....", ".....0..|....01..|...012..|..0122..|..122...|.122....|.12.....|........",
              "........|...00...|..0112..|..1122..|...122..|...2....|........|........"),
    "void": ("...1....|..142...|..1442..|.14442..|..1442..|..142...|...2....|........", "........|.11.....|.1421...|..14421.|...1442.|....12..|........|........",
             "........|...1....|..142...|..1442..|...12...|........|........|........"),
    "moon": ("...00...|..01....|.01.....|.01.....|.012....|..0122..|...00...|........", "........|...0....|..011...|.01112..|..112...|...2....|........|........",
             "........|........|...00...|..0110..|..0112..|...12...|........|........"),
    "mint": ("......1.|....111.|...1102.|..11022.|..1022..|.1022...|.222....|3.......", "........|..11....|.11021..|.110221.|..1222..|...22...|.....3..|........",
             "........|...11...|..1021..|..1022..|...22...|...3....|........|........"),
    "storm": ("....0...|...01...|..01....|.00000..|....01..|...01...|..01....|..1.....", "........|.....0..|....01..|..0001..|...01...|..01....|........|........",
              "........|...0....|..012...|..012...|..122...|...2....|........|........"),
    "glass": ("0.......|0100....|01210...|012220..|0122220.|.1222...|..11....|........", "...0....|...010..|..01210.|..01222.|.012220.|.0111...|........|........",
              "........|..00....|..0110..|.012220.|.0112...|........|........|........"),
    "ember": ("...1....|...11...|..121...|..1012..|.120021.|.120021.|..1221..|...33...", "........|....1...|...12...|..1021..|..1021..|...22...|........|........",
              "........|........|...22...|..2112..|..2132..|...33...|........|........"),
    "prism": ("...0....|..012...|..0122..|.01122..|.01223..|..123...|...3....|........", "........|..00....|.01120..|..11223.|...123..|........|........|........",
              "........|...0....|..012...|..123...|...3....|........|........|........"),
    "gate": ("........|..333...|.33333..|.333334.|.333344.|..3444..|........|........", "........|...33...|..3333..|..3334..|..3444..|...44...|........|........",
             "...1....|..11....|..102...|.1002...|.1022...|..122...|...2....|........"),
    "jelly": ("...1....|...11...|..1021..|..1022..|.110223.|.112223.|..2233..|...33...", "........|...11...|..1022..|.110223.|.122223.|..2233..|........|........",
              "........|........|...11...|..1023..|..1223..|...33...|........|........"),
    "bell": ("..00....|...01...|....01..|....012.|....012.|....01..|...01...|..11....", "........|...00...|..0112..|..0122..|...122..|....3...|........|........",
             "........|...0....|..01....|..012...|...12...|........|........|........"),
    "thread": ("........|.00.....|...1....|...01...|.....1..|.....02.|........|........", "........|......0.|.....01.|....1...|...01...|..1.....|.22.....|........",
               "........|......0.|.....0..|....01..|...01...|..11....|.12.....|........"),
    "honey": ("...33...|.332233.|.321123.|.321123.|.322223.|.332233.|...33...|........", "...1....|...11...|..1022..|..1022..|.112223.|..2233..|...33...|........",
              "........|...33...|..3123..|..3223..|...33...|........|........|........"),
    "amber": ("........|...11...|..10122.|.110223.|.122233.|..2333..|........|........", "........|..11....|.1012...|.11223..|..2233..|...33...|........|........",
              "........|........|...11...|..1022..|..2233..|...3....|........|........"),
}


def chip(st, f):
    im = Image.new("RGBA", (8, 8))
    pal = list(PAL[st])
    if st == "gate":
        pal[3], pal[4] = 0x9A92A8, 0x5C5468
    if st == "prism":
        pal[1], pal[2], pal[3] = RAINBOW[f * 2], RAINBOW[f * 2 + 1], RAINBOW[(f * 2 + 3) % 6]
    for y, row in enumerate(CHIPS[st][f].split("|")):
        for x, ch in enumerate(row):
            if ch != ".":
                im.putpixel((x, y), rgb(pal[int(ch)]) + (255,))
    return im


def frames(st):
    out = {f"chip_{st}_{i}": chip(st, i) for i in range(3)}
    out.update({f"burst_{st}_{i}": burst(st, i) for i in range(6)})
    if st != "prism":  # лук не рубит и не колет
        out.update({f"slash_{st}_{i}": slash(st, i) for i in range(3)})
        out.update({f"pierce_{st}_{i}": pierce(st, i) for i in range(2)})
    return out


def soft(n=128):
    """Ореол: поперёк гаснет от середины к краям, вдоль — к концам. Цвет и силу даёт частица (StrikeFx.glow)."""
    y, x = (np.mgrid[0:n, 0:n] + 0.5) / n
    out = np.full((n, n, 4), 255, np.uint8)
    out[..., 3] = np.round(255 * np.sin(np.pi * x) * (1 - np.abs(2 * y - 1))).astype(np.uint8)
    return Image.fromarray(out, "RGBA")


def halo(n=128):
    """Тот же ореол для сложения света: сила — корнем поровну в цвете и в прозрачности. Игра выбрасывает точки прозрачнее 10 %,
    и так отрезается только то, что слабее 1 % (п. 4.149)."""
    a = np.asarray(soft(n))[..., 3] / 255.0
    v = np.round(255 * np.sqrt(a)).astype(np.uint8)
    return Image.fromarray(np.dstack([v] * 4), "RGBA")


def write():
    """Пишет все спрайты; возвращает имена текстур для art_manifest."""
    OUT.mkdir(parents=True, exist_ok=True)
    soft().save(OUT / "soft.png")
    halo().save(OUT / "halo.png")
    names = ["particle/strike/soft", "particle/strike/halo"]
    for st in STYLES:
        for n, im in frames(st).items():
            im.save(OUT / f"{n}.png")
            names.append(f"particle/strike/{n}")
    return names


def sheet(path, styles):
    k = 5
    W, H = 64 * k * 2 + 32 * k * 6 + 60, 100 + 34 * k * len(styles)
    o = Image.new("RGB", (W, 34 * k * len(styles)), (72, 84, 74))
    for i, st in enumerate(styles):
        y = i * 34 * k
        fr = frames(st)

        def paste(n, x, dy, z=k):
            if n in fr:
                im = fr[n].resize((fr[n].width * z, fr[n].height * z), 0)
                o.paste(im, (x, y + dy), im)
        paste(f"slash_{st}_0", 0, 0)
        paste(f"slash_{st}_1", 0, 17 * k)
        paste(f"slash_{st}_2", 65 * k, 17 * k)
        paste(f"pierce_{st}_0", 65 * k, 0)
        for j in range(6):
            paste(f"burst_{st}_{j}", 130 * k + j * 32 * k, 0)
        for j in range(3):
            paste(f"chip_{st}_{j}", 112 * k + j * 9 * k - 9 * k * 0, 0, 2)
    o.save(path)
    print(o.size)


if __name__ == "__main__":
    if len(sys.argv) > 2 and sys.argv[1] == "--sheet":
        sheet(sys.argv[2], sys.argv[3:] or STYLES)
    else:
        print(len(write()))
