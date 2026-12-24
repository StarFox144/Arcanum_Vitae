"""Мебель мага и лунный мрамор (п. 4.128): текстуры, модели, состояния, добыча, рецепты, журнал, переводы, глава книги.

Запуск: python tools/GenDecor.py [art|data]. Модели мебели — тела вращения и наклонные детали, их запекает Blender
(ONLY=... tools/blender/voxel_only.py); названия — в tools/blender/models.txt."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenArt as A  # noqa: E402
import GenTower as G  # noqa: E402

BRASS = "arcanum:block/crucible_brass"
SIDES = ("north", "south", "east", "west", "up", "down")
WOOD = [0x24150F, 0x33201A, 0x452C22, 0x583A2C, 0x6C4A38, 0x826049]


# ---------- текстуры ----------

def noise(seed, n, cx, cy, wrap=True):
    """Плавный шум −1…1, стыкуется сам с собой: cx × cy узлов."""
    r = np.random.default_rng(seed)
    g = r.uniform(-1, 1, (cy, cx))
    y, x = np.mgrid[0:n, 0:n]
    u, v = x / n * cx, y / n * cy
    i, j = u.astype(int), v.astype(int)
    fu, fv = u - i, v - j
    fu, fv = fu * fu * (3 - 2 * fu), fv * fv * (3 - 2 * fv)
    p = lambda a, b: g[b % cy, a % cx]
    return (p(i, j) * (1 - fu) + p(i + 1, j) * fu) * (1 - fv) + (p(i, j + 1) * (1 - fu) + p(i + 1, j + 1) * fu) * fv


def shade(pal, k):
    """k (0…len−1, дробное) → ступень палитры."""
    pal = np.array([[(c >> 16) & 255, (c >> 8) & 255, c & 255] for c in pal], float)
    return pal[np.clip(np.rint(k), 0, len(pal) - 1).astype(int)]


def save(rgb, name, a=None):
    h, w = rgb.shape[:2]
    alpha = np.full((h, w), 255.0) if a is None else a
    out = np.dstack([rgb, alpha])
    p = A.RES / "textures" / f"{name}.png"
    p.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(np.clip(np.rint(out), 0, 255).astype("uint8"), "RGBA").save(p)


def furniture_textures():
    n = 32
    y, x = np.mgrid[0:n, 0:n]
    # тёмный орех: волокно тянется вдоль v, плывёт, с редким сучком; без досочных швов — модели и так из частей
    flow = noise(1, n, 2, 2) * 4.2 + noise(2, n, 4, 2) * 1.8
    grain = np.sin((x + flow) * 2 * math.pi / 10.667) * 0.42 + noise(3, n, 16, 4) * 0.62
    save(shade(WOOD, 2.5 + grain), "block/decor_wood")
    # бархат: серый, цвет даёт краситель; мягкие заломы и ворс, ни строчек, ни клетки
    k = 0.80 + 0.07 * noise(4, n, 3, 3) + 0.05 * noise(5, n, 7, 6) + 0.035 * np.random.default_rng(6).uniform(-1, 1, (n, n))
    save(np.repeat((np.clip(np.round(k * 14) / 14, 0, 1) * 255)[..., None], 3, 2), "block/decor_velvet")
    # тёмный бархат подушки витрины
    save(shade([0x1C1030, 0x261640, 0x321E52, 0x402866, 0x50347C], 2 + noise(7, n, 4, 4) * 1.2 + np.random.default_rng(8).uniform(-0.4, 0.4, (n, n))), "block/decor_velvet_dark")
    # воск: сверху теплее и светлее, книзу холоднее
    k = 3.6 - 2.2 * y / n + noise(9, n, 5, 3) * 0.5
    save(shade([0xBFA98C, 0xD2BF9F, 0xE4D5B6, 0xF1E6CB, 0xFBF4DF, 0xFFFBEE], k), "block/decor_wax")
    # тёмная воронёная сталь трубы телескопа
    save(shade([0x141A30, 0x1C2440, 0x263052, 0x324066, 0x43547E], 2 + noise(10, n, 6, 2) * 0.9 + 0.5 * np.sin(x * 2 * math.pi / 32)), "block/decor_tube")
    # линза: глубокий синий с косым отсветом и парой звёзд
    d = np.hypot(x - 15.5, y - 15.5)
    k = 1.2 + 2.6 * np.clip(1 - np.hypot(x - 10, y - 10) / 14, 0, 1) - 0.8 * (d > 13)
    c = shade([0x0A1238, 0x14246A, 0x2448A0, 0x4A86D8, 0x9ED0FF], k)
    for px, py in ((21, 19), (18, 24), (24, 13)):
        c[py, px] = (235, 245, 255)
    save(c, "block/decor_lens")
    # шар земли внутри сферы: моря и суша
    land = noise(11, n, 4, 3) + 0.5 * noise(12, n, 8, 6)
    c = np.where((land > 0.12)[..., None], shade([0x2E5A2E, 0x427A3A, 0x5E9A48, 0x86B45A], 1.4 + land * 1.6), shade([0x15305E, 0x1E4680, 0x2C62A4, 0x4486C4], 1.6 + land * 1.5))
    save(c, "block/decor_earth")
    A.crystal(12401, [0x1E6E9A, 0x3AA2CE, 0x72D0F0, 0xA8EAFC, 0xDCFAFF, 0xFFFFFF], "block/chandelier_crystal")
    A.crystal(12402, [0x2C3A50, 0x3C4E68, 0x506684, 0x68809E, 0x869CB6, 0xA8BACE], "block/chandelier_crystal_dim")
    for name, pal in (("armillary_sun", [0xD07A18, 0xF0A02C, 0xFFC850, 0xFFE68C, 0xFFF8D8]), ("armillary_moon", [0x7E8CB0, 0x9CAACC, 0xBCC8E4, 0xDCE6F8, 0xFFFFFF])):
        save(shade(pal, 2.6 + noise(13 + len(name), n, 5, 5) * 1.3), f"block/{name}")
    # лента зодиака: тёмно-синяя эмаль, на ней звёзды разной величины (не знаки и не сетка)
    c = shade([0x14183E, 0x1C2252, 0x262E68, 0x323C80], 1.5 + noise(17, n, 5, 5))
    r = np.random.default_rng(18)
    for _ in range(26):
        px, py = r.integers(0, n, 2)
        c[py, px] = [(255, 240, 190), (190, 215, 255), (255, 255, 255)][r.integers(0, 3)]
    save(c, "block/armillary_band")


MARBLE = [0x8E96B4, 0xA6AEC8, 0xBCC4DA, 0xD0D7E8, 0xE2E8F4, 0xF4F7FF]
SILVER = [0x6A7390, 0x8A94B2, 0xAEB8D4, 0xD2DAF0, 0xFFFFFF]


def marble_field(seed):
    """Светлый камень с серебристо-синими прожилками, стыкуется; 0…5 по палитре."""
    n = 16
    y, x = np.mgrid[0:n, 0:n]
    warp = noise(seed, n, 2, 2) * 2.6 + noise(seed + 1, n, 4, 4) * 1.1
    vein = np.abs(np.sin((x + 2 * y + warp * 2.2) * math.pi / 16 + 0.7))
    k = 3.7 + 0.55 * noise(seed + 2, n, 4, 4) + 0.25 * np.random.default_rng(seed).uniform(-1, 1, (n, n))
    return k - 2.1 * np.exp(-(vein / 0.16) ** 2) * (0.55 + 0.45 * noise(seed + 3, n, 3, 3))


def marble_textures():
    n = 16
    y, x = np.mgrid[0:n, 0:n]
    save(shade(MARBLE, marble_field(31)), "block/moon_marble")
    # кирпичи: крупная кладка вразбежку, мягкий шов
    k = marble_field(41)
    row = y // 8
    bx = (x + 8 * (row % 2)) % 16
    seam = (y % 8 == 7) | (bx == 15)
    light = (y % 8 == 0) | (bx == 0)
    tone = np.random.default_rng(42).uniform(-0.45, 0.45, (2, 1))
    k = k + tone[row, 0]
    k = np.where(seam, 0.6, np.where(light, k + 0.7, k))
    save(shade(MARBLE, k), "block/moon_marble_bricks")
    # колонна: каннелюры — мягкие валики света, капители сверху и снизу не нужны (соединяются в ряд)
    k = 3.2 + 1.5 * np.cos((x + 0.5) * 2 * math.pi / 5.3333) + 0.4 * noise(51, n, 4, 2)
    save(shade(MARBLE, k), "block/moon_marble_pillar")
    d = np.hypot(x - 7.5, y - 7.5)
    k = marble_field(52) + np.where(np.abs(d - 6.4) < 0.6, -1.6, 0) + np.where(np.abs(d - 5.3) < 0.5, 0.8, 0)
    save(shade(MARBLE, k), "block/moon_marble_pillar_top")
    # резной: толстый месяц, вырезанный вглубь, наклонён; рядом три звезды россыпью
    k = marble_field(61) * 0.6 + 1.5
    ux, uy = x - 7.3, y - 8.0
    moon = (np.hypot(ux, uy) < 5.7) & (np.hypot(ux - 3.1, uy + 2.3) > 4.6)
    down = np.roll(np.roll(moon, -1, 0), -1, 1)
    up = np.roll(np.roll(moon, 1, 0), 1, 1)
    c = shade(MARBLE, k)
    c[moon] = shade([0x6E7AA6, 0x7E8AB6, 0x929EC6, 0xA6B2D6], 1.3 + 0.16 * (ux + uy) + 0.7 * noise(62, n, 5, 5))[moon]
    c[moon & ~up] = (86, 96, 138)                                                 # верхняя кромка выреза в тени
    c[~moon & up & ~down] = (255, 255, 255)                                       # нижняя ловит свет
    for px, py in ((11, 5), (13, 9), (9, 2)):
        c[py, px] = (110, 122, 166)
        c[py + 1, px + (px < 15)] = (255, 255, 255)
    save(c, "block/chiseled_moon_marble")


BOOKS = [0x7A2A2E, 0x2E4A86, 0x2F6A4A, 0x8A5A22, 0x5A3278, 0x226A78, 0xA8842E, 0x6A2450, 0x3A3A50]


def shelf_textures():
    """Шкафы: две полки книг вразнобой — разной высоты и толщины, одна завалилась, между ними вещица мага."""
    for name, planks, seed, things in (("silverwood", "silverwood_planks", 71, ("orb", "stack")), ("honeywood", "honeywood_planks", 72, ("stack", "jar")),
                                       ("veilwood", "veilwood_planks", 73, ("sprout", "orb"))):
        base = np.asarray(Image.open(A.RES / "textures" / "block" / f"{planks}.png").convert("RGB").crop((0, 0, 16, 16)), float)
        c = base.copy()
        r = np.random.default_rng(seed)
        for shelf, (y0, y1) in enumerate(((1, 7), (9, 15))):
            c[y0:y1, 1:15] = base[y0:y1, 1:15] * 0.24
            at, spot = 1, int(r.integers(3, 9))
            while at < 15:
                if spot is not None and at >= spot:
                    thing(c, at, y1, things[shelf])
                    at, spot = at + 5, None
                    continue
                w = min(int(r.choice([1, 2, 2, 3])), 15 - at)
                h = int(r.choice([4, 5, 5, 6]))
                col = BOOKS[int(r.integers(0, len(BOOKS)))]
                rgb = np.array([(col >> 16) & 255, (col >> 8) & 255, col & 255], float) * r.uniform(0.9, 1.2)
                for i in range(w):
                    c[y1 - h:y1, at + i] = rgb * (1.22 if i == 0 and w > 1 else 0.8 if i == w - 1 and w > 1 else 1.0)
                if w >= 2:
                    c[y1 - h + 1, at:at + w] = np.array([222, 184, 96]) * (1 if r.random() < 0.6 else 0.8)
                at += w
        save(c, f"block/{name}_bookshelf")


def thing(c, x, y1, kind):
    """Вещица на полке, 4×5 пикселей: хрустальный шар на подставке, банка, росток в горшке, стопка лежачих книг."""
    rows = {"orb": (" vv ", "vwbb", "vbbB", " bB ", " gg "), "jar": (" gg ", "aAao", "aAao", "aaoo", " oo "), "sprout": ("l  l", " ll ", " Ll ", "tttT", " tT "),
            "stack": ("    ", " rrr", "iiiR", "eeee", "nnnN")}[kind]
    pal = {"v": (150, 190, 255), "w": (240, 248, 255), "b": (84, 124, 216), "B": (52, 78, 160), "g": (206, 160, 74), "a": (236, 160, 52), "A": (255, 220, 128),
           "o": (182, 104, 28), "l": (120, 190, 96), "L": (74, 138, 66), "t": (176, 98, 66), "T": (128, 66, 46), "r": (150, 52, 56), "R": (150, 150, 200),
           "i": (62, 92, 160), "e": (228, 214, 178), "n": (52, 120, 86), "N": (36, 88, 62)}
    for j, row in enumerate(rows):
        for i, ch in enumerate(row):
            if ch != " " and x + i < 15:
                c[y1 - 5 + j, x + i] = pal[ch]


def rug_textures():
    """Ковёр: ворс красится, золотая кайма и звёзды — отдельным слоем. 16 кусков каймы по соседям (бит 1 — север, 2 — восток,
    4 — юг, 8 — запад) и четыре россыпи звёзд для середины."""
    n = 32
    y, x = np.mgrid[0:n, 0:n]
    k = 0.76 + 0.06 * noise(81, n, 4, 4) + 0.05 * np.random.default_rng(82).uniform(-1, 1, (n, n)) + 0.03 * ((x + y) % 2)
    gold = [0x8E6420, 0xB8862E, 0xDCAE4A, 0xF6D67E]
    for mask in range(16):
        rgb, a = np.zeros((n, n, 3)), np.zeros((n, n))
        big = 60
        x0, x1 = (-big if mask & 8 else 0), (n + big if mask & 2 else n)
        y0, y1 = (-big if mask & 1 else 0), (n + big if mask & 4 else n)
        hx, hy, rad = (x1 - x0) / 2, (y1 - y0) / 2, 9.0
        qx, qy = np.abs(x + 0.5 - (x0 + x1) / 2) - hx + rad, np.abs(y + 0.5 - (y0 + y1) / 2) - hy + rad
        e = rad - np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) - np.minimum(np.maximum(qx, qy), 0)   # глубина от края
        cut = e < 0.0                                                             # скруглённый угол — нет ворса
        band = (e >= 0) & (e < 2.2)
        inner = (e >= 4.2) & (e < 5.2)
        wave = np.sin((x + y) * 2 * math.pi / 8)
        g = shade(gold, 1.6 + 1.2 * wave)
        rgb[band] = g[band]
        rgb[inner] = shade(gold, np.full((n, n), 1.0))[inner]
        a[band | inner] = 255
        # звёзды — только внутри каймы
        r = np.random.default_rng(90 + mask)
        stars = [(int(r.integers(4, 28)), int(r.integers(4, 28))) for _ in range(5)]
        done = []
        for i, (sx, sy) in enumerate(stars):
            if e[sy, sx] < 7.5 or any(abs(sx - u) + abs(sy - v) < 9 for u, v in done):
                continue
            done.append((sx, sy))
            rgb[sy, sx], a[sy, sx] = (255, 240, 190), 255
            if i % 2 == 0:                                                        # звезда покрупнее — ромбик 2×2 с хвостиком
                for u, v, c in ((1, 0, 3), (0, 1, 3), (1, 1, 2)):
                    if 0 <= sx + u < n and 0 <= sy + v < n:
                        rgb[sy + v, sx + u], a[sy + v, sx + u] = shade(gold, np.full((1, 1), float(c)))[0, 0], 255
        save(rgb, f"block/starry_rug_gold_{mask}", a)
        save(np.full((n, n, 3), 255.0) * k[..., None] , f"block/starry_rug_{mask}", np.where(cut, 0, 255.0))
    (A.RES / "textures" / "block" / "starry_rug.png").unlink(missing_ok=True)
    save(shade(gold, 1.0 + 0.8 * np.sin(np.mgrid[0:n, 0:n][1] * 2 * math.pi / 8)), "block/starry_rug_rim")


def scope_texture():
    """Рамка телескопа: круглое окошко, латунное кольцо, тень трубы. 128×128, растягивается пикселями."""
    n = 128
    y, x = np.mgrid[0:n, 0:n]
    dx, dy = x - 63.5, y - 63.5
    r = np.hypot(dx, dy)
    lit = (-dx - dy) / np.maximum(r, 1) / 1.414                                    # свет сверху слева
    rgb = np.zeros((n, n, 3))
    a = np.where(r < 52, 0.0, 255.0)
    soft = (r >= 46) & (r < 52)                                                    # окошко темнеет к краю тремя ступенями
    a[soft] = 60 + 60 * np.floor((r[soft] - 46) / 2)
    brass = [0x5E4116, 0x8E6420, 0xB8862E, 0xDCAE4A, 0xF6D67E]
    ring = (r >= 52) & (r < 60)
    prof = np.where(r < 54, -lit, np.where(r < 58, 0.35 * lit + 0.35, lit))        # валик: внутренний скат в тени, внешний на свету
    rgb[ring] = shade(brass, 2 + 1.9 * prof)[ring]
    rim = (r >= 60) & (r < 61.5)
    rgb[rim] = (30, 20, 12)
    save(rgb, "gui/scope", a)


# ---------- модели мебели ----------

PARTS = {}  # части подвижной мебели: из них item_models собирает предметы

def rod(m, axis, a0, a1, u, v, r, tex, n=8, tint=None, ends=True, phase=0.0):
    """Валик вдоль оси x или z: n плит вокруг неё. u, v — центр: (y, z) для x, (x, y) для z."""
    hw = r * math.tan(math.pi / n) + 0.02
    for k in range(n):
        ang, odd = phase + 360 * k / n, 0.012 * (k % 2)
        faces = {"south", "east", "west"} if axis == "x" else {"up", "north", "south"}
        if not ends:
            faces -= {"east", "west"} if axis == "x" else {"north", "south"}
        if axis == "x":
            m.box((a0 - odd, u - hw, v), (a1 + odd, u + hw, v + r), tex, faces=sorted(faces), tint=tint, rot=("x", ang, (a0, u, v)))
        else:
            m.box((u - hw, v, a0 - odd), (u + hw, v + r, a1 + odd), tex, faces=sorted(faces), tint=tint, rot=("z", ang, (u, v, a0)))


def arc(m, cx, cy, r0, r1, z0, z1, a0, a1, n, tex, tint=None):
    """Дуга в плоскости xy: n звеньев от угла a0 до a1 (0 — восток, 90 — вверх)."""
    step = (a1 - a0) / n
    hw = r1 * math.tan(math.radians(abs(step) / 2)) + 0.03
    for k in range(n):
        odd = 0.012 * (k % 2)
        m.box((cx + r0, cy - hw, z0 - odd), (cx + r1, cy + hw, z1 + odd), tex, tint=tint, rot=("z", a0 + step * (k + 0.5), (cx, cy, z0)))


def plaque(m, cx, cy, r, z0, z1, tex, tint=None):
    """Круглая подушка в плоскости xy: четыре пары плит через центр."""
    start = len(m.elements)
    A.disc16(m, (cx, cy), r, z0, z1, tex, axis="z")
    if tint is not None:
        for e in m.elements[start:]:
            for f in e["faces"].values():
                f["tintindex"] = tint


def ball(m, x, y, z, r, tex, n=10, glow=False):
    """Шарик: пять поясов, крупный — девять, чтобы не читался бочонком."""
    start = len(m.elements)
    k = 9 if r >= 0.95 else 5
    edge = [-math.cos(math.pi * i / k) for i in range(k + 1)]                       # границы поясов по высоте
    prof = [(a, b, math.sqrt(max(0.0, 1 - ((a + b) / 2) ** 2))) for a, b in zip(edge, edge[1:])]
    A.lathe(m, [(y + r * a, y + r * b, r * w, 0.0, tex, None, tex if b > 0.99 else None, tex if a < -0.99 else None) for a, b, w in prof], n=n, c=(x, z))
    if glow:
        for e in m.elements[start:]:
            e["shade"] = False
            e["neoforge_data"] = dict(A.GLOW)


def wood_model(**extra):
    return A.Model({"particle": "arcanum:block/decor_wood", "wood": "arcanum:block/decor_wood", "brass": BRASS, "velvet": "arcanum:block/decor_velvet", **extra})


def foot(m, x, z, y1=2.2):
    A.lathe(m, [(0.0, 0.5, 0.75, 0.0, "brass", None, None, "brass"), (0.5, 1.3, 1.15, 0.0, "wood", None, None, None), (1.3, y1, 0.85, 0.0, "wood", None, None, None)], n=10, c=(x, z))


def armchair():
    m = wood_model()
    for x in (2.9, 13.1):
        for z in (3.0, 13.2):
            foot(m, x, z)
    # рама и подушка: углы скруглены уступами, перед подушки — валик
    m.box((1.7, 2.1, 2.4), (14.3, 4.4, 14.2), "wood")
    m.box((2.5, 2.3, 1.8), (13.5, 4.2, 2.4), "wood", faces=("north", "east", "west", "up", "down"))
    m.box((3.2, 4.4, 2.6), (12.8, 7.3, 12.2), "velvet", tint=0)
    m.box((3.7, 7.3, 3.0), (12.3, 7.95, 12.0), "velvet", faces=("north", "east", "west", "up"), tint=0)
    rod(m, "x", 3.25, 12.75, 5.85, 2.75, 1.42, "velvet", n=10, tint=0)
    # подлокотники: мягкая стенка, валик сверху, латунная розетка на торце
    for s in (-1, 1):
        cx = 8 + s * 5.75
        lo, hi = sorted((8 + s * 4.75, 8 + s * 6.45))
        m.box((lo, 4.4, 2.9), (hi, 10.6, 13.0), "velvet", tint=0)
        rod(m, "z", 2.3, 13.0, cx, 10.9, 1.35, "velvet", n=10, tint=0)
        ball(m, cx, 10.9, 2.35, 0.8, "brass")
    # спинка: подушка с круглым верхом в ореховой дуге
    m.box((3.0, 7.0, 12.0), (13.0, 15.6, 14.0), "velvet", tint=0)
    plaque(m, 8, 15.6, 5.0, 12.02, 13.98, "velvet", tint=0)
    m.box((3.8, 8.3, 11.5), (12.2, 15.4, 12.05), "velvet", faces=("north", "east", "west", "up", "down"), tint=0)
    plaque(m, 8, 15.5, 4.15, 11.52, 12.2, "velvet", tint=0)
    arc(m, 8, 15.6, 4.85, 6.0, 11.7, 14.6, 0, 180, 12, "wood")
    for s in (-1, 1):
        lo, hi = sorted((8 + s * 4.85, 8 + s * 6.0))
        m.box((lo, 4.4, 11.72), (hi, 15.7, 14.58), "wood")
    m.box((3.1, 4.4, 14.0), (12.9, 15.6, 14.5), "wood", faces=("south",))
    plaque(m, 8, 15.6, 4.9, 13.9, 14.45, "wood")
    # латунный месяц в изголовье: дуга толще посередине
    for k in range(9):
        a = 100 + k * 22.5
        w = 0.28 + 0.62 * math.sin(math.pi * (k + 0.5) / 9)
        m.box((8.4 + 1.55 - w / 2, 16.4 - 0.36, 11.2), (8.4 + 1.55 + w / 2, 16.4 + 0.36, 11.6), "brass", rot=("z", a, (8.4, 16.4, 11.2)))
    ball(m, 8, 21.9, 13.15, 0.75, "brass")
    m.write("mage_armchair")


def bench():
    """Четыре вида: одиночная, левый и правый край, середина. Слева и справа — для сидящего (лицо на север: лево — запад, −x)."""
    for left in (False, True):
        for right in (False, True):
            m = wood_model()
            x0, x1 = (0.0 if left else 1.2), (16.0 if right else 14.8)
            ends = [(-1, not left), (1, not right)]
            m.box((x0, 2.2, 3.0), (x1, 4.6, 14.2), "wood")
            rod(m, "x", x0, x1, 3.4, 3.1, 1.15, "wood", n=8)
            m.box((x0, 4.6, 3.2), (x1, 7.4, 12.6), "velvet", tint=0)
            m.box((x0, 7.4, 3.8), (x1, 7.95, 12.6), "velvet", faces=("north", "east", "west", "up"), tint=0)
            rod(m, "x", x0, x1, 6.05, 3.3, 1.35, "velvet", n=10, tint=0)
            # спинка: мягкий вал и ореховая тяга над ним
            m.box((x0, 7.4, 12.5), (x1, 13.6, 14.0), "velvet", tint=0)
            rod(m, "x", x0, x1, 13.4, 13.1, 1.15, "velvet", n=10, tint=0)
            m.box((x0, 4.6, 14.0), (x1, 13.6, 14.4), "wood", faces=("south", "east", "west", "up"))
            rod(m, "x", x0, x1, 15.1, 13.4, 0.62, "wood", n=8)
            for s, end in ends:
                x = 1.5 if s < 0 else 14.5
                if end:
                    for z in (4.2, 13.2):
                        foot(m, x + (0.7 if s < 0 else -0.7), z)
                    lo, hi = (0.7, 2.3) if s < 0 else (13.7, 15.3)
                    m.box((lo, 2.4, 3.6), (hi, 9.6, 13.6), "wood")
                    rod(m, "z", 2.6, 13.8, x, 9.9, 1.2, "wood", n=10)
                    ball(m, x, 9.9, 2.65, 0.75, "brass")
                    A.lathe(m, [(9.6, 14.2, 0.8, 0.0, "wood", None, None, None), (14.2, 14.9, 1.1, 0.0, "brass", None, "brass", "brass")], n=10, c=(x, 13.4))
                    ball(m, x, 15.75, 13.4, 0.95, "brass")
                else:                                                             # стык: тонкая ножка под швом
                    if s > 0:
                        foot(m, 16.0, 8.6)
            m.write("mage_bench" + ("_l" if left else "") + ("_r" if right else ""))


def display_case():
    m = wood_model(dark="arcanum:block/decor_velvet_dark", glass="arcanum:block/essence_jar_glass", gleam="arcanum:block/essence_jar_gleam")
    m.data["render_type"] = "minecraft:translucent"
    W, B = "wood", "brass"
    A.lathe(m, [(0.0, 0.9, 6.3, 0.0, W, None, None, W), (0.9, 1.8, 5.6, 0.0, W, None, None, None), (1.8, 2.5, 5.9, 0.0, B, None, None, None), (2.5, 3.3, 6.2, 5.2, W, W, W, None)], n=20)
    A.lathe(m, [(3.3, 3.8, 5.75, 5.2, B, B, B, None)], n=20)
    A.disc(m, 2.5, 3.0, 5.2, "dark")
    A.lathe(m, [(3.0, 3.7, 3.2, 0.0, "dark", None, "dark", None), (3.7, 4.1, 2.6, 0.0, "dark", None, "dark", None)], n=16)
    A.glass_lathe(m, [(3.8, 10.4, 5.45), (10.4, 11.5, 5.2), (11.5, 12.4, 4.7), (12.4, 13.1, 3.95), (13.1, 13.6, 3.1), (13.6, 14.0, 2.2)], "glass", gleam="gleam", n=20)
    A.lathe(m, [(13.8, 14.2, 2.75, 0.0, B, None, B, B), (14.2, 14.7, 1.2, 0.0, B, None, None, None)], n=14)
    ball(m, 8, 15.4, 8, 0.85, B)
    m.write("display_case")


def wall_shelf():
    m = wood_model()
    m.box((0.6, 5.0, 10.2), (15.4, 6.2, 16.0), "wood")
    rod(m, "x", 0.6, 15.4, 5.6, 10.2, 0.62, "wood", n=8)
    m.box((1.2, 6.2, 15.3), (14.8, 7.0, 16.0), "wood", faces=("north", "east", "west", "up"))
    # латунные завитки под доской
    for x in (3.2, 12.8):
        for k in range(8):                                                        # четверть круга от стены к краю доски, внутри колечко
            hw = 4.6 * math.tan(math.radians(90 / 16)) + 0.03
            m.box((x - 0.42 - 0.01 * (k % 2), 5.0 - 4.6, 15.7 - hw), (x + 0.42 + 0.01 * (k % 2), 5.0 - 3.85, 15.7 + hw), "brass", rot=("x", 90 * (k + 0.5) / 8, (x, 5.0, 15.7)))
        A.hoop(m, x, 3.35, 14.05, 0.95, 0.42, "brass", n=10)
        ball(m, x, 0.8, 15.3, 0.62, "brass", n=8)
        m.box((x - 0.7, 0.4, 15.7), (x + 0.7, 5.0, 16.0), "brass")
    m.write("wall_shelf")


def candle():
    m = A.Model({"particle": "arcanum:block/decor_wax", "wax": "arcanum:block/decor_wax", "wick": "arcanum:block/decor_wood"})
    X = "wax"
    A.lathe(m, [(-0.7, -0.3, 0.45, 0.0, X, None, None, X), (-0.3, 0.3, 0.95, 0.0, X, None, None, None), (0.3, 5.2, 1.25, 0.0, X, None, None, None),
                (5.2, 5.6, 1.1, 0.72, X, X, X, None)], n=12)
    A.disc(m, 5.2, 5.38, 0.8, X)
    for a, y0, w in ((20, 2.9, 0.26), (130, 3.9, 0.3), (215, 1.9, 0.24), (300, 4.2, 0.26)):   # потёки разной длины
        A.radial(m, a, (8 + 1.15, y0, 8 - w), (8 + 1.48, 5.3, 8 + w), X)
        A.radial(m, a, (8 + 1.12, y0 - 0.42, 8 - w - 0.08), (8 + 1.6, y0 + 0.12, 8 + w + 0.08), X)
    m.box((7.86, 5.3, 7.86), (8.14, 6.5, 8.14), "wick", rot=("y", 45, (8, 5, 8)))
    PARTS["candle"] = m
    m.write("floating_candle")


def chandelier():
    m = wood_model()
    B = "brass"
    A.lathe(m, [(14.3, 14.9, 1.5, 0.0, B, None, None, B), (14.9, 16.0, 2.3, 0.0, B, None, B, B)], n=14)
    for k, y in enumerate((13.7, 12.9, 12.1)):                                    # цепь: звенья поперёк друг друга
        A.hoop(m, 8, y, 8, 0.55, 0.26, B, n=8, axis="x" if k % 2 else "z")
    # колокол: чаша светильника
    A.lathe(m, [(8.1, 8.7, 3.4, 2.4, B, B, B, B), (8.7, 9.3, 3.05, 0.0, "wood", None, "wood", None), (9.3, 9.9, 2.6, 0.0, "wood", None, "wood", None),
                (9.9, 10.5, 1.95, 0.0, "wood", None, "wood", None), (10.5, 11.2, 1.3, 0.0, B, None, B, None), (11.2, 11.7, 0.7, 0.0, B, None, B, None)], n=16)
    A.disc(m, 8.4, 8.9, 2.5, "wood", faces=("down",))
    PARTS["chandelier"] = m
    m.write("ether_chandelier")
    for lit in (True, False):
        m = A.Model({"particle": BRASS, "brass": BRASS, "gem": "arcanum:block/chandelier_crystal" + ("" if lit else "_dim")})
        def gem(cx, cz, y, tiers, rot):
            for h, y0, y1 in tiers:
                lo, hi = (cx - h, y + y0, cz - h), (cx + h, y + y1, cz + h)
                if lit:
                    A.glow_box(m, lo, hi, "gem", rot=("y", rot, (cx, y, cz)), full_uv=True)
                else:
                    m.box(lo, hi, "gem", rot=("y", rot, (cx, y, cz)), uv={f: [0, 0, 16, 16] for f in SIDES})
        # средний кристалл — остриём вниз
        gem(8, 8, 5.2, ((0.35, -2.4, -1.7), (0.8, -1.7, -0.7), (1.25, -0.7, 1.1), (0.85, 1.1, 1.9), (0.4, 1.9, 2.5)), 45)
        A.lathe(m, [(7.0, 7.7, 5.9, 5.35, B, B, B, B)], n=24)
        for k in range(6):                                                        # подвески разной длины
            a = math.radians(60 * k)
            cx, cz, long = 8 + 5.6 * math.cos(a), 8 + 5.6 * math.sin(a), 0.5 * (k % 2)
            A.lathe(m, [(6.5, 7.05, 0.5, 0.0, B, None, None, B)], n=8, c=(cx, cz))
            gem(cx, cz, 5.0 - long, ((0.22, -1.9, -1.3), (0.5, -1.3, -0.3), (0.72, -0.3, 0.7), (0.42, 0.7, 1.45 + long)), 45 - 60 * k)
        if lit:
            PARTS["ring"] = m
        m.write("ether_chandelier_ring" + ("" if lit else "_dim"))


def armillary():
    m = wood_model(earth="arcanum:block/decor_earth", band="arcanum:block/armillary_band")
    W, B = "wood", "brass"
    A.lathe(m, [(0.0, 0.7, 4.4, 0.0, W, None, None, W), (0.7, 1.3, 3.7, 0.0, B, None, None, None), (1.3, 2.0, 2.6, 0.0, W, None, None, None), (2.0, 2.8, 1.3, 0.0, W, None, None, None),
                (2.8, 3.3, 1.0, 0.0, B, None, None, None)], n=18)
    arc(m, 8, 9.6, 6.05, 6.75, 7.55, 8.45, 200, 340, 12, B)                       # рогатка, что держит кольца
    for s in (-1, 1):
        a = math.radians(270 + s * 70)
        ball(m, 8 + 6.4 * math.cos(a), 9.6 + 6.4 * math.sin(a), 8, 0.7, B)
    ball(m, 8, 9.6, 8, 1.75, "earth", n=14)
    A.lathe(m, [(6.6, 7.95, 0.2, 0.0, B, None, None, None), (11.25, 12.4, 0.2, 0.0, B, None, B, None)], n=6)
    PARTS["armillary"] = m
    m.write("armillary_sphere")
    for name, ro, ri, h, tex in (("equator", 5.35, 4.95, 0.34, B), ("meridian", 5.85, 5.45, 0.34, B), ("ecliptic", 4.5, 4.2, 0.5, "band")):
        m = A.Model({"particle": BRASS, "brass": BRASS, "band": "arcanum:block/armillary_band"})
        A.lathe(m, [(8 - h, 8 + h, ro, ri, tex, tex, B, B)], n=28)
        PARTS[name] = m
        m.write("armillary_" + name)
    for name, r in (("sun", 1.0), ("moon", 0.78)):
        m = A.Model({"particle": f"arcanum:block/armillary_{name}", "orb": f"arcanum:block/armillary_{name}"})
        ball(m, 8, 8, 8, r, "orb", n=12, glow=True)
        PARTS[name] = m
        m.write("armillary_" + name)


def telescope():
    m = wood_model()
    W, B = "wood", "brass"
    A.lathe(m, [(9.0, 9.8, 1.6, 0.0, B, None, None, B), (9.8, 10.8, 1.1, 0.0, W, None, None, None), (10.8, 11.3, 1.5, 0.0, B, None, B, B)], n=14)
    ball(m, 8, 12.0, 8, 1.15, B, n=12)
    for a in (90, 210, 330):                                                      # тренога: точёная нога наклонена от оси
        for r, y0, y1, tex in ((0.62, -10.4, 0.2, W), (0.85, -6.4, -5.7, B), (0.8, -11.0, -10.3, B)):
            for k in range(8):
                hw = r * math.tan(math.pi / 8) + 0.02
                m.box((8 + 1.0, 9.6 + y0, 8 - hw), (8 + 1.0 + r, 9.6 + y1 + 0.01 * (k % 2), 8 + hw), tex, faces=("east", "up", "down"),
                      rot=[("y", 45 * k, (9.0, 9.6, 8)), ("z", 26, (9.0, 9.6, 8)), ("y", a, (8, 9.6, 8))])
    A.lathe(m, [(3.9, 4.35, 0.75, 0.0, B, None, B, B)], n=10)                     # распорка: шайба и три прута
    for a in (90, 210, 330):
        A.radial(m, a, (8.4, 3.98, 7.82), (8 + 3.7, 4.27, 8.18), B)
    PARTS["telescope"] = m
    m.write("telescope")
    m = A.Model({"particle": BRASS, "brass": BRASS, "tube": "arcanum:block/decor_tube", "lens": "arcanum:block/decor_lens"})
    T = "tube"
    A.lathe(m, [(-1.6, -0.9, 1.25, 0.0, B, None, None, B), (-0.9, 0.4, 0.85, 0.0, T, None, None, None), (0.4, 1.0, 1.35, 0.0, B, None, None, None), (1.0, 5.6, 1.25, 0.0, T, None, None, None),
                (5.6, 6.3, 1.95, 0.0, B, None, None, None), (6.3, 11.2, 1.75, 0.0, T, None, None, None), (11.2, 11.9, 2.45, 0.0, B, None, None, None), (11.9, 16.2, 2.25, 0.0, T, None, None, None),
                (16.2, 17.1, 2.75, 2.2, B, B, B, None)], n=18)
    A.disc(m, 16.0, 16.5, 2.25, "lens")
    # искатель — тонкая трубка сверху (сторона −z смотрит в небо)
    A.lathe(m, [(3.2, 3.7, 0.62, 0.0, B, None, B, B), (3.7, 9.0, 0.48, 0.0, T, None, None, None), (9.0, 9.6, 0.68, 0.0, B, None, B, B)], n=10, c=(8, 5.4))
    for y0 in (4.4, 7.6):
        m.box((7.75, y0, 5.6), (8.25, y0 + 0.6, 7.2), B)
    PARTS["tube"] = m
    m.write("telescope_tube")


BAKED = ["mage_armchair", "mage_bench", "mage_bench_l", "mage_bench_r", "mage_bench_l_r", "display_case", "wall_shelf", "floating_candle", "ether_chandelier",
         "ether_chandelier_ring", "ether_chandelier_ring_dim", "armillary_sphere", "armillary_equator", "armillary_meridian", "armillary_ecliptic", "armillary_sun",
         "armillary_moon", "telescope", "telescope_tube", "floating_candles_item", "ether_chandelier_item", "armillary_sphere_item", "telescope_item"]


# ---------- предметы подвижной мебели: основа и части одной моделью ----------

def merge(m, part, shift=(0, 0, 0), rots=()):
    """Добавить детали модели part: сдвиг, потом повороты rots [(ось, угол, центр)] — после собственных поворотов деталей."""
    for e in part.elements:
        e = json.loads(json.dumps(e))
        for k in ("from", "to"):
            e[k] = [round(a + b, 3) for a, b in zip(e[k], shift)]
        own = e.get("rotation") or []
        own = own if isinstance(own, list) else [own]
        for r in own:
            r["origin"] = [a + b for a, b in zip(r["origin"], shift)]
        chain = own + [{"origin": list(o), "axis": a, "angle": g} for a, g, o in rots]
        if chain:
            e["rotation"] = chain
        m.elements.append(e)
    for k, v in part.data["textures"].items():
        m.data["textures"].setdefault(k, v)


def item_models():
    """Свечи с огоньками, люстра с кольцом, сфера с кругами и телескоп с трубой — как выглядят поставленные."""
    c = PARTS
    m = A.Model({"particle": "arcanum:block/decor_wax", "fire": "arcanum:block/armillary_sun"})
    for x, y, z in ((-3.6, 3.2, 1.0), (0.4, 6.4, -2.6), (3.4, 1.4, 1.8)):
        merge(m, c["candle"], (x, y, z))
        for h, y0, y1 in ((0.42, 6.3, 6.8), (0.68, 6.8, 7.7), (0.45, 7.7, 8.4), (0.2, 8.4, 9.1)):
            A.glow_box(m, (8 + x - h, y + y0, 8 + z - h), (8 + x + h, y + y1, 8 + z + h), "fire", rot=("y", 45, (8 + x, y, 8 + z)), full_uv=True)
    m.write("floating_candles_item")
    m = wood_model()
    merge(m, c["chandelier"])
    merge(m, c["ring"])
    m.write("ether_chandelier_item")
    m = wood_model()
    at = (0, 1.6, 0)
    mid = (8, 9.6, 8)
    merge(m, c["armillary"])
    merge(m, c["meridian"], at, [("z", 90, mid), ("y", 25, mid)])
    merge(m, c["equator"], at, [("y", 25, mid)])
    merge(m, c["ecliptic"], at, [("z", 23.5, mid), ("y", 60, mid)])
    merge(m, c["sun"], (3.4, 1.6 + 3.5, 0))
    merge(m, c["moon"], (-3.4, 1.6 - 3.5, 0))
    m.write("armillary_sphere_item")
    m = wood_model()
    merge(m, c["telescope"])
    merge(m, c["tube"], (0, 4.2, 0), [("x", 58, (8, 12.2, 8))])
    m.write("telescope_item")


# ---------- данные ----------

YROT = {"north": 0, "east": 90, "south": 180, "west": 270}
DYES = ("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black")
WOODS = ("silverwood", "honeywood", "veilwood")
FURNITURE = ("mage_armchair", "mage_bench", "starry_rug", "floating_candles", "ether_chandelier", "armillary_sphere", "telescope", "display_case", "wall_shelf")
MARBLES = ("moon_marble", "moon_marble_stairs", "moon_marble_slab", "moon_marble_bricks", "moon_marble_brick_stairs", "moon_marble_brick_slab", "moon_marble_brick_wall",
           "moon_marble_pillar", "chiseled_moon_marble")


def b(name):
    return f"arcanum:block/{name}"


def variant(model, y=0, x=0):
    v = {"model": b(model)}
    if x:
        v["x"] = x
    if y:
        v["y"] = y
    return v


def gui(scale, up=0.0, yaw=225, side=0.0):
    return {"rotation": [30, yaw, 0], "translation": [side, up, 0], "scale": [scale] * 3}


def states():
    st, mb, mi = G.ASSETS / "blockstates", G.ASSETS / "models" / "block", G.ASSETS / "models" / "item"
    G.write(st / "mage_armchair.json", {"variants": {f"facing={d}": variant("mage_armchair", y) for d, y in YROT.items()}})
    G.write(st / "mage_bench.json", {"variants": {f"facing={d},left={l},right={r}": variant("mage_bench" + ("_l" if l == "true" else "") + ("_r" if r == "true" else ""), y)
                                                  for d, y in YROT.items() for l in ("false", "true") for r in ("false", "true")}})
    for n in ("display_case", "armillary_sphere"):
        G.write(st / f"{n}.json", {"variants": {"": variant(n)}})
    G.write(st / "wall_shelf.json", {"variants": {f"facing={d}": variant("wall_shelf", y) for d, y in YROT.items()}})
    G.write(st / "telescope.json", {"variants": {"": variant("telescope")}})
    G.write(st / "ether_chandelier.json", {"variants": {"": variant("ether_chandelier")}})
    G.write(st / "floating_candles.json", {"variants": {"": variant("floating_candles")}})
    G.write(mb / "floating_candles.json", {"textures": {"particle": b("decor_wax")}})
    # ковёр: ворс красится, поверх него — золото; середина без каймы повёрнута по-разному, чтобы звёзды не повторялись
    rug = {}
    for mask in range(16):
        up = {"uv": [0, 0, 16, 16]}
        edge = {"north": ([16, 0, 0, 0.6], 1), "south": ([0, 15.4, 16, 16], 4), "west": ([0, 15.4, 16, 16], 8), "east": ([0, 15.4, 16, 16], 2)}
        base = {"up": {**up, "texture": "#pile", "tintindex": 0}, "down": {**up, "texture": "#pile", "tintindex": 0, "cullface": "down"}}
        # торец ковра кончается там, где угол уже скруглён: иначе у пола висит тёмная чёрточка
        ends = {"north": (8, 2), "south": (8, 2), "west": (1, 4), "east": (1, 4)}
        rims = []
        for d, (uv, bit) in edge.items():
            if not mask & bit:
                lo, hi = (3 if not mask & ends[d][0] else 0), (13 if not mask & ends[d][1] else 16)
                box = ([lo, 0, 0], [hi, 0.8, 16]) if d in ("north", "south") else ([0, 0, lo], [16, 0.8, hi])
                rims.append({"from": box[0], "to": box[1], "faces": {d: {"uv": [lo, 7, hi, 8], "texture": "#rim"}}})
        G.write(mb / f"starry_rug_{mask}.json", {"parent": "minecraft:block/thin_block", "render_type": "minecraft:cutout", "textures": {
            "particle": b(f"starry_rug_{mask}"), "pile": b(f"starry_rug_{mask}"), "gold": b(f"starry_rug_gold_{mask}"), "rim": b("starry_rug_rim")}, "elements": [
            {"from": [0, 0, 0], "to": [16, 0.8, 16], "faces": base},
            {"from": [0, 0, 0], "to": [16, 0.8, 16], "faces": {"up": {**up, "texture": "#gold"}}}, *rims]})
        key = ",".join(f"{d}={'true' if mask & bit else 'false'}" for d, bit in (("east", 2), ("north", 1), ("south", 4), ("west", 8)))
        rug[key] = variant(f"starry_rug_{mask}") if mask < 15 else [variant("starry_rug_15", y) for y in (0, 90, 180, 270)]
    G.write(st / "starry_rug.json", {"variants": rug})
    # шкафы
    for w in WOODS:
        n = f"{w}_bookshelf"
        G.write(mb / f"{n}.json", {"parent": "minecraft:block/cube_column", "textures": {"end": b(f"{w}_planks"), "side": b(n)}})
        G.write(st / f"{n}.json", {"variants": {"": variant(n)}})
        G.write(mi / f"{n}.json", {"parent": b(n)})
    marble(st, mb, mi)
    show = {"mage_armchair": ("mage_armchair", gui(0.57, -1.4, 210)), "mage_bench": ("mage_bench", gui(0.62, 0.2, 210)), "starry_rug": ("starry_rug_0", gui(0.68, 3.6)),
            "floating_candles": ("floating_candles_item", gui(1.12, 0.6, 195)), "ether_chandelier": ("ether_chandelier_item", gui(0.86, -0.7)),
            "armillary_sphere": ("armillary_sphere_item", gui(0.92, 0.3)), "telescope": ("telescope_item", gui(0.64, -1.4, 250, -0.6)), "display_case": ("display_case", gui(0.8, 0.0)),
            "wall_shelf": ("wall_shelf", gui(0.96, 1.2, 200, 0.6))}
    hand = {"thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.3] * 3}, "firstperson_righthand": {"rotation": [0, 135, 0], "translation": [0, 1, 0], "scale": [0.34] * 3},
            "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 1, 0], "scale": [0.34] * 3}, "ground": {"translation": [0, 2, 0], "scale": [0.3] * 3}, "fixed": {"scale": [0.5] * 3}}
    for n, (model, view) in show.items():
        own = {k: dict(v) for k, v in hand.items()}
        lift = {"floating_candles": 4.5, "ether_chandelier": 5.0, "armillary_sphere": 3.5}.get(n, 2.0)   # мелкое и висячее — выше, чтобы не пряталось за панелью
        for k in ("firstperson_righthand", "firstperson_lefthand"):
            own[k]["translation"] = [0, lift, 0]
        glow = {"gui_light": "front"} if n == "floating_candles" else {}          # боковой свет окна серит воск
        G.write(mi / f"{n}.json", {"parent": b(model), **glow, "display": {"gui": view, **own}})


def marble(st, mb, mi):
    def cube(n):
        G.write(mb / f"{n}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": b(n)}})
        G.write(st / f"{n}.json", {"variants": {"": variant(n)}})
        G.write(mi / f"{n}.json", {"parent": b(n)})

    for n in ("moon_marble", "moon_marble_bricks"):
        cube(n)
    # резной: знак по бокам, сверху и снизу — гладкий камень
    G.write(mb / "chiseled_moon_marble.json", {"parent": "minecraft:block/cube_column", "textures": {"end": b("moon_marble"), "side": b("chiseled_moon_marble")}})
    G.write(st / "chiseled_moon_marble.json", {"variants": {"": variant("chiseled_moon_marble")}})
    G.write(mi / "chiseled_moon_marble.json", {"parent": b("chiseled_moon_marble")})
    col = {"end": b("moon_marble_pillar_top"), "side": b("moon_marble_pillar")}
    G.write(mb / "moon_marble_pillar.json", {"parent": "minecraft:block/cube_column", "textures": col})
    G.write(mb / "moon_marble_pillar_horizontal.json", {"parent": "minecraft:block/cube_column_horizontal", "textures": col})
    G.write(st / "moon_marble_pillar.json", {"variants": {"axis=y": variant("moon_marble_pillar"), "axis=z": variant("moon_marble_pillar_horizontal", 0, 90),
                                                          "axis=x": variant("moon_marble_pillar_horizontal", 90, 90)}})
    G.write(mi / "moon_marble_pillar.json", {"parent": b("moon_marble_pillar")})
    for full, stem in (("moon_marble", "moon_marble"), ("moon_marble_bricks", "moon_marble_brick")):
        tex = {k: b(full) for k in ("bottom", "top", "side")}
        for suffix, parent in (("", "stairs"), ("_inner", "inner_stairs"), ("_outer", "outer_stairs")):
            G.write(mb / f"{stem}_stairs{suffix}.json", {"parent": f"minecraft:block/{parent}", "textures": tex})
        src = json.loads((st / "arcane_shingle_stairs.json").read_text(encoding="utf-8").replace("arcane_shingle_stairs", f"{stem}_stairs"))
        G.write(st / f"{stem}_stairs.json", src)
        G.write(mi / f"{stem}_stairs.json", {"parent": b(f"{stem}_stairs")})
        G.write(mb / f"{stem}_slab.json", {"parent": "minecraft:block/slab", "textures": tex})
        G.write(mb / f"{stem}_slab_top.json", {"parent": "minecraft:block/slab_top", "textures": tex})
        G.write(st / f"{stem}_slab.json", {"variants": {"type=bottom": variant(f"{stem}_slab"), "type=top": variant(f"{stem}_slab_top"), "type=double": variant(full)}})
        G.write(mi / f"{stem}_slab.json", {"parent": b(f"{stem}_slab")})
    w = "moon_marble_brick_wall"
    for part, parent in (("post", "template_wall_post"), ("side", "template_wall_side"), ("side_tall", "template_wall_side_tall"), ("inventory", "wall_inventory")):
        G.write(mb / f"{w}_{part}.json", {"parent": f"minecraft:block/{parent}", "textures": {"wall": b("moon_marble_bricks")}})
    mult = [{"when": {"up": "true"}, "apply": variant(f"{w}_post")}]
    for kind, part in (("low", "side"), ("tall", "side_tall")):
        for d, y in YROT.items():
            mult.append({"when": {d: kind}, "apply": {**variant(f"{w}_{part}", y), "uvlock": True}})
    G.write(st / f"{w}.json", {"multipart": mult})
    G.write(mi / f"{w}.json", {"parent": b(f"{w}_inventory")})


def shaped(name, count, pattern, cat="misc", **keys):
    G.write(G.DATA / G.NS / "recipe" / f"{name}.json", {"type": "minecraft:crafting_shaped", "category": cat, "key": {
        k: [{"item": x} for x in v] if isinstance(v, tuple) else {"tag": v[1:]} if v[0] == "#" else {"item": v} for k, v in keys.items()}, "pattern": pattern,
        "result": {"id": f"arcanum:{name}", "count": count}})


def cut(src, out, count=1):
    G.write(G.DATA / G.NS / "recipe" / f"{out}_from_{src}_stonecutting.json", {"type": "minecraft:stonecutting", "ingredient": {"item": f"arcanum:{src}"},
                                                                               "result": {"id": f"arcanum:{out}", "count": count}})


def painted(name, default):
    """Добыча крашеной мебели помнит цвет; у цвета по умолчанию пометки нет, чтобы предмет складывался с новым."""
    same = {"condition": "minecraft:block_state_property", "block": f"arcanum:{name}", "properties": {"color": default}}
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / f"{name}.json", {"type": "minecraft:block", "pools": [{
        "rolls": 1, "conditions": [{"condition": "minecraft:survives_explosion"}], "entries": [{"type": "minecraft:alternatives", "children": [
            {"type": "minecraft:item", "name": f"arcanum:{name}", "conditions": [same]},
            {"type": "minecraft:item", "name": f"arcanum:{name}", "functions": [{"function": "minecraft:copy_state", "block": f"arcanum:{name}", "properties": ["color"]}]}]}]}]})


def data():
    states()
    for n in (*FURNITURE, *(f"{w}_bookshelf" for w in WOODS), *MARBLES):
        G.self_drop(n)
    painted("mage_armchair", "purple")
    painted("mage_bench", "purple")
    painted("starry_rug", "blue")
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / "floating_candles.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{
        "type": "minecraft:item", "name": "arcanum:floating_candles", "functions": [
            *({"function": "minecraft:set_count", "count": i, "add": False, "conditions": [
                {"condition": "minecraft:block_state_property", "block": "arcanum:floating_candles", "properties": {"candles": str(i)}}]} for i in (2, 3, 4)),
            {"function": "minecraft:explosion_decay"}]}]}]})
    for n in ("moon_marble_slab", "moon_marble_brick_slab"):
        G.write(G.DATA / G.NS / "loot_table" / "blocks" / f"{n}.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [
            {"type": "minecraft:item", "name": f"arcanum:{n}", "functions": [
                {"function": "minecraft:set_count", "count": 2, "add": False, "conditions": [
                    {"condition": "minecraft:block_state_property", "block": f"arcanum:{n}", "properties": {"type": "double"}}]},
                {"function": "minecraft:explosion_decay"}]}]}]})
    planks, wool = "#minecraft:planks", "#minecraft:wool"
    shaped("mage_armchair", 1, ["PW ", "PWW", "P P"], P=planks, W=wool)
    shaped("mage_bench", 2, ["WWW", "PPP", "P P"], P=planks, W=wool)
    shaped("starry_rug", 8, ["GWG", "WWW", "GWG"], G="minecraft:gold_nugget", W=wool)
    shaped("floating_candles", 4, [" C ", "CSC", " C "], C="#minecraft:candles", S="#arcanum:shardite_shards")
    shaped("ether_chandelier", 1, [" H ", "GSG", "AAA"], H="minecraft:chain", G="minecraft:gold_ingot", S="#arcanum:shardite_shards", A="minecraft:amethyst_shard")
    shaped("armillary_sphere", 1, [" G ", "GKG", " P "], G="minecraft:gold_ingot", K="minecraft:clock", P=planks)
    shaped("telescope", 1, ["SC ", " G ", "T T"], S="minecraft:spyglass", C="minecraft:copper_ingot", G="minecraft:gold_ingot", T="minecraft:stick")
    shaped("display_case", 1, ["GGG", "GWG", "PPP"], G="minecraft:glass", W=wool, P=planks)
    shaped("wall_shelf", 2, ["SSS", "N N"], S="#minecraft:wooden_slabs", N="minecraft:gold_nugget")
    for w in WOODS:  # доски стоймя: рядами их уже занял ванильный шкаф, а он берёт любые доски
        shaped(f"{w}_bookshelf", 1, ["PBP", "PBP", "PBP"], "building", P=f"arcanum:{w}_planks", B="minecraft:book")
    shaped("moon_marble", 8, ["CCC", "CAC", "CCC"], "building", C=("minecraft:calcite", "minecraft:polished_diorite"), A="minecraft:amethyst_shard")
    shaped("moon_marble_bricks", 4, ["MM", "MM"], "building", M="arcanum:moon_marble")
    shaped("moon_marble_pillar", 2, ["M", "M"], "building", M="arcanum:moon_marble")
    shaped("chiseled_moon_marble", 1, ["M", "M"], "building", M="arcanum:moon_marble_brick_slab")
    for full, stem in (("moon_marble", "moon_marble"), ("moon_marble_bricks", "moon_marble_brick")):
        shaped(f"{stem}_stairs", 4, ["M  ", "MM ", "MMM"], "building", M=f"arcanum:{full}")
        shaped(f"{stem}_slab", 6, ["MMM"], "building", M=f"arcanum:{full}")
        cut(full, f"{stem}_stairs")
        cut(full, f"{stem}_slab", 2)
    shaped("moon_marble_brick_wall", 6, ["MMM", "MMM"], "building", M="arcanum:moon_marble_bricks")
    cut("moon_marble_bricks", "moon_marble_brick_wall")
    cut("moon_marble_bricks", "chiseled_moon_marble")
    for n in ("moon_marble_bricks", "moon_marble_pillar", "chiseled_moon_marble", "moon_marble_brick_stairs", "moon_marble_brick_wall"):
        cut("moon_marble", n)
    cut("moon_marble", "moon_marble_brick_slab", 2)

    ids = lambda *names: [f"arcanum:{n}" for n in names]
    shelves = ids(*(f"{w}_bookshelf" for w in WOODS))
    G.tag("minecraft/tags/block/mineable/axe", *shelves, *ids("mage_armchair", "mage_bench", "telescope", "display_case", "wall_shelf", "armillary_sphere"))
    G.tag("minecraft/tags/block/mineable/pickaxe", *ids(*MARBLES, "ether_chandelier"))
    G.tag("minecraft/tags/block/enchantment_power_provider", *shelves)
    for kind in ("block", "item"):
        G.tag(f"c/tags/{kind}/bookshelves", *shelves)
        G.tag(f"minecraft/tags/{kind}/stairs", *ids("moon_marble_stairs", "moon_marble_brick_stairs"))
        G.tag(f"minecraft/tags/{kind}/slabs", *ids("moon_marble_slab", "moon_marble_brick_slab"))
        G.tag(f"minecraft/tags/{kind}/walls", "arcanum:moon_marble_brick_wall")
    # что видно по звёздам: большие места обычного мира
    G.tag("arcanum/tags/worldgen/structure/star_signs", *ids("mage_tower", "great_hive", "broken_gate", "sunken_observatory", "mad_mage_crypt", "threshold"))


# ---------- журнал, языки, книга ----------

RESEARCH = {"basics/furniture": {
    "tab": "arcanum:basics", "position": [-4, 4], "icon": {"item": "arcanum:armillary_sphere"}, "parents": ["arcanum:basics/mage_tower"],
    "stages": [{"requirements": [{"type": "item", "item": "minecraft:book", "amount": 1}],
                "pages": ["arcanum:basics/furniture/1", *({"recipe": f"arcanum:{n}"} for n in ("mage_armchair", "mage_bench", "starry_rug", "floating_candles", "ether_chandelier", "display_case", "wall_shelf")),
                          "arcanum:basics/furniture/2", {"recipe": "arcanum:telescope"}, {"recipe": "arcanum:armillary_sphere"}, "arcanum:basics/furniture/3",
                          {"recipe": "arcanum:moon_marble"}, {"recipe": "arcanum:silverwood_bookshelf"}]}]}}

NAMES = {
    "mage_armchair": ("Кресло мага", "Mage's Armchair"), "mage_bench": ("Скамья мага", "Mage's Bench"), "starry_rug": ("Звёздный ковёр", "Starry Rug"),
    "floating_candles": ("Парящие свечи", "Floating Candles"), "ether_chandelier": ("Эфирная люстра", "Ether Chandelier"),
    "armillary_sphere": ("Армиллярная сфера", "Armillary Sphere"), "telescope": ("Телескоп", "Telescope"), "display_case": ("Витрина", "Display Case"),
    "wall_shelf": ("Настенная полка", "Wall Shelf"), "silverwood_bookshelf": ("Шкаф из сребродрева", "Silverwood Bookshelf"),
    "honeywood_bookshelf": ("Шкаф из медового дерева", "Honeywood Bookshelf"), "veilwood_bookshelf": ("Шкаф из вуальника", "Veilwood Bookshelf"),
    "moon_marble": ("Лунный мрамор", "Moon Marble"), "moon_marble_stairs": ("Ступени из лунного мрамора", "Moon Marble Stairs"), "moon_marble_slab": ("Плита из лунного мрамора", "Moon Marble Slab"),
    "moon_marble_bricks": ("Кирпичи из лунного мрамора", "Moon Marble Bricks"), "moon_marble_brick_stairs": ("Ступени из мраморных кирпичей", "Moon Marble Brick Stairs"),
    "moon_marble_brick_slab": ("Плита из мраморных кирпичей", "Moon Marble Brick Slab"), "moon_marble_brick_wall": ("Ограда из мраморных кирпичей", "Moon Marble Brick Wall"),
    "moon_marble_pillar": ("Колонна из лунного мрамора", "Moon Marble Pillar"), "chiseled_moon_marble": ("Резной лунный мрамор", "Chiseled Moon Marble"),
}

RU = {
    "entity.arcanum.seat": "Сиденье",
    "tooltip.arcanum.dyeable": "Красится любым красителем",
    "tooltip.arcanum.floating_candles": "Можно поставить прямо в воздухе, до четырёх в блок",
    "tooltip.arcanum.telescope": "Ясной ночью подскажет, где ближайшее чудо",
    "message.arcanum.telescope.no_stars": "Здесь нет знакомых звёзд",
    "message.arcanum.telescope.roof": "Перед телескопом нет открытого неба",
    "message.arcanum.telescope.day": "Днём звёзд не видно",
    "message.arcanum.telescope.clouds": "Небо затянуто тучами",
    "message.arcanum.telescope.again": "Этой ночью звёзды уже всё сказали",
    "message.arcanum.telescope.none": "Звёзды молчат: поблизости нет ничего необычного",
    "message.arcanum.telescope.found": "Звёзды указывают на чудо: %s, около %s блоков",
    "research.arcanum.basics.furniture": "Дом мага",
    "research.arcanum.basics.furniture.desc": "Уют тоже ремесло.",
    "journal.arcanum.basics.furniture.1": "Пещера с тиглем годится для начала. Но думать лучше в кресле.\n\nНа **кресло** и **скамью** можно сесть: щёлкните пустой рукой, встают с Shift. Скамьи в ряд срастаются в одну длинную, **звёздный ковёр** тоже. Обивку и ворс красят любым красителем.\n\n**Парящие свечи** опоры не ищут, их ставят хоть посреди комнаты. Свечи и **люстру** зажигают и гасят щелчком. В **витрину** и на **полку** кладут всё, чем хочется похвастаться.",
    "journal.arcanum.basics.furniture.2": "**Телескоп** приближает далёкое. Но ночью, под открытым небом или с балкона и без туч, он умеет больше: раз за ночь звёзды называют сторону и расстояние до ближайшего чудесного места, и труба сама поворачивается туда.\n\n**Армиллярная сфера** показывает, где сейчас солнце и луна, даже в подземелье. Компаратор рядом с ней читает час суток.",
    "journal.arcanum.basics.furniture.3": "**Лунный мрамор** делают из кальцита или шлифованного диорита с осколком аметиста. Из него выходят кирпичи, колонны и резные плиты с месяцем.\n\n**Шкафы** из сребродрева, медового дерева и вуальника помогают столу зачарований так же, как обычные.",
}
EN = {
    "entity.arcanum.seat": "Seat",
    "tooltip.arcanum.dyeable": "Can be dyed with any dye",
    "tooltip.arcanum.floating_candles": "Can be placed in mid-air, up to four per block",
    "tooltip.arcanum.telescope": "On a clear night it points to the nearest wonder",
    "message.arcanum.telescope.no_stars": "There are no familiar stars here",
    "message.arcanum.telescope.roof": "There is no open sky in front of the telescope",
    "message.arcanum.telescope.day": "No stars can be seen by day",
    "message.arcanum.telescope.clouds": "The sky is covered with clouds",
    "message.arcanum.telescope.again": "The stars have already spoken tonight",
    "message.arcanum.telescope.none": "The stars are silent: nothing unusual is near",
    "message.arcanum.telescope.found": "The stars point to a wonder: %s, about %s blocks away",
    "research.arcanum.basics.furniture": "A Mage's Home",
    "research.arcanum.basics.furniture.desc": "Comfort is a craft too.",
    "journal.arcanum.basics.furniture.1": "A cave with a crucible will do for a start. But an armchair is a better place to think.\n\nYou can sit on the **armchair** and the **bench**: click with an empty hand, press Shift to stand up. Benches in a row join into one long bench, and so does the **starry rug**. Any dye colours the upholstery and the pile.\n\n**Floating candles** need no support, place them in the middle of a room if you like. Click to light or put out the candles and the **chandelier**. The **display case** and the **shelf** hold anything you want to show off.",
    "journal.arcanum.basics.furniture.2": "The **telescope** brings distant things closer. At night, under a clear open sky or from a balcony, it can do more: once a night the stars name the direction and distance to the nearest wonder, and the tube turns that way by itself.\n\nThe **armillary sphere** shows where the sun and the moon are, even underground. A comparator next to it reads the hour.",
    "journal.arcanum.basics.furniture.3": "**Moon marble** is made of calcite or polished diorite with an amethyst shard. It can be worked into bricks, pillars and chiseled blocks with a crescent.\n\n**Bookshelves** of silverwood, honeywood and veilwood help the enchanting table just like ordinary ones.",
}

GUIDE = {
    "ru_ru": {"id": "furniture", "icon": "arcanum:mage_armchair", "title": "Дом мага", "content": [
        "Мебель и камень для своей башни. Рецепты есть в журнале, запись **«Дом мага»**.",
        {"items": [f"arcanum:{n}" for n in FURNITURE]},
        {"h": "Сидеть и красить"},
        "Щёлкните по **креслу** или **скамье** пустой рукой, чтобы сесть, Shift — встать. Скамьи и куски **ковра** рядом срастаются. Красителем можно поменять цвет.",
        {"h": "Свет"},
        "**Парящие свечи** ставят прямо в воздухе, до четырёх в блок. **Люстра** висит под потолком. Щелчок зажигает и гасит.",
        {"h": "Напоказ"},
        "В **витрину** входит одна вещь, на **полку** — три. Забрать — пустой рукой.",
        {"h": "Звёзды"},
        "**Телескоп** приближает, отойти — Shift. Ясной ночью под открытым небом или с балкона он раз за ночь подсказывает сторону и расстояние до ближайшей башни, улья или руин.",
        "**Армиллярная сфера** показывает солнце и луну; компаратор читает по ней час.",
        {"h": "Камень и дерево"},
        {"items": ["arcanum:moon_marble", "arcanum:moon_marble_bricks", "arcanum:moon_marble_pillar", "arcanum:chiseled_moon_marble", *(f"arcanum:{w}_bookshelf" for w in WOODS)]},
        {"tip": "Шкафы мода усиливают стол зачарований, как обычные."}]},
    "en_us": {"id": "furniture", "icon": "arcanum:mage_armchair", "title": "A Mage's Home", "content": [
        "Furniture and stone for a tower of your own. The recipes are in the journal entry **A Mage's Home**.",
        {"items": [f"arcanum:{n}" for n in FURNITURE]},
        {"h": "Sitting and dyeing"},
        "Click the **armchair** or the **bench** with an empty hand to sit, press Shift to stand up. Benches and **rug** pieces next to each other join. Use a dye to change the colour.",
        {"h": "Light"},
        "**Floating candles** go right into the air, up to four per block. The **chandelier** hangs from a ceiling. Click to light them or put them out.",
        {"h": "On display"},
        "The **display case** holds one item, the **shelf** holds three. Take them back with an empty hand.",
        {"h": "Stars"},
        "The **telescope** zooms in, press Shift to step away. On a clear night under the open sky or from a balcony, once a night, it tells the direction and distance to the nearest tower, hive or ruin.",
        "The **armillary sphere** shows the sun and the moon, and a comparator reads the hour from it.",
        {"h": "Stone and wood"},
        {"items": ["arcanum:moon_marble", "arcanum:moon_marble_bricks", "arcanum:moon_marble_pillar", "arcanum:chiseled_moon_marble", *(f"arcanum:{w}_bookshelf" for w in WOODS)]},
        {"tip": "The mod's bookshelves boost the enchanting table like ordinary ones."}]},
}


def texts():
    for n, (ru, en) in NAMES.items():
        RU[f"block.arcanum.{n}"], EN[f"block.arcanum.{n}"] = ru, en
    G.T.RESEARCH, G.T.RU, G.T.EN = RESEARCH, RU, EN
    G.research()
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "mage_tower") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def art():
    A.shift_palettes()
    A.scale(2)
    furniture_textures()
    marble_textures()
    shelf_textures()
    rug_textures()
    scope_texture()
    for f in (armchair, bench, display_case, wall_shelf, candle, chandelier, armillary, telescope):
        f()
    item_models()
    print("decor 4.128: модели и текстуры")


if __name__ == "__main__":
    todo = sys.argv[1:] or ["art", "data"]
    if "art" in todo:
        art()
    if "data" in todo:
        data()
        texts()
        print("decor 4.128: данные и тексты")
