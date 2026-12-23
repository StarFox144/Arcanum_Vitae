"""Дом алхимика для деревень пяти видов (п. 4.123): шаблоны data/arcanum/structure/village/<вид>_alchemist.nbt, добыча
сундука, подарок героя деревни и одежда жителя-алхимика. Запуск из корня мода: python tools/GenVillage.py.
Дом встаёт в пул домов деревни при запуске сервера (tower/VillageHouses). Слой 0 — пол на уровне воздуха над землёй, как у
ванильных домов: у входа ступень, сбоку клумбы. Вход смотрит на запад, там же стык с улицей."""
import gzip
import json
import math
import pathlib
import random
import struct

ROOT = pathlib.Path("src/main/resources")
OUT = ROOT / "data" / "arcanum" / "structure" / "village"


# ---------- NBT ----------

def tag_type(v):
    return {bool: 1, int: 3, float: 5, str: 8, list: 9, dict: 10}[type(v)]


def payload(v):
    t = tag_type(v)
    if t == 1:
        return struct.pack(">b", int(v))
    if t == 3:
        return struct.pack(">i", v)
    if t == 5:
        return struct.pack(">f", v)
    if t == 8:
        b = v.encode("utf-8")
        return struct.pack(">H", len(b)) + b
    if t == 9:
        e = tag_type(v[0]) if v else 0
        return struct.pack(">bi", e, len(v)) + b"".join(payload(x) for x in v)
    return b"".join(struct.pack(">b", tag_type(x)) + payload(k) + payload(x) for k, x in v.items()) + b"\0"


def save(name, size, blocks):
    """blocks: (x, y, z) → (состояние «имя[свойство=значение]», nbt или None)."""
    palette, index, rows = [], {}, []
    for (x, y, z), (state, nbt) in sorted(blocks.items(), key=lambda e: (e[0][1], e[0][2], e[0][0])):
        assert 0 <= x < size[0] and 0 <= y < size[1] and 0 <= z < size[2], (name, x, y, z, state)
        if state not in index:
            index[state] = len(palette)
            n, _, props = state.partition("[")
            d = {"Name": n if ":" in n else "minecraft:" + n}
            if props:
                d["Properties"] = dict(p.split("=") for p in props[:-1].split(","))
            palette.append(d)
        row = {"pos": [x, y, z], "state": index[state]}
        if nbt:
            row["nbt"] = nbt
        rows.append(row)
    OUT.mkdir(parents=True, exist_ok=True)
    data = b"\x0a\0\0" + payload({"DataVersion": 3955, "size": list(size), "entities": [], "palette": palette, "blocks": rows})
    with open(OUT / f"{name}.nbt", "wb") as f, gzip.GzipFile(filename="", mode="wb", fileobj=f, mtime=0) as g:
        g.write(data)


# ---------- виды деревень ----------

STYLES = {
    "plains": dict(base="cobblestone", baseStairs="cobblestone_stairs", low="cobblestone", wall="oak_planks", log="oak_log", plank="oak_planks", stairs="oak_stairs", slab="oak_slab",
                   trap="spruce_trapdoor", door="oak_door", chimney="cobblestone", chimneyWall="cobblestone_wall", soil="grass_block[snowy=false]",
                   plants=("arcanum:night_bloom", "azure_bluet", "cornflower", "allium"), bed="light_blue_bed", carpet="cyan_carpet"),
    "taiga": dict(base="mossy_cobblestone", baseStairs="cobblestone_stairs", low="cobblestone", wall="spruce_planks", log="spruce_log", plank="spruce_planks", stairs="spruce_stairs", slab="spruce_slab",
                  trap="spruce_trapdoor", door="spruce_door", chimney="cobblestone", chimneyWall="mossy_cobblestone_wall", soil="podzol[snowy=false]",
                  plants=("arcanum:night_bloom", "fern", "sweet_berry_bush[age=2]", "fern"), bed="purple_bed", carpet="blue_carpet"),
    "snowy": dict(base="stone_bricks", baseStairs="stone_brick_stairs", low="stripped_spruce_log", wall="spruce_planks", log="stripped_spruce_log", plank="spruce_planks", stairs="spruce_stairs", slab="spruce_slab",
                  trap="spruce_trapdoor", door="spruce_door", chimney="stone_bricks", chimneyWall="stone_brick_wall", soil="grass_block[snowy=false]",
                  plants=("arcanum:night_bloom", "blue_orchid", "sweet_berry_bush[age=2]", "blue_orchid"), bed="cyan_bed", carpet="light_blue_carpet"),
    "savanna": dict(base="cut_red_sandstone", baseStairs="red_sandstone_stairs", low="orange_terracotta", wall="acacia_planks", log="acacia_log", plank="acacia_planks", stairs="acacia_stairs", slab="acacia_slab",
                    trap="acacia_trapdoor", door="acacia_door", chimney="terracotta", chimneyWall="red_sandstone_wall", soil="grass_block[snowy=false]",
                    plants=("arcanum:night_bloom", "orange_tulip", "dandelion", "orange_tulip"), bed="yellow_bed", carpet="orange_carpet"),
    "desert": dict(base="smooth_sandstone", baseStairs="smooth_sandstone_stairs", low="cut_sandstone", wall="smooth_sandstone", log="cut_sandstone", plank="smooth_sandstone", stairs="smooth_sandstone_stairs",
                   slab="smooth_sandstone_slab", trap="jungle_trapdoor", door="jungle_door", chimney="cut_sandstone", chimneyWall="sandstone_wall", soil="sand",
                   plants=("cactus[age=0]", "dead_bush", "dead_bush", "cactus[age=0]"), bed="light_blue_bed", carpet="cyan_carpet"),
}
JARS = [("ignis", 110), ("aqua", 150), ("venenum", 70), ("vita", 125), ("umbra", 60), ("lux", 160), ("vitrum", 90)]


def stairs(b, facing, top=False, shape="straight"):
    return f"{b}[facing={facing},half={'top' if top else 'bottom'},shape={shape},waterlogged=false]"


def house(style, rnd):
    """10 (x: улица → задняя стена с трубой) × 11 × 9. Стены x 2..7, z 1..7; очаг с тиглем посреди задней стены."""
    s = STYLES[style]
    flat = style == "desert"
    W = {}

    def put(x, y, z, state, nbt=None):
        W[x, y, z] = (state, nbt)

    def axis(a):
        return s["log"] + f"[axis={a}]" if s["log"].endswith("_log") else s["log"]

    pane = lambda ns: f"glass_pane[north={str(ns).lower()},south={str(ns).lower()},east={str(not ns).lower()},west={str(not ns).lower()},waterlogged=false]"
    shutter = lambda f, half="bottom": f"{s['trap']}[facing={f},half={half},open=true,powered=false,waterlogged=false]"
    # воздух внутри: в доме не должно остаться склона
    for x in range(1, 8):
        for z in range(1, 8):
            for y in range(1, 8):
                put(x, y, z, "air")
    # фундамент, пол, стены
    for x in range(2, 8):
        for z in range(1, 8):
            edge = x in (2, 7) or z in (1, 7)
            corner = x in (2, 7) and z in (1, 7)
            put(x, 0, z, s["base"] if edge else s["plank"])
            if edge:
                for y in range(1, 5):
                    put(x, y, z, axis("y") if corner else s["low"] if y == 1 else s["wall"])
    # пояс и балки под кровлей
    for x in range(3, 7):
        for z in (1, 7):
            put(x, 4, z, "orange_terracotta" if flat else axis("x"))
    for z in range(2, 7):
        put(2, 4, z, "orange_terracotta" if flat else axis("z"))
        put(7, 4, z, "orange_terracotta" if flat else axis("z"))
    # дверь, ступень, стык с улицей
    for h, y in (("lower", 1), ("upper", 2)):
        put(2, y, 4, f"{s['door']}[facing=east,half={h},hinge=left,open=false,powered=false]")
    for z in (3, 4, 5):
        put(1, 0, z, stairs(s["baseStairs"], "east"))
        put(1, 3, z, stairs("arcanum:arcane_shingle_stairs", "east"))
    put(0, 0, 4, "jigsaw[orientation=west_up]", {"id": "minecraft:jigsaw", "name": "minecraft:building_entrance", "pool": "minecraft:empty",
                                                 "target": "minecraft:building_entrance", "final_state": "minecraft:structure_void", "joint": "aligned"})
    # окна со ставнями
    for z in (2, 6):
        put(2, 2, z, pane(True))
    for x in (4, 5):
        for z in (1, 7):
            put(x, 2, z, pane(False))
    for z, f in ((0, "north"), (8, "south")):
        put(3, 2, z, shutter(f))
        put(6, 2, z, shutter(f))
        for x in (4, 5):  # цветочный ящик под окном
            put(x, 1, z, f"{s['trap']}[facing={f},half=top,open=false,powered=false,waterlogged=false]")
    # лампа у входа
    put(1, 2, 5, "arcanum:mage_lamp[hanging=true,lit=true]")
    # клумбы по сторонам ступени
    beds = iter(s["plants"])
    for z in (1, 7):
        put(1, 0, z, s["soil"])
        put(1, 1, z, next(beds))
        put(0, 0, z, shutter("west"))
    for z, f in ((0, "north"), (8, "south")):
        put(1, 0, z, shutter(f))
    put(1, 0, 2, s["base"])
    put(1, 0, 6, s["base"])
    put(1, 1, 2, "arcanum:essence_jar[fill=0]")
    # очаг: костёр в полу, на нём тигель, над ним колпак и труба
    for z in (3, 4, 5):
        for y in range(0, 5):
            put(8, y, z, s["chimney"])
        for y in (1, 2, 3):
            put(7, y, z, s["chimney"])
    put(7, 0, 4, "campfire[facing=west,lit=true,signal_fire=false,waterlogged=false]", {"id": "minecraft:campfire"})
    put(7, 1, 4, "arcanum:crucible[boiling=true,level=3]", {"id": "arcanum:crucible", "water": 1000, "temperature": 100.0})
    put(7, 2, 4, "air")
    put(7, 3, 4, stairs(s["baseStairs"], "east", True))
    for z in (3, 5):
        put(8, 5, z, stairs(s["baseStairs"], "south" if z == 3 else "north"))
    top = 6 if flat else 9
    for y in range(5, top):
        put(8, y, 4, s["chimney"])
    put(8, top, 4, "campfire[facing=west,lit=true,signal_fire=false,waterlogged=false]", {"id": "minecraft:campfire"})
    for x, z, f in ((7, 4, "west"), (9, 4, "east"), (8, 3, "north"), (8, 5, "south")):
        put(x, top, z, shutter(f))
    # кровля
    if flat:
        for x in range(2, 8):
            for z in range(1, 8):
                put(x, 5, z, s["base"])
        for x in range(2, 8):
            for z in (1, 7):
                put(x, 6, z, s["slab"] + "[type=bottom,waterlogged=false]")
        for z in range(2, 7):
            put(2, 6, z, s["slab"] + "[type=bottom,waterlogged=false]")
            if z != 4 and z not in (3, 5):
                put(7, 6, z, s["slab"] + "[type=bottom,waterlogged=false]")
        for x in (2, 7):  # столбики по углам парапета
            for z in (1, 7):
                put(x, 6, z, "sandstone_wall[up=true,north=none,south=none,east=none,west=none,waterlogged=false]")
        # синий купол
        for x in range(3, 6):
            for z in range(3, 6):
                mid = x == 4 and z == 4
                if mid:
                    put(x, 6, z, "arcanum:arcane_shingles")
                elif x == 4 or z == 4:
                    put(x, 6, z, stairs("arcanum:arcane_shingle_stairs", {(3, 4): "east", (5, 4): "west", (4, 3): "south", (4, 5): "north"}[x, z]))
                else:
                    f = {(3, 3): ("east", "outer_right"), (5, 3): ("south", "outer_right"), (5, 5): ("west", "outer_right"), (3, 5): ("north", "outer_right")}[x, z]
                    put(x, 6, z, stairs("arcanum:arcane_shingle_stairs", f[0], False, f[1]))
        put(4, 7, 4, "arcanum:arcane_shingle_slab[type=bottom,waterlogged=false]")
    else:
        for i in range(4):  # скаты
            for x in range(1, 9):
                if x == 8 and i == 3:
                    continue  # труба
                y, za, zb = 4 + i, i, 8 - i
                if (x, y, za) not in W or W[x, y, za][0] == "air" or i:
                    put(x, y, za, stairs("arcanum:arcane_shingle_stairs", "south"))
                    put(x, y, zb, stairs("arcanum:arcane_shingle_stairs", "north"))
        for x in range(1, 8):
            put(x, 8, 4, "arcanum:arcane_shingle_slab[type=bottom,waterlogged=false]")
            put(x, 7, 4, axis("x"))
        # фронтоны
        for x in (2, 7):
            for i in range(1, 4):
                for z in range(i + 1, 8 - i):
                    if (x, 4 + i, z) not in W or W[x, 4 + i, z][0] == "air":
                        put(x, 4 + i, z, s["wall"])
        put(2, 5, 4, pane(True))
        put(2, 6, 4, axis("x"))
        for z in (3, 5):
            put(1, 5, z, shutter("west"))
        # изнанка скатов изнутри: перевёрнутые ступени под коньком
        for x in range(3, 7):
            put(x, 6, 3, stairs(s["stairs"], "south", True)) if (x, 6, 3) not in W or W[x, 6, 3][0] == "air" else None
            put(x, 6, 5, stairs(s["stairs"], "north", True)) if (x, 6, 5) not in W or W[x, 6, 5][0] == "air" else None
    # внутри: ковёр, лампа, кровать, стол, полки со склянками, сундук
    for x in (4, 5):
        for z in (3, 4, 5):
            if (x, z) not in ((4, 3), (4, 5)):
                put(x, 1, z, s["carpet"])
    if flat:
        put(4, 4, 4, "arcanum:mage_lamp[hanging=true,lit=true]")
    else:
        put(4, 6, 4, "chain[axis=y,waterlogged=false]")
        put(4, 5, 4, "arcanum:mage_lamp[hanging=true,lit=true]")
    put(6, 1, 6, f"{s['bed']}[facing=east,occupied=false,part=head]", {"id": "minecraft:bed"})
    put(5, 1, 6, f"{s['bed']}[facing=east,occupied=false,part=foot]", {"id": "minecraft:bed"})
    put(3, 1, 6, "chest[facing=north,type=single,waterlogged=false]", {"id": "minecraft:chest", "LootTable": "arcanum:chests/village_alchemist"})
    jars = JARS[:]
    rnd.shuffle(jars)

    def jar(x, y, z):
        e, n = jars.pop()
        put(x, y, z, f"arcanum:essence_jar[fill={-(-n * 8 // 250)}]", {"id": "arcanum:essence_jar", "essence": "arcanum:" + e, "amount": n, "label": "arcanum:" + e})

    for x in (3, 4, 5, 6):  # стол вдоль северной стены
        put(x, 1, 2, stairs(s["stairs"], "south", True) if x in (3, 6) else s["slab"] + "[type=top,waterlogged=false]")
    jar(3, 2, 2)
    put(4, 2, 2, "potted_red_mushroom")
    jar(6, 2, 2)
    for x in (3, 6):  # полки по углам
        put(x, 3, 2, s["slab"] + "[type=top,waterlogged=false]")
        jar(x, 4, 2)
    put(3, 3, 6, "bookshelf")
    put(6, 3, 6, "bookshelf")
    jar(6, 4, 6)
    # житель: из пула деревни, работу найдёт сам — тигель в трёх шагах
    put(3, 0, 4, "jigsaw[orientation=up_north]", {"id": "minecraft:jigsaw", "name": "minecraft:bottom", "pool": f"minecraft:village/{style}/villagers",
                                                 "target": "minecraft:bottom", "final_state": "minecraft:" + s["plank"], "joint": "rollable"})
    if flat:  # дворы пустынных деревень теснее (дома до 8×7): без наружных ставней и заднего щитка трубы
        W = {(x, y, z - 1): v for (x, y, z), v in W.items() if 1 <= z <= 7 and x < 9}
    return W


def houses():
    for i, style in enumerate(STYLES):
        W = house(style, random.Random(41230 + i))
        size = [max(p[k] for p in W) + 1 for k in range(3)]
        save(f"{style}_alchemist", size, W)
        print(style, size, len(W))


# ---------- добыча и подарок ----------

def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def data():
    from GenTower import DATA, entry, pool, tag
    write(DATA / "arcanum" / "loot_table" / "chests" / "village_alchemist.json", {"type": "minecraft:chest", "pools": [
        pool(3, 6, entry("minecraft:glass_bottle", 10, 1, 4), entry("salt", 8, 2, 5), entry("minecraft:amethyst_shard", 6, 1, 3), entry("quicksilver", 5, 1, 2),
             entry("minecraft:nether_wart", 3, 1, 3), entry("parchment", 6, 1, 3), entry("minecraft:emerald", 4, 1, 3), entry("purifying_salt", 4), entry("minecraft:redstone", 6, 2, 5),
             entry("minecraft:bread", 6, 1, 3)),
        pool(1, 1, entry("essence_jar", 4, 1, 2), entry("insight_dust", 3), entry("journal_scraps", 1))]})
    write(DATA / "arcanum" / "loot_table" / "gameplay" / "hero_of_the_village" / "alchemist_gift.json", {"type": "minecraft:gift", "pools": [
        pool(1, 1, entry("insight_dust", 3, 1, 2), entry("purifying_salt", 3, 1, 3), entry("clear_mind_draught", 1), entry("quicksilver", 2, 1, 2))]})
    write(DATA / "neoforge" / "data_maps" / "villager_profession" / "raid_hero_gifts.json",
          {"values": {"arcanum:alchemist": {"loot_table": "arcanum:gameplay/hero_of_the_village/alchemist_gift"}}})
    tag("minecraft/tags/point_of_interest_type/acquirable_job_site", "arcanum:alchemist")


# ---------- одежда ----------

def clothes():
    """Кожаный фартук со склянками в кармане, бирюзовая шапочка с латунным ободом и лупой."""
    from PIL import Image
    im = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    rnd = random.Random(4123)
    c = lambda h: ((h >> 16) & 255, (h >> 8) & 255, h & 255, 255)

    def px(x, y, h):
        im.putpixel((x, y), c(h))

    cloth, leather = (0x123F48, 0x195561, 0x226B78, 0x2F8492), (0x4A2D16, 0x6A4322, 0x82552C, 0x99693A)
    brass = (0x7A5220, 0xB98634, 0xE8C060, 0xFFE9A8)
    # шапочка: верх, околыш вокруг, низ спереди выше, сзади ниже
    for y in range(8):
        for x in range(40, 48):
            d = math.hypot(x - 43.5, y - 3.5)
            px(x, y, cloth[3 if d < 1.6 else 2 if d < 3.4 else 1])
    for x in range(32, 64):
        front, back = 40 <= x < 48, x >= 56
        low = 10 if front else 12 if back else 11
        for y in range(8, low + 1):
            px(x, y, cloth[max(0, min(3, 2 - (y - 8) // 2 + (rnd.random() < 0.25)))])
        px(x, low, brass[1 if x % 8 in (0, 7) else 2])
    for x, y, h in ((44, 9, brass[2]), (45, 9, brass[1]), (44, 10, 0x9CF0E0), (45, 10, 0x4AB8B0), (44, 11, brass[1]), (45, 11, brass[0]), (43, 10, brass[2]), (46, 10, brass[1])):
        px(x, y, h)
    # фартук: перед куртки (6..13, 44..63), плечи и лямки, пояс кругом
    for y in range(47, 60):
        for x in range(6, 14):
            if y >= 58 and x in (6, 13):
                continue
            edge = x in (6, 13) or y in (47, 59) or (y == 58 and x in (7, 12))
            px(x, y, leather[0 if edge else 2 if (x + y * 2) % 7 else 1])
    for y in range(38, 47):  # лямки: через плечо на спину
        for x in (7, 12):
            px(x, y, leather[1 if x == 7 else 2])
    for y in range(44, 51):  # спина
        for x in (22, 25):
            px(x, y, leather[1])
    for x in range(0, 28):  # пояс
        px(x, 51, leather[0])
        px(x, 52, leather[1])
    for x, y, h in ((9, 51, brass[2]), (10, 51, brass[2]), (9, 52, brass[1]), (10, 52, brass[1])):
        px(x, y, h)
    for x in range(7, 13):  # карман
        px(x, 56, leather[3])
        px(x, 57, leather[1])
    for x, cork, glass in ((7, 0xC89A5A, 0x8A3AD0), (9, 0xC89A5A, 0x46C878), (11, 0xC89A5A, 0xE89A30)):  # склянки торчат из кармана
        px(x, 54, cork)
        px(x, 55, glass)
    for x, y, h in ((8, 49, 0x5E7A3A), (12, 48, 0x5A3A6A)):  # пятна от зелий
        px(x, y, h)
    # рукава: бирюзовые манжеты
    for x in range(44, 60):
        for y in range(32, 34):
            px(x, y, cloth[y - 31])
    for who in ("villager", "zombie_villager"):
        p = ROOT / "assets" / "arcanum" / "textures" / "entity" / who / "profession" / "alchemist.png"
        p.parent.mkdir(parents=True, exist_ok=True)
        im.save(p)
        (p.parent / "alchemist.png.mcmeta").write_text(json.dumps({"villager": {"hat": "full"}}, indent=2) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    houses()
    data()
    clothes()
