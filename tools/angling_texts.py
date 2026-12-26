"""Рыбалка и ковёр (п. 4.146): рецепты, находки, журнал, переводы и глава книги — для GenAngling.py."""
import json

import GenTower as G
from GenAbyss import item, pool

FISH = ("honey_carp", "amber_perch", "moon_minnow", "storm_eel", "star_pike", "blight_barb", "moss_tench", "veiltail", "jelly_goby", "prism_crucian", "ash_angler", "void_sturgeon")

FINDS = {
    "water": [item("minecraft:nautilus_shell", 8), item("minecraft:emerald", 8, 1, 3), item("minecraft:gold_ingot", 6, 1, 3), item("minecraft:name_tag", 5), item("minecraft:experience_bottle", 7, 2, 4),
              item("minecraft:book", 7, levels=(12, 26)), item("minecraft:prismarine_crystals", 6, 2, 5), item("journal_scraps", 8, 1, 2), item("star_fragment", 6), item("amber", 6, 1, 2), item("quicksilver", 5, 1, 2)],
    "void": [item("void_dust", 8, 1, 3), item("silent_dust", 7, 1, 2), item("luminite", 7, 1, 4), item("prismatite", 6, 1, 3), item("minecraft:ender_pearl", 6, 1, 2), item("minecraft:experience_bottle", 6, 3, 6),
             item("star_fragment", 6, 1, 2), item("minecraft:diamond", 3), item("ether_steel_ingot", 4), item("minecraft:book", 7, levels=(20, 32)), item("insight_dust", 6, 1, 2)],
}

ESSENCES = {
    "honey_carp": {"vita": 2}, "amber_perch": {"ignis": 1, "vitrum": 1}, "moon_minnow": {"lux": 2}, "storm_eel": {"tempestas": 3}, "star_pike": {"lux": 2, "magia": 2}, "blight_barb": {"corruptio": 2},
    "moss_tench": {"herba": 2}, "veiltail": {"umbra": 2}, "jelly_goby": {"larva": 2}, "prism_crucian": {"vitrum": 3}, "ash_angler": {"cinis": 2, "ignis": 1}, "void_sturgeon": {"vacuum": 4, "magia": 2},
}

RESEARCH = {
    "basics/flying_carpet": {
        "tab": "arcanum:basics", "position": [-6, 4], "icon": {"item": "arcanum:flying_carpet"}, "parents": ["arcanum:basics/furniture"],
        "stages": [{"requirements": [{"type": "item", "item": "minecraft:phantom_membrane", "amount": 1}],
                    "pages": ["arcanum:basics/flying_carpet/1", {"recipe": "arcanum:runic/flying_carpet"}, "arcanum:basics/flying_carpet/2"]}]},
    "basics/angling": {
        "tab": "arcanum:basics", "position": [2, 10], "icon": {"item": "arcanum:silver_rod"}, "parents": ["arcanum:basics/honey_kitchen"],
        "stages": [{"requirements": [{"type": "item", "item": "minecraft:fishing_rod", "amount": 1}],
                    "pages": ["arcanum:basics/angling/1", {"recipe": "arcanum:runic/silver_rod"}, "arcanum:basics/angling/2", "arcanum:basics/angling/3", {"recipe": "arcanum:aquarium"},
                              {"recipe": "arcanum:fried_wonder_fish_smelting"}, {"recipe": "arcanum:fisher_chowder"}]}]},
}


def runic(name, research, ether, crystals, pattern, key):
    G.write(G.DATA / G.NS / "recipe" / "runic" / f"{name}.json", {
        "type": "arcanum:runic", "research": f"arcanum:basics/{research}", "ether": ether, "crystals": {f"arcanum:{k}": v for k, v in crystals.items()},
        "pattern": pattern, "key": {k: {"item": v if ":" in v else f"arcanum:{v}"} for k, v in key.items()}, "result": {"id": f"arcanum:{name}"}})


def recipes():
    R = G.DATA / G.NS / "recipe"
    runic("flying_carpet", "flying_carpet", 40, {"ventus": 3, "motus": 2}, ["P P", "RRR", "SFS"], {"P": "minecraft:phantom_membrane", "R": "starry_rug", "S": "starsilver_ingot", "F": "star_fragment"})
    runic("silver_rod", "angling", 10, {"aqua": 1}, ["  S", " ST", "W T"], {"S": "starsilver_ingot", "T": "minecraft:string", "W": "minecraft:stick"})
    G.write(R / "aquarium.json", {"type": "minecraft:crafting_shaped", "category": "misc", "pattern": ["GGG", "GWG", "PSP"],
                                  "key": {"G": {"item": "minecraft:glass"}, "W": {"item": "minecraft:water_bucket"}, "P": {"tag": "minecraft:planks"}, "S": {"item": "minecraft:sand"}},
                                  "result": {"id": "arcanum:aquarium", "count": 1}})
    for kind, name, t in (("smelting", "smelting", 200), ("smoking", "smoking", 100), ("campfire_cooking", "campfire", 600)):
        G.write(R / f"fried_wonder_fish_{name}.json", {"type": f"minecraft:{kind}", "category": "food", "ingredient": {"tag": "arcanum:fish"}, "result": {"id": "arcanum:fried_wonder_fish"},
                                                       "experience": 0.5, "cookingtime": t})
    G.write(R / "fisher_chowder.json", {"type": "minecraft:crafting_shapeless", "category": "misc", "ingredients": [
        {"item": "minecraft:bowl"}, {"tag": "arcanum:fish"}, {"tag": "arcanum:fish"}, {"item": "minecraft:potato"}, {"item": "minecraft:kelp"}], "result": {"id": "arcanum:fisher_chowder", "count": 1}})


def finds():
    D = G.DATA / G.NS / "loot_table"
    for name, entries in FINDS.items():
        for e in entries:
            ns, n = e["name"].split(":")
            assert ns != "arcanum" or (G.ASSETS / "models" / "item" / f"{n}.json").exists(), n
        G.write(D / "angling" / f"{name}.json", {"type": "minecraft:fishing", "pools": [pool(1, *entries)]})
    G.write(D / "blocks" / "aquarium.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:aquarium"}],
                                                                                 "conditions": [{"condition": "minecraft:survives_explosion"}]}]})


def tags():
    fish = [f"arcanum:{n}" for n in FISH]
    G.tag("arcanum/tags/item/fish", *fish)
    G.tag("minecraft/tags/item/fishes", *fish)
    G.tag("c/tags/item/foods/raw_fish", *fish)
    G.tag("c/tags/item/tools/fishing_rod", "arcanum:silver_rod")
    G.tag("minecraft/tags/item/enchantable/fishing", "arcanum:silver_rod")
    G.tag("minecraft/tags/item/enchantable/durability", "arcanum:silver_rod")
    G.tag("minecraft/tags/block/mineable/axe", "arcanum:aquarium")
    G.tag("arcanum/tags/item/familiar_treats/mist_heron", "arcanum:honey_carp", "arcanum:moon_minnow", "arcanum:moss_tench")


def essences():
    path = G.DATA / G.NS / G.NS / "essences" / "items" / "arcanum.json"
    d = json.loads(path.read_text(encoding="utf-8"))
    d["entries"] = [e for e in d["entries"] if e["target"] not in {f"arcanum:{n}" for n in FISH}]
    d["entries"] += [{"target": f"arcanum:{n}", "essences": {"arcanum:bestia": 1, "arcanum:aqua": 2} | {f"arcanum:{k}": v for k, v in ESSENCES[n].items()}} for n in FISH]
    path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


RU = {
    "errand.arcanum.wonder_fish": "Рыбный день",
    "errand.arcanum.wonder_fish.text": "Поспорил с коллегой, что звёздная щука вкуснее карпа. Спор без рыбы не решить, а удочку я утопил.",
    "errand.arcanum.wonder_fish.goal": "дивная рыба любого вида",
    "item.arcanum.flying_carpet": "Ковёр-самолёт",
    "entity.arcanum.flying_carpet": "Ковёр-самолёт",
    "entity.arcanum.star_hook": "Звёздный поплавок",
    "item.arcanum.silver_rod": "Серебряная удочка",
    "block.arcanum.aquarium": "Аквариум",
    "item.arcanum.fried_wonder_fish": "Жареная дивная рыба",
    "item.arcanum.fisher_chowder": "Рыбацкая похлёбка",
    "item.arcanum.honey_carp": "Медовый карп",
    "item.arcanum.amber_perch": "Янтарный окунь",
    "item.arcanum.moon_minnow": "Лунный гольян",
    "item.arcanum.storm_eel": "Грозовой угорь",
    "item.arcanum.star_pike": "Звёздная щука",
    "item.arcanum.blight_barb": "Скверный усач",
    "item.arcanum.moss_tench": "Моховой линь",
    "item.arcanum.veiltail": "Вуалехвост",
    "item.arcanum.jelly_goby": "Студенистый бычок",
    "item.arcanum.prism_crucian": "Призматический карась",
    "item.arcanum.ash_angler": "Пепельный удильщик",
    "item.arcanum.void_sturgeon": "Пустотный осётр",
    "fish.arcanum.honey_carp.where": "Вода медового леса",
    "fish.arcanum.amber_perch.where": "Вода медового леса, реже карпа",
    "fish.arcanum.moon_minnow.where": "Любая вода обычного мира, ночью",
    "fish.arcanum.storm_eel.where": "Любая вода обычного мира, в дождь",
    "fish.arcanum.star_pike.where": "Любая вода обычного мира, ночью, редко",
    "fish.arcanum.blight_barb.where": "Вода Пустоши Скверны",
    "fish.arcanum.moss_tench.where": "Пустота под Моховыми островами",
    "fish.arcanum.veiltail.where": "Пустота под Вуальным лесом",
    "fish.arcanum.jelly_goby.where": "Пустота под Студенистой топью",
    "fish.arcanum.prism_crucian.where": "Пустота под Кристальными шпилями",
    "fish.arcanum.ash_angler.where": "Пустота под Пепельной пустошью",
    "fish.arcanum.void_sturgeon.where": "Пустота под любыми островами Изнанки, очень редко",
    "tooltip.arcanum.fish.trophy": "Трофей: %s см",
    "tooltip.arcanum.flying_carpet": "Расстелите и садитесь: W — вперёд по взгляду, пробел — вверх. На лету пьёт эфир из ауры",
    "tooltip.arcanum.silver_rod": "Ловит дивных рыб, в Изнанке — прямо в пустоте. Держите правую кнопку, чтобы тянуть",
    "tooltip.arcanum.silver_rod.book": "Крадучись — книга улова",
    "message.arcanum.angling.first": "Новый вид: %s, %s см",
    "message.arcanum.angling.record": "%s, %s см — ваш рекорд",
    "message.arcanum.angling.trophy": "%s, %s см — трофей",
    "message.arcanum.angling.caught": "%s, %s см",
    "message.arcanum.angling.snapped": "Леска лопнула",
    "message.arcanum.angling.slipped": "Сорвалась",
    "message.arcanum.aquarium.full": "Здесь и так тесно: три рыбы",
    "message.arcanum.carpet.abyss": "В Бездне ковёр не держится в воздухе",
    "message.arcanum.carpet.arena": "Рядом с хозяином этого места ковёр не поднимется",
    "message.arcanum.carpet.tight": "Здесь ковру не развернуться",
    "message.arcanum.carpet.hungry": "Аура здесь пуста: ковёр летит вполсилы",
    "screen.arcanum.catch.title": "Книга улова",
    "screen.arcanum.catch.kinds": "Поймано видов: %s из %s",
    "screen.arcanum.catch.best": "%s см",
    "screen.arcanum.catch.count": "поймано: %s",
    "screen.arcanum.catch.unknown": "???",
    "research.arcanum.basics.flying_carpet": "Ковёр-самолёт",
    "research.arcanum.basics.flying_carpet.desc": "Пыль с него лучше выбивать на земле.",
    "research.arcanum.basics.angling": "Дивная рыбалка",
    "research.arcanum.basics.angling.desc": "Тише. Она смотрит на поплавок.",
    "journal.arcanum.basics.flying_carpet.1": "Я положил три звёздных ковра один на другой и прошил их звёздным серебром. Верхний тут же попытался улететь в окно. Перепонки фантома учат ткань держать ветер, осколок звезды помнит, где верх.",
    "journal.arcanum.basics.flying_carpet.2": "Расстелите ковёр правой кнопкой и сядьте. Он летит **туда, куда вы смотрите**: W вперёд, S назад, пробел поднимает, Shift ссаживает. На ковре есть место для второго. Если падаете, расстелите его в воздухе, и он поймает вас.\n\nВ полёте ковёр понемногу **пьёт эфир** из ауры. Над пустой аурой он ползёт. В Изнанке воздух гуще, и ковёр там медленнее.\n\nКраска меняет цвет. Чтобы свернуть ковёр, щёлкните по нему крадучись или ударьте.",
    "journal.arcanum.basics.angling.1": "Обычная удочка ловит обычную рыбу. **Серебряная** держит в воздухе звезду вместо поплавка, а на звезду плывут те, кто не показывается днём. В Изнанке воды почти нет, зато рыба есть: она ходит в **пустоте под островами**.",
    "journal.arcanum.basics.angling.2": "Забросьте и ждите. Когда звезда **нырнёт**, подсекайте правой кнопкой и **держите** её: леска подтягивает рыбу. Перед рывком звезда вздрагивает. **Отпустите кнопку на рывке**, иначе леска лопнет. Не держать совсем тоже нельзя, рыба уйдёт.\n\nПолоски у прицела показывают натяжение лески и сколько осталось до берега. На удочку ложатся чары «Приманка» и «Везучий рыбак».",
    "journal.arcanum.basics.angling.3": "Всего я насчитал **двенадцать видов**. В медовом лесу свои, в Пустоши Скверны свои, у каждого края Изнанки по одному. Ночью выходят лунный гольян и звёздная щука, в дождь — грозовой угорь. Кого я поймал и где искать остальных, записано в **книге улова**: щёлкните удочкой крадучись.\n\nСамые крупные рыбы — **трофеи**, они помнят свой размер. Живую рыбу можно пустить в **аквариум**, до трёх в один. Соседние аквариумы срастаются.",
}

EN = {
    "errand.arcanum.wonder_fish": "Fish Day",
    "errand.arcanum.wonder_fish.text": "I made a bet with a colleague that star pike tastes better than carp. We cannot settle it without fish, and I dropped my rod in the lake.",
    "errand.arcanum.wonder_fish.goal": "wonder fish of any kind",
    "item.arcanum.flying_carpet": "Flying Carpet",
    "entity.arcanum.flying_carpet": "Flying Carpet",
    "entity.arcanum.star_hook": "Star Float",
    "item.arcanum.silver_rod": "Silver Rod",
    "block.arcanum.aquarium": "Aquarium",
    "item.arcanum.fried_wonder_fish": "Fried Wondrous Fish",
    "item.arcanum.fisher_chowder": "Fisher's Chowder",
    "item.arcanum.honey_carp": "Honey Carp",
    "item.arcanum.amber_perch": "Amber Perch",
    "item.arcanum.moon_minnow": "Moon Minnow",
    "item.arcanum.storm_eel": "Storm Eel",
    "item.arcanum.star_pike": "Star Pike",
    "item.arcanum.blight_barb": "Blight Barb",
    "item.arcanum.moss_tench": "Moss Tench",
    "item.arcanum.veiltail": "Veiltail",
    "item.arcanum.jelly_goby": "Jelly Goby",
    "item.arcanum.prism_crucian": "Prism Crucian",
    "item.arcanum.ash_angler": "Ash Angler",
    "item.arcanum.void_sturgeon": "Void Sturgeon",
    "fish.arcanum.honey_carp.where": "Waters of the Honey Forest",
    "fish.arcanum.amber_perch.where": "Waters of the Honey Forest, rarer than carp",
    "fish.arcanum.moon_minnow.where": "Any Overworld water, at night",
    "fish.arcanum.storm_eel.where": "Any Overworld water, in the rain",
    "fish.arcanum.star_pike.where": "Any Overworld water, at night, rare",
    "fish.arcanum.blight_barb.where": "Waters of the Blight Wasteland",
    "fish.arcanum.moss_tench.where": "The void below the Moss Isles",
    "fish.arcanum.veiltail.where": "The void below the Veil Forest",
    "fish.arcanum.jelly_goby.where": "The void below the Jelly Mire",
    "fish.arcanum.prism_crucian.where": "The void below the Crystal Spires",
    "fish.arcanum.ash_angler.where": "The void below the Ash Waste",
    "fish.arcanum.void_sturgeon.where": "The void below any isles of the Underside, very rare",
    "tooltip.arcanum.fish.trophy": "Trophy: %s cm",
    "tooltip.arcanum.flying_carpet": "Unroll it and sit down: W flies where you look, Space climbs. In flight it sips ether from the aura",
    "tooltip.arcanum.silver_rod": "Catches wondrous fish, in the Underside right out of the void. Hold right click to reel",
    "tooltip.arcanum.silver_rod.book": "Sneak to open the catch book",
    "message.arcanum.angling.first": "New kind: %s, %s cm",
    "message.arcanum.angling.record": "%s, %s cm: your record",
    "message.arcanum.angling.trophy": "%s, %s cm: a trophy",
    "message.arcanum.angling.caught": "%s, %s cm",
    "message.arcanum.angling.snapped": "The line snapped",
    "message.arcanum.angling.slipped": "It slipped away",
    "message.arcanum.aquarium.full": "It is crowded enough: three fish",
    "message.arcanum.carpet.abyss": "The carpet cannot hold the air of the Abyss",
    "message.arcanum.carpet.arena": "The carpet will not rise near the master of this place",
    "message.arcanum.carpet.tight": "No room to unroll the carpet here",
    "message.arcanum.carpet.hungry": "The aura here is empty: the carpet flies at half strength",
    "screen.arcanum.catch.title": "Catch Book",
    "screen.arcanum.catch.kinds": "Kinds caught: %s of %s",
    "screen.arcanum.catch.best": "%s cm",
    "screen.arcanum.catch.count": "caught: %s",
    "screen.arcanum.catch.unknown": "???",
    "research.arcanum.basics.flying_carpet": "Flying Carpet",
    "research.arcanum.basics.flying_carpet.desc": "Best beaten free of dust while on the ground.",
    "research.arcanum.basics.angling": "Wondrous Angling",
    "research.arcanum.basics.angling.desc": "Hush. It is looking at the float.",
    "journal.arcanum.basics.flying_carpet.1": "I laid three starry rugs one upon another and stitched them with starsilver. The top one promptly tried to leave through the window. Phantom membranes teach cloth to hold the wind, and a star fragment remembers which way is up.",
    "journal.arcanum.basics.flying_carpet.2": "Unroll the carpet with a right click and sit down. It flies **where you look**: W forward, S back, Space climbs, Shift steps off. There is room for a second rider. If you are falling, unroll it in mid-air and it will catch you.\n\nIn flight the carpet slowly **sips ether** from the aura. Over an empty aura it crawls. The air of the Underside is thicker, and the carpet is slower there.\n\nDye changes its colour. To roll the carpet up, sneak and click it, or hit it.",
    "journal.arcanum.basics.angling.1": "A common rod catches common fish. The **silver** one holds a star in the air instead of a float, and those who never show themselves by day come swimming to a star. The Underside has hardly any water, yet it has fish: they roam the **void below the isles**.",
    "journal.arcanum.basics.angling.2": "Cast and wait. When the star **dives**, strike with a right click and **hold** it: the line pulls the fish in. Before a lunge the star shivers. **Let go during the lunge**, or the line will snap. Not holding at all is no good either, the fish will leave.\n\nThe bars by the crosshair show the tension of the line and how far it is to the shore. The rod takes Lure and Luck of the Sea.",
    "journal.arcanum.basics.angling.3": "I have counted **twelve kinds** in all. The Honey Forest has its own, the Blight Wasteland has its own, and every land of the Underside has one. The moon minnow and the star pike come out at night, the storm eel in the rain. Whom I have caught and where to look for the rest is written in the **catch book**: sneak and click with the rod.\n\nThe largest fish are **trophies** and remember their size. A live fish can be let into an **aquarium**, up to three in one. Adjacent aquariums grow together.",
}

GUIDE = {
    "ru_ru": {"id": "angling", "icon": "arcanum:silver_rod", "title": "Полёт и рыбалка", "content": [
        "Ковёр-самолёт носит вас над обычным миром, а Серебряная удочка ловит двенадцать дивных рыб.",
        {"items": ["arcanum:flying_carpet", "arcanum:silver_rod", "arcanum:aquarium", "arcanum:star_pike"]},
        {"h": "Ковёр-самолёт"},
        "Делается на Руническом верстаке из трёх звёздных ковров. Расстелите его правой кнопкой и садитесь. **W** — вперёд, куда смотрите, **пробел** — вверх, **Shift** — сойти. Вдвоём тоже можно.",
        "Ковёр пьёт эфир из ауры. Где аура пуста, он летит медленно. В Бездне и рядом с боссами ковёр не работает.",
        "Падаете? Расстелите ковёр в воздухе, и он вас поймает. Свернуть его можно, щёлкнув крадучись.",
        {"h": "Как ловить"},
        "Забросьте удочку правой кнопкой. Когда поплавок **нырнёт**, нажмите ещё раз и **держите**. Рыба дёргается: на рывке отпускайте, потом снова тяните. Если леска покраснела, она вот-вот лопнет.",
        "В Изнанке забрасывайте с края острова **в пустоту**: там и ходит здешняя рыба.",
        {"h": "Кого ловить"},
        "В обычной воде дивные рыбы клюют **ночью** и **в дождь**. В медовом лесу и в Пустоши Скверны — всегда. Кого вы уже поймали и где искать остальных, видно в **книге улова**: щёлкните удочкой крадучись.",
        "Рыбу можно съесть, пожарить, сварить из неё похлёбку, разложить на эссенции или пустить в **аквариум**. Аквариумы рядом срастаются в один.",
        {"tip": "Иногда вместо рыбы на крючке находка: зачарованная книга, осколок звезды, а из пустоты — призматит или алмаз."}]},
    "en_us": {"id": "angling", "icon": "arcanum:silver_rod", "title": "Flight and Angling", "content": [
        "The flying carpet carries you above the Overworld, and the Silver Rod catches twelve wondrous fish.",
        {"items": ["arcanum:flying_carpet", "arcanum:silver_rod", "arcanum:aquarium", "arcanum:star_pike"]},
        {"h": "Flying Carpet"},
        "Made on the Runic Workbench from three starry rugs. Unroll it with a right click and sit down. **W** flies where you look, **Space** climbs, **Shift** steps off. Two can ride.",
        "The carpet sips ether from the aura. Where the aura is empty it flies slowly. It does not work in the Abyss or near bosses.",
        "Falling? Unroll the carpet in mid-air and it will catch you. Sneak and click to roll it up.",
        {"h": "How to Fish"},
        "Cast the rod with a right click. When the float **dives**, click again and **hold**. The fish lunges: let go during a lunge, then reel again. If the line turns red, it is about to snap.",
        "In the Underside, cast off the edge of an isle **into the void**: that is where the local fish roam.",
        {"h": "What to Catch"},
        "In ordinary water wondrous fish bite **at night** and **in the rain**. In the Honey Forest and the Blight Wasteland, always. The **catch book** shows whom you have caught and where to look for the rest: sneak and click with the rod.",
        "Fish can be eaten, fried, made into chowder, broken down into essences or let into an **aquarium**. Aquariums side by side grow into one.",
        {"tip": "Sometimes the hook brings a find instead of a fish: an enchanted book, a star fragment, and from the void, prismatite or a diamond."}]},
}


def data():
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    recipes()
    finds()
    tags()
    essences()
    G.write(G.DATA / G.NS / G.NS / "errand" / "wonder_fish.json", {"kind": "bring", "target": "#arcanum:fish", "count": 4, "weight": 8, "research": "arcanum:basics/angling",
                                                                "rewards": [{"id": "minecraft:emerald", "count": 7}, {"id": "arcanum:star_fragment", "count": 1}], "observation": 1})
    for name, r in RESEARCH.items():
        G.write(G.DATA / G.NS / G.NS / "research" / f"{name}.json", r)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "brews") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    print("angling 4.146: данные и тексты")
