"""Врата (п. 4.124): модели блоков, рецепты, добыча, разрушенные врата в мире, запись журнала, переводы, глава гайда.
Арка и завеса — GenArt.path_gate + GenGeo, значки — GenItems, звуки — GenSounds.
Запуск из корня мода: python tools/GenGate.py (повторный запуск ничего не дублирует)."""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402

RESEARCH = {
    "basics/gates": {
        "tab": "arcanum:basics", "position": [-4, 2], "icon": {"item": "arcanum:path_gate"}, "parents": ["arcanum:basics/shardite"],
        "stages": [{"requirements": [{"type": "scan", "target": "arcanum:path_gate"}],
                    "pages": ["arcanum:basics/gates/1", {"recipe": "arcanum:runic/path_gate"}, "arcanum:basics/gates/2", {"recipe": "arcanum:runic/path_rune"},
                              "arcanum:basics/gates/3"]}]},
}

RU = {
    "block.arcanum.path_gate": "Врата",
    "block.arcanum.path_gate_part": "Врата",
    "item.arcanum.path_rune": "Путевая руна",
    "tooltip.arcanum.path_rune.blank": "Пустая: коснитесь ею врат",
    "tooltip.arcanum.path_rune.mark": "Помнит: %s",
    "tooltip.arcanum.path_rune.hint": "Коснитесь ею других врат, чтобы связать их",
    "message.arcanum.gate.no_room": "Вратам нужно свободное место 5 на 5 блоков",
    "message.arcanum.gate.broken": "Арка разрушена. Нужно слитков Звёздного серебра: %s",
    "message.arcanum.gate.mended": "Арка снова цела",
    "message.arcanum.gate.ether": "Эфир врат: %s / %s",
    "message.arcanum.gate.marked": "Руна запомнила: %s",
    "message.arcanum.gate.busy": "Проход уже открыт",
    "message.arcanum.gate.busy_there": "Вторые врата сейчас заняты",
    "message.arcanum.gate.boss": "Рядом сильный враг. Врата не откроются",
    "message.arcanum.gate.poor": "Не хватает эфира: %s. Коснитесь врат посохом",
    "message.arcanum.gate.blocked": "Проём чем-то закрыт",
    "message.arcanum.gate.blocked_there": "Проём вторых врат чем-то закрыт",
    "message.arcanum.gate.link.ok": "Тропа проложена: %s",
    "message.arcanum.gate.link.self": "Это те же самые врата",
    "message.arcanum.gate.link.have": "Эта тропа уже есть: %s",
    "message.arcanum.gate.link.full": "Все шесть рун этих врат заняты",
    "message.arcanum.gate.link.full_there": "Все шесть рун тех врат заняты: %s",
    "message.arcanum.gate.link.gone": "Тех врат больше нет",
    "gui.arcanum.gate.unnamed": "Врата %s, %s",
    "gui.arcanum.gate.name": "Имя врат",
    "gui.arcanum.gate.open": "Открыть",
    "gui.arcanum.gate.close": "Закрыть проход",
    "gui.arcanum.gate.ether": "Эфир: %s / %s",
    "gui.arcanum.gate.cost": "Переход: %s",
    "gui.arcanum.gate.none": "Троп пока нет.\n\nКоснитесь этих врат пустой путевой руной, затем той же руной коснитесь других врат: между ними ляжет тропа.",
    "gui.arcanum.gate.where": "%s · эфир %s",
    "gui.arcanum.gate.blocks": "%s бл.",
    "gui.arcanum.gate.cut": "Разорвать тропу",
    "gui.arcanum.gate.cut.sure": "Нажмите ещё раз: тропа исчезнет, руна вернётся к вам",
    "gui.arcanum.gate.world.minecraft.overworld": "Обычный мир",
    "gui.arcanum.gate.world.minecraft.the_nether": "Незер",
    "gui.arcanum.gate.world.minecraft.the_end": "Край",
    "gui.arcanum.gate.world.arcanum.underside": "Изнанка",
    "hud.arcanum.gate.paths": "Троп: %s из %s",
    "research.arcanum.basics.gates": "Врата",
    "research.arcanum.basics.gates.desc": "Арка без стен. Кто-то ходил сквозь неё.",
    "journal.arcanum.basics.gates.1": "Среди полей и лесов встречаются разрушенные арки. Камни свода лежат вокруг, но помнят своё место: четыре слитка Звёздного серебра, и арка соберётся снова. Можно построить и свою, ей нужно свободное место 5 на 5 блоков. Врата копят эфир: понемногу из ауры, быстрее рядом с проснувшимся Сердцем башни. Быстрее всего коснуться их посохом. В запасе помещается 120 эфира.",
    "journal.arcanum.basics.gates.2": "Чтобы связать двое врат, нужна **путевая руна**. Коснитесь ею первых врат, и она их запомнит. Коснитесь вторых, и тропа ляжет в обе стороны, а руна останется в камне свода. У врат шесть таких камней, значит, шесть троп. Разорванная тропа возвращает руну. Назовите врата в их окне, а цвет завесы меняет любой краситель.",
    "journal.arcanum.basics.gates.3": "Откройте окно врат и выберите путь. Руны загорятся одна за другой, и проход будет открыт двенадцать секунд, в обе стороны. Пройдёт любой, кто коснётся завесы: и гость, и зверь, и всадник верхом. Платят врата, а не путник: чем дальше, тем дороже, но никогда не больше 80 эфира. Путь в другой мир стоит от 30, и так можно вернуться домой прямо из Изнанки. Пока рядом живой страж арены, врата молчат.",
}

EN = {
    "block.arcanum.path_gate": "Gate",
    "block.arcanum.path_gate_part": "Gate",
    "item.arcanum.path_rune": "Path Rune",
    "tooltip.arcanum.path_rune.blank": "Blank: touch a gate with it",
    "tooltip.arcanum.path_rune.mark": "Remembers: %s",
    "tooltip.arcanum.path_rune.hint": "Touch another gate to link the two",
    "message.arcanum.gate.no_room": "A gate needs 5 by 5 blocks of free space",
    "message.arcanum.gate.broken": "The arch is broken. Starsilver ingots needed: %s",
    "message.arcanum.gate.mended": "The arch is whole again",
    "message.arcanum.gate.ether": "Gate ether: %s / %s",
    "message.arcanum.gate.marked": "The rune remembers: %s",
    "message.arcanum.gate.busy": "The passage is already open",
    "message.arcanum.gate.busy_there": "The other gate is busy",
    "message.arcanum.gate.boss": "A mighty foe is near. The gate will not open",
    "message.arcanum.gate.poor": "Not enough ether: %s short. Touch the gate with a staff",
    "message.arcanum.gate.blocked": "Something blocks the opening",
    "message.arcanum.gate.blocked_there": "Something blocks the opening of the other gate",
    "message.arcanum.gate.link.ok": "Path laid: %s",
    "message.arcanum.gate.link.self": "This is the same gate",
    "message.arcanum.gate.link.have": "This path already exists: %s",
    "message.arcanum.gate.link.full": "All six runes of this gate are taken",
    "message.arcanum.gate.link.full_there": "All six runes of that gate are taken: %s",
    "message.arcanum.gate.link.gone": "That gate is gone",
    "gui.arcanum.gate.unnamed": "Gate %s, %s",
    "gui.arcanum.gate.name": "Gate name",
    "gui.arcanum.gate.open": "Open",
    "gui.arcanum.gate.close": "Close passage",
    "gui.arcanum.gate.ether": "Ether: %s / %s",
    "gui.arcanum.gate.cost": "Passage: %s",
    "gui.arcanum.gate.none": "No paths yet.\n\nTouch this gate with a blank path rune, then touch another gate with the same rune: a path will lie between them.",
    "gui.arcanum.gate.where": "%s · ether %s",
    "gui.arcanum.gate.blocks": "%s blocks",
    "gui.arcanum.gate.cut": "Cut the path",
    "gui.arcanum.gate.cut.sure": "Click again: the path will vanish and the rune will return to you",
    "gui.arcanum.gate.world.minecraft.overworld": "Overworld",
    "gui.arcanum.gate.world.minecraft.the_nether": "The Nether",
    "gui.arcanum.gate.world.minecraft.the_end": "The End",
    "gui.arcanum.gate.world.arcanum.underside": "The Underside",
    "hud.arcanum.gate.paths": "Paths: %s of %s",
    "research.arcanum.basics.gates": "Gates",
    "research.arcanum.basics.gates.desc": "An arch without walls. Someone used to walk through it.",
    "journal.arcanum.basics.gates.1": "Broken arches stand among the fields and forests. The stones of the vault lie around, yet they remember their place: four starsilver ingots and the arch puts itself together. You can also build your own; it needs 5 by 5 blocks of free space. Gates gather ether: slowly from the aura, faster near an awakened Tower Heart. The fastest way is to touch them with a staff. A gate holds 120 ether.",
    "journal.arcanum.basics.gates.2": "To link two gates you need a **path rune**. Touch the first gate and the rune remembers it. Touch the second and a path is laid both ways, while the rune stays in the stone of the vault. A gate has six such stones, so six paths. Cutting a path returns the rune. Name a gate in its window; any dye changes the colour of the veil.",
    "journal.arcanum.basics.gates.3": "Open the gate window and choose a path. The runes light up one by one, and the passage stays open for twelve seconds, both ways. Anyone who touches the veil goes through: a guest, a beast, a rider in the saddle. The gate pays, not the traveller: the farther, the dearer, but never more than 80 ether. A path to another world costs from 30, and that way you can return home straight from the Underside. While a living arena guardian is near, gates stay silent.",
}

GUIDE = {
    "ru_ru": {"id": "gates", "icon": "arcanum:path_gate", "title": "Врата", "content": [
        "Каменные арки, между которыми можно шагнуть за тысячи блоков и даже в другой мир.",
        {"items": ["arcanum:path_gate", "arcanum:path_rune"]},
        "**Где взять.** Разрушенные врата стоят в обычном мире на ровной земле. Поднимите камни четырьмя слитками **Звёздного серебра**, и арка снова заработает. Посмотрите на неё в Монокль, и в журнале откроется рецепт своих врат.",
        "**Поставить.** Нужно свободное место 5 на 5 блоков. Камни соберутся в арку сами.",
        {"h": "Тропы"},
        "**Связать.** Коснитесь первых врат пустой **путевой руной**, затем той же руной коснитесь вторых. У одних врат бывает до шести троп.",
        "**Открыть.** Щёлкните по вратам и выберите путь. Проход держится 12 секунд и работает в обе стороны. Проходят все: игроки, звери, всадники, брошенные вещи.",
        "**Эфир.** Платят сами врата, запас 120. В своём мире переход стоит от 6, в другой мир — от 30, но не больше 80. Заряжайте врата посохом; понемногу они заряжаются сами, а рядом с проснувшимся Сердцем башни быстрее.",
        {"tip": "Дайте вратам имя в их окне, а цвет завесы смените любым красителем. Цвет виден и на рунах тех врат, куда ведёт тропа."},
        {"tip": "Рядом с живым боссом врата не открываются."}]},
    "en_us": {"id": "gates", "icon": "arcanum:path_gate", "title": "Gates", "content": [
        "Stone arches that let you step across thousands of blocks and even into another world.",
        {"items": ["arcanum:path_gate", "arcanum:path_rune"]},
        "**Where to find one.** Broken gates stand on level ground in the Overworld. Raise the stones with four **starsilver** ingots and the arch works again. Look at it through the Monocle and the journal reveals the recipe for your own gate.",
        "**Placing.** It needs 5 by 5 blocks of free space. The stones put themselves together.",
        {"h": "Paths"},
        "**Linking.** Touch the first gate with a blank **path rune**, then touch the second with the same rune. One gate can hold up to six paths.",
        "**Opening.** Click the gate and choose a path. The passage lasts 12 seconds and works both ways. Everyone goes through: players, beasts, riders, dropped items.",
        "**Ether.** The gate itself pays and holds 120. A passage costs from 6 in the same world and from 30 to another world, but never more than 80. Charge gates with a staff; they also charge slowly on their own, and faster near an awakened Tower Heart.",
        {"tip": "Name a gate in its window and change the colour of the veil with any dye. The colour also shows on the runes of the gates a path leads to."},
        {"tip": "Gates do not open near a living boss."}]},
}


def blocks():
    st, mb, mi = G.ASSETS / "blockstates", G.ASSETS / "models" / "block", G.ASSETS / "models" / "item"
    # арку рисует GateRenderer, модель нужна только частицам
    G.write(mb / "path_gate.json", {"textures": {"particle": "minecraft:block/calcite"}})
    for n in ("path_gate", "path_gate_part"):
        G.write(st / f"{n}.json", {"variants": {"": {"model": "arcanum:block/path_gate"}}})
    G.write(mi / "path_gate.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/path_gate"}})
    G.write(mi / "path_rune.json", {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/path_rune", "layer1": "arcanum:item/path_rune_sign"}})
    G.tag("minecraft/tags/block/mineable/pickaxe", "arcanum:path_gate", "arcanum:path_gate_part")
    G.tag("c/tags/block/relocation_not_supported", "arcanum:path_gate", "arcanum:path_gate_part")

    def broken(b):
        return {"condition": "minecraft:block_state_property", "block": "arcanum:path_gate", "properties": {"broken": b}}
    G.write(G.DATA / G.NS / "loot_table" / "blocks" / "path_gate.json", {"type": "minecraft:block", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:path_gate"}], "conditions": [broken("false"), {"condition": "minecraft:survives_explosion"}]},
        {"rolls": 1, "entries": [G.entry("minecraft:calcite", 1, 4, 8)], "conditions": [broken("true")]},
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:path_rune"}], "conditions": [broken("true"), {"condition": "minecraft:random_chance", "chance": 0.5}]}]})


def recipes():
    rec = G.DATA / G.NS / "recipe" / "runic"
    G.write(rec / "path_gate.json", {
        "type": "arcanum:runic", "research": "arcanum:basics/gates", "ether": 30, "crystals": {"arcanum:iter": 1, "arcanum:ordo": 1}, "pattern": ["SES", "C C", "CEC"],
        "key": {"S": {"item": "arcanum:starsilver_ingot"}, "E": {"item": "minecraft:amethyst_block"}, "C": {"item": "minecraft:calcite"}}, "result": {"id": "arcanum:path_gate"}})
    G.write(rec / "path_rune.json", {
        "type": "arcanum:runic", "research": "arcanum:basics/gates", "ether": 8, "crystals": {"arcanum:iter": 1}, "pattern": [" C ", "CSC", " C "],
        "key": {"C": {"item": "minecraft:calcite"}, "S": {"tag": "arcanum:shardite_shards"}}, "result": {"id": "arcanum:path_rune", "count": 2}})


def ruin():
    wg, tags = G.DATA / G.NS / "worldgen", G.DATA / G.NS / "tags" / "worldgen"
    G.write(wg / "structure" / "broken_gate.json", {"type": "arcanum:place_of_power", "kind": "broken_gate", "biomes": "#arcanum:has_broken_gate", "step": "surface_structures",
                                                    "terrain_adaptation": "beard_thin", "spawn_overrides": {}})
    G.write(wg / "structure_set" / "broken_gate.json", {"structures": [{"structure": "arcanum:broken_gate", "weight": 1}],
                                                        "placement": {"type": "minecraft:random_spread", "spacing": 28, "separation": 11, "salt": 41240001,
                                                                      "exclusion_zone": {"other_set": "arcanum:mage_towers", "chunk_count": 3}}})
    G.write(tags / "biome" / "has_broken_gate.json", {"values": [
        "minecraft:plains", "minecraft:sunflower_plains", "minecraft:meadow", "minecraft:forest", "minecraft:flower_forest", "minecraft:birch_forest",
        "minecraft:old_growth_birch_forest", "minecraft:dark_forest", "minecraft:cherry_grove", "minecraft:taiga", "minecraft:old_growth_pine_taiga",
        "minecraft:old_growth_spruce_taiga", "minecraft:savanna", "minecraft:snowy_plains", "minecraft:snowy_taiga", "arcanum:honey_forest"]})
    p = tags / "structure" / "vision_map.json"
    d = json.loads(p.read_text(encoding="utf-8"))
    if "arcanum:broken_gate" not in d["values"]:
        d["values"].append("arcanum:broken_gate")
        G.write(p, d)
    G.write(G.DATA / G.NS / "loot_table" / "chests" / "broken_gate.json", {"type": "minecraft:chest", "pools": [
        G.pool(1, 1, G.entry("path_rune", 1, 2, 4)),
        G.pool(1, 1, G.entry("starsilver_ingot", 1, 1, 2)),
        G.pool(1, 2, *(G.entry(f"{s}_shard", 1, 1, 2) for s in G.SHARDS)),
        G.pool(2, 4, G.entry("minecraft:amethyst_shard", 10, 2, 5), G.entry("minecraft:calcite", 6, 3, 8), G.entry("insight_dust", 6, 1, 2), G.entry("parchment", 6, 1, 3),
               G.entry("minecraft:compass", 3), G.entry("minecraft:map", 3), G.entry("minecraft:ender_pearl", 3, 1, 2), G.entry("journal_scraps", 1))]})


def texts():
    for name, r in RESEARCH.items():
        G.write(G.DATA / G.NS / G.NS / "research" / f"{name}.json", r)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "mage_tower") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    blocks()
    recipes()
    ruin()
    texts()
    print("gates 4.124: ok")
