"""Зелья и кухня (п. 4.126): модель медового пирога, рецепты, значки эффектов, записи журнала, поручения, переводы, глава книги.
Значки предметов — GenItems, звуки — GenSounds. Запуск из корня мода: python tools/GenBrew.py (повторный запуск ничего не дублирует)."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenPlants as PL  # noqa: E402
import GenTower as G  # noqa: E402

IDS = ("stoneskin", "honeyward", "bounce", "truesight", "phoenix", "stormblood", "ether_tide", "umbral")
DISHES = ("honey_gingerbread", "glazed_salmon", "forest_stew", "glowcap_soup", "jelly_treat", "caramel_comb", "evening_tea")

# ---------- медовый пирог ----------

SPONGE = [0x7A4418, 0x9C5E24, 0xBE7C34, 0xD89A4C, 0xEBB86A, 0xF6D28C]
GLAZE = [0x9A5206, 0xC4740C, 0xE89A1C, 0xFFBC38, 0xFFD868, 0xFFF0AE]
CREAM = [0xBCA48C, 0xDCC8B0, 0xF0E2CE, 0xFCF4E6, 0xFFFFFF]
BOARD = [0x4A2E18, 0x6A4424, 0x8A5C32, 0xA87644, 0xC2925A]


def cake(eaten):
    """Круглый пирог без первых eaten кусков из шести: коржи и крем видны на срезе, сверху глазурь с потёками."""
    p = PL.Plant("honey_cake" + (f"_{eaten}" if eaten else ""), render="minecraft:cutout", density=1)

    def full(x, z):
        return math.hypot(x - 8, z - 8) <= 6.9

    def cell(x, z):
        x, z = math.floor(x) + 0.5, math.floor(z) + 0.5
        return full(x, z) and (math.degrees(math.atan2(z - 8, x - 8)) + 390) % 360 >= eaten * 60

    def light(n):
        return {(-1, 0, 0): 0.4, (0, 0, -1): 0.2, (0, 0, 1): -0.3, (1, 0, 0): -0.5}.get(tuple(n), 0)

    def paint(q, n):
        if n[1] == 0:
            nx, nz = q[0] + n[0] * 0.5, q[2] + n[2] * 0.5
            if cell(nx, nz):
                return None
            if full(math.floor(nx) + 0.5, math.floor(nz) + 0.5):                         # срез: три коржа, два слоя крема
                y = math.floor(q[1])
                if y == 7:
                    return PL.tone(GLAZE, 2.6 + light(n))
                if y in (3, 5):
                    return PL.tone(CREAM, 2.8 + light(n))
                return PL.tone(SPONGE, 3.1 + light(n) + (PL.hash3((round(q[0]), y, round(q[2])), 2) - 0.5) * 1.4)
            a = math.atan2(q[2] - 8, q[0] - 8)
            side = -0.7 * math.cos(a) - 0.5 * math.sin(a)
            if q[1] > 5.4 - 1.4 * math.sin(a * 5 + 0.6) - 0.8 * math.sin(a * 3 + 2):
                return PL.tone(GLAZE, 2.6 + side + (0.8 if q[1] > 7 else 0))
            if math.floor(q[1]) in (3, 5):                       # крем между коржами виден и снаружи: сплошной бок читался бочкой
                return PL.tone(CREAM, 2.0 + side)
            return PL.tone(SPONGE, 2.6 + side + (0.3 if q[1] > 5 else 0) + (PL.hash3((round(q[0]), round(q[1]), round(q[2])), 1) - 0.5) * 1.3)
        if n[1] < 0:
            return PL.tone(SPONGE, 1)
        d = math.hypot(q[0] - 8, q[2] - 8)
        k = 3.4 - 0.12 * (q[0] - 8 + q[2] - 8) + (0.9 if 5.4 < d < 6.4 and q[0] + q[2] < 14 else 0) + (PL.hash3((q[0], q[2], 1), 5) - 0.5) * 0.6
        return PL.tone(GLAZE, k)

    rows = {}
    for z in range(1, 15):
        xs = [x for x in range(1, 15) if cell(x + 0.5, z + 0.5)]
        runs, start = [], None
        for x in range(1, 16):
            if x in xs and start is None:
                start = x
            if x not in xs and start is not None:
                runs.append((start, x))
                start = None
        rows[z] = runs
    open_ = {}
    for z in range(1, 16):
        now = set(rows.get(z, []))
        for run in [r for r in open_ if r not in now]:
            z0 = open_.pop(run)
            p.box((run[0], 1, z0), (run[1], 8, z), paint, "north south east west up")
        for run in now:
            open_.setdefault(run, z)

    def board(q, n):
        return PL.tone(BOARD, 2.4 + light(n) + (0.8 if n[1] > 0 else 0) + 0.7 * math.sin(q[2] * 1.9 + math.sin(q[0] * 0.5)))
    p.tier(8, 8, 7.7, 0, 1, board, cut=3.0)
    for i in range(24):                                          # бортик из крема: бусины вразнобой по краю
        a = math.radians(i * 15 + 7.5)
        rr, h = 5.1 + 0.25 * (i % 2), 0.7 + 0.45 * PL.hash3((i, 3, 1), 7)
        x, z, w = 8 + rr * math.cos(a), 8 + rr * math.sin(a), 0.62 + 0.12 * (i % 3)
        if all(cell(x + s * w, z + t * w) for s in (-1, 1) for t in (-1, 1)):
            p.box((x - w, 8, z - w), (x + w, 8 + h, z + w), lambda q, n: PL.tone(CREAM, 2.8 + light(n) + (1.0 if n[1] else 0)), "north south east west up")
    for i, (a, rr, w, d, h) in enumerate(((22, 3.1, 1.1, 0.7, 0.8), (70, 2.2, 0.7, 1.0, 0.6), (112, 3.4, 0.8, 0.8, 1.0), (160, 2.4, 1.2, 0.7, 0.7), (205, 3.3, 0.7, 1.0, 0.9),
                                          (250, 2.3, 0.9, 0.6, 0.6), (290, 3.5, 0.7, 1.1, 0.8), (335, 2.6, 1.0, 0.8, 1.0))):   # капли карамели
        x, z = 8 + rr * math.cos(math.radians(a)), 8 + rr * math.sin(math.radians(a))
        if all(cell(x + s * w, z + t * d) for s in (-1, 1) for t in (-1, 1)):
            p.box((x - w, 8, z - d), (x + w, 8 + h, z + d), lambda q, n: PL.tone(SPONGE, 1.2 + 1.2 * light(n) + (1.3 if n[1] else 0)), "north south east west up")
    return p.write()


def blocks():
    for i in range(6):
        cake(i)
    G.write(G.ASSETS / "blockstates" / "honey_cake.json", {"variants": {f"eaten={i}": {"model": "arcanum:block/honey_cake" + (f"_{i}" if i else "")} for i in range(6)}})
    for n in [f"{k}_{b}" for k in ("elixir", "flask") for b in IDS] + list(DISHES) + ["throwing_flask", "honey_cake"]:
        G.write(G.ASSETS / "models" / "item" / f"{n}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{n}"}})


# ---------- значки эффектов: 18×18, пиксель в пиксель ----------

def _pix(fig, pal, glow=None):
    """fig(x, y) → яркость 0…1 или None; контур — самый тёмный тон палитры."""
    a = np.zeros((18, 18, 4), np.uint8)
    v = [[fig(x + 0.5, y + 0.5) for x in range(18)] for y in range(18)]
    for y in range(18):
        for x in range(18):
            k = v[y][x]
            if k is not None:
                c = k if isinstance(k, tuple) else PL.tone(pal[1:], k * (len(pal) - 2))
            elif any(0 <= x + i < 18 and 0 <= y + j < 18 and v[y + j][x + i] is not None for i, j in ((0, 1), (1, 0), (0, -1), (-1, 0))):
                c = pal[0]
            else:
                continue
            c = c[0] if isinstance(c, tuple) else c
            a[y, x] = (c >> 16 & 255, c >> 8 & 255, c & 255, 255)
    return a


def _seg(x, y, pts):
    d = 99.0
    for (ax, ay), (bx, by) in zip(pts, pts[1:]):
        ex, ey = bx - ax, by - ay
        t = max(0, min(1, ((x - ax) * ex + (y - ay) * ey) / (ex * ex + ey * ey)))
        d = min(d, math.hypot(x - ax - ex * t, y - ay - ey * t))
    return d


def effect_icons():
    out = G.ASSETS / "textures" / "mob_effect"
    lit = lambda x, y: 0.62 - 0.045 * (x - 9 + y - 9)

    def stone(x, y):                                             # валун с гранями и трещиной
        if abs(x - 9) * 0.8 + abs(y - 9.6) * 0.62 > 6.0 or y < 3.4 or y > 15 or not 1.8 < x < 16.2:
            return None
        if _seg(x, y, [(10.6, 3), (9.2, 7), (11, 9.6), (9.8, 13)]) < 0.55:
            return 0.0
        return 0.9 if x + y * 1.4 < 14.5 else 0.62 if x < 10 else 0.4 if y < 11 else 0.22

    def flame(x, y):
        r = 5.4 - max(0, 9.5 - y) * 0.72 + 0.7 * math.sin(y * 1.5 + x * 0.3)
        if y > 16 or y < 1.6 or math.hypot((x - 9 - 1.2 * math.sin(y * 0.55)) / max(0.3, r), max(0, y - 10.6) / 5.4) > 1:
            return None
        d = math.hypot((x - 9) / 3.1, (y - 12.4) / 4.0)
        return 1.0 if d < 0.6 else 0.75 if d < 1 else 0.45 if d < 1.5 else 0.2

    def bolt(x, y):
        poly = [(10.8, 1.2), (4.2, 9.8), (8.2, 9.8), (6.2, 16.6), (14, 7.4), (9.8, 7.4), (12.6, 1.2)]
        inside, j = False, len(poly) - 1
        for i in range(len(poly)):
            (xi, yi), (xj, yj) = poly[i], poly[j]
            if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
                inside = not inside
            j = i
        return None if not inside else 1.0 if x + y * 0.55 < 12.3 else 0.62 if y < 9.5 else 0.4

    def wave(x, y):                                              # гребень волны, под ним вода
        crest = _seg(x, y, [(1.6, 13), (3.2, 8), (7, 4), (11.4, 4), (14, 6.6), (13.2, 9.2), (11, 9)])
        body = y > 11.4 + 0.7 * math.sin(x * 1.1) and y < 16 and 1.4 < x < 16.6 or math.hypot(x - 4.4, y - 11.4) < 3.4
        if crest < 1.5:
            return 1.0 if crest < 0.6 and y < 9 else 0.72
        return (0.5 if y < 13.4 else 0.25) if body else None

    def eye(x, y):
        lid = 5.0 * math.cos((x - 9) / 8.2 * math.pi / 2) if abs(x - 9) < 8.2 else 0
        if abs(y - 9) > lid:
            return None
        d = math.hypot(x - 9, y - 9)
        if d < 1.5:
            return 0.0
        return (1.0 if math.hypot(x - 7.6, y - 7.6) < 1 else 0.55 if y < 9 else 0.35) if d < 3.7 else 0.95

    def drop(x, y):
        r = 5.45 if y > 10.4 else 5.45 - (10.4 - y) * 0.7
        if r <= 0.2 or y < 1.8 or math.hypot((x - 9) / r, max(0, y - 10.4) / 5.4) > 1:
            return None
        return 1.0 if math.hypot(x - 6.9, (y - 9.6) * 0.7) < 1.3 else 0.72 - 0.05 * (x - 6) - (0.2 if y > 13 else 0)

    def jelly(x, y):                                             # студень подпрыгнул над тенью
        if 14.6 < y < 16.4 and abs(x - 9) < 5.2:
            return 0.0
        d = math.hypot((x - 9) / 6.4, (y - 7) / 5.0)
        if d > 1:
            return None
        return 1.0 if math.hypot(x - 6.6, y - 4.8) < 1.5 else 0.75 - 0.045 * (x - 6 + y - 5)

    def moon(x, y):
        if math.hypot(x - 13.2, y - 6) < 1.2:
            return 1.0
        if math.hypot(x - 8, y - 9.2) > 6.9 or math.hypot(x - 11.4, y - 7) < 5.6:
            return None
        return 0.9 if x + y < 11 else 0.6 if y < 12.5 else 0.4

    def mug(x, y):                                               # кружка с паром
        if y < 6:
            return (0xFFFFFF,) if _seg(x, y, [(6.4, 5.4), (5.4, 3.8), (6.6, 2.4), (5.8, 1)]) < 0.55 or _seg(x, y, [(10.4, 5.4), (9.4, 3.8), (10.6, 2.4), (9.8, 1)]) < 0.55 else None
        if 7 < y < 16 and 2.6 < x < 12.6 and not (y > 15 and (x < 3.6 or x > 11.6)):
            return (0x7A3A14,) if y < 8.2 and 3.6 < x < 11.6 else 0.95 if x < 5 else 0.6 if x < 9.6 else 0.35
        d = math.hypot(x - 12.8, y - 11)
        return 0.5 if x > 12.6 and 1.6 < d < 3.2 else None

    pals = {
        "stoneskin": (stone, [0x2A1E14, 0x4E3C2A, 0x7A6248, 0xA48A68, 0xCDB48C, 0xF0DEBA]),
        "phoenix": (flame, [0x5A0A04, 0xB42A08, 0xF0601A, 0xFF9A30, 0xFFD062, 0xFFF8C8]),
        "stormblood": (bolt, [0x0C1E5A, 0x1E46A8, 0x3C80E0, 0x74B8FF, 0xB4E2FF, 0xFFFFFF]),
        "ether_tide": (wave, [0x04403E, 0x0C7A70, 0x1EB49C, 0x5CE4C4, 0xAAFBE2, 0xFFFFFF]),
        "truesight": (eye, [0x2A1058, 0x3A1A78, 0x7A44D0, 0xB488F8, 0xDCC0FF, 0xFFFFFF]),
        "honeyward": (drop, [0x6A2C02, 0xB05A06, 0xE48C14, 0xFFB62E, 0xFFDA70, 0xFFF8CC]),
        "bounce": (jelly, [0x0E4A14, 0x227E22, 0x48B036, 0x86E05A, 0xC0F898, 0xF6FFE0]),
        "umbral": (moon, [0x120A2C, 0x2C1E56, 0x523C90, 0x8468C8, 0xB8A4F0, 0xF0E8FF]),
        "cozy": (mug, [0x3A160A, 0x6A2E16, 0x9A4A26, 0xC46C3C, 0xE49660, 0xF8C494]),
    }
    for n, (fn, pal) in pals.items():
        Image.fromarray(_pix(fn, pal), "RGBA").save(out / f"{n}.png")
    return list(pals)


# ---------- данные ----------

BREWING = {     # настой: (катализатор, эссенции, запись журнала)
    "stoneskin": ("arcanum:ash_thistle", dict(saxum=8, tutela=6, aqua=4), "brewing"),
    "honeyward": ("arcanum:honey_bell", dict(vita=8, tutela=4, aqua=4), "brewing"),
    "bounce": ("arcanum:jelly_bulb", dict(motus=8, ventus=4, aqua=4), "brewing"),
    "truesight": ("arcanum:glowcap", dict(sensus=8, lux=6, aqua=4), "brewing"),
    "phoenix": ("arcanum:night_bloom", dict(ignis=12, vita=10, anima=4, aqua=4), "strong_brews"),
    "stormblood": ("arcanum:storm_quartz", dict(tempestas=10, potentia=6, aqua=4), "strong_brews"),
    "ether_tide": ("arcanum:luminite", dict(magia=10, potentia=4, aqua=6), "strong_brews"),
    "umbral": ("arcanum:veil_silk", dict(umbra=10, pannus=6, aqua=4), "strong_brews"),
}


def shapeless(name, count, *items):
    G.write(G.DATA / G.NS / "recipe" / f"{name}.json", {"type": "minecraft:crafting_shapeless", "category": "misc", "ingredients": [
        {"tag": i[1:]} if i[0] == "#" else {"item": i if ":" in i else G.rl(i)} for i in items], "result": {"id": G.rl(name), "count": count}})


def shaped(name, count, pattern, **keys):
    G.write(G.DATA / G.NS / "recipe" / f"{name}.json", {"type": "minecraft:crafting_shaped", "category": "misc", "pattern": pattern, "key": {
        k: {"tag": i[1:]} if i[0] == "#" else {"item": i if ":" in i else G.rl(i)} for k, i in keys.items()}, "result": {"id": G.rl(name), "count": count}})


def recipes():
    for n, (cat, ess, entry) in BREWING.items():
        G.write(G.DATA / G.NS / "recipe" / "crucible" / f"brew_{n}.json", {
            "type": "arcanum:crucible", "research": f"arcanum:alchemy/{entry}", "catalyst": {"item": cat},
            "essences": {f"arcanum:{k}": v for k, v in ess.items()}, "result": {"id": f"arcanum:elixir_{n}", "count": 3}})
    shaped("throwing_flask", 4, [" S ", "G G", " G "], S="minecraft:string", G="#c:glass_blocks/colorless")
    shapeless("honey_gingerbread", 4, "minecraft:wheat", "minecraft:wheat", "minecraft:honey_bottle", "minecraft:cocoa_beans")
    shapeless("glazed_salmon", 1, "minecraft:cooked_salmon", "minecraft:honey_bottle")
    shapeless("forest_stew", 1, "minecraft:bowl", "#c:mushrooms", "minecraft:carrot", "minecraft:baked_potato", "honey_bell")
    shapeless("glowcap_soup", 1, "minecraft:bowl", "glowcap", "glowcap", "minecraft:sugar")
    shapeless("jelly_treat", 2, "jelly_bulb", "minecraft:sugar", "minecraft:sweet_berries")
    shapeless("evening_tea", 2, "honey_bell", "minecraft:honey_bottle", "#minecraft:small_flowers", "minecraft:sugar")
    shaped("honey_cake", 1, ["HCH", "SES", "WWW"], H="minecraft:honey_bottle", C="caramel_comb", S="minecraft:sugar", E="minecraft:egg", W="minecraft:wheat")
    for kind, time in (("smelting", 200), ("smoking", 100), ("campfire_cooking", 600)):
        G.write(G.DATA / G.NS / "recipe" / f"caramel_comb_{kind}.json", {"type": f"minecraft:{kind}", "category": "food", "ingredient": {"item": "minecraft:honeycomb"},
                                                                         "result": {"id": "arcanum:caramel_comb"}, "experience": 0.2, "cookingtime": time})
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / "honey_cake.json", {"type": "minecraft:block", "pools": [{
        "rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:honey_cake"}],
        "conditions": [{"condition": "minecraft:block_state_property", "block": "arcanum:honey_cake", "properties": {"eaten": "0"}}]}]})
    G.T.ERRANDS = {
        "cake": ("bring", "honey_cake", 1, 0, None, 7, [("minecraft:emerald", 7), ("honey_bell", 3)], 1, 0),
        "tea": ("bring", "evening_tea", 4, 0, None, 7, [("minecraft:emerald", 6), ("insight_dust", 1)], 1, 0),
        "phoenix": ("bring", "elixir_phoenix", 1, 2, "alchemy/strong_brews", 5, [("minecraft:emerald", 14), ("star_fragment", 1)], 0, 2),
    }
    G.errands()


# ---------- журнал ----------

RESEARCH = {
    "alchemy/brewing": {
        "tab": "arcanum:alchemy", "position": [8, 8], "icon": {"item": "arcanum:elixir_honeyward"}, "parents": ["arcanum:alchemy/clear_mind"],
        "stages": [{"requirements": [{"type": "item", "item": "minecraft:glass_bottle", "amount": 3}, {"type": "scan", "target": "arcanum:honey_bell"}],
                    "pages": ["arcanum:alchemy/brewing/1"] + [{"recipe": f"arcanum:crucible/brew_{n}"} for n, b in BREWING.items() if b[2] == "brewing"]}]},
    "alchemy/flasks": {
        "tab": "arcanum:alchemy", "position": [6, 8], "icon": {"item": "arcanum:throwing_flask"}, "parents": ["arcanum:alchemy/brewing"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:elixir_honeyward", "amount": 1}],
                    "pages": ["arcanum:alchemy/flasks/1", {"recipe": "arcanum:throwing_flask"}, "arcanum:alchemy/flasks/2"]}]},
    "alchemy/strong_brews": {
        "tab": "arcanum:alchemy", "position": [10, 8], "icon": {"item": "arcanum:elixir_phoenix"}, "parents": ["arcanum:alchemy/brewing"],
        "stages": [{"requirements": [{"type": "weave", "anchors": ["arcanum:ignis", "arcanum:vita"], "radius": 3}],
                    "pages": ["arcanum:alchemy/strong_brews/1"] + [{"recipe": f"arcanum:crucible/brew_{n}"} for n, b in BREWING.items() if b[2] == "strong_brews"]}]},
    "basics/honey_kitchen": {
        "tab": "arcanum:basics", "position": [0, 10], "icon": {"item": "arcanum:honey_cake"}, "parents": ["arcanum:basics/amber"],
        "stages": [{"requirements": [{"type": "item", "item": "minecraft:honey_bottle", "amount": 1}],
                    "pages": ["arcanum:basics/honey_kitchen/1"] + [{"recipe": f"arcanum:{n}"} for n in (
                        "honey_gingerbread", "glazed_salmon", "forest_stew", "glowcap_soup", "jelly_treat", "caramel_comb_smelting", "evening_tea", "honey_cake")]}]},
}

NAMES = {  # настой: (имя, что даёт эликсир, что делает колба) по-русски и по-английски
    "stoneskin": (("Каменная кожа", "Урон меньше на 30 %, вас не отбросить. Шаг чуть медленнее.", "Врагов рядом сковывает камень."),
                  ("Stoneskin", "Take 30% less damage and never get knocked back. You walk a little slower.", "Turns nearby foes to stone for a moment.")),
    "phoenix": (("Искра Феникса", "Смертельный удар вернёт вас к жизни с шестью сердцами, а врагов обожжёт.", "Огненный взрыв, который поджигает всех врагов."),
                ("Phoenix Spark", "A deadly blow brings you back with six hearts and burns the foes around.", "A burst of fire that sets every foe ablaze.")),
    "stormblood": (("Громовая жила", "Каждый удар рукой перескакивает молнией ещё на двух врагов.", "Молния бьёт врага и перескакивает ещё на четырёх."),
                   ("Stormblood", "Every melee hit arcs as lightning to two more foes.", "Lightning strikes a foe and arcs to four more.")),
    "ether_tide": (("Эфирный прилив", "Посохи и батареи при вас наполняются эфиром: 1 в секунду.", "Воронка стягивает врагов в одну точку."),
                   ("Ether Tide", "Staffs and batteries you carry refill with ether: 1 per second.", "A vortex drags foes into one spot.")),
    "truesight": (("Око сумерек", "Живые существа видны сквозь стены за 24 блока. Ночное зрение.", "Вспышка ослепляет врагов, и они теряют цель."),
                  ("Truesight", "See living things through walls up to 24 blocks away. Night vision.", "A flash blinds foes and makes them lose their target.")),
    "honeyward": (("Медовый покров", "Немного лечит. Тот, кто вас ударит, вязнет в меду и слабеет.", "Мёд растекается лужами, враги вязнут."),
                  ("Honeyward", "Heals a little. Whoever hits you gets stuck in honey and weakened.", "Honey spills into sticky patches that slow foes.")),
    "bounce": (("Прыгучий студень", "Падение не ранит, а подбрасывает. Крадитесь, чтобы не отскочить.", "Подбрасывает врагов высоко в воздух."),
               ("Bouncing Jelly", "Falling does not hurt, it bounces you back up. Sneak to land softly.", "Launches foes high into the air.")),
    "umbral": (("Сумеречный плащ", "Невидимость до первого удара. Монстры теряют вас из виду.", "Облако мрака: враги слепнут, а вы в нём невидимы."),
               ("Umbral Cloak", "Invisible until your first hit. Monsters lose sight of you.", "A cloud of gloom: foes go blind while you turn invisible in it.")),
}

RU = {
    "item.arcanum.throwing_flask": "Метательная колба",
    "tooltip.arcanum.throwing_flask": "Наполните настоем из Тигля и бросайте",
    "tooltip.arcanum.elixir_time": "Действует %s",
    "tooltip.arcanum.evening_tea": "Снимает временное Помутнение: %s",
    "entity.arcanum.thrown_flask": "Метательная колба",
    "item.arcanum.honey_gingerbread": "Медовый пряник",
    "item.arcanum.glazed_salmon": "Лосось в медовой глазури",
    "item.arcanum.forest_stew": "Лесное рагу",
    "item.arcanum.glowcap_soup": "Суп из светоносов",
    "item.arcanum.jelly_treat": "Лакомый студень",
    "item.arcanum.caramel_comb": "Карамельные соты",
    "item.arcanum.evening_tea": "Вечерний настой",
    "block.arcanum.honey_cake": "Медовый пирог",
    "errand.arcanum.cake": "Пирог к чаю",
    "errand.arcanum.cake.text": "Завтра мой день рождения. Который по счёту, не помню, а вот вкус медового пирога помню отлично.",
    "errand.arcanum.tea": "Спокойный вечер",
    "errand.arcanum.tea.text": "После Изнанки в голове шумит чужими голосами. Заварите вечернего настоя, он их убаюкает.",
    "errand.arcanum.phoenix": "Вторая жизнь",
    "errand.arcanum.phoenix.text": "Дальше по дороге перевал, с которого не все возвращаются. С Искрой Феникса я рискну.",
    "effect.arcanum.cozy": "Уют",
    "effect.arcanum.cozy.description": "Раны понемногу затягиваются, если вас никто не трогает.",
    "message.arcanum.brew_dumped": "Настой вылит",
    "message.arcanum.brew_busy": "В Тигле настой. Разлейте его по склянкам или вылейте: Shift и пустая рука",
    "hud.arcanum.brew": "%s, порций: %s",
    "jei.arcanum.info.flask": "Сварите настой в Тигле и зачерпните его метательной колбой. Одного настоя хватает на три порции.",
    "jei.arcanum.info.elixir": "Сварите настой в Тигле и зачерпните его стеклянной бутылочкой. Одного настоя хватает на три порции.",
    "research.arcanum.alchemy.brewing": "Настои",
    "research.arcanum.alchemy.brewing.desc": "Не каждое зелье варят в стойке.",
    "journal.arcanum.alchemy.brewing.1": "Если бросить в раствор живую траву вместо металла, Тигель не выплюнет её обратно. Раствор станет **настоем**: густым, цветным и светящимся.\n\nВ полном Тигле три порции. Наберите их в **стеклянные бутылки** и пейте. Пока внутри настой, Тигель ничего другого не варит. Лишнее можно вылить: Shift и пустая рука, вреда не будет.",
    "research.arcanum.alchemy.flasks": "Метательные колбы",
    "research.arcanum.alchemy.flasks.desc": "Тонкое стекло, плохой характер.",
    "journal.arcanum.alchemy.flasks.1": "Один и тот же настой ведёт себя по-разному. Выпитый защищает вас. Разбитый о врага достаётся врагу, и ему это не нравится.",
    "journal.arcanum.alchemy.flasks.2": "Зачерпните настой **метательной колбой** и бросьте. Колба разобьётся обо всё, во что попадёт, и заденет врагов рядом. Вас и ваших зверей она не тронет. Колбы можно заряжать и в раздатчик.",
    "research.arcanum.alchemy.strong_brews": "Сильные настои",
    "research.arcanum.alchemy.strong_brews.desc": "Три порции на крайний случай.",
    "journal.arcanum.alchemy.strong_brews.1": "Эти четыре настоя варят из редкостей: огнецвета, грозового кварца, люминита и вуалевого шёлка. **Искра Феникса** спасает от смерти один раз. **Сумеречный плащ** спадает с первым же вашим ударом, так что бейте наверняка.",
    "research.arcanum.basics.honey_kitchen": "Медовая кухня",
    "research.arcanum.basics.honey_kitchen.desc": "Голодный маг колдует плохо.",
    "journal.arcanum.basics.honey_kitchen.1": "Мёд, грибы и немного терпения. Блюда из медового леса сытнее обычных и дают небольшой полезный эффект.\n\n**Уют** понемногу лечит, пока вас никто не бьёт. **Медовый пирог** ставят на стол: в нём шесть кусков, хватит всем.",
}

EN = {
    "item.arcanum.throwing_flask": "Throwing Flask",
    "tooltip.arcanum.throwing_flask": "Fill it with a brew from the Crucible and throw",
    "tooltip.arcanum.elixir_time": "Lasts %s",
    "tooltip.arcanum.evening_tea": "Removes temporary Warp: %s",
    "entity.arcanum.thrown_flask": "Throwing Flask",
    "item.arcanum.honey_gingerbread": "Honey Gingerbread",
    "item.arcanum.glazed_salmon": "Honey-Glazed Salmon",
    "item.arcanum.forest_stew": "Forest Stew",
    "item.arcanum.glowcap_soup": "Glowcap Soup",
    "item.arcanum.jelly_treat": "Jelly Treat",
    "item.arcanum.caramel_comb": "Caramel Comb",
    "item.arcanum.evening_tea": "Evening Tea",
    "block.arcanum.honey_cake": "Honey Cake",
    "errand.arcanum.cake": "Cake for Tea",
    "errand.arcanum.cake.text": "Tomorrow is my birthday. I forget which one, but I remember the taste of honey cake very well.",
    "errand.arcanum.tea": "A Quiet Evening",
    "errand.arcanum.tea.text": "After the Underside my head hums with other people's voices. Brew some evening tea, it lulls them to sleep.",
    "errand.arcanum.phoenix": "A Second Life",
    "errand.arcanum.phoenix.text": "There is a pass ahead that not everyone returns from. With a Phoenix Spark I will risk it.",
    "effect.arcanum.cozy": "Cozy",
    "effect.arcanum.cozy.description": "Wounds slowly close while nobody harms you.",
    "message.arcanum.brew_dumped": "The brew is poured out",
    "message.arcanum.brew_busy": "There is a brew in the Crucible. Bottle it, or pour it out: Shift and an empty hand",
    "hud.arcanum.brew": "%s, portions: %s",
    "jei.arcanum.info.flask": "Cook a brew in the Crucible and scoop it with a Throwing Flask. One brew gives three portions.",
    "jei.arcanum.info.elixir": "Cook a brew in the Crucible and scoop it with a glass bottle. One brew gives three portions.",
    "research.arcanum.alchemy.brewing": "Brews",
    "research.arcanum.alchemy.brewing.desc": "Not every potion needs a brewing stand.",
    "journal.arcanum.alchemy.brewing.1": "Drop a living herb into the solution instead of metal and the Crucible will not spit it back. The solution turns into a **brew**: thick, bright and glowing.\n\nA full Crucible holds three portions. Fill **glass bottles** and drink them. While a brew is inside, the Crucible cooks nothing else. You can pour the rest out safely: Shift and an empty hand.",
    "research.arcanum.alchemy.flasks": "Throwing Flasks",
    "research.arcanum.alchemy.flasks.desc": "Thin glass, bad temper.",
    "journal.arcanum.alchemy.flasks.1": "One brew behaves in two ways. Drunk, it protects you. Smashed against a foe, it belongs to the foe, and the foe will not like it.",
    "journal.arcanum.alchemy.flasks.2": "Scoop a brew with a **throwing flask** and throw it. The flask breaks on whatever it hits and affects the foes nearby. It never harms you or your pets. Dispensers can shoot flasks too.",
    "research.arcanum.alchemy.strong_brews": "Strong Brews",
    "research.arcanum.alchemy.strong_brews.desc": "Three portions for the worst of days.",
    "journal.arcanum.alchemy.strong_brews.1": "These four brews need rare things: night bloom, storm quartz, luminite and veil silk. **Phoenix Spark** saves you from death once. The **Umbral Cloak** falls with your very first hit, so make it count.",
    "research.arcanum.basics.honey_kitchen": "Honey Kitchen",
    "research.arcanum.basics.honey_kitchen.desc": "A hungry mage casts poorly.",
    "journal.arcanum.basics.honey_kitchen.1": "Honey, mushrooms and a little patience. Dishes from the honey forest are more filling than usual and give a small helpful effect.\n\n**Cozy** heals you slowly while nobody hits you. A **honey cake** goes on the table: it has six slices, enough for everyone.",
}
for _n, (_ru, _en) in NAMES.items():
    for _t, _v, _e, _f in ((RU, _ru, "Эликсир: %s", "Колба: %s"), (EN, _en, "Elixir: %s", "Flask: %s")):
        _t |= {f"item.arcanum.elixir_{_n}": _e % _v[0], f"item.arcanum.flask_{_n}": _f % _v[0], f"effect.arcanum.{_n}": _v[0], f"brew.arcanum.{_n}": _v[0],
               f"effect.arcanum.{_n}.description": _v[1], f"tooltip.arcanum.elixir.{_n}": _v[1], f"tooltip.arcanum.flask.{_n}": _v[2]}

GUIDE = {
    "ru_ru": {"id": "brews", "icon": "arcanum:elixir_phoenix", "title": "Зелья и кухня", "content": [
        "**Настой** варят в Тигле: воду нагрейте, растворите эссенции и последней бросьте траву. Раствор сменит цвет и засветится.",
        {"items": [f"arcanum:elixir_{n}" for n in IDS]},
        {"h": "Как разлить"},
        "В полном Тигле **три порции**. Стеклянной бутылкой набирают **эликсир**, его пьют. **Метательной колбой** набирают колбу, её бросают. Пока настой внутри, Тигель занят. Вылить лишнее: Shift и пустая рука.",
        {"h": "Восемь настоев"},
        *[f"**{NAMES[n][0][0]}.** Выпить: {NAMES[n][0][1][0].lower() + NAMES[n][0][1][1:]} Бросить: {NAMES[n][0][2][0].lower() + NAMES[n][0][2][1:]}" for n in IDS],
        {"tip": "Боссов настои не каменят и не тянут: они только вязнут и получают урон."},
        {"h": "Медовая кухня"},
        {"items": [f"arcanum:{n}" for n in (*DISHES, "honey_cake")]},
        "**Пряник** даёт Скорость, **лосось** — дыхание под водой, **суп из светоносов** — ночное зрение, **студень** — отскок, **карамельные соты** — запас сердец.",
        "**Лесное рагу**, **вечерний настой** и **медовый пирог** дают **Уют**: раны затягиваются, пока вас никто не бьёт. Настой ещё и снимает немного временного Помутнения.",
        {"tip": "Соты для карамели жарят в печи, коптильне или на костре."}]},
    "en_us": {"id": "brews", "icon": "arcanum:elixir_phoenix", "title": "Brews and Kitchen", "content": [
        "A **brew** is cooked in the Crucible: heat the water, dissolve the essences and drop the herb last. The solution changes colour and starts to glow.",
        {"items": [f"arcanum:elixir_{n}" for n in IDS]},
        {"h": "Filling bottles"},
        "A full Crucible holds **three portions**. A glass bottle takes an **elixir** to drink. A **throwing flask** takes a flask to throw. While a brew is inside, the Crucible is busy. To pour it out: Shift and an empty hand.",
        {"h": "Eight brews"},
        *[f"**{NAMES[n][1][0]}.** Drink: {NAMES[n][1][1][0].lower() + NAMES[n][1][1][1:]} Throw: {NAMES[n][1][2][0].lower() + NAMES[n][1][2][1:]}" for n in IDS],
        {"tip": "Brews do not petrify or drag bosses: they only slow them and deal damage."},
        {"h": "Honey kitchen"},
        {"items": [f"arcanum:{n}" for n in (*DISHES, "honey_cake")]},
        "**Gingerbread** gives Speed, **salmon** lets you breathe underwater, **glowcap soup** gives night vision, a **jelly treat** makes you bounce, a **caramel comb** adds extra hearts.",
        "**Forest stew**, **evening tea** and **honey cake** make you **Cozy**: wounds close while nobody hits you. The tea also removes a little temporary Warp.",
        {"tip": "Honeycomb turns to caramel in a furnace, a smoker or on a campfire."}]},
}


def texts():
    for name, r in RESEARCH.items():
        G.write(G.DATA / G.NS / G.NS / "research" / f"{name}.json", r)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "great_hive") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    blocks()
    effect_icons()
    recipes()
    texts()
    print("brew 4.126: ok")
