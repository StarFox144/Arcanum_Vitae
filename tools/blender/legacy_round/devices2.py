"""Устройства из Blender, часть 2 (п. 4.44): ритуальная матрица, пьедестал замка, Сердце лабиринта (три состояния),
зеркало Изнанки (две диагонали) и оболочка голема (одна сетка, семь материалов — у каждого своя текстура)."""
import math

import numpy as np

import arcanum_blender as ab
import devices as dv

HEART = {"dormant": [0x120A1E, 0x1E1230, 0x2C1C44, 0x3C2858, 0x4E3670, 0x64488A],
         "awake": [0x3A1E78, 0x6A3AC8, 0x9A6CE0, 0xC8A8FF, 0xF0E6FF, 0xFFFFFF],
         "passed": [0x4A3A10, 0x7A6020, 0xA88A38, 0xD4B45A, 0xF0D888, 0xFFF4C8]}
MIRROR = [0x5A7A8E, 0x7EA0B4, 0xA0C2D4, 0xC4DEEA, 0xE2F2F8, 0xFFFFFF]
GOLEM = {
    "straw": [0x6A5020, 0x8E6E2E, 0xB08E40, 0xCCAE5A, 0xE2C878, 0xF2E0A0],
    "clay": [0x5A3A2E, 0x7A4E3C, 0x9A644C, 0xB47C60, 0xC89478, 0xDCB098],
    "wood": [0x3A2414, 0x4B311C, 0x5E3F25, 0x744F2F, 0x8A603A, 0xA07448],
    "stone": [0x3A3A3E, 0x4E4E54, 0x64646A, 0x7A7A80, 0x929298, 0xACACB2],
    "iron": [0x4A4A50, 0x66666E, 0x84848C, 0xA2A2AA, 0xC0C0C8, 0xE0E0E6],
    "starsilver": [0x48566A, 0x6A7C94, 0x8EA2BC, 0xB2C6DC, 0xD4E2F2, 0xF4FAFF],
    "ether_steel": [0x161A26, 0x34405A, 0x56688A, 0x86A0C2, 0xBCD2EC, 0xF0F8FF],
}


def ring(m, center, radius, tube, normal, mat, n=20):
    """Тор: окружность радиуса radius в плоскости, перпендикулярной normal."""
    from mathutils import Vector
    nv = Vector(normal).normalized()
    e1 = Vector((1, 0, 0)) if abs(nv.x) < 0.9 else Vector((0, 1, 0))
    e1 = (e1 - nv * nv.dot(e1)).normalized()
    e2 = nv.cross(e1)
    c = Vector(center)
    path = [tuple(c + (e1 * math.cos(2 * math.pi * k / n) + e2 * math.sin(2 * math.pi * k / n)) * radius) for k in range(n)]
    m.sweep(path, tube, mat, seg=6, closed=True, up=tuple(nv))


def ritual_matrix(m):
    m.lathe([(0, 0), (6.5, 0), (6.8, 1.0), (5.8, 1.6), (4.0, 2.2), (3.4, 3.0), (2.0, 3.4), (0, 3.4)], "stone", seg=16)
    m.lathe([(3.5, 2.4), (4.1, 2.6), (4.1, 3.0), (3.5, 3.2)], "brass", seg=16)
    for k in range(4):
        a = math.pi / 4 + k * math.pi / 2
        c, s = math.cos(a), math.sin(a)
        m.sweep([(8 + 3.0 * c, 8 + 3.0 * s, 3.0), (8 + 4.4 * c, 8 + 4.4 * s, 5.4), (8 + 5.0 * c, 8 + 5.0 * s, 8.0)], 0.35, "brass", seg=6)
    ring(m, (8, 8, 8), 5.0, 0.45, (0, 0, 1), "brass")
    ring(m, (8, 8, 8), 4.4, 0.4, (1, 1, 0), "brass")
    ring(m, (8, 8, 8), 3.8, 0.35, (1, -1, 0), "brass")
    m.lathe([(0, 5.6), (1.9, 8.0), (0, 10.6)], "crystal", seg=4)


def lock_pedestal(m):
    m.lathe([(0, 0), (6.4, 0), (6.6, 1.0), (5.4, 1.6), (3.4, 2.4), (3.0, 3.0), (2.8, 10.4), (3.6, 11.0), (5.6, 12.0), (5.8, 13.0),
             (5.4, 13.6), (0, 13.6)], "masonry", seg=16)
    m.lathe([(2.75, 6.0), (3.3, 6.2), (3.3, 7.2), (2.75, 7.4)], "brass", seg=16)
    m.lathe([(0, 13.6), (4.6, 13.6), (4.6, 13.9), (0, 13.9)], "runeplate", seg=16)


def heart(m):
    m.lathe([(0, 0), (6.6, 0), (6.8, 1.2), (5.8, 1.8), (4.6, 2.6), (0, 2.6)], "masonry", seg=16)
    m.lathe([(0, 2.6), (2.8, 3.6), (3.2, 8.0), (2.6, 11.4), (1.2, 13.6), (0, 15.4)], "core", seg=4, phase=0)
    m.lathe([(0, 3.0), (2.4, 4.4), (2.6, 9.0), (1.6, 12.4), (0, 13.6)], "core", seg=4, phase=math.pi / 4)
    ring(m, (8, 8, 9.0), 5.4, 0.45, (0, 0, 1), "brass")
    for k in range(4):
        a = math.pi / 4 + k * math.pi / 2
        c, s = math.cos(a), math.sin(a)
        m.sweep([(8 + 5.6 * c, 8 + 5.6 * s, 2.0), (8 + 5.4 * c, 8 + 5.4 * s, 9.0)], 0.4, "brass", seg=6, cap1=True)


def mirror(m, angle):
    m.lathe([(0, 0), (6.4, 0), (6.6, 1.0), (5.6, 1.6), (0, 1.6)], "masonry", seg=16)
    m.lathe([(5.6, 0.9), (6.75, 1.0), (6.75, 1.5), (5.6, 1.6)], "brass", seg=16)
    rot = ("z", angle, (8, 8, 8))
    m.box((7.6, 1.6, 2.8), (8.4, 14.4, 13.0), "glass", rot=rot)
    for (a, b) in (((7.2, 1.0, 2.2), (8.8, 1.8, 13.8)), ((7.2, 14.2, 2.2), (8.8, 15.0, 13.8)), ((7.2, 1.0, 13.0), (8.8, 15.0, 13.9)),
                   ((7.2, 1.0, 2.0), (8.8, 15.0, 2.8))):
        m.box(a, b, "brass", bevel=0.2, rot=rot)


def golem_shell(m):
    m.box((2.0, 3.0, 0.0), (14.0, 13.0, 1.2), "plinth", bevel=0.4)
    for x0 in (4.0, 8.8):
        m.box((x0, 6.0, 1.2), (x0 + 3.2, 10.0, 5.4), "body", bevel=0.6)
    m.box((3.0, 4.6, 5.0), (13.0, 11.6, 11.6), "body", bevel=1.2, seg=2)
    m.box((5.0, 5.6, 11.2), (11.0, 11.2, 15.6), "body", bevel=1.0, seg=2)
    m.box((5.6, 11.0, 12.6), (10.4, 11.5, 14.2), "visor", bevel=0.2)
    for x in (6.9, 9.1):
        m.box((x - 0.5, 11.45, 13.1), (x + 0.5, 11.6, 13.7), "eye")
    for x0 in (1.0, 13.0):
        m.box((x0, 6.2, 4.4), (x0 + 2.0, 10.2, 11.2), "body", bevel=0.6)
        m.box((x0 - 0.2, 6.0, 3.0), (x0 + 2.2, 10.4, 4.8), "body", bevel=0.7)
    m.lathe([(0, 6.0), (2.3, 6.0), (2.4, 6.4), (2.4, 10.6), (2.2, 11.0), (0, 11.0)], "boiler", seg=12, origin=(8, 3.0, 0))
    m.sweep([(8, 3.0, 11.0), (8, 3.0, 12.4), (8, 4.2, 13.2)], 0.45, "boiler", seg=6, cap1=True)
    m.dome((8, 11.7, 8.6), (0, 1, 0), 1.1, 0.6, "eye", seg=8, rings=2)


STYLES = {
    "stone": dv.styles()["stone"],
    "masonry": dict(pal="stone", base=3.0, ao=2.4, top=0.6, edge=1.2, dents=1.0, noise=0.9),
    "brass": dv.styles()["brass"],
    "crystal": dict(pal="rune", base=1.9, ao=0.4, top=0.6, edge=1.2, dents=0.0, noise=0.5, spec=1.0),
    "runeplate": dict(pal="stone", base=2.2, ao=1.0, top=0.3, edge=0.6, dents=0.4, noise=0.6),
    "glass": dict(pal=MIRROR, base=3.2, ao=0.6, top=0.6, edge=1.6, dents=0.0, noise=0.3, spec=2.4),
    "plinth": dict(pal="stone", base=2.4, ao=2.0, top=0.6, edge=1.0, dents=0.8, noise=0.8),
    "visor": dict(pal=dv.DARK, base=1.6, ao=0.6, top=0.3, edge=0.5, dents=0.0, noise=0.4),
    "eye": dict(pal=dv.ETHER, base=3.2, ao=0.3, top=0.3, edge=0.6, dents=0.0, noise=0.4),
    "boiler": dv.styles()["brass"],
}


def decorate(m, maps, img, ids):
    if "runeplate" in m.materials:
        pos = maps["position"][..., :3] * 16
        rp = ids == m.materials.index("runeplate")
        d = np.hypot(pos[..., 0] - 8, pos[..., 1] - 8)
        a = np.arctan2(pos[..., 1] - 8, pos[..., 0] - 8)
        glyph = rp & ((np.abs(d - 3.6) < 0.3) | ((d < 3.0) & (np.abs(np.sin(a * 3)) < 0.18)))
        img[glyph, :3] = ab.rgb(ab.PALETTES["rune"][2])


def build_one(name, builder, kw, styles, particle, glow=(), translucent=False):
    ab._clear_scene()
    m = ab.Model(name, seed=sum(map(ord, name)))
    builder(m, **kw)
    m.pack()
    m.to_object()
    maps = ab.bake(m)
    img = ab.paint(m, maps, styles, decorate)
    tex_path = ab.RES / "textures" / "block" / f"{name}_obj.png"
    ab.save_png(img, tex_path)
    body = f"arcanum:block/{name}_obj"
    opts = {"emissive_ambient": bool(glow)}
    if translucent:
        opts["render_type"] = "minecraft:translucent"
    ab.export(m, {name: []}, {k: body for k in m.materials} | {"particle": particle},
              mtl_extra={g: ["Ka 1 1 1"] for g in glow}, loader_opts=opts)
    ab.preview(m, tex_path, angles=((30, 200),))
    return m, maps


def run():
    out = []
    build_one("ritual_matrix", ritual_matrix, {}, STYLES, "arcanum:block/ritual_matrix", glow=("crystal",))
    build_one("lock_pedestal", lock_pedestal, {}, STYLES, "arcanum:block/steadfast_masonry")
    for state, pal in HEART.items():
        st = dict(STYLES, core=dict(pal=pal, base=2.8, ao=0.6, top=0.8, edge=1.6, dents=0.0, noise=0.5, spec=1.4))
        build_one(f"labyrinth_heart_{state}", heart, {}, st, f"arcanum:block/labyrinth_heart_{state}",
                  glow=("core",) if state == "awake" else ())
    build_one("labyrinth_mirror_slash", mirror, {"angle": -45}, STYLES, "arcanum:block/labyrinth_mirror")
    build_one("labyrinth_mirror_backslash", mirror, {"angle": 45}, STYLES, "arcanum:block/labyrinth_mirror")
    out.append("matrix, lock, heart×3, mirror×2")
    # Оболочка голема: одна сетка и запечённые карты, раскраска — на каждый материал.
    m, maps = build_one("golem_shell", golem_shell, {}, dict(STYLES, body=dict(pal=GOLEM["iron"], base=3.0, ao=2.2, top=0.6, edge=1.4,
                                                                                    dents=0.6, noise=0.7)),
                        "minecraft:block/iron_block")
    for mat, pal in GOLEM.items():
        st = dict(STYLES, body=dict(pal=pal, base=3.0, ao=2.2, top=0.6, edge=1.4, dents=0.6, noise=0.7,
                                    grain=(2, 6, 0.6) if mat in ("wood", "straw") else None))
        if st["body"]["grain"] is None:
            del st["body"]["grain"]
        img = ab.paint(m, maps, st, decorate)
        ab.save_png(img, ab.RES / "textures" / "block" / f"golem_shell_{mat}_obj.png")
        body = f"arcanum:block/golem_shell_{mat}_obj"
        data = {"parent": "minecraft:block/block"}
        data.update(ab.obj_json("models/block/golem_shell.obj", {k: body for k in m.materials} | {"particle": body}))
        ab.write_json(ab.RES / "models" / "block" / f"golem_shell_{mat}.json", data)
    out.append("golem_shell×7")
    return "devices2: " + ", ".join(out)
