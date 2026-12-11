"""Трубки эссенций (п. 4.44): лёгкие круглые модели — их ставят десятками. Узел — латунный шар, плечо — толстостенное
стекло в 10 граней с латунными фланцами у края блока и у узла. Узел и шесть плеч запекаются вместе, пишутся
отдельными деталями (multipart в blockstate прежний). Вентиль — узел с маховиком (открыт — зелёный камень,
закрыт — красный, маховик повёрнут), фильтрующая трубка — узел с пояском цвета эссенции фильтра (tintindex 0)."""
import math

import arcanum_blender as ab

GLASS = [0x5E7884, 0x86A2AE, 0xAAC4CE, 0xCCE0E8, 0xE8F4F8, 0xFFFFFF]
GREEN = [0x0A2A0E, 0x124A18, 0x1E6E26, 0x2E9638, 0x4CBE52, 0x8EE68E]
RED = [0x2A0606, 0x4A0C0C, 0x6E1414, 0x961E1E, 0xBE3030, 0xE66A6A]
BAND = [0xA8A8A8, 0xBEBEBE, 0xD2D2D2, 0xE2E2E2, 0xF0F0F0, 0xFFFFFF]
DIRS = {"north": (0, 1, 0), "south": (0, -1, 0), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 0, 1), "down": (0, 0, -1)}


def knot(m):
    m.lathe([(0, 5.3), (1.5, 5.55), (2.4, 6.4), (2.75, 8.0), (2.4, 9.6), (1.5, 10.45), (0, 10.7)], "brass", seg=10)


def arm(m, d):
    o = (8, 8, 8)
    m.lathe([(1.95, 2.5), (1.95, 8.0), (1.6, 8.0), (1.6, 2.5)], "glass", seg=10, origin=o, axis=d)
    m.lathe([(1.85, 6.9), (2.45, 7.05), (2.5, 7.4), (2.5, 8.0), (1.85, 8.0)], "brass", seg=10, origin=o, axis=d)
    m.lathe([(1.85, 2.3), (2.35, 2.45), (2.35, 3.2), (1.85, 3.35)], "brass", seg=10, origin=o, axis=d)


def valve(m, closed):
    knot(m)
    m.lathe([(0, 10.5), (0.45, 10.5), (0.45, 12.0), (0, 12.0)], "brass", seg=8)
    rot = math.pi / 4 if closed else 0.0
    ring = [(8 + 2.3 * math.cos(rot + 2 * math.pi * k / 16), 8 + 2.3 * math.sin(rot + 2 * math.pi * k / 16), 12.0) for k in range(16)]
    m.sweep(ring, 0.28, "iron", seg=6, closed=True, up=(0, 0, 1))
    for k in range(4):
        a = rot + k * math.pi / 2
        m.sweep([(8, 8, 12.0), (8 + 2.2 * math.cos(a), 8 + 2.2 * math.sin(a), 12.0)], 0.18, "iron", seg=5, up=(0, 0, 1))
    m.dome((8, 8, 12.15), (0, 0, 1), 0.6, 0.45, "red" if closed else "green", seg=8, rings=2)


def filter_core(m):
    knot(m)
    m.lathe([(2.55, 6.6), (2.95, 6.9), (2.95, 9.1), (2.55, 9.4)], "band", seg=12)


STYLES = {
    "brass": dict(pal="brass", base=3.0, ao=2.0, top=0.8, edge=1.4, dents=0.4, noise=0.6, spec=0.9),
    "iron": dict(pal="iron", base=3.4, ao=1.8, top=0.8, edge=1.4, dents=0.4, noise=0.6, spec=0.8),
    "glass": dict(pal=GLASS, base=3.0, ao=0.8, top=0.6, edge=1.4, dents=0.2, noise=0.4, alpha=84, alpha_step=24, spec=2.0),
    "green": dict(pal=GREEN, base=3.4, ao=0.4, top=0.8, edge=1.0, dents=0.0, noise=0.3, spec=1.4),
    "red": dict(pal=RED, base=3.4, ao=0.4, top=0.8, edge=1.0, dents=0.0, noise=0.3, spec=1.4),
    "band": dict(pal=BAND, base=3.6, ao=1.0, top=0.5, edge=0.8, dents=0.0, noise=0.4),
}
OPTS = {"render_type": "minecraft:translucent"}


def single(name, builder, particle, mtl_extra=None):
    ab._clear_scene()
    m = ab.Model(name, seed=sum(map(ord, name)))
    builder(m)
    m.pack()
    m.to_object()
    maps = ab.bake(m, floor=False)
    img = ab.paint(m, maps, STYLES)
    tex = ab.RES / "textures" / "block" / f"{name}_obj.png"
    ab.save_png(img, tex)
    body = f"arcanum:block/{name}_obj"
    ab.export(m, {name: []}, {k: body for k in m.materials} | {"particle": particle}, mtl_extra=mtl_extra, loader_opts=OPTS)
    ab.preview(m, tex, angles=((30, 200),))


def run():
    # Узел и шесть плеч — одна запечённая текстура, каждая деталь — свой OBJ.
    ab._clear_scene()
    m = ab.Model("essence_tube", seed=5)
    m.begin_piece("essence_tube_core", (0, 0, 0))
    knot(m)
    m.end_piece()
    for name, d in DIRS.items():
        m.begin_piece(f"essence_tube_arm_{name}", (0, 0, 0))
        arm(m, d)
        m.end_piece()
    m.pack()
    m.to_object()
    maps = ab.bake(m, floor=False)
    img = ab.paint(m, maps, STYLES)
    tex = ab.RES / "textures" / "block" / "essence_tube_obj.png"
    ab.save_png(img, tex)
    body = "arcanum:block/essence_tube_obj"
    textures = {k: body for k in m.materials} | {"particle": "arcanum:block/essence_tube"}
    ab.export_pieces(m, textures, out_rel="models/block", space="block", parent="minecraft:block/block", extra_opts=OPTS)
    ab.preview(m, tex, angles=((30, 200),))
    child = lambda n: ab.obj_json(f"models/block/{n}.obj", textures, **OPTS)
    ab.write_json(ab.RES / "models" / "item" / "essence_tube.json", {
        "loader": "neoforge:composite", "render_type": "minecraft:translucent",
        "children": {"core": child("essence_tube_core"), "north": child("essence_tube_arm_north"), "south": child("essence_tube_arm_south")},
        "display": {"gui": {"rotation": [30, 225, 0], "scale": [0.9, 0.9, 0.9]}, "ground": {"translation": [0, 3, 0], "scale": [0.4, 0.4, 0.4]}}})
    single("essence_valve_core", lambda mm: valve(mm, False), "arcanum:block/crucible_brass")
    single("essence_valve_core_closed", lambda mm: valve(mm, True), "arcanum:block/crucible_brass")
    single("filter_tube_core", filter_core, "arcanum:block/filter_tube_band", mtl_extra={"band": ["neoforge_TintIndex 0"]})
    return "tubes: узел, 6 плеч, вентиль ×2, фильтр"
