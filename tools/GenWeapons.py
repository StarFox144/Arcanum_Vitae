"""Новое оружие из руд п. 4.108 (п. 4.111): кинжал из люминита, копьё из грозового кварца, коса из скверностекла,
молот из пепельного железа, призматитовый лук, янтарные инструменты и янтарный оберег — рецепты рунного верстака,
запись журнала, теги чар, переводы и абзац книги-гайда. Модели, текстуры и значки — GenArt (weapons_111), GenGeo,
GenIcons --weapons. Запуск из корня мода: python tools/GenWeapons.py (повторный запуск ничего не дублирует)."""
import json
import pathlib

ROOT = pathlib.Path("src/main/resources")
DATA, ASSETS = ROOT / "data", ROOT / "assets" / "arcanum"
RESEARCH = "arcanum:artifacts/ore_weapons"

STICK = {"tag": "c:rods/wooden"}
RECIPES = {  # предмет: (узор, ключ, кристаллы, эфир)
    "luminite_dagger": (["L", "R"], {"L": {"item": "arcanum:luminite"}, "R": STICK},
                        {"arcanum:lux": 1, "arcanum:telum": 1}, 12),
    "storm_quartz_spear": (["  Q", " C ", "R  "], {"Q": {"item": "arcanum:storm_quartz"}, "C": {"item": "minecraft:copper_ingot"},
                                                   "R": STICK}, {"arcanum:telum": 1, "arcanum:potentia": 1}, 18),
    "blightglass_scythe": (["BBB", "  O", "  R"], {"B": {"item": "arcanum:blightglass_shard"}, "O": {"item": "minecraft:bone"},
                                                   "R": STICK}, {"arcanum:telum": 1, "arcanum:chaos": 1}, 20),
    "ash_iron_hammer": (["III", "IRI", " R "], {"I": {"item": "arcanum:ash_iron_ingot"}, "R": STICK},
                        {"arcanum:ignis": 1, "arcanum:saxum": 1}, 20),
    "prismatite_bow": ([" PS", "G S", " PS"], {"P": {"item": "arcanum:prismatite"}, "G": {"item": "minecraft:gold_ingot"},
                                               "S": {"item": "minecraft:string"}}, {"arcanum:lux": 1, "arcanum:magia": 1}, 18),
    "amber_pickaxe": (["AAA", " R ", " R "], {"A": {"item": "arcanum:amber"}, "R": STICK}, {"arcanum:herba": 1, "arcanum:terra": 1}, 10),
    "amber_axe": (["AA", "AR", " R"], {"A": {"item": "arcanum:amber"}, "R": STICK}, {"arcanum:herba": 1, "arcanum:terra": 1}, 10),
    "amber_shovel": (["A", "R", "R"], {"A": {"item": "arcanum:amber"}, "R": STICK}, {"arcanum:herba": 1, "arcanum:terra": 1}, 10),
    "amber_charm": ([" S ", "SAS", " G "], {"S": {"item": "minecraft:string"}, "A": {"item": "arcanum:amber"},
                                           "G": {"item": "minecraft:gold_nugget"}}, {"arcanum:tutela": 1, "arcanum:motus": 1}, 12),
}
PAGES = [  # страница журнала: рецепты после неё
    ("1", ["luminite_dagger", "storm_quartz_spear"]),
    ("2", ["blightglass_scythe", "ash_iron_hammer"]),
    ("3", ["prismatite_bow"]),
    ("4", ["amber_pickaxe", "amber_axe", "amber_shovel", "amber_charm"]),
]
TAGS = {  # тег: предметы (без пространства имён — оно добавляется)
    ("minecraft", "swords"): ["luminite_dagger", "blightglass_scythe"],
    ("minecraft", "pickaxes"): ["amber_pickaxe"],
    ("minecraft", "axes"): ["amber_axe"],
    ("minecraft", "shovels"): ["amber_shovel"],
    ("minecraft", "enchantable/sharp_weapon"): ["storm_quartz_spear", "ash_iron_hammer"],
    ("minecraft", "enchantable/fire_aspect"): ["ash_iron_hammer"],
    ("minecraft", "enchantable/durability"): ["storm_quartz_spear", "ash_iron_hammer", "prismatite_bow"],
    ("minecraft", "enchantable/bow"): ["prismatite_bow"],
    ("arcanum", "accessories/neck"): ["amber_charm"],
}


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def recipes():
    for name, (pattern, key, crystals, ether) in RECIPES.items():
        used = {c for row in pattern for c in row if c != " "}
        assert used == set(key), name
        write(DATA / "arcanum" / "recipe" / "runic" / f"{name}.json", {
            "type": "arcanum:runic", "research": RESEARCH, "ether": ether, "crystals": crystals, "pattern": pattern,
            "key": key, "result": {"id": f"arcanum:{name}"}})


def research():
    pages = []
    for page, names in PAGES:
        pages.append(f"arcanum:artifacts/ore_weapons/{page}")
        pages += [{"recipe": f"arcanum:runic/{n}"} for n in names]
    write(DATA / "arcanum" / "arcanum" / "research" / "artifacts" / "ore_weapons.json", {
        "tab": "arcanum:artifacts", "position": [8, 8], "icon": {"item": "arcanum:storm_quartz_spear"},
        "parents": ["arcanum:artifacts/starsilver_gear"],
        "stages": [{"requirements": [{"type": "points", "category": "arcanum:artifacts", "kind": "theory", "amount": 4}],
                    "pages": pages}]})


def tags():
    for (ns, tag), names in TAGS.items():
        path = DATA / ns / "tags" / "item" / f"{tag}.json"
        d = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"replace": False, "values": []}
        for n in names:
            v = f"arcanum:{n}"
            if v not in d["values"]:
                d["values"].append(v)
        if ns == "arcanum":
            write(path, d)
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(d, ensure_ascii=False).replace('{"replace"', '{ "replace"').replace(']}', '] }') + "\n",
                            encoding="utf-8", newline="\n")


NAMES = {
    "ru_ru": {
        "item.arcanum.luminite_dagger": "Кинжал из люминита",
        "item.arcanum.storm_quartz_spear": "Копьё из грозового кварца",
        "item.arcanum.blightglass_scythe": "Коса из скверностекла",
        "item.arcanum.ash_iron_hammer": "Молот из пепельного железа",
        "item.arcanum.prismatite_bow": "Призматитовый лук",
        "item.arcanum.amber_pickaxe": "Янтарная кирка",
        "item.arcanum.amber_axe": "Янтарный топор",
        "item.arcanum.amber_shovel": "Янтарная лопата",
        "item.arcanum.amber_charm": "Янтарный оберег",
        "entity.arcanum.thrown_spear": "Брошенное копьё",
        "tooltip.arcanum.luminite_dagger": "Удар в спину — двойной урон · раненый светится",
        "tooltip.arcanum.storm_quartz_spear": "Зажмите ПКМ и отпустите — бросок · молния перескакивает на 3 врагов (в грозу на 6)",
        "tooltip.arcanum.blightglass_scythe": "Полный взмах задевает всех перед вами · пьёт 20% урона · насылает Слабость · копит Искажение",
        "tooltip.arcanum.ash_iron_hammer": "Зажмите ПКМ и отпустите — удар о землю волной огня · удар поджигает",
        "tooltip.arcanum.prismatite_bow": "Стрела берёт 4 эфира у посоха и бьёт стихией: огонь → лёд → гроза",
        "tooltip.arcanum.prismatite_bow.next": "Следующая стрела: %s",
        "element.arcanum.arrow.fire": "огненная",
        "element.arcanum.arrow.frost": "ледяная",
        "element.arcanum.arrow.storm": "грозовая",
        "tooltip.arcanum.amber_tool": "Янтарь бережёт себя: 30% ударов без износа",
        "tooltip.arcanum.amber_charm": "На шею: враги рядом вязнут, ударивший вас замедляется",
        "research.arcanum.artifacts.ore_weapons": "Оружие из новых руд",
        "research.arcanum.artifacts.ore_weapons.desc": "У каждого камня — свой удар.",
        "journal.arcanum.artifacts.ore_weapons.1": "Люминит лёгок и светится: кинжал бьёт часто (4 урона, 2.4 удара в секунду), а удар в спину — вдвое сильнее, и раненый ещё четыре секунды светится сквозь стены. Грозовой кварц на медном древке — копьё с длинным выпадом (8 урона, досягаемость +1.5). Зажмите ПКМ и отпустите — копьё летит (9 урона), а молния с наконечника перескакивает ещё на трёх врагов, в грозу — на шестерых. Брошенное копьё нужно подобрать.",
        "journal.arcanum.artifacts.ore_weapons.2": "Скверностекло режет и пьёт: полный взмах косы задевает всех в дуге перед вами (60% урона), пятая часть нанесённого возвращается здоровьем, раненые слабеют. Но коса копит Искажение: каждое убийство ложится на душу. Пепельное железо тяжело: молот бьёт медленно и сильно (11 урона) и поджигает. Зажмите ПКМ и отпустите — удар о землю: волна огня бьёт и подбрасывает всех в 4.5 блока, после — 6 секунд передышки.",
        "journal.arcanum.artifacts.ore_weapons.3": "Призматит преломляет эфир. Лук стреляет обычными стрелами, но если в инвентаре есть посох с эфиром, каждая стрела берёт 4 эфира и бьёт на четверть сильнее, со стихией — по очереди огонь (поджигает), лёд (сковывает и замедляет) и гроза (молния на соседа). Какая стрела следующая — видно в подсказке лука.",
        "journal.arcanum.artifacts.ore_weapons.4": "Янтарь помнит смолу и бережёт себя: янтарные инструменты копают быстро (7.5), а каждый третий удар не стоит им прочности. Янтарный оберег носят на шее: враги в пяти блоках вязнут, а ударивший вас застревает на три секунды.",
    },
    "en_us": {
        "item.arcanum.luminite_dagger": "Luminite Dagger",
        "item.arcanum.storm_quartz_spear": "Storm Quartz Spear",
        "item.arcanum.blightglass_scythe": "Blightglass Scythe",
        "item.arcanum.ash_iron_hammer": "Ash Iron Hammer",
        "item.arcanum.prismatite_bow": "Prismatite Bow",
        "item.arcanum.amber_pickaxe": "Amber Pickaxe",
        "item.arcanum.amber_axe": "Amber Axe",
        "item.arcanum.amber_shovel": "Amber Shovel",
        "item.arcanum.amber_charm": "Amber Charm",
        "entity.arcanum.thrown_spear": "Thrown Spear",
        "tooltip.arcanum.luminite_dagger": "Strike from behind for double damage · the wounded glow",
        "tooltip.arcanum.storm_quartz_spear": "Hold and release use to throw · lightning leaps to 3 foes (6 in a storm)",
        "tooltip.arcanum.blightglass_scythe": "A full swing reaps everyone ahead · drinks 20% of damage · weakens · gathers Warp",
        "tooltip.arcanum.ash_iron_hammer": "Hold and release use to slam the ground in a wave of fire · hits ignite",
        "tooltip.arcanum.prismatite_bow": "Each arrow takes 4 ether from a staff and strikes with an element: fire → frost → storm",
        "tooltip.arcanum.prismatite_bow.next": "Next arrow: %s",
        "element.arcanum.arrow.fire": "fire",
        "element.arcanum.arrow.frost": "frost",
        "element.arcanum.arrow.storm": "storm",
        "tooltip.arcanum.amber_tool": "Amber spares itself: 30% of uses cost no durability",
        "tooltip.arcanum.amber_charm": "Worn on the neck: nearby foes slow down, whoever strikes you gets stuck",
        "research.arcanum.artifacts.ore_weapons": "Weapons of the New Ores",
        "research.arcanum.artifacts.ore_weapons.desc": "Every stone strikes its own way.",
        "journal.arcanum.artifacts.ore_weapons.1": "Luminite is light and glowing: the dagger strikes fast (4 damage, 2.4 hits a second), a strike from behind hits twice as hard, and the wounded glow through walls for four seconds. Storm quartz on a copper shaft makes a spear with a long thrust (8 damage, +1.5 reach). Hold and release use to throw it (9 damage), and lightning leaps from the tip to three more foes, six in a thunderstorm. A thrown spear has to be picked up.",
        "journal.arcanum.artifacts.ore_weapons.2": "Blightglass cuts and drinks: a full swing of the scythe reaps everyone in the arc ahead (60% damage), a fifth of the damage dealt returns as health, and the wounded weaken. But the scythe gathers Warp: every kill weighs on the soul. Ash iron is heavy: the hammer strikes slow and hard (11 damage) and sets foes alight. Hold and release use to slam the ground: a wave of fire hits and tosses everyone within 4.5 blocks, then the hammer rests for 6 seconds.",
        "journal.arcanum.artifacts.ore_weapons.3": "Prismatite refracts ether. The bow shoots ordinary arrows, but with an ether-filled staff in your inventory each arrow takes 4 ether, hits a quarter harder and carries an element in turn: fire (ignites), frost (freezes and slows) and storm (lightning to a neighbour). The bow's tooltip shows which arrow comes next.",
        "journal.arcanum.artifacts.ore_weapons.4": "Amber remembers resin and spares itself: amber tools dig fast (7.5), and every third use costs them no durability. The amber charm is worn on the neck: foes within five blocks slow down, and whoever strikes you gets stuck for three seconds.",
    },
}


def lang():
    for code, names in NAMES.items():
        path = ASSETS / "lang" / f"{code}.json"
        lines = path.read_text(encoding="utf-8").split("\n")
        pos = next(i for i, l in enumerate(lines) if l.startswith('  "journal.arcanum.artifacts.starsilver_gear.2":'))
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


GUIDE_ITEMS = {"items": ["arcanum:luminite_dagger", "arcanum:storm_quartz_spear", "arcanum:blightglass_scythe",
                         "arcanum:ash_iron_hammer", "arcanum:prismatite_bow", "arcanum:amber_charm"]}
GUIDE = {
    "ru_ru": ("**Оружие из новых руд**",
              "**Оружие из новых руд** — на рунном верстаке, у каждого свой удар: кинжал из люминита вдвое сильнее бьёт в спину; копьё из грозового кварца можно метнуть (ПКМ), и молния перескочит на соседей; коса из скверностекла полным взмахом задевает всех впереди и пьёт здоровье, но копит Искажение; молот из пепельного железа по ПКМ бьёт о землю волной огня; призматитовый лук тратит эфир посоха на стрелы огня, льда и грозы. Янтарные инструменты реже изнашиваются, янтарный оберег на шее замедляет врагов."),
    "en_us": ("**Weapons of the new ores**",
              "**Weapons of the new ores** — from the runic workbench, each with its own strike: the luminite dagger hits twice as hard from behind; the storm quartz spear can be thrown (use), and lightning leaps to nearby foes; the blightglass scythe reaps everyone ahead with a full swing and drinks health, but gathers Warp; the ash iron hammer slams the ground in a wave of fire on use; the prismatite bow spends a staff's ether on arrows of fire, frost and storm. Amber tools wear out less often, and the amber charm on your neck slows foes."),
}


def guide():
    for code, (mark, text) in GUIDE.items():
        path = ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        content = next(c for c in d["chapters"] if c["id"] == "gear")["content"]
        idx = next((i for i, x in enumerate(content) if isinstance(x, str) and x.startswith(mark)), None)
        if idx is not None:
            content[idx] = text
        else:
            star = next(i for i, x in enumerate(content) if isinstance(x, str) and x.startswith(("**Звёздное серебро**", "**Starsilver**")))
            content[star + 1:star + 1] = [GUIDE_ITEMS, text]
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    recipes()
    research()
    tags()
    lang()
    guide()
    print("weapons: ok")
