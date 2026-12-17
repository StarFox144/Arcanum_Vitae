"""Новые руды и материалы (п. 4.108): люминит, призматит, пепельное железо (Изнанка), грозовой кварц (горы),
скверностекло (Пустошь Скверны), янтарь (медовый лес). Пишет состояния, модели, добычу, рецепты, теги, жилу
грозового кварца с модификатором биомов, эссенции, исследования и строки языков. Жилы руд Изнанки — в GenUnderside
(ore(...)), текстуры — GenArt.new_ores(). Запуск из корня мода: python tools/GenOres.py
"""
import json
import GenUnderside as U
import GenHoney as H
from GenUnderside import ASSETS, DATA, NS, write, rl, model, blockstate, cube_all, loot, drop_self, recipe, shaped, tag

ORES = ("luminite_ore", "prismatite_ore", "ash_iron_ore", "storm_quartz_ore")
STORAGE = ("luminite_block", "prismatite_block", "ash_iron_block", "storm_quartz_block", "blightglass_block")
ITEMS = ("luminite", "prismatite", "raw_ash_iron", "ash_iron_ingot", "storm_quartz", "blightglass_shard", "amber")
GEMS = ("luminite", "prismatite", "storm_quartz", "amber", "blightglass_shard")

SILK = {"condition": "minecraft:match_tool", "predicate": {"predicates": {"minecraft:enchantments": [
    {"enchantments": "minecraft:silk_touch", "levels": {"min": 1}}]}}}
NO_SILK = {"condition": "minecraft:inverted", "term": SILK}


def count(lo, hi):
    return {"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": lo, "max": hi}, "add": False}


FORTUNE = {"function": "minecraft:apply_bonus", "enchantment": "minecraft:fortune", "formula": "minecraft:ore_drops"}
DECAY = {"function": "minecraft:explosion_decay"}


def ore_loot(block, drop, lo, hi, extra=()):
    """Шёлковое касание — сам блок; иначе — drop (lo…hi, удача по ванильной формуле руд)."""
    loot(block, [{"rolls": 1, "entries": [{"type": "minecraft:alternatives", "children": [
        {"type": "minecraft:item", "name": rl(block), "conditions": [SILK]},
        {"type": "minecraft:item", "name": rl(drop), "functions": [count(lo, hi), FORTUNE, DECAY]}]}]}] + list(extra))


# ---------- блоки ----------

# Друза скверностекла: призмы-коробки с наклоном 22,5° (спрайты крестом сверху читались бы буквой «X»). Толстая
# средняя призма и четыре короче вплотную к ней: тонкие и далеко разведённые читались паучьими лапами (п. 4.108)
SHARDS = [
    # от, до, (ось, угол, начало поворота)
    ((6.0, 0, 6.0), (10.0, 9, 10.0), None),
    ((6.8, 9, 6.8), (9.2, 11.5, 9.2), None),
    ((3.4, 0, 6.6), (6.4, 6, 9.6), ("z", 22.5, (4.9, 0, 8.1))),
    ((4.0, 6, 7.2), (5.8, 7.6, 9.0), ("z", 22.5, (4.9, 0, 8.1))),
    ((9.6, 0, 6.0), (12.4, 5, 8.8), ("z", -22.5, (11.0, 0, 7.4))),
    ((10.2, 5, 6.6), (11.8, 6.4, 8.2), ("z", -22.5, (11.0, 0, 7.4))),
    ((6.4, 0, 9.6), (9.0, 4.5, 12.2), ("x", 22.5, (7.7, 0, 10.9))),
    ((7.0, 4.5, 10.2), (8.4, 5.8, 11.6), ("x", 22.5, (7.7, 0, 10.9))),
    ((7.6, 0, 3.8), (10.0, 5.5, 6.2), ("x", -22.5, (8.8, 0, 5.0))),
    ((8.2, 5.5, 4.4), (9.4, 6.8, 5.6), ("x", -22.5, (8.8, 0, 5.0))),
]


def blightglass_cluster():
    els = []
    for (a, b, rot) in SHARDS:
        el = {"from": list(a), "to": list(b), "faces": {f: {"texture": "#crystal"} for f in
                                                       ("north", "south", "east", "west", "up", "down")}}
        if rot:
            el["rotation"] = {"origin": list(rot[2]), "axis": rot[0], "angle": rot[1]}
        els.append(el)
    model("blightglass_cluster", {"parent": "minecraft:block/block", "render_type": "minecraft:translucent", "ambientocclusion": False,
                                  "textures": {"crystal": f"{NS}:block/blightglass", "particle": f"{NS}:block/blightglass"},
                                  "elements": els})
    rot = {"up": {}, "down": {"x": 180}, "north": {"x": 90}, "south": {"x": 90, "y": 180}, "east": {"x": 90, "y": 90},
           "west": {"x": 90, "y": 270}}
    variants = {}
    for facing, r in rot.items():
        for wl in ("false", "true"):
            variants[f"facing={facing},waterlogged={wl}"] = dict({"model": f"{NS}:block/blightglass_cluster"}, **r)
    blockstate("blightglass_cluster", variants)
    U.item_flat("blightglass_cluster", "blightglass_cluster")


def blocks():
    for b in ORES + STORAGE:
        cube_all(b)
    blightglass_cluster()
    for i in ITEMS:
        model(i, {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{i}"}}, "item")


# ---------- добыча ----------

def loots():
    ore_loot("luminite_ore", "luminite", 1, 2)
    ore_loot("prismatite_ore", "prismatite", 1, 1)
    ore_loot("ash_iron_ore", "raw_ash_iron", 1, 1)
    # грозовой кварц: в грозу — ещё 1–2 кристалла сверху
    ore_loot("storm_quartz_ore", "storm_quartz", 1, 2, [
        {"rolls": 1, "conditions": [{"condition": "minecraft:weather_check", "thundering": True}, NO_SILK],
         "entries": [{"type": "minecraft:item", "name": rl("storm_quartz"), "functions": [count(1, 2), DECAY]}]}])
    ore_loot("blightglass_cluster", "blightglass_shard", 2, 4)
    ore_loot("amber_cluster", "amber", 1, 3)
    for b in STORAGE:
        drop_self(b)


# ---------- рецепты ----------

def shapeless(name, ingredient, result, count_, category="misc"):
    recipe(name, {"type": "minecraft:crafting_shapeless", "category": category,
                  "ingredients": [{"item": rl(ingredient)}], "result": {"count": count_, "id": rl(result)}})


def cooking(name, kind, ingredient, result, xp, time):
    recipe(name, {"type": f"minecraft:{kind}", "category": "misc", "cookingtime": time, "experience": xp,
                  "ingredient": {"item": rl(ingredient)}, "result": {"id": rl(result)}})


def recipes():
    for gem, block in (("luminite", "luminite_block"), ("prismatite", "prismatite_block"), ("storm_quartz", "storm_quartz_block"),
                       ("blightglass_shard", "blightglass_block"), ("amber", "amber_block")):
        shaped(block, ["##", "##"], {"#": gem}, block, 1)
        shapeless(f"{gem}_from_{block}", block, gem, 4)
    shaped("ash_iron_block", ["###", "###", "###"], {"#": "ash_iron_ingot"}, "ash_iron_block", 1)
    shapeless("ash_iron_ingot_from_ash_iron_block", "ash_iron_block", "ash_iron_ingot", 9)
    for src in ("raw_ash_iron", "ash_iron_ore"):
        cooking(f"ash_iron_ingot_from_smelting_{src}", "smelting", src, "ash_iron_ingot", 0.9, 200)
        cooking(f"ash_iron_ingot_from_blasting_{src}", "blasting", src, "ash_iron_ingot", 0.9, 100)


# ---------- теги ----------

def tags():
    a = lambda *n: [rl(x) for x in n]
    tag("minecraft/tags/block/mineable/pickaxe.json", a(*ORES, *STORAGE, "blightglass_cluster"))
    tag("minecraft/tags/block/needs_iron_tool.json", a(*ORES, "ash_iron_block"))
    tag("minecraft/tags/block/beacon_base_blocks.json", a("ash_iron_block"))
    tag("minecraft/tags/item/beacon_payment_items.json", a("ash_iron_ingot"))
    for kind in ("block", "item"):
        tag(f"c/tags/{kind}/ores.json", a(*ORES))
        for o in ORES:
            tag(f"c/tags/{kind}/ores/{o[:-4]}.json", a(o))
        tag(f"c/tags/{kind}/storage_blocks.json", a(*STORAGE))
        for b in STORAGE:
            tag(f"c/tags/{kind}/storage_blocks/{b[:-6]}.json", a(b))
    tag("c/tags/item/gems.json", a(*GEMS))
    for g in GEMS:
        tag(f"c/tags/item/gems/{g.replace('_shard', '')}.json", a(g))
    tag("c/tags/item/ingots.json", a("ash_iron_ingot"))
    tag("c/tags/item/ingots/ash_iron.json", a("ash_iron_ingot"))
    tag("c/tags/item/raw_materials.json", a("raw_ash_iron"))
    tag("c/tags/item/raw_materials/ash_iron.json", a("raw_ash_iron"))


# ---------- жила грозового кварца: горы обычного мира ----------

def storm_quartz_vein():
    write(DATA / NS / "worldgen" / "configured_feature" / "ore_storm_quartz.json", {"type": "minecraft:ore", "config": {
        "size": 5, "discard_chance_on_air_exposure": 0.0, "targets": [
            {"target": {"predicate_type": "minecraft:tag_match", "tag": "minecraft:stone_ore_replaceables"},
             "state": {"Name": rl("storm_quartz_ore")}}]}})
    write(DATA / NS / "worldgen" / "placed_feature" / "ore_storm_quartz.json", {"feature": rl("ore_storm_quartz"), "placement": [
        # от рельефа вниз на 2…32 блока (два сдвига: у random_offset предел ±16): жила лежит под любой горой
        # на любой высоте. Замер 2026-12-17: по абсолютной высоте (72…256, потом треугольник 48…256) — 1,5 блока
        # на горный чанк, почти все попытки уходили в воздух над низкими лугами
        {"type": "minecraft:count", "count": 4}, {"type": "minecraft:in_square"},
        {"type": "minecraft:heightmap", "heightmap": "OCEAN_FLOOR_WG"},
        {"type": "minecraft:random_offset", "xz_spread": 0, "y_spread": {"type": "minecraft:uniform", "min_inclusive": -16,
                                                                          "max_inclusive": -2}},
        {"type": "minecraft:random_offset", "xz_spread": 0, "y_spread": {"type": "minecraft:uniform", "min_inclusive": -16,
                                                                          "max_inclusive": 0}},
        {"type": "minecraft:biome"}]})
    write(DATA / NS / "neoforge" / "biome_modifier" / "ore_storm_quartz.json",
          {"type": "neoforge:add_features", "biomes": "#minecraft:is_mountain", "features": rl("ore_storm_quartz"),
           "step": "underground_ores"})


# ---------- эссенции ----------

ESSENCES = {
    "luminite": {"lux": 3, "vitrum": 1},
    "luminite_ore": {"saxum": 1, "lux": 2},
    "prismatite": {"vitrum": 3, "lux": 1, "ordo": 1},
    "prismatite_ore": {"saxum": 1, "vitrum": 2},
    "raw_ash_iron": {"metallum": 2, "cinis": 1},
    "ash_iron_ingot": {"metallum": 3, "cinis": 1, "ignis": 1},
    "ash_iron_ore": {"saxum": 1, "metallum": 1, "cinis": 1},
    "storm_quartz": {"tempestas": 3, "vitrum": 1, "potentia": 1},
    "storm_quartz_ore": {"saxum": 1, "tempestas": 2},
    "blightglass_shard": {"corruptio": 2, "vitrum": 2, "umbra": 1},
    "blightglass_cluster": {"corruptio": 3, "vitrum": 3},
    "amber": {"tempus": 2, "herba": 1, "vitrum": 1},
}


def essences():
    f = DATA / NS / NS / "essences" / "items" / "arcanum.json"
    d = json.loads(f.read_text(encoding="utf-8"))
    have = {e["target"] for e in d["entries"]}
    for item, ess in ESSENCES.items():
        if rl(item) not in have:
            d["entries"].append({"target": rl(item), "essences": {rl(k): v for k, v in ess.items()}})
    write(f, d)


# ---------- исследования ----------

RESEARCH = [
    # вкладка/имя, позиция, значок, родители, предмет-условие, число страниц
    ("underside/underside_ores", (11, 10), "luminite", ["arcanum:underside/underside"], "luminite", 2),
    ("alchemy/storm_quartz", (9, 5), "storm_quartz", ["arcanum:alchemy/star_ore"], "storm_quartz", 2),
    ("forbidden/blightglass", (1, 3), "blightglass_shard", ["arcanum:forbidden/forbidden_knowledge", "arcanum:basics/blight"],
     "blightglass_shard", 2),
    ("basics/amber", (0, 8), "amber", ["arcanum:basics/far_beasts"], "amber", 1),
]


def research():
    for (rid, pos, icon, parents, req, pages) in RESEARCH:
        write(DATA / NS / NS / "research" / f"{rid}.json", {
            "tab": f"arcanum:{rid.split('/')[0]}", "position": list(pos), "icon": {"item": rl(icon)}, "parents": parents,
            "stages": [{"requirements": [{"type": "item", "item": rl(req), "amount": 1}],
                        "pages": [f"arcanum:{rid}/{i}" for i in range(1, pages + 1)]}]})


# ---------- строки ----------

NAMES = [
    ("block.arcanum.luminite_ore", "Люминитовая руда", "Luminite Ore"),
    ("block.arcanum.prismatite_ore", "Призматитовая руда", "Prismatite Ore"),
    ("block.arcanum.ash_iron_ore", "Руда пепельного железа", "Ash Iron Ore"),
    ("block.arcanum.storm_quartz_ore", "Руда грозового кварца", "Storm Quartz Ore"),
    ("block.arcanum.blightglass_cluster", "Друза скверностекла", "Blightglass Cluster"),
    ("block.arcanum.luminite_block", "Блок люминита", "Block of Luminite"),
    ("block.arcanum.prismatite_block", "Блок призматита", "Block of Prismatite"),
    ("block.arcanum.ash_iron_block", "Блок пепельного железа", "Block of Ash Iron"),
    ("block.arcanum.storm_quartz_block", "Блок грозового кварца", "Block of Storm Quartz"),
    ("block.arcanum.blightglass_block", "Блок скверностекла", "Block of Blightglass"),
    ("item.arcanum.luminite", "Люминит", "Luminite"),
    ("item.arcanum.prismatite", "Призматит", "Prismatite"),
    ("item.arcanum.raw_ash_iron", "Необработанное пепельное железо", "Raw Ash Iron"),
    ("item.arcanum.ash_iron_ingot", "Слиток пепельного железа", "Ash Iron Ingot"),
    ("item.arcanum.storm_quartz", "Грозовой кварц", "Storm Quartz"),
    ("item.arcanum.blightglass_shard", "Осколок скверностекла", "Blightglass Shard"),
    ("item.arcanum.amber", "Янтарь", "Amber"),
    ("research.arcanum.underside.underside_ores", "Руды Изнанки", "Underside Ores"),
    ("research.arcanum.underside.underside_ores.desc", "Камень, что светится, переливается и тлеет.",
     "Stone that glows, shimmers and smoulders."),
    ("journal.arcanum.underside.underside_ores.1",
     "В камне Изнанки, под мхом и корнями, лежат три руды — у каждой свой край. Люминит: мятные самородки на Моховых "
     "островах, в Вуальном лесу и Студенистой топи; руда светится и сама роняет блёстки. Призматит: короткие призмы в "
     "Кристальных шпилях, розовые у основания и голубые у острия. Пепельное железо: тёмные комья с тлеющими искрами "
     "под Пепельной пустошью.",
     "Deep in Underside stone, below the moss and roots, lie three ores, each in its own region. Luminite: mint nuggets "
     "in the Moss Isles, the Veil Forest and the Jelly Mire; the ore glows and sheds sparkles on its own. Prismatite: short "
     "prisms in the Crystal Spires, pink at the base and blue at the tip. Ash iron: dark lumps with smouldering sparks "
     "beneath the Ash Waste."),
    ("journal.arcanum.underside.underside_ores.2",
     "Всем трём нужна железная кирка. Люминит и призматит выпадают кристаллами (Удача добавляет), пепельное железо — "
     "комом, который плавят в слиток в печи или плавильне. Четыре кристалла складываются в блок, девять слитков — в "
     "блок пепельного железа. Блок люминита светит ярче факела.",
     "All three need an iron pickaxe. Luminite and prismatite drop as crystals (Fortune adds more); ash iron drops as a "
     "raw lump that a furnace or blast furnace turns into an ingot. Four crystals make a block, nine ingots a block of "
     "ash iron. A block of luminite shines brighter than a torch."),
    ("research.arcanum.alchemy.storm_quartz", "Грозовой кварц", "Storm Quartz"),
    ("research.arcanum.alchemy.storm_quartz.desc", "Камень, который помнит молнию.", "A stone that remembers lightning."),
    ("journal.arcanum.alchemy.storm_quartz.1",
     "В горах — под лугами, склонами и пиками, в 2–32 блоках под поверхностью — в сером камне попадаются бело-голубые кристаллы. В грозу "
     "руда искрит (в дождь — изредка), а добытая в грозу отдаёт ещё один-два кристалла.",
     "In the mountains — under meadows, slopes and peaks, 2–32 blocks below the surface — grey stone hides white-blue crystals. In a "
     "thunderstorm the ore sparks (in rain, now and then), and mined during a thunderstorm it yields one or two extra crystals."),
    ("journal.arcanum.alchemy.storm_quartz.2",
     "Четыре кристалла складываются в блок грозового кварца — он тоже искрит, когда над миром гремит. Кварц держит "
     "заряд: в нём много Бури и немного Силы.",
     "Four crystals make a block of storm quartz, which sparks too whenever thunder rolls. The quartz holds a charge: "
     "much Tempest and a little Power."),
    ("research.arcanum.forbidden.blightglass", "Скверностекло", "Blightglass"),
    ("research.arcanum.forbidden.blightglass.desc", "Стекло, которое растёт из раны.", "Glass that grows from a wound."),
    ("journal.arcanum.forbidden.blightglass.1",
     "Там, где Скверна прорвалась и земля стала Пустошью, из почвы прорастают лиловые друзы — в среднем раз в две минуты "
     "в каждом чанке Прорыва. Очищенный чанк их больше не растит, но выросшие остаются.",
     "Where the Blight has broken through and the land has turned to Wasteland, lilac clusters sprout from the ground — "
     "about once every two minutes in each Breach chunk. A cleansed chunk grows no more, but grown ones remain."),
    ("journal.arcanum.forbidden.blightglass.2",
     "Друза курится порчей. Кто разбивает её без Шёлкового касания, с шансом в четверть ловит временное Помутнение; "
     "с друзы падает 2–4 осколка. Четыре осколка складываются в блок.",
     "A cluster smokes with taint. Breaking it without Silk Touch gives a one-in-four chance of temporary Warp; a "
     "cluster drops 2–4 shards. Four shards make a block."),
    ("research.arcanum.basics.amber", "Янтарь", "Amber"),
    ("research.arcanum.basics.amber.desc", "Застывшее время медового леса.", "The honey forest's frozen time."),
    ("journal.arcanum.basics.amber.1",
     "Натёки смолы на медовых деревьях застывают янтарём. Разбитый натёк отдаёт 1–3 янтаря (Удача добавляет, с Шёлковым "
     "касанием падает сам натёк). Четыре янтаря складываются в светящийся блок, блок разбирается обратно. В янтаре — "
     "Время и немного Травы.",
     "Resin drips on honey trees harden into amber. A broken drip yields 1–3 amber (Fortune adds more; with Silk Touch "
     "the drip itself drops). Four amber make a glowing block, and the block splits back. Amber holds Time and a little Herb."),
]


def lang():
    """Вставляет строки после «Блока янтаря», не переписывая файл целиком; уже вставленные — обновляет на месте."""
    for code, col in (("ru_ru", 1), ("en_us", 2)):
        f = ASSETS / "lang" / f"{code}.json"
        text = f.read_text(encoding="utf-8")
        have = json.loads(text)
        for row in NAMES:
            if row[0] in have and have[row[0]] != row[col]:
                old = f'  {json.dumps(row[0])}: {json.dumps(have[row[0]], ensure_ascii=False)}'
                text = text.replace(old, f'  {json.dumps(row[0])}: {json.dumps(row[col], ensure_ascii=False)}', 1)
        anchor = '  "block.arcanum.amber_block": '
        i = text.index(anchor)
        j = text.index("\n", i) + 1
        add = "".join(f'  {json.dumps(row[0])}: {json.dumps(row[col], ensure_ascii=False)},\n' for row in NAMES if row[0] not in have)
        f.write_text(text[:j] + add + text[j:], encoding="utf-8", newline="\n")


def main():
    blocks()
    loots()
    recipes()
    tags()
    storm_quartz_vein()
    essences()
    research()
    lang()
    print("GenOres: готово")


if __name__ == "__main__":
    main()
