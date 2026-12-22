"""Медовый лес (п. 4.102): данные и ресурсы новых блоков, деревья, медовые лужи, цветы и сам биом обычного мира.

Пишет JSON в src/main/resources (состояния, модели, добыча, рецепты, теги, worldgen) и вставляет строки в языковые
файлы. Текстуры рисуют GenArt.py (wood_blocks, storage_blocks) и GenPlants.py (саженец, колокольчик). В генератор обычного мира биом встраивает миксин
OverworldBiomeBuilderMixin. Помощники — из GenUnderside. Запуск из корня мода: python tools/GenHoney.py
"""
import json

import GenUnderside as U
from GenUnderside import ASSETS, DATA, NS, write, rl, model, blockstate, item_block, item_flat, cube_all, log, turned, \
    stairs, slab, loot, drop_self, drop_slab, recipe, shaped, tag, configured, SHEARS_OR_SILK


def st(name, **props):
    s = {"Name": name if ":" in name else f"{NS}:{name}"}
    if props:
        s["Properties"] = {k: (str(v).lower() if isinstance(v, bool) else str(v)) for k, v in props.items()}
    return s


def simple(name, **props):
    return {"type": "minecraft:simple_state_provider", "state": st(name, **props)}


def placed(name, feature, placement):
    write(DATA / NS / "worldgen" / "placed_feature" / f"{name}.json", {"feature": rl(feature), "placement": placement})


BIOME = {"type": "minecraft:biome"}
SQUARE = {"type": "minecraft:in_square"}


# ---------- блоки ----------

# капли смолы натёка (грань «вверх», основание на y=0): ступенчатые купола разной высоты — читаются каплями,
# а не крестом (крест из спрайтов на стволе выглядел буквой «X»)
AMBER_DROPS = [
    ((4.5, 0, 5.5), (10.5, 2.6, 11.5), None), ((5.4, 2.6, 6.4), (9.6, 4.6, 10.6), None), ((6.5, 4.6, 7.5), (8.5, 5.8, 9.5), None),
    ((1.4, 0, 2.2), (5.0, 2.2, 5.8), ("y", 22.5)), ((2.1, 2.2, 2.9), (4.3, 3.4, 5.1), ("y", 22.5)),
    ((10.6, 0, 2.0), (13.6, 1.8, 5.0), None), ((11.2, 1.8, 2.6), (13.0, 2.6, 4.4), None),
    ((10.8, 0, 10.6), (14.0, 3.0, 13.8), ("y", -22.5)), ((11.5, 3.0, 11.3), (13.3, 4.4, 13.1), ("y", -22.5)),
    ((2.6, 0, 11.0), (4.8, 1.4, 13.2), None),
]


def amber_cluster():
    """Натёк янтаря: десяток капель смолы куполами, повёрнут по грани, к которой прилип."""
    elements = []
    for (a, b, rot) in AMBER_DROPS:
        faces = {}
        for f in ("north", "south", "east", "west", "up", "down"):
            faces[f] = {"texture": "#amber"}
        el = {"from": list(a), "to": list(b), "faces": faces}
        if rot:
            cx, cz = (a[0] + b[0]) / 2, (a[2] + b[2]) / 2
            el["rotation"] = {"origin": [cx, 0, cz], "axis": rot[0], "angle": rot[1]}
        elements.append(el)
    model("amber_cluster", {"parent": "minecraft:block/block", "render_type": "minecraft:translucent", "ambientocclusion": False,
                            "textures": {"amber": f"{NS}:block/amber_resin", "particle": f"{NS}:block/amber_resin"},
                            "elements": elements})
    rot = {"up": {}, "down": {"x": 180}, "north": {"x": 90}, "south": {"x": 90, "y": 180}, "east": {"x": 90, "y": 90},
           "west": {"x": 90, "y": 270}}
    variants = {}
    for facing, r in rot.items():
        for wl in ("false", "true"):
            variants[f"facing={facing},waterlogged={wl}"] = dict({"model": f"{NS}:block/amber_cluster"}, **r)
    blockstate("amber_cluster", variants)
    item_flat("amber_cluster", "amber_cluster")


def blocks():
    log("honeywood_log")
    cube_all("honeywood_planks")
    stairs("honeywood_stairs", "honeywood_planks")
    slab("honeywood_slab", "honeywood_planks", "honeywood_planks")
    cube_all("honey_leaves", render="minecraft:cutout_mipped")
    amber_cluster()
    cube_all("amber_block", render="minecraft:translucent")
    # в одном блоке янтаря из дюжины застыла мошка
    model("amber_block_fly", {"parent": "minecraft:block/cube_all", "render_type": "minecraft:translucent",
                              "textures": {"all": f"{NS}:block/amber_block_fly"}})
    turned("amber_block", [("amber_block", 11), "amber_block_fly"])


def loots():
    # натёк янтаря отдаёт янтарь — его добычу пишет GenOres (п. 4.108)
    for n in ("honeywood_log", "honeywood_planks", "honeywood_stairs", "honeywood_sapling", "honey_bell", "amber_block"):
        drop_self(n)
    drop_slab("honeywood_slab")
    for pot, p in (("potted_honeywood_sapling", "honeywood_sapling"), ("potted_honey_bell", "honey_bell")):
        loot(pot, [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "minecraft:flower_pot"}],
                    "conditions": [{"condition": "minecraft:survives_explosion"}]},
                   {"rolls": 1, "entries": [{"type": "minecraft:item", "name": rl(p)}],
                    "conditions": [{"condition": "minecraft:survives_explosion"}]}])
    # листва: ножницами — сама; иначе саженец (5 %), палки, изредка — соты
    loot("honey_leaves", [
        {"rolls": 1, "entries": [{"type": "minecraft:alternatives", "children": [
            {"type": "minecraft:item", "name": rl("honey_leaves"), "conditions": [SHEARS_OR_SILK]},
            {"type": "minecraft:item", "name": rl("honeywood_sapling"), "conditions": [
                {"condition": "minecraft:survives_explosion"},
                {"condition": "minecraft:table_bonus", "enchantment": "minecraft:fortune", "chances": [0.05, 0.0625, 0.083333336, 0.1]}]}]}]},
        {"rolls": 1, "conditions": [{"condition": "minecraft:inverted", "term": SHEARS_OR_SILK}],
         "entries": [{"type": "minecraft:item", "name": "minecraft:stick", "functions": [
             {"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": 1, "max": 2}},
             {"function": "minecraft:explosion_decay"}],
             "conditions": [{"condition": "minecraft:table_bonus", "enchantment": "minecraft:fortune",
                             "chances": [0.02, 0.022222223, 0.025, 0.033333335, 0.1]}]}]},
        {"rolls": 1, "conditions": [{"condition": "minecraft:inverted", "term": SHEARS_OR_SILK}],
         "entries": [{"type": "minecraft:item", "name": "minecraft:honeycomb", "conditions": [
             {"condition": "minecraft:table_bonus", "enchantment": "minecraft:fortune", "chances": [0.02, 0.03, 0.04, 0.06]}]}]}])


def recipes():
    recipe("honeywood_planks", {"type": "minecraft:crafting_shapeless", "category": "building", "group": "planks",
                                "ingredients": [{"item": rl("honeywood_log")}], "result": {"count": 4, "id": rl("honeywood_planks")}})
    shaped("honeywood_stairs", ["#  ", "## ", "###"], {"#": "honeywood_planks"}, "honeywood_stairs", 4, "wooden_stairs")
    shaped("honeywood_slab", ["###"], {"#": "honeywood_planks"}, "honeywood_slab", 6, "wooden_slab")
    # блок янтаря из четырёх янтарей — GenOres (п. 4.108)
    recipe("yellow_dye_from_honey_bell", {"type": "minecraft:crafting_shapeless", "category": "misc", "group": "yellow_dye",
                                          "ingredients": [{"item": rl("honey_bell")}], "result": {"count": 1, "id": "minecraft:yellow_dye"}})


def tags():
    a = lambda *n: [rl(x) for x in n]
    for kind in ("block", "item"):
        tag(f"minecraft/tags/{kind}/logs_that_burn.json", a("honeywood_log"))
        tag(f"minecraft/tags/{kind}/planks.json", a("honeywood_planks"))
        tag(f"minecraft/tags/{kind}/wooden_stairs.json", a("honeywood_stairs"))
        tag(f"minecraft/tags/{kind}/wooden_slabs.json", a("honeywood_slab"))
        tag(f"minecraft/tags/{kind}/leaves.json", a("honey_leaves"))
        tag(f"minecraft/tags/{kind}/saplings.json", a("honeywood_sapling"))
        tag(f"minecraft/tags/{kind}/small_flowers.json", a("honey_bell"))  # пчёлы опыляют, костная мука размножает
    tag("minecraft/tags/block/flower_pots.json", a("potted_honeywood_sapling", "potted_honey_bell"))
    tag("minecraft/tags/block/mineable/axe.json", a("honeywood_log", "honeywood_planks", "honeywood_stairs", "honeywood_slab"))
    tag("minecraft/tags/block/mineable/hoe.json", a("honey_leaves"))
    tag("minecraft/tags/block/mineable/pickaxe.json", a("amber_cluster", "amber_block"))
    tag("minecraft/tags/block/replaceable_by_trees.json", a("honey_bell"))
    # биом: обычный мир и лес (ванильные и общие теги — для спавна, построек и чужих модов)
    for t in ("minecraft/tags/worldgen/biome/is_overworld.json", "minecraft/tags/worldgen/biome/is_forest.json",
              "minecraft/tags/worldgen/biome/has_structure/mineshaft.json",
              "minecraft/tags/worldgen/biome/has_structure/ruined_portal_standard.json",
              "c/tags/worldgen/biome/is_forest.json", "c/tags/worldgen/biome/is_overworld.json"):
        tag(t, ["arcanum:honey_forest"])


# ---------- генерация ----------

def tree_config(big, bees):
    decorators = [{"type": "arcanum:amber", "probability": 0.55 if big else 0.4}]
    if bees:
        decorators.append({"type": "minecraft:beehive", "probability": bees})
    if big:
        trunk = {"type": "minecraft:fancy_trunk_placer", "base_height": 8, "height_rand_a": 4, "height_rand_b": 0}
        foliage = {"type": "minecraft:fancy_foliage_placer", "radius": 2, "offset": 4, "height": 4}
        size = {"type": "minecraft:two_layers_feature_size", "limit": 0, "lower_size": 0, "upper_size": 0, "min_clipped_height": 4}
    else:
        # круглая пышная крона с поникшими краями на прямом стволе (у вишни ствол ветвится — у медового нет)
        trunk = {"type": "minecraft:straight_trunk_placer", "base_height": 5, "height_rand_a": 2, "height_rand_b": 1}
        foliage = {"type": "minecraft:cherry_foliage_placer", "radius": 4, "offset": 0, "height": 5,
                   "wide_bottom_layer_hole_chance": 0.25, "corner_hole_chance": 0.25,
                   "hanging_leaves_chance": 0.3, "hanging_leaves_extension_chance": 0.4}
        size = {"type": "minecraft:two_layers_feature_size", "limit": 1, "lower_size": 0, "upper_size": 2}
    return {"decorators": decorators, "dirt_provider": simple("minecraft:dirt"), "foliage_placer": foliage,
            "foliage_provider": simple("honey_leaves", distance=7, persistent=False, waterlogged=False),
            "force_dirt": False, "ignore_vines": True, "minimum_size": size, "trunk_placer": trunk,
            "trunk_provider": simple("honeywood_log", axis="y")}


SURVIVE = {"type": "minecraft:block_predicate_filter",
           "predicate": {"type": "minecraft:would_survive", "state": st("honeywood_sapling", stage=0)}}


def features():
    # саженец (п. 4.102): с пчёлами — как у ванильного дуба рядом с цветами (5 %); в лесу пчёл заметно больше
    for name, big, bees in (("honeywood", False, None), ("honeywood_bees", False, 0.05),
                            ("honeywood_big", True, None), ("honeywood_big_bees", True, 0.05),
                            ("honeywood_wild", False, 0.3), ("honeywood_big_wild", True, 0.5)):
        configured(name, "minecraft:tree", tree_config(big, bees))
    for name in ("honeywood_wild", "honeywood_big_wild"):
        placed(f"{name}_checked", name, [SURVIVE])
    configured("trees_honey_forest", "minecraft:random_selector", {
        "features": [{"chance": 0.25, "feature": rl("honeywood_big_wild_checked")}],
        "default": rl("honeywood_wild_checked")})
    placed("trees_honey_forest", "trees_honey_forest", [
        {"type": "minecraft:count", "count": {"type": "minecraft:weighted_list", "distribution": [
            {"data": 7, "weight": 9}, {"data": 9, "weight": 1}]}},
        SQUARE, {"type": "minecraft:surface_water_depth_filter", "max_water_depth": 0},
        {"type": "minecraft:heightmap", "heightmap": "OCEAN_FLOOR"}, BIOME])
    # медовые колокольчики — пятнами, гуще, чем ванильные цветы
    configured("honey_bells", "minecraft:flower", {
        "tries": 64, "xz_spread": 7, "y_spread": 3,
        "feature": {"feature": {"type": "minecraft:simple_block", "config": {"to_place": simple("honey_bell")}},
                    "placement": [{"type": "minecraft:block_predicate_filter",
                                   "predicate": {"type": "minecraft:matching_blocks", "blocks": "minecraft:air"}}]}})
    # каждый чанк по пятну, и по высоте без листвы: кроны ставятся раньше, а цветок на листве не держится
    placed("honey_bells", "honey_bells", [{"type": "minecraft:count", "count": 2}, SQUARE,
                                          {"type": "minecraft:heightmap", "heightmap": "MOTION_BLOCKING_NO_LEAVES"}, BIOME])
    configured("honey_puddle", "arcanum:honey_puddle", {})
    placed("honey_puddle", "honey_puddle", [{"type": "minecraft:rarity_filter", "chance": 3}, SQUARE,
                                            {"type": "minecraft:heightmap", "heightmap": "WORLD_SURFACE_WG"}, BIOME])


FOREST_MONSTERS = [{"type": "minecraft:spider", "maxCount": 4, "minCount": 4, "weight": 100},
                   {"type": "minecraft:zombie", "maxCount": 4, "minCount": 4, "weight": 95},
                   {"type": "minecraft:zombie_villager", "maxCount": 1, "minCount": 1, "weight": 5},
                   {"type": "minecraft:skeleton", "maxCount": 4, "minCount": 4, "weight": 100},
                   {"type": "minecraft:creeper", "maxCount": 4, "minCount": 4, "weight": 100},
                   {"type": "minecraft:slime", "maxCount": 4, "minCount": 4, "weight": 100},
                   {"type": "minecraft:enderman", "maxCount": 4, "minCount": 1, "weight": 10},
                   {"type": "minecraft:witch", "maxCount": 1, "minCount": 1, "weight": 5}]

ORES = ["minecraft:ore_dirt", "minecraft:ore_gravel", "minecraft:ore_granite_upper", "minecraft:ore_granite_lower",
        "minecraft:ore_diorite_upper", "minecraft:ore_diorite_lower", "minecraft:ore_andesite_upper", "minecraft:ore_andesite_lower",
        "minecraft:ore_tuff", "minecraft:ore_coal_upper", "minecraft:ore_coal_lower", "minecraft:ore_iron_upper",
        "minecraft:ore_iron_middle", "minecraft:ore_iron_small", "minecraft:ore_gold", "minecraft:ore_gold_lower",
        "minecraft:ore_redstone", "minecraft:ore_redstone_lower", "minecraft:ore_diamond", "minecraft:ore_diamond_medium",
        "minecraft:ore_diamond_large", "minecraft:ore_diamond_buried", "minecraft:ore_lapis", "minecraft:ore_lapis_buried",
        "minecraft:ore_copper", "minecraft:underwater_magma", "minecraft:disk_sand", "minecraft:disk_clay", "minecraft:disk_gravel"]


def biome(creatures=()):
    """Биом на основе ванильного леса (руды, пещеры, источники — как у него), всё видимое — своё."""
    write(DATA / NS / "worldgen" / "biome" / "honey_forest.json", {
        "has_precipitation": True, "temperature": 0.8, "downfall": 0.6,
        "effects": {
            "sky_color": 0x8FB4F0, "fog_color": 0xF2DCA8, "water_color": 0xD4A23C, "water_fog_color": 0x5A3E10,
            "grass_color": 0xB2B446, "foliage_color": 0xDDA42E,
            "particle": {"options": {"type": "minecraft:falling_nectar"}, "probability": 0.0035},
            "mood_sound": {"sound": "minecraft:ambient.cave", "tick_delay": 6000, "block_search_extent": 8, "offset": 2.0},
            "additions_sound": {"sound": "minecraft:block.beehive.work", "tick_chance": 0.004},
            "music": {"sound": "minecraft:music.overworld.flower_forest", "min_delay": 12000, "max_delay": 24000,
                      "replace_current_music": False}},
        "carvers": {"air": ["minecraft:cave", "minecraft:cave_extra_underground", "minecraft:canyon"]},
        "features": [
            [], ["minecraft:lake_lava_underground", "minecraft:lake_lava_surface"],
            ["minecraft:amethyst_geode", "arcanum:honey_puddle"], ["minecraft:monster_room", "minecraft:monster_room_deep"],
            [], [], ORES, [], ["minecraft:spring_water", "minecraft:spring_lava"],
            ["minecraft:glow_lichen", "arcanum:honey_bells", "arcanum:trees_honey_forest", "minecraft:flower_default",
             "minecraft:patch_grass_forest", "minecraft:patch_sunflower", "minecraft:brown_mushroom_normal",
             "minecraft:red_mushroom_normal", "minecraft:patch_sugar_cane", "minecraft:patch_pumpkin"],
            ["minecraft:freeze_top_layer"]],
        "spawn_costs": {},
        "spawners": {
            "ambient": [{"type": "minecraft:bat", "maxCount": 8, "minCount": 8, "weight": 10}],
            "axolotls": [], "misc": [], "underground_water_creature": [
                {"type": "minecraft:glow_squid", "maxCount": 6, "minCount": 4, "weight": 10}],
            "water_ambient": [], "water_creature": [],
            "creature": [{"type": "minecraft:sheep", "maxCount": 4, "minCount": 4, "weight": 10},
                         {"type": "minecraft:pig", "maxCount": 4, "minCount": 4, "weight": 8},
                         {"type": "minecraft:chicken", "maxCount": 4, "minCount": 4, "weight": 10},
                         {"type": "minecraft:rabbit", "maxCount": 3, "minCount": 2, "weight": 6},
                         {"type": "minecraft:cow", "maxCount": 4, "minCount": 4, "weight": 6}] + list(creatures),
            "monster": FOREST_MONSTERS}})


NAMES = [
    ("biome.arcanum.honey_forest", "Медовый лес", "Honey Forest"),
    ("block.arcanum.honeywood_log", "Бревно медового дерева", "Honeywood Log"),
    ("block.arcanum.honeywood_planks", "Доски медового дерева", "Honeywood Planks"),
    ("block.arcanum.honeywood_stairs", "Ступени из медового дерева", "Honeywood Stairs"),
    ("block.arcanum.honeywood_slab", "Плита из медового дерева", "Honeywood Slab"),
    ("block.arcanum.honey_leaves", "Медовая листва", "Honey Leaves"),
    ("block.arcanum.honeywood_sapling", "Саженец медового дерева", "Honeywood Sapling"),
    ("block.arcanum.potted_honeywood_sapling", "Саженец медового дерева в горшке", "Potted Honeywood Sapling"),
    ("block.arcanum.amber_cluster", "Натёк янтаря", "Amber Drip"),
    ("block.arcanum.amber_block", "Блок янтаря", "Block of Amber"),
    ("block.arcanum.honey_bell", "Медовый колокольчик", "Honey Bell"),
    ("block.arcanum.potted_honey_bell", "Медовый колокольчик в горшке", "Potted Honey Bell"),
]


def lang(names):
    """Вставляет строки после «Мха Изнанки», не переписывая файл целиком."""
    for code, col in (("ru_ru", 1), ("en_us", 2)):
        f = ASSETS / "lang" / f"{code}.json"
        text = f.read_text(encoding="utf-8")
        have = json.loads(text)
        anchor = '  "block.arcanum.underside_moss": '
        i = text.index(anchor)
        j = text.index("\n", i) + 1
        add = "".join(f'  {json.dumps(row[0])}: {json.dumps(row[col], ensure_ascii=False)},\n' for row in names if row[0] not in have)
        f.write_text(text[:j] + add + text[j:], encoding="utf-8", newline="\n")


CREATURES = [{"type": "arcanum:honey_bruin", "maxCount": 2, "minCount": 1, "weight": 8}]  # п. 4.102: медовик — хозяин леса


def main():
    blocks()
    loots()
    recipes()
    tags()
    features()
    biome(CREATURES)
    lang(NAMES)
    print("GenHoney: блоки, деревья, лужи, колокольчики, биом honey_forest")


if __name__ == "__main__":
    main()
