"""Рунический верстак в два блока (п. 4.44): x 0…32 (главная половина 0…16), y 0…16 (+y — фасад, север), z вверх.
Тяжёлая столешница на толстых брусках с фасками и латунными башмаками, нижняя полка с рунными камнями,
кожаный коврик со светящимся рунным кругом точно на стыке половин, у задней кромки — стойка с резцами,
рунный камень и кристалл; на боковой половине — тиски с винтом и рукоятью, свиток, чернильница с пером."""
import math

import numpy as np

import arcanum_blender as ab

WOOD = [0x1C1109, 0x2A190E, 0x3A2414, 0x4B311C, 0x5E3F25, 0x744F2F]
LEATHER = [0x24101A, 0x3A1C24, 0x4E262E, 0x62323A, 0x784048, 0x8E5058]
PARCH = [0x7A6646, 0x9E8A62, 0xC2AE84, 0xDCCCA4, 0xEDE2C4, 0xF8F2E0]
INK = [0x0A0A14, 0x141828, 0x20263C, 0x2E3650, 0x404A68, 0x58648A]
STONE = [0x1B1921, 0x292630, 0x383442, 0x494453, 0x5C5667, 0x716A7E]


def post(m, x, y):
    m.box((x - 1.6, y - 1.6, 1.0), (x + 1.6, y + 1.6, 11.2), "leg", bevel=0.5, seg=2)
    m.box((x - 1.9, y - 1.9, 0.0), (x + 1.9, y + 1.9, 1.2), "brass", bevel=0.3)
    m.box((x - 1.75, y - 1.75, 9.6), (x + 1.75, y + 1.75, 10.2), "brass", bevel=0.15)


def build():
    m = ab.Model("runic_workbench", seed=31)
    m.box((0.3, 0.4, 11.0), (31.7, 15.6, 15.0), "wood", bevel=0.7, seg=2)
    m.box((0.1, 0.2, 13.4), (31.9, 15.8, 13.9), "brass", bevel=0.15)
    m.box((3.0, 3.0, 15.0), (29.0, 13.0, 15.25), "mat", bevel=0.1)
    for (x, y) in ((2.4, 2.4), (29.6, 2.4), (2.4, 13.6), (29.6, 13.6)):
        post(m, x, y)
    m.box((2.6, 3.2, 3.0), (29.4, 12.8, 4.0), "planks", bevel=0.25)
    for i, x in enumerate((6.0, 9.5, 13.0, 21.0, 24.5)):
        m.box((x, 5.0 + (i % 2) * 2.5, 4.0), (x + 2.2, 7.0 + (i % 2) * 2.5, 5.4 + (i % 3) * 0.4), "runestone", bevel=0.4,
              rot=("z", 12 * (i - 2), (x + 1.1, 6.0, 4.5)))
    # Задняя кромка главной половины: стойка с резцами, рунный камень, кристалл.
    m.box((1.5, 0.6, 15.0), (14.5, 2.4, 16.4), "planks", bevel=0.3)
    for i, x in enumerate((3.0, 5.2, 7.4, 9.6, 11.8)):
        h = 18.2 + (i % 2) * 0.9
        m.lathe([(0, 15.6), (0.42, 15.6), (0.42, h - 1.6), (0.55, h - 1.4), (0.55, h - 0.9), (0.3, h - 0.7), (0.0, h)],
                ["handle"] * 3 + ["iron"] * 3, seg=8, origin=(x, 1.5, 0))
    m.box((3.0, 4.0, 15.25), (5.8, 6.8, 16.4), "runestone", bevel=0.45)
    m.lathe([(0, 15.25), (1.2, 15.25), (1.2, 15.7), (0.6, 15.9)], "brass", seg=10, origin=(8.0, 5.0, 0))
    m.lathe([(0, 15.8), (0.75, 16.8), (0, 18.6)], "crystal", seg=6, origin=(8.0, 5.0, 0))
    # Тиски на фасаде боковой половины.
    m.box((23.6, 13.0, 15.0), (29.2, 16.4, 16.0), "iron", bevel=0.3)
    m.box((24.0, 13.2, 16.0), (25.2, 16.2, 18.4), "iron", bevel=0.3)
    m.box((27.6, 13.2, 16.0), (28.8, 16.2, 18.4), "iron", bevel=0.3)
    m.sweep([(28.8, 14.7, 17.2), (31.0, 14.7, 17.2)], 0.38, "iron", seg=8, cap1=True)
    m.sweep([(30.9, 13.0, 17.2), (30.9, 16.6, 17.2)], 0.22, "brass", seg=6, cap0=True, cap1=True)
    for y in (12.8, 16.8):
        m.dome((30.9, y, 17.2), (0, 1 if y > 15 else -1, 0), 0.42, 0.42, "brass", seg=8, rings=2)
    # Свиток, чернильница, перо.
    m.sweep([(17.5, 8.5, 15.75), (23.5, 8.5, 15.75)], 0.5, "scroll", seg=10, cap0=True, cap1=True)
    m.box((17.6, 9.0, 15.25), (23.4, 13.2, 15.4), "scroll", bevel=0.05)
    m.lathe([(0, 15.25), (1.3, 15.25), (1.4, 15.6), (1.4, 16.4), (1.0, 16.8), (0.65, 16.9), (0.7, 17.3), (0.5, 17.4), (0, 17.3)],
            "ink", seg=12, origin=(20.0, 4.0, 0))
    feather = [(-1, 0), (0, -0.15), (1, 0), (0, 0.15)]
    m.sweep([(20.0, 4.0, 16.6), (20.7, 4.6, 18.4), (21.7, 5.4, 20.0), (22.9, 6.0, 21.0)],
            [(0.18, 0.12), (0.85, 0.12), (1.0, 0.12), (0.35, 0.1)], "quill", section=feather, up=(0, 0, 1), cap1=True)
    return m


def decorate(m, maps, img, ids):
    """Рунный круг на коврике — центр на стыке половин (x = 16): два кольца, лучи и знаки, светлая прошивка."""
    pos = maps["position"][..., :3] * 16
    mat = m.materials.index("mat")
    rune = ab.PALETTES["rune"]
    for y, x in zip(*np.nonzero(ids == mat)):
        px, py = pos[y, x, 0], pos[y, x, 1]
        d = math.hypot(px - 16, py - 8)
        a = math.atan2(py - 8, px - 16)
        ring = abs(d - 4.4) < 0.28 or abs(d - 2.6) < 0.2
        ray = 2.6 < d < 4.4 and abs(math.sin(a * 3)) < 0.06 * 4 / d
        dots = abs(d - 3.5) < 0.3 and abs(math.sin(a * 6 + 0.5)) < 0.1
        if ring or ray:
            img[y, x, :3] = ab.rgb(rune[3] if ring else rune[2])
        elif dots:
            img[y, x, :3] = ab.rgb(rune[4])
        elif (abs(px - 3.4) < 0.2 or abs(px - 28.6) < 0.2 or abs(py - 3.4) < 0.2 or abs(py - 12.6) < 0.2) and int(px * 2 + py * 2) % 2 == 0:
            img[y, x, :3] = (0xB8, 0x9A, 0x7A)


STYLES = {
    "wood": dict(pal=WOOD, base=3.0, ao=2.6, top=0.5, edge=1.2, dents=0.7, noise=0.7, grain=(0, 5, 0.9)),
    "planks": dict(pal=WOOD, base=3.2, ao=2.4, top=0.5, edge=1.2, dents=0.5, noise=0.7, grain=(0, 7, 0.8)),
    "leg": dict(pal=WOOD, base=2.8, ao=2.2, top=0.5, edge=1.2, dents=0.4, noise=0.6, grain=(2, 4, 0.7)),
    "mat": dict(pal=LEATHER, base=2.8, ao=1.8, top=0.3, edge=0.5, dents=1.0, noise=0.9),
    "brass": dict(pal="brass", base=2.8, ao=2.6, top=0.7, edge=1.3, dents=0.4, noise=0.6, spec=0.6),
    "iron": dict(pal="iron", base=3.2, ao=2.4, top=0.7, edge=1.4, dents=0.8, noise=0.8, spec=0.8),
    "handle": dict(pal=WOOD, base=3.6, ao=1.6, top=0.5, edge=0.8, dents=0.2, noise=0.5, grain=(2, 20, 0.6)),
    "runestone": dict(pal=STONE, base=3.0, ao=2.0, top=0.7, edge=1.3, dents=1.2, noise=1.0),
    "crystal": dict(pal="rune", base=1.7, ao=0.6, top=0.6, edge=1.2, dents=0.0, noise=0.5, spec=1.2),
    "scroll": dict(pal=PARCH, base=3.5, ao=1.6, top=0.4, edge=0.5, dents=0.6, noise=0.8),
    "ink": dict(pal=INK, base=2.6, ao=1.4, top=0.8, edge=1.2, dents=0.0, noise=0.4, spec=2.0),
    "quill": dict(pal=PARCH, base=4.2, ao=0.8, top=0.4, edge=0.2, dents=0.0, noise=0.6, grain=(2, 40, 0.6)),
}


def run():
    import research_table
    m = build()
    size = m.pack()
    m.to_object()
    maps = ab.bake(m)
    img = ab.paint(m, maps, STYLES, decorate)
    ab.save_png(img, ab.RES / "textures" / "block" / "runic_workbench_obj.png")
    body = "arcanum:block/runic_workbench_obj"
    tex = {k: body for k in m.materials}
    tex["particle"] = "arcanum:block/dark_planks"
    ab.preview(m, ab.RES / "textures" / "block" / "runic_workbench_obj.png", angles=((35, -30), (35, 210)))
    ab.export_wide(m, "runic_workbench", "runic_workbench_side", tex, research_table.DISPLAY)
    return f"runic_workbench: {len(m.bm.faces)} граней, текстура {size[0]}×{size[1]}"
