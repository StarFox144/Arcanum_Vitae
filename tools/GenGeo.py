"""Анимированные модели боссов для GeckoLib (п. 4.50).

  python tools/GenGeo.py      (после GenArt: геометрия берётся из его вывода models/entity/*.json)

- геометрия: models/entity/<модель>.json (формат JsonEntityModels: Java-оси, y вниз, точки поворота частей
  относительные) → geo/entity/<существо>.geo.json (Bedrock: y вверх от земли, всё абсолютно; x и углы — как в Java:
  так у Mojang, например курица: body [90,0,0] в обоих изданиях; GeckoLib сам зеркалит x и углы x/y при загрузке);
- риг: у исходных моделей части плоские (голова, руки, тело — соседи), поэтому наклон тела отрывал бы голову и руки.
  Здесь добавляются кости root (у земли: всё существо), torso (пояс: тело, руки, шея) и neck (над головой:
  хореография; сама голова остаётся свободной — её поворачивает взгляд, DefaultedEntityGeoModel turnsHead);
- анимации: animations/entity/<существо>.animation.json — ключевые кадры с плавными переходами (easing); значения
  пишутся в Java-соглашении (как ModelPart: xRot < 0 — рука вперёд/вверх, x > 0 у тела — наклон вперёд, y вниз);
  в Bedrock углы те же, смещение y — вверх. Свечение — слоем _glow (как раньше, RenderType.eyes), без _glowmask.
"""
import json
import math
import re

import numpy as np
import pathlib

import boss_stages

RES = pathlib.Path("src/main/resources/assets/arcanum")

# Студень и ядро слизей, части с точкой у земли — уже так в GenArt; переопределения не нужны (п. 4.54).
PIVOTS = {}


def face_uv(uv, size):
    """Развёртка по граням (п. 4.66) вместо развёртки коробки. GeckoLib раскладывает коробку по размерам, округлённым
    ВНИЗ (Math.floor), а GenArt красит острова по размерам, округлённым ВВЕРХ: у детали в 0,5 пикселя грань получала
    нулевую развёртку и брала цвет точки на стыке текселей (часто в прозрачном углу раскладки) — пиксели «сыпались»,
    в гранях появлялись дырки, сквозь которые видно небо; у размеров 1,5, 2,25 грань съезжала на соседний остров,
    а разведение совпадающих граней (2 → 1,98) сдвигало и целые. Здесь — ровно острова GenArt (unwrap с ceil),
    в той же раскладке, что у коробки: восток — правый остров, север — передний, запад — левый, юг — задний, низ —
    перевёрнут по v. Отражение (mirror) не нужно: каждая деталь — со своими островами."""
    u, v = uv
    w, h, d = (math.ceil(x - 1e-9) for x in size)
    faces = {"east": ([u, v + d], [d, h]), "north": ([u + d, v + d], [w, h]), "west": ([u + d + w, v + d], [d, h]),
             "south": ([u + 2 * d + w, v + d], [w, h]), "up": ([u + d, v], [w, d]), "down": ([u + d + w, v + d], [w, -d])}
    return {k: {"uv": a, "uv_size": b} for k, (a, b) in faces.items() if b[0] != 0 and b[1] != 0}


FLAT = 0.06  # толщина плоских деталей (п. 4.114)


def thicken(cube):
    """П. 4.114: у плоскости нулевой толщины (крыло, перо, рваный подол) лицо и изнанка лежали в одном месте и спорили
    за глубину — по рисунку шла рябь. Раздвигаем их на 0,06 пикселя; боковых граней у плоскости нет (face_uv их не дал)."""
    for k in range(3):
        if cube["size"][k] == 0:
            cube["origin"][k] = round(cube["origin"][k] - FLAT / 2, 4)
            cube["size"][k] = FLAT
    return cube


def geo(entity, source, rig, src_dir=RES / "models" / "entity", kind="entity"):
    data = json.loads((src_dir / f"{source}.json").read_text(encoding="utf-8"))
    tw, th = data["texture"]
    pivots = PIVOTS.get(entity, {})
    bones = []

    def walk(part, parent, ax, ay, az):
        px, py, pz = part["pivot"]
        ax, ay, az = ax + px, ay + py, az + pz
        rx, ry, rz = part.get("rotation", [0, 0, 0])
        bone = {"name": part["name"], "pivot": list(pivots.get(part["name"], (ax, 24 - ay, az)))}
        if parent:
            bone["parent"] = parent
        if rx or ry or rz:
            bone["rotation"] = [rx, ry, rz]
        cubes = []
        for c in part.get("cubes", []):
            (ox, oy, oz), (sx, sy, sz) = c["origin"], c["size"]
            if min(sx, sy, sz) < 0:  # крошечный шарик: крайний слой вывернут наизнанку, снаружи его не видно
                continue
            cube = {"origin": [ax + ox, 24 - (ay + oy + sy), az + oz], "size": [sx, sy, sz], "uv": face_uv(c["uv"], (sx, sy, sz))}
            if c.get("inflate"):
                cube["inflate"] = c["inflate"]
            cubes.append(thicken(cube))
        if cubes:
            bone["cubes"] = cubes
        bones.append(bone)
        for ch in part.get("children", []):
            walk(ch, part["name"], ax, ay, az)

    for part in data["parts"]:
        walk(part, None, 0, 0, 0)
    if rig:
        waist, upper = rig
        by = {b["name"]: b for b in bones}
        head = by["head"]
        neck = {"name": "neck", "pivot": list(head["pivot"])}
        head["parent"] = "neck"
        rigged = [{"name": "root", "pivot": [0, 0, 0]}, {"name": "torso", "parent": "root", "pivot": list(waist)}, neck]
        for b in rigged[2:] + bones:
            if "parent" not in b:
                b["parent"] = "torso" if b["name"] in upper else "root"
        bones = rigged + bones
    moved = separate_coplanar(entity, bones)
    if moved:
        print(f"  {entity}: разведено совпадающих граней — {moved}")
    out = {"format_version": "1.12.0", "minecraft:geometry": [{
        "description": {"identifier": f"geometry.arcanum.{entity}", "texture_width": tw, "texture_height": th,
                        "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1.5, 0]},
        "bones": bones}]}
    path = RES / "geo" / kind / f"{entity}.geo.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(out, indent=1) + "\n", encoding="utf-8", newline="\n")
    return {b["name"] for b in bones}


# ---------- ключевые кадры ----------
def rot(frames, easing="easeInOutSine"):
    """frames: {время: (x, y, z)} в градусах, Java-соглашение (в Bedrock-файле числа те же)."""
    return {f"{t:.2f}": {"vector": list(v), "easing": easing} for t, v in sorted(frames.items())}


def pos(frames, easing="easeInOutSine"):
    """frames: {время: (x, y, z)} в пикселях, Java-соглашение (y вниз) → Bedrock (y вверх)."""
    return {f"{t:.2f}": {"vector": [v[0], -v[1], v[2]], "easing": easing} for t, v in sorted(frames.items())}


def scl(frames, easing="easeInOutSine"):
    return {f"{t:.2f}": {"vector": list(v), "easing": easing} for t, v in sorted(frames.items())}


def anim(length, bones, loop=None):
    a = {"animation_length": length, "bones": bones}
    if loop:
        a["loop"] = loop
    return a


def mirror(frames):
    """Для левой руки/ноги: тот же замах, но разворот (y) и отвод в сторону (z) — зеркально."""
    return {t: (x, -y, -z) for t, (x, y, z) in frames.items()}


def flip_x(frames):
    """Противофаза: замах x с обратным знаком (ноги, руки при ходьбе)."""
    return {t: (-x, y, z) for t, (x, y, z) in frames.items()}


# ---------- Существа (п. 4.50, подробные — п. 4.54) ----------
# Скелет каждого существа задан в GenArt (root/torso/neck/head и парные _r/_l). У всех есть:
#   ambient — всегда идёт отдельным контроллером (короны, орбиты, нимб, станок, лоскуты): не дёргается при смене
#             покоя и ходьбы;
#   idle, walk (у ходящих), death — основной контроллер; hurt — вздрагивание при ударе (свой контроллер);
#   действия (удары, заклинания) и «причуды» (fidget: вой, обнюхивание, напряжение мышц…) — по сигналу.
# Значения в Java-соглашении: x > 0 у тела/шеи — наклон вперёд, у висящей руки/ноги — назад; x < 0 у руки — вперёд
# и вверх; у хвоста и щупалец, вытянутых назад/вперёд, x > 0 — кончик вверх/вниз соответственно.

# Модели, чьи ключи анимаций общие с другой (у дочерей Матери — «animation.slime_daughter.*»; как BossAnims.animName)
ANIM_PREFIX = {"slime_daughter_caustic": "slime_daughter", "slime_daughter_mire": "slime_daughter",
               "slime_daughter_brood": "slime_daughter", "choir_silencer": "choir_singer", "choir_herald": "choir_singer",
               "choir_healer": "choir_singer"}

ENTITIES = {
    # существо: (модель-источник, ходит ли, действия, причуды)
    # п. 4.86: Страж — новая модель (арка-портал на спине, ядро, парящие плиты); привратник — своя модель
    "threshold_guardian": ("threshold_guardian", True, ["attack", "slam", "dash", "chain", "sweep", "roar", "fissure", "throw", "gate",
                                                        "emerge", "leap", "volley"], ["flex"]),
    "threshold_sentinel": ("threshold_sentinel", True, ["attack", "guard", "bash"], ["flex", "tap", "scan"]),
    # п. 4.82: Матерь Слизи и её дочери — девы из студня
    # п. 4.88: новые удары Матери — пузыри, щупальца, зов, гейзеры, смена фазы; причуды — колыбель и кружение
    "mother_of_slime": ("mother_of_slime", True, ["lash", "spit", "embrace", "birth", "melt", "rise", "rain", "tide", "columns", "bubble", "tendril",
                                                  "lure", "geyser", "phase"], ["preen", "cradle", "twirl"]),
    "slime_bubble": ("slime_bubble", False, [], []),
    "slime_tendril": ("slime_tendril", False, ["rise", "slam", "sink"], []),
    # п. 4.83: у каждой дочери своя модель; ключи анимаций — общие (ANIM_PREFIX), файл — свой
    "slime_daughter_caustic": ("slime_daughter_caustic", True, ["lash", "cast"], ["preen"]),
    "slime_daughter_mire": ("slime_daughter_mire", True, ["lash", "cast"], ["preen"]),
    "slime_daughter_brood": ("slime_daughter_brood", True, ["lash", "cast"], ["preen"]),
    # п. 4.85: три голоса Хора — свои модели, ключи анимаций общие (ANIM_PREFIX)
    "choir_silencer": ("choir_silencer", False, ["cast", "note", "call", "chorus", "rise", "volley", "song", "toll"], ["hymn"]),
    "choir_herald": ("choir_herald", False, ["cast", "note", "call", "chorus", "rise", "volley", "song", "toll"], ["hymn"]),
    "choir_healer": ("choir_healer", False, ["cast", "note", "call", "chorus", "rise", "volley", "song", "toll"], ["hymn"]),
    "world_weaver": ("world_weaver", False, ["whip", "weave", "throw", "snare", "warp", "rend", "roar", "reel", "canopy", "needles", "stagger"], ["spin"]),
    "corrupted_beast": ("corrupted_beast", True, ["attack", "pounce", "claw", "run"], ["howl", "sniff", "snarl", "scratch", "shake", "dig"]),
    "whisperer": ("whisperer", True, ["attack", "rake", "curse", "appear"], ["whisper", "beckon", "twitch", "loom", "scry"]),
    "tumor": ("tumor", False, ["spawn", "quiver", "lash", "grow_in", "grow"], ["gulp", "peer", "burp", "grope"]),
    "creeping_slime": ("creeping_slime", False, ["hop", "land", "lunge"], ["jiggle", "peek", "burp", "gulp"]),
    # существа мира (п. 4.75); «ходьба» летунов — полёт с места на место
    "ether_moth": ("ether_moth", True, ["dust", "perch_in", "perch"], ["flutter", "loop", "peer"]),
    "shardback": ("shardback", True, ["hide", "charge", "burst"], ["graze", "shake", "peek", "stretch"]),
    "storm_wisp": ("storm_wisp", True, ["charge", "zap", "nova"], ["rumble", "swirl", "fizz"]),
    "grove_keeper": ("grove_keeper", True, ["slam", "snare", "swipe", "run"], ["root", "tend", "listen", "bask", "stroke", "nest"]),
    "void_ray": ("void_ray", True, ["dive", "pulse", "rebound", "hover_in", "hover"], ["roll", "soar"]),
    # п. 4.101: обитатели Изнанки; позы (висит, пепел, зарылся) — <поза>_in и петля <поза>, требуются как действия
    "mossback": ("mossback", True, ["graze", "bellow", "run"], ["sniff", "shake", "sit", "stomp", "dust"]),
    "veil_stalker": ("veil_stalker", True, ["attack", "pounce", "veil", "hang_in", "hang", "run"], ["twitch", "listen", "whet", "weave", "preen"]),
    "prism_jelly": ("prism_jelly", True, ["charge", "shoot", "pulse"], ["chime", "spin"]),
    "ash_revenant": ("ash_revenant", True, ["cleave", "sweep", "reform", "roar", "ash_in", "ash"], ["flare", "salute", "kneel", "inspect"]),
    "mire_lurker": ("mire_lurker", True, ["tongue", "bite", "spit", "emerge", "submerged_in", "submerged"], ["croak", "blink", "snap"]),
    # п. 4.102: звери дальних земель; позы — скарабей спит, цапля летит
    "honey_bruin": ("honey_bruin", True, ["roar", "swipe", "throw", "raid", "feast", "run"], ["scratch", "sniff", "rub", "lookout", "shake"]),
    "sun_scarab": ("sun_scarab", True, ["flare", "ram", "jab", "sleep_in", "sleep"], ["polish", "wiggle", "balance"]),
    "frost_stag": ("frost_stag", True, ["breath", "ram", "toss", "charge", "rest_in", "rest", "run"], ["bugle", "paw", "shake", "graze", "rear"]),
    "mist_heron": ("mist_heron", True, ["fish", "bow", "fly_in", "fly", "rest_in", "rest", "run"], ["preen", "stretch", "dance", "clack", "ruffle"]),
    "moon_lynx": ("moon_lynx", True, ["swipe", "maul", "pounce", "hiss", "sit_in", "sit", "run"], ["groom", "stalk", "stretch", "knead", "tap"]),
    # п. 4.123: странник — разговоры, торг, вихрь ухода и прихода
    "wandering_arcanist": ("wandering_arcanist", True, ["greet", "talk", "yes", "no", "present", "vanish", "arrive"],
                           ["beard", "stargaze", "shrug_pack", "tap"]),
    "living_tome": ("living_tome", True, ["bite", "ink", "wake", "shut_in", "shut"], ["riffle", "shake", "yawn"]),
    "path_gate": ("path_gate", False, [], []),
    # п. 4.132: большие машины — кости двигает MachineRenderer
    "rune_millstones": ("rune_millstones", False, [], []),
    "ether_furnace": ("ether_furnace", False, [], []),
    "assembly_stand": ("assembly_stand", False, [], []),
    "thread_reel": ("thread_reel", False, [], []),
    "ore_caller": ("ore_caller", False, [], []),
    "rune_reaper": ("rune_reaper", False, [], []),
}


def osc(L, amp, base=(0, 0, 0), phase=0.0, cycles=1, n=12):
    """base + amp·sin(2π(cycles·t/L + phase)); n точек на период — для линейной интерполяции."""
    out = {}
    steps = n * cycles
    for k in range(steps + 1):
        s = math.sin(2 * math.pi * (k / n + phase))
        out[round(L * k / steps, 3)] = tuple(round(b + a * s, 3) for a, b in zip(amp, base))
    return out


def lin(frames):
    return rot(frames, "linear")


def turn(L, deg, axis=1):
    v = [0, 0, 0]
    v[axis] = deg
    return lin({0: (0, 0, 0), L: tuple(v)})


def both(frames_r, name, bones, kind="rotation", fn=None):
    """Правая кость и зеркальная левая."""
    f = fn or rot
    bones.setdefault(f"{name}_r", {})[kind] = f(frames_r)
    bones.setdefault(f"{name}_l", {})[kind] = f(mirror(frames_r))


# --- Стражи Порога: колени и локти ---

def construct_anims(big):
    k = 1.0 if big else 0.85
    a = {}
    a["ambient"] = anim(6.0, {
        "crown": {"rotation": lin({0: (0, 0, 0), 6: (0, 240, 0)}), "position": pos(osc(6.0, (0, 0.6, 0), cycles=2), "linear")},
        "orbit": {"rotation": lin({0: (0, 0, 0), 6: (0, -180, 0)}), "position": pos(osc(6.0, (0, 1.0, 0)), "linear")}}, True)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 1.5: (2.5, 0, 0), 3: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 1.5: (0, 0.5, 0), 3: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.75: (-2, 8, 0), 2.25: (-2, -8, 0), 3: (0, 0, 0)})}}
    both({0: (0, 0, 3), 1.5: (-5, 0, 6), 3: (0, 0, 3)}, "arm", b)
    both({0: (-12, 0, 0), 1.5: (-17, 0, 0), 3: (-12, 0, 0)}, "forearm", b)
    a["idle"] = anim(3.0, b, True)
    # ходьба: колено сгибается, когда нога идёт вперёд; руки — в противофазе, локти чуть согнуты
    b = {"leg_r": {"rotation": rot({0: (30 * k, 0, 0), 0.6: (-30 * k, 0, 0), 1.2: (30 * k, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-30 * k, 0, 0), 0.6: (30 * k, 0, 0), 1.2: (-30 * k, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.3: (32 * k, 0, 0), 0.6: (4, 0, 0), 0.9: (4, 0, 0), 1.2: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (4, 0, 0), 0.3: (4, 0, 0), 0.6: (0, 0, 0), 0.9: (32 * k, 0, 0), 1.2: (4, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-24 * k, 0, 4), 0.6: (24 * k, 0, 4), 1.2: (-24 * k, 0, 4)})},
         "arm_l": {"rotation": rot({0: (24 * k, 0, -4), 0.6: (-24 * k, 0, -4), 1.2: (24 * k, 0, -4)})},
         "forearm_r": {"rotation": rot({0: (-28, 0, 0), 0.6: (-10, 0, 0), 1.2: (-28, 0, 0)})},
         "forearm_l": {"rotation": rot({0: (-10, 0, 0), 0.6: (-28, 0, 0), 1.2: (-10, 0, 0)})},
         "torso": {"rotation": rot({0: (5, 6 * k, 2.5), 0.6: (5, -6 * k, -2.5), 1.2: (5, 6 * k, 2.5)}),
                   "position": pos({0: (0, 0, 0), 0.3: (0, 0.8, 0), 0.6: (0, 0, 0), 0.9: (0, 0.8, 0), 1.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (-4, -6 * k, 0), 0.6: (-4, 6 * k, 0), 1.2: (-4, -6 * k, 0)})}}
    a["walk"] = anim(1.2, b, True)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.2: (-12, 0, 0), 0.34: (18, 0, 0), 0.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (-10, 0, 0), 0.34: (8, 0, 0), 0.6: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.2: (-165, 0, 10), 0.34: (-35, 0, 4), 0.6: (0, 0, 0)}, "arm", b, fn=lambda f: rot(f, "easeInOutQuad"))
    both({0: (-12, 0, 0), 0.2: (-40, 0, 0), 0.34: (0, 0, 0), 0.6: (-12, 0, 0)}, "forearm", b)
    a["attack"] = anim(0.6, b)
    # причуда: разминает руки — сгибает локти, смотрит на кулаки
    b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.6: (14, -28, 0), 1.3: (14, 28, 0), 1.9: (0, 0, 0), 2.4: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.5: (-4, 0, 0), 1.7: (-4, 0, 0), 2.4: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.5: (-70, 0, 35), 1.7: (-72, 0, 35), 2.4: (0, 0, 0)}, "arm", b)
    both({0: (-12, 0, 0), 0.5: (-100, 0, 0), 1.0: (-115, 0, 0), 1.7: (-100, 0, 0), 2.4: (-12, 0, 0)}, "forearm", b)
    a["flex"] = anim(2.4, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 4), 0.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-14, 0, 0), 0.4: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.1: (15, 0, 10), 0.4: (0, 0, 0)}, "arm", b)
    a["hurt"] = anim(0.4, b)
    # смерть: встаёт на колени (бедро вперёд, голень назад), торс валится вперёд
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.35: (16, 0, 4), 1.0: (70, 0, 8)}, "easeInQuad"),
                   "position": pos({0: (0, 0, 0), 0.35: (0, 3, 0), 1.0: (0, 7, -2)}, "easeInQuad")},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (18, 0, 0), 1.0: (-20, 0, 12)})}}
    both({0: (0, 0, 0), 0.35: (-45, 0, 6), 1.0: (-62, 0, 10)}, "leg", b)
    both({0: (0, 0, 0), 0.35: (60, 0, 0), 1.0: (85, 0, 0)}, "shin", b)
    both({0: (0, 0, 0), 0.35: (-20, 0, 12), 1.0: (-78, 0, 26)}, "arm", b)
    both({0: (-12, 0, 0), 1.0: (-30, 0, 0)}, "forearm", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    if big:
        b = {"torso": {"position": pos({0: (0, 0, 0), 0.45: (0, 0, 0), 0.6: (0, 4, 0), 0.85: (0, 3.5, 0), 1.3: (0, 0, 0)}),
                       "rotation": rot({0: (0, 0, 0), 0.45: (-16, 0, 0), 0.6: (26, 0, 0), 0.85: (22, 0, 0), 1.3: (0, 0, 0)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.45: (-18, 0, 0), 0.6: (14, 0, 0), 0.85: (10, 0, 0), 1.3: (0, 0, 0)})}}
        both({0: (0, 0, 0), 0.45: (-176, 0, 18), 0.6: (-18, 0, 8), 0.85: (-22, 0, 8), 1.3: (0, 0, 0)}, "arm", b)
        both({0: (-12, 0, 0), 0.45: (-45, 0, 0), 0.6: (0, 0, 0), 1.3: (-12, 0, 0)}, "forearm", b)
        both({0: (0, 0, 0), 0.45: (-6, 0, 2), 0.6: (-28, 0, 12), 0.85: (-24, 0, 10), 1.3: (0, 0, 0)}, "leg", b)
        both({0: (0, 0, 0), 0.45: (6, 0, 0), 0.6: (40, 0, 0), 0.85: (34, 0, 0), 1.3: (0, 0, 0)}, "shin", b)
        a["slam"] = anim(1.3, b)
        b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.12: (32, 0, 0), 0.6: (28, 0, 0), 0.8: (0, 0, 0)}),
                       "position": pos({0: (0, 0, 0), 0.12: (0, 1.5, 0), 0.6: (0, 1.5, 0), 0.8: (0, 0, 0)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.12: (-28, 0, 0), 0.6: (-24, 0, 0), 0.8: (0, 0, 0)})},
             "leg_r": {"rotation": rot({0: (0, 0, 0), 0.2: (-40, 0, 0), 0.4: (32, 0, 0), 0.6: (-34, 0, 0), 0.8: (0, 0, 0)})},
             "leg_l": {"rotation": rot({0: (0, 0, 0), 0.2: (32, 0, 0), 0.4: (-40, 0, 0), 0.6: (32, 0, 0), 0.8: (0, 0, 0)})},
             "shin_r": {"rotation": rot({0: (0, 0, 0), 0.1: (40, 0, 0), 0.3: (5, 0, 0), 0.5: (40, 0, 0), 0.8: (0, 0, 0)})},
             "shin_l": {"rotation": rot({0: (0, 0, 0), 0.2: (5, 0, 0), 0.3: (40, 0, 0), 0.6: (5, 0, 0), 0.8: (0, 0, 0)})}}
        both({0: (0, 0, 0), 0.12: (60, 0, 14), 0.6: (52, 0, 12), 0.8: (0, 0, 0)}, "arm", b)
        both({0: (-12, 0, 0), 0.12: (-35, 0, 0), 0.6: (-30, 0, 0), 0.8: (-12, 0, 0)}, "forearm", b)
        a["dash"] = anim(0.8, b)
    return a


# --- Страж Порога (п. 4.86): живые врата. Кадры событий: удар по земле — 0.6 с (BossAnims.lead), цепь — 0.25 с
#     (тик 8 − 3), луч — 3 с вращения (поворачивает сам Страж, сервер), рёв — смена фазы. Плиты доспеха, наплечники,
#     наколенники парят и покачиваются; ядро бьётся; завеса портала мерцает; обломки и камни кружат. Поднятые руки —
#     наружу z < 0 у правой (иначе перекрещиваются над головой). ---

def both_pos(frames_r, name, bones, easing="easeInOutSine"):
    """Смещение правой кости и зеркальной левой: зеркалится только x (у поворотов — y и z, см. mirror)."""
    bones.setdefault(f"{name}_r", {})["position"] = pos(frames_r, easing)
    bones.setdefault(f"{name}_l", {})["position"] = pos({t: (-x, y, z) for t, (x, y, z) in frames_r.items()}, easing)


def guardian_anims():
    a = {}
    L = 6.0
    beat = {}
    for k in range(6):
        t0 = k * 1.0
        beat.update({t0: (1, 1, 1), t0 + 0.12: (1.2, 1.2, 1.2), t0 + 0.3: (1, 1, 1), t0 + 0.42: (1.1, 1.1, 1.1), t0 + 0.6: (1, 1, 1)})
    beat[L] = (1, 1, 1)
    amb = {"crown": {"rotation": lin({0: (0, 0, 0), L: (0, 216, 0)}), "position": pos(osc(L, (0, 0.6, 0), cycles=2), "linear")},
           "orbit": {"rotation": lin({0: (0, 0, 0), L: (0, -180, 0)}), "position": pos(osc(L, (0, 1.0, 0)), "linear")},
           "shards": {"rotation": lin({0: (0, 0, 0), L: (0, 240, 0)}), "position": pos(osc(L, (0, 1.4, 0), cycles=2), "linear")},
           "core": {"scale": scl(beat, "linear")},
           # п. 4.150: три осколка ходят вокруг сердца, то ныряя в пролом, то выходя вперёд
           "rose": {"rotation": lin({0: (0, 0, 0), L: (0, 360, 0)}), "position": pos(osc(L, (0, 0.5, 0), cycles=3), "linear")},
           "portal": {"scale": scl(osc(L, (0.04, 0.03, 0), base=(1, 1, 1), cycles=3), "linear")},
           "armor": {"position": pos(osc(L, (0, 0.35, -0.3), cycles=2), "linear")},
           # п. 4.94: валун виден только в броске
           "boulder": {"scale": scl({0: (0, 0, 0), L: (0, 0, 0)}, "linear")}}
    both_pos(osc(L, (0, 0.4, 0), phase=0.2, cycles=2), "pauldron", amb, "linear")
    both_pos(osc(L, (0, 0, -0.25), phase=0.4, cycles=2), "kneeplate", amb, "linear")
    both(osc(L, (10, 0, 6), phase=0.1, cycles=2), "chain", amb, fn=lin)
    a["ambient"] = anim(L, amb, True)

    b = {"torso": {"rotation": rot({0: (0, 0, 0), 1.5: (2.5, 0, 0), 3: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 1.5: (0, 0.5, 0), 3: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.75: (-2, 8, 0), 2.25: (-2, -8, 0), 3: (0, 0, 0)})},
         "arch": {"rotation": rot({0: (0, 0, 0), 1.5: (-1.5, 0, 0), 3: (0, 0, 0)})}}
    both({0: (0, 0, 5), 1.5: (-5, 0, 8), 3: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 1.5: (-19, 0, 0), 3: (-14, 0, 0)}, "forearm", b)
    a["idle"] = anim(3.0, b, True)

    k = 1.0
    b = {"leg_r": {"rotation": rot({0: (28, 0, 0), 0.6: (-28, 0, 0), 1.2: (28, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-28, 0, 0), 0.6: (28, 0, 0), 1.2: (-28, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.3: (30, 0, 0), 0.6: (4, 0, 0), 0.9: (4, 0, 0), 1.2: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (4, 0, 0), 0.3: (4, 0, 0), 0.6: (0, 0, 0), 0.9: (30, 0, 0), 1.2: (4, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-22, 0, 6), 0.6: (22, 0, 6), 1.2: (-22, 0, 6)})},
         "arm_l": {"rotation": rot({0: (22, 0, -6), 0.6: (-22, 0, -6), 1.2: (22, 0, -6)})},
         "forearm_r": {"rotation": rot({0: (-28, 0, 0), 0.6: (-12, 0, 0), 1.2: (-28, 0, 0)})},
         "forearm_l": {"rotation": rot({0: (-12, 0, 0), 0.6: (-28, 0, 0), 1.2: (-12, 0, 0)})},
         "torso": {"rotation": rot({0: (5, 6, 2.5), 0.6: (5, -6, -2.5), 1.2: (5, 6, 2.5)}),
                   "position": pos({0: (0, 0, 0), 0.3: (0, 0.9, 0), 0.6: (0, 0, 0), 0.9: (0, 0.9, 0), 1.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (-4, -6, 0), 0.6: (-4, 6, 0), 1.2: (-4, -6, 0)})},
         "arch": {"rotation": rot({0: (0, 0, -2), 0.6: (0, 0, 2), 1.2: (0, 0, -2)})}}
    a["walk"] = anim(1.2, b, True)

    # удар рукой: обе вверх (наружу) и вниз
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.2: (-12, 0, 0), 0.34: (18, 0, 0), 0.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (-10, 0, 0), 0.34: (8, 0, 0), 0.6: (0, 0, 0)})}}
    both({0: (0, 0, 5), 0.2: (-160, 0, -12), 0.34: (-35, 0, 4), 0.6: (0, 0, 5)}, "arm", b, fn=lambda f: rot(f, "easeInOutQuad"))
    both({0: (-14, 0, 0), 0.2: (-40, 0, 0), 0.34: (0, 0, 0), 0.6: (-14, 0, 0)}, "forearm", b)
    a["attack"] = anim(0.6, b)

    # удар по земле: вскинуть руки высоко — удар кулаками в пол на 0.6 с, присед
    b = {"torso": {"position": pos({0: (0, 0, 0), 0.45: (0, 0, 0), 0.6: (0, 4, 0), 0.85: (0, 3.5, 0), 1.3: (0, 0, 0)}),
                   "rotation": rot({0: (0, 0, 0), 0.45: (-16, 0, 0), 0.6: (26, 0, 0), 0.85: (22, 0, 0), 1.3: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.45: (-18, 0, 0), 0.6: (14, 0, 0), 0.85: (10, 0, 0), 1.3: (0, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.45: (1.3, 1.3, 1.3), 0.6: (1.6, 1.6, 1.6), 0.9: (1, 1, 1)})}}
    both({0: (0, 0, 5), 0.45: (-172, 0, -16), 0.6: (-18, 0, 8), 0.85: (-22, 0, 8), 1.3: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.45: (-45, 0, 0), 0.6: (0, 0, 0), 1.3: (-14, 0, 0)}, "forearm", b)
    both({0: (0, 0, 0), 0.45: (-6, 0, 2), 0.6: (-28, 0, 12), 0.85: (-24, 0, 10), 1.3: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.45: (6, 0, 0), 0.6: (40, 0, 0), 0.85: (34, 0, 0), 1.3: (0, 0, 0)}, "shin", b)
    a["slam"] = anim(1.3, b)

    # цепь: правая рука выброшена вперёд (0.25 с) — и рывок на себя
    b = {"arm_r": {"rotation": rot({0: (0, 0, 5), 0.12: (-60, 30, 30), 0.25: (-95, -10, 8), 0.5: (-40, 25, 22), 0.8: (0, 0, 5)})},
         "forearm_r": {"rotation": rot({0: (-14, 0, 0), 0.12: (-60, 0, 0), 0.25: (-5, 0, 0), 0.5: (-70, 0, 0), 0.8: (-14, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.12: (0, 22, 0), 0.25: (8, -14, 0), 0.5: (-6, 16, 0), 0.8: (0, 0, 0)})},
         "chain_r": {"scale": scl({0: (1, 1, 1), 0.2: (1, 4, 1), 0.3: (1, 6, 1), 0.5: (1, 2, 1), 0.7: (1, 1, 1)})}}
    a["chain"] = anim(0.8, b)

    # луч: руки вперёд-вниз и врозь (ладони к полу), торс чуть назад, ядро раскалено; поворачивает сам Страж
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.2: (-8, 0, 0), 2.9: (-8, 0, 0), 3.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (10, 0, 0), 2.9: (10, 0, 0), 3.2: (0, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.2: (1.5, 1.5, 1.5), 2.9: (1.5, 1.5, 1.5), 3.2: (1, 1, 1)})},
         "portal": {"scale": scl({0: (1, 1, 1), 0.2: (1.1, 1.08, 1), 2.9: (1.1, 1.08, 1), 3.2: (1, 1, 1)})}}
    both({0: (0, 0, 5), 0.2: (-50, 0, 30), 2.9: (-52, 0, 32), 3.2: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.2: (-18, 0, 0), 2.9: (-18, 0, 0), 3.2: (-14, 0, 0)}, "forearm", b)
    a["sweep"] = anim(3.2, b)

    # рёв (смена фазы): руки в стороны, голова назад, плиты рвутся наружу, ядро вспыхивает
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-16, 0, 0), 1.0: (-14, 0, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-28, 0, 0), 1.0: (-24, 0, 0), 1.4: (0, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.3: (1.8, 1.8, 1.8), 1.0: (1.4, 1.4, 1.4), 1.4: (1, 1, 1)})},
         "armor": {"position": pos({0: (0, 0, 0), 0.3: (0, -0.5, -2.5), 1.0: (0, -0.3, -1.6), 1.4: (0, 0, 0)})}}
    both({0: (0, 0, 5), 0.3: (-22, 0, 36), 1.0: (-20, 0, 34), 1.4: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.3: (-72, 0, 0), 1.0: (-68, 0, 0), 1.4: (-14, 0, 0)}, "forearm", b)
    both_pos({0: (0, 0, 0), 0.3: (0, 1.5, 0), 1.0: (0, 1.0, 0), 1.4: (0, 0, 0)}, "pauldron", b)
    a["roar"] = anim(1.4, b)

    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.12: (32, 0, 0), 0.6: (28, 0, 0), 0.8: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), 0.12: (0, 1.5, 0), 0.6: (0, 1.5, 0), 0.8: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.12: (-28, 0, 0), 0.6: (-24, 0, 0), 0.8: (0, 0, 0)})},
         "leg_r": {"rotation": rot({0: (0, 0, 0), 0.2: (-40, 0, 0), 0.4: (32, 0, 0), 0.6: (-34, 0, 0), 0.8: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (0, 0, 0), 0.2: (32, 0, 0), 0.4: (-40, 0, 0), 0.6: (32, 0, 0), 0.8: (0, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.1: (40, 0, 0), 0.3: (5, 0, 0), 0.5: (40, 0, 0), 0.8: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (0, 0, 0), 0.2: (5, 0, 0), 0.3: (40, 0, 0), 0.6: (5, 0, 0), 0.8: (0, 0, 0)})}}
    both({0: (0, 0, 5), 0.12: (60, 0, 14), 0.6: (52, 0, 12), 0.8: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.12: (-35, 0, 0), 0.6: (-30, 0, 0), 0.8: (-14, 0, 0)}, "forearm", b)
    a["dash"] = anim(0.8, b)

    b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.6: (14, -28, 0), 1.3: (14, 28, 0), 1.9: (0, 0, 0), 2.4: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.5: (-4, 0, 0), 1.7: (-4, 0, 0), 2.4: (0, 0, 0)})}}
    both({0: (0, 0, 5), 0.5: (-70, 0, 35), 1.7: (-72, 0, 35), 2.4: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.5: (-100, 0, 0), 1.0: (-115, 0, 0), 1.7: (-100, 0, 0), 2.4: (-14, 0, 0)}, "forearm", b)
    a["flex"] = anim(2.4, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 4), 0.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-14, 0, 0), 0.4: (0, 0, 0)})}}
    both({0: (0, 0, 5), 0.1: (15, 0, 12), 0.4: (0, 0, 5)}, "arm", b)
    a["hurt"] = anim(0.4, b)
    # смерть: на колени, торс вперёд, арка за спиной кренится, ядро гаснет
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.35: (16, 0, 4), 1.0: (70, 0, 8)}, "easeInQuad"),
                   "position": pos({0: (0, 0, 0), 0.35: (0, 3, 0), 1.0: (0, 7, -2)}, "easeInQuad")},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (18, 0, 0), 1.0: (-20, 0, 12)})},
         "arch": {"rotation": rot({0: (0, 0, 0), 0.5: (-6, 0, 6), 1.0: (-14, 0, 10)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.35: (1.4, 1.4, 1.4), 1.0: (0.2, 0.2, 0.2)})}}
    both({0: (0, 0, 0), 0.35: (-45, 0, 6), 1.0: (-62, 0, 10)}, "leg", b)
    both({0: (0, 0, 0), 0.35: (60, 0, 0), 1.0: (85, 0, 0)}, "shin", b)
    both({0: (0, 0, 5), 0.35: (-20, 0, 12), 1.0: (-78, 0, 26)}, "arm", b)
    both({0: (-14, 0, 0), 1.0: (-30, 0, 0)}, "forearm", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")

    # ---------- п. 4.94: разлом, бросок валуна, уход во Врата и выход, прыжок, залп плит ----------
    # разлом: правое колено вверх, руки вскинуты — топот и удар кулаками в пол на 0.5 с
    b = {"leg_r": {"rotation": rot({0: (0, 0, 0), 0.3: (-55, 0, 4), 0.5: (-12, 0, 6), 0.8: (-10, 0, 6), 1.2: (0, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.3: (65, 0, 0), 0.5: (8, 0, 0), 0.8: (6, 0, 0), 1.2: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (0, 0, 0), 0.3: (6, 0, -3), 0.5: (-14, 0, -8), 0.8: (-12, 0, -8), 1.2: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (0, 0, 0), 0.5: (22, 0, 0), 0.8: (18, 0, 0), 1.2: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, 8, 0), 0.5: (20, 0, 0), 0.8: (16, 0, 0), 1.2: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), 0.3: (0, -1.5, 0), 0.5: (0, 2.5, 0), 0.8: (0, 2.0, 0), 1.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-12, 0, 0), 0.5: (16, 0, 0), 0.8: (12, 0, 0), 1.2: (0, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.3: (1.3, 1.3, 1.3), 0.5: (1.7, 1.7, 1.7), 0.8: (1.1, 1.1, 1.1), 1.2: (1, 1, 1)})}}
    both({0: (0, 0, 5), 0.3: (-155, 0, -12), 0.5: (-42, 0, 6), 0.8: (-38, 0, 6), 1.2: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.3: (-40, 0, 0), 0.5: (-6, 0, 0), 1.2: (-14, 0, 0)}, "forearm", b)
    a["fissure"] = anim(1.2, b)

    # бросок: присед, руки к полу — вырвал глыбу (0.3) — поднял над головой (0.75) — замах назад — бросок вперёд (1.05);
    # валун — кость торса, ключи места взяты из поз рук (tools/pose_check.py): он между кулаками
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (30, 0, 0), 0.55: (6, 0, 0), 0.75: (-6, 0, 0), 0.95: (-14, 0, 0),
                                    1.05: (22, 0, 0), 1.3: (10, 0, 0), 1.6: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), 0.3: (0, 5, 0), 0.55: (0, 2, 0), 0.75: (0, 0, 0), 1.05: (0, 1.5, 0), 1.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, 0, 0), 0.75: (-22, 0, 0), 0.95: (-18, 0, 0), 1.05: (6, 0, 0), 1.6: (0, 0, 0)})},
         "boulder": {"scale": scl({0: (0, 0, 0), 0.27: (0, 0, 0), 0.34: (1, 1, 1), 1.0: (1, 1, 1), 1.04: (0, 0, 0)}, "linear"),
                     "position": pos({0: (0, 30, -13.5), 0.3: (0, 30, -13.5), 0.55: (0, 8.6, -13.8), 0.75: (0, 0, 0), 0.95: (0, 3.3, 8.2),
                                      1.05: (0, 8, -12)}),
                     "rotation": rot({0: (0, 0, 0), 0.55: (14, 10, 0), 0.95: (-8, -6, 0), 1.05: (30, 0, 0)})}}
    both({0: (0, 0, 0), 0.3: (-30, 0, 8), 0.55: (-14, 0, 6), 0.75: (-4, 0, 4), 1.05: (-24, 0, 6), 1.3: (-10, 0, 4), 1.6: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.3: (48, 0, 0), 0.55: (20, 0, 0), 0.75: (4, 0, 0), 1.05: (24, 0, 0), 1.6: (0, 0, 0)}, "shin", b)
    both({0: (0, 0, 5), 0.3: (-40, 0, -8), 0.55: (-110, 0, 6), 0.75: (-168, 0, 2), 0.95: (-188, 0, 4), 1.05: (-75, 0, 4),
          1.3: (-40, 0, 5), 1.6: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.3: (-25, 0, 0), 0.55: (-30, 0, 0), 0.75: (-20, 0, 0), 0.95: (-35, 0, 0), 1.05: (-10, 0, 0), 1.6: (-14, 0, 0)},
         "forearm", b)
    a["throw"] = anim(1.6, b)

    # уход во Врата: руки вскинуты вверх врозь (не в стороны — не «Т»), арка и ядро вспыхивают — руки к телу, Страж
    # закручивается и сплющивается в портал под ногами (1.15); держит, пока сервер не перенесёт его
    b = {"root": {"scale": scl({0: (1, 1, 1), 0.7: (1, 1, 1), 0.95: (0.8, 0.5, 0.8), 1.15: (0.05, 0.02, 0.05), 1.6: (0.05, 0.02, 0.05)}),
                  "rotation": rot({0: (0, 0, 0), 0.7: (0, 0, 0), 1.15: (0, 140, 0), 1.6: (0, 140, 0)}, "easeInQuad")},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.35: (-12, 0, 0), 0.8: (10, 0, 0), 1.6: (10, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (-20, 0, 0), 0.8: (8, 0, 0), 1.6: (8, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.35: (1.8, 1.8, 1.8), 0.8: (1.4, 1.4, 1.4), 1.6: (1.4, 1.4, 1.4)})},
         "portal": {"scale": scl({0: (1, 1, 1), 0.35: (1.35, 1.25, 1), 0.8: (1.2, 1.15, 1), 1.15: (0.4, 0.4, 1), 1.6: (0.4, 0.4, 1)})}}
    both({0: (0, 0, 5), 0.35: (-150, 0, 28), 0.8: (-12, 0, -4), 1.6: (-12, 0, -4)}, "arm", b)
    both({0: (-14, 0, 0), 0.35: (-20, 0, 0), 0.8: (-60, 0, 0), 1.6: (-60, 0, 0)}, "forearm", b)
    a["gate"] = anim(1.6, b)

    # выход из Врат: вырастает из портала, раскручиваясь (0.3), руки высоко — удар кулаками в пол на 0.55
    b = {"root": {"scale": scl({0: (0.05, 0.02, 0.05), 0.22: (0.85, 1.15, 0.85), 0.32: (1, 1, 1), 1.0: (1, 1, 1)}),
                  "rotation": rot({0: (0, -140, 0), 0.3: (0, 0, 0), 1.0: (0, 0, 0)}, "easeOutQuad")},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.35: (-16, 0, 0), 0.55: (26, 0, 0), 0.75: (22, 0, 0), 1.0: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), 0.35: (0, 0, 0), 0.55: (0, 4, 0), 0.75: (0, 3.5, 0), 1.0: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (-18, 0, 0), 0.55: (14, 0, 0), 1.0: (0, 0, 0)})},
         "core": {"scale": scl({0: (1.4, 1.4, 1.4), 0.35: (1.4, 1.4, 1.4), 0.55: (1.8, 1.8, 1.8), 1.0: (1, 1, 1)})}}
    both({0: (-150, 0, 28), 0.35: (-172, 0, -16), 0.55: (-18, 0, 8), 0.75: (-22, 0, 8), 1.0: (0, 0, 5)}, "arm", b)
    both({0: (-20, 0, 0), 0.35: (-45, 0, 0), 0.55: (0, 0, 0), 1.0: (-14, 0, 0)}, "forearm", b)
    both({0: (0, 0, 0), 0.35: (-6, 0, 2), 0.55: (-28, 0, 12), 0.75: (-24, 0, 10), 1.0: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.35: (6, 0, 0), 0.55: (40, 0, 0), 0.75: (34, 0, 0), 1.0: (0, 0, 0)}, "shin", b)
    a["emerge"] = anim(1.0, b)

    # прыжок: глубокий присед, руки назад (0.6) — толчок, руки вверх — в воздухе колени поджаты (0.8–1.3) — руки
    # обрушиваются вниз — приземление в присед (1.6)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.6: (26, 0, 0), 0.7: (-10, 0, 0), 1.3: (-6, 0, 0), 1.45: (18, 0, 0),
                                    1.6: (28, 0, 0), 1.9: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), 0.6: (0, 6, 0), 0.7: (0, -2, 0), 1.3: (0, -1, 0), 1.6: (0, 5, 0), 1.9: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.6: (-16, 0, 0), 1.3: (12, 0, 0), 1.6: (14, 0, 0), 1.9: (0, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.6: (1.5, 1.5, 1.5), 1.3: (1.3, 1.3, 1.3), 1.6: (1.9, 1.9, 1.9), 1.9: (1, 1, 1)})}}
    both({0: (0, 0, 0), 0.6: (-40, 0, 10), 0.7: (8, 0, 4), 0.85: (-50, 0, 8), 1.3: (-50, 0, 8), 1.45: (-15, 0, 6),
          1.6: (-30, 0, 12), 1.9: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.6: (65, 0, 0), 0.7: (0, 0, 0), 0.85: (80, 0, 0), 1.3: (80, 0, 0), 1.45: (20, 0, 0), 1.6: (45, 0, 0),
          1.9: (0, 0, 0)}, "shin", b)
    both({0: (0, 0, 5), 0.6: (40, 0, 10), 0.7: (-170, 0, -10), 1.3: (-175, 0, -14), 1.45: (-40, 0, 8), 1.6: (-20, 0, 10),
          1.9: (0, 0, 5)}, "arm", b)
    both({0: (-14, 0, 0), 0.6: (-10, 0, 0), 0.7: (-20, 0, 0), 1.3: (-25, 0, 0), 1.45: (0, 0, 0), 1.9: (-14, 0, 0)}, "forearm", b)
    a["leap"] = anim(1.9, b)

    # залп: правая рука вскинута (0.3) — выброшена вперёд, на цель (0.4) и ведёт плиты слева направо; левая — у груди;
    # ядро вспыхивает на каждую плиту, обломки доспеха кружат быстрее
    b = {"arm_r": {"rotation": rot({0: (0, 0, 5), 0.3: (-160, 0, -18), 0.4: (-95, 18, 0), 1.0: (-95, -18, 0), 1.4: (0, 0, 5)})},
         "forearm_r": {"rotation": rot({0: (-14, 0, 0), 0.3: (-35, 0, 0), 0.4: (-4, 0, 0), 1.0: (-6, 0, 0), 1.4: (-14, 0, 0)})},
         "arm_l": {"rotation": rot({0: (0, 0, -5), 0.3: (-50, 0, 18), 1.0: (-50, 0, 18), 1.4: (0, 0, -5)})},
         "forearm_l": {"rotation": rot({0: (-14, 0, 0), 0.3: (-80, 0, 0), 1.0: (-80, 0, 0), 1.4: (-14, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-8, 12, 0), 0.4: (6, -6, 0), 1.0: (6, 8, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, -8, 0), 0.4: (6, 8, 0), 1.0: (6, -8, 0), 1.4: (0, 0, 0)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.4: (1.7, 1.7, 1.7), 0.5: (1.2, 1.2, 1.2), 0.6: (1.7, 1.7, 1.7), 0.7: (1.2, 1.2, 1.2),
                                0.8: (1.7, 1.7, 1.7), 0.9: (1.2, 1.2, 1.2), 1.0: (1.6, 1.6, 1.6), 1.4: (1, 1, 1)}, "linear")},
         "shards": {"rotation": rot({0: (0, 0, 0), 0.4: (0, 90, 0), 1.4: (0, 360, 0)}, "linear")}}
    a["volley"] = anim(1.4, b)
    return a


SENTINEL_REST = {"arm_r": (6, 0, 3), "forearm_r": (-80, 0, -3), "spear": (-22, 0, 0), "arm_l": (-24, 0, -4), "forearm_l": (-40, 0, 0)}


def sentinel_anims():
    """Привратник: щит слева перед собой, копьё справа; выпад копьём, щит вверх; кристалл на спине мерцает."""
    a = {"ambient": anim(4.0, {"crown": {"position": pos(osc(4.0, (0, 0.4, 0), cycles=2), "linear")}}, True)}
    # п. 4.90: копьё — своя кость с осью в кулаке, в привязке древко вдоль z сквозь кулак. Сумма поворотов по x
    # (торс 10 + плечо + предплечье + копьё) задаёт его наклон: −90 — стоймя остриём вверх, 0 — остриём вперёд.
    # В покое локоть согнут, копьё стоит у бока пяткой к земле (−86 — чуть вперёд)
    rest = SENTINEL_REST
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 1.5: (3, 0, 0), 3: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.75: (-2, 10, 0), 2.25: (-2, -10, 0), 3: (0, 0, 0)})}}
    for n, v in rest.items():
        b[n] = {"rotation": rot({0: v, 1.5: (v[0] - 4, v[1], v[2]), 3: v})}
    a["idle"] = anim(3.0, b, True)
    b = {"leg_r": {"rotation": rot({0: (26, 0, 0), 0.55: (-26, 0, 0), 1.1: (26, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-26, 0, 0), 0.55: (26, 0, 0), 1.1: (-26, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.28: (30, 0, 0), 0.55: (4, 0, 0), 1.1: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (4, 0, 0), 0.55: (0, 0, 0), 0.83: (30, 0, 0), 1.1: (4, 0, 0)})},
         "torso": {"rotation": rot({0: (4, 5, 2), 0.55: (4, -5, -2), 1.1: (4, 5, 2)})}}
    for n, v in rest.items():
        b[n] = {"rotation": rot({0: v, 1.1: v})}
    a["walk"] = anim(1.1, b, True)

    def act(frames, length):
        out = {}
        for n, f in frames.items():
            if n in rest:
                f = {0: rest[n]} | f | {length: rest[n]}
            out[n] = {"rotation": rot(f)}
        return out
    # выпад: замах — копьё отведено назад горизонтально (сумма −6), удар — остриём вперёд (сумма 3)
    a["attack"] = anim(0.6, act({"arm_r": {0.15: (20, 0, 10), 0.3: (-75, 0, 4)}, "forearm_r": {0.15: (-95, 0, 0), 0.3: (-12, 0, 0)},
                                 "spear": {0.15: (65, 0, 0), 0.3: (70, 0, 0)},
                                 "torso": {0: (0, 0, 0), 0.15: (-6, 14, 0), 0.3: (10, -10, 0), 0.6: (0, 0, 0)}}, 0.6))
    a["guard"] = anim(1.0, act({"arm_l": {0.15: (-70, 0, -14), 0.8: (-70, 0, -14)}, "forearm_l": {0.15: (-25, 0, 0), 0.8: (-25, 0, 0)},
                                "neck": {0: (0, 0, 0), 0.15: (8, 0, 0), 1.0: (0, 0, 0)}}, 1.0))
    a["flex"] = anim(2.0, act({"arm_r": {0.5: (-120, 0, -10), 1.4: (-120, 0, -10)}, "forearm_r": {0.5: (-10, 0, 0), 1.4: (-10, 0, 0)},
                               "spear": {0.5: (30, 0, 0), 1.4: (30, 0, 0)},
                               "neck": {0: (0, 0, 0), 0.5: (-14, 0, 0), 1.4: (-14, 0, 0), 2.0: (0, 0, 0)}}, 2.0))
    a["hurt"] = anim(0.4, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 4), 0.4: (0, 0, 0)})}})
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.35: (16, 0, 4), 1.0: (75, 0, 8)}, "easeInQuad"),
                   "position": pos({0: (0, 0, 0), 0.35: (0, 2, 0), 1.0: (0, 5, -2)}, "easeInQuad")}}
    both({0: (0, 0, 0), 1.0: (-58, 0, 8)}, "leg", b)
    both({0: (0, 0, 0), 1.0: (80, 0, 0)}, "shin", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Порченый зверь ---

def beast_anims():
    a = {"ambient": anim(2.0, {}, True)}
    a["idle"] = anim(3.0, {
        "body": {"rotation": rot({0: (0, 0, 0), 1.5: (-1.5, 0, 0), 3: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 1.5: (0, -0.3, 0), 3: (0, 0, 0)})},
        "neck": {"rotation": lin(osc(3.0, (3, 6, 0), phase=0.1))},
        "jaw": {"rotation": rot({0: (0, 0, 0), 1.2: (0, 0, 0), 1.5: (8, 0, 0), 1.8: (0, 0, 0), 3: (0, 0, 0)})},
        "tail1": {"rotation": lin(osc(3.0, (4, 14, 0)))}, "tail2": {"rotation": lin(osc(3.0, (3, 16, 0), phase=0.12))},
        "tail3": {"rotation": lin(osc(3.0, (3, 20, 0), phase=0.24))}}, True)
    # рысь: диагональные пары (передняя правая + задняя левая), лапа подгибается, когда идёт вперёд
    swing = {0: (28, 0, 0), 0.4: (-28, 0, 0), 0.8: (28, 0, 0)}
    bend_a = {0: (0, 0, 0), 0.2: (38, 0, 0), 0.4: (0, 0, 0), 0.8: (0, 0, 0)}
    bend_b = {0: (0, 0, 0), 0.4: (0, 0, 0), 0.6: (38, 0, 0), 0.8: (0, 0, 0)}
    a["walk"] = anim(0.8, {
        "leg_f_r": {"rotation": rot(swing)}, "leg_h_l": {"rotation": rot(swing)},
        "leg_f_l": {"rotation": rot(flip_x(swing))}, "leg_h_r": {"rotation": rot(flip_x(swing))},
        "shin_f_r": {"rotation": rot(bend_a)}, "shin_h_l": {"rotation": rot(bend_a)},
        "shin_f_l": {"rotation": rot(bend_b)}, "shin_h_r": {"rotation": rot(bend_b)},
        "body": {"position": pos(osc(0.8, (0, 0.7, 0), cycles=2), "linear"), "rotation": lin(osc(0.8, (0, 0, 2)))},
        "neck": {"rotation": lin(osc(0.8, (3, 0, 0), phase=0.25, cycles=2))},
        "tail1": {"rotation": lin(osc(0.8, (6, 18, 0)))}, "tail2": {"rotation": lin(osc(0.8, (4, 20, 0), phase=0.15))},
        "tail3": {"rotation": lin(osc(0.8, (4, 24, 0), phase=0.3))}}, True)
    # бросок: присел, рывок вперёд, пасть распахнута и захлопнута
    a["attack"] = anim(0.6, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.15: (-6, 0, 0), 0.3: (10, 0, 0), 0.6: (0, 0, 0)}),
                 "position": pos({0: (0, 0, 0), 0.15: (0, 0.5, 2), 0.3: (0, 0, -3), 0.6: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.15: (-25, 0, 0), 0.3: (22, 0, 0), 0.6: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.15: (45, 0, 0), 0.28: (0, 0, 0), 0.6: (0, 0, 0)}, "easeInQuad")},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.3: (-45, 0, 0), 0.6: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.3: (-40, 0, 0), 0.6: (0, 0, 0)})}})
    # прыжок (п. 4.101; сервер — CorruptedBeast.POUNCE_LEAP = 6 тиков): присел, задние лапы сжаты — 0.3 с толчок,
    # в полёте вытянут струной, передние лапы вперёд, пасть распахнута; к 0.75 с приземлился
    a["pounce"] = anim(1.0, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.28: (8, 0, 0), 0.4: (-14, 0, 0), 0.7: (6, 0, 0), 1.0: (0, 0, 0)}),
                 "position": pos({0: (0, 0, 0), 0.28: (0, -2.2, 1.5), 0.4: (0, 1.0, -1.0), 0.75: (0, -0.6, 0), 1.0: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.28: (14, 0, 0), 0.4: (-20, 0, 0), 0.7: (10, 0, 0), 1.0: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.3: (10, 0, 0), 0.45: (48, 0, 0), 0.68: (44, 0, 0), 0.76: (0, 0, 0), 1.0: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.28: (30, 0, 0), 0.42: (-70, 0, 0), 0.7: (-30, 0, 0), 1.0: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.28: (30, 0, 0), 0.44: (-66, 0, 0), 0.7: (-26, 0, 0), 1.0: (0, 0, 0)})},
        "shin_f_r": {"rotation": rot({0: (0, 0, 0), 0.28: (40, 0, 0), 0.42: (10, 0, 0), 1.0: (0, 0, 0)})},
        "shin_f_l": {"rotation": rot({0: (0, 0, 0), 0.28: (40, 0, 0), 0.44: (10, 0, 0), 1.0: (0, 0, 0)})},
        "leg_h_r": {"rotation": rot({0: (0, 0, 0), 0.28: (-35, 0, 0), 0.42: (60, 0, 0), 0.7: (20, 0, 0), 1.0: (0, 0, 0)})},
        "leg_h_l": {"rotation": rot({0: (0, 0, 0), 0.28: (-35, 0, 0), 0.44: (56, 0, 0), 0.7: (18, 0, 0), 1.0: (0, 0, 0)})},
        "shin_h_r": {"rotation": rot({0: (0, 0, 0), 0.28: (50, 0, 0), 0.42: (-10, 0, 0), 1.0: (0, 0, 0)})},
        "shin_h_l": {"rotation": rot({0: (0, 0, 0), 0.28: (50, 0, 0), 0.44: (-10, 0, 0), 1.0: (0, 0, 0)})},
        "tail1": {"rotation": rot({0: (0, 0, 0), 0.28: (20, 0, 0), 0.45: (-25, 0, 0), 0.75: (10, 0, 0), 1.0: (0, 0, 0)})},
        "tail2": {"rotation": rot({0: (0, 0, 0), 0.45: (-15, 0, 0), 0.8: (12, 0, 0), 1.0: (0, 0, 0)})}})
    a["howl"] = anim(2.4, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-50, 0, 0), 1.9: (-48, 0, 0), 2.4: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.5: (35, 0, 0), 0.8: (30, 0, 0), 1.1: (38, 0, 0), 1.4: (30, 0, 0), 1.9: (35, 0, 0), 2.4: (0, 0, 0)})},
        "body": {"rotation": rot({0: (0, 0, 0), 0.5: (-8, 0, 0), 1.9: (-8, 0, 0), 2.4: (0, 0, 0)})},
        "tail1": {"rotation": rot({0: (0, 0, 0), 0.5: (30, 0, 0), 1.9: (30, 0, 0), 2.4: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.5: (-12, 0, 0), 1.9: (-12, 0, 0), 2.4: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.5: (-12, 0, 0), 1.9: (-12, 0, 0), 2.4: (0, 0, 0)})}})
    a["sniff"] = anim(2.2, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (35, -15, 0), 0.8: (38, 15, 0), 1.2: (35, -12, 0), 1.6: (30, 10, 0), 2.2: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.5: (6, 0, 0), 0.7: (0, 0, 0), 1.3: (6, 0, 0), 1.5: (0, 0, 0)})},
        "body": {"rotation": rot({0: (0, 0, 0), 0.4: (6, 0, 0), 1.6: (6, 0, 0), 2.2: (0, 0, 0)})},
        "tail1": {"rotation": lin(osc(2.2, (0, 25, 0), cycles=4))}})
    a["hurt"] = anim(0.35, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.1: (-8, 0, 6), 0.35: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.1: (0, 0, 1.5), 0.35: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-18, 0, 0), 0.35: (0, 0, 0)})},
        "tail1": {"rotation": rot({0: (0, 0, 0), 0.1: (25, 0, 0), 0.35: (0, 0, 0)})}})
    # смерть: заваливается на бок, лапы обмякли, пасть приоткрыта
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.35: (0, 0, 25), 1.0: (0, 0, 86)}, "easeInQuad"),
                  "position": pos({0: (0, 0, 0), 1.0: (0, -4, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 1.0: (20, 0, 0)})}, "jaw": {"rotation": rot({0: (0, 0, 0), 1.0: (28, 0, 0)})},
         "tail1": {"rotation": rot({0: (0, 0, 0), 1.0: (-30, 0, 0)})}}
    for leg in ("leg_f_r", "leg_f_l", "leg_h_r", "leg_h_l"):
        b[leg] = {"rotation": rot({0: (0, 0, 0), 1.0: (15, 0, 0)})}
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Шепчущий ---

def whisperer_anims():
    amb = {"shards": {"rotation": lin({0: (0, 0, 0), 3: (0, 144, 0)}), "position": pos(osc(3.0, (0, 0.5, 0)), "linear")}}
    for i in range(6):
        amb[f"tat_{i}"] = {"rotation": lin(osc(3.0, (14, 0, 0) if i < 4 else (0, 0, 14), phase=i * 0.17, cycles=2))}
    a = {"ambient": anim(3.0, amb, True)}
    b = {"root": {"position": pos(osc(4.0, (0, 0.6, 0), base=(0, -0.6, 0)), "linear")},
         "torso": {"rotation": lin(osc(4.0, (3, 0, 1.5), phase=0.25))},
         "neck": {"rotation": lin(osc(4.0, (4, 5, 0), phase=0.6))}}
    both(osc(4.0, (6, 0, 2), base=(-12, 0, 6)), "arm", b, fn=lin)
    both({0: (15, 0, 0), 2: (25, 0, 0), 4: (15, 0, 0)}, "hand", b)
    a["idle"] = anim(4.0, b, True)
    b = {"root": {"position": pos(osc(1.2, (0, 0.5, 0), base=(0, -0.8, 0)), "linear")},
         "torso": {"rotation": rot({0: (15, 0, 0), 0.6: (17, 0, 0), 1.2: (15, 0, 0)})}}
    both({0: (20, 0, 8), 0.6: (26, 0, 10), 1.2: (20, 0, 8)}, "arm", b)
    a["walk"] = anim(1.2, b, True)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.25: (-12, 0, 0), 0.42: (20, 0, 0), 0.7: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.25: (-12, 0, 0), 0.42: (10, 0, 0), 0.7: (0, 0, 0)})},
         "root": {"position": pos({0: (0, 0, 0), 0.42: (0, 0, -2), 0.7: (0, 0, 0)})}}
    both({0: (-12, 0, 6), 0.25: (-155, 0, 25), 0.42: (-25, 0, 5), 0.7: (-12, 0, 6)}, "arm", b, fn=lambda f: rot(f, "easeInOutBack"))
    both({0: (15, 0, 0), 0.25: (-30, 0, 0), 0.42: (40, 0, 0), 0.7: (15, 0, 0)}, "hand", b)
    a["attack"] = anim(0.7, b)
    a["whisper"] = anim(2.6, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (8, 0, 14), 1.3: (8, 0, -14), 2.0: (8, 0, 10), 2.6: (0, 0, 0)})},
        "arm_r": {"rotation": rot({0: (-12, 0, 6), 0.6: (-135, 0, 25), 2.0: (-130, 0, 28), 2.6: (-12, 0, 6)})},
        "hand_r": {"rotation": rot({0: (15, 0, 0), 0.6: (-50, 0, 0), 2.0: (-50, 0, 0), 2.6: (15, 0, 0)})},
        "torso": {"rotation": rot({0: (0, 0, 0), 0.6: (-6, 0, 0), 2.0: (-6, 0, 0), 2.6: (0, 0, 0)})}})
    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-14, 0, 0), 0.35: (0, 0, 0)})},
                            "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-12, 0, 0), 0.35: (0, 0, 0)})},
                            "root": {"position": pos({0: (0, 0, 0), 0.1: (0, 0, 1.5), 0.35: (0, 0, 0)})}})
    b = {"root": {"position": pos({0: (0, 0, 0), 1.0: (0, -10, 0)}, "easeInQuad"),
                  "scale": scl({0: (1, 1, 1), 0.4: (1.1, 1.1, 1.1), 1.0: (0.05, 1.6, 0.05)}, "easeInCubic")},
         "neck": {"rotation": rot({0: (0, 0, 0), 1.0: (-30, 0, 0)})}}
    both({0: (-12, 0, 6), 1.0: (-170, 0, 40)}, "arm", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Опухоль ---

def tumor_anims():
    amb = {"pustules": {"scale": scl({0: (1, 1, 1), 0.5: (1.25, 1.25, 1.25), 1.0: (1, 1, 1), 1.5: (1.2, 1.2, 1.2), 2.0: (1, 1, 1)})}}
    for i in range(4):
        amb[f"tent_{i}"] = {"rotation": lin(osc(4.0, (8, 12, 0), base=(-8, 0, 0), phase=i * 0.25, cycles=2))}
        amb[f"tent_{i}b"] = {"rotation": lin(osc(4.0, (14, 10, 0), phase=i * 0.25 + 0.12, cycles=2))}
        amb[f"tent_{i}c"] = {"rotation": lin(osc(4.0, (18, 12, 0), phase=i * 0.25 + 0.24, cycles=2))}
    amb["maw"] = {"scale": scl({0: (1, 1, 1), 1.0: (1.04, 1.22, 1), 2.0: (1, 1, 1), 3.0: (1.03, 1.16, 1), 4.0: (1, 1, 1)})}
    amb["sac"] = {"scale": scl({0: (1, 1, 1), 0.7: (1.08, 1.06, 1.1), 1.4: (1, 1, 1), 2.6: (1.06, 1.05, 1.08), 3.3: (1, 1, 1), 4.0: (1, 1, 1)})}
    a = {"ambient": anim(4.0, amb, True)}
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.6: (1.04, 0.97, 1.04), 1.2: (1, 1, 1), 1.8: (0.98, 1.03, 0.98), 2.4: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": lin(osc(2.4, (12, 0, 14), phase=i * 0.33))}
    a["idle"] = anim(2.4, b, True)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.3: (1.14, 0.88, 1.14), 0.55: (0.92, 1.12, 0.92), 1.0: (1, 1, 1)})},
         "pustules": {"scale": scl({0: (1, 1, 1), 0.3: (1.6, 1.6, 1.6), 0.5: (0.8, 0.8, 0.8), 1.0: (1, 1, 1)})},
         "sac": {"scale": scl({0: (1, 1, 1), 0.3: (1.45, 1.35, 1.55), 0.42: (0.55, 0.6, 0.5), 1.0: (1, 1, 1)})},
         "maw": {"scale": scl({0: (1, 1, 1), 0.3: (1.1, 1.7, 1), 0.6: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.3: (-25, 0, 10 - 10 * i), 1.0: (0, 0, 0)})}
    a["spawn"] = anim(1.0, b)
    b = {"mass": {"rotation": lin(osc(1.4, (0, 0, 3), cycles=6)),
                  "scale": scl({0: (1, 1, 1), 0.9: (1.1, 1.08, 1.1), 1.05: (0.94, 0.92, 0.94), 1.4: (1, 1, 1)})},
         "pustules": {"scale": scl({0: (1, 1, 1), 0.9: (1.9, 1.9, 1.9), 1.0: (0.5, 0.5, 0.5), 1.4: (1, 1, 1)})},
         "maw": {"scale": scl({0: (1, 1, 1), 0.9: (1.15, 1.9, 1), 1.4: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.35: (0, 40, 0), 0.7: (0, -40, 0), 1.05: (0, 30, 0), 1.4: (0, 0, 0)})}
    a["quiver"] = anim(1.4, b)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.55: (1.08, 0.9, 1.08), 1.0: (1, 1, 1)})}}
    for i in range(4):
        b[f"tent_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.35: (-55, 0, 0), 0.55: (25, 0, 0), 1.0: (0, 0, 0)}, "easeInOutQuad")}
        b[f"tent_{i}b"] = {"rotation": rot({0: (0, 0, 0), 0.35: (-30, 0, 0), 0.55: (20, 0, 0), 1.0: (0, 0, 0)})}
        b[f"tent_{i}c"] = {"rotation": rot({0: (0, 0, 0), 0.35: (-25, 0, 0), 0.55: (15, 0, 0), 1.0: (0, 0, 0)})}
    b["maw"] = {"scale": scl({0: (1, 1, 1), 0.3: (1.12, 1.8, 1), 0.6: (1, 1.3, 1), 1.0: (1, 1, 1)})}
    a["lash"] = anim(1.0, b)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.1: (1.08, 0.92, 1.08), 0.35: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.1: (-25, 0, 0), 0.35: (0, 0, 0)})}
    a["hurt"] = anim(0.35, b)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.2: (1.05, 1.05, 1.05), 1.0: (1.3, 0.2, 1.3)}, "easeInQuad")},
         "pustules": {"scale": scl({0: (1, 1, 1), 1.0: (0, 0, 0)})},
         "sac": {"scale": scl({0: (1, 1, 1), 0.3: (1.5, 1.5, 1.5), 0.4: (0.1, 0.1, 0.1), 1.0: (0, 0, 0)})},
         "maw": {"scale": scl({0: (1, 1, 1), 0.2: (1.2, 2.0, 1), 1.0: (1, 0.4, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 1.0: (80, 0, 0)})}
    for i in range(4):
        b[f"tent_{i}"] = {"rotation": rot({0: (0, 0, 0), 1.0: (20, 0, 0)})}
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Ползучая слизь ---

def slime_anims():
    amb = {"debris": {"rotation": lin({0: (0, 0, 0), 3: (0, 240, 0)}), "position": pos(osc(3.0, (0, 0.6, 0)), "linear")}}
    a = {"ambient": anim(3.0, amb, True)}
    L = 1.4
    b = {"jelly": {"scale": scl({0: (1, 1, 1), L / 4: (1.05, 0.94, 1.05), L / 2: (1, 1, 1), 3 * L / 4: (0.96, 1.05, 0.96), L: (1, 1, 1)})},
         "core": {"position": pos({0: (0, 0, 0), L / 2: (0, -0.8, 0), L: (0, 0, 0)}),
                  "rotation": lin({0: (0, 0, 0), L: (0, 90, 0)})}}
    a["idle"] = anim(L, b, True)
    b = {"jelly": {"rotation": lin(osc(1.2, (0, 0, 6), cycles=3)),
                   "scale": scl({0: (1, 1, 1), 0.3: (1.08, 0.92, 1.08), 0.6: (0.95, 1.06, 0.95), 1.2: (1, 1, 1)})}}
    a["jiggle"] = anim(1.2, b)
    a["hurt"] = anim(0.35, {"jelly": {"scale": scl({0: (1, 1, 1), 0.1: (1.15, 0.85, 1.15), 0.35: (1, 1, 1)})}})
    b = {"jelly": {"scale": scl({0: (1, 1, 1), 0.2: (0.9, 1.15, 0.9), 1.0: (1.55, 0.12, 1.55)}, "easeInQuad")},
         "core": {"position": pos({0: (0, 0, 0), 0.2: (0, -1, 0), 1.0: (0, 1.5, 0)}), "scale": scl({0: (1, 1, 1), 1.0: (0.45, 0.45, 0.45)})}}
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Матерь Слизи и её дочери (п. 4.82): девы из студня. Ключевые кадры действий совпадают с тиками сервера
#     (SlimeMaiden/MotherOfSlime/SlimeDaughter): кадр события = (тик − 3 тика перехода) / 20 с. Хлыст Матери — 0.35 с
#     (у дочери 0.3), плевок 0.4, бросок объятия 0.25 и хватка 0.35–0.65, роды 0.65, растворение — ушла в пол к 0.55,
#     дождь — руки вверх к 0.25, заклинание дочери 0.3 (тяга), 0.4 (плевок), 0.55 (роды). Подол, пряди, волосы,
#     капли-нимб и выводок — в ambient. Торс — не ребёнок подола: где подол сжимается по высоте, торс опускается
#     на столько же (GOWN_TOP·(1 − масштаб)), иначе повисал бы над ним. ---

ARM = (-6, 0, 9)
FORE = (-12, 0, 0)
HAND = (-6, 0, 0)
GOWN_TOP = 14.2


MAIDEN_SCALE = {"mother_of_slime": 1.0, "slime_daughter_caustic": 0.9, "slime_daughter_mire": 0.92, "slime_daughter_brood": 0.9}


def source_bones(name):
    """Кости исходной модели GenArt (models/entity/<имя>.json)."""
    data = json.loads((RES / "models" / "entity" / f"{name}.json").read_text(encoding="utf-8"))
    out = set()

    def walk(part):
        out.add(part["name"])
        for c in part.get("children", []):
            walk(c)
    for part in data["parts"]:
        walk(part)
    return out


def maiden_ambient(bones, sc, L=4.0):
    """Живой студень (п. 4.83): всё, что есть в модели, движется своим ходом — ярусы подола волной снизу вверх,
    щупальца завитком (кончик запаздывает), потёки тянутся, капли стекают по подолу и исчезают, лужа дышит, нутро
    кружится, шлейф и пряди качаются звеньями, рукава и пальцы колышутся; у дочерей — их детали."""
    amb = {}
    has = bones.__contains__
    for k in range(6):
        if has(f"gown_{k}"):
            amb[f"gown_{k}"] = {"scale": scl(osc(L, (0.035, 0, 0.035), base=(1, 1, 1), phase=-k * 0.11, cycles=2), "linear"),
                                "rotation": lin(osc(L, (0.8, 0, 1.2), phase=-k * 0.11 + 0.25))}
    for i in range(10):
        if has(f"hem_{i}"):  # x < 0 — кончик вверх (у кости, вытянутой вперёд)
            amb[f"hem_{i}"] = {"rotation": lin(osc(L, (8, 0, 4), base=(-8, 0, 0), phase=i * 0.137, cycles=2))}
        if has(f"hemtip_{i}"):
            amb[f"hemtip_{i}"] = {"rotation": lin(osc(L, (12, 0, 6), base=(-12, 0, 0), phase=i * 0.137 + 0.12, cycles=2))}
        if has(f"drip_{i}"):  # потёк тянется вниз и подбирается
            amb[f"drip_{i}"] = {"scale": scl(osc(L, (-0.07, 0.27, -0.07), base=(0.92, 1.28, 0.92), phase=i * 0.21), "linear")}
        for d in "fblr":
            n = f"drop_{d}{i}"
            if not has(n):
                continue
            out = {"f": (0, -1), "b": (0, 1), "r": (-1, 0), "l": (1, 0)}[d]
            travel = (round(out[0] * 2.6 * sc, 2), round(8.5 * sc, 2), round(out[1] * 2.6 * sc, 2))  # Java: y вниз
            t0 = round(i * 0.55, 2)
            amb[n] = {"position": pos({0: (0, 0, 0), t0: (0, 0, 0), t0 + 1.75: tuple(round(v * 0.92, 2) for v in travel),
                                       t0 + 1.95: travel, L: (0, 0, 0)}, "linear"),
                      "scale": scl({0: (0, 0, 0), t0: (0, 0, 0), t0 + 0.15: (1, 1, 1), t0 + 1.75: (1, 1, 1), t0 + 1.95: (0, 0, 0),
                                    L: (0, 0, 0)}, "linear")}
    if has("puddle"):
        amb["puddle"] = {"scale": scl(osc(L, (0.045, 0, 0.045), base=(1, 1, 1), cycles=2), "linear")}
    if has("womb"):
        amb["womb"] = {"rotation": lin({0: (0, 0, 0), L: (0, 360, 0)}), "position": pos(osc(L, (0, 0.5, 0), cycles=2), "linear")}
    amb["bubbles"] = {"position": pos({0: (0, 0, 0), L: (0, -11, 0)}, "linear"),
                      "scale": scl({0: (1, 1, 1), 3.6: (1, 1, 1), L: (0, 0, 0)}, "linear")}
    # п. 4.88: лепестки юбки колышутся волной по кругу, пена кружит по подолу, вуаль — звеньями, подвеска качается
    for i in range(10):
        if has(f"petal_{i}"):
            amb[f"petal_{i}"] = {"rotation": lin(osc(L, (2.5, 0, 1.5), phase=i * 0.125, cycles=2))}
    if has("foam"):
        amb["foam"] = {"rotation": lin({0: (0, 0, 0), L: (0, 30, 0)}), "scale": scl(osc(L, (0.015, 0.25, 0.015), base=(1, 1, 1), cycles=4), "linear")}
    for k, n in enumerate(("veil", "veil_mid", "veil_tip")):
        if has(n):
            amb[n] = {"rotation": lin(osc(L, (2.5 + 1.5 * k, 0, 1.2 + k), phase=0.1 + k * 0.1))}
    if has("pendant"):
        amb["pendant"] = {"rotation": lin(osc(L, (4, 0, 5), phase=0.3))}
    if has("cape"):  # мантия Матери колышется звеньями
        amb["cape"] = {"rotation": lin(osc(L, (3, 0, 1.5), phase=0.05))}
        amb["cape_tip"] = {"rotation": lin(osc(L, (6, 0, 3), phase=0.2))}
    for k, n in enumerate(("train", "train_mid", "train_tip")):
        if has(n):
            amb[n] = {"rotation": lin(osc(L, (3 + 2.5 * k, 0, 1 + k), base=(-1, 0, 0), phase=k * 0.1))}
    for k in range(7):
        if has(f"hair_{k}"):
            amb[f"hair_{k}"] = {"rotation": lin(osc(L, (2.5, 0, 1.5), base=(3, 0, 0), phase=k * 0.17))}
        if has(f"hairtip_{k}"):
            amb[f"hairtip_{k}"] = {"rotation": lin(osc(L, (5, 0, 3), base=(2, 0, 0), phase=k * 0.17 + 0.15))}
        if has(f"braid_{k}"):
            amb[f"braid_{k}"] = {"rotation": lin(osc(L, (2 + 1.5 * k, 0, 1.5 + k), base=(3 if k == 0 else 0, 0, 0), phase=k * 0.12))}
        if has(f"reed_{k}"):  # камыш качается вразнобой
            amb[f"reed_{k}"] = {"rotation": lin(osc(L, (4, 0, 5), phase=k * 0.19 + 0.05 * k * k))}
        if has(f"strand_{k}"):
            amb[f"strand_{k}"] = {"rotation": lin(osc(L, (6, 0, 3), phase=k * 0.23))}
    if has("lock_r"):
        both(osc(L, (2, 0, 2), phase=0.3), "lock", amb, fn=lin)
    if has("locktip_r"):
        both(osc(L, (5, 0, 3), phase=0.45), "locktip", amb, fn=lin)
    both(osc(L, (7, 0, 2), base=(5, 0, 0), phase=0.1), "sleeve", amb, fn=lin)
    both(osc(L, (10, 0, 0), base=(-5, 0, 0), phase=0.35, cycles=2), "fingers", amb, fn=lin)
    amb["sdrip_r"] = {"scale": scl(osc(L, (-0.07, 0.3, -0.07), base=(0.92, 1.3, 0.92), phase=0.2), "linear")}
    amb["sdrip_l"] = {"scale": scl(osc(L, (-0.07, 0.3, -0.07), base=(0.92, 1.3, 0.92), phase=0.7), "linear")}
    beat = {}
    for k in range(4):
        t0 = k * 1.0
        beat.update({t0: (1, 1, 1), t0 + 0.1: (1.18, 1.18, 1.18), t0 + 0.2: (1, 1, 1), t0 + 0.32: (1.1, 1.1, 1.1), t0 + 0.48: (1, 1, 1)})
    beat[L] = (1, 1, 1)
    amb["heart"] = {"scale": scl(beat, "linear")}
    # Матерь: нимб из капель и выводок на орбите
    if has("droplets"):
        amb["droplets"] = {"rotation": lin({0: (0, 0, 0), L: (0, 360, 0)}), "position": pos(osc(L, (0, 0.5, 0), cycles=2), "linear")}
    if has("brood"):
        amb["brood"] = {"rotation": lin({0: (0, 0, 0), L: (0, -360, 0)}), "position": pos(osc(L, (0, 0.8, 0), cycles=2), "linear")}
    # Едкая: железы пульсируют поочерёдно, гребень мерцает, шипы на плечах дрожат, хвост качается
    for n, ph in (("sac_r", 0.0), ("sac_l", 0.5)):
        if has(n):
            amb[n] = {"scale": scl(osc(L, (0.12, 0.08, 0.12), base=(1.05, 1.04, 1.05), phase=ph, cycles=2))}
    if has("crest"):
        amb["crest"] = {"scale": scl(osc(L, (0.04, 0.1, 0.04), base=(1, 1.05, 1), cycles=4))}
    if has("pauldron_r"):
        both(osc(L, (0, 0, 2.5), cycles=3), "pauldron", amb, fn=lin)
    if has("ponytail"):
        amb["ponytail"] = {"rotation": lin(osc(L, (5, 0, 6), base=(8, 0, 0)))}
        amb["ponytip"] = {"rotation": lin(osc(L, (8, 0, 9), base=(4, 0, 0), phase=0.15))}
    # Тинная: накидка дышит, кувшинка покачивается
    if has("shawl"):
        amb["shawl"] = {"scale": scl(osc(L, (0.02, 0.03, 0.02), base=(1, 1, 1), cycles=2))}
    if has("lily"):
        amb["lily"] = {"rotation": lin(osc(L, (2, 0, 3), phase=0.2)), "position": pos(osc(L, (0, 0.25, 0), cycles=2), "linear")}
    # Плодовитая: чрево дышит, зародыши кружатся, кладки вздрагивают, детёныши прыгают на месте
    if has("belly"):
        amb["belly"] = {"scale": scl(osc(L, (0.05, 0.04, 0.07), base=(1, 1, 1), cycles=2))}
    if has("embryos"):
        amb["embryos"] = {"rotation": lin({0: (0, 0, 0), L: (0, -360, 0)}), "position": pos(osc(L, (0, 0.4, 0), cycles=3), "linear")}
    for n, ph in (("eggs_r", 0.0), ("eggs_l", 0.5)):
        if has(n):
            amb[n] = {"scale": scl(osc(L, (0.08, 0.08, 0.08), base=(1, 1, 1), phase=ph, cycles=2))}
    if has("bun_r"):
        both(osc(L, (2, 0, 2), phase=0.1), "bun", amb, fn=lin)
    if has("bloom"):
        amb["bloom"] = {"scale": scl({0: (1, 1, 1), 2: (1.14, 1.14, 1.14), L: (1, 1, 1)})}
    for n, ph in (("child_0", 0.0), ("child_1", 0.4)):
        if has(n):
            amb[n] = {"position": pos(osc(L, (0, -0.9, 0), phase=ph, cycles=4), "linear"),
                      "scale": scl(osc(L, (0.1, -0.1, 0.1), base=(1, 1, 1), phase=ph + 0.25, cycles=4), "linear")}
    return amb


def gown_squash(b, frames, mother=True):
    """Масштаб подола и опускание торса вслед за его верхом (пиксели Java, y вниз)."""
    top = GOWN_TOP * (mother if isinstance(mother, float) else 1.0 if mother else 0.9)
    b.setdefault("gown", {})["scale"] = scl(frames)
    b.setdefault("torso", {})["position"] = pos({t: (0, round(top * (1 - v[1]), 3), 0) for t, v in frames.items()})


def maiden_anims(name):
    mother = name == "mother_of_slime"
    sc = MAIDEN_SCALE[name]
    a = {}
    amb = maiden_ambient(source_bones(name), sc)
    a["ambient"] = anim(4.0, amb, True)

    # покой (п. 4.84) — «контрапост»: плечи в одну сторону, бёдра в другую, голова склонена; бёдра плавно покачиваются.
    # Матерь — левая рука на бедре (плечо отведено, предплечье согнуто внутрь), правая свободна
    b = {"torso": {"rotation": rot({0: (0, 0, 3), 0.75: (-1, 2, 4), 1.5: (-1.5, 0, 4.5), 2.25: (-1, -2, 4), 3: (0, 0, 3)}),
                   "position": pos({0: (0, 0, 0), 1.5: (0, -0.4, 0), 3: (0, 0, 0)})},
         "gown": {"scale": scl({0: (1, 1, 1), 1.5: (1.025, 1, 1.025), 3: (1, 1, 1)}),
                  "rotation": rot({0: (0, 0, -1.2), 0.75: (0, 3, -1.6), 1.5: (0, 0, -2), 2.25: (0, -3, -1.6), 3: (0, 0, -1.2)})},
         "neck": {"rotation": rot({0: (0, 0, -4), 1.5: (-3, 0, -6), 3: (0, 0, -4)})}}
    if mother:
        b["arm_r"] = {"rotation": rot({0: ARM, 1.5: (-9, 0, 11), 3: ARM})}
        b["forearm_r"] = {"rotation": rot({0: FORE, 1.5: (-16, 0, 0), 3: FORE})}
        b["hand_r"] = {"rotation": rot({0: HAND, 1.5: (-10, 0, -4), 3: HAND})}
        b["arm_l"] = {"rotation": rot({0: (-4, 8, -34), 1.5: (-6, 8, -36), 3: (-4, 8, -34)})}
        b["forearm_l"] = {"rotation": rot({0: (-16, 0, 62), 1.5: (-16, 0, 64), 3: (-16, 0, 62)})}
        b["hand_l"] = {"rotation": rot({0: (0, 0, 14), 3: (0, 0, 14)})}
    else:
        both({0: ARM, 1.5: (-9, 0, 11), 3: ARM}, "arm", b)
        both({0: FORE, 1.5: (-16, 0, 0), 3: FORE}, "forearm", b)
        both({0: HAND, 1.5: (-10, 0, -4), 3: HAND}, "hand", b)
    a["idle"] = anim(3.0, b, True)

    # ходьба — скольжение: подол волной, торс вперёд, руки плавно навстречу
    # бёдра качаются из стороны в сторону, плечи — навстречу (п. 4.84)
    b = {"gown": {"scale": scl({0: (1, 1, 1), 0.4: (1.05, 1, 1.05), 0.8: (0.97, 1, 0.97), 1.2: (1.05, 1, 1.05), 1.6: (1, 1, 1)}),
                  "rotation": rot({0: (0, 6, -4), 0.8: (0, -6, 4), 1.6: (0, 6, -4)})},
         "torso": {"rotation": rot({0: (6, -4, 3), 0.8: (6, 4, -3), 1.6: (6, -4, 3)}),
                   "position": pos({0: (0, 0, 0), 0.4: (0, -0.5, 0), 0.8: (0, 0, 0), 1.2: (0, -0.5, 0), 1.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (-5, 0, 0), 1.6: (-5, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-16, 0, 12), 0.8: (4, 0, 10), 1.6: (-16, 0, 12)})},
         "arm_l": {"rotation": rot({0: (4, 0, -10), 0.8: (-16, 0, -12), 1.6: (4, 0, -10)})}}
    both({0: (-18, 0, 0), 0.8: (-10, 0, 0), 1.6: (-18, 0, 0)}, "forearm", b)
    a["walk"] = anim(1.6, b, True)

    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-9, 0, 0), 0.35: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 0), 0.35: (0, 0, 0)})}}
    gown_squash(b, {0: (1, 1, 1), 0.1: (1.08, 0.92, 1.08), 0.35: (1, 1, 1)}, mother)
    a["hurt"] = anim(0.35, b)

    # смерть — тает в лужу
    b = {"root": {"scale": scl({0: (1, 1, 1), 0.3: (0.92, 1.1, 0.92), 1.4: (1.7, 0.06, 1.7)}, "easeInQuad")},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-12, 0, 0), 1.4: (25, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-25, 0, 0), 1.4: (10, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.4, 1.4, 1.4), 1.4: (0.3, 0.3, 0.3)})}}
    both({0: ARM, 0.3: (-160, 0, -25), 1.4: (-60, 0, 80)}, "arm", b)
    a["death"] = anim(1.4, b, "hold_on_last_frame")

    # хлыст: правая рука уходит в сторону, предплечье тянется плетью втрое и хлещет поперёк
    h = 0.35 if mother else 0.3
    w = h * 0.57
    L = 1.1 if mother else 1.0
    b = {"torso": {"rotation": rot({0: (0, 0, 0), w: (-4, 22, 0), h: (8, -28, 0), h + 0.2: (6, -30, 0), L: (0, 0, 0)})},
         "gown": {"rotation": rot({0: (0, 0, 0), w: (0, 8, 0), h: (0, -10, 0), L: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), w: (-6, -10, 0), h: (4, 12, 0), L: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: ARM, w: (-30, 20, 95), h: (-88, -55, 15), h + 0.2: (-80, -70, 5), L: ARM}, "easeOutQuad")},
         "forearm_r": {"rotation": rot({0: FORE, w: (-40, 0, 0), h: (0, 0, 0), h + 0.2: (-5, 0, 0), L: FORE}),
                       "scale": scl({0: (1, 1, 1), w: (1, 1.2, 1), h - 0.02: (0.75, 3.0, 0.75), h + 0.2: (0.8, 2.4, 0.8), h + 0.45: (1, 1, 1)})},
         "hand_r": {"scale": scl({0: (1, 1, 1), h - 0.02: (1.5, 1.5, 1.5), h + 0.45: (1, 1, 1)})},
         "arm_l": {"rotation": rot({0: (-6, 0, -9), w: (-20, 0, -30), h: (10, 0, -20), L: (-6, 0, -9)})}}
    a["lash"] = anim(L, b)

    if mother:
        # плевок: откинулась — и вперёд, сердце сжалось
        b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.25: (-28, 0, 0), 0.4: (22, 0, 0), 0.55: (16, 0, 0), 1.0: (0, 0, 0)})},
             "torso": {"rotation": rot({0: (0, 0, 0), 0.25: (-10, 0, 0), 0.4: (12, 0, 0), 1.0: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.35, 1.35, 1.35), 0.4: (0.85, 0.85, 0.85), 0.6: (1, 1, 1)})}}
        both({0: ARM, 0.25: (-70, 0, 30), 0.4: (-95, 0, 8), 1.0: ARM}, "arm", b)
        both({0: FORE, 0.25: (-50, 0, 0), 0.4: (-5, 0, 0), 1.0: FORE}, "forearm", b)
        a["spit"] = anim(1.0, b)
        # объятие: руки широко — бросок — смыкаются, грудь и подол раздуваются
        b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.25: (14, 0, 0), 0.45: (8, 0, 0), 1.2: (0, 0, 0)}),
                       "scale": scl({0: (1, 1, 1), 0.45: (1.12, 1.05, 1.15), 0.8: (1.1, 1.04, 1.12), 1.2: (1, 1, 1)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.25: (-12, 0, 0), 0.45: (10, 0, 0), 1.2: (0, 0, 0)})}}
        gown_squash(b, {0: (1, 1, 1), 0.25: (1.1, 0.9, 1.1), 0.45: (1.15, 1.0, 1.15), 1.2: (1, 1, 1)})
        both({0: ARM, 0.25: (-70, 0, 75), 0.45: (-85, -45, -5), 0.8: (-80, -40, -8), 1.2: ARM}, "arm", b)
        both({0: FORE, 0.25: (-5, 0, 0), 0.45: (-55, 0, 0), 0.8: (-50, 0, 0), 1.2: FORE}, "forearm", b)
        a["embrace"] = anim(1.2, b)
        # роды: руки вверх, подол набухает и выплёскивает детей
        b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.4: (-25, 0, 0), 0.65: (-30, 0, 0), 1.3: (0, 0, 0)})},
             "torso": {"rotation": rot({0: (0, 0, 0), 0.4: (-8, 0, 0), 0.65: (4, 0, 0), 1.3: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.5: (1.4, 1.4, 1.4), 0.65: (0.8, 0.8, 0.8), 0.9: (1, 1, 1)})},
             "brood": {"scale": scl({0: (1, 1, 1), 0.5: (1, 1, 1), 0.65: (1.6, 1.6, 1.6), 1.3: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.5: (1.22, 0.9, 1.22), 0.65: (1.32, 0.78, 1.32), 0.8: (0.95, 1.06, 0.95),
                        1.0: (1.03, 0.98, 1.03), 1.3: (1, 1, 1)})
        both({0: ARM, 0.4: (-150, 0, -24), 0.65: (-165, 0, -28), 0.9: (-120, 0, -14), 1.3: ARM}, "arm", b)
        # п. 4.88: над головой руки овалом — предплечья внутрь (z < 0 у правой; плечо разведено меньше, чем согнут
        # локоть), прямые руки с рукавами читались канделябром
        both({0: FORE, 0.4: (-10, 0, -64), 0.65: (-5, 0, -70), 0.9: (-10, 0, -42), 1.3: FORE}, "forearm", b)
        a["birth"] = anim(1.3, b)
        # растворение: вытянулась — и ушла в пол (дальше модель скрыта, пока она под полом)
        b = {"root": {"position": pos({0: (0, 0, 0), 0.15: (0, -1.5, 0), 0.6: (0, 36, 0), 0.9: (0, 36, 0)}, "easeInQuad"),
                      "scale": scl({0: (1, 1, 1), 0.15: (0.92, 1.1, 0.92), 0.6: (1.5, 0.15, 1.5), 0.9: (1.5, 0.15, 1.5)})}}
        both({0: ARM, 0.15: (-160, 0, -20), 0.6: (-175, 0, -10), 0.9: (-175, 0, -10)}, "arm", b)
        a["melt"] = anim(0.9, b)
        # вынырнуть: столбом из пола, руки вверх, осесть
        b = {"root": {"position": pos({0: (0, 30, 0), 0.3: (0, -2, 0), 0.5: (0, 0.5, 0), 0.7: (0, 0, 0)}, "easeOutQuad"),
                      "scale": scl({0: (0.6, 1.6, 0.6), 0.3: (0.85, 1.25, 0.85), 0.5: (1.2, 0.85, 1.2), 0.75: (0.97, 1.03, 0.97), 1.0: (1, 1, 1)})},
             "neck": {"rotation": rot({0: (-20, 0, 0), 0.5: (-10, 0, 0), 1.0: (0, 0, 0)})}}
        both({0: (-175, 0, -15), 0.35: (-170, 0, -25), 0.7: (-40, 0, 40), 1.0: ARM}, "arm", b)
        a["rise"] = anim(1.0, b)
        # дождь: руки к своду, сердце бьётся — с купола падают сгустки
        b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.25: (-30, 0, 0), 1.0: (-26, 0, 0), 1.5: (0, 0, 0)})},
             "torso": {"rotation": rot({0: (0, 0, 0), 0.25: (-8, 0, 0), 1.5: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.25: (1.45, 1.45, 1.45), 0.5: (1.2, 1.2, 1.2), 0.75: (1.45, 1.45, 1.45),
                                     1.0: (1.2, 1.2, 1.2), 1.5: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.25: (1.06, 0.95, 1.06), 1.5: (1, 1, 1)})
        both({0: ARM, 0.25: (-172, 0, -16), 1.0: (-168, 0, -20), 1.5: ARM}, "arm", b)
        both({0: FORE, 0.25: (-10, 0, -70), 1.0: (-10, 0, -76), 1.5: FORE}, "forearm", b)
        a["rain"] = anim(1.5, b)
        mother_extra_anims(a)
    else:
        # заклинание дочери: руки вперёд (тяга, плевок, роды)
        b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.15: (-6, 0, 0), 0.3: (8, 0, 0), 1.0: (0, 0, 0)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.15: (-10, 0, 0), 0.3: (6, 0, 0), 1.0: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.15: (1.3, 1.3, 1.3), 0.3: (0.85, 0.85, 0.85), 0.6: (1.1, 1.1, 1.1), 1.0: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.3: (1.08, 0.94, 1.08), 0.6: (1.04, 0.97, 1.04), 1.0: (1, 1, 1)}, False)
        both({0: ARM, 0.15: (-60, 0, 40), 0.3: (-95, 0, 12), 0.6: (-92, 0, 14), 1.0: ARM}, "arm", b)
        both({0: FORE, 0.15: (-50, 0, 0), 0.3: (-4, 0, 0), 0.6: (-6, 0, 0), 1.0: FORE}, "forearm", b)
        both({0: HAND, 0.3: (-30, 0, 0), 1.0: HAND}, "hand", b)
        a["cast"] = anim(1.0, b)
        # п. 4.95: прыжок — присела, руки назад — взлёт: вытянулась, руки над головой овалом (предплечья внутрь) —
        # шлепок: сплющилась, руки вперёд-вниз в стороны (не горизонтально — без «креста»), подол расплескался
        b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.5: (16, 0, 0), 0.62: (-8, 0, 0), 1.0: (-6, 0, 0), 1.4: (20, 0, 0), 1.8: (0, 0, 0)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, 0, 0), 0.62: (-20, 0, 0), 1.0: (-12, 0, 0), 1.4: (14, 0, 0), 1.8: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.5: (1.3, 1.3, 1.3), 1.4: (0.8, 0.8, 0.8), 1.6: (1.15, 1.15, 1.15), 1.8: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.5: (1.14, 0.82, 1.14), 0.62: (0.88, 1.16, 0.88), 1.0: (0.92, 1.1, 0.92),
                        1.4: (1.32, 0.66, 1.32), 1.55: (0.94, 1.06, 0.94), 1.8: (1, 1, 1)}, False)
        both({0: ARM, 0.5: (34, 0, 28), 0.62: (-120, 0, -10), 1.0: (-158, 0, -22), 1.4: (-55, 0, 58), 1.8: ARM}, "arm", b)
        both({0: FORE, 0.5: (-20, 0, 0), 1.0: (-10, 0, -62), 1.4: (-8, 0, 0), 1.8: FORE}, "forearm", b)
        a["leap"] = anim(1.8, b)
        # п. 4.95: удар в пол (друзы, камыш, кладка) — руки над головой — ладонями к полу перед собой, подол сплющен
        b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, 0, 0), 0.5: (30, 0, 0), 0.9: (26, 0, 0), 1.3: (0, 0, 0)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-16, 0, 0), 0.5: (6, 0, 0), 0.9: (4, 0, 0), 1.3: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.35, 1.35, 1.35), 0.5: (0.8, 0.8, 0.8), 0.8: (1.1, 1.1, 1.1), 1.3: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.3: (0.94, 1.06, 0.94), 0.5: (1.2, 0.8, 1.2), 0.9: (1.12, 0.88, 1.12), 1.3: (1, 1, 1)}, False)
        both({0: ARM, 0.3: (-165, 0, -18), 0.5: (-40, 0, 14), 0.9: (-38, 0, 16), 1.3: ARM}, "arm", b)
        both({0: FORE, 0.3: (-10, 0, -55), 0.5: (-30, 0, 0), 0.9: (-30, 0, 0), 1.3: FORE}, "forearm", b)
        both({0: HAND, 0.5: (-50, 0, 0), 0.9: (-50, 0, 0), 1.3: HAND}, "hand", b)
        a["slam"] = anim(1.3, b)
        # п. 4.95: призыв (кислотный дождь, трясина) — руки к своду овалом, голова запрокинута, сердце бьётся
        b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.4: (-28, 0, 0), 1.0: (-24, 0, 0), 1.4: (0, 0, 0)})},
             "torso": {"rotation": rot({0: (0, 0, 0), 0.4: (-8, 0, 0), 1.4: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.4: (1.4, 1.4, 1.4), 0.6: (1.15, 1.15, 1.15), 0.8: (1.4, 1.4, 1.4),
                                     1.0: (1.15, 1.15, 1.15), 1.4: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.4: (1.06, 0.95, 1.06), 1.4: (1, 1, 1)}, False)
        both({0: ARM, 0.4: (-170, 0, -18), 1.0: (-166, 0, -22), 1.4: ARM}, "arm", b)
        both({0: FORE, 0.4: (-10, 0, -66), 1.0: (-10, 0, -72), 1.4: FORE}, "forearm", b)
        a["rain"] = anim(1.4, b)
        # п. 4.95: вихрь пыльцы — оборот на месте, руки вниз-в стороны ладонями вверх, подол раскрылся колоколом
        b = {"root": {"rotation": rot({0: (0, 0, 0), 0.3: (0, -25, 0), 1.0: (0, 360, 0), 1.4: (0, 360, 0)})},
             "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-6, 0, 10), 0.7: (-14, 0, -8), 1.0: (-8, 0, 0), 1.4: (0, 0, 0)})},
             "heart": {"scale": scl({0: (1, 1, 1), 0.7: (1.35, 1.35, 1.35), 1.0: (1.1, 1.1, 1.1), 1.4: (1, 1, 1)})}}
        gown_squash(b, {0: (1, 1, 1), 0.3: (1.04, 0.97, 1.04), 0.7: (1.24, 0.9, 1.24), 1.0: (1.14, 0.94, 1.14), 1.4: (1, 1, 1)}, False)
        both({0: ARM, 0.3: (-30, 0, 38), 0.7: (-48, 0, 60), 1.0: (-42, 0, 54), 1.4: ARM}, "arm", b)
        both({0: FORE, 0.3: (-25, 0, 0), 0.7: (-35, 0, 0), 1.4: FORE}, "forearm", b)
        both({0: HAND, 0.7: (30, 0, 0), 1.4: HAND}, "hand", b)
        a["twirl"] = anim(1.4, b)

    # причуда: поправляет волосы — рука к виску, голова набок
    b = {"arm_r": {"rotation": rot({0: ARM, 0.5: (-150, 0, -10), 1.2: (-145, 0, -5), 1.8: (-150, 0, -12), 2.4: ARM})},
         "forearm_r": {"rotation": rot({0: FORE, 0.5: (-80, 0, 0), 1.2: (-95, 0, 0), 1.8: (-75, 0, 0), 2.4: FORE})},
         "hand_r": {"rotation": rot({0: HAND, 0.5: (-20, 0, 0), 2.4: HAND})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (0, 0, 12), 1.2: (-4, 8, 14), 1.8: (0, 0, 12), 2.4: (0, 0, 0)})},
         "lock_r": {"rotation": rot({0: (0, 0, 0), 0.6: (-30, 0, -20), 1.2: (-10, 0, -10), 2.4: (0, 0, 0)})}}
    a["preen"] = anim(2.4, b)
    return a


def mother_extra_anims(a):
    """п. 4.88: новые действия Матери (кадр события = (тик − 3) / 20 с): пузыри — 0.45 (тик 12), щупальца — 0.55
    (тик 14), зов — с 0.35 (тик 10) до 2.9, гейзеры — 0.45 (тик 12), смена фазы — волна в 0.55 (тик 14); причуды —
    колыбель (собирает зародышей и баюкает) и кружение (оборот на месте, юбка раскрывается)."""
    petals = [f"petal_{i}" for i in range(8)]
    # пузыри: правая рука к губам — выдох вперёд (левая остаётся на бедре — её держит покой)
    b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-8, 0, 6), 0.45: (12, 0, 0), 0.7: (6, 0, 0), 1.2: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-5, 8, 0), 0.45: (7, -4, 0), 1.2: (0, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.3, 1.3, 1.3), 0.45: (0.9, 0.9, 0.9), 0.7: (1, 1, 1)})},
         "arm_r": {"rotation": rot({0: ARM, 0.3: (-100, -40, 0), 0.45: (-85, -15, 5), 0.8: (-60, 0, 12), 1.2: ARM})},
         "forearm_r": {"rotation": rot({0: FORE, 0.3: (-80, 0, 0), 0.45: (-20, 0, 0), 0.8: (-25, 0, 0), 1.2: FORE})},
         "hand_r": {"rotation": rot({0: HAND, 0.3: (-30, 0, 0), 0.45: (10, 0, 0), 1.2: HAND})}}
    gown_squash(b, {0: (1, 1, 1), 0.3: (1.04, 0.97, 1.04), 0.45: (0.98, 1.02, 0.98), 1.2: (1, 1, 1)})
    a["bubble"] = anim(1.2, b)
    # щупальца: руки вверх — и погружает их в студень перед собой, подол оседает
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, 0, 0), 0.55: (24, 0, 0), 0.9: (20, 0, 0), 1.3: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-15, 0, 0), 0.55: (-14, 0, 0), 0.9: (-12, 0, 0), 1.3: (0, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.45: (1.35, 1.35, 1.35), 0.6: (0.9, 0.9, 0.9), 0.9: (1, 1, 1)})}}
    gown_squash(b, {0: (1, 1, 1), 0.3: (0.95, 1.06, 0.95), 0.55: (1.16, 0.86, 1.16), 0.9: (1.12, 0.9, 1.12), 1.3: (1, 1, 1)})
    both({0: ARM, 0.3: (-160, 0, -18), 0.55: (-28, 0, 16), 0.9: (-30, 0, 18), 1.3: ARM}, "arm", b)
    both({0: FORE, 0.3: (-15, 0, -66), 0.55: (-5, 0, 0), 1.3: FORE}, "forearm", b)
    both({0: HAND, 0.55: (-35, 0, 0), 0.9: (-30, 0, 0), 1.3: HAND}, "hand", b)
    a["tendril"] = anim(1.3, b)
    # зов: руки раскрыты вперёд-вниз ладонями вверх, пальцы манят, голова набок, бёдра покачиваются, сердце бьётся
    L = 3.4
    beat = {0: (1, 1, 1)}
    beckon = {0: (0, 0, 0), 0.35: (0, 0, 0)}
    for k in range(5):
        t0 = 0.35 + k * 0.5
        beat.update({t0 + 0.1: (1.35, 1.35, 1.35), t0 + 0.3: (1, 1, 1)})
        beckon.update({round(t0 + 0.15, 2): (-55, 0, 0), round(t0 + 0.4, 2): (0, 0, 0)})
    beat[L] = (1, 1, 1)
    beckon[L] = (0, 0, 0)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.35: (6, 0, 0), 1.2: (6, 6, -3), 2.1: (6, -6, 3), 2.9: (6, 0, 0), L: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (-4, 0, 12), 1.6: (-6, 0, 14), 2.9: (-4, 0, 12), L: (0, 0, 0)})},
         "gown": {"rotation": rot({0: (0, 0, 0), 1.2: (0, -5, 2), 2.1: (0, 5, -2), 2.9: (0, 0, 0), L: (0, 0, 0)})},
         "heart": {"scale": scl(beat, "linear")}}
    both({0: ARM, 0.35: (-50, 10, 28), 2.9: (-50, 10, 28), L: ARM}, "arm", b)
    both({0: FORE, 0.35: (-35, 0, 0), 2.9: (-35, 0, 0), L: FORE}, "forearm", b)
    both({0: HAND, 0.35: (-25, 0, 0), 2.9: (-25, 0, 0), L: HAND}, "hand", b)
    both(beckon, "fingers", b)
    a["lure"] = anim(L, b)
    # гейзеры: присела, руки вниз-назад — и вскинула их к своду, подол вытянулся
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.25: (14, 0, 0), 0.45: (-12, 0, 0), 0.8: (-10, 0, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.25: (10, 0, 0), 0.45: (-28, 0, 0), 0.8: (-24, 0, 0), 1.4: (0, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.4, 1.4, 1.4), 0.45: (0.85, 0.85, 0.85), 0.7: (1, 1, 1)})}}
    gown_squash(b, {0: (1, 1, 1), 0.25: (1.18, 0.86, 1.18), 0.45: (0.94, 1.1, 0.94), 0.65: (1.04, 0.98, 1.04), 1.4: (1, 1, 1)})
    both({0: ARM, 0.25: (25, 0, 22), 0.45: (-168, 0, -20), 0.8: (-165, 0, -24), 1.4: ARM}, "arm", b)
    both({0: FORE, 0.25: (-30, 0, 0), 0.45: (-6, 0, -64), 0.8: (-6, 0, -70), 1.4: FORE}, "forearm", b)
    both({0: HAND, 0.45: (20, 0, 0), 1.4: HAND}, "hand", b)
    a["geyser"] = anim(1.4, b)
    # смена фазы: сжалась, руки к сердцу — и выплеск: руки вниз-назад, голова запрокинута, юбка раскрылась
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.4: (16, 0, 0), 0.55: (-14, 0, 0), 0.9: (-10, 0, 0), 1.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (22, 0, 0), 0.55: (-30, 0, 0), 0.9: (-24, 0, 0), 1.6: (0, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.4: (1.6, 1.6, 1.6), 0.55: (0.8, 0.8, 0.8), 0.75: (1.3, 1.3, 1.3), 1.0: (1, 1, 1)})},
         "brood": {"scale": scl({0: (1, 1, 1), 0.55: (1.5, 1.5, 1.5), 1.2: (1, 1, 1)})}}
    gown_squash(b, {0: (1, 1, 1), 0.4: (0.94, 1.04, 0.94), 0.55: (1.28, 0.82, 1.28), 0.8: (0.96, 1.05, 0.96), 1.1: (1.02, 0.99, 1.02), 1.6: (1, 1, 1)})
    both({0: ARM, 0.4: (-45, -40, -8), 0.55: (28, 0, 38), 0.9: (24, 0, 36), 1.6: ARM}, "arm", b)
    both({0: FORE, 0.4: (-95, 0, 0), 0.55: (-10, 0, 0), 1.6: FORE}, "forearm", b)
    both({0: HAND, 0.55: (25, 0, 0), 1.6: HAND}, "hand", b)
    for p in petals:
        b[p] = {"rotation": rot({0: (0, 0, 0), 0.55: (-14, 0, 0), 0.9: (-8, 0, 0), 1.6: (0, 0, 0)})}
    a["phase"] = anim(1.6, b)
    # п. 4.96: прилив — руки к своду (набирает), на 0.9 с (тик 21) резко вниз-вперёд ладонями к полу: вал пошёл;
    # торс вперёд, юбка расплёскивается, сердце бьёт
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.6: (-12, 0, 0), 0.9: (22, 0, 0), 1.6: (18, 0, 0), 2.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.6: (-26, 0, 0), 0.9: (-8, 0, 0), 1.6: (-6, 0, 0), 2.2: (0, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.6: (1.3, 1.3, 1.3), 0.9: (0.85, 0.85, 0.85), 1.1: (1.2, 1.2, 1.2), 1.4: (1, 1, 1)})}}
    gown_squash(b, {0: (1, 1, 1), 0.6: (0.95, 1.06, 0.95), 0.9: (1.26, 0.84, 1.26), 1.6: (1.14, 0.9, 1.14), 2.2: (1, 1, 1)})
    both({0: ARM, 0.6: (-168, 0, -20), 0.9: (-40, 0, 30), 1.6: (-36, 0, 32), 2.2: ARM}, "arm", b)
    both({0: FORE, 0.6: (-6, 0, -64), 0.9: (-12, 0, 0), 1.6: (-10, 0, 0), 2.2: FORE}, "forearm", b)
    both({0: HAND, 0.6: (20, 0, 0), 0.9: (-40, 0, 0), 1.6: (-35, 0, 0), 2.2: HAND}, "hand", b)
    for p in petals:
        b[p] = {"rotation": rot({0: (0, 0, 0), 0.9: (-16, 0, 0), 1.6: (-10, 0, 0), 2.2: (0, 0, 0)})}
    a["tide"] = anim(2.2, b)
    # зов колонн: левая ладонь к сердцу, правая рука взмывает к своду (0.15 с — колонны набухают) и на 0.55 с (тик 14)
    # указывает на колонны вперёд-вбок; голова за рукой
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-8, -10, 0), 0.55: (6, 14, 0), 1.0: (4, 10, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-22, -10, 0), 0.55: (-4, 22, 0), 1.0: (-4, 18, 0), 1.4: (0, 0, 0)})},
         "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.35, 1.35, 1.35), 0.55: (0.9, 0.9, 0.9), 0.8: (1, 1, 1)})},
         "arm_r": {"rotation": rot({0: ARM, 0.3: (-170, 0, -10), 0.55: (-100, 0, 38), 1.0: (-96, 0, 36), 1.4: ARM})},
         "forearm_r": {"rotation": rot({0: FORE, 0.3: (-8, 0, 0), 0.55: (-6, 0, 0), 1.4: FORE})},
         "hand_r": {"rotation": rot({0: HAND, 0.55: (15, 0, 0), 1.4: HAND})},
         "arm_l": {"rotation": rot({0: (-6, 0, -9), 0.3: (-45, 40, 8), 1.0: (-45, 40, 8), 1.4: (-6, 0, -9)})},
         "forearm_l": {"rotation": rot({0: FORE, 0.3: (-95, 0, 0), 1.0: (-95, 0, 0), 1.4: FORE})}}
    gown_squash(b, {0: (1, 1, 1), 0.3: (0.96, 1.05, 0.96), 0.55: (1.08, 0.94, 1.08), 1.4: (1, 1, 1)})
    a["columns"] = anim(1.4, b)
    # колыбель: собирает зародышей к себе и баюкает, покачиваясь
    L = 3.0
    b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.5: (16, 0, 8), 1.5: (18, 0, 4), 2.5: (16, 0, 8), L: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.5: (5, 0, 3), 1.0: (5, 0, -3), 1.5: (5, 0, 3), 2.0: (5, 0, -3), 2.5: (5, 0, 3), L: (0, 0, 0)})},
         "brood": {"scale": scl({0: (1, 1, 1), 0.6: (0.5, 0.9, 0.5), 2.4: (0.5, 0.9, 0.5), L: (1, 1, 1)}),
                   "position": pos({0: (0, 0, 0), 0.6: (0, -6, 0), 2.4: (0, -6, 0), L: (0, 0, 0)})}}
    both({0: ARM, 0.5: (-38, -38, -6), 2.5: (-38, -38, -6), L: ARM}, "arm", b)
    both({0: FORE, 0.5: (-72, 0, 0), 2.5: (-72, 0, 0), L: FORE}, "forearm", b)
    both({0: HAND, 0.5: (-10, 0, 0), L: HAND}, "hand", b)
    a["cradle"] = anim(L, b)
    # кружение: оборот на месте, правая рука к своду, левая — вниз в сторону, юбка и волосы разлетаются
    L = 2.4
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.3: (0, 20, 0), 1.9: (0, 360, 0), L: (0, 360, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, 0, 10), 1.7: (-14, 0, 10), L: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: ARM, 0.5: (-158, 0, -18), 1.7: (-160, 0, -22), L: ARM})},
         "forearm_r": {"rotation": rot({0: FORE, 0.5: (-30, 0, -66), 1.7: (-30, 0, -70), L: FORE})},
         "arm_l": {"rotation": rot({0: (-4, 8, -34), 0.5: (-10, 0, -38), 1.7: (-10, 0, -38), L: (-4, 8, -34)})},
         "forearm_l": {"rotation": rot({0: (-16, 0, 62), 0.5: (-20, 0, 10), 1.7: (-20, 0, 10), L: (-16, 0, 62)})},
         "veil": {"rotation": rot({0: (0, 0, 0), 0.6: (14, 0, 0), 1.7: (14, 0, 0), L: (0, 0, 0)})},
         "veil_mid": {"rotation": rot({0: (0, 0, 0), 0.6: (10, 0, 0), 1.7: (10, 0, 0), L: (0, 0, 0)})}}
    gown_squash(b, {0: (1, 1, 1), 0.5: (1.12, 0.96, 1.12), 1.7: (1.12, 0.96, 1.12), L: (1, 1, 1)})
    b["torso"]["rotation"] = rot({0: (0, 0, 0), 0.5: (-6, 0, -5), 1.7: (-6, 0, -5), L: (0, 0, 0)})
    for p in petals:
        b[p] = {"rotation": rot({0: (0, 0, 0), 0.5: (-12, 0, 0), 1.7: (-12, 0, 0), L: (0, 0, 0)})}
    for k in range(7):  # п. 4.89: семь прядей
        b[f"hair_{k}"] = {"rotation": rot({0: (0, 0, 0), 0.6: (18, 0, 0), 1.7: (18, 0, 0), L: (0, 0, 0)})}
    a["twirl"] = anim(L, b)


def gate_anims():
    """Врата (п. 4.124): кости двигает GateRenderer — сборка арки, починка, руны; здесь только покой."""
    still = lambda t, loop=False: anim(t, {"root": {"position": pos({0: (0, 0, 0)})}}, loop)
    return {"idle": still(2.0, True), "ambient": still(2.0, True), "hurt": still(0.3), "death": still(1.0)}


def bubble_anims():
    """Пузырь Матери (п. 4.88): капли внутри кружатся и дрожат (плёнка — спрайт в BubbleRenderer), искра скользит;
    покой — покачивание; удар — сплющился; смерть — лопнул."""
    L = 3.0
    a = {"ambient": anim(L, {"bubble": {"scale": scl(osc(L, (0.08, -0.08, 0.08), base=(1, 1, 1), cycles=2), "linear"),
                                        "rotation": lin({0: (0, 0, 0), L: (0, 360, 0)})},
                             "shine": {"position": pos(osc(L, (0.3, 0.3, 0)), "linear")}}, True)}
    a["idle"] = anim(2.0, {"root": {"position": pos(osc(2.0, (0, -0.6, 0)), "linear")}}, True)
    a["hurt"] = anim(0.3, {"bubble": {"scale": scl({0: (1, 1, 1), 0.1: (1.2, 0.8, 1.2), 0.3: (1, 1, 1)})}})
    a["death"] = anim(0.3, {"root": {"scale": scl({0: (1, 1, 1), 0.1: (1.3, 1.3, 1.3), 0.3: (0, 0, 0)})}}, "hold_on_last_frame")
    return a


def tendril_anims():
    """Щупальце Матери (п. 4.88). Кадры: вырвалось — 0 (тик 20 от появления, сервер шлёт rise в тот же тик), хлёст —
    0.15 (rise шлёт slam за 6 тиков до удара: (6 − 3) / 20), ушло — 0.7 (за 14 тиков до исчезновения). Звенья качаются
    волной от основания к кончику, бутон пульсирует; холм дышит."""
    L = 3.0
    amb = {f"seg_{k}": {"rotation": lin(osc(L, (3 + 2 * k, 0, 4 + 3 * k), phase=-k * 0.08))} for k in range(5)}
    amb["bud"] = {"scale": scl(osc(L, (0.25, 0.25, 0.25), base=(1, 1, 1), cycles=3), "linear")}
    amb["base"] = {"scale": scl(osc(L, (0.04, 0.12, 0.04), base=(1, 1, 1), cycles=2), "linear")}
    a = {"ambient": anim(L, amb, True)}
    a["idle"] = anim(2.0, {"seg_1": {"rotation": lin(osc(2.0, (3, 0, 0)))}}, True)
    b = {"seg_0": {"position": pos({0: (0, 40, 0), 0.18: (0, -3, 0), 0.32: (0, 0, 0)}, "easeOutQuad"),
                   "scale": scl({0: (0.5, 1.3, 0.5), 0.18: (0.9, 1.15, 0.9), 0.32: (1.15, 0.9, 1.15), 0.6: (1, 1, 1)})},
         "base": {"scale": scl({0: (0.3, 0.3, 0.3), 0.12: (1.4, 1.6, 1.4), 0.35: (1, 1, 1)})}}
    for k in range(1, 5):
        b[f"seg_{k}"] = {"rotation": rot({0: (-10 - 6 * k, 0, 0), 0.25: (8, 0, 0), 0.6: (0, 0, 0)})}
    a["rise"] = anim(0.6, b)
    b = {}
    for k in range(5):
        b[f"seg_{k}"] = {"rotation": rot({0: (0, 0, 0), 0.08: (-8 - 3 * k, 0, 0), 0.15: (14 + 5 * k, 0, 0), 0.35: (10 + 3 * k, 0, 0),
                                          0.75: (0, 0, 0)})}
    a["slam"] = anim(0.75, b)
    b = {"seg_0": {"position": pos({0: (0, 0, 0), 0.15: (0, -2, 0), 0.7: (0, 44, 0)}, "easeInQuad"),
                   "scale": scl({0: (1, 1, 1), 0.15: (0.9, 1.1, 0.9), 0.7: (1.3, 0.4, 1.3)})},
         "base": {"scale": scl({0: (1, 1, 1), 0.5: (1.2, 0.6, 1.2), 0.7: (0.6, 0.2, 0.6)})}}
    a["sink"] = anim(0.7, b, "hold_on_last_frame")
    a["hurt"] = anim(0.3, {"seg_1": {"rotation": rot({0: (0, 0, 0), 0.1: (-14, 0, 0), 0.3: (0, 0, 0)})},
                           "seg_3": {"rotation": rot({0: (0, 0, 0), 0.1: (12, 0, 0), 0.3: (0, 0, 0)})}})
    b = {"seg_0": {"rotation": rot({0: (0, 0, 0), 0.8: (70, 0, 0)}, "easeInQuad"), "scale": scl({0: (1, 1, 1), 0.8: (1.3, 0.3, 1.3)})},
         "base": {"scale": scl({0: (1, 1, 1), 0.8: (1.6, 0.2, 1.6)})}}
    a["death"] = anim(0.8, b, "hold_on_last_frame")
    return a


# --- Голоса Безмолвного Хора (п. 4.85): у каждого своя поза и свои жесты; ключи анимаций общие («choir_singer»).
#     Кадры событий: нота — 0.15 с (тик 6 − 3), песнь (cast) — 0.35 с (тик 10 − 3), хорал — кольца с 0.55 с. ---

# Поднятая рука (x за −110°): наружу у правой — z < 0 (у опущенной — z > 0), иначе руки над головой перекрещиваются.
VOICE_POSE = {
    # покой: (arm_r, forearm_r, hand_r, arm_l, forearm_l, hand_l)
    "silencer": ((-10, 0, 8), (-35, 0, 0), (45, 0, 0), (-22, 0, -6), (-62, 0, 0), (-10, 0, 0)),
    "herald": ((-14, 0, 10), (-42, 0, 0), (0, 0, 0), (-18, -18, -8), (-52, 0, 0), (0, 0, 0)),
    "healer": ((-22, 0, -6), (-48, 20, 0), (-10, 0, 0), (-8, 0, -6), (-40, 0, 0), (0, 0, 0)),
}

# п. 4.91: предмет — своя кость с осью в кулаке; покой: посох стоймя, фанфара раструбом вниз-вперёд (стяг висит),
# лира стоймя перед левым боком. Ключи жестов посчитаны по цепочке костей (поворот = bind + ключ, Rz·Ry·Rx;
# сумма x по цепочке задаёт наклон): посох и лира в поднятой руке — вверх, мундштук фанфары в песне — у губ.
VOICE_ITEM = {"silencer": {"staff": (0, 0, -8)}, "herald": {"horn": (126, 16, 0), "banner": (-70, 0, 10)},
              "healer": {"lyre": (38, 0, 8)}}


def voice_anims(voice):
    bones = source_bones(f"choir_{voice}")
    has = bones.__contains__
    ar, fr, hr, al, fl, hl = VOICE_POSE[voice]
    a = {}

    # ---------- ambient: нимб, искры, перья, лохмотья, ленты, волосы, струны ----------
    L = 4.0
    amb = {"motes": {"rotation": lin({0: (0, 0, 0), L: (0, 240, 0)}), "position": pos(osc(L, (0, 0.9, 0), cycles=2), "linear")},
           }
    if voice != "herald":  # нимб медленно кружит (у Вестника над нимбом — веер лучей, он не вращается)
        amb["halo"] = {"rotation": lin(osc(L, (2, 0, 7 if voice == "silencer" else 5)))}  # п. 4.151: полумесяц и бутоны не по кругу — качается
    for i in range(8):
        if has(f"hem_{i}"):
            amb[f"hem_{i}"] = {"rotation": lin(osc(L, (12, 0, 6), phase=i * 0.15, cycles=2))}
    for i in range(2):
        if has(f"ribbon_{i}"):
            amb[f"ribbon_{i}"] = {"rotation": lin(osc(L, (8, 0, 6), base=(16, 0, 0), phase=i * 0.3, cycles=2))}
    both(osc(L, (0, 6, 2), phase=0.1), "wing", amb, fn=lin)
    both(osc(L, (0, 10, 3), phase=0.25), "wingtip", amb, fn=lin)
    if has("wing2_r"):
        both(osc(L, (0, 8, 2), phase=0.4), "wing2", amb, fn=lin)
    for k in range(7):
        if has(f"ray_{k}"):
            amb[f"ray_{k}"] = {"scale": scl(osc(L, (0.1, 0.25, 0.1), base=(1, 1, 1), phase=k * 0.14, cycles=2))}
    if has("hair_0"):
        amb["hair_0"] = {"rotation": lin(osc(L, (3, 0, 2), base=(4, 0, 0)))}
        amb["hairtip_0"] = {"rotation": lin(osc(L, (6, 0, 3), base=(2, 0, 0), phase=0.15))}
    if has("wreath"):
        amb["wreath"] = {"rotation": lin(osc(L, (0, 4, 0)))}
    if has("strings"):
        amb["strings"] = {"scale": scl(osc(L, (0.15, 0, 0), base=(1, 1, 1), cycles=8), "linear")}
    a["ambient"] = anim(L, amb, True)

    # ---------- idle: парит, мантия колышется, руки держат свой предмет ----------
    b = {"root": {"position": pos(osc(4.0, (0, 0.8, 0), base=(0, -0.8, 0)), "linear")},
         "torso": {"rotation": rot({0: (0, 0, 0), 1: (-2, 0, 1.5), 2: (-3, 0, 0), 3: (-2, 0, -1.5), 4: (0, 0, 0)})},
         "skirt": {"rotation": rot({0: (0, 0, 0), 1: (2, 0, -1.5), 2: (3, 0, 0), 3: (2, 0, 1.5), 4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 2: (-6, 0, 0), 4: (0, 0, 0)})}}
    for name, v in (("arm_r", ar), ("forearm_r", fr), ("hand_r", hr), ("arm_l", al), ("forearm_l", fl), ("hand_l", hl)):
        b[name] = {"rotation": rot({0: v, 2: tuple(x + d for x, d in zip(v, (-3, 0, 2))), 4: v})}
    item = VOICE_ITEM[voice]
    for name, v in item.items():  # предмет держит позу; стяг слегка колышется
        sway = (6, 0, 5) if name == "banner" else (0, 0, 0)
        b[name] = {"rotation": rot({0: v, 2: tuple(x + d for x, d in zip(v, sway)), 4: v})}
    a["idle"] = anim(4.0, b, True)

    def keyed(frames_by_bone, length, easing=None):
        """Действие: кадры рук вокруг позы покоя (t=0 и t=length — поза)."""
        out = {}
        rest = {"arm_r": ar, "forearm_r": fr, "hand_r": hr, "arm_l": al, "forearm_l": fl, "hand_l": hl} | item
        for name, frames in frames_by_bone.items():
            kind = "rotation"
            if isinstance(frames, tuple):
                kind, frames = frames
            if name in rest and kind == "rotation":
                frames = {0: rest[name]} | frames | {length: rest[name]}
            fn = {"rotation": (lambda f: rot(f, easing) if easing else rot(f)), "position": pos, "scale": scl}[kind]
            out.setdefault(name, {})[kind] = fn(frames)
        return out

    # ---------- нота: короткий жест к цели (0.15 с) ----------
    if voice == "silencer":
        note = {"arm_r": {0.15: (-55, 0, 10)}, "forearm_r": {0.15: (-30, 0, 0)}, "hand_r": {0.15: (85, 0, 0)},
                "staff": {0.15: (50, 0, -10)}}  # навершие к цели
    elif voice == "herald":  # раструб на цель
        note = {"arm_r": {0.15: (-60, 0, 6)}, "forearm_r": {0.15: (-20, 0, 0)}, "neck": {0: (0, 0, 0), 0.15: (8, 0, 0), 0.6: (0, 0, 0)},
                "horn": {0.15: (84, -6, 0)}, "banner": {0.15: (-4, 0, -12)}}
    else:
        note = {"arm_r": {0.12: (-40, 0, -14), 0.2: (-26, 0, -4)}, "forearm_r": {0.12: (-60, 30, 0), 0.2: (-44, 16, 0)}}
    a["note"] = anim(0.6, keyed(note, 0.6, "easeOutQuad"))

    # ---------- песнь (0.35 с): волна тишины / вопль / покров ----------
    if voice == "silencer":  # вскинуть посох — и ударить им вниз, крылья распахнуть
        cast = {"arm_r": {0.2: (-150, 0, -15), 0.35: (-40, 0, 12), 0.6: (-30, 0, 10)}, "forearm_r": {0.2: (-10, 0, 0), 0.35: (-30, 0, 0)},
                "hand_r": {0.2: (20, 0, 0), 0.35: (60, 0, 0)}, "arm_l": {0.2: (-40, 0, -60), 0.35: (-10, 0, -40)},
                "staff": {0.2: (144, 0, -18), 0.35: (8, 0, -12), 0.6: (6, 0, -10)},
                "torso": {0: (0, 0, 0), 0.2: (-8, 0, 0), 0.35: (10, 0, 0), 1.0: (0, 0, 0)},
                "wing_r": {0: (0, 0, 0), 0.25: (0, 70, 0), 0.6: (0, 60, 0), 1.0: (0, 0, 0)},
                "wing_l": {0: (0, 0, 0), 0.25: (0, -70, 0), 0.6: (0, -60, 0), 1.0: (0, 0, 0)},
                "wingtip_r": {0: (0, 0, 0), 0.25: (0, 50, 0), 1.0: (0, 0, 0)}, "wingtip_l": {0: (0, 0, 0), 0.25: (0, -50, 0), 1.0: (0, 0, 0)}}
    elif voice == "herald":  # фанфару к губам (мундштук у рта во всех кадрах), откинуться — и вперёд; крылья вверх
        cast = {"arm_r": {0.2: (-65, -30, 10), 0.35: (-80, -30, 10), 0.7: (-75, -30, 10)},
                "forearm_r": {0.2: (-90, 0, 0), 0.35: (-75, 0, 0), 0.7: (-75, 0, 0)}, "hand_r": {0.2: (20, 0, 0), 0.35: (0, 0, 0)},
                "horn": {0.2: (144, -44, 0), 0.35: (132, -52, 0), 0.7: (138, -44, 0)},
                "banner": {0.2: (14, 0, -38), 0.35: (18, 0, -34), 0.7: (10, 0, -32)},
                "arm_l": {0.2: (-80, -30, -10), 0.35: (-80, -30, -6)},
                "forearm_l": {0.2: (-60, 0, 0)},
                "torso": {0: (0, 0, 0), 0.2: (-14, 0, 0), 0.35: (12, 0, 0), 0.7: (8, 0, 0), 1.0: (0, 0, 0)},
                "neck": {0: (0, 0, 0), 0.2: (-12, 0, 0), 0.35: (6, 0, 0), 1.0: (0, 0, 0)},
                "wing_r": {0: (0, 0, 0), 0.35: (0, 25, -20), 0.7: (0, 20, -15), 1.0: (0, 0, 0)},
                "wing_l": {0: (0, 0, 0), 0.35: (0, -25, 20), 0.7: (0, -20, 15), 1.0: (0, 0, 0)}}
    else:  # лиру вверх, правую руку раскрыть, крылья раскрыть
        cast = {"arm_l": {0.25: (-150, 0, 20), 0.6: (-145, 0, 18)}, "forearm_l": {0.25: (-20, 0, 0)},
                "lyre": {0.25: (166, 0, 20), 0.6: (170, 0, 18)},
                "arm_r": {0.25: (-60, 0, 60), 0.6: (-55, 0, 55)}, "forearm_r": {0.25: (-10, 0, 0)},
                "neck": {0: (0, 0, 0), 0.25: (-16, 0, 0), 1.0: (0, 0, 0)},
                "wing_r": {0: (0, 0, 0), 0.3: (0, -30, -10), 0.7: (0, -25, -8), 1.0: (0, 0, 0)},
                "wing_l": {0: (0, 0, 0), 0.3: (0, 30, 10), 0.7: (0, 25, 8), 1.0: (0, 0, 0)}}
    a["cast"] = anim(1.0, keyed(cast, 1.0))

    # ---------- зов: шёпот Вестника, исцеление Целителя, у Глушителя — палец к вуали ----------
    if voice == "herald":
        call = {"arm_l": {0.3: (-110, -40, -10), 0.8: (-105, -40, -10)}, "forearm_l": {0.3: (-70, 0, 0)},
                "neck": {0: (0, 0, 0), 0.3: (10, 18, 0), 0.8: (8, 16, 0), 1.2: (0, 0, 0)},
                "torso": {0: (0, 0, 0), 0.3: (8, 10, 0), 1.2: (0, 0, 0)}}
    elif voice == "healer":
        call = {"arm_r": {0.3: (-78, 0, 30), 0.8: (-76, 0, 27)}, "forearm_r": {0.3: (-14, 0, 0)},
                "neck": {0: (0, 0, 0), 0.3: (6, 0, 0), 1.2: (0, 0, 0)}}
    else:
        call = {"arm_l": {0.3: (-60, -10, -10), 0.8: (-60, -10, -10)}, "forearm_l": {0.3: (-110, 0, 0)},
                "neck": {0: (0, 0, 0), 0.3: (10, 0, 0), 1.2: (0, 0, 0)}}
    a["call"] = anim(1.2, keyed(call, 1.2))

    # ---------- хорал: руки к своду, крылья во всю ширь, голову запрокинуть (кольца — с 0.55 с) ----------
    chorus = {"arm_r": {0.4: (-160, 0, -30), 1.2: (-155, 0, -34)}, "arm_l": {0.4: (-160, 0, 30), 1.2: (-155, 0, 34)},
              "forearm_r": {0.4: (-10, 0, 0)}, "forearm_l": {0.4: (-10, 0, 0)},
              "neck": {0: (0, 0, 0), 0.4: (-24, 0, 0), 1.2: (-20, 0, 0), 1.6: (0, 0, 0)},
              "torso": {0: (0, 0, 0), 0.4: (-8, 0, 0), 1.6: (0, 0, 0)},
              "root": ("position", {0: (0, 0, 0), 0.4: (0, -2.5, 0), 1.2: (0, -2.2, 0), 1.6: (0, 0, 0)}),
              "halo": ("scale", {0: (1, 1, 1), 0.55: (1.35, 1.35, 1.35), 1.2: (1.25, 1.25, 1.25), 1.6: (1, 1, 1)})}
    chorus |= {"silencer": {"staff": {0.4: (136, 0, -22), 1.2: (128, 0, -34)}},
               "herald": {"horn": {0.4: (118, 16, 0), 1.2: (110, 38, 0)}, "banner": {0.4: (56, 0, 58), 1.2: (56, 0, 82)}},
               "healer": {"lyre": {0.4: (178, 0, 16), 1.2: (168, 0, 20)}}}[voice]
    spread = 60 if voice != "silencer" else 95
    chorus["wing_r"] = {0: (0, 0, 0), 0.45: (0, spread if voice == "silencer" else 30, -12), 1.2: (0, spread * 0.9 if voice == "silencer" else 26, -10),
                        1.6: (0, 0, 0)}
    chorus["wing_l"] = {t: (x, -y, -z) for t, (x, y, z) in chorus["wing_r"].items()}
    a["chorus"] = anim(1.6, keyed(chorus, 1.6))

    # ---------- встать вновь (Хор подхватил голос) ----------
    rise_item = {"silencer": {"staff": {0.3: (142, 0, -24)}}, "herald": {"horn": {0.3: (132, 14, 0)}, "banner": {0.3: (56, 0, 52)}},
                 "healer": {"lyre": {0.3: (190, 0, 18)}}}[voice]
    a["rise"] = anim(0.8, keyed({"root": ("scale", {0: (0.3, 1.6, 0.3), 0.35: (1.15, 0.9, 1.15), 0.6: (0.97, 1.03, 0.97), 0.8: (1, 1, 1)}),
                                 "arm_r": {0.3: (-150, 0, -30)}, "arm_l": {0.3: (-150, 0, 30)},
                                 "neck": {0: (-30, 0, 0), 0.4: (-10, 0, 0), 0.8: (0, 0, 0)}} | rise_item, 0.8))

    def mirror_wings(d):
        """Левое крыло — зеркало правого (y и z с обратным знаком)."""
        for side in ("wing", "wingtip"):
            if f"{side}_r" in d:
                d[f"{side}_l"] = {t: (x, -y, -z) for t, (x, y, z) in d[f"{side}_r"].items()}
        return d

    # ---------- п. 4.95: веер нот — жест к цели с размахом, крылья распахнуть (ноты летят на 0.3 с) ----------
    if voice == "silencer":
        volley = {"arm_r": {0.12: (-50, -25, 10), 0.3: (-58, 20, 10), 0.55: (-55, 14, 10)}, "forearm_r": {0.12: (-30, 0, 0), 0.55: (-30, 0, 0)},
                  "hand_r": {0.12: (85, 0, 0), 0.55: (85, 0, 0)}, "staff": {0.12: (50, 0, -10), 0.55: (50, 0, -10)}}
    elif voice == "herald":
        volley = {"arm_r": {0.12: (-55, -22, 6), 0.3: (-62, 18, 6), 0.55: (-60, 10, 6)}, "forearm_r": {0.12: (-20, 0, 0), 0.55: (-20, 0, 0)},
                  "horn": {0.12: (84, -6, 0), 0.55: (84, -6, 0)}, "banner": {0.12: (-4, 0, -12), 0.55: (-4, 0, -12)}}
    else:  # бьёт по струнам дважды
        volley = {"arm_r": {0.12: (-40, 0, -14), 0.3: (-26, 0, -4), 0.42: (-40, 0, -14), 0.55: (-26, 0, -4)},
                  "forearm_r": {0.12: (-60, 30, 0), 0.3: (-44, 16, 0), 0.42: (-60, 30, 0), 0.55: (-44, 16, 0)}}
    volley |= {"torso": {0: (0, 0, 0), 0.12: (-4, 10, 0), 0.3: (8, -12, 0), 0.9: (0, 0, 0)},
               "neck": {0: (0, 0, 0), 0.12: (-6, 0, 0), 0.3: (8, 0, 0), 0.9: (0, 0, 0)},
               "wing_r": {0: (0, 0, 0), 0.3: (0, 45 if voice == "silencer" else -30 if voice == "healer" else 28, -10), 0.9: (0, 0, 0)}}
    if voice == "herald":
        volley["wing_r"] = {0: (0, 0, 0), 0.3: (0, 28, -20), 0.9: (0, 0, 0)}
    a["volley"] = anim(0.9, keyed(mirror_wings(volley), 0.9))

    # ---------- п. 4.95: особая песнь голоса ----------
    if voice == "silencer":  # столпы тишины: посох вскинут и держит (метки дрожат) — на 1.5 с удар посохом вниз, столпы падают
        song = {"arm_r": {0.35: (-150, 0, -15), 1.3: (-155, 0, -12), 1.5: (-40, 0, 12), 1.75: (-30, 0, 10)},
                "forearm_r": {0.35: (-10, 0, 0), 1.3: (-10, 0, 0), 1.5: (-30, 0, 0)}, "hand_r": {0.35: (20, 0, 0), 1.3: (20, 0, 0), 1.5: (60, 0, 0)},
                "staff": {0.35: (144, 0, -18), 1.3: (146, 0, -16), 1.5: (8, 0, -12), 1.75: (6, 0, -10)},
                "arm_l": {0.35: (-40, 0, -60), 1.3: (-48, 0, -64), 1.5: (-10, 0, -40)}, "forearm_l": {0.35: (-20, 0, 0), 1.5: (-30, 0, 0)},
                "torso": {0: (0, 0, 0), 0.35: (-10, 0, 0), 1.3: (-14, 0, 0), 1.5: (12, 0, 0), 2.0: (0, 0, 0)},
                "neck": {0: (0, 0, 0), 0.35: (-14, 0, 0), 1.3: (-18, 0, 0), 1.5: (10, 0, 0), 2.0: (0, 0, 0)},
                "root": ("position", {0: (0, 0, 0), 0.35: (0, 3, 0), 1.3: (0, 3.5, 0), 1.5: (0, -1.5, 0), 2.0: (0, 0, 0)}),
                "halo": ("scale", {0: (1, 1, 1), 1.3: (1.3, 1.3, 1.3), 1.5: (0.9, 0.9, 0.9), 2.0: (1, 1, 1)}),
                "wing_r": {0: (0, 0, 0), 0.4: (0, 85, 0), 1.3: (0, 92, 0), 1.5: (0, 40, -10), 2.0: (0, 0, 0)},
                "wingtip_r": {0: (0, 0, 0), 0.4: (0, 50, 0), 1.3: (0, 55, 0), 1.5: (0, 10, 0), 2.0: (0, 0, 0)}}
        length = 2.0
    elif voice == "herald":  # фанфара: мундштук у губ, вдох — откинуться, крылья вверх; на 2.0 с — удар вперёд
        song = {"arm_r": {0.4: (-65, -30, 10), 1.9: (-62, -30, 10), 2.05: (-80, -30, 10), 2.5: (-75, -30, 10)},
                "forearm_r": {0.4: (-90, 0, 0), 1.9: (-90, 0, 0), 2.05: (-75, 0, 0), 2.5: (-75, 0, 0)},
                "hand_r": {0.4: (20, 0, 0), 1.9: (20, 0, 0), 2.05: (0, 0, 0), 2.5: (0, 0, 0)},
                "horn": {0.4: (144, -44, 0), 1.9: (144, -44, 0), 2.05: (132, -52, 0), 2.5: (138, -44, 0)},
                "banner": {0.4: (14, 0, -38), 1.9: (16, 0, -40), 2.05: (18, 0, -34), 2.5: (10, 0, -32)},
                "arm_l": {0.4: (-80, -30, -10), 2.05: (-80, -30, -6), 2.5: (-80, -30, -6)}, "forearm_l": {0.4: (-60, 0, 0), 2.5: (-60, 0, 0)},
                "torso": {0: (0, 0, 0), 0.4: (-10, 0, 0), 1.9: (-24, 0, 0), 2.05: (16, 0, 0), 2.5: (10, 0, 0), 2.8: (0, 0, 0)},
                "neck": {0: (0, 0, 0), 0.4: (-10, 0, 0), 1.9: (-14, 0, 0), 2.05: (6, 0, 0), 2.8: (0, 0, 0)},
                "root": ("position", {0: (0, 0, 0), 1.9: (0, 2.5, -1.5), 2.05: (0, -0.5, 1.5), 2.8: (0, 0, 0)}),
                "wing_r": {0: (0, 0, 0), 0.5: (0, 30, -25), 1.9: (0, 45, -35), 2.05: (0, -10, 10), 2.5: (0, 0, 5), 2.8: (0, 0, 0)}}
        for k in range(7):
            if has(f"ray_{k}"):
                song[f"ray_{k}"] = ("scale", {0: (1, 1, 1), 1.9: (1.1, 1.3, 1.1), 2.05: (1.3, 1.8, 1.3), 2.8: (1, 1, 1)})
        length = 2.8
    else:  # цветущие круги: лира вверх, правая ладонь от плеча вниз к полу — на 0.6 с круги расцветают
        song = {"arm_l": {0.3: (-150, 0, 20), 1.2: (-145, 0, 18)}, "forearm_l": {0.3: (-20, 0, 0), 1.2: (-20, 0, 0)},
                "lyre": {0.3: (166, 0, 20), 1.2: (170, 0, 18)},
                "arm_r": {0.3: (-60, 0, 55), 0.6: (-20, 0, 40), 1.2: (-24, 0, 42)}, "forearm_r": {0.3: (-10, 0, 0), 1.2: (-10, 0, 0)},
                "torso": {0: (0, 0, 0), 0.3: (-6, 0, 0), 0.6: (10, 0, 0), 1.6: (0, 0, 0)},
                "neck": {0: (0, 0, 0), 0.3: (-12, 0, 0), 0.6: (14, 0, 0), 1.6: (0, 0, 0)},
                "root": ("position", {0: (0, 0, 0), 0.6: (0, -2, 0), 1.6: (0, 0, 0)}),
                "wing_r": {0: (0, 0, 0), 0.35: (0, -35, -12), 1.2: (0, -30, -10), 1.6: (0, 0, 0)}}
        length = 1.6
    a["song"] = anim(length, keyed(mirror_wings(song), length))

    # ---------- п. 4.97: Безмолвный колокол — тянуться к своду всё выше (руки и предмет — как в хорале), на 2.5 с
    # (удар колокола — BossMath.TOLL_WARN) уронить руки, нырнуть вниз и распахнуть крылья ----------
    toll = {k: v for k, v in chorus.items() if k not in ("root", "halo", "neck", "torso", "wing_r", "wing_l")}
    for name, frames in list(toll.items()):  # кадры хорала 0.4 → 0.7, 1.2 → 1.8: тянется дольше
        toll[name] = {({0.4: 0.8, 1.2: 2.35}.get(t, t)): v for t, v in frames.items()}
    rest = {"arm_r": ar, "forearm_r": fr, "hand_r": hr, "arm_l": al, "forearm_l": fl, "hand_l": hl} | item
    for name in list(toll):  # руки и предмет падают в покой за четверть секунды
        if name in rest:
            toll[name][2.5] = rest[name]
    toll |= {"neck": {0: (0, 0, 0), 0.8: (-26, 0, 0), 2.35: (-30, 0, 0), 2.5: (12, 0, 0), 3.0: (0, 0, 0)},
             "torso": {0: (0, 0, 0), 0.8: (-10, 0, 0), 2.35: (-12, 0, 0), 2.5: (14, 0, 0), 3.0: (0, 0, 0)},
             "root": ("position", {0: (0, 0, 0), 0.8: (0, 2.5, 0), 2.35: (0, 4.0, 0), 2.5: (0, -2.0, 0), 3.0: (0, 0, 0)}),
             "halo": ("scale", {0: (1, 1, 1), 2.35: (1.4, 1.4, 1.4), 2.5: (0.85, 0.85, 0.85), 3.0: (1, 1, 1)}),
             "wing_r": {0: (0, 0, 0), 0.8: (0, 20, -20), 2.35: (0, 28, -26), 2.5: (0, 80 if voice == "silencer" else 55, 0), 3.0: (0, 0, 0)}}
    a["toll"] = anim(3.0, keyed(mirror_wings(toll), 3.0))

    # ---------- причуда: напев — покачивание, голова набок, рука ведёт мелодию ----------
    hymn = {"neck": {0: (0, 0, 0), 0.7: (-10, 10, 6), 1.4: (-14, 0, 0), 2.1: (-10, -10, -6), 2.8: (0, 0, 0)},
            "torso": {0: (0, 0, 0), 0.7: (0, 8, 2), 2.1: (0, -8, -2), 2.8: (0, 0, 0)}}
    if voice == "healer":
        hymn |= {"arm_r": {0.5: (-34, 0, -14), 1.0: (-26, 0, -4), 1.5: (-34, 0, -14), 2.0: (-26, 0, -4)},
                 "forearm_r": {0.5: (-60, 30, 0), 1.0: (-44, 16, 0), 1.5: (-60, 30, 0), 2.0: (-44, 16, 0)}}
    else:
        hymn |= {"arm_l": {0.7: (-60, 0, -50), 1.4: (-90, 0, -30), 2.1: (-60, 0, -50)}, "forearm_l": {0.7: (-20, 0, 0)}}
    a["hymn"] = anim(2.8, keyed(hymn, 2.8))

    # ---------- вздрогнуть и смерть (растаять столбом света вверх) ----------
    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 0), 0.35: (0, 0, 0)})},
                            "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-12, 0, 0), 0.35: (0, 0, 0)})}})
    a["death"] = anim(1.0, keyed({"neck": {0: (0, 0, 0), 0.35: (-32, 0, 0), 1.0: (-36, 0, 0)},
                                  "root": ("position", {0: (0, 0, 0), 0.35: (0, -3, 0), 1.0: (0, -10, 0)}),
                                  "arm_r": {0.35: (-178, 0, -50), 1.0: (-178, 0, -60)}, "arm_l": {0.35: (-178, 0, 50), 1.0: (-178, 0, 60)}}
                                 | {"silencer": {"staff": {0.35: (170, 0, -34)}},
                                    "herald": {"horn": {0.35: (156, 34, 0)}, "banner": {0.35: (64, 0, 72)}},
                                    "healer": {"lyre": {0.35: (210, 0, 40)}}}[voice], 1.0)
                      | {"root": {"position": pos({0: (0, 0, 0), 0.35: (0, -3, 0), 1.0: (0, -10, 0)}, "easeInQuad"),
                                  "scale": scl({0: (1, 1, 1), 0.35: (1.05, 1.05, 1.05), 1.0: (0.04, 1.7, 0.04)}, "easeInCubic")}},
                      "hold_on_last_frame")
    return a


# --- Ткач Миров ---

# --- Ткач Миров (п. 4.87). Кадры событий (тик сервера − 3)/20: нить — 0.4 с, хлыст — 0.42 с, челнок — 0.3 с,
#     петля — 0.35 с, Основа — 0.4 с, разрыв — 0.5 с. Поднятая рука (x за −110°): наружу у правой — z < 0.
#     Руки никогда не разведены горизонтально в стороны и не перекрещены. ---

WEAVER_REST = {"arm_r": (-14, 0, 10), "forearm_r": (-38, 0, 0), "hand_r": (0, 0, 0), "low_r": (-42, 0, 16), "lhand_r": (40, 0, -14)}


def weaver_anims():
    R = WEAVER_REST

    def rest(name):
        v = R[name[:-2] + "_r"]
        return v if name.endswith("_r") else (v[0], -v[1], -v[2])

    def sym(frames_r):
        """Кадры для правой кости — пара (правая, левая)."""
        return frames_r, mirror(frames_r)

    def keyed(frames, length, easing=None):
        """Действие: у рук кадры вокруг позы покоя (t=0 и t=length — поза); ключ «arm» — обе руки зеркально."""
        out = {}
        if isinstance(frames.get("low"), dict) and "lhand" not in frames:
            # кисть нижней руки гасит 80 % наклона предплечья — веретено остаётся почти отвесным (п. 4.92)
            lh, lo = R["lhand_r"], R["low_r"]
            frames = dict(frames)
            frames["lhand"] = {t: (lh[0] - 0.8 * (q[0] - lo[0]), lh[1], lh[2]) for t, q in frames["low"].items()}
        for name, fr in frames.items():
            kind = "rotation"
            if isinstance(fr, tuple):
                kind, fr = fr
            names = [(name + "_r", fr), (name + "_l", mirror(fr))] if name + "_r" in R else [(name, fr)]
            for n, f in names:
                if kind == "rotation" and n[-2:] in ("_r", "_l") and n[:-2] + "_r" in R:
                    f = {0: rest(n)} | f | {length: rest(n)}
                elif kind == "rotation" and 0 not in f:
                    f = {0: (0, 0, 0)} | f | {length: (0, 0, 0)}
                fn = {"rotation": (lambda q: rot(q, easing) if easing else rot(q)), "position": pos, "scale": scl}[kind]
                out.setdefault(n, {})[kind] = fn(f)
        return out

    a = {}
    # ---------- ambient: кольцо станка, веретёна, нимб, орбита, ядро, нити подола ----------
    L = 8.0
    amb = {"loom_ring": {"rotation": lin({0: (0, 0, 0), L: (0, 0, 360)})},
           "halo": {"rotation": lin(osc(L, (0, 0, 5), cycles=2))},
           "orbit": {"rotation": lin({0: (0, 0, 0), L: (0, -360, 0)}), "position": pos(osc(L, (0, 1.0, 0), cycles=2), "linear")},
           "core": {"scale": scl(osc(L, (0.12, 0.12, 0.12), base=(1, 1, 1), cycles=4), "linear")},
           "fabric": {"rotation": lin(osc(L, (3, 0, 0), cycles=4))},
           "sash_tail": {"rotation": lin(osc(L, (6, 0, 3), base=(2, 0, 0), cycles=4))}}
    for k in range(5):
        amb[f"hspindle_{k}"] = {"rotation": lin(osc(L, (5, 0, 2), phase=k * 0.17, cycles=4))}      # иглы дышат (п. 4.152)
    both({0: (0, 0, 0), L: (0, 1440, 0)}, "spindle", amb, fn=lin)
    for i in range(10):
        # лепестки подола (п. 4.152): по кругу бежит волна — каждый отгибается от тела, кончик запаздывает
        q = math.radians(36 * (i + 0.5) + 90)
        for bone, amp, base, lag in ((f"strand_{i}", 4.5, 3.0, 0.0), (f"strandtip_{i}", 9.0, 5.0, 0.13)):
            f = osc(L, (amp,), base=(base,), phase=-i / 10 + lag, cycles=2)
            amb[bone] = {"rotation": lin({t: (-v[0] * math.cos(q), 0, -v[0] * math.sin(q)) for t, v in f.items()})}
    amb["fabric_1"] = {"rotation": lin(osc(L, (3.5, 0, 0.8), base=(1.5, 0, 0), phase=0.1, cycles=3))}
    amb["fabric_2"] = {"rotation": lin(osc(L, (6.5, 0, 1.4), base=(3, 0, 0), phase=0.28, cycles=3))}
    for i in range(7):
        amb[f"hem_{i}"] = {"rotation": lin(osc(L, (12, 0, 6), phase=i * 0.15, cycles=4))}
    a["ambient"] = anim(L, amb, True)

    # ---------- idle: парит, мантия колышется, руки чуть движутся ----------
    b = {"root": {"position": pos(osc(4.0, (0, 0.8, 0), base=(0, -0.6, 0)), "linear")},
         "torso": {"rotation": rot({0: (0, -3, 0), 2: (2, 3, 0), 4: (0, -3, 0)})},
         "skirt": {"rotation": rot({0: (0, 2, 0), 2: (-2, -2, 0), 4: (0, 2, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 2: (5, 0, 0), 4: (0, 0, 0)})}}
    for name in ("arm", "forearm", "hand", "low", "lhand"):
        v = R[name + "_r"]
        both({0: v, 2: tuple(x + d for x, d in zip(v, (-4, 0, 3))), 4: v}, name, b)
    a["idle"] = anim(4.0, b, True)

    # ---------- нить: руки тянутся вперёд и щиплют нити по очереди ----------
    weave = keyed({"arm": {0.4: (-86, 0, 8), 0.75: (-70, 0, 16), 1.05: (-84, 0, 8)}, "forearm": {0.4: (-22, 0, 0), 0.75: (-42, 0, 0), 1.05: (-24, 0, 0)},
                   "low": {0.4: (-70, 0, 10), 1.05: (-66, 0, 12)}, "neck": {0.4: (12, 0, 0), 1.05: (10, 0, 0)},
                   "torso": {0.4: (6, 0, 0), 1.05: (5, 0, 0)}}, 1.4)
    # левая рука — в противофазе (щиплет, пока правая тянет)
    weave["arm_l"]["rotation"] = rot({0: rest("arm_l"), 0.4: (-70, 0, -16), 0.75: (-86, 0, -8), 1.05: (-72, 0, -16), 1.4: rest("arm_l")})
    a["weave"] = anim(1.4, weave)

    # ---------- хлыст: правая рука вверх (наружу — z < 0) и хлёстко вперёд-вниз ----------
    a["whip"] = anim(0.8, keyed({"arm_r": {0.22: (-150, 0, -12), 0.42: (-50, 0, 8)}, "forearm_r": {0.22: (-50, 0, 0), 0.42: (-6, 0, 0)},
                                 "torso": {0.22: (-4, -18, 0), 0.42: (6, 20, 0)}, "neck": {0.22: (-4, -10, 0), 0.42: (4, 12, 0)}}, 0.8))

    # ---------- челнок: замах из-за головы, бросок вперёд (0.3 с), кисть доводит ----------
    a["throw"] = anim(0.9, keyed({"arm_r": {0.15: (-160, 0, -10), 0.3: (-80, 0, 6), 0.5: (-62, 0, 8)},
                                  "forearm_r": {0.15: (-60, 0, 0), 0.3: (-10, 0, 0), 0.5: (-14, 0, 0)},
                                  "hand_r": {0.15: (-30, 0, 0), 0.3: (30, 0, 0)},
                                  "torso": {0.15: (-6, -14, 0), 0.3: (8, 16, 0)}, "neck": {0.15: (-6, -8, 0), 0.3: (4, 10, 0)}}, 0.9))

    # ---------- петля: ладони вниз, руки вперёд-вниз и врозь — набрасывает петли на пол ----------
    a["snare"] = anim(1.0, keyed({"arm": {0.15: (-62, 0, 6), 0.35: (-40, 0, 24), 0.7: (-38, 0, 22)}, "forearm": {0.15: (-30, 0, 0), 0.35: (-10, 0, 0)},
                                  "hand": {0.35: (30, 0, 0), 0.7: (28, 0, 0)}, "low": {0.15: (-60, 0, 8), 0.35: (-20, 0, 26)},
                                  "neck": {0.35: (16, 0, 0), 0.7: (14, 0, 0)}}, 1.0))

    # ---------- Основа: поклон, все четыре руки проводят вниз по полу ----------
    a["warp"] = anim(1.2, keyed({"arm": {0.2: (-100, 0, 10), 0.4: (-30, 0, 14), 0.9: (-28, 0, 14)}, "forearm": {0.2: (-40, 0, 0), 0.4: (-6, 0, 0)},
                                 "low": {0.2: (-90, 0, 10), 0.4: (-20, 0, 18), 0.9: (-22, 0, 18)},
                                 "torso": {0.4: (14, 0, 0), 0.9: (12, 0, 0)}, "neck": {0.4: (10, 0, 0), 0.9: (8, 0, 0)}}, 1.2))

    # ---------- разрыв: руки вперёд, ладони вместе — и рвёт в стороны и вниз, к полу (не горизонтально: иначе силуэт
    # креста) ----------
    a["rend"] = anim(1.4, keyed({"arm": {0.25: (-80, 0, 4), 0.5: (-56, 30, 16), 1.0: (-54, 28, 16)}, "forearm": {0.25: (-14, 0, 0), 0.5: (-10, 0, 0)},
                                 "low": {0.25: (-60, 0, 8), 0.5: (-38, 24, 20), 1.0: (-36, 22, 20)},
                                 "torso": {0.25: (-6, 0, 0), 0.5: (4, 0, 0)}, "neck": {0.25: (-8, 0, 0), 0.5: (4, 0, 0)}}, 1.4))

    # ---------- рёв (смена фазы): голова назад, руки согнуты «колесом» у пояса, нимб вспыхивает ----------
    roar = keyed({"arm": {0.3: (-30, 0, 34), 1.2: (-28, 0, 32)}, "forearm": {0.3: (-70, 0, 0), 1.2: (-66, 0, 0)},
                  "low": {0.3: (-60, 0, 30), 1.2: (-58, 0, 28)}, "neck": {0.3: (-22, 0, 0), 1.2: (-20, 0, 0)},
                  "torso": {0.3: (-10, 0, 0), 1.2: (-9, 0, 0)}}, 1.6)
    roar["halo"] = {"scale": scl({0: (1, 1, 1), 0.3: (1.25, 1.25, 1.25), 1.2: (1.2, 1.2, 1.2), 1.6: (1, 1, 1)})}
    a["roar"] = anim(1.6, roar)

    # ---------- причуда: наматывает нить — руки сходятся вперёд, веретёна крутятся быстро ----------
    spin = keyed({"arm": {0.5: (-70, 0, 4), 1.5: (-72, 0, 4)}, "forearm": {0.5: (-50, 0, 0), 1.5: (-48, 0, 0)},
                  "low": {0.5: (-72, 0, 4), 1.5: (-70, 0, 4)}, "neck": {0.5: (14, 0, 0), 1.5: (14, 0, 0)}}, 2.0)
    both({0: (0, 0, 0), 2.0: (0, 1440, 0)}, "spindle", spin, fn=lin)
    a["spin"] = anim(2.0, spin)

    # ---------- п. 4.98: прялка — склонился над нитью: правая рука тянется вперёд-вниз вдоль нити, левая выбирает её к
    # груди, нижние с веретёнами опущены к полу и врозь; корпус покачивается в такт; веретёна крутятся вовсю (сервер
    # ведёт взгляд вдоль нити), 1,5 с тления + 3 с круга. Первая версия (обе руки согнуты у груди) от покоя не отличалась.
    # правая — вперёд-вниз и наружу (z < 0): прямо вперёд она с кадра спереди сжималась к животу, и челнок в кисти с
    # золотой манжетой складывался в кинжал с гардой
    reel = keyed({"arm_r": {0.4: (-46, 0, -22), 1.5: (-38, 0, -26), 2.6: (-45, 0, -20), 3.7: (-38, 0, -26), 4.2: (-42, 0, -24)},
                  "forearm_r": {0.4: (-12, 0, 0), 1.5: (-6, 0, 0), 2.6: (-10, 0, 0), 4.2: (-8, 0, 0)},
                  "hand_r": {0.4: (8, 0, 0), 4.2: (6, 0, 0)},
                  "arm_l": {0.4: (-78, 0, -26), 1.5: (-68, 0, -30), 2.6: (-80, 0, -24), 3.7: (-68, 0, -30), 4.2: (-74, 0, -28)},
                  "forearm_l": {0.4: (-62, 0, 0), 1.5: (-74, 0, 0), 2.6: (-60, 0, 0), 3.7: (-74, 0, 0), 4.2: (-66, 0, 0)},
                  "low": {0.4: (-22, 0, -14), 1.5: (-16, 0, -18), 2.6: (-24, 0, -12), 3.7: (-16, 0, -18), 4.2: (-20, 0, -16)},
                  "torso": {0.4: (16, 0, 0), 1.5: (18, 6, 0), 2.6: (16, -6, 0), 3.7: (18, 6, 0), 4.2: (16, 0, 0)},
                  "neck": {0.4: (16, 0, 0), 4.2: (14, 0, 0)},
                  "skirt": {1.5: (0, 8, 0), 2.6: (4, -8, 0), 3.7: (0, 8, 0)}}, 4.5)
    both({0: (0, 0, 0), 4.5: (0, 2880, 0)}, "spindle", reel, fn=lin)
    a["reel"] = anim(4.5, reel)

    # ---------- п. 4.98: полог — все четыре руки вверх и вперёд (держат полотно над ареной), Ткач поднимается; на 3,0 с
    # обрушивает его вниз — поклон, руки к полу, нимб вспыхивает ----------
    canopy = keyed({"arm": {1.0: (-140, 0, -10), 2.6: (-146, 0, -12), 3.0: (-40, 0, 12), 3.2: (-44, 0, 12)},
                    "forearm": {1.0: (-30, 0, 0), 2.6: (-26, 0, 0), 3.0: (-10, 0, 0)},
                    "hand": {1.0: (50, 0, 0), 2.6: (55, 0, 0), 3.0: (20, 0, 0)},
                    "low": {1.0: (-92, 0, 10), 2.6: (-98, 0, 10), 3.0: (-30, 0, 20), 3.2: (-32, 0, 20)},
                    "torso": {1.0: (-3, 0, 0), 2.6: (-4, 0, 0), 3.0: (18, 0, 0), 3.2: (16, 0, 0)},
                    "neck": {1.0: (-5, 0, 0), 2.6: (-6, 0, 0), 3.0: (14, 0, 0)},
                    "root": ("position", {0: (0, 0, 0), 1.0: (0, 2, 0), 2.6: (0, 2.5, 0), 3.0: (0, -0.5, 0), 3.4: (0, 0, 0)})}, 3.4)
    canopy["halo"] = {"scale": scl({0: (1, 1, 1), 2.9: (1, 1, 1), 3.0: (1.3, 1.3, 1.3), 3.4: (1, 1, 1)})}
    a["canopy"] = anim(3.4, canopy)

    # ---------- п. 4.98: иглы — правая верхняя рука к небу (призывает иглы), потом указывает вниз, вперёд — раз, другой;
    # левая у груди, нижние разведены вниз ----------
    a["needles"] = anim(2.0, keyed({"arm_r": {0.3: (-170, 0, -8), 0.7: (-72, 0, 6), 1.0: (-82, 0, 4), 1.3: (-66, 0, 8), 1.7: (-70, 0, 6)},
                                    "hand_r": {0.3: (45, 0, 0), 0.7: (10, 0, 0), 1.7: (8, 0, 0)},
                                    "forearm_r": {0.3: (-6, 0, 0), 0.7: (-12, 0, 0), 1.0: (-20, 0, 0), 1.3: (-10, 0, 0)},
                                    "arm_l": {0.3: (-50, 0, -20), 1.7: (-48, 0, -20)}, "forearm_l": {0.3: (-70, 0, 0), 1.7: (-68, 0, 0)},
                                    "low": {0.3: (-30, 0, 30), 1.7: (-28, 0, 28)},
                                    "neck": {0.3: (-6, 0, 0), 0.7: (10, 0, 0), 1.7: (8, 0, 0)},
                                    "torso": {0.3: (-2, 0, 0), 0.7: (8, 0, 0), 1.7: (6, 0, 0)}}, 2.0))

    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 0), 0.35: (0, 0, 0)})},
                            "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-12, 0, 0), 0.35: (0, 0, 0)})}})

    # ---------- смерть: руки опадают, голова клонится, Ткач поднимается и тает; станок и нимб сжимаются ----------
    b = {"neck": {"rotation": rot({0: (0, 0, 0), 0.5: (24, 0, 0), 1.6: (36, 0, 6)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.5: (10, 0, 0), 1.6: (24, 0, 6)})},
         "root": {"position": pos({0: (0, 0, 0), 0.5: (0, 1, 0), 1.6: (0, 6, 0)}, "easeInQuad")},
         "loom": {"scale": scl({0: (1, 1, 1), 1.6: (0.6, 0.6, 0.6)})}, "halo": {"scale": scl({0: (1, 1, 1), 1.6: (0.4, 0.4, 0.4)})}}
    both({0: R["arm_r"], 0.5: (-6, 0, 6), 1.6: (4, 0, 4)}, "arm", b)
    both({0: R["forearm_r"], 1.6: (-4, 0, 0)}, "forearm", b)
    both({0: R["low_r"], 1.6: (0, 0, 6)}, "low", b)
    a["death"] = anim(1.6, b, "hold_on_last_frame")
    return a


# --- Существа мира (п. 4.75) ---
# Крыло справа (x < 0): z > 0 поднимает кончик; левое — зеркально (both). У ног x > 0 — назад.

def moth_anims():
    a = {"ambient": anim(2.0, {"antenna_r": {"rotation": lin(osc(2.0, (6, 0, 5)))},
                              "antenna_l": {"rotation": lin(osc(2.0, (6, 0, -5), phase=0.3))},
                              "abdomen": {"rotation": lin(osc(2.0, (4, 3, 0), phase=0.2))}}, True)}

    def flap(L, amp, base, tilt, bob):
        b = {"torso": {"rotation": lin(osc(L, (3, 0, 0), base=(tilt, 0, 0), phase=0.25)),
                       "position": pos(osc(L, (0, bob, 0), phase=0.25), "linear")}}
        both(osc(L, (0, 0, amp), base=(0, 0, base)), "wing", b, fn=lin)
        both(osc(L, (0, 0, amp * 0.8), base=(0, 0, base - 4), phase=0.08), "hindwing", b, fn=lin)
        return b
    a["idle"] = anim(0.4, flap(0.4, 30, 18, -14, 0.5), True)
    a["walk"] = anim(0.3, flap(0.3, 38, 16, -4, 0.4), True)
    b = flap(1.2, 60, 14, -10, 0.8)
    b["torso"]["rotation"] = rot({0: (0, 0, 0), 0.3: (-15, 0, 25), 0.6: (-10, 0, -25), 0.9: (-15, 0, 15), 1.2: (0, 0, 0)})
    a["flutter"] = anim(1.2, b)
    a["hurt"] = anim(0.3, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-25, 0, 10), 0.3: (0, 0, 0)}),
                                     "position": pos({0: (0, 0, 0), 0.1: (0, -1, 1), 0.3: (0, 0, 0)})}})
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 1.0: (20, 0, 80)}), "position": pos({0: (0, 0, 0), 1.0: (0, 3, 0)}, "easeInQuad")}}
    both({0: (0, 0, 10), 0.4: (0, 0, 75), 1.0: (0, 0, 85)}, "wing", b)
    both({0: (0, 0, 6), 0.4: (0, 0, 70), 1.0: (0, 0, 80)}, "hindwing", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


def shardback_anims():
    a = {"ambient": anim(4.0, {"tail": {"rotation": lin(osc(4.0, (0, 8, 0), base=(-10, 0, 0)))}}, True)}
    a["idle"] = anim(4.0, {"body": {"position": pos(osc(4.0, (0, 0.25, 0)), "linear")},
                           "neck": {"rotation": lin(osc(4.0, (3, 8, 0), phase=0.2))}}, True)
    b = {"body": {"rotation": lin(osc(1.4, (0, 2, 3), cycles=2)), "position": pos(osc(1.4, (0, 0.3, 0), cycles=2), "linear")},
         "neck": {"rotation": lin(osc(1.4, (4, 0, 0), cycles=2, phase=0.25))}}
    for leg, ph in (("leg_f_r", 0.0), ("leg_h_l", 0.0), ("leg_f_l", 0.5), ("leg_h_r", 0.5)):
        b[leg] = {"rotation": lin(osc(1.4, (20, 0, 0), phase=ph))}
    a["walk"] = anim(1.4, b, True)
    # спрятаться: лапы, голова и хвост уходят в панцирь, панцирь ложится на землю; через 2.6 с — обратно
    hold = lambda v: {0: (0, 0, 0), 0.3: v, 2.6: v, 3.0: (0, 0, 0)}
    b = {"body": {"position": pos(hold((0, 2.2, 0)))}, "neck": {"position": pos(hold((0, 0.5, 4.5))), "rotation": rot(hold((-15, 0, 0)))},
         "tail": {"position": pos(hold((0, 0.5, -3)))}, "druse": {"rotation": rot({0: (0, 0, 0), 0.3: (0, 0, 0), 0.4: (0, 0, 4), 0.5: (0, 0, -3), 0.6: (0, 0, 0), 3.0: (0, 0, 0)})}}
    for leg, side_x in (("leg_f_r", 1.5), ("leg_h_r", 1.5), ("leg_f_l", -1.5), ("leg_h_l", -1.5)):
        b[leg] = {"position": pos(hold((side_x, -4.5, 0)))}
    a["hide"] = anim(3.0, b)
    b = {"body": {"position": pos({0: (0, 0, 0), 0.2: (0, 0, 2), 0.4: (0, 0, -3), 0.8: (0, 0, 0)}),
                  "rotation": rot({0: (0, 0, 0), 0.2: (-4, 0, 0), 0.4: (6, 0, 0), 0.8: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (-10, 0, 0), 0.4: (22, 0, 0), 0.8: (0, 0, 0)})}}
    for leg in ("leg_h_r", "leg_h_l"):
        b[leg] = {"rotation": rot({0: (0, 0, 0), 0.2: (-12, 0, 0), 0.4: (25, 0, 0), 0.8: (0, 0, 0)})}
    a["charge"] = anim(0.8, b)
    a["graze"] = anim(2.4, {"neck": {"rotation": rot({0: (0, 0, 0), 0.4: (32, 0, 0), 2.0: (32, 0, 0), 2.4: (0, 0, 0)})},
                            "jaw": {"rotation": lin({0: (0, 0, 0), 0.6: (0, 0, 0), 0.8: (18, 0, 0), 1.0: (0, 0, 0), 1.2: (18, 0, 0),
                                                     1.4: (0, 0, 0), 1.6: (18, 0, 0), 1.8: (0, 0, 0), 2.4: (0, 0, 0)})}})
    a["shake"] = anim(1.6, {"body": {"rotation": lin({0: (0, 0, 0), 0.2: (0, 0, 7), 0.4: (0, 0, -7), 0.6: (0, 0, 6), 0.8: (0, 0, -6),
                                                      1.0: (0, 0, 4), 1.2: (0, 0, -3), 1.6: (0, 0, 0)})},
                            "druse": {"rotation": lin({0: (0, 0, 0), 0.3: (0, 0, -4), 0.5: (0, 0, 4), 0.7: (0, 0, -3), 0.9: (0, 0, 3), 1.6: (0, 0, 0)})}})
    a["hurt"] = anim(0.35, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-7, 0, 0), 0.35: (0, 0, 0)})},
                            "neck": {"position": pos({0: (0, 0, 0), 0.1: (0, 0, 2), 0.35: (0, 0, 0)})}})
    b = {"body": {"position": pos({0: (0, 0, 0), 1.0: (0, 2.5, 0)}, "easeInQuad"), "rotation": rot({0: (0, 0, 0), 1.0: (0, 0, 12)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 1.0: (35, 0, 0)})}}
    for leg, z in (("leg_f_r", 35), ("leg_h_r", 35), ("leg_f_l", -35), ("leg_h_l", -35)):
        b[leg] = {"rotation": rot({0: (0, 0, 0), 1.0: (0, 0, z)})}
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


def storm_wisp_anims():
    flick = lambda L, ph: scl({round(L * k / 8, 3): ((1, 0.15, 1) if (k + ph) % 3 == 0 else (1, 1.15, 1)) for k in range(9)}, "linear")
    a = {"ambient": anim(4.0, {"ring": {"rotation": lin({0: (0, 0, 0), 4: (0, 360, 0)})},
                              "ring2": {"rotation": lin({0: (0, 0, 0), 4: (0, -360, 0)})},
                              "shards": {"rotation": lin({0: (0, 0, 0), 4: (0, -360, 0)}), "position": pos(osc(4.0, (0, 0.8, 0), cycles=2), "linear")},
                              "bolts": {"scale": flick(4.0, 0)},
                              "cloud": {"scale": scl(osc(4.0, (0.03, 0.03, 0.03), base=(1, 1, 1)), "linear")}}, True)}
    a["idle"] = anim(3.0, {"root": {"position": pos(osc(3.0, (0, 1.0, 0)), "linear")},
                           "core": {"scale": scl(osc(3.0, (0.07, 0.07, 0.07), base=(1, 1, 1), cycles=2), "linear")}}, True)
    a["walk"] = anim(1.5, {"root": {"rotation": rot({0: (12, 0, 0), 0.75: (14, 0, 0), 1.5: (12, 0, 0)}),
                                    "position": pos(osc(1.5, (0, 0.6, 0)), "linear")},
                           "core": {"scale": scl(osc(1.5, (0.05, 0.05, 0.05), base=(1, 1, 1)), "linear")}}, True)
    a["charge"] = anim(1.0, {"core": {"scale": scl({0: (1, 1, 1), 0.3: (1.15, 1.15, 1.15), 0.6: (1.3, 1.25, 1.3), 0.8: (1.45, 1.4, 1.45),
                                                   0.9: (1.35, 1.45, 1.35), 1.0: (1.45, 1.45, 1.45)}, "linear")},
                             "ring": {"rotation": lin({0: (0, 0, 0), 1.0: (0, 720, 0)})},
                             "ring2": {"rotation": lin({0: (0, 0, 0), 1.0: (0, -720, 0)})},
                             "bolts": {"scale": flick(1.0, 1)},
                             "cloud": {"position": pos(osc(1.0, (0.4, 0.2, 0), cycles=6), "linear")}})
    a["zap"] = anim(0.45, {"core": {"scale": scl({0: (1.45, 1.45, 1.45), 0.08: (0.7, 0.7, 0.7), 0.45: (1, 1, 1)})},
                           "root": {"position": pos({0: (0, 0, 0), 0.08: (0, -0.5, 2.5), 0.45: (0, 0, 0)})}})
    a["rumble"] = anim(1.6, {"cloud": {"rotation": lin({0: (0, 0, 0), 0.2: (0, 0, 6), 0.4: (0, 0, -6), 0.6: (0, 0, 5), 0.8: (0, 0, -5),
                                                        1.0: (0, 0, 3), 1.6: (0, 0, 0)}),
                                       "scale": scl({0: (1, 1, 1), 0.5: (1.08, 0.95, 1.08), 1.6: (1, 1, 1)})},
                             "bolts": {"scale": flick(1.6, 2)}})
    a["hurt"] = anim(0.3, {"root": {"position": pos({0: (0, 0, 0), 0.1: (0, -1, 2), 0.3: (0, 0, 0)})},
                           "core": {"scale": scl({0: (1, 1, 1), 0.1: (0.75, 0.75, 0.75), 0.3: (1, 1, 1)})}})
    a["death"] = anim(1.0, {"cloud": {"scale": scl({0: (1, 1, 1), 0.5: (1.5, 1.3, 1.5), 1.0: (0.05, 0.05, 0.05)}, "easeInCubic")},
                            "core": {"scale": scl({0: (1, 1, 1), 0.3: (2.0, 2.0, 2.0), 1.0: (0.05, 0.05, 0.05)}, "easeInCubic")},
                            "ring": {"scale": scl({0: (1, 1, 1), 0.6: (1.6, 1, 1.6), 1.0: (0.05, 0.05, 0.05)})},
                            "ring2": {"scale": scl({0: (1, 1, 1), 0.6: (1.7, 1, 1.7), 1.0: (0.05, 0.05, 0.05)})},
                            "shards": {"scale": scl({0: (1, 1, 1), 1.0: (0.05, 0.05, 0.05)})},
                            "root": {"position": pos({0: (0, 0, 0), 1.0: (0, -4, 0)})}}, "hold_on_last_frame")
    return a


def keeper_anims():
    a = {"ambient": anim(5.0, {"canopy": {"rotation": lin(osc(5.0, (2, 0, 3)))}}, True)}
    b = {"torso": {"rotation": lin(osc(5.0, (1.5, 2, 0)))}, "neck": {"rotation": lin(osc(5.0, (2, 6, 0), phase=0.3))}}
    both(osc(5.0, (2, 0, 1.5), base=(0, 0, 6)), "arm", b, fn=lin)
    both(osc(5.0, (3, 0, 0), base=(-10, 0, 0), phase=0.2), "forearm", b, fn=lin)
    a["idle"] = anim(5.0, b, True)
    b = {"torso": {"rotation": lin(osc(2.0, (2, 4, 3))), "position": pos(osc(2.0, (0, 0.6, 0), cycles=2), "linear")},
         "neck": {"rotation": lin(osc(2.0, (2, -3, -2)))},
         "leg_r": {"rotation": lin(osc(2.0, (22, 0, 0)))}, "leg_l": {"rotation": lin(osc(2.0, (-22, 0, 0)))},
         "shin_r": {"rotation": lin(osc(2.0, (12, 0, 0), base=(12, 0, 0), phase=0.25))},
         "shin_l": {"rotation": lin(osc(2.0, (12, 0, 0), base=(12, 0, 0), phase=0.75))},
         "arm_r": {"rotation": lin(osc(2.0, (-14, 0, 0), base=(0, 0, 6)))}, "arm_l": {"rotation": lin(osc(2.0, (14, 0, 0), base=(0, 0, -6)))}}
    both(osc(2.0, (4, 0, 0), base=(-14, 0, 0), cycles=2), "forearm", b, fn=lin)
    a["walk"] = anim(2.0, b, True)
    # удар обеими руками сверху: замах к 0.5 с, удар — 0.75 с
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.5: (-10, 0, 0), 0.75: (20, 0, 0), 1.1: (16, 0, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-10, 0, 0), 0.75: (8, 0, 0), 1.4: (0, 0, 0)})}}
    both({0: (0, 0, 6), 0.5: (-165, 0, 12), 0.75: (-35, 0, 4), 1.1: (-30, 0, 4), 1.4: (0, 0, 6)}, "arm", b, fn=lambda f: rot(f, "easeInOutBack"))
    both({0: (-10, 0, 0), 0.5: (-20, 0, 0), 0.75: (-5, 0, 0), 1.4: (-10, 0, 0)}, "forearm", b)
    a["slam"] = anim(1.4, b)
    # корни: наклон, ладони в землю (0.6 с), выдернуть
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.4: (28, 0, 0), 0.9: (28, 0, 0), 1.2: (0, 0, 0)})},
         "root": {"position": pos({0: (0, 0, 0), 0.6: (0, 1, 0), 0.9: (0, 1, 0), 1.2: (0, 0, 0)})}}
    both({0: (0, 0, 6), 0.4: (-60, 0, 18), 0.6: (-40, 0, 14), 0.9: (-40, 0, 14), 1.2: (0, 0, 6)}, "arm", b)
    both({0: (-10, 0, 0), 0.4: (-30, 0, 0), 0.6: (-15, 0, 0), 1.2: (-10, 0, 0)}, "forearm", b)
    a["snare"] = anim(1.2, b)
    b = {"root": {"position": pos({0: (0, 0, 0), 0.6: (0, 1.5, 0), 2.4: (0, 1.5, 0), 3.0: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.8: (-6, 0, 0), 2.4: (-6, 0, 0), 3.0: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.8: (-16, 0, 0), 2.4: (-16, 0, 0), 3.0: (0, 0, 0)})}}
    both({0: (0, 0, 6), 0.8: (-20, 0, 30), 2.4: (-22, 0, 32), 3.0: (0, 0, 6)}, "arm", b)
    a["root"] = anim(3.0, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.6: (30, 0, 0), 2.0: (30, 0, 0), 2.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.6: (15, 0, 0), 2.0: (15, 0, 0), 2.6: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: (0, 0, 6), 0.6: (-50, 0, 10), 1.2: (-60, 0, 6), 1.6: (-50, 0, 10), 2.0: (-55, 0, 8), 2.6: (0, 0, 6)})},
         "forearm_r": {"rotation": rot({0: (-10, 0, 0), 0.6: (-25, 0, 0), 2.0: (-25, 0, 0), 2.6: (-10, 0, 0)})}}
    a["tend"] = anim(2.6, b)
    a["hurt"] = anim(0.4, {"torso": {"rotation": rot({0: (0, 0, 0), 0.12: (-8, 0, 0), 0.4: (0, 0, 0)})},
                           "neck": {"rotation": rot({0: (0, 0, 0), 0.12: (-10, 0, 0), 0.4: (0, 0, 0)})}})
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.3: (5, 0, 0), 1.0: (-82, 0, 0)}, "easeInQuad")},
         "canopy": {"rotation": rot({0: (0, 0, 0), 1.0: (-10, 0, 8)})}}
    both({0: (0, 0, 6), 1.0: (-150, 0, 40)}, "arm", b)
    both({0: (0, 0, 0), 1.0: (-20, 0, 0)}, "leg", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


def ray_anims():
    def tail(L, k=1.0):
        return {"tail1": {"rotation": lin(osc(L, (0, 6 * k, 0)))}, "tail2": {"rotation": lin(osc(L, (0, 10 * k, 0), phase=0.15))},
                "tail3": {"rotation": lin(osc(L, (0, 14 * k, 0), phase=0.3))}}
    amb = tail(3.0)
    amb["fin_r"] = {"rotation": lin(osc(3.0, (6, 0, 0), base=(0, -10, 0)))}
    amb["fin_l"] = {"rotation": lin(osc(3.0, (6, 0, 0), base=(0, 10, 0), phase=0.1))}
    a = {"ambient": anim(3.0, amb, True)}

    def wave(L, amps, bob):
        b = {"body": {"position": pos(osc(L, (0, bob, 0), phase=0.5), "linear")}}
        for i, (bone, amp) in enumerate((("wing", amps[0]), ("wing_mid", amps[1]), ("wing_tip", amps[2]))):
            both(osc(L, (0, 0, amp), base=(0, 0, 6 if i == 0 else 3), phase=i * 0.1), bone, b, fn=lin)
        return b
    a["idle"] = anim(3.0, wave(3.0, (8, 12, 16), 0.8), True)
    a["walk"] = anim(1.6, wave(1.6, (18, 24, 30), 1.4), True)
    b = {"body": {"rotation": rot({0: (0, 0, 0), 0.4: (22, 0, 0), 1.2: (22, 0, 0), 1.6: (0, 0, 0)})},
         "tail1": {"rotation": rot({0: (0, 0, 0), 0.4: (-12, 0, 0), 1.2: (-12, 0, 0), 1.6: (0, 0, 0)})}}
    both({0: (0, 0, 2), 0.4: (0, 25, 28), 1.2: (0, 25, 28), 1.6: (0, 0, 2)}, "wing", b)
    both({0: (0, 0, 0), 0.4: (0, 10, 12), 1.2: (0, 10, 12), 1.6: (0, 0, 0)}, "wing_mid", b)
    a["dive"] = anim(1.6, b)
    b = wave(2.4, (14, 18, 22), 0.6)
    b["body"]["rotation"] = rot({0: (0, 0, 0), 0.4: (0, 0, 20), 1.6: (0, 0, 340), 2.4: (0, 0, 360)})
    a["roll"] = anim(2.4, b)
    a["hurt"] = anim(0.35, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-12, 0, 6), 0.35: (0, 0, 0)})}})
    b = {"body": {"rotation": rot({0: (0, 0, 0), 1.0: (15, 0, 200)}, "easeInQuad")},
         "root": {"position": pos({0: (0, 0, 0), 1.0: (0, 6, 0)}, "easeInQuad")}}
    both({0: (0, 0, 2), 1.0: (0, 0, -30)}, "wing", b)
    both({0: (0, 0, 0), 1.0: (0, 0, -25)}, "wing_mid", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# ---------- Обитатели Изнанки (п. 4.101) ----------

def mossback_anims():
    """Мохоспин: уши-листья и хоботок покачиваются всегда; рысь диагональными парами; пасётся, трубит, отряхивается."""
    a = {"ambient": anim(3.0, {
        "ear_r": {"rotation": lin(osc(3.0, (0, 4, 6)))}, "ear_l": {"rotation": lin(osc(3.0, (0, -4, -6), phase=0.2))},
        "trunk1": {"rotation": lin(osc(3.0, (5, 0, 4)))}, "trunk2": {"rotation": lin(osc(3.0, (8, 0, 6), phase=0.15))},
        "tail1": {"rotation": lin(osc(3.0, (3, 10, 0)))}, "tail2": {"rotation": lin(osc(3.0, (4, 14, 0), phase=0.15))},
        "fern_r": {"rotation": lin(osc(3.0, (4, 0, 3), phase=0.1))}, "fern_l": {"rotation": lin(osc(3.0, (4, 0, -3), phase=0.35))},
        "fern_c": {"rotation": lin(osc(3.0, (5, 2, 0), phase=0.6))}}, True)}
    a["idle"] = anim(4.0, {
        "torso": {"position": pos(osc(4.0, (0, 0.25, 0)), "linear"), "rotation": lin(osc(4.0, (0.8, 0, 0)))},
        "neck": {"rotation": lin(osc(4.0, (3, 8, 0), phase=0.1))}}, True)
    swing = {0: (22, 0, 0), 0.6: (-22, 0, 0), 1.2: (22, 0, 0)}
    bend_a = {0: (0, 0, 0), 0.3: (30, 0, 0), 0.6: (0, 0, 0), 1.2: (0, 0, 0)}
    bend_b = {0: (0, 0, 0), 0.6: (0, 0, 0), 0.9: (30, 0, 0), 1.2: (0, 0, 0)}
    a["walk"] = anim(1.2, {
        "leg_f_r": {"rotation": rot(swing)}, "leg_b_l": {"rotation": rot(swing)},
        "leg_f_l": {"rotation": rot(flip_x(swing))}, "leg_b_r": {"rotation": rot(flip_x(swing))},
        "shin_f_r": {"rotation": rot(bend_a)}, "shin_b_l": {"rotation": rot(bend_a)},
        "shin_f_l": {"rotation": rot(bend_b)}, "shin_b_r": {"rotation": rot(bend_b)},
        "torso": {"position": pos(osc(1.2, (0, 0.5, 0), cycles=2), "linear"), "rotation": lin(osc(1.2, (0, 2, 2)))},
        "neck": {"rotation": lin(osc(1.2, (4, 0, 0), phase=0.25, cycles=2))}}, True)
    # пасётся: морда к мху, хоботок срывает и жуёт
    a["graze"] = anim(2.0, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (42, 0, 0), 1.6: (40, 0, 0), 2.0: (0, 0, 0)})},
        "torso": {"rotation": rot({0: (0, 0, 0), 0.4: (5, 0, 0), 1.6: (5, 0, 0), 2.0: (0, 0, 0)})},
        "trunk1": {"rotation": rot({0: (0, 0, 0), 0.5: (-20, 0, 0), 0.8: (10, 0, 0), 1.1: (-15, 0, 0), 1.4: (10, 0, 0), 2.0: (0, 0, 0)})},
        "trunk2": {"rotation": rot({0: (0, 0, 0), 0.5: (30, 0, 0), 0.8: (-10, 0, 0), 1.1: (30, 0, 0), 1.4: (-10, 0, 0), 2.0: (0, 0, 0)})},
        "ear_r": {"rotation": rot({0: (0, 0, 0), 0.4: (0, 15, -10), 1.6: (0, 15, -10), 2.0: (0, 0, 0)})},
        "ear_l": {"rotation": rot({0: (0, 0, 0), 0.4: (0, -15, 10), 1.6: (0, -15, 10), 2.0: (0, 0, 0)})}})
    # трубит: голова вверх, хоботок задран
    a["bellow"] = anim(1.6, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-34, 0, 0), 1.2: (-30, 0, 0), 1.6: (0, 0, 0)})},
        "torso": {"rotation": rot({0: (0, 0, 0), 0.3: (-6, 0, 0), 1.2: (-6, 0, 0), 1.6: (0, 0, 0)})},
        "trunk1": {"rotation": rot({0: (0, 0, 0), 0.3: (-85, 0, 0), 1.2: (-80, 0, 0), 1.6: (0, 0, 0)})},
        "trunk2": {"rotation": rot({0: (0, 0, 0), 0.3: (-45, 0, 0), 0.6: (-30, 0, 0), 0.9: (-50, 0, 0), 1.2: (-40, 0, 0), 1.6: (0, 0, 0)})},
        "ear_r": {"rotation": rot({0: (0, 0, 0), 0.3: (0, 0, -25), 1.2: (0, 0, -22), 1.6: (0, 0, 0)})},
        "ear_l": {"rotation": rot({0: (0, 0, 0), 0.3: (0, 0, 25), 1.2: (0, 0, 22), 1.6: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, 0, 0), 1.2: (-10, 0, 0), 1.6: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.3: (-10, 0, 0), 1.2: (-10, 0, 0), 1.6: (0, 0, 0)})}})
    a["sniff"] = anim(2.2, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (22, -18, 0), 0.9: (25, 16, 0), 1.4: (20, -10, 0), 2.2: (0, 0, 0)})},
        "trunk1": {"rotation": lin(osc(2.2, (-18, 10, 0), cycles=3))}, "trunk2": {"rotation": lin(osc(2.2, (-20, 0, 8), phase=0.2, cycles=3))}})
    # отряхивается: тело качается из стороны в сторону, мох на спине ходит ходуном
    a["shake"] = anim(1.4, {
        "torso": {"rotation": rot({0: (0, 0, 0), 0.15: (0, 0, 9), 0.3: (0, 0, -9), 0.45: (0, 0, 8), 0.6: (0, 0, -8), 0.75: (0, 0, 6),
                                   0.9: (0, 0, -5), 1.05: (0, 0, 3), 1.4: (0, 0, 0)}, "linear")},
        "garden": {"rotation": rot({0: (0, 0, 0), 0.2: (0, 0, 5), 0.35: (0, 0, -5), 0.5: (0, 0, 4), 0.65: (0, 0, -4), 0.8: (0, 0, 2), 1.4: (0, 0, 0)}, "linear")},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.15: (0, 0, -12), 0.3: (0, 0, 12), 0.45: (0, 0, -10), 0.6: (0, 0, 10), 0.9: (0, 0, -4), 1.4: (0, 0, 0)}, "linear")},
        "ear_r": {"rotation": rot({0: (0, 0, 0), 0.2: (0, 0, -30), 0.4: (0, 0, 20), 0.6: (0, 0, -25), 0.9: (0, 0, 10), 1.4: (0, 0, 0)})},
        "ear_l": {"rotation": rot({0: (0, 0, 0), 0.2: (0, 0, 30), 0.4: (0, 0, -20), 0.6: (0, 0, 25), 0.9: (0, 0, -10), 1.4: (0, 0, 0)})}})
    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-5, 0, 5), 0.35: (0, 0, 0)})},
                            "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-15, 0, 0), 0.35: (0, 0, 0)})}})
    b = {"root": {"rotation": rot({0: (0, 0, 0), 1.0: (0, 0, 82)}, "easeInQuad"), "position": pos({0: (0, 0, 0), 1.0: (0, 4, 0)}, "easeInQuad")},
         "neck": {"rotation": rot({0: (0, 0, 0), 1.0: (20, 0, 10)})}}
    for leg in ("leg_f", "leg_b"):
        both({0: (0, 0, 0), 1.0: (-15, 0, 10)}, leg, b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


def stalker_anims():
    """Вуалевый ловчий: вуали и плащ колышутся всегда; крадущийся шаг; крючья накрест; висит вниз головой (корень
    повёрнут на 180° вокруг середины роста — ноги к своду, руки свисают к земле); падает, растворяется."""
    a = {"ambient": anim(3.0, {
        "cape": {"rotation": lin(osc(3.0, (5, 0, 2), base=(4, 0, 0)))},
        "veil_r": {"rotation": lin(osc(3.0, (3, 0, 5), base=(0, 0, 4)))}, "veil_l": {"rotation": lin(osc(3.0, (3, 0, -5), base=(0, 0, -4), phase=0.3))},
        "crest": {"rotation": lin(osc(3.0, (4, 0, 0)))}}, True)}
    b = {"torso": {"rotation": lin(osc(3.2, (2, 0, 1))), "position": pos(osc(3.2, (0, 0.3, 0)), "linear")},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.8: (4, 0, 10), 1.6: (0, 0, 0), 2.4: (4, 0, -8), 3.2: (0, 0, 0)})}}
    both(osc(3.2, (3, 0, 2), base=(-10, 0, 6)), "arm", b, fn=lin)
    both(osc(3.2, (4, 0, 0), base=(-14, 0, 0), phase=0.2), "forearm", b, fn=lin)
    a["idle"] = anim(3.2, b, True)
    b = {"leg_r": {"rotation": rot({0: (26, 0, 0), 0.7: (-26, 0, 0), 1.4: (26, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-26, 0, 0), 0.7: (26, 0, 0), 1.4: (-26, 0, 0)})},
         "shin_r": {"rotation": rot({0: (6, 0, 0), 0.35: (40, 0, 0), 0.7: (6, 0, 0), 1.4: (6, 0, 0)})},
         "shin_l": {"rotation": rot({0: (6, 0, 0), 0.7: (6, 0, 0), 1.05: (40, 0, 0), 1.4: (6, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-30, 0, 8), 0.7: (10, 0, 8), 1.4: (-30, 0, 8)})},
         "arm_l": {"rotation": rot({0: (10, 0, -8), 0.7: (-30, 0, -8), 1.4: (10, 0, -8)})},
         "forearm_r": {"rotation": rot({0: (-25, 0, 0), 0.7: (-8, 0, 0), 1.4: (-25, 0, 0)})},
         "forearm_l": {"rotation": rot({0: (-8, 0, 0), 0.7: (-25, 0, 0), 1.4: (-8, 0, 0)})},
         "torso": {"rotation": rot({0: (6, 5, 3), 0.7: (6, -5, -3), 1.4: (6, 5, 3)}),
                   "position": pos({0: (0, 0, 0), 0.35: (0, 0.8, 0), 0.7: (0, 0, 0), 1.05: (0, 0.8, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (-6, -5, 0), 0.7: (-6, 5, 0), 1.4: (-6, -5, 0)})}}
    a["walk"] = anim(1.4, b, True)
    # удар: правая рука крючьями сверху наискось, за ней левая
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.15: (-6, 20, 0), 0.3: (12, -18, 0), 0.45: (10, 16, 0), 0.7: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-10, 0, 6), 0.15: (-150, 0, 30), 0.3: (-30, 0, -10), 0.7: (-10, 0, 6)}, "easeInOutBack")},
         "forearm_r": {"rotation": rot({0: (-14, 0, 0), 0.15: (-40, 0, 0), 0.3: (-10, 0, 0), 0.7: (-14, 0, 0)})},
         "arm_l": {"rotation": rot({0: (-10, 0, -6), 0.25: (-10, 0, -6), 0.4: (-150, 0, -30), 0.52: (-30, 0, 10), 0.7: (-10, 0, -6)}, "easeInOutBack")},
         "forearm_l": {"rotation": rot({0: (-14, 0, 0), 0.4: (-40, 0, 0), 0.52: (-10, 0, 0), 0.7: (-14, 0, 0)})}}
    a["attack"] = anim(0.7, b)
    # падение с нити: руки над головой, ноги поджаты; у земли — присед
    b = {"arm_r": {"rotation": rot({0: (-170, 0, 20), 0.3: (-150, 0, 40), 0.55: (-40, 0, 30), 0.8: (-10, 0, 6)})},
         "arm_l": {"rotation": rot({0: (-170, 0, -20), 0.3: (-150, 0, -40), 0.55: (-40, 0, -30), 0.8: (-10, 0, -6)})},
         "leg_r": {"rotation": rot({0: (-40, 0, 0), 0.45: (-50, 0, 0), 0.6: (-30, 0, 0), 0.8: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-40, 0, 0), 0.45: (-50, 0, 0), 0.6: (-30, 0, 0), 0.8: (0, 0, 0)})},
         "shin_r": {"rotation": rot({0: (70, 0, 0), 0.6: (60, 0, 0), 0.8: (0, 0, 0)})}, "shin_l": {"rotation": rot({0: (70, 0, 0), 0.6: (60, 0, 0), 0.8: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (-10, 0, 0), 0.5: (20, 0, 0), 0.8: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.55: (0, 4, 0), 0.8: (0, 0, 0)})}}
    a["pounce"] = anim(0.8, b)
    # вуаль: заворачивается в вуали (руки накрест перед собой), растворяется
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (20, 0, 0), 0.7: (20, 0, 0), 0.9: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-10, 0, 6), 0.3: (-70, 30, -45), 0.7: (-70, 30, -45), 0.9: (-10, 0, 6)})},
         "arm_l": {"rotation": rot({0: (-10, 0, -6), 0.3: (-70, -30, 45), 0.7: (-70, -30, 45), 0.9: (-10, 0, -6)})},
         "veil_r": {"rotation": rot({0: (0, 0, 0), 0.3: (0, -40, 0), 0.7: (0, -40, 0), 0.9: (0, 0, 0)})},
         "veil_l": {"rotation": rot({0: (0, 0, 0), 0.3: (0, 40, 0), 0.7: (0, 40, 0), 0.9: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (25, 0, 0), 0.9: (0, 0, 0)})}}
    a["veil"] = anim(0.9, b)
    a["twitch"] = anim(1.2, {"neck": {"rotation": rot({0: (0, 0, 0), 0.1: (0, 0, 28), 0.25: (0, 0, 28), 0.35: (-10, 0, -20), 0.55: (-10, 0, -20),
                                                        0.65: (6, 0, 12), 1.2: (0, 0, 0)}, "linear")},
                             "forearm_r": {"rotation": rot({0: (-14, 0, 0), 0.3: (-45, 0, 0), 0.4: (-14, 0, 0), 1.2: (-14, 0, 0)})}})
    a["listen"] = anim(2.2, {"neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-8, 20, 32), 1.7: (-8, 20, 32), 2.2: (0, 0, 0)})},
                             "torso": {"rotation": rot({0: (0, 0, 0), 0.5: (-4, 0, 0), 1.7: (-4, 0, 0), 2.2: (0, 0, 0)})}})
    # висит: перевернуться к своду, руки свисают к земле (в осях модели — над головой), ноги цепляются
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.6: (0, 0, 180)})},
         "arm_r": {"rotation": rot({0: (0, 0, 0), 0.6: (-168, 0, 8)})}, "arm_l": {"rotation": rot({0: (0, 0, 0), 0.6: (-168, 0, -8)})},
         "forearm_r": {"rotation": rot({0: (0, 0, 0), 0.6: (-10, 0, 0)})}, "forearm_l": {"rotation": rot({0: (0, 0, 0), 0.6: (-10, 0, 0)})},
         "leg_r": {"rotation": rot({0: (0, 0, 0), 0.6: (-20, 0, 6)})}, "leg_l": {"rotation": rot({0: (0, 0, 0), 0.6: (-20, 0, -6)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.6: (40, 0, 0)})}, "shin_l": {"rotation": rot({0: (0, 0, 0), 0.6: (40, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.6: (-28, 0, 0)})}, "torso": {"rotation": rot({0: (0, 0, 0), 0.6: (-12, 0, 0)})}}
    a["hang_in"] = anim(0.6, b)
    b = {"root": {"rotation": lin(osc(3.0, (3, 0, 0), base=(0, 0, 180)))},
         "arm_r": {"rotation": lin(osc(3.0, (4, 0, 3), base=(-168, 0, 8), phase=0.2))},
         "arm_l": {"rotation": lin(osc(3.0, (4, 0, -3), base=(-168, 0, -8), phase=0.45))},
         "forearm_r": {"rotation": lin(osc(3.0, (6, 0, 0), base=(-10, 0, 0), phase=0.3))},
         "forearm_l": {"rotation": lin(osc(3.0, (6, 0, 0), base=(-10, 0, 0), phase=0.55))},
         "leg_r": {"rotation": rot({0: (-20, 0, 6), 3.0: (-20, 0, 6)})}, "leg_l": {"rotation": rot({0: (-20, 0, -6), 3.0: (-20, 0, -6)})},
         "shin_r": {"rotation": rot({0: (40, 0, 0), 3.0: (40, 0, 0)})}, "shin_l": {"rotation": rot({0: (40, 0, 0), 3.0: (40, 0, 0)})},
         "neck": {"rotation": rot({0: (-28, 0, 0), 1.0: (-28, 0, 14), 2.0: (-28, 0, -14), 3.0: (-28, 0, 0)})},
         "torso": {"rotation": rot({0: (-12, 0, 0), 3.0: (-12, 0, 0)})}}
    a["hang"] = anim(3.0, b, True)
    a["hurt"] = anim(0.3, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 6), 0.3: (0, 0, 0)})},
                           "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-16, 0, 0), 0.3: (0, 0, 0)})}})
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 1.0: (70, 0, 10)}, "easeInQuad")},
         "root": {"position": pos({0: (0, 0, 0), 1.0: (0, 9, 0)}, "easeInQuad")}}
    both({0: (0, 0, 0), 1.0: (-80, 0, 30)}, "arm", b)
    both({0: (0, 0, 0), 1.0: (-70, 0, 10)}, "leg", b)
    both({0: (0, 0, 0), 1.0: (110, 0, 0)}, "shin", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


PRISM_CHAINS = [(20, 10), (85, 14), (150, 8), (215, 12), (275, 9), (330, 16)]  # (угол, наклон) — как в GenArt prism_parts


def prism_anims():
    """Призмовая медуза: колокол «дышит» (сжимается и раскрывается), подвески звенят вразнобой, кристалл кружит."""
    def chains(L, amp, flare=0.0, phase0=0.0):
        b = {}
        for i, (deg, tilt) in enumerate(PRISM_CHAINS):
            s, c = math.sin(math.radians(deg)), math.cos(math.radians(deg))
            base = (-flare * s, 0, flare * c)
            b[f"chain{i}"] = {"rotation": lin(osc(L, (amp * c, 0, amp * s), base=base, phase=phase0 + i * 0.17))}
            b[f"chain{i}b"] = {"rotation": lin(osc(L, (amp * 1.4 * c, 0, amp * 1.4 * s), phase=phase0 + i * 0.17 + 0.12))}
        return b
    amb = chains(3.6, 5)
    amb["gem"] = {"rotation": lin({0: (0, 0, 0), 4.0: (0, 360, 0)}), "position": pos(osc(4.0, (0, 0.6, 0)), "linear")}
    for i in range(4):
        amb[f"ribbon{i}"] = {"rotation": lin(osc(4.0, (6, 0, 4), phase=i * 0.25))}
    # подвески chain4/chain5 короче — у chain5 нет нижнего звена
    a = {"ambient": anim(4.0, {k: v for k, v in amb.items() if k != "chain5b"}, True)}

    def breathe(L, sx, sy, bob):
        return {"body": {"scale": scl({0: (1, 1, 1), L * 0.3: (sx, sy, sx), L * 0.6: (1.0, 1.0, 1.0), L: (1, 1, 1)}),
                         "position": pos({0: (0, 0, 0), L * 0.3: (0, bob, 0), L * 0.8: (0, -bob * 0.4, 0), L: (0, 0, 0)})}}
    a["idle"] = anim(2.0, breathe(2.0, 1.06, 0.92, 0.3), True)
    a["walk"] = anim(2.0, breathe(2.0, 1.12, 0.84, 0.6), True)
    b = {"body": {"scale": scl({0: (1, 1, 1), 0.3: (0.9, 1.1, 0.9), 1.0: (0.88, 1.12, 0.88), 1.2: (1, 1, 1)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.6: (1.35, 1.35, 1.35), 1.0: (1.5, 1.5, 1.5), 1.2: (1, 1, 1)})},
         "gem": {"rotation": lin({0: (0, 0, 0), 1.2: (0, 720, 0)})}}
    b.update({k: {"rotation": rot({0: (0, 0, 0), 0.4: v, 1.0: v, 1.2: (0, 0, 0)})}
              for k, v in ((f"chain{i}", (-18 * math.sin(math.radians(d)), 0, 18 * math.cos(math.radians(d)))) for i, (d, _) in enumerate(PRISM_CHAINS))})
    a["charge"] = anim(1.2, b)
    a["shoot"] = anim(0.5, {"body": {"scale": scl({0: (1, 1, 1), 0.1: (1.18, 0.82, 1.18), 0.5: (1, 1, 1)}),
                                     "position": pos({0: (0, 0, 0), 0.1: (0, -1.5, 0), 0.5: (0, 0, 0)})},
                            "core": {"scale": scl({0: (1.4, 1.4, 1.4), 0.1: (0.8, 0.8, 0.8), 0.5: (1, 1, 1)})}})
    b = {"body": {"scale": scl({0: (1, 1, 1), 0.5: (0.74, 1.2, 0.74), 0.6: (1.38, 0.7, 1.38), 0.8: (0.95, 1.05, 0.95), 1.0: (1, 1, 1)})},
         "core": {"scale": scl({0: (1, 1, 1), 0.5: (1.5, 1.5, 1.5), 0.6: (0.8, 0.8, 0.8), 1.0: (1, 1, 1)})}}
    b.update({k: {"rotation": rot({0: (0, 0, 0), 0.5: (0, 0, 0), 0.62: v, 1.0: (0, 0, 0)})}
              for k, v in ((f"chain{i}", (-40 * math.sin(math.radians(d)), 0, 40 * math.cos(math.radians(d)))) for i, (d, _) in enumerate(PRISM_CHAINS))})
    a["pulse"] = anim(1.0, b)
    b = {}
    for i, (d, _) in enumerate(PRISM_CHAINS):
        t0 = 0.15 + i * 0.2
        s, c = math.sin(math.radians(d)), math.cos(math.radians(d))
        b[f"chain{i}"] = {"rotation": rot({0: (0, 0, 0), t0: (0, 0, 0), t0 + 0.1: (-22 * s, 0, 22 * c), t0 + 0.35: (8 * s, 0, -8 * c), t0 + 0.6: (0, 0, 0),
                                          1.8: (0, 0, 0)})}
    a["chime"] = anim(1.8, b)
    a["spin"] = anim(2.4, {"body": {"rotation": rot({0: (0, 0, 0), 2.4: (0, 360, 0)})}})
    a["hurt"] = anim(0.3, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-10, 0, 8), 0.3: (0, 0, 0)}),
                                    "scale": scl({0: (1, 1, 1), 0.1: (0.92, 1.06, 0.92), 0.3: (1, 1, 1)})}})
    a["death"] = anim(1.0, {"body": {"rotation": rot({0: (0, 0, 0), 1.0: (50, 40, 20)}, "easeInQuad"),
                                     "scale": scl({0: (1, 1, 1), 0.3: (1.2, 0.8, 1.2), 1.0: (0.4, 0.4, 0.4)})},
                            "root": {"position": pos({0: (0, 0, 0), 1.0: (0, 10, 0)}, "easeInQuad")}}, "hold_on_last_frame")
    return a


def revenant_anims():
    """Пепельный ревенант — павший рыцарь: глаза в щели забрала мерцают, плащ живёт всегда; меч в стойке — вперёд
    и вверх; рубит сверху (ключ 0.75 с), щит при этом выставлен перед собой; сметает вбок (ключ 0.45 с); рассыпается
    грудой доспеха и встаёт с рёвом — глаза вспыхивают (п. 4.104: plume — глаза, не пламя; вспышка не шире щели)."""
    a = {"ambient": anim(1.2, {
        "plume": {"scale": scl(osc(1.2, (0.06, 0.18, 0.06), base=(1, 1, 1), cycles=2), "linear")},
        "cape": {"rotation": lin(osc(1.2 * 3, (4, 0, 2), base=(5, 0, 0)))}}, True)}
    stance_r = {"arm_r": (-22, 0, 6), "forearm_r": (-28, 0, 0), "sword": (0, 0, 0)}
    b = {"torso": {"position": pos(osc(3.0, (0, 0.3, 0)), "linear"), "rotation": lin(osc(3.0, (1.2, 0, 0)))},
         "neck": {"rotation": lin(osc(3.0, (2, 6, 0), phase=0.2))},
         "arm_r": {"rotation": lin(osc(3.0, (2, 0, 1), base=stance_r["arm_r"]))},
         "forearm_r": {"rotation": lin(osc(3.0, (2, 0, 0), base=stance_r["forearm_r"], phase=0.2))},
         "arm_l": {"rotation": lin(osc(3.0, (2, 0, 1), base=(-6, 0, -5), phase=0.4))},
         "forearm_l": {"rotation": lin(osc(3.0, (2, 0, 0), base=(-12, 0, 0), phase=0.5))}}
    a["idle"] = anim(3.0, b, True)
    b = {"leg_r": {"rotation": rot({0: (22, 0, 0), 0.7: (-22, 0, 0), 1.4: (22, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-22, 0, 0), 0.7: (22, 0, 0), 1.4: (-22, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), 0.35: (30, 0, 0), 0.7: (2, 0, 0), 1.4: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (2, 0, 0), 0.7: (0, 0, 0), 1.05: (30, 0, 0), 1.4: (2, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-26, 0, 6), 0.7: (-16, 0, 6), 1.4: (-26, 0, 6)})},
         "forearm_r": {"rotation": rot({0: (-28, 0, 0), 1.4: (-28, 0, 0)})},
         "arm_l": {"rotation": rot({0: (16, 0, -5), 0.7: (-18, 0, -5), 1.4: (16, 0, -5)})},
         "forearm_l": {"rotation": rot({0: (-10, 0, 0), 0.7: (-24, 0, 0), 1.4: (-10, 0, 0)})},
         "torso": {"rotation": rot({0: (4, 4, 2), 0.7: (4, -4, -2), 1.4: (4, 4, 2)}),
                   "position": pos({0: (0, 0, 0), 0.35: (0, 0.9, 0), 0.7: (0, 0, 0), 1.05: (0, 0.9, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (-3, -4, 0), 0.7: (-3, 4, 0), 1.4: (-3, -4, 0)})}}
    a["walk"] = anim(1.4, b, True)
    # рубит сверху: меч за голову (к 0.5 с), удар о землю (0.75 с), выдох; левая рука помогает
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, -8, 0), 0.75: (26, 4, 0), 1.15: (22, 0, 0), 1.6: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), 0.5: (0, 0, 0), 0.75: (0, 2.2, 0), 1.15: (0, 2, 0), 1.6: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-22, 0, 6), 0.5: (-172, 0, 4), 0.75: (-58, 0, 2), 1.15: (-55, 0, 2), 1.6: (-22, 0, 6)}, "easeInOutBack")},
         "forearm_r": {"rotation": rot({0: (-28, 0, 0), 0.5: (-30, 0, 0), 0.75: (-8, 0, 0), 1.6: (-28, 0, 0)})},
         "sword": {"rotation": rot({0: (0, 0, 0), 0.5: (-10, 0, 0), 0.75: (70, 0, 0), 1.15: (70, 0, 0), 1.6: (0, 0, 0)})},
         "arm_l": {"rotation": rot({0: (-6, 0, -5), 0.5: (-48, 0, -8), 0.75: (-36, 0, -6), 1.15: (-34, 0, -6), 1.6: (-6, 0, -5)})},
         "forearm_l": {"rotation": rot({0: (-12, 0, 0), 0.5: (-46, 0, 0), 0.75: (-34, 0, 0), 1.15: (-32, 0, 0), 1.6: (-12, 0, 0)})},
         "leg_r": {"rotation": rot({0: (0, 0, 0), 0.75: (16, 0, 0), 1.15: (16, 0, 0), 1.6: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (0, 0, 0), 0.75: (-26, 0, 0), 1.15: (-26, 0, 0), 1.6: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (0, 0, 0), 0.75: (30, 0, 0), 1.15: (30, 0, 0), 1.6: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-10, 0, 0), 0.75: (12, 0, 0), 1.6: (0, 0, 0)})}}
    a["cleave"] = anim(1.6, b)
    # сметает: клинок продолжает руку (меч +80 к кисти), замах вправо-назад (0.3 с), взмах через себя (0.45 с), доводка
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (4, -42, 0), 0.45: (8, 38, 0), 0.7: (6, 46, 0), 1.1: (0, 0, 0)})},
         "arm_r": {"rotation": rot({0: (-22, 0, 6), 0.3: (-70, 0, 40), 0.45: (-75, 0, -10), 0.7: (-60, 0, -25), 1.1: (-22, 0, 6)})},
         "forearm_r": {"rotation": rot({0: (-28, 0, 0), 0.3: (-10, 0, 0), 0.45: (-6, 0, 0), 0.7: (-10, 0, 0), 1.1: (-28, 0, 0)})},
         "sword": {"rotation": rot({0: (0, 0, 0), 0.3: (80, 0, 0), 0.45: (80, 0, 0), 0.7: (72, 0, 0), 1.1: (0, 0, 0)})},
         "arm_l": {"rotation": rot({0: (-6, 0, -5), 0.3: (-30, 0, -40), 0.45: (-20, 0, -20), 1.1: (-6, 0, -5)})},
         "leg_r": {"rotation": rot({0: (0, 0, 0), 0.45: (-14, 0, 6), 0.7: (-14, 0, 6), 1.1: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (0, 0, 0), 0.45: (14, 0, -6), 0.7: (14, 0, -6), 1.1: (0, 0, 0)})}}
    a["sweep"] = anim(1.1, b)
    # рассыпается: колени подламываются, тело заваливается вперёд, руки на землю, пламя гаснет
    pile = {"root": (0, 11, 0), "torso": (64, 0, 6), "leg": (-84, 0, 10), "shin": (118, 0, 0), "arm": (-70, 0, 26), "forearm": (-30, 0, 0),
            "neck": (30, 0, 18), "sword": (40, 0, 0)}

    def pile_bones(t_in):
        b = {"root": {"position": pos({0: (0, 0, 0), t_in: pile["root"]} if t_in else {0: pile["root"], 2.0: pile["root"]}, "easeInQuad")},
             "torso": {"rotation": rot({0: (0, 0, 0), t_in: pile["torso"]} if t_in else osc(2.0, (1.5, 0, 0), base=pile["torso"]), "easeInQuad")},
             "neck": {"rotation": rot({0: (0, 0, 0), t_in: pile["neck"]} if t_in else {0: pile["neck"], 2.0: pile["neck"]})},
             "sword": {"rotation": rot({0: (0, 0, 0), t_in: pile["sword"]} if t_in else {0: pile["sword"], 2.0: pile["sword"]})},
             "plume": {"scale": scl({0: (1, 1, 1), t_in: (0.25, 0.2, 0.25)} if t_in else osc(2.0, (0.08, 0.1, 0.08), base=(0.25, 0.25, 0.25)))}}
        for name in ("leg", "shin", "arm", "forearm"):
            f = pile[name]
            both({0: (0, 0, 0), t_in: f} if t_in else {0: f, 2.0: f}, name, b)
        return b
    a["ash_in"] = anim(1.0, pile_bones(1.0))
    a["ash"] = anim(2.0, pile_bones(0), True)
    # встаёт из пепла: из груды — рывком вверх, руки в стороны, рёв
    b = {"root": {"position": pos({0: pile["root"], 0.6: (0, 3, 0), 0.9: (0, -1, 0), 1.2: (0, 0, 0)})},
         "torso": {"rotation": rot({0: pile["torso"], 0.6: (20, 0, 0), 0.9: (-18, 0, 0), 1.3: (-14, 0, 0), 1.8: (0, 0, 0)})},
         "neck": {"rotation": rot({0: pile["neck"], 0.6: (10, 0, 0), 0.9: (-30, 0, 0), 1.3: (-28, 0, 0), 1.8: (0, 0, 0)})},
         "plume": {"scale": scl({0: (0.25, 0.2, 0.25), 0.9: (1.5, 1.8, 1.5), 1.3: (1.3, 1.5, 1.3), 1.8: (1, 1, 1)})}}
    both({0: pile["leg"], 0.6: (-30, 0, 4), 0.9: (0, 0, 0), 1.8: (0, 0, 0)}, "leg", b)
    both({0: pile["shin"], 0.6: (50, 0, 0), 0.9: (0, 0, 0), 1.8: (0, 0, 0)}, "shin", b)
    both({0: pile["arm"], 0.6: (-40, 0, 20), 0.9: (-60, 0, 70), 1.3: (-60, 0, 66), 1.8: (-20, 0, 6)}, "arm", b)
    both({0: pile["forearm"], 0.9: (-10, 0, 0), 1.8: (-25, 0, 0)}, "forearm", b)
    a["reform"] = anim(1.8, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.4: (-16, 0, 0), 1.0: (-14, 0, 0), 1.4: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (-30, 0, 0), 1.0: (-28, 0, 0), 1.4: (0, 0, 0)})},
         "plume": {"scale": scl({0: (1, 1, 1), 0.4: (1.45, 1.8, 1.45), 1.0: (1.35, 1.6, 1.35), 1.4: (1, 1, 1)})}}
    both({0: (-14, 0, 6), 0.4: (-50, 0, 60), 1.0: (-50, 0, 58), 1.4: (-14, 0, 6)}, "arm", b)
    a["roar"] = anim(1.4, b)
    a["flare"] = anim(2.0, {"plume": {"scale": scl({0: (1, 1, 1), 0.5: (1.45, 1.8, 1.45), 1.4: (1.4, 1.7, 1.4), 2.0: (1, 1, 1)})},
                            "torso": {"rotation": rot({0: (0, 0, 0), 0.5: (-8, 0, 0), 1.4: (-8, 0, 0), 2.0: (0, 0, 0)})},
                            "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-12, 0, 0), 1.4: (-12, 0, 0), 2.0: (0, 0, 0)})}})
    # салют: клинок отвесно перед забралом, потом вниз к земле
    a["salute"] = anim(2.4, {"arm_r": {"rotation": rot({0: (-22, 0, 6), 0.5: (-58, 0, -18), 1.4: (-58, 0, -18), 1.9: (-12, 0, 8), 2.4: (-22, 0, 6)})},
                             "forearm_r": {"rotation": rot({0: (-28, 0, 0), 0.5: (-72, 0, 0), 1.4: (-72, 0, 0), 1.9: (-10, 0, 0), 2.4: (-28, 0, 0)})},
                             "sword": {"rotation": rot({0: (0, 0, 0), 0.5: (40, 0, 0), 1.4: (40, 0, 0), 1.9: (80, 0, 0), 2.4: (0, 0, 0)})},
                             "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (8, 0, 0), 1.4: (8, 0, 0), 2.4: (0, 0, 0)})}})
    a["hurt"] = anim(0.3, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-7, 0, 4), 0.3: (0, 0, 0)})},
                           "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-12, 0, 0), 0.3: (0, 0, 0)})}})
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.3: (6, 0, 0), 1.0: (-84, 0, 0)}, "easeInQuad")},
         "plume": {"scale": scl({0: (1, 1, 1), 1.0: (0.1, 0.1, 0.1)})}}
    both({0: (0, 0, 0), 1.0: (-120, 0, 40)}, "arm", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    # огонь у ворота (п. 4.101) живёт вместе с гривой: где грива гаснет или вспыхивает — и он
    for v in a.values():
        bones = v["bones"]
        if "plume" in bones and "scale" in bones["plume"] and "collar" not in bones:
            bones["collar"] = {"scale": bones["plume"]["scale"]}
    return a


def lurker_anims():
    """Тинник: приманка покачивается, глаза водят; ползёт прыжками; язык (ключ 0.35 с), укус (0.25 с), плевок
    (0.3 с); зарывается (корень уходит на 12 пикселей вниз — торчат глаза и приманка) и выныривает."""
    amb = {"lure": {"rotation": lin(osc(3.0, (6, 0, 4)))}, "lure2": {"rotation": lin(osc(3.0, (8, 0, 0), phase=0.2))},
           "bulb": {"rotation": lin(osc(3.0, (14, 0, 8), phase=0.35))}}
    both(osc(3.0, (0, 8, 0), phase=0.1), "eye", amb, fn=lin)
    a = {"ambient": anim(3.0, amb, True)}
    a["idle"] = anim(2.6, {"body": {"scale": scl(osc(2.6, (0.03, -0.03, 0.03), base=(1, 1, 1)), "linear")},
                           "jaw": {"rotation": lin(osc(2.6, (2, 0, 0), base=(1, 0, 0)))}}, True)
    b = {"body": {"position": pos({0: (0, 0, 0), 0.225: (0, -1.5, 0), 0.45: (0, 0, 0), 0.675: (0, -1.5, 0), 0.9: (0, 0, 0)}),
                  "scale": scl({0: (1.04, 0.96, 1.04), 0.225: (0.97, 1.04, 0.97), 0.45: (1.04, 0.96, 1.04), 0.675: (0.97, 1.04, 0.97), 0.9: (1.04, 0.96, 1.04)})},
         "leg_f_r": {"rotation": rot({0: (20, 0, 0), 0.45: (-20, 0, 0), 0.9: (20, 0, 0)})},
         "leg_f_l": {"rotation": rot({0: (-20, 0, 0), 0.45: (20, 0, 0), 0.9: (-20, 0, 0)})},
         "leg_b_r": {"rotation": rot({0: (-15, 0, 0), 0.45: (25, 0, 0), 0.9: (-15, 0, 0)})},
         "leg_b_l": {"rotation": rot({0: (25, 0, 0), 0.45: (-15, 0, 0), 0.9: (25, 0, 0)})}}
    a["walk"] = anim(0.9, b, True)
    a["tongue"] = anim(0.9, {
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.22: (42, 0, 0), 0.6: (40, 0, 0), 0.8: (0, 0, 0)})},
        "tongue": {"scale": scl({0: (1, 1, 1), 0.25: (1, 1, 1), 0.35: (1.2, 1.2, 14), 0.5: (1.1, 1.1, 10), 0.7: (1, 1, 1)}, "easeOutQuad"),
                   "position": pos({0: (0, 0, 0), 0.25: (0, 1.0, 0), 0.7: (0, 0, 0)})},
        "body": {"rotation": rot({0: (0, 0, 0), 0.25: (-8, 0, 0), 0.35: (6, 0, 0), 0.7: (0, 0, 0)}),
                 "position": pos({0: (0, 0, 0), 0.25: (0, 0, 1), 0.35: (0, 0, -2), 0.7: (0, 0, 0)})}})
    a["bite"] = anim(0.6, {
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.12: (52, 0, 0), 0.25: (0, 0, 0), 0.6: (0, 0, 0)}, "easeInQuad")},
        "body": {"rotation": rot({0: (0, 0, 0), 0.12: (-12, 0, 0), 0.25: (10, 0, 0), 0.6: (0, 0, 0)}),
                 "position": pos({0: (0, 0, 0), 0.12: (0, 0, 1), 0.25: (0, 0.5, -3.5), 0.6: (0, 0, 0)})}})
    a["spit"] = anim(0.8, {
        "body": {"scale": scl({0: (1, 1, 1), 0.2: (1.1, 1.12, 1.1), 0.3: (0.94, 0.9, 1.08), 0.6: (1, 1, 1)}),
                 "rotation": rot({0: (0, 0, 0), 0.2: (-10, 0, 0), 0.3: (8, 0, 0), 0.6: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.2: (10, 0, 0), 0.3: (38, 0, 0), 0.55: (0, 0, 0)})}})
    a["emerge"] = anim(0.7, {
        "root": {"position": pos({0: (0, 12, 0), 0.3: (0, -2.5, 0), 0.5: (0, 0.5, 0), 0.7: (0, 0, 0)})},
        "body": {"scale": scl({0: (1.2, 0.8, 1.2), 0.3: (0.9, 1.15, 0.9), 0.5: (1.06, 0.95, 1.06), 0.7: (1, 1, 1)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.3: (30, 0, 0), 0.6: (0, 0, 0)})}})
    a["croak"] = anim(1.6, {
        "body": {"scale": scl({0: (1, 1, 1), 0.3: (1.08, 1.06, 1.08), 0.5: (1, 1, 1), 0.8: (1.08, 1.06, 1.08), 1.0: (1, 1, 1)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.3: (12, 0, 0), 0.5: (0, 0, 0), 0.8: (12, 0, 0), 1.0: (0, 0, 0)})},
        "lure": {"rotation": rot({0: (0, 0, 0), 0.3: (-12, 0, 0), 1.0: (6, 0, 0), 1.6: (0, 0, 0)})}})
    a["blink"] = anim(0.6, {e: {"scale": scl({0: (1, 1, 1), 0.15: (1.1, 0.12, 1.1), 0.3: (1, 1, 1), 0.6: (1, 1, 1)})} for e in ("eye_r", "eye_l")})
    a["submerged_in"] = anim(0.8, {
        "root": {"position": pos({0: (0, 0, 0), 0.2: (0, -1, 0), 0.8: (0, 12, 0)}, "easeInQuad")},
        "body": {"scale": scl({0: (1, 1, 1), 0.2: (0.95, 1.08, 0.95), 0.8: (1.15, 0.85, 1.15)})}})
    sub = {"root": {"position": pos({0: (0, 12, 0), 3.0: (0, 12, 0)})},
           "body": {"scale": scl(osc(3.0, (0.03, 0.02, 0.03), base=(1.15, 0.85, 1.15)), "linear")}}
    a["submerged"] = anim(3.0, sub, True)
    a["hurt"] = anim(0.3, {"body": {"scale": scl({0: (1, 1, 1), 0.1: (1.12, 0.86, 1.12), 0.3: (1, 1, 1)}),
                                    "rotation": rot({0: (0, 0, 0), 0.1: (-8, 0, 5), 0.3: (0, 0, 0)})}})
    a["death"] = anim(1.0, {"body": {"scale": scl({0: (1, 1, 1), 0.3: (1.2, 0.85, 1.2), 1.0: (1.5, 0.3, 1.5)}, "easeInQuad")},
                            "jaw": {"rotation": rot({0: (0, 0, 0), 1.0: (30, 0, 0)})},
                            "root": {"position": pos({0: (0, 0, 0), 1.0: (0, 2, 0)})}}, "hold_on_last_frame")
    return a


# ---------- Звери дальних земель (п. 4.102) ----------

def _quad_walk(L, legs, swing, bend, a=None):
    """Шаг четвероногого диагональными парами: legs — (имя передней, имя задней); bend — сгиб голени на подъёме."""
    a = a if a is not None else {}
    sw = {0: (swing, 0, 0), L / 2: (-swing, 0, 0), L: (swing, 0, 0)}
    up_a = {0: (0, 0, 0), L / 4: (bend, 0, 0), L / 2: (0, 0, 0), L: (0, 0, 0)}
    up_b = {0: (0, 0, 0), L / 2: (0, 0, 0), 3 * L / 4: (bend, 0, 0), L: (0, 0, 0)}
    f, b = legs
    a[f"leg_{f}_r"] = {"rotation": rot(sw)}
    a[f"leg_{b}_l"] = {"rotation": rot(sw)}
    a[f"leg_{f}_l"] = {"rotation": rot(flip_x(sw))}
    a[f"leg_{b}_r"] = {"rotation": rot(flip_x(sw))}
    a[f"shin_{f}_r"] = {"rotation": rot(up_a)}
    a[f"shin_{b}_l"] = {"rotation": rot(up_a)}
    a[f"shin_{f}_l"] = {"rotation": rot(up_b)}
    a[f"shin_{b}_r"] = {"rotation": rot(up_b)}
    return a


def _death_tip(a, lift, legs=("leg_f", "leg_b")):
    """Заваливается на бок; lift — половина ширины тела: вокруг неё туша ложится на землю."""
    b = {"root": {"rotation": rot({0: (0, 0, 0), 1.0: (0, 0, 84)}, "easeInQuad"), "position": pos({0: (0, 0, 0), 1.0: (0, -lift, 0)}, "easeInQuad")}}
    for leg in legs:
        both({0: (0, 0, 0), 1.0: (-18, 0, 8)}, leg, b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")


def bruin_anims():
    """Медовик: челюсть жуёт; тяжёлый шаг вразвалку; встаёт на дыбы (тело — от бёдер), лапа с размаху, ком мёда из-за
    головы, набег на улей (на дыбах, лапой по сотам, слизывает), лакомится сидя, чешется, принюхивается."""
    a = {"ambient": anim(3.0, {"jaw": {"rotation": lin(osc(3.0, (2.5, 0, 0), base=(1.5, 0, 0), cycles=2))}}, True)}
    a["idle"] = anim(4.0, {"body": {"position": pos(osc(4.0, (0, 0.25, 0)), "linear"), "rotation": lin(osc(4.0, (0.8, 0, 0)))},
                           "neck": {"rotation": lin(osc(4.0, (3, 7, 0), phase=0.1))}}, True)
    w = _quad_walk(1.4, ("f", "b"), 20, 24)
    w["body"] = {"rotation": lin(osc(1.4, (0, 3, 3))), "position": pos(osc(1.4, (0, 0.4, 0), cycles=2), "linear")}
    w["neck"] = {"rotation": lin(osc(1.4, (4, -4, 0), phase=0.2, cycles=2))}
    a["walk"] = anim(1.4, w, True)
    # на дыбы с рёвом: тело −55° от бёдер, передние лапы вперёд-вверх когтями, пасть настежь, голова трясётся
    a["roar"] = anim(1.5, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.4: (-55, 0, 0), 1.1: (-52, 0, 0), 1.5: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (28, 0, 0), 0.6: (32, 6, 0), 0.8: (30, -6, 0), 1.0: (32, 4, 0), 1.5: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.35: (38, 0, 0), 1.1: (36, 0, 0), 1.5: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.4: (-40, 0, 18), 1.1: (-44, 0, 22), 1.5: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.4: (-40, 0, -18), 1.1: (-44, 0, -22), 1.5: (0, 0, 0)})},
        "shin_f_r": {"rotation": rot({0: (0, 0, 0), 0.4: (-30, 0, 0), 1.1: (-30, 0, 0), 1.5: (0, 0, 0)})},
        "shin_f_l": {"rotation": rot({0: (0, 0, 0), 0.4: (-30, 0, 0), 1.1: (-30, 0, 0), 1.5: (0, 0, 0)})},
        "leg_b_r": {"rotation": rot({0: (0, 0, 0), 0.4: (-12, 0, 0), 1.1: (-12, 0, 0), 1.5: (0, 0, 0)})},
        "leg_b_l": {"rotation": rot({0: (0, 0, 0), 0.4: (-12, 0, 0), 1.1: (-12, 0, 0), 1.5: (0, 0, 0)})}})
    # лапа с размаху: правая взмывает вверх и рушится наискось
    a["swipe"] = anim(0.6, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.2: (-14, 8, 0), 0.36: (6, -10, 0), 0.6: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.2: (-95, 0, 20), 0.36: (10, 0, -12), 0.6: (0, 0, 0)})},
        "shin_f_r": {"rotation": rot({0: (0, 0, 0), 0.2: (-20, 0, 0), 0.36: (0, 0, 0), 0.6: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (-10, -10, 0), 0.36: (12, 14, 0), 0.6: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.2: (24, 0, 0), 0.45: (10, 0, 0), 0.6: (0, 0, 0)})}})
    # ком мёда: зачерпнул лапой, привстал, бросок из-за головы на 0,6 с
    a["throw"] = anim(1.1, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.25: (10, 0, 0), 0.5: (-34, -8, 0), 0.62: (-8, 10, 0), 1.1: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.25: (34, 0, -6), 0.5: (-160, 0, 14), 0.62: (-40, 0, -6), 0.8: (-10, 0, 0), 1.1: (0, 0, 0)})},
        "shin_f_r": {"rotation": rot({0: (0, 0, 0), 0.25: (-30, 0, 0), 0.5: (-40, 0, 0), 0.62: (0, 0, 0), 1.1: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.25: (18, 0, 0), 0.5: (-6, 8, 0), 0.62: (14, -8, 0), 1.1: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 0.5: (20, 0, 0), 0.7: (26, 0, 0), 1.1: (0, 0, 0)})}})
    # набег: на дыбы у улья, три удара лапой по сотам, слизывает мёд, опускается
    a["raid"] = anim(2.5, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.5: (-62, 0, 0), 1.5: (-60, 0, 0), 2.1: (-58, 0, 0), 2.5: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.5: (-100, 0, 12), 0.7: (-60, 0, 4), 0.9: (-110, 0, 14), 1.1: (-60, 0, 4), 1.3: (-105, 0, 12),
                                     1.5: (-50, 0, 0), 2.1: (-40, 0, -10), 2.5: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.5: (-60, 0, -14), 1.5: (-55, 0, -12), 2.1: (-40, 0, 10), 2.5: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (30, 0, 0), 1.5: (34, 0, 0), 1.8: (46, 0, 0), 2.1: (44, 0, 0), 2.5: (0, 0, 0)})},
        "jaw": {"rotation": rot({0: (0, 0, 0), 1.5: (0, 0, 0), 1.65: (22, 0, 0), 1.8: (6, 0, 0), 1.95: (22, 0, 0), 2.1: (4, 0, 0), 2.5: (0, 0, 0)})},
        "leg_b_r": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, 0, 0), 2.1: (-14, 0, 0), 2.5: (0, 0, 0)})},
        "leg_b_l": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, 0, 0), 2.1: (-14, 0, 0), 2.5: (0, 0, 0)})}})
    # лакомится: сел (тело назад на бёдра), лапы к морде, жуёт
    a["feast"] = anim(2.5, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.4: (-40, 0, 0), 2.1: (-40, 0, 0), 2.5: (0, 0, 0)})},
        "leg_b_r": {"rotation": rot({0: (0, 0, 0), 0.4: (-60, 0, 10), 2.1: (-60, 0, 10), 2.5: (0, 0, 0)})},
        "leg_b_l": {"rotation": rot({0: (0, 0, 0), 0.4: (-60, 0, -10), 2.1: (-60, 0, -10), 2.5: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.4: (-50, -20, -16), 2.1: (-52, -20, -16), 2.5: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.4: (-50, 20, 16), 2.1: (-52, 20, 16), 2.5: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (32, 0, 0), 2.1: (30, 0, 0), 2.5: (0, 0, 0)})},
        "jaw": {"rotation": lin({0: (0, 0, 0), 0.4: (0, 0, 0), 0.6: (18, 0, 0), 0.8: (2, 0, 0), 1.0: (18, 0, 0), 1.2: (2, 0, 0), 1.4: (18, 0, 0),
                                 1.6: (2, 0, 0), 1.8: (18, 0, 0), 2.0: (2, 0, 0), 2.5: (0, 0, 0)})}})
    a["scratch"] = anim(2.0, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.3: (0, 0, 9), 1.7: (0, 0, 9), 2.0: (0, 0, 0)})},
        "leg_b_r": {"rotation": lin({0: (0, 0, 0), 0.3: (-50, 0, 14), 0.45: (-30, 0, 14), 0.6: (-55, 0, 14), 0.75: (-30, 0, 14), 0.9: (-55, 0, 14),
                                     1.05: (-30, 0, 14), 1.2: (-55, 0, 14), 1.35: (-30, 0, 14), 1.7: (-40, 0, 10), 2.0: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (6, 20, -16), 1.7: (6, 20, -16), 2.0: (0, 0, 0)})}})
    a["sniff"] = anim(1.8, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (22, -16, 0), 0.9: (24, 14, 0), 1.3: (18, -6, 0), 1.8: (0, 0, 0)})},
        "jaw": {"rotation": lin(osc(1.8, (4, 0, 0), base=(2, 0, 0), cycles=4))}})
    a["hurt"] = anim(0.35, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-6, 0, 5), 0.35: (0, 0, 0)})},
                            "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-14, 0, 0), 0.35: (0, 0, 0)})}})
    _death_tip(a, 9.2)
    return a


def scarab_anims():
    """Солнечный скарабей: усики шевелятся всегда; шаг тройками ног, шар катится (оборот за два шага); раскрывает
    надкрылья и крылья со вспышкой; рывок рогом; тычок рогом; чистит рог; вздрагивает надкрыльями. Сон и гибель — в plus_dung."""
    a = {"ambient": anim(2.5, {"antenna_r": {"rotation": lin(osc(2.5, (8, 10, 0)))}, "antenna_l": {"rotation": lin(osc(2.5, (8, -10, 0), phase=0.3))}}, True)}
    a["idle"] = anim(3.0, {"body": {"position": pos(osc(3.0, (0, 0.12, 0)), "linear")}, "neck": {"rotation": lin(osc(3.0, (2, 6, 0)))}}, True)
    L = 1.6
    w = {"ball": {"rotation": lin({0: (0, 0, 0), L: (360, 0, 0)})},
         "body": {"position": pos(osc(L, (0, 0.2, 0), cycles=4), "linear"), "rotation": lin(osc(L, (0, 0, 2), cycles=2))}}
    for name, ph in (("leg_f", 0.0), ("leg_m", 0.5), ("leg_b", 0.0)):
        for s, flip in (("r", 0.0), ("l", 0.5)):
            p = (ph + flip) % 1.0
            w[f"{name}_{s}"] = {"rotation": lin(osc(L, (0, 22 if s == "r" else -22, 0), phase=p, cycles=2))}
            w[f"{name}_tip_{s}"] = {"rotation": lin(osc(L, (0, 0, 10 if s == "r" else -10), phase=p + 0.25, cycles=2))}
    a["walk"] = anim(L, w, True)
    # вспышка: перед задран, надкрылья вверх и в стороны, крылья раскрываются; пик на 0,7 с
    fl = {"body": {"rotation": rot({0: (0, 0, 0), 0.5: (-16, 0, 0), 1.1: (-16, 0, 0), 1.5: (0, 0, 0)})},
          "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-22, 0, 0), 1.1: (-22, 0, 0), 1.5: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.45: (0, -28, 70), 1.1: (0, -30, 72), 1.5: (0, 0, 0)}, "elytron", fl)
    both({0: (0, 0, 0), 0.5: (0, -40, 50), 0.65: (0, -44, 30), 0.8: (0, -40, 55), 1.1: (0, -40, 50), 1.5: (0, 0, 0)}, "wing", fl)
    both({0: (0, 0, 0), 0.5: (0, 0, 14), 1.1: (0, 0, 14), 1.5: (0, 0, 0)}, "leg_f", fl)
    a["flare"] = anim(1.5, fl)
    # рывок: замах — голова вниз, задние ноги роют; бросок — ноги мельтешат, рог вперёд
    r = {"neck": {"rotation": rot({0: (0, 0, 0), 0.3: (24, 0, 0), 1.3: (22, 0, 0), 1.5: (0, 0, 0)})},
         "body": {"rotation": rot({0: (0, 0, 0), 0.3: (8, 0, 0), 1.3: (8, 0, 0), 1.5: (0, 0, 0)})}}
    for name, ph in (("leg_f", 0.0), ("leg_m", 0.5), ("leg_b", 0.25)):
        r[f"{name}_r"] = {"rotation": lin({**{round(0.05 * k, 2): (0, (14 if k % 2 else -14) * (1 if name == "leg_b" else 0.3), 0) for k in range(0, 14)},
                                           **{round(0.7 + 0.08 * k, 2): (0, 26 if (k + int(ph * 2)) % 2 else -26, 0) for k in range(0, 10)}, 1.5: (0, 0, 0)})}
        r[f"{name}_l"] = {"rotation": lin({**{round(0.05 * k, 2): (0, (-14 if k % 2 else 14) * (1 if name == "leg_b" else 0.3), 0) for k in range(0, 14)},
                                           **{round(0.7 + 0.08 * k, 2): (0, -26 if (k + int(ph * 2)) % 2 else 26, 0) for k in range(0, 10)}, 1.5: (0, 0, 0)})}
    a["ram"] = anim(1.5, r)
    a["jab"] = anim(0.5, {"neck": {"rotation": rot({0: (0, 0, 0), 0.12: (18, 0, 0), 0.25: (-30, 0, 0), 0.5: (0, 0, 0)})},
                          "body": {"rotation": rot({0: (0, 0, 0), 0.25: (-6, 0, 0), 0.5: (0, 0, 0)})}})
    po = {"neck": {"rotation": rot({0: (0, 0, 0), 0.3: (16, 0, 0), 1.7: (16, 0, 0), 2.0: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.3: (0, -40, -30), 0.5: (0, -55, -20), 0.7: (0, -40, -30), 0.9: (0, -55, -20), 1.1: (0, -40, -30), 1.3: (0, -55, -20),
          1.7: (0, -40, -30), 2.0: (0, 0, 0)}, "leg_f", po)
    a["polish"] = anim(2.0, po)
    wg = {"body": {"rotation": lin(osc(1.2, (0, 0, 3), cycles=3))}}
    both({0: (0, 0, 0), 0.2: (0, -6, 16), 0.4: (0, 0, 0), 0.6: (0, -6, 16), 0.8: (0, 0, 0), 1.2: (0, 0, 0)}, "elytron", wg)
    a["wiggle"] = anim(1.2, wg)
    a["hurt"] = anim(0.3, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-8, 0, 6), 0.3: (0, 0, 0)})}})
    return a


def stag_anims():
    """Инеевый олень: уши и хвостик дёргаются всегда; рысь диагональными парами; иней — вдох с поднятой головой и выдох
    вперёд; рывок рогами (замах — голова вниз, копыто роет); подброс рогами; трубит; бьёт копытом."""
    a = {"ambient": anim(3.0, {"ear_r": {"rotation": rot({0: (0, 0, 0), 0.4: (0, 0, 14), 0.6: (0, 0, 0), 3.0: (0, 0, 0)})},
                               "ear_l": {"rotation": rot({0: (0, 0, 0), 1.6: (0, 0, 0), 1.8: (0, 0, -14), 2.0: (0, 0, 0), 3.0: (0, 0, 0)})},
                               "tail": {"rotation": rot({0: (0, 0, 0), 2.2: (0, 0, 0), 2.35: (-30, 0, 0), 2.5: (0, 0, 0), 3.0: (0, 0, 0)})}}, True)}
    a["idle"] = anim(4.0, {"body": {"position": pos(osc(4.0, (0, 0.2, 0)), "linear")},
                           "neck": {"rotation": lin(osc(4.0, (2, 6, 0), phase=0.1))}}, True)
    w = _quad_walk(1.0, ("f", "b"), 22, 30)
    w["body"] = {"position": pos(osc(1.0, (0, 0.35, 0), cycles=2), "linear")}
    w["neck"] = {"rotation": lin(osc(1.0, (3, 0, 0), phase=0.25, cycles=2))}
    a["walk"] = anim(1.0, w, True)
    a["breath"] = anim(1.8, {
        "neck": {"rotation": rot({0: (0, 0, 0), 0.45: (-30, 0, 0), 0.6: (6, 0, 0), 1.4: (8, 0, 0), 1.8: (0, 0, 0)})},
        "skull": {"rotation": rot({0: (0, 0, 0), 0.45: (-16, 0, 0), 0.6: (-26, 0, 0), 1.0: (-24, -6, 0), 1.4: (-24, 6, 0), 1.8: (0, 0, 0)})},
        "body": {"position": pos({0: (0, 0, 0), 0.45: (0, 0.6, 0), 0.6: (0, -0.2, 0), 1.8: (0, 0, 0)}),
                 "rotation": rot({0: (0, 0, 0), 0.45: (-4, 0, 0), 0.6: (3, 0, 0), 1.4: (3, 0, 0), 1.8: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.6: (-10, 0, 4), 1.4: (-10, 0, 4), 1.8: (0, 0, 0)})},
        "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.6: (-10, 0, -4), 1.4: (-10, 0, -4), 1.8: (0, 0, 0)})}})
    rm = {"neck": {"rotation": rot({0: (0, 0, 0), 0.35: (44, 0, 0), 1.1: (42, 0, 0), 1.3: (0, 0, 0)})},
          "skull": {"rotation": rot({0: (0, 0, 0), 0.35: (26, 0, 0), 1.1: (26, 0, 0), 1.3: (0, 0, 0)})},
          "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.15: (-30, 0, 0), 0.28: (14, 0, 0), 0.42: (-30, 0, 0), 0.55: (14, 0, 0),
                                       0.62: (30, 0, 0), 0.72: (-30, 0, 0), 0.82: (30, 0, 0), 0.92: (-30, 0, 0), 1.02: (30, 0, 0), 1.3: (0, 0, 0)})},
          "leg_f_l": {"rotation": rot({0: (0, 0, 0), 0.62: (-30, 0, 0), 0.72: (30, 0, 0), 0.82: (-30, 0, 0), 0.92: (30, 0, 0), 1.02: (-30, 0, 0), 1.3: (0, 0, 0)})},
          "leg_b_r": {"rotation": rot({0: (0, 0, 0), 0.62: (-26, 0, 0), 0.72: (26, 0, 0), 0.82: (-26, 0, 0), 0.92: (26, 0, 0), 1.02: (-26, 0, 0), 1.3: (0, 0, 0)})},
          "leg_b_l": {"rotation": rot({0: (0, 0, 0), 0.62: (26, 0, 0), 0.72: (-26, 0, 0), 0.82: (26, 0, 0), 0.92: (-26, 0, 0), 1.02: (26, 0, 0), 1.3: (0, 0, 0)})}}
    a["ram"] = anim(1.3, rm)
    a["toss"] = anim(0.6, {"neck": {"rotation": rot({0: (0, 0, 0), 0.18: (38, 0, 0), 0.34: (-24, 0, 0), 0.6: (0, 0, 0)})},
                           "skull": {"rotation": rot({0: (0, 0, 0), 0.18: (20, 0, 0), 0.34: (-12, 0, 0), 0.6: (0, 0, 0)})}})
    a["bugle"] = anim(2.4, {"neck": {"rotation": rot({0: (0, 0, 0), 0.5: (-34, 0, 0), 1.9: (-32, 0, 0), 2.4: (0, 0, 0)})},
                            "skull": {"rotation": rot({0: (0, 0, 0), 0.5: (-24, 0, 0), 1.9: (-24, 0, 0), 2.4: (0, 0, 0)})},
                            "body": {"rotation": rot({0: (0, 0, 0), 0.5: (-3, 0, 0), 1.9: (-3, 0, 0), 2.4: (0, 0, 0)})}})
    a["paw"] = anim(1.6, {"leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.25: (-34, 0, 0), 0.45: (12, 0, 0), 0.7: (-34, 0, 0), 0.9: (12, 0, 0), 1.6: (0, 0, 0)})},
                          "shin_f_r": {"rotation": rot({0: (0, 0, 0), 0.25: (30, 0, 0), 0.45: (0, 0, 0), 0.7: (30, 0, 0), 0.9: (0, 0, 0), 1.6: (0, 0, 0)})},
                          "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (24, 0, 0), 1.2: (24, 0, 0), 1.6: (0, 0, 0)})}})
    a["hurt"] = anim(0.3, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-5, 0, 5), 0.3: (0, 0, 0)})},
                           "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-16, 0, 0), 0.3: (0, 0, 0)})}})
    _death_tip(a, 5.0)
    return a


def heron_anims():
    """Туманная цапля: шлейф и хохолок колышутся; шаг на ходулях с кивком головы; удар клювом в воду; поклон;
    взлёт (ноги назад, шея сложена, крылья раскрываются) и полёт взмахами; чистит перо; тянется."""
    a = {"ambient": anim(3.0, {"plumes": {"rotation": lin(osc(3.0, (3, 0, 2)))}, "plume_tip": {"rotation": lin(osc(3.0, (6, 0, 3), phase=0.2))},
                               "crest": {"rotation": lin(osc(3.0, (5, 0, 0), phase=0.4))}}, True)}
    a["idle"] = anim(4.0, {"body": {"position": pos(osc(4.0, (0, 0.15, 0)), "linear")},
                           "neck1": {"rotation": lin(osc(4.0, (2, 8, 0), phase=0.1))}, "neck2": {"rotation": lin(osc(4.0, (3, -6, 0), phase=0.3))}}, True)
    L = 1.4
    sw = {0: (24, 0, 0), L / 2: (-18, 0, 0), L: (24, 0, 0)}
    a["walk"] = anim(L, {"leg_r": {"rotation": rot(sw)}, "leg_l": {"rotation": rot(flip_x(sw))},
                         "shin_r": {"rotation": rot({0: (0, 0, 0), L / 4: (-30, 0, 0), L / 2: (0, 0, 0), L: (0, 0, 0)})},
                         "shin_l": {"rotation": rot({0: (0, 0, 0), L / 2: (0, 0, 0), 3 * L / 4: (-30, 0, 0), L: (0, 0, 0)})},
                         "neck1": {"rotation": rot({0: (0, 0, 0), L / 4: (10, 0, 0), L / 2: (0, 0, 0), 3 * L / 4: (10, 0, 0), L: (0, 0, 0)})},
                         "neck2": {"rotation": rot({0: (0, 0, 0), L / 4: (-8, 0, 0), L / 2: (0, 0, 0), 3 * L / 4: (-8, 0, 0), L: (0, 0, 0)})},
                         "body": {"position": pos(osc(L, (0, 0.3, 0), cycles=2), "linear")}}, True)
    a["fish"] = anim(2.0, {
        "neck1": {"rotation": rot({0: (0, 0, 0), 0.4: (14, 0, 0), 0.95: (14, 0, 0), 1.08: (66, 0, 0), 1.3: (60, 0, 0), 1.55: (0, 0, 0), 2.0: (0, 0, 0)})},
        "neck2": {"rotation": rot({0: (0, 0, 0), 0.4: (-34, 0, 0), 0.95: (-36, 0, 0), 1.08: (42, 0, 0), 1.3: (38, 0, 0), 1.55: (-10, 0, 0),
                                   1.7: (6, 0, 0), 1.85: (-8, 0, 0), 2.0: (0, 0, 0)})},
        "skull": {"rotation": rot({0: (0, 0, 0), 0.4: (12, 0, 0), 0.95: (12, 0, 0), 1.08: (24, 0, 0), 1.3: (20, 0, 0), 1.55: (-20, 0, 0), 2.0: (0, 0, 0)})},
        "body": {"rotation": rot({0: (0, 0, 0), 0.4: (8, 0, 0), 1.08: (16, 0, 0), 1.55: (0, 0, 0), 2.0: (0, 0, 0)})}})
    a["bow"] = anim(2.0, {
        "body": {"rotation": rot({0: (0, 0, 0), 0.5: (22, 0, 0), 1.4: (22, 0, 0), 2.0: (0, 0, 0)})},
        "neck1": {"rotation": rot({0: (0, 0, 0), 0.5: (46, 0, 0), 1.4: (46, 0, 0), 2.0: (0, 0, 0)})},
        "neck2": {"rotation": rot({0: (0, 0, 0), 0.5: (18, 0, 0), 1.4: (18, 0, 0), 2.0: (0, 0, 0)})},
        "folded_r": {"rotation": rot({0: (0, 0, 0), 0.5: (0, 0, 16), 1.4: (0, 0, 16), 2.0: (0, 0, 0)})},
        "folded_l": {"rotation": rot({0: (0, 0, 0), 0.5: (0, 0, -16), 1.4: (0, 0, -16), 2.0: (0, 0, 0)})},
        "plumes": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, 0, 0), 1.4: (-14, 0, 0), 2.0: (0, 0, 0)})}})
    fly_pose = {"leg_r": (78, 0, 0), "leg_l": (78, 0, 0), "shin_r": (12, 0, 0), "shin_l": (12, 0, 0),
                "neck1": (-26, 0, 0), "neck2": (36, 0, 0), "skull": (-10, 0, 0), "body": (6, 0, 0)}
    fi = {k: {"rotation": rot({0: (0, 0, 0), 0.5: v})} for k, v in fly_pose.items()}
    both({0: (0, 0, 80), 0.5: (0, 0, 0)}, "wing", fi)
    a["fly_in"] = anim(0.5, fi)
    FL = 1.0
    fl = {k: {"rotation": rot({0: v, FL: v})} for k, v in fly_pose.items()}
    fl["body"] = {"rotation": rot({0: (6, 0, 0), FL: (6, 0, 0)}), "position": pos(osc(FL, (0, 0.8, 0), phase=0.25), "linear")}
    fl["wing_r"] = {"rotation": lin(osc(FL, (0, 0, 34), base=(0, 0, 4)))}
    fl["wing_l"] = {"rotation": lin(osc(FL, (0, 0, -34), base=(0, 0, -4)))}
    fl["wing_tip_r"] = {"rotation": lin(osc(FL, (0, 0, 22), phase=0.12))}
    fl["wing_tip_l"] = {"rotation": lin(osc(FL, (0, 0, -22), phase=0.12))}
    fl["plumes"] = {"rotation": lin(osc(FL, (4, 0, 0), base=(10, 0, 0), phase=0.3))}
    a["fly"] = anim(FL, fl, True)
    a["preen"] = anim(2.2, {
        "neck1": {"rotation": rot({0: (0, 0, 0), 0.5: (24, 50, 0), 1.7: (24, 50, 0), 2.2: (0, 0, 0)})},
        "neck2": {"rotation": rot({0: (0, 0, 0), 0.5: (10, 40, 0), 0.8: (16, 46, 0), 1.1: (10, 40, 0), 1.4: (16, 46, 0), 1.7: (10, 40, 0), 2.2: (0, 0, 0)})},
        "folded_r": {"rotation": rot({0: (0, 0, 0), 0.5: (0, 0, 10), 1.7: (0, 0, 10), 2.2: (0, 0, 0)})}})
    st = {"neck1": {"rotation": rot({0: (0, 0, 0), 0.5: (-22, 0, 0), 1.5: (-22, 0, 0), 2.0: (0, 0, 0)})},
          "neck2": {"rotation": rot({0: (0, 0, 0), 0.5: (14, 0, 0), 1.5: (14, 0, 0), 2.0: (0, 0, 0)})},
          "skull": {"rotation": rot({0: (0, 0, 0), 0.5: (-14, 0, 0), 1.5: (-14, 0, 0), 2.0: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.5: (0, 0, 24), 1.0: (0, 0, 8), 1.5: (0, 0, 24), 2.0: (0, 0, 0)}, "folded", st)
    a["stretch"] = anim(2.0, st)
    a["hurt"] = anim(0.3, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-6, 0, 6), 0.3: (0, 0, 0)})},
                           "neck1": {"rotation": rot({0: (0, 0, 0), 0.1: (-18, 0, 0), 0.3: (0, 0, 0)})}})
    b = {"root": {"rotation": rot({0: (0, 0, 0), 1.0: (0, 0, 86)}, "easeInQuad"), "position": pos({0: (0, 0, 0), 1.0: (0, -3.9, 0)}, "easeInQuad")},
         "neck1": {"rotation": rot({0: (0, 0, 0), 1.0: (40, 0, 20)})}}
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


def lynx_anims():
    """Лунная рысь: хвостик и уши подрагивают; мягкий шаг (голова ровно); лапа; трёпка обеими лапами; прыжок; шипит
    выгнувшись; умывается; крадётся, припав к земле."""
    a = {"ambient": anim(2.5, {"tail": {"rotation": lin(osc(2.5, (6, 12, 0)))},
                               "ear_r": {"rotation": rot({0: (0, 0, 0), 1.0: (0, 0, 0), 1.1: (0, 0, 12), 1.25: (0, 0, 0), 2.5: (0, 0, 0)})},
                               "ear_l": {"rotation": rot({0: (0, 0, 0), 1.8: (0, 0, 0), 1.9: (0, 0, -12), 2.05: (0, 0, 0), 2.5: (0, 0, 0)})}}, True)}
    a["idle"] = anim(4.0, {"body": {"position": pos(osc(4.0, (0, 0.15, 0)), "linear")}, "neck": {"rotation": lin(osc(4.0, (2, 8, 0), phase=0.15))}}, True)
    w = _quad_walk(0.9, ("f", "b"), 26, 34)
    w["body"] = {"rotation": lin(osc(0.9, (0, 0, 2))), "position": pos(osc(0.9, (0, 0.25, 0), cycles=2), "linear")}
    w["neck"] = {"rotation": lin(osc(0.9, (-2, 0, 0), phase=0.25, cycles=2))}
    a["walk"] = anim(0.9, w, True)
    a["swipe"] = anim(0.5, {"leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.15: (-85, 0, 12), 0.3: (12, 0, -8), 0.5: (0, 0, 0)})},
                            "shin_f_r": {"rotation": rot({0: (0, 0, 0), 0.15: (-30, 0, 0), 0.3: (0, 0, 0), 0.5: (0, 0, 0)})},
                            "body": {"rotation": rot({0: (0, 0, 0), 0.15: (-10, 6, 0), 0.3: (5, -6, 0), 0.5: (0, 0, 0)})},
                            "jaw": {"rotation": rot({0: (0, 0, 0), 0.15: (26, 0, 0), 0.35: (8, 0, 0), 0.5: (0, 0, 0)})}})
    mu = {"body": {"rotation": rot({0: (0, 0, 0), 0.2: (-22, 0, 0), 0.38: (10, 0, 0), 0.7: (0, 0, 0)})},
          "jaw": {"rotation": rot({0: (0, 0, 0), 0.2: (40, 0, 0), 0.45: (30, 0, 0), 0.7: (0, 0, 0)})},
          "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (-10, 0, 0), 0.38: (16, 0, 0), 0.7: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.2: (-100, 0, 14), 0.38: (14, 0, -6), 0.7: (0, 0, 0)}, "leg_f", mu)
    a["maul"] = anim(0.7, mu)
    po = {"body": {"position": pos({0: (0, 0, 0), 0.15: (0, -1.2, 0), 0.3: (0, 0.4, 0), 0.9: (0, 0, 0), 1.2: (0, 0, 0)}),
                   "rotation": rot({0: (0, 0, 0), 0.15: (6, 0, 0), 0.3: (-16, 0, 0), 0.75: (8, 0, 0), 1.2: (0, 0, 0)})},
          "tail": {"rotation": rot({0: (0, 0, 0), 0.3: (24, 0, 0), 0.9: (10, 0, 0), 1.2: (0, 0, 0)})},
          "jaw": {"rotation": rot({0: (0, 0, 0), 0.3: (34, 0, 0), 0.85: (30, 0, 0), 1.2: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.15: (20, 0, 0), 0.3: (-75, 0, 4), 0.75: (-30, 0, 0), 1.2: (0, 0, 0)}, "leg_f", po)
    both({0: (0, 0, 0), 0.15: (-24, 0, 0), 0.3: (55, 0, 0), 0.75: (10, 0, 0), 1.2: (0, 0, 0)}, "leg_b", po)
    a["pounce"] = anim(1.2, po)
    hs = {"body": {"position": pos({0: (0, 0, 0), 0.25: (0, 0.8, 0), 0.8: (0, 0.8, 0), 1.0: (0, 0, 0)}),
                   "rotation": rot({0: (0, 0, 0), 0.25: (-6, 0, 0), 0.8: (-6, 0, 0), 1.0: (0, 0, 0)})},
          "neck": {"rotation": rot({0: (0, 0, 0), 0.25: (22, 0, 0), 0.8: (20, 0, 0), 1.0: (0, 0, 0)})},
          "jaw": {"rotation": rot({0: (0, 0, 0), 0.25: (36, 0, 0), 0.8: (34, 0, 0), 1.0: (0, 0, 0)})},
          "ear_r": {"rotation": rot({0: (0, 0, 0), 0.25: (40, 0, 30), 0.8: (40, 0, 30), 1.0: (0, 0, 0)})},
          "ear_l": {"rotation": rot({0: (0, 0, 0), 0.25: (40, 0, -30), 0.8: (40, 0, -30), 1.0: (0, 0, 0)})},
          "tail": {"rotation": rot({0: (0, 0, 0), 0.25: (-40, 0, 0), 0.8: (-40, 0, 0), 1.0: (0, 0, 0)})}}
    a["hiss"] = anim(1.0, hs)
    a["groom"] = anim(2.2, {
        "leg_f_r": {"rotation": rot({0: (0, 0, 0), 0.4: (-70, -20, -14), 1.8: (-72, -20, -14), 2.2: (0, 0, 0)})},
        "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (18, -24, 0), 0.7: (26, -20, 0), 1.0: (18, -24, 0), 1.3: (26, -20, 0), 1.6: (18, -24, 0), 2.2: (0, 0, 0)})},
        "jaw": {"rotation": lin(osc(2.2, (6, 0, 0), base=(4, 0, 0), cycles=5))}})
    sk = {"body": {"position": pos({0: (0, 0, 0), 0.4: (0, -1.4, 0), 2.0: (0, -1.4, 0), 2.4: (0, 0, 0)})},
          "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (8, 0, 0), 2.0: (8, 0, 0), 2.4: (0, 0, 0)})},
          "tail": {"rotation": rot({0: (0, 0, 0), 0.4: (18, 0, 0), 1.2: (18, 10, 0), 2.0: (18, -10, 0), 2.4: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.4: (-14, 0, 0), 2.0: (-14, 0, 0), 2.4: (0, 0, 0)}, "leg_f", sk)
    both({0: (0, 0, 0), 0.4: (-20, 0, 0), 2.0: (-20, 0, 0), 2.4: (0, 0, 0)}, "leg_b", sk)
    a["stalk"] = anim(2.4, sk)
    a["hurt"] = anim(0.3, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-8, 0, 6), 0.3: (0, 0, 0)})},
                           "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-16, 0, 0), 0.3: (0, 0, 0)})}})
    _death_tip(a, 4.5)
    return a


# ---------- п. 4.114: второй круг движений ----------
# Галоп четвероногих (run), новые удары, причуды и позы. Функции plus_<имя>(a) дополняют словарь движений существа;
# ambient и покой слизи, мотылька, ската переписаны под новые кости (ложноножки, капли, шлейфы, кончики усов).

def cycle(L, frames, phase=0.0):
    """Покадровый цикл длиной L, сдвинутый на долю phase: ключи переносятся по кругу, на стыке — промежуточное значение."""
    ts = sorted(frames)
    assert ts[0] == 0 and abs(ts[-1] - L) < 1e-6, "цикл задан не от 0 до L"

    def at(t):
        t %= L
        for a, b in zip(ts, ts[1:]):
            if a <= t <= b:
                k = (t - a) / (b - a)
                return tuple(round(x + (y - x) * k, 4) for x, y in zip(frames[a], frames[b]))
        return frames[ts[0]]
    sh = (phase % 1.0) * L
    out = {0.0: at(-sh), L: at(-sh)}
    for t in ts[:-1]:
        out[round((t + sh) % L, 3)] = frames[t]
    return out


def seq(*frames):
    """(t, x, y, z), … → {t: (x, y, z)} — короче записывать длинные цепочки."""
    return {f[0]: tuple(f[1:]) for f in frames}


def hold(t_in, t_out, L, *v):
    """Из нуля в позу v к t_in, держать до t_out, вернуться к L."""
    return {0: (0, 0, 0), t_in: v, t_out: v, L: (0, 0, 0)}


def gallop(L, legs, front, hind, bend, body="body", rock=7, leap=1.6, neck="neck", tail=(), lag=0.07):
    """Галоп: задние ноги толкают вместе, передние — следом; тело качается вокруг земли (кость root), в вытянутой фазе
    зверь летит (leap пикселей). 0 — собран (передние назад, задние под брюхом), L/2 — вытянут. lag — отставание левых ног."""
    f, h = legs
    H = L / 2
    out = {}
    fr = {0: (front * 0.85, 0, 0), H: (-front, 0, 0), L: (front * 0.85, 0, 0)}
    hd = {0: (-hind, 0, 0), H: (hind, 0, 0), L: (-hind, 0, 0)}
    fs = {0: (bend * 0.25, 0, 0), H * 0.5: (bend, 0, 0), H: (0, 0, 0), H * 1.5: (0, 0, 0), L: (bend * 0.25, 0, 0)}
    hs = {0: (0, 0, 0), H * 0.5: (0, 0, 0), H: (bend * 0.35, 0, 0), H * 1.5: (bend, 0, 0), L: (0, 0, 0)}
    for i, side in enumerate(("r", "l")):
        out[f"leg_{f}_{side}"] = {"rotation": rot(cycle(L, fr, lag * i))}
        out[f"leg_{h}_{side}"] = {"rotation": rot(cycle(L, hd, lag * i))}
        out[f"shin_{f}_{side}"] = {"rotation": rot(cycle(L, fs, lag * i))}
        out[f"shin_{h}_{side}"] = {"rotation": rot(cycle(L, hs, lag * i))}
    out["root"] = {"rotation": rot({0: (0, 0, 0), L * 0.25: (-rock, 0, 0), H: (0, 0, 0), L * 0.75: (rock, 0, 0), L: (0, 0, 0)}),
                   "position": pos({0: (0, 0, 0), H * 0.55: (0, -leap * 0.6, 0), H: (0, -leap, 0), L * 0.8: (0, 0.2, 0), L: (0, 0, 0)})}
    out[body] = {"rotation": rot({0: (5, 0, 0), H: (-4, 0, 0), L: (5, 0, 0)})}
    out[neck] = {"rotation": rot({0: (-6, 0, 0), L * 0.3: (rock * 0.9, 0, 0), H: (4, 0, 0), L * 0.78: (-rock * 1.1, 0, 0), L: (-6, 0, 0)})}
    for i, t in enumerate(tail):
        out[t] = {"rotation": rot(cycle(L, {0: (16 - 4 * i, 0, 0), H: (-10, 4, 0), L: (16 - 4 * i, 0, 0)}, 0.12 * i))}
    return out


def stride(a, k, names=("walk",), bones=r"(leg|shin)_"):
    """Шаг шире в k раз: ноги в ходьбе не скользят на настоящей скорости существа (п. 4.114, BossAnims.GAITS)."""
    for n in names:
        for b, chs in a[n]["bones"].items():
            if re.match(bones, b) and "rotation" in chs:
                for f in chs["rotation"].values():
                    f["vector"] = [round(f["vector"][0] * k, 3), *f["vector"][1:]]
    return a


# --- Ползучая слизь: студень живёт сам — ложноножки ползут, капли сползают и пропадают в луже, пузырьки всплывают ---

SLIME_LOBES = ((35, 0.0), (105, 0.35), (170, 0.7), (238, 0.15), (300, 0.55))  # угол и фаза — порядок как в GenArt slime_parts


def slime_ambient():
    L = 6.0
    b = {"debris": {"rotation": lin(osc(L, (0, 34, 0))), "position": pos(osc(L, (0, 0.6, 0), cycles=2), "linear")},
         "core": {"rotation": lin({0: (0, 0, 0), L: (0, -360, 0)})}}
    for i, (deg, ph) in enumerate(SLIME_LOBES):
        c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
        b[f"lobe_{i}"] = {"position": pos(cycle(L / 2, {0: (0, 0, 0), 0.9: (1.0 * c, 0, 1.0 * s), 1.5: (0.8 * c, 0, 0.8 * s), L / 2: (0, 0, 0)}, ph)),
                          "scale": scl(cycle(L / 2, {0: (1, 1, 1), 0.7: (0.92, 1.25, 0.92), 1.5: (1.14, 0.8, 1.14), L / 2: (1, 1, 1)}, ph))}
        for ch in b[f"lobe_{i}"].values():  # цикл вдвое короче общего — повторить вторую половину
            for t in list(ch):
                ch[f"{float(t) + L / 2:.2f}"] = ch[t]
    for i, ph in enumerate((0.0, 0.42, 0.7, 0.22)):
        # капля набухает наверху, медленно сползает, у лужи растекается и пропадает
        b[f"drip_{i}"] = {"position": pos(cycle(L, {0: (0, -0.4, 0), 1.4: (0, 0, 0), 3.8: (0, 2.6, 0), 4.5: (0, 3.9, 0), 4.7: (0, 3.9, 0), 4.75: (0, -0.4, 0), L: (0, -0.4, 0)}, ph), "linear"),
                          "scale": scl(cycle(L, {0: (0.02, 0.02, 0.02), 1.4: (1, 0.9, 1), 3.0: (0.85, 1.35, 0.85), 4.2: (1, 1.1, 1), 4.6: (1.4, 0.25, 1.4),
                                                 4.7: (0.02, 0.02, 0.02), L: (0.02, 0.02, 0.02)}, ph), "linear")}
    for i, ph in enumerate((0.1, 0.45, 0.75, 0.9)):
        # пузырёк отрывается от дна, всплывает качаясь, под куполом раздувается и лопается
        x = 0.35 if i % 2 else -0.35
        b[f"bub_{i}"] = {"position": pos(cycle(L / 2, {0: (0, 0, 0), 0.4: (0, 0, 0), 1.2: (x, -2.0, 0), 2.0: (-x, -3.9, 0), 2.6: (0, -5.2, 0), 2.75: (0, -5.3, 0), 2.8: (0, 0, 0), L / 2: (0, 0, 0)}, ph), "linear"),
                         "scale": scl(cycle(L / 2, {0: (0.02, 0.02, 0.02), 0.5: (0.7, 0.7, 0.7), 2.2: (1.1, 1.1, 1.1), 2.6: (1.5, 1.3, 1.5), 2.7: (0.02, 0.02, 0.02), L / 2: (0.02, 0.02, 0.02)}, ph), "linear")}
        for ch in b[f"bub_{i}"].values():
            for t in list(ch):
                ch[f"{float(t) + L / 2:.2f}"] = ch[t]
    return anim(L, b, True)


def _splash(b, t0, t1, L, out=1.6, flat=0.55, wide=1.35):
    """Ложноножки разлетаются от удара о землю к t0 и к t1 собираются."""
    for i, (deg, _) in enumerate(SLIME_LOBES):
        c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
        b[f"lobe_{i}"] = {"position": pos({0: (0, 0, 0), t0: (out * c, 0, out * s), t1: (-0.3 * c, 0, -0.3 * s), L: (0, 0, 0)}),
                          "scale": scl({0: (1, 1, 1), t0: (wide, flat, wide), t1: (0.9, 1.2, 0.9), L: (1, 1, 1)})}
    return b


def slime_anims_114():
    a = {"ambient": slime_ambient()}
    L = 2.4
    a["idle"] = anim(L, {
        "jelly": {"scale": scl(seq((0, 1, 1, 1), (0.5, 1.05, 0.94, 1.04), (1.1, 0.98, 1.03, 0.98), (1.7, 1.03, 0.97, 1.04), (L, 1, 1, 1))),
                  "rotation": lin(osc(L, (1.6, 0, 2.4)))},
        "puddle": {"scale": scl(seq((0, 1, 1, 1), (0.6, 1.04, 0.9, 1.04), (1.2, 0.98, 1.06, 0.98), (1.8, 1.03, 0.94, 1.03), (L, 1, 1, 1)))},
        "core": {"position": pos(seq((0, 0, 0, 0), (0.6, 0.3, 0.4, 0), (1.2, 0, -0.5, 0.2), (1.8, -0.3, 0.2, 0), (L, 0, 0, 0)))}}, True)
    # отрыв: купол тянется вверх и вперёд, ядро и обломки отстают, капли-ложноножки подбираются
    b = {"jelly": {"rotation": rot(seq((0, 0, 0, 0), (0.12, -6, 0, 0), (0.35, 9, 0, 0), (0.7, 3, 0, 0), (0.9, 0, 0, 0))),
                   "scale": scl(seq((0, 1.12, 0.84, 1.12), (0.12, 0.9, 1.2, 0.9), (0.4, 0.96, 1.08, 0.96), (0.9, 1, 1, 1)))},
         "core": {"position": pos(seq((0, 0, -0.4, 0), (0.12, 0, 1.6, 0.8), (0.4, 0, 0.6, 0.6), (0.7, 0, -0.6, -0.2), (0.9, 0, 0, 0)))},
         "debris": {"position": pos(seq((0, 0, 0, 0), (0.15, 0, 2.0, 1.0), (0.5, 0, -0.8, 0), (0.9, 0, 0, 0))), "scale": scl(seq((0, 1, 1, 1), (0.15, 0.7, 1.2, 0.7), (0.9, 1, 1, 1)))},
         "puddle": {"scale": scl(seq((0, 1.1, 0.8, 1.1), (0.15, 0.7, 1.4, 0.7), (0.5, 0.75, 1.3, 0.75), (0.9, 1, 1, 1)))}}
    for i, (deg, _) in enumerate(SLIME_LOBES):
        c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
        b[f"lobe_{i}"] = {"position": pos(seq((0, 0, 0, 0), (0.14, -1.6 * c, 0, -1.6 * s), (0.5, -1.3 * c, 0, -1.3 * s), (0.9, 0, 0, 0))),
                          "scale": scl(seq((0, 1, 1, 1), (0.14, 0.8, 1.5, 0.8), (0.5, 0.85, 1.3, 0.85), (0.9, 1, 1, 1)))}
    a["hop"] = anim(0.9, b)
    # шлепок: расплющилась, рябь гуляет из стороны в сторону и затихает, ядро подпрыгивает
    b = _splash({}, 0.1, 0.42, 0.9)
    b["jelly"] = {"scale": scl(seq((0, 1, 1, 1), (0.08, 1.2, 0.74, 1.2), (0.22, 0.9, 1.16, 0.92), (0.38, 1.08, 0.92, 1.06), (0.55, 0.96, 1.05, 0.97), (0.9, 1, 1, 1))),
                  "rotation": rot(seq((0, 0, 0, 0), (0.1, 5, 0, 3), (0.26, -4, 0, -3), (0.44, 3, 0, 2), (0.62, -1.5, 0, -1), (0.9, 0, 0, 0)))}
    b["core"] = {"position": pos(seq((0, 0, 0, 0), (0.1, 0, 1.1, 0), (0.26, 0, -1.8, 0), (0.45, 0, 0.5, 0), (0.65, 0, -0.4, 0), (0.9, 0, 0, 0)))}
    b["debris"] = {"position": pos(seq((0, 0, 0, 0), (0.1, 0, 1.2, 0), (0.3, 0, -2.4, 0), (0.55, 0, 0.4, 0), (0.9, 0, 0, 0))),
                   "scale": scl(seq((0, 1, 1, 1), (0.12, 1.3, 0.8, 1.3), (0.35, 0.9, 1.1, 0.9), (0.9, 1, 1, 1)))}
    b["puddle"] = {"scale": scl(seq((0, 1, 1, 1), (0.1, 1.28, 0.6, 1.28), (0.35, 0.95, 1.15, 0.95), (0.9, 1, 1, 1)))}
    a["land"] = anim(0.9, b)
    # обжигает: накрывает жертву гребнем вперёд
    b = _splash({}, 0.24, 0.5, 0.8, out=1.2)
    b["jelly"] = {"rotation": rot(seq((0, 0, 0, 0), (0.1, -14, 0, 0), (0.24, 26, 0, 0), (0.45, 14, 0, 0), (0.8, 0, 0, 0))),
                  "scale": scl(seq((0, 1, 1, 1), (0.1, 0.95, 1.12, 0.92), (0.24, 1.08, 0.92, 1.22), (0.5, 0.98, 1.04, 0.96), (0.8, 1, 1, 1)))}
    b["core"] = {"position": pos(seq((0, 0, 0, 0), (0.1, 0, 0, 0.8), (0.24, 0, -0.4, -1.4), (0.5, 0, 0, 0.3), (0.8, 0, 0, 0))), "scale": scl(seq((0, 1, 1, 1), (0.24, 1.25, 1.25, 1.25), (0.8, 1, 1, 1)))}
    a["lunge"] = anim(0.8, b)
    b = _splash({}, 0.3, 0.7, 1.2, out=0.7, flat=0.8, wide=1.12)
    b["jelly"] = {"rotation": lin(osc(1.2, (2, 0, 6), cycles=3)), "scale": scl(seq((0, 1, 1, 1), (0.3, 1.08, 0.92, 1.08), (0.6, 0.95, 1.06, 0.95), (1.2, 1, 1, 1)))}
    a["jiggle"] = anim(1.2, b)
    # осматривается: вытянулась столбиком, качнулась вправо, влево — и осела
    b = _splash({}, 2.05, 2.3, 2.6, out=1.0)
    b["jelly"] = {"scale": scl(seq((0, 1, 1, 1), (0.3, 1.08, 0.9, 1.08), (0.65, 0.84, 1.3, 0.84), (1.75, 0.85, 1.28, 0.85), (2.05, 1.14, 0.84, 1.14), (2.3, 0.97, 1.05, 0.97), (2.6, 1, 1, 1))),
                  "rotation": rot(seq((0, 0, 0, 0), (0.65, -3, 0, 0), (0.95, 2, 0, 13), (1.15, 2, 0, 13), (1.45, 2, 0, -13), (1.65, 2, 0, -13), (1.85, 0, 0, 0), (2.6, 0, 0, 0)))}
    b["core"] = {"position": pos(seq((0, 0, 0, 0), (0.65, 0, -1.8, 0), (0.95, -1.0, -1.8, 0), (1.45, 1.0, -1.8, 0), (1.85, 0, -1.2, 0), (2.05, 0, 0.6, 0), (2.6, 0, 0, 0)))}
    b["debris"] = {"position": pos(seq((0, 0, 0, 0), (0.65, 0, -1.4, 0), (1.75, 0, -1.4, 0), (2.1, 0, 0.8, 0), (2.6, 0, 0, 0)))}
    a["peek"] = anim(2.6, b)
    # пузырь в животе: раздулась, ядро прижало ко дну, «бульк» — и сдулась волной
    b = _splash({}, 1.12, 1.45, 1.9, out=1.3)
    b["jelly"] = {"scale": scl(seq((0, 1, 1, 1), (0.4, 1.06, 1.02, 1.06), (0.7, 1.04, 1.05, 1.04), (1.0, 1.18, 1.12, 1.18), (1.12, 0.88, 0.94, 0.88), (1.3, 1.06, 1.0, 1.06), (1.9, 1, 1, 1)))}
    b["core"] = {"position": pos(seq((0, 0, 0, 0), (1.0, 0, 0.9, 0), (1.14, 0, -2.2, 0), (1.45, 0, 0.3, 0), (1.9, 0, 0, 0))), "scale": scl(seq((0, 1, 1, 1), (1.0, 0.85, 0.85, 0.85), (1.14, 1.3, 1.3, 1.3), (1.9, 1, 1, 1)))}
    a["burp"] = anim(1.9, b)
    b = _splash({}, 0.1, 0.22, 0.35, out=0.7, flat=0.8, wide=1.15)
    b["jelly"] = {"scale": scl(seq((0, 1, 1, 1), (0.1, 1.15, 0.85, 1.15), (0.22, 0.95, 1.05, 0.95), (0.35, 1, 1, 1))), "rotation": rot(seq((0, 0, 0, 0), (0.1, -9, 0, 5), (0.22, 4, 0, -2), (0.35, 0, 0, 0)))}
    b["core"] = {"scale": scl(seq((0, 1, 1, 1), (0.1, 1.25, 1.25, 1.25), (0.35, 1, 1, 1)))}
    a["hurt"] = anim(0.35, b)
    # гибель: вздулась и растеклась лужей, ложноножки разбегаются, ядро гаснет
    b = {"jelly": {"scale": scl(seq((0, 1, 1, 1), (0.2, 0.9, 1.18, 0.9), (0.55, 1.3, 0.4, 1.3), (1.0, 1.6, 0.1, 1.6)), "easeInQuad")},
         "puddle": {"scale": scl(seq((0, 1, 1, 1), (0.2, 0.95, 1.1, 0.95), (1.0, 1.75, 0.45, 1.75)))},
         "core": {"position": pos(seq((0, 0, 0, 0), (0.2, 0, -1.2, 0), (1.0, 0, 1.8, 0))), "scale": scl(seq((0, 1, 1, 1), (0.25, 1.3, 1.3, 1.3), (1.0, 0.25, 0.2, 0.25)))},
         "debris": {"position": pos(seq((0, 0, 0, 0), (0.2, 0, -1, 0), (1.0, 0, 2.4, 0))), "scale": scl(seq((0, 1, 1, 1), (1.0, 1.5, 0.5, 1.5)))}}
    for i, (deg, _) in enumerate(SLIME_LOBES):
        c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
        b[f"lobe_{i}"] = {"position": pos(seq((0, 0, 0, 0), (0.25, -0.6 * c, 0, -0.6 * s), (1.0, 3.4 * c, 0, 3.4 * s))), "scale": scl(seq((0, 1, 1, 1), (1.0, 1.25, 0.35, 1.25)))}
    for i in range(4):
        b[f"drip_{i}"] = {"scale": scl(seq((0, 1, 1, 1), (0.4, 0.02, 0.02, 0.02), (1.0, 0.02, 0.02, 0.02)))}
        b[f"bub_{i}"] = {"scale": scl(seq((0, 1, 1, 1), (0.3, 1.6, 1.6, 1.6), (0.36, 0.02, 0.02, 0.02), (1.0, 0.02, 0.02, 0.02)))}
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Эфирный мотылёк: полёт взмахами-восьмёрками, садится и складывает крылья, осыпает пыльцой, петля ---

MOTH_SIT = 68   # крылья сложены домиком: угол переднего крыла вверх


def moth_anims_114():
    a = {"ambient": anim(4.0, {"antenna_r": {"rotation": lin(osc(4.0, (6, 0, 5), cycles=2))}, "antenna_l": {"rotation": lin(osc(4.0, (6, 0, -5), phase=0.3, cycles=2))},
                               "antenna_tip_r": {"rotation": lin(osc(4.0, (10, 0, 7), phase=0.15, cycles=2))}, "antenna_tip_l": {"rotation": lin(osc(4.0, (10, 0, -7), phase=0.45, cycles=2))},
                               "hindtail_r": {"rotation": lin(osc(4.0, (9, 6, 0), base=(-6, 0, 0), phase=0.1, cycles=3))},
                               "hindtail_l": {"rotation": lin(osc(4.0, (9, -6, 0), base=(-6, 0, 0), phase=0.3, cycles=3))},
                               "abdomen": {"rotation": lin(osc(4.0, (4, 3, 0), phase=0.2, cycles=2))},
                               "pendant": {"rotation": lin(osc(4.0, (9, 0, 6), cycles=3))}}, True)}

    def flap(L, amp, base, tilt, bob, n=1):
        """Взмах: крыло вниз — передняя кромка вниз, вверх — вверх (восьмёрка); заднее отстаёт; тело ныряет в противоход."""
        b = {"torso": {"rotation": lin(osc(L, (4, 0, 0), base=(tilt, 0, 0), phase=0.25, cycles=n)), "position": pos(osc(L, (0, bob, 0), phase=0.0, cycles=n), "linear")}}
        both(osc(L, (12, 5, amp), base=(0, 0, base), cycles=n), "wing", b, fn=lin)
        for sd, m in (("r", 1), ("l", -1)):  # угол атаки — в четверть взмаха после подъёма
            fr = {}
            for k in range(12 * n + 1):
                p = 2 * math.pi * k / 12
                fr[round(L * k / (12 * n), 3)] = (round(12 * math.cos(p), 3), round(m * 5 * math.sin(p + 0.6), 3), round(m * (base + amp * math.sin(p)), 3))
            b[f"wing_{sd}"] = {"rotation": lin(fr)}
        both(osc(L, (0, 0, amp * 0.8), base=(0, 0, base - 5), phase=-0.1, cycles=n), "hindwing", b, fn=lin)
        return b
    a["idle"] = anim(0.4, flap(0.4, 34, 20, -16, 0.7), True)
    a["walk"] = anim(0.32, flap(0.32, 42, 16, -4, 0.6), True)
    b = flap(1.2, 52, 16, -10, 0.9, n=3)
    b["torso"]["rotation"] = rot(seq((0, 0, 0, 0), (0.3, -15, 0, 25), (0.6, -10, 0, -25), (0.9, -15, 0, 15), (1.2, 0, 0, 0)))
    a["flutter"] = anim(1.2, b)
    # петля: нос вверх, через спину, крылья бьют часто
    b = flap(1.4, 46, 18, 0, 0.6, n=5)
    b["torso"]["rotation"] = rot(seq((0, 0, 0, 0), (0.2, 14, 0, 0), (0.5, -110, 0, 12), (0.8, -230, 0, 12), (1.15, -345, 0, 0), (1.4, -360, 0, 0)), "easeInOutQuad")
    b["torso"]["position"] = pos(seq((0, 0, 0, 0), (0.2, 0, 1.2, 0), (0.6, 0, -6, 3), (0.9, 0, -7, 0), (1.2, 0, -1, -2), (1.4, 0, 0, 0)))
    a["loop"] = anim(1.4, b)
    # пыльца: завис стоймя, крылья мелко дрожат раскрытыми, брюшко подрагивает
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (0.25, -46, 0, 0), (1.3, -44, 0, 0), (1.6, 0, 0, 0))), "position": pos(seq((0, 0, 0, 0), (0.25, 0, -2, 0), (1.3, 0, -2, 0), (1.6, 0, 0, 0)))},
         "abdomen": {"rotation": lin(osc(1.6, (9, 0, 0), base=(10, 0, 0), cycles=6))}}
    both(osc(1.6, (0, 0, 15), base=(0, 0, 8), cycles=13, n=4), "wing", b, fn=lin)
    both(osc(1.6, (0, 0, 13), base=(0, 0, 4), cycles=13, n=4, phase=0.12), "hindwing", b, fn=lin)
    a["dust"] = anim(1.6, b)
    # сел: крылья домиком, медленно раскрывает и складывает, чистит ус, перебирает брюшком
    sit = {"torso": {"rotation": rot({0: (-14, 0, 0), 0.6: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.4: (0, 3.4, 0), 0.6: (0, 3.0, 0)})}}
    both({0: (0, 0, 20), 0.35: (0, 0, 60), 0.6: (0, 12, MOTH_SIT)}, "wing", sit)
    both({0: (0, 0, 15), 0.35: (0, 0, 50), 0.6: (0, 10, MOTH_SIT - 6)}, "hindwing", sit)
    a["perch_in"] = anim(0.6, sit)
    L = 7.0
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (2.4, 0, 0, 0), (3.0, 0, 6, 0), (4.6, 0, 6, 0), (5.2, 0, 0, 0), (L, 0, 0, 0))), "position": pos({0: (0, 3.0, 0), L: (0, 3.0, 0)})},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (2.6, 0, 0, 0), (3.0, 16, 14, 0), (3.3, 22, 16, 0), (3.6, 14, 14, 0), (3.9, 22, 16, 0), (4.4, 0, 0, 0), (L, 0, 0, 0)))},
         "antenna_r": {"rotation": rot(seq((0, 0, 0, 0), (2.7, 0, 0, 0), (3.1, 46, 0, 18), (3.4, 60, 0, 18), (3.7, 44, 0, 18), (4.1, 58, 0, 18), (4.6, 0, 0, 0), (L, 0, 0, 0)))}}
    both(seq((0, 0, 12, MOTH_SIT), (0.9, 0, 4, 22), (1.6, 0, 12, MOTH_SIT), (2.4, 0, 8, 40), (3.0, 0, 12, MOTH_SIT), (4.8, 0, 12, MOTH_SIT + 4), (5.7, 0, 2, 12), (6.3, 0, 6, 26), (L, 0, 12, MOTH_SIT)), "wing", b)
    both(seq((0, 0, 10, MOTH_SIT - 6), (1.0, 0, 2, 16), (1.7, 0, 10, MOTH_SIT - 6), (2.5, 0, 6, 34), (3.1, 0, 10, MOTH_SIT - 6), (4.8, 0, 10, MOTH_SIT - 2), (5.8, 0, 0, 8), (6.4, 0, 4, 20), (L, 0, 10, MOTH_SIT - 6)), "hindwing", b)
    a["perch"] = anim(L, b, True)
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (0.1, -25, 0, 10), (0.22, 10, 0, -8), (0.35, 0, 0, 0))), "position": pos(seq((0, 0, 0, 0), (0.1, 0, -1.4, 1.4), (0.35, 0, 0, 0)))}}
    a["hurt"] = anim(0.35, b)
    # гибель: сорванным листком — штопор, крылья вверх сложены
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (0.35, 24, 140, 30), (0.7, 30, 290, 60), (1.0, 20, 380, 84)), "linear"), "position": pos({0: (0, 0, 0), 1.0: (0, 3, 0)}, "easeInQuad")}}
    both({0: (0, 0, 10), 0.4: (0, 0, 75), 0.7: (0, 0, 62), 1.0: (0, 0, 85)}, "wing", b)
    both({0: (0, 0, 6), 0.4: (0, 0, 70), 0.7: (0, 0, 56), 1.0: (0, 0, 80)}, "hindwing", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Скат Изнанки: волна идёт по крылу от плеча к кончику и по шлейфам; волна Пустоты, отскок, парение ---

def ray_anims_114():
    amb = {"fin_r": {"rotation": lin(osc(4.0, (8, 4, 0), base=(0, -10, 0), cycles=2))}, "fin_l": {"rotation": lin(osc(4.0, (8, -4, 0), base=(0, 10, 0), phase=0.1, cycles=2))}}
    for i, amp in enumerate((6, 9, 13)):
        amb[f"tail{i + 1}"] = {"rotation": lin(osc(4.0, (3 + i, amp, 0), phase=-0.15 * i))}
    for sd, m in (("r", 1), ("l", -1)):
        amb[f"stream_{sd}"] = {"rotation": lin(osc(4.0, (5, 7 * m, 0), phase=0.1, cycles=1))}
        amb[f"stream_tip_{sd}"] = {"rotation": lin(osc(4.0, (9, 12 * m, 0), phase=-0.1, cycles=1))}
    a = {"ambient": anim(4.0, amb, True)}

    def wave(L, amps, bob, lift=(6, 3, 3), n=1):
        """Взмах: каждое звено отстаёт от предыдущего — волна от плеча к кончику; к низу взмаха крыло разворачивается носком."""
        b = {"body": {"position": pos(osc(L, (0, bob, 0), phase=0.02, cycles=n), "linear"), "rotation": lin(osc(L, (2.2, 0, 0), phase=0.25, cycles=n))}}
        for i, (bone, amp) in enumerate((("wing", amps[0]), ("wing_mid", amps[1]), ("wing_tip", amps[2]))):
            for sd, m in (("r", 1), ("l", -1)):
                fr = {}
                for k in range(12 * n + 1):
                    p = 2 * math.pi * (k / 12 - 0.13 * i)
                    fr[round(L * k / (12 * n), 3)] = (round(amp * 0.28 * math.cos(p), 3), 0, round(m * (lift[i] + amp * math.sin(p)), 3))
                b[f"{bone}_{sd}"] = {"rotation": lin(fr)}
        return b
    a["idle"] = anim(3.0, wave(3.0, (10, 14, 18), 1.0), True)
    a["walk"] = anim(1.8, wave(1.8, (17, 22, 28), 1.6), True)
    # ждёт хозяина (п. 4.121): завис низко, крылья раскрыты плоско, по ним идёт мелкая волна, хвост опущен
    a["hover"] = anim(4.0, wave(4.0, (5, 7, 11), 0.6, lift=(2, 0, -3)), True)
    a["hover"]["bones"]["tail1"] = {"rotation": lin(osc(4.0, (3, 6, 0), base=(-12, 0, 0)))}
    first = {k: {ch: list(fr.values())[0]["vector"] for ch, fr in v.items()} for k, v in a["hover"]["bones"].items()}
    a["hover_in"] = anim(0.6, {k: {ch: {"0.00": {"vector": [0, 0, 0], "easing": "easeInOutSine"}, "0.60": {"vector": v, "easing": "easeInOutSine"}} for ch, v in chs.items()}
                               for k, chs in first.items()})
    # пике: крылья сложены назад и вверх, хвост вытянут; к концу распахнуты — тормозит
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.2, -14, 0, 0), (0.45, 24, 0, 0), (1.15, 22, 0, 0), (1.35, -16, 0, 0), (1.7, 0, 0, 0)))},
         "tail1": {"rotation": rot(hold(0.45, 1.15, 1.7, -12, 0, 0))}, "tail2": {"rotation": rot(hold(0.5, 1.2, 1.7, -6, 0, 0))}}
    both(seq((0, 0, 0, 2), (0.2, 0, -8, 34), (0.45, 0, 28, 26), (1.15, 0, 26, 28), (1.35, 0, -6, -22), (1.7, 0, 0, 2)), "wing", b)
    both(seq((0, 0, 0, 0), (0.2, 0, 0, 24), (0.45, 0, 14, 10), (1.15, 0, 14, 12), (1.38, 0, 0, -26), (1.7, 0, 0, 0)), "wing_mid", b)
    both(seq((0, 0, 0, 0), (0.2, 0, 0, 20), (0.45, 0, 12, 6), (1.15, 0, 12, 8), (1.42, 0, 0, -30), (1.7, 0, 0, 0)), "wing_tip", b)
    a["dive"] = anim(1.7, b)
    # отскок после тарана: встал на дыбы, перевернулся через хвост, выровнялся
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.12, 12, 0, 0), (0.45, -95, 0, 0), (0.8, -250, 0, 0), (1.15, -360, 0, 0)), "easeInOutQuad")},
         "root": {"position": pos(seq((0, 0, 0, 0), (0.5, 0, -9, 4), (0.85, 0, -7, 6), (1.15, 0, 0, 0)))},
         "tail1": {"rotation": rot(seq((0, 0, 0, 0), (0.3, 30, 0, 0), (0.7, 34, 0, 0), (1.15, 0, 0, 0)))}, "tail2": {"rotation": rot(seq((0, 0, 0, 0), (0.35, 26, 0, 0), (0.75, 30, 0, 0), (1.15, 0, 0, 0)))}}
    both(seq((0, 0, 0, 2), (0.15, 0, -10, 40), (0.5, 0, 0, -20), (0.85, 0, 0, 24), (1.15, 0, 0, 2)), "wing", b)
    both(seq((0, 0, 0, 0), (0.2, 0, 0, 30), (0.55, 0, 0, -24), (0.9, 0, 0, 20), (1.15, 0, 0, 0)), "wing_mid", b)
    a["rebound"] = anim(1.15, b)
    # волна Пустоты: крылья вверх чашей, дрожат, копят — и бьют вниз; хвост хлещет
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -22, 0, 0), (0.95, -26, 0, 0), (1.1, 18, 0, 0), (1.4, 6, 0, 0), (1.8, 0, 0, 0))),
                  "position": pos(seq((0, 0, 0, 0), (0.4, 0, -2.5, 0), (0.95, 0, -3.2, 0), (1.1, 0, 2.6, 0), (1.8, 0, 0, 0)))},
         "tail1": {"rotation": rot(seq((0, 0, 0, 0), (0.5, -26, 0, 0), (0.95, -30, 0, 0), (1.15, 30, 0, 0), (1.8, 0, 0, 0)))},
         "tail2": {"rotation": rot(seq((0, 0, 0, 0), (0.55, -22, 0, 0), (1.0, -26, 0, 0), (1.22, 34, 0, 0), (1.8, 0, 0, 0)))},
         "tail3": {"rotation": rot(seq((0, 0, 0, 0), (0.6, -20, 0, 0), (1.05, -24, 0, 0), (1.3, 36, 0, 0), (1.8, 0, 0, 0)))}}
    both(seq((0, 0, 0, 6), (0.4, 0, 0, 44), (0.55, 0, 0, 40), (0.7, 0, 0, 46), (0.82, 0, 0, 42), (0.95, 0, 0, 50), (1.1, 0, 0, -38), (1.35, 0, 0, -26), (1.8, 0, 0, 6)), "wing", b)
    both(seq((0, 0, 0, 3), (0.4, 0, 0, 30), (0.95, 0, 0, 34), (1.14, 0, 0, -34), (1.4, 0, 0, -20), (1.8, 0, 0, 3)), "wing_mid", b)
    both(seq((0, 0, 0, 3), (0.4, 0, 0, 26), (0.95, 0, 0, 30), (1.18, 0, 0, -42), (1.45, 0, 0, -16), (1.8, 0, 0, 3)), "wing_tip", b)
    a["pulse"] = anim(1.8, b)
    b = wave(2.4, (14, 18, 22), 0.6)
    b["body"]["rotation"] = rot(seq((0, 0, 0, 0), (0.4, 0, 0, 20), (1.6, 0, 0, 340), (2.4, 0, 0, 360)))
    a["roll"] = anim(2.4, b)
    # парит: крылья раскинуты и чуть подняты, подрагивают лишь кончики
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.5, -7, 0, 0), (2.2, -5, 0, 0), (3.0, 0, 0, 0)))}}
    both(seq((0, 0, 0, 6), (0.5, 0, 0, 12), (2.4, 0, 0, 12), (3.0, 0, 0, 6)), "wing", b)
    both(seq((0, 0, 0, 3), (0.5, 0, 0, 8), (2.4, 0, 0, 8), (3.0, 0, 0, 3)), "wing_mid", b)
    both(osc(3.0, (0, 0, 5), base=(0, 0, 12), cycles=5), "wing_tip", b, fn=lin)
    a["soar"] = anim(3.0, b)
    a["hurt"] = anim(0.35, {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.1, -14, 0, 8), (0.22, 5, 0, -4), (0.35, 0, 0, 0)))}, "tail1": {"rotation": rot(seq((0, 0, 0, 0), (0.12, 24, 0, 0), (0.35, 0, 0, 0)))}})
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 8, 0, 70), (1.0, 18, 0, 200)), "easeInQuad")}, "root": {"position": pos({0: (0, 0, 0), 1.0: (0, 6, 0)}, "easeInQuad")},
         "tail1": {"rotation": rot(seq((0, 0, 0, 0), (1.0, -28, 0, 0)))}, "tail2": {"rotation": rot(seq((0, 0, 0, 0), (1.0, -24, 0, 0)))}}
    both({0: (0, 0, 2), 0.3: (0, 0, 24), 1.0: (0, 0, -34)}, "wing", b)
    both({0: (0, 0, 0), 0.35: (0, 0, 22), 1.0: (0, 0, -32)}, "wing_mid", b)
    both({0: (0, 0, 0), 0.4: (0, 0, 20), 1.0: (0, 0, -30)}, "wing_tip", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Шепчущий ---

def plus_whisperer(a):
    A, Hd = (-12, 0, 6), (15, 0, 0)     # руки в покое
    m = lambda f: mirror(f)
    # второй удар: левая рука когтями наотмашь снизу-сбоку, тело вслед
    a["rake"] = anim(0.7, {
        "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.2, -4, -26, 0), (0.4, 12, 24, 0), (0.7, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.2, 4, 20, 0), (0.4, 0, -18, 0), (0.7, 0, 0, 0)))},
        "root": {"position": pos(seq((0, 0, 0, 0), (0.4, 0, -0.6, -2.4), (0.7, 0, 0, 0)))},
        "arm_l": {"rotation": rot(seq((0, -12, 0, -6), (0.2, -60, -30, -62), (0.4, -82, 40, 18), (0.55, -50, 24, 8), (0.7, -12, 0, -6)), "easeInOutBack")},
        "hand_l": {"rotation": rot(seq((0, 15, 0, 0), (0.2, -34, 0, 0), (0.4, 30, 0, 0), (0.7, 15, 0, 0)))},
        "arm_r": {"rotation": rot(seq((0, -12, 0, 6), (0.25, 14, 0, 26), (0.7, -12, 0, 6)))}})
    # проклятие: обе ладони к цели, пальцы дрожат, венец осколков раскручивается и собирается к рукам, толчок на 0.72 с
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (0.35, -10, 0, 0), (0.65, -13, 0, 0), (0.78, 12, 0, 0), (1.2, 6, 0, 0), (1.6, 0, 0, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.35, -8, 0, 10), (0.55, -8, 0, -10), (0.78, 14, 0, 0), (1.2, 8, 0, 0), (1.6, 0, 0, 0)))},
         "root": {"position": pos(seq((0, 0, 0, 0), (0.6, 0, -2.2, 0.6), (0.78, 0, -1.2, -1.4), (1.6, 0, 0, 0)))},
         "shards": {"scale": scl(seq((0, 1, 1, 1), (0.6, 0.62, 1, 0.62), (0.78, 1.7, 1, 1.7), (1.6, 1, 1, 1))), "rotation": lin(seq((0, 0, 0, 0), (0.8, 0, 420, 0), (1.6, 0, 540, 0)))}}
    both(seq((0, *A), (0.35, -118, 12, 26), (0.65, -124, 12, 22), (0.78, -92, -8, 4), (1.2, -88, -6, 6), (1.6, *A)), "arm", b)
    both(seq((0, *Hd), (0.35, -40, 0, 0), (0.45, -52, 0, 6), (0.55, -38, 0, -6), (0.65, -52, 0, 0), (0.78, 8, 0, 0), (1.2, 0, 0, 0), (1.6, *Hd)), "hand", b)
    a["curse"] = anim(1.6, b)
    # возник за спиной: нить дыма снизу вверх разворачивается в фигуру, руки раскрываются
    b = {"root": {"scale": scl(seq((0, 0.1, 1.7, 0.1), (0.12, 0.35, 1.45, 0.35), (0.3, 1.14, 0.94, 1.14), (0.45, 1, 1, 1), (0.7, 1, 1, 1)), "easeOutQuad"),
                  "position": pos(seq((0, 0, 3, 0), (0.3, 0, -1, 0), (0.7, 0, 0, 0)))},
         "torso": {"rotation": rot(seq((0, 24, 0, 0), (0.3, -8, 0, 0), (0.7, 0, 0, 0)))}, "neck": {"rotation": rot(seq((0, 40, 0, 0), (0.3, 20, 0, 0), (0.45, -12, 0, 0), (0.7, 0, 0, 0)))}}
    both(seq((0, -40, 30, -40), (0.3, -46, 0, 62), (0.5, -30, 0, 40), (0.7, *A)), "arm", b)
    both(seq((0, 0, 0, 0), (0.3, -30, 0, 0), (0.7, *Hd)), "hand", b)
    a["appear"] = anim(0.7, b)
    # манит: ладонь вверх, коготь подзывает трижды, голова набок
    a["beckon"] = anim(2.4, {
        "arm_l": {"rotation": rot(seq((0, -12, 0, -6), (0.5, -76, -14, -14), (1.9, -74, -14, -14), (2.4, -12, 0, -6)))},
        "hand_l": {"rotation": rot(seq((0, 15, 0, 0), (0.5, -12, 0, 0), (0.75, -62, 0, 0), (1.0, -12, 0, 0), (1.25, -62, 0, 0), (1.5, -12, 0, 0), (1.75, -62, 0, 0), (2.4, 15, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 4, 8, -18), (1.9, 6, 8, -20), (2.4, 0, 0, 0)))}, "torso": {"rotation": rot(hold(0.5, 1.9, 2.4, 6, 10, 0))}})
    # дёргается: голова рывками, плечо вздрагивает
    a["twitch"] = anim(1.4, {
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.08, 6, 0, 34), (0.3, 6, 0, 34), (0.36, -12, 26, -12), (0.62, -12, 26, -12), (0.68, 10, -20, 20), (0.8, 10, -20, 20), (0.95, 0, 0, 0), (1.4, 0, 0, 0)), "linear")},
        "arm_r": {"rotation": rot(seq((0, -12, 0, 6), (0.32, -12, 0, 6), (0.4, -30, 0, 16), (0.5, -8, 0, 4), (0.66, -26, 0, 14), (0.9, -12, 0, 6), (1.4, -12, 0, 6)), "linear")},
        "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.36, -3, 6, 0), (0.7, 3, -6, 0), (1.0, 0, 0, 0), (1.4, 0, 0, 0)))}})
    # парит полосами: лоскуты сносит назад сильнее — наклон лоскутов в ходьбе
    for i in range(6):
        a["walk"]["bones"][f"tat_{i}"] = {"rotation": lin(osc(1.2, (10, 0, 0) if i < 4 else (0, 0, 10), base=(26, 0, 0) if i < 4 else (14, 0, 0), phase=i * 0.17, cycles=2))}
    return a


# --- Опухоль: прорастает из земли, хлюпает, озирается, отрыгивает ---

def plus_tumor(a):
    b = {"root": {"scale": scl(seq((0, 0.25, 0.03, 0.25), (0.3, 0.55, 0.22, 0.55), (0.45, 0.5, 0.3, 0.5), (0.85, 0.95, 0.62, 0.95), (1.0, 0.86, 0.72, 0.86), (1.35, 1.1, 1.12, 1.1), (1.6, 0.98, 0.97, 0.98), (1.8, 1, 1, 1)))},
         "pustules": {"scale": scl(seq((0, 0.1, 0.1, 0.1), (1.1, 0.3, 0.3, 0.3), (1.4, 1.5, 1.5, 1.5), (1.8, 1, 1, 1)))},
         "maw": {"scale": scl(seq((0, 1, 0.3, 1), (1.2, 1, 0.4, 1), (1.45, 1.12, 1.9, 1), (1.8, 1, 1, 1)))}}
    for i in range(3):
        b[f"stalk_{i}"] = {"scale": scl(seq((0, 0.6, 0.05, 0.6), (1.0 + 0.1 * i, 0.6, 0.1, 0.6), (1.3 + 0.12 * i, 1.1, 1.25, 1.1), (1.8, 1, 1, 1))),
                           "rotation": rot(seq((0, 60, 0, 0), (1.3 + 0.1 * i, -18, 30 - 30 * i, 0), (1.8, 0, 0, 0)))}
    for i in range(4):
        b[f"tent_{i}"] = {"rotation": rot(seq((0, 0, 0, 0), (0.8, -70, 0, 0), (1.2 + 0.08 * i, -60, 0, 0), (1.5 + 0.08 * i, 14, 0, 0), (1.8, 0, 0, 0))), "scale": scl(seq((0, 1, 1, 0.15), (0.8, 1, 1, 0.5), (1.4, 1, 1, 1.1), (1.8, 1, 1, 1)))}
    a["grow_in"] = anim(1.8, b)
    a["grow"] = a["idle"]
    # жуёт: пасть перекатывает добычу, по телу идёт комок, глаза жмурятся вниз
    b = {"maw": {"scale": scl(seq((0, 1, 1, 1), (0.3, 1.08, 1.7, 1), (0.5, 1, 0.7, 1), (0.7, 1.1, 1.5, 1), (0.9, 1, 0.7, 1), (1.1, 1.1, 1.5, 1), (1.35, 0.95, 0.55, 1), (2.2, 1, 1, 1)))},
         "mass": {"scale": scl(seq((0, 1, 1, 1), (0.5, 1.04, 0.96, 1.04), (0.9, 0.98, 1.03, 0.98), (1.35, 1.07, 0.93, 1.07), (1.7, 0.96, 1.05, 0.96), (2.2, 1, 1, 1)))},
         "sac": {"scale": scl(seq((0, 1, 1, 1), (1.4, 1, 1, 1), (1.75, 1.3, 1.25, 1.35), (2.2, 1, 1, 1)))}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot(seq((0, 0, 0, 0), (0.3, 24, 0, 8 - 8 * i), (1.1, 28, 0, 8 - 8 * i), (1.5, -14, 0, 0), (2.2, 0, 0, 0)))}
    a["gulp"] = anim(2.2, b)
    # озирается: глаза расходятся в разные стороны, сходятся, один заглядывает в пасть
    a["peer"] = anim(3.0, {
        "stalk_0": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 0, 70, 12), (1.2, 0, 60, 12), (1.6, -10, -30, 0), (2.3, -10, -30, 0), (3.0, 0, 0, 0)))},
        "stalk_1": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 0, -75, -12), (1.2, 0, -60, -12), (1.6, -10, 24, 0), (2.3, -10, 24, 0), (3.0, 0, 0, 0)))},
        "stalk_2": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 34, 0, 0), (1.3, 38, 0, 14), (1.7, -8, 0, 0), (3.0, 0, 0, 0)))}})
    # отрыжка: раздулась, качнулась назад — и выдохнула
    b = {"mass": {"scale": scl(seq((0, 1, 1, 1), (0.6, 1.09, 1.07, 1.09), (0.72, 0.93, 0.95, 0.93), (1.0, 1.03, 1.0, 1.03), (1.4, 1, 1, 1))), "rotation": rot(seq((0, 0, 0, 0), (0.55, -7, 0, 0), (0.75, 8, 0, 0), (1.4, 0, 0, 0)))},
         "maw": {"scale": scl(seq((0, 1, 1, 1), (0.6, 0.96, 0.6, 1), (0.74, 1.25, 2.1, 1), (1.05, 1.1, 1.3, 1), (1.4, 1, 1, 1)))},
         "pustules": {"scale": scl(seq((0, 1, 1, 1), (0.6, 1.4, 1.4, 1.4), (0.8, 0.8, 0.8, 0.8), (1.4, 1, 1, 1)))}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot(seq((0, 0, 0, 0), (0.55, 12, 0, 0), (0.76, -30, 0, 10 - 10 * i), (1.4, 0, 0, 0)))}
    a["burp"] = anim(1.4, b)
    return a


# --- Грозовик: разряд вокруг — кольца разлетаются; вихрь; встряхнулся — брызги ---

def plus_storm_wisp(a):
    flick = lambda L, ph: scl({round(L * k / 8, 3): ((1, 0.15, 1) if (k + ph) % 3 == 0 else (1, 1.25, 1)) for k in range(9)}, "linear")
    a["nova"] = anim(0.8, {
        "core": {"scale": scl(seq((0, 1, 1, 1), (0.1, 0.55, 0.55, 0.55), (0.2, 1.9, 1.9, 1.9), (0.45, 0.8, 0.8, 0.8), (0.8, 1, 1, 1)))},
        "ring": {"scale": scl(seq((0, 1, 1, 1), (0.1, 0.6, 1, 0.6), (0.24, 2.4, 1, 2.4), (0.8, 1, 1, 1))), "rotation": lin(seq((0, 0, 0, 0), (0.8, 0, 540, 0)))},
        "ring2": {"scale": scl(seq((0, 1, 1, 1), (0.1, 0.6, 1, 0.6), (0.28, 2.1, 1, 2.1), (0.8, 1, 1, 1))), "rotation": lin(seq((0, 0, 0, 0), (0.8, 0, -540, 0)))},
        "shards": {"scale": scl(seq((0, 1, 1, 1), (0.1, 0.7, 1, 0.7), (0.26, 1.8, 1, 1.8), (0.8, 1, 1, 1)))},
        "cloud": {"scale": scl(seq((0, 1, 1, 1), (0.1, 1.12, 0.86, 1.12), (0.22, 0.88, 1.14, 0.88), (0.45, 1.05, 0.96, 1.05), (0.8, 1, 1, 1))),
                  "position": pos(seq((0, 0, 0, 0), (0.1, 0, 0.8, 0), (0.22, 0, -2.2, 0), (0.8, 0, 0, 0)))},
        "bolts": {"scale": flick(0.8, 1)}})
    a["swirl"] = anim(2.0, {
        "cloud": {"rotation": rot(seq((0, 0, 0, 0), (0.3, 0, -20, 0), (1.5, 0, 380, 0), (2.0, 0, 360, 0))), "scale": scl(seq((0, 1, 1, 1), (0.8, 1.12, 0.92, 1.12), (1.5, 1.06, 0.97, 1.06), (2.0, 1, 1, 1)))},
        "shards": {"scale": scl(seq((0, 1, 1, 1), (0.8, 1.35, 1, 1.35), (2.0, 1, 1, 1))), "position": pos(seq((0, 0, 0, 0), (0.8, 0, -1.6, 0), (2.0, 0, 0, 0)))},
        "core": {"position": pos(seq((0, 0, 0, 0), (0.8, 0, -1.2, 0), (2.0, 0, 0, 0)))}})
    a["fizz"] = anim(1.2, {
        "cloud": {"rotation": lin(seq((0, 0, 0, 0), (0.1, 0, 0, 9), (0.2, 0, 0, -9), (0.3, 0, 0, 8), (0.4, 0, 0, -8), (0.5, 0, 0, 6), (0.6, 0, 0, -5), (0.75, 0, 0, 3), (1.2, 0, 0, 0)))},
        "bolts": {"scale": flick(1.2, 0)}, "core": {"scale": scl(osc(1.2, (0.14, 0.14, 0.14), base=(1, 1, 1), cycles=5), "linear")},
        "root": {"position": pos(seq((0, 0, 0, 0), (0.3, 0, -1.2, 0), (0.7, 0, 0.6, 0), (1.2, 0, 0, 0)))}})
    # летит: туча отстаёт от ядра, осколки сносит
    a["walk"]["bones"]["cloud"] = {"rotation": rot(seq((0, -9, 0, 2), (0.75, -12, 0, -2), (1.5, -9, 0, 2)))}
    a["walk"]["bones"]["shards"] = {"position": pos({0: (0, 0, 1.6), 1.5: (0, 0, 1.6)})}
    return a


# --- Привратник: удар щитом, постукивает копьём, озирает зал ---

def plus_sentinel(a):
    S, F, SP = a["idle"]["bones"].get("arm_l"), a["idle"]["bones"].get("forearm_l"), None
    first = lambda ch, d=(0, 0, 0): tuple(ch["rotation"][min(ch["rotation"], key=float)]["vector"]) if ch and "rotation" in ch else d
    al, fl = first(S), first(F)
    ar, fr, sp = (first(a["idle"]["bones"].get(k)) for k in ("arm_r", "forearm_r", "spear"))
    a["bash"] = anim(0.8, {
        "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.22, -6, -26, 0), (0.38, 14, 30, 0), (0.55, 10, 22, 0), (0.8, 0, 0, 0))), "position": pos(seq((0, 0, 0, 0), (0.22, 0, 0.6, 1.4), (0.38, 0, 0.4, -3), (0.8, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.22, 0, 22, 0), (0.38, -8, -24, 0), (0.8, 0, 0, 0)))},
        "arm_l": {"rotation": rot(seq((0, *al), (0.22, -30, -10, -30), (0.38, -86, 18, 8), (0.55, -80, 14, 4), (0.8, *al)), "easeInOutQuad")},
        "forearm_l": {"rotation": rot(seq((0, *fl), (0.22, -70, 0, 0), (0.38, -12, 0, 0), (0.55, -18, 0, 0), (0.8, *fl)))},
        "leg_l": {"rotation": rot(seq((0, 0, 0, 0), (0.38, -26, 0, 0), (0.55, -22, 0, 0), (0.8, 0, 0, 0)))}, "leg_r": {"rotation": rot(seq((0, 0, 0, 0), (0.38, 20, 0, 0), (0.55, 18, 0, 0), (0.8, 0, 0, 0)))}})
    # пристукнул древком трижды: рука приподнимает копьё и роняет
    lift = lambda k: (ar[0] - 14 * k, ar[1], ar[2])
    a["tap"] = anim(1.8, {
        "arm_r": {"rotation": rot({0: ar, 0.3: lift(1), 0.42: ar, 0.7: lift(1), 0.82: ar, 1.1: lift(1.3), 1.22: ar, 1.8: ar})},
        "spear": {"position": pos(seq((0, 0, 0, 0), (0.3, 0, -1.6, 0), (0.42, 0, 0, 0), (0.7, 0, -1.6, 0), (0.82, 0, 0, 0), (1.1, 0, -2.2, 0), (1.22, 0, 0, 0), (1.8, 0, 0, 0)))},
        "torso": {"position": pos(seq((0, 0, 0, 0), (0.3, 0, -0.3, 0), (0.42, 0, 0.3, 0), (0.7, 0, -0.3, 0), (0.82, 0, 0.3, 0), (1.1, 0, -0.4, 0), (1.22, 0, 0.5, 0), (1.8, 0, 0, 0)))}})
    a["scan"] = anim(2.8, {
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 4, 48, 0), (1.1, 4, 48, 0), (1.7, 4, -48, 0), (2.2, 4, -48, 0), (2.8, 0, 0, 0)))},
        "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 0, 14, 0), (1.1, 0, 14, 0), (1.7, 0, -14, 0), (2.2, 0, -14, 0), (2.8, 0, 0, 0)))},
        "crown": {"position": pos(seq((0, 0, 0, 0), (0.6, 0, -0.8, 0), (2.2, 0, -0.8, 0), (2.8, 0, 0, 0)))}})
    return a


# --- Друзник: выстрел осколками, выглядывает, потягивается, греет друзу ---

def plus_shardback(a):
    stride(a, 1.4)
    legs = ("leg_f_r", "leg_f_l", "leg_h_r", "leg_h_l")
    # выстрел: приник, друза вздувается и дрожит, кристаллы разлетаются в стороны и встают на место
    b = {"body": {"position": pos(seq((0, 0, 0, 0), (0.2, 0, 1.6, 0), (0.32, 0, -1.8, 0), (0.6, 0, 0.4, 0), (1.0, 0, 0, 0))), "rotation": rot(seq((0, 0, 0, 0), (0.2, 5, 0, 0), (0.32, -8, 0, 0), (1.0, 0, 0, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.2, 20, 0, 0), (0.34, -24, 0, 0), (1.0, 0, 0, 0)))}, "jaw": {"rotation": rot(seq((0, 0, 0, 0), (0.34, 30, 0, 0), (0.6, 22, 0, 0), (1.0, 0, 0, 0)))},
         "druse": {"scale": scl(seq((0, 1, 1, 1), (0.2, 0.86, 0.8, 0.86), (0.32, 1.3, 1.45, 1.3), (0.55, 0.96, 0.95, 0.96), (1.0, 1, 1, 1)))}}
    for i, (x, z) in enumerate(((0, -1), (-3, 2), (3, 1.5), (-1.5, -4.4), (2.6, -3.8), (-4, -1.6), (1, 4.4), (-2.2, 4.8), (4, 4))):
        n = math.hypot(x, z) or 1
        b[f"crystal_{i}"] = {"position": pos(seq((0, 0, 0, 0), (0.22, 0, 0.6, 0), (0.34, 1.6 * x / n, -1.5, 1.6 * z / n), (0.62, 0, 0.3, 0), (1.0, 0, 0, 0)))}
    for leg in legs:
        b[leg] = {"position": pos(seq((0, 0, 0, 0), (0.2, 0, -0.8, 0), (0.32, 0, 0, 0), (1.0, 0, 0, 0)))}
    a["burst"] = anim(1.0, b)
    # выглядывает: втянул голову, медленно высунул, посмотрел по сторонам
    a["peek"] = anim(2.8, {"neck": {"position": pos(seq((0, 0, 0, 0), (0.25, 0, 0.4, 4.2), (0.8, 0, 0.4, 4.2), (1.3, 0, -0.4, -0.6), (2.3, 0, -0.4, -0.6), (2.8, 0, 0, 0))),
                                    "rotation": rot(seq((0, 0, 0, 0), (0.8, -8, 0, 0), (1.3, -14, 0, 0), (1.6, -12, 26, 0), (1.9, -12, 26, 0), (2.2, -12, -24, 0), (2.4, -12, -24, 0), (2.8, 0, 0, 0)))},
                           "body": {"position": pos(seq((0, 0, 0, 0), (0.25, 0, 0.8, 0), (0.8, 0, 0.8, 0), (1.3, 0, -0.4, 0), (2.8, 0, 0, 0)))}})
    # потягивается: передние лапы вперёд, зад вверх, зевок; хвост дрожит
    b = {"body": {"rotation": rot(hold(0.6, 1.6, 2.2, 11, 0, 0)), "position": pos(hold(0.6, 1.6, 2.2, 0, 0.6, 0))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.6, -30, 0, 0), (1.6, -34, 0, 0), (2.2, 0, 0, 0)))}, "jaw": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 6, 0, 0), (1.1, 36, 0, 0), (1.5, 34, 0, 0), (1.8, 0, 0, 0), (2.2, 0, 0, 0)))},
         "tail": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 26, 0, 0), (1.0, 26, 8, 0), (1.2, 26, -8, 0), (1.4, 26, 8, 0), (2.2, 0, 0, 0)))}}
    both(hold(0.6, 1.6, 2.2, -38, 0, 0), "leg_f", b)
    both(hold(0.6, 1.6, 2.2, 14, 0, 0), "leg_h", b)
    a["stretch"] = anim(2.2, b)
    return a


# --- Хранитель: взмах рукой наотмашь, слушает лес, тянется к свету ---

def plus_keeper(a):
    R, F = (0, 0, 6), (-10, 0, 0)
    stride(a, 1.4)
    # бежит вперевалку: корпус вперёд, руки-ветви машут широко, на каждый шаг тело тяжело проседает
    L = 1.0
    b = {"torso": {"rotation": lin(osc(L, (2, 7, 6), base=(12, 0, 0))), "position": pos(osc(L, (0, 0.9, 0), cycles=2), "linear")},
         "neck": {"rotation": lin(osc(L, (3, -6, -4), base=(-10, 0, 0)))},
         "leg_r": {"rotation": lin(osc(L, (36, 0, 0)))}, "leg_l": {"rotation": lin(osc(L, (-36, 0, 0)))},
         "shin_r": {"rotation": lin(osc(L, (24, 0, 0), base=(24, 0, 0), phase=0.25))},
         "shin_l": {"rotation": lin(osc(L, (24, 0, 0), base=(24, 0, 0), phase=0.75))},
         "arm_r": {"rotation": lin(osc(L, (-34, 0, 4), base=(4, 0, 12)))}, "arm_l": {"rotation": lin(osc(L, (34, 0, 4), base=(4, 0, -12)))}}
    both(osc(L, (8, 0, 0), base=(-30, 0, 0), cycles=2), "forearm", b, fn=lin)
    a["run"] = anim(L, b, True)
    a["swipe"] = anim(1.2, {
        "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -4, 34, 0), (0.6, 10, -30, 0), (0.85, 8, -24, 0), (1.2, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 0, -24, 0), (0.6, 4, 22, 0), (1.2, 0, 0, 0)))},
        "arm_r": {"rotation": rot(seq((0, *R), (0.4, -70, 40, 64), (0.6, -78, -42, 0), (0.85, -50, -30, 0), (1.2, *R)), "easeInOutQuad")},
        "forearm_r": {"rotation": rot(seq((0, *F), (0.4, -40, 0, 0), (0.6, -4, 0, 0), (1.2, *F)))},
        "arm_l": {"rotation": rot(seq((0, 0, 0, -6), (0.5, 20, 0, -26), (1.2, 0, 0, -6)))},
        "canopy": {"rotation": rot(seq((0, 0, 0, 0), (0.45, 0, 0, 6), (0.65, 4, 0, -9), (0.9, 0, 0, 4), (1.2, 0, 0, 0)))},
        "leg_r": {"rotation": rot(seq((0, 0, 0, 0), (0.5, -14, 0, 0), (0.85, -14, 0, 0), (1.2, 0, 0, 0)))}})
    # слушает: ладонь к «уху», голова набок, ветви кроны прядают
    a["listen"] = anim(3.0, {
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 6, -22, 16), (2.3, 6, -26, 18), (3.0, 0, 0, 0)))},
        "arm_r": {"rotation": rot(seq((0, *R), (0.7, -120, -10, -14), (2.3, -122, -10, -14), (3.0, *R)))}, "forearm_r": {"rotation": rot(seq((0, *F), (0.7, -70, 0, 0), (2.3, -72, 0, 0), (3.0, *F)))},
        "branch_r": {"rotation": rot(seq((0, 0, 0, 0), (1.0, 0, 0, 10), (1.3, 0, 0, -6), (1.6, 0, 0, 8), (3.0, 0, 0, 0)))}, "branch_l": {"rotation": rot(seq((0, 0, 0, 0), (1.2, 0, 0, -10), (1.5, 0, 0, 6), (1.8, 0, 0, -8), (3.0, 0, 0, 0)))},
        "torso": {"rotation": rot(hold(0.7, 2.3, 3.0, 4, 0, 5))}})
    # тянется к свету: руки-ветви вверх и в стороны, крона раскрывается, с дрожью листвы опускается
    b = {"torso": {"rotation": rot(hold(0.9, 2.2, 3.0, -9, 0, 0)), "position": pos(hold(0.9, 2.2, 3.0, 0, -1, 0))}, "neck": {"rotation": rot(hold(0.9, 2.2, 3.0, -20, 0, 0))},
         "canopy": {"scale": scl(seq((0, 1, 1, 1), (0.9, 1.08, 1.06, 1.08), (2.2, 1.09, 1.07, 1.09), (3.0, 1, 1, 1))), "rotation": lin(seq((0, 0, 0, 0), (0.9, 0, 0, 0), (1.1, 0, 0, 3), (1.3, 0, 0, -3), (1.5, 0, 0, 3), (1.7, 0, 0, -3), (1.9, 0, 0, 2), (3.0, 0, 0, 0)))}}
    both(seq((0, *R), (0.9, -150, 0, -34), (2.2, -154, 0, -36), (3.0, *R)), "arm", b)
    both(seq((0, *F), (0.9, -14, 0, 0), (2.2, -10, 0, 0), (3.0, *F)), "forearm", b)
    a["bask"] = anim(3.0, b)
    return a


# --- Порченый зверь: удар лапой, оскал, чешется; галоп ---

def plus_beast(a):
    a["run"] = anim(0.52, gallop(0.52, ("f", "h"), 52, 50, 58, rock=6, leap=2.4, tail=("tail1", "tail2", "tail3")), True)
    a["run"]["bones"]["jaw"] = {"rotation": rot(seq((0, 8, 0, 0), (0.26, 20, 0, 0), (0.52, 8, 0, 0)))}
    # лапа: привстал, правая наискось сверху, голова вслед
    a["claw"] = anim(0.6, {
        "body": {"rotation": rot(seq((0, 0, 0, 0), (0.18, -16, 10, 0), (0.32, 6, -10, 0), (0.6, 0, 0, 0))), "position": pos(seq((0, 0, 0, 0), (0.32, 0, 0, -2), (0.6, 0, 0, 0)))},
        "leg_f_r": {"rotation": rot(seq((0, 0, 0, 0), (0.18, -104, 0, 22), (0.32, -8, 0, -14), (0.6, 0, 0, 0)))}, "shin_f_r": {"rotation": rot(seq((0, 0, 0, 0), (0.18, -26, 0, 0), (0.32, 4, 0, 0), (0.6, 0, 0, 0)))},
        "leg_f_l": {"rotation": rot(seq((0, 0, 0, 0), (0.18, -20, 0, 0), (0.32, 6, 0, 0), (0.6, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.18, -8, -16, 0), (0.32, 14, 18, 0), (0.6, 0, 0, 0)))}, "jaw": {"rotation": rot(seq((0, 0, 0, 0), (0.18, 30, 0, 0), (0.4, 14, 0, 0), (0.6, 0, 0, 0)))},
        "tail1": {"rotation": rot(seq((0, 0, 0, 0), (0.18, 14, 24, 0), (0.34, 10, -24, 0), (0.6, 0, 0, 0)))}})
    # оскал: припал к земле, холка дыбом, рычит — челюсть дрожит, хвост замер палкой
    b = {"body": {"position": pos(hold(0.35, 1.7, 2.1, 0, 1.2, 0)), "rotation": rot(hold(0.35, 1.7, 2.1, 7, 0, 0))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.35, 18, 0, 0), (0.8, 18, 9, 0), (1.3, 18, -9, 0), (1.7, 18, 0, 0), (2.1, 0, 0, 0)))},
         "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.35, 16, 0, 0), *((0.35 + 0.09 * k, 13 if k % 2 else 19, 0, 0) for k in range(1, 15)), (1.75, 14, 0, 0), (2.1, 0, 0, 0)))},
         "tail1": {"rotation": rot(hold(0.35, 1.7, 2.1, 26, 0, 0))}, "tail2": {"rotation": rot(hold(0.35, 1.7, 2.1, 8, 0, 0))}}
    both(hold(0.35, 1.7, 2.1, -16, 0, 6), "leg_f", b)
    both(hold(0.35, 1.7, 2.1, 26, 0, 0), "shin_f", b)
    a["snarl"] = anim(2.1, b)
    # чешется задней лапой за ухом
    a["scratch"] = anim(1.9, {
        "body": {"rotation": rot(hold(0.3, 1.5, 1.9, -5, 0, 11))}, "neck": {"rotation": rot(hold(0.3, 1.5, 1.9, 12, 26, -18))},
        "leg_h_r": {"rotation": lin(seq((0, 0, 0, 0), (0.3, -66, 0, 16), *((0.3 + 0.1 * k, -44 if k % 2 else -72, 0, 16) for k in range(1, 12)), (1.5, -60, 0, 14), (1.9, 0, 0, 0)))},
        "shin_h_r": {"rotation": rot(hold(0.3, 1.5, 1.9, 40, 0, 0))}, "tail1": {"rotation": lin(osc(1.9, (0, 12, 0), cycles=4))}})
    return a


def plus_mossback(a):
    a["run"] = anim(0.8, gallop(0.8, ("f", "b"), 36, 34, 40, body="torso", rock=5, leap=1.2, tail=("tail1", "tail2")), True)
    for sd, m in (("r", 1), ("l", -1)):
        a["run"]["bones"][f"ear_{sd}"] = {"rotation": rot(seq((0, 0, 0, 16 * m), (0.4, 0, 0, -30 * m), (0.8, 0, 0, 16 * m)))}
    a["run"]["bones"]["trunk1"] = {"rotation": rot(seq((0, -10, 0, 0), (0.4, -34, 0, 0), (0.8, -10, 0, 0)))}
    # зевает и садится на круп: передние ноги прямые, хоботок сворачивается
    b = {"torso": {"rotation": rot(hold(0.7, 2.6, 3.4, -17, 0, 0)), "position": pos(hold(0.7, 2.6, 3.4, 0, 2.6, 0))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 12, 0, 0), (1.2, -20, 0, 0), (1.8, -22, 0, 4), (2.3, 8, 0, 0), (2.6, 10, 0, 0), (3.4, 0, 0, 0)))},
         "trunk1": {"rotation": rot(seq((0, 0, 0, 0), (1.2, -60, 0, 0), (1.8, -66, 0, 0), (2.4, 0, 0, 0), (3.4, 0, 0, 0)))}, "trunk2": {"rotation": rot(seq((0, 0, 0, 0), (1.2, -70, 0, 0), (1.8, -80, 0, 0), (2.4, 0, 0, 0), (3.4, 0, 0, 0)))},
         "ear_r": {"rotation": rot(hold(1.2, 1.9, 3.4, 0, 0, 22))}, "ear_l": {"rotation": rot(hold(1.2, 1.9, 3.4, 0, 0, -22))}}
    both(hold(0.7, 2.6, 3.4, -62, 0, 10), "leg_b", b)
    both(hold(0.7, 2.6, 3.4, 30, 0, 0), "shin_b", b)
    both(hold(0.7, 2.6, 3.4, -6, 0, 0), "leg_f", b)
    a["sit"] = anim(3.4, b)
    # топает передней: земля дрожит, сад на спине подпрыгивает
    a["stomp"] = anim(1.5, {
        "leg_f_r": {"rotation": rot(seq((0, 0, 0, 0), (0.35, -46, 0, 0), (0.48, 0, 0, 0), (0.8, -46, 0, 0), (0.93, 0, 0, 0), (1.5, 0, 0, 0)))}, "shin_f_r": {"rotation": rot(seq((0, 0, 0, 0), (0.35, 50, 0, 0), (0.48, 0, 0, 0), (0.8, 50, 0, 0), (0.93, 0, 0, 0), (1.5, 0, 0, 0)))},
        "torso": {"position": pos(seq((0, 0, 0, 0), (0.35, 0, -0.6, 0), (0.5, 0, 0.8, 0), (0.62, 0, 0, 0), (0.8, 0, -0.6, 0), (0.95, 0, 0.8, 0), (1.1, 0, 0, 0), (1.5, 0, 0, 0)))},
        "garden": {"position": pos(seq((0, 0, 0, 0), (0.5, 0, 0, 0), (0.6, 0, -0.9, 0), (0.75, 0, 0, 0), (0.95, 0, 0, 0), (1.05, 0, -0.9, 0), (1.2, 0, 0, 0), (1.5, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.35, -10, 0, 0), (0.5, 12, 0, 0), (0.8, -10, 0, 0), (0.95, 12, 0, 0), (1.5, 0, 0, 0)))},
        "trunk1": {"rotation": rot(seq((0, 0, 0, 0), (0.35, -30, 0, 0), (0.55, 16, 0, 0), (0.8, -30, 0, 0), (1.0, 16, 0, 0), (1.5, 0, 0, 0)))}})
    return a


def plus_bruin(a):
    stride(a, 1.5)
    a["run"] = anim(0.66, gallop(0.66, ("f", "b"), 44, 42, 50, rock=7, leap=1.6), True)
    a["run"]["bones"]["jaw"] = {"rotation": rot(seq((0, 6, 0, 0), (0.33, 18, 0, 0), (0.66, 6, 0, 0)))}
    # трётся спиной: привстал на задние и качается вверх-вниз, глаза к небу
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.6, -58, 0, 0), (0.9, -56, 0, 7), (1.2, -60, 0, -7), (1.5, -56, 0, 7), (1.8, -60, 0, -7), (2.1, -56, 0, 5), (2.4, -58, 0, 0), (3.0, 0, 0, 0))),
                  "position": pos(seq((0, 0, 0, 0), (0.6, 0, 0, 0), (0.9, 0, 1.2, 0), (1.2, 0, -0.6, 0), (1.5, 0, 1.2, 0), (1.8, 0, -0.6, 0), (2.1, 0, 1.0, 0), (2.4, 0, 0, 0), (3.0, 0, 0, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 6, 0, 0), (1.2, 0, 0, 12), (1.8, 0, 0, -12), (2.4, 6, 0, 0), (3.0, 0, 0, 0)))}, "jaw": {"rotation": rot(hold(0.8, 2.2, 3.0, 14, 0, 0))}}
    both(hold(0.6, 2.4, 3.0, -34, 0, 20), "leg_f", b)
    both(hold(0.6, 2.4, 3.0, -34, 0, 0), "shin_f", b)
    both(hold(0.6, 2.4, 3.0, -10, 0, 4), "leg_b", b)
    a["rub"] = anim(3.0, b)
    return a


def fam_pose(a, name, pose, t, L, loop, easing="easeInOutSine"):
    """Поза фамильяра (п. 4.121): <name>_in — плавно лечь или сесть, <name> — петля. pose: кость → {канал: значение};
    loop: кость → {канал: кадры поверх позы} — что в петле шевелится."""
    f = {"rotation": rot, "position": pos}
    a[f"{name}_in"] = anim(t, {b: {ch: f[ch]({0: (0, 0, 0), t: v}, easing) for ch, v in chs.items()} for b, chs in pose.items()})
    out = {}
    for b in {**pose, **loop}:
        out[b] = {}
        for ch in {**pose.get(b, {}), **loop.get(b, {})}:
            base = pose.get(b, {}).get(ch, (0, 0, 0))
            fr = loop.get(b, {}).get(ch) or {0: (0, 0, 0), L: (0, 0, 0)}
            out[b][ch] = f[ch]({k: tuple(round(x + y, 3) for x, y in zip(base, v)) for k, v in fr.items()})
    a[name] = anim(L, out, True)


def fam_pair(name, rotation=None, position=None):
    """Зеркальная пара костей одной позы."""
    out = {f"{name}_r": {}, f"{name}_l": {}}
    if rotation:
        out[f"{name}_r"]["rotation"] = rotation
        out[f"{name}_l"]["rotation"] = (rotation[0], -rotation[1], -rotation[2])
    if position:
        out[f"{name}_r"]["position"] = position
        out[f"{name}_l"]["position"] = (-position[0], position[1], position[2])
    return out


def fam_charm(a, amp=6, cycles=2):
    """Кулон Узы качается всегда: у диких он спрятан вместе с ошейником."""
    L = a["ambient"]["animation_length"]
    a["ambient"]["bones"]["pendant"] = {"rotation": lin(osc(L, (amp, 0, amp * 0.6), cycles=cycles))}


def plus_stag(a):
    stride(a, 1.35)
    fam_charm(a)
    # рывок под всадником: рога вперёд, шея вытянута; ноги — из галопа
    a["charge"] = anim(0.8, {"neck": {"rotation": rot(seq((0, 0, 0, 0), (0.14, 46, 0, 0), (0.6, 42, 0, 0), (0.8, 0, 0, 0)))},
                             "skull": {"rotation": rot(seq((0, 0, 0, 0), (0.14, 24, 0, 0), (0.6, 24, 0, 0), (0.8, 0, 0, 0)))}})
    # лёжка: ноги подогнуты под тело, голова высоко, жуёт и смотрит по сторонам
    pose = {"body": {"position": (0, 10.3, 0)}, "neck": {"rotation": (-6, 0, 0)}, "tail": {"rotation": (14, 0, 0)},
            **fam_pair("leg_f", (-82, 0, 6), (-0.4, 10.4, 0)), **fam_pair("shin_f", (166, 0, 0)), **fam_pair("leg_b", (-72, 0, 8), (-0.6, 10.6, 0)), **fam_pair("shin_b", (164, 0, 0))}
    fam_pose(a, "rest", pose, 1.1, 6.0, {"body": {"position": osc(6.0, (0, 0.18, 0), cycles=2)},
                                       "neck": {"rotation": seq((0, 0, 0, 0), (1.2, 2, 20, 0), (2.6, 2, 22, 0), (3.4, 4, -4, 0), (4.6, 2, -18, 0), (5.4, 0, -6, 0), (6.0, 0, 0, 0))},
                                       "skull": {"rotation": seq((0, 0, 0, 0), (2.7, 0, 0, 0), (2.9, 5, 0, 3), (3.1, 0, 0, 0), (3.3, 5, 0, -3), (3.5, 0, 0, 0), (3.7, 5, 0, 3), (3.9, 0, 0, 0), (6.0, 0, 0, 0))}})
    a["run"] = anim(0.56, gallop(0.56, ("f", "b"), 50, 48, 62, rock=6, leap=3.0), True)
    a["run"]["bones"]["tail"] = {"rotation": rot(seq((0, -34, 0, 0), (0.28, -58, 0, 0), (0.56, -34, 0, 0)))}
    # отряхивается от инея: рога и шея ходят веером, шкура вслед
    a["shake"] = anim(1.4, {
        "neck": {"rotation": lin(seq((0, 0, 0, 0), (0.15, 14, 0, 0), (0.27, 14, 12, 16), (0.39, 14, -12, -16), (0.51, 14, 12, 15), (0.63, 14, -12, -14), (0.75, 12, 9, 10), (0.87, 10, -6, -7), (1.0, 6, 3, 3), (1.4, 0, 0, 0)))},
        "body": {"rotation": lin(seq((0, 0, 0, 0), (0.35, 0, 0, 0), (0.47, 0, 0, 5), (0.59, 0, 0, -5), (0.71, 0, 0, 5), (0.83, 0, 0, -4), (0.95, 0, 0, 2), (1.4, 0, 0, 0)))},
        "ear_r": {"rotation": lin(osc(1.4, (0, 0, 24), cycles=5))}, "ear_l": {"rotation": lin(osc(1.4, (0, 0, -24), cycles=5))}})
    # щиплет: шея до земли, срывает, поднимает голову и жуёт, глядя по сторонам
    a["graze"] = anim(3.2, {
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 66, 0, 0), (0.85, 70, 8, 0), (1.05, 62, 0, 0), (1.3, 70, -8, 0), (1.5, 64, 0, 0), (2.0, -4, 0, 0), (2.4, -4, 18, 0), (2.8, -4, 18, 0), (3.2, 0, 0, 0)))},
        "skull": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 14, 0, 0), (1.5, 14, 0, 0), (2.0, 0, 0, 0), (2.15, 5, 0, 0), (2.3, 0, 0, 0), (2.45, 5, 0, 0), (2.6, 0, 0, 0), (2.75, 5, 0, 0), (3.2, 0, 0, 0)))},
        "body": {"rotation": rot(hold(0.6, 1.5, 2.1, 4, 0, 0) | {3.2: (0, 0, 0)})},
        "leg_f_r": {"rotation": rot(hold(0.6, 1.5, 2.1, -16, 0, 0) | {3.2: (0, 0, 0)})}, "leg_f_l": {"rotation": rot(hold(0.6, 1.5, 2.1, 10, 0, 0) | {3.2: (0, 0, 0)})}})
    return a


def plus_lynx(a):
    stride(a, 1.35)
    fam_charm(a, 5)
    # сидит: круп опущен, бёдра сложены, передние лапы столбиком; хвост обвит, голова ровно, посматривает
    pose = {"body": {"rotation": (-27, 0, 0), "position": (0, 2.4, 0.6)}, "neck": {"rotation": (24, 0, 0)}, "tail": {"rotation": (34, 34, 0)},
            **fam_pair("leg_f", (5, 0, 0)), **fam_pair("leg_b", (-68, 0, 5), (-0.4, 3.9, -0.4)), **fam_pair("shin_b", (68, 0, 0))}
    fam_pose(a, "sit", pose, 0.5, 6.0, {"body": {"position": osc(6.0, (0, 0.12, 0), cycles=2)},
                                      "neck": {"rotation": seq((0, 0, 0, 0), (1.0, -2, 22, 0), (2.4, -2, 24, 0), (3.0, 2, 0, 9), (3.8, 2, 0, 9), (4.4, 0, -20, 0), (5.4, 0, -18, 0), (6.0, 0, 0, 0))},
                                      "tail": {"rotation": osc(6.0, (5, 14, 0), cycles=2)}})
    a["run"] = anim(0.46, gallop(0.46, ("f", "b"), 56, 54, 60, rock=6, leap=2.4, tail=("tail",)), True)
    # потягивается по-кошачьи: передние вытянуты, грудь к земле, круп вверх, зевок с оскалом
    b = {"body": {"rotation": rot(hold(0.6, 1.5, 2.1, 17, 0, 0)), "position": pos(hold(0.6, 1.5, 2.1, 0, 1.2, 0))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.6, -28, 0, 0), (1.5, -32, 0, 0), (2.1, 0, 0, 0)))}, "jaw": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 4, 0, 0), (1.05, 42, 0, 0), (1.35, 40, 0, 0), (1.6, 0, 0, 0), (2.1, 0, 0, 0)))},
         "tail": {"rotation": rot(hold(0.6, 1.5, 2.1, 40, 0, 0))}, "ear_r": {"rotation": rot(hold(0.9, 1.4, 2.1, 0, 0, 26))}, "ear_l": {"rotation": rot(hold(0.9, 1.4, 2.1, 0, 0, -26))}}
    both(hold(0.6, 1.5, 2.1, -52, 0, 5), "leg_f", b)
    both(hold(0.6, 1.5, 2.1, 12, 0, 0), "leg_b", b)
    a["stretch"] = anim(2.1, b)
    # точит когти: передние лапы скребут поочерёдно, хвост ходит
    b = {"body": {"rotation": rot(hold(0.3, 1.5, 1.9, 8, 0, 0))}, "neck": {"rotation": rot(hold(0.3, 1.5, 1.9, 10, 0, 0))}, "tail": {"rotation": lin(osc(1.9, (0, 26, 0), base=(12, 0, 0), cycles=3))}}
    for i, sd in enumerate(("r", "l")):
        b[f"leg_f_{sd}"] = {"rotation": rot(seq((0, 0, 0, 0), *((0.3 + 0.2 * k, -54 if (k + i) % 2 == 0 else -14, 0, 0) for k in range(7)), (1.9, 0, 0, 0)))}
    a["knead"] = anim(1.9, b)
    return a


def plus_heron(a):
    stride(a, 1.4)
    fam_charm(a, 7)
    # дремлет на одной ноге: вторая поджата к брюху, шея сложена, клюв вниз
    pose = {"root": {"rotation": (0, 0, -3)}, "body": {"rotation": (-5, 0, 0)}, "leg_r": {"rotation": (-62, 0, 0)}, "shin_r": {"rotation": (138, 0, 0)},
            "neck1": {"rotation": (-24, 0, 0)}, "neck2": {"rotation": (34, 0, 0)}, "skull": {"rotation": (10, 0, 0)}, **fam_pair("folded", (0, 0, 3))}
    fam_pose(a, "rest", pose, 0.8, 6.0, {"body": {"position": osc(6.0, (0, 0.14, 0), cycles=2)}, "root": {"rotation": osc(6.0, (0, 0, 0.8))},
                                       "neck2": {"rotation": osc(6.0, (3, 0, 0), cycles=2)},
                                       "skull": {"rotation": seq((0, 0, 0, 0), (2.2, 0, 0, 0), (2.5, -14, 26, 0), (3.6, -14, 26, 0), (4.0, 0, 0, 0), (6.0, 0, 0, 0))}})
    # спешит: шея вытянута вперёд, крылья приоткрыты для равновесия, ходули частят
    L = 0.7
    sw = {0: (40, 0, 0), L / 2: (-34, 0, 0), L: (40, 0, 0)}
    b = {"leg_r": {"rotation": rot(sw)}, "leg_l": {"rotation": rot({0: (-34, 0, 0), L / 2: (40, 0, 0), L: (-34, 0, 0)})},
         "shin_r": {"rotation": rot({0: (0, 0, 0), L / 4: (-52, 0, 0), L / 2: (0, 0, 0), L: (0, 0, 0)})},
         "shin_l": {"rotation": rot({0: (0, 0, 0), L / 2: (0, 0, 0), 3 * L / 4: (-52, 0, 0), L: (0, 0, 0)})},
         "neck1": {"rotation": rot({0: (26, 0, 0), L / 4: (32, 0, 0), L / 2: (26, 0, 0), 3 * L / 4: (32, 0, 0), L: (26, 0, 0)})},
         "neck2": {"rotation": rot({0: (-14, 0, 0), L / 4: (-22, 0, 0), L / 2: (-14, 0, 0), 3 * L / 4: (-22, 0, 0), L: (-14, 0, 0)})},
         "body": {"rotation": rot({0: (6, 0, 3), L / 2: (6, 0, -3), L: (6, 0, 3)}), "position": pos(osc(L, (0, 0.5, 0), cycles=2), "linear")},
         "plumes": {"rotation": lin(osc(L, (6, 0, 4), base=(-8, 0, 0)))}}
    both(osc(L, (0, 0, 5), base=(0, -6, 18), cycles=2), "folded", b, fn=lin)
    a["run"] = anim(L, b, True)
    # токует: крылья полураскрыты, шея ходит волной, шаг на месте
    st = {"neck1": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -24, 0, 0), (0.8, 10, 0, 0), (1.2, -24, 0, 0), (1.6, 10, 0, 0), (2.0, -16, 0, 0), (2.4, 0, 0, 0)))},
          "neck2": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 30, 0, 0), (0.9, -16, 0, 0), (1.3, 30, 0, 0), (1.7, -16, 0, 0), (2.4, 0, 0, 0)))}, "crest": {"rotation": rot(hold(0.4, 2.0, 2.4, -34, 0, 0))},
          "plumes": {"rotation": rot(hold(0.4, 2.0, 2.4, -20, 0, 0))}, "leg_r": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -36, 0, 0), (0.7, 0, 0, 0), (1.2, -36, 0, 0), (1.5, 0, 0, 0), (2.4, 0, 0, 0)))},
          "shin_r": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 44, 0, 0), (0.7, 0, 0, 0), (1.2, 44, 0, 0), (1.5, 0, 0, 0), (2.4, 0, 0, 0)))}}
    both(seq((0, 0, 0, 0), (0.5, 0, -8, 34), (0.9, 0, -8, 22), (1.3, 0, -8, 34), (2.0, 0, -8, 24), (2.4, 0, 0, 0)), "folded", st)
    a["dance"] = anim(2.4, st)
    return a


def plus_stalker(a):
    stride(a, 1.2)
    # бежит: корпус вперёд низко, руки назад крыльями, шаг вдвое чаще
    a["run"] = anim(0.6, {
        "torso": {"rotation": rot(seq((0, 38, 6, 3), (0.3, 38, -6, -3), (0.6, 38, 6, 3))), "position": pos(seq((0, 0, 1.0, 0), (0.15, 0, -0.6, 0), (0.3, 0, 1.0, 0), (0.45, 0, -0.6, 0), (0.6, 0, 1.0, 0)))},
        "neck": {"rotation": rot(seq((0, -32, -6, 0), (0.3, -32, 6, 0), (0.6, -32, -6, 0)))},
        "leg_r": {"rotation": rot(seq((0, 40, 0, 0), (0.3, -48, 0, 0), (0.6, 40, 0, 0)))}, "leg_l": {"rotation": rot(seq((0, -48, 0, 0), (0.3, 40, 0, 0), (0.6, -48, 0, 0)))},
        "shin_r": {"rotation": rot(seq((0, 14, 0, 0), (0.15, 74, 0, 0), (0.3, 10, 0, 0), (0.6, 14, 0, 0)))}, "shin_l": {"rotation": rot(seq((0, 10, 0, 0), (0.3, 14, 0, 0), (0.45, 74, 0, 0), (0.6, 10, 0, 0)))},
        "arm_r": {"rotation": rot(seq((0, 46, 0, 16), (0.3, 58, 0, 22), (0.6, 46, 0, 16)))}, "arm_l": {"rotation": rot(seq((0, 58, 0, -22), (0.3, 46, 0, -16), (0.6, 58, 0, -22)))},
        "forearm_r": {"rotation": rot({0: (-20, 0, 0), 0.6: (-20, 0, 0)})}, "forearm_l": {"rotation": rot({0: (-20, 0, 0), 0.6: (-20, 0, 0)})}}, True)
    # точит крючья друг о друга
    b = {"neck": {"rotation": rot(hold(0.4, 1.7, 2.1, 16, 0, 0))}, "torso": {"rotation": rot(hold(0.4, 1.7, 2.1, 6, 0, 0))}}
    b["arm_r"] = {"rotation": rot(seq((0, -10, 0, 6), (0.4, -58, -26, 0), (1.7, -58, -26, 0), (2.1, -10, 0, 6)))}
    b["arm_l"] = {"rotation": rot(seq((0, -10, 0, -6), (0.4, -58, 26, 0), (1.7, -58, 26, 0), (2.1, -10, 0, -6)))}
    b["forearm_r"] = {"rotation": rot(seq((0, -14, 0, 0), (0.4, -44, 0, 0), *((0.4 + 0.16 * k, -28 if k % 2 else -54, 0, 0) for k in range(1, 8)), (1.7, -44, 0, 0), (2.1, -14, 0, 0)))}
    b["forearm_l"] = {"rotation": rot(seq((0, -14, 0, 0), (0.4, -44, 0, 0), *((0.4 + 0.16 * k, -54 if k % 2 else -28, 0, 0) for k in range(1, 8)), (1.7, -44, 0, 0), (2.1, -14, 0, 0)))}
    a["whet"] = anim(2.1, b)
    return a


# --- Големы (п. 4.113) ---
GOLEM_MATS = ("straw", "clay", "wood", "stone", "iron", "starsilver", "ether_steel")
GOLEM_ACTIONS = ["strike", "chop", "reap", "plant", "pour", "toss", "take", "give", "sweep", "feed", "cheer", "wake", "drained_in", "drained"]
GOLEM_FIDGETS = ["wave", "dust", "tinker", "stretch"]
# повадка тела: длина шага (с), размах ног, перевалка, подскок, качание рук, наклон корпуса, дыхание
GOLEM_GAIT = {"straw": (0.9, 26, 5, 1.0, 26, 3, 1.5), "clay": (1.0, 22, 7, 0.8, 18, 2, 1.0), "wood": (1.1, 24, 6, 0.7, 16, 3, 0.8), "stone": (1.5, 20, 7, 1.1, 12, 5, 0.6),
              "iron": (1.2, 21, 4, 0.9, 14, 3, 0.7), "starsilver": (0.95, 27, 2, 0.8, 22, 4, 1.2), "ether_steel": (1.1, 24, 3, 0.9, 18, 4, 0.9)}


# сидит и спит: так голем выглядит оболочкой (tools/GenShells.py), и с этого начинается пробуждение (wake)
GOLEM_SIT = {"root": {"pos": (0, 3.5, 0)}, "torso": {"rot": (9, 0, 0)}, "neck": {"rot": (24, 0, 6)}, "arm_r": {"rot": (-44, 0, 4)}, "arm_l": {"rot": (-44, 0, -4)},
             "forearm_r": {"rot": (-10, 0, 0)}, "forearm_l": {"rot": (-10, 0, 0)}, "leg_r": {"rot": (-82, 0, 9)}, "leg_l": {"rot": (-82, 0, -9)},
             "shin_r": {"rot": (6, 0, 0)}, "shin_l": {"rot": (6, 0, 0)}}


def golem_anims(mat):
    """Големы: у семи тел скелет и работа общие, походка и дыхание — свои (GOLEM_GAIT: камень тяжело переваливается,
    солома пружинит, серебро скользит). Вещь в правой руке (кость tool) сама остаётся стоймя: её поворот гасит наклон руки.
    Работа — анимация на каждое дело, ключ через 0,35 с: сервер запускает её за столько же до самого дела."""
    W, stride, roll, hop, swing, lean, breath = GOLEM_GAIT[mat]
    UP = -86                                        # вещь стоймя: сумма поворотов руки, предплечья и вещи
    A, F = (-8, 0, 5), (-40, 0, 0)                  # стойка правой руки
    AL, FL = (-5, 0, -5), (-20, 0, 0)

    def hold(frames, upright=UP):
        """frames: {t: (рука, предплечье)[, наклон вещи]} → кости arm_r, forearm_r, tool."""
        arm, fore, tool = {}, {}, {}
        for t, v in frames.items():
            up = v[2] if len(v) > 2 else upright
            arm[t], fore[t] = v[0], (v[1], 0, 0)
            tool[t] = (up - v[0][0] - v[1], v[3] if len(v) > 3 else 0, v[4] if len(v) > 4 else 0)
        return {"arm_r": {"rotation": rot(arm)}, "forearm_r": {"rotation": rot(fore)}, "tool": {"rotation": rot(tool)}}
    rest = (A, F[0])

    def left(frames):
        return {"arm_l": {"rotation": rot({t: v[0] for t, v in frames.items()})}, "forearm_l": {"rotation": rot({t: (v[1], 0, v[2] if len(v) > 2 else 0) for t, v in frames.items()})}}
    lrest = (AL, FL[0])
    a = {}
    L = 8.0
    amb = {"core": {"scale": scl(osc(L, (0.07, 0.07, 0.07), base=(1, 1, 1), cycles=4), "linear")},
           "orbit": {"rotation": turn(L, 360 if mat != "stone" else -360), "position": pos(osc(L, (0, 0.6, 0), cycles=2), "linear")},
           "top": {"rotation": lin(osc(L, (3, 0, 5) if mat in ("straw", "wood", "stone") else (2, 0, 3), cycles=4))},
           "sway": {"rotation": lin(osc(L, (7, 0, 4), base=(-3, 0, 0), phase=0.2, cycles=4))},
           "cargo": {"position": pos(osc(L, (0, 0.12, 0), cycles=8), "linear")}}
    if mat == "iron":      # котёл пыхтит и подрагивает
        amb["pack"] = {"position": pos(osc(L, (0.05, 0.1, 0), cycles=24, n=4), "linear"), "rotation": lin(osc(L, (0, 0, 0.7), cycles=16, n=4))}
        amb["top"] = {"rotation": lin(osc(L, (2, 0, 6), cycles=12, n=8))}
    elif mat == "starsilver":   # полумесяц за плечами покачивается, как лодка
        amb["pack"] = {"rotation": lin(osc(L, (0, 0, 5), cycles=2)), "position": pos(osc(L, (0, 0.35, 0), phase=0.3, cycles=2), "linear")}
    elif mat == "ether_steel":
        for i, k in enumerate("abcde"):
            amb[f"shard_{k}"] = {"position": pos(osc(L, (0, 0.28, 0), phase=i * 0.21, cycles=3), "linear")}
    a["ambient"] = anim(L, amb, True)

    # --- покой: дышит, переносит вес, оглядывается
    L = 4.0
    b = {"torso": {"rotation": lin(osc(L, (0.8 * breath, 0, 0.9))), "position": pos(osc(L, (0, 0.28 * breath, 0), phase=0.1, cycles=2), "linear")},
         "neck": {"rotation": lin(osc(L, (1.5, 5, 1.2), phase=0.15))},
         "leg_r": {"rotation": lin(osc(L, (0, 0, -0.8)))}, "leg_l": {"rotation": lin(osc(L, (0, 0, -0.8)))}}
    b |= hold({0: rest, L / 2: ((A[0] - 2 * breath, 0, A[2] + 1.5), F[0] - 2), L: rest})
    b |= left({0: lrest, L / 2: ((AL[0] - 2 * breath, 0, AL[2] - 1.5), FL[0] - 3), L: lrest})
    a["idle"] = anim(L, b, True)

    # --- шаг: перевалка, колено сгибается на переносе; тяжёлые тела приседают на опоре
    q = W / 4
    b = {"leg_r": {"rotation": rot({0: (stride, 0, 0), 2 * q: (-stride, 0, 0), W: (stride, 0, 0)})},
         "leg_l": {"rotation": rot({0: (-stride, 0, 0), 2 * q: (stride, 0, 0), W: (-stride, 0, 0)})},
         "shin_r": {"rotation": rot({0: (4, 0, 0), q: (stride * 1.5, 0, 0), 2 * q: (0, 0, 0), 3 * q: (2, 0, 0), W: (4, 0, 0)})},
         "shin_l": {"rotation": rot({0: (0, 0, 0), q: (2, 0, 0), 2 * q: (4, 0, 0), 3 * q: (stride * 1.5, 0, 0), W: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (lean, 4, 0), q: (lean + 1, 0, -roll), 2 * q: (lean, -4, 0), 3 * q: (lean + 1, 0, roll), W: (lean, 4, 0)}),
                   "position": pos({0: (0, hop * 0.5, 0), q: (0, -hop * 0.5, 0), 2 * q: (0, hop * 0.5, 0), 3 * q: (0, -hop * 0.5, 0), W: (0, hop * 0.5, 0)})},
         "neck": {"rotation": rot({0: (-lean, -4, 0), q: (-lean, 0, roll * 0.7), 2 * q: (-lean, 4, 0), 3 * q: (-lean, 0, -roll * 0.7), W: (-lean, -4, 0)})},
         "sway": {"position": pos(osc(W, (0, 0.2, 0), cycles=2, n=8), "linear")}}
    b |= hold({0: ((A[0] - swing * 0.35, 0, 6), F[0] - 4), 2 * q: ((A[0] + swing * 0.35, 0, 6), F[0] + 2), W: ((A[0] - swing * 0.35, 0, 6), F[0] - 4)})
    b |= left({0: ((swing, 0, -6), -12), 2 * q: ((-swing, 0, -6), -26), W: ((swing, 0, -6), -12)})
    a["walk"] = anim(W, b, True)

    # --- груз в левой руке: ладонь вперёд и вверх, предмет стоит над ней (кость held гасит наклон)
    b = left({0: ((-24, 0, -7), -64), 1.5: ((-26, 0, -7), -64), 3.0: ((-24, 0, -7), -64)})
    b["held"] = {"rotation": rot({0: (88, 0, 0), 1.5: (90, 0, 0), 3.0: (88, 0, 0)}), "position": pos({0: (0, 0, 0), 1.5: (0, 0, -0.35), 3.0: (0, 0, 0)})}
    a["carry"] = anim(3.0, b, True)

    # --- дела (ключ 0,35 с)
    # удар: короткий замах над плечом, рубящий вперёд-вниз с шагом; щит — перед собой
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.09: (-9, -20, 0), 0.2: (17, 20, 0), 0.38: (13, 16, 0), 0.7: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.2: (0, 0.8, -1.4), 0.7: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (-8, -14, 0), 0.7: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (0, 0, 0), 0.2: (-22, 0, 0), 0.7: (0, 0, 0)})}, "leg_r": {"rotation": rot({0: (0, 0, 0), 0.2: (16, 0, 0), 0.7: (0, 0, 0)})}}
    b |= hold({0: rest, 0.09: ((-128, 0, -10), -42, -200), 0.2: ((-56, 0, -8), -6, -20), 0.38: ((-42, 0, -12), -6, 4), 0.7: rest})
    b |= left({0: lrest, 0.09: ((-52, 0, 6), -58), 0.38: ((-46, 0, 8), -56), 0.7: lrest})
    a["strike"] = anim(0.7, b)
    # рубка: топор из-за правого плеча в ствол, лезвие «застревает», рывок назад
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.2: (-8, -36, 4), 0.35: (13, 24, -3), 0.55: (12, 22, -3), 0.68: (4, 8, 0), 1.0: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.35: (0, 0.7, -0.8), 0.55: (0, 0.6, -0.8), 1.0: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (0, 28, 0), 0.35: (-4, -18, 0), 0.55: (-4, -18, 0), 1.0: (0, 0, 0)})},
         "leg_l": {"rotation": rot({0: (0, 0, 0), 0.35: (-18, 0, 0), 0.6: (-18, 0, 0), 1.0: (0, 0, 0)})}, "leg_r": {"rotation": rot({0: (0, 0, 0), 0.35: (15, 0, 0), 0.6: (15, 0, 0), 1.0: (0, 0, 0)})}}
    b |= hold({0: rest, 0.2: ((-108, 0, 46), -58, -190), 0.35: ((-66, 0, -14), -10, -12), 0.55: ((-64, 0, -13), -12, -14), 0.68: ((-54, 0, 6), -34, -60), 1.0: rest})
    b |= left({0: lrest, 0.2: ((-62, 0, 18), -50), 0.35: ((-44, 0, 10), -34), 0.55: ((-44, 0, 10), -34), 1.0: lrest})
    a["chop"] = anim(1.0, b)
    # жатва: низкий поклон, серп идёт дугой справа налево у самой земли, левая рука придерживает стебли
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.2: (26, -28, 0), 0.35: (34, 6, 0), 0.5: (32, 26, 0), 0.9: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.2: (0, 1.4, 0), 0.5: (0, 1.8, 0), 0.9: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.25: (-14, 10, 0), 0.5: (-14, -12, 0), 0.9: (0, 0, 0)})}}
    b |= hold({0: rest, 0.2: ((-42, 0, 52), -14, -46), 0.35: ((-60, 0, 8), -8, -42), 0.5: ((-52, 0, -24), -14, -50), 0.9: rest})
    b |= left({0: lrest, 0.2: ((-70, 0, 2), -8), 0.5: ((-66, 0, 4), -16), 0.9: lrest})
    both({0: (0, 0, 0), 0.25: (-24, 0, 3), 0.5: (-24, 0, 3), 0.9: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.25: (38, 0, 0), 0.5: (38, 0, 0), 0.9: (0, 0, 0)}, "shin", b)
    a["reap"] = anim(0.9, b)
    # посадка: приседает и дважды прихлопывает землю
    b = {"root": {"position": pos({0: (0, 0, 0), 0.25: (0, 2.0, 0), 0.9: (0, 2.0, 0), 1.2: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.25: (36, 0, 0), 0.35: (42, 0, 0), 0.5: (34, 0, 0), 0.65: (42, 0, 0), 0.9: (34, 0, 0), 1.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-8, 0, 0), 0.9: (-8, 0, 0), 1.2: (0, 0, 0)})}}
    b |= hold({0: rest, 0.25: ((-58, 0, 26), -24, -60), 0.9: ((-58, 0, 26), -24, -60), 1.2: rest})
    b |= left({0: lrest, 0.25: ((-84, 0, 2), -12), 0.35: ((-62, 0, 4), -4), 0.5: ((-84, 0, 2), -14), 0.65: ((-62, 0, 4), -4), 0.9: ((-80, 0, 2), -12), 1.2: lrest})
    both({0: (0, 0, 0), 0.25: (-52, 0, 6), 0.9: (-52, 0, 6), 1.2: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.25: (80, 0, 0), 0.9: (80, 0, 0), 1.2: (0, 0, 0)}, "shin", b)
    a["plant"] = anim(1.2, b)
    # налить: колба выносится над тиглем и опрокидывается, плечо поднято, голова следит за струёй
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.3: (10, 14, 0), 0.9: (12, 14, 0), 1.3: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (12, -12, 10), 0.9: (12, -12, 10), 1.3: (0, 0, 0)})}}
    b |= hold({0: rest, 0.22: ((-84, 0, 6), -18, -84), 0.4: ((-90, 0, 6), -12, 34), 0.9: ((-92, 0, 6), -12, 44), 1.05: ((-70, 0, 6), -26, -60), 1.3: rest})
    a["pour"] = anim(1.3, b)
    # бросить сырьё: левая рука снизу вверх, щепоть летит в тигель
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.18: (6, 16, 0), 0.35: (2, -14, 0), 0.8: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (6, 8, 0), 0.8: (0, 0, 0)})}}
    b |= left({0: lrest, 0.18: ((14, 0, -8), -44), 0.35: ((-104, 0, -2), -12), 0.5: ((-112, 0, -2), -8), 0.8: lrest})
    a["toss"] = anim(0.8, b)
    # взять: обе руки вперёд и вниз в сундук, потом на себя и вверх
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.25: (24, 0, 0), 0.42: (26, 0, 0), 0.65: (-6, 0, 0), 0.95: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.3: (0, 0.8, -0.8), 0.95: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-6, 0, 0), 0.65: (8, 0, 0), 0.95: (0, 0, 0)})}}
    b |= hold({0: rest, 0.25: ((-66, 0, 2), -8, -70), 0.42: ((-64, 0, -4), -14, -74), 0.65: ((-46, 0, 0), -66, -100), 0.95: rest})
    b |= left({0: lrest, 0.25: ((-68, 0, -2), -8), 0.42: ((-64, 0, 5), -14), 0.65: ((-46, 0, 0), -68), 0.95: lrest})
    a["take"] = anim(0.95, b)
    # отдать: груз от груди вперёд, наклон, руки раскрываются
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.15: (-7, 0, 0), 0.35: (24, 0, 0), 0.55: (22, 0, 0), 0.9: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.35: (0, 0.7, -0.9), 0.9: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (-8, 0, 0), 0.9: (0, 0, 0)})}}
    b |= hold({0: rest, 0.15: ((-34, 0, 0), -76, -104), 0.35: ((-70, 0, 0), -10, -76), 0.55: ((-66, 0, 16), -10, -76), 0.9: rest})
    b |= left({0: lrest, 0.15: ((-34, 0, 0), -78), 0.35: ((-72, 0, 0), -10), 0.55: ((-66, 0, -16), -10), 0.9: lrest})
    a["give"] = anim(0.9, b)
    # метла: два широких маха из стороны в сторону, щётка у земли, левая рука на древке
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.18: (12, -26, 0), 0.4: (14, 26, 0), 0.65: (14, -24, 0), 0.9: (12, 24, 0), 1.2: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.2: (0, 0.5, 0), 0.9: (0, 0.5, 0), 1.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.2: (6, 12, 0), 0.4: (6, -12, 0), 0.65: (6, 12, 0), 0.9: (6, -12, 0), 1.2: (0, 0, 0)})}}
    b |= hold({0: rest, 0.18: ((-50, 0, 14), -34, -112, 0, 26), 0.4: ((-52, 0, -8), -34, -112, 0, -26), 0.65: ((-50, 0, 14), -34, -112, 0, 26), 0.9: ((-52, 0, -8), -34, -112, 0, -26), 1.2: rest})
    b |= left({0: lrest, 0.18: ((-78, 0, 20), -46), 0.4: ((-70, 0, 8), -52), 0.65: ((-78, 0, 20), -46), 0.9: ((-70, 0, 8), -52), 1.2: lrest})
    a["sweep"] = anim(1.2, b)
    # корм: наклон, левая ладонь вверх у самой морды; посох опирается в землю
    b = {"root": {"position": pos({0: (0, 0, 0), 0.3: (0, 1.0, 0), 1.0: (0, 1.0, 0), 1.35: (0, 0, 0)})},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.3: (22, -10, 0), 1.0: (22, -10, 0), 1.35: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.3: (-14, 8, 8), 0.65: (-14, 8, -4), 1.0: (-14, 8, 8), 1.35: (0, 0, 0)})}}
    b |= hold({0: rest, 0.3: ((-34, 0, 14), -34, -106), 1.0: ((-34, 0, 14), -34, -106), 1.35: rest})
    b |= left({0: lrest, 0.3: ((-74, 0, -4), -30, -14), 0.65: ((-70, 0, -4), -34, -14), 1.0: ((-74, 0, -4), -30, -14), 1.35: lrest})
    both({0: (0, 0, 0), 0.3: (-28, 0, 3), 1.0: (-28, 0, 3), 1.35: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.3: (44, 0, 0), 1.0: (44, 0, 0), 1.35: (0, 0, 0)}, "shin", b)
    a["feed"] = anim(1.35, b)
    # радость: присел и дважды подпрыгнул с поднятыми руками
    b = {"root": {"position": pos({0: (0, 0, 0), 0.15: (0, 1.1, 0), 0.35: (0, -4.0, 0), 0.52: (0, 0.9, 0), 0.7: (0, -3.0, 0), 0.88: (0, 0.7, 0), 1.2: (0, 0, 0)}, "easeInOutQuad")},
         "torso": {"rotation": rot({0: (0, 0, 0), 0.15: (12, 0, 0), 0.35: (-9, 0, 5), 0.52: (8, 0, 0), 0.7: (-8, 0, -5), 1.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.35: (-16, 0, 6), 0.7: (-16, 0, -6), 1.2: (0, 0, 0)})}}
    b |= hold({0: rest, 0.15: ((10, 0, 10), -46), 0.35: ((-160, 0, -30), -10, -172), 0.7: ((-156, 0, -38), -14, -172), 1.2: rest})
    b |= left({0: lrest, 0.15: ((12, 0, -10), -40), 0.35: ((-160, 0, 30), -10), 0.7: ((-156, 0, 38), -14), 1.2: lrest})
    both({0: (0, 0, 0), 0.15: (-26, 0, 0), 0.35: (6, 0, 6), 0.52: (-22, 0, 0), 0.7: (6, 0, 6), 0.88: (-16, 0, 0), 1.2: (0, 0, 0)}, "leg", b)
    both({0: (0, 0, 0), 0.15: (44, 0, 0), 0.35: (14, 0, 0), 0.52: (38, 0, 0), 0.7: (14, 0, 0), 0.88: (28, 0, 0), 1.2: (0, 0, 0)}, "shin", b)
    a["cheer"] = anim(1.2, b)

    # --- поза «без эфира»: обмяк, руки висят, голова на груди; время от времени вздрагивает
    slump = {"root": (0, 0.9, 0), "torso": (20, 0, 3), "neck": (26, 0, 8), "arm": (-20, 0, 2), "fore": (-6, 0, 0), "leg": (-20, 0, 3), "shin": (32, 0, 0)}

    def limp(t_in):
        two = (lambda v: {0: (0, 0, 0), t_in: v}) if t_in else (lambda v: {0: v, 4.0: v})
        b = {"root": {"position": pos(two(slump["root"]), "easeInOutQuad")}, "torso": {"rotation": rot(two(slump["torso"]), "easeInOutQuad") if t_in else rot(osc(4.0, (1.2, 0, 0.6), base=slump["torso"]))},
             "neck": {"rotation": rot(two(slump["neck"]), "easeInOutQuad") if t_in else rot({0: slump["neck"], 2.5: slump["neck"], 2.62: (16, 6, 4), 2.78: (28, -4, 9), 3.0: slump["neck"], 4.0: slump["neck"]})},
             "arm_r": {"rotation": rot({0: A, t_in: slump["arm"]} if t_in else two(slump["arm"]))}, "forearm_r": {"rotation": rot({0: F, t_in: slump["fore"]} if t_in else two(slump["fore"]))},
             "tool": {"rotation": rot({0: (UP - A[0] - F[0], 0, 0), t_in: (18, 0, 0)} if t_in else two((18, 0, 0)))},
             "arm_l": {"rotation": rot({0: AL, t_in: (-20, 0, -2)} if t_in else two((-20, 0, -2)))}, "forearm_l": {"rotation": rot({0: FL, t_in: slump["fore"]} if t_in else two(slump["fore"]))}}
        both(two(slump["leg"]), "leg", b)
        both(two(slump["shin"]), "shin", b)
        return b
    a["drained_in"] = anim(0.9, limp(0.9))
    a["drained"] = anim(4.0, limp(0), True)
    # пробуждение: из обмякшей оболочки — дрожь, выпрямился, осмотрел руки, встряхнулся
    sit = {n: v.get("rot") for n, v in GOLEM_SIT.items()}
    b = {"root": {"position": pos({0: GOLEM_SIT["root"]["pos"], 0.38: GOLEM_SIT["root"]["pos"], 0.62: (0, 3.0, 0), 0.92: (0, -0.5, 0), 1.08: (0, 0.3, 0), 1.25: (0, 0, 0)})},
         "torso": {"rotation": rot({0: sit["torso"], 0.12: (10, 0, 4), 0.24: (10, 0, -4), 0.36: (10, 0, 3), 0.62: (30, 0, 0), 0.92: (-10, 0, 0), 1.25: (3, 0, 0), 2.0: (0, 0, 0)})},
         "neck": {"rotation": rot({0: sit["neck"], 0.3: (22, 0, 0), 0.62: (-12, 0, 0), 0.92: (-10, 0, 0), 1.2: (16, 14, 0), 1.55: (16, -14, 0), 1.8: (0, 0, 0), 2.0: (0, 0, 0)})},
         "core": {"scale": scl({0: (0.3, 0.3, 0.3), 0.35: (0.4, 0.4, 0.4), 0.7: (1.45, 1.45, 1.45), 1.1: (1, 1, 1), 2.0: (1, 1, 1)})}}
    b |= hold({0: (sit["arm_r"], -10, -60), 0.38: (sit["arm_r"], -10, -60), 0.62: ((-30, 0, 24), -6, -50), 0.92: ((-18, 0, 34), -20, -60), 1.2: ((-44, 0, 4), -58, -110), 1.55: ((-44, 0, 4), -56, -104), 2.0: rest})
    b |= left({0: (sit["arm_l"], -10), 0.38: (sit["arm_l"], -10), 0.62: ((-30, 0, -24), -6), 0.92: ((-18, 0, -34), -20), 1.2: ((-44, 0, -4), -58), 1.55: ((-44, 0, -4), -62), 2.0: lrest})
    both({0: sit["leg_r"], 0.38: sit["leg_r"], 0.62: (-66, 0, 6), 0.92: (2, 0, 0), 1.08: (-6, 0, 0), 1.25: (0, 0, 0)}, "leg", b)
    both({0: sit["shin_r"], 0.38: sit["shin_r"], 0.62: (88, 0, 0), 0.92: (0, 0, 0), 1.08: (10, 0, 0), 1.25: (0, 0, 0)}, "shin", b)
    a["wake"] = anim(2.0, b)

    # --- причуды
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.35: (-3, 0, 5), 1.7: (-3, 0, 5), 2.1: (0, 0, 0)})}, "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (-6, 0, -9), 1.7: (-6, 0, -9), 2.1: (0, 0, 0)})}}
    b |= left({0: lrest, 0.35: ((-150, 0, 38), -16, 0), 0.6: ((-150, 0, 42), -12, 26), 0.85: ((-150, 0, 36), -12, -22), 1.1: ((-150, 0, 42), -12, 26), 1.35: ((-150, 0, 36), -12, -22), 1.65: ((-146, 0, 36), -18, 0), 2.1: lrest})
    a["wave"] = anim(2.1, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.4: (10, 8, 0), 1.6: (10, -8, 0), 2.0: (0, 0, 0)})}, "neck": {"rotation": rot({0: (0, 0, 0), 0.4: (22, 8, 0), 1.0: (22, -6, 0), 1.6: (22, -10, 0), 2.0: (0, 0, 0)})}}
    b |= left({0: lrest, 0.4: ((-46, 0, 22), -78), 0.6: ((-34, 0, 14), -66), 0.8: ((-46, 0, 24), -78), 1.0: ((-32, 0, 12), -64), 1.2: ((-44, 0, 26), -74), 1.4: ((-28, 0, 12), -58), 2.0: lrest})
    a["dust"] = anim(2.0, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.5: (4, 12, 0), 2.0: (4, 12, 0), 2.5: (0, 0, 0)})}, "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (12, -20, 8), 1.2: (12, -20, -8), 2.0: (12, -20, 8), 2.5: (0, 0, 0)})}}
    b |= hold({0: rest, 0.5: ((-50, 0, -8), -52, -120), 1.0: ((-50, 0, -8), -52, -120, 50, 0), 1.5: ((-50, 0, -8), -52, -120, -40, 0), 2.0: ((-50, 0, -8), -52, -120), 2.5: rest})
    a["tinker"] = anim(2.5, b)
    b = {"torso": {"rotation": rot({0: (0, 0, 0), 0.6: (-14, 0, 0), 1.0: (-15, 0, 8), 1.4: (-15, 0, -8), 1.8: (-10, 0, 0), 2.2: (0, 0, 0)}), "position": pos({0: (0, 0, 0), 0.6: (0, -0.8, 0), 1.6: (0, -0.8, 0), 2.2: (0, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.6: (-16, 0, 0), 1.6: (-14, 0, 0), 2.2: (0, 0, 0)})}}
    b |= hold({0: rest, 0.6: ((-158, 0, -34), -14, -176), 1.1: ((-164, 0, -26), -8, -176), 1.6: ((-158, 0, -40), -18, -176), 2.2: rest})
    b |= left({0: lrest, 0.6: ((-158, 0, 34), -14), 1.1: ((-164, 0, 26), -8), 1.6: ((-158, 0, 40), -18), 2.2: lrest})
    a["stretch"] = anim(2.2, b)

    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: (0, 0, 0), 0.09: (-9, 0, 6), 0.2: (3, 0, -2), 0.35: (0, 0, 0)})}, "neck": {"rotation": rot({0: (0, 0, 0), 0.09: (-13, 0, -7), 0.2: (4, 0, 2), 0.35: (0, 0, 0)})},
                            "core": {"scale": scl({0: (1, 1, 1), 0.09: (1.3, 1.3, 1.3), 0.35: (1, 1, 1)})}})
    # гибель: разваливается — ноги подламываются, руки падают в стороны, голова скатывается, ядро гаснет
    b = {"torso": {"position": pos({0: (0, 0, 0), 0.25: (0, 0.6, 0), 0.6: (0, 5.4, 0), 0.72: (0, 4.8, 0), 0.85: (0, 5.4, 0)}, "easeInQuad"), "rotation": rot({0: (0, 0, 0), 0.25: (-7, 0, 4), 0.6: (15, 0, -5), 0.85: (17, 0, -4)}, "easeInQuad")},
         "neck": {"position": pos({0: (0, 0, 0), 0.4: (0, -0.8, 0), 0.8: (3.2, 8.6, -7.0), 0.9: (3.6, 7.8, -7.6), 1.0: (3.8, 8.6, -8.0)}, "easeInQuad"), "rotation": rot({0: (0, 0, 0), 0.4: (-12, 0, 14), 0.8: (66, 0, 60), 1.0: (78, 0, 78)}, "easeInQuad")},
         "core": {"scale": scl({0: (1, 1, 1), 0.3: (1.5, 1.5, 1.5), 0.7: (0.25, 0.25, 0.25), 1.0: (0.2, 0.2, 0.2)})},
         "arm_r": {"position": pos({0: (0, 0, 0), 0.3: (-0.6, 0, 0), 0.75: (-3.4, 6.0, 0), 0.85: (-3.8, 5.3, 0), 1.0: (-4.0, 6.0, 0)}, "easeInQuad"), "rotation": rot({0: A, 0.3: (-14, 0, 16), 0.75: (-20, 0, 74), 1.0: (-16, 0, 78)}, "easeInQuad")},
         "arm_l": {"position": pos({0: (0, 0, 0), 0.38: (0.6, 0, 0), 0.8: (3.4, 6.0, 0), 0.9: (3.8, 5.3, 0), 1.0: (4.0, 6.0, 0)}, "easeInQuad"), "rotation": rot({0: AL, 0.38: (-14, 0, -16), 0.8: (-20, 0, -72), 1.0: (-16, 0, -76)}, "easeInQuad")},
         "orbit": {"scale": scl({0: (1, 1, 1), 0.6: (0.1, 0.1, 0.1), 1.0: (0, 0, 0)})}}
    both({0: (0, 0, 0), 0.25: (-14, 0, 6), 0.6: (-74, 0, 24), 1.0: (-78, 0, 26)}, "leg", b)
    both({0: (0, 0, 0), 0.25: (22, 0, 0), 0.6: (70, 0, 0), 1.0: (74, 0, 0)}, "shin", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Странствующий арканист (п. 4.123) ---
WANDERER_REST = {"arm_r": (-10, 0, 5), "forearm_r": (-45, 0, 0), "staff": (55, 0, -5), "arm_l": (-4, 0, -5), "forearm_l": (-16, 0, 0)}


def wanderer_anims():
    """Странник: посох стоит у ноги (рука согнута, поворот посоха гасит наклоны руки), фонарь на крюке качается всегда;
    шаг — с посохом: он выносится вперёд вместе с левой ногой. Приподнимает шляпу, толкует ладонью, кивает и качает
    головой, показывает товар; гладит бороду, смотрит на звёзды, поправляет ранец, стучит посохом. Уходит и приходит
    вихрем (vanish, arrive) — сервер переносит его в середине. Позы рук посчитаны решателем (рука → точка)."""
    R = WANDERER_REST

    def arm(side, frames, b, fore=None):
        """frames: {t: (x, y, z, локоть)}; None — поза покоя. Посох в правой руке остаётся отвесным."""
        a0, f0 = R[f"arm_{side}"], R[f"forearm_{side}"]
        full = {t: (*a0, f0[0]) if v is None else v for t, v in frames.items()}
        b[f"arm_{side}"] = {"rotation": rot({t: v[:3] for t, v in full.items()})}
        b[f"forearm_{side}"] = {"rotation": rot({t: (v[3], 0, 0) for t, v in full.items()})}
        if side == "r":
            b["staff"] = {"rotation": rot({t: (-(v[0] + v[3]), -v[1], -v[2]) for t, v in full.items()})}
        return b
    a = {}
    a["ambient"] = anim(6.0, {
        "lantern": {"rotation": lin(osc(6.0, (5, 0, 3), cycles=2))}, "flask": {"rotation": lin(osc(6.0, (4, 0, 5), cycles=2, phase=0.3))},
        "book": {"rotation": lin(osc(6.0, (3, 5, 0), cycles=2, phase=0.55))}, "hat_tip": {"rotation": lin(osc(6.0, (5, 0, 4), cycles=2, phase=0.1))},
        "scarf": {"rotation": lin(osc(6.0, (3, 0, 2), base=(-2, 0, 0), cycles=2, phase=0.7))}, "quill": {"rotation": lin(osc(6.0, (3, 0, 4), cycles=3))},
        "beard": {"rotation": lin(osc(6.0, (1.5, 0, 1), cycles=2, phase=0.4))}}, True)
    L = 4.0
    a["idle"] = anim(L, {
        "torso": {"position": pos(osc(L, (0, 0.22, 0)), "linear"), "rotation": lin(osc(L, (0.8, 0, 0.8), phase=0.2))},
        "neck": {"rotation": lin(osc(L, (1.5, 5, 0), phase=0.4))}, "skirt": {"rotation": lin(osc(L, (1.0, 0, 1.0), phase=0.6))},
        "arm_r": {"rotation": lin(osc(L, (1.2, 0, 0.8), base=R["arm_r"]))}, "forearm_r": {"rotation": lin(osc(L, (1.0, 0, 0), base=R["forearm_r"], phase=0.2))},
        "staff": {"rotation": lin(osc(L, (-1.4, 0, -0.6), base=R["staff"], phase=0.1))},
        "arm_l": {"rotation": lin(osc(L, (1.8, 0, 1.4), base=R["arm_l"], phase=0.3))}, "forearm_l": {"rotation": lin(osc(L, (3, 0, 0), base=R["forearm_l"], phase=0.5))}}, True)
    L = 1.2
    sw = {0: (25, 0, 0), L / 2: (-25, 0, 0), L: (25, 0, 0)}
    b = {"leg_r": {"rotation": rot(sw)}, "leg_l": {"rotation": rot(flip_x(sw))},
         "shin_r": {"rotation": rot({0: (4, 0, 0), L * 0.25: (34, 0, 0), L / 2: (0, 0, 0), L: (4, 0, 0)})},
         "shin_l": {"rotation": rot({0: (0, 0, 0), L / 2: (4, 0, 0), L * 0.75: (34, 0, 0), L: (0, 0, 0)})},
         "torso": {"position": pos(osc(L, (0, 0.45, 0), base=(0, 0.2, 0), cycles=2), "linear"), "rotation": rot({0: (4, 4, 1), L / 2: (4, -4, -1), L: (4, 4, 1)})},
         "neck": {"rotation": rot({0: (-3, -4, 0), L / 2: (-3, 4, 0), L: (-3, -4, 0)})},
         "skirt": {"rotation": rot({0: (3, -3, 2), L / 4: (5, 0, 0), L / 2: (3, 3, -2), L * 0.75: (5, 0, 0), L: (3, -3, 2)})},
         "pack": {"rotation": lin(osc(L, (1.6, 0, 1.2), cycles=2, phase=0.2))}, "scarf": {"rotation": lin(osc(L, (4, 0, 3), base=(-10, 0, 0), cycles=2))},
         "hat_tip": {"rotation": lin(osc(L, (6, 0, 2), base=(5, 0, 0), cycles=2, phase=0.3))}}
    arm("r", {0: (6, 0, 5, -36), L / 2: (-28, 0, 5, -40), L: (6, 0, 5, -36)}, b)
    arm("l", {0: (-26, 0, -5, -26), L / 2: (22, 0, -5, -12), L: (-26, 0, -5, -26)}, b)
    a["walk"] = anim(L, b, True)

    def act(length, r=None, l=None, **bones):
        b = {}
        if r:
            arm("r", r, b)
        if l:
            arm("l", l, b)
        for name, frames in bones.items():
            kind, _, bone = name.partition("_")
            b.setdefault(bone, {})[{"r": "rotation", "p": "position", "s": "scale"}[kind]] = {"r": rot, "p": pos, "s": scl}[kind](frames)
        return anim(length, b)
    O = (0, 0, 0)
    HAT, OPEN, SHOW, ASIDE, BEARD = (-106, 4, -12, -59), (-21, 13, -3, -60), (-34, 10, -6, -58), (-8, 3, -33, -88), (-13, 44, -16, -120)
    # приветствие: берётся за поля, приподнимает шляпу, лёгкий поклон
    a["greet"] = act(2.2, l={0: None, 0.45: HAT, 0.75: (-116, 4, -14, -54), 1.35: (-110, 4, -12, -58), 1.65: HAT, 2.2: None},
                     r_torso={0: O, 0.45: (2, 0, 0), 0.8: (12, 0, 0), 1.35: (12, 0, 0), 1.7: (2, 0, 0), 2.2: O},
                     r_neck={0: O, 0.8: (8, 0, 0), 1.35: (8, 0, 0), 1.7: O, 2.2: O},
                     p_hat={0: O, 0.45: O, 0.78: (0, -2.4, 0.4), 1.35: (0, -2.2, 0.4), 1.65: O, 2.2: O},
                     r_hat={0: O, 0.45: O, 0.78: (-18, 0, -8), 1.35: (-16, 0, -8), 1.65: O, 2.2: O})
    # разговор: ладонь ходит перед собой, голова поддакивает
    a["talk"] = act(2.6, l={0: None, 0.35: OPEN, 0.75: ASIDE, 1.15: OPEN, 1.6: (-30, 8, -12, -70), 2.0: ASIDE, 2.6: None},
                    r_neck={0: O, 0.35: (4, 6, 0), 0.75: (-2, -6, 2), 1.15: (5, 3, 0), 1.6: (-2, 5, -2), 2.0: (4, -4, 0), 2.6: O},
                    r_torso={0: O, 0.75: (2, -5, 0), 1.6: (2, 4, 0), 2.6: O})
    a["yes"] = act(1.2, l={0: None, 0.3: (-26, 16, -4, -66), 0.8: (-24, 14, -4, -62), 1.2: None},
                   r_neck={0: O, 0.22: (16, 0, 0), 0.42: (-4, 0, 0), 0.64: (14, 0, 0), 0.86: (-2, 0, 0), 1.2: O}, r_torso={0: O, 0.3: (4, 0, 0), 1.2: O})
    a["no"] = act(1.3, l={0: None, 0.3: (-24, 20, -10, -84), 0.55: (-24, 2, -26, -84), 0.8: (-24, 20, -10, -84), 1.3: None},
                  r_neck={0: O, 0.22: (2, 18, 0), 0.5: (2, -18, 0), 0.78: (2, 14, 0), 1.0: (0, -6, 0), 1.3: O})
    # товар лицом: ладонь вперёд, показал — и к покупателю поклоном
    a["present"] = act(1.8, l={0: None, 0.4: SHOW, 1.3: (-38, 10, -6, -52), 1.8: None}, r_torso={0: O, 0.4: (7, 6, 0), 1.3: (7, 6, 0), 1.8: O},
                       r_neck={0: O, 0.4: (4, -6, 6), 1.3: (4, -6, 6), 1.8: O})
    # уходит: посох вверх, удар пяткой оземь (0.45 с), вихрь — тонкой свечой вверх (0.75 с)
    UP, DOWN = (-44, 0, 6, -78), (-16, 0, 5, -40)
    a["vanish"] = act(0.8, r={0: None, 0.28: UP, 0.45: DOWN, 0.8: DOWN}, r_torso={0: O, 0.28: (-6, 0, 0), 0.45: (8, 0, 0), 0.8: (0, 0, 0)},
                      r_root={0: O, 0.45: O, 0.8: (0, 300, 0)}, s_root={0: (1, 1, 1), 0.45: (1, 1, 1), 0.62: (0.7, 1.12, 0.7), 0.78: (0.02, 1.5, 0.02), 0.8: (0, 0, 0)})
    a["vanish"]["loop"] = "hold_on_last_frame"
    a["arrive"] = act(1.0, r={0: DOWN, 0.4: UP, 0.6: DOWN, 1.0: None}, r_torso={0: O, 0.4: (-5, 0, 0), 0.6: (6, 0, 0), 1.0: O},
                      r_root={0: (0, -300, 0), 0.36: O, 1.0: O}, s_root={0: (0.02, 1.5, 0.02), 0.2: (0.75, 1.1, 0.75), 0.36: (1.06, 0.95, 1.06), 0.5: (1, 1, 1), 1.0: (1, 1, 1)})
    # причуды
    a["beard"] = act(3.0, l={0: None, 0.5: BEARD, 0.95: (-9, 42, -14, -108), 1.35: BEARD, 1.85: (-9, 42, -14, -106), 2.3: BEARD, 3.0: None},
                     r_neck={0: O, 0.5: (-4, 0, 6), 2.3: (-6, 4, 6), 3.0: O}, r_beard={0: O, 0.5: O, 0.95: (5, 0, 0), 1.35: O, 1.85: (5, 0, 0), 2.3: O, 3.0: O})
    a["stargaze"] = act(3.6, l={0: None, 0.7: (-88, 10, 16, -84), 2.8: (-90, 6, 18, -82), 3.6: None},
                        r_neck={0: O, 0.7: (-30, 0, 0), 1.7: (-32, 18, 0), 2.8: (-30, -12, 0), 3.6: O}, r_torso={0: O, 0.7: (-6, 0, 0), 2.8: (-6, 0, 0), 3.6: O},
                        r_hat={0: O, 0.7: (-8, 0, 0), 2.8: (-8, 0, 0), 3.6: O})
    a["shrug_pack"] = act(1.6, l={0: None, 0.35: (-20, 24, -14, -110), 1.1: (-24, 24, -14, -112), 1.6: None},
                          r_torso={0: O, 0.35: (8, 0, 0), 0.6: (-4, 0, 0), 0.9: (3, 0, 0), 1.6: O}, p_pack={0: O, 0.35: (0, 0.6, 0), 0.6: (0, -1.3, 0), 0.85: (0, 0.3, 0), 1.1: O, 1.6: O},
                          r_pack={0: O, 0.35: (3, 0, 0), 0.6: (-7, 0, 2), 0.85: (3, 0, 0), 1.6: O})
    a["tap"] = act(1.8, r={0: None, 0.35: UP, 0.55: DOWN, 0.95: UP, 1.15: DOWN, 1.8: None}, r_neck={0: O, 0.35: (6, 8, 0), 1.15: (8, 8, 0), 1.8: O},
                   r_lantern={0: O, 0.55: (0, 0, 0), 0.68: (16, 0, 10), 0.85: (-10, 0, -6), 1.15: O, 1.28: (18, 0, 10), 1.5: (-9, 0, -5), 1.8: O})
    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: O, 0.1: (-10, 0, 5), 0.35: O})}, "neck": {"rotation": rot({0: O, 0.1: (-10, 0, -6), 0.35: O})},
                            "hat": {"position": pos({0: O, 0.1: (0, -1.4, 0), 0.35: O})}})
    # гибель (только от /kill и пустоты): оседает на колени и рассыпается светом — вихрь вниз
    b = {"torso": {"rotation": rot({0: O, 0.6: (24, 0, 0), 1.0: (30, 0, 0)}), "position": pos({0: O, 0.6: (0, 5, 0), 1.0: (0, 5.5, 0)})},
         "neck": {"rotation": rot({0: O, 0.6: (26, 0, 0), 1.0: (30, 0, 0)})}, "root": {"scale": scl({0: (1, 1, 1), 0.7: (1, 1, 1), 1.0: (0.2, 0.05, 0.2)})}}
    both({0: O, 0.6: (-60, 0, 6), 1.0: (-62, 0, 6)}, "leg", b)
    both({0: O, 0.6: (100, 0, 0), 1.0: (104, 0, 0)}, "shin", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Ожившая книга (п. 4.123) ---
def tome_anims():
    """Книга-хищница: парит, взмахивая крышками; кусает — распахивается и смыкает половины; чернила — трясётся и
    раскрывается настежь; листает себя, встряхивается; спит захлопнутой на полу (поза shut). y > 0 у cover_r — край
    половины вперёд, к зрителю; в покое половины раскрыты на 24° (поворот самой модели)."""
    def covers(frames, b, easing="easeInOutSine"):
        b["cover_r"] = {"rotation": rot({t: (0, v, 0) for t, v in frames.items()}, easing)}
        b["cover_l"] = {"rotation": rot({t: (0, -v, 0) for t, v in frames.items()}, easing)}
        return b

    def flap(L, amp, base=0.0, cycles=1):
        return {"cover_r": {"rotation": lin(osc(L, (0, amp, 0), base=(0, base, 0), cycles=cycles))}, "cover_l": {"rotation": lin(osc(L, (0, -amp, 0), base=(0, -base, 0), cycles=cycles))}}
    O, HID = (0, 0, 0), {"flip": {"scale": scl({0: (0, 0, 0), 0.01: (0, 0, 0)})}}
    a = {"ambient": anim(8.0, {
        "leaves": {"rotation": lin({0: O, 8.0: (0, 360, 0)}), "position": pos(osc(8.0, (0, 0.8, 0), cycles=2), "linear")},
        **{f"leaf_{i}": {"rotation": lin(osc(8.0, (24, 14, 18), cycles=2 + i % 2, phase=0.3 * i))} for i in range(3)},
        **{f"ribbon_{i}": {"rotation": lin(osc(8.0, (9 + 4 * i, 0, 5), base=(-4, 0, 0), cycles=5, phase=-0.12 * i))} for i in range(3)}}, True)}
    L = 2.4
    a["idle"] = anim(L, {"torso": {"position": pos(osc(L, (0, 1.0, 0), base=(0, -1, 0)), "linear"), "rotation": lin(osc(L, (2, 0, 2), phase=0.3))}, **flap(L, 11, 0), **HID}, True)
    L = 0.7
    a["walk"] = anim(L, {"torso": {"position": pos(osc(L, (0, 1.1, 0), base=(0, -1, 0), phase=0.25), "linear"), "rotation": lin(osc(L, (4, 0, 0), base=(10, 0, 0)))}, **flap(L, 30, -4), **HID}, True)
    # укус: распахнулась назад (0.3 с), хлоп вперёд (0.42 с) — половины сходятся, клыки в замок
    a["bite"] = anim(0.9, covers({0: 0, 0.3: -34, 0.42: 62, 0.56: 58, 0.9: 0}, {
        "torso": {"position": pos({0: O, 0.3: (0, -1.5, 3), 0.42: (0, 0, -8), 0.56: (0, 0, -7), 0.9: O}), "rotation": rot({0: O, 0.3: (-16, 0, 0), 0.42: (14, 0, 0), 0.9: O})}}))
    # чернила: дрожит всё сильнее, раскрывается настежь (0.7 с), листы летят
    b = covers({0: 0, 0.12: 18, 0.24: -6, 0.36: 24, 0.48: -4, 0.6: 34, 0.72: -46, 1.0: -40, 1.4: 0}, {
        "torso": {"rotation": rot({0: O, 0.12: (0, 0, 7), 0.24: (0, 0, -7), 0.36: (0, 0, 9), 0.48: (0, 0, -9), 0.6: (10, 0, 0), 0.72: (-20, 0, 0), 1.4: O})},
        "leaves": {"scale": scl({0: (1, 1, 1), 0.6: (0.6, 0.6, 0.6), 0.8: (1.5, 1.2, 1.5), 1.4: (1, 1, 1)})}})
    a["ink"] = anim(1.4, b)
    # взлёт со сна: крышки разлетаются, рывок вверх
    a["wake"] = anim(0.9, covers({0: 64, 0.25: 60, 0.45: -30, 0.65: 12, 0.9: 0}, {
        "torso": {"position": pos({0: (0, 5.0, 0), 0.2: (0, 5.4, 0), 0.5: (0, -4, 0), 0.9: O}), "rotation": rot({0: O, 0.1: (0, 0, 8), 0.2: (0, 0, -8), 0.5: (-14, 0, 0), 0.9: O})},
        "leaves": {"scale": scl({0: (0, 0, 0), 0.3: (0, 0, 0), 0.6: (1.2, 1.2, 1.2), 0.9: (1, 1, 1)})}}))
    # листает себя: лист переворачивается справа налево трижды
    fr, sc = {0: (0, 24, 0)}, {0: (0, 0, 0)}
    for i in range(3):
        t = 0.3 + 0.5 * i
        fr.update({t: (0, 24, 0), t + 0.4: (0, 156, 0), t + 0.45: (0, 156, 0), t + 0.46: (0, 24, 0)})
        sc.update({t - 0.01: (0, 0, 0), t: (1, 1, 1), t + 0.44: (1, 1, 1), t + 0.45: (0, 0, 0)})
    a["riffle"] = anim(2.0, {"flip": {"rotation": rot(fr), "scale": scl(sc, "linear")}, "torso": {"rotation": rot({0: O, 0.4: (8, 0, 0), 1.6: (8, 0, 0), 2.0: O})}})
    a["shake"] = anim(1.2, covers({0: 0, 0.2: 30, 0.35: -18, 0.5: 28, 0.65: -16, 0.8: 22, 1.2: 0}, {"torso": {"rotation": rot({0: O, 0.2: (0, 14, 6), 0.4: (0, -14, -6), 0.6: (0, 12, 6), 0.8: (0, -10, -4), 1.2: O})}}))
    shut = {"torso": {"position": pos({0: (0, 5.0, 0), 1.0: (0, 5.0, 0)})}, "leaves": {"scale": scl({0: (0, 0, 0), 1.0: (0, 0, 0)})}, **HID}
    a["shut_in"] = anim(0.6, covers({0: 0, 0.25: -14, 0.45: 64, 0.6: 64}, {"torso": {"position": pos({0: O, 0.45: (0, 5.4, 0), 0.6: (0, 5.0, 0)})}, "leaves": {"scale": scl({0: (1, 1, 1), 0.4: (0, 0, 0), 0.6: (0, 0, 0)})}, **HID}))
    a["shut"] = anim(1.0, covers({0: 64, 1.0: 64}, shut), True)
    a["hurt"] = anim(0.35, covers({0: 0, 0.1: 26, 0.35: 0}, {"torso": {"rotation": rot({0: O, 0.1: (-18, 0, 12), 0.35: O})}}))
    b = covers({0: 0, 0.2: -40, 0.6: -62, 1.0: -66}, {
        "torso": {"position": pos({0: O, 0.2: (0, -3, 0), 0.7: (0, 8.6, 0), 1.0: (0, 8.6, 0)}, "easeInQuad"), "rotation": rot({0: O, 0.2: (-20, 0, 10), 0.7: (84, 0, 24), 1.0: (86, 0, 26)}, "easeInQuad")},
        "leaves": {"scale": scl({0: (1, 1, 1), 0.4: (1.7, 1.2, 1.7), 1.0: (2.2, 0.4, 2.2)}), "rotation": rot({0: O, 1.0: (0, 140, 0)})}, **HID})
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


def staged_daughter(kind):
    n = f"slime_daughter_{kind}"
    return boss_stages.daughter(maiden_anims(n), kind, MAIDEN_SCALE[n], source_bones(n).__contains__, ARM, FORE, HAND)


def staged_voice(v):
    has = source_bones(f"choir_{v}").__contains__
    return boss_stages.voice_life(boss_stages.voice(boss_stages.voice_moves(voice_anims(v), v, has), v, VOICE_POSE[v], VOICE_ITEM[v], has), has)


# ---------- п. 4.154: движения новых костей медузы, друзника и грозовика
def layer(a, name, bones):
    """Добавить к анимации кости (или заменить их дорожки)."""
    for k, v in bones.items():
        a[name]["bones"].setdefault(k, {}).update(v)


def plus_prism(a):
    """Медуза: по шестнадцати лопастям края бежит волна, щупальца и рюши отстают от колокола; сжался — лопасти поджаты,
    толкнулся — распахнуты."""
    def laps(fn, hair=None, phases=16):
        b = {}
        for i in range(16):
            b[f"lap_{i}"] = {"rotation": fn(i)}
            if i % 2 == 0 and hair:
                b[f"hair_{i}"] = {"rotation": hair(i)}
        return b

    def ribbons(L, amp, n=1):
        b = {}
        for i in range(4):
            for j, part in enumerate(("", "b", "c")):
                b[f"ribbon{i}{part}"] = {"rotation": lin(osc(L, (amp * (1 + 0.5 * j), 0, amp * 0.7 * (1 + 0.5 * j)), phase=i * 0.25 - j * 0.16, cycles=n))}
        return b
    layer(a, "ambient", {**laps(lambda i: lin(osc(4.0, (5, 0, 0), phase=i / 8.0, cycles=2)), lambda i: lin(osc(4.0, (9, 0, 5), phase=i / 8.0 - 0.18, cycles=2))), **ribbons(4.0, 5)})
    for name, L, out, back in (("idle", 2.0, -12, 7), ("walk", 2.0, -26, 12)):
        # колокол раскрылся — край загнут внутрь, сжался — толчок: лопасти наружу, щупальца следом
        layer(a, name, {**laps(lambda i: rot({0: (0, 0, 0), L * 0.3: (back, 0, 0), L * 0.55: (out, 0, 0), L: (0, 0, 0)}),
                               lambda i: rot({0: (out * -0.4, 0, 0), L * 0.4: (back * 0.6, 0, 0), L * 0.72: (out * 1.3, 0, 0), L: (out * -0.4, 0, 0)}))})
        layer(a, name, {f"ribbon{i}{p}": {"rotation": rot({0: (0, 0, 0), L * (0.35 + 0.08 * j): ((4 + 2 * j) * (1 if i % 2 else -1) * (-out / 14), 0, 0), L * (0.7 + 0.06 * j): (0, 0, (3 + 2 * j) * (1 if i < 2 else -1)), L: (0, 0, 0)})}
                        for i in range(4) for j, p in enumerate(("", "b", "c"))})
    layer(a, "charge", {**laps(lambda i: rot({0: (0, 0, 0), 0.35: (24, 0, 0), 1.0: (30, 0, 0), 1.2: (-14, 0, 0)}), lambda i: rot({0: (0, 0, 0), 0.4: (26, 0, 0), 1.0: (34, 0, 0), 1.2: (-20, 0, 0)})),
                        "crest": {"scale": scl({0: (1, 1, 1), 0.4: (1.05, 1.12, 1.05), 1.0: (1.1, 1.25, 1.1), 1.2: (1, 1, 1)})}})
    layer(a, "shoot", {**laps(lambda i: rot({0: (30, 0, 0), 0.1: (-44, 0, 0), 0.24: (-30, 0, 0), 0.5: (0, 0, 0)}), lambda i: rot({0: (30, 0, 0), 0.16: (-60, 0, 0), 0.5: (0, 0, 0)})),
                       "crest": {"scale": scl({0: (1.1, 1.25, 1.1), 0.1: (1, 0.86, 1), 0.5: (1, 1, 1)})}})
    layer(a, "pulse", {**laps(lambda i: rot({0: (0, 0, 0), 0.5: (32, 0, 0), 0.6: (-62, 0, 0), 0.78: (-34, 0, 0), 1.0: (0, 0, 0)}, "easeOutQuad"),
                              lambda i: rot({0: (0, 0, 0), 0.5: (36, 0, 0), 0.68: (-80, 0, 0), 1.0: (0, 0, 0)}, "easeOutQuad")),
                       "crest": {"scale": scl({0: (1, 1, 1), 0.5: (0.92, 0.85, 0.92), 0.6: (1.15, 1.3, 1.15), 1.0: (1, 1, 1)})}})
    # перезвон: волна обходит край по кругу вслед за подвесками
    layer(a, "chime", laps(lambda i: rot({0: (0, 0, 0), 0.1 + i * 0.075: (0, 0, 0), 0.22 + i * 0.075: (-30, 0, 0), 0.45 + i * 0.075: (6, 0, 0), 0.6 + i * 0.075: (0, 0, 0), 1.8: (0, 0, 0)})))
    layer(a, "spin", {**laps(lambda i: rot(hold(0.7, 1.7, 2.4, -34, 0, 0)), lambda i: rot(hold(0.8, 1.7, 2.4, -48, 0, -16))),
                      **{f"chain{i}": {"rotation": rot(hold(0.8, 1.7, 2.4, round(-30 * math.sin(math.radians(d)), 1), 0, round(30 * math.cos(math.radians(d)), 1)))} for i, (d, _) in enumerate(PRISM_CHAINS)}})
    layer(a, "hurt", laps(lambda i: rot({0: (0, 0, 0), 0.08: (-34 if i % 2 else 20, 0, 0), 0.3: (0, 0, 0)})))
    layer(a, "death", {**laps(lambda i: rot({0: (0, 0, 0), 0.3: (-30, 0, 0), 1.0: (44, 0, 0)}), lambda i: rot({0: (0, 0, 0), 1.0: (30, 0, 20)})),
                       "crest": {"scale": scl({0: (1, 1, 1), 1.0: (0.6, 0.3, 0.6)})}})
    return a


def plus_druse(a):
    """Друзник: щитки чуть расходятся с дыханием, гребень хвоста и шипы живут, при испуге всё прижато, при выстреле — дыбом."""
    scutes = range(13)
    a["ambient"]["bones"]["tail"] = {"rotation": lin(osc(4.0, (2, 9, 0), cycles=1))}
    layer(a, "ambient", {f"spine_{j}": {"rotation": lin(osc(4.0, (5, 0, 3), phase=-0.12 * j, cycles=2))} for j in range(3)})
    layer(a, "idle", {f"scute_{i}": {"scale": scl(osc(4.0, (0.022, 0.05, 0.022), base=(1.01, 1.02, 1.01), phase=(i % 8) / 16.0), "linear")} for i in scutes})
    layer(a, "idle", {"druse": {"scale": scl(osc(4.0, (0.012, 0.03, 0.012), base=(1, 1, 1), phase=0.1), "linear")}, "jaw": {"rotation": rot(seq((0, 0, 0, 0), (2.2, 0, 0, 0), (2.5, 7, 0, 0), (2.8, 1, 0, 0), (3.1, 6, 0, 0), (3.4, 0, 0, 0), (4.0, 0, 0, 0)))}})
    tight = {f"scute_{i}": {"scale": scl({0: (1, 1, 1), 0.3: (0.95, 0.7, 0.95), 2.6: (0.95, 0.7, 0.95), 2.8: (1.06, 1.3, 1.06), 3.0: (1, 1, 1)})} for i in scutes}
    # голова и лапы уходят в панцирь целиком: у новой модели они крупнее прежних
    tuck = lambda v, one=(0, 0, 0): {0: one, 0.3: v, 2.6: v, 3.0: one}
    layer(a, "hide", {"neck": {"position": pos(tuck((0, 0.7, 9.2))), "rotation": rot(tuck((4, 0, 0))), "scale": scl(tuck((0.8, 0.72, 0.9), (1, 1, 1)))},
                      "tail": {"position": pos(tuck((0, 0.4, -5.0))), "rotation": rot(tuck((8, 0, 0))), "scale": scl(tuck((0.6, 0.6, 0.6), (1, 1, 1)))}})
    for leg, m in (("leg_f_r", 1), ("leg_h_r", 1), ("leg_f_l", -1), ("leg_h_l", -1)):
        layer(a, "hide", {leg: {"position": pos(tuck((1.8 * m, 1.8, 0.6 if "f" in leg else -0.6))), "scale": scl(tuck((0.8, 0.34, 0.8), (1, 1, 1)))}})
    layer(a, "peek", {"neck": {"position": pos(seq((0, 0, 0, 0), (0.25, 0, 1.2, 7.4), (0.8, 0, 1.2, 7.4), (1.3, 0, -0.2, -0.4), (2.3, 0, -0.2, -0.4), (2.8, 0, 0, 0))),
                               "scale": scl(seq((0, 1, 1, 1), (0.25, 0.86, 0.8, 0.92), (0.8, 0.86, 0.8, 0.92), (1.3, 1, 1, 1), (2.8, 1, 1, 1)))}})
    layer(a, "hide", {**tight, **{f"spine_{j}": {"rotation": rot(hold(0.3, 2.6, 3.0, -48, 0, 0))} for j in range(3)}})
    layer(a, "charge", {f"spine_{j}": {"rotation": rot(seq((0, 0, 0, 0), (0.2, 30, 0, 0), (0.45, -26, 0, 0), (0.8, 0, 0, 0)))} for j in range(3)})
    pop = {f"scute_{i}": {"scale": scl(seq((0, 1, 1, 1), (0.2, 0.95, 0.75, 0.95), (0.34, 1.1, 1.9, 1.1), (0.6, 1, 0.95, 1), (1.0, 1, 1, 1)))} for i in scutes}
    pop.update({f"sprout_{i}": {"scale": scl(seq((0, 1, 1, 1), (0.2, 0.9, 0.55, 0.9), (0.34, 1.25, 1.7, 1.25), (0.62, 1, 0.92, 1), (1.0, 1, 1, 1)))} for i in range(8)})
    pop.update({f"spine_{j}": {"rotation": rot(seq((0, 0, 0, 0), (0.2, -30, 0, 0), (0.34, 34, 0, 0), (1.0, 0, 0, 0)))} for j in range(3)})
    layer(a, "burst", pop)
    layer(a, "shake", {f"scute_{i}": {"rotation": lin(seq((0, 0, 0, 0), (0.2 + 0.02 * i, 0, 0, 5), (0.4 + 0.02 * i, 0, 0, -5), (0.6 + 0.02 * i, 0, 0, 4), (0.8 + 0.02 * i, 0, 0, -3), (1.6, 0, 0, 0)))} for i in scutes})
    layer(a, "stretch", {f"spine_{j}": {"rotation": rot(hold(0.7, 1.6, 2.2, 28, 0, 0))} for j in range(3)})
    layer(a, "death", {f"sprout_{i}": {"scale": scl({0: (1, 1, 1), 0.7: (1, 1, 1), 1.0: (0.8, 0.5, 0.8)})} for i in range(8)})
    return a


def plus_djinn(a):
    """Грозовик: хвост-воронка вьётся, гриву сносит, руки живут — копят заряд перед грудью, выталкивают разряд, разводят грозу."""
    def arms(name, fr, claw=None):
        both(fr, "arm", a[name]["bones"])
        if claw:
            for j in range(3):
                both({t: (x, y + (j - 1) * 0.5 * x, z) for t, (x, y, z) in claw.items()}, f"claw{j}", a[name]["bones"])
    for i in range(4):
        layer(a, "ambient", {f"mane_{i}": {"rotation": lin(osc(4.0, (6, 8, 0), phase=0.23 * i, cycles=2))}})
    for s in range(3):
        layer(a, "ambient", {f"funnel_{s}": {"rotation": lin({0: (0, 0, 0), 4.0: (0, 1080, 0)} if s == 0 else osc(4.0, (6 * s, 0, 6 * s), phase=-0.2 * s, cycles=2))}})
    layer(a, "ambient", {"collar": {"rotation": lin(osc(4.0, (0, 14, 0))), "scale": scl(osc(4.0, (0.04, 0.06, 0.04), base=(1, 1, 1), phase=0.5, cycles=2), "linear")}})
    arms("idle", osc(3.0, (7, 4, 5), phase=0.15), osc(3.0, (12, 0, 0), base=(6, 0, 0), phase=0.4))
    arms("walk", {0: (24, 0, 22), 0.75: (32, 0, 28), 1.5: (24, 0, 22)}, {0: (24, 0, 0), 0.75: (14, 0, 0), 1.5: (24, 0, 0)})
    # заряд: ладони сходятся перед ядром и дрожат; выстрел: руки выброшены вперёд, когти врозь
    arms("charge", {0: (0, 0, 0), 0.3: (-14, -26, 0), 0.6: (-18, -34, 0), 0.7: (-21, -31, 0), 0.8: (-17, -36, 0), 0.9: (-21, -32, 0), 1.0: (-18, -36, 0)}, {0: (0, 0, 0), 0.4: (28, 0, 0), 1.0: (36, 0, 0)})
    arms("zap", {0: (-18, -36, 0), 0.08: (-52, 8, 0), 0.2: (-46, 6, 0), 0.45: (0, 0, 0)}, {0: (36, 0, 0), 0.08: (-34, 0, 0), 0.25: (-24, 0, 0), 0.45: (0, 0, 0)})
    both({0: (0, 0, 0), 0.08: (0, 0.4, -3.4), 0.2: (0, 0.2, -2.6), 0.45: (0, 0, 0)}, "arm", a["zap"]["bones"], kind="position", fn=pos)
    arms("nova", {0: (0, 0, 0), 0.1: (20, -40, 0), 0.22: (-30, 62, 30), 0.45: (-22, 50, 24), 0.8: (0, 0, 0)}, {0: (0, 0, 0), 0.1: (36, 0, 0), 0.24: (-30, 0, 0), 0.8: (0, 0, 0)})
    arms("rumble", {0: (0, 0, 0), 0.25: (-24, 10, 0), 0.45: (-8, 4, 0), 0.65: (-26, 10, 0), 0.85: (-8, 4, 0), 1.6: (0, 0, 0)}, {0: (0, 0, 0), 0.3: (30, 0, 0), 1.0: (30, 0, 0), 1.6: (0, 0, 0)})
    arms("swirl", {0: (0, 0, 0), 0.6: (-10, 56, 16), 1.5: (-10, 56, 16), 2.0: (0, 0, 0)})
    arms("fizz", {0: (0, 0, 0), 0.12: (-18, 0, 14), 0.24: (6, 0, -6), 0.36: (-16, 0, 12), 0.48: (6, 0, -4), 0.62: (-10, 0, 6), 1.2: (0, 0, 0)})
    arms("hurt", {0: (0, 0, 0), 0.1: (-26, 26, 14), 0.3: (0, 0, 0)})
    for name, L, k in (("nova", 0.8, 1.35), ("swirl", 2.0, 1.2)):
        layer(a, name, {"funnel_0": {"rotation": lin({0: (0, 0, 0), L: (0, 720, 0)}), "scale": scl({0: (1, 1, 1), L * 0.3: (k, 0.9, k), L: (1, 1, 1)})}})
        layer(a, name, {"collar": {"scale": scl({0: (1, 1, 1), L * 0.28: (k, 0.9, k), L: (1, 1, 1)}), "rotation": lin({0: (0, 0, 0), L: (0, 360, 0)})}})
    layer(a, "death", {**{k: {"scale": scl({0: (1, 1, 1), 0.45: (1.3, 1.1, 1.3), 1.0: (0.05, 0.05, 0.05)}, "easeInCubic")} for k in ("collar", "funnel_0", "arm_r", "arm_l", "bolts")}})
    return a


# ---------- конец п. 4.154


# ---------- п. 4.158: движения новых костей слизи, мотылька, скарабея, цапли и тома
def plus_blob(a):
    """Слизь: завиток на макушке отстаёт от тела, пасть (кость mouth) закрыта всегда, кроме броска, отрыжки и испуга —
    тогда прячется улыбка; лист и монета в студне кружатся; причуда gulp — ловит ртом невидимую мошку."""
    Z = 0.01

    def maw(name, *fr):
        """fr: (t, ширина, высота) — раскрытие пасти; улыбка видна, пока пасть закрыта."""
        L = a[name]["animation_length"]
        fr = [(0, Z, Z), *fr] + ([(L, Z, Z)] if fr[-1][0] < L else [])
        m = {t: (max(w, Z), max(h, Z), 1.0) for t, w, h in fr}
        layer(a, name, {"mouth": {"scale": scl(m)}, "smile": {"scale": scl({t: (1, 1, 1) if v[0] <= Z else (Z, Z, Z) for t, v in m.items()}, "easeInCubic")}})
    tip = lambda name, *fr: layer(a, name, {"tip": {"rotation": rot(seq((0, 0, 0, 0), *fr, (a[name]["animation_length"], 0, 0, 0)))}})
    layer(a, "ambient", {"mouth": {"scale": scl({0: (Z, Z, Z), 6.0: (Z, Z, Z)})}, "tip": {"rotation": lin(osc(6.0, (7, 0, 9), cycles=3))},
                         "deb_3": {"rotation": lin(osc(6.0, (20, 30, 16), cycles=2))}, "deb_4": {"rotation": lin({0: (0, 0, 0), 6.0: (0, 360, 0)})}})
    tip("hop", (0.12, -34, 0, 0), (0.4, -12, 0, 0), (0.6, 24, 0, 0), (0.75, -9, 0, 0))
    tip("land", (0.1, 42, 0, 8), (0.26, -24, 0, -6), (0.44, 15, 0, 4), (0.64, -7, 0, -2))
    tip("lunge", (0.1, -30, 0, 0), (0.24, 40, 0, 0), (0.45, -16, 0, 0), (0.62, 6, 0, 0))
    tip("hurt", (0.1, 26, 0, -20), (0.22, -14, 0, 10))
    tip("burp", (0.7, 14, 0, 0), (1.0, 22, 0, 0), (1.14, -46, 0, 0), (1.34, 20, 0, 0), (1.6, -6, 0, 0))
    layer(a, "peek", {"tip": {"rotation": rot(seq((0, 0, 0, 0), (0.65, -26, 0, 0), (0.95, -20, 0, -26), (1.15, -20, 0, -26), (1.45, -20, 0, 26), (1.65, -20, 0, 26), (2.05, 28, 0, 0), (2.3, -10, 0, 0), (2.6, 0, 0, 0))),
                              "scale": scl(seq((0, 1, 1, 1), (0.65, 0.85, 1.5, 0.85), (1.75, 0.85, 1.5, 0.85), (2.05, 1.1, 0.8, 1.1), (2.6, 1, 1, 1)))}})
    maw("hop", (0.05, 0, 0), (0.14, 0.55, 0.62), (0.45, 0.5, 0.55), (0.6, 0, 0))
    maw("lunge", (0.03, 0, 0), (0.1, 0.9, 0.8), (0.24, 1.25, 1.45), (0.42, 1.1, 1.0), (0.56, 0, 0))
    maw("burp", (0.98, 0, 0), (1.1, 0.95, 1.2), (1.3, 1.05, 0.95), (1.52, 0, 0))
    maw("hurt", (0.02, 0, 0), (0.08, 0.7, 0.75), (0.24, 0.6, 0.6), (0.33, 0, 0))
    maw("death", (0.05, 0, 0), (0.2, 0.9, 1.1), (0.55, 0.9, 1.0), (1.0, 0.8, 0.9))
    # купол ниже прежнего: ядро при отрыжке не должно пробивать макушку, а лицо в броске — уходить в землю
    layer(a, "burp", {"core": {"position": pos(seq((0, 0, 0, 0), (1.0, 0, 0.9, 0), (1.14, 0, -0.9, 0), (1.45, 0, 0.3, 0), (1.9, 0, 0, 0))), "scale": scl(seq((0, 1, 1, 1), (1.0, 0.85, 0.85, 0.85), (1.14, 1.08, 1.08, 1.08), (1.9, 1, 1, 1)))}})
    layer(a, "lunge", {"jelly": {"rotation": rot(seq((0, 0, 0, 0), (0.1, -14, 0, 0), (0.24, 15, 0, 0), (0.45, 8, 0, 0), (0.8, 0, 0, 0))),
                                 "position": pos(seq((0, 0, 0, 0), (0.1, 0, 0, 1.0), (0.24, 0, -1.6, -2.2), (0.45, 0, -0.5, -1.2), (0.8, 0, 0, 0)))}})
    b = _splash({}, 1.62, 1.86, 2.2, out=0.8)
    b["jelly"] = {"rotation": rot(seq((0, 0, 0, 0), (0.35, -13, 0, 0), (0.6, -15, 0, 7), (0.85, -15, 0, -6), (1.02, -17, 0, 0), (1.14, 9, 0, 0), (1.4, 2, 0, 0), (2.2, 0, 0, 0))),
                  "scale": scl(seq((0, 1, 1, 1), (0.35, 0.94, 1.12, 0.94), (1.02, 0.9, 1.2, 0.9), (1.14, 1.1, 0.88, 1.1), (1.34, 1.06, 0.92, 1.08), (1.6, 0.92, 1.14, 0.92), (1.72, 1.1, 0.9, 1.1), (1.95, 0.98, 1.02, 0.98), (2.2, 1, 1, 1)))}
    b["core"] = {"position": pos(seq((0, 0, 0, 0), (1.02, 0, -1.4, 0), (1.14, 0, 0.6, 0), (1.45, 0, 0.8, 0), (1.62, 0, -1.8, 0), (1.8, 0, 0.5, 0), (2.2, 0, 0, 0)))}
    b["debris"] = {"position": pos(seq((0, 0, 0, 0), (1.14, 0, 0, 0), (1.62, 0, -1.6, 0), (1.85, 0, 1.0, 0), (2.2, 0, 0, 0)))}
    a["gulp"] = anim(2.2, b)
    tip("gulp", (0.35, -20, 0, 0), (0.6, -16, 0, 16), (0.85, -16, 0, -14), (1.14, 40, 0, 0), (1.4, -14, 0, 0), (1.62, 12, 0, 0), (1.9, -4, 0, 0))
    maw("gulp", (0.4, 0, 0), (0.6, 0.6, 0.7), (0.9, 0.65, 0.75), (1.02, 1.1, 1.35), (1.12, 0, 0))
    return a


def plus_flit(a):
    """Мотылёк: причуда peer — завис столбиком, усики веером, голова поворачивается за светом, брюшко балансирует."""
    L = 2.4
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -30, 0, 0), (0.9, -30, 14, 0), (1.5, -30, -14, 0), (2.0, -26, 0, 0), (L, 0, 0, 0))), "position": pos(osc(L, (0, 0.7, 0), cycles=5), "linear")},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 20, 0, 0), (0.85, 20, 26, 8), (1.15, 24, 26, 8), (1.5, 20, -26, -8), (1.8, 24, -26, -8), (L, 0, 0, 0)))},
         "abdomen": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 22, 0, 0), (0.9, 24, -12, 0), (1.5, 24, 12, 0), (L, 0, 0, 0)))}}
    both(osc(L, (10, 4, 30), base=(0, 0, 18), cycles=7), "wing", b, fn=lin)
    both(osc(L, (0, 0, 24), base=(0, 0, 12), cycles=7, phase=-0.1), "hindwing", b, fn=lin)
    both(seq((0, 0, 0, 0), (0.4, 22, 0, -26), (0.9, 30, 0, -34), (1.5, 24, 0, -28), (L, 0, 0, 0)), "antenna", b)
    a["peer"] = anim(L, b)
    layer(a, "dust", {f"antenna_{s}": {"rotation": rot(hold(0.25, 1.3, 1.6, 26, 0, -24 * m))} for s, m in (("r", 1), ("l", -1))})
    layer(a, "hurt", {f"antenna_{s}": {"rotation": rot(seq((0, 0, 0, 0), (0.1, 40, 0, 12 * m), (0.35, 0, 0, 0)))} for s, m in (("r", 1), ("l", -1))})
    return a


def plus_dung(a):
    """Скарабей: спит, лёжа брюхом на земле (прежде всплывал: знак высоты был обратный); гибнет — опрокидывается на
    спину, шар откатывается; причуда balance — встаёт передними лапами на шар и качается на нём."""
    LEGS = ("leg_f", "leg_m", "leg_b")
    tuck, tip = (0, 0, 40), (0, 0, -84)
    sl = {"body": {"position": pos({0: (0, 0, 0), 0.8: (0, 2.3, 0)}), "rotation": rot({0: (0, 0, 0), 0.8: (3, 0, 0)})}, "neck": {"rotation": rot({0: (0, 0, 0), 0.8: (12, 0, 0)})}}
    lo = {"body": {"position": pos(osc(3.0, (0, 0.13, 0), base=(0, 2.3, 0)), "linear"), "rotation": rot({0: (3, 0, 0), 3.0: (3, 0, 0)})}, "neck": {"rotation": rot({0: (12, 0, 0), 1.5: (14, 0, 0), 3.0: (12, 0, 0)})}}
    for name in LEGS:
        for part, v in ((name, tuck), (name + "_tip", tip)):
            both({0: (0, 0, 0), 0.8: v}, part, sl)
            both({0: v, 3.0: v}, part, lo)
    both({0: (0, 0, 0), 0.8: (30, 30, 0)}, "antenna", sl)
    both(seq((0, 30, 30, 0), (1.9, 30, 30, 0), (2.0, 20, 22, 0), (2.15, 32, 32, 0), (3.0, 30, 30, 0)), "antenna", lo)
    both(osc(3.0, (0, -1.5, 2.2), base=(0, -1.5, 2.2)), "elytron", lo, fn=lin)
    a["sleep_in"], a["sleep"] = anim(0.8, sl), anim(3.0, lo, True)
    # гибель: приподнялся, опрокинулся на спину, лапы дёргаются и поджимаются
    b = {"body": {"rotation": rot(seq((0, 0, 0, 0), (0.15, -16, 0, 12), (0.5, 0, 0, 150), (0.6, 0, 0, 192), (0.72, 0, 0, 172), (0.85, 0, 0, 180), (1.0, 0, 0, 180))),
                  "position": pos(seq((0, 0, 0, 0), (0.15, 0, -1.5, 0), (0.35, 0, -4.5, 0), (0.55, 0, 1.4, 0), (1.0, 0, 1.4, 0)))},
         "ball": {"rotation": lin({0: (0, 0, 0), 0.2: (0, 0, 0), 1.0: (-150, 0, 0)}), "position": pos(seq((0, 0, 0, 0), (0.2, 0, 0, 0), (1.0, 0, 0, -9)), "easeOutQuad")}}
    for i, name in enumerate(LEGS):
        both(seq((0, 0, 0, 0), (0.5, 0, 10, 24), (0.62 + 0.04 * i, 0, -12, -12), (0.78, 0, 8, 30), (1.0, 0, 0, 44)), name, b)
        both(seq((0, 0, 0, 0), (0.5, 0, 0, 20), (0.7 + 0.04 * i, 0, 0, -30), (1.0, 0, 0, -70)), name + "_tip", b)
    both(seq((0, 0, 0, 0), (0.45, 0, -8, 16), (0.8, 0, -3, 6), (1.0, 0, -4, 8)), "elytron", b)
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    # на шаре: влез передними лапами, шар ходит под ним туда-сюда, задние переступают
    L = 3.2
    sway = seq((0, 0, 0, 0), (0.5, 0, 0, 0), (0.95, 0, 0, -1.6), (1.45, 0, 0, 1.4), (1.95, 0, 0, -1.6), (2.4, 0, 0, 0.8), (2.75, 0, 0, 0), (L, 0, 0, 0))
    b = {"ball": {"position": pos(sway), "rotation": rot({t: (v[2] * 13, 0, 0) for t, v in sway.items()})},
         "body": {"position": pos({t: (0, -2.0 if 0.4 < t < 2.6 else 0, v[2] * 0.8 - (2.4 if 0.4 < t < 2.6 else 0)) for t, v in sway.items()}), "rotation": rot(seq((0, 0, 0, 0), (0.5, -19, 0, 0), (0.95, -17, 0, 4), (1.45, -21, 0, -4), (1.95, -17, 0, 4), (2.4, -19, 0, 0), (L, 0, 0, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 14, 0, 0), (0.95, 10, 16, 0), (1.45, 16, -16, 0), (1.95, 10, 12, 0), (2.4, 14, 0, 0), (L, 0, 0, 0)))}}
    both(seq((0, 0, 0, 0), (0.25, 0, -30, 34), (0.5, 0, -46, 20), (0.95, 0, -52, 14), (1.45, 0, -40, 24), (1.95, 0, -52, 14), (2.4, 0, -46, 20), (L, 0, 0, 0)), "leg_f", b)
    both(hold(0.5, 2.4, L, 0, 0, 26), "leg_f_tip", b)
    both(seq((0, 0, 0, 0), (0.5, 0, -12, -20), (0.95, 0, 6, -20), (1.45, 0, -16, -20), (1.95, 0, 6, -20), (2.4, 0, -12, -20), (L, 0, 0, 0)), "leg_m", b)
    both(seq((0, 0, 0, 0), (0.7, 0, 14, 0), (1.2, 0, -10, 0), (1.7, 0, 14, 0), (2.2, 0, -6, 0), (L, 0, 0, 0)), "leg_b", b)
    both(seq((0, 0, 0, 0), (1.35, 0, 0, 0), (1.5, 0, -8, 18), (1.62, 0, 0, 3), (1.75, 0, -7, 15), (1.95, 0, 0, 0), (L, 0, 0, 0)), "elytron", b)
    a["balance"] = anim(L, b)
    return a


def plus_wader(a):
    """Цапля: нижняя половина клюва (jaw) раскрывается в ударе, перебранке и испуге; в полёте маховые веером отстают от
    кисти; причуды — clack (щёлкает клювом, закинув голову) и ruffle (встряхивает перо от шеи к хвосту)."""
    jaw = lambda name, *fr: layer(a, name, {"jaw": {"rotation": rot({0: (0, 0, 0), **{t: (v, 0, 0) for t, v in fr}, a[name]["animation_length"]: (0, 0, 0)})}})
    jaw("fish", (0.9, 0), (1.04, 24), (1.12, 6), (1.3, 5), (1.6, 14), (1.7, 3), (1.8, 12), (1.9, 0))
    jaw("hurt", (0.08, 22), (0.2, 12))
    jaw("dance", (0.35, 20), (0.6, 2), (1.15, 20), (1.4, 2), (1.95, 16), (2.2, 0))
    jaw("preen", (0.6, 9), (0.75, 1), (0.9, 9), (1.05, 1), (1.2, 9), (1.35, 1), (1.5, 8), (1.65, 0))
    layer(a, "ambient", {"jaw": {"rotation": rot({0: (0, 0, 0), 3.0: (0, 0, 0)})}})
    for k in range(7):  # маховые: на взмахе вниз кончик гнётся вверх, на подъёме веер собирается
        for s, m in (("r", 1), ("l", -1)):
            layer(a, "fly", {f"prim_{k}_{s}": {"rotation": lin(osc(1.0, (0, m * (1.5 + 0.9 * k), m * (6 + 2.2 * k)), phase=-0.12 - 0.016 * k))}})
            layer(a, "fly_in", {f"prim_{k}_{s}": {"rotation": rot({0: (0, m * 9 * (k + 1), 0), 0.5: (0, 0, 0)})}})
    # щёлкает клювом: голова закинута на спину, дробь, рывок вперёд
    L = 2.2
    b = {"neck1": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -26, 0, 0), (1.35, -30, 0, 0), (1.65, 16, 0, 0), (L, 0, 0, 0)))}, "neck2": {"rotation": rot(seq((0, 0, 0, 0), (0.45, -40, 0, 0), (1.35, -46, 0, 0), (1.65, 22, 0, 0), (L, 0, 0, 0)))},
         "skull": {"rotation": rot(seq((0, 0, 0, 0), (0.45, -24, 0, 0), (1.35, -28, 0, 0), (1.65, 8, 0, 0), (L, 0, 0, 0)))}, "crest": {"rotation": rot(hold(0.4, 1.4, L, -30, 0, 0))},
         "jaw": {"rotation": lin({0: (0, 0, 0), 0.45: (0, 0, 0), **{round(0.5 + 0.075 * i, 3): (19 if i % 2 == 0 else 0, 0, 0) for i in range(12)}, 1.5: (0, 0, 0), L: (0, 0, 0)})},
         "plumes": {"rotation": rot(hold(0.5, 1.4, L, 10, 0, 0))}}
    both(hold(0.45, 1.4, L, 0, -6, 12), "folded", b)
    a["clack"] = anim(L, b)
    # встряхнулась: перо дыбом, дрожь бежит от шеи к хвосту
    L = 1.8
    shake = lambda t0, amp: {0: (0, 0, 0), t0: (0, 0, 0), **{round(t0 + 0.07 * (i + 1), 2): (0, 0, amp * (1 if i % 2 else -1) * (1 - i / 11)) for i in range(9)}, L: (0, 0, 0)}
    b = {"neck1": {"rotation": lin(shake(0.35, 9))}, "neck2": {"rotation": lin(shake(0.3, 12))}, "skull": {"rotation": lin(shake(0.25, 16))}, "body": {"rotation": lin(shake(0.5, 5)), "position": pos(hold(0.3, 1.2, L, 0, 0.8, 0))},
         "plumes": {"rotation": lin({t: (-22 if 0.3 < t < 1.4 else 0, 0, v[2] * 2.4) for t, v in shake(0.6, 6).items()})}, "crest": {"rotation": rot(hold(0.3, 1.2, L, -34, 0, 0))}}
    both(seq((0, 0, 0, 0), (0.4, 0, -4, 26), (0.55, 0, -4, 16), (0.7, 0, -4, 28), (0.85, 0, -4, 17), (1.0, 0, -4, 24), (1.2, 0, 0, 10), (L, 0, 0, 0)), "folded", b)
    a["ruffle"] = anim(L, b)
    return a


def plus_folio(a):
    """Том: пять листов вокруг, а не три; причуда yawn — зевает во весь разворот, брови ползут вверх, хлоп — и моргает."""
    layer(a, "ambient", {f"leaf_{i}": {"rotation": lin(osc(8.0, (24, 14, 18), cycles=2 + i % 2, phase=0.3 * i))} for i in (3, 4)})
    L, O = 2.6, (0, 0, 0)
    b = {"torso": {"rotation": rot(seq((0, 0, 0, 0), (0.7, -20, 0, 0), (1.5, -24, 0, 3), (1.72, 12, 0, 0), (2.0, -4, 0, 0), (L, 0, 0, 0))), "position": pos(seq((0, 0, 0, 0), (0.7, 0, -1.6, 1.0), (1.5, 0, -2.0, 1.2), (1.72, 0, 1.2, -1.0), (L, 0, 0, 0)))}}
    both(seq((0, 0, 0, 0), (0.7, 0, -26, 0), (1.5, 0, -34, 0), (1.72, 0, 44, 0), (1.86, 0, 22, 0), (2.0, 0, 34, 0), (L, 0, 0, 0)), "cover", b)
    both_pos(seq((0, 0, 0, 0), (0.7, 0, -0.7, 0), (1.5, 0, -0.9, 0), (1.72, 0, 0.3, 0), (L, 0, 0, 0)), "brow", b)
    a["yawn"] = anim(L, b)
    a["bite"]["bones"].update({f"brow_{s}": {"position": pos(seq((0, 0, 0, 0), (0.3, 0, -0.6, 0), (0.42, 0, 0.45, 0), (0.6, 0, 0.35, 0), (0.9, 0, 0, 0)))} for s in "rl"})
    return a


# ---------- конец п. 4.158


# ---------- п. 4.159: движения новых костей — шепчущий, Ткущий Вуаль, ревенант, Хранитель ----------

def _keys(track, times, fn):
    """Дорожка из функции времени: fn(t) → (x, y, z) в каждом ключе."""
    return track({t: fn(t) for t in times})


def plus_shade(a):
    """Шепчущий: подол тянется дымом, рукава и кончик капюшона отстают, пальцы живут сами. Новое: loom — вырастает и
    нависает; scry — венец осколков опускается к груди, ладони водят вокруг него, как над гадальным шаром."""
    F, C = (-20, 0, 0), (6, 0, 0)
    amb = {"hood_tip": {"rotation": lin(osc(3.0, (7, 0, 5), base=(4, 0, 0), phase=0.1))}, "skirt": {"rotation": lin(osc(3.0, (1.6, 0, 1.6), phase=0.2))},
           "sash_tail": {"rotation": lin(osc(3.0, (6, 0, 4), base=(3, 0, 0), phase=0.35))}, "tail": {"rotation": lin(osc(3.0, (6, 0, 9), base=(8, 0, 0), phase=0.4))},
           "tail_1": {"rotation": lin(osc(3.0, (9, 0, 14), base=(10, 0, 0), phase=0.6))}}
    both(osc(3.0, (7, 0, 5), base=(5, 0, 2), phase=0.3), "sleeve", amb, fn=lin)
    layer(a, "ambient", amb)
    b = {}
    both(osc(4.0, (5, 0, 0), base=F, phase=0.2), "fore", b, fn=lin)
    both(osc(4.0, (12, 0, 0), base=C, phase=0.45, cycles=2), "claws", b, fn=lin)
    layer(a, "idle", b)
    b = {"skirt": {"rotation": lin(osc(1.2, (2, 0, 2), base=(9, 0, 0)))}, "tail": {"rotation": lin(osc(1.2, (5, 0, 8), base=(30, 0, 0), phase=0.2))},
         "tail_1": {"rotation": lin(osc(1.2, (8, 0, 14), base=(26, 0, 0), phase=0.4))}, "hood_tip": {"rotation": lin(osc(1.2, (5, 0, 3), base=(16, 0, 0)))}}
    both(osc(1.2, (4, 0, 0), base=(-34, 0, 0)), "fore", b, fn=lin)
    both(osc(1.2, (6, 0, 3), base=(24, 0, 3), phase=0.3), "sleeve", b, fn=lin)
    both(osc(1.2, (8, 0, 0), base=(-8, 0, 0)), "claws", b, fn=lin)
    layer(a, "walk", b)
    # удар: руки расходятся над капюшоном (раньше скрещивались перед лицом), когти раскрыты, потом рвут вниз
    b = {"hood_tip": {"rotation": rot(seq((0, 4, 0, 0), (0.25, 26, 0, 0), (0.45, -24, 0, 0), (0.7, 4, 0, 0)))}, "tail": {"rotation": rot(seq((0, 8, 0, 0), (0.25, -10, 0, 0), (0.45, 34, 0, 0), (0.7, 8, 0, 0)))}}
    both({0: (-12, 0, 6), 0.25: (-138, 0, -24), 0.42: (-34, 0, 4), 0.7: (-12, 0, 6)}, "arm", b, fn=lambda f: rot(f, "easeInOutBack"))
    both({0: F, 0.25: (-52, 0, 0), 0.4: (-8, 0, 0), 0.7: F}, "fore", b)
    both({0: C, 0.22: (-34, 0, 0), 0.42: (46, 0, 0), 0.7: C}, "claws", b)
    both({0: (5, 0, 2), 0.25: (-30, 0, 6), 0.45: (38, 0, 4), 0.7: (5, 0, 2)}, "sleeve", b)
    layer(a, "attack", b)
    layer(a, "rake", {"fore_l": {"rotation": rot(seq((0, *F), (0.2, -66, 0, 0), (0.4, -6, 0, 0), (0.7, *F)))}, "claws_l": {"rotation": rot(seq((0, *C), (0.2, -36, 0, 0), (0.42, 44, 0, 0), (0.7, *C)))},
                      "sleeve_l": {"rotation": rot(seq((0, 5, 0, -2), (0.2, 20, 0, 20), (0.42, 10, 0, -40), (0.7, 5, 0, -2)))}, "tail": {"rotation": rot(seq((0, 8, 0, 0), (0.2, 8, 0, -22), (0.42, 14, 0, 26), (0.7, 8, 0, 0)))}})
    b = {"hood_tip": {"rotation": rot(seq((0, 4, 0, 0), (0.6, 22, 0, 0), (0.85, -26, 0, 0), (1.6, 4, 0, 0)))}, "tail": {"rotation": rot(seq((0, 8, 0, 0), (0.6, -14, 0, 0), (0.85, 36, 0, 0), (1.6, 8, 0, 0)))}}
    both(seq((0, -12, 0, 6), (0.35, -86, 16, -14), (0.65, -92, 16, -16), (0.78, -80, -6, 4), (1.2, -76, -4, 6), (1.6, -12, 0, 6)), "arm", b)
    both(seq((0, *F), (0.35, -58, 0, 0), (0.65, -64, 0, 0), (0.78, -4, 0, 0), (1.2, -8, 0, 0), (1.6, *F)), "fore", b)
    both(seq((0, *C), (0.35, 34, 0, 0), (0.5, 20, 0, 0), (0.65, 40, 0, 0), (0.78, -36, 0, 0), (1.2, -24, 0, 0), (1.6, *C)), "claws", b)
    layer(a, "curse", b)
    b = {"tail": {"rotation": rot(seq((0, -30, 0, 0), (0.3, 20, 0, 0), (0.7, 8, 0, 0)))}}
    both(seq((0, -80, 0, 0), (0.3, -10, 0, 0), (0.7, *F)), "fore", b)
    both(seq((0, 40, 0, 0), (0.3, -34, 0, 0), (0.7, *C)), "claws", b)
    layer(a, "appear", b)
    # шепчет: ладонь у края капюшона, пальцы перебирают
    layer(a, "whisper", {"arm_r": {"rotation": rot(seq((0, -12, 0, 6), (0.6, -72, -20, 14), (2.0, -70, -20, 14), (2.6, -12, 0, 6)))}, "fore_r": {"rotation": rot(seq((0, *F), (0.6, -98, 0, 0), (2.0, -96, 0, 0), (2.6, *F)))},
                         "hand_r": {"rotation": rot(seq((0, 15, 0, 0), (0.6, -20, 0, 0), (2.0, -20, 0, 0), (2.6, 15, 0, 0)))},
                         "claws_r": {"rotation": rot(seq((0, *C), (0.6, 18, 0, 0), *((0.6 + 0.2 * k, -10 if k % 2 else 22, 0, 0) for k in range(1, 7)), (2.0, 18, 0, 0), (2.6, *C)))},
                         "hood_tip": {"rotation": rot(seq((0, 4, 0, 0), (0.6, 12, 0, 12), (1.3, 12, 0, -12), (2.6, 4, 0, 0)))}})
    layer(a, "beckon", {"fore_l": {"rotation": rot(seq((0, *F), (0.5, -30, 0, 0), (1.9, -30, 0, 0), (2.4, *F)))}, "hand_l": {"rotation": rot(seq((0, 15, 0, 0), (0.5, -24, 0, 0), (1.9, -24, 0, 0), (2.4, 15, 0, 0)))},
                        "claws_l": {"rotation": rot(seq((0, *C), (0.5, -26, 0, 0), *((0.5 + 0.23 * k, 58 if k % 2 else -20, 0, 0) for k in range(1, 7)), (2.4, *C)))}})
    b = {"tail": {"rotation": rot({0: (8, 0, 0), 1.0: (-20, 0, 30)})}}
    both({0: F, 1.0: (-10, 0, 0)}, "fore", b)
    both({0: C, 0.3: (-40, 0, 0), 1.0: (30, 0, 0)}, "claws", b)
    both({0: (-12, 0, 6), 1.0: (-150, 0, -26)}, "arm", b)
    layer(a, "death", b)
    # вырастает: тянется вверх, руки в стороны, капюшон склоняется над целью
    b = {"root": {"scale": scl(seq((0, 1, 1, 1), (0.7, 1.05, 1.16, 1.05), (2.0, 1.05, 1.18, 1.05), (2.6, 1, 1, 1))), "position": pos(seq((0, 0, 0, 0), (0.7, 0, -1.6, 0), (2.0, 0, -1.8, -0.6), (2.6, 0, 0, 0)))},
         "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.7, -8, 0, 0), (1.3, 12, 0, 0), (2.0, 13, 0, 0), (2.6, 0, 0, 0)))}, "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.7, -10, 0, 0), (1.3, 22, 0, 8), (2.0, 24, 0, -8), (2.6, 0, 0, 0)))},
         "shards": {"rotation": lin(seq((0, 0, 0, 0), (0.7, 0, 160, 0), (2.0, 0, 560, 0), (2.6, 0, 720, 0))), "scale": scl(seq((0, 1, 1, 1), (0.8, 1.4, 1, 1.4), (2.0, 1.4, 1, 1.4), (2.6, 1, 1, 1)))},
         "tail": {"rotation": rot(seq((0, 8, 0, 0), (0.8, 0, 0, -18), (1.5, 0, 0, 18), (2.6, 8, 0, 0)))}}
    both(seq((0, -12, 0, 6), (0.7, -30, 0, 58), (1.3, -52, 0, 48), (2.0, -52, 0, 50), (2.6, -12, 0, 6)), "arm", b)
    both(seq((0, *F), (0.7, -44, 0, 0), (2.0, -50, 0, 0), (2.6, *F)), "fore", b)
    both(seq((0, *C), (0.7, -30, 0, 0), (1.3, 22, 0, 0), (1.6, -20, 0, 0), (2.0, 24, 0, 0), (2.6, *C)), "claws", b)
    a["loom"] = anim(2.6, b)
    # гадает: венец осколков опускается к груди и сжимается, ладони плывут вокруг
    b = {"shards": {"position": pos(seq((0, 0, 0, 0), (0.7, 0, 13.5, -8.5), (2.6, 0, 13.0, -8.5), (3.2, 0, 0, 0))), "scale": scl(seq((0, 1, 1, 1), (0.7, 0.45, 0.8, 0.45), (2.6, 0.45, 0.8, 0.45), (3.2, 1, 1, 1))),
                    "rotation": lin(seq((0, 0, 0, 0), (0.7, 0, 90, 0), (2.6, 0, 630, 0), (3.2, 0, 720, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 26, 0, 0), (1.6, 28, 8, 5), (2.6, 26, -8, -5), (3.2, 0, 0, 0)))}, "torso": {"rotation": rot(hold(0.7, 2.6, 3.2, 6, 0, 0))}}
    P1, P2 = (-46, 10, -6), (-60, 4, 8)
    b["arm_r"] = {"rotation": rot(seq((0, -12, 0, 6), (0.7, *P1), (1.2, *P2), (1.7, *P1), (2.2, *P2), (2.6, *P1), (3.2, -12, 0, 6)))}
    b["arm_l"] = {"rotation": rot(seq((0, -12, 0, -6), (0.7, P2[0], -P2[1], -P2[2]), (1.2, P1[0], -P1[1], -P1[2]), (1.7, P2[0], -P2[1], -P2[2]), (2.2, P1[0], -P1[1], -P1[2]), (2.6, P2[0], -P2[1], -P2[2]), (3.2, -12, 0, -6)))}
    both(seq((0, *F), (0.7, -52, 0, 0), (2.6, -52, 0, 0), (3.2, *F)), "fore", b)
    both(seq((0, *C), (0.7, 14, 0, 0), (1.2, -6, 0, 0), (1.7, 16, 0, 0), (2.2, -6, 0, 0), (2.6, 14, 0, 0), (3.2, *C)), "claws", b)
    a["scry"] = anim(3.2, b)
    return a


def plus_veil(a):
    """Ткущий Вуаль: плащ — цепочка из трёх костей, волна сходит от плеч к лохмотьям; стопа ставится плашмя, пальцы-крючья
    раскрываются перед ударом. Новое: weave — тянет нить между ладонями; preen — расправляет вуаль когтями."""
    amb = {"cape": {"rotation": lin(osc(3.0, (3, 0, 2), base=(3, 0, 0)))}, "cape_1": {"rotation": lin(osc(3.0, (4, 0, 2.5), base=(2, 0, 0), phase=0.18))}, "cape_2": {"rotation": lin(osc(3.0, (6, 0, 3), base=(2, 0, 0), phase=0.36))},
           "loin_f": {"rotation": lin(osc(3.0, (4, 0, 2), base=(-16, 0, 0), phase=0.2))}, "loin_b": {"rotation": lin(osc(3.0, (5, 0, 2), base=(-10, 0, 0), phase=0.4))}}
    both(osc(3.0, (4, 0, 3), base=(0, 0, 1), phase=0.3), "lock", amb, fn=lin)
    layer(a, "ambient", amb)
    b = {}
    both(osc(3.2, (5, 0, 3), base=(4, 0, 0), phase=0.3), "hand", b, fn=lin)
    both(osc(3.2, (13, 0, 0), base=(-4, 0, 0), phase=0.5, cycles=2), "claws", b, fn=lin)
    layer(a, "idle", b)
    for name, L, k, back in (("walk", 1.4, 1.0, 10), ("run", 0.6, 1.0, 34)):
        A = a[name]["bones"]
        b = {"cape": {"rotation": lin(osc(L, (3, 0, 3), base=(back, 0, 0)))}, "cape_1": {"rotation": lin(osc(L, (5, 0, 4), base=(back * 0.45, 0, 0), phase=0.2))}, "cape_2": {"rotation": lin(osc(L, (7, 0, 5), base=(back * 0.4, 0, 0), phase=0.4))},
             "loin_f": {"rotation": lin(osc(L, (10, 0, 0), base=(-8, 0, 0), cycles=2))}, "loin_b": {"rotation": lin(osc(L, (8, 0, 0), base=(back * 0.6 - 10, 0, 0), cycles=2, phase=0.3))}}
        both(osc(L, (6, 0, 2), base=(back * 0.8, 0, 0)), "lock", b, fn=lin)
        both(osc(L, (8, 0, 0), base=(-14, 0, 0)), "claws", b, fn=lin)
        layer(a, name, b)
    b = {"cape": {"rotation": rot(seq((0, 3, 0, 0), (0.15, -4, 0, 8), (0.35, 20, 0, -8), (0.7, 3, 0, 0)))}, "cape_1": {"rotation": rot(seq((0, 2, 0, 0), (0.2, -4, 0, 6), (0.42, 16, 0, -6), (0.7, 2, 0, 0)))},
         "claws_r": {"rotation": rot(seq((0, -4, 0, 0), (0.15, -44, 0, 0), (0.3, 36, 0, 0), (0.7, -4, 0, 0)))}, "hand_r": {"rotation": rot(seq((0, 4, 0, 0), (0.15, -30, 0, 0), (0.3, 24, 0, 0), (0.7, 4, 0, 0)))},
         "claws_l": {"rotation": rot(seq((0, -4, 0, 0), (0.25, -10, 0, 0), (0.4, -44, 0, 0), (0.52, 36, 0, 0), (0.7, -4, 0, 0)))}, "hand_l": {"rotation": rot(seq((0, 4, 0, 0), (0.4, -30, 0, 0), (0.52, 24, 0, 0), (0.7, 4, 0, 0)))},
         "leg_r": {"rotation": rot(seq((0, 0, 0, 0), (0.15, 14, 0, 0), (0.32, -26, 0, 0), (0.7, 0, 0, 0)))}, "shin_r": {"rotation": rot(seq((0, 0, 0, 0), (0.15, 10, 0, 0), (0.32, 22, 0, 0), (0.7, 0, 0, 0)))}, "foot_r": {"rotation": rot(seq((0, 0, 0, 0), (0.15, -20, 0, 0), (0.32, 6, 0, 0), (0.7, 0, 0, 0)))},
         "arm_r": {"rotation": rot({0: (-10, 0, 6), 0.15: (-142, 0, -26), 0.3: (-30, 0, -10), 0.7: (-10, 0, 6)}, "easeInOutBack")}, "arm_l": {"rotation": rot({0: (-10, 0, -6), 0.25: (-10, 0, -6), 0.4: (-142, 0, 26), 0.52: (-30, 0, 10), 0.7: (-10, 0, -6)}, "easeInOutBack")}}
    layer(a, "attack", b)
    b = {"cape": {"rotation": rot(seq((0, 60, 0, 0), (0.45, 74, 0, 0), (0.62, 20, 0, 0), (0.8, 3, 0, 0)))}, "cape_1": {"rotation": rot(seq((0, 24, 0, 0), (0.45, 30, 0, 0), (0.66, 30, 0, 0), (0.8, 2, 0, 0)))}, "cape_2": {"rotation": rot(seq((0, 20, 0, 0), (0.45, 26, 0, 0), (0.7, 34, 0, 0), (0.8, 2, 0, 0)))}}
    both({0: (-40, 0, 0), 0.45: (-46, 0, 0), 0.58: (40, 0, 0), 0.8: (-4, 0, 0)}, "claws", b)
    both({0: (-30, 0, 0), 0.5: (-20, 0, 0), 0.62: (-24, 0, 0), 0.8: (0, 0, 0)}, "foot", b)
    both({0: (-160, 0, -22), 0.3: (-146, 0, -34), 0.55: (-40, 0, 30), 0.8: (-10, 0, 6)}, "arm", b)
    layer(a, "pounce", b)
    b = {"cape": {"rotation": rot(seq((0, 3, 0, 0), (0.3, -6, 0, 0), (0.7, -6, 0, 0), (0.9, 3, 0, 0)))}, "cape_1": {"scale": scl(seq((0, 1, 1, 1), (0.3, 1.25, 1, 1), (0.7, 1.25, 1, 1), (0.9, 1, 1, 1)))}}
    both(seq((0, -4, 0, 0), (0.3, 30, 0, 0), (0.7, 30, 0, 0), (0.9, -4, 0, 0)), "claws", b)
    layer(a, "veil", b)
    # висит: ткань падает к земле — в осях модели вверх
    H = {"cape": (118, 0, 0), "cape_1": (24, 0, 0), "cape_2": (14, 0, 0), "loin_f": (-150, 0, 0), "loin_b": (146, 0, 0)}
    b = {k: {"rotation": rot({0: (0, 0, 0), 0.6: v})} for k, v in H.items()}
    both({0: (0, 0, 0), 0.6: (150, 0, 0)}, "lock", b)
    both({0: (0, 0, 0), 0.6: (-24, 0, 0)}, "claws", b)
    both({0: (0, 0, 0), 0.6: (34, 0, 0)}, "foot", b)
    layer(a, "hang_in", b)
    b = {k: {"rotation": lin(osc(3.0, (4, 0, 3), base=v, phase=0.15 * i))} for i, (k, v) in enumerate(H.items())}
    both(osc(3.0, (4, 0, 2), base=(150, 0, 0)), "lock", b, fn=lin)
    both(osc(3.0, (14, 0, 0), base=(-20, 0, 0), cycles=2), "claws", b, fn=lin)
    both({0: (34, 0, 0), 3.0: (34, 0, 0)}, "foot", b)
    layer(a, "hang", b)
    # гибель: подламываются колени, потом ничком, руки вытянуты вперёд по земле, плащ опускается на спину
    q = lambda *v: rot(dict(zip((0, 0.4, 0.85, 1.0), v)), "easeInQuad")
    b = {"root": {"position": pos({0: (0, 0, 0), 0.4: (0, 1.2, 0), 0.85: (0, 11.9, 0), 1.0: (0, 11.6, 0)}, "easeInQuad")}, "torso": {"rotation": q((0, 0, 0), (12, 0, 4), (74, 0, 4), (71, 0, 3))}, "neck": {"rotation": q((0, 0, 0), (24, 0, -6), (-34, 16, 0), (-26, 20, 0))},
         "cape": {"rotation": q((3, 0, 0), (18, 0, 0), (2, 0, 0), (-13, 0, 0))}, "cape_1": {"rotation": q((2, 0, 0), (14, 0, 0), (4, 0, 0), (-7, 0, 0))}, "cape_2": {"rotation": q((2, 0, 0), (14, 0, 0), (8, 0, 0), (0, 0, 0))}, "loin_b": {"rotation": q((0, 0, 0), (10, 0, 0), (0, 0, 0), (0, 0, 0))}, "loin_f": {"rotation": q((0, 0, 0), (-20, 0, 0), (0, 0, 0), (2, 0, 0))}}
    both(dict(zip((0, 0.4, 0.85, 1.0), ((0, 0, 0), (-34, 0, 22), (-160, 0, -26), (-165, 0, -30)))), "arm", b); both(dict(zip((0, 0.4, 0.85, 1.0), ((0, 0, 0), (-30, 0, 0), (-10, 0, 0), (-14, 0, 0)))), "forearm", b)
    both(dict(zip((0, 0.4, 0.85, 1.0), ((0, 0, 0), (-56, 0, 6), (66, 0, 8), (80, 0, 9)))), "leg", b); both(dict(zip((0, 0.4, 0.85, 1.0), ((0, 0, 0), (108, 0, 0), (24, 0, 0), (8, 0, 0)))), "shin", b)
    both(dict(zip((0, 0.4, 0.85, 1.0), ((0, 0, 0), (30, 0, 0), (50, 0, 0), (56, 0, 0)))), "foot", b); both({0: (-4, 0, 0), 0.4: (-40, 0, 0), 1.0: (6, 0, 0)}, "claws", b); both({0: (0, 0, 0), 0.4: (20, 0, 0), 1.0: (4, 0, 0)}, "hand", b)
    both({0: (0, 0, 0), 0.4: (10, 0, 0), 0.85: (-16, 0, 0), 1.0: (-26, 0, 0)}, "veil", b)
    layer(a, "death", b)
    layer(a, "whet", {f"claws_{s}": {"rotation": rot(seq((0, -4, 0, 0), (0.4, 16, 0, 0), *((0.4 + 0.16 * k, (30 if (k + i) % 2 else 4), 0, 0) for k in range(1, 8)), (1.7, 16, 0, 0), (2.1, -4, 0, 0)))} for i, s in enumerate("rl")})
    # ткёт: ладони друг против друга, расходятся и сходятся, пальцы перебирают нить; голова следит
    b = {"neck": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 20, 0, 0), (1.1, 22, 12, 4), (1.8, 22, -12, -4), (2.5, 20, 0, 0), (3.0, 0, 0, 0)))}, "torso": {"rotation": rot(hold(0.5, 2.5, 3.0, 5, 0, 0))}}
    for s, g in (("r", 1), ("l", -1)):
        b[f"arm_{s}"] = {"rotation": rot(seq((0, -10, 0, 6 * g), (0.5, -38, -14 * g, 0), (0.95, -44, 10 * g, 22 * g), (1.4, -38, -14 * g, 0), (1.85, -44, 10 * g, 22 * g), (2.3, -38, -14 * g, 0), (3.0, -10, 0, 6 * g)))}
        b[f"forearm_{s}"] = {"rotation": rot(seq((0, -14, 0, 0), (0.5, -62, 0, 0), (0.95, -70, 0, 0), (1.4, -62, 0, 0), (1.85, -70, 0, 0), (2.3, -62, 0, 0), (3.0, -14, 0, 0)))}
        b[f"claws_{s}"] = {"rotation": rot(seq((0, -4, 0, 0), *((0.5 + 0.22 * k, (24 if (k + (g > 0)) % 2 else -14), 0, 0) for k in range(0, 9)), (3.0, -4, 0, 0)))}
    a["weave"] = anim(3.0, b)
    # расправляет вуаль: левая рука отведена, правая проводит крючьями по ткани; потом встряхивает
    b = {"arm_l": {"rotation": rot(seq((0, -10, 0, -6), (0.5, -20, 0, -62), (1.7, -20, 0, -66), (1.9, -20, 0, -40), (2.05, -20, 0, -74), (2.2, -20, 0, -48), (2.6, -10, 0, -6)))}, "forearm_l": {"rotation": rot(seq((0, -14, 0, 0), (0.5, -20, 0, 0), (2.1, -14, 0, 0), (2.6, -14, 0, 0)))},
         "arm_r": {"rotation": rot(seq((0, -10, 0, 6), (0.5, -66, -44, 0), (1.0, -52, -52, 0), (1.1, -66, -44, 0), (1.6, -50, -54, 0), (2.0, -10, 0, 6), (2.6, -10, 0, 6)))}, "forearm_r": {"rotation": rot(seq((0, -14, 0, 0), (0.5, -52, 0, 0), (1.0, -26, 0, 0), (1.1, -52, 0, 0), (1.6, -24, 0, 0), (2.0, -14, 0, 0), (2.6, -14, 0, 0)))},
         "claws_r": {"rotation": rot(seq((0, -4, 0, 0), (0.5, 24, 0, 0), (1.6, 28, 0, 0), (2.0, -4, 0, 0), (2.6, -4, 0, 0)))}, "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 12, -34, -8), (1.7, 14, -36, -8), (2.2, 0, 0, 0), (2.6, 0, 0, 0)))},
         "veil_l": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 0, 0, 40), (1.7, 0, 0, 44), (1.92, 0, 0, 14), (2.08, 0, 0, 56), (2.24, 0, 0, 22), (2.6, 0, 0, 0)))}}
    a["preen"] = anim(2.6, b)
    return a


def plus_knight(a):
    """Ревенант: плащ, полы сюрко и хвост гребня — цепочками, отстают от тела; стопа в опоре стоит плашмя. Новое: kneel —
    вонзает меч и преклоняет колено; inspect — поднимает клинок и ведёт взглядом вдоль лезвия."""
    AR, FR, AL, FL = (-22, 0, 6), (-28, 0, 0), (-6, 0, -5), (-12, 0, 0)
    L = 3.6
    amb = {"plume": {"scale": scl(osc(L, (0.06, 0.18, 0.06), base=(1, 1, 1), cycles=6), "linear")}, "cape": {"rotation": lin(osc(L, (2.5, 0, 1.5), base=(4, 0, 0)))},
           "cape_1": {"rotation": lin(osc(L, (3.5, 0, 2), base=(1, 0, 0), phase=0.18))}, "cape_2": {"rotation": lin(osc(L, (5.5, 0, 3), base=(0, 0, 0), phase=0.36))},
           "tabard_f": {"rotation": lin(osc(L, (2.5, 0, 1.2), base=(-3, 0, 0), phase=0.1))}, "tabard_b": {"rotation": lin(osc(L, (2.5, 0, 1.2), base=(3, 0, 0), phase=0.3))},
           "crest_tail": {"rotation": lin(osc(L, (5, 0, 4), base=(2, 0, 0), phase=0.4))}, "crest": {"rotation": lin(osc(L, (1.5, 0, 1), phase=0.2))}}
    a["ambient"] = anim(L, amb, True)
    # шаг: стопа гасит наклон ноги в опоре, полы подбрасывает коленом
    foot = seq((0, -14, 0, 0), (0.2, 10, 0, 0), (0.5, -6, 0, 0), (0.7, 14, 0, 0), (0.85, 12, 0, 0), (1.05, 0, 0, 0), (1.25, -12, 0, 0), (1.4, -14, 0, 0))
    b = {"foot_r": {"rotation": rot(foot)}, "foot_l": {"rotation": rot(dict(sorted({round((t + 0.7) % 1.4, 3): v for t, v in foot.items() if t < 1.4}.items()) + [(1.4, (14, 0, 0))]))},
         "tabard_f": {"rotation": lin(osc(1.4, (9, 0, 3), base=(-12, 0, 0), cycles=2))}, "tabard_b": {"rotation": lin(osc(1.4, (7, 0, 3), base=(12, 0, 0), cycles=2, phase=0.25))},
         "cape": {"rotation": lin(osc(1.4, (3, 0, 3), base=(11, 0, 0), phase=0.1))}, "cape_1": {"rotation": lin(osc(1.4, (4, 0, 4), base=(5, 0, 0), phase=0.28))}, "cape_2": {"rotation": lin(osc(1.4, (6, 0, 5), base=(4, 0, 0), phase=0.46))},
         "crest_tail": {"rotation": lin(osc(1.4, (7, 0, 5), base=(8, 0, 0), cycles=2, phase=0.3))}}
    layer(a, "walk", b)
    lag = lambda f, k, dt, L: rot({(0 if t == 0 else min(L, t + dt) if t < L else L): tuple(k * v for v in q) for t, q in f.items()})
    for name, L, f in (("cleave", 1.6, seq((0, 4, 0, 0), (0.45, -6, 0, 0), (0.72, 34, 0, 0), (0.95, 16, 0, 0), (1.6, 4, 0, 0))), ("sweep", 1.1, seq((0, 4, 0, 0), (0.28, 6, 0, 18), (0.48, 18, 0, -26), (0.75, 10, 0, -8), (1.1, 4, 0, 0))),
                       ("roar", 1.4, seq((0, 4, 0, 0), (0.4, 26, 0, 0), (1.0, 22, 0, 0), (1.4, 4, 0, 0))), ("reform", 1.8, seq((0, -40, 0, 0), (0.6, -8, 0, 0), (0.9, 34, 0, 0), (1.3, 22, 0, 0), (1.8, 4, 0, 0)))):
        layer(a, name, {"cape": {"rotation": rot(f)}, "cape_1": {"rotation": lag(f, 0.6, 0.06, L)}, "cape_2": {"rotation": lag(f, 0.6, 0.12, L)}, "crest_tail": {"rotation": lag(f, 0.8, 0.08, L)}, "tabard_f": {"rotation": lag(f, -0.5, 0.05, L)}, "tabard_b": {"rotation": lag(f, 0.5, 0.05, L)}})
    layer(a, "cleave", {"foot_l": {"rotation": rot(seq((0, 0, 0, 0), (0.75, -4, 0, 0), (1.15, -4, 0, 0), (1.6, 0, 0, 0)))}, "foot_r": {"rotation": rot(seq((0, 0, 0, 0), (0.75, -16, 0, 0), (1.15, -16, 0, 0), (1.6, 0, 0, 0)))}})
    # груда доспеха: руки опираются о землю, а не уходят в неё; плащ накрывает
    G = {"cape": (-46, 0, 0), "cape_1": (-14, 0, 0), "cape_2": (-10, 0, 0), "tabard_f": (-34, 0, 0), "tabard_b": (-40, 0, 0), "crest_tail": (30, 0, 14)}
    b = {k: {"rotation": rot({0: (0, 0, 0), 1.0: v}, "easeInQuad")} for k, v in G.items()}
    both({0: (0, 0, 0), 1.0: (-112, 0, 20)}, "arm", b); both({0: (0, 0, 0), 1.0: (-58, 0, 0)}, "forearm", b); both({0: (0, 0, 0), 1.0: (-30, 0, 0)}, "foot", b)
    layer(a, "ash_in", b)
    b = {k: {"rotation": rot({0: v, 2.0: v})} for k, v in G.items()}
    both({0: (-112, 0, 20), 2.0: (-112, 0, 20)}, "arm", b); both({0: (-58, 0, 0), 2.0: (-58, 0, 0)}, "forearm", b); both({0: (-30, 0, 0), 2.0: (-30, 0, 0)}, "foot", b)
    layer(a, "ash", b)
    b = {}
    both({0: (-112, 0, 20), 0.6: (-60, 0, 20), 0.9: (-60, 0, 70), 1.3: (-60, 0, 66), 1.8: (-20, 0, 6)}, "arm", b); both({0: (-58, 0, 0), 0.9: (-10, 0, 0), 1.8: (-25, 0, 0)}, "forearm", b); both({0: (-30, 0, 0), 0.7: (0, 0, 0), 1.8: (0, 0, 0)}, "foot", b)
    layer(a, "reform", b)
    # гибель: навзничь, руки раскидывает, плащ ложится под спину
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.3: (6, 0, 0), 0.85: (-90, 0, 0), 0.92: (-86, 0, 0), 1.0: (-88, 0, 0)}, "easeInQuad"), "position": pos({0: (0, 0, 0), 0.3: (0, 0, 0), 0.85: (0, -5.0, 0), 1.0: (0, -4.8, 0)}, "easeInQuad")},
         "cape": {"rotation": rot({0: (4, 0, 0), 0.5: (24, 0, 0), 1.0: (-5, 0, 0)})}, "cape_1": {"rotation": rot({0: (2, 0, 0), 0.6: (16, 0, 0), 1.0: (-3, 0, 0)})}, "cape_2": {"rotation": rot({0: (0, 0, 0), 1.0: (-3, 0, 0)})},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.8: (24, 0, 0), 1.0: (4, 0, 16)})}, "sword": {"rotation": rot({0: (0, 0, 0), 1.0: (68, 0, 0)})}, "crest_tail": {"rotation": rot({0: (2, 0, 0), 1.0: (-34, 0, 10)})}}
    both({0: AR, 0.45: (-70, 0, 24), 1.0: (4, 0, 48)}, "arm", b); both({0: FR, 1.0: (-8, 0, 0)}, "forearm", b); both({0: (0, 0, 0), 1.0: (4, 0, 9)}, "leg", b); both({0: (0, 0, 0), 1.0: (16, 0, 0)}, "foot", b)
    layer(a, "death", b)
    # преклоняет колено: клинок остриём в землю, голова склонена, глаза притухают
    T = (0, 0.7, 2.5, 3.2)
    k4 = lambda v, r=(0, 0, 0): rot(dict(zip(T, (r, v, v, r))))
    b = {"root": {"position": pos(dict(zip(T, ((0, 0, 0), (0, 7.6, 0), (0, 7.6, 0), (0, 0, 0)))))}, "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 10, 0, 0), (1.6, 12, 0, 0), (2.5, 10, 0, 0), (3.2, 0, 0, 0)))}, "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.8, 24, 0, 0), (1.6, 30, 0, 0), (2.4, 24, 0, 0), (3.2, 0, 0, 0)))},
         "leg_l": {"rotation": k4((-84, 0, -6))}, "shin_l": {"rotation": k4((86, 0, 0))}, "foot_l": {"rotation": k4((-2, 0, 0))}, "leg_r": {"rotation": k4((22, 0, 4))}, "shin_r": {"rotation": k4((70, 0, 0))}, "foot_r": {"rotation": k4((-36, 0, 0))},
         "arm_r": {"rotation": k4((-52, -16, 0), AR)}, "forearm_r": {"rotation": k4((-50, 0, 0), FR)}, "sword": {"rotation": k4((182, 0, 0))}, "arm_l": {"rotation": k4((-40, 0, -8), AL)}, "forearm_l": {"rotation": k4((-60, 0, 0), FL)},
         "plume": {"scale": scl(seq((0, 1, 1, 1), (0.8, 0.8, 0.45, 0.8), (2.4, 0.8, 0.45, 0.8), (2.8, 1.3, 1.5, 1.3), (3.2, 1, 1, 1)))}, "tabard_f": {"rotation": k4((-30, 0, 0))}, "cape": {"rotation": k4((-6, 0, 0))}, "cape_1": {"rotation": k4((14, 0, 0))}, "cape_2": {"rotation": k4((26, 0, 0))}, "crest_tail": {"rotation": k4((-16, 0, 0))}}
    a["kneel"] = anim(3.2, b)
    # осматривает клинок: поднимает его поперёк груди, взгляд идёт от гарды к острию, встряхивает
    b = {"arm_r": {"rotation": rot(seq((0, *AR), (0.5, -62, -26, 0), (1.7, -62, -20, 0), (1.95, -30, 0, 14), (2.1, -14, 0, 20), (2.6, *AR)))}, "forearm_r": {"rotation": rot(seq((0, *FR), (0.5, -44, 0, 0), (1.7, -44, 0, 0), (2.0, -16, 0, 0), (2.6, *FR)))},
         "hand_r": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 0, 0, -58), (1.1, 0, 0, -70), (1.7, 0, 0, -50), (2.0, 0, 0, 0), (2.6, 0, 0, 0)))}, "sword": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 60, 0, 0), (1.7, 60, 0, 0), (2.1, 84, 0, 0), (2.6, 0, 0, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 14, 16, 0), (1.0, 14, 6, -6), (1.6, 8, -26, -10), (2.0, 0, 0, 0), (2.6, 0, 0, 0)))}, "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.5, 3, 8, 0), (1.6, 3, -6, 0), (2.6, 0, 0, 0)))}}
    a["inspect"] = anim(2.6, b)
    return a


def flat_foot(a, name, k=0.85):
    """Стопа гасит наклон бедра и голени: в опоре подошва лежит на земле (линейные дорожки leg_/shin_)."""
    b = a[name]["bones"]

    def at(ch, t):
        ks = sorted((float(q), v["vector"][0]) for q, v in ch.items())
        for (ta, u), (tb, v) in zip(ks, ks[1:]):
            if t <= tb:
                return u + (v - u) * max(0.0, (t - ta) / (tb - ta))
        return ks[-1][1]
    for s in "rl":
        leg, shin = (b.get(f"{n}_{s}", {}).get("rotation", {"0": {"vector": (0, 0, 0)}}) for n in ("leg", "shin"))
        ts = sorted({float(q) for c in (leg, shin) for q in c})
        b.setdefault(f"foot_{s}", {})["rotation"] = lin({t: (round(-k * (at(leg, t) + at(shin, t)), 2), 0, 0) for t in ts})


def plus_grove(a):
    """Хранитель: ветви, лозы и борода — отдельные кости и отстают от тела, стопа ложится на землю, пальцы сгибаются.
    Новое: stroke — оглаживает бороду; nest — поднимает ладонь к гнезду в кроне и слушает птенцов."""
    R, F = (0, 0, 6), (-10, 0, 0)
    L = 5.0
    amb = {"canopy": {"rotation": lin(osc(L, (1.5, 0, 2.2)))}, "beard": {"rotation": lin(osc(L, (2.5, 0, 1.5), base=(-2, 0, 0), phase=0.15))}, "beard_1": {"rotation": lin(osc(L, (4, 0, 3), phase=0.33))}}
    for i in range(5):
        amb[f"bough_{i}"] = {"rotation": lin(osc(L, (2.6, 0, 3.0), phase=0.2 * i, cycles=1 + i % 2))}
    for i in range(4):
        amb[f"vine_{i}"] = {"rotation": lin(osc(L, (5, 0, 7), phase=0.23 * i, cycles=2 - i % 2))}
    both(osc(L, (2, 0, 4), base=(0, 0, 3), phase=0.3), "moss", amb, fn=lin)
    a["ambient"] = anim(L, amb, True)
    # дышит: пальцы перебирают, кисти покачиваются
    b = {}
    both(osc(L, (4, 0, 2), base=(-4, 0, 0), phase=0.4), "hand", b, fn=lin)
    both(osc(L, (7, 0, 0), base=(-8, 0, 0), phase=0.6, cycles=2), "fingers", b, fn=lin)
    layer(a, "idle", b)

    def sway(name, L, f, k=1.0):
        """Крона, борода, лозы и мох отстают от движения корпуса f."""
        lag = lambda q, dt: rot({(0 if t == 0 else min(L, t + dt) if t < L else L): tuple(round(q * k * v, 2) for v in w) for t, w in f.items()})
        layer(a, name, {"canopy": {"rotation": lag(-0.3, 0.05)}, "beard": {"rotation": lag(-0.7, 0.06)}, "beard_1": {"rotation": lag(-0.7, 0.13)},
                        **{f"bough_{i}": {"rotation": lag(-0.45, 0.08 + 0.02 * i)} for i in range(5)}, **{f"vine_{i}": {"rotation": lag(-1.1, 0.12 + 0.02 * i)} for i in range(4)},
                        "moss_r": {"rotation": lag(-0.9, 0.1)}, "moss_l": {"rotation": lag(-0.9, 0.1)}})

    for name, L, amp in (("walk", 2.0, 1.0), ("run", 1.0, 1.7)):
        flat_foot(a, name)
        b = {"canopy": {"rotation": lin(osc(L, (1.5 * amp, 0, 2.5 * amp), base=(-1.5 * amp, 0, 0), phase=-0.1))}, "beard": {"rotation": lin(osc(L, (4 * amp, 0, 3 * amp), base=(5 * amp, 0, 0), cycles=2, phase=0.1))},
             "beard_1": {"rotation": lin(osc(L, (5 * amp, 0, 4 * amp), base=(4 * amp, 0, 0), cycles=2, phase=0.25))}}
        for i in range(5):
            b[f"bough_{i}"] = {"rotation": lin(osc(L, (3 * amp, 0, 2 * amp), phase=0.15 * i, cycles=2))}
        for i in range(4):
            b[f"vine_{i}"] = {"rotation": lin(osc(L, (6 * amp, 0, 6 * amp), base=(6 * amp, 0, 0), phase=0.2 * i))}
        both(osc(L, (8 * amp, 0, 0), base=(6 * amp, 0, 0), phase=0.1), "hand", b, fn=lin)
        both(osc(L, (8, 0, 0), base=(-10, 0, 0), phase=0.3), "fingers", b, fn=lin)
        layer(a, name, b)

    # удар сверху: руки идут вверх врозь, над кроной кулаки сжаты, колени подседают в замах и в удар
    b = {"root": {"position": pos(seq((0, 0, 0, 0), (0.5, 0, 0.6, 0), (0.75, 0, 3.0, 0), (1.1, 0, 2.6, 0), (1.4, 0, 0, 0)), "easeInOutQuad")}}
    both(seq((0, *R), (0.5, -158, 0, -22), (0.75, -44, 0, 2), (1.1, -38, 0, 3), (1.4, *R)), "arm", b, fn=lambda f: rot(f, "easeInOutBack"))
    both(seq((0, *F), (0.5, -36, 0, 0), (0.75, -4, 0, 0), (1.1, -6, 0, 0), (1.4, *F)), "forearm", b)
    both(seq((0, 0, 0, 0), (0.45, -34, 0, 0), (0.75, 16, 0, 0), (1.4, 0, 0, 0)), "hand", b)
    both(seq((0, 0, 0, 0), (0.4, -62, 0, 0), (0.85, -50, 0, 0), (1.4, 0, 0, 0)), "fingers", b)
    both(seq((0, 0, 0, 0), (0.5, -12, 0, 3), (0.75, -34, 0, 5), (1.1, -32, 0, 5), (1.4, 0, 0, 0)), "leg", b)
    both(seq((0, 0, 0, 0), (0.5, 24, 0, 0), (0.75, 64, 0, 0), (1.1, 60, 0, 0), (1.4, 0, 0, 0)), "shin", b)
    both(seq((0, 0, 0, 0), (0.5, -12, 0, 0), (0.75, -30, 0, 0), (1.1, -28, 0, 0), (1.4, 0, 0, 0)), "foot", b)
    layer(a, "slam", b)
    sway("slam", 1.4, seq((0, 0, 0, 0), (0.5, -12, 0, 0), (0.75, 26, 0, 0), (0.9, 6, 0, 0), (1.1, 14, 0, 0), (1.4, 0, 0, 0)))
    # корни: опускается на колени, вонзает пальцы в землю, рвёт вверх
    K = lambda *v: rot(dict(zip((0, 0.4, 0.85, 1.2), ((0, 0, 0), v, v, (0, 0, 0)))), "easeInOutQuad")
    b = {"root": {"position": pos({0: (0, 0, 0), 0.4: (0, 5.2, 0), 0.6: (0, 5.8, 0), 0.85: (0, 5.8, 0), 1.2: (0, 0, 0)}, "easeInOutQuad")}, "torso": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 36, 0, 0), (0.6, 42, 0, 0), (0.85, 42, 0, 0), (1.2, 0, 0, 0)))},
         "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.4, -22, 0, 0), (0.85, -26, 0, 0), (1.2, 0, 0, 0)))}}
    both({0: (0, 0, 0), 0.4: (-54, 0, 8), 0.85: (-56, 0, 8), 1.2: (0, 0, 0)}, "leg", b); both({0: (0, 0, 0), 0.4: (94, 0, 0), 0.85: (98, 0, 0), 1.2: (0, 0, 0)}, "shin", b); both({0: (0, 0, 0), 0.4: (-40, 0, 0), 0.85: (-42, 0, 0), 1.2: (0, 0, 0)}, "foot", b)
    both(seq((0, *R), (0.4, -78, 0, 10), (0.6, -62, 0, 6), (0.85, -60, 0, 6), (1.2, *R)), "arm", b); both(seq((0, *F), (0.4, -34, 0, 0), (0.6, 0, 0, 0), (0.85, 0, 0, 0), (1.2, *F)), "forearm", b)
    both(seq((0, 0, 0, 0), (0.4, 40, 0, 0), (0.6, 14, 0, 0), (0.85, 14, 0, 0), (1.2, 0, 0, 0)), "hand", b); both(seq((0, 0, 0, 0), (0.4, 26, 0, 0), (0.6, -10, 0, 0), (0.85, -30, 0, 0), (1.2, 0, 0, 0)), "fingers", b)
    layer(a, "snare", b)
    sway("snare", 1.2, seq((0, 0, 0, 0), (0.4, 24, 0, 0), (0.6, 30, 0, 0), (0.85, 26, 0, 0), (1.2, 0, 0, 0)), 0.7)
    # врастает: ноги врозь, руки в стороны ладонями вверх, ветви поднимаются, лозы тянутся
    b = {f"bough_{i}": {"rotation": rot(seq((0, 0, 0, 0), (0.9, 0, 0, z), (1.6, 3, 0, z * 1.25), (2.3, 0, 0, z), (3.0, 0, 0, 0)))} for i, z in enumerate((12, -12, 5, -5, 3))}
    both(seq((0, 0, 0, 0), (0.8, 0, 0, 9), (2.4, 0, 0, 9), (3.0, 0, 0, 0)), "leg", b); both(seq((0, 0, 0, 0), (0.8, 0, 0, -9), (2.4, 0, 0, -9), (3.0, 0, 0, 0)), "foot", b)
    both(seq((0, *R), (0.8, -26, 0, 38), (2.4, -28, 0, 40), (3.0, *R)), "arm", b); both(seq((0, *F), (0.8, -46, 0, 0), (2.4, -48, 0, 0), (3.0, *F)), "forearm", b)
    both(seq((0, 0, 0, 0), (0.9, -30, 0, 0), (2.4, -32, 0, 0), (3.0, 0, 0, 0)), "hand", b); both(seq((0, 0, 0, 0), (0.9, 22, 0, 0), (1.6, 10, 0, 0), (2.4, 22, 0, 0), (3.0, 0, 0, 0)), "fingers", b)
    layer(a, "root", b)
    a["root"]["bones"]["root"]["position"] = pos(seq((0, 0, 0, 0), (0.6, 0, 0.5, 0), (2.4, 0, 0.5, 0), (3.0, 0, 0, 0)))
    # сажает: приседает к земле, пальцами бережно разглаживает
    b = {"root": {"position": pos(hold(0.6, 2.0, 2.6, 0, 4.6, 0))}, "torso": {"rotation": rot(hold(0.6, 2.0, 2.6, 34, 8, 0))}, "neck": {"rotation": rot(hold(0.6, 2.0, 2.6, 4, 6, 6))},
         "arm_r": {"rotation": rot(seq((0, *R), (0.6, -64, 0, 6), (0.95, -56, 14, 2), (1.3, -68, -8, 6), (1.65, -56, 14, 2), (2.0, -62, 0, 6), (2.6, *R)))}, "forearm_r": {"rotation": rot(seq((0, *F), (0.6, -14, 0, 0), (2.0, -14, 0, 0), (2.6, *F)))},
         "arm_l": {"rotation": rot(seq((0, 0, 0, -6), (0.6, -44, 0, -10), (2.0, -44, 0, -10), (2.6, 0, 0, -6)))}, "forearm_l": {"rotation": rot(seq((0, *F), (0.6, -52, 0, 0), (2.0, -52, 0, 0), (2.6, *F)))},
         "hand_r": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 22, 0, 0), (0.95, 6, 0, 0), (1.3, 24, 0, 0), (1.65, 6, 0, 0), (2.0, 20, 0, 0), (2.6, 0, 0, 0)))}}
    both(hold(0.6, 2.0, 2.6, -48, 0, 7), "leg", b); both(hold(0.6, 2.0, 2.6, 84, 0, 0), "shin", b); both(hold(0.6, 2.0, 2.6, -36, 0, 0), "foot", b)
    both(seq((0, 0, 0, 0), (0.6, 14, 0, 0), (0.95, -12, 0, 0), (1.3, 12, 0, 0), (1.65, -12, 0, 0), (2.6, 0, 0, 0)), "fingers", b)
    layer(a, "tend", b)
    sway("tend", 2.6, seq((0, 0, 0, 0), (0.6, 26, 0, 0), (2.0, 24, 0, 0), (2.6, 0, 0, 0)), 0.6)
    layer(a, "swipe", {"hand_r": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 0, 0, 24), (0.6, 0, 0, -20), (1.2, 0, 0, 0)))}, "fingers_r": {"rotation": rot(seq((0, 0, 0, 0), (0.4, 24, 0, 0), (0.62, -34, 0, 0), (1.2, 0, 0, 0)))}})
    sway("swipe", 1.2, seq((0, 0, 0, 0), (0.4, 0, 0, -16), (0.6, 8, 0, 24), (0.85, 0, 0, -8), (1.2, 0, 0, 0)))
    sway("hurt", 0.4, seq((0, 0, 0, 0), (0.12, -16, 0, 6), (0.25, 10, 0, -4), (0.4, 0, 0, 0)))
    layer(a, "listen", {"arm_r": {"rotation": rot(seq((0, *R), (0.7, -58, 0, 46), (2.3, -60, 0, 46), (3.0, *R)))}, "forearm_r": {"rotation": rot(seq((0, *F), (0.7, -118, 0, 0), (2.3, -120, 0, 0), (3.0, *F)))},
        "hand_r": {"rotation": rot(hold(0.7, 2.3, 3.0, 24, 0, 0))}, "fingers_r": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 20, 0, 0), (1.3, 6, 0, 0), (1.8, 22, 0, 0), (2.3, 10, 0, 0), (3.0, 0, 0, 0)))}})
    b = {f"bough_{i}": {"rotation": rot(seq((0, 0, 0, 0), (0.9, 0, 0, z), (1.2, 4, 0, z), (1.5, -4, 0, z), (1.8, 4, 0, z), (2.2, 0, 0, z), (3.0, 0, 0, 0)))} for i, z in enumerate((9, -9, 4, -4, 0))}
    both(hold(0.9, 2.2, 3.0, -18, 0, 0), "hand", b); both(seq((0, 0, 0, 0), (0.9, 28, 0, 0), (1.5, 14, 0, 0), (2.2, 28, 0, 0), (3.0, 0, 0, 0)), "fingers", b)
    layer(a, "bask", b)
    # гибель: валится навзничь, как дерево; руки раскидывает, крона ложится на землю, а не уходит в неё
    b = {"root": {"rotation": rot({0: (0, 0, 0), 0.3: (5, 0, 0), 0.85: (-90, 0, 0), 0.92: (-86, 0, 0), 1.0: (-88, 0, 0)}, "easeInQuad"), "position": pos({0: (0, 0, 0), 0.3: (0, 0, 0), 0.85: (0, -5.2, 0), 1.0: (0, -5.0, 0)}, "easeInQuad")},
         "neck": {"rotation": rot({0: (0, 0, 0), 0.6: (18, 0, 0), 1.0: (8, 0, 10)})}, "canopy": {"rotation": rot({0: (0, 0, 0), 0.6: (14, 0, 0), 0.9: (6, 0, 6), 1.0: (12, 0, 6)}), "position": pos({0: (0, 0, 0), 1.0: (0, 1, -3)})},
         "beard": {"rotation": rot({0: (0, 0, 0), 0.6: (-20, 0, 0), 1.0: (18, 0, 12)})}, "beard_1": {"rotation": rot({0: (0, 0, 0), 1.0: (14, 0, 8)})},
         **{f"bough_{i}": {"rotation": rot({0: (0, 0, 0), 0.7: (10, 0, 0), 1.0: (x, 0, z)})} for i, (x, z) in enumerate(((4, 8), (4, -8), (34, 6), (32, -6), (-6, 0)))},
         **{f"vine_{i}": {"rotation": rot({0: (0, 0, 0), 0.7: (60, 0, 0), 1.0: (74, 0, z)})} for i, z in enumerate((20, -20, 12, -12))}}
    both({0: R, 0.45: (-60, 0, 30), 1.0: (-4, 0, 46)}, "arm", b); both({0: F, 1.0: (-8, 0, 0)}, "forearm", b); both({0: (0, 0, 0), 1.0: (-10, 0, 8)}, "leg", b); both({0: (0, 0, 0), 1.0: (12, 0, 0)}, "shin", b); both({0: (0, 0, 0), 1.0: (18, 0, 0)}, "foot", b)
    both({0: (0, 0, 0), 0.5: (30, 0, 0), 1.0: (-26, 0, 0)}, "fingers", b)
    layer(a, "death", b)
    # оглаживает бороду: ладонь к подбородку, медленно вниз, ещё раз; взгляд уходит в сторону
    a["stroke"] = anim(3.4, {
        "arm_r": {"rotation": rot(seq((0, *R), (0.7, -26, -40, 0), (1.4, -14, -40, 0), (1.8, -26, -40, 0), (2.6, -12, -40, 0), (3.4, *R)))}, "forearm_r": {"rotation": rot(seq((0, *F), (0.7, -96, 0, 0), (1.4, -84, 0, 0), (1.8, -96, 0, 0), (2.6, -82, 0, 0), (3.4, *F)))},
        "hand_r": {"rotation": rot(seq((0, 0, 0, 0), (0.7, -14, 0, 0), (1.4, 8, 0, 0), (1.8, -14, 0, 0), (2.6, 10, 0, 0), (3.4, 0, 0, 0)))}, "fingers_r": {"rotation": rot(seq((0, 0, 0, 0), (0.7, -16, 0, 0), (1.4, -38, 0, 0), (1.8, -12, 0, 0), (2.6, -40, 0, 0), (3.4, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 8, 0, 0), (1.4, 4, 12, 4), (2.0, 8, 14, 4), (2.7, 2, 16, 5), (3.4, 0, 0, 0)))}, "torso": {"rotation": rot(hold(0.7, 2.7, 3.4, -3, 4, 0))},
        "beard": {"rotation": rot(seq((0, 0, 0, 0), (0.7, 2, 0, 0), (1.3, 14, 0, 4), (1.7, -4, 0, 0), (2.5, 14, 0, 4), (3.0, -6, 0, 0), (3.4, 0, 0, 0)))}, "beard_1": {"rotation": rot(seq((0, 0, 0, 0), (0.8, 4, 0, 0), (1.45, 18, 0, 6), (1.85, -6, 0, 0), (2.65, 18, 0, 6), (3.1, -8, 0, 0), (3.4, 0, 0, 0)))},
        "arm_l": {"rotation": rot(seq((0, 0, 0, -6), (0.7, -8, 0, -10), (2.7, -8, 0, -10), (3.4, 0, 0, -6)))}, "forearm_l": {"rotation": rot(seq((0, *F), (0.7, -26, 0, 0), (2.7, -26, 0, 0), (3.4, *F)))}})
    # гнездо: поднимает ладонь к ветке слева, замирает, крона чуть склоняется навстречу; опускает бережно
    a["nest"] = anim(3.8, {
        "arm_l": {"rotation": rot(seq((0, 0, 0, -6), (0.9, -146, 0, 12), (2.8, -148, 0, 12), (3.8, 0, 0, -6)))}, "forearm_l": {"rotation": rot(seq((0, *F), (0.9, -30, 0, 0), (2.8, -28, 0, 0), (3.8, *F)))},
        "hand_l": {"rotation": rot(seq((0, 0, 0, 0), (0.9, 30, 0, 0), (1.6, 24, 0, 6), (2.2, 32, 0, -4), (2.8, 26, 0, 0), (3.8, 0, 0, 0)))}, "fingers_l": {"rotation": rot(seq((0, 0, 0, 0), (0.9, 30, 0, 0), (1.5, 16, 0, 0), (2.1, 30, 0, 0), (2.8, 20, 0, 0), (3.8, 0, 0, 0)))},
        "neck": {"rotation": rot(seq((0, 0, 0, 0), (0.9, -14, -12, -10), (1.6, -16, -14, -14), (2.2, -14, -12, -8), (2.8, -14, -12, -10), (3.8, 0, 0, 0)))}, "torso": {"rotation": rot(hold(0.9, 2.8, 3.8, -4, -6, -3))},
        "bough_1": {"rotation": rot(seq((0, 0, 0, 0), (0.9, 0, 0, 8), (1.5, 2, 0, 5), (2.1, -2, 0, 9), (2.8, 0, 0, 7), (3.8, 0, 0, 0)))}, "branch_l": {"rotation": rot(seq((0, 0, 0, 0), (0.9, 0, 0, 8), (1.4, 0, 0, 4), (1.9, 0, 0, 9), (2.8, 0, 0, 6), (3.8, 0, 0, 0)))},
        "arm_r": {"rotation": rot(hold(0.9, 2.8, 3.8, 6, 0, 10))}})
    a["nest"]["bones"]["arm_r"]["rotation"] = rot(seq((0, *R), (0.9, 6, 0, 10), (2.8, 6, 0, 10), (3.8, *R)))
    return a


# ---------- конец п. 4.159 ----------


# ---------- п. 4.160: движения зверей на четырёх лапах ----------
# --- п. 4.160: звери на четырёх лапах — лапа стоит на земле, колени и пятки считает решатель ---

class Quad:
    """Скелет четвероногого (п. 4.160): по высоте и наклону тела и по месту подушек находит углы бедра, голени и стопы.
    body — точка вращения тела (y, z); f/h — передняя и задняя нога: бедро, колено, пятка, [сустав пальцев,] носок, все (y, z).
    С суставом пальцев плюсна наклоняется сама (пятый член лапы), а пальцы лежат на земле плоско.
    Поза: {"body": (вверх, назад), "pitch": нос вниз, "roll", "yaw", "fr"/"fl"/"hr"/"hl": (назад, вверх, пятка вверх[, вбок])};
    лапа без записи стоит там, где нарисована. «sf»/«sh» — куда сгибается колено: −1 вперёд, 1 назад."""
    def __init__(self, body, f, h, x=3.6, sf=1, sh=-1, hind="h", lean=0.0):
        self.BONES = {"f": ("leg_f", "shin_f", "paw_f"), "h": tuple(f"{n}_{hind}" for n in ("leg", "shin", "paw", "toe")[:len(h)])}
        self.body, self.leg, self.x, self.bend = body, {"f": f, "h": h}, x, {"f": sf, "h": sh}
        self.miss, self.lean = 0.0, lean

    @staticmethod
    def turn(d, v):
        c, s = math.cos(math.radians(d)), math.sin(math.radians(d))
        return v[0] * c + v[1] * s, -v[0] * s + v[1] * c

    def solve(self, kind, side, pose):
        J = self.leg[kind]
        H, K, A, T = J[0], J[1], J[2], J[-1]
        up, back = pose.get("body", (0, 0))[:2]
        rel = (H[0] - self.body[0], H[1] - self.body[1])
        q = self.turn(pose.get("pitch", 0), rel)
        sx = -self.x if side == "r" else self.x
        hip = (up + q[0] - rel[0] - sx * math.sin(math.radians(pose.get("roll", 0))), back + q[1] - rel[1])
        foot = tuple(pose.get(kind + side, (0, 0, 0))) + (0, 0, 0)
        dz, dy, p, out = foot[:4]
        toe = 0.0
        if len(J) == 5:  # плюсна отдельно от пальцев: p — её наклон, пальцы плоско, пока лапа на земле
            F = J[3]
            toe = foot[5] if len(foot) > 8 else p * min(1.0, max(0.0, dy) / 1.5)
            p += self.lean * dz + foot[4]
            b0, b1 = self.turn(toe, (F[0] - T[0], F[1] - T[1])), self.turn(p, (A[0] - F[0], A[1] - F[1]))
            a = (b0[0] + b1[0], b0[1] + b1[1])
        else:
            a = self.turn(p, (A[0] - T[0], A[1] - T[1]))
        v = (T[0] + dy + a[0] - H[0] - hip[0], T[1] + dz + a[1] - H[1] - hip[1])
        ang = lambda w: math.degrees(math.atan2(w[1], -w[0]))
        u, w = (K[0] - H[0], K[1] - H[1]), (A[0] - K[0], A[1] - K[1])
        l1, l2, d0 = math.hypot(*u), math.hypot(*w), math.hypot(*v)
        d = min(max(d0, abs(l1 - l2) + 0.05), l1 + l2 - 0.004)
        self.miss = max(self.miss, abs(d - d0))
        b1 = math.degrees(math.acos(max(-1, min(1, (l1 * l1 + d * d - l2 * l2) / (2 * l1 * d)))))
        b2 = math.degrees(math.acos(max(-1, min(1, (l2 * l2 + d * d - l1 * l1) / (2 * l2 * d)))))
        s = pose.get("s" + kind, self.bend[kind])
        t1, t2 = ang(v) + s * b1 - ang(u), ang(v) - s * b2 - ang(w)
        wrap = lambda g: (g + 180) % 360 - 180
        t1, t2 = wrap(t1), wrap(t2)
        A1, A2, A3 = t1, wrap(t2 - t1), wrap(p - t2)
        free = pose.get(f"free_{kind}{side}")
        spread = 0.0
        if free:  # лапа в воздухе: (вес, бедро от тела, голень, кисть, вбок[, развод — поворот вокруг оси тела]) — углы, а не место подушек
            w, *q = (*free, 0, 0, 0, 0, 0)[:6]
            spread = q[4] * w
            A1, A2, A3, out = (x * (1 - w) + y * w for x, y in zip((A1, A2, A3, out), (pose.get("pitch", 0) + q[0], q[1], q[2], q[3])))
        return (A1, spread * (1 if side == "r" else -1), out * (1 if side == "r" else -1)), (A2, 0, 0), (A3, 0, 0), (0, -hip[0], hip[1]), *(((wrap(toe - p), 0, 0),) if len(J) == 5 else ())

    def play(self, L, fn, times=None, n=24, loop=False, bones=None):
        """Анимация из позы fn(t): дорожки тела и ног через равные кадры (или в times); bones — прочие кости."""
        ts = sorted({round(t, 3) for t in (times or [L * i / n for i in range(n + 1)])})
        tr = {}
        for t in ts:
            P = fn(t)
            up, back = P.get("body", (0, 0))[:2]
            tr.setdefault("body", {}).setdefault("rotation", {})[t] = (P.get("pitch", 0), P.get("yaw", 0), P.get("roll", 0))
            tr["body"].setdefault("position", {})[t] = (P.get("x", 0), -up, back)
            for k, names in self.BONES.items():
                for side in "rl":
                    a, b, c, m, *q = self.solve(k, side, P)
                    for name, v in zip(names, (a, b, c, *q)):
                        tr.setdefault(f"{name}_{side}", {}).setdefault("rotation", {})[t] = v
                    tr[f"{names[0]}_{side}"].setdefault("position", {})[t] = m
        out = {b: {k: (lin if k == "rotation" else lambda q: pos(q, "linear"))({t: tuple(round(x, 2) for x in v) for t, v in f.items()}) for k, f in ch.items()} for b, ch in tr.items()}
        out.update(bones or {})
        return anim(L, out, loop)

    def step(self, u, S, duty, lift, curl=42, heel=26, land=-10, mid=0.0):
        """Лапа в шаге: u — доля цикла от касания; опора едет назад ровно со скоростью земли, перенос — дугой, пальцы вниз."""
        u %= 1.0
        if u < duty:
            k = u / duty
            return mid - S / 2 + S * k, 0.0, heel * max(0.0, (k - 0.7) / 0.3) ** 1.6
        k = (u - duty) / (1 - duty)
        e = k * k * (3 - 2 * k)
        p = heel + (curl - heel) * math.sin(math.pi * min(1, k * 1.6) / 2) if k < 0.62 else curl + (land - curl) * ((k - 0.62) / 0.38) ** 0.9
        return mid + S / 2 - S * e, lift * math.sin(math.pi * k) ** 0.9, p if k < 0.985 else land

    def walk(self, L, S, lift, duty=0.64, bob=0.35, roll=1.6, pitch=1.0, bones=None, n=24, mids=(0, 0), low=0.0, trot=False):
        """Шаг в четыре такта (задняя правая, передняя правая, задняя левая, передняя левая) или рысь — диагональными парами."""
        ph = {"hr": 0.0, "fr": 0.5, "hl": 0.5, "fl": 0.03} if trot else {"hr": 0.0, "fr": 0.25, "hl": 0.5, "fl": 0.75}

        def fn(t):
            u = t / L
            P = {k: self.step(u - v, S, duty, lift, mid=mids[0 if k[0] == "f" else 1]) for k, v in ph.items()}
            P.update(body=(-low + bob * math.cos(4 * math.pi * (u - 0.1)), 0), roll=roll * math.sin(2 * math.pi * (u + 0.06)), pitch=pitch * math.sin(4 * math.pi * (u + 0.08)), sf=-1)
            return P
        return self.play(L, fn, n=n, loop=True, bones=bones)

    def run_pose(self, u, S, lift, leap, duty=0.3, rock=6.0, lag=0.09, low=0.3, reach=0.0, curl=70):
        """Поза галопа в доле цикла u: задние толкают одна за другой, полёт, передние принимают; тело качается."""
        ph = {"hl": 0.0, "hr": lag, "fl": 0.46, "fr": 0.46 + lag}
        fly = max(0.0, math.sin(2 * math.pi * (u - 0.12))) * 0.8 + 0.35 * max(0.0, math.sin(2 * math.pi * (u - 0.62)))
        P = {k: self.step(u - v, S, duty, lift, curl=curl if k[0] == "f" else curl * 0.7, heel=38, land=-14, mid=-reach if k[0] == "f" else reach * 0.4) for k, v in ph.items()}
        P.update(body=(leap * fly - low, 0), pitch=-rock * math.sin(2 * math.pi * (u + 0.02)), sf=-1)
        for k in ("fl", "fr", "hl", "hr"):
            z, y, p = P[k]
            P[k] = (z, y + (leap * fly * 0.75 if y > 0.01 else 0), p)
        return P

    def run(self, L, S, lift, leap, bones=None, n=20, **kw):
        """Галоп петлёй."""
        return self.play(L, lambda t: self.run_pose(t / L, S, lift, leap, **kw), n=n, loop=True, bones=bones)


def ground_speed(S, duty, L):
    """Скорость земли под шагом, блоков в секунду — для BossAnims.GAITS."""
    return round(S / (duty * L) / 16, 2)


def blend_poses(*keys):
    """((t, поза), …) → fn(t): поза между ключами, плавный вход и выход; числа и кортежи смешиваются покомпонентно."""
    def fn(t):
        if t <= keys[0][0]:
            return dict(keys[0][1])
        for (ta, a), (tb, b) in zip(keys, keys[1:]):
            if t <= tb:
                k = (t - ta) / (tb - ta)
                k = k * k * (3 - 2 * k)
                out = {}
                for name in set(a) | set(b):
                    u, v = a.get(name), b.get(name)
                    if name in ("sf", "sh"):
                        rest = 1 if name == "sf" else -1
                        out[name] = (rest if u is None else u) * (1 - k) + (rest if v is None else v) * k
                        continue
                    if name.startswith("free_"):
                        u, v = u or (0, *v[1:]), v or (0, *u[1:])
                    n = max(len(q) for q in (u, v) if isinstance(q, tuple)) if isinstance(u, tuple) or isinstance(v, tuple) else 0
                    if n:
                        u, v = (tuple(q or ()) + (0,) * n for q in (u, v))
                        out[name] = tuple(u[i] * (1 - k) + v[i] * k for i in range(n))
                    else:
                        out[name] = (u or 0) * (1 - k) + (v or 0) * k
                return out
        return dict(keys[-1][1])
    return fn


def curve(*frames, fn=None):
    """(t, x, y, z), … → плавная дорожка поворота."""
    return {"rotation": (fn or rot)(seq(*frames))}


def tail_wave(L, names, amp, base=(0, 0, 0), cycles=1, lag=0.12, phase=0.0, grow=1.15):
    """Хвост волной: каждое звено отстаёт от предыдущего."""
    return {b: {"rotation": lin(osc(L, tuple(v * grow ** i for v in amp), base=base if i == 0 else tuple(v * 0.4 for v in base), cycles=cycles, phase=phase - lag * i))} for i, b in enumerate(names)}


def ears(L, *flicks, at=(0, 0, 0)):
    """Уши: покой at, рывки (время, сторона «r»/«l»/«b», угол x, угол z)."""
    out = {}
    for s in "rl":
        m = 1 if s == "r" else -1
        k = {0: (at[0], at[1] * m, at[2] * m), L: (at[0], at[1] * m, at[2] * m)}
        for t, side, x, z in flicks:
            if side in (s, "b"):
                for q, w in ((-0.09, 0.0), (0.0, 1.0), (0.09, 0.15), (0.17, 0.7), (0.3, 0.0)):
                    if 0 < t + q < L:
                        k[round(t + q, 3)] = (at[0] + x * w, at[1] * m, (at[2] + z * w) * m)
        out[f"ear_{s}"] = {"rotation": lin(dict(sorted(k.items())))}
    return out


def ears_hold(k, x=-42, z=20):
    """Уши прижаты: (к t0, до t1, длина)."""
    a, b, L = k
    f = lambda m: curve((0, 0, 0, 0), (a, x, 0, z * m), (b, x, 0, z * m), *(() if b >= L else ((L, 0, 0, 0),)))
    return {"ear_r": f(1), "ear_l": f(-1)}


def fall_over(L, legs, h, dx, bones, side=1):
    """Гибель четвероногого (п. 4.160): ноги подломились, зверь валится на бок, верхние лапы опадают чуть позже нижних; h — на
    сколько поднять повёрнутое тело, чтобы бок лёг на землю, dx — сдвиг к середине."""
    b = {"root": {"rotation": rot(seq((0, 0, 0, 0), (0.3 * L, 4, 0, 12 * side), (0.72 * L, 0, 0, 88 * side), (0.82 * L, 0, 0, 83 * side), (L, 0, 0, 87 * side)), "easeInQuad"),
                  "position": pos(seq((0, 0, 0, 0), (0.3 * L, 0, 0.9, 0), (0.72 * L, -dx * side, -h, 0), (0.82 * L, -dx * side, -h - 0.5, 0), (L, -dx * side, -h, 0)), "easeInQuad")}}
    for i, n in enumerate(legs):
        for j, s in enumerate("rl"):
            m, q = (1 if s == "r" else -1), (1.0, 0.7)[j]
            v = ((-24, 34, 30), (28, 30, -40))[i // 3][i % 3] * q
            hang = 0 if i % 3 else (14 if j else -4)
            b[f"{n}_{s}"] = {"rotation": rot(seq((0, 0, 0, 0), (0.3 * L, v * 0.8, 0, 0), (0.72 * L, v * 0.4, 0, 0), (0.86 * L, v * 1.15, 0, hang * side), (L, v, 0, hang * side)))}
    b.update(bones)
    return anim(L, b, "hold_on_last_frame")


# --- порченый зверь ---
BEAST_Q = Quad((13, 0), ((12.0, -5.0), (6.4, -4.7), (1.9, -5.1), (0.3, -7.5)), ((12.6, 6.0), (8.0, 4.7), (4.7, 8.3), (1.1, 6.9), (0.3, 4.8)), x=3.65)
BEAST_TAIL = ("tail1", "tail2", "tail3")


def wild_beast(a):
    """Порченый зверь (п. 4.160): рысь и галоп с настоящей опорой, бросок с приседа, осколки на холке дышат светом."""
    Q, B = BEAST_Q, blend_poses
    cr = {f"cr_{k}": {"scale": scl({t: (1 + 0.035 * s, 1 + 0.09 * s, 1 + 0.035 * s) for i in range(9) for t, s in ((round(0.4 * i, 2), math.sin(2 * math.pi * (i / 8 + 0.13 * k))),)})} for k in range(11)}
    a["ambient"] = anim(3.2, {**cr, "cr_h": {"scale": scl({0: (1, 1, 1), 1.6: (1.06, 1.14, 1.06), 3.2: (1, 1, 1)})}}, True)
    # стоит: дышит всем телом, переносит вес, голова ниже плеч — принюхивается; уши ходят врозь
    a["idle"] = Q.play(4.8, lambda t: {"body": (-0.45 + 0.28 * math.sin(2 * math.pi * t / 2.4), 0.15 * math.sin(2 * math.pi * t / 4.8)), "pitch": 0.7 * math.sin(2 * math.pi * (t / 2.4 + 0.2)), "roll": 0.8 * math.sin(2 * math.pi * t / 4.8)}, n=24, loop=True, bones={
        "neck": curve((0, 9, 0, 0), (0.9, 7, 11, 2), (1.9, 10, 9, 0), (2.7, 5, -10, -3), (3.8, 11, -8, 0), (4.8, 9, 0, 0)), "skull": curve((0, -5, 0, 0), (1.2, -3, 4, 5), (2.6, -6, 0, 0), (3.3, -2, -4, -5), (4.8, -5, 0, 0)),
        "jaw": curve((0, 2, 0, 0), (1.3, 2, 0, 0), (1.6, 10, 0, 0), (2.0, 3, 0, 0), (3.6, 3, 0, 0), (3.9, 8, 0, 0), (4.8, 2, 0, 0)), "tongue": curve((0, 0, 0, 0), (1.6, 6, 0, 0), (2.0, 0, 0, 0), (4.8, 0, 0, 0)),
        **ears(4.8, (0.8, "r", -26, 18), (2.4, "l", -28, 20), (2.62, "l", -18, 12), (3.9, "b", 14, -8)), **tail_wave(4.8, BEAST_TAIL, (3, 9, 0), (-6, 0, 0), cycles=2)})
    a["walk"] = Q.walk(0.64, 8.6, 2.6, duty=0.53, bob=0.42, roll=1.6, pitch=0.9, low=0.95, trot=True, bones={
        "neck": {"rotation": lin(osc(0.64, (2.4, 0, 0), base=(10, 0, 0), phase=0.15, cycles=2))}, "skull": {"rotation": lin(osc(0.64, (2.0, 0, 1.5), base=(-7, 0, 0), phase=0.4, cycles=2))}, "jaw": {"rotation": lin(osc(0.64, (2.5, 0, 0), base=(6, 0, 0), cycles=2))},
        "ear_r": {"rotation": lin(osc(0.64, (6, 0, 4), base=(-14, 0, 8), cycles=2, phase=0.6))}, "ear_l": {"rotation": lin(osc(0.64, (6, 0, -4), base=(-14, 0, -8), cycles=2, phase=0.6))}, **tail_wave(0.64, BEAST_TAIL, (4, 9, 0), (2, 0, 0))})
    a["run"] = Q.run(0.48, 11.5, 4.6, 3.0, duty=0.34, rock=7, low=0.9, reach=1.5, bones={
        "neck": {"rotation": lin(osc(0.48, (8, 0, 0), base=(3, 0, 0), phase=0.1))}, "skull": {"rotation": lin(osc(0.48, (6, 0, 0), base=(-4, 0, 0), phase=0.55))}, "jaw": {"rotation": lin(osc(0.48, (7, 0, 0), base=(16, 0, 0), phase=0.3))}, "tongue": {"rotation": lin(osc(0.48, (9, 6, 0), base=(6, 0, 0), phase=0.1))},
        "ear_r": {"rotation": lin(osc(0.48, (8, 0, 5), base=(-38, 0, 16), phase=0.3))}, "ear_l": {"rotation": lin(osc(0.48, (8, 0, -5), base=(-38, 0, -16), phase=0.3))}, **tail_wave(0.48, BEAST_TAIL, (14, 4, 0), (12, 0, 0), lag=0.14)})
    flat = lambda *k: ears_hold(k)
    # укус: присел назад, рывок с шагом правой, пасть захлопнулась на 0.28 с, мотнул головой
    a["attack"] = Q.play(0.6, B((0, {}), (0.14, {"body": (-2.0, 2.4), "pitch": -3}), (0.28, {"body": (-1.4, -4.0), "pitch": 6, "fr": (-5.0, 0, 0), "hl": (0, 0, 24), "hr": (0, 0, 30)}), (0.42, {"body": (-1.0, -2.6), "pitch": 3, "fr": (-5.0, 0, 0), "hr": (-1.5, 0.6, 20)}), (0.6, {})), n=15, bones={
        "neck": curve((0, 0, 0, 0), (0.14, -24, 0, 0), (0.28, 20, 0, 0), (0.38, 16, 14, 8), (0.48, 12, -10, -8), (0.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.14, -12, 0, 0), (0.28, 4, 0, 0), (0.38, 0, 8, 12), (0.48, 0, -8, -10), (0.6, 0, 0, 0)),
        "jaw": curve((0, 0, 0, 0), (0.14, 46, 0, 0), (0.22, 44, 0, 0), (0.28, 0, 0, 0), (0.6, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.14, 14, 0, 0), (0.28, 0, 0, 0), (0.6, 0, 0, 0)), **flat(0.1, 0.4, 0.6),
        "tail1": curve((0, 0, 0, 0), (0.14, 18, 0, 0), (0.3, -14, 10, 0), (0.6, 0, 0, 0)), "tail2": curve((0, 0, 0, 0), (0.18, 14, 0, 0), (0.36, -12, 10, 0), (0.6, 0, 0, 0)), "tail3": curve((0, 0, 0, 0), (0.22, 14, 0, 0), (0.42, -12, 10, 0), (0.6, 0, 0, 0))})
    # прыжок (сервер — CorruptedBeast.POUNCE_LEAP = 6 тиков): вжался, задние выстрелили на 0.3 с, полёт струной, приземлился на передние
    a["pounce"] = Q.play(1.0, B((0, {}), (0.26, {"body": (-4.4, 2.6), "pitch": 4, "sf": 1, "hr": (0, 0, -8), "hl": (0, 0, -8)}), (0.36, {"body": (0.6, -2.4), "pitch": -15, "sf": -1, "fr": (-7, 7, 30), "fl": (-6, 6, 34), "hr": (2, 0.6, 52), "hl": (2.4, 0.4, 50)}),
                                (0.5, {"body": (1.8, -2.0), "pitch": -5, "sf": -1, "fr": (-9, 8.5, 20), "fl": (-8.4, 7.6, 24), "hr": (10, 5, 84), "hl": (9.4, 4.4, 84)}), (0.66, {"body": (0.6, -1.0), "pitch": 9, "sf": -1, "fr": (-6, 2.6, -10), "fl": (-5.2, 2.2, -10), "hr": (8, 5.4, 74), "hl": (7.6, 5, 74)}),
                                (0.76, {"body": (-3.0, -1.0), "pitch": 10, "sf": 1, "fr": (-3, 0, 0), "fl": (-2.4, 0, 0), "hr": (1, 2.2, 46), "hl": (0.6, 1.8, 40)}), (0.86, {"body": (-2.6, 0), "pitch": 2, "fr": (-3, 0, 0), "fl": (-2.4, 0, 0), "hr": (-3, 0, 0), "hl": (-2.6, 0, 0)}), (1.0, {})), n=28, bones={
        "neck": curve((0, 0, 0, 0), (0.26, 18, 0, 0), (0.38, -22, 0, 0), (0.6, -6, 0, 0), (0.76, 16, 0, 0), (1.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.26, -16, 0, 0), (0.4, -4, 0, 0), (0.7, -14, 0, 0), (0.78, 8, 0, 0), (1.0, 0, 0, 0)),
        "jaw": curve((0, 0, 0, 0), (0.26, 8, 0, 0), (0.42, 50, 0, 0), (0.68, 46, 0, 0), (0.76, 0, 0, 0), (1.0, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.42, 16, 0, 0), (0.68, 10, 0, 0), (0.76, 0, 0, 0), (1.0, 0, 0, 0)), **flat(0.2, 0.8, 1.0),
        "tail1": curve((0, 0, 0, 0), (0.26, 16, 0, 0), (0.42, -20, 0, 0), (0.62, 6, 0, 0), (0.8, 26, 0, 0), (1.0, 0, 0, 0)), "tail2": curve((0, 0, 0, 0), (0.3, 12, 0, 0), (0.48, -18, 0, 0), (0.68, 8, 0, 0), (0.86, 20, 0, 0), (1.0, 0, 0, 0)), "tail3": curve((0, 0, 0, 0), (0.34, 10, 0, 0), (0.54, -16, 0, 0), (0.74, 10, 0, 0), (0.9, 16, 0, 0), (1.0, 0, 0, 0))})
    # лапа: привстал на задних, правая наискось сверху
    a["claw"] = Q.play(0.6, B((0, {}), (0.18, {"body": (0.8, 1.6), "pitch": -17, "sf": -1, "fr": (-7, 14, 40, 3), "fl": (-2, 5.5, 55), "hr": (0, 0, 0), "hl": (0, 0, 0)}), (0.32, {"body": (-1.6, -2.6), "pitch": 6, "fr": (-7, 0.6, 4, -10), "fl": (-1, 0, 0), "hr": (0, 0, 26)}), (0.42, {"body": (-1.4, -1.6), "pitch": 4, "fr": (-3, 0, 0, -8), "fl": (-1, 0, 0)}), (0.6, {})), n=15, bones={
        "neck": curve((0, 0, 0, 0), (0.18, -6, -14, 0), (0.32, 14, 16, 0), (0.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.18, 8, 0, -8), (0.32, -4, 0, 10), (0.6, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.18, 32, 0, 0), (0.4, 16, 0, 0), (0.6, 0, 0, 0)), **flat(0.12, 0.42, 0.6),
        "tail1": curve((0, 0, 0, 0), (0.18, 8, 22, 0), (0.34, 10, -22, 0), (0.6, 0, 0, 0)), "tail2": curve((0, 0, 0, 0), (0.22, 6, 18, 0), (0.4, 6, -20, 0), (0.6, 0, 0, 0)), "tail3": curve((0, 0, 0, 0), (0.26, 4, 16, 0), (0.44, 4, -20, 0), (0.6, 0, 0, 0))})
    # вой: осел на задние, морда к небу, горло дрожит, уши прижаты, хвост стелется
    up = {"body": (-1.6, 1.0), "pitch": -15, "hr": (-1.6, 0, 0), "hl": (-1.6, 0, 0)}
    a["howl"] = Q.play(2.4, B((0, {}), (0.5, up), (1.2, {**up, "body": (-1.2, 1.0), "pitch": -17}), (1.9, up), (2.4, {})), n=24, bones={
        "neck": curve((0, 0, 0, 0), (0.25, 16, 0, 0), (0.55, -40, 0, 0), (1.2, -44, 5, 0), (1.9, -40, -4, 0), (2.4, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.55, -14, 0, 0), (1.9, -15, 0, 0), (2.4, 0, 0, 0)),
        "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.55, 30, 0, 0), *((round(0.6 + 0.08 * k, 2), 30 + 4 * math.sin(k * 0.6) + (1.6 if k % 2 else -1.6), 0, 0) for k in range(17)), (2.1, 8, 0, 0), (2.4, 0, 0, 0)))}, "tongue": curve((0, 0, 0, 0), (0.6, 12, 0, 0), (1.9, 12, 0, 0), (2.4, 0, 0, 0)), **flat(0.45, 1.9, 2.4),
        "tail1": curve((0, 0, 0, 0), (0.5, 2, 0, 0), (1.2, 4, 8, 0), (1.9, 2, -6, 0), (2.4, 0, 0, 0)), "tail2": curve((0, 0, 0, 0), (0.5, 10, 0, 0), (1.9, 10, 0, 0), (2.4, 0, 0, 0))})
    # берёт след: шаг передней, нос у земли водит влево-вправо
    low = {"body": (-1.8, -1.2), "pitch": 7, "fr": (-3.0, 0, 0), "fl": (1.0, 0, 6)}
    a["sniff"] = Q.play(2.2, B((0, {}), (0.2, {"body": (-0.8, -0.4), "pitch": 3, "sf": -1, "fr": (-1.5, 1.6, 30)}), (0.4, low), (1.6, {**low, "body": (-2.0, -1.4)}), (1.85, {"body": (-0.8, -0.6), "pitch": 3, "sf": -1, "fr": (-1.5, 1.4, 26)}), (2.2, {})), n=24, bones={
        "neck": curve((0, 0, 0, 0), (0.4, 27, -12, 0), (0.8, 30, 12, 0), (1.2, 28, -10, 0), (1.6, 25, 8, 0), (2.2, 0, 0, 0)), "skull": {"rotation": lin(seq((0, 0, 0, 0), (0.4, -8, 0, 0), *((round(0.46 + 0.07 * k, 2), -5 if k % 2 else -10, 0, 0) for k in range(16)), (1.7, -6, 0, 0), (2.2, 0, 0, 0)))},
        "jaw": curve((0, 0, 0, 0), (0.5, 6, 0, 0), (0.7, 0, 0, 0), (1.3, 6, 0, 0), (1.5, 0, 0, 0), (2.2, 0, 0, 0)), **ears(2.2, (0.6, "b", 18, -6), (1.3, "r", 20, -8), (1.7, "l", -20, 14)), **tail_wave(2.2, BEAST_TAIL, (0, 13, 0), cycles=3)})
    # оскал: припал на локти, холка дыбом, челюсть дрожит, хвост палкой; шажок назад
    dn = {"body": (-3.4, 1.2), "pitch": 6, "sf": 1, "fr": (-2.0, 0, 0, 2), "fl": (-1.0, 0, 0, 2)}
    a["snarl"] = Q.play(2.1, B((0, {}), (0.35, dn), (0.95, {**dn, "roll": 2}), (1.1, {**dn, "body": (-3.2, 1.9), "hr": (1.0, 1.0, 20)}), (1.25, {**dn, "body": (-3.4, 2.4), "hr": (1.6, 0, 0)}), (1.7, {**dn, "body": (-3.4, 2.4), "hr": (1.6, 0, 0)}), (2.1, {})), n=24, bones={
        "neck": curve((0, 0, 0, 0), (0.35, 6, 0, 0), (0.8, 7, 9, 0), (1.3, 6, -9, 0), (1.7, 6, 0, 0), (2.1, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.35, -4, 0, 0), (0.8, -5, 0, 5), (1.3, -5, 0, -5), (1.7, -4, 0, 0), (2.1, 0, 0, 0)),
        "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.35, 16, 0, 0), *((round(0.35 + 0.09 * k, 2), 13 if k % 2 else 19, 0, 0) for k in range(1, 15)), (1.75, 14, 0, 0), (2.1, 0, 0, 0)))}, **flat(0.3, 1.75, 2.1),
        **{f"cr_{k}": {"rotation": lin(seq((0, 0, 0, 0), (0.35, -4, 0, 0), *((round(0.41 + 0.06 * i, 2), -4, 0, 2.4 if (i + k) % 2 else -2.4) for i in range(21)), (1.75, -3, 0, 0), (2.1, 0, 0, 0)))} for k in range(8)},
        "tail1": curve((0, 0, 0, 0), (0.35, 30, 0, 0), (1.7, 30, 0, 0), (2.1, 0, 0, 0)), "tail2": curve((0, 0, 0, 0), (0.35, 8, 0, 0), (1.0, 8, 8, 0), (1.4, 8, -8, 0), (1.7, 8, 0, 0), (2.1, 0, 0, 0))})
    # чешется задней лапой за ухом: сел на левый бок
    sit = {"body": (-3.0, 1.6), "pitch": -13, "roll": 4, "hl": (-3.4, 0, -34)}

    def scratch(t):
        P = B((0, {}), (0.35, sit), (1.5, sit), (1.9, {}))(t)
        k = max(0.0, min(1.0, (t - 0.1) / 0.3, (1.8 - t) / 0.3))
        k = k * k * (3 - 2 * k)
        beat_ = 1.5 * math.sin(2 * math.pi * 5.5 * t)
        P["hr"] = (-10.5 * k, (12.5 + beat_) * k, (30 - 8 * beat_) * k, 1.5 * k)
        return P
    a["scratch"] = Q.play(1.9, scratch, n=57, bones={"neck": curve((0, 0, 0, 0), (0.35, 16, 24, -18), (1.5, 16, 24, -18), (1.9, 0, 0, 0)), "skull": {"rotation": lin(seq((0, 0, 0, 0), (0.35, 0, 8, -16), *((round(0.4 + 0.09 * k, 2), 2 if k % 2 else -2, 8, -14 if k % 2 else -19) for k in range(12)), (1.55, 0, 8, -14), (1.9, 0, 0, 0)))},
                                                  "jaw": curve((0, 0, 0, 0), (0.5, 12, 0, 0), (1.4, 12, 0, 0), (1.9, 0, 0, 0)), "ear_r": curve((0, 0, 0, 0), (0.35, -20, 0, 24), (1.5, -20, 0, 24), (1.9, 0, 0, 0)), **tail_wave(1.9, BEAST_TAIL, (0, 8, 0), cycles=3)})
    # отряхивается: волна от носа к хвосту, осколки звенят
    w = lambda t, d, z: (z * math.sin(2 * math.pi * 5 * (t - d)) * max(0.0, min(1.0, (t - d - 0.1) / 0.2, (1.25 - t + d) / 0.3)))
    tt = [round(0.04 * k, 2) for k in range(41)]
    a["shake"] = Q.play(1.6, lambda t: {"body": (-1.2 * min(1, t / 0.2, (1.6 - t) / 0.3), 0), "roll": w(t, 0.12, 6), "fr": (-0.6 * min(1, t / 0.2, (1.6 - t) / 0.3), 0, 0, 0), "fl": (-0.6 * min(1, t / 0.2, (1.6 - t) / 0.3), 0, 0, 0)}, times=tt, bones={
        "neck": {"rotation": lin({t: (12 * min(1, t / 0.2, (1.6 - t) / 0.3), 0, w(t, 0.04, 13)) for t in tt})}, "skull": {"rotation": lin({t: (0, w(t, 0.02, 6), w(t, 0, 16)) for t in tt})}, "jaw": curve((0, 0, 0, 0), (0.3, 10, 0, 0), (1.2, 8, 0, 0), (1.6, 0, 0, 0)),
        "ear_r": {"rotation": lin({t: (-10 * min(1, t / 0.2, (1.6 - t) / 0.3), 0, w(t, 0.06, 30)) for t in tt})}, "ear_l": {"rotation": lin({t: (-10 * min(1, t / 0.2, (1.6 - t) / 0.3), 0, w(t, 0.06, 30)) for t in tt})},
        **{f"cr_{k}": {"rotation": lin({t: (0, 0, w(t, 0.12 + 0.02 * k, 5)) for t in tt})} for k in range(11)}, **{b: {"rotation": lin({t: (6 * min(1, t / 0.2, (1.6 - t) / 0.3), w(t, 0.2 + 0.06 * i, 12), w(t, 0.2 + 0.06 * i, 10)) for t in tt})} for i, b in enumerate(BEAST_TAIL)}})
    # роет: передние по очереди гребут землю назад, нос между лапами
    def dig(t):
        k = min(1.0, t / 0.3, (2.2 - t) / 0.35)
        k = k * k * (3 - 2 * k)
        P = {"body": (-2.6 * k, 1.4 * k), "pitch": 8 * k, "hr": (0.8 * k, 0, 0, 1.5 * k), "hl": (0.8 * k, 0, 0, 1.5 * k)}
        for i, s in enumerate(("fr", "fl")):
            u = (t / 0.34 + 0.5 * i) % 1
            z, y, p = (-4.5 + 6.5 * (u / 0.45), 0.0, 10) if u < 0.45 else (2.0 - 6.5 * (u - 0.45) / 0.55, 2.6 * math.sin(math.pi * (u - 0.45) / 0.55), 46 * math.sin(math.pi * (u - 0.45) / 0.55))
            P[s] = (z * k, y * k, p * k)
        return P
    a["dig"] = Q.play(2.2, dig, n=66, bones={"neck": curve((0, 0, 0, 0), (0.35, 20, 0, 0), (0.9, 23, 10, 0), (1.4, 21, -10, 0), (1.85, 20, 0, 0), (2.2, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.35, 6, 0, 0), (0.9, 8, 0, 8), (1.4, 8, 0, -8), (1.85, 6, 0, 0), (2.2, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.5, 12, 0, 0), (1.8, 12, 0, 0), (2.2, 0, 0, 0)),
                                              **ears(2.2, (0.7, "b", -20, 10), (1.5, "b", -20, 10)), **tail_wave(2.2, BEAST_TAIL, (2, 14, 0), (14, 0, 0), cycles=4)})
    a["hurt"] = Q.play(0.35, B((0, {}), (0.1, {"body": (-1.6, 1.8), "pitch": -5, "roll": 4}), (0.35, {})), n=10, bones={"neck": curve((0, 0, 0, 0), (0.1, -14, 12, 0), (0.35, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.1, 26, 0, 0), (0.35, 0, 0, 0)), **flat(0.08, 0.2, 0.35), "tail1": curve((0, 0, 0, 0), (0.1, -20, 0, 0), (0.35, 0, 0, 0))})
    a["death"] = fall_over(1.0, ("leg_f", "shin_f", "paw_f", "leg_h", "shin_h", "paw_h"), 5.3, 5.5, {"neck": curve((0, 0, 0, 0), (0.3, -20, 0, 0), (0.75, 12, 0, 0), (1.0, 14, 8, 6)), "skull": curve((0, 0, 0, 0), (0.75, 10, 0, 0), (1.0, 6, 6, 8)), "jaw": curve((0, 0, 0, 0), (0.3, 36, 0, 0), (1.0, 24, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.7, 0, 0, 0), (1.0, 10, 24, 0)), **ears_hold((0.2, 1.0, 1.0)),
                                                                                        "tail1": curve((0, 0, 0, 0), (0.4, 24, 0, 0), (1.0, -18, 12, 0)), "tail2": curve((0, 0, 0, 0), (0.5, 20, 0, 0), (1.0, -8, 14, 0)), "tail3": curve((0, 0, 0, 0), (0.6, 16, 0, 0), (1.0, -4, 14, 0))})
    return a


# --- лунная рысь ---
LYNX_Q = Quad((10, 0), ((9.6, -5.6), (5.0, -5.4), (1.6, -5.8), (0.3, -8.0)), ((10.8, 5.6), (7.2, 4.0), (4.4, 7.2), (1.0, 6.0), (0.3, 4.0)), x=2.5, hind="b")
LYNX_TAIL = ("tail", "tail_tip")


def ease(t, t_in, t_out, L):
    """0 → 1 к t_in, держится до t_out, 0 к L; плавно."""
    k = max(0.0, min(1.0, t / t_in, (L - t) / max(1e-6, L - t_out)))
    return k * k * (3 - 2 * k)


def settle(Q, a, name, P, t, L, breathe, bones_in, bones, mid=None):
    """Поза фамильяра (п. 4.160): <name>_in — опускается в позу P (через mid), <name> — петля с дыханием breathe(t) → добавка к телу."""
    a[f"{name}_in"] = Q.play(t, blend_poses((0, {}), *([(t * 0.5, mid)] if mid else []), (t, P)), n=max(10, int(t * 24)), bones=bones_in)

    def fn(q):
        up, back = P["body"]
        return {**P, "body": (up + breathe(q), back)}
    a[name] = Q.play(L, fn, n=24, loop=True, bones=bones)


def moon_cat(a):
    """Лунная рысь (п. 4.160): кошачий шаг след в след, галоп с выгибом, прыжок с приседа, садится на хвост-обрубок."""
    Q, B, T = LYNX_Q, blend_poses, LYNX_TAIL
    a["ambient"] = anim(2.5, {"pendant": a["ambient"]["bones"]["pendant"]}, True)
    a["idle"] = Q.play(5.0, lambda t: {"body": (-0.35 + 0.16 * math.sin(2 * math.pi * t / 2.5), 0.1 * math.sin(2 * math.pi * t / 5)), "pitch": 0.5 * math.sin(2 * math.pi * (t / 2.5 + 0.2)), "roll": 0.7 * math.sin(2 * math.pi * t / 5)}, n=24, loop=True, bones={
        "neck": curve((0, 0, 0, 0), (0.7, -2, 12, 0), (1.9, -1, 14, 0), (2.4, 2, -4, 0), (3.2, -2, -15, 0), (4.2, 0, -12, 0), (5.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (1.2, 2, 4, 7), (2.0, 0, 0, 0), (3.5, 3, -4, -6), (5.0, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (5.0, 0, 0, 0)),
        **ears(5.0, (0.6, "r", 6, 22), (0.84, "r", 4, 16), (2.6, "l", 6, 22), (3.9, "b", -16, 12)), **tail_wave(5.0, T, (5, 15, 0), cycles=3, lag=0.1)})
    a["walk"] = Q.walk(0.64, 8.6, 2.1, duty=0.58, bob=0.22, roll=1.8, pitch=0.7, low=0.75, bones={
        "neck": {"rotation": lin(osc(0.64, (1.6, 0, 0), base=(5, 0, 0), phase=0.3, cycles=2))}, "skull": {"rotation": lin(osc(0.64, (1.6, 0, -1.4), base=(-5, 0, 0), phase=0.75, cycles=2))}, **tail_wave(0.64, T, (4, 12, 0), (4, 0, 0))})
    a["run"] = Q.run(0.44, 11.0, 3.8, 2.8, duty=0.35, rock=7.5, low=0.7, reach=1.4, curl=78, bones={
        "neck": {"rotation": lin(osc(0.44, (8, 0, 0), base=(4, 0, 0), phase=0.1))}, "skull": {"rotation": lin(osc(0.44, (6, 0, 0), base=(-5, 0, 0), phase=0.55))}, **ears_hold((0.05, 0.44, 0.44), -20, 8), **tail_wave(0.44, T, (16, 6, 0), (12, 0, 0))})
    a["run"]["bones"].update({f"ear_{s}": {"rotation": lin(osc(0.44, (6, 0, 0), base=(-24, 0, 12 if s == "r" else -12), phase=0.3))} for s in "rl"})
    flat = lambda *k: ears_hold(k, -38, 26)
    # лапа: быстрый замах правой, корпус следом
    a["swipe"] = Q.play(0.5, B((0, {}), (0.15, {"body": (0.0, 1.4), "pitch": -11, "sf": -1, "fr": (-4.6, 10.5, 60, 4), "fl": (-0.6, 0, 0)}), (0.28, {"body": (-1.0, -2.0), "pitch": 4, "sf": -1, "fr": (-6.5, 2.4, 10, -14), "hr": (0, 0, 22)}), (0.38, {"body": (-0.8, -1.2), "pitch": 2, "fr": (-3, 0, 0, -8)}), (0.5, {})), n=15, bones={
        "neck": curve((0, 0, 0, 0), (0.15, -6, -12, 0), (0.28, 10, 14, 0), (0.5, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.15, 6, 0, -8), (0.28, -2, 0, 10), (0.5, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.15, 28, 0, 0), (0.35, 8, 0, 0), (0.5, 0, 0, 0)), **flat(0.1, 0.34, 0.5),
        "tail": curve((0, 0, 0, 0), (0.15, 24, 18, 0), (0.3, 20, -22, 0), (0.5, 0, 0, 0))})
    # трёпка: на задних, обе лапы сверху
    a["maul"] = Q.play(0.7, B((0, {}), (0.1, {"body": (-1.6, 1.2), "pitch": 2}), (0.24, {"body": (0.2, 2.6), "pitch": -32, "sf": -1, "fr": (-6, 15, 30, 10), "fl": (-5.4, 14.2, 34, 10), "hr": (0, 0, 4), "hl": (0, 0, 4)}), (0.38, {"body": (-1.6, -3.0), "pitch": 8, "sf": -1, "fr": (-7, 1.6, 0, -4), "fl": (-6.4, 1.2, 0, -4), "hr": (0, 0, 28), "hl": (0, 0, 28)}), (0.5, {"body": (-1.4, -1.8), "pitch": 5, "fr": (-3, 0, 0), "fl": (-2.6, 0, 0)}), (0.7, {})), n=18, bones={
        "neck": curve((0, 0, 0, 0), (0.24, 8, 0, 0), (0.38, 12, 0, 0), (0.7, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.24, 14, 0, 0), (0.4, -6, 0, 10), (0.52, -4, 0, -10), (0.7, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.2, 44, 0, 0), (0.36, 38, 0, 0), (0.44, 4, 0, 0), (0.7, 0, 0, 0)), **flat(0.12, 0.5, 0.7), "tail": curve((0, 0, 0, 0), (0.24, -16, 0, 0), (0.44, 32, 0, 0), (0.7, 0, 0, 0))})
    # прыжок: вжалась и повиляла крупом, распрямилась, летит вытянувшись, приземлилась на передние
    a["pounce"] = Q.play(1.2, B((0, {}), (0.14, {"body": (-3.4, 1.8), "pitch": 3}), (0.24, {"body": (0.4, -2.0), "pitch": -18, "sf": -1, "fr": (-6, 7, 34), "fl": (-5.2, 6, 38), "hr": (1.6, 0.6, 46), "hl": (2.0, 0.4, 46)}), (0.42, {"body": (1.8, -1.6), "pitch": -6, "sf": -1, "fr": (-8.4, 9, 16), "fl": (-7.8, 8.2, 20), "hr": (9, 5, 80), "hl": (8.4, 4.4, 80)}),
                                (0.72, {"body": (1.0, -1.0), "pitch": 9, "sf": -1, "fr": (-6, 3.2, -6), "fl": (-5.2, 2.8, -6), "hr": (7, 5.4, 72), "hl": (6.6, 5, 72)}), (0.86, {"body": (-2.6, -1.0), "pitch": 10, "fr": (-3, 0, 0), "fl": (-2.4, 0, 0), "hr": (0, 2.2, 40), "hl": (-0.4, 1.8, 36)}), (0.98, {"body": (-2.2, 0), "pitch": 1, "fr": (-3, 0, 0), "fl": (-2.4, 0, 0), "hr": (-3, 0, 0), "hl": (-2.6, 0, 0)}), (1.2, {})), n=30, bones={
        "neck": curve((0, 0, 0, 0), (0.14, 8, 0, 0), (0.28, -14, 0, 0), (0.7, 0, 0, 0), (0.86, 12, 0, 0), (1.2, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.14, -10, 0, 0), (0.3, 6, 0, 0), (0.7, -8, 0, 0), (1.2, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.3, 36, 0, 0), (0.78, 32, 0, 0), (0.88, 0, 0, 0), (1.2, 0, 0, 0)), **flat(0.2, 0.9, 1.2),
        "tail": curve((0, 0, 0, 0), (0.14, 12, 0, 0), (0.34, -12, 0, 0), (0.7, 30, 0, 0), (0.9, 40, 0, 0), (1.2, 0, 0, 0))})
    # шипит дугой: спина горбом, лапы собраны под живот, уши назад, хвост ежом
    arch = {"body": (0.5, 0.6), "pitch": 2, "roll": 3, "fr": (2.0, 0, 8), "fl": (1.4, 0, 8), "hr": (-2.6, 0, 14), "hl": (-3.2, 0, 14)}
    a["hiss"] = Q.play(1.0, B((0, {}), (0.22, arch), (0.8, {**arch, "body": (0.6, 1.4)}), (1.0, {})), n=20, bones={
        "neck": curve((0, 0, 0, 0), (0.22, 20, 0, 0), (0.8, 18, 0, 0), (1.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.22, -18, 0, 0), (0.5, -18, 0, 5), (0.8, -18, 0, 0), (1.0, 0, 0, 0)), "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.22, 38, 0, 0), *((round(0.26 + 0.06 * k, 2), 36 if k % 2 else 40, 0, 0) for k in range(9)), (0.82, 30, 0, 0), (1.0, 0, 0, 0)))},
        "tongue": curve((0, 0, 0, 0), (0.24, 16, 0, 0), (0.8, 16, 0, 0), (1.0, 0, 0, 0)), **ears_hold((0.16, 0.8, 1.0), -58, 34), "tail": curve((0, 0, 0, 0), (0.22, 58, 0, 0), (0.8, 58, 0, 0), (1.0, 0, 0, 0)), "tail_tip": {"scale": scl({0: (1, 1, 1), 0.22: (1.35, 1.35, 1.2), 0.8: (1.35, 1.35, 1.2), 1.0: (1, 1, 1)})}})
    # умывается: сидит на трёх лапах, лижет правую и проводит ею по морде
    SIT = {"body": (-3.2, 1.0), "pitch": -31, "fr": (1.2, 0, 0), "fl": (1.2, 0, 0), "hr": (-3.0, 0, -52, 3), "hl": (-3.0, 0, -52, 3)}

    def wash(t):
        P = B((0, {}), (0.45, SIT), (2.3, SIT), (2.8, {}))(t)
        k = ease(t, 0.7, 2.1, 2.6) if t > 0.25 else 0.0
        u = max(0.0, min(1.0, (t - 0.7) / 1.4)) * 3
        rub = math.sin(2 * math.pi * u)
        P["sf"] = 1 - 2 * k
        P["fr"] = (1.2 * ease(t, 0.45, 2.3, 2.8) - 3.4 * k, (10.6 + 1.6 * rub) * k, (56 + 16 * rub) * k, -10 * k)
        return P
    a["groom"] = Q.play(2.8, wash, n=56, bones={"neck": curve((0, 0, 0, 0), (0.45, 18, 0, 0), (0.75, 34, -10, 0), (2.1, 34, -10, 0), (2.4, 18, 0, 0), (2.8, 0, 0, 0)), "skull": {"rotation": lin(seq((0, 0, 0, 0), (0.45, 6, 0, 0), *((round(0.72 + 0.117 * k, 2), 14 + (7 if k % 2 else -5), 0, -12 if k % 4 < 2 else -4) for k in range(12)), (2.3, 6, 0, 0), (2.8, 0, 0, 0)))},
                                                "jaw": curve((0, 0, 0, 0), (0.8, 10, 0, 0), (2.0, 10, 0, 0), (2.8, 0, 0, 0)), "tongue": {"rotation": lin(seq((0, 0, 0, 0), *((round(0.75 + 0.117 * k, 2), 14 if k % 2 else -4, 0, 0) for k in range(12)), (2.3, 0, 0, 0), (2.8, 0, 0, 0)))}, **ears(2.8, (1.2, "r", -10, 22), (1.9, "r", -10, 22)), "tail": curve((0, 0, 0, 0), (0.45, 34, 26, 0), (1.4, 34, 40, 0), (2.3, 34, 26, 0), (2.8, 0, 0, 0))})
    # крадётся: брюхо у земли, лопатки ходят, лапа зависает; в конце виляет крупом

    def creep(t):
        k = ease(t, 0.4, 2.0, 2.4)
        u = t / 1.2
        P = {"body": (-3.3 * k, 0.5 * math.sin(2 * math.pi * u) * k), "pitch": 2 * k, "roll": (2.0 * math.sin(2 * math.pi * u) + (3 * math.sin(2 * math.pi * 4 * t) if t > 1.45 else 0)) * k}
        for i, s in enumerate(("fr", "hl", "fl", "hr")):
            q = (u - 0.25 * i) % 1.0
            lift = math.sin(math.pi * min(1, q / 0.3)) if q < 0.3 else 0.0
            P[s] = ((-1.6 + 3.2 * (q - 0.3) / 0.7 if q >= 0.3 else 1.6 - 3.2 * q / 0.3) * k, 1.7 * lift * k, 34 * lift * k)
        return P
    a["stalk"] = Q.play(2.4, creep, n=48, bones={"neck": curve((0, 0, 0, 0), (0.4, 9, 0, 0), (2.0, 9, 0, 0), (2.4, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.4, -11, 0, 0), (1.0, -11, 5, 0), (1.6, -11, -5, 0), (2.0, -11, 0, 0), (2.4, 0, 0, 0)), **ears_hold((0.4, 2.0, 2.4), 14, -8), "tail": {"rotation": lin(seq((0, 0, 0, 0), (0.4, 16, 0, 0), *((round(0.5 + 0.15 * k, 2), 16, 16 if k % 2 else -16, 0) for k in range(11)), (2.4, 0, 0, 0)))}})
    # потягивается: передние вперёд, грудь к земле, круп вверх, зевок
    low = {"body": (-2.4, 2.6), "pitch": 19, "fr": (-3.6, 0, 0, 1), "fl": (-3.0, 0, 0, 1), "hr": (0.6, 0, 0), "hl": (0.6, 0, 0)}
    a["stretch"] = Q.play(2.4, B((0, {}), (0.7, low), (1.5, {**low, "body": (-2.7, 3.0), "pitch": 21}), (1.85, {"body": (-0.4, -1.6), "pitch": -2, "fr": (-3.6, 0, 0), "fl": (-3.0, 0, 0), "hr": (0, 0, 20), "hl": (0, 0, 16)}), (2.4, {})), n=30, bones={
        "neck": curve((0, 0, 0, 0), (0.7, -26, 0, 0), (1.5, -30, 0, 0), (2.4, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.8, -8, 0, 0), (1.2, -16, 0, 0), (1.6, -4, 0, 0), (2.4, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.75, 4, 0, 0), (1.1, 46, 0, 0), (1.4, 42, 0, 0), (1.65, 0, 0, 0), (2.4, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.8, 0, 0, 0), (1.15, 22, 0, 0), (1.4, 12, 0, 0), (1.65, 0, 0, 0), (2.4, 0, 0, 0)),
        **ears_hold((0.95, 1.4, 1.8), -30, 26), "tail": curve((0, 0, 0, 0), (0.7, 52, 0, 0), (1.5, 58, 0, 0), (2.4, 0, 0, 0))})
    a["stretch"]["bones"].update(ears_hold((0.95, 1.4, 2.4), -30, 26))
    # точит когти: лапы скребут по очереди

    def knead(t):
        k = ease(t, 0.35, 1.5, 1.9)
        P = {"body": (-1.4 * k, 1.6 * k), "pitch": 6 * k, "sf": 1 - 2 * k}
        for i, s in enumerate(("fr", "fl")):
            u = (t / 0.38 + 0.5 * i) % 1
            z, y = (-4.4 + 3.4 * u / 0.6, 0.0) if u < 0.6 else (-1.0 - 3.4 * (u - 0.6) / 0.4, 1.8 * math.sin(math.pi * (u - 0.6) / 0.4))
            P[s] = (z * k, y * k, (10 if y == 0 else 30) * k)
        return P
    a["knead"] = Q.play(1.9, knead, n=50, bones={"neck": curve((0, 0, 0, 0), (0.35, 6, 0, 0), (1.5, 6, 0, 0), (1.9, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.35, 4, 0, 6), (0.95, 4, 0, -6), (1.5, 4, 0, 6), (1.9, 0, 0, 0)), **ears_hold((0.35, 1.5, 1.9), -14, 16), "tail": {"rotation": lin(osc(1.9, (0, 24, 0), base=(12, 0, 0), cycles=3))}})
    # трогает лапкой: приглядывается к земле и трижды шлёпает

    def tap(t):
        k = ease(t, 0.35, 1.7, 2.1)
        hit = sum(math.sin(math.pi * (t - q) / 0.26) for q in (0.55, 0.95, 1.3) if q < t < q + 0.26)
        return {"body": (-1.0 * k, 0.8 * k), "pitch": 3 * k, "sf": 1 - 2 * k, "fr": (-3.6 * k, (0.5 + 4.2 * max(0, hit)) * k, (14 + 26 * max(0, hit)) * k, -4 * k)}
    a["tap"] = Q.play(2.1, tap, n=52, bones={"neck": curve((0, 0, 0, 0), (0.35, 20, 5, 0), (1.7, 22, 5, 0), (2.1, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.4, 6, 0, 12), (0.85, 6, 0, 12), (0.95, 6, 0, -10), (1.7, 6, 0, -10), (2.1, 0, 0, 0)), **ears_hold((0.3, 1.7, 2.1), 18, -8), "tail": {"rotation": lin(osc(2.1, (0, 20, 0), base=(6, 0, 0), cycles=4))}})
    settle(Q, a, "sit", SIT, 0.5, 6.0, lambda q: 0.14 * math.sin(2 * math.pi * q / 3), {
        "neck": curve((0, 0, 0, 0), (0.5, 22, 0, 0)), "skull": curve((0, 0, 0, 0), (0.5, 8, 0, 0)), "tail": curve((0, 0, 0, 0), (0.5, 34, 30, 0))}, {
        "neck": curve((0, 22, 0, 0), (1.0, 20, 20, 0), (2.4, 20, 22, 0), (3.0, 24, 0, 0), (4.4, 22, -20, 0), (5.4, 22, -18, 0), (6.0, 22, 0, 0)), "skull": curve((0, 8, 0, 0), (1.6, 8, 0, 6), (3.0, 10, 0, 12), (3.9, 10, 0, 12), (4.6, 8, 0, -4), (6.0, 8, 0, 0)), **ears(6.0, (1.3, "r", 4, 20), (3.2, "l", 4, 22), (5.0, "b", -14, 12)),
        "tail": {"rotation": lin(osc(6.0, (3, 14, 0), base=(34, 30, 0), cycles=3))}, "tail_tip": {"rotation": lin(osc(6.0, (0, 16, 0), cycles=3, phase=-0.12))}})
    a["hurt"] = Q.play(0.3, B((0, {}), (0.1, {"body": (-1.2, 1.4), "pitch": -5, "roll": 4}), (0.3, {})), n=9, bones={"neck": curve((0, 0, 0, 0), (0.1, -14, 10, 0), (0.3, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.1, 24, 0, 0), (0.3, 0, 0, 0)), **flat(0.07, 0.18, 0.3)})
    a["death"] = fall_over(1.0, ("leg_f", "shin_f", "paw_f", "leg_b", "shin_b", "paw_b"), 3.5, 4.2, {"neck": curve((0, 0, 0, 0), (0.3, -16, 0, 0), (0.75, 8, 0, 0), (1.0, 10, 6, 4)), "skull": curve((0, 0, 0, 0), (0.75, 8, 0, 0), (1.0, 6, 4, 8)), "jaw": curve((0, 0, 0, 0), (0.3, 22, 0, 0), (1.0, 12, 0, 0)), **ears_hold((0.2, 1.0, 1.0), -30, 20), "tail": curve((0, 0, 0, 0), (0.4, 24, 0, 0), (1.0, -14, 10, 0))})
    return a


# --- инеевый олень ---
STAG_Q = Quad((15.5, 0), ((13.4, -7.0), (7.0, -7.0), (2.7, -7.0), (0.05, -8.5)), ((15.4, 6.6), (11.4, 5.6), (7.9, 8.5), (2.5, 7.7), (0.05, 6.2)), x=3.0, sf=-1, hind="b", lean=4.5)


def frost_deer(a):
    """Инеевый олень (п. 4.160): копыта стоят на земле, запястья гнутся вперёд; таран — разбег из роющего копыта, встаёт на
    дыбы, трубит с раскрытой пастью, ложится, подогнув ноги."""
    Q, B, L0 = STAG_Q, blend_poses, (0, {})
    a["ambient"] = anim(3.0, {"pendant": a["ambient"]["bones"]["pendant"]}, True)
    chew = lambda t0, n, k=7: tuple(q for i in range(n) for q in ((round(t0 + 0.32 * i, 2), 0, 0, 0), (round(t0 + 0.12 + 0.32 * i, 2), k, 2.5, 0), (round(t0 + 0.22 + 0.32 * i, 2), k * 0.6, -2.5, 0)))
    flick = lambda L, *ts: {"rotation": rot(seq((0, 0, 0, 0), *(q for t in ts for q in ((t, 0, 0, 0), (round(t + 0.08, 2), 46, 0, 0), (round(t + 0.2, 2), 10, 0, 0), (round(t + 0.3, 2), 40, 0, 0), (round(t + 0.48, 2), 0, 0, 0))), (L, 0, 0, 0)))}
    a["idle"] = Q.play(6.0, lambda t: {"body": (-0.3 + 0.16 * math.sin(2 * math.pi * t / 3), 0.12 * math.sin(2 * math.pi * t / 6)), "pitch": 0.5 * math.sin(2 * math.pi * (t / 3 + 0.2)), "roll": 0.8 * math.sin(2 * math.pi * t / 6), "hl": (-0.9, 0, 12)}, n=24, loop=True, bones={
        "neck": curve((0, 0, 0, 0), (0.9, -3, 12, 0), (2.1, -2, 14, 0), (2.8, 3, 0, 0), (3.7, -4, -14, 0), (5.0, -2, -12, 0), (6.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (1.3, 3, 5, 4), (2.6, 0, 0, 0), (4.0, 2, -5, -4), (6.0, 0, 0, 0)),
        "jaw": curve((0, 0, 0, 0), *chew(2.9, 5), (4.6, 0, 0, 0), (6.0, 0, 0, 0)), **ears(6.0, (0.7, "r", 8, 26), (1.6, "l", 8, 24), (3.6, "b", -10, 16), (5.1, "r", 8, 26)), "tail": flick(6.0, 1.9, 4.7)})
    a["walk"] = Q.walk(0.72, 11.5, 2.6, duty=0.6, bob=0.3, roll=1.3, pitch=0.8, low=0.75, bones={
        "neck": {"rotation": lin(osc(0.72, (3.4, 0, 0), base=(3, 0, 0), phase=0.3, cycles=2))}, "skull": {"rotation": lin(osc(0.72, (3.0, 0, 0), base=(-3, 0, 0), phase=0.8, cycles=2))}, "ear_r": {"rotation": lin(osc(0.72, (3, 0, 5), cycles=2, phase=0.5))}, "ear_l": {"rotation": lin(osc(0.72, (3, 0, -5), cycles=2, phase=0.5))}, "tail": {"rotation": lin(osc(0.72, (6, 8, 0), base=(4, 0, 0)))}})
    a["run"] = Q.run(0.52, 13.0, 5.0, 3.6, duty=0.35, rock=5.5, low=0.9, reach=1.5, curl=74, bones={
        "neck": {"rotation": lin(osc(0.52, (7, 0, 0), base=(12, 0, 0), phase=0.1))}, "skull": {"rotation": lin(osc(0.52, (6, 0, 0), base=(-8, 0, 0), phase=0.55))}, "jaw": {"rotation": lin(osc(0.52, (3, 0, 0), base=(5, 0, 0), phase=0.3))},
        "ear_r": {"rotation": lin(osc(0.52, (6, 0, 3), base=(-16, 0, 8), phase=0.3))}, "ear_l": {"rotation": lin(osc(0.52, (6, 0, -3), base=(-16, 0, -8), phase=0.3))}, "tail": {"rotation": lin(osc(0.52, (14, 0, 0), base=(44, 0, 0), phase=0.2))}})
    # иней (сервер — выдох с 0.6 по 1.4 с): вдох — грудь вверх, шея назад; выдох — упёрся передними и ведёт мордой
    brace = {"body": (-1.4, 0.8), "pitch": 3, "fr": (-3.0, 0, -4, 1.5), "fl": (-2.2, 0, -4, 1.5)}
    a["breath"] = Q.play(1.8, B(L0, (0.45, {"body": (-0.4, 1.4), "pitch": -5}), (0.6, brace), (1.0, {**brace, "roll": 1.5}), (1.4, {**brace, "roll": -1.5}), (1.8, {})), n=27, bones={
        "neck": curve((0, 0, 0, 0), (0.45, -24, 0, 0), (0.6, 24, 0, 0), (1.0, 26, -13, 0), (1.4, 26, 13, 0), (1.8, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.45, 10, 0, 0), (0.6, -28, 0, 0), (1.0, -28, -6, 0), (1.4, -28, 6, 0), (1.8, 0, 0, 0)),
        "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.45, 6, 0, 0), (0.6, 26, 0, 0), *((round(0.64 + 0.06 * k, 2), 25 if k % 2 else 29, 0, 0) for k in range(13)), (1.5, 6, 0, 0), (1.8, 0, 0, 0)))}, **ears_hold((0.5, 1.4, 1.8), -24, 16), "tail": curve((0, 0, 0, 0), (0.6, 50, 0, 0), (1.4, 50, 0, 0), (1.8, 0, 0, 0))})

    # таран (0.6 с — роет копытом с опущенными рогами, потом 0.7 с разбега галопом)
    def ram(t):
        k = ease(t, 0.3, 1.18, 1.3)
        if t < 0.6:
            u = max(0.0, t - 0.1) / 0.25
            q = u % 1
            z, y, p = (-4.0 + 7.0 * (q - 0.45) / 0.55, 0.0, 6) if q >= 0.45 else (3.0 - 7.0 * q / 0.45, 4.2 * math.sin(math.pi * q / 0.45), 60 * math.sin(math.pi * q / 0.45))
            m = min(1.0, t / 0.12, (0.6 - t) / 0.06)
            return {"body": (-1.2 * k, 1.6 * k), "pitch": 5 * k, "fr": (z * m, y * m, p * m), "fl": (-1.0 * k, 0, 0), "hr": (1.2 * k, 0, 0), "hl": (-0.4 * k, 0, 0)}
        G = Q.run_pose((t - 0.6) / 0.35, 13.0, 4.6, 2.6, duty=0.36, rock=4.5, low=1.4, reach=1.5, curl=70)
        w = min(1.0, (t - 0.6) / 0.06, (1.3 - t) / 0.12)
        G = {n: tuple(v * w for v in q) if isinstance(q, tuple) else q * w for n, q in G.items() if n != "sf"}
        G["pitch"] = G.get("pitch", 0) + 5 * k
        return G
    a["ram"] = Q.play(1.3, ram, n=52, bones={"neck": curve((0, 0, 0, 0), (0.28, 50, 0, 0), (0.55, 52, 5, 0), (0.75, 46, 0, 0), (1.15, 46, 0, 0), (1.3, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.28, 26, 0, 0), (1.15, 26, 0, 0), (1.3, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.7, 0, 0, 0), (0.85, 12, 0, 0), (1.3, 0, 0, 0)),
                                             **ears_hold((0.2, 1.1, 1.3), -30, 14), "tail": curve((0, 0, 0, 0), (0.3, 20, 0, 0), (0.7, 56, 0, 0), (1.15, 50, 0, 0), (1.3, 0, 0, 0))})
    a["charge"] = anim(0.8, {"neck": curve((0, 0, 0, 0), (0.14, 38, 0, 0), (0.6, 36, 0, 0), (0.8, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.14, 24, 0, 0), (0.6, 24, 0, 0), (0.8, 0, 0, 0)), **ears_hold((0.12, 0.6, 0.8), -28, 12)})
    # подброс: рога под низ, рывок всей шеей и плечами вверх
    a["toss"] = Q.play(0.6, B(L0, (0.18, {"body": (-2.4, 0.6), "pitch": 9, "fr": (-1.6, 0, 0), "fl": (-1.0, 0, 0)}), (0.34, {"body": (-0.2, -1.6), "pitch": -10, "fr": (-2.0, 2.6, 34), "fl": (-1.4, 1.8, 30), "hr": (0, 0, 10), "hl": (0, 0, 10)}), (0.44, {"body": (-0.8, -0.8), "pitch": -4, "fr": (-1.6, 0.4, 8), "fl": (-1.0, 0, 0)}), (0.6, {})), n=18, bones={
        "neck": curve((0, 0, 0, 0), (0.18, 48, 0, 0), (0.34, -28, 10, 0), (0.44, -18, -4, 0), (0.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.18, 26, 0, 0), (0.34, -16, 0, -8), (0.6, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.3, 18, 0, 0), (0.6, 0, 0, 0)), **ears_hold((0.12, 0.4, 0.6), -26, 14)})
    # трубит: шея вперёд и вверх, рога легли на спину, пасть дрожит
    a["bugle"] = Q.play(2.4, B(L0, (0.5, {"body": (-0.7, 0.8), "pitch": -4, "fr": (-1.4, 0, 0), "hr": (1.2, 0, 0)}), (1.2, {"body": (-0.4, 0.6), "pitch": -5, "fr": (-1.4, 0, 0), "hr": (1.2, 0, 0)}), (1.9, {"body": (-0.8, 0.8), "pitch": -4, "fr": (-1.4, 0, 0), "hr": (1.2, 0, 0)}), (2.4, {})), n=24, bones={
        "neck": curve((0, 0, 0, 0), (0.25, 10, 0, 0), (0.55, -14, 0, 0), (1.2, -18, 6, 0), (1.9, -14, -5, 0), (2.4, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.25, 8, 0, 0), (0.55, -40, 0, 0), (1.9, -40, 0, 0), (2.4, 0, 0, 0)),
        "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.55, 24, 0, 0), *((round(0.6 + 0.08 * k, 2), 23 + 3 * math.sin(k * 0.5) + (1.4 if k % 2 else -1.4), 0, 0) for k in range(17)), (2.1, 6, 0, 0), (2.4, 0, 0, 0)))}, **ears_hold((0.45, 1.9, 2.4), -26, 18), "tail": curve((0, 0, 0, 0), (0.5, 40, 0, 0), (1.9, 40, 0, 0), (2.4, 0, 0, 0))})

    # бьёт копытом: трижды скребёт снег правой
    def scrape(t):
        k, u = ease(t, 0.25, 1.3, 1.6), max(0.0, t - 0.2) / 0.36
        q = u % 1
        z, y, p = (3.0 - 7.5 * q / 0.42, 5.2 * math.sin(math.pi * q / 0.42), 66 * math.sin(math.pi * q / 0.42)) if q < 0.42 else (-4.5 + 7.5 * (q - 0.42) / 0.58, 0.0, 8)
        m = 0.0 if t < 0.2 or t > 1.28 else 1.0
        return {"body": (-0.8 * k, 1.0 * k), "pitch": 2 * k, "fr": (z * m, y * m, p * m), "fl": (-0.4 * k, 0, 0)}
    a["paw"] = Q.play(1.6, scrape, n=48, bones={"neck": curve((0, 0, 0, 0), (0.35, 26, 0, 0), (0.9, 30, 7, 0), (1.3, 26, 0, 0), (1.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.35, 8, 0, 0), (1.3, 8, 0, 0), (1.6, 0, 0, 0)), **ears(1.6, (0.5, "b", 12, -8), (1.1, "l", 6, 22)), "tail": flick(1.6, 0.6)})
    # отряхивается от инея: волна от рогов к хвосту
    w = lambda t, d, z: (z * math.sin(2 * math.pi * 4.6 * (t - d)) * max(0.0, min(1.0, (t - d - 0.1) / 0.2, (1.1 - t + d) / 0.3)))
    tt, h = [round(0.04 * k, 2) for k in range(36)], lambda t: min(1.0, t / 0.2, (1.4 - t) / 0.3)
    a["shake"] = Q.play(1.4, lambda t: {"body": (-0.9 * h(t), 0), "roll": w(t, 0.14, 4.5), "fr": (0, 0, 0, 1.2 * h(t)), "fl": (0, 0, 0, 1.2 * h(t))}, times=tt, bones={
        "neck": {"rotation": lin({t: (16 * h(t), 0, w(t, 0.05, 12)) for t in tt})}, "skull": {"rotation": lin({t: (4 * h(t), w(t, 0.02, 6), w(t, 0, 13)) for t in tt})}, "ear_r": {"rotation": lin({t: (-8 * h(t), 0, w(t, 0.06, 34)) for t in tt})}, "ear_l": {"rotation": lin({t: (-8 * h(t), 0, w(t, 0.06, 34)) for t in tt})}, "tail": {"rotation": lin({t: (24 * h(t), w(t, 0.24, 26), 0) for t in tt})}})
    # щиплет: ноги врозь, морда в траве, рвёт и жуёт с поднятой головой
    gz = {"body": (-2.6, -0.6), "pitch": 9, "fr": (-3.4, 0, 0, 2.5), "fl": (2.0, 0, 16, 2.5)}
    a["graze"] = Q.play(3.2, B(L0, (0.6, gz), (1.5, {**gz, "body": (-2.8, -1.0)}), (2.05, {}), (3.2, {})), n=32, bones={
        "neck": curve((0, 0, 0, 0), (0.6, 76, 0, 0), (0.85, 80, 8, 0), (1.05, 73, 0, 0), (1.3, 80, -8, 0), (1.5, 74, 0, 0), (2.05, -4, 0, 0), (2.5, -4, 16, 0), (2.9, -3, 14, 0), (3.2, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.6, -4, 0, 0), (0.95, -2, 0, 7), (1.05, -14, 0, 0), (1.35, -2, 0, -7), (1.5, -14, 0, 0), (2.05, 0, 0, 0), (3.2, 0, 0, 0)),
        "jaw": curve((0, 0, 0, 0), (0.6, 12, 0, 0), (0.85, 0, 0, 0), (1.1, 12, 0, 0), (1.3, 0, 0, 0), *chew(2.0, 3, 9), (3.0, 0, 0, 0), (3.2, 0, 0, 0)), **ears(3.2, (0.9, "b", 14, -10), (2.4, "r", 8, 26)), "tail": flick(3.2, 0.7, 2.2)})

    # встаёт на дыбы: передние копыта по очереди бьют воздух, опускается с приседом
    def rear(t):
        k, beat_ = ease(t, 0.5, 1.15, 1.6), 24 * math.sin(2 * math.pi * 2.4 * (t - 0.35))
        P = {"body": (1.6 * k - (2.0 * math.sin(math.pi * max(0.0, min(1.0, t / 0.28))) if t < 0.28 else 1.8 * math.sin(math.pi * max(0.0, min(1.0, (t - 1.5) / 0.4)))), 3.4 * k), "pitch": -46 * k, "hr": (1.4 * k, 0, 0, 0.8 * k), "hl": (-1.0 * k, 0, 0, 0.8 * k)}
        f = max(0.0, min(1.0, (t - 0.16) / 0.22, (1.58 - t) / 0.2))
        for s, m in (("r", 1), ("l", -1)):
            P[f"free_f{s}"] = (f * f * (3 - 2 * f), -26 + m * beat_ * 0.7, 76 - m * beat_, 40, 3)
        return P
    a["rear"] = Q.play(2.0, rear, n=50, bones={"neck": curve((0, 0, 0, 0), (0.2, 14, 0, 0), (0.55, 16, 0, 0), (1.0, 22, 6, 0), (1.5, 8, 0, 0), (2.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.5, 14, 0, 0), (1.1, 12, 0, 0), (2.0, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.5, 18, 0, 0), (1.1, 14, 0, 0), (1.5, 0, 0, 0), (2.0, 0, 0, 0)), **ears_hold((0.3, 1.3, 2.0), -26, 14), "tail": curve((0, 0, 0, 0), (0.5, 48, 0, 0), (1.2, 40, 0, 0), (2.0, 0, 0, 0))})
    # лёжка: сперва на запястья, потом круп; ноги подогнуты, голова высоко, жуёт и дремлет
    LIE = {"body": (-10.3, 0.4), "pitch": 0, "roll": 3, "fr": (2.8, 0.25, 100, 0.6), "fl": (3.4, 0.25, 100, 0.6), "hr": (-5.2, 0.35, -49, 2.0, 0, -50), "hl": (-6.0, 0.35, -46, 1.0, 0, -50)}
    MID = {"body": (-6.8, -0.6), "pitch": 16, "fr": (2.6, 0.3, 92, 0.6), "fl": (3.2, 0.3, 92, 0.6), "hr": (-1.0, 0, 0), "hl": (-1.4, 0, 0)}
    settle(Q, a, "rest", LIE, 1.1, 6.0, lambda q: 0.18 * math.sin(2 * math.pi * q / 3), {
        "neck": curve((0, 0, 0, 0), (0.5, 8, 0, 0), (1.1, -4, 0, 0)), "skull": curve((0, 0, 0, 0), (0.5, 4, 0, 0), (1.1, 0, 0, 0)), "tail": curve((0, 0, 0, 0), (1.1, 6, 0, 0))}, {
        "neck": curve((0, -4, 0, 0), (1.2, -2, 18, 0), (2.6, -2, 20, 0), (3.4, 2, -4, 0), (4.6, 10, -14, 0), (5.3, 12, -12, 0), (6.0, -4, 0, 0)), "skull": curve((0, 0, 0, 0), (1.4, 2, 4, 4), (3.2, 0, 0, 0), (4.7, 12, -4, -4), (5.3, 14, -4, -4), (6.0, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), *chew(1.0, 7), (3.4, 0, 0, 0), (6.0, 0, 0, 0)),
        **ears(6.0, (0.8, "l", 8, 24), (2.9, "r", 8, 26), (5.5, "b", -10, 16)), "tail": curve((0, 6, 0, 0), (2.0, 6, 0, 0), (2.1, 40, 0, 0), (2.25, 8, 0, 0), (2.35, 34, 0, 0), (2.55, 6, 0, 0), (6.0, 6, 0, 0))}, mid=MID)
    a["hurt"] = Q.play(0.3, B(L0, (0.1, {"body": (-1.4, 1.6), "pitch": -5, "roll": 3}), (0.3, {})), n=9, bones={"neck": curve((0, 0, 0, 0), (0.1, -14, 9, 0), (0.3, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.1, 16, 0, 0), (0.3, 0, 0, 0)), **ears_hold((0.07, 0.18, 0.3), -26, 14)})
    a["death"] = fall_over(1.0, ("leg_f", "shin_f", "paw_f", "leg_b", "shin_b", "paw_b"), 4.6, 9.0, {"neck": curve((0, 0, 0, 0), (0.3, -18, 0, 0), (0.75, 8, 0, -14), (1.0, 14, 0, -20)), "skull": curve((0, 0, 0, 0), (0.75, 8, 0, -10), (1.0, 10, 0, -16)), "jaw": curve((0, 0, 0, 0), (0.3, 20, 0, 0), (1.0, 10, 0, 0)), **ears_hold((0.2, 1.0, 1.0), -20, 16), "tail": curve((0, 0, 0, 0), (0.4, 40, 0, 0), (1.0, -8, 10, 0))})
    return a


# --- медовик ---
BRUIN_Q = Quad((13, 4), ((14.0, -8.0), (7.4, -7.4), (2.8, -8.0), (0.3, -11.2)), ((14.2, 8.0), (8.8, 6.8), (3.0, 9.2), (0.3, 4.0)), x=6.3, hind="b")


def honey_bear(a):
    """Медовик (п. 4.160): шаг вразвалку, галоп с подскоком крупа, встаёт на дыбы от задних лап — передние в воздухе свои;
    сидит с сотами в лапах, трётся спиной, озирается стоя; вокруг вечно вьются две пчелы."""
    Q, B, L0 = BRUIN_Q, blend_poses, (0, {})
    bees = {}
    for k, (r0, cyc) in enumerate(((0, 1), (0, 1))):
        bees[f"orbit_{k}"] = {"rotation": lin({0: (0, 0, 0), 4.8: (0, 360, 0)}), "position": pos(osc(4.8, (0, 1.6, 0), phase=0.4 * k, cycles=2 + k), "linear")}
        bees[f"bee_{k}"] = {"rotation": lin(osc(4.8, (8, 10, 14), phase=0.3 * k, cycles=3 + k))}
        for s in "rl":
            m = 1 if s == "r" else -1
            bees[f"bee_{k}_wing_{s}"] = {"rotation": lin({round(4.8 * i / 60, 2): (0, 0, (38 if i % 2 else -16) * m) for i in range(61)})}
    a["ambient"] = anim(4.8, bees, True)
    lick = lambda t0, n, dt=0.24, k=20: tuple(q for i in range(n) for q in ((round(t0 + dt * i, 2), k, 0, 0), (round(t0 + dt * (i + 0.5), 2), 3, 0, 0)))
    a["idle"] = Q.play(5.0, lambda t: {"body": (-0.4 + 0.24 * math.sin(2 * math.pi * t / 2.5), 0.2 * math.sin(2 * math.pi * t / 5)), "pitch": 0.6 * math.sin(2 * math.pi * (t / 2.5 + 0.2)), "roll": 1.2 * math.sin(2 * math.pi * t / 5)}, n=24, loop=True, bones={
        "neck": curve((0, 4, 0, 0), (0.9, 2, 11, 2), (2.0, 6, 9, 0), (2.8, 3, -9, -2), (4.0, 7, -8, 0), (5.0, 4, 0, 0)), "skull": curve((0, -2, 0, 0), (1.2, 0, 4, 5), (2.4, -4, 0, 0), (3.4, 0, -4, -5), (5.0, -2, 0, 0)), "jaw": curve((0, 1, 0, 0), (1.4, 1, 0, 0), (1.6, 12, 0, 0), (1.8, 3, 0, 0), (2.0, 12, 0, 0), (2.3, 1, 0, 0), (5.0, 1, 0, 0)), "tongue": curve((0, 0, 0, 0), (1.5, 0, 0, 0), (1.65, -10, 0, 0), (1.9, 12, 0, 0), (2.3, 0, 0, 0), (5.0, 0, 0, 0)),
        **ears(5.0, (0.7, "r", 4, 20), (2.6, "l", 4, 20), (4.2, "b", -8, 14)), "tail": curve((0, 0, 0, 0), (3.0, 0, 0, 0), (3.12, 0, 18, 0), (3.24, 0, -18, 0), (3.36, 0, 14, 0), (3.5, 0, 0, 0), (5.0, 0, 0, 0))})
    a["walk"] = Q.walk(0.88, 10.5, 2.4, duty=0.6, bob=0.34, roll=3.2, pitch=1.0, low=0.95, bones={
        "neck": {"rotation": lin(osc(0.88, (3.0, 0, 0), base=(9, 0, 0), phase=0.3, cycles=2))}, "skull": {"rotation": lin(osc(0.88, (2.0, 0, -3), base=(-6, 0, 0), phase=0.1))}, "jaw": {"rotation": lin(osc(0.88, (2, 0, 0), base=(4, 0, 0), cycles=2))}, "tail": {"rotation": lin(osc(0.88, (0, 10, 0)))}})
    a["run"] = Q.run(0.58, 12.5, 3.8, 2.2, duty=0.36, rock=8, low=1.1, reach=1.2, curl=60, bones={
        "neck": {"rotation": lin(osc(0.58, (8, 0, 0), base=(6, 0, 0), phase=0.1))}, "skull": {"rotation": lin(osc(0.58, (6, 0, 0), base=(-6, 0, 0), phase=0.55))}, "jaw": {"rotation": lin(osc(0.58, (8, 0, 0), base=(16, 0, 0), phase=0.3))}, "tongue": {"rotation": lin(osc(0.58, (8, 8, 0), base=(4, 0, 0), phase=0.1))},
        "ear_r": {"rotation": lin(osc(0.58, (8, 0, 0), base=(-18, 0, 0), phase=0.3))}, "ear_l": {"rotation": lin(osc(0.58, (8, 0, 0), base=(-18, 0, 0), phase=0.3))}, "tail": {"rotation": lin(osc(0.58, (16, 0, 0), base=(10, 0, 0)))}})
    # стойка на задних: тело от бёдер, ступни на земле; f(лапы) — углы передних относительно тела
    up = lambda pitch, r, l, **kw: {"body": (2.9, 2.2), "pitch": pitch, "hr": (-1.0, 0, 0, 2.0), "hl": (-1.0, 0, 0, 2.0), "free_fr": (1, *r), "free_fl": (1, *l), **kw}
    dip = {"body": (-2.4, 1.6), "pitch": 3}
    big = lambda t0, t1, L: ears_hold((t0, t1, L), -26, 8)
    # рёв на дыбах: лапы вразлёт когтями, голова трясётся
    a["roar"] = Q.play(1.5, B(L0, (0.14, dip), (0.42, up(-58, (-40, -26, 26, 14, 40), (-36, -28, 26, 14, 40))), (0.75, up(-61, (-58, -22, 34, 18, 48), (-52, -24, 34, 18, 48), roll=3)), (1.05, up(-58, (-44, -28, 28, 14, 42), (-42, -30, 28, 14, 42), roll=-3)), (1.32, {"body": (-1.8, -0.6), "pitch": 6}), (1.5, {})), n=36, bones={
        "neck": curve((0, 0, 0, 0), (0.14, 10, 0, 0), (0.42, 26, 0, 0), (0.6, 30, 9, 0), (0.8, 28, -9, 0), (1.0, 30, 6, 0), (1.3, 8, 0, 0), (1.5, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.42, 4, 0, 0), (0.6, 2, 0, 8), (0.8, 2, 0, -8), (1.0, 4, 0, 5), (1.5, 0, 0, 0)),
        "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.2, 6, 0, 0), (0.4, 40, 0, 0), *((round(0.46 + 0.07 * k, 2), 38 if k % 2 else 43, 0, 0) for k in range(9)), (1.12, 30, 0, 0), (1.5, 0, 0, 0)))}, "tongue": curve((0, 0, 0, 0), (0.42, 14, 0, 0), (1.05, 14, 0, 0), (1.5, 0, 0, 0)), **big(0.3, 1.1, 1.5)})
    # лапа с размаху: приподнялся, правая из-за плеча рушится наискось
    a["swipe"] = Q.play(0.6, B(L0, (0.2, {"body": (0.8, 2.0), "pitch": -22, "roll": -4, "free_fr": (1, -84, -24, -20, 22), "fl": (-1.0, 0, 0), "hr": (-0.6, 0, 0, 1), "hl": (-0.6, 0, 0, 1)}), (0.34, {"body": (-1.6, -2.4), "pitch": 6, "roll": 4, "free_fr": (1, -22, -6, 10, -24), "fl": (-1.0, 0, 0), "hr": (0, 0, 14)}), (0.44, {"body": (-1.2, -1.2), "pitch": 4, "free_fr": (0.3, 4, 0, 0, -16), "fr": (-1.0, 0, 0, -4)}), (0.6, {})), n=18, bones={
        "neck": curve((0, 0, 0, 0), (0.2, 8, -14, 0), (0.34, 10, 16, 0), (0.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.2, 4, 0, -8), (0.34, 0, 0, 10), (0.6, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.2, 34, 0, 0), (0.42, 14, 0, 0), (0.6, 0, 0, 0)), **big(0.12, 0.42, 0.6)})
    # ком мёда (бросок на 0.6 с): зачерпнул с загривка, встал, метнул из-за головы
    a["throw"] = Q.play(1.1, B(L0, (0.22, {**dip, "free_fr": (0.6, -20, -20, 0, 6)}), (0.46, up(-50, (-116, -56, -20, 12), (-10, -40, 0, 10), roll=-3)), (0.54, up(-52, (-124, -50, -30, 12), (-6, -40, 0, 10), roll=-4)), (0.64, up(-36, (-30, -8, 24, -6), (-16, -30, 0, 12), roll=4)), (0.9, {"body": (-1.4, -0.8), "pitch": 5, "free_fr": (0.0, 0, 0, 0, 0)}), (1.1, {})), n=33, bones={
        "neck": curve((0, 0, 0, 0), (0.22, 10, 0, 0), (0.5, 22, -12, 0), (0.64, 30, 10, 0), (0.9, 6, 0, 0), (1.1, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.5, 6, 0, -6), (0.64, 0, 0, 6), (1.1, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.46, 16, 0, 0), (0.62, 34, 0, 0), (0.86, 10, 0, 0), (1.1, 0, 0, 0)), **big(0.3, 0.7, 1.1)})

    # набег: встал к улью, три удара по сотам (мёд выеден на 1.2 с), слизывает с лап
    def raid(t):
        P = B(L0, (0.14, dip), (0.5, up(-62, (-50, -34, 0, 8, 14), (-22, -44, 0, 12, 24))), (1.35, up(-62, (-50, -34, 0, 8, 14), (-22, -44, 0, 12, 24))), (1.55, up(-58, (10, -86, 38, 0, -34), (14, -86, 38, 0, -34))), (2.12, up(-56, (8, -84, 38, 0, -34), (12, -84, 38, 0, -34))), (2.36, {"body": (-1.8, -0.4), "pitch": 5}), (2.5, {}))(t)
        for t0 in (0.52, 0.82, 1.12):
            if t0 < t < t0 + 0.3 and "free_fr" in P:
                q = (t - t0) / 0.3
                w, x, b, c, *o = P["free_fr"]
                P["free_fr"] = (w, x - 44 * math.sin(math.pi * min(1, q / 0.5) / 2) * (1 if q < 0.5 else 0) - (44 * (1 - (q - 0.5) / 0.22) if 0.5 <= q < 0.72 else 0) + (16 * math.sin(math.pi * (q - 0.72) / 0.28) if q >= 0.72 else 0), b, c, *o)
        return P
    a["raid"] = Q.play(2.5, raid, n=75, bones={"neck": curve((0, 0, 0, 0), (0.5, 20, 0, 0), (1.3, 24, 6, 0), (1.55, 44, 0, 0), (2.1, 42, 0, 0), (2.5, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.5, 0, 0, 0), (1.55, 14, 0, 6), (1.85, 14, 0, -6), (2.1, 14, 0, 4), (2.5, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.7, 10, 0, 0), (1.4, 8, 0, 0), *lick(1.55, 3, 0.2, 22), (2.2, 0, 0, 0), (2.5, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (1.5, 0, 0, 0), *lick(1.55, 3, 0.2, 14), (2.2, 0, 0, 0), (2.5, 0, 0, 0)), **ears(2.5, (0.9, "r", 0, 20), (1.7, "b", -10, 10))})
    # лакомится: плюхнулся на зад, соты в лапах у морды, облизывается
    SIT = {"body": (-3.6, 2.6), "pitch": -44, "hr": (-6.0, 3.6, -52, 5.0), "hl": (-6.0, 3.6, -52, 5.0)}
    eat = lambda k: {**SIT, "roll": 2 * k, "free_fr": (1, 12 + 3 * k, -84, 40, 0, -34), "free_fl": (1, 12 - 3 * k, -84, 40, 0, -34)}
    a["feast"] = Q.play(2.5, B(L0, (0.18, {"body": (-1.2, 2.0), "pitch": -10, "hr": (-1.6, 0.6, -10, 1), "hl": (-1.6, 0.6, -10, 1)}), (0.46, eat(0)), (0.9, eat(1)), (1.4, eat(-1)), (1.9, eat(1)), (2.1, eat(0)), (2.34, {"body": (-1.4, 1.0), "pitch": -8, "hr": (-1.6, 0.6, -10, 1), "hl": (-1.6, 0.6, -10, 1)}), (2.5, {})), n=60, bones={
        "neck": curve((0, 0, 0, 0), (0.46, 34, 0, 0), (0.9, 38, 5, 0), (1.4, 36, -5, 0), (2.1, 34, 0, 0), (2.5, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.46, 10, 0, 0), (0.9, 14, 0, 8), (1.4, 14, 0, -8), (2.1, 10, 0, 0), (2.5, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.46, 0, 0, 0), *lick(0.55, 6, 0.25), (2.15, 0, 0, 0), (2.5, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.46, 0, 0, 0), *lick(0.55, 6, 0.25, 12), (2.15, 0, 0, 0), (2.5, 0, 0, 0)), **ears(2.5, (0.8, "r", 0, 18), (1.6, "l", 0, 18))})

    # чешет бок задней лапой, привалившись
    def scratch(t):
        k = ease(t, 0.35, 1.6, 2.0)
        P = {"body": (-2.6 * k, 1.8 * k), "pitch": -14 * k, "roll": 7 * k, "hl": (-2.4 * k, 0, -20 * k, 2 * k)}
        q = ease(t, 0.45, 1.5, 1.85) if t > 0.12 else 0.0
        P["hr"] = (-8.0 * q, (8.0 + 1.4 * math.sin(2 * math.pi * 4.5 * t)) * q, (24 - 8 * math.sin(2 * math.pi * 4.5 * t)) * q, 3.0 * q)
        return P
    a["scratch"] = Q.play(2.0, scratch, n=60, bones={"neck": curve((0, 0, 0, 0), (0.35, 14, 20, -12), (1.6, 14, 20, -12), (2.0, 0, 0, 0)), "skull": {"rotation": lin(seq((0, 0, 0, 0), (0.35, 0, 6, -12), *((round(0.45 + 0.11 * k, 2), 2 if k % 2 else -2, 6, -10 if k % 2 else -14) for k in range(11)), (1.65, 0, 6, -10), (2.0, 0, 0, 0)))}, "jaw": curve((0, 0, 0, 0), (0.5, 14, 0, 0), (1.5, 12, 0, 0), (2.0, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.6, 10, 8, 0), (1.5, 10, 8, 0), (2.0, 0, 0, 0))})
    # принюхивается: нос по дуге, шаг лапой
    sn = {"body": (-1.4, -1.0), "pitch": 4, "fr": (-2.6, 0, 0)}
    a["sniff"] = Q.play(1.8, B(L0, (0.2, {"body": (-0.8, -0.4), "pitch": 2, "sf": -1, "fr": (-1.4, 1.4, 24)}), (0.4, sn), (1.3, {**sn, "body": (-1.6, -1.2)}), (1.55, {"body": (-0.6, -0.4), "pitch": 1, "sf": -1, "fr": (-1.2, 1.2, 20)}), (1.8, {})), n=24, bones={
        "neck": curve((0, 0, 0, 0), (0.4, 24, -14, 0), (0.85, 27, 12, 0), (1.3, 20, -6, 0), (1.8, 0, 0, 0)), "skull": {"rotation": lin(seq((0, 0, 0, 0), (0.4, -10, 0, 0), *((round(0.46 + 0.08 * k, 2), -7 if k % 2 else -13, 0, 0) for k in range(10)), (1.35, -8, 0, 0), (1.8, 0, 0, 0)))}, "jaw": curve((0, 0, 0, 0), (0.5, 7, 0, 0), (0.7, 0, 0, 0), (1.0, 7, 0, 0), (1.2, 0, 0, 0), (1.8, 0, 0, 0)), **ears(1.8, (0.6, "b", 12, 0), (1.2, "l", 6, 18))})
    # трётся спиной о дерево: стоит на задних, приседает и поднимается, глаза к небу

    def rub(t):
        P = B(L0, (0.2, dip), (0.6, up(-68, (22, -40, 10, 6), (22, -40, 10, 6))), (2.4, up(-68, (22, -40, 10, 6), (22, -40, 10, 6))), (2.75, {"body": (-1.6, 0), "pitch": 4}), (3.0, {}))(t)
        k = ease(t, 0.75, 2.2, 2.4) if t > 0.6 else 0.0
        y, z = P.get("body", (0, 0))
        P["body"] = (y - 1.4 * k * (1 - math.cos(2 * math.pi * (t - 0.6) / 0.6)), z)
        P["roll"] = P.get("roll", 0) + 6 * k * math.sin(2 * math.pi * (t - 0.6) / 1.2)
        return P
    a["rub"] = Q.play(3.0, rub, n=60, bones={"neck": curve((0, 0, 0, 0), (0.6, 14, 0, 0), (1.2, 8, 0, 14), (1.8, 8, 0, -14), (2.4, 14, 0, 0), (3.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.6, -4, 0, 0), (1.2, -10, 0, 8), (1.8, -10, 0, -8), (2.4, 0, 0, 0), (3.0, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.8, 16, 0, 0), (2.2, 16, 0, 0), (3.0, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.9, 10, 10, 0), (2.2, 10, -10, 0), (3.0, 0, 0, 0)), **ears(3.0, (1.0, "b", -14, 14), (1.7, "b", -14, 14))})
    # озирается стоя: поднялся столбиком, лапы на груди, голова влево-вправо
    a["lookout"] = Q.play(3.0, B(L0, (0.2, dip), (0.62, up(-70, (36, -70, 44, 0, -20), (36, -70, 44, 0, -20))), (1.4, up(-71, (34, -74, 44, 0, -20), (36, -68, 44, 0, -20), roll=2)), (2.3, up(-70, (36, -68, 44, 0, -20), (34, -74, 44, 0, -20), roll=-2)), (2.72, {"body": (-1.8, 0), "pitch": 4}), (3.0, {})), n=45, bones={
        "neck": curve((0, 0, 0, 0), (0.62, 40, 0, 0), (0.95, 38, 26, 0), (1.45, 38, 28, 0), (1.8, 40, -24, 0), (2.25, 38, -26, 0), (2.7, 8, 0, 0), (3.0, 0, 0, 0)), "skull": {"rotation": lin(seq((0, 0, 0, 0), (0.62, 12, 0, 0), *((round(0.7 + 0.1 * k, 2), 14 if k % 2 else 8, 0, 0) for k in range(16)), (2.4, 10, 0, 0), (3.0, 0, 0, 0)))}, **ears(3.0, (0.9, "r", 0, 20), (1.7, "l", 0, 20), (2.2, "b", -8, 12))})
    # отряхивается: волна от носа к хвосту, шкура ходит
    w = lambda t, d, z: (z * math.sin(2 * math.pi * 4.4 * (t - d)) * max(0.0, min(1.0, (t - d - 0.1) / 0.2, (1.3 - t + d) / 0.3)))
    tt, h = [round(0.04 * k, 2) for k in range(43)], lambda t: min(1.0, t / 0.2, (1.68 - t) / 0.3)
    a["shake"] = Q.play(1.68, lambda t: {"body": (-1.4 * h(t), 0), "roll": w(t, 0.12, 7), "fr": (0, 0, 0, 1.0 * h(t)), "fl": (0, 0, 0, 1.0 * h(t))}, times=tt, bones={
        "neck": {"rotation": lin({t: (10 * h(t), 0, w(t, 0.05, 13)) for t in tt})}, "skull": {"rotation": lin({t: (0, w(t, 0.02, 6), w(t, 0, 16)) for t in tt})}, "jaw": curve((0, 0, 0, 0), (0.3, 12, 0, 0), (1.2, 10, 0, 0), (1.68, 0, 0, 0)), "tongue": {"rotation": lin({t: (6 * h(t), w(t, 0.04, 20), 0) for t in tt})},
        "ear_r": {"rotation": lin({t: (0, 0, w(t, 0.06, 24)) for t in tt})}, "ear_l": {"rotation": lin({t: (0, 0, w(t, 0.06, 24)) for t in tt})}, "tail": {"rotation": lin({t: (0, w(t, 0.26, 26), 0) for t in tt})}, **{f"comb_{k}": {"rotation": lin({t: (0, 0, w(t, 0.14 + 0.03 * k, 5)) for t in tt})} for k in range(5)}})
    a["hurt"] = Q.play(0.35, B(L0, (0.1, {"body": (-1.4, 1.4), "pitch": -5, "roll": 4}), (0.35, {})), n=10, bones={"neck": curve((0, 0, 0, 0), (0.1, -10, 10, 0), (0.35, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.1, 28, 0, 0), (0.35, 0, 0, 0)), **big(0.08, 0.2, 0.35)})
    a["death"] = fall_over(1.0, ("leg_f", "shin_f", "paw_f", "leg_b", "shin_b", "paw_b"), 9.4, 8.0, {"neck": curve((0, 0, 0, 0), (0.3, -14, 0, 0), (0.75, 10, 0, 0), (1.0, 12, 0, 10)), "skull": curve((0, 0, 0, 0), (0.75, 8, 0, 0), (1.0, 6, 0, 12)), "jaw": curve((0, 0, 0, 0), (0.3, 34, 0, 0), (1.0, 20, 0, 0)), "tongue": curve((0, 0, 0, 0), (0.7, 0, 0, 0), (1.0, 8, 22, 0)), **big(0.2, 1.0, 1.0)})
    return a


# ---------- конец п. 4.160 ----------


# ---------- п. 4.161: движения последних существ ----------


class QuadT(Quad):
    """Скелет, у которого кость тела зовётся torso."""
    def play(self, *args, **kw):
        a = super().play(*args, **kw)
        b = a["bones"]
        b["torso"] = {**b.pop("body"), **b.pop("torso", {})}
        return a


# --- мохоспин ---
MOSS_Q = QuadT((13.4, 0), ((13.6, -7.2), (7.4, -6.8), (2.8, -7.2), (0.3, -9.6)), ((13.8, 7.4), (8.4, 6.2), (3.0, 8.0), (0.3, 4.9)), x=6.0, hind="b")
TRUNK = ("trunk1", "trunk2", "trunk3")


def trunk(*frames):
    """Хобот: (t, угол звена 1, 2, 3[, вбок]) → три дорожки."""
    return {b: {"rotation": rot(seq(*((f[0], f[1 + i], 0, (f[4] if len(f) > 4 else 0) * (1, 1.2, 1.4)[i]) for f in frames)))} for i, b in enumerate(TRUNK)}


def big_ears(*frames):
    """Уши-листья вместе: (t, назад/вперёд, вверх) — z > 0 опускает."""
    return {f"ear_{s}": {"rotation": rot(seq(*((t, 0, y * m, z * m) for t, y, z in frames)))} for s, m in (("r", 1), ("l", -1))}


def garden_sway(L, times, k=1.0):
    """Сад на спине отзывается на толчки тела: просел, подпрыгнул, качнулся; шляпки грибов кивают."""
    b = {"garden": {"position": pos(seq((0, 0, 0, 0), *(q for t in times for q in ((t, 0, 0, 0), (t + 0.05, 0, 0.35 * k, 0), (t + 0.16, 0, -0.75 * k, 0), (t + 0.3, 0, 0.12 * k, 0), (t + 0.38, 0, 0, 0))), (L, 0, 0, 0)))}}
    for i, n in enumerate(("shroom_1", "shroom_2", "shroom_3", "sapling")):
        m = 1 if i % 2 else -1
        b[n] = {"rotation": rot(seq((0, 0, 0, 0), *(q for t in times for q in ((t, 0, 0, 0), (t + 0.08, 9 * k, 0, 7 * m * k), (t + 0.22, -8 * k, 0, -6 * m * k), (t + 0.36, 3 * k, 0, 2 * m * k))), (L, 0, 0, 0)))}
    return b


def moss_giant(a):
    """Мохоспин (п. 4.161): тяжёлый шаг столбами-ногами, хобот из трёх звеньев живёт сам, сад на спине отзывается на каждый
    удар ноги; пасётся, трубит, садится на круп, топает, осыпает себя пыльцой."""
    Q, B, L0 = MOSS_Q, blend_poses, (0, {})
    a["ambient"] = anim(6.0, {
        **{f"fern_{s}{k}": {"rotation": lin(osc(6.0, (3.5, 2.0 * m, 2.5 * m), base=(0, 0, 0), phase=0.13 * k + (0 if s == "r" else 0.4), cycles=2))} for s, m in (("r", 1), ("l", -1)) for k in range(3)},
        **{f"shroom_{k}": {"scale": scl({0: (1, 1, 1), 1.5: (1.015, 0.985, 1.015), 3.0: (1, 1, 1), 4.5: (1.012, 0.988, 1.012), 6.0: (1, 1, 1)}), "rotation": lin(osc(6.0, (1.6, 0, 1.4), phase=0.2 * k))} for k in (1, 2, 3)},
        "sapling": {"rotation": lin(osc(6.0, (1.4, 0, 1.8), phase=0.3))},
        "tail1": {"rotation": lin(osc(6.0, (2, 10, 0), cycles=3))}, "tail2": {"rotation": lin(osc(6.0, (3, 14, 5), phase=0.88, cycles=3))}}, True)
    a["idle"] = Q.play(6.0, lambda t: {"body": (-0.3 + 0.2 * math.sin(2 * math.pi * t / 3), 0.12 * math.sin(2 * math.pi * t / 6)), "pitch": 0.5 * math.sin(2 * math.pi * (t / 3 + 0.2)), "roll": 0.9 * math.sin(2 * math.pi * t / 6)}, n=24, loop=True, bones={
        "neck": curve((0, 2, 0, 0), (1.2, 0, 9, 2), (2.6, 4, 8, 0), (3.6, 1, -8, -2), (5.0, 4, -6, 0), (6.0, 2, 0, 0)), "skull": curve((0, 0, 0, 0), (1.5, 2, 3, 4), (3.1, -2, 0, 0), (4.3, 2, -3, -4), (6.0, 0, 0, 0)),
        "jaw": curve((0, 0, 0, 0), (2.2, 0, 0, 0), (2.5, 7, 0, 2), (2.8, 1, 0, 0), (3.1, 7, 0, -2), (3.4, 1, 0, 0), (3.7, 6, 0, 2), (4.0, 0, 0, 0), (6.0, 0, 0, 0)),
        **trunk((0, 6, 6, -16), (1.1, 9, 10, 6, 5), (2.2, 2, -6, -34, 2), (3.2, 8, 10, 4, -5), (4.4, 0, -10, -42, -3), (5.2, 7, 8, -8, 1), (6.0, 6, 6, -16)),
        **big_ears((0, 0, 0), (0.9, 14, -6), (1.4, -4, 4), (2.6, 0, 0), (3.8, 0, 0), (4.1, 18, -8), (4.5, -5, 5), (4.8, 10, -3), (5.3, 0, 0), (6.0, 0, 0))})
    a["walk"] = Q.walk(1.2, 11.5, 2.2, duty=0.66, bob=0.3, roll=2.0, pitch=0.8, low=0.75, bones={
        "neck": {"rotation": lin(osc(1.2, (2.4, 0, 0), base=(4, 0, 0), phase=0.25, cycles=2))}, "skull": {"rotation": lin(osc(1.2, (1.6, 0, 2.0), base=(-3, 0, 0), phase=0.1))},
        "trunk1": {"rotation": lin(osc(1.2, (5, 0, 6), base=(8, 0, 0), phase=0.1))}, "trunk2": {"rotation": lin(osc(1.2, (7, 0, 8), base=(8, 0, 0), phase=0.98))}, "trunk3": {"rotation": lin(osc(1.2, (9, 0, 10), base=(-14, 0, 0), phase=0.86))},
        "ear_r": {"rotation": lin(osc(1.2, (0, 7, 5), phase=0.3, cycles=2))}, "ear_l": {"rotation": lin(osc(1.2, (0, -7, -5), phase=0.3, cycles=2))}, "garden": {"position": pos(osc(1.2, (0, 0.22, 0), phase=0.6, cycles=2), "linear"), "rotation": lin(osc(1.2, (0, 0, 1.2), phase=0.8))},
        "shroom_1": {"rotation": lin(osc(1.2, (5, 0, 4), phase=0.7, cycles=2))}, "shroom_2": {"rotation": lin(osc(1.2, (4, 0, -5), phase=0.6, cycles=2))}, "sapling": {"rotation": lin(osc(1.2, (3, 0, 3), phase=0.7, cycles=2))}})
    # убегает: тяжёлый скок, уши парусом, хобот вперёд
    a["run"] = Q.run(0.72, 13.5, 3.4, 1.5, duty=0.42, rock=5, low=0.9, reach=0.6, curl=52, bones={
        "neck": {"rotation": lin(osc(0.72, (5, 0, 0), base=(-3, 0, 0), phase=0.1))}, "skull": {"rotation": lin(osc(0.72, (4, 0, 0), base=(-4, 0, 0), phase=0.55))}, "jaw": {"rotation": lin(osc(0.72, (4, 0, 0), base=(12, 0, 0), phase=0.3))},
        "trunk1": {"rotation": lin(osc(0.72, (9, 0, 4), base=(-34, 0, 0), phase=0.1))}, "trunk2": {"rotation": lin(osc(0.72, (12, 0, 5), base=(-22, 0, 0), phase=0.95))}, "trunk3": {"rotation": lin(osc(0.72, (14, 0, 6), base=(-14, 0, 0), phase=0.82))},
        "ear_r": {"rotation": lin(osc(0.72, (0, 8, 22), base=(0, -18, -4), phase=0.2))}, "ear_l": {"rotation": lin(osc(0.72, (0, -8, -22), base=(0, 18, 4), phase=0.2))}, "garden": {"position": pos(osc(0.72, (0, 0.5, 0), phase=0.55), "linear"), "rotation": lin(osc(0.72, (2.4, 0, 0), phase=0.6))},
        "shroom_1": {"rotation": lin(osc(0.72, (11, 0, 6), phase=0.7))}, "shroom_2": {"rotation": lin(osc(0.72, (10, 0, -7), phase=0.65))}, "sapling": {"rotation": lin(osc(0.72, (8, 0, 0), phase=0.7))}, "tail1": {"rotation": lin(osc(0.72, (12, 0, 0), base=(24, 0, 0)))}})
    # пасётся: хобот обвил пучок мха, рванул, отправил в рот; уши отгоняют мошку
    a["graze"] = Q.play(2.0, B(L0, (0.36, {"body": (-0.9, -0.6), "pitch": 4, "fl": (-0.8, 0, 0)}), (1.6, {"body": (-0.9, -0.6), "pitch": 4, "fl": (-0.8, 0, 0)}), (2.0, {})), n=20, bones={
        "neck": curve((0, 0, 0, 0), (0.36, 25, 0, 0), (0.62, 27, 0, 0), (0.72, 20, 5, 3), (1.05, 20, 0, 0), (1.3, 27, 0, 0), (1.42, 18, -5, -3), (1.65, 18, 0, 0), (2.0, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.36, 9, 0, 0), (1.6, 9, 0, 0), (2.0, 0, 0, 0)),
        **trunk((0, 0, 0, 0), (0.3, -10, -6, 6), (0.5, 4, 22, 58), (0.66, 4, 26, 74), (0.74, -12, 20, 74, 6), (0.96, 26, 62, 78), (1.12, 24, 54, 60), (1.28, 4, 20, 52), (1.36, 4, 26, 74), (1.46, -12, 20, 74, -6), (1.66, 26, 62, 78), (2.0, 0, 0, 0)),
        "jaw": curve((0, 0, 0, 0), (0.86, 0, 0, 0), (0.98, 18, 0, 0), (1.14, 2, 0, 2), (1.26, 9, 0, -2), (1.38, 2, 0, 0), (1.62, 18, 0, 0), (1.76, 2, 0, 2), (1.88, 8, 0, 0), (2.0, 0, 0, 0)),
        **big_ears((0, 0, 0), (0.5, 0, 6), (0.7, 20, -6), (0.9, -6, 8), (1.3, 0, 6), (1.5, 22, -8), (1.7, -4, 6), (2.0, 0, 0))})
    # трубит: привстал на передних, хобот вверх буквой, уши парусами
    a["bellow"] = Q.play(1.6, B(L0, (0.16, {"body": (-1.4, 0.8), "pitch": 4}), (0.42, {"body": (0.2, 0.6), "pitch": -9, "fr": (-0.6, 0, 0), "fl": (-0.6, 0, 0)}), (1.15, {"body": (0.3, 0.6), "pitch": -10, "fr": (-0.6, 0, 0), "fl": (-0.6, 0, 0)}), (1.6, {})), n=22, bones={
        "neck": curve((0, 0, 0, 0), (0.16, 10, 0, 0), (0.42, -16, 0, 0), (0.7, -18, 5, 2), (0.95, -17, -5, -2), (1.15, -16, 0, 0), (1.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.42, -10, 0, 0), (1.15, -11, 0, 0), (1.6, 0, 0, 0)),
        "jaw": {"rotation": lin(seq((0, 0, 0, 0), (0.3, 4, 0, 0), (0.44, 26, 0, 0), *((round(0.52 + 0.08 * k, 2), 24 if k % 2 else 28, 0, 0) for k in range(8)), (1.2, 18, 0, 0), (1.6, 0, 0, 0)))},
        **{b: {"rotation": lin(seq((0, 0, 0, 0), (0.16, *(((14, 0, 0), (26, 0, 0), (40, 0, 0))[i])), (0.42, *(((-58, 0, 0), (-50, 0, 0), (-34, 0, 0))[i])), *((round(0.5 + 0.09 * k, 2), (-60, -54, -40)[i] + (3, 5, 9)[i] * (1 if k % 2 else -1), 0, 0) for k in range(8)), (1.25, (-50, -40, -20)[i], 0, 0), (1.6, 0, 0, 0)))} for i, b in enumerate(TRUNK)},
        **big_ears((0, 0, 0), (0.16, 16, 10), (0.42, -34, -14), (0.62, -26, -8), (0.82, -36, -16), (1.02, -28, -8), (1.2, -30, -10), (1.6, 0, 0)), **garden_sway(1.6, (0.42,), 0.7)})
    # обнюхивает землю: хобот шарит, пробует воздух
    a["sniff"] = Q.play(2.2, B(L0, (0.4, {"body": (-0.7, -0.5), "pitch": 3}), (1.4, {"body": (-0.7, -0.5), "pitch": 3}), (1.75, {"body": (0, 0.2), "pitch": -1}), (2.2, {})), n=22, bones={
        "neck": curve((0, 0, 0, 0), (0.4, 18, -14, 0), (0.9, 20, 12, 0), (1.35, 17, -7, 0), (1.75, -8, 0, 0), (2.0, -7, 6, 0), (2.2, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.4, 8, 0, 0), (1.35, 8, 0, 0), (1.75, -6, 0, 0), (2.2, 0, 0, 0)),
        **trunk((0, 0, 0, 0), (0.35, 6, 10, -20, -8), (0.6, -4, 12, -44, -4), (0.85, 6, 8, -26, 8), (1.1, -4, 12, -46, 4), (1.35, 6, 8, -24, -6), (1.7, -46, -36, -30), (1.85, -44, -30, -54, 4), (2.0, -46, -36, -28, -4), (2.2, 0, 0, 0)), **big_ears((0, 0, 0), (0.5, -14, 0), (1.4, -14, 0), (1.75, -22, -6), (2.2, 0, 0))})
    # отряхивается: волна от носа к хвосту, мох и грибы ходят ходуном
    w = lambda t, d, z: (z * math.sin(2 * math.pi * 3.6 * (t - d)) * max(0.0, min(1.0, (t - d - 0.1) / 0.18, (1.12 - t + d) / 0.3)))
    tt, h = [round(0.05 * k, 2) for k in range(29)], lambda t: max(0.0, min(1.0, t / 0.2, (1.4 - t) / 0.28))
    a["shake"] = Q.play(1.4, lambda t: {"body": (-1.0 * h(t), 0), "roll": w(t, 0.1, 6), "fr": (0, 0, 0, 0.8 * h(t)), "fl": (0, 0, 0, 0.8 * h(t))}, times=tt, bones={
        "neck": {"rotation": lin({t: (6 * h(t), 0, w(t, 0.04, 12)) for t in tt})}, "skull": {"rotation": lin({t: (0, w(t, 0.02, 5), w(t, 0, 14)) for t in tt})}, "garden": {"rotation": lin({t: (0, 0, w(t, 0.2, 6)) for t in tt}), "position": pos({t: (0, -0.25 * abs(w(t, 0.2, 1)), 0) for t in tt}, "linear")},
        **{n: {"rotation": lin({t: (0, 0, w(t, 0.24 + 0.02 * i, 15)) for t in tt})} for i, n in enumerate(("shroom_1", "shroom_2", "shroom_3", "sapling"))}, **{b: {"rotation": lin({t: (0, 0, w(t, 0.02 + 0.06 * i, 18 + 6 * i)) for t in tt})} for i, b in enumerate(TRUNK)},
        "ear_r": {"rotation": lin({t: (0, w(t, 0.03, 20), w(t, 0.03, 34)) for t in tt})}, "ear_l": {"rotation": lin({t: (0, w(t, 0.03, 20), w(t, 0.03, 34)) for t in tt})}, "tail1": {"rotation": lin({t: (0, w(t, 0.26, 26), 0) for t in tt})}, "tail2": {"rotation": lin({t: (0, w(t, 0.3, 30), 0) for t in tt})}})
    # садится на круп и зевает: задние ноги вперёд, хобот вверх кольцом
    sit = lambda r=0: {"body": (-4.6, 3.2), "pitch": -24, "roll": r, "hr": (-1.6, 0, 0, 1.6), "hl": (-1.6, 0, 0, 1.6), "fr": (1.2, 0, 0), "fl": (1.2, 0, 0)}
    a["sit"] = Q.play(3.4, B(L0, (0.3, {"body": (-1.2, 1.6), "pitch": -3}), (0.75, sit()), (1.5, sit(1.5)), (2.6, sit(-1)), (3.05, {"body": (-1.4, 0.4), "pitch": -4}), (3.4, {})), n=40, bones={
        "neck": curve((0, 0, 0, 0), (0.75, 16, 0, 0), (1.15, -4, 0, 0), (1.75, -8, 0, 5), (2.2, 14, 0, 0), (2.6, 18, 0, 0), (3.4, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.75, 8, 0, 0), (1.2, -12, 0, 0), (1.8, -14, 0, 4), (2.2, 6, 0, 0), (3.4, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (1.0, 2, 0, 0), (1.3, 34, 0, 0), (1.8, 36, 0, 3), (2.1, 0, 0, 0), (3.4, 0, 0, 0)), "tongue": curve((0, 0, 0, 0), (1.3, -14, 0, 0), (1.8, -18, 0, 0), (2.1, 0, 0, 0), (3.4, 0, 0, 0)),
        **trunk((0, 0, 0, 0), (0.75, 8, 14, 24), (1.25, -66, -62, -50), (1.8, -70, -70, -70, 5), (2.2, -8, 6, 14), (2.6, 6, 12, 20), (3.4, 0, 0, 0)), **big_ears((0, 0, 0), (0.75, 0, 6), (1.25, 12, 16), (1.85, 12, 18), (2.15, -16, -8), (2.4, 0, 4), (3.4, 0, 0)), **garden_sway(3.4, (0.72,), 0.8), "tail1": curve((0, 0, 0, 0), (0.75, 34, 0, 0), (1.6, 34, 22, 0), (2.4, 34, -20, 0), (2.7, 30, 0, 0), (3.4, 0, 0, 0))})
    # топает передней дважды: тело вслед, сад подпрыгивает
    up = {"body": (0.6, 1.0), "pitch": -5, "roll": -2.5, "free_fr": (1, -52, 58, 20, 0)}
    down = {"body": (-1.5, -0.6), "pitch": 4, "roll": 1.5}
    a["stomp"] = Q.play(1.5, B(L0, (0.34, up), (0.47, down), (0.62, {"body": (-0.3, 0), "pitch": 0}), (0.82, up), (0.95, down), (1.12, {"body": (-0.3, 0), "pitch": 1}), (1.5, {})), n=45, bones={
        "neck": curve((0, 0, 0, 0), (0.34, -9, 0, 0), (0.5, 13, 0, 0), (0.82, -9, 0, 0), (0.98, 13, 0, 0), (1.5, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.34, 8, 0, 0), (0.5, -4, 0, 0), (0.82, 8, 0, 0), (0.98, -4, 0, 0), (1.5, 0, 0, 0)),
        **trunk((0, 0, 0, 0), (0.34, -24, -20, -14), (0.52, 22, 18, 12), (0.82, -24, -20, -14), (1.0, 22, 18, 12), (1.5, 0, 0, 0)), **big_ears((0, 0, 0), (0.34, -24, -12), (0.52, 14, 12), (0.82, -24, -12), (1.0, 14, 12), (1.5, 0, 0)), **garden_sway(1.5, (0.47, 0.95), 1.2)})
    # осыпает себя пыльцой: хобот набрал у земли, закинул за голову и дунул
    a["dust"] = Q.play(2.6, B(L0, (0.4, {"body": (-0.8, -0.5), "pitch": 4}), (0.85, {"body": (-0.8, -0.5), "pitch": 4}), (1.2, {"body": (0, 0.7), "pitch": -5}), (1.75, {"body": (0.1, 0.7), "pitch": -5}), (2.6, {})), n=26, bones={
        "neck": curve((0, 0, 0, 0), (0.4, 22, 0, 0), (0.85, 22, 0, 0), (1.2, -14, 0, 0), (1.75, -14, 6, 4), (2.6, 0, 0, 0)), "skull": curve((0, 0, 0, 0), (0.4, 8, 0, 0), (0.85, 8, 0, 0), (1.2, -14, 0, 0), (1.75, -12, 0, 0), (2.6, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (1.1, 0, 0, 0), (1.35, 12, 0, 0), (1.75, 10, 0, 0), (2.2, 0, 0, 0), (2.6, 0, 0, 0)),
        **trunk((0, 0, 0, 0), (0.4, 2, 14, 30), (0.6, 2, 18, 50, 5), (0.85, 2, 16, 44, -5), (1.2, -96, -76, -52), (1.32, -104, -84, -40), (1.45, -98, -78, -56), (1.6, -104, -84, -40), (1.78, -96, -74, -46), (2.2, -10, 4, 12), (2.6, 0, 0, 0)), **big_ears((0, 0, 0), (0.5, -10, 4), (1.2, 20, 0), (1.4, -14, -10), (1.6, 18, 4), (1.8, -10, -6), (2.6, 0, 0)), **garden_sway(2.6, (1.8,), 0.6)})
    a["hurt"] = Q.play(0.35, B(L0, (0.1, {"body": (-1.0, 1.0), "pitch": -4, "roll": 4}), (0.35, {})), n=10, bones={"neck": curve((0, 0, 0, 0), (0.1, -14, 8, 0), (0.35, 0, 0, 0)), "jaw": curve((0, 0, 0, 0), (0.1, 24, 0, 0), (0.35, 0, 0, 0)), **trunk((0, 0, 0, 0), (0.1, -40, -30, -20), (0.35, 0, 0, 0)), **big_ears((0, 0, 0), (0.1, 30, -10), (0.35, 0, 0))})
    a["death"] = fall_over(1.0, ("leg_f", "shin_f", "paw_f", "leg_b", "shin_b", "paw_b"), 8.6, 9.0, {
        "neck": curve((0, 0, 0, 0), (0.3, -16, 0, 0), (0.72, 8, 0, 8), (1.0, 6, 0, 12)), "jaw": curve((0, 0, 0, 0), (0.3, 24, 0, 0), (1.0, 10, 0, 0)), **trunk((0, 0, 0, 0), (0.3, -40, -30, -20), (0.72, 10, 16, 20), (1.0, 4, 10, 16)), **big_ears((0, 0, 0), (0.3, 24, -8), (0.75, -10, 16), (1.0, 0, 8)), "garden": {"rotation": rot(seq((0, 0, 0, 0), (0.72, 0, 0, 0), (0.8, 0, 0, 6), (1.0, 0, 0, 0)))}})
    return a


# --- Тинник: лапы считает решатель, гонится прыжками, горло раздувается, глаза при глотке уходят в голову ---
TOAD = Quad((6.0, 1.0), [(7.0, -3.6), (4.3, -1.9), (1.5, -4.0), (0.0, -5.6)], [(5.8, 6.0), (6.4, 0.6), (1.6, 5.6), (0.0, 3.4)], x=8.2, sf=1, sh=-1, hind="b")


def toad(a=None):
    Q, L0, B, a = TOAD, (0, {}), blend_poses, {}
    sac = lambda *f: {"sac": {"scale": scl(seq(*f))}}
    lure = lambda *f: {b: {"rotation": rot(seq(*((t, x * k, y * k, z * k) for t, x, y, z in f)))} for b, k in (("lure", 1.0), ("lure2", 0.8), ("bulb", 1.3))}
    sink = lambda *f: {n: {"position": pos({t: (0, d, 0.25 * d) for t, d in f})} for n in ("eye_r", "eye_l")}
    amb = {"lure": {"rotation": lin(osc(3.0, (5, 0, 5)))}, "lure2": {"rotation": lin(osc(3.0, (7, 0, 5), phase=0.85))}, "bulb": {"rotation": lin(osc(3.0, (13, 0, 10), phase=0.7))},
           "lily": {"rotation": lin(osc(3.0, (1.4, 0, 1.2), phase=0.2))}, "lily2": {"rotation": lin(osc(3.0, (2.2, 0, 1.6), phase=0.5))}}
    a["ambient"] = anim(3.0, amb, True)
    # дышит горлом: мелкая дрожь и один глубокий вдох
    br = [(0, 1, 1, 1)] + [(round(0.13 + 0.26 * k, 2), *((1.1, 1.22, 1.07) if k % 2 == 0 else (1, 1.02, 1))) for k in range(9)] + [(2.6, 1, 1, 1)]
    a["idle"] = Q.play(2.6, lambda t: {"body": (0.22 * math.sin(2 * math.pi * t / 2.6), 0), "pitch": 0.8 * math.sin(2 * math.pi * t / 2.6 + 0.6)}, n=12, loop=True, bones=sac(*br))
    # крадётся: брюхо низко, лапы переставляет по одной
    a["walk"] = Q.walk(0.9, 7.2, 1.7, duty=0.64, bob=0.25, roll=2.6, pitch=1.6, low=0.7, bones={
        "lure": {"rotation": lin(osc(0.9, (7, 0, 5), phase=0.2))}, "lure2": {"rotation": lin(osc(0.9, (8, 0, 5), phase=0.05))}, **sac((0, 1, 1, 1), (0.22, 1.08, 1.16, 1.05), (0.45, 1, 1, 1), (0.68, 1.08, 1.16, 1.05), (0.9, 1, 1, 1))})

    def hop(t, L=0.62, S=8.0, duty=0.42):
        u = t / L
        k = min(1.0, max(0.0, (u - 0.5) / 0.5))
        H = 5.4 * math.sin(math.pi * k)
        P = {}
        for f, lag in (("f", 0.0), ("h", 0.08)):
            dz, dy, p = Q.step(u - lag, S, duty, 0.9, curl=36, heel=22, land=-8)
            if dy > 0:
                dy += H * 0.96
                dz += (2.6 if f == "h" else -0.8) * math.sin(math.pi * k)
            P[f + "r"] = P[f + "l"] = (dz, dy, p)
        crouch = math.exp(-((u - 0.2) / 0.12) ** 2) + math.exp(-((u - 1.2) / 0.12) ** 2)
        P.update(body=(H - 1.5 * crouch - 0.2, 0), pitch=-13 * math.exp(-((u - 0.56) / 0.15) ** 2) + 9 * math.exp(-((u - 0.93) / 0.1) ** 2) + 3 * crouch)
        return P
    a["run"] = Q.play(0.62, hop, n=24, loop=True, bones={
        "lure": curve((0, -10, 0, 0), (0.12, 14, 0, 0), (0.31, 6, 0, 0), (0.46, -22, 0, 0), (0.62, -10, 0, 0)), "lure2": curve((0, -14, 0, 0), (0.16, 12, 0, 0), (0.34, 8, 0, 0), (0.5, -20, 0, 0), (0.62, -14, 0, 0)),
        "bulb": curve((0, -20, 0, 0), (0.2, 26, 0, 0), (0.4, 10, 0, 0), (0.54, -26, 0, 0), (0.62, -20, 0, 0)), **sac((0, 1, 1, 1), (0.1, 1.16, 0.8, 1.1), (0.3, 1, 1, 1), (0.45, 0.94, 1.2, 0.96), (0.62, 1, 1, 1)),
        "lily": curve((0, 0, 0, 0), (0.1, 8, 0, 0), (0.4, -7, 0, 0), (0.62, 0, 0, 0)), **sink((0, 0), (0.1, 0.6), (0.3, 0), (0.62, 0))})
    # язык: присел, распахнул пасть — выстрел (кадр 0,35), втянул и сглотнул
    a["tongue"] = Q.play(0.9, B(L0, (0.2, {"body": (-0.8, 1.4), "pitch": -7}), (0.35, {"body": (-0.2, -1.6), "pitch": 4}), (0.55, {"body": (-0.4, -0.6), "pitch": 1}), (0.9, {})), n=18, bones={
        "jaw": curve((0, 0, 0, 0), (0.22, 40, 0, 0), (0.6, 38, 0, 0), (0.76, 0, 0, 0), (0.9, 0, 0, 0)),
        "tongue": {"scale": scl({0: (1, 1, 1), 0.25: (1, 1, 1), 0.35: (1.2, 1.2, 14), 0.5: (1.1, 1.1, 10), 0.7: (1, 1, 1)}, "easeOutQuad"), "position": pos({0: (0, 0, 0), 0.25: (0, 0.6, 0), 0.7: (0, 0, 0)})},
        **sink((0, 0), (0.2, 0), (0.35, 0.8), (0.6, 0.3), (0.78, 1.9), (0.9, 0)), **sac((0, 1, 1, 1), (0.22, 1, 0.7, 1), (0.7, 1, 1, 1), (0.8, 1.14, 1.3, 1.1), (0.9, 1, 1, 1)), **lure((0, 0, 0, 0), (0.2, 10, 0, 0), (0.38, -18, 0, 0), (0.6, 8, 0, 0), (0.9, 0, 0, 0))})
    # укус (кадр 0,25): бросок всем телом, задние остаются на месте
    a["bite"] = Q.play(0.6, B(L0, (0.12, {"body": (-0.9, 1.6), "pitch": -11}), (0.25, {"body": (0.5, -3.4), "pitch": 8, "fr": (-3.0, 0, 0), "fl": (-3.0, 0, 0)}), (0.36, {"body": (0.1, -2.8), "pitch": 6, "fr": (-3.0, 0, 0), "fl": (-3.0, 0, 0)}), (0.6, {})), n=18, bones={
        "jaw": curve((0, 0, 0, 0), (0.12, 50, 0, 0), (0.2, 54, 0, 0), (0.25, 0, 0, 0), (0.33, 7, 0, 0), (0.4, 0, 0, 0), (0.6, 0, 0, 0)), **sink((0, 0), (0.12, 0), (0.25, 1.6), (0.42, 1.2), (0.6, 0)), **lure((0, 0, 0, 0), (0.12, 14, 0, 0), (0.27, -22, 0, 0), (0.42, 10, 0, 0), (0.6, 0, 0, 0))})
    # плевок (кадр 0,3): раздул горло до предела — и вытолкнул
    a["spit"] = Q.play(0.8, B(L0, (0.2, {"body": (0.4, 1.2), "pitch": -10}), (0.3, {"body": (-0.7, -1.2), "pitch": 6}), (0.5, {"body": (-0.4, -0.4), "pitch": 2}), (0.8, {})), n=18, bones={
        "jaw": curve((0, 0, 0, 0), (0.2, 5, 0, 0), (0.29, 36, 0, 0), (0.42, 30, 0, 0), (0.6, 0, 0, 0), (0.8, 0, 0, 0)), **sac((0, 1, 1, 1), (0.2, 1.36, 1.75, 1.3), (0.3, 0.9, 0.5, 0.92), (0.55, 1.05, 1.1, 1), (0.8, 1, 1, 1)), **sink((0, 0), (0.2, -0.3), (0.31, 1.7), (0.55, 0.3), (0.8, 0)),
        **lure((0, 0, 0, 0), (0.2, 8, 0, 0), (0.32, -20, 0, 0), (0.55, 8, 0, 0), (0.8, 0, 0, 0))})
    # выныривает: выскочил из грязи, лапы в стороны, шлёпнулся
    up = lambda h: {k: (0, h, 14) for k in ("fr", "fl", "hr", "hl")}
    a["emerge"] = Q.play(0.7, B((0, {"body": (0, 0), "pitch": -20}), (0.22, {"body": (1.0, 0), "pitch": -16, **up(0.6)}), (0.42, {"body": (0.4, 0), "pitch": 4, **up(0.2)}), (0.52, {"body": (-1.5, 0), "pitch": 3}), (0.7, {})), n=18, bones={
        "root": {"position": pos({0: (0, 12, 0), 0.26: (0, -4.5, 0), 0.34: (0, -4.5, 0), 0.48: (0, 0, 0), 0.7: (0, 0, 0)})}, "jaw": curve((0, 0, 0, 0), (0.26, 34, 0, 0), (0.46, 26, 0, 0), (0.6, 0, 0, 0), (0.7, 0, 0, 0)),
        **sac((0, 1, 1, 1), (0.26, 1.1, 1.3, 1.1), (0.5, 1.25, 0.8, 1.2), (0.7, 1, 1, 1)), **lure((0, 30, 0, 0), (0.26, -26, 0, 0), (0.5, 18, 0, 0), (0.7, 0, 0, 0)), "lily": curve((0, -10, 0, 0), (0.3, 12, 0, 0), (0.5, -12, 0, 0), (0.7, 0, 0, 0))})
    # квакает дважды: горло шаром, веки прикрыты от удовольствия
    a["croak"] = Q.play(1.6, B(L0, (0.25, {"body": (0.7, 0.4), "pitch": -7}), (0.55, {"body": (0.2, 0), "pitch": -4}), (0.8, {"body": (0.8, 0.4), "pitch": -8}), (1.15, {"body": (0.2, 0), "pitch": -3}), (1.6, {})), n=20, bones={
        "jaw": curve((0, 0, 0, 0), (0.25, 3, 0, 0), (0.42, 13, 0, 0), (0.55, 2, 0, 0), (0.8, 3, 0, 0), (1.0, 14, 0, 0), (1.15, 0, 0, 0), (1.6, 0, 0, 0)), **sac((0, 1, 1, 1), (0.25, 1.3, 1.9, 1.3), (0.5, 1.02, 1.1, 1), (0.8, 1.4, 2.1, 1.36), (1.1, 1, 1, 1), (1.6, 1, 1, 1)),
        **sink((0, 0), (0.25, 0.7), (0.55, 0.2), (0.8, 0.9), (1.15, 0.1), (1.6, 0)), **lure((0, 0, 0, 0), (0.3, -8, 0, 6), (0.8, -10, 0, -6), (1.2, 5, 0, 0), (1.6, 0, 0, 0))})
    # сглотнул: глаза проваливаются в голову и выскакивают обратно
    a["blink"] = Q.play(0.6, B(L0, (0.2, {"body": (-0.3, 0), "pitch": 2}), (0.6, {})), n=8, bones={**sink((0, 0), (0.18, 2.4), (0.3, 2.1), (0.45, -0.2), (0.6, 0)), **sac((0, 1, 1, 1), (0.2, 1.1, 0.7, 1.05), (0.4, 1.05, 1.15, 1), (0.6, 1, 1, 1))})
    # поймал мошку: повернулся, короткий щелчок языком, сглотнул
    a["snap"] = Q.play(1.5, B(L0, (0.35, {"body": (0.2, 0.4), "yaw": 9, "pitch": -7}), (0.6, {"body": (0.2, 0.5), "yaw": 10, "pitch": -9}), (0.72, {"body": (0.4, -0.7), "yaw": 10, "pitch": -5}), (1.0, {"body": (0, 0), "yaw": 6, "pitch": 1}), (1.5, {})), n=22, bones={
        "jaw": curve((0, 0, 0, 0), (0.62, 0, 0, 0), (0.7, 26, 0, 0), (0.84, 24, 0, 0), (0.92, 0, 0, 0), (1.5, 0, 0, 0)), "tongue": {"scale": scl(seq((0, 1, 1, 1), (0.66, 1, 1, 1), (0.73, 1.1, 1.1, 5.5), (0.79, 1.1, 1.1, 5), (0.88, 1, 1, 1), (1.5, 1, 1, 1)), "easeOutQuad"), "rotation": rot(seq((0, 0, 0, 0), (0.6, 0, 0, 0), (0.72, 4, 0, 0), (0.9, 0, 0, 0)))},
        **sink((0, 0), (0.66, -0.2), (0.95, 0), (1.08, 2.3), (1.25, 0), (1.5, 0)), **sac((0, 1, 1, 1), (0.95, 1, 1, 1), (1.12, 1.15, 1.4, 1.1), (1.5, 1, 1, 1)), **lure((0, 0, 0, 0), (0.4, 4, 0, 10), (0.74, -14, 0, 4), (1.0, 8, 0, 0), (1.5, 0, 0, 0))})
    # зарывается: крутит боками и тонет; на виду глаза, кувшинка и приманка
    a["submerged_in"] = Q.play(0.8, lambda t: {"yaw": 5 * math.sin(2 * math.pi * t / 0.4) * (1 - t / 0.8), "roll": 4 * math.sin(2 * math.pi * t / 0.4 + 1.2) * (1 - t / 0.8), "body": (0, 0)}, n=16, bones={
        "root": {"position": pos({0: (0, 0, 0), 0.15: (0, -0.8, 0), 0.8: (0, 12, 0)}, "easeInQuad")}, **sac((0, 1, 1, 1), (0.2, 1.1, 1.3, 1.1), (0.8, 1, 1, 1)), **sink((0, 0), (0.4, 1.5), (0.8, 0))})
    a["submerged"] = anim(3.0, {"root": {"position": pos(osc(3.0, (0, 0.3, 0), base=(0, 12, 0)), "linear")}, "body": {"rotation": lin(osc(3.0, (0.7, 0, 0.8)))}, **sink((0, 0), (1.3, 0), (1.45, 1.4), (1.6, 0), (3.0, 0)), "lure": {"rotation": lin(osc(3.0, (6, 0, 9), cycles=2))}, "bulb": {"rotation": lin(osc(3.0, (10, 0, 14), phase=0.8, cycles=2))}}, True)
    a["hurt"] = Q.play(0.3, B(L0, (0.1, {"body": (-1.3, 0.8), "pitch": -6, "roll": 4}), (0.3, {})), n=6, bones={"jaw": curve((0, 0, 0, 0), (0.1, 16, 0, 0), (0.3, 0, 0, 0)), **sink((0, 0), (0.08, 2.2), (0.3, 0)), **lure((0, 0, 0, 0), (0.1, -18, 0, 0), (0.3, 0, 0, 0))})
    # гибель: опрокинулся на спину, лапы кверху, язык набок, огонёк повис
    b = {"root": {"rotation": rot(seq((0, 0, 0, 0), (0.25, -10, 0, 20), (0.7, 0, 0, 176), (0.82, 0, 0, 170), (1.0, 0, 0, 174)), "easeInQuad"), "position": pos(seq((0, 0, 0, 0), (0.25, 0, -2.5, 0), (0.7, 0, -15.2, 0), (0.82, 0, -15.8, 0), (1.0, 0, -15.2, 0)), "easeInQuad")},
         "lure": curve((0, 0, 0, 0), (0.3, -20, 0, 0), (0.7, 74, 0, 0), (1.0, 80, 0, 8)), "lure2": curve((0, 0, 0, 0), (0.7, -30, 0, 0), (1.0, -38, 0, 0)), "bulb": curve((0, 0, 0, 0), (0.7, -30, 0, 0), (1.0, -60, 0, 0)), "lily": {"scale": scl(seq((0, 1, 1, 1), (0.5, 1, 1, 1), (0.75, 1, 0.3, 1), (1.0, 1, 0.3, 1)))},
         "jaw": curve((0, 0, 0, 0), (0.3, 18, 0, 0), (0.75, 4, 0, 0), (0.85, 24, 0, 0), (1.0, 20, 0, 0)), "tongue": {"scale": scl(seq((0, 1, 1, 1), (0.7, 1, 1, 1), (0.95, 1, 1, 1.9), (1.0, 1, 1, 1.9))), "rotation": rot(seq((0, 0, 0, 0), (0.7, 0, 0, 0), (1.0, 0, 26, 0)))},
         **sink((0, 0), (0.7, 0.5), (1.0, 1.8)), **sac((0, 1, 1, 1), (0.7, 1.2, 1.4, 1.1), (1.0, 0.95, 0.7, 0.95))}
    for s, k in (("r", 1), ("l", -1)):
        b[f"leg_f_{s}"], b[f"shin_f_{s}"], b[f"paw_f_{s}"] = curve((0, 0, 0, 0), (0.4, -30, 0, 14 * k), (0.75, 10, 0, 30 * k), (1.0, -8, 0, 22 * k)), curve((0, 0, 0, 0), (0.6, -36, 0, 0), (1.0, -30, 0, 0)), curve((0, 0, 0, 0), (0.7, 30, 0, 0), (1.0, 46, 0, 0))
        b[f"leg_b_{s}"], b[f"shin_b_{s}"], b[f"paw_b_{s}"] = curve((0, 0, 0, 0), (0.4, 34, 0, 10 * k), (0.8, 6, 0, 24 * k), (1.0, 14, 0, 18 * k)), curve((0, 0, 0, 0), (0.5, 60, 0, 0), (1.0, 26, 0, 0)), curve((0, 0, 0, 0), (0.7, 40, 0, 0), (1.0, 34, 0, 0))
    a["death"] = anim(1.0, b, "hold_on_last_frame")
    return a


# --- Опухоль: пасть раскрывают губы, а не растяжение; веки моргают; щупальце ощупывает землю ---

def tumor_giant(a):
    for n, q in a.items():
        b = q["bones"]
        if "maw" in b and "scale" in b["maw"]:
            f = {t: v["vector"] for t, v in b["maw"]["scale"].items()}
            if n not in ("grow_in",):
                b["maw"]["scale"] = {t: {**v, "vector": [v["vector"][0], 1, v["vector"][2]]} for t, v in b["maw"]["scale"].items()}
                g = {float(t): v[1] - 1 for t, v in f.items()}
                b["lip_u"] = {"position": pos({t: (0, -2.4 * k, 0.2 * k) for t, k in g.items()}), "scale": scl({t: (1 - 0.12 * max(0, k), 1, 1) for t, k in g.items()})}
                b["lip_d"] = {"position": pos({t: (0, 2.2 * k, 0.2 * k) for t, k in g.items()}), "scale": scl({t: (1 - 0.12 * max(0, k), 1, 1) for t, k in g.items()})}
                b["gullet"] = {"scale": scl({t: (1 - 0.1 * max(0, k), 1 + 0.75 * k, 1) for t, k in g.items()})}
                b["tongue"] = {"rotation": rot({t: (14 * k, 0, 0) for t, k in g.items()}), "position": pos({t: (0, 0.9 * k, 0) for t, k in g.items()})}
    shut = lambda *ts: {"rotation": rot({t: (v, 0, 0) for t, v in ts})}
    amb = a["ambient"]["bones"]
    amb["lid_0"], amb["lid_1"], amb["lid_2"] = shut((0, 0), (1.0, 0), (1.1, 92), (1.22, 0), (4.0, 0)), shut((0, 0), (1.05, 0), (1.15, 92), (1.27, 0), (2.9, 0), (3.0, 92), (3.12, 0), (4.0, 0)), shut((0, 0), (2.2, 0), (2.3, 92), (2.42, 0), (4.0, 0))
    amb["tongue"] = {"rotation": lin(osc(4.0, (5, 9, 4), cycles=2))}
    lids = lambda n, *ts: a[n]["bones"].update({f"lid_{i}": shut(*ts) for i in range(3)})
    lids("hurt", (0, 0), (0.08, 92), (0.24, 92), (0.35, 0))
    lids("death", (0, 0), (0.3, 20), (0.8, 92), (1.0, 92))
    lids("quiver", (0, 0), (0.3, -16), (0.95, -20), (1.05, 92), (1.4, 0))
    lids("lash", (0, 0), (0.3, 16), (0.55, 22), (1.0, 0))
    lids("gulp", (0, 0), (0.4, 22), (1.2, 26), (1.35, 92), (1.6, 0), (2.2, 0))
    lids("burp", (0, 0), (0.6, 30), (0.74, -14), (1.0, 10), (1.4, 0))
    lids("grow_in", (0, 92), (1.25, 92), (1.42, -10), (1.8, 0))
    # щупальце тянется вперёд, ощупывает землю, находит что-то и тащит к пасти
    b = {"mass": {"rotation": rot(seq((0, 0, 0, 0), (0.6, 3, -4, 0), (1.8, 3, 4, 0), (2.8, 0, 0, 0)))},
         "tent_3": {"rotation": rot(seq((0, 0, 0, 0), (0.45, -14, 22, 0), (0.75, 4, 34, 0), (1.0, -5, 40, 0), (1.25, 4, 30, 0), (1.55, -8, 38, 0), (2.1, -34, 44, 0), (2.8, 0, 0, 0)))},
         "tent_3b": {"rotation": rot(seq((0, 0, 0, 0), (0.45, 10, 6, 0), (0.75, -4, 12, 0), (1.0, 8, -8, 0), (1.25, -4, 14, 0), (1.55, 6, 0, 0), (2.1, -52, 0, 0), (2.8, 0, 0, 0)))},
         "tent_3c": {"rotation": rot(seq((0, 0, 0, 0), (0.45, 16, 0, 0), (0.75, 4, 18, 0), (1.0, 14, -18, 0), (1.25, 4, 16, 0), (1.55, -20, 0, 0), (2.1, -64, 0, 0), (2.8, 0, 0, 0)))},
         "lip_u": {"position": pos(seq((0, 0, 0, 0), (1.8, 0, 0, 0), (2.1, 0, -1.6, 0), (2.4, 0, 0.2, 0), (2.8, 0, 0, 0)))}, "lip_d": {"position": pos(seq((0, 0, 0, 0), (1.8, 0, 0, 0), (2.1, 0, 1.5, 0), (2.4, 0, -0.2, 0), (2.8, 0, 0, 0)))}}
    for i, (yy, xx) in enumerate(((30, 20), (12, 26), (24, 24))):
        b[f"stalk_{i}"] = {"rotation": rot(seq((0, 0, 0, 0), (0.5, xx, yy, 0), (1.0, xx + 6, yy - 10, 0), (1.55, xx, yy, 0), (2.1, xx * 0.5, yy * 0.2, 0), (2.8, 0, 0, 0)))}
    a["grope"] = anim(2.8, b)
    return a


# ---------- конец п. 4.161 ----------


# п. 4.118: гибель, появление и оглушение боссов — большие сцены в tools/boss_stages.py (длины — arcanum.boss.BossStage)
ANIMS = {"threshold_guardian": lambda: boss_stages.guardian_life(boss_stages.guardian(boss_stages.guardian_moves(guardian_anims()))),
         "threshold_sentinel": lambda: boss_stages.sentinel_life(boss_stages.sentinel(plus_sentinel(sentinel_anims()), SENTINEL_REST), SENTINEL_REST),
         "mother_of_slime": lambda: boss_stages.mother(boss_stages.mother_moves(maiden_anims("mother_of_slime")), ARM, FORE, HAND), "choir_silencer": lambda: staged_voice("silencer"),
         "choir_herald": lambda: staged_voice("herald"), "choir_healer": lambda: staged_voice("healer"),
         "slime_daughter_caustic": lambda: staged_daughter("caustic"), "slime_daughter_mire": lambda: staged_daughter("mire"),
         "slime_daughter_brood": lambda: staged_daughter("brood"), "world_weaver": lambda: boss_stages.weaver(boss_stages.weaver_moves(weaver_anims(), WEAVER_REST), WEAVER_REST),
         "corrupted_beast": lambda: wild_beast(plus_beast(beast_anims())), "whisperer": lambda: plus_shade(plus_whisperer(whisperer_anims())), "tumor": lambda: tumor_giant(plus_tumor(tumor_anims())),
         "creeping_slime": lambda: plus_blob(slime_anims_114()), "slime_bubble": bubble_anims, "slime_tendril": tendril_anims,
         "ether_moth": lambda: plus_flit(moth_anims_114()), "shardback": lambda: plus_druse(plus_shardback(shardback_anims())), "storm_wisp": lambda: plus_djinn(plus_storm_wisp(storm_wisp_anims())),
         "grove_keeper": lambda: plus_grove(plus_keeper(keeper_anims())),
         "void_ray": ray_anims_114, "mossback": lambda: moss_giant(plus_mossback(mossback_anims())), "veil_stalker": lambda: plus_veil(plus_stalker(stalker_anims())), "prism_jelly": lambda: plus_prism(prism_anims()),
         "ash_revenant": lambda: plus_knight(revenant_anims()), "mire_lurker": lambda: toad(), "honey_bruin": lambda: honey_bear(plus_bruin(bruin_anims())), "sun_scarab": lambda: plus_dung(scarab_anims()),
         "frost_stag": lambda: frost_deer(plus_stag(stag_anims())), "mist_heron": lambda: plus_wader(plus_heron(heron_anims())), "moon_lynx": lambda: moon_cat(plus_lynx(lynx_anims())),
         "wandering_arcanist": wanderer_anims, "living_tome": lambda: plus_folio(tome_anims()), "path_gate": gate_anims,
         "rune_millstones": gate_anims, "ether_furnace": gate_anims, "assembly_stand": gate_anims, "thread_reel": gate_anims, "ore_caller": gate_anims, "rune_reaper": gate_anims}
for _m in GOLEM_MATS:   # п. 4.113: семь тел голема, ключи анимаций общие — «animation.golem.*»
    ANIM_PREFIX[f"golem_{_m}"] = "golem"
    ENTITIES[f"golem_{_m}"] = (f"golem_{_m}", True, GOLEM_ACTIONS + ["carry"], GOLEM_FIDGETS)
    ANIMS[f"golem_{_m}"] = lambda m=_m: golem_anims(m)


# ---------- Оружие и броня (п. 4.51) ----------
# Исходники — tools/geo_src/*.json от GenArt (раздел «Оружие и броня на GeckoLib»), координаты частей там
# «верхние»: смещения здесь тоже пишутся y вверх (upos), без переворота.
GEAR_SRC = pathlib.Path("tools/geo_src")


def upos(frames, easing="easeInOutSine"):
    """frames: {время: (x, y, z)} в пикселях, y вверх (как у частей снаряжения в GenArt)."""
    return {f"{t:.2f}": {"vector": list(v), "easing": easing} for t, v in sorted(frames.items())}


def spin(length, turns=1.0, axis=1):
    v = [0, 0, 0]
    v[axis] = 360 * turns
    return rot({0: (0, 0, 0), length: tuple(v)}, "linear")


def bob(length, amp, phase=0.0):
    """Подъём и опускание на amp пикселей за цикл; phase — доля цикла сдвига."""
    import math
    n = 8
    return upos({round(length * i / n, 3): (0, round(amp * math.sin(2 * math.pi * (i / n + phase)), 3), 0) for i in range(n + 1)})


def pulse(length, k, beats=1):
    """Камень «дышит»: масштаб 1 → k → 1, beats раз за цикл."""
    f = {}
    for b in range(beats):
        t0 = length * b / beats
        f[round(t0, 3)] = (1, 1, 1)
        f[round(t0 + length / beats / 2, 3)] = (k, k, k)
    f[length] = (1, 1, 1)
    return scl(f)


def rise(length, t0, dur, height):
    """Искра: появляется в t0, за dur поднимается на height и гаснет; остальное время не видна."""
    p = {0: (0, 0, 0), t0: (0, 0, 0), t0 + dur: (0, height, 0), length: (0, 0, 0)}
    sc = {0: (0, 0, 0), t0: (0, 0, 0), t0 + 0.2: (1, 1, 1), t0 + dur - 0.2: (1, 1, 1), t0 + dur: (0, 0, 0), length: (0, 0, 0)}
    return {"position": upos({round(k, 3): v for k, v in p.items()}, "linear"), "scale": scl({round(k, 3): v for k, v in sc.items()}, "linear")}


def sway(length, axis, amp, base=0.0, phase=0.0):
    import math
    n = 8
    out = {}
    for i in range(n + 1):
        v = [0.0, 0.0, 0.0]
        v[axis] = round(base + amp * math.sin(2 * math.pi * (i / n + phase)), 3)
        out[round(length * i / n, 3)] = tuple(v)
    return rot(out)


def light_wings(L, amp):
    """Крылья света за спиной лат (п. 4.115): взмах вокруг вертикали, правое и левое — зеркально."""
    return {"light_r": {"rotation": sway(L, 1, amp, base=-amp * 0.4)}, "light_l": {"rotation": sway(L, 1, -amp, base=amp * 0.4)}}


def feather_wave(L, amp):
    """Перья на шлеме и у лодыжек (п. 4.115): каждое качается с запаздыванием от соседнего — по крылу бежит волна."""
    out = {}
    for s in ("r", "l"):
        for name, n, k in (("feather", 5, 1.0), ("covert", 3, 0.6), ("ankle", 3, 1.6)):
            for i in range(n):
                out[f"{name}{i}_{s}"] = {"rotation": sway(L, 0, amp * k, phase=0.12 * i)}
    return out


def armor_anims(void):
    """Броня (п. 4.59): idle — всегда; walk — пока носитель идёт (GearAnims, контроллер move, перекрывает idle на своих
    костях): плащ развевается назад, набедренники, кисти, крылья и плавники машут в такт шагам (≈ 0.55 с — шаг)."""
    W = 0.55
    if not void:
        L = 6.0
        idle = anim(L, {
            "halo": {"rotation": spin(L), "position": bob(L, 0.5)},
            "brow_gem": {"scale": pulse(L, 1.25, 2)},
            "heart": {"scale": scl({0: (1, 1, 1), 0.3: (1.3, 1.3, 1.3), 0.6: (1, 1, 1), 0.9: (1.2, 1.2, 1.2), 1.3: (1, 1, 1),
                                    3: (1, 1, 1), 3.3: (1.3, 1.3, 1.3), 3.6: (1, 1, 1), 3.9: (1.2, 1.2, 1.2), 4.3: (1, 1, 1), L: (1, 1, 1)})},
            # п. 4.115: за спиной — крылья света у броши (вместо крутящегося знака), перья шлема и лодыжек идут волной
            **light_wings(L, 9.0), **feather_wave(L, 2.2),
            "buckle": {"scale": pulse(L, 1.3, 3)},
            "wing_r": {"rotation": sway(L, 1, 7.0, base=-4.0)}, "wing_l": {"rotation": sway(L, 1, -7.0, base=4.0)},
            # п. 4.73: отклонение от движения даёт физика (обёртки phys_*), здесь — лишь лёгкое колыхание
            # п. 4.77: набедренники и табарды на ходу ведёт физика с упором в ноги — анимация лишь чуть колышет в покое
            "tabard": {"rotation": sway(L, 0, 1.5, phase=0.3)}, "tabard_b": {"rotation": sway(L, 0, 1.5, phase=0.8)},
            "sash": {"rotation": sway(L, 2, 3.0, phase=0.6)},
            "fin_r": {"rotation": sway(L, 1, 10.0, base=6.0)}, "fin_l": {"rotation": sway(L, 1, -10.0, base=-6.0)},
            "knee_r": {"scale": pulse(L, 1.3, 2)}, "knee_l": {"scale": pulse(L, 1.3, 2)}}, True)
        walk = anim(W, {
            "sash": {"rotation": sway(W, 2, 10.0, phase=0.4)}, **light_wings(W, 15.0), **feather_wave(W, 4.0),
            "wing_r": {"rotation": sway(W, 1, 16.0, base=-10.0)}, "wing_l": {"rotation": sway(W, 1, -16.0, base=10.0)},
            "fin_r": {"rotation": sway(W, 1, 22.0, base=10.0)}, "fin_l": {"rotation": sway(W, 1, -22.0, base=-10.0, phase=0.5)}}, True)
        return {"idle": idle, "walk": walk}
    # Мантия Пустоты (п. 4.70): плащ из трёх звеньев волной — каждое звено качается с запаздыванием от верхнего,
    # на ходу плащ отлетает назад и полощется; рукава-колокола отстают от рук, кончик капюшона и лента качаются
    L = 8.0
    idle = anim(L, {
        "crown": {"rotation": spin(L, -1), "position": bob(L, 0.6)},
        "brow_gem": {"scale": pulse(L, 1.25, 2)},
        "brooch": {"scale": pulse(L, 1.2, 2)},
        "cape": {"rotation": sway(L, 0, 2.0, base=2.0)},
        "cape_mid": {"rotation": sway(L, 0, 2.5, base=1.0, phase=0.2)},
        "cape_low": {"rotation": sway(L, 0, 3.5, base=1.5, phase=0.4)},
        "hood_tip": {"rotation": sway(L, 0, 4.0, base=-3.0)},
        "sleeve_r": {"rotation": sway(L, 0, 2.0)}, "sleeve_l": {"rotation": sway(L, 0, 2.0, phase=0.5)},
        # п. 4.115: клинки-осколки за спиной парят и чуть покачиваются (крутить их нельзя — это крылья, а не знак)
        "void_sigil": {"rotation": sway(L, 2, 2.5), "position": bob(L, 0.6, 0.3)},
        "talisman_r": {"rotation": sway(L, 2, 4.0)}, "talisman_l": {"rotation": sway(L, 2, -4.0, phase=0.4)}}, True)
    walk = anim(W, {
        "talisman_r": {"rotation": sway(W, 0, 8.0)}, "talisman_l": {"rotation": sway(W, 0, 8.0, phase=0.5)},
        "cape": {"rotation": sway(W, 0, 3.0, base=2.0)},
        "cape_mid": {"rotation": sway(W, 0, 5.0, base=1.0, phase=0.25)},
        "cape_low": {"rotation": sway(W, 0, 7.0, base=1.0, phase=0.5)},
        "hood_tip": {"rotation": sway(W, 0, 7.0, base=-8.0)},
        "sleeve_r": {"rotation": sway(W, 0, 10.0, base=8.0)}, "sleeve_l": {"rotation": sway(W, 0, 10.0, base=8.0, phase=0.5)}}, True)
    return {"idle": idle, "walk": walk}


def star_armor_anims():
    """Латы Звёздного серебра (п. 4.109): плащ из трёх звеньев колышется волной (отклонение от движения — физика
    phys_*), на ходу полощется; лунные камни дышат вразнобой."""
    L, W = 7.0, 0.55
    idle = anim(L, {
        "brow_gem": {"scale": pulse(L, 1.25, 2)}, "brooch": {"scale": pulse(L, 1.15, 1)},
        "buckle": {"scale": pulse(L, 1.25, 3)},
        "cape": {"rotation": sway(L, 0, 1.5, base=1.5)},
        "cape_mid": {"rotation": sway(L, 0, 2.0, base=1.0, phase=0.2)},
        "cape_low": {"rotation": sway(L, 0, 3.0, base=1.0, phase=0.4)}}, True)
    walk = anim(W, {
        "cape": {"rotation": sway(W, 0, 3.0, base=2.0)},
        "cape_mid": {"rotation": sway(W, 0, 5.0, base=1.0, phase=0.25)},
        "cape_low": {"rotation": sway(W, 0, 7.0, base=1.0, phase=0.5)}}, True)
    return {"idle": idle, "walk": walk}


def arcanist_armor_anims():
    """Мантия арканиста (п. 4.110): перо на берете покачивается, аметист дышит; на ходу полы, фалды, концы кушака
    и гримуар качает физика (phys_*), анимация добавляет лёгкое колыхание."""
    L, W = 6.0, 0.55
    idle = anim(L, {
        "quill": {"rotation": sway(L, 0, 2.5)}, "brooch": {"scale": pulse(L, 1.15, 2)},
        "sash": {"rotation": sway(L, 2, 2.0, phase=0.3)}, "tails": {"rotation": sway(L, 0, 1.2, base=0.8)}}, True)
    walk = anim(W, {
        "quill": {"rotation": sway(W, 0, 5.0)}, "sash": {"rotation": sway(W, 2, 5.0, phase=0.25)},
        "tails": {"rotation": sway(W, 0, 4.0, base=2.0, phase=0.25)}}, True)
    return {"idle": idle, "walk": walk}


def ash_armor_anims():
    """Пепельные латы (п. 4.110, 4.115): уголь у грудины тлеет — дышит неровно (два вздоха разной силы); рваная ткань
    сзади колышется, на ходу полощется."""
    L, W = 4.0, 0.55
    coal = {0.0: (1, 1, 1), 0.9: (1.14, 1.14, 1.14), 1.6: (1.04, 1.04, 1.04), 2.4: (1.2, 1.2, 1.2), 4.0: (1, 1, 1)}
    idle = anim(L, {"coal": {"scale": coal}, "tabard_b": {"rotation": sway(L, 0, 1.6, base=1.6)}}, True)
    walk = anim(W, {"tabard_b": {"rotation": sway(W, 0, 4.0, base=3.0, phase=0.2)}}, True)
    return {"idle": idle, "walk": walk}


def frost_helm_anims():
    """Венец Инеевого оленя (п. 4.110, 4.115): ледяной камень медленно дышит, бусины на шнурках качаются вразнобой."""
    L, W = 6.0, 0.55
    idle = anim(L, {"ice_gem": {"scale": pulse(L, 1.15, 1)}, "tie_r": {"rotation": sway(L, 0, 5.0)},
                    "tie_l": {"rotation": sway(L, 0, 5.0, phase=0.35)}}, True)
    walk = anim(W, {"tie_r": {"rotation": sway(W, 0, 16.0)}, "tie_l": {"rotation": sway(W, 0, 16.0, phase=0.3)}}, True)
    return {"idle": idle, "walk": walk}


def lynx_hood_anims():
    """Капюшон Лунной рыси (п. 4.110): уши изредка вздрагивают — то одно, то другое; хвостик на спине качается."""
    L, W = 5.0, 0.55
    ear_r = {0.0: (0, 0, 0), 1.2: (0, 0, 0), 1.32: (-8, 0, -6), 1.5: (0, 0, 0), 5.0: (0, 0, 0)}
    ear_l = {0.0: (0, 0, 0), 3.4: (0, 0, 0), 3.52: (-8, 0, 6), 3.7: (0, 0, 0), 3.82: (-5, 0, 4), 4.0: (0, 0, 0), 5.0: (0, 0, 0)}
    idle = anim(L, {"ear_r": {"rotation": ear_r}, "ear_l": {"rotation": ear_l},
                    "drape": {"rotation": sway(L, 2, 1.5)}, "charm": {"rotation": sway(L, 0, 6.0)}}, True)
    walk = anim(W, {"drape": {"rotation": sway(W, 0, 4.0, base=2.0)}, "charm": {"rotation": sway(W, 0, 18.0)}}, True)
    return {"idle": idle, "walk": walk}


def bruin_mantle_anims():
    """Накидка Медовика (п. 4.110): накидка колышется волной, как плащ Звёздного серебра; янтарь дышит."""
    L, W = 7.0, 0.55
    idle = anim(L, {
        "amber": {"scale": pulse(L, 1.12, 1)}, "paw_r": {"rotation": sway(L, 0, 1.5)}, "paw_l": {"rotation": sway(L, 0, 1.5, phase=0.3)},
        "cape": {"rotation": sway(L, 0, 1.2, base=1.0)},
        "cape_mid": {"rotation": sway(L, 0, 1.6, base=0.8, phase=0.2)},
        "cape_low": {"rotation": sway(L, 0, 2.4, base=0.8, phase=0.4)}}, True)
    walk = anim(W, {
        "cape": {"rotation": sway(W, 0, 2.5, base=2.0)},
        "cape_mid": {"rotation": sway(W, 0, 4.0, base=1.0, phase=0.25)},
        "cape_low": {"rotation": sway(W, 0, 6.0, base=1.0, phase=0.5)}}, True)
    return {"idle": idle, "walk": walk}


# броня → (папка geo/animations, ключевые кадры); оружие и инструменты пишет tools/GenPixelGear.py (п. 4.122)
GEAR = {}
GEAR["ether_steel_armor"] = ("armor", lambda: armor_anims(False))
GEAR["void_armor"] = ("armor", lambda: armor_anims(True))
GEAR["starsilver_armor"] = ("armor", star_armor_anims)
GEAR["arcanist_armor"] = ("armor", arcanist_armor_anims)
GEAR["ash_armor"] = ("armor", ash_armor_anims)
GEAR["frost_antler_helm"] = ("armor", frost_helm_anims)
GEAR["lynx_hood"] = ("armor", lynx_hood_anims)
GEAR["bruin_mantle"] = ("armor", bruin_mantle_anims)


# ---------- совпадающие грани (п. 4.63) ----------
# Две грани в одной плоскости, смотрящие в одну сторону и перекрывающиеся, рисуются «наперегонки» — пиксели мигают
# (z-fighting). Перед записью модели такие пары разводятся: грань меньшего кубика сдвигается на COPLANAR_EPS — внутрь,
# если он сидит внутри большего (конец рукояти в обухе), иначе наружу (накладка поверх).
COPLANAR_EPS = 0.02


def _rot(r):
    x, y, z = [math.radians(a) for a in r]
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    Rx = [[1, 0, 0], [0, cx, -sx], [0, sx, cx]]
    Ry = [[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]]
    Rz = [[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]

    def mm(A, B):
        return [[sum(A[i][k] * B[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
    return mm(Rz, mm(Ry, Rx))


def _affine(R, p):
    """4×4: поворот R вокруг точки p."""
    Rp = [sum(R[i][k] * p[k] for k in range(3)) for i in range(3)]
    return [R[0] + [p[0] - Rp[0]], R[1] + [p[1] - Rp[1]], R[2] + [p[2] - Rp[2]], [0, 0, 0, 1]]


def _mul(A, B):
    return [[sum(A[i][k] * B[k][j] for k in range(4)) for j in range(4)] for i in range(4)]


def _apply(M, v):
    return [sum(M[i][k] * v[k] for k in range(3)) + M[i][3] for i in range(3)]


def _inv(M):
    R = [[M[j][i] for j in range(3)] for i in range(3)]  # ортонормальная часть
    t = [-sum(R[i][k] * M[k][3] for k in range(3)) for i in range(3)]
    return [R[0] + [t[0]], R[1] + [t[1]], R[2] + [t[2]], [0, 0, 0, 1]]


FACE_NAMES = (("east", "west"), ("up", "down"), ("north", "south"))


def _faces(bones, cache=None):
    by = {b["name"]: b for b in bones}
    cache = {}

    def mat(name):
        if name not in cache:
            b = by[name]
            M = _affine(_rot(b.get("rotation", [0, 0, 0])), b.get("pivot", [0, 0, 0]))
            cache[name] = _mul(mat(b["parent"]), M) if b.get("parent") in by else M
        return cache[name]
    out = []
    for b in bones:
        for ci, c in enumerate(b.get("cubes", [])):
            key = (tuple(c["origin"]), tuple(c["size"]))
            if cache is not None and id(c) in cache and cache[id(c)][0] == key:      # п. 4.153: кубик не двигали — грани те же
                out += cache[id(c)][1]
                continue
            first = len(out)
            inf = c.get("inflate", 0.0)
            lo = [c["origin"][k] - inf for k in range(3)]
            hi = [c["origin"][k] + c["size"][k] + inf for k in range(3)]
            T = _mul(mat(b["name"]), _affine(_rot(c["rotation"]), c.get("pivot", [0, 0, 0]))) if any(c.get("rotation", ())) else mat(b["name"])
            for axis in range(3):
                a1, a2 = [k for k in range(3) if k != axis]
                if (hi[a1] - lo[a1]) * (hi[a2] - lo[a2]) <= 1e-9 or not any(f in c["uv"] for f in FACE_NAMES[axis]):
                    continue
                for side in (-1, 1):
                    pts = []
                    for (u, v) in ((0, 0), (1, 0), (1, 1), (0, 1)):
                        q = [0.0, 0.0, 0.0]
                        q[axis] = hi[axis] if side > 0 else lo[axis]
                        q[a1] = lo[a1] if u == 0 else hi[a1]
                        q[a2] = lo[a2] if v == 0 else hi[a2]
                        pts.append(_apply(T, q))
                    n = [T[i][axis] * side for i in range(3)]
                    area = (hi[a1] - lo[a1]) * (hi[a2] - lo[a2])
                    out.append({"bone": b["name"], "ci": ci, "cube": c, "axis": axis, "side": side, "n": n, "pts": pts,
                                "area": area, "T": T, "lo": lo, "hi": hi})
            if cache is not None:
                cache[id(c)] = (key, out[first:])
    return out


def _clip(poly, a, b):
    def inside(p):
        return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= -1e-9

    def cut(p, q):
        x1, y1, x2, y2, x3, y3, x4, y4 = p[0], p[1], q[0], q[1], a[0], a[1], b[0], b[1]
        den = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4)
        t = ((x1 - x3) * (y3 - y4) - (y1 - y3) * (x3 - x4)) / den
        return (x1 + t * (x2 - x1), y1 + t * (y2 - y1))
    out = []
    for i in range(len(poly)):
        cur, prev = poly[i], poly[i - 1]
        if inside(cur):
            if not inside(prev):
                out.append(cut(prev, cur))
            out.append(cur)
        elif inside(prev):
            out.append(cut(prev, cur))
    return out


def _overlap(f, g):
    n = f["n"]
    o = f["pts"][0]
    u = [f["pts"][1][k] - o[k] for k in range(3)]
    lu = math.sqrt(sum(x * x for x in u))
    u = [x / lu for x in u]
    v = [n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]]

    def flat(pts):
        P = [(sum((p[k] - o[k]) * u[k] for k in range(3)), sum((p[k] - o[k]) * v[k] for k in range(3))) for p in pts]
        s = sum(P[i][0] * P[i - 1][1] - P[i - 1][0] * P[i][1] for i in range(len(P)))
        return P if s < 0 else P[::-1]
    poly, Q = flat(f["pts"]), flat(g["pts"])
    for k in range(len(Q)):
        if not poly:
            return 0.0
        poly = _clip(poly, Q[k - 1], Q[k])
    if len(poly) < 3:
        return 0.0
    return 0.5 * abs(sum(poly[i][0] * poly[i - 1][1] - poly[i - 1][0] * poly[i][1] for i in range(len(poly))))


def _kits(bones):
    """Кость → чья это вещь (kit_<ядро>…): вещи разных ядер голема вместе не видны (п. 4.113), их грани не мерцают."""
    by, out = {b["name"]: b for b in bones}, {}
    for b in bones:
        up = b
        while up is not None and not up["name"].startswith("kit_"):
            up = by.get(up.get("parent"))
        if up is not None:
            out[b["name"]] = up["name"].split("_")[1]
    return out


def coplanar_pairs(bones, cache=None):
    """Пары совпадающих граней. Кандидатов отбирает numpy (с запасом по допускам), решает прежняя точная проверка; порядок
    пар — тот же (i, потом j), от него зависит, какую грань сдвинут. П. 4.113: у голема ~5800 граней, перебор всех пар на
    чистом Python шёл больше 10 минут."""
    fs = _faces(bones, cache)
    if not fs:
        return []
    N = np.array([f["n"] for f in fs], dtype=float)
    D = np.einsum("ij,ij->i", N, np.array([f["pts"][0] for f in fs], dtype=float))
    kits = _kits(bones)
    pairs = []
    # п. 4.153: плоскости отсортированы по расстоянию от начала — рядом по этому числу всего несколько граней, и у модели
    # на 20 тысяч граней проход идёт секунду, а не полминуты
    order = np.argsort(D, kind="stable")
    ranks = D[order]
    lo, hi = np.searchsorted(ranks, D - 1.2e-4), np.searchsorted(ranks, D + 1.2e-4, side="right")
    lo2, hi2 = np.searchsorted(ranks, -D - 1.2e-4), np.searchsorted(ranks, -D + 1.2e-4, side="right")
    for i in range(len(fs) - 1):
        f = fs[i]
        near = np.concatenate([order[lo[i]:hi[i]], order[lo2[i]:hi2[i]]])
        near = np.unique(near[near > i])
        if not len(near):
            continue
        dots = N[near] @ N[i]
        near = near[((dots > 0.99989) & (np.abs(D[near] - D[i]) <= 1.1e-4)) | ((dots < -0.99989) & (np.abs(D[near] + D[i]) <= 1.1e-4))] - i - 1
        if not len(near):
            continue
        d = sum(f["n"][k] * f["pts"][0][k] for k in range(3))
        for j in near:
            g = fs[i + 1 + int(j)]
            if g["cube"] is f["cube"] or kits.get(f["bone"], "") != kits.get(g["bone"], "") and f["bone"] in kits and g["bone"] in kits:
                continue
            dot = sum(f["n"][k] * g["n"][k] for k in range(3))
            dg = sum(g["n"][k] * g["pts"][0][k] for k in range(3))
            # одна сторона — как раньше; навстречу (п. 4.65) — GeckoLib рисует броню и снаряжение без отсечения задних
            # граней, и спина накладки, прижатой к пластине, мерцала с лицом пластины шахматкой
            if dot > 0.9999 and abs(dg - d) <= 1e-4:
                if _overlap(f, g) > 0.01:
                    pairs.append((f, g, False))
            elif dot < -0.9999 and abs(dg + d) <= 1e-4:
                if _overlap(f, g) > 0.01:
                    pairs.append((f, g, True))
    return pairs


def separate_coplanar(name, bones):
    """Разводит совпадающие грани; возвращает, сколько граней сдвинуто."""
    moved = 0
    touching, cache = set(), {}  # копится за все проходы
    for turn_no in range(40):  # до п. 4.113 хватало шести
        pairs = coplanar_pairs(bones, cache)
        if not pairs:
            return moved
        done = set()
        # грани, прижатые к соседу «навстречу»: их можно только отводить внутрь — выдвинутая наружу (по правилу
        # «одна сторона») грань снова упёрлась бы в соседа, и правила гоняли бы её туда-обратно
        touching |= {(id(x["cube"]), x["axis"], x["side"]) for f, g, facing in pairs if facing for x in (f, g)}
        for f, g, facing in pairs:
            small, big = (f, g) if f["area"] <= g["area"] else (g, f)
            key = (id(small["cube"]), small["axis"], small["side"])
            if key in done:
                continue
            done.add(key)
            c, k, side = small["cube"], small["axis"], small["side"]
            # середина меньшего кубика внутри большего — его грань прячется внутрь, иначе выходит наружу
            mid = _apply(small["T"], [(small["lo"][a] + small["hi"][a]) / 2 for a in range(3)])
            loc = _apply(_inv(big["T"]), mid)
            inner = all(big["lo"][a] - 1e-6 <= loc[a] <= big["hi"][a] + 1e-6 for a in range(3)) and c["size"][k] > 4 * COPLANAR_EPS
            step = -COPLANAR_EPS if inner else COPLANAR_EPS
            if (facing or (id(c), k, side) in touching) and c["size"][k] > 4 * COPLANAR_EPS:
                step = -COPLANAR_EPS  # спина к лицу: грань отходит на 0,02 — зазор не виден, мерцание пропадает
            if turn_no > 9:
                step *= 1.0 + 0.45 * (turn_no % 3)  # п. 4.160: равные шаги гоняли пару граней по кругу
            o, s = list(c["origin"]), list(c["size"])
            if side > 0:
                s[k] = round(s[k] + step, 4)
            else:
                o[k] = round(o[k] - step, 4)
                s[k] = round(s[k] + step, 4)
            c["origin"], c["size"] = o, s
            moved += 1
    left = coplanar_pairs(bones)
    assert not left, f"{name}: остались совпадающие грани: {len(left)} — " + "; ".join(
        f"{f['cube']['origin']}+{f['cube']['size']} / {g['cube']['origin']}+{g['cube']['size']} ось {f['axis']}"
        for f, g, _ in left[:4])
    return moved


# ---------- п. 4.125: Королева Улья и страж улья ----------
# Поза покоя — в самой модели, кадры — добавка к ней. Крылья трепещут в «ambient»; в сценах, где они сами что-то делают
# (вихрь, пике, оглушение, гибель), их ведёт сцена.
def flutter(t0, t1, base=(0, 0, 0), amp=(6, 28, 10), period=0.2):
    """Трепет крыльев от t0 до t1 вокруг base — для сцен, что перекрывают ambient."""
    out, k, t = {}, 0, t0
    while t < t1 - 1e-6:
        s = (0, 1, 0, -1)[k % 4]
        out[round(t, 3)] = tuple(b + a * s for a, b in zip(amp, base)) + ("l",)
        t, k = t + period / 4, k + 1
    return out


def act(L, spec):
    """Действие: где не сказано иначе, начало и конец — поза покоя."""
    for ch in spec.values():
        for kind, frames in ch.items():
            rest = (1, 1, 1) if kind == "s" else (0, 0, 0)
            frames.setdefault(0, rest)
            frames.setdefault(L, rest)
    return boss_stages.stage(L, spec, hold=False)


def queen_right(frames):
    """Правая лапа со скипетром: {t: (плечо, локоть, наклон скипетра)}; скипетр сам гасит наклон лапы и стоит отвесно."""
    return {"arm_r": {"r": {t: f[0] for t, f in frames.items()}}, "arm2_r": {"r": {t: f[1] for t, f in frames.items()}},
            "scepter": {"r": {t: (f[2] - f[0][0] - f[1][0], 0, 0) + tuple(f[0][3:]) for t, f in frames.items()}}}


def queen_anims():
    u, a = boss_stages.u, {}
    # ---------- всегда: крылья, усики, висящие лапы, дыхание брюшка, ворот, восковые щиты по кругу ----------
    L = 6.0
    amb = {"mantle": {"rotation": lin({0: (0, 0, 0), L: (0, 120, 0)})},
           "abd1": {"scale": scl(osc(L, (0.02, 0.012, 0.02), base=(1, 1, 1), cycles=3), "linear")}}
    both(osc(L, (6, 28, 10), cycles=30, n=4), "wing", amb, fn=lin)
    both(osc(L, (5, 24, 8), phase=0.2, cycles=30, n=4), "hindwing", amb, fn=lin)
    both(osc(L, (0, 26, 0), cycles=40, n=4), "swing", amb, fn=lin)
    both(osc(L, (7, 0, 5), cycles=3), "antenna", amb, fn=lin)
    both(osc(L, (10, 0, 0), phase=0.2, cycles=3), "antenna2", amb, fn=lin)
    both(osc(L, (5, 0, 3), cycles=2), "hind", amb, fn=lin)
    both(osc(L, (8, 0, 0), phase=0.15, cycles=2), "hind2", amb, fn=lin)
    for i in range(7):
        amb[f"collar_{i}"] = {"rotation": lin(osc(L, (2.5, 0, 0), phase=0.08 * abs(i - 3), cycles=2))}
    for i in range(6):
        amb[f"shield_{i}"] = {"position": pos(osc(L, (0, 0.6, 0), phase=i / 6, cycles=2), "linear")}
    a["ambient"] = anim(L, amb, True)
    # ---------- покой и полёт ----------
    L = 3.0
    b = {"root": {"position": pos(osc(L, (0, 1.1, 0)), "linear")}, "torso": {"rotation": rot({0: (0, -2, 0), 1.5: (2.5, 2, 0), L: (0, -2, 0)})},
         "neck": {"rotation": rot({0: (0, 2, 0), 1.5: (3, -2, 0), L: (0, 2, 0)})}, "abd0": {"rotation": rot({0: (0, 0, 0), 1.5: (-4, 0, 0), L: (0, 0, 0)})},
         "abd3": {"rotation": rot({0: (0, 0, 0), 1.7: (-5, 0, 0), L: (0, 0, 0)})}, "arm_r": {"rotation": rot({0: (0, 0, 0), 1.5: (-3, 0, 2), L: (0, 0, 0)})},
         "scepter": {"rotation": rot({0: (0, 0, 0), 1.5: (3, 0, 0), L: (0, 0, 0)})}, "arm_l": {"rotation": rot({0: (0, 0, 0), 1.6: (-6, 0, -4), L: (0, 0, 0)})},
         "arm2_l": {"rotation": rot({0: (0, 0, 0), 1.6: (6, 0, 0), L: (0, 0, 0)})}}
    both({0: (0, 0, 0), 1.4: (4, 0, 3), L: (0, 0, 0)}, "mid", b)
    a["idle"] = anim(L, b, True)
    L = 1.2
    b = {"root": {"position": pos(osc(L, (0, 0.8, 0)), "linear")}, "torso": {"rotation": rot({0: (17, 0, 0), 0.6: (20, 0, 0), L: (17, 0, 0)})},
         "neck": {"rotation": rot({0: (-15, 0, 0), 0.6: (-17, 0, 0), L: (-15, 0, 0)})}, "abd0": {"rotation": rot({0: (14, 0, 0), 0.6: (19, 0, 0), L: (14, 0, 0)})},
         "abd3": {"rotation": rot({0: (8, 0, 0), 0.7: (13, 0, 0), L: (8, 0, 0)})}, "arm_r": {"rotation": rot({0: (-10, 0, 4), 0.6: (-14, 0, 4), L: (-10, 0, 4)})},
         "scepter": {"rotation": rot({0: (4, 0, 0), 0.6: (8, 0, 0), L: (4, 0, 0)})}, "arm_l": {"rotation": rot({0: (14, 0, 4), 0.6: (18, 0, 4), L: (14, 0, 4)})},
         "arm2_l": {"rotation": rot({0: (-16, 0, 0), L: (-16, 0, 0)})}}
    both({0: (16, 0, -4), L: (16, 0, -4)}, "mid", b)
    a["walk"] = anim(L, b, True)
    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: (0, 0, 0), 0.1: (-9, 0, 3), 0.35: (0, 0, 0)})}, "neck": {"rotation": rot({0: (0, 0, 0), 0.1: (-13, 0, -4), 0.35: (0, 0, 0)})},
                            "abd0": {"rotation": rot({0: (0, 0, 0), 0.12: (-12, 0, 0), 0.35: (0, 0, 0)})}})
    # ---------- укол: отвела брюшко — и жало вперёд снизу (кадр 0,45) ----------
    a["attack"] = act(0.95, {
        "root": {"p": {0.28: (0, -1, 3), 0.45: (0, 1.5, -8, "q"), 0.6: (0, 1.5, -8)}}, "torso": {"r": {0.28: (16, 0, 0), 0.45: (-26, 0, 0, "q"), 0.6: (-24, 0, 0)}},
        "neck": {"r": {0.28: (-12, 0, 0), 0.45: (24, 0, 0), 0.6: (22, 0, 0)}}, "abd0": {"r": {0.28: (20, 0, 0), 0.45: (-70, 0, 0, "q"), 0.6: (-66, 0, 0)}},
        "abd2": {"r": {0.28: (8, 0, 0), 0.45: (-6, 0, 0), 0.6: (-6, 0, 0)}}, "abd3": {"r": {0.28: (10, 0, 0), 0.45: (-8, 0, 0), 0.6: (-8, 0, 0)}},
        "sting": {"r": {0.45: (14, 0, 0), 0.6: (14, 0, 0)}, "s": {0.28: (1, 0.8, 1), 0.45: (1.2, 1.7, 1.2), 0.62: (1.2, 1.6, 1.2)}},
        "arm_l": {"r": {0.28: (20, 0, -10), 0.45: (-20, 0, -26), 0.6: (-18, 0, -26)}}, "mid*": {"r": {0.45: (10, 0, 30), 0.6: (10, 0, 30)}},
        **queen_right({0.28: ((16, 0, 6), (-10, 0, 0), 8), 0.45: ((-10, 0, 26), (10, 0, 0), -14), 0.6: ((-10, 0, 26), (10, 0, 0), -14)})})
    # ---------- веер жал: брюшко подано вперёд, три толчка (0,5; 0,8; 1,1) — жало каждый раз вырастает заново ----------
    aim, kick = {}, {}
    sting = {0.35: (1.1, 1.3, 1.1)}
    for t in (0.5, 0.8, 1.1):
        aim[t], aim[round(t + 0.07, 2)], aim[round(t + 0.22, 2)] = (-64, 0, 0), (-50, 0, 0, "o"), (-62, 0, 0)
        kick[t], kick[round(t + 0.07, 2)], kick[round(t + 0.22, 2)] = (0, 1, -3), (0, 0.4, 1.5, "o"), (0, 1, -3)
        sting[t], sting[round(t + 0.05, 2)], sting[round(t + 0.2, 2)] = (1.2, 1.6, 1.2), (0.6, 0.1, 0.6), (1.1, 1.3, 1.1, "b")
    a["volley"] = act(1.7, {
        "root": {"p": kick}, "abd0": {"r": {0.35: (-60, 0, 0), **aim}}, "sting": {"r": {0.35: (12, 0, 0), 1.4: (12, 0, 0)}, "s": sting},
        "torso": {"r": {0.35: (-22, 0, 0), 1.35: (-22, 0, 0)}}, "neck": {"r": {0.35: (22, 0, 0), 1.35: (22, 0, 0)}}, "abd3": {"r": {0.35: (-6, 0, 0), 1.35: (-6, 0, 0)}},
        "arm_l": {"r": {0.35: (-14, 0, -30), 1.35: (-14, 0, -30)}}, "mid*": {"r": {0.35: (6, 0, 34), 1.35: (6, 0, 34)}},
        **queen_right({0.35: ((-6, 0, 24), (8, 0, 0), -10), 1.35: ((-6, 0, 24), (8, 0, 0), -10)})})
    # ---------- комья мёда: набрала — и три плевка (0,5; 0,7; 0,9), голова ведёт слева направо ----------
    a["spit"] = act(1.4, {
        "torso": {"r": {0.35: (-12, 0, 0), 0.5: (12, -10, 0, "q"), 0.7: (12, 0, 0), 0.9: (12, 10, 0), 1.1: (6, 0, 0)}},
        "neck": {"r": {0.35: (-26, 0, 0), 0.5: (20, -14, 0, "q"), 0.6: (4, -7, 0), 0.7: (20, 0, 0, "q"), 0.8: (4, 7, 0), 0.9: (20, 14, 0, "q"), 1.1: (4, 0, 0)}},
        "mand*": {"r": {0.35: (0, 0, 6), 0.5: (-14, 0, 34), 0.6: (0, 0, 10), 0.7: (-14, 0, 34), 0.8: (0, 0, 10), 0.9: (-14, 0, 34), 1.1: (0, 0, 4)}},
        "abd0": {"r": {0.35: (-22, 0, 0), 0.5: (12, 0, 0), 0.9: (12, 0, 0)}}, "abd2": {"s": {0.35: (1.09, 1, 1.09), 0.5: (0.95, 1.02, 0.95), 0.9: (0.95, 1.02, 0.95)}},
        "arm_l": {"r": {0.35: (16, 0, -14), 0.5: (30, 0, -20), 0.9: (30, 0, -20)}}, **queen_right({0.35: ((12, 0, 12), (-8, 0, 0), 0), 0.5: ((22, 0, 18), (0, 0, 0), 6), 0.9: ((22, 0, 18), (0, 0, 0), 6)})})
    # ---------- пике: рывок вверх (0–0,9), замерла и целит вниз (до 1,5), сложила крылья — жалом в пол (1,8), отлипает ----------
    a["dive"] = act(2.6, {
        "root": {"p": {0.18: (0, 4, 0), 0.4: (0, -3, 0, "o"), 1.8: (0, 0, 0), 1.88: (0, 5, 0, "o"), 2.15: (0, 3, 0)}, "s": {1.5: (1, 1, 1), 1.72: (0.92, 1.12, 0.92), 1.88: (1.12, 0.84, 1.12, "o"), 2.15: (1, 1, 1)}},
        "torso": {"r": {0.18: (18, 0, 0), 0.4: (-10, 0, 0), 0.9: (6, 0, 0), 1.35: (30, 0, 0), 1.5: (28, 0, 0), 1.72: (-4, 0, 0, "q"), 1.88: (22, 0, 0, "o"), 2.15: (14, 0, 0)}},
        "neck": {"r": {0.18: (10, 0, 0), 0.4: (-24, 0, 0), 0.9: (10, 0, 0), 1.35: (30, 0, 0), 1.5: (30, 0, 0), 1.72: (26, 0, 0), 1.88: (30, 0, 0), 2.15: (-6, 0, 0)}},
        "abd0": {"r": {0.18: (-20, 0, 0), 0.4: (16, 0, 0), 0.9: (0, 0, 0), 1.35: (-56, 0, 0), 1.5: (-60, 0, 0), 1.72: (-34, 0, 0, "q"), 1.88: (-20, 0, 0), 2.15: (-26, 0, 0)}},
        "abd1": {"r": {1.5: (0, 0, 0), 1.72: (14, 0, 0), 2.15: (10, 0, 0)}}, "abd2": {"r": {1.5: (0, 0, 0), 1.72: (18, 0, 0), 2.15: (12, 0, 0)}}, "abd3": {"r": {1.5: (0, 0, 0), 1.72: (22, 0, 0), 2.15: (14, 0, 0)}},
        "sting": {"r": {1.5: (0, 0, 0), 1.72: (16, 0, 0), 2.15: (10, 0, 0)}, "s": {1.35: (1, 1, 1), 1.5: (1.4, 1.9, 1.4), 2.0: (1.4, 1.7, 1.4)}},
        "wing*": {"r": {**flutter(0.05, 1.5, (0, 4, 8), (8, 34, 14), 0.16), 1.6: (0, 50, 30), 1.76: (0, 58, 36), 1.88: (0, -10, -12, "o"), **flutter(2.0, 2.55, (0, 0, 4))}},
        "hindwing*": {"r": {**flutter(0.09, 1.5, (0, 4, 4), (8, 30, 10), 0.16), 1.6: (0, 50, 40), 1.76: (0, 58, 46), 1.88: (0, -10, -8, "o"), **flutter(2.04, 2.55)}},
        "arm_l": {"r": {0.4: (24, 0, 8), 1.35: (-30, 0, -20), 1.72: (30, 0, 6), 1.88: (-24, 0, -30), 2.15: (-10, 0, -10)}}, "mid*": {"r": {0.4: (20, 0, 0), 1.35: (-10, 0, 24), 1.72: (24, 0, -6), 1.88: (-6, 0, 30)}},
        "hind*": {"r": {0.4: (16, 0, 0), 1.35: (-30, 0, 16), 1.72: (30, 0, -10), 1.88: (-30, 0, 26), 2.15: (-10, 0, 10)}},
        **queen_right({0.4: ((20, 0, 0), (0, 0, 0), 16), 1.35: ((-30, 0, 16), (20, 0, 0), 20), 1.72: ((24, 0, 0), (10, 0, 0), 30), 1.88: ((-10, 0, 24), (0, 0, 0), 0), 2.15: ((0, 0, 8), (0, 0, 0), 0)})})
    # ---------- зов роя: скипетр к небу (0,6), описывает круг ----------
    a["call"] = act(1.6, {
        "torso": {"r": {0.25: (10, 0, 0), 0.6: (-12, 0, 0), 1.2: (-10, 0, 0)}}, "neck": {"r": {0.25: (12, 0, 0), 0.6: (-22, 0, 0), 1.2: (-18, 0, 0)}}, "abd0": {"r": {0.25: (12, 0, 0), 0.6: (-16, 0, 0), 1.2: (-12, 0, 0)}},
        "mand*": {"r": {0.6: (0, 0, 24), 0.75: (0, 0, 10), 0.9: (0, 0, 24), 1.05: (0, 0, 10), 1.2: (0, 0, 20)}}, "arm_l": {"r": {0.25: (-10, 0, 0), 0.6: (-30, 0, -40), 1.2: (-26, 0, -38)}},
        "scepter_head": {"s": {0.5: (1, 1, 1), 0.62: u(1.3), 1.2: u(1.15)}},
        **queen_right({0.25: ((16, 0, 0), (-20, 0, 0), 14), 0.6: ((-112, 0, 6), (36, 0, 0), 0), 0.8: ((-116, 0, 16), (36, 0, 0), -10), 1.0: ((-110, 0, -4), (36, 0, 0), 10), 1.2: ((-112, 0, 6), (36, 0, 0), 0)})})
    # ---------- вихрь: упёрлась в воздух, крылья бьют широко (0,5–2,9) ----------
    a["gale"] = act(3.3, {
        "root": {"p": {0.4: (0, 0, 4), 0.7: (0, -1, 2), 2.8: (0, -1, 2)}}, "torso": {"r": {0.4: (22, 0, 0), 0.7: (-14, 0, 0), 2.8: (-12, 0, 0)}}, "neck": {"r": {0.4: (-8, 0, 0), 0.7: (16, 0, 0), 2.8: (14, 0, 0)}},
        "abd0": {"r": {0.4: (24, 0, 0), 0.7: (-30, 0, 0), 1.4: (-24, 0, 0), 2.1: (-32, 0, 0), 2.8: (-26, 0, 0)}},
        "wing*": {"r": {0.25: (0, -30, 14), 0.4: (0, -44, 20), **flutter(0.5, 2.9, (0, 10, 4), (10, 52, 18), 0.24), 3.0: (0, 0, 0)}},
        "hindwing*": {"r": {0.25: (0, -30, 10), 0.4: (0, -40, 14), **flutter(0.54, 2.9, (0, 10, 2), (8, 46, 14), 0.24), 3.0: (0, 0, 0)}},
        "collar": {"r": {0.7: (-14, 0, 0), 2.8: (-14, 0, 0)}}, "arm_l": {"r": {0.4: (20, 0, 0), 0.7: (-24, 0, -34), 2.8: (-20, 0, -32)}}, "mid*": {"r": {0.7: (0, 0, 30), 2.8: (0, 0, 28)}},
        "hind*": {"r": {0.7: (-26, 0, 20), 2.8: (-22, 0, 18)}}, **queen_right({0.4: ((14, 0, 0), (0, 0, 0), 0), 0.7: ((-14, 0, 30), (0, 0, 0), -16), 2.8: ((-12, 0, 28), (0, 0, 0), -14)})})
    # ---------- восковой покров: сжалась, щиты вырастают из воска по одному и встают кругом (к 1,6) ----------
    wax = {"torso": {"r": {0.4: (26, 0, 0), 1.0: (28, 0, 0), 1.4: (-10, 0, 0), 1.8: (-8, 0, 0)}}, "neck": {"r": {0.4: (26, 0, 0), 1.0: (28, 0, 0), 1.4: (-14, 0, 0), 1.8: (-10, 0, 0)}},
           "abd0": {"r": {0.4: (-58, 0, 0), 1.0: (-62, 0, 0), 1.4: (-6, 0, 0)}}, "arm_l": {"r": {0.4: (-24, 0, 20), 1.0: (-26, 0, 22), 1.4: (-10, 0, -40), 1.8: (-8, 0, -36)}},
           "mid*": {"r": {0.4: (-10, 0, -8), 1.0: (-10, 0, -8), 1.4: (0, 0, 34), 1.8: (0, 0, 30)}},
           **queen_right({0.4: ((-24, 0, -14), (-10, 0, 0), 0), 1.0: ((-26, 0, -14), (-10, 0, 0), 0), 1.4: ((-14, 0, 32), (0, 0, 0), -10), 1.8: ((-12, 0, 28), (0, 0, 0), -8)})}
    for i in range(6):
        t = round(0.35 + 0.17 * i, 2)
        wax[f"shield_{i}"] = {"s": {0: u(0), t: u(0), round(t + 0.3, 2): u(1.0, "b")}, "p": {0: (0, 6, 0), t: (0, 6, 0), round(t + 0.3, 2): (0, 0, 0)}}
    a["wax"] = act(2.1, wax)
    # ---------- покров растаял: рухнула на пол, крылья повисли, скипетр — подпорка (сидит до 3,4), встряхнулась ----------
    a["stagger"] = act(4.0, {
        "root": {"p": {0.12: (0, -1, 3), 0.4: (0, 6, 2, "q"), 0.52: (0, 4.5, 2), 0.66: (0, 6, 2), 3.3: (0, 6, 2), 3.6: (0, -2, 0, "o")}, "r": {0.12: (0, 0, 7), 0.4: (0, 0, -5), 1.2: (0, 0, 3), 2.2: (0, 0, -3), 3.2: (0, 0, 2)}},
        "torso": {"r": {0.12: (-16, 0, 0), 0.4: (26, 0, 0, "q"), 1.2: (22, 5, 0), 2.2: (28, -5, 0), 3.2: (26, 0, 0), 3.55: (-12, 0, 0, "o")}},
        "neck": {"r": {0.12: (-24, 0, 0), 0.4: (28, 0, 10), 1.2: (22, 0, -10), 2.2: (30, 0, 8), 3.2: (28, 0, 0), 3.42: (-10, 14, 0), 3.55: (-14, -14, 0), 3.7: (-6, 8, 0)}},
        "abd0": {"r": {0.12: (-20, 0, 0), 0.4: (34, 0, 0, "q"), 3.2: (34, 0, 0), 3.55: (-10, 0, 0)}}, "abd2": {"r": {0.4: (16, 0, 0), 3.2: (16, 0, 0)}}, "abd3": {"r": {0.4: (20, 0, 0), 3.2: (20, 0, 0)}}, "sting": {"r": {0.4: (14, 0, 0), 3.2: (14, 0, 0)}},
        "wing*": {"r": {0.12: (0, 20, 24), 0.4: (0, 34, -52, "q"), 0.55: (0, 30, -44), 0.7: (0, 34, -52), 1.6: (0, 30, -48), 1.68: (0, 20, -40), 1.76: (0, 34, -52), 2.6: (0, 32, -50), 3.2: (0, 34, -52), **flutter(3.35, 3.95, (0, 0, 0), (6, 34, 12), 0.16)}},
        "hindwing*": {"r": {0.12: (0, 20, 16), 0.4: (0, 30, -30, "q"), 0.55: (0, 26, -24), 0.7: (0, 30, -30), 3.2: (0, 30, -30), **flutter(3.39, 3.95, (0, 0, 0), (6, 30, 10), 0.16)}},
        "antenna*": {"r": {0.4: (-30, 0, -20), 3.2: (-28, 0, -18), 3.55: (10, 0, 0)}}, "arm_l": {"r": {0.12: (-30, 0, -40), 0.4: (6, 0, -6, "q"), 1.2: (-2, 0, -4), 2.2: (6, 0, -6), 3.2: (4, 0, -6), 3.55: (-24, 0, -30)}},
        "arm2_l": {"r": {0.4: (44, 0, 0), 3.2: (42, 0, 0)}}, "mid*": {"r": {0.4: (20, 0, 10), 3.2: (20, 0, 10)}}, "hind*": {"r": {0.4: (-36, 0, 20), 3.2: (-36, 0, 20)}}, "hind2*": {"r": {0.4: (-20, 0, 0), 3.2: (-20, 0, 0)}},
        "collar": {"r": {0.12: (-16, 0, 0), 0.5: (22, 0, 0), 3.2: (20, 0, 0), 3.55: (-10, 0, 0)}},
        **queen_right({0.12: ((-20, 0, 30), (0, 0, 0), 0), 0.4: ((-12, 0, 6), (18, 0, 0), -26), 3.2: ((-12, 0, 6), (18, 0, 0), -26), 3.55: ((-18, 0, 20), (0, 0, 0), 0)})})
    # ---------- танец сот: виляет брюшком и кружит восьмёркой, потом бьёт скипетром вниз (2,0) ----------
    wag = {0.2: (0, 0, 0)}
    for k in range(14):
        wag[round(0.3 + 0.1 * k, 2)] = (4, 0, 17 if k % 2 else -17, "l")
    a["comb"] = act(2.5, {
        "root": {"p": {0.3: (3, 0, 0), 0.65: (0, -1, -3), 1.0: (-3, 0, 0), 1.35: (0, -1, 3), 1.7: (0, 2, 0), 1.86: (0, -3, 0), 2.0: (0, 2, 0, "q"), 2.2: (0, 1, 0)},
                 "r": {0.3: (0, 26, 6), 0.65: (0, 0, 0), 1.0: (0, -26, -6), 1.35: (0, 0, 0)}},
        "abd0": {"r": {**wag, 1.72: (0, 0, 0), 1.86: (24, 0, 0), 2.0: (-20, 0, 0, "q"), 2.2: (-14, 0, 0)}}, "torso": {"r": {0.3: (8, 0, 0), 1.6: (8, 0, 0), 1.86: (-16, 0, 0), 2.0: (24, 0, 0, "q"), 2.2: (20, 0, 0)}},
        "neck": {"r": {0.3: (-6, 0, 8), 0.65: (-6, 0, -8), 1.0: (-6, 0, 8), 1.35: (-6, 0, -8), 1.86: (-16, 0, 0), 2.0: (12, 0, 0), 2.2: (10, 0, 0)}},
        "arm_l": {"r": {0.3: (-20, 0, -30), 1.0: (-10, 0, -44), 1.6: (-20, 0, -30), 1.86: (-60, 0, -20), 2.0: (4, 0, -30, "q")}}, "mid*": {"r": {0.3: (0, 0, 20), 1.6: (0, 0, 20)}},
        **queen_right({0.3: ((-10, 0, 14), (0, 0, 0), 0), 1.6: ((-10, 0, 14), (0, 0, 0), 0), 1.86: ((-104, 0, 8), (30, 0, 0), -20), 2.0: ((-22, 0, 8, "q"), (20, 0, 0, "q"), 16), 2.2: ((-20, 0, 8), (20, 0, 0), 14)})})
    # ---------- буря роя: свилась и кружится, скипетр над головой; рой сжимается к ней (до 3,6) ----------
    a["storm"] = act(4.0, {
        "root": {"p": {0.4: (0, 3, 0), 0.9: (0, -3, 0), 3.4: (0, -4, 0)}, "r": {0.4: (0, -30, 0), 0.9: (0, 60, 0, "q"), 3.3: (0, 1380, 0, "l"), 3.8: (0, 1440, 0, "o"), 4.0: (0, 1440, 0)}},
        "torso": {"r": {0.4: (16, 0, 0), 0.9: (-10, 0, 0), 3.4: (-10, 0, 0)}}, "neck": {"r": {0.4: (14, 0, 0), 0.9: (-20, 0, 0), 3.4: (-20, 0, 0)}}, "abd0": {"r": {0.4: (-40, 0, 0), 0.9: (-10, 0, 0), 3.4: (-10, 0, 0)}},
        "abd3": {"r": {0.9: (16, 0, 0), 3.4: (16, 0, 0)}}, "arm_l": {"r": {0.4: (-10, 0, 10), 0.9: (-110, 0, -20), 3.4: (-108, 0, -20)}}, "mid*": {"r": {0.9: (0, 0, 30), 3.4: (0, 0, 30)}}, "hind*": {"r": {0.9: (10, 0, 16), 3.4: (10, 0, 16)}},
        "scepter_head": {"s": {0.9: u(1.2), 1.5: u(1.05), 2.1: u(1.3), 2.7: u(1.1), 3.3: u(1.45)}}, **queen_right({0.4: ((10, 0, 0), (-10, 0, 0), 0), 0.9: ((-116, 0, 4), (40, 0, 0), 0), 3.4: ((-116, 0, 4), (40, 0, 0), 0)})})
    # ---------- рёв (смена фазы): жвалы врозь, ворот веером, крылья вверх ----------
    roar = {"torso": {"r": {0.25: (16, 0, 0), 0.5: (-16, 0, 0), 1.3: (-14, 0, 0)}}, "neck": {"r": {0.25: (16, 0, 0), 0.5: (-26, 0, 0), 0.7: (-22, 0, 3), 0.9: (-26, 0, -3), 1.1: (-22, 0, 3), 1.3: (-22, 0, 0)}},
            "mand*": {"r": {0.25: (0, 0, -6), 0.5: (-10, 0, 40), 1.3: (-8, 0, 36)}}, "abd0": {"r": {0.25: (20, 0, 0), 0.5: (-34, 0, 0), 1.3: (-30, 0, 0)}}, "collar": {"r": {0.5: (-18, 0, 0), 1.3: (-16, 0, 0)}, "s": {0.5: u(1.18), 1.3: u(1.15)}},
            "wing*": {"r": {0.25: (0, 30, -10), **flutter(0.45, 1.35, (0, -8, 26), (4, 16, 8), 0.16)}}, "hindwing*": {"r": {0.25: (0, 30, -10), **flutter(0.49, 1.35, (0, -8, 10), (4, 14, 6), 0.16)}},
            "arm_l": {"r": {0.25: (-6, 0, 10), 0.5: (-20, 0, -44), 1.3: (-18, 0, -40)}}, "mid*": {"r": {0.5: (0, 0, 36), 1.3: (0, 0, 32)}}, "hind*": {"r": {0.5: (-20, 0, 24), 1.3: (-16, 0, 20)}},
            **queen_right({0.25: ((-6, 0, -8), (-6, 0, 0), 0), 0.5: ((-18, 0, 36), (0, 0, 0), -16), 1.3: ((-16, 0, 34), (0, 0, 0), -14)})}
    a["roar"] = act(1.7, roar)
    # ---------- причуды: чистит усик; гудит и покачивает скипетром ----------
    a["preen"] = act(2.6, {
        "arm_l": {"r": {0.5: (-92, 0, 30), 0.8: (-80, 0, 26), 1.1: (-96, 0, 30), 1.4: (-80, 0, 26), 1.7: (-96, 0, 30), 2.1: (-60, 0, 14)}}, "arm2_l": {"r": {0.5: (-34, 0, 0), 0.8: (-20, 0, 0), 1.1: (-38, 0, 0), 1.4: (-20, 0, 0), 1.7: (-38, 0, 0)}},
        "neck": {"r": {0.5: (12, 0, -14), 1.7: (14, 0, -16)}}, "antenna_l": {"r": {0.5: (30, 0, 10), 0.8: (40, 0, 14), 1.1: (28, 0, 8), 1.4: (40, 0, 14), 1.7: (28, 0, 8), 1.95: (-8, 0, 0)}}, "torso": {"r": {0.5: (4, 0, -4), 1.7: (4, 0, -4)}}})
    a["hum"] = act(2.4, {
        "torso": {"r": {0.4: (0, 0, 5), 1.0: (0, 0, -5), 1.6: (0, 0, 5), 2.1: (0, 0, -2)}}, "neck": {"r": {0.4: (6, 0, -9), 1.0: (6, 0, 9), 1.6: (6, 0, -9)}}, "abd0": {"r": {0.4: (0, 0, -9), 1.0: (0, 0, 9), 1.6: (0, 0, -9), 2.1: (0, 0, 3)}},
        "scepter": {"r": {0.4: (0, 0, 12), 1.0: (0, 0, -12), 1.6: (0, 0, 12)}}, "arm_l": {"r": {0.4: (-14, 0, -10), 1.0: (-20, 0, -20), 1.6: (-14, 0, -10)}}})
    # ---------- появление: куколка в Королевской соте (до 0,9) — крышечка лопнула, тянется вверх, крылья расправляются
    # (1,8), лепестки венца раскрываются по одному (2,1), рёв (2,6) ----------
    b = {"root": {"p": {0: (0, 22, 0), 0.9: (0, 20, 0), 1.35: (0, -5, 0, "o"), 1.7: (0, -2, 0), 2.4: (0, -3, 0), 2.6: (0, -5, 0), 3.3: (0, 0, 0)},
                  "s": {0: (0.7, 0.62, 0.7), 0.2: (0.74, 0.6, 0.74), 0.45: (0.7, 0.66, 0.7), 0.65: (0.78, 0.6, 0.78), 0.9: (0.72, 0.7, 0.72), 1.35: (0.94, 1.12, 0.94, "o"), 1.7: (1, 1, 1)}, "r": {0: (0, 0, 0), 0.3: (0, 14, 0), 0.6: (0, -14, 0), 0.9: (0, 0, 0)}},
         "torso": {"r": {0: (44, 0, 0), 0.9: (48, 0, 0), 1.35: (-14, 0, 0, "o"), 1.8: (6, 0, 0), 2.35: (12, 0, 0), 2.6: (-16, 0, 0), 2.95: (-14, 0, 0), 3.3: (0, -2, 0)}},
         "neck": {"r": {0: (40, 0, 0), 0.9: (44, 0, 0), 1.35: (-20, 0, 0, "o"), 1.8: (10, 0, 0), 2.35: (16, 0, 0), 2.6: (-26, 0, 0), 2.95: (-22, 0, 0), 3.3: (0, 2, 0)}},
         "abd0": {"r": {0: (-84, 0, 0), 0.9: (-88, 0, 0), 1.35: (6, 0, 0, "o"), 1.8: (-8, 0, 0), 2.35: (10, 0, 0), 2.6: (-30, 0, 0), 2.95: (-26, 0, 0), 3.3: (0, 0, 0)}},
         "abd1": {"r": {0: (-12, 0, 0), 0.9: (-12, 0, 0), 1.35: (6, 0, 0), 1.8: (0, 0, 0)}}, "abd3": {"r": {0: (-14, 0, 0), 0.9: (-14, 0, 0), 1.35: (14, 0, 0), 1.8: (0, 0, 0)}},
         "wing*": {"r": {0: (0, 62, -70), 1.35: (0, 60, -66), 1.8: (0, 8, 10, "b"), **flutter(1.95, 3.25, (0, 0, 6), (6, 30, 10), 0.16), 3.3: (0, 0, 0)}, "s": {0: (0.28, 0.5, 1), 1.35: (0.32, 0.55, 1), 1.8: (1.04, 1.04, 1, "o"), 2.0: ONE_}},
         "hindwing*": {"r": {0: (0, 56, -40), 1.4: (0, 54, -36), 1.9: (0, 8, 6, "b"), **flutter(1.99, 3.25, (0, 0, 2), (6, 26, 8), 0.16), 3.3: (0, 0, 0)}, "s": {0: (0.28, 0.5, 1), 1.4: (0.32, 0.55, 1), 1.9: (1.04, 1.04, 1, "o"), 2.05: ONE_}},
         "arm_l": {"r": {0: (-50, 0, 34), 0.9: (-54, 0, 36), 1.35: (-120, 0, -30, "o"), 1.8: (-20, 0, -20), 2.35: (-8, 0, 0), 2.6: (-20, 0, -44), 2.95: (-18, 0, -40), 3.3: (0, 0, 0)}},
         "mid*": {"r": {0: (-6, 0, -14), 0.9: (-6, 0, -14), 1.35: (0, 0, 40, "o"), 1.8: (0, 0, 0), 2.6: (0, 0, 34), 3.3: (0, 0, 0)}}, "hind*": {"r": {0: (-50, 0, -20), 0.9: (-50, 0, -20), 1.35: (20, 0, 10, "o"), 1.8: (0, 0, 0), 2.6: (-18, 0, 22), 3.3: (0, 0, 3)}},
         "antenna*": {"r": {0: (70, 0, 10), 1.35: (66, 0, 10), 1.75: (-14, 0, -8, "b"), 2.1: (0, 0, 0), 3.3: (0, 0, 0)}}, "mand*": {"r": {0: (0, 0, 0), 2.35: (0, 0, -6), 2.6: (-10, 0, 40), 2.95: (-8, 0, 36), 3.3: (0, 0, 0)}},
         "collar": {"r": {0: (50, 0, 0), 1.35: (46, 0, 0), 1.85: (-8, 0, 0, "o"), 2.35: (0, 0, 0), 2.6: (-18, 0, 0), 2.95: (-16, 0, 0), 3.3: (0, 0, 0)}, "s": {0: u(0.4), 1.35: u(0.45), 1.85: u(1.05, "o"), 2.35: ONE_, 2.6: u(1.18), 2.95: u(1.15), 3.3: ONE_}},
         "scepter": {"s": {0: u(0), 1.9: u(0), 2.2: u(1, "b")}, "r": {0: (0, 0, 0), 3.3: (0, 0, 0)}}, "scepter_head": {"s": {0: ONE_, 2.2: ONE_, 2.6: u(1.35), 3.3: ONE_}}, "crown": {"s": {0: u(0.6), 1.9: u(0.6), 2.1: ONE_}},
         "arm_r": {"r": {0: (-50, 0, -34), 0.9: (-54, 0, -36), 1.35: (-120, 0, 30, "o"), 1.8: (-20, 0, 20), 2.2: (0, 0, 0), 2.6: (-10, 0, 30), 2.95: (-10, 0, 28), 3.3: (0, 0, 0)}}}
    for i, k in ((0, 0), (1, 1), (2, 1), (3, 2), (4, 2)):
        t = round(2.05 + 0.13 * k, 2)
        b[f"crown_{i}"] = {"s": {0: (0.4, 0.05, 0.4), t: (0.4, 0.05, 0.4), round(t + 0.22, 2): (1, 1, 1, "b")}, "r": {0: (-30, 0, 0), t: (-30, 0, 0), round(t + 0.22, 2): (0, 0, 0, "b")}}
    a["arise"] = boss_stages.stage(3.3, b)
    # ---------- гибель: рывок, скипетр выпал (0,7), крылья сбиваются — оседает на пол (1,4), свернулась; венец осыпается,
    # и тело расходится золотой пылью от жала к голове (2,3–3,6) ----------
    b = {"root": {"p": {0: (0, 0, 0), 0.1: (0, -2, 3), 0.5: (0, 0, 0), 0.62: (0, -2, 2), 1.4: (-24, -4.6, 0, "q"), 1.54: (-24, -9.5, 0), 1.7: (-24, -5.6, 0), 3.7: (-24, -5.6, 0)}, "r": {0: (0, 0, 0), 0.1: (0, 0, 9), 0.5: (0, 40, -8), 0.62: (0, 60, 10), 1.4: (0, 336, 78, "q"), 1.54: (0, 344, 84), 1.7: (0, 350, 91), 2.3: (0, 352, 90), 3.7: (0, 352, 90)}},
         "torso": {"r": {0: (0, -2, 0), 0.1: (-20, 0, 0), 0.5: (8, 0, 0), 0.62: (-18, 0, 0), 1.4: (6, 0, 0, "q"), 1.54: (-6, 0, 0), 2.3: (18, 0, 0)}, "s": {0: ONE_, 3.0: ONE_, 3.5: u(0, "q")}},
         "neck": {"r": {0: (0, 2, 0), 0.1: (-28, 0, 10), 0.5: (8, 0, -6), 0.62: (-26, 0, -12), 1.4: (-6, 0, 0, "q"), 1.54: (-14, 0, 8), 1.7: (8, 0, -4), 2.3: (34, 0, -4)}, "s": {0: ONE_, 3.1: ONE_, 3.6: u(0, "q")}},
         "mand*": {"r": {0: (0, 0, 0), 0.1: (0, 0, 40), 0.5: (0, 0, 10), 0.62: (0, 0, 44), 1.4: (0, 0, 14), 2.3: (0, 0, 4)}},
         "abd0": {"r": {0: (0, 0, 0), 0.1: (-26, 0, 0), 0.5: (10, 0, 8), 0.62: (-30, 0, -8), 1.4: (6, 0, 0, "q"), 1.54: (12, 0, 0), 2.3: (-44, 0, 0)}, "s": {0: ONE_, 2.8: ONE_, 3.3: u(0, "q")}},
         "abd1": {"r": {0: (0, 0, 0), 1.4: (4, 0, 0), 2.3: (-20, 0, 0)}, "s": {0: ONE_, 2.65: ONE_, 3.15: u(0, "q")}}, "abd2": {"r": {0: (0, 0, 0), 1.4: (8, 0, 0), 2.3: (-20, 0, 0)}, "s": {0: ONE_, 2.5: ONE_, 3.0: u(0, "q")}},
         "abd3": {"r": {0: (0, 0, 0), 1.4: (10, 0, 0), 2.3: (-18, 0, 0)}, "s": {0: ONE_, 2.35: ONE_, 2.85: u(0, "q")}},
         "wing*": {"r": {**flutter(0, 0.6, (0, 0, 0), (6, 34, 12), 0.16), 0.66: (0, 20, 24), **flutter(0.74, 1.2, (0, 10, -10), (4, 22, 8), 0.24), 1.4: (0, 34, -50, "q"), 1.55: (0, 30, -42), 1.7: (0, 36, -54), 3.7: (0, 38, -56)}, "s": {0: ONE_, 2.7: ONE_, 3.3: (1, 0, 1)}},
         "hindwing*": {"r": {**flutter(0, 0.6, (0, 0, 0), (6, 30, 10), 0.16), 0.66: (0, 20, 16), **flutter(0.78, 1.2, (0, 10, -8), (4, 18, 6), 0.24), 1.4: (0, 30, -28, "q"), 1.7: (0, 32, -32), 3.7: (0, 32, -34)}, "s": {0: ONE_, 2.6: ONE_, 3.2: (1, 0, 1)}},
         "antenna*": {"r": {0: (0, 0, 0), 0.1: (-20, 0, -14), 0.62: (-24, 0, -16), 1.4: (30, 0, 0), 2.3: (54, 0, 6)}}, "collar": {"r": {0: (0, 0, 0), 0.1: (-16, 0, 0), 1.4: (20, 0, 0), 2.3: (40, 0, 0)}, "s": {0: ONE_, 2.9: ONE_, 3.4: u(0, "q")}},
         "arm_r": {"r": {0: (0, 0, 0), 0.1: (-30, 0, 30), 0.5: (-10, 0, 10), 0.62: (-60, 0, 36), 1.4: (10, 0, 0, "q"), 2.3: (-44, 0, -30)}}, "arm2_r": {"r": {0: (0, 0, 0), 0.62: (30, 0, 0), 1.4: (30, 0, 0), 2.3: (-30, 0, 0)}},
         "arm_l": {"r": {0: (0, 0, 0), 0.1: (-30, 0, -30), 0.5: (-10, 0, -10), 0.62: (-60, 0, -36), 1.4: (10, 0, 0, "q"), 2.3: (-44, 0, 30)}}, "arm2_l": {"r": {0: (0, 0, 0), 0.62: (30, 0, 0), 1.4: (30, 0, 0), 2.3: (-30, 0, 0)}},
         "mid*": {"r": {0: (0, 0, 0), 0.1: (0, 0, 30), 0.62: (0, 0, 36), 1.4: (10, 0, 0), 2.3: (-6, 0, -16)}}, "hind*": {"r": {0: (0, 0, 0), 0.1: (-20, 0, 20), 0.62: (-24, 0, 24), 1.4: (-30, 0, 16), 2.3: (-54, 0, -24)}}, "hind2*": {"r": {0: (0, 0, 0), 1.4: (-10, 0, 0), 2.3: (-40, 0, 0)}},
         "scepter": {"r": {0: (0, 0, 0), 0.62: (30, 0, 0), 0.8: (70, 0, 20), 1.1: (150, 0, 40)}, "p": {0: (0, 0, 0), 0.62: (0, 0, 0), 1.1: (0, 10, -14, "q")}, "s": {0: ONE_, 0.9: ONE_, 1.15: u(0)}}}
    for i in range(5):
        t = round(1.75 + 0.14 * i, 2)
        b[f"crown_{i}"] = {"r": {0: (0, 0, 0), t: (0, 0, 0), round(t + 0.35, 2): (-80, 0, 0, "q")}, "s": {0: ONE_, round(t + 0.15, 2): ONE_, round(t + 0.4, 2): u(0)}}
    a["death"] = boss_stages.stage(3.7, b)
    return a


ONE_ = (1, 1, 1)


def hive_guard_anims():
    """Страж улья: короткий злой полёт; спит в дыму на боку, лапки поджаты (поза «sleep»)."""
    a, L = {}, 2.0
    amb = {}
    both(osc(L, (0, 10, 34), cycles=14, n=4), "wing", amb, fn=lin)
    both(osc(L, (0, 8, 28), phase=0.2, cycles=14, n=4), "hindwing", amb, fn=lin)
    both(osc(L, (8, 0, 6), cycles=2), "antenna", amb, fn=lin)
    for i, n in enumerate(("leg0", "leg1", "leg2")):
        both(osc(L, (7, 0, 0), phase=0.2 * i, cycles=2), n, amb, fn=lin)
    a["ambient"] = anim(L, amb, True)
    a["idle"] = anim(L, {"root": {"position": pos(osc(L, (0, 0.7, 0), cycles=2), "linear")}, "body": {"rotation": rot({0: (-6, 0, 0), 1.0: (-2, 0, 0), L: (-6, 0, 0)})},
                         "neck": {"rotation": rot({0: (0, 0, 0), 0.5: (0, 8, 0), 1.4: (0, -8, 0), L: (0, 0, 0)})}, "abd": {"rotation": rot({0: (4, 0, 0), 1.0: (10, 0, 0), L: (4, 0, 0)})}}, True)
    a["walk"] = anim(0.8, {"root": {"position": pos(osc(0.8, (0, 0.5, 0)), "linear")}, "body": {"rotation": rot({0: (12, 0, 3), 0.4: (12, 0, -3), 0.8: (12, 0, 3)})},
                           "neck": {"rotation": rot({0: (-10, 0, 0), 0.8: (-10, 0, 0)})}, "abd": {"rotation": rot({0: (6, 5, 0), 0.4: (6, -5, 0), 0.8: (6, 5, 0)})}}, True)
    a["hurt"] = anim(0.3, {"body": {"rotation": rot({0: (0, 0, 0), 0.1: (-18, 0, 8), 0.3: (0, 0, 0)})}})
    # жалит: подвернул брюшко под себя и ткнул вперёд (кадр 0,3)
    a["attack"] = act(0.65, {"root": {"p": {0.18: (0, -1, 3), 0.3: (0, 0, -5, "q"), 0.42: (0, 0, -4)}}, "body": {"r": {0.18: (14, 0, 0), 0.3: (-46, 0, 0, "q"), 0.42: (-42, 0, 0)}},
                             "neck": {"r": {0.18: (-8, 0, 0), 0.3: (34, 0, 0), 0.42: (30, 0, 0)}}, "abd": {"r": {0.18: (-10, 0, 0), 0.3: (-52, 0, 0, "q"), 0.42: (-48, 0, 0)}}, "sting": {"s": {0.18: (1, 1, 0.7), 0.3: (1.2, 1.2, 1.8), 0.45: (1.1, 1.1, 1.4)}}})
    a["hum"] = act(1.6, {"body": {"r": {0.3: (0, 14, 6), 0.8: (0, -14, -6), 1.3: (0, 8, 3)}}, "abd": {"r": {0.2: (0, 14, 0), 0.4: (0, -14, 0), 0.6: (0, 14, 0), 0.8: (0, -14, 0), 1.0: (0, 14, 0), 1.2: (0, -14, 0)}}})
    sleep = {"root": {"position": (0, 3.9, 0)}, "body": {"rotation": (6, 0, 72)}, "neck": {"rotation": (26, 0, 8)}, "abd": {"rotation": (-34, 0, 0)},
             **{f"{n}_{s}": {"rotation": (-30, 0, 34 if s == "r" else -34)} for n in ("leg0", "leg1", "leg2") for s in "rl"},
             "wing_r": {"rotation": (0, 40, -8)}, "wing_l": {"rotation": (0, -40, 8)}, "hindwing_r": {"rotation": (0, 30, -6)}, "hindwing_l": {"rotation": (0, -30, 6)}}
    fam_pose(a, "sleep", sleep, 0.5, 2.4, {"abd": {"rotation": {0: (0, 0, 0), 1.2: (5, 0, 0), 2.4: (0, 0, 0)}}, "antenna_r": {"rotation": {0: (20, 0, 0), 1.1: (26, 0, 0), 2.4: (20, 0, 0)}}})
    b = {"root": {"p": {0: (0, 0, 0), 0.5: (0, 5.4, 0, "q"), 0.58: (0, 4.4, 0), 0.68: (0, 5.4, 0)}, "r": {0: (0, 0, 0), 0.5: (0, 200, 0, "q")}}, "body": {"r": {0: (0, 0, 0), 0.5: (10, 0, 160, "q"), 1.0: (10, 0, 170)}},
         "abd": {"r": {0: (0, 0, 0), 0.5: (-30, 0, 0), 1.0: (-50, 0, 0)}}, "neck": {"r": {0: (0, 0, 0), 1.0: (30, 0, 0)}}, "wing*": {"r": {0: (0, 0, 0), 0.5: (0, 34, 10), 1.0: (0, 40, 0)}}, "hindwing*": {"r": {0: (0, 0, 0), 0.5: (0, 28, 8)}}}
    for n in ("leg0", "leg1", "leg2"):
        b[f"{n}*"] = {"r": {0: (0, 0, 0), 0.5: (0, 0, 10), 1.0: (-20, 0, 40)}}
    a["death"] = boss_stages.stage(1.0, b)
    return a


ENTITIES["hive_queen"] = ("hive_queen", True, ["attack", "volley", "spit", "dive", "call", "gale", "wax", "stagger", "comb", "storm", "roar"], ["preen", "hum"])
ENTITIES["hive_guard"] = ("hive_guard", True, ["attack", "sleep_in", "sleep"], ["hum"])
ANIMS["hive_queen"], ANIMS["hive_guard"] = queen_anims, hive_guard_anims


# ---------- Безумный маг (п. 4.140) ----------
MAGE_R, MAGE_L = (-10, 0, 17, -46, 5), (-22, 0, -12, -62)      # покой: плечо (x, y, z), локоть; у правой пятым — наклон посоха


def mage_anims():
    """Маг висит в воздухе: ноги покачиваются, вокруг кружат листы, у бока раскрыт гримуар (shelf ведут дела, tome —
    ambient). Правая рука держит посох: наклон задан от вертикали, кость staff гасит наклоны руки. Позы (по данным
    сущности, не по скорости ярости): steal — тянет нить печати, перебирая рукой; dance — кружится над кафедрой, пока
    идёт Хоровод; dazed — сидит на полу оглушённый. Кадры событий: pages 0,45; cast 0,4; blink 0,3; runes 0,4; roar 0,5."""
    a, O = {}, (0, 0, 0)

    def right(fr):
        """{t: (x, y, z, локоть, наклон посоха[, ход]) или None — покой}."""
        fr = {t: MAGE_R if v is None else v for t, v in fr.items()}
        return {"arm_r": {"r": {t: (*v[:3], *v[5:]) for t, v in fr.items()}}, "forearm_r": {"r": {t: (v[3], 0, 0, *v[5:]) for t, v in fr.items()}},
                "staff": {"r": {t: (v[4] - v[0] - v[3], -v[1], -v[2], *v[5:]) for t, v in fr.items()}}}

    def left(fr):
        fr = {t: MAGE_L if v is None else v for t, v in fr.items()}
        return {"arm_l": {"r": {t: (*v[:3], *v[4:]) for t, v in fr.items()}}, "forearm_l": {"r": {t: (v[3], 0, 0, *v[4:]) for t, v in fr.items()}}}

    def do(L, spec, r=None, l=None, hold=False):
        r, l = dict(r or {}), dict(l or {})
        if not hold:
            for fr in (r, l):
                fr.setdefault(0, None)
                fr.setdefault(L, None)
            for bone, base in (("torso", (5, 0, 0)), ("neck", (-3, 0, 0))):          # покой чуть сутулый
                ch = spec.setdefault(bone, {}).setdefault("r", {})
                ch.setdefault(0, base)
                ch.setdefault(L, base)
        spec = boss_stages.merge(spec, right(r) if r else {}, left(l) if l else {})
        return boss_stages.stage(L, spec) if hold else act(L, spec)
    # ---------- всегда: листы по кругу, гримуар, карты, осколки ----------
    L = 8.0
    amb = {"orbit": {"rotation": lin({0: O, L: (0, 360, 0)})}, "tome": {"rotation": lin(osc(L, (4, 6, 3), cycles=2)), "position": pos(osc(L, (0, 0.7, 0), cycles=3), "linear")},
           "riffle": {"rotation": rot({0: O, 1.2: (0, 6, 0), 1.7: (0, 165, 0), 1.72: O, 4.6: O, 5.2: (0, 168, 0), 5.22: O, 5.4: (0, 4, 0), 5.9: (0, 168, 0), 5.92: O, L: O})},
           "ink": {"rotation": lin(osc(L, (6, 0, 5), cycles=3))}, "scroll": {"rotation": lin(osc(L, (3, 0, 3), cycles=2, phase=0.3))}}
    for i in range(4):
        amb[f"loose_{i}"] = {"rotation": lin(osc(L, (22, 14, 18), cycles=2 + i % 2, phase=0.23 * i)), "position": pos(osc(L, (0, 1.6, 0), cycles=2, phase=0.3 * i), "linear")}
    for i in range(3):
        amb[f"card_{i}"] = {"rotation": lin(osc(L, (4, 14, 3), cycles=2, phase=0.33 * i)), "position": pos(osc(L, (0, 0.9, 0), cycles=3, phase=0.33 * i), "linear")}
        amb[f"chip_{i}"] = {"rotation": lin({0: O, L: (0, 360 * (1 if i % 2 else -1), 0)}), "position": pos(osc(L, (0.2, 0.5, 0.2), cycles=4, phase=0.3 * i), "linear")}
    a["ambient"] = anim(L, amb, True)
    # ---------- покой: висит, сутулится, ноги качаются ----------
    L = 4.0
    sway = lambda base, amp, ph: {round(L * k / 4, 2): tuple(b + d * s for b, d, s in zip(base, amp, [v] * 5)) for k, v in enumerate((math.sin(ph), math.cos(ph), -math.sin(ph), -math.cos(ph), math.sin(ph)))}
    b = {"root": {"p": {0: O, 1.0: (0, -1.1, 0), 2.0: O, 3.0: (0, 0.9, 0), L: O}, "r": {0: (0, 0, 1), 2.0: (0, 0, -1), L: (0, 0, 1)}},
         "torso": {"r": {0: (5, 0, 0), 1.5: (7.5, 3, 0), 3.0: (4, -3, 0), L: (5, 0, 0)}},
         "neck": {"r": {0: (-3, 0, 0), 0.9: (-6, 7, 3), 1.05: (-5, 5, -2), 2.4: (0, -8, -3), 3.3: (-5, -2, 0), L: (-3, 0, 0)}},
         "leg_r": {"r": {0: (4, 0, 0), 2.0: (-7, 0, 0), L: (4, 0, 0)}}, "leg_l": {"r": {0: (-6, 0, 0), 2.0: (6, 0, 0), L: (-6, 0, 0)}},
         **right(sway(MAGE_R, (2.5, 0, 1.5, 2, 2), 0.4)), **left(sway(MAGE_L, (5, 0, 3, 6), 1.3))}
    a["idle"] = boss_stages.stage(L, b, hold=False)
    a["idle"]["loop"] = True
    a["hurt"] = anim(0.35, {"torso": {"rotation": rot({0: O, 0.1: (-12, 4, 4), 0.35: O})}, "neck": {"rotation": rot({0: O, 0.1: (-14, -6, -6), 0.35: O})},
                            "legs": {"rotation": rot({0: O, 0.12: (-14, 0, 0), 0.35: O})}})
    # ---------- листопад: гримуар выходит вперёд, левая рука трижды сметает листы (0,45; 0,9; 1,35) ----------
    sweep, trunk, kick, toss = {0.22: (18, 0, -40, -74)}, {0.22: (0, 18, 0)}, {0.25: (-6.5, 1, -5)}, {0.25: (10, 0, 0)}
    for t in (0.45, 0.9, 1.35):
        sweep[t], sweep[round(t + 0.12, 2)] = (-78, 0, 10, -14, "q"), (-62, 0, 24, -20)
        trunk[t], trunk[round(t + 0.12, 2)] = (13, -14, 0, "q"), (11, -17, 0)
        kick[t], kick[round(t + 0.16, 2)] = (-6.5, 1, -8, "q"), (-6.5, 1, -5)
        toss[t], toss[round(t + 0.16, 2)] = (-34, 0, 0, "q"), (8, 0, 0)
        if t < 1.3:
            sweep[round(t + 0.3, 2)], trunk[round(t + 0.3, 2)] = (-6, 0, -36, -70), (2, 14, 0)
    a["pages"] = do(1.95, {"torso": {"r": trunk}, "neck": {"r": {0.22: (-4, -12, 0), 0.45: (4, 8, 0), 1.45: (2, 8, 0)}}, "shelf": {"p": kick, "r": toss},
                           "root": {"p": {0.22: (0, 0, 2), 0.45: (0, 0, -2), 1.45: (0, 0, -1)}}, "orbit": {"s": {0.45: (1.25, 1, 1.25), 1.4: (1.2, 1, 1.2)}}},
                    r={0.3: (8, 0, 22, -40, -10), 1.45: (8, 0, 22, -40, -10)}, l=sweep)
    # ---------- удар печатью: посох назад (0,22) — и остриём в цель (0,4), держит, пока колдуется ----------
    a["cast"] = do(1.9, {"torso": {"r": {0.22: (-12, 16, 0), 0.4: (15, -10, 0, "q"), 1.35: (13, -9, 0)}}, "neck": {"r": {0.22: (-8, -14, 0), 0.4: (-9, 8, 0), 1.35: (-8, 8, 0)}},
                         "root": {"p": {0.22: (0, -1, 3), 0.4: (0, 0, -3, "q"), 1.35: (0, 0, -2)}}, "gem": {"s": {0.22: (1, 1, 1), 0.4: boss_stages.u(1.3), 0.7: boss_stages.u(1.08), 1.3: boss_stages.u(1.18)}},
                         "leg*": {"r": {0.22: (18, 0, 0), 0.4: (-16, 0, 0), 1.35: (-10, 0, 0)}}, "cards": {"r": {0.4: (0, 0, 120, "q"), 1.35: (0, 0, 120), 1.9: O}}},
                   r={0.22: (-96, 0, 10, -72, -30), 0.4: (-66, 0, -4, -14, 48, "q"), 0.7: (-62, 0, -4, -18, 44), 1.35: (-64, 0, -4, -16, 46)},
                   l={0.22: (-30, 0, -20, -70), 0.4: (26, 0, -44, -30, "q"), 1.35: (22, 0, -40, -34)})
    # ---------- скачок: сворачивается в лист (0,3) и разворачивается на новом месте ----------
    a["blink"] = do(0.8, {"root": {"s": {0.14: (1.08, 0.94, 1.08), 0.3: (0.06, 1.45, 0.06, "q"), 0.34: (0.06, 1.45, 0.06), 0.52: (1.1, 0.95, 1.1, "o"), 0.66: (1, 1, 1)},
                                   "r": {0.14: (0, -30, 0), 0.3: (0, 260, 0, "q"), 0.34: (0, 290, 0), 0.62: (0, 360, 0, "o"), 0.8: (0, 360, 0)}}},
                    r={0.14: (-40, 0, 10, -90, 0), 0.5: (-30, 0, 26, -40, 10)}, l={0.14: (-50, 0, 14, -100), 0.5: (-10, 0, -44, -40)})
    # ---------- руны: посохом оземь (0,4), левая рука чертит в воздухе ----------
    draw = {0.55: (-70, 0, -10, -40), 0.75: (-84, 0, 6, -30), 0.95: (-66, 0, 18, -36), 1.15: (-52, 0, 0, -48), 1.35: (-72, 0, -14, -36)}
    a["runes"] = do(1.8, {"root": {"p": {0.24: (0, -3.4, 0, "o"), 0.4: (0, 2.2, 0, "q"), 0.6: (0, 1.2, 0), 1.4: (0, 0.6, 0)}}, "torso": {"r": {0.24: (-10, 0, 0), 0.4: (18, 0, 0, "q"), 0.6: (10, 6, 0), 1.35: (8, -4, 0)}},
                          "neck": {"r": {0.24: (-14, 0, 0), 0.4: (12, 0, 0, "q"), 0.75: (-4, -8, 0), 1.15: (-4, 6, 0)}}, "gem": {"s": {0.24: (1, 1, 1), 0.4: boss_stages.u(1.35), 0.8: boss_stages.u(1)}}, "leg*": {"r": {0.24: (20, 0, 0), 0.4: (-6, 0, 0)}}},
                    r={0.24: (-78, 0, 8, -60, 4), 0.4: (-20, 0, 6, -34, 4, "q"), 1.4: (-20, 0, 6, -36, 4)}, l=draw)
    # ---------- двойники: только что встал на своё место — раскрывается из листа, руки в стороны, кланяется ----------
    a["doubles"] = do(1.3, {"root": {"s": {0: (0.06, 1.45, 0.06), 0.06: (0.06, 1.45, 0.06), 0.3: (1.1, 0.95, 1.1, "o"), 0.45: (1, 1, 1)}, "r": {0: (0, -250, 0), 0.06: (0, -250, 0), 0.4: O}},
                            "torso": {"r": {0.3: (-8, 0, 0), 0.75: (20, 0, 0), 1.0: (18, 0, 0)}}, "neck": {"r": {0.3: (-12, 0, 0), 0.75: (6, 0, 0), 1.0: (4, 0, 0)}}},
                      r={0.3: (-30, 0, 58, -20, 6), 0.75: (-20, 0, 50, -24, 10), 1.0: (-18, 0, 46, -26, 10)}, l={0.3: (-24, 0, -66, -16), 0.75: (-40, 0, 26, -70), 1.0: (-38, 0, 24, -70)})
    # ---------- смена фазы: хохочет, запрокинув голову; листы взмывают (0,5) ----------
    ha = {0.3: (12, 0, 0), 0.5: (-34, 0, 0, "q"), **{round(0.62 + 0.13 * k, 2): (-22 if k % 2 == 0 else -34, 3 if k % 4 < 2 else -3, 0) for k in range(8)}}
    a["roar"] = do(2.1, {"torso": {"r": {0.3: (22, 0, 0), 0.5: (-16, 0, 0, "q"), **{round(0.62 + 0.13 * k, 2): (-12 if k % 2 == 0 else -17, 0, 0) for k in range(8)}}}, "neck": {"r": ha},
                         "root": {"p": {0.3: (0, 2, 0), 0.5: (0, -3, 0, "q"), 1.6: (0, -2.4, 0)}}, "orbit": {"s": {0.3: (0.6, 0.8, 0.6), 0.55: (1.6, 1.3, 1.6, "q"), 1.6: (1.4, 1.2, 1.4)}},
                         "gem": {"s": {0.3: (1, 1, 1), 0.5: boss_stages.u(1.45), 1.5: boss_stages.u(1.2)}}, "leg*": {"r": {0.3: (30, 0, 0), 0.5: (-20, 0, 6), 1.6: (-14, 0, 4)}}},
                   r={0.3: (-30, 0, 0, -110, -6), 0.5: (-136, 0, -30, -14, 2, "q"), 1.6: (-130, 0, -28, -18, 0)}, l={0.3: (-40, 0, 20, -110), 0.5: (-140, 0, 40, -20, "q"), 1.6: (-134, 0, 38, -26)})
    # ---------- печать у него: рывок на себя, прячет в рукав, кивает сам себе ----------
    a["snatch"] = do(1.3, {"torso": {"r": {0.16: (-18, 14, 0, "q"), 0.5: (12, 0, 0), 0.9: (10, 0, 0)}}, "neck": {"r": {0.16: (-16, -8, 0), 0.5: (18, 10, 8), 0.7: (10, 10, 8), 0.86: (18, 10, 8)}},
                           "cards": {"s": {0.16: (0.7, 0.7, 0.7), 0.4: boss_stages.u(1.2), 0.7: (1, 1, 1)}, "r": {0.16: (0, 0, -60), 0.7: O}}},
                     r={0.16: (-50, 0, 24, -96, -26, "q"), 0.5: (-20, 0, 10, -60, 0)}, l={0.16: (-10, 0, -20, -130, "q"), 0.5: (-46, 0, 34, -104), 0.95: (-44, 0, 32, -108)})
    # ---------- причуды ----------
    a["mutter"] = do(2.6, {"neck": {"r": {0.3: (10, 12, 6), 0.55: (6, -10, 4), 0.8: (12, 10, 6), 1.05: (6, -10, 2), 1.5: (-8, 16, 0), 2.1: (4, 10, 6)}}, "torso": {"r": {0.4: (10, 8, 0), 1.5: (4, 10, 0)}}},
                     l={0.35: (-58, 0, 10, -92), 0.6: (-50, 0, 2, -78), 0.85: (-60, 0, 10, -94), 1.1: (-52, 0, 2, -78), 1.5: (-66, 0, 6, -64), 2.0: (-60, 0, 8, -86)})
    a["leaf"] = do(3.0, {"shelf": {"p": {0.5: (-5.0, 0, -2), 2.4: (-5.0, 0, -2)}, "r": {0.5: (-8, 0, 0), 2.4: (-8, 0, 0)}}, "neck": {"r": {0.5: (20, -14, 0), 1.0: (22, -8, 0), 1.6: (20, -16, 0), 2.2: (24, -8, 0), 2.6: (-10, 0, 0)}},
                         "torso": {"r": {0.5: (10, -8, 0), 2.4: (10, -8, 0)}}}, l={0.5: (-44, 0, -6, -52), 0.8: (-50, 0, 10, -58), 1.05: (-44, 0, -8, -50), 1.35: (-50, 0, 10, -58), 1.7: (-44, 0, -8, -50), 2.0: (-50, 0, 10, -58), 2.4: (-44, 0, -6, -52)})
    a["twitch"] = do(1.0, {"neck": {"r": {0.08: (-4, 26, 12, "q"), 0.2: (-6, -18, -8), 0.3: (0, 22, 10), 0.42: (-6, -6, 0), 0.7: (-4, 30, 0)}}, "torso": {"r": {0.1: (2, 8, 5), 0.3: (6, -6, -4), 0.6: (4, 8, 0)}}},
                     l={0.1: (-34, 0, -30, -86), 0.3: (-20, 0, -10, -60), 0.5: (-40, 0, 4, -96), 0.75: (-36, 0, 2, -92)})
    # ---------- поза «steal»: посох вперёд, левая рука перебирает нить к себе ----------
    tug = lambda k: {round(0.6 * k + t, 2): v for t, v in {0: (-84, 0, 14, -8), 0.34: (-30, 0, 2, -112), 0.44: (-38, 0, -8, -104)}.items()}
    L = 1.2
    pull = {**tug(0), **tug(1), L: (-84, 0, 14, -8)}
    grip = (-62, 0, 0, -20, 52)
    b = {"root": {"p": {0: (0, 0, -1), 0.34: (0, -0.6, 2), 0.6: (0, 0, -1), 0.94: (0, -0.6, 2), L: (0, 0, -1)}}, "torso": {"r": {0: (10, -12, 0), 0.34: (-10, 6, 0), 0.6: (10, -12, 0), 0.94: (-10, 6, 0), L: (10, -12, 0)}},
         "neck": {"r": {0: (-8, 10, 0), 0.34: (2, -4, 4), 0.6: (-8, 10, 0), 0.94: (2, -4, -4), L: (-8, 10, 0)}}, "leg*": {"r": {0: (-10, 0, 0), 0.34: (-28, 0, 0), 0.6: (-10, 0, 0), 0.94: (-28, 0, 0), L: (-10, 0, 0)}},
         "gem": {"s": {0: boss_stages.u(1.15), 0.3: boss_stages.u(1.35), 0.6: boss_stages.u(1.15), 0.9: boss_stages.u(1.35), L: boss_stages.u(1.15)}},
         **right({0: grip, 0.3: (-60, 0, 2, -26, 50), 0.6: grip, 0.9: (-60, 0, -2, -26, 50), L: grip}), **left(pull)}
    a["steal"] = boss_stages.stage(L, b, hold=False)
    a["steal"]["loop"] = True
    b = {"torso": {"r": {0: (5, 0, 0), 0.16: (-14, 12, 0), 0.35: (10, -12, 0, "q")}}, "neck": {"r": {0: (-3, 0, 0), 0.35: (-8, 10, 0)}}, "root": {"p": {0: O, 0.16: (0, 0, 3), 0.35: (0, 0, -1, "q")}}, "leg*": {"r": {0: O, 0.35: (-10, 0, 0)}},
         "gem": {"s": {0: (1, 1, 1), 0.35: boss_stages.u(1.15)}}, **right({0: MAGE_R, 0.16: (-40, 0, 16, -100, -20), 0.35: (*grip, "q")}), **left({0: MAGE_L, 0.16: (0, 0, -30, -80), 0.35: (-84, 0, 14, -8, "q")})}
    a["steal_in"] = boss_stages.stage(0.35, b, hold=False)
    # ---------- поза «dance»: посох к своду, кружится, левая рука дирижирует ----------
    L = 3.4
    up, cond = (-150, 0, -16, -8, 0), {round(L * k / 8, 3): ((-30, 0, -84, -16) if k % 2 == 0 else (-64, 0, -50, -50)) for k in range(9)}
    b = {"root": {"r": {0: O, L: (0, 360, 0, "l")}, "p": {0: (0, -2, 0), L / 4: (0, -3.4, 0), L / 2: (0, -2, 0), 3 * L / 4: (0, -3.4, 0), L: (0, -2, 0)}},
         "torso": {"r": {0: (-6, 0, 5), L / 2: (-6, 0, -5), L: (-6, 0, 5)}}, "neck": {"r": {0: (-18, 0, 6), L / 4: (-6, 8, 0), L / 2: (-18, 0, -6), 3 * L / 4: (-6, -8, 0), L: (-18, 0, 6)}},
         "leg_r": {"r": {0: (-22, 0, 8), L / 2: (20, 0, 4), L: (-22, 0, 8)}}, "leg_l": {"r": {0: (20, 0, -4), L / 2: (-22, 0, -8), L: (20, 0, -4)}},
         "orbit": {"s": {0: (1.35, 1.15, 1.35), L: (1.35, 1.15, 1.35)}}, "gem": {"s": {0: boss_stages.u(1.2), L / 4: boss_stages.u(1.4), L / 2: boss_stages.u(1.2), 3 * L / 4: boss_stages.u(1.4), L: boss_stages.u(1.2)}},
         **right({0: up, L / 2: (-146, 0, -20, -14, 2), L: up}), **left(cond)}
    a["dance"] = boss_stages.stage(L, b, hold=False)
    a["dance"]["loop"] = True
    b = {"root": {"p": {0: O, 0.3: (0, 2.4, 0), 0.7: (0, -2, 0, "o")}}, "torso": {"r": {0: (5, 0, 0), 0.3: (20, 0, 0), 0.7: (-6, 0, 5)}}, "neck": {"r": {0: (-3, 0, 0), 0.3: (14, 0, 0), 0.7: (-18, 0, 6)}},
         "leg_r": {"r": {0: O, 0.7: (-22, 0, 8)}}, "leg_l": {"r": {0: O, 0.7: (20, 0, -4)}}, "orbit": {"s": {0: (1, 1, 1), 0.3: (0.7, 0.9, 0.7), 0.7: (1.35, 1.15, 1.35)}}, "gem": {"s": {0: (1, 1, 1), 0.7: boss_stages.u(1.2)}},
         **right({0: MAGE_R, 0.3: (-40, 0, 4, -100, 0), 0.7: up}), **left({0: MAGE_L, 0.3: (-50, 0, 10, -100), 0.7: (-30, 0, -84, -16)})}
    a["dance_in"] = boss_stages.stage(0.7, b, hold=False)
    # ---------- поза «dazed»: сидит на полу, ноги вперёд, посох лёг, голова кругом ----------
    sit = {"root": {"p": (0, 7.6, 0)}, "torso": {"r": (14, 0, 3)}, "skirt": {"s": (1.18, 0.5, 1.18)}, "leg_r": {"r": (-86, -14, 0), "p": (0, -2.6, 0)}, "leg_l": {"r": (-80, 16, 0), "p": (0, -2.6, 0)},
           "shelf": {"p": (1, 7.6, -1), "r": (-44, 0, 10)}, "orbit": {"s": (0.75, 0.5, 0.75), "p": (0, 3, 0)}, "gem": {"s": (0.8, 0.8, 0.8)}}
    limp_r, limp_l = (-6, 0, 22, -14, 70), (-2, 0, -16, -26)
    reel = {0: (22, 0, 14), 0.5: (8, 20, 0), 1.0: (20, 0, -16), 1.5: (30, -16, 0), 2.0: (22, 0, 14)}
    b = {bone: {ch: {0: v, 2.0: v} for ch, v in chs.items()} for bone, chs in sit.items()}
    b["neck"], b["torso"] = {"r": reel}, {"r": {0: (14, 0, 3), 1.0: (17, 0, -3), 2.0: (14, 0, 3)}}
    b.update({**right({0: limp_r, 1.0: (-9, 0, 24, -14, 70), 2.0: limp_r}), **left({0: limp_l, 1.0: (-8, 0, -18, -30), 2.0: limp_l})})
    a["dazed"] = boss_stages.stage(2.0, b, hold=False)
    a["dazed"]["loop"] = True
    b = {bone: {ch: {0: (1, 1, 1) if ch == "s" else O, 0.34: (*v, "q")} for ch, v in chs.items()} for bone, chs in sit.items()}
    b["root"]["p"].update({0.12: (0, -2, 2), 0.42: (0, 6.4, 0, "o"), 0.5: (0, 7.6, 0, "q")})
    b["torso"] = {"r": {0: (5, 0, 0), 0.12: (-24, 0, 8), 0.34: (30, 0, 0, "q"), 0.5: (14, 0, 3)}}
    b["neck"] = {"r": {0: (-3, 0, 0), 0.12: (-30, 0, -10), 0.34: (36, 0, 0, "q"), 0.5: (22, 0, 14)}}
    b.update({**right({0: MAGE_R, 0.12: (-60, 0, 50, -30, 30), 0.34: (*limp_r, "q"), 0.5: limp_r}), **left({0: MAGE_L, 0.12: (-70, 0, -50, -30), 0.34: (*limp_l, "q"), 0.5: limp_l})})
    a["dazed_in"] = boss_stages.stage(0.5, b, hold=False)
    # ---------- гибель: кристалл лопнул (0,45), хватается за голову, листы кружат всё теснее, гримуар выплывает
    # вперёд и втягивает хозяина (1,7–2,55), захлопывается (2,7) и падает на пол (3,05) ----------
    u = boss_stages.u
    hold_r, hold_l = (-112, 0, 6, -112, -20), (-112, 0, -6, -112)
    shake = {round(0.8 + 0.11 * k, 2): (16, 9 if k % 2 else -9, 5 if k % 2 else -5) for k in range(8)}
    a["death"] = do(3.35, {
        "root": {"p": {0: O, 0.1: (0, -1.5, 2), 0.7: (0, 1, 0), 1.7: (0, -1, 0)}}, "torso": {"r": {0: (5, 0, 0), 0.1: (-22, 8, 6), 0.45: (-14, 0, 0), 0.8: (18, 0, 0), 1.6: (24, 0, 0), 2.1: (10, 200, 0, "q"), 2.55: (0, 700, 0, "l")},
                                                                                      "s": {0: (1, 1, 1), 1.65: (1, 1, 1), 2.1: (0.6, 0.86, 0.6), 2.55: (0, 0, 0, "q")}, "p": {0: O, 1.65: O, 2.55: (0, -4.5, -8.5, "q")}},
        "neck": {"r": {0: (-3, 0, 0), 0.1: (-30, 0, 8), 0.45: (-20, 0, 0), **shake, 1.8: (-30, 0, 0)}}, "legs": {"r": {0: O, 0.1: (-18, 0, 0), 0.8: (10, 0, 0), 1.65: (0, 0, 0)}, "s": {0: (1, 1, 1), 1.65: (1, 1, 1), 2.25: (0, 0, 0, "q")}, "p": {0: O, 1.65: O, 2.25: (0, -8, -4)}},
        "gem": {"s": {0: (1, 1, 1), 0.12: u(1.3), 0.3: u(1.1), 0.45: (2.0, 2.0, 2.0, "q"), 0.52: (0, 0, 0)}},
        "staff": {"p": {0: O, 0.5: O, 0.9: (0, 15, 0, "q")}, "s": {0: (1, 1, 1), 0.86: (1, 1, 1), 0.98: (0, 0, 0)}},
        "orbit": {"s": {0: (1, 1, 1), 0.45: (1.7, 1.3, 1.7, "o"), 1.6: (0.8, 1.1, 0.8), 2.5: (0.05, 0.5, 0.05), 2.6: (0, 0, 0)}}, "cards": {"s": {0: (1, 1, 1), 0.3: u(1.3), 0.6: (0, 0, 0)}},
        "shelf": {"p": {0: O, 0.8: O, 1.6: (-9.6, -2, -3.5), 2.55: (-9.6, -2, -3.5), 2.66: (-9.6, -3.4, -3.5), 3.05: (-9.6, 17.0, -4, "q"), 3.12: (-9.6, 16.0, -4), 3.2: (-9.6, 17.0, -4)},
                  "r": {0: O, 1.6: (30, -24, 0), 2.6: (30, -24, 0), 3.05: (-46, -24, 6, "q")}, "s": {0: (1, 1, 1), 1.6: u(1.25), 2.1: u(1.4), 2.3: u(1.25), 2.5: u(1.45), 2.7: u(1.1)}},
        "cover_a": {"r": {0: O, 2.55: (0, -8, 0), 2.7: (0, 86, 0, "q")}}, "cover_b": {"r": {0: O, 2.55: (0, 8, 0), 2.7: (0, -86, 0, "q")}}, "riffle": {"s": {0: (1, 1, 1), 2.5: (1, 1, 1), 2.6: (0, 0, 0)}}},
                    r={0: None, 0.1: (-50, 0, 46, -30, 20), 0.45: (-90, 0, 40, -30, 4), 0.8: hold_r, 1.7: hold_r}, l={0: None, 0.1: (-60, 0, -50, -30), 0.45: (-70, 0, -50, -40), 0.8: hold_l, 1.7: hold_l}, hold=True)
    # ---------- появление: закрытая книга поднимается, раскрывается (0,6), из неё взвиваются листы и вырастает маг
    # (0,95–1,6); книга отходит к боку, он расправляет руки и хохочет ----------
    laugh = {round(2.05 + 0.12 * k, 2): (-20 if k % 2 == 0 else -31, 3 if k % 4 < 2 else -3, 0) for k in range(5)}
    a["arise"] = do(2.9, {
        "torso": {"s": {0: (0, 0, 0), 0.9: (0, 0, 0), 1.25: (0.55, 0.8, 0.55, "o"), 1.6: (1.05, 0.97, 1.05, "o"), 1.75: (1, 1, 1)}, "p": {0: (0, -4.5, -8.5), 0.9: (0, -4.5, -8.5), 1.55: O},
                  "r": {0: (0, -540, 0), 0.9: (0, -540, 0), 1.6: (24, 0, 0, "o"), 1.75: (20, 0, 0), 2.05: (-14, 0, 0), 2.6: (-10, 0, 0), 2.9: (5, 0, 0)}},
        "legs": {"s": {0: (0, 0, 0), 1.05: (0, 0, 0), 1.6: (1, 1, 1, "o")}, "p": {0: (0, -8, -4), 1.05: (0, -8, -4), 1.55: O}, "r": {1.6: (20, 0, 0), 2.05: (-14, 0, 0), 2.6: O, 0: O}},
        "neck": {"r": {0: (30, 0, 0), 1.6: (30, 0, 0), 1.8: (24, 0, 0), **laugh, 2.9: (-3, 0, 0)}},
        "gem": {"s": {0: (0, 0, 0), 1.6: (0, 0, 0), 1.85: u(1.6, "b"), 2.2: u(1)}}, "cards": {"s": {0: (0, 0, 0), 2.2: (0, 0, 0), 2.5: (1, 1, 1)}},
        "orbit": {"s": {0: (0, 0.2, 0), 0.55: (0, 0.2, 0), 0.95: (0.7, 1.4, 0.7, "o"), 1.5: (1.5, 1.2, 1.5), 2.3: (1, 1, 1)}},
        "shelf": {"p": {0: (-9.6, 8, 4), 0.1: (-9.6, 8, 4), 0.55: (-9.6, -2, -3.5, "o"), 1.55: (-9.6, -1, -4.5), 2.1: O}, "r": {0: (-46, -24, 0), 0.1: (-46, -24, 0), 0.55: (30, -24, 0), 1.55: (30, -24, 0), 2.1: O},
                  "s": {0: (1, 1, 1), 0.6: (1, 1, 1), 0.75: u(1.35, "o"), 1.55: u(1.2), 2.1: (1, 1, 1)}},
        "cover_a": {"r": {0: (0, 86, 0), 0.5: (0, 86, 0), 0.7: (0, -12, 0, "o"), 0.9: O}}, "cover_b": {"r": {0: (0, -86, 0), 0.5: (0, -86, 0), 0.7: (0, 12, 0, "o"), 0.9: O}}, "riffle": {"s": {0: (0, 0, 0), 0.6: (0, 0, 0), 0.7: (1, 1, 1)}}},
                    r={0: (-40, 0, -6, -120, 0), 1.6: (-40, 0, -6, -120, 0), 2.05: (-24, 0, 88, -18, 4), 2.6: (-20, 0, 80, -22, 4), 2.9: None}, l={0: (-46, 0, 10, -120), 1.6: (-46, 0, 10, -120), 2.05: (-24, 0, -92, -18), 2.6: (-20, 0, -84, -24), 2.9: None}, hold=True)
    # последний ключ появления — первый ключ покоя: у рук в покое своя фаза, иначе маг дёрнулся бы
    for n, chs in a["arise"]["bones"].items():
        for ch, fr in chs.items():
            if ch in a["idle"]["bones"].get(n, {}):
                idle = a["idle"]["bones"][n][ch]
                fr[max(fr, key=float)]["vector"] = list(idle[min(idle, key=float)]["vector"])
    return a


def mirror_anims(anims):
    """Те же движения зеркально: у двойника из зеркала посох в левой руке."""
    def side_(n):
        return n[:-1] + {"r": "l", "l": "r"}[n[-1]] if n[-2:] in ("_r", "_l") else n

    def flip(ch, frames):
        if ch == "scale":
            return frames
        m = (1, -1, -1) if ch == "rotation" else (-1, 1, 1)
        return {t: {**v, "vector": [round(x * k + 0.0, 3) for x, k in zip(v["vector"], m)]} for t, v in frames.items()}
    return {k: {**v, "bones": {side_(n): {ch: flip(ch, fr) for ch, fr in chs.items()} for n, chs in v["bones"].items()}} for k, v in anims.items()}


MAGE_ACTS = (["pages", "cast", "blink", "runes", "doubles", "roar", "snatch", "steal_in", "steal", "dance_in", "dance", "dazed_in", "dazed"], ["mutter", "leaf", "twitch"])
ENTITIES["mad_mage"], ENTITIES["mage_double"] = ("mad_mage", False, *MAGE_ACTS), ("mage_double", False, *MAGE_ACTS)
ANIMS["mad_mage"], ANIMS["mage_double"] = mage_anims, lambda: mirror_anims(mage_anims())
ANIM_PREFIX["mage_double"] = "mad_mage"


def write_anims(name, kind, anims, bones):
    for a in anims.values():
        missing = set(a["bones"]) - bones
        assert not missing, f"{name}: нет костей {missing}"
    out = {"format_version": "1.8.0", "animations": {f"animation.{name}.{k}": v for k, v in anims.items()}}
    path = RES / "animations" / kind / f"{name}.animation.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(out, indent=1) + "\n", encoding="utf-8", newline="\n")


def main():
    only = set(__import__("sys").argv[1:])  # п. 4.93: имена моделей — пересобрать только их (полный прогон ~15 мин)
    for entity, (source, walks, actions, fidgets) in ENTITIES.items():
        if only and entity not in only:
            continue
        bones = geo(entity, source, None)
        anims = ANIMS[entity]()
        need = {"ambient", "idle", "death", "hurt"} | set(actions) | set(fidgets) | ({"walk"} if walks else set())
        if entity in boss_stages.ARISE:
            need |= {"arise"}
        assert need <= set(anims), f"{entity}: нет анимаций {need - set(anims)}"
        for a in anims.values():
            missing = set(a["bones"]) - bones
            assert not missing, f"{entity}: нет костей {missing}"
            assert "head" not in a["bones"], f"{entity}: голову поворачивает взгляд — анимировать neck"
        prefix = ANIM_PREFIX.get(entity, entity)
        out = {"format_version": "1.8.0", "animations": {f"animation.{prefix}.{k}": v for k, v in anims.items()}}
        path = RES / "animations" / "entity" / f"{entity}.animation.json"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(out, indent=1) + "\n", encoding="utf-8", newline="\n")
        print(entity, len(bones), "костей,", len(anims), "анимаций:", " ".join(anims))
    for name, (kind, fn) in GEAR.items():
        if only and name not in only:
            continue
        bones = geo(name, name, None, GEAR_SRC, kind)
        if kind == "armor":
            need = {"armorHead", "armorBody", "armorRightArm", "armorLeftArm", "armorRightLeg", "armorLeftLeg",
                    "armorRightBoot", "armorLeftBoot", "chest_plate", "belt"}
            assert need <= bones, f"{name}: нет костей брони {need - bones}"
        write_anims(name, kind, fn(), bones)
        print(name, len(bones), "костей")


if __name__ == "__main__":
    main()
