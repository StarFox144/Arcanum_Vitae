"""Фамильяры (п. 4.121): лакомства, рецепты кулона уз и упряжи, записи журнала, модели предметов, переводы, глава гайда.
Модели и текстуры зверей — GenArt и GenGeo, значки — GenItems, портреты — python tools/GenUi.py familiars, звуки — GenSounds.
Запуск из корня мода: python tools/GenFamiliars.py (повторный запуск ничего не дублирует)."""
import json
import pathlib

ROOT = pathlib.Path("src/main/resources")
DATA, ASSETS = ROOT / "data", ROOT / "assets" / "arcanum"

TREATS = {
    "moon_lynx": ["minecraft:rabbit", "minecraft:cooked_rabbit"],
    "ether_moth": ["minecraft:glow_berries", "arcanum:honey_bell"],
    "mist_heron": ["minecraft:cod", "minecraft:cooked_cod", "minecraft:salmon", "minecraft:cooked_salmon", "minecraft:tropical_fish"],
    "frost_stag": ["minecraft:sweet_berries"],
    "void_ray": ["arcanum:jelly_bulb", "minecraft:chorus_fruit"],
}


def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def data():
    for kind, items in TREATS.items():
        write(DATA / "arcanum" / "tags" / "item" / "familiar_treats" / f"{kind}.json", {"values": items})

    def runic(name, research, ether, crystals, pattern, key):
        write(DATA / "arcanum" / "recipe" / "runic" / f"{name}.json", {
            "type": "arcanum:runic", "research": f"arcanum:{research}", "ether": ether, "crystals": {f"arcanum:{k}": v for k, v in crystals.items()},
            "pattern": pattern, "key": key, "result": {"id": f"arcanum:{name}"}})
    runic("bond_charm", "basics/familiars", 20, {"anima": 1, "bestia": 1}, [" S ", "GTG", " G "],
          {"S": {"item": "minecraft:string"}, "G": {"item": "minecraft:gold_ingot"}, "T": {"tag": "arcanum:shardite_shards"}})
    runic("ray_harness", "underside/ray_flight", 45, {"iter": 2, "ventus": 1}, ["LSL", "VDV", "G G"],
          {"L": {"item": "minecraft:leather"}, "S": {"item": "minecraft:saddle"}, "V": {"item": "arcanum:veil_silk"}, "D": {"item": "arcanum:void_dust"},
           "G": {"item": "minecraft:gold_ingot"}})

    def research(name, tab, pos, icon, parent, amount, pages):
        write(DATA / "arcanum" / "arcanum" / "research" / f"{name}.json", {
            "tab": f"arcanum:{tab}", "position": pos, "icon": {"item": icon}, "parents": [f"arcanum:{parent}"],
            "stages": [{"requirements": [{"type": "points", "category": f"arcanum:{tab}", "kind": "observation", "amount": amount}], "pages": pages}]})
    research("basics/familiars", "basics", [-2, 6], "arcanum:bond_charm", "basics/far_beasts", 3,
             ["arcanum:basics/familiars/1", "arcanum:basics/familiars/2", {"recipe": "arcanum:runic/bond_charm"}, "arcanum:basics/familiars/3"])
    research("underside/ray_flight", "underside", [5, 7], "arcanum:ray_harness", "underside/void_ray", 3,
             ["arcanum:underside/ray_flight/1", {"recipe": "arcanum:runic/ray_harness"}])


def models():
    flat = {"parent": "minecraft:item/generated"}
    m = ASSETS / "models" / "item"
    write(m / "bond_charm.json", {**flat, "textures": {"layer0": "arcanum:item/bond_charm"}, "overrides": [
        {"predicate": {"arcanum:charm": 0.5}, "model": "arcanum:item/bond_charm_faded"},
        {"predicate": {"arcanum:charm": 1.0}, "model": "arcanum:item/bond_charm_filled"}]})
    write(m / "bond_charm_faded.json", {**flat, "textures": {"layer0": "arcanum:item/bond_charm_faded"}})
    write(m / "bond_charm_filled.json", {**flat, "textures": {"layer0": "arcanum:item/bond_charm", "layer1": "arcanum:item/bond_charm_gem"}})
    write(m / "ray_harness.json", {**flat, "textures": {"layer0": "arcanum:item/ray_harness"}})
    write(ASSETS / "blockstates" / "moth_light.json", {"variants": {"": {"model": "arcanum:block/moth_light"}}})
    write(ASSETS / "models" / "block" / "moth_light.json", {"textures": {"particle": "minecraft:item/glowstone_dust"}})


RU = {
    "item.arcanum.bond_charm": "Кулон уз",
    "item.arcanum.bond_charm.filled": "Кулон уз: %s",
    "item.arcanum.bond_charm.faded": "Потускневший кулон: %s",
    "item.arcanum.bond_charm.tip": "Щёлкните по своему фамильяру — он уйдёт в кулон",
    "item.arcanum.bond_charm.level": "Уровень уз: %s из %s",
    "item.arcanum.bond_charm.tip_filled": "Щёлкните по земле или в воздух — фамильяр выйдет",
    "item.arcanum.bond_charm.tip_faded": "Фамильяр угас. Щёлкните, где много эфира: на возвращение нужно %s",
    "item.arcanum.ray_harness": "Упряжь ската",
    "tooltip.arcanum.ray_harness": "Наденьте на приручённого Ската Изнанки — и садитесь верхом",
    "block.arcanum.moth_light": "Свет мотылька",
    "key.arcanum.familiar_ability": "Приём фамильяра",
    "message.arcanum.familiar.tamed": "%s теперь ваш фамильяр",
    "message.arcanum.familiar.level": "%s: узы крепнут, уровень %s",
    "message.arcanum.familiar.order.follow": "%s следует за вами",
    "message.arcanum.familiar.order.stay": "%s ждёт здесь",
    "message.arcanum.familiar.order.roam": "%s обживает это место",
    "message.arcanum.familiar.released": "%s снова на воле",
    "message.arcanum.familiar.arena": "%s боится арены: рядом владыка — придётся идти пешком",
    "message.arcanum.familiar.none": "Рядом нет фамильяра, который следует за вами",
    "message.arcanum.familiar.waiting": "Фамильяр ещё не отдохнул",
    "message.arcanum.familiar.faded": "%s угасает и возвращается в кулон. Эфир земли вернёт его к жизни",
    "message.arcanum.familiar.not_yours": "Этот зверь не связан с вами узами",
    "message.arcanum.familiar.no_room": "Здесь фамильяру не выйти: мало места",
    "message.arcanum.familiar.need_ether": "Мало эфира в этом месте: нужно %s",
    "message.arcanum.familiar.no_nodes": "Мотылёк не чует узлов силы поблизости",
    "message.arcanum.familiar.guiding": "%s чует узел силы — до него %s блоков",
    "gui.arcanum.familiar.health": "%s из %s",
    "gui.arcanum.familiar.level": "Узы: уровень %s",
    "gui.arcanum.familiar.max": "Узы нерушимы",
    "gui.arcanum.familiar.xp": "%s из %s",
    "gui.arcanum.familiar.order": "Приказ",
    "gui.arcanum.familiar.order.follow": "За мной",
    "gui.arcanum.familiar.order.stay": "Жди",
    "gui.arcanum.familiar.order.roam.moon_lynx": "Стереги",
    "gui.arcanum.familiar.order.roam.ether_moth": "Свети тут",
    "gui.arcanum.familiar.order.roam.mist_heron": "Рыбачь",
    "gui.arcanum.familiar.order.roam.frost_stag": "Пасись",
    "gui.arcanum.familiar.order.roam.void_ray": "Кружи",
    "gui.arcanum.familiar.unsaddle": "Снять седло",
    "gui.arcanum.familiar.release": "Отпустить",
    "gui.arcanum.familiar.release_sure": "Точно?",
    "gui.arcanum.familiar.moon_lynx.1": "%s: прыжок на цель под прицелом. Первый удар из тени бьёт вдвое.",
    "gui.arcanum.familiar.moon_lynx.2": "Крадитесь рядом с рысью в темноте — и вас не видно.",
    "gui.arcanum.familiar.moon_lynx.3": "Цель прыжка светится сквозь стены 6 секунд.",
    "gui.arcanum.familiar.ether_moth.1": "%s: ведёт к узлу силы. Ночью и под землёй светит рядом с вами.",
    "gui.arcanum.familiar.ether_moth.2": "Понемногу собирает эфир земли в ваш посох.",
    "gui.arcanum.familiar.ether_moth.3": "Пыльца счищает Скверну вокруг вас.",
    "gui.arcanum.familiar.mist_heron.1": "%s: благословение воды. По приказу «Рыбачь» приносит рыбу.",
    "gui.arcanum.familiar.mist_heron.2": "Иногда вылавливает сокровище.",
    "gui.arcanum.familiar.mist_heron.3": "Раненого хозяина укрывает туманом: враги теряют его.",
    "gui.arcanum.familiar.frost_stag.1": "%s: рывок рогами. Под копытами мёрзнет вода, по снегу бежит быстрее.",
    "gui.arcanum.familiar.frost_stag.2": "Рывок кончается ледяным дыханием.",
    "gui.arcanum.familiar.frost_stag.3": "Берёт уступы в полтора блока и не боится падений.",
    "gui.arcanum.familiar.void_ray.1": "%s: рывок в полёте. В Изнанке летит в полтора раза быстрее, чем в других мирах.",
    "gui.arcanum.familiar.void_ray.2": "Подхватит вас, если сорвётесь в пропасть.",
    "gui.arcanum.familiar.void_ray.3": "За рывком идёт волна Пустоты: бьёт и отбрасывает врагов.",
    "research.arcanum.basics.familiars": "Фамильяры",
    "research.arcanum.basics.familiars.desc": "Зверь, который остаётся по своей воле.",
    "journal.arcanum.basics.familiars.1": "Пятеро зверей принимают дружбу человека: Лунная рысь, Эфирный мотылёк, Туманная цапля, Инеевый олень и Скат Изнанки. Крадитесь к зверю с его лакомством в руке — он сам подойдёт и не тронет. Угощайте, пока не признает вас. Рысь любит крольчатину, мотылёк — светящиеся ягоды и медовые колокольчики, цапля — рыбу, олень — сладкие ягоды, скат — студенистые луковицы и плоды хоруса.",
    "journal.arcanum.basics.familiars.2": "Фамильяр ходит следом, ждёт или обживает место — щёлкните по нему пустой рукой, а крадучись откроете карточку с приказами. Каждый помогает по-своему: рысь дерётся, мотылёк светит и ведёт к узлам силы, цапля ловит рыбу, олень и скат возят на себе. Особый приём зовёт отдельная клавиша. Узы крепнут от дел и угощений: на третьем и пятом уровне зверь учится новому.",
    "journal.arcanum.basics.familiars.3": "Кулон уз хранит зверя внутри камня: с ним фамильяра легко взять в дальний путь. Если фамильяр падёт в бою, он не исчезнет, а вернётся к вам в потускневшем кулоне. Щёлкните им там, где земля полна эфира, — и зверь оживёт. На оленя годится обычное седло.",
    "research.arcanum.underside.ray_flight": "Полёт на скате",
    "research.arcanum.underside.ray_flight.desc": "Между островами есть дорога — по воздуху.",
    "journal.arcanum.underside.ray_flight.1": "Приручите Ската Изнанки — студенистой луковицей или плодом хоруса — и наденьте на него упряжь. Скат летит туда, куда вы смотрите: пробел — выше, а клавиша приёма бросает его в рывок. В Изнанке он быстр, как стрела, в тяжёлом воздухе других миров — заметно медленнее. Рядом с владыками Изнанки скат отказывается нести седока.",
}
EN = {
    "item.arcanum.bond_charm": "Bond Charm",
    "item.arcanum.bond_charm.filled": "Bond Charm: %s",
    "item.arcanum.bond_charm.faded": "Faded Charm: %s",
    "item.arcanum.bond_charm.tip": "Use on your familiar to take it into the charm",
    "item.arcanum.bond_charm.level": "Bond level: %s of %s",
    "item.arcanum.bond_charm.tip_filled": "Use on the ground or in the air to let the familiar out",
    "item.arcanum.bond_charm.tip_faded": "The familiar has faded. Use where ether runs deep: its return takes %s",
    "item.arcanum.ray_harness": "Ray Harness",
    "tooltip.arcanum.ray_harness": "Put it on a tamed Void Ray and climb on",
    "block.arcanum.moth_light": "Moth's Light",
    "key.arcanum.familiar_ability": "Familiar Ability",
    "message.arcanum.familiar.tamed": "%s is now your familiar",
    "message.arcanum.familiar.level": "%s: the bond grows, level %s",
    "message.arcanum.familiar.order.follow": "%s follows you",
    "message.arcanum.familiar.order.stay": "%s waits here",
    "message.arcanum.familiar.order.roam": "%s settles in this place",
    "message.arcanum.familiar.released": "%s is free again",
    "message.arcanum.familiar.arena": "%s fears the arena: a lord is near — you must walk",
    "message.arcanum.familiar.none": "No familiar is following you nearby",
    "message.arcanum.familiar.waiting": "Your familiar has not rested yet",
    "message.arcanum.familiar.faded": "%s fades back into its charm. The land's ether will bring it to life again",
    "message.arcanum.familiar.not_yours": "This beast is not bonded to you",
    "message.arcanum.familiar.no_room": "There is no room for the familiar here",
    "message.arcanum.familiar.need_ether": "Too little ether in this place: %s needed",
    "message.arcanum.familiar.no_nodes": "The moth senses no aura nodes nearby",
    "message.arcanum.familiar.guiding": "%s senses an aura node %s blocks away",
    "gui.arcanum.familiar.health": "%s of %s",
    "gui.arcanum.familiar.level": "Bond: level %s",
    "gui.arcanum.familiar.max": "The bond is unbreakable",
    "gui.arcanum.familiar.xp": "%s of %s",
    "gui.arcanum.familiar.order": "Order",
    "gui.arcanum.familiar.order.follow": "Follow",
    "gui.arcanum.familiar.order.stay": "Wait",
    "gui.arcanum.familiar.order.roam.moon_lynx": "Guard",
    "gui.arcanum.familiar.order.roam.ether_moth": "Glow here",
    "gui.arcanum.familiar.order.roam.mist_heron": "Fish",
    "gui.arcanum.familiar.order.roam.frost_stag": "Graze",
    "gui.arcanum.familiar.order.roam.void_ray": "Circle",
    "gui.arcanum.familiar.unsaddle": "Unsaddle",
    "gui.arcanum.familiar.release": "Release",
    "gui.arcanum.familiar.release_sure": "Sure?",
    "gui.arcanum.familiar.moon_lynx.1": "%s: pounce on the target you look at. The first strike from the shadows hits twice as hard.",
    "gui.arcanum.familiar.moon_lynx.2": "Sneak beside the lynx in the dark and you are unseen.",
    "gui.arcanum.familiar.moon_lynx.3": "The pounce target glows through walls for 6 seconds.",
    "gui.arcanum.familiar.ether_moth.1": "%s: leads to an aura node. Glows beside you at night and underground.",
    "gui.arcanum.familiar.ether_moth.2": "Slowly gathers the land's ether into your staff.",
    "gui.arcanum.familiar.ether_moth.3": "Its pollen cleans the Corruption around you.",
    "gui.arcanum.familiar.mist_heron.1": "%s: blessing of water. Told to fish, it brings you the catch.",
    "gui.arcanum.familiar.mist_heron.2": "Sometimes it catches a treasure.",
    "gui.arcanum.familiar.mist_heron.3": "Hides a wounded owner in mist: enemies lose track.",
    "gui.arcanum.familiar.frost_stag.1": "%s: antler dash. Water freezes under its hooves, and snow makes it faster.",
    "gui.arcanum.familiar.frost_stag.2": "The dash ends in a frozen breath.",
    "gui.arcanum.familiar.frost_stag.3": "Climbs ledges a block and a half high and fears no fall.",
    "gui.arcanum.familiar.void_ray.1": "%s: dash in flight. In the Underside it flies far faster than in other worlds.",
    "gui.arcanum.familiar.void_ray.2": "Catches you if you fall into the abyss.",
    "gui.arcanum.familiar.void_ray.3": "A Void wave follows the dash: it strikes and throws enemies back.",
    "research.arcanum.basics.familiars": "Familiars",
    "research.arcanum.basics.familiars.desc": "A beast that stays of its own will.",
    "journal.arcanum.basics.familiars.1": "Five beasts accept a human's friendship: the Moon Lynx, the Ether Moth, the Mist Heron, the Frost Stag and the Void Ray. Sneak towards a beast with its treat in hand — it will come to you and do no harm. Keep feeding it until it accepts you. The lynx likes rabbit, the moth glow berries and honey bells, the heron fish, the stag sweet berries, the ray jelly bulbs and chorus fruit.",
    "journal.arcanum.basics.familiars.2": "A familiar follows, waits or settles in a place — use an empty hand on it, or sneak to open its card with orders. Each helps in its own way: the lynx fights, the moth glows and leads to aura nodes, the heron fishes, the stag and the ray carry you. A separate key calls for a special ability. Deeds and treats strengthen the bond: at levels three and five the beast learns something new.",
    "journal.arcanum.basics.familiars.3": "A Bond Charm keeps the beast within its stone: with it, a familiar is easy to take on a long road. A familiar that falls in battle does not vanish — it returns to you in a faded charm. Use it where the land is full of ether, and the beast will live again. A common saddle fits the stag.",
    "research.arcanum.underside.ray_flight": "Flight of the Ray",
    "research.arcanum.underside.ray_flight.desc": "There is a road between the islands — through the air.",
    "journal.arcanum.underside.ray_flight.1": "Tame a Void Ray with a jelly bulb or chorus fruit and put a harness on it. The ray flies where you look: jump to climb, and the ability key throws it into a dash. In the Underside it is swift as an arrow; in the heavy air of other worlds it is much slower. Near the lords of the Underside the ray refuses to carry a rider.",
}


def lang():
    for code, names in (("ru_ru", RU), ("en_us", EN)):
        path = ASSETS / "lang" / f"{code}.json"
        lines = path.read_text(encoding="utf-8").split("\n")
        pos = next(i for i, l in enumerate(lines) if l.startswith('  "journal.arcanum.basics.beast_trophies.3":'))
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


EGGS = {"items": [f"arcanum:{k}_spawn_egg" for k in TREATS]}
GUIDE = {
    "ru_ru": {"id": "familiars", "icon": "arcanum:bond_charm", "title": "Фамильяры", "content": [
        "Пятерых зверей можно приручить. Каждый помогает по-своему и растёт вместе с узами.",
        EGGS,
        "**Как приручить.** Крадитесь к зверю с его лакомством в руке: он подойдёт сам и не нападёт. Щёлкайте лакомством, пока не появятся сердечки. **Рысь** — крольчатина, **мотылёк** — светящиеся ягоды или медовый колокольчик, **цапля** — рыба, **олень** — сладкие ягоды, **скат** — студенистая луковица или плод хоруса.",
        "**Приказы.** Щелчок пустой рукой — ждать или идти следом. Крадучись — карточка зверя: здоровье, узы, умения, три приказа, кнопки «Снять седло» и «Отпустить». Третий приказ у каждого свой: рысь стережёт место, мотылёк светит на месте, цапля рыбачит у воды, олень пасётся, скат кружит.",
        {"tip": "Приём фамильяра — клавиша **V**. Работает тот, кто следует за вами и уже отдохнул; медальоны внизу слева показывают здоровье и отдых."},
        {"h": "Кто что умеет"},
        "**Лунная рысь** сражается рядом. Приём — прыжок на цель, на которую вы смотрите. С 3 уровня делит с вами пелену: крадитесь рядом в темноте — и вас не видно. На 5 уровне цель прыжка светится сквозь стены.",
        "**Эфирный мотылёк** светит ночью и под землёй. Приём — ведёт к ближайшему узлу силы, до 96 блоков. С 3 уровня собирает эфир в ваш посох, на 5 уровне пыльца счищает Скверну.",
        "**Туманная цапля** по приказу «Рыбачь» ловит рыбу и бросает её вам. Приём — благословение воды. С 3 уровня попадаются сокровища, на 5 уровне она укрывает раненого хозяина туманом.",
        "**Инеевый олень** носит обычное седло. По снегу бежит быстрее, под копытами замерзает вода, прыгает высоко. Приём — рывок рогами. С 3 уровня рывок кончается ледяным дыханием, на 5 уровне олень берёт уступы в полтора блока и не боится падений.",
        "**Скат Изнанки** носит упряжь с рунного верстака и летает туда, куда вы смотрите; пробел — выше. Приём — рывок. С 3 уровня подхватывает сорвавшегося хозяина, на 5 уровне за рывком идёт волна Пустоты.",
        {"h": "Узы и кулон"},
        "Узы крепнут от побед, улова, дороги под седлом и угощений (раз в минуту). Уровней пять: растут здоровье, скорость и сила, приём отдыхает быстрее.",
        {"items": ["arcanum:bond_charm", "arcanum:ray_harness"]},
        "**Кулон уз** (рунный верстак: нить, золото, осколок Шардита) забирает фамильяра внутрь и выпускает обратно. Павший фамильяр сам возвращается к вам в **потускневшем кулоне**: щёлкните им там, где в земле есть 40 эфира, — и зверь оживёт.",
        {"tip": "Рядом с боссом арены верхом нельзя: зверь ссадит вас. Следующие за вами фамильяры проходят с вами в Изнанку и обратно."}]},
    "en_us": {"id": "familiars", "icon": "arcanum:bond_charm", "title": "Familiars", "content": [
        "Five beasts can be tamed. Each helps in its own way and grows along with the bond.",
        EGGS,
        "**Taming.** Sneak towards the beast with its treat in hand: it will come to you and will not attack. Keep using the treat until hearts appear. **Lynx** — rabbit, **moth** — glow berries or a honey bell, **heron** — fish, **stag** — sweet berries, **ray** — a jelly bulb or chorus fruit.",
        "**Orders.** Use an empty hand to make it wait or follow. Sneak to open its card: health, bond, skills, three orders, and the Unsaddle and Release buttons. The third order differs: the lynx guards the place, the moth glows on the spot, the heron fishes by the water, the stag grazes, the ray circles.",
        {"tip": "Familiar ability — the **V** key. It calls the one that follows you and has rested; the medallions at the bottom left show health and rest."},
        {"h": "Who can do what"},
        "**Moon Lynx** fights beside you. Ability — a pounce on the target you look at. From level 3 it shares its veil: sneak beside it in the dark and you are unseen. At level 5 the pounce target glows through walls.",
        "**Ether Moth** glows at night and underground. Ability — leads to the nearest aura node, up to 96 blocks away. From level 3 it gathers ether into your staff, at level 5 its pollen cleans the Corruption.",
        "**Mist Heron**, told to fish, catches fish and tosses it to you. Ability — a blessing of water. From level 3 it may catch treasure, at level 5 it hides a wounded owner in mist.",
        "**Frost Stag** wears a common saddle. It runs faster on snow, freezes water under its hooves and jumps high. Ability — an antler dash. From level 3 the dash ends in a frozen breath, at level 5 the stag climbs ledges a block and a half high and fears no fall.",
        "**Void Ray** wears a harness from the runic workbench and flies where you look; jump to climb. Ability — a dash. From level 3 it catches a falling owner, at level 5 a Void wave follows the dash.",
        {"h": "The bond and the charm"},
        "The bond grows with victories, catches, miles under the saddle and treats (once a minute). There are five levels: health, speed and strength grow, and the ability rests faster.",
        {"items": ["arcanum:bond_charm", "arcanum:ray_harness"]},
        "**Bond Charm** (runic workbench: string, gold, a Shardite shard) takes a familiar in and lets it out again. A fallen familiar returns to you on its own in a **faded charm**: use it where the land holds 40 ether, and the beast will live again.",
        {"tip": "You cannot ride near an arena boss: the beast will throw you off. Familiars that follow you travel with you to the Underside and back."}]},
}


KEYS = {"ru_ru": " · **V** — приём фамильяра · **Shift + ПКМ** по своему фамильяру — его карточка.",
        "en_us": " · **V** — familiar ability · **Shift + RMB** on your familiar — its card."}


def guide():
    for code, chapter in GUIDE.items():
        path = ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != "familiars"]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "creatures") + 1, chapter)
        d["chapters"] = ch
        keys, add = next(c for c in ch if c["id"] == "controls")["content"], KEYS[code]
        if not any(add in s for s in keys if isinstance(s, str)): keys[1] += add
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    data()
    models()
    lang()
    guide()
    print("familiars 4.121: ok")
