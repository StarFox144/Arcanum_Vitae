"""Стол исследователя в два блока (п. 4.44). Модель на x 0…32 (главная половина 0…16, боковая 16…32), y 0…16
(+y — фасад, в игре север), z — вверх. Массивная столешница со скруглёнными рёбрами и кожаной вставкой,
латунные уголки, точёные ножки с латунными башмаками, проножка, тумба с двумя ящиками и кольцами-ручками;
на столе — раскрытая книга, лист с узором Плетения, кристалл на латунной подставке, стопка книг, свеча с
пламенем (светится), чернильница с пером."""
import math

import numpy as np

import arcanum_blender as ab

WOOD = [0x1C1109, 0x2A190E, 0x3A2414, 0x4B311C, 0x5E3F25, 0x744F2F]
LEATHER = [0x24100C, 0x3C1812, 0x562218, 0x6E2E20, 0x88402C, 0xA2563A]
BLUE = [0x101830, 0x1C2A4C, 0x2A3E6A, 0x3C5488, 0x546EA4, 0x7088BC]
GREEN = [0x0E1E14, 0x18301F, 0x22442C, 0x2E5A3A, 0x3E724A, 0x548C60]
PARCH = [0x7A6646, 0x9E8A62, 0xC2AE84, 0xDCCCA4, 0xEDE2C4, 0xF8F2E0]
WAX = [0x8A7A60, 0xAE9C7C, 0xCCBC9A, 0xE2D4B4, 0xF0E6CE, 0xFAF4E6]
FLAME = [0xC84010, 0xE87020, 0xF8A030, 0xFFD060, 0xFFF0A0, 0xFFFFE0]
INK = [0x0A0A14, 0x141828, 0x20263C, 0x2E3650, 0x404A68, 0x58648A]
HEX = ["..#.#.#..", ".#.#.#.#.", "#.#.#.#.#", ".#.#.#.#.", "..#.#.#.."]


def leg(m, cx, cy):
    prof = [(0, 0), (1.75, 0), (1.8, 0.7), (1.45, 1.1), (1.05, 1.6), (1.05, 2.6), (1.55, 3.6), (1.6, 4.4), (1.1, 5.4),
            (0.95, 8.0), (1.35, 8.7), (1.35, 9.3), (1.1, 9.8), (1.3, 10.4), (1.3, 12.0)]
    mats = ["brass"] * 3 + ["leg"] * (len(prof) - 4)
    m.lathe(prof, mats, seg=10, origin=(cx, cy, 0))


def book(m, lo, hi, cover, rot=None):
    """Закрытая книга: обложки, корешок и блок страниц (фасад страниц — со стороны +x)."""
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    t = 0.35
    m.box((x0, y0, z0), (x1, y1, z0 + t), cover, bevel=0.12, rot=rot)
    m.box((x0, y0, z1 - t), (x1, y1, z1), cover, bevel=0.12, rot=rot)
    m.box((x0, y0, z0), (x0 + 0.5, y1, z1), cover, bevel=0.2, rot=rot)
    m.box((x0 + 0.3, y0 + 0.25, z0 + t), (x1 - 0.25, y1 - 0.25, z1 - t), "pages", rot=rot)


def build():
    m = ab.Model("research_table", seed=21)
    # Столешница, кожаная вставка с латунными уголками.
    m.box((0.4, 0.5, 12.0), (31.6, 15.5, 14.0), "wood", bevel=0.6, seg=2)
    m.box((2.2, 2.2, 14.0), (17.5, 13.8, 14.25), "leather", bevel=0.1)
    for (x, y) in ((0.2, 0.3), (29.8, 0.3), (0.2, 13.7), (29.8, 13.7)):
        m.box((x, y, 11.8), (x + 2.0, y + 2.0, 14.25), "brass", bevel=0.25)
    # Царга и ножки, проножка.
    m.box((1.8, 14.2, 10.0), (30.2, 14.9, 12.0), "wood", bevel=0.2)
    m.box((1.8, 1.1, 10.0), (30.2, 1.8, 12.0), "wood", bevel=0.2)
    m.box((1.4, 1.8, 10.0), (2.1, 14.2, 12.0), "wood", bevel=0.2)
    for (x, y) in ((2.6, 2.6), (2.6, 13.4), (29.4, 2.6), (29.4, 13.4)):
        leg(m, x, y)
    m.box((3.4, 7.3, 2.6), (19.0, 8.7, 3.6), "leg", bevel=0.35)
    m.box((2.0, 3.6, 2.6), (3.2, 12.4, 3.4), "leg", bevel=0.3)
    # Тумба с ящиками справа (боковая половина) и кольца-ручки.
    m.box((19.0, 2.0, 3.0), (30.4, 14.4, 10.0), "wood", bevel=0.4)
    for (z0, z1) in ((3.6, 6.5), (6.9, 9.6)):
        m.box((19.7, 14.3, z0), (29.7, 14.9, z1), "drawer", bevel=0.25)
        zc = (z0 + z1) / 2
        m.box((24.1, 14.85, zc - 0.5), (25.3, 15.2, zc + 0.5), "brass", bevel=0.15)
        ring = [(24.7 + 0.9 * math.cos(a), 15.35, zc - 0.9 + 0.9 * math.sin(a) * 0.0 - 0.9 * (1 - math.cos(a)) * 0.0)
                for a in np.linspace(0, 2 * math.pi, 13)[:-1]]
        ring = [(24.7 + 0.85 * math.cos(a), 15.35, zc - 0.55 + 0.85 * math.sin(a)) for a in np.linspace(0, 2 * math.pi, 13)[:-1]]
        m.sweep(ring, 0.2, "brass", seg=5, closed=True, up=(0, 1, 0))
    # Главная половина: лист с узором, раскрытая книга, кристалл на подставке.
    m.box((3.0, 3.2, 14.25), (10.5, 9.8, 14.4), "sheet", rot=("z", -8, (6.7, 6.5, 14.3)))
    m.box((9.5, 5.0, 14.25), (16.5, 13.0, 14.6), "cover_g", bevel=0.12, rot=("z", 6, (13, 9, 14.4)))
    for side in (-1, 1):
        path = [(13.0 + side * k * 0.85, 9.0, 14.75 + 0.55 * math.sin(math.pi * k / 4) - 0.02 * k) for k in range(5)]
        m.sweep(path, (0.12, 3.7), "pages", section=[(-1, -1), (1, -1), (1, 1), (-1, 1)], up=(0, 0, 1))
    m.lathe([(0, 14.25), (1.7, 14.25), (1.7, 14.7), (1.2, 15.0), (0.7, 15.1)], "brass", seg=12, origin=(4.0, 12.0, 0))
    m.lathe([(0, 15.0), (1.0, 16.2), (0, 18.6)], "crystal", seg=6, origin=(4.0, 12.0, 0))
    # Боковая половина: стопка книг, свеча, чернильница с пером.
    book(m, (19.0, 8.6, 14.0), (25.4, 13.6, 15.5), "cover_r")
    book(m, (19.4, 9.0, 15.5), (25.0, 13.3, 16.6), "cover_b", rot=("z", -14, (22.2, 11.1, 16)))
    book(m, (19.8, 9.2, 16.6), (24.4, 12.9, 17.4), "cover_g", rot=("z", 18, (22.1, 11.0, 17)))
    m.lathe([(0, 14.0), (1.7, 14.0), (1.7, 14.4), (0.8, 14.6), (0.75, 17.3), (0.5, 17.6), (0, 17.65)], ["brass", "brass", "brass", "wax", "wax", "wax"],
            seg=12, origin=(28.2, 3.8, 0))
    m.lathe([(0, 17.5), (0.35, 17.9), (0.3, 18.7), (0, 19.6)], "flame", seg=8, origin=(28.2, 3.8, 0))
    for (dx, dz) in ((0.75, 16.6), (-0.6, 16.0)):
        m.dome((28.2 + dx, 3.8, dz), (1 if dx > 0 else -1, 0, 0), 0.35, 0.25, "wax", seg=6, rings=2)
    m.lathe([(0, 14.0), (1.5, 14.0), (1.6, 14.4), (1.6, 15.3), (1.2, 15.8), (0.75, 16.0), (0.8, 16.5), (0.55, 16.6), (0, 16.5)],
            "ink", seg=12, origin=(22.5, 4.2, 0))
    feather = [(-1, 0), (0, -0.15), (1, 0), (0, 0.15)]
    path = [(22.5, 4.2, 15.8), (22.0, 4.8, 17.6), (21.0, 5.6, 19.4), (19.8, 6.3, 20.6)]
    m.sweep(path, [(0.18, 0.12), (0.9, 0.12), (1.1, 0.12), (0.4, 0.1)], "quill", section=feather, up=(0, 0, 1), cap1=True)
    return m


def decorate(m, maps, img, ids):
    """Узор Плетения на листе (шестиугольники и три капли эссенций) и ровная прошивка кожаной вставки."""
    pos = maps["position"][..., :3] * 16
    sheet = m.materials.index("sheet")
    leather = m.materials.index("leather")
    for y, x in zip(*np.nonzero(ids == sheet)):
        px, py = pos[y, x, 0], pos[y, x, 1]
        gx, gy = int((px - 3.4) * 2), int((py - 4.0) * 2)
        if 0 <= gy < 5 * 2 and 0 <= gx < 9 * 2 and HEX[gy // 2][gx // 2] == "#" and (gx + gy) % 2 == 0:
            img[y, x, :3] = (0x6A, 0x5A, 0x40)
        for (cx, cy, col) in ((5.0, 8.3, (0xE8, 0x57, 0x2A)), (7.0, 8.6, (0x9A, 0x6C, 0xE0)), (9.0, 8.3, (0x3A, 0x8F, 0xD8))):
            if (px - cx) ** 2 + (py - cy) ** 2 < 0.35:
                img[y, x, :3] = col
    for y, x in zip(*np.nonzero(ids == leather)):
        px, py = pos[y, x, 0], pos[y, x, 1]
        if (abs(px - 2.75) < 0.2 or abs(px - 16.95) < 0.2 or abs(py - 2.75) < 0.2 or abs(py - 13.25) < 0.2) and int(px * 2 + py * 2) % 2 == 0:
            img[y, x, :3] = (0xC8, 0xA0, 0x60)


STYLES = {
    "wood": dict(pal=WOOD, base=3.0, ao=2.6, top=0.5, edge=1.2, dents=0.6, noise=0.7, grain=(0, 5, 0.9)),
    "leg": dict(pal=WOOD, base=2.8, ao=2.2, top=0.5, edge=1.2, dents=0.4, noise=0.6, grain=(2, 4, 0.7)),
    "drawer": dict(pal=WOOD, base=3.4, ao=2.0, top=0.4, edge=1.3, dents=0.4, noise=0.6, grain=(0, 6, 0.8)),
    "leather": dict(pal=LEATHER, base=3.0, ao=2.0, top=0.3, edge=0.6, dents=1.0, noise=0.9),
    "brass": dict(pal="brass", base=2.7, ao=2.6, top=0.7, edge=1.3, dents=0.4, noise=0.6, spec=0.6),
    "sheet": dict(pal=PARCH, base=3.6, ao=1.2, top=0.3, edge=0.3, dents=0.6, noise=0.7),
    "pages": dict(pal=PARCH, base=3.8, ao=1.6, top=0.4, edge=0.6, dents=0.2, noise=0.9, grain=(2, 24, 0.5)),
    "cover_r": dict(pal=LEATHER, base=3.2, ao=2.0, top=0.5, edge=1.4, dents=0.5, noise=0.7),
    "cover_b": dict(pal=BLUE, base=3.2, ao=2.0, top=0.5, edge=1.4, dents=0.5, noise=0.7),
    "cover_g": dict(pal=GREEN, base=3.2, ao=2.0, top=0.5, edge=1.4, dents=0.5, noise=0.7),
    "crystal": dict(pal="rune", base=1.7, ao=0.6, top=0.6, edge=1.2, dents=0.0, noise=0.5, spec=1.2),
    "wax": dict(pal=WAX, base=3.2, ao=1.6, top=0.6, edge=0.6, dents=0.4, noise=0.5),
    "flame": dict(pal=FLAME, base=4.0, ao=0.0, top=0.6, edge=0.0, dents=0.0, noise=0.6),
    "ink": dict(pal=INK, base=2.6, ao=1.4, top=0.8, edge=1.2, dents=0.0, noise=0.4, spec=2.0),
    "quill": dict(pal=PARCH, base=4.2, ao=0.8, top=0.4, edge=0.2, dents=0.0, noise=0.6, grain=(2, 40, 0.6)),
}

DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, -0.5, 0], "scale": [0.4, 0.4, 0.4]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.2, 0.2, 0.2]},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.35, 0.35, 0.35]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.25, 0.25, 0.25]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.25, 0.25, 0.25]},
}


def run():
    m = build()
    size = m.pack()
    m.to_object()
    maps = ab.bake(m)
    img = ab.paint(m, maps, STYLES, decorate)
    ab.save_png(img, ab.RES / "textures" / "block" / "research_table_obj.png")
    body = "arcanum:block/research_table_obj"
    tex = {k: body for k in m.materials}
    tex["particle"] = "arcanum:block/research_table_wood"
    ab.preview(m, ab.RES / "textures" / "block" / "research_table_obj.png", angles=((35, -30), (35, 210)))
    ab.export_wide(m, "research_table", "research_table_side", tex, DISPLAY, glow=("flame",))
    return f"research_table: {len(m.bm.faces)} граней, текстура {size[0]}×{size[1]}"
