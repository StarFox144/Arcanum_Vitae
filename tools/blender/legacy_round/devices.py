"""Устройства из Blender (п. 4.44): дистиллятор, фильтр-колонна (чистая и забитая), Эфирная лампа, ауральная стойка,
пьедестал алтаря, Фокус-кузня, тотем-поглотитель (пустой и полный), оберег чистоты, шесть кластеров Шардита.
Блок — 0…16, +Y — фасад (север), Z — вверх. У каждого устройства своя запечённая текстура."""
import math
import random

import numpy as np

import arcanum_blender as ab

PALE = [0x5E5A66, 0x7A7584, 0x96909E, 0xB2ACB8, 0xCCC7D0, 0xE4E0E6]
BRICK = [0x2A1210, 0x4A2018, 0x6A2E20, 0x8A402C, 0xA65438, 0xC06A48]
COPPER = [0x3A1A0C, 0x6A3418, 0x9A5028, 0xC0703A, 0xDC9058, 0xF0B880]
FIRE = [0xC84010, 0xE87020, 0xF8A030, 0xFFD060, 0xFFF0A0, 0xFFFFE0]
GLASS = [0x5E7884, 0x86A2AE, 0xAAC4CE, 0xCCE0E8, 0xE8F4F8, 0xFFFFFF]
ETHER = [0x0A3A4A, 0x14607A, 0x2090A8, 0x40C0D0, 0x80E4EC, 0xD0FAFF]
WOOD = [0x1C1109, 0x2A190E, 0x3A2414, 0x4B311C, 0x5E3F25, 0x744F2F]
BONE = [0x5A5040, 0x7E725C, 0xA49678, 0xC8BA98, 0xE2D6B8, 0xF6EEDA]
DARK = [0x050304, 0x0C0808, 0x140E0E, 0x1E1616, 0x2A2020, 0x382C2C]
SAND = [0x6A5634, 0x8E7648, 0xB09460, 0xCCB07C, 0xE2C89A, 0xF4E0BC]
CHAR = [0x08080A, 0x121214, 0x1C1C20, 0x28282E, 0x36363E, 0x484852]
WOOL = [0x8A8680, 0xA8A49C, 0xC4C0B8, 0xDCD8D0, 0xEEEAE4, 0xFCFAF6]
SLUDGE = [0x140A18, 0x22122A, 0x341C40, 0x4A2858, 0x603872, 0x7A4A90]
DIAL = [0x8A8070, 0xB0A690, 0xD0C8B0, 0xE6E0CC, 0xF4F0E2, 0xFFFFFF]
SHARDS = {
    "aqua": [0x0A2A4A, 0x14487A, 0x2070B0, 0x40A0E0, 0x80D0F8, 0xD0F0FF],
    "ignis": [0x4A0E04, 0x8A2008, 0xC8400C, 0xF07020, 0xFFA850, 0xFFE0A0],
    "terra": [0x1A2A0A, 0x2E4A12, 0x4A6E1E, 0x6E9430, 0x98BC50, 0xD0E890],
    "ventus": [0x3A4A2A, 0x5E7246, 0x8AA068, 0xB4C890, 0xD8E8B8, 0xF4FCE8],
    "ordo": [0x4A4030, 0x7A6A4A, 0xAA9A70, 0xD4C8A0, 0xF0E8CC, 0xFFFFF4],
    "chaos": [0x2A0A2A, 0x4A124A, 0x701E6E, 0x9A3496, 0xC458BE, 0xEC98E8],
}


def ring_path(cx, cy, z, r, n=14):
    return [(cx + r * math.cos(2 * math.pi * k / n), cy + r * math.sin(2 * math.pi * k / n), z) for k in range(n)]


def distiller(m):
    m.box((1, 1, 0), (15, 15, 6.2), "brick", bevel=0.5)
    m.box((4.5, 14.85, 0.8), (11.5, 15.4, 4.8), "iron", bevel=0.3)
    m.box((5.2, 15.3, 1.4), (10.8, 15.45, 4.2), "fire")
    for x in (6.0, 7.4, 8.8, 10.2):
        m.box((x - 0.25, 15.35, 1.3), (x + 0.25, 15.65, 4.3), "iron")
    m.lathe([(0, 6.2), (5.8, 6.2), (6.6, 6.9), (7.0, 8.8), (6.8, 11.2), (5.6, 12.8), (3.4, 13.7), (2.6, 14.3), (2.7, 15.0),
             (2.2, 15.3), (0, 15.3)], "copper", seg=20)
    for z in (7.6, 10.6):
        m.lathe([(6.9, z), (7.3, z + 0.2), (7.3, z + 1.0), (6.95, z + 1.2)], "brass", seg=20)
        for k in range(10):
            a = 2 * math.pi * (k + 0.5) / 10
            m.dome((8 + 7.3 * math.cos(a), 8 + 7.3 * math.sin(a), z + 0.6), (math.cos(a), math.sin(a), 0), 0.3, 0.25, "brass", seg=6, rings=2)
    m.lathe([(0, 0), (1.6, 0), (1.7, 0.5), (1.4, 0.75), (0, 0.8)], "brass", seg=12, origin=(8, 14.8, 10.0), axis=(0, 1, 0))
    m.lathe([(0, 0.78), (1.3, 0.78)], "dial", seg=12, origin=(8, 14.8, 10.0), axis=(0, 1, 0))
    m.sweep([(8, 8, 14.6), (8, 8, 15.7), (10.5, 8, 16.2), (13.4, 8, 15.4), (14.8, 8, 13.2), (14.9, 8, 9.0), (14.9, 8, 6.4)], 0.6,
            "copper", seg=8, cap1=True)
    m.lathe([(0.6, -0.4), (0.95, -0.25), (0.95, 0.25), (0.6, 0.4)], "brass", seg=10, origin=(14.9, 8, 9.5))


def filter_column(m, clogged=False):
    m.lathe([(0, 0), (6.6, 0), (7.0, 0.6), (6.8, 1.8), (5.9, 2.3), (5.6, 2.6), (0, 2.6)], "brass", seg=20)
    m.lathe([(0, 13.4), (5.6, 13.4), (5.9, 13.7), (6.8, 14.2), (7.0, 15.4), (6.6, 16), (0, 16)], "brass", seg=20)
    m.lathe([(5.3, 2.6), (5.3, 13.4), (4.9, 13.4), (4.9, 2.6)], "glass", seg=20)
    layers = [(2.6, 5.4, "sludge" if clogged else "sand"), (5.4, 7.6, "char"), (7.6, 9.0, "sludge" if clogged else "wool"),
              (9.0, 12.4, "char" if clogged else "sand")]
    for z0, z1, mat in layers:
        m.lathe([(0, z0), (4.85, z0), (4.85, z1), (0, z1)], mat, seg=20)
    for k in range(4):
        a = math.pi / 4 + k * math.pi / 2
        x, y = 8 + 6.3 * math.cos(a), 8 + 6.3 * math.sin(a)
        m.sweep([(x, y, 2.0), (x, y, 14.0)], 0.45, "brass", seg=8)


def ether_lamp(m):
    m.lathe([(0, 0), (4.5, 0), (4.8, 0.6), (4.2, 1.2), (2.6, 1.8), (2.4, 3.0), (3.4, 3.4), (3.6, 4.0), (0, 4.0)], "iron", seg=16)
    m.lathe([(3.0, 4.0), (3.0, 12.0), (2.8, 12.0), (2.8, 4.0)], "glass", seg=8, phase=math.pi / 8)
    for k in range(4):
        a = math.pi / 4 + k * math.pi / 2
        x, y = 8 + 3.15 * math.cos(a), 8 + 3.15 * math.sin(a)
        m.sweep([(x, y, 3.8), (x, y, 12.2)], 0.38, "brass", seg=6)
    m.lathe([(0, 5.0), (1.3, 7.5), (0, 11.2)], "crystal", seg=6)
    m.lathe([(0, 12.0), (4.0, 12.0), (4.2, 12.5), (3.0, 13.6), (1.2, 14.4), (0.9, 15.0), (0, 15.2)], "brass", seg=16)
    m.sweep([(8 + 0.9 * math.cos(a), 8, 15.85 + 0.9 * math.sin(a)) for a in np.linspace(0, 2 * math.pi, 11)[:-1]], 0.24, "iron",
            seg=5, closed=True, up=(0, 1, 0))


def aural_stand(m):
    m.lathe([(0, 0), (6.0, 0), (6.2, 1.0), (5.2, 1.6), (3.4, 2.4), (2.8, 3.0), (2.6, 7.5), (3.2, 8.0), (4.6, 8.6), (0, 8.6)], "stone",
            seg=16)
    m.lathe([(2.55, 5.0), (3.0, 5.2), (3.0, 6.0), (2.55, 6.2)], "brass", seg=16)
    m.lathe([(0, 8.6), (4.6, 8.6), (5.6, 9.4), (6.2, 10.6), (5.8, 10.9), (5.0, 10.0), (0, 9.8)], "brass", seg=16)
    for k in range(6):
        a = 2 * math.pi * k / 6
        c, s = math.cos(a), math.sin(a)
        m.lathe([(0, 0), (0.7, 1.1), (0.55, 2.4), (0, 3.6)], "crystal", seg=4, origin=(8 + 5.6 * c, 8 + 5.6 * s, 10.2),
                axis=(c * 0.35, s * 0.35, 1.0))


def altar_pedestal(m):
    prof = [(0, 0), (6.4, 0), (6.6, 1.2), (5.6, 1.8), (4.4, 2.4), (3.6, 3.0), (3.4, 8.6), (4.2, 9.2), (5.6, 10.0), (0, 10.0)]
    m.lathe(prof, "stone", seg=12, phase=math.pi / 12)
    m.lathe([(3.35, 5.4), (3.9, 5.6), (3.9, 6.6), (3.35, 6.8)], "brass", seg=12, phase=math.pi / 12)
    m.box((2.0, 2.0, 10.0), (14.0, 14.0, 12.0), "stone", bevel=0.6)
    m.box((1.8, 1.8, 10.6), (14.2, 14.2, 11.1), "brass", bevel=0.15)


def focus_forge(m):
    m.box((2, 3, 0), (14, 13, 2), "iron", bevel=0.4)
    m.box((4.5, 5, 2), (11.5, 11, 7), "iron", bevel=0.6)
    m.box((1.2, 3.6, 7), (14.0, 12.4, 10), "iron", bevel=0.8)
    m.sweep([(13.6, 8, 8.6), (14.8, 8, 8.7), (15.8, 8, 9.0)], [(1.4, 1.2), (1.0, 0.9), (0.15, 0.15)], "iron",
            section=[(1, 1), (-1, 1), (-1, -1), (1, -1)], up=(0, 0, 1), cap1=True)
    m.lathe([(1.6, 9.9), (2.2, 10.0), (2.2, 10.6), (1.6, 10.7), (0, 10.4)], "brass", seg=14)
    m.sweep([(3.0, 4.6, 9.8), (3.0, 4.6, 13.6), (4.2, 5.8, 14.8), (6.2, 7.2, 14.8)], 0.32, "brass", seg=6, cap1=True)
    m.lathe([(0, -0.35), (1.7, 0.0), (0, 0.35)], "crystal", seg=12, origin=(7.6, 7.6, 14.6))
    m.lathe([(1.6, -0.25), (1.95, -0.1), (1.95, 0.1), (1.6, 0.25)], "brass", seg=12, origin=(7.6, 7.6, 14.6))


def absorber_totem(m, full=False):
    m.lathe([(0, 0), (4.6, 0), (4.9, 1.0), (4.6, 3.0), (4.8, 8.0), (4.4, 12.0), (4.6, 13.0), (3.8, 13.6), (0, 13.8)], "wood", seg=12)
    for z in (1.4, 12.2):
        m.lathe([(4.6, z), (5.0, z + 0.2), (5.0, z + 0.9), (4.6, z + 1.1)], "brass", seg=12)
    m.box((3.6, 11.9, 9.2), (12.4, 13.3, 10.2), "wood", bevel=0.4)
    for x in (6.0, 10.0):
        m.dome((x, 12.75, 8.0), (0, 1, 0), 0.85, 0.5, "eyes", seg=8, rings=2)
    m.box((7.3, 12.4, 5.6), (8.7, 13.6, 8.2), "wood", bevel=0.3)
    m.box((5.8, 12.55, 3.4), (10.2, 12.95, 4.4), "dark", bevel=0.1)
    for sign in (-1, 1):
        path = [(8 + sign * 3.4, 8, 12.6), (8 + sign * 5.0, 8, 13.6), (8 + sign * 6.2, 8, 15.0), (8 + sign * 6.6, 8, 16.6)]
        m.sweep(path, [0.95, 0.7, 0.45, 0.12], "horn", seg=8, cap1=True)


def purity_ward(m):
    m.box((2, 2, 0), (14, 14, 2), "stone", bevel=0.5)
    m.sweep([(8, 8, 2), (8, 8, 13.5)], [(4.0, 4.0), (2.9, 2.9)], "stone", section=[(1, 1), (-1, 1), (-1, -1), (1, -1)], up=(1, 0, 0),
            cap1=True)
    m.lathe([(0, 13.4), (4.2, 13.4), (0, 16.0)], "brass", seg=4, phase=math.pi / 4)
    for (dx, dy, nx, ny) in ((0, 1, 0, 1), (0, -1, 0, -1), (1, 0, 1, 0), (-1, 0, -1, 0)):
        for z0, z1, w in ((3.5, 7.5, 0.75), (8.0, 12.5, 0.6)):
            r0 = 4.0 - (4.0 - 2.9) * (z0 - 2) / 11.5 + 0.05
            r1 = 4.0 - (4.0 - 2.9) * (z1 - 2) / 11.5 + 0.05
            lo = (8 + dx * min(r0, r1) - abs(dy) * w - 0.2 * abs(dx), 8 + dy * min(r0, r1) - abs(dx) * w - 0.2 * abs(dy), z0)
            hi = (8 + dx * max(r0, r1) + abs(dy) * w + 0.2 * abs(dx), 8 + dy * max(r0, r1) + abs(dx) * w + 0.2 * abs(dy), z1)
            m.box(tuple(min(a, b) for a, b in zip(lo, hi)), tuple(max(a, b) for a, b in zip(lo, hi)), "ward", bevel=0.15)


def cluster(m, seed=1):
    rnd = random.Random(seed)
    m.lathe([(0, 0), (4.2, 0), (3.8, 0.9), (2.4, 1.6), (0, 1.8)], "rock", seg=8)
    spots = [(8, 8, 0.8, 0, 0, 9.0, 1.7)] + [(8 + 3.2 * math.cos(a), 8 + 3.2 * math.sin(a), 0.4, math.cos(a), math.sin(a),
                                               rnd.uniform(4.0, 6.5), rnd.uniform(0.9, 1.3))
                                              for a in [2 * math.pi * k / 5 + rnd.uniform(-0.3, 0.3) for k in range(5)]]
    for (x, y, z, cx, cy, h, r) in spots:
        tilt = 0.55 if (cx or cy) else 0.0
        m.lathe([(0, 0), (r, h * 0.2), (r * 0.9, h * 0.72), (0, h)], "crystal", seg=6, origin=(x, y, z),
                axis=(cx * tilt, cy * tilt, 1.0), phase=rnd.uniform(0, 1))


def decorate(m, maps, img, ids):
    pos = maps["position"][..., :3] * 16
    if "brick" in m.materials:
        b = ids == m.materials.index("brick")
        px, py, pz = pos[..., 0], pos[..., 1], pos[..., 2]
        row = np.floor(pz / 2.0)
        u = np.where(np.abs(maps["normal"][..., 0] * 2 - 1) > 0.7, py, px)
        mortar = (np.abs(pz - (row * 2.0)) < 0.25) | (np.abs(((u + row * 2.0) % 4.0)) < 0.25)
        img[b & mortar, :3] = (0x3A, 0x34, 0x30)
    if "dial" in m.materials:
        d = ids == m.materials.index("dial")
        needle = d & (np.abs((pos[..., 0] - 8) + (pos[..., 2] - 10.0)) < 0.25) & (pos[..., 2] > 10.0)
        img[needle, :3] = (0x8A, 0x10, 0x10)
    if "stone" in m.materials and m.name == "altar_pedestal":
        s = (ids == m.materials.index("stone")) & (pos[..., 2] > 11.9)
        d = np.hypot(pos[..., 0] - 8, pos[..., 1] - 8)
        rune = ab.PALETTES["rune"]
        glyph = s & ((np.abs(d - 4.2) < 0.3) | ((d < 4.2) & (np.abs(np.abs(pos[..., 0] - 8) - np.abs(pos[..., 1] - 8)) < 0.3)))
        img[glyph, :3] = ab.rgb(rune[2])


def styles(crystal=None):
    return {
        "brick": dict(pal=BRICK, base=3.0, ao=2.2, top=0.5, edge=1.0, dents=1.0, noise=1.0),
        "iron": dict(pal="iron", base=3.2, ao=2.4, top=0.7, edge=1.5, dents=0.8, noise=0.8, spec=0.8),
        "fire": dict(pal=FIRE, base=3.5, ao=0.0, top=0.0, edge=0.0, dents=1.5, noise=1.5),
        "copper": dict(pal=COPPER, base=3.0, ao=2.4, top=0.8, edge=1.5, dents=1.0, noise=0.7, spec=1.0),
        "brass": dict(pal="brass", base=2.9, ao=2.4, top=0.8, edge=1.4, dents=0.4, noise=0.6, spec=0.8),
        "dial": dict(pal=DIAL, base=3.6, ao=0.8, top=0.2, edge=0.2, dents=0.0, noise=0.3),
        "glass": dict(pal=GLASS, base=3.0, ao=1.0, top=0.6, edge=1.5, dents=0.3, noise=0.4, alpha=80, alpha_step=26, spec=2.0),
        "sand": dict(pal=SAND, base=3.0, ao=1.6, top=0.5, edge=0.5, dents=0.6, noise=1.4),
        "char": dict(pal=CHAR, base=2.6, ao=1.4, top=0.5, edge=0.6, dents=0.8, noise=1.4),
        "wool": dict(pal=WOOL, base=3.2, ao=1.4, top=0.4, edge=0.4, dents=0.8, noise=1.0),
        "sludge": dict(pal=SLUDGE, base=2.8, ao=1.4, top=0.6, edge=0.6, dents=1.2, noise=1.2),
        "crystal": dict(pal=crystal or ETHER, base=2.8, ao=0.6, top=0.8, edge=1.4, dents=0.0, noise=0.5, spec=1.4),
        "stone": dict(pal=PALE, base=3.0, ao=2.4, top=0.6, edge=1.2, dents=0.8, noise=0.8),
        "wood": dict(pal=WOOD, base=3.0, ao=2.2, top=0.5, edge=1.0, dents=0.8, noise=0.7, grain=(2, 3, 0.9)),
        "eyes": dict(pal=DARK, base=1.5, ao=0.5, top=0.2, edge=0.3, dents=0.0, noise=0.3),
        "dark": dict(pal=DARK, base=1.0, ao=0.5, top=0.0, edge=0.0, dents=0.0, noise=0.3),
        "horn": dict(pal=BONE, base=3.2, ao=1.6, top=0.6, edge=0.8, dents=0.3, noise=0.6, grain=(2, 8, 0.5)),
        "ward": dict(pal=ETHER, base=3.6, ao=0.4, top=0.3, edge=0.6, dents=0.0, noise=0.6),
        "rock": dict(pal="stone", base=2.8, ao=2.0, top=0.6, edge=1.2, dents=1.2, noise=1.0),
    }


# имя модели → (построитель, параметры, текстура частиц, светящиеся материалы, прозрачность, палитра кристалла)
DEVICES = {
    "distiller": (distiller, {}, "arcanum:block/distiller_side", ("fire",), False, None),
    "filter_column": (filter_column, {}, "arcanum:block/filter_glass", (), True, None),
    "filter_column_clogged": (filter_column, {"clogged": True}, "arcanum:block/filter_glass", (), True, None),
    "ether_lamp": (ether_lamp, {}, "arcanum:block/crucible_brass", ("crystal",), True, None),
    "aural_stand": (aural_stand, {}, "arcanum:block/crucible_brass", (), False, None),
    "altar_pedestal": (altar_pedestal, {}, "arcanum:block/altar_pedestal_side", (), False, None),
    "focus_forge": (focus_forge, {}, "arcanum:block/focus_forge_side", (), False, None),
    "absorber_totem": (absorber_totem, {}, "arcanum:block/absorber_totem_side", (), False, None),
    "absorber_totem_full": (absorber_totem, {"full": True}, "arcanum:block/absorber_totem_side", ("eyes",), False, None),
    "purity_ward": (purity_ward, {}, "arcanum:block/purity_ward", ("ward",), False, None),
}
for _k, _pal in SHARDS.items():
    DEVICES[f"{_k}_shardite"] = (cluster, {"seed": len(_k) * 7 + ord(_k[0])}, f"arcanum:block/{_k}_shardite", (), False, _pal)


def run(only=None):
    out = []
    for name, (builder, kw, particle, glow, translucent, crystal) in DEVICES.items():
        if only and name not in only:
            continue
        ab._clear_scene()
        m = ab.Model(name, seed=sum(map(ord, name)))
        builder(m, **kw)
        size = m.pack()
        m.to_object()
        maps = ab.bake(m)
        st = styles(crystal)
        if name == "absorber_totem_full":
            st["eyes"] = dict(pal=FIRE, base=3.6, ao=0.0, top=0.2, edge=0.3, dents=0.0, noise=0.5)
        img = ab.paint(m, maps, st, decorate)
        tex_path = ab.RES / "textures" / "block" / f"{name}_obj.png"
        ab.save_png(img, tex_path)
        body = f"arcanum:block/{name}_obj"
        opts = {"emissive_ambient": bool(glow)}
        if translucent:
            opts["render_type"] = "minecraft:translucent"
        ab.export(m, {name: []}, {k: body for k in m.materials} | {"particle": particle},
                  mtl_extra={g: ["Ka 1 1 1"] for g in glow}, loader_opts=opts)
        ab.preview(m, tex_path, angles=((30, 200),))
        out.append(f"{name} {len(m.bm.faces)}/{size[0]}×{size[1]}")
    return "devices: " + ", ".join(out)
