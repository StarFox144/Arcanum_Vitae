"""Магический сад (п. 4.143): эссенцвет (росток, листья, бутон, шесть форм цветка), живая почва, светоч теплицы; данные,
записи журнала, переводы, глава гайда. Модель Рунного жнеца — в GenArt, значки — GenItems, звуки — GenSounds, достижения — GenAdvancements.

Запуск из корня мода: python tools/GenGarden.py [art|data] (повторный запуск ничего не дублирует). Светоч запекает Blender:
ONLY=greenhouse_sun,greenhouse_sun_off,greenhouse_sun_hanging,greenhouse_sun_hanging_off … tools/blender/voxel_only.py."""
import json
import math
import pathlib
import sys

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenArt as A  # noqa: E402
import GenDecor as D  # noqa: E402
import GenPlants as PL  # noqa: E402
import GenTower as G  # noqa: E402

# лепестки серые: цвет даёт эссенция (BlockColors), поэтому палитры — одна светлота
PETAL = [0x4C4C4C, 0x747474, 0x9A9A9A, 0xBEBEBE, 0xDEDEDE, 0xFFFFFF]
CORE = [0xB4B4B4, 0xDADADA, 0xFFFFFF]
LEAF = [0x12301E, 0x1C4A2C, 0x2A663A, 0x3E864A, 0x62A85E, 0x93CC7C]
WAYS = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}


class Tinted(PL.Plant):
    """Растение, у которого часть граней красит игра: tint 0 — цвет эссенции, 1 — он же, светлее."""

    def __init__(self, name, **kw):
        super().__init__(name, **kw)
        self.marks, self.tint = [], None

    def box(self, *a, **kw):
        super().box(*a, **kw)
        self.marks.append(self.tint)
        return self

    def dye(self, tint):
        self.tint = tint
        return self

    def write(self):
        super().write()
        p = PL.RES / "models/block" / f"{self.name}.json"
        m = json.loads(p.read_text(encoding="utf-8"))
        kept = [t for t, (el, ps, g) in zip(self.marks, self.els) if ps]
        assert len(kept) == len(m["elements"]), (self.name, len(kept), len(m["elements"]))
        for t, e in zip(kept, m["elements"]):
            if t is not None:
                for f in e["faces"].values():
                    f["tintindex"] = t
        p.write_text(json.dumps(m, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
        return self


def leaves(p, n=4, size=1.0, y=0.3, low=False):
    """Листья у земли: чётные прямо, остальные по диагонали; длина у каждого своя."""
    for i, way in enumerate("nesw"):
        d = WAYS[way]
        ln = (5.4 + 0.7 * ((i * 7) % 3 - 1)) * size
        p.leaf((8 + d[0] * 0.5, y, 8 + d[1] * 0.5), way, 0 if low else 22.5, 3.2 * size, ln, PL.blade(LEAF, 0.85, 0.45, salt=i))
    if n > 4:
        for i, way in enumerate("nesw"):
            p.leaf((8, y + 0.5 * size, 8), way, 0, 2.7 * size, (5.8 - 0.5 * (i % 2)) * size, PL.blade(LEAF[1:], 0.85, 0.45, salt=i + 9), spin=45)


def stem(p, h, w=0.55, x=8.0, z=8.0, y0=0.0):
    p.box((x - w, y0, z - w), (x + w, h, z + w), PL.stalk(LEAF, y0, h), "north south east west", shade=False)


def folded(paint, cx, cz, y0, y1, n=4, twist=0.9, depth=0.62):
    """Сложенные лепестки: по телу вьются тёмные швы, у каждого с одной стороны светлый край."""
    def f(q, nrm):
        c = paint(q, nrm)
        a = math.atan2(q[2] - cz, q[0] - cx) * n / 2 / math.pi + twist * (q[1] - y0) / (y1 - y0)
        u = a - math.floor(a)
        return PL.mix(c, 0x202020, depth * 0.55) if u < 0.13 else PL.mix(c, 0xFFFFFF, 0.3) if u < 0.27 else c
    return f


def ball(p, cx, y, cz, r, k=1.0, salt=0, glow=False, tall=1.0, lo=1.0, folds=0):
    """Округлое тело из ярусов: в плане восьмиугольник, свет общий."""
    body = PL.ball(PETAL if not glow else CORE, np.array([cx, y, cz]), lo if not glow else 0, None, 0.25, (r, r * tall, r), salt)
    if folds:
        body = folded(body, cx, cz, y - r * tall, y + r * tall, folds)
    layers = ((-1.0, -0.72, 0.52), (-0.72, -0.3, 0.86), (-0.3, 0.3, 1.0), (0.3, 0.72, 0.86), (0.72, 1.0, 0.52)) if r > 1.4 else ((-1.0, -0.45, 0.7), (-0.45, 0.45, 1.0), (0.45, 1.0, 0.7))
    for a, b, rr in layers:
        fs = "north south east west" + (" up" if b > 0.25 else "") + (" down" if a < -0.25 else "")
        p.tier(cx, cz, r * rr * k, y + r * tall * a, y + r * tall * b, body, faces=fs, shade=False, glow=glow)


def sprout():
    """Росток: пара листьев и искра эссенции между ними."""
    p = Tinted("essence_sprout")
    stem(p, 2.2, 0.35)
    p.leaf((7.8, 1.6, 8), "w", 22.5, 2.0, 3.2, PL.blade(LEAF[1:], 0.9, 0.5))
    p.leaf((8.2, 1.4, 8), "e", 22.5, 2.0, 2.8, PL.blade(LEAF[1:], 0.9, 0.5, salt=4))
    p.dye(1)
    ball(p, 8, 2.9, 8, 0.75, glow=True, tall=1.25)
    return p


def young():
    """Молодой куст: розетка листьев, в середине сложенный бутон с горошину."""
    p = Tinted("essence_leaves")
    leaves(p, 8)
    for i, way in enumerate("nsew"):
        p.leaf((8, 1.4, 8), way, 45, 2.2, 4.0 + 0.4 * (i % 2), PL.blade(LEAF[1:], 0.9, 0.4, salt=20 + i))
    stem(p, 3.4, 0.5)
    p.dye(0)
    ball(p, 8, 4.2, 8, 1.1, tall=1.2)
    return p


def bud():
    """Бутон: закрытая чаша лепестков в зелёных чашелистиках."""
    p = Tinted("essence_bud")
    leaves(p, 8)
    stem(p, 6.4)
    p.leaf((8.3, 3.0, 8), "e", 45, 1.9, 3.0, PL.blade(LEAF, 0.9, 0.4, salt=31))
    p.dye(0)
    ball(p, 8, 8.4, 8, 2.2, tall=1.35, salt=2, folds=3)
    p.dye(1)
    ball(p, 8, 11.4, 8, 0.6, glow=True)
    p.dye(None)
    for way in "nsew":
        d = WAYS[way]
        p.leaf((8 + d[0] * 1.3, 5.6, 8 + d[1] * 1.3), way, 45, 2.4, 3.6, PL.blade(LEAF[1:], 0.9, 0.45, salt=33))
    return p


def drop():
    """Капля: два налитых цветка на гнутых стеблях, книзу круглых, кверху острых."""
    p = Tinted("essence_bloom_0")
    leaves(p, 8)
    for i, (cx, cz, h, r) in enumerate(((7.4, 7.2, 8.6, 3.0), (11.2, 10.8, 5.2, 1.8))):
        stem(p, h - r * 0.9, 0.5 if r > 2 else 0.35, cx, cz)
        p.dye(0)
        body = PL.ball(PETAL, np.array([cx, h, cz]), 0.9, None, 0.25, (r, r, r), i)
        body = folded(body, cx, cz, h - r, h + r * 1.5, 5 if r > 2 else 4, 0.55, 0.45)
        glint = np.array([cx, h, cz]) + PL.SUN * r

        def skin(q, n, body=body, glint=glint, r=r):
            return 0xFFFFFF if math.dist(q, glint) < r * 0.34 else body(q, n)
        for a, b, rr in ((-1.0, -0.7, 0.55), (-0.7, -0.25, 0.9), (-0.25, 0.3, 1.0), (0.3, 0.75, 0.78), (0.75, 1.15, 0.52), (1.15, 1.5, 0.26)):
            p.tier(cx, cz, r * rr, h + r * a, h + r * b, skin, faces="north south east west" + (" up" if b > 0.25 else "") + (" down" if a < -0.2 else ""), shade=False)
        p.dye(1)
        ball(p, cx, h + r * 1.56, cz, 0.17 * r, glow=True)
        p.dye(None)
        for way in "nsew":
            d = WAYS[way]
            p.leaf((cx + d[0] * r * 0.45, h - r * 0.95, cz + d[1] * r * 0.45), way, 45, 0.6 * r, 0.75 * r, PL.blade(LEAF[1:], 0.9, 0.45, salt=40 + i))
    return p


def thorn():
    """Шип: чертополох — колючее донце, над ним густой пучок острых лепестков, на стебле шипы."""
    p = Tinted("essence_bloom_1")
    leaves(p, 8, 0.95)
    stem(p, 7.0, 0.6)
    for i, (way, y) in enumerate((("n", 2.6), ("e", 3.8), ("s", 4.8), ("w", 5.6))):
        p.leaf((8 + WAYS[way][0] * 0.4, y, 8 + WAYS[way][1] * 0.4), way, 22.5, 0.9, 1.9, PL.blade(LEAF[2:], 1.0, 0.3, vein=False, salt=i))
    base = PL.ball(LEAF, np.array([8, 8.2, 8]), 0.6, 4.6, 0.7, (2.4, 1.8, 2.4), 6)
    for a, b, r in ((6.6, 7.4, 1.6), (7.4, 9.0, 2.4), (9.0, 9.8, 2.0)):
        p.tier(8, 8, r, a, b, base, faces="north south east west up down", shade=False)
    p.dye(0)
    for i, way in enumerate("nsew"):
        d = WAYS[way]
        p.leaf((8 + d[0] * 0.9, 9.4, 8 + d[1] * 0.9), way, 45, 1.7, 5.2, PL.blade(PETAL, 1.0, 0.3, vein=False, salt=i))
        p.leaf((8 + d[1] * 1.0, 9.2, 8 + d[0] * 1.0), way, 22.5, 1.5, 4.6, PL.blade(PETAL[:5], 1.0, 0.3, vein=False, salt=i + 5))
        x, z = 8 + d[0] * 1.0 + d[1] * 0.7, 8 + d[1] * 1.0 - d[0] * 0.7
        for k, (w, h) in enumerate(((0.45, 3.0 + 0.5 * (i % 2)), (0.24, 4.0 + 0.6 * (i % 2)))):
            p.box((x - w, 9.6, z - w), (x + w, 9.6 + h, z + w), PL.stalk(PETAL, 9.0, 14.4, 1.0, salt=i), "north south east west up", shade=False)
    p.dye(1)
    ball(p, 8, 11.2, 8, 1.1, glow=True, tall=1.5)
    return p


def flame():
    """Язык пламени: узкие лепестки поднимаются из чашечки и сужаются на разной высоте, между ними светится нутро."""
    p = Tinted("essence_bloom_2")
    leaves(p, 8, 0.95)
    stem(p, 4.6, 0.6)
    p.tier(8, 8, 1.7, 4.2, 5.2, PL.stalk(LEAF, 2, 6), faces="north south east west down", shade=False)
    p.dye(1)
    p.tier(8, 8, 1.5, 5.2, 8.6, lambda q, n: CORE[2] if q[1] < 7.4 else CORE[1], faces="north south east west up", glow=True)
    p.dye(0)

    def tongue(foot, top, salt):
        def f(q, n):
            k = 0.7 + 4.4 * np.clip((q[1] - foot) / (top - foot), 0, 1) ** 0.8 + (PL.hash3((round(q[0]), round(q[1] / 1.5), round(q[2])), salt) - 0.5) * 0.6
            return PL.tone(PETAL, k + {(0, 0, -1): 0.3, (-1, 0, 0): 0.5, (0, 1, 0): 0.6}.get(tuple(n), -0.2))
        return f
    for i, (a, r, h, w) in enumerate(((20, 1.6, 15.2, 1.25), (92, 2.1, 12.4, 1.15), (165, 1.9, 13.8, 1.2), (238, 2.2, 11.6, 1.1), (310, 2.0, 13.0, 1.15))):
        t, foot = math.radians(a), 4.8
        paint = tongue(foot, h, i)
        # лепесток выгнут: у чашечки прижат, в середине отходит наружу, к острию возвращается к оси
        for k0, k1, out, ww in ((0.0, 0.18, 0.75, 0.8), (0.18, 0.46, 1.15, 1.0), (0.46, 0.68, 1.0, 0.74), (0.68, 0.86, 0.7, 0.48), (0.86, 1.0, 0.45, 0.26)):
            cx, cz = 8 + math.cos(t) * r * out, 8 + math.sin(t) * r * out
            p.box((cx - w * ww, foot + (h - foot) * k0, cz - w * ww), (cx + w * ww, foot + (h - foot) * k1, cz + w * ww), paint, "north south east west up down", shade=False)
    return p


def star():
    """Звезда: восемь длинных острых лепестков, раскрытых почти плоско, в середине круглое ядро."""
    p = Tinted("essence_bloom_3")
    leaves(p, 8, 0.95)
    stem(p, 9.0)
    p.leaf((8.2, 4.2, 8), "e", 45, 1.8, 3.2, PL.blade(LEAF, 0.9, 0.4, salt=3))
    p.leaf((7.8, 5.4, 8), "w", 45, 1.6, 2.8, PL.blade(LEAF, 0.9, 0.4, salt=8))
    p.dye(0)
    for i, way in enumerate("nsew"):
        p.leaf((8, 9.3, 8), way, 22.5, 3.0, 6.8, PL.blade(PETAL, 1.15, 0.34, salt=i))
        p.leaf((8, 9.7, 8), way, 0, 2.6, 5.6, PL.blade(PETAL[:5], 1.15, 0.34, salt=i + 4), spin=45)
    p.tier(8, 8, 1.7, 8.7, 9.9, PL.ball(PETAL, np.array([8, 9, 8]), 1, 4), faces="north south east west up down", shade=False)
    p.dye(1)
    ball(p, 8, 10.7, 8, 1.25, glow=True)
    return p


def rosette():
    """Розетка: толстые широкие лепестки в три яруса низко над землёй, как у молодила."""
    p = Tinted("essence_bloom_4")
    leaves(p, 8, 1.1, low=True)
    p.dye(0)
    p.tier(8, 8, 2.4, 0.6, 3.6, PL.ball(PETAL, np.array([8, 1, 8]), 0.4, 3), faces="north south east west", shade=False)
    for i, way in enumerate("nsew"):
        d = WAYS[way]
        p.leaf((8 + d[0], 1.6, 8 + d[1]), way, 22.5, 5.0, 5.6, PL.blade(PETAL[:4], 0.5, 0.62, edge=PETAL[4], salt=i), thick=0.7)
        p.leaf((8, 2.9, 8), way, 0, 4.2, 5.4, PL.blade(PETAL[:5], 0.5, 0.62, edge=PETAL[5], salt=i + 4), spin=45, thick=0.6)
        p.leaf((8 + d[0] * 0.6, 3.6, 8 + d[1] * 0.6), way, 45, 3.4, 3.8, PL.blade(PETAL[1:5], 0.5, 0.6, edge=PETAL[5], salt=i + 8), thick=0.5)
    p.dye(1)
    ball(p, 8, 5.0, 8, 1.2, glow=True, tall=1.15)
    return p


def feather():
    """Перо: пять высоких метёлок, каждая клонится в свою сторону; на концах светится пух."""
    p = Tinted("essence_bloom_5")
    leaves(p, 8)
    for i, (x, z, h, lx, lz, w) in enumerate(((7.8, 7.8, 15.2, 0.5, 0.2, 1.3), (6.2, 8.8, 12.6, -0.8, 0.4, 1.1), (9.8, 7.2, 13.2, 0.9, -0.3, 1.1), (8.8, 10.2, 11.0, 0.4, 0.9, 0.95), (6.6, 6.0, 10.6, -0.5, -0.9, 0.9))):
        foot = h * 0.42
        stem(p, foot, 0.28, x, z)
        p.dye(0)
        body = PL.stalk(PETAL, foot, h, 0.8, salt=i * 3)
        parts = ((0.0, 0.62), (0.14, 1.0), (0.46, 0.84), (0.7, 0.58), (0.88, 0.32), (1.0, 0))
        for (k0, r), (k1, _) in zip(parts, parts[1:]):
            cx, cz = x + lx * k0 * 1.6, z + lz * k0 * 1.6
            p.tier(cx, cz, w * r, foot + (h - foot) * k0, foot + (h - foot) * k1, body, faces="north south east west up down", shade=False)
        p.dye(1)
        ball(p, x + lx * 1.6, h + 0.2, z + lz * 1.6, 0.42, glow=True)
        p.dye(None)
    return p


BLOOMS = (drop, thorn, flame, star, rosette, feather)


# ---------- почва и светоч ----------

SOIL = [0x1C120C, 0x2C1E14, 0x3E2B1C, 0x543C26, 0x6E5234, 0x8C6C46]
SPARK = [0x3E8A5A, 0x6FD08A, 0xC4FFD0]
SUNNY = [0xB8761A, 0xE0A02C, 0xF8C850, 0xFFE48A, 0xFFF6CC, 0xFFFFFF]
SUNLESS = [0x4E4A44, 0x665F54, 0x827868, 0x9C917C, 0xB4A890, 0xC8BEA8]


def soil_textures():
    """Живая почва: жирные комья, между ними корешки и редкие зелёные искры."""
    for v in range(3):
        rng = np.random.default_rng(143 + v)
        k = 2.2 + 1.5 * D.noise(300 + v, 16, 4, 4) + 0.7 * D.noise(310 + v, 16, 8, 8) + rng.uniform(-0.3, 0.3, (16, 16))
        img = D.shade(SOIL, k)
        for _ in range(4):  # корешок: короткая ломаная в пиксель
            x, y = rng.integers(0, 16, 2)
            dx, dy = (1, 0) if rng.random() < 0.5 else (0, 1)
            for j in range(rng.integers(3, 6)):
                img[y % 16, x % 16][:3] = [(0xA8, 0x86, 0x5C), (0x8C, 0x6C, 0x48)][j % 2]
                x, y = x + dx + (rng.random() < 0.35) * dy, y + dy + (rng.random() < 0.35) * dx
        for _ in range(3):
            x, y = rng.integers(0, 16, 2)
            for i, j, c in ((0, 0, 1), (1, 0, 0), (0, 1, 0)):
                img[(y + j) % 16, (x + i) % 16][:3] = [SPARK[c] >> s & 255 for s in (16, 8, 0)]
        D.save(img, f"block/living_soil_{v}")


def sun_textures():
    y, x = np.mgrid[0:16, 0:16]
    for name, pal, hi in (("greenhouse_sun", SUNNY, 3.4), ("greenhouse_sun_off", SUNLESS, 2.4)):
        k = hi + 1.1 * D.noise(330, 16, 3, 3) - 0.10 * np.hypot(x - 7.5, y - 7.5)
        D.save(D.shade(pal, k), f"block/{name}_glass")


def sun(lit, hang):
    """Светоч: латунный бутон раскрылся и держит солнечный шар; висит на короткой цепи или стоит на ножке."""
    glass = "greenhouse_sun" + ("" if lit else "_off")
    n = "greenhouse_sun" + ("_hanging" if hang else "") + ("" if lit else "_off")
    m = A.pixeled(A.Model({"particle": "arcanum:block/moon_marble", "brass": D.BRASS, "marble": "arcanum:block/moon_marble", "sun": f"arcanum:block/{glass}_glass"}))
    o = 3 if hang else 4
    at = len(m.elements)
    A.oct_solid(m, [(o + 1, o + 2, 2, 1, "sun"), (o + 2, o + 3, 3, 1, "sun"), (o + 3, o + 7, 4, 1, "sun"), (o + 7, o + 8, 3, 1, "sun"), (o + 8, o + 9, 2, 1, "sun")])
    if lit:
        for e in m.elements[at:]:
            e["neoforge_data"] = {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}
    # чашелистики: ступенчатые пластины с четырёх сторон, кверху уже
    for dx, dz in ((0, -1), (0, 1), (1, 0), (-1, 0)):
        for r, w, y0, y1 in ((3, 2, o, o + 2), (4, 2, o + 1.5, o + 4), (5, 1, o + 3.5, o + 6)):
            if hang:  # висячий раскрыт вниз: шар видно с пола
                y0, y1 = 2 * o + 10 - y1, 2 * o + 10 - y0
            cx, cz = 8 + dx * r, 8 + dz * r
            hx, hz = (w, 0.5) if dx == 0 else (0.5, w)
            m.box((cx - hx, y0, cz - hz), (cx + hx, y1, cz + hz), "brass")
    if hang:
        A.oct_solid(m, [(o + 9, o + 10, 3, 1, "brass"), (o + 10, o + 11, 2, 1, "brass")])
        m.box((7.5, o + 11, 7.5), (8.5, 16, 8.5), "brass")
    else:
        A.oct_solid(m, [(0, 1, 4, 1, "marble"), (1, 2, 3, 1, "marble"), (o - 1, o + 1, 2, 1, "brass"), (o + 9, o + 10, 2, 1, "brass")])
        m.box((7, 2, 7), (9, o - 1, 9), "brass")
    A.separate_coplanar_elements(n, m.elements)
    m.write(n)


def art():
    A.shift_palettes()
    A.scale(1)
    for f in (sprout, young, bud) + BLOOMS:
        f().write()
    soil_textures()
    sun_textures()
    for lit in (True, False):
        for hang in (True, False):
            sun(lit, hang)
    print("garden 4.143: цветы, почва, светоч")


# ---------- данные ----------

def crystal(essence):
    return {"type": "neoforge:components", "items": "arcanum:essence_crystal", "components": {"arcanum:essence": f"arcanum:{essence}"}}


def data():
    blooms = {}
    for age in range(4):
        for form in range(6):
            n = ("essence_sprout", "essence_leaves", "essence_bud", f"essence_bloom_{form}")[age]
            blooms[f"age={age},form={form}"] = [{"model": f"arcanum:block/{n}", **({"y": y} if y else {})} for y in (0, 90, 180, 270)]
    G.write(G.ASSETS / "blockstates" / "essence_flower.json", {"variants": blooms})
    for v in range(3):
        t = f"arcanum:block/living_soil_{v}"
        G.write(G.ASSETS / "models" / "block" / f"living_soil_{v}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": t}})
    G.write(G.ASSETS / "blockstates" / "living_soil.json", {"variants": {"": [
        {"model": f"arcanum:block/living_soil_{v}", **({"y": y} if y else {})} for v in range(3) for y in (0, 90, 180, 270)]}})
    G.write(G.ASSETS / "models" / "item" / "living_soil.json", {"parent": "arcanum:block/living_soil_0"})
    G.write(G.ASSETS / "blockstates" / "greenhouse_sun.json", {"variants": {
        f"hanging={str(h).lower()},lit={str(l).lower()}": {"model": "arcanum:block/greenhouse_sun" + ("_hanging" if h else "") + ("" if l else "_off")} for h in (False, True) for l in (False, True)}})
    G.write(G.ASSETS / "models" / "item" / "greenhouse_sun.json", {"parent": "arcanum:block/greenhouse_sun"})
    G.write(G.ASSETS / "models" / "item" / "essence_seed.json", {"parent": "minecraft:item/generated", "loader": "neoforge:item_layers", "textures": {"layer0": "arcanum:item/essence_seed", "layer1": "arcanum:item/essence_seed_core"},
                                                                             "neoforge_data": {"layers": {"1": {"block_light": 15, "sky_light": 15}}}})

    for b in ("living_soil", "greenhouse_sun"):
        G.write(G.DATA / G.NS / "loot_table" / "blocks" / f"{b}.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "conditions": [{"condition": "minecraft:survives_explosion"}],
                                                                                                             "entries": [{"type": "minecraft:item", "name": f"arcanum:{b}"}]}]})
    G.tag("arcanum/tags/block/living_soil", "arcanum:living_soil")
    G.tag("minecraft/tags/block/mineable/shovel", "arcanum:living_soil")
    G.tag("minecraft/tags/block/mineable/pickaxe", "arcanum:greenhouse_sun")
    G.tag("minecraft/tags/block/dirt", "arcanum:living_soil")
    R = G.DATA / G.NS / "recipe" / "runic"
    G.write(R / "living_soil.json", {"type": "arcanum:runic", "research": "arcanum:alchemy/living_soil", "ether": 6, "crystals": {"arcanum:terra": 1, "arcanum:herba": 1},
                                     "pattern": ["DBD", "DFD", "DBD"], "key": {"D": {"tag": "minecraft:dirt"}, "B": {"item": "minecraft:bone_meal"}, "F": {"item": "arcanum:alchemical_fertilizer"}},
                                     "result": {"id": "arcanum:living_soil", "count": 6}})
    G.write(R / "greenhouse_sun.json", {"type": "arcanum:runic", "research": "arcanum:alchemy/greenhouse", "ether": 15, "crystals": {"arcanum:lux": 2, "arcanum:herba": 1},
                                        "pattern": ["CGC", "GSG", "CGC"], "key": {"C": {"tag": "c:ingots/copper"}, "G": {"tag": "c:glass_blocks"}, "S": {"item": "minecraft:glowstone"}},
                                        "result": {"id": "arcanum:greenhouse_sun"}})


RESEARCH = {
    "alchemy/living_soil": {
        "tab": "arcanum:alchemy", "position": [9, -2], "icon": {"item": "arcanum:living_soil"}, "parents": ["arcanum:alchemy/fertilizer"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:farmland"}, {"type": "item", "item": "arcanum:alchemical_fertilizer", "amount": 1}],
                    "pages": ["arcanum:alchemy/living_soil/1", {"recipe": "arcanum:runic/living_soil"}, "arcanum:alchemy/living_soil/2"]}]},
    "alchemy/crossing": {
        "tab": "arcanum:alchemy", "position": [11, -2], "icon": {"item": "minecraft:brush"}, "parents": ["arcanum:alchemy/living_soil"],
        "stages": [{"requirements": [{"type": "scan", "target": "arcanum:essence_flower"}, {"type": "scan", "target": "minecraft:bee"}],
                    "pages": ["arcanum:alchemy/crossing/1", "arcanum:alchemy/crossing/2", "arcanum:alchemy/crossing/3"]}]},
    "alchemy/greenhouse": {
        "tab": "arcanum:alchemy", "position": [11, 0], "icon": {"item": "arcanum:greenhouse_sun"}, "parents": ["arcanum:alchemy/crossing"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:daylight_detector"}, {"type": "craft", "item": "arcanum:living_soil"}],
                    "pages": ["arcanum:alchemy/greenhouse/1", {"recipe": "arcanum:runic/greenhouse_sun"}, "arcanum:alchemy/greenhouse/2"]}]},
    "machines/rune_reaper": {
        "tab": "arcanum:machines", "position": [4, 5], "icon": {"item": "arcanum:rune_reaper"}, "parents": ["arcanum:machines/millstones", "arcanum:alchemy/living_soil"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:composter"}, {"type": "craft", "item": "arcanum:living_soil"}],
                    "pages": ["arcanum:machines/rune_reaper/1", {"build": "arcanum:rune_reaper"}, "arcanum:machines/rune_reaper/2"]}]},
}

RU = {
    "hud.arcanum.build.any.fence": "Любой деревянный забор",
    "block.arcanum.living_soil": "Живая почва",
    "block.arcanum.essence_flower": "Эссенцвет",
    "block.arcanum.greenhouse_sun": "Светоч теплицы",
    "block.arcanum.rune_reaper": "Рунный жнец",
    "item.arcanum.essence_seed": "Семя эссенцвета",
    "item.arcanum.essence_seed.of": "Семя эссенцвета: %s",
    "garden.arcanum.quality.1": "обычный сорт",
    "garden.arcanum.quality.2": "пышный сорт",
    "garden.arcanum.quality.3": "дивный сорт",
    "tooltip.arcanum.essence_seed.quality": "%s %s",
    "tooltip.arcanum.essence_seed.soil": "Растёт на живой почве",
    "tooltip.arcanum.pollen": "Пыльца: %s",
    "message.arcanum.garden.closed": "Цветок ещё не раскрылся",
    "message.arcanum.garden.taken": "На кисти пыльца: %s. Нанесите её на другой цветок",
    "message.arcanum.garden.strangers": "%s и %s чужие друг другу: вместе они ничего не дают",
    "message.arcanum.garden.no_soil": "Рядом нет свободной живой почвы для ростка",
    "message.arcanum.garden.no_ether": "В чанке мало эфира",
    "message.arcanum.garden.sprout": "Взошёл росток: %s",
    "message.arcanum.garden.composite": "%s сама не прорастёт: скрестите цветы её родителей",
    "message.arcanum.greenhouse.fine": "Теплица: %s блоков воздуха, стекла в крыше %s%%",
    "message.arcanum.greenhouse.dark": "Стекла в крыше %s%%, а нужно не меньше %s%%",
    "message.arcanum.greenhouse.open": "Комната не закрыта или больше %s блоков",
    "message.arcanum.greenhouse.small": "Здесь тесно: нужно хотя бы %s блоков воздуха",
    "gui.arcanum.machine.field_rest": "Поле убрано, ждёт урожая",
    "gui.arcanum.machine.reaping": "Жнёт",
    "gui.arcanum.machine.reaping_fast": "Жнёт вдвое быстрее",
    "gui.arcanum.machine.sowing": "Сеет",
    "monocle.arcanum.flower": "%s, стадия %s из 4",
    "monocle.arcanum.flower.house": "Растёт в теплице",
    "jei.arcanum.crossing": "Скрещивание цветов",
    "jei.arcanum.crossing.chance": "Новая эссенция: от %s%% до %s%%",
    "research.arcanum.alchemy.living_soil": "Живая почва",
    "research.arcanum.alchemy.living_soil.desc": "Кристалл лёг в землю и пустил корень.",
    "journal.arcanum.alchemy.living_soil.1": "Я обронил кристалл в грядку с удобрением, а утром он **пустил корень**. Землю пришлось смешать заново, с костной мукой и травяным кристаллом, и теперь она сама ищет, что бы вырастить.",
    "journal.arcanum.alchemy.living_soil.2": "Положите в живую почву кристалл любой из **шести первичных эссенций**, и взойдёт **эссенцвет**. Он пьёт эфир чанка и просит света. Раскрылся — нажмите на него, и он отдаст кристаллы, а куст останется. Обычные посевы на этой земле растут вдвое быстрее, и вода им не нужна.",
    "research.arcanum.alchemy.crossing": "Скрещивание",
    "research.arcanum.alchemy.crossing.desc": "Пчела перелетела с Огня на Воду. Что же взойдёт?",
    "journal.arcanum.alchemy.crossing.1": "Составные эссенции в землю не посадить, их нужно **вывести**. Поставьте рядом два раскрытых цветка-родителя и оставьте между ними пустую живую почву. Рано или поздно пыльца долетит, и там взойдёт росток: копия родителя или их **дитя**. Пчёлы и эфирные мотыльки помогают.",
    "journal.arcanum.alchemy.crossing.2": "Ждать не обязательно: возьмите обычную **кисть**, снимите пыльцу с одного цветка и нанесите на другой. Росток взойдёт на свободной живой почве не дальше двух блоков. Кисти нужен эфир чанка, а цветок после этого закроется и раскроется снова.",
    "journal.arcanum.alchemy.crossing.3": "У цветов есть **сорт**: обычный, пышный и дивный. Два одинаковых цветка одного сорта в половине случаев дают сорт получше, а чем лучше сорт родителей, тем чаще выходит новая эссенция. Дивный цветок отдаёт по два-три кристалла. Сломанный куст оставляет **семя** своего сорта.",
    "research.arcanum.alchemy.greenhouse": "Теплица",
    "research.arcanum.alchemy.greenhouse.desc": "Солнце, которое не садится.",
    "journal.arcanum.alchemy.greenhouse.1": "Под стеклом растёт лучше, но зимой и ночью солнца не хватает. Я повесил внутри своё.",
    "journal.arcanum.alchemy.greenhouse.2": "Повесьте **светоч** в закрытой комнате, где хотя бы половина крыши стеклянная. Когда он загорится, всё внутри растёт вдвое быстрее, эссенцвет обходится без дневного света и пьёт меньше эфира. Нажмите на светоч, и он скажет, чего не хватает.",
    "research.arcanum.machines.rune_reaper": "Рунный жнец",
    "research.arcanum.machines.rune_reaper.desc": "Три серпа и ни одной руки.",
    "journal.arcanum.machines.rune_reaper.1": "Сад разросся, и на жатву уходило всё утро. Тогда я снял серпы с крюков, начертил на каждом руну и велел им **летать**.",
    "journal.arcanum.machines.rune_reaper.2": "Жнец обходит поле **11 на 11 блоков** вокруг себя. Спелое срезает и сразу высаживает заново: эссенцвет, зерно, адский нарост, ягоды, какао. Тыквы, арбузы и тростник тоже собирает. Положите в окно **семена**, и он засеет пустые грядки. Кристаллы Травы ускоряют его вдвое.",
}

EN = {
    "hud.arcanum.build.any.fence": "Any wooden fence",
    "block.arcanum.living_soil": "Living Soil",
    "block.arcanum.essence_flower": "Essence Flower",
    "block.arcanum.greenhouse_sun": "Greenhouse Sun",
    "block.arcanum.rune_reaper": "Rune Reaper",
    "item.arcanum.essence_seed": "Essence Flower Seed",
    "item.arcanum.essence_seed.of": "Essence Flower Seed: %s",
    "garden.arcanum.quality.1": "common breed",
    "garden.arcanum.quality.2": "lush breed",
    "garden.arcanum.quality.3": "wondrous breed",
    "tooltip.arcanum.essence_seed.quality": "%s %s",
    "tooltip.arcanum.essence_seed.soil": "Grows on living soil",
    "tooltip.arcanum.pollen": "Pollen: %s",
    "message.arcanum.garden.closed": "The flower has not opened yet",
    "message.arcanum.garden.taken": "Pollen on the brush: %s. Dust another flower with it",
    "message.arcanum.garden.strangers": "%s and %s are strangers: together they yield nothing",
    "message.arcanum.garden.no_soil": "No free living soil nearby for a sprout",
    "message.arcanum.garden.no_ether": "Too little ether in this chunk",
    "message.arcanum.garden.sprout": "A sprout came up: %s",
    "message.arcanum.garden.composite": "%s will not sprout on its own: cross the flowers of its parents",
    "message.arcanum.greenhouse.fine": "Greenhouse: %s blocks of air, glass in the roof %s%%",
    "message.arcanum.greenhouse.dark": "Glass in the roof: %s%%, at least %s%% needed",
    "message.arcanum.greenhouse.open": "The room is not closed or is larger than %s blocks",
    "message.arcanum.greenhouse.small": "Too cramped: at least %s blocks of air needed",
    "gui.arcanum.machine.field_rest": "The field is clear, waiting for the harvest",
    "gui.arcanum.machine.reaping": "Reaping",
    "gui.arcanum.machine.reaping_fast": "Reaping twice as fast",
    "gui.arcanum.machine.sowing": "Sowing",
    "monocle.arcanum.flower": "%s, stage %s of 4",
    "monocle.arcanum.flower.house": "Growing in a greenhouse",
    "jei.arcanum.crossing": "Flower Crossing",
    "jei.arcanum.crossing.chance": "New essence: %s%% to %s%%",
    "research.arcanum.alchemy.living_soil": "Living Soil",
    "research.arcanum.alchemy.living_soil.desc": "A crystal lay down in the earth and took root.",
    "journal.arcanum.alchemy.living_soil.1": "I dropped a crystal into a fertilized bed, and by morning it had **taken root**. The earth had to be mixed anew, with bone meal and a crystal of Plant, and now it looks for things to grow all by itself.",
    "journal.arcanum.alchemy.living_soil.2": "Put a crystal of any of the **six primary essences** into living soil, and an **essence flower** comes up. It drinks the ether of the chunk and wants light. Once it opens, use it: it gives up its crystals and the bush stays. Ordinary crops grow twice as fast on this earth and need no water.",
    "research.arcanum.alchemy.crossing": "Crossing",
    "research.arcanum.alchemy.crossing.desc": "A bee flew from Fire to Water. What will come up?",
    "journal.arcanum.alchemy.crossing.1": "Compound essences cannot be planted, they have to be **bred**. Set two open parent flowers close together and leave empty living soil between them. Sooner or later the pollen gets across and a sprout comes up there: a copy of a parent or their **child**. Bees and ether moths help.",
    "journal.arcanum.alchemy.crossing.2": "There is no need to wait: take an ordinary **brush**, lift pollen from one flower and dust another with it. The sprout comes up on free living soil within two blocks. The brush needs the ether of the chunk, and the flower closes afterwards and opens again.",
    "journal.arcanum.alchemy.crossing.3": "Flowers have **breeds**: common, lush and wondrous. Two identical flowers of one breed give a better breed half of the time, and the better the breeds of the parents, the more often a new essence comes out. A wondrous flower gives two or three crystals. A broken bush leaves a **seed** of its breed.",
    "research.arcanum.alchemy.greenhouse": "Greenhouse",
    "research.arcanum.alchemy.greenhouse.desc": "A sun that never sets.",
    "journal.arcanum.alchemy.greenhouse.1": "Things grow better under glass, but in winter and at night there is not enough sun. So I hung up my own.",
    "journal.arcanum.alchemy.greenhouse.2": "Hang the **sun** in a closed room with at least half of the roof made of glass. When it lights up, everything inside grows twice as fast, and essence flowers need no daylight and drink less ether. Use the sun and it will tell you what is missing.",
    "research.arcanum.machines.rune_reaper": "Rune Reaper",
    "research.arcanum.machines.rune_reaper.desc": "Three sickles and not a single hand.",
    "journal.arcanum.machines.rune_reaper.1": "The garden had grown, and the harvest took all morning. So I took the sickles off their hooks, drew a rune on each and told them to **fly**.",
    "journal.arcanum.machines.rune_reaper.2": "The reaper walks a field of **11 by 11 blocks** around itself. It cuts what is ripe and replants it at once: essence flowers, grain, nether wart, berries, cocoa. It gathers pumpkins, melons and sugar cane too. Put **seeds** in through the window and it will sow the empty beds. Crystals of Plant make it twice as fast.",
}

GUIDE = {
    "ru_ru": {"id": "garden", "icon": "arcanum:essence_seed", "title": "Магический сад", "content": [
        "Эссенции можно не только вываривать, но и **выращивать**. Начните с записи «Живая почва» в разделе алхимии.",
        {"items": ["arcanum:living_soil", "arcanum:greenhouse_sun", "arcanum:rune_reaper"]},
        {"h": "Посадка"},
        "Нажмите кристаллом **первичной эссенции** на живую почву. Цветку нужен свет от 8 и эфир в чанке: если эфира меньше 20, сад спит. Раскрывшийся цветок отдаёт кристаллы по нажатию и растёт снова. Костная мука и печать Роста помогают, но эфир всё равно тратится.",
        {"h": "Скрещивание"},
        "Составные эссенции выводят из родителей, таблица родства есть в журнале и в JEI. Посадите два цветка через одну пустую грядку живой почвы и ждите или возьмите **кисть**: снимите пыльцу с одного цветка и нанесите на другой.",
        "Одинаковые цветы одного сорта улучшают породу: обычный даёт 1 кристалл, пышный 1–2, **дивный** 2–3.",
        {"h": "Теплица"},
        "Закрытая комната, хотя бы половина крыши из стекла, внутри **светоч теплицы**. Рост вдвое быстрее, эфира уходит меньше, и свет больше не нужен. Обычные посевы тоже растут быстрее.",
        {"h": "Рунный жнец"},
        "Большая машина, строится по чертежу молотка. Убирает поле 11 на 11 блоков, высаживает заново и сеет семена из своих гнёзд.",
        {"tip": "В эфирную бурю цветы под открытым небом растут в полтора раза быстрее, а пчёлы и эфирные мотыльки удваивают шанс, что цветы скрестятся сами."}]},
    "en_us": {"id": "garden", "icon": "arcanum:essence_seed", "title": "The Magic Garden", "content": [
        "Essences can be **grown** as well as boiled down. Start with the entry Living Soil in the alchemy section.",
        {"items": ["arcanum:living_soil", "arcanum:greenhouse_sun", "arcanum:rune_reaper"]},
        {"h": "Planting"},
        "Use a crystal of a **primary essence** on living soil. The flower needs light 8 and ether in the chunk: below 20 ether the garden sleeps. An open flower gives its crystals when used and grows again. Bone meal and the Growth sigil help, but the ether is still spent.",
        {"h": "Crossing"},
        "Compound essences are bred from their parents; the family table is in the journal and in JEI. Plant two flowers with one empty bed of living soil between them and wait, or take a **brush**: lift pollen from one flower and dust the other with it.",
        "Identical flowers of one breed improve it: a common one gives 1 crystal, a lush one 1–2, a **wondrous** one 2–3.",
        {"h": "Greenhouse"},
        "A closed room, at least half of the roof made of glass, a **greenhouse sun** inside. Growth is twice as fast, less ether is spent, and no light is needed. Ordinary crops grow faster too.",
        {"h": "Rune Reaper"},
        "A great machine, built from the mallet's blueprint. It clears a field of 11 by 11 blocks, replants it and sows seeds from its slots.",
        {"tip": "In an ether storm flowers under the open sky grow half again as fast, and bees and ether moths double the chance that flowers cross on their own."}]},
}


def texts():
    for name, r in RESEARCH.items():
        G.write(G.DATA / G.NS / G.NS / "research" / f"{name}.json", r)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "machines") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    todo = sys.argv[1:] or ["art", "data"]
    if "art" in todo:
        art()
    if "data" in todo:
        data()
        texts()
        print("garden 4.143: данные и тексты")
