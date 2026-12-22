"""Значки предметов из их 3D-моделей и анимированные значки (PLAN, п. 4.56).

Запуск из папки mod последним шагом: GenArt → Blender (voxel, entity_ao) → GenGeo → GenIcons.

1. Оружие и инструменты — из моделей GeckoLib (geo/item, textures/geo с запечённым затенением, слой свечения _glow,
   анимация idle); посохи — из запечённых OBJ (models/item/staff3d_*.obj). Значок совпадает с тем, что в руке.
   Броня на значке — силуэт (GenArt, armor_icon): 3D-оболочка вокруг тела в 32×32 читается как коробка; детали
   и цвета силуэтов взяты с 3D-брони, а свечение и блик добавляет пункт 5. (geo_icon умеет и броню: ARMOR_PIECES.)
2. Небольшой растеризатор: ортогональный вид вполоборота (оружие — по диагонали, как ванильные значки), свет
   сверху-слева, тёмная обводка в пиксель. Отрисовка в 4×4 точках на пиксель, но цвет пикселя — от ближайшей к
   середине точки, без смешивания: тонкие детали не пропадают, пиксели остаются чёткими.
3. Анимация (полоса кадров + .png.mcmeta, interpolate): геометрия неподвижна (поза t = 0) — п. 4.63: движение
   модели в 32×32 давало «прыгающие» пиксели по краям, а плавная смена кадров превращала их в мигание. Меняется
   только яркость свечения (мягко, ±10 %) и раз за цикл по предмету проходит блик.
4. Посох — два слоя: тело (древко × навершие, 35 сочетаний) и сердечник с искрами вокруг (по навершию, 5),
   сердечник серый — его красит цвет эссенции (tintindex 1).
5. Остальным магическим предметам — блик на прежнем значке (кадр 0 — сам значок, поэтому повторный запуск ничего
   не портит). Пульс отдельных ярких пикселей убран (п. 4.63): россыпь пикселей, светлеющих и темнеющих
   по отдельности, читалась как мигание.
"""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

RES = pathlib.Path("src/main/resources/assets/arcanum")
N = 32          # значок
SS = 4          # точек на пиксель по стороне
FRAMES = 16
L_LIGHT = np.array([-0.42, 0.62, 0.66]) / np.linalg.norm([-0.42, 0.62, 0.66])


# ---------- матрицы ----------

def rx(a):
    a = math.radians(a)
    return np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])


def ry(a):
    a = math.radians(a)
    return np.array([[math.cos(a), 0, math.sin(a)], [0, 1, 0], [-math.sin(a), 0, math.cos(a)]])


def rz(a):
    a = math.radians(a)
    return np.array([[math.cos(a), -math.sin(a), 0], [math.sin(a), math.cos(a), 0], [0, 0, 1]])


def affine(r=np.eye(3), t=(0, 0, 0)):
    m = np.eye(4)
    m[:3, :3] = r
    m[:3, 3] = t
    return m


def translate(t):
    return affine(t=t)


# Виды: оружие и посохи — по диагонали (рукоять слева внизу), чуть повёрнуты, чтобы был виден объём; броня — вполоборота.
VIEW_DIAGONAL = rz(-45) @ rx(12) @ ry(205)
# п. 4.111: лук — как ванильный значок: плечи из верхнего левого угла в нижний правый, тетива к зрителю справа снизу
VIEW_BOW = rz(45) @ rx(8) @ ry(195)
# п. 4.112: кистень — круче к зрителю, чтобы в раструбе колокола было видно тёмное нутро (иначе — факел или воронка)
VIEW_FLAIL = rz(-45) @ rx(40) @ ry(205)
WEAPONS_111 = ("luminite_dagger", "storm_quartz_spear", "blightglass_scythe", "ash_iron_hammer", "amber_pickaxe", "amber_axe",
               "amber_shovel")
TROPHIES_112 = ("threshold_spear", "jelly_whip", "toll_flail", "needle_rapier")  # трофеи боссов (п. 4.112)


# ---------- текстуры ----------

def load_tex(path):
    if not path.exists():
        return None
    return np.asarray(Image.open(path).convert("RGBA")).astype(np.float32) / 255.0


def first_frame(path):
    """Прежний значок (у уже анимированного — кадр 0)."""
    im = Image.open(path).convert("RGBA")
    w, h = im.size
    return im.crop((0, 0, w, w)) if h > w else im


# ---------- грани ----------

class Face:
    """Четырёхугольник: углы (4×3, «верхние» координаты, пиксели модели), uv (4×2, 0…1), текстура, свечение."""

    def __init__(self, corners, uvs, tex, glow=None, emissive=False, layer=0, bone=None):
        self.corners, self.uvs = np.array(corners, float), np.array(uvs, float)
        self.tex, self.glow, self.emissive, self.layer, self.bone = tex, glow, emissive, layer, bone


def cube_faces(cube, tw, th, tex, glow, bone):
    (ox, oy, oz), (sx, sy, sz) = cube["origin"], cube["size"]
    i = cube.get("inflate", 0.0)
    x0, y0, z0, x1, y1, z1 = ox - i, oy - i, oz - i, ox + sx + i, oy + sy + i, oz + sz + i
    if isinstance(cube["uv"], dict):  # развёртка по граням (п. 4.66); здесь x не зеркален, поэтому запад ↔ восток GeckoLib
        fu = cube["uv"]
        corners = {
            "up": [(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)],
            "down": [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)],
            "west": [(x0, y1, z1), (x0, y1, z0), (x0, y0, z0), (x0, y0, z1)],
            "north": [(x0, y1, z0), (x1, y1, z0), (x1, y0, z0), (x0, y0, z0)],
            "east": [(x1, y1, z0), (x1, y1, z1), (x1, y0, z1), (x1, y0, z0)],
            "south": [(x1, y1, z1), (x0, y1, z1), (x0, y0, z1), (x1, y0, z1)],
        }
        src = {"up": "up", "down": "down", "west": "east", "east": "west", "north": "north", "south": "south"}
        out = []
        for face, cs in corners.items():
            f = fu.get(src[face])
            if not f:
                continue
            (u0, v0), (us, vs) = f["uv"], f["uv_size"]
            u1, v1 = u0 + us, v0 + vs
            if face == "down":
                v0, v1 = v1, v0  # остров низа GenArt не перевёрнут
            uvs = [(u0 / tw, v0 / th), (u1 / tw, v0 / th), (u1 / tw, v1 / th), (u0 / tw, v1 / th)]
            out.append(Face(cs, uvs, tex, glow, bone=bone))
        return out
    u, v = cube["uv"]
    w, h, d = sx, sy, sz
    rects = {  # грань: (u0, v0, u1, v1), углы TL, TR, BR, BL
        "up": ((u + d, v, u + d + w, v + d), [(x0, y1, z1), (x1, y1, z1), (x1, y1, z0), (x0, y1, z0)]),
        "down": ((u + d + w, v, u + d + 2 * w, v + d), [(x0, y0, z0), (x1, y0, z0), (x1, y0, z1), (x0, y0, z1)]),
        "west": ((u, v + d, u + d, v + d + h), [(x0, y1, z1), (x0, y1, z0), (x0, y0, z0), (x0, y0, z1)]),
        "north": ((u + d, v + d, u + d + w, v + d + h), [(x0, y1, z0), (x1, y1, z0), (x1, y0, z0), (x0, y0, z0)]),
        "east": ((u + d + w, v + d, u + 2 * d + w, v + d + h), [(x1, y1, z0), (x1, y1, z1), (x1, y0, z1), (x1, y0, z0)]),
        "south": ((u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h), [(x1, y1, z1), (x0, y1, z1), (x0, y0, z1), (x1, y0, z1)]),
    }
    out = []
    for (u0, v0, u1, v1), corners in rects.values():
        if cube.get("mirror"):
            u0, u1 = u1, u0
        uvs = [(u0 / tw, v0 / th), (u1 / tw, v0 / th), (u1 / tw, v1 / th), (u0 / tw, v1 / th)]
        out.append(Face(corners, uvs, tex, glow, bone=bone))
    return out


# ---------- анимация GeckoLib ----------

def ease(kind, f):
    if kind == "easeInOutSine":
        return -(math.cos(math.pi * f) - 1) / 2
    return f


def sample(channel, t, default):
    if not channel:
        return np.array(default, float)
    keys = sorted((float(k), v) for k, v in channel.items())
    vec = lambda v: np.array(v["vector"] if isinstance(v, dict) else v, float)
    if t <= keys[0][0]:
        return vec(keys[0][1])
    for (t0, a), (t1, b) in zip(keys, keys[1:]):
        if t <= t1:
            f = (t - t0) / max(1e-6, t1 - t0)
            e = ease(b.get("easing", "linear") if isinstance(b, dict) else "linear", f)
            return vec(a) + (vec(b) - vec(a)) * e
    return vec(keys[-1][1])


def bone_matrices(bones, anim, t, spread=None):
    """Матрица каждой кости в момент t: родитель · перенос в точку поворота · смещение · поворот (z·y·x) · масштаб.
    spread — сдвиг корневых костей (броня на значке: ноги и сапоги врозь, наплечники в стороны)."""
    mats = {}
    for b in bones:
        ch = (anim or {}).get(b["name"], {})
        pivot = np.array(b["pivot"], float)
        rest = np.array(b.get("rotation", [0, 0, 0]), float)
        rot = rest + sample(ch.get("rotation"), t, (0, 0, 0))
        pos = sample(ch.get("position"), t, (0, 0, 0))
        scl = sample(ch.get("scale"), t, (1, 1, 1))
        local = translate(pivot + pos) @ affine(rz(rot[2]) @ ry(rot[1]) @ rx(rot[0])) @ affine(np.diag(scl)) @ translate(-pivot)
        if (spread or {}).get(b["name"]):
            local = translate(spread[b["name"]]) @ local
        mats[b["name"]] = (mats[b["parent"]] if b.get("parent") else np.eye(4)) @ local
    return mats


class GeoModel:
    def __init__(self, kind, name):
        geo = json.loads((RES / "geo" / kind / f"{name}.geo.json").read_text(encoding="utf-8"))["minecraft:geometry"][0]
        self.tw, self.th = geo["description"]["texture_width"], geo["description"]["texture_height"]
        self.bones = geo["bones"]
        self.tex = load_tex(RES / "textures" / "geo" / f"{name}.png")
        self.glow = load_tex(RES / "textures" / "geo" / f"{name}_glow.png")
        anims = json.loads((RES / "animations" / kind / f"{name}.animation.json").read_text(encoding="utf-8"))["animations"]
        idle = next((a for k, a in anims.items() if k.endswith(".idle")), None)
        self.anim = idle["bones"] if idle else {}
        self.length = float(idle.get("animation_length", 4.0)) if idle else 4.0
        self.parent = {b["name"]: b.get("parent") for b in self.bones}

    def under(self, name, roots):
        while name:
            if name in roots:
                return True
            name = self.parent[name]
        return False

    def faces(self, t, roots=None, spread=None, skip=None):
        mats = bone_matrices(self.bones, self.anim, t, spread)
        out = []
        for b in self.bones:
            if roots and not self.under(b["name"], roots):
                continue
            if skip and self.under(b["name"], skip):   # п. 4.111: стрела лука на значке не нужна
                continue
            m = mats[b["name"]]
            for c in b.get("cubes", []):
                for f in cube_faces(c, self.tw, self.th, self.tex, self.glow, b["name"]):
                    f.corners = (m @ np.c_[f.corners, np.ones(4)].T).T[:, :3]
                    out.append(f)
        return out


# ---------- OBJ посоха ----------

def load_obj(name):
    """Грани запечённого посоха: материал baked (с затенением), baked_glow (светится), t0 — сердечник (слой 1)."""
    meta = json.loads((RES / "models" / "item" / f"{name}.json").read_text(encoding="utf-8"))
    texs = {k: load_tex(RES / "textures" / (v.split(":", 1)[1] + ".png")) for k, v in meta["textures"].items() if k != "particle"}
    flip = meta.get("flip_v", False)
    vs, vts, faces, mtl = [], [], [], None
    mats = {}
    cur = None
    for line in (RES / "models" / "item" / f"{name}.mtl").read_text(encoding="utf-8").splitlines():
        p = line.split()
        if p and p[0] == "newmtl":
            cur = p[1]
        elif p and p[0] == "map_Kd":
            mats[cur] = p[1].lstrip("#")
    for line in (RES / "models" / "item" / f"{name}.obj").read_text(encoding="utf-8").splitlines():
        p = line.split()
        if not p:
            continue
        if p[0] == "v":
            x, y, z = map(float, p[1:4])
            vs.append(((x - 0.5) * 16, y * 16, (z - 0.5) * 16))
        elif p[0] == "vt":
            u, v = map(float, p[1:3])
            vts.append((u, 1 - v if flip else v))  # строка картинки сверху вниз, как у спрайтов игры
        elif p[0] == "usemtl":
            mtl = p[1]
        elif p[0] == "f":
            idx = [q.split("/") for q in p[1:]]
            corners = [vs[int(q[0]) - 1] for q in idx]
            uvs = [vts[int(q[1]) - 1] for q in idx]
            if len(corners) == 3:
                corners.append(corners[2])
                uvs.append(uvs[2])
            tex = texs[mats[mtl]]
            faces.append(Face(corners, uvs, tex, emissive=mtl in ("baked_glow", "t0"), layer=1 if mtl == "t0" else 0))
    return faces


# ---------- растеризация ----------

def project(faces, view):
    pts = np.concatenate([f.corners for f in faces]) @ view.T
    return pts


def render(faces, view, fit, glow_k=1.0, motes=()):
    """Кадр в SS-кратном разрешении: цвет (H×W×3), маска, слой; fit = (масштаб, сдвиг x, сдвиг y) в пикселях значка."""
    k, ox, oy = fit
    S = N * SS
    color = np.zeros((S, S, 3), np.float32)
    depth = np.full((S, S), -1e9, np.float32)
    layer = np.full((S, S), -1, np.int8)
    for f in faces:
        q = f.corners @ view.T
        nrm = np.cross(q[1] - q[0], q[3] - q[0])
        if np.linalg.norm(nrm) < 1e-9:
            nrm = np.cross(q[2] - q[1], q[3] - q[1])
        ln = np.linalg.norm(nrm)
        if ln < 1e-9:
            continue
        nrm /= ln
        if nrm[2] <= 1e-4:
            continue  # к камере не смотрит
        shade = 1.0 if f.emissive else 0.55 + 0.5 * max(0.0, float(nrm @ L_LIGHT))
        sx = (q[:, 0] * k + ox) * SS
        sy = (-q[:, 1] * k + oy) * SS
        sz = q[:, 2]
        th, tw = f.tex.shape[:2]
        for tri in ((0, 1, 2), (0, 2, 3)):
            ax, ay = sx[list(tri)], sy[list(tri)]
            x0, x1 = max(0, int(math.floor(ax.min()))), min(S - 1, int(math.ceil(ax.max())))
            y0, y1 = max(0, int(math.floor(ay.min()))), min(S - 1, int(math.ceil(ay.max())))
            if x0 > x1 or y0 > y1:
                continue
            X, Y = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            (xa, xb, xc), (ya, yb, yc) = ax, ay
            den = (yb - yc) * (xa - xc) + (xc - xb) * (ya - yc)
            if abs(den) < 1e-9:
                continue
            w0 = ((yb - yc) * (X - xc) + (xc - xb) * (Y - yc)) / den
            w1 = ((yc - ya) * (X - xc) + (xa - xc) * (Y - yc)) / den
            w2 = 1 - w0 - w1
            inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
            if not inside.any():
                continue
            zt = sz[list(tri)]
            z = w0 * zt[0] + w1 * zt[1] + w2 * zt[2]
            uvt = f.uvs[list(tri)]
            u = w0 * uvt[0, 0] + w1 * uvt[1, 0] + w2 * uvt[2, 0]
            v = w0 * uvt[0, 1] + w1 * uvt[1, 1] + w2 * uvt[2, 1]
            tu = np.clip((u * tw).astype(int), 0, tw - 1)
            tv = np.clip((v * th).astype(int), 0, th - 1)
            texel = f.tex[tv, tu]
            sub = depth[y0:y1 + 1, x0:x1 + 1]
            ok = inside & (texel[..., 3] > 0.5) & (z > sub)
            if not ok.any():
                continue
            rgb = texel[..., :3] * shade
            if f.glow is not None:
                g = f.glow[tv, tu]
                rgb = rgb + g[..., :3] * g[..., 3:4] * glow_k
            elif f.emissive and f.layer == 0:
                rgb = rgb * (0.8 + 0.25 * glow_k)
            csub, lsub = color[y0:y1 + 1, x0:x1 + 1], layer[y0:y1 + 1, x0:x1 + 1]
            csub[ok] = np.clip(rgb[ok], 0, 1)
            sub[ok] = z[ok]
            lsub[ok] = f.layer
    for (p, rgb) in motes:  # искры — точки в 1 пиксель значка, перекрываются тем, что ближе
        q = view @ np.array(p, float)
        cx, cy = int((q[0] * k + ox) * SS), int((-q[1] * k + oy) * SS)
        for yy in range(cy - SS // 2, cy + SS // 2):
            for xx in range(cx - SS // 2, cx + SS // 2):
                if 0 <= xx < S and 0 <= yy < S and q[2] > depth[yy, xx]:
                    color[yy, xx], depth[yy, xx], layer[yy, xx] = rgb, q[2], 1
    return color, layer


# порядок точек в клетке SS×SS: от середины к краям — цвет берётся у ближайшей к середине закрашенной
_ORDER = sorted(((y, x) for y in range(SS) for x in range(SS)), key=lambda p: (p[0] + 0.5 - SS / 2) ** 2 + (p[1] + 0.5 - SS / 2) ** 2)


def downsample(color, layer, cover=3):
    out = np.zeros((N, N, 4), np.float32)
    lay = np.full((N, N), -1, np.int8)
    for Y in range(N):
        for X in range(N):
            cl = layer[Y * SS:(Y + 1) * SS, X * SS:(X + 1) * SS]
            if (cl >= 0).sum() < cover:
                continue
            for (y, x) in _ORDER:
                if cl[y, x] >= 0:
                    out[Y, X, :3] = color[Y * SS + y, X * SS + x]
                    out[Y, X, 3] = 1
                    lay[Y, X] = cl[y, x]
                    break
    return out, lay


def outline(img):
    """Обводка: прозрачные соседи закрашенных — тёмный оттенок самого тёмного соседа."""
    a = img[..., 3] > 0
    out = img.copy()
    for Y in range(N):
        for X in range(N):
            if a[Y, X]:
                continue
            near = [img[Y + dy, X + dx, :3] for dy in (-1, 0, 1) for dx in (-1, 0, 1)
                    if 0 <= Y + dy < N and 0 <= X + dx < N and a[Y + dy, X + dx]]
            if near:
                c = min(near, key=lambda c: c.sum())
                out[Y, X, :3] = c * 0.28 + np.array([0.03, 0.02, 0.05])
                out[Y, X, 3] = 1
    return out


def glint(img, f, strength=0.5):
    """Блик: полоса поперёк диагонали проходит от рукояти к острию в кадрах 1…6, потом отдых."""
    if not 1 <= f <= 6:
        return img
    a = img[..., 3] > 0
    if not a.any():
        return img
    ys, xs = np.nonzero(a)
    s = xs - ys
    c = s.min() - 3 + (s.max() - s.min() + 6) * (f - 1) / 5
    Y, X = np.mgrid[0:N, 0:N]
    boost = np.clip(1 - np.abs((X - Y) - c) / 2.2, 0, 1) * strength * a
    out = img.copy()
    out[..., :3] = img[..., :3] + (1 - img[..., :3]) * boost[..., None]
    return out


def save_strip(frames, path, frametime):
    strip = np.concatenate(frames, axis=0)
    Image.fromarray((np.clip(strip, 0, 1) * 255).astype(np.uint8), "RGBA").save(path)
    path.with_name(path.name + ".mcmeta").write_text(
        json.dumps({"animation": {"frametime": frametime, "interpolate": True}}, indent=2) + "\n", encoding="utf-8", newline="\n")


def fit_for(point_sets, view, margin=1.0):
    pts = np.concatenate(point_sets) @ view.T
    x0, x1, y0, y1 = pts[:, 0].min(), pts[:, 0].max(), -pts[:, 1].max(), -pts[:, 1].min()
    k = (N - 2 * margin - 0.5) / max(x1 - x0, y1 - y0)
    return k, N / 2 - (x0 + x1) / 2 * k, N / 2 - (y0 + y1) / 2 * k


def pulse(f):
    return 0.92 + 0.16 * (0.5 - 0.5 * math.cos(2 * math.pi * f / FRAMES))


# ---------- предметы ----------

def geo_icon(kind, model_name, item, view, roots=None, spread=None, skip=None):
    m = GeoModel(kind, model_name)
    faces = m.faces(0.0, roots, spread, skip)  # неподвижная поза: края не «прыгают» от кадра к кадру
    fit = fit_for([np.concatenate([fc.corners for fc in faces])], view)
    frames = []
    for f in range(FRAMES):
        color, layer = render(faces, view, fit, glow_k=pulse(f))
        img, _ = downsample(color, layer)
        frames.append(glint(outline(img), f))
    save_strip(frames, RES / "textures" / "item" / f"{item}.png", max(1, round(m.length * 20 / FRAMES)))
    return frames[0]


# часть брони: (кости, вид, разведение). Как на теле, но ноги и сапоги врозь, наплечники в стороны — иначе поножи
# и сапоги на значке — сплошной брусок; сапоги — почти в профиль, чтобы был виден носок.
ARMOR_PIECES = {
    "helmet": ({"armorHead"}, rx(-4) @ ry(194), None),
    "chestplate": ({"chest_plate", "armorRightArm", "armorLeftArm"}, rx(-3) @ ry(190),
                   {"armorRightArm": (-1.5, 0, 0), "armorLeftArm": (1.5, 0, 0)}),
    "leggings": ({"belt", "armorRightLeg", "armorLeftLeg"}, rx(-3) @ ry(190),
                 {"armorRightLeg": (-1.75, 0, 0), "armorLeftLeg": (1.75, 0, 0)}),
    "boots": ({"armorRightBoot", "armorLeftBoot"}, rx(4) @ ry(248),
              {"armorRightBoot": (-1.0, 0, 3.0), "armorLeftBoot": (1.0, 1.5, -3.0)}),
}

SHAFTS = ["oak", "bone", "silverwood", "starsilver", "ether_steel", "void", "weaver"]
CAPS = ["copper", "gold", "starsilver", "ether_steel", "silent"]
CORE = (0.0, 20.0, 0.0)  # сердечник посоха (пиксели, от оси посоха)


def staff_icons():
    models = {(s, c): load_obj(f"staff3d_{s}_{c}") for s in SHAFTS for c in CAPS}
    view = VIEW_DIAGONAL
    fit = fit_for([np.concatenate([f.corners for f in faces]) for faces in models.values()], view)
    cores = {}
    for (s, c), faces in models.items():
        body_frames, core_frames = [], []
        for f in range(FRAMES):
            a = 0.6  # искры на месте (п. 4.63): бегущая точка в пиксель мигала
            motes = [((CORE[0] + 4.2 * math.cos(a + i * 2.094), CORE[1] + 0.8 * math.sin(2 * a + i), CORE[2] + 4.2 * math.sin(a + i * 2.094)),
                      np.array([1.0, 1.0, 1.0])) for i in range(3)]
            color, layer = render(faces, view, fit, glow_k=pulse(f), motes=motes)
            img, lay = downsample(color, layer)
            body = img.copy()
            body[lay == 1] = 0
            core = img.copy()
            core[lay != 1] = 0
            # обводка — по силуэту целиком, в слое тела (сердечник красится, обводка — нет)
            full = outline(img)
            ring = (full[..., 3] > 0) & (img[..., 3] == 0)
            body[ring] = full[ring]
            body_frames.append(glint(body, f, 0.4))
            core_frames.append(core)
        save_strip(body_frames, RES / "textures" / "item" / f"staff_icon_{s}_{c}.png", 4)
        cores.setdefault(c, core_frames)
    for c, frames in cores.items():
        save_strip(frames, RES / "textures" / "item" / f"staff_icon_core_{c}.png", 4)


# Магические предметы без 3D-модели: блик и пульс светящихся пикселей поверх прежнего значка.
SHINY = [f"{a}_{p}" for a in ("ether_steel", "void", "starsilver", "ash_iron") for p in ("helmet", "chestplate", "leggings", "boots")] + [
    "brass_sigil_socket", "star_sigil_socket", "ether_sigil_socket", "aqua_shard", "chaos_shard", "ignis_shard", "ordo_shard", "terra_shard", "ventus_shard", "silent_shard",
         "essence_crystal", "star_fragment", "threshold_heart", "world_thread", "underside_key", "crown_of_silence",
         "reserve_amulet", "silent_amulet", "step_ring", "ether_battery", "void_dust", "silent_dust", "insight_dust",
         "ether_steel_ingot", "starsilver_ingot", "void_matter_ingot", "quicksilver", "forbidden_scroll", "star_chart",
         "vision_map", "monocle", "journal", "golem_staff", "clear_mind_draught", "node_core", "empty_core",
         "alchemist_core", "balanced_core", "cleaner_core", "collector_core", "corruption_core", "guard_core",
         "harvester_core", "lumberjack_core", "porter_core", "shepherd_core",
         "sigil_chain_lightning", "sigil_exchange", "sigil_gust", "sigil_lantern", "sigil_raise", "sigil_rift",
         "sigil_spark", "sigil_stasis", "sigil_transfer", "sigil_ward", "sigil_wind_step",
         "sigil_frost_lance", "sigil_mend", "sigil_stone_spikes", "sigil_vortex", "guide_book",
         "sigil_wind_blades", "sigil_quake", "sigil_drain", "sigil_meteor", "sigil_growth", "sigil_ore_sense",
         "sigil_levitate", "sigil_ether_bridge",
         "golem_seal_receive", "golem_seal_request", "golem_seal_send", "golem_seal_zone",
         "golem_upgrade_fire_resistance", "golem_upgrade_luck", "golem_upgrade_self_repair", "golem_upgrade_silence",
         "golem_upgrade_silk_touch", "golem_upgrade_speed", "golem_upgrade_strength", "golem_upgrade_swimming",
         "golem_upgrade_vision"]


def shiny_icons(names=None):
    """Полоса с бликом. Без списка — SHINY и все значки GenItems с пометкой shiny."""
    if names is None:
        import GenItems
        names = list(dict.fromkeys(SHINY + [n for n, d in GenItems.ICONS.items() if d[2]]))
    done = 0
    for name in names:
        path = RES / "textures" / "item" / f"{name}.png"
        if not path.exists():
            print("  нет значка", name)
            continue
        base = np.asarray(first_frame(path)).astype(np.float32) / 255.0
        if base.shape[0] != N:
            base = np.asarray(Image.fromarray((base * 255).astype(np.uint8)).resize((N, N), Image.NEAREST)).astype(np.float32) / 255
        frames = [glint(base.copy(), f, 0.4) for f in range(FRAMES)]
        save_strip(frames, path, 4)
        done += 1
    return done


def main():
    if not RES.exists():
        sys.exit("Запускайте из папки mod: нет " + str(RES))
    for prefix in ("ether_steel", "void_matter", "starsilver"):
        for kind in ("sword", "pickaxe", "axe", "shovel"):
            name = f"{prefix}_{kind}"
            geo_icon("item", name, name, VIEW_DIAGONAL)
    weapon_icons_111()
    staff_icons()
    print("значки из моделей: 12 инструментов, 35 посохов + 5 сердечников; анимированных силуэтов:", shiny_icons())


def weapon_icons_111():
    for name in WEAPONS_111:
        geo_icon("item", name, name, VIEW_DIAGONAL)
    geo_icon("item", "prismatite_bow", "prismatite_bow", VIEW_BOW, skip={"arrow"})
    for name in TROPHIES_112:
        geo_icon("item", name, name, VIEW_FLAIL if name == "toll_flail" else VIEW_DIAGONAL)


def armor_only():
    for model, item in (("ether_steel_armor", "ether_steel"), ("void_armor", "void"), ("starsilver_armor", "starsilver")):
        for piece, (roots, view, spread) in ARMOR_PIECES.items():
            geo_icon("armor", model, f"{item}_{piece}", view, roots, spread)


if __name__ == "__main__":
    if "--weapons" in sys.argv:
        weapon_icons_111()
    elif "--shiny" in sys.argv:
        print("анимированных силуэтов:", shiny_icons())
    else:
        armor_only() if "--armor" in sys.argv else main()
