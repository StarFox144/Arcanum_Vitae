"""Тигель (п. 4.44): пузатый котёл вращения с толстыми стенками, свёрнутый латунный венец, два пояса с заклёпками,
четыре изогнутые лапы с латунными подушками и когтями, кольца-ручки на ушках, носик-жёлоб на север и руны
на боках. Четыре варианта — пустой и три уровня раствора (круглый диск с оттенком воды)."""
import math

import numpy as np

import arcanum_blender as ab

GLYPH = ["....#....",
         "...#.#...",
         "..#...#..",
         ".#..#..#.",
         "#..###..#",
         ".#..#..#.",
         "..#...#..",
         "...#.#...",
         "....#...."]

BODY = [(0, 2.4), (4.4, 2.4), (5.4, 2.8), (6.4, 3.8), (7.1, 5.2), (7.5, 6.6), (7.8, 8.2), (7.75, 9.6), (7.4, 11.2),
        (6.9, 12.4), (6.5, 13.3)]
RIM = [(6.9, 13.7), (7.6, 14.0), (8.0, 14.6), (8.0, 15.3), (7.6, 15.8), (6.9, 15.9), (6.3, 15.5)]
INNER = [(6.0, 14.4), (6.2, 12.6), (6.8, 9.6), (6.7, 7.2), (6.0, 5.4), (4.8, 4.0), (3.0, 3.6), (0, 3.5)]
LEVELS = {"l1": (7.0, 6.6), "l2": (10.0, 6.7), "l3": (13.5, 6.05)}


def build():
    m = ab.Model("crucible", seed=7)
    profile = BODY + RIM + INNER
    mats = ["iron"] * (len(BODY) - 1) + ["brass"] * (len(RIM) + 1) + ["inner"] * (len(INNER) - 1)
    m.lathe(profile, mats, seg=24)
    # Латунные пояса (их края спрятаны в теле) и заклёпки на них.
    m.lathe([(6.95, 4.8), (7.5, 4.95), (7.8, 5.4), (7.95, 6.1), (7.8, 6.6), (7.45, 6.85)], "brass", seg=24)
    m.lathe([(7.3, 9.9), (7.85, 10.05), (8.05, 10.6), (7.95, 11.3), (7.5, 11.6)], "brass", seg=24)
    for k in range(12):
        t = 2 * math.pi * (k + 0.5) / 12
        c, s = math.cos(t), math.sin(t)
        m.dome((8 + 7.9 * c, 8 + 7.9 * s, 5.8), (c, s, 0), 0.5, 0.4, "rivet", seg=6, rings=2)
        m.dome((8 + 8.0 * c, 8 + 8.0 * s, 10.7), (c, s, 0), 0.5, 0.4, "rivet", seg=6, rings=2)
    # Лапы по диагоналям: изогнутая стойка, латунная подушка, три когтя.
    for k in range(4):
        t = math.pi / 4 + k * math.pi / 2
        c, s = math.cos(t), math.sin(t)

        def at(r, z, side=0.0):
            return (8 + r * c - side * s, 8 + r * s + side * c, z)

        m.sweep([at(6.3, 6.0), at(7.2, 4.4), at(7.9, 2.8), at(8.3, 1.4), at(8.4, 0.6)], [1.3, 1.15, 0.95, 0.85, 0.95], "leg", seg=8)
        m.dome(at(8.4, 0.0), (0, 0, 1), 1.6, 1.0, "brass", seg=10, rings=3)
        for side in (-1.0, 0.0, 1.0):
            m.sweep([at(8.9, 0.55, side * 0.5), at(9.9, 0.35, side * 1.1), at(10.4, 0.12, side * 1.4)], [0.42, 0.3, 0.12], "leg",
                    seg=5, cap1=True)
    # Ушки и кольца-ручки на востоке и западе.
    for t in (0.0, math.pi):
        c, s = math.cos(t), math.sin(t)
        m.sweep([(8 + 6.4 * c, 8 + 6.4 * s, 12.3), (8 + 8.2 * c, 8 + 8.2 * s, 12.3)], 0.85, "brass", seg=8, cap1=True)
        tang = (-s, c, 0)
        ring = []
        for j in range(16):
            ph = 2 * math.pi * j / 16
            ring.append((8 + 8.55 * c + tang[0] * 1.6 * math.cos(ph), 8 + 8.55 * s + tang[1] * 1.6 * math.cos(ph),
                         10.7 + 1.6 * math.sin(ph)))
        m.sweep(ring, 0.42, "brass", seg=6, closed=True)
    # Носик-жёлоб на север (в Blender это +Y).
    sec = [(-math.sin(a), math.cos(a)) for a in np.linspace(0, math.pi, 7)] + \
          [(-0.55 * math.sin(a), 0.55 * math.cos(a)) for a in np.linspace(math.pi, 0, 7)]
    m.sweep([(8, 8 + 6.6, 14.9), (8, 8 + 8.6, 14.6), (8, 8 + 9.8, 14.1)], [1.7, 1.45, 1.3], "brass", section=sec, cap1=True)
    for key, (h, r) in LEVELS.items():
        m.disc(key, (8, 8), r, h, "content")
    return m


def decorate(m, maps, img, ids):
    """Руны на боках (север и юг) поверх железа: выгравированный знак, середина светлее."""
    iron = m.materials.index("iron")
    pos = maps["position"][..., :3]
    th = np.arctan2(pos[..., 1] - 0.5, pos[..., 0] - 0.5)
    r = np.hypot(pos[..., 0] - 0.5, pos[..., 1] - 0.5)
    rune = ab.PALETTES["rune"]
    for t0 in (math.pi / 2, -math.pi / 2):
        d = np.angle(np.exp(1j * (th - t0)))
        gx = np.round(d * r * ab.PX_PER_BLOCK + 4).astype(int)
        gy = np.round((8.9 / 16 - pos[..., 2]) * ab.PX_PER_BLOCK + 4).astype(int)
        ok = (ids == iron) & (r > 7.0 / 16) & (gx >= 0) & (gx < 9) & (gy >= 0) & (gy < 9)
        for y, x in zip(*np.nonzero(ok)):
            if GLYPH[gy[y, x]][gx[y, x]] == "#":
                centre = abs(gx[y, x] - 4) + abs(gy[y, x] - 4) <= 1
                img[y, x, :3] = ab.rgb(rune[2] if centre else rune[1])


STYLES = {
    "iron": dict(pal="iron", base=3.3, ao=3.5, top=0.5, edge=1.2, dents=1.4, noise=0.9),
    "leg": dict(pal="iron", base=3.0, ao=2.5, top=0.7, edge=1.0, dents=0.8, noise=0.8),
    "brass": dict(pal="brass", base=3.0, ao=3.0, top=0.9, edge=1.6, dents=0.6, noise=0.7),
    "inner": dict(pal="iron", base=2.5, ao=1.6, top=0.5, edge=0.4, dents=0.9, noise=0.6),
    "rivet": dict(pal="brass", base=4.0, ao=1.0, top=0.8, edge=0.8, dents=0.0, noise=0.5),
}


def run():
    m = build()
    size = m.pack()
    m.to_object()
    maps = ab.bake(m)
    img = ab.paint(m, maps, STYLES, decorate)
    tex = ab.RES / "textures" / "block" / "crucible_obj.png"
    ab.save_png(img, tex)
    body = "arcanum:block/crucible_obj"
    ab.export(m, {"crucible": [], "crucible_level1": ["l1"], "crucible_level2": ["l2"], "crucible_full": ["l3"]},
              {"particle": "arcanum:block/crucible_side", "iron": body, "brass": body, "inner": body, "leg": body, "rivet": body,
               "content": "minecraft:block/water_still"},
              mtl_extra={"content": ["neoforge_TintIndex 0"]})
    ab.preview(m, tex)
    return f"crucible: {len(m.bm.faces)} граней, текстура {size[0]}×{size[1]}"
