"""Посохи из Blender (п. 4.44): 7 древков × 5 навершей + сердечник. Каждая часть — свой OBJ с запечённой текстурой
(models/item/staff/), сочетание — загрузчик neoforge:composite (staff3d_<древко>_<навершие>.json). Раскладка —
как у прежней модели (посох вертикален, x = z = 8, от −6.5 до ~24 по высоте), поэтому подобранные снимками
повороты в руке (STAFF_HAND, STAFF_FIRST в GenArt) остаются верными. Сердечник окрашивается по эссенции
(tintindex 2) и светится; у серебряного дерева, Эфирной стали, Пустоты и Ткача светятся жилы на древке."""
import math
import random

import numpy as np
from mathutils import Vector

import arcanum_blender as ab

SHAFTS = ["oak", "bone", "silverwood", "starsilver", "ether_steel", "void", "weaver"]
CAPS = ["copper", "gold", "starsilver", "ether_steel", "silent"]
SHAFT_PAL = {
    "oak": [0x1E1208, 0x2E1C0E, 0x40280F, 0x553617, 0x6A4620, 0x80582B, 0x986C38, 0xB08248],
    "bone": [0x5A5242, 0x6E6656, 0x857C68, 0x9C947E, 0xB4AC96, 0xCAC4AE, 0xDEDAC6, 0xF2F0E2],
    "silverwood": [0x2A2E36, 0x3E424C, 0x525864, 0x6A707C, 0x828894, 0x9CA2AE, 0xB6BCC8, 0xD2D8E2],
    "starsilver": [0x1E2430, 0x323C4E, 0x48566A, 0x627488, 0x7E92A8, 0x9CB0C6, 0xBED0E2, 0xE6F0FA],
    "ether_steel": [0x10141E, 0x222A3C, 0x36445E, 0x506482, 0x7088A8, 0x96AECA, 0xC0D4E8, 0xEEF6FF],
    "void": [0x06040C, 0x100A1C, 0x1C142E, 0x2A2044, 0x3C2E5E, 0x54427E, 0x7660A4, 0xA088CC],
    "weaver": [0x2A1C0C, 0x4A3210, 0x6E4C16, 0x96681E, 0xBE8A2A, 0xDAAA40, 0xF0CC64, 0xFFEAA0],
}
GLOW = {"silverwood": [0x0E3A44, 0x1A5A68, 0x2A8090, 0x40A8B8, 0x66CCDA, 0x96E6F0, 0xC6F6FC, 0xF0FFFF],
        "ether_steel": [0x06343A, 0x0A4E56, 0x107078, 0x1C9AA0, 0x34C4C8, 0x6CE4E4, 0xB4F8F8, 0xFFFFFF],
        "void": [0x2A0A40, 0x46126A, 0x6A1C98, 0x9030C4, 0xB458E0, 0xD088F0, 0xE8BCFA, 0xFFFFFF],
        "weaver": [0x5A4010, 0x8A6418, 0xB88A24, 0xE0B238, 0xF6D45C, 0xFFEA90, 0xFFF6C8, 0xFFFFFF]}
CAP_PAL = {
    "copper": [0x2A1208, 0x46200E, 0x683016, 0x8C4420, 0xB05A2C, 0xCC763E, 0xE49A60, 0xF6C094],
    "gold": [0x3A2406, 0x5E3E0C, 0x865A12, 0xAE7A1A, 0xD49C26, 0xEABE3E, 0xF8DA70, 0xFFF2B4],
    "starsilver": SHAFT_PAL["starsilver"],
    "ether_steel": SHAFT_PAL["ether_steel"],
    "silent": [0x08080C, 0x121218, 0x1C1C24, 0x282832, 0x363642, 0x484856, 0x5E5E6E, 0x7A7A8C],
}
LEATHER = [0x140806, 0x26100A, 0x3A1A10, 0x502618, 0x663422, 0x7E442E, 0x96583C, 0xB06E4E]
WIRE = [0x24160A, 0x45300F, 0x6A4A1A, 0x8E6628, 0xB08636, 0xCCA448, 0xE4C266, 0xF8E09A]
CORE = [0x8A8A8A, 0xA0A0A0, 0xB6B6B6, 0xCACACA, 0xDCDCDC, 0xECECEC, 0xF8F8F8, 0xFFFFFF]
C = (8.0, 8.0)
HAND = {"rotation": [0, -90, -80], "translation": [0, 0, 0], "scale": [0.85, 0.85, 0.85]}
FIRST = {"rotation": [-15, -90, 0], "translation": [1.13, 2.5, 1.13], "scale": [0.45, 0.45, 0.45]}


def V(r, a, z):
    return (C[0] + r * math.cos(a), C[1] + r * math.sin(a), z)


def helix(m, z0, z1, r, turns, tube, mat, phase=0.0, n_per=12):
    n = max(8, int(turns * n_per))
    path = [V(r, phase + 2 * math.pi * turns * k / n, z0 + (z1 - z0) * k / n) for k in range(n + 1)]
    m.sweep(path, tube, mat, seg=4, up=(0, 0, 1))


def grip(m):
    m.lathe([(0, 4.0), (1.25, 4.0), (1.3, 4.3), (1.3, 8.7), (1.25, 9.0), (0, 9.0)], "grip", seg=10)
    helix(m, 4.2, 8.8, 1.32, 5, 0.1, "wire")
    for z in (4.0, 9.0):
        m.lathe([(1.15, z - 0.3), (1.45, z - 0.15), (1.45, z + 0.15), (1.15, z + 0.3)], "wire", seg=10)


def shaft(m, kind):
    rnd = random.Random(kind)
    if kind == "oak":
        prof = [(0, -5.0)] + [(1.0 + 0.12 * math.sin(z * 1.7) + rnd.uniform(-0.06, 0.06), z) for z in np.linspace(-5, 16.4, 22)] + [(0, 16.4)]
        m.lathe(prof, "shaft", seg=8)
        for (z, a) in ((0.5, 0.4), (11.5, 2.6), (14.2, 4.6)):
            m.dome(V(1.0, a, z), (math.cos(a), math.sin(a), 0.2), 0.45, 0.35, "shaft", seg=6, rings=2)
    elif kind == "bone":
        prof = [(0, -5.0)]
        for z in np.linspace(-5, 16.4, 36):
            ph = ((z + 5) % 2.4) / 2.4
            prof.append((0.95 + 0.28 * math.exp(-((ph - 0.5) ** 2) / 0.02), z))
        prof.append((0, 16.4))
        m.lathe(prof, "shaft", seg=8)
    elif kind in ("starsilver", "ether_steel"):
        if kind == "starsilver":
            sec = [((1.0 if k % 2 == 0 else 0.78) * math.cos(math.pi * k / 8), (1.0 if k % 2 == 0 else 0.78) * math.sin(math.pi * k / 8))
                   for k in range(16)]
            m.sweep([V(0, 0, z) for z in np.linspace(-5, 16.4, 12)], 1.0, "shaft", section=sec, twist=0.06, up=(1, 0, 0),
                    cap0=True, cap1=True)
        else:
            sec = [(math.cos(math.pi / 8 + k * math.pi / 4), math.sin(math.pi / 8 + k * math.pi / 4)) for k in range(8)]
            m.sweep([V(0, 0, -5), V(0, 0, 16.4)], 1.0, "shaft", section=sec, up=(1, 0, 0), cap0=True, cap1=True)
            for z in (-2.5, 1.5, 11.0, 14.5):
                m.lathe([(0.95, z - 0.35), (1.25, z - 0.2), (1.25, z + 0.2), (0.95, z + 0.35)], "shaft", seg=8, phase=math.pi / 8)
            for k in range(4):
                a = k * math.pi / 2
                for (z0, z1) in ((-4.5, 3.6), (9.6, 15.8)):
                    m.sweep([V(0.98, a, z0), V(0.98, a, z1)], (0.04, 0.14), "glow", section=[(1, 1), (-1, 1), (-1, -1), (1, -1)],
                            up=(math.cos(a), math.sin(a), 0))
    elif kind == "silverwood":
        prof = [(0, -5.0)] + [(1.05 - 0.004 * (z + 5) ** 1.2 * 0.6, z) for z in np.linspace(-5, 16.4, 12)] + [(0, 16.4)]
        m.lathe(prof, "shaft", seg=10)
        helix(m, -4.6, 3.8, 1.02, 2.2, 0.12, "glow")
        helix(m, 9.2, 16.0, 0.98, 1.8, 0.12, "glow", phase=1.0)
    elif kind == "void":
        sec = [((1.0 + 0.22 * math.cos(3 * a)) * math.cos(a), (1.0 + 0.22 * math.cos(3 * a)) * math.sin(a))
               for a in np.linspace(0, 2 * math.pi, 16)[:-1]]
        m.sweep([V(0, 0, z) for z in np.linspace(-5, 16.4, 22)], 1.0, "shaft", section=sec, twist=0.16, up=(1, 0, 0), cap0=True, cap1=True)
        for ph in (0.0, 2.1, 4.2):
            helix(m, -4.6, 3.8, 1.12, 0.65, 0.09, "glow", phase=ph)
            helix(m, 9.2, 16.0, 1.12, 0.55, 0.09, "glow", phase=ph + 0.4)
    elif kind == "weaver":
        m.lathe([(0, -5.0), (0.62, -5.0), (0.62, 16.4), (0, 16.4)], "shaft", seg=8)
        for ph in (0.0, 2 * math.pi / 3, 4 * math.pi / 3):
            helix(m, -5.0, 16.3, 0.82, 3.2, 0.3, "shaft", phase=ph)
        helix(m, -4.8, 16.0, 0.95, 3.2, 0.08, "glow", phase=math.pi / 3)
    grip(m)


def claw(m, a, mat, reach=2.3, top=22.4):
    path = [V(1.5, a, 17.8), V(2.4, a, 18.9), V(reach, a, 20.6), V(1.6, a, 21.9), V(1.0, a, top)]
    m.sweep(path, [(0.42, 0.34), (0.4, 0.32), (0.34, 0.28), (0.24, 0.2), (0.06, 0.05)], mat, seg=6, up=(math.cos(a), math.sin(a), 0),
            cap1=True)


def cap(m, kind):
    m.lathe([(0, -6.5), (1.0, -6.5), (1.3, -6.2), (1.35, -5.4), (1.15, -4.8), (1.0, -4.6)], "cap", seg=10)
    m.lathe([(1.0, 15.9), (1.35, 16.1), (1.5, 16.9), (2.0, 17.6), (2.2, 18.0), (1.6, 18.3), (0, 18.3)], "cap", seg=12)
    if kind == "silent":
        for k in range(4):
            a = math.pi / 4 + k * math.pi / 2
            m.sweep([V(2.0, a, 18.0), V(2.2, a, 20.0), V(2.0, a, 22.0)], 0.38, "cap", seg=6, up=(math.cos(a), math.sin(a), 0))
        m.lathe([(0, 21.8), (2.4, 21.8), (2.5, 22.2), (1.6, 22.9), (0.5, 23.3), (0, 23.4)], "cap", seg=12)
        for z in (19.0, 21.0):
            m.lathe([(2.0, z - 0.15), (2.35, z - 0.05), (2.35, z + 0.05), (2.0, z + 0.15)], "cap", seg=12)
        return
    for k in range(4):
        claw(m, math.pi / 4 + k * math.pi / 2, "cap")
    if kind in ("gold", "starsilver", "ether_steel"):
        ring = [V(2.75, 2 * math.pi * k / 16, 19.9) for k in range(16)]
        m.sweep(ring, 0.17, "cap", seg=5, closed=True, up=(0, 0, 1))
    if kind == "starsilver":
        ring = [(8 + 2.5 * math.cos(2 * math.pi * k / 16), 8, 19.9 + 2.5 * math.sin(2 * math.pi * k / 16)) for k in range(16)]
        m.sweep(ring, 0.14, "cap", seg=5, closed=True, up=(0, 1, 0))
    if kind == "ether_steel":
        m.lathe([(0, 22.2), (0.45, 22.4), (0.3, 23.0), (0, 23.8)], "cap", seg=8)


def core(m):
    m.lathe([(0, 18.1), (1.15, 19.2), (1.0, 20.5), (0, 21.6)], "core", seg=6)


SHAFT_STYLE = dict(base=4.0, ao=1.6, top=0.8, edge=1.6, dents=0.4, noise=0.6)
CAP_STYLE = dict(base=4.2, ao=1.8, top=1.0, edge=2.0, dents=0.25, noise=0.5, spec=1.6)


def styles_for(shaft_kind=None, cap_kind=None):
    st = {"grip": dict(pal=LEATHER, base=4.0, ao=1.6, top=0.8, edge=0.8, dents=0.4, noise=0.6),
          "wire": dict(pal=WIRE, base=4.4, ao=1.2, top=0.9, edge=1.2, dents=0.0, noise=0.4, spec=1.0),
          "core": dict(pal=CORE, base=5.0, ao=0.0, top=0.6, edge=1.0, dents=0.0, noise=0.4)}
    if shaft_kind:
        s = dict(SHAFT_STYLE, pal=SHAFT_PAL[shaft_kind])
        if shaft_kind in ("oak", "silverwood"):
            s["grain"] = (2, 3, 0.8)
        if shaft_kind in ("starsilver", "ether_steel", "void"):
            s["spec"] = 1.6
            s["edge"] = 2.2
        st["shaft"] = s
        if shaft_kind in GLOW:
            st["glow"] = dict(pal=GLOW[shaft_kind], base=5.2, ao=0.0, top=0.0, edge=0.0, dents=0.0, noise=0.6)
    if cap_kind:
        st["cap"] = dict(CAP_STYLE, pal=CAP_PAL[cap_kind])
    return st


def part(name, builder, arg, styles, glow=(), tint=None):
    ab._clear_scene()
    m = ab.Model(name, seed=sum(map(ord, name)))
    m.px = 64
    builder(m, arg) if arg is not None else builder(m)
    m.pack()
    m.to_object()
    maps = ab.bake(m, floor=False)
    img = ab.paint(m, maps, styles)
    tex_path = ab.RES / "textures" / "item" / "staff_obj" / f"{name}.png"
    ab.save_png(img, tex_path)
    out = ab.RES / "models" / "item" / "staff"
    out.mkdir(parents=True, exist_ok=True)
    extra = {g: ["Ka 1 1 1"] for g in glow}
    if tint is not None:
        extra.setdefault("core", []).append(f"neoforge_TintIndex {tint}")
    mtl = ab.write_mtl(m, m.materials, extra, out_dir=out)
    ab.write_obj(m, out / f"{name}.obj", mtl=mtl)
    body = f"arcanum:item/staff_obj/{name}"
    ab.preview(m, tex_path, angles=((15, 30),))
    return ab.obj_json(f"models/item/staff/{name}.obj", {k: body for k in m.materials} | {"particle": body},
                       emissive_ambient=bool(glow))


def run():
    shafts = {k: part(f"shaft_{k}", shaft, k, styles_for(shaft_kind=k), glow=("glow",) if k in GLOW else ()) for k in SHAFTS}
    caps = {k: part(f"cap_{k}", cap, k, styles_for(cap_kind=k)) for k in CAPS}
    core_json = part("core", core, None, styles_for(), glow=("core",), tint=2)
    for s in SHAFTS:
        for c in CAPS:
            data = {"loader": "neoforge:composite", "children": {"shaft": shafts[s], "cap": caps[c], "core": core_json},
                    "display": {"thirdperson_righthand": HAND, "firstperson_righthand": FIRST,
                                "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.4, 0.4, 0.4]},
                                "fixed": {"rotation": [0, 0, 45], "translation": [0, 0, 0], "scale": [0.6, 0.6, 0.6]}}}
            ab.write_json(ab.RES / "models" / "item" / f"staff3d_{s}_{c}.json", data)
    return f"staff: {len(SHAFTS)} древков, {len(CAPS)} навершей, {len(SHAFTS) * len(CAPS)} сочетаний"
