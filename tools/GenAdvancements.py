"""Дерево достижений (п. 4.127): данные data/arcanum/advancement и строки ru/en.

Запуск: python tools/GenAdvancements.py. Триггеры ванильные, где ваниль событие видит (предмет, место, измерение, еда); остальное
выдаёт код через arcanum.core.Milestones — у таких условий триггер minecraft:impossible.
"""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402

OUT = G.DATA / G.NS / "advancement"
RU, EN = {}, {}
STAFFS = {"staff": ("oak", "copper", "arcanum:ignis"), "weaver_staff": ("weaver", "ether_steel", "arcanum:ordo")}
TREE = {}


def items(*names):
    """Каждый предмет — своё условие (нужны все)."""
    return {n: {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": f"arcanum:{n}"}]}} for n in names}


def eaten(*names):
    return {n: {"trigger": "minecraft:consume_item", "conditions": {"item": {"items": f"arcanum:{n}"}}} for n in names}


def place(kind, *names):
    """Побывать: биом или постройка."""
    return {n: {"trigger": "minecraft:location", "conditions": {"player": [{"condition": "minecraft:entity_properties", "entity": "this",
                "predicate": {"location": {kind: f"arcanum:{n}"}}}]}} for n in names}


def code(*names):
    return {n: {"trigger": "minecraft:impossible"} for n in (names or ("done",))}


def add(name, parent, icon, criteria, ru, en, frame="task", any_of=False, hidden=False, xp=0):
    display = {"icon": {"id": f"arcanum:{icon}"}, "title": {"translate": f"advancements.arcanum.{name}.title"},
               "description": {"translate": f"advancements.arcanum.{name}.description"}}
    if icon == "staff":  # посох без деталей не нарисовать
        shaft, cap, core = STAFFS[name]
        display["icon"]["components"] = {"arcanum:staff": {"shaft": shaft, "cap": cap, "core": core}}
    if frame != "task":
        display["frame"] = frame
    if hidden:
        display["hidden"] = True
    d = {"parent": f"arcanum:{parent}", "display": display, "criteria": criteria}
    if any_of:
        d["requirements"] = [list(criteria)]
    if xp:
        d["rewards"] = {"experience": xp}
    TREE[name] = d
    for lang, (title, text) in ((RU, ru), (EN, en)):
        lang[f"advancements.arcanum.{name}.title"] = title
        lang[f"advancements.arcanum.{name}.description"] = text


BREWS = ("stoneskin", "phoenix", "stormblood", "ether_tide", "truesight", "honeyward", "bounce", "umbral")
DISHES = ("honey_gingerbread", "glazed_salmon", "forest_stew", "glowcap_soup", "jelly_treat", "caramel_comb", "evening_tea")
CORES = ("collector", "harvester", "guard", "porter", "lumberjack", "shepherd", "alchemist", "cleaner")
BEASTS = ("moon_lynx", "ether_moth", "mist_heron", "frost_stag", "void_ray")
EDGES = ("underside", "underside_veil_forest", "underside_crystal_spires", "underside_ash_waste", "underside_jelly_mire")
DISCS = ("honey_noon", "under_the_roots", "singing_spires", "ash_remembers", "wanderer_song")

# ---------- журнал и ремесло ----------
add("monocle", "root", "monocle", items("monocle"), ("Другими глазами", "Сделайте Монокль Прозрения и посмотрите на мир через него"),
    ("With New Eyes", "Craft the Monocle of Insight and look at the world through it"))
add("first_entry", "monocle", "journal", code(), ("Первая страница", "Завершите любую запись в Журнале Странника"),
    ("The First Page", "Finish any entry in the Wanderer's Journal"))
add("crucible", "first_entry", "essence_crystal", {"placed": {"trigger": "minecraft:placed_block", "conditions": {"location": [
    {"condition": "minecraft:block_state_property", "block": "arcanum:crucible"}]}}},
    ("Кипит работа", "Поставьте тигель"), ("On the Boil", "Place a crucible"))
add("starsilver", "crucible", "starsilver_ingot", items("starsilver_ingot"), ("Упало с неба", "Получите слиток Звёздного серебра"),
    ("Fallen From the Sky", "Obtain a Starsilver Ingot"))
add("ether_steel", "starsilver", "ether_steel_ingot", items("ether_steel_ingot"), ("Сталь, которая помнит", "Получите слиток Эфирной стали"),
    ("Steel That Remembers", "Obtain an Ether Steel Ingot"))
add("void_matter", "ether_steel", "void_matter_ingot", items("void_matter_ingot"), ("Кусок ничего", "Получите слиток Пустотной материи"),
    ("A Piece of Nothing", "Obtain a Void Matter Ingot"), "goal")
add("prospector", "starsilver", "prismatite", items("luminite", "prismatite", "raw_ash_iron", "storm_quartz", "blightglass_shard", "amber"),
    ("Рудознатец", "Соберите все шесть редких пород: люминит, призматит, пепельное железо, грозовой кварц, скверностекло и янтарь"),
    ("Prospector", "Collect all six rare minerals: luminite, prismatite, ash iron, storm quartz, blightglass and amber"), "goal", xp=50)
add("adept", "first_entry", "insight_dust", code(), ("Уже не новичок", "Станьте Адептом"), ("No Longer a Novice", "Become an Adept"))
add("master", "adept", "star_chart", code(), ("Мастер", "Станьте Мастером"), ("Master", "Become a Master"), "goal", xp=100)

# ---------- большие машины (п. 4.135) ----------
MACHINES = ("rune_millstones", "ether_furnace", "assembly_stand", "ore_caller", "rune_reaper")


def placed(*names):
    return {n: {"trigger": "minecraft:placed_block", "conditions": {"location": [{"condition": "minecraft:block_state_property", "block": f"arcanum:{n}"}]}} for n in names}


add("machine", "starsilver", "rune_millstones", placed(*MACHINES), ("Пусть работает камень", "Постройте любую большую машину"),
    ("Let the Stone Work", "Build any great machine"), any_of=True)
add("machine_relay", "machine", "crushed_iron", code(), ("Из рук в руки", "Поставьте машины так, чтобы одна отдала готовое прямо другой"),
    ("From Hand to Hand", "Set machines so that one hands its results straight to another"))
add("thread_link", "machine", "thread_reel", code(), ("Всё идёт само", "Протяните нить между двумя нитеводами"),
    ("It Walks by Itself", "Stretch a thread between two reels"))
add("runic_blueprint", "machine", "blueprint", code(), ("Магия по чертежу", "Запишите на чертёж рунический рецепт"),
    ("Magic by Blueprint", "Write a runic recipe on a blueprint"))
add("manufactory", "machine_relay", "ore_caller", placed(*MACHINES), ("Арканная мануфактура", "Постройте все пять больших машин"),
    ("The Arcane Manufactory", "Build all five great machines"), "goal", xp=100)

# ---------- магический сад (п. 4.143) ----------
add("first_bloom", "crucible", "essence_seed", code(), ("Выросло само", "Соберите кристаллы с эссенцвета"),
    ("It Grew by Itself", "Pick crystals from an essence flower"))
add("new_breed", "first_bloom", "living_soil", code(), ("Двое родителей", "Скрестите кистью два цветка и выведите новую эссенцию"),
    ("Two Parents", "Cross two flowers with a brush and breed a new essence"))
add("wondrous_bloom", "new_breed", "prismatite", code(), ("Дивный сад", "Выведите дивный сорт эссенцвета"),
    ("The Wondrous Garden", "Breed a wondrous essence flower"), "goal", xp=50)
add("greenhouse", "first_bloom", "greenhouse_sun", code(), ("Лето круглый год", "Зажгите светоч в настоящей теплице"),
    ("Summer All Year", "Light a greenhouse sun in a real greenhouse"))

# ---------- посох ----------
add("staff", "first_entry", "staff", items("staff"), ("Опора и оружие", "Соберите свой первый посох"), ("Support and Weapon", "Assemble your first staff"))
add("first_cast", "staff", "sigil_spark", code(), ("Искра", "Примените любую печать"), ("Spark", "Cast any sigil"))
add("weaver_staff", "first_cast", "staff", code(), ("Конец клубка", "Сотворите чары Посохом Ткача"),
    ("End of the Skein", "Cast a sigil with the Weaver's Staff"), "challenge", xp=100)

# ---------- зелья и кухня ----------
add("first_brew", "crucible", "elixir_stoneskin", eaten(*(f"elixir_{b}" for b in BREWS)), ("До дна", "Выпейте любой настой"),
    ("Bottoms Up", "Drink any elixir"), any_of=True)
add("all_brews", "first_brew", "elixir_ether_tide", eaten(*(f"elixir_{b}" for b in BREWS)), ("Полный погреб", "Попробуйте все восемь настоев"),
    ("A Full Cellar", "Taste all eight elixirs"), "goal", xp=50)
add("flask_crowd", "first_brew", "flask_phoenix", code(), ("Осторожно, стекло", "Заденьте одной колбой троих врагов"),
    ("Careful, Glass", "Hit three foes with a single flask"))
add("phoenix", "first_brew", "elixir_phoenix", code(), ("Ещё не вечер", "Пусть Искра Феникса вернёт вас с порога смерти"),
    ("Not Today", "Let the Phoenix Spark bring you back from the brink of death"), "goal")
add("feast", "crucible", "honey_gingerbread", eaten(*DISHES), ("Медовый пир", "Отведайте все семь блюд медовой кухни"),
    ("Honey Feast", "Taste all seven dishes of the honey kitchen"), "goal", xp=50)

# ---------- големы ----------
add("golem", "crucible", "empty_core", code(), ("Он дышит!", "Оживите голема"), ("It Breathes!", "Bring a golem to life"))
add("all_golems", "golem", "golem_staff", code(*CORES), ("Маленький город", "Оживите големов со всеми восемью ядрами"),
    ("A Small Town", "Bring to life golems with all eight cores"), "goal", xp=50)

# ---------- большой мир ----------
add("honey_forest", "root", "honey_bell", place("biomes", "honey_forest"), ("Пахнет мёдом", "Найдите медовый лес"),
    ("Smells Like Honey", "Find the honey forest"))
add("hive_queen", "honey_forest", "swarm_scepter", code(), ("Да здравствует королева", "Победите Королеву Улья"),
    ("Long Live the Queen", "Defeat the Hive Queen"), "goal", xp=50)
add("mad_mage", "root", "madman_grimoire", code(), ("Последняя страница", "Победите Безумного мага в его Склепе"),
    ("The Last Page", "Defeat the Mad Mage in his Crypt"), "goal", xp=50)
add("tame", "root", "bond_charm", code(), ("Друг человека", "Приручите фамильяра"), ("A Mage's Best Friend", "Tame a familiar"))
add("all_beasts", "tame", "bond_charm_filled", code(*BEASTS), ("Ковчег", "Приручите всех пятерых: рысь, мотылька, цаплю, оленя и ската"),
    ("The Ark", "Tame all five: lynx, moth, heron, stag and ray"), "goal", xp=50)
add("ray_rider", "tame", "ray_harness", {"ride": {"trigger": "minecraft:started_riding", "conditions": {"player": [
    {"condition": "minecraft:entity_properties", "entity": "this", "predicate": {"vehicle": {"type": "arcanum:void_ray"}}}]}}},
    ("Полёт над бездной", "Поднимитесь в воздух на Пустотном скате"), ("Flight Over the Abyss", "Take to the air on a Void Ray"))
add("mage_tower", "root", "mage_lamp", place("structures", "mage_tower"), ("Свет в окне", "Найдите башню мага"),
    ("A Light in the Window", "Find a mage tower"))
add("rest", "mage_tower", "mage_armchair", code(), ("Заслуженный отдых", "Сядьте в кресло мага или на скамью"),
    ("A Well-Earned Rest", "Sit down in a mage's armchair or on a bench"))
add("stargazer", "rest", "telescope", code(), ("Что говорят звёзды", "Ясной ночью спросите у звёзд дорогу через телескоп"),
    ("What the Stars Say", "On a clear night, ask the stars the way through a telescope"), "goal")
add("tower_awake", "mage_tower", "tower_heart", code(), ("Дом, который ждал", "Пробудите сердце башни"),
    ("The House That Waited", "Awaken a tower heart"), "goal", xp=50)
add("storm_bottle", "root", "storm_bottle", items("storm_bottle"), ("Гром на вынос", "Наберите эфирную бурю в бутылку: поднесите её к узлу, в который ударила молния"),
    ("Thunder to Go", "Bottle an ether storm: hold an empty bottle to a node struck by lightning"))
add("crimson_dawn", "tower_awake", "crimson_tear", code(), ("Багровый рассвет", "Удержите сердце башни до конца багровой ночи"),
    ("Crimson Dawn", "Keep the tower heart beating through a crimson night"), "challenge", xp=100)
add("errand", "root", "path_rune", code(), ("Мелкое поручение", "Выполните поручение странствующего арканиста"),
    ("A Small Favour", "Complete an errand for the wandering arcanist"))
add("renown", "errand", "forbidden_scroll", code(), ("Имя, которое знают", "Заслужите у арканистов высшее доверие"),
    ("A Name They Know", "Earn the arcanists' highest trust"), "goal", xp=50)
add("gate_travel", "first_entry", "path_gate", code(), ("Шаг через полмира", "Пройдите через Врата Пути"),
    ("A Step Across the World", "Travel through a Path Gate"))
add("music", "errand", "music_disc_wanderer_song", items(*(f"music_disc_{d}" for d in DISCS)), ("Меломан", "Соберите все пять пластинок мода"),
    ("Music Lover", "Collect all five of the mod's music discs"), "goal", xp=50)

# ---------- Изнанка и боссы ----------
add("guardian", "first_entry", "threshold_heart", code(), ("Порог пройден", "Победите Стража Порога"),
    ("The Threshold Is Crossed", "Defeat the Threshold Guardian"), "goal", xp=50)
add("enter_underside", "guardian", "underside_key", {"entered": {"trigger": "minecraft:changed_dimension", "conditions": {"to": "arcanum:underside"}}},
    ("По ту сторону", "Войдите в Изнанку"), ("The Other Side", "Enter the Underside"))
add("edges", "enter_underside", "underside_moss", place("biomes", *EDGES), ("Пять краёв", "Побывайте во всех пяти краях Изнанки"),
    ("Five Edges", "Visit all five regions of the Underside"), "challenge", xp=100)
add("castle", "enter_underside", "underside_stone_bricks", place("structures", "underside_castle"), ("Хозяев нет дома", "Найдите замок в Изнанке"),
    ("Nobody Home", "Find a castle in the Underside"))
add("labyrinth", "enter_underside", "labyrinth_heart", code(), ("Нить Ариадны", "Пройдите Лабиринт до конца"), ("Ariadne's Thread", "Clear a Labyrinth"))
add("slime_daughter", "labyrinth", "caustic_drop", code(), ("Не мамина дочка", "Победите одну из дочерей Матери Слизи"),
    ("Not Mother's Favourite", "Defeat one of the Mother of Slime's daughters"))
add("mother_of_slime", "slime_daughter", "corruption_core", code(), ("Материнское сердце", "Победите Матерь Слизи"),
    ("A Mother's Heart", "Defeat the Mother of Slime"), "goal", xp=50)
add("choir_voice", "labyrinth", "hush_echo", code(), ("Соло", "Заставьте замолчать один из голосов Хора"), ("Solo", "Silence one of the Choir's voices"))
add("silent_choir", "choir_voice", "choir_bell", code(), ("Тишина в зале", "Победите Безмолвный Хор"),
    ("Silence in the Hall", "Defeat the Silent Choir"), "goal", xp=50)
add("trophies", "world_weaver", "needle_rapier", items("threshold_spear", "swarm_scepter", "jelly_whip", "toll_flail", "needle_rapier"),
    ("Стена трофеев", "Соберите оружие всех пяти великих противников"), ("Trophy Wall", "Collect the weapons of all five great foes"), "challenge", xp=100)
add("fate_first", "world_weaver", "fate_knot", code(), ("Судьбу перевязали", "Победите босса, чью судьбу вы перевязали узлом"),
    ("Fate, Tied Anew", "Defeat a boss whose fate you tied with a knot"), "goal", xp=50)
add("fate_sewn", "fate_first", "fate_thread", code(), ("По живой стали", "Вшейте нить судьбы в своё снаряжение"),
    ("Needlework on Steel", "Sew a thread of fate into your gear"))
add("fate_relics", "fate_first", "choir_fork", items("threshold_band", "mother_tear", "choir_fork", "weaver_spindle", "queen_signet", "madman_loop"),
    ("Шесть памятных вещиц", "Соберите реликвии всех шести боссов"), ("Six Keepsakes", "Collect the relics of all six bosses"), "challenge", xp=150)
add("fate_last_coil", "fate_first", "weaver_spindle", code(), ("Последний виток", "Победите босса на пятом витке"),
    ("The Last Coil", "Defeat a boss on the fifth coil"), "challenge", xp=200)
add("abyss_first", "world_weaver", "abyss_well", code(), ("Дна не видно", "Спуститесь в Бездонный лабиринт"),
    ("No Bottom in Sight", "Descend into the Bottomless Labyrinth"))
add("abyss_seal", "abyss_first", "abyss_shard", code(), ("Первая печать", "Сломайте печать в Бездне"), ("The First Seal", "Break a seal in the Abyss"))
add("abyss_boon", "abyss_first", "fate_thread", code(), ("Дарёному не отказывают", "Примите дар у алтаря Бездны"),
    ("Never Refuse a Gift", "Accept a boon at an altar of the Abyss"))
add("abyss_master", "abyss_seal", "hush_echo", code(), ("Хозяин этажа", "Победите хозяина на пятом этаже или глубже"),
    ("Master of the Floor", "Defeat a floor master on the fifth floor or deeper"), "goal", xp=50)
add("abyss_grand", "abyss_master", "abyss_eye", code(), ("Бездна моргнула", "Победите великого хозяина на десятом этаже или глубже"),
    ("The Abyss Blinked", "Defeat a grand master on the tenth floor or deeper"), "challenge", xp=150)
add("abyss_deep", "abyss_grand", "abyss_well", code(), ("Ниже дна", "Дойдите до двадцать пятого этажа"),
    ("Below the Bottom", "Reach the twenty-fifth floor"), "challenge", xp=250)
add("carpet_first", "rest", "flying_carpet", code(), ("Выше крыш", "Поднимитесь в воздух на ковре-самолёте"),
    ("Above the Rooftops", "Take to the air on a flying carpet"))
add("carpet_far", "carpet_first", "flying_carpet", code(), ("За тридевять земель", "Пролетите на ковре тысячу блоков, не вставая"),
    ("Over the Hills and Far Away", "Fly a thousand blocks on the carpet without getting up"), "goal", xp=50)
add("fish_first", "crucible", "silver_rod", code(), ("Тише, клюёт", "Поймайте дивную рыбу"), ("Hush, a Bite", "Catch a wondrous fish"))
add("fish_void", "fish_first", "veiltail", code(), ("Рыбалка без воды", "Поймайте рыбу в пустоте Изнанки"), ("Angling Without Water", "Catch a fish in the void of the Underside"))
add("fish_trophy", "fish_first", "star_pike", code(), ("Вот такая!", "Поймайте трофейную рыбу"), ("This Big!", "Catch a trophy fish"), "goal", xp=30)
add("fish_all", "fish_trophy", "void_sturgeon", code(), ("Полная дюжина", "Поймайте все двенадцать дивных рыб"),
    ("The Full Dozen", "Catch all twelve wondrous fish"), "challenge", xp=150)
add("lapse", "enter_underside", "silent_dust", code(), ("Моргнул — и не там", "Провалитесь в сон, вызванный Помутнением"),
    ("Blinked and Gone", "Fall into a dream brought on by Warp"), hidden=True)

RU.update({"advancements.arcanum.world_weaver.description": "Победите Ткача Миров в Сердце Изнанки"})
EN["advancements.arcanum.world_weaver.description"] = "Defeat the Weaver of Worlds in the Heart of the Underside"


# ---------- пластинки и музыка краёв (звук — tools/GenSounds.py music, значки — GenItems) ----------

# пластинка: (запись, сигнал компаратора, секунды, сундук и шанс, название ru, en)
RECORDS = {
    "honey_noon": ("honey_forest", 3, None, ("great_hive", 0.5), "Медовый полдень", "Honey Noon"),
    "under_the_roots": ("underside_isles", 6, None, ("underside_house", 0.25), "Под корнями мира", "Under the World's Roots"),
    "singing_spires": ("underside_spires", 9, None, ("underside_castle", 0.35), "Поющие шпили", "Singing Spires"),
    "ash_remembers": ("underside_ash", 12, None, ("underside_ruins", 0.3), "Пепел помнит", "The Ash Remembers"),
    "wanderer_song": ("wanderer", 15, None, ("hermit_hut", 0.3), "Песня странника", "Wanderer's Song"),
}
# биом: какая музыка в нём звучит
REGION = {"honey_forest": "honey_forest", "underside": "underside_isles", "underside_veil_forest": "underside_isles",
          "underside_jelly_mire": "underside_isles", "underside_crystal_spires": "underside_spires", "underside_ash_waste": "underside_ash"}


def music(track):
    """Поле music биома: ванильные паузы 10–20 минут, чужую мелодию не обрывает."""
    return {"sound": f"arcanum:music.{track}", "min_delay": 12000, "max_delay": 24000, "replace_current_music": False}


def seconds(track):
    """Длина записи — из заголовков ogg: номер последнего отсчёта на частоту."""
    d = (G.ASSETS / "sounds" / "records" / f"{track}.ogg").read_bytes()
    rate = int.from_bytes(d[d.index(b"\x01vorbis") + 12:][:4], "little")
    return int.from_bytes(d[d.rindex(b"OggS") + 6:][:8], "little") / rate


def records():
    import json
    path = G.ASSETS / "sounds.json"
    sounds = json.loads(path.read_text(encoding="utf-8"))
    for track in dict.fromkeys(REGION.values()):  # фон тише боевых тем
        sounds[f"music.{track}"] = {"sounds": [{"name": f"arcanum:music/{track}", "stream": True, "volume": 0.55}]}
    for name, (track, signal, _, (chest, chance), ru, en) in RECORDS.items():
        sounds[f"music_disc.{name}"] = {"sounds": [{"name": f"arcanum:records/{track}", "stream": True}]}
        G.write(G.DATA / G.NS / "jukebox_song" / f"{name}.json", {"sound_event": f"arcanum:music_disc.{name}",
                "description": {"translate": f"jukebox_song.arcanum.{name}"}, "length_in_seconds": round(seconds(track), 1), "comparator_output": signal})
        G.write(G.ASSETS / "models" / "item" / f"music_disc_{name}.json", {"parent": "minecraft:item/template_music_disc", "textures": {"layer0": f"arcanum:item/music_disc_{name}"}})
        RU[f"item.arcanum.music_disc_{name}"], EN[f"item.arcanum.music_disc_{name}"] = "Пластинка", "Music Disc"
        RU[f"jukebox_song.arcanum.{name}"], EN[f"jukebox_song.arcanum.{name}"] = "Arcanum Vitae — " + ru, "Arcanum Vitae — " + en
        loot = G.DATA / G.NS / "loot_table" / "chests" / f"{chest}.json"
        d = json.loads(loot.read_text(encoding="utf-8"))
        disc = {"type": "minecraft:item", "name": f"arcanum:music_disc_{name}"}
        d["pools"] = [p for p in d["pools"] if p["entries"] != [disc]] + [
            {"rolls": 1, "conditions": [{"condition": "minecraft:random_chance", "chance": chance}], "entries": [disc]}]
        G.write(loot, d)
    path.write_text(json.dumps(sounds, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    G.write(G.DATA / "c" / "tags" / "item" / "music_discs.json", {"values": [f"arcanum:music_disc_{n}" for n in RECORDS]})
    for biome, track in REGION.items():
        p = G.DATA / G.NS / "worldgen" / "biome" / f"{biome}.json"
        d = json.loads(p.read_text(encoding="utf-8"))
        d["effects"]["music"] = music(track)
        G.write(p, d)

# ---------- глава книги ----------
GUIDE = {
    "ru_ru": {"id": "milestones", "icon": "arcanum:music_disc_wanderer_song", "title": "Достижения и музыка", "content": [
        {"h": "Куда идти дальше"},
        "Откройте **Достижения** (клавиша **L**) и вкладку Arcanum Vitae. Ветви идут по порядку: журнал и ремесло, посох, зелья, големы, большой мир, а за Стражем Порога — Изнанка.",
        "Рамка подсказывает, насколько это трудно. За самые долгие пути дают опыт.",
        {"h": "Музыка краёв"},
        "У медового леса своя мелодия, у островов, шпилей и пепельной пустоши Изнанки — тоже. Они звучат изредка, как обычная музыка игры.",
        {"h": "Пластинки"},
        "**Медовый полдень** — Великий улей · **Под корнями мира** — дома Изнанки · **Поющие шпили** — замки Изнанки · **Пепел помнит** — руины Изнанки · **Песня странника** — хижина отшельника или товар странствующего арканиста",
        {"tip": "Соберите все пять — за это тоже есть достижение."}]},
    "en_us": {"id": "milestones", "icon": "arcanum:music_disc_wanderer_song", "title": "Advancements and Music", "content": [
        {"h": "Where to Go Next"},
        "Open **Advancements** (the **L** key) and pick the Arcanum Vitae tab. The branches follow the road: journal and craft, staff, potions, golems, the wide world and, past the Threshold Guardian, the Underside.",
        "The frame hints at how hard a goal is. The longest roads also give experience.",
        {"h": "Music of the Regions"},
        "The honey forest has its own tune, and so do the isles, the spires and the ash waste of the Underside. They play now and then, like the rest of the game's music.",
        {"h": "Music Discs"},
        "**Honey Noon** — the Great Hive · **Under the World's Roots** — houses of the Underside · **Singing Spires** — castles of the Underside · **The Ash Remembers** — ruins of the Underside · **Wanderer's Song** — the hermit's hut, or sold by the wandering arcanist",
        {"tip": "Collect all five: there is an advancement for that too."}]},
}


def guide():
    import json
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "controls"), chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def write():
    records()
    guide()
    for name, d in TREE.items():
        G.write(OUT / f"{name}.json", d)
    weaver = {"parent": "arcanum:mother_of_slime", "display": {"icon": {"id": "arcanum:world_thread"},
              "title": {"translate": "advancements.arcanum.world_weaver.title"}, "description": {"translate": "advancements.arcanum.world_weaver.description"},
              "frame": "challenge"}, "criteria": {"defeated": {"trigger": "minecraft:impossible"}}, "rewards": {"experience": 200}}
    G.write(OUT / "world_weaver.json", weaver)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    print(f"advancements 4.127: {len(TREE) + 2}")


if __name__ == "__main__":
    write()
