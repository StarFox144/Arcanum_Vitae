"""Узлы судьбы (п. 4.144): модели узла и нити, гнёзда реликвий, рецепты, записи журнала, переводы, глава гайда.
Значки — GenItems, надетый вид реликвий — GenArt (relic_worn_models), картинка нити — GenSigilFx, звуки — GenSounds,
достижения — GenAdvancements. Запуск из корня мода: python tools/GenFate.py (повторный запуск ничего не дублирует)."""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402

NECK, RINGS = ("mother_tear", "weaver_spindle"), ("threshold_band", "choir_fork", "queen_signet", "madman_loop")

RESEARCH = {
    "underside/fate_knot": {
        "tab": "arcanum:underside", "position": [26, 0], "icon": {"item": "arcanum:fate_knot"}, "parents": ["arcanum:underside/world_thread"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:fate_knot", "amount": 1}],
                    "pages": ["arcanum:underside/fate_knot/1", "arcanum:underside/fate_knot/2", "arcanum:underside/fate_knot/3",
                              {"recipe": "arcanum:runic/fate_knot"}, {"recipe": "arcanum:runic/fate_knot_from_thread"}, "arcanum:underside/fate_knot/4"]}]},
    "underside/fate_threads": {
        "tab": "arcanum:underside", "position": [29, 0], "icon": {"item": "arcanum:fate_thread"}, "parents": ["arcanum:underside/fate_knot"],
        "stages": [{"requirements": [{"type": "item", "item": "arcanum:fate_thread", "amount": 1}],
                    "pages": ["arcanum:underside/fate_threads/1", "arcanum:underside/fate_threads/2", "arcanum:underside/fate_threads/3"]}]},
}

RU = {
    "item.arcanum.fate_knot": "Узел судьбы",
    "item.arcanum.fate_thread": "Нить судьбы",
    "item.arcanum.threshold_band": "Кольцо Порога",
    "item.arcanum.mother_tear": "Слеза Матери",
    "item.arcanum.choir_fork": "Камертон Хора",
    "item.arcanum.weaver_spindle": "Веретено Ткача",
    "item.arcanum.queen_signet": "Перстень Королевы",
    "item.arcanum.madman_loop": "Петля Безумца",
    "tooltip.arcanum.fate_knot": "Правая кнопка по боссу, пока он почти цел: бой станет труднее, а награда больше",
    "tooltip.arcanum.fate_knot.coil": "Каждая победа открывает следующий виток, всего их пять",
    "tooltip.arcanum.fate_knot.lower": "Крадучись — на виток ниже",
    "tooltip.arcanum.fate_thread": "Возьмите нить и щёлкните правой кнопкой по оружию, броне или посоху",
    "tooltip.arcanum.fate_thread.cost": "Первая ступень стоит одну нить, пятая — пять",
    "tooltip.arcanum.threshold_band": "Кольцо: гасит один сильный удар, раз в 20 секунд",
    "tooltip.arcanum.mother_tear": "На шею: когда здоровья меньше трети, лечит 4 сердца и отбрасывает врагов, раз в минуту",
    "tooltip.arcanum.choir_fork": "Кольцо: каждая пятая печать не тратит эфир",
    "tooltip.arcanum.weaver_spindle": "На шею: спасает от смерти, раз в 10 минут",
    "tooltip.arcanum.queen_signet": "Кольцо: две пчелы жалят того, кто вас ранил, раз в 10 секунд",
    "tooltip.arcanum.madman_loop": "Кольцо: в одном случае из шести боевая печать срабатывает дважды",
    "fate.arcanum.bar": "Виток %s · %s",
    "fate.arcanum.pattern.needles": "Иглы",
    "fate.arcanum.pattern.thorns": "Шипы",
    "fate.arcanum.pattern.leech": "Жажда",
    "fate.arcanum.pattern.echo": "Эхо",
    "fate.arcanum.pattern.tether": "Привязь",
    "fate.arcanum.pattern.ward": "Кокон",
    "fate.arcanum.sewn": "Судьба %s: %s",
    "fate.arcanum.sewn.weapon": "+%s к урону",
    "fate.arcanum.sewn.bow": "+%s к урону снарядов",
    "fate.arcanum.sewn.armor": "+%s к здоровью",
    "fate.arcanum.sewn.staff": "печати на %s%% сильнее и дешевле",
    "message.arcanum.fate.no_boss": "Посмотрите на босса: узел летит на 24 блока",
    "message.arcanum.fate.not_yet": "Сначала победите Ткача Миров",
    "message.arcanum.fate.already": "Судьба этого босса уже перевязана",
    "message.arcanum.fate.late": "Поздно: босс уже ранен. Узел вяжут в начале боя",
    "message.arcanum.fate.woven": "%s: судьба перевязана, виток %s",
    "message.arcanum.fate.tether": "Нить тянет вас к боссу. Подойдите ближе восьми шагов!",
    "message.arcanum.fate.won": "Виток %s пройден. Нитей судьбы: %s",
    "message.arcanum.fate.relic": "Реликвия: %s",
    "message.arcanum.fate.spindle": "Веретено смотало вашу смерть обратно",
    "research.arcanum.underside.fate_knot": "Узлы судьбы",
    "research.arcanum.underside.fate_knot.desc": "Побеждённый враг — это просто нить, которую можно завязать иначе.",
    "journal.arcanum.underside.fate_knot.1": "Вместе с Нитью Мироздания из рук Ткача выпал **узел**. На нём завязана чья-то судьба. Если бросить его в сильного врага, бой пойдёт по новому **витку**: враг крепче и бьёт больнее, а его тело обвивает золотая нить.",
    "journal.arcanum.underside.fate_knot.2": "Узел берёт Стража Порога, Матерь Слизи, Безмолвный Хор, Ткача Миров, Королеву Улья и Безумного мага. Бросайте его **в начале боя**, пока у врага цело девять десятых здоровья. Первая победа открывает второй виток, и так до **пятого**. Крадучись можно взять виток пониже. Если все погибли или ушли, узел останется лежать посреди арены.",
    "journal.arcanum.underside.fate_knot.3": "В каждый виток вплетены **узоры**, их названия видны под именем врага:\n**Иглы** падают на золотую метку у вас под ногами.\n**Шипы** возвращают часть урона тому, кто бьёт вблизи.\n**Жажда** лечит врага, когда он ранит вас.\n**Эхо** бьёт второй раз туда, где вас задели.\n**Привязь** дёргает к врагу того, кто дальше восьми шагов.\n**Кокон** закрывает врага трижды за бой: пробейте его.",
    "journal.arcanum.underside.fate_knot.4": "Вернуть врага можно так. Стражу положите на уснувшее Ядро **Око Края**. Королеве влейте в пустую соту **молочко**. Магу оставьте на пюпитре **книгу с пером**. Матери нужно новое **Сердце Выводка**, Хору — **Колокольчик**, Ткачу — ещё один **Великий ритуал**.",
    "research.arcanum.underside.fate_threads": "Нити судьбы",
    "research.arcanum.underside.fate_threads.desc": "Шить можно и по стали.",
    "journal.arcanum.underside.fate_threads.1": "Распустив чужую судьбу, я остался с **нитью** в руках. Её можно вшить в свою вещь. Возьмите нити в инвентаре и щёлкните **правой кнопкой** по оружию, луку, броне или посоху. Ступеней пять, на все уходит пятнадцать нитей. Чем выше виток, тем больше нитей получит каждый победитель.",
    "journal.arcanum.underside.fate_threads.2": "За ступень оружие и лук получают **единицу урона**, каждая часть брони — **полсердца здоровья**, посох колдует на **4%** сильнее и дешевле. Вещь может быть любой, не только моей работы.",
    "journal.arcanum.underside.fate_threads.3": "Первая победа над перевязанным врагом приносит его **реликвию**, следующие — если повезёт. Носят их в гнёздах аксессуаров.\n**Кольцо Порога** гасит сильный удар.\n**Слеза Матери** лечит на краю гибели.\n**Камертон Хора** дарит пятую печать.\n**Веретено Ткача** спасает от смерти.\n**Перстень Королевы** зовёт пчёл на обидчика.\n**Петля Безумца** порой повторяет печать.",
}

EN = {
    "item.arcanum.fate_knot": "Knot of Fate",
    "item.arcanum.fate_thread": "Thread of Fate",
    "item.arcanum.threshold_band": "Band of the Threshold",
    "item.arcanum.mother_tear": "Mother's Tear",
    "item.arcanum.choir_fork": "Choir's Tuning Fork",
    "item.arcanum.weaver_spindle": "Weaver's Spindle",
    "item.arcanum.queen_signet": "Queen's Signet",
    "item.arcanum.madman_loop": "Madman's Loop",
    "tooltip.arcanum.fate_knot": "Use on a boss while it is nearly unhurt: a harder fight, a richer reward",
    "tooltip.arcanum.fate_knot.coil": "Each victory opens the next coil, five in all",
    "tooltip.arcanum.fate_knot.lower": "Sneak to tie one coil lower",
    "tooltip.arcanum.fate_thread": "Pick up the thread and right-click a weapon, armor or staff",
    "tooltip.arcanum.fate_thread.cost": "The first step costs one thread, the fifth costs five",
    "tooltip.arcanum.threshold_band": "Ring: swallows one heavy blow every 20 seconds",
    "tooltip.arcanum.mother_tear": "Neck: below a third of your health it heals 4 hearts and pushes foes away, once a minute",
    "tooltip.arcanum.choir_fork": "Ring: every fifth sigil costs no ether",
    "tooltip.arcanum.weaver_spindle": "Neck: saves you from death once every 10 minutes",
    "tooltip.arcanum.queen_signet": "Ring: two bees sting whoever hurt you, every 10 seconds",
    "tooltip.arcanum.madman_loop": "Ring: one battle sigil in six is cast twice",
    "fate.arcanum.bar": "Coil %s · %s",
    "fate.arcanum.pattern.needles": "Needles",
    "fate.arcanum.pattern.thorns": "Thorns",
    "fate.arcanum.pattern.leech": "Thirst",
    "fate.arcanum.pattern.echo": "Echo",
    "fate.arcanum.pattern.tether": "Tether",
    "fate.arcanum.pattern.ward": "Cocoon",
    "fate.arcanum.sewn": "Fate %s: %s",
    "fate.arcanum.sewn.weapon": "+%s damage",
    "fate.arcanum.sewn.bow": "+%s projectile damage",
    "fate.arcanum.sewn.armor": "+%s health",
    "fate.arcanum.sewn.staff": "sigils %s%% stronger and cheaper",
    "message.arcanum.fate.no_boss": "Look at a boss: the knot flies 24 blocks",
    "message.arcanum.fate.not_yet": "Defeat the Weaver of Worlds first",
    "message.arcanum.fate.already": "This boss's fate is already tied anew",
    "message.arcanum.fate.late": "Too late: the boss is hurt. Tie the knot as the fight begins",
    "message.arcanum.fate.woven": "%s: fate tied anew, coil %s",
    "message.arcanum.fate.tether": "A thread pulls you to the boss. Get within eight steps!",
    "message.arcanum.fate.won": "Coil %s complete. Threads of fate: %s",
    "message.arcanum.fate.relic": "Relic: %s",
    "message.arcanum.fate.spindle": "The spindle wound your death back",
    "research.arcanum.underside.fate_knot": "Knots of Fate",
    "research.arcanum.underside.fate_knot.desc": "A beaten foe is only a thread that can be tied another way.",
    "journal.arcanum.underside.fate_knot.1": "Along with the World Thread, a **knot** fell from the Weaver's hands. Someone's fate is tied in it. Throw it at a mighty foe and the fight runs along a new **coil**: the foe is tougher and hits harder, and a golden thread winds around its body.",
    "journal.arcanum.underside.fate_knot.2": "The knot takes the Threshold Guardian, the Mother of Slime, the Silent Choir, the Weaver of Worlds, the Hive Queen and the Mad Mage. Throw it **as the fight begins**, while the foe has nine tenths of its health. The first victory opens the second coil, and so on up to the **fifth**. Sneak to take a lower coil. If everyone dies or leaves, the knot stays in the middle of the arena.",
    "journal.arcanum.underside.fate_knot.3": "Each coil has **patterns** woven into it; their names are shown under the foe's own:\n**Needles** fall on the golden mark beneath you.\n**Thorns** return part of the damage to those who strike up close.\n**Thirst** heals the foe when it wounds you.\n**Echo** strikes again where you were hit.\n**Tether** yanks in anyone farther than eight steps.\n**Cocoon** closes around the foe three times: break through it.",
    "journal.arcanum.underside.fate_knot.4": "This is how foes are called back. For the Guardian, set an **Eye of Ender** in the sleeping Core. For the Queen, pour **royal jelly** into the empty cell. For the Mage, leave a **book and quill** on the lectern. The Mother needs a new **Brood Heart**, the Choir a **bell**, and the Weaver one more **Great Ritual**.",
    "research.arcanum.underside.fate_threads": "Threads of Fate",
    "research.arcanum.underside.fate_threads.desc": "Steel can be sewn too.",
    "journal.arcanum.underside.fate_threads.1": "Having unravelled another's fate, I was left with a **thread** in my hands. It can be sewn into your own gear. Pick up the threads in your inventory and **right-click** a weapon, bow, armor piece or staff. There are five steps, fifteen threads for all of them. The higher the coil, the more threads each victor receives.",
    "journal.arcanum.underside.fate_threads.2": "Each step gives a weapon or bow **one point of damage**, a piece of armor **half a heart of health**, and a staff casts **4%** stronger and cheaper. Any gear will do, not only the kind I make.",
    "journal.arcanum.underside.fate_threads.3": "The first victory over a re-tied foe brings its **relic**; later ones, with luck. They are worn in the accessory slots.\n**Band of the Threshold** swallows a heavy blow.\n**Mother's Tear** heals at the brink.\n**Choir's Tuning Fork** gives every fifth sigil free.\n**Weaver's Spindle** saves from death.\n**Queen's Signet** sends bees at the offender.\n**Madman's Loop** sometimes repeats a sigil.",
}

GUIDE = {
    "ru_ru": {"id": "fate", "icon": "arcanum:fate_knot", "title": "Узлы судьбы", "content": [
        "Ткач Миров побеждён, но бои не кончились. Вместе с Нитью Мироздания он роняет **Узел судьбы**: с ним любого большого босса можно вызвать на бой труднее прежнего.",
        {"items": ["arcanum:fate_knot", "arcanum:fate_thread"]},
        {"h": "Как завязать"},
        "Посмотрите на босса и нажмите правую кнопку, пока у него цело девять десятых здоровья. Начинается первый **виток**, а победа открывает следующий, до пятого. Крадучись — на виток ниже. Погибли или ушли — узел ждёт посреди арены.",
        "С каждым витком босс крепче и бьёт больнее, а в бой вплетены **узоры**: их названия видны под именем босса.",
        {"h": "Узоры"},
        "**Иглы**: сойдите с золотой метки. **Шипы**: удары вблизи ранят и вас, помогут посох и лук. **Жажда**: босс лечится от ваших ран. **Эхо**: отойдите от места, где вас ударили. **Привязь**: подойдите к боссу ближе восьми шагов, пока нить не дёрнула. **Кокон**: трижды за бой, пробейте его.",
        {"h": "Награда"},
        {"items": ["arcanum:threshold_band", "arcanum:mother_tear", "arcanum:choir_fork", "arcanum:weaver_spindle", "arcanum:queen_signet", "arcanum:madman_loop"]},
        "Каждый победитель получает **нити судьбы**, а за первую победу над этим боссом ещё и его **реликвию**: кольцо или амулет для гнёзд аксессуаров.",
        "Нити вшивают в оружие, лук, броню или посох: возьмите их в инвентаре и щёлкните по вещи правой кнопкой. Ступеней пять, на все нужно пятнадцать нитей.",
        {"tip": "Новый узел выходит из одной нити судьбы и четырёх щепоток пустотной пыли, так что победы окупают сами себя."}]},
    "en_us": {"id": "fate", "icon": "arcanum:fate_knot", "title": "Knots of Fate", "content": [
        "The Weaver of Worlds is beaten, but the fighting is not over. Along with the World Thread it drops a **Knot of Fate**: with it any great boss can be called to a harder fight.",
        {"items": ["arcanum:fate_knot", "arcanum:fate_thread"]},
        {"h": "Tying the Knot"},
        "Look at a boss and use the knot while it still has nine tenths of its health. The first **coil** begins, and victory opens the next, up to the fifth. Sneak for one coil lower. If you die or leave, the knot waits in the middle of the arena.",
        "With each coil the boss is tougher and hits harder, and **patterns** are woven into the fight: their names are shown under the boss's own.",
        {"h": "Patterns"},
        "**Needles**: step off the golden mark. **Thorns**: close blows hurt you too, so use a staff or a bow. **Thirst**: the boss heals from your wounds. **Echo**: leave the spot where you were hit. **Tether**: get within eight steps of the boss before the thread yanks. **Cocoon**: three times a fight, break through it.",
        {"h": "Rewards"},
        {"items": ["arcanum:threshold_band", "arcanum:mother_tear", "arcanum:choir_fork", "arcanum:weaver_spindle", "arcanum:queen_signet", "arcanum:madman_loop"]},
        "Every victor receives **threads of fate**, and for the first win over that boss its **relic** as well: a ring or an amulet for the accessory slots.",
        "Threads are sewn into a weapon, bow, armor or staff: pick them up in the inventory and right-click the item. There are five steps, fifteen threads in all.",
        {"tip": "One thread of fate and four pinches of void dust make a new knot, so victories pay for themselves."}]},
}


def data():
    for n in ("fate_knot", "fate_thread"):
        G.write(G.ASSETS / "models" / "item" / f"{n}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{n}"}})
    G.tag("arcanum/tags/item/accessories/neck", *(f"arcanum:{n}" for n in NECK))
    G.tag("arcanum/tags/item/accessories/ring", *(f"arcanum:{n}" for n in RINGS))
    R = G.DATA / G.NS / "recipe" / "runic"
    G.write(R / "fate_knot.json", {"type": "arcanum:runic", "research": "arcanum:underside/fate_knot", "ether": 40, "crystals": {"arcanum:tempus": 2, "arcanum:ordo": 2},
                                   "pattern": [" V ", "ETE", " V "], "key": {"V": {"item": "arcanum:void_matter_ingot"}, "E": {"item": "arcanum:ether_steel_ingot"}, "T": {"item": "arcanum:world_thread"}},
                                   "result": {"id": "arcanum:fate_knot", "count": 3}})
    G.write(R / "fate_knot_from_thread.json", {"type": "arcanum:runic", "research": "arcanum:underside/fate_knot", "ether": 15, "crystals": {"arcanum:tempus": 1},
                                               "pattern": [" D ", "DTD", " D "], "key": {"D": {"item": "arcanum:void_dust"}, "T": {"item": "arcanum:fate_thread"}},
                                               "result": {"id": "arcanum:fate_knot"}})


def texts():
    for name, r in RESEARCH.items():
        G.write(G.DATA / G.NS / G.NS / "research" / f"{name}.json", r)
    G.T.RU, G.T.EN = RU, EN
    G.lang()
    for code, chapter in GUIDE.items():
        path = G.ASSETS / "guide" / f"{code}.json"
        d = json.loads(path.read_text(encoding="utf-8"))
        ch = [c for c in d["chapters"] if c["id"] != chapter["id"]]
        ch.insert(next(i for i, c in enumerate(ch) if c["id"] == "bosses") + 1, chapter)
        d["chapters"] = ch
        path.write_text(json.dumps(d, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    assert RU.keys() == EN.keys(), RU.keys() ^ EN.keys()
    data()
    texts()
    print("fate 4.144: данные и тексты")
