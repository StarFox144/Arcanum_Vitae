"""Большие машины (п. 4.132): модели-заглушки, добыча, рецепты помола и сплавов, молотые металлы, вкладка журнала «Машины»,
переводы, глава гайда. Модели — GenArt + GenGeo + AO, значки — GenItems, звуки — GenSounds.
Запуск из корня мода: python tools/GenMachine.py (повторный запуск ничего не дублирует)."""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402

MACHINES = {"rune_millstones": "minecraft:block/andesite", "ether_furnace": "minecraft:block/bricks"}
# металл: слиток, опыт, эссенции молотого
CRUSHED = {"iron": ("minecraft:iron_ingot", 0.4, {"metallum": 3, "terra": 1}), "gold": ("minecraft:gold_ingot", 0.6, {"metallum": 3, "avaritia": 1}),
           "copper": ("minecraft:copper_ingot", 0.4, {"metallum": 2, "terra": 1}), "ash_iron": ("arcanum:ash_iron_ingot", 0.6, {"metallum": 2, "cinis": 1})}


def item(n):
    return {"tag": n[1:]} if n.startswith("#") else {"item": G.rl(n)}


def stack(n, count=1):
    return {"id": G.rl(n), **({"count": count} if count > 1 else {})}


def mill(name, what, out, count=1, *extra, ether=0.4, time=80):
    """extra — (предмет, сколько, вероятность)."""
    d = {"type": "arcanum:milling", "ingredient": item(what) if isinstance(what, str) else [item(w) for w in what], "result": stack(out, count)}
    if extra:
        d["extra"] = [{"item": stack(i, n), "chance": c} for i, n, c in extra]
    d["ether"], d["time"] = ether, time
    MILL[name] = d


MILL = {}


def milling():
    # руда: вдвое-втрое больше, чем обычной киркой; сырой металл — в полтора раза больше слитков
    for m, ore in (("iron", "#c:ores/iron"), ("gold", ["minecraft:gold_ore", "minecraft:deepslate_gold_ore"]), ("ash_iron", "#c:ores/ash_iron")):
        mill(f"{m}_ore", ore, f"crushed_{m}", 2, (f"crushed_{m}", 1, 0.5), ("minecraft:gravel" if m != "ash_iron" else "minecraft:blackstone", 1, 0.15), ether=0.8, time=120)
    mill("copper_ore", "#c:ores/copper", "crushed_copper", 6, ("crushed_copper", 2, 0.5), ("minecraft:raw_gold", 1, 0.05), ether=0.8, time=120)
    for m, raw in (("iron", "#c:raw_materials/iron"), ("gold", "#c:raw_materials/gold"), ("copper", "#c:raw_materials/copper"), ("ash_iron", "#c:raw_materials/ash_iron")):
        mill(f"raw_{m}", raw, f"crushed_{m}", 1, (f"crushed_{m}", 1, 0.5), ether=0.4, time=80)
    mill("nether_gold_ore", "minecraft:nether_gold_ore", "minecraft:gold_nugget", 10, ("minecraft:gold_nugget", 6, 0.5), ether=0.8, time=120)
    for n, what, out, count, extra, chance in (
            ("coal_ore", "#c:ores/coal", "minecraft:coal", 2, 1, 0.5), ("diamond_ore", "#c:ores/diamond", "minecraft:diamond", 2, 1, 0.3), ("emerald_ore", "#c:ores/emerald", "minecraft:emerald", 2, 1, 0.3),
            ("lapis_ore", "#c:ores/lapis", "minecraft:lapis_lazuli", 10, 4, 0.5), ("redstone_ore", "#c:ores/redstone", "minecraft:redstone", 8, 4, 0.5),
            ("quartz_ore", "#c:ores/quartz", "minecraft:quartz", 3, 1, 0.5), ("salt_ore", "salt_ore", "salt", 3, 1, 0.5), ("star_ore", "star_ore", "star_fragment", 2, 1, 0.4),
            ("mercury_stone", "mercury_stone", "quicksilver", 3, 1, 0.5), ("luminite_ore", "luminite_ore", "luminite", 3, 1, 0.5), ("prismatite_ore", "prismatite_ore", "prismatite", 2, 1, 0.4),
            ("storm_quartz_ore", "storm_quartz_ore", "storm_quartz", 3, 1, 0.5)):
        mill(n, what, out, count, (out, extra, chance), ether=0.8, time=120)
    # камень и земля
    mill("cobblestone", ["minecraft:cobblestone", "minecraft:cobbled_deepslate"], "minecraft:gravel", ether=0.15, time=50)
    mill("gravel", "minecraft:gravel", "minecraft:sand", 1, ("minecraft:flint", 1, 0.2), ether=0.15, time=50)
    mill("sandstone", ["minecraft:sandstone", "minecraft:smooth_sandstone", "minecraft:cut_sandstone", "minecraft:chiseled_sandstone"], "minecraft:sand", 4, ether=0.2, time=60)
    mill("red_sandstone", ["minecraft:red_sandstone", "minecraft:smooth_red_sandstone", "minecraft:cut_red_sandstone", "minecraft:chiseled_red_sandstone"], "minecraft:red_sand", 4, ether=0.2, time=60)
    mill("clay", "minecraft:clay", "minecraft:clay_ball", 4, ether=0.15, time=50)
    for n, out, count in (("quartz_block", "minecraft:quartz", 4), ("amethyst_block", "minecraft:amethyst_shard", 4), ("glowstone", "minecraft:glowstone_dust", 4),
                          ("prismarine", "minecraft:prismarine_shard", 4), ("nether_wart_block", "minecraft:nether_wart", 6), ("honeycomb_block", "minecraft:honeycomb", 4)):
        mill(n, f"minecraft:{n}", out, count, ether=0.2, time=60)
    # живое: кости, стебли, шерсть, краски
    mill("bone", "minecraft:bone", "minecraft:bone_meal", 5, ("minecraft:bone_meal", 1, 0.5), ether=0.2, time=50)
    mill("bone_block", "minecraft:bone_block", "minecraft:bone_meal", 9, ("minecraft:bone_meal", 3, 0.5), ether=0.4, time=80)
    mill("blaze_rod", "minecraft:blaze_rod", "minecraft:blaze_powder", 4, ("minecraft:blaze_powder", 1, 0.5), ether=0.4, time=80)
    mill("sugar_cane", "minecraft:sugar_cane", "minecraft:sugar", 2, ether=0.15, time=50)
    mill("wool", "#minecraft:wool", "minecraft:string", 4, ether=0.2, time=60)
    dyes = {"red": ("poppy", "red_tulip", "beetroot"), "yellow": ("dandelion", "arcanum:honey_bell"), "blue": ("cornflower",), "light_blue": ("blue_orchid",), "magenta": ("allium",),
            "light_gray": ("azure_bluet", "oxeye_daisy", "white_tulip"), "orange": ("orange_tulip", "torchflower"), "pink": ("pink_tulip", "pink_petals"), "white": ("lily_of_the_valley",),
            "black": ("wither_rose",), "brown": ("cocoa_beans",)}
    for c, flowers in dyes.items():
        mill(f"{c}_dye", [f if ":" in f else f"minecraft:{f}" for f in flowers], f"minecraft:{c}_dye", 2, (f"minecraft:{c}_dye", 1, 0.25), ether=0.15, time=50)
    for c, f in (("yellow", "sunflower"), ("magenta", "lilac"), ("red", "rose_bush"), ("pink", "peony"), ("cyan", "pitcher_plant")):
        mill(f"{c}_dye_from_{f}", f"minecraft:{f}", f"minecraft:{c}_dye", 4, (f"minecraft:{c}_dye", 1, 0.5), ether=0.2, time=60)
    for name, d in MILL.items():
        G.write(G.DATA / G.NS / "recipe" / "milling" / f"{name}.json", d)


def alloys():
    def alloy(name, parts, essences, out, count=1, ether=6, time=240):
        G.write(G.DATA / G.NS / "recipe" / "alloying" / f"{name}.json", {
            "type": "arcanum:alloying", "ingredients": [{**item(i), "count": n} for i, n in parts], **({"essences": {G.rl(k): v for k, v in essences.items()}} if essences else {}),
            "result": stack(out, count), "ether": ether, "time": time})
    alloy("starsilver", [("#c:ingots/iron", 2), ("star_fragment", 1)], {"metallum": 2, "lux": 2, "magia": 2}, "starsilver_ingot", 4)
    alloy("starsilver_from_glowstone", [("#c:ingots/iron", 2), ("minecraft:glowstone_dust", 4)], {"metallum": 4, "magia": 4}, "starsilver_ingot", 2)
    alloy("ether_steel", [("starsilver_ingot", 2), ("ash_iron_ingot", 1)], {"metallum": 24, "magia": 16, "potentia": 16, "ordo": 8}, "ether_steel_ingot", 2, 16, 400)
    alloy("void_matter", [("ether_steel_ingot", 2), ("void_dust", 1)], {"corruptio": 8, "vacuum": 8, "alienum": 4}, "void_matter_ingot", 2, 24, 500)
    alloy("netherite", [("minecraft:netherite_scrap", 3), ("#c:ingots/gold", 3)], {}, "minecraft:netherite_ingot", 1, 12, 400)


RESEARCH = {
    "machines/millstones": {
        "tab": "arcanum:machines", "position": [0, 2], "icon": {"item": "arcanum:rune_millstones"}, "parents": ["arcanum:artifacts/runic_workbench", "arcanum:basics/adept"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:grindstone"}, {"type": "scan", "target": "minecraft:hopper"}],
                    "pages": ["arcanum:machines/millstones/1", {"recipe": "arcanum:runic/rune_millstones"}, "arcanum:machines/millstones/2", "arcanum:machines/millstones/3"]}]},
    "machines/crushed_metal": {
        "tab": "arcanum:machines", "position": [2, 0], "icon": {"item": "arcanum:crushed_iron"}, "parents": ["arcanum:machines/millstones"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:crushed_iron", "amount": 16}], "pages": ["arcanum:machines/crushed_metal/1", "arcanum:machines/crushed_metal/2"]}],
        "rewards": {"points": {"arcanum:alchemy": {"observation": 5}}}},
    "machines/ether_furnace": {
        "tab": "arcanum:machines", "position": [2, 2], "icon": {"item": "arcanum:ether_furnace"}, "parents": ["arcanum:machines/millstones"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:blast_furnace"}, {"type": "craft", "item": "arcanum:rune_millstones"}],
                    "pages": ["arcanum:machines/ether_furnace/1", {"recipe": "arcanum:runic/ether_furnace"}, "arcanum:machines/ether_furnace/2"]}]},
    "machines/alloys": {
        "tab": "arcanum:machines", "position": [4, 0], "icon": {"item": "arcanum:starsilver_ingot"}, "parents": ["arcanum:machines/ether_furnace", "arcanum:alchemy/essence_tubes"],
        "stages": [{"requirements": [{"type": "craft", "item": "arcanum:ether_furnace"}, {"type": "item", "item": "arcanum:starsilver_ingot", "amount": 4}],
                    "pages": ["arcanum:machines/alloys/1", "arcanum:machines/alloys/2"]}],
        "rewards": {"points": {"arcanum:artifacts": {"theory": 5}}}},
}

RU = {
    "research.tab.arcanum.machines": "Машины",
    "block.arcanum.rune_millstones": "Рунные жернова",
    "block.arcanum.ether_furnace": "Эфирный горн",
    "block.arcanum.machine_part": "Часть машины",
    "item.arcanum.crushed_iron": "Молотое железо",
    "item.arcanum.crushed_gold": "Молотое золото",
    "item.arcanum.crushed_copper": "Молотая медь",
    "item.arcanum.crushed_ash_iron": "Молотое пепельное железо",
    "message.arcanum.machine.no_room": "Машине нужно свободное место: 3 на 3 блока и %s в высоту",
    "message.arcanum.machine.ether": "Эфир машины: %s / %s",
    "gui.arcanum.machine.idle": "Ждёт сырья",
    "gui.arcanum.machine.working": "Работает: %s%%",
    "gui.arcanum.machine.working_fast": "Работает вдвое быстрее: %s%%",
    "gui.arcanum.machine.no_ether": "Не хватает эфира",
    "gui.arcanum.machine.no_essence": "Ждёт эссенций из трубок",
    "gui.arcanum.machine.full": "Некуда класть готовое",
    "gui.arcanum.machine.stopped": "Остановлена красным камнем",
    "gui.arcanum.machine.ether_hint": "Берёт понемногу из ауры, быстрее рядом с проснувшимся Сердцем башни. Можно налить посохом.",
    "gui.arcanum.machine.help_hint": "Помощница. Подведите её трубкой, и машина станет работать вдвое быстрее.",
    "gui.arcanum.machine.essence_hint": "Для сплава. Горн сам тянет их из трубок.",
    "jei.arcanum.milling": "Помол в жерновах",
    "jei.arcanum.alloying": "Сплавы в горне",
    "jei.arcanum.machine.ether": "Эфир: %s",
    "jei.arcanum.machine.chance": "Вероятность: %s%%",
    "research.arcanum.machines.millstones": "Рунные жернова",
    "research.arcanum.machines.millstones.desc": "Пусть мелет камень, а не рука.",
    "research.arcanum.machines.crushed_metal": "Молотый металл",
    "research.arcanum.machines.crushed_metal.desc": "Из той же жилы больше слитков.",
    "research.arcanum.machines.ether_furnace": "Эфирный горн",
    "research.arcanum.machines.ether_furnace.desc": "Огонь, которому не нужен уголь.",
    "research.arcanum.machines.alloys": "Сплавы горна",
    "research.arcanum.machines.alloys.desc": "Металлы смешиваются сами, если их правильно попросить.",
    "journal.arcanum.machines.millstones.1": "Точило и воронка подсказали мне, что работу можно поручить камню. Два гранитных катка ходят по кругу в чаше и перетирают всё, что упадёт в медный цветок. Угля им не нужно, только эфир.",
    "journal.arcanum.machines.millstones.2": "Жернова занимают **3 на 3 блока** и три в высоту, части встанут на места сами. Сырьё можно положить в окне, бросить в цветок или подать воронкой с любой стороны. Готовое сыплется в лоток спереди: поставьте туда сундук, и он будет наполняться без вас.",
    "journal.arcanum.machines.millstones.3": "Эфир жернова берут из ауры понемногу и никогда не осушают её до дна. Рядом с проснувшимся Сердцем башни он копится быстрее, а в спешке можно налить его посохом. В чашу сбоку подведите трубкой **Движение**: одной капли хватает на четыре помола, и идут они вдвое быстрее. Сигнал красного камня останавливает машину.",
    "journal.arcanum.machines.crushed_metal.1": "Из куска сырого железа печь делает один слиток. Жернова дают из него порцию молотого металла, а через раз и вторую. Каждая порция плавится в целый слиток.",
    "journal.arcanum.machines.crushed_metal.2": "Ещё щедрее целая руда, добытая шёлковым касанием: две порции наверняка и третья через раз. Так же выгодно молоть алмазную, звёздную и любую другую руду. А ещё жернова делают из булыжника гравий, из гравия песок, из костей муку, из цветов краску.",
    "journal.arcanum.machines.ether_furnace.1": "Горн сложен из глины, как печь гончара, только вместо угля в нём горит эфир. Он плавит всё, что умеет обычная печь, но **по восемь предметов за раз**. Мехи дышат сами.",
    "journal.arcanum.machines.ether_furnace.2": "Горну нужно место 3 на 3 блока и четыре в высоту. Сырьё бросайте в устье, кладите в окне или подавайте воронкой, готовое он выложит в сундук перед собой. Поставьте жернова лотком к горну, а перед горном сундук, и руда сама станет слитками. **Пламя** из трубки ускоряет плавку вдвое.",
    "journal.arcanum.machines.alloys.1": "Если в горне лежат части сплава, он сварит сплав, а не слитки по отдельности. Нужные эссенции он тянет из трубок сам, как алтарь. Два слитка железа и звёздный осколок дают **четыре** слитка Звёздного серебра, а эссенций уходит вчетверо меньше, чем в тигле.",
    "journal.arcanum.machines.alloys.2": "Эфирная сталь получается из двух слитков Звёздного серебра и слитка пепельного железа, эссенций уходит меньше, чем в тигле. Пустотная материя просит два слитка Эфирной стали и пустотную пыль. Даже незерит здесь дешевле: три обломка и три слитка золота.",
}

EN = {
    "research.tab.arcanum.machines": "Machines",
    "block.arcanum.rune_millstones": "Rune Millstones",
    "block.arcanum.ether_furnace": "Ether Furnace",
    "block.arcanum.machine_part": "Machine Part",
    "item.arcanum.crushed_iron": "Crushed Iron",
    "item.arcanum.crushed_gold": "Crushed Gold",
    "item.arcanum.crushed_copper": "Crushed Copper",
    "item.arcanum.crushed_ash_iron": "Crushed Ash Iron",
    "message.arcanum.machine.no_room": "The machine needs free space: 3 by 3 blocks and %s high",
    "message.arcanum.machine.ether": "Machine ether: %s / %s",
    "gui.arcanum.machine.idle": "Waiting for materials",
    "gui.arcanum.machine.working": "Working: %s%%",
    "gui.arcanum.machine.working_fast": "Working twice as fast: %s%%",
    "gui.arcanum.machine.no_ether": "Not enough ether",
    "gui.arcanum.machine.no_essence": "Waiting for essences from tubes",
    "gui.arcanum.machine.full": "No room for the results",
    "gui.arcanum.machine.stopped": "Stopped by redstone",
    "gui.arcanum.machine.ether_hint": "Draws a little from the aura, faster near an awakened Tower Heart. You can pour it in with a staff.",
    "gui.arcanum.machine.help_hint": "The helper. Bring it by tube and the machine works twice as fast.",
    "gui.arcanum.machine.essence_hint": "For the alloy. The furnace pulls them from tubes by itself.",
    "jei.arcanum.milling": "Milling",
    "jei.arcanum.alloying": "Furnace Alloys",
    "jei.arcanum.machine.ether": "Ether: %s",
    "jei.arcanum.machine.chance": "Chance: %s%%",
    "research.arcanum.machines.millstones": "Rune Millstones",
    "research.arcanum.machines.millstones.desc": "Let the stone grind, not the hand.",
    "research.arcanum.machines.crushed_metal": "Crushed Metal",
    "research.arcanum.machines.crushed_metal.desc": "More ingots from the same vein.",
    "research.arcanum.machines.ether_furnace": "Ether Furnace",
    "research.arcanum.machines.ether_furnace.desc": "A fire that needs no coal.",
    "research.arcanum.machines.alloys": "Furnace Alloys",
    "research.arcanum.machines.alloys.desc": "Metals mix on their own if you ask them properly.",
    "journal.arcanum.machines.millstones.1": "The grindstone and the hopper gave me an idea: stone can do the work. Two granite rollers circle in a basin and grind whatever falls into the copper flower. They need no coal, only ether.",
    "journal.arcanum.machines.millstones.2": "The millstones take **3 by 3 blocks** and three in height; the parts settle into place by themselves. Put materials in through the window, throw them into the flower or feed them with a hopper from any side. The results pour into the chute in front: put a chest there and it fills without you.",
    "journal.arcanum.machines.millstones.3": "The millstones take ether from the aura little by little and never drain it dry. Near an awakened Tower Heart it gathers faster, and in a hurry you can pour it in with a staff. Bring **Motion** to the side bowl by tube: one drop makes the next four grinds twice as fast. A redstone signal stops the machine.",
    "journal.arcanum.machines.crushed_metal.1": "A furnace makes one ingot from a piece of raw iron. The millstones turn it into a portion of crushed metal, and every other time into two. Each portion smelts into a whole ingot.",
    "journal.arcanum.machines.crushed_metal.2": "A whole ore block mined with silk touch is more generous still: two portions for sure and a third every other time. Diamond, star and any other ore is worth grinding too. The millstones also turn cobblestone into gravel, gravel into sand, bones into meal and flowers into dye.",
    "journal.arcanum.machines.ether_furnace.1": "The furnace is built of clay like a potter's kiln, but it burns ether instead of coal. It smelts everything an ordinary furnace can, only **eight items at a time**. The bellows breathe by themselves.",
    "journal.arcanum.machines.ether_furnace.2": "The furnace needs 3 by 3 blocks and four in height. Throw materials into the mouth, put them in through the window or feed them with a hopper; it lays the results into a chest in front of it. Set the millstones with their chute to the furnace and a chest before the furnace, and ore turns into ingots by itself. **Flame** from a tube makes smelting twice as fast.",
    "journal.arcanum.machines.alloys.1": "If the parts of an alloy lie in the furnace, it makes the alloy rather than separate ingots. It pulls the essences it needs from tubes by itself, like the altar. Two iron ingots and a star fragment give **four** starsilver ingots and take a quarter of the essences the crucible would.",
    "journal.arcanum.machines.alloys.2": "Ether steel comes from two starsilver ingots and an ash iron ingot, and takes fewer essences than in the crucible. Void matter asks for two ether steel ingots and void dust. Even netherite is cheaper here: three scraps and three gold ingots.",
}

GUIDE = {
    "ru_ru": {"id": "machines", "icon": "arcanum:rune_millstones", "title": "Большие машины", "content": [
        "Машины размером с комнату, которые работают на эфире и без вас.",
        {"items": ["arcanum:rune_millstones", "arcanum:ether_furnace"]},
        "**Поставить.** Нужно место 3 на 3 блока, жерновам три блока в высоту, горну четыре. Машина встаёт лицом к вам и собирается сама. Сломаете любую часть, и она вернётся одним предметом вместе с тем, что внутри.",
        "**Подать сырьё.** Положите в окне, бросьте в медный цветок или в устье, подведите воронку с любой стороны. Готовое машина сама кладёт в сундук или другую машину **прямо перед собой**.",
        {"h": "Рунные жернова"},
        "Мелют по два предмета. Сырой металл даёт в полтора раза больше слитков, руда целиком ещё больше.",
        {"items": ["arcanum:crushed_iron", "arcanum:crushed_gold", "arcanum:crushed_copper", "arcanum:crushed_ash_iron"]},
        {"h": "Эфирный горн"},
        "Плавит по восемь предметов сразу и варит сплавы: Звёздное серебро, Эфирную сталь, Пустотную материю, незерит. Эссенции для сплава берёт из трубок.",
        {"h": "Эфир и помощницы"},
        "**Эфир** копится из ауры, запас 100. Быстрее рядом с проснувшимся Сердцем башни или из посоха.",
        "**Помощница** ускоряет машину вдвое: Движение для жерновов, Пламя для горна. Подведите её трубкой.",
        {"tip": "Самая простая линия: воронка с рудой, жернова, лотком к ним горн, перед горном сундук."},
        {"tip": "Сигнал красного камня останавливает машину, а компаратор показывает, сколько гнёзд готового занято."}]},
    "en_us": {"id": "machines", "icon": "arcanum:rune_millstones", "title": "Great Machines", "content": [
        "Room-sized machines that run on ether and work without you.",
        {"items": ["arcanum:rune_millstones", "arcanum:ether_furnace"]},
        "**Placing.** They need 3 by 3 blocks; the millstones are three blocks high, the furnace four. A machine faces you and puts itself together. Break any part and it comes back as one item together with everything inside.",
        "**Feeding.** Put materials in through the window, throw them into the copper flower or the mouth, or bring a hopper to any side. The machine puts the results into a chest or another machine **right in front of it**.",
        {"h": "Rune Millstones"},
        "Grind two items at a time. Raw metal gives one and a half times more ingots, a whole ore block even more.",
        {"items": ["arcanum:crushed_iron", "arcanum:crushed_gold", "arcanum:crushed_copper", "arcanum:crushed_ash_iron"]},
        {"h": "Ether Furnace"},
        "Smelts eight items at once and makes alloys: starsilver, ether steel, void matter, netherite. It takes the essences for an alloy from tubes.",
        {"h": "Ether and helpers"},
        "**Ether** gathers from the aura, up to 100. It is faster near an awakened Tower Heart or from a staff.",
        "**A helper** makes a machine twice as fast: Motion for the millstones, Flame for the furnace. Bring it by tube.",
        {"tip": "The simplest line: a hopper with ore, the millstones, a furnace at their chute and a chest in front of the furnace."},
        {"tip": "A redstone signal stops a machine, and a comparator shows how many result slots are taken."}]},
}


def blocks():
    st, mb, mi = G.ASSETS / "blockstates", G.ASSETS / "models" / "block", G.ASSETS / "models" / "item"
    # машины рисует MachineRenderer, модель нужна только частицам
    for n, tex in MACHINES.items():
        G.write(mb / f"{n}.json", {"textures": {"particle": tex}})
        G.write(st / f"{n}.json", {"variants": {"": {"model": f"arcanum:block/{n}"}}})
        G.write(G.DATA / G.NS / "loot_table" / "blocks" / f"{n}.json", {"type": "minecraft:block", "pools": [
            {"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"arcanum:{n}"}], "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    G.write(st / "machine_part.json", {"variants": {"": {"model": "arcanum:block/rune_millstones"}}})
    for n in [*MACHINES, *(f"crushed_{m}" for m in CRUSHED)]:
        G.write(mi / f"{n}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{n}"}})
    ids = [f"arcanum:{n}" for n in MACHINES] + ["arcanum:machine_part"]
    G.tag("minecraft/tags/block/mineable/pickaxe", *ids)
    G.tag("c/tags/block/relocation_not_supported", *ids)


def metals():
    rec = G.DATA / G.NS / "recipe"
    for m, (ingot, xp, essences) in CRUSHED.items():
        G.tag(f"c/tags/item/dusts/{m}", f"arcanum:crushed_{m}")
        G.tag("c/tags/item/dusts", f"#c:dusts/{m}")
        for kind, t in (("smelting", 200), ("blasting", 100)):
            G.write(rec / f"{ingot.split(':')[1]}_from_{kind}_crushed_{m}.json", {"type": f"minecraft:{kind}", "category": "misc", "cookingtime": t, "experience": xp,
                                                                                "ingredient": {"item": f"arcanum:crushed_{m}"}, "result": {"id": ingot}})
    p = G.DATA / G.NS / G.NS / "essences" / "items" / "arcanum.json"
    d = json.loads(p.read_text(encoding="utf-8"))
    for m, (_, _, essences) in CRUSHED.items():
        e = {"target": f"arcanum:crushed_{m}", "essences": {G.rl(k): v for k, v in essences.items()}}
        old = next((x for x in d["entries"] if x["target"] == e["target"]), None)
        if old:
            old.update(e)
        else:
            d["entries"].append(e)
    G.write(p, d)


def recipes():
    rec = G.DATA / G.NS / "recipe" / "runic"
    G.write(rec / "rune_millstones.json", {
        "type": "arcanum:runic", "research": "arcanum:machines/millstones", "ether": 25, "crystals": {"arcanum:motus": 1, "arcanum:saxum": 1}, "pattern": ["CHC", "GSG", "AAA"],
        "key": {"C": {"tag": "c:ingots/copper"}, "H": {"item": "minecraft:hopper"}, "G": {"item": "minecraft:grindstone"}, "S": {"item": "arcanum:starsilver_ingot"},
                "A": {"item": "minecraft:polished_andesite"}}, "result": {"id": "arcanum:rune_millstones"}})
    G.write(rec / "ether_furnace.json", {
        "type": "arcanum:runic", "research": "arcanum:machines/ether_furnace", "ether": 35, "crystals": {"arcanum:ignis": 1, "arcanum:metallum": 1}, "pattern": ["BCB", "SFS", "DMD"],
        "key": {"B": {"item": "minecraft:bricks"}, "C": {"tag": "c:ingots/copper"}, "S": {"item": "arcanum:starsilver_ingot"}, "F": {"item": "minecraft:blast_furnace"},
                "D": {"item": "minecraft:polished_deepslate"}, "M": {"item": "minecraft:magma_block"}}, "result": {"id": "arcanum:ether_furnace"}})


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
    metals()
    milling()
    alloys()
    recipes()
    texts()
    print("machines 4.132: ok, помол:", len(MILL))
