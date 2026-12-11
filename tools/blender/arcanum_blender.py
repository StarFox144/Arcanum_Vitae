"""
Модели Arcanum в Blender (п. 4.44): геометрия строится скриптом, без ручной работы в окне Blender.

Конвейер одной модели:
  1. Геометрия — тела вращения (lathe), протяжки сечения вдоль пути (sweep), купола; у каждой детали свой материал
     (iron, brass, inner, ...). Координаты — в 1/16 блока, как в JSON-моделях; блок — куб 0…16, ось Z Blender —
     вверх (в игре это Y).
  2. Развёртка — своя: у тела вращения полоса «угол × длина профиля», у протяжки — «сечение × длина пути»,
     у донышек — проекция сверху. Острова раскладываются полками с плотностью ровно 32 пикселя на блок —
     как у текстур устройств из GenArt, чтобы модель не выделялась.
  3. Запекание в Cycles: затенение (AO, с полом под моделью), нормаль, положение, номер материала и выпуклость
     (pointiness) — в маленькую текстуру модели.
  4. Раскраска по запечённым данным палитрами мода (те же шесть ступеней, что в GenArt): ступень = основа +
     затенение + свет сверху + блик на рёбрах + шум по положению. Получается пиксель-арт, у которого
     тени и блики лежат точно по форме.
  5. Экспорт OBJ + MTL для загрузчика neoforge:obj и JSON-модели; превью-рендер для проверки без игры.

Запуск: tools/blender-…/blender.exe --background --factory-startup --python tools/blender/build.py -- <модели>
"""
import bpy
import bmesh
import json
import math
import pathlib
import random

import numpy as np
from mathutils import Vector

ROOT = pathlib.Path(__file__).resolve().parents[2]
RES = ROOT / "src" / "main" / "resources" / "assets" / "arcanum"
PREVIEW = pathlib.Path(__file__).resolve().parent / "preview"
PX_PER_BLOCK = 32
U = 1 / 16  # единица дизайна (1/16 блока) в блоках

PALETTES = {
    "iron": [0x141419, 0x22222A, 0x31313A, 0x42424D, 0x555562, 0x6C6C7A],
    "brass": [0x2E1E0C, 0x5A3E18, 0x8A6428, 0xB88A38, 0xDDB050, 0xF4D88A],
    "wood": [0x1C1109, 0x2A190E, 0x3A2414, 0x4B311C, 0x5E3F25, 0x744F2F],
    "stone": [0x1B1921, 0x292630, 0x383442, 0x494453, 0x5C5667, 0x716A7E],
    "rune": [0x3A1E78, 0x6A3AC8, 0x9A6CE0, 0xC8A8FF, 0xF0E6FF, 0xFFFFFF],
}


def rgb(c):
    return ((c >> 16) & 255, (c >> 8) & 255, c & 255)


class Part:
    """Остров развёртки: грани одной детали и их UV в блоках (до раскладки)."""

    def __init__(self, mat):
        self.mat = mat
        self.loops = []  # (loop, u, v) — u, v в блоках

    def add(self, loop, u, v):
        self.loops.append((loop, u, v))


class Model:
    def __init__(self, name, seed=1):
        self.name = name
        self.bm = bmesh.new()
        self.uv = self.bm.loops.layers.uv.new("UVMap")
        self.materials = []
        self.parts = []
        self.extra = {}  # отдельные объекты (жидкость): имя → (bmesh, материал)
        self.px = PX_PER_BLOCK  # пикселей текстуры на блок
        self.rnd = random.Random(seed)

    # ---------- детали (броня) ----------
    def begin_piece(self, name, pivot):
        """Всё, что построено до end_piece, — деталь name с точкой поворота pivot (единицы дизайна, оси Blender)."""
        if not hasattr(self, "pieces"):
            self.pieces = []
            self.piece_layer = self.bm.faces.layers.int.new("piece")
        self._piece_before = set(self.bm.faces)
        self.pieces.append((name, Vector(pivot)))

    def end_piece(self):
        idx = len(self.pieces)
        for f in self.bm.faces:
            if f not in self._piece_before:
                f[self.piece_layer] = idx

    # ---------- материалы и грани ----------
    def mat_index(self, mat):
        if mat not in self.materials:
            self.materials.append(mat)
        return self.materials.index(mat)

    def face(self, verts, part, uvs):
        f = self.bm.faces.new(verts)
        f.material_index = self.mat_index(part.mat)
        f.smooth = True
        for loop, (u, v) in zip(f.loops, uvs):
            part.add(loop, u, v)
        return f

    # ---------- тело вращения ----------
    def lathe(self, profile, mat, seg=24, origin=(8, 8, 0), axis=(0, 0, 1), phase=0.0, arc=1.0, uv="strip",
              cap_uv_scale=1.0):
        """Профиль [(r, h), ...] в единицах дизайна вращается вокруг оси. mat — один материал или список
        по отрезкам профиля. Точка с r == 0 — полюс (одна вершина). arc < 1 — неполный оборот (открытый)."""
        o = Vector(origin) * U
        a = Vector(axis).normalized()
        e1 = Vector((1, 0, 0)) if abs(a.x) < 0.9 else Vector((0, 1, 0))
        e1 = (e1 - a * a.dot(e1)).normalized()
        e2 = a.cross(e1)
        full = arc >= 0.999
        n = seg if full else seg + 1
        mats = mat if isinstance(mat, (list, tuple)) else [mat] * (len(profile) - 1)
        rings = []
        for (r, h) in profile:
            if r <= 1e-6:
                rings.append([self.bm.verts.new(o + a * h * U)])
                continue
            ring = []
            for j in range(n):
                t = phase + arc * 2 * math.pi * j / seg
                ring.append(self.bm.verts.new(o + a * h * U + (e1 * math.cos(t) + e2 * math.sin(t)) * r * U))
            rings.append(ring)
        # длина профиля — координата v; u — доля оборота × длина окружности по среднему радиусу острова
        lengths = [0.0]
        for i in range(1, len(profile)):
            (r0, h0), (r1, h1) = profile[i - 1], profile[i]
            lengths.append(lengths[-1] + math.hypot(r1 - r0, h1 - h0) * U)
        i = 0
        while i < len(profile) - 1:
            # остров — непрерывный участок профиля с одним материалом
            j = i
            while j + 1 < len(profile) - 1 and mats[j + 1] == mats[i]:
                j += 1
            part = Part(mats[i])
            self.parts.append(part)
            cap_part = None  # грани у полюса — свой остров с проекцией вдоль оси
            rmean = max(0.5, sum(profile[k][0] for k in range(i, j + 2)) / (j - i + 2))
            circ = 2 * math.pi * rmean * U * arc
            for k in range(i, j + 1):
                A, B = rings[k], rings[k + 1]
                v0, v1 = lengths[k] - lengths[i], lengths[k + 1] - lengths[i]
                segs = seg if full else seg
                for s in range(segs):
                    s1 = (s + 1) % n if full else s + 1
                    u0, u1 = circ * s / seg, circ * (s + 1) / seg
                    if len(A) == 1 and len(B) == 1:
                        continue
                    if uv == "planar" or len(A) == 1 or len(B) == 1:
                        if cap_part is None:
                            cap_part = Part(mats[i])
                            self.parts.append(cap_part)

                        def puv(vert):
                            p = vert.co - o
                            return (p.dot(e1) * cap_uv_scale + 0.5, p.dot(e2) * cap_uv_scale + 0.5)
                        if len(A) == 1:
                            vs = [A[0], B[s1], B[s]]
                        elif len(B) == 1:
                            vs = [A[s], A[s1], B[0]]
                        else:
                            vs = [A[s], A[s1], B[s1], B[s]]
                        self.face(vs, cap_part, [puv(v) for v in vs])
                    else:
                        self.face([A[s], A[s1], B[s1], B[s]], part, [(u0, v0), (u1, v0), (u1, v1), (u0, v1)])
            i = j + 1
        return rings

    # ---------- протяжка сечения вдоль пути ----------
    def sweep(self, path, radii, mat, seg=8, section=None, closed=False, cap0=False, cap1=False, twist=0.0, up=None):
        """Сечение (круг из seg точек или свой многоугольник [(x, y), ...] в единицах дизайна) протягивается
        вдоль пути [(x, y, z), ...]; radii — масштаб сечения в каждой точке. closed — путь замкнут (кольцо)."""
        pts = [Vector(p) * U for p in path]
        up_hint = None if up is None else Vector(up)
        if section is None:
            section = [(math.cos(2 * math.pi * k / seg), math.sin(2 * math.pi * k / seg)) for k in range(seg)]
        section_at = section if callable(section) else (lambda i, _s=section: _s)
        section = section_at(0)
        m = len(section)
        tangents = []
        for i in range(len(pts)):
            if closed:
                t = pts[(i + 1) % len(pts)] - pts[i - 1]
            else:
                t = pts[min(i + 1, len(pts) - 1)] - pts[max(i - 1, 0)]
            tangents.append(t.normalized())
        # параллельный перенос рамки — сечение не перекручивается на изгибах
        ref = up_hint if up_hint is not None else (Vector((0, 0, 1)) if abs(tangents[0].z) < 0.9 else Vector((1, 0, 0)))
        nrm = (ref - tangents[0] * tangents[0].dot(ref)).normalized()
        frames = []
        for i, t in enumerate(tangents):
            if i:
                nrm = (nrm - t * t.dot(nrm)).normalized()
            frames.append((nrm.copy(), t.cross(nrm)))
        rings = []
        for i, p in enumerate(pts):
            n1, n2 = frames[i]
            r = radii[i] if isinstance(radii, list) else radii
            rx, ry = r if isinstance(r, tuple) else (r, r)
            ang = twist * i
            ring = []
            for (sx, sy) in section_at(i):
                x = sx * math.cos(ang) - sy * math.sin(ang)
                y = sx * math.sin(ang) + sy * math.cos(ang)
                ring.append(self.bm.verts.new(p + (n1 * x * rx + n2 * y * ry) * U))
            rings.append(ring)
        part = Part(mat)
        self.parts.append(part)
        perim = []
        for i in range(len(rings)):
            r = radii[i] if isinstance(radii, list) else radii
            rx, ry = r if isinstance(r, tuple) else (r, r)
            perim.append(sum(math.hypot((section[(k + 1) % m][0] - section[k][0]) * rx, (section[(k + 1) % m][1] - section[k][1]) * ry)
                             for k in range(m)) * U)
        pmean = sum(perim) / len(perim)
        vlen = 0.0
        count = len(rings) if closed else len(rings) - 1
        for i in range(count):
            A, B = rings[i], rings[(i + 1) % len(rings)]
            dv = (pts[(i + 1) % len(pts)] - pts[i]).length
            for k in range(m):
                k1 = (k + 1) % m
                u0, u1 = pmean * k / m, pmean * (k + 1) / m
                self.face([A[k], A[k1], B[k1], B[k]], part, [(u0, vlen), (u1, vlen), (u1, vlen + dv), (u0, vlen + dv)])
            vlen += dv
        for cap, ring, flip in ((cap0, rings[0], True), (cap1, rings[-1], False)):
            if not cap:
                continue
            cpart = Part(mat)
            self.parts.append(cpart)
            vs = list(reversed(ring)) if flip else list(ring)
            c = sum((v.co for v in vs), Vector()) / len(vs)
            n1, n2 = frames[0] if flip else frames[-1]
            f = self.bm.faces.new(vs)
            f.material_index = self.mat_index(mat)
            f.smooth = True
            for loop in f.loops:
                d = loop.vert.co - c
                cpart.add(loop, d.dot(n1) + 0.5, d.dot(n2) + 0.5)
        return rings

    def box(self, lo, hi, mat, bevel=0.0, seg=1, rot=None, open=()):
        """Брусок lo…hi (единицы дизайна) со скруглёнными рёбрами (bevel — радиус фаски, seg — сегментов).
        rot = (ось 'x'|'y'|'z', градусы, центр) — поворот после построения. UV — проекция по шести сторонам
        в собственных осях бруска: шесть островов."""
        before = set(self.bm.faces)
        res = bmesh.ops.create_cube(self.bm, size=1.0)
        lo_v, hi_v = Vector(lo), Vector(hi)
        for v in res["verts"]:
            c = v.co + Vector((0.5, 0.5, 0.5))
            v.co = Vector((lo_v.x + c.x * (hi_v.x - lo_v.x), lo_v.y + c.y * (hi_v.y - lo_v.y), lo_v.z + c.z * (hi_v.z - lo_v.z))) * U
        if bevel > 0:
            edges = list({e for v in res["verts"] for e in v.link_edges})
            bmesh.ops.bevel(self.bm, geom=edges + list(res["verts"]), offset=bevel * U, segments=seg, affect="EDGES",
                            profile=0.5, clamp_overlap=True)
        faces = [f for f in self.bm.faces if f not in before]
        groups = {}
        for f in faces:
            f.normal_update()
            n = f.normal
            k = max(range(3), key=lambda i: abs(n[i]))
            groups.setdefault((k, n[k] > 0), []).append(f)
        if open:
            drop = [f for (k, pos), fs in groups.items() if ("+" if pos else "-") + "xyz"[k] in open for f in fs]
            groups = {key: fs for key, fs in groups.items() if ("+" if key[1] else "-") + "xyz"[key[0]] not in open}
            bmesh.ops.delete(self.bm, geom=drop, context="FACES_ONLY")
            faces = [f for fs in groups.values() for f in fs]
        for (k, pos), fs in groups.items():
            part = Part(mat)
            self.parts.append(part)
            a1, a2 = [(1, 2), (0, 2), (0, 1)][k]
            for f in fs:
                f.material_index = self.mat_index(mat)
                f.smooth = True
                for loop in f.loops:
                    co = loop.vert.co
                    u = co[a1] if pos != (k == 1) else -co[a1]
                    part.add(loop, u, -co[a2] if k != 2 else co[a2])
        if rot:
            ax, deg, center = rot
            from mathutils import Matrix
            m = Matrix.Rotation(math.radians(deg), 4, ax.upper())
            c = Vector(center) * U
            verts = {v for f in faces for v in f.verts}
            for v in verts:
                v.co = m @ (v.co - c) + c
        return faces

    def dome(self, center, normal, radius, height, mat, seg=8, rings=3):
        """Заклёпка / шляпка: полусфера-купол на поверхности (normal — наружу)."""
        prof = []
        for i in range(rings + 1):
            t = i / rings * math.pi / 2
            prof.append((radius * math.cos(t) if i < rings else 0.0, height * math.sin(t)))
        prof.insert(0, (radius * 1.0, -0.3))
        self.lathe(prof, mat, seg=seg, origin=center, axis=normal)

    def disc(self, name, center, radius, height, mat, seg=24):
        """Отдельный объект-диск (поверхность жидкости): UV — весь спрайт 0…1."""
        bm = bmesh.new()
        uvl = bm.loops.layers.uv.new("UVMap")
        c = bm.verts.new(Vector((center[0], center[1], height)) * U)
        ring = [bm.verts.new(Vector((center[0] + radius * math.cos(2 * math.pi * k / seg),
                                     center[1] + radius * math.sin(2 * math.pi * k / seg), height)) * U) for k in range(seg)]
        for k in range(seg):
            f = bm.faces.new([c, ring[k], ring[(k + 1) % seg]])
            for loop in f.loops:
                p = loop.vert.co / U
                loop[uvl].uv = ((p.x - center[0]) / (2 * radius) + 0.5, (p.y - center[1]) / (2 * radius) + 0.5)
        self.extra[name] = (bm, mat)

    # ---------- раскладка островов ----------
    def pack(self, margin=2):
        """Полки: острова по убыванию высоты, плотность PX_PER_BLOCK, смещения в целых пикселях. Возвращает размер."""
        boxes = []
        for p in self.parts:
            if not p.loops:
                continue
            us = [u for _, u, _ in p.loops]
            vs = [v for _, _, v in p.loops]
            boxes.append((p, min(us), min(vs), max(us) - min(us), max(vs) - min(vs)))
        # высокие узкие острова кладём набок — полки получаются ровнее
        boxes = [(p, u0, v0, w, h, h > w * 1.5) for (p, u0, v0, w, h) in boxes]
        boxes.sort(key=lambda b: -(b[3] if b[5] else b[4]))
        for W, H in ((64, 64), (128, 64), (128, 128), (256, 128), (256, 256), (512, 256), (512, 512), (1024, 512)):
            x = y = shelf = 0
            placed = []
            ok = True
            for (p, u0, v0, w, h, rot) in boxes:
                ww, hh = (h, w) if rot else (w, h)
                wp, hp = math.ceil(ww * self.px) + 2 * margin, math.ceil(hh * self.px) + 2 * margin
                if wp > W:
                    ok = False
                    break
                if x + wp > W:
                    x, y, shelf = 0, y + shelf, 0
                if y + hp > H:
                    ok = False
                    break
                placed.append((p, u0, v0, x + margin, y + margin, rot))
                x += wp
                shelf = max(shelf, hp)
            if ok:
                break
        for (p, u0, v0, px, py, rot) in placed:
            for loop, u, v in p.loops:
                du, dv = (u - u0) * self.px, (v - v0) * self.px
                X, Y = (px + dv, py + du) if rot else (px + du, py + dv)
                loop[self.uv].uv = (X / W, 1 - Y / H)
        self.size = (W, H)
        return self.size

    # ---------- объект Blender ----------
    def to_object(self):
        for e in self.bm.edges:
            if len(e.link_faces) == 2 and e.calc_face_angle(0) > math.radians(38):
                e.smooth = False
        mesh = bpy.data.meshes.new(self.name)
        self.bm.to_mesh(mesh)
        obj = bpy.data.objects.new(self.name, mesh)
        bpy.context.scene.collection.objects.link(obj)
        for m in self.materials:
            mesh.materials.append(bpy.data.materials.get(m) or bpy.data.materials.new(m))
        self.obj = obj
        return obj


# ---------- запекание ----------
def _clear_scene():
    for o in list(bpy.data.objects):
        bpy.data.objects.remove(o, do_unlink=True)
    for m in list(bpy.data.meshes):
        bpy.data.meshes.remove(m)


def _setup_cycles(samples):
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.cycles.device = "CPU"
    sc.cycles.samples = samples
    sc.cycles.use_denoising = False
    if sc.world is None:
        sc.world = bpy.data.worlds.new("World")
    sc.world.light_settings.distance = 0.35


def _bake_pass(obj, img, kind, mats, samples=1):
    """kind: AO или EMIT с заранее собранными узлами (position / normal / id / pointiness)."""
    _setup_cycles(samples)
    for i, slot in enumerate(obj.material_slots):
        mat = slot.material
        mat.use_nodes = True
        nt = mat.node_tree
        nt.nodes.clear()
        out = nt.nodes.new("ShaderNodeOutputMaterial")
        em = nt.nodes.new("ShaderNodeEmission")
        nt.links.new(em.outputs[0], out.inputs[0])
        if kind == "position":
            geo = nt.nodes.new("ShaderNodeNewGeometry")
            nt.links.new(geo.outputs["Position"], em.inputs["Color"])
        elif kind == "normal":
            geo = nt.nodes.new("ShaderNodeNewGeometry")
            mul = nt.nodes.new("ShaderNodeVectorMath")
            mul.operation = "MULTIPLY_ADD"
            mul.inputs[1].default_value = (0.5, 0.5, 0.5)
            mul.inputs[2].default_value = (0.5, 0.5, 0.5)
            nt.links.new(geo.outputs["Normal"], mul.inputs[0])
            nt.links.new(mul.outputs[0], em.inputs["Color"])
        elif kind == "pointiness":
            geo = nt.nodes.new("ShaderNodeNewGeometry")
            nt.links.new(geo.outputs["Pointiness"], em.inputs["Color"])
        elif kind == "id":
            em.inputs["Color"].default_value = ((i + 1) / 32, 0, 0, 1)
        tex = nt.nodes.new("ShaderNodeTexImage")
        tex.image = img
        tex.interpolation = "Closest"
        nt.nodes.active = tex
        tex.select = True
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj
    bake_type = "AO" if kind == "ao" else "EMIT"
    bpy.ops.object.bake(type=bake_type, margin=3, margin_type="EXTEND", use_clear=True)
    a = np.empty(img.size[0] * img.size[1] * 4, dtype=np.float32)
    img.pixels.foreach_get(a)
    return a.reshape(img.size[1], img.size[0], 4)[::-1]  # строки сверху вниз


def _bounds(obj):
    xs = [v.co for v in obj.data.vertices]
    lo = Vector((min(c.x for c in xs), min(c.y for c in xs), min(c.z for c in xs)))
    hi = Vector((max(c.x for c in xs), max(c.y for c in xs), max(c.z for c in xs)))
    return lo, hi


def bake(model, floor=True):
    obj = model.obj
    size = model.size
    use_floor = floor
    floor_me = bpy.data.meshes.new("floor")
    bmf = bmesh.new()
    lo, hi = _bounds(obj)
    bmesh.ops.create_grid(bmf, x_segments=1, y_segments=1, size=max(hi.x - lo.x, hi.y - lo.y) + 1.0)
    bmesh.ops.translate(bmf, verts=bmf.verts, vec=Vector(((lo.x + hi.x) / 2, (lo.y + hi.y) / 2, -0.001)))
    bmf.to_mesh(floor_me)
    fobj = bpy.data.objects.new("floor", floor_me)
    if use_floor:
        bpy.context.scene.collection.objects.link(fobj)
    maps = {}
    for kind, samples in (("id", 1), ("position", 1), ("normal", 1), ("pointiness", 1), ("ao", 64)):
        img = bpy.data.images.new(f"bake_{kind}", size[0], size[1], float_buffer=True, alpha=True)
        maps[kind] = _bake_pass(obj, img, kind, model.materials, samples)
    bpy.data.objects.remove(fobj, do_unlink=True)
    return maps


# ---------- раскраска ----------
def hash3(ix, iy, iz, salt=0):
    h = np.sin(ix * 127.1 + iy * 311.7 + iz * 74.7 + salt * 19.19) * 43758.5453
    return h - np.floor(h)


def value_noise(p, scale, salt=0):
    q = p * scale
    i = np.floor(q)
    f = q - i
    f = f * f * (3 - 2 * f)
    out = 0
    for dx in (0, 1):
        for dy in (0, 1):
            for dz in (0, 1):
                w = (f[..., 0] if dx else 1 - f[..., 0]) * (f[..., 1] if dy else 1 - f[..., 1]) * (f[..., 2] if dz else 1 - f[..., 2])
                out = out + w * hash3(i[..., 0] + dx, i[..., 1] + dy, i[..., 2] + dz, salt)
    return out


def paint(model, maps, styles, decorate=None):
    """styles: материал → dict(pal, base, ao, top, edge, noise, dents). decorate(model, maps, img, ids) — руны и пр."""
    ids = np.round(maps["id"][..., 0] * 32).astype(int) - 1
    pos = maps["position"][..., :3]
    nrm = maps["normal"][..., :3] * 2 - 1
    ao = maps["ao"][..., 0]
    pt = maps["pointiness"][..., 0]
    H, W = ids.shape
    img = np.zeros((H, W, 4), dtype=np.uint8)
    cell = np.floor(pos * getattr(model, "px", PX_PER_BLOCK))
    speck = hash3(cell[..., 0], cell[..., 1], cell[..., 2], 3)
    for mi, mat in enumerate(model.materials):
        st = styles.get(mat)
        if st is None:
            continue
        mask = ids == mi
        if not mask.any():
            continue
        pal = PALETTES[st["pal"]] if isinstance(st["pal"], str) else st["pal"]
        v = np.full((H, W), st.get("base", 3.0))
        v += (ao - 1) * st.get("ao", 3.0)
        v += nrm[..., 2] * st.get("top", 0.6)
        v += np.clip((pt - 0.5) * 8, -1, 1) * st.get("edge", 1.0)
        v += (value_noise(pos, 8, 1) - 0.5) * st.get("dents", 1.0)
        v += (speck - 0.5) * st.get("noise", 0.8)
        if "streak" in st:
            vec, freq, amp = st["streak"]
            proj = pos @ np.array(vec, dtype=float)
            warp = value_noise(pos, 3, 13) * 0.8
            v += np.sin((proj * freq + warp) * 2 * np.pi) * amp + (hash3(np.floor(proj * freq * 2), 0, 0, 17) - 0.5) * amp
        if "grain" in st:
            ax, freq, amp = st["grain"]
            other = [k for k in range(3) if k != ax]
            warp = value_noise(pos * np.array([1 if k != ax else 0.15 for k in range(3)]), 6, 7) * 2.5
            v += np.sin((pos[..., other[0]] * 0.7 + pos[..., other[1]]) * freq * 2 * np.pi + warp * 2 * np.pi) * amp
        spec = st.get("spec", 0.0)
        if spec:
            L = np.array([-0.45, 0.55, 0.7])
            L = L / np.linalg.norm(L)
            sh = np.clip((nrm @ L - 0.55) * 4, 0, 1)
            v += sh * spec
        idx = np.clip(np.round(v), 0, len(pal) - 1).astype(int)
        colors = np.array([rgb(c) for c in pal], dtype=np.uint8)
        img[mask, :3] = colors[idx[mask]]
        alpha = st.get("alpha", 255)
        if alpha < 255:
            a_map = np.full((H, W), float(alpha)) + (idx - st.get("base", 3.0)) * st.get("alpha_step", 18)
            img[mask, 3] = np.clip(a_map[mask], 30, 255).astype(np.uint8)
        else:
            img[mask, 3] = 255
    if decorate:
        decorate(model, maps, img, ids)
    return img


def save_png(img, path):
    from bpy import data
    H, W = img.shape[:2]
    im = data.images.new(path.stem, W, H, alpha=True)
    flat = (img[::-1].astype(np.float32) / 255).reshape(-1)
    im.pixels.foreach_set(flat)
    im.filepath_raw = str(path)
    im.file_format = "PNG"
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save()
    data.images.remove(im)


# ---------- экспорт ----------
def _write_obj_mesh(f, mesh, mat_names, offsets, polys=None, shift=(0.0, 0.0, 0.0), space="block"):
    """Пишет вершины/UV/нормали меша в OBJ. space='block': оси игры x → x, z → y, y → 1 − z (блок 0…1);
    space='part': оси части модели существа (y вниз, z вперёд) — x → x, z → −y, y → −z. Одинаковые UV и нормали
    пишутся один раз; polys — только эти грани; shift — сдвиг в блоках (до перевода осей)."""
    vo, to, no = offsets
    mesh.calc_loop_triangles()
    uvl = mesh.uv_layers.active.data
    polys = list(mesh.polygons) if polys is None else polys
    used = sorted({mesh.loops[l].vertex_index for p in polys for l in p.loop_indices})
    vmap = {vi: k for k, vi in enumerate(used)}
    sx, sy, sz = shift
    for vi in used:
        co = mesh.vertices[vi].co
        x, y, z = co.x + sx, co.y + sy, co.z + sz
        if space == "part":
            f.write(f"v {x:.4f} {-z:.4f} {-y:.4f}\n")
        else:
            f.write(f"v {x:.4f} {z:.4f} {1 - y:.4f}\n")
    vt, vn, lt, ln = {}, {}, {}, {}
    normals = mesh.corner_normals
    for p in polys:
        for l in p.loop_indices:
            uv = uvl[l].uv
            key = f"{uv.x:.5f} {uv.y:.5f}"
            if key not in vt:
                vt[key] = len(vt)
                f.write(f"vt {key}\n")
            lt[l] = vt[key]
            n = normals[l].vector
            key = f"{n.x:.3f} {-n.z:.3f} {-n.y:.3f}" if space == "part" else f"{n.x:.3f} {n.z:.3f} {-n.y:.3f}"
            if key not in vn:
                vn[key] = len(vn)
                f.write(f"vn {key}\n")
            ln[l] = vn[key]
    by_mat = {}
    for poly in polys:
        by_mat.setdefault(poly.material_index, []).append(poly)
    tris = {}
    for t in mesh.loop_triangles:
        tris.setdefault(t.polygon_index, []).append(t)
    for mi, ps in sorted(by_mat.items()):
        f.write(f"usemtl {mat_names[mi]}\n")
        for poly in ps:
            loops = list(poly.loop_indices)
            groups = [loops] if len(loops) <= 4 else [[t.loops[0], t.loops[1], t.loops[2]] for t in tris[poly.index]]
            for g in groups:
                f.write("f " + " ".join(f"{vmap[mesh.loops[l].vertex_index] + 1 + vo}/{lt[l] + 1 + to}/{ln[l] + 1 + no}" for l in g) + "\n")
    return vo + len(used), to + len(vt), no + len(vn)


def bisect_x(model, x_blocks):
    """Разрезает меш модели плоскостью x = x_blocks (в блоках): грани через границу двух блоков делятся."""
    me = model.obj.data
    bm = bmesh.new()
    bm.from_mesh(me)
    geom = list(bm.verts) + list(bm.edges) + list(bm.faces)
    bmesh.ops.bisect_plane(bm, geom=geom, plane_co=Vector((x_blocks, 0, 0)), plane_no=Vector((1, 0, 0)), dist=1e-5)
    bm.to_mesh(me)
    bm.free()


def write_mtl(model, mats, mtl_extra=None, out_dir=None):
    out_dir = out_dir or RES / "models" / "block"
    name = f"{model.name}.mtl"
    with open(out_dir / name, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# {model.name}: сгенерировано tools/blender (п. 4.44)\n")
        for m in mats:
            f.write(f"newmtl {m}\nKd 1 1 1\nKa 0 0 0\nmap_Kd #{m}\n")
            for line in (mtl_extra or {}).get(m, []):
                f.write(line + "\n")
            f.write("\n")
    return name


def write_obj(model, path, polys=None, shift=(0.0, 0.0, 0.0), space="block", mtl=None, extras=()):
    mtl = mtl or f"{model.name}.mtl"
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# {path.stem}: сгенерировано tools/blender (п. 4.44)\nmtllib {mtl}\no {path.stem}\n")
        off = _write_obj_mesh(f, model.obj.data, model.materials, (0, 0, 0), polys, shift, space)
        for me, mat in extras:
            off = _write_obj_mesh(f, me, [mat], off, None, shift, space)


def obj_json(path_rel, textures, **opts):
    data = {"loader": "neoforge:obj", "model": f"arcanum:{path_rel}", "flip_v": True, "emissive_ambient": False,
            "textures": dict(textures)}
    data.update(opts)
    return data


def write_json(path, data):
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def _mesh_from_bm(name, bm, mat):
    for f in bm.faces:
        f.smooth = False
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    return me


def export(model, variants, textures, mtl_extra=None, loader_opts=None):
    """variants: имя модели → список дополнительных объектов (ключи model.extra). textures: имя материала →
    текстура игры (или '#ключ'). Пишет models/block/<имя>.obj, общий <model>.mtl и JSON для каждого варианта."""
    out_dir = RES / "models" / "block"
    mtl_name = f"{model.name}.mtl"
    mats = list(model.materials)
    for key, (bm, mat) in model.extra.items():
        if mat not in mats:
            mats.append(mat)
    with open(out_dir / mtl_name, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# {model.name}: сгенерировано tools/blender (п. 4.44)\n")
        for m in mats:
            f.write(f"newmtl {m}\nKd 1 1 1\nKa 0 0 0\nmap_Kd #{m}\n")
            for line in (mtl_extra or {}).get(m, []):
                f.write(line + "\n")
            f.write("\n")
    body = model.obj.data
    extras = {k: _mesh_from_bm(k, bm, mat) for k, (bm, mat) in model.extra.items()}
    for vname, extra_keys in variants.items():
        with open(out_dir / f"{vname}.obj", "w", encoding="utf-8", newline="\n") as f:
            f.write(f"# {vname}: сгенерировано tools/blender (п. 4.44)\nmtllib {mtl_name}\no {vname}\n")
            off = _write_obj_mesh(f, body, model.materials, (0, 0, 0))
            for k in extra_keys:
                off = _write_obj_mesh(f, extras[k], [model.extra[k][1]], off)
        data = {"parent": "minecraft:block/block", "loader": "neoforge:obj", "model": f"arcanum:models/block/{vname}.obj",
                "flip_v": True, "emissive_ambient": False, "textures": dict(textures)}
        data.update(loader_opts or {})
        (out_dir / f"{vname}.json").write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


# ---------- превью ----------
def preview(model, tex_path, extra_keys=(), out=None, angles=((35, -30), (35, 150))):
    """Рендер Cycles: модель с готовой текстурой (ближайший пиксель), солнце сверху-слева, серый пол."""
    sc = bpy.context.scene
    _setup_cycles(24)
    sc.render.resolution_x = 480
    sc.render.resolution_y = 480
    sc.cycles.samples = 24
    sc.render.film_transparent = False
    img = bpy.data.images.load(str(tex_path), check_existing=False)
    for slot in model.obj.material_slots:
        mat = slot.material
        nt = mat.node_tree
        nt.nodes.clear()
        out_n = nt.nodes.new("ShaderNodeOutputMaterial")
        bsdf = nt.nodes.new("ShaderNodeBsdfPrincipled")
        bsdf.inputs["Roughness"].default_value = 0.75
        tex = nt.nodes.new("ShaderNodeTexImage")
        tex.image = img
        tex.interpolation = "Closest"
        nt.links.new(tex.outputs[0], bsdf.inputs["Base Color"])
        nt.links.new(tex.outputs[1], bsdf.inputs["Alpha"])
        nt.links.new(bsdf.outputs[0], out_n.inputs[0])
    sc.world.use_nodes = True
    bg = sc.world.node_tree.nodes.get("Background")
    bg.inputs[0].default_value = (0.55, 0.6, 0.7, 1)
    bg.inputs[1].default_value = 0.6
    sun = bpy.data.objects.new("sun", bpy.data.lights.new("sun", "SUN"))
    sun.data.energy = 3.5
    sun.rotation_euler = (math.radians(40), math.radians(-25), math.radians(-30))
    sc.collection.objects.link(sun)
    floor = bpy.data.meshes.new("pfloor")
    bmf = bmesh.new()
    bmesh.ops.create_grid(bmf, x_segments=1, y_segments=1, size=3.0)
    bmf.to_mesh(floor)
    fobj = bpy.data.objects.new("pfloor", floor)
    fm = bpy.data.materials.new("pfloor")
    fm.use_nodes = True
    fm.node_tree.nodes["Principled BSDF"].inputs[0].default_value = (0.35, 0.35, 0.37, 1)
    floor.materials.append(fm)
    lo, hi = _bounds(model.obj)
    centre = (lo + hi) / 2
    span = max(hi.x - lo.x, hi.y - lo.y, hi.z - lo.z)
    fobj.location = (centre.x, centre.y, min(0.0, lo.z))
    sc.collection.objects.link(fobj)
    cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
    cam.data.type = "ORTHO"
    cam.data.ortho_scale = max(1.2, span * 1.75)
    sc.collection.objects.link(cam)
    sc.camera = cam
    paths = []
    for k, (elev, azim) in enumerate(angles):
        e, a = math.radians(elev), math.radians(azim)
        d = Vector((math.cos(e) * math.sin(a), -math.cos(e) * math.cos(a), math.sin(e)))
        cam.location = centre + d * 4 * max(1.0, span)
        cam.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler()
        p = (out or PREVIEW) / f"{model.name}_{k}.png"
        p.parent.mkdir(parents=True, exist_ok=True)
        sc.render.filepath = str(p)
        bpy.ops.render.render(write_still=True)
        paths.append(p)
    return paths


def export_wide(model, main_name, side_name, textures, item_display, glow=(), mtl_extra=None):
    """Стол в два блока (п. 4.44): модель построена на x 0…2 блока (главная половина — 0…1, боковая справа —
    1…2). Меш режется по x = 1; половины пишутся отдельными OBJ (боковая сдвинута на блок), предмет —
    обе половины по центру (x −0.5…1.5)."""
    bisect_x(model, 1.0)
    out = RES / "models" / "block"
    extra = dict(mtl_extra or {})
    for g in glow:
        extra.setdefault(g, []).append("Ka 1 1 1")
    mtl = write_mtl(model, model.materials, extra)
    me = model.obj.data
    main_p, side_p = [], []
    for poly in me.polygons:
        (main_p if poly.center.x < 1.0 else side_p).append(poly)
    write_obj(model, out / f"{main_name}.obj", main_p, mtl=mtl)
    write_obj(model, out / f"{side_name}.obj", side_p, shift=(-1.0, 0.0, 0.0), mtl=mtl)
    write_obj(model, out / f"{main_name}_item.obj", None, shift=(-0.5, 0.0, 0.0), mtl=mtl)
    opts = {"emissive_ambient": bool(glow)}
    for name in (main_name, side_name):
        data = {"parent": "minecraft:block/block"}
        data.update(obj_json(f"models/block/{name}.obj", textures, **opts))
        write_json(out / f"{name}.json", data)
    data = {"parent": "minecraft:block/block"}
    data.update(obj_json(f"models/block/{main_name}_item.obj", textures, **opts))
    data["display"] = item_display
    write_json(RES / "models" / "item" / f"{main_name}.json", data)


def export_item(model, name, textures, icon, mtl_extra=None, emissive=False):
    """Предмет (п. 4.44): 3D-модель в руке, на земле и в рамке (OBJ, оси предмета = оси блока, разметка
    item/handheld — ручка в левом нижнем углу, остриё в правом верхнем), в GUI — прежний значок."""
    out = RES / "models" / "item"
    mtl = write_mtl(model, model.materials, mtl_extra, out_dir=out)
    write_obj(model, out / f"{name}.obj", mtl=mtl)
    base = {"parent": "minecraft:item/handheld"}
    base.update(obj_json(f"models/item/{name}.obj", textures, emissive_ambient=emissive))
    data = {"loader": "neoforge:separate_transforms", "gui_light": "front", "base": base,
            "perspectives": {"gui": {"parent": "minecraft:item/generated", "textures": {"layer0": icon}}}}
    write_json(out / f"{name}.json", data)


def export_pieces(model, textures, out_rel="models/armor", glow=(), space="part", parent=None, extra_opts=None):
    """Каждая деталь — свой OBJ в осях части модели существа (п. 4.44): сдвиг на −pivot, space='part'."""
    out = RES / out_rel
    out.mkdir(parents=True, exist_ok=True)
    extra = {g: ["Ka 1 1 1"] for g in glow}
    mtl = write_mtl(model, model.materials, extra, out_dir=out)
    me = model.obj.data
    attr = me.attributes["piece"].data
    for i, (name, pivot) in enumerate(model.pieces, start=1):
        polys = [p for p in me.polygons if attr[p.index].value == i]
        shift = tuple(-c * U for c in pivot)
        write_obj(model, out / f"{name}.obj", polys, shift=shift, space=space, mtl=mtl)
        data = {"parent": parent} if parent else {}
        data.update(obj_json(f"{out_rel}/{name}.obj", textures, automatic_culling=(space == "block"),
                             emissive_ambient=bool(glow), **(extra_opts or {})))
        write_json(out / f"{name}.json", data)
