"""Башня мага и торговля (п. 4.123): блоки башни, добыча, рецепты, структура, товары и поручения арканиста, товары алхимика,
записи журнала, переводы, глава гайда. Модели и текстуры — GenArt (arcane_shingles, mage_lamp, tower_heart) + voxel_only.py.
Запуск из корня мода: python tools/GenTower.py (повторный запуск ничего не дублирует)."""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTowerText as T  # noqa: E402

ROOT = pathlib.Path("src/main/resources")
DATA, ASSETS = ROOT / "data", ROOT / "assets" / "arcanum"
NS = "arcanum"


def rl(n):
    return n if ":" in n else f"{NS}:{n}"


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def tag(path, *values):
    """Дописать значения в тег (создать, если нет)."""
    p = DATA / f"{path}.json"
    d = json.loads(p.read_text(encoding="utf-8")) if p.exists() else {"values": []}
    for v in values:
        if v not in d["values"]:
            d["values"].append(v)
    write(p, d)


# ---------- блоки ----------

def blocks():
    st, mb, mi = ASSETS / "blockstates", ASSETS / "models" / "block", ASSETS / "models" / "item"
    tex = {k: "arcanum:block/arcane_shingles" for k in ("bottom", "top", "side")}
    write(mb / "arcane_shingles.json", {"parent": "minecraft:block/cube_all", "textures": {"all": "arcanum:block/arcane_shingles"}})
    write(st / "arcane_shingles.json", {"variants": {"": {"model": "arcanum:block/arcane_shingles"}}})
    for suffix, parent in (("", "stairs"), ("_inner", "inner_stairs"), ("_outer", "outer_stairs")):
        write(mb / f"arcane_shingle_stairs{suffix}.json", {"parent": f"minecraft:block/{parent}", "textures": tex})
    src = json.loads((st / "veilwood_stairs.json").read_text(encoding="utf-8"))
    write(st / "arcane_shingle_stairs.json", json.loads(json.dumps(src).replace("veilwood_stairs", "arcane_shingle_stairs")))
    write(mb / "arcane_shingle_slab.json", {"parent": "minecraft:block/slab", "textures": tex})
    write(mb / "arcane_shingle_slab_top.json", {"parent": "minecraft:block/slab_top", "textures": tex})
    write(st / "arcane_shingle_slab.json", {"variants": {"type=bottom": {"model": "arcanum:block/arcane_shingle_slab"},
                                                         "type=top": {"model": "arcanum:block/arcane_shingle_slab_top"},
                                                         "type=double": {"model": "arcanum:block/arcane_shingles"}}})
    write(st / "mage_lamp.json", {"variants": {f"hanging={h},lit={l}": {"model": "arcanum:block/mage_lamp" + ("_hanging" if h == "true" else "") + ("_lit" if l == "true" else "")}
                                               for h in ("false", "true") for l in ("false", "true")}})
    write(st / "tower_heart.json", {"variants": {"lit=false": {"model": "arcanum:block/tower_heart"}, "lit=true": {"model": "arcanum:block/tower_heart_lit"}}})
    for name, model in (("arcane_shingles", "arcane_shingles"), ("arcane_shingle_stairs", "arcane_shingle_stairs"), ("arcane_shingle_slab", "arcane_shingle_slab"),
                        ("mage_lamp", "mage_lamp_lit"), ("tower_heart", "tower_heart_lit")):
        item = {"parent": f"arcanum:block/{model}"}
        # лампа и сердце ниже блока: в окне крупнее и по центру гнезда
        view = {"mage_lamp": (1.02, 2.0), "tower_heart": (0.8, 2.4)}.get(name)
        if view:
            item["display"] = {"gui": {"rotation": [30, 225, 0], "translation": [0, view[1], 0], "scale": [view[0]] * 3}}
        write(mi / f"{name}.json", item)


def self_drop(name):
    write(DATA / NS / "loot_table" / "blocks" / f"{name}.json", {"type": "minecraft:block", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": rl(name)}], "conditions": [{"condition": "minecraft:survives_explosion"}]}]})


def block_data():
    for n in ("arcane_shingles", "arcane_shingle_stairs", "mage_lamp", "tower_heart"):
        self_drop(n)
    write(DATA / NS / "loot_table" / "blocks" / "arcane_shingle_slab.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [
        {"type": "minecraft:item", "name": "arcanum:arcane_shingle_slab", "functions": [
            {"function": "minecraft:set_count", "count": 2, "add": False, "conditions": [
                {"condition": "minecraft:block_state_property", "block": "arcanum:arcane_shingle_slab", "properties": {"type": "double"}}]},
            {"function": "minecraft:explosion_decay"}]}]}]})
    tag("minecraft/tags/block/mineable/pickaxe", *(rl(n) for n in ("arcane_shingles", "arcane_shingle_stairs", "arcane_shingle_slab", "mage_lamp", "tower_heart")))
    for kind in ("block", "item"):
        tag(f"minecraft/tags/{kind}/stairs", "arcanum:arcane_shingle_stairs")
        tag(f"minecraft/tags/{kind}/slabs", "arcanum:arcane_shingle_slab")
    rec = DATA / NS / "recipe"

    def shaped(name, pattern, key, count, category="building"):
        write(rec / f"{name}.json", {"type": "minecraft:crafting_shaped", "category": category, "key": key, "pattern": pattern, "result": {"count": count, "id": rl(name)}})
    shaped("arcane_shingles", ["DDD", "DSD", "DDD"], {"D": {"item": "minecraft:deepslate_tiles"}, "S": {"tag": "arcanum:shardite_shards"}}, 8)
    shaped("arcane_shingle_stairs", ["#  ", "## ", "###"], {"#": {"item": "arcanum:arcane_shingles"}}, 4)
    shaped("arcane_shingle_slab", ["###"], {"#": {"item": "arcanum:arcane_shingles"}}, 6)
    shaped("mage_lamp", [" C ", "GSG", " C "], {"C": {"item": "minecraft:copper_ingot"}, "G": {"item": "minecraft:glass_pane"}, "S": {"item": "minecraft:glowstone_dust"}}, 2, "misc")
    for result, count in (("arcane_shingle_stairs", 1), ("arcane_shingle_slab", 2)):
        write(rec / f"{result}_from_arcane_shingles_stonecutting.json", {"type": "minecraft:stonecutting", "ingredient": {"item": "arcanum:arcane_shingles"},
                                                                         "result": {"count": count, "id": rl(result)}})
    write(rec / "runic" / "tower_heart.json", {
        "type": "arcanum:runic", "research": "arcanum:basics/mage_tower", "ether": 45, "crystals": {"arcanum:ordo": 2, "arcanum:lux": 2, "arcanum:tutela": 1},
        "pattern": ["SCS", "CAC", "BBB"], "key": {"S": {"item": "arcanum:starsilver_ingot"}, "C": {"tag": "arcanum:shardite_shards"}, "A": {"item": "minecraft:amethyst_block"},
                                                  "B": {"item": "minecraft:polished_deepslate"}}, "result": {"id": "arcanum:tower_heart"}})


# ---------- структура и добыча ----------

def entry(item, weight, lo=1, hi=1, extra=()):
    e = {"type": "minecraft:item", "name": rl(item), "weight": weight}
    fn = list(extra)
    if hi > 1:
        fn.insert(0, {"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": lo, "max": hi}})
    if fn:
        e["functions"] = fn
    return e


def pool(lo, hi, *entries):
    return {"rolls": lo if lo == hi else {"type": "minecraft:uniform", "min": lo, "max": hi}, "entries": list(entries)}


SHARDS = ("ignis", "aqua", "terra", "ventus", "ordo", "chaos")


def structure():
    wg = DATA / NS / "worldgen"
    write(wg / "structure" / "mage_tower.json", {"type": "arcanum:mage_tower", "biomes": "#arcanum:has_mage_tower", "step": "top_layer_modification",
                                                 "terrain_adaptation": "none", "spawn_overrides": {}})
    write(wg / "structure_set" / "mage_towers.json", {"structures": [{"structure": "arcanum:mage_tower", "weight": 1}],
                                                      "placement": {"type": "minecraft:random_spread", "spacing": 36, "separation": 14, "salt": 41230001}})
    write(DATA / NS / "tags" / "worldgen" / "biome" / "has_mage_tower.json", {"values": [
        "minecraft:plains", "minecraft:sunflower_plains", "minecraft:meadow", "minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
        "minecraft:old_growth_birch_forest", "minecraft:cherry_grove", "minecraft:taiga", "minecraft:old_growth_pine_taiga",
        "minecraft:old_growth_spruce_taiga", "minecraft:savanna", "minecraft:desert", "minecraft:snowy_plains", "minecraft:snowy_taiga", "arcanum:honey_forest"]})
    write(DATA / NS / "tags" / "worldgen" / "structure" / "on_mage_tower_maps.json", {"values": ["arcanum:mage_tower"]})
    chest = DATA / NS / "loot_table" / "chests"
    write(chest / "mage_tower.json", {"type": "minecraft:chest", "pools": [
        pool(2, 3, *(entry(f"{s}_shard", 1, 1, 2) for s in SHARDS)),
        pool(3, 6, entry("parchment", 12, 2, 5), entry("insight_dust", 8, 1, 2), entry("minecraft:book", 8, 1, 3), entry("minecraft:ink_sac", 6, 1, 3),
             entry("minecraft:amethyst_shard", 8, 2, 5), entry("minecraft:glowstone_dust", 8, 2, 6), entry("quicksilver", 6, 1, 2), entry("salt", 6, 2, 5),
             entry("minecraft:gold_ingot", 5, 1, 3), entry("minecraft:candle", 5, 1, 3), entry("star_fragment", 2), entry("minecraft:experience_bottle", 4, 1, 3)),
        pool(0, 1, entry("journal_scraps", 3), entry("star_chart", 1))]})
    write(chest / "mage_tower_heart.json", {"type": "minecraft:chest", "pools": [
        pool(6, 6, *(entry(f"{s}_shard", 1) for s in SHARDS)),
        pool(1, 1, entry("star_chart", 1)),
        pool(3, 5, entry("starsilver_ingot", 8, 1, 3), entry("star_fragment", 8, 1, 2), entry("insight_dust", 8, 2, 4), entry("minecraft:diamond", 4, 1, 2),
             entry("minecraft:book", 5, 1, 1, [{"function": "minecraft:enchant_with_levels", "levels": {"type": "minecraft:uniform", "min": 15, "max": 25}}]),
             entry("minecraft:golden_apple", 3))]})


# ---------- поручения, добыча, рецепты существ ----------

def errands():
    for name, (kind, target, count, renown, research, weight, rewards, observation, theory) in T.ERRANDS.items():
        d = {"kind": kind, "target": "#" + rl(target[1:]) if target[0] == "#" else rl(target), "count": count, "weight": weight}
        if renown:
            d["renown"] = renown
        if research:
            d["research"] = rl(research)
        d["rewards"] = [{"id": rl(i), "count": n} for i, n in rewards]
        if observation:
            d["observation"] = observation
        if theory:
            d["theory"] = theory
        write(DATA / NS / NS / "errand" / f"{name}.json", d)


def creatures():
    loot = DATA / NS / "loot_table" / "entities"
    looting = {"function": "minecraft:enchanted_count_increase", "enchantment": "minecraft:looting", "count": {"type": "minecraft:uniform", "min": 0, "max": 1}}
    by_player = {"condition": "minecraft:killed_by_player"}
    write(loot / "living_tome.json", {"type": "minecraft:entity", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:living_page", "functions": [
            {"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": 1, "max": 2}}, looting]}]},
        {"rolls": 1, "entries": [entry("minecraft:book", 6), entry("minecraft:ink_sac", 6, 1, 2), entry("insight_dust", 2), entry("journal_scraps", 1)],
         "conditions": [by_player, {"condition": "minecraft:random_chance", "chance": 0.4}]}]})
    write(DATA / NS / "recipe" / "journal_scraps_from_pages.json", {
        "type": "minecraft:crafting_shapeless", "category": "misc", "group": "journal_scraps",
        "ingredients": [{"item": "arcanum:living_page"}, {"item": "arcanum:living_page"}, {"item": "minecraft:ink_sac"}, {"item": "minecraft:feather"}],
        "result": {"id": "arcanum:journal_scraps", "count": 1}})
    p = DATA / NS / NS / "essences" / "entities" / "arcanum.json"
    text = p.read_text(encoding="utf-8")
    for line in ('{ "target": "arcanum:living_tome", "essences": {"arcanum:mens": 3, "arcanum:magia": 2, "arcanum:motus": 1} }',
                 '{ "target": "arcanum:wandering_arcanist", "essences": {"arcanum:homo": 3, "arcanum:magia": 2, "arcanum:iter": 2} }'):
        if line.split('"')[3] not in text:
            i = text.rindex("}", 0, text.rindex("]")) + 1
            text = text[:i] + ",\n    " + line + text[i:]
    json.loads(text)
    p.write_text(text, encoding="utf-8", newline="\n")
    for name in ("living_tome", "wandering_arcanist"):
        write(ASSETS / "models" / "item" / f"{name}_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})
    write(ASSETS / "models" / "item" / "living_page.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/living_page"}})


# ---------- журнал, языки, гайд ----------

def research():
    for name, r in T.RESEARCH.items():
        write(DATA / NS / NS / "research" / f"{name}.json", r)


def lang():
    for code, table in (("ru_ru", T.RU), ("en_us", T.EN)):
        path = ASSETS / "lang" / f"{code}.json"
        lines = path.read_text(encoding="utf-8").rstrip().split("\n")
        assert lines[-1].strip() == "}"
        where = {l.split('"')[1]: i for i, l in enumerate(lines) if l.strip().startswith('"')}
        fresh = []
        for k, v in table.items():
            text = f"  {json.dumps(k)}: {json.dumps(v, ensure_ascii=False)}"
            if k in where:
                lines[where[k]] = text + ("," if lines[where[k]].rstrip().endswith(",") else "")
            else:
                fresh.append(text)
        if fresh:
            last = len(lines) - 2
            while not lines[last].strip():
                last -= 1
            if not lines[last].rstrip().endswith(","):
                lines[last] = lines[last].rstrip() + ","
            lines[last + 1:] = ["", ",\n".join(fresh), "}"]
        path.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
        json.loads(path.read_text(encoding="utf-8"))


def guide():
    for code, chapter in T.GUIDE.items():
        path = ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "familiars") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    blocks()
    block_data()
    structure()
    errands()
    creatures()
    research()
    lang()
    guide()
    print("tower 4.123: ok")
