"""Быстрый просмотр запечённых OBJ-моделей предметов (п. 4.107) без игры: верх модели (навершие посоха) спереди,
вполоборота и сбоку — Blender Workbench, текстура, студийный свет. Сердечник посоха без тонировки — тёмный.

    blender --background --factory-startup --python tools/blender/objview.py -- ПАПКА staff3d_void_silent,staff3d_oak_gold

Кадры — ПАПКА/<имя>_{front,f34,side}.png.
"""
import bpy, os, sys, math
from mathutils import Vector
args = sys.argv[sys.argv.index("--") + 1:]
out_dir, names = args[0], args[1].split(",")
R = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "assets", "arcanum"))
os.makedirs(out_dir, exist_ok=True)
# AZ=15,-15 — свои углы обхода; CULL=1 — задние грани не рисуются, как в игре: видно дыры и вывернутые грани
VIEWS = [(f"a{v}", float(v)) for v in os.environ["AZ"].split(",")] if os.environ.get("AZ") else [("front", 0), ("f34", 40), ("side", 90)]
scn = bpy.context.scene
scn.render.engine = "BLENDER_WORKBENCH"
scn.display.shading.light = "STUDIO"
scn.display.shading.color_type = "TEXTURE"
scn.display.shading.show_shadows = True
scn.display.shading.show_backface_culling = os.environ.get("CULL") == "1"
scn.render.resolution_x = scn.render.resolution_y = 520
scn.render.film_transparent = False
scn.world = bpy.data.worlds.new("w") if not scn.world else scn.world
scn.display.shading.background_type = "VIEWPORT"
scn.display.shading.background_color = (0.62, 0.74, 0.92)
cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
scn.collection.objects.link(cam)
scn.camera = cam
cam.data.type = "ORTHO"
cam.data.ortho_scale = 1.25
for name in names:
    for o in list(bpy.data.objects):
        if o.type == "MESH":
            bpy.data.objects.remove(o)
    kind = "item" if os.path.exists(f"{R}/models/item/{name}.obj") else "block"  # п. 4.113: и блоки целиком
    bpy.ops.wm.obj_import(filepath=f"{R}/models/{kind}/{name}.obj", forward_axis="NEGATIVE_Z", up_axis="Y")
    img = bpy.data.images.load(f"{R}/textures/{kind}/baked/{name}.png")
    img.colorspace_settings.name = "sRGB"
    mat = bpy.data.materials.new(name + "_m")
    mat.use_nodes = True
    nt = mat.node_tree
    tex = nt.nodes.new("ShaderNodeTexImage")
    tex.image = img
    tex.interpolation = "Closest"
    nt.links.new(tex.outputs["Color"], nt.nodes["Principled BSDF"].inputs["Base Color"])
    for o in bpy.context.selected_objects:
        o.data.materials.clear()
        o.data.materials.append(mat)
    tgt = Vector((0.5, -0.5, 1.47)) if kind == "item" else Vector((0.5, -0.5, 0.65))
    cam.data.ortho_scale = 1.25 if kind == "item" else 1.9
    for k, (vn, az) in enumerate(VIEWS):
        a = math.radians(az if kind == "item" else 180 + az)  # у блока лицо на север
        cam.location = tgt + Vector((math.sin(a) * 4, -math.cos(a) * 4, 0.35))
        cam.rotation_euler = (tgt - cam.location).to_track_quat("-Z", "Y").to_euler()
        scn.render.filepath = f"{out_dir}/{name}_{vn}.png"
        bpy.ops.render.render(write_still=True)
print("OBJVIEW done")
