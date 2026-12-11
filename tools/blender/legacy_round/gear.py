"""Оружие и инструменты из Эфирной стали и Пустотной материи (п. 4.44, вторая редакция) — детальные 3D-модели
в руке, на земле и в рамке; в GUI — прежний значок. Плотность текстуры — 64 пикселя на блок.

Разметка — как у item/handheld: ручка в левом нижнем углу, остриё в правом верхнем; плоскость предмета
вертикальная (в Blender — XZ, глубина — по Y вокруг 8). s — вдоль диагонали от (1.2, 1.2), t — поперёк
(вверх-влево), d — глубина (к зрителю).

- меч: клинок шестигранного сечения с долом, который сходит на нет к острию и к гарде; светящиеся руны в доле;
  изогнутая гарда с шарами, камень в оправе с обеих сторон; рукоять с проволочной оплёткой; гранёное навершие
  с камнем;
- кирка: обойма с накладками и заклёпками, с одной стороны клюв шестигранного сечения, с другой — тесло;
  камень в обойме; рукоять с кожаной обмоткой и проволокой, латунный наконечник;
- топор: лезвие с бородой и узкой заточенной кромкой, молоток-обух, обойма с накладками, светящийся знак на щеке;
- лопата: полотно с плечами, вогнутое, с ребром посередине; тулья с заклёпками; поперечная рукоять."""
import math

import numpy as np
from mathutils import Vector

import arcanum_blender as ab

R2 = math.sqrt(0.5)
A = Vector((R2, 0, R2))       # вдоль предмета
T = Vector((-R2, 0, R2))      # поперёк, вверх-влево
D = Vector((0, -1, 0))        # глубина (к зрителю)
OCT = [(math.cos(math.pi / 8 + k * math.pi / 4), math.sin(math.pi / 8 + k * math.pi / 4)) for k in range(8)]
HEX = [(math.cos(k * math.pi / 3), math.sin(k * math.pi / 3)) for k in range(6)]
SLAB = [(1, 0.92), (0.6, 1), (-0.6, 1), (-1, 0.92), (-1, -0.92), (-0.6, -1), (0.6, -1), (1, -0.92)]
FLAT = [(1, 1), (-1, 1), (-1, -1), (1, -1)]
ROUNDED = [(math.copysign(abs(math.cos(a)) ** 0.3, math.cos(a)), math.copysign(abs(math.sin(a)) ** 0.3, math.sin(a)))
           for a in np.linspace(0, 2 * math.pi, 13)[:-1]]

SETS = {
    "ether_steel": dict(
        metal=[0x10141E, 0x222A3C, 0x36445E, 0x506482, 0x7088A8, 0x96AECA, 0xC0D4E8, 0xEEF6FF],
        trim=[0x24160A, 0x45300F, 0x6A4A1A, 0x8E6628, 0xB08636, 0xCCA448, 0xE4C266, 0xF8E09A],
        gem=[0x08283A, 0x0E405A, 0x16607E, 0x2284A2, 0x3AA8C2, 0x64C8DC, 0x9EE4F0, 0xE0FAFF],
        rune=[0x06343A, 0x0A4E56, 0x107078, 0x1C9AA0, 0x34C4C8, 0x6CE4E4, 0xB4F8F8, 0xFFFFFF]),
    "void_matter": dict(
        metal=[0x06040C, 0x100A1C, 0x1C142E, 0x2A2044, 0x3C2E5E, 0x54427E, 0x7660A4, 0xA088CC],
        trim=[0x1A1008, 0x32220C, 0x4E3814, 0x6C4E1E, 0x8C6828, 0xAA8434, 0xC8A048, 0xE2C070],
        gem=[0x1A0828, 0x2C0E44, 0x441668, 0x60228E, 0x8238B2, 0xA45AD0, 0xC890E8, 0xF0D0FF],
        rune=[0x06302A, 0x0C4C42, 0x14705E, 0x1E987E, 0x30BE9C, 0x5ADCB8, 0x9AF0D6, 0xE0FFF4]),
}
WOOD = [0x140C06, 0x22150A, 0x34200F, 0x472D16, 0x5C3C1E, 0x724E28, 0x8A6234, 0xA27842]
LEATHER = [0x140806, 0x26100A, 0x3A1A10, 0x502618, 0x663422, 0x7E442E, 0x96583C, 0xB06E4E]


def P(s, t=0.0, d=0.0):
    return tuple(Vector((1.2, 8.0, 1.2)) + A * s + T * t + D * d)


def ring_at(m, centre, radius, tube, normal, mat, n=12):
    nv = Vector(normal).normalized()
    e1 = Vector((1, 0, 0)) if abs(nv.x) < 0.9 else Vector((0, 1, 0))
    e1 = (e1 - nv * nv.dot(e1)).normalized()
    e2 = nv.cross(e1)
    c = Vector(centre)
    path = [tuple(c + (e1 * math.cos(2 * math.pi * k / n) + e2 * math.sin(2 * math.pi * k / n)) * radius) for k in range(n)]
    m.sweep(path, tube, mat, seg=4, closed=True, up=tuple(nv))


def set_gem(m, centre, normal, r=0.55):
    """Камень в оправе: купол и латунный обод."""
    m.dome(centre, normal, r, r * 0.65, "gem", seg=10, rings=3)
    ring_at(m, tuple(Vector(centre) + Vector(normal) * 0.02), r + 0.08, 0.1, normal, "trim")


def wire(m, s0, s1, r, turns):
    n = int(turns * 10)
    path = []
    for k in range(n + 1):
        a = 2 * math.pi * turns * k / n
        path.append(tuple(Vector(P(s0 + (s1 - s0) * k / n)) + (T * math.cos(a) + D * math.sin(a)) * r))
    m.sweep(path, 0.09, "trim", seg=4, up=tuple(A))


def rotbox(m, centre_s, centre_t, half_a, half_t, half_d, mat, bevel=0.3, depth=0.0):
    """Брусок, вытянутый вдоль предмета: half_a — вдоль A, half_t — вдоль T, half_d — глубина."""
    c = Vector(P(centre_s, centre_t, depth))
    lo = (c.x - half_a, c.y - half_d, c.z - half_t)
    hi = (c.x + half_a, c.y + half_d, c.z + half_t)
    m.box(lo, hi, mat, bevel=bevel, seg=2, rot=("y", -45, tuple(c)))


def handle(m, s0, s1, wrap=(None, None)):
    m.sweep([P(s0), P((s0 + s1) / 2), P(s1)], [0.56, 0.52, 0.5], "handle", seg=10, cap0=True, cap1=True, up=tuple(D))
    m.lathe([(0, -0.5), (0.6, -0.45), (0.72, -0.15), (0.72, 0.5), (0.58, 0.7)], "trim", seg=10, origin=P(s0), axis=tuple(A))
    if wrap[0] is not None:
        m.sweep([P(wrap[0]), P(wrap[1])], 0.62, "grip", seg=10, up=tuple(D))
        wire(m, wrap[0] + 0.1, wrap[1] - 0.1, 0.64, 4.5)
        for s in wrap:
            m.lathe([(0.6, -0.18), (0.74, -0.1), (0.74, 0.1), (0.6, 0.18)], "trim", seg=10, origin=P(s), axis=tuple(A))


def langets(m, s_eye, half):
    for side in (-1, 1):
        rotbox(m, s_eye - half - 1.0, 0, 1.25, 0.32, 0.1, "metal", bevel=0.06, depth=side * 0.6)
        m.dome(P(s_eye - half - 1.6, 0, side * 0.7), tuple(D * side), 0.2, 0.15, "trim", seg=6, rings=2)
        m.dome(P(s_eye - half - 0.6, 0, side * 0.7), tuple(D * side), 0.2, 0.15, "trim", seg=6, rings=2)


def sword(m):
    m.lathe([(0, 0.2), (0.7, 0.25), (1.05, 0.6), (1.1, 1.0), (0.95, 1.45), (0.62, 1.8), (0.48, 1.95), (0.48, 2.25)], "trim", seg=8,
            origin=P(0.0), axis=tuple(A), phase=math.pi / 8)
    set_gem(m, P(0.2), tuple(-A), 0.42)
    m.sweep([P(2.2), P(3.9), P(5.6)], [0.5, 0.58, 0.5], "grip", seg=10, up=tuple(D))
    wire(m, 2.3, 5.5, 0.6, 5)
    for s in (2.2, 5.6):
        m.lathe([(0.48, -0.2), (0.7, -0.12), (0.7, 0.12), (0.48, 0.2)], "trim", seg=10, origin=P(s), axis=tuple(A))
    ts = np.linspace(-3.7, 3.7, 13)
    guard = [P(6.05 + 0.6 * (abs(t) / 3.7) ** 2.2, t) for t in ts]
    rad = []
    for t in ts:
        f = abs(t) / 3.7
        rad.append((0.78 - 0.36 * min(1, f * 1.6) + 0.12 * max(0, f - 0.8) * 5, 0.88 - 0.44 * min(1, f * 1.6) + 0.1 * max(0, f - 0.8) * 5))
    m.sweep(guard, rad, "trim", section=OCT, up=tuple(D))
    for side in (-1, 1):
        m.dome(P(6.65, 3.75 * side), tuple(Vector(T) * side + A * 0.25), 0.55, 0.55, "trim", seg=8, rings=3)
        set_gem(m, P(6.05, 0, 0.8 * side), tuple(D * side), 0.5)
    ss = [6.6, 7.4, 9.0, 11.0, 13.0, 15.0, 16.5, 17.6, 18.5, 19.1, 19.6]
    widths = [0.95, 1.18, 1.25, 1.22, 1.15, 1.05, 0.92, 0.72, 0.48, 0.24, 0.03]
    thick = [0.36, 0.34, 0.32, 0.3, 0.28, 0.26, 0.24, 0.2, 0.15, 0.09, 0.02]
    fuller = [0.0, 0.6, 1.0, 1.0, 1.0, 0.8, 0.5, 0.2, 0.0, 0.0, 0.0]

    def section(i):
        f = fuller[i] * 0.42
        return [(0, -1), (0.85, -0.62), (0.9, -0.34), (0.9 - f, -0.16), (0.9 - f, 0.16), (0.9, 0.34), (0.85, 0.62), (0, 1),
                (-0.85, 0.62), (-0.9, 0.34), (-0.9 + f, 0.16), (-0.9 + f, -0.16), (-0.9, -0.34), (-0.85, -0.62)]

    m.sweep([P(s) for s in ss], [(th, w) for th, w in zip(thick, widths)], "metal", section=section, up=tuple(D), cap1=True)
    for side in (-1, 1):
        m.sweep([P(8.4, 0, side * 0.165), P(14.4, 0, side * 0.14)], (0.012, 0.13), "rune", section=FLAT, up=tuple(D))


def pickaxe(m):
    handle(m, 0.6, 16.9, wrap=(1.2, 4.6))
    rotbox(m, 15.4, 0, 1.3, 1.15, 1.05, "metal", bevel=0.35)
    langets(m, 15.4, 1.3)
    for side, flat in ((1, False), (-1, True)):
        us = np.linspace(0, 1, 9)
        path = [P(15.4 - 2.7 * u * u, 8.6 * u * side) for u in us]
        if flat:
            rad = [((1 - u ** 1.5 * 0.35) * 0.85, (1 - u ** 1.3 * 0.92) * 0.95) for u in us]
        else:
            rad = [((1 - u ** 1.4 * 0.92) * 0.85, (1 - u ** 1.4 * 0.92) * 0.95) for u in us]
        m.sweep(path, rad, "metal", section=HEX, up=tuple(D), cap1=True)
    for side in (-1, 1):
        set_gem(m, P(15.4, 0, 1.06 * side), tuple(D * side), 0.5)
    m.sweep([P(15.4, 0.6), P(14.0, 5.6)], (0.012, 0.12), "rune", section=FLAT, up=tuple(D))


def axe(m):
    handle(m, 0.6, 17.6, wrap=(1.2, 4.4))
    rotbox(m, 15.2, 0, 1.6, 1.0, 0.95, "metal", bevel=0.3)
    langets(m, 15.2, 1.6)
    us = np.linspace(0, 1, 14)
    t = [0.9 + 4.8 * u for u in us]
    lo = [14.1 - 4.3 * u ** 1.6 + 4.0 * max(0.0, u - 0.88) for u in us]
    hi = [16.3 + 2.2 * u ** 1.3 - 3.0 * max(0.0, u - 0.9) for u in us]
    th = [0.85 * (1 - u) ** 0.85 + 0.002 for u in us]
    path = [P((a + b) / 2, tt) for a, b, tt in zip(lo, hi, t)]
    m.sweep(path, [(h, (b - a) / 2) for h, a, b in zip(th, lo, hi)], "metal", section=ROUNDED, up=tuple(D), cap0=True)
    rotbox(m, 15.2, -1.95, 1.1, 0.95, 0.9, "metal", bevel=0.3)
    m.sweep([P(15.2, -2.85), P(15.2, -3.05)], (0.95, 1.05), "trim", section=OCT, up=tuple(D), cap0=True, cap1=True)
    for side in (-1, 1):
        set_gem(m, P(15.2, 0, 0.96 * side), tuple(D * side), 0.45)
        m.lathe([(0, -0.02), (0.75, 0.0), (0, 0.02)], "rune", seg=10, origin=P(14.6, 3.0, 0.42 * side), axis=tuple(D * side))


def shovel(m):
    handle(m, 0.9, 12.4, wrap=(1.4, 4.2))
    m.sweep([P(0.1, -1.7), P(0.1, 1.7)], 0.42, "handle", seg=8, up=tuple(A), cap0=True, cap1=True)
    for side in (-1, 1):
        m.dome(P(0.1, 1.72 * side), tuple(T * side), 0.48, 0.3, "trim", seg=8, rings=2)
    m.lathe([(0.55, -0.4), (0.7, 0.0), (0.82, 1.4), (1.05, 2.2), (0.9, 2.4)], "metal", seg=12, origin=P(10.8), axis=tuple(A))
    for side in (-1, 1):
        m.dome(P(11.8, 0, side * 0.82), tuple(D * side), 0.22, 0.16, "trim", seg=6, rings=2)
    ws = np.linspace(-1, 1, 9)
    sec = [(0.32 * w * w - 0.11, w) for w in ws[::-1]] + [(0.32 * w * w + 0.11, w) for w in ws]
    ss = [12.6, 13.2, 13.7, 14.6, 15.8, 17.0, 18.2, 19.1, 19.6]
    widths = [1.3, 2.6, 3.0, 3.05, 2.95, 2.6, 1.9, 0.9, 0.15]
    m.sweep([P(s) for s in ss], [(1.0, w) for w in widths], "metal", section=sec, up=tuple(D), cap0=True, cap1=True)
    for side in (-1, 1):
        rotbox(m, 13.45, 1.95 * side, 0.32, 0.95, 0.2, "metal", bevel=0.08, depth=0.14)
    m.sweep([P(12.8, 0, -0.1), P(15.0, 0, -0.08), P(17.6, 0, -0.06)], [(0.26, 0.3), (0.2, 0.24), (0.04, 0.05)], "metal",
            section=HEX, up=tuple(D), cap1=True)
    m.lathe([(0, -0.02), (0.7, 0.0), (0, 0.02)], "rune", seg=10, origin=P(14.2, 0, 0.13), axis=tuple(D))


def decorate_for(kind):
    rune_pal = SETS[kind]["rune"]

    def decorate(m, maps, img, ids):
        pos = maps["position"][..., :3] * 16
        s = (pos[..., 0] - 1.2) * R2 + (pos[..., 2] - 1.2) * R2
        t = -(pos[..., 0] - 1.2) * R2 + (pos[..., 2] - 1.2) * R2
        if "rune" in m.materials:
            r = ids == m.materials.index("rune")
            h = ab.hash3(np.floor(s * 3.0), np.floor(t * 3.0), np.floor(pos[..., 1] * 0.2), 5)
            bright = r & (h > 0.42)
            img[r, :3] = ab.rgb(rune_pal[2])
            img[bright, :3] = ab.rgb(rune_pal[6])
        if "grip" in m.materials:
            g = ids == m.materials.index("grip")
            band = g & ((np.floor((s + t * 0.4) * 3.0) % 2) == 0)
            img[band, :3] = (img[band, :3] * 0.8).astype(np.uint8)
    return decorate


def styles(kind):
    st = SETS[kind]
    streak = tuple(T)
    return {
        "metal": dict(pal=st["metal"], base=4.3, ao=2.0, top=1.0, edge=2.6, dents=0.25, noise=0.45, spec=2.2, streak=(streak, 3.0, 0.45)),
        "trim": dict(pal=st["trim"], base=4.4, ao=2.0, top=1.0, edge=2.0, dents=0.2, noise=0.5, spec=1.4),
        "gem": dict(pal=st["gem"], base=4.2, ao=0.6, top=1.2, edge=1.6, dents=0.0, noise=0.4, spec=2.2),
        "rune": dict(pal=st["rune"], base=5.0, ao=0.0, top=0.0, edge=0.0, dents=0.0, noise=0.4),
        "handle": dict(pal=WOOD, base=4.0, ao=1.6, top=0.8, edge=1.0, dents=0.3, noise=0.6, streak=(streak, 2.2, 0.7)),
        "grip": dict(pal=LEATHER, base=4.0, ao=1.8, top=0.8, edge=0.8, dents=0.4, noise=0.6),
    }


BUILDERS = {"sword": sword, "pickaxe": pickaxe, "axe": axe, "shovel": shovel}


def run():
    out = []
    for kind in SETS:
        for tool, builder in BUILDERS.items():
            ab._clear_scene()
            name = f"{kind}_{tool}"
            m = ab.Model(name, seed=sum(map(ord, name)))
            m.px = 64
            builder(m)
            size = m.pack()
            m.to_object()
            maps = ab.bake(m, floor=False)
            img = ab.paint(m, maps, styles(kind), decorate_for(kind))
            tex_path = ab.RES / "textures" / "item" / f"{name}_obj.png"
            ab.save_png(img, tex_path)
            body = f"arcanum:item/{name}_obj"
            ab.export_item(m, name, {k: body for k in m.materials} | {"particle": f"arcanum:item/{name}"}, f"arcanum:item/{name}",
                           mtl_extra={"rune": ["Ka 1 1 1"]}, emissive=True)
            ab.preview(m, tex_path, angles=((12, 0), (25, 55)))
            out.append(f"{name} {len(m.bm.faces)}/{size[0]}×{size[1]}")
    return "gear: " + ", ".join(out)
