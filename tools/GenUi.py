# -*- coding: utf-8 -*-
"""Интерфейс и частицы (п. 4.119): пергамент, гнёзда, кнопки, рисунки чернилами, HUD и спрайты частиц.

    python tools/GenUi.py [части ...] [--sheet лист.png]      (из папки mod; GenArt вызывает write() сам)

Всё рисуется плоскими функциями расстояния с тройным сглаживанием: d < 0 — внутри фигуры. Объём даёт emboss():
скос от края, свет сверху слева. Тон берётся из палитры ступенями — как у остальных картинок мода, поэтому пиксели
остаются чёткими, а края гладкими. Плотность GUI — два пикселя на единицу окна.

Знаки (SIGNS) — свой рукописный алфавит без крестов, букв, решёток и квадратов: месяц, спираль, пламя, лист, комета,
трискель, планета, капли. Им пользуются частицы, рунные круги, сургуч и чернильные рисунки."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

RES = pathlib.Path("src/main/resources/assets/arcanum")
SS = 3
SAVED = []

INK = (0x1E150C, 0x2C2014, 0x3B2C1C, 0x4E3C28, 0x665038, 0x80684C)
PARCH = (0x8E6E40, 0xB29058, 0xCDB07A, 0xDDC898, 0xE9DBB2, 0xF2E8C8, 0xFAF4DE)
TAN = (0x4A3420, 0x664A2E, 0x80603E, 0x96744E, 0xAA8860, 0xC0A078, 0xD6BA92)
BRASS = (0x2C1C08, 0x5A3C12, 0x8A6222, 0xB88A34, 0xDCB254, 0xF4D888, 0xFFF6D0)
WAX = (0x2C0608, 0x540E10, 0x801A1A, 0xA82A24, 0xC84434, 0xE06E54, 0xFFB89C)
RED = (0x2A0608, 0x4E1012, 0x74201E, 0x962C28, 0xB43E34, 0xCC5C4A, 0xE88A70)
NIGHT = (0x07060E, 0x0E0C18, 0x161424, 0x201C32, 0x2C2844, 0x3C365A, 0x565078)
ETHER = (0x0A2C54, 0x125088, 0x1E7CBC, 0x3CA8E0, 0x74D0F6, 0xB8ECFF, 0xF2FDFF)
VIOLET = (0x180A2C, 0x341658, 0x562A88, 0x7E48B8, 0xA878DC, 0xD2ACF4, 0xF4E4FF)


# ---------- холст ----------

def rgb(c):
    return np.array([(c >> 16) & 255, (c >> 8) & 255, c & 255], float)


def ramp(pal, v, steps=0):
    """Тон палитры по яркости 0…1; steps — число ступеней (0 — плавно)."""
    v = np.clip(v, 0, 1)
    if steps:
        v = np.round(v * steps) / steps
    s = np.stack([rgb(c) for c in pal])
    x = v * (len(pal) - 1)
    return np.stack([np.interp(x, range(len(pal)), s[:, k]) for k in range(3)], axis=-1)


class Cv:
    """Холст w×h единиц, k точек на единицу, SS — сглаживание. X, Y — координаты в единицах от левого верхнего угла."""

    def __init__(self, w, h, k=2):
        self.w, self.h, self.k = w, h, k
        n = k * SS
        ys, xs = np.mgrid[0:h * n, 0:w * n]
        self.X, self.Y = (xs + 0.5) / n, (ys + 0.5) / n
        self.c = np.zeros(self.X.shape + (3,))
        self.a = np.zeros(self.X.shape)

    def soft(self, d, w=0.18):
        """Покрытие по расстоянию: мягкий край шириной w единиц."""
        return np.clip(0.5 - d / (2 * w), 0, 1)

    def put(self, color, alpha):
        """Положить слой поверх: color — число, тройка или массив, alpha — массив 0…1."""
        if isinstance(color, int):
            color = rgb(color)
        alpha = np.broadcast_to(np.clip(alpha, 0, 1), self.a.shape)
        out = alpha + self.a * (1 - alpha)
        w = np.where(out > 1e-6, alpha / np.maximum(out, 1e-6), 0)[..., None]
        self.c = self.c * (1 - w) + np.broadcast_to(color, self.c.shape) * w
        self.a = out

    def fill(self, d, color, alpha=1.0, w=0.18):
        self.put(color, self.soft(d, w) * alpha)

    def relief(self, d, pal, bevel=1.2, lo=0.12, hi=0.95, flat=0.55, spec=0.5, steps=14, extra=None, alpha=1.0, gloss=14, round_=True):
        """Выпуклая фигура: скос шириной bevel, свет сверху слева, блик."""
        lum = self.light(d, bevel, flat, spec, gloss, round_)
        if extra is not None:
            lum = lum + extra
        self.put(ramp(pal, lo + (hi - lo) * np.clip(lum, 0, 1), steps), self.soft(d) * alpha)

    def light(self, d, bevel, flat=0.55, spec=0.5, gloss=14, round_=True):
        t = np.clip(-d / bevel, 0, 1)
        z = np.sqrt(np.clip(1 - (1 - t) ** 2, 0, 1)) if round_ else t
        z = z * bevel
        n = self.k * SS
        gy, gx = np.gradient(z, 1.0 / n)
        inv = 1 / np.sqrt(gx * gx + gy * gy + 1)
        nx, ny, nz = -gx * inv, -gy * inv, inv
        L = np.array([-0.52, -0.62, 0.59])
        lam = nx * L[0] + ny * L[1] + nz * L[2]
        H = np.array([-0.3, -0.36, 0.88])
        s = np.clip(nx * H[0] + ny * H[1] + nz * H[2], 0, 1) ** gloss
        return flat + (lam - 0.59) * 0.85 + s * spec * 0.5 - spec * 0.5 * (0.88 ** gloss)

    def image(self, levels=0):
        """Свернуть сглаживание; levels — ступени прозрачности (0 — плавно)."""
        n = SS
        H, W = self.h * self.k, self.w * self.k
        a = self.a.reshape(H, n, W, n).mean(axis=(1, 3))
        c = (self.c * self.a[..., None]).reshape(H, n, W, n, 3).mean(axis=(1, 3))
        c = c / np.maximum(a, 1e-6)[..., None]
        if levels:
            a = np.round(a * levels) / levels
        out = np.zeros((H, W, 4), np.uint8)
        out[..., :3] = np.clip(np.round(c), 0, 255)
        out[..., 3] = np.clip(np.round(a * 255), 0, 255)
        out[out[..., 3] == 0] = 0
        return Image.fromarray(out, "RGBA")


# ---------- плоские формы ----------

def circle(X, Y, cx, cy, r):
    return np.hypot(X - cx, Y - cy) - r


def ring(X, Y, cx, cy, r, w):
    return np.abs(np.hypot(X - cx, Y - cy) - r) - w / 2


def rrect(X, Y, x0, y0, x1, y1, r):
    qx = np.abs(X - (x0 + x1) / 2) - (x1 - x0) / 2 + r
    qy = np.abs(Y - (y0 + y1) / 2) - (y1 - y0) / 2 + r
    return np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r


def stroke(X, Y, pts, w0, w1=None, wm=None):
    """Мазок пера по точкам: ширина от w0 к w1 (через wm в середине)."""
    w1 = w0 if w1 is None else w1
    if X.size > 3000:  # вдали от мазка точное расстояние не нужно — считаем только окно вокруг него
        m = 5 + max(w0, w1, wm or 0) / 2
        near = (X > min(p[0] for p in pts) - m) & (X < max(p[0] for p in pts) + m) & (Y > min(p[1] for p in pts) - m) & (Y < max(p[1] for p in pts) + m)
        out = np.full(X.shape, 1e3)
        if near.any():
            xs, ys = X[near], Y[near]
            out[near] = stroke_at(xs, ys, pts, w0, w1, wm)
        return out
    return stroke_at(X, Y, pts, w0, w1, wm)


def stroke_at(X, Y, pts, w0, w1, wm):
    n = len(pts) - 1
    best = np.full(X.shape, 1e9)
    for i in range(n):
        (ax, ay), (bx, by) = pts[i], pts[i + 1]
        dx, dy = bx - ax, by - ay
        L = dx * dx + dy * dy
        t = np.clip(((X - ax) * dx + (Y - ay) * dy) / max(L, 1e-9), 0, 1)
        f = (i + t) / n
        if wm is None:
            w = w0 + (w1 - w0) * f
        else:
            w = np.where(f < 0.5, w0 + (wm - w0) * np.sin(np.minimum(f, 0.5) * np.pi), w1 + (wm - w1) * np.sin(np.minimum(1 - f, 0.5) * np.pi))
        best = np.minimum(best, np.hypot(X - ax - dx * t, Y - ay - dy * t) - w / 2)
    return best


def bez(*p, n=14):
    """Кривая Безье по 3 или 4 точкам."""
    out = []
    for i in range(n + 1):
        t = i / n
        q = [np.array(v, float) for v in p]
        while len(q) > 1:
            q = [q[j] * (1 - t) + q[j + 1] * t for j in range(len(q) - 1)]
        out.append((float(q[0][0]), float(q[0][1])))
    return out


def spiral(cx, cy, r0, r1, a0, turns, n=40):
    """Спираль от радиуса r0 к r1; a0 — начальный угол в градусах."""
    return [(cx + (r0 + (r1 - r0) * i / n) * math.cos(math.radians(a0) + 2 * math.pi * turns * i / n),
             cy + (r0 + (r1 - r0) * i / n) * math.sin(math.radians(a0) + 2 * math.pi * turns * i / n)) for i in range(n + 1)]


def vesica(X, Y, cx, cy, L, W, ang=0.0):
    """Лепесток длиной L и шириной W: пересечение двух кругов."""
    a = math.radians(ang)
    x, y = (X - cx) * math.cos(a) + (Y - cy) * math.sin(a), -(X - cx) * math.sin(a) + (Y - cy) * math.cos(a)
    h, w = L / 2, W / 2
    R = (h * h + w * w) / (2 * w)
    return np.maximum(np.hypot(x, y - (R - w)), np.hypot(x, y + (R - w))) - R


def drop(X, Y, cx, cy, r, tx, ty):
    """Капля: круг и острый хвост к точке (tx, ty)."""
    return stroke(X, Y, [(cx, cy), (tx, ty)], 2 * r, 0.05)


def melt(a, b, k):
    """Слитые фигуры: стык скруглён на k."""
    h = np.clip(0.5 + 0.5 * (b - a) / k, 0, 1)
    return b * (1 - h) + a * h - k * h * (1 - h)


def turn(X, Y, cx, cy, deg):
    a = math.radians(deg)
    x, y = X - cx, Y - cy
    return cx + x * math.cos(a) + y * math.sin(a), cy - x * math.sin(a) + y * math.cos(a)


# ---------- знаки: рамка −7…7, центр в нуле ----------

def sg_moon(x, y):
    return np.minimum(np.maximum(circle(x, y, -0.4, 0.2, 5.7), -circle(x, y, 2.3, -1.3, 4.7)), circle(x, y, 2.6, -1.5, 1.35))


def sg_spiral(x, y):
    return stroke(x, y, spiral(0.2, 0, 0.5, 5.7, 200, 1.7, 44), 1.9, 0.7)


def sg_flame(x, y):
    a = stroke(x, y, [(0.1, 1.9), (0.7, -1.4), (-0.5, -3.8), (1.5, -6.6)], 8.0, 0.1)
    b = stroke(x, y, [(0.7, 2.9), (0.4, 0.9), (1.2, -1.6)], 4.6, 0.1)
    return np.maximum(a, -b)


def sg_leaf(x, y):
    d = vesica(x, y, 0.5, -0.5, 12.4, 6.4, -48)
    vein = stroke(x, y, bez((-3.0, 3.2), (0.4, 0.8), (3.6, -3.8)), 1.1, 0.5)
    return np.minimum(np.maximum(d, -vein), stroke(x, y, bez((-3.4, 3.7), (-4.8, 4.8), (-5.6, 6.4)), 1.2, 0.8))


def sg_comet(x, y):
    d = circle(x, y, 3.0, -3.0, 2.3)
    d = np.minimum(d, stroke(x, y, bez((3.6, -0.2), (1.6, 3.6), (-4.6, 5.9)), 1.5, 0.2))
    d = np.minimum(d, stroke(x, y, bez((0.9, -1.0), (-1.4, 1.6), (-5.2, 2.6)), 1.5, 0.2))
    return np.minimum(d, stroke(x, y, bez((0.2, -3.6), (-2.6, -2.2), (-5.4, -1.0)), 1.3, 0.2))


def sg_triskele(x, y):
    d = circle(x, y, 0, 0, 0.9)
    for k in range(3):
        u, v = turn(x, y, 0, 0, 120 * k + 15)
        d = np.minimum(d, circle(u, v, 0.4, -3.9, 1.75))
        d = np.minimum(d, stroke(u, v, bez((1.6, -4.4), (4.4, -4.4), (5.0, -0.8)), 2.0, 0.25))
    return d


def sg_planet(x, y):
    u, v = turn(x, y, 0, 0, -28)
    q = np.hypot(u / 6.5, v / 2.5)
    orb = np.abs(q - 1) * 2.7 - 0.5
    orb = np.maximum(orb, -np.maximum(circle(x, y, 0, 0, 3.8), v))  # дальняя дуга кольца спрятана за шаром
    return np.minimum(orb, np.maximum(circle(x, y, 0, 0, 2.9), -(np.abs(np.hypot(u / 6.5, v / 2.5) - 1) * 2.7 - 1.1) * (v > 0) - 1e3 * (v <= 0)))


def sg_rain(x, y):
    d = np.full(x.shape, 1e9)
    for cx, cy, r in ((-3.3, 0.4, 2.1), (3.1, -1.4, 2.1), (0.6, 4.5, 1.9)):
        d = np.minimum(d, stroke(x, y, bez((cx, cy), (cx + 0.2, cy - 2.6), (cx + 1.5, cy - r * 2.5), n=6), 2 * r, 0.1))
    return d


SIGNS = {"moon": sg_moon, "spiral": sg_spiral, "flame": sg_flame, "leaf": sg_leaf, "comet": sg_comet, "triskele": sg_triskele,
         "planet": sg_planet, "rain": sg_rain}


def sign(X, Y, name, cx, cy, size, ang=0.0):
    """Знак размером size (сторона рамки) в точке (cx, cy), повёрнутый на ang градусов."""
    s = 14.0 / size
    u, v = turn(X, Y, cx, cy, ang)
    return SIGNS[name]((u - cx) * s, (v - cy) * s) / s


# ---------- сохранение ----------

def save(img, path):
    p = RES / "textures" / (path + ".png")
    p.parent.mkdir(parents=True, exist_ok=True)
    img.save(p)
    SAVED.append(path)


def gui(name, cv, border=None, levels=0):
    img = cv.image(levels) if isinstance(cv, Cv) else cv
    save(img, f"gui/sprites/{name}")
    meta = RES / "textures" / "gui" / "sprites" / f"{name}.png.mcmeta"
    if border:
        body = {"gui": {"scaling": {"type": "nine_slice", "width": cv.w, "height": cv.h, "border": border}}}
        meta.write_text(json.dumps(body, indent=2) + "\n", encoding="utf-8", newline="\n")
    elif meta.exists():
        meta.unlink()


def particle(name, frames, levels=0):
    for i, cv in enumerate(frames):
        save(cv.image(levels) if isinstance(cv, Cv) else cv, f"particle/{name}_{i}")
    (RES / "particles").mkdir(exist_ok=True)
    (RES / "particles" / f"{name}.json").write_text(json.dumps({"textures": [f"arcanum:{name}_{i}" for i in range(len(frames))]}, indent=2) + "\n",
                                                    encoding="utf-8", newline="\n")


# ---------- пергамент ----------

def clouds(X, Y, period, seed, octaves=((1, 1.0), (2, 0.6), (3, 0.45), (5, 0.3), (8, 0.18))):
    """Плавные разводы −1…1, повторяются через period: середина листа — плитка, шва и узора быть не должно."""
    r = np.random.default_rng(seed)
    v = np.zeros(X.shape)
    for f, a in octaves:
        for _ in range(3):
            i, j = r.integers(-f, f + 1), r.integers(-f, f + 1)
            v += a * np.sin(2 * np.pi * (i * X + j * Y) / period + r.uniform(0, 7))
    return v / 3.2


def fibres(cv, period, x0, y0, seed, count, alpha):
    """Волокна бумаги: короткие гнутые волоски, светлее или темнее листа; через край плитки переходят на другую сторону."""
    r = np.random.default_rng(seed)
    n = cv.k * SS
    for i in range(count):
        cx, cy, a, L, b = r.uniform(0, period), r.uniform(0, period), r.uniform(0, math.pi), r.uniform(1.5, 5), r.uniform(-1, 1)
        col = PARCH[6] if i % 3 else PARCH[2]
        for ox in (-period, 0, period):
            for oy in (-period, 0, period):
                px, py = x0 + cx + ox, y0 + cy + oy
                ix0, ix1 = int((px - 4) * n), int((px + 4) * n)
                iy0, iy1 = int((py - 4) * n), int((py + 4) * n)
                ix0, iy0 = max(ix0, 0), max(iy0, 0)
                ix1, iy1 = min(ix1, cv.X.shape[1]), min(iy1, cv.X.shape[0])
                if ix1 <= ix0 or iy1 <= iy0:
                    continue
                X, Y = cv.X[iy0:iy1, ix0:ix1], cv.Y[iy0:iy1, ix0:ix1]
                c, s = math.cos(a) * L / 2, math.sin(a) * L / 2
                d = stroke(X, Y, bez((px - c, py - s), (px - s * b, py + c * b), (px + c, py + s), n=5), 0.34, 0.2)
                al = cv.soft(d, 0.14) * alpha
                cv.c[iy0:iy1, ix0:ix1] = cv.c[iy0:iy1, ix0:ix1] * (1 - al[..., None]) + rgb(col) * al[..., None]


def corner_curl(x, y):
    """Латунный уголок листа (координаты от угла внутрь): дуга рамки, два завитка вдоль сторон и бутон по диагонали."""
    d = np.full(x.shape, 1e9)
    for (u, v) in ((x, y), (y, x)):
        d = np.minimum(d, stroke(u, v, bez((4.0, 7.4), (4.4, 4.2), (8.2, 3.6), (12.6, 4.1), n=16), 1.7, 0.7))
        d = np.minimum(d, stroke(u, v, spiral(9.5, 6.6, 2.35, 0.55, -80, 1.15, 22), 1.0, 0.75))
    d = np.minimum(d, vesica(x, y, 7.1, 7.1, 5.4, 2.5, 45))
    return np.minimum(d, circle(x, y, 4.7, 4.7, 1.45))


def paper(n=128, border=16):
    """Лист: рваная кромка с тенью, потемневшие края, латунный багет в чернильном контуре и завитки по углам."""
    cv = Cv(n, n)
    X, Y = cv.X, cv.Y
    P = n - 2 * border
    wob = 0.32 * np.sin(2 * np.pi * (X - border) * 5 / P + 1) + 0.22 * np.sin(2 * np.pi * (X - border) * 13 / P) + \
        0.32 * np.sin(2 * np.pi * (Y - border) * 4 / P + 2) + 0.22 * np.sin(2 * np.pi * (Y - border) * 11 / P + 4)
    sheet = rrect(X, Y, 1.6, 1.4, n - 1.6, n - 1.9, 2.6) + wob * 0.55
    cv.put(0x140C06, np.clip(1 - np.maximum(rrect(X, Y, 2.4, 2.8, n - 1.6, n - 0.9, 3) + 0.6, 0) / 1.7, 0, 1) * 0.55)
    edge = np.clip(-sheet, 0, 30)
    # разводы мелкие и без уступов: крупное пятно с краем повторялось на листе во весь экран узором
    v = 0.72 + 0.026 * clouds(X - border, Y - border, P, 5, ((3, 0.7), (4, 0.6), (6, 0.5), (9, 0.35), (14, 0.2))) \
        - 0.34 * np.exp(-edge / 1.2) - 0.12 * np.exp(-edge / 5.0)
    cv.put(ramp(PARCH, v, 110), cv.soft(sheet))
    fibres(cv, P, border, border, 11, 150, 0.2)
    band = np.abs(rrect(X, Y, 4.2, 4.2, n - 4.2, n - 4.2, 2.2))
    cv.fill(band - 1.05, INK[1], 0.9)
    cv.relief(band - 0.62, BRASS, bevel=0.62, lo=0.1, hi=0.95, flat=0.5, spec=0.8, steps=12)
    x, y = np.minimum(X, n - X), np.minimum(Y, n - Y)
    c = corner_curl(x, y)
    near = (x < border) & (y < border)
    cv.fill(np.where(near, c - 0.5, 9), INK[1], 0.95)
    # рельеф уголка считается без отражения, чтобы свет во всех углах шёл с одной стороны
    cv.relief(np.where(near, c, 9), BRASS, bevel=0.8, lo=0.14, hi=1.0, flat=0.55, spec=0.9, steps=12)
    gui("paper", cv, border=border)

    # вставка под инвентарь: утопленный лист, тень сверху и слева
    cv = Cv(64, 64)
    X, Y = cv.X, cv.Y
    d = rrect(X, Y, 0.5, 0.5, 63.5, 63.5, 3.2)
    v = 0.66 + 0.035 * clouds(X - 8, Y - 8, 48, 9) - 0.3 * edge2(X, Y, 1.5) + 0.16 * edge2(64 - X, 64 - Y, 1.0)
    cv.put(ramp(PARCH, v, 26), cv.soft(d))
    cv.fill(np.abs(d + 0.45) - 0.42, INK[2], 0.8)
    gui("paper_plain", cv, border=8)


# ---------- гнёзда ----------

def edge2(a, b, w):
    """Тень от двух сходящихся краёв: плавно в углу, без залома по диагонали."""
    p, q = np.exp(-np.maximum(a, 0) / w), np.exp(-np.maximum(b, 0) / w)
    return p + q - p * q


def slots():
    for name, n in (("slot", 18), ("slot_result", 26)):
        cv = Cv(n, n)
        X, Y = cv.X, cv.Y
        big = n > 18
        o = rrect(X, Y, 0.4, 0.4, n - 0.4, n - 0.4, 3.6 if big else 2.6)
        if big:  # латунная оправа результата
            cv.fill(o, INK[0])
            cv.relief(o + 0.6, BRASS, bevel=1.5, lo=0.12, hi=1.0, flat=0.55, spec=0.9)
            for cx in (3.6, n - 3.6):
                for cy in (3.6, n - 3.6):
                    cv.fill(circle(X, Y, cx, cy, 1.5), INK[1])
                    cv.relief(circle(X, Y, cx, cy, 1.05), WAX, bevel=1.05, flat=0.6, spec=1.0)
        i = 3.6 if big else 1.1
        well = rrect(X, Y, i, i, n - i, n - i, 2.6 if big else 2.0)
        if not big:  # край гнезда: сверху слева — тень листа, снизу справа — светлая фаска
            t = np.clip((X + Y) / (2 * n), 0, 1)
            cv.put(ramp((INK[2], INK[3], TAN[3], PARCH[4]), t ** 1.4, 12), cv.soft(o))
        else:
            cv.fill(well - 0.5, INK[1])
        v = 0.52 - 0.36 * edge2(X - i, Y - i, 1.5) + 0.2 * edge2(n - i - X, n - i - Y, 1.3) + 0.05 * (X + Y - n) / n
        cv.put(ramp(TAN, v, 20), cv.soft(well))
        gui(name, cv)
    # гнездо под замком: закрытая крышка с навесным замком
    cv = Cv(18, 18)
    X, Y = cv.X, cv.Y
    o = rrect(X, Y, 0.4, 0.4, 17.6, 17.6, 2.6)
    cv.fill(o, INK[1], 0.75)
    cv.put(ramp(TAN, 0.3 + 0.12 * (Y / 18) - 0.12 * edge2(X - 1, Y - 1, 1.2), 14), cv.soft(o + 0.8) * 0.8)
    sh = np.maximum(ring(X, Y, 9, 7.2, 2.7, 1.5), Y - 9)
    sh = np.minimum(sh, np.maximum(np.abs(np.abs(X - 9) - 2.7) - 0.75, np.abs(Y - 8.4) - 1.4))
    cv.fill(sh - 0.4, INK[0], 0.9)
    cv.relief(sh, (0x2A2A30, 0x4E4E58, 0x7A7A86, 0xAAAAB4, 0xDCDCE4), bevel=0.75, lo=0.1, hi=1.0)
    body = rrect(X, Y, 4.9, 8.4, 13.1, 14.6, 1.9)
    cv.fill(body - 0.45, INK[0], 0.95)
    cv.relief(body, BRASS, bevel=1.6, lo=0.12, hi=0.95, flat=0.52, spec=0.9)
    cv.fill(np.minimum(circle(X, Y, 9, 10.9, 0.95), stroke(X, Y, [(9, 11), (9, 13)], 1.0, 0.6)), INK[0])
    gui("slot_locked", cv)
    # монета-подсказка и полка под кристаллы
    cv = Cv(13, 13)
    X, Y = cv.X, cv.Y
    q = np.hypot(X - 6.5, Y - 6.5)
    cv.fill(q - 6.3, INK[0])
    cv.relief(q - 5.85, BRASS, bevel=1.3, lo=0.15, hi=1.0, flat=0.55, spec=0.9)
    cv.put(ramp(PARCH, 0.78 - 0.25 * edge2(X - 2.6, Y - 2.6, 1.2), 14), cv.soft(q - 4.6))
    gui("coin", cv)
    cv = Cv(48, 6)
    X, Y = cv.X, cv.Y
    o = rrect(X, Y, 0.5, 0.6, 47.5, 4.6, 1.9)
    cv.put(0x1A1008, np.clip(1 - np.maximum(rrect(X, Y, 1.5, 1.6, 47, 5.6, 1.5), 0) / 0.6, 0, 1) * 0.35)
    cv.fill(o, INK[0])
    cv.relief(o + 0.5, BRASS, bevel=1.3, lo=0.12, hi=1.0, flat=0.55, spec=0.9)
    gui("shelf", cv, border={"left": 6, "top": 0, "right": 6, "bottom": 0})
    # подсветка гнезда под мышью: мягкое тёплое сияние от краёв
    cv = Cv(18, 18)
    d = rrect(cv.X, cv.Y, 1.1, 1.1, 16.9, 16.9, 2.0)
    cv.put(0xFFF0C0, cv.soft(d) * (0.22 + 0.55 * np.exp(-np.clip(-d, 0, 9) / 1.6)))
    gui("slot_hover", cv)


# ---------- узлы журнала ----------

def nodes():
    n = 26
    for name in ("node_visible", "node_available", "node_done"):
        cv = Cv(n, n)
        X, Y = cv.X, cv.Y
        o = rrect(X, Y, 0.8, 0.8, n - 0.8, n - 0.8, 6.0)
        done, avail = name == "node_done", name == "node_available"
        cv.put(0x1A1008, np.clip(1 - np.maximum(rrect(X, Y, 1.6, 2.0, n - 0.6, n - 0.2, 6), 0) / 1.0, 0, 1) * (0.45 if done or avail else 0.18))
        if done or avail:
            cv.fill(o, INK[0])
            cv.relief(o + 0.55, BRASS if done else TAN, bevel=1.5, lo=0.12, hi=1.0 if done else 0.85, flat=0.55, spec=0.9 if done else 0.3)
            cv.fill(o + 2.5, INK[1])
        face = o + (3.0 if done or avail else 0.6)
        v = (0.88 if done else 0.7 if avail else 0.6) - 0.35 * edge2(X - 3, Y - 3, 1.6) + 0.04 * clouds(X, Y, 26, 3)
        cv.put(ramp(PARCH, v, 20), cv.soft(face) * (1.0 if done or avail else 0.75))
        if not (done or avail):  # карандашный набросок: рамка из мазков
            a = np.arctan2(Y - n / 2, X - n / 2)
            cv.fill(np.maximum(np.abs(o + 0.6) - 0.42, -(np.sin(a * 14) + 0.55) * 2), INK[4], 0.8)
        if done:  # сургучная капля с месяцем в правом нижнем углу
            blob(cv, 21.2, 21.2, 4.1, 5, "moon")
        gui(name, cv)
    # ореол доступной записи: мягкое золотое свечение по форме узла
    cv = Cv(44, 44)
    d = rrect(cv.X, cv.Y, 9.6, 9.6, 34.4, 34.4, 6.0)
    a = np.where(d > 0, np.exp(-(np.maximum(d, 0) / 3.4) ** 1.4), np.exp(-(d / 1.6) ** 2))
    cv.put(ramp((0xC07A14, 0xE8A82C, 0xFFE28A), a), a * 0.95)
    gui("node_halo", cv)


def blob(cv, cx, cy, r, lobes, mark, pal=WAX):
    """Сургуч: неровная капля с валиком по краю и оттиском знака."""
    X, Y = cv.X, cv.Y
    a = np.arctan2(Y - cy, X - cx)
    q = np.hypot(X - cx, Y - cy)
    wob = r * (0.055 * np.sin(a * lobes + 0.8) + 0.035 * np.sin(a * (lobes * 2 - 1) + 2.1))
    body = q - r - wob
    cv.put(0x120406, np.clip(1 - np.maximum(np.hypot(X - cx - r * 0.1, Y - cy - r * 0.16) - r, 0) / (r * 0.16), 0, 1) * 0.5)
    cv.fill(body, pal[0])
    cv.relief(body + r * 0.07, pal, bevel=r * 0.42, lo=0.14, hi=0.95, flat=0.56, spec=1.0, gloss=20)
    dish = q - r * 0.62
    cv.relief(dish, pal, bevel=r * 0.1, lo=0.1, hi=0.62, flat=0.66, spec=0.2)
    cv.fill(np.abs(dish) - r * 0.045, pal[1], 0.9)
    m = sign(X, Y, mark, cx, cy, r * 1.02)
    cv.fill(m - r * 0.03, pal[1], 0.85)
    cv.relief(m, pal, bevel=r * 0.12, lo=0.35, hi=1.0, flat=0.62, spec=0.8)


# ---------- кнопки ----------

def buttons():
    for name, pal, rim, lift in (("button", PARCH, INK, 0.72), ("button_hover", PARCH, BRASS, 0.86), ("button_disabled", PARCH, INK, 0.56)):
        cv = Cv(64, 20)
        X, Y = cv.X, cv.Y
        o = rrect(X, Y, 0.4, 0.4, 63.6, 19.6, 4.2)
        off = name == "button_disabled"
        cv.fill(o, INK[5] if off else INK[0])
        if rim is BRASS:
            cv.relief(o + 0.45, BRASS, bevel=1.0, lo=0.2, hi=1.0, flat=0.6, spec=0.8)
        else:
            cv.fill(o + 0.45, INK[3] if not off else PARCH[1])
        face = o + 1.35
        d = np.clip(-face, 0, 9)
        v = lift + 0.05 * clouds(X - 8, Y, 48, 21) + (0.0 if off else 0.14) * (0.5 - Y / 20) + \
            (0.02 if off else 0.2) * np.exp(-np.clip(Y - 1.6, 0, 20) / 0.8) - (0.1 if off else 0.3) * np.exp(-np.clip(18.4 - Y, 0, 20) / 1.1)
        cv.put(ramp(pal, v, 24), cv.soft(face))
        if not off:  # тонкая чернильная линия внутри, у концов — точки-капли
            cv.fill(np.abs(o + 3.0) - 0.17, BRASS[2] if rim is BRASS else INK[5], 0.55)
        del d
        gui(name, cv, border=8)


# ---------- лента, разделитель, стрелка ----------

def ribbon():
    """Атласная лента: полотно с выпуклостью, загнутые концы ласточкиным хвостом, золотой шнур по краям."""
    cv = Cv(96, 14)
    X, Y = cv.X, cv.Y
    x = np.minimum(X, 96 - X)
    # хвосты: позади полотна, чуть ниже
    tail = np.maximum(np.maximum(-(x - 0.4 - np.maximum(0, 3.6 - np.abs(Y - 8.2)) * 1.1), x - 10), np.abs(Y - 8.2) - 5.2)
    cv.fill(tail, RED[0])
    fold = 0.26 + 0.05 * np.sin(x * 1.3) - 0.2 * np.exp(-np.clip(9.6 - x, 0, 9) / 1.6)
    cv.put(ramp(RED, fold, 14), cv.soft(tail + 0.5))
    cv.fill(np.maximum(np.abs(np.abs(Y - 8.2) - 4.0) - 0.28, tail + 0.4), BRASS[2], 0.9)
    body = np.maximum(-(x - 6.6), np.abs(Y - 6.3) - 5.9)
    body = np.maximum(body, rrect(X, Y, 6.6, 0.4, 89.4, 12.2, 1.6))
    cv.fill(body, RED[0])
    t = (Y - 6.3) / 5.6
    v = 0.56 - 0.34 * t * np.abs(t) * 0.9 - 0.1 * t + 0.03 * np.sin(X * 0.55 + np.sin(X * 0.21) * 2)
    cv.put(ramp(RED, v, 18), cv.soft(body + 0.55))
    for y0 in (1.75, 10.85):
        cord = np.maximum(np.abs(Y - y0) - 0.52, body + 0.5)
        cv.fill(cord - 0.2, RED[0], 0.8)
        cv.put(ramp(BRASS, 0.6 + 0.24 * np.sin((X + (Y - y0) * 1.1) * 2 * np.pi / 2.0) - (Y - y0) * 0.3, 10), cv.soft(cord))
    gui("ribbon", cv, border={"left": 12, "top": 0, "right": 12, "bottom": 0})


def dividers():
    """Росчерк: линия толще к середине, на концах завиток и листок; посередине — огранённый камень в оправе."""
    cv = Cv(64, 9)
    X, Y = cv.X, cv.Y
    x = np.minimum(X, 64 - X)
    d = stroke(x, Y, bez((4.6, 6.6), (8.4, 7.2), (10.6, 4.5), (16.0, 4.5)), 0.7, 0.95)
    d = np.minimum(d, np.where(x > 15.9, np.abs(Y - 4.5) - 0.475, 9))
    d = np.minimum(d, stroke(x, Y, spiral(4.5, 4.4, 2.3, 0.5, 90, 1.3, 26), 0.75, 0.9))
    leaf = vesica(x, Y, 10.6, 3.0, 4.6, 1.9, 18)
    cv.fill(np.minimum(d, leaf), INK[2])
    cv.fill(np.where(x > 15.9, np.abs(Y - 5.35) - 0.2, 9), PARCH[6], 0.5)
    gui("divider", cv, border={"left": 16, "top": 0, "right": 16, "bottom": 0})
    cv = Cv(17, 9)
    X, Y = cv.X, cv.Y
    x = np.abs(X - 8.5)
    w = np.minimum(vesica(x, Y, 5.0, 4.5, 6.6, 2.5, 0), stroke(x, Y, [(4, 4.5), (8.4, 4.5)], 0.95, 0.95))
    cv.fill(w, INK[2])
    gem = (x / 3.3 + np.abs(Y - 4.5) / 3.9 - 1) * 2.5
    cv.fill(gem - 0.35, INK[0])
    cv.relief(gem + 0.25, BRASS, bevel=0.8, lo=0.15, hi=1.0, flat=0.55, spec=0.8)
    cv.relief(circle(X, Y, 8.5, 4.5, 1.45), WAX, bevel=1.45, lo=0.2, hi=1.0, flat=0.6, spec=1.2)
    gui("divider_gem", cv)


def arrow():
    """Стрелка пером: мазок с утолщением, оперение у хвоста, загнутый наконечник."""
    cv = Cv(36, 12)
    X, Y = cv.X, cv.Y
    d = stroke(X, Y, bez((3.0, 6.4), (12, 4.6), (21, 7.4), (29.5, 6.0), n=20), 0.8, 1.2, 1.9)
    for t in (-1, 1):  # наконечник — два изогнутых лезвия, оперение — листки
        d = np.minimum(d, stroke(X, Y, bez((35.2, 6.0), (31.4, 6.0 + t * 0.7), (27.0, 6.0 + t * 4.4)), 0.5, 0.4, 3.0))
        for k in range(2):
            d = np.minimum(d, vesica(X, Y, 4.6 + k * 4.2, 6.2 - k * 0.3 + t * 1.9, 5.4, 1.7, -t * 32))
    cv.fill(d, INK[2], 0.95)
    gui("ink_arrow", cv)

    # стрелка листания: росчерк с завитком на хвосте — без оперения, чтобы направление читалось сразу
    cv = Cv(21, 9)
    X, Y = cv.X, cv.Y
    d = stroke(X, Y, bez((3.4, 6.6), (7.5, 7.2), (12.0, 3.6), (19.4, 4.5), n=20), 0.9, 1.5, 1.5)
    d = np.minimum(d, stroke(X, Y, bez((3.4, 6.6), (0.6, 5.8), (1.4, 2.2), (4.2, 2.8), n=16), 0.9, 0.9, 1.1))
    d = np.minimum(d, stroke(X, Y, bez((4.2, 2.8), (5.6, 3.4), (4.8, 5.0), (3.6, 4.4), n=12), 0.8, 0.8, 0.8))
    for t in (-1, 1):
        d = np.minimum(d, stroke(X, Y, bez((20.2, 4.5), (17.6, 4.5 + t * 0.6), (14.8, 4.5 + t * 3.6)), 0.9, 0.7, 2.2))
    cv.fill(d, INK[2], 0.95)
    gui("book_arrow", cv)


# ---------- рисунки чернилами ----------

def sign_belt(X, Y, c, r, size, count, start=0.0, names=None):
    """Пояс знаков по кругу: каждый смотрит макушкой наружу."""
    names = names or list(SIGNS)
    d = np.full(X.shape, 1e9)
    for j in range(count):
        a = 2 * math.pi * (j + start) / count
        d = np.minimum(d, sign(X, Y, names[j % len(names)], c + r * math.cos(a), c + r * math.sin(a), size, math.degrees(a) + 90))
    return d


def rosette(X, Y, c, r, petals, w, phase=0.0, arcs=0.5):
    """Розетка из переплетённых дуг: лепестки — круги через середину, без прямых линий и углов."""
    d = np.full(X.shape, 1e9)
    for j in range(petals):
        a = 2 * math.pi * j / petals + math.radians(phase)
        cx, cy = c + r * arcs * math.cos(a), c + r * arcs * math.sin(a)
        d = np.minimum(d, np.abs(np.hypot(X - cx, Y - cy) - r * (1 - arcs)) - w / 2)
    return d


def sketches():
    # рунный круг за сеткой верстака
    cv = Cv(74, 74)
    X, Y = cv.X, cv.Y
    c = 37.0
    d = np.minimum(ring(X, Y, c, c, 35.6, 1.0), ring(X, Y, c, c, 33.4, 0.5))
    d = np.minimum(d, ring(X, Y, c, c, 26.2, 0.6))
    d = np.minimum(d, np.maximum(rosette(X, Y, c, 26, 8, 0.45), 6 - np.hypot(X - c, Y - c)))
    cv.fill(d, INK[5], 0.55)
    cv.fill(sign_belt(X, Y, c, 29.8, 5.6, 16), INK[4], 0.85)
    gui("rune_circle", cv)

    # наковальня: размывка чернилами с объёмом, штрихи тени и молот на лице
    cv = Cv(60, 40)
    X, Y = cv.X, cv.Y
    body = melt(rrect(X, Y, 17, 9, 50, 15.4, 1.4), stroke(X, Y, bez((24, 12.1), (12, 12.4), (3.0, 9.4), n=20), 6.2, 0.4), 1.2)
    waist = np.maximum(np.abs(X - 33) - (6.4 + ((Y - 22) / 8.5) ** 2 * 5.2), np.maximum(14 - Y, Y - 31))
    foot = rrect(X, Y, 18.5, 29.5, 47.5, 35.5, 1.6)
    shape = melt(melt(body, waist, 1.6), foot, 1.2)
    sepia = (0x6A5236, 0x84694A, 0x9E8462, 0xB89E7A, 0xD0BA96, 0xE6D6B4)
    cv.fill(np.maximum(np.abs(Y - 36.6) - 1.0, np.abs(X - 33) - 21 + np.abs(Y - 36.6) * 5), sepia[2], 0.35)
    cv.fill(shape - 0.55, INK[4], 0.8)
    cv.relief(shape, sepia, bevel=3.2, lo=0.05, hi=0.95, flat=0.56, spec=0.5, alpha=0.95, steps=10)
    hatch = np.full(X.shape, 1e9)
    for k in range(9):
        hatch = np.minimum(hatch, stroke(X, Y, bez((36.5 + k * 0.5, 17.2 + k * 1.5), (38.4, 17.6 + k * 1.5), (39.6 + abs(k - 4) * 0.7, 16.4 + k * 1.5)), 0.35, 0.15))
    cv.fill(np.maximum(hatch, shape + 0.6), INK[4], 0.6)
    ham = stroke(X, Y, [(31.5, 7.6), (47.5, 2.2)], 1.5, 1.7)
    cv.fill(ham - 0.45, INK[4], 0.8)
    cv.relief(ham, sepia, bevel=0.8, lo=0.1, hi=0.9)
    u, v = turn(X, Y, 30.6, 5.6, -18)
    head = rrect(u, v, 27.4, 2.6, 33.2, 8.6, 1.4)
    cv.fill(head - 0.45, INK[4], 0.85)
    cv.relief(head, sepia, bevel=1.8, lo=0.05, hi=0.95, spec=0.8)
    gui("anvil_sketch", cv)

    # звёздный круг под деревом журнала: лимб с делениями, фазы луны, вихрь лепестков
    cv = Cv(192, 192, k=2)
    X, Y = cv.X, cv.Y
    c = 96.0
    q, a = np.hypot(X - c, Y - c), np.arctan2(Y - c, X - c)
    d = np.minimum(ring(X, Y, c, c, 92, 1.1), ring(X, Y, c, c, 88.6, 0.5))
    d = np.minimum(d, ring(X, Y, c, c, 71, 0.7))
    long_ = np.abs(((a / (2 * np.pi) * 24) % 1) - 0.5) * 2 * np.pi * q / 24
    short = np.abs(((a / (2 * np.pi) * 120) % 1) - 0.5) * 2 * np.pi * q / 120
    d = np.minimum(d, np.maximum(short - 0.22, np.abs(q - 87.0) - 1.3))
    d = np.minimum(d, np.maximum(long_ - 0.3, np.abs(q - 85.6) - 2.7))
    faint = np.minimum(rosette(X, Y, c, 71, 12, 0.5), ring(X, Y, c, c, 22, 0.6))
    cv.fill(faint, INK[5], 0.17)
    cv.fill(d, INK[5], 0.34)
    for j in range(12):  # лепестки солнца — изогнутые языки, все закручены в одну сторону
        t = math.radians(30 * j)
        def at(r, da):
            return (c + r * math.cos(t + math.radians(da)), c + r * math.sin(t + math.radians(da)))
        L = 40 if j % 2 == 0 else 31
        tongue = stroke(X, Y, bez(at(13, 0), at(20, 14), at(L - 9, 8), at(L, -9)), 6.6, 0.3)
        cv.fill(np.abs(tongue) - 0.32, INK[5], 0.36)
        cv.fill(tongue, INK[5], 0.07)
    core = circle(X, Y, c, c, 11)
    cv.fill(np.abs(core) - 0.4, INK[5], 0.4)
    cv.fill(sign(X, Y, "triskele", c, c, 15), INK[5], 0.3)
    for j in range(8):  # фазы луны по кругу
        t = math.radians(45 * j - 90)
        mx, my = c + 79.6 * math.cos(t), c + 79.6 * math.sin(t)
        m = circle(X, Y, mx, my, 5.2)
        cv.fill(np.abs(m) - 0.3, INK[5], 0.42)
        if j == 0:
            continue
        s = 4 - j
        shade = np.maximum(m + 0.6, -circle(X, Y, mx + s * 2.4, my, 5.6)) if s else m + 0.6
        cv.fill(shade, INK[5], 0.26)
    gui("compass_rose", cv)

    # сургуч окна печатей
    cv = Cv(24, 24)
    blob(cv, 11.8, 11.6, 9.9, 6, "triskele")
    gui("wax_seal", cv)

    # Помутнение: глаз с радужкой-вихрем
    cv = Cv(11, 11)
    X, Y = cv.X, cv.Y
    e = vesica(X, Y, 5.5, 5.5, 10.6, 7.6, 0)
    cv.fill(e, VIOLET[0])
    cv.put(ramp((0x8A78A0, 0xD8CCE8, 0xFFFFFF), 0.9 - np.hypot(X - 4.8, Y - 4.6) / 7), cv.soft(e + 0.75))
    iris = np.maximum(circle(X, Y, 5.5, 5.5, 2.7), e + 0.75)
    cv.fill(iris, VIOLET[1])
    cv.put(ramp(VIOLET, 0.75 - np.hypot(X - 5.0, Y - 6.2) / 6), cv.soft(iris + 0.45))
    cv.fill(np.maximum(stroke(X, Y, spiral(5.5, 5.5, 0.2, 2.2, 0, 1.2, 20), 0.95, 0.4), iris), VIOLET[0])
    cv.fill(circle(X, Y, 4.6, 4.5, 0.6), 0xFFFFFF)
    gui("warp_eye", cv)


def hexes():
    """Клетки Плетения: выпуклая плашка под окраску и кайма, которая не рвётся при уменьшении."""
    for name, rim in (("weave_hex", False), ("weave_hex_ring", True)):
        cv = Cv(56, 64, k=2)  # вдвое подробнее окна и со сглаживанием: клетка рисуется в дробном размере
        # точное расстояние до шестиугольника остриём вверх, вершины скруглены радиусом r
        r = 3.6
        a = 27.2 - r
        px, py = np.abs(cv.Y - 32), np.abs(cv.X - 28)
        t = 2 * np.minimum(-math.sqrt(3) / 2 * px + 0.5 * py, 0)
        px, py = px + t * math.sqrt(3) / 2, py - t * 0.5
        side = a / math.sqrt(3)
        qx, qy = px - np.clip(px, -side, side), py - a
        d = np.hypot(qx, qy) * np.sign(qy) - r
        if rim:
            cv.fill(np.abs(d + 2.2) - 2.1, 0xFFFFFF, 1.0, 0.5)
        else:
            lum = cv.light(d + 0.6, 4.5, 0.8, 0.3)
            cv.put(gray(np.clip(0.95 + (lum - 0.8) * 0.45, 0.66, 1.0)), cv.soft(d + 0.4, 0.5))
            cv.fill(np.abs(d + 0.5) - 0.7, 0x4A4038, 0.75, 0.5)
        save(cv.image(), f"gui/{name}")
        (RES / "textures/gui" / f"{name}.png.mcmeta").write_text('{"texture": {"blur": true, "clamp": true}}\n', encoding="utf-8", newline="\n")

    # фишка эссенции в палитре: скруглённая эмаль под окраску; у выбранной — золотое кольцо
    cv = Cv(13, 13, k=2)
    o = rrect(cv.X, cv.Y, 0.3, 0.3, 12.7, 12.7, 3.6)
    cv.fill(o, 0x3A322C, 1.0, 0.5)
    face = o + 0.9
    lum = cv.light(face, 2.6, 0.82, 0.3)
    cv.put(gray(np.clip(0.93 + (lum - 0.82) * 0.7, 0.5, 1.0)), cv.soft(face, 0.5))
    cv.put(0xFFFFFF, np.exp(-((face + 1.1) / 0.5) ** 2) * np.clip(1 - cv.Y / 7, 0, 1) * 0.5)
    gui("chip", cv)
    cv = Cv(17, 17, k=2)
    o = rrect(cv.X, cv.Y, 0.4, 0.4, 16.6, 16.6, 5.2)
    cv.fill(o, BRASS[0], 1.0, 0.5)
    cv.relief(o + 0.5, BRASS, bevel=1.0, lo=0.25, hi=1.0, flat=0.7, spec=0.9)
    gui("chip_ring", cv)


# ---------- книга и бестиарий ----------

LEATHER = (0x160404, 0x2C0A0A, 0x461410, 0x602018, 0x7C3022, 0x9A4632, 0xC47A58)


def book():
    """Переплёт: зернистая кожа с выпуклым краем, тиснёная кайма, латунные уголки с завитками и кабошоном; страница с тонкой
    рамкой; корешок-валик; шёлковая закладка с вышитым месяцем."""
    n, b = 128, 24
    cv = Cv(n, n)
    X, Y = cv.X, cv.Y
    P = n - 2 * b
    o = rrect(X, Y, 0.5, 0.5, n - 0.5, n - 0.5, 4.5)
    r = np.random.default_rng(31)
    g = 0.0
    for f in (10, 15, 22):  # зерно кожи: волны одной длины равномерно по кругу (без косых штрихов), период — середина плитки
        for q in range(9):
            t = math.pi * (q + r.uniform(-0.3, 0.3)) / 9
            i, j = round(f * math.cos(t)), round(f * math.sin(t))
            g = g + 0.8 * np.sin(2 * np.pi * (i * (X - b) + j * (Y - b)) / P + r.uniform(0, 7))
    lum = 0.42 + 0.028 * g / 2 + 0.05 * clouds(X - b, Y - b, P, 8)
    lum = lum + (cv.light(o + 0.4, 3.4, 0.55, 0.5) - 0.55) * 0.8
    cv.fill(o, LEATHER[0])
    groove = np.abs(rrect(X, Y, 7.4, 7.4, n - 7.4, n - 7.4, 3.0))
    lum = lum - 0.26 * np.exp(-(groove / 0.55) ** 2) + 0.12 * np.exp(-((rrect(X, Y, 7.4, 7.4, n - 7.4, n - 7.4, 3.0) + 1.1) / 0.5) ** 2)
    cv.put(ramp(LEATHER, lum, 22), cv.soft(o + 0.5))
    x, y = np.minimum(X, n - X), np.minimum(Y, n - Y)
    near = (x < b) & (y < b)
    # уголок: пластина с вырезом-волной, завитки и красный камень
    plate = np.maximum(np.maximum(o + 0.4, x + y - 21 - 1.5 * np.cos((x - y) * 0.42)), np.where(near, -9, 9))
    cv.put(0x100202, np.clip(1 - np.maximum(np.where(near, x + y - 22.5 - 1.5 * np.cos((x - y) * 0.42), 9), 0) / 1.6, 0, 1) * 0.45 * cv.soft(o))
    cv.fill(plate, BRASS[0])
    cv.relief(plate + 0.4, BRASS, bevel=1.3, lo=0.12, hi=0.92, flat=0.5, spec=0.8)
    curl = np.full(X.shape, 1e9)
    for (u, v) in ((x, y), (y, x)):
        curl = np.minimum(curl, stroke(u, v, spiral(12.6, 4.7, 2.3, 0.4, 200, 1.2, 22), 0.85, 0.7))
        curl = np.minimum(curl, stroke(u, v, bez((10.4, 4.0), (7.6, 2.8), (4.2, 3.4)), 0.8, 0.5))
    curl = np.where(near, curl, 9)
    cv.fill(curl - 0.15, BRASS[1], 0.9)
    gem = np.where(near, circle(x, y, 7.4, 7.4, 2.5), 9)
    cv.fill(gem - 0.75, BRASS[0])
    cv.relief(gem - 0.4, BRASS, bevel=0.7, lo=0.3, hi=1.0)
    cv.relief(gem + 0.35, WAX, bevel=2.1, lo=0.15, hi=1.0, flat=0.55, spec=1.4)
    gui("book_cover", cv, border=b)

    # страница: лист с росчерком-рамкой, углы скошены завитком
    cv = Cv(64, 64)
    X, Y = cv.X, cv.Y
    d = rrect(X, Y, 0.3, 0.3, 63.7, 63.7, 1.6)
    v = 0.76 + 0.03 * clouds(X - 16, Y - 16, 32, 13, ((1, 1.0), (2, 0.6), (3, 0.4))) - 0.16 * np.exp(-np.clip(-d, 0, 30) / 1.3) - 0.07 * np.exp(-np.clip(-d, 0, 30) / 5)
    cv.put(ramp(PARCH, v, 26), cv.soft(d))
    fibres(cv, 32, 16, 16, 3, 24, 0.16)
    x, y = np.minimum(X, 64 - X), np.minimum(Y, 64 - Y)
    # рамка на углах вогнута дугой, в дуге — точка
    frame = rrect(X, Y, 3.4, 3.4, 60.6, 60.6, 0.4)
    bite = circle(x, y, 3.4, 3.4, 4.6)
    line = np.abs(np.maximum(frame, -bite)) - 0.22
    cv.fill(line, INK[5], 0.55)
    cv.fill(circle(x, y, 4.6, 4.6, 0.75), INK[5], 0.6)
    gui("book_page", cv, border=16)

    # корешок: кожаный валик между страницами
    cv = Cv(6, 32)
    X, Y = cv.X, cv.Y
    t = (X - 3) / 3
    v = 0.4 - 0.34 * np.abs(t) ** 2 - 0.08 * t + 0.02 * np.sin(Y * 2 * np.pi / 4)
    cv.put(ramp(LEATHER, v, 14), np.ones(X.shape))
    gui("book_spine", cv, border={"left": 0, "top": 4, "right": 0, "bottom": 4})

    cv = Cv(11, 34)
    X, Y = cv.X, cv.Y
    x = np.abs(X - 5.5)
    d = np.maximum(np.maximum(x - 5.0, -(Y + 1)), Y - 33.2 + np.maximum(0, 3.8 - x) * 1.05)
    cv.put(0x140404, np.clip(1 - np.maximum(d - 0.1, 0) / 0.7, 0, 1) * 0.4)
    cv.fill(d, RED[0])
    v = 0.58 + 0.1 * np.sin(X * 1.05 + 0.4) - 0.2 * ((X - 5.5) / 5) * 0.6 + 0.05 * np.sin(Y * 0.5 + X * 0.5) - 0.32 * np.exp(-np.maximum(Y, 0) / 2.0)
    cv.put(ramp(RED, v, 16), cv.soft(d + 0.5))
    cv.fill(np.abs(np.maximum(np.maximum(x - 4.0, -9 - Y), Y - 31.9 + np.maximum(0, 3.0 - x) * 1.05)) - 0.26, BRASS[4], 0.9)
    m = sign(X, Y, "moon", 5.5, 23.4, 5.6)
    cv.fill(m - 0.25, RED[1], 0.8)
    cv.fill(m, BRASS[5])
    gui("book_bookmark", cv)


def bestiary():
    """Витрина существа: ночное небо с туманностью и звёздами в латунной раме; постамент — точёный камень с ободом."""
    n = 66
    cv = Cv(n, n)
    X, Y = cv.X, cv.Y
    o = rrect(X, Y, 0.4, 0.4, n - 0.4, n - 0.4, 6)
    cv.fill(o, INK[0])
    sky = 0.3 + 0.34 * (Y / n) ** 1.3 + 0.13 * clouds(X, Y, n * 1.6, 17, ((1, 0.9), (2, 0.8), (3, 0.5), (5, 0.3)))
    sky += 0.3 * np.exp(-(((X - 24 - 0.6 * (Y - 30)) / 9) ** 2)) * np.exp(-((Y - 26) / 24) ** 2)
    sky -= 0.24 * np.exp(-np.clip(-o - 3, 0, 40) / 4.0)
    cv.put(ramp((0x08060F, 0x120E20, 0x1E1834, 0x2E244C, 0x443466, 0x62508A), sky, 26), cv.soft(o + 2.6))
    r = np.random.default_rng(5)
    for _ in range(46):
        x, y, w = r.uniform(6, n - 6), r.uniform(5, 46), r.uniform(0.18, 0.5)
        cv.fill(circle(X, Y, x, y, w), 0xE8E0FF if r.random() < 0.7 else 0xFFE8B0, r.uniform(0.35, 0.95), 0.25)
        if w > 0.42:
            cv.put(0xC8B8FF, np.exp(-(np.hypot(X - x, Y - y) / 1.1) ** 2) * 0.35)
    # серп луны вдали и дымка у пола
    moon = np.maximum(circle(X, Y, 52, 14, 4.2), -circle(X, Y, 49.8, 12.8, 3.9))
    cv.put(0xBFB0E8, np.exp(-np.maximum(circle(X, Y, 52, 14, 4.2), 0) / 3) * 0.16 * cv.soft(o + 2.6))
    cv.fill(moon, 0xEDE6FF, 0.8)
    cv.put(0x8C78B8, np.clip((Y - 44) / 22, 0, 1) ** 1.6 * 0.3 * cv.soft(o + 2.6))
    band = np.abs(o + 1.65) - 1.0
    cv.fill(np.abs(o + 1.65) - 1.45, BRASS[0])
    cv.relief(band, BRASS, bevel=1.0, lo=0.12, hi=1.0, flat=0.5, spec=0.9)
    x, y = np.minimum(X, n - X), np.minimum(Y, n - Y)
    near = (x < 15) & (y < 15)
    c = np.where(near, corner_curl(x + 1.6, y + 1.6), 9)
    cv.fill(c - 0.45, BRASS[0], 0.95)
    cv.relief(c, BRASS, bevel=0.8, lo=0.14, hi=1.0, flat=0.55, spec=0.9, steps=12)
    gui("bestiary_frame", cv, border=16)

    cv = Cv(48, 12)
    X, Y = cv.X, cv.Y
    stone = (0x14121C, 0x282434, 0x423C52, 0x605870, 0x847C94, 0xACA4BA, 0xD4CEDE)
    ex = (X - 24) / 23.2
    top = np.hypot(ex, (Y - 4.6) / 4.2)
    rim = np.sqrt(np.clip(1 - ex * ex, 0, 1)) * 4.2
    side = np.maximum(np.abs(X - 24) - 23.2, np.maximum(4.6 - Y, Y - 7.0 - rim))
    cv.fill(np.maximum(np.abs(X - 24) - 23.4, Y - 7.6 - rim) * (Y > 4.6) + 9 * (Y <= 4.6), stone[0])
    v = 0.5 - 0.42 * np.abs(ex + 0.25) ** 1.5 - 0.02 * (Y - 5)
    cv.put(ramp(stone, v, 14), cv.soft(side))
    hoop = np.maximum(np.abs(Y - 5.9 - rim) - 0.7, np.abs(X - 24) - 23)
    cv.put(ramp(BRASS, 0.72 - 0.5 * np.abs(ex + 0.3) ** 1.3, 12), cv.soft(hoop) * (Y > 4.6))
    disc = (top - 1) * 4.2
    cv.fill(disc, stone[1])
    cv.put(ramp(stone, 0.62 - 0.16 * ex - 0.05 * (Y - 4.6) + 0.04 * clouds(X, Y * 3, 48, 2), 14), cv.soft(disc + 0.35))
    cv.put(ramp(BRASS, 0.66 - 0.3 * ex - 0.05 * (Y - 4.6), 12), cv.soft(np.abs((top - 0.86) * 4.2) - 0.36))
    for j in range(10):  # знаки по кругу лежат на камне — сплющены вместе с диском
        a = 2 * math.pi * (j + 0.5) / 10
        d = sign(X, (Y - 4.6) * 23.2 / 4.2 + 24, list(SIGNS)[j % 8], 24 + 15.6 * math.cos(a), 24 + 15.6 * math.sin(a), 6.4, math.degrees(a) + 90) * 0.4
        cv.fill(d, 0xB48CF0, 0.75)
    cv.put(ramp((0x2A1C44, 0x9C74E0), 0.8 - 0 * X), np.exp(-((top - 0.4) / 0.05) ** 2) * 0.7)
    gui("bestiary_plinth", cv)


# ---------- пустые гнёзда аксессуаров ----------

def accessory_icons():
    """Силуэты в пустых гнёздах: монокль на цепочке, амулет-капля, кольцо с камнем."""
    def go(name, build):
        cv = Cv(16, 16)
        X, Y = cv.X, cv.Y
        for d, dark in build(X, Y):
            cv.fill(d, 0x2E2E34 if dark else 0x6E6E76, 0.62 if dark else 0.55)
        save(cv.image(), f"gui/{name}")

    def head(X, Y):
        yield ring(X, Y, 9.4, 6.6, 4.6, 1.7), True
        yield circle(X, Y, 9.4, 6.6, 3.3), False
        for k, (x, y) in enumerate(((5.0, 9.6), (4.2, 11.4), (4.0, 13.3), (4.6, 15.0))):
            yield circle(X, Y, x, y, 0.8), True
        yield stroke(X, Y, bez((12.6, 3.2), (13.6, 2.2), (14.8, 2.0)), 1.4, 0.7), True

    def neck(X, Y):
        x = np.abs(X - 8)
        yield stroke(x, Y, bez((5.6, 0.8), (4.6, 5.4), (0.4, 8.0)), 1.0, 1.2), True
        yield np.maximum(drop(X, Y, 8, 11.8, 3.3, 8, 6.6), 0 * X - 9), True
        yield drop(X, Y, 8, 12.0, 1.9, 8, 9.0), False

    def rng(X, Y):
        yield ring(X, Y, 8, 10.0, 4.5, 1.9), True
        yield vesica(X, Y, 8, 3.6, 7.0, 4.6, 0), True
        yield vesica(X, Y, 8, 3.4, 4.0, 2.3, 0), False
    go("accessory_head", head)
    go("accessory_neck", neck)
    go("accessory_ring", rng)


# ---------- HUD ----------

def hud():
    # сфера посоха: дно, жидкость (красится кодом), стекло с латунной оправой
    n = 34
    c = n / 2
    cv = Cv(n, n)
    X, Y = cv.X, cv.Y
    cv.put(0x05040A, np.clip(1 - np.maximum(circle(X, Y, c + 0.3, c + 0.6, 15.2), 0) / 1.4, 0, 1) * 0.55)
    cv.put(ramp(NIGHT, 0.18 + 0.42 * np.clip((Y - 6) / 24, 0, 1) - 0.1 * np.exp(-np.clip(12.6 - np.hypot(X - c, Y - c), 0, 9) / 1.5), 16), cv.soft(circle(X, Y, c, c, 13.2)) * 0.92)
    gui("hud_orb_back", cv)
    cv = Cv(26, 26)
    X, Y = cv.X, cv.Y
    q = np.hypot(X - 13, Y - 13)
    v = 0.62 + 0.22 * (Y - 13) / 13 - 0.34 * np.exp(-np.clip(12.6 - q, 0, 13) / 2.2) + 0.3 * np.exp(-((X - 16.5) ** 2 + (Y - 18.5) ** 2) / 26)
    v += 0.05 * np.sin(X * 0.5 + np.sin(Y * 0.42) * 2.2)
    cv.put(ramp((0x2A3A4A, 0x5C7C94, 0x96B8CC, 0xCDE6F2, 0xFFFFFF), v, 14), cv.soft(q - 12.7) * 0.95)
    gui("hud_orb_liquid", cv)
    cv = Cv(n, n)
    X, Y = cv.X, cv.Y
    q, a = np.hypot(X - c, Y - c), np.arctan2(Y - c, X - c)
    glass = q - 12.8
    cv.put(0xFFFFFF, cv.soft(glass) * (0.34 * np.exp(-((q - 11.6) / 1.1) ** 2) * np.clip(np.cos(a + 2.35), 0, 1) ** 2))
    cv.fill(stroke(X, Y, [(c - 7.6 * math.cos(t), c - 7.6 * math.sin(t)) for t in np.linspace(0.35, 1.25, 10)], 0.6, 0.6, 2.1), 0xFFFFFF, 0.62)
    cv.fill(circle(X, Y, c - 9.2, c - 0.2, 0.8), 0xFFFFFF, 0.6)
    band = np.abs(q - 14.0) - 1.55
    leaves = np.full(X.shape, 1e9)
    for t in (-1, 1):  # две лавровые ветви обнимают стекло снизу
        for k, L in enumerate((6.4, 5.8, 5.0, 4.0)):
            deg = 90 + t * (15 + 23 * k)
            r = 14.6
            leaves = np.minimum(leaves, vesica(X, Y, c + r * math.cos(math.radians(deg)), c + r * math.sin(math.radians(deg)), L, 2.7, deg + 90 - t * 24))
    frame = np.minimum(band, leaves)
    cv.fill(frame - 0.45, BRASS[0])
    cv.relief(band + 0.1, BRASS, bevel=1.35, lo=0.12, hi=0.95, flat=0.5, spec=1.0)
    cv.fill(leaves - 0.35, BRASS[0], 0.9)
    cv.relief(leaves, BRASS, bevel=1.1, lo=0.2, hi=1.0, flat=0.62, spec=1.0)
    cv.fill(circle(X, Y, c, c + 15.0, 1.9), BRASS[0])
    cv.relief(circle(X, Y, c, c + 15.0, 1.5), WAX, bevel=1.5, lo=0.2, hi=1.0, flat=0.6, spec=1.3)
    gui("hud_orb", cv)

    # трубка-шкала: дно и стекло с латунными колпачками (nine-slice), заливка — отдельной полосой
    cv = Cv(48, 9)
    X, Y = cv.X, cv.Y
    tube = rrect(X, Y, 1.6, 1.2, 46.4, 7.8, 3.3)
    cv.fill(tube - 0.5, 0x05040A, 0.75)
    cv.put(ramp(NIGHT, 0.2 + 0.4 * Y / 9, 12), cv.soft(tube) * 0.9)
    gui("hud_vial_back", cv, border={"left": 8, "top": 0, "right": 8, "bottom": 0})
    cv = Cv(48, 9)
    X, Y = cv.X, cv.Y
    x = np.minimum(X, 48 - X)
    cv.fill(np.maximum(np.abs(Y - 2.75) - 0.42, 5.4 - x), 0xFFFFFF, 0.42)
    cap = np.maximum(rrect(x, Y, 0.4, 0.4, 12, 8.6, 3.0), x - 4.3 - 0.35 * np.cos((Y - 4.5) * 0.9))
    cv.fill(cap, BRASS[0])
    cv.relief(cap + 0.4, BRASS, bevel=1.4, lo=0.14, hi=1.0, flat=0.55, spec=0.9)
    gui("hud_vial", cv, border={"left": 8, "top": 0, "right": 8, "bottom": 0})
    cv = Cv(32, 5)
    X, Y = cv.X, cv.Y
    v = 0.82 - 0.5 * np.abs((Y - 1.7) / 3.4) ** 1.4 + 0.06 * np.sin(X * 2 * np.pi / 16 + np.sin(Y) * 1.4)
    cv.put(ramp((0x3A4A58, 0x7A96A8, 0xBCD8E4, 0xFFFFFF), v, 12), np.ones(X.shape))
    gui("hud_vial_fill", cv)

    # кольцо изучения: три дуги, по ним знаки и засечки; код заполняет его сектором по часовой стрелке
    cv = Cv(44, 44)
    X, Y = cv.X, cv.Y
    c = 22.0
    d = np.minimum(ring(X, Y, c, c, 20.6, 0.9), ring(X, Y, c, c, 14.2, 0.7))
    for j in range(24):
        t = 2 * math.pi * (j + 0.5) / 24
        if j % 3 != 1:
            d = np.minimum(d, circle(X, Y, c + 17.4 * math.cos(t), c + 17.4 * math.sin(t), 0.5))
    d = np.minimum(d, sign_belt(X, Y, c, 17.4, 5.2, 8, start=0.5))
    cv.put(0xFFFFFF, np.exp(-np.maximum(d, 0) / 0.8) * 0.3 * (np.hypot(X - c, Y - c) < 21.8))
    cv.fill(d, 0xFFFFFF, 1.0, 0.25)
    gui("hud_scan", cv)

    # гнёзда печатей
    for name, on in (("hud_socket", False), ("hud_socket_on", True)):
        cv = Cv(16, 16)
        X, Y = cv.X, cv.Y
        q = np.hypot(X - 8, Y - 8)
        cv.fill(q - 7.7, 0x07050C, 0.9)
        cv.relief(np.abs(q - 6.6) - 0.85, BRASS if on else (0x120E18, 0x262030, 0x403850, 0x5C5270, 0x7C7294, 0xA89EC0), bevel=0.85, lo=0.15, hi=1.0, flat=0.55, spec=0.9)
        well = q - 5.7
        v = 0.5 - 0.4 * edge2(X - 2.6, Y - 2.6, 1.6) + 0.22 * np.exp(-np.clip(-well, 0, 9) / 1.4) * (X + Y > 16)
        cv.put(ramp((0x1A0E04, 0x3A2008, 0x6A3E10, 0x9C6420) if on else NIGHT[:5], v, 12), cv.soft(well) * 0.95)
        gui(name, cv)
    cv = Cv(24, 24)
    q = np.hypot(cv.X - 12, cv.Y - 12)
    a = np.where(q > 7.4, np.exp(-(np.maximum(q - 7.4, 0) / 2.0) ** 1.5), 0)
    cv.put(ramp((0xC8861E, 0xF4C24A, 0xFFF2B8), a), a * 0.9)
    gui("hud_socket_glow", cv)

    # плашка под текст: полупрозрачная ночь в тонкой латунной нити
    cv = Cv(48, 20)
    X, Y = cv.X, cv.Y
    d = rrect(X, Y, 0.8, 0.8, 47.2, 19.2, 5.0)
    cv.put(ramp(NIGHT, 0.3 + 0.14 * (1 - Y / 20), 12), cv.soft(d) * 0.72)
    cv.fill(np.abs(d + 0.35) - 0.5, 0x05040A, 0.55)
    cv.put(ramp(BRASS, 0.62 - 0.3 * Y / 20, 10), cv.soft(np.abs(d + 0.75) - 0.28) * 0.85)
    gui("hud_plate", cv, border=8)


# ---------- частицы ----------

def gray(v):
    return ramp((0x000000, 0xFFFFFF), v)


def particles():
    # искра эссенции: капля света с бликом, сжимается и тает
    fr = []
    for r in (5.6, 4.4, 3.0, 1.7):
        cv = Cv(16, 16, 1)
        q = np.hypot(cv.X - 8, cv.Y - 8)
        core = cv.soft(q - r * 0.62, 0.6)
        halo = np.exp(-(q / (r * 0.95)) ** 2 * 1.4) * 0.75
        lit = 0.86 + 0.14 * np.exp(-((cv.X - 8 + r * 0.22) ** 2 + (cv.Y - 8 + r * 0.25) ** 2) / (r * r * 0.12))
        cv.put(gray(np.where(core > 0.3, lit, 0.88)), np.maximum(core, halo))
        fr.append(cv)
    particle("essence", fr, 12)

    # спора Скверны: рваный сгусток дыма с фиолетовым светом по краю, в конце распадается на хлопья
    rnd = np.random.default_rng(77)
    lobes = [(rnd.uniform(0, 2 * math.pi), rnd.uniform(1.4, 3.2), rnd.uniform(1.7, 3.0)) for _ in range(7)]
    fr = []
    for i in range(4):
        cv = Cv(16, 16, 1)
        d = np.full(cv.X.shape, 1e9)
        for j, (a, ro, r) in enumerate(lobes):
            a, ro, r = a + i * 0.35, ro * (1 + i * 0.28), r * (1 - i * 0.2)
            d = np.minimum(d, circle(cv.X, cv.Y, 8 + ro * math.cos(a), 8 + ro * math.sin(a), max(r, 0.6)))
        t = np.clip(-d / 2.4, 0, 1)
        lum = 0.62 - 0.5 * t + 0.28 * np.clip((16 - cv.X - cv.Y) / 12, -1, 1) * (1 - t)
        cv.put(VIOLET[2], np.exp(-np.maximum(d, 0) / 1.1) * 0.4)
        cv.put(ramp((0x14061E, 0x2E0E44, 0x5C1E84, 0x9A3CC8, 0xE088F8), lum, 9), cv.soft(d, 0.4))
        fr.append(cv)
    particle("corruption", fr, 12)

    # знаки: руна летит к устройству (6), знак отклика (8) — с мягким ореолом
    fr = []
    for name in ("moon", "spiral", "flame", "comet", "triskele", "rain"):
        cv = Cv(16, 16, 1)
        d = sign(cv.X, cv.Y, name, 8, 8, 14.5)
        cv.put(gray(0.92 + 0 * d), np.exp(-np.maximum(d, 0) / 0.9) * 0.3)
        cv.fill(d - 0.1, 0xFFFFFF, 1.0, 0.4)
        fr.append(cv)
    particle("rune", fr)
    fr = []
    for name in SIGNS:
        cv = Cv(32, 32, 1)
        d = sign(cv.X, cv.Y, name, 16, 16, 24)
        cv.put(gray(0.8 + 0 * d), np.exp(-np.maximum(d, 0) / 2.4) * 0.5)
        cv.fill(d - 0.1, 0xFFFFFF, 1.0, 0.5)
        fr.append(cv)
    particle("glyph", fr)

    # искра: круглый уголёк с жаром вокруг; вспышки на 2-м и 5-м кадре, к концу — точка (полёт вытягивает её в штрих кодом)
    fr = []
    for i, (r, h) in enumerate(((3.0, 0.75), (3.2, 1.0), (2.7, 0.62), (2.4, 0.55), (2.5, 0.8), (1.9, 0.45), (1.5, 0.35), (1.1, 0.25))):
        cv = Cv(16, 16, 1)
        q = np.hypot(cv.X - 8, cv.Y - 8)
        halo = np.exp(-(q / (r * 1.55)) ** 2) * h
        core = cv.soft(q - r * 0.72, 0.7)
        cv.put(gray(0.78 + 0.22 * np.exp(-(q / r) ** 2)), np.maximum(core, halo) * (q < 7.9))
        fr.append(cv)
    particle("spark", fr, 14)

    # ударная волна: гребень с тающим шлейфом внутрь, слегка неровный
    fr = []
    for i in range(4):  # 128 точек: волна растёт до десятков блоков, на 64 были видны ступени
        cv = Cv(64, 64, 2)
        q, a = np.hypot(cv.X - 32, cv.Y - 32), np.arctan2(cv.Y - 32, cv.X - 32)
        R = 26.8 + 0.16 * np.sin(a * 5 + i) + 0.1 * np.sin(a * 9 + 2 * i)
        w = 2.6 - i * 0.5
        crest = np.exp(-(np.where(q > R, (q - R) / (w * 0.62), (R - q) / (w * 1.5))) ** 2)
        wake = np.clip(q / R, 0, 1) ** 5 * (q < R) * (0.42 - i * 0.09)
        inner = np.exp(-((q - R * 0.8) / 1.3) ** 2) * (0.38 - 0.1 * i)
        al = np.maximum(np.maximum(crest * (0.86 + 0.14 * np.sin(a * 5 + 1 + i)), wake), inner)
        cv.put(gray(0.7 + 0.3 * crest), al)
        fr.append(cv)
    particle("ring", fr, 24)

    # клуб дыма: пышные доли со светом сверху; кадры — расползается и рвётся с краёв
    lobes = ((0, 1.0, 7.2), (-6.0, 2.6, 5.0), (5.8, 3.0, 4.8), (-3.4, -4.2, 5.4), (3.8, -3.4, 5.6), (0.2, 6.0, 5.0), (7.6, -1.6, 3.4), (-7.6, -1.4, 3.2))
    fr = []
    for i in range(8):
        cv = Cv(32, 32, 1)
        X, Y = cv.X, cv.Y
        z = np.zeros(X.shape)
        for (bx, by, r) in lobes:  # доли сливаются мягким максимумом: выпуклости есть, острых стыков нет
            g = 1 + 0.05 * i
            z = z + np.maximum(r * r - (X - 16 - bx * g) ** 2 - (Y - 16 - by * g) ** 2, 0) ** 1.75
        z = z ** (1 / 3.5)
        gy, gx = np.gradient(z, 1 / SS)
        inv = 1 / np.sqrt(gx * gx + gy * gy + 1.6)
        lam = np.clip((gx * 0.34 + gy * 0.56 + 0.8) * inv, 0, 1)
        holes = clouds(X, Y, 32, 4, ((2, 0.8), (3, 0.9), (4, 0.6))) * 0.5 + 0.5
        eat = np.clip((z / 7.5 + holes * 0.75 - 0.12 - i * 0.12) * 1.5, 0, 1) * np.clip(z / 3.2, 0, 1)
        cv.put(gray(0.52 + 0.48 * lam), eat * (1 - i * 0.05))
        fr.append(cv)
    particle("puff", fr, 16)

    # магический круг: кольца, пояс знаков, розетка из дуг и вихрь в середине; кадры доворачивают розетку навстречу
    fr = []
    for i in range(4):
        cv = Cv(128, 128, 1)
        X, Y = cv.X, cv.Y
        c = 64.0
        q = np.hypot(X - c, Y - c)
        lines = np.minimum(ring(X, Y, c, c, 61.2, 2.0), ring(X, Y, c, c, 57.2, 0.9))
        lines = np.minimum(lines, ring(X, Y, c, c, 41.6, 1.4))
        beads = np.full(X.shape, 1e9)
        for j in range(24):
            t = 2 * math.pi * (j + 0.5) / 24
            beads = np.minimum(beads, circle(X, Y, c + 59.2 * math.cos(t), c + 59.2 * math.sin(t), 0.95))
        belt = sign_belt(X, Y, c, 49.4, 13.0, 8, start=0.5 - i * 0.03)
        ros = np.maximum(rosette(X, Y, c, 41, 8, 1.0, phase=i * 11.25), 18.0 - q)
        whirl = np.full(X.shape, 1e9)
        for j in range(3):
            u, v = turn(X, Y, c, c, 120 * j + i * 30)
            whirl = np.minimum(whirl, stroke(u, v, spiral(c, c, 3.0, 15.0, 0, 0.55, 18), 3.0, 0.6))
        cv.put(0xFFFFFF, np.where((q > 42) & (q < 57), 0.1, 0) + np.where(q < 41, 0.05, 0))
        for d, k, soft in ((lines, 1.0, 1.7), (beads, 1.0, 0.9), (ros, 0.62, 1.2), (belt, 1.0, 1.8), (whirl, 0.95, 1.6)):
            cv.put(gray(0.9 + 0 * d), np.exp(-np.maximum(d, 0) / soft) * 0.4 * k)
            cv.fill(d, 0xFFFFFF, k, 0.5)
        cv.a = np.where(q > 63.6, 0, cv.a)
        fr.append(cv)
    particle("circle", fr)

    # вспышка (п. 4.126): большое пятно на несколько блоков — огонёк 16×16 на такой величине читался ступеньками
    y, x = np.mgrid[0:64, 0:64]
    d = np.clip(np.hypot(x - 31.5, y - 31.5) / 31, 0, 1)
    a = np.rint(255 * (0.62 * (1 - d * d) ** 3 + 0.38 * np.exp(-(d / 0.24) ** 2) * (1 - d))).astype("uint8")
    v = np.round(255 * np.sqrt(a / 255.0)).astype(np.uint8)  # сила поровну в цвете и в прозрачности, как у ореола (GenStrikeFx.halo)
    save(Image.fromarray(np.dstack([v] * 4), "RGBA"), "particle/flare_0")

    # рунный круг под устройством: свет аддитивный, яркость — в самом цвете
    cv = Cv(128, 128, 1)
    X, Y = cv.X, cv.Y
    c = 64.0
    q = np.hypot(X - c, Y - c)
    v = np.zeros(X.shape)
    items = [(ring(X, Y, c, c, 61.8, 1.7), 1.0), (ring(X, Y, c, c, 58.4, 0.7), 0.7), (ring(X, Y, c, c, 43.8, 1.1), 0.85),
             (sign_belt(X, Y, c, 51.1, 11.4, 12), 1.0), (np.maximum(rosette(X, Y, c, 43, 12, 0.8), 17.0 - q), 0.6), (ring(X, Y, c, c, 16.5, 1.0), 0.85)]
    for j in range(12):
        t = 2 * math.pi * (j + 0.5) / 12
        items.append((circle(X, Y, c + 51.1 * math.cos(t), c + 51.1 * math.sin(t), 1.0), 0.8))
    items.append((sign(X, Y, "triskele", c, c, 24), 0.9))
    for d, k in items:
        v = np.maximum(v, k * np.maximum(cv.soft(d, 0.5), 0.3 * np.exp(-np.maximum(d, 0) / 1.2)))
    v = np.maximum(v, np.where((q > 44) & (q < 58), 0.08, 0))
    v = np.where(q > 63.4, 0, v)
    cv.put(gray(v), np.ones(v.shape))
    img = np.array(cv.image())
    img[..., 3] = img[..., 0]
    img[img[..., 3] == 0] = 0
    save(Image.fromarray(img, "RGBA"), "fx/rune_circle")


def matter_particles():
    """Частицы вещества (п. 4.155) вместо ванильных: капля с лужицей, пузырь, лепесток, сердце, льдинка, осколок. Серые, цвет — из игры."""
    # капля студня или мёда: в полёте — тугой шарик с бликом (штрихом его тянет код), на полу — растекается и тает
    fr = []
    for r in (4.6, 4.2):
        cv = Cv(16, 16, 1)
        q = np.hypot(cv.X - 8, cv.Y - 8)
        cv.relief(q - r, (0x464646, 0x808080, 0xB2B2B2, 0xD6D6D6, 0xF6F6F6), bevel=r * 0.95, lo=0.25, hi=1.0, flat=0.6, spec=1.0, steps=0, gloss=22, alpha=0.94)
        glint = np.hypot((cv.X - 6.5) / 1.25, (cv.Y - 6.2) / 0.95)
        cv.put(0xFFFFFF, cv.soft(glint - 1, 0.35) * 0.95)
        fr.append(cv)
    blots = ((0, 0, 4.4), (-3.2, 1.2, 2.6), (3.0, -0.4, 2.9), (1.4, 2.6, 2.3), (-0.8, -2.4, 2.4), (5.2, 3.4, 0.75), (-5.0, -3.0, 0.7))
    for i, (g, a) in enumerate(((0.7, 0.94), (0.94, 0.9), (1.06, 0.78))):
        cv = Cv(16, 16, 1)
        f = np.zeros(cv.X.shape)
        for bx, by, r in blots:  # лужица сливается из капель мягко, без острых стыков
            f = f + np.exp(-(((cv.X - 8 - bx * g) ** 2 + (cv.Y - 8 - by * g) ** 2) / (r * r * 0.8)))
        d = (0.62 - f) * 3.4
        cv.relief(d, (0x5C5C5C, 0x8C8C8C, 0xB8B8B8, 0xD8D8D8, 0xF6F6F6), bevel=1.6, lo=0.3, hi=1.0, flat=0.6, spec=0.8, steps=0, alpha=a)
        fr.append(cv)
    particle("drop", fr, 14)

    # пузырь: тонкая плёнка с двумя бликами; последние три кадра — лопнул, разлетелись брызги
    fr = []
    for r in (5.4, 5.9):
        cv = Cv(16, 16, 1)
        X, Y = cv.X, cv.Y
        q = np.hypot(X - 8, Y - 8)
        side = 0.5 + 0.5 * np.clip((16 - X - Y) / 9, -1, 1)
        cv.put(gray(0.95 + 0 * q), np.clip(q / r, 0, 1) ** 3 * (q < r) * 0.3)
        cv.put(gray(0.72 + 0.28 * side), cv.soft(np.abs(q - r) - 0.42, 0.4) * (0.6 + 0.4 * side))
        bow = np.maximum(np.abs(q - r * 0.68) - 0.5, np.hypot(X - 4.7, Y - 4.7) - 2.3)
        cv.put(0xFFFFFF, cv.soft(bow, 0.35))
        cv.put(0xFFFFFF, cv.soft(np.hypot(X - 10.8, Y - 10.9) - 0.75, 0.4) * 0.6)
        fr.append(cv)
    for i, (ro, r, a) in enumerate(((6.0, 1.05, 1.0), (6.7, 0.8, 0.8), (7.1, 0.55, 0.5))):
        cv = Cv(16, 16, 1)
        d = np.full(cv.X.shape, 1e9)
        for j in range(7):
            t = 2 * math.pi * (j + 0.2 * math.sin(j * 5)) / 7 + 0.3
            k = ro * (0.86 + 0.14 * math.sin(j * 3.1))
            d = np.minimum(d, circle(cv.X, cv.Y, 8 + k * math.cos(t), 8 + k * math.sin(t), r * (0.75 + 0.4 * ((j * 3) % 4) / 3)))
        cv.fill(d, 0xFFFFFF, a, 0.4)
        fr.append(cv)
    particle("bubble", fr, 14)

    # лепестки и листочки: четыре изгиба одной дольки, жилка светлее, край в тени
    fr = []
    for bend, w, turn_ in ((0.0, 3.5, -35), (0.5, 3.1, 20), (-0.5, 2.9, 70), (0.4, 2.2, 115)):
        cv = Cv(16, 16, 1)
        u, v = turn(cv.X, cv.Y, 8, 8, turn_)
        u, v = u - 8, v - 8
        v = v - bend * (u * u / 14 - 0.8)
        L = 5.6
        half = w * np.sqrt(np.clip(1 - (u / L) ** 2, 0, 1)) * (0.82 + 0.3 * u / L)
        d = np.where(np.abs(u) < L, np.abs(v) - half, np.hypot(np.abs(u) - L, v))
        notch = np.hypot(u - L * 0.98, v) - 0.95  # выемка на конце — лепесток, а не капля
        d = np.maximum(d, -notch)
        lum = 0.74 + 0.2 * np.clip(-v / 3, -1, 1) + 0.16 * np.exp(-(v / 0.45) ** 2) * (u < 3.4) - 0.16 * np.exp(-np.clip(-d, 0, 9) / 0.7)
        cv.put(gray(np.clip(lum, 0, 1)), cv.soft(d, 0.3))
        fr.append(cv)
    particle("petal", fr, 10)

    # сердце: пухлая карамель с бликом; второй кадр чуть шире — бьётся
    fr = []
    for g in (1.0, 1.08):
        cv = Cv(16, 16, 1)
        x, y = np.abs(cv.X - 8) / (9.2 * g), (13.6 * 1.0 + (g - 1) * 5 - cv.Y) / (9.2 * g)
        a = np.hypot(x - 0.25, y - 0.75) - 0.35355
        t = 0.5 * np.maximum(x + y, 0)
        low = np.minimum(np.hypot(x, y - 1), np.hypot(x - t, y - t)) * np.sign(x - y)
        d = np.where(x + y > 1, a, low) * 9.2 * g
        cv.relief(d, (0x606060, 0x969696, 0xC4C4C4, 0xE2E2E2, 0xFAFAFA), bevel=3.0, lo=0.25, hi=1.0, flat=0.6, spec=0.9, steps=0, gloss=20)
        cv.put(0xFFFFFF, cv.soft(np.hypot((cv.X - 5.4) / 1.3, (cv.Y - 5.4) / 0.95) - 1, 0.4) * 0.9)
        fr.append(cv)
    particle("heart", fr, 14)

    # льдинки: шестигранная пластинка с лепестками-гранями, осколок-ромб и мелкая крупа
    fr = []
    for kind in range(4):
        cv = Cv(16, 16, 1)
        X, Y = cv.X - 8, cv.Y - 8
        q, a = np.hypot(X, Y), np.arctan2(Y, X)
        halo = np.exp(-(q / 4.6) ** 2) * 0.34
        if kind < 2:
            s = math.pi / 3
            f = np.abs((a + kind * 0.26 + s / 2) % s - s / 2)
            R = (4.9, 3.9)[kind] * (1 - 0.2 * np.clip(f / (s / 2), 0, 1))  # пластинка, а не звезда: лучи читались крестом
            d = q - R
            lum = 0.78 + 0.22 * np.cos(np.round((a + kind * 0.26) / s) * s + 2.2) * (q > 1.6)
        else:
            u, v = turn(cv.X, cv.Y, 8, 8, (24, -38)[kind - 2])
            u, v = u - 8, v - 8
            d = np.abs(u) * (1.0, 0.95)[kind - 2] + np.abs(v) * (0.42, 0.9)[kind - 2] - (2.1, 2.5)[kind - 2]
            lum = np.where(u + 0.25 * v < 0, 1.0, 0.72)
        cv.put(0xFFFFFF, halo)
        cv.put(gray(np.clip(lum, 0, 1)), cv.soft(d, 0.3) * 0.96)
        fr.append(cv)
    particle("flake", fr, 12)

    # осколки стекла и кристалла: неровные треугольники и клинья с двумя гранями и светлым ребром
    fr = []
    for pts, mid in ((((3, 11.6), (7.4, 2.4), (12.6, 9.4)), (8.2, 8.2)), (((2.6, 6.0), (11.8, 3.6), (9.0, 12.6), (5.2, 11.2)), (7.6, 7.6)),
                     (((6.2, 1.8), (9.8, 5.2), (8.6, 14.0)), (8.0, 6.4)), (((3.4, 8.8), (9.0, 4.0), (12.4, 6.2), (7.6, 11.4)), (8.4, 7.2))):
        cv = Cv(16, 16, 1)
        for j, (x0, y0) in enumerate(pts):
            x1, y1 = pts[(j + 1) % len(pts)]
            tri = ((x0, y0), (x1, y1), mid)
            d = np.full(cv.X.shape, -1e9)
            area = sum(tri[k][0] * tri[(k + 1) % 3][1] - tri[(k + 1) % 3][0] * tri[k][1] for k in range(3))
            for k in range(3):
                (ax, ay), (bx, by) = tri[k], tri[(k + 1) % 3]
                L = math.hypot(bx - ax, by - ay)
                d = np.maximum(d, -math.copysign(1, area) * ((bx - ax) * (cv.Y - ay) - (by - ay) * (cv.X - ax)) / L)
            nx, ny = (y1 - y0), -(x1 - x0)
            n = math.copysign(1, area) * (nx * -0.52 + ny * -0.62) / math.hypot(nx, ny)
            cv.put(gray(np.clip(0.72 + 0.3 * n + 0 * d, 0, 1)), cv.soft(d - 0.08, 0.2) * 0.9)
        fr.append(cv)
    particle("shard", fr, 10)


PARTS = {"paper": paper, "slots": slots, "nodes": nodes, "buttons": buttons, "ribbon": ribbon, "dividers": dividers, "arrow": arrow,
         "sketches": sketches, "hexes": hexes, "book": book, "bestiary": bestiary, "accessories": accessory_icons, "hud": hud, "particles": particles, "matter": matter_particles}


FAMILIARS = {  # поза, секунда, поворот, наклон камеры, высота кадра, низ, середина по ширине, спрятать
    "moon_lynx": ("idle", 0.0, 12, 6, 12.6, 6.4, 2.6, ()),
    "ether_moth": ("idle", 0.3, 18, 58, 27.0, -9.6, 0.7, ()),
    "mist_heron": ("idle", 0.0, 40, 6, 13.6, 16.6, 5.4, ("wing_r", "wing_l")),
    "frost_stag": ("idle", 0.0, 26, 6, 21.0, 17.5, 5.6, ("kit_saddle",)),
    "void_ray": ("hover", 0.0, 32, 52, 56.0, -23.0, -0.5, ("kit_harness",)),
}


def familiars(size=48, over=6):
    """Портреты фамильяров для медальона HUD и карточки (п. 4.121): сама модель существа, крупно голова. Нужны готовые
    geo, анимации и текстуры (GenArt → тени → GenGeo), поэтому запускается отдельно: python tools/GenUi.py familiars."""
    import pose_sheet as ps
    for name, (act, t, yaw, pitch, height, low, cx, hide) in FAMILIARS.items():
        g, an, tex, glow = ps.load(name)
        by, gone = {b["name"]: b for b in g["bones"]}, set()
        for b in g["bones"]:
            up = b
            while up is not None and up["name"] not in hide:
                up = by.get(up.get("parent"))
            if up is not None:
                gone.add(b["name"])
        rows = [r for r in ps.faces(g) if r[0] not in gone]
        im = np.asarray(ps.draw(g, rows, tex, glow, ps.pose(g, an, act, t), yaw, size * over, height, low, pitch, cx, True), float)
        cells = im.reshape(size, over, size, over, 4)
        cover = (cells[..., 3:] > 0).sum(axis=(1, 3))
        rgb_ = (cells[..., :3] * (cells[..., 3:] > 0)).sum(axis=(1, 3)) / np.maximum(cover, 1)
        on = cover[..., 0] >= over * over / 2
        near = np.zeros_like(on)
        near[1:] |= on[:-1]
        near[:-1] |= on[1:]
        near[:, 1:] |= on[:, :-1]
        near[:, :-1] |= on[:, 1:]
        rgb_[near & ~on] = (22, 16, 30)  # обводка: на тёмном гнезде серый зверь терялся
        out = np.dstack([rgb_, np.where(on | near, 255, 0)])
        save(Image.fromarray(np.rint(out).astype("uint8"), "RGBA"), f"gui/sprites/familiar_{name}")


def write(*only):
    """Нарисовать всё (или названные части PARTS); вернуть список сохранённых картинок (без textures/ и .png)."""
    SAVED.clear()
    for name, fn in PARTS.items():
        if not only or name in only:
            fn()
    return list(SAVED)


def sheet(out, scale=4, dark=False):
    """Контрольный лист: всё, что нарисовано, на пергаменте (GUI) и на ночном фоне (частицы, HUD)."""
    from PIL import ImageDraw
    W, x, y, row = 1800, 6, 6, 0
    o = Image.new("RGB", (W, 6000), (0x5A, 0x5E, 0x66))
    dr = ImageDraw.Draw(o)
    for p in SAVED:
        im = Image.open(RES / "textures" / (p + ".png")).convert("RGBA")
        s = scale if im.width <= 128 else 2 if im.width <= 260 else 1
        im = im.resize((im.width * s, im.height * s), Image.NEAREST)
        if x + im.width > W:
            x, y, row = 6, y + row + 14, 0
        night = p.startswith(("particle", "fx")) or "hud_" in p
        dr.rectangle((x, y + 10, x + im.width - 1, y + 9 + im.height), fill=(0x18, 0x1A, 0x26) if night else (0xDC, 0xCC, 0xA0))
        if "corruption" in p:
            dr.rectangle((x, y + 10, x + im.width - 1, y + 9 + im.height), fill=(0x60, 0x70, 0x60))
        o.paste(im, (x, y + 10), im)
        dr.text((x, y - 1), p.split("/")[-1], fill=(255, 255, 160))
        x += im.width + 8
        row = max(row, im.height)
    o.crop((0, 0, W, y + row + 20)).save(out)


if __name__ == "__main__":
    args = sys.argv[1:sys.argv.index("--sheet")] if "--sheet" in sys.argv else sys.argv[1:]
    if args == ["familiars"]:
        familiars()
    else:
        write(*args)
    print("GenUi:", len(SAVED), "картинок")
    if "--sheet" in sys.argv:
        sheet(sys.argv[sys.argv.index("--sheet") + 1])
