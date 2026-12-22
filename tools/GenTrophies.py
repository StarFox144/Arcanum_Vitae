"""Трофеи боссов тира 4 (п. 4.112): Копьё Порога, Студенистый хлыст, Набатный кистень, Игла Ткача — теги чар,
переводы и абзац книги-гайда. Падают с боссов (код боссов), рецептов нет. Модели, текстуры и значки — GenArt
(trophies_112), GenGeo, GenIcons --weapons. Запуск из корня мода: python tools/GenTrophies.py (повторный запуск
ничего не дублирует)."""
import json
import pathlib

ROOT = pathlib.Path("src/main/resources")
DATA, ASSETS = ROOT / "data", ROOT / "assets" / "arcanum"

TROPHIES = ["threshold_spear", "jelly_whip", "toll_flail", "needle_rapier"]
TAGS = {  # тег: предметы (без пространства имён — оно добавляется)
    ("minecraft", "swords"): ["needle_rapier"],
    ("minecraft", "enchantable/sharp_weapon"): ["threshold_spear", "jelly_whip", "toll_flail"],
    ("minecraft", "enchantable/fire_aspect"): ["threshold_spear", "jelly_whip", "toll_flail"],
    ("minecraft", "enchantable/durability"): ["threshold_spear", "jelly_whip", "toll_flail"],
}

NAMES = {
    "ru_ru": {
        "item.arcanum.threshold_spear": "Копьё Порога",
        "tooltip.arcanum.threshold_spear": "Трофей Стража Порога. Зажмите ПКМ и отпустите — разлом: из пола на 9 блоков вперёд растут шипы и подбрасывают врагов. В руке вас не сбить с ног.",
        "item.arcanum.jelly_whip": "Студенистый хлыст",
        "tooltip.arcanum.jelly_whip": "Трофей Матери Слизи. Бьёт на 3 блока дальше, удар липнет. ПКМ — хлёст на 12 блоков: существо притягивает к вам, а блок — вас к нему.",
        "item.arcanum.toll_flail": "Набатный кистень",
        "tooltip.arcanum.toll_flail": "Трофей Безмолвного Хора. Удар звенит и ослабляет. Зажмите ПКМ и отпустите — набат: кольцо звука бьёт и отбрасывает врагов, отбивает летящие стрелы.",
        "item.arcanum.needle_rapier": "Игла Ткача",
        "tooltip.arcanum.needle_rapier": "Трофей Ткача Миров. Быстрая; третий укол подряд связывает цель петлёй. ПКМ — стежок: рывок по нити на 8 блоков, все на пути ранены и связаны.",
    },
    "en_us": {
        "item.arcanum.threshold_spear": "Threshold Spear",
        "tooltip.arcanum.threshold_spear": "Trophy of the Threshold Guardian. Hold use and release — rift: spikes burst from the floor 9 blocks ahead and toss foes up. Keeps your footing while held.",
        "item.arcanum.jelly_whip": "Jelly Whip",
        "tooltip.arcanum.jelly_whip": "Trophy of the Mother of Slime. Reaches 3 blocks further, hits stick. Use — a 12-block lash: pulls a creature to you, or you to a block.",
        "item.arcanum.toll_flail": "Toll Flail",
        "tooltip.arcanum.toll_flail": "Trophy of the Silent Choir. Hits ring and weaken. Hold use and release — toll: a ring of sound strikes and throws foes back, turns flying arrows.",
        "item.arcanum.needle_rapier": "Weaver's Needle",
        "tooltip.arcanum.needle_rapier": "Trophy of the World Weaver. Quick; every third thrust in a row snares the target. Use — stitch: dash 8 blocks along a thread, wounding and snaring all in the way.",
    },
}

GUIDE_ITEMS = {"items": [f"arcanum:{n}" for n in TROPHIES]}
GUIDE = {
    "ru_ru": ("**Трофеи боссов**",
              "**Трофеи боссов** — с каждого босса Изнанки падает его оружие (с эха — нет): Копьё Порога (Страж Порога) бьёт дальше, а по ПКМ пускает по полу разлом с шипами; Студенистый хлыст (Матерь Слизи) бьёт на 3 блока, липнет и по ПКМ притягивает существо к вам или вас — к блоку; Набатный кистень (Безмолвный Хор) звенит при ударе, а по ПКМ бьёт набатом — кольцо звука отбрасывает врагов и отбивает стрелы; Игла Ткача (Ткач Миров) — быстрая рапира: третий укол связывает цель, ПКМ — рывок-стежок сквозь врагов. Чинятся тем, что падает с того же босса."),
    "en_us": ("**Boss trophies**",
              "**Boss trophies** — every Underside boss drops its weapon (echoes don't): the Threshold Spear (Threshold Guardian) reaches further and on use sends a rift of spikes along the floor; the Jelly Whip (Mother of Slime) strikes 3 blocks away, sticks, and on use pulls a creature to you or you to a block; the Toll Flail (Silent Choir) rings on every hit and on use tolls — a ring of sound throws foes back and turns arrows; the Weaver's Needle (World Weaver) is a quick rapier: every third thrust snares, use — a stitch dash through foes. Repair them with what the same boss drops."),
}


def write_tag(path, d):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(d, ensure_ascii=False).replace('{"replace"', '{ "replace"').replace(']}', '] }') + "\n",
                    encoding="utf-8", newline="\n")


def tags():
    for (ns, tag), names in TAGS.items():
        path = DATA / ns / "tags" / "item" / f"{tag}.json"
        d = json.loads(path.read_text(encoding="utf-8")) if path.exists() else {"replace": False, "values": []}
        for n in names:
            v = f"arcanum:{n}"
            if v not in d["values"]:
                d["values"].append(v)
        write_tag(path, d)


def lang():
    for code, names in NAMES.items():
        path = ASSETS / "lang" / f"{code}.json"
        lines = path.read_text(encoding="utf-8").split("\n")
        pos = next(i for i, l in enumerate(lines) if l.startswith('  "journal.arcanum.artifacts.ore_weapons.4":'))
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


def guide():
    for code, (mark, text) in GUIDE.items():
        path = ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        content = next(c for c in d["chapters"] if c["id"] == "gear")["content"]
        idx = next((i for i, x in enumerate(content) if isinstance(x, str) and x.startswith(mark)), None)
        if idx is not None:
            content[idx] = text
        else:
            ore = next(i for i, x in enumerate(content) if isinstance(x, str)
                       and x.startswith(("**Оружие из новых руд**", "**Weapons of the new ores**")))
            content[ore + 1:ore + 1] = [GUIDE_ITEMS, text]
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    tags()
    lang()
    guide()
    print("trophies: ok")
