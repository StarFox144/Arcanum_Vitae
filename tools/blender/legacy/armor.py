"""Броня Эфирной стали и Пустоты (п. 4.45): кубическая — пластины-бруски, как у моделей Minecraft, сетка в полпикселя
(32 пикселя текстуры на блок). Детали стоят на манекене в позициях частей человеческой модели (шея — начало
координат, голова вверх, лицо к +Y, правая рука — −X), запекаются вместе, а пишутся каждая в осях своей части;
слой ObjArmor рисует их на игроках, стойках и мобах.

- шлем: короб с забралом и смотровой щелью, налобная пластина, гребень, нащёчники, камень на лбу;
- кираса: нагрудник, воротник, камень в оправе, пояс-лама; наплечники в два слоя с окантовкой, наручи с поясом;
- поножи: пояс с пряжкой, набедренные пластины спереди и с боков, набедренники с наколенниками;
- сапоги: голенища с манжетой, носок, подошва."""
import numpy as np

import arcanum_blender as ab

SETS = {
    "ether_steel": dict(metal=[0x161A26, 0x34405A, 0x56688A, 0x86A0C2, 0xBCD2EC, 0xF0F8FF], trim="brass",
                        gem=[0x0A3A3A, 0x146060, 0x208A88, 0x38B4AE, 0x6CDAD2, 0xB8F4EE], veins=False),
    "void": dict(metal=[0x07050C, 0x120C1E, 0x1E1630, 0x2C2244, 0x3E3260, 0x584A82],
                 trim=[0x1A120A, 0x3A2A14, 0x5E4620, 0x86662E, 0xA8843E, 0xC8A456],
                 gem=[0x063028, 0x0E5244, 0x187A64, 0x28A486, 0x50CCA8, 0x9CF0D4], veins=True),
}
SLIT = [0x020204, 0x06060A, 0x0C0C12, 0x14141C, 0x1C1C26, 0x262632]
SOLE = [0x120806, 0x22120C, 0x341C12, 0x46281A, 0x583422, 0x6A402C]


def mirror(lo, hi, sign):
    if sign < 0:
        return lo, hi
    return (-hi[0], lo[1], lo[2]), (-lo[0], hi[1], hi[2])


def off(p, o):
    return (p[0] + o[0], p[1] + o[1], p[2] + o[2])


def cube(m, lo, hi, mat, o=(0, 0, 0), sign=-1, open=()):
    a, b = mirror(lo, hi, sign)
    m.box(off(a, o), off(b, o), mat, open=open)


def helmet(m, name):
    m.begin_piece(f"{name}_helmet", (0, 0, 0))
    cube(m, (-4.5, -4.5, -0.5), (4.5, 4.5, 8.5), "metal", open=("-z",))
    cube(m, (-5.0, 4.5, 4.5), (5.0, 5.0, 6.0), "trim")
    cube(m, (-4.0, 4.5, 1.5), (4.0, 5.0, 4.5), "metal")
    cube(m, (-3.5, 5.0, 3.0), (3.5, 5.5, 4.0), "slit")
    cube(m, (-0.5, 5.0, 1.5), (0.5, 5.5, 3.0), "slit")
    cube(m, (-0.5, -4.0, 8.5), (0.5, 4.5, 10.0), "trim")
    cube(m, (-0.5, -3.0, 10.0), (0.5, 3.0, 10.5), "trim")
    for sign in (-1, 1):
        cube(m, (-5.0, 0.5, -0.5), (-4.5, 4.5, 3.5), "metal", sign=sign)
    cube(m, (-1.0, 5.0, 6.0), (1.0, 5.5, 7.5), "trim")
    cube(m, (-0.5, 5.5, 6.5), (0.5, 6.0, 7.0), "gem")
    m.end_piece()


def chest(m, name):
    m.begin_piece(f"{name}_chest_body", (0, 0, 0))
    cube(m, (-4.5, -2.5, -11.5), (4.5, 3.0, 0.5), "metal", open=("-z",))
    cube(m, (-4.0, 3.0, -7.5), (4.0, 3.5, -0.5), "metal")
    cube(m, (-3.5, -2.0, 0.5), (3.5, 2.5, 1.5), "trim")
    cube(m, (-1.5, 3.5, -5.0), (1.5, 4.0, -2.0), "trim")
    cube(m, (-1.0, 4.0, -4.5), (1.0, 4.5, -2.5), "gem")
    cube(m, (-5.0, -3.0, -10.0), (5.0, 3.5, -8.5), "trim")
    cube(m, (-0.5, 3.0, -8.5), (0.5, 3.5, -7.5), "metal")
    m.end_piece()
    for sign, side in ((-1, "right"), (1, "left")):
        o = (5 * sign, 0, -2)
        m.begin_piece(f"{name}_chest_{side}_arm", o)
        cube(m, (-4.0, -3.0, -2.5), (1.5, 3.0, 3.0), "metal", o, sign)
        cube(m, (-4.5, -3.5, -3.0), (2.0, 3.5, -2.5), "trim", o, sign)
        cube(m, (-4.0, -3.0, -4.5), (1.5, 3.0, -3.0), "metal", o, sign)
        cube(m, (-3.5, -2.5, -10.0), (1.5, 2.5, -5.5), "metal", o, sign)
        cube(m, (-4.0, -3.0, -6.5), (2.0, 3.0, -5.5), "trim", o, sign)
        cube(m, (-4.5, -1.0, 0.0), (-4.0, 1.0, 1.5), "trim", o, sign)
        m.end_piece()


def legs(m, name):
    m.begin_piece(f"{name}_legs_body", (0, 0, 0))
    cube(m, (-4.5, -2.5, -12.5), (4.5, 3.0, -10.5), "trim")
    cube(m, (-1.0, 3.0, -12.0), (1.0, 3.5, -11.0), "metal")
    for sign in (-1, 1):
        cube(m, (-4.5, 2.5, -15.5), (-0.5, 3.0, -12.0), "metal", sign=sign)
        cube(m, (-5.0, -2.0, -15.0), (-4.5, 2.0, -12.0), "metal", sign=sign)
    m.end_piece()
    for sign, side in ((-1, "right"), (1, "left")):
        o = (1.9 * sign, 0, -12)
        m.begin_piece(f"{name}_legs_{side}_leg", o)
        m.box(off((-2.5, -2.5, -7.0), o), off((2.5, 3.0, 0.0), o), "metal")
        m.box(off((-1.5, 3.0, -8.5), o), off((1.5, 3.5, -6.0), o), "metal")
        m.box(off((-0.5, 3.5, -7.5), o), off((0.5, 4.0, -7.0), o), "trim")
        m.end_piece()


def boots(m, name):
    for sign, side in ((-1, "right"), (1, "left")):
        o = (1.9 * sign, 0, -12)
        m.begin_piece(f"{name}_boots_{side}_leg", o)
        m.box(off((-2.5, -2.5, -12.0), o), off((2.5, 3.0, -7.5), o), "metal", open=("+z",))
        m.box(off((-3.0, -3.0, -8.0), o), off((3.0, 3.5, -7.0), o), "trim")
        m.box(off((-2.5, 3.0, -12.0), o), off((2.5, 4.5, -10.0), o), "metal")
        m.box(off((-3.0, -3.0, -12.5), o), off((3.0, 5.0, -12.0), o), "sole")
        m.end_piece()


def decorate_for(veins):
    def decorate(m, maps, img, ids):
        if not veins or "metal" not in m.materials:
            return
        pos = maps["position"][..., :3]
        n = ab.value_noise(np.floor(pos * 32) / 32 * np.array([1.0, 1.0, 0.6]), 5, 11)
        vein = (ids == m.materials.index("metal")) & (np.abs(n - 0.5) < 0.03)
        img[vein, :3] = (0x3C, 0xD8, 0xB4)
    return decorate


def styles(kind):
    st = SETS[kind]
    return {
        "metal": dict(pal=st["metal"], base=3.1, ao=2.2, top=0.6, edge=1.6, dents=0.5, noise=0.7),
        "trim": dict(pal=st["trim"], base=3.0, ao=2.0, top=0.6, edge=1.4, dents=0.3, noise=0.6),
        "gem": dict(pal=st["gem"], base=3.4, ao=0.5, top=0.6, edge=1.0, dents=0.0, noise=0.3),
        "slit": dict(pal=SLIT, base=1.5, ao=0.5, top=0.2, edge=0.2, dents=0.0, noise=0.4),
        "sole": dict(pal=SOLE, base=2.6, ao=1.2, top=0.4, edge=0.6, dents=0.4, noise=0.6),
    }


SLOTS = {"helmet": helmet, "chestplate": chest, "leggings": legs, "boots": boots}


def run():
    out = []
    for kind in SETS:
        for slot, builder in SLOTS.items():
            ab._clear_scene()
            m = ab.Model(f"{kind}_{slot}", seed=sum(map(ord, kind + slot)))
            builder(m, kind)
            size = m.pack(margin=1)
            m.to_object()
            maps = ab.bake(m, floor=False)
            img = ab.paint(m, maps, styles(kind), decorate_for(SETS[kind]["veins"]))
            tex_path = ab.RES / "textures" / "item" / "armor_obj" / f"{kind}_{slot}.png"
            ab.save_png(img, tex_path)
            body = f"arcanum:item/armor_obj/{kind}_{slot}"
            ab.export_pieces(m, {k: body for k in m.materials} | {"particle": body})
            ab.preview(m, tex_path, angles=((15, 200),))
            out.append(f"{kind}_{slot} {len(m.bm.faces)}/{size[0]}×{size[1]}")
    return "armor: " + ", ".join(out)
