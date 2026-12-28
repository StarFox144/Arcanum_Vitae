"""Великий улей и Королева Улья (п. 4.125): модели блоков, рецепты, добыча, структура, записи журнала, переводы, глава гайда.
Картинки блоков — GenArt.hive_blocks, существа — GenArt + GenGeo, скипетр — GenPixelGear, царское молочко — GenItems,
звуки — GenSounds. Запуск из корня мода: python tools/GenHive.py (повторный запуск ничего не дублирует)."""
import json
import math
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenPlants as PL  # noqa: E402
import GenTower as G  # noqa: E402

BM, IM = G.ASSETS / "models" / "block", G.ASSETS / "models" / "item"

# ---------- блоки ----------

CLAY = [0x4A2414, 0x6E3A22, 0x8E5032, 0xAC6844, 0xC8845A, 0xE0A478]
GLAZE = [0x8A4A08, 0xB86C10, 0xDC9420, 0xF4B840, 0xFFDC80]
WAX = [0x9A6E30, 0xB98A42, 0xD2A65A, 0xE2BC74, 0xEECF8E, 0xF7E0AC, 0xFFF2CE]
HONEY = [0x7A3C06, 0xA45A0A, 0xCC7E14, 0xECA228, 0xFFC650, 0xFFE498]
EMBERS = {"ready": [0x3A1408, 0x7A2408, 0xC84810, 0xFF8A24, 0xFFC860], "smoking": [0x8A2408, 0xD04A0C, 0xFF8420, 0xFFBE4A, 0xFFF0B0], "ash": [0x3A3634, 0x524E4A, 0x6E6862, 0x8C867E, 0xA8A298]}


def shade(pal, k, n, p, salt=0, grain=0.7):
    """Тон с боковым светом и зерном."""
    k += {(-1, 0, 0): 0.5, (0, 0, -1): 0.25, (0, 1, 0): 0.7, (0, 0, 1): -0.4, (1, 0, 0): -0.6}.get(tuple(n), -0.8)
    return PL.tone(pal, k + (PL.hash3(tuple(round(v * 2) for v in p), salt) - 0.5) * grain)


def disc(p, r, y0, y1, paint, n=7, faces="up north south east west", cx=8.0, cz=8.0, glow=False, shade=True):
    """Круглый ярус из n полос: сторона, прижатая к соседней полосе, не рисуется (в отличие от Plant.tier — без вырезов «плюсом»)."""
    e = [r * math.sin(math.pi / 2 * (2 * i / n - 1)) for i in range(n + 1)]                       # к краям полосы уже
    w = [math.sqrt(max(0.0, r * r - min(abs(e[i]), abs(e[i + 1])) ** 2 * 0.55 - max(abs(e[i]), abs(e[i + 1])) ** 2 * 0.45)) for i in range(n)]
    for i in range(n):
        if w[i] < 0.25:
            continue

        def f(q, nn, i=i):
            j = i + int(nn[2])
            return None if nn[2] and 0 <= j < n and abs(q[0] - cx) < w[j] else paint(q, nn)
        p.box((cx - w[i], y0, cz + e[i]), (cx + w[i], y1, cz + e[i + 1]), f, faces, glow=glow, shade=shade)


def ring(p, r, thick, y0, height, paint, cx=8.0, cz=8.0):
    """Стенка по кругу из 16 прямых кусков; height(номер) — где у куска верх."""
    half = (r + thick / 2) * math.tan(math.pi / 16)
    for i in range(16):
        side, k = i // 4, i % 4
        deg = (0, 22.5, 45, -22.5)[k]
        side = side if k < 3 else (side + 1) % 4
        dx, dz = ((0, -1), (-1, 0), (0, 1), (1, 0))[side]
        a = (cx + dx * r - (half if dz else thick / 2), y0, cz + dz * r - (half if dx else thick / 2))
        b = (cx + dx * r + (half if dz else thick / 2), height(i), cz + dz * r + (half if dx else thick / 2))
        p.box(a, b, paint, "up north south east west", rot=("y", deg, (cx, y0, cz)) if deg else None)


def censer(phase):
    """Дымарь: пузатый глиняный горшок в потёках медовой глазури, внутри угли и травы."""
    p = PL.Plant("hive_censer" + {"ready": "", "smoking": "_smoking", "ash": "_ash"}[phase], density=2)
    prof = [(1.4, 2.4, 3.7), (2.4, 3.6, 4.9), (3.6, 5.2, 5.8), (5.2, 7.8, 6.2), (7.8, 9.2, 5.7), (9.2, 10.4, 4.9), (10.4, 11.8, 4.1)]

    def pot(q, n):
        a = math.atan2(q[2] - 8, q[0] - 8)
        drip = 8.1 - 1.5 * math.sin(a * 3 + 0.8) - 1.1 * math.sin(a * 5 + 2.1)
        side = 0 if n[1] else 0.9 * (-0.7 * math.cos(a) - 0.7 * math.sin(a))         # один свет на весь круглый бок
        n = n if n[1] else (0, 0, -1)
        if q[1] > drip:
            return shade(GLAZE, 0.9 + side + 0.16 * (q[1] - 5) + (0.7 if q[1] < drip + 0.7 else 0), n, q, 3, 0.3)
        return shade(CLAY, 1.3 + side + 0.2 * q[1], n, q, 1, 0.5)
    for i in range(4):                       # ножки
        a = math.pi / 4 + math.pi / 2 * i
        p.tier(8 + 3.1 * math.cos(a), 8 + 3.1 * math.sin(a), 1.2, 0, 2.2, pot, faces="north south east west")
    for y0, y1, r in prof:
        disc(p, r, y0, y1, pot, faces="up down north south east west")
    disc(p, 5.0, 11.8, 13.2, lambda q, n: None if n[1] > 0 and math.hypot(q[0] - 8, q[2] - 8) < 3.7 else pot(q, n), faces="up down north south east west")
    pal = EMBERS[phase]

    def coals(q, n):
        d = math.hypot(q[0] - 8, q[2] - 8)
        return PL.tone(pal, 4.2 * PL.hash3((round(q[0]), round(q[2]), 1), 7) + 0.9 - 0.12 * d) if d < 4.2 else None
    p.box((3.8, 12.9, 3.8), (12.2, 13.02, 12.2), coals, "up", glow=phase != "ash")
    herb = [0x3E3A12, 0x5E5A1C, 0x86802C, 0xAEA648] if phase != "ash" else [0x2E2A26, 0x45403A, 0x5C5650, 0x77706A]
    for way, dx, dz, ln in (("n", 1.6, -2.6, 3.8), ("e", 2.4, 1.4, 3.4), ("w", -2.2, 1.9, 4.0)):     # пучки трав на краю
        p.leaf((8 + dx, 13.35, 8 + dz), way, 0, 2.6, ln, PL.blade(herb, tip=0.6))
    return p.write()


def cell(sealed):
    """Королевская сота: розетка из воска на три блока пола; под крышечкой светится мёд, пустая — чаша в осколках крышечки."""
    p = PL.Plant("royal_cell" + ("" if sealed else "_open"), density=1)
    lit = lambda q: -0.75 * (q[0] - 8 + q[2] - 8) / (1 + math.hypot(q[0] - 8, q[2] - 8))

    def six(q, n):
        """Ячейки пола вокруг розетки."""
        u, v = q[0] - 8, q[2] - 8
        if n[1] <= 0:
            return shade(WAX, 1.8 + lit(q), (0, 0, -1), q, 2)
        best = sorted((math.hypot(u - a, v - b), i) for i, (a, b) in enumerate(LATTICE))
        if (best[1][0] - best[0][0]) / 2 < 0.62:
            return shade(WAX, 3.8, n, q, 2, 0.4)
        return PL.tone(HONEY, 1.0 + 2.4 * PL.hash3((best[0][1], 1, 2), 3) + (0.8 if v > LATTICE[best[0][1]][1] else 0))

    def wax(base, hole=0.0):
        def f(q, n):
            d, a = math.hypot(q[0] - 8, q[2] - 8), math.atan2(q[2] - 8, q[0] - 8)
            if n[1] > 0 and d < hole:
                return None
            return shade(WAX, base + (lit(q) if not n[1] else 0.35 * lit(q)) + 0.35 * math.sin(a * 6 + d), n if n[1] else (0, 0, -1), q, 4, 0.4)
        return f
    def smooth(top, reach, hole=0.0):
        """Гладкий бугор: свет считается по месту, а не по граням, поэтому ярусы не читаются ступеньками; виток — след языка пчёл."""
        def f(q, n):
            u, v = q[0] - 8, q[2] - 8
            d, a = math.hypot(u, v), math.atan2(v, u)
            if n[1] > 0 and d < hole:
                return None
            k = min(1.0, d / reach)
            swirl = math.sin(a * 2 - d * 1.05)
            return PL.tone(WAX, top - 1.7 * k * k - 1.5 * k * (u * 0.62 + v * 0.38) / max(d, 0.5) * 0.8 + 0.3 * swirl
                           + (PL.hash3((round(q[0] * 1.4), round(q[2] * 1.4), 5), 4) - 0.5) * 0.35)
        return f
    p.box((0, 0, 0), (16, 15.6, 16), wax(2.6))
    disc(p, 19.4, 15.9, 16.4, six, n=11)
    lip = smooth(4.9, 15.0, 0 if sealed else 8.2)
    for r, y0, y1 in ((14.4, 16.4, 16.8), (13.6, 16.8, 17.3), (12.5, 17.3, 17.9), (11.2, 17.9, 18.5)):
        disc(p, r, y0, y1, lip, n=11, shade=False)
    if sealed:
        disc(p, 9.7, 18.5, 18.8, lambda q, n: PL.tone(HONEY, 3.9 + (PL.hash3((round(q[0]), round(q[2]), 0), 9) - 0.5) * 1.2), n=11, glow=True)
        cap, H, R = smooth(5.4, 9.4), 4.6, 9.0
        ys = [18.8 + H * math.sin(math.pi / 2 * i / 8) for i in range(9)]
        for y0, y1 in zip(ys, ys[1:]):
            t = ((y0 + y1) / 2 - 18.8) / H
            disc(p, R * math.sqrt(1 - t * t), y0, y1, cap, n=9, shade=False)
    else:
        def pool(q, n):
            d = math.hypot(q[0] - 8, q[2] - 8)
            return PL.tone(HONEY, 3.9 - 0.34 * d + (PL.hash3((round(q[0]), round(q[2]), 0), 9) - 0.5) * 0.7) if d < 9 else None
        p.box((-1, 17.6, -1), (17, 17.7, 17), pool, "up", glow=True)
        tops = (4.8, 3.6, 1.6, 2.4, 4.2, 5.4, 4.6, 2.2, 1.2, 3.0, 5.0, 5.8, 3.4, 1.4, 2.6, 4.0)       # лопнувшая крышечка: рваный край
        ring(p, 8.6, 1.0, 18.3, lambda i: 18.3 + tops[i], lambda q, n: shade(WAX, 2.6 + 0.35 * (q[1] - 18.3) + (1.2 if n[1] else 0), n, q, 6, 0.6))
    return p.write()


LATTICE = [(5.2 * (i + (j % 2) / 2), 4.5 * j) for j in range(-6, 7) for i in range(-6, 7)]
BLOCKS = ("hive_wax", "hive_wax_stairs", "hive_wax_slab", "honeycomb_tiles", "honeycomb_lamp", "hive_censer")


def blocks():
    st = G.ASSETS / "blockstates"
    for n in ("hive_wax", "honeycomb_tiles", "honeycomb_lamp"):
        G.write(BM / f"{n}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"arcanum:block/{n}"}})
        G.write(st / f"{n}.json", {"variants": {"": {"model": f"arcanum:block/{n}"}}})
    # воск без повторов: четыре поворота
    G.write(st / "hive_wax.json", {"variants": {"": [{"model": "arcanum:block/hive_wax", **({"y": y} if y else {})} for y in (0, 90, 180, 270)]}})
    tex = {k: "arcanum:block/hive_wax" for k in ("bottom", "top", "side")}
    for suffix, parent in (("", "stairs"), ("_inner", "inner_stairs"), ("_outer", "outer_stairs")):
        G.write(BM / f"hive_wax_stairs{suffix}.json", {"parent": f"minecraft:block/{parent}", "textures": tex})
    src = (st / "veilwood_stairs.json").read_text(encoding="utf-8")
    G.write(st / "hive_wax_stairs.json", json.loads(src.replace("veilwood_stairs", "hive_wax_stairs")))
    G.write(BM / "hive_wax_slab.json", {"parent": "minecraft:block/slab", "textures": tex})
    G.write(BM / "hive_wax_slab_top.json", {"parent": "minecraft:block/slab_top", "textures": tex})
    G.write(st / "hive_wax_slab.json", {"variants": {"type=bottom": {"model": "arcanum:block/hive_wax_slab"}, "type=top": {"model": "arcanum:block/hive_wax_slab_top"},
                                                     "type=double": {"model": "arcanum:block/hive_wax"}}})
    # пятно мёда: кусок лужи по соседям, две плёнки — край кажется толстым
    for m in range(19):
        G.write(BM / f"honey_film_{m}.json", {"render_type": "minecraft:translucent", "ambientocclusion": False,
                                              "textures": {"film": f"arcanum:block/honey_film_{m}", "particle": f"arcanum:block/honey_film_{m}"},
                                              "elements": [{"from": [0, 0, 0], "to": [16, y, 16], "shade": False, "faces": {"up": {"uv": [0, 0, 16, 16], "texture": "#film"}}} for y in (0.2, 0.8)]})
    side = lambda m, bit: "true" if m & bit else "false"
    G.write(st / "honey_film.json", {"variants": {f"east={side(m, 2)},north={side(m, 1)},south={side(m, 4)},west={side(m, 8)}": 
        {"model": f"arcanum:block/honey_film_{m}"} if m < 15 else [{"model": f"arcanum:block/honey_film_{k}", **({"y": y} if y else {})} for k in (15, 16, 17, 18) for y in (0, 90, 180, 270)]
        for m in range(16)}})
    for ph in ("ready", "smoking", "ash"):
        censer(ph)
    G.write(st / "hive_censer.json", {"variants": {"phase=ready": {"model": "arcanum:block/hive_censer"}, "phase=smoking": {"model": "arcanum:block/hive_censer_smoking"},
                                                   "phase=ash": {"model": "arcanum:block/hive_censer_ash"}}})
    cell(True)
    cell(False)
    G.write(st / "royal_cell.json", {"variants": {"sealed=true": {"model": "arcanum:block/royal_cell"}, "sealed=false": {"model": "arcanum:block/royal_cell_open"}}})
    for n in BLOCKS:
        G.write(IM / f"{n}.json", {"parent": f"arcanum:block/{n}"})
    small = lambda k, y=0: {"rotation": [30, 225, 0], "translation": [0, y, 0], "scale": [k, k, k]}
    G.write(IM / "royal_cell.json", {"parent": "arcanum:block/royal_cell", "display": {
        "gui": small(0.36), "ground": {"translation": [0, 2, 0], "scale": [0.18] * 3}, "fixed": {"scale": [0.3] * 3},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.24] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [0.25] * 3}, "firstperson_lefthand": {"rotation": [0, 225, 0], "scale": [0.25] * 3}}})
    G.write(IM / "royal_jelly.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/royal_jelly"}})
    for n in ("hive_queen_spawn_egg", "hive_guard_spawn_egg"):
        G.write(IM / f"{n}.json", {"parent": "minecraft:item/template_spawn_egg"})


def block_data():
    for n in BLOCKS:
        if n != "hive_wax_slab":
            G.self_drop(n)
    src = (G.DATA / G.NS / "loot_table" / "blocks" / "arcane_shingle_slab.json").read_text(encoding="utf-8")
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / "hive_wax_slab.json", json.loads(src.replace("arcane_shingle_slab", "hive_wax_slab")))
    G.tag("minecraft/tags/block/mineable/hoe", *(G.rl(n) for n in ("hive_wax", "hive_wax_stairs", "hive_wax_slab", "honeycomb_tiles", "honeycomb_lamp")))
    G.tag("minecraft/tags/block/mineable/pickaxe", "arcanum:hive_censer")
    for kind in ("block", "item"):
        G.tag(f"minecraft/tags/{kind}/stairs", "arcanum:hive_wax_stairs")
        G.tag(f"minecraft/tags/{kind}/slabs", "arcanum:hive_wax_slab")
    for t in ("wither_immune", "dragon_immune"):
        G.tag(f"minecraft/tags/block/{t}", "arcanum:royal_cell")
    G.tag("c/tags/block/relocation_not_supported", "arcanum:royal_cell")
    for t in ("enchantable/sharp_weapon", "enchantable/fire_aspect", "enchantable/durability"):
        G.tag(f"minecraft/tags/item/{t}", "arcanum:swarm_scepter")
    G.tag("minecraft/tags/entity_type/arthropod", "arcanum:hive_queen", "arcanum:hive_guard")
    G.tag("c/tags/entity_type/bosses", *(G.rl(n) for n in ("threshold_guardian", "mother_of_slime", "slime_daughter", "choir_singer", "world_weaver", "hive_queen")))


def recipes():
    rec = G.DATA / G.NS / "recipe"

    def shaped(name, pattern, key, count, category="building"):
        G.write(rec / f"{name}.json", {"type": "minecraft:crafting_shaped", "category": category, "key": key, "pattern": pattern, "result": {"count": count, "id": G.rl(name)}})
    W, H = {"item": "arcanum:hive_wax"}, {"item": "minecraft:honeycomb"}
    shaped("hive_wax", ["HP", "PH"], {"H": H, "P": {"item": "minecraft:paper"}}, 4)
    shaped("hive_wax_stairs", ["#  ", "## ", "###"], {"#": W}, 4)
    shaped("hive_wax_slab", ["###"], {"#": W}, 6)
    shaped("honeycomb_tiles", ["WH", "HW"], {"W": W, "H": H}, 4)
    shaped("honeycomb_lamp", [" W ", "WGW", " W "], {"W": W, "G": {"item": "minecraft:glowstone_dust"}}, 2)
    shaped("hive_censer", ["T T", "TFT", " T "], {"T": {"item": "minecraft:terracotta"}, "F": {"item": "minecraft:campfire"}}, 1, "misc")
    for result, count in (("hive_wax_stairs", 1), ("hive_wax_slab", 2)):
        G.write(rec / f"{result}_from_hive_wax_stonecutting.json", {"type": "minecraft:stonecutting", "ingredient": W, "result": {"count": count, "id": G.rl(result)}})


# ---------- улей в мире ----------

def hive():
    wg, tags = G.DATA / G.NS / "worldgen", G.DATA / G.NS / "tags" / "worldgen"
    G.write(wg / "structure" / "great_hive.json", {"type": "arcanum:great_hive", "biomes": "#arcanum:has_great_hive", "step": "surface_structures",
                                                   "terrain_adaptation": "beard_thin", "spawn_overrides": {
                                                       "monster": {"bounding_box": "full", "spawns": []}}})
    G.write(wg / "structure_set" / "great_hives.json", {"structures": [{"structure": "arcanum:great_hive", "weight": 1}],
                                                        "placement": {"type": "minecraft:random_spread", "spacing": 14, "separation": 6, "salt": 41250001,
                                                                      "exclusion_zone": {"other_set": "arcanum:mage_towers", "chunk_count": 3}}})
    G.write(tags / "biome" / "has_great_hive.json", {"values": ["arcanum:honey_forest"]})
    G.tag("arcanum/tags/worldgen/structure/vision_map", "arcanum:great_hive")
    G.write(G.DATA / G.NS / "loot_table" / "chests" / "great_hive.json", {"type": "minecraft:chest", "pools": [
        G.pool(1, 1, G.entry("honey_bell", 1, 2, 4)),
        G.pool(2, 3, G.entry("minecraft:honeycomb", 10, 4, 10), G.entry("minecraft:honey_bottle", 8, 1, 3), G.entry("amber", 8, 2, 5)),
        G.pool(2, 4, G.entry("hive_wax", 8, 4, 12), G.entry("honeycomb_lamp", 4, 1, 3), G.entry("insight_dust", 6, 1, 2), G.entry("terra_shard", 4, 1, 2),
               G.entry("ordo_shard", 4, 1, 2), G.entry("minecraft:gold_ingot", 5, 1, 4), G.entry("minecraft:glowstone_dust", 5, 2, 6),
               G.entry("minecraft:golden_apple", 2), G.entry("starsilver_ingot", 2, 1, 2), G.entry("journal_scraps", 1))]})


# ---------- журнал, переводы, книга ----------

RESEARCH = {
    "basics/great_hive": {
        "tab": "arcanum:basics", "position": [-2, 8], "icon": {"item": "arcanum:honeycomb_lamp"}, "parents": ["arcanum:basics/far_beasts"],
        "stages": [{"requirements": [{"type": "scan", "target": "arcanum:royal_cell"}],
                    "pages": ["arcanum:basics/great_hive/1", "arcanum:basics/great_hive/2", {"entity": "arcanum:hive_guard"}, {"recipe": "arcanum:hive_wax"},
                              {"recipe": "arcanum:honeycomb_tiles"}, {"recipe": "arcanum:honeycomb_lamp"}, {"recipe": "arcanum:hive_censer"}]}]},
    "basics/hive_queen": {
        "tab": "arcanum:basics", "position": [-4, 8], "icon": {"item": "arcanum:swarm_scepter"}, "parents": ["arcanum:basics/great_hive"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:royal_jelly", "amount": 1}],
                    "pages": ["arcanum:basics/hive_queen/1", {"entity": "arcanum:hive_queen"}, "arcanum:basics/hive_queen/2"]}]},
}

RU = {
    "entity.arcanum.hive_queen": "Королева Улья",
    "entity.arcanum.hive_guard": "Страж улья",
    "entity.arcanum.hive_sting": "Жало Королевы",
    "item.arcanum.hive_queen_spawn_egg": "Яйцо призыва Королевы Улья",
    "item.arcanum.hive_guard_spawn_egg": "Яйцо призыва стража улья",
    "block.arcanum.hive_wax": "Ульевой воск",
    "block.arcanum.hive_wax_stairs": "Ступени из ульевого воска",
    "block.arcanum.hive_wax_slab": "Плита из ульевого воска",
    "block.arcanum.honeycomb_tiles": "Сотовая плитка",
    "block.arcanum.honeycomb_lamp": "Сотовый светоч",
    "block.arcanum.honey_film": "Пятно мёда",
    "block.arcanum.hive_censer": "Дымарь",
    "block.arcanum.royal_cell": "Королевская сота",
    "item.arcanum.royal_jelly": "Царское молочко",
    "item.arcanum.swarm_scepter": "Скипетр Роя",
    "tooltip.arcanum.swarm_scepter": "Трофей Королевы Улья. Удар вязнет в меду и замедляет. ПКМ — рой: три пчелы летят к врагу, на которого вы смотрите, жалят и исчезают.",
    "message.arcanum.scepter_idle": "Рой не видит врага",
    "message.arcanum.queen_defeated": "Королева Улья повержена: +%s Теории",
    "message.arcanum.queen_shell": "Восковой покров! Его плавит дым — раздуйте дымарь и заманите Королеву в дым",
    "message.arcanum.censer_ash": "Угли остыли. Скоро разгорятся снова",
    "message.arcanum.cell.peaceful": "Соту наполняет мирный сон",
    "message.arcanum.cell.sealed": "Молочко застыло. В соте снова кто-то спит",
    "message.arcanum.cell.asleep": "Под воском кто-то дышит. Её разбудит запах медового колокольчика",
    "message.arcanum.cell.empty": "Сота пуста. Царское молочко запечатает её снова",
    "message.arcanum.cell.wakes": "Воск трескается. Королева просыпается!",
    "research.arcanum.basics.great_hive": "Великий улей",
    "research.arcanum.basics.great_hive.desc": "Гул слышен раньше, чем виден купол.",
    "journal.arcanum.basics.great_hive.1": "Среди медового леса стоят восковые купола выше деревьев. Их обняли корни, а внутри светятся соты. По бокам зала две кладовые, и мёд в них никто не сторожит: хозяйка спит. Она лежит в **Королевской соте** посреди пола. Поднесите к ней **медовый колокольчик**, и воск треснет.",
    "journal.arcanum.basics.great_hive.2": "Вдоль стен стоят глиняные **дымари**. Коснитесь дымаря, и он десять секунд будет дымить, а потом полминуты остывать. В дыму стражи улья засыпают, и воск становится мягким. Пасечники знали это всегда.",
    "research.arcanum.basics.hive_queen": "Королева Улья",
    "research.arcanum.basics.hive_queen.desc": "Корона из воска тяжелее золотой.",
    "journal.arcanum.basics.hive_queen.1": "Королева повержена, и рой разлетелся. В соте осталось **царское молочко**: от него быстро заживают раны и крепнет тело. Из её короны вышел **Скипетр Роя**: пчёлы по привычке слушаются того, кто его держит.",
    "journal.arcanum.basics.hive_queen.2": "Улей не умирает вместе с хозяйкой. Влейте порцию царского молочка в пустую соту, и под новым воском уснёт новая Королева. Её можно разбудить снова, и снова получить молочко.",
}

EN = {
    "entity.arcanum.hive_queen": "Queen of the Hive",
    "entity.arcanum.hive_guard": "Hive Guard",
    "entity.arcanum.hive_sting": "Queen's Sting",
    "item.arcanum.hive_queen_spawn_egg": "Queen of the Hive Spawn Egg",
    "item.arcanum.hive_guard_spawn_egg": "Hive Guard Spawn Egg",
    "block.arcanum.hive_wax": "Hive Wax",
    "block.arcanum.hive_wax_stairs": "Hive Wax Stairs",
    "block.arcanum.hive_wax_slab": "Hive Wax Slab",
    "block.arcanum.honeycomb_tiles": "Honeycomb Tiles",
    "block.arcanum.honeycomb_lamp": "Honeycomb Lamp",
    "block.arcanum.honey_film": "Honey Patch",
    "block.arcanum.hive_censer": "Bee Smoker",
    "block.arcanum.royal_cell": "Royal Cell",
    "item.arcanum.royal_jelly": "Royal Jelly",
    "item.arcanum.swarm_scepter": "Scepter of the Swarm",
    "tooltip.arcanum.swarm_scepter": "Trophy of the Queen of the Hive. Hits stick with honey and slow. Use — swarm: three bees fly at the foe you look at, sting and vanish.",
    "message.arcanum.scepter_idle": "The swarm sees no foe",
    "message.arcanum.queen_defeated": "The Queen of the Hive is defeated: +%s Theory",
    "message.arcanum.queen_shell": "A wax shell! Smoke melts it: light a smoker and lure the Queen into the smoke",
    "message.arcanum.censer_ash": "The embers have cooled. They will glow again soon",
    "message.arcanum.cell.peaceful": "A peaceful sleep fills the cell",
    "message.arcanum.cell.sealed": "The jelly has set. Someone sleeps in the cell again",
    "message.arcanum.cell.asleep": "Someone breathes under the wax. The scent of a honey bell would wake her",
    "message.arcanum.cell.empty": "The cell is empty. Royal jelly will seal it again",
    "message.arcanum.cell.wakes": "The wax cracks. The Queen awakens!",
    "research.arcanum.basics.great_hive": "The Great Hive",
    "research.arcanum.basics.great_hive.desc": "You hear the hum before you see the dome.",
    "journal.arcanum.basics.great_hive.1": "Wax domes taller than trees stand in the honey forest. Roots embrace them and combs glow inside. Two storerooms flank the hall, and nobody guards the honey there: the mistress is asleep. She lies in the **Royal Cell** in the middle of the floor. Offer it a **honey bell** and the wax will crack.",
    "journal.arcanum.basics.great_hive.2": "Clay **smokers** stand along the walls. Touch one and it smokes for ten seconds, then cools for half a minute. In the smoke hive guards fall asleep and wax grows soft. Beekeepers have always known this.",
    "research.arcanum.basics.hive_queen": "Queen of the Hive",
    "research.arcanum.basics.hive_queen.desc": "A crown of wax weighs more than gold.",
    "journal.arcanum.basics.hive_queen.1": "The Queen is defeated and the swarm has scattered. **Royal jelly** is left in the cell: it heals wounds quickly and hardens the body. Her crown became the **Scepter of the Swarm**: bees still obey whoever holds it.",
    "journal.arcanum.basics.hive_queen.2": "A hive does not die with its mistress. Pour a portion of royal jelly into the empty cell and a new Queen will fall asleep under fresh wax. You can wake her again, and win more jelly again.",
}

GUIDE = {
    "ru_ru": {"id": "great_hive", "icon": "arcanum:honeycomb_lamp", "title": "Великий улей", "content": [
        "Восковой купол в **медовом лесу**. Внутри спит **Королева Улья** — первый босс, которого можно победить ещё до Стража Порога.",
        {"items": ["arcanum:royal_cell", "arcanum:hive_censer", "arcanum:honey_bell", "arcanum:royal_jelly", "arcanum:swarm_scepter"]},
        "**Начать бой.** Щёлкните **медовым колокольчиком** по Королевской соте посреди зала. Колокольчики растут рядом в лесу и лежат в кладовых улья. Полезно взять молоко: жала травят.",
        {"h": "Удары"},
        "**Жала** летят веером, **комья мёда** оставляют на полу липкие пятна. Перед **пике** на полу темнеет большая ячейка: выйдите из неё и перепрыгните волну. **Вихрь** крыльев прижимает к стенам, спрячьтесь от него за янтарным столбом.",
        "**Танец сот.** Ячейки пола темнеют и наливаются мёдом, а полные вспыхивают. Соседняя ячейка всегда безопасна: шагните туда, где пол остался обычным. Ниже четверти здоровья следом наливаются и те ячейки, что были безопасны: перешагните ещё раз.",
        "**Буря роя** (ниже четверти). Кольцо пчёл сжимается к середине. Держитесь внутри, а когда Королева взлетит, отбегите от середины.",
        {"h": "Дымари"},
        "Ниже 60 % здоровья Королева кутается в **восковой покров**: урон по ней вчетверо меньше. Коснитесь дымаря у стены и заманите её в дым. Покров растает, она упадёт, и четыре секунды удары будут в полтора раза сильнее. Стражи улья в дыму засыпают.",
        {"h": "Награда"},
        "**Скипетр Роя** и две-три порции **царского молочка**: Регенерация и Поглощение. Порция молочка, влитая в пустую соту, запечатает её, и Королеву можно будет разбудить ещё раз.",
        {"tip": "Карта Видений показывает и ульи. Больше игроков — крепче Королева."}]},
    "en_us": {"id": "great_hive", "icon": "arcanum:honeycomb_lamp", "title": "The Great Hive", "content": [
        "A wax dome in the **honey forest**. The **Queen of the Hive** sleeps inside: the first boss you can beat, even before the Threshold Guardian.",
        {"items": ["arcanum:royal_cell", "arcanum:hive_censer", "arcanum:honey_bell", "arcanum:royal_jelly", "arcanum:swarm_scepter"]},
        "**Starting the fight.** Use a **honey bell** on the Royal Cell in the middle of the hall. Honey bells grow in the forest nearby and lie in the storerooms of the hive. Bring some milk: her stings are poisonous.",
        {"h": "Attacks"},
        "**Stings** fly in a fan, **honey globs** leave sticky patches on the floor. A large cell darkens on the floor before a **dive**: step out of it and jump over the wave. The **gale** of her wings pins you to the walls, so hide behind an amber pillar.",
        "**Comb dance.** Floor cells darken, fill with honey and burst when full. A neighbouring cell is always safe: step where the floor still looks normal. Below a quarter of her health the safe cells fill up next, so step again.",
        "**Swarm storm** (below a quarter). A ring of bees closes in on the middle. Stay inside it, and when the Queen takes off, run away from the middle.",
        {"h": "Smokers"},
        "Below 60% health the Queen wraps herself in a **wax shell** and takes four times less damage. Touch a smoker by the wall and lure her into the smoke. The shell melts, she falls, and for four seconds your hits are half again as strong. Hive guards fall asleep in the smoke.",
        {"h": "Reward"},
        "The **Scepter of the Swarm** and two or three portions of **royal jelly**: Regeneration and Absorption. A portion poured into the empty cell seals it, and the Queen can be woken again.",
        {"tip": "The Map of Visions shows hives too. More players make the Queen tougher."}]},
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
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "gates") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    blocks()
    block_data()
    recipes()
    hive()
    texts()
    print("hive 4.125: ok")
