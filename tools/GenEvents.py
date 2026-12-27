"""События мира (п. 4.142): эфирная буря, звездопад, багровая ночь — красная луна, упавшая звезда, рецепт рога, добыча, теги,
записи журнала, переводы, глава гайда. Значки — GenItems, звуки — GenSounds, достижения — GenAdvancements.

Запуск из корня мода: python tools/GenEvents.py [art|data] (повторный запуск ничего не дублирует). Модель звезды запекает
Blender: ONLY=fallen_star,fallen_star_cool … tools/blender/voxel_only.py."""
import json
import pathlib
import sys

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenArt as A  # noqa: E402
import GenDecor as D  # noqa: E402
import GenTower as G  # noqa: E402

BLOOD = [0x2A0408, 0x4E0A10, 0x7C141A, 0xAE2426, 0xD84436, 0xF2785A]
CRUST = [0x120F18, 0x211C2A, 0x332C3E, 0x4A4256, 0x685F74, 0x8C8398]
ICE = [0x143A78, 0x2C6AC0, 0x58A4F0, 0x96D0FF, 0xD0ECFF, 0xFFFFFF]
ASHY = [0x1C2436, 0x2E3A52, 0x465672, 0x627492, 0x8496B0, 0xAEBCD0]


# ---------- картинки ----------

def moon():
    """Красная луна: диск с тёмными «морями» и парой кратеров; край темнее — видно, что это шар."""
    n = 32
    y, x = np.mgrid[0:n, 0:n] - 15.5
    r = np.hypot(x, y)
    k = 3.9 - 1.6 * (r / 13) ** 3 + 0.35 * D.noise(420, n, 8, 8)
    seas = D.noise(421, n, 4, 4) + 0.5 * D.noise(422, n, 7, 7)
    k -= np.clip(seas * 2.2, 0, 1.9)
    for cx, cy, cr in ((-5, 4, 2.3), (4.5, -6, 1.7), (6, 5, 1.4)):  # кратер: светлый вал, тёмное дно со стороны света
        d = np.hypot(x - cx, y - cy)
        k += np.where(np.abs(d - cr) < 0.7, 0.9, np.where(d < cr, -0.7, 0))
    img = D.shade(BLOOD, k)
    out = np.zeros((n, n, 4), np.uint8)
    out[..., :3] = img[..., :3]
    out[..., 3] = np.where(r < 13.1, 255, 0)
    from PIL import Image
    p = G.ASSETS / "textures" / "environment"
    p.mkdir(parents=True, exist_ok=True)
    Image.fromarray(out, "RGBA").save(p / "crimson_moon.png")


def soft():
    """Мягкий свет для неба и молний (п. 4.148): вверху слева полоса — гаснет поперёк, справа круг; внизу росчерк с круглой головой."""
    n, wide = 128, 1120  # шире 1100: рисунки меньше наборы шейдеров принимают за частицы и перекрашивают
    y, x = np.mgrid[0:n, 0:wide] + 0.5
    x *= n * 2 / wide
    strip = 1 - np.abs(y / n * 2 - 1)
    disc = np.clip(1 - np.hypot(x - n * 1.5, y - n / 2) / (n / 2 - 1.5), 0, 1)
    side, f = np.abs(y / n * 2 - 1) * (1 + 3 / n), x / (n * 1.5)
    dash = np.where(f < 1, f - side, 1 - np.hypot((x - n * 1.5) / (n / 2 - 1.5), side))
    out = np.full((n * 2, wide, 4), 255, np.uint8)  # сила света — в цвете, не в прозрачности: см. EventSky.additive
    out[..., :3] = np.round(255 * np.clip(np.vstack([np.where(x < n - 8, strip * (1 - 1 / n), disc), dash]), 0, 1)).astype(np.uint8)[..., None]
    from PIL import Image
    p = G.ASSETS / "textures" / "environment"
    Image.fromarray(out, "RGBA").save(p / "soft.png")
    (p / "soft.png.mcmeta").write_text('{"texture": {"blur": true, "clamp": true}}\n', encoding="utf-8", newline="\n")


def crack_field(paths, n=16):
    """Расстояние до ближайшей ломаной; ломаные заданы точками, чтобы трещина шла наискось, а не столбом."""
    y, x = np.mgrid[0:n, 0:n] + 0.5
    best = np.full((n, n), 99.0)
    for path in paths:
        for (x0, y0), (x1, y1) in zip(path, path[1:]):
            dx, dy = x1 - x0, y1 - y0
            t = np.clip(((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy), 0, 1)
            best = np.minimum(best, np.hypot(x - x0 - t * dx, y - y0 - t * dy))
    return best


def textures():
    moon()
    soft()
    rng = np.random.default_rng(4142)
    crust = 2.3 + 1.0 * D.noise(43, 16, 5, 5) + 0.6 * D.noise(44, 16, 9, 9) + rng.uniform(-0.35, 0.35, (16, 16))
    # грани валуна берут рисунок снизу картинки: там одна косая трещина с короткой веткой
    c = crack_field([[(1, 14.5), (5, 12.5), (7.5, 13), (11, 9.5), (15, 8.5)], [(7.5, 13), (9.5, 15.5)], [(11, 9.5), (9, 5.5), (11.5, 2), (11, 0)]])
    base = D.shade(CRUST, crust)
    D.save(base, "block/fallen_star_crust")
    for name, pal, glow in (("fallen_star", ICE, 1.0), ("fallen_star_cool", ASHY, 0.55)):
        img = base.copy()
        hot = D.shade(pal, 3.6 - c * 1.6 + 0.4 * D.noise(45, 16, 6, 6))
        for yy, xx in zip(*np.nonzero(c < 0.62)):
            img[yy, xx][:3] = hot[yy, xx][:3]
        for yy, xx in zip(*np.nonzero((c >= 0.62) & (c < 1.5))):  # отсвет на корке вокруг трещины
            f = 0.42 * glow
            img[yy, xx][:3] = [int(round(a * f + b * (1 - f))) for a, b in zip(hot[yy, xx][:3], img[yy, xx][:3])]
        D.save(img, f"block/{name}")
        # кристалл: грань светлее кверху, косая блик-полоса рвётся шумом
        y, x = np.mgrid[0:16, 0:16]
        k = 3.7 - y * 0.12 + 0.9 * D.noise(46, 16, 3, 5) - (0.8 if glow < 1 else 0)
        D.save(D.shade(pal, k), f"block/{name}_crystal")


def star(hot):
    """Упавшая звезда: оплавленный валун ступенями, из него в разные стороны растут кристаллы."""
    n = "fallen_star" if hot else "fallen_star_cool"
    m = A.pixeled(A.Model({"particle": f"arcanum:block/{n}", "stone": f"arcanum:block/{n}", "crust": "arcanum:block/fallen_star_crust", "gem": f"arcanum:block/{n}_crystal"}))
    A.oct_solid(m, [(0, 2, 5, 2, "stone"), (2, 6, 6, 2.4, "stone"), (6, 8, 5, 2, "stone"), (8, 10, 3, 1.2, "stone")])
    for i, e in enumerate(m.elements):   # трещины не на каждой грани: остальные — голая корка
        for k, f in enumerate(sorted(e["faces"])):
            if (i * 5 + k * 3) % 7 in (0, 2, 3, 5):
                e["faces"][f]["texture"] = "#crust"
    at = len(m.elements)
    # каждый кристалл — столбик и кончик потоньше; наклоны разные, ни один не прямо вверх
    for (x, z), w, h, axis, ang, y0 in (((9, 7), 3, 5, "z", -22.5, 8), ((5, 8), 2, 5, "z", 22.5, 6), ((8, 11), 2, 4, "x", 22.5, 6.5), ((11, 10), 2, 3, "z", -45, 5), ((7, 4), 2, 3, "x", -45, 5.5)):
        rot = (axis, ang, (x, y0, z))
        a = w / 2
        m.box((x - a, y0, z - a), (x + a, y0 + h, z + a), "gem", rot=rot, faces=("north", "south", "east", "west", "up"))
        b = max(0.5, a - 0.5)
        m.box((x - b, y0 + h, z - b), (x + b, y0 + h + 1.5, z + b), "gem", rot=rot, faces=("north", "south", "east", "west", "up"))
    if hot:
        for e in m.elements[at:]:
            e["neoforge_data"] = {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}
    A.separate_coplanar_elements(n, m.elements)
    m.write(n)


def art():
    A.shift_palettes()
    A.scale(1)
    textures()
    star(True)
    star(False)
    print("events 4.142: луна и звезда")


# ---------- данные ----------

def data():
    G.write(G.ASSETS / "blockstates" / "fallen_star.json", {"variants": {
        f"lit={'true' if hot else 'false'}": [{"model": "arcanum:block/fallen_star" + ("" if hot else "_cool"), **({"y": y} if y else {})} for y in (0, 90, 180, 270)]
        for hot in (True, False)}})
    G.write(G.ASSETS / "models" / "item" / "fallen_star.json", {"parent": "arcanum:block/fallen_star"})
    for n in ("storm_bottle", "crimson_tear"):
        G.write(G.ASSETS / "models" / "item" / f"{n}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{n}"}})
    horn = {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/crimson_horn"}}
    G.write(G.ASSETS / "models" / "item" / "crimson_horn.json", horn)
    hot = {"condition": "minecraft:block_state_property", "block": "arcanum:fallen_star", "properties": {"lit": "true"}}
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / "fallen_star.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [
        {"type": "minecraft:alternatives", "children": [
            {"type": "minecraft:item", "name": "arcanum:star_fragment", "conditions": [hot], "functions": [
                {"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": 2, "max": 4}},
                {"function": "minecraft:apply_bonus", "enchantment": "minecraft:fortune", "formula": "minecraft:uniform_bonus_count", "parameters": {"bonusMultiplier": 1}}]},
            {"type": "minecraft:item", "name": "arcanum:star_fragment"}]}]}]})
    G.tag("minecraft/tags/block/mineable/pickaxe", "arcanum:fallen_star")
    G.write(G.DATA / G.NS / "tags" / "block" / "star_crater.json", {"values": [
        "#minecraft:dirt", "#minecraft:sand", "#minecraft:base_stone_overworld", "#minecraft:terracotta", "minecraft:gravel", "minecraft:clay", "minecraft:snow_block",
        "minecraft:sandstone", "minecraft:red_sandstone", "minecraft:calcite", "minecraft:snow", "minecraft:packed_ice"]})
    G.write(G.DATA / G.NS / "loot_table" / "gameplay" / "crimson_night.json", {"type": "minecraft:gift", "pools": [
        G.pool(1, 1, G.entry("crimson_tear", 1, 2, 4)),
        G.pool(1, 1, G.entry("insight_dust", 1, 3, 6)),
        G.pool(3, 4, G.entry("starsilver_ingot", 8, 2, 4), G.entry("ether_steel_ingot", 4, 1, 2), G.entry("minecraft:diamond", 5, 1, 3), G.entry("star_fragment", 6, 2, 3),
               G.entry("minecraft:golden_apple", 3), G.entry("purifying_salt", 6, 3, 6), G.entry("minecraft:experience_bottle", 6, 4, 8)),
        {"rolls": 1, "entries": [G.entry("forbidden_scroll", 1)], "conditions": [{"condition": "minecraft:random_chance", "chance": 0.2}]}]})
    G.write(G.DATA / G.NS / "recipe" / "runic" / "crimson_horn.json", {
        "type": "arcanum:runic", "research": "arcanum:basics/crimson_night", "ether": 40, "crystals": {"arcanum:corruptio": 2, "arcanum:telum": 1},
        "pattern": ["TB ", "GSB", " TB"], "key": {"T": {"item": "arcanum:crimson_tear"}, "B": {"item": "minecraft:bone"}, "G": {"item": "minecraft:gold_ingot"},
                                                  "S": {"item": "arcanum:starsilver_ingot"}}, "result": {"id": "arcanum:crimson_horn"}})


RESEARCH = {
    "basics/ether_storm": {
        "tab": "arcanum:basics", "position": [-2, 0], "icon": {"item": "arcanum:storm_bottle"}, "parents": ["arcanum:basics/awakening"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:storm_bottle", "amount": 1}],
                    "pages": ["arcanum:basics/ether_storm/1", "arcanum:basics/ether_storm/2"]}]},
    "basics/starfall": {
        "tab": "arcanum:basics", "position": [-4, 0], "icon": {"item": "arcanum:fallen_star"}, "parents": ["arcanum:basics/ether_storm"],
        "stages": [{"requirements": [{"type": "scan", "target": "arcanum:fallen_star"}],
                    "pages": ["arcanum:basics/starfall/1"]}]},
    "basics/crimson_night": {
        "tab": "arcanum:basics", "position": [-6, 0], "icon": {"item": "arcanum:crimson_tear"}, "parents": ["arcanum:basics/starfall"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:crimson_tear", "amount": 1}],
                    "pages": ["arcanum:basics/crimson_night/1", "arcanum:basics/crimson_night/2", {"recipe": "arcanum:runic/crimson_horn"}]}]},
}

RU = {
    "block.arcanum.fallen_star": "Упавшая звезда",
    "entity.arcanum.falling_star": "Падающая звезда",
    "item.arcanum.storm_bottle": "Буря в бутылке",
    "item.arcanum.crimson_horn": "Багровый рог",
    "item.arcanum.crimson_tear": "Багровая слеза",
    "tooltip.arcanum.storm_bottle": "ПКМ — откупорить: посохам +%s эфира, молнии бьют до %s чудовищ рядом",
    "tooltip.arcanum.crimson_horn": "Протрубите после заката, и ночь станет багровой. Хватает на четыре раза",
    "tooltip.arcanum.crimson_tear": "Застыла на порченом, которого подняла красная луна",
    "message.arcanum.crimson_horn.silent": "Рог молчит: здесь его некому услышать",
    "message.arcanum.crimson_horn.busy": "Небо занято: дождитесь, пока уйдёт нынешнее",
    "message.arcanum.crimson_horn.day": "Рог отзовётся только после заката",
    "message.arcanum.event.ether_storm.begin": "Небо лиловеет. Идёт эфирная буря!",
    "message.arcanum.event.ether_storm.end": "Эфирная буря уходит",
    "message.arcanum.event.starfall.begin": "Звёзды срываются с неба. Звездопад!",
    "message.arcanum.event.starfall.end": "Звездопад закончился",
    "message.arcanum.event.crimson_night.begin": "Восходит красная луна. Этой ночью не уснуть",
    "message.arcanum.event.crimson_night.end": "Красная луна зашла. Порченые рассыпаются",
    "message.arcanum.event.crimson_night.no_sleep": "Под красной луной не уснуть",
    "message.arcanum.event.crimson_night.siege": "Порченые идут к башне! Не подпускайте их к сердцу",
    "message.arcanum.event.crimson_night.wave": "Волна %s из %s",
    "message.arcanum.event.crimson_night.lost": "Сердце башни погасло. Осколки уцелели: влейте эфир, и оно проснётся снова",
    "message.arcanum.event.crimson_night.won": "Башня выстояла! +%s Теории",
    "bossbar.arcanum.siege": "Сердце башни. Волна %s из %s, порченых: %s",
    "bossbar.arcanum.siege.pause": "Сердце башни. Близится волна %s из %s",
    "commands.arcanum.event.stop": "Небо успокоилось",
    "research.arcanum.basics.ether_storm": "Эфирная буря",
    "research.arcanum.basics.ether_storm.desc": "Небо лиловое, а посох теплеет в руке.",
    "journal.arcanum.basics.ether_storm.1": "Иногда днём небо становится **лиловым**, и по нему идут полотнища света. Аура в такие часы прибывает вчетверо быстрее, а посохи под открытым небом заряжаются сами. Молнии бурь ищут **узлы силы**: узел от удара наполняется до краёв и роняет кристаллы своих эссенций.",
    "journal.arcanum.basics.ether_storm.2": "Узел после молнии две минуты искрит, и видно его даже без Монокля. Я поднёс к нему **пустую бутылку** и поймал кусочек бури. Если откупорить её в бою, посохи зарядятся, а молнии ударят по чудовищам. Ещё одно наблюдение: **громоотвод** забирает молнию себе, и ауральная стойка под ним заряжает посох почти целиком.",
    "research.arcanum.basics.starfall": "Звездопад",
    "research.arcanum.basics.starfall.desc": "Одна из них упала совсем рядом.",
    "journal.arcanum.basics.starfall.1": "В ясные ночи **звёзды** срываются с неба, и некоторые долетают до земли. Сначала слышен свист, потом виден след, потом земля вздрагивает. На дне кратера лежит сама звезда. Горячая обжигает, но в ней **два–четыре осколка**; за несколько минут она остывает, и остаётся один. Нужна кирка. К домам и к проснувшимся башням звёзды не падают.",
    "research.arcanum.basics.crimson_night": "Багровая ночь",
    "research.arcanum.basics.crimson_night.desc": "Красная луна поднимает всё, что тронула Скверна.",
    "journal.arcanum.basics.crimson_night.1": "Когда мир узнаёт вкус Скверны, однажды восходит **красная луна**. Уснуть под ней нельзя. Порченые бродят повсюду, а к **проснувшейся башне** идут войском: четыре волны, одна больше другой. Им нужно сердце. Стоит им подойти к башне вплотную, и они тянут из него силу, пока оно не погаснет.",
    "journal.arcanum.basics.crimson_night.2": "Бейте тех, кто добрался до стен, первыми. После каждой волны сердце немного крепнет. Выстоит — башня одарит защитников, и Скверна вокруг отступит. Погаснет — осколки останутся на месте, нужно только влить эфир заново. С порченых этой ночи падают **багровые слёзы**. Из них выходит рог, который зовёт красную луну, когда вы сами к ней готовы.",
}

EN = {
    "block.arcanum.fallen_star": "Fallen Star",
    "entity.arcanum.falling_star": "Falling Star",
    "item.arcanum.storm_bottle": "Storm in a Bottle",
    "item.arcanum.crimson_horn": "Crimson Horn",
    "item.arcanum.crimson_tear": "Crimson Tear",
    "tooltip.arcanum.storm_bottle": "Use to uncork: +%s ether to your staffs, lightning hits up to %s monsters nearby",
    "tooltip.arcanum.crimson_horn": "Blow it after sunset and the night turns crimson. Lasts for four calls",
    "tooltip.arcanum.crimson_tear": "Hardened on a corrupted creature raised by the red moon",
    "message.arcanum.crimson_horn.silent": "The horn is silent: no one here can hear it",
    "message.arcanum.crimson_horn.busy": "The sky is busy: wait until this passes",
    "message.arcanum.crimson_horn.day": "The horn only answers after sunset",
    "message.arcanum.event.ether_storm.begin": "The sky turns violet. An ether storm is here!",
    "message.arcanum.event.ether_storm.end": "The ether storm is leaving",
    "message.arcanum.event.starfall.begin": "Stars are tearing loose from the sky. Starfall!",
    "message.arcanum.event.starfall.end": "The starfall is over",
    "message.arcanum.event.crimson_night.begin": "A red moon rises. There will be no sleep tonight",
    "message.arcanum.event.crimson_night.end": "The red moon has set. The corrupted crumble away",
    "message.arcanum.event.crimson_night.no_sleep": "You cannot sleep under the red moon",
    "message.arcanum.event.crimson_night.siege": "The corrupted march on the tower! Keep them away from its heart",
    "message.arcanum.event.crimson_night.wave": "Wave %s of %s",
    "message.arcanum.event.crimson_night.lost": "The tower heart has gone dark. Its shards survived: pour in ether and it will wake again",
    "message.arcanum.event.crimson_night.won": "The tower stands! +%s Theory",
    "bossbar.arcanum.siege": "Tower heart. Wave %s of %s, corrupted: %s",
    "bossbar.arcanum.siege.pause": "Tower heart. Wave %s of %s is coming",
    "commands.arcanum.event.stop": "The sky is calm again",
    "research.arcanum.basics.ether_storm": "Ether Storm",
    "research.arcanum.basics.ether_storm.desc": "The sky is violet, and the staff grows warm in my hand.",
    "journal.arcanum.basics.ether_storm.1": "Some days the sky turns **violet** and sheets of light drift across it. Aura returns four times faster then, and staffs under the open sky charge by themselves. The lightning of these storms seeks **aura nodes**: a struck node fills to the brim and drops crystals of its essences.",
    "journal.arcanum.basics.ether_storm.2": "A struck node sparks for two minutes and can be seen even without the Monocle. I held out an **empty bottle** and caught a piece of the storm. Uncorked in a fight, it charges staffs while lightning strikes the monsters. One more note: a **lightning rod** takes the bolt for itself, and an aural stand below it charges a staff almost to the full.",
    "research.arcanum.basics.starfall": "Starfall",
    "research.arcanum.basics.starfall.desc": "One of them fell very close.",
    "journal.arcanum.basics.starfall.1": "On some nights **stars** tear loose from the sky, and a few reach the ground. First comes a whistle, then a trail, then the earth jumps. The star itself lies at the bottom of the crater. A hot one burns, but holds **two to four fragments**; in a few minutes it cools, and only one is left. Bring a pickaxe. Stars never fall on houses or near awakened towers.",
    "research.arcanum.basics.crimson_night": "Crimson Night",
    "research.arcanum.basics.crimson_night.desc": "The red moon raises everything Corruption has touched.",
    "journal.arcanum.basics.crimson_night.1": "Once the world knows the taste of Corruption, one evening a **red moon** rises. No one can sleep under it. The corrupted wander everywhere, and against an **awakened tower** they march as an army: four waves, each larger than the last. They want its heart. Once they reach the tower walls, they drain it until it goes dark.",
    "journal.arcanum.basics.crimson_night.2": "Strike those at the walls first. The heart recovers a little after every wave. If it holds, the tower rewards its defenders and the Corruption around it retreats. If it goes dark, the shards stay in place, and it only needs ether again. The corrupted of this night drop **crimson tears**. They make a horn that calls the red moon when you are ready for it.",
}

GUIDE = {
    "ru_ru": {"id": "world_events", "icon": "arcanum:storm_bottle", "title": "События мира", "content": [
        "Когда в мире есть хоть один арканист, раз в несколько дней небо меняется. События случаются только в обычном мире, не раньше третьего дня, и одно за другим не повторяются.",
        {"items": ["arcanum:storm_bottle", "arcanum:fallen_star", "arcanum:crimson_tear", "arcanum:crimson_horn"]},
        {"h": "Эфирная буря"},
        "Днём, около четырёх минут. Аура прибывает **вчетверо быстрее**, посохи под открытым небом заряжаются сами. Молнии бьют в **узлы силы**: узел наполняется, роняет кристаллы и две минуты искрит. Поднесите к нему **пустую бутылку** и получите бурю в бутылке: посохам эфир, чудовищам молнии.",
        "Поставьте **громоотвод** и под ним, не ниже пяти блоков, ауральную стойку с посохом: пойманная молния зарядит его.",
        {"h": "Звездопад"},
        "Ночью, пять минут. Рядом с вами падают звёзды: сначала свист, потом удар и кратер. В горячей звезде **2–4 звёздных осколка**, в остывшей один. Нужна кирка, а стоять на горячей больно. Рядом с постройками и у проснувшихся башен звёзды не падают.",
        {"h": "Багровая ночь"},
        "Приходит, когда кто-то разбудил башню или изучил Скверну. Спать нельзя, вокруг бродят порченые. К **проснувшейся башне**, если вы рядом, идут **четыре волны**. Полоса вверху показывает стойкость сердца: её отнимают те, кто добрался до башни.",
        "Выстояли — награда каждому защитнику, Скверна вокруг убывает. Сердце погасло — влейте в него эфир заново, осколки целы. С порченых падают **багровые слёзы**, из них делают **Багровый рог**: он зовёт красную луну, когда вы готовы.",
        {"tip": "Частоту событий и саму багровую ночь можно изменить в настройках мода, раздел worldEvents."}]},
    "en_us": {"id": "world_events", "icon": "arcanum:storm_bottle", "title": "World Events", "content": [
        "Once the world has at least one arcanist, the sky changes every few days. Events happen only in the Overworld, not before the third day, and the same one never comes twice in a row.",
        {"items": ["arcanum:storm_bottle", "arcanum:fallen_star", "arcanum:crimson_tear", "arcanum:crimson_horn"]},
        {"h": "Ether storm"},
        "By day, about four minutes. Aura returns **four times faster**, and staffs under the open sky charge by themselves. Lightning strikes **aura nodes**: the node fills up, drops crystals and sparks for two minutes. Hold out an **empty bottle** to get a storm in a bottle: ether for your staffs, lightning for monsters.",
        "Place a **lightning rod** and, within five blocks below it, an aural stand with a staff: the caught bolt will charge it.",
        {"h": "Starfall"},
        "By night, five minutes. Stars fall near you: first a whistle, then the impact and a crater. A hot star holds **2–4 star fragments**, a cooled one just one. Bring a pickaxe, and mind that standing on a hot star hurts. Stars never fall near buildings or awakened towers.",
        {"h": "Crimson night"},
        "Comes once someone has awakened a tower or studied Corruption. There is no sleep, and the corrupted wander around. If you are near an **awakened tower**, **four waves** march on it. The bar at the top shows the strength of its heart: those who reach the tower drain it.",
        "Hold out, and every defender gets a reward while the Corruption around recedes. If the heart goes dark, pour ether into it again; the shards are safe. The corrupted drop **crimson tears**, which make the **Crimson Horn**: it calls the red moon when you are ready.",
        {"tip": "The frequency of events and the crimson night itself can be changed in the mod settings, section worldEvents."}]},
}


def texts():
    for name, r in RESEARCH.items():
        G.write(G.DATA / G.NS / G.NS / "research" / f"{name}.json", r)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "mad_crypt") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    todo = sys.argv[1:] or ["art", "data"]
    if "art" in todo:
        art()
    if "data" in todo:
        data()
        texts()
        print("events 4.142: данные и тексты")
