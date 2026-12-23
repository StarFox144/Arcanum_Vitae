"""Набор Звёздного серебра (п. 4.109): рецепты рунного верстака, запись журнала, теги, переводы и абзац книги-гайда.
Модели, текстуры и значки — GenArt (starsilver_armor), GenGeo; инструменты — GenPixelGear. Запуск из корня мода: python tools/GenStarsilver.py
(повторный запуск ничего не меняет)."""
import json
import pathlib

ROOT = pathlib.Path("src/main/resources")
DATA, ASSETS = ROOT / "data", ROOT / "assets" / "arcanum"
RESEARCH = "arcanum:artifacts/starsilver_gear"

TOOLS = {  # предмет: (узор, кристаллы)
    "sword": (["S", "S", "R"], {"arcanum:lux": 1, "arcanum:telum": 1}),
    "pickaxe": (["SSS", " R ", " R "], {"arcanum:lux": 1, "arcanum:terra": 1}),
    "axe": (["SS", "SR", " R"], {"arcanum:lux": 1, "arcanum:herba": 1}),
    "shovel": (["S", "R", "R"], {"arcanum:lux": 1, "arcanum:terra": 1}),
}
ARMOR = {
    "helmet": ["SSS", "S S"],
    "chestplate": ["S S", "SSS", "SSS"],
    "leggings": ["SSS", "S S", "S S"],
    "boots": ["S S", "S S"],
}
TAGS = {"swords": ["sword"], "pickaxes": ["pickaxe"], "axes": ["axe"], "shovels": ["shovel"], "head_armor": ["helmet"],
        "chest_armor": ["chestplate"], "leg_armor": ["leggings"], "foot_armor": ["boots"]}


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def recipes():
    key_s = {"S": {"item": "arcanum:starsilver_ingot"}}
    for kind, (pattern, crystals) in TOOLS.items():
        write(DATA / "arcanum" / "recipe" / "runic" / f"starsilver_{kind}.json", {
            "type": "arcanum:runic", "research": RESEARCH, "ether": 15, "crystals": crystals, "pattern": pattern,
            "key": {**key_s, "R": {"tag": "c:rods/wooden"}}, "result": {"id": f"arcanum:starsilver_{kind}"}})
    for kind, pattern in ARMOR.items():
        write(DATA / "arcanum" / "recipe" / "runic" / f"starsilver_{kind}.json", {
            "type": "arcanum:runic", "research": RESEARCH, "ether": 20, "crystals": {"arcanum:lux": 1, "arcanum:tutela": 1},
            "pattern": pattern, "key": key_s, "result": {"id": f"arcanum:starsilver_{kind}"}})


def research():
    pages = ["arcanum:artifacts/starsilver_gear/1"] + [{"recipe": f"arcanum:runic/starsilver_{k}"} for k in TOOLS] \
        + ["arcanum:artifacts/starsilver_gear/2"] + [{"recipe": f"arcanum:runic/starsilver_{k}"} for k in ARMOR]
    write(DATA / "arcanum" / "arcanum" / "research" / "artifacts" / "starsilver_gear.json", {
        "tab": "arcanum:artifacts", "position": [6, 8], "icon": {"item": "arcanum:starsilver_sword"},
        "parents": ["arcanum:alchemy/starsilver", "arcanum:artifacts/runic_workbench"],
        "stages": [{"requirements": [{"type": "craft", "item": "arcanum:starsilver_ingot"}], "pages": pages}]})


def tags():
    for tag, kinds in TAGS.items():
        path = DATA / "minecraft" / "tags" / "item" / f"{tag}.json"
        d = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"replace": False, "values": []}
        for k in kinds:
            v = f"arcanum:starsilver_{k}"
            if v not in d["values"]:
                d["values"].append(v)
        path.write_text(json.dumps(d, ensure_ascii=False).replace('{"replace"', '{ "replace"').replace(']}', '] }') + "\n",
                        encoding="utf-8", newline="\n")


NAMES = {
    "ru_ru": {
        "item.arcanum.starsilver_sword": "Меч из Звёздного серебра",
        "item.arcanum.starsilver_pickaxe": "Кирка из Звёздного серебра",
        "item.arcanum.starsilver_axe": "Топор из Звёздного серебра",
        "item.arcanum.starsilver_shovel": "Лопата из Звёздного серебра",
        "item.arcanum.starsilver_helmet": "Шлем из Звёздного серебра",
        "item.arcanum.starsilver_chestplate": "Кираса из Звёздного серебра",
        "item.arcanum.starsilver_leggings": "Поножи из Звёздного серебра",
        "item.arcanum.starsilver_boots": "Сапоги из Звёздного серебра",
        "tooltip.arcanum.starsilver_sword": "Нежить и порченые: +50% урона · ночью ещё +1",
        "tooltip.arcanum.starsilver_tool": "Ночью копает на 30% быстрее",
        "tooltip.arcanum.starsilver_armor": "Ночью шаг быстрее: +4% за каждую часть",
        "tooltip.arcanum.starsilver_helmet": "Ночью — ночное зрение",
        "research.arcanum.artifacts.starsilver_gear": "Снаряжение из Звёздного серебра",
        "research.arcanum.artifacts.starsilver_gear.desc": "Металл, который светлеет ночью.",
        "journal.arcanum.artifacts.starsilver_gear.1": "Звёздное серебро крепче железа, но мягче алмаза: инструменты держат 750 ударов, копают быстрее железных (7.0) и добывают алмазы, но не обсидиан. Серебро помнит звёзды — ночью инструменты копают на треть быстрее. Меч бьёт нежить и порченых в полтора раза сильнее, а ночью — ещё на единицу. В Изнанке ночь вечная.",
        "journal.arcanum.artifacts.starsilver_gear.2": "Латы — между железными и алмазными (защита 16, прочность 1), чары ложатся на них легко. Ночью каждая часть ускоряет шаг на 4%, а под шлемом глаза видят в темноте. Днём серебро просто хорошая броня.",
    },
    "en_us": {
        "item.arcanum.starsilver_sword": "Starsilver Sword",
        "item.arcanum.starsilver_pickaxe": "Starsilver Pickaxe",
        "item.arcanum.starsilver_axe": "Starsilver Axe",
        "item.arcanum.starsilver_shovel": "Starsilver Shovel",
        "item.arcanum.starsilver_helmet": "Starsilver Helmet",
        "item.arcanum.starsilver_chestplate": "Starsilver Chestplate",
        "item.arcanum.starsilver_leggings": "Starsilver Leggings",
        "item.arcanum.starsilver_boots": "Starsilver Boots",
        "tooltip.arcanum.starsilver_sword": "Undead and corrupted: +50% damage · +1 more at night",
        "tooltip.arcanum.starsilver_tool": "Digs 30% faster at night",
        "tooltip.arcanum.starsilver_armor": "Faster steps at night: +4% per piece",
        "tooltip.arcanum.starsilver_helmet": "Night vision at night",
        "research.arcanum.artifacts.starsilver_gear": "Starsilver Gear",
        "research.arcanum.artifacts.starsilver_gear.desc": "A metal that brightens at night.",
        "journal.arcanum.artifacts.starsilver_gear.1": "Starsilver is tougher than iron but softer than diamond: its tools last 750 uses, dig faster than iron (7.0) and mine diamond, though not obsidian. The silver remembers the stars — at night its tools dig a third faster. The sword strikes the undead and the corrupted half again as hard, and one point harder at night. In the Underside the night never ends.",
        "journal.arcanum.artifacts.starsilver_gear.2": "The armor sits between iron and diamond (16 armor, toughness 1) and takes enchantments easily. At night each piece quickens your step by 4%, and under the helmet your eyes see in the dark. By day the silver is simply good armor.",
    },
}


def lang():
    for code, names in NAMES.items():
        path = ASSETS / "lang" / f"{code}.json"
        text = path.read_text(encoding="utf-8")
        lines = text.split("\n")
        pos = next(i for i, l in enumerate(lines) if l.startswith('  "journal.arcanum.artifacts.ether_steel_gear.3":'))
        for k, v in names.items():
            line = f'  "{k}": {json.dumps(v, ensure_ascii=False)},'
            idx = next((i for i, l in enumerate(lines) if l.startswith(f'  "{k}":')), None)
            if idx is not None:
                lines[idx] = line if lines[idx].rstrip().endswith(",") else line[:-1]
                continue
            pos += 1
            lines.insert(pos, line)
        path.write_text("\n".join(lines), encoding="utf-8", newline="\n")
        json.loads(path.read_text(encoding="utf-8"))


GUIDE = {
    "ru_ru": ("**Звёздное серебро** — снаряжение второй ступени",
              "**Звёздное серебро** — снаряжение второй ступени, между железом и алмазом: инструменты и латы на рунном верстаке. Ночью серебро сильнее: инструменты копают на треть быстрее, каждая часть лат ускоряет шаг, шлем даёт ночное зрение; меч бьёт нежить и порченых в полтора раза сильнее. В Изнанке ночь вечная."),
    "en_us": ("**Starsilver** — second-tier gear",
              "**Starsilver** — second-tier gear between iron and diamond: tools and armor on the runic workbench. At night the silver grows stronger: its tools dig a third faster, each armor piece quickens your step, the helmet grants night vision; the sword hits the undead and the corrupted half again as hard. In the Underside the night never ends."),
}
GUIDE_ITEMS = {"items": [f"arcanum:starsilver_{k}" for k in ("sword", "pickaxe", "axe", "shovel", "helmet", "chestplate")]}


def guide():
    for code, (mark, text) in GUIDE.items():
        path = ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = next(c for c in d["chapters"] if c["id"] == "gear")
        content = ch["content"]
        idx = next((i for i, x in enumerate(content) if isinstance(x, str) and x.startswith(mark)), None)
        if idx is not None:
            content[idx] = text
        else:
            content[0:0] = [GUIDE_ITEMS, text]
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    recipes()
    research()
    tags()
    lang()
    guide()
    print("starsilver: ok")
