"""Бездонный лабиринт (п. 4.145): модели колодца, алтаря и меток, картинка воронки, измерение, добыча, рецепты, журнал, переводы,
глава гайда. Значки — GenItems, надетое Око — GenArt (abyss_eye_worn), звуки — GenSounds, достижения — GenAdvancements.
Запуск из корня мода: python tools/GenAbyss.py [art] [data] (повторный запуск ничего не дублирует)."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402

STONE, BRICK, BRASS = "arcanum:block/polished_underside_stone", "arcanum:block/underside_stone_bricks", "arcanum:block/device_brass"


# ---------- картинки и модели ----------

def whirl(n=64):
    """Воронка сверху: три рукава закручены к чёрной середине. Рисуется сложением, поэтому чёрное — прозрачное."""
    y, x = np.mgrid[0:n, 0:n]
    x, y = (x + 0.5 - n / 2) / (n / 2), (y + 0.5 - n / 2) / (n / 2)
    r, a = np.hypot(x, y), np.arctan2(y, x)
    swirl = a * 3 + 7.5 * np.log(np.maximum(r, 0.05)) + 0.5 * np.sin(a * 2 + 9 * r)
    arm = np.clip(0.5 + 0.5 * np.cos(swirl), 0, 1) ** 2.2
    fine = np.clip(0.5 + 0.5 * np.cos(swirl * 2 + 1.3 + 2 * r), 0, 1) ** 4
    k = (0.12 + 0.75 * arm + 0.3 * fine * (r > 0.3)) * np.clip((r - 0.1) / 0.28, 0, 1) * np.clip((1 - r) / 0.22, 0, 1)
    k = np.rint(np.clip(k, 0, 1) * 9) / 9                                              # ступенями, чтобы был пиксельным
    lit = np.dstack([235 * k + 20 * k ** 3, 225 * k + 30 * k ** 3, 255 * k])
    save(np.dstack([lit, np.full((n, n), 255.0)]), "fx/whirl")


def veil(n=64, frames=16):
    """Завеса в проёме 4×4 блока: тёмная лиловая дымка, медленно ползёт вверх; к краям, где она держится за камень, светлее."""
    y, x = np.mgrid[0:n, 0:n] + 0.5
    u, v = x / n * 2 * np.pi, y / n * 2 * np.pi
    rim = np.minimum(np.minimum(x, n - x), np.minimum(y, n - y))
    rng = np.random.default_rng(14505)
    waves = [(int(rng.integers(-3, 4)), int(rng.integers(1, 5)), int(rng.integers(1, 3)), rng.uniform(0, 6.28), rng.uniform(0.5, 1)) for _ in range(11)]
    ramp = np.array([[10, 6, 20], [16, 9, 32], [25, 14, 50], [38, 22, 76], [57, 34, 112], [86, 54, 160], [124, 84, 214]], float)
    out = []
    for k in range(frames):
        t = 2 * np.pi * k / frames
        warp = 0.7 * np.sin(v * 2 + t) + 0.5 * np.sin(u * 2 - v + 1.7 + t)
        f = sum(w * np.sin(a * u + b * v + c * t + p + warp) for a, b, c, p, w in waves) / 4.2
        f = 2.1 + 1.5 * f + 2.6 * np.exp(-rim / 3.2) * (0.75 + 0.25 * f)
        i = np.clip(np.rint(f), 0, 6).astype(int)
        out.append(np.dstack([ramp[i], 206 + 7.0 * i]))
    save(np.vstack(out), "block/abyss_veil")
    G.write(G.ASSETS / "textures" / "block" / "abyss_veil.png.mcmeta", {"animation": {"frametime": 4, "interpolate": True, "width": n, "height": n}})
    variants = {}
    for part in range(16):
        a, r = (part % 4) * 4, (3 - part // 4) * 4
        ahead, back = [a, r, a + 4, r + 4], [a + 4, r, a, r + 4]                          # с изнанки рисунок зеркальный, чтобы куски сошлись
        for axis, lo, hi, front, rear in (("z", [0, 0, 6], [16, 16, 10], "south", "north"), ("x", [6, 0, 0], [10, 16, 16], "west", "east")):
            G.write(G.ASSETS / "models" / "block" / "abyss_veil" / f"{axis}{part}.json", {
                "render_type": "minecraft:translucent", "textures": {"particle": "arcanum:block/abyss_deep", "veil": "arcanum:block/abyss_veil"},
                "elements": [{"from": lo, "to": hi, "shade": False, "faces": {front: {"uv": ahead, "texture": "#veil"}, rear: {"uv": back, "texture": "#veil"}}}]})
            variants[f"axis={axis},part={part}"] = {"model": f"arcanum:block/abyss_veil/{axis}{part}"}
    G.write(G.ASSETS / "blockstates" / "abyss_veil.json", {"variants": variants})


def save(a, name):
    p = G.ASSETS / "textures" / f"{name}.png"
    p.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(np.clip(np.rint(a), 0, 255).astype("uint8"), "RGBA").save(p)


TURN = {"east": "north", "north": "west", "west": "south", "south": "east", "up": "up", "down": "down"}


def upright(m):
    """Игра принимает повороты только до 45°: лишние четверти оборота уходят в сам брусок (восток → север → запад → юг)."""
    for e in m.elements:
        r = e.get("rotation")
        if not r or r["axis"] != "y":
            continue
        while r["angle"] > 45:
            r["angle"] -= 90
            ox, _, oz = r["origin"]
            (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
            xs, zs = sorted((ox + z0 - oz, ox + z1 - oz)), sorted((oz - (x0 - ox), oz - (x1 - ox)))
            e["from"], e["to"] = [round(xs[0], 4), y0, round(zs[0], 4)], [round(xs[1], 4), y1, round(zs[1], 4)]
            faces = {}
            for f, d in e["faces"].items():
                if f in ("up", "down"):
                    d = dict(d, rotation=(d.get("rotation", 0) + (270 if f == "up" else 90)) % 360)
                faces[TURN[f]] = d
            e["faces"] = faces
        assert abs(r["angle"]) in (0, 22.5, 45), r


def art():
    import GenArt as A
    A.shift_palettes()
    A.scale(1)
    whirl()
    veil()
    A.save_tile(A.gem_tile([0x1C1430, 0x2C2048, 0x403064, 0x5A4688, 0x7C64B0, 0xAE98DC], 14501), "block/abyss_seal")
    A.save_tile(A.gem_tile([0x4A1E9C, 0x6A34C8, 0x8E54EC, 0xB07EFF, 0xD6B8FF, 0xFFFFFF], 14502), "block/abyss_seal_awake")
    A.save_tile(A.gem_tile([0x26232E, 0x35313F, 0x474253, 0x5C566A, 0x777086, 0x9A93A8], 14503), "block/abyss_seal_broken")
    t = A.Tex(14504)                                                                    # дно колодца: почти чёрное, с редкими искрами
    t.noise([0x06040C, 0x090612, 0x0C0818, 0x100B20], 3, 4)
    for x, y in ((3, 4), (11, 2), (13, 11), (6, 13), (8, 7)):
        t.put(x, y, 0x3A2C66)
    t.save("block/abyss_deep")

    tex = dict(particle=STONE, stone=STONE, brick=BRICK, brass=BRASS, deep="arcanum:block/abyss_deep")
    S, K, B, D = "stone", "brick", "brass", "deep"

    def ring(m):
        """Чаша: ступень, кладка, край с латунным ободом, по углам четыре зубца загнуты внутрь."""
        A.oct_wall(m, 0, 2, 8, 2.6, 2.6, S, D)
        A.oct_wall(m, 2, 7, 7, 2.3, 2, K, D)
        A.oct_wall(m, 7, 8, 7.5, 2.4, 2.3, B, D)
        A.oct_wall(m, 8, 10, 8, 2.6, 2.5, S, D)
        A.oct_sheet(m, 0.4, 0.5, 5.4, 1.8, D)
        for dx, dz in ((1, 0), (0, -1), (-1, 0), (0, 1)):                                    # поворот в JSON — не больше 45°, поэтому сторону задаёт сам брусок
            for r0, r1, y0, y1, w in ((8.9, 10.2, 0, 5, 1.5), (9.2, 10.2, 5, 9, 1), (8.2, 9.8, 9, 11.2, 1)):
                xs = sorted((8 + dx * r0 - abs(dz) * w, 8 + dx * r1 + abs(dz) * w))
                zs = sorted((8 + dz * r0 - abs(dx) * w, 8 + dz * r1 + abs(dx) * w))
                faces = ("north", "south", "east", "west", "up") + (("down",) if y0 else ())
                m.box((round(xs[0], 3), y0, round(zs[0], 3)), (round(xs[1], 3), y1, round(zs[1], 3)), S, faces=faces, rot=("y", 45, (8, y0, 8)))

    m = A.pixeled(A.Model(tex))
    ring(m)
    upright(m)
    m.write("abyss_well")

    m = A.pixeled(A.Model({"particle": "arcanum:block/moon_marble", "stone": STONE, "brass": BRASS, "side": "arcanum:block/moon_marble_pillar",
                           "deep": "arcanum:block/abyss_deep"}))
    A.oct_solid(m, [(0, 2, 6, 2, S), (2, 3, 5, 1.6, B), (3, 9, 3, 1, "side"), (9, 10, 4, 1.2, B), (10, 12, 5, 1.6, S)])
    A.oct_wall(m, 12, 14, 6, 2, 1.5, S, D)
    A.oct_sheet(m, 12, 12.4, 4.6, 1.4, D)
    upright(m)
    m.write("abyss_altar")

    for n, p in (("abyss_rift", "arcanum:block/abyss_deep"), ("abyss_thread", BRASS), ("abyss_seal", "arcanum:block/abyss_seal")):
        G.write(G.ASSETS / "models" / "block" / f"{n}.json", {"textures": {"particle": p}})
    for n in ("abyss_well", "abyss_altar", "abyss_rift", "abyss_thread", "abyss_seal"):
        G.write(G.ASSETS / "blockstates" / f"{n}.json", {"variants": {"": {"model": f"arcanum:block/{n}"}}})
    G.write(G.ASSETS / "models" / "item" / "abyss_well.json", {"parent": "arcanum:block/abyss_well"})
    for n in ("abyss_shard",):
        G.write(G.ASSETS / "models" / "item" / f"{n}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{n}"}})
    print("abyss 4.145: модели и картинки")


# ---------- данные ----------

def item(name, w=1, lo=1, hi=None, **extra):
    e = {"type": "minecraft:item", "name": name if ":" in name else f"arcanum:{name}", "weight": w}
    if (hi or lo) > 1:
        e["functions"] = [{"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": lo, "max": hi or lo}}]
    if "levels" in extra:
        e["functions"] = [{"function": "minecraft:enchant_with_levels", "levels": {"type": "minecraft:uniform", "min": extra["levels"][0], "max": extra["levels"][1]}}]
    return e


def pool(rolls, *entries, chance=None):
    p = {"rolls": rolls if isinstance(rolls, int) else {"type": "minecraft:uniform", "min": rolls[0], "max": rolls[1]}, "entries": list(entries)}
    if chance:
        p["conditions"] = [{"condition": "minecraft:random_chance", "chance": chance}]
    return p


BOOK = "minecraft:book"
ELIXIRS = [item(f"elixir_{n}", 2) for n in ("phoenix", "stoneskin", "stormblood", "truesight", "bounce", "honeyward")]
LOOT = {
    "abyss_0": [pool(1, item("abyss_shard", 1, 1, 2)),
                pool((4, 6), item("ether_steel_ingot", 8, 1, 3), item("void_dust", 8, 1, 3), item("silent_dust", 6, 1, 2), item("luminite", 6, 2, 5), item("prismatite", 5, 2, 4),
                     item("minecraft:diamond", 4, 1, 2), item("minecraft:golden_apple", 4), item("minecraft:experience_bottle", 8, 3, 6), item("minecraft:ender_pearl", 5, 1, 3),
                     item("minecraft:golden_carrot", 8, 3, 6), *ELIXIRS, item(BOOK, 5, levels=(15, 25)))],
    "abyss_1": [pool(1, item("abyss_shard", 1, 2, 4)),
                pool((4, 6), item("ether_steel_ingot", 8, 2, 5), item("void_matter_ingot", 3), item("void_dust", 8, 2, 5), item("minecraft:diamond", 6, 2, 4), item("minecraft:golden_apple", 5, 1, 2),
                     item("minecraft:netherite_scrap", 2), item("minecraft:experience_bottle", 8, 5, 10), item("minecraft:golden_carrot", 6, 4, 8), item("brood_heart", 1), item("choir_bell", 1),
                     *ELIXIRS, item(BOOK, 7, levels=(25, 35)))],
    "abyss_2": [pool(1, item("abyss_shard", 1, 3, 6)),
                pool((5, 7), item("void_matter_ingot", 6, 1, 2), item("ether_steel_ingot", 6, 3, 6), item("minecraft:diamond", 6, 3, 6), item("minecraft:netherite_scrap", 4, 1, 2),
                     item("minecraft:golden_apple", 5, 2, 3), item("minecraft:enchanted_golden_apple", 1), item("fate_thread", 2), item("minecraft:experience_bottle", 7, 8, 14),
                     item("brood_heart", 1), item("choir_bell", 1), *ELIXIRS, item(BOOK, 8, levels=(30, 40)))],
    "abyss_master": [pool(1, item("abyss_shard", 1, 2, 4)),
                     pool((2, 3), item("void_matter_ingot", 6, 1, 2), item("minecraft:diamond", 6, 3, 6), item("minecraft:netherite_scrap", 4, 1, 2), item("minecraft:golden_apple", 5, 2, 3),
                          item("minecraft:enchanted_golden_apple", 1), item(BOOK, 6, levels=(30, 40))),
                     pool((1, 2), item("brood_heart", 3), item("choir_bell", 3), *(item(n, 4) for n in ("caustic_drop", "mire_knot", "brood_seed", "hush_echo", "whisper_echo", "hymn_echo"))),
                     pool(1, item("fate_thread"), chance=0.35)],
}

RESEARCH = {
    "underside/abyss": {
        "tab": "arcanum:underside", "position": [32, 0], "icon": {"item": "arcanum:abyss_well"}, "parents": ["arcanum:underside/fate_threads"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:fate_thread", "amount": 1}],
                    "pages": ["arcanum:underside/abyss/1", {"recipe": "arcanum:runic/abyss_well"}, "arcanum:underside/abyss/2", "arcanum:underside/abyss/3", "arcanum:underside/abyss/4",
                              "arcanum:underside/abyss/5", {"recipe": "arcanum:runic/fate_thread_from_shards"}, {"recipe": "arcanum:runic/brood_heart_from_shards"},
                              {"recipe": "arcanum:runic/choir_bell_from_shards"}]}]},
}


def runic(name, ether, crystals, pattern, key, result, count=1):
    G.write(G.DATA / G.NS / "recipe" / "runic" / f"{name}.json", {
        "type": "arcanum:runic", "research": "arcanum:underside/abyss", "ether": ether, "crystals": {f"arcanum:{k}": v for k, v in crystals.items()},
        "pattern": pattern, "key": {k: {"item": v if ":" in v else f"arcanum:{v}"} for k, v in key.items()},
        "result": {"id": f"arcanum:{result}"} | ({"count": count} if count > 1 else {})})


def data():
    D = G.DATA / G.NS
    kind = json.loads((D / "dimension_type" / "underside.json").read_text(encoding="utf-8"))
    G.write(D / "dimension_type" / "abyss.json", kind | {"ambient_light": 0.2})
    G.write(D / "dimension" / "abyss.json", {"type": "arcanum:abyss", "generator": {"type": "minecraft:flat", "settings": {
        "biome": "arcanum:abyss", "lakes": False, "features": False, "layers": [], "structure_overrides": []}}})
    G.write(D / "worldgen" / "biome" / "abyss.json", {
        "has_precipitation": False, "temperature": 0.5, "downfall": 0.0,
        "effects": {"sky_color": 0x0A0714, "fog_color": 0x140E24, "water_color": 0x3A4FA8, "water_fog_color": 0x0C1230, "grass_color": 0x5E7A4E, "foliage_color": 0x5E7A4E,
                    "ambient_sound": "arcanum:abyss.loop",
                    "mood_sound": {"sound": "minecraft:ambient.cave", "tick_delay": 6000, "block_search_extent": 8, "offset": 2.0},
                    "music": {"sound": "arcanum:music.underside_ash", "min_delay": 2400, "max_delay": 7200, "replace_current_music": False}},
        "spawners": {}, "spawn_costs": {}, "carvers": {}, "features": []})
    for name, pools in LOOT.items():
        for p in pools:
            for e in p["entries"]:
                ns, n = e["name"].split(":")
                assert ns != "arcanum" or (G.ASSETS / "models" / "item" / f"{n}.json").exists(), n
        G.write(D / "loot_table" / "chests" / f"{name}.json", {"type": "minecraft:chest", "pools": pools})
    G.write(D / "loot_table" / "blocks" / "abyss_well.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "arcanum:abyss_well"}],
                                                                                                "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    G.tag("minecraft/tags/block/mineable/pickaxe", "arcanum:abyss_well")
    G.tag("minecraft/tags/block/dragon_immune", *(f"arcanum:abyss_{n}" for n in ("rift", "thread", "seal", "altar", "veil")))
    G.tag("minecraft/tags/block/wither_immune", *(f"arcanum:abyss_{n}" for n in ("rift", "thread", "seal", "altar", "veil")))
    G.tag("arcanum/tags/item/accessories/neck", "arcanum:abyss_eye")
    S = {"S": "abyss_shard"}
    runic("abyss_well", 50, {"iter": 3, "vacuum": 3}, ["PTP", "VDV", "PPP"], {"P": "polished_underside_stone", "T": "fate_thread", "V": "void_matter_ingot", "D": "void_dust"}, "abyss_well")
    runic("fate_thread_from_shards", 20, {"tempus": 2}, ["SSS", "SDS", "SSS"], S | {"D": "void_dust"}, "fate_thread")
    runic("brood_heart_from_shards", 15, {"larva": 2}, [" S ", "SXS", " S "], S | {"X": "minecraft:slime_block"}, "brood_heart")
    runic("choir_bell_from_shards", 15, {"sensus": 2}, [" S ", "SXS", " S "], S | {"X": "minecraft:bell"}, "choir_bell")


# ---------- тексты ----------

RU = {
    "block.arcanum.abyss_well": "Колодец Бездны",
    "block.arcanum.abyss_rift": "Воронка",
    "block.arcanum.abyss_thread": "Нить домой",
    "block.arcanum.abyss_seal": "Печать Бездны",
    "block.arcanum.abyss_veil": "Завеса",
    "block.arcanum.abyss_altar": "Алтарь дара",
    "item.arcanum.abyss_shard": "Осколок Бездны",
    "item.arcanum.abyss_eye": "Око Бездны",
    "biome.arcanum.abyss": "Бездна",
    "tooltip.arcanum.abyss_eye": "На шею: видно в темноте, а крадучись — врагов сквозь стены за 24 блока",
    "abyss.arcanum.floor": "Этаж %s",
    "abyss.arcanum.theme.vault": "Хранилище",
    "abyss.arcanum.theme.sunken": "Затонувшие залы",
    "abyss.arcanum.theme.roots": "Корневища",
    "abyss.arcanum.theme.ember": "Тлеющие горнила",
    "abyss.arcanum.theme.crystal": "Хрустальные галереи",
    "abyss.arcanum.theme.hollow": "Полая твердь",
    "abyss.arcanum.curse.dark": "Тьма",
    "abyss.arcanum.curse.drought": "Засуха",
    "abyss.arcanum.curse.crowd": "Толпа",
    "abyss.arcanum.curse.fury": "Ярость",
    "abyss.arcanum.curse.fragile": "Хрупкость",
    "abyss.arcanum.curse.storm": "Гроза",
    "abyss.arcanum.boon.might": "Мощь",
    "abyss.arcanum.boon.might.info": "весь ваш урон на 12% больше",
    "abyss.arcanum.boon.skin": "Кожа",
    "abyss.arcanum.boon.skin.info": "вы получаете на 10% меньше урона",
    "abyss.arcanum.boon.vigor": "Живучесть",
    "abyss.arcanum.boon.vigor.info": "на два сердца больше здоровья",
    "abyss.arcanum.boon.spring": "Родник",
    "abyss.arcanum.boon.spring.info": "полсердца каждые пять секунд",
    "abyss.arcanum.boon.thirst": "Кровь",
    "abyss.arcanum.boon.thirst.info": "6% вашего урона возвращается здоровьем",
    "abyss.arcanum.boon.haste": "Прыть",
    "abyss.arcanum.boon.haste.info": "шаг и удары на 7% быстрее",
    "abyss.arcanum.boon.thrift": "Бережливость",
    "abyss.arcanum.boon.thrift.info": "печати на 12% дешевле",
    "abyss.arcanum.boon.greed": "Щедрость",
    "abyss.arcanum.boon.greed.info": "осколком больше за печать",
    "abyss.arcanum.bar.open": "люк открыт",
    "abyss.arcanum.bar.master": "хозяин этажа",
    "abyss.arcanum.bar.seals": "печати %s из %s",
    "message.arcanum.abyss.mastered": "Хозяин повержен. Теперь можно начинать с этажа %s",
    "message.arcanum.abyss.seal": "Печать сломана. Осталось: %s",
    "message.arcanum.abyss.last_seal": "Последняя печать сломана: дно уходит из-под ног",
    "message.arcanum.abyss.hatch": "Люк открыт. Прыгайте",
    "message.arcanum.abyss.pull": "%s уже внизу. Через десять секунд затянет и вас",
    "message.arcanum.abyss.boon": "%s: %s",
    "message.arcanum.abyss.unyielding": "Стены Бездны не поддаются",
    "message.arcanum.abyss.altar_empty": "Дар этого этажа уже взят",
    "message.arcanum.abyss.well_busy": "Внутри уже спускаются: этаж %s. Встаньте на колодец, чтобы догнать",
    "message.arcanum.abyss.well_first": "Победите хозяина пятого этажа, чтобы начинать глубже. Ваш рекорд: %s",
    "message.arcanum.abyss.well_start": "Спуск начнётся с этажа %s",
    "message.arcanum.abyss.peaceful": "В мирном режиме Бездна спит",
    "research.arcanum.underside.abyss": "Бездонный лабиринт",
    "research.arcanum.underside.abyss.desc": "Я бросил туда нить. Она всё ещё падает.",
    "journal.arcanum.underside.abyss.1": "Лабиринт под Изнанкой не кончается своим Сердцем. Под ним ещё один, а под тем — ещё. Я сложил из здешнего камня **колодец**, чтобы падать туда, куда хочу. Встаньте на него и постойте две секунды.",
    "journal.arcanum.underside.abyss.2": "На каждом этаже люк держат **печати**. Подойдите к печати, и проёмы закроются, а из пола полезет её стража. Перебейте всех, и печать лопнет, оставив **осколки**. Когда лопнет последняя, откроется люк, и под ним будет следующий этаж. Он больше, а враги на нём крепче.",
    "journal.arcanum.underside.abyss.3": "С третьего этажа Бездна **проклинает**. **Тьма** гасит лампы. **Засуха** удорожает печати посоха. **Толпа** прибавляет врагов, **Ярость** их ускоряет. **Хрупкость** усиливает ваши раны. **Гроза** бьёт в метку под ногами: сойдите с неё.",
    "journal.arcanum.underside.abyss.4": "На первом и третьем этаже каждой пятёрки стоят три **алтаря**. Дар можно взять один, и он останется со всеми до конца спуска. Каждый **пятый** этаж держит хозяин: дочь Матери или голос Хора. На каждом **десятом** ждёт великий враг, чья судьба уже перевязана. За первого такого Бездна отдаст своё **Око**.",
    "journal.arcanum.underside.abyss.5": "У входа и рядом с поверженным хозяином висит золотая **нить**. Возьмитесь за неё, и она вынесет вас к колодцу со всем, что вы нашли. Если погибнуть внутри, вещи окажутся у колодца в сундуке потерь, а спуск закончится. Победив хозяина, можно начинать сразу под ним: выберите этаж **правой кнопкой** по колодцу.",
}

EN = {
    "block.arcanum.abyss_well": "Well of the Abyss",
    "block.arcanum.abyss_rift": "Whirl",
    "block.arcanum.abyss_thread": "Thread Home",
    "block.arcanum.abyss_seal": "Seal of the Abyss",
    "block.arcanum.abyss_veil": "Veil",
    "block.arcanum.abyss_altar": "Altar of Boons",
    "item.arcanum.abyss_shard": "Abyss Shard",
    "item.arcanum.abyss_eye": "Eye of the Abyss",
    "biome.arcanum.abyss": "The Abyss",
    "tooltip.arcanum.abyss_eye": "Neck: see in the dark, and sneak to see foes through walls within 24 blocks",
    "abyss.arcanum.floor": "Floor %s",
    "abyss.arcanum.theme.vault": "The Vault",
    "abyss.arcanum.theme.sunken": "Sunken Halls",
    "abyss.arcanum.theme.roots": "Rootways",
    "abyss.arcanum.theme.ember": "Smouldering Forges",
    "abyss.arcanum.theme.crystal": "Crystal Galleries",
    "abyss.arcanum.theme.hollow": "Hollow Firmament",
    "abyss.arcanum.curse.dark": "Darkness",
    "abyss.arcanum.curse.drought": "Drought",
    "abyss.arcanum.curse.crowd": "Crowd",
    "abyss.arcanum.curse.fury": "Fury",
    "abyss.arcanum.curse.fragile": "Frailty",
    "abyss.arcanum.curse.storm": "Storm",
    "abyss.arcanum.boon.might": "Might",
    "abyss.arcanum.boon.might.info": "all your damage is 12% higher",
    "abyss.arcanum.boon.skin": "Skin",
    "abyss.arcanum.boon.skin.info": "you take 10% less damage",
    "abyss.arcanum.boon.vigor": "Vigor",
    "abyss.arcanum.boon.vigor.info": "two more hearts of health",
    "abyss.arcanum.boon.spring": "Wellspring",
    "abyss.arcanum.boon.spring.info": "half a heart every five seconds",
    "abyss.arcanum.boon.thirst": "Blood",
    "abyss.arcanum.boon.thirst.info": "6% of your damage returns as health",
    "abyss.arcanum.boon.haste": "Haste",
    "abyss.arcanum.boon.haste.info": "7% faster steps and strikes",
    "abyss.arcanum.boon.thrift": "Thrift",
    "abyss.arcanum.boon.thrift.info": "sigils cost 12% less",
    "abyss.arcanum.boon.greed": "Bounty",
    "abyss.arcanum.boon.greed.info": "one more shard per seal",
    "abyss.arcanum.bar.open": "the hatch is open",
    "abyss.arcanum.bar.master": "master of the floor",
    "abyss.arcanum.bar.seals": "seals %s of %s",
    "message.arcanum.abyss.mastered": "The master has fallen. You may now start from floor %s",
    "message.arcanum.abyss.seal": "The seal is broken. Left: %s",
    "message.arcanum.abyss.last_seal": "The last seal is broken: the bottom drops away",
    "message.arcanum.abyss.hatch": "The hatch is open. Jump",
    "message.arcanum.abyss.pull": "%s is already below. In ten seconds you will be pulled down too",
    "message.arcanum.abyss.boon": "%s: %s",
    "message.arcanum.abyss.unyielding": "The walls of the Abyss do not yield",
    "message.arcanum.abyss.altar_empty": "This floor's boon has been taken",
    "message.arcanum.abyss.well_busy": "Someone is already descending: floor %s. Stand on the well to catch up",
    "message.arcanum.abyss.well_first": "Defeat the master of the fifth floor to start deeper. Your record: %s",
    "message.arcanum.abyss.well_start": "The descent will start from floor %s",
    "message.arcanum.abyss.peaceful": "On Peaceful, the Abyss sleeps",
    "research.arcanum.underside.abyss": "The Bottomless Labyrinth",
    "research.arcanum.underside.abyss.desc": "I dropped a thread down there. It is still falling.",
    "journal.arcanum.underside.abyss.1": "The labyrinth beneath the Underside does not end with its Heart. Below it lies another, and below that, one more. From the local stone I built a **well**, so that I may fall where I choose. Step onto it and stand for two seconds.",
    "journal.arcanum.underside.abyss.2": "On every floor, **seals** hold the hatch shut. Come near a seal and the doorways close while its guards climb out of the floor. Slay them all and the seal bursts, leaving **shards**. When the last one bursts, the hatch opens, and beneath it is the next floor. It is larger, and its foes are tougher.",
    "journal.arcanum.underside.abyss.3": "From the third floor on, the Abyss **curses** you. **Darkness** puts out the lamps. **Drought** makes staff sigils cost more. **Crowd** adds foes, **Fury** quickens them. **Frailty** deepens your wounds. **Storm** strikes the mark at your feet: step off it.",
    "journal.arcanum.underside.abyss.4": "On the first and third floor of every five stand three **altars**. You may take one boon, and it stays with everyone until the descent ends. Every **fifth** floor has a master: a daughter of the Mother or a voice of the Choir. On every **tenth** waits a great foe whose fate is already tied anew. For the first of these the Abyss gives up its **Eye**.",
    "journal.arcanum.underside.abyss.5": "A golden **thread** hangs at the entrance and beside a fallen master. Take hold of it and it will carry you to the well with everything you found. If you die inside, your things will wait by the well in a loss chest, and the descent is over. Having beaten a master, you may start right below: choose the floor by **right-clicking** the well.",
}

GUIDE = {
    "ru_ru": {"id": "abyss", "icon": "arcanum:abyss_well", "title": "Бездонный лабиринт", "content": [
        "Лабиринт, у которого нет дна: каждый следующий этаж труднее. Спускаться можно одному или вместе с друзьями.",
        {"items": ["arcanum:abyss_well", "arcanum:abyss_shard", "arcanum:abyss_eye"]},
        {"h": "Спуск"},
        "Сделайте **Колодец Бездны** на Руническом верстаке, поставьте его где угодно и постойте на нём две секунды. Запись в журнале открывается за нить судьбы.",
        "Найдите комнаты с **печатями**. У печати проёмы закроются, и придётся перебить её стражу. Сломайте все печати, и в комнате с люком откроется **воронка**: прыгайте в неё. Следующий этаж уже будет готов.",
        {"h": "Дары и проклятия"},
        "На первом и третьем этаже каждой пятёрки есть три алтаря с **дарами**: урон, защита, здоровье, лечение, скорость, дешёвые печати или лишние осколки. Взять можно один, действует он на всех до конца спуска.",
        "С третьего этажа у этажей бывают **проклятия**, глубже их больше. Они написаны красным под номером этажа и на полосе вверху экрана.",
        {"h": "Хозяева"},
        "На каждом пятом этаже ждёт дочь Матери или голос Хора, на каждом десятом — Страж Порога, Королева Улья или Безумный маг с перевязанной судьбой. За первого великого хозяина вы получите **Око Бездны**: амулет, с которым видно в темноте.",
        "Победив хозяина, можно начинать следующий спуск сразу под ним. Выберите этаж правой кнопкой по колодцу. За каждую пропущенную пятёрку Бездна сразу даёт дар, но не больше четырёх.",
        {"h": "Как вернуться"},
        "Возьмитесь за золотую **нить**: она висит у входа на каждом этаже и рядом с поверженным хозяином. Если погибнуть внутри, вещи будут ждать у колодца в сундуке потерь.",
        {"tip": "Осколки Бездны превращаются в нити судьбы, Сердце Выводка и Колокольчик. С ними можно снова вызвать Матерь Слизи и Безмолвный Хор."}]},
    "en_us": {"id": "abyss", "icon": "arcanum:abyss_well", "title": "The Bottomless Labyrinth", "content": [
        "A labyrinth without a bottom: every next floor is harder. Descend alone or with friends.",
        {"items": ["arcanum:abyss_well", "arcanum:abyss_shard", "arcanum:abyss_eye"]},
        {"h": "The Descent"},
        "Craft the **Well of the Abyss** on the Runic Workbench, place it anywhere and stand on it for two seconds. The journal entry opens for a thread of fate.",
        "Find the rooms with **seals**. Near a seal the doorways close, and you must slay its guards. Break every seal and a **whirl** opens in the hatch room: jump in. The next floor will be ready.",
        {"h": "Boons and Curses"},
        "The first and third floor of every five have three altars with **boons**: damage, protection, health, healing, speed, cheaper sigils or extra shards. You may take one, and it works for everyone until the descent ends.",
        "From the third floor on, floors may carry **curses**, more of them the deeper you go. They are written in red under the floor number and on the bar at the top of the screen.",
        {"h": "Masters"},
        "Every fifth floor holds a daughter of the Mother or a voice of the Choir; every tenth, the Threshold Guardian, the Hive Queen or the Mad Mage with its fate tied anew. For the first great master you receive the **Eye of the Abyss**, an amulet that lets you see in the dark.",
        "Having beaten a master, you may start your next descent right below. Choose the floor by right-clicking the well. For every five floors skipped the Abyss grants a boon at once, up to four.",
        {"h": "Coming Back"},
        "Take hold of the golden **thread**: it hangs at the entrance of every floor and beside a fallen master. If you die inside, your things will wait by the well in a loss chest.",
        {"tip": "Abyss Shards can be turned into threads of fate, a Brood Heart or a Choir Bell. With these you can call the Mother of Slime and the Silent Choir again."}]},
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
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "fate") + 1, chapter)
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
        print("abyss 4.145: данные и тексты")
