"""Раздел книги-гайда «Руды и материалы» (п. 4.108): вставляет главу после «Мира» и правит строку о янтаре.
Запуск из корня мода: python tools/guide_ores.py (повторный запуск ничего не меняет)."""
import json

ITEMS = {"items": ["arcanum:luminite_ore", "arcanum:prismatite_ore", "arcanum:ash_iron_ore", "arcanum:storm_quartz_ore",
                   "arcanum:blightglass_cluster", "arcanum:amber"]}
ITEMS2 = {"items": ["arcanum:luminite", "arcanum:prismatite", "arcanum:ash_iron_ingot", "arcanum:storm_quartz",
                    "arcanum:blightglass_shard", "arcanum:luminite_block"]}
CH = {
    "ru_ru": {"id": "ores", "icon": "arcanum:luminite", "title": "Руды и материалы", "content": [
        ITEMS,
        "**Грозовой кварц** — бело-голубые кристаллы в камне гор (луга, склоны, пики), в 2–32 блоках под поверхностью. В грозу руда искрит, а добытая в грозу отдаёт ещё один-два кристалла. Нужна железная кирка.",
        "{\"h\": \"Изнанка\"}",
        "В камне Изнанки у каждого края своя руда (железная кирка): **люминит** — мятные самородки во мху, Вуальном лесу и топи, руда светится сама; **призматит** — переливчатые призмы в Кристальных шпилях; **пепельное железо** — тёмные комья с тлеющими искрами под Пепельной пустошью. Пепельное железо плавят в слиток в печи или плавильне.",
        "{\"h\": \"Скверна и мёд\"}",
        "В чанках Прорыва из земли прорастают друзы **скверностекла**. Разбитая без Шёлкового касания друза с шансом в четверть даёт временное Помутнение. Натёк смолы в **Медовом лесу** отдаёт **янтарь** — 1–3 куска.",
        ITEMS2,
        "Из четырёх кристаллов (люминит, призматит, кварц, скверностекло, янтарь) складывается блок, из девяти слитков — блок пепельного железа; блоки разбираются обратно. Блок люминита светит ярче факела, блок кварца искрит в грозу.",
        {"tip": "Каждый материал можно растворить в тигле: в люмините — Свет, в кварце — Буря, в янтаре — Время, в скверностекле — Скверна."},
    ]},
    "en_us": {"id": "ores", "icon": "arcanum:luminite", "title": "Ores and Materials", "content": [
        ITEMS,
        "**Storm quartz** — white-blue crystals in mountain stone (meadows, slopes, peaks), 2–32 blocks below the surface. In a thunderstorm the ore sparks, and mined during one it yields one or two extra crystals. Needs an iron pickaxe.",
        "{\"h\": \"The Underside\"}",
        "Each Underside region has its own ore in its stone (iron pickaxe): **luminite** — mint nuggets in the moss, the Veil Forest and the mire, the ore glows by itself; **prismatite** — shimmering prisms in the Crystal Spires; **ash iron** — dark lumps with smouldering sparks beneath the Ash Waste. Ash iron is smelted into ingots in a furnace or blast furnace.",
        "{\"h\": \"Blight and Honey\"}",
        "In Breach chunks, **blightglass** clusters sprout from the ground. A cluster broken without Silk Touch has a one-in-four chance to give temporary Warp. Resin drips in the **Honey Forest** yield **amber** — 1–3 pieces.",
        ITEMS2,
        "Four crystals (luminite, prismatite, quartz, blightglass, amber) make a block, nine ingots a block of ash iron; blocks split back. A block of luminite shines brighter than a torch, a block of quartz sparks in a storm.",
        {"tip": "Every material dissolves in the crucible: luminite holds Light, quartz Tempest, amber Time, blightglass Blight."},
    ]},
}
AMBER = {
    "ru_ru": ("Янтарную друзу снимают киркой; из четырёх кусков янтаря собирают **янтарный блок**.",
              "Натёк янтаря разбивают киркой — он отдаёт 1–3 **янтаря**; из четырёх собирают **янтарный блок**."),
    "en_us": ("Mine an amber druse with a pickaxe; four pieces of amber make an **amber block**.",
              "Break an amber drip with a pickaxe for 1–3 **amber**; four make an **amber block**."),
}

for code, ch in CH.items():
    f = f"src/main/resources/assets/arcanum/guide/{code}.json"
    d = json.load(open(f, encoding="utf-8"))
    ch["content"] = [json.loads(x) if isinstance(x, str) and x.startswith("{") else x for x in ch["content"]]
    ids = [c["id"] for c in d["chapters"]]
    if "ores" in ids:
        d["chapters"][ids.index("ores")] = ch
    else:
        d["chapters"].insert(ids.index("world") + 1, ch)
    for c in d["chapters"]:
        c["content"] = [x.replace(*AMBER[code]) if isinstance(x, str) else x for x in c["content"]]
    open(f, "w", encoding="utf-8", newline="\n").write(json.dumps(d, indent=2, ensure_ascii=False) + "\n")
print("guide: ok")
