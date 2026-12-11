"""Банка эссенций (п. 4.44): толстостенная колба вращения (пузатое тело, плечо, горлышко с губой), пробка,
латунное донце и воротник, две проволочные скобы крест-накрест через пробку, этикетка по телу колбы.
Жидкость — объём по форме колбы до уровня заполнения (девять вариантов), белая текстура с оттенком эссенции."""
import math

import bmesh
import numpy as np
from mathutils import Vector

import arcanum_blender as ab

OUTER = [(0, 0.0), (4.6, 0.0), (5.4, 0.6), (5.9, 2.0), (6.0, 4.0), (5.8, 6.5), (5.2, 8.2), (4.2, 9.3), (3.2, 10.0),
         (2.9, 10.6), (2.9, 12.0), (3.5, 12.3), (3.6, 12.9), (3.0, 13.1)]
INNER = [(2.5, 12.9), (2.4, 10.6), (2.7, 10.0), (3.8, 9.2), (4.8, 8.1), (5.4, 6.4), (5.55, 4.0), (5.4, 2.1), (4.8, 1.0),
         (0, 0.8)]
CORK = [(2.25, 10.9), (2.4, 12.8), (2.95, 13.05), (3.15, 13.7), (3.05, 14.6), (2.6, 14.95), (0, 15.05)]
BASE = [(4.9, 0.0), (5.7, 0.0), (6.2, 0.35), (6.3, 1.0), (6.0, 1.45), (5.6, 1.55)]

GLASS = [0x5E7884, 0x86A2AE, 0xAAC4CE, 0xCCE0E8, 0xE8F4F8, 0xFFFFFF]
LIQUID = [0xB8B8B8, 0xCACACA, 0xDADADA, 0xE8E8E8, 0xF4F4F4, 0xFFFFFF]
CORKP = [0x4A321C, 0x6A4A2A, 0x8A6640, 0xA8825A, 0xC09A70, 0xD8B888]
PARCHP = [0x7A6646, 0x9E8A62, 0xC2AE84, 0xDCCCA4, 0xEDE2C4, 0xF8F2E0]
GLYPH = ["...#...",
         "..#.#..",
         ".#...#.",
         "#..#..#",
         ".#...#.",
         "..#.#..",
         "...#..."]


def inner_r(y):
    pts = sorted((h, r) for r, h in INNER if r > 0)
    if y <= pts[0][0]:
        return pts[0][1]
    for (h0, r0), (h1, r1) in zip(pts, pts[1:]):
        if h0 <= y <= h1:
            return r0 + (r1 - r0) * (y - h0) / (h1 - h0)
    return pts[-1][1]


def liquid_mesh(h, seg=24):
    """Объём жидкости до высоты h: стенка по внутреннему профилю стекла (с зазором), донышко и зеркало сверху."""
    ys = [0.95] + [y for y in (2.1, 4.0, 6.4, 8.1, 9.2, 10.0) if y < h - 0.05] + [h]
    prof = [(0, 0.95)] + [(inner_r(y) - 0.18, y) for y in ys] + [(0, h)]
    bm = bmesh.new()
    uvl = bm.loops.layers.uv.new("UVMap")
    rings = []
    for (r, y) in prof:
        if r <= 1e-6:
            rings.append([bm.verts.new(Vector((8, 8, y)) * ab.U)])
        else:
            rings.append([bm.verts.new(Vector((8 + r * math.cos(2 * math.pi * k / seg), 8 + r * math.sin(2 * math.pi * k / seg), y)) * ab.U)
                          for k in range(seg)])
    for i in range(len(rings) - 1):
        A, B = rings[i], rings[i + 1]
        for k in range(seg):
            k1 = (k + 1) % seg
            if len(A) == 1:
                vs = [A[0], B[k1], B[k]]
            elif len(B) == 1:
                vs = [A[k], A[k1], B[0]]
            else:
                vs = [A[k], A[k1], B[k1], B[k]]
            f = bm.faces.new(vs)
            for loop in f.loops:
                p = loop.vert.co / ab.U
                if len(A) == 1 or len(B) == 1:
                    loop[uvl].uv = ((p.x - 2) / 12, (p.y - 2) / 12)
                else:
                    a = (math.atan2(p.y - 8, p.x - 8) / (2 * math.pi)) % 1.0
                    loop[uvl].uv = (min(0.999, a if not (k1 == 0 and a < 0.5) else 0.999), min(1.0, p.z / 12))
    return bm


def build():
    m = ab.Model("essence_jar", seed=11)
    m.lathe(OUTER + INNER, ["glass"] * (len(OUTER) + len(INNER) - 1), seg=24)
    m.lathe(CORK, "cork", seg=16)
    m.lathe(BASE, "brass", seg=24)
    # Воротник на горлышке и проволочные скобы через пробку.
    m.sweep([(8 + 3.15 * math.cos(2 * math.pi * k / 16), 8 + 3.15 * math.sin(2 * math.pi * k / 16), 11.2) for k in range(16)],
            0.38, "brass", seg=6, closed=True)
    for ang in (0.0, math.pi / 2):
        c, s = math.cos(ang), math.sin(ang)
        path = []
        for k in range(9):
            t = math.pi * k / 8
            r = 3.25 * math.cos(t)
            path.append((8 + r * c, 8 + r * s, 11.25 + 4.05 * math.sin(t)))
        m.sweep(path, 0.2, "wire", seg=5)
    # Этикетка по телу колбы на север (в Blender это +Y), с изнанкой.
    lab = [(5.98, 2.6), (6.08, 4.0), (5.95, 6.0)]
    m.lathe(lab, "label", seg=10, arc=0.27, phase=math.pi / 2 - 0.27 * math.pi)
    m.lathe([(r - 0.05, h) for r, h in reversed(lab)], "label", seg=10, arc=0.27, phase=math.pi / 2 - 0.27 * math.pi)
    for fill in range(1, 9):
        m.extra[f"l{fill}"] = (liquid_mesh(0.9 + 8.5 * fill / 8), "liquid")
    return m


def decorate(m, maps, img, ids):
    """Знак на этикетке чернилами и тонкая рамка; вертикальный блик на стекле."""
    lab = m.materials.index("label")
    glass = m.materials.index("glass")
    pos = maps["position"][..., :3]
    th = np.arctan2(pos[..., 1] - 0.5, pos[..., 0] - 0.5)
    d = np.angle(np.exp(1j * (th - math.pi / 2)))
    r = np.hypot(pos[..., 0] - 0.5, pos[..., 1] - 0.5)
    gx = np.round(d * r * ab.PX_PER_BLOCK + 3).astype(int)
    gy = np.round((4.35 / 16 - pos[..., 2]) * ab.PX_PER_BLOCK + 3).astype(int)
    for y, x in zip(*np.nonzero(ids == lab)):
        u, v = gx[y, x], gy[y, x]
        if 0 <= u < 7 and 0 <= v < 7 and GLYPH[v][u] == "#":
            img[y, x, :3] = (0x3B, 0x2F, 0x20)
        edge = abs(pos[y, x, 2] - 2.75 / 16) < 0.6 / 32 or abs(pos[y, x, 2] - 5.85 / 16) < 0.6 / 32
        if edge:
            img[y, x, :3] = (0x9E, 0x8A, 0x62)
    gleam = (ids == glass) & (np.abs(np.angle(np.exp(1j * (th - 2.2)))) < 0.16) & (r > 5.0 / 16)
    img[gleam, :3] = (0xF4, 0xFA, 0xFC)
    img[gleam, 3] = 190


STYLES = {
    "glass": dict(pal=GLASS, base=3.0, ao=1.2, top=0.6, edge=1.5, dents=0.3, noise=0.4, alpha=78, alpha_step=26, spec=2.0),
    "cork": dict(pal=CORKP, base=3.0, ao=2.0, top=0.7, edge=0.8, dents=1.2, noise=1.2),
    "brass": dict(pal="brass", base=3.0, ao=2.5, top=0.9, edge=1.6, dents=0.4, noise=0.6, spec=1.0),
    "wire": dict(pal="brass", base=3.4, ao=1.0, top=0.9, edge=0.6, dents=0.0, noise=0.4),
    "label": dict(pal=PARCHP, base=3.3, ao=1.5, top=0.4, edge=0.3, dents=0.6, noise=0.8),
}


def run():
    m = build()
    size = m.pack()
    m.to_object()
    maps = ab.bake(m)
    img = ab.paint(m, maps, STYLES, decorate)
    ab.save_png(img, ab.RES / "textures" / "block" / "essence_jar_obj.png")
    body = "arcanum:block/essence_jar_obj"
    tex = {"particle": "arcanum:block/essence_jar_glass", "glass": body, "cork": body, "brass": body, "wire": body, "label": body,
           "liquid": "arcanum:block/essence_jar_liquid"}
    ab.export(m, {f"essence_jar_{k}": ([f"l{k}"] if k else []) for k in range(9)}, tex,
              mtl_extra={"liquid": ["neoforge_TintIndex 0"]}, loader_opts={"render_type": "minecraft:translucent"})
    ab.preview(m, ab.RES / "textures" / "block" / "essence_jar_obj.png")
    return f"essence_jar: {len(m.bm.faces)} граней, текстура {size[0]}×{size[1]}"
