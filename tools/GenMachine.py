"""Большие машины (п. 4.132–4.134): модели-заглушки, добыча, рецепты помола и сплавов, молотые металлы, вкладка журнала «Машины»,
переводы, глава гайда. Модели — GenArt + GenGeo + AO, значки — GenItems, звуки — GenSounds.
Запуск из корня мода: python tools/GenMachine.py (повторный запуск ничего не дублирует)."""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402

MACHINES = {"rune_millstones": "minecraft:block/andesite", "ether_furnace": "minecraft:block/bricks", "assembly_stand": "minecraft:block/dark_oak_planks",
            "ore_caller": "minecraft:block/andesite", "rune_reaper": "minecraft:block/moss_block"}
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
                    "pages": ["arcanum:machines/millstones/1", {"recipe": "arcanum:runic/architect_mallet"}, "arcanum:machines/millstones/mallet", {"build": "arcanum:rune_millstones"}, {"recipe": "arcanum:moon_marble"},
                              "arcanum:machines/millstones/2", "arcanum:machines/millstones/3"]}]},
    "machines/crushed_metal": {
        "tab": "arcanum:machines", "position": [2, 0], "icon": {"item": "arcanum:crushed_iron"}, "parents": ["arcanum:machines/millstones"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:crushed_iron", "amount": 16}], "pages": ["arcanum:machines/crushed_metal/1", "arcanum:machines/crushed_metal/2"]}],
        "rewards": {"points": {"arcanum:alchemy": {"observation": 5}}}},
    "machines/ether_furnace": {
        "tab": "arcanum:machines", "position": [2, 2], "icon": {"item": "arcanum:ether_furnace"}, "parents": ["arcanum:machines/millstones"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:blast_furnace"}, {"type": "craft", "item": "arcanum:rune_millstones"}],
                    "pages": ["arcanum:machines/ether_furnace/1", {"build": "arcanum:ether_furnace"}, {"recipe": "arcanum:arcane_shingles"}, {"recipe": "arcanum:hive_censer"}, "arcanum:machines/ether_furnace/2"]}]},
    "machines/alloys": {
        "tab": "arcanum:machines", "position": [4, 0], "icon": {"item": "arcanum:starsilver_ingot"}, "parents": ["arcanum:machines/ether_furnace", "arcanum:alchemy/essence_tubes"],
        "stages": [{"requirements": [{"type": "craft", "item": "arcanum:ether_furnace"}, {"type": "item", "item": "arcanum:starsilver_ingot", "amount": 4}],
                    "pages": ["arcanum:machines/alloys/1", "arcanum:machines/alloys/2"]}],
        "rewards": {"points": {"arcanum:artifacts": {"theory": 5}}}},
    "machines/thread_reel": {
        "tab": "arcanum:machines", "position": [2, 4], "icon": {"item": "arcanum:thread_reel"}, "parents": ["arcanum:machines/millstones"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:loom"}, {"type": "item", "item": "minecraft:string", "amount": 16}],
                    "pages": ["arcanum:machines/thread_reel/1", {"recipe": "arcanum:runic/thread_reel"}, "arcanum:machines/thread_reel/2"]}]},
    "machines/assembly_stand": {
        "tab": "arcanum:machines", "position": [4, 3], "icon": {"item": "arcanum:assembly_stand"}, "parents": ["arcanum:machines/ether_furnace", "arcanum:machines/thread_reel"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:crafter"}, {"type": "craft", "item": "arcanum:ether_furnace"}],
                    "pages": ["arcanum:machines/assembly_stand/1", {"build": "arcanum:assembly_stand"}, "arcanum:machines/assembly_stand/2", {"recipe": "arcanum:blueprint"},
                              "arcanum:machines/assembly_stand/3"]}],
        "rewards": {"points": {"arcanum:artifacts": {"theory": 5}}}},
    "machines/ore_caller": {
        "tab": "arcanum:machines", "position": [0, 0], "icon": {"item": "arcanum:ore_caller"}, "parents": ["arcanum:machines/crushed_metal"],
        "stages": [{"requirements": [{"type": "scan", "target": "minecraft:bell"}, {"type": "craft", "item": "arcanum:rune_millstones"}],
                    "pages": ["arcanum:machines/ore_caller/1", {"build": "arcanum:ore_caller"}, "arcanum:machines/ore_caller/2", "arcanum:machines/ore_caller/3"]}],
        "rewards": {"points": {"arcanum:artifacts": {"observation": 5}}}},
    "machines/manufactory": {
        "tab": "arcanum:machines", "position": [6, 2], "icon": {"item": "arcanum:tower_heart"}, "parents": ["arcanum:machines/alloys", "arcanum:machines/assembly_stand"],
        "stages": [{"requirements": [{"type": "craft", "item": "arcanum:ore_caller"}, {"type": "craft", "item": "arcanum:assembly_stand"}, {"type": "item", "item": "arcanum:ether_steel_ingot", "amount": 4}],
                    "pages": ["arcanum:machines/manufactory/1", "arcanum:machines/manufactory/2", "arcanum:machines/manufactory/3"]}],
        "rewards": {"points": {"arcanum:artifacts": {"theory": 10}, "arcanum:alchemy": {"theory": 5}}}},
}

RU = {
    "item.arcanum.architect_mallet": "Молоток зодчего",
    "item.arcanum.architect_mallet.hint1": "По земле: показать, какие блоки куда ставить",
    "item.arcanum.architect_mallet.hint2": "По готовой постройке: собрать из неё машину",
    "item.arcanum.architect_mallet.hint3": "Крадучись: другая машина. В воздух: убрать чертёж",
    "message.arcanum.mallet.kind": "%s: поставьте по чертежу блоков: %s",
    "message.arcanum.mallet.progress": "%s: стоит %s из %s",
    "message.arcanum.mallet.wrong": "%s: стоит %s из %s, лишних или чужих блоков: %s",
    "message.arcanum.mallet.ready": "Всё на месте. Ударьте по постройке молотком",
    "message.arcanum.mallet.done": "Собрано: %s",
    "message.arcanum.mallet.unknown": "Сначала изучите в журнале: %s",
    "message.arcanum.mallet.none": "Молотку пока нечего строить: изучите в журнале Рунные жернова",
    "message.arcanum.mallet.cleared": "Чертёж убран",
    "hud.arcanum.build.left": "Осталось блоков: %s",
    "hud.arcanum.build.bad": "Уберите лишние: %s",
    "hud.arcanum.build.ready": "Ударьте молотком",
    "hud.arcanum.build.any.copper": "Резная медь, любая",
    "hud.arcanum.build.any.planks": "Доски волшебного дерева",
    "hud.arcanum.build.any.log": "Брёвна волшебного дерева",
    "hud.arcanum.build.any.piston": "Поршень, любой",
    "hud.arcanum.build.any.wool": "Шерсть, любая",
    "hud.arcanum.build.any.gem": "Самоцветная глыба, любая",
    "gui.arcanum.build.title": "Постройка, блоков: %s",
    "jei.arcanum.build": "Постройка машин",
    "journal.arcanum.machines.millstones.mallet": "Такую громаду не поднять с верстака, её **строят**. Ударьте Молотком зодчего по земле, и на ней проступит призрачный чертёж. Поставьте блоки туда, где он их показывает: поворачивать их не нужно. Красным светятся лишние. Когда всё встанет на места, ударьте по постройке ещё раз, и камни сами сложатся в машину. Кирпичи, колонну и резные плиты пилят из **лунного мрамора** на камнерезе.",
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
    "gui.arcanum.machine.no_plan": "Ждёт чертежа",
    "gui.arcanum.machine.plan_hint": "Сюда кладут записанный чертёж. Без него стан не знает, что собирать.",
    "message.arcanum.machine.plan": "На пюпитре: %s",
    "block.arcanum.ore_caller": "Рудный зов",
    "gui.arcanum.machine.listening": "Слушает породу",
    "gui.arcanum.machine.dry": "Руды под колодцем нет",
    "gui.arcanum.machine.calling": "Зовёт: %s, глубина %s",
    "gui.arcanum.machine.calling_fast": "Зовёт вдвое быстрее: %s, глубина %s",
    "gui.arcanum.machine.sample_hint": "Образец: руда, слиток или самоцвет. Машина будет звать только такую руду. Без образцов зовёт любую.",
    "block.arcanum.assembly_stand": "Сборочный стан",
    "block.arcanum.thread_reel": "Нитевод",
    "item.arcanum.blueprint": "Чертёж",
    "item.arcanum.blueprint.of": "Чертёж: %s",
    "item.arcanum.blueprint.blank": "Чистый лист. Откройте и разложите рецепт, вещи при этом не тратятся.",
    "item.arcanum.blueprint.clear": "Крадучись и использовать: стереть",
    "gui.arcanum.blueprint.empty": "Щёлкайте вещами по клеткам",
    "gui.arcanum.blueprint.none": "Такого рецепта нет",
    "gui.arcanum.blueprint.ok": "Записано",
    "gui.arcanum.blueprint.runic": "Записан рунический рецепт",
    "gui.arcanum.blueprint.unknown": "Сначала изучите запись в журнале",
    "gui.arcanum.blueprint.forbidden": "Запретное стану не доверить",
    "message.arcanum.reel.take": "Нить у вас в руке. Коснитесь другого нитевода, до %s блоков",
    "message.arcanum.reel.dropped": "Нить отпущена",
    "message.arcanum.reel.far": "Слишком далеко: нить тянется на %s блоков",
    "message.arcanum.reel.linked": "Нить протянута",
    "message.arcanum.reel.cleared": "Нить и образец сняты",
    "message.arcanum.reel.nothing": "Нитевод и так свободен",
    "message.arcanum.reel.filter": "Нитевод возьмёт только это: %s",
    "hud.arcanum.reel.end": "Конец нити: кладёт в блок за собой",
    "hud.arcanum.reel.link": "Тянет вещи, длина нити: %s",
    "hud.arcanum.reel.stuck": "Некуда класть: вещи ждут на нити",
    "hud.arcanum.reel.filter": "Только: %s",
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
    "research.arcanum.machines.thread_reel": "Нитевод",
    "research.arcanum.machines.thread_reel.desc": "Пусть вещи ходят сами.",
    "research.arcanum.machines.assembly_stand": "Сборочный стан",
    "research.arcanum.machines.assembly_stand.desc": "Две латунные руки, которые не устают.",
    "research.arcanum.machines.manufactory": "Арканная мануфактура",
    "research.arcanum.machines.manufactory.desc": "Мастерская, в которой мастеру остаётся пить чай.",
    "research.arcanum.machines.ore_caller": "Рудный зов",
    "research.arcanum.machines.ore_caller.desc": "Не ходите за рудой. Пусть она придёт сама.",
    "journal.arcanum.machines.thread_reel.1": "Ткацкий станок научил меня, что нить может носить челнок. Эфирная нить носит всё что угодно: вещи скользят по ней от катушки к катушке, над полом и сквозь пустоту.",
    "journal.arcanum.machines.thread_reel.2": "Посадите нитевод на сундук или машину, коснитесь его, потом коснитесь второго, **не дальше 16 блоков**. Первый берёт вещи из своего блока, второй кладёт в свой. Нитевод на простой стене передаёт дальше: так нить обходит углы. Касание вещью ставит **образец**, и тогда нитевод берёт только её. Крадучись касаются, чтобы снять нить, а сигнал красного камня её останавливает.",
    "journal.arcanum.machines.assembly_stand.1": "Автоматический верстак умеет складывать вещи, но не понимает, что делает. Стан понимает: он читает **чертёж** и двумя латунными руками сшивает детали эфирной нитью.",
    "journal.arcanum.machines.assembly_stand.2": "Возьмите чертёж в руку, откройте и разложите рецепт щелчками, вещи при этом не тратятся. Записать можно рецепт верстака и **рунический**, если вы его изучили. Готовый чертёж положите на пюпитр: коснитесь им стана.",
    "journal.arcanum.machines.assembly_stand.3": "Стан примет только то, что нужно по чертежу, и сам разберёт, что можно заменить: любые доски вместо дубовых. Для рунических рецептов вместо кристаллов он тянет из трубок эссенции, **восемь единиц за кристалл**, а посох ему не нужен. Помогает ему **Порядок**. Пустые вёдра и склянки он вернёт вместе с готовым.",
    "journal.arcanum.machines.manufactory.1": "Однажды утром я спустился в мастерскую и понял, что меня там не ждут. Рудный зов тянул глыбы, жернова мололи их, горн лил слитки, а стан сшивал из них засовы для нового сундука. Я сел и заварил чай.",
    "journal.arcanum.machines.manufactory.2": "**Линия.** Рудный зов, перед его лотком жернова, перед ними горн: каждая машина сама кладёт готовое в следующую. От горна к стану и дальше к сундукам пусть носит нитевод. Поставьте образец на каждую нить, и вещи сами разойдутся по своим сундукам.",
    "journal.arcanum.machines.manufactory.3": "**Эфир.** Четыре машины вместе берут из ауры заметно больше одной. Расставьте их подальше друг от друга или живите рядом с проснувшимся **Сердцем башни**: оно питает всех. **Помощниц** удобно держать в банках и вести к чашам одной трубкой.",
    "journal.arcanum.machines.ore_caller.1": "Ударьте в колокол и приложите ухо к скале. Пустая порода отвечает глухо, а руда звенит в ответ. Значит, её можно позвать. Я поставил над колодцем три старых камня и подвесил между ними отвес.",
    "journal.arcanum.machines.ore_caller.2": "Отвес слышит породу под собой, квадрат **25 на 25 блоков**, до самого дна мира. Верхние жилы он зовёт первыми. Руда всплывает целой глыбой, как от шёлкового касания, а на её месте остаётся обычный камень, так что пещер под домом не появится. Чем крепче и глубже руда, тем больше уходит времени и эфира.",
    "journal.arcanum.machines.ore_caller.3": "Положите в окне до трёх **образцов**: руду, слиток или самоцвет, и отвес позовёт только их. Без образцов он тянет всё подряд, даже руду, поставленную вами. **Земля** из трубки ускоряет зов вдвое. Поставьте перед лотком жернова, за ними горн и сундук, и слитки пойдут прямо из недр.",
    "journal.arcanum.machines.millstones.1": "Точило и воронка подсказали мне, что работу можно поручить камню. Два каменных катка ходят по кругу в чаше и перетирают всё, что упадёт в медный раструб. Угля им не нужно, только эфир.",
    "journal.arcanum.machines.millstones.2": "Жернова занимают **3 на 3 блока** и три в высоту. Сломайте любую часть, и они вернутся одним предметом: его можно поставить в другом месте уже целиком. Сырьё можно положить в окне, бросить в раструб или подать воронкой с любой стороны. Готовое сыплется в лоток спереди: поставьте туда сундук, и он будет наполняться без вас.",
    "journal.arcanum.machines.millstones.3": "Эфир жернова берут из ауры понемногу и никогда не осушают её до дна. Рядом с проснувшимся Сердцем башни он копится быстрее, а в спешке можно налить его посохом. В чашу сбоку подведите трубкой **Движение**: одной капли хватает на четыре помола, и идут они вдвое быстрее. Сигнал красного камня останавливает машину.",
    "journal.arcanum.machines.crushed_metal.1": "Из куска сырого железа печь делает один слиток. Жернова дают из него порцию молотого металла, а через раз и вторую. Каждая порция плавится в целый слиток.",
    "journal.arcanum.machines.crushed_metal.2": "Ещё щедрее целая руда, добытая шёлковым касанием: две порции наверняка и третья через раз. Так же выгодно молоть алмазную, звёздную и любую другую руду. А ещё жернова делают из булыжника гравий, из гравия песок, из костей муку, из цветов краску.",
    "journal.arcanum.machines.ether_furnace.1": "Горн сложен из кирпича, как печь гончара, только вместо угля в нём горит эфир. Он плавит всё, что умеет обычная печь, но **по восемь предметов за раз**. Мехи дышат сами.",
    "journal.arcanum.machines.ether_furnace.2": "Горну нужно место 3 на 3 блока и четыре в высоту. Сырьё бросайте в устье, кладите в окне или подавайте воронкой, готовое он выложит в сундук перед собой. Поставьте жернова лотком к горну, а перед горном сундук, и руда сама станет слитками. **Пламя** из трубки ускоряет плавку вдвое.",
    "journal.arcanum.machines.alloys.1": "Если в горне лежат части сплава, он сварит сплав, а не слитки по отдельности. Нужные эссенции он тянет из трубок сам, как алтарь. Два слитка железа и звёздный осколок дают **четыре** слитка Звёздного серебра, а эссенций уходит вчетверо меньше, чем в тигле.",
    "journal.arcanum.machines.alloys.2": "Эфирная сталь получается из двух слитков Звёздного серебра и слитка пепельного железа, эссенций уходит меньше, чем в тигле. Пустотная материя просит два слитка Эфирной стали и пустотную пыль. Даже незерит здесь дешевле: три обломка и три слитка золота.",
}

EN = {
    "item.arcanum.architect_mallet": "Architect's Mallet",
    "item.arcanum.architect_mallet.hint1": "On the ground: show which blocks go where",
    "item.arcanum.architect_mallet.hint2": "On a finished build: turn it into a machine",
    "item.arcanum.architect_mallet.hint3": "Sneaking: another machine. In the air: remove the plan",
    "message.arcanum.mallet.kind": "%s: follow the plan, blocks: %s",
    "message.arcanum.mallet.progress": "%s: %s of %s in place",
    "message.arcanum.mallet.wrong": "%s: %s of %s in place, extra or wrong blocks: %s",
    "message.arcanum.mallet.ready": "Everything is in place. Strike the build with the mallet",
    "message.arcanum.mallet.done": "Assembled: %s",
    "message.arcanum.mallet.unknown": "Study this in the journal first: %s",
    "message.arcanum.mallet.none": "The mallet has nothing to build yet: study the Rune Millstones in the journal",
    "message.arcanum.mallet.cleared": "Plan removed",
    "hud.arcanum.build.left": "Blocks left: %s",
    "hud.arcanum.build.bad": "Remove extra blocks: %s",
    "hud.arcanum.build.ready": "Strike with the mallet",
    "hud.arcanum.build.any.copper": "Any cut copper",
    "hud.arcanum.build.any.planks": "Magical wood planks",
    "hud.arcanum.build.any.log": "Magical wood logs",
    "hud.arcanum.build.any.piston": "Any piston",
    "hud.arcanum.build.any.wool": "Any wool",
    "hud.arcanum.build.any.gem": "Any gem block",
    "gui.arcanum.build.title": "Structure, blocks: %s",
    "jei.arcanum.build": "Building Machines",
    "journal.arcanum.machines.millstones.mallet": "A thing this size cannot be lifted off a workbench, it has to be **built**. Strike the ground with the Architect's Mallet and a ghostly plan appears on it. Put blocks where it shows them; there is no need to turn them. Extra ones glow red. When everything is in place, strike the build once more, and the stones fold into a machine by themselves. Bricks, pillars and chiseled slabs are cut from **moon marble** on a stonecutter.",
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
    "gui.arcanum.machine.no_plan": "Waiting for a blueprint",
    "gui.arcanum.machine.plan_hint": "A written blueprint goes here. Without it the stand does not know what to make.",
    "message.arcanum.machine.plan": "On the lectern: %s",
    "block.arcanum.ore_caller": "Ore Caller",
    "gui.arcanum.machine.listening": "Listening to the rock",
    "gui.arcanum.machine.dry": "No ore under the well",
    "gui.arcanum.machine.calling": "Calling: %s, depth %s",
    "gui.arcanum.machine.calling_fast": "Calling twice as fast: %s, depth %s",
    "gui.arcanum.machine.sample_hint": "A sample: an ore, an ingot or a gem. The machine will call only such ore. Without samples it calls any.",
    "block.arcanum.assembly_stand": "Assembly Stand",
    "block.arcanum.thread_reel": "Thread Reel",
    "item.arcanum.blueprint": "Blueprint",
    "item.arcanum.blueprint.of": "Blueprint: %s",
    "item.arcanum.blueprint.blank": "A blank sheet. Open it and lay out a recipe; no items are spent.",
    "item.arcanum.blueprint.clear": "Sneak and use to erase",
    "gui.arcanum.blueprint.empty": "Click the cells with items",
    "gui.arcanum.blueprint.none": "There is no such recipe",
    "gui.arcanum.blueprint.ok": "Written down",
    "gui.arcanum.blueprint.runic": "Runic recipe written down",
    "gui.arcanum.blueprint.unknown": "Study its journal entry first",
    "gui.arcanum.blueprint.forbidden": "The stand must not make forbidden things",
    "message.arcanum.reel.take": "The thread is in your hand. Touch another reel, up to %s blocks away",
    "message.arcanum.reel.dropped": "The thread is let go",
    "message.arcanum.reel.far": "Too far: the thread reaches %s blocks",
    "message.arcanum.reel.linked": "The thread is stretched",
    "message.arcanum.reel.cleared": "The thread and the sample are removed",
    "message.arcanum.reel.nothing": "The reel is already free",
    "message.arcanum.reel.filter": "The reel will take only this: %s",
    "hud.arcanum.reel.end": "End of the thread: puts items into the block behind it",
    "hud.arcanum.reel.link": "Pulls items, thread length: %s",
    "hud.arcanum.reel.stuck": "Nowhere to put items: they wait on the thread",
    "hud.arcanum.reel.filter": "Only: %s",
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
    "research.arcanum.machines.thread_reel": "Thread Reel",
    "research.arcanum.machines.thread_reel.desc": "Let things walk on their own.",
    "research.arcanum.machines.assembly_stand": "Assembly Stand",
    "research.arcanum.machines.assembly_stand.desc": "Two brass arms that never tire.",
    "research.arcanum.machines.manufactory": "The Arcane Manufactory",
    "research.arcanum.machines.manufactory.desc": "A workshop where the master is left to drink tea.",
    "research.arcanum.machines.ore_caller": "Ore Caller",
    "research.arcanum.machines.ore_caller.desc": "Do not go after the ore. Let it come to you.",
    "journal.arcanum.machines.thread_reel.1": "The loom taught me that a thread can carry a shuttle. An ether thread carries anything at all: things glide along it from reel to reel, above the floor and across the void.",
    "journal.arcanum.machines.thread_reel.2": "Seat a reel on a chest or a machine, touch it, then touch another one **no more than 16 blocks away**. The first takes items from its block, the second puts them into its own. A reel on a plain wall passes them on, so the thread can go round corners. Touching a reel with an item sets a **sample**, and then it takes only that. Sneak and touch to remove the thread; a redstone signal stops it.",
    "journal.arcanum.machines.assembly_stand.1": "A crafter can put things together, but it does not understand what it is doing. The stand does: it reads a **blueprint** and sews the parts with ether thread in two brass hands.",
    "journal.arcanum.machines.assembly_stand.2": "Take a blueprint in hand, open it and lay out a recipe with clicks; no items are spent. You can write down a crafting table recipe or a **runic** one if you have studied it. Put the finished blueprint on the lectern: touch the stand with it.",
    "journal.arcanum.machines.assembly_stand.3": "The stand accepts only what the blueprint needs and works out by itself what may replace what: any planks instead of oak. For runic recipes it pulls essences from tubes instead of crystals, **eight units per crystal**, and needs no staff. **Order** helps it. Empty buckets and bottles come back together with the result.",
    "journal.arcanum.machines.manufactory.1": "One morning I came down to the workshop and found that nobody was waiting for me. The Ore Caller was pulling up boulders, the millstones ground them, the furnace poured ingots, and the stand sewed them into latches for a new chest. I sat down and made some tea.",
    "journal.arcanum.machines.manufactory.2": "**The line.** The Ore Caller, the millstones before its chute, the furnace before them: each machine puts its results into the next one. Let a thread reel carry things from the furnace to the stand and on to the chests. Set a sample on every thread, and things will find their own chests.",
    "journal.arcanum.machines.manufactory.3": "**Ether.** Four machines together take noticeably more from the aura than one. Set them further apart, or live near an awakened **Tower Heart**: it feeds them all. **Helpers** are best kept in jars and led to the bowls with a single tube.",
    "journal.arcanum.machines.ore_caller.1": "Strike a bell and put your ear to the rock. Barren stone answers dully, but ore rings back. So it can be called. I raised three old stones over a well and hung a plumb between them.",
    "journal.arcanum.machines.ore_caller.2": "The plumb hears the rock below it, a square of **25 by 25 blocks**, down to the very bottom of the world. It calls the upper veins first. Ore floats up as a whole boulder, as if mined with silk touch, and plain stone stays in its place, so no caves appear under your house. The harder and deeper the ore, the more time and ether it takes.",
    "journal.arcanum.machines.ore_caller.3": "Put up to three **samples** in through the window: an ore, an ingot or a gem, and the plumb will call only those. Without samples it pulls everything, even ore you have placed yourself. **Earth** from a tube makes the call twice as fast. Set the millstones before the chute, then a furnace and a chest, and ingots will come straight from the depths.",
    "journal.arcanum.machines.millstones.1": "The grindstone and the hopper gave me an idea: stone can do the work. Two stone rollers circle in a basin and grind whatever falls into the copper funnel. They need no coal, only ether.",
    "journal.arcanum.machines.millstones.2": "The millstones take **3 by 3 blocks** and three in height. Break any part and they come back as a single item that can be placed elsewhere already whole. Put materials in through the window, throw them into the funnel or feed them with a hopper from any side. The results pour into the chute in front: put a chest there and it fills without you.",
    "journal.arcanum.machines.millstones.3": "The millstones take ether from the aura little by little and never drain it dry. Near an awakened Tower Heart it gathers faster, and in a hurry you can pour it in with a staff. Bring **Motion** to the side bowl by tube: one drop makes the next four grinds twice as fast. A redstone signal stops the machine.",
    "journal.arcanum.machines.crushed_metal.1": "A furnace makes one ingot from a piece of raw iron. The millstones turn it into a portion of crushed metal, and every other time into two. Each portion smelts into a whole ingot.",
    "journal.arcanum.machines.crushed_metal.2": "A whole ore block mined with silk touch is more generous still: two portions for sure and a third every other time. Diamond, star and any other ore is worth grinding too. The millstones also turn cobblestone into gravel, gravel into sand, bones into meal and flowers into dye.",
    "journal.arcanum.machines.ether_furnace.1": "The furnace is built of brick like a potter's kiln, but it burns ether instead of coal. It smelts everything an ordinary furnace can, only **eight items at a time**. The bellows breathe by themselves.",
    "journal.arcanum.machines.ether_furnace.2": "The furnace needs 3 by 3 blocks and four in height. Throw materials into the mouth, put them in through the window or feed them with a hopper; it lays the results into a chest in front of it. Set the millstones with their chute to the furnace and a chest before the furnace, and ore turns into ingots by itself. **Flame** from a tube makes smelting twice as fast.",
    "journal.arcanum.machines.alloys.1": "If the parts of an alloy lie in the furnace, it makes the alloy rather than separate ingots. It pulls the essences it needs from tubes by itself, like the altar. Two iron ingots and a star fragment give **four** starsilver ingots and take a quarter of the essences the crucible would.",
    "journal.arcanum.machines.alloys.2": "Ether steel comes from two starsilver ingots and an ash iron ingot, and takes fewer essences than in the crucible. Void matter asks for two ether steel ingots and void dust. Even netherite is cheaper here: three scraps and three gold ingots.",
}

GUIDE = {
    "ru_ru": {"id": "machines", "icon": "arcanum:rune_millstones", "title": "Большие машины", "content": [
        "Машины размером с комнату, которые работают на эфире и без вас.",
        {"items": ["arcanum:ore_caller", "arcanum:rune_millstones", "arcanum:ether_furnace", "arcanum:assembly_stand", "arcanum:rune_reaper"]},
        "**Построить.** Возьмите **Молоток зодчего** и ударьте по земле: проступит призрачный чертёж. Поставьте блоки по нему и ударьте по постройке ещё раз, она сложится в машину. Крадучись молоток показывает другую машину, удар в воздух убирает чертёж. Из чего строить, видно и в журнале.", {"items": ["arcanum:architect_mallet"]}, "Нужно место 3 на 3 блока, горну четыре блока в высоту, остальным три. Сломаете любую часть, и машина вернётся одним предметом вместе с тем, что внутри: на новом месте строить заново не придётся. Дерево годится любое волшебное, шерсть любого цвета, медь любой старости, а над колодцем Рудного зова может висеть любая самоцветная глыба: кварц, янтарь, люминит, призматит, скверностекло.",
        "**Подать сырьё.** Положите в окне, бросьте в медный раструб или в устье, подведите воронку с любой стороны. Готовое машина сама кладёт в сундук или другую машину **прямо перед собой**.",
        {"h": "Рудный зов"},
        "Вытягивает руду из породы под собой, 25 на 25 блоков до самого дна мира. На месте руды остаётся камень. До трёх **образцов** в окне говорят, что звать; без них идёт любая руда.",
        {"h": "Рунные жернова"},
        "Мелют по два предмета. Сырой металл даёт в полтора раза больше слитков, руда целиком ещё больше.",
        {"items": ["arcanum:crushed_iron", "arcanum:crushed_gold", "arcanum:crushed_copper", "arcanum:crushed_ash_iron"]},
        {"h": "Эфирный горн"},
        "Плавит по восемь предметов сразу и варит сплавы: Звёздное серебро, Эфирную сталь, Пустотную материю, незерит. Эссенции для сплава берёт из трубок.",
        {"h": "Сборочный стан"},
        "Собирает вещи по чертежу: рецепты верстака и рунические. Чертёж кладут на пюпитр, касаясь им стана.",
        {"items": ["arcanum:blueprint"]},
        "**Чертёж.** Откройте его и разложите рецепт, вещи не тратятся. С JEI хватит кнопки «+» у рецепта. Для рунических рецептов стан берёт из трубок по 8 единиц эссенции вместо каждого кристалла.",
        {"h": "Нитевод"},
        "Посадите на сундук или машину, коснитесь, потом коснитесь второго не дальше 16 блоков: вещи поедут по нити. Касание вещью оставит только её, касание крадучись снимет нить.",
        {"items": ["arcanum:thread_reel"]},
        {"h": "Эфир и помощницы"},
        "**Эфир** копится из ауры, запас 100. Быстрее рядом с проснувшимся Сердцем башни или из посоха.",
        "**Помощница** ускоряет машину вдвое: Движение для жерновов, Пламя для горна, Порядок для стана, Земля для Рудного зова. Подведите её трубкой.",
        {"tip": "Самая простая линия: Рудный зов, перед его лотком жернова, перед ними горн, в конце сундук. Слитки пойдут сами."},
        {"tip": "Сигнал красного камня останавливает машину, а компаратор показывает, сколько гнёзд готового занято."}]},
    "en_us": {"id": "machines", "icon": "arcanum:rune_millstones", "title": "Great Machines", "content": [
        "Room-sized machines that run on ether and work without you.",
        {"items": ["arcanum:ore_caller", "arcanum:rune_millstones", "arcanum:ether_furnace", "arcanum:assembly_stand", "arcanum:rune_reaper"]},
        "**Building.** Take the **Architect's Mallet** and strike the ground: a ghostly plan appears. Put blocks where it shows them and strike the build once more; it folds into a machine. Sneaking, the mallet shows another machine; a strike in the air removes the plan. The journal shows the blocks too.", {"items": ["arcanum:architect_mallet"]}, "They need 3 by 3 blocks; the furnace is four blocks high, the others three. Break any part and the machine comes back as one item together with everything inside, so moving it does not mean building it again. Any magical wood will do, wool of any colour, copper of any age, and any gem block may hang over the Ore Caller's well: storm quartz, amber, luminite, prismatite, blightglass.",
        "**Feeding.** Put materials in through the window, throw them into the copper funnel or the mouth, or bring a hopper to any side. The machine puts the results into a chest or another machine **right in front of it**.",
        {"h": "Ore Caller"},
        "Pulls ore out of the rock below, 25 by 25 blocks down to the bottom of the world. Plain stone stays in its place. Up to three **samples** in its window tell it what to call; without them any ore comes.",
        {"h": "Rune Millstones"},
        "Grind two items at a time. Raw metal gives one and a half times more ingots, a whole ore block even more.",
        {"items": ["arcanum:crushed_iron", "arcanum:crushed_gold", "arcanum:crushed_copper", "arcanum:crushed_ash_iron"]},
        {"h": "Ether Furnace"},
        "Smelts eight items at once and makes alloys: starsilver, ether steel, void matter, netherite. It takes the essences for an alloy from tubes.",
        {"h": "Assembly Stand"},
        "Makes things from a blueprint: crafting table recipes and runic ones. Touch the stand with a blueprint to put it on the lectern.",
        {"items": ["arcanum:blueprint"]},
        "**Blueprint.** Open it and lay out a recipe; no items are spent. With JEI the “+” button by a recipe is enough. For runic recipes the stand takes 8 units of essence from tubes instead of each crystal.",
        {"h": "Thread Reel"},
        "Seat it on a chest or a machine, touch it, then touch another one no more than 16 blocks away: items will ride the thread. Touch it with an item to let only that through, sneak and touch to remove the thread.",
        {"items": ["arcanum:thread_reel"]},
        {"h": "Ether and helpers"},
        "**Ether** gathers from the aura, up to 100. It is faster near an awakened Tower Heart or from a staff.",
        "**A helper** makes a machine twice as fast: Motion for the millstones, Flame for the furnace, Order for the stand, Earth for the Ore Caller. Bring it by tube.",
        {"tip": "The simplest line: the Ore Caller, the millstones before its chute, the furnace before them and a chest at the end. Ingots will come by themselves."},
        {"tip": "A redstone signal stops a machine, and a comparator shows how many result slots are taken."}]},
}


# Молоток зодчего (п. 4.136): 16×16, как инструменты игры — тёмная рукоять, латунные бойки, лунный камень с эфирной жилой
MALLET = [
    "......00........",
    ".....0430.......",
    "....043320......",
    "...04332mpm.....",
    "...0332mqpom....",
    "....02mqpyxom...",
    ".....mppyxwonm..",
    "......moxwon1m..",
    ".......mon1320..",
    "......adm132210.",
    ".....adcb022110.",
    "....adcb..0110..",
    "...adcb....00...",
    "..03cb..........",
    ".0321...........",
    "..00............",
]
MALLET_INK = {"a": (0x2E, 0x1B, 0x12), "b": (0x52, 0x33, 0x1E), "c": (0x7A, 0x4E, 0x2C), "d": (0xA2, 0x6E, 0x40), "0": (0x4A, 0x28, 0x0C), "1": (0x8A, 0x58, 0x18), "2": (0xC4, 0x86, 0x2A), "3": (0xF0, 0xBC, 0x50), "4": (0xFF, 0xEA, 0xA0), "m": (0x20, 0x26, 0x42), "n": (0x3C, 0x4A, 0x76), "o": (0x5E, 0x72, 0xA4), "p": (0x90, 0xA6, 0xD0), "q": (0xCC, 0xDC, 0xF6), "w": (0x22, 0x7C, 0xB4), "x": (0x46, 0xC4, 0xEE), "y": (0xC0, 0xF6, 0xFF)}


def mallet():
    from PIL import Image
    im = Image.new("RGBA", (16, 16))
    for y, row in enumerate(MALLET):
        for x, c in enumerate(row):
            if c != ".":
                im.putpixel((x, y), MALLET_INK[c] + (255,))
    im.save(G.ASSETS / "textures" / "item" / "architect_mallet.png")
    G.write(G.ASSETS / "models" / "item" / "architect_mallet.json", {"parent": "minecraft:item/handheld", "textures": {"layer0": "arcanum:item/architect_mallet"}})


def blocks():
    st, mb, mi = G.ASSETS / "blockstates", G.ASSETS / "models" / "block", G.ASSETS / "models" / "item"
    # машины рисует MachineRenderer, модель нужна только частицам
    for n, tex in MACHINES.items():
        G.write(mb / f"{n}.json", {"textures": {"particle": tex}})
        G.write(st / f"{n}.json", {"variants": {"": {"model": f"arcanum:block/{n}"}}})
        G.write(G.DATA / G.NS / "loot_table" / "blocks" / f"{n}.json", {"type": "minecraft:block", "pools": [
            {"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"arcanum:{n}"}], "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    # нитевод рисует ThreadReelRenderer
    G.write(mb / "thread_reel.json", {"textures": {"particle": "minecraft:block/copper_block"}})
    G.write(st / "thread_reel.json", {"variants": {"": {"model": "arcanum:block/thread_reel"}}})
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / "thread_reel.json", {"type": "minecraft:block", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:thread_reel"}], "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    G.write(mi / "thread_reel.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/thread_reel"}})
    G.write(mi / "blueprint_written.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/blueprint_written"}})
    G.write(mi / "blueprint.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/blueprint"},
                                    "overrides": [{"predicate": {"arcanum:written": 1.0}, "model": "arcanum:item/blueprint_written"}]})
    G.tag("minecraft/tags/block/mineable/pickaxe", "arcanum:thread_reel")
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
    # машины складывают из блоков (MachinePattern), рунический рецепт нужен только молотку
    for n in MACHINES:
        (rec / f"{n}.json").unlink(missing_ok=True)
    G.write(rec / "architect_mallet.json", {
        "type": "arcanum:runic", "research": "arcanum:machines/millstones", "ether": 15, "crystals": {"arcanum:motus": 1}, "pattern": ["CSC", " T ", " T "],
        "key": {"C": {"tag": "c:ingots/copper"}, "S": {"item": "arcanum:starsilver_ingot"}, "T": {"item": "minecraft:stick"}}, "result": {"id": "arcanum:architect_mallet"}})
    G.write(rec / "thread_reel.json", {
        "type": "arcanum:runic", "research": "arcanum:machines/thread_reel", "ether": 6, "crystals": {"arcanum:motus": 1}, "pattern": ["CTC", "TET", "CTC"],
        "key": {"C": {"tag": "c:ingots/copper"}, "T": {"item": "minecraft:string"}, "E": {"item": "minecraft:ender_pearl"}}, "result": {"id": "arcanum:thread_reel", "count": 4}})
    G.write(rec.parent / "blueprint.json", {"type": "minecraft:crafting_shapeless", "category": "misc", "ingredients": [
        *[{"item": "minecraft:paper"}] * 3, {"item": "minecraft:lapis_lazuli"}, {"item": "arcanum:insight_dust"}], "result": {"id": "arcanum:blueprint", "count": 3}})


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
    mallet()
    blocks()
    metals()
    milling()
    alloys()
    recipes()
    texts()
    print("machines 4.134: ok, помол:", len(MILL))
