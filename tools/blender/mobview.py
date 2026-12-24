"""Быстрый просмотр мобов (п. 4.103): модель models/entity/<name>.json в позе покоя с текстурой, 4 ракурса, Cycles.
Запуск: blender --background --factory-startup --python mobview.py  (переменные MOBS=имя[:скин],..., OUT=папка)."""
import os, sys, math, json, pathlib
sys.path.insert(0, str(pathlib.Path("tools/blender").resolve()))
import bpy, bmesh
from mathutils import Matrix, Vector
import arcanum_blender as ab
import entity_ao as ea

OUT = pathlib.Path(os.environ["OUT"])
OUT.mkdir(parents=True, exist_ok=True)
MC = os.environ.get("MC") == "1"  # свет как в игре (п. 4.103)
HIDE = {"mist_heron": {"wing_r", "wing_l"}, "sun_scarab": {"wing_r", "wing_l"}}  # части, которые рендерер прячет в покое (hideWhen)


def walk(part, parent_m, tw, th, out, hide, ceil_uv=False, focus=None, fq=None, inside=False):
    if (part.get("float") and os.environ.get("FLOAT") != "1") or part["name"] in hide:
        return
    inside = inside or (focus is not None and part["name"] == focus)
    px, py, pz = part["pivot"]
    rx, ry, rz = (math.radians(a) for a in part.get("rotation", [0, 0, 0]))
    # п. 4.132: знак y тот же, что у ModelPart. GeckoLib берёт (−rx, −ry, rz) и отражает x точки поворота — вместе это ровно
    # поза Java. С п. 4.104 здесь стоял минус, и кольцо камней выглядело сомкнутым, а в игре стояло частоколом.
    from mathutils import Euler
    m = parent_m @ Matrix.Translation(Vector((px, py, pz))) @ Euler((rx, ry, rz), "XYZ").to_matrix().to_4x4()
    for c in part.get("cubes", []):
        for pts, uvs in ea.cube_quads(c, tw, th, ceil_uv):
            out.append(([m @ Vector(q) for q in pts], uvs))
            if inside and fq is not None:
                fq.extend(ea.to_blender(m @ Vector(q)) for q in pts)
    for ch in part.get("children", []):
        walk(ch, m, tw, th, out, hide, ceil_uv, focus, fq, inside)


VIEWS = [("f34", 18, -35), ("side", 8, -90), ("b34", 22, 145), ("front", 6, 0)]
if os.environ.get("VIEWS"):  # п. 4.104: только эти ракурсы
    VIEWS = [v for v in VIEWS if v[0] in os.environ["VIEWS"].split(",")]
for spec in os.environ["MOBS"].split(","):
    spec, _, focus = spec.partition("@")  # п. 4.104: моб@кость — крупный план этой кости (лица)
    focus = focus or None
    fq = []
    name, _, skin = spec.partition(":")
    skin = skin or ea.SKINS.get(name, [name])[0]
    # оружие и броня (п. 4.107, 4.115) лежат в tools/geo_src и textures/geo; SRCDIR и TEXDIR — взять из других папок
    gear = not (pathlib.Path(ea.MOBS[0]) / f"{name}.json").exists()
    src = pathlib.Path(os.environ.get("SRCDIR") or (pathlib.Path("tools/geo_src").resolve() if gear else ea.MOBS[0]))
    texdir = pathlib.Path(os.environ.get("TEXDIR") or (pathlib.Path("src/main/resources/assets/arcanum/textures/geo").resolve() if gear else ea.MOBS[1]))
    data = json.loads((src / f"{name}.json").read_text(encoding="utf-8"))
    tw, th = data["texture"]
    quads = []
    for part in data["parts"]:
        walk(part, Matrix.Identity(4), tw, th, quads, set(os.environ.get("HIDE", "").split(";")) | HIDE.get(name, set()), ea.geckolib(name),
             focus, fq)
    ab._clear_scene()
    for o in list(bpy.data.lights): bpy.data.lights.remove(o)
    for o in list(bpy.data.cameras): bpy.data.cameras.remove(o)
    bm = bmesh.new()
    uvl = bm.loops.layers.uv.new("UVMap")
    for pts, uvs in quads:
        vs = [bm.verts.new(ea.to_blender(p)) for p in pts]
        try:
            f = bm.faces.new(vs)
        except ValueError:
            continue
        for loop, (u, v) in zip(f.loops, uvs):
            loop[uvl].uv = (u, 1 - v)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    mat = bpy.data.materials.new("skin")
    mat.use_nodes = True
    nt = mat.node_tree
    nt.nodes.clear()
    out_n = nt.nodes.new("ShaderNodeOutputMaterial")
    bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Roughness"].default_value = 0.8
    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = bpy.data.images.load(str(texdir / f"{skin}.png"), check_existing=False)
    tex.interpolation = "Closest"
    nt.links.new(tex.outputs[0], bsdf.inputs["Base Color"])
    nt.links.new(tex.outputs[1], bsdf.inputs["Alpha"])
    nt.links.new(bsdf.outputs[0], out_n.inputs[0])
    if MC:
        # свет как у сущностей в игре: плоский, два направленных света мира (0.2, 1, -0.7) и (-0.2, 1, 0.7),
        # 0.4 рассеянного + 0.6 направленного, без теней и отражений — так видны ступени и швы, что даст игра
        # (мир → Blender: x → x, y → z, z → −y; моб смотрит на юг, +z мира)
        geo_n = nt.nodes.new("ShaderNodeNewGeometry")
        acc = None
        for lx, ly, lz in ((0.2, 0.7, 1.0), (-0.2, -0.7, 1.0)):
            n = (lx * lx + ly * ly + lz * lz) ** 0.5
            dot = nt.nodes.new("ShaderNodeVectorMath"); dot.operation = "DOT_PRODUCT"
            dot.inputs[1].default_value = (lx / n, ly / n, lz / n)
            nt.links.new(geo_n.outputs["Normal"], dot.inputs[0])
            mx = nt.nodes.new("ShaderNodeMath"); mx.operation = "MAXIMUM"; mx.inputs[1].default_value = 0.0
            nt.links.new(dot.outputs["Value"], mx.inputs[0])
            if acc is None:
                acc = mx
            else:
                add = nt.nodes.new("ShaderNodeMath"); add.operation = "ADD"
                nt.links.new(acc.outputs[0], add.inputs[0]); nt.links.new(mx.outputs[0], add.inputs[1]); acc = add
        lit = nt.nodes.new("ShaderNodeMath"); lit.operation = "MULTIPLY_ADD"
        lit.inputs[1].default_value, lit.inputs[2].default_value = 0.6, 0.4
        lit.use_clamp = True
        nt.links.new(acc.outputs[0], lit.inputs[0])
        mul = nt.nodes.new("ShaderNodeVectorMath"); mul.operation = "SCALE"
        nt.links.new(tex.outputs[0], mul.inputs[0]); nt.links.new(lit.outputs[0], mul.inputs["Scale"])
        em = nt.nodes.new("ShaderNodeEmission")
        nt.links.new(mul.outputs[0], em.inputs[0])
        # прозрачные пиксели вырезаются, как в игре (cutout), а не чернеют
        cut = nt.nodes.new("ShaderNodeMath"); cut.operation = "GREATER_THAN"; cut.inputs[1].default_value = 0.1
        nt.links.new(tex.outputs[1], cut.inputs[0])
        mix = nt.nodes.new("ShaderNodeMixShader")
        nt.links.new(cut.outputs[0], mix.inputs[0])
        nt.links.new(nt.nodes.new("ShaderNodeBsdfTransparent").outputs[0], mix.inputs[1])
        nt.links.new(em.outputs[0], mix.inputs[2])
        nt.links.new(mix.outputs[0], out_n.inputs[0])
    if os.environ.get("BODY") == "1":  # п. 4.115: броня на манекене — тело игрока ровным цветом, глаза на лице
        bodies = [((-4, 24, -4), (4, 32, 4), 0), ((-4, 12, -2), (4, 24, 2), 1), ((-8, 12, -2), (-4, 24, 2), 1), ((4, 12, -2), (8, 24, 2), 1),
                  ((-4, 0, -2), (0, 12, 2), 1), ((0, 0, -2), (4, 12, 2), 1), ((-3, 27, -4.03), (-1, 28, -3.9), 2), ((1, 27, -4.03), (3, 28, -3.9), 2)]
        bodies = [b for i, b in enumerate(bodies) if str(i) not in os.environ.get("BODYHIDE", "1;2;3;4;5").split(";")]   # торс, руки и ноги под бронёй скрыты
        first = len(bm.faces)
        bm.faces.ensure_lookup_table()
        for (x0, y0, z0), (x1, y1, z1), mi in bodies:
            P = [Vector((x, z, y)) / 16 for x in (x0, x1) for y in (y0, y1) for z in (z0, z1)]
            vs = [bm.verts.new(q) for q in P]
            for idx in ((0, 1, 3, 2), (4, 6, 7, 5), (0, 4, 5, 1), (2, 3, 7, 6), (0, 2, 6, 4), (1, 5, 7, 3)):
                bm.faces.new([vs[i] for i in idx]).material_index = mi + 1
        bm.to_mesh(me)
    me.materials.append(mat)
    for col in ((0.62, 0.40, 0.28, 1), (0.25, 0.42, 0.42, 1), (0.05, 0.04, 0.12, 1)):
        bmat = bpy.data.materials.new("body")
        bmat.use_nodes = True
        bmat.node_tree.nodes["Principled BSDF"].inputs[0].default_value = col
        me.materials.append(bmat)
    obj = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(obj)
    sc = bpy.context.scene
    ab._setup_cycles(8)
    sc.render.resolution_x = sc.render.resolution_y = int(os.environ.get("RES", "440"))
    if MC:
        sc.view_settings.view_transform = "Standard"
    sc.world.use_nodes = True
    bg = sc.world.node_tree.nodes.get("Background")
    bg.inputs[0].default_value = (0.62, 0.72, 0.86, 1)
    bg.inputs[1].default_value = 0.55
    sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
    sun.data.energy = 2.4
    sun.rotation_euler = (math.radians(40), math.radians(-20), math.radians(-35))
    sc.collection.objects.link(sun)
    lo, hi = ab._bounds(obj)
    if fq:
        flo = Vector(tuple(min(p[i] for p in fq) for i in range(3)))
        fhi = Vector(tuple(max(p[i] for p in fq) for i in range(3)))
    centre = (lo + hi) / 2 if not fq else (flo + fhi) / 2
    span = max(hi.x - lo.x, hi.y - lo.y, hi.z - lo.z) if not fq else max(fhi.x - flo.x, fhi.y - flo.y, fhi.z - flo.z) * 1.15
    fl = bpy.data.meshes.new("pfloor")
    bmf = bmesh.new()
    bmesh.ops.create_grid(bmf, x_segments=1, y_segments=1, size=span * 2)
    bmf.to_mesh(fl)
    fo = bpy.data.objects.new("pfloor", fl)
    fm = bpy.data.materials.new("pfloor"); fm.use_nodes = True
    fm.node_tree.nodes["Principled BSDF"].inputs[0].default_value = (0.36, 0.42, 0.3, 1)
    fl.materials.append(fm)
    fo.location = (centre.x, centre.y, min(0.0, lo.z))
    sc.collection.objects.link(fo)
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    cam.data.type = "ORTHO"
    cam.data.ortho_scale = span * 1.05
    sc.collection.objects.link(cam)
    sc.camera = cam
    for tag, elev, azim in VIEWS:
        e, a = math.radians(elev), math.radians(azim)
        d = Vector((math.cos(e) * math.sin(a), -math.cos(e) * math.cos(a), math.sin(e)))
        cam.location = centre + d * 4 * max(1.0, span)
        cam.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler()
        sc.render.filepath = str(OUT / f"{skin}{'_' + focus if focus else ''}_{tag}.png")
        bpy.ops.render.render(write_still=True)
    print("MOBVIEW", name, skin, len(quads) // 6, "кубов", flush=True)
