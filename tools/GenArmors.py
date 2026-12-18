"""Броня п. 4.110: Мантия арканиста, Пепельные латы, трофеи зверей — рецепты, записи журнала, теги, добыча зверей,
эссенции, переводы и абзацы книги-гайда. Модели, текстуры и значки — GenArt (armors_110), GenGeo, GenIcons.
Запуск из корня мода: python tools/GenArmors.py (повторный запуск ничего не дублирует)."""
import json
import pathlib

ROOT = pathlib.Path("src/main/resources")
DATA, ASSETS = ROOT / "data", ROOT / "assets" / "arcanum"

ARCANIST = {  # предмет: узор (W — шерсть, A — аметист, G — золото)
    "arcanist_cap": ["WAW", "W W"],
    "arcanist_mantle": ["W W", "WAW", "WGW"],
    "arcanist_trousers": ["WGW", "W W", "W W"],
    "arcanist_boots": ["G G", "W W"],
}
ASH = {
    "ash_iron_helmet": ["III", "I I"],
    "ash_iron_chestplate": ["I I", "III", "III"],
    "ash_iron_leggings": ["III", "I I", "I I"],
    "ash_iron_boots": ["I I", "I I"],
}
TROPHIES = {  # предмет: (узор, ключ)
    "frost_antler_helm": (["A A", "LWL"], {"A": {"item": "arcanum:frost_antler"}, "L": {"item": "minecraft:leather"},
                                          "W": {"item": "minecraft:white_wool"}}),
    "lynx_hood": (["PPP", "L L"], {"P": {"item": "arcanum:lynx_pelt"}, "L": {"item": "minecraft:leather"}}),
    "bruin_mantle": (["F F", "FHF"], {"F": {"item": "arcanum:bruin_fur"}, "H": {"item": "minecraft:honeycomb"}}),
}
DROPS = {  # зверь: (добыча, шанс без Добычи, с Добычей I, прибавка за уровень)
    "frost_stag": ("frost_antler", 0.35, 0.45, 0.1),
    "moon_lynx": ("lynx_pelt", 0.5, 0.6, 0.1),
    "honey_bruin": ("bruin_fur", 0.6, 0.7, 0.1),
}
ESSENCES = {
    "frost_antler": {"gelum": 2, "bestia": 1, "saxum": 1},
    "lynx_pelt": {"bestia": 2, "umbra": 1, "pannus": 1},
    "bruin_fur": {"bestia": 2, "pannus": 1, "vita": 1},
}
TAGS = {
    "head_armor": ["arcanist_cap", "ash_iron_helmet", "frost_antler_helm", "lynx_hood"],
    "chest_armor": ["arcanist_mantle", "ash_iron_chestplate", "bruin_mantle"],
    "leg_armor": ["arcanist_trousers", "ash_iron_leggings"],
    "foot_armor": ["arcanist_boots", "ash_iron_boots"],
    "freeze_immune_wearables": ["frost_antler_helm"],
}


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def shaped(name, pattern, key):
    write(DATA / "arcanum" / "recipe" / f"{name}.json", {
        "type": "minecraft:crafting_shaped", "category": "equipment", "key": key, "pattern": pattern,
        "result": {"count": 1, "id": f"arcanum:{name}"}})


def recipes():
    key_w = {"W": {"tag": "minecraft:wool"}, "A": {"item": "minecraft:amethyst_shard"}, "G": {"item": "minecraft:gold_ingot"}}
    for name, pattern in ARCANIST.items():
        used = {c for row in pattern for c in row if c != " "}
        write(DATA / "arcanum" / "recipe" / "runic" / f"{name}.json", {
            "type": "arcanum:runic", "research": "arcanum:artifacts/arcanist_mantle", "ether": 12,
            "crystals": {"arcanum:magia": 1, "arcanum:mens": 1}, "pattern": pattern,
            "key": {k: v for k, v in key_w.items() if k in used}, "result": {"id": f"arcanum:{name}"}})
    for name, pattern in ASH.items():
        shaped(name, pattern, {"I": {"item": "arcanum:ash_iron_ingot"}})
    for name, (pattern, key) in TROPHIES.items():
        shaped(name, pattern, key)


def research():
    write(DATA / "arcanum" / "arcanum" / "research" / "artifacts" / "arcanist_mantle.json", {
        "tab": "arcanum:artifacts", "position": [4, 6], "icon": {"item": "arcanum:arcanist_mantle"},
        "parents": ["arcanum:artifacts/staff_upgrades"],
        "stages": [{"requirements": [{"type": "points", "category": "arcanum:artifacts", "kind": "observation", "amount": 4}],
                    "pages": ["arcanum:artifacts/arcanist_mantle/1"]
                    + [{"recipe": f"arcanum:runic/{n}"} for n in ARCANIST] + ["arcanum:artifacts/arcanist_mantle/2"]}]})
    write(DATA / "arcanum" / "arcanum" / "research" / "underside" / "ash_plate.json", {
        "tab": "arcanum:underside", "position": [14, 10], "icon": {"item": "arcanum:ash_iron_chestplate"},
        "parents": ["arcanum:underside/underside_ores"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:ash_iron_ingot", "amount": 4}],
                    "pages": ["arcanum:underside/ash_plate/1"] + [{"recipe": f"arcanum:{n}"} for n in ASH]
                    + ["arcanum:underside/ash_plate/2"]}]})
    write(DATA / "arcanum" / "arcanum" / "research" / "basics" / "beast_trophies.json", {
        "tab": "arcanum:basics", "position": [2, 8], "icon": {"item": "arcanum:frost_antler_helm"},
        "parents": ["arcanum:basics/far_beasts"],
        "stages": [{"requirements": [{"type": "points", "category": "arcanum:basics", "kind": "observation", "amount": 3}],
                    "pages": ["arcanum:basics/beast_trophies/1", {"recipe": "arcanum:frost_antler_helm"},
                              "arcanum:basics/beast_trophies/2", {"recipe": "arcanum:lynx_hood"},
                              "arcanum:basics/beast_trophies/3", {"recipe": "arcanum:bruin_mantle"}]}]})


def tags():
    for tag, names in TAGS.items():
        path = DATA / "minecraft" / "tags" / "item" / f"{tag}.json"
        d = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"replace": False, "values": []}
        for n in names:
            v = f"arcanum:{n}"
            if v not in d["values"]:
                d["values"].append(v)
        path.write_text(json.dumps(d, ensure_ascii=False).replace('{"replace"', '{ "replace"').replace(']}', '] }') + "\n",
                        encoding="utf-8", newline="\n")


def loot():
    for beast, (item, chance, first, per) in DROPS.items():
        path = DATA / "arcanum" / "loot_table" / "entities" / f"{beast}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        name = f"arcanum:{item}"
        if any(e.get("name") == name for p in d["pools"] for e in p["entries"]):
            continue
        d["pools"].append({"rolls": 1, "entries": [{"type": "minecraft:item", "name": name}], "conditions": [
            {"condition": "minecraft:killed_by_player"},
            {"condition": "minecraft:random_chance_with_enchanted_bonus", "enchantment": "minecraft:looting",
             "unenchanted_chance": chance, "enchanted_chance": {"type": "minecraft:linear", "base": first, "per_level_above_first": per}}]})
        write(path, d)


def essences():
    f = DATA / "arcanum" / "arcanum" / "essences" / "items" / "arcanum.json"
    d = json.loads(f.read_text(encoding="utf-8"))
    have = {e["target"] for e in d["entries"]}
    for item, ess in ESSENCES.items():
        if f"arcanum:{item}" not in have:
            d["entries"].append({"target": f"arcanum:{item}", "essences": {f"arcanum:{k}": v for k, v in ess.items()}})
    write(f, d)


NAMES = {
    "ru_ru": {
        "item.arcanum.arcanist_cap": "Берет арканиста",
        "item.arcanum.arcanist_mantle": "Мантия арканиста",
        "item.arcanum.arcanist_trousers": "Штаны арканиста",
        "item.arcanum.arcanist_boots": "Сапоги арканиста",
        "item.arcanum.ash_iron_helmet": "Пепельный шлем",
        "item.arcanum.ash_iron_chestplate": "Пепельная кираса",
        "item.arcanum.ash_iron_leggings": "Пепельные поножи",
        "item.arcanum.ash_iron_boots": "Пепельные сапоги",
        "item.arcanum.frost_antler": "Рог Инеевого оленя",
        "item.arcanum.lynx_pelt": "Шкура Лунной рыси",
        "item.arcanum.bruin_fur": "Мех Медовика",
        "item.arcanum.frost_antler_helm": "Венец Инеевого оленя",
        "item.arcanum.lynx_hood": "Капюшон Лунной рыси",
        "item.arcanum.bruin_mantle": "Накидка Медовика",
        "tooltip.arcanum.arcanist_armor": "Каждая часть: печати −5% эфира, откат −8%",
        "tooltip.arcanum.ash_armor": "Огонь и лава: −25% урона за часть (набор — весь) · бьющего вблизи жгут угли",
        "tooltip.arcanum.frost_antler_helm": "Холод не берёт · бьющего вблизи сковывает иней",
        "tooltip.arcanum.lynx_hood": "Крадучись: замечают вдвое ближе, удар +50%",
        "tooltip.arcanum.bruin_mantle": "Пчёлы не нападают · при здоровье ниже 30% — Регенерация (раз в минуту)",
        "research.arcanum.artifacts.arcanist_mantle": "Мантия арканиста",
        "research.arcanum.artifacts.arcanist_mantle.desc": "Ткань, в которую вшита экономия.",
        "journal.arcanum.artifacts.arcanist_mantle.1": "Плотная шерсть с золотой нитью и аметистовыми бусинами — одежда, а не броня: защиты в ней немного (2/4/3/1), зато чары ложатся легче всего. Каждая надетая часть сбивает цену печати на 5% эфира и укорачивает откат посоха на 8%. В полном облачении печати дешевле на пятую часть, а посох остывает почти на треть быстрее.",
        "journal.arcanum.artifacts.arcanist_mantle.2": "Берет с пером, длиннополая мантия с высоким воротом и полами до колен, широкий кушак с сумкой и подвешенным гримуаром, мягкие сапоги с пряжками. Скидка складывается с навершием и сердечником посоха.",
        "research.arcanum.underside.ash_plate": "Пепельные латы",
        "research.arcanum.underside.ash_plate.desc": "Железо, которое помнит огонь.",
        "journal.arcanum.underside.ash_plate.1": "Пепельное железо из Пустоши тяжелее обычного и держит удар как алмаз (3/8/6/3, прочность 2,5), а каждая часть ещё немного гасит отбрасывание. Латы куют на простом верстаке.",
        "journal.arcanum.underside.ash_plate.2": "Огонь помнит своё: каждая часть гасит четверть урона от огня и лавы, полные латы не горят вовсе. Кто бьёт носящего вблизи, обжигается о тлеющие угли между пластинами — вспыхивает на секунду за каждую часть.",
        "research.arcanum.basics.beast_trophies": "Трофеи зверей",
        "research.arcanum.basics.beast_trophies.desc": "Что остаётся от дальних зверей.",
        "journal.arcanum.basics.beast_trophies.1": "Инеевый олень иногда роняет рог. Из двух рогов, кожи и белой шерсти шьют венец: холод под ним не берёт, а тот, кто бьёт вблизи, покрывается инеем и вязнет.",
        "journal.arcanum.basics.beast_trophies.2": "Шкура Лунной рыси мягкая и серебристая. Капюшон из неё прячет крадущегося — его замечают вдвое ближе, а первый удар из тени на половину сильнее.",
        "journal.arcanum.basics.beast_trophies.3": "Мех Медовика пахнет мёдом и сотами. Пчёлы принимают носящего накидку за своего и не жалят, а когда здоровья остаётся мало, мёд в меху даёт Регенерацию — не чаще раза в минуту.",
    },
    "en_us": {
        "item.arcanum.arcanist_cap": "Arcanist's Cap",
        "item.arcanum.arcanist_mantle": "Arcanist's Mantle",
        "item.arcanum.arcanist_trousers": "Arcanist's Trousers",
        "item.arcanum.arcanist_boots": "Arcanist's Boots",
        "item.arcanum.ash_iron_helmet": "Ash Iron Helmet",
        "item.arcanum.ash_iron_chestplate": "Ash Iron Chestplate",
        "item.arcanum.ash_iron_leggings": "Ash Iron Leggings",
        "item.arcanum.ash_iron_boots": "Ash Iron Boots",
        "item.arcanum.frost_antler": "Frost Stag Antler",
        "item.arcanum.lynx_pelt": "Moon Lynx Pelt",
        "item.arcanum.bruin_fur": "Honey Bruin Fur",
        "item.arcanum.frost_antler_helm": "Frost Stag Crown",
        "item.arcanum.lynx_hood": "Moon Lynx Hood",
        "item.arcanum.bruin_mantle": "Honey Bruin Mantle",
        "tooltip.arcanum.arcanist_armor": "Each piece: sigils −5% ether, cooldown −8%",
        "tooltip.arcanum.ash_armor": "Fire and lava: −25% damage per piece (full set — all) · embers burn melee attackers",
        "tooltip.arcanum.frost_antler_helm": "Immune to freezing · frost binds melee attackers",
        "tooltip.arcanum.lynx_hood": "Sneaking: noticed at half the distance, hits +50%",
        "tooltip.arcanum.bruin_mantle": "Bees won't attack · below 30% health — Regeneration (once a minute)",
        "research.arcanum.artifacts.arcanist_mantle": "Arcanist's Mantle",
        "research.arcanum.artifacts.arcanist_mantle.desc": "Cloth with thrift sewn into it.",
        "journal.arcanum.artifacts.arcanist_mantle.1": "Dense wool with gold thread and amethyst beads — clothing rather than armor: little protection (2/4/3/1), but enchantments take to it most easily. Each piece worn cuts a sigil's ether cost by 5% and the staff's cooldown by 8%. In the full attire sigils cost a fifth less, and the staff cools down a third faster.",
        "journal.arcanum.artifacts.arcanist_mantle.2": "A cap with a quill, a long mantle with a high collar and skirts to the knee, a broad sash with a satchel and a hanging grimoire, soft buckled boots. The discount stacks with the staff's cap and core.",
        "research.arcanum.underside.ash_plate": "Ash Iron Plate",
        "research.arcanum.underside.ash_plate.desc": "Iron that remembers fire.",
        "journal.arcanum.underside.ash_plate.1": "Ash iron from the Wastes is heavier than common iron and holds a blow like diamond (3/8/6/3, toughness 2.5); each piece also dampens knockback a little. The plate is forged on a plain crafting table.",
        "journal.arcanum.underside.ash_plate.2": "Fire knows its own: each piece quenches a quarter of fire and lava damage, and the full plate does not burn at all. Whoever strikes the wearer up close is scorched by the embers between the plates — set alight for a second per piece.",
        "research.arcanum.basics.beast_trophies": "Beast Trophies",
        "research.arcanum.basics.beast_trophies.desc": "What the far beasts leave behind.",
        "journal.arcanum.basics.beast_trophies.1": "A Frost Stag sometimes drops an antler. Two antlers, leather and white wool make a crown: cold cannot touch its wearer, and whoever strikes up close is rimed with frost and slowed.",
        "journal.arcanum.basics.beast_trophies.2": "Moon Lynx pelt is soft and silvery. A hood of it hides the one who sneaks — they are noticed at half the distance, and a strike from the shadows hits half again as hard.",
        "journal.arcanum.basics.beast_trophies.3": "Honey Bruin fur smells of honey and comb. Bees take the wearer of the mantle for one of their own and do not sting, and when health runs low the honey in the fur grants Regeneration — no more than once a minute.",
    },
}


def item_models():
    """Модели предметов в инвентаре — плоские значки (текстуры рисует GenArt.icons_110)."""
    for name in [*ARCANIST, *ASH, *TROPHIES, "frost_antler", "lynx_pelt", "bruin_fur"]:
        write(ASSETS / "models" / "item" / f"{name}.json",
              {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{name}"}})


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


GUIDE = {
    "ru_ru": [
        ("**Мантия арканиста**", {"items": ["arcanum:arcanist_cap", "arcanum:arcanist_mantle", "arcanum:arcanist_trousers", "arcanum:arcanist_boots"]},
         "**Мантия арканиста** — одежда мага с рунного верстака (шерсть, аметист, золото): каждая часть удешевляет печати на 5% эфира и укорачивает откат посоха на 8%."),
        ("**Пепельные латы**", {"items": ["arcanum:ash_iron_helmet", "arcanum:ash_iron_chestplate", "arcanum:ash_iron_leggings", "arcanum:ash_iron_boots"]},
         "**Пепельные латы** — из пепельного железа Изнанки на простом верстаке: прочны как алмазные, каждая часть гасит четверть урона от огня (полные латы не горят), а бьющего вблизи жгут угли."),
        ("**Трофеи зверей**", {"items": ["arcanum:frost_antler_helm", "arcanum:lynx_hood", "arcanum:bruin_mantle"]},
         "**Трофеи зверей**: из рогов Инеевого оленя — венец (холод не берёт, бьющего сковывает иней), из шкуры Лунной рыси — капюшон (крадучись вас замечают вдвое ближе, удар из тени сильнее), из меха Медовика — накидка (пчёлы не жалят, при ранах мёд лечит)."),
    ],
    "en_us": [
        ("**Arcanist's Mantle**", {"items": ["arcanum:arcanist_cap", "arcanum:arcanist_mantle", "arcanum:arcanist_trousers", "arcanum:arcanist_boots"]},
         "**Arcanist's Mantle** — a mage's attire from the runic workbench (wool, amethyst, gold): each piece makes sigils 5% cheaper in ether and shortens the staff's cooldown by 8%."),
        ("**Ash Iron Plate**", {"items": ["arcanum:ash_iron_helmet", "arcanum:ash_iron_chestplate", "arcanum:ash_iron_leggings", "arcanum:ash_iron_boots"]},
         "**Ash Iron Plate** — forged from the Underside's ash iron on a plain crafting table: tough as diamond, each piece quenches a quarter of fire damage (the full plate does not burn), and embers scorch whoever strikes up close."),
        ("**Beast trophies**", {"items": ["arcanum:frost_antler_helm", "arcanum:lynx_hood", "arcanum:bruin_mantle"]},
         "**Beast trophies**: Frost Stag antlers make a crown (cold cannot touch you, frost binds attackers), Moon Lynx pelt a hood (sneaking, you are noticed at half the distance and strike harder from the shadows), Honey Bruin fur a mantle (bees won't sting, honey heals your wounds)."),
    ],
}


def guide():
    for code, entries in GUIDE.items():
        path = ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        content = next(c for c in d["chapters"] if c["id"] == "gear")["content"]
        star = next(i for i, x in enumerate(content) if isinstance(x, str) and x.startswith(("**Звёздное серебро**", "**Starsilver**")))
        pos = star + 1
        for mark, items, text in entries:
            idx = next((i for i, x in enumerate(content) if isinstance(x, str) and x.startswith(mark)), None)
            if idx is not None:
                content[idx] = text
                pos = idx + 1
                continue
            content[pos:pos] = [items, text]
            pos += 2
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    recipes()
    research()
    tags()
    loot()
    essences()
    item_models()
    lang()
    guide()
    print("armors 4.110: ok")
