# -*- coding: utf-8 -*-
"""Значки предметов без 3D-модели (п. 4.117): материалы, склянки, свитки, ядра, медальоны.

    python tools/GenItems.py [имена ...] [--sheet лист.png]   (из папки mod)

Каждый значок — маленькая объёмная сцена из функций расстояния: луч на каждую точку, один свет сверху слева, тень и
затенение в щелях. Цвет не смешивается: яркость выбирает тон из палитры материала, поэтому пиксели остаются чёткими.
Порядок сборки: GenArt (сам вызывает write()) → GenIcons (блик поверх, --shiny). Полоса блика при отдельном запуске
накладывается здесь же."""
import math
import pathlib
import random
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))

RES = pathlib.Path("src/main/resources/assets/arcanum")
N, SS = 32, 3
LIGHT = np.array([-0.5, 0.66, 0.56]) / np.linalg.norm([-0.5, 0.66, 0.56])


# ---------- палитры ----------

def rgb(c):
    return np.array([(c >> 16) & 255, (c >> 8) & 255, c & 255], float)


def ramp(*stops):
    """Девять тонов из любого числа опорных: 0 — обводка, 1..8 — тело от тени к свету."""
    s = np.array([rgb(c) for c in stops])
    x = np.linspace(0, len(s) - 1, 9)
    return np.stack([np.interp(x, range(len(s)), s[:, k]) for k in range(3)], axis=1)


class Mat:
    """Материал. spec/gloss — блик, glow — собственный свет, trans — просвечивает со стороны, дальней от света,
    metal — отражает условное небо с тёмным горизонтом. fn(q, v, n) -> v или (v, номер палитры) правит яркость по месту."""

    def __init__(self, *pals, spec=0.35, gloss=18, glow=0.0, trans=0.0, metal=False, fn=None, amb=0.2):
        self.pals = [p if isinstance(p, np.ndarray) else ramp(*p) for p in pals]
        self.spec, self.gloss, self.glow, self.trans, self.metal, self.fn, self.amb = spec, gloss, glow, trans, metal, fn, amb


# ---------- повороты и формы ----------

def rot(rx=0, ry=0, rz=0):
    a, b, c = (math.radians(v) for v in (rx, ry, rz))
    X = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    Y = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    Z = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return Z @ X @ Y


class O:
    """Деталь: форма, материал и место в сцене."""

    def __init__(self, f, mat, pos=(0, 0, 0), r=(0, 0, 0), s=1.0):
        self.f, self.mat, self.pos, self.R, self.s = f, mat, np.array(pos, float), rot(*r), s

    def loc(self, P):
        return (P - self.pos) @ self.R / self.s

    def d(self, P):
        return self.f(self.loc(P)) * self.s


def ln(v):
    return np.sqrt((v * v).sum(axis=1))


def sphere(r):
    return lambda p: ln(p) - r


def ell(a, b, c):
    r = np.array([a, b, c], float)

    def f(p):
        k0, k1 = ln(p / r), ln(p / (r * r))
        return k0 * (k0 - 1) / np.maximum(k1, 1e-6)
    return f


def rbox(a, b, c, r=0.2):
    h = np.array([a, b, c], float) - r

    def f(p):
        q = np.abs(p) - h
        return ln(np.maximum(q, 0)) + np.minimum(q.max(axis=1), 0) - r
    return f


def cap(a, b, ra, rb=None):
    a, b, rb = np.array(a, float), np.array(b, float), ra if rb is None else rb
    ab = b - a

    def f(p):
        t = np.clip(((p - a) @ ab) / max(1e-9, ab @ ab), 0, 1)
        return (ln(p - a - t[:, None] * ab) - (ra + (rb - ra) * t)) * 0.9
    return f


def tube(pts, r0, r1=None):
    r1 = r0 if r1 is None else r1
    n = len(pts) - 1
    return union(*[cap(pts[i], pts[i + 1], r0 + (r1 - r0) * i / n, r0 + (r1 - r0) * (i + 1) / n) for i in range(n)])


def torus(R, r):
    """Кольцо в плоскости экрана (ось z)."""
    return lambda p: np.hypot(np.hypot(p[:, 0], p[:, 1]) - R, p[:, 2]) - r


def torus_y(R, r, sy=1.0):
    return lambda p: np.hypot(np.hypot(p[:, 0], p[:, 2]) - R, p[:, 1] / sy) - r


def lathe(prof, k=0.7):
    """Тело вращения вокруг y: prof — точки (y, радиус) снизу вверх."""
    ys, rs = np.array([a for a, _ in prof], float), np.array([b for _, b in prof], float)
    return lambda p: np.maximum((np.hypot(p[:, 0], p[:, 2]) - np.interp(p[:, 1], ys, rs)) * k,
                                np.maximum(p[:, 1] - ys[-1], ys[0] - p[:, 1]))


def cyl(r, h, e=0.2):
    """Цилиндр вдоль y, полувысота h, скруглённая кромка e."""
    def f(p):
        a, b = np.hypot(p[:, 0], p[:, 2]) - r + e, np.abs(p[:, 1]) - h + e
        return np.minimum(np.maximum(a, b), 0) + np.hypot(np.maximum(a, 0), np.maximum(b, 0)) - e
    return f


def hull(planes):
    """Выпуклое тело: (нормаль, расстояние)."""
    ns = np.array([np.array(n, float) / np.linalg.norm(n) for n, _ in planes])
    ds = np.array([d for _, d in planes], float)
    return lambda p: (p @ ns.T - ds).max(axis=1)


def crystal(n, r, h, tip, turn=0.0, back=None, off=0.0):
    """Гранёная призма вдоль y от 0 до h с пирамидой высотой tip; back — такая же пирамида снизу."""
    pl = []
    for i in range(n):
        a = math.radians(turn) + 2 * math.pi * i / n
        c, s = math.cos(a), math.sin(a)
        pl.append(((c, 0, s), r * (1 + off * math.cos(3 * a))))
        m = math.hypot(tip, r)
        pl.append(((c * tip / m, r / m, s * tip / m), (h * r) / m))
        if back:
            m = math.hypot(back, r)
            pl.append(((c * back / m, -r / m, s * back / m), 0.0))
    if not back:
        pl.append(((0, -1, 0), 0.0))
    return hull(pl)


def poly2(pts):
    """Знаковое расстояние до многоугольника на плоскости (x, y)."""
    v = np.array(pts, float)
    w = np.roll(v, -1, axis=0)

    def f(p):
        x = p[:, :2]
        d = np.full(len(x), 1e9)
        s = np.ones(len(x))
        for a, b in zip(v, w):
            e, q = b - a, x - a
            t = np.clip((q @ e) / max(1e-9, e @ e), 0, 1)
            d = np.minimum(d, ln(q - t[:, None] * e))
            c1, c2 = (a[1] > x[:, 1]) != (b[1] > x[:, 1]), None
            with np.errstate(divide="ignore", invalid="ignore"):
                xi = (b[0] - a[0]) * (x[:, 1] - a[1]) / (b[1] - a[1] if b[1] != a[1] else 1e-9) + a[0]
            s = np.where(c1 & (x[:, 0] < xi), -s, s)
        return s * d
    return f


def slab(d2, h, e=0.15):
    """Пластина толщиной 2h по контуру d2 со скруглённой кромкой."""
    def f(p):
        a, b = d2(p) + e, np.abs(p[:, 2]) - h + e
        return np.minimum(np.maximum(a, b), 0) + np.hypot(np.maximum(a, 0), np.maximum(b, 0)) - e
    return f


def puff(d2, h, w):
    """Выпуклая подушка по контуру: у края тонкая, к глубине w толщиной 2h."""
    def f(p):
        a = d2(p)
        u = 1 - np.clip(-a / w, 0, 1)
        z = h * np.sqrt(np.maximum(0, 1 - u * u))
        return np.where(a < 0, np.abs(p[:, 2]) - z, np.hypot(np.maximum(a, 0), p[:, 2])) * 0.55
    return f


def roof(d2, slope, top=9.0):
    """Двускатная огранка по контуру: рёбра сходятся к середине, грани плоские."""
    k = 1 / math.sqrt(1 + slope * slope)
    return lambda p: np.where(d2(p) < 0, np.maximum((np.abs(p[:, 2]) + slope * np.maximum(d2(p), -top)) * k, d2(p)), np.hypot(np.maximum(d2(p), 0), p[:, 2])) * 0.8


def union(*fs):
    return lambda p: np.min([f(p) for f in fs], axis=0)


def inter(*fs):
    return lambda p: np.max([f(p) for f in fs], axis=0)


def cut(a, *bs):
    return lambda p: np.max([a(p)] + [-b(p) for b in bs], axis=0)


def melt(k, *fs):
    """Слияние капель с перемычкой радиусом k."""
    def f(p):
        d = fs[0](p)
        for g in fs[1:]:
            e = g(p)
            h = np.clip(0.5 + 0.5 * (e - d) / k, 0, 1)
            d = e + (d - e) * h - k * h * (1 - h)
        return d
    return f


def at(f, pos=(0, 0, 0), r=(0, 0, 0), s=1.0):
    R, o = rot(*r), np.array(pos, float)
    return lambda p: f((p - o) @ R / s) * s


def wave(p, fr, seed=0.0):
    """Гладкий шум примерно −1..1."""
    x, y, z = (p[:, i] * fr for i in range(3))
    return (np.sin(x * 1.9 + seed) * np.cos(y * 1.7 + seed * 1.3) + np.sin(y * 2.3 + z * 1.6 + seed * 2.1) * 0.7
            + np.cos(z * 2.1 - x * 1.4 + seed * 0.7) * 0.6) / 1.9


def lumpy(f, amp, fr, seed=0.0):
    return lambda p: (f(p) - amp * wave(p, fr, seed)) * 0.75


def grain(p, cell, seed=0):
    """Случайное число 0..1 на ячейку."""
    q = np.floor(p / cell).astype(np.int64)
    h = (q[:, 0] * 73856093) ^ (q[:, 1] * 19349663) ^ (q[:, 2] * 83492791) ^ (seed * 2654435761)
    return ((h % 10007) + 10007) % 10007 / 10007.0


# ---------- рендер ----------

def march(objs, org, far=30.0):
    """Лучи вдоль −z. Возвращает расстояние (inf — мимо) и номер детали."""
    n = len(org)
    t, live, idx = np.zeros(n), np.arange(n), np.full(n, -1)
    for _ in range(110):
        P = org[live].copy()
        P[:, 2] -= t[live]
        ds = np.array([o.d(P) for o in objs])
        k = ds.argmin(axis=0)
        d = ds[k, np.arange(len(live))]
        hit = d < 0.012
        idx[live[hit]] = k[hit]
        t[live] += np.where(hit, 0, np.maximum(d, 0.012) * 0.85)
        live = live[~hit & (t[live] < far)]
        if not len(live):
            break
    t[idx < 0] = np.inf
    return t, idx


def field(objs, P):
    return np.min([o.d(P) for o in objs], axis=0)


def normals(objs, P):
    e = 0.02
    g = np.stack([field(objs, P + np.eye(3)[k] * e) - field(objs, P - np.eye(3)[k] * e) for k in range(3)], axis=1)
    return g / np.maximum(ln(g), 1e-9)[:, None]


def frame_of(objs, size, box):
    """Середина и масштаб, чтобы предмет занял size единиц из 16."""
    g = np.linspace(-14, 14, 113)
    xs, ys = np.meshgrid(g, g)
    org = np.stack([xs.ravel(), ys.ravel(), np.full(xs.size, 15.0)], axis=1)
    if box:
        x0, y0, x1, y1 = box
    else:
        _, idx = march(objs, org)
        q = org[idx >= 0]
        x0, y0, x1, y1 = q[:, 0].min(), q[:, 1].min(), q[:, 0].max(), q[:, 1].max()
    return (x0 + x1) / 2, (y0 + y1) / 2, max(x1 - x0, y1 - y0) / size


def env(r):
    """Условное небо для металла: свет сверху, тёмный горизонт, тёплый отсвет земли."""
    u = r @ np.array([-0.34, 0.9, 0.26])
    return np.where(u > 0.22, 0.62 + 0.42 * np.clip((u - 0.22) / 0.6, 0, 1), np.where(u > -0.06, 0.06 + 0.3 * np.abs(u - 0.02), 0.3 + 0.34 * np.clip(-u, 0, 1)))


def render(objs, size=14.6, box=None, dots=(), edge=1.1):
    """objs — детали. dots — готовые пиксели (X, Y, цвет) поверх. edge — перепад глубины, с которого дальняя деталь
    получает тёмную линию у границы. Возвращает RGBA 32×32."""
    cx, cy, k = frame_of(objs, size, box)
    M = N * SS
    c = (np.arange(M) + 0.5) / SS / 2 - 8
    xs, ys = np.meshgrid(c * k + cx, -c * k + cy)
    org = np.stack([xs.ravel(), ys.ravel(), np.full(xs.size, 15.0)], axis=1)
    t, idx = march(objs, org)
    hit = np.where(idx >= 0)[0]
    P = org[hit].copy()
    P[:, 2] -= t[hit]
    nn = normals(objs, P)
    diff = np.clip(nn @ LIGHT, 0, 1)
    ao = np.clip(field(objs, P + nn * 0.9 * k) / (0.9 * k), 0, 1) * 0.6 + np.clip(field(objs, P + nn * 2.2 * k) / (2.2 * k), 0, 1) * 0.4
    sh = np.ones(len(P))
    for step in (0.5, 0.9, 1.5, 2.3, 3.4):
        sh = np.minimum(sh, np.clip(field(objs, P + nn * 0.15 + LIGHT * step * k) / (step * k) * 4 + 0.35, 0, 1))
    refl = 2 * nn[:, 2:3] * nn - np.array([0, 0, 1.0])
    spec = np.clip(refl @ LIGHT, 0, 1)
    rgb_, sel, base = np.zeros((M * M, 3)), np.zeros(M * M, int), np.zeros((M * M, 3))
    for i, o in enumerate(objs):
        m = idx[hit] == i
        if not m.any():
            continue
        mt = o.mat
        v = mt.amb + 0.72 * diff[m] * (0.45 + 0.55 * sh[m])
        if mt.metal:
            v = 0.3 * v + 0.72 * env(refl[m]) * (0.6 + 0.4 * sh[m])
        v = v * (0.55 + 0.45 * ao[m])
        if mt.trans:
            v = v + mt.trans * np.clip(-(nn[m][:, :2] @ np.array([-0.6, 0.8])), 0, 1) * (0.4 + 0.6 * nn[m][:, 2])
        if mt.glow:
            v = np.maximum(v, mt.glow + 0.25 * diff[m] - 0.12 * (1 - nn[m][:, 2]))
        v = v + mt.spec * spec[m] ** mt.gloss
        s = np.zeros(m.sum(), int)
        if mt.fn:
            r = mt.fn(o.loc(P[m]), v, nn[m] @ o.R)
            v, s = r if isinstance(r, tuple) else (r, s)
        tone = np.clip(np.rint(1 + np.clip(v, 0, 1) * 7), 1, 8).astype(int)
        pal = np.stack(mt.pals)
        s = np.broadcast_to(np.asarray(s, int), tone.shape)
        rgb_[hit[m]] = pal[s, tone]
        base[hit[m]] = pal[s, 0]
    # пиксель — по большинству точек, цвет — у ближайшей к середине точки главной детали, без смешения
    out = np.zeros((N, N, 4), np.uint8)
    dep, own = np.full((N, N), np.inf), np.full((N, N), -1)
    dark = np.zeros((N, N, 3))
    I, D = idx.reshape(M, M), t.reshape(M, M)
    C, B = rgb_.reshape(M, M, 3), base.reshape(M, M, 3)
    order = sorted(((y, x) for y in range(SS) for x in range(SS)), key=lambda q: (q[0] - SS // 2) ** 2 + (q[1] - SS // 2) ** 2)
    for Y in range(N):
        for X in range(N):
            cell = I[Y * SS:Y * SS + SS, X * SS:X * SS + SS]
            on = cell[cell >= 0]
            if len(on) < SS * SS * 0.45:
                continue
            best = np.bincount(on).argmax()
            y, x = next((a, b) for a, b in order if cell[a, b] == best)
            y, x = Y * SS + y, X * SS + x
            out[Y, X] = (*np.rint(C[y, x]).astype(int), 255)
            dep[Y, X], own[Y, X], dark[Y, X] = D[y, x], best, B[y, x]
    src = out.copy()
    for Y in range(N):  # линия стыка: у дальней детали возле ближней
        for X in range(N):
            if own[Y, X] < 0:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                x, y = X + dx, Y + dy
                if 0 <= x < N and 0 <= y < N and own[y, x] >= 0 and dep[Y, X] - dep[y, x] > edge * k:
                    out[Y, X, :3] = np.rint(src[Y, X, :3] * 0.45 + dark[Y, X] * 0.55)
                    break
    for Y in range(N):  # обводка
        for X in range(N):
            if own[Y, X] >= 0:
                continue
            near = [dark[Y + dy, X + dx] for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)) if 0 <= X + dx < N and 0 <= Y + dy < N and own[Y + dy, X + dx] >= 0]
            if near:
                out[Y, X] = (*np.rint(min(near, key=lambda q: q.sum())).astype(int), 255)
    for X, Y, col in dots:
        out[Y, X] = (*rgb(col).astype(int), 255)
    return out


# ---------- палитры материалов ----------

GOLD = (0x3A2406, 0x7A4E0C, 0xB07C16, 0xE0AE28, 0xF8D860, 0xFFF8C8)
BRASS = (0x2A1C0A, 0x5A3E18, 0x8A6428, 0xB88A38, 0xE0B656, 0xFCE8A8)
STEEL = (0x161A26, 0x34405A, 0x56688A, 0x86A0C2, 0xBCD2EC, 0xF4FAFF)
SILVER = (0x1C222E, 0x465266, 0x7A8AA2, 0xAEBED2, 0xDCE6F2, 0xFFFFFF)
WOOD = (0x1C0E06, 0x3E2614, 0x5E3E22, 0x7E5832, 0xA07646, 0xC49A66)
CORK = (0x3A2410, 0x6A4624, 0x926638, 0xB4864E, 0xD0A66C, 0xE8C894)
PAPER = (0x5A4526, 0x94784C, 0xBCA272, 0xDCC898, 0xF0E2BC, 0xFCF6E0)
LINEN = (0x3E2E18, 0x7A6038, 0xA0835A, 0xC2A67A, 0xDCC49C, 0xF2E2C2)
STONE = (0x16141E, 0x2E2A3A, 0x484356, 0x676074, 0x8C8498, 0xB8B0C2)
LEAF = (0x0E2A12, 0x1E5222, 0x348032, 0x58AE46, 0x8CD868, 0xD0F8A0)
INK = (0x0C0A12, 0x14121C, 0x1E1A2A, 0x2A2638, 0x3C364E, 0x5A5272)
VIOLET = (0x1C0C34, 0x3A1C68, 0x5E36A0, 0x8A5CD0, 0xBC94F0, 0xF0E0FF)
CYAN = (0x0A2C44, 0x166082, 0x2C9AC0, 0x5CCDE8, 0xA8F0FA, 0xF4FFFF)

ICONS = {}


def icon(*names, shiny=False):
    """Регистрирует функцию значка. Одна функция может рисовать несколько имён (получает имя)."""
    def deco(fn):
        for n in names:
            ICONS[n] = (fn, n if len(names) > 1 else None, shiny)
        return fn
    return deco


# ---------- соли, ртуть, минералы ----------

@icon("salt")
def salt():
    m = Mat((0x54404A, 0xA08890, 0xCDB6B6, 0xE8D8D4, 0xF8F0EC, 0xFFFFFF), spec=0.35, gloss=8, amb=0.2)
    c = lambda s, pos, r: O(rbox(s, s, s, 0.05), m, pos, r)
    return dict(objs=[c(3.1, (-0.8, 1.6, 0), (30, 40, 0)), c(1.9, (4.2, -1.9, 1.4), (30, 20, 0)), c(1.8, (-4.7, -2.7, 1.8), (30, 62, 0)),
                      c(1.3, (0.5, -4.1, 4.0), (30, 34, 0)), c(1.0, (4.4, 2.6, 0.4), (30, 55, 0))], edge=0.8)


@icon("purifying_salt")
def purifying_salt():
    m = Mat((0x0E3448, 0x1E6884, 0x3C9EBC, 0x7CD2E2, 0xC4F4F8, 0xFFFFFF), spec=0.5, gloss=8, trans=0.15, amb=0.1)
    objs = []
    for x, z, h, r, tilt, turn in ((-0.4, 0, 9.6, 1.9, 4, 22), (3.0, 0.6, 7.0, 1.5, -30, 40), (-3.4, 0.5, 7.4, 1.55, 32, 20), (1.9, 2.4, 4.8, 1.25, -12, 30), (-1.9, 2.8, 4.0, 1.2, 14, 25)):
        objs.append(O(crystal(4, r, h, r * 1.5, turn), m, (x, -4.5, z), (12, 0, tilt)))
    return dict(objs=objs, edge=0.7)


@icon("quicksilver", shiny=True)
def quicksilver():
    m = Mat((0x20263A, 0x3E4A62, 0x76869E, 0xAAB8CC, 0xDCE6F2, 0xFFFFFF), metal=True, spec=0.7, gloss=26)
    pool = melt(1.5, at(ell(6.6, 1.9, 4.2), (0, -4.2, 0)), at(ell(3.5, 2.7, 3.0), (-1.2, -2.6, 0)), at(ell(1.2, 1.9, 1.2), (-0.9, 0.6, 0.2)))
    return dict(objs=[O(pool, m, (0, 0, 0), (10, 0, 0)), O(ell(1.75, 2.0, 1.75), m, (-0.7, 4.4, 0.4)), O(sphere(1.25), m, (4.3, 0.2, 1)), O(sphere(0.75), m, (3.0, 3.0, 1)), O(sphere(0.6), m, (-4.6, 0.6, 1))])


@icon("royal_jelly", shiny=True)
def royal_jelly():
    """Царское молочко: восковая чаша-маточник с наплывами, внутри перламутровый студень, капля через край."""
    wax = Mat((0x5E2E04, 0xA05C0C, 0xD0881C, 0xF0B038, 0xFFD46A, 0xFFF4C0), spec=0.35, gloss=10, trans=0.25, amb=0.2)
    jelly = Mat((0xB88A5C, 0xE8C69C, 0xF8E4C4, 0xFFF4E0, 0xFFFCF4, 0xFFFFFF), spec=0.8, gloss=16, trans=0.3, amb=0.34)
    six = lambda r: hull([((math.cos(math.radians(a)), -0.16, math.sin(math.radians(a))), r) for a in range(0, 360, 60)] + [((0, 1, 0), 3.0), ((0, -1, 0), 4.6)])
    cup = cut(six(5.3), at(six(4.35), (0, 2.2, 0)))
    top = inter(melt(1.2, at(ell(5.0, 1.5, 5.0), (0, 1.5, 0)), at(ell(2.0, 1.0, 1.7), (-1.2, 2.7, 0.4))), six(4.6))
    drip = melt(0.9, at(ell(1.2, 1.1, 1.2), (1.6, 2.7, 4.6)), at(ell(1.0, 1.9, 0.8), (1.7, 0.8, 5.6)), at(sphere(1.15), (1.75, -1.3, 5.2)))
    pose = (38, 16, -6)
    return dict(objs=[O(cup, wax, (0, 0, 0), pose), O(top, jelly, (0, 0, 0), pose), O(drip, jelly, (0, 0, 0), pose)], edge=0.9)


@icon("amber", shiny=True)
def amber():
    m = Mat((0x4E2202, 0x8E4206, 0xC0680C, 0xE8921A, 0xFFBE46, 0xFFF2B8), spec=0.7, gloss=10, trans=0.5, amb=0.16)
    f = hull([((0.9, 0.5, 0.5), 4.5), ((-0.8, 0.55, 0.45), 3.9), ((0.1, 1, 0.35), 5.3), ((-0.9, -0.5, 0.35), 4.6), ((0.7, -0.75, 0.4), 4.2), ((-0.15, -1, 0.4), 4.7),
              ((0.25, 0.3, 1), 3.3), ((-0.5, -0.2, 1), 3.4), ((0.4, -0.5, 1), 3.5), ((0, 0, -1), 3)])
    fly = ["..a...a..", "..wa.aw..", ".wwwbwww.", "..wwbww..", "...abb...", "..a.b.a.."]
    return dict(objs=[O(lambda p: f(p) - 0.3, m, (0, 0, 0), (0, 0, -14))], dots=marks(fly, 12, 13, {"a": 0x6A3006, "b": 0x351402, "w": 0xFFE6A0}))


@icon("raw_ash_iron")
def raw_ash_iron():
    ember = ramp(0x4A1204, 0x8A2408, 0xD0480C, 0xFF7A1E, 0xFFB04A, 0xFFE8A0)

    def fn(q, v, n):
        w = np.abs(wave(q, 0.62, 4.0))
        return np.where(w < 0.075, 0.78, v), np.where(w < 0.075, 1, 0)
    m = Mat((0x14101A, 0x2C2632, 0x463E4A, 0x665C66, 0x8C828A, 0xC0B6BC), ember, spec=0.3, fn=fn)
    f = inter(lumpy(melt(1.0, at(sphere(3.9), (-1.6, -0.8, 0)), at(sphere(3.2), (2.6, 1.0, 0)), at(sphere(2.3), (-2.4, 2.8, 0)), at(sphere(2.4), (2.4, -2.9, 0.6))), 0.4, 1.1, 1.0),
              hull([((0.6, 0.8, 0.3), 4.7), ((-0.9, 0.2, 0.4), 4.9), ((0.3, -0.9, 0.5), 4.6), ((0.2, 0.3, 1), 3.6)]))
    return dict(objs=[O(f, m)])


@icon("luminite", shiny=True)
def luminite():
    m = Mat((0x0A2A2C, 0x186058, 0x34A08E, 0x66D8BE, 0xAAFAE2, 0xF8FFFA), glow=0.34, spec=0.5, gloss=12, trans=0.4)
    f = lambda a, b, c, k: inter(ell(a, b, c), hull([((0.9, 0.35, 0.5), a * k), ((-0.8, 0.5, 0.5), a * k), ((0.1, 0.9, 0.5), b * k), ((-0.5, -0.7, 0.5), b * k * 0.95), ((0.6, -0.6, 0.6), b * k * 0.9), ((0, 0.1, 1), c * k)]))
    return dict(objs=[O(f(4.0, 5.4, 3.6, 0.82), m, (-1.5, 0.8, 0), (0, 0, 14)), O(f(2.5, 3.3, 2.4, 0.82), m, (3.9, -2.9, 1.6), (0, 20, -24)), O(f(1.5, 1.9, 1.5, 0.82), m, (-4.6, -4.2, 2), (0, 40, 40))])


@icon("prismatite", shiny=True)
def prismatite():
    a, b, c = ramp(0x4A1C5A, 0x90409A, 0xD070C8, 0xF4A0E0, 0xFFD0F4, 0xFFFFFF), ramp(0x2C2468, 0x5A4AB0, 0x8E80E0, 0xBCB2FA, 0xE2DCFF, 0xFFFFFF), ramp(0x123E6A, 0x2C78B4, 0x58B0E4, 0x92DAF8, 0xCCF4FF, 0xFFFFFF)

    def fn(q, v, n):
        u = q[:, 1] / 11 + 0.16 * n[:, 0]
        return v, np.where(u < 0.36, 0, np.where(u < 0.66, 1, 2))
    m = Mat(a, b, c, spec=0.7, gloss=9, trans=0.3, amb=0.3, fn=fn)
    return dict(objs=[O(crystal(6, 2.3, 11.6, 3.4, 12), m, (-4.0, -4.6, 0), (8, 0, -40)), O(crystal(6, 1.4, 5.8, 2.0, 30), m, (-3.4, -4.4, 1.6), (8, 0, 8)), O(crystal(6, 1.25, 5.2, 1.9, 0), m, (-3.2, -4.8, 1.8), (8, 0, -78))])


@icon("storm_quartz", shiny=True)
def storm_quartz():
    y = ramp(0x6A5010, 0xB08A1C, 0xE8C83A, 0xFFEE80, 0xFFFBD0, 0xFFFFFF)

    def fn(q, v, n):
        z = np.abs(q[:, 0] + 0.5 * np.sin(q[:, 1] * 1.5) + 0.25 * np.sign(np.sin(q[:, 1] * 2.2)))
        k = (z < 0.24) & (q[:, 1] > 1.2) & (q[:, 1] < 6.6)
        return np.where(k, 0.85, v), np.where(k, 1, 0)
    pal = (0x222E52, 0x5468A4, 0x8CA6DC, 0xBED2F6, 0xE4EEFF, 0xFFFFFF)
    m, bolt = Mat(pal, spec=0.6, gloss=9, trans=0.3, amb=0.3), Mat(pal, y, spec=0.6, gloss=9, trans=0.3, amb=0.3, fn=fn)
    return dict(objs=[O(crystal(6, 2.3, 10.6, 3.0, 0), bolt, (0, -5, 0), (8, 0, 2)), O(crystal(6, 1.6, 6.8, 2.2, 20), m, (-1.7, -5, 1.0), (8, 0, 34)), O(crystal(6, 1.5, 6.2, 2.2, 10), m, (1.7, -5, 1.2), (8, 0, -36)),
                      O(crystal(6, 1.1, 3.6, 1.5, 0), m, (0.4, -5.2, 2.6), (14, 0, -10))])


@icon("essence_crystal", shiny=True)
def essence_crystal():
    # Серый: цвет даёт стихия (tintindex), в правом нижнем углу её знак — главный кристалл стоит левее
    m = Mat((0x34343A, 0x76767C, 0xA6A6AC, 0xD0D0D6, 0xF2F2F6, 0xFFFFFF), spec=0.6, gloss=10, trans=0.25, amb=0.16)
    return dict(objs=[O(crystal(6, 2.5, 10.4, 3.4, 12), m, (-0.6, -5, 0), (10, 0, 3)), O(crystal(6, 1.7, 6.6, 2.4, 25), m, (-2.6, -5, 1.0), (10, 0, 32)), O(crystal(6, 1.8, 6.8, 2.4, 5), m, (1.4, -5, 0.8), (10, 0, -34)),
                      O(crystal(6, 1.3, 3.8, 1.8, 0), m, (-0.9, -5.2, 2.8), (16, 0, 10))], edge=0.6)


@icon("blightglass_shard", shiny=True)
def blightglass_shard():
    m = Mat((0x1E0626, 0x4A1258, 0x86289A, 0xC454CC, 0xF09AF0, 0xFFE6FF), spec=0.8, gloss=12, trans=0.45, amb=0.18)
    claw = [(-4.6, -5.4), (-1.2, -5.8), (2.6, -3.0), (4.6, 1.2), (4.9, 6.4), (3.0, 3.2), (0.4, 0.6), (-2.6, -0.6), (-5.2, -1.6)]
    chip = [(2.8, -6.2), (5.4, -5.2), (4.4, -3.2)]
    return dict(objs=[O(roof(poly2(claw), 0.75), m, (0, 0, 0), (0, -14, 0)), O(roof(poly2(chip), 0.7), m, (0.6, 0, 0.6))])


@icon("corruption_slag")
def corruption_slag():
    hot = ramp(0x3A0A4A, 0x7A1C92, 0xB83AD0, 0xE870F8, 0xFFB0FF, 0xFFF0FF)

    def fn(q, v, n):
        w = np.abs(wave(q, 0.55, 1.4))
        return np.where(w < 0.08, 0.72, v * 0.95), np.where(w < 0.08, 1, 0)
    m = Mat((0x120818, 0x281230, 0x42204C, 0x5E346A, 0x82528E, 0xB48ABC), hot, spec=0.45, gloss=10, fn=fn)
    body = lumpy(melt(1.2, at(ell(4.9, 3.6, 3.6), (0, -1.6, 0)), at(sphere(2.9), (-1.9, 1.4, 0)), at(sphere(2.3), (2.4, 0.9, 0.4))), 0.35, 1.2, 3.0)
    pits = [at(sphere(r), p) for r, p in ((0.95, (-2.2, 2.2, 2.9)), (0.8, (2.9, -1.4, 3.2)), (0.7, (0.4, -3.0, 3.5)))]
    return dict(objs=[O(cut(body, *pits), m), O(ell(1.5, 1.1, 1.3), m, (4.9, -4.2, 1.2))])


# ---------- осколки стихий: у каждой своя форма, как у друз ----------

@icon("ignis_shard", shiny=True)
def ignis_shard():
    m = Mat((0x4A0E06, 0x941E0A, 0xD84412, 0xFF7C26, 0xFFBE5A, 0xFFF6C8), spec=0.6, gloss=10, trans=0.45, glow=0.2)
    f1 = [(-1.8, -6.0), (1.4, -5.6), (3.2, -2.2), (2.2, 0.8), (3.0, 3.2), (1.6, 6.6), (0.6, 3.0), (-1.4, 1.0), (-3.0, -2.4)]
    f2 = [(2.4, -6.0), (4.6, -4.8), (5.0, -2.0), (4.4, 0.4), (3.2, -2.6)]
    return dict(objs=[O(roof(poly2(f1), 0.8), m, (0, 0, 0), (0, 0, -14)), O(roof(poly2(f2), 0.8), m, (0.4, 0.2, 0.5), (0, 0, -8))])


@icon("aqua_shard", shiny=True)
def aqua_shard():
    m = Mat((0x0A2450, 0x164C96, 0x2C82D0, 0x5CB6F0, 0xA6E2FF, 0xF6FFFF), spec=0.9, gloss=16, trans=0.55)
    f = lambda k: inter(lathe([(-5.2, 0.2), (-4.4, 2.2), (-2.6, 3.4), (-0.6, 3.5), (1.6, 2.5), (3.8, 1.2), (6.4, 0.1)], 0.6), crystal(7, 3.2, 14, 6, 12, off=0.03) if k else sphere(9))
    return dict(objs=[O(f(0), m, (-0.6, 0, 0), (10, 0, -20)), O(sphere(1.35), m, (3.4, -4.6, 1.4)), O(sphere(0.8), m, (5.2, -2.6, 1))])


@icon("terra_shard", shiny=True)
def terra_shard():
    m = Mat((0x16240A, 0x33501A, 0x55802A, 0x82AE40, 0xB6DA6E, 0xF0FFC0), spec=0.4, gloss=8, trans=0.15, amb=0.16)
    chip = lambda a, b, c: inter(rbox(a, b, c, 0.05), hull([((1, 0.8, 1), a * 1.42), ((-1, 1, 0.6), a * 1.36), ((0.3, -1, 1), a * 1.5)]))
    return dict(objs=[O(chip(3.3, 3.9, 3.0), m, (-0.8, 0.8, 0), (20, 34, -14)), O(chip(1.9, 1.9, 1.9), m, (3.7, -3.4, 2.4), (30, 24, 14)), O(chip(1.2, 1.2, 1.2), m, (-4.4, -4.4, 2.0), (24, 50, 8))], edge=0.8)


@icon("ventus_shard", shiny=True)
def ventus_shard():
    m = Mat((0x4A4420, 0x8E8648, 0xC2BA78, 0xE6E0A8, 0xFAF8D4, 0xFFFFFF), spec=0.6, gloss=8, trans=0.35, amb=0.3)
    nd = lambda h, r, pos, a: O(crystal(4, r, h, h * 0.62, 30, back=h * 0.18), m, pos, (6, 0, a))
    return dict(objs=[nd(13.4, 1.6, (-3.6, -5.2, 0), -34), nd(8.8, 1.15, (-4.2, -3.2, 1.2), -14), nd(7.8, 1.05, (-1.6, -5.6, 1.4), -56)])


@icon("ordo_shard", shiny=True)
def ordo_shard():
    m = Mat((0x3C3C56, 0x7A7AA0, 0xAEAED0, 0xD6D6EE, 0xF2F2FF, 0xFFFFFF), spec=0.6, gloss=9, trans=0.3, amb=0.3)
    return dict(objs=[O(crystal(6, 2.7, 12.4, 3.6, 0, back=3.6), m, (0, -6.2, 0), (10, 0, 0)), O(crystal(6, 1.15, 5.6, 1.7, 0, back=1.7), m, (-4.3, -3.6, 0.6), (10, 0, 0)), O(crystal(6, 1.15, 5.6, 1.7, 0, back=1.7), m, (4.3, -3.6, 0.6), (10, 0, 0))])


@icon("chaos_shard", shiny=True)
def chaos_shard():
    m = Mat((0x0C0818, 0x261A40, 0x443068, 0x6C4E9C, 0xA684D8, 0xECDCFF), spec=0.8, gloss=9, trans=0.3, amb=0.12)
    f1 = [(-4.4, -5.6), (-1.6, -5.8), (1.4, -3.2), (0.8, -1.2), (4.0, 1.0), (2.8, 2.2), (5.4, 6.4), (0.6, 3.6), (1.2, 2.0), (-2.6, 0.2), (-1.8, -1.6), (-4.8, -3.0)]
    f2 = [(2.2, -6.0), (5.2, -5.2), (4.4, -2.0), (3.0, -3.8)]
    return dict(objs=[O(roof(poly2(f1), 0.95), m), O(roof(poly2(f2), 0.9), m, (0.4, 0, 0.4))])


@icon("silent_shard", shiny=True)
def silent_shard():
    m = Mat((0x08080C, 0x1C1C24, 0x363640, 0x565662, 0x8A8A98, 0xDCDCE8), spec=0.9, gloss=14, amb=0.1)
    f1 = [(-3.6, -5.8), (0.6, -6.2), (3.8, -2.4), (3.4, 2.6), (0.6, 6.4), (-2.2, 3.4), (-4.0, -1.0)]
    return dict(objs=[O(cut(roof(poly2(f1), 0.6), at(sphere(3.2), (5.4, -5.6, 1.5)), at(sphere(2.6), (-5.4, 4.4, 1.6))), m, (0, 0, 0), (0, 12, -16)), O(roof(poly2([(2.6, -6.2), (5.2, -5.6), (5.0, -3.4), (3.6, -4.0)]), 0.8), m, (0.3, 0.2, 0.5))])


# ---------- порошки и слитки ----------

DUSTS = {"insight_dust": (0x1E1042, 0x432684, 0x6E48C0, 0x9C74E8, 0xCCAEFA, 0xF6ECFF), "silent_dust": (0x121218, 0x26262E, 0x40404A, 0x5E5E6A, 0x868694, 0xBCBCCA),
         "void_dust": (0x100616, 0x34123E, 0x5E246A, 0x8C429A, 0xC078CC, 0xF6CCFA)}


@icon("insight_dust", "silent_dust", "void_dust", shiny=True)
def dusts(name):
    def fn(q, v, n):
        g = grain(q, 0.5, 5)
        return v + (g - 0.5) * 0.24 + (g > 0.94) * 0.35
    m = Mat(DUSTS[name], spec=0.1, fn=fn, amb=0.26)
    heap = {"insight_dust": [(-3, 7.2), (-2.4, 6.4), (-0.6, 4.2), (1.4, 2.0), (2.6, 0.8), (3.0, 0.1)],
            "silent_dust": [(-3, 7.4), (-2.3, 6.8), (-0.8, 5.2), (0.6, 3.6), (1.2, 2.4), (1.4, 0.1)],
            "void_dust": [(-3, 6.8), (-2.4, 6.2), (-1.0, 4.4), (0.8, 2.6), (2.0, 1.5), (2.4, 0.1)]}[name]
    objs = [O(lumpy(lathe(heap, 0.6), 0.22, 0.9, 3.0), m, (0, -2.6, 0), (24, 20, 0))]
    dots = ()
    if name == "insight_dust":
        g = Mat(CYAN, glow=0.75)
        objs += [O(crystal(4, 0.62, 2.2, 1.1, 0, back=1.1), g, p, (0, 0, a)) for p, a in (((-3.6, 3.0, 2), 14), ((1.2, 4.6, 2), -10), ((4.6, 1.6, 2), 20))]
    elif name == "void_dust":
        g = Mat(DUSTS[name], glow=0.4, trans=0.3)
        objs += [O(inter(rbox(s, s, s, 0.05), hull([((1, 1, 1), s * 1.3)])), g, p, (30, a, a)) for s, p, a in ((0.95, (-2.4, 3.0, 2), 20), (0.7, (2.0, 4.6, 2), 50), (0.5, (4.4, 2.4, 2), 10), (0.45, (-0.2, 5.8, 2), 35))]
    else:
        objs[0] = O(cut(objs[0].f, at(ell(2.3, 1.1, 2.0), (0.3, 1.5, 0))), m, (0, -1.6, 0), (30, 20, 0))
    return dict(objs=objs, dots=dots)


INGOTS = {"ether_steel_ingot": (STEEL, 0x7FE0FF), "starsilver_ingot": (SILVER, 0x8CB4F0), "void_matter_ingot": (VIOLET, 0xE890FF), "ash_iron_ingot": ((0x100C14, 0x2A2430, 0x443C48, 0x645A66, 0x8E848C, 0xC8BEC4), 0xFF8A3A)}


@icon("ether_steel_ingot", "starsilver_ingot", "void_matter_ingot", "ash_iron_ingot", shiny=True)
def ingot(name):
    pal, acc = INGOTS[name]
    a = rgb(acc)
    ac = np.stack([a * k for k in (0.25, 0.4, 0.55, 0.75, 0.9, 1.0)] + [a * (1 - k) + 255 * k for k in (0.25, 0.5, 0.75)])

    def fn(q, v, n):
        top = n[:, 1] > 0.8
        x, z = q[:, 0], q[:, 2]
        if name == "starsilver_ingot":
            k = (np.hypot(x, z) < 1.75) & (np.hypot(x - 0.8, z + 0.3) > 1.5)
        elif name == "ether_steel_ingot":
            k = (np.abs(np.abs(x) - 1.6 * np.cos(z * 0.8)) < 0.34) & (np.abs(z) < 1.7)
        elif name == "void_matter_ingot":
            r, th = np.hypot(x, z), np.arctan2(z, x)
            k = (np.abs(((r - 0.32 * th) % 2.0) - 1.0) < 0.3) & (r < 1.9)
        else:
            k = np.abs(z - 0.7 * np.sin(x * 1.1) + 0.3 * np.sin(x * 2.7)) < 0.26
        return np.where(top & k, 0.7, v), np.where(top & k, 1, 0)
    m = Mat(ramp(*pal), ac, spec=0.45, gloss=10, fn=fn, amb=0.24)
    f = hull([((0, 1, 0), 1.9), ((0, -1, 0), 1.9), ((1, 0.36, 0), 5.4), ((-1, 0.36, 0), 5.4), ((0, 0.36, 1), 2.75), ((0, 0.36, -1), 2.75)])
    return dict(objs=[O(lambda p: f(p) - 0.12, m, (0, 0, 0), (38, 34, 0))], size=14.8)


# ---------- шкуры, рога, узел ----------

def mirror(half):
    return half + [(-x, y) for x, y in reversed(half) if abs(x) > 1e-6]


def furry(d2, amp, freq, seed=0.0):
    """Контур с прядями: край волнится зубцами."""
    def f(p):
        th = np.arctan2(p[:, 1], p[:, 0]) * freq + 1.3 * np.sin(np.hypot(p[:, 0], p[:, 1]) * 0.9 + seed)
        return d2(p) + amp * (np.abs(((th / math.pi) % 2) - 1) - 0.5)
    return f


def pelt(half, fur, spots, amp, tail=None, ridge=0.7, claws=None, tilt=-8):
    """Распластанная шкура: контур с прядями, тёмная полоса по хребту, пятна, хвост и когти."""
    def fn(q, v, n):
        x, y = q[:, 0], q[:, 1]
        k = np.zeros(len(q), bool)
        for sx, sy, r in spots:
            k |= np.hypot(np.abs(x) - sx, y - sy) < r
        k |= (np.abs(x) < ridge + 0.22 * np.sin(y * 2.2)) & (np.abs(y - 0.6) < 4.8)
        flow = 0.07 * np.sin(np.abs(x) * 2.6 + y * 3.4 + 0.8 * np.sin(y * 1.3))
        return v + flow, np.where(k, 1, 0)
    R = (0, 0, tilt)
    objs = [O(puff(furry(poly2(mirror(half)), amp, 24), 1.7, 2.4), Mat(*fur, spec=0.0, amb=0.3, fn=fn), (0, 0, 0), R)]
    if tail is not None:
        objs.append(O(cap((0, -4.0, 0.3), (0.5, -7.6, 0.3), 1.1, 0.95), Mat(fur[0], tail, spec=0.0, amb=0.3, fn=lambda q, v, n: (v, np.where(q[:, 1] < -6.2, 1, 0))), (0, 0, 0), R))
    if claws:
        nail = Mat((0x3A2E22, 0x9A8C74, 0xD0C4A8, 0xF0E8D2, 0xFFFFFF, 0xFFFFFF))
        for x, y, a in claws:
            for g in (-1, 1):
                for d in (-0.62, 0.62):
                    ca, sa = math.cos(math.radians(a)), math.sin(math.radians(a))
                    bx, by = x - sa * d, y + ca * d
                    objs.append(O(cap((g * bx, by, 0.5), (g * (bx + ca * 1.3), by + sa * 1.3, 0.4), 0.42, 0.15), nail, (0, 0, 0), R))
    return dict(objs=objs)


@icon("lynx_pelt")
def lynx_pelt():
    half = [(0, 6.6), (1.9, 7.0), (2.8, 5.6), (4.6, 6.0), (6.4, 6.6), (7.2, 5.4), (6.0, 3.9), (4.4, 2.6), (3.9, 0.6), (4.2, -1.4), (5.8, -3.0), (7.2, -4.4), (6.6, -5.8), (4.6, -5.4), (2.8, -4.4), (1.2, -4.8), (0, -4.8)]
    fur = (ramp(0x45424E, 0x7E7A88, 0xACA8B2, 0xD2CED2, 0xF0ECEA, 0xFFFFFF), ramp(0x2C2E3C, 0x444858, 0x606478, 0x7C8094, 0x9A9EB0, 0xBCC0CE))
    return pelt(half, fur, [(2.3, 3.4, 0.55), (2.6, 0.8, 0.55), (2.6, -2.0, 0.55), (5.0, 4.9, 0.5), (5.2, -4.0, 0.5)], 0.45, ramp(0x0A0A10, 0x16161E, 0x24242E, 0x363642, 0x4E4E5C, 0x6A6A7A))


@icon("bruin_fur")
def bruin_fur():
    half = [(0, 6.8), (1.6, 6.6), (2.4, 5.4), (4.2, 5.6), (6.0, 6.2), (7.3, 5.2), (7.0, 3.6), (5.4, 2.4), (5.2, 0.4), (5.3, -1.8), (6.6, -3.2), (7.4, -4.8), (6.4, -6.2), (4.4, -6.0), (2.8, -5.0), (1.2, -5.6), (0, -5.4)]
    fur = (ramp(0x2A1406, 0x6A3A0E, 0xA06A1A, 0xCE942E, 0xF0C258, 0xFFECB0), ramp(0x1E0E04, 0x46240A, 0x6C3C10, 0x90561A, 0xB47A2C, 0xD8A450))
    return pelt(half, fur, [], 0.8, None, 1.25, [(6.7, 5.0, 28), (6.5, -5.2, -38)], 8)


@icon("frost_antler", shiny=True)
def frost_antler():
    ice = ramp(0x1C4A78, 0x3A84BC, 0x70BEE8, 0xAEE8FF, 0xE2FBFF, 0xFFFFFF)

    def fn(q, v, n):
        k = q[:, 1] + 0.35 * q[:, 0] + 0.5 * np.sin(q[:, 0] * 2.4)
        return v + 0.07 * np.sin(q[:, 1] * 4 + q[:, 0] * 3), np.where(k > 3.3, 1, 0)
    m = Mat((0x3A3028, 0x70604E, 0x9C8A72, 0xC2B296, 0xE2D6BE, 0xFAF4E4), ice, spec=0.3, fn=fn, amb=0.24)
    beam = [(-4.6, -6.2, 0), (-3.4, -3.8, 0.4), (-1.6, -1.6, 0.6), (0.8, 0.2, 0.4), (2.6, 2.4, 0), (3.2, 5.2, -0.4), (2.6, 7.4, -0.6)]
    f = union(tube(beam, 1.15, 0.3), tube([(-2.4, -2.6, 0.5), (-4.0, 0.2, 0.9), (-4.2, 3.0, 0.8)], 0.8, 0.22), tube([(-0.4, -0.8, 0.5), (-1.2, 2.2, 0.8), (-0.9, 5.4, 0.6)], 0.78, 0.22),
              tube([(1.6, 1.0, 0.3), (4.4, 1.8, 0.6), (6.4, 4.0, 0.4)], 0.75, 0.2), at(ell(1.7, 0.75, 1.7), (-4.7, -6.0, 0), (0, 0, -35)))
    return dict(objs=[O(f, m)])


# --- Кулон Узы и упряжь ската (п. 4.121). Камень кулона — отдельным слоем: его красит игра в цвет зверя ---

def charm_scene(gem=None):
    """Плетёный шнурок, золотая петля, оправа-слеза с лапками; gem — палитра камня (None — пустая оправа)."""
    # шнурок шире кулона — ожерелье; узкая петля читалась ручкой сумки
    ring = [(math.sin(math.radians(a)) * 6.3, 4.6 + math.cos(math.radians(a)) * 4.1 - (0.9 if a in (160, 200) else 0), -0.6) for a in range(-160, 161, 20)]
    cord = tube([(0, 0.6, 0)] + ring + [(0, 0.6, 0)], 0.5)
    leather = Mat((0x2A1810, 0x4A2C1C, 0x6E442C, 0x92603E, 0xB48258, 0xD4AA80), fn=lambda q, v, n: v + 0.16 * np.sign(np.sin((q[:, 0] * 1.2 + q[:, 1]) * 3.4)))
    gold = Mat(GOLD, metal=True, spec=0.6, gloss=18)
    shape = lambda k, d: melt(1.4, at(ell(4.1 * k, 4.0 * k, d), (0, -2.6, 0)), at(ell(1.9 * k, 2.6 * k, d * 0.8), (0, 0.9, 0)))
    D = (0, -2.9, 0)
    objs = [O(cord, leather), O(torus(1.0, 0.42), gold, (0, 0.7, 0.6)), O(cut(shape(1.18, 1.9), at(shape(0.9, 4.0), (0, 0, 1.6))), gold, D)]
    for a in (40, 140, 220, 320):  # лапки оправы
        t = math.radians(a)
        objs.append(O(cap((math.cos(t) * 4.3, -2.6 + math.sin(t) * 4.2, 0.9), (math.cos(t) * 3.1, -2.6 + math.sin(t) * 3.0, 2.0), 0.55, 0.3), gold, D))
    if gem:
        # грани: светлая площадка сверху слева, тёмный низ — плоская заливка читалась эмалью
        def facet(q, v, n):
            f = q[:, 1] + 2.6 - 0.7 * q[:, 0]
            return v + np.where(f > 1.6, 0.2, np.where(f < -1.7, -0.2, 0.0)) + np.where(np.hypot(q[:, 0] + 1.2, q[:, 1] + 1.4) < 0.75, 0.6, 0.0)
        objs.append(O(shape(0.92, 1.9), Mat(gem, spec=0.4, gloss=14, trans=0.35, amb=0.14, fn=facet), (0, -2.9, 0.35)))
    else:
        objs.append(O(shape(0.96, 0.6), Mat((0x0A0810, 0x14101C, 0x201A2C, 0x2C2440, 0x3A3052, 0x4A3E66)), (0, -2.9, -0.3)))
    return objs


CHARM_BOX = (-9.2, -10.0, 9.2, 9.4)
GRAY_GEM = (0x242424, 0x4C4C4C, 0x808080, 0xB4B4B4, 0xE4E4E4, 0xFFFFFF)


@icon("bond_charm")
def bond_charm():
    return dict(objs=charm_scene(), size=15.4, box=CHARM_BOX)


@icon("bond_charm_faded")
def bond_charm_faded():
    def crack(q, v, n):
        k = np.abs(q[:, 0] - 0.5 * np.sin(q[:, 1] * 1.7) - 0.3)
        return np.where(k < 0.22, 0.05, v * 0.8)
    objs = charm_scene((0x1A1A20, 0x34343E, 0x50505C, 0x6E6E7A, 0x8E8E9A, 0xB0B0BA))
    objs[-1].mat.fn = crack
    return dict(objs=objs, size=15.4, box=CHARM_BOX)


def charm_gem():
    """Слой камня (серый — игра красит): точки сцены с камнем, где он виден; золото и кожа — никогда не серые."""
    im = render(charm_scene(GRAY_GEM), size=15.4, box=CHARM_BOX)
    r, g, b = (im[..., i].astype(int) for i in range(3))
    im[~((abs(r - g) < 6) & (abs(g - b) < 6))] = 0
    return im


@icon("ray_harness", shiny=False)
def ray_harness():
    hide = Mat((0x1E1008, 0x4A2C1C, 0x74482E, 0x9A6844, 0xBE8E62, 0xE0BC90), spec=0.25, gloss=8)
    dark = Mat((0x140A06, 0x301C12, 0x4C2E1E, 0x6A442C, 0x8C6042, 0xB08860))
    wine = Mat((0x2A0E16, 0x561C2C, 0x7E2E42, 0xA2465A, 0xC46A7C, 0xE8A0AC))
    gold = Mat(GOLD, metal=True, spec=0.6, gloss=18)
    seat = melt(1.2, at(ell(4.6, 1.5, 2.9), (0.2, 1.0, 0)), at(ell(1.8, 2.4, 2.7), (4.2, 2.0, 0)), at(ell(1.2, 1.5, 1.7), (-4.4, 1.6, 0)))
    pad = at(ell(2.9, 0.7, 2.1), (0.1, 2.4, 0))
    cloth = cut(at(ell(6.4, 2.4, 4.6), (0, -0.8, 0)), at(rbox(9, 3, 9, 0.1), (0, -4.0, 0)))
    hem = at(torus_y(5.4, 0.42, 1.0), (0, -1.0, 0))
    # подпруги — петлями под брюхо: свисающие концы читались ножками табурета
    strap = lambda x: tube([(x, -1.2 - 5.0 * math.sin(math.radians(a)), 4.5 * math.cos(math.radians(a))) for a in range(0, 181, 20)], 0.62)
    objs = [O(cloth, wine), O(at(ell(6.7, 0.5, 4.9), (0, -1.15, 0)), gold), O(seat, hide), O(pad, Mat((0x3A2414, 0x6E4A2E, 0x9A7048, 0xC2986A, 0xE0BE92, 0xF8E4C4)))]
    for x in (-3.0, 3.0):
        objs.append(O(strap(x), dark))
    objs.append(O(rbox(1.0, 0.8, 0.5, 0.2), gold, (3.0, -3.6, 4.2), (24, 0, 0)))  # пряжка одна: две читались глазами
    objs.append(O(tube([(-4.9, 2.6, -1.4), (-5.5, 4.8, -0.9), (-5.5, 5.4, 0), (-5.5, 4.8, 0.9), (-4.9, 2.6, 1.4)], 0.5), gold))
    return dict(objs=objs, tilt=(24, -34, 0), size=15.0)


@icon("mire_knot")
def mire_knot():
    def fn(q, v, n):
        w = wave(q, 0.8, 1.0)
        return v + 0.12 * np.sin((q[:, 0] - q[:, 1]) * 3.4), np.where(w > 0.42, 1, 0)
    m = Mat((0x1E1A0C, 0x443C1C, 0x6E6230, 0x988A4A, 0xC2B670, 0xEEE6A8), ramp(0x0E2412, 0x1E4A22, 0x347434, 0x569E48, 0x88C86A, 0xCCF0A0), spec=0.35, fn=fn)
    T = [2 * math.pi * i / 54 for i in range(55)]
    pts = [((math.sin(a) + 2 * math.sin(2 * a)) * 1.95, (math.cos(a) - 2 * math.cos(2 * a)) * 1.95, -math.sin(3 * a) * 1.7) for a in T]
    return dict(objs=[O(tube(pts, 1.32), m, (0, 0, 0), (0, 0, 8)), O(tube([(-4.8, -3.0, 0.5), (-6.4, -5.2, 0.8)], 1.0, 0.35), m), O(tube([(4.8, -3.2, 0.5), (6.6, -4.6, 0.8)], 1.0, 0.35), m)], edge=0.9)


# ---------- капли, звезда, сердца ----------

@icon("star_fragment", shiny=True)
def star_fragment():
    m = Mat((0x5A3E08, 0xA87C14, 0xE0B42E, 0xFADC62, 0xFFF2A6, 0xFFFFF0), spec=0.7, gloss=8, amb=0.28, glow=0.2)
    pts = [((7.4 if i % 2 == 0 else 3.1) * math.cos(math.radians(90 - i * 36)), (7.4 if i % 2 == 0 else 3.1) * math.sin(math.radians(90 - i * 36))) for i in range(10)]
    star = roof(poly2(pts), 1.0)
    chip = hull([((-1, -0.75, 0), -4.9)])
    return dict(objs=[O(cut(star, hull([((0.8, 0.6, 0.2), -4.8)])), m, (0, 0, 0), (0, 0, 9)), O(crystal(4, 0.8, 2.4, 1.3, 20, back=1.0), m, (-5.6, -5.2, 1), (0, 0, 30))])


@icon("caustic_drop")
def caustic_drop():
    m = Mat((0x34400A, 0x6A8412, 0xA4C01E, 0xD2E83E, 0xF2FC8A, 0xFFFFE8), spec=0.9, gloss=18, trans=0.6, amb=0.2)
    f = lathe([(-5.4, 0.2), (-5.0, 1.9), (-4.0, 3.3), (-2.4, 4.1), (-0.6, 4.0), (1.4, 2.9), (3.4, 1.6), (5.4, 0.7), (7.2, 0.1)], 0.62)
    return dict(objs=[O(f, m, (-0.6, 0, 0), (0, 0, -8)), O(sphere(1.2), m, (4.8, -4.6, 1)), O(sphere(0.7), m, (5.4, -1.6, 1))], dots=((14, 20, 0xFFFFD0), (17, 23, 0xF2FC8A), (13, 24, 0xD2E83E)))


@icon("threshold_heart", shiny=True)
def threshold_heart():
    heart = mirror([(0, 3.6), (1.0, 5.0), (2.6, 6.0), (4.6, 5.7), (6.2, 4.2), (6.6, 2.0), (5.8, -0.4), (3.8, -3.0), (1.6, -5.4), (0, -6.8)])
    glow = ramp(0x4A0C5C, 0x9420AC, 0xD04CE4, 0xF48CFF, 0xFFC8FF, 0xFFFFFF)
    seeds = [(-3.6, 3.4), (-1.2, 1.8), (3.6, 3.6), (1.4, 3.0), (-3.8, -0.2), (3.9, 0.2), (-1.4, -2.8), (1.6, -2.2), (0.2, -5.2), (0.4, 0.2)]

    def fn(q, v, n):
        d = np.sort(np.stack([np.hypot(q[:, 0] - a, q[:, 1] - b) for a, b in seeds]), axis=0)
        k = (d[1] - d[0] < 0.42)
        core = np.hypot(q[:, 0], q[:, 1] - 0.4) < 1.7
        return np.where(core, 0.98 - 0.22 * np.hypot(q[:, 0] + 0.4, q[:, 1] - 0.9), np.where(k, 0.62, v)), np.where(k | core, 1, 0)
    m = Mat((0x18121E, 0x362C42, 0x574A66, 0x7E708C, 0xAA9CB6, 0xE0D6EA), glow, spec=0.3, fn=fn)
    return dict(objs=[O(puff(poly2(heart), 3.0, 3.6), m, (0, 0, 0), (0, -10, 0))])


# ---------- мешки и склянки ----------

@icon("alchemical_fertilizer")
def alchemical_fertilizer():
    def fn(q, v, n):
        w = 0.05 * np.sin(q[:, 1] * 6) + 0.05 * np.sin(np.arctan2(q[:, 0], q[:, 2]) * 22)
        patch = (np.abs(q[:, 0] - 0.2) < 1.7) & (np.abs(q[:, 1] + 1.9) < 1.6) & (q[:, 2] > 0)
        leaf = (np.abs(q[:, 0] - 0.2) < 0.95 * np.sqrt(np.maximum(0, 1 - ((q[:, 1] + 1.9) / 1.3) ** 2))) & (q[:, 2] > 0)
        return v + w, np.where(leaf, 1, 0)
    m = Mat(LINEN, LEAF, spec=0.05, fn=fn, amb=0.26)
    sack = lumpy(lathe([(-6, 3.6), (-5.6, 4.7), (-3.6, 5.3), (-1.2, 5.0), (1.0, 3.8), (2.2, 2.2), (2.8, 1.8), (3.4, 2.4), (4.4, 3.2), (4.6, 2.6)], 0.62), 0.16, 1.0, 1.0)
    rope, leaf = Mat(WOOD, spec=0.2), Mat(LEAF, spec=0.4, trans=0.3)
    blade = lambda s: puff(poly2([(0, 0), (s * 1.6, 1.3), (s * 3.6, 1.5), (s * 5.0, 0.6), (s * 3.4, -0.3), (s * 1.4, -0.5)]), 0.5, 0.8)
    return dict(objs=[O(sack, m), O(torus_y(2.0, 0.55), rope, (0, 2.7, 0)), O(cap((0, 4, 0.4), (0.1, 6.6, 0.4), 0.42, 0.3), leaf), O(blade(1), leaf, (0, 6.2, 0.6), (0, 0, 14)), O(blade(-0.9), leaf, (0, 5.7, 0.8), (0, 0, -10))])


@icon("bottomless_bag", shiny=True)
def bottomless_bag():
    void_ = ramp(0x06040E, 0x0E0A20, 0x1A1238, 0x2C1E58, 0x5A44A0, 0xF0E8FF)

    def fn(q, v, n):
        inside = (q[:, 1] > 3.2) & (np.hypot(q[:, 0], q[:, 2]) < 2.75)
        g = grain(q, 0.45, 9)
        folds = 0.13 * np.sin(np.arctan2(q[:, 0], q[:, 2]) * 9) * np.clip((q[:, 1] + 1) / 4, 0, 1)
        return np.where(inside, 0.12 + 0.2 * (g > 0.72) + 0.75 * (g > 0.9), v + folds), np.where(inside, 1, 0)
    m = Mat((0x1A0A30, 0x371A5E, 0x573088, 0x7E50B4, 0xAE80DC, 0xE4CCFF), void_, spec=0.15, fn=fn)
    bag = lathe([(-5.2, 2.6), (-5.0, 4.0), (-3.6, 5.2), (-1.6, 5.4), (0.4, 4.5), (1.8, 3.1), (2.4, 2.7), (3.2, 3.2), (4.2, 3.9)], 0.62)
    hole = lathe([(3.0, 1.9), (3.6, 2.5), (4.4, 3.4), (5, 3.6)], 0.62)
    gold = Mat(GOLD, metal=True, spec=0.5)
    tilt = (32, 0, 0)
    return dict(objs=[O(cut(bag, hole), m, (0, 0, 0), tilt), O(torus_y(2.95, 0.42), gold, (0, 1.95, 1.2), tilt), O(tube([(1.6, 1.2, 4.0), (2.6, -0.4, 4.9), (2.4, -2.2, 5.2)], 0.3), gold), O(sphere(0.7), gold, (2.4, -2.7, 5.3)),
                      O(tube([(0.9, 1.0, 4.2), (0.7, -0.8, 5.2), (0.9, -1.4, 5.3)], 0.3), gold), O(sphere(0.65), gold, (0.9, -1.8, 5.5))])


@icon("clear_mind_draught", shiny=True)
def clear_mind_draught():
    liquid = ramp(0x103A5E, 0x2470A8, 0x4CA8DC, 0x86D8F8, 0xC8F6FF, 0xFFFFFF)

    def fn(q, v, n):
        low = q[:, 1] < 0.5
        line = np.abs(q[:, 1] - 0.5) < 0.28
        return np.where(line & (np.abs(q[:, 0]) < 4), 0.85, np.where(low, v + 0.04, v * 0.8 + 0.22)), np.where(low | line, 1, 0)
    glass = Mat((0x3A5A6E, 0x7496A8, 0xA2C2D0, 0xC6DEE8, 0xE4F4F8, 0xFFFFFF), liquid, spec=0.9, gloss=22, trans=0.45, fn=fn, amb=0.26)
    flask = melt(0.9, at(sphere(4.7), (0, -1.6, 0)), at(cyl(1.35, 2.4, 0.1), (0, 3.6, 0)))
    gold = Mat(GOLD, metal=True, spec=0.5)
    return dict(objs=[O(flask, glass), O(torus_y(1.5, 0.42), gold, (0, 5.0, 0)), O(lathe([(5.2, 1.15), (6.0, 1.3), (7.2, 1.5), (7.5, 1.2)], 0.8), Mat(CORK, spec=0.05)), O(torus_y(1.75, 0.3), gold, (0, 2.6, 0))],
                dots=((13, 23, 0xE8FFFF), (17, 20, 0xE8FFFF), (15, 26, 0xC8F6FF), (19, 24, 0xC8F6FF)))


@icon("ether_battery", shiny=True)
def ether_battery():
    def fn(q, v, n):
        r = np.abs(q[:, 0])
        coil = np.abs(((q[:, 1] + 0.55 * q[:, 0]) % 1.9) - 0.95) < 0.36
        core = r < 1.5
        return np.where(core & coil, 0.98, np.where(core, 0.62, v)), np.where(core, 1, 0)
    glass = Mat((0x0E3650, 0x226A8C, 0x48A0C0, 0x7CCEE4, 0xB8F0FA, 0xFFFFFF), ramp(0x14587A, 0x2A92B8, 0x54C8E8, 0x90ECFC, 0xD0FDFF, 0xFFFFFF), spec=0.9, gloss=14, trans=0.4, fn=fn)
    br = Mat(BRASS, metal=True, spec=0.5)
    ring = lambda y, r, h: O(cyl(r, h, 0.2), br, (0, y, 0))
    rods = [O(cap((x, -4.2, z), (x, 4.2, z), 0.36), br) for x, z in ((-3.0, 1.2), (3.0, 1.2))]
    return dict(objs=[O(cyl(2.55, 4.4, 0.3), glass), ring(4.9, 3.5, 0.75), ring(6.0, 2.5, 0.5), ring(-4.9, 3.5, 0.75), ring(-6.0, 2.8, 0.5), O(sphere(1.0), Mat(CYAN, glow=0.7), (0, 6.9, 0))] + rods, size=15.0) | {"tilt": (0, 0, -24)}


# ---------- перо и бумаги ----------

@icon("quill")
def quill():
    spine = [(-5.6, -6.4), (-3.4, -3.6), (-1.0, -0.8), (1.6, 2.0), (4.4, 4.8), (6.4, 7.0)]
    S = np.array(spine, float)

    def bend(p):
        """Вдоль оси пера (0..1) и поперёк."""
        best, t0, w0 = np.full(len(p), 1e9), np.zeros(len(p)), np.zeros(len(p))
        for i in range(len(S) - 1):
            e = S[i + 1] - S[i]
            q = p[:, :2] - S[i]
            t = np.clip((q @ e) / (e @ e), 0, 1)
            v = q - t[:, None] * e
            d = ln(v)
            m = d < best
            best = np.where(m, d, best)
            t0 = np.where(m, (i + t) / (len(S) - 1), t0)
            w0 = np.where(m, np.sign(e[0] * q[:, 1] - e[1] * q[:, 0]) * d, w0)
        return t0, w0

    def vane2(p):
        t, w = bend(p)
        lim = np.interp(t, [0.27, 0.34, 0.5, 0.72, 0.9, 1.0], [0.0, 1.5, 2.5, 2.6, 1.7, 0.1]) * np.where(w > 0, 0.8, 1.15)
        notch = 0.8 * ((np.abs(t - 0.52 - 0.03 * np.abs(w)) < 0.016) & (w < 0)) + 0.8 * ((np.abs(t - 0.7 - 0.03 * np.abs(w)) < 0.014) & (w > 0))
        return np.abs(w) - lim + notch

    def fn(q, v, n):
        t, w = bend(q)
        barb = 0.12 * np.sin((t * 13 - np.abs(w) * 0.55) * 6.0)
        return v + barb - 0.16 * (np.abs(w) < 0.3) + 0.05, np.where(t > 0.84, 1, 0)
    m = Mat((0x54586E, 0x9096AC, 0xBEC4D4, 0xE0E4EE, 0xF8FAFF, 0xFFFFFF), ramp(0x123E54, 0x1E6E88, 0x3A9EB4, 0x6CC8D6, 0xAEEAF0, 0xFFFFFF), spec=0.05, amb=0.34, fn=fn)
    nib = Mat(INK, spec=0.6)
    return dict(objs=[O(slab(vane2, 0.35, 0.1), m), O(tube([(x, y, 0.3) for x, y in spine[:3]], 0.34, 0.3), Mat(PAPER)), O(cap((-6.3, -7.3, 0.4), (-5.0, -5.6, 0.4), 0.18, 0.52), nib)], edge=9)


def scrap(pts, mat, pos, r):
    return O(slab(poly2(pts), 0.22, 0.08), mat, pos, r)


@icon("journal_scraps")
def journal_scraps():
    ink = ramp(0x2A1C10, 0x3A2818, 0x4A3420, 0x5A422A, 0x6A5034, 0x7A6040)

    def fn(rows, x0, x1, mark=None):
        def f(q, v, n):
            k = np.zeros(len(q), bool)
            for i, y in enumerate(rows):
                k |= (np.abs(q[:, 1] - y) < 0.25) & (q[:, 0] > x0 + 0.5 * (i % 2)) & (q[:, 0] < x1 - 0.9 * ((i + 1) % 2)) & (np.sin(q[:, 0] * 2.7 + i) > -0.72)
            if mark:
                d = np.hypot(q[:, 0] - mark[0], q[:, 1] - mark[1])
                k |= np.abs(d - mark[2]) < 0.24
            return np.where(k, 0.45, v + 0.08 * wave(q, 0.9)), np.where(k, 1, 0)
        return f
    pm = lambda *a: Mat(PAPER, ink, spec=0.03, amb=0.34, fn=fn(*a))
    a = [(-4.0, 4.2), (-1.6, 4.6), (-0.6, 4.0), (1.4, 4.5), (3.8, 4.1), (3.4, 1.6), (4.0, 0.2), (3.2, -1.6), (3.7, -3.4), (1.6, -3.0), (0.2, -3.9), (-1.4, -3.1), (-3.6, -3.7), (-3.3, -1.0), (-4.2, 0.8)]
    b = [(-3.0, 2.6), (-0.6, 3.1), (0.9, 2.3), (3.0, 2.8), (2.5, 0.6), (3.2, -0.8), (2.4, -2.8), (0.6, -2.2), (-1.0, -3.0), (-2.9, -2.4), (-2.4, -0.4), (-3.3, 0.9)]
    c = [(-2.0, 1.6), (0.2, 2.1), (2.1, 1.5), (1.7, -0.3), (2.2, -1.7), (0.2, -1.4), (-1.9, -1.9), (-1.6, 0)]
    return dict(objs=[scrap(a, pm((2.8, 1.5, 0.2, -1.1), -2.9, 2.9), (-1.6, 1.5, 0), (0, 0, 12)), scrap(b, pm((-1.6,), -2, 2, (0, 0.6, 1.1)), (3.0, -2.2, 1.2), (0, 0, -16)), scrap(c, pm((0.6, -0.6), -1.4, 1.5), (-3.9, -4.4, 1.6), (0, 0, 24))], edge=0.5)


def marks(rows, X, Y, colors):
    """Рисунок по пикселям значка: X, Y — левый верхний угол."""
    return tuple((X + i, Y + j, colors[ch]) for j, r in enumerate(rows) for i, ch in enumerate(r) if ch in colors)


def roll_scroll(paper, mark, knob, seal=None, extra=()):
    rod, knobs = Mat(paper, spec=0.1, amb=0.24), Mat(knob, metal=True, spec=0.5)
    sheet = Mat(ramp(*paper), *extra, spec=0.03, amb=0.36, fn=mark)
    objs = [O(slab(poly2([(-4.6, -5), (4.6, -5), (4.6, 5), (-4.6, 5)]), 0.2, 0.05), sheet)]
    for y in (-5.2, 5.2):
        objs += [O(cyl(1.35, 5.0, 0.2), rod, (0, y, 0.7), (0, 0, 90)), O(cyl(0.8, 6.2, 0.3), knobs, (0, y, 0.7), (0, 0, 90)), O(sphere(1.0), knobs, (-6.2, y, 0.7)), O(sphere(1.0), knobs, (6.2, y, 0.7))]
    if seal:
        objs.append(O(lumpy(ell(1.75, 1.75, 0.9), 0.15, 1.3, 1.0), Mat(seal, spec=0.6, gloss=12), (2.6, -3.0, 1.4)))
    return objs


@icon("forbidden_scroll", shiny=True)
def forbidden_scroll():
    """Чёрный свиток: лиловый глаз со щелью зрачка, снизу дотлевший край и печать."""
    eye = ["....pppp....", "..pPPPPPPp..", ".pPwPkkPPPp.", "pPPPPkkPPPPp", ".pPPPkkPPPp.", "..pPPkkPPp..", "....pppp...."]
    dots = marks(eye, 10, 9, {"p": 0x7A1C9A, "P": 0xD458F0, "w": 0xFFD8FF, "k": 0x1A0424}) + marks(["a.aaa.aa", ".aa.a.a."], 9, 19, {"a": 0x8A5AA0})
    return dict(objs=roll_scroll((0x100C16, 0x241C2E, 0x3A3048, 0x544864, 0x746684, 0x9A8CAC), None, SILVER, (0x3A0A3E, 0x741A72, 0xAC30A4, 0xD85CCC, 0xF498E8, 0xFFE0FA)), dots=dots)


@icon("madman_grimoire", shiny=True)
def madman_grimoire():
    """Гримуар безумца (п. 4.140): толстая книга в лиловой коже, серебряные углы, кривые листы торчат из обреза; ремень держит её закрытой, самоцвет в пряжке не спит."""
    skin, pages = Mat((0x12081C, 0x2E1440, 0x4A2064, 0x6A3288, 0x9250B0, 0xC48CDC), spec=0.18, amb=0.24, fn=lambda q, v, n: v - 0.05 + 0.13 * wave(q, 0.8, 2.0)), Mat(PAPER, spec=0.02, amb=0.34)
    silver, ink = Mat(SILVER, metal=True, spec=0.5), Mat((0x3A0A3E, 0x741A72, 0xAC30A4, 0xD85CCC, 0xF498E8, 0xFFE0FA), glow=0.62)
    tilt = (14, -28, -9)
    R = rot(*tilt)
    put = lambda f, m, p, r=(0, 0, 0): O(f, m, tuple(R @ np.array(p, float)), tuple(a + b for a, b in zip(tilt, r)))
    objs = [put(rbox(4.6, 5.8, 0.42, 0.3), skin, (0, 0, 1.75)), put(rbox(4.6, 5.8, 0.42, 0.3), skin, (0, 0, -1.75)), put(rbox(0.5, 5.8, 2.1, 0.45), skin, (-4.4, 0, 0)),
            put(rbox(4.1, 5.2, 1.4, 0.1), pages, (0, 0, 0))]
    objs += [put(rbox(1.5, 1.2, 0.12, 0.05), pages, (4.0, y, z), (0, 0, a)) for y, z, a in ((2.6, 0.7, 16), (-2.6, 0.2, -14), (-4.4, 0.9, 10))]
    objs += [put(rbox(1.15, 1.15, 0.55, 0.3), silver, (3.6, y, 1.78)) for y in (4.8, -4.8)]
    strap = Mat((0x0C0810, 0x1E1420, 0x32242E, 0x4A3640, 0x685058, 0x8E7078), spec=0.12, amb=0.22)
    objs += [put(rbox(4.75, 0.85, 0.28, 0.2), strap, (0.05, -0.3, 2.1)), put(rbox(0.3, 0.85, 2.3, 0.2), strap, (4.75, -0.3, 0))]
    objs += [put(cyl(1.75, 0.35, 0.15), silver, (0.6, -0.3, 2.45), (90, 0, 0)), put(ell(1.15, 1.15, 0.85), ink, (0.6, -0.3, 2.75))]
    return dict(objs=objs)


@icon("star_chart", shiny=True)
def star_chart():
    chart = ["...........h..", "..S.......hSh.", "...l.....l.h..", "....l..sl.....", ".....Sl..l....", ".....l....l...", "....l......S..", "...S......l...", "....l....l....", ".s...lllS...s.", "........h....."]
    return dict(objs=roll_scroll((0x080C24, 0x121A44, 0x1C2C66, 0x2C4288, 0x4660AC, 0x7892D4), None, GOLD), dots=marks(chart, 9, 10, {"S": 0xFFFFFF, "l": 0x6C8CE0, "s": 0xFFE08A, "h": 0xB4CCFF}))


@icon("vision_map", shiny=True)
def vision_map():
    eye = ["....bbbb....", "..bbwwwwbb..", ".bwwBBBBwwb.", "bwwBBkkBBwwb", ".bwwBBBBwwb.", "..bbwwwwbb..", "....bbbb...."]
    land = ["m........m....", ".m.m....m.m...", "..m.r.r.r..r.r"]
    return dict(objs=roll_scroll(PAPER, None, WOOD), dots=marks(eye, 10, 8, {"b": 0x1E5A92, "B": 0x4AA8E8, "w": 0xE8F8FF, "k": 0x0C2440}) + marks(land, 9, 17, {"m": 0x8A5A30, "r": 0xB03A2A}))


# ---------- знаки: небольшие рельефы радиусом около 4,4 ----------

def bezier(a, b, c, n=8):
    return [tuple((1 - t) ** 2 * np.array(a) + 2 * t * (1 - t) * np.array(b) + t * t * np.array(c)) for t in np.linspace(0, 1, n)]


def flat(pts, h=0.9, w=1.0):
    return puff(poly2(pts), h, w)


def sym_hand():
    f = [cap((x, -0.6, 0), (x * 1.18, y, 0.2), 0.72, 0.62) for x, y in ((-1.95, 2.6), (-0.65, 3.7), (0.7, 3.6), (1.95, 2.5))]
    return union(rbox(2.5, 1.9, 0.8, 0.7), at(rbox(2.5, 1.9, 0.8, 0.7), (0, -1.4, 0)), cap((2.0, -2.2, 0.1), (3.9, 0.2, 0.3), 0.85, 0.65), *f)


def sym_leafy():
    """Колос: стебель и зёрна парами."""
    grains = [at(ell(0.72, 1.25, 0.6), (g * 1.15, y, 0), (0, 0, -g * 32)) for y in (-0.6, 1.0, 2.6) for g in (-1, 1)]
    return union(cap((0, -4.4, 0), (0, 2, 0), 0.38), at(ell(0.7, 1.3, 0.6), (0, 4.0, 0)), *grains, at(flat([(0, 0), (2.6, 1.4), (2.0, 0.2)], 0.4, 0.5), (0, -3.8, 0)))


def sym_shield():
    return cut(flat(mirror([(0, 4.4), (1.9, 3.9), (3.8, 3.7), (3.7, 0.4), (2.6, -2.2), (0, -4.6)]), 1.3, 1.6), at(rbox(0.28, 9, 1, 0.1), (0, 0, 1.6)))


def sym_flame():
    return cut(flat([(-0.6, -4.4), (1.8, -4.0), (3.2, -2.0), (3.0, 0.4), (1.9, 1.8), (1.8, 0.4), (1.2, 2.4), (-0.6, 4.8), (-0.6, 2.4), (-2.2, 0.8), (-3.2, -1.4), (-2.5, -3.6)], 1.2, 1.4),
               at(flat([(-0.2, -4.6), (1.2, -3.6), (1.2, -2.2), (0.2, -0.4), (-1.2, -2.2), (-1.2, -3.6)], 1.4, 0.6), (0, 0, 1.2)))


def sym_clover():
    leaf = lambda a: at(melt(0.25, at(ell(1.35, 1.7, 0.8), (-0.85, 2.3, 0), (0, 0, 20)), at(ell(1.35, 1.7, 0.8), (0.85, 2.3, 0), (0, 0, -20))), (0, 0.5, 0), (0, 0, a))
    return union(*[leaf(a) for a in (45, 135, 225, 315)], tube([(0.2, 0, 0), (0.8, -2.6, 0), (0.2, -4.6, 0)], 0.42))


def sym_wrench():
    head = cut(at(cyl(2.3, 0.75, 0.2), (0, 3.0, 0), (90, 0, 0)), at(rbox(0.85, 1.9, 2, 0.1), (0, 4.6, 0)))
    tail = cut(at(cyl(1.7, 0.75, 0.2), (0, -3.4, 0), (90, 0, 0)), at(cyl(0.75, 2, 0.1), (0, -3.4, 0), (90, 0, 0)))
    return at(union(head, tail, rbox(0.95, 3.0, 0.7, 0.3)), (0, 0, 0), (0, 0, -38))


def sym_bolt():
    return at(roof(poly2([(1.6, 4.8), (-2.6, -0.4), (-0.3, -0.5), (-1.8, -4.8), (2.8, 1.0), (0.4, 1.0)]), 0.8), (0, 0, 0))


def sym_fist():
    f = [at(rbox(0.78, 1.15, 1.0, 0.45), (x, 1.5, 0.5)) for x in (-2.25, -0.75, 0.75, 2.25)]
    return union(*f, at(rbox(3.0, 1.7, 0.9, 0.7), (0, -0.7, 0)), at(rbox(1.9, 1.3, 0.8, 0.4), (0, -3.2, 0)), cap((-2.4, -0.3, 1.1), (1.0, -0.7, 1.3), 0.72))


def sym_waves():
    w = lambda y, z: tube([(x, y + 0.75 * math.sin(x * 1.45), z) for x in np.linspace(-4.0, 4.0, 15)], 0.58)
    return union(w(2.4, 0), w(0, 0), w(-2.4, 0))


def sym_eye():
    lid = [(-4.3, 0), (-2.6, 1.7), (-0.8, 2.5), (0.8, 2.5), (2.6, 1.7), (4.3, 0), (2.6, -1.7), (0.8, -2.5), (-0.8, -2.5), (-2.6, -1.7)]
    return union(cut(slab(poly2(lid), 0.8, 0.3), at(slab(poly2([(x * 0.74, y * 0.66) for x, y in lid]), 2, 0.1), (0, 0, 0))), at(sphere(1.25), (0, 0, 0.3)))


def sym_feather():
    return at(union(cut(flat([(0, 4.8), (1.6, 3.0), (2.0, 0.6), (1.3, -1.8), (0, -2.8), (-1.3, -1.8), (-2.0, 0.6), (-1.6, 3.0)], 0.7, 1.4), at(rbox(1.4, 0.16, 3, 0.05), (1.6, 0.6, 0), (0, 0, 40)), at(rbox(1.4, 0.16, 3, 0.05), (-1.6, 1.8, 0), (0, 0, -40))),
                    cap((0, -4.8, 0.3), (0, 3.6, 0.5), 0.34, 0.2)), (0, 0, 0), (0, 0, -36))


def sym_moon():
    return cut(at(ell(4.0, 4.0, 1.1), (0, 0, 0)), at(sphere(3.5), (1.9, 1.0, 0.6)))


def sym_drop():
    return at(lathe([(-4.0, 0.2), (-3.5, 1.7), (-2.2, 2.8), (-0.6, 2.8), (1.4, 1.7), (3.2, 0.7), (4.8, 0.1)], 0.6), (0, 0, 0), s=0.98)


def sym_axe():
    blade = roof(poly2([(-0.6, 3.6), (-2.6, 4.2), (-4.0, 2.6), (-4.2, 0.4), (-3.2, -1.2), (-2.2, 0.4), (-0.6, 1.0)]), 0.55)
    return at(union(at(blade, (0.6, 0.2, 0.3)), at(rbox(0.9, 1.5, 0.8, 0.2), (0.6, 2.5, 0.2))), (0.6, 0, 0), (0, 0, -24))


def sym_crate():
    return at(rbox(2.7, 2.5, 2.7, 0.2), (0, 0, 0), (28, 38, 0))


# ---------- ядра и медальоны ----------

CORES = {"collector_core": (0x2A6AB8, "hand"), "porter_core": (0x7A5224, "crate"), "guard_core": (0xB8302A, "shield"), "harvester_core": (0x5E8A20, "wheat"), "lumberjack_core": (0x3E6A34, "axe"),
         "shepherd_core": (0x4C86A8, "sheep"), "alchemist_core": (0x7A34B4, "flask"), "cleaner_core": (0x1E8A86, "drop"), "empty_core": (0x5A5A6A, None),
         "node_core": (0x8C7CC8, "node"), "corruption_core": (0x5A1670, "blight"), "balanced_core": (0xA8781C, "swirl")}


def shade_of(c):
    a, w, k = rgb(c), np.array([255.0] * 3), np.zeros(3)
    return np.stack([a * 0.22, a * 0.4, a * 0.56, a * 0.72, a * 0.88, a, a * 0.8 + w * 0.2, a * 0.6 + w * 0.4, a * 0.3 + w * 0.7])


def enamel(color):
    """Вогнутое дно под знаком: сверху тень от ободка, снизу свет."""
    def fn(q, v, n):
        r = np.hypot(q[:, 0], q[:, 1])
        return 0.36 - 0.034 * q[:, 1] + 0.012 * r - 0.16 * (r > 4.9) * (q[:, 1] > 0)
    return O(lambda p: np.maximum(np.hypot(p[:, 0], p[:, 1]) - 5.9, np.abs(p[:, 2]) - 0.4), Mat(shade_of(color), spec=0, fn=fn), (0, 0, -1.2))


@icon(*CORES, shiny=True)
def core(name):
    color, kind = CORES[name]
    staff = name in ("node_core", "corruption_core", "balanced_core")
    rim = Mat(SILVER if staff else BRASS, metal=True, spec=0.5)
    objs = [O(torus(6.2, 1.15), rim), enamel(color)]
    n = 4 if staff else 8
    for i in range(n):
        a = math.radians(45 + 360 / n * i if staff else 22.5 + 45 * i)
        objs.append(O(sphere(1.15 if staff else 0.72), rim, (6.3 * math.cos(a), 6.3 * math.sin(a), 0.75 if staff else 0.95)))
    pale = Mat((0x3A2A18, 0x8A7658, 0xBCA884, 0xE0D2B0, 0xF8F0DA, 0xFFFFFF), spec=0.35, amb=0.3)
    steel, wood = Mat(STEEL, metal=True, spec=0.5), Mat(WOOD)
    if kind == "hand":
        objs.append(O(sym_hand(), pale, (-0.3, -0.2, 0.3)))
    elif kind == "crate":
        def fn(q, v, nn):
            a, b = np.where(np.abs(nn[:, 0]) > 0.7, q[:, 2], q[:, 0]), np.where(np.abs(nn[:, 1]) > 0.7, q[:, 2], q[:, 1])
            k = (np.abs(a) > 1.95) | (np.abs(b) > 1.8)
            return np.where(k, v + 0.12, v - 0.12), np.where(k, 0, 1)
        objs.append(O(sym_crate(), Mat((0x2E1A0A, 0x6A4420, 0x9A6A34, 0xC8944E, 0xECC07A, 0xFFE8B0), WOOD, fn=fn, amb=0.26), (0, 0, 1.5)))
    elif kind == "shield":
        objs.append(O(sym_shield(), steel, (0, 0, 0.2)))
    elif kind == "wheat":
        objs.append(O(sym_leafy(), Mat((0x4A3408, 0x9A7414, 0xD0A828, 0xF0D050, 0xFFF0A0, 0xFFFFE8), spec=0.3, amb=0.3), (0, 0, 0.4), (0, 0, -14)))
    elif kind == "axe":
        objs += [O(cap((-2.6, -4.2, 0.4), (2.2, 3.8, 0.4), 0.55), wood), O(sym_axe(), steel, (0.4, 0, 0.8))]
    elif kind == "sheep":
        wool = Mat((0x5A5648, 0xA49E8C, 0xCEC8B6, 0xECE8DA, 0xFCFAF2, 0xFFFFFF), spec=0, amb=0.34)
        puffs = [(0, 2.9, 1.7), (-2.0, 2.1, 1.5), (2.0, 2.1, 1.5), (-2.9, 0.2, 1.3), (2.9, 0.2, 1.3)]
        dark = Mat((0x14100E, 0x2A221E, 0x42362E, 0x5C4C40, 0x7A6858, 0xA09080), spec=0.2, amb=0.3)
        objs += [O(union(*[at(sphere(r), (x, y, 0)) for x, y, r in puffs], at(ell(3.0, 2.4, 1.4), (0, 0.9, 0))), wool, (0, 0, 0.5))]
        objs += [O(union(at(ell(1.75, 2.6, 1.5), (0, -1.6, 1.0)), cap((-1.4, -0.3, 1), (-3.6, -1.3, 0.8), 0.75, 0.45), cap((1.4, -0.3, 1), (3.6, -1.3, 0.8), 0.75, 0.45)), dark, (0, 0, 0.8))]
        return dict(objs=objs, dots=((14, 18, 0xFFF6D8), (17, 18, 0xFFF6D8)))
    elif kind == "flask":
        def fn(q, v, nn):
            low = q[:, 1] < -0.6
            return np.where(low, v + 0.1, v), np.where(low, 1, 0)
        objs += [O(lathe([(-3.9, 2.2), (-3.4, 3.2), (-2.4, 3.1), (0.6, 1.1), (3.2, 1.05), (3.5, 1.6), (4.1, 1.6)], 0.6), Mat((0x3A4A5E, 0x8AA0B4, 0xB8CCDA, 0xDCEAF2, 0xF6FCFF, 0xFFFFFF), ramp(0x3A0C1E, 0x9A1E4A, 0xE04880, 0xFF80AC, 0xFFC0D8, 0xFFFFFF), spec=0.7, amb=0.3, fn=fn), (0, 0, 0.6))]
    elif kind == "drop":
        objs.append(O(sym_drop(), Mat(CYAN, spec=0.8, trans=0.5), (0, -0.2, 0.6)))
    elif kind == "node":
        objs.append(O(roof(poly2([((5.0 if i % 2 == 0 else 2.3) * math.cos(math.radians(90 - 36 * i)), (5.0 if i % 2 == 0 else 2.3) * math.sin(math.radians(90 - 36 * i))) for i in range(10)]), 0.9), Mat((0x4A3C8A, 0x8C7CD8, 0xBCB0F8, 0xE4DEFF, 0xFFFFFF, 0xFFFFFF), glow=0.5, spec=0.5), (0, 0, 0.2)))
    elif kind == "blight":
        eye = Mat((0x2A0636, 0x7A1C92, 0xC048DC, 0xF090FF, 0xFFD0FF, 0xFFFFFF), spec=0.8, glow=0.3)
        arms = [tube([(2.0 * math.cos(a), 2.0 * math.sin(a), 0.2), (3.6 * math.cos(a + 0.35), 3.6 * math.sin(a + 0.35), 0.2), (4.9 * math.cos(a + 0.95), 4.9 * math.sin(a + 0.95), 0)], 0.75, 0.3) for a in [i * 2 * math.pi / 5 + 0.3 for i in range(5)]]
        objs += [O(union(*arms), Mat((0x1E0A28, 0x401650, 0x68267E, 0x923EAC, 0xC070D8, 0xECB8FA)), (0, 0, 0.2)), O(sphere(2.4), eye, (0, 0, 0.6))]
        return dict(objs=objs, dots=((15, 14, 0x240430), (16, 14, 0x240430), (15, 15, 0x240430), (16, 15, 0x240430), (15, 16, 0x240430), (16, 16, 0x240430), (15, 17, 0x240430), (16, 17, 0x240430)))
    elif kind == "swirl":
        def half(sg):
            return lambda p: np.minimum(np.maximum(np.maximum(np.hypot(p[:, 0], p[:, 1]) - 4.5, -sg * p[:, 0]), -(np.hypot(p[:, 0], p[:, 1] + sg * 2.25) - 2.25)), np.hypot(p[:, 0], p[:, 1] - sg * 2.25) - 2.25)
        objs += [O(puff(half(1), 1.1, 1.4), Mat((0x5A4210, 0xB08824, 0xE4BE48, 0xFFE68A, 0xFFF8D0, 0xFFFFFF), spec=0.5), (0, 0, 0.1), (0, 0, -25)), O(puff(half(-1), 1.1, 1.4), Mat((0x14202E, 0x2C4660, 0x4C7094, 0x7AA2C8, 0xB2D2EE, 0xF0FAFF), spec=0.5), (0, 0, 0.1), (0, 0, -25))]
    else:
        objs.append(O(cut(torus(3.0, 0.42), at(rbox(1, 1, 2, 0.1), (3, 0, 0))), Mat((0x2A2A34, 0x4A4A58, 0x6E6E7E, 0x9696A6, 0xC0C0CE, 0xF0F0FA)), (0, 0, -0.4), (0, 0, 50)))
    return dict(objs=objs)


UPGRADES = {"fire_resistance": (0x9A2A10, "flame", (0x6A1A04, 0xC84A0C, 0xFF8A20, 0xFFC04A, 0xFFEC9A, 0xFFFFF0)), "luck": (0x14502A, "clover", LEAF), "self_repair": (0x4A3A6A, "wrench", None),
            "silence": (0x141C3C, "moon", (0x4A5680, 0x8E9CCC, 0xC0CCF0, 0xE4ECFF, 0xFFFFFF, 0xFFFFFF)), "silk_touch": (0x8A3A5E, "feather", (0x6A6070, 0xB4A8B8, 0xDCD2DC, 0xF6F0F4, 0xFFFFFF, 0xFFFFFF)),
            "speed": (0x1E4A9A, "bolt", (0x7A5A08, 0xD0A018, 0xFFD838, 0xFFF080, 0xFFFFC8, 0xFFFFFF)), "strength": (0x7A1420, "fist", (0x5A3018, 0xA8683C, 0xD89A66, 0xF6C898, 0xFFE8CC, 0xFFFFFF)),
            "swimming": (0x103A78, "waves", CYAN), "vision": (0x0E5A52, "eye", (0x2A6A50, 0x6ACCA4, 0xA4F0CC, 0xD8FFEC, 0xFFFFFF, 0xFFFFFF))}


@icon(*[f"golem_upgrade_{k}" for k in UPGRADES], shiny=True)
def upgrade(name):
    color, kind, pal = UPGRADES[name[len("golem_upgrade_"):]]
    teeth = []
    for i in range(10):
        for da, r in ((-11, 6.5), (-7.5, 7.9), (7.5, 7.9), (11, 6.5)):
            a = math.radians(90 + i * 36 + da)
            teeth.append((r * math.cos(a), r * math.sin(a)))
    gold = Mat(GOLD, metal=True, spec=0.45)
    f = {"flame": sym_flame, "clover": sym_clover, "wrench": sym_wrench, "moon": sym_moon, "feather": sym_feather, "bolt": sym_bolt, "fist": sym_fist, "waves": sym_waves, "eye": sym_eye}[kind]()
    mat = Mat(STEEL, metal=True, spec=0.5) if pal is None else Mat(pal, spec=0.35, amb=0.32, trans=0.1)
    objs = [O(cut(slab(poly2(teeth), 0.8, 0.25), at(cyl(5.3, 3, 0.1), (0, 0, 2.4), (90, 0, 0))), gold, (0, 0, -0.6)), O(torus(5.75, 0.62), gold, (0, 0, 0.4)), enamel(color), O(f, mat, (0, 0, 0.6), s=0.98)]
    return dict(objs=objs)


# ---------- сургучные печати големов ----------

SEALS = {"golem_seal_receive": 0x2E7ED0, "golem_seal_request": 0xE0AE20, "golem_seal_send": 0xE04A22, "golem_seal_zone": 0x48A838}


@icon(*SEALS, shiny=True)
def golem_seal(name):
    c = SEALS[name]
    m = Mat(shade_of(c), spec=0.55, gloss=12, amb=0.26)

    def blob(p):
        th = np.arctan2(p[:, 1], p[:, 0])
        r = 6.9 + 0.38 * np.sin(th * 5 + 1.0) + 0.3 * np.sin(th * 3 + 2.4)
        d = np.hypot(p[:, 0], p[:, 1])
        dish = 1.25 - 0.75 * (1 / (1 + np.exp((d - 5.0) * 4)))
        return np.maximum((d - r) * 0.8, 0) * 1.0 + np.where(d < r, (np.abs(p[:, 2]) - np.minimum(dish, 1.35 * np.sqrt(np.clip((r - d) / 1.1, 0, 1)) + 0.02)) * 0.6, np.abs(p[:, 2]) * 0.6)
    tray = [cap((-3.1, -0.6, 0), (-3.1, -3.0, 0), 0.62), cap((-3.1, -3.0, 0), (3.1, -3.0, 0), 0.62), cap((3.1, -3.0, 0), (3.1, -0.6, 0), 0.62)]
    arrow = lambda y0, sg: [cap((0, y0, 0), (0, y0 + sg * 3.2, 0), 0.62), flat([(-2.3, y0 + sg * 2.4), (2.3, y0 + sg * 2.4), (0, y0 + sg * 5.0)], 0.8, 0.8)]
    f = {"golem_seal_receive": union(*tray, *arrow(3.9, -1)), "golem_seal_send": union(*tray, *arrow(-1.2, 1)),
         "golem_seal_request": union(tube([(-2.0, 2.0, 0), (-1.5, 3.4, 0), (0, 4.0, 0), (1.6, 3.4, 0), (2.0, 1.9, 0), (1.1, 0.7, 0), (0, -0.3, 0), (0, -1.4, 0)], 0.7), at(sphere(0.85), (0, -3.4, 0))),
         "golem_seal_zone": union(*[union(cap((sx * 3.4, sy * 3.4, 0), (sx * 3.4, sy * 1.5, 0), 0.62), cap((sx * 3.4, sy * 3.4, 0), (sx * 1.5, sy * 3.4, 0), 0.62)) for sx in (-1, 1) for sy in (-1, 1)], at(ell(1.3, 1.3, 0.8), (0, 0, 0)))}[name]
    light = shade_of(c) * 0.55 + 255 * 0.45
    light[0] = shade_of(c)[1]
    return dict(objs=[O(blob, m), O(f, Mat(light, spec=0.4, amb=0.34), (0, 0, 0.75), s=0.92)], edge=0.5)


# ---------- Хор, посох голема, катушки, ключ ----------

@icon("hush_echo", shiny=True)
def hush_echo():
    """Тишина: бледная жемчужина в чаше из серебряных лепестков."""
    pal = (0x222840, 0x4C5678, 0x7E8AB0, 0xB0BEDE, 0xDEE8FC, 0xFFFFFF)

    def petal(x0, tip, w, z):
        a, b = np.array([x0, -5.6]), np.array(tip, float)
        mid = (a + b) / 2 + np.array([1.5 * np.sign(tip[0]) if tip[0] else 0, -0.4])
        d = (b - a) / np.linalg.norm(b - a)
        nx = np.array([-d[1], d[0]])
        pts = [a - nx * w * 0.5, mid - nx * w, b, mid + nx * w * 0.8, a + nx * w * 0.5]
        ring = [q for i in range(5) for q in ([pts[i]] if i in (2,) else [pts[i]])]
        return O(puff(poly2([tuple(q) for q in ring]), 0.9, 1.3), Mat(pal, spec=0.6, amb=0.2), (0, 0, z))
    pearl = O(sphere(3.7), Mat((0x4A5488, 0x98A4D8, 0xCCD6F8, 0xF0F4FF, 0xFFFFFF, 0xFFFFFF), glow=0.42, spec=0.9, gloss=20, trans=0.35), (0, 1.4, 0))
    base = O(lathe([(-7.0, 0.3), (-6.4, 1.1), (-5.6, 1.5), (-4.8, 1.2)], 0.7), Mat(SILVER, metal=True, spec=0.5), (0, 0, 1.5))
    return dict(objs=[pearl, petal(-1.0, (-6.0, 3.4), 1.7, 0.6), petal(1.0, (6.0, 3.4), 1.7, 0.6), petal(-0.6, (-3.3, 1.6), 1.6, 3.4), petal(0.6, (3.3, 1.6), 1.6, 3.4), petal(0, (0, 0.4), 1.6, 4.2), base], edge=0.5)


@icon("whisper_echo", shiny=True)
def whisper_echo():
    """Шёпот: раковина-завиток, внутри светится."""
    pal = (0x240C3C, 0x4E2278, 0x7E42B4, 0xAE70E0, 0xDAAAF8, 0xFAEAFF)
    pts, n = [], 44
    for i in range(n + 1):
        t = i / n
        a, r = math.radians(-30 + 830 * t), 5.6 * (1 - t) ** 1.05 + 0.3
        pts.append((r * math.cos(a), r * math.sin(a), 1.8 * t))
    seg = [cap(pts[i], pts[i + 1], 2.15 * (1 - i / n) ** 0.8 + 0.35, 2.15 * (1 - (i + 1) / n) ** 0.8 + 0.35) for i in range(n)]

    def fn(q, v, n_):
        a = np.arctan2(q[:, 1], q[:, 0])
        return v + 0.09 * np.sin(a * 13)
    mouth = Mat((0x5A1C6E, 0xB45CD8, 0xE8A0FF, 0xFFD8FF, 0xFFFFFF, 0xFFFFFF), glow=0.5)
    return dict(objs=[O(union(*seg), Mat(pal, spec=0.5, amb=0.2, fn=fn)), O(ell(1.5, 0.9, 1.7), mouth, (5.0, -4.7, 0.6), (0, 0, 28))], edge=0.6)


@icon("hymn_echo", shiny=True)
def hymn_echo():
    """Гимн: зелёная лира со светящимися струнами."""
    pal = (0x0E3426, 0x1E6A4C, 0x3CA078, 0x6CD2A4, 0xB0F4D2, 0xF4FFFA)
    m = Mat(pal, spec=0.6, amb=0.2)
    horn = bezier((1.0, -5.2, 0), (6.6, -3.6, 0), (4.4, 1.6, 0), 9) + bezier((4.4, 1.6, 0), (3.2, 4.4, 0), (5.4, 6.0, 0), 7)[1:]
    side = lambda g: tube([(g * x, y, z) for x, y, z in horn], 1.15, 0.6)
    glow = Mat((0x2A7A5A, 0x8AF0C4, 0xC8FFE6, 0xF4FFFA, 0xFFFFFF, 0xFFFFFF), glow=0.8)
    objs = [O(union(side(1), side(-1), at(ell(2.6, 1.5, 1.4), (0, -5.2, 0))), m), O(cap((-4.2, 3.4, 0.4), (4.2, 3.4, 0.4), 0.62), Mat(GOLD, metal=True, spec=0.5))]
    objs += [O(cap((x * 0.7, -4.6, 0.6), (x, 3.4, 0.7), 0.24), glow) for x in (-1.9, 0, 1.9)]
    objs += [O(sphere(0.75), Mat(GOLD, metal=True, spec=0.5), (g * 5.4, 6.2, 0)) for g in (-1, 1)]
    return dict(objs=objs)


@icon("choir_bell")
def choir_bell():
    def fn(q, v, n):
        return v + 0.07 * np.sin(np.arctan2(q[:, 0], q[:, 2]) * 8)
    glass = Mat((0x3E3270, 0x7A6CB4, 0xAC9EDC, 0xD2C8F6, 0xF0ECFF, 0xFFFFFF), spec=0.9, gloss=14, trans=0.45, amb=0.24, fn=fn)
    gold = Mat(GOLD, metal=True, spec=0.5)
    bell = lathe([(-4.4, 5.0), (-3.8, 4.7), (-2.4, 3.7), (0, 2.9), (2.2, 2.7), (3.6, 2.1), (4.4, 0.9), (4.6, 0.1)], 0.6)
    return dict(objs=[O(bell, glass), O(torus_y(4.85, 0.55), gold, (0, -4.4, 0)), O(torus_y(2.75, 0.32), gold, (0, 1.8, 0)), O(torus(1.35, 0.42), gold, (0, 5.9, 0)), O(sphere(1.3), gold, (0, -5.6, 0)), O(sphere(0.65), gold, (0, 4.6, 0))])


@icon("golem_staff", shiny=True)
def golem_staff():
    gold = Mat(GOLD, metal=True, spec=0.5)
    teeth = []
    for i in range(8):
        for da, r in ((-13, 3.3), (-9, 4.4), (9, 4.4), (13, 3.3)):
            a = math.radians(i * 45 + da)
            teeth.append((r * math.cos(a), r * math.sin(a)))
    gear = cut(slab(poly2(teeth), 0.8, 0.2), at(cyl(2.3, 3, 0.1), (0, 0, 0), (90, 0, 0)))
    wood = Mat(WOOD, spec=0.25, fn=lambda q, v, n: v + 0.08 * np.sin(q[:, 1] * 3 + 2 * q[:, 0]))
    return dict(objs=[O(cyl(0.85, 5.6, 0.2), wood, (0, -5.4, 0)), O(cyl(1.15, 0.5, 0.15), gold, (0, -0.4, 0)), O(cyl(1.1, 0.45, 0.15), gold, (0, -6.2, 0)), O(lathe([(-1.6, 0.2), (-0.8, 1.0), (0.4, 1.0)], 0.7), gold, (0, -10.6, 0)),
                      O(gear, gold, (0, 4.0, 0)), O(roof(poly2([(0, 2.5), (1.8, 1.2), (1.8, -1.2), (0, -2.5), (-1.8, -1.2), (-1.8, 1.2)]), 0.7), Mat(CYAN, spec=0.7, glow=0.3), (0, 4.0, 0.2))], tilt=(0, 0, -45), size=15.0)


@icon("world_thread", shiny=True)
def world_thread():
    def fn(q, v, n):
        k = (q[:, 1] * 1.0 + 0.32 * np.arctan2(q[:, 0], np.abs(q[:, 2]) + 1e-6)) % 1.1
        return v + 0.16 * np.cos(k / 1.1 * 2 * math.pi)
    wood = Mat((0x1E1230, 0x3C2A5C, 0x5E4688, 0x866AB4, 0xB49ADC, 0xE8DAFF), spec=0.4)
    th = Mat((0x5A3E08, 0xB08418, 0xE8BC30, 0xFFE06A, 0xFFF6B4, 0xFFFFFF), glow=0.25, spec=0.5, gloss=8, fn=fn)
    objs = [O(lathe([(-3.6, 2.9), (-2.4, 3.6), (0, 3.9), (2.4, 3.6), (3.6, 2.9)], 0.7), th)]
    for y in (-4.4, 4.4):
        objs += [O(cyl(4.4, 0.75, 0.3), wood, (0, y, 0)), O(cyl(1.4, 0.5, 0.2), Mat(GOLD, metal=True), (0, y * 1.24, 0))]
    tail = bezier((3.4, -1.6, 1.4), (6.4, -1.2, 1.4), (5.8, -4.0, 1.4)) + bezier((5.8, -4.0, 1.4), (5.0, -6.6, 1.4), (7.2, -7.0, 1.4))[1:]
    return dict(objs=objs + [O(tube(tail, 0.38), th)], tilt=(18, 0, -14))


@icon("veil_silk")
def veil_silk():
    def fn(q, v, n):
        a, b = (q[:, 0] * 0.8 + q[:, 1] * 0.6), (-q[:, 0] * 0.35 + q[:, 1] * 0.94)
        k = np.where(b > 0.4 + 0.25 * q[:, 0], np.sin(a * 4.6 + b), np.sin(b * 4.8 - a * 0.8))
        return v + 0.14 * k
    m = Mat((0x3C3458, 0x7A70A2, 0xA89ECC, 0xD0C8EA, 0xEEEAFC, 0xFFFFFF), spec=0.4, gloss=6, amb=0.26, trans=0.15, fn=fn)
    tail = bezier((3.6, -3.2, 2), (7.0, -4.6, 2), (5.4, -6.2, 2)) + bezier((5.4, -6.2, 2), (3.4, -7.6, 2), (0.6, -6.6, 2))[1:]
    return dict(objs=[O(sphere(5.3), m, (-0.6, 0.6, 0)), O(tube(tail, 0.42), m)])


@icon("underside_key", shiny=True)
def underside_key():
    """Ключ Изнанки: головка-полумесяц с самоцветом, бородка из двух зубцов."""
    m = Mat((0x1E1238, 0x46308A, 0x7454C4, 0xA486EC, 0xD4C2FF, 0xFFFFFF), spec=0.8, gloss=10, amb=0.22)
    gold = Mat(GOLD, metal=True, spec=0.5)
    bow = cut(torus(3.2, 1.05), at(rbox(1.5, 1.6, 3, 0.1), (0, 3.4, 0)))
    objs = [O(bow, m, (0, 4.6, 0)), O(sphere(1.7), Mat(CYAN, spec=0.9, glow=0.4), (0, 5.0, 0.4)), O(sphere(0.95), m, (-1.9, 7.9, 0)), O(sphere(0.95), m, (1.9, 7.9, 0)), O(cyl(0.95, 5.2, 0.3), m, (0, -3.8, 0)),
            O(cyl(1.5, 0.5, 0.2), gold, (0, 0.4, 0)), O(cyl(1.3, 0.4, 0.15), gold, (0, -5.0, 0)), O(rbox(1.7, 0.75, 0.75, 0.2), m, (2.0, -8.0, 0)), O(rbox(1.35, 0.7, 0.75, 0.2), m, (1.7, -5.9, 0))]
    return dict(objs=objs, tilt=(0, 0, 45), size=15.0, edge=0.8)


@icon("parchment")
def parchment():
    text = ["aaaa.aaaaa.a", "............", "aa.aaaa.aaa.", "............", "aaaaa.aa.aa.", "............", "aaa.aaaa...."]
    pts = [(-4.6, 6.0), (-1.4, 6.5), (0.8, 6.0), (4.6, 6.4), (4.9, 3.4), (4.4, 1.4), (5.0, -1.6), (4.6, -5.8), (2.2, -5.4), (-0.4, -6.2), (-4.4, -5.8), (-5.0, -2.8), (-4.3, -0.4), (-5.0, 2.6)]
    m = Mat(PAPER, spec=0.03, amb=0.34, fn=lambda q, v, n: v + 0.09 * wave(q, 0.8, 2.0))
    curl = O(cyl(0.95, 4.3, 0.2), Mat(PAPER, amb=0.28), (0.1, 6.2, 0.7), (0, 0, 91))
    wax = O(lumpy(ell(1.8, 1.8, 0.9), 0.15, 1.3, 1.0), Mat((0x4A0A0A, 0x8E1818, 0xC83428, 0xEE6A50, 0xFFB094, 0xFFF0E8), spec=0.7, gloss=12), (2.6, -3.8, 1.0))
    return dict(objs=[O(slab(poly2(pts), 0.25, 0.08), m), curl, wax], dots=marks(text, 10, 9, {"a": 0x6A4E34}))


@icon("living_page")
def living_page():
    """Живая страница: лист изогнут волной, угол загнут внутрь, строки светятся золотом, внизу оборванный корешок."""
    ink = ramp(0x8A5A1A, 0xC88A28, 0xF0B840, 0xFFDC70, 0xFFF2B0, 0xFFFFE8)
    old = (0x2A160C, 0x5A3820, 0x80583A, 0xA47C54, 0xC4A074, 0xE2C89A)

    def fn(q, v, n):
        rows = np.zeros(len(q), bool)
        for i, y in enumerate((3.4, 1.7, 0.0, -1.7)):
            rows |= (np.abs(q[:, 1] - y - 0.25 * np.sin(q[:, 0] * 0.9)) < 0.3) & (q[:, 0] > -3.1 + 0.7 * (i % 2)) & (q[:, 0] < 3.2 - 1.1 * (i % 3)) & (np.sin(q[:, 0] * 2.3 + i * 2.1) > -0.7)
        return np.where(rows, 0.7, v - 0.1 + 0.07 * wave(q, 0.8, 1.5)), np.where(rows, 1, 0)
    pts = [(-4.4, 6.2), (-1.8, 6.6), (0.8, 6.1), (3.0, 6.4), (4.7, 4.4), (4.4, 1.2), (4.9, -2.0), (4.3, -5.6), (3.0, -5.0), (2.2, -6.2), (0.9, -5.2), (-0.4, -6.3), (-1.6, -5.4), (-2.9, -6.2), (-4.2, -5.4), (-4.9, -1.8), (-4.3, 1.8)]
    flat = slab(poly2(pts), 0.28, 0.08)
    sheet = O(lambda p: flat(np.stack([p[:, 0], p[:, 1], p[:, 2] - 0.75 * np.sin(p[:, 1] * 0.55 + 0.6) - 0.05 * p[:, 0] ** 2], axis=1)) * 0.75, Mat(old, ink, spec=0.04, amb=0.34, fn=fn))
    curl = O(cap((2.7, 6.1, 1.2), (4.7, 3.9, 1.3), 0.75, 0.55), Mat(PAPER, spec=0.08, amb=0.26))
    return dict(objs=[sheet, curl], tilt=(0, 0, -14))


@icon("brood_seed")
def brood_seed():
    """Зародыш: розовое яйцо-икринка, внутри свернулся детёныш."""
    m = Mat((0x5A1838, 0xA83C6A, 0xDC6E9A, 0xF8A6C4, 0xFFD8E6, 0xFFFFFF), spec=0.9, gloss=18, trans=0.55, amb=0.24)
    baby = ["...ggggg....", "..gGLLGGg...", ".gGLGGGGGg..", ".gGGGkGGGGg.", "gGGGGkGGGGg.", ".ggGGGGGGGGg", "...gggGGGGGg", ".gg...gGGGg.", ".gGgggGGGg..", "..gGGGGgg...", "...gggg....."]
    f = lathe([(-5.4, 0.3), (-4.8, 2.4), (-3.2, 3.9), (-1.0, 4.4), (1.4, 3.9), (3.6, 2.7), (5.0, 1.4), (5.6, 0.2)], 0.62)
    return dict(objs=[O(f, m, (0, 0, 0), (0, 0, -12))], dots=marks(baby, 10, 12, {"g": 0x3E8A50, "G": 0x86D886, "L": 0xD8FFC8, "k": 0x142A1A}))


@icon("brood_heart", shiny=True)
def brood_heart():
    """Сердце Выводка: студенистое сердце с тремя узелками дочерей и светящимся ядром."""
    heart = mirror([(0, 3.2), (1.2, 4.8), (2.9, 5.4), (4.8, 4.8), (6.0, 3.0), (6.0, 0.8), (4.8, -1.8), (2.6, -4.4), (0, -6.4)])
    jelly = Mat((0x34124A, 0x6A2C8C, 0x9E54C0, 0xCE8AE6, 0xF0C4FC, 0xFFFFFF), spec=0.9, gloss=14, trans=0.5)
    ball = lambda pal, p, r: O(sphere(r), Mat(pal, spec=0.9, gloss=14, trans=0.5, glow=0.2), p)
    return dict(objs=[O(puff(poly2(heart), 2.8, 3.4), jelly), ball((0x4A5A0A, 0x8AA818, 0xC0E03A, 0xE8FA80, 0xFFFFD0, 0xFFFFFF), (-4.7, 4.6, 1.6), 1.75), ball((0x2E3A1C, 0x5E7038, 0x90A458, 0xC2D486, 0xEAF6C0, 0xFFFFFF), (4.8, 4.5, 1.6), 1.75),
                      ball((0x5A1838, 0xB4447A, 0xEC7EAC, 0xFFB6D2, 0xFFE4F0, 0xFFFFFF), (0.2, -5.6, 1.6), 1.7), ball((0x1E5A3A, 0x4AC87A, 0x90F8A8, 0xD0FFD8, 0xFFFFFF, 0xFFFFFF), (0, 0.4, 2.2), 1.9)])


# ---------- навершия и древки посохов: формы те же, что у 3D-моделей (п. 4.107) ----------

COPPER = (0x3A1608, 0x7A3414, 0xB05A28, 0xD8824A, 0xF4B484, 0xFFECD8)
DARK = (0x08080E, 0x1A1A24, 0x30303E, 0x4C4A5E, 0x747088, 0xB4AEC8)


def collar(pal, metal=True):
    return O(lathe([(-7.2, 1.7), (-6.6, 2.2), (-5.9, 2.2), (-5.6, 1.7), (-4.6, 1.8), (-3.9, 2.5), (-3.3, 2.4), (-3.0, 1.6)], 0.7), Mat(pal, metal=metal, spec=0.5))


@icon("staff_cap_copper", shiny=True)
def cap_copper():
    """Полумесяц: два рога смыкаются кверху, местами патина."""
    pat = ramp(0x0E3A34, 0x1E6A5C, 0x3A9A86, 0x66C4AC, 0xA4E8D4, 0xF0FFFA)

    def fn(q, v, n):
        return v, np.where(wave(q, 0.75, 2.2) > 0.62, 1, 0)
    m = Mat(COPPER, pat, spec=0.6, gloss=10, amb=0.2, fn=fn)
    horn = bezier((0.8, -3.4, 0), (6.8, -2.6, 0), (5.2, 2.8, 0), 9) + bezier((5.2, 2.8, 0), (4.4, 5.6, 0), (1.5, 7.0, 0), 7)[1:]
    return dict(objs=[collar(COPPER)] + [O(tube([(g * x, y, 0) for x, y, _ in horn], 1.5, 0.35), m) for g in (-1, 1)] + [O(sphere(0.8), Mat(COPPER, metal=True), (g * 4.9, -1.2, 0.9)) for g in (-1, 1)])


@icon("staff_cap_gold", shiny=True)
def cap_gold():
    """Солнце: обод и языки пламени."""
    m = Mat(GOLD, spec=0.7, gloss=10, amb=0.22)
    objs = [collar(GOLD), O(torus(3.3, 1.05), Mat(GOLD, metal=True, spec=0.6), (0, 1.6, 0.4))]
    for i in range(9):
        a = 90 + (i - 4) * 33
        ray = [(-1.05, 3.4), (1.05, 3.4), (1.2, 4.6), (0.5, 5.6), (0.9, 7.0), (-0.5, 5.9), (-1.0, 4.7)] if i % 2 == 0 else [(-0.9, 3.4), (0.9, 3.4), (0.7, 4.6), (0.1, 5.8), (-0.6, 4.7)]
        objs.append(O(roof(poly2(ray), 0.8), m, (0, 1.6, 0), (0, 0, a - 90)))
    return dict(objs=objs)


@icon("staff_cap_starsilver", shiny=True)
def cap_starsilver():
    """Лунный серп, в развилке звезда на цепочке."""
    m = Mat(SILVER, spec=0.8, gloss=10, amb=0.22)
    moon = cut(at(ell(5.4, 5.4, 1.5), (0, 1.8, 0)), at(ell(4.4, 4.4, 9), (-1.7, 2.6, 0)))
    star = roof(poly2([((2.1 if i % 2 == 0 else 0.95) * math.cos(math.radians(90 - 36 * i)), (2.1 if i % 2 == 0 else 0.95) * math.sin(math.radians(90 - 36 * i))) for i in range(10)]), 1.0)
    return dict(objs=[collar(SILVER), O(moon, m, (0.4, 0, 0)), O(cap((-1.8, 6.6, 0), (-2.2, 4.4, 0), 0.24), Mat(SILVER)), O(star, Mat((0x2A5A9A, 0x6AB0EC, 0xA8DCFF, 0xDCF6FF, 0xFFFFFF, 0xFFFFFF), glow=0.5, spec=0.5), (-2.2, 2.8, 0.4))])


@icon("staff_cap_ether_steel", shiny=True)
def cap_ether():
    """Лилия: пять стальных лепестков, жилки светятся."""
    vein = ramp(*CYAN)

    def fn(q, v, n):
        k = (np.abs(q[:, 0]) < 0.32) & (q[:, 1] > 1.2) & (q[:, 1] < 8.0) & (n[:, 2] > 0)
        return np.where(k, 0.85, v), np.where(k, 1, 0)
    m = Mat(STEEL, vein, spec=0.7, gloss=9, amb=0.22, fn=fn)
    petal = poly2([(-0.7, 0), (0.7, 0), (1.5, 2.8), (1.45, 5.0), (0.8, 7.4), (0, 9.8), (-0.8, 7.4), (-1.45, 5.0), (-1.5, 2.8)])

    def bent(k):
        def f(p):
            q = p.copy()
            q[:, 0] = q[:, 0] - k * np.clip(q[:, 1], 0, 12) ** 2 * 0.03
            return roof(petal, 0.7)(q) * 0.85
        return f
    objs = [collar(STEEL), O(bent(0), m, (0, -3.0, 0))]
    for g in (-1, 1):
        objs += [O(bent(g * 0.8), m, (g * 0.4, -3.0, 0.5), (0, 0, -g * 20), 0.88), O(bent(g * 1.6), m, (g * 0.7, -3.2, 1.0), (0, 0, -g * 42), 0.74)]
    return dict(objs=objs)


@icon("staff_cap_silent", shiny=True)
def cap_silent():
    """Безмолвное: тёмная чаша, из неё два тернистых рога; верх открыт."""
    m = Mat(DARK, spec=0.9, gloss=12, amb=0.14)
    horn = bezier((1.2, -2.6, 0), (6.0, -2.6, 0), (5.0, 2.2, 0), 9) + bezier((5.0, 2.2, 0), (4.4, 4.4, 0), (5.8, 6.8, 0), 7)[1:]
    thorn = [((4.6, -1.2), (6.9, -1.8)), ((5.1, 1.2), (7.3, 1.8)), ((4.8, 2.9), (2.9, 4.2)), ((4.4, -0.6), (2.7, 0.8))]
    objs = [collar(DARK, False), O(lathe([(-3.6, 1.2), (-3.0, 2.4), (-2.2, 3.0), (-1.8, 2.8)], 0.7), m)]
    for g in (-1, 1):
        objs.append(O(union(tube([(g * x, y, 0) for x, y, _ in horn], 1.25, 0.25), *[cap((g * a[0], a[1], 0.2), (g * b[0], b[1], 0.3), 0.62, 0.12) for a, b in thorn]), m))
    return dict(objs=objs)


@icon(*[f"staff_shaft_{k}" for k in ("oak", "bone", "silverwood", "starsilver", "ether_steel", "void", "weaver")], shiny=True)
def shaft(name):
    """Древко наискось: свой материал сверху и снизу, посередине кожаная обмотка с кольцами."""
    kind = name[len("staff_shaft_"):]
    L = 9.6
    brass = Mat(GOLD if kind == "weaver" else SILVER if kind in ("starsilver", "ether_steel", "void") else BRASS, metal=True, spec=0.5)
    grip = Mat((0x1E0E06, 0x4A2814, 0x74441F, 0x9C6430, 0xC48C50, 0xECC08A), spec=0.2, fn=lambda q, v, n: v + 0.2 * np.sin((q[:, 1] + 0.32 * np.arctan2(q[:, 0], q[:, 2])) * 6.2))
    objs = [O(cyl(1.5, 1.9, 0.2), grip, (0, -1.4, 0)), O(cyl(1.85, 0.4, 0.15), brass, (0, 0.8, 0)), O(cyl(1.85, 0.4, 0.15), brass, (0, -3.6, 0)), O(lathe([(-L - 1.2, 0.2), (-L, 1.3), (-L + 1.2, 1.7), (-L + 1.6, 1.4)], 0.7), brass)]
    spin = lambda q: np.arctan2(q[:, 0], q[:, 2])
    if kind == "oak":
        bark = Mat((0x1E1006, 0x46280E, 0x6E441C, 0x94642E, 0xBC8C4C, 0xE6C080), fn=lambda q, v, n: v + 0.12 * np.sin(q[:, 1] * 1.6 + 5 * np.sin(q[:, 0] * 1.4)))
        f = lumpy(union(tube([(0, -L, 0), (0.25, -4, 0), (-0.2, 1, 0), (0.35, 5, 0), (0, L, 0)], 1.25, 1.55), at(sphere(1.75), (0.5, 4.6, 0)), at(sphere(1.6), (-0.3, -6.0, 0))), 0.16, 1.2, 1.0)
        leaf = Mat(LEAF, spec=0.4, trans=0.2)
        blade = lambda: puff(poly2([(0, 0), (1.3, 1.4), (1.2, 3.0), (0, 4.6), (-1.2, 3.0), (-1.3, 1.4)]), 0.5, 0.8)
        objs += [O(f, bark), O(tube([(1.0, 5.0, 0.6), (2.6, 6.4, 0.9)], 0.5, 0.35), bark), O(blade(), leaf, (2.3, 6.0, 1.2), (0, 0, -26), 0.85), O(blade(), leaf, (2.2, 6.0, 1.3), (0, 0, -96), 0.7)]
    elif kind == "bone":
        bone = Mat((0x3E3224, 0x8A7A5E, 0xBAAC8C, 0xDED4B8, 0xF6F0DE, 0xFFFFFF), spec=0.3, amb=0.26)
        vert = lambda y: union(at(lathe([(-0.95, 1.0), (-0.6, 1.75), (0.6, 1.75), (0.95, 1.0)], 0.7), (0, y, 0)), at(cap((-2.5, 0.3, 0), (2.5, 0.3, 0), 0.5), (0, y, 0)))
        objs += [O(union(cyl(1.0, L, 0.2), vert(-8.0), vert(-5.6), vert(2.8), vert(5.2)), bone)]
        skull = cut(union(at(ell(2.7, 2.5, 2.5), (0, 8.6, 0)), at(rbox(1.5, 1.0, 1.6, 0.4), (0, 6.6, 0.5))), at(sphere(0.85), (-1.15, 8.3, 2.3)), at(sphere(0.85), (1.15, 8.3, 2.3)))
        objs += [O(skull, bone)]
    elif kind == "silverwood":
        glow = ramp(0x1E7A74, 0x4ACCC0, 0x90F4E4, 0xD0FFF6, 0xFFFFFF, 0xFFFFFF)

        def fn(q, v, n):
            k = np.abs(((q[:, 1] * 0.55 + spin(q)) % (2 * math.pi)) - math.pi) < 0.3
            return np.where(k, 0.8, v), np.where(k, 1, 0)
        objs += [O(tube([(0, -L, 0), (-0.3, -4, 0), (0.25, 2, 0), (0, L, 0)], 1.2, 1.5), Mat((0x3A444E, 0x76848E, 0xA4B4BA, 0xCCD8DA, 0xEEF6F4, 0xFFFFFF), glow, spec=0.4, fn=fn, amb=0.26))]
        objs += [O(puff(poly2([(0, 0), (1.3, 1.6), (1.0, 3.4), (0, 5.0), (-1.0, 3.4), (-1.3, 1.6)]), 0.5, 0.8), Mat((0x1E5A50, 0x4A9A88, 0x84CCB8, 0xBCEEDC, 0xECFFF8, 0xFFFFFF), spec=0.4, trans=0.2), (0.9, 6.0, 1.2), (0, 0, a), 0.8) for a in (-50, 55)]
    elif kind == "starsilver":
        tw = lambda p: (np.hypot(p[:, 0], p[:, 2]) - 1.45 - 0.35 * np.cos(3 * (np.arctan2(p[:, 0], p[:, 2]) + p[:, 1] * 0.75))) * 0.6
        objs += [O(lambda p: np.maximum(tw(p), np.abs(p[:, 1]) - L), Mat(SILVER, spec=0.8, gloss=10, amb=0.2)), O(cyl(2.0, 0.5, 0.2), brass, (0, L, 0)), O(sphere(0.9), Mat((0x2A5A9A, 0x6AB0EC, 0xA8DCFF, 0xDCF6FF, 0xFFFFFF, 0xFFFFFF), glow=0.5), (0, 4.8, 1.4))]
    elif kind == "ether_steel":
        glow = ramp(*CYAN)

        def fn(q, v, n):
            k = np.abs(((q[:, 1] * 0.95 - spin(q)) % (2 * math.pi)) - math.pi) < 0.42
            return np.where(k, 0.82, v), np.where(k, 1, 0)
        objs += [O(cyl(1.35, L, 0.2), Mat(STEEL, glow, spec=0.7, gloss=10, fn=fn, amb=0.2)), O(lathe([(7.6, 1.4), (8.4, 2.3), (9.6, 2.6), (10.2, 1.8)], 0.7), Mat(STEEL, metal=True, spec=0.5))]
    elif kind == "void":
        m = Mat((0x0A0616, 0x2A1848, 0x4A2E7C, 0x7650B4, 0xAC84E8, 0xECD8FF), spec=0.9, gloss=8, amb=0.14)
        for y, h in ((-7.4, 3.0), (3.4, 3.2), (7.4, 3.4)):
            objs.append(O(crystal(6, 1.55, h * 1.15, 0.9, 15, back=0.9), m, (0, y - h / 2, 0)))
        objs.append(O(cyl(0.55, L, 0.1), Mat((0x5A1C8A, 0xA84CE0, 0xD890FF, 0xF6D0FF, 0xFFFFFF, 0xFFFFFF), glow=0.6)))
        objs += [O(crystal(4, 0.65, 2.4, 1.2, 20, back=1.2), m, (x, y, 1.0), (0, 0, a)) for x, y, a in ((2.6, 4.0, -12), (-2.6, 6.4, 14))]
    else:
        th = Mat((0x5A3E08, 0xB08418, 0xE8BC30, 0xFFE06A, 0xFFF6B4, 0xFFFFFF), glow=0.25, spec=0.4, gloss=8, fn=lambda q, v, n: v + 0.2 * np.cos((q[:, 1] + 0.25 * spin(q)) * 3.7))
        wood = Mat((0x1E1230, 0x3C2A5C, 0x5E4688, 0x866AB4, 0xB49ADC, 0xE8DAFF), spec=0.4)
        objs += [O(cyl(1.15, L, 0.2), wood), O(lathe([(2.4, 1.3), (3.4, 2.0), (5.2, 2.2), (7.0, 2.0), (8.0, 1.3)], 0.7), th), O(cyl(2.3, 0.4, 0.15), wood, (0, 2.0, 0)), O(cyl(2.3, 0.4, 0.15), wood, (0, 8.4, 0)), O(lathe([(-8.0, 1.2), (-7.2, 1.7), (-5.4, 1.7), (-4.6, 1.2)], 0.7), th)]
    return dict(objs=objs, tilt=(0, 0, -45), size=15.0)


# ---------- печати заклинаний: карточка, чернильный круг, объёмный знак и сургуч ступени ----------

ROCK = (0x1C1614, 0x40342E, 0x665850, 0x8E7E72, 0xBCAC9C, 0xF0E6DA)
FIRE = (0x6A1404, 0xC03A08, 0xF87418, 0xFFB03C, 0xFFE490, 0xFFFFF0)
WIND = (0x1E5A52, 0x3E9A8A, 0x74CCB8, 0xACF0DC, 0xE0FFF6, 0xFFFFFF)
ICE = (0x12406E, 0x2C82BC, 0x5CB8E8, 0x9CE2FC, 0xDCF8FF, 0xFFFFFF)
SPELLS = {"spark": (1, 0xE8572A), "rift": (1, 0x6A3AC8), "gust": (1, 0x5AA8A0), "lantern": (1, 0xE8A820), "growth": (1, 0x4AA838),
          "exchange": (2, 0xB08A28), "stasis": (2, 0x4A98D0), "wind_step": (2, 0x5AB098), "ward": (2, 0x4A7AC8), "frost_lance": (2, 0x4AA8DC), "mend": (2, 0x4ABF5A), "stone_spikes": (2, 0x9A7448),
          "wind_blades": (2, 0x5AB8A0), "quake": (2, 0xA88048), "drain": (2, 0xC02840), "ore_sense": (2, 0xD0A030), "levitate": (2, 0x7888D8), "ether_bridge": (2, 0x30A8CC),
          "chain_lightning": (3, 0x5A8AF0), "raise": (3, 0x8A7A5A), "transfer": (3, 0x8A5CD0), "vortex": (3, 0x8A4AD0), "meteor": (3, 0xF07020)}
WAX = {1: (0x3A1608, 0x7A3414, 0xB05A28, 0xD8824A, 0xF4B484, 0xFFECD8), 2: SILVER, 3: GOLD}


def curl(cx, cy, r, a0, turns, sg=1, z=0.0, n=16):
    """Завиток: дуга, которая закручивается к середине."""
    return [(cx + r * (1 - 0.8 * i / n) * math.cos(math.radians(a0 + sg * turns * 360 * i / n)), cy + r * (1 - 0.8 * i / n) * math.sin(math.radians(a0 + sg * turns * 360 * i / n)), z) for i in range(n + 1)]


def spell_sign(k):
    m = lambda pal, **kw: Mat(pal, **{**dict(spec=0.4, amb=0.3), **kw})
    if k == "spark":
        return [O(sym_flame(), m(FIRE, glow=0.25), (-0.2, -0.2, 0)), O(crystal(4, 0.55, 1.8, 0.9, 0, back=0.9), m(FIRE, glow=0.6), (-3.6, 1.6, 0)), O(crystal(4, 0.5, 1.6, 0.8, 0, back=0.8), m(FIRE, glow=0.6), (3.2, 2.2, 0))]
    if k == "rift":
        tear = [(0.9, 5.2), (1.4, 3.0), (2.6, 2.2), (1.9, 0.6), (2.9, -0.8), (1.2, -2.4), (0.6, -5.0), (-0.8, -3.0), (-2.4, -2.0), (-1.8, -0.4), (-2.8, 1.0), (-1.0, 2.6)]
        hole = [(x * 0.52, y * 0.66) for x, y in tear]
        return [O(flat(tear, 0.9, 0.9), m((0x2A0E5A, 0x6A34C0, 0xA06CF4, 0xD0AAFF, 0xF4E6FF, 0xFFFFFF), glow=0.4)), O(slab(poly2(hole), 0.5, 0.1), m((0x080414, 0x100828, 0x1A0E3C, 0x2A1858, 0x4A2E8A, 0x8A6AD0), spec=0), (0, 0, 0.8))]
    if k == "gust":
        lines = [[(-4.4, 1.5, 0), (-1.5, 1.6, 0)] + curl(1.3, 2.9, 1.35, -90, 0.95), [(-4.6, -0.5, 0), (0.5, -0.4, 0)] + curl(3.0, 0.7, 1.15, -90, 0.9), [(-3.8, -2.4, 0), (-0.8, -2.3, 0)] + curl(1.0, -3.4, 1.15, 90, 0.9, -1)]
        return [O(union(*[tube(q, 0.62, 0.34) for q in lines]), m(WIND))]
    if k == "lantern":
        gold = Mat(GOLD, metal=True, spec=0.5)
        return [O(lathe([(-2.8, 1.8), (-1.6, 2.5), (0.6, 2.4), (1.8, 1.6)], 0.7), Mat((0xA84C04, 0xF09010, 0xFFC038, 0xFFE888, 0xFFFFE0, 0xFFFFFF), glow=0.6)), O(cyl(2.2, 0.5, 0.2), gold, (0, -3.2, 0)), O(lathe([(1.6, 2.4), (2.2, 2.2), (3.4, 0.7), (3.7, 0.6)], 0.7), gold), O(torus(1.0, 0.32), gold, (0, 4.5, 0))]\
            + [O(cap((x, -3, 1.9), (x, 1.8, 1.8), 0.26), gold) for x in (-1.3, 1.3)]
    if k == "growth":
        leaf = m(LEAF, trans=0.2)
        blade = lambda: flat([(0, 0), (0.9, 1.6), (2.6, 2.6), (4.4, 2.4), (3.9, 0.7), (2.2, -0.4)], 0.7, 1.0)
        return [O(tube([(0, -3.4, 0), (0.2, -1.0, 0), (0, 1.0, 0)], 0.6, 0.5), leaf), O(blade(), leaf, (0, 0.4, 0.2)), O(blade(), leaf, (0, -0.2, 0.2), (0, 180, 0)), O(at(ell(0.9, 1.5, 0.8), (0, 2.6, 0)), m(LEAF, glow=0.35)), O(ell(3.6, 1.1, 1.5), m(ROCK), (0, -3.9, 0.3))]
    if k == "exchange":
        arc = lambda: union(tube([(3.3 * math.cos(math.radians(a)), 3.3 * math.sin(math.radians(a)), 0) for a in range(20, 141, 12)], 0.72), at(flat([(-1.7, -0.6), (1.7, -0.6), (0, 2.5)], 0.9, 0.9), (3.3 * math.cos(math.radians(150)), 3.3 * math.sin(math.radians(150)), 0), (0, 0, 55)))
        return [O(arc(), m(GOLD)), O(arc(), m((0x0E4A5A, 0x1E88A0, 0x48BCD0, 0x8AE4EE, 0xD0FAFC, 0xFFFFFF)), (0, 0, 0), (0, 0, 180)), O(rbox(1.05, 1.05, 1.05, 0.1), m(ROCK), (0, 0, 0.3), (30, 40, 0))]
    if k == "stasis":
        def fn(q, v, n):
            sand = (q[:, 1] < -1.4) | ((q[:, 1] > 0.3) & (q[:, 1] < 1.5))
            return v, np.where(sand, 1, 0)
        gold = Mat(GOLD, metal=True, spec=0.5)
        return [O(lathe([(-3.6, 2.3), (-2.4, 2.3), (-0.4, 0.55), (0.4, 0.55), (2.4, 2.3), (3.6, 2.3)], 0.6), Mat((0x1E5A8A, 0x54A4D8, 0x90D0F4, 0xC8EEFF, 0xF4FCFF, 0xFFFFFF), ramp(0x8A5A10, 0xD8A028, 0xF8CC50, 0xFFE890, 0xFFF8D0, 0xFFFFFF), spec=0.7, amb=0.3, fn=fn)), O(cyl(2.9, 0.5, 0.2), gold, (0, 3.9, 0)), O(cyl(2.9, 0.5, 0.2), gold, (0, -3.9, 0))]
    if k == "wind_step":
        boot = [(-1.0, 3.8), (1.9, 3.8), (1.7, 0.2), (3.0, -0.9), (4.4, -1.4), (4.6, -3.4), (-1.4, -3.4), (-1.2, -0.4)]
        wing = [flat([(0, 0), (-1.8, 0.9 + i * 0.1), (-3.9 + i * 0.7, 1.4), (-2.6, -0.3)], 0.6, 0.7) for i in range(3)]
        return [O(flat(boot, 1.2, 1.2), m((0x3A2008, 0x7A4A1C, 0xAE7434, 0xD8A05C, 0xF8D09A, 0xFFF4DC))), O(cap((-1.1, 3.5, 0.6), (2.0, 3.5, 0.6), 0.55), m(GOLD))] + [O(w, m(WIND), (-0.4, 1.8 - 1.5 * i, 1.0), (0, 0, -8 * i)) for i, w in enumerate(wing)]
    if k == "ward":
        return [O(sym_shield(), Mat(STEEL, metal=True, spec=0.5)), O(sphere(1.25), Mat(CYAN, glow=0.4, spec=0.8), (0, 0.6, 1.2))]
    if k == "frost_lance":
        lance = [(-0.7, -6.2), (0.7, -6.2), (1.1, -2.0), (2.0, 0.6), (0, 6.6), (-2.0, 0.6), (-1.1, -2.0)]
        flake = lambda x, y, r: O(roof(poly2([((r if i % 2 == 0 else r * 0.45) * math.cos(math.radians(30 * i)), (r if i % 2 == 0 else r * 0.45) * math.sin(math.radians(30 * i))) for i in range(12)]), 0.8), m(ICE, glow=0.5), (x, y, 0.3))
        return [O(roof(poly2(lance), 0.8), m(ICE, trans=0.2, amb=0.2), (0, 0, 0), (0, 0, -42)), flake(-2.9, 2.6, 1.5), flake(3.0, -2.4, 1.3)]
    if k == "mend":
        heart = mirror([(0, 2.6), (1.0, 3.8), (2.4, 4.2), (3.8, 3.5), (4.4, 1.9), (4.0, 0.2), (2.4, -1.9), (0, -4.2)])
        return [O(flat(heart, 1.9, 2.4), m((0x0E4A1E, 0x258A3A, 0x4CC460, 0x8CEC94, 0xD0FFCC, 0xFFFFFF), spec=0.8))]
    if k == "stone_spikes":
        return [O(crystal(5, r, h, h * 0.8, t), m(ROCK, amb=0.2), (x, -4.0, z), (6, 0, a)) for x, h, r, a, z, t in ((0.1, 9.0, 1.75, -2, 0, 10), (-3.0, 5.8, 1.35, 13, 0.6, 40), (3.1, 6.2, 1.4, -14, 0.5, 0))]
    if k == "vortex":
        arm = lambda a: tube([(r * math.cos(math.radians(a + 250 * (1 - r / 4.7))), r * math.sin(math.radians(a + 250 * (1 - r / 4.7))), 0) for r in np.linspace(4.7, 0.9, 15)], 0.5, 0.85)
        return [O(arm(a), m((0x2E0E5A, 0x6A2CB4, 0xA060EC, 0xD0A0FF, 0xF4E2FF, 0xFFFFFF))) for a in (0, 120, 240)] + [O(sphere(1.2), m((0x0A0418, 0x180A34, 0x2A1454, 0x44247C, 0x7A54C0, 0xE0CCFF)), (0, 0, 0.5))]
    if k == "wind_blades":
        blade = cut(at(ell(3.9, 4.1, 0.9), (0, 0, 0)), at(ell(3.9, 3.9, 9), (-1.8, 0, 0)))
        return [O(blade, m(WIND, amb=0.24), (x, y, z), (0, 0, 18), sc) for x, y, z, sc in ((0.6, 0.4, 0.6, 1.02), (-2.1, 0, 0.3, 0.8), (-4.3, -0.3, 0, 0.58))]
    if k == "quake":
        # Расколотая глыба: две половины разошлись, в щели светится жар
        left = [(-4.2, -3.2), (-0.9, -3.2), (-1.7, -1.2), (-0.5, 0.4), (-1.6, 1.9), (-1.0, 3.3), (-3.4, 3.0), (-4.4, 0.6)]
        right = [(0.7, -3.2), (4.2, -3.2), (4.5, 0.2), (3.2, 2.5), (0.9, 2.9), (0.2, 1.8), (1.3, 0.3), (0.0, -1.3)]
        hot = m(FIRE, glow=0.3, spec=0.0)
        return [O(flat(left, 1.6, 0.8), m(ROCK, amb=0.2), (-0.35, 0, 0), (0, 0, 7)), O(flat(right, 1.6, 0.8), m(ROCK, amb=0.2), (0.35, 0, 0), (0, 0, -7)), O(rbox(1.5, 3.0, 0.3, 0.2), hot, (0, -0.3, -0.9))]
    if k == "drain":
        red = m((0x4A0414, 0x9A1028, 0xD83048, 0xFF6C7C, 0xFFBCC0, 0xFFFFFF), spec=0.9, trans=0.3)
        return [O(sym_drop(), red, (0.4, -0.9, 0), (0, 0, 0), 0.92), O(sphere(0.85), red, (-3.0, 2.4, 0)), O(sphere(0.6), red, (-1.7, 4.2, 0)), O(sphere(0.7), red, (3.6, 2.6, 0))]
    if k == "meteor":
        w = lambda q: np.abs(wave(q, 0.95, 2.0)) < 0.13
        hot = Mat(ROCK, ramp(*FIRE), spec=0.2, amb=0.16, fn=lambda q, v, n: (np.where(w(q), 0.7, v), np.where(w(q), 1, 0)))
        out = flat([(-4.6, -0.6), (-3.4, 1.8), (-1.0, 2.4), (1.4, 5.0), (1.2, 2.8), (4.9, 4.9), (2.8, 1.2), (5.0, 1.4), (2.4, -1.0), (1.8, -3.4), (-0.6, -4.6)], 1.0, 1.4)
        core_ = flat([(-3.4, 0.4), (-1.2, 1.4), (2.6, 2.8), (1.2, -1.2), (0.2, -3.4)], 0.9, 1.2)
        return [O(out, Mat((0x6A1404, 0xB43408, 0xE8600E, 0xFF8A24, 0xFFB650, 0xFFE8A0), glow=0.3)), O(core_, Mat(FIRE, glow=0.62), (0, 0, 0.7)), O(lumpy(sphere(2.7), 0.2, 1.1, 1.0), hot, (-1.9, -1.9, 1.3))]
    if k == "ore_sense":
        gem = [(-1.7, 2.0), (1.7, 2.0), (3.4, 0.2), (0, -3.6), (-3.4, 0.2)]
        beam = lambda a: O(at(flat([(-0.5, 0), (0.5, 0), (0.12, 2.0), (-0.12, 2.0)], 0.5, 0.5), (0, 3.6, 0)), m(GOLD, glow=0.5), (0, 0, 0), (0, 0, a))
        return [O(roof(poly2(gem), 0.8, 1.7), m((0x6A4206, 0xC88812, 0xF8BE30, 0xFFE27C, 0xFFF8D0, 0xFFFFFF), spec=0.8, gloss=8), (0, -0.6, 0)), beam(0), beam(42), beam(-42)]
    if k == "levitate":
        sky = m((0x3A48A0, 0x7484E8, 0xA8B4FF, 0xD8DEFF, 0xFFFFFF, 0xFFFFFF))
        return [O(sym_feather(), m((0x4A58A0, 0x8C9CE0, 0xBCC8FA, 0xE4EAFF, 0xFFFFFF, 0xFFFFFF)), (0.3, 1.0, 0.4), (0, 0, 4), 1.05), O(tube([(-3.4, -3.6, 0), (-1.4, -3.0, 0), (0.8, -3.8, 0), (3.0, -3.2, 0)], 0.42), sky), O(tube([(0.4, -1.9, 0), (2.0, -1.4, 0), (3.8, -2.0, 0)], 0.4), sky)]
    if k == "ether_bridge":
        c = m(CYAN, glow=0.3)
        deck = [(x, 1.6 - 0.12 * x * x, 0) for x in np.linspace(-4.7, 4.7, 13)]
        return [O(rbox(0.62, 0.5, 1.5, 0.15), c, (x, 1.6 - 0.12 * x * x, 0), (30, 0, -14 * x)) for x in (-4.2, -2.8, -1.4, 0, 1.4, 2.8, 4.2)] + [O(tube([(x * 0.9, y - 1.9, -0.4) for x, y, _ in deck], 0.5), m(CYAN))] + [O(cap((g * 4.1, -0.9, 0), (g * 4.1, -3.6, 0), 0.85), m(CYAN)) for g in (-1, 1)]
    if k == "chain_lightning":
        el = Mat((0x1E3A9A, 0x3A6EE8, 0x74AAFF, 0xB8DCFF, 0xF4FBFF, 0xFFFFFF), glow=0.3, spec=0.5)
        zig = [(0.6, 4.4), (-2.0, -0.2), (-0.3, -0.2), (-1.5, -4.4), (2.0, 0.9), (0.3, 0.9), (2.3, 4.4)]
        return [O(flat(zig, 0.8, 0.6), el, (-1.9, 0.3, 0), (0, 0, 0), 1.0), O(flat(zig, 0.8, 0.6), el, (2.6, -0.5, 0), (0, 0, 0), 0.68)]
    if k == "raise":
        up = m((0x5A4210, 0xB08824, 0xE4BE48, 0xFFE68A, 0xFFF8D0, 0xFFFFFF), glow=0.25)
        return [O(rbox(1.35, 1.25, 1.35, 0.06), m(ROCK, amb=0.16), (1.3, y, 0), (24, 45, 0)) for y in (-3.4, -0.8, 1.8)] + [O(flat([(-0.6, -4.0), (0.6, -4.0), (0.6, 0.8), (1.9, 0.8), (0, 3.6), (-1.9, 0.8), (-0.6, 0.8)], 0.8, 0.7), up, (-2.9, 0.2, 0.5))]
    # transfer: якорь в кольце перехода
    st = m((0x2E1A5A, 0x6A44B4, 0x9C78E4, 0xCCB2FF, 0xF2E8FF, 0xFFFFFF), spec=0.6)
    hook = [(3.6 * math.cos(math.radians(a)), -0.4 + 3.6 * math.sin(math.radians(a)), 0) for a in range(200, 341, 14)]
    return [O(union(torus(1.0, 0.45), cap((0, -1, 0), (0, -8, 0), 0.62), cap((-1.7, -2.0, 0), (1.7, -2.0, 0), 0.5)), st, (0, 4.0, 0)), O(union(tube(hook, 0.68), *[at(flat([(-1.2, -0.5), (1.2, -0.5), (0, 1.9)], 0.8, 0.8), (g * 3.5, -1.4, 0), (0, 0, g * 8)) for g in (-1, 1)]), st)]


@icon(*[f"sigil_{k}" for k in SPELLS], shiny=True)
def sigil(name):
    kind = name[len("sigil_"):]
    tier, color = SPELLS[kind]
    c = rgb(color)
    ink = np.clip(np.stack([c * 0.3 + 10] * 2 + [c * 0.42 + 8] * 3 + [c * 0.55 + 10] * 4), 0, 255)

    def fn(q, v, n):
        r = np.hypot(q[:, 0], q[:, 1] - 0.3)
        ring = np.abs(r - 5.15) < 0.27
        halo = np.clip(1 - r / 5.4, 0, 1)
        return np.where(ring, 0.5, v + 0.06 * wave(q, 0.9, 1.0) + 0.05 * halo), np.where(ring, 1, np.where(r < 4.9, 2, 0))
    warm = np.clip(ramp(*PAPER) * 0.86 + c * 0.14, 0, 255)
    card = [(-6.0, 7.2), (3.6, 7.2), (6.0, 4.8), (6.0, -7.2), (-6.0, -7.2)]
    paper = Mat(ramp(*PAPER), ink, warm, spec=0.02, amb=0.36, fn=fn)
    objs = [O(slab(poly2(card), 0.3, 0.12), paper), O(slab(poly2([(3.6, 7.1), (3.7, 4.9), (5.9, 4.8)]), 0.25, 0.1), Mat(PAPER, amb=0.12, spec=0), (0, 0, 0.35))]
    for o in spell_sign(kind):
        o.pos = o.pos * 0.86 + np.array([0, 0.3, 1.0])
        o.s *= 0.86
        objs.append(o)
    wax = Mat(WAX[tier], spec=0.6, gloss=10, amb=0.22)
    objs.append(O(ell(2.35, 2.35, 1.3), wax, (5.0, -5.8, 2.2)))
    return dict(objs=objs, box=(-6.6, -8.2, 7.4, 7.2), size=14.8, edge=0.6)


# ---------- врата (п. 4.124) ----------

MOONSTONE = (0x24223A, 0x4A4866, 0x6E6C8E, 0x9492B2, 0xBAB8D2, 0xE8E6F6)


@icon("path_gate", shiny=True)
def path_gate():
    """Врата: арка из клиньев с золотыми поясами, в проёме закручен светящийся туман."""
    st = lambda tone: Mat(MOONSTONE, spec=0.25, gloss=8, amb=0.2 + tone, fn=lambda q, v, n: v + 0.07 * wave(q, 1.6, 2.0))
    gold = Mat(GOLD, metal=True, spec=0.6)
    objs = []
    for s in (-1, 1):
        objs += [O(rbox(1.75, 0.85, 1.7, 0.2), st(0.02), (s * 5.3, -6.4, 0)), O(cyl(1.35, 1.55, 0.2), st(0.0), (s * 5.3, -4.0, 0)), O(cyl(1.55, 0.42, 0.15), gold, (s * 5.3, -2.25, 0)),
                 O(cyl(1.3, 1.1, 0.2), st(0.04), (s * 5.3, -0.75, 0)), O(rbox(1.75, 0.55, 1.6, 0.2), st(0.08), (s * 5.3, 0.75, 0))]
    for k in range(7):
        th = math.radians(180 / 14 + 180 / 7 * k)
        w = poly2([(-0.95, -1.35), (0.95, -1.35), (1.42, 1.35), (-1.42, 1.35)])
        key = k == 3
        objs.append(O(slab(w, 1.75 if key else 1.4, 0.2), st(0.12 if key else 0.03 + 0.05 * (k % 2)), (5.0 * math.cos(th), 1.4 + 5.0 * math.sin(th) + (0.35 if key else 0), 0), (0, 0, math.degrees(th) - 90), 1.12 if key else 1.0))
    objs.append(O(ell(0.85, 1.05, 0.7), Mat((0x1A3A4A, 0x2E8A9A, 0x5CD0D0, 0xA0F4E8, 0xE8FFFA, 0xFFFFFF), glow=0.55, spec=0.6), (0, 6.9, 1.7)))
    hole = poly2([(-3.75, -7), (3.75, -7), (3.75, 1.4)] + [(3.75 * math.cos(math.radians(a)), 1.4 + 3.75 * math.sin(math.radians(a))) for a in range(15, 180, 15)] + [(-3.75, 1.4)])

    def swirl(q, v, n):
        # одна ветвь: две складывались в «S», три — в крючковатый крест
        x, y = q[:, 0], q[:, 1] + 1.4
        r, a = np.hypot(x, y * 0.8) + 0.3, np.arctan2(y * 0.8, x)
        k = 0.5 + 0.5 * np.sin(a + 5.2 * np.log(r) + 2.2)
        return 0.16 + 0.5 * k ** 1.5 + 0.55 * np.exp(-(r / 1.2) ** 2) + 0.18 * np.clip((np.abs(x) - 2.6) / 1.2, 0, 1)
    objs.append(O(slab(hole, 0.3, 0.1), Mat((0x1C0C34, 0x34206A, 0x5E3CB0, 0x8E66E0, 0xC4A4FA, 0xF8F0FF), glow=0.0, spec=0, fn=swirl), (0, 0, -0.5)))
    objs.append(O(rbox(5.0, 0.5, 1.5, 0.15), st(0.05), (0, -6.9, 0.3)))
    return dict(objs=objs, size=15.2)


def path_rune_scene():
    """Путевая руна: гладкий речной камень в золотой оправе-скобе, на лице вырезан завиток."""
    stone = lumpy(ell(5.0, 6.0, 2.4), 0.12, 0.5, 3.0)
    m = Mat(MOONSTONE, spec=0.45, gloss=10, amb=0.22, fn=lambda q, v, n: v + 0.06 * wave(q, 1.2, 5.0))
    pts = []
    for i in range(27):   # завиток от середины наружу
        a = math.radians(200 + i * 22)
        r = 0.35 + 0.125 * i
        x, y = r * math.cos(a), r * math.sin(a) * 1.12
        pts.append((x, y, 2.4 * math.sqrt(max(0.05, 1 - (x / 5.0) ** 2 - (y / 6.0) ** 2)) + 0.05))
    sign = O(tube(pts, 0.5, 0.42), Mat((0x3C3C3C, 0x6A6A6A, 0x9A9A9A, 0xCACACA, 0xF0F0F0, 0xFFFFFF), glow=0.62, spec=0.2))
    return [O(stone, m), sign], (0, 0, -16)


@icon("path_rune")
def path_rune():
    objs, _ = path_rune_scene()
    return dict(objs=objs)


def path_rune_sign():
    """Слой знака (серый — игра красит в цвет запомненных врат): только пиксели завитка."""
    objs, _ = path_rune_scene()
    im = render(objs)
    r, g, b = (im[..., i].astype(int) for i in range(3))
    im[~((abs(r - g) < 4) & (abs(g - b) < 4))] = 0
    return im


# ---------- настои, колбы и кухня (п. 4.126) ----------

BREWS = {
    "stoneskin": (0x3A2A1A, 0x6E5638, 0x9A7E58, 0xC2A67C, 0xE2CDA6, 0xFFF6DE),
    "phoenix": (0x5E0A04, 0xB42A08, 0xF0601A, 0xFF9A30, 0xFFD062, 0xFFF8C8),
    "stormblood": (0x0C1E5A, 0x1E46A8, 0x3C80E0, 0x74B8FF, 0xB4E2FF, 0xFFFFFF),
    "ether_tide": (0x04403E, 0x0C7A70, 0x1EB49C, 0x5CE4C4, 0xAAFBE2, 0xFFFFFF),
    "truesight": (0x2A1058, 0x5426A0, 0x8650D8, 0xB488F8, 0xDCC0FF, 0xFFFFFF),
    "honeyward": (0x6A2C02, 0xB05A06, 0xE48C14, 0xFFB62E, 0xFFDA70, 0xFFF8CC),
    "bounce": (0x0E4A14, 0x227E22, 0x48B036, 0x86E05A, 0xC0F898, 0xF6FFE0),
    "umbral": (0x0A0618, 0x1C1238, 0x32225E, 0x523C90, 0x8468C8, 0xD8C8FF),
}
BREW_GLASS = (0x2E4656, 0x688A9C, 0x9CBCCA, 0xC4DCE6, 0xE4F4F8, 0xFFFFFF)


def brew_glass(kind, level=0.5, extra=None, dark=False):
    """Склянка с настоем: ниже level — жидкость, у поверхности светлый мениск; extra(q, v) правит яркость жидкости."""
    def fn(q, v, n):
        low, line = q[:, 1] < level, np.abs(q[:, 1] - level) < 0.26
        inside = v + 0.06 + 0.1 * np.clip((q[:, 1] - level + 5) / 5, 0, 1)
        if extra:
            inside = extra(q, inside)
        return np.where(line, 0.9, np.where(low, inside, v * 0.8 + 0.2)), np.where(low | line, 1, 0)
    glass = (0x1C1A2E, 0x4A4668, 0x7E7AA0, 0xAEAACC, 0xD8D6EC, 0xFFFFFF) if dark else BREW_GLASS
    return Mat(glass, ramp(*BREWS[kind]), spec=0.9, gloss=22, trans=0.4, fn=fn, amb=0.26)


def cork(y, r=1.25, h=1.0):
    return O(lathe([(y, r * 0.85), (y + 0.6 * h, r), (y + 1.7 * h, r * 1.12), (y + 2.0 * h, r * 0.9)], 0.8), Mat(CORK, spec=0.05))


def neck_ring(y, r, mat, w=0.42):
    return O(torus_y(r, w), mat, (0, y, 0))


@icon("elixir_stoneskin", shiny=True)
def elixir_stoneskin():
    """Каменная кожа: приземистый гранёный флакон, оправленный в тёсаный камень, на дне песок."""
    def sand(q, v):
        return np.where(q[:, 1] < -3.2, 0.3 + 0.3 * grain(q, 0.6, 4), v)
    body = hull([((math.cos(math.radians(a)), 0, math.sin(math.radians(a))), 4.7) for a in range(0, 360, 60)]
                + [((math.cos(math.radians(a)), 0.9, math.sin(math.radians(a))), 4.4) for a in range(0, 360, 60)] + [((0, -1, 0), 5.0), ((0, 1, 0), 3.0)])
    stone = Mat(STONE, spec=0.12, fn=lambda q, v, n: v + 0.14 * (grain(q, 0.8, 2) - 0.5))
    foot = lumpy(cyl(5.3, 1.0, 0.4), 0.28, 0.9, 1.0)
    collar = lumpy(cyl(2.5, 0.7, 0.3), 0.18, 1.2, 3.0)
    pose = (14, 18, 0)
    return dict(objs=[O(body, brew_glass("stoneskin", 1.0, sand), (0, -1.4, 0), pose), O(foot, stone, (0, -6.2, 1.1), pose), O(cyl(1.7, 1.7, 0.1), brew_glass("stoneskin", -9), (0, 2.6, -0.4), pose),
                      O(collar, stone, (0, 2.3, -0.4), pose), cork(4.0, 1.5)])


@icon("elixir_phoenix", shiny=True)
def elixir_phoenix():
    """Искра Феникса: капля-пламя, внутри огонь от красного к золоту, пробка — золотой язык пламени."""
    def fire(q, v):
        return 0.25 + 0.075 * (q[:, 1] + 6) + 0.22 * wave(q, 0.55, 2.0) + 0.35 * (v - 0.3)
    flask = melt(1.4, at(sphere(4.6), (0, -2.0, 0)), at(ell(2.6, 3.4, 2.6), (0.5, 1.8, 0)), at(cyl(1.1, 1.6, 0.1), (0.5, 4.6, 0)))
    gold = Mat(GOLD, metal=True, spec=0.5)
    flame = melt(0.5, at(ell(1.5, 1.7, 1.2), (0.5, 7.2, 0)), at(ell(0.75, 1.7, 0.7), (1.2, 8.8, 0), (0, 0, -18)), at(ell(0.55, 1.1, 0.6), (-0.5, 8.2, 0), (0, 0, 16)))
    wing = lambda s: tube([(s * 1.6, -5.6, 3.0), (s * 3.6, -4.4, 2.8), (s * 4.7, -2.4, 1.6), (s * 4.9, -0.2, 0.6)], 0.55, 0.28)
    return dict(objs=[O(flask, brew_glass("phoenix", 2.6, fire)), O(flame, Mat(BREWS["phoenix"], glow=0.55, spec=0.3)), neck_ring(5.4, 1.35, gold), O(union(wing(-1), wing(1)), gold)])


@icon("elixir_stormblood", shiny=True)
def elixir_stormblood():
    """Громовая жила: гранёный кристалл-флакон, сквозь жидкость ломаная молния."""
    bolt = np.array([(-1.4, 4.0), (0.9, 1.3), (-0.8, 0.4), (1.2, -3.2), (0.1, -6.4)])

    def zap(q, v):
        d = np.full(len(q), 9.0)
        for a, b in zip(bolt, bolt[1:]):
            e, p = b - a, q[:, :2] - a
            t = np.clip((p @ e) / (e @ e), 0, 1)
            d = np.minimum(d, ln(p - t[:, None] * e))
        return np.where(d < 0.42, 1.0, np.where(d < 1.0, v * 0.7 + 0.32, v * 0.75))
    ring = [(math.cos(math.radians(a)), math.sin(math.radians(a))) for a in range(12, 372, 60)]
    gem = hull([((c, 0.62, z), 4.25) for c, z in ring] + [((c, -1.1, z), 3.4) for c, z in ring] + [((c, 0, z), 4.75) for c, z in ring] + [((0, -1, 0), 4.3)])
    body = union(at(gem, (0, -1.6, 0)), at(cyl(1.4, 1.6, 0.1), (0, 4.4, 0)))
    steel = Mat(STEEL, metal=True, spec=0.5)
    return dict(objs=[O(body, brew_glass("stormblood", 2.6, zap)), neck_ring(4.3, 1.55, steel, 0.5), cork(6.0, 1.3)])


@icon("elixir_ether_tide", shiny=True)
def elixir_ether_tide():
    """Эфирный прилив: шар-раковина, внутри закручена волна с гребнем."""
    def tide(q, v):
        r, a = np.hypot(q[:, 0], q[:, 1] + 1.6), np.arctan2(q[:, 1] + 1.6, q[:, 0])
        w = (a / (2 * np.pi) + r * 0.21) % 1
        return np.where(np.abs(w - 0.5) < 0.1, 0.8, np.where(np.abs(w - 0.36) < 0.09, 0.4, 0.5 + 0.35 * (v - 0.4)))
    flask = melt(0.9, at(ell(5.0, 4.8, 4.0), (0, -1.6, 0)), at(cyl(1.2, 2.2, 0.1), (0, 3.9, 0)))
    silver = Mat(SILVER, metal=True, spec=0.5)
    curl = tube([(5.2, -4.4, 0.5), (6.2, -1.8, 0.5), (5.8, 0.8, 0.5), (4.4, 2.0, 0.6), (3.5, 1.2, 0.8), (4.0, 0.4, 1.0)], 0.6, 0.35)
    return dict(objs=[O(flask, brew_glass("ether_tide", 1.6, tide)), O(curl, silver), neck_ring(4.4, 1.45, silver), cork(5.6, 1.3), O(cyl(2.6, 0.5, 0.3), silver, (0, -6.3, 0.4))])


@icon("elixir_truesight", shiny=True)
def elixir_truesight():
    """Око сумерек: высокая гранёная призма, внутри тает свет, пробка — аметистовая звезда."""
    def dawn(q, v):
        return np.clip(0.95 - np.abs(q[:, 1] + 1.0) * 0.13, 0.2, 1) * 0.75 + 0.3 * (v - 0.25)
    ring = [(math.cos(math.radians(a)), math.sin(math.radians(a))) for a in range(22, 382, 45)]
    body = union(hull([((c, 0, z), 3.4) for c, z in ring] + [((c, 0.9, z), 3.3) for c, z in ring] + [((0, -1, 0), 6.6)]), at(cyl(1.35, 1.3, 0.1), (0, 3.9, 0)))
    gem = lambda r: hull([((math.cos(math.radians(a)), math.sin(math.radians(a)), 0.55), r) for a in range(0, 360, 72)] + [((math.cos(math.radians(a)), math.sin(math.radians(a)), -0.55), r) for a in range(0, 360, 72)])
    gold = Mat(GOLD, metal=True, spec=0.5)
    return dict(objs=[O(body, brew_glass("truesight", 0.6, dawn)), O(cyl(3.7, 0.7, 0.3), gold, (0, -6.6, 0)), neck_ring(3.7, 1.5, gold, 0.5), O(cyl(1.7, 0.45, 0.2), gold, (0, 5.0, 0)),
                      O(gem(1.75), Mat(VIOLET, spec=0.9, gloss=12, glow=0.35), (0, 6.7, 0), (0, 0, 18))])


@icon("elixir_honeyward", shiny=True)
def elixir_honeyward():
    """Медовый покров: шестигранная баночка, полотняная крышка под бечёвкой, капля мёда на боку."""
    six = [(math.cos(math.radians(a)), 0, math.sin(math.radians(a))) for a in range(30, 390, 60)]
    body = hull([(p, 4.5) for p in six] + [((p[0], 1.1, p[2]), 5.1) for p in six] + [((p[0], -1.1, p[2]), 5.1) for p in six] + [((0, 1, 0), 4.4), ((0, -1, 0), 4.6)])
    cloth = Mat((0x5E2A10, 0x9A4A1C, 0xC87434, 0xE8A05C, 0xF8C88C, 0xFFECC8), spec=0.08, fn=lambda q, v, n: v + 0.12 * np.sin(np.arctan2(q[:, 2], q[:, 0]) * 11))
    lid = lathe([(-1.6, 5.0), (-0.9, 4.2), (-0.3, 3.7), (0.4, 3.9), (1.3, 3.3), (1.8, 1.2)], 0.6)
    drip = melt(0.7, at(ell(0.8, 1.6, 0.7), (1.6, 1.0, 4.6)), at(sphere(0.95), (1.6, -1.0, 4.7)))
    pose = (12, 14, 0)
    return dict(objs=[O(body, brew_glass("honeyward", 2.4), (0, -2.2, 0), pose), O(lid, cloth, (0, 4.0, -0.4), pose), O(torus_y(3.75, 0.42), Mat(LINEN), (0, 3.7, -0.4), pose), O(drip, Mat(BREWS["honeyward"], spec=0.9, gloss=14, trans=0.3), (0, 0.4, 0), pose)])


@icon("elixir_bounce", shiny=True)
def elixir_bounce():
    """Прыгучий студень: флакон из двух шаров, внутри студень с пузырями."""
    bub = [(-1.4, -4.2, 0.95), (1.6, -2.8, 0.7), (-0.2, -1.6, 0.5), (0.7, 2.0, 0.6), (-0.9, 3.0, 0.42)]

    def jelly(q, v):
        for x, y, r in bub:
            d = np.hypot(q[:, 0] - x, q[:, 1] - y)
            v = np.where(np.abs(d - r) < 0.24, 0.95, np.where(d < r, v + 0.12, v))
        return v
    flask = melt(1.0, at(ell(4.7, 4.1, 4.4), (0, -3.0, 0)), at(sphere(3.0), (0, 2.6, 0)), at(cyl(1.1, 1.5, 0.1), (0, 5.6, 0)))
    leaf = Mat(LEAF, spec=0.2)
    return dict(objs=[O(flask, brew_glass("bounce", 3.6, jelly)), O(torus_y(2.35, 0.5), leaf, (0, 0.6, 0)), O(ell(1.7, 0.75, 0.5), leaf, (2.6, 0.3, 1.8), (10, 20, -28)), cork(6.8, 1.2)])


@icon("elixir_umbral", shiny=True)
def elixir_umbral():
    """Сумеречный плащ: флакон-полумесяц тёмного стекла, внутри ночь и редкие звёзды."""
    def night(q, v):
        return np.where(grain(q + 40, 0.72, 9) > 0.955, 1.0, v * 0.75 + 0.03 * (q[:, 1] + 6))
    moon = cut(at(ell(5.6, 5.6, 2.7), (0, -1.4, 0)), at(sphere(4.3), (3.5, 0.9, 0)))
    flask = melt(0.6, moon, at(cyl(1.05, 2.0, 0.1), (-1.6, 4.9, 0)))
    silver = Mat(SILVER, metal=True, spec=0.5)
    chain = tube([(-1.6, 5.4, 1.2), (0.8, 4.6, 1.5), (2.6, 2.9, 1.4), (3.3, 1.2, 1.2)], 0.24)
    return dict(objs=[O(flask, brew_glass("umbral", 3.4, night, dark=True)), neck_ring(5.4, 1.3, silver), O(cap((-1.6, 6.8, 0), (-1.6, 8.2, 0), 1.15, 0.7), Mat(VIOLET, spec=0.7)), O(chain, silver), O(hull([((1, 1, 0.8), 0.75), ((-1, 1, 0.8), 0.75), ((1, -1, 0.8), 0.75), ((-1, -1, 0.8), 0.75), ((0, 0, -1), 0.6)]), Mat(SILVER, glow=0.6), (3.4, 0.2, 1.4))])


FLASK_LIQUID = {
    "stoneskin": lambda q, v: np.where(q[:, 1] < -4.0 + 0.5 * np.sin(q[:, 0] * 1.4), 0.25 + 0.35 * grain(q, 0.62, 4), v),
    "phoenix": lambda q, v: 0.32 + 0.07 * (q[:, 1] + 5) + 0.26 * wave(q, 0.6, 2.0) + 0.3 * (v - 0.3),
    "stormblood": lambda q, v: np.where(np.abs(q[:, 0] + 0.9 * np.abs(((q[:, 1] * 0.55) % 2) - 1) - 0.3) < 0.36, 1.0, v * 0.75),
    "ether_tide": lambda q, v: np.where(np.abs(((np.arctan2(q[:, 1] + 2.2, q[:, 0]) / (2 * np.pi) + np.hypot(q[:, 0], q[:, 1] + 2.2) * 0.22) % 1) - 0.5) < 0.09, 0.82, v * 0.85),
    "truesight": lambda q, v: np.clip(1.0 - np.hypot(q[:, 0], q[:, 1] + 2.2) * 0.17, 0.2, 1) * 0.8 + 0.25 * (v - 0.25),
    "honeyward": lambda q, v: v + 0.1 * np.sin(q[:, 1] * 1.5 + q[:, 0] * 0.4),
    "bounce": lambda q, v: np.where(grain(q + 20, 1.25, 5) > 0.86, 0.95, v),
    "umbral": lambda q, v: np.where(grain(q + 40, 0.72, 9) > 0.95, 1.0, v * 0.72),
}


@icon("throwing_flask", *[f"flask_{b}" for b in BREWS], shiny=True)
def throwing_flask(name):
    """Метательная колба: тонкий шар, горлышко обмотано бечёвкой, сургуч с хвостиком. Наклонена, будто уже летит."""
    kind = name[6:] if name.startswith("flask_") else None
    ball = melt(0.8, at(sphere(5.1), (0, -2.2, 0)), at(cyl(1.25, 2.0, 0.1), (0, 3.6, 0)))
    if kind:
        glass = brew_glass(kind, 0.4, FLASK_LIQUID[kind], dark=kind == "umbral")
        wax = Mat(BREWS[kind], spec=0.5, gloss=10)
    else:
        glass = Mat(BREW_GLASS, spec=0.95, gloss=20, trans=0.45, amb=0.2, fn=lambda q, v, n: v * 0.8 + 0.28 * (1 - np.clip(n[:, 2], 0, 1)) ** 2)
        wax = None
    twine = Mat(LINEN, spec=0.05, fn=lambda q, v, n: v + 0.16 * np.sin(q[:, 1] * 9 + np.arctan2(q[:, 2], q[:, 0]) * 1.0))
    objs = [O(ball, glass), O(cyl(1.75, 1.15, 0.4), twine, (0, 3.5, 0)), O(tube([(1.5, 3.2, 0.9), (2.9, 2.2, 1.6), (3.3, 0.6, 2.4)], 0.32, 0.24), twine)]
    if wax:
        objs.append(O(melt(0.6, at(ell(1.7, 1.0, 1.7), (0, 5.8, 0)), at(ell(0.55, 1.0, 0.6), (-0.9, 4.9, 1.3))), wax))
    else:
        objs.append(cork(5.0, 1.35))
    for o in objs:
        R = rot(0, 0, -24)
        o.pos, o.R = R @ o.pos, R @ o.R
    return dict(objs=objs)


# ---------- кухня ----------

CRUST = (0x3A1A08, 0x743A12, 0xA8602A, 0xCE8A46, 0xE8B474, 0xFCE2B4)
HONEY = (0x6A2C02, 0xB05A06, 0xE48C14, 0xFFB62E, 0xFFDA70, 0xFFF8CC)


def bowl(mat, pose):
    return O(cut(lathe([(-3.6, 2.6), (-3.0, 3.0), (-1.6, 5.0), (0.4, 6.4), (1.2, 6.6)], 0.7), at(ell(5.7, 3.6, 5.7), (0, 1.5, 0))), mat, (0, -1.6, 0), pose)


@icon("honey_gingerbread", shiny=False)
def honey_gingerbread():
    """Медовый пряник: пухлая пчёлка из теста, полоски и крылья — глазурью."""
    dough = Mat(CRUST, spec=0.12, fn=lambda q, v, n: v + 0.1 * (grain(q, 0.55, 3) - 0.5))
    ice = Mat((0xA08C78, 0xD8C8B4, 0xF0E6D8, 0xFFFAF0, 0xFFFFFF, 0xFFFFFF), spec=0.4)
    body = at(ell(3.6, 5.2, 1.5), (0, -1.2, 0))
    head = at(ell(2.6, 2.3, 1.4), (0, 4.4, 0))
    wings = [at(ell(3.3, 2.0, 1.1), (s * 4.0, 1.4, -0.3), (0, 0, s * 24)) for s in (-1, 1)]
    band = lambda y, w: tube([(-w, y + 0.25, 1.0), (-w * 0.4, y - 0.35, 1.55), (w * 0.4, y - 0.35, 1.55), (w, y + 0.25, 1.0)], 0.42)
    rim = [torus(1.0, 0.3)]
    objs = [O(melt(0.8, body, head, *wings), dough), O(union(band(0.7, 2.9), band(-1.8, 3.0), band(-4.2, 2.1)), ice)]
    for s in (-1, 1):
        objs.append(O(union(*[tube([(s * 2.6, 0.9, 0.9), (s * 5.2, 0.6, 0.7), (s * 6.4, 2.0, 0.6), (s * 5.2, 3.2, 0.7), (s * 3.2, 2.6, 0.9)], 0.3)]), ice))
        objs.append(O(sphere(0.42), Mat(INK, spec=0.6), (s * 1.1, 5.2, 1.3)))
    objs.append(O(tube([(-1.15, 3.95, 1.3), (-0.6, 3.25, 1.4), (0.6, 3.25, 1.4), (1.15, 3.95, 1.3)], 0.26), Mat(INK)))
    return dict(objs=objs, r=(0, 0, -14)) if False else dict(objs=objs)


@icon("glazed_salmon", shiny=True)
def glazed_salmon():
    """Рыба в меду: румяный кусок на листе, глазурь стекает каплями, сверху лепестки колокольчика."""
    flesh = Mat((0x6E2410, 0xB04A20, 0xE07838, 0xF8A45C, 0xFFCC94, 0xFFF0D8), spec=0.3, fn=lambda q, v, n: v - 0.2 * (np.abs(((q[:, 0] + 0.5 * np.abs(q[:, 1])) % 2.1) - 1.05) < 0.22))
    honey = Mat(HONEY, spec=0.95, gloss=14, trans=0.35, amb=0.28)
    leaf = Mat(LEAF, spec=0.2, fn=lambda q, v, n: v + 0.18 * (np.abs(q[:, 1]) < 0.22))
    fish = melt(0.6, at(ell(5.8, 2.7, 1.8), (-0.6, 0, 0)), at(ell(1.9, 1.4, 1.1), (5.0, 1.5, 0), (0, 0, 40)), at(ell(1.9, 1.4, 1.1), (5.0, -1.5, 0), (0, 0, -40)))
    glaze = melt(0.7, at(ell(4.6, 1.5, 1.2), (-0.9, 1.0, 1.2)), at(ell(0.8, 1.7, 0.7), (-2.8, -0.9, 1.6)), at(ell(0.7, 2.3, 0.7), (0.6, -1.3, 1.6)))
    pose = (0, 0, 26)
    return dict(objs=[O(ell(7.6, 3.9, 0.7), leaf, (0, -0.8, -2.0), pose), O(fish, flesh, (0, 0, 0), pose), O(glaze, honey, (0, 0, 0), pose), O(sphere(0.75), Mat((0x7A3A00, 0xE08A10, 0xFFC840, 0xFFF0A0, 0xFFFFFF, 0xFFFFFF), glow=0.4), (-3.2, 0.9, 2.6))])


@icon("fried_wonder_fish", shiny=True)
def fried_wonder_fish():
    """Жареная дивная рыба (п. 4.146): целая, с корочкой и надрезами, хвост кверху, рядом долька лимонного цвета и зелень."""
    crust = Mat((0x4A1C08, 0x8A4416, 0xC07828, 0xE4A446, 0xF8CC7C, 0xFFF0C8), spec=0.4, gloss=10,
                fn=lambda q, v, n: v - 0.42 * sum(((np.abs(q[:, 0] + 0.5 * q[:, 1] - c) < 0.30) & (np.abs(q[:, 1] - 0.2) < 1.5)) for c in (-2.0, 0.3, 2.4)) - 0.12 * np.clip(-q[:, 1] - 1.2, 0, 1))
    fin = Mat((0x5A2A0C, 0x9A5A1C, 0xCC8A34, 0xECB862, 0xFCE0A0, 0xFFF4D4), spec=0.2, fn=lambda q, v, n: v + 0.12 * np.sin(q[:, 1] * 5))
    lemon = Mat((0xA87E10, 0xDCB024, 0xF4D444, 0xFFEC84, 0xFFF9C8, 0xFFFFFF), spec=0.3, fn=lambda q, v, n: np.where(np.hypot(q[:, 0], q[:, 2]) > 1.9, 0.42, 0.72) + 0.22 * (np.hypot(q[:, 0], q[:, 2]) < 0.5))
    leaf = Mat(LEAF, spec=0.2)
    pose = (0, 0, 24)
    body = melt(0.7, at(ell(5.6, 3.0, 2.0), (-0.9, 0, 0)), at(ell(2.2, 1.5, 1.2), (3.9, 0.2, 0)))
    tail = melt(0.4, at(ell(2.3, 1.1, 0.6), (6.4, 1.6, 0), (0, 0, 46)), at(ell(2.3, 1.1, 0.6), (6.4, -1.3, 0), (0, 0, -40)))
    return dict(objs=[O(ell(3.2, 1.2, 0.5), leaf, (-4.6, -4.4, -1.6), (0, 0, 18)), O(ell(2.8, 1.0, 0.5), leaf, (0.4, -5.0, -1.6), (0, 0, -10)), O(cyl(2.4, 0.5, 0.2), lemon, (3.6, -4.0, 0.6), (78, 0, 14)),
                      O(tail, fin, (0, 0, 0), pose), O(at(ell(2.4, 1.2, 0.5), (-0.4, 3.0, -0.2), (0, 0, -12)), fin, (0, 0, 0), pose), O(body, crust, (0, 0, 0), pose),
                      O(sphere(0.62), Mat((0x2A1408, 0x4A2A14, 0x7A4A26, 0xE8D8B0, 0xFFF8E8, 0xFFFFFF)), (-4.9, -1.2, 1.9))])


@icon("fisher_chowder", shiny=True)
def fisher_chowder():
    """Рыбацкая похлёбка (п. 4.146): миска, светлый бульон, из него торчит хвост, картошка и зелень."""
    wood = Mat(WOOD, spec=0.15, fn=lambda q, v, n: v + 0.08 * np.sin(q[:, 1] * 4 + q[:, 0]))
    broth = Mat((0x7A5A34, 0xB08A56, 0xDCBE8A, 0xF2DEB4, 0xFFF2D8, 0xFFFFFF), spec=0.7, gloss=12)
    fish = Mat((0x1C3A66, 0x2E62A0, 0x5494D0, 0x8CC4EE, 0xC8E8FF, 0xFFFFFF), spec=0.6, fn=lambda q, v, n: v + 0.10 * np.sin(q[:, 1] * 4))
    pot = Mat((0x8A6A1C, 0xC09A34, 0xE8C85C, 0xF8E290, 0xFFF4C4, 0xFFFFFF), spec=0.25)
    leaf = Mat(LEAF, spec=0.2)
    pose = (34, 0, 0)
    R = rot(*pose)
    place = lambda x, z, y=0.6: tuple(R @ np.array((x, y, z)) + np.array((0, -1.6, 0)))
    tail = melt(0.45, at(ell(0.9, 2.2, 0.8), (0, 0, 0)), at(ell(2.0, 0.95, 0.5), (1.3, 2.7, 0), (0, 0, 42)), at(ell(2.0, 0.95, 0.5), (-1.3, 2.7, 0), (0, 0, -42)))
    return dict(objs=[bowl(wood, pose), O(ell(5.9, 0.7, 5.9), broth, place(0, 0, 0.3), pose), O(tail, fish, (-1.4, 2.8, 0.4), (0, 0, 14)), O(rbox(1.3, 0.9, 1.2, 0.35), pot, place(2.6, 0.2, 1.0), (30, 24, 8)),
                      O(rbox(1.1, 0.8, 1.0, 0.35), pot, place(0.6, 2.8, 0.9), (34, -30, 0)), O(ell(1.5, 0.5, 0.7), leaf, place(3.4, 2.4, 0.9), (20, 0, 30)), O(ell(1.3, 0.45, 0.6), leaf, place(-3.0, 2.6, 0.9), (20, 0, -26))])


@icon("forest_stew", shiny=False)
def forest_stew():
    """Лесное рагу: миска, грибные шляпки, морковь, зелень и блеск мёда."""
    wood = Mat(WOOD, spec=0.15, fn=lambda q, v, n: v + 0.08 * np.sin(q[:, 1] * 4 + q[:, 0]))
    broth = Mat((0x4A2408, 0x7E4412, 0xB06C22, 0xD8963A, 0xF0C06C, 0xFFEBB8), spec=0.7, gloss=12)
    mush = Mat((0x4A2C1A, 0x7E5232, 0xAE7E54, 0xD2A87C, 0xEED0A8, 0xFFF4DC), spec=0.2)
    car = Mat((0x7A2A04, 0xC4560C, 0xF08020, 0xFFA850, 0xFFD094, 0xFFF0D8), spec=0.3)
    leaf = Mat(LEAF, spec=0.2)
    pose = (34, 0, 0)
    R = rot(*pose)
    place = lambda x, z, y=0.6: tuple(R @ np.array((x, y, z)) + np.array((0, -1.6, 0)))
    cap_ = melt(0.3, at(cut(ell(2.2, 1.7, 2.2), at(rbox(4, 2, 4), (0, -2.1, 0))), (0, 0.3, 0)), at(cyl(0.8, 0.9, 0.2), (0, -0.5, 0)))
    return dict(objs=[bowl(wood, pose), O(ell(5.9, 0.7, 5.9), broth, place(0, 0, 0.3), pose), O(cap_, mush, place(-2.4, -0.8, 1.0), (40, 0, 22)), O(cap_, mush, place(2.2, -2.0, 1.0), (30, 0, -26), 0.8),
                      O(cyl(1.25, 0.5, 0.2), car, place(1.3, 1.6, 1.0), (50, 0, 14)), O(cyl(1.05, 0.5, 0.2), car, place(-0.6, 2.9, 0.9), (62, 0, -20)), O(ell(1.5, 0.5, 0.7), leaf, place(3.6, 0.6, 1.0), (20, 0, 34)), O(ell(1.3, 0.45, 0.6), leaf, place(-3.4, 2.0, 0.9), (20, 0, -30))])


@icon("glowcap_soup", shiny=True)
def glowcap_soup():
    """Суп из светошляпников: каменная чаша, бульон светится, в нём плавает шляпка."""
    stone = Mat(STONE, spec=0.15, fn=lambda q, v, n: v + 0.12 * (grain(q, 0.8, 2) - 0.5))
    broth = Mat((0x0A3A4A, 0x147A8C, 0x2CB4C0, 0x6CE4E0, 0xB8FBF4, 0xFFFFFF), glow=0.4, spec=0.6)
    capm = Mat((0x123A6A, 0x2262A8, 0x4C98E0, 0x8CCCFF, 0xC8ECFF, 0xFFFFFF), glow=0.35, spec=0.6)
    pose = (34, 0, 0)
    R = rot(*pose)
    place = lambda x, z, y=0.6: tuple(R @ np.array((x, y, z)) + np.array((0, -1.6, 0)))
    cap_ = melt(0.3, at(cut(ell(2.5, 2.2, 2.5), at(rbox(4, 2, 4), (0, -2.1, 0))), (0, 0.3, 0)), at(cyl(0.8, 1.0, 0.2), (0, -0.6, 0)))
    steam = [O(tube([(x, 3.4, -2), (x + 0.8, 4.8, -2), (x - 0.4, 6.2, -2), (x + 0.5, 7.6, -2)], 0.42, 0.18), Mat((0x5A9AA8, 0x8CCCD4, 0xB8EAEC, 0xDCFAF8, 0xFFFFFF, 0xFFFFFF), glow=0.55)) for x in (-1.8, 2.0)]
    return dict(objs=[bowl(stone, pose), O(ell(5.9, 0.7, 5.9), broth, place(0, 0, 0.3), pose), O(cap_, capm, place(-1.7, 0.2, 1.0), (38, 0, 16)), O(cap_, capm, place(2.4, 1.0, 0.8), (38, 0, -24), 0.62)] + steam)


@icon("jelly_treat", shiny=True)
def jelly_treat():
    """Лакомый студень: дрожащая горка на блюдце-листе, внутри ягода-огонёк."""
    def jel(q, v, n):
        d = np.hypot(q[:, 0] - 0.6, q[:, 1] + 0.6)
        return np.where(d < 1.35, 0.85 - 0.2 * d, v), np.where(d < 1.35, 1, 0)
    jelly = Mat(BREWS["bounce"], (0x7A1048, 0xC02A78, 0xF060A8, 0xFF9CCC, 0xFFD0E8, 0xFFFFFF), spec=0.95, gloss=12, trans=0.5, amb=0.3, fn=jel)
    leaf = Mat(LEAF, spec=0.2, fn=lambda q, v, n: v + 0.16 * (np.abs(q[:, 0]) < 0.25))
    base = lathe([(-3.4, 4.9), (-2.8, 5.2), (0.8, 4.2), (2.0, 3.5), (2.7, 2.2)], 0.7)

    def dome(p):  # гранёная форма для желе: мягкие дольки по кругу
        k = 1 - 0.05 * np.cos(np.arctan2(p[:, 2], p[:, 0]) * 9)
        return base(p * np.stack([k, np.ones_like(k), k], 1))
    cream = Mat((0x7A5A4A, 0xB89A84, 0xDCC6B0, 0xF4E6D4, 0xFFF8EC, 0xFFFFFF), spec=0.4)
    berry = Mat((0x5A0A30, 0x9A1C54, 0xD83C80, 0xFF74AC, 0xFFB4D4, 0xFFFFFF), spec=0.9, gloss=14)
    pose = (22, 8, 0)
    return dict(objs=[O(ell(7.3, 0.75, 7.3), cream, (0, -4.4, 0), pose), O(ell(6.0, 0.6, 6.0), leaf, (0, -3.9, 0.1), pose), O(dome, jelly, (0, -0.2, 0), pose),
                      O(sphere(1.45), berry, (0.2, 3.4, 1.0)), O(ell(1.2, 0.4, 0.7), Mat(LEAF), (1.5, 4.7, 0.9), (0, 0, 30))])


@icon("caramel_comb", shiny=True)
def caramel_comb():
    """Соты в карамели: ломтик сот на палочке, карамель натекла снизу."""
    a = [(math.cos(math.radians(t)), math.sin(math.radians(t)), 0) for t in range(30, 390, 60)]
    cell = lambda x, y, r=1.75: at(hull([(p, r) for p in a] + [((0, 0, 1), 1.3), ((0, 0, -1), 1.3)]), (x, y, 0))
    pts = [(0, 0)] + [(3.55 * math.cos(math.radians(t)), 3.55 * math.sin(math.radians(t))) for t in range(0, 360, 60)]
    wax = Mat((0x5E2E04, 0xA05C0C, 0xD0881C, 0xF0B038, 0xFFD46A, 0xFFF4C0), spec=0.35, gloss=10)
    honey = Mat(HONEY, spec=0.95, gloss=12, trans=0.35, amb=0.3)
    full = union(*[cell(x, y, 1.85) for x, y in pts])
    comb = cut(full, *[at(cell(0, 0, 1.32), (x, y, 1.5)) for x, y in pts])
    fill = union(*[at(ell(1.35, 1.35, 0.75 if i % 3 else 0.3), (x, y, 0.45)) for i, (x, y) in enumerate(pts)])
    car = Mat((0x3A1404, 0x74300A, 0xAE5614, 0xDC822A, 0xF8B45C, 0xFFE8B8), spec=0.9, gloss=12, trans=0.2)
    drip = melt(0.8, at(ell(4.9, 1.7, 1.7), (0, -3.9, 0.2)), at(ell(0.8, 1.6, 0.9), (-3.0, -5.2, 0.6)), at(ell(0.7, 1.2, 0.8), (2.2, -5.4, 0.6)))
    objs = [O(cap((0, -4.5, -0.2), (0, -11.0, -0.2), 0.55), Mat(WOOD)), O(comb, wax), O(fill, honey), O(drip, car)]
    for o in objs:
        R = rot(0, 0, -32)
        o.pos, o.R = R @ (o.pos + np.array((0, 1.6, 0))), R @ o.R
    return dict(objs=objs)


@icon("evening_tea", shiny=True)
def evening_tea():
    """Вечерний настой: глиняная чашка с ручкой, янтарный чай, в нём цветок, пар завитком."""
    clay = Mat((0x34140A, 0x6E3018, 0xA0522E, 0xC87C50, 0xE6AC82, 0xFCE0C4), spec=0.3, fn=lambda q, v, n: v + np.where(np.abs(q[:, 1] + 0.4) < 0.42, 0.2, 0))
    tea = Mat(HONEY, spec=0.7, gloss=12, glow=0.18)
    pose = (26, 0, 0)
    R = rot(*pose)
    cup = cut(lathe([(-3.8, 2.6), (-3.2, 3.6), (-1.0, 4.4), (2.2, 4.6), (2.6, 4.7)], 0.75), at(cyl(3.8, 3.4, 0.4), (0, 1.0, 0)))
    ear = at(torus(1.9, 0.6), (5.2, -0.4, 0))
    top = tuple(R @ np.array((0, 1.5, 0)) + np.array((-0.8, -1.8, 0)))
    petal = [at(ell(1.05, 0.35, 0.55), (0.9 * math.cos(math.radians(t)), 0, 0.9 * math.sin(math.radians(t))), (0, -t, 0)) for t in range(0, 360, 72)]
    steam = [O(tube([(x, 3.0, -2), (x + 0.9, 4.4, -2), (x - 0.3, 5.9, -2), (x + 0.6, 7.4, -2)], 0.45, 0.18), Mat((0x9A8C80, 0xC4B8AC, 0xE0D8CE, 0xF4EFE8, 0xFFFFFF, 0xFFFFFF), glow=0.55)) for x in (-2.4, 0.8)]
    return dict(objs=[O(union(cup, ear), clay, (-0.8, -1.8, 0), pose), O(ell(3.95, 0.5, 3.95), tea, top, pose), O(union(*petal), Mat((0x4A2A6A, 0x7A4EA8, 0xA87CD8, 0xD0B0F4, 0xECDCFF, 0xFFFFFF)), (top[0] + 0.7, top[1] + 0.5, top[2] + 1.2), (40, 10, 0))] + steam)


@icon("honey_cake", shiny=False)
def honey_cake():
    """Медовый пирог: круглый, корж и крем слоями, сверху мёд стекает по бокам, вырезан ломтик."""
    def layers(q, v, n):
        side = np.abs(n[:, 1]) < 0.7
        s = np.where(np.abs(((q[:, 1] + 3.0) % 2.0) - 1.0) < 0.34, 1, 0)
        return np.where(side & (s == 1), v + 0.12, v + 0.08 * (grain(q, 0.6, 2) - 0.5)), np.where(side, s, 0)
    sponge = Mat(CRUST, (0xA8906C, 0xD8C8A4, 0xF2E8CE, 0xFFFBEE, 0xFFFFFF, 0xFFFFFF), spec=0.1, fn=layers)
    honey = Mat(HONEY, spec=0.95, gloss=12, trans=0.3, amb=0.3)
    wedge = lambda p: np.maximum(-p[:, 0] * math.cos(math.radians(8)) - p[:, 2] * 0.14, -(p[:, 2] * math.cos(math.radians(20)) - p[:, 0] * 0.34))
    cake = cut(cyl(6.2, 2.7, 0.5), wedge)
    lip = cut(melt(0.6, at(cyl(6.3, 0.6, 0.5), (0, 2.6, 0)), *[at(ell(0.9, 1.3 + 0.5 * (i % 3), 0.8), (6.1 * math.cos(math.radians(a)), 1.6 - 0.3 * (i % 3), 6.1 * math.sin(math.radians(a)))) for i, a in enumerate(range(96, 380, 32))]), wedge)
    pose = (30, -10, 0)
    R = rot(*pose)
    objs = [O(cake, sponge, (0, -1.0, 0), pose), O(lip, honey, (0, -1.0, 0), pose)]
    for a in (150, 210, 270):
        objs.append(O(sphere(0.95), Mat((0x7A2A04, 0xC4560C, 0xF08020, 0xFFA850, 0xFFD094, 0xFFFFFF), spec=0.6, glow=0.2), tuple(R @ np.array((3.6 * math.cos(math.radians(a)), 3.4, 3.6 * math.sin(math.radians(a)))) + np.array((0, -1.0, 0)))))
    return dict(objs=objs)


# ---------- большие машины (п. 4.132) ----------

def heap(pal, seed, second=None):
    """Молотый металл: горка зёрен, крупные внизу, мелочь по краям."""
    rnd = random.Random(seed)
    objs = [O(ell(5.4, 2.5, 3.6), Mat(pal, spec=0.35, amb=0.05, fn=lambda q, v, n: v + 0.3 * (grain(q, 1.5, seed) - 0.5)), (0, -3.6, -0.6))]
    rows = ((8, -4.6, 5.0, 1.45), (6, -2.6, 3.7, 1.4), (4, -0.8, 2.2, 1.35), (1, 1.2, 0.0, 1.5))
    for n, y, r, s in rows:
        for i in range(n):
            a = math.radians(360 / n * (i + 0.5 * (n % 4 == 0)) + rnd.uniform(-9, 9))
            x, z = r * math.cos(a), 2.6 * math.sin(a)
            if z < -1.4 and y < 0:
                continue
            k = s * rnd.uniform(0.86, 1.14)
            m = Mat(second if second and rnd.random() < 0.3 else pal, spec=0.75, gloss=12, amb=rnd.uniform(0.14, 0.3))
            objs.append(O(lumpy(inter(sphere(k), hull([((rnd.gauss(0, 1), rnd.gauss(0, 1), rnd.gauss(0.6, 1)), k * 0.78) for _ in range(5)])), 0.1, 1.2, i + y), m, (x, y, z), (rnd.uniform(0, 90), rnd.uniform(0, 90), 0)))
    for x, y in ((-6.4, -5.6), (6.3, -5.4), (4.4, -6.3)):
        objs.append(O(lumpy(sphere(0.75), 0.12, 1.5, x), Mat(pal, spec=0.7, amb=0.2), (x, y, 1.6)))
    return dict(objs=objs, size=15.0)


@icon("crushed_iron")
def crushed_iron():
    return heap((0x3A3236, 0x6E6468, 0xA49A9C, 0xCEC6C4, 0xEEE8E4, 0xFFFFFF), 4, (0x4A2E24, 0x8A5C46, 0xBE8A6C, 0xE0B496, 0xF4D8C4, 0xFFFFFF))


@icon("crushed_gold")
def crushed_gold():
    return heap(GOLD, 11, (0x5A2E08, 0xA05C10, 0xD8901C, 0xF8C03C, 0xFFE48A, 0xFFFFF0))


@icon("crushed_copper")
def crushed_copper():
    return heap(COPPER, 23, (0x16403A, 0x2C6E60, 0x4C9A84, 0x78C2A8, 0xB0E4CE, 0xF0FFF8))


@icon("crushed_ash_iron")
def crushed_ash_iron():
    return heap((0x17131E, 0x342E3C, 0x544B58, 0x7A6E78, 0xA2959A, 0xD8CCCE), 31, (0x4A1204, 0x8A2408, 0xD0480C, 0xFF7A1E, 0xFFB04A, 0xFFE8A0))


@icon("rune_millstones", shiny=True)
def rune_millstones():
    """Рунные жернова: чаша из лунного мрамора, над ней два каменных катка в латунной дуге, сверху раструб из старой меди."""
    st = lambda a: Mat((0x343A4C, 0x626B82, 0x929CB2, 0xBAC4D6, 0xDCE4F0, 0xFFFFFF), spec=0.22, amb=a, fn=lambda q, v, n: v + 0.08 * wave(q, 1.5, 3.0))
    gr = Mat((0x3C3632, 0x665E58, 0x8E857C, 0xB2A99E, 0xD2CABE, 0xF2ECE2), spec=0.25, amb=0.2, fn=lambda q, v, n: v + 0.12 * (grain(q, 1.3, 5) - 0.5))
    br, cu = Mat(BRASS, metal=True, spec=0.6), Mat((0x12302E, 0x235A52, 0x3A8474, 0x5CB09A, 0x92DCC4, 0xE0FFF4), metal=True, spec=0.4)
    tilt = (24, 0, 0)
    objs = [O(cyl(6.6, 1.0, 0.3), st(0.06), (0, -5.6, 0), tilt), O(cyl(6.9, 0.35, 0.2), br, (0, -4.6, 0), tilt), O(cyl(6.3, 1.1, 0.4), st(0.18), (0, -3.4, 0), tilt), O(cyl(5.2, 0.3, 0.1), gr, (0, -2.2, 0.4), tilt)]
    yaw = math.radians(44)   # водило повёрнуто: ближний каток виден с торца, дальний выглядывает из-за столпа
    turn = lambda d, y: (-d * math.cos(yaw), y - 0.3 * d * math.sin(yaw), d * math.sin(yaw))
    dim = Mat((0x2C2826, 0x4A4440, 0x6C645E, 0x8E857C, 0xAEA59A, 0xD0C8BC), spec=0.2, amb=0.08)
    for d, m in ((4.5, gr), (-4.5, dim)):
        objs.append(O(cyl(3.0, 1.25, 0.5), m, turn(d, 0.7), (44, 0, 90)))
    objs.append(O(cyl(0.9, 1.7, 0.25), br, turn(4.7, 0.7), (44, 0, 90)))
    arc = [turn(6.0 * math.cos(math.radians(a)), 0.9 + 4.4 * math.sin(math.radians(a))) for a in range(0, 181, 15)]
    objs += [O(tube(arc, 0.62), br), O(cyl(1.15, 3.6, 0.2), br, (0, 1.4, -0.6)),
             O(lathe([(4.2, 1.2), (4.9, 2.4), (5.6, 3.5), (7.0, 3.6)], 0.3), cu, (0, -0.2, 0), (16, 0, 0)), O(lathe([(6.5, 4.1), (7.4, 4.1)], 0.3), br, (0, -0.2, 0), (16, 0, 0)), O(ell(2.6, 0.5, 2.2), Mat((0x0E2A30, 0x1E6E6A, 0x44B8A8, 0x86ECD8, 0xD8FFF6, 0xFFFFFF), glow=0.5), (0, 7.0, 0.6), (16, 0, 0))]
    objs.append(O(ell(0.95, 0.95, 0.5), Mat((0x1A4A4A, 0x2E9A90, 0x5CE0CC, 0xA0FCEA, 0xE8FFFA, 0xFFFFFF), glow=0.6), (0, -4.3, 6.4)))
    return dict(objs=objs, box=(-7.8, -8.2, 7.8, 9.0), size=17.2)


@icon("ether_furnace", shiny=True)
def ether_furnace():
    """Эфирный горн: кирпичный домик под синей черепицей, тёмная арка с огнём, медный дымник."""
    def bricks(q, v, n):
        row = np.floor((q[:, 1] + 20) / 1.5)
        seam = (np.mod(q[:, 1] + 20, 1.5) < 0.36) | (np.mod(q[:, 0] + 20 + 1.4 * np.mod(row, 2), 2.8) < 0.36)
        return v + 0.05 * wave(q, 1.7, 2.0) - 0.20 * seam

    def tiles(q, v, n):
        row = np.floor((q[:, 1] + 20) / 1.45)
        t = np.mod(q[:, 1] + 20, 1.45)
        return v + 0.13 * (t - 0.8) - 0.12 * (np.mod(q[:, 0] + 20 + 0.95 * np.mod(row, 2), 1.9) < 0.34)
    clay = Mat((0x4A1E1A, 0x7A3426, 0xA04A34, 0xBE6648, 0xD88C68, 0xF6C0A0), spec=0.1, amb=0.2, fn=bricks)
    roof = Mat((0x10143A, 0x1E2860, 0x303E8C, 0x4A5CB4, 0x7488D8, 0xBCCCFF), spec=0.25, amb=0.22, fn=tiles)
    dk = lambda a: Mat((0x18141E, 0x342E3C, 0x544C5A, 0x7A707E, 0xA49AA4, 0xDCD4DA), spec=0.3, amb=a)
    br, cu = Mat(BRASS, metal=True, spec=0.6), Mat((0x12302E, 0x235A52, 0x3A8474, 0x5CB09A, 0x92DCC4, 0xE0FFF4), metal=True, spec=0.4)
    objs = [O(rbox(5.7, 3.6, 4.6, 0.25), clay, (0, -3.2, 0)), O(rbox(6.5, 0.75, 5.4, 0.2), dk(0.08), (0, -6.5, 0)),
            O(slab(poly2([(-7.1, 0.0), (7.1, 0.0), (6.6, 1.2), (3.0, 4.6), (-3.0, 4.6), (-6.6, 1.2)]), 4.6, 0.3), roof, (0, 0, 0.6)),
            O(rbox(1.9, 1.2, 1.9, 0.2), clay, (0, 5.0, 0)), O(rbox(2.9, 0.85, 2.9, 0.3), cu, (0, 6.6, 0.4)), O(rbox(1.3, 0.35, 1.3, 0.15), br, (0, 7.6, 0.4))]
    for k in range(7):
        th = math.radians(180 / 14 + 180 / 7 * k)
        w = poly2([(-0.68, -0.8), (0.68, -0.8), (0.98, 0.8), (-0.98, 0.8)])
        objs.append(O(slab(w, 0.9, 0.18), dk(0.1 + 0.1 * (k % 2)), (3.35 * math.cos(th), -3.4 + 3.35 * math.sin(th), 6.3), (0, 0, math.degrees(th) - 90)))
    for s in (-1, 1):
        objs += [O(rbox(0.8, 0.85, 0.9, 0.18), dk(0.12), (s * 3.35, -4.3, 6.3)), O(rbox(0.85, 0.85, 0.9, 0.18), dk(0.05), (s * 3.4, -5.8, 6.3))]
    hole = poly2([(-2.65, -6.2), (2.65, -6.2), (2.65, -3.4)] + [(2.65 * math.cos(math.radians(a)), -3.4 + 2.65 * math.sin(math.radians(a))) for a in range(15, 180, 15)] + [(-2.65, -3.4)])

    def heat(q, v, n):
        return np.clip(0.95 - 0.17 * (q[:, 1] + 6.2) - 0.05 * np.abs(q[:, 0]) + 0.08 * wave(q, 1.4, 1.0), 0.05, 1)
    objs.append(O(slab(hole, 0.3, 0.1), Mat((0x3A0E10, 0x8A2410, 0xE05A14, 0xFF9A34, 0xFFD070, 0xFFF8D8), spec=0, fn=heat), (0, 0, 6.5)))
    return dict(objs=objs, box=(-7.4, -7.6, 7.4, 8.2), size=16.4)


def drawn_sheet(lines, seal):
    """Лист чертежа с отогнутыми краями: синяя калька, белые линии; seal — предмет дорисует игра, под него чистый круг."""
    ink, line = (0x101E3C, 0x1C3866, 0x2C5490, 0x4274B4, 0x6E9CD2, 0xBCDCF6), (0x5A7CA8, 0x9CBCDC, 0xD0E4F6, 0xF0F8FF, 0xFFFFFF, 0xFFFFFF)

    def fn(q, v, n):
        x, y = q[:, 0], q[:, 1]
        on = np.zeros(len(q), bool)
        for x0, y0, x1, y1 in lines:
            dx, dy = x1 - x0, y1 - y0
            k = np.clip(((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy + 1e-9), 0, 1)
            on |= np.hypot(x - x0 - k * dx, y - y0 - k * dy) < 0.34
        if seal:
            r = np.hypot(x - 0.2, y - 0.2)
            on = on & (r > 5.0)
        return np.where(on, 0.75, v + 0.05 * wave(q, 0.8, 2.0)), np.where(on & (n[:, 2] > 0.5), 1, 0)
    return Mat(ink, line, spec=0.1, amb=0.25, fn=fn)


# кубок в разрезе: чаша, ножка, подошва; сбоку размерная линия
_CUP = [(-3.4, 3.6), (-3.0, 0.8), (-1.6, -0.9), (-0.5, -1.4), (-0.5, -2.8), (-2.2, -3.8)]
BENCH = [(*a, *b) for a, b in zip(_CUP, _CUP[1:])] + [(-ax, ay, -bx, by) for (ax, ay), (bx, by) in zip(_CUP, _CUP[1:])] + [(-3.4, 3.6, 3.4, 3.6), (-2.2, -3.8, 2.2, -3.8)]
CORNERS = [(-4.8, 4.0, -2.8, 4.0), (4.8, -4.0, 2.8, -4.0), (4.8, -4.0, 4.8, -2.4), (-4.8, 4.0, -4.8, 2.4)]


def blueprint_scene(seal):
    tilt = (0, 0, -9)
    sheet = O(slab(poly2([(-6.0, -5.6), (6.0, -5.6), (6.0, 5.6), (-6.0, 5.6)]), 0.35, 0.12), drawn_sheet(CORNERS if seal else BENCH, seal), (0, 0, 0), tilt)
    wood, br = Mat((0x2E1A0E, 0x5A361C, 0x84542C, 0xAE7844, 0xD2A066, 0xF4D4A4), spec=0.3), Mat(BRASS, metal=True, spec=0.6)
    paper = Mat((0x1A3056, 0x2E568C, 0x4A7CB8, 0x74A2D6, 0xA8CCF0, 0xF0FAFF), spec=0.2, amb=0.25)
    objs, R = [sheet], rot(*tilt)
    for y in (5.9, -5.9):  # скатанные края на точёных палочках
        objs.append(O(cyl(1.05, 5.9, 0.2), paper, tuple(R @ np.array((0, y, 0.7))), (0, 0, 81)))
        for s in (-1, 1):
            objs += [O(cyl(0.62, 0.7, 0.2), wood, tuple(R @ np.array((s * 6.5, y, 0.7))), (0, 0, 81)), O(sphere(0.85), br, tuple(R @ np.array((s * 7.4, y, 0.7))))]
    return dict(objs=objs, size=17.0)


@icon("blueprint")
def blueprint():
    """Чертёж: лист синей кальки, скатанный с двух краёв, белые линии."""
    return blueprint_scene(False)


@icon("blueprint_written")
def blueprint_written():
    """Записанный чертёж: середина чистая — там образ готовой вещи."""
    return blueprint_scene(True)


@icon("assembly_stand", shiny=True)
def assembly_stand():
    """Сборочный стан: круглый стол, над ним две латунные руки, за ними катушка светящейся нити."""
    st = lambda a: Mat((0x1E2436, 0x3A445C, 0x5C6A84, 0x8694AA, 0xB2BECE, 0xE8EEF6), spec=0.22, amb=a, fn=lambda q, v, n: v + 0.08 * wave(q, 1.5, 3.0))
    wood = Mat((0x2A160C, 0x54301A, 0x7E4E2A, 0xA87240, 0xCC9A60, 0xF2CE9C), spec=0.25, amb=0.15)
    br, cloth = Mat(BRASS, metal=True, spec=0.6), Mat((0x141A30, 0x263256, 0x3A4C7C, 0x5670A8, 0x86A2D4, 0xD8E8FF), spec=0.1, amb=0.25)
    glow = Mat((0x3A5A9A, 0x6E9CE0, 0xA4CCFF, 0xD0E8FF, 0xF2FAFF, 0xFFFFFF), glow=0.55, fn=lambda q, v, n: v - 0.16 * (np.abs(np.sin(q[:, 1] * 3.0)) < 0.3))
    tilt = (24, 0, 0)
    objs = [O(cyl(6.6, 0.9, 0.3), st(0.06), (0, -6.4, 0), tilt), O(lathe([(-5.4, 4.2), (-3.6, 2.6), (-1.8, 4.0)], 0.4), st(0.15), (0, 0, 0), tilt),
            O(cyl(5.9, 0.6, 0.2), wood, (0, -1.6, 0.4), tilt), O(cyl(6.2, 0.28, 0.12), br, (0, -1.2, 0.4), tilt), O(cyl(5.3, 0.3, 0.1), cloth, (0, -0.8, 0.5), tilt)]
    objs += [O(cyl(1.9, 2.6, 0.2), glow, (0, 5.6, -4.0), (0, 0, 90)), O(cyl(2.9, 0.4, 0.15), wood, (-3.0, 5.6, -4.0), (0, 0, 90)), O(cyl(2.9, 0.4, 0.15), wood, (3.0, 5.6, -4.0), (0, 0, 90))]
    for s in (-1, 1):
        objs.append(O(cyl(0.7, 4.0, 0.2), wood, (s * 5.8, 1.6, -3.4)))
        shoulder, elbow, wrist = (s * 5.8, 3.4, -2.6), (s * 6.0, 1.0, 3.0), (s * 2.6, 3.4, 4.0)
        objs += [O(tube([shoulder, elbow], 0.85, 0.65), br), O(tube([elbow, wrist], 0.75, 0.5), br), O(sphere(1.15), br, shoulder), O(sphere(1.0), br, elbow), O(sphere(0.8), br, wrist),
                 O(tube([wrist, (s * 1.6, 0.6, 3.6)], 0.34, 0.2), br), O(tube([wrist, (s * 0.7, 0.9, 4.2)], 0.34, 0.2), br)]
    objs.append(O(ell(1.15, 1.0, 1.0), Mat((0x3A5A9A, 0x6E9CE0, 0xA4CCFF, 0xD0E8FF, 0xF2FAFF, 0xFFFFFF), glow=0.6), (0, 0.6, 3.4)))
    return dict(objs=objs, box=(-7.8, -8.6, 7.8, 9.6), size=18.2)


@icon("thread_reel")
def thread_reel():
    """Нитевод: латунная лапка держит катушку светящейся нити, сверху глазок."""
    br, wood = Mat(BRASS, metal=True, spec=0.6), Mat((0x2A160C, 0x54301A, 0x7E4E2A, 0xA87240, 0xCC9A60, 0xF2CE9C), spec=0.25, amb=0.15)
    glow = Mat((0x3A5A9A, 0x6E9CE0, 0xA4CCFF, 0xD0E8FF, 0xF2FAFF, 0xFFFFFF), glow=0.5, fn=lambda q, v, n: v - 0.2 * (np.abs(np.sin(q[:, 1] * 2.6)) < 0.3))
    objs = [O(cyl(4.6, 0.8, 0.3), br, (0, -6.2, 0), (22, 0, 0)), O(cyl(3.2, 0.6, 0.2), wood, (0, -5.0, 0), (22, 0, 0)),
            O(cyl(2.6, 2.9, 0.25), glow, (0, -0.4, 0), (0, 24, 90))]
    c, s0 = math.cos(math.radians(24)), math.sin(math.radians(24))
    for s in (-1, 1):
        objs.append(O(cyl(3.7, 0.5, 0.2), wood, (s * 3.3 * c, -0.4, -s * 3.3 * s0), (0, 24, 90)))
        objs.append(O(sphere(0.9), br, (s * 4.4 * c, -0.4, -s * 4.4 * s0)))
        objs.append(O(tube([(s * 4.4 * c, -5.0, -s * 4.4 * s0), (s * 4.9 * c, -2.0, -s * 4.9 * s0), (s * 4.4 * c, 2.6, -s * 4.4 * s0), (s * 1.6, 4.8, 0), (0, 5.4, 0)], 0.55), br))
    objs.append(O(torus(1.35, 0.5), br, (0, 6.7, 0.2), (0, 18, 0)))
    objs.append(O(tube([(0.6, 2.0, 2.2), (0.9, 4.6, 1.6), (0, 6.7, 0.4), (-3.2, 7.4, 1.6), (-6.0, 5.6, 2.4)], 0.32), Mat((0x4A74B8, 0x8CB8F0, 0xC4E0FF, 0xE8F6FF, 0xFFFFFF, 0xFFFFFF), glow=0.6)))
    return dict(objs=objs, box=(-7.2, -7.6, 7.2, 8.8), size=16.6)


@icon("ore_caller", shiny=True)
def ore_caller():
    """Рудный зов: каменный колодец, над ним три склонённых камня во мху и парящий латунный отвес с зелёным кристаллом."""
    moss = lambda base: lambda q, v, n: (v + 0.10 * wave(q, 1.4, base), ((q[:, 1] + 0.9 * np.sin(q[:, 0] * 2.1 + base) + 0.7 * np.sin(q[:, 2] * 1.7)) < -3.4).astype(int))
    stone, green = (0x1E2230, 0x3A4252, 0x5C6676, 0x848E9C, 0xAEB8C2, 0xE4EAF0), (0x16301A, 0x2A5226, 0x447A34, 0x6AA44A, 0x98CC6E, 0xD4F4A8)
    st = lambda a, k: Mat(stone, green, spec=0.2, amb=a, fn=moss(k))
    br = Mat(BRASS, metal=True, spec=0.6)
    gem = Mat((0x1C5A2A, 0x2E8A3C, 0x54C25C, 0x8EEA88, 0xCCFFC0, 0xFFFFFF), glow=0.5, spec=0.6, trans=0.2, fn=lambda q, v, n: v + 0.14 * np.sign(np.sin(3 * np.arctan2(q[:, 2], q[:, 0]) + 0.6)))
    tilt = (24, 0, 0)
    ring = cut(cyl(5.0, 1.5, 0.45), cyl(3.4, 4, 0.2))
    glow = Mat((0x10301C, 0x1C5A30, 0x3A9A4C, 0x74D878, 0xB8FFB0, 0xF0FFE8), glow=0.5, fn=lambda q, v, n: np.clip(0.95 - 0.2 * np.hypot(q[:, 0], q[:, 2]), 0.05, 1))
    objs = [O(cyl(7.0, 0.8, 0.3), st(0.06, 1.0), (0, -6.6, 0), tilt), O(cyl(6.3, 0.35, 0.15), br, (0, -5.7, 0.3), tilt),
            O(ring, Mat(stone, spec=0.22, amb=0.16, fn=lambda q, v, n: v - 0.18 * (np.abs(np.sin(np.arctan2(q[:, 2], q[:, 0]) * 4)) < 0.12)), (0, -3.9, 0.9), tilt),
            O(cyl(3.4, 0.4, 0.1), glow, (0, -4.0, 0.9), tilt)]
    for a, r0, h, k in ((-5.6, 1.5, 6.6, 0.0), (5.6, 1.4, 5.4, 2.0), (0.4, 1.7, 8.2, 4.0)):  # камни клонятся к отвесу
        back = -4.6 if abs(a) < 1 else 0.6
        objs.append(O(tube([(a, -4.8, back), (a * 1.04, -4.8 + h * 0.55, back - 0.2), (a * 0.72, -4.8 + h * 1.25, back + 0.6)], r0, r0 * 0.55), st(0.1, k)))
    y = 3.4
    objs += [O(lathe([(-0.6, 2.5), (0.4, 2.5), (1.4, 1.9), (2.4, 1.1), (3.2, 0.5)], 0.3), br, (0, y, 3.2)), O(sphere(0.75), br, (0, y + 3.7, 3.2)),
             O(lathe([(-4.8, 0.15), (-3.0, 1.15), (-1.2, 1.9), (-0.5, 1.9)], 0.15), gem, (0, y, 3.2))]
    for th, r in ((200, 4.1), (335, 4.0), (80, 3.8)):
        objs.append(O(rbox(0.72, 0.62, 0.68, 0.22), st(0.16, 3.0), (r * math.cos(math.radians(th)), y - 0.4 + 0.5 * math.sin(th), 3.2 + r * 0.5 * math.sin(math.radians(th))), (20, th, 14)))
    return dict(objs=objs, box=(-7.6, -8.4, 7.6, 9.6), size=18.6)


# ---------- запуск ----------

def draw(name):
    fn, arg, _ = ICONS[name]
    d = fn(arg) if arg else fn()
    objs, tilt = d.pop("objs"), d.pop("tilt", None)
    if tilt:
        R = rot(*tilt)
        for o in objs:
            o.pos, o.R = R @ o.pos, R @ o.R
    return render(objs, **d)


# ---------- пластинки (п. 4.127) ----------

# имя: (пластинка, верх яблока, низ яблока)
DISC = {
    "honey_noon": ((0x3A1A04, 0x6E3606, 0x9E560C, 0xCC7E1A, 0xF0AE3C, 0xFFE6A0), (0x8A5A1C, 0xC8923C, 0xF0CC7C, 0xFFF0C4), (0x4A1E0A, 0x8A3A12, 0xC05A1E, 0xE88A40)),
    "under_the_roots": ((0x06201C, 0x0E3A32, 0x17564A, 0x247A66, 0x44A88A, 0xA8F0D4), (0x5C6A1C, 0x8EA634, 0xC4DC62, 0xEEFAB0), (0x3A2414, 0x64422A, 0x8E6440, 0xB88C60)),
    "singing_spires": ((0x1E1040, 0x3A2272, 0x5A3AA4, 0x8462D0, 0xB89AF0, 0xF2E6FF), (0x3A86A4, 0x7CCCE0, 0xC0F0F8, 0xFFFFFF), (0x8A3A8E, 0xC060BC, 0xE89ADC, 0xFFD0F4)),
    "ash_remembers": ((0x100C0E, 0x1E181A, 0x302828, 0x483C3A, 0x6C5A54, 0xB09C90), (0xA8360A, 0xE0661A, 0xFFA042, 0xFFE09A), (0x4A0E0A, 0x7E1C10, 0xB03418, 0xD85A2A)),
    "wanderer_song": ((0x081430, 0x10264E, 0x1C3E74, 0x305E9C, 0x5A8CC6, 0xC0E0FA), (0x7C8494, 0xB4BECC, 0xE2E8F0, 0xFFFFFF), (0x8A5E12, 0xC8922A, 0xF0C458, 0xFFEEA8)),
}


@icon(*[f"music_disc_{d}" for d in DISC], shiny=True)
def music_disc(name):
    """Пластинка: плоский круг с мягкими дорожками и двумя лучами блика, выпуклое яблоко из двух цветов места."""
    body, top, low = DISC[name[11:]]

    def grooves(q, v, n):
        r, a = np.hypot(q[:, 0], q[:, 2]), np.arctan2(q[:, 2], q[:, 0])
        sheen = np.clip(np.cos(2 * (a - 0.75)), 0, 1) ** 5
        return v * 0.8 + 0.42 * sheen - 0.10 * (np.sin(r * 5.2) > 0.55) * (r > 3.3)
    pose, hole = (57, 0, -18), cyl(0.5, 3, 0.05)
    label = cut(lathe([(-0.5, 3.0), (0.5, 3.0), (0.8, 2.4), (0.85, 0.6)], 0.3), hole)
    two = Mat(top, low, spec=0.4, fn=lambda q, v, n: (v, (q[:, 2] + 0.35 * np.sin(q[:, 0] * 1.5) > 0.15).astype(int)))
    return dict(objs=[O(cut(cyl(7.0, 0.42, 0.22), hole), Mat(body, spec=0.5, gloss=12, trans=0.15, fn=grooves), (0, 0, 0), pose), O(label, two, (0, 0, 0), pose)])


def draw_all(names):
    """Значки друг от друга не зависят — считаются в трёх процессах."""
    if len(names) < 8:
        return [draw(n) for n in names]
    from concurrent.futures import ProcessPoolExecutor
    with ProcessPoolExecutor(3) as pool:
        return list(pool.map(_draw, names, chunksize=4))


def _draw(name):
    import GenItems
    return GenItems.draw(name)


# ---------- события мира (п. 4.142) ----------

BLOOD = (0x2A0408, 0x64101A, 0xA81E2A, 0xE0404A, 0xFF8A82, 0xFFE8E0)


@icon("storm_bottle", shiny=True)
def storm_bottle():
    """Буря в бутылке: пузатая склянка, под горлом клубится лиловая туча, из неё в донышко бьёт молния; горло в медной проволоке."""
    bolt = np.array([(2.2, 0.8), (-0.9, -2.3), (1.3, -2.5), (-1.6, -6.0)])
    storm = ramp(0x120A2C, 0x221248, 0x3C2478, 0x6446B0, 0x9A80E4, 0xD8CCFF)
    blaze = ramp(0x3C6CC8, 0x7CC4FF, 0xC8F0FF, 0xFFFFFF)

    def seg(p, a, b):
        e, w = b - a, p - a
        return ln(w - np.clip((w @ e) / (e @ e), 0, 1)[:, None] * e)

    def fn(q, v, n):
        xy = q[:, :2]
        d = np.minimum(np.minimum(seg(xy, bolt[0], bolt[1]), seg(xy, bolt[1], bolt[2])), seg(xy, bolt[2], bolt[3]))
        puffs = np.min(np.stack([np.hypot(q[:, 0] - x, q[:, 1] - y) - r for x, y, r in ((-2.6, 0.9, 1.6), (-0.4, 1.5, 1.9), (2.3, 1.0, 1.7), (0.9, 0.2, 1.3), (-1.4, 0.0, 1.2))]), axis=0)
        cloud = 0.5 + 0.2 * np.clip(-puffs, 0, 2) + 0.12 * np.sin(q[:, 0] * 2.6 + 0.6) + 0.12 * (q[:, 1] - 0.8)
        air = 0.12 + 0.22 * v + 0.42 * np.clip(1.5 - d, 0, 1)
        out = np.where(d < 0.36, 1.0, np.where(puffs < 0, cloud, air))
        glass = q[:, 1] > 3.4
        return np.where(glass, v * 0.8 + 0.2, out), np.where(glass, 0, np.where((d < 0.55) & (puffs > -0.5), 2, 1))
    body = melt(0.9, at(ell(5.0, 4.6, 4.6), (0, -2.2, 0)), at(cyl(1.5, 2.4, 0.2), (0, 4.0, 0)))
    wire = Mat((0x4A1E0C, 0x8A3E1C, 0xC46A38, 0xE89A64, 0xFFCCA0, 0xFFF4E4), metal=True, spec=0.5)
    pose = (8, 0, -9)
    return dict(objs=[O(body, Mat(BREW_GLASS, storm, blaze, spec=0.55, gloss=30, trans=0.0, fn=fn, amb=0.28), (0, 0, 0), pose), O(torus_y(1.75, 0.42), wire, (0.45, 3.4, 0), (8, 0, -3)),
                      O(torus_y(1.75, 0.42), wire, (0.6, 4.5, 0), (8, 0, -15)), O(tube([(1.9, 3.6, 0.8), (3.3, 4.6, 1.0), (3.4, 6.2, 0.6), (4.5, 7.4, 0.2)], 0.36, 0.26), wire),
                      O(lathe([(5.2, 1.2), (5.9, 1.5), (7.2, 1.65), (7.6, 1.2)], 0.8), Mat(CORK, spec=0.05), (0, 0, 0), pose)])


@icon("crimson_horn")
def crimson_horn():
    """Багровый рог: изогнутый, от светлой кости к багровому острию; раструб и мундштук в золоте, на обуху — багровая слеза."""
    pts = [(-4.2, -4.4, 1.6), (-2.6, -4.6, 1.0), (-0.6, -4.2, 0.4), (1.6, -2.9, 0), (3.5, -0.8, -0.2), (4.7, 1.9, -0.2), (4.9, 4.7, 0), (4.0, 7.2, 0.2)]
    n = len(pts) - 1
    rad = [3.3, 2.75, 2.45, 2.15, 1.8, 1.4, 1.0, 0.6]
    mouth, face = np.array([-5.4, -4.3, 2.3]), (0, -56, 6)
    tube_ = melt(0.5, *[cap(pts[i], pts[i + 1], rad[i], rad[i + 1]) for i in range(n)])
    horn = cut(tube_, at(rbox(9, 9, 6, 0.1), mouth + rot(*face) @ np.array([0, 0, 6.0]), face))
    dark = ramp(0x1C060A, 0x4E0E18, 0x8C1C28, 0xC63A40, 0xF07A70, 0xFFD8C8)

    def fn(q, v, nn):
        along = q[:, 0] + q[:, 1] * 0.9  # от раструба к острию
        k = along + 0.9 * np.sin(q[:, 1] * 1.7 + q[:, 0]) + 0.5 * np.sin(q[:, 0] * 3.1)
        return v + 0.05 * np.sin(along * 3.2 + 0.8 * np.sin(q[:, 1] * 2)), np.where(k > 2.6, 1, 0)
    bone = Mat((0x3E2A20, 0x7C5E46, 0xB2916E, 0xD8BE98, 0xF0E0C2, 0xFFFBF0), dark, spec=0.45, gloss=14, fn=fn, amb=0.22)
    gold = Mat(GOLD, metal=True, spec=0.5)
    hollow = Mat((0x14060A, 0x2C0A10, 0x54121A, 0x8A2026, 0xC23A38, 0xFF8A70), spec=0.0, amb=0.3)
    return dict(objs=[O(horn, bone), O(at(torus(3.1, 0.62), (0, 0, 0)), gold, mouth, face), O(ell(2.7, 2.7, 0.35), hollow, mouth, face),
                      O(torus(1.75, 0.45), gold, (4.15, 0.35, -0.2), (62, 24, 0)), O(sphere(0.95), gold, (3.75, 7.7, 0.25)),
                      O(crystal(5, 0.85, 1.5, 1.0, 20, back=0.8), Mat(BLOOD, spec=0.8, gloss=12, trans=0.5, amb=0.3), (0.4, -1.7, 1.4), (0, 0, -32))])


@icon("crimson_tear", shiny=True)
def crimson_tear():
    """Багровая слеза: застывшая гранёная капля с тёмной коркой у острия; внутри тлеет светлая искра."""
    drop = lathe([(-6.4, 0.4), (-6.0, 2.2), (-4.9, 3.7), (-3.2, 4.6), (-1.2, 4.5), (1.0, 3.4), (3.2, 2.1), (5.2, 1.1), (7.4, 0.25)], 0.62)
    ring = [(math.cos(math.radians(a)), math.sin(math.radians(a))) for a in range(14, 374, 51)]
    cuts = hull([((c, 0.42, z), 3.45) for c, z in ring] + [((c, -0.5, z), 5.0) for c, z in ring] + [((0, -1, 0), 6.1)])

    def fn(q, v, n):
        d = np.hypot(q[:, 0] + 0.6, (q[:, 1] + 2.6) * 0.8)
        return v + 0.42 * np.clip(1 - d / 2.7, 0, 1), np.where(q[:, 1] > 4.0 + 0.7 * np.sin(q[:, 0] * 3 + 1), 1, 0)
    m = Mat(BLOOD, (0x120A10, 0x2A161E, 0x48262E, 0x6E3E44, 0x9A6464, 0xD8A8A0), spec=0.85, gloss=14, trans=0.5, fn=fn, amb=0.22)
    chip = Mat(BLOOD, spec=0.8, gloss=12, trans=0.5, amb=0.26)
    return dict(objs=[O(inter(drop, cuts), m, (0.2, 0.2, 0), (0, 0, -10)), O(crystal(4, 0.9, 1.7, 1.2, 20, back=0.9), chip, (-5.2, -5.0, 1), (0, 0, 26)), O(crystal(4, 0.6, 1.0, 0.9, 40, back=0.6), chip, (5.0, -5.6, 1), (0, 0, -40))])


# ---------- магический сад (п. 4.143) ----------

def seed_scene():
    """Семя эссенцвета: чешуйчатая скорлупа каплей, треснувшая сверху; из трещины выглядывает искра. Обе части — серые, красит их игра."""
    pose = (6, -14, -24)
    shell = lathe([(-6.6, 0.5), (-6.0, 2.3), (-4.6, 4.0), (-2.4, 5.2), (0.0, 5.3), (2.4, 4.4), (4.4, 3.0), (5.8, 1.7)], 0.7)
    husk = cut(shell, at(ell(2.5, 4.6, 4.0), (0.4, 5.2, 4.2), (0, 0, -8)))

    def scales(q, v, n):
        """Крупные чешуи, как у шишки: три ряда, край закруглён, под краем тень."""
        y = (q[:, 1] + 7.4) / 3.5
        row = np.floor(y)
        a = np.mod(np.arctan2(q[:, 0], q[:, 2]) * 1.11 + 0.5 * np.mod(row, 2) + 0.2, 1) - 0.5
        lip = np.mod(y, 1) - 1.7 * a * a  # край чешуи дугой
        return v + 0.16 * np.clip(lip, -0.2, 1) - 0.2 * ((lip < 0.14) & (lip > -0.12)) - 0.06
    bark = Mat((0x2E2E2E, 0x565656, 0x808080, 0xA8A8A8, 0xD0D0D0, 0xFFFFFF), spec=0.35, gloss=16, fn=scales, amb=0.22)
    leaf = lambda s: at(ell(1.0, 2.6, 0.55), (0, 2.2, 0), (0, 0, 0))
    objs = [O(husk, bark, (0, -0.6, 0), pose)]
    for a, h in ((-48, 1.0), (38, 0.8)):  # два прилистника у острия
        objs.append(O(leaf(h), Mat((0x3A3A3A, 0x6A6A6A, 0x9A9A9A, 0xC4C4C4, 0xE6E6E6, 0xFFFFFF), spec=0.2, amb=0.3), (2.0, 4.6, 0.4), (0, 0, a - 24), h))
    spark = O(melt(0.6, ell(1.5, 2.6, 1.6), at(ell(0.8, 1.5, 0.9), (0, 2.4, 0))), Mat((0x8A8A8A, 0xB4B4B4, 0xD8D8D8, 0xF2F2F2, 0xFFFFFF, 0xFFFFFF), glow=0.2, spec=0.5, amb=0.35), tuple(rot(*pose) @ np.array((0.3, 2.4, 2.4))), pose)
    return objs, spark


SEED_FRAME = dict(box=(-6.4, -7.4, 6.4, 8.2), size=15.2)


@icon("essence_seed")
def essence_seed():
    """Скорлупа семени: её красит эссенция."""
    objs, _ = seed_scene()
    return dict(objs=objs, **SEED_FRAME)


@icon("essence_seed_core")
def essence_seed_core():
    """Искра в трещине: второй слой значка, светлее скорлупы."""
    _, spark = seed_scene()
    return dict(objs=[spark], **SEED_FRAME)


@icon("rune_reaper", shiny=True)
def rune_reaper():
    """Рунный жнец: мраморная клумба с колосьями, над ней мачта с зелёным бутоном, вокруг парят два серпа."""
    st = lambda a: Mat((0x2A3044, 0x55607A, 0x8490A8, 0xB0BACC, 0xD6DDE8, 0xFFFFFF), spec=0.22, amb=a, fn=lambda q, v, n: v - 0.16 * (np.abs(np.sin(np.arctan2(q[:, 2], q[:, 0]) * 4)) < 0.12))
    soil = Mat((0x1A100C, 0x32201A, 0x4E3426, 0x6E4C34, 0x94704C, 0xC8A478), spec=0.05, amb=0.2, fn=lambda q, v, n: v + 0.12 * wave(q, 2.2, 1.0))
    br, steel = Mat(BRASS, metal=True, spec=0.6), Mat((0x26304A, 0x4C5E80, 0x7C92B4, 0xACC0DA, 0xD8E6F6, 0xFFFFFF), metal=True, spec=0.7, amb=0.2)
    straw = Mat((0x5A3A10, 0x8E661E, 0xBE9234, 0xE0B858, 0xF6DC92, 0xFFF6D2), spec=0.15, amb=0.25)
    gem = Mat((0x2A5A1A, 0x4E8E2C, 0x82C04A, 0xB8E87C, 0xE4FFB8, 0xFFFFFF), glow=0.45, spec=0.6, trans=0.2)
    wood = Mat((0x2A160C, 0x54301A, 0x7E4E2A, 0xA87240, 0xCC9A60, 0xF2CE9C), spec=0.25, amb=0.15)
    tilt = (24, 0, 0)
    objs = [O(cyl(7.2, 0.8, 0.3), st(0.06), (0, -7.0, 0), tilt), O(cut(cyl(6.4, 1.3, 0.4), cyl(5.0, 3, 0.2)), st(0.18), (0, -5.2, 0.6), tilt), O(cyl(5.0, 0.5, 0.1), soil, (0, -4.9, 0.7), tilt),
            O(cyl(1.1, 4.0, 0.2), st(0.2), (0, -0.8, 0.4)), O(cyl(1.7, 0.45, 0.15), br, (0, 3.0, 0.6)),
            O(lathe([(-2.4, 0.4), (-1.0, 1.7), (0.4, 1.9), (1.8, 1.2), (3.2, 0.2)], 0.3), gem, (0, 5.6, 0.8))]
    for a in (-1, 1):  # латунные чашелистики
        objs.append(O(tube([(a * 0.8, 3.2, 1.4), (a * 2.2, 4.4, 1.8), (a * 2.7, 6.0, 1.6)], 0.62, 0.3), br))
    for x, z, h in ((-3.6, 1.4, 3.0), (-2.2, 3.0, 2.2), (2.4, 2.8, 2.4), (3.8, 1.2, 3.2), (-4.2, -1.0, 3.6), (4.2, -1.2, 3.4)):  # колосья на клумбе
        y0 = -4.6 - 0.42 * z
        objs += [O(tube([(x, y0, z), (x * 1.06, y0 + h * 0.6, z)], 0.24, 0.2), straw), O(ell(0.68, 1.35, 0.6), straw, (x * 1.09, y0 + h, z + 0.1), (0, 0, -6 * np.sign(x)))]
    # большой серп на лету: лезвие обнимает мачту сзади, рукоять уходит вниз вправо
    R, c = rot(16, -14, -10), np.array((-1.0, 3.0, -3.6))
    arc = [(5.6 * math.cos(math.radians(t)), 4.9 * math.sin(math.radians(t)), 0) for t in np.linspace(62, 262, 13)]
    n = len(arc)
    wide = lambda k: 0.2 + 0.95 * math.sin(math.pi * (0.06 + 0.8 * k)) ** 0.9
    for i in range(n - 1):
        objs.append(O(tube([tuple(c + R @ np.array(arc[i])), tuple(c + R @ np.array(arc[i + 1]))], wide(i / (n - 1)), wide((i + 1) / (n - 1))), steel))
    a = np.array(arc[-1])
    objs += [O(sphere(0.95), br, tuple(c + R @ a)), O(tube([tuple(c + R @ a), tuple(c + R @ (a + np.array((2.2, -0.9, 0.3)))), tuple(c + R @ (a + np.array((4.6, -1.0, 0.3))))], 0.62, 0.72), wood)]
    return dict(objs=objs, box=(-7.6, -8.6, 7.6, 9.0), size=15.4)


# ---------- Узлы судьбы (п. 4.144) ----------

FATE_THREAD = (0x5A3E08, 0xB08418, 0xE8BC30, 0xFFE06A, 0xFFF6B4, 0xFFFFFF)


def rope_mat(pts, pitch=1.5, glow=0.16):
    """Витой шнур: полосы прядей идут наискось вдоль пути pts."""
    P = np.array(pts, float)
    run = np.concatenate([[0], np.cumsum(np.linalg.norm(np.diff(P, axis=0), axis=1))])

    def fn(q, v, n):
        i = np.argmin(((q[:, None, :] - P[None]) ** 2).sum(axis=2), axis=1)
        j = np.minimum(i + 1, len(P) - 1)
        tan = P[j] - P[np.maximum(i - 1, 0)]
        tan /= np.linalg.norm(tan, axis=1)[:, None] + 1e-9
        d = q - P[i]
        side = np.cross(tan, np.array([0, 0, 1.0]))
        ang = np.arctan2((d * side).sum(axis=1), d[:, 2])
        k = (run[i] + (d * tan).sum(axis=1)) / pitch + ang / (2 * math.pi) * 2
        return v + 0.17 * np.cos(k * 2 * math.pi)
    return Mat(FATE_THREAD, glow=glow, spec=0.45, gloss=9, fn=fn)


@icon("fate_knot", shiny=True)
def fate_knot():
    """Узел судьбы: золотой шнур завязан трилистником, в середине держит фиолетовую искру."""
    pts = []
    for i in range(97):
        t = 2 * math.pi * i / 96
        pts.append((2.35 * (math.sin(t) + 2 * math.sin(2 * t)) * 0.98, 2.35 * (math.cos(t) - 2 * math.cos(2 * t)) * 0.98, -2.1 * math.sin(3 * t)))
    gem = Mat((0x2A0E4A, 0x5A2A96, 0x8E54D8, 0xBE8CFA, 0xE6CEFF, 0xFFFFFF), spec=0.9, gloss=14, glow=0.35, trans=0.4)
    return dict(objs=[O(tube(pts, 0.98), rope_mat(pts, 1.7)), O(hull([((a, b, 0.75), 1.75) for a, b in ((1, 0.6), (-1, 0.6), (0, -1.15), (0.9, -0.7), (-0.9, -0.7), (0, 1.1))] + [((0, 0, 1), 1.5), ((0, 0, -1), 1.5)]), gem, (0, -0.1, 2.4))], box=(-7.6, -7.4, 7.6, 7.0), size=15.4)


@icon("fate_thread", shiny=True)
def fate_thread():
    """Нить судьбы: моток золотой нити, перехваченный фиолетовой лентой, один конец выбился."""
    objs = []
    for k, (a, b, z, r) in enumerate(((3.9, 6.3, -0.9, 0.62), (3.2, 5.9, 0.0, 0.62), (2.5, 5.4, 0.9, 0.62), (4.5, 6.5, 0.4, 0.5))):
        pts = []
        for i in range(61):
            t = 2 * math.pi * i / 60
            pinch = 0.34 + 0.66 * abs(math.sin(t)) ** 1.15                    # у ленты моток стянут
            pts.append((a * math.cos(t) * pinch * (1 + 0.06 * math.sin(3 * t + k)), b * math.sin(t), z + 0.5 * math.sin(2 * t + k)))
        objs.append(O(tube(pts, r), rope_mat(pts, 1.1, 0.12)))
    band = Mat((0x24104A, 0x4C2A8C, 0x7A50C8, 0xA880EC, 0xD4BCFF, 0xFFFFFF), spec=0.5)
    objs += [O(at(rbox(2.0, 1.15, 1.9, 0.6), (0, 0, 0)), band)]
    tail = bezier((0.6, -5.8, 1.6), (3.4, -7.6, 1.6), (5.2, -5.4, 1.6)) + bezier((5.2, -5.4, 1.6), (6.4, -3.8, 1.6), (5.0, -2.6, 1.6))[1:]
    return dict(objs=objs + [O(tube(tail, 0.46, 0.3), rope_mat(tail, 1.0))], tilt=(0, 14, -24), size=15.0)


def relic_ring(mat, crest, R=4.7, r=0.95, y=-1.7, squash=1.0, extra=()):
    """Кольцо стоя, чуть повёрнуто; crest — навершие на верхней точке ободка."""
    pose = (14, -26, 0)
    return dict(objs=[O(torus(R, r), mat, (0, y, 0), pose)] + [O(f, m, (p[0], p[1] + y, p[2]), pose) for f, m, p in crest] + list(extra), size=15.0)


@icon("threshold_band", shiny=True)
def threshold_band():
    """Кольцо Порога: каменный ободок из клиньев арки, наверху между двумя зубцами горит портал."""
    glow = ramp(0x4A0C5C, 0x8420AC, 0xB04CE4, 0xD48CFF, 0xF0C8FF, 0xFFFFFF)

    def fn(q, v, n):
        a = np.degrees(np.arctan2(q[:, 1], q[:, 0])) % 30
        seam = np.minimum(a, 30 - a) < 1.6
        return np.where(seam, 0.62, v), np.where(seam, 1, 0)
    stone = Mat((0x1A1622, 0x3A3448, 0x5E566E, 0x887F98, 0xB6AEC4, 0xEAE4F2), glow, spec=0.35, fn=fn)
    rock = Mat((0x1A1622, 0x3A3448, 0x5E566E, 0x887F98, 0xB6AEC4, 0xEAE4F2), spec=0.35)
    gem = Mat((0x3A0A5C, 0x7A24B8, 0xB054F0, 0xD694FF, 0xF2D4FF, 0xFFFFFF), glow=0.5, spec=0.8, gloss=14, trans=0.4)
    horn = lambda s: hull([((s, 0.12, 0), 2.6), ((-s, 0.1, 0), -1.35), ((0, 1, 0), 2.9), ((0, -1, 0), 1.2), ((0, 0, 1), 1.0), ((0, 0, -1), 1.0), ((s * 0.8, 0.6, 0), 2.6)])
    return relic_ring(stone, [(horn(1), rock, (0.5, 5.6, 0)), (horn(-1), rock, (-0.5, 5.6, 0)), (rbox(2.6, 0.7, 1.2, 0.2), rock, (0, 4.8, 0)), (ell(1.75, 2.3, 0.9), gem, (0, 7.0, 0.3))], R=4.3, y=-3.0)


@icon("choir_fork", shiny=True)
def choir_fork():
    """Камертон Хора: разомкнутое кольцо бледного золота, как согнутый камертон; между зубцами дрожит молочная жемчужина."""
    bell = Mat((0x5C4A22, 0x9C8446, 0xCDB678, 0xECDCA6, 0xFCF4D2, 0xFFFFFF), metal=True, spec=0.65, gloss=16)
    milk = Mat((0x6A5E9C, 0xA89CD8, 0xD4CAF6, 0xF0EAFF, 0xFFFFFF, 0xFFFFFF), spec=0.9, gloss=14, trans=0.35, glow=0.15)
    pose, at_ = (10, -18, 0), lambda a: (5.0 * math.cos(math.radians(a)), 5.0 * math.sin(math.radians(a)), 0.0)
    band = tube([at_(a) for a in range(128, 413, 12)], 0.95)
    objs = [O(band, bell, (0, -0.9, 0), pose), O(sphere(1.7), milk, (0, 5.4, 1.4))]
    for a, b in ((128, 118), (52, 62)):
        objs += [O(cap(at_(a), tuple(v * 1.18 for v in at_(b)), 1.05, 1.35), bell, (0, -0.9, 0), pose)]
    objs += [O(lathe([(-1.2, 0.5), (-0.6, 1.25), (0.5, 1.25), (1.0, 0.6)], 0.7), bell, (0.2, -6.6, 0.4), pose)]
    return dict(objs=objs, size=15.2)


@icon("queen_signet", shiny=True)
def queen_signet():
    """Перстень Королевы: золото, шестигранная печатка из тёмного мёда, по плечам кольца — два восковых крылышка."""
    gold = Mat(GOLD, metal=True, spec=0.6, gloss=18)
    honey = Mat((0x4A1C04, 0x7E3A08, 0xB25E0E, 0xDC8A20, 0xFFC050, 0xFFF0C0), spec=0.9, gloss=16, trans=0.4, amb=0.16)
    six = lambda r, h: hull([((math.cos(math.radians(a)), math.sin(math.radians(a)), 0), r) for a in range(30, 390, 60)] + [((0, 0, 1), h), ((0, 0, -1), h)])
    pose = (12, -16, 0)
    objs = [O(torus(5.2, 0.95), gold, (0, -1.6, 0), pose), O(six(3.0, 1.1), gold, (0, 3.9, 1.0), (4, -10, 0)), O(lambda p: six(1.95, 1.3)(p) - 0.3, honey, (0, 3.9, 1.6), (4, -10, 0))]
    for s in (1, -1):
        objs.append(O(puff(poly2([(s * 2.2, 0.2), (s * 4.6, 1.6), (s * 6.2, 1.2), (s * 6.0, -0.4), (s * 4.2, -1.6), (s * 2.4, -1.6)]), 0.7, 1.0), gold, (0, 3.4, 0.3), (4, -10, 0)))
    return dict(objs=objs, size=15.2)


@icon("madman_loop", shiny=True)
def madman_loop():
    """Петля Безумца: ободок перекручен сам в себя и нигде не кончается; по ребру бежит розовый огонь."""
    glow = ramp(0x5A0A3A, 0xA0206C, 0xE048A0, 0xFF86C8, 0xFFC6E6, 0xFFFFFF)

    def twist(p):
        a = np.arctan2(p[:, 1], p[:, 0])
        x, z = np.hypot(p[:, 0], p[:, 1]) - 4.9, p[:, 2]
        c, s = np.cos(a * 1.5 + 0.7), np.sin(a * 1.5 + 0.7)
        u, w = x * c + z * s, -x * s + z * c
        d = np.stack([np.abs(u) - 1.75, np.abs(w) - 0.42], axis=1)
        return (np.linalg.norm(np.maximum(d, 0), axis=1) + np.minimum(d.max(axis=1), 0) - 0.3) * 0.72

    def fn(q, v, n):
        a = np.arctan2(q[:, 1], q[:, 0])
        x, z = np.hypot(q[:, 0], q[:, 1]) - 4.9, q[:, 2]
        u = x * np.cos(a * 1.5 + 0.7) + z * np.sin(a * 1.5 + 0.7)
        edge = np.abs(u) > 1.5
        return np.where(edge, np.maximum(v, 0.66), v), np.where(edge, 1, 0)
    dark = Mat((0x140A1E, 0x2E1A40, 0x4C3066, 0x704C90, 0x9C76BC, 0xD8BCF0), glow, spec=0.7, gloss=16, fn=fn)
    return dict(objs=[O(twist, dark, (0, 0, 0), (22, -30, 0))], size=15.2)


def pendant_chain(mat, w=5.6, top=7.2, low=1.2, bead=0.62):
    """Цепочка ожерелья: дуга из звеньев от верхних углов к подвеске."""
    out = []
    for i in range(15):
        t = i / 14
        x = -w + 2 * w * t
        y = low + (top - low) * abs(2 * t - 1) ** 1.7
        out.append(O(ell(bead * (1.0 if i % 2 else 0.8), bead * (0.8 if i % 2 else 1.0), 0.5), mat, (x, y, -0.4)))
    return out


@icon("mother_tear", shiny=True)
def mother_tear():
    """Слеза Матери: крупная капля розового студня в серебряных лепестках, внутри светлый пузырёк."""
    silver = Mat((0x34384C, 0x666E88, 0x98A2BC, 0xC4CCE0, 0xE8EEF8, 0xFFFFFF), metal=True, spec=0.65)
    jelly = Mat((0x6E1A4C, 0xB43C84, 0xE468B0, 0xFF9CD2, 0xFFD0EA, 0xFFFFFF), spec=0.95, gloss=14, trans=0.55, amb=0.24, glow=0.1)
    drop = lathe([(-4.3, 0.1), (-4.0, 1.5), (-3.0, 2.8), (-1.5, 3.4), (0.2, 3.0), (2.0, 1.7), (3.4, 0.7), (4.4, 0.1)], 0.72)
    petal = lambda s: puff(poly2([(0, 2.6), (s * 1.0, 1.9), (s * 2.5, 0.2), (s * 3.0, -1.7), (s * 1.7, -0.5), (0, 0.8)]), 0.5, 0.8)
    return dict(objs=pendant_chain(silver) + [O(drop, jelly, (0, -2.6, 0.4)), O(petal(1), silver, (0, 0.4, 2.2)), O(petal(-1), silver, (0, 0.4, 2.2)), O(sphere(0.75), silver, (0, 2.3, 1.0)),
                O(sphere(0.62), Mat((0xFFC0E0, 0xFFE0F0, 0xFFFFFF), glow=0.6), (-1.0, -3.4, 3.5))], size=15.4)


@icon("weaver_spindle", shiny=True)
def weaver_spindle():
    """Веретено Ткача: точёное веретено с намотанной золотой нитью на фиолетовом шнурке."""
    cord = Mat((0x20103C, 0x44287A, 0x6C48AE, 0x9870D8, 0xC4A6F4, 0xF0E4FF), spec=0.3)
    wood = Mat((0x1E1230, 0x3C2A5C, 0x5E4688, 0x866AB4, 0xB49ADC, 0xE8DAFF), spec=0.5)
    gold = Mat(GOLD, metal=True, spec=0.6)

    def fn(q, v, n):
        k = (q[:, 1] + 0.3 * np.arctan2(q[:, 0], np.abs(q[:, 2]) + 1e-6)) % 0.95
        return v + 0.17 * np.cos(k / 0.95 * 2 * math.pi)
    th = Mat(FATE_THREAD, glow=0.25, spec=0.5, gloss=8, fn=fn)
    body = lathe([(-7.2, 0.12), (-5.0, 0.7), (-3.6, 0.85), (2.4, 0.85), (3.0, 1.0), (3.6, 0.7)], 0.72)
    cop = lathe([(-3.2, 0.8), (-2.2, 2.1), (-0.4, 2.75), (1.2, 2.2), (2.0, 0.9)], 0.72)
    whorl = lathe([(-4.4, 1.0), (-4.1, 2.3), (-3.6, 2.4), (-3.2, 1.0)], 0.72)
    return dict(objs=pendant_chain(cord, bead=0.5, low=2.6) + [O(body, wood, (0, -0.2, 0.6)), O(cop, th, (0, -0.2, 0.6)), O(whorl, gold, (0, -0.2, 0.6)), O(sphere(0.85), gold, (0, 3.7, 0.7))], size=15.6)


# ---------- Бездонный лабиринт (п. 4.145) ----------

ABYSS = (0x120A24, 0x2E1C58, 0x563A9C, 0x8A66DC, 0xC0A4FF, 0xF6F0FF)


@icon("abyss_shard", shiny=True)
def abyss_shard():
    """Осколок Бездны: тёмный скол с проваленной серединой, в провале светится завиток воронки."""
    m = Mat(ABYSS, spec=0.8, gloss=12, trans=0.35, amb=0.18)
    lit = Mat((0x5A34C0, 0x8A5CF0, 0xB48CFF, 0xDCC8FF, 0xFFFFFF, 0xFFFFFF), glow=0.75)
    body = roof(poly2([(-1.4, -6.6), (2.2, -5.0), (4.6, -1.0), (3.6, 2.6), (1.2, 6.8), (-1.8, 5.2), (-4.4, 1.2), (-3.8, -3.2)]), 0.7)
    curl = [(0.35 * (0.6 + 0.42 * i) * math.cos(0.62 * i), 0.42 * (0.6 + 0.42 * i) * math.sin(0.62 * i), 0) for i in range(15)]
    chip = roof(poly2([(3.6, -6.4), (6.0, -5.0), (4.8, -3.0)]), 0.7)
    return dict(objs=[O(cut(body, at(ell(2.7, 3.2, 1.7), (0, 0, 2.9))), m, (0, 0, 0), (0, 0, -16)), O(tube(curl, 0.5, 0.28), lit, (0.1, -0.1, 1.9), (0, 0, -16)), O(chip, m, (0.2, 0, 0.8))])


@icon("abyss_eye", shiny=True)
def abyss_eye():
    """Око Бездны: на тёмной цепи камень-воронка в золотых веках; зрачка нет — завиток уходит в черноту."""
    chain, gold = Mat((0x1A1626, 0x3A3450, 0x5E567C, 0x8A82AA, 0xBCB4D8, 0xF0ECFF), metal=True, spec=0.5), Mat(GOLD, metal=True, spec=0.65)

    def fn(q, v, n):
        r, a = np.hypot(q[:, 0], q[:, 1]) + 1e-6, np.arctan2(q[:, 1], q[:, 0])
        arm = 0.5 + 0.5 * np.cos(3 * a + 3.4 * np.log(r))
        return np.where(r < 0.75, 0.05, 0.22 + 0.62 * arm * np.clip((3.3 - r) / 1.2, 0.25, 1))
    gem = Mat((0x0A0616, 0x2C1A5E, 0x5E3AB4, 0x9A70F4, 0xD0B8FF, 0xFFFFFF), spec=0.8, gloss=20, glow=0.3, fn=fn)
    lid = lambda s: puff(poly2([(-5.2, s * 0.2), (-3.4, s * 2.8), (0, s * 4.3), (3.4, s * 2.8), (5.2, s * 0.2), (3.3, s * 1.5), (0, s * 2.7), (-3.3, s * 1.5)]), 0.9, 0.9)
    drop = lathe([(-1.7, 0.1), (-0.9, 0.8), (0.2, 0.7), (1.3, 0.1)], 0.7)
    return dict(objs=pendant_chain(chain, bead=0.8, low=2.4) + [O(sphere(3.3), gem, (0, -2.4, 0)), O(lid(1), gold, (0, -2.4, 1.9)), O(lid(-1), gold, (0, -2.4, 1.9)), O(sphere(0.8), gold, (0, 2.3, 1.2)),
                O(drop, Mat(ABYSS, spec=0.8, glow=0.2), (0, -7.4, 1.6))], size=15.6)


BOONS = {"might": ("fist", (0x5A1808, 0xA83A12, 0xE87024, 0xFFA850, 0xFFDCA0, 0xFFFFF0)), "skin": ("shield", (0x262C38, 0x4C5668, 0x78869C, 0xA8B6CA, 0xD8E2F0, 0xFFFFFF)),
         "vigor": ("heart", (0x4A0612, 0x9A1428, 0xDC2E44, 0xFF6474, 0xFFB0B4, 0xFFFFFF)), "spring": ("leafy", (0x0E3A20, 0x1E7A40, 0x3CB860, 0x7CE88A, 0xC8FFC8, 0xFFFFFF)),
         "thirst": ("drops", (0x3A0410, 0x7E0C20, 0xBC1C34, 0xEC4A5C, 0xFF9AA0, 0xFFF0F0)), "haste": ("feather", (0x1C4A4A, 0x3A8C88, 0x6CC8BC, 0xA8F0DC, 0xE0FFF4, 0xFFFFFF)),
         "thrift": ("flask", (0x0C2C5A, 0x1C5CA8, 0x3C96E0, 0x7CC8FF, 0xC8ECFF, 0xFFFFFF)), "greed": ("shards", (0x5A3E08, 0xA87414, 0xE4AE2C, 0xFFDC5E, 0xFFF4B4, 0xFFFFFF))}


@icon(*[f"abyss_boon_{k}" for k in BOONS])
def boon(name):
    """Дары Бездны: знак целиком из светящегося камня своего цвета — его видно через всю комнату."""
    kind, pal = BOONS[name[len("abyss_boon_"):]]
    m = Mat(pal, spec=0.7, gloss=12, trans=0.35, glow=0.22, amb=0.24)
    if kind == "heart":
        f = union(melt(1.6, at(ell(2.5, 2.7, 1.9), (-1.75, 1.5, 0), (0, 0, 28)), at(ell(2.5, 2.7, 1.9), (1.75, 1.5, 0), (0, 0, -28)), at(lathe([(-4.4, 0.1), (-3.0, 1.3), (-1.0, 2.9), (1.0, 2.8)], 0.7), (0, -0.3, 0))))
    elif kind == "drops":
        f = union(at(sym_drop(), (-1.0, 0.4, 0)), at(sym_drop(), (3.4, -2.6, 0.6), s=0.48))
    elif kind == "flask":
        f = union(lathe([(-4.6, 1.8), (-4.2, 3.3), (-2.8, 3.9), (-0.8, 3.2), (0.9, 1.2), (3.0, 1.1), (3.3, 1.8), (4.2, 1.8)], 0.55), at(sphere(1.1), (0, 5.0, 0)))
    elif kind == "shards":
        f = union(*[at(roof(poly2([(-1.3, -4.0), (1.2, -4.2), (1.7, 0.6), (0.1, 4.6), (-1.6, 1.0)]), 0.8), (x, y, z), (0, 0, a), s=s) for x, y, z, a, s in ((0.4, 0.9, 0.6, -14, 1.25), (-4.3, -3.2, 0, 34, 0.55), (4.6, -4.0, 0.2, -52, 0.5))])
    else:
        f = {"fist": sym_fist, "shield": sym_shield, "leafy": sym_leafy, "feather": sym_feather}[kind]()
    return dict(objs=[O(f, m)], size=14.4)


def write(names=None):
    """Пишет значки в textures/item. Возвращает имена для манифеста."""
    names = list(names or ICONS)
    for n, a in zip(names, draw_all(names)):
        p = RES / "textures/item" / f"{n}.png"
        Image.fromarray(a, "RGBA").save(p)
        if n == "bond_charm":
            Image.fromarray(charm_gem(), "RGBA").save(p.with_name("bond_charm_gem.png"))
        if n == "path_rune":
            Image.fromarray(path_rune_sign(), "RGBA").save(p.with_name("path_rune_sign.png"))
        meta = p.with_name(p.name + ".mcmeta")
        if meta.exists() and not ICONS[n][2]:
            meta.unlink()
    return [f"item/{n}" for n in names]


def sheet(names, path):
    C, cell = 9, 200
    im = Image.new("RGB", (C * cell, ((len(names) + C - 1) // C) * cell), (139, 139, 139))
    for i, (n, a) in enumerate(zip(names, draw_all(names))):
        a = Image.fromarray(a, "RGBA")
        b = a.resize((160, 160), Image.NEAREST)
        x, y = i % C * cell, i // C * cell
        im.paste(b, (x + 2, y + 2), b)
        im.paste(a, (x + 164, y + 4), a)
    im.save(path)


if __name__ == "__main__":
    args = sys.argv[1:]
    out = args.pop(args.index("--sheet") + 1) if "--sheet" in args else None
    args = [a for a in args if a != "--sheet"]
    names = [n for n in ICONS if not args or any(n.startswith(a) for a in args)]
    if out:
        sheet(names, out)
        print(len(names), " ".join(names))
    else:
        write(names)
        import GenIcons
        GenIcons.shiny_icons([n for n in names if ICONS[n][2]])
        print("значков:", len(names))
