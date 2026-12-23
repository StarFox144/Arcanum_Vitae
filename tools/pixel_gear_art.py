"""Спрайты инструментов (п. 4.122): кирки, топоры, лопаты 16×16, как у ванильных, — рукоять внизу слева, рабочая часть вверху справа.
Боевое оружие — 32×32, в blade_art.py.

Каждый инструмент — словарь:
  rows   16 строк; буква — цвет палитры. sym=True — нарисована только половина над клинком (столбец + строка ≤ 15),
         вторая половина — её отражение, на тон темнее (таблица dk);
  pal    буква → цвет;  glow — светящиеся буквы (по ним бежит волна света);
  deep   буква → толщина в пикселях (по умолчанию 1);
Парящие части, осколки и искры — в таблице MAGIC (GenPixelGear.py).
"""

GOLD = {"g": 0xFFE27A, "h": 0xDDA02C, "i": 0xA8701A, "k": 0x5E360C}
WOOD = {"r": 0x6A4424, "j": 0x8C5E32, "s": 0x3E2412}

ART = {}

ART["ether_steel_pickaxe"] = dict(kind="pickaxe", sym=True, dk={"A": "B", "B": "C", "r": "s", "h": "i", "g": "h"}, glow="Gc", deep={"c": 2.4, "h": 2, "g": 2, "i": 2, "k": 2},
    pal={"O": 0x2A4668, "A": 0xF4FCFF, "B": 0xC0DCF0, "C": 0x86A8C8, "G": 0x7FE6FF, "c": 0xB4FBFF, **GOLD, **WOOD}, rows="""

....OOOOO
...OAAAABOO
...OGGGAABkk.
....OOOGAkgc
........kgg
........rj
.......rj
......rj
.....rj
....rj
...rj
..rj
.kh
.k
""")

ART["void_matter_pickaxe"] = dict(kind="pickaxe", sym=True, dk={"L": "M", "M": "D", "P": "p"}, glow="EW", deep={"E": 2, "W": 2.4, "S": 2},
    pal={"K": 0x1C0E30, "D": 0x36205E, "M": 0x583890, "L": 0x9068D0, "E": 0xD070FF, "W": 0xF8D8FF, "S": 0xB4A8C8, "P": 0x3A2458, "Q": 0x5C4288, "p": 0x1E1230}, rows="""
....KKK
...KLLLKK
..KLMMMLLK.
..KMKKMMDE.
...K..KEE.SW
.........SSS
........PQ
.......PQ
......PQ
.....PQ
....PQ
...PQ
..PQ
.SQ
.S
""")

ART["starsilver_pickaxe"] = dict(kind="pickaxe", sym=True, dk={"A": "B", "B": "C", "r": "s"}, glow="G", deep={"G": 2.4},
    pal={"O": 0x3A4668, "A": 0xFFFFFF, "B": 0xD2DEF2, "C": 0x9AACCC, "G": 0x9CC8FF, "r": 0x2C3C70, "j": 0x40549A, "s": 0x18224A}, rows="""
......OOO
....OOAAAOO
...OAABBBAAO
..OABOOOBBBG
..OBO...OGG
...O....rjG
........rj
.......rj
......rj
.....rj
....rj
...rj
..rj
.Oj
.O
""")

ART["amber_pickaxe"] = dict(kind="pickaxe", sym=True, dk={"A": "B", "B": "C", "C": "D", "r": "s", "l": "m"}, glow="AG", deep={"l": 2, "m": 2, "G": 2.2},
    pal={"O": 0x7A3806, "A": 0xFFE68C, "B": 0xFFBE3C, "C": 0xF09418, "D": 0xC86A0C, "G": 0xFFF0B0, "l": 0x7E9A3A, "m": 0x4A6424, "r": 0x7A5430, "j": 0x9C7040, "s": 0x4A2E16}, rows="""

....OOOOOO
...OAABBBCO
..OABBCCBBBl
..OCOOOCBBlG
...O...Olll
........rj
.......rj
......rj
.....rl
....rj
...rj
..rj
.rj
.s
""")

ART["ether_steel_axe"] = dict(kind="axe", glow="Gc", deep={"c": 2.4, "g": 2, "h": 2, "k": 2},
    pal={"O": 0x2A4668, "A": 0xF4FCFF, "B": 0xC0DCF0, "C": 0x86A8C8, "G": 0x7FE6FF, "c": 0xB4FBFF, **GOLD, **WOOD}, rows="""
................
......OOOO......
....OOGAABO.....
...OGGABBBBkk...
...OGABBBBkgkO..
...OGABBBkgckCO.
...OGABCkghkCO..
....OGACkhkOO...
....OOOkrjkO....
......rjs.......
.....rjs........
....rjs.........
...rjs..........
.kkjs...........
.kgk............
..kk............""")

ART["void_matter_axe"] = dict(kind="axe", glow="EW", deep={"S": 2, "T": 2, "W": 2},
    pal={"K": 0x1C0E30, "D": 0x36205E, "M": 0x583890, "L": 0x9068D0, "E": 0xD070FF, "W": 0xF8D8FF, "S": 0xB4A8C8, "T": 0x5A4C72, "P": 0x3A2458, "Q": 0x5C4288, "p": 0x1E1230}, rows="""
.....KKK........
...KKWLLK.......
..KWWLMMMK......
..KWLMMMDEK.....
..KWLMMDEK.SS...
..KWLMDEK.STWS..
..KWMDEK.STSTK..
...KKEK.STSTKDK.
.....K..PQTKDEK.
.......PQpKDEK..
......PQp..KK...
.....PQp........
....PQp.........
...PQp..........
.SSQp...........
.TS.............""")

ART["starsilver_axe"] = dict(kind="axe", glow="G", deep={"G": 2.4, "n": 1.6},
    pal={"O": 0x3A4668, "A": 0xFFFFFF, "B": 0xD2DEF2, "C": 0x9AACCC, "G": 0x9CC8FF, "r": 0x2C3C70, "j": 0x40549A, "s": 0x18224A}, rows="""
.......OOO......
.....OOAABO.....
....OAABOO......
...OAABO...OOO..
...OABBO..OGGO..
...OABBBOOrGGO..
...OABBBBrjsOO..
...OAABBrjsCBO..
....OAArjsOCBO..
....OOrjsO.OO...
.....rjs........
....rjs.........
...rjs..........
.OOjs...........
.OBO............
..OO............""")

ART["amber_axe"] = dict(kind="axe", glow="AG", deep={"l": 2, "m": 2},
    pal={"O": 0x7A3806, "A": 0xFFE68C, "B": 0xFFBE3C, "C": 0xF09418, "D": 0xC86A0C, "G": 0xFFF0B0, "l": 0x7E9A3A, "m": 0x4A6424, "r": 0x7A5430, "j": 0x9C7040, "s": 0x4A2E16}, rows="""
................
.......OOO......
.....OOAABO.....
....OAAGBBCO....
...OAABBBBCCO...
...OABBBBCrlmO..
...OABBBCrjsDO..
...OOBCOrjsDDO..
.....OOrjsOOO...
......rjs.......
.....rls........
....rjml........
...rjs..........
..rjs...........
..ss............
................""")

ART["ether_steel_shovel"] = dict(kind="shovel", sym=True, dk={"A": "B", "B": "C", "r": "s", "h": "i", "g": "h"}, glow="Gc", deep={"c": 2.4, "h": 2, "g": 2, "i": 2, "k": 2},
    pal={"O": 0x2A4668, "A": 0xF4FCFF, "B": 0xC0DCF0, "C": 0x86A8C8, "G": 0x7FE6FF, "c": 0xB4FBFF, **GOLD, **WOOD}, rows="""

...........OOO
.........OOAAA
........OAABG
........OABG
........OBG
.......kkc
.......kg
......rj
.....rj
....rj
...rj
..rj
.kh
.k
""")

ART["void_matter_shovel"] = dict(kind="shovel", sym=True, dk={"L": "M", "M": "D", "P": "p"}, glow="EW", deep={"S": 2, "W": 2},
    pal={"K": 0x1C0E30, "D": 0x36205E, "M": 0x583890, "L": 0x9068D0, "E": 0xD070FF, "W": 0xF8D8FF, "S": 0xB4A8C8, "P": 0x3A2458, "Q": 0x5C4288, "p": 0x1E1230}, rows="""
.............KK
...........KKLL
.........KKLLM
........KLLMM
........KLMM
........KEE
.........
......SSW
......PQ
.....PQ
....PQ
...PQ
..PQ
.SQ
.S
""")

ART["starsilver_shovel"] = dict(kind="shovel", sym=True, dk={"A": "B", "B": "C", "r": "s"}, glow="G", deep={"G": 2.4},
    pal={"O": 0x3A4668, "A": 0xFFFFFF, "B": 0xD2DEF2, "C": 0x9AACCC, "G": 0x9CC8FF, "r": 0x2C3C70, "j": 0x40549A, "s": 0x18224A}, rows="""

..........OOO
.........OAAAO
........OAABBB
.......OAABBB
.......OABBB
.......OOBG
........OG
......rj
.....rj
....rj
...rj
..rj
.Oj
.O
""")

ART["amber_shovel"] = dict(kind="shovel", sym=True, dk={"A": "B", "B": "C", "C": "D", "r": "s", "l": "m"}, glow="AG", deep={"l": 2, "m": 2},
    pal={"O": 0x7A3806, "A": 0xFFE68C, "B": 0xFFBE3C, "C": 0xF09418, "D": 0xC86A0C, "G": 0xFFF0B0, "l": 0x7E9A3A, "m": 0x4A6424, "r": 0x7A5430, "j": 0x9C7040, "s": 0x4A2E16}, rows="""

............OO
.........OOOAB
........OAABB
........OABGC
........OBBC
.......lOBC
.......lll
......rj
.....rj
....rl
...rj
..rj
.rj
.s
""")
