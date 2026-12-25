"""Безумный маг и его Склеп (п. 4.140): пюпитр с гримуаром, страница-лезвие, состояния, теги, добыча, структура, записи журнала,
переводы, глава гайда. Существа — GenArt + GenGeo, значок гримуара — GenItems, звуки — GenSounds.

Запуск из корня мода: python tools/GenMage.py [art|data] (повторный запуск ничего не дублирует). Модели пюпитра запекает
Blender: ONLY=mad_lectern,mad_lectern_empty … tools/blender/voxel_only.py."""
import json
import pathlib
import sys

import numpy as np

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenArt as A  # noqa: E402
import GenDecor as D  # noqa: E402
import GenTower as G  # noqa: E402

PARCH = [0x5E4A2E, 0x8A7148, 0xAF9566, 0xCDB687, 0xE2CFA4, 0xF0E3C2, 0xFAF2DC]
HIDE = [0x170A22, 0x2A1238, 0x401C54, 0x5A2A74, 0x763C94, 0x9656B4]
INK = (74, 30, 96)
VIOLET = (178, 84, 226)


# ---------- картинки ----------

def scribble(img, x0, x1, y, rng, col, step=1):
    """Строка безумца: рваная, ползёт вверх-вниз, местами обрывается."""
    yy = y
    for x in range(x0, x1):
        if rng.random() < 0.2:
            continue
        if rng.random() < 0.25:
            yy = y + int(rng.integers(-1, 2)) * step
        if 0 <= yy < img.shape[0]:  # чернила выцвели: контрастные строки читались буквами
            f = 0.62 if col == VIOLET else rng.uniform(0.26, 0.44)
            img[yy, x] = [int(round(c * f + b * (1 - f))) for c, b in zip(col, img[yy, x][:3])] + list(img[yy, x][3:])


def textures():
    # раскрытый гримуар сверху: два листа, исписанных вкривь, клякса и лиловая строка
    n, rng = 32, np.random.default_rng(4140)
    k = 4.3 + 0.8 * D.noise(41, n, 5, 5) + rng.uniform(-0.3, 0.3, (n, n))
    x = np.arange(n)
    k -= np.clip(1.6 - np.abs(x - 15.5) * 0.5, 0, 9)[None, :] * 0.9
    k[:, [0, n - 1]] -= 1.3
    k[[0, n - 1], :] -= 1.0
    img = D.shade(PARCH, k)
    for i, y in enumerate(range(4, 28, 3)):
        scribble(img, 3 + i % 2, 13 - (i * 5) % 4, y, rng, INK)
        scribble(img, 18, 29 - (i * 3) % 5, y + (i % 3 == 1), rng, VIOLET if i in (2, 5) else INK)
    for yy, xx in ((22, 6), (22, 7), (23, 6), (23, 7), (24, 7), (21, 7), (23, 8)):
        img[yy, xx][:3] = [int(round(c * 0.6 + b * 0.4)) for c, b in zip((44, 18, 58), img[yy, xx][:3])]
    D.save(img, "block/mad_lectern_book")
    # обрез: пачка листов
    k = np.tile((np.arange(16) % 2 * 1.4 + 2.4)[:, None], (1, 16)) + rng.uniform(-0.6, 0.6, (16, 16))
    D.save(D.shade(PARCH, k), "block/mad_lectern_pages")
    # кожа переплёта
    k = 2.2 + 1.0 * D.noise(42, 16, 4, 4) + rng.uniform(-0.45, 0.45, (16, 16))
    D.save(D.shade(HIDE, k), "block/mad_lectern_hide")
    # страница-лезвие: рваные края, строки, одна лиловая
    n = 16
    k = 4.6 + 0.8 * D.noise(43, n, 3, 3) + rng.uniform(-0.3, 0.3, (n, n))
    k[:, 0] -= 1.2
    k[n - 1] -= 1.4
    img = D.shade(PARCH, k)
    for i, y in enumerate((3, 5, 8, 10, 12)):
        scribble(img, 2, 14 - (i * 3) % 4, y, rng, VIOLET if i == 2 else INK, 0)
    a = np.full((n, n), 255.0)
    for i in range(n):
        if rng.random() < 0.35:
            a[i, n - 1] = 0
        if rng.random() < 0.3:
            a[0, i] = 0
    a[0, 0] = a[0, n - 1] = a[n - 1, n - 1] = a[n - 1, 0] = a[1, n - 1] = a[n - 2, n - 1] = 0
    D.save(img, "entity/page_blade", a)


def lectern(book):
    """Пюпитр: мраморная ступенька, резная ножка, наклонная доска с бортиком; по бокам огарки. Чтец стоит с севера."""
    m = A.pixeled(A.Model({"particle": "arcanum:block/decor_wood", "wood": "arcanum:block/decor_wood", "marble": "arcanum:block/moon_marble", "brass": D.BRASS,
                           "wax": "arcanum:block/decor_wax", "page": "arcanum:block/mad_lectern_book", "edge": "arcanum:block/mad_lectern_pages",
                           "hide": "arcanum:block/mad_lectern_hide"}))
    A.oct_solid(m, [(0, 2, 6, 2.4, "marble"), (2, 3, 5, 2, "marble"), (3, 4, 3.5, 1.4, "wood"), (4, 10, 2, 0.8, "wood"), (5, 6, 2.5, 1, "brass"), (10, 11, 3.5, 1.4, "wood")])
    tilt = ("x", -22.5, (8, 12, 8))
    m.box((1, 11, 2), (15, 12, 14), "wood", rot=tilt)
    m.box((1, 12, 2), (15, 13, 3), "wood", rot=tilt)                                   # бортик, чтобы книга не съехала
    for x in (0, 14):
        m.box((x, 11, 12), (x + 2, 13, 14), "brass", rot=tilt)
    if book:
        m.box((2, 12, 3.5), (14, 12.5, 13.5), "hide", rot=tilt)
        for x0, x1, u in ((2.5, 8, 0), (8, 13.5, 8)):
            m.box((x0, 12.5, 4), (x1, 13.5, 13), {"north": "edge", "south": "edge", "east": "edge", "west": "edge", "up": "page", "down": "edge"}, rot=tilt,
                  uv={"up": [u, 0, u + 8, 16]})
            m.elements[-1]["neoforge_data"] = {"block_light": 7, "sky_light": 7, "ambient_occlusion": False}
        m.box((3.5, 13.5, 5), (7.5, 14, 12), {"up": "page", "north": "edge", "south": "edge", "east": "edge", "west": "edge"}, rot=tilt,
              faces=("up", "north", "south", "east", "west"), uv={"up": [1, 1, 7, 15]})      # приподнятый лист
        m.box((8.5, 14 - 0.5, 1.5), (9.5, 14, 4), "hide", rot=tilt)                         # ляссе свисает через бортик
    G.separate_coplanar_elements("mad_lectern", m.elements)  # совпавшие грани мерцали бы
    m.write("mad_lectern" if book else "mad_lectern_empty")


def art():
    A.shift_palettes()
    A.scale(1)
    textures()
    lectern(True)
    lectern(False)
    print("mage 4.140: пюпитр и страница")


# ---------- данные ----------

def data():
    rot = {"north": 0, "east": 90, "south": 180, "west": 270}
    G.write(G.ASSETS / "blockstates" / "mad_lectern.json", {"variants": {
        f"book={'true' if b else 'false'},facing={f}": {"model": "arcanum:block/mad_lectern" + ("" if b else "_empty"), **({"y": y} if y else {})}
        for b in (True, False) for f, y in rot.items()}})
    G.write(G.ASSETS / "models" / "item" / "mad_lectern.json", {"parent": "arcanum:block/mad_lectern"})
    G.write(G.ASSETS / "models" / "item" / "mad_mage_spawn_egg.json", {"parent": "minecraft:item/template_spawn_egg"})
    G.write(G.ASSETS / "models" / "item" / "madman_grimoire.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/madman_grimoire"}})
    G.self_drop("mad_lectern")
    G.tag("c/tags/entity_type/bosses", "arcanum:mad_mage")
    G.tag("minecraft/tags/entity_type/redirectable_projectile", "arcanum:page_blade")
    for t in ("wither_immune", "dragon_immune"):
        G.tag(f"minecraft/tags/block/{t}", "arcanum:mad_lectern")
    G.tag("c/tags/block/relocation_not_supported", "arcanum:mad_lectern")
    G.write(G.DATA / G.NS / "worldgen" / "structure" / "mad_mage_crypt.json", {
        "type": "arcanum:place_of_power", "kind": "mad_mage_crypt", "biomes": "#arcanum:has_mad_mage_crypt", "step": "surface_structures",
        "terrain_adaptation": "beard_thin", "spawn_overrides": {"monster": {"bounding_box": "full", "spawns": []}}})
    G.write(G.DATA / G.NS / "loot_table" / "chests" / "mad_mage_crypt.json", {"type": "minecraft:chest", "pools": [
        G.pool(1, 1, G.entry("forbidden_scroll", 1)),
        G.pool(1, 1, G.entry("insight_dust", 1, 1, 3)),                                     # ею будят хозяина
        G.pool(3, 5, G.entry("quicksilver", 8, 1, 4), G.entry("silent_dust", 6, 1, 2), G.entry("minecraft:ender_pearl", 6, 1, 3), G.entry("minecraft:bone", 8, 2, 6),
               G.entry("minecraft:candle", 5, 1, 3), G.entry("insight_dust", 5, 1, 2), G.entry("journal_scraps", 4, 1, 2), G.entry("minecraft:writable_book", 3),
               {"type": "minecraft:item", "name": "minecraft:book", "weight": 5, "functions": [{"function": "minecraft:enchant_randomly"}]})]})


RESEARCH = {
    "basics/mad_crypt": {
        "tab": "arcanum:basics", "position": [6, 8], "icon": {"item": "arcanum:mad_lectern"}, "parents": ["arcanum:basics/warp"],
        "stages": [{"requirements": [{"type": "scan", "target": "arcanum:mad_lectern"}],
                    "pages": ["arcanum:basics/mad_crypt/1", "arcanum:basics/mad_crypt/2"]}]},
    "basics/mad_mage": {
        "tab": "arcanum:basics", "position": [4, 8], "icon": {"item": "arcanum:madman_grimoire"}, "parents": ["arcanum:basics/mad_crypt"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:madman_grimoire", "amount": 1}],
                    "pages": ["arcanum:basics/mad_mage/1", {"entity": "arcanum:mad_mage"}, "arcanum:basics/mad_mage/2"]}]},
}

RU = {
    "entity.arcanum.mad_mage": "Безумный маг",
    "entity.arcanum.mage_double": "Двойник мага",
    "entity.arcanum.page_blade": "Страница-лезвие",
    "item.arcanum.mad_mage_spawn_egg": "Яйцо призыва Безумного мага",
    "item.arcanum.madman_grimoire": "Гримуар безумца",
    "block.arcanum.mad_lectern": "Пюпитр безумца",
    "tooltip.arcanum.madman_grimoire": "Трофей Безумного мага. ПКМ — книга сама читает случайную печать из вашего посоха. Эфир не тратится.",
    "tooltip.arcanum.madman_grimoire.cost": "Каждое чтение: +%s временного Помутнения",
    "message.arcanum.grimoire_silent": "Книга молчит: ей нужен посох с печатями",
    "message.arcanum.sigil_thread": "Маг тянет из посоха «%s»! Спрячьтесь за колонну или бейте его",
    "message.arcanum.sigil_stolen": "Печать «%s» украдена!",
    "message.arcanum.sigil_returned": "Печать «%s» вернулась в посох",
    "message.arcanum.sigil_locked": "Печать «%s» пока у мага",
    "message.arcanum.mage_round": "Хоровод! Запоминайте, какой сектор пола загорается",
    "message.arcanum.mage_defeated": "Безумный маг повержен: +%s Теории",
    "message.arcanum.lectern.peaceful": "Книга спит мирным сном",
    "message.arcanum.lectern.bound": "Чернила впитались. В книге снова кто-то шепчет",
    "message.arcanum.lectern.asleep": "Из книги доносится шёпот. Её хозяина разбудит пыль прозрения",
    "message.arcanum.lectern.empty": "Пюпитр пуст. Книга с пером снова станет гримуаром",
    "message.arcanum.lectern.wakes": "Страницы взметнулись. Безумный маг проснулся!",
    "research.arcanum.basics.mad_crypt": "Склеп безумца",
    "research.arcanum.basics.mad_crypt.desc": "Под разбитым куполом кто-то листает книгу.",
    "journal.arcanum.basics.mad_crypt.1": "На равнинах и холмах стоят ротонды из лунного мрамора с проломленным куполом. Под каждой глубокий колодец с лестницей, внизу коридор с **рунами-ловушками** и две кельи: в одной маг жил, в другой ставил опыты. Дальше круглый зал, где книги держатся на стенах без единого гвоздя.",
    "journal.arcanum.basics.mad_crypt.2": "Посреди зала **пюпитр** с гримуаром. Маг так долго писал эту книгу, что однажды остался в ней. Горсть **пыли прозрения** на раскрытые страницы разбудит его. В посохе лучше держать несколько печатей: одну он обязательно попробует отнять.",
    "research.arcanum.basics.mad_mage": "Безумный маг",
    "research.arcanum.basics.mad_mage.desc": "Он знал все печати. Свои он забыл первыми.",
    "journal.arcanum.basics.mad_mage.1": "Книга забрала своего хозяина обратно, но вырвать из неё несколько тетрадей я успел. **Гримуар безумца** читает печати из моего посоха вслух, и они срабатывают сами, без капли эфира. Какую он выберет, я не знаю. После каждого чтения мир ненадолго плывёт.",
    "journal.arcanum.basics.mad_mage.2": "Пюпитр остался пуст. Если положить на него **книгу с пером**, чернила впитаются, и к утру в ней снова будут шептать. Мага можно разбудить ещё раз.",
}

EN = {
    "entity.arcanum.mad_mage": "Mad Mage",
    "entity.arcanum.mage_double": "Mage's Double",
    "entity.arcanum.page_blade": "Page Blade",
    "item.arcanum.mad_mage_spawn_egg": "Mad Mage Spawn Egg",
    "item.arcanum.madman_grimoire": "Madman's Grimoire",
    "block.arcanum.mad_lectern": "Madman's Lectern",
    "tooltip.arcanum.madman_grimoire": "Trophy of the Mad Mage. Use — the book reads a random sigil from your staff by itself. No ether is spent.",
    "tooltip.arcanum.madman_grimoire.cost": "Each reading: +%s temporary Warp",
    "message.arcanum.grimoire_silent": "The book is silent: it needs a staff with sigils",
    "message.arcanum.sigil_thread": "The mage is pulling “%s” out of your staff! Hide behind a pillar or hit him",
    "message.arcanum.sigil_stolen": "The sigil “%s” is stolen!",
    "message.arcanum.sigil_returned": "The sigil “%s” is back in your staff",
    "message.arcanum.sigil_locked": "The mage still holds the sigil “%s”",
    "message.arcanum.mage_round": "The Round! Remember which part of the floor lights up",
    "message.arcanum.mage_defeated": "The Mad Mage is defeated: +%s Theory",
    "message.arcanum.lectern.peaceful": "The book sleeps peacefully",
    "message.arcanum.lectern.bound": "The ink has soaked in. Someone whispers in the book again",
    "message.arcanum.lectern.asleep": "A whisper comes from the book. Insight dust would wake its master",
    "message.arcanum.lectern.empty": "The lectern is empty. A book and quill will become the grimoire again",
    "message.arcanum.lectern.wakes": "Pages burst into the air. The Mad Mage awakens!",
    "research.arcanum.basics.mad_crypt": "The Madman's Crypt",
    "research.arcanum.basics.mad_crypt.desc": "Under a broken dome someone is turning pages.",
    "journal.arcanum.basics.mad_crypt.1": "Rotundas of moon marble with a broken dome stand on plains and hills. Under each lies a deep well with a staircase, and at the bottom a corridor with **trap runes** and two cells: the mage lived in one and experimented in the other. Beyond is a round hall where books cling to the walls without a single nail.",
    "journal.arcanum.basics.mad_crypt.2": "In the middle of the hall stands a **lectern** with a grimoire. The mage wrote that book for so long that one day he stayed in it. A handful of **insight dust** on the open pages will wake him. Keep several sigils in your staff: he will surely try to take one.",
    "research.arcanum.basics.mad_mage": "The Mad Mage",
    "research.arcanum.basics.mad_mage.desc": "He knew every sigil. He forgot his own first.",
    "journal.arcanum.basics.mad_mage.1": "The book took its master back, but I managed to tear out a few quires. The **Madman's Grimoire** reads the sigils of my staff aloud, and they work by themselves, without a drop of ether. I never know which one it will choose. After every reading the world swims for a while.",
    "journal.arcanum.basics.mad_mage.2": "The lectern is empty now. Lay a **book and quill** on it, the ink will soak in, and by morning something will whisper there again. The mage can be woken once more.",
}

GUIDE = {
    "ru_ru": {"id": "mad_crypt", "icon": "arcanum:madman_grimoire", "title": "Склеп безумца", "content": [
        "Разбитая ротонда из лунного мрамора, а под ней подземелье. Хозяин Склепа, **Безумный маг**, — босс на полпути до Изнанки: крепче Королевы Улья, но слабее Стража Порога.",
        {"items": ["arcanum:mad_lectern", "arcanum:insight_dust", "arcanum:madman_grimoire", "arcanum:forbidden_scroll"]},
        "**Дорога вниз.** Лестница вьётся вдоль стен колодца. В полу коридора **руны-ловушки**: обходите узорные плиты. В правой келье рассадник Шепчущих, в обеих сундуки, ещё один в нише зала напротив входа.",
        "**Начать бой.** Высыпьте **пыль прозрения** на раскрытую книгу посреди зала. Возьмите посох хотя бы с двумя печатями.",
        {"h": "Кража печати"},
        "Маг тянет к вам лиловую **нить**. Через две секунды печать окажется у него, и двадцать секунд вы не сможете ею колдовать, а он сможет: огненный камень с потолка, копьё, цепь молний, порыв, шипы или воронка. Нить рвётся, если спрятаться за **колонной**, отбежать дальше 16 блоков или нанести магу 12 урона. Тогда он оглушён, и удары по нему в полтора раза сильнее.",
        {"h": "Остальное"},
        "**Страницы** летят веером, их можно отбить ударом. **Руны** на полу вспыхивают через секунду. Ниже 60 % здоровья появляются **двойники**: у них посох в другой руке, а украденные карты кружат только вокруг настоящего.",
        "**Хоровод** (ниже 30 %). Секторы пола загораются по очереди, у каждого свой цвет и своя нота. Потом в том же порядке вспыхивает весь пол, кроме одного сектора: встаньте туда, куда показали. Кольцо, что бежит от мага к краю, доходит до стен точно к удару. С каждым разом ряд длиннее.",
        {"h": "Награда"},
        "**Гримуар безумца**: читает случайную печать из вашего посоха без эфира, но добавляет временное Помутнение. И **запретный свиток**. **Книга с пером**, положенная на пустой пюпитр, вернёт мага.",
        {"tip": "Карта Видений показывает и Склепы. Больше игроков — крепче маг."}]},
    "en_us": {"id": "mad_crypt", "icon": "arcanum:madman_grimoire", "title": "The Madman's Crypt", "content": [
        "A broken rotunda of moon marble with a dungeon below. Its master, the **Mad Mage**, is the boss halfway to the Underside: tougher than the Queen of the Hive, weaker than the Threshold Guardian.",
        {"items": ["arcanum:mad_lectern", "arcanum:insight_dust", "arcanum:madman_grimoire", "arcanum:forbidden_scroll"]},
        "**The way down.** The staircase winds along the walls of the well. There are **trap runes** in the corridor floor: walk around the patterned slabs. The right cell holds a Whisperer spawner, both cells have chests, and one more stands in the niche of the hall opposite the entrance.",
        "**Starting the fight.** Pour **insight dust** on the open book in the middle of the hall. Bring a staff with at least two sigils.",
        {"h": "Sigil theft"},
        "The mage stretches a violet **thread** to you. In two seconds the sigil is his: for twenty seconds you cannot cast it, but he can: a burning stone from the ceiling, a lance, chain lightning, a gust, spikes or a vortex. The thread snaps if you hide behind a **pillar**, run farther than 16 blocks or deal 12 damage to him. Then he is stunned and your hits are half again as strong.",
        {"h": "The rest"},
        "**Pages** fly in a fan, and you can knock them back. **Runes** on the floor burst in a second. Below 60% health **doubles** appear: they hold the staff in the other hand, and the stolen cards circle only around the real mage.",
        "**The Round** (below 30%). Parts of the floor light up one by one, each with its own colour and note. Then the whole floor flares in the same order, except for one part: stand where you were shown. The ring that runs from the mage to the edge arrives exactly with the strike. The row grows longer every time.",
        {"h": "Reward"},
        "The **Madman's Grimoire** reads a random sigil from your staff without ether but adds temporary Warp. And a **forbidden scroll**. A **book and quill** laid on the empty lectern brings the mage back.",
        {"tip": "The Map of Visions shows Crypts too. More players make the mage tougher."}]},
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
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "great_hive") + 1, chapter)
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
        print("mage 4.140: данные и тексты")
