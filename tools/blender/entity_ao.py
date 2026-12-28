"""Затенение мобов (п. 4.45): модели существ — кубики (models/entity/*.json, их читает JsonEntityModels); в их текстуру
(в её же развёртку, как у ванильных моделей) запекается затенение в позе покоя — под головой, между лапами,
в стыках частей, у земли. Ступенями, без размытия: пиксель-арт остаётся пиксель-артом.

Повторный запуск не затемняет дважды: исходник текстуры хранится в tools/blender/src/entity/ вместе с отпечатком
запечённого результата; если GenArt перерисовал текстуру, исходником становится новая.
Слизни и девы из студня (п. 4.82) пропущены: ядро под полупрозрачной оболочкой ушло бы в тень.

С п. 4.51 — и оружие, инструменты, броня на GeckoLib: исходники tools/geo_src/*.json (тот же формат), текстуры
textures/geo. Части с "float" (кольца знаков, парящие кристаллы) движутся — тени от них не запекаются; пола нет
(у оружия начало координат — рукоять, пол разрезал бы её)."""
import hashlib
import json
import math
import shutil

import bmesh
import bpy
import numpy as np
from mathutils import Euler, Matrix, Vector

import arcanum_blender as ab

SRC = ab.ROOT / "tools" / "blender" / "src" / "entity"
GEAR = (ab.ROOT / "tools" / "geo_src", ab.RES / "textures" / "geo", ab.ROOT / "tools" / "blender" / "src" / "geo")
MOBS = (ab.RES / "models" / "entity", ab.RES / "textures" / "entity", SRC)
SKINS = {  # одна модель — несколько окрасов (п. 4.54); у големов (п. 4.113) модель и текстура свои у каждого материала
         "threshold_guardian": ["construct_guardian"],
         "threshold_sentinel": ["construct_sentinel"],  # п. 4.86: у привратника своя модель
         "corrupted_beast": ["corrupted_beast", "corrupted_beast_ash", "corrupted_beast_blight"],
         "whisperer": ["whisperer", "whisperer_violet"],
         # существа мира (п. 4.75)
         "ether_moth": ["ether_moth", "ether_moth_azure", "ether_moth_violet"],
         "shardback": [f"shardback_{e}" for e in ("ignis", "aqua", "terra", "ventus", "ordo", "chaos")],
         "storm_wisp": ["storm_wisp", "storm_wisp_violet"],
         "grove_keeper": ["grove_keeper", "grove_keeper_oak", "grove_keeper_autumn"],
         "void_ray": ["void_ray", "void_ray_abyss"],
         # обитатели Изнанки (п. 4.101); у ловчего полупрозрачны только вуали — тело плотное, тени нужны
         "mossback": ["mossback", "mossback_lichen", "mossback_rust"],
         "veil_stalker": ["veil_stalker", "veil_stalker_pale"],
         "ash_revenant": ["ash_revenant", "ash_revenant_bronze"],
         # звери дальних земель (п. 4.102)
         "honey_bruin": ["honey_bruin", "honey_bruin_dark", "honey_bruin_pale"],
         "sun_scarab": ["sun_scarab", "sun_scarab_ruby", "sun_scarab_azure"],
         "frost_stag": ["frost_stag", "frost_stag_dusk"],
         "mist_heron": ["mist_heron", "mist_heron_slate"],
         "moon_lynx": ["moon_lynx", "moon_lynx_shadow"],
         # башня мага (п. 4.123)
         "wandering_arcanist": ["wandering_arcanist", "wandering_arcanist_ochre"],
         "living_tome": ["living_tome", "living_tome_teal"],
         "path_gate": ["path_gate", "path_gate_old"],
         "rune_millstones": ["rune_millstones"], "ether_furnace": ["ether_furnace"], "assembly_stand": ["assembly_stand"], "thread_reel": ["thread_reel"], "ore_caller": ["ore_caller"], "rune_reaper": ["rune_reaper"],
         # Великий улей (п. 4.125)
         "hive_queen": ["hive_queen"], "hive_guard": ["hive_guard"],
         # Склеп (п. 4.140)
         "mad_mage": ["mad_mage"], "mage_double": ["mage_double"]}
SKIP = {"creeping_slime", "slime_bubble", "slime_tendril", "mother_of_slime", "slime_daughter_caustic", "slime_daughter_mire", "slime_daughter_brood",
        "choir_silencer", "choir_herald", "choir_healer",
        "prism_jelly", "mire_lurker"}  # п. 4.101: стеклянная медуза и студенистый тинник — полупрозрачные  # голоса Хора (п. 4.85) — полупрозрачные, светятся  # девы из студня (п. 4.82) — тоже полупрозрачные


FURRY = {"frost_antler_helm", "lynx_hood", "bruin_mantle"}  # п. 4.115: мех из множества мелких прядей


# у кого тень слабее: на ярусах сукна полная читалась кладкой и темнила лицо, на бумаге — грязью (п. 4.123)
SOFT = {"threshold_guardian": 0.6, "threshold_sentinel": 0.6, "wandering_arcanist": 0.4, "living_tome": 0.45, "path_gate": 0.7, "rune_millstones": 0.7, "ether_furnace": 0.7, "assembly_stand": 0.7, "thread_reel": 0.7, "ore_caller": 0.7, "rune_reaper": 0.7, "hive_queen": 0.7, "hive_guard": 0.7, "mad_mage": 0.45, "mage_double": 0.45}


def geckolib(name):
    """Моб рисуется GeckoLib — у него развёртка по граням из GenGeo (face_uv), а не коробкой ModelPart."""
    # п. 4.115: и броня — без неё тени лат запекались по коробочной раскладке и ложились на соседние грани швами
    return any((ab.RES / "geo" / kind / f"{name}.geo.json").exists() for kind in ("entity", "item", "armor"))


def cube_quads(c, tw, th, ceil_uv=False):
    """Четыре угла (в пикселях модели) и UV каждой грани кубика — как ModelPart.Cube. ceil_uv (п. 4.103): острова
    по размерам, округлённым вверх, — так их красит GenArt и так их отдаёт GeckoLib GenGeo (face_uv). С дробными
    размерами (лофты, круглые бруски) раскладка коробки по точным размерам съезжала: тень грани ложилась частью на
    соседний остров, и в игре по телу шли тёмные швы-полосы."""
    (x, y, z), (dx, dy, dz) = c["origin"], c["size"]
    g = c.get("inflate", 0.0)
    x0, y0, z0, x1, y1, z1 = x - g, y - g, z - g, x + dx + g, y + dy + g, z + dz + g
    if c.get("mirror"):
        x0, x1 = x1, x0
    v = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]
    u, w = c["uv"]
    if ceil_uv:
        dx, dy, dz = (math.ceil(s - 1e-9) for s in (dx, dy, dz))
    f4, f5, f6, f7, f8, f9 = u, u + dz, u + dz + dx, u + dz + 2 * dx, u + 2 * dz + dx, u + 2 * dz + 2 * dx
    f10, f11, f12 = w, w + dz, w + dz + dy
    polys = [([5, 4, 0, 1], f5, f10, f6, f11), ([2, 3, 7, 6], f6, f11, f7, f10), ([0, 4, 7, 3], f4, f11, f5, f12),
             ([1, 0, 3, 2], f5, f11, f6, f12), ([5, 1, 2, 6], f6, f11, f8, f12), ([4, 5, 6, 7], f8, f11, f9, f12)]
    out = []
    for idx, u1, v1, u2, v2 in polys:
        uvs = [(u2, v1), (u1, v1), (u1, v2), (u2, v2)]
        pts = [v[i] for i in idx]
        if c.get("mirror"):
            pts, uvs = pts[::-1], uvs[::-1]
        out.append((pts, [(a / tw, b / th) for a, b in uvs]))
    return out


KITS = {}


def walk(part, parent_m, tw, th, out, ceil_uv=False):
    if part.get("float"):
        return
    if part.get("name", "").startswith("kit_"):
        # вещи ядер голема (п. 4.113) лежат в модели одна в другой, а видна одна: запекаем их поодаль, иначе короб
        # носильщика оставил бы тень на спине лесоруба
        kit = part["name"].split("_")[1]
        KITS.setdefault(kit, len(KITS) + 1)
        parent_m = Matrix.Translation(Vector((160 * KITS[kit], 0, 0))) @ parent_m
    px, py, pz = part["pivot"]
    rx, ry, rz = (math.radians(a) for a in part.get("rotation", [0, 0, 0]))
    local = Matrix.Translation(Vector((px, py, pz))) @ Euler((rx, ry, rz), "XYZ").to_matrix().to_4x4()
    m = parent_m @ local
    for c in part.get("cubes", []):
        for pts, uvs in cube_quads(c, tw, th, ceil_uv):
            out.append(([m @ Vector(p) for p in pts], uvs))
    for ch in part.get("children", []):
        walk(ch, m, tw, th, out, ceil_uv)


def to_blender(p):
    """Пиксели модели (y вниз, земля на y = 24) → Blender в блоках (z вверх, земля на z = 0)."""
    return Vector((p.x, p.z, 24 - p.y)) / 16


def bake_model(name, where=MOBS):
    src_dir, tex_dir, backup = where
    data = json.loads((src_dir / f"{name}.json").read_text(encoding="utf-8"))
    tw, th = data["texture"]
    quads = []
    armor = name.endswith("_armor")
    for i, part in enumerate(data["parts"]):
        # броня (п. 4.60): части тела запекаются врозь — иначе внутренние грани поножей и сапог, сомкнутые в позе
        # покоя, уходили в черноту и проступали на ходу; тени под пластинами внутри одной части остаются
        start = Matrix.Translation(Vector((48 * (i % 4), 0, 48 * (i // 4)))) if armor else Matrix.Identity(4)
        walk(part, start, tw, th, quads, geckolib(name))  # п. 4.107: и оружие — тоже по округлённым вверх размерам
    if not quads:
        return f"{name}: пропущено (все части движутся)"
    ab._clear_scene()
    bm = bmesh.new()
    uvl = bm.loops.layers.uv.new("UVMap")
    for pts, uvs in quads:
        vs = [bm.verts.new(to_blender(p)) for p in pts]
        try:
            f = bm.faces.new(vs)
        except ValueError:
            continue
        for loop, (u, v) in zip(f.loops, uvs):
            loop[uvl].uv = (u, 1 - v)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    me.materials.append(bpy.data.materials.new("skin"))
    obj = bpy.data.objects.new(name, me)
    bpy.context.scene.collection.objects.link(obj)
    skin0 = tex_dir / f"{SKINS.get(name, [name])[0]}.png"
    img0 = bpy.data.images.load(str(skin0))
    W, H = img0.size
    bpy.data.images.remove(img0)
    m = ab.Model(name)
    m.obj, m.size, m.materials = obj, (W, H), ["skin"]
    if where is MOBS:
        floor = bpy.data.meshes.new("floor")
        bmf = bmesh.new()
        bmesh.ops.create_grid(bmf, x_segments=1, y_segments=1, size=3.0)
        bmf.to_mesh(floor)
        fobj = bpy.data.objects.new("floor", floor)
        bpy.context.scene.collection.objects.link(fobj)
    img = bpy.data.images.new("bake_ao", W, H, float_buffer=True, alpha=True)
    # 256 лучей и шаг 1/16 (п. 4.65): при 64 лучах затенение выходило зернистым, а округление до 1/8 превращало
    # зерно в рябь из отдельных пикселей — она мерцала на броне и оружии. Размывать нельзя: смешались бы острова UV.
    ao = ab._bake_pass(obj, img, "ao", ["skin"], 256)[..., 0]
    # на броне тень мягче: пластины чистые, без грязи в стыках; на мехе — едва: каждая прядь накрывает соседнюю, и при
    # обычной силе тень ложилась тёмной кладкой, а белая опушка серела (п. 4.115)
    depth = 0.16 if name in FURRY else 0.3 if armor or name.startswith("golem_") else 0.5
    depth *= SOFT.get(name, 1.0)
    shade = np.round((1 - depth * (1 - np.clip(ao, 0, 1))) * 16) / 16
    if where is GEAR and shade.shape[0] % 2 == 0 and shade.shape[1] % 2 == 0:
        # снаряжение (п. 4.66): тень — по пикселям модели (2×2 текселя), как и сама текстура
        H, W = shade.shape
        shade = np.repeat(np.repeat(shade.reshape(H // 2, 2, W // 2, 2).mean(axis=(1, 3)), 2, axis=0), 2, axis=1)
    done = []
    for skin in SKINS.get(name, [name]):
        done.append(apply(skin, shade, tex_dir, backup))
    return f"{name}: {', '.join(done)}"


def apply(skin, shade, tex_dir=MOBS[1], backup=SRC):
    tex = tex_dir / f"{skin}.png"
    backup.mkdir(parents=True, exist_ok=True)
    base, mark = backup / f"{skin}.png", backup / f"{skin}.baked"
    cur = hashlib.sha1(tex.read_bytes()).hexdigest()
    if not base.exists() or not mark.exists() or mark.read_text().strip() != cur:
        shutil.copy(tex, base)  # текстура свежая (GenArt) — она и есть исходник
    im = bpy.data.images.load(str(base))
    w, h = im.size
    a = np.empty(w * h * 4, dtype=np.float32)
    im.pixels.foreach_get(a)
    bpy.data.images.remove(im)
    arr = (a.reshape(h, w, 4)[::-1] * 255 + 0.5).astype(np.uint8)
    if shade.shape[:2] == arr.shape[:2]:
        shade = shade.copy()
        # светящиеся детали (слой _glow) не затеняются (п. 4.65): на мелких знаках и камнях тень ложилась пятнами,
        # а светящийся слой поверх делал их рябыми
        glow = tex_dir / f"{skin}_glow.png"
        if glow.exists():
            gi = bpy.data.images.load(str(glow))
            if tuple(gi.size) == (w, h):
                ga = np.empty(w * h * 4, dtype=np.float32)
                gi.pixels.foreach_get(ga)
                shade[ga.reshape(h, w, 4)[::-1][..., 3] > 0] = 1.0
            bpy.data.images.remove(gi)
        rgb = arr[..., :3].astype(np.float32) * shade[..., None]
        arr[..., :3] = np.clip(rgb, 0, 255).astype(np.uint8)
    ab.save_png(arr, tex)
    mark.write_text(hashlib.sha1(tex.read_bytes()).hexdigest())
    return skin


def run(only=None):
    out = []
    for p in sorted((ab.RES / "models" / "entity").glob("*.json")):
        if p.stem in SKIP or (only and p.stem not in only):
            continue
        out.append(bake_model(p.stem))
    for p in sorted(GEAR[0].glob("*.json")):
        if only and p.stem not in only:
            continue
        out.append(bake_model(p.stem, GEAR))
    return "entity_ao: " + "; ".join(out)
