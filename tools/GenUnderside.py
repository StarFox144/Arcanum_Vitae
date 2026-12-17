"""Изнанка (п. 4.99): данные и ресурсы новых блоков, пять биомов, их фичи, правила поверхности и источник биомов.

Пишет JSON в src/main/resources (состояния, модели, добыча, рецепты, теги, worldgen) и вставляет строки в языковые
файлы. Текстуры рисует GenArt.py (underside_flora). Запуск из корня мода: python tools/GenUnderside.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent / "src" / "main" / "resources"
ASSETS = ROOT / "assets" / "arcanum"
DATA = ROOT / "data"
NS = "arcanum"


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def rl(name):
    return name if ":" in name else f"{NS}:{name}"


# ---------- блоки: состояния, модели, предметы ----------

def blockstate(name, variants):
    write(ASSETS / "blockstates" / f"{name}.json", {"variants": variants})


def model(name, obj, kind="block"):
    write(ASSETS / "models" / kind / f"{name}.json", obj)


def item_block(name, parent=None):
    model(name, {"parent": parent or f"{NS}:block/{name}"}, "item")


def item_flat(name, tex):
    model(name, {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:block/{tex}"}}, "item")


def cube_all(name, tex=None, render=None):
    m = {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{tex or name}"}}
    if render:
        m["render_type"] = render
    old = ASSETS / "models" / "block" / f"{name}.json"
    if not (old.exists() and '"glow"' in old.read_text(encoding="utf-8")):  # светящуюся модель пишет GenArt.glow_blocks
        model(name, m)
    blockstate(name, {"": {"model": f"{NS}:block/{name}"}})
    item_block(name)


def log(name):
    t = {"end": f"{NS}:block/{name}_top", "side": f"{NS}:block/{name}"}
    model(name, {"parent": "minecraft:block/cube_column", "textures": t})
    model(f"{name}_horizontal", {"parent": "minecraft:block/cube_column_horizontal", "textures": t})
    blockstate(name, {"axis=x": {"model": f"{NS}:block/{name}_horizontal", "x": 90, "y": 90},
                      "axis=y": {"model": f"{NS}:block/{name}"},
                      "axis=z": {"model": f"{NS}:block/{name}_horizontal", "x": 90}})
    item_block(name)


def cross(name, tex=None, item=True):
    model(name, {"parent": "minecraft:block/cross", "render_type": "minecraft:cutout",
                 "textures": {"cross": f"{NS}:block/{tex or name}"}})
    if item:
        item_flat(name, tex or name)


def glow_cross(name, tex=None):
    """Крест с собственным светом: поверх растения — второй крест из светящихся пикселей (GenArt пишет {tex}_glow)
    в полную яркость, чуть отодвинутый от основы, чтобы не мерцал."""
    tex = tex or name
    glow = {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}
    rot = {"origin": [8, 8, 8], "axis": "y", "angle": 45, "rescale": True}
    o = 0.04
    elements = []
    for key, lift in (("#cross", 0.0), ("#glow", o)):
        e1 = {"from": [0.8, 0, 8 - lift], "to": [15.2, 16, 8 + lift], "rotation": rot, "shade": False,
              "faces": {"north": {"uv": [0, 0, 16, 16], "texture": key}, "south": {"uv": [0, 0, 16, 16], "texture": key}}}
        e2 = {"from": [8 - lift, 0, 0.8], "to": [8 + lift, 16, 15.2], "rotation": rot, "shade": False,
              "faces": {"west": {"uv": [0, 0, 16, 16], "texture": key}, "east": {"uv": [0, 0, 16, 16], "texture": key}}}
        if key == "#glow":
            e1["neoforge_data"] = glow
            e2["neoforge_data"] = glow
        elements += [e1, e2]
    model(name, {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "ambient_occlusion": False,
                 "textures": {"particle": f"{NS}:block/{tex}", "cross": f"{NS}:block/{tex}", "glow": f"{NS}:block/{tex}_glow"},
                 "elements": elements})


def plant(name, glow=False):
    if glow:
        glow_cross(name)
    else:
        cross(name, item=False)
    blockstate(name, {"": {"model": f"{NS}:block/{name}"}})
    item_flat(name, name)


def potted(name, plant_name):
    model(name, {"parent": "minecraft:block/flower_pot_cross", "render_type": "minecraft:cutout",
                 "textures": {"plant": f"{NS}:block/{plant_name}"}})
    blockstate(name, {"": {"model": f"{NS}:block/{name}"}})


def stairs(name, tex):
    t = {"bottom": f"{NS}:block/{tex}", "top": f"{NS}:block/{tex}", "side": f"{NS}:block/{tex}"}
    for suffix, parent in (("", "stairs"), ("_inner", "inner_stairs"), ("_outer", "outer_stairs")):
        model(name + suffix, {"parent": f"minecraft:block/{parent}", "textures": t})
    variants = {}
    base_y = {"east": 0, "south": 90, "west": 180, "north": 270}
    for facing, y in base_y.items():
        for half in ("bottom", "top"):
            for shape in ("straight", "inner_left", "inner_right", "outer_left", "outer_right"):
                m = name + ("" if shape == "straight" else "_inner" if shape.startswith("inner") else "_outer")
                yy = y
                if shape.endswith("left") and half == "bottom":
                    yy -= 90
                if shape.endswith("right") and half == "top":
                    yy += 90
                v = {"model": f"{NS}:block/{m}"}
                if half == "top":
                    v["x"] = 180
                yy %= 360
                if yy:
                    v["y"] = yy
                if half == "top" or yy:
                    v["uvlock"] = True
                variants[f"facing={facing},half={half},shape={shape}"] = v
    blockstate(name, variants)
    item_block(name)


def slab(name, tex, full):
    t = {"bottom": f"{NS}:block/{tex}", "top": f"{NS}:block/{tex}", "side": f"{NS}:block/{tex}"}
    model(name, {"parent": "minecraft:block/slab", "textures": t})
    model(name + "_top", {"parent": "minecraft:block/slab_top", "textures": t})
    blockstate(name, {"type=bottom": {"model": f"{NS}:block/{name}"}, "type=top": {"model": f"{NS}:block/{name}_top"},
                      "type=double": {"model": f"{NS}:block/{full}"}})
    item_block(name)


def wall(name, tex):
    t = {"wall": f"{NS}:block/{tex}"}
    model(name + "_post", {"parent": "minecraft:block/template_wall_post", "textures": t})
    model(name + "_side", {"parent": "minecraft:block/template_wall_side", "textures": t})
    model(name + "_side_tall", {"parent": "minecraft:block/template_wall_side_tall", "textures": t})
    model(name + "_inventory", {"parent": "minecraft:block/wall_inventory", "textures": t})
    parts = [{"when": {"up": "true"}, "apply": {"model": f"{NS}:block/{name}_post"}}]
    for d, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        for h, m in (("low", "_side"), ("tall", "_side_tall")):
            a = {"model": f"{NS}:block/{name}{m}", "uvlock": True}
            if y:
                a["y"] = y
            parts.append({"when": {d: h}, "apply": a})
    write(ASSETS / "blockstates" / f"{name}.json", {"multipart": parts})
    item_block(name, f"{NS}:block/{name}_inventory")


def roots():
    glow_cross("veil_roots")  # бусинки света на корне
    glow_cross("veil_roots_tip")
    blockstate("veil_roots", {"tip=false": {"model": f"{NS}:block/veil_roots"}, "tip=true": {"model": f"{NS}:block/veil_roots_tip"}})
    item_flat("veil_roots", "veil_roots_tip")


def blocks():
    log("veilwood_log")
    cube_all("veilwood_planks")
    stairs("veilwood_stairs", "veilwood_planks")
    slab("veilwood_slab", "veilwood_planks", "veilwood_planks")
    cube_all("veil_leaves", render="minecraft:cutout_mipped")  # модель перепишет GenArt.glow_blocks (светлые прожилки)
    cross("veilwood_sapling")
    blockstate("veilwood_sapling", {"": {"model": f"{NS}:block/veilwood_sapling"}})
    potted("potted_veilwood_sapling", "veilwood_sapling")
    roots()
    plant("glimmer_grass", glow=True)
    plant("glowcap", glow=True)
    potted("potted_glowcap", "glowcap")
    plant("ash_thistle", glow=True)
    plant("jelly_bulb", glow=True)
    cube_all("polished_underside_stone")
    cube_all("underside_stone_bricks")
    stairs("underside_stone_brick_stairs", "underside_stone_bricks")
    slab("underside_stone_brick_slab", "underside_stone_bricks", "underside_stone_bricks")
    wall("underside_stone_brick_wall", "underside_stone_bricks")
    cube_all("chiseled_underside_stone")  # модель перепишет GenArt.glow_blocks (светящаяся резьба)


# ---------- добыча ----------

SHEARS_OR_SILK = {"condition": "minecraft:any_of", "terms": [
    {"condition": "minecraft:match_tool", "predicate": {"items": "minecraft:shears"}},
    {"condition": "minecraft:match_tool", "predicate": {"predicates": {"minecraft:enchantments": [
        {"enchantments": "minecraft:silk_touch", "levels": {"min": 1}}]}}}]}


def loot(name, pools):
    write(DATA / NS / "loot_table" / "blocks" / f"{name}.json", {"type": "minecraft:block", "pools": pools})


def drop_self(name):
    loot(name, [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": rl(name)}],
                 "conditions": [{"condition": "minecraft:survives_explosion"}]}])


def drop_slab(name):
    loot(name, [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": rl(name), "functions": [
        {"function": "minecraft:set_count", "count": 2, "add": False, "conditions": [
            {"condition": "minecraft:block_state_property", "block": rl(name), "properties": {"type": "double"}}]},
        {"function": "minecraft:explosion_decay"}]}]}])


def loots():
    for n in ("veilwood_log", "veilwood_planks", "veilwood_stairs", "veilwood_sapling", "veil_roots", "glowcap", "ash_thistle",
              "jelly_bulb", "polished_underside_stone", "underside_stone_bricks", "underside_stone_brick_stairs",
              "underside_stone_brick_wall", "chiseled_underside_stone"):
        drop_self(n)
    drop_slab("veilwood_slab")
    drop_slab("underside_stone_brick_slab")
    loot("glimmer_grass", [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": rl("glimmer_grass")}],
                            "conditions": [{"condition": "minecraft:match_tool", "predicate": {"items": "minecraft:shears"}}]}])
    for pot, p in (("potted_veilwood_sapling", "veilwood_sapling"), ("potted_glowcap", "glowcap")):
        loot(pot, [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "minecraft:flower_pot"}],
                    "conditions": [{"condition": "minecraft:survives_explosion"}]},
                   {"rolls": 1, "entries": [{"type": "minecraft:item", "name": rl(p)}],
                    "conditions": [{"condition": "minecraft:survives_explosion"}]}])
    loot("veil_leaves", [
        {"rolls": 1, "entries": [{"type": "minecraft:alternatives", "children": [
            {"type": "minecraft:item", "name": rl("veil_leaves"), "conditions": [SHEARS_OR_SILK]},
            {"type": "minecraft:item", "name": rl("veilwood_sapling"), "conditions": [
                {"condition": "minecraft:survives_explosion"},
                {"condition": "minecraft:table_bonus", "enchantment": "minecraft:fortune", "chances": [0.05, 0.0625, 0.083333336, 0.1]}]}]}]},
        {"rolls": 1, "conditions": [{"condition": "minecraft:inverted", "term": SHEARS_OR_SILK}],
         "entries": [{"type": "minecraft:item", "name": rl("veil_roots"), "conditions": [
             {"condition": "minecraft:table_bonus", "enchantment": "minecraft:fortune", "chances": [0.04, 0.05, 0.07, 0.1]}]}]}])


# ---------- рецепты ----------

def recipe(name, obj):
    write(DATA / NS / "recipe" / f"{name}.json", obj)


def shaped(name, pattern, key, result, count, group=None):
    r = {"type": "minecraft:crafting_shaped", "category": "building"}
    if group:
        r["group"] = group
    r.update({"key": {k: {"item": rl(v)} for k, v in key.items()}, "pattern": pattern, "result": {"count": count, "id": rl(result)}})
    recipe(name, r)


def cutting(src, result, count=1):
    recipe(f"{result}_from_{src}_stonecutting", {"type": "minecraft:stonecutting", "ingredient": {"item": rl(src)},
                                                 "result": {"count": count, "id": rl(result)}})


def recipes():
    recipe("veilwood_planks", {"type": "minecraft:crafting_shapeless", "category": "building", "group": "planks",
                               "ingredients": [{"item": rl("veilwood_log")}], "result": {"count": 4, "id": rl("veilwood_planks")}})
    shaped("veilwood_stairs", ["#  ", "## ", "###"], {"#": "veilwood_planks"}, "veilwood_stairs", 4, "wooden_stairs")
    shaped("veilwood_slab", ["###"], {"#": "veilwood_planks"}, "veilwood_slab", 6, "wooden_slab")
    shaped("polished_underside_stone", ["##", "##"], {"#": "underside_stone"}, "polished_underside_stone", 4)
    shaped("underside_stone_bricks", ["##", "##"], {"#": "polished_underside_stone"}, "underside_stone_bricks", 4)
    shaped("underside_stone_brick_stairs", ["#  ", "## ", "###"], {"#": "underside_stone_bricks"}, "underside_stone_brick_stairs", 4)
    shaped("underside_stone_brick_slab", ["###"], {"#": "underside_stone_bricks"}, "underside_stone_brick_slab", 6)
    shaped("underside_stone_brick_wall", ["###", "###"], {"#": "underside_stone_bricks"}, "underside_stone_brick_wall", 6)
    shaped("chiseled_underside_stone", ["#", "#"], {"#": "underside_stone_brick_slab"}, "chiseled_underside_stone", 1)
    for src in ("underside_stone", "polished_underside_stone"):
        cutting(src, "underside_stone_bricks")
        cutting(src, "underside_stone_brick_stairs")
        cutting(src, "underside_stone_brick_slab", 2)
        cutting(src, "underside_stone_brick_wall")
        cutting(src, "chiseled_underside_stone")
    cutting("underside_stone", "polished_underside_stone")
    cutting("underside_stone_bricks", "underside_stone_brick_stairs")
    cutting("underside_stone_bricks", "underside_stone_brick_slab", 2)
    cutting("underside_stone_bricks", "underside_stone_brick_wall")
    cutting("underside_stone_bricks", "chiseled_underside_stone")


# ---------- теги ----------

def tag(path, values):
    """Добавляет значения в тег, сохраняя прежний вид файла (одна строка или с отступами)."""
    f = DATA / path
    old, oneline = [], True
    if f.exists():
        text = f.read_text(encoding="utf-8")
        old = json.loads(text)["values"]
        oneline = "\n  " not in text
    vals = old + [v for v in values if v not in old]
    f.parent.mkdir(parents=True, exist_ok=True)
    if oneline:
        f.write_text("{ \"values\": [" + ", ".join(json.dumps(v) for v in vals) + "] }\n", encoding="utf-8", newline="\n")
    else:
        write(f, {"values": vals})


def tags():
    a = lambda *n: [rl(x) for x in n]
    for kind in ("block", "item"):
        tag(f"minecraft/tags/{kind}/logs_that_burn.json", a("veilwood_log"))
        tag(f"minecraft/tags/{kind}/planks.json", a("veilwood_planks"))
        tag(f"minecraft/tags/{kind}/wooden_stairs.json", a("veilwood_stairs"))
        tag(f"minecraft/tags/{kind}/wooden_slabs.json", a("veilwood_slab"))
        tag(f"minecraft/tags/{kind}/leaves.json", a("veil_leaves"))
        tag(f"minecraft/tags/{kind}/saplings.json", a("veilwood_sapling"))
        tag(f"minecraft/tags/{kind}/stairs.json", a("underside_stone_brick_stairs"))
        tag(f"minecraft/tags/{kind}/slabs.json", a("underside_stone_brick_slab"))
        tag(f"minecraft/tags/{kind}/walls.json", a("underside_stone_brick_wall"))
    tag("minecraft/tags/block/flower_pots.json", a("potted_veilwood_sapling", "potted_glowcap"))
    tag("minecraft/tags/block/mineable/axe.json", a("veilwood_log", "veilwood_planks", "veilwood_stairs", "veilwood_slab"))
    tag("minecraft/tags/block/mineable/pickaxe.json", a("polished_underside_stone", "underside_stone_bricks", "underside_stone_brick_stairs",
                                                       "underside_stone_brick_slab", "underside_stone_brick_wall", "chiseled_underside_stone"))
    tag("minecraft/tags/block/mineable/hoe.json", a("veil_leaves", "underside_moss"))
    tag("minecraft/tags/block/replaceable_by_trees.json", a("glimmer_grass", "glowcap", "ash_thistle", "jelly_bulb", "veil_roots"))
    tag("arcanum/tags/block/underside_soil.json", ["arcanum:underside_moss", "minecraft:moss_block", "#minecraft:dirt"])
    tag("arcanum/tags/block/ash_soil.json", ["minecraft:soul_soil", "minecraft:soul_sand", "minecraft:basalt", "minecraft:smooth_basalt",
                                             "minecraft:tuff", "minecraft:blackstone"])
    tag("arcanum/tags/block/mire_soil.json", ["minecraft:mud", "minecraft:moss_block", "minecraft:clay", "minecraft:muddy_mangrove_roots",
                                              "arcanum:underside_moss"])
    tag("arcanum/tags/block/underside_ground.json", ["arcanum:underside_stone", "arcanum:underside_moss", "minecraft:calcite",
                                                     "minecraft:amethyst_block", "minecraft:moss_block", "minecraft:mud", "minecraft:packed_mud",
                                                     "minecraft:clay", "minecraft:muddy_mangrove_roots", "#arcanum:ash_soil"])


# ---------- генерация: состояния и провайдеры ----------

def st(name, **props):
    s = {"Name": rl(name) if ":" in name or name.startswith(("veil", "glimmer", "glowcap", "ash_thistle", "jelly", "underside")) else f"minecraft:{name}"}
    if props:
        s["Properties"] = {k: (str(v).lower() if isinstance(v, bool) else str(v)) for k, v in props.items()}
    return s


def simple(name, **props):
    return {"type": "minecraft:simple_state_provider", "state": st(name, **props)}


def weighted(*entries):
    """entries: (имя, вес) или (имя, вес, {свойства})."""
    return {"type": "minecraft:weighted_state_provider",
            "entries": [{"data": st(e[0], **(e[2] if len(e) > 2 else {})), "weight": e[1]} for e in entries]}


def configured(name, ftype, config):
    write(DATA / NS / "worldgen" / "configured_feature" / f"{name}.json", {"type": ftype, "config": config})


def placed(name, feature, placement):
    # весь декор Изнанки обходит постройки (п. 4.100): иначе соседний чанк дописывает его в готовое здание
    write(DATA / NS / "worldgen" / "placed_feature" / f"{name}.json",
          {"feature": rl(feature), "placement": placement + [OUTSIDE_BUILDS]})


BIOME = {"type": "minecraft:biome"}
CLEAR = {"type": "arcanum:underside_clear"}
OUTSIDE_BUILDS = {"type": "arcanum:outside_builds"}
SQUARE = {"type": "minecraft:in_square"}
AIR = {"type": "minecraft:matching_blocks", "blocks": "minecraft:air"}


def layers(n):
    return {"type": "minecraft:count_on_every_layer", "count": n}


def rarity(n):
    return {"type": "minecraft:rarity_filter", "chance": n}


def under_ceiling(count, steps=20):
    """Точки под низом островов: случайная высота → вверх по воздуху до земли Изнанки → блок под ней."""
    return [{"type": "minecraft:count", "count": count}, SQUARE,
            {"type": "minecraft:height_range", "height": {"type": "minecraft:uniform", "min_inclusive": {"absolute": 8},
                                                          "max_inclusive": {"absolute": 236}}},
            {"type": "minecraft:environment_scan", "direction_of_search": "up", "max_steps": steps,
             "allowed_search_condition": AIR,
             "target_condition": {"type": "minecraft:matching_block_tag", "tag": "arcanum:underside_ground"}},
            {"type": "minecraft:random_offset", "xz_spread": 0, "y_spread": -1}, BIOME]


def patch(name, block_provider, tries, spread, yspread=2):
    configured(name, "minecraft:random_patch", {
        "tries": tries, "xz_spread": spread, "y_spread": yspread,
        "feature": {"feature": {"type": "minecraft:simple_block", "config": {"to_place": block_provider}},
                    "placement": [{"type": "minecraft:block_predicate_filter", "predicate": AIR}]}})


def tree(name, base, rand_a, branches, length, radius, hanging, roots_chance):
    configured(name, "minecraft:tree", {
        "decorators": [{"type": "minecraft:attached_to_leaves", "probability": roots_chance, "exclusion_radius_xz": 1,
                        "exclusion_radius_y": 0, "required_empty_blocks": 2, "directions": ["down"],
                        "block_provider": simple("veil_roots", tip=True)}],
        "dirt_provider": simple("underside_moss"),
        "foliage_placer": {"type": "minecraft:cherry_foliage_placer", "corner_hole_chance": 0.3, "hanging_leaves_chance": hanging,
                           "hanging_leaves_extension_chance": 0.45, "height": 5, "offset": 0, "radius": radius,
                           "wide_bottom_layer_hole_chance": 0.3},
        "foliage_provider": simple("veil_leaves", distance=7, persistent=False, waterlogged=False),
        "force_dirt": False, "ignore_vines": True,
        "minimum_size": {"type": "minecraft:two_layers_feature_size", "limit": 1, "lower_size": 0, "upper_size": 2},
        "trunk_placer": {"type": "minecraft:cherry_trunk_placer", "base_height": base, "height_rand_a": rand_a, "height_rand_b": 0,
                         "branch_count": {"type": "minecraft:weighted_list", "distribution": [{"data": b, "weight": 1} for b in branches]},
                         "branch_end_offset_from_top": {"type": "minecraft:uniform", "min_inclusive": -1, "max_inclusive": 0},
                         "branch_horizontal_length": {"type": "minecraft:uniform", "min_inclusive": length[0], "max_inclusive": length[1]},
                         "branch_start_offset_from_top": {"min_inclusive": -4, "max_inclusive": -3}},
        "trunk_provider": simple("veilwood_log", axis="y")})


def islet(name, top, soil, body, decor, decor_chance, hang, hang_chance, chance):
    configured(f"islet_{name}", "arcanum:floating_islet", {"top": top, "soil": soil, "body": body, "decor": decor,
                                                           "decor_chance": decor_chance, "hang": hang, "hang_chance": hang_chance})
    placed(f"islet_{name}", f"islet_{name}", [
        rarity(chance), SQUARE,
        {"type": "minecraft:height_range", "height": {"type": "minecraft:uniform", "min_inclusive": {"absolute": 92},
                                                      "max_inclusive": {"absolute": 176}}}, CLEAR, BIOME])


def spire(name, hanging, base, shell, band, crown, buds, size=1.0):
    configured(name, "arcanum:underside_spire", {"hanging": hanging, "base": base, "shell": shell, "band": band,
                                                 "crown": crown, "buds": buds, "size": size})


SURVIVES = lambda block: {"type": "minecraft:block_predicate_filter",
                          "predicate": {"type": "minecraft:would_survive", "state": st(block, stage=0)}}


def ore(name, size, count, lo, hi):
    """Жила руды Изнанки (п. 4.108): заменяет только камень Изнанки; высоты — где острова толще всего."""
    configured(f"ore_{name}", "minecraft:ore", {"size": size, "discard_chance_on_air_exposure": 0.0, "targets": [
        {"target": {"predicate_type": "minecraft:block_match", "block": rl("underside_stone")}, "state": st(rl(f"{name}_ore"))}]})
    placed(f"ore_{name}", f"ore_{name}", [{"type": "minecraft:count", "count": count}, SQUARE,
                                          {"type": "minecraft:height_range", "height": {"type": "minecraft:uniform",
                                                                                        "min_inclusive": {"absolute": lo},
                                                                                        "max_inclusive": {"absolute": hi}}}, BIOME])


def features():
    # руды (п. 4.108): люминит — в мху, лесу и топи, призматит — в шпилях, пепельное железо — в пустоши
    ore("luminite", 7, 10, 24, 176)
    ore("prismatite", 5, 14, 24, 176)
    ore("ash_iron", 9, 18, 24, 176)

    # деревья
    tree("veilwood", 6, 2, [1, 2, 3], (2, 4), 4, 0.25, 0.18)
    tree("veilwood_grand", 9, 3, [2, 3], (3, 5), 5, 0.35, 0.3)
    placed("veilwood_checked", "veilwood", [SURVIVES("veilwood_sapling")])
    placed("veilwood_grand_checked", "veilwood_grand", [SURVIVES("veilwood_sapling")])
    configured("veil_forest_trees", "minecraft:random_selector", {
        "features": [{"chance": 0.55, "feature": rl("veilwood_checked")}], "default": rl("veilwood_grand_checked")})
    placed("trees_veil_forest", "veil_forest_trees", [layers(3), BIOME])
    placed("trees_moss_isles", "veilwood", [layers(1), rarity(5), SURVIVES("veilwood_sapling"), BIOME])

    # травы и грибы
    patch("patch_glimmer_grass", simple("glimmer_grass"), 40, 6)
    patch("patch_glowcap", simple("glowcap"), 14, 4)
    patch("patch_ash_thistle", simple("ash_thistle"), 28, 6)
    patch("patch_jelly_bulb", simple("jelly_bulb"), 22, 5)
    patch("patch_soul_fire", simple("soul_fire"), 10, 4, 1)
    patch("patch_moss_carpet", simple("moss_carpet"), 24, 5)
    patch("patch_amethyst_buds", weighted(("small_amethyst_bud", 3, {"facing": "up"}), ("medium_amethyst_bud", 2, {"facing": "up"}),
                                          ("large_amethyst_bud", 2, {"facing": "up"}), ("amethyst_cluster", 1, {"facing": "up"})), 18, 5)
    placed("glimmer_grass_moss", "patch_glimmer_grass", [layers(3), BIOME])
    placed("glimmer_grass_forest", "patch_glimmer_grass", [layers(2), BIOME])
    placed("glowcap_moss", "patch_glowcap", [layers(1), rarity(2), BIOME])
    placed("glowcap_forest", "patch_glowcap", [layers(2), BIOME])
    placed("moss_carpet_forest", "patch_moss_carpet", [layers(1), BIOME])
    placed("ash_thistles", "patch_ash_thistle", [layers(2), BIOME])
    placed("soul_fires", "patch_soul_fire", [layers(1), BIOME])
    placed("jelly_bulbs", "patch_jelly_bulb", [layers(3), BIOME])
    placed("amethyst_buds", "patch_amethyst_buds", [layers(2), BIOME])
    placed("moss_patch_mire", "minecraft:moss_patch", [layers(1), rarity(4), BIOME])
    placed("clay_pools_mire", "minecraft:clay_pool_with_dripleaves", [layers(1), rarity(3), BIOME])

    # столбы базальта, валуны слизи
    configured("basalt_pillar", "minecraft:block_column", {
        "direction": "up", "allowed_placement": AIR, "prioritize_tip": False,
        "layers": [{"height": {"type": "minecraft:uniform", "min_inclusive": 1, "max_inclusive": 5}, "provider": simple("basalt", axis="y")}]})
    placed("basalt_pillars", "basalt_pillar", [layers(2), {"type": "minecraft:block_predicate_filter", "predicate": {
        "type": "minecraft:matching_block_tag", "offset": [0, -1, 0], "tag": "arcanum:ash_soil"}}, BIOME])
    configured("slime_boulder", "minecraft:forest_rock", {"state": st("slime_block")})
    placed("slime_boulders", "slime_boulder", [layers(1), rarity(5), BIOME])

    # снизу островов
    configured("veil_roots_hanging", "minecraft:block_column", {
        "direction": "down", "allowed_placement": AIR, "prioritize_tip": True,
        "layers": [{"height": {"type": "minecraft:uniform", "min_inclusive": 0, "max_inclusive": 5}, "provider": simple("veil_roots", tip=False)},
                   {"height": 1, "provider": simple("veil_roots", tip=True)}]})
    placed("veil_roots_sparse", "veil_roots_hanging", under_ceiling(44))
    placed("veil_roots_dense", "veil_roots_hanging", under_ceiling(80))
    configured("amethyst_hanging", "minecraft:simple_block", {"to_place": weighted(
        ("amethyst_cluster", 4, {"facing": "down"}), ("large_amethyst_bud", 3, {"facing": "down"}),
        ("medium_amethyst_bud", 2, {"facing": "down"}))})
    placed("amethyst_hanging", "amethyst_hanging", under_ceiling(48))
    configured("chain_lantern", "minecraft:block_column", {
        "direction": "down", "allowed_placement": AIR, "prioritize_tip": True,
        "layers": [{"height": {"type": "minecraft:uniform", "min_inclusive": 1, "max_inclusive": 5}, "provider": simple("chain", axis="y")},
                   {"height": 1, "provider": simple("soul_lantern", hanging=True)}]})
    placed("chain_lanterns", "chain_lantern", under_ceiling(18))
    placed("glow_berries_mire", "minecraft:cave_vine", under_ceiling(40))
    configured("underside_lichen", "minecraft:multiface_growth", {
        "block": "minecraft:glow_lichen", "can_be_placed_on": "#arcanum:underside_ground", "can_place_on_ceiling": True,
        "can_place_on_floor": False, "can_place_on_wall": True, "chance_of_spreading": 0.6, "search_range": 12})
    placed("underside_lichen", "underside_lichen", under_ceiling(56))

    # шпили и обелиски
    shardite = {"type": "minecraft:weighted_state_provider", "entries": [
        {"data": {"Name": f"arcanum:{e}_shardite", "Properties": {"facing": "up", "waterlogged": "false"}}, "weight": 1}
        for e in ("ignis", "aqua", "terra", "ventus", "ordo", "chaos")]}
    # тело — чистый аметист, по нему одна кальцитовая спираль (случайная смесь давала пёструю «клетку»)
    spire("crystal_spire", False, simple("calcite"), simple("amethyst_block"), simple("calcite"), shardite, True, 1.5)
    spire("crystal_spire_grand", False, simple("calcite"), simple("amethyst_block"), simple("calcite"), shardite, True, 2.2)
    spire("crystal_spire_hanging", True, simple("calcite"), simple("amethyst_block"), simple("calcite"),
          simple("amethyst_cluster", facing="down"), True, 1.4)
    spire("ash_obelisk", False, weighted(("blackstone", 2), ("basalt", 1, {"axis": "y"})),
          weighted(("smooth_basalt", 3), ("basalt", 2, {"axis": "y"})), simple("crying_obsidian"), simple("soul_lantern", hanging=False), False)
    placed("crystal_spires", "crystal_spire", [layers(2), CLEAR, BIOME])
    placed("crystal_spires_grand", "crystal_spire_grand", [layers(1), rarity(3), CLEAR, BIOME])
    placed("crystal_spires_hanging", "crystal_spire_hanging", under_ceiling(4, 28)[:-1] + [CLEAR, BIOME])
    placed("ash_obelisks", "ash_obelisk", [layers(1), rarity(4), CLEAR, BIOME])

    # островки
    roots_tip = simple("veil_roots", tip=True)
    islet("moss", simple("underside_moss"), simple("underside_stone"), simple("underside_stone"),
          weighted(("glimmer_grass", 8), ("glowcap", 2)), 0.45, roots_tip, 0.3, 3)
    islet("forest", simple("underside_moss"), simple("underside_moss"), simple("underside_stone"),
          weighted(("glowcap", 3), ("glimmer_grass", 4), ("moss_carpet", 2)), 0.55, roots_tip, 0.5, 2)
    islet("crystal", weighted(("calcite", 3), ("amethyst_block", 1)), simple("calcite"), weighted(("underside_stone", 3), ("amethyst_block", 1)),
          weighted(("amethyst_cluster", 1, {"facing": "up"}), ("large_amethyst_bud", 2, {"facing": "up"})), 0.25,
          simple("amethyst_cluster", facing="down"), 0.25, 2)
    islet("ash", weighted(("soul_soil", 2), ("smooth_basalt", 2), ("tuff", 1)), simple("tuff"), simple("basalt", axis="y"),
          simple("ash_thistle"), 0.3, simple("pointed_dripstone", vertical_direction="down", thickness="tip", waterlogged=False), 0.25, 3)
    islet("mire", weighted(("mud", 2), ("moss_block", 3)), simple("mud"), simple("packed_mud"),
          weighted(("jelly_bulb", 3), ("moss_carpet", 2)), 0.45, simple("cave_vines", age=0, berries=True), 0.3, 3)


# ---------- биомы ----------

STEPS = 11  # raw_generation … top_layer_modification


def mobs(category, kind, weight, lo, hi):
    """Спавнер биома (п. 4.101): у каждого края свой обитатель."""
    return {category: [{"type": rl(kind), "weight": weight, "minCount": lo, "maxCount": hi}]}


def biome(name, fog, water, particle, prob, loop, additions, add_chance, feats, spawners=None):
    steps = [[] for _ in range(STEPS)]
    for step, f in feats:
        steps[step].append(rl(f) if not f.startswith("minecraft:") else f)
    effects = {"sky_color": 1707306, "fog_color": fog, "water_color": water, "water_fog_color": 2163252,
               "grass_color": 6045826, "foliage_color": 5918806,
               "particle": {"options": {"type": particle}, "probability": prob},
               "mood_sound": {"sound": "minecraft:ambient.cave", "tick_delay": 6000, "block_search_extent": 8, "offset": 2.0}}
    if loop:
        effects["ambient_sound"] = loop
    if additions:
        effects["additions_sound"] = {"sound": additions, "tick_chance": add_chance}
    write(DATA / NS / "worldgen" / "biome" / f"{name}.json", {
        "has_precipitation": False, "temperature": 0.5, "downfall": 0.0, "effects": effects,
        "spawners": spawners or {}, "spawn_costs": {}, "carvers": {}, "features": steps})


LOCAL, ORES, DECOR, VEG = 2, 6, 7, 9

# имя биома: (температура, влажность) в шуме Изнанки
BIOMES = {
    "underside": (0.0, 0.0),
    "underside_veil_forest": (-0.32, 0.32),
    "underside_crystal_spires": (-0.32, -0.32),
    "underside_ash_waste": (0.32, -0.32),
    "underside_jelly_mire": (0.32, 0.32),
}


def biomes():
    biome("underside", 0x3A1F5C, 6829772, "minecraft:reverse_portal", 0.003, "minecraft:ambient.warped_forest.loop",
          "minecraft:ambient.warped_forest.additions", 0.0111,
          [(LOCAL, "islet_moss"), (ORES, "ore_luminite"), (DECOR, "veil_roots_sparse"), (DECOR, "underside_lichen"), (VEG, "trees_moss_isles"),
           (VEG, "glimmer_grass_moss"), (VEG, "glowcap_moss")], mobs("creature", "mossback", 10, 2, 4))
    biome("underside_veil_forest", 0x1F3A5A, 0x3A8FD8, "minecraft:glow", 0.004, "minecraft:ambient.warped_forest.loop",
          "minecraft:ambient.warped_forest.additions", 0.0111,
          [(LOCAL, "islet_forest"), (ORES, "ore_luminite"), (DECOR, "veil_roots_dense"), (DECOR, "underside_lichen"), (VEG, "trees_veil_forest"),
           (VEG, "glowcap_forest"), (VEG, "glimmer_grass_forest"), (VEG, "moss_carpet_forest")], mobs("monster", "veil_stalker", 60, 1, 1))
    biome("underside_crystal_spires", 0x4A3A80, 0x8A7AE0, "minecraft:end_rod", 0.0015, None,
          "minecraft:block.amethyst_block.chime", 0.006,
          [(LOCAL, "crystal_spires_grand"), (LOCAL, "crystal_spires"), (LOCAL, "crystal_spires_hanging"), (LOCAL, "islet_crystal"), (ORES, "ore_prismatite"), (DECOR, "amethyst_hanging"),
           (VEG, "amethyst_buds")], mobs("monster", "prism_jelly", 60, 1, 3))
    biome("underside_ash_waste", 0x3A3238, 0x4A4A5A, "minecraft:white_ash", 0.05, "minecraft:ambient.soul_sand_valley.loop",
          "minecraft:ambient.soul_sand_valley.additions", 0.0111,
          [(LOCAL, "ash_obelisks"), (LOCAL, "islet_ash"), (ORES, "ore_ash_iron"), (DECOR, "chain_lanterns"), (VEG, "basalt_pillars"),
           (VEG, "ash_thistles"), (VEG, "soul_fires")], mobs("monster", "ash_revenant", 50, 1, 1))
    biome("underside_jelly_mire", 0x24402E, 0x5AC890, "minecraft:item_slime", 0.003, "minecraft:ambient.warped_forest.loop",
          "minecraft:block.bubble_column.bubble_pop", 0.006,
          [(LOCAL, "islet_mire"), (ORES, "ore_luminite"), (DECOR, "glow_berries_mire"), (DECOR, "veil_roots_sparse"), (DECOR, "underside_lichen"),
           (VEG, "clay_pools_mire"), (VEG, "moss_patch_mire"), (VEG, "slime_boulders"), (VEG, "jelly_bulbs")],
          mobs("monster", "mire_lurker", 60, 1, 2))
    tag("arcanum/tags/worldgen/biome/is_underside.json", [rl(b) for b in BIOMES])
    write(DATA / NS / "tags" / "worldgen" / "biome" / "has_labyrinth.json", {"values": ["#arcanum:is_underside"]})
    aura = DATA / NS / NS / "aura_biomes" / "underside.json"
    a = json.loads(aura.read_text(encoding="utf-8"))
    a["entries"][0]["target"] = "#arcanum:is_underside"
    write(aura, a)


def dimension():
    write(DATA / NS / "dimension" / "underside.json", {
        "type": "arcanum:underside",
        "generator": {"type": "minecraft:noise", "settings": "arcanum:underside", "biome_source": {
            "type": "minecraft:multi_noise",
            "biomes": [{"biome": rl(b), "parameters": {"temperature": t, "humidity": h, "continentalness": 0.0, "erosion": 0.0,
                                                       "weirdness": 0.0, "depth": 0.0, "offset": 0.0}} for b, (t, h) in BIOMES.items()]}}})


# ---------- правила поверхности ----------

FLOOR = {"type": "minecraft:stone_depth", "offset": 0, "add_surface_depth": False, "secondary_depth_range": 0, "surface_type": "floor"}
UNDER_FLOOR = {"type": "minecraft:stone_depth", "offset": 0, "add_surface_depth": True, "secondary_depth_range": 0, "surface_type": "floor"}
CEILING = {"type": "minecraft:stone_depth", "offset": 0, "add_surface_depth": False, "secondary_depth_range": 0, "surface_type": "ceiling"}


def block(name, **props):
    return {"type": "minecraft:block", "result_state": st(name, **props)}


def cond(c, then):
    return {"type": "minecraft:condition", "if_true": c, "then_run": then}


def seq(*rules):
    return {"type": "minecraft:sequence", "sequence": list(rules)}


def noise(lo, hi=1.7976931348623157e308, which="minecraft:surface"):
    return {"type": "minecraft:noise_threshold", "noise": which, "min_threshold": lo, "max_threshold": hi}


def in_biome(*names):
    return {"type": "minecraft:biome", "biome_is": [rl(n) for n in names]}


def surface():
    s = DATA / NS / "worldgen" / "noise_settings" / "underside.json"
    ns = json.loads(s.read_text(encoding="utf-8"))
    for k in ("temperature", "vegetation"):
        ns["noise_router"][k]["xz_scale"] = 0.3  # края по нескольку сотен блоков
    ns["surface_rule"] = seq(
        cond(in_biome("underside_crystal_spires"), seq(
            cond(FLOOR, seq(cond(noise(0.32), block("amethyst_block")), block("calcite"))),
            cond(UNDER_FLOOR, block("calcite")),
            cond(CEILING, seq(cond(noise(0.0, which="minecraft:surface_secondary"), block("calcite")), block("underside_stone"))))),
        cond(in_biome("underside_ash_waste"), seq(
            cond(FLOOR, seq(cond(noise(0.35), block("soul_soil")), cond(noise(-0.05), block("smooth_basalt")), block("tuff"))),
            cond(UNDER_FLOOR, block("smooth_basalt")),
            cond(CEILING, seq(cond(noise(0.1, which="minecraft:surface_secondary"), block("blackstone")), block("basalt", axis="y"))))),
        cond(in_biome("underside_jelly_mire"), seq(
            cond(FLOOR, seq(cond(noise(0.12), block("moss_block")), block("mud"))),
            cond(UNDER_FLOOR, block("mud")),
            cond(CEILING, seq(cond(noise(0.0, which="minecraft:surface_secondary"), block("muddy_mangrove_roots", axis="y")),
                              block("packed_mud"))))),
        cond(in_biome("underside_veil_forest"), seq(
            cond(FLOOR, seq(cond(noise(0.45), block("moss_block")), block("underside_moss"))),
            cond(UNDER_FLOOR, block("underside_moss")))),
        cond(FLOOR, block("underside_moss")))
    write(s, ns)


# ---------- названия ----------

NAMES = [
    ("block.arcanum.veilwood_log", "Бревно вуальника", "Veilwood Log"),
    ("block.arcanum.veilwood_planks", "Доски вуальника", "Veilwood Planks"),
    ("block.arcanum.veilwood_stairs", "Ступени из вуальника", "Veilwood Stairs"),
    ("block.arcanum.veilwood_slab", "Плита из вуальника", "Veilwood Slab"),
    ("block.arcanum.veil_leaves", "Листва вуальника", "Veilwood Leaves"),
    ("block.arcanum.veilwood_sapling", "Саженец вуальника", "Veilwood Sapling"),
    ("block.arcanum.potted_veilwood_sapling", "Саженец вуальника в горшке", "Potted Veilwood Sapling"),
    ("block.arcanum.veil_roots", "Вуаль-корни", "Veil Roots"),
    ("block.arcanum.glimmer_grass", "Мерцающая трава", "Glimmer Grass"),
    ("block.arcanum.glowcap", "Светонос", "Glowcap"),
    ("block.arcanum.potted_glowcap", "Светонос в горшке", "Potted Glowcap"),
    ("block.arcanum.ash_thistle", "Пепельный чертополох", "Ash Thistle"),
    ("block.arcanum.jelly_bulb", "Студенистая луковица", "Jelly Bulb"),
    ("block.arcanum.polished_underside_stone", "Шлифованный камень Изнанки", "Polished Underside Stone"),
    ("block.arcanum.underside_stone_bricks", "Кирпичи из камня Изнанки", "Underside Stone Bricks"),
    ("block.arcanum.underside_stone_brick_stairs", "Ступени из кирпичей Изнанки", "Underside Stone Brick Stairs"),
    ("block.arcanum.underside_stone_brick_slab", "Плита из кирпичей Изнанки", "Underside Stone Brick Slab"),
    ("block.arcanum.underside_stone_brick_wall", "Стена из кирпичей Изнанки", "Underside Stone Brick Wall"),
    ("block.arcanum.chiseled_underside_stone", "Резной камень Изнанки", "Chiseled Underside Stone"),
    ("biome.arcanum.underside", "Моховые острова", "Moss Isles"),
    ("biome.arcanum.underside_veil_forest", "Вуальный лес", "Veil Forest"),
    ("biome.arcanum.underside_crystal_spires", "Кристальные шпили", "Crystal Spires"),
    ("biome.arcanum.underside_ash_waste", "Пепельная пустошь", "Ash Waste"),
    ("biome.arcanum.underside_jelly_mire", "Студенистая топь", "Jelly Mire"),
]


def lang():
    """Вставляет строки после «Мха Изнанки», не переписывая файл целиком (порядок и пустые строки сохраняются)."""
    for code, col in (("ru_ru", 1), ("en_us", 2)):
        f = ASSETS / "lang" / f"{code}.json"
        text = f.read_text(encoding="utf-8")
        have = json.loads(text)
        anchor = '  "block.arcanum.underside_moss": '
        i = text.index(anchor)
        j = text.index("\n", i) + 1
        add = "".join(f'  {json.dumps(k)}: {json.dumps(row[col], ensure_ascii=False)},\n' for row in NAMES
                      for k in [row[0]] if k not in have)
        f.write_text(text[:j] + add + text[j:], encoding="utf-8", newline="\n")


# ---------- постройки (п. 4.100): структуры, наборы размещения, добыча ----------

def item(name, weight, lo=1, hi=1, extra=None):
    e = {"type": "minecraft:item", "name": rl(name), "weight": weight}
    fns = []
    if hi > 1:
        fns.append({"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": lo, "max": hi}})
    if extra:
        fns += extra
    if fns:
        e["functions"] = fns
    return e


def rolls(lo, hi):
    return {"type": "minecraft:uniform", "min": lo, "max": hi}


SHARDS = ["ignis_shard", "aqua_shard", "terra_shard", "ventus_shard", "ordo_shard", "chaos_shard"]
ENCHANT = [{"function": "minecraft:enchant_randomly"}]


def chest_loot(name, pools):
    write(DATA / NS / "loot_table" / "chests" / f"{name}.json", {"type": "minecraft:chest", "pools": pools})


MONSTERS = {"monster": {"bounding_box": "piece", "spawns": [
    {"type": "arcanum:corrupted_beast", "weight": 40, "minCount": 1, "maxCount": 2},
    {"type": "arcanum:whisperer", "weight": 30, "minCount": 1, "maxCount": 1},
    {"type": "arcanum:creeping_slime", "weight": 30, "minCount": 1, "maxCount": 2},
    {"type": "arcanum:ash_revenant", "weight": 15, "minCount": 1, "maxCount": 1}]}}  # п. 4.101: павший страж замка

# вид → (имя структуры, имя набора, шаг между стартами в чанках, минимальный разрыв, соль, свои мобы)
BUILDS = [("hamlet", "underside_hamlets", 12, 4, 41002001, False),
          ("tower", "underside_towers", 14, 5, 41002002, False),
          ("castle", "underside_castles", 36, 12, 41002003, True),
          ("ruins", "underside_ruins", 10, 3, 41002004, True)]


def structures():
    for kind, set_name, spacing, separation, salt, monsters in BUILDS:
        s = {"type": "arcanum:underside_build", "kind": kind, "biomes": "#arcanum:is_underside",
             "step": "top_layer_modification", "terrain_adaptation": "none",
             "spawn_overrides": MONSTERS if monsters else {}}
        write(DATA / NS / "worldgen" / "structure" / f"underside_{kind}.json", s)
        write(DATA / NS / "worldgen" / "structure_set" / f"{set_name}.json", {
            "structures": [{"structure": rl(f"underside_{kind}"), "weight": 1}],
            "placement": {"type": "minecraft:random_spread", "spacing": spacing, "separation": separation, "salt": salt,
                          # лабиринт занимает 9×9 чанков у своей точки: постройки не встают поверх его комнат
                          "exclusion_zone": {"other_set": rl("labyrinths"), "chunk_count": 10}}})
    tag("arcanum/tags/worldgen/structure/underside_builds.json", [rl(f"underside_{b[0]}") for b in BUILDS])
    shards = lambda w, lo, hi: [item(s, w, lo, hi) for s in SHARDS]
    chest_loot("underside_house", [
        {"rolls": rolls(3, 6), "entries": [item("minecraft:bread", 10, 1, 4), item("minecraft:paper", 8, 2, 6),
                                           item("minecraft:book", 5, 1, 2), item("minecraft:glass_bottle", 6, 1, 3),
                                           item("glowcap", 8, 1, 4), item("veilwood_sapling", 4, 1, 2),
                                           item("minecraft:candle", 5, 1, 3), item("insight_dust", 6, 1, 3)]},
        {"rolls": rolls(1, 2), "entries": shards(4, 1, 2) + [item("journal_scraps", 5)]}])
    chest_loot("underside_tower", [
        {"rolls": rolls(3, 5), "entries": [item("minecraft:arrow", 10, 4, 12), item("minecraft:spyglass", 2),
                                           item("minecraft:map", 4), item("minecraft:ender_pearl", 3, 1, 2),
                                           item("minecraft:experience_bottle", 4, 1, 3), item("insight_dust", 8, 2, 5),
                                           item("minecraft:iron_ingot", 6, 1, 4), item("journal_scraps", 4, 1, 2)]},
        {"rolls": rolls(2, 3), "entries": shards(5, 1, 3) + [item("ether_steel_ingot", 2)]}])
    chest_loot("underside_castle", [
        {"rolls": 1, "entries": [item("journal_scraps", 1, 1, 3)]},
        {"rolls": rolls(4, 7), "entries": shards(10, 2, 4) + [
            item("ether_steel_ingot", 8, 1, 3), item("void_dust", 6, 1, 3), item("silent_dust", 6, 1, 3),
            item("minecraft:gold_ingot", 8, 2, 6), item("minecraft:diamond", 3, 1, 2),
            item("minecraft:experience_bottle", 6, 2, 5), item("minecraft:book", 4, 1, 1, ENCHANT)]},
        {"rolls": rolls(0, 1), "entries": [item("node_core", 2), item("ether_battery", 3),
                                           item("minecraft:golden_apple", 4), {"type": "minecraft:empty", "weight": 8}]}])
    chest_loot("underside_ruins", [
        {"rolls": rolls(2, 5), "entries": [item("minecraft:bone", 8, 1, 4), item("minecraft:iron_nugget", 8, 2, 8),
                                           item("minecraft:gold_nugget", 6, 2, 6), item("void_dust", 5, 1, 2),
                                           item("silent_dust", 5, 1, 2), item("insight_dust", 6, 1, 3),
                                           item("journal_scraps", 4), item("minecraft:amethyst_shard", 6, 1, 4)]},
        {"rolls": rolls(1, 2), "entries": shards(5, 1, 2)}])


def main():
    blocks()
    loots()
    recipes()
    tags()
    features()
    biomes()
    dimension()
    surface()
    lang()
    structures()
    print("GenUnderside: готово")


if __name__ == "__main__":
    main()
