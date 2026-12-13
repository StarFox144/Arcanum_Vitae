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
import pathlib

RES = pathlib.Path("src/main/resources/assets/arcanum")

# Студень и ядро слизей, части с точкой у земли — уже так в GenArt; переопределения не нужны (п. 4.54).
PIVOTS = {}


def center_y(bones):
    """Сдвиг по y, ставящий середину неподвижных частей предмета в начало координат (как середину спрайта)."""
    ys = [c["origin"][1] for b in bones for c in b.get("cubes", [])] + \
         [c["origin"][1] + c["size"][1] for b in bones for c in b.get("cubes", [])]
    return -(min(ys) + max(ys)) / 2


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
            cube = {"origin": [ax + ox, 24 - (ay + oy + sy), az + oz], "size": [sx, sy, sz], "uv": face_uv(c["uv"], (sx, sy, sz))}
            if c.get("inflate"):
                cube["inflate"] = c["inflate"]
            cubes.append(cube)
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
    if kind == "item" and entity not in NO_CENTER:
        dy = round(center_y(bones), 3)
        for b in bones:
            b["pivot"][1] = round(b["pivot"][1] + dy, 3)
            for c in b.get("cubes", []):
                c["origin"][1] = round(c["origin"][1] + dy, 3)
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
    "threshold_guardian": ("threshold_guardian", True, ["attack", "slam", "dash", "chain", "sweep", "roar"], ["flex"]),
    "threshold_sentinel": ("threshold_sentinel", True, ["attack", "guard"], ["flex"]),
    # п. 4.82: Матерь Слизи и её дочери — девы из студня
    # п. 4.88: новые удары Матери — пузыри, щупальца, зов, гейзеры, смена фазы; причуды — колыбель и кружение
    "mother_of_slime": ("mother_of_slime", True, ["lash", "spit", "embrace", "birth", "melt", "rise", "rain", "bubble", "tendril",
                                                  "lure", "geyser", "phase"], ["preen", "cradle", "twirl"]),
    "slime_bubble": ("slime_bubble", False, [], []),
    "slime_tendril": ("slime_tendril", False, ["rise", "slam", "sink"], []),
    # п. 4.83: у каждой дочери своя модель; ключи анимаций — общие (ANIM_PREFIX), файл — свой
    "slime_daughter_caustic": ("slime_daughter_caustic", True, ["lash", "cast"], ["preen"]),
    "slime_daughter_mire": ("slime_daughter_mire", True, ["lash", "cast"], ["preen"]),
    "slime_daughter_brood": ("slime_daughter_brood", True, ["lash", "cast"], ["preen"]),
    # п. 4.85: три голоса Хора — свои модели, ключи анимаций общие (ANIM_PREFIX)
    "choir_silencer": ("choir_silencer", False, ["cast", "note", "call", "chorus", "rise"], ["hymn"]),
    "choir_herald": ("choir_herald", False, ["cast", "note", "call", "chorus", "rise"], ["hymn"]),
    "choir_healer": ("choir_healer", False, ["cast", "note", "call", "chorus", "rise"], ["hymn"]),
    "world_weaver": ("world_weaver", False, ["whip", "weave", "throw", "snare", "warp", "rend", "roar"], ["spin"]),
    "corrupted_beast": ("corrupted_beast", True, ["attack"], ["howl", "sniff"]),
    "whisperer": ("whisperer", True, ["attack"], ["whisper"]),
    "tumor": ("tumor", False, ["spawn"], ["quiver", "lash"]),
    "creeping_slime": ("creeping_slime", False, [], ["jiggle"]),
    # существа мира (п. 4.75); «ходьба» летунов — полёт с места на место
    "ether_moth": ("ether_moth", True, [], ["flutter"]),
    "shardback": ("shardback", True, ["hide", "charge"], ["graze", "shake"]),
    "storm_wisp": ("storm_wisp", True, ["charge", "zap"], ["rumble"]),
    "grove_keeper": ("grove_keeper", True, ["slam", "snare"], ["root", "tend"]),
    "void_ray": ("void_ray", True, ["dive"], ["roll"]),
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
           # п. 4.90: роза из десяти камней вокруг ядра медленно вращается — 36° за цикл, шва нет
           "rose": {"rotation": lin({0: (0, 0, 0), L: (0, 0, 36)})},
           "portal": {"scale": scl(osc(L, (0.04, 0.03, 0), base=(1, 1, 1), cycles=3), "linear")},
           "armor": {"position": pos(osc(L, (0, 0.35, -0.3), cycles=2), "linear")}}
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
    return a


def sentinel_anims():
    """Привратник: щит слева перед собой, копьё справа; выпад копьём, щит вверх; кристалл на спине мерцает."""
    a = {"ambient": anim(4.0, {"crown": {"position": pos(osc(4.0, (0, 0.4, 0), cycles=2), "linear")}}, True)}
    # п. 4.90: копьё — своя кость с осью в кулаке, в привязке древко вдоль z сквозь кулак. Сумма поворотов по x
    # (торс 10 + плечо + предплечье + копьё) задаёт его наклон: −90 — стоймя остриём вверх, 0 — остриём вперёд.
    # В покое локоть согнут, копьё стоит у бока пяткой к земле (−86 — чуть вперёд)
    rest = {"arm_r": (6, 0, 3), "forearm_r": (-80, 0, -3), "spear": (-22, 0, 0), "arm_l": (-24, 0, -4), "forearm_l": (-40, 0, 0)}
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
    a = {"ambient": anim(4.0, amb, True)}
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.6: (1.04, 0.97, 1.04), 1.2: (1, 1, 1), 1.8: (0.98, 1.03, 0.98), 2.4: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": lin(osc(2.4, (12, 0, 14), phase=i * 0.33))}
    a["idle"] = anim(2.4, b, True)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.3: (1.14, 0.88, 1.14), 0.55: (0.92, 1.12, 0.92), 1.0: (1, 1, 1)})},
         "pustules": {"scale": scl({0: (1, 1, 1), 0.3: (1.6, 1.6, 1.6), 0.5: (0.8, 0.8, 0.8), 1.0: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.3: (-25, 0, 10 - 10 * i), 1.0: (0, 0, 0)})}
    a["spawn"] = anim(1.0, b)
    b = {"mass": {"rotation": lin(osc(1.4, (0, 0, 3), cycles=6))}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.35: (0, 40, 0), 0.7: (0, -40, 0), 1.05: (0, 30, 0), 1.4: (0, 0, 0)})}
    a["quiver"] = anim(1.4, b)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.55: (1.08, 0.9, 1.08), 1.0: (1, 1, 1)})}}
    for i in range(4):
        b[f"tent_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.35: (-55, 0, 0), 0.55: (25, 0, 0), 1.0: (0, 0, 0)}, "easeInOutQuad")}
        b[f"tent_{i}b"] = {"rotation": rot({0: (0, 0, 0), 0.35: (-30, 0, 0), 0.55: (20, 0, 0), 1.0: (0, 0, 0)})}
        b[f"tent_{i}c"] = {"rotation": rot({0: (0, 0, 0), 0.35: (-25, 0, 0), 0.55: (15, 0, 0), 1.0: (0, 0, 0)})}
    a["lash"] = anim(1.0, b)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.1: (1.08, 0.92, 1.08), 0.35: (1, 1, 1)})}}
    for i in range(3):
        b[f"stalk_{i}"] = {"rotation": rot({0: (0, 0, 0), 0.1: (-25, 0, 0), 0.35: (0, 0, 0)})}
    a["hurt"] = anim(0.35, b)
    b = {"mass": {"scale": scl({0: (1, 1, 1), 0.2: (1.05, 1.05, 1.05), 1.0: (1.3, 0.2, 1.3)}, "easeInQuad")},
         "pustules": {"scale": scl({0: (1, 1, 1), 1.0: (0, 0, 0)})}}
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
        amb["halo"] = {"rotation": lin({0: (0, 0, 0), L: (0, 0, 45 if voice == "silencer" else -40)})}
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
        call = {"arm_r": {0.3: (-80, 0, 70), 0.8: (-80, 0, 65)}, "forearm_r": {0.3: (-5, 0, 0)},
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
        amb[f"hspindle_{k}"] = {"rotation": lin({0: (0, 0, 0), L: (0, 720 if k % 2 == 0 else -720, 0)})}
    both({0: (0, 0, 0), L: (0, 1440, 0)}, "spindle", amb, fn=lin)
    for i in range(10):
        amb[f"strand_{i}"] = {"rotation": lin(osc(L, (8, 0, 4), phase=i * 0.1, cycles=4))}
        amb[f"strandtip_{i}"] = {"rotation": lin(osc(L, (14, 0, 6), phase=i * 0.1 + 0.12, cycles=4))}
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


ANIMS = {"threshold_guardian": guardian_anims, "threshold_sentinel": sentinel_anims,
         "mother_of_slime": lambda: maiden_anims("mother_of_slime"), "choir_silencer": lambda: voice_anims("silencer"),
         "choir_herald": lambda: voice_anims("herald"), "choir_healer": lambda: voice_anims("healer"),
         "slime_daughter_caustic": lambda: maiden_anims("slime_daughter_caustic"),
         "slime_daughter_mire": lambda: maiden_anims("slime_daughter_mire"),
         "slime_daughter_brood": lambda: maiden_anims("slime_daughter_brood"), "world_weaver": weaver_anims,
         "corrupted_beast": beast_anims, "whisperer": whisperer_anims, "tumor": tumor_anims,
         "creeping_slime": slime_anims, "slime_bubble": bubble_anims, "slime_tendril": tendril_anims,
         "ether_moth": moth_anims, "shardback": shardback_anims, "storm_wisp": storm_wisp_anims, "grove_keeper": keeper_anims,
         "void_ray": ray_anims}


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


def sword_anims(void):
    if not void:
        L = 4.0
        return {"idle": anim(L, {
            "orbit": {"rotation": spin(L), "position": bob(L, 2.5)},
            "gem": {"scale": pulse(L, 1.2, 2)}, "pommel_gem": {"scale": pulse(L, 1.25, 1)},
            "spark_a": rise(L, 0.0, 1.6, 14), "spark_b": rise(L, 1.2, 1.6, 14), "spark_c": rise(L, 2.3, 1.6, 14)}, True)}
    L = 5.0
    return {"idle": anim(L, {
        "orbit": {"rotation": spin(L, -1)},
        "seg_a": {"position": bob(L, 0.25)}, "seg_b": {"position": bob(L, 0.35, 0.5)},
        "seg_c": {"position": bob(L, 0.45, 0.25), "rotation": sway(L, 2, 2.0)},
        "seg_d": {"position": bob(L, 0.6, 0.75), "rotation": sway(L, 2, 3.0, phase=0.5)},
        "gem": {"scale": pulse(L, 1.25, 2)}}, True)}


def tool_anims(kind, void):
    L = 4.0
    bones = {"orbit": {"rotation": spin(L, -1), "position": bob(L, 1.0)},
             "crystal": {"rotation": spin(L), "position": bob(L, 0.8)}}
    if void:
        bones["core"] = {"scale": pulse(L, 1.25, 2)}
        if kind == "pickaxe":
            bones["arm_r"] = {"position": upos({0: (0, 0, 0), 2: (-0.35, 0.3, 0), 4: (0, 0, 0)})}
            bones["arm_l"] = {"position": upos({0: (0, 0, 0), 2: (0.35, 0.3, 0), 4: (0, 0, 0)})}
        elif kind == "axe":
            bones["blade"] = {"position": upos({0: (0, 0, 0), 2: (0.45, 0, 0), 4: (0, 0, 0)})}
        else:
            bones["blade"] = {"position": upos({0: (0, 0, 0), 2: (0, 0.5, 0), 4: (0, 0, 0)})}
    return {"idle": anim(L, bones, True)}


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
            "sigil": {"rotation": rot({0: (0, 0, 0), L: (0, 0, 90)}, "linear")},
            "buckle": {"scale": pulse(L, 1.3, 3)},
            "ring_r": {"rotation": spin(L, 2)}, "ring_l": {"rotation": spin(L, -2)},
            "wing_r": {"rotation": sway(L, 1, 7.0, base=-4.0)}, "wing_l": {"rotation": sway(L, 1, -7.0, base=4.0)},
            # п. 4.73: отклонение от движения даёт физика (обёртки phys_*), здесь — лишь лёгкое колыхание
            # п. 4.77: набедренники и табарды на ходу ведёт физика с упором в ноги — анимация лишь чуть колышет в покое
            "tabard": {"rotation": sway(L, 0, 1.5, phase=0.3)}, "tabard_b": {"rotation": sway(L, 0, 1.5, phase=0.8)},
            "sash": {"rotation": sway(L, 2, 3.0, phase=0.6)},
            "fin_r": {"rotation": sway(L, 1, 10.0, base=6.0)}, "fin_l": {"rotation": sway(L, 1, -10.0, base=-6.0)},
            "knee_r": {"scale": pulse(L, 1.3, 2)}, "knee_l": {"scale": pulse(L, 1.3, 2)}}, True)
        walk = anim(W, {
            "sash": {"rotation": sway(W, 2, 10.0, phase=0.4)},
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
        "ring_r": {"rotation": spin(L, -2)}, "ring_l": {"rotation": spin(L, 2)},
        "mote_r": {"rotation": spin(L, 2)}, "mote_l": {"rotation": spin(L, -2)},
        "void_sigil": {"rotation": rot({0: (0, 0, 0), L: (0, 0, -90)}, "linear"), "position": bob(L, 0.35)},
        "talisman_r": {"rotation": sway(L, 2, 4.0)}, "talisman_l": {"rotation": sway(L, 2, -4.0, phase=0.4)}}, True)
    walk = anim(W, {
        "talisman_r": {"rotation": sway(W, 0, 8.0)}, "talisman_l": {"rotation": sway(W, 0, 8.0, phase=0.5)},
        "cape": {"rotation": sway(W, 0, 3.0, base=2.0)},
        "cape_mid": {"rotation": sway(W, 0, 5.0, base=1.0, phase=0.25)},
        "cape_low": {"rotation": sway(W, 0, 7.0, base=1.0, phase=0.5)},
        "hood_tip": {"rotation": sway(W, 0, 7.0, base=-8.0)},
        "sleeve_r": {"rotation": sway(W, 0, 10.0, base=8.0)}, "sleeve_l": {"rotation": sway(W, 0, 10.0, base=8.0, phase=0.5)}}, True)
    return {"idle": idle, "walk": walk}


# снаряжение → (папка geo/animations, ключевые кадры)
GEAR = {}
for _void, _prefix in ((False, "ether_steel"), (True, "void_matter")):
    GEAR[f"{_prefix}_sword"] = ("item", (lambda v: lambda: sword_anims(v))(_void))
    for _kind in ("pickaxe", "axe", "shovel"):
        GEAR[f"{_prefix}_{_kind}"] = ("item", (lambda k, v: lambda: tool_anims(k, v))(_kind, _void))
# Оружие и инструменты (п. 4.56): начало координат — ноль GenArt у рукояти, трансформы вида считает GenArt.
NO_CENTER = {n for n, (k, _) in GEAR.items() if k == "item"}
GEAR["ether_steel_armor"] = ("armor", lambda: armor_anims(False))
GEAR["void_armor"] = ("armor", lambda: armor_anims(True))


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


def _faces(bones):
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
            inf = c.get("inflate", 0.0)
            lo = [c["origin"][k] - inf for k in range(3)]
            hi = [c["origin"][k] + c["size"][k] + inf for k in range(3)]
            T = _mul(mat(b["name"]), _affine(_rot(c.get("rotation", [0, 0, 0])), c.get("pivot", [0, 0, 0])))
            for axis in range(3):
                a1, a2 = [k for k in range(3) if k != axis]
                if (hi[a1] - lo[a1]) * (hi[a2] - lo[a2]) <= 1e-9:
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


def coplanar_pairs(bones):
    fs = _faces(bones)
    pairs = []
    for i in range(len(fs)):
        f = fs[i]
        d = sum(f["n"][k] * f["pts"][0][k] for k in range(3))
        for j in range(i + 1, len(fs)):
            g = fs[j]
            if g["cube"] is f["cube"]:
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
    touching = set()  # копится за все проходы
    for _ in range(6):
        pairs = coplanar_pairs(bones)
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
