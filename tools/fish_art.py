"""Дивные рыбы (п. 4.146): один рисунок — и вид сбоку 48×24 (аквариум, вываживание, книга улова), и значок 32×32 наискось.

Рыба описана числами: контур спины и брюха, плавники, хвост, палитра и узор. Просмотр: python tools/fish_art.py файл.png"""
import math
import sys

import numpy as np
from PIL import Image

W, H, SS = 48, 24, 6


def rgb(c):
    return np.array([(c >> 16) & 255, (c >> 8) & 255, c & 255], float)


def curve(pts, u):
    """Плавная кривая через точки (u, v) — монотонный кубик, без волн между точками."""
    x = np.array([p[0] for p in pts], float)
    y = np.array([p[1] for p in pts], float)
    d = np.diff(y) / np.diff(x)
    m = np.concatenate([[d[0]], np.where(d[:-1] * d[1:] > 0, 2 * d[:-1] * d[1:] / (d[:-1] + d[1:] + 1e-9), 0), [d[-1]]])
    i = np.clip(np.searchsorted(x, u) - 1, 0, len(d) - 1)
    h = x[i + 1] - x[i]
    t = np.clip((u - x[i]) / h, 0, 1)
    return (2 * t**3 - 3 * t**2 + 1) * y[i] + (t**3 - 2 * t**2 + t) * h * m[i] + (-2 * t**3 + 3 * t**2) * y[i + 1] + (t**3 - t**2) * h * m[i + 1]


def hash2(i, j, seed=0):
    v = np.sin(i * 127.1 + j * 311.7 + seed * 74.7) * 43758.5453
    return v - np.floor(v)


def blotch(x, y, cell, seed):
    """Мягкие пятна: 0…1."""
    i, j = np.floor(x / cell), np.floor(y / cell)
    f, g = x / cell - i, y / cell - j
    f, g = f * f * (3 - 2 * f), g * g * (3 - 2 * g)
    h = lambda a, b: hash2(i + a, j + b, seed)
    return (h(0, 0) * (1 - f) + h(1, 0) * f) * (1 - g) + (h(0, 1) * (1 - f) + h(1, 1) * f) * g


def poly(x, y, pts):
    """Внутри многоугольника."""
    c = np.zeros(x.shape, bool)
    n = len(pts)
    for k in range(n):
        (x0, y0), (x1, y1) = pts[k], pts[(k + 1) % n]
        hit = (y0 > y) != (y1 > y)
        c ^= hit & (x < (x1 - x0) * (y - y0) / ((y1 - y0) or 1e-9) + x0)
    return c


def smooth(pts, n=10):
    """Замкнутый контур через точки, скруглённый (Катмулл — Ром)."""
    out = []
    m = len(pts)
    for k in range(m):
        p0, p1, p2, p3 = (np.array(pts[(k + d) % m], float) for d in (-1, 0, 1, 2))
        for t in np.linspace(0, 1, n, endpoint=False):
            out.append(tuple(0.5 * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t + (3 * p1 - p0 - 3 * p2 + p3) * t**3)))
    return out


# палитры: пять ступеней от тени к свету
def pal(*c):
    return [rgb(v) for v in c]


class Fish:
    """nose, root — где нос и корень хвоста; top/bot — высота спины и брюха над осью (доля пути от носа, пиксели)."""

    def __init__(self, nose, root, top, bot, back, side, belly, fin, tail, fins=(), eye=(0.13, 1.6, 1.5), iris=0xF6D65A, scales=0.5, spots=None, glow=(), mouth=1.0, seed=1, extra=None, axis=12.0,
                 bend=0.0, ribbon=None, waves=1.0):
        self.__dict__.update(locals())
        del self.__dict__["self"]


def paint(f, x, y):
    """Цвет и непрозрачность в точках (пиксели бокового вида, y вниз, голова справа)."""
    out = np.zeros(x.shape + (3,))
    a = np.zeros(x.shape, bool)
    lay = np.zeros(x.shape, int)            # 1 — плавник, 2 — тело: граница между ними темнее
    u = (f.nose - x) / (f.nose - f.root)
    mid = f.axis + f.bend * np.sin(np.clip(u, 0, 1.2) * 2 * math.pi * f.waves)

    def put(mask, col, layer):
        out[mask] = col[mask]
        a[mask] = True
        lay[mask] = layer

    def fin_(pts, root, colors, rays=9.0, layer=1, flow=0.0):
        """Плавник: светлее к краю, лучи расходятся от корня."""
        m = poly(x, y - (mid - f.axis) * 0, smooth(pts))
        r = np.hypot(x - root[0], y - root[1])
        far = max(math.hypot(px - root[0], py - root[1]) for px, py in pts)
        ang = np.arctan2(y - root[1], x - root[0])
        k = 0.9 + 2.6 * np.clip(r / far, 0, 1) + 0.75 * np.sin(ang * rays + r * flow)
        put(m, np.stack(colors)[np.clip(np.rint(k), 0, 4).astype(int)], layer)

    for pts, root, colors, *rest in f.tail:
        fin_(pts, root, colors, *rest)
    for pts, root, colors, *rest in f.fins:
        if not (rest and rest[-1] == "front"):
            fin_(pts, root, colors, *[r for r in rest if r != "front"])

    if f.ribbon:                                                                    # сплошная оборка угря: вдоль спины и брюха, к хвосту сходится
        up, low, u0, colors = f.ribbon
        t, b = curve(f.top, np.clip(u, 0, 1)), curve(f.bot, np.clip(u, 0, 1))
        grow = np.clip((u - u0) / 0.16, 0, 1) * np.clip((1.06 - u) / 0.3, 0, 1) ** 0.6
        d = mid - y
        w = 0.35 * np.sin(x * 0.8)
        far = np.where(d > 0, (d - t) / np.maximum(up * grow + w, 0.1), (-d - b) / np.maximum(low * grow + w, 0.1))
        k = np.clip(np.rint(1.2 + 1.8 * far + 0.6 * np.sin(x * 2.1 + d)), 0, 4).astype(int)
        put((far <= 1) & (u > u0) & (u < 1.05), np.stack(colors)[k], 1)

    # тело
    t, b = curve(f.top, np.clip(u, 0, 1)), curve(f.bot, np.clip(u, 0, 1))
    d = mid - y
    body = (u >= 0) & (u <= 1) & (d <= t) & (d >= -b)
    ny = np.where(d >= 0, d / np.maximum(t, 0.3), d / np.maximum(b, 0.3))          # 1 — хребет, −1 — брюхо
    lit = 2.35 + 1.5 * ny - 1.1 * np.clip(ny - 0.72, 0, 1) * 4 - 0.6 * np.clip(-ny - 0.6, 0, 1) * 3
    lit += 0.7 * np.exp(-((ny - 0.42) / 0.16) ** 2)                                # блик вдоль спины
    if f.scales:                                                                    # чешуя: дуги в шахматном порядке
        s = 2.6
        row = np.floor((y + 100) / (s * 0.62))
        cx = (x + row % 2 * s / 2) % s - s / 2
        cy = (y + 100) % (s * 0.62)
        arc = np.hypot(cx * 0.9, cy - s * 0.1)
        lit += f.scales * np.where(u > 0.27, np.clip(1.15 - arc, -0.8, 0.8), 0)
    k = np.clip(np.rint(lit), 0, 4).astype(int)
    col = np.stack(f.side)[k]
    edge = 0.34 + 0.12 * np.sin(x * 0.9)
    col = np.where((ny > edge)[..., None], np.stack(f.back)[k], col)
    col = np.where((ny < -0.38 - 0.1 * np.sin(x * 0.7 + 2))[..., None], np.stack(f.belly)[np.clip(k + 1, 0, 4)], col)
    if f.spots:
        cell, cut, colors, lo, hi = f.spots
        m = (blotch(x, y * 1.15, cell, f.seed) > cut) & (ny > lo) & (ny < hi) & (u > 0.24)
        col = np.where(m[..., None], np.stack(colors)[k], col)
    # жаберная крышка и рот
    gill = np.abs(np.hypot((u - 0.10) * (f.nose - f.root), d * 0.9) - 5.4) < 0.42
    col = np.where((gill & (u > 0.2) & (np.abs(ny) < 0.72))[..., None], np.stack(f.side)[np.clip(k - 2, 0, 4)], col)
    put(body, col, 2)
    if f.mouth:
        m = body & (np.abs(d + 0.9 * f.mouth) < 0.42) & (u < 0.085)
        put(m, np.broadcast_to(f.back[1] * 0.8, out.shape), 2)
    for pts, root, colors, *rest in f.fins:
        if rest and rest[-1] == "front":
            fin_(pts, root, colors, *[r for r in rest if r != "front"], layer=3)
    if f.extra:
        f.extra(x, y, u, d, ny, put)
    # глаз: тёмное веко, радужка, зрачок, искра
    eu, ed, er = f.eye
    ex, ey = f.nose - eu * (f.nose - f.root), f.axis + f.bend * math.sin(eu * 2 * math.pi * f.waves) - ed
    r = np.hypot(x - ex, y - ey)
    put((r < er + 0.5) & a, np.broadcast_to(f.back[1] * 0.75, out.shape), 4)
    put(r < er, np.broadcast_to(rgb(f.iris), out.shape), 4)
    put(np.hypot(x - ex - 0.15, y - ey) < er * 0.56, np.broadcast_to(rgb(0x120E1A), out.shape), 4)
    put(np.hypot(x - ex + er * 0.3, y - ey + er * 0.42) < er * 0.3, np.broadcast_to(rgb(0xFFFFFF), out.shape), 4)
    return out, a, lay


def shot(f, w, h, to):
    """Картинка w×h; to(x, y) — из её пикселей в пиксели бокового вида."""
    y, x = np.mgrid[0:h * SS, 0:w * SS]
    c, a, lay = paint(f, *to((x + 0.5) / SS, (y + 0.5) / SS))
    n = SS * SS
    cell = lambda v: v.reshape(h, SS, w, SS, -1).transpose(0, 2, 1, 3, 4).reshape(h, w, n, -1)
    cc, aa, ll = cell(c), cell(a.astype(float))[..., 0], cell(lay)[..., 0]
    solid = aa.mean(2) >= 0.46
    out = np.zeros((h, w, 4))
    for j in range(h):
        for i in range(w):
            if not solid[j, i]:
                continue
            # главный слой пикселя и его самый частый цвет: края чёткие, без грязной середины
            m = aa[j, i] > 0
            top = np.bincount(ll[j, i][m]).argmax()
            px = cc[j, i][m & (ll[j, i] == top)]
            u, cnt = np.unique(px.round().astype(int), axis=0, return_counts=True)
            out[j, i] = [*u[cnt.argmax()], 255]
    # контур: край темнеет в свой цвет
    s = np.pad(solid, 1)
    inner = s[:-2, 1:-1] & s[2:, 1:-1] & s[1:-1, :-2] & s[1:-1, 2:]
    rim = solid & ~inner
    out[rim, :3] = out[rim, :3] * 0.6 + np.array([16, 10, 30]) * 0.4
    return Image.fromarray(np.clip(out.round(), 0, 255).astype("uint8"), "RGBA")


def side(f):
    return shot(f, W, H, lambda x, y: (x, y))


def icon(f, scale=0.8, deg=33):
    """Наискось, головой вправо-вверх, на 32×32."""
    s, c = math.sin(math.radians(deg)), math.cos(math.radians(deg))
    cx, cy = f.center if hasattr(f, "center") else (24, 12)

    def to(x, y):
        dx, dy = (x - 16) / scale, (y - 16) / scale
        return cx + dx * c - dy * s, cy + dx * s + dy * c
    return shot(f, 32, 32, to)


# ---------- рыбы ----------

HONEY = pal(0x5A2C0C, 0x9A5414, 0xD88A24, 0xF4B848, 0xFFE59A)
AMBER = pal(0x5E1E08, 0xA8400E, 0xE87420, 0xFFA548, 0xFFDC9C)
CREAM = pal(0x8A5A2C, 0xC49450, 0xE8C27C, 0xFAE2AE, 0xFFF6DA)
BARK = pal(0x2C1608, 0x4E2A10, 0x74441C, 0x9C6630, 0xC8944E)
MOON = pal(0x34466E, 0x5E7AA8, 0x94B2D8, 0xC6DCF4, 0xF6FCFF)
NIGHT = pal(0x141A3C, 0x243062, 0x3C4E8E, 0x5E76B8, 0x94AEE0)
STORM = pal(0x0E2436, 0x1C425C, 0x306A8A, 0x54A0BE, 0x9ADCEC)
SPARK = pal(0x2A6A8A, 0x4AA8D0, 0x84DCF4, 0xC4F6FF, 0xFFFFFF)
GOLD = pal(0x5A3C10, 0x94681C, 0xCC9C34, 0xF0CC62, 0xFFF2B8)
BLIGHT = pal(0x260A2A, 0x48164C, 0x742A72, 0xA44A98, 0xDC88C8)
SICK = pal(0x3A3A16, 0x62642A, 0x929646, 0xBEC26C, 0xE6E8A4)
MOSS = pal(0x16301C, 0x28502C, 0x447640, 0x6CA45A, 0xA4D488)
CLAY = pal(0x4A3A22, 0x78603A, 0xA68A58, 0xD0B47E, 0xF0DCAE)
VEIL = pal(0x2A2060, 0x483A92, 0x6E5EC4, 0x9C8EEC, 0xD4CAFF)
MIST = pal(0x6A62A8, 0x948CD0, 0xBCB6EE, 0xDEDAFF, 0xFAF8FF)
JELLY = pal(0x145038, 0x228058, 0x3EB07E, 0x74DAA6, 0xC2FAD8)
PRISM = pal(0x6A2C84, 0x9E50BC, 0xCE84E6, 0xEEB6FA, 0xFFE8FF)
ICE = pal(0x2C5A86, 0x4C8ABC, 0x7EBCE4, 0xB4E2FA, 0xEEFCFF)
ASH = pal(0x1A1618, 0x302A2C, 0x4C4444, 0x6E6460, 0x9C9088)
EMBER = pal(0x6A1808, 0xB43410, 0xF06A20, 0xFFA848, 0xFFE8A0)
VOID = pal(0x0C081C, 0x1A1238, 0x2E2060, 0x4A3490, 0x7A5CCC)
STAR = pal(0x3C2A80, 0x6A4EC8, 0x9C80F4, 0xD0BCFF, 0xFFFFFF)


def fork(x, y, l, h, c, cut=0.45, rays=9.0):
    """Хвост вилкой от корня (x, y) влево: длина l, полуразмах h."""
    return ((x + 1.5, y - 1.2), (x - l * 0.55, y - h * 0.7), (x - l, y - h), (x - l * 0.86, y - h * 0.4), (x - l * cut, y), (x - l * 0.86, y + h * 0.4), (x - l, y + h), (x - l * 0.55, y + h * 0.7),
            (x + 1.5, y + 1.2)), (x + 2, y), c, rays


def lights(points, colors, r=0.75):
    """Огоньки на боку: (доля пути, высота в долях)."""
    def draw(x, y, u, d, ny, put):
        for pu, pn in points:
            q = np.hypot((u - pu) * 32, (ny - pn) * 3.4)
            put((q < r) & (np.abs(ny) < 0.95) & (u > 0) & (u < 1), np.broadcast_to(colors[4], x.shape + (3,)), 5)
    return draw


def crescent(x, y, u, d, ny, put):
    """Золотой месяц на боку."""
    m = (np.hypot(x - 29.2, y - 11.6) < 2.1) & (np.hypot(x - 30.4, y - 11.2) > 1.75)
    put(m, np.broadcast_to(GOLD[3], x.shape + (3,)), 5)


def lure(x, y, u, d, ny, put):
    """Удочка огневицы: ус со лба и уголёк на нём."""
    t = np.linspace(0, 1, 40)
    px, py = 37 + 6.5 * t, 5.2 - 3.6 * np.sin(t * math.pi * 0.78)
    r = np.min(np.hypot(x[..., None] - px, y[..., None] - py), axis=-1)
    put(r < 0.55, np.broadcast_to(ASH[2], x.shape + (3,)), 5)
    q = np.hypot(x - 44.2, y - 3.6)
    for rad, c in ((2.0, EMBER[2]), (1.4, EMBER[3]), (0.8, EMBER[4])):
        put(q < rad, np.broadcast_to(c, x.shape + (3,)), 5)


def scutes(x, y, u, d, ny, put):
    """Звёздные щитки осетра: ромбики вдоль бока, каждый со светлой серединой."""
    for k in range(7):
        pu = 0.27 + 0.105 * k
        q = np.abs(u - pu) * 31 / 1.35 + np.abs(d - 0.5) / 1.05
        put((q < 1) & (u < 1), np.broadcast_to(STAR[2], x.shape + (3,)), 5)
        put((q < 0.45) & (u < 1), np.broadcast_to(STAR[4], x.shape + (3,)), 5)


FISH = {
    # карп: горбатая спина, длинный спинной плавник, усики
    "honey_carp": Fish(43, 12, [(0, 0.6), (0.12, 4.2), (0.36, 7.4), (0.7, 5.2), (1, 1.7)], [(0, 1.2), (0.14, 3.6), (0.42, 5.6), (0.75, 4.0), (1, 1.6)], BARK, HONEY, CREAM, AMBER,
                       tail=[fork(12.6, 12, 9.5, 7.2, AMBER, 0.55)],
                       fins=[(((32, 5.6), (29, 1.6), (22, 2.2), (17, 5.4), (16.5, 9), (25, 6.6)), (25, 14), AMBER, 14.0), (((22, 16.4), (17.4, 20.4), (16.4, 18), (18.4, 15.4)), (22, 14), AMBER),
                             (((31, 16.6), (26, 21), (25.6, 18.4), (27.4, 16.4)), (31, 14), AMBER), (((34, 14.6), (29, 18.2), (28.2, 16), (31, 13.6)), (35, 13.4), AMBER, 9.0, "front")], scales=0.75, seed=3),
    # окунь: колючий спинной плавник, тёмные подпалины по спине
    "amber_perch": Fish(43, 13, [(0, 0.5), (0.14, 3.2), (0.38, 6.2), (0.7, 4.0), (1, 1.4)], [(0, 1.6), (0.14, 3.6), (0.4, 5.4), (0.75, 3.2), (1, 1.4)], BARK, AMBER, CREAM, AMBER,
                        tail=[fork(13.4, 12, 9, 6, AMBER, 0.6)],
                        fins=[(((34, 6.6), (32.6, 1.2), (30, 3.4), (28, 0.8), (26, 3), (24, 1.6), (22.4, 7.6)), (28, 13), EMBER, 12.0), (((20.6, 8), (18.6, 4.4), (15.6, 6.4), (15.4, 9.6)), (20, 12), AMBER),
                              (((22, 16), (18, 20), (17, 17), (18, 14.8)), (22, 13), EMBER), (((33, 14.4), (28, 17.8), (27.6, 15.4), (30.6, 13.2)), (34, 13), EMBER, 9.0, "front")],
                        spots=(4.6, 0.6, BARK, 0.0, 0.95), scales=0.5, iris=0xFFE08A, seed=8),
    # гольян: тонкая серебряная рыбка с месяцем на боку
    "moon_minnow": Fish(42, 15, [(0, 0.5), (0.2, 3.0), (0.45, 3.7), (0.8, 2.0), (1, 0.9)], [(0, 1.0), (0.2, 2.8), (0.45, 3.6), (0.8, 1.9), (1, 0.9)], NIGHT, MOON, MOON, MOON,
                        tail=[fork(15.4, 12, 10, 5.6, MOON, 0.42)],
                        fins=[(((27, 8.8), (24, 4.4), (21, 6), (21.4, 9.6)), (26, 13), MOON), (((25, 15), (21, 18.6), (20.4, 15.8)), (25, 12), MOON), (((33, 13.4), (28.6, 16.2), (28.6, 14)), (34, 12.6), MOON, 9.0, "front")],
                        eye=(0.14, 0.9, 1.45), iris=0xE8F4FF, scales=0.35, extra=crescent, seed=2),
    # угорь: длинное тело с плавником по всей спине, искры на боку
    "storm_eel": Fish(45.5, 3, [(0, 1.1), (0.05, 2.7), (0.14, 3.1), (0.24, 2.5), (0.6, 2.5), (0.85, 1.7), (1, 0.5)], [(0, 1.3), (0.05, 2.4), (0.14, 2.6), (0.24, 2.3), (0.6, 2.3), (0.85, 1.6), (1, 0.5)],
                      STORM, STORM, SPARK, SPARK, tail=[], ribbon=(1.9, 1.3, 0.22, SPARK), fins=[(((36.4, 14.6), (32, 18.4), (31.4, 15.4)), (37, 13.4), SPARK, 9.0, "front")],
                      eye=(0.085, 1.0, 1.35), iris=0xFFF2A0, scales=0, spots=(3.0, 0.72, SPARK, -0.35, 0.6), mouth=1.0, seed=5, bend=4.2, waves=1.35),
    # щука: вытянутая морда, плавники отнесены к хвосту, золотые звёзды по бокам
    "star_pike": Fish(47, 12, [(0, 0.7), (0.16, 1.7), (0.3, 3.4), (0.55, 4.0), (0.85, 2.8), (1, 1.3)], [(0, 0.8), (0.16, 1.9), (0.3, 3.2), (0.55, 3.8), (0.85, 2.6), (1, 1.3)], NIGHT, NIGHT, MOON, GOLD,
                      tail=[fork(12.4, 12, 9.5, 6.4, GOLD, 0.5)],
                      fins=[(((21, 9), (18.6, 3.8), (14.4, 5.4), (14.4, 9.8)), (20, 13), GOLD), (((21, 15), (18, 20), (14.6, 18), (15, 14.4)), (20, 11), GOLD), (((35, 14.4), (30.6, 18), (30, 15.4)), (36, 13), GOLD, 9.0, "front"),
                            (((27.6, 15.4), (24, 19), (23.4, 16)), (28, 13), GOLD)],
                      eye=(0.2, 1.7, 1.35), iris=0xFFE58A, scales=0, extra=lights([(0.36, 0.3), (0.44, -0.2), (0.53, 0.42), (0.6, -0.05), (0.7, 0.3), (0.79, -0.15), (0.88, 0.2)], GOLD), mouth=0.6, seed=6),
    # барб Скверны: рваные плавники, больные пятна
    "blight_barb": Fish(42, 14, [(0, 0.6), (0.14, 4.0), (0.38, 7.0), (0.72, 4.2), (1, 1.6)], [(0, 1.4), (0.14, 4.0), (0.42, 6.8), (0.74, 4.0), (1, 1.5)], BLIGHT, BLIGHT, SICK, SICK,
                        tail=[(((15, 10.6), (9, 6), (5, 3.4), (7.4, 8.4), (3.6, 10), (8, 12), (4.4, 15.4), (8, 16), (6.6, 20.4), (11.6, 16.6), (15, 13.4)), (17, 12), SICK)],
                        fins=[(((32, 5.8), (30, 0.8), (27.6, 3.6), (24.6, 0.6), (23.4, 4), (19.6, 3), (19.4, 8.4)), (27, 14), SICK, 12.0), (((27, 18), (23, 22.8), (21.6, 19.6), (18, 21), (19, 15.6)), (26, 12), SICK),
                              (((33, 14.4), (28, 18), (28.4, 15.6), (30.6, 13.4)), (34, 13), SICK, 9.0, "front")],
                        spots=(4.0, 0.62, SICK, -0.6, 0.8), iris=0xE8F06A, scales=0.35, seed=11),
    # линь: плотный, мшистый, с круглыми плавниками
    "moss_tench": Fish(43, 12, [(0, 0.8), (0.14, 4.2), (0.42, 6.2), (0.75, 4.8), (1, 2.4)], [(0, 1.6), (0.14, 4.2), (0.42, 6.0), (0.75, 4.6), (1, 2.3)], MOSS, MOSS, CLAY, MOSS,
                       tail=[(((14, 9.4), (9, 6), (4.4, 6.6), (2.8, 12), (4.4, 17.4), (9, 18), (14, 14.6)), (15, 12), MOSS)],
                       fins=[(((29, 6.6), (27, 1.8), (22, 1.4), (19.4, 4.4), (20, 8)), (25, 14), MOSS), (((24, 17), (22, 21.8), (17.6, 21), (17, 16.4)), (23, 12), MOSS), (((34, 15), (30.6, 19.6), (27.4, 18.4), (29.4, 14.6)), (34, 13.4), MOSS, 9.0, "front")],
                       eye=(0.12, 1.8, 1.3), iris=0xFFB04A, scales=0.3, spots=(5.2, 0.64, pal(0x2E4A12, 0x4E7420, 0x7CA636, 0xAED45C, 0xE2F6A0), 0.1, 1.0), seed=4),
    # вуалехвостка: маленькое тело, длинная вуаль хвоста и плавников
    "veiltail": Fish(43, 24, [(0, 0.6), (0.2, 3.8), (0.5, 5.2), (0.8, 3.6), (1, 2.0)], [(0, 1.3), (0.2, 3.8), (0.5, 5.2), (0.8, 3.6), (1, 2.0)], VEIL, VEIL, MIST, MIST,
                     tail=[(((26, 10.4), (18, 5), (9, 2.4), (2.6, 3.4), (6, 8), (1.6, 11), (5.4, 14), (2.4, 18.4), (8, 21.4), (17, 19.4), (26, 13.8)), (28, 12), MIST, 15.0, 1, 0.12)],
                     fins=[(((36, 7), (33, 1.4), (25, 0.8), (17, 3), (22, 6.4), (27.4, 8)), (33, 12), MIST, 10.0), (((33, 16.8), (28, 22.6), (20.6, 22.6), (24, 17.6), (27.6, 15.6)), (33, 12), MIST),
                           (((36, 13.8), (31.4, 17.8), (30.6, 15.4)), (37, 13), MIST, 9.0, "front")],
                     eye=(0.2, 1.2, 1.5), iris=0xFFF0B8, scales=0.3, seed=7),
    # бычок-студень: большая голова, прозрачное тело с огоньками
    "jelly_goby": Fish(42, 14, [(0, 1.6), (0.14, 5.6), (0.32, 6.4), (0.66, 3.6), (1, 1.4)], [(0, 2.2), (0.14, 5.2), (0.32, 5.6), (0.66, 3.2), (1, 1.4)], JELLY, JELLY, JELLY, JELLY,
                       tail=[(((16, 10.6), (10, 6.6), (5, 8), (4, 12), (5, 16), (10, 17.4), (16, 13.4)), (17, 12), JELLY)],
                       fins=[(((29, 6), (26, 1.8), (22.4, 3), (22.4, 8)), (28, 13), JELLY), (((21, 8.4), (18, 4.6), (14.4, 6.6), (14.6, 10)), (20, 13), JELLY), (((33, 15), (28, 20.8), (23.6, 19.4), (27, 14.6)), (34, 13), JELLY, 9.0, "front")],
                       eye=(0.15, 2.3, 1.9), iris=0xF6FFE0, scales=0, extra=lights([(0.44, 0.1), (0.56, -0.25), (0.68, 0.2), (0.8, -0.05)], JELLY, 0.8), mouth=1.6, seed=9),
    # призматический карась: гранёный бок, крупная чешуя переливается
    "prism_crucian": Fish(42, 13, [(0, 0.6), (0.14, 4.6), (0.4, 8.0), (0.74, 4.8), (1, 1.8)], [(0, 1.4), (0.14, 4.4), (0.44, 7.4), (0.76, 4.4), (1, 1.7)], ICE, PRISM, ICE, ICE,
                          tail=[fork(13.6, 12, 9.5, 7, ICE, 0.5)],
                          fins=[(((31, 4.6), (28, 0.6), (21.6, 1.6), (17.4, 5.4), (18, 8.6)), (25, 14), ICE, 13.0), (((26, 18.6), (22, 22.8), (18.6, 20), (19.4, 16.4)), (25, 13), ICE), (((33, 14.4), (28, 18.4), (27.4, 15.6)), (34, 13), ICE, 9.0, "front")],
                          spots=(3.2, 0.6, ICE, -0.8, 0.6), iris=0xFFFFFF, scales=0.8, seed=12),
    # огневица: удильщик с угольком на усе, раскрытая пасть
    "ash_angler": Fish(42, 14, [(0, 2.6), (0.12, 6.0), (0.34, 7.6), (0.68, 4.4), (1, 1.6)], [(0, 3.4), (0.12, 6.4), (0.36, 7.6), (0.7, 4.0), (1, 1.5)], ASH, ASH, EMBER, EMBER,
                       tail=[(((16, 10.4), (10, 5), (5, 6.4), (6.6, 12), (5, 17.6), (10, 19), (16, 13.6)), (17, 12), EMBER)],
                       fins=[(((25, 6), (21, 1.6), (17, 3.6), (17.6, 8.6)), (24, 13), EMBER), (((25, 18), (21, 22.4), (17.6, 20), (18.4, 15.6)), (24, 12), EMBER), (((31, 14), (26, 18.4), (25.4, 15.2)), (32, 13), EMBER, 9.0, "front")],
                       eye=(0.16, 3.2, 1.5), iris=0xFFC04A, scales=0, spots=(3.6, 0.68, EMBER, -0.5, 0.85), mouth=0, extra=None, seed=14),
    # осетр Пустоты: длинное рыло, звёздные щитки
    "void_sturgeon": Fish(47, 11, [(0, 0.6), (0.14, 1.9), (0.32, 4.4), (0.6, 4.0), (0.88, 2.0), (1, 1.2)], [(0, 0.5), (0.14, 1.9), (0.32, 3.6), (0.6, 3.4), (0.88, 1.8), (1, 1.1)], VOID, VOID, MIST, STAR,
                          tail=[(((13, 11), (8, 5.4), (2, 1.4), (4.6, 7), (6.6, 11.6), (5, 16.6), (9.6, 15.4), (13, 13)), (15, 12), STAR)],
                          fins=[(((19, 9.4), (16, 5), (12.6, 7), (13, 10.6)), (18, 13), STAR), (((21, 15), (17.4, 19), (15.6, 16.4), (16.6, 13.8)), (20, 11), STAR), (((34, 14.6), (28, 19), (27, 16), (30, 13.8)), (35, 13), STAR, 9.0, "front")],
                          eye=(0.24, 1.7, 1.2), iris=0xE8D8FF, scales=0, extra=scutes, mouth=0.5, seed=15),
}


def jaw(x, y, u, d, ny, put):
    """Пасть огневицы с жаром внутри и зубами, потом ус с угольком."""
    m = (u > -0.01) & (u < 0.2) & (d < -0.6 + 1.2 * (0.2 - u) * 5 * 0.3) & (d > -3.4 + 9 * u) & (ny > -1)
    put(m, np.broadcast_to(EMBER[1], x.shape + (3,)), 5)
    put(m & (d > -1.6), np.broadcast_to(EMBER[3], x.shape + (3,)), 5)
    lure(x, y, u, d, ny, put)


FISH["ash_angler"].extra = jaw


def sheet(path):
    s = 6
    im = Image.new("RGB", (4 * (W * s + 12), 3 * (H * s + 32 * s + 20)), (112, 118, 130))
    for k, (n, f) in enumerate(FISH.items()):
        a, b = side(f), icon(f)
        x, y = k % 4 * (W * s + 12) + 6, k // 4 * (H * s + 32 * s + 20) + 6
        a, b = a.resize((W * s, H * s), 0), b.resize((32 * s, 32 * s), 0)
        im.paste(a, (x, y), a)
        im.paste(b, (x + 40, y + H * s + 4), b)
        c = icon(f)
        im.paste(c, (x + 240, y + H * s + 40), c)
    im.save(path)


if __name__ == "__main__":
    sheet(sys.argv[1])
