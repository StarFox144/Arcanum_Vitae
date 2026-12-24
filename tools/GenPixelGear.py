"""Оружие и инструменты пиксельным спрайтом (п. 4.122): из рисунка — всё сразу: значок с бегущей по рунам волной света,
объёмная модель GeckoLib из пикселей (как ванильное выдавливание, но камни, гарды и бойки толще), её текстура и слой
свечения, анимации парящих частей, модель предмета с ванильными трансформами рук.

Два набора рисунков: боевое оружие — 32×32 (tools/blade_art.py), крупнее ванильного, у каждого свой тип и силуэт;
кирки, топоры и лопаты — 16×16 (tools/pixel_gear_art.py), размером и видом как ванильные.

Запуск из корня мода:  python tools/GenPixelGear.py [имя …]
Ни Blender, ни GenGeo не нужны; GenArt зовёт write() сам, поэтому полный прогон ничего не затирает.
Просмотр рисунков:  python tools/GenPixelGear.py --sheet файл.png (инструменты), python tools/blade_art.py файл.png (оружие)
"""
import json
import math
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from PIL import Image  # noqa: E402

import blade_art as blades  # noqa: E402
import pixel_gear_art as art  # noqa: E402

RES = pathlib.Path(__file__).resolve().parent.parent / "src" / "main" / "resources" / "assets" / "arcanum"
FRAMES = 12                 # кадров в волне света (столько же ждёт GearRenderers.FRAMES)
ANCHOR = (-4.8, -5.4)       # кулак в осях спрайта от его середины (как SPRITE_GRIP в GenArt)
K = 0.68                    # единица модели в пикселях спрайта (GEAR_SCALE в GenArt): 1 пиксель = 1/K единицы
PAGES = 3                   # страницы текстуры: сам спрайт, он же темнее и светлее — для боков толстых частей


def rgb(v):
    return v >> 16, v >> 8 & 255, v & 255


def mix(a, b, t):
    return tuple(int(round(x + (y - x) * t)) for x, y in zip(a, b))


def grid(a, rows=None):
    """Буквы спрайта: сетка n×n; у симметричных вторая половина — отражение на тон темнее."""
    lines = (rows or a["rows"])[1:].split("\n")
    while len(lines) > 16 and not lines[-1].strip(". "):
        lines.pop()                          # пустая строка перед закрывающими кавычками — не часть рисунка
    n = 16
    assert len(lines) <= n and max(map(len, lines)) <= n, "спрайт больше 16×16"
    g = [list((r + "." * n)[:n]) for r in lines] + [["."] * n for _ in range(n - len(lines))]
    if a.get("sym"):
        dk = a.get("dk", {})
        for r in range(n):
            for c in range(n):
                if c + r > n - 1:
                    g[r][c] = "."
        for r in range(n):
            for c in range(n - 1 - r):
                if g[r][c] != ".":
                    g[n - 1 - c][n - 1 - r] = dk.get(g[r][c], g[r][c])
    return g


def stretch(g, extra, cut):
    """Древко спрайта боевого оружия длиннее на extra шагов диагонали: отрезок рисунка между шагами cut = (t0, t1) повторяется
    столько раз, сколько нужно (обмотка и пояски идут дальше своим ритмом), всё выше него уходит вверх по диагонали."""
    n, (t0, t1) = len(g), cut
    out = [["."] * (n + extra) for _ in range(n + extra)]
    for r in range(n + extra):
        for c in range(n + extra):
            d = c - r + n + extra - 1
            if d <= 2 * t1:
                s = 0
            elif d <= 2 * (t1 + extra):
                s = -(-(d - 2 * t1) // (2 * (t1 - t0))) * (t1 - t0)
            else:
                s = extra
            cc, rr = c - s, r - extra + s
            if 0 <= cc < n and 0 <= rr < n:
                out[r][c] = g[rr][cc]
    return out


def bow_frame(a, pull):
    """Кадр лука 48×48: плечи из спрайта, витая тетива до ушка, при натяжении — стрела из света. pull: 0 — покой, 1…3 — как у ванили."""
    g = [row[:] for row in a["grid"]]
    n = len(g)
    (x0, y0), (x1, y1) = a["tips"]
    nock = (26.5, 30, 33, 37.5)[pull]

    def put(c, r, ch):
        if 0 <= r < n and 0 <= c < n:
            g[r][c] = ch

    def line(xa, ya, xb, yb):
        m = int(max(abs(xb - xa), abs(yb - ya)) * 2) + 1
        for i in range(m + 1):
            c, r = int(round(xa + (xb - xa) * i / m)), int(round(ya + (yb - ya) * i / m))
            if 0 <= r < n and 0 <= c < n and g[r][c] == ".":
                g[r][c] = "w" if (c + r) % 5 else "x"
    if pull:                                 # стрела по диагонали: ушко на тетиве, гранёное остриё — к левому верхнему углу
        nock_, head = int(nock), int(nock) - 29
        for c in range(head + 5, nock_ + 1):
            put(c, c, "x" if c % 6 == 0 else "y")
            put(c, c - 1, "z")
            put(c - 1, c, "w" if c % 6 < 3 else "y")
        for i in range(9):                   # остриё — огранённый кристалл: светлая и тёмная половины, белая грань
            for j in range(9):
                if i + j <= 9 and abs(i - j) <= 2 + (i + j) * 0.45 and not (i + j > 7 and abs(i - j) < 3):
                    put(head + i, head + j, "x" if i == j else "w" if i < j else "z")
        for i in range(0, 8):                # оперение: два пера назад
            for w in range(1, 4):
                if w <= 1 + i * 0.5:
                    for a_, b_ in ((-w - 1, 0), (0, -w - 1)):
                        put(nock_ - 9 + i + a_, nock_ - 9 + i + b_, "f" if (i + w) % 3 else "x")
    line(x0, y0, nock, nock)
    line(nock, nock, x1, y1)
    return g


BOW_PAL = {"w": 0xE8DCFF, "y": 0xFFD8F6, "z": 0xDC78C8, "x": 0xFFFFFF, "f": 0x74E4E8}


def wave(c, r, n, frame):
    """Яркость волны света 0…1 в пикселе: пробегает от рукояти к острию."""
    t = (c - r + n - 1) / (2.0 * (n - 1))
    d = (t - (frame + 0.5) / FRAMES * 1.5 + 0.25) / 0.17
    return math.exp(-d * d)


def icon(name, a, g):
    n = len(g)
    glow = a.get("glow", "")
    sheet = Image.new("RGBA", (n, n * FRAMES))
    for f in range(FRAMES):
        for r in range(n):
            for c in range(n):
                ch = g[r][c]
                if ch == ".":
                    continue
                col = rgb(a["pal"][ch])
                if ch in glow:
                    col = mix(mix(col, (0, 0, 0), 0.10), (255, 255, 255), 0.62 * wave(c, r, n, f))
                sheet.putpixel((c, r + n * f), col + (255,))
    path = RES / "textures" / "item" / f"{name}.png"
    sheet.save(path)
    meta = {"animation": {"frametime": 3, "interpolate": True}}
    path.with_suffix(".png.mcmeta").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8", newline="\n")


# ---------- объём ----------

def thickness(a, g):
    """Толщина каждого пикселя: deep — по букве, base — у клинка; puff = (буквы, у края, прибавка, предел) — выпуклая часть.
    У боевого оружия (z > 1, п. 4.130) каждая деталь к краю тоньше: клинок с фаской, рукоять и гарда круглые."""
    n, z = len(g), a.get("z", 1.0)
    out, puff, deep = {}, a.get("puff"), a.get("deep", {})
    kind = {(c, r): "puff" if puff and g[r][c] in puff[0] else deep.get(g[r][c], a.get("base", 1.0))
            for r in range(n) for c in range(n) if g[r][c] != "."}
    dist = {}
    for k in set(kind.values()):
        left, d = {p for p, v in kind.items() if v == k}, 1
        while left:                          # край — там, где деталь кончается: соседи другой детали той же толщины не в счёт
            edge = {p for p in left if any((p[0] + dx, p[1] + dy) not in left for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))}
            for p in edge:
                dist[p] = d
            left -= edge
            d += 1
    for p, k in kind.items():
        if k == "puff":
            out[p] = min(puff[3], puff[1] + puff[2] * (dist[p] - 1 if z == 1 else (dist[p] - 1) // 2 * 1.6)) * z
        elif z > 1:
            out[p] = round(k * z * (0.56, 0.84, 1.0)[min(dist[p], 3) - 1], 2)
        else:
            out[p] = k
    return out


def rects(cells):
    """Пиксели одной толщины → прямоугольники (столбец, строка, ширина, высота): соседние сливаются в один куб."""
    left, out = set(cells), []
    for c, r in sorted(cells, key=lambda p: (p[1], p[0])):
        if (c, r) not in left:
            continue
        w = h = 1
        while (c + w, r) in left:
            w += 1
        while all((c + i, r + h) in left for i in range(w)):
            h += 1
        left -= {(c + i, r + j) for i in range(w) for j in range(h)}
        out.append((c, r, w, h))
    return out


class Geo:
    """Кости и кубы модели. Пиксель спрайта — куб; грани между соседями не пишутся. Координаты костей — в осях оружия
    (y — вдоль клинка от кулака), сами пиксели лежат в дочерней кости «…_px», повёрнутой на −45°."""

    def __init__(self, name, a, size, turn=-45.0, anchor=ANCHOR, k=K, flip=1):
        self.name, self.a, self.n, self.turn, self.anchor, self.k, self.flip = name, a, size, turn, anchor, k, flip
        self.z = a.get("z", 1.0)             # пикселей холста на единицу рисунка: шаги и размеры магии заданы в единицах
        self.tw, self.th = max(size, 16), size * PAGES + 1
        self.bones = [{"name": name, "pivot": [0, 0, 0]}]

    def at(self, c, r):
        """Угол пикселя (столбец, низ строки) в осях кости пикселей."""
        x = (c - 8 - self.anchor[0]) / self.k
        y = (8 - r - 1 - self.anchor[1]) / self.k
        return x, y

    def axis(self, c, r):
        """Середина пикселя в осях оружия (после поворота на −45°)."""
        x, y = self.at(c + 0.5, r - 0.5)
        if not self.turn:
            return [x, y, 0]
        s = math.sqrt(0.5)
        return [round((x - y) * s, 3), round((x + y) * s, 3), 0]

    def spot(self, t, off=0.0):
        """Точка рисунка — шаг t вдоль диагонали, off в сторону (в осях 32×32) — в осях оружия."""
        t = (t + 0.5) * self.z
        x, y = (t - 8 - self.anchor[0]) / self.k, (8 - (self.n - t) - self.anchor[1]) / self.k
        s = math.sqrt(0.5)
        return (x - y) * s + off * self.z / self.k, (x + y) * s, 0.0

    def add(self, bone, cells, depth, parent=None, pivot=None, turn=0.0):
        """Кость из пикселей cells {(c, r)}; depth — толщина в пикселях, turn — поворот части в руке относительно рисунка."""
        parent = parent or self.name
        piv = pivot or [0, 0, 0]
        if bone != parent:
            self.bones.append({"name": bone, "parent": parent, "pivot": piv, **({"rotation": [0, 0, turn]} if turn else {})})
        cubes = []
        u = 1 / self.k
        same = {}
        for p in cells:
            same.setdefault(depth[p], set()).add(p)
        for d, mine in sorted(same.items()):
            layers = 1 if d <= 2.5 else max(1, int(round(d))) if d < 5 else max(4, int(round(d / 1.6)))
            for c, r, w, h in rects(mine):
                x, y = self.at(c, r + h - 1)
                x = x if self.flip > 0 else -x - u * w
                cols, rows = range(c, c + w), range(r, r + h)
                near = lambda ps: min(depth[q] if q in cells else 0.0 for q in ps)      # самый тонкий сосед вдоль стороны
                side = {"left": near((c - 1, j) for j in rows), "right": near((c + w, j) for j in rows),
                        "up": near((i, r - 1) for i in cols), "down": near((i, r + h) for i in cols)}
                for i in range(layers):
                    out = d * max(layers - 2 * i, 2 * i + 2 - layers) / layers - 1e-6           # толщина до внешнего края слоя
                    z0, z1 = (-d / 2 + d * i / layers) * u, (-d / 2 + d * (i + 1) / layers) * u
                    page = self.n * (0 if layers == 1 or i in (0, layers - 1) else 1 + (c * 7 + r * 13 + i * 5) % 2)
                    # лицо север: u растёт вместе с x модели, у юга — наоборот (GeckoLib зеркалит x)
                    ahead, back = {"uv": [c, r + page], "uv_size": [w, h]}, {"uv": [c + w, r + page], "uv_size": [-w, h]}
                    if self.flip < 0:
                        ahead, back = back, ahead
                    faces = {}
                    if i == 0:
                        faces["north"] = ahead
                    if i == layers - 1:
                        faces["south"] = back
                    if side["left"] < out:
                        faces["east" if self.flip > 0 else "west"] = {"uv": [c, r + page], "uv_size": [1, h]}
                    if side["right"] < out:
                        faces["west" if self.flip > 0 else "east"] = {"uv": [c + w - 1, r + page], "uv_size": [1, h]}
                    along = (c, w) if self.flip > 0 else (c + w, -w)
                    if side["up"] < out:
                        faces["up"] = {"uv": [along[0], r + page], "uv_size": [along[1], 1]}
                    if side["down"] < out:
                        faces["down"] = {"uv": [along[0], r + h - 1 + page], "uv_size": [along[1], 1]}
                    if faces:                    # середина толстой части снаружи не видна
                        cubes.append({"origin": [round(x, 4), round(y, 4), round(z0, 4)], "size": [round(u * w, 4), round(u * h, 4), round(z1 - z0, 4)], "uv": faces})
        self.bones.append({"name": bone + "_px", "parent": bone, "pivot": [0, 0, 0], "rotation": [0, 0, self.turn], "cubes": cubes})

    def bit(self, bone, parent, pos, size, i, tilt=(0, 0, 45)):
        """Парящий пиксель-осколок: кубик, стоящий на ребре; цвет — i-й в нижней строке текстуры."""
        h = size * self.z / self.k / 2
        uv = {"uv": [i, self.n * PAGES], "uv_size": [1, 1]}
        self.bones.append({"name": bone, "parent": parent, "pivot": [round(v, 3) for v in pos], "rotation": list(tilt),
                           "cubes": [{"origin": [round(v - h, 4) for v in pos], "size": [round(2 * h, 4)] * 3,
                                      "uv": {f: uv for f in ("north", "south", "east", "west", "up", "down")}}]})

    def group(self, bone, parent, pivot):
        self.bones.append({"name": bone, "parent": parent, "pivot": [round(v, 3) for v in pivot]})

    def save(self):
        data = {"format_version": "1.12.0", "minecraft:geometry": [{"description": {
            "identifier": f"geometry.arcanum.{self.name}", "texture_width": self.tw, "texture_height": self.th,
            "visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1.5, 0]}, "bones": self.bones}]}
        path = RES / "geo" / "item" / f"{self.name}.geo.json"
        path.write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")


def textures(name, a, g, bits, size):
    """textures/geo/<имя>.png — три страницы спрайта и строка цветов осколков; _glow — то же по кадрам волны."""
    w, h = max(size, 16), size * PAGES + 1
    base, glow = Image.new("RGBA", (w, h)), Image.new("RGBA", (w, h * FRAMES))
    letters = a.get("glow", "")
    for r in range(size):
        for c in range(size):
            ch = g[r][c]
            if ch == ".":
                continue
            col = rgb(a["pal"][ch])
            base.putpixel((c, r), col + (255,))
            base.putpixel((c, r + size), mix(col, (0, 0, 0), 0.16) + (255,))
            base.putpixel((c, r + 2 * size), mix(col, (255, 255, 255), 0.07) + (255,))
            # светлые пиксели клинка тоже чуть светятся: иначе с теневой стороны белая сталь выходит грязно-серой
            luma = (0.3 * col[0] + 0.59 * col[1] + 0.11 * col[2]) / 255
            sheen = 0.6 * max(0.0, luma - 0.42)
            if ch in letters or sheen > 0.02:
                # слой света складывается с самим пикселем: светлый цвет выгорал в белое пятно — свет берётся сочнее
                shine = tuple(round(255 * (v / 255) ** 1.7) for v in col) if ch in letters else col
                for f in range(FRAMES):
                    w_ = wave(c, r, size, f)
                    k = 0.34 + 0.56 * w_ if ch in letters else sheen * (0.75 + 0.5 * w_)
                    for page in range(PAGES):
                        glow.putpixel((c, r + size * page + h * f), mix((0, 0, 0), shine, k) + (255,))
    for i, col in enumerate(bits):
        base.putpixel((i, h - 1), rgb(col) + (255,))
        for f in range(FRAMES):
            glow.putpixel((i, h - 1 + h * f), mix((0, 0, 0), rgb(col), 0.75) + (255,))
    base.save(RES / "textures" / "geo" / f"{name}.png")
    glow.save(RES / "textures" / "geo" / f"{name}_glow.png")


# ---------- магия: парящие части и их движение ----------

def orbit(geo, bones, pivot, radius, n, size, L, turns=1.0, rise=0.0, first=0):
    """n осколков кружат вокруг клинка на высоте pivot."""
    import GenGeo as G
    geo.group("orbit", geo.name, pivot)
    for i in range(n):
        t = 2 * math.pi * i / n + 0.4
        geo.bit(f"orbit_{i}", "orbit", (pivot[0] + radius * math.cos(t), pivot[1] + (i - (n - 1) / 2) * 1.6, radius * math.sin(t)),
                size, first + i % 2)
    bones["orbit"] = {"rotation": G.spin(L, turns), "position": G.bob(L, rise)} if rise else {"rotation": G.spin(L, turns)}


def motes(geo, bones, spots, size, L, height, first=0):
    """Искры: по очереди отрываются от клинка, поднимаются (или падают, height < 0) и гаснут."""
    import GenGeo as G
    for i, (x, y) in enumerate(spots):
        b = f"mote_{i}"
        geo.bit(b, geo.name, (x, y, 0.0), size, first + i % 2)
        bones[b] = G.rise(L, L * (0.08 + 0.3 * i), L * 0.36, height)


def drift(dx, dy, tilt=0.0):
    """Парящий обломок: отходит от своего места на (dx, dy) и возвращается, чуть покачиваясь."""
    return lambda G, L: {"position": G.upos({0: (0, 0, 0), L / 2: (dx, dy, 0), L: (0, 0, 0)}), "rotation": G.sway(L, 2, tilt)}


def head_half(upper):
    return lambda c, r, ch, n: ch in "KLMDE" and (c + r < n - 1 if upper else c + r > n - 1)


def floating(k):
    """Обломок клинка: чем дальше от рукояти, тем шире отходит и тем позже."""
    def move(G, L):
        out = {0: (0, 0, 0), L * (0.42 + 0.05 * k): (0.12 * k, 0.5 * k, 0), L: (0, 0, 0)}
        return {"position": G.upos(out), "rotation": G.sway(L, 2, 0.8 * k, phase=0.08 * k)}
    return move


def ring(t, radius, n, size, turns=1.0, rise=0.0):
    """n осколков кружат вокруг клинка на шаге t диагонали; radius и size — в пикселях рисунка."""
    return lambda g, b, L: orbit(g, b, g.spot(t), radius * g.z / g.k, n, size, L, turns, rise)


def sparks(spots, size, height):
    """Искры отрываются от точек (t, off) рисунка."""
    return lambda g, b, L: motes(g, b, [g.spot(*p)[:2] for p in spots], size, L, height)


def both(*fx):
    def run(g, b, L):
        for f in fx:
            f(g, b, L)
    return run


def tail(t=0.0, off=0.0, n=4, size=1.15, gap=1.15, swing=10.0, end=None):
    """Подвеска из звеньев у точки (t, off): каждое качается с запаздыванием, end — размер последнего звена (кисть, камень)."""
    def run(geo, bones, L):
        import GenGeo as G
        prev, (x, y, z) = geo.name, geo.spot(t, off)
        for i in range(n):
            b, last = f"tail_{i}", i == n - 1
            geo.bit(b, prev, (x, y - gap * i - (0.3 if last and end else 0), z), end if last and end else size - 0.08 * i, 1 if last and end else 0,
                    tilt=(0, 0, 45 if last and end else 0))
            bones[b] = {"rotation": G.sway(L, 2, swing + 4 * i, phase=0.12 * i)}
            prev = b
    return run


# боевое оружие (blade_art, холст 48×48, размеры — в осях 32×32): имя → (цвета осколков, {метка: (движение, точка опоры или None — середина)}, магия, длина цикла)
BLADE_MAGIC = {
    "ether_steel_sword": ((0xB4FBFF, 0x7FE6FF), {"crystal": (drift(0.0, 0.45), None)}, both(ring(19, 6.0, 3, 1.1, 1, 2.6), sparks([(16, 2), (24, -1.5)], 0.9, 9)), 4.0),
    "void_matter_sword": ((0xF0B4FF, 0x9068D0), {"seg_a": (floating(1), None), "seg_b": (floating(2), None), "seg_c": (floating(3), None)},
                          sparks([(15, 2), (21, 3), (26, 0)], 1.0, 6), 5.0),
    "starsilver_sword": ((0xFFFFFF, 0x9CC8FF), {}, both(ring(20, 6.4, 4, 0.9, -1, 2.4), sparks([(17, 1), (25, -1)], 0.8, 8), tail(0.6, 0.0, 4, 0.6, 0.8, 8.0, 1.5)), 6.0),
    "luminite_dagger": ((0xC4FFEC, 0x8CFFDC), {}, sparks([(15, 2.5), (19, -2.5), (24, 1.5)], 1.0, 5), 4.0),
    "storm_quartz_spear": ((0xFFFFFF, 0x9CD8FF), {}, both(ring(30, 6.6, 2, 1.0, 2, 1.2), sparks([(34, 3), (37, -3), (31, 1)], 1.0, 2.5)), 3.0),
    "blightglass_scythe": ((0xF078D8, 0xFFD0F4), {}, sparks([(22, -12), (25, -7), (18, -15)], 1.2, -4.5), 5.0),
    "ash_iron_hammer": ((0xFF9A3C, 0xFFD060), {}, sparks([(22, -4), (24, 3), (27, 0)], 1.2, 6), 4.0),
    "prismatite_bow": ((0xFFC8F0, 0x7CF0E8), {}, lambda g, b, L: orbit(g, b, (4.2, 4.2, 0), 3.0, 3, 1.1, L, -1, 0.5), 5.0),
    "threshold_spear": ((0xE0B8FF, 0xCEC8DA), {"keystone": (drift(-0.5, 0.7, 9.0), None)}, both(ring(23, 7.4, 3, 1.2, -1, 0.9), sparks([(30, 3), (35, -3)], 1.0, 4)), 6.0),
    "jelly_whip": ((0xFF9CD8, 0xB4FFE8), {}, sparks([(16, 3), (22, -2)], 1.1, -4), 4.0),
    "toll_flail": ((0xFFF6C8, 0xFFE27A), {}, sparks([(17, -9), (21, -5)], 0.9, 4), 4.0),
    "swarm_scepter": ((0xFFE08A, 0x5A340C), {}, both(ring(21, 9.4, 4, 1.0, 2, 1.0), sparks([(26, 4), (18, -6)], 0.9, -4)), 3.0),
    "needle_rapier": ((0xD8B0FF, 0xFFF0B0), {}, both(tail(), sparks([(16, 2), (22, -1.6), (27, 1.4)], 0.8, 4)), 6.0),
}

# инструменты 16×16: имя → (цвета осколков, части, магия, длина цикла)
MAGIC = {
    "ether_steel_pickaxe": ((0xB4FBFF, 0x7FE6FF), (), lambda g, b, L: orbit(g, b, (0, 18.5, 0), 4.6, 3, 0.75, L, 1, 0.9), 5.0),
    "void_matter_pickaxe": ((0xF0B4FF, 0x9068D0), (("arm_l", None, head_half(True), lambda n: (8, 3), drift(-0.55, 0.45)), ("arm_r", None, head_half(False), lambda n: (12, 7), drift(0.55, 0.45))),
                            lambda g, b, L: motes(g, b, [(2.2, 15), (-2.2, 15), (0, 20)], 0.6, L, 4), 4.0),
    "starsilver_pickaxe": ((0xFFFFFF, 0x9CC8FF), (), lambda g, b, L: orbit(g, b, (0, 13.5, 0), 3.6, 4, 0.6, L, -1, 1.2), 6.0),
    "amber_pickaxe": ((0xFFBE3C, 0xFFE68C), (), lambda g, b, L: motes(g, b, [(-7.5, 13), (7.5, 13), (0.5, 17)], 0.7, L, -4), 5.0),
    "ether_steel_axe": ((0xB4FBFF, 0x7FE6FF), (), lambda g, b, L: orbit(g, b, (0, 15, 0), 5.0, 3, 0.7, L, 1, 0.9), 5.0),
    "void_matter_axe": ((0xF0B4FF, 0x9068D0), (("blade", None, lambda c, r, ch, n: r <= 8 and c + r < n - 1 and c <= 9 and ch in "KWLMDE", lambda n: (5, 4), drift(-0.75, 0.0)),),
                        lambda g, b, L: motes(g, b, [(-3.5, 13), (-3.0, 17), (2.5, 14)], 0.6, L, 4), 4.0),
    "starsilver_axe": ((0xFFFFFF, 0x9CC8FF), (), lambda g, b, L: orbit(g, b, (0, 12, 0), 5.0, 4, 0.6, L, -1, 1.0), 6.0),
    "amber_axe": ((0xFFBE3C, 0xFFE68C), (), lambda g, b, L: motes(g, b, [(-6.5, 13), (3.0, 11), (-3.5, 10)], 0.7, L, -4), 5.0),
    "ether_steel_shovel": ((0xB4FBFF, 0x7FE6FF), (), lambda g, b, L: orbit(g, b, (0, 12, 0), 2.6, 3, 0.7, L, 1, 1.5), 5.0),
    "void_matter_shovel": ((0xF0B4FF, 0x9068D0), (("blade", None, lambda c, r, ch, n: ch in "KLMDE", lambda n: (11, 4), drift(0, 0.9, 1.5)),),
                           lambda g, b, L: motes(g, b, [(1.6, 14), (-1.6, 16)], 0.6, L, 4), 4.0),
    "starsilver_shovel": ((0xFFFFFF, 0x9CC8FF), (), lambda g, b, L: orbit(g, b, (0, 12, 0), 2.8, 4, 0.55, L, -1, 1.5), 6.0),
    "amber_shovel": ((0xFFBE3C, 0xFFE68C), (), lambda g, b, L: motes(g, b, [(-2.6, 17), (2.6, 16)], 0.7, L, -4), 5.0),
}


# завиток и тело хлыста — четыре звена вдоль кривой: столбец и строка опоры, условие на пиксель
LASH = (("lash1", None, (12.5, 26), lambda c, r: r >= 19 and c >= 10.6), ("lash2", "lash1", (15.5, 19), lambda c, r: r >= 9 and c <= 19),
        ("lash3", "lash2", (19.5, 10.5), lambda c, r: r >= 8), ("lash4", "lash3", (27, 8), lambda c, r: True))


def build_blade(name):
    """Боевое оружие 32×32: рисунок и размер — в blade_art, кулак — в точке grip."""
    import GenArt as A
    import GenGeo as G
    a = blades.ART[name]()
    a["bits"], parts, magic, L = BLADE_MAGIC[name]
    a.setdefault("base", 2.0)
    a["z"] = z = blades.Z
    if a["kind"] == "bow":
        a["magic"] = magic
        build_bow(name, a)
        return
    icon(name, a, a["grid"])
    e = int(round(a.get("long", 0) * z))
    g = stretch(a["grid"], e, tuple(int(round(t * z)) for t in a["cut"])) if e else a["grid"]
    if a["kind"] == "flail":                 # в руке низ — там, где у рисунка верх слева: цепь изгибается туда, колокол свисает
        n = len(g)
        g = [[g[n - 1 - c][n - 1 - r] for c in range(n)] for r in range(n)]
        a["tags"] = {(n - 1 - r, n - 1 - c): t for (c, r), t in a["tags"].items()}
    if e:                                    # древко вытянуто: части выше разреза ушли вверх по диагонали
        a["tags"] = {(c + e, r): t for (c, r), t in a["tags"].items() if t}
    n, low = len(g), e * a.get("low", 0.5)
    gx, gy = a["grip"][0] * z + low, a["grip"][1] * z + e - low
    geo = Geo(name, a, n, anchor=(gx - 8, 8 - gy), k=2 * K * z / a["size"])
    depth = thickness(a, g)
    rest, bones = set(depth), {}
    if a["kind"] == "whip":
        hilt = {p for p in rest if a["tags"].get(p) == "hilt"}
        body = rest - hilt
        for i, (bone, parent, piv, test) in enumerate(LASH):
            mine = {p for p in body if test(p[0] / z, p[1] / z)}
            body -= mine
            geo.add(bone, mine, depth, parent, geo.axis(*(v * z for v in piv)))
            bones[bone] = {"rotation": G.sway(L, 2, 2.5 + 1.8 * i, phase=0.12 * i)}
        rest = hilt
    if a["kind"] == "flail":
        for tag, parent, piv, turn, amp in (("chain", None, (15, 16.5), 0.0, 4.0), ("bell", "chain", (25, 7.5), 45.0, 9.0)):
            mine = {p for p in rest if a["tags"].get(p) == tag}
            rest -= mine
            geo.add(tag, mine, depth, parent, geo.axis(*(v * z for v in piv)), turn)
            bones[tag] = {"rotation": G.sway(L, 2, amp, phase=0.0 if parent is None else 0.18)}
    for tag, (move, piv) in parts.items():
        mine = {p for p in rest if a["tags"].get(p) == tag}
        rest -= mine
        assert mine, (name, tag)
        piv = piv or (sum(c for c, _ in mine) / len(mine), sum(r for _, r in mine) / len(mine))
        geo.add(tag, mine, depth, None, geo.axis(*piv))
        bones[tag] = move(G, L)
    geo.add(name, rest, depth)
    magic(geo, bones, L)
    textures(name, a, g, a["bits"], n)
    geo.save()
    G.write_anims(name, "item", {"idle": G.anim(L, bones, True)}, {b["name"] for b in geo.bones})
    item_json(name, A.gear_display())


def build(name):
    import GenArt as A
    import GenGeo as G
    a = dict(art.ART[name])
    a["bits"], a["parts"], a["magic"], a["time"] = MAGIC[name]
    small = grid(a)
    icon(name, a, small)
    g = small
    n = len(g)
    geo = Geo(name, a, n)
    depth = thickness(a, g)
    cells = set(depth)
    L = a.get("time", 4.0)
    bones = {}
    rest = set(cells)
    for bone, parent, test, pivot, move in a.get("parts", ()):
        mine = {p for p in rest if test(p[0], p[1], g[p[1]][p[0]], n)}
        rest -= mine
        geo.add(bone, mine, depth, parent, geo.axis(*pivot(n)) if pivot else None)
        bones[bone] = move(G, L)
    geo.add(name, rest, depth)
    a["magic"](geo, bones, L)
    textures(name, a, g, a.get("bits", ()), n)
    geo.save()
    G.write_anims(name, "item", {"idle": G.anim(L, bones, True)}, {b["name"] for b in geo.bones})
    item_json(name, A.gear_display())


def build_bow(name, a):
    """Лук: четыре кадра натяжения — четыре кости, видна одна (BowPose); трансформы — ванильного лука."""
    import GenArt as A
    import GenGeo as G
    a["z"] = z = blades.Z
    a.setdefault("base", 2.0)
    a["pal"].update(BOW_PAL)
    a["glow"] += "".join(BOW_PAL)
    a["deep"].update({"w": 0.7, "y": 1.2, "z": 1.2, "f": 0.8})
    frames = [bow_frame(a, p) for p in range(4)]
    icon(name, a, frames[0])
    # рукоять остаётся там же, где у ванильного лука (5, 5 спрайта 16×16), вокруг неё лук больше в size раз
    n, k, (gx, gy), v = len(a["grid"]), 2 * z / a["size"], (a["grip"][0] * z, a["grip"][1] * z), 8 - 5.0
    geo = Geo(name, a, n, turn=0.0, anchor=(gx - 8 + v * k, 8 - gy - v * k), k=k, flip=-1)
    geo.tw, geo.th = n * 4, n * PAGES + 1
    base, glow = Image.new("RGBA", (geo.tw, geo.th)), Image.new("RGBA", (geo.tw, geo.th * FRAMES))
    tmp = RES / "textures" / "geo"
    for i, g in enumerate(frames):
        depth = thickness(a, g)
        geo.add(f"pull_{i}", set(depth), depth)
        for cube in geo.bones[-1]["cubes"]:
            for face, uv in list(cube["uv"].items()):
                cube["uv"][face] = {"uv": [uv["uv"][0] + n * i, uv["uv"][1]], "uv_size": uv["uv_size"]}
        textures(name, a, g, a["bits"] if i == 0 else (), n)
        with Image.open(tmp / f"{name}.png") as b, Image.open(tmp / f"{name}_glow.png") as w:
            base.paste(b, (n * i, 0))
            glow.paste(w, (n * i, 0))
    base.save(tmp / f"{name}.png")
    glow.save(tmp / f"{name}_glow.png")
    bones = {}
    a["magic"](geo, bones, 4.0)
    geo.save()
    G.write_anims(name, "item", {"idle": G.anim(4.0, bones, True)}, {b["name"] for b in geo.bones})
    # модель стоит ровно там, где у ванили спрайт лука, поэтому и трансформы — ванильные, без поправок
    item_json(name, {view: {"rotation": r, "translation": t, "scale": [s] * 3} for view, (r, t, s) in A.VANILLA_BOW.items()})


# широкие навершия у самой камеры закрывают обзор: от первого лица такие — меньше (рукоять остаётся в кулаке)
FIRST_PERSON = {"swarm_scepter": 0.55}


def item_json(name, display):
    if name in FIRST_PERSON:
        display = {k: {**v, "scale": [round(a * FIRST_PERSON[name], 4) for a in v["scale"]]} if k.startswith("firstperson") else v for k, v in display.items()}
    (RES / "models" / "item" / f"{name}.json").write_text(json.dumps({
        "loader": "neoforge:separate_transforms", "gui_light": "front",
        "base": {"parent": "minecraft:builtin/entity", "textures": {"particle": f"arcanum:item/{name}"}, "display": display},
        "perspectives": {"gui": {"parent": "minecraft:item/handheld", "textures": {"layer0": f"arcanum:item/{name}"}}},
        "_comment": "Пишет tools/GenPixelGear.py (п. 4.122): спрайт tools/blade_art.py или pixel_gear_art.py, модель geo/item, свечение textures/geo/*_glow.",
    }, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def write(names=None):
    """Все предметы; возвращает имена текстур для art_manifest."""
    owned = []
    for name in names or [*blades.ART, *art.ART]:
        (build_blade if name in blades.ART else build)(name)
        owned += [f"item/{name}", f"geo/{name}", f"geo/{name}_glow"]
    return owned


def sheet(path, names=None, s=11, cols=6):
    from PIL import ImageDraw
    names = names or list(art.ART)
    cell = 16 * s + 26
    o = Image.new("RGB", (cols * cell, -(-len(names) // cols) * (16 * s + 14)), (139, 139, 139))
    d = ImageDraw.Draw(o)
    for i, k in enumerate(names):
        a = art.ART[k]
        g = grid(a)
        im = Image.new("RGBA", (16, 16))
        for r in range(16):
            for c in range(16):
                if g[r][c] != ".":
                    im.putpixel((c, r), rgb(a["pal"][g[r][c]]) + (255,))
        x, y = i % cols * cell, i // cols * (16 * s + 14)
        big = im.resize((16 * s, 16 * s), 0)
        o.paste(big, (x, y + 12), big)
        o.paste(im, (x + 16 * s + 4, y + 12), im)
        d.text((x, y), k, fill=(255, 255, 0))
    o.save(path)


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] == "--sheet":
        sheet(args[1], args[2:])
    else:
        write(args)
        print("оружие:", len(args or [*blades.ART, *art.ART]))
