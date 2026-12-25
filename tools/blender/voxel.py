"""Кубическая стилистика (п. 4.45): модели из кубиков (как в Minecraft) с собственной запечённой текстурой.

Исходник — JSON-модель из кубиков (её пишет GenArt в tools/blender/src/, или ручной файл). Для каждой модели:
  1. элементы (с поворотами) → грани в Blender; у каждой грани — свой остров текстуры модели, 32 пикселя на блок;
  2. в остров переносятся пиксели исходной текстуры по правилам UV Minecraft (направление, uv, поворот грани);
  3. Cycles запекает затенение (AO) — в углах, стыках и под деталями, ступенями, без размытия;
  4. грани с оттенком (tintindex), с анимированной текстурой (вода) и светящиеся оставлены на исходных текстурах —
     оттенок эссенции, анимация и свечение работают как раньше; светящиеся грани модели — материал с Ka 1;
  5. экспорт: OBJ + MTL + JSON (display, render_type и прочее — из исходника).

Запуск: blender --background --factory-startup --python tools/blender/build.py -- voxel [имена…]
Без имён — все модели из tools/blender/models.txt."""
import json
import math
import pathlib
import zipfile

import bmesh
import bpy
import numpy as np
from mathutils import Matrix, Vector

import arcanum_blender as ab

SRC = ab.ROOT / "tools" / "blender" / "src"
CACHE = ab.ROOT / "tools" / "blender" / "cache"
JAR = next((ab.ROOT / "build" / "moddev" / "artifacts").glob("neoforge-*-client-extra-aka-minecraft-resources.jar"), None)
PX_DEFAULT = 32
SKIP_PREFIX = ("armor",)


# ---------- исходные модели и текстуры ----------
def read_model(sub, name):
    for base in (SRC / sub, ab.RES / "models" / sub):
        p = base / f"{name}.json"
        if p.exists():
            data = json.loads(p.read_text(encoding="utf-8"))
            if data.get("loader") in ("neoforge:obj", "neoforge:composite"):
                continue
            return data
    return None


def resolve(sub, name):
    """Слияние с родителями мода: текстуры (ребёнок важнее), элементы и display — ближайшие."""
    data = read_model(sub, name)
    if data is None:
        return None
    chain = [data]
    parent = data.get("parent", "")
    while parent.startswith("arcanum:"):
        psub, pname = parent[len("arcanum:"):].split("/", 1)
        pdata = read_model(psub, pname)
        if pdata is None:
            break
        chain.append(pdata)
        parent = pdata.get("parent", "")
    out = {"parent": parent or "minecraft:block/block", "textures": {}}
    for d in reversed(chain):
        out["textures"].update(d.get("textures", {}))
        for k in ("elements", "display", "render_type", "ambientocclusion", "gui_light", "arcanum_px", "arcanum_edge"):
            if k in d:
                out[k] = d[k]
    return out


def tex_ref(textures, ref):
    seen = 0
    while ref.startswith("#") and seen < 8:
        ref = textures.get(ref[1:], "minecraft:missingno")
        seen += 1
    return ref


_IMG = {}


def load_tex(rl):
    """RGBA-массив текстуры (первый кадр анимации) и признак анимации."""
    if rl in _IMG:
        return _IMG[rl]
    ns, path = rl.split(":", 1) if ":" in rl else ("minecraft", rl)
    if ns == "arcanum":
        p = ab.RES / "textures" / f"{path}.png"
        anim = (ab.RES / "textures" / f"{path}.png.mcmeta").exists()
    else:
        p = CACHE / ns / f"{path}.png"
        member = f"assets/{ns}/textures/{path}.png"
        anim = False
        if JAR and not p.exists():
            with zipfile.ZipFile(JAR) as z:
                if member in z.namelist():
                    p.parent.mkdir(parents=True, exist_ok=True)
                    p.write_bytes(z.read(member))
        if JAR:
            with zipfile.ZipFile(JAR) as z:
                anim = (member + ".mcmeta") in z.namelist()
    if not p.exists():
        arr = np.full((16, 16, 4), (255, 0, 255, 255), dtype=np.uint8)
    else:
        img = bpy.data.images.load(str(p), check_existing=True)
        w, h = img.size
        a = np.empty(w * h * 4, dtype=np.float32)
        img.pixels.foreach_get(a)
        arr = (a.reshape(h, w, 4)[::-1] * 255 + 0.5).astype(np.uint8)
        bpy.data.images.remove(img)
        if h > w:
            arr = arr[:w]
    _IMG[rl] = (arr, anim)
    return _IMG[rl]


# ---------- геометрия граней по правилам Minecraft ----------
def face_corners(d, f, t):
    """Углы грани (TL, TR, BR, BL — как видно снаружи) в координатах модели Minecraft."""
    (x0, y0, z0), (x1, y1, z1) = f, t
    return {
        "north": [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)],
        "south": [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
        "east": [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)],
        "west": [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)],
        "up": [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
        "down": [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
    }[d]


def auto_uv(d, f, t):
    (x0, y0, z0), (x1, y1, z1) = f, t
    return {"north": [16 - x1, 16 - y1, 16 - x0, 16 - y0], "south": [x0, 16 - y1, x1, 16 - y0],
            "east": [16 - z1, 16 - y1, 16 - z0, 16 - y0], "west": [z0, 16 - y1, z1, 16 - y0],
            "up": [x0, z0, x1, z1], "down": [x0, 16 - z1, x1, 16 - z0]}[d]


def rotate_fn(rot):
    """Поворот элемента; список — несколько поворотов подряд (п. 4.128: наклонные ноги треноги), такие модели — только для запекания."""
    if not rot:
        return lambda p: p
    if isinstance(rot, list):
        steps = [rotate_fn(r) for r in rot]

        def chain(p):
            for step in steps:
                p = step(p)
            return p
        return chain
    ax = rot.get("axis", "y")
    ang = math.radians(rot.get("angle", 0))
    o = Vector(rot.get("origin", [8, 8, 8]))
    m = Matrix.Rotation(ang, 3, ax.upper())
    sc = Vector((1, 1, 1))
    if rot.get("rescale"):
        k = 1 / math.cos(ang) if abs(math.cos(ang)) > 1e-6 else 1
        sc = Vector([1 if a == ax else k for a in "xyz"])
    return lambda p: tuple(m @ (Vector((sc.x * (p[0] - o.x), sc.y * (p[1] - o.y), sc.z * (p[2] - o.z)))) + o)


def to_blender(p):
    """Оси модели Minecraft → Blender: x → x, y → z, z → 16 − y (единицы дизайна)."""
    return Vector((p[0], 16 - p[2], p[1])) * ab.U


class Face:
    def __init__(self, corners, uvs, tex, size):
        self.corners, self.uvs, self.tex, self.size = corners, uvs, tex, size


def _inside(quad, x, z):
    """Точка внутри выпуклого четырёхугольника (x, z), обход любой."""
    signs = [(b[0] - a[0]) * (z - a[1]) - (b[1] - a[1]) * (x - a[0]) for a, b in zip(quad, quad[1:] + quad[:1])]
    return all(v >= -1e-9 for v in signs) or all(v <= 1e-9 for v in signs)


def _lids(faces, fc):
    """Горизонтальные грани, что лежат на волосок (до 0,06 пикселя) над этой и глядят туда же."""
    def level(f):
        ys = [c[2] / ab.U for c in f.corners]   # оси Blender: высота третья
        return ys[0] if max(ys) - min(ys) < 1e-3 else None
    y = level(fc)
    if y is None:
        return []
    side = 1 if fc.dir == "up" else -1
    out = []
    for o in faces:
        if o is not fc and o.dir == fc.dir:
            h = level(o)
            if h is not None and 2e-3 < (h - y) * side <= 0.06:
                out.append([(c[0], c[1]) for c in o.corners])
    return out


def build(model, name):
    """Грани модели: запекаемые (свой остров) и сквозные (исходная текстура: оттенок, анимация)."""
    textures = model["textures"]
    baked, through = [], []
    for el in model.get("elements", []):
        f, t = el["from"], el["to"]
        rot = rotate_fn(el.get("rotation"))
        glow = bool(el.get("neoforge_data", {}).get("block_light")) or el.get("shade") is False and "neoforge_data" in el
        for d, face in el.get("faces", {}).items():
            ref = tex_ref(textures, face.get("texture", "#missing"))
            uv = face.get("uv") or auto_uv(d, f, t)
            u0, v0, u1, v1 = uv
            corner_uv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
            r = (face.get("rotation", 0) // 90) % 4
            corner_uv = [corner_uv[(k - r) % 4] for k in range(4)]
            pts = face_corners(d, f, t)
            w = (Vector(pts[1]) - Vector(pts[0])).length / 16
            h = (Vector(pts[3]) - Vector(pts[0])).length / 16
            corners = [to_blender(rot(p)) for p in pts]
            arr, anim = load_tex(ref)
            tint = face.get("tintindex")
            fc = Face(corners, corner_uv, ref, (w, h))
            fc.glow, fc.tint, fc.anim = glow, tint, anim
            fc.dir, fc.edge = d, 0 if glow else model.get("arcanum_edge", {}).get(face.get("texture", "").lstrip("#"), 0)
            (through if (tint is not None or anim) else baked).append(fc)
    return baked, through


def make_mesh(name, faces, mats, uv_fn):
    bm = bmesh.new()
    uvl = bm.loops.layers.uv.new("UVMap")
    for i, fc in enumerate(faces):
        vs = [bm.verts.new(c) for c in (fc.corners[0], fc.corners[3], fc.corners[2], fc.corners[1])]
        try:
            bf = bm.faces.new(vs)
        except ValueError:
            continue
        bf.material_index = mats(fc)
        bf.smooth = False
        for loop, k in zip(bf.loops, (0, 3, 2, 1)):
            loop[uvl].uv = uv_fn(i, k)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    return me


def convert(sub, name):
    model = resolve(sub, name)
    if model is None or not model.get("elements"):
        return f"{name}: нет исходника"
    ab._clear_scene()
    baked, through = build(model, name)
    PX = model.get("arcanum_px", PX_DEFAULT)   # п. 4.139: приборы — 16 пикселей на блок, как ванильные блоки
    # Раскладка островов: размер грани в пикселях — по её размеру (32 пикселя на блок), минимум 1.
    m = ab.Model(name)
    m.px = PX
    rects = []
    for fc in baked:
        part = ab.Part("baked")
        part.face = fc
        m.parts.append(part)
        w, h = max(fc.size[0], 1 / PX), max(fc.size[1], 1 / PX)
        part.loops = [(k, u, v) for k, (u, v) in enumerate(((0, 0), (w, 0), (w, h), (0, h)))]
    # Раскладка — полками Model.pack; UV углов граней складываем в словарь через «петли»-заглушки.
    uv_store = {}
    m.uv = "uv"

    class Loop:
        def __init__(self, part_i, k):
            self.part_i, self.k = part_i, k

        def __getitem__(self, layer):
            return self

        @property
        def uv(self):
            return uv_store[(self.part_i, self.k)]

        @uv.setter
        def uv(self, value):
            uv_store[(self.part_i, self.k)] = tuple(value)
    for i, part in enumerate(m.parts):
        part.loops = [(Loop(i, k), u, v) for (k, u, v) in part.loops]
    if m.parts:
        W, H = m.pack(margin=2)
    else:
        W, H = 16, 16
    img = np.zeros((H, W, 4), dtype=np.uint8)
    # Скосы восьмигранников лежат на 0,02 ниже прямых плит, их хвосты спрятаны (п. 4.139). Спрятанный пиксель запекался
    # чёрным и торчал зубчиком из-под соседа: такие пиксели берут затенение у открытых, светлой кромки у таких граней нет.
    lids = {i: _lids(baked, fc) for i, fc in enumerate(baked) if fc.dir in ("up", "down")}
    hidden = {}
    # Пиксели исходных текстур в острова (билинейно по углам → ближайший пиксель источника).
    for i, part in enumerate(m.parts):
        fc = part.face
        uvs = [uv_store[(i, k)] for k in range(4)]
        tp = [np.array((u * W, (1 - v) * H)) for u, v in uvs]
        e1, e2 = tp[1] - tp[0], tp[3] - tp[0]
        n1, n2 = max(float(e1 @ e1), 1e-9), max(float(e2 @ e2), 1e-9)
        xs = [q[0] for q in tp]
        ys = [q[1] for q in tp]
        x0, x1 = int(round(min(xs))), int(round(max(xs)))
        y0, y1 = int(round(min(ys))), int(round(max(ys)))
        arr, _ = load_tex(fc.tex)
        th, tw = arr.shape[:2]
        (a_u, a_v), (b_u, b_v), (c_u, c_v), (d_u, d_v) = fc.uvs
        for yy in range(y0 - 2, max(y1, y0 + 1) + 2):
            for xx in range(x0 - 2, max(x1, x0 + 1) + 2):
                if not (0 <= xx < W and 0 <= yy < H):
                    continue
                q = np.array((xx + 0.5, yy + 0.5)) - tp[0]
                fx = min(max(float(q @ e1) / n1, 0.001), 0.999)
                fy = min(max(float(q @ e2) / n2, 0.001), 0.999)
                top = (a_u + (b_u - a_u) * fx, a_v + (b_v - a_v) * fx)
                bot = (d_u + (c_u - d_u) * fx, d_v + (c_v - d_v) * fx)
                su = top[0] + (bot[0] - top[0]) * fy
                sv = top[1] + (bot[1] - top[1]) * fy
                sx = min(tw - 1, max(0, int(su / 16 * tw)))
                sy = min(th - 1, max(0, int(sv / 16 * th)))
                inside = x0 <= xx < max(x1, x0 + 1) and y0 <= yy < max(y1, y0 + 1)
                if inside or img[yy, xx, 3] == 0:
                    img[yy, xx] = arr[sy, sx]
                    if lids.get(i) and inside:
                        ca, cb, cc, cd = (np.array(c, float) for c in fc.corners)
                        pt = (ca + (cb - ca) * fx) * (1 - fy) + (cd + (cc - cd) * fx) * fy
                        hidden.setdefault(i, ([], []))[0 if any(_inside(q4, pt[0], pt[1]) for q4 in lids[i]) else 1].append((yy, xx))
                    if fc.edge and not lids.get(i):   # кромка детали: верх светлее, низ темнее (у горизонтальных граней — светлая рамка)
                        cw, ch = max(1, round(fc.size[0] * PX)), max(1, round(fc.size[1] * PX))
                        cx, cy, side = min(cw - 1, int(fx * cw)), min(ch - 1, int(fy * ch)), fc.dir not in ("up", "down")
                        k = 0.0
                        if ch >= 3 or side and ch == 2:
                            k = fc.edge if cy == 0 else (-fc.edge if side else fc.edge) if cy == ch - 1 else 0.0
                        if not k and cw >= 4:
                            k = fc.edge * (0.5 if side else 1) if cx == 0 else fc.edge * (-0.5 if side else 1) if cx == cw - 1 else 0.0
                        if k:
                            img[yy, xx, :3] = np.clip(img[yy, xx, :3] * (1 + k), 0, 255).astype(np.uint8)
    # Меши: запекаемый и сквозной (оба участвуют в затенении).
    baked_mats = ["baked", "baked_glow"]
    me = make_mesh(name, baked, lambda fc: 1 if fc.glow else 0, lambda i, k: uv_store[(i, k)])
    for mname in baked_mats:
        me.materials.append(bpy.data.materials.get(mname) or bpy.data.materials.new(mname))
    obj = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(obj)
    th_keys = []
    for fc in through:
        key = (fc.tex, fc.tint, fc.glow)
        if key not in th_keys:
            th_keys.append(key)
    tex_names = {}
    for key in th_keys:
        tex_names[key] = f"t{len(tex_names)}"

    def thru_uv(i, k):
        u, v = through[i].uvs[k]
        return (u / 16, 1 - v / 16)
    me2 = make_mesh(name + "_t", through, lambda fc: th_keys.index((fc.tex, fc.tint, fc.glow)), thru_uv)
    for key in th_keys:
        me2.materials.append(bpy.data.materials.new(tex_names[key]))
    obj2 = bpy.data.objects.new(name + "_t", me2)
    bpy.context.scene.collection.objects.link(obj2)
    # Затенение.
    if m.parts:
        m.obj = obj
        m.size = (W, H)
        m.materials = baked_mats
        maps = ab.bake(m, floor=(sub == "block"))
        ao = maps["ao"][..., 0].copy()
        for under, free in hidden.values():
            if under and free:
                light = float(np.mean([ao[q] for q in free]))
                for q in under:
                    ao[q] = light
        shade = 1 - 0.55 * (1 - np.clip(ao, 0, 1))
        shade = np.round(shade * 8) / 8
        rgb = img[..., :3].astype(np.float32) * shade[..., None]
        img[..., :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    tex_dir = "block" if sub == "block" else "item"
    tex_path = ab.RES / "textures" / tex_dir / "baked" / f"{name}.png"
    ab.save_png(img, tex_path)
    # Экспорт.
    out = ab.RES / "models" / sub
    with open(out / f"{name}.mtl", "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# {name}: запечено tools/blender/voxel.py (п. 4.45)\n")
        for mname in baked_mats:
            f.write(f"newmtl {mname}\nKd 1 1 1\nKa {'1 1 1' if mname.endswith('glow') else '0 0 0'}\nmap_Kd #baked\n\n")
        for key in th_keys:
            tex, tint, glow = key
            f.write(f"newmtl {tex_names[key]}\nKd 1 1 1\nKa {'1 1 1' if glow else '0 0 0'}\nmap_Kd #{tex_names[key]}\n")
            if tint is not None:
                f.write(f"neoforge_TintIndex {tint}\n")
            f.write("\n")
    with open(out / f"{name}.obj", "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# {name}: запечено tools/blender/voxel.py (п. 4.45)\nmtllib {name}.mtl\no {name}\n")
        off = ab._write_obj_mesh(f, me, baked_mats, (0, 0, 0))
        if through:
            ab._write_obj_mesh(f, me2, [tex_names[k] for k in th_keys], off)
    textures = {"baked": f"arcanum:{tex_dir}/baked/{name}"}
    for key in th_keys:
        textures[tex_names[key]] = key[0]
    textures["particle"] = tex_ref(model["textures"], model["textures"].get("particle", "#baked")) if "particle" in model["textures"] \
        else textures["baked"]
    glow_any = any(fc.glow for fc in baked + through)
    data = {"parent": model["parent"] if model["parent"].startswith("minecraft:") else "minecraft:block/block"}
    data.update(ab.obj_json(f"models/{sub}/{name}.obj", textures, emissive_ambient=glow_any))
    for k in ("display", "render_type", "ambientocclusion", "gui_light"):
        if k in model:
            data[k] = model[k]
    ab.write_json(out / f"{name}.json", data)
    return f"{name}: {len(baked)}+{len(through)} граней, {W}×{H}"


def targets():
    names = []
    for line in (ab.ROOT / "tools" / "blender" / "models.txt").read_text(encoding="utf-8").splitlines():
        n = line.strip()
        if n and not n.startswith("#"):
            names.append(n)
    out = []
    for n in names:
        if n == "staff3d":
            for p in sorted((SRC / "item").glob("staff3d_*.json")):
                out.append(("item", p.stem))
            continue
        if (SRC / "item" / f"{n}.json").exists():
            out.append(("item", n))
        if (SRC / "block" / f"{n}.json").exists() or (ab.RES / "models" / "block" / f"{n}.json").exists():
            out.append(("block", n))
    return out


def run(only=None):
    done = []
    for sub, n in targets():
        if only and n not in only:
            continue
        done.append(convert(sub, n))
    return "voxel: " + "; ".join(done)
