"""
Веха «Арт» (PLAN, п. 4.33 и дальше): 3D-модели блоков и текстуры 16×16 в стиле раздела 27.2 —
латунь, тёмное дерево, пергамент, свои руны; ванильная плотность пикселей.

Запуск из папки mod:  python tools/GenArt.py   (нужен Pillow: python -m pip install pillow)

Blockbench — программа с окнами, поэтому модели задаются здесь кубоидами и выгружаются в обычные JSON-модели
Minecraft (их можно потом открыть в Blockbench). UV не пишется: игра берёт его из координат кубоида, поэтому
текстура — «развёртка по положению», как у ванильного котла.

Каждая текстура, которую пишет этот файл, попадает в tools/art_manifest.txt; tools/GenAssets.java такие файлы
больше не перезаписывает — там остаются только заглушки, которые ещё ждут арта.
"""
import colorsys
import json
import math
import pathlib
import random
import re

import numpy as np
from PIL import Image

RES = pathlib.Path("src/main/resources/assets/arcanum")
OWNED = []
RETIRED = ["block/filter_column_side", "block/filter_column_side_clogged", "block/ether_lamp",
           "entity/choir_singer", "entity/choir_singer_glow"]  # Хор с п. 4.85 — три модели голосов

# ---------- Палитры (тёмное → светлое) ----------
BRASS = [0x2E1E0C, 0x5A3E18, 0x8A6428, 0xB88A38, 0xDDB050, 0xF4D88A]
IRON = [0x141419, 0x22222A, 0x31313A, 0x42424D, 0x555562, 0x6C6C7A]
WOOD = [0x1C1109, 0x2A190E, 0x3A2414, 0x4B311C, 0x5E3F25, 0x744F2F]
STONE = [0x1B1921, 0x292630, 0x383442, 0x494453, 0x5C5667, 0x716A7E]
PALE = [0x5E5A66, 0x7A7584, 0x96909E, 0xB2ACB8, 0xCCC7D0, 0xE4E0E6]
PARCH = [0x7A6646, 0x9E8A62, 0xC2AE84, 0xDCCCA4, 0xEDE2C4, 0xF8F2E0]
RUNE = [0x3A1E78, 0x6A3AC8, 0x9A6CE0, 0xC8A8FF, 0xF0E6FF]
CRYSTAL = [0x2A1450, 0x4A2A8A, 0x7048C0, 0x9A74E0, 0xC4A8F4, 0xF0E6FF]
GLASS = [0x9FC8D8, 0xC8E4EE, 0xEAF6FA]


def rgba(c, a=255):
    return ((c >> 16) & 255, (c >> 8) & 255, c & 255, a)


def mix(a, b, k):
    out = 0
    for s in (16, 8, 0):
        ca, cb = (a >> s) & 255, (b >> s) & 255
        out = (out << 8) | int(round(ca * (1 - k) + cb * k))
    return out



# ---------- Объём (п. 4.41): карта высот → свет по нормалям → палитра со сдвигом оттенка ----------
# Свет падает сверху слева, как у ванильных текстур. Каждая поверхность — рельеф (бугры, фаски, складки), его нормали
# дают рассеянный свет и блик (у металла и кристаллов), результат раскладывается по ступеням палитры с лёгким дизерингом.
LIGHT = np.array([-0.55, -0.65, 0.75])
LIGHT = LIGHT / np.linalg.norm(LIGHT)
HALF = LIGHT + np.array([0.0, 0.0, 1.0])
HALF = HALF / np.linalg.norm(HALF)
BAYER = np.array([[0.0, 2.0], [3.0, 1.0]]) / 4.0 - 0.375


def hue_shift_pal(pal, amount=18):
    """Палитра со сдвигом оттенка: тени — к сине-фиолетовому, блики — к тёплому жёлтому (не дальше amount градусов);
    у серых оттенок добавляется чуть-чуть. Меняет список на месте, чтобы обновились все, кто на него ссылается."""
    n = len(pal)
    out = []
    for i, c in enumerate(pal):
        r, g, b = ((c >> 16) & 255) / 255, ((c >> 8) & 255) / 255, (c & 255) / 255
        h, s, v = colorsys.rgb_to_hsv(r, g, b)
        t = i / (n - 1) - 0.5
        target = 52 / 360 if t > 0 else 245 / 360
        k = min(1.0, abs(t) * 2) * amount / 360
        if s < 0.08:
            h, s = target, s + 0.03 * min(1.0, abs(t) * 2)
        else:
            d = ((target - h + 0.5) % 1) - 0.5
            h = (h + max(-k, min(k, d))) % 1
            s = min(1.0, s * (1.15 if t < 0 else 0.9))
        r, g, b = colorsys.hsv_to_rgb(h, s, v)
        out.append((int(round(r * 255)) << 16) | (int(round(g * 255)) << 8) | int(round(b * 255)))
    pal[:] = out
    return pal


def light(hm, strength=1.0, wrap=True):
    """Рассеянный свет и блик по нормалям карты высот hm (строки — y)."""
    if wrap:
        dx = np.roll(hm, 1, 1) - np.roll(hm, -1, 1)
        dy = np.roll(hm, 1, 0) - np.roll(hm, -1, 0)
    else:
        p = np.pad(hm, 1, mode="edge")
        dx = p[1:-1, :-2] - p[1:-1, 2:]
        dy = p[:-2, 1:-1] - p[2:, 1:-1]
    n = np.dstack([dx * strength, dy * strength, np.full(hm.shape, 2.0)])
    n /= np.linalg.norm(n, axis=2, keepdims=True)
    return np.clip(n @ LIGHT, 0, 1), np.clip(n @ HALF, 0, 1) ** 20


def bumps(rnd, w, h, count, rmin=0.8, rmax=2.0, amp=1.0, wrap=True, sign=None):
    """Рельеф из бугорков (и ямок, если sign не задан): гауссовы пятна, по краям тайла бесшовно (wrap)."""
    hm = np.zeros((h, w))
    ys, xs = np.mgrid[0:h, 0:w]
    for _ in range(count):
        cx, cy, r = rnd.uniform(0, w), rnd.uniform(0, h), rnd.uniform(rmin, rmax)
        a = rnd.uniform(0.5, 1.0) * amp * (sign if sign else rnd.choice((1, 1, -1)))
        ddx, ddy = xs - cx, ys - cy
        if wrap:
            ddx = (ddx + w / 2) % w - w / 2
            ddy = (ddy + h / 2) % h - h / 2
        hm += a * np.exp(-(ddx ** 2 + ddy ** 2) / (2 * r * r))
    return hm


def paint_lit(t, x0, y0, hm, albedo, pal, lo, hi, metal=0.0, amb=0.3, strength=1.0, wrap=True, dither=0.15, alpha=None,
              relief=0.6):
    """Освещённый рельеф в палитру: ровная поверхность ложится между lo и hi, склоны к свету — выше hi, от света — ниже lo.
    relief — затенение углублений: чем ниже точка рельефа, тем темнее (шов кладки, трещина коры), иначе плоское дно
    освещается так же, как плоский верх."""
    diff, spec = light(hm, strength, wrap)
    v = amb + (1 - amb) * diff
    span = float(np.ptp(hm)) or 1.0
    tone = lo - 0.5 + v * (hi - lo + 1) + albedo + metal * spec * 2.2 + relief * (hm - hm.mean()) / span * 2
    H, W = hm.shape
    for y in range(H):
        for x in range(W):
            if alpha is not None and alpha[y, x] <= 0:
                continue
            k = tone[y, x] + BAYER[y % 2, x % 2] * dither
            t.fput(x0 + x, y0 + y, pal[int(max(0, min(len(pal) - 1, round(k))))])


def rnd_field(rnd, w, h, amp):
    """Неровность цвета. П. 4.55 (чище текстуры): не «снег» по пикселю, а мелкие пятна — шум сглажен с соседями
    (с заворотом, бесшовно) и на четверть тише. Случайные числа берутся те же, рисунок текстур не сдвигается."""
    white = np.array([[rnd.random() for _ in range(w)] for _ in range(h)]) - 0.5
    soft = (white * 2 + np.roll(white, 1, 0) + np.roll(white, -1, 0) + np.roll(white, 1, 1) + np.roll(white, -1, 1)) / 6
    soft *= white.std() / max(1e-6, soft.std())
    return (white * 0.35 + soft * 0.65) * amp * 0.75


SCALE = 1  # разрешение текущей группы текстур: 1 — 16×16 (блоки мира, GUI), 2 — 32×32 (устройства, предметы, мобы)


class Tex:
    """Текстура в «единицах дизайна» (16 на блок) с настоящим разрешением ×k. Старые рисующие методы работают
    в единицах дизайна; рельеф, рамки, заклёпки и руны при k = 2 рисуются в полном разрешении (п. 4.42)."""

    def __init__(self, seed, w=16, h=16, k=None):
        self.k = SCALE if k is None else k
        self.w, self.h = w, h
        self.W, self.H = w * self.k, h * self.k
        self.img = Image.new("RGBA", (self.W, self.H), (0, 0, 0, 0))
        self.rnd = random.Random(seed)

    def fput(self, X, Y, c, a=255):
        X, Y = int(X), int(Y)
        if 0 <= X < self.W and 0 <= Y < self.H:
            self.img.putpixel((X, Y), rgba(c, a))

    def fget(self, X, Y):
        r, g, b, a = self.img.getpixel((X, Y))
        return (r << 16) | (g << 8) | b

    def put(self, x, y, c, a=255):
        k = self.k
        for dy in range(k):
            for dx in range(k):
                self.fput(x * k + dx, y * k + dy, c, a)

    def get(self, x, y):
        return self.fget(x * self.k, y * self.k)

    def noise(self, pal, lo, hi, x0=0, y0=0, x1=None, y1=None):
        """Мелкий освещённый рельеф вместо плоского шума; при k = 2 бугорков вчетверо больше и они мельче."""
        x1 = self.w if x1 is None else x1
        y1 = self.h if y1 is None else y1
        k = self.k
        w, h = (x1 - x0) * k, (y1 - y0) * k
        if w <= 0 or h <= 0:
            return
        full = w == self.W and h == self.H
        hm = bumps(self.rnd, w, h, max(2, int(w * h // 9 * 1.2)), 0.6 * k * 0.8, 1.5 * k * 0.8, 0.7, wrap=full)
        paint_lit(self, x0 * k, y0 * k, hm, rnd_field(self.rnd, w, h, 0.5), pal, lo, hi, wrap=full)

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1):
            for x in range(x0, x1):
                self.put(x, y, c)

    def frame(self, x0, y0, x1, y1, light, dark):
        """Рамка с фаской: верх и лево светлые, низ и право тёмные; при k = 2 — двойная, мягкая."""
        k = self.k
        X0, Y0, X1, Y1 = x0 * k, y0 * k, x1 * k, y1 * k
        for X in range(X0, X1):
            self.fput(X, Y0, light)
            self.fput(X, Y1 - 1, dark)
        for Y in range(Y0, Y1):
            self.fput(X0, Y, light)
            self.fput(X1 - 1, Y, dark)
        if k > 1:
            for X in range(X0 + 1, X1 - 1):
                self.fput(X, Y0 + 1, mix(self.fget(X, Y0 + 1), light, 0.45))
                self.fput(X, Y1 - 2, mix(self.fget(X, Y1 - 2), dark, 0.45))
            for Y in range(Y0 + 1, Y1 - 1):
                self.fput(X0 + 1, Y, mix(self.fget(X0 + 1, Y), light, 0.45))
                self.fput(X1 - 2, Y, mix(self.fget(X1 - 2, Y), dark, 0.45))

    def rivet(self, x, y, pal):
        if self.k == 1:
            self.put(x, y, pal[-1])
            self.put(x + 1, y + 1, pal[1])
            self.put(x + 1, y, pal[3])
            self.put(x, y + 1, pal[2])
            return
        X, Y = x * self.k, y * self.k
        dome = ((5, 4, 3), (4, 3, 2), (3, 2, 1))
        for dy in range(3):
            for dx in range(3):
                self.fput(X + dx, Y + dy, pal[min(len(pal) - 1, dome[dy][dx])])
        for d in range(1, 4):
            self.fput(X + 3, Y + d, mix(self.fget(X + 3, Y + d) if X + 3 < self.W and Y + d < self.H else 0, pal[0], 0.6))
            self.fput(X + d, Y + 3, mix(self.fget(X + d, Y + 3) if X + d < self.W and Y + 3 < self.H else 0, pal[0], 0.6))

    def pattern(self, x0, y0, rows, colors):
        """Узор из символов; при k = 2 светлые штрихи с тиснением (блик сверху слева, тень снизу справа)."""
        k = self.k
        for dy, row in enumerate(rows):
            for dx, ch in enumerate(row):
                if ch not in colors:
                    continue
                c = colors[ch]
                if k == 1:
                    self.put(x0 + dx, y0 + dy, c)
                    continue
                lum = 0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255)
                X, Y = (x0 + dx) * k, (y0 + dy) * k
                for sy in range(k):
                    for sx in range(k):
                        cc = c
                        if lum > 60:
                            if sx == 0 and sy == 0:
                                cc = mix(c, 0xFFFFFF, 0.3)
                            elif sx == k - 1 and sy == k - 1:
                                cc = mix(c, 0x000000, 0.25)
                        self.fput(X + sx, Y + sy, cc)

    def save(self, name):
        out = RES / "textures" / (name + ".png")
        out.parent.mkdir(parents=True, exist_ok=True)
        self.img.save(out)
        OWNED.append(name)


# ---------- Общие материалы ----------

def brass(seed, name=None):
    """Латунь: шлифовка (каждая строка пикселей чуть своей высоты), раковины, пятна патины, металлический блик."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    hm = np.zeros((N, N))
    for y in range(N):
        hm[y, :] += r.uniform(-0.18, 0.18)
    hm += bumps(r, N, N, 4 * K * K, 0.7 * K, 1.2 * K, 0.8, sign=-1)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.2), BRASS, 2, 3, metal=1.2, strength=1.8, relief=0.4)
    for _ in range(4 * K):
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, mix(t.fget(x, y), 0x4A6A4A, 0.4))
        t.fput((x + 1) % N, y, mix(t.fget((x + 1) % N, y), 0x4A6A4A, 0.25))
    if name:
        t.save(name)
    return t


def dark_planks(seed, name=None, vertical=False):
    """Тёмное дерево: четыре выпуклые доски с утопленным швом, волнистое волокно, торцы, сучок, шляпки гвоздей."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    B = 4 * K
    hm = np.zeros((N, N))
    albedo = rnd_field(r, N, N, 0.25)
    profile = [0.6, 0.9, 0.7, -0.9] if K == 1 else [0.5, 0.8, 0.95, 0.9, 0.8, 0.6, 0.3, -0.9]
    knot_board = r.randrange(4)
    nails, knot = [], None
    for board in range(4):
        base, phase, cut = r.choice((-0.4, 0.0, 0.3)), r.random() * 6, r.randrange(3 * K, 13 * K)
        for a in range(N):
            for b in range(B):
                y, x = (a, board * B + b) if vertical else (board * B + b, a)
                hm[y, x] = profile[b] - (0.9 if abs(a - cut) < K and b < B - 1 else 0)
                albedo[y, x] += base - (0.9 if math.sin(a * 0.55 / K + phase + b * 1.7 / K) > 0.72 else 0)
        for a in (cut - 2 * K, cut + K + 1):
            if 0 <= a < N - 1:
                nails.append((board * B + K, a) if vertical else (a, board * B + K))
        if board == knot_board:
            k = r.randrange(3 * K, 13 * K)
            knot = (board * B + B // 2 - 1, k) if vertical else (k, board * B + B // 2 - 1)
    for (x, y) in nails:
        hm[y, x] += 0.8
    if knot:
        x, y = knot
        for dy in range(-K, K + 1):
            for dx in range(-K, K + 1):
                d = math.hypot(dx, dy)
                if d <= K + 0.5:
                    albedo[(y + dy) % N, (x + dx) % N] -= 1.4 if d < K * 0.6 else 0.6
                    hm[(y + dy) % N, (x + dx) % N] -= 0.4
    paint_lit(t, 0, 0, hm, albedo, WOOD, 2, 3, strength=1.4)
    for (x, y) in nails:
        t.fput(x, y, 0xB4B4BE)
        if K > 1:
            t.fput(x + 1, y, 0x8A8A94)
            t.fput(x, y + 1, 0x6A6A74)
            t.fput(x + 1, y + 1, 0x3A3A40)
    if name:
        t.save(name)
    return t


def iron(seed, lo=2, hi=3):
    """Чугун: кованые вмятины со светом на дальнем краю, светлые царапины, металлический блик."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    hm = bumps(r, N, N, 11 * K * K, 0.9 * K, 1.7 * K, 0.9, sign=-1) + rnd_field(r, N, N, 0.08)
    albedo = rnd_field(r, N, N, 0.25)
    for _ in range(3 * K):
        x, y = r.randrange(N), r.randrange(N)
        for i in range(3 * K):
            albedo[(y + i // 2) % N, (x + i) % N] += 1.3
    paint_lit(t, 0, 0, hm, albedo, IRON, lo, hi, metal=0.6, strength=1.6)
    return t


def crystal(seed, pal, name):
    """Кристалл: в каждой полосе — ребро посередине и две грани (свет и тень), перелом граней наискосок,
    светлее к вершине, сильные блики."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    S = 4 * K
    hm = np.zeros((N, N))
    albedo = rnd_field(r, N, N, 0.15)
    for x in range(N):
        s = x // S
        for y in range(N):
            hm[y, x] = -abs(x - (s * S + (S - 1) / 2)) * 0.9 / K + (0.45 if (y // K + s * 5) % 8 < 4 else 0)
            albedo[y, x] += (N - 1 - y) / (N - 1) * 1.2 - 0.6
    paint_lit(t, 0, 0, hm, albedo, pal, 2, 3, metal=1.4, strength=1.3)
    for (x, y) in ((1, 2), (5, 6), (9, 1), (13, 9)):
        t.fput(x * K, y * K, pal[5])
        if K > 1:
            t.fput(x * K + 1, y * K, pal[4])
            t.fput(x * K, y * K + 1, pal[4])
    t.save(name)
    return t


# ---------- Модели ----------

class Model:
    def __init__(self, textures, parent="minecraft:block/block", render_type=None, ao=True):
        self.data = {"parent": parent}
        if render_type:
            self.data["render_type"] = render_type
        if not ao:
            self.data["ambientocclusion"] = False
        self.data["textures"] = dict(textures)
        self.elements = []
        self.fx = []  # движущиеся детали (п. 4.53): искры, кольца, вращающиеся кристаллы — для fx/<модель>.json

    def box(self, frm, to, tex, faces=("north", "south", "east", "west", "up", "down"), cull=None, tint=None,
            rot=None, uv=None, shade=True, rescale=False):
        """Кубоид. tex — переменная текстуры или {грань: переменная}; uv — {грань: [u0, v0, u1, v1]}."""
        el = {"from": [round(v, 3) for v in frm], "to": [round(v, 3) for v in to]}
        if rot:
            axis, angle, origin = rot
            el["rotation"] = {"origin": list(origin), "axis": axis, "angle": angle}
            if rescale:
                el["rotation"]["rescale"] = True
        if not shade:
            el["shade"] = False
        fs = {}
        for f in faces:
            t = tex[f] if isinstance(tex, dict) else tex
            if t is None:
                continue
            face = {"texture": "#" + t, "uv": uv[f] if uv and f in uv else auto_uv(f, frm, to)}
            if cull and f in cull:
                face["cullface"] = f
            if tint is not None:
                face["tintindex"] = tint
            fs[f] = face
        el["faces"] = fs
        self.elements.append(el)
        return self

    def write(self, name):
        # Парящие искры и кольца (arcane_motes, arcane_ring) у устройств с анимацией (п. 4.53) рисует DeviceFx —
        # движущимися; в модели их нет, иначе рядом висели бы неподвижные копии. Их места — в FX_SPOTS.
        animated = any(name == n or name.startswith(n + "_") for n in FX_ANIMATED)
        if animated:
            FX_SPOTS[name] = [(e["from"], e["to"], e["_fx"]) for e in self.elements if "_fx" in e]
            if self.fx and name in FX_ANIMATED:  # варианты (уровни котла, «полный» тотем) — с теми же деталями
                out = RES / "fx" / f"{name}.json"
                out.parent.mkdir(parents=True, exist_ok=True)
                out.write_text(json.dumps({"_comment": "Движущиеся детали модели (п. 4.53): пишет tools/GenArt.py, "
                                           "рисует arcanum.client.DeviceFx. Координаты — пиксели модели.",
                                           "fx": self.fx}, indent=1, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
        self.elements = [e for e in self.elements if not (animated and "_fx" in e)]
        for e in self.elements:
            e.pop("_fx", None)
        self.data["elements"] = self.elements
        out = model_out("block", name)
        out.write_text(json.dumps(self.data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


SIDES = ("north", "south", "east", "west")


def model_out(sub, name):
    """Куда писать JSON-модель: в assets — или, если модель запекает Blender (tools/blender/models.txt, п. 4.45),
    исходником в tools/blender/src/<sub>/ — оттуда её берёт tools/blender/voxel.py."""
    if name in BLENDER_MODELS or (sub == "item" and name.startswith("staff3d_") and "staff3d" in BLENDER_MODELS):
        out = pathlib.Path("tools/blender/src") / sub / f"{name}.json"
        out.parent.mkdir(parents=True, exist_ok=True)
        return out
    return RES / "models" / sub / f"{name}.json"

# Модели из Blender (tools/blender/models.txt): JSON с загрузчиком neoforge:obj, GenArt их не перезаписывает.
BLENDER_MODELS = {line.strip() for line in pathlib.Path("tools/blender/models.txt").read_text(encoding="utf-8").splitlines()
                  if line.strip() and not line.startswith("#")} if pathlib.Path("tools/blender/models.txt").exists() else set()


def auto_uv(face, frm, to):
    """UV по положению, как считает игра, но сдвинутый внутрь 0…16: деталь, вылезающая за блок, иначе берёт
    пиксели соседнего спрайта атласа."""
    x0, y0, z0 = frm
    x1, y1, z1 = to
    u0, v0, u1, v1 = {
        "down": (x0, 16 - z1, x1, 16 - z0),
        "up": (x0, z0, x1, z1),
        "north": (16 - x1, 16 - y1, 16 - x0, 16 - y0),
        "south": (x0, 16 - y1, x1, 16 - y0),
        "west": (z0, 16 - y1, z1, 16 - y0),
        "east": (16 - z1, 16 - y1, 16 - z0, 16 - y0),
    }[face]

    def fit(a, b):
        if b - a > 16:
            return 0, 16
        if a < 0:
            return 0, b - a
        if b > 16:
            return a - (b - 16), 16
        return a, b

    u0, u1 = fit(u0, u1)
    v0, v1 = fit(v0, v1)
    return [round(u0, 3), round(v0, 3), round(u1, 3), round(v1, 3)]


def ring(m, x0, y0, z0, x1, y1, z1, tex, out=0.25):
    """Латунное кольцо вокруг колонны: только боковые грани, чуть шире колонны (без z-fighting)."""
    m.box((x0 - out, y0, z0 - out), (x1 + out, y1, z1 + out), tex, faces=SIDES + ("up", "down"))


# ---------- Партия 1: тигель, рунический верстак, ауральная стойка, алтарь, стол исследователя ----------

# ---------- Круглые сосуды (п. 4.106): тела вращения из повёрнутых плит ----------
# Модели устройств запекаются в OBJ (voxel.py), поэтому брусок можно повернуть на любой угол вокруг вертикали:
# n плит на ярус дают настоящий круг, ярусы с разным радиусом — пузатый профиль.

def radial(m, ang, frm, to, tex, faces=("north", "south", "east", "west", "up", "down"), c=(8, 8), **kw):
    """Брусок, заданный вдоль +x от центра c (x — расстояние от оси), повёрнутый вокруг вертикали через центр
    на ang градусов: 0 — восток, 90 — север, 180 — запад, 270 — юг."""
    m.box(frm, to, tex, faces=faces, rot=("y", round(ang, 3), (c[0], frm[1], c[1])), **kw)


def lathe(m, tiers, n=16, c=(8, 8), phase=0.0):
    """Тело вращения: tiers — [(y0, y1, r_out, r_in, наружу, внутрь, верх, низ)], текстуры могут быть None.
    Плита яруса — от r_in до r_out, наружная грань east, внутренняя west. Верх и низ у соседних плит поочерёдно
    выше на 0,02: перекрытия плит у внутренней кромки не мерцают. Уступ к более узкому соседу (сверху или снизу)
    закрывается гранью наружной текстуры сам — иначе в щель видно насквозь и корпус читается стопкой колец."""
    for i, (y0, y1, ro, ri, out, inn, top, bot) in enumerate(tiers):
        hw = ro * math.tan(math.pi / n) + 0.03
        if not top and i + 1 < len(tiers) and tiers[i + 1][0] <= y1 + 0.01 and tiers[i + 1][2] < ro - 0.05:
            top = out
        if not bot and i > 0 and tiers[i - 1][1] >= y0 - 0.01 and tiers[i - 1][2] < ro - 0.05:
            bot = out
        for k in range(n):
            odd = 0.02 * (k % 2)
            faces = ("east",) + (("west",) if inn else ()) + (("up",) if top else ()) + (("down",) if bot else ())
            tex = {"east": out, "west": inn, "up": top, "down": bot}
            radial(m, phase + k * 360 / n, (c[0] + ri, y0 - odd, c[1] - hw), (c[0] + ro, y1 + odd, c[1] + hw), tex,
                   faces=faces, c=c)


def disc(m, y0, y1, r, tex, faces=("up",), c=(8, 8), tint=None):
    """Круглая пластина без перекрытий (жидкость, дно): средний крест и четыре угла восьмиугольника радиуса r."""
    a, b = r * 0.42, r * 0.78   # полуширина плеча креста, вынос углов
    cx, cz = c
    m.box((cx - a, y0, cz - r), (cx + a, y1, cz + r), tex, faces=faces, tint=tint)
    m.box((cx - r, y0, cz - a), (cx - a, y1, cz + a), tex, faces=faces, tint=tint)
    m.box((cx + a, y0, cz - a), (cx + r, y1, cz + a), tex, faces=faces, tint=tint)
    for sx in (-1, 1):
        for sz in (-1, 1):
            x0, x1 = sorted((cx + sx * a, cx + sx * b))
            z0, z1 = sorted((cz + sz * a, cz + sz * b))
            m.box((x0, y0, z0), (x1, y1, z1), tex, faces=faces, tint=tint)


def hoop(m, x, cy, cz, rad, th, tex, n=10, axis="x"):
    """Кольцо в вертикальной плоскости (ручка): n звеньев вокруг оси axis через (x, cy, cz)."""
    seg = 2 * rad * math.tan(math.pi / n) + 0.05
    for k in range(n):
        ang = k * 360 / n
        if axis == "x":
            m.box((x - th / 2, cy + rad - th / 2, cz - seg / 2), (x + th / 2, cy + rad + th / 2, cz + seg / 2), tex,
                  rot=("x", round(ang, 3), (x, cy, cz)))
        else:
            m.box((x - seg / 2, cy + rad - th / 2, cz - th / 2), (x + seg / 2, cy + rad + th / 2, cz + th / 2), tex,
                  rot=("z", round(ang, 3), (x, cy, cz)))


def radius_at(tiers, y):
    """Внутренний радиус сосуда на высоте y (для уровня жидкости)."""
    for (y0, y1, ro, ri, *_rest) in tiers:
        if y0 <= y <= y1:
            return ri
    return tiers[-1][3]


def crucible():
    t = iron(11, 2, 3)
    for x in range(1, 16, 4):
        t.rivet(x, 2, IRON)
        t.rivet(x, 11, IRON)
    t.put(7, 6, RUNE[3])
    t.save("block/crucible_side")
    iron(12, 1, 2).save("block/crucible_inner")
    brass(13, "block/crucible_brass")

    # Профиль котла (п. 4.106): круглое дно, пузо, латунный пояс с огоньками, сужение горла, загнутый венец.
    S, I, B = "side", "inside", "brass"
    tiers = [(3.4, 4.2, 4.2, 2.9, S, None, None, S), (4.2, 5.0, 5.3, 4.1, S, I, None, S), (5.0, 5.9, 6.2, 5.1, S, I, None, S),
             (5.9, 6.9, 6.9, 5.9, S, I, None, S), (6.9, 8.1, 7.35, 6.4, S, I, None, None),
             (8.1, 9.5, 7.75, 6.6, B, I, B, B), (9.5, 10.6, 7.35, 6.4, S, I, None, None),
             (10.6, 11.6, 6.85, 5.9, S, I, None, None), (11.6, 12.5, 6.2, 5.3, S, I, None, None),
             (12.5, 13.3, 5.7, 4.9, S, I, None, None), (13.3, 14.0, 6.3, 4.9, B, I, None, B),
             (14.0, 14.8, 7.1, 5.1, B, I, B, B), (14.8, 15.2, 6.6, 5.5, B, I, B, None)]

    def build(name, level):
        m = Model({"particle": "arcanum:block/crucible_side", "side": "arcanum:block/crucible_side",
                   "inside": "arcanum:block/crucible_inner", "brass": "arcanum:block/crucible_brass",
                   "content": "minecraft:block/water_still"})
        lathe(m, tiers)
        disc(m, 3.4, 4.25, 3.1, "inside", faces=("up", "down"))          # дно полости и низ котла
        # Латунные заклёпки по пузу (два ряда, вразбежку) и огоньки-кабошоны на поясе.
        for k in range(16):
            a = k * 22.5 + 11.25
            y = 7.2 if k % 2 == 0 else 10.0
            r = 7.35 if k % 2 == 0 else 7.35
            radial(m, a, (8 + r - 0.05, y, 7.65), (8 + r + 0.3, y + 0.7, 8.35), B, faces=("east", "up", "down", "north", "south"))
        for k in range(8):  # камни в латунных оправах (голый светящийся брусок читался белым окошком)
            radial(m, k * 45 + 22.5, (8 + 7.7, 8.35, 7.4), (8 + 7.95, 9.25, 8.6), B, faces=("east", "up", "down", "north", "south"))
            glow_box(m, (8 + 7.95, 8.6, 7.7), (8 + 8.15, 9.0, 8.3), arcane_key(m, "violet"),
                     rot=("y", k * 45 + 22.5, (8, 8.6, 8)), faces=("east", "up", "down", "north", "south"))
        # Лапы-когти по диагоналям: бедро от днища, латунное колено, голень, когтистая ступня.
        for ang in (45, 135, 225, 315):
            radial(m, ang, (8 + 3.6, 3.0, 7.1), (8 + 5.4, 5.2, 8.9), S, faces=("east", "north", "south", "down", "up"))
            radial(m, ang, (8 + 5.0, 2.2, 6.95), (8 + 6.6, 3.6, 9.05), B)
            radial(m, ang, (8 + 5.5, 0.9, 7.2), (8 + 6.7, 2.3, 8.8), S, faces=("east", "west", "north", "south"))
            radial(m, ang, (8 + 4.9, 0.0, 6.6), (8 + 7.4, 1.0, 9.4), B)
            for dz in (-1.0, 0.0, 1.0):  # три когтя вперёд
                radial(m, ang, (8 + 7.4, 0.0, 7.7 + dz), (8 + 8.3, 0.55, 8.3 + dz), B, faces=("east", "up", "north", "south"))
        # Ушки на востоке и западе и кольца-ручки в плоскости стенки.
        for ang, x in ((0, 8 + 7.9), (180, 8 - 7.9)):
            radial(m, ang, (8 + 6.6, 10.9, 7.2), (8 + 7.9, 12.1, 8.8), B)
            hoop(m, x, 10.2, 8, 1.55, 0.55, B)
        # Носик на север: желобок из дна и двух бортиков, выходит из венца.
        radial(m, 90, (8 + 6.6, 14.0, 6.6), (8 + 9.0, 14.45, 9.4), B)
        radial(m, 90, (8 + 6.6, 14.45, 6.6), (8 + 8.8, 15.2, 7.1), B)
        radial(m, 90, (8 + 6.6, 14.45, 8.9), (8 + 8.8, 15.2, 9.4), B)
        if level:
            h = {1: 8, 2: 10.5, 3: 13.5}[level]
            r = radius_at(tiers, h) + 0.35
            disc(m, h - 0.1, h, r, "content", tint=0)
        arcane_motes(m, "violet", 3, above=0.8)
        m.write(name)

    build("crucible", 0)
    build("crucible_level1", 1)
    build("crucible_level2", 2)
    build("crucible_full", 3)


def runic_workbench():
    dark_planks(21, "block/dark_planks")
    dark_planks(22, "block/dark_planks_vertical", vertical=True)
    # Коврик с рунным кругом на всю столешницу (32 единицы): левая и правая половины — две текстуры.
    leather = [0x2A1418, 0x3A1C20, 0x4A2428, 0x5C2E30, 0x6E3A3A, 0x804646]
    hue_shift_pal(leather)
    halves = []
    for half in (0, 1):
        t = dark_planks(23 + half)
        t.frame(0, 0, 16, 16, BRASS[4], BRASS[2])
        x0, x1 = (3, 16) if half == 0 else (0, 13)
        t.noise(leather, 1, 2, x0, 3, x1, 13)
        for i in range(x0, x1, 2):
            t.put(i, 3, 0xB89A7A)
            t.put(i, 12, 0xB89A7A)
        t.put(3 if half == 0 else 12, 3, BRASS[5])
        halves.append(t)
    # рунный круг посередине стыка: центр в x = 16 общей столешницы
    for y in range(16):
        for gx in range(32):
            d = math.hypot(gx + 0.5 - 16, y + 0.5 - 8)
            if 4.3 < d < 5.1 or 2.2 < d < 2.7 or (d < 4.3 and abs(abs(gx + 0.5 - 16) - abs(y + 0.5 - 8)) < 0.5 and d > 2.7):
                halves[gx // 16].put(gx % 16, y, RUNE[2] if d > 2.7 else RUNE[3])
    halves[0].frame(0, 0, 16, 16, BRASS[4], BRASS[2])
    halves[1].frame(0, 0, 16, 16, BRASS[4], BRASS[2])
    halves[0].save("block/runic_workbench_top")
    halves[1].save("block/runic_workbench_top_right")
    t = dark_planks(25)
    for x in range(16):
        t.put(x, 1, BRASS[4])
        t.put(x, 4, BRASS[2])
    t.save("block/runic_workbench_side")
    tex = {"particle": "arcanum:block/dark_planks", "wood": "arcanum:block/runic_workbench_side",
           "leg": "arcanum:block/dark_planks_vertical", "brass": "arcanum:block/crucible_brass",
           "parchment": "arcanum:block/parchment", "ink": "arcanum:block/inkwell", "rune": "arcanum:block/steadfast_masonry_rune",
           "iron": "arcanum:block/focus_forge_side", "crystal": "arcanum:block/aural_crystal", "planks": "arcanum:block/dark_planks"}
    main = Model(dict(tex, top="arcanum:block/runic_workbench_top"))
    table_frame(main, False, 11, 15, 3, "top")
    main.box((2, 3, 2), (16, 4, 14), "planks")
    main.box((1, 15, 14), (15, 16, 15.5), "planks")
    for i, x in enumerate((2.5, 4.5, 6.5, 8.5, 10.5)):
        main.box((x, 15.5, 14.4), (x + 0.6, 18 + (i % 2), 15), "iron" if i % 2 else "brass")
    main.box((3, 15, 3), (5.5, 16, 5.5), "rune")
    main.box((6.5, 15, 4), (7.5, 16.75, 5), "crystal", rot=("y", 45, (7, 15, 4.5)))
    # Стойка с инструментами (п. 4.47): столб, перекладина, молот и клещи на крючьях, амулеты на цепочках.
    main.box((0.5, 15, 14.5), (1.75, 25, 15.75), "leg")
    main.box((0.5, 24, 14.75), (16, 25, 15.5), "wood")
    main.box((4.75, 20.5, 14.9), (5.25, 24, 15.35), "iron")
    main.box((3.5, 19, 14.6), (6.5, 20.75, 15.6), "iron")
    main.box((9, 20, 14.9), (9.5, 24, 15.35), "iron")
    main.box((10.5, 20, 14.9), (11, 24, 15.35), "iron")
    main.box((8.75, 19, 14.75), (11.25, 20, 15.5), "iron")
    main.box((13, 22, 15), (13.25, 24, 15.25), "iron")
    glow_box(main, (12.5, 20.5, 14.75), (13.75, 22, 15.5), arcane_key(main, "rune_cyan"), full_uv=True)
    glow_box(main, (14.5, 17.5, 7.0), (16, 19, 8.5), arcane_key(main, "rune_cyan"), rot=("y", 45, (15.25, 18.25, 7.75)), full_uv=True)
    fx_spin(main)
    arcane_motes(main, "cyan", 2, above=1.5)
    main.write("runic_workbench")
    side = Model(dict(tex, top="arcanum:block/runic_workbench_top_right"))
    table_frame(side, True, 11, 15, 3, "top")
    side.box((0, 3, 2), (14, 4, 14), "planks")
    side.box((10.5, 15, 0.5), (15, 16, 4), "iron")
    side.box((11, 16, 0.5), (12, 18, 4), "iron")
    side.box((13.5, 16, 0.5), (14.5, 18, 4), "iron")
    side.box((12, 16.8, -1.2), (14, 17.3, 0.5), "brass")
    side.box((11.5, 16.6, -1.6), (14.5, 17.5, -1.2), "brass")
    side.box((2, 15, 3), (7, 15.6, 3.6), "planks")
    side.box((6, 15, 2.4), (8, 16.2, 4.2), "iron")
    side.box((2.5, 15, 9), (9.5, 15.25, 13.5), "parchment", faces=("up", "north", "south", "east", "west"), uv={"up": [1, 1, 8, 5.5]})
    side.box((2.5, 15, 8.5), (9.5, 16, 9.5), "parchment", uv={"north": [0, 0, 7, 1], "up": [0, 6, 7, 7]})
    side.box((11, 15, 10), (13.5, 16.8, 12.5), "ink")
    side.box((12, 16.3, 11), (12.5, 21.5, 11.5), "parchment", rot=("z", 22.5, (12.25, 16.8, 11.25)),
             uv={"north": [14, 0, 15, 6], "south": [14, 0, 15, 6], "east": [14, 0, 15, 6], "west": [14, 0, 15, 6]})
    side.box((14.25, 15, 14.5), (15.5, 25, 15.75), "leg")
    side.box((0, 24, 14.75), (15.5, 25, 15.5), "wood")
    side.box((3, 21.5, 15), (3.25, 24, 15.25), "iron")
    glow_box(side, (2.5, 20, 14.75), (3.75, 21.5, 15.5), arcane_key(side, "rune_violet"), full_uv=True)
    side.box((7, 21, 15), (7.25, 24, 15.25), "iron")
    side.box((6, 17.5, 14.5), (8.25, 21, 15.75), "rune")
    side.write("runic_workbench_side")
    wide_item("runic_workbench", main, side, WIDE_DISPLAY)


def round_prism(m, cx, cz, r, y0, y1, tex, faces=SIDES + ("up", "down"), cull=None):
    """Непрозрачная «круглая» призма: три перекрывающихся куба дают ступенчатый круг (как пиксельная окружность)."""
    for a, b in ((r, r * 0.55), (r * 0.85, r * 0.85), (r * 0.55, r)):
        m.box((cx - a, y0, cz - b), (cx + a, y1, cz + b), tex, faces=faces, cull=cull)


def pot_tier(m, y0, y1, arm, corner, side, inner, top=None, down=False, c=8, hole=4):
    """Ярус полого «круглого» сосуда вокруг квадратной полости c±hole: четыре стенки-плеча до arm от центра
    и четыре угла до corner; наружу — side, в полость — inner, сверху — top (если задан)."""
    lo, hi = c - hole, c + hole
    w = 5  # полуширина плеча
    up = ("up",) if top else ()
    dn = ("down",) if down else ()
    tex = lambda out_face: {f: (inner if f == out_face else top if f == "up" else side) for f in SIDES + ("up", "down")}
    m.box((c - w, y0, c - arm), (c + w, y1, lo), tex("south"), faces=("north", "south", "east", "west") + up + dn)
    m.box((c - w, y0, hi), (c + w, y1, c + arm), tex("north"), faces=("north", "south", "east", "west") + up + dn)
    m.box((c - arm, y0, lo), (lo, y1, hi), tex("east"), faces=("west", "east", "north", "south") + up + dn)
    m.box((hi, y0, lo), (c + arm, y1, hi), tex("west"), faces=("west", "east", "north", "south") + up + dn)
    for sx in (-1, 1):
        for sz in (-1, 1):
            x0, x1 = sorted((c + sx * corner, c + sx * w))
            z0, z1 = sorted((c + sz * corner, c + sz * w))
            m.box((x0, y0, z0), (x1, y1, z1), {f: (top if f == "up" else side) for f in SIDES + ("up", "down")},
                  faces=SIDES + up + dn)


def glass_cross(m, cx, cz, r, rc, y0, y1, tex, up=True, down=True, tint=None):
    """Стеклянное тело «крестом» строго по сетке: центр и четыре плеча, без перекрытий — внутри прозрачного стекла
    не видно лишних граней. r — до края плеча, rc — полуширина плеча."""
    yf = (("up",) if up else ()) + (("down",) if down else ())
    if yf:  # у куба без граней модель не грузится
        m.box((cx - rc, y0, cz - rc), (cx + rc, y1, cz + rc), tex, faces=yf, tint=tint)
    m.box((cx - rc, y0, cz - r), (cx + rc, y1, cz - rc), tex, faces=("north", "east", "west") + yf, tint=tint)
    m.box((cx - rc, y0, cz + rc), (cx + rc, y1, cz + r), tex, faces=("south", "east", "west") + yf, tint=tint)
    m.box((cx - r, y0, cz - rc), (cx - rc, y1, cz + rc), tex, faces=("west", "north", "south") + yf, tint=tint)
    m.box((cx + rc, y0, cz - rc), (cx + r, y1, cz + rc), tex, faces=("east", "north", "south") + yf, tint=tint)


def wide_item(name, main, side, display):
    """Модель предмета стола в два блока: элементы обеих половин, вторая сдвинута на блок вправо."""
    # Обе половины рядом и по центру (−8…24): модель не может выходить за −16…32.
    els = []
    for e, dx in [(e, -8) for e in main.elements] + [(e, 8) for e in side.elements]:
        e = json.loads(json.dumps(e))
        e["from"][0] += dx
        e["to"][0] += dx
        if "rotation" in e:
            e["rotation"]["origin"][0] += dx
        els.append(e)
    textures = dict(main.data["textures"])
    rename = {}
    for k, v in side.data["textures"].items():
        if k in textures and textures[k] != v:
            rename[k] = k + "_r"
            textures[k + "_r"] = v
        else:
            textures.setdefault(k, v)
    for e in els[len(main.elements):]:
        for f in e["faces"].values():
            key = f["texture"][1:]
            if key in rename:
                f["texture"] = "#" + rename[key]
    data = {"parent": "minecraft:block/block", "textures": textures, "elements": els, "display": display}
    model_out("item", name).write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")


WIDE_DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, -0.5, 0], "scale": [0.4, 0.4, 0.4]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.2, 0.2, 0.2]},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.35, 0.35, 0.35]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.25, 0.25, 0.25]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.25, 0.25, 0.25]},
}


def table_frame(m, side, top_y0, top_y1, leg, top_tex):
    """Столешница половины и ножки на её внешнем краю (у главной — слева, у второй — справа)."""
    faces = tuple(f for f in SIDES + ("up", "down") if f != ("west" if side else "east"))
    m.box((0, top_y0, 0), (16, top_y1, 16), {f: (top_tex if f == "up" else "wood") for f in SIDES + ("up", "down")},
          faces=faces, cull=("north", "south"))
    lx = 13 - (0 if leg == 2 else 1) if side else 1
    for z in (1, 16 - 1 - leg):
        # п. 4.106: точёная ножка — латунная пята, валик, перехват, долгий ствол, латунное кольцо под столешницей
        r, c = leg / 2, (lx + leg / 2, z + leg / 2)
        lathe(m, [(0.0, 1.2, r + 0.35, 0.0, "brass", None, "brass", "brass"),
                  (1.2, 2.0, r * 0.72, 0.0, "leg", None, None, None), (2.0, 5.0, r * 1.02, 0.0, "leg", None, None, None),
                  (5.0, 5.9, r * 0.66, 0.0, "leg", None, None, None), (5.9, top_y0 - 2.4, r * 0.86, 0.0, "leg", None, None, None),
                  (top_y0 - 2.4, top_y0 - 1.6, r * 1.1, 0.0, "brass", None, "brass", "brass"),
                  (top_y0 - 1.6, top_y0, r * 0.95, 0.0, "leg", None, None, None)], n=8, c=c)
    m.box((lx, 3, 1 + leg), (lx + leg, 4, 15 - leg), "leg")
    m.box((0 if side else lx + leg, 3, 13), (lx if side else 16, 4, 14), "leg")
    for z in (-0.25, 13.75):
        x = 13.75 if side else -0.25
        m.box((x, top_y1 - 0.75, z), (x + 2.5, top_y1 + 0.25, z + 2.5), "brass", faces=SIDES + ("up",))


def parchment_and_ink():
    t = Tex(31)
    t.noise(PARCH, 3, 4)
    for y in (2, 4, 6, 8, 10, 12):
        for x in range(2, 14):
            if t.rnd.random() < 0.7:
                t.put(x, y, 0x3B2F20)
    for y in range(16):
        t.put(14, y, PARCH[5])
        t.put(15, y, PARCH[2])
    t.save("block/parchment")
    t = Tex(32)
    t.noise([0x101018, 0x1A1A2A, 0x242438], 0, 2)
    t.frame(0, 0, 16, 16, 0x3A3A54, 0x0A0A10)
    t.save("block/inkwell")


def aural_stand():
    t = Tex(41)
    t.noise(STONE, 2, 3)
    t.frame(0, 0, 16, 16, STONE[4], STONE[1])
    for _ in range(6):
        t.put(t.rnd.randrange(1, 15), t.rnd.randrange(1, 15), STONE[1])
    t.save("block/dark_stone")
    crystal(42, CRYSTAL, "block/aural_crystal")
    m = Model({"particle": "arcanum:block/dark_stone", "stone": "arcanum:block/dark_stone",
               "brass": "arcanum:block/crucible_brass", "wood": "arcanum:block/dark_planks_vertical",
               "crystal": "arcanum:block/aural_crystal"})
    # Силуэт (п. 4.106): круглое каменное основание ступенями, точёная деревянная стойка с латунными кольцами и
    # спиралью латунной проволоки, латунная чаша-колыбель с кристальной подушкой, четыре кристалла-зубца наружу.
    lathe(m, [(0.0, 1.0, 6.6, 4.6, "stone", None, "stone", "stone"), (1.0, 2.0, 5.7, 3.8, "stone", None, "stone", None),
              (2.0, 2.8, 4.5, 2.6, "stone", None, "stone", None)])
    disc(m, 0.0, 2.8, 4.8, "stone", faces=("up", "down"))
    for (sx, sz) in ((-1, -1), (1, -1), (-1, 1), (1, 1)):   # латунные башмаки по диагоналям
        ang = math.degrees(math.atan2(-sz, sx))
        radial(m, ang, (8 + 5.2, 0.0, 7.0), (8 + 7.2, 1.6, 9.0), "brass")
    lathe(m, [(2.8, 12.4, 1.75, 0.0, "wood", None, None, None), (2.8, 3.6, 2.3, 0.0, "wood", None, "wood", None),
              (3.6, 4.2, 2.25, 1.2, "brass", None, "brass", "brass"), (7.6, 8.2, 2.25, 1.2, "brass", None, "brass", "brass"),
              (11.4, 12.0, 2.25, 1.2, "brass", None, "brass", "brass")], n=12)
    for k in range(22):   # спираль латунной проволоки вокруг стойки
        a, y = k * 38.0, 4.5 + k * 0.31
        radial(m, a, (8 + 1.7, y, 7.75), (8 + 2.05, y + 0.42, 8.25), "brass", faces=("east", "up", "down", "north", "south"))
    lathe(m, [(12.4, 13.0, 3.1, 0.0, "brass", None, None, "brass"), (13.0, 13.9, 4.7, 3.7, "brass", "brass", "brass", "brass")])
    disc(m, 13.0, 13.55, 3.9, "crystal", faces=("up",))
    for ang in (0, 90, 180, 270):   # кристаллы-зубцы, чуть наклонены наружу
        if ang in (0, 180):
            s = 1 if ang == 0 else -1
            cx = 8 + s * 4.15
            m.box((cx - 0.5, 13.4, 7.5), (cx + 0.5, 16.6, 8.5), "crystal", rot=("z", -s * 16, (cx, 13.4, 8)))
        else:
            s = -1 if ang == 90 else 1
            cz = 8 + s * 4.15
            m.box((7.5, 13.4, cz - 0.5), (8.5, 16.6, cz + 0.5), "crystal", rot=("x", s * 16, (8, 13.4, cz)))
    arcane_motes(m, "cyan", 3, above=0.5)
    m.write("aural_stand")


def altar():
    # Пьедестал: светлый камень с латунной вставкой, руна на верхней плите.
    # п. 4.106: камень без латунной вставки — середина текстуры стоит на каждой плите тела вращения, и вставка
    # выстраивалась вокруг колонны жёлтыми полосами.
    t = Tex(51)
    t.noise(PALE, 2, 3)
    for x in range(16):
        t.put(x, 0, PALE[5])
        t.put(x, 15, PALE[0])
    t.save("block/altar_pedestal_side")
    # Верх — круговой: латунное кольцо, кольцо фиолетовых рунных точек, светлое сердце (ромбы «шахматкой» ушли).
    t = Tex(52)
    t.noise(PALE, 3, 4)
    for y in range(16):
        for x in range(16):
            d, a = math.hypot(x - 7.5, y - 7.5), math.atan2(y - 7.5, x - 7.5)
            if 6.0 <= d < 6.9:
                t.put(x, y, BRASS[3])   # ровно: плиты ступеней берут кусок у края, полутона давали штрихи
            elif 4.0 <= d < 4.8 and int((a + math.pi) / (math.pi / 6) + 0.5) % 2 == 0:
                t.put(x, y, RUNE[2])
            elif d < 1.6:
                t.put(x, y, RUNE[3] if d < 0.8 else RUNE[1])
            elif d < 2.3:
                t.put(x, y, PALE[1])
    t.save("block/altar_pedestal_top")
    m = Model({"particle": "arcanum:block/altar_pedestal_side", "side": "arcanum:block/altar_pedestal_side",
               "top": "arcanum:block/altar_pedestal_top", "brass": "arcanum:block/crucible_brass"})
    # Силуэт (п. 4.106): круглые ступени, колонна с каннелюрами (желобки — плиты через одну глубже), латунные
    # кольца, капитель чашей, круглая плита; по диагоналям — тумбы с парящими кристаллами, над плитой — кольцо.
    lathe(m, [(0.0, 1.2, 7.4, 5.6, "side", None, "top", "top"), (1.2, 2.4, 6.3, 4.6, "side", None, "top", None),
              (9.4, 10.2, 4.3, 2.2, "side", None, None, "top"), (10.2, 11.0, 5.7, 3.4, "side", None, None, "top"),
              (11.0, 12.0, 6.9, 4.8, "side", None, "top", "top")])
    disc(m, 0.0, 2.4, 5.8, "top", faces=("up", "down"))
    disc(m, 9.4, 12.0, 5.0, "top", faces=("up", "down"))
    for k in range(16):   # каннелюры
        r = 3.1 if k % 2 == 0 else 2.75
        hw = 3.1 * math.tan(math.pi / 16) + 0.03
        radial(m, k * 22.5, (8 + 1.6, 2.4, 8 - hw), (8 + r, 9.4, 8 + hw), "side", faces=("east",))
    lathe(m, [(2.4, 3.0, 3.6, 2.4, "brass", None, "brass", "brass"), (8.8, 9.4, 3.6, 2.4, "brass", None, "brass", "brass"),
              (5.6, 6.0, 3.35, 2.4, "brass", None, "brass", "brass")])
    # светящийся золотой поясок на колонне (рунные плашки на четырёх сторонах читались жёлтыми полосами-окнами)
    start = len(m.elements)
    lathe(m, [(7.2, 7.6, 3.2, 2.6, "gold_band", None, "gold_band", "gold_band")])
    for e in m.elements[start:]:
        e["shade"] = False
        e["neoforge_data"] = dict(GLOW)
    m.data["textures"]["gold_band"] = "arcanum:block/arcane_gold"
    for ang in (45, 135, 225, 315):   # приземистые тумбы по диагоналям, над каждой парит острый кристалл
        c = (8 + 6.2 * math.cos(math.radians(ang)), 8 - 6.2 * math.sin(math.radians(ang)))
        lathe(m, [(1.2, 1.9, 1.35, 0.0, "brass", None, "brass", None), (1.9, 3.0, 1.1, 0.0, "side", None, None, None),
                  (3.0, 3.5, 1.35, 0.0, "brass", None, "brass", "brass")], n=8, c=c)
        hover_crystal(m, c[0], 5.0, c[1], 0.9, arcane_key(m, "gold"))
    arcane_ring(m, 13.5, 6.5, "gold")
    arcane_motes(m, "gold", 2, above=2.0)
    m.write("altar_pedestal")

    # Матрица: парящий кристалл в латунных рожках. Грань кристалла (п. 4.106) — два треугольных фасета со светлым
    # ребром по диагонали и бликом у вершины (полосатая текстура крупным столбом читалась занавесом).
    t = Tex(53)
    for y in range(16):
        for x in range(16):
            up = x + y < 15
            c = mix(CRYSTAL[3], CRYSTAL[2], y / 15) if up else mix(CRYSTAL[2], CRYSTAL[1], y / 15)
            if abs(x + y - 15) < 1:
                c = CRYSTAL[4]
            t.put(x, y, c)
    for (x, y) in ((3, 2), (4, 2), (3, 3), (11, 9)):
        t.put(x, y, CRYSTAL[5])
    t.frame(0, 0, 16, 16, CRYSTAL[4], CRYSTAL[1])
    t.save("block/ritual_matrix")
    m = Model({"particle": "arcanum:block/ritual_matrix", "c": "arcanum:block/ritual_matrix",
               "brass": "arcanum:block/crucible_brass", "stone": "arcanum:block/altar_pedestal_side",
               "top": "arcanum:block/altar_pedestal_top"}, render_type="minecraft:cutout")
    # Силуэт (п. 4.106): круглая каменная плита, латунное кольцо-основа, четыре рожка тюльпаном — кверху
    # раскрываются наружу (звенья по касательной к дуге); кольцо на рожках сбоку складывалось с ними в «дверную
    # раму», его нет. Внутри парит двойная пирамида кристалла, ярусы крутятся вместе.
    lathe(m, [(0.0, 1.0, 5.6, 3.6, "stone", None, "top", "top"), (1.0, 1.6, 4.6, 3.0, "stone", None, "top", None)])
    disc(m, 0.0, 1.6, 3.9, "top", faces=("up", "down"))
    lathe(m, [(1.6, 2.3, 3.8, 2.9, "brass", None, "brass", "brass")])
    pts = [(3.3, 2.0), (3.85, 3.8), (4.2, 5.8), (4.5, 7.8), (5.0, 9.6), (5.7, 11.0), (6.5, 11.9)]
    for side, axis in ((1, "z"), (-1, "z"), (1, "x"), (-1, "x")):
        for (r0, y0), (r1, y1) in zip(pts, pts[1:]):
            L = math.hypot(r1 - r0, y1 - y0) + 0.25
            rm, ym = (r0 + r1) / 2, (y0 + y1) / 2
            tilt = math.degrees(math.atan2(r1 - r0, y1 - y0))
            if axis == "z":   # рожок на востоке или западе: дуга в плоскости xy, поворот вокруг z
                cx = 8 + side * rm
                m.box((cx - 0.45, ym - L / 2, 7.55), (cx + 0.45, ym + L / 2, 8.45), "brass", rot=("z", round(-side * tilt, 3), (cx, ym, 8)))
            else:             # на севере или юге: дуга в плоскости zy, поворот вокруг x
                cz = 8 + side * rm
                m.box((7.55, ym - L / 2, cz - 0.45), (8.45, ym + L / 2, cz + 0.45), "brass", rot=("x", round(side * tilt, 3), (8, ym, cz)))
        # навершие на конце рожка: латунный шарик и фиолетовый огонёк
        if axis == "z":
            m.box((8 + side * 6.6 - 0.6, 11.7, 7.4), (8 + side * 6.6 + 0.6, 12.7, 8.6), "brass")
            glow_box(m, (8 + side * 6.6 - 0.3, 12.7, 7.7), (8 + side * 6.6 + 0.3, 13.2, 8.3), arcane_key(m, "violet"))
        else:
            m.box((7.4, 11.7, 8 + side * 6.6 - 0.6), (8.6, 12.7, 8 + side * 6.6 + 0.6), "brass")
            glow_box(m, (7.7, 12.7, 8 + side * 6.6 - 0.3), (8.3, 13.2, 8 + side * 6.6 + 0.3), arcane_key(m, "violet"))
    for (h, y0, y1) in ((0.7, 4.2, 5.2), (1.4, 5.2, 6.4), (2.0, 6.4, 9.6), (1.4, 9.6, 10.8), (0.7, 10.8, 11.8)):
        glow_box(m, (8 - h, y0, 8 - h), (8 + h, y1, 8 + h), "c", rot=("y", 45, (8, 8, 8)), full_uv=True)
    fx_spin(m, 5)
    matrix_details(m)
    m.write("ritual_matrix")


def research_table():
    t = dark_planks(61)
    t.frame(0, 0, 16, 16, WOOD[5], WOOD[1])
    t.save("block/research_table_wood")
    t = Tex(62)
    t.noise(PARCH, 3, 4)
    # п. 4.106: чертёж — круг с вписанным кругом и три стихии точками на ободе (узор «#.#.#» читался шахматкой)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if 5.0 <= d < 5.7 or 2.6 <= d < 3.1:
                t.put(x, y, 0x6A5A40)
    for (x, y, c) in ((7, 2, 0xE8572A), (8, 2, 0xE8572A), (3, 10, 0x3A8FD8), (12, 10, 0x6B8E3A), (7, 7, RUNE[2]), (8, 8, RUNE[2])):
        t.put(x, y, c)
    t.frame(0, 0, 16, 16, PARCH[5], PARCH[1])
    t.save("block/research_table_top")
    tex = {"particle": "arcanum:block/research_table_wood", "top": "arcanum:block/research_table_wood",
           "wood": "arcanum:block/research_table_wood", "leg": "arcanum:block/dark_planks_vertical",
           "brass": "arcanum:block/crucible_brass", "ink": "arcanum:block/inkwell", "parchment": "arcanum:block/parchment",
           "sheet": "arcanum:block/research_table_top", "crystal": "arcanum:block/aural_crystal",
           "book_red": "arcanum:block/book_red", "book_blue": "arcanum:block/book_blue", "wax": "arcanum:block/candle_wax",
           "flame": "arcanum:block/candle_flame", "drawer": "arcanum:block/dark_planks"}
    main = Model(tex)
    table_frame(main, False, 12, 14, 2, "top")
    main.box((2, 14, 2.5), (15.5, 14.15, 13), "sheet", faces=("up",) + SIDES, uv={"up": [2, 2.5, 15.5, 13]})
    round_prism(main, 3.5, 13.5, 1.6, 14, 14.6, "brass")
    main.box((2.6, 14.6, 12.6), (4.4, 16.4, 14.4), "crystal", rot=("y", 45, (3.5, 15.5, 13.5)))
    # Надстройка-шкаф (п. 4.47): задняя стенка, полка с книгами, карниз; на карнизе — светящийся шар.
    main.box((0.5, 14, 14.5), (16, 24, 15.5), "wood")
    main.box((0.5, 14, 12), (1.5, 24, 15.5), "leg")
    main.box((1.5, 18.5, 12), (16, 19.25, 14.5), "wood")
    main.box((0.25, 23.5, 11.5), (16, 24.5, 15.75), "wood")
    for k, (x0, w, hgt, btex) in enumerate(((2, 1.2, 3.2, "book_red"), (3.3, 1.0, 2.8, "book_blue"), (4.4, 1.4, 3.4, "book_red"),
                                            (6.0, 0.9, 2.6, "book_blue"), (7.0, 1.3, 3.0, "book_red"), (8.5, 1.1, 3.3, "book_blue"),
                                            (11.0, 1.2, 2.9, "book_red"), (12.4, 1.0, 3.1, "book_blue"))):
        main.box((x0, 19.25, 12.5), (x0 + w, 19.25 + hgt, 14.5), btex)
    main.box((9.8, 19.25, 12.5), (10.9, 22.0, 14.5), "book_red", rot=("z", 22.5, (9.8, 19.25, 13.5)))
    glow_box(main, (7, 24.5, 12.5), (9, 26.5, 14.5), arcane_key(main, "cyan"), rot=("y", 45, (8, 25.5, 13.5)))
    fx_spin(main)
    main.box((6.5, 24.5, 12), (9.5, 25, 15), "brass")
    arcane_motes(main, "cyan", 2, above=0.5)
    main.write("research_table")
    side = Model(tex)
    table_frame(side, True, 12, 14, 2, "top")
    side.box((2.5, 4, 2.5), (11.5, 12, 13.5), "drawer")
    for (y0, y1) in ((5, 8), (8.5, 11.5)):
        side.box((3.2, y0, 2.0), (10.8, y1, 2.5), "wood", faces=("north", "up", "down", "east", "west"))
        side.box((6.4, (y0 + y1) / 2 - 0.4, 1.5), (7.6, (y0 + y1) / 2 + 0.4, 2.0), "brass")
    side.box((1.2, 14, 2.7), (7.8, 14.2, 9.3), "book_red")
    side.box((1.5, 14.2, 3), (4.4, 14.6, 9), "parchment")
    side.box((4.6, 14.2, 3), (7.5, 14.6, 9), "parchment")
    side.box((4.4, 14.2, 3), (4.6, 14.45, 9), "book_red")
    side.box((9, 14, 9), (14, 15, 13.5), "book_red")
    side.box((9.5, 15, 9.5), (13.5, 15.8, 13), "book_blue", rot=("y", -22.5, (11.5, 15, 11.2)))
    side.box((10, 15.8, 10), (13, 16.4, 12.5), "book_red", rot=("y", 22.5, (11.5, 15.8, 11.2)))
    side.box((12, 14, 2), (13.5, 16.5, 3.5), "wax")
    flame = len(side.elements)
    side.box((12.4, 16.5, 2.4), (13.1, 17.6, 3.1), "flame", shade=False)
    side.elements[flame]["neoforge_data"] = dict(GLOW)
    side.box((8.5, 14, 3), (10.5, 15.5, 5), "ink")
    side.box((9.25, 14.5, 3.75), (9.75, 20, 4.25), "parchment", rot=("x", -22.5, (9.5, 15, 4)),
             uv={"north": [14, 0, 15, 6], "south": [14, 0, 15, 6], "east": [14, 0, 15, 6], "west": [14, 0, 15, 6]})
    side.box((0, 14, 14.5), (15.5, 24, 15.5), "wood")
    side.box((14.5, 14, 12), (15.5, 24, 15.5), "leg")
    side.box((0, 18.5, 12), (14.5, 19.25, 14.5), "wood")
    side.box((0, 23.5, 11.5), (15.75, 24.5, 15.75), "wood")
    for k, z in enumerate((12.5, 13.5)):
        side.box((1 + k, 19.25, z), (7 + k, 20.25, z + 1), "parchment")
    side.box((9, 19.25, 12.5), (11, 21.5, 14.5), "crystal")
    glow_box(side, (9.5, 19.75, 12.25), (10.5, 21, 12.5), arcane_key(side, "violet"))
    side.box((12, 19.25, 12.5), (13.5, 20.5, 14), "ink")
    side.write("research_table_side")
    wide_item("research_table", main, side, WIDE_DISPLAY)


# ---------- Партия 2: дистилляция, банки, трубки, насос, сифон, кластеры Шардита ----------

def glass(seed, name, frame=None, gleam=(4, 5)):
    """Стекло: почти прозрачное, светлые кромки, вертикальный блик с мягким краем; frame — латунная рамка на этих
    столбцах (в единицах дизайна)."""
    t = Tex(seed)
    N, K = t.W, t.k
    for y in range(N):
        for x in range(N):
            t.fput(x, y, GLASS[1], 84)
    for x in range(N):
        t.fput(x, 0, GLASS[2], 200)
        t.fput(x, N - 1, GLASS[0], 180)
    for y in range(N):
        t.fput(0, y, GLASS[2], 190)
        t.fput(N - 1, y, GLASS[0], 170)
        for i, gx in enumerate(gleam):
            if (y // K + gx) % 7 != 0:
                t.fput(gx * K, y, GLASS[2], 170 if i == 0 else 120)
                if K > 1:
                    t.fput(gx * K + 1, y, GLASS[2], 100 if i == 0 else 70)
    if frame:
        a, b = frame
        for i in range(16):
            for (x, y) in ((a, i), (b, i), (i, a), (i, b)):
                if a <= x <= b and a <= y <= b:
                    t.put(x, y, BRASS[3] if (x + y) % 5 else BRASS[4])
    t.save(name)
    return t


def ramp_from(color):
    """Шесть ступеней цвета эссенции: от глубокой тени до блика."""
    return [mix(0x000000, color, 0.35), mix(0x000000, color, 0.6), mix(0x000000, color, 0.82), color,
            mix(0xFFFFFF, color, 0.65), mix(0xFFFFFF, color, 0.3)]


def distiller():
    # Перегонный куб (п. 4.106): круглая кирпичная топка с огненным зевом, медный котёл с куполом и манометром,
    # шлем-аламбик, «лебединая шея» дугой к стеклянной колбе-приёмнику в углу.
    t = Tex(71)   # кирпич топки: только кладка (решётка была на каждой плите барабана)
    t.noise(STONE, 2, 3)
    for y in range(16):
        for x in range(16):
            if y % 4 == 3 or (x + (4 if (y // 4) % 2 else 0)) % 8 == 7:
                t.put(x, y, STONE[1])
            elif y % 4 == 0:
                t.put(x, y, STONE[4] if (x + y) % 3 else STONE[3])
    t.save("block/distiller_side")
    t = Tex(72)
    t.noise(STONE, 1, 2)
    t.save("block/distiller_bottom")
    t = Tex(73)   # котёл: кованая медь, блики-вмятины, к низу темнее; без окошка (оно стояло на каждой плите)
    copper = [0x2A140C, 0x5A2E18, 0x8A4A26, 0xB0683A, 0xD08A52, 0xF0B888]
    t.noise(copper, 3, 4)
    for _ in range(5):   # редкие мягкие блики (парные светлые и тёмные точки складывались в «заклёпки»)
        x, y = t.rnd.randrange(16), t.rnd.randrange(16)
        t.put(x, y, copper[4])
    t.save("block/distiller_boiler")
    t = brass(74)
    t.save("block/distiller_top")
    t = Tex(75)   # жар в зеве: снизу угли с жёлтыми искрами, кверху тёмно-красный
    for y in range(16):
        for x in range(16):
            k = y / 15
            base = mix(0x5A1408, 0xE8572A, k)
            if y > 9 and t.rnd.random() < 0.35:
                base = (0xF0A040, 0xFFD878, 0xE8572A)[t.rnd.randrange(3)]
            t.put(x, y, base)
    t.save("block/distiller_fire")
    m = Model({"particle": "arcanum:block/distiller_boiler", "fire": "arcanum:block/distiller_side",
               "stone": "arcanum:block/distiller_bottom", "boiler": "arcanum:block/distiller_boiler",
               "brass": "arcanum:block/crucible_brass", "gauge": "arcanum:block/gauge",
               "glass": "arcanum:block/essence_jar_glass", "gleam": "arcanum:block/essence_jar_gleam",
               "flame": "arcanum:block/distiller_fire"}, render_type="minecraft:translucent")
    B, Cu = "brass", "boiler"
    # Топка: каменный цоколь, кирпичный барабан, латунный обод с заклёпками.
    lathe(m, [(0.0, 0.7, 7.9, 0.0, "stone", None, "stone", "stone"), (0.7, 4.4, 7.4, 0.0, "fire", None, None, None),
              (4.4, 5.1, 7.8, 0.0, B, None, B, B)])
    for k in range(16):
        radial(m, k * 22.5 + 11.25, (8 + 7.75, 4.55, 7.7), (8 + 8.0, 4.95, 8.3), B, faces=("east", "up", "north", "south"))
    # Зев топки на севере: ступенчатая арка жара в латунной раме.
    for (y0, y1, w) in ((0.9, 2.9, 1.7), (2.9, 3.5, 1.25), (3.5, 3.85, 0.7)):
        glow_box(m, (8 + 7.42, y0, 8 - w), (8 + 7.5, y1, 8 + w), "flame", rot=("y", 90, (8, y0, 8)), faces=("east",))
        v = lambda yy: round((3.9 - yy) / 3.0 * 16, 3)   # угли внизу зева, тёмный жар под сводом
        m.elements[-1]["faces"]["east"]["uv"] = [round(8 - w * 4, 3), v(y1), round(8 + w * 4, 3), v(y0)]
    for s in (-1, 1):
        radial(m, 90, (8 + 7.35, 0.7, 8 + s * 1.7 - 0.25), (8 + 7.8, 3.3, 8 + s * 1.7 + 0.25), B)
        radial(m, 90, (8 + 7.35, 3.3, 8 + s * 1.25 - 0.25), (8 + 7.8, 3.75, 8 + s * 1.25 + 0.25), B)
    radial(m, 90, (8 + 7.35, 3.75, 8 - 1.0), (8 + 7.8, 4.15, 8 + 1.0), B)
    # Котёл: пузо из ярусов, латунный пояс на плече, купол.
    lathe(m, [(5.1, 5.8, 5.2, 0.0, Cu, None, None, Cu), (5.8, 6.8, 6.0, 0.0, Cu, None, None, None),
              (6.8, 9.8, 6.4, 0.0, Cu, None, None, None), (9.8, 10.8, 6.0, 0.0, Cu, None, None, None),
              (10.8, 11.3, 5.5, 0.0, Cu, None, None, None), (11.3, 11.8, 4.9, 0.0, Cu, None, None, None),
              (11.8, 12.3, 4.1, 0.0, Cu, None, None, None), (12.3, 12.7, 3.2, 0.0, Cu, None, None, None),
              (12.7, 13.0, 2.4, 0.0, Cu, None, None, None), (13.0, 13.3, 1.8, 0.0, Cu, None, Cu, None)])
    lathe(m, [(9.8, 10.5, 6.25, 5.5, B, None, B, B)])
    for k in range(12):
        radial(m, k * 30 + 15, (8 + 6.2, 9.95, 7.75), (8 + 6.45, 10.35, 8.25), B, faces=("east", "up", "north", "south"))
    # Манометр на пузе (север): круглая латунная оправа, циферблат под ней.
    m.box((7.2, 7.5, 1.38), (8.8, 9.1, 1.5), {"north": "gauge"}, faces=("north",), uv={"north": [0, 0, 16, 16]})
    hoop(m, 8, 8.3, 1.4, 1.0, 0.32, B, n=12, axis="z")
    m.box((7.7, 9.3, 1.45), (8.3, 9.9, 1.9), B)
    # Шлем-аламбик и навершие с огоньком.
    lathe(m, [(13.3, 13.8, 1.7, 0.0, B, None, B, B)], n=12)
    lathe(m, [(13.8, 14.4, 2.2, 0.0, Cu, None, None, Cu), (14.4, 15.6, 2.7, 0.0, Cu, None, None, None),
              (15.6, 16.4, 2.4, 0.0, Cu, None, None, None), (16.4, 16.9, 1.6, 0.0, Cu, None, Cu, None)], n=12)
    lathe(m, [(16.9, 17.3, 0.9, 0.0, B, None, B, B)], n=8)
    glow_box(m, (7.65, 17.3, 7.65), (8.35, 17.9, 8.35), arcane_key(m, "gold"), rot=("y", 45, (8, 17.6, 8)))
    # Предохранительный клапан на плече (запад): трубка и колпачок.
    radial(m, 180, (8 + 3.5, 11.3, 7.6), (8 + 4.3, 13.5, 8.4), B)
    radial(m, 180, (8 + 3.3, 13.5, 7.4), (8 + 4.5, 14.0, 8.6), B)
    # «Лебединая шея»: медная трубка дугой от шлема к колбе (бусины вдоль кривой Безье в диагональной плоскости),
    # два латунных хомута; колба-приёмник на латунной подставке в северо-восточном углу.
    P = ((2.5, 15.0), (5.8, 16.8), (9.4, 14.2), (9.5, 7.9))
    def bez(u):
        a, b, c, d = (1 - u) ** 3, 3 * u * (1 - u) ** 2, 3 * u * u * (1 - u), u ** 3
        return (a * P[0][0] + b * P[1][0] + c * P[2][0] + d * P[3][0], a * P[0][1] + b * P[1][1] + c * P[2][1] + d * P[3][1])
    for i in range(29):
        s, y = bez(i / 28)
        tex, h = (B, 0.62) if i in (3, 19) else (Cu, 0.45)
        radial(m, 45, (8 + s - h, y - h, 8 - h), (8 + s + h, y + h, 8 + h), tex)
    fc = (round(8 + 9.5 * math.cos(math.radians(45)), 3), round(8 - 9.5 * math.sin(math.radians(45)), 3))
    lathe(m, [(0.0, 0.7, 1.75, 0.0, B, None, B, B)], n=12, c=fc)
    flask = [(0.7, 1.3, 1.25), (1.3, 3.1, 1.6), (3.1, 3.4, 1.6), (3.4, 4.4, 1.35), (4.4, 5.2, 0.85), (5.2, 7.4, 0.55)]
    start = len(m.elements)   # светящийся дистиллят — ровно за плитами стекла (сортировка полупрозрачных граней)
    glass_lathe(m, [(0.75, 1.3, 0.95), (1.3, 3.1, 1.3)], arcane_key(m, "violet"), n=12, c=fc, inner=False)
    disc(m, 3.08, 3.1, 1.3, arcane_key(m, "violet"), c=fc)
    for e in m.elements[start:]:
        e["shade"] = False
        e["neoforge_data"] = dict(GLOW)
    glass_lathe(m, flask, "glass", n=12, c=fc, gleam="gleam", gleam_at=(2,))
    lathe(m, [(7.2, 7.7, 0.8, 0.45, B, None, B, B)], n=12, c=fc)
    arcane_motes(m, "gold", 2, above=0.5)
    m.write("distiller")


def filter_column():
    glass(81, "block/filter_glass")
    for name, seed in (("block/filter_media", 82), ("block/filter_media_clogged", 83)):
        # Слои засыпки (п. 4.106): видимая полоса v 4…13 — сверху песок с галькой, посередине фиолетовая крошка
        # с искрами, внизу уголь; границы слоёв волнистые.
        t = Tex(seed)
        clogged = "clogged" in name
        for y in range(16):
            for x in range(16):
                wave = 0.6 * math.sin(x * 0.9 + seed)
                if y + wave < 7.3:
                    c = (0xC8B48A, 0xB09C72, 0xD8C8A0)[t.rnd.randrange(3)]
                    if t.rnd.random() < 0.12:
                        c = 0x8A7A62
                elif y + wave < 10.8:
                    c = (0x6A48B0, 0x7A58C0, 0x5A3AA0)[t.rnd.randrange(3)]
                    if t.rnd.random() < 0.1:
                        c = 0xD8C8FF
                else:
                    c = (0x2A2A2E, 0x3A3A40, 0x22222A)[t.rnd.randrange(3)]
                    if t.rnd.random() < 0.08:
                        c = 0x5A5A66
                if clogged:
                    c = mix(c, (0x3A1A40, 0x241228)[t.rnd.randint(0, 1)], 0.7)
                t.put(x, y, c)
        if clogged:
            for _ in range(10):
                t.put(t.rnd.randrange(16), t.rnd.randrange(16), 0x7A2A8A)
        t.save(name)
    t = brass(84)   # сито в воронке: тёмная середина, к краю светлее, одно кольцо прорезей (шахматка читалась сеткой)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d < 3.0:
                t.put(x, y, mix(0x0E0A06, 0x2A1E10, d / 3.0))
            elif 3.6 <= d < 4.2:
                t.put(x, y, 0x14100A)
            elif d < 5.0:
                t.put(x, y, BRASS[1])
    t.save("block/filter_column_top")
    for name, media in (("filter_column", "filter_media"), ("filter_column_clogged", "filter_media_clogged")):
        m = Model({"particle": "arcanum:block/filter_column_top", "glass": "arcanum:block/essence_jar_glass",
                   "gleam": "arcanum:block/essence_jar_gleam", "media": "arcanum:block/" + media,
                   "brass": "arcanum:block/crucible_brass", "top": "arcanum:block/filter_column_top"},
                  render_type="minecraft:translucent")
        B = "brass"
        # Круглое латунное основание-поддон, стеклянная колонна со слоями засыпки, пояс, воронка с ситом.
        lathe(m, [(0.0, 0.9, 7.2, 0.0, B, None, B, B), (0.9, 1.6, 6.4, 0.0, B, None, None, None),
                  (1.6, 3.0, 5.4, 0.0, B, None, "top", None)])
        glass_lathe(m, [(3.0, 11.5, 4.35)], "media", inner=False)   # за плитами стекла — тот же угол и высота
        glass_lathe(m, [(3.0, 11.5, 4.7)], "glass", gleam="gleam")
        lathe(m, [(6.9, 7.6, 5.0, 4.5, B, None, B, B)])
        for k in range(8):
            radial(m, k * 45 + 22.5, (8 + 4.95, 7.05, 7.75), (8 + 5.2, 7.45, 8.25), B, faces=("east", "up", "north", "south"))
        lathe(m, [(11.5, 12.4, 5.0, 4.2, B, B, None, B), (12.4, 13.4, 6.0, 5.0, B, B, None, None),
                  (13.4, 14.6, 6.9, 6.0, B, B, None, None), (14.6, 15.0, 7.15, 6.1, B, B, B, None)])
        disc(m, 11.5, 11.7, 4.6, "top", faces=("up",))
        # Кран на севере: труба из поддона, носик вниз, маховичок.
        radial(m, 90, (8 + 5.0, 1.7, 7.45), (8 + 7.4, 2.55, 8.55), B)
        radial(m, 90, (8 + 6.75, 0.8, 7.55), (8 + 7.6, 1.7, 8.45), B)
        radial(m, 90, (8 + 5.85, 2.55, 7.8), (8 + 6.25, 3.0, 8.2), B)
        disc(m, 3.0, 3.25, 0.75, B, faces=("up", "down", "north", "south", "east", "west"), c=(8, 8 - 6.05))
        # Точёные латунные стойки по углам, с поясками, — на них вращаются кристаллы.
        for (x, z) in ((1.75, 1.75), (14.25, 1.75), (1.75, 14.25), (14.25, 14.25)):
            lathe(m, [(0.0, 0.9, 1.0, 0.0, B, None, B, B), (0.9, 11.6, 0.5, 0.0, B, None, None, None),
                      (11.6, 12.3, 0.9, 0.0, B, None, B, B)], n=8, c=(x, z))
            for y in (4.0, 8.0):
                lathe(m, [(y, y + 0.5, 0.75, 0.0, B, None, B, B)], n=8, c=(x, z))
            hover_crystal(m, x, 13.9, z, 0.85, arcane_key(m, "cyan"))
        arcane_ring(m, 7.25, 5.6, "cyan", t=0.5)
        arcane_motes(m, "cyan", 2, above=1.0)
        m.write(name)


def hover_crystal(m, x, y, z, s, key, spin=True):
    """Парящий кристалл двойной пирамидой (п. 4.106): нижнее острие, пояс, верхнее острие — повёрнуты на 45° вокруг
    общей оси; у анимированных устройств крутятся и качаются вместе. Светящийся кубик прямо на тонкой стойке
    читался свечкой, острый кристалл с зазором над стойкой — кристаллом."""
    # пять ярусов ромбом: из трёх (узкий — широкий — узкий) сбоку складывался крестик «+»
    tiers = ((0.16, -1.15, -0.8), (0.34, -0.8, -0.4), (0.52, -0.4, 0.4), (0.34, 0.4, 0.85), (0.16, 0.85, 1.3))
    for (w, y0, y1) in tiers:
        glow_box(m, (x - w * s, y + y0 * s, z - w * s), (x + w * s, y + y1 * s, z + w * s), key,
                 rot=("y", 45, (x, y, z)), full_uv=True)
    if spin:
        fx_spin(m, len(tiers))


def glass_lathe(m, tiers, tex, n=16, c=(8, 8), tint=None, inner=True, gleam=None, gleam_at=(4, 5)):
    """Стеклянное тело вращения (п. 4.106): плиты нулевой толщины — наружная грань east и (inner) внутренняя west
    в той же плоскости; ширина ровно по стороне многоугольника, так что полупрозрачные грани не перекрываются.
    tiers — [(y0, y1, r)]; gleam — текстура блика на плитах gleam_at (вертикальная полоса света)."""
    for i, (y0, y1, r) in enumerate(tiers):
        hw = r * math.tan(math.pi / n) + 0.004
        for k in range(n):
            t = gleam if gleam and k in gleam_at else tex
            faces = ("east", "west") if inner else ("east",)
            radial(m, k * 360 / n, (c[0] + r, y0, c[1] - hw), (c[0] + r, y1, c[1] + hw), t, faces=faces, c=c, tint=tint)
        # уступ к следующему ярусу — кольцо стекла сверху (сужение) или снизу (расширение), без щели
        if i + 1 < len(tiers):
            r2 = tiers[i + 1][2]
            if abs(r2 - r) > 0.2:
                lo, hi = sorted((r, r2))
                hw2 = hi * math.tan(math.pi / n) + 0.004
                for k in range(n):
                    radial(m, k * 360 / n, (c[0] + lo, y1, c[1] - hw2), (c[0] + hi, y1, c[1] + hw2), tex,
                           faces=("up", "down") if inner else (("up",) if r2 < r else ("down",)), c=c, tint=tint)


def jars():
    glass(91, "block/essence_jar_glass", gleam=(5, 6))
    t = Tex(95)   # блик стекла (п. 4.106): светлая полоса, к краям мягче
    for y in range(t.W):
        for x in range(t.W):
            d = abs(x - (t.W - 1) / 2) / (t.W / 2)
            t.fput(x, y, GLASS[2], int(170 - 90 * d))
    t.save("block/essence_jar_gleam")
    t = Tex(92)
    cork = [0x5A3E22, 0x7A5632, 0x9A7044, 0xB48A58, 0xC8A070, 0xDCB888]
    t.noise(cork, 1, 3)
    t.save("block/essence_jar_lid")
    t = Tex(93)
    for y in range(16):
        for x in range(16):
            t.put(x, y, 0xE8E8E8 if (x * 7 + y * 3) % 11 else 0xFFFFFF)
    for x in range(16):
        t.put(x, 0, 0xFFFFFF)
    t.save("block/essence_jar_liquid")
    t = Tex(94)
    t.noise(PARCH, 3, 4)
    # Ярлык (п. 4.106) — полоса v 4…11 растянута по трём плитам пуза: пергамент с тёмной каймой и одной
    # фиолетовой каплей посередине (капля в круге читалась значком «скачать», узор «#.#» — крестиком).
    t.frame(0, 4, 16, 11, PARCH[5], PARCH[1])
    for (x, y, c) in ((7, 5, 0x5A3A8A), (8, 5, 0x5A3A8A), (7, 6, 0x5A3A8A), (8, 6, 0x6A4A9A),
                      (6, 7, 0x4A2E78), (7, 7, 0xA888E0), (8, 7, 0x7A58B8), (9, 7, 0x4A2E78),
                      (6, 8, 0x4A2E78), (7, 8, 0x7A58B8), (8, 8, 0x6A4AA8), (9, 8, 0x4A2E78),
                      (7, 9, 0x3A2460), (8, 9, 0x3A2460)):
        t.put(x, y, c)
    t.save("block/jar_label")
    wax = Tex(96)
    wax.noise([0x5A1420, 0x701A28, 0x882230, 0xA02C3A, 0xB83A48, 0xCC5060], 2, 4)
    wax.save("block/jar_wax")
    # Профиль колбы (п. 4.106): пузо, плечо, горло; радиусы — по наружной стенке.
    body = [(1.0, 1.8, 4.8), (1.8, 3.0, 5.3), (3.0, 7.0, 5.55), (7.0, 8.2, 5.3), (8.2, 9.2, 4.75), (9.2, 9.9, 3.9),
            (9.9, 10.5, 3.0), (10.5, 12.6, 2.4)]
    for fill in range(9):
        m = Model({"particle": "arcanum:block/essence_jar_glass", "glass": "arcanum:block/essence_jar_glass",
                   "gleam": "arcanum:block/essence_jar_gleam",
                   "lid": "arcanum:block/essence_jar_lid", "liquid": "arcanum:block/essence_jar_liquid",
                   "brass": "arcanum:block/crucible_brass", "label": "arcanum:block/jar_label", "wax": "arcanum:block/jar_wax"},
                  render_type="minecraft:translucent")
        gbody = body
        if fill:  # жидкость: такой же профиль на 0,35 уже, сверху — круглое зеркало
            # Ярусы стекла режутся по уровню жидкости, а плиты жидкости стоят ровно за плитами стекла (тот же угол
            # и высота): полупрозрачные грани сортируются по центру, и стекло тогда всегда «ближе» жидкости за ним.
            # Иначе часть плит стекла рисовалась раньше жидкости, писала глубину — и жидкость пропадала полосами.
            h = 1.2 + 7.6 * fill / 8
            gbody = []
            for (y0, y1, r) in body:
                gbody += [(y0, h, r), (h, y1, r)] if y0 + 0.01 < h < y1 - 0.01 else [(y0, y1, r)]
            liq = [(max(y0, 1.05), y1, r - 0.35) for (y0, y1, r) in gbody if y1 <= h + 0.01]
            glass_lathe(m, liq, "liquid", tint=0, inner=False)
            disc(m, h - 0.02, h, liq[-1][2] + 0.02, "liquid", tint=0)
            disc(m, 1.05, 1.07, 4.4, "liquid", faces=("down",), tint=0)
        glass_lathe(m, gbody, "glass", gleam="gleam")
        # Латунное подножие с четырьмя лапками, пояс-обруч по пузу, воротник на горле.
        lathe(m, [(0.0, 0.55, 5.7, 3.0, "brass", None, "brass", "brass"), (0.55, 1.05, 5.15, 3.0, "brass", None, "brass", None)])
        disc(m, 0.0, 1.0, 3.2, "brass", faces=("up", "down"))
        for ang in (45, 135, 225, 315):
            radial(m, ang, (8 + 4.9, 0.0, 7.3), (8 + 6.3, 0.9, 8.7), "brass")
        lathe(m, [(6.85, 7.45, 5.8, 5.3, "brass", None, "brass", "brass")])   # обруч под плечом, над ярлыком
        lathe(m, [(12.3, 13.1, 2.95, 2.35, "brass", None, "brass", "brass")], n=12)
        # Пробка, сургуч каплями по краю, огонёк-печать.
        lathe(m, [(13.1, 14.5, 1.9, 0.0, "lid", None, None, None)], n=12)
        disc(m, 14.5, 14.9, 1.75, "wax", faces=("up", "north", "south", "east", "west"))
        for k, ang in enumerate((20, 150, 260)):
            radial(m, ang, (8 + 1.6, 13.4 - k * 0.3, 7.6), (8 + 2.05, 14.8, 8.4), "wax")
        glow_box(m, (7.55, 14.9, 7.55), (8.45, 15.4, 8.45), arcane_key(m, "violet"))
        # Ярлык на север: три плиты по граням пуза, текстура одна на все три (u по третям, слева — восток).
        hw = 5.6 * math.tan(math.pi / 16) + 0.004
        for j, ang in enumerate((67.5, 90, 112.5)):
            radial(m, ang, (8 + 5.6, 3.3, 8 - hw), (8 + 5.62, 6.5, 8 + hw), "label", faces=("east",),
                   uv={"east": [round(j * 16 / 3, 3), 4, round((j + 1) * 16 / 3, 3), 11]})
        m.write(f"essence_jar_{fill}")


def tube_frame(d):
    """Перевод «локального» плеча (ось z: 0 — край блока, 5 — у узла) в направление d: функция точек и имён граней."""
    if d == "north":
        return (lambda x, y, z: (x, y, z)), {}
    if d == "south":
        return (lambda x, y, z: (x, y, 16 - z)), {"north": "south", "south": "north"}
    if d == "west":
        return (lambda x, y, z: (z, y, 16 - x)), {"north": "west", "south": "east", "west": "south", "east": "north"}
    if d == "east":
        return (lambda x, y, z: (16 - z, y, x)), {"north": "east", "south": "west", "west": "north", "east": "south"}
    if d == "down":
        return (lambda x, y, z: (x, z, y)), {"north": "down", "south": "up", "down": "north", "up": "south"}
    return (lambda x, y, z: (x, 16 - z, y)), {"north": "up", "south": "down", "down": "north", "up": "south"}


def tube_box(m, d, a, b, tex, faces, cull_edge=False):
    f, names = tube_frame(d)
    p, q = f(*a), f(*b)
    lo = tuple(min(u, v) for u, v in zip(p, q))
    hi = tuple(max(u, v) for u, v in zip(p, q))
    world = tuple(names.get(x, x) for x in faces)
    m.box(lo, hi, tex, faces=world, cull=(d,) if cull_edge else None)


def tube_arm(m, d):
    """Плечо трубки: стекло почти круглого сечения (четыре пластины «крестом», без граней внутри стекла), латунный
    фланец на стыке с соседним блоком и кольцо посередине."""
    c0, c1, r0, r1 = 6.5, 9.5, 5.75, 10.25
    tube_box(m, d, (c0, c1, 0), (c1, r1, 5), "t", ("up", "west", "east"))
    tube_box(m, d, (c0, r0, 0), (c1, c0, 5), "t", ("down", "west", "east"))
    tube_box(m, d, (r0, c0, 0), (c0, c1, 5), "t", ("west", "up", "down"))
    tube_box(m, d, (c1, c0, 0), (r1, c1, 5), "t", ("east", "up", "down"))
    for (z0, z1, r) in ((0, 1, 2.75), (2.4, 3.1, 2.45)):
        tube_box(m, d, (8 - r, 8 - r * 0.6, z0), (8 + r, 8 + r * 0.6, z1), "brass", ("north", "south", "up", "down", "west", "east"), cull_edge=z0 == 0)
        tube_box(m, d, (8 - r * 0.6, 8 - r, z0), (8 + r * 0.6, 8 + r, z1), "brass", ("north", "south", "up", "down", "west", "east"), cull_edge=z0 == 0)


def tube_core(m, tex="brass"):
    """Узел трубок: латунный «шар» из трёх кубов (непрозрачный)."""
    m.box((5, 6, 6), (11, 10, 10), tex)
    m.box((6, 5, 6), (10, 11, 10), tex)
    m.box((6, 6, 5), (10, 10, 11), tex)
    key = arcane_key(m, "cyan")
    glow_box(m, (4.9, 7.75, 5.9), (11.1, 8.25, 10.1), key, faces=SIDES)
    glow_box(m, (5.9, 7.75, 4.9), (10.1, 8.25, 11.1), key, faces=SIDES)


def tubes():
    glass(101, "block/essence_tube", gleam=(7,))
    glass(102, "block/tube_core", frame=(5, 10), gleam=(7,))
    for name, wheel in (("block/essence_valve", GOLD), ("block/essence_valve_closed",
                                                        [0x2A0A0A, 0x5A1414, 0x8A2020, 0xB83030, 0xD85050, 0xF08080])):
        t = Tex(103 if wheel is GOLD else 104)
        N, K = t.W, t.k
        for Y in range(N):
            for X in range(N):
                x, y = (X + 0.5) / K - 8, (Y + 0.5) / K - 8
                d = math.hypot(x, y)
                spoke = min(abs(x), abs(y)) < 0.35 and 2.2 < d < 3.3
                if 3.0 <= d <= 3.9 or spoke:
                    lit = (x < 0) == (y < 0)
                    t.fput(X, Y, wheel[4] if lit and d < 3.5 else wheel[3] if lit else wheel[2])
        t.save(name)
    base = {"particle": "arcanum:block/essence_tube", "t": "arcanum:block/essence_tube", "brass": "arcanum:block/crucible_brass"}
    for d in ("north", "south", "west", "east", "down", "up"):
        m = Model(base, parent=None, render_type="minecraft:translucent")
        del m.data["parent"]
        tube_arm(m, d)
        m.write("essence_tube_arm_" + d)
    m = Model(base, render_type="minecraft:translucent")
    tube_core(m)
    m.write("essence_tube_core")
    item = Model(base, render_type="minecraft:translucent")
    tube_core(item)
    tube_arm(item, "north")
    tube_arm(item, "south")
    item.data["elements"] = item.elements
    item.data["display"] = {"gui": {"rotation": [30, 225, 0], "scale": [0.9, 0.9, 0.9]},
                            "ground": {"translation": [0, 3, 0], "scale": [0.4, 0.4, 0.4]}}
    model_out("item", "essence_tube").write_text(json.dumps(item.data, indent=2) + "\n", encoding="utf-8", newline="\n")
    m = Model(dict(base, band="arcanum:block/filter_tube_band"), render_type="minecraft:translucent")
    tube_core(m)
    m.box((4.75, 6.5, 6.5), (11.25, 9.5, 9.5), "band", faces=("up", "down", "north", "south"), tint=0)
    m.box((6.5, 4.75, 6.5), (9.5, 11.25, 9.5), "band", faces=("west", "east", "north", "south"), tint=0)
    m.write("filter_tube_core")
    for name, wheel in (("essence_valve_core", "essence_valve"), ("essence_valve_core_closed", "essence_valve_closed")):
        m = Model(dict(base, particle="arcanum:block/" + wheel, wheel="arcanum:block/" + wheel), render_type="minecraft:translucent")
        tube_core(m)
        m.box((4, 11.25, 4), (12, 11.75, 12), "wheel", faces=("up", "down"))
        m.box((4, 4.25, 4), (12, 4.75, 12), "wheel", faces=("up", "down"))
        m.write(name)


def pump_and_siphon():
    t = Tex(111)
    t.noise(IRON, 2, 3)
    t.frame(0, 0, 16, 16, BRASS[4], BRASS[1])
    for y in range(3, 13):
        for x in range(3, 13):
            t.put(x, y, IRON[0] if (x + y) % 2 == 0 else IRON[2])
    t.frame(2, 2, 14, 14, BRASS[2], BRASS[4])
    t.save("block/suction_pump_front")
    t = brass(112)
    t.frame(0, 0, 16, 16, BRASS[5], BRASS[1])
    t.rect(5, 5, 11, 11, IRON[0])
    t.frame(4, 4, 12, 12, BRASS[2], BRASS[5])
    for (x, y) in ((2, 2), (12, 2), (2, 12), (12, 12)):
        t.rivet(x, y, IRON)
    t.save("block/suction_pump_back")
    t = Tex(113)
    t.noise(IRON, 2, 3)
    t.frame(0, 0, 16, 16, BRASS[4], BRASS[1])
    for x in (5, 10):
        for y in range(1, 15):
            t.put(x, y, BRASS[3])
    t.rect(6, 5, 10, 9, 0xE8E0C8)
    t.frame(6, 5, 10, 9, BRASS[5], BRASS[2])
    t.put(8, 6, 0x1A1A22)
    t.put(8, 7, 0xC83A3A)
    t.save("block/suction_pump_side")
    m = Model({"particle": "arcanum:block/suction_pump_side", "front": "arcanum:block/suction_pump_front",
               "back": "arcanum:block/suction_pump_back", "side": "arcanum:block/suction_pump_side",
               "brass": "arcanum:block/crucible_brass"})
    m.box((0, 0, 0), (16, 16, 16), {"north": "front", "south": "back", "east": "side", "west": "side",
                                    "up": "side", "down": "side"}, cull=SIDES + ("up", "down"))
    m.box((2, 2, -1.5), (14, 14, 0), {"north": "front", "east": "brass", "west": "brass", "up": "brass", "down": "brass"},
          faces=("north", "east", "west", "up", "down"))
    m.box((4, 4, 16), (12, 12, 17), {"south": "back", "east": "brass", "west": "brass", "up": "brass", "down": "brass"},
          faces=("south", "east", "west", "up", "down"))
    m.data["textures"]["gauge"] = "arcanum:block/gauge"
    pump_details(m)
    m.write("suction_pump")

    # Сифон (п. 4.106): точёное латунное основание на лапках, круглая стеклянная колба (пар в ней рисует DeviceFx),
    # латунное горло и воронка-заборник сверху, сбоку — вентиль с маховичком.
    t = glass(114, "block/siphon")
    t = brass(115)   # заборник: тёмное горло и кольцо прорезей
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d < 2.2 or 4.2 <= d < 4.9:
                t.put(x, y, 0x14100A)
    t.save("block/siphon_top")
    m = Model({"particle": "arcanum:block/siphon_top", "glass": "arcanum:block/essence_jar_glass",
               "gleam": "arcanum:block/essence_jar_gleam", "top": "arcanum:block/siphon_top",
               "brass": "arcanum:block/crucible_brass"}, render_type="minecraft:translucent")
    B = "brass"
    lathe(m, [(0.0, 0.8, 5.2, 0.0, B, None, None, B), (0.8, 1.8, 4.5, 0.0, B, None, None, None),
              (1.8, 2.6, 3.6, 0.0, B, None, B, None)])
    for ang in (45, 135, 225, 315):
        radial(m, ang, (8 + 4.4, 0.0, 7.35), (8 + 6.1, 0.7, 8.65), B)
    for k in range(12):
        radial(m, k * 30 + 15, (8 + 4.4, 1.15, 7.75), (8 + 4.65, 1.5, 8.25), B, faces=("east", "up", "north", "south"))
    glass_lathe(m, [(2.6, 3.4, 3.1), (3.4, 4.4, 4.0), (4.4, 8.6, 4.5), (8.6, 9.6, 4.0), (9.6, 10.4, 3.1),
                    (10.4, 11.0, 2.2)], "glass", gleam="gleam")
    lathe(m, [(5.9, 6.5, 4.75, 4.4, B, None, B, B)])
    lathe(m, [(11.0, 11.8, 2.6, 0.0, B, None, None, B), (11.8, 12.6, 1.9, 0.0, B, None, None, None),
              (12.6, 13.2, 2.7, 1.6, B, B, None, B), (13.2, 13.9, 3.3, 2.4, B, B, B, None)])
    disc(m, 12.5, 12.65, 2.0, "top", faces=("up",))
    radial(m, 0, (8 + 3.6, 1.6, 7.45), (8 + 6.0, 2.5, 8.55), B)       # вентиль на востоке
    radial(m, 0, (8 + 5.1, 2.5, 7.75), (8 + 5.5, 3.2, 8.25), B)
    disc(m, 3.2, 3.45, 0.8, B, faces=("up", "down", "north", "south", "east", "west"), c=(8 + 5.3, 8))
    m.write("siphon")


SHARDITE = {"ignis": 0xE8572A, "aqua": 0x3A8FD8, "terra": 0x6B8E3A, "ventus": 0xE6E0A8, "ordo": 0xE9E9F5,
            "chaos": 0x4A3A5A}


def shardite():
    m = Model({"particle": "#crystal"}, parent="minecraft:block/block", render_type="minecraft:cutout")
    crystals = [((6.5, 0, 6.5), (9.5, 9, 9.5), (7.25, 9, 7.25), (8.75, 10.5, 8.75), ("y", 45, (8, 0, 8))),
                ((3.5, 0, 7), (5.5, 5.5, 9), (4, 5.5, 7.5), (5, 6.5, 8.5), ("z", 22.5, (4.5, 0, 8))),
                ((10.5, 0, 7), (12.5, 5, 9), (11, 5, 7.5), (12, 6, 8.5), ("z", -22.5, (11.5, 0, 8))),
                ((7, 0, 3.5), (9, 4.5, 5.5), (7.5, 4.5, 4), (8.5, 5.5, 5), ("x", -22.5, (8, 0, 4.5))),
                ((7, 0, 10.5), (9, 6.5, 12.5), (7.5, 6.5, 11), (8.5, 7.5, 12), ("x", 22.5, (8, 0, 11.5)))]
    for a, b, ta, tb, rot in crystals:
        m.box(a, b, "crystal", faces=SIDES + ("up",), rot=rot)
        m.box(ta, tb, "crystal", faces=SIDES + ("up",), rot=rot)
    m.data["textures"] = {"particle": "#crystal"}
    m.write("shardite_cluster")
    for e, c in SHARDITE.items():
        crystal(120 + len(e), ramp_from(c), f"block/{e}_shardite_crystal")
        out = model_out("block", f"{e}_shardite")
        out.write_text(json.dumps({"parent": "arcanum:block/shardite_cluster",
                                   "textures": {"crystal": f"arcanum:block/{e}_shardite_crystal"}}, indent=2) + "\n",
                       encoding="utf-8", newline="\n")



# ---------- Партия 3: Фокус-кузня, Эфирная лампа, Оберег чистоты, Тотем-поглотитель ----------

GLOW = {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}


def focus_forge():
    t = iron(131, 2, 3)   # верх: тёмное гнездо и рунное кольцо по кругу (квадратные рамки ушли)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d < 2.6:
                t.put(x, y, 0x0E0A18)
            elif d < 3.1:
                t.put(x, y, BRASS[4] if y < 8 else BRASS[2])
            elif 4.6 <= d < 5.3 and int((math.atan2(y - 7.5, x - 7.5) + math.pi) / (math.pi / 8)) % 2 == 0:
                t.put(x, y, RUNE[2])
    t.put(7, 7, RUNE[4])
    t.put(8, 8, RUNE[3])
    t.save("block/focus_forge_top")
    t = iron(132, 2, 3)
    for x in range(16):
        t.put(x, 3, IRON[5])
        t.put(x, 4, IRON[1])
    t.save("block/focus_forge_side")
    t = Tex(133)
    t.noise(STONE, 2, 3)
    t.save("block/focus_forge_bottom")
    m = Model({"particle": "arcanum:block/focus_forge_side", "top": "arcanum:block/focus_forge_top",
               "side": "arcanum:block/focus_forge_side", "stone": "arcanum:block/focus_forge_bottom",
               "brass": "arcanum:block/crucible_brass", "crystal": "arcanum:block/aural_crystal"})
    # Силуэт (п. 4.106): круглая каменная стопа, точёная шейка-«рюмка», рабочее лицо наковальни с круглым рогом
    # (ступенчатый конус) и пяткой; в лице — латунное гнездо печати; над ним на латунной дуге-кронштейне висит
    # кольцо с линзой-кристаллом.
    S, B = "side", "brass"
    lathe(m, [(0.0, 1.2, 6.8, 0.0, "stone", None, "stone", "stone"), (1.2, 2.0, 5.8, 0.0, S, None, S, None),
              (2.0, 3.0, 4.3, 0.0, S, None, None, None), (3.0, 4.2, 3.3, 0.0, S, None, None, None),
              (4.2, 5.6, 2.9, 0.0, S, None, None, None), (5.6, 6.4, 3.4, 0.0, S, None, None, None),
              (6.4, 7.0, 4.3, 0.0, S, None, S, None)])
    lathe(m, [(4.6, 5.2, 3.2, 2.5, B, None, B, B)])
    m.box((2.5, 7, 3.5), (13.5, 10, 12.5), {f: S for f in SIDES} | {"up": "top", "down": S}, uv={"up": [2.5, 3.5, 13.5, 12.5]})
    for (x0, x1, h, w) in ((1.4, 2.5, 2.6, 3.6), (0.2, 1.4, 2.0, 2.8), (-0.9, 0.2, 1.4, 2.0), (-1.8, -0.9, 0.9, 1.2),
                           (-2.4, -1.8, 0.5, 0.6)):   # рог: ступени конуса к западу, чуть задран кверху
        y1 = 10 - (3 - h) * 0.25
        m.box((x0, y1 - h, 8 - w / 2), (x1, y1, 8 + w / 2), S)
    m.box((13.5, 7.8, 4.5), (15.0, 10, 11.5), S)    # пятка
    lathe(m, [(10.0, 10.5, 2.7, 1.9, B, B, B, None)], n=12)
    arcane_ring(m, 10.8, 2.6, "gold", t=0.5)
    # Латунный кронштейн дугой: стойка у пятки, плечо к центру, кольцо-оправа линзы.
    lathe(m, [(10.0, 15.2, 0.45, 0.0, B, None, None, None), (10.0, 10.6, 0.75, 0.0, B, None, B, None)], n=8, c=(12.6, 3.2))
    for (x0, y0, x1, y1) in ((11.9, 15.0, 13.1, 15.8), (10.4, 15.3, 12.0, 16.0), (9.6, 15.0, 10.6, 15.7)):
        m.box((x0, y0, 2.8), (x1, y1, 3.6), B)
    m.box((9.6, 15.0, 3.6), (10.4, 15.6, 5.6), B)
    lathe(m, [(14.9, 15.4, 2.2, 1.6, B, B, B, B)], n=12)
    # линза — золотой кристалл двойной пирамидой (полосатый куб читался штрихкодом); рунные плашки на боках
    # наковальни светились жёлтыми окнами — их нет, свет даёт гнездо
    hover_crystal(m, 8, 15.1, 8, 1.3, arcane_key(m, "gold"))
    arcane_motes(m, "gold", 3, above=0.5)
    m.write("focus_forge")


def sigil_table():
    """Стол печатей (п. 4.68): каменная тумба с латунными поясами под столешницей из тёмного дерева; в столешницу врезан
    каменный рунный круг на десять гнёзд. Над кругом на латунных рогатинах лежит посох с кристаллом в навершии, вокруг —
    карточки печатей со светящимися рунами и свеча."""
    t = Tex(151)
    t.noise(DEEP, 2, 3)
    K = t.k
    for Y in range(t.H):
        for X in range(t.W):
            x, y = (X + 0.5) / K, (Y + 0.5) / K
            d = math.hypot(x - 8, y - 8)
            if 6.2 <= d < 6.9:
                t.fput(X, Y, RUNE[2] if d < 6.55 else RUNE[1])
            elif 2.9 <= d < 3.35:
                t.fput(X, Y, RUNE[1])
            elif 3.35 <= d < 6.2:
                k10 = (math.atan2(y - 8, x - 8) + math.pi / 2) / (2 * math.pi) * 10 + 0.5
                if abs(k10 - round(k10)) < 0.035 * 6.2 / d:  # спицы между гнёздами
                    t.fput(X, Y, mix(t.fget(X, Y), RUNE[1], 0.6))
            elif d < 1.3:
                t.fput(X, Y, RUNE[3] if d < 0.6 else RUNE[2])
    for i in range(10):  # гнёзда — латунные клетки с тёмной серединой
        a = -math.pi / 2 + 2 * math.pi * i / 10
        cx, cy = 8 + 4.8 * math.cos(a), 8 + 4.8 * math.sin(a)
        X0, Y0 = int(round(cx * K)) - K, int(round(cy * K)) - K
        for dy in range(2 * K):
            for dx in range(2 * K):
                edge = dx in (0, 2 * K - 1) or dy in (0, 2 * K - 1)
                t.fput(X0 + dx, Y0 + dy, (BRASS[4] if dx + dy < 2 * K else BRASS[1]) if edge else RUNE[0])
        t.fput(X0 + K - 1, Y0 + K - 1, RUNE[3])
    for i in range(16):
        for (x, y) in ((i, 0), (i, 15), (0, i), (15, i)):
            t.put(x, y, WOOD[2] if (x + y) % 3 else WOOD[3])
    t.frame(1, 1, 15, 15, BRASS[4], BRASS[1])
    t.save("block/sigil_table_top")
    t = dark_planks(152)
    for x in range(16):
        t.put(x, 3, BRASS[4])
        t.put(x, 5, BRASS[2])
    for x in (3, 12):
        t.rivet(x, 4, BRASS)
    t.save("block/sigil_table_side")
    m = Model({"particle": "arcanum:block/sigil_table_side", "top": "arcanum:block/sigil_table_top",
               "side": "arcanum:block/sigil_table_side", "wood": "arcanum:block/dark_planks",
               "leg": "arcanum:block/dark_planks_vertical", "stone": "arcanum:block/focus_forge_bottom",
               "brass": "arcanum:block/crucible_brass", "parchment": "arcanum:block/parchment",
               "crystal": "arcanum:block/aural_crystal", "wax": "arcanum:block/candle_wax", "flame": "arcanum:block/candle_flame"})
    # тумба: каменная стопа, латунная плита, ступень, столб с двумя поясами, капитель
    m.box((2, 0, 2), (14, 2, 14), "stone", cull=("down",))
    m.box((1.5, 2, 1.5), (14.5, 2.75, 14.5), "brass", faces=SIDES + ("up",))
    m.box((3.5, 2.75, 3.5), (12.5, 4, 12.5), "wood")
    m.box((5.5, 4, 5.5), (10.5, 10, 10.5), "leg", faces=SIDES)
    for y in (5.5, 8.0):
        m.box((5.25, y, 5.25), (10.75, y + 0.75, 10.75), "brass", faces=SIDES + ("up", "down"))
    m.box((4, 9.5, 4), (12, 10.25, 12), "wood", faces=SIDES + ("down",))
    # столешница с рунным кругом и латунными уголками; спереди — светящаяся руна
    m.box((0, 10.25, 0), (16, 12.75, 16), {f: ("top" if f == "up" else "side") for f in SIDES + ("up", "down")})
    for (x, z) in ((-0.25, -0.25), (13.75, -0.25), (-0.25, 13.75), (13.75, 13.75)):
        m.box((x, 12.25, z), (x + 2.5, 13, z + 2.5), "brass", faces=SIDES + ("up",))
    arcane_rune(m, (5.5, 10.75, -0.3), (10.5, 12.25, 0.0), "gold")
    # рогатины и посох поперёк стола: древко, окованный конец, навершие с кристаллом
    for x0 in (2.5, 12.5):
        m.box((x0, 12.75, 7.25), (x0 + 1, 15, 8.75), "brass")
        m.box((x0 - 0.25, 14.5, 6.5), (x0 + 1.25, 16.25, 7.25), "brass")
        m.box((x0 - 0.25, 14.5, 8.75), (x0 + 1.25, 16.25, 9.5), "brass")
    m.box((0.5, 15, 7.4), (13.75, 16.2, 8.6), "wood")
    m.box((0.0, 15.2, 7.6), (0.5, 16.0, 8.4), "brass")
    m.box((13.75, 14.6, 7.0), (15.25, 16.6, 9.0), "brass")
    glow_box(m, (15.25, 15.1, 7.5), (16.5, 16.1, 8.5), "crystal")
    # кристалл в середине круга, под посохом
    glow_box(m, (7.25, 12.75, 7.25), (8.75, 13.75, 8.75), "crystal", rot=("y", 45, (8, 13.25, 8)))
    # карточки печатей с рунами разных цветов
    for (x, z, ang, col) in ((1.6, 1.6, 22.5, "violet"), (11.8, 1.4, -22.5, "cyan"), (1.4, 11.6, -22.5, "gold")):
        pivot = (x + 1.2, 12.85, z + 1.45)
        m.box((x, 12.75, z), (x + 2.4, 12.95, z + 2.9), "parchment", faces=("up",) + SIDES, rot=("y", ang, pivot),
              uv={"up": [3, 3, 7.8, 8.8]})
        glow_box(m, (x + 0.8, 12.95, z + 0.95), (x + 1.6, 13.1, z + 1.95), arcane_key(m, col), rot=("y", ang, pivot),
                 faces=("up",) + SIDES, full_uv=True)
    # свеча в заднем углу
    m.box((12.6, 12.75, 12.4), (14.1, 15.25, 13.9), "wax")
    flame = len(m.elements)
    m.box((13.0, 15.25, 12.8), (13.7, 16.4, 13.5), "flame", shade=False)
    m.elements[flame]["neoforge_data"] = dict(GLOW)
    m.write("sigil_table")


def ether_lamp():
    t = Tex(141)
    core = [0x3A6AA8, 0x5AA0E0, 0x8AD0F8, 0xC0ECFF, 0xF0FCFF]
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            t.put(x, y, core[max(0, min(4, int(4.6 - d * 0.55 + t.rnd.random() * 0.5)))])
    t.save("block/ether_lamp_core")
    glass(142, "block/ether_lamp_glass", gleam=(6,))
    m = Model({"particle": "arcanum:block/ether_lamp_core", "brass": "arcanum:block/crucible_brass",
               "glass": "arcanum:block/essence_jar_glass", "gleam": "arcanum:block/essence_jar_gleam",
               "core": "arcanum:block/ether_lamp_core", "iron": "arcanum:block/focus_forge_side"},
              render_type="minecraft:translucent")
    # Силуэт (п. 4.106): точёное латунное подножие, круглый стеклянный шар-плафон в латунных воротниках, внутри —
    # парящий кристалл двойной пирамидой; купол-крышка с навершием и кольцом для подвеса.
    B = "brass"
    lathe(m, [(0.0, 0.8, 4.6, 0.0, B, None, B, B), (0.8, 1.6, 3.7, 0.0, B, None, None, None),
              (1.6, 2.3, 2.7, 0.0, "iron", None, None, None), (2.3, 3.0, 1.9, 0.0, "iron", None, None, None),
              (3.0, 3.6, 3.5, 0.0, B, None, B, None)])
    for ang in (45, 135, 225, 315):
        radial(m, ang, (8 + 3.6, 0.0, 7.4), (8 + 5.1, 0.6, 8.6), B)
    glass_lathe(m, [(3.6, 4.4, 3.3), (4.4, 5.4, 4.0), (5.4, 8.2, 4.4), (8.2, 9.2, 4.0), (9.2, 10.0, 3.3)], "glass",
                gleam="gleam")
    for (h, y0, y1) in ((0.6, 4.6, 5.4), (1.15, 5.4, 6.2), (1.55, 6.2, 8.0), (1.15, 8.0, 8.8), (0.6, 8.8, 9.6)):
        glow_box(m, (8 - h, y0, 8 - h), (8 + h, y1, 8 + h), "core", rot=("y", 45, (8, 7, 8)), full_uv=True)
    fx_spin(m, 5)
    lathe(m, [(10.0, 10.6, 3.6, 0.0, B, None, None, B), (10.6, 11.4, 2.9, 0.0, B, None, None, None),
              (11.4, 12.1, 2.0, 0.0, "iron", None, None, None), (12.1, 12.7, 1.1, 0.0, B, None, B, None)])
    lathe(m, [(12.7, 13.3, 0.6, 0.0, B, None, B, None)], n=8)
    hoop(m, 8, 14.2, 8, 0.85, 0.32, B, n=10, axis="x")
    arcane_motes(m, "cyan", 2, above=0.25)
    m.write("ether_lamp")


def purity_ward():
    t = Tex(151)   # бледный камень без светлой жилы — она стояла на каждой плите колонны полосой
    t.noise(PALE, 3, 4)
    for x in range(16):
        t.put(x, 0, PALE[5])
        t.put(x, 15, PALE[1])
    t.save("block/purity_ward")
    t = Tex(152)   # верх ступеней — круговые бороздки
    t.noise(PALE, 3, 4)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if 5.6 <= d < 6.2 or 3.4 <= d < 3.9:
                t.put(x, y, PALE[1])
            elif 6.2 <= d < 6.6 or 3.9 <= d < 4.3:
                t.put(x, y, PALE[5])
    t.save("block/purity_ward_top")
    crystal(153, [0x2A5A70, 0x4A8AA8, 0x7AC0D8, 0xA8E0F0, 0xD8F4FC, 0xF8FFFF], "block/purity_crystal")
    m = Model({"particle": "arcanum:block/purity_ward", "side": "arcanum:block/purity_ward",
               "top": "arcanum:block/purity_ward_top", "brass": "arcanum:block/crucible_brass",
               "crystal": "arcanum:block/purity_crystal"})
    # Силуэт (п. 4.106): круглые ступени, сужающаяся колонна с голубыми рунами, латунный пояс и капитель,
    # каменная чаша с латунным ободом; в чаше — друза: высокий кристалл и четыре наклонённых наружу.
    B, S = "brass", "side"
    lathe(m, [(0.0, 1.0, 6.0, 0.0, S, None, "top", "top"), (1.0, 2.0, 5.0, 0.0, S, None, "top", None),
              (2.0, 3.0, 3.5, 0.0, S, None, None, None), (3.0, 6.0, 3.25, 0.0, S, None, None, None),
              (6.0, 9.2, 3.0, 0.0, S, None, None, None), (9.2, 10.8, 2.8, 0.0, S, None, None, None)])
    lathe(m, [(5.6, 6.3, 3.5, 2.6, B, None, B, B), (10.8, 11.6, 3.7, 0.0, B, None, None, B)])
    lathe(m, [(11.6, 12.4, 4.4, 0.0, S, None, None, S), (12.4, 12.9, 4.7, 3.7, B, B, B, None)])
    disc(m, 12.0, 12.45, 4.0, "top", faces=("up",))
    for ang in (0, 90, 180, 270):
        glow_box(m, (8 + 3.24, 7.0, 7.3), (8 + 3.4, 8.8, 8.7), arcane_key(m, "rune_cyan"), rot=("y", ang, (8, 7, 8)),
                 faces=("east",), full_uv=True)
    m.box((6.4, 12.3, 6.4), (9.6, 15.0, 9.6), "crystal", rot=("y", 45, (8, 12.3, 8)))
    m.box((7.0, 15.0, 7.0), (9.0, 16.0, 9.0), "crystal", rot=("y", 45, (8, 12.3, 8)))
    m.box((7.5, 16.0, 7.5), (8.5, 16.6, 8.5), "crystal", rot=("y", 45, (8, 12.3, 8)))
    for k, (axis, s) in enumerate((("z", 1), ("z", -1), ("x", 1), ("x", -1))):
        hgt = 2.6 if k % 2 == 0 else 2.0
        if axis == "z":
            x = 8 + s * 2.6
            m.box((x - 0.6, 12.3, 7.4), (x + 0.6, 12.3 + hgt, 8.6), "crystal", rot=("z", -s * 22.5, (x, 12.3, 8)))
        else:
            z = 8 + s * 2.6
            m.box((7.4, 12.3, z - 0.6), (8.6, 12.3 + hgt, z + 0.6), "crystal", rot=("x", s * 22.5, (8, 12.3, z)))
    arcane_ring(m, 9.0, 5.5, "cyan")
    arcane_motes(m, "cyan", 2, above=0.5)
    m.write("purity_ward")


def absorber_totem():
    # Тотем-поглотитель (п. 4.106): точёный резной столб на корнях-когтях, в пазах между ярусами — жилы Скверны
    # (тёмные, у полного — светятся), на макушке четыре деревянных когтя держат шар пустоты. Резной лик с
    # квадратными глазами ушёл: читался маской.
    for name, seed, lit in (("block/absorber_totem_side", 161, False), ("block/absorber_totem_side_full", 162, True)):
        t = Tex(seed)   # дерево ровным крапом (столбцы волокна на каждой плите складывались в клёпки бочки), сучки
        for x in range(16):
            for y in range(16):
                v = 3 + (1 if t.rnd.random() < 0.18 else 0) - (1 if t.rnd.random() < 0.14 else 0)
                t.put(x, y, WOOD[v])
        for (x, y) in ((4, 5), (11, 11)):
            t.put(x, y, WOOD[0])
            t.put(x + 1, y, WOOD[1])
        t.save(name)
    for name, lit in (("block/absorber_vein", False), ("block/absorber_vein_full", True)):
        t = Tex(164 if lit else 165)
        pal = (0x5A1A80, 0x9A3AC8, 0xD080FF) if lit else (0x140A1A, 0x22122A, 0x34183E)
        for y in range(16):
            for x in range(16):
                t.put(x, y, pal[t.rnd.choice((0, 1, 1, 2))])
        t.save(name)
        t = Tex(166 if lit else 167)
        for y in range(16):
            for x in range(16):
                d = math.hypot(x - 5.5, y - 5.5)
                c = (0xF0D0FF, 0xC070F0, 0x8A30C0, 0x4A1270) if lit else (0x6A4A80, 0x3A2450, 0x22122E, 0x120818)
                t.put(x, y, c[min(3, int(d / 3.2))])
        t.save(name.replace("vein", "orb"))
    t = dark_planks(163)
    t.save("block/absorber_totem_top")
    for name, side, lit in (("absorber_totem", "absorber_totem_side", False), ("absorber_totem_full", "absorber_totem_side_full", True)):
        suf = "_full" if lit else ""
        m = Model({"particle": "arcanum:block/" + side, "side": "arcanum:block/" + side,
                   "top": "arcanum:block/absorber_totem_top", "brass": "arcanum:block/crucible_brass",
                   "vein": "arcanum:block/absorber_vein" + suf, "orb": "arcanum:block/absorber_orb" + suf})
        S, B = "side", "brass"
        lathe(m, [(0.0, 0.9, 5.3, 0.0, S, None, "top", S), (0.9, 2.2, 4.6, 0.0, S, None, S, None),
                  (3.0, 6.0, 4.5, 0.0, S, None, S, S), (6.8, 9.6, 4.2, 0.0, S, None, S, S),
                  (10.4, 12.4, 3.9, 0.0, S, None, None, S), (12.4, 13.2, 4.4, 0.0, S, None, "top", S)])
        start = len(m.elements)
        lathe(m, [(2.2, 3.0, 4.05, 0.0, "vein", None, None, None), (6.0, 6.8, 3.8, 0.0, "vein", None, None, None),
                  (9.6, 10.4, 3.55, 0.0, "vein", None, None, None)])
        if lit:
            for e in m.elements[start:]:
                e["shade"] = False
                e["neoforge_data"] = dict(GLOW)
        lathe(m, [(5.7, 6.1, 4.7, 4.2, B, None, B, B), (9.3, 9.7, 4.4, 3.9, B, None, B, B)])
        for ang in (45, 135, 225, 315):   # корни-когти
            radial(m, ang, (8 + 3.8, 0.0, 7.2), (8 + 6.2, 1.3, 8.8), S)
            radial(m, ang, (8 + 5.8, 0.0, 7.45), (8 + 7.3, 0.7, 8.55), S)
            radial(m, ang, (8 + 3.4, 1.3, 7.4), (8 + 4.9, 2.6, 8.6), S)
        for ang in (0, 90, 180, 270):     # когти на макушке держат шар
            radial(m, ang, (8 + 3.1, 13.2, 7.35), (8 + 4.1, 14.8, 8.65), S)
            radial(m, ang, (8 + 2.7, 14.8, 7.45), (8 + 3.7, 16.0, 8.55), S)
            radial(m, ang, (8 + 2.0, 16.0, 7.55), (8 + 3.0, 16.8, 8.45), S)
            radial(m, ang, (8 + 1.6, 16.8, 7.7), (8 + 2.3, 17.3, 8.3), B)
        start = len(m.elements)
        lathe(m, [(13.4, 13.9, 1.4, 0.0, "orb", None, None, "orb"), (13.9, 14.6, 2.1, 0.0, "orb", None, None, None),
                  (14.6, 15.8, 2.4, 0.0, "orb", None, None, None), (15.8, 16.5, 2.1, 0.0, "orb", None, None, None),
                  (16.5, 17.0, 1.4, 0.0, "orb", None, "orb", None)], n=12)
        if lit:
            for e in m.elements[start:]:
                e["shade"] = False
                e["neoforge_data"] = dict(GLOW)
        arcane_motes(m, "violet", 2, above=1.0)
        m.write(name)



# ---------- Часть 3, партия A: блоки мира — Серебрянник, Скверна, руды, камни Изнанки ----------

SILVER_BARK = [0x3E424C, 0x5C626E, 0x7E8490, 0xA0A6B2, 0xC2C8D2, 0xE2E6EE]
SILVER_WOOD = [0x5E5A6E, 0x7C7890, 0x9C98AE, 0xB8B4C8, 0xD2CEDE, 0xEAE8F2]
SILVER_PLANK = [0x5A5262, 0x7A7082, 0x9A90A0, 0xB8AEBA, 0xD2CAD2, 0xE8E2E8]
SILVER_LEAF = [0x22383C, 0x345456, 0x4E7874, 0x6E9C94, 0x94C0B6, 0xC8EAE2]
CORRUPT = [0x1E1026, 0x34183E, 0x4E2458, 0x6A3476, 0x8C4A98, 0xB46CC0]
CORRUPT_GRASS = [0x2A2030, 0x3E2E46, 0x54405C, 0x6C5274, 0x86688C, 0xA084A6]
DIRT = [0x3E2A1C, 0x553A26, 0x6E4C32, 0x86603F, 0x9C7450, 0xB08A64]
GREY = [0x3C3C3C, 0x545454, 0x6A6A6A, 0x7E7E7E, 0x929292, 0xA8A8A8]
DEEP = [0x1E1E22, 0x2C2C32, 0x3A3A42, 0x484850, 0x585862, 0x6A6A74]
LILAC = [0x4A4458, 0x625C72, 0x7C7690, 0x9690A8, 0xB0AAC0, 0xCAC4D8]
MOSS = [0x123A36, 0x1E524A, 0x2C6C60, 0x3E8878, 0x56A490, 0x7EC4AE]


def blotches(t, pal, n, sizes=(1, 2, 2, 3), idx=(2, 4)):
    """Пятна на камне: горизонтально вытянутые, у каждого свет сверху и тень снизу — камень выглядит бугристым."""
    for _ in range(n):
        x, y = t.rnd.randrange(16), t.rnd.randrange(16)
        w = t.rnd.choice(sizes)
        k = t.rnd.choice(idx)
        for dx in range(w):
            xx = (x + dx) % 16
            t.put(xx, y, pal[k])
            if k >= 3:
                t.put(xx, (y - 1) % 16, pal[min(5, k + 1)] if dx < w - 1 else pal[k])
                t.put(xx, (y + 1) % 16, pal[max(0, k - 2)])
            if w == 3 and dx == 1:
                t.put(xx, (y + 1) % 16, pal[max(0, k - 1)])


def stone_base(seed, pal):
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    hm = bumps(r, N, N, 16 * K * K, 1.0 * K, 2.4 * K, 0.9) + bumps(r, N, N, 20 * K * K, 0.5 * K, 0.9 * K, 0.3)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.3), pal, 2, 3, strength=1.3)
    return t


def deepslate_base(seed):
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    ys, xs = np.mgrid[0:N, 0:N]
    hm = np.sin(ys * (2 * math.pi / (4 * K)) + xs * (2 * math.pi / N)) * 0.5 + bumps(r, N, N, 10 * K * K, 0.8 * K, 1.6 * K, 0.5)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.25), DEEP, 2, 3, strength=1.3)
    return t


def ore_spot(t, x, y, pal, shape=("##.", "###", ".#.")):
    """Вкрапление: светлый край сверху слева, тень снизу справа, тёмная кайма."""
    cells = [(x + dx, y + dy) for dy, row in enumerate(shape) for dx, ch in enumerate(row) if ch == "#"]
    on = set(cells)
    for (cx, cy) in cells:
        for (nx, ny) in ((cx + 1, cy), (cx, cy + 1), (cx + 1, cy + 1)):
            if (nx, ny) not in on:
                t.put(nx % 16, ny % 16, pal[0])
    for (cx, cy) in cells:
        top = (cx, cy - 1) not in on
        left = (cx - 1, cy) not in on
        bottom = (cx, cy + 1) not in on
        c = pal[4] if top and left else pal[3] if top or left else pal[1] if bottom else pal[2]
        t.put(cx % 16, cy % 16, c)


def leaves(seed, pal, name, holes=0.16, sparkle=None, n=26, rmin=0.9, rmax=1.6):
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    hm = bumps(r, N, N, n * K * K, rmin * K, rmax * K, 1.0, sign=1)
    hm2 = hm + rnd_field(r, N, N, 0.6)
    mask = (hm2 > np.quantile(hm2, holes)).astype(float)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.3), pal, 2, 3, strength=1.7, alpha=mask)
    if sparkle:
        for _ in range(4 * K):
            x, y = r.randrange(N), r.randrange(N)
            if mask[y, x]:
                t.fput(x, y, sparkle)
    t.save(name)
    return t


def bark(seed, pal, name, glow=None, glints=None):
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    phase = [r.random() * 6 for _ in range(16)]
    hm = np.zeros((N, N))
    for x in range(N):
        for y in range(N):
            hm[y, x] = math.sin(x * 2.2 / K + math.sin(y * 0.4 / K + phase[x // (4 * K)]) * 0.8) * 0.6
    fissures = []
    for _ in range(6 * K):
        x, y, n = r.randrange(N), r.randrange(N), r.randint(3 * K, 6 * K)
        for k in range(n):
            hm[(y + k) % N, x] -= 1.2
            fissures.append((x, (y + k) % N))
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.3), pal, 2, 3, strength=1.4, relief=0.9)
    if glow:
        for (x, y) in fissures[: len(fissures) // 2]:
            t.fput(x, y, glow)
    if glints:
        for _ in range(3 * K):
            t.fput(r.randrange(N), r.randrange(N), glints)
    t.save(name)
    return t


def world_blocks():
    # --- Серебрянник ---
    bark(201, SILVER_BARK, "block/silverwood_log", glints=0xBFF4FF)
    t = Tex(202)
    for x in range(16):
        col = 3 if x % 3 else 2
        for y in range(16):
            t.put(x, y, SILVER_WOOD[col + (1 if t.rnd.random() < 0.1 else 0)])
    t.save("block/stripped_silverwood_log")
    for name, barked in (("block/silverwood_log_top", True), ("block/stripped_silverwood_log_top", False)):
        t = Tex(203 if barked else 204)
        for y in range(16):
            for x in range(16):
                d = math.hypot(x - 7.5, y - 7.5) * (0.92 + 0.16 * t.rnd.random())
                ringc = SILVER_PLANK[4] if int(d * 0.8) % 2 == 0 else SILVER_PLANK[3]
                if d < 1.6:
                    ringc = SILVER_PLANK[2]
                t.put(x, y, ringc)
        if barked:
            t.frame(0, 0, 16, 16, SILVER_BARK[3], SILVER_BARK[1])
            for i in range(0, 16, 3):
                t.put(i, 0, SILVER_BARK[4])
                t.put(15, i, SILVER_BARK[2])
        else:
            t.frame(0, 0, 16, 16, SILVER_WOOD[5], SILVER_WOOD[2])
        t.save(name)
    t = Tex(205)
    for board in range(4):
        seam = (board * 7 + 3) % 16
        base = 3 if board % 2 == 0 else 2
        for y in range(board * 4, board * 4 + 4):
            for x in range(16):
                v = base + (1 if t.rnd.random() < 0.1 else 0)
                if y == board * 4 + 3:
                    v = 1
                if x == seam and y != board * 4 + 3:
                    v = 1
                t.put(x, y, SILVER_PLANK[v])
        for _ in range(3):  # волокно: тёмные штрихи вдоль доски
            x, y = t.rnd.randrange(16), board * 4 + t.rnd.randrange(0, 3)
            for dx in range(t.rnd.randint(3, 6)):
                if (x + dx) % 16 != seam:
                    t.put((x + dx) % 16, y, SILVER_PLANK[base - 1])
    t.save("block/silverwood_planks")
    leaves(206, SILVER_LEAF, "block/silverwood_leaves", sparkle=SILVER_LEAF[5])
    t = Tex(207)
    t.pattern(3, 1, ["...##.##..",
                     "..#LL#LL#.",
                     ".#LLlLLlL#",
                     ".#LlLLLlL#",
                     "..#LLlLL#.",
                     "...##S##..",
                     ".....S....",
                     "....sS....",
                     ".....Ss...",
                     ".....S....",
                     "....sS....",
                     ".....S....",
                     "...s.S.s..",
                     "....sss...",
                     ], {"#": SILVER_LEAF[1], "L": SILVER_LEAF[3], "l": SILVER_LEAF[4], "S": SILVER_BARK[4], "s": SILVER_BARK[2]})
    t.put(6, 3, 0xE8FFFF)
    t.save("block/silverwood_sapling")

    # --- Скверна ---
    t = Tex(211)
    t.noise(CORRUPT_GRASS, 2, 3)
    for _ in range(4):  # прожилки Скверны
        x, y = t.rnd.randrange(16), t.rnd.randrange(16)
        for i in range(5):
            t.put((x + i) % 16, (y + (i // 2) * t.rnd.choice((1, -1))) % 16, CORRUPT[4] if i % 2 else CORRUPT[3])
    t.save("block/corrupted_grass_top")
    t = Tex(212)
    t.noise(DIRT, 2, 3)
    for _ in range(6):
        t.put(t.rnd.randrange(16), t.rnd.randrange(5, 16), CORRUPT[3])
    for x in range(16):
        depth = 3 + (1 if t.rnd.random() < 0.45 else 0) + (1 if t.rnd.random() < 0.15 else 0)
        for y in range(depth):
            t.put(x, y, CORRUPT_GRASS[t.rnd.choice((2, 3, 4))])
        t.put(x, depth, CORRUPT_GRASS[1])
    t.save("block/corrupted_grass_side")
    leaves(213, CORRUPT, "block/corrupted_leaves", holes=0.2, sparkle=CORRUPT[5])
    bark(214, [mix(0x1A1418, c, 0.55) for c in CORRUPT], "block/corrupted_log", glow=CORRUPT[5])
    t = Tex(215)
    for y in range(16):
        for x in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5))
            t.put(x, y, mix(0x1A1418, CORRUPT[2 if int(d) % 2 else 1], 0.6))
    t.rect(6, 6, 10, 10, CORRUPT[4])
    t.rect(7, 7, 9, 9, CORRUPT[5])
    t.frame(0, 0, 16, 16, mix(0x1A1418, CORRUPT[1], 0.4), 0x100C10)
    t.save("block/corrupted_log_top")
    t = Tex(216)
    t.noise(CORRUPT, 2, 2)
    for _ in range(7):  # пузыри
        x, y = t.rnd.randrange(1, 14), t.rnd.randrange(1, 14)
        t.put(x, y, CORRUPT[5])
        t.put(x + 1, y, CORRUPT[4])
        t.put(x, y + 1, CORRUPT[4])
        t.put(x + 1, y + 1, CORRUPT[1])
    t.save("block/corrupted_ooze")

    # --- Руды ---
    salt = [0x6A5A5E, 0xB8A4A8, 0xDCCCCE, 0xF0E4E4, 0xFFFFFF]
    spots = [(2, 2), (9, 3), (5, 8), (11, 10), (2, 12)]
    for name, deep in (("block/salt_ore", False), ("block/deepslate_salt_ore", True)):
        t = deepslate_base(221) if deep else stone_base(221, GREY)
        for (x, y) in spots:
            ore_spot(t, x, y, salt, ("##", "##"))
        t.save(name)
    t = deepslate_base(222)
    star = [0x2A2A3A, 0x8A7A40, 0xD8C060, 0xFFF2A0, 0xFFFFFF]
    for (x, y) in ((3, 3), (10, 5), (6, 10), (12, 12)):
        ore_spot(t, x, y, star, (".#.", "###", ".#."))
    t.put(1, 9, star[3])
    t.put(14, 1, star[3])
    t.save("block/star_ore")
    t = stone_base(223, GREY)
    cinnabar = [0x3A1010, 0x8A2418, 0xC83A28, 0xE86048, 0xF89880]
    for (x, y) in ((2, 3), (10, 2), (6, 9), (12, 11)):
        ore_spot(t, x, y, cinnabar)
    for (x, y) in ((8, 6), (3, 13), (14, 7)):  # капли ртути
        t.put(x, y, 0xE8ECF4)
        t.put(x + 1, y, 0xA0A8B8)
        t.put(x, y + 1, 0x707888)
    t.save("block/mercury_stone")

    # --- Камни Изнанки ---
    t = stone_base(231, LILAC)
    for _ in range(4):
        x, y = t.rnd.randrange(16), t.rnd.randrange(16)
        for i in range(4):
            t.put((x + i) % 16, (y + i // 2) % 16, LILAC[0])
    t.save("block/underside_stone")
    t = Tex(232)
    t.noise(MOSS, 2, 3)
    for _ in range(6):
        t.put(t.rnd.randrange(16), t.rnd.randrange(16), MOSS[5])
    for _ in range(3):
        t.put(t.rnd.randrange(16), t.rnd.randrange(16), 0xBFF4FF)
    t.save("block/underside_moss_top")
    t = stone_base(233, LILAC)
    for x in range(16):
        depth = 2 + (1 if t.rnd.random() < 0.5 else 0) + (2 if t.rnd.random() < 0.15 else 0)
        for y in range(depth):
            t.put(x, y, MOSS[t.rnd.choice((2, 3, 4))])
        t.put(x, depth, MOSS[1])
    t.save("block/underside_moss_side")
    t = Tex(234)
    t.noise(STONE, 1, 2)
    blotches(t, STONE, 20, idx=(0, 3))
    for _ in range(3):  # эфирные жилы
        x, y = t.rnd.randrange(16), t.rnd.randrange(16)
        for i in range(7):
            x += t.rnd.choice((-1, 0, 1))
            y += 1
            t.put(x % 16, y % 16, RUNE[2] if i % 3 else RUNE[3])
    t.save("block/ether_stone")
    t = stone_base(235, GREY)
    t.frame(1, 1, 15, 15, GREY[5], GREY[1])
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if 3.2 < d < 4.6:
                t.put(x, y, RUNE[2] if (x + y) % 3 else RUNE[3])
    t.put(7, 7, RUNE[4])
    t.put(8, 8, RUNE[3])
    t.save("block/node_stone")



# ---------- блоки мира подробнее (п. 4.64) ----------
# Руды раньше — квадратики 2×2 в заданных точках («горошек» сеткой); теперь — неровные самородки разной величины,
# разбросанные без сетки, с бликом сверху слева, тенью снизу справа и тёмной каймой, утопленной в камень. Камень
# и мох Изнанки — с рельефом, трещинами и пятнами; торцы брёвен — кольца с волнистостью, трещины и кора; слизь —
# круглые пузыри; цветы — со стеблем, листьями и тенями лепестков.

def _spread_points(rnd, n, min_d, N=16, tries=400, margin=0):
    pts = []
    for _ in range(tries):
        if len(pts) >= n:
            break
        x, y = rnd.uniform(margin, N - margin), rnd.uniform(margin, N - margin)
        ok = True
        for (px_, py_) in pts:
            dx = min(abs(x - px_), N - abs(x - px_))
            dy = min(abs(y - py_), N - abs(y - py_))
            if dx * dx + dy * dy < min_d * min_d:
                ok = False
                break
        if ok:
            pts.append((x, y))
    return pts


def _ore_blob(rnd, cx, cy, size, N=16, taken=None):
    """Округлое пятно примерно из size пикселей: овал случайной вытянутости и наклона с неровным краем
    (с заворотом краёв текстуры); клетки, уже занятые другими пятнами, пропускаются."""
    ang = rnd.uniform(0, math.pi)
    stretch = rnd.uniform(1.0, 1.6)
    r0 = math.sqrt(size / math.pi)
    ca, sa = math.cos(ang), math.sin(ang)
    cand = []
    for dy in range(-4, 5):
        for dx in range(-4, 5):
            x, y = math.floor(cx) + dx, math.floor(cy) + dy
            ux, uy = x + 0.5 - cx, y + 0.5 - cy
            u, v = ux * ca + uy * sa, -ux * sa + uy * ca
            d = math.hypot(u / stretch, v * stretch ** 0.5) + rnd.uniform(-0.25, 0.25)
            cand.append((d, (x % N, y % N)))
    cand.sort()
    cells = set()
    for d, p in cand:
        if len(cells) >= size:
            break
        if taken is None or p not in taken:
            cells.add(p)
    return cells


def ore_nuggets(t, pal, count, sizes, seed, min_d=4.2, glint=None, rim_k=0.6):
    """Самородки руды на готовом камне: pal — 5 тонов (кайма, тень, середина, свет, блик)."""
    rnd = random.Random(seed)
    N = t.W
    taken = set()
    for (cx, cy) in _spread_points(rnd, count, min_d, N):
        cells = _ore_blob(rnd, cx, cy, rnd.randint(*sizes), N, taken)
        taken |= cells
        # кайма: камень вокруг темнее, сильнее снизу справа (самородок утоплен)
        for (x, y) in cells:
            for dx, dy, k in ((1, 0, 1.0), (0, 1, 1.0), (1, 1, 0.8), (-1, 0, 0.45), (0, -1, 0.45)):
                p = ((x + dx) % N, (y + dy) % N)
                if p not in cells and p not in taken:
                    t.fput(p[0], p[1], mix(t.fget(*p), pal[0], rim_k * k))
        for (x, y) in cells:
            top = ((x, (y - 1) % N) not in cells)
            left = (((x - 1) % N, y) not in cells)
            bottom = ((x, (y + 1) % N) not in cells)
            right = (((x + 1) % N, y) not in cells)
            # самородок светлый целиком: блик в верхнем левом углу, свет по верхней и левой кромке, середина,
            # чуть темнее — нижняя и правая кромка; от камня его отделяет тень-кайма снаружи
            if top and left:
                c = pal[4]
            elif top or left:
                c = pal[3]
            elif bottom and right:
                c = pal[1]
            elif bottom or right:
                c = mix(pal[2], pal[1], 0.5)
            else:
                c = pal[2]
            t.fput(x, y, c)
        if glint is not None and len(cells) >= 4:
            x, y = min(cells, key=lambda p: p[0] + p[1])
            t.fput(x, y, glint)
    return taken


def underside_stone_tex(seed, name, moss_rows=0):
    """Камень Изнанки: сиреневый, слоистый (наклонные пласты), с трещинами, тёмными порами и редкими бледными
    искрами кристаллов. moss_rows > 0 — бок с моховой шапкой и свисающими нитями."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    ys, xs = np.mgrid[0:N, 0:N]
    hm = np.sin((ys + xs * 0.35) * (2 * math.pi / (5.3 * K))) * 0.35
    hm += bumps(r, N, N, 14 * K * K, 1.0 * K, 2.2 * K, 0.8) + bumps(r, N, N, 18 * K * K, 0.4 * K, 0.8 * K, 0.25)
    for _ in range(3):  # трещины
        x, y = r.randrange(N), r.randrange(N)
        for i in range(r.randint(4, 7) * K):
            hm[y % N, x % N] -= 1.0
            x += r.choice((1, 1, 0))
            y += r.choice((0, 1, -1, 0))
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.35), LILAC, 2, 3, strength=1.5, relief=0.9)
    for _ in range(4 * K):  # поры
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, mix(t.fget(x, y), LILAC[0], 0.6))
    for _ in range(2 * K):  # искры кристалла
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, 0xD8F4FF)
        t.fput((x + 1) % N, y, mix(t.fget((x + 1) % N, y), 0xA8D8F0, 0.5))
    if moss_rows:
        for x in range(N):
            depth = moss_rows + (1 if r.random() < 0.5 else 0) + (1 if r.random() < 0.2 else 0)
            for y in range(depth):
                tone = 4 if y == 0 else (3 if y < depth - 1 else 2)
                if r.random() < 0.18:
                    tone = max(1, tone - 1)
                t.fput(x, y, MOSS[tone])
            t.fput(x, depth, MOSS[1])
            if r.random() < 0.22:  # свисающие нити мха
                for y in range(depth + 1, min(N, depth + r.randint(2, 4))):
                    t.fput(x, y, MOSS[2] if y < depth + 2 else MOSS[1])
        for _ in range(2):
            t.fput(r.randrange(N), r.randrange(2), 0xBFF4FF)
    t.save(name)
    return t


def moss_top_tex(seed, name):
    """Мох Изнанки сверху: кочки (рельеф бугров), тени между ними, светлые кончики и редкие светящиеся споры."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    hm = bumps(r, N, N, 30 * K * K, 0.8 * K, 1.6 * K, 1.0, sign=1) + bumps(r, N, N, 20 * K * K, 0.4 * K, 0.7 * K, 0.3)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.35), MOSS, 2, 3, strength=1.7, relief=1.0)
    for _ in range(3 * K):
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, MOSS[5])
    for _ in range(2):
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, 0xBFF4FF)
        t.fput((x + 1) % N, y, mix(t.fget((x + 1) % N, y), 0x8FE0E8, 0.5))
    t.save(name)


def log_top_tex(seed, name, rings, bark_pal=None, core=None, glow=None, cracks=2):
    """Торец бревна: годичные кольца (круги с волнистостью, светлое/тёмное чередование), трещины от сердцевины,
    сердцевина; bark_pal — кора по краю (неровная, с бороздками), иначе — светлая строганая кромка."""
    t = Tex(seed)
    r, N = t.rnd, t.W
    c = (N - 1) / 2
    wob = [r.uniform(-0.35, 0.35) for _ in range(8)]
    for y in range(N):
        for x in range(N):
            a = math.atan2(y - c, x - c)
            d = math.hypot(x - c, y - c) * 16 / N + sum(w * math.sin(a * (i + 2) + i) for i, w in enumerate(wob)) * 0.4
            band = d * 0.95
            tone = 4 if int(band) % 2 == 0 else 3
            if band % 1 < 0.22:
                tone = 2  # тонкая тёмная граница кольца
            t.fput(x, y, rings[tone])
    for _ in range(cracks):  # трещины от сердцевины
        a = r.uniform(0, 2 * math.pi)
        for k in range(int(2 * N / 16), int(6.5 * N / 16)):
            x, y = int(round(c + math.cos(a) * k)), int(round(c + math.sin(a) * k))
            t.fput(x, y, rings[1])
            a += r.uniform(-0.15, 0.15)
    core_c = core if core is not None else rings[2]
    for (dx, dy) in ((0, 0), (1, 0), (0, 1), (1, 1)):
        t.fput(int(c) + dx, int(c) + dy, core_c)
    if glow is not None:
        t.fput(int(c), int(c), glow)
    if bark_pal:
        for i in range(N):
            for (x, y) in ((i, 0), (i, N - 1), (0, i), (N - 1, i)):
                t.fput(x, y, bark_pal[r.choice((2, 3, 3, 4))])
            if r.random() < 0.3:  # кора местами толще — на два пикселя
                for (x, y) in ((i, 1), (i, N - 2), (1, i), (N - 2, i)):
                    if r.random() < 0.5:
                        t.fput(x, y, bark_pal[1])
        for i in range(0, N, 3):
            t.fput(i, 0, bark_pal[1])
            t.fput(N - 1, i, bark_pal[1])
    else:
        for i in range(N):
            for (x, y) in ((i, 0), (0, i)):
                t.fput(x, y, rings[5])
            for (x, y) in ((i, N - 1), (N - 1, i)):
                t.fput(x, y, rings[2])
    t.save(name)


def ooze_tex(seed, name):
    """Скверная слизь: вязкие разводы и круглые пузыри с бликом и тёмной каймой."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    ys, xs = np.mgrid[0:N, 0:N]
    hm = np.sin(xs * (2 * math.pi / N) * 2 + np.sin(ys * (2 * math.pi / N) * 3) * 1.2) * 0.4 + bumps(r, N, N, 12 * K * K, 1.0 * K, 2.0 * K, 0.6)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.3), CORRUPT, 1, 3, strength=1.6, relief=0.8)
    for (bx, by) in _spread_points(r, 6, 4.0, N):
        rad = r.choice((1.0, 1.3, 1.6)) * K
        for y in range(N):
            for x in range(N):
                dx = min(abs(x + 0.5 - bx), N - abs(x + 0.5 - bx))
                dy = min(abs(y + 0.5 - by), N - abs(y + 0.5 - by))
                d = math.hypot(dx, dy)
                if d <= rad:
                    up = (y + 0.5 - by) < 0 and (x + 0.5 - bx) < 0
                    t.fput(x, y, CORRUPT[4] if d < rad * 0.55 else (CORRUPT[3] if not up else CORRUPT[5]))
                elif d <= rad + 0.8:
                    t.fput(x, y, mix(t.fget(x, y), CORRUPT[0], 0.55))
        t.fput(int(bx - rad * 0.4) % N, int(by - rad * 0.4) % N, 0xF0C8FF)
    t.save(name)


def flower_tex(name, petals, centre, stem=None, leaf=None, glow=None, kind="daisy"):
    """Цветок крестом 16×16: стебель с двумя листьями, лепестки с тенью внизу и светом сверху, сердцевина."""
    t = Tex(seed_of(name))
    stem = stem or [0x163A14, 0x24561E, 0x347A2A, 0x4C9A3A]
    leaf = leaf or [0x14361A, 0x225A26, 0x348034, 0x52A04A]
    # стебель
    for y in range(8, 16):
        x = 7 + (1 if y in (11, 12) else 0)
        t.put(x, y, stem[2])
        t.put(x + 1, y, stem[1] if y > 9 else stem[2])
    # листья: левый ниже, правый выше
    for (x, y, c) in ((5, 12, 2), (4, 11, 3), (3, 11, 2), (6, 12, 1), (4, 12, 1),
                      (10, 10, 2), (11, 9, 3), (12, 9, 2), (9, 10, 1), (11, 10, 1)):
        t.put(x, y, leaf[c])
    cx, cy = 7.5, 5.5
    if kind == "daisy":
        for a in range(8):
            ang = a * math.pi / 4 + 0.2
            for k in (1.6, 2.6, 3.4):
                x, y = int(round(cx + math.cos(ang) * k)), int(round(cy + math.sin(ang) * k))
                shade = petals[3] if math.sin(ang) < -0.2 else petals[1] if math.sin(ang) > 0.5 else petals[2]
                t.put(x, y, shade if k < 3.3 else petals[1])
    elif kind == "bell":  # поникший колокольчик
        for (x, y, c) in ((6, 3, 2), (7, 3, 3), (8, 3, 3), (9, 3, 2), (5, 4, 2), (6, 4, 3), (7, 4, 3), (8, 4, 2), (9, 4, 2),
                          (10, 4, 1), (5, 5, 1), (6, 5, 2), (7, 5, 2), (8, 5, 2), (9, 5, 1), (10, 5, 1), (5, 6, 1), (7, 6, 1),
                          (9, 6, 1), (8, 2, 2), (7, 2, 2)):
            t.put(x, y, petals[c])
    elif kind == "corpse":  # мясистые лепестки с пятнами
        for (x, y, c) in ((5, 3, 2), (6, 2, 3), (7, 2, 3), (8, 2, 3), (9, 2, 2), (10, 3, 2), (4, 4, 2), (5, 4, 3), (10, 4, 2),
                          (11, 4, 1), (4, 5, 1), (5, 5, 2), (10, 5, 1), (11, 5, 1), (4, 6, 1), (5, 7, 1), (6, 7, 1), (9, 7, 1),
                          (10, 7, 1), (11, 6, 1), (6, 3, 2), (9, 3, 2)):
            t.put(x, y, petals[c])
        for (x, y) in ((6, 2), (10, 4), (5, 6)):
            t.put(x, y, petals[0])
    for (x, y, c) in ((7, 5, 1), (8, 5, 1), (7, 6, 0), (8, 6, 0), (7, 4, 2), (8, 4, 1)):
        if kind != "bell":
            t.put(x, y, centre[c])
    if glow is not None:
        for (x, y) in ((7, 4), (8, 5), (6, 6), (9, 3)):
            t.put(x, y, glow)
    t.save(name)


def ether_bridge_tex():
    """Плита Эфирного моста (п. 4.80): полупрозрачное голубое стекло эфира — светлая кайма, огранка ромбом, искры;
    мерцающая (fading) — бледнее, кайма с разрывами: плита вот-вот растает."""
    for name, fade in (("block/ether_bridge", False), ("block/ether_bridge_fading", True)):
        t = Tex(seed_of(name))
        base, edge, rune = (0x3AA8D0, 0x9CF0FF, 0xD8FCFF)
        for y in range(16):
            for x in range(16):
                d = min(x, y, 15 - x, 15 - y)
                if d == 0:
                    if fade and (x + y) % 3 == 0:
                        t.put(x, y, base, 70)
                    else:
                        t.put(x, y, edge, 150 if fade else 235)
                elif d == 1:
                    t.put(x, y, mix(base, edge, 0.5), 90 if fade else 150)
                else:
                    t.put(x, y, base, 45 if fade else 95)
        for i in range(6):  # огранка ромбом
            for (x, y) in ((7 - i, 2 + i), (8 + i, 2 + i), (7 - i, 13 - i), (8 + i, 13 - i)):
                if 2 <= x <= 13:
                    t.put(x, y, rune, 120 if fade else 210)
        for (x, y) in ((3, 3), (12, 3), (3, 12), (12, 12)):
            t.put(x, y, 0xFFFFFF, 140 if fade else 240)
        t.save(name)


def world_blocks_hd():
    """Переписывает слабые текстуры блоков мира (после world_blocks; разрешение 16×16)."""
    # руды
    salt = [0x241C20, 0xA89498, 0xD2C2C4, 0xEADEDE, 0xFFFFFF]
    for name, deep in (("block/salt_ore", False), ("block/deepslate_salt_ore", True)):
        t = deepslate_base(221) if deep else stone_base(221, GREY)
        ore_nuggets(t, salt, 5, (5, 8), 2211 + deep, min_d=5.0, glint=0xFFFFFF)
        t.save(name)
    t = deepslate_base(222)
    star = [0x14141E, 0x8A7A40, 0xD0B85A, 0xF4E08C, 0xFFF8D0]
    cells = ore_nuggets(t, star, 4, (5, 7), 2221, min_d=5.4, glint=0xFFFFFF, rim_k=0.5)
    rnd = random.Random(2222)
    for _ in range(4):  # мерцающие крупинки звёздного серебра между самородками
        x, y = rnd.randrange(16), rnd.randrange(16)
        if (x, y) not in cells:
            t.put(x, y, star[3])
    t.save("block/star_ore")
    t = stone_base(223, GREY)
    cinnabar = [0x2A0A0A, 0x8A2418, 0xC83A28, 0xE86048, 0xF8A890]
    cells = ore_nuggets(t, cinnabar, 4, (5, 8), 2231, min_d=5.2, glint=0xFFD0C0)
    rnd = random.Random(2232)
    drops = 0
    for _ in range(40):  # капли ртути — круглые, с бликом, рядом с киноварью
        if drops >= 3:
            break
        x, y = rnd.randrange(15), rnd.randrange(15)
        if {(x, y), (x + 1, y), (x, y + 1), (x + 1, y + 1)} & cells:
            continue
        t.put(x, y, 0xF4F6FA)
        t.put(x + 1, y, 0xB8C0CC)
        t.put(x, y + 1, 0x9098A8)
        t.put(x + 1, y + 1, 0x5A6070)
        drops += 1
    t.save("block/mercury_stone")
    # Изнанка
    underside_stone_tex(231, "block/underside_stone")
    underside_stone_tex(233, "block/underside_moss_side", moss_rows=2)
    moss_top_tex(232, "block/underside_moss_top")
    # торцы брёвен
    log_top_tex(203, "block/silverwood_log_top", SILVER_PLANK, bark_pal=SILVER_BARK, core=SILVER_PLANK[1], glow=0xBFF4FF)
    log_top_tex(204, "block/stripped_silverwood_log_top", SILVER_PLANK, core=SILVER_PLANK[1])
    dark_rings = [mix(0x1A1418, c, 0.6) for c in CORRUPT]
    log_top_tex(215, "block/corrupted_log_top", dark_rings, bark_pal=[mix(0x1A1418, c, 0.45) for c in CORRUPT],
                core=CORRUPT[4], glow=CORRUPT[5], cracks=3)
    ooze_tex(216, "block/corrupted_ooze")
    # цветы
    flower_tex("block/purity_flower", [0x9AA0B0, 0xC8CCD8, 0xEEF0F6, 0xFFFFFF], [0x8A6A10, 0xD8A830, 0xF0D060])
    flower_tex("block/corpse_flower", [0x3A0A12, 0x7A1A28, 0xA83040, 0xD05868], [0x1A0A0A, 0x3A1A10, 0x6A3A20],
               stem=[0x1E2A14, 0x2E3E1E, 0x46562C, 0x5E7038], leaf=[0x1A2414, 0x2A3A1E, 0x3E522A, 0x566C38], kind="corpse")
    flower_tex("block/night_bloom", [0x141C46, 0x243278, 0x3A52A8, 0x5A78D0], [0x1A2030, 0x2A3450, 0x405078], kind="bell")
    flower_tex("block/night_bloom_lit", [0x3A4A8A, 0x6A82D0, 0xA8C0F4, 0xE0ECFF], [0x8A8A40, 0xD8D070, 0xFFF8B0],
               glow=0xFFFFFF, kind="bell")


# ---------- Часть 3, партия B: значки предметов — инструменты, броня, слитки, осколки, пыль ----------
# Значок задаётся маской материалов. Тон каждого пикселя считается сам: кромка сверху и слева светлее, снизу и справа
# темнее (свет сверху слева, как у ванильных значков), вокруг — обводка самым тёмным тоном соседнего материала.

ETHER_STEEL = [0x161A26, 0x34405A, 0x56688A, 0x86A0C2, 0xBCD2EC, 0xF0F8FF]
ARMOR_STEEL = [0x141A28, 0x2C3850, 0x485C7C, 0x6C84A6, 0x98AEC8, 0xC4D4E6]
VOID = [0x0A0612, 0x1E1432, 0x342452, 0x50387A, 0x7C5CAE, 0xB89AE4]
STARSILVER = [0x1E2430, 0x48566A, 0x7A8CA4, 0xAEC0D6, 0xD8E6F4, 0xFFFFFF]
HANDLE = [0x140A06, 0x2E1C10, 0x4C3220, 0x6A4A30, 0x86623E, 0xA07A50]


def seed_of(name):
    return sum(ord(c) * (i + 1) for i, c in enumerate(name))


ICON_SCALE = 2  # значки предметов — 32×32 (п. 4.42)


class Icon:
    """Значок предмета. Координаты set/ascii/glints — в единицах дизайна (16), рисуется в 32×32: формы-функции
    сэмплируются в полном разрешении, маски удваиваются со скруглением углов; объём «подушкой» и обводка — 1 пиксель."""

    def __init__(self, seed, k=None):
        self.k = ICON_SCALE if k is None else k
        self.N = 16 * self.k
        self.cells = {}  # настоящие пиксели (X, Y) -> (материал, тон или None)
        self.rnd = random.Random(seed)

    def fset(self, X, Y, mat, tone=None):
        if 0 <= X < self.N and 0 <= Y < self.N:
            self.cells[(X, Y)] = (mat, tone)

    def set(self, x, y, mat, tone=None):
        for dy in range(self.k):
            for dx in range(self.k):
                self.fset(x * self.k + dx, y * self.k + dy, mat, tone)

    def ascii(self, rows, mats, x0=0, y0=0):
        """rows — строки маски; mats — {символ: (палитра, тон|None)}. При k = 2 выпуклые углы скругляются."""
        grid = {}
        for dy, row in enumerate(rows):
            for dx, ch in enumerate(row):
                if ch in mats:
                    grid[(x0 + dx, y0 + dy)] = ch
        k = self.k
        for (x, y), ch in grid.items():
            pal, tone = mats[ch]
            for sy in range(k):
                for sx in range(k):
                    if k > 1 and (sx in (0, k - 1)) and (sy in (0, k - 1)):
                        ox, oy = (-1 if sx == 0 else 1), (-1 if sy == 0 else 1)
                        if (x + ox, y) not in grid and (x, y + oy) not in grid and (x + ox, y + oy) not in grid:
                            continue
                    self.fset(x * k + sx, y * k + sy, pal, tone)

    def shape(self, fn):
        """fn(x, y) -> (палитра, тон|None) или None; x, y — в единицах дизайна, сэмплируется в полном разрешении."""
        for Y in range(self.N):
            for X in range(self.N):
                r = fn((X + 0.5) / self.k, (Y + 0.5) / self.k)
                if r:
                    self.fset(X, Y, *r)

    def render(self, name, outline=True, glints=()):
        """glints — искры (x, y, цвет) в единицах дизайна поверх, без обводки."""
        t = Tex(0, 16, 16, k=self.k)
        N = self.N
        same = lambda p, pal: p in self.cells and self.cells[p][0] is pal
        dist, queue = {}, []
        for (x, y), (pal, _) in self.cells.items():
            if any(not same((x + dx, y + dy), pal) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                dist[(x, y)] = 1
                queue.append((x, y))
        head = 0
        while head < len(queue):
            x, y = queue[head]
            head += 1
            pal = self.cells[(x, y)][0]
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = (x + dx, y + dy)
                if n not in dist and same(n, pal):
                    dist[n] = dist[(x, y)] + 1
                    queue.append(n)
        hm = np.zeros((N, N))
        for (x, y), d in dist.items():
            hm[y, x] = math.sqrt(min(d, 4 * self.k) / self.k)
        diff, spec = light(hm, 1.1 * self.k, wrap=False)
        for (x, y), (pal, tone) in self.cells.items():
            if tone is None:
                v = 0.3 + 0.7 * diff[y, x]
                tone = int(round(1.0 + v * 3.6 + spec[y, x] * 1.6 + BAYER[y % 2, x % 2] * 0.3))
                tone = max(1, min(5, tone))
            t.fput(x, y, pal[tone])
        if outline:
            for Y in range(N):
                for X in range(N):
                    if (X, Y) in self.cells:
                        continue
                    near = [self.cells[(X + dx, Y + dy)][0] for dy in (-1, 0, 1) for dx in (-1, 0, 1)
                            if (X + dx, Y + dy) in self.cells]
                    if near:
                        t.fput(X, Y, min(p[0] for p in near))
        for (x, y, c) in glints:
            K = self.k
            t.fput(x * K, y * K, c)
            if K > 1:
                for (dx, dy) in ((1, 0), (0, 1), (-1, 0), (0, -1)):
                    t.fput(x * K + dx, y * K + dy, mix(c, t.fget(min(N - 1, max(0, x * K + dx)), min(N - 1, max(0, y * K + dy))), 0.5))
        t.save(name)
        return t


def along(p, s, d):
    """Координаты точки p в системе «вдоль d от s» и «поперёк»: (вдоль, поперёк)."""
    px, py = p[0] - s[0], p[1] - s[1]
    n = math.hypot(*d)
    ux, uy = d[0] / n, d[1] / n
    return px * ux + py * uy, -px * uy + py * ux


def tool(name, kind, metal, accent):
    ic = Icon(seed_of(name))
    S, D = (2.6, 13.4), (1, -1)  # рукоять снизу слева вверх вправо

    def handle(x, y, upto):
        a, w = along((x, y), S, D)
        if -0.6 <= a <= upto and abs(w) <= 0.55:
            return (HANDLE, None)
        return None

    acc = [accent] * 6 if accent else None
    if kind == "sword":
        def fn(x, y):
            a, w = along((x, y), S, D)
            if 4.1 <= a <= 15.5 and abs(w) <= (1.25 if a < 13.6 else 1.25 * (15.5 - a) / 1.9):
                if acc and abs(w) < 0.45 and 5.5 < a < 12.5:
                    return (acc, 0)
                return (metal, None)
            if 3.0 <= a < 4.1 and abs(w) <= 3.0:
                return (BRASS, None)
            if 0.6 <= a < 3.0 and abs(w) <= 0.55:
                return (HANDLE, None)
            if -0.7 <= a < 0.6 and abs(w) <= 1.0:
                return (BRASS, None)
            return None
        ic.shape(fn)
    elif kind == "pickaxe":
        C = (10.6, 5.4)

        def fn(x, y):
            a, w = along((x, y), C, (1, 1))
            if abs(a) <= 7.2:
                curve = -2.2 * (1 - (a / 7.2) ** 2)
                thick = 0.6 + 0.9 * (1 - abs(a) / 7.2)
                if abs(w - curve) <= thick:
                    return (metal, None)
            return handle(x, y, 10.8)
        ic.shape(fn)
    elif kind == "axe":
        def fn(x, y):
            a, w = along((x, y), S, D)
            if 7.2 <= a <= 12.6 and -5.6 <= w <= -0.3:
                spread = 0.55 * (-w)
                if 9.9 - 1.4 - spread <= a <= 9.9 + 1.4 + spread * 0.9:
                    return (metal, None)
            if 8.6 <= a <= 10.6 and 0.3 < w <= 1.8:
                return (metal, None)
            return handle(x, y, 12.2)
        ic.shape(fn)
    elif kind == "shovel":
        def fn(x, y):
            a, w = along((x, y), S, D)
            if 9.0 <= a <= 15.2:
                half = 2.6 * math.sqrt(max(0.0, 1 - ((a - 11.6) / 3.6) ** 2)) if a > 11.6 else 2.6
                if abs(w) <= half:
                    return (metal, None)
            if 8.0 <= a < 9.0 and abs(w) <= 1.2:
                return (BRASS, None)
            return handle(x, y, 8.0)
        ic.shape(fn)
    if accent and kind != "sword":
        K = ic.k
        mid = sorted((c for c, (pal, _) in ic.cells.items() if pal is metal), key=lambda c: (c[0] / K - 10) ** 2 + (c[1] / K - 5) ** 2)
        for c in mid[:2 * K * K]:
            ic.fset(c[0], c[1], acc, 0)
    ic.render(name)


ARMOR = {
    "helmet": ["................",
               "................",
               ".....MMMMMM.....",
               "....MMMMMMMM....",
               "...MMMMXXMMMM...",
               "..MMMMMXXMMMMM..",
               "..MMMMMMMMMMMM..",
               "..MMMMMMMMMMMM..",
               "..MMM......MMM..",
               "..MMM......MMM..",
               "..MM........MM..",
               "................"],
    "chestplate": ["................",
                   ".MMMM......MMMM.",
                   ".MMMMM....MMMMM.",
                   ".MMMMMMMMMMMMMM.",
                   ".MMMMMMXXMMMMMM.",
                   "..MMMMMXXMMMMM..",
                   "...MMMMXXMMMM...",
                   "...MMMMMMMMMM...",
                   "...MMMMMMMMMM...",
                   "...MMMMXXMMMM...",
                   "...MMMMMMMMMM...",
                   "...MMMMMMMMMM...",
                   "....MMMMMMMM...."],
    "leggings": ["................",
                 "...MMMMMMMMMM...",
                 "...MMMMXXMMMM...",
                 "...MMMMMMMMMM...",
                 "...MMMMMMMMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM..."],
    "boots": ["................",
              "................",
              "................",
              "................",
              "................",
              "...MMM....MMM...",
              "...MMM....MMM...",
              "...MXM....MXM...",
              "...MMM....MMM...",
              "...MMM....MMM...",
              "..MMMM....MMMM..",
              ".MMMMM....MMMMM.",
              ".MMMMM....MMMMM."],
}


# Значки брони (п. 4.56): силуэт как у ванильных значков, но детали и цвета — с 3D-брони (GearRenderers):
# Эфирная сталь — сталь с золотой каймой, голубые кристаллы и нимб; Пустота — тёмная ткань, капюшон с глазами,
# мантия и розовые руны. Светящиеся пиксели (G, C, R, E, s) GenIcons потом заставит пульсировать.
ARMOR_ICONS = {
    "ether_steel": {
        "helmet": ["................",
                   ".......TT.......",
                   ".....MMTTMM.....",
                   "..F.MMMMMMMM.F..",
                   "..FFMMMMMMMMFF..",
                   "...FMMMGGMMMF...",
                   "...TTTTTTTTTT...",
                   "...MMDDDDDDMM...",
                   "...MMDDDDDDMM...",
                   "...MMDDDDDDMM...",
                   "...MMMDDDDMMM...",
                   "....MM....MM....",
                   "................"],
        "chestplate": ["..C..........C..",
                       ".CC..........CC.",
                       ".TTTT......TTTT.",
                       ".MMMMTTTTTTMMMM.",
                       ".MMMMMMMMMMMMMM.",
                       ".MMMMMMGGMMMMMM.",
                       "..TMMMMGGMMMMT..",
                       "...MMGMMMMGMM...",
                       "...MMMMMMMMMM...",
                       "...TTTTTTTTTT...",
                       "...MMMMGGMMMM...",
                       "...MMMMMMMMMM...",
                       "....MMMMMMMM...."],
        "leggings": ["................",
                     "...TTTTTTTTTT...",
                     "...TTTTGGTTTT...",
                     "...MMMMMMMMMM...",
                     "...MMMMTTMMMM...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM...",
                     "...MGMM..MMGM...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM...",
                     "...TTTT..TTTT...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM..."],
        "boots": ["................",
                  "................",
                  "................",
                  "..C........C....",
                  "..CC.......CC...",
                  "...MMM....MMM...",
                  "...MGM....MGM...",
                  "...MMM....MMM...",
                  "...TTT....TTT...",
                  "...MMM....MMM...",
                  "..MMMM....MMMM..",
                  ".MMMMM....MMMMM.",
                  ".SSSSS....SSSSS."],
    },
    "void": {
        "helmet": ["................",
                   ".......HH.......",
                   "......HHHH......",
                   ".....HHHHHH.....",
                   "....HHHHHHHH....",
                   "...HHHHGGHHHH...",
                   "...HRRRRRRRRH...",
                   "..HHRDDDDDDRHH..",
                   "..HHRDDDDDDRHH..",
                   "..HHRDDDDDDRHH..",
                   "..HHHRDDDDRHHH..",
                   ".HHHHHRRRRHHHHH.",
                   ".HHHHHH..HHHHHH."],
        "chestplate": ["................",
                       "................",
                       ".WWWWW....WWWWW.",
                       ".WWWWWWWWWWWWWW.",
                       ".HHHHHHRRHHHHHH.",
                       ".HHHHHHRRHHHHHH.",
                       "..HHHHHRRHHHHH..",
                       "...HHHHRRHHHH...",
                       "...TTTTTTTTTT...",
                       "...HHHHHHHHHH...",
                       "...HHRRRRRRHH...",
                       "...HHHHHHHHHH...",
                       "....HHHHHHHH...."],
        "leggings": ["................",
                     "...TTTTTTTTTT...",
                     "...HHHHRRHHHH...",
                     "...HHHHRRHHHH...",
                     "...HHHHRRHHHH...",
                     "...HHHHRRHHHH...",
                     "..HHHHHRRHHHHH..",
                     "..HHHHHRRHHHHH..",
                     "..TTTTTRRTTTTT..",
                     "..HHHHHRRHHHHH..",
                     ".HHHHHHRRHHHHHH.",
                     ".HHHHHHRRHHHHHH.",
                     ".RRRRRRTTRRRRRR."],
        "boots": ["................",
                  "................",
                  "................",
                  "................",
                  "................",
                  "...HHH....HHH...",
                  "...HHH....HHH...",
                  "...RRR....RRR...",
                  "...HHH....HHH...",
                  "...HHH....HHH...",
                  "..HHHH....HHHH..",
                  ".WWWWW....WWWWW.",
                  ".SSSSS....SSSSS."],
    },
    "starsilver": {  # п. 4.109: серебро, ночная эмаль, лунные камни, тёмная кожа; шлем открытый
        "helmet": ["................",
                   ".......TT.......",
                   ".....MMMMMM.....",
                   "....MMMMMMMM....",
                   "...MMMMMMMMMM...",
                   "...NNNNGGNNNN...",
                   "...MMDDDDDDMM...",
                   "...MMDDDDDDMM...",
                   "...MMDDDDDDMM...",
                   "...MMMDDDDMMM...",
                   "....MM....MM....",
                   "................"],
        "chestplate": ["................",
                       ".TMMM......MMMT.",
                       ".MMMMMLLLLMMMMM.",
                       ".MMMMMMGGMMMMMM.",
                       ".LLMMMMMMMMMMLL.",
                       "..LMMMMMMMMMML..",
                       "...MMMMMMMMMM...",
                       "...MMMMMMMMMM...",
                       "...NNNNNNNNNN...",
                       "...LLLLLLLLLL...",
                       "...LLLLLLLLLL...",
                       "....LLLLLLLL...."],
        "leggings": ["................",
                     "...LLLLLLLLLL...",
                     "...LLLLGGLLLL...",
                     "...MMMMMMMMMM...",
                     "...MMMM..MMMM...",
                     "...LLLL..LLLL...",
                     "...LLLL..LLLL...",
                     "...MTMM..MMTM...",
                     "...MMMM..MMMM...",
                     "...LLLL..LLLL...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM...",
                     "...MMMM..MMMM..."],
        "boots": ["................",
                  "................",
                  "................",
                  "................",
                  "................",
                  "...MMM....MMM...",
                  "...MMM....MMM...",
                  "...NNN....NNN...",
                  "...MMM....MMM...",
                  "...MMM....MMM...",
                  "..MMMM....MMMM..",
                  ".MMMMM....MMMMM.",
                  ".SSSSS....SSSSS."],
    },
}


def glow_pal(c):
    """Палитра светящейся детали: тёмные тона — только для обводки, сама деталь — тоном 4 (цвет) и 5 (блик)."""
    return [mix(c, 0x000000, 0.75), mix(c, 0x000000, 0.55), mix(c, 0x000000, 0.35), mix(c, 0x000000, 0.15), c,
            mix(c, 0xFFFFFF, 0.45)]


def armor_icon(name, part, armor):
    ic = Icon(seed_of(name))
    if armor == "ether_steel":
        crystal_pal = [0x0C2A34, 0x1A5A6E, 0x2E8EA8, 0x52C0DA, 0x8AE6F6, 0xD8FAFF]
        # сталь брони темнее, чем у значков слитка и клинка: на 3D-броне она голубовато-серая, а не белая
        steel = [0x101420, 0x242E44, 0x3E4E6C, 0x60789A, 0x8CA4C4, 0xBCD0E6]
        mats = {"M": (steel, None), "T": (GOLD, None), "F": (GOLD, None), "G": (glow_pal(EC), 4),
                "C": (crystal_pal, None), "D": ([0x05070C] * 5 + [0x0C1220], 1), "S": (SOLE, None)}
    elif armor == "starsilver":
        mats = {"M": (ARMOR_SILVER, None), "T": (STARSILVER, None), "N": ([0x04071A] + NIGHT[1:], None),
                "G": (glow_pal(SC), 4), "L": (SILVER_LEATHER, None), "D": ([0x05070C] * 5 + [0x0C1220], 1), "S": (SOLE, None)}
    else:
        mats = {"H": (VOID, None), "W": (VOID_CLOTH[1:] + [0x5C4A84], None), "T": (VOID_SILVER, None),
                "R": (glow_pal(VC), 4), "G": (glow_pal(VC), 5), "E": (glow_pal(0xFF8AF0), 5), "s": (VOID_CRYSTAL, None),
                "D": ([0x020104] * 5 + [0x0A0614], 1), "S": (SOLE, None)}
    ic.ascii(ARMOR_ICONS[armor][part], mats)
    ic.render(name)


def ingot(name, metal, accent=None):
    ic = Icon(seed_of(name))
    rows = ["................",
            "................",
            "................",
            "................",
            "................",
            "....5555555555..",
            "...544444444445.",
            "..3333333333332.",
            "..3333333333332.",
            "..3333333333332.",
            "..2222222222221.",
            "................"]
    ic.ascii(rows, {c: (metal, int(c)) for c in "12345"})
    if accent:
        acc = [accent] * 6
        for x in (6, 7, 8, 9):
            ic.set(x, 8, acc, 0)
    ic.render(name)


def shard(name, pal):
    ic = Icon(seed_of(name))

    def fn(x, y):
        # Гранёный осколок: острые концы, ребро вдоль середины — светлая грань слева сверху, тёмная справа снизу.
        a, w = along((x, y), (3.2, 12.8), (1, -1))
        if 0 <= a <= 13:
            half = 2.3 * (a / 4.5 if a < 4.5 else (13 - a) / 8.5)
            if abs(w) <= half + 0.15:
                if abs(w) < 0.5:
                    return (pal, 5 if 2 < a < 10 else 4)
                return (pal, 4 if w < 0 else 2)
        return None
    ic.shape(fn)
    ic.render(name)


def dust(name, pal, sparkle):
    ic = Icon(seed_of(name))
    rows = ["................",
            "................",
            "................",
            "................",
            "................",
            "................",
            "................",
            ".......dd.......",
            ".....dddddd.....",
            "....dddddddd....",
            "...dddddddddd...",
            "..dddddddddddd..",
            ".dddddddddddddd.",
            "................"]
    ic.ascii(rows, {"d": (pal, None)})
    for (x, y), (p, _) in list(ic.cells.items()):
        if ic.rnd.random() < 0.25:
            ic.fset(x, y, p, ic.rnd.choice((2, 4)))
    ic.render(name, glints=[(4, 4, sparkle), (11, 3, sparkle), (8, 5, sparkle), (13, 7, sparkle)])


def salt_crystals(name, pal, sparkle=None):
    ic = Icon(seed_of(name))
    for (x0, y0, s) in ((3, 8, 4), (8, 6, 5), (6, 11, 3), (11, 11, 3)):
        for y in range(y0, y0 + s):
            for x in range(x0, x0 + s):
                ic.set(x, y, pal, None)
    ic.render(name, glints=[(9, 7, sparkle), (4, 9, sparkle), (12, 12, sparkle)] if sparkle else ())


def items_metal():
    for kind in ("sword", "pickaxe", "axe", "shovel"):
        tool(f"item/ether_steel_{kind}", kind, ETHER_STEEL, 0x7FE0FF)
        tool(f"item/void_matter_{kind}", kind, VOID, 0xD070FF)
    for part in ARMOR:
        armor_icon(f"item/ether_steel_{part}", part, "ether_steel")
        armor_icon(f"item/void_{part}", part, "void")
        armor_icon(f"item/starsilver_{part}", part, "starsilver")
    ingot("item/ether_steel_ingot", ETHER_STEEL, 0x7FE0FF)
    ingot("item/void_matter_ingot", VOID, 0xD070FF)
    ingot("item/starsilver_ingot", STARSILVER)
    for e, c in SHARDITE.items():
        shard(f"item/{e}_shard", ramp_from(c))
    shard("item/silent_shard", [0x1A1A22, 0x34343E, 0x50505C, 0x70707C, 0x9A9AA6, 0xC8C8D2])
    dust("item/insight_dust", [0x2A1850, 0x4A2E8A, 0x6E4AC0, 0x9A6CE0, 0xC4A0F4, 0xEADCFF], 0x7FE0FF)
    dust("item/silent_dust", [0x1A1A20, 0x2E2E38, 0x464652, 0x60606C, 0x80808C, 0xA8A8B4], 0xD8D8E8)
    dust("item/void_dust", VOID, 0xD070FF)
    salt_crystals("item/salt", [0x6A5A5E, 0xA89498, 0xCCBCBE, 0xE6DADA, 0xF6EEEE, 0xFFFFFF])
    salt_crystals("item/purifying_salt", [0x2A5A70, 0x5A9AB0, 0x8AC8D8, 0xB4E4EE, 0xDCF6FA, 0xFFFFFF], 0xFFFFFF)
    icons_110()



def armor_layers(prefix, metal, accent, seed):
    """Развёртки брони 64×32 (ванильная раскладка гуманоида): layer_1 — шлем, нагрудник, сапоги; layer_2 — поножи."""

    def plate(t, x0, y0, w, h, rows=None, light=True):
        """Грань-пластина в полном разрешении: выпуклая с фаской по краю, мелкие вмятины, металлический блик."""
        r0, r1 = rows if rows else (0, h)
        K = t.k
        W, H = w * K, (r1 - r0) * K
        if W <= 0 or H <= 0:
            return
        ys, xs = np.mgrid[0:H, 0:W]
        hm = np.minimum(1.0, np.minimum(np.minimum(xs, W - 1 - xs), np.minimum(ys, H - 1 - ys)) * 0.6 / K)
        hm = hm + bumps(t.rnd, W, H, max(1, W * H // 20), 0.6 * K, 1.1 * K, 0.25, wrap=False, sign=-1)
        paint_lit(t, x0 * K, (y0 + r0) * K, hm, rnd_field(t.rnd, W, H, 0.2), metal, 2, 3, metal=0.9, strength=1.5, wrap=False)

    def box(t, u, v, w, h, d, rows=None, skip_bottom=False):
        """Все грани кубоида w×h×d с UV (u, v): верх, низ, право, перед, лево, зад."""
        plate(t, u + d, v, w, d)
        if not skip_bottom:
            plate(t, u + d + w, v, w, d)
        plate(t, u, v + d, d, h, rows)
        plate(t, u + d, v + d, w, h, rows)
        plate(t, u + d + w, v + d, d, h, rows)
        plate(t, u + d + w + d, v + d, w, h, rows)

    # layer_1
    t = Tex(seed, 64, 32)
    box(t, 0, 0, 8, 8, 8, skip_bottom=True)  # шлем
    for x in range(9, 15):  # забрало: тёмная щель со светящимися точками
        t.put(x, 12, metal[0])
        t.put(x, 13, metal[1])
    t.put(10, 12, accent)
    t.put(13, 12, accent)
    for y in range(0, 8):  # гребень по макушке
        t.put(11, y, metal[5])
        t.put(12, y, metal[4])
    box(t, 16, 16, 8, 12, 4)  # нагрудник
    for y in range(21, 31):  # светящийся шов по груди
        t.put(23, y, accent if y % 3 else metal[5])
        t.put(24, y, metal[4])
    for x in range(20, 28):
        t.put(x, 27, metal[1])
    for (x, y) in ((21, 22), (26, 22), (21, 29), (26, 29)):
        t.put(x, y, metal[5])
    box(t, 40, 16, 4, 12, 4, rows=(0, 7))  # наплечники — только верх рукава
    for x in range(40, 56):
        t.put(x, 26, metal[1])
    box(t, 0, 16, 4, 12, 4, rows=(7, 12))  # сапоги — только низ ноги
    for x in range(0, 16):
        t.put(x, 27, metal[5])
    t.put(6, 29, accent)
    t.img.save(RES / "textures" / "models" / "armor" / f"{prefix}_layer_1.png")
    OWNED.append(f"models/armor/{prefix}_layer_1")
    # layer_2
    t = Tex(seed + 1, 64, 32)
    box(t, 16, 16, 8, 12, 4, rows=(8, 12))  # пояс
    for x in range(16, 40):
        t.put(x, 28, metal[5])
    t.put(23, 30, accent)
    t.put(24, 30, accent)
    box(t, 0, 16, 4, 12, 4)  # поножи
    for x in range(0, 16):  # наколенник
        t.put(x, 25, metal[1])
        t.put(x, 26, metal[4])
    t.put(5, 25, accent)
    t.put(6, 25, accent)
    t.img.save(RES / "textures" / "models" / "armor" / f"{prefix}_layer_2.png")
    OWNED.append(f"models/armor/{prefix}_layer_2")



# ---------- Часть 3, партия C: Изнанка и лабиринт, ядро Порога, оболочки големов ----------
# Свой рунный алфавит (27.2: «руны, свой алфавит»): знаки 7×7, рисуются со свечением в 1 пиксель.
RUNE_GLYPHS = {
    # п. 4.95: капля маны вместо «врат» — те читались буквами «Ш», «H» на стенах лабиринта
    "gate": ["...#...", "..#.#..", ".#...#.", "#..#..#", "#.....#", ".#...#.", "..###.."],
    "eye": ["...#...", "..#.#..", ".#...#.", "#..#..#", ".#...#.", "..#.#..", "...#..."],
    "key": ["..###..", "..#.#..", "..###..", "...#...", "...##..", "...#...", "...##.."],
    "flow": ["#......", ".#...#.", "..#.#.#", "...#...", "#.#.#..", ".#...#.", "......#"],
    "seal": [".#####.", "#.....#", "#.#.#.#", "#..#..#", "#.#.#.#", "#.....#", ".#####."],
    "star": ["...#...", "#..#..#", ".#.#.#.", "..###..", ".#.#.#.", "#..#..#", "...#..."],
}


def rune(t, x0, y0, glyph, core, halo):
    rows = RUNE_GLYPHS[glyph]
    on = {(x0 + x, y0 + y) for y, r in enumerate(rows) for x, ch in enumerate(r) if ch == "#"}
    for (x, y) in on:
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                if (x + dx, y + dy) not in on:
                    t.put(x + dx, y + dy, mix(t.get(x + dx, y + dy), halo, 0.55))
    for (x, y) in on:
        t.put(x, y, core)


def masonry(seed, pal=STONE):
    """Незыблемая кладка: кирпичи со скруглёнными краями над тёмным швом, свой тон у каждого, сколы, трещины."""
    t = Tex(seed)
    r, N, K = t.rnd, t.W, t.k
    hm = np.full((N, N), -0.9)
    albedo = rnd_field(r, N, N, 0.25)
    for row in range(4):
        off = 4 * K if row % 2 else 0
        for b in range(3):
            x0 = b * 8 * K - off
            tone = r.choice((-0.5, 0.0, 0.0, 0.5))
            for y in range(row * 4 * K, row * 4 * K + 3 * K):
                for x in range(x0, x0 + 7 * K):
                    d = min(y - row * 4 * K, row * 4 * K + 3 * K - 1 - y, x - x0, x0 + 7 * K - 1 - x)
                    hm[y, x % N] = 0.25 + min(1.0, d * 0.6 / K)
                    albedo[y, x % N] += tone
            if r.random() < 0.45:
                hm[row * 4 * K, (x0 + K) % N] -= 0.8
            if r.random() < 0.3:
                cx = (x0 + r.randrange(2 * K, 5 * K)) % N
                for i in range(2 * K):
                    albedo[row * 4 * K + K // 2 + i // 2, (cx + i // 2) % N] -= 1.5
    hm += bumps(r, N, N, 6 * K * K, 0.6 * K, 1.0 * K, 0.15)
    paint_lit(t, 0, 0, hm, albedo, pal, 2, 3, strength=1.5, relief=1.2)
    return t


CHOIR_GLASS = {  # тона стёкол от тёмного к светлому и редкое стекло-акцент
    "silence": ((0x3A74B0, 0x5A9ED0, 0x7CBFE6, 0xA6DCF2), 0xC4B2EE),
    "whisper": ((0x6236A0, 0x834AC2, 0xA370DE, 0xC69CF2), 0xE6C266),
    "hymn": ((0x4A923A, 0x72BE52, 0x9CDA74, 0xCDEFA0), 0xF0D49C),
    "pale": ((0xD2C5A6, 0xE6DCC2, 0xF3ECD8, 0xFFF9EA), 0xE6C266),
}


SEED_GLASS, GLASS_CELLS, GLASS_GAP = 977, 5, 5.6


def choir_glass():
    """п. 4.97: витражи Собора — мозаика без рамки на блоке. Стёкла неправильной формы — ячейки Вороного с переносом
    через край (соседние блоки продолжают друг друга, сетки по стыкам нет) в тёмных свинцовых жилках. Узор один на все
    четыре стекла, чтобы жилки шли и через стык разных цветов. Соседние стёкла — разных тонов, одно — акцент; к середине
    стекло светлее (свет сквозь него), у жилки темнее, у каждого — блик."""
    rnd = random.Random(SEED_GLASS)
    N = 16

    def wrap_d(a, b):
        dx, dy = abs(a[0] - b[0]), abs(a[1] - b[1])
        return math.hypot(min(dx, N - dx), min(dy, N - dy))

    seeds = []
    while len(seeds) < GLASS_CELLS:  # разброс с отступом: стёкла примерно равны, без мелочи
        p = (rnd.random() * N, rnd.random() * N)
        if all(wrap_d(p, s) >= GLASS_GAP for s in seeds):
            seeds.append(p)

    def dist(x, y, s):
        dx, dy = abs(x - s[0]), abs(y - s[1])
        return math.hypot(min(dx, N - dx), min(dy, N - dy))

    cell = [[0] * N for _ in range(N)]
    cd = [[0.0] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            ds = sorted((dist(x + 0.5, y + 0.5, s), i) for i, s in enumerate(seeds))
            cell[y][x], cd[y][x] = ds[0][1], ds[0][0]
    lead = [[cell[y][x] != cell[y][(x + 1) % N] or cell[y][x] != cell[(y + 1) % N][x] for x in range(N)] for y in range(N)]
    near = [[any(lead[(y + dy) % N][(x + dx) % N] for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))) for x in range(N)]
            for y in range(N)]
    adj = {i: set() for i in range(len(seeds))}
    for y in range(N):
        for x in range(N):
            for nx, ny in ((x + 1) % N, y), (x, (y + 1) % N):
                if cell[ny][nx] != cell[y][x]:
                    adj[cell[y][x]].add(cell[ny][nx])
                    adj[cell[ny][nx]].add(cell[y][x])
    tone = {}
    for i in rnd.sample(range(len(seeds)), len(seeds)):
        free = [k for k in range(4) if all(tone.get(j) != k for j in adj[i])] or list(range(4))
        tone[i] = rnd.choice(free)
    accent = -1  # акцент в каждом блоке складывался в сетку точек — без него
    for name, (pal, acc) in CHOIR_GLASS.items():
        t = Tex(978, k=1)
        for y in range(N):
            for x in range(N):
                if lead[y][x]:
                    t.fput(x, y, 0x241F2A)
                    continue
                i = cell[y][x]
                c = acc if i == accent else pal[tone[i]]
                c = mix(c, 0xFFFFFF, 0.22 * max(0.0, 1 - cd[y][x] / 3.5))
                if near[y][x]:
                    c = mix(c, 0x000000, 0.16)
                sx, sy = seeds[i]
                if int(sx) - 1 == x and int(sy) - 1 == y:
                    c = mix(c, 0xFFFFFF, 0.5)
                t.fput(x, y, c)
        t.save(f"block/choir_glass_{name}")


def carved_plate(t, x0, y0, x1, y1, pal=STONE):
    t.rect(x0, y0, x1, y1, pal[1])
    t.frame(x0, y0, x1, y1, pal[0], pal[4])


def labyrinth_blocks():
    t = masonry(401)
    t.save("block/steadfast_masonry")
    t = masonry(401)
    carved_plate(t, 3, 3, 13, 13)
    rune(t, 4, 4, "gate", RUNE[3], RUNE[1])
    t.save("block/steadfast_masonry_rune")
    for name, core, halo in (("block/trap_rune", 0x5A4A6A, STONE[2]), ("block/trap_rune_lit", 0xF0E0FF, RUNE[2])):
        t = masonry(402)
        carved_plate(t, 3, 3, 13, 13)
        rune(t, 4, 4, "eye", core, halo)
        t.save(name)
    t = Tex(403)
    t.noise(STONE, 1, 2)
    t.frame(0, 0, 16, 16, STONE[4], STONE[0])
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if 5.2 < d < 6.4:
                t.put(x, y, BRASS[4] if (x < 8) == (y < 8) else BRASS[2])
    rune(t, 4, 4, "star", 0xBFF4FF, 0x3A8FD8)
    t.save("block/travel_anchor")
    t = masonry(404)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d < 6:
                t.put(x, y, BRASS[3] if d < 5 else BRASS[1])
                if d < 5 and (x + y) % 5 == 0:
                    t.put(x, y, BRASS[4])
    rune(t, 4, 4, "key", 0x1A1008, BRASS[2])
    t.save("block/vault_seal")
    for name, lit in (("block/weave_anchor", False), ("block/weave_anchor_lit", True)):
        t = masonry(405)
        carved_plate(t, 2, 2, 14, 14)
        rune(t, 4, 4, "seal", 0xFFE89A if lit else 0x8A7A9A, 0xC8983C if lit else STONE[2])
        t.save(name)
    for name, lit in (("block/weave_node", False), ("block/weave_node_lit", True)):
        t = masonry(406)
        rune(t, 4, 4, "flow", 0xFFE89A if lit else 0x8A7A9A, 0xC8983C if lit else STONE[2])
        t.save(name)
    scale(2)  # устройства Изнанки — 32×32; кладка, руны и якоря выше — 16×16, это стены и пол
    hearts = {"dormant": [0x141018, 0x241C2C, 0x342840, 0x463656, 0x5C4870, 0x786090],
              "awake": [0x3A0A40, 0x6A1A78, 0x9A2AB0, 0xC84AE0, 0xE88AF4, 0xFCD8FF],
              "passed": [0x3A2A0C, 0x6A4A18, 0x9A7028, 0xC89C40, 0xE8C870, 0xFFF0C0]}
    for state, pal in hearts.items():
        crystal(410 + len(state), pal, f"block/labyrinth_heart_{state}")
    t = Tex(415)
    for y in range(16):
        for x in range(16):
            band = (x + y) % 9
            t.put(x, y, (0xE8F4FA if band < 2 else 0xC0D8E8 if band < 5 else 0xA0BCD0))
    t.frame(0, 0, 16, 16, BRASS[4], BRASS[1])
    t.save("block/labyrinth_mirror")
    t = masonry(416)
    carved_plate(t, 2, 2, 14, 14)
    for (x, y) in ((4, 4), (10, 4), (4, 10), (10, 10)):
        t.rect(x, y, x + 2, y + 2, 0x0E0A14)
        t.put(x, y, RUNE[2])
    rune(t, 4, 4, "key", RUNE[3], RUNE[1])
    t.save("block/lock_pedestal_top")
    # Сундук потерь: тёмное дерево, железные полосы с лиловым отливом, замок.
    for name, top in (("block/loss_chest_side", False), ("block/loss_chest_top", True)):
        t = dark_planks(417, vertical=not top)
        band = [0x16121C, 0x2A2236, 0x3E3450, 0x56486C]
        for x in range(16):
            for y in ((0, 1, 14, 15) if top else (2, 3, 8, 15)):
                t.put(x, y, band[2] if y % 2 else band[1])
        for y in range(16):
            for x in (0, 15):
                t.put(x, y, band[2])
        if not top:
            t.rect(6, 6, 10, 11, band[3])
            t.frame(6, 6, 10, 11, RUNE[2], band[0])
            t.put(7, 8, 0x0A0810)
            t.put(8, 8, 0x0A0810)
            t.put(7, 9, 0x0A0810)
        t.save(name)
    # Излучатель и приёмник луча (Зеркальный зал).
    t = masonry(418)
    for y in range(16):
        for x in range(16):
            d = math.hypot(x - 7.5, y - 7.5)
            if d < 5.6:
                t.put(x, y, BRASS[2] if d > 4.4 else (0xFFF8D0 if d < 1.6 else 0xF0C860 if d < 3 else 0xC89020))
    t.save("block/beam_emitter")
    for name, lit in (("block/beam_receiver", False), ("block/beam_receiver_lit", True)):
        t = masonry(419)
        carved_plate(t, 3, 3, 13, 13)
        for y in range(4, 12):
            for x in range(4, 12):
                if abs(x - 7.5) + abs(y - 7.5) < 4.5:
                    t.put(x, y, (0xFFF0A0 if abs(x - 7.5) + abs(y - 7.5) < 2 else 0xE8B840) if lit else STONE[3])
        t.save(name)
    # Ядро Порога: тёмный камень с рунными швами; спящее — швы тусклые.
    for state, glow in (("", RUNE[3]), ("_dormant", STONE[3])):
        t = Tex(420)
        t.noise(DEEP, 1, 3)
        t.frame(0, 0, 16, 16, DEEP[5], DEEP[0])
        for y in range(16):
            t.put(7, y, glow if y % 4 else DEEP[0])
        rune(t, 4, 4, "gate", glow, mix(glow, DEEP[1], 0.5))
        t.save("block/threshold_core_side" + state)
        t = Tex(421)
        t.noise(DEEP, 1, 3)
        t.frame(0, 0, 16, 16, DEEP[5], DEEP[0])
        rune(t, 4, 4, "seal", glow, mix(glow, DEEP[1], 0.5))
        t.save("block/threshold_core_top" + state)
    # Оболочки големов: пластины с заклёпками.
    for name, pal in (("block/golem_shell_ether_steel", ETHER_STEEL), ("block/golem_shell_starsilver", STARSILVER)):
        t = Tex(422)
        t.noise(pal, 3, 3)
        for y in (0, 8):
            for x in range(16):
                t.put(x, y, pal[4])
                t.put(x, y + 7, pal[1])
        for x in (0, 8):
            for y in range(16):
                t.put(x, y, pal[4])
                t.put(x + 7, y, pal[1])
        for (x, y) in ((2, 2), (12, 2), (2, 12), (12, 12)):
            t.put(x, y, pal[5])
            t.put(x + 1, y + 1, pal[1])
        t.save(name)



# ---------- Часть 3, партия D: Журнал Странника, Ртуть, Монокль ----------
LEATHER = [0x1A0A08, 0x3A1A14, 0x5A2A1E, 0x7A3C28, 0x9A5234, 0xB86A44]


def items_misc():
    ic = Icon(501)
    rows = ["................",
            "..BSLLLLLLLLB...",
            "..SSLLLLLLLLLp..",
            "..SSLLLGGGLLLp..",
            "..SSLLG...GLLp..",
            "..SSLG..g..GLp..",
            "..SSLG.ggg.GLpC.",
            "..SSLG..g..GLpC.",
            "..SSLLG...GLLp..",
            "..SSLLLGGGLLLp..",
            "..SSLLLLLLLLLp..",
            "..SSLLLLLLLLLp..",
            "..BSLLLLLLLLBp..",
            "...pppppppppppp.",
            "................"]
    ic.ascii(rows, {"L": (LEATHER, None), "S": (LEATHER, 1), "B": (BRASS, 4), "G": (BRASS, 4), "C": (BRASS, 3),
                    "p": (PARCH, 4), "g": ([0xC8A8FF] * 6, 0)})
    ic.render("item/journal", glints=[(8, 6, 0xF0E6FF)])

    silver = [0x2A2E38, 0x5A6272, 0x8E98AA, 0xBCC6D4, 0xE2E8F0, 0xFFFFFF]
    ic = Icon(502)
    for (cx, cy, r) in ((6.5, 10.0, 3.9), (12.5, 5.5, 2.3), (13.0, 12.8, 1.4), (4.0, 3.8, 1.2)):
        for y in range(16):
            for x in range(16):
                if math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= r:
                    ic.set(x, y, silver, None)
    ic.render("item/quicksilver", glints=[(4, 8, 0xFFFFFF), (5, 8, 0xFFFFFF), (4, 9, 0xE2E8F0), (11, 4, 0xFFFFFF)])

    ic = Icon(503)
    lens = [0x3A6070, 0x6A98A8, 0x9FC8D8, 0xC8E4EE, 0xE6F4FA, 0xFFFFFF]
    for y in range(16):
        for x in range(16):
            d = math.hypot(x + 0.5 - 7, y + 0.5 - 6.5)
            if d <= 4.9:
                ic.set(x, y, BRASS if d > 3.6 else lens, None)
    for (x, y) in ((10, 11), (11, 13), (13, 14), (15, 14)):
        ic.set(x, y, BRASS, 4)
    ic.render("item/monocle", glints=[(5, 4, 0xFFFFFF), (5, 5, 0xFFFFFF), (6, 4, 0xE6F4FA)])



# ---------- Часть 4: посох в 3D (в руке, на земле, на стойке) и плоский значок в инвентаре ----------
SHAFTS = ["oak", "bone", "silverwood", "starsilver", "ether_steel", "void", "weaver"]  # порядок StaffParts.Shaft
CAPS = ["copper", "gold", "starsilver", "ether_steel", "silent"]  # порядок StaffParts.Cap
SHAFT_PAL = {
    "oak": [0x2E1C0E, 0x4E321A, 0x6E4A28, 0x8C6436, 0xA87E48, 0xC49A5E],
    "bone": [0x6E6656, 0x948C76, 0xB8B09A, 0xD4CEB8, 0xE8E4D4, 0xFAF8EE],
    "silverwood": SILVER_BARK,
    "starsilver": STARSILVER,
    "ether_steel": ETHER_STEEL,
    "void": VOID,
    "weaver": [0x2A1C0C, 0x5A3E14, 0x9A7020, 0xD8A830, 0xF4D460, 0xFFF4C0],
}
CAP_PAL = {
    "copper": [0x3A1A0C, 0x6A3418, 0x9A5028, 0xC87040, 0xE89A62, 0xF8C090],
    "gold": [0x4A3008, 0x8A5C10, 0xC08A18, 0xE8B828, 0xF8D860, 0xFFF4B0],
    "starsilver": STARSILVER,
    "ether_steel": ETHER_STEEL,
    "silent": [0x0C0C10, 0x1C1C22, 0x2E2E36, 0x44444E, 0x5E5E6A, 0x82828E],
}
SHAFT_GLOW = {"silverwood": 0xBFF4FF, "ether_steel": 0x7FE0FF, "void": 0xD070FF, "weaver": 0xFFFFFF}
CORE_GREY = [0x6A6A6A, 0x8E8E8E, 0xB4B4B4, 0xD4D4D4, 0xECECEC, 0xFFFFFF]

# Поворот в руке от третьего лица выбран снимком из четырёх кандидатов (п. 4.36); STAFF_TRY — для таких проверок.
STAFF_HAND = {"rotation": [0, -90, -80], "translation": [0, 0, 0], "scale": [0.85, 0.85, 0.85]}
STAFF_TRY = {}
# От первого лица — тоже выбран снимками (три раунда по четыре варианта, п. 4.36).
# п. 4.78: навершие крупнее — чуть мельче и ниже, чтобы не заслоняло обзор и не уходило за край экрана
STAFF_FIRST = {"rotation": [-15, -90, 0], "translation": [1.13, 1.6, 1.13], "scale": [0.4, 0.4, 0.4]}


def crystal_icon():
    """Кристалл эссенции (п. 4.62): гранёная призма с двумя малыми кристаллами у основания; серый — его красит цвет
    эссенции. Грани заданы тонами (левая светлая, правая в тени, ребро-блик), а не «подушкой» — так он читается камнем."""
    ic = Icon(seed_of("essence_crystal"))
    main = [(8, 0.8), (11.2, 4.4), (10.8, 12.2), (8, 15.2), (5.2, 12.2), (4.8, 4.4)]
    left_small = [(2.2, 8.6), (3.6, 6.8), (5.4, 8.8), (5.4, 13.4), (3.8, 14.6), (2.4, 13.2)]
    right_small = [(10.8, 10.4), (12.6, 8.6), (14.0, 10.6), (13.8, 13.8), (12.2, 14.8), (10.8, 13.6)]

    def fn(x, y):
        if poly(x, y, main):
            if y < 4.4 - (abs(x - 8) * 0.0) and y < 0.8 + (4.4 - 0.8) * (1 - abs(x - 8) / 3.2) + 0.01:
                return (CORE_GREY, 5 if x < 8 else 4)  # верхушка
            if abs(x - 8) < 0.45:
                return (CORE_GREY, 5)  # переднее ребро
            if x < 8:
                return (CORE_GREY, 4 if x > 6.4 else 3)
            return (CORE_GREY, 2 if x > 9.6 else 3)
        for pts, lit in ((left_small, True), (right_small, False)):
            if poly(x, y, pts):
                mid = (min(p[0] for p in pts) + max(p[0] for p in pts)) / 2
                return (CORE_GREY, (4 if lit else 3) if x < mid else (2 if lit else 1))
        return None
    ic.shape(fn)
    ic.render("item/essence_crystal", glints=[(6, 4, 0xFFFFFF), (7, 9, 0xFFFFFF), (3, 9, 0xFFFFFF)])


# детали посоха — общие палитры
PATINA = [0x10302A, 0x1C4E44, 0x2A6E60, 0x3E8C7C, 0x5CAA98, 0x86C8B8]
LEAF_GREEN = [0x142A0C, 0x24461A, 0x346626, 0x4A8634, 0x66A648, 0x8AC466]
RUBY = [0x3A0610, 0x6A0C1C, 0x9A1A2C, 0xC83444, 0xE86A72, 0xFFB0B0]
SAPPHIRE = [0x081838, 0x103064, 0x1C4E96, 0x3A74C4, 0x6AA0E4, 0xB0D4FF]


def _gl(c):
    return [c] * 6


def staff_part_icons():
    """Детали посоха (п. 4.62) крупно и с приметами материала. Древко — по диагонали, как посох в руке: железный
    наконечник, кожаная обмотка рукояти с латунными кольцами, а у каждого материала свои детали — сучки и листья дуба,
    суставы и черепок кости, светящиеся пятна и серебряные листья серебродрева, крестовины звёздного серебра, кольца
    и эфирная жилка эфирной стали, гранёные звенья пустоты, тройная спираль ткача. Навершие — стоя, на втулке."""
    S, D, L = (2.0, 14.0), (1, -1), 16.4
    R2 = math.sqrt(0.5)

    def ellipse_aw(a, w, ac, wc, ra, rw):
        return ((a - ac) / ra) ** 2 + ((w - wc) / rw) ** 2 <= 1

    def capsule_aw(a, w, a0, w0, a1, w1, r):
        return capsule(a, w, (a0, w0), (a1, w1), r)

    def common(a, w):
        """Наконечник и рукоять — у всех древок одинаковые."""
        if 0 <= a < 1.9 and abs(w) <= 0.22 + 0.5 * a / 1.9:
            return (IRON, None)
        if 1.9 <= a < 2.4 and abs(w) <= 0.95:
            return (IRON, None)
        if 6.4 <= a <= 9.8:
            if (a < 6.8 or a > 9.4) and abs(w) <= 1.06:
                return (BRASS, None)
            if abs(w) <= 0.92:
                return (LEATHER, 1 if ((a * 1.6 - w * 1.2) % 1.0) < 0.28 else None)
        return None

    def shaft_fn(s):
        pal = SHAFT_PAL[s]
        glow = _gl(SHAFT_GLOW.get(s, 0xFFFFFF))

        def fn(x, y):
            a, w = along((x, y), S, D)
            c = common(a, w)
            if c:
                return c
            if a < 2.4 or 6.4 <= a <= 9.8:
                return None
            end = max(0.0, a - (L - 0.6))  # скруглённый верхний торец
            if s == "oak":
                wob = 0.12 * math.sin(a * 1.3)
                hw = 0.8 + 0.1 * math.sin(a * 2.1) - end * 0.8
                if capsule_aw(a, w, 3.4, -0.5, 4.6, -1.9, 0.42) or capsule_aw(a, w, 11.6, 0.5, 12.9, 2.0, 0.42) \
                        or capsule_aw(a, w, 14.2, -0.4, 15.2, -1.6, 0.36):
                    return (pal, None)
                if ellipse_aw(a, w, 15.9, -2.3, 1.15, 0.62) or ellipse_aw(a, w, 13.6, 2.6, 1.1, 0.58) \
                        or ellipse_aw(a, w, 16.6, 0.9, 0.9, 0.5):
                    return (LEAF_GREEN, None)
                if abs(w - wob) <= hw and a <= L:
                    if abs((w - wob) - 0.32 * math.sin(a * 1.9)) < 0.12 and (a % 2.6) > 0.7:
                        return (pal, 2)
                    if (a - 4.0) ** 2 + (w - 0.3) ** 2 < 0.12 or (a - 11.0) ** 2 + (w + 0.3) ** 2 < 0.12:
                        return (pal, 1)  # сучки
                    return (pal, None)
            elif s == "bone":
                t = (a - 2.4) % 2.1
                knob = max(0.0, 1 - min(t, 2.1 - t) / 0.5)
                hw = 0.62 + 0.42 * knob
                if a > 14.4:  # черепок на торце
                    if ellipse_aw(a, w, 15.4, 0, 1.1, 1.15):
                        if ellipse_aw(a, w, 15.5, -0.48, 0.32, 0.3) or ellipse_aw(a, w, 15.5, 0.48, 0.32, 0.3):
                            return ([0x1A0C08] * 6, 0)
                        return (pal, None)
                    return None
                if capsule_aw(a, w, 4.3, 0.5, 5.4, 1.9, 0.34) or capsule_aw(a, w, 11.8, -0.5, 12.9, -1.9, 0.34):
                    return (pal, None)
                if abs(w) <= hw:
                    return (pal, 1 if t < 0.14 or t > 2.0 else None)
            elif s == "silverwood":
                hw = 0.8 - end * 0.8
                for (ac, wc) in ((3.4, -0.3), (5.3, 0.35), (10.6, -0.35), (12.6, 0.3), (14.4, -0.2)):
                    if (a - ac) ** 2 + (w - wc) ** 2 < 0.17:
                        return (glow, 5)
                if capsule_aw(a, w, 13.2, 0.5, 14.4, 1.6, 0.32) or capsule_aw(a, w, 12.0, -0.5, 13.0, -1.5, 0.32):
                    return (pal, None)
                if ellipse_aw(a, w, 15.0, 2.2, 1.0, 0.55) or ellipse_aw(a, w, 13.6, -2.1, 0.95, 0.5) \
                        or ellipse_aw(a, w, 16.5, -0.4, 0.85, 0.48):
                    return (SILVER_LEAF, None)
                if abs(w) <= hw and a <= L:
                    if ((a * 2.3 + w * 3.1) % 3.3) < 0.3 and abs(w) < 0.55:
                        return (pal, 1)  # чечевички коры
                    return (pal, None)
            elif s == "starsilver":
                for ab in (3.6, 11.2, 14.4):
                    if abs(a - ab) < 0.34:
                        if abs(abs(w) - 1.5) < 0.26:
                            return (_gl(0xBFE8FF), 5)
                        if abs(w) <= 1.42:
                            return (pal, 4 if a < ab else None)
                for ad in (5.5, 10.7):
                    if abs(a - ad) / 0.72 + abs(w) / 1.25 <= 1:
                        return (pal, 4 if w < 0 else 2)
                hw = 0.74 - end * 0.8
                if abs(w) <= hw and a <= L:
                    return (pal, None)
            elif s == "ether_steel":
                for ab in (3.2, 5.6, 10.6, 13.4):
                    if abs(a - ab) < 0.3 and abs(w) <= 1.06:
                        return (pal, None)
                for sg in (-1, 1):
                    if poly(a, w * sg, [(12.2, 0.6), (14.6, 2.0), (15.0, 1.7), (14.4, 0.6)]):
                        return (pal, None)
                hw = 0.8 - end * 0.8
                if abs(w) <= hw and a <= L:
                    if abs(w) < 0.17 and (2.6 < a < 6.2 or 10.0 < a < 15.4):
                        return (glow, 5)
                    return (pal, None)
            elif s == "void":
                t = (a - 2.4) % 2.0
                k = int((a - 2.4) // 2.0)
                hw = (1.1 - 0.5 * abs(t - 1.0)) if k % 2 else 0.76
                hw -= end * 0.8
                for (a0, sg) in ((4.4, 1), (12.0, -1)):
                    if capsule_aw(a, w * sg, a0, 0.5, a0 + 1.2, 1.8, 0.36):
                        return (pal, None)
                    if (a - a0 - 1.35) ** 2 + (w * sg - 2.0) ** 2 < 0.12:
                        return (glow, 5)
                if abs(w) <= hw and a <= L:
                    if abs(w) < 0.15 and (2.8 < a < 5.8 or 10.6 < a < 15.0):
                        return (glow, 5)
                    return (pal, 2 if k % 2 and w > 0 else None)
            elif s == "weaver":
                for ab in (4.4, 13.0):
                    if abs(a - ab) < 0.2 and abs(w) <= 1.0:
                        return (glow, 5)
                if a > L + 0.3:
                    return None
                best = None
                for j in range(3):
                    ph = a * 2.2 + j * 2 * math.pi / 3
                    if abs(w - 0.7 * math.sin(ph)) < 0.34:
                        front = math.cos(ph)
                        if best is None or front > best:
                            best = front
                if best is not None:
                    return (pal, None if best > 0 else 2)
                if abs(w) <= 0.32 and a <= L:
                    return (pal, 1)
            return None
        return fn

    for s in SHAFTS:
        ic = Icon(seed_of(s))
        ic.shape(shaft_fn(s))
        top = (S[0] + (L - 1.2) * R2, S[1] - (L - 1.2) * R2)
        ic.render(f"item/staff_shaft_{s}", glints=[(int(top[0] - 1), int(top[1] + 1), 0xFFFFFF)])

    # навершия — стоя; общая втулка внизу
    def collar(x, y, pal):
        if rrect(x, y, 6.0, 13.4, 10.0, 15.4, 0.5):
            return (pal, None)
        if rrect(x, y, 5.0, 12.4, 11.0, 13.6, 0.5):
            return (pal, None)
        return None

    def copper(x, y):
        pal = CAP_PAL["copper"]
        c = collar(x, y, pal)
        if c:
            return c
        xx = x if x < 8 else 16 - x
        pts = [(6.8, 12.6), (4.8, 11.0), (3.3, 8.4), (3.2, 5.6), (4.0, 3.4), (5.4, 2.0)]
        for i in range(len(pts) - 1):
            r = 0.85 - 0.45 * i / (len(pts) - 2)
            if capsule(xx, y, pts[i], pts[i + 1], r):
                if (xx - 5.4) ** 2 + (y - 2.0) ** 2 < 0.22:
                    return (_gl(0xFFC27A), 5)
                for (px_, py_) in ((3.4, 8.2), (5.2, 11.3), (3.5, 5.2)):
                    if (xx - px_) ** 2 + (y - py_) ** 2 < 0.16 and (x < 8) == (px_ < 4.5):
                        return (PATINA, None)
                return (pal, None)
        if rrect(x, y, 5.4, 10.6, 10.6, 12.4, 0.8):
            return (pal, None)  # чаша, из которой растут когти
        if (x - 8) ** 2 + (y - 9.4) ** 2 < 0.5:
            return (_gl(0xFFC27A), 5)  # тлеющая искра в чаше
        return None

    def gold(x, y):
        pal = CAP_PAL["gold"]
        c = collar(x, y, pal)
        if c:
            return c
        if rrect(x, y, 3.4, 9.6, 12.6, 12.4, 0.6):
            for (gx, gem) in ((5.4, RUBY), (8.0, SAPPHIRE), (10.6, RUBY)):
                if (x - gx) ** 2 + (y - 11.0) ** 2 < 0.62:
                    return (gem, None)
            return (pal, None)
        for (sx, top, back) in ((6.0, 5.8, True), (10.0, 5.8, True), (3.9, 5.0, False), (12.1, 5.0, False), (8.0, 6.8, False)):
            hw = 1.0 if not back else 0.85
            if top <= y <= 9.7 and abs(x - sx) <= hw * (y - top) / (9.7 - top) + 0.15:
                return (pal, 2 if back else None)
        q_out = ((x - 8) / 4.8) ** 2 + ((y - 3.0) / 1.6) ** 2
        q_in = ((x - 8) / 3.9) ** 2 + ((y - 3.0) / 0.85) ** 2
        if q_out <= 1 and q_in > 1:
            return (pal, 5 if y < 3.0 else None)
        return None

    def starsilver(x, y):
        pal = CAP_PAL["starsilver"]
        c = collar(x, y, pal)
        if c:
            return c
        tip = _gl(0xBFE8FF)
        for (tx, ty) in ((2.0, 8.4), (14.0, 8.4), (8.0, 1.2)):
            if (x - tx) ** 2 + (y - ty) ** 2 < 0.3:
                return (tip, 5)
        dx, dy = x - 8, y - 8.4
        if abs(dx) / 5.8 + abs(dy) / 0.8 <= 1:
            return (pal, 4 if dy < 0 else 2)
        if abs(dx) / 0.85 + abs(y - 6.8) / 5.6 <= 1:
            return (pal, 4 if dx < 0 else 2)
        u, v = (dx + dy) * R2, (dx - dy) * R2
        if abs(u) / 3.8 + abs(v) / 0.55 <= 1 or abs(v) / 3.8 + abs(u) / 0.55 <= 1:
            return (pal, 3)
        if abs(dx) / 1.5 + abs(dy) / 1.5 <= 1:
            return (pal, None)
        if 9.0 <= y <= 12.6 and abs(dx) <= 0.6:
            return (pal, None)
        return None

    def ether_steel(x, y):
        pal = CAP_PAL["ether_steel"]
        c = collar(x, y, pal)
        if c:
            return c
        glow = _gl(0x7FE0FF)
        if (x - 8) ** 2 + (y - 1.4) ** 2 < 0.3:
            return (glow, 5)
        if poly(x, y, [(8, 1.4), (8.8, 4.6), (7.2, 4.6)]):
            return (pal, None)
        if rrect(x, y, 5.0, 4.6, 11.0, 5.6, 0.4) or rrect(x, y, 4.4, 8.4, 11.6, 9.2, 0.3):
            return (pal, None)
        for (x0, x1, back) in ((5.4, 6.5, False), (9.5, 10.6, False), (7.0, 7.6, True), (8.4, 9.0, True)):
            if x0 <= x <= x1 and 5.4 <= y <= 12.6:
                if not back and abs(x - (x0 + x1) / 2) < 0.18 and 6.0 < y < 12.0:
                    return (glow, 5)
                return (pal, 1 if back else None)
        for sg in (-1, 1):
            xx = 8 + (x - 8) * sg
            if poly(xx, y, [(10.6, 11.8), (13.0, 9.0), (13.2, 7.0), (11.8, 8.8), (10.6, 9.6)]):
                return (pal, None)
        return None

    def silent(x, y):
        pal = CAP_PAL["silent"]
        c = collar(x, y, pal)
        if c:
            return c
        faint = _gl(0xB4C2E4)
        if rrect(x, y, 7.2, 2.0, 8.8, 3.6, 0.4) or rrect(x, y, 5.8, 3.6, 10.2, 4.8, 0.4) or rrect(x, y, 4.6, 4.8, 11.4, 5.8, 0.4):
            return (pal, None)
        for yb in (7.6, 9.8):
            if rrect(x, y, 4.9, yb, 11.1, yb + 0.7, 0.3):
                return (pal, None)
        if 6.8 <= x <= 9.2 and abs(y - 8.9) < 0.2:
            return (faint, 5)
        for (x0, x1, back) in ((5.2, 6.3, False), (9.7, 10.8, False), (7.1, 7.6, True), (8.4, 8.9, True)):
            if x0 <= x <= x1 and 5.8 <= y <= 12.6:
                return (pal, 1 if back else None)
        return None

    for c, fn, gl in (("copper", copper, [(5, 4, 0xFFFFFF)]), ("gold", gold, [(4, 6, 0xFFFFFF), (6, 10, 0xFFFFFF)]),
                      ("starsilver", starsilver, [(7, 6, 0xFFFFFF)]), ("ether_steel", ether_steel, [(6, 5, 0xFFFFFF)]),
                      ("silent", silent, [(6, 5, 0xC8D0E8)])):
        ic = Icon(seed_of(c))
        ic.shape(fn)
        ic.render(f"item/staff_cap_{c}", glints=gl)


def staff_sprites():
    staff_part_icons()
    ic = Icon(9)
    ic.ascii([".#.", "###", ".#."], {"#": (CORE_GREY, None)}, x0=11, y0=2)
    ic.render("item/staff_core", outline=False, glints=[(11, 3, 0xFFFFFF)])


def staff_textures():
    for s in SHAFTS:
        pal = SHAFT_PAL[s]
        t = Tex(seed_of("3d" + s))
        # п. 4.107: древки — тела вращения, у каждой грани видна середина текстуры: ровный тон с редкими крапинами
        # (полосы по столбцам на каждой грани давали прутья, светящиеся точки — пунктир; свет теперь — детали модели)
        base = 4 if s == "bone" else 3
        for y in range(16):
            for x in range(16):
                r = t.rnd.random()
                t.put(x, y, pal[base - 1] if r < 0.1 else pal[base + 1] if r > 0.88 else pal[base])
        t.save(f"item/staff3d_shaft_{s}")
    for c in CAPS:
        pal = CAP_PAL[c]
        t = Tex(seed_of("3d" + c))
        t.noise(pal, 3, 4)
        for _ in range(10):
            t.put(t.rnd.randrange(16), t.rnd.randrange(16), pal[5])
        for _ in range(6):
            t.put(t.rnd.randrange(16), t.rnd.randrange(16), pal[2])
        t.save(f"item/staff3d_cap_{c}")
    crystal(77, CORE_GREY, "item/staff3d_core")
    # Магические детали посохов (п. 4.46): листва, свечение по древку и навершию, тёмные глазницы.
    t = Tex(seed_of("staff3d_leaf"))
    t.noise([0x14300E, 0x1E4616, 0x2C5E20, 0x3C782C, 0x50923A, 0x6CAE4C], 1, 4)
    t.save("item/staff3d_leaf")
    t = Tex(seed_of("staff3d_silverleaf"))
    t.noise([0x3A4A50, 0x546870, 0x708890, 0x90A8B0, 0xB4C8CE, 0xD8E8EC], 2, 5)
    t.save("item/staff3d_silverleaf")
    glows = {"oak": 0x9CE070, "bone": 0x9CF0C8, "silverwood": 0xBFF4FF, "starsilver": 0xE8F0FF, "ether_steel": 0x7FE0FF,
             "void": 0xD070FF, "weaver": 0xFFE89A, "copper": 0xFFB070, "gold": 0xFFE070, "silent": 0xB8C0E0}
    for k, c in glows.items():
        t = Tex(seed_of("staff3d_glow_" + k))
        for y in range(16):
            for x in range(16):
                d = max(abs(x - 7.5), abs(y - 7.5))
                t.put(x, y, mix(c, 0xFFFFFF, 0.55) if d < 3 else c if d < 6 else mix(c, 0x000000, 0.25))
        t.save(f"item/staff3d_glow_{k}")
    t = Tex(seed_of("staff3d_dark"))
    t.noise([0x050406, 0x0A080C, 0x100C14, 0x16121A, 0x1C1622, 0x241C2C], 1, 3)
    t.save("item/staff3d_dark")
    t = Tex(78)
    for y in range(16):
        for x in range(16):
            t.put(x, y, HANDLE[(1, 4, 3)[y % 3]])   # п. 4.107: витки обмотки — шов, блик, тон
    t.save("item/staff3d_grip")


def seg_z(m, a, b, w, d, tex, glow=False, zc=8.0, over=0.3):
    """Звено дуги в плоскости xy (п. 4.107): брусок от точки a до b шириной w и толщиной d (на глубине zc), повёрнутый
    вокруг z — рога полумесяца, лучи, клинки клетки, перья. Звенья заходят друг в друга на over — без щелей на изгибе."""
    (ax, ay), (bx, by) = a, b
    L = math.hypot(bx - ax, by - ay) + over
    mx, my = (ax + bx) / 2, (ay + by) / 2
    ang = round(math.degrees(math.atan2(by - ay, bx - ax)), 3)
    lo, hi = (mx - L / 2, my - w / 2, zc - d / 2), (mx + L / 2, my + w / 2, zc + d / 2)
    rot = ("z", ang, (mx, my, zc)) if abs(ang) > 1e-3 else None
    (glow_box(m, lo, hi, tex, rot=rot) if glow else m.box(lo, hi, tex, rot=rot))


def seg_x(m, a, b, w, d, tex, glow=False, xc=8.0, over=0.3):
    """То же в плоскости zy (точки — (z, y)): брусок вдоль z, повёрнутый вокруг x."""
    (az, ay), (bz, by) = a, b
    L = math.hypot(bz - az, by - ay) + over
    mz, my = (az + bz) / 2, (ay + by) / 2
    ang = round(math.degrees(math.atan2(-(by - ay), bz - az)), 3)
    lo, hi = (xc - d / 2, my - w / 2, mz - L / 2), (xc + d / 2, my + w / 2, mz + L / 2)
    rot = ("x", ang, (xc, my, mz)) if abs(ang) > 1e-3 else None
    (glow_box(m, lo, hi, tex, rot=rot) if glow else m.box(lo, hi, tex, rot=rot))


def chain_z(m, pts, w0, w1, d0, d1, tex, glow=False, zc=8.0):
    """Дуга из звеньев seg_z по точкам pts, ширина и толщина плавно сужаются от (w0, d0) к (w1, d1)."""
    n = len(pts) - 1
    for i in range(n):
        t = (i + 0.5) / n
        seg_z(m, pts[i], pts[i + 1], w0 + (w1 - w0) * t, d0 + (d1 - d0) * t, tex, glow, zc)


def mirror_pts(pts):
    return [(16 - x, y) for x, y in pts]


def ring_z(m, cx, cy, r, th, d, tex, n=20, a0=0.0, a1=360.0, glow=False, zc=8.0):
    """Кольцо (или дуга от a0 до a1 градусов) в плоскости xy вокруг (cx, cy): толщина th, глубина d."""
    k = max(2, n)
    pts = [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * i / k)), cy + r * math.sin(math.radians(a0 + (a1 - a0) * i / k)))
           for i in range(k + 1)]
    for a, b in zip(pts, pts[1:]):
        seg_z(m, a, b, th, d, tex, glow, zc, over=0.12)


def radial_glow(m, ang, frm, to, key):
    """Светящийся брусок вдоль +x от оси (как radial), повёрнутый вокруг вертикали на ang."""
    glow_box(m, frm, to, key, rot=("y", round(ang, 3), (8, frm[1], 8)))


def staff_core(m, cy=23.0):
    """Сердечник (п. 4.107): гранёный кристалл-ромб из пяти ярусов, повёрнутых на 45° (tintindex 2, светится)."""
    for (w, y0, y1) in ((0.42, 1.55, 2.35), (0.9, 0.85, 1.55), (1.3, -0.85, 0.85), (0.9, -1.55, -0.85), (0.42, -2.35, -1.55)):
        at = len(m.elements)
        m.box((8 - w, cy + y0, 8 - w), (8 + w, cy + y1, 8 + w), "core", tint=2, rot=("y", 45, (8, cy, 8)), shade=False)
        m.elements[at]["neoforge_data"] = dict(GLOW)
    for (lo, hi) in (((5.4, 23.6, 7.75), (5.9, 24.1, 8.25)), ((10.1, 21.9, 7.75), (10.6, 22.4, 8.25)), ((7.75, 26.0, 9.8), (8.25, 26.5, 10.3))):
        at = len(m.elements)
        m.box(lo, hi, "core", tint=2, shade=False, rot=("y", 45, ((lo[0] + hi[0]) / 2, lo[1], (lo[2] + hi[2]) / 2)))
        m.elements[at]["neoforge_data"] = dict(GLOW)


def staff_model(shaft, cap, hand, first):
    """Посох (п. 4.46, пышнее — п. 4.78, круглее — п. 4.107): древко, рукоять, остриё и шейка — тела вращения (lathe),
    у каждого древка своя фактура (сучки и побег, позвонки, светящиеся пятна, звёздные фланцы, светящаяся спираль,
    гранёные звенья Пустоты, витые нити); навершия — плавные дуги из звеньев: медный полумесяц, солнечное кольцо
    с лучами-языками, лунный серп со звёздами, эфирная лилия из клинков, тёмный коготь с шипами; сердечник —
    кристалл-ромб в (8, 23, 8). y от −7.5 (остриё) до ~31. Ленты, кристаллы на орбите, ореол и огоньки рисует StaffRenderer."""
    glow_shaft = "oak" if shaft == "oak" else shaft
    m = Model({"particle": f"arcanum:item/staff3d_shaft_{shaft}", "shaft": f"arcanum:item/staff3d_shaft_{shaft}",
               "cap": f"arcanum:item/staff3d_cap_{cap}", "core": "arcanum:item/staff3d_core",
               "grip": "arcanum:item/staff3d_grip", "leaf": "arcanum:item/staff3d_leaf",
               "silverleaf": "arcanum:item/staff3d_silverleaf", "dark": "arcanum:item/staff3d_dark",
               "sglow": f"arcanum:item/staff3d_glow_{glow_shaft}",
               "cglow": f"arcanum:item/staff3d_glow_{cap if cap in ('copper', 'gold', 'silent') else 'starsilver' if cap == 'starsilver' else 'ether_steel'}"},
              parent=None)
    del m.data["parent"]
    B = m.box
    S, C = "shaft", "cap"

    def G(lo, hi, key, rot=None):
        glow_box(m, lo, hi, key, rot=rot)

    # --- остриё, рукоять, шейка (у всех): тела вращения ---
    lathe(m, [(-7.5, -6.7, 0.42, 0, C, None, None, C), (-6.7, -5.8, 0.8, 0, C, None, None, None),
              (-5.8, -5.2, 1.15, 0, C, None, None, None), (-5.2, -4.5, 1.42, 0, C, None, C, None)], n=8)
    lathe(m, [(3.6, 4.2, 1.55, 0, C, None, C, C), (4.2, 8.8, 1.28, 0, "grip", None, None, None), (8.8, 9.4, 1.55, 0, C, None, C, C)], n=8)
    lathe(m, [(6.2, 6.8, 1.45, 0, C, None, C, C)], n=8, phase=22.5)
    if shaft != "weaver":
        lathe(m, [(15.0, 15.6, 1.3, 0, C, None, None, C), (15.6, 16.4, 1.7, 0, C, None, None, None),
                  (16.4, 17.2, 2.1, 0, C, None, None, None), (17.2, 17.8, 2.35, 0, C, None, C, None),
                  (17.8, 18.4, 1.55, 0, C, None, C, None)], n=12)

    def smooth_shaft(r=1.0, n=8, top=15.0):
        lathe(m, [(-4.5, 3.6, r, 0, S, None, None, None)], n=n)
        lathe(m, [(9.4, top, r, 0, S, None, None, None)], n=n)

    # --- древки ---
    if shaft == "oak":
        # узловатое древко: отрезки чуть со сдвигом, на стыках — узлы; побег с листьями
        for y0, y1, c in ((-4.5, -0.6, (8.0, 8.0)), (-0.6, 3.6, (8.3, 7.9)), (9.4, 12.3, (7.75, 8.1)), (12.3, 15.0, (8.1, 8.25))):
            lathe(m, [(y0, y1, 1.05, 0, S, None, None, None)], n=8, c=c)
        for y, c in ((-0.6, (8.15, 7.95)), (12.3, (7.92, 8.18))):
            lathe(m, [(y - 0.55, y + 0.55, 1.35, 0, S, None, S, S)], n=8, c=c)
        for (x, y, z) in ((9.0, 1.8, 8.0), (6.9, 10.8, 7.9)):     # сучки
            B((x - 0.5, y - 0.5, z - 0.5), (x + 0.5, y + 0.5, z + 0.5), S)
        chain_z(m, [(8.9, 12.7), (10.2, 13.4), (11.3, 14.6)], 0.8, 0.55, 0.8, 0.55, S)   # побег
        B((10.5, 14.3, 6.6), (12.4, 15.9, 8.4), "leaf")
        B((11.0, 15.4, 7.9), (12.6, 16.9, 9.5), "leaf")
        B((4.4, 14.6, 7.0), (6.4, 16.0, 9.0), "leaf")
        for (x, y, z) in ((6.6, -3, 8), (7.1, -2, 9.0), (8.6, -1.2, 9.0), (9.0, 0.2, 7.4), (6.0, 10.2, 7.0), (6.6, 11.6, 6.5)):
            B((x, y, z), (x + 1, y + 1, z + 0.5), "leaf")
        G((11.0, 16.7, 7.6), (11.5, 17.2, 8.1), "sglow")
        G((4.8, 16.2, 8.0), (5.3, 16.7, 8.5), "sglow")
    elif shaft == "bone":
        # позвонки: диск, шейка, диск; сверху — череп с глазницами
        y = -4.5
        while y < 12.6:
            if y + 2.0 <= 3.6 or y >= 9.4:
                lathe(m, [(y, y + 0.55, 1.38, 0, S, None, S, S), (y + 0.55, y + 1.45, 0.82, 0, S, None, None, None),
                          (y + 1.45, y + 2.0, 1.2, 0, S, None, S, S)], n=8)
            y += 2.0
        lathe(m, [(12.6, 13.2, 1.3, 0, S, None, None, S), (13.2, 14.0, 1.75, 0, S, None, None, None),
                  (14.0, 14.9, 1.85, 0, S, None, None, None), (14.9, 15.4, 1.5, 0, S, None, S, None)], n=10)
        B((7.0, 13.8, 6.05), (7.8, 14.6, 6.4), "dark")
        B((8.2, 13.8, 6.05), (9.0, 14.6, 6.4), "dark")
        G((7.2, 14.0, 5.98), (7.6, 14.4, 6.08), "sglow")
        G((8.4, 14.0, 5.98), (8.8, 14.4, 6.08), "sglow")
        seg_z(m, (9.3, 1.1), (11.0, 1.8), 0.7, 0.7, S)                                  # отростки
        seg_z(m, (6.7, 11.1), (5.0, 11.8), 0.7, 0.7, S)
        seg_x(m, (9.2, -0.6), (10.8, 0.0), 0.7, 0.7, S)
    elif shaft == "silverwood":
        smooth_shaft(1.0)
        for i, (y, a) in enumerate(((-3.5, 30), (-1.6, 150), (0.4, 260), (2.4, 20), (10.0, 200), (11.8, 310), (13.4, 80), (14.4, 230))):
            radial_glow(m, a, (8.92, y, 7.6), (9.12, y + 0.9, 8.4), "sglow")
        chain_z(m, [(8.9, 13.0), (10.3, 13.7), (11.4, 14.5)], 0.75, 0.5, 0.75, 0.5, S)
        B((10.6, 14.1, 7.0), (12.1, 15.6, 9.0), "silverleaf")
        chain_z(m, [(7.1, 12.2), (5.8, 12.8), (4.8, 13.4)], 0.75, 0.5, 0.75, 0.5, S)
        B((3.9, 12.9, 7.0), (5.4, 14.4, 9.0), "silverleaf")
    elif shaft == "starsilver":
        smooth_shaft(0.95)
        for y in (-2.5, 1.5, 11.0, 14.0):                                # звёздные фланцы со светящимися камешками
            lathe(m, [(y, y + 0.45, 1.85, 0, S, None, S, S)], n=12)
            lathe(m, [(y + 0.45, y + 0.75, 1.3, 0, S, None, S, None)], n=8)
            for k in range(4):
                radial_glow(m, k * 90 + 45, (8 + 1.75, y + 0.02, 7.78), (8 + 2.05, y + 0.43, 8.22), "sglow")
        lathe(m, [(2.4, 3.6, 1.25, 0, S, None, S, S)], n=8, phase=22.5)
        lathe(m, [(9.4, 10.6, 1.25, 0, S, None, S, S)], n=8, phase=22.5)
    elif shaft == "ether_steel":
        smooth_shaft(1.0)
        for y in (-3.6, 1.0, 10.4, 13.6):
            lathe(m, [(y, y + 0.65, 1.38, 0, S, None, S, S)], n=12)
        # светящаяся спираль между поясками (вместо прямых жил вдоль древка — те читались неоновыми полосками)
        for (y0, y1) in ((-2.9, 0.9), (11.1, 13.5)):
            y = y0
            while y < y1:
                radial_glow(m, (y * 75) % 360, (8.88, y, 7.72), (9.1, y + 0.5, 8.28), "sglow")
                y += 0.42
        seg_z(m, (9.0, 12.4), (10.4, 14.8), 1.0, 0.8, S)
        seg_z(m, (7.0, 12.4), (5.6, 14.8), 1.0, 0.8, S)
    elif shaft == "void":
        # гранёные звенья — шестигранник, через одно повёрнутый: тёмный кристалл
        y, k = -4.5, 0
        while y < 15.0:
            if not (3.6 <= y < 9.4):
                lathe(m, [(y, min(15.0, y + 1.9), 1.15, 0, S, None, S, S)], n=6, phase=30 * (k % 2))
            y += 2.0
            k += 1
        for (x, yy, z) in ((10.6, 11.4, 8.0), (5.0, 13.2, 8.0), (8.0, -1.0, 10.8), (8.0, 2.4, 5.2)):   # парящие осколки
            for (w, a, b) in ((0.22, 0.9, 1.5), (0.45, 0.0, 0.9), (0.22, -0.6, 0.0)):
                B((x - w, yy + a, z - w), (x + w, yy + b, z + w), S, rot=("y", 45, (x, yy, z)))
            G((x - 0.15, yy + 1.5, z - 0.15), (x + 0.15, yy + 1.85, z + 0.15), "sglow")
        for (y, a) in ((-2.0, 40), (0.6, 160), (11.2, 280), (13.4, 100)):
            radial_glow(m, a, (8 + 1.0, y, 7.8), (8 + 1.16, y + 1.2, 8.2), "sglow")
    elif shaft == "weaver":
        lathe(m, [(-4.5, 3.6, 0.5, 0, S, None, None, None), (9.4, 18.6, 0.5, 0, S, None, None, None)], n=8)
        y = -4.5
        while y < 12.6:                                                    # три витые нити
            if not (3.4 <= y < 9.4):
                for j3 in range(3):
                    a = y * 40 + j3 * 120
                    m.box((8 + 0.62, y, 7.72), (8 + 1.18, y + 0.62, 8.28), S, rot=("y", round(a % 360, 3), (8, y, 8)))
            y += 0.5
        for y in (-1.5, 11.6):
            lathe(m, [(y, y + 0.4, 1.55, 1.15, "sglow", None, "sglow", "sglow")], n=12)
        # катушка с намотанной светящейся нитью под навершием (п. 4.79)
        lathe(m, [(12.8, 13.3, 2.2, 0, C, None, C, C)], n=12)
        lathe(m, [(13.3, 14.7, 1.85, 0, "sglow", None, None, None)], n=12)
        lathe(m, [(14.7, 15.2, 2.2, 0, C, None, C, C)], n=12)
        lathe(m, [(15.2, 18.25, 0.75, 0, C, None, None, None)], n=8)

    def MX(lo, hi):
        return (16 - hi[0], lo[1], lo[2]), (16 - lo[0], hi[1], hi[2])

    def mid(lo, hi):
        return ((lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2)

    def both(lo, hi, key, ang=0.0, glow=False):
        for sign, (l, h) in ((1, (lo, hi)), (-1, MX(lo, hi))):
            (G if glow else B)(l, h, key, rot=("z", ang * sign, mid(l, h)) if ang else None)

    # --- навершия ---
    if shaft == "weaver":
        # Посох Ткача (п. 4.79; п. 4.107 — без рамы-клетки): коромысло с двумя катушками светящейся нити по бокам
        # сердечника; веретёна кружат вокруг (StaffRenderer.orbit), нити (StaffRenderer.threads) сматываются с низа катушек
        chain_z(m, [(8.0, 18.2), (6.6, 18.35), (5.2, 18.75), (3.4, 19.3)], 1.25, 0.8, 1.3, 1.0, C)
        chain_z(m, mirror_pts([(8.0, 18.2), (6.6, 18.35), (5.2, 18.75), (3.4, 19.3)]), 1.25, 0.8, 1.3, 1.0, C)
        for x in (3.4, 12.6):
            lathe(m, [(18.4, 19.3, 0.55, 0, S, None, S, S), (19.3, 19.8, 1.85, 0, C, None, C, C),   # щёчки шире намотки
                      (19.8, 20.2, 1.15, 0, "sglow", None, None, None), (20.2, 22.6, 1.32, 0, "sglow", None, None, None),
                      (22.6, 23.0, 1.15, 0, "sglow", None, None, None), (23.0, 23.5, 1.85, 0, C, None, C, C),
                      (23.5, 23.9, 0.5, 0, S, None, S, None)], n=12, c=(x, 8))
    elif cap == "copper":
        # Медный полумесяц: рога плавной дугой поднимаются от чаши и загибаются внутрь; на кончиках — свет; шпоры
        horn = [(6.5, 18.6), (5.1, 19.3), (4.0, 20.5), (3.45, 22.1), (3.5, 23.8), (4.1, 25.3), (5.1, 26.4), (6.3, 27.1)]
        for pts in (horn, mirror_pts(horn)):
            chain_z(m, pts, 1.45, 0.6, 1.4, 0.95, C)
        for x in (6.55, 9.45):
            G((x - 0.3, 27.0, 7.7), (x + 0.3, 27.6, 8.3), "cglow", rot=("z", 45, (x, 27.3, 8)))
        for pts in (((3.5, 22.6), (2.1, 23.2)), ((12.5, 22.6), (13.9, 23.2))):
            seg_z(m, pts[0], pts[1], 0.7, 0.8, C)
        for y in (14.5, 15.3):
            lathe(m, [(y, y + 0.35, 1.25, 0, C, None, C, C)], n=10)
        for x in (5.4, 10.3):                                              # подвески на цепочках
            for k in range(3):
                B((x, 17.7 - k * 0.8, 7.85), (x + 0.3, 18.3 - k * 0.8, 8.15), C)
            G((x - 0.25, 15.3, 7.75), (x + 0.55, 16.1, 8.25), "cglow", rot=("y", 45, (x + 0.15, 15.7, 8)))
    elif cap == "gold":
        # Солнечный венец (п. 4.107): кольцо вокруг сердечника, двенадцать лучей-языков — широких у кольца, острых
        # на концах, длинные через короткий (палочки с огоньками на концах читались штурвалом); когти держат снизу
        ring_z(m, 8, 23, 4.2, 0.85, 1.15, C, n=24)
        ring_z(m, 8, 23, 3.55, 0.3, 0.7, C, n=24)                          # внутренний бортик
        for k in range(12):
            a = math.radians(k * 30 + 15)
            if math.sin(a) < -0.6:
                continue
            ln = 7.0 if k % 2 == 0 else 5.75
            pts = [(8 + r * math.cos(a), 23 + r * math.sin(a)) for r in (4.45, 4.45 + (ln - 4.45) / 3, 4.45 + (ln - 4.45) * 2 / 3, ln)]
            chain_z(m, pts, 1.25 if k % 2 == 0 else 0.95, 0.22, 0.75, 0.4, C)
        claw = [(6.3, 18.6), (6.0, 20.0), (6.3, 21.4), (7.0, 22.3)]
        for pts in (claw, mirror_pts(claw)):
            chain_z(m, pts, 0.7, 0.45, 0.7, 0.45, C)
        for pts in ([(z, y) for z, y in claw], [(16 - z, y) for z, y in claw]):
            for i in range(len(pts) - 1):
                seg_x(m, pts[i], pts[i + 1], 0.6, 0.6, C)
        G((7.6, 18.3, 5.6), (8.4, 19.1, 5.75), "cglow")
    elif cap == "starsilver":
        # Лунный серп: толстый в середине, тонкий к рогам, открыт вправо; вокруг — звёзды-ромбики
        n = 14
        prev = None
        for i in range(n + 1):
            t = i / n
            a = math.radians(62 + 236 * t)
            r = 4.0
            p = (8.6 + r * math.cos(a), 23 + r * math.sin(a))
            if prev:
                w = 0.55 + 1.25 * math.sin(math.pi * (t - 0.5 / n))
                seg_z(m, prev, p, w, 1.15, C, over=0.15)
            prev = p
        seg_z(m, (4.6, 23.0), (3.1, 23.3), 0.8, 0.8, C)                   # шип на спинке
        for (x, y, s) in ((11.7, 27.5, 0.75), (12.7, 23.3, 0.95), (11.3, 19.3, 0.65), (10.3, 29.6, 0.5), (13.5, 25.8, 0.45)):
            G((x - s / 2, y - s / 2, 8 - s / 2), (x + s / 2, y + s / 2, 8 + s / 2), "cglow", rot=("z", 45, (x, y, 8)))
        for y in (14.7, 15.5):
            lathe(m, [(y, y + 0.35, 1.35, 0, C, None, C, C)], n=12)
    elif cap == "ether_steel":
        # Эфирная лилия (п. 4.107; клетка из четырёх клинков читалась прутьями): два боковых клинка раскрываются
        # от чаши наружу и вверх, у основания — завитки вниз; за сердечником — высокий лепесток-клинок
        side = [(6.4, 18.4), (5.2, 19.5), (4.35, 21.1), (3.95, 23.0), (3.95, 24.8), (3.55, 26.4), (2.75, 27.7), (1.9, 28.5)]
        curl = [(6.0, 18.9), (4.7, 18.6), (3.85, 17.75), (3.75, 16.8)]
        for pts in (side, mirror_pts(side)):
            chain_z(m, pts, 1.45, 0.3, 0.85, 0.5, C)
        for pts in (curl, mirror_pts(curl)):
            chain_z(m, pts, 0.85, 0.3, 0.7, 0.45, C)
        prof = [(18.4, 0.85), (20.2, 1.1), (22.2, 1.6), (24.4, 2.15), (26.4, 2.05), (28.2, 1.45), (29.6, 0.75), (30.7, 0.18)]
        for (y0, w0), (y1, w1) in zip(prof, prof[1:]):                    # задний лепесток: брусья по высоте, плавно
            seg_z(m, (8.0, y0), (8.0, y1), (w0 + w1) * 0.42, 0.55, C, zc=9.85, over=0.15)
        lathe(m, [(18.2, 18.85, 1.95, 0, C, None, C, C)], n=12)            # венчик чаши
        for (x, y) in ((8 - 3.95, 23.9), (8 + 3.95, 23.9)):                # огранённые камни в клинках
            G((x - 0.36, y - 0.36, 7.5), (x + 0.36, y + 0.36, 8.5), "cglow", rot=("z", 45, (x, y, 8)))
    elif cap == "silent":
        # Безмолвное навершие (п. 4.107; кольцо с овалом внутри, а потом чаша с веером шипов над сердечником читались
        # глазом): тёмная чаша-полукольцо держит сердечник снизу, из её краёв поднимаются два зазубренных рога с шипами
        # наружу — сверху открыто (огоньки на чаше под сердечником складывались в улыбку — без них); цепи с грузиками
        ring_z(m, 8, 23, 3.9, 1.35, 1.7, C, n=10, a0=192, a1=348)
        ring_z(m, 8, 23, 3.15, 0.3, 1.0, "dark", n=10, a0=196, a1=344)
        horn = [(4.2, 21.9), (3.85, 23.6), (3.8, 25.3), (4.1, 26.9), (4.75, 28.2), (5.55, 29.1)]
        for sg in (-1, 1):
            pts = horn if sg < 0 else mirror_pts(horn)
            chain_z(m, pts, 1.55, 0.25, 1.5, 0.6, C)
            for thorn in ([(3.85, 24.2), (2.75, 24.75), (2.05, 25.75)], [(4.15, 27.0), (3.2, 27.9), (2.85, 29.0)],
                          [(5.6, 19.5), (4.3, 19.05), (3.4, 18.1)]):
                chain_z(m, thorn if sg < 0 else mirror_pts(thorn), 0.85, 0.22, 0.9, 0.5, C)
        for x in (5.0, 10.7):
            for k in range(3):
                B((x, 17.7 - k * 0.8, 7.85), (x + 0.3, 18.3 - k * 0.8, 8.15), "dark")
            B((x - 0.35, 15.0, 7.65), (x + 0.65, 15.9, 8.35), "dark")

    staff_core(m)
    m.data["display"] = {
        "thirdperson_righthand": hand,
        "firstperson_righthand": first,
        "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.4, 0.4, 0.4]},
        "fixed": {"rotation": [0, 0, 45], "translation": [0, 0, 0], "scale": [0.6, 0.6, 0.6]},
    }
    out = model_out("item", f"staff3d_{shaft}_{cap}")
    m.data["elements"] = m.elements
    out.write_text(json.dumps(m.data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def staff_item_json(shaft, cap):
    """Посох: в инвентаре — плоские слои (handheld), во всех остальных видах — StaffRenderer (п. 4.52): он рисует
    3D-модель staff3d_<древко>_<навершие> с её трансформами, наклоняет посох по позе (удар, удержание) и добавляет
    ауру вокруг сердечника (GeckoLib)."""
    # Значок (п. 4.56) — из этой же 3D-модели (tools/GenIcons.py): тело и сердечник с искрами, сердечник красит
    # цвет эссенции (tintindex 1).
    sprite = {"parent": "minecraft:item/handheld", "textures": {
        "layer0": f"arcanum:item/staff_icon_{shaft}_{cap}", "layer1": f"arcanum:item/staff_icon_core_{cap}"}}
    return {"loader": "neoforge:separate_transforms", "gui_light": "front",
            "base": {"parent": "minecraft:builtin/entity", "textures": {"particle": f"arcanum:item/staff_shaft_{shaft}"}},
            "perspectives": {"gui": sprite}}


def sigil_sockets():
    """Гнёзда печатей (п. 4.61): оправа-кольцо с четырьмя лапками и гнездом посередине. Латунное — пустое тёмное гнездо,
    звёздное — серебро со звёздочкой и голубыми камешками, эфирное — сталь со светящимся кристаллом в гнезде."""
    tiers = {"brass_sigil_socket": (BRASS, None, None), "star_sigil_socket": (STARSILVER, [0x0C1830, 0x1A3A6A, 0x3A6CB0, 0x6AA0E0, 0x9AC8F4, 0xD8F0FF], "star"),
             "ether_sigil_socket": (ETHER_STEEL, [0x0A2A34, 0x14506A, 0x2486A8, 0x4CC0DE, 0x8AE6F6, 0xE0FCFF], "crystal")}
    hole = [0x050406, 0x0A080C, 0x100C14, 0x16121A, 0x1C1622, 0x241C2C]
    for name, (metal, gem, kind) in tiers.items():
        ic = Icon(seed_of(name))

        def fn(x, y, metal=metal, gem=gem, kind=kind):
            dx, dy = x - 8, y - 8
            r = math.hypot(dx, dy)
            a = math.atan2(dy, dx)
            prong = r < 7.6 and abs(((a + math.pi / 4) % (math.pi / 2)) - math.pi / 4) < 0.22 and r > 4.5
            if 4.2 <= r <= 6.3 or prong:
                return (metal, None)
            if r < 4.2:
                if kind == "crystal" and abs(dx) + abs(dy) < 3.4:
                    return (gem, 4 if dy < 0 else 3)
                if kind == "star":
                    star = r < 3.2 and (abs(dx) < 0.6 or abs(dy) < 0.6 or abs(abs(dx) - abs(dy)) < 0.5)
                    if star:
                        return (gem, 5 if r < 1.2 else 4)
                return (hole, 1 if r > 2.5 else 0)
            return None
        ic.shape(fn)
        glints = [(5, 4, 0xFFFFFF)] + ([(8, 8, 0xE8FFFF)] if kind == "crystal" else [])
        ic.render(f"item/{name}", glints=glints)
        (RES / "models" / "item" / f"{name}.json").write_text(json.dumps(
            {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{name}"}}, indent=2) + "\n",
            encoding="utf-8", newline="\n")


def staff():
    staff_sprites()
    staff_textures()
    overrides = []
    for si, s in enumerate(SHAFTS):
        for ci, c in enumerate(CAPS):
            staff_model(s, c, STAFF_HAND, STAFF_TRY.get((s, c), STAFF_FIRST))
            if si or ci:
                path = RES / "models" / "item" / f"staff_{s}_{c}.json"
                path.write_text(json.dumps(staff_item_json(s, c), indent=2) + "\n", encoding="utf-8", newline="\n")
                overrides.append({"predicate": {"arcanum:shaft": si, "arcanum:cap": ci}, "model": f"arcanum:item/staff_{s}_{c}"})
    root = staff_item_json("oak", "copper")
    root["_comment"] = ("Свойства — номера древка и навершия (StaffParts). Переопределения идут по возрастанию: выигрывает "
                        "последнее подходящее. Файл пишет tools/GenArt.py (веха «Арт», часть 4).")
    root["overrides"] = overrides
    (RES / "models" / "item" / "staff.json").write_text(json.dumps(root, indent=2, ensure_ascii=False) + "\n",
                                                         encoding="utf-8", newline="\n")



def monocle_worn():
    """Монокль на голове: латунная оправа перед глазом, стекло и цепочка к виску. В слоте головы предмет рисуется
    в пространстве, где голова занимает 1.6…14.4 по каждой оси (1 пиксель скина = 1.6 единицы), лицо — сторона north."""
    glass(601, "item/monocle_lens", gleam=(3,))
    m = Model({"particle": "arcanum:item/monocle", "brass": "arcanum:block/crucible_brass",
               "lens": "arcanum:item/monocle_lens"}, parent=None, render_type="minecraft:translucent")
    del m.data["parent"]
    cx, cy, z0, z1 = MONOCLE_EYE[0], MONOCLE_EYE[1], 0.85, 1.5
    m.box((cx - 2.2, cy + 1.4, z0), (cx + 2.2, cy + 2.2, z1), "brass")
    m.box((cx - 2.2, cy - 2.2, z0), (cx + 2.2, cy - 1.4, z1), "brass")
    m.box((cx - 2.2, cy - 1.4, z0), (cx - 1.4, cy + 1.4, z1), "brass")
    m.box((cx + 1.4, cy - 1.4, z0), (cx + 2.2, cy + 1.4, z1), "brass")
    m.box((cx - 1.4, cy - 1.4, 1.15), (cx + 1.4, cy + 1.4, 1.2), "lens", faces=("north", "south"))
    side = 14.65 if cx > 8 else 1.35
    step = 1 if cx > 8 else -1
    links = [(cx + step * 2.0, cy - 2.6), (cx + step * 2.9, cy - 3.3)]
    for (x, y) in links:
        m.box((x - 0.3, y - 0.3, 1.0), (x + 0.3, y + 0.3, 1.4), "brass")
    for zz in (2.4, 3.8, 5.2):
        m.box((side - 0.3, cy - 3.5, zz - 0.3), (side + 0.3, cy - 2.9, zz + 0.3), "brass")
    m.data["display"] = {"head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}}
    m.data["elements"] = m.elements
    (RES / "models" / "item" / "monocle_worn.json").write_text(json.dumps(m.data, indent=2) + "\n", encoding="utf-8", newline="\n")
    (RES / "models" / "item" / "monocle.json").write_text(json.dumps({
        "loader": "neoforge:separate_transforms", "gui_light": "front",
        "base": {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/monocle"}},
        "perspectives": {"head": {"parent": "arcanum:item/monocle_worn"}},
    }, indent=2) + "\n", encoding="utf-8", newline="\n")


# ---------- аксессуары на игроке (п. 4.67) ----------
# Надетый вид — вид HEAD модели предмета (loader separate_transforms): в инвентаре и в руке остаётся значок.
# Корона — в пространстве головы, как Монокль (голова 1.6…14.4, 1 пиксель скина = 1.6). Амулет и кольцо рисует
# AccessoryLayer в пространстве тела и руки: модель (8, 16, 8) — шея / плечевой шарнир, 1 единица = 1 пиксель скина,
# y вверх, лицо — north (−z).

def worn_textures():
    """Ровные текстуры для мелких деталей надетых аксессуаров: основной тон, на гранях — свет игры."""
    tex = {"worn_gold": GOLD, "worn_silver": SILVERY, "worn_gem_blue": ramp_of(0x3A8FD8), "worn_gem_grey": ramp_of(0x6A6A78),
           "worn_gem_green": ramp_of(0x3EA83A), "worn_gem_dark": ramp_of(0x2A2A3A)}
    for name, pal in tex.items():
        t = Tex(seed_of(name), 16, 16, k=1)
        for y in range(16):
            for x in range(16):
                t.fput(x, y, pal[3] if (x + y) % 7 else pal[4])
        t.save(f"item/{name}")


def worn_item(name, sprite, worn_model):
    (RES / "models" / "item" / f"{name}.json").write_text(json.dumps({
        "loader": "neoforge:separate_transforms", "gui_light": "front",
        "base": {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{sprite}"}},
        "perspectives": {"head": {"parent": f"arcanum:item/{worn_model}"}},
    }, indent=2) + "\n", encoding="utf-8", newline="\n")


def worn_model(name, textures, build):
    m = Model({k: f"arcanum:item/{v}" for k, v in textures.items()} | {"particle": f"arcanum:item/{textures['metal']}"}, parent=None)
    del m.data["parent"]
    build(m)
    m.data["display"] = {"head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}}
    m.data["elements"] = m.elements
    (RES / "models" / "item" / f"{name}.json").write_text(json.dumps(m.data, indent=2) + "\n", encoding="utf-8", newline="\n")


def glow_last(m, n=1):
    for el in m.elements[-n:]:
        el["neoforge_data"] = dict(GLOW)


def crown_worn(m):
    """Корона Безмолвия: серебряный обруч поверх головы, зубцы по кругу (спереди и сзади — три, по бокам — по два,
    средний передний выше), тёмные камни безмолвия — большой спереди и малые на боковых зубцах."""
    P = lambda p: 1.6 + 1.6 * p
    o = 0.4

    def B(lo, hi, tex):
        m.box(tuple(P(v) for v in lo), tuple(P(v) for v in hi), tex)
    y0, y1 = 6.6, 7.8
    B((-o, y0, -o), (8 + o, y1, 0), "metal")
    B((-o, y0, 8), (8 + o, y1, 8 + o), "metal")
    B((-o, y0, 0), (0, y1, 8), "metal")
    B((8, y0, 0), (8 + o, y1, 8), "metal")
    for z0, z1 in ((-o, 0), (8, 8 + o)):  # спереди и сзади
        for cx, top in ((1.2, 9.0), (4.0, 9.8), (6.8, 9.0)):
            B((cx - 0.6, y1, z0), (cx + 0.6, y1 + 0.9, z1), "metal")
            B((cx - 0.3, y1 + 0.9, z0), (cx + 0.3, top, z1), "metal")
    for x0, x1 in ((-o, 0), (8, 8 + o)):  # по бокам
        for cz in (2.7, 5.3):
            B((x0, y1, cz - 0.5), (x1, y1 + 0.7, cz + 0.5), "metal")
            B((x0, y1 + 0.7, cz - 0.25), (x1, y1 + 1.3, cz + 0.25), "metal")
    B((3.5, 6.8, -o - 0.25), (4.5, 7.6, -o), "gem")
    for cx in (1.2, 6.8):
        B((cx - 0.3, 7.0, -o - 0.2), (cx + 0.3, 7.5, -o), "gem")
    for x0, x1 in ((-o - 0.2, -o), (8 + o, 8 + o + 0.2)):
        B((x0, 7.0, 3.7), (x1, 7.5, 4.3), "gem")


def amulet_worn(gem_glow):
    def build(m):
        """Амулет: золотая цепочка буквой V от верха груди к подвеске (звенья поочерёдно — вдоль и поперёк),
        ушко, золотая подвеска-треугольник и камень спереди. Модель — в пространстве тела (см. выше)."""
        def B(lo, hi, tex):  # px: x — от середины груди, y — вниз от шеи, z — от середины тела (грудь — −2)
            (x0, y0, z0), (x1, y1, z1) = lo, hi
            m.box((8 + x0, 16 - y1, 8 + z0), (8 + x1, 16 - y0, 8 + z1), tex)
        zc0, zc1 = -2.6, -2.3  # цепочка — перед курткой скина (−2,25)
        for side in (-1, 1):
            for i in range(7):
                t = i / 6
                cx, cy = side * (2.6 - 2.1 * t), 0.15 + 3.6 * t
                w, h = (0.6, 0.35) if i % 2 == 0 else (0.35, 0.6)
                B((cx - w / 2, cy - h / 2, zc0), (cx + w / 2, cy + h / 2, zc1), "metal")
        B((-0.4, 3.6, -2.85), (0.4, 4.1, -2.45), "metal")  # ушко
        for i, (y0, w) in enumerate(((4.1, 3.2), (4.7, 2.4), (5.3, 1.6), (5.9, 0.8))):
            B((-w / 2, y0, -2.95), (w / 2, y0 + 0.6, -2.35), "metal")
        for (y0, y1, w) in ((4.4, 4.9, 2.0), (4.9, 5.4, 1.2), (5.4, 5.8, 0.5)):
            B((-w / 2, y0, -3.1), (w / 2, y1, -2.95), "gem")
            if gem_glow:
                glow_last(m)
    return build


def ring_worn(m):
    """Кольцо шагов: золотой ободок вокруг кисти и зелёный камень спереди. Пространство руки: модель (8, 16, 8) —
    плечевой шарнир правой руки, рука (широкая) — x −3…1, y −2…10 вниз, z −2…2; кольцо — внизу, на кисти."""
    def B(lo, hi, tex):
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        m.box((8 + x0, 16 - y1, 8 + z0), (8 + x1, 16 - y0, 8 + z1), tex)
    o = 0.35
    ya, yb = 9.2, 10.0
    B((-3 - o, ya, -2 - o), (1 + o, yb, -2), "metal")
    B((-3 - o, ya, 2), (1 + o, yb, 2 + o), "metal")
    B((-3 - o, ya, -2), (-3, yb, 2), "metal")
    B((1, ya, -2), (1 + o, yb, 2), "metal")
    B((-1.5, 9.15, -2 - o - 0.3), (-0.5, yb, -2 - o), "gem")
    glow_last(m)


def accessory_worn_models():
    worn_textures()
    worn_model("crown_of_silence_worn", {"metal": "worn_silver", "gem": "worn_gem_dark"}, crown_worn)
    worn_item("crown_of_silence", "crown_of_silence", "crown_of_silence_worn")
    worn_model("silent_amulet_worn", {"metal": "worn_gold", "gem": "worn_gem_grey"}, amulet_worn(False))
    worn_item("silent_amulet", "silent_amulet", "silent_amulet_worn")
    worn_model("reserve_amulet_worn", {"metal": "worn_gold", "gem": "worn_gem_blue"}, amulet_worn(True))
    worn_item("reserve_amulet", "reserve_amulet", "reserve_amulet_worn")
    worn_model("step_ring_worn", {"metal": "worn_gold", "gem": "worn_gem_green"}, ring_worn)
    worn_item("step_ring", "step_ring", "step_ring_worn")


MONOCLE_EYE = (11.2, 7.2)



# ---------- Часть 5: мобы. Геометрия — JSON для arcanum.client.JsonEntityModels, текстура — из той же модели ----------
# Куб: origin/size в единицах модели (y вниз, как у сущностей), role — какой «кистью» красить. Развёртку кубов
# генератор раскладывает сам (полки по высоте), поэтому UV не задаётся руками. Скин — {роль: кисть}: одна геометрия,
# несколько текстур (голем — 7 материалов).

class ECube:
    def __init__(self, origin, size, role, inflate=0.0, mirror=False, box=None):
        self.origin, self.size, self.role, self.inflate, self.mirror = origin, size, role, inflate, mirror
        self.uv = (0, 0)
        self.box = box  # п. 4.103: (lo, hi) в координатах модели (y вверх) — для кистей по телу (face_xyz)


# п. 4.103: куб, грань которого сейчас красится, — кисти «по телу» берут из него координаты текселей
_CUR = {}


def face_xyz(face, x, y, w, h, K):
    """Координаты модели (пиксели, y вверх, без поворотов костей) центров текселей грани — массивы (H·K, W·K).
    Соответствие углов развёртки и вершин — как у ModelPart.Cube (см. tools/blender/entity_ao.cube_quads)."""
    c = _CUR["cube"]
    (lx, ly, lz), (hx, hy, hz) = c.box
    x0, y0, z0, x1, y1, z1 = lx, 24 - hy, lz, hx, 24 - ly, hz
    if c.mirror:
        x0, x1 = x1, x0
    v = [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)]
    idx = {"up": (5, 4, 0, 1), "down": (2, 3, 7, 6), "right": (0, 4, 7, 3), "front": (1, 0, 3, 2), "left": (5, 1, 2, 6),
           "back": (4, 5, 6, 7)}[face]
    p = np.array([v[i] for i in idx], dtype=float)  # p0 ↔ (u2, v1), p1 ↔ (u1, v1), p2 ↔ (u1, v2), p3 ↔ (u2, v2)
    W, H = w * K, h * K
    a = ((np.arange(W) + 0.5) / W)[None, :, None]
    b = ((np.arange(H) + 0.5) / H)[:, None, None]
    P = (1 - b) * ((1 - a) * p[1] + a * p[0]) + b * ((1 - a) * p[2] + a * p[3])
    return P[..., 0], 24 - P[..., 1], P[..., 2]


def _waves(seed, period, n=10):
    """Сумма n синусоид по случайным направлениям — гладкое «пятнистое» поле в объёме модели, −1…1."""
    rnd = random.Random(seed)
    ws = []
    for _ in range(n):
        d = np.array([rnd.gauss(0, 1) for _ in range(3)])
        d /= np.linalg.norm(d) + 1e-9
        ws.append((d * 2 * math.pi / (period * rnd.uniform(0.8, 1.25)), rnd.uniform(0, 2 * math.pi)))

    def f(X, Y, Z):
        s = sum(np.sin(k[0] * X + k[1] * Y + k[2] * Z + ph) for k, ph in ws)
        return s / math.sqrt(n / 2)
    return f


def body_brush(fn, faces=("up", "down", "right", "front", "left", "back")):
    """Кисть по телу (п. 4.103): fn(X, Y, Z, rgb) → новый rgb (массивы) для уже нарисованной грани — узор, пятна,
    полосы и светотень идут по модели целиком, через стыки брусков, а не каждый брусок сам по себе."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face not in faces or "cube" not in _CUR or _CUR["cube"].box is None:
            return
        K = t.k
        X0, Y0, W, H = x * K, y * K, w * K, h * K
        if W <= 0 or H <= 0:
            return
        reg = np.asarray(t.img.crop((X0, Y0, X0 + W, Y0 + H))).astype(np.float64)
        Xs, Ys, Zs = face_xyz(face, x, y, w, h, K)
        rgb = fn(Xs, Ys, Zs, reg[..., :3])
        reg[..., :3] = np.clip(rgb, 0, 255)
        t.img.paste(Image.fromarray(np.round(reg).astype(np.uint8), "RGBA"), (X0, Y0))
    return brush


def spots3d(col, period=3.0, thr=0.9, seed=1, mask=None, soft=0.25, rim=None):
    """Пятна по телу: там, где поле _waves выше thr, шерсть тонируется в col (с краем soft); rim — тёмная кайма
    розетки вокруг светлой середины (рысь, леопардовая окраска); mask(X, Y, Z) — где пятна вообще бывают."""
    f = _waves(seed, period)
    c = np.array(rgba(col)[:3], dtype=float)
    cr = None if rim is None else np.array(rgba(rim)[:3], dtype=float)

    def fn(X, Y, Z, rgb):
        v = f(X, Y, Z)
        k = np.clip((v - thr) / soft, 0, 1)
        if mask is not None:
            k = k * mask(X, Y, Z)
        out = rgb * (1 - k[..., None]) + c * k[..., None]
        if cr is not None:
            ring = np.clip(1 - np.abs(v - thr) / soft, 0, 1) * (mask(X, Y, Z) if mask is not None else 1)
            out = out * (1 - ring[..., None]) + cr * ring[..., None]
        return out
    return body_brush(fn)


def shade3d(fn):
    """Светотень по телу: fn(X, Y, Z) → множитель яркости (брюхо светлее, хребет темнее, низ лап темнее)."""
    return body_brush(lambda X, Y, Z, rgb: rgb * fn(X, Y, Z)[..., None])


class EPart:
    def __init__(self, name, pivot, cubes, rot=(0, 0, 0), children=()):
        self.name, self.pivot, self.cubes, self.rot, self.children = name, pivot, cubes, rot, list(children)


def pixel_grid(tex):
    """Сводит каждый блок K×K текселей (один пиксель модели) к одному цвету — среднему непрозрачных; блок без
    непрозрачных остаётся прозрачным. Острова развёртки выровнены по пикселям модели, соседние грани не смешиваются."""
    K = tex.k
    if K <= 1:
        return
    a = np.asarray(tex.img).astype(np.float64)
    H, W = a.shape[:2]
    blocks = a.reshape(H // K, K, W // K, K, 4)
    op = (blocks[..., 3] > 0)[..., None]
    n = op.sum(axis=(1, 3))
    rgb = (blocks[..., :3] * op).sum(axis=(1, 3)) / np.maximum(n, 1)
    out = np.zeros((H // K, W // K, 4))
    out[..., :3] = rgb
    # прозрачность — средняя непрозрачных (п. 4.72: полупрозрачная тень капюшона), у обычных пикселей — 255
    out[..., 3] = np.where(n[..., 0] > 0, (blocks[..., 3] * op[..., 0]).sum(axis=(1, 3)) / np.maximum(n[..., 0], 1), 0)
    full = np.repeat(np.repeat(out, K, axis=0), K, axis=1)
    tex.img = Image.fromarray(np.clip(np.round(full), 0, 255).astype(np.uint8), "RGBA")


def unwrap(u, v, w, h, d):
    return {"up": (u + d, v, w, d), "down": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h)}


def all_cubes(parts):
    for p in parts:
        yield from p.cubes
        yield from all_cubes(p.children)


def pack(parts, tw, th):
    cubes = list(all_cubes(parts))
    dims = lambda c: (math.ceil(c.size[0]), math.ceil(c.size[1]), math.ceil(c.size[2]))
    order = sorted(cubes, key=lambda c: -(dims(c)[2] + dims(c)[1]))
    x = y = shelf = 0
    for c in order:
        w, h, d = dims(c)
        cw, ch = 2 * (w + d), d + h
        if x + cw > tw:
            x, y, shelf = 0, y + shelf, 0
        if y + ch > th:
            raise ValueError(f"развёртки не влезли в {tw}×{th}")
        c.uv = (x, y)
        x += cw
        shelf = max(shelf, ch)


class Skin:
    """Кисти по ролям; brush(face, t, g, x, y, w, h, rnd) рисует грань на цветной t и светящейся g."""

    def __init__(self, brushes):
        self.brushes = brushes


def entity_model(name, parts, skins, tw=64, th=64, out_dir=None, tex_dir="entity"):
    """out_dir/tex_dir — для снаряжения на GeckoLib (п. 4.51): исходник в tools/geo_src, текстура в textures/geo."""
    pack(parts, tw, th)

    def part_json(p):
        j = {"name": p.name, "pivot": list(p.pivot), "rotation": list(p.rot),
             "cubes": [{"uv": list(c.uv), "origin": list(c.origin), "size": list(c.size), "inflate": c.inflate,
                        "mirror": c.mirror} for c in p.cubes],
             "children": [part_json(ch) for ch in p.children]}
        if getattr(p, "floating", False):
            j["float"] = True
        return j
    out = (out_dir or RES / "models" / "entity") / f"{name}.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps({"texture": [tw, th], "parts": [part_json(p) for p in parts]}, indent=1) + "\n",
                   encoding="utf-8", newline="\n")
    for tex_name, skin in skins.items():
        t, g = Tex(seed_of(tex_name), tw, th), Tex(seed_of(tex_name) + 1, tw, th)
        for c in all_cubes(parts):
            w, h, d = (math.ceil(v) for v in c.size)
            _CUR["cube"] = c
            brush = skin.brushes.get(c.role) or skin.brushes["*"]
            for face, (x, y, fw, fh) in unwrap(c.uv[0], c.uv[1], w, h, d).items():
                if fw > 0 and fh > 0:
                    brush(face, t, g, x, y, fw, fh, t.rnd)
        if tex_dir == "geo":
            # снаряжение (п. 4.66): каждый пиксель модели — один цвет; без мипмапов любая деталь в полпикселя мерцала
            pixel_grid(t)
            pixel_grid(g)
        t.save(f"{tex_dir}/{tex_name}")
        if any(g.img.getpixel((x, y))[3] for x in range(g.W) for y in range(g.H)):
            g.save(f"{tex_dir}/{tex_name}_glow")


# --- Кисти ---

def surface(pal, lo=2, hi=3, bevel=True, edge=True):
    """Материал моба: грань — выпуклая пластина с фаской, мелкие бугорки, тень к низу боковой грани. edge=False — без
    фаски и тени к низу (п. 4.103): для тел из многих брусков, где светотень идёт по телу целиком (shade3d)."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = x * K, y * K, w * K, h * K
        ys, xs = np.mgrid[0:H, 0:W]
        hm = np.minimum(1.0, np.minimum(np.minimum(xs, W - 1 - xs), np.minimum(ys, H - 1 - ys)) * 0.5 / K) if bevel and edge else np.zeros((H, W))
        hm = hm + bumps(rnd, W, H, max(1, W * H // 12), 0.6 * K, 1.2 * K, 0.3, wrap=False)
        albedo = rnd_field(rnd, W, H, 0.25 if edge else 0.14)
        if edge and face != "up" and face != "down" and H > 4 * K:
            albedo -= np.clip(ys / H - 0.6, 0, 1) * 1.6
        paint_lit(t, X, Y, hm, albedo, pal, lo, hi, strength=1.4 if edge else 0.9, wrap=False)
    return brush


def layered(*brushes):
    def brush(face, t, g, x, y, w, h, rnd):
        for b in brushes:
            b(face, t, g, x, y, w, h, rnd)
    return brush


ALL_FACES = ("up", "down", "right", "front", "left", "back")


def on_faces(faces, fn):
    """Деталь только на этих гранях; fn(t, g, x, y, w, h, rnd)."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face in faces:
            fn(t, g, x, y, w, h, rnd)
    return brush


def glow_fill(color, core=None):
    def brush(face, t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                c = core if core and (xx - x) in range(1, w - 1) and (yy - y) in range(1, h - 1) else color
                t.put(xx, yy, c)
                g.put(xx, yy, c)
    return brush


def gem_glow(color):
    """Светящийся камень (п. 4.103): тёмная оправа по краю, к середине цвет и белое ядро — объём вместо плоского диска."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        for Y in range(y * K, (y + h) * K):
            for X in range(x * K, (x + w) * K):
                u = ((X - x * K) + 0.5) / (w * K) * 2 - 1
                v = ((Y - y * K) + 0.5) / (h * K) * 2 - 1
                d = min(1.0, (u * u + (v + 0.15) ** 2) ** 0.5)
                if d > 0.78:
                    t.fput(X, Y, mix(color, 0x000000, 0.72))
                else:
                    c = mix(mix(color, 0x000000, 0.3), 0xFFFFFF, max(0.0, 1 - d / 0.5) * 0.85)
                    t.fput(X, Y, c)
                    g.fput(X, Y, c, int(120 + 135 * max(0.0, 1 - d / 0.78)))
    return brush


def rivets(pal, step=3):
    def fn(t, g, x, y, w, h, rnd):
        for xx in range(x + 1, x + w - 1, step):
            t.put(xx, y + 1, pal[-1])
            if h > 3:
                t.put(xx, y + h - 2, pal[-1])
    return fn


def seams(pal):
    """Шов пластин по середине грани."""
    def fn(t, g, x, y, w, h, rnd):
        if h >= 5:
            for xx in range(x, x + w):
                t.put(xx, y + h // 2, pal[1])
        if w >= 6:
            for yy in range(y, y + h):
                t.put(x + w // 2, yy, pal[1])
    return fn


def grain(pal):
    def fn(t, g, x, y, w, h, rnd):
        for xx in range(x, x + w):
            if rnd.random() < 0.35:
                for yy in range(y, y + h):
                    if rnd.random() < 0.7:
                        t.put(xx, yy, pal[2])
    return fn


def straw_strands(pal):
    def fn(t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                if (xx + yy * 2) % 3 == 0:
                    t.put(xx, yy, pal[4] if rnd.random() < 0.6 else pal[2])
        for yy in range(y + 1, y + h, 4):
            for xx in range(x, x + w):
                t.put(xx, yy, 0x6A4A22)  # бечёвка
    return fn


def cracks(pal):
    def fn(t, g, x, y, w, h, rnd):
        for _ in range(max(1, w * h // 18)):
            xx, yy = x + rnd.randrange(w), y + rnd.randrange(h)
            for _ in range(3):
                t.put(xx, yy, pal[0])
                xx += rnd.choice((-1, 0, 1))
                yy += 1
                if not (x <= xx < x + w and y <= yy < y + h):
                    break
    return fn


def visor(eye):
    """Забрало: тёмная щель во всю ширину, посередине светящийся глаз."""
    def fn(t, g, x, y, w, h, rnd):
        for xx in range(x, x + w):
            for yy in range(y, y + h):
                t.put(xx, yy, 0x0C0A10)
        for xx in range(x + w // 2 - 1, x + w // 2 + 1):
            for yy in range(y, y + h):
                t.put(xx, yy, eye)
                g.put(xx, yy, eye)
    return fn


def core_window(frame_pal, glow):
    def fn(t, g, x, y, w, h, rnd):
        for xx in range(x, x + w):
            for yy in range(y, y + h):
                edge = xx in (x, x + w - 1) or yy in (y, y + h - 1)
                if edge:
                    t.put(xx, yy, frame_pal[4] if yy == y else frame_pal[2])
                else:
                    c = mix(glow, 0xFFFFFF, 0.5) if (xx - x, yy - y) in ((1, 1),) else glow
                    t.put(xx, yy, c)
                    g.put(xx, yy, c)
    return fn


def rune_mark(color):
    """Небольшая руна-зигзаг посередине грани (для конструктов Порога)."""
    def fn(t, g, x, y, w, h, rnd):
        if w < 3 or h < 3:
            return
        cx, cy = x + w // 2, y + h // 2
        for (dx, dy) in ((0, -1), (0, 0), (0, 1), (-1, -1), (1, 1)):
            t.put(cx + dx, cy + dy, color)
            g.put(cx + dx, cy + dy, color)
    return fn


# --- Голем: одна модель, семь материалов (+ два конструкта Порога на ней же) ---

GOLEM_MATERIALS = {
    "straw": ([0x5A4416, 0x8A6A26, 0xB8923A, 0xD8B452, 0xECCE72, 0xF8E6A0], "straw"),
    "clay": ([0x4A505C, 0x646C7A, 0x808896, 0x9AA2B0, 0xB4BCC8, 0xD0D6DE], "clay"),
    "wood": ([0x3A2614, 0x5A3C20, 0x7A5430, 0x966C40, 0xB08654, 0xC8A06A], "wood"),
    "stone": (GREY, "stone"),
    "iron": ([0x3A3A40, 0x5A5A62, 0x7A7A84, 0x9A9AA4, 0xBCBCC4, 0xDEDEE4], "metal"),
    "starsilver": (STARSILVER, "metal"),
    "ether_steel": (ETHER_STEEL, "metal"),
}


def golem_skin(pal, kind, eye=0x7FE0FF, joint=None, runes=None):
    joint = joint or (BRASS if kind == "metal" else [0x2A1C10, 0x4A3220, 0x6A4A2E, 0x8A6440, 0xA88056, 0xC09A70])
    base = surface(pal)
    detail = on_faces(ALL_FACES, {"straw": straw_strands(pal), "wood": grain(pal), "stone": cracks(pal), "clay": cracks(pal),
                                  "metal": seams(pal)}[kind])
    plate = layered(base, detail)
    if kind == "metal":
        plate = layered(base, detail, on_faces(("front", "back", "left", "right"), rivets(joint)))
    extra = on_faces(("front", "back", "left", "right"), rune_mark(runes)) if runes else (lambda *a: None)
    return Skin({
        "*": layered(plate, extra),
        "chest": layered(plate, extra),
        "head": layered(plate, on_faces(("front",), grille)),
        "collar": surface(joint, 2, 3),
        "belt": layered(surface(joint, 1, 2), on_faces(("front",), lambda t, g, x, y, w, h, r: t.rect(x + w // 2 - 1, y, x + w // 2 + 1, y + h, BRASS[5]))),
        "band": surface(joint, 3, 4),
        "bolt": surface(joint, 3, 5),
        "visor": plate,
        "core": layered(surface(joint), on_faces(("front",), core_window(joint, eye))),
        "pack": layered(surface(IRON), on_faces(("back",), seams(IRON))),
        "chimney": layered(surface(IRON, 1, 2), on_faces(("up",), lambda t, g, x, y, w, h, r: t.rect(x, y, x + w, y + h, 0x0A0A0A))),
        "crest": surface(joint),
        "bulb": glow_fill(eye, mix(eye, 0xFFFFFF, 0.6)),
        "pauldron": layered(surface(joint) if kind == "metal" else plate, extra),
        "upper_arm": surface(joint, 1, 2),
        "forearm": layered(plate, extra),
        "fist": layered(plate, on_faces(("front", "down"), knuckles)),
        "thigh": surface(joint, 1, 2),
        "knee": surface(joint, 3, 4),
        "boot": plate,
    })


def grille(t, g, x, y, w, h, rnd):
    """Решётка рта внизу лица."""
    for xx in range(x + 1, x + w - 1, 2):
        t.put(xx, y + h - 2, 0x0C0A10)
        t.put(xx, y + h - 1, 0x0C0A10)


def knuckles(t, g, x, y, w, h, rnd):
    """Щели между пальцами кулака."""
    for xx in range(x + 1, x + w - 1, 1 if w < 4 else 2):
        for yy in range(y, y + max(1, h - 1)):
            t.put(xx, yy, 0x1A1A1A)


def golem_visor_fix(skin, eye):
    skin.brushes["crystal"] = glow_fill(eye, 0xFFFFFF)
    """Забрало красится целиком: сверху и с боков — материал, спереди — щель с глазом."""
    base = skin.brushes["head"]
    skin.brushes["visor"] = lambda face, t, g, x, y, w, h, rnd: (visor(eye)(t, g, x, y, w, h, rnd) if face == "front"
                                                                  else base(face, t, g, x, y, w, h, rnd))
    return skin


def cloth(pal, lo=2, hi=3):
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = x * K, y * K, w * K, h * K
        ys, xs = np.mgrid[0:H, 0:W]
        hm = np.sin(xs * (2 * math.pi / (3 * K)) + rnd.random()) * 0.7 + bumps(rnd, W, H, max(1, W * H // 16), 0.6 * K, 1.0 * K, 0.2, wrap=False)
        albedo = rnd_field(rnd, W, H, 0.2)
        if face != "up" and face != "down" and H > 3 * K:
            albedo -= (ys >= H - 2 * K) * 0.9
        paint_lit(t, X, Y, hm, albedo, pal, lo, hi, strength=1.3, wrap=False)
    return brush


def fur(pal, edge=True):
    """Шерсть прядями; edge — темнить низ каждой боковой грани (бруски-ярусы). Где светотень идёт по телу
    (shade3d, п. 4.103), edge=False: иначе каждый брусок в своей тени и тело читается стопкой плит."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = x * K, y * K, w * K, h * K
        hm = np.zeros((H, W))
        albedo = rnd_field(rnd, W, H, 0.25 if edge else 0.12)   # edge=False — спокойная шерсть: форму даёт shade3d
        for xx in range(W):
            yy = -rnd.randrange(3 * K)
            while yy < H:
                length = rnd.randint(2 * K, 3 * K)
                for k in range(length):
                    if 0 <= yy + k < H:
                        hm[yy + k, xx] = 0.8 - k * 0.5 / K + rnd.uniform(-0.1, 0.1)
                yy += length
        if edge and face not in ("up", "down") and H > 4 * K:
            albedo -= np.clip(np.mgrid[0:H, 0:W][0] / H - 0.65, 0, 1) * 1.8
        if edge:
            paint_lit(t, X, Y, hm, albedo, pal, 2, 3, strength=1.5, wrap=False)
        else:   # пряди мягче и без глубоких провалов — мелкие грани не пестрят каждая по-своему
            paint_lit(t, X, Y, hm, albedo, pal, 2, 3, strength=0.8, wrap=False, relief=0.25, dither=0.1)
    return brush


def transparent(face, t, g, x, y, w, h, rnd):
    pass


def tatters(pal):
    """Рваный край: полосы ткани разной длины, остальное прозрачно (плоскости-лохмотья)."""
    def brush(face, t, g, x, y, w, h, rnd):
        for xx in range(x, x + w):
            length = rnd.randint(max(1, h // 2), h)
            for yy in range(y, y + length):
                t.put(xx, yy, pal[2 if (xx % 2) else 1])
    return brush


def hood_face(eye, rim, mouth=None):
    """Лицо в капюшоне: тёмная глубина, кайма ткани по краю, два светящихся глаза (и рот «О», если задан)."""
    def fn(t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                edge = xx in (x, x + w - 1) or yy == y
                t.put(xx, yy, rim if edge else 0x08060C)
        ey = y + h // 2 - 1
        for ex in (x + w // 2 - 2, x + w // 2 + 1):
            t.put(ex, ey, eye)
            g.put(ex, ey, eye)
        if mouth:
            mx, my = x + w // 2 - 1, y + h - 3
            for (dx, dy) in ((0, 0), (1, 0), (0, 1), (1, 1)):
                t.put(mx + dx, my + dy, mouth)
                g.put(mx + dx, my + dy, mouth)
    return fn


def eyes3(eye):
    def fn(t, g, x, y, w, h, rnd):
        for (dx, dy) in ((1, 1), (w - 2, 1), (w // 2, 0)):
            t.put(x + dx, y + dy, eye)
            g.put(x + dx, y + dy, eye)
    return fn


def teeth(fn_rows=1):
    def fn(t, g, x, y, w, h, rnd):
        for xx in range(x, x + w, 2):
            t.put(xx, y, 0xE8E0C8)
    return fn


def jelly(pal, alpha):
    """Студень: полупрозрачная заливка, светлая кромка сверху слева."""
    def brush(face, t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                edge = xx == x or yy == y
                c = pal[4] if edge else pal[3 if rnd.random() < 0.8 else 2]
                t.put(xx, yy, c, 210 if edge else alpha)
    return brush


def nucleus(pal, eye):
    def brush(face, t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                t.put(xx, yy, pal[rnd.choice((0, 1, 1, 2))])
        if face == "front":
            cx, cy = x + w // 2, y + h // 2
            for (dx, dy) in ((-1, 0), (0, 0), (0, -1), (-1, -1)):
                t.put(cx + dx, cy + dy, eye)
                g.put(cx + dx, cy + dy, eye)
            t.put(cx, cy, 0x000000)
            g.put(cx, cy, 0x000000, 0)
    return brush


# --- Порченый зверь ---

# ---------- Часть 5б: существа на GeckoLib — подробные модели с риггом и вариантами (п. 4.54) ----------
# Части — в «верхних» абсолютных координатах (GP, gbox: y вверх от земли, морда к −z), как у снаряжения (п. 4.51);
# GP переводит их в Java-оси исходника models/entity/<имя>.json. Кости root/torso/neck/head задаются здесь же —
# GenGeo только переводит формат. Парные кости — с суффиксом _r, левая получается зеркалом (side). floating —
# части, которые двигает анимация (орбиты, короны): под них не запекается затенение. Ключевые кадры — в GenGeo.

def side(gp):
    """Правая кость и её зеркальная левая (_r → _l, вместе с детьми)."""
    return [gp, mirror_gp(gp, gp.name[:-2] + "_l")]


def ring_boxes(cx, cy, cz, r, n, size, role, h=None, phase=0.0, dy=0.0):
    """n кубиков по кругу радиуса r (для орбит и корон); dy — разброс высоты."""
    out = []
    for i in range(n):
        a = 2 * math.pi * (i / n + phase)
        x, z, y = cx + r * math.cos(a), cz + r * math.sin(a), cy + dy * ((i % 3) - 1)
        hh = (h or size) / 2
        out.append(gbox((x - size / 2, y - hh, z - size / 2), (x + size / 2, y + hh, z + size / 2), role))
    return out


def stripes_fn(col, step=3):
    return lambda t, g, x, y, w, h, r: [t.put(xx, y + 2, col) for xx in range(x + 1, x + w - 1, step)]


HORN = [0x1A1410, 0x3A3028, 0x5A4C40, 0x7A6A5A, 0x9A8A78, 0xC0B4A0]
BONE = [0x2A2418, 0x4A4030, 0x6A5E48, 0x8A7E66, 0xAAA088, 0xD0C8B0]


# --- Порченый зверь: четвероногий, хвост из трёх звеньев, челюсть, рёбра, когти; рога двух видов ---

def beast_parts():
    """Порченый зверь (п. 4.101 — проработан): круглые бруски вместо коробок; загривок горбом, грива клочьями; хребет
    кристаллов порчи — каждый наклонён назад и ниже предыдущего (не забор); на правом плече — нарост осколков;
    волчья голова с тремя глазами, клыками и рогами дугой назад; хвост из трёх звеньев с кристаллом на конце."""
    def paw(x, z):
        out = dome(x, 0.05, z - 0.2, 2.1, 1.7, "paw", rz=1.8)                                         # п. 4.104: куполом
        for dx in (-1.3, 0.0, 1.3):
            out += ball(x + dx, 0.8, z - 2.0, 0.72, "paw")
            out.append(gbox((x + dx - 0.28, 0.05, z - 3.3), (x + dx + 0.28, 0.7, z - 2.5), "claw"))
        return out
    # п. 4.103: лапы сужаются к запястью, локоть и скакательный сустав буграми
    shin_f = GP("shin_f_r", (-3.5, 5, -5), loft_y([(5.6, -3.5, -5.0, 1.25, 1.2), (3.4, -3.5, -5.05, 1.05, 1.0), (1.5, -3.5, -5.0, 1.15, 1.1)], "leg", k=0.05)
                + paw(-3.5, -5.0))
    leg_f = GP("leg_f_r", (-3.5, 10.5, -5), loft_y([(12.2, -3.6, -4.8, 2.0, 2.1), (9.0, -3.55, -4.9, 1.75, 1.8), (5.6, -3.5, -5.0, 1.35, 1.35)], "leg", k=0.06)
               + sphere(-3.5, 5.4, -4.7, 1.35, "leg"), children=[shin_f])
    shin_h = GP("shin_h_r", (-3.5, 6.5, 6), loft_y([(7.0, -3.5, 6.9, 1.2, 1.15), (4.2, -3.5, 6.6, 1.05, 1.0), (1.5, -3.5, 6.3, 1.15, 1.1)], "leg", k=0.05)
                + paw(-3.5, 6.4))
    leg_h = GP("leg_h_r", (-3.5, 11.5, 6), loft_y([(13.4, -3.6, 5.8, 2.5, 2.7), (10.0, -3.55, 6.3, 2.1, 2.2), (6.8, -3.5, 6.8, 1.4, 1.4)], "thigh", k=0.08)
               + sphere(-3.5, 6.9, 7.0, 1.35, "leg"), children=[shin_h])
    # хребет: (z, высота, сдвиг x, основание y) — к хвосту ниже и короче, наклон назад ступенями
    spines = []
    # п. 4.103: ниже и шире, сильный наклон назад, кончик без свечения — бледные столбики со светящимся верхом
    # читались свечами на торте
    for z, h, x, y0 in ((-6.4, 4.0, 0.4, 18.0), (-3.6, 3.4, -0.5, 18.2), (-0.8, 2.7, 0.3, 17.0), (2.2, 2.0, -0.3, 15.6), (4.8, 1.4, 0.2, 15.4)):
        spines += [gbox((x - 1.1, y0 - 0.4, z - 1.2), (x + 1.1, y0 + h * 0.45, z + 1.0), "spine"),
                   gbox((x - 0.75, y0 + h * 0.4, z - 0.2), (x + 0.75, y0 + h * 0.75, z + 1.6), "spine"),
                   gbox((x - 0.4, y0 + h * 0.7, z + 0.9), (x + 0.4, y0 + h, z + 2.4), "spine_tip")]
    # нарост на правом плече: три осколка, отклонены наружу (−x) ступенями
    growth = []
    for (x, y, z, s, h) in ((-5.0, 15.0, -6.0, 0.85, 3.4), (-5.4, 13.6, -4.0, 0.65, 2.4), (-4.4, 16.2, -3.6, 0.55, 2.0)):
        growth += [gbox((x - s, y, z - s), (x + s, y + h * 0.55, z + s), "spine"),
                   gbox((x - s * 0.6 - 0.5, y + h * 0.5, z - s * 0.6), (x + s * 0.6 - 0.5, y + h, z + s * 0.6), "spine_tip")]
    mane = (round_xy(0, 14.8, -10.8, -8.0, 5.3, 4.6, "mane", st=0.12)
            + [gbox((-3.4, 8.6, -10.5), (-1.4, 11.2, -9.3), "mane"), gbox((-0.9, 8.0, -10.7), (0.9, 11.0, -9.5), "mane"),
               gbox((1.5, 9.0, -10.4), (3.3, 11.4, -9.2), "mane")])
    eyes = []  # п. 4.105: глаза — набор лица (раскосые, щель зрачка, моргают)
    ears = [gbox((-3.8, 18.6, -14.4), (-2.2, 21.4, -13.2), "ear"), gbox((-3.5, 21.2, -14.1), (-2.6, 22.6, -13.4), "ear")]
    fangs = [gbox((-1.9, 12.4, -22.4), (-1.3, 13.4, -21.9), "claw")]
    horn_a = [gbox((-3.6, 18.8, -15.8), (-2.0, 21.0, -14.2), "horn"), gbox((-4.2, 20.6, -15.0), (-2.8, 22.4, -13.0), "horn"),
              gbox((-4.6, 22.0, -13.2), (-3.6, 23.4, -10.8), "horn"), gbox((-4.8, 22.6, -11.0), (-4.2, 23.2, -9.0), "horn_tip")]
    horn_b = [gbox((-4.4, 16.6, -15.6), (-3.0, 18.0, -12.8), "horn"), gbox((-4.8, 17.0, -12.9), (-3.6, 18.0, -10.2), "horn"),
              gbox((-5.0, 17.4, -10.3), (-4.2, 18.0, -8.4), "horn_tip")]
    head_boxes = (loft_zf([(-12.0, 15.8, 3.0, 2.9), (-14.6, 16.0, 3.7, 3.3), (-17.4, 15.8, 3.6, 3.2), (-19.3, 15.3, 2.9, 2.6)], "skull", k=0.06)
                  + round_xy(0, 18.6, -19.6, -15.4, 3.9, 0.9, "brow", st=0.06)
                  + loft_zf([(-19.0, 14.4, 2.4, 1.7), (-21.6, 14.25, 2.05, 1.5), (-24.4, 14.5, 1.5, 1.05)], "snout", k=0.04)
                  + sphere(0, 15.15, -24.15, 0.85, "nose", ry=0.55) + [gbox((-0.42, 16.9, -19.5), (0.42, 17.6, -19.1), "eye")]
                  + eyes + mirror_x(eyes) + ears + mirror_x(ears) + fangs + mirror_x(fangs))
    low_fangs = [gbox((-1.6, 12.3, -21.6), (-1.1, 13.2, -21.1), "claw")]
    head = GP("head", (0, 15.5, -12), head_boxes,
              children=[GP("jaw", (0, 13, -14), loft_zf([(-14.0, 11.8, 2.25, 0.95), (-18.0, 11.7, 2.1, 0.9), (-22.0, 11.8, 1.6, 0.8)], "jaw", k=0.04)
                           + low_fangs + mirror_x(low_fangs)),
                        GP("horns_a", (0, 19, -15), horn_a + mirror_x(horn_a)), GP("horns_b", (0, 19, -15), horn_b + mirror_x(horn_b))]
              + eye_pair((-1.9, 16.25, -19.44), 1.3, 0.85, white=False, lash=0.14, flick=False, pupil=(0.22, 0.8), glint=0.3, rot=(0, 0, 12)))
    neck = GP("neck", (0, 15, -8), loft_zf([(-7.0, 14.6, 3.5, 3.3), (-10.0, 15.0, 3.2, 3.0), (-12.8, 15.4, 2.9, 2.8)], "neck", k=0.06), children=[head])
    tail = GP("tail1", (0, 15, 8), loft_z([(8.0, 15, 1.6, 1.5), (13.2, 15, 1.3, 1.2)], "tail", k=0.05), rot=(-20, 0, 0), children=[
        GP("tail2", (0, 15, 13), loft_z([(13.0, 15, 1.3, 1.2), (17.6, 15, 1.0, 0.95)], "tail", k=0.04), children=[
            GP("tail3", (0, 15, 17.5), loft_z([(17.5, 15, 1.0, 0.95), (20.6, 15, 0.75, 0.7)], "tail", k=0.03)
               + [gbox((-0.55, 14.5, 20.4), (0.55, 15.5, 22.8), "tailtip"), gbox((-0.35, 15.3, 19.6), (0.35, 16.9, 20.6), "tailtip")])])])
    body = GP("body", (0, 13, 0), loft_zf([(-10.0, 12.6, 4.6, 4.2), (-7.8, 12.8, 5.6, 5.0), (-4.0, 12.9, 5.5, 4.9), (0.0, 12.5, 4.7, 4.2),
                                           (4.0, 12.6, 4.9, 4.2), (7.6, 12.8, 4.6, 3.9), (9.6, 13.0, 3.6, 3.1)], "torso", k=0.1)
              + loft_zf([(-8.4, 16.0, 4.2, 1.8), (-4.4, 16.6, 5.0, 2.4), (-0.6, 15.8, 3.8, 1.7)], "hump", k=0.08)
              + round4((-3.8, 7.4, -6.0), (3.8, 8.6, 5.6), "belly", st=0.06) + spines + growth + mane, children=[neck, tail])
    return [GP("root", (0, 0, 0), children=[body] + side(leg_f) + side(leg_h))]


def beast_skin(furpal, glow, core, eye):
    # п. 4.103: шерсть без тени к низу каждой грани, светотень по телу; трещины порчи реже (на многих гранях — неон),
    # полосы по бокам убраны — на мелких гранях пестрили
    f = layered(fur(furpal, edge=False), shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((Y - 12.0) / 5.0, 0, 1) - 0.18 * np.clip((6.0 - Y) / 5.0, 0, 1)))
    g = glow_fill(glow, core)
    cracked = layered(f, glow_crack(glow, 0.1))
    dark = [mix(c, 0x000000, 0.35) for c in furpal]
    return Skin({
        "*": f, "leg": f, "thigh": cracked, "neck": f, "tail": f,
        "torso": cracked,
        "chest": cracked, "hump": layered(fur(dark, edge=False), glow_crack(glow, 0.15)),
        "mane": fur(dark), "belly": surface(furpal, 2, 3),
        "claw": surface(BONE, 4, 5), "paw": surface(dark, 1, 3),
        "spine": facet_crystal(mix(glow, furpal[2], 0.35), 0.35), "spine_tip": facet_crystal(glow, 0.2), "tailtip": g,
        "skull": f, "eye": glow_fill(eye, 0xFFFFFF), **eye_skin(eye, pupil=0x0A0406, lash=dark[0], glow=True),
        "brow": surface(dark, 1, 2),
        "snout": layered(surface(furpal, 1, 2), on_faces(("down",), teeth())),
        "nose": surface([0x080406, 0x100A0C, 0x181014, 0x20161A, 0x281C22, 0x30222A], 1, 2),
        "jaw": layered(surface(furpal, 1, 2), on_faces(("up",), teeth())),
        "horn": surface(HORN), "horn_tip": surface([mix(c, glow, 0.25) for c in HORN], 3, 4), "ear": surface(dark, 1, 3),
    })


def beast():
    skins = {
        "corrupted_beast": beast_skin([0x261C30, 0x3A2C48, 0x503E62, 0x6A5280, 0x866C9E, 0xA48ABA], CORRUPT[4], CORRUPT[5], 0xE080FF),
        "corrupted_beast_ash": beast_skin([0x18181C, 0x2C2C32, 0x44444C, 0x5E5E68, 0x7A7A86, 0x9A9AA6], 0xFF9A40, 0xFFE0A0, 0xFFB050),
        "corrupted_beast_blight": beast_skin([0x180A0C, 0x2C1216, 0x441C22, 0x5E2830, 0x7A3640, 0x984652], 0x9AE060, 0xE0FFB0, 0xB0FF70),
    }
    entity_model("corrupted_beast", [p.epart() for p in beast_parts()], skins, 256, 256)


# --- Шепчущий: парящий капюшон, лоскуты подола по отдельности, руки с когтями, венец осколков ---

def hood_rim():
    """Кайма капюшона (п. 4.114): валики по овалу проёма, над лбом толще и ближе к зрителю — козырёк."""
    out = []
    for k in range(11):
        deg = -62 + (304 - 0) * k / 10            # от левого низа через макушку к правому низу
        a = math.radians(deg)
        x, y = 3.15 * math.cos(a), 25.5 + 3.75 * math.sin(a)
        top = max(0.0, math.sin(a))
        r = 0.72 + 0.4 * top
        out += [gbox((x - r, y - r * 0.62, -4.62 - 0.5 * top - 0.012 * k), (x + r, y + r * 0.62, -3.5 - 0.03 * (k % 3) + 1.3 * top), "hood"),
                gbox((x - r * 0.62, y - r, -4.66 - 0.5 * top - 0.012 * k), (x + r * 0.62, y + r, -3.515 - 0.03 * (k % 3) + 1.3 * top), "hood")]
    return out


def whisperer_parts():
    """Шепчущий (п. 4.101 — проработан): капюшон куполом с козырьком, лицо — тёмная глубина отступом внутрь, из неё два
    огонька; высокий ворот, плащ расширяется книзу и рвётся на лоскуты (клочья, а не полосы); рукава раструбом,
    из них кисти с четырьмя длинными когтями в два звена; на груди — амулет-око; над головой кружит венец осколков."""
    tats = []
    # п. 4.103: лоскуты встык и разной длины — рваный подол; два длинных тёмных порознь читались ногами
    for i, (x0, z0, along_x, yb) in enumerate(((-4.6, -4.45, True, 3.6), (-0.1, -4.5, True, 2.4), (-4.6, 5.25, True, 2.8), (-0.1, 5.3, True, 3.8),
                                              (-6.45, -2.0, False, 3.0), (6.45, -2.0, False, 2.6))):
        lo, hi = ((x0, yb, z0), (x0 + 4.6, 7.8, z0)) if along_x else ((x0, yb, z0), (x0, 7.8, z0 + 4.0))
        pv = ((lo[0] + hi[0]) / 2, 7.2, (lo[2] + hi[2]) / 2)
        tats.append(GP(f"tat_{i}", pv, [gbox(lo, hi, "rag")]))
    # венец осколков (п. 4.101): обломки разной величины плывут вразнобой, каждый наклонён — стоймя по кругу читались свечами
    frags = []
    for k, (deg, r, y, s, h, rx, rz) in enumerate(((10, 5.2, 34.4, 0.5, 1.1, 40, 25), (85, 5.8, 33.2, 0.4, 0.8, -35, 50),
                                                   (160, 5.0, 35.2, 0.55, 1.2, 55, -30), (230, 5.6, 33.6, 0.35, 0.7, -50, -40),
                                                   (300, 5.3, 34.8, 0.45, 0.95, 30, 60))):
        a = math.radians(deg)
        x, z = r * math.cos(a), r * math.sin(a)
        # п. 4.103: каждый обломок — один кристалл-ромб (узкий — широкий — узкий); два бруска со сдвигом при повороте
        # складывались в «Г» и «7», белые — в штрихи «- -» над головой
        frags.append(GP(f"shard_{k}", (x, y, z), crystal3d(x, y, z, s, h, "shard"), rot=(rx, deg, rz)))
    shards = GP("shards", (0, 34, 0), [], children=frags, floating=True)
    # п. 4.103: капюшон куполом (бруски стопкой читались урной), конец свисает по затылку; лицо — тёмная глубина,
    # над ней козырёк, по бокам — мягкие края капюшона
    # п. 4.114: макушка сходится мягким остриём, отклонённым назад, — прежние четыре станции срезали капюшон сверху плоско,
    # и сбоку он читался пнём
    hood = (loft_y([(22.2, 0, 0.5, 3.9, 3.9), (24.6, 0, 0.4, 4.5, 4.4), (27.0, 0, 0.4, 4.55, 4.45), (28.6, 0, 0.55, 4.3, 4.3), (29.9, 0, 0.8, 3.75, 3.85),
                    (31.0, 0, 1.15, 3.0, 3.2), (31.9, 0, 1.6, 2.15, 2.4), (32.6, 0, 2.15, 1.35, 1.6), (33.1, 0, 2.7, 0.7, 0.9)], "hood", k=0.05)
            + loft_z([(3.0, 31.8, 1.6, 1.25), (4.3, 31.2, 1.25, 1.15), (5.2, 30.4, 0.95, 1.05), (5.9, 29.3, 0.7, 1.0), (6.35, 28.1, 0.4, 0.85)], "hood", k=0.03)
            # п. 4.114: проём — вытянутый овал в кайме из девяти валиков по дуге, края заходят на лицо (квадрат лица между
            # двумя столбиками читался экраном)
            + oval_xy(0, 25.3, -4.32, -3.9, 2.75, 3.15, "face", st=0.02) + hood_rim())
    head = GP("head", (0, 22, 0), hood, children=[shards] + eye_pair((-1.2, 25.6, -4.3), 1.2, 0.62, white=False, lash=0, flick=False,
                                                                     glint=0.34, glint2=False, pupil=(0.5, 0.45)))
    claws = []
    for (x, z) in ((-6.4, -1.2), (-4.6, -1.3), (-6.5, 0.9), (-4.5, 1.0)):
        claws += (loft_y([(9.2, x, z, 0.38, 0.38), (6.8, x, z - 0.1, 0.33, 0.33)], "claw", k=0.02) + ball(x, 6.8, z - 0.15, 0.36, "palm")
                  + loft_y([(6.8, x, z - 0.25, 0.3, 0.3), (5.2, x, z - 0.8, 0.24, 0.24)], "claw", k=0.02)
                  + [gbox((x - 0.16, 4.4, z - 1.3), (x + 0.16, 5.3, z - 0.75), "claw")])
    hand = GP("hand_r", (-5, 10, 0), round4((-6.8, 8.8, -1.7), (-3.2, 10.6, 1.7), "palm", st=0.06) + claws)
    arm = GP("arm_r", (-5, 20.5, 0),
             loft_y([(21.6, -5.3, 0.0, 1.5, 1.5), (16.4, -5.6, 0.0, 1.7, 1.7), (12.6, -5.8, 0.0, 2.3, 2.2), (10.2, -5.9, 0.0, 2.75, 2.6)], "sleeve", k=0.06)
             + [gbox((-8.4, 9.95, -2.35), (-3.4, 10.3, 2.35), "cuff")]
             + sphere(-4.9, 21.2, 0.0, 2.0, "sleeve", ry=1.6), children=[hand])
    body = (loft_y([(22.4, 0, 0.2, 4.2, 2.8), (19.4, 0, 0.2, 4.35, 3.0)], "torso", k=0.06)
            + loft_y([(19.6, 0, 0.2, 4.0, 3.05), (16.2, 0, 0.25, 4.3, 3.4), (12.6, 0, 0.3, 5.1, 3.9), (9.6, 0, 0.35, 5.9, 4.4),
                      (7.4, 0, 0.4, 6.3, 4.7)], "robe", k=0.08, sub=2)
            + loft_y([(21.0, 0, 0.3, 4.9, 3.6), (23.4, 0, 0.4, 4.5, 3.5)], "collar", k=0.05)
            # медальон — один брусок (п. 4.103): камень рисуется на его грани целиком; у креста из брусков каждая грань
            # рисовала свой камень, и свечение складывалось в «+»
            + [gbox((-1.2, 16.0, -3.25), (1.2, 18.4, -2.75), "orb")]
            + [gbox((-0.35, 18.4, -3.05), (0.35, 20.8, -2.85), "chain")])
    torso = GP("torso", (0, 12, 0), body, children=[GP("neck", (0, 22, 0), children=[head])] + side(arm) + tats)
    return [GP("root", (0, 0, 0), children=[torso])]


def void_face(eye):
    """Лицо в глубине капюшона: тьма к краям гуще. п. 4.105: огоньки глаз — детали набора лица (миндалины моргают)."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                t.fput(X + i, Y + j, mix(0x0C0A12, 0x020104, min(1.0, u * u + v * v)))
    return brush


def whisperer_skin(robe, eye):
    skinpal = [0x3A3640, 0x56505E, 0x726A7C, 0x8E869A, 0xAAA2B6, 0xC8C0D2]
    # п. 4.103: светотень по телу — плечи и капюшон светлее, к подолу темнее
    c = layered(cloth(robe), shade3d(lambda X, Y, Z: 1.0 + 0.1 * np.clip((Y - 18.0) / 10.0, 0, 1) - 0.2 * np.clip((12.0 - Y) / 5.0, 0, 1)))
    return Skin({
        "*": c, "torso": c, "robe": c, "hood": c,
        "sleeve": layered(cloth([mix(x, 0xFFFFFF, 0.1) for x in robe]), shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((Y - 14.0) / 8.0, 0, 1))),
        "face": void_face(eye), **eye_skin(eye, pupil=mix(eye, 0xFFFFFF, 0.7), glow=True, pupil_glow=True),
        "cuff": cloth([mix(x, 0x000000, 0.3) for x in robe]),
        "rag": moss_fringe([mix(x, 0xFFFFFF, 0.08) for x in robe]),
        # п. 4.103: обломки — светящийся кристалл в цвет глаз, а не белый; медальон — камень (тёмный край, светлая
        # середина): белый диск читался дырой насквозь
        "shard": facet_crystal(mix(eye, robe[3], 0.3), 0.55),
        "orb": gem_glow(eye), "chain": surface(robe, 3, 4),
        "claw": surface(skinpal, 1, 3), "palm": surface(skinpal, 2, 3), "collar": cloth([mix(x, 0xFFFFFF, 0.08) for x in robe]),
    })


def whisperer():
    skins = {"whisperer": whisperer_skin([0x0E0C14, 0x1C1826, 0x2C2638, 0x3E364E, 0x524866, 0x6A5E80], 0xBFF4FF),
             "whisperer_violet": whisperer_skin([0x120A18, 0x221430, 0x341E46, 0x482A5E, 0x5E3878, 0x784A94], 0xE0A8FF)}
    entity_model("whisperer", [p.epart() for p in whisperer_parts()], skins, 256, 256)


# --- Опухоль: пульсирующая масса, щупальца из трёх звеньев, глаза на стеблях, гнойники ---

def tumor_parts():
    """Опухоль (п. 4.101): бугристый купол из круглых ярусов, пасть спереди, выводковый мешок со слизнем сзади,
    глаза на изогнутых стебельках, щупальца из круглых звеньев с присосками, корни змейкой по земле."""
    import math

    def rad(y):
        return 9.0 if y < 8 else 8.0 if y < 12 else 6.5 if y < 15 else 4.5

    def at(a, y, out=0.0):
        r = rad(y) * 0.92 + out
        return r * math.sin(math.radians(a)), r * -math.cos(math.radians(a))

    # п. 4.103: купол из вложенных уровней от основания (ярусы стопкой — ступенчатая башня), бугры — шарами
    dome = round4((-10, 0, -10), (10, 2.6, 10), "base", st=0.12)
    for k, a in enumerate((80, 62, 44, 26, 10)):
        w, h = 9.3 * math.cos(math.radians(a)), 15.6 * math.sin(math.radians(a))
        dome += round4((-w, 1.9 - 0.04 * k, -w), (w, 1.9 + h, w), "core", st=0.05 * (k + 1))
    lumps = []
    for a, y, s in ((-100, 6, 3.4), (80, 8, 3.8), (200, 15, 2.8), (150, 4, 3.0), (-40, 3.6, 2.6), (40, 13, 2.4), (-150, 11, 3.0), (120, 14.5, 2.2)):
        x, z = at(a, y, 0.4)
        lumps += sphere(x, y, z, s, "lump", ry=s * 0.85)
    maw = GP("maw", (0, 6.5, -8.6), round_xy(0, 6.5, -9.0, -8.2, 4.2, 2.1, "maw")
             + round_xy(0, 8.9, -9.5, -8.4, 4.6, 0.75, "lip", st=0.08) + round_xy(0, 4.2, -9.4, -8.4, 3.8, 0.7, "lip", st=0.08)
             + [gbox((x0, 7.3 - l, -9.2), (x0 + w, 8.3, -8.7), "tooth") for x0, w, l in ((-3.1, 0.8, 1.5), (-1.1, 0.9, 1.9), (1.3, 0.7, 1.3))]
             + [gbox((x0, 4.8, -9.15), (x0 + w, 5.6 + l, -8.75), "tooth") for x0, w, l in ((-2.2, 0.7, 0.9), (0.6, 0.8, 1.2))])
    sac = GP("sac", (0, 8, 8), sphere(0, 9.5, 9.4, 3.6, "sac", ry=3.2)
             + round4((-1.6, 5.6, 7.0), (1.6, 6.6, 9.6), "lip", st=0.06))
    pust = []
    for a, y, s in ((-30, 13, 1.3), (25, 6, 1.6), (-80, 10, 1.1), (15, 17, 1.0), (60, 12.5, 1.4), (-110, 4.5, 1.2), (110, 9.5, 0.9),
                    (-60, 15.8, 0.9), (170, 13.6, 1.2), (-160, 6.5, 1.4)):
        x, z = at(a, y, 0.5)
        # п. 4.104: гнойник шаром с круглой головкой — брусок-головка сверху читался «шипом» конструктора
        pust += sphere(x, y, z, s, "pustule", ry=s * 0.85) + ball(x, y + s * 0.62, z, s * 0.38, "pus_head")
    pustules = GP("pustules", (0, 7, 0), pust)
    stalks = []
    for i, ((x, y, z), bend, top) in enumerate((((-2.6, 16.6, -1.8), (-1.2, 0.6), 24.5), ((2.2, 16.4, 1.6), (1.0, 0.8), 23.5),
                                                ((0.4, 14.6, -4.6), (0.4, -1.2), 21.5))):
        h = top - y
        segs = []
        for k in range(3):
            f0, f1 = k / 3, (k + 1) / 3
            ox, oz = bend[0] * f0 * f0 * 2, bend[1] * f0 * f0 * 2
            segs += stick(x + ox, y + h * (f0 + f1) / 2, z + oz, 0.62 - 0.1 * k, h / 6 + 0.25, "stalk", st=0.05)
        ex, ez = x + bend[0] * 2, z + bend[1] * 2
        eye = (sphere(ex, top + 1.4, ez, 1.7, "eyeball") + round_xy(ex, top + 1.4, ez - 1.95, ez - 1.6, 1.05, 1.05, "iris")
               + [gbox((ex - 0.35, top + 0.95, ez - 2.1), (ex + 0.35, top + 1.85, ez - 1.9), "pupil")])
        stalks.append(GP(f"stalk_{i}", (x, y, z), segs + eye))
    tents = []
    for i in range(4):
        sk = lambda z0, z1, y: [gbox((-0.45, y - 0.25, z), (0.45, y + 0.15, z + 0.8), "sucker") for z in [z0 + 0.6 + 1.6 * n for n in range(int((z1 - z0) / 1.6))]]
        # щупальце сужается плавно (п. 4.103)
        tents.append(GP(f"tent_{i}", (0, 2.5, 0), loft_z([(-6.5, 2.5, 1.85, 1.55), (-13.2, 2.5, 1.45, 1.2)], "tentacle", k=0.06) + sk(-13, -7, 1.1),
                        rot=(0, 45 + 90 * i, 0), children=[
            GP(f"tent_{i}b", (0, 2.5, -13), loft_z([(-12.8, 2.5, 1.45, 1.2), (-17.2, 2.5, 1.1, 0.95)], "tentacle", k=0.05) + sk(-17, -13, 1.45), children=[
                GP(f"tent_{i}c", (0, 2.5, -17), loft_z([(-16.8, 2.5, 1.1, 0.95), (-20.4, 2.5, 0.75, 0.66)], "tentacle", k=0.04) + sk(-20, -17, 1.75)
                   + sphere(0, 2.5, -21.0, 0.75, "tip"))])]))
    rootlings = []
    for i, yaw in enumerate((0, 90, 180, 270)):
        w = 0.7 if i % 2 else -0.7
        rootlings.append(GP(f"rootling_{i}", (0, 0.5, 0),
            loft_z([(-7.5, 0.75, 1.3, 0.75), (-11.5, 0.65, 1.15, 0.65)], "rootling", k=0.04)
            + loft_z([(-11.3, 0.55, 1.0, 0.55), (-14.3, 0.5, 0.85, 0.5)], "rootling", cx=w, k=0.03)
            + loft_z([(-14.1, 0.4, 0.7, 0.4), (-16.6, 0.36, 0.55, 0.36)], "rootling", cx=-w * 0.4, k=0.03)
            + loft_z([(-16.4, 0.28, 0.42, 0.28), (-18.2, 0.24, 0.3, 0.24)], "rootling", cx=w * 0.3, k=0.02), rot=(0, yaw + 20, 0)))
    mass = GP("mass", (0, 0, 0), dome + lumps, children=[pustules, maw, sac] + stalks)
    return [GP("root", (0, 0, 0), children=[mass] + tents + rootlings)]


def brood_sac(membrane, embryo, glow):
    """Выводковый мешок: туго натянутая перепонка с прожилками, внутри — тёмный комок будущего слизня с огоньком."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                r = u * u + v * v
                c = mix(membrane[3], membrane[1], min(1.0, r * 0.8))
                if face not in ("up", "down") and (u + 0.1) ** 2 * 1.6 + (v - 0.1) ** 2 * 1.3 < 0.35:
                    c = mix(embryo, membrane[2], 0.25)
                t.fput(X + i, Y + j, c)
        if face not in ("up", "down"):
            ci, cj = int(W * 0.46), int(H * 0.56)
            for di, dj in ((0, 0), (1, 0), (0, 1), (1, 1)):
                t.fput(X + ci + di, Y + cj + dj, glow)
                g.fput(X + ci + di, Y + cj + dj, mix(glow, 0x000000, 0.3))
            for (di, dj) in ((0, 0), (1, 0), (0, 1)):
                t.fput(X + W // 4 + di, Y + H // 5 + dj, mix(membrane[5], 0xFFFFFF, 0.5))
        for _ in range(2):
            i, j = rnd.randrange(W), rnd.randrange(H)
            for _ in range(W):
                if 0 <= i < W and 0 <= j < H:
                    t.fput(X + i, Y + j, membrane[0])
                i += rnd.choice((-1, 0, 1))
                j += 1
    return brush


def tumor():
    flesh = [0x2A0E1A, 0x4A1A2A, 0x6A2A3A, 0x8A3A48, 0xA8505A, 0xC87070]
    dark = [0x1A0810, 0x2A1018, 0x3A1820, 0x4A2028, 0x5A2830, 0x6A3038]
    pus = 0xE8E070
    membrane = [0x2A3A1A, 0x3E5A26, 0x5A7A34, 0x7A9A48, 0x98B860, 0xC0D890]
    veins = lambda t, g, x, y, w, h, r: [t.put(x + r.randrange(w), y + r.randrange(h), CORRUPT[3]) for _ in range(w * h // 14)]
    vein_glow = glow_crack(mix(CORRUPT[4], 0x000000, 0.45), 0.35)
    skin = Skin({
        "*": layered(surface(flesh, 2, 3), on_faces(ALL_FACES, veins), vein_glow),
        "base": layered(surface(dark, 1, 3), on_faces(ALL_FACES, veins)),
        "lump": layered(surface(flesh, 2, 4), vein_glow),
        "maw": layered(flat_dark(0x1A0408), on_faces(("front",), lambda t, g, x, y, w, h, r: [t.put(x + r.randrange(w), y + h - 1 - r.randrange(max(1, h // 2)), 0x4A0E18) for _ in range(w)])),
        "lip": surface([0x4A1A28, 0x6A2838, 0x8A3848, 0xA84E5C, 0xC06A74, 0xD88A90], 2, 4),
        "tooth": surface([0x6A6040, 0x8A8058, 0xA8A070, 0xC4BC8C, 0xDCD4A8, 0xF0ECCC], 3, 5),
        "sac": brood_sac(membrane, 0x16240E, 0xC8FF70),
        "pustule": glow_fill(mix(pus, flesh[3], 0.35), pus), "pus_head": glow_fill(pus, 0xFFFFC0),
        "eyeball": surface([0x8A8068, 0xA89E84, 0xC4BCA0, 0xD8D2B8, 0xE8E4CC, 0xF4F2E0], 3, 5),
        "iris": glow_fill(mix(pus, 0xC08020, 0.4), pus), "pupil": flat_dark(0x100406),
        "tip": glow_fill(mix(CORRUPT[4], 0x000000, 0.2), CORRUPT[5]),
        "stalk": surface(dark, 1, 4), "rootling": surface(dark, 1, 3),
        "tentacle": layered(surface(flesh, 1, 4), vein_glow), "sucker": surface([0x6A3040, 0x8A4858, 0xA8606C, 0xC07C84, 0xD89AA0, 0xEAB8BC], 3, 5),
    })
    entity_model("tumor", [p.epart() for p in tumor_parts()], {"tumor": skin}, 256, 256)


# --- Ползучая слизь: студень, ядро, обломки внутри (Матерь с п. 4.82 — дева из студня, maidens) ---

def slime_parts():
    """Ползучая слизь (п. 4.114 — третий заход): капля-купол над лужицей, вокруг — пять ложноножек (кости lobe_*: тянутся
    по земле, расплёскиваются при падении), по бокам сползают капли (drip_*), внутри всплывают пузырьки (bub_*), в толще
    студня — светящееся ядро и обломки: кость, камень, осколок — у каждого своя кость (кувыркаются порознь)."""
    # п. 4.103: бок — один круглый брусок, сверху купол из вложенных уровней (ярусы стопкой читались башенкой);
    # на высоте ядра стенка одна — ядро видно сквозь студень. п. 4.114: уровней купола пять — ступени вдвое мельче
    jelly = round4((-4.6, 0.3, -4.6), (4.6, 4.6, 4.6), "jelly", st=0.06)
    for k, a in enumerate((78, 62, 47, 32, 17)):
        w, h = 4.42 * math.cos(math.radians(a)), 4.1 * math.sin(math.radians(a))
        jelly += round4((-w, 4.4 - 0.04 * k, -w), (w, 4.4 + h, w), "jelly", st=0.05 * (k + 1))
    puddle = round4((-5.0, 0.02, -5.0), (5.0, 0.95, 5.0), "puddle", st=0.06)
    lobes = []
    for i, (deg, r, w, h) in enumerate(((35, 4.5, 1.7, 1.25), (105, 4.6, 1.45, 1.0), (170, 4.4, 1.75, 1.35), (238, 4.6, 1.5, 1.05), (300, 4.5, 1.6, 1.2))):
        x, z = r * math.cos(math.radians(deg)), r * math.sin(math.radians(deg))
        lobes.append(GP(f"lobe_{i}", (x * 0.6, 0, z * 0.6), round4((x - w, 0.057 + 0.0137 * i, z - w), (x + w, h * 0.62, z + w), "puddle", st=0.04)
                        + round4((x - w * 0.62, 0.1003 + 0.0137 * i, z - w * 0.62), (x + w * 0.62, h, z + w * 0.62), "puddle", st=0.05)))
    drips = []
    for i, (x, y, z, s) in enumerate(((-4.45, 4.7, -1.2, 0.62), (4.35, 5.0, 1.5, 0.7), (-1.2, 4.6, 4.4, 0.66), (3.1, 4.3, -3.75, 0.5))):
        drips.append(GP(f"drip_{i}", (x, y, z), ball(x, y - s * 0.6, z, s, "drip")
                        + [gbox((x - s * 0.36, y - 0.1, z - s * 0.36), (x + s * 0.36, y + s * 0.9, z + s * 0.36), "drip")], floating=True))
    # п. 4.104: глаз — тёмный овал из брусков, блик — отдельный квадратик; п. 4.105: каждый глаз — своя кость blink_<s>
    blinks = [GP(f"blink_{sd}", (ex, 5.0, -4.12), round_xy(ex, 5.0, -4.12, -3.78, 0.72, 0.88, "eye", st=0.03)
                 + [gbox((ex - 0.5, 5.3, -4.2), (ex - 0.1, 5.7, -4.08), "glint")], floating=True) for sd, ex in (("r", -1.65), ("l", 1.65))]
    bubs = [GP(f"bub_{i}", (x, y, z), ball(x, y, z, s, "bubble"), floating=True)
            for i, (x, y, z, s) in enumerate(((-2.4, 1.4, 1.8, 0.55), (2.5, 1.3, -0.8, 0.45), (1.7, 1.2, 2.7, 0.4), (-1.6, 1.5, -2.6, 0.38)))]
    core = ball(0, 3.0, 0.4, 2.0, "nucleus") + ball(0, 3.0, 0.4, 1.1, "nucleus_core")
    debris = [GP("deb_0", (2.4, 3.0, 0.0), stick(2.4, 3.0, 0.0, 0.35, 0.9, "bone", st=0.03) + ball(2.4, 3.95, 0.0, 0.42, "bone"), rot=(0, 0, 24)),
              GP("deb_1", (-1.3, 3.4, 2.1), ball(-1.3, 3.4, 2.1, 0.62, "debris")),
              GP("deb_2", (-1.3, 2.8, -2.0), crystal3d(-1.3, 2.8, -2.0, 0.36, 0.6, "shard"), rot=(20, 0, -30))]
    for d in debris:
        d.floating = True
    return [GP("core", (0, 0, 0), core), GP("debris", (0, 3, 0), children=debris, floating=True), GP("puddle", (0, 0, 0), puddle, children=lobes),
            GP("jelly", (0, 0, 0), jelly, children=blinks + drips + bubs)]


def slimes():
    # студень светлее и прозрачнее (п. 4.101): сквозь три-четыре стенки ярусов видно ядро Скверны и обломки внутри;
    # ядро само светлое — свечение (слой eyes) за стенкой студня не проходит проверку глубины, видна только основа
    green = [0x1E5A24, 0x2C7A30, 0x40A040, 0x5EC058, 0x84DA76, 0xB0F09C]
    debris = surface([0x2A1A30, 0x34223C, 0x402A48, 0x4E3458, 0x5C4066, 0x6A4C74], 1, 3)
    core_pal = [0x9A50A8, 0xB468C4, 0xCC84D8]
    creeping = Skin({"*": slime_flesh(green, 96, grad=0.8, specks=0.5, gloss=0.5, iris=0.12),
                     "jelly": slime_flesh(green, 96, grad=0.8, specks=0.5, gloss=0.5, iris=0.12),
                     "puddle": slime_flesh([mix(c, 0x000000, 0.15) for c in green], 150, grad=0.3), "drip": slime_flesh(green, 150, grad=0.4, gloss=0.4),
                     "eye": solid(0x061006), "glint": glow_fill(0xE8FFE0), "bubble": slime_flesh([mix(c, 0xFFFFFF, 0.45) for c in green], 90, grad=0.2),
                     "nucleus": nucleus(core_pal, 0xF4C0FF), "nucleus_core": glow_fill(0xE0A0F0, 0xF8D0FF),
                     "debris": debris, "bone": surface(BONE, 2, 4), "shard": facet_crystal(CORRUPT[3], 0.3)})
    entity_model("creeping_slime", [p.epart() for p in slime_parts()], {"creeping_slime": creeping}, 128, 128)


# --- Матерь Слизи и её дочери (п. 4.82): девы из студня. Платье-лужа колоколом с потёками и щупальцами подола,
#     тонкая талия, лиф, светящееся сердце в груди (видно сквозь студень), тонкие руки с кистью-каплей и «рукавом»,
#     лицо с миндалевидными глазами, длинные волосы — пряди на грудь и по спине. У Матери — корона из кристаллов
#     слизи с камнем, нимб из капель, шлейф, выводок на орбите и зародыши в подоле; у дочерей — нарост-бутон в
#     волосах и «нутро» в подоле (едкие пузыри, ил, зародыши). Дочь — та же стать в 0.9 роста. ---

def maiden_parts(kind):
    """Дочери Матери (п. 4.83–4.84; скруглены и проработаны в п. 4.93): девы из студня, у каждой свой силуэт.
    Низ живой целиком: ярусы подола — свои кости (по ним бежит волна), щупальца подола из двух звеньев, потёки
    тянутся, капли стекают, лужа дышит, «нутро» кружится. Всё скруглено: юбка-колокол из двенадцати круглых ярусов
    по плавной кривой, руки и шея — круглые, украшения — шары и скруглённые пластины.
    Едкая — тонкая, юбка книзу расходится, у подола — друзы кислотных осколков (наклонены наружу), гребень-веер из
    осколков, высокий хвост с кольцом-зажимом, железы-шары на лопатках и гребень вдоль спины, шипастые наплечники,
    шипы на предплечьях, когти. Тинная — широкая, сутулая, моховая накидка с комьями мха и грибами, пряди тины,
    камыш с початками, лягушачья икра и грибы на подоле, кувшинка с лотосом, илистые перчатки. Плодовитая —
    круглая, юбка-яйцо, прозрачное чрево-купол с зародышами, сердце-подвеска, кладки яиц на бёдрах, пучки-шары
    с цветком, коса из бусин, детёныши на плече и на подоле, пышные рукава-фонарики."""
    s = {"caustic": 0.9, "mire": 0.92, "brood": 0.9}[kind]
    rnd = random.Random({"caustic": 483, "mire": 484, "brood": 485}[kind])
    B = gbox
    ST = 0.03

    def R4(lo, hi, role):
        return round4(lo, hi, role, st=ST)

    def RXY(cx, cy, z0, z1, hw, hh, role):
        return round_xy(cx, cy, z0, z1, hw, hh, role, st=ST)

    def R(lo, hi, role, r, role2=None):
        """Брусок со срезанными рёбрами: передний (узкий по x) — role, второй — role2 (у лица: лицо и тело)."""
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        r = min(r, (x1 - x0) / 3, (z1 - z0) / 3)
        return [B((x0 + r, y0, z0), (x1 - r, y1, z1), role), B((x0, y0 + ST, z0 + r), (x1, y1 - ST, z1 - r), role2 or role)]

    def shard(x, y, z, w, h, role, glow=None):
        """Осколок вверх: три звена книзу шире (острие — тонкое), без ступенек-«свечек»: звенья перекрываются."""
        return (stick(x, y + h * 0.22, z, w, h * 0.22, role, st=ST) + stick(x, y + h * 0.58, z, w * 0.66, h * 0.2, role, st=ST)
                + stick(x, y + h * 0.86, z, w * 0.36, h * 0.14, glow or role, st=ST))

    # ---------- подол: колокол из двенадцати круглых ярусов (по два на кость) ----------
    edges = [0.3, 1.4, 2.5, 3.7, 4.9, 6.1, 7.3, 8.5, 9.7, 10.9, 12.0, 13.2, 14.3]
    bell = {"caustic": [(0.3, 8.0), (1.4, 7.0), (2.8, 5.9), (4.4, 5.1), (6.2, 4.7), (8.0, 4.6), (9.7, 4.7), (11.4, 4.6), (12.9, 4.3), (14.3, 4.05)],
            "mire": [(0.3, 10.2), (1.8, 9.6), (3.4, 8.9), (5.0, 8.2), (6.6, 7.5), (8.2, 6.8), (9.8, 6.1), (11.4, 5.4), (12.9, 4.9), (14.3, 4.5)],
            "brood": [(0.3, 7.0), (1.5, 7.9), (3.0, 8.5), (4.6, 8.6), (6.3, 8.1), (8.0, 7.3), (9.7, 6.4), (11.4, 5.5), (12.9, 4.8), (14.3, 4.35)]}[kind]

    def bell_r(y):
        for (ya, ra), (yb, rb) in zip(bell, bell[1:]):
            if y <= yb:
                return ra + (rb - ra) * (y - ya) / (yb - ya)
        return bell[-1][1]

    ZC = 0.2  # подол чуть сдвинут назад (как прежние ярусы: сзади глубже)

    def front(y):
        return ZC - bell_r(y) * 0.95

    def back(y):
        return ZC + bell_r(y) * 0.95

    def on_bell(a, y, k=1.0):
        r = bell_r(y) * k
        return -r * math.sin(math.radians(a)), ZC - r * 0.95 * math.cos(math.radians(a))

    tier_bones = []
    for k in range(6):
        boxes = []
        for j in (2 * k, 2 * k + 1):
            y0, y1 = edges[j], edges[j + 1]
            h = bell_r(y0 + (y1 - y0) * 0.3)
            boxes += R4((-h, y0, ZC - h * 0.95), (h, y1, ZC + h * 0.95), "skirt")
        if k == 5:  # оборка по бёдрам
            h = bell_r(13.2)
            boxes += R4((-h - 0.55, 12.9, ZC - h * 0.95 - 0.55), (h + 0.55, 13.6, ZC + h * 0.95 + 0.55), "moss" if kind == "mire" else "fold")
        if k == 0:  # кайма подола — круглый валик
            h = bell_r(0.55)
            boxes += R4((-h - 0.35, 0.3, ZC - h * 0.95 - 0.35), (h + 0.35, 0.95, ZC + h * 0.95 + 0.35), "fold")
        tier_bones.append(GP(f"gown_{k}", (0, edges[2 * k], 0), boxes))

    # потёки по ярусу: круглый жгут и капля на конце (своя кость — тянется от верха яруса)
    def drip(name, k, sd, off, length):
        y1 = edges[2 * k + 2]
        L = min(length, y1 - edges[2 * k] + 0.4)
        r = bell_r(y1 - L * 0.5)
        if sd in "fb":
            x = off * r * 0.34
            z = front(y1 - L * 0.5) - 0.1 if sd == "f" else back(y1 - L * 0.5) + 0.1
        else:
            x = -r - 0.1 if sd == "r" else r + 0.1
            z = ZC + off * r * 0.34
        boxes = stick(x, y1 - L / 2 + 0.1, z, 0.42, L / 2 + 0.1, "fold", st=ST) + ball(x, y1 - L - 0.25, z, 0.5, "fold")
        return k, GP(name, (x, y1, z), boxes)

    drips = {"caustic": [(1, "f", 0.3), (2, "f", -0.4), (1, "r", 0.2), (2, "l", -0.3), (1, "b", 0.0), (3, "f", 0.1)],
             "mire": [(1, "f", -0.3), (2, "f", 0.4), (0, "r", 0.3), (1, "l", -0.2), (2, "b", 0.2), (0, "b", -0.5)],
             "brood": [(2, "f", -0.35), (3, "f", 0.3), (2, "r", 0.3), (2, "l", -0.3), (3, "b", 0.0)]}[kind]
    for i, (k, sd, off) in enumerate(drips):
        k, bone = drip(f"drip_{i}", k, sd, off, 2.4 if k > 0 else 1.6)
        tier_bones[k].children.append(bone)

    # щупальца подола: круглые звенья (сечение — крест в плоскости xy), кончик тоньше и с каплей на конце
    tw, tl, tipw, tipl, r0, angles, tip_role = {
        "caustic": (1.3, 4.0, 0.8, 3.0, 6.9, (30, 90, 150, -30, -90, -150), "spike"),
        "mire": (2.4, 3.6, 1.6, 2.6, 9.2, (22.5, 67.5, 112.5, 157.5, -22.5, -67.5, -112.5, -157.5), "fold"),
        "brood": (1.9, 4.0, 1.3, 2.6, 6.8, (0, 60, 120, 180, -60, -120), "fold"),
    }[kind]
    gown_children = list(tier_bones)
    for i, a in enumerate(angles):
        px, pz = -r0 * math.sin(math.radians(a)), -r0 * math.cos(math.radians(a))
        tipb = RXY(px, 0.45, pz - tl - tipl, pz - tl + 0.2, tipw / 2, 0.38, tip_role)
        if kind == "caustic":  # колючий кончик: острие тоньше
            tipb += RXY(px, 0.4, pz - tl - tipl - 1.1, pz - tl - tipl + 0.1, tipw * 0.25, 0.22, "spike")
        else:
            tipb += ball(px, 0.45, pz - tl - tipl, tipw * 0.42, tip_role)
        tip = GP(f"hemtip_{i}", (px, 0.5, pz - tl), tipb)
        gown_children.append(GP(f"hem_{i}", (px, 0.5, pz), RXY(px, 0.58, pz - tl, pz, tw / 2, 0.52, "skirt"), children=[tip], rot=(0, a, 0)))
    # полотнища поверх юбки (кости petal_i — колышутся в ambient): на широком колоколе уступы ярусов под светом
    # складывались в кирпичную кладку — их закрывают пряди мха (Тинная) и лепестки-тюльпан (Плодовитая)
    def drape(i, a, y_top, y_bot, wt, wb, role, rib=None, ragged=False):
        rt, rb = bell_r(y_top) + 0.3, bell_r(y_bot) + 0.3
        lean = math.degrees(math.atan2(rb - rt, y_top - y_bot))
        L = math.hypot(rb - rt, y_top - y_bot)
        px, pz = -rt * math.sin(math.radians(a)), ZC - rt * 0.95 * math.cos(math.radians(a))
        n, boxes = 6, []
        for j in range(n):
            y1, y0 = y_top - L * j / n, y_top - L * (j + 1) / n
            w = wt + (wb - wt) * (j + 0.5) / n
            boxes.append(B((px - w, y0, pz - 0.5 - 0.03 * (j % 2)), (px + w, y1, pz), role))
        yb = y_top - L
        if ragged:  # рваный низ: три языка разной длины
            for dx in (-0.62, 0.0, 0.62):
                ln = rnd.uniform(0.6, 1.8)
                boxes.append(B((px + dx * wb - wb * 0.24, yb - ln, pz - 0.46), (px + dx * wb + wb * 0.24, yb + 0.02, pz - 0.04), "weed"))
        else:  # круглый низ
            boxes += [B((px - wb * 0.8, yb - 0.5, pz - 0.47), (px + wb * 0.8, yb + 0.02, pz - 0.03), role),
                      B((px - wb * 0.5, yb - 0.85, pz - 0.44), (px + wb * 0.5, yb - 0.48, pz - 0.06), role)]
        if rib:
            boxes.append(B((px - 0.28, yb + 0.4, pz - 0.78), (px + 0.28, y_top - 0.4, pz - 0.45), rib))
        return GP(f"petal_{i}", (px, y_top, pz), boxes, rot=(-lean, a, 0))

    if kind == "mire":
        gown_children += [drape(i, 18 + 36 * i, 13.3, 0.9, 1.0, 2.1, "weed_drape", ragged=True) for i in range(10)]
    if kind == "brood":
        gown_children += [drape(i, 60 * i, 13.3, 4.4, 1.5, 3.4, "petal", rib="fold") for i in range(6)]
    pr = {"caustic": 9.6, "mire": 12.0, "brood": 9.8}[kind]
    gown_children.append(GP("puddle", (0, 0, 0), R4((-pr, 0, -pr + 0.4), (pr, 0.45, pr + 0.4), "puddle")))
    gown_children.append(GP("womb", (0, 4.0, 0), ball(-2.2, 2.8, -1.2, 1.15, "inner") + ball(2.3, 3.7, 1.5, 1.05, "inner")
                            + ball(0.0, 6.4, -2.6, 0.95, "inner"), floating=True))
    # капли, что стекают по подолу (направление — в имени: f/b/r/l)
    for i, sd in enumerate({"caustic": "frl", "mire": "fbr", "brood": "flr"}[kind]):
        y = edges[8] - 0.6
        x, z = {"f": (rnd.uniform(-1.4, 1.4), front(y) - 0.3), "b": (rnd.uniform(-1.4, 1.4), back(y) + 0.3),
                "r": (-bell_r(y) - 0.3, ZC + rnd.uniform(-1.4, 1.4)), "l": (bell_r(y) + 0.3, ZC + rnd.uniform(-1.4, 1.4))}[sd]
        gown_children.append(GP(f"drop_{sd}{i}", (x, y, z), ball(x, y - 0.1, z, 0.42, "bubble"), floating=True))

    if kind == "caustic":
        # друзы кислотных осколков у подола: по два-три, наклонены наружу (кость — основание осколка, rot y — куда)
        for i, (a, lean, n) in enumerate(((-38, 34, 3), (64, 30, 2), (150, 36, 3), (-120, 32, 2))):
            r = bell_r(0.6) + 0.2
            for j in range(n):
                aj = a + (j - (n - 1) / 2) * 13
                px, pz = -r * math.sin(math.radians(aj)), ZC - r * math.cos(math.radians(aj))
                h = (2.6, 1.8, 1.4)[j] + rnd.uniform(-0.2, 0.3)
                gown_children.append(GP(f"shard_{i}_{j}", (px, 0.3, pz), shard(px, 0.3, pz, 0.42 + 0.06 * (j == 0), h, "spike", "crystal"),
                                        rot=(lean + 8 * j, aj, 0)))
    if kind == "mire":
        # камыш: стебель из звеньев, лист, початок-цилиндр с острием
        for i, (a, y) in enumerate(((100, 1.6), (-118, 3.6), (148, 4.0), (-158, 1.6), (-78, 1.6))):
            x, z = on_bell(a, y, 1.06)
            h = 6.5 + (i % 3) * 1.2
            reed = (stick(x, y + h * 0.3, z, 0.26, h * 0.3, "reed", st=ST) + stick(x, y + h * 0.78, z, 0.22, h * 0.2, "reed", st=ST)
                    + [B((x + 0.2, y, z - 0.14), (x + 0.55, y + h * 0.42, z + 0.14), "reed"), B((x + 0.45, y + h * 0.42, z - 0.1), (x + 0.75, y + h * 0.62, z + 0.1), "reed")]
                    + R4((x - 0.5, y + h - 2.5, z - 0.5), (x + 0.5, y + h - 0.35, z + 0.5), "cattail")
                    + stick(x, y + h + 0.1, z, 0.12, 0.45, "reed"))
            gown_children.append(GP(f"reed_{i}", (x, y, z), reed))
        # лягушачья икра у подола спереди справа и грибы на ярусах
        spawn = []
        for j, (dx, dy, dz) in enumerate(((0, 0, 0), (0.9, 0.2, 0.3), (-0.8, 0.1, 0.5), (0.3, 0.85, 0.2), (-0.4, 0.75, -0.4), (1.0, 0.9, -0.5), (0.5, 0.2, -0.9))):
            cx, cy, cz = -4.6 + dx, 1.3 + dy, -8.7 + dz
            spawn += ball(cx, cy, cz, 0.5, "spawn") + [B((cx - 0.14, cy - 0.14, cz - 0.14), (cx + 0.14, cy + 0.14, cz + 0.14), "spawn_dot")]
        gown_children.append(GP("spawn", (-4.6, 1.3, -8.7), spawn))
        shrooms = []
        for (a, y, cap) in ((-52, 2.6, 1.1), (-64, 2.0, 0.75), (116, 4.4, 0.9)):
            x, z = on_bell(a, y + 0.5, 1.02)
            shrooms += (stick(x, y + 0.5, z, 0.28, 0.55, "stem", st=ST) + R4((x - cap, y + 1.0, z - cap), (x + cap, y + 1.45, z + cap), "cap")
                        + R4((x - cap * 0.6, y + 1.42, z - cap * 0.6), (x + cap * 0.6, y + 1.72, z + cap * 0.6), "cap"))
        gown_children.append(GP("shrooms", (0, 2, 0), shrooms))
    if kind == "brood":  # кладки яиц на бёдрах (овальные яйца, внутри — зародыш), детёныш на подоле сзади
        def egg(x, y, z, r):
            return (R4((x - r, y - r * 0.75, z - r), (x + r, y + r * 0.7, z + r), "egg") + R4((x - r * 0.7, y + r * 0.65, z - r * 0.7), (x + r * 0.7, y + r * 1.1, z + r * 0.7), "egg")
                    + R4((x - r * 0.65, y - r * 1.05, z - r * 0.65), (x + r * 0.65, y - r * 0.7, z + r * 0.65), "egg"))
        eggs = (egg(-7.3, 10.3, 0.2, 1.35) + egg(-6.6, 12.4, 2.1, 1.1) + egg(-6.4, 9.4, 2.9, 1.05) + egg(-7.0, 8.4, -1.4, 0.85)
                + ball(-7.6, 10.3, -0.45, 0.5, "egg_core") + ball(-6.9, 12.4, 1.3, 0.42, "egg_core"))
        gown_children += [GP("eggs_r", (-6.6, 10.6, 1.0), eggs), GP("eggs_l", (6.6, 10.6, 1.0), mirror_x(eggs))]
        gown_children.append(GP("child_1", (2.6, 6.0, 8.4), child(2.6, 5.0, 8.4)))
    gown_bone = GP("gown", (0, 0, 0), children=gown_children)

    # ---------- торс: «песочные часы» из круглых ярусов, лиф — купола ----------
    bust = (RXY(-2.02, 21.0, -3.7, -2.9, 1.62, 1.7, "body") + RXY(-2.02, 20.9, -4.15, -3.65, 1.25, 1.3, "body")
            + RXY(-2.02, 20.8, -4.45, -4.1, 0.75, 0.8, "body"))
    body = (R4((-2.9, 14.0, -2.4), (2.9, 16.4, 2.6), "body") + R4((-3.4, 16.3, -2.7), (3.4, 18.4, 2.8), "body")
            + R4((-4.1, 18.3, -2.95), (4.1, 22.8, 3.05), "body") + R4((-4.8, 22.6, -2.4), (4.8, 24.6, 2.4), "body")
            + R4((-3.6, 24.5, -1.9), (3.6, 25.2, 1.9), "body") + R4((-3.15, 13.8, -2.65), (3.15, 14.7, 2.85), "sash")
            + bust + mirror_x(bust))
    torso_children = []
    if kind == "caustic":
        # сердце — кислотный кристалл-ромб, на лопатках — железы-шары с соплом, вдоль спины — гребень осколков
        torso_children.append(GP("heart", (0, 18.4, -1.2), [B((-0.35, 16.7, -3.35), (0.35, 17.2, 0.4), "heart"), B((-0.75, 17.15, -3.4), (0.75, 17.75, 0.4), "heart"),
                                                            B((-1.05, 17.7, -3.45), (1.05, 18.9, 0.4), "heart"), B((-0.75, 18.85, -3.4), (0.75, 19.45, 0.4), "heart"),
                                                            B((-0.35, 19.4, -3.35), (0.35, 19.9, 0.4), "heart")]))
        sac = GP("sac_r", (-2.1, 19.6, 3.6), ball(-2.1, 19.4, 3.9, 1.4, "sac") + ball(-2.1, 21.3, 3.6, 0.8, "sac")
                 + stick(-2.1, 22.3, 3.5, 0.3, 0.35, "sac") + ball(-2.1, 22.75, 3.5, 0.28, "crystal"))
        torso_children += side(sac)
        ridge = [GP(f"ridge_{j}", (0, y, 2.9), shard(0, y - 0.3, 2.9, 0.34, h, "spike", "crystal"), rot=(-48, 0, 0))
                 for j, (y, h) in enumerate(((22.4, 1.5), (20.6, 1.25), (18.8, 1.0), (17.0, 0.8)))]
        torso_children.append(GP("ridge", (0, 20, 2.9), children=ridge))
    elif kind == "mire":
        torso_children.append(GP("heart", (0, 18.5, -1.2), RXY(0, 18.5, -3.45, 0.4, 1.15, 1.1, "heart") + ball(0, 18.5, -3.4, 0.5, "heart")))
        # моховая накидка: круглый ворот в два яруса, комья мха, грибы на левом плече; с неё — пряди тины
        shawl = (R4((-6.2, 22.4, -3.2), (6.2, 25.6, 3.2), "moss") + R4((-5.6, 21.3, -3.35), (5.6, 22.5, 3.35), "moss")
                 + R4((-4.4, 25.5, -2.4), (4.4, 26.2, 2.4), "moss")
                 + ball(-5.6, 25.0, -1.6, 0.9, "moss") + ball(5.2, 25.4, 1.2, 1.0, "moss") + ball(-3.2, 25.8, 2.4, 0.8, "moss")
                 + ball(2.4, 21.6, -3.3, 0.75, "moss") + ball(-1.6, 21.4, 3.3, 0.7, "moss"))
        for (x, y, z, cap) in ((5.0, 26.0, -1.2, 0.95), (5.9, 25.6, 0.4, 0.65)):
            shawl += (stick(x, y + 0.4, z, 0.24, 0.45, "stem", st=ST) + R4((x - cap, y + 0.8, z - cap), (x + cap, y + 1.2, z + cap), "cap")
                      + R4((x - cap * 0.6, y + 1.17, z - cap * 0.6), (x + cap * 0.6, y + 1.45, z + cap * 0.6), "cap"))
        strands = []
        for i, (x, z) in enumerate(((-4.2, -3.25), (3.8, -3.25), (-2.6, 3.35), (3.0, 3.35))):
            lo = 16.4 - (i % 2) * 1.2
            strands.append(GP(f"strand_{i}", (x, 21.4, z), stick(x, (lo + 21.5) / 2, z, 0.42, (21.5 - lo) / 2, "weed", st=ST) + ball(x, lo - 0.2, z, 0.45, "weed")))
        torso_children.append(GP("shawl", (0, 25.0, 0), shawl, children=strands))
    else:
        # сердце-подвеска над лифом (две доли и острие вниз), чрево — прозрачный купол с зародышами, детёныш на плече
        torso_children.append(GP("heart", (0, 23.5, -3.0), [B((-0.95, 23.3, -3.55), (-0.05, 24.3, -2.75), "heart"), B((0.05, 23.3, -3.55), (0.95, 24.3, -2.75), "heart"),
                                                            B((-0.7, 22.6, -3.5), (0.7, 23.45, -2.8), "heart"), B((-0.32, 22.1, -3.45), (0.32, 22.65, -2.85), "heart"),
                                                            B((-0.12, 24.3, -3.2), (0.12, 25.0, -3.0), "sash")]))
        embryos = GP("embryos", (0, 16.6, -3.6), ball(-1.3, 15.8, -3.9, 0.7, "embryo_core") + ball(1.2, 17.1, -4.0, 0.7, "embryo_core")
                     + ball(-0.1, 17.9, -3.7, 0.55, "embryo_core"), floating=True)
        torso_children.append(GP("belly", (0, 16.6, -2.6), RXY(0, 16.6, -4.7, -2.3, 3.1, 2.5, "belly") + RXY(0, 16.6, -5.3, -4.6, 2.4, 1.95, "belly")
                                 + RXY(0, 16.6, -5.65, -5.25, 1.45, 1.2, "belly"), children=[embryos]))
        torso_children.append(GP("child_0", (-4.4, 25.4, 0.6), child(-4.4, 25.0, 0.6)))

    # ---------- голова: овал лица, подбородок, круглая макушка и затылок ----------
    # п. 4.105: щёки сужаются к подбородку — овал вместо квадрата
    head_boxes = (R((-3.1, 28.3, -3.25), (3.1, 33.9, 2.9), "face", 0.5, "body") + R((-2.8, 27.4, -3.25), (2.8, 28.3, 2.7), "face", 0.6, "body")
                  + R((-2.6, 26.4, -3.0), (2.6, 27.45, 2.4), "chin", 0.55)
                  + [B((-1.9, 26.0, -2.6), (1.9, 26.45, 0.9), "body")]
                  + R((-3.45, 32.3, -3.55), (3.45, 34.6, 3.55), "hair", 0.75) + R4((-2.9, 34.5, -2.8), (2.9, 35.2, 3.1), "hair")
                  + R4((-2.0, 35.15, -1.8), (2.0, 35.6, 2.3), "hair") + R4((-3.5, 25.8, 0.5), (3.5, 34.0, 4.4), "hair")
                  + [B((-3.95, 27.8, -2.3), (-3.1, 32.6, 3.4), "hair"), B((3.1, 27.8, -2.3), (3.95, 32.6, 3.4), "hair")])
    head_children = []
    if kind == "caustic":
        # чёлка косая и острая; гребень — веер осколков (средний выше), чуть назад; высокий хвост с кольцом-зажимом
        head_boxes += [B((-3.6, 31.7, -3.8), (-1.2, 32.6, -3.45), "hair"), B((-1.2, 32.0, -3.8), (1.6, 32.6, -3.45), "hair"),
                       B((1.6, 32.3, -3.75), (3.3, 32.6, -3.45), "hair"), B((-3.7, 30.6, -3.6), (-3.0, 31.8, -2.7), "hairtip")]
        cl = []
        for j, (ax, az, h, w) in enumerate(((-8, -22, 4.4, 0.7), (-4, -50, 3.3, 0.58), (-30, -30, 3.0, 0.52), (6, -74, 2.1, 0.44), (-40, -58, 2.0, 0.4))):
            cl.append(GP(f"crest_{j}", (-3.3, 33.2, -0.4), shard(-3.3, 32.9, -0.4, w, h, "crystal", "crystal"), rot=(ax, 0, az)))
        head_children.append(GP("crest", (-3.3, 33.2, -0.4), ball(-3.3, 33.2, -0.4, 0.75, "spike"), children=cl))
        tie = []
        for j in range(8):
            a = 2 * math.pi * j / 8
            tie += ball(1.3 * math.cos(a), 33.5, 3.5 + 1.3 * math.sin(a), 0.26, "crystal")
        ponytip = GP("ponytip", (0, 27.0, 4.2), R4((-0.85, 24.8, 3.5), (0.85, 27.2, 4.9), "hairtip") + R4((-0.5, 22.4, 3.75), (0.5, 24.9, 4.65), "hairtip"))
        head_children.append(GP("ponytail", (0, 34.0, 3.4), R4((-1.25, 32.6, 2.4), (1.25, 35.4, 4.6), "hair") + R4((-1.1, 29.6, 3.0), (1.1, 32.7, 5.0), "hair")
                                + R4((-0.95, 27.0, 3.3), (0.95, 29.7, 4.9), "hair") + tie, children=[ponytip]))
    elif kind == "mire":
        # мокрые волосы на прямой пробор; кувшинка набекрень — круглый лист с загнутой кромкой и лотос-чаша
        head_boxes += [B((-3.6, 31.6, -3.75), (-0.25, 32.6, -3.45), "hair"), B((0.25, 31.6, -3.75), (3.6, 32.6, -3.45), "hair"),
                       B((-3.7, 29.6, -3.5), (-3.05, 31.7, -2.6), "hairtip"), B((3.05, 29.6, -3.5), (3.7, 31.7, -2.6), "hairtip")]
        pad = R4((-5.0, 35.3, -4.4), (3.4, 35.8, 4.0), "lily") + R4((-5.35, 35.6, -3.4), (-4.1, 36.05, 2.4), "lily")
        cup = (R4((-1.95, 35.75, -1.05), (-0.25, 36.4, 0.65), "lotus") + R4((-2.35, 36.35, -1.45), (0.15, 37.05, 1.05), "lotus")
               + R4((-2.6, 37.0, -1.7), (0.4, 37.45, 1.3), "lotus"))
        for j in range(6):
            a = 2 * math.pi * (j + 0.5) / 6
            cup += ball(-1.1 + 1.45 * math.cos(a), 37.65, -0.2 + 1.45 * math.sin(a), 0.32, "lotus")
        cup += ball(-1.1, 37.35, -0.2, 0.55, "lotus_core")
        head_children.append(GP("lily", (-0.8, 35.4, 0.0), pad + cup, rot=(0, 0, -8)))
    else:
        # мягкая чёлка, два пучка-шара, на правом — цветок из пяти лепестков
        head_boxes += [B((-3.4, 32.1, -3.75), (3.4, 32.75, -3.45), "hair"), B((-3.3, 31.5, -3.7), (-1.6, 32.15, -3.45), "hair"),
                       B((1.9, 31.7, -3.7), (3.3, 32.15, -3.45), "hair")]
        bun = GP("bun_r", (-2.7, 34.4, 0.8), ball(-2.9, 35.1, 0.9, 1.9, "hair") + R4((-3.7, 34.0, 0.1), (-2.1, 34.7, 1.7), "hair"))
        head_children += side(bun)
        bloom = []
        for j in range(5):
            a = math.pi / 2 + 2 * math.pi * j / 5
            bloom += RXY(-3.9 + 0.62 * math.cos(a), 35.7 + 0.62 * math.sin(a), -1.35, -0.95, 0.5, 0.5, "bloom")
        bloom += ball(-3.9, 35.7, -1.35, 0.36, "bloom_core")
        head_children.append(GP("bloom", (-3.9, 35.7, -1.1), bloom))
    # п. 4.105: лицо из деталей — у каждой свой характер: Едкая — глаза уже, брови решительные (внутренние концы
    # ниже), Тинная — спокойная, Плодовитая — круглые глаза и мягкие брови
    eh, tilt = {"caustic": (1.55, 6), "mire": (1.72, -3), "brood": (1.8, -9)}[kind]
    head_children += (eye_pair((-1.25, 29.85, -3.25), 1.45, eh, pupil=(0.38, 0.7) if kind == "caustic" else (0.42, 0.62))
                      + brow_pair((-1.3, 31.15, -3.25), 1.25, tilt=tilt) + [mouth_kit((0, 28.0, -3.25), 0.88, lower="lip_lo")])
    head = GP("head", (0, 27.2, -0.1), head_boxes, children=head_children)

    # волосы от шеи (взгляд поворачивает только голову)
    if kind == "caustic":  # каре сзади
        hair = [GP("hair_back", (0, 25.5, 3.9), R4((-3.3, 23.2, 2.9), (3.3, 25.8, 4.7), "hairtip"))]
    elif kind == "brood":  # коса из бусин: в звене две бусины со сдвигом, на конце — кисточка
        def plait(y0, y1):
            m = (y0 + y1) / 2
            return ball(-0.25, (y1 + m) / 2, 4.05, 1.0, "hair") + ball(0.25, (m + y0) / 2, 4.05, 0.95, "hair")
        b2 = GP("braid_2", (0, 17.0, 4.0), plait(14.8, 17.0) + R4((-0.55, 13.2, 3.6), (0.55, 14.9, 4.5), "hairtip") + ball(0, 14.9, 4.05, 0.55, "bloom"))
        b1 = GP("braid_1", (0, 20.0, 4.0), plait(17.0, 20.0), children=[b2])
        b0 = GP("braid_0", (0, 23.0, 4.0), plait(20.0, 23.0), children=[b1])
        hair = [GP("hair_back", (0, 25.5, 3.9), R4((-3.0, 23.0, 3.0), (3.0, 25.6, 4.6), "hair"), children=[b0])]
    else:  # Тинная: пять прядей дугой ниже пояса, звенья со сдвигом, кончики рваные
        n, span = 5, 3.6
        w = 2 * span / n
        strands = []
        for k in range(n):
            x0, x1 = -span + w * k, -span + w * (k + 1)
            cx, sh = (x0 + x1) / 2, 0.22 if k % 2 else -0.22
            u = cx / span
            zc = 3.8 + 0.45 * (1 - u * u)
            ya, yb, yc = 22.6, 19.4, 16.0 - 0.8 * (1 - u * u)
            tip = GP(f"hairtip_{k}", (cx, yc, zc), R((cx - w * 0.42 - sh, yc - 4.0 + (k % 2) * 0.7, zc - 0.55), (cx + w * 0.42 - sh, yc, zc + 0.55), "hairtip", 0.2))
            strands.append(GP(f"hair_{k}", (cx, ya, zc), R((x0 + 0.04, yb, zc - 0.7), (x1 - 0.04, ya, zc + 0.7), "hair", 0.25)
                              + R((x0 + 0.04 + sh, yc, zc - 0.64), (x1 - 0.04 + sh, yb, zc + 0.64), "hair", 0.25), children=[tip]))
        hair = [GP("hair_back", (0, 25.5, 3.9), R4((-3.6, 22.4, 3.0), (3.6, 25.6, 4.7), "hair"), children=strands)]
    # пряди у лица: звенья скруглены, кончик тоньше
    lock_lo, tip_lo = {"caustic": (26.6, 25.0), "mire": (19.5, 14.5), "brood": (21.4, 19.0)}[kind]
    lrole = "weed" if kind == "mire" else "hair"
    locktip = GP("locktip_r", (-4.0, lock_lo, -3.1), R4((-4.45, tip_lo + 0.6, -3.55), (-3.65, lock_lo, -2.75), "hairtip") + ball(-4.05, tip_lo + 0.6, -3.15, 0.3, "hairtip"),
                 rot=(0, 0, -12) if kind != "mire" else (0, 0, 0))
    lock = GP("lock_r", (-3.9, 30.5, -2.9), R4((-4.6, lock_lo, -3.7), (-3.4, 30.5, -2.5), lrole), children=[locktip])
    neck = GP("neck", (0, 25.0, 0), R4((-1.3, 24.6, -1.2), (1.3, 27.4, 1.3), "body"), children=[head] + hair + side(lock))
    torso_children.append(neck)

    # ---------- руки: круглые плечо, локоть, кисть ----------
    if kind == "caustic":  # когти: два звена, острие тоньше
        fingers = []
        for (x, y0) in ((-5.88, 7.6), (-5.38, 7.0), (-4.9, 7.4)):
            fingers += [B((x - 0.23, y0 + 0.9, -1.2), (x + 0.23, 9.6, -0.7), "claw"), B((x - 0.13, y0, -1.12), (x + 0.13, y0 + 0.95, -0.78), "claw")]
        fingers += [B((-4.9, 9.4, -1.9), (-4.45, 11.0, -1.2), "claw"), B((-4.8, 8.8, -1.85), (-4.55, 9.45, -1.3), "claw")]
    else:
        fingers = [B((-6.1, 8.3, -1.2), (-5.65, 9.6, -0.7), "finger"), B((-5.6, 7.9, -1.2), (-5.15, 9.6, -0.7), "finger"),
                   B((-5.1, 8.2, -1.2), (-4.7, 9.6, -0.7), "finger"), B((-4.9, 9.8, -1.7), (-4.45, 11.0, -1.2), "finger")]
    hrole = "mud" if kind == "mire" else "body"
    hand = GP("hand_r", (-5.4, 11.8, 0), R4((-6.05, 9.6, -1.15), (-4.75, 11.9, 0.75), hrole) + R4((-5.85, 11.6, -0.8), (-4.95, 12.3, 0.5), "body"),
              children=[GP("fingers_r", (-5.4, 9.6, -0.95), fingers)])
    if kind == "mire":  # рукав — бахрома тины
        sleeve = GP("sleeve_r", (-5.4, 16.2, 1.2), stick(-5.9, 12.1, 1.2, 0.36, 4.1, "weed", st=ST) + stick(-4.95, 13.0, 1.25, 0.32, 3.2, "weed", st=ST)
                    + ball(-5.9, 7.9, 1.2, 0.4, "weed") + ball(-4.95, 9.7, 1.25, 0.36, "weed"))
    else:  # рукав — прозрачный плавник с круглым краем
        lo = 12.0 if kind == "caustic" else 10.8
        sleeve = GP("sleeve_r", (-5.4, 16.2, 1.2), [B((-6.3, lo + 0.9, 0.95), (-4.5, 16.2, 1.45), "drape"), B((-6.0, lo + 0.3, 0.95), (-4.8, lo + 0.95, 1.45), "drape"),
                                                    B((-5.7, lo, 0.95), (-5.1, lo + 0.35, 1.45), "drape")])
    fore_boxes = R4((-5.95, 11.95, -0.9), (-4.85, 17.9, 0.9), "body") + R4((-6.0, 17.2, -1.0), (-4.8, 18.3, 1.0), "body")
    if kind == "mire":  # илистая перчатка с потёком
        fore_boxes += R4((-6.45, 11.3, -1.35), (-4.35, 14.6, 1.35), "mud") + ball(-6.2, 10.9, -0.3, 0.45, "mud")
    if kind == "caustic":  # браслет и шипы по внешней стороне предплечья
        fore_boxes += R4((-6.2, 12.4, -1.15), (-4.6, 13.1, 1.15), "spike")
        for y in (14.2, 16.0):
            fore_boxes += [B((-6.6, y - 0.32, -0.3), (-5.85, y + 0.32, 0.3), "spike"), B((-7.15, y - 0.18, -0.17), (-6.55, y + 0.18, 0.17), "crystal")]
    fore = GP("forearm_r", (-5.4, 17.8, 0), fore_boxes, children=[hand, sleeve])
    sdrip = GP("sdrip_r", (-5.6, 23.2, -1.6), stick(-5.6, 22.0, -1.6, 0.38, 1.15, "fold", st=ST) + ball(-5.6, 20.7, -1.6, 0.48, "fold"))
    arm_children = [fore, sdrip]
    if kind == "caustic":  # наплечник: купол и три осколка вверх-наружу
        pd = R4((-6.8, 24.3, -1.95), (-4.0, 25.4, 1.95), "spike") + R4((-6.3, 25.35, -1.4), (-4.5, 25.8, 1.4), "spike")
        pd += shard(-5.7, 25.6, 0.0, 0.48, 3.2, "spike", "crystal") + shard(-4.9, 25.6, -1.0, 0.36, 2.0, "spike", "crystal") + shard(-4.9, 25.6, 1.0, 0.36, 2.2, "spike", "crystal")
        arm_children.append(GP("pauldron_r", (-5.4, 25.0, 0), pd, rot=(0, 0, -16)))
    if kind == "brood":  # пышный рукав-фонарик: три круглых яруса книзу шире
        arm_children.append(GP("puff_r", (-5.1, 23.0, 0), R4((-6.9, 22.9, -1.8), (-3.4, 23.7, 1.8), "fold") + R4((-7.3, 22.0, -2.2), (-3.0, 22.95, 2.2), "fold")
                               + R4((-7.4, 21.3, -2.35), (-2.9, 22.05, 2.35), "fold")))
    arm = GP("arm_r", (-5.0, 24.2, 0), R4((-6.2, 21.8, -1.4), (-4.2, 24.6, 1.4), "body") + R4((-6.0, 17.6, -1.0), (-4.4, 22.4, 1.0), "body"),
             children=arm_children)
    # Тинная сутулится: торс наклонён вперёд, шея — назад (взгляд — вперёд)
    torso = GP("torso", (0, 14.0, 0), body, children=torso_children + side(arm), rot=(13, 0, 0) if kind == "mire" else (0, 0, 0))
    if kind == "mire":
        neck.rot = (-13, 0, 0)

    extra = [GP("bubbles", (0, 2, 0), [b for (x, y, z) in ((-2.2, 1.85, 1.4), (2.0, 2.55, -1.6), (0.4, 1.55, 2.6), (-1.0, 3.15, -2.0), (3.0, 2.15, 0.8))
                                       for b in ball(x, y, z, 0.38, "bubble")], floating=True)]
    return [scale_gp(GP("root", (0, 0, 0), children=[gown_bone, torso] + extra), s)]


def child(x, y, z):
    """Детёныш Плодовитой: круглый слизень-капля с макушкой, глазками и ядром внутри (низ — на y)."""
    return (R4c((x - 1.25, y, z - 1.2), (x + 1.25, y + 1.5, z + 1.2), "child") + R4c((x - 0.85, y + 1.45, z - 0.8), (x + 0.85, y + 2.15, z + 0.8), "child")
            + ball(x, y + 2.3, z, 0.32, "child") + ball(x, y + 0.85, z, 0.5, "child_core")
            + [gbox((x - 0.62, y + 1.0, z - 1.32), (x - 0.28, y + 1.4, z - 1.16), "child_eye"), gbox((x + 0.28, y + 1.0, z - 1.32), (x + 0.62, y + 1.4, z - 1.16), "child_eye")])


def R4c(lo, hi, role):
    return round4(lo, hi, role, st=0.03)


def scale_gp(gp, s):
    """Весь узел (точки поворота и коробки) — в масштабе s от начала координат."""
    def sc(v):
        return tuple(round(c * s, 3) for c in v)
    return GP(gp.name, sc(gp.pivot), [gbox(sc(lo), sc(hi), role, inf, mir) for lo, hi, role, inf, mir in gp.boxes],
              [scale_gp(c, s) for c in gp.children], rot=gp.rot, floating=gp.floating)


def mother_parts():
    """Матерь Слизи (п. 4.88): дева из студня «песочными часами». Юбка-колокол: ярусы-восьмигранники книзу шире,
    поверх — восемь лепестков-плавников (свои кости, расходятся книзу на 28°, с прожилками), под ними — кайма из пены
    и широкие оборки на полу, сзади — шлейф. Лиф с кружевной каймой, сердце-ядро в форме сердца, жемчужное ожерелье
    с каплей-подвеской; на плечах оборки, рукава — прозрачные колокола. Голова крупнее: светлое лицо, большие глаза
    с ресницами и бровями, румянец, губы; чёлка набок, объём волос до плеч, локоны-спирали у лица, сзади — волны
    до бёдер; венец — золотой обруч с каплями студня (средняя выше, с камнем), вуаль от затылка до подола; на орбите —
    яйца-зародыши. Кости действий — те же, что у дочерей (maiden_parts): анимации общие по именам.
    По снимкам: кубики-капли по юбке и нимб над головой убраны (читались парящими кубиками), шпиль тиары («свечка
    на торте») — заменён каплями, подвеска — капля без перекладины (с кружевом читалась крестиком)."""
    rnd = random.Random(488)
    B = gbox

    def R(lo, hi, role, r, role2=None):
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        r = min(r, (x1 - x0) / 3, (z1 - z0) / 3)
        return [B((x0 + r, y0, z0), (x1 - r, y1, z1), role), B((x0, y0, z0 + r), (x1, y1, z1 - r), role2 or role)]

    def ROUND(lo, hi, role):
        """Круглее, чем R: крест и середина (ступенчатый круг, без выемок по углам)."""
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        cx, cz, hx, hz = (x0 + x1) / 2, (z0 + z1) / 2, (x1 - x0) / 2, (z1 - z0) / 2
        return [B((cx - hx * 0.45, y0, cz - hz), (cx + hx * 0.45, y1, cz + hz), role),
                B((cx - hx, y0, cz - hz * 0.45), (cx + hx, y1, cz + hz * 0.45), role),
                B((cx - hx * 0.8, y0, cz - hz * 0.8), (cx + hx * 0.8, y1, cz + hz * 0.8), role)]

    def ROUND4(lo, hi, role):
        """п. 4.89: ещё круглее — крест и две «диагонали», сечение почти круг (шестнадцать граней)."""
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        cx, cz, hx, hz = (x0 + x1) / 2, (z0 + z1) / 2, (x1 - x0) / 2, (z1 - z0) / 2
        return [B((cx - hx * 0.38, y0, cz - hz), (cx + hx * 0.38, y1, cz + hz), role),
                B((cx - hx, y0, cz - hz * 0.38), (cx + hx, y1, cz + hz * 0.38), role),
                B((cx - hx * 0.68, y0, cz - hz * 0.88), (cx + hx * 0.68, y1, cz + hz * 0.88), role),
                B((cx - hx * 0.88, y0, cz - hz * 0.68), (cx + hx * 0.88, y1, cz + hz * 0.68), role)]

    def XY(cx, cy, z0, z1, hw, hh, role):
        """Скругление к зрителю: крест и середина в плоскости xy (купол лифа)."""
        return [B((cx - hw * 0.45, cy - hh, z0), (cx + hw * 0.45, cy + hh, z1), role),
                B((cx - hw, cy - hh * 0.45, z0), (cx + hw, cy + hh * 0.45, z1), role),
                B((cx - hw * 0.8, cy - hh * 0.8, z0), (cx + hw * 0.8, cy + hh * 0.8, z1), role)]

    def bead(x, y, z, s, role):
        """Бусина: два бруска крестом — со всех сторон круглая."""
        return [B((x - s, y - s * 0.62, z - s), (x + s, y + s * 0.62, z + s), role),
                B((x - s * 0.62, y - s, z - s * 0.62), (x + s * 0.62, y + s, z + s * 0.62), role)]

    def pearl_ring(cx, y, cz, r, n, s, role="pearl"):
        out = []
        for i in range(n):
            a = 2 * math.pi * i / n
            out += bead(cx + r * math.cos(a), y, cz + r * math.sin(a), s, role)
        return out

    # ---------- юбка-колокол (п. 4.89: двенадцать ярусов по плавной кривой колокола, сечение — почти круг) ----------
    edges = [0.3, 1.4, 2.5, 3.7, 4.9, 6.1, 7.3, 8.5, 9.7, 10.9, 12.0, 13.2, 14.3]
    bell = [(0.3, 10.6), (1.6, 9.9), (3.0, 8.6), (4.6, 7.3), (6.3, 6.3), (8.0, 5.5), (9.7, 5.0), (11.4, 4.6), (12.9, 4.3), (14.3, 4.15)]

    def bell_r(y):
        for (ya, ra), (yb, rb) in zip(bell, bell[1:]):
            if y <= yb:
                return ra + (rb - ra) * (y - ya) / (yb - ya)
        return bell[-1][1]
    tier_bones = []
    for k in range(6):
        boxes = []
        for j in (2 * k, 2 * k + 1):
            y0, y1 = edges[j], edges[j + 1]
            h = bell_r(y0 + (y1 - y0) * 0.3)
            hz = h * (0.96 if j < 10 else 0.9)
            boxes += ROUND4((-h, y0, -hz), (h, y1, hz + (0.5 if j < 4 else 0)), "skirt")
        if k == 5:  # оборка по бёдрам
            h = bell_r(13.2)
            boxes += ROUND4((-h - 0.55, 12.9, -h * 0.9 - 0.55), (h + 0.55, 13.6, h * 0.9 + 0.55), "frill")
        tier_bones.append(GP(f"gown_{k}", (0, edges[2 * k], 0), boxes))
    gown_children = list(tier_bones)

    # лепестки: в «неповёрнутом» виде — пластина перед точкой поворота, повёрнута на угол a вокруг вертикали и
    # отклонена книзу наружу (rot x < 0 у висящей части); на шести — потёки с нижнего края
    drip_on = {0: 0.15, 1: -0.2, 3: 0.25, 4: -0.1, 5: 0.2, 7: -0.25}
    drip_i = 0
    for i in range(8):
        a = i * 45
        r0 = 4.9 + (0.25 if i % 2 else 0)
        px, pz = -r0 * math.sin(math.radians(a)), -r0 * math.cos(math.radians(a))
        z0, z1 = pz - 0.6, pz
        # п. 4.89: контур лепестка плавный (шесть полос, книзу шире) и кончик закруглён кружевной каймой;
        # по середине — выпуклая жилка
        prof = [(12.3, 13.6, 2.0), (10.4, 12.3, 2.6), (8.2, 10.4, 3.2), (6.0, 8.2, 3.65), (3.6, 6.0, 4.0), (2.5, 3.6, 3.7)]
        boxes = [B((px - w, y0, z0), (px + w, y1, z1), "petal") for (y0, y1, w) in prof]
        boxes += [B((px - w, y0, z0 - 0.05), (px + w, y1, z1 + 0.05), "frill") for (y0, y1, w) in ((1.8, 2.5, 3.0), (1.2, 1.8, 2.15), (0.85, 1.2, 1.1))]
        boxes.append(B((px - 0.55, 3.2, z0 - 0.28), (px + 0.55, 13.2, z0 + 0.1), "petal"))
        kids = []
        if i in drip_on:
            x = px + drip_on[i] * 6
            kids.append(GP(f"drip_{drip_i}", (x, 1.4, pz - 0.3), [B((x - 0.4, -0.2, pz - 0.65), (x + 0.4, 1.4, pz + 0.05), "fold"),
                                                                    B((x - 0.5, -0.8, pz - 0.75), (x + 0.5, -0.2, pz + 0.15), "fold")]))
            drip_i += 1
        gown_children.append(GP(f"petal_{i}", (px, 13.6, pz), boxes, children=kids, rot=(-28 - (2 if i % 2 else 0), a, 0)))

    # оборки подола: широкие лопасти на полу между лепестками (кость — основание, кончик — свой)
    for i in range(8):
        a = 22.5 + 45 * i
        px, pz = -10.2 * math.sin(math.radians(a)), -10.2 * math.cos(math.radians(a))
        tip = GP(f"hemtip_{i}", (px, 0.4, pz - 3.0), [B((px - 1.9, 0.06, pz - 4.3), (px + 1.9, 0.62, pz - 3.0), "frill"),
                                                       B((px - 1.3, 0.06, pz - 4.9), (px + 1.3, 0.58, pz - 4.25), "frill"),
                                                       B((px - 0.6, 0.06, pz - 5.3), (px + 0.6, 0.52, pz - 4.85), "frill")])
        gown_children.append(GP(f"hem_{i}", (px, 0.5, pz), [B((px - 2.7, 0.06, pz - 3.0), (px + 2.7, 0.95, pz), "skirt")],
                                children=[tip], rot=(0, a, 0)))
    # пена — круглые бусины через одну крупнее (п. 4.89; кубики читались заклёпками)
    foam = []
    for i in range(24):
        a = 2 * math.pi * i / 24
        foam += bead(10.0 * math.cos(a), 1.95 + 0.22 * ((i % 3) - 1), 10.0 * math.sin(a), 0.46 if i % 2 else 0.34, "foam")
    gown_children.append(GP("foam", (0, 1.9, 0), foam))
    gown_children.append(GP("puddle", (0, 0, 0), ROUND4((-12.5, 0, -12.0), (12.5, 0.45, 12.5), "puddle")))
    gown_children.append(GP("womb", (0, 4.0, 0), R((-3.4, 1.6, -2.4), (-1.0, 4.2, 0.0), "inner", 0.5) + R((1.2, 2.6, 0.4), (3.4, 5.25, 2.6), "inner", 0.5)
                            + R((-1.0, 5.4, -3.6), (1.0, 7.6, -1.6), "inner", 0.5), floating=True))
    tip = GP("train_tip", (0, 0.4, 18.0), [B((-3.4, 0.06, 18.0), (3.4, 0.8, 21.0), "skirt"), B((-2.4, 0.06, 21.0), (2.4, 0.6, 22.6), "frill"),
                                           B((-1.3, 0.06, 22.55), (1.3, 0.5, 23.4), "frill")])
    mid = GP("train_mid", (0, 0.5, 13.5), [B((-4.2, 0.06, 13.5), (4.2, 1.0, 18.0), "skirt"), B((-4.6, 0.06, 13.5), (-4.2, 0.7, 17.6), "frill"),
                                           B((4.2, 0.06, 13.5), (4.6, 0.7, 17.6), "frill")], children=[tip])
    gown_children.append(GP("train", (0, 0.6, 9.5), [B((-4.8, 0.06, 9.0), (4.8, 1.4, 13.5), "skirt")], children=[mid]))
    gown_bone = GP("gown", (0, 0, 0), children=gown_children)

    # ---------- торс ----------
    # лиф (п. 4.89): купола — три слоя, скруглённых к зрителю; кружево — дугой по верху каждого
    bust = XY(-2.02, 21.0, -3.55, -2.75, 1.62, 1.7, "body") + XY(-2.02, 20.9, -4.0, -3.5, 1.25, 1.3, "body") + XY(-2.02, 20.8, -4.3, -3.95, 0.75, 0.8, "body")
    # середина открыта: кружево не доходит до подвески (вместе читались крестиком)
    # п. 4.89: серые планки читались палочками → фестоны: пять скруглённых полукругов дугой «сердечком» (к середине ниже)
    lace = []
    for i in range(5):
        x = -3.75 + 0.62 * i
        y = 22.95 - 0.09 * i * i
        z0 = -3.2 - 0.07 * (i % 2) - 0.1 * (1 - abs(i - 2) / 2)
        lace += [B((x - 0.16, y - 0.42, z0), (x + 0.16, y + 0.05, -2.62), "lace"), B((x - 0.36, y - 0.24, z0 + 0.04), (x + 0.36, y + 0.05, -2.7), "lace"),
                 B((x - 0.28, y - 0.36, z0 + 0.02), (x + 0.28, y + 0.05, -2.66), "lace")]
    pearls = []
    for i in range(9):
        x = -2.8 + 0.7 * i
        f = 1 - (x / 2.95) ** 2
        y, z = 24.75 - 1.05 * f, -1.8 - 0.55 * f
        pearls.append(B((x - 0.3, y - 0.3, z - 0.3), (x + 0.3, y + 0.3, z + 0.3), "pearl"))
    body = (R((-2.7, 14.0, -2.3), (2.7, 16.3, 2.4), "bodice", 0.6) + R((-3.2, 16.2, -2.5), (3.2, 18.3, 2.6), "bodice", 0.7)
            + R((-3.9, 18.2, -2.7), (3.9, 22.6, 2.8), "body", 0.8) + R((-4.5, 22.4, -2.1), (4.5, 24.4, 2.1), "body", 0.7)
            + R((-3.3, 24.4, -1.7), (3.3, 25.0, 1.7), "body", 0.5) + R((-3.0, 13.8, -2.6), (3.0, 14.6, 2.7), "sash", 0.6)
            + bust + mirror_x(bust) + lace + mirror_x(lace) + pearls)
    heart = GP("heart", (0, 18.0, -1.2), [B((-1.4, 18.0, -3.1), (-0.1, 19.4, 0.4), "heart"), B((0.1, 18.0, -3.1), (1.4, 19.4, 0.4), "heart"),
                                          B((-1.0, 17.0, -3.1), (1.0, 18.2, 0.4), "heart"), B((-0.45, 16.3, -3.0), (0.45, 17.0, 0.3), "heart")])
    # подвеска — капля острием вверх: книзу шире, без перекладины
    pendant = GP("pendant", (0, 23.7, -2.6), [B((-0.15, 23.0, -2.75), (0.15, 23.7, -2.45), "crown"),
                                              B((-0.3, 22.45, -3.2), (0.3, 23.0, -2.7), "gem"), B((-0.5, 21.6, -3.35), (0.5, 22.45, -2.65), "gem"),
                                              B((-0.3, 21.2, -3.25), (0.3, 21.6, -2.75), "gem")])
    veil_tip = GP("veil_tip", (0, 10.0, 4.85), [B((-5.45, 4.6, 4.6), (5.45, 10.0, 5.1), "veil"), B((-5.45, 4.0, 4.6), (5.45, 4.6, 5.1), "lace")], rot=(16, 0, 0))
    veil_mid = GP("veil_mid", (0, 18.0, 4.85), [B((-4.4, 10.0, 4.6), (4.4, 18.0, 5.1), "veil")], children=[veil_tip], rot=(6, 0, 0))
    veil = GP("veil", (0, 26.2, 4.6), [B((-3.0, 18.0, 4.6), (3.0, 26.2, 5.1), "veil"), B((-2.2, 25.6, 4.2), (2.2, 26.6, 5.0), "veil")],
              children=[veil_mid], rot=(6, 0, 0))
    torso_children = [heart, pendant, veil]

    # ---------- голова и волосы ----------
    # п. 4.89: лицо короче, под ним подбородок уже и чуть глубже — овал вместо квадрата; макушка и затылок круглее
    # п. 4.105: щёки сужаются к подбородку (ярус 27.4–28.35 уже) — овал, а не квадратная плита
    head_boxes = (R((-3.4, 28.3, -3.4), (3.4, 34.4, 3.1), "face", 0.5, "body") + R((-3.05, 27.4, -3.4), (3.05, 28.3, 2.9), "face", 0.6, "body")
                  + R((-2.9, 26.3, -3.15), (2.9, 27.45, 2.6), "chin", 0.6)
                  + [B((-2.0, 25.9, -2.7), (2.0, 26.35, 0.9), "body")]
                  + R((-3.75, 32.6, -3.75), (3.75, 35.2, 3.75), "hair", 0.8)
                  + ROUND4((-3.2, 35.1, -3.0), (3.2, 35.8, 3.3), "hair") + ROUND4((-2.2, 35.75, -1.9), (2.2, 36.25, 2.5), "hair")
                  + [
                     # чёлка набок: справа (−x) гуще и ниже, прядь к виску
                     B((-3.9, 31.9, -3.95), (-1.5, 33.1, -3.55), "hair"), B((-1.5, 32.3, -3.95), (0.9, 33.1, -3.55), "hair"),
                     B((0.9, 32.6, -3.9), (2.9, 33.1, -3.55), "hair"), B((-3.95, 30.4, -3.7), (-3.05, 31.9, -2.6), "hairtip"),
                     # объём по бокам — до плеч
                     B((-4.3, 27.2, -2.4), (-3.4, 32.8, 3.6), "hair"), B((3.4, 27.6, -2.4), (4.3, 32.8, 3.6), "hair"),
                     B((-4.0, 26.4, -1.6), (-3.4, 27.2, 3.2), "hairtip"), B((3.4, 26.8, -1.6), (4.0, 27.6, 3.2), "hairtip")]
                  + ROUND4((-3.85, 25.4, 0.6), (3.85, 34.6, 4.8), "hair"))
    # венец: тонкий золотой обруч по линии волос, на нём кабошоны студня и сердце-камень в середине
    band_y0, band_y1 = 33.35, 33.8
    crown = [B((-2.95, band_y0, -3.98), (2.95, band_y1, -3.78), "crown"), B((-3.98, band_y0, -2.95), (-3.78, band_y1, 2.4), "crown"),
             B((3.78, band_y0, -2.95), (3.98, band_y1, 2.4), "crown"), B((-3.7, band_y0, -3.7), (-2.9, band_y1, -2.9), "crown"),
             B((2.9, band_y0, -3.7), (3.7, band_y1, -2.9), "crown")]

    # п. 4.89: ступенчатые капли-конусы снова читались свечами на торте → круглые кабошоны на обруче, к середине
    # крупнее, а в середине — сердце-камень (в тон сердцу-ядру): две круглые доли и острие вниз, на обруч
    def cab(x, z, r, role="jelly", d=0.4):
        cy = band_y1 + r * 0.55
        return [B((x - r * 0.5, cy - r, z - d / 2), (x + r * 0.5, cy + r, z + d / 2), role),
                B((x - r, cy - r * 0.5, z - d / 2), (x + r, cy + r * 0.5, z + d / 2), role),
                B((x - r * 0.82, cy - r * 0.82, z - d * 0.4), (x + r * 0.82, cy + r * 0.82, z + d * 0.4), role)]
    y0 = band_y1 - 0.05
    crown += [B((-0.22, y0 - 0.1, -4.05), (0.22, y0 + 0.25, -3.7), "gem"), B((-0.48, y0 + 0.2, -4.08), (0.48, y0 + 0.55, -3.68), "gem"),
              B((-0.74, y0 + 0.5, -4.1), (0.74, y0 + 0.95, -3.66), "gem"),
              B((-0.86, y0 + 0.9, -4.06), (-0.04, y0 + 1.3, -3.7), "gem"), B((0.04, y0 + 0.9, -4.06), (0.86, y0 + 1.3, -3.7), "gem"),
              B((-0.7, y0 + 1.25, -4.02), (-0.2, y0 + 1.55, -3.74), "gem"), B((0.2, y0 + 1.25, -4.02), (0.7, y0 + 1.55, -3.74), "gem")]
    crown += cab(-1.45, -3.9, 0.42) + cab(1.45, -3.9, 0.42) + cab(-2.55, -3.88, 0.32) + cab(2.55, -3.88, 0.32)
    crown += cab(-3.88, -2.4, 0.26, d=0.36) + cab(3.88, -2.4, 0.26, d=0.36)
    crown += [B((-3.88 - 0.18, band_y1 - 0.02, -1.6 - 0.3), (-3.88 + 0.18, band_y1 + 0.55, -1.6 + 0.3), "jelly"),
              B((3.88 - 0.18, band_y1 - 0.02, -1.6 - 0.3), (3.88 + 0.18, band_y1 + 0.55, -1.6 + 0.3), "jelly")]
    # п. 4.105: лицо из деталей — большие глаза с белком (взгляд бегает), мягкие брови-дуги, рот-полуулыбка
    face_kit = (eye_pair((-1.35, 30.0, -3.4), 1.55, 1.85, iris=0.74, iris_h=0.9)
                + brow_pair((-1.42, 31.42, -3.4), 1.35, tilt=-7) + [mouth_kit((0, 28.05, -3.4), 0.95, lower="lip_lo")])
    head = GP("head", (0, 27.0, -0.1), head_boxes, children=[GP("crown", (0, 34.6, 0), crown)] + face_kit)

    # волосы от шеи: пять прядей волнами (звено — два бруска со сдвигом) и кончики завитком
    # п. 4.89: семь прядей дугой (середина дальше от спины, крайние огибают бока), середина длиннее; звенья скруглены
    n_str, span = 7, 4.2
    w = 2 * span / n_str
    strands = []
    for k in range(n_str):
        x0, x1 = -span + w * k, -span + w * (k + 1)
        cx, sh = (x0 + x1) / 2, 0.26 if k % 2 else -0.26
        u = cx / span
        zc = 3.75 + 0.55 * (1 - u * u) - 0.35 * abs(u)
        drop = 1.1 * (1 - u * u)  # середина длиннее
        ya, yb, yc = 22.6, 19.9 - drop * 0.4, 17.3 - drop
        tip = GP(f"hairtip_{k}", (cx, yc, zc), R((cx - w * 0.42 - sh, yc - 3.0 + (k % 2) * 0.6, zc - 0.55), (cx + w * 0.42 - sh, yc, zc + 0.55), "hairtip", 0.2),
                 rot=(14 * (1.0 if k % 2 else 0.6), 0, 0))
        strands.append(GP(f"hair_{k}", (cx, ya, zc), R((x0 + 0.04, yb, zc - 0.72), (x1 - 0.04, ya, zc + 0.72), "hair", 0.25)
                          + R((x0 + 0.04 + sh, yc, zc - 0.66), (x1 - 0.04 + sh, yb, zc + 0.66), "hair", 0.25), children=[tip]))
    hair = [GP("hair_back", (0, 25.0, 3.8), [B((-3.95, 22.4, 3.1), (3.95, 25.6, 4.4), "hair"), B((-3.0, 22.4, 4.3), (3.0, 25.6, 4.95), "hair")],
               children=strands)]
    # локоны-спирали у лица: кубики по винту, кончик — тоньше
    spiral = []
    for j in range(6):
        y1 = 30.0 - j * 1.35
        dx, dz = 0.35 * math.sin(j * math.pi / 2), 0.35 * math.cos(j * math.pi / 2)
        spiral.append(B((-4.25 + dx, y1 - 1.5, -3.0 + dz), (-3.15 + dx, y1, -1.9 + dz), "hair"))
    tipc = [B((-4.15, 20.9, -2.9), (-3.25, 22.1, -2.0), "hair"), B((-4.05, 19.9, -2.75), (-3.35, 20.9, -2.05), "hairtip"),
            B((-3.95, 19.2, -2.6), (-3.45, 19.9, -2.1), "hairtip")]
    lock = GP("lock_r", (-3.7, 30.0, -2.45), spiral, children=[GP("locktip_r", (-3.7, 22.1, -2.45), tipc)])
    neck = GP("neck", (0, 25.0, 0), [B((-1.15, 24.6, -1.1), (1.15, 27.2, 1.2), "body")], children=[head] + hair + side(lock))
    torso_children.append(neck)

    # ---------- руки: оборки на плечах, рукава-колокола ----------
    fingers = [B((-6.1, 8.3, -1.2), (-5.65, 9.6, -0.7), "finger"), B((-5.6, 7.9, -1.2), (-5.15, 9.6, -0.7), "finger"),
               B((-5.1, 8.2, -1.2), (-4.7, 9.6, -0.7), "finger"), B((-4.9, 9.8, -1.7), (-4.45, 11.0, -1.2), "finger")]
    hand = GP("hand_r", (-5.4, 11.8, 0), R((-6.05, 9.6, -1.15), (-4.75, 11.9, 0.75), "limb", 0.3) + [B((-5.85, 11.6, -0.8), (-4.95, 12.3, 0.5), "limb")],
              children=[GP("fingers_r", (-5.4, 9.6, -0.95), fingers)])
    # рукав-раструб: от локтя расширяется тремя ступенями, кисть выходит из-под оборки (не «фонарь» вокруг кисти)
    # п. 4.89: раструб круглый, по кромке — жемчуг
    sleeve = GP("sleeve_r", (-5.4, 15.4, 0), ROUND4((-7.1, 13.55, -1.7), (-3.7, 15.75, 1.7), "sleeve") + ROUND4((-7.45, 12.3, -2.05), (-3.35, 13.9, 2.05), "sleeve")
                + ROUND4((-7.7, 11.8, -2.3), (-3.1, 12.35, 2.3), "frill") + pearl_ring(-5.4, 11.78, 0, 2.3, 10, 0.2))
    fore = GP("forearm_r", (-5.4, 17.8, 0), ROUND((-5.95, 11.95, -0.9), (-4.85, 17.9, 0.9), "limb")
              + ROUND((-6.0, 17.2, -1.0), (-4.8, 18.3, 1.0), "limb") + ROUND4((-6.7, 15.4, -1.3), (-4.1, 17.6, 1.3), "sleeve"), children=[hand, sleeve])
    sdrip = GP("sdrip_r", (-6.6, 21.4, -1.6), [B((-6.95, 19.6, -1.85), (-6.35, 21.4, -1.4), "fold"), B((-7.05, 19.0, -1.9), (-6.25, 19.6, -1.35), "fold")])
    # плечо — пышный рукав-фонарик: три круглых яруса книзу шире и жемчужная кайма (п. 4.89; были плоские пластины)
    ruffle = (ROUND4((-6.95, 22.9, -1.85), (-3.35, 23.7, 1.85), "frill") + ROUND4((-7.4, 22.0, -2.3), (-2.9, 22.95, 2.3), "frill")
              + ROUND4((-7.6, 21.3, -2.5), (-2.7, 22.05, 2.5), "frill") + pearl_ring(-5.15, 21.28, 0, 2.45, 10, 0.2))
    arm = GP("arm_r", (-5.0, 24.2, 0), ROUND((-6.1, 21.8, -1.3), (-4.2, 24.5, 1.3), "limb") + ROUND((-5.9, 17.6, -1.0), (-4.4, 22.4, 1.0), "limb")
             + ruffle, children=[fore, sdrip])
    torso = GP("torso", (0, 14.0, 0), body, children=torso_children + side(arm))

    extra = [GP("bubbles", (0, 2, 0), [B((x - 0.35, y, z - 0.35), (x + 0.35, y + 0.7, z + 0.35), "bubble")
                                       for (x, y, z) in ((-2.2, 1.5, 1.4), (2.0, 2.2, -1.6), (0.4, 1.2, 2.6), (-1.0, 2.8, -2.0), (3.0, 1.8, 0.8))],
                floating=True)]
    # яйца выводка: овал (крест посередине, донце и макушка уже), внутри — светящийся зародыш
    brood = []
    for i in range(4):
        a = 2 * math.pi * (i / 4 + 0.125)
        x, z, y = 11.5 * math.cos(a), 11.5 * math.sin(a), 6.0 + 2.0 * (i % 2)
        brood += [B((x - 1.0, y - 0.7, z - 0.65), (x + 1.0, y + 0.6, z + 0.65), "embryo"), B((x - 0.65, y - 0.7, z - 1.0), (x + 0.65, y + 0.6, z + 1.0), "embryo"),
                  B((x - 0.6, y - 1.25, z - 0.6), (x + 0.6, y - 0.7, z + 0.6), "embryo"), B((x - 0.72, y + 0.6, z - 0.72), (x + 0.72, y + 1.35, z + 0.72), "embryo"),
                  B((x - 0.35, y + 1.35, z - 0.35), (x + 0.35, y + 1.7, z + 0.35), "embryo"),
                  B((x - 0.4, y - 0.5, z - 0.4), (x + 0.4, y + 0.35, z + 0.4), "embryo_core")]
    extra.append(GP("brood", (0, 6, 0), brood, floating=True))
    return [GP("root", (0, 0, 0), children=[gown_bone, torso] + extra)]


def bubble_parts():
    """Пузырь Матери (п. 4.88): плёнка — светящийся спрайт-шар (BubbleRenderer, slime_bubble_film.png, всегда к
    камере: из кубиков шар читался телевизором), в модели — капли студня, кружат внутри, и искра-блик (своя кость)."""
    motes = [gbox((-2.6, 6.2, -0.6), (-1.4, 7.4, 0.6), "mote"), gbox((1.6, 9.0, 0.8), (2.5, 9.9, 1.7), "mote"),
             gbox((-0.2, 10.6, -2.2), (0.6, 11.4, -1.4), "mote"), gbox((0.9, 5.0, -1.9), (1.5, 5.6, -1.3), "mote")]
    shine = [gbox((-3.4, 10.4, -3.4), (-2.8, 11.0, -2.8), "shine")]
    return [GP("root", (0, 0, 0), children=[GP("bubble", (0, 8, 0), motes), GP("shine", (0, 8, 0), shine)])]


def bubble_film():
    """Плёнка пузыря (п. 4.88): спрайт 32×32 под RenderType.eyes (сложение: яркость — в RGB, чёрное прозрачно).
    Опаловая кромка (перелив по кругу), к середине почти пусто — как отражение по краю шара; блик слева сверху,
    отсвет справа снизу; по кромке — тёмный зазор в пиксель, чтобы шар не сливался с небом."""
    n = 32
    t = Tex(seed_of("slime_bubble_film"), n, n, k=1)
    c0 = (n - 1) / 2
    for y in range(n):
        for x in range(n):
            dx, dy = (x - c0) / (n / 2), (y - c0) / (n / 2)
            d = math.hypot(dx, dy)
            if d > 1.0:
                continue
            rim = max(0.0, (d - 0.42) / 0.58) ** 2.0
            k = 0.04 + 0.5 * rim
            col = iris_color(math.atan2(dy, dx) / (2 * math.pi) * 4 + d * 1.4 + 0.4 * math.sin(dx * 5 + dy * 3))
            col = mix(col, {0: 0xFF40B0, 1: 0x4080FF, 2: 0x30E0A0, 3: 0xFFC040}[int(((math.atan2(dy, dx) / (2 * math.pi) * 4 + d * 1.4) % 4))], 0.35)
            if d > 0.93:
                k = 0.62
            for (hx, hy, hr, hk) in ((-0.36, -0.42, 0.17, 1.0), (-0.12, -0.6, 0.07, 0.9), (0.45, 0.4, 0.13, 0.45)):
                hd = math.hypot(dx - hx, dy - hy)
                if hd < hr:
                    col, k = mix(col, 0xFFFFFF, 0.85), max(k, hk * (1 - (hd / hr) ** 3))
            r, g, b, _ = rgba(col)
            t.fput(x, y, (int(r * k) << 16) | (int(g * k) << 8) | int(b * k), int(255 * k))
    t.save("entity/slime_bubble_film")


def tendril_parts():
    """Щупальце Матери (п. 4.88): холм студня у пола и пять звеньев (по два сужающихся отрезка — без ступенек-колец,
    из-за которых читалось вышкой); спереди — светлое брюшко с парами присосок, сзади — гребень-плавник,
    на кончике — светящийся бутон (своя кость). В покое изогнуто вопросом вперёд."""
    B = gbox

    def R(lo, hi, role, r):
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        r = min(r, (x1 - x0) / 3, (z1 - z0) / 3)
        return [B((x0 + r, y0, z0), (x1 - r, y1, z1), role), B((x0, y0, z0 + r), (x1, y1, z1 - r), role)]
    base = GP("base", (0, 0, 0), R((-7.5, 0, -7.5), (7.5, 1.2, 7.5), "mound", 2.4) + R((-5.6, 1.1, -5.6), (5.6, 2.4, 5.6), "mound", 1.8)
              + R((-4.2, 2.3, -4.2), (4.2, 3.4, 4.2), "mound", 1.4)
              + [B((x - s, 0, z - s), (x + s, s * 1.6, z + s), "drop")
                 for (x, z, s) in ((8.4, 1.5, 0.7), (-6.2, 6.4, 0.55), (-8.8, -2.2, 0.8), (3.0, -8.6, 0.5), (5.6, 6.9, 0.45))])
    segs = [(2.6, 12.0), (12.0, 20.6), (20.6, 28.4), (28.4, 35.4), (35.4, 41.0)]
    radii = [3.7, 3.3, 2.95, 2.6, 2.3, 2.0, 1.7, 1.42, 1.15, 0.85, 0.6]
    tilt = [-6, -2, 12, 18, 22]
    child = None
    for k in reversed(range(5)):
        y0, y1 = segs[k]
        ym = (y0 + y1) / 2
        boxes = []
        for j, (a, b) in enumerate(((y0, ym), (ym, y1))):
            r = radii[2 * k + j]
            boxes += R((-r, a, -r), (r, b, r), "flesh", r * 0.45)
            # брюшко спереди — светлая полоса, на нём пара присосок
            bw = r * 0.5
            boxes.append(B((-bw, a + 0.05, -r - 0.12), (bw, b - 0.05, -r + 0.3), "belly"))
            s = max(0.3, r * 0.26)
            yy = a + (b - a) * 0.3
            boxes += [B((-bw * 0.9 - 0.05, yy, -r - 0.32), (-bw * 0.9 + 2 * s - 0.05, yy + 2 * s, -r - 0.05), "sucker"),
                      B((bw * 0.9 - 2 * s + 0.05, yy, -r - 0.32), (bw * 0.9 + 0.05, yy + 2 * s, -r - 0.05), "sucker")]
            # гребень сзади — тонкий плавник, к кончику ниже
            fh = max(0.4, r * 0.5)
            boxes.append(B((-0.18, a + 0.2, r - 0.1), (0.18, b - 0.2, r + fh), "frill"))
        kids = [child] if child else []
        if k == 4:
            kids.append(GP("bud", (0, y1, 0), [B((-0.75, y1 - 0.2, -0.75), (0.75, y1 + 1.2, 0.75), "bud"), B((-0.45, y1 + 1.2, -0.45), (0.45, y1 + 2.0, 0.45), "bud"),
                                                B((-0.2, y1 + 2.0, -0.2), (0.2, y1 + 2.5, 0.2), "bud")]))
        child = GP(f"seg_{k}", (0, y0, 0), boxes, children=kids, rot=(tilt[k], 0, 0))
    return [GP("root", (0, 0, 0), children=[base, child])]


IRIS = [0xFF9CD8, 0x9CC8FF, 0xB0FFD8, 0xFFE4A0]


def iris_color(p):
    """Опаловый перелив: p — фаза (1 — один цвет дальше), по кругу розовый → голубой → мятный → золотой."""
    p = p % len(IRIS)
    i = int(p)
    return mix(IRIS[i], IRIS[(i + 1) % len(IRIS)], p - i)


def fin_ribs(color, n=3, alpha=205, glow=True):
    """Прожилки лепестка-плавника: n тонких лучей вдоль широкой грани (glow — светятся вполсилы)."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face not in ("front", "back"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        for r in range(n):
            u, ph = (r + 0.5 + rnd.uniform(-0.12, 0.12)) / n, rnd.uniform(0, 6.28)
            for j in range(H):
                i = int(u * W + math.sin(j * 0.22 + ph) * 0.7)
                if 0 <= i < W:
                    t.fput(X + i, Y + j, color, alpha)
                    if glow:
                        g.fput(X + i, Y + j, mix(color, 0x000000, 0.6))
    return brush


def lace_brush(c, alpha=228):
    """Кружево: светлая кромка сверху, ажур — сквозные точки по косой сетке."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                hole = (i + 2 * j) % 4 == 0 and 0 < j < H - 1
                t.fput(X + i, Y + j, mix(c, 0xFFFFFF, 0.3) if j == 0 else c, 70 if hole else alpha)
    return brush


def pearl_brush(c, hi=0xFFFFFF, glow=None):
    """Жемчужина, пена: к нижнему правому краю темнее, в углу — блик (glow — свечение блика)."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                k = (i + j) / max(1, W + H - 2)
                t.fput(X + i, Y + j, mix(c, mix(c, 0x5A3A7A, 0.45), k), 250)
        t.fput(X, Y, hi, 255)
        if glow is not None:
            g.fput(X, Y, glow)
    return brush


def gold_brush(c=0xD8A848):
    """Золото обруча: светлая кромка сверху (светится вполсилы), к низу темнее, редкие искры."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            k = j / max(1, H - 1)
            for i in range(W):
                col = mix(mix(c, 0xFFF0B8, 0.55), mix(c, 0x704818, 0.45), k)
                t.fput(X + i, Y + j, col, 255)
                if j == 0 or rnd.random() < 0.06:
                    g.fput(X + i, Y + j, mix(col, 0x000000, 0.35))
    return brush


def bodice_seams(c):
    """Швы лифа (п. 4.89): две продольные строчки жемчужных точек по бокам грани — только вдоль, без поперечных
    (решётка читалась бы сеткой)."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face in ("up", "down"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        if W < 6:
            return
        for u in (0.22, 0.78):
            i = int(u * (W - 1))
            for j in range(1, H - 1):
                if j % 3 == 1:
                    t.fput(X + i, Y + j, c, 240)
                    g.fput(X + i, Y + j, mix(c, 0x000000, 0.7))
                else:
                    t.fput(X + i, Y + j, mix(c, 0x6A3A8A, 0.55), 190)
    return brush


def jelly_drop(c, alpha=200):
    """Капля студня (венец, брызги): полупрозрачная, светится, к низу плотнее и темнее, блик в верхнем углу."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            k = j / max(1, H - 1)
            for i in range(W):
                col = mix(mix(c, 0xFFFFFF, 0.4), mix(c, 0x40104A, 0.25), k)
                t.fput(X + i, Y + j, col, int(alpha * (0.78 + 0.22 * k)))
                g.fput(X + i, Y + j, mix(col, 0x000000, 0.5))
        if face not in ("up", "down"):
            t.fput(X, Y, 0xFFFFFF, 255)
            g.fput(X, Y, 0xFFFFFF)
    return brush


def sucker_brush(c, ring):
    """Присоска: светлая подушечка, тёмное кольцо по краю, в середине — ямка."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                edge = i in (0, W - 1) or j in (0, H - 1)
                mid = W > 2 and H > 2 and abs(i - (W - 1) / 2) < 0.6 and abs(j - (H - 1) / 2) < 0.6
                t.fput(X + i, Y + j, ring if mid else mix(c, ring, 0.45) if edge else c, 240)
        t.fput(X, Y, 0xFFFFFF, 255)
    return brush


def soap_film(alpha=64):
    """Мыльная плёнка пузыря: разводы перелива по грани, к краям плотнее (как отражение), кромка чуть светится."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        ph = rnd.uniform(0, 4)
        for j in range(H):
            for i in range(W):
                u, v = i / max(1, W - 1), j / max(1, H - 1)
                edge = 1 - min(u, 1 - u, v, 1 - v) * 2
                p = ph + u * 1.6 + v * 0.9 + math.sin(v * 5 + u * 3 + ph) * 0.45
                c = mix(iris_color(p), 0xFFFFFF, 0.25)
                t.fput(X + i, Y + j, c, int(alpha + 90 * edge ** 2))
                if edge > 0.86:
                    g.fput(X + i, Y + j, mix(c, 0x000000, 0.62))
    return brush


def blush3d(color, centers, rx, ry, k=0.7, faces=("front",)):
    """Румянец, блик на носу (п. 4.105): мягкие овалы по координатам модели (центры (x, y), радиусы rx, ry) — на всех
    брусках лица одинаково, а не по текселям каждой грани."""
    c = np.array(rgba(color)[:3], dtype=float)

    def fn(X, Y, Z, rgb):
        m = np.zeros_like(X)
        for cx, cy in centers:
            m = np.maximum(m, np.clip(1 - ((X - cx) / rx) ** 2 - ((Y - cy) / ry) ** 2, 0, 1))
        m = (m ** 0.6 * k)[..., None]
        return rgb * (1 - m) + c * m
    return body_brush(fn, faces)


def mother_face(pal, alpha, eye, lips, brow):
    """Лицо Матери. п. 4.105: глаза, брови и рот — детали набора лица (eye_kit в mother_parts), на коже — только
    румянец под глазами и блик на кончике носа. Нарисованные в 2 текселя на пиксель глаза читались сонными:
    широкие и низкие, ресницы-«веко» закрывали полрадужки."""
    base = slime_flesh(pal, alpha, grad=0.5, gloss=0.4, iris=0.25)
    blush = mix(pal[5], 0xFF7CC0, 0.6)
    return layered(base, blush3d(blush, [(-1.85, 28.75), (1.85, 28.75)], 0.62, 0.32, 0.7),
                   blush3d(mix(pal[6], 0xFFFFFF, 0.3), [(0, 28.85)], 0.2, 0.22, 0.55))


MOTHER_OPAL = [0x24102E, 0x3C1A50, 0x5A2A74, 0x7A3E98, 0x9C5AB8, 0xBC7ED4, 0xDCA8EC]
MOTHER_ROSE = [0x2A0A26, 0x4A1240, 0x6E1E5E, 0x92307C, 0xB44A9A, 0xD26CB6, 0xF0A0D4]


def mother_skin():
    """Окрас Матери (п. 4.88): орхидейно-фиолетовый студень с опаловым переливом, лицо светлее, волосы — роза
    с бликом, лепестки — с прожилками, оборки — розовее, вуаль — почти прозрачная с блёстками, тиара — бледное
    золото с розовыми камнями, сердце и глаза — светящаяся зелень."""
    body = MOTHER_OPAL
    light = [mix(c, 0xF0C8FF, 0.16) for c in body]
    frill = [mix(c, 0xFFA0DC, 0.3) for c in light]
    face = [mix(c, 0xFFE4F4, 0.48) for c in body]  # п. 4.89: светлее — в тени лицо серело
    vein = 0xE8B8FF
    fl = slime_flesh(body, 160, grad=0.8, specks=0.25, speck=mix(body[6], 0xFFFFFF, 0.5), gloss=1.0, iris=0.3)
    membrane = [mix(c, 0xFFD8F0, 0.35) for c in body]
    return Skin({
        "*": fl, "body": layered(fl, glow_veins(vein, 0.35)),
        # п. 4.89: ярусов и полос лепестка стало вдвое больше — тень книзу у каждой грани давала полосатость, почти убрана
        "skirt": slime_flesh(body, 146, grad=0.15, streak=0.8, specks=0.3, speck=mix(body[6], 0xFFFFFF, 0.5), gloss=0.5, iris=0.35),
        "petal": layered(slime_flesh(light, 150, grad=0.25, streak=1.0, gloss=0.6, iris=0.5), fin_ribs(mix(light[5], vein, 0.45), 2, 120, False)),
        "frill": slime_flesh(frill, 205, grad=0.15, gloss=0.5, iris=0.4),
        "limb": slime_flesh(body, 168, grad=0.3, specks=0.15, speck=mix(body[6], 0xFFFFFF, 0.5), gloss=0.5, iris=0.3),
        "fold": slime_flesh(body, 182, grad=1.8, streak=0.6, gloss=0.6),
        "sleeve": slime_flesh(light, 96, grad=0.25, streak=1.2, iris=0.6),
        "veil": slime_flesh([mix(c, 0xF4E0FF, 0.45) for c in body], 72, grad=0.4, streak=0.6, specks=1.2, speck=0xFFFFFF, glow_specks=True, iris=0.7),
        "lace": lace_brush(0xFAC4EC),
        "pearl": pearl_brush(0xEEE6F6, 0xFFFFFF, 0x7A7080),
        "foam": pearl_brush(0xE4D4F4, 0xFFFFFF),
        "puddle": slime_flesh(body, 105, grad=0.4, ripples=True, iris=0.4),
        "finger": slime_flesh(body, 185, grad=0.6),
        "sash": slime_flesh(frill, 232, grad=0.3, gloss=1.0),
        "face": mother_face(face, 240, 0x5CF0C8, 0xC0408A, MOTHER_ROSE[2]),
        **eye_skin(0x3ED8B4, white=0xF6EEFA, pupil=0x0C2E2A, lash=MOTHER_ROSE[0], brow=MOTHER_ROSE[2], lips=0xC0408A,
                   lower=0xE27AB6, glow=True),
        "chin": slime_flesh(face, 240, grad=0.5, gloss=0.4, iris=0.25),
        "bodice": layered(fl, bodice_seams(mix(body[6], 0xFFFFFF, 0.45))),
        "hair": maiden_hair(MOTHER_ROSE, 236, shine=MOTHER_ROSE[6]),
        "hairtip": maiden_hair(MOTHER_ROSE, 236, tips=True),
        "heart": glow_fill(0xFF5CB0, mix(0xFF5CB0, 0xFFFFFF, 0.55)),
        "bubble": glow_fill(mix(body[6], 0xFFFFFF, 0.55), 0xFFFFFF),
        "crown": gold_brush(), "gem": glow_fill(0xFF70D8, 0xFFD0F0), "jelly": jelly_drop(0xFF8CD8),
        "embryo": slime_flesh(membrane, 165, grad=0.5, specks=0.6, speck=0xFFFFFF),
        "embryo_core": nucleus(BROOD_GREEN, 0xE8FFB0),
        "inner": slime_flesh(membrane, 190, grad=0.5),
    })


def slime_flesh(pal, alpha, grad=1.4, streak=0.0, specks=0.0, speck=0xFFFFFF, glow_specks=False, ripples=False, gloss=0.0, iris=0.0, edge=True):
    """Студень девы: полупрозрачный, книзу темнее, по левому краю — влажный блик (плотнее), внутри — пузырьки
    (specks — на 16×16 пикселей дизайна), потёки — вертикальные полосы (streak). Светлой кромки сверху нет: ярусы
    подола и части тела ложились бы полосами. iris (п. 4.88) — опаловый перелив: цвет смешивается с радугой IRIS по
    диагонали грани (сильнее — в полосе блика)."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = _full(t, x, y, w, h)
        ys, xs = np.mgrid[0:H, 0:W]
        hm = bumps(rnd, W, H, max(1, W * H // 10), 0.8 * K, 2.2 * K, 0.6, wrap=False)
        tone = 3.0 + rnd_field(rnd, W, H, 0.6) + hm * 0.9
        side_face = face not in ("up", "down")
        if side_face and H > K:
            tone = tone + (0.5 - ys / max(1, H - 1)) * grad
        if face == "up":
            tone = tone + 0.4
        if face == "down":
            tone = tone - 1.0
        if streak and side_face:
            cols = np.array([rnd.uniform(-1, 1) for _ in range(W)])
            cols = (cols * 2 + np.roll(cols, 1) + np.roll(cols, -1)) / 4
            tone = tone + cols[None, :] * streak
        a = np.full((H, W), float(alpha))
        # п. 4.93: edge=False — без светлой кромки слева (в юбке из узких брусков кромки складывались в «кладку»)
        rim = xs < (K if W > 2 * K and edge else 0)
        tone = np.where(rim, tone + 0.6, tone)
        a = np.where(rim, min(255, alpha + 25), a)
        if gloss and side_face and W > 2 * K and H > 2 * K:  # глянец: мягкий блик наискось у верхнего левого края, тень у нижнего правого
            u, v = xs / max(1, W - 1), ys / max(1, H - 1)
            band = np.exp(-((u * 0.8 + v * 0.6 - 0.3) ** 2) / 0.008)
            tone = tone + band * 1.6 * gloss
            a = np.where(band > 0.5, np.minimum(255, a + 40 * gloss), a)
            tone = np.where((xs >= W - K) | (ys >= H - K), tone - 0.7 * gloss, tone)
        if ripples and face == "up":
            cx, cy = W * rnd.uniform(0.3, 0.7), H * rnd.uniform(0.3, 0.7)
            d = np.hypot(xs - cx, ys - cy) / K
            ring = (np.abs(np.sin(d * 1.3)) > 0.93) & (d > 1.5)
            tone = np.where(ring, tone + 1.2, tone)
            a = np.where(ring, min(255, alpha + 40), a)
        n = len(pal)
        if iris:
            iu, iv = xs / max(1, W - 1), ys / max(1, H - 1)
            phase = rnd.uniform(0, 4) + iu * 1.3 + iv * 0.8
            band2 = np.exp(-((iu * 0.8 + iv * 0.6 - 0.45) ** 2) / 0.06)
        for j in range(H):
            for i in range(W):
                k = tone[j, i] + BAYER[j % 2, i % 2] * 0.3
                c = pal[int(max(0, min(n - 1, round(k))))]
                if iris:
                    c = mix(c, iris_color(phase[j, i]), iris * (0.14 + 0.3 * band2[j, i]))
                t.fput(X + i, Y + j, c, int(a[j, i]))
        for _ in range(int(specks * W * H / (16 * K * K) + rnd.random())):
            i, j = rnd.randrange(W), rnd.randrange(H)
            t.fput(X + i, Y + j, speck, 235)
            if glow_specks:
                g.fput(X + i, Y + j, speck)
    return brush


def glow_veins(color, chance=0.55):
    """Светящиеся прожилки (п. 4.84): тонкая извилистая линия по грани (не каждой), светится вполсилы."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face in ("up", "down") or h < 3 or rnd.random() > chance:
            return
        X, Y, W, H = _full(t, x, y, w, h)
        cx, ph, amp = rnd.uniform(0.2, 0.8) * W, rnd.uniform(0, 6.28), W * rnd.uniform(0.06, 0.14)
        for j in range(H):
            i = int(cx + math.sin(j * 0.35 + ph) * amp)
            if 0 <= i < W:
                t.fput(X + i, Y + j, color, 235)
                g.fput(X + i, Y + j, mix(color, 0x000000, 0.35))
                if rnd.random() < 0.05 and i + 1 < W:  # отросток
                    for d in range(1, min(4, H - j)):
                        if i + d < W:
                            t.fput(X + i + d, Y + j + d, color, 210)
                            g.fput(X + i + d, Y + j + d, mix(color, 0x000000, 0.5))
    return brush


def maiden_face(pal, alpha, eye, lips, cheek=(1.75, 28.7), nose=28.8):
    """Лицо девы. п. 4.105: глаза, брови и рот — детали набора лица (eye_kit в maiden_parts); на коже — румянец
    на скулах и блик на носу. Нарисованные глаза-щёлки в 3 текселя и белые «пуговицы» Плодовитой читались
    сонными и косыми."""
    base = slime_flesh(pal, alpha, grad=0.8)
    return layered(base, blush3d(mix(pal[5], 0xFF8CC8, 0.45), [(-cheek[0], cheek[1]), cheek], 0.55, 0.3, 0.55),
                   blush3d(pal[6], [(0, nose)], 0.18, 0.2, 0.5))


def maiden_hair(pal, alpha, tips=False, shine=None):
    """Волосы: пряди по столбцам (через одну светлее), к низу темнее; кончики — рваные; поперёк — блик."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        n = len(pal)
        for i in range(W):
            base = 2.8 + rnd.uniform(-0.7, 0.7) + (0.7 if (i // 2) % 3 == 0 else 0.0)
            cut = H - (rnd.randrange(0, max(1, H // 2)) if tips and face not in ("up", "down") else 0)
            for j in range(cut):
                k = base + (0.5 - j / max(1, H - 1)) * 1.3 + BAYER[j % 2, i % 2] * 0.3
                if face == "up":
                    k += 0.8
                elif face == "down":
                    k -= 1.0
                t.fput(X + i, Y + j, pal[int(max(0, min(n - 1, round(k))))], alpha)
        if shine is not None and face not in ("up", "down") and H > 6:
            j0 = rnd.randrange(1, max(2, H // 3))
            for i in range(W):
                if rnd.random() < 0.75:
                    t.fput(X + i, Y + j0 + (1 if i % 3 == 0 else 0), shine, alpha)
    return brush


def maiden_skin(body, hair, eye, lips, heart, inner, bloom=None, alpha=152, hair_alpha=228, extra=None, veins=True, face_light=0.0):
    fl = slime_flesh(body, alpha, grad=0.8, specks=0.6, speck=mix(body[6], 0xFFFFFF, 0.5), gloss=1.0)
    vein = mix(heart, 0xFFFFFF, 0.25) if veins else None
    lip_pal = [mix(lips, 0x000000, 0.5), mix(lips, 0x000000, 0.3), mix(lips, 0x000000, 0.12), lips, mix(lips, 0xFFFFFF, 0.15),
               mix(lips, 0xFFFFFF, 0.3), mix(lips, 0xFFFFFF, 0.5)]
    brushes = {
        "*": fl, "body": layered(fl, glow_veins(vein, 0.5)) if vein else fl,
        # п. 4.93: юбка — без кромки и глянца, градиент слабый, прожилок нет: у двенадцати круглых ярусов они
        # складывались в кирпичную кладку
        "skirt": slime_flesh(body, alpha - 14, grad=0.12, streak=0.7, specks=0.6, speck=mix(body[6], 0xFFFFFF, 0.5), edge=False),
        "fold": slime_flesh(body, min(255, alpha + 20), grad=1.8, streak=0.6, gloss=0.6),
        "lips": slime_flesh(lip_pal, 245, grad=0.3, gloss=1.0),
        "puddle": slime_flesh(body, alpha - 55, grad=0.4, ripples=True),
        "drape": slime_flesh(body, alpha - 55, grad=1.0, streak=1.4),
        "finger": slime_flesh(body, min(255, alpha + 25), grad=0.6),
        "sash": slime_flesh([mix(c, 0x000000, 0.25) for c in body], min(255, alpha + 30), grad=0.3, streak=0.8),
        "face": maiden_face([mix(c, 0xFFE8F0, face_light) for c in body], min(255, alpha + 20), eye, lips),
        **eye_skin(eye, white=mix(body[6], 0xFFFFFF, 0.8), pupil=mix(eye, 0x000000, 0.86), lash=hair[0], brow=hair[2],
                   lips=mix(lips, 0x000000, 0.1), lower=mix(lips, 0xFFFFFF, 0.3), glow=True),
        "hair": maiden_hair(hair, hair_alpha, shine=hair[6]),
        "hairtip": maiden_hair(hair, hair_alpha, tips=True),
        "heart": glow_fill(heart, mix(heart, 0xFFFFFF, 0.7)),
        "bubble": glow_fill(mix(body[6], 0xFFFFFF, 0.55), 0xFFFFFF),
        "inner": inner,
    }
    if bloom is not None:
        brushes["bloom"] = glow_fill(bloom, mix(bloom, 0xFFFFFF, 0.6))
    brushes.update(extra or {})
    return Skin(brushes)


MOTHER_JELLY = [0x1A0826, 0x2E1044, 0x461C62, 0x602A80, 0x7E3CA0, 0xA05CC0, 0xC888E0]
MOTHER_HAIR = [0x1A0414, 0x2E0A24, 0x461236, 0x601C4A, 0x7C2A60, 0x9A3C78, 0xBC5A96]
BROOD_GREEN = [0x0E2A12, 0x1A4A20, 0x2A6A30, 0x3E8A44, 0x5AAA5A, 0x80CA80, 0xA8E8A0]


def maidens():
    """Матерь и три дочери — у каждой своя модель (п. 4.83) и свой окрас."""
    embryo = slime_flesh(BROOD_GREEN, 215, grad=0.6)
    embryo_core = nucleus(CORRUPT, 0xE080FF)
    # п. 4.88: у Матери своя модель (mother_parts) и окрас; её пузырь и щупальце
    entity_model("mother_of_slime", [p.epart() for p in mother_parts()], {"mother_of_slime": mother_skin()}, 512, 256)
    entity_model("slime_bubble", [p.epart() for p in bubble_parts()],
                 {"slime_bubble": Skin({"*": jelly_drop(0xE8A8F0, 190), "shine": glow_fill(0xFFFFFF, 0xFFFFFF)})}, 64, 32)
    bubble_film()
    frill = [mix(mix(c, 0xF0C8FF, 0.16), 0xFFA0DC, 0.3) for c in MOTHER_OPAL]
    tendril = Skin({"*": slime_flesh(MOTHER_OPAL, 205, grad=1.2, streak=0.8, gloss=0.8, iris=0.35),
                    "mound": slime_flesh(MOTHER_OPAL, 150, grad=0.4, ripples=True, iris=0.4),
                    "frill": slime_flesh(frill, 215, grad=0.5, gloss=0.6, iris=0.4),
                    "belly": slime_flesh([mix(c, 0xFFC8EC, 0.4) for c in MOTHER_OPAL], 215, grad=0.6, gloss=0.6, iris=0.3),
                    "sucker": sucker_brush(0xF4C0E4, 0x8A3A78),
                    "drop": jelly_drop(0xD8A8F0, 200),
                    "bud": glow_fill(0xFF6CC0, mix(0xFF6CC0, 0xFFFFFF, 0.6))})
    entity_model("slime_tendril", [p.epart() for p in tendril_parts()], {"slime_tendril": tendril}, 256, 128)

    acid = [0x1E2A06, 0x34460C, 0x4E6414, 0x6A8420, 0x8AA830, 0xAECC48, 0xD4EC70]
    caustic = maiden_skin(acid, [0x2A1C02, 0x4A3206, 0x6E4C0C, 0x947014, 0xB89420, 0xD8B634, 0xF0D458],
                          0xFFE860, 0x4A5A10, 0xE8FF60, glow_fill(0xD8F040, 0xFFFFA0), extra={
                              "spike": slime_flesh([mix(c, 0xF8FFB0, 0.35) for c in acid], 240, grad=0.6),
                              "sac": slime_flesh([0x3A3A06, 0x5A5A0C, 0x7E7E14, 0xA4A420, 0xC8C838, 0xE4E45C, 0xF8F890], 170,
                                                 grad=0.5, specks=3.0, speck=0xFFFFA0, glow_specks=True),
                              "crystal": glow_fill(0xE8FF70, 0xFFFFD0),
                              "claw": slime_flesh([mix(c, 0xFFFFC0, 0.25) for c in acid], 235, grad=0.4)})
    entity_model("slime_daughter_caustic", [p.epart() for p in maiden_parts("caustic")], {"slime_daughter_caustic": caustic}, 512, 256)

    mud = [0x0A0804, 0x161008, 0x22180E, 0x2E2214, 0x3A2C1A, 0x463620]
    algae = [0x0A1408, 0x142410, 0x1E3418, 0x2A4620, 0x385A2A, 0x4A7034, 0x608A44]
    mire = maiden_skin([0x14100A, 0x261E12, 0x3A2E1C, 0x504028, 0x685434, 0x846C44, 0xA48A5A], algae,
                       0x80F0C8, 0x6A3A1E, 0x8AD060, surface(mud, 1, 3), alpha=182, face_light=0.22, extra={
                           "moss": fur(MOSS), "weed": maiden_hair(algae, 225, tips=True), "mud": surface(mud, 2, 4),
                           # пряди мха на юбке: сплошные (рваный низ у каждого звена складывался в ряды), рваные — языки
                           "weed_drape": maiden_hair(algae, 225),
                           "reed": surface([0x1A2A0E, 0x284016, 0x38561E, 0x4A6E28, 0x5E8834, 0x78A444], 2, 3),
                           "cattail": surface([0x1E1008, 0x30180C, 0x442412, 0x5A3218, 0x704020, 0x88522C], 2, 3),
                           "lily": surface([0x123018, 0x1C4622, 0x285E2E, 0x387A3C, 0x4C964C, 0x68B264], 2, 3),
                           "lotus": glow_fill(0xF4C8E8, 0xFFF4FA), "lotus_core": glow_fill(0xFFE070, 0xFFFFD8),
                           # п. 4.93: икра — прозрачные шарики с тёмной точкой; грибы — светящиеся мятные шляпки
                           "spawn": jelly_drop(0x8CBC98, 120), "spawn_dot": surface([0x060804, 0x0C1008, 0x141A0E, 0x1E2614], 0, 2),
                           "stem": surface([0x6A6450, 0x8A8268, 0xA8A084, 0xC4BCA0, 0xDCD6BE], 2, 4), "cap": glow_fill(0x70D8B0, 0xD8FFF0)})
    entity_model("slime_daughter_mire", [p.epart() for p in maiden_parts("mire")], {"slime_daughter_mire": mire}, 512, 256)

    pink = [0x2A0818, 0x46102C, 0x641C44, 0x84305E, 0xA4487A, 0xC66898, 0xE494BC]
    brood = maiden_skin(pink, [0x3A2028, 0x5A3640, 0x7E505A, 0xA06C74, 0xC08C90, 0xDCAEAE, 0xF4D2CC],
                        0x9CE86A, 0x6A1A40, 0xFF7ABE, embryo, bloom=0xFF9AD0, face_light=0.2, extra={
                            "egg": slime_flesh([0x4A3A30, 0x6E5A4C, 0x947E6C, 0xB8A08C, 0xD6C2AC, 0xEEDCC8, 0xFCF2E4], 195, grad=0.4, specks=1.0,
                                               speck=0xFFFFFF),
                            "egg_core": slime_flesh(BROOD_GREEN, 235, grad=0.3),
                            "belly": slime_flesh([mix(c, 0xFFFFFF, 0.2) for c in pink], 100, grad=0.3, specks=1.5, speck=0xFFE8F4),
                            "embryo_core": nucleus(BROOD_GREEN, 0xFFE0F4),
                            "child": slime_flesh(BROOD_GREEN, 205, grad=0.5), "child_core": embryo_core,
                            "bloom_core": glow_fill(0xFFE890, 0xFFFFF0),
                            "petal": slime_flesh([mix(c, 0xFFD0E8, 0.3) for c in pink], 172, grad=0.1, streak=0.8, edge=False), "child_eye": surface([0x08040A, 0x10081A, 0x1C1028, 0x2A1A3A], 1, 2)})
    entity_model("slime_daughter_brood", [p.epart() for p in maiden_parts("brood")], {"slime_daughter_brood": brood}, 512, 256)


# --- Части Сердца Выводка и само Сердце (значки), Колыбель Матери (блок) ---

def brood_icons():
    acid = ramp_of(0xC8E040)
    ic = Icon(seed_of("caustic_drop"))
    ic.shape(lambda x, y: (acid, None) if (circ(x, y, 8, 10, 4.6) or poly(x, y, [(8, 1.6), (4.2, 8.6), (11.8, 8.6)])) else None)
    for (bx, by, r) in ((6.6, 10.6, 1.1), (9.4, 8.4, 0.8), (8.6, 12.2, 0.6)):
        ic.shape(lambda x, y, bx=bx, by=by, r=r: (acid, 5) if circ(x, y, bx, by, r) else None)
    ic.render("item/caustic_drop", glints=((6, 8, 0xFFFFE0),))

    mud, weed = ramp_of(0x7C6A34), ramp_of(0x4A7034)
    ic = Icon(seed_of("mire_knot"))

    def knot(x, y):
        if not circ(x, y, 8, 7.6, 5.4):
            return None
        band = math.sin((x - 8) * 0.9 + (y - 7.6) * 0.5) * math.cos((y - 7.6) * 0.8 - (x - 8) * 0.3)
        return (weed, None) if abs(band) < 0.22 else (mud, None)
    ic.shape(knot)
    ic.shape(lambda x, y: (weed, None) if 7.2 <= x <= 8.6 and 12.6 <= y <= 15.0 - abs(x - 7.9) and abs(x - 7.9 - (y - 12.6) * 0.25) < 0.8 else None)
    ic.render("item/mire_knot", glints=((6, 5, 0xE0D8B0),))

    pink, green = ramp_of(0xE070B0), ramp_of(0x5AAA5A)
    ic = Icon(seed_of("brood_seed"))
    ic.shape(lambda x, y: (pink, None) if ((x - 8) / 4.6) ** 2 + ((y - 8.6) / 6.0) ** 2 <= 1 else None)
    ic.shape(lambda x, y: (green, None) if circ(x, y, 8.4, 9.6, 2.2) or circ(x, y, 7.0, 11.2, 1.2) else None)
    ic.shape(lambda x, y: (CORRUPT, 1) if circ(x, y, 8.9, 9.2, 0.7) else None)
    ic.render("item/brood_seed", glints=((6, 5, 0xFFF0F8),))

    violet, core = ramp_of(0x7E3CA0), ramp_of(0x9CF070)
    ic = Icon(seed_of("brood_heart"))
    ic.shape(lambda x, y: (violet, None) if circ(x, y, 8, 8.6, 5.6) else None)
    ic.shape(lambda x, y: (core, None) if circ(x, y, 8.3, 8.9, 2.6) else None)
    ic.shape(lambda x, y: (core, 5) if circ(x, y, 7.8, 8.4, 1.0) else None)
    for (nx, ny, col) in ((3.4, 5.0, acid), (12.8, 5.4, mud), (8.2, 14.2, pink)):
        ic.shape(lambda x, y, nx=nx, ny=ny, col=col: (col, None) if circ(x, y, nx, ny, 1.7) else None)
    ic.render("item/brood_heart", glints=((6, 6, 0xF0E0FF), (9, 9, 0xF0FFE0)))


def mother_cradle():
    t = Tex(seed_of("block/mother_cradle_jelly"))
    slime_flesh(MOTHER_JELLY, 118, grad=1.0, streak=0.8, specks=2.0, speck=0xE8C8F8)("north", t, Tex(1), 0, 0, 16, 16, t.rnd)
    t.save("block/mother_cradle_jelly")
    t = Tex(seed_of("block/mother_cradle_core"))
    for yy in range(16):
        for xx in range(16):
            d = math.hypot(xx - 7.5, yy - 7.5)
            t.put(xx, yy, mix(0xB8FF60, 0x3CB01C, min(1, d / 3.6)))
    t.save("block/mother_cradle_core")
    m = Model({"particle": "arcanum:block/mother_cradle_jelly", "jelly": "arcanum:block/mother_cradle_jelly",
               "core": "arcanum:block/mother_cradle_core", "base": "arcanum:block/steadfast_masonry",
               "rune": "arcanum:block/ether_stone"}, render_type="minecraft:translucent")
    round_prism(m, 8, 8, 7, 0, 2, {f: "base" for f in SIDES} | {"up": "rune", "down": "base"}, cull=("down",))
    m.box((6, 5.5, 6), (10, 10.5, 10), "core", shade=False)
    m.elements[-1]["neoforge_data"] = GLOW
    m.box((4.5, 2, 4.5), (11.5, 3.5, 11.5), "jelly")
    m.box((3, 3.5, 3), (13, 12, 13), "jelly")
    m.box((4, 12, 4), (12, 14.5, 12), "jelly")
    m.box((5.5, 14.5, 5.5), (10.5, 15.6, 10.5), "jelly")
    for (a, b) in (((2.4, 2, 6), (3, 8, 7)), ((13, 2, 9), (13.6, 6, 10)), ((7, 2, 2.4), (8, 9, 3)), ((9, 2, 13), (10, 5, 13.6))):
        m.box(a, b, "jelly")
    for e in m.elements:  # кокон светится сам (в тёмном зале студень иначе гасил ядро до серого)
        if any(f["texture"] == "#jelly" for f in e["faces"].values()):
            e["neoforge_data"] = GLOW
    m.write("mother_cradle")


# --- Безмолвный Хор (п. 4.85): три голоса — три разные фигуры. Парящая мантия ярусами с лохмотьями-светом внизу,
#     широкие рукава, крылья из перьев-пластин (два звена), нимб-кольцо за головой, искры-кристаллы на орбите.
#     Глушитель — глубокий капюшон, лицо скрыто вуалью с печатью, крылья запахнуты вперёд как плащ, тёмный нимб-затмение,
#     ленты-обмотки с хвостами, посох-гаситель; Вестник — капюшон откинут, лицо-маска с открытым светящимся ртом, две пары
#     крыльев с «глазами», веер лучей над головой, изогнутый горн; Целитель — светлая, с длинными волосами и венком,
#     мягкие округлые крылья, хрустальная лира с поющими струнами. ---

def rbox(lo, hi, role, r, role2=None):
    """Скруглённый брусок: два бруска крестом — вертикальные рёбра срезаны, сечение восьмиугольное."""
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    r = min(r, (x1 - x0) / 3, (z1 - z0) / 3)
    return [gbox((x0 + r, y0, z0), (x1 - r, y1, z1), role), gbox((x0, y0, z0 + r), (x1, y1, z1 - r), role2 or role)]


def vring(cx, cy, z, r, n, size, role, depth=0.5, phase=0.0):
    """n кубиков по кругу радиуса r в плоскости x–y (нимб за головой)."""
    out = []
    for i in range(n):
        a = 2 * math.pi * (i / n + phase)
        x, y = cx + r * math.cos(a), cy + r * math.sin(a)
        out.append(gbox((x - size / 2, y - size / 2, z), (x + size / 2, y + size / 2, z + depth), role))
    return out


def feather_wing(name, pivot, x0, x1, top0, top1, len0, len1, n, z, role, covert, rot=(0, 0, 0), children=(), fan=(0, 20)):
    """Крыло из перьев (п. 4.91): n маховых перьев от корня x0 к краю x1, длина растёт от len0 к len1 (к середине
    края чуть длиннее — кромка дугой). Перо — пластина 0.3 со скруглённым узким кончиком, своя кость с осью у корня:
    перья расходятся веером (поворот по z от fan[0] у корня до fan[1] у края — наружу), соседние через одно сдвинуты по
    z и по высоте; на кости крыла — ряд кроющих перьев втрое короче (роль covert), верхний край выходит фестонами."""
    boxes, quills = [], []
    step = (x1 - x0) / n
    w = abs(step) * 1.6
    sgn = -1 if x1 < x0 else 1  # наружу у правого крыла (x < 0) — поворот по z +, у левого зеркало сменит знак
    for i in range(n):
        t = (i + 0.5) / n
        x = x0 + step * (i + 0.5)
        odd = i % 2
        top = top0 + (top1 - top0) * t + 0.12 * odd
        length = (len0 + (len1 - len0) * t) * (1 + 0.1 * math.sin(math.pi * t))
        zz = z + 0.14 * odd
        tip = min(1.8, length * 0.18)
        q = [gbox((x - w / 2, top - length + tip, zz), (x + w / 2, top + 0.2, zz + 0.3), role),
             gbox((x - w * 0.3, top - length, zz + 0.04), (x + w * 0.3, top - length + tip + 0.12, zz + 0.26), role)]
        ang = -sgn * (fan[0] + (fan[1] - fan[0]) * t)
        quills.append(GP(f"{name}_f{i}", (x, top, zz + 0.15), q, rot=(0, 0, round(ang, 1))))
        boxes.append(gbox((x - w * 0.36, top + 0.4 - length * 0.36, zz - 0.3), (x + w * 0.36, top + 0.4, zz - 0.04), covert))
    return GP(name, pivot, boxes, children=quills + list(children), rot=rot)


def voice_parts(voice):
    """Голос Хора (п. 4.85, проработан в п. 4.91): мантия из круглых ярусов — лиф, накидка с воротом,
    юбка-колокол в восемь ярусов с каймой; рукава-раструбы с круглой манжетой, кисть с большим пальцем; крылья из
    отдельных перьев с кроющими; предмет — своя кость с осью в кулаке: посох с завитком у Глушителя, длинная фанфара
    со стягом у Вестника, лира у Целительницы (в покое и в жестах предмет держит позу через ключи GenGeo)."""
    rnd = random.Random({"silencer": 851, "herald": 852, "healer": 853}[voice])

    def R4(lo, hi, role):
        return round4(lo, hi, role, st=0.03)

    def RXY(cx, cy, z0, z1, hw, hh, role):
        return round_xy(cx, cy, z0, z1, hw, hh, role, st=0.03)

    def STK(x, y, z, s, h, role):
        return stick(x, y, z, s, h, role, st=0.03)

    # ---------- мантия: лиф круглыми ярусами, накидка с воротом ----------
    tiers = (((-3.4, 14.0, -2.5), (3.4, 16.6, 2.5)), ((-3.9, 16.4, -2.7), (3.9, 19.0, 2.7)),
             ((-4.3, 18.8, -2.9), (4.3, 21.6, 2.9)), ((-4.6, 21.4, -2.8), (4.6, 23.5, 2.8)))
    body = [b for lo, hi in tiers for b in R4(lo, hi, "robe")]
    body += R4((-5.3, 22.3, -3.25), (5.3, 23.7, 3.25), "mantle") + R4((-4.3, 23.55, -2.75), (4.3, 24.3, 2.75), "mantle")
    # застёжки нет: светящийся медальон между двумя столами складывался в «∩», у Глушителя — в столбик «пуговиц»
    if voice == "silencer":  # ленты-обмотки по поясу и груди, на верхней — печать-замок (столы нет: с лентами — клетка)
        body += R4((-4.08, 16.0, -2.88), (4.08, 16.8, 2.88), "band") + R4((-4.48, 20.1, -3.08), (4.48, 20.9, 3.08), "band")
        body += RXY(0, 20.5, -3.32, -3.0, 0.78, 0.78, "seal")
    else:  # две столы от застёжки вниз — по ярусам лифа
        for x0, x1 in ((-1.2, -0.5), (0.5, 1.2)):
            for (y0, y1, hz) in ((14.2, 16.5, 2.5), (16.5, 18.9, 2.7), (18.9, 21.5, 2.9), (21.5, 22.5, 2.8)):
                body.append(gbox((x0, y0, -hz - 0.14), (x1, y1, -hz + 0.04), "stole"))

    # ---------- юбка-колокол: восемь круглых ярусов, кайма; лохмотья света по подолу ----------
    skirt = []
    for k in range(8):
        y1 = 14.4 - k * 1.725
        f = ((k + 0.5) / 8) ** 0.85
        hx, hz = 4.0 + 2.9 * f, 3.0 + 2.6 * f
        skirt += R4((-hx, y1 - 1.925, -hz), (hx, y1 + 0.1 if k else y1, hz), "gown")
    skirt += R4((-7.15, 0.3, -5.85), (7.15, 1.2, 5.85), "hem")
    if voice == "silencer":
        skirt += R4((-5.62, 7.3, -4.42), (5.62, 8.1, 4.42), "band")
    else:  # концы стол на верхнем ярусе — с острым концом; вышитая кайма над подолом
        for x0, x1 in ((-1.2, -0.5), (0.5, 1.2)):
            skirt.append(gbox((x0, 12.3, -3.3), (x1, 14.3, -3.1), "stole"))
            skirt.append(gbox((x0 + 0.15, 11.8, -3.27), (x1 - 0.15, 12.4, -3.12), "stole"))
        skirt += R4((-6.78, 2.6, -5.5), (6.78, 3.3, 5.5), "leaf" if voice == "healer" else "hem")
    hems = []
    spots = [(-3.9, -5.3, "z"), (0.3, -5.95, "z"), (4.1, -5.3, "z"), (-3.6, 5.3, "z"), (3.4, 5.3, "z"), (-7.25, 0.0, "x"), (7.25, 0.0, "x")]
    for i, (x, z, ax) in enumerate(spots):
        lo = -6.5 + rnd.uniform(0, 2.5)
        box = gbox((x - 1.1, lo, z), (x + 1.1, 1.2, z + 0.01), "tatter") if ax == "z" else gbox((x, lo, z - 1.1), (x + 0.01, 1.2, z + 1.1), "tatter")
        hems.append(GP(f"hem_{i}", (x, 1.2, z), [box]))
    if voice == "silencer":  # хвосты лент за спиной, концы «ласточкиным хвостом»
        for i, x in enumerate((-1.6, 1.4)):
            end = 5.4 + i * 1.4
            hems.append(GP(f"ribbon_{i}", (x, 16.6, 3.1), [gbox((x - 0.6, end, 3.1), (x + 0.6, 16.6, 3.16), "band"),
                                                            gbox((x - 0.6, end - 0.9, 3.1), (x - 0.12, end + 0.1, 3.16), "band"),
                                                            gbox((x + 0.12, end - 0.9, 3.1), (x + 0.6, end + 0.1, 3.16), "band")]))
    skirt_bone = GP("skirt", (0, 14, 0), skirt, children=hems)

    # ---------- голова ----------
    head_children = []
    face = [gbox((-2.1, 24.6, -2.8), (2.1, 30.4, 2.5), "face"), gbox((-2.6, 24.8, -2.2), (2.6, 30.3, 2.0), "skin"),
            gbox((-2.4, 24.7, -2.55), (2.4, 30.35, 2.3), "skin"), gbox((-1.4, 24.15, -2.45), (1.4, 24.9, 1.2), "skin")]
    if voice == "silencer":  # глубокий капюшон с каймой вокруг лица и острым кончиком назад, вуаль с круглой печатью
        head = ([gbox((-2.5, 24.4, -3.45), (2.5, 31.0, 3.0), "hood"), gbox((-3.3, 24.2, -2.6), (3.3, 31.4, 3.3), "hood_side"),
                 gbox((-2.95, 24.3, -3.1), (2.95, 31.7, 3.2), "hood_side")]
                + R4((-2.7, 31.2, -2.6), (2.7, 32.4, 3.0), "hood_side")
                + [gbox((-1.0, 32.0, 0.6), (1.0, 33.0, 3.1), "hood_side"), gbox((-0.7, 31.4, 2.8), (0.7, 32.6, 4.1), "hood_side"),
                   gbox((-0.45, 30.9, 3.9), (0.45, 31.9, 4.7), "hood_side")]
                + [gbox((-3.1, 30.7, -3.85), (3.1, 31.75, -3.05), "hood_rim"), gbox((-3.2, 24.3, -3.8), (-2.35, 30.9, -3.05), "hood_rim"),
                   gbox((2.35, 24.3, -3.8), (3.2, 30.9, -3.05), "hood_rim")]
                + [gbox((-2.3, 24.55, -3.7), (2.3, 27.2, -3.4), "veil"), gbox((-1.5, 23.5, -3.66), (1.5, 24.7, -3.38), "veil"),
                   gbox((-0.7, 22.8, -3.62), (0.7, 23.6, -3.36), "veil")]
                + RXY(0, 25.7, -3.86, -3.62, 0.62, 0.62, "seal"))
        halo = vring(0, 28.4, 3.6, 4.4, 20, 0.9, "halo", 0.5) + vring(0, 28.4, 3.75, 5.2, 24, 0.5, "halo_rim", 0.3, 0.02)
        head_children.append(GP("halo", (0, 28.4, 3.8), halo))
    elif voice == "herald":  # капюшон откинут, лицо-маска с открытым ртом, волосы шапкой, веер лучей над нимбом
        head = (face + R4((-2.85, 29.5, -2.95), (2.85, 31.2, 2.75), "hair") + R4((-2.2, 31.0, -2.3), (2.2, 31.8, 2.2), "hair")
                + [gbox((-2.75, 25.2, 1.3), (2.75, 29.8, 2.95), "hair")])
        halo = vring(0, 28.4, 3.6, 3.8, 16, 0.8, "halo", 0.5)
        rays = [GP(f"ray_{k}", (0, 28.4, 3.9), [gbox((-0.3, 32.6, 3.8), (0.3, 36.4 + (1.2 if k % 2 == 0 else 0), 4.1), "ray")],
                   rot=(0, 0, a)) for k, a in enumerate((-72, -48, -24, 0, 24, 48, 72))]
        head_children.append(GP("halo", (0, 28.4, 3.8), halo, children=rays))
    else:  # открытое лицо, волосы с прядями у лица, венок с цветами
        head = (face + R4((-2.9, 28.7, -3.0), (2.9, 31.2, 2.85), "hair") + R4((-2.25, 31.0, -2.35), (2.25, 31.75, 2.25), "hair")
                + [gbox((-2.95, 24.8, 1.0), (2.95, 29.6, 3.0), "hair"),
                   gbox((-3.05, 25.6, -1.7), (-2.55, 29.4, 1.6), "hair"), gbox((2.55, 25.6, -1.7), (3.05, 29.4, 1.6), "hair"),
                   gbox((-3.0, 22.6, -2.1), (-2.25, 26.0, -1.25), "hairtip"), gbox((2.25, 22.6, -2.1), (3.0, 26.0, -1.25), "hairtip")])
        wreath = ring_boxes(0, 30.6, 0, 3.05, 14, 0.85, "leaf", h=0.7, dy=0.2)
        wreath += [b for (x, z) in ((-2.4, -1.7), (2.3, -1.9), (0.0, -3.05), (-1.3, -2.75)) for b in ball(x, 31.3, z, 0.45, "flower")]
        head_children.append(GP("wreath", (0, 30.6, 0), wreath))
        halo = vring(0, 28.4, 3.4, 4.0, 22, 0.7, "halo", 0.4)
        head_children.append(GP("halo", (0, 28.4, 3.6), halo))
    # п. 4.105: лицо из деталей. Глушитель — две светящиеся миндалины в глубине капюшона (без белка), Вестник —
    # строгие брови и сомкнутые губы (горн у бедра), Целительница — мягкие брови и полуулыбка
    if voice == "silencer":
        head_children += eye_pair((-1.0, 28.7, -3.45), 0.95, 0.58, white=False, lash=0, flick=False, glint=0.34, glint2=False,
                                  pupil=(0.5, 0.45))
    elif voice == "herald":
        head_children += (eye_pair((-0.95, 27.35, -2.8), 1.15, 1.22, pupil=(0.4, 0.62)) + brow_pair((-1.0, 28.38, -2.8), 1.05, h=0.22, tilt=5)
                          + [mouth_kit((0, 25.5, -2.8), 0.72, smile=0.03, lower="lip_lo")])
    else:
        head_children += (eye_pair((-0.95, 27.0, -2.8), 1.15, 1.4, iris_h=0.9) + brow_pair((-1.0, 28.2, -2.8), 1.0, h=0.2, tilt=-8)
                          + [mouth_kit((0, 25.35, -2.8), 0.72, lower="lip_lo")])
    neck_children = [GP("head", (0, 24.6, 0), head, children=head_children)]
    if voice == "herald":  # откинутый капюшон на плечах
        neck_children.append(GP("hood_back", (0, 24.0, 2.0), R4((-3.4, 22.6, 1.6), (3.4, 25.8, 4.3), "hood_side")
                                + R4((-2.4, 23.4, 3.9), (2.4, 25.4, 4.9), "hood_side")))
    if voice == "healer":  # длинные волосы по спине — два звена, волной
        tip = GP("hairtip_0", (0, 18.0, 3.4), [gbox((-2.4, 13.4, 2.95), (2.4, 18.2, 3.95), "hairtip"),
                                                gbox((-1.6, 12.4, 3.05), (1.6, 13.6, 3.85), "hairtip")])
        neck_children.append(GP("hair_0", (0, 25.0, 3.2), [gbox((-2.8, 18.0, 2.8), (2.8, 25.0, 3.9), "hair"),
                                                            gbox((-2.5, 20.5, 3.7), (2.5, 24.4, 4.2), "hair")], children=[tip]))
    neck = GP("neck", (0, 24.0, 0), [gbox((-1.2, 23.6, -1.1), (1.2, 25.0, 1.1), "skin")], children=neck_children)

    # ---------- руки: плечо-буф, рукав-раструб с круглой манжетой, кисть с большим пальцем ----------
    def arm():
        fingers = [gbox((-5.95, 8.5, -0.85), (-5.5, 9.9, -0.4), "hand"), gbox((-5.45, 8.2, -0.85), (-5.0, 9.9, -0.4), "hand"),
                   gbox((-4.95, 8.45, -0.85), (-4.62, 9.9, -0.4), "hand"), gbox((-4.8, 9.3, -0.95), (-4.35, 10.7, -0.45), "hand")]
        hand = GP("hand_r", (-5.3, 12.0, 0), R4((-6.0, 9.7, -0.95), (-4.6, 12.1, 0.95), "hand") + fingers)
        sleeve = (R4((-6.55, 15.0, -1.85), (-4.25, 18.6, 1.85), "robe") + R4((-6.95, 11.9, -2.2), (-3.85, 15.2, 2.2), "robe")
                  + R4((-7.15, 11.3, -2.42), (-3.65, 12.2, 2.42), "cuff"))
        fore = GP("forearm_r", (-5.4, 18.2, 0), sleeve, children=[hand])
        return GP("arm_r", (-4.6, 23.4, 0), R4((-6.35, 17.9, -1.65), (-4.05, 23.6, 1.65), "robe")
                  + R4((-7.0, 21.7, -2.15), (-3.6, 24.3, 2.15), "mantle") + R4((-6.3, 24.1, -1.6), (-4.3, 24.75, 1.6), "mantle"),
                  children=[fore])

    arm_r, arm_l = arm(), mirror_gp(arm(), "arm_l")
    hand_r, hand_l = arm_r.children[0].children[0], arm_l.children[0].children[0]
    if voice == "silencer":  # посох-гаситель: круглое древко сквозь кулак, узел, завиток наружу, в завитке — печать-шар
        sx, sz = -5.3, 0.05
        staff = ([gbox((sx - 0.33, -3.6, sz - 0.35), (sx + 0.33, 25.0, sz + 0.35), "wood"),
                  gbox((sx - 0.22, -4.4, sz - 0.22), (sx + 0.22, -3.5, sz + 0.22), "metal")]
                 + [gbox((sx - 0.45, y, sz - 0.47), (sx + 0.45, y + 0.5, sz + 0.47), "metal") for y in (2.6, 17.4)]
                 + R4((sx - 0.75, 24.3, sz - 0.75), (sx + 0.75, 25.8, sz + 0.75), "metal")
                 + [gbox((sx - 0.3, 25.7, sz - 0.3), (sx + 0.3, 26.6, sz + 0.3), "metal")])
        cx, cy, r = sx - 1.55, 27.3, 1.6
        for k in range(12):
            ang = math.radians(-30 + k * 25)
            s = 0.42 - k * 0.013
            px, py = cx + r * math.cos(ang), cy + r * math.sin(ang)
            staff.append(gbox((px - s, py - s, sz - s), (px + s, py + s, sz + s), "metal"))
        staff += ball(cx, 27.1, sz, 0.55, "seal")
        hand_r.children.append(GP("staff", (-5.3, 10.8, 0.05), staff))
    if voice == "herald":  # длинная фанфара вперёд от кулака: мундштук, узлы, раструб с огнём; под трубой — стяг
        hx, hy = -5.3, 10.6
        horn = ([gbox((hx - 0.26, hy - 0.26, -9.2), (hx + 0.26, hy + 0.26, 4.6), "brass")]
                + RXY(hx, hy, 4.4, 5.1, 0.5, 0.5, "brass")
                + [b for z0 in (1.6, -3.4) for b in RXY(hx, hy, z0 - 0.45, z0, 0.48, 0.48, "brass")]
                + RXY(hx, hy, -9.9, -9.0, 0.62, 0.62, "brass") + RXY(hx, hy, -10.7, -9.8, 0.95, 0.95, "brass")
                + RXY(hx, hy, -11.4, -10.6, 1.35, 1.35, "brass") + RXY(hx, hy, -11.9, -11.3, 1.75, 1.75, "brass")
                + RXY(hx, hy, -11.95, -11.6, 1.3, 1.3, "horn_glow"))
        banner = GP("banner", (hx, hy - 0.3, -5.5), [gbox((hx - 0.06, hy - 4.6, -7.6), (hx + 0.06, hy - 0.2, -3.4), "banner"),
                                                     gbox((hx - 0.06, hy - 5.6, -7.6), (hx + 0.06, hy - 4.5, -6.1), "banner"),
                                                     gbox((hx - 0.06, hy - 5.6, -4.9), (hx + 0.06, hy - 4.5, -3.4), "banner")])
        hand_r.children.append(GP("horn", (hx, hy, 0.05), horn, children=[banner]))
    if voice == "healer":  # лира в левой руке: панцирь-резонатор в кулаке, изогнутые рога, перекладина, пять струн
        lx, ly, lz = 5.3, 10.8, 0.05
        lyre = (RXY(lx, ly + 1.3, lz - 0.4, lz + 0.4, 2.0, 1.2, "gold") + RXY(lx, ly + 1.2, lz - 0.62, lz - 0.36, 0.55, 0.55, "gem")
                + [gbox((lx - 2.35, ly + 7.5, lz - 0.28), (lx + 2.35, ly + 8.05, lz + 0.28), "gold")])
        for dx, dy in ((1.6, 2.4), (2.1, 3.5), (2.4, 4.7), (2.4, 5.9), (2.1, 7.0), (1.95, 7.9), (2.25, 8.7), (2.75, 9.3)):
            for sg in (-1, 1):
                lyre += STK(lx + sg * dx, ly + dy, lz, 0.34, 0.62, "gold")
        lyre += ball(lx - 2.75, ly + 9.55, lz, 0.38, "gem") + ball(lx + 2.75, ly + 9.55, lz, 0.38, "gem")
        strings = [gbox((lx + dx - 0.07, ly + 2.3, lz - 0.07), (lx + dx + 0.07, ly + 7.6, lz + 0.07), "string") for dx in (-1.2, -0.6, 0.0, 0.6, 1.2)]
        hand_l.children.append(GP("lyre", (lx, ly, lz), lyre, children=[GP("strings", (lx, ly + 5.0, lz), strings)]))

    # ---------- крылья из перьев, два звена; у Глушителя запахнуты вперёд ----------
    if voice == "silencer":
        tip = feather_wing("wingtip_r", (-11.0, 14.0, 2.8), -11.0, -15.5, 26.0, 22.0, 21.0, 19.0, 4, 2.8, "feather", "covert",
                           rot=(0, -35, 0), fan=(12, 24))
        wing = feather_wing("wing_r", (-2.4, 22.0, 2.8), -2.4, -11.0, 25.0, 26.5, 15.0, 20.5, 6, 2.8, "feather", "covert",
                            rot=(0, -20, 0), children=[tip], fan=(0, 12))
        wings = side(wing)
    elif voice == "herald":
        tip = feather_wing("wingtip_r", (-14.0, 22.0, 2.8), -14.0, -19.0, 33.0, 35.0, 15.0, 18.0, 4, 2.8, "feather_eye", "covert",
                           rot=(0, 15, -8), fan=(22, 40))
        wing = feather_wing("wing_r", (-2.4, 22.0, 2.8), -2.4, -14.0, 27.0, 31.0, 12.0, 16.5, 7, 2.8, "feather", "covert",
                            rot=(0, 22, 0), children=[tip], fan=(0, 20))
        wing2 = feather_wing("wing2_r", (-2.4, 18.0, 3.05), -2.4, -11.0, 18.0, 16.0, 13.0, 11.0, 6, 3.05, "feather2", "covert",
                             rot=(0, 38, 0), fan=(4, 30))
        wings = side(wing) + side(wing2)
    else:
        tip = feather_wing("wingtip_r", (-10.0, 20.0, 2.8), -10.0, -13.0, 27.5, 25.0, 13.0, 11.0, 3, 2.8, "feather", "covert",
                           rot=(0, 18, 0), fan=(18, 32))
        wing = feather_wing("wing_r", (-2.4, 22.0, 2.8), -2.4, -10.0, 27.0, 28.5, 14.0, 15.5, 6, 2.8, "feather", "covert",
                            rot=(0, 30, 0), children=[tip], fan=(0, 16))
        wing2 = feather_wing("wing2_r", (-2.4, 17.0, 3.05), -2.4, -9.0, 16.5, 15.0, 9.0, 8.0, 5, 3.05, "feather2", "covert",
                             rot=(0, 44, 0), fan=(4, 26))
        wings = side(wing) + side(wing2)

    torso = GP("torso", (0, 14, 0), body, children=[neck, arm_r, arm_l] + wings)
    mote_role = {"silencer": "mote", "herald": "mote", "healer": "petal"}[voice]
    motes = GP("motes", (0, 20, 0), ring_boxes(0, 20, 0, 7.5, 6, 0.8, mote_role, h=1.2, dy=1.5), floating=True)
    return [GP("root", (0, 0, 0), children=[torso, skirt_bone, motes])]


def light_tatters(pal, glow):
    """Лохмотья света (п. 4.85): полосы разной длины, к низу светлее и прозрачнее, светятся вполсилы."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face in ("up", "down"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        for i in range(W):
            length = rnd.randint(max(1, H // 3), H) if i % 2 == 0 else length
            for j in range(length):
                v = j / max(1, H - 1)
                a = int(235 - 175 * v)
                c = pal[min(len(pal) - 1, int(v * len(pal)))]
                t.fput(X + i, Y + j, c, a)
                if v > 0.3:
                    g.fput(X + i, Y + j, mix(glow, 0x000000, 0.35 + 0.5 * (1 - v)))
    return brush


def feather_brush(pal, alpha=255, eyespot=None, glow_tips=None):
    """Крыло — плоская пластина перьев: столбцы перьев по 2 пикселя (через одно светлее), тёмный стержень, кончики
    рваные (прозрачные зубцы снизу), к корню темнее; eyespot — «глаз» на пере (светится); glow_tips — светлые кончики."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face in ("up", "down"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        n = len(pal)
        col_w = 2 * t.k
        for i in range(W):
            col = i // col_w
            ragged = H - rnd.randrange(0, max(1, H // 5)) if i % col_w == 0 else None
            cut = ragged if ragged is not None else cut
            base = 2.6 + (0.8 if col % 2 else 0) + rnd.uniform(-0.3, 0.3)
            for j in range(cut):
                v = j / max(1, H - 1)
                k = base + (v - 0.5) * 0.8 + BAYER[j % 2, i % 2] * 0.3
                if i % col_w == 0:
                    k -= 1.2  # стержень
                c = pal[int(max(0, min(n - 1, round(k))))]
                gl = None
                if glow_tips is not None and j >= cut - 2 * t.k:
                    c, gl = glow_tips, mix(glow_tips, 0x000000, 0.4)
                if eyespot is not None:
                    cx, cy = W * 0.55, H * 0.42
                    e = ((i - cx) / (W * 0.16)) ** 2 + ((j - cy) / (H * 0.09)) ** 2
                    if e < 1.0:
                        if e < 0.2:
                            c, gl = 0x0A0608, None
                        elif e < 0.45:
                            c, gl = mix(eyespot, 0xFFFFFF, 0.5), mix(eyespot, 0xFFFFFF, 0.3)
                        else:
                            c, gl = eyespot, mix(eyespot, 0x000000, 0.3)
                t.fput(X + i, Y + j, c, alpha)
                if gl is not None:
                    g.fput(X + i, Y + j, gl)
    return brush


def quill_brush(pal, glow_tip=None, eyespot=None, alpha=255):
    """Отдельное перо (п. 4.91): тёмный стержень посередине, опахало к краям светлее, косые бородки «ёлочкой», к корню
    темнее, по краю тень (соседние перья читаются раздельно); glow_tip — светящийся кончик; eyespot — «глаз» в нижней
    трети пера (у Вестника)."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        n = len(pal)
        if face in ("up", "down") or W < 3:
            for i in range(W):
                for j in range(H):
                    t.fput(X + i, Y + j, pal[2 + (i + j) % 2], alpha)
            return
        cx = (W - 1) / 2
        jit = rnd.uniform(-0.3, 0.3)
        for i in range(W):
            d = abs(i - cx) / max(0.5, cx)
            for j in range(H):
                v = j / max(1, H - 1)
                k = 1.9 + jit + v * 1.9 + d * 0.6
                if d > 0.2 and (j + int(abs(i - cx))) % 3 == 0:
                    k += 0.6  # бородки
                if abs(i - cx) < 0.75:
                    k = 0.8 + v * 1.6  # стержень
                elif d > 0.85:
                    k -= 0.7
                c = pal[int(max(0, min(n - 1, round(k))))]
                gl = None
                if glow_tip is not None and v > 0.8:
                    f = (v - 0.8) / 0.2
                    c = mix(c, glow_tip, 0.4 + 0.5 * f)
                    gl = mix(glow_tip, 0x000000, 0.5 - 0.3 * f)
                if eyespot is not None:
                    e = ((i - cx) / max(1.3, W * 0.42)) ** 2 + ((j - H * 0.72) / max(2.0, H * 0.08)) ** 2
                    if e < 0.22:
                        c, gl = 0x0A0608, None
                    elif e < 0.5:
                        c = gl = mix(eyespot, 0xFFFFFF, 0.45)
                    elif e < 1.0:
                        c, gl = eyespot, mix(eyespot, 0x000000, 0.3)
                t.fput(X + i, Y + j, c, alpha)
                if gl is not None:
                    g.fput(X + i, Y + j, gl)
    return brush


def gown_cloth(pal, lo=2, hi=3):
    """Юбка-колокол из ярусов (п. 4.91): складки широкие и мягкие, без случайного сдвига и пятен — у cloth на узких
    ярусах полоски складок с шагом в полтора пикселя вместе со ступеньками ярусов складывались в клетку."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = x * K, y * K, w * K, h * K
        ys, xs = np.mgrid[0:H, 0:W]
        hm = np.sin(xs * (2 * math.pi / (5 * K))) * 0.3
        albedo = rnd_field(rnd, W, H, 0.08)
        paint_lit(t, X, Y, hm, albedo, pal, lo, hi, strength=1.0, wrap=False)
    return brush


def hush_hood(eye, rim):
    """Глубина капюшона Глушителя (п. 4.91): вся грань тёмная, по верху тонкая кайма, два светящихся глаза строго
    симметрично (у hood_face на грани шириной 5 левый глаз уходил под кайму — читался «циклоп»)."""
    def fn(t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        for j in range(H):
            for i in range(W):
                t.fput(X + i, Y + j, rim if j < K // 2 else 0x08060C, 255)
        # п. 4.105: глаза — детали набора лица (миндалины моргают), квадраты 2×2 читались экраном робота
    return fn


def hollow(color):
    """Нижняя грань — тёмная глубина (п. 4.91): устье рукава-раструба; иначе круглая манжета у вытянутой вперёд руки
    читалась золотой тарелкой."""
    def fn(t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                t.put(xx, yy, color)
    return on_faces(("down",), fn)


def banner_brush(pal, trim, sigil):
    """Стяг фанфары (п. 4.91): ткань с золотой каймой по краю и светящимся кольцом-глазом посередине."""
    base = cloth(pal)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face not in ("left", "right"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        cx, cy = (W - 1) / 2, min(H * 0.45, (W - 1) / 2 + 2)
        for i in range(W):
            for j in range(H):
                d = math.hypot(i - cx, j - cy)
                if i < 1 or i >= W - 1 or j < 1:
                    t.fput(X + i, Y + j, trim, 255)
                elif d < 1.0:
                    t.fput(X + i, Y + j, sigil, 255)
                    g.fput(X + i, Y + j, sigil)
                elif 1.8 <= d < 2.8 and H > 6:
                    t.fput(X + i, Y + j, trim, 255)
                    g.fput(X + i, Y + j, mix(trim, 0x000000, 0.35))
    return brush


def herald_face(skin_pal, eye, mouth):
    """Лицо Вестника: бледная маска. п. 4.105: глаза, брови и рот — детали набора лица; узкие светящиеся щёлки
    и рот-«о» читались сонной гримасой."""
    return layered(slime_flesh(skin_pal, 255, grad=0.5), blush3d(skin_pal[6], [(0, 26.3)], 0.18, 0.22, 0.45))


def voice_skin(voice):
    if voice == "silencer":
        robe = [0x22283A, 0x343C52, 0x4A546C, 0x646E88, 0x8490A8, 0xA8B4CA, 0xCED8E8]
        c = cloth(robe)
        return Skin({
            "*": c, "robe": c, "mantle": surface(robe, 3, 4), "hem": surface(robe, 2, 3), "tatter": light_tatters([0x646E88, 0x8490A8, 0xA8B4CA, 0xCED8E8, 0xEEF4FF], 0xB8C4E0),
            "stole": glow_fill(0x7A88A8, 0xA8B8D8), "band": cloth([0x14161E, 0x1E2230, 0x2A3042, 0x383F56, 0x484F68, 0x5C647E, 0x727A94]),
            "hood": layered(cloth(robe), on_faces(("front",), hush_hood(0xCFE8FF, robe[4]))), "hood_side": cloth(robe),
            **eye_skin(0xA8D8FF, pupil=0xF4FCFF, glow=True, pupil_glow=True),
            "veil": cloth([0x8C96AA, 0xA4AEC0, 0xBAC2D2, 0xCED6E2, 0xE0E6EE, 0xF0F4F8, 0xFFFFFF]),
            "seal": glow_fill(0x6A58A8, 0xB8A8F0), "skin": surface([0x3A3E4A, 0x4E5260, 0x646876, 0x7A7E8C, 0x9094A2, 0xA6AAB8], 2, 3),
            "hand": surface([0x5A5E6C, 0x707482, 0x868A98, 0x9CA0AE, 0xB2B6C4, 0xC8CCD8], 2, 3),
            "cuff": layered(surface(robe, 4, 5), hollow(0x2A3042)), "gown": gown_cloth(robe),
            "halo": glow_fill(0x2A2438), "halo_rim": glow_fill(0xB8C4E0, 0xEEF4FF),
            "feather": quill_brush([0x2E3446, 0x444C62, 0x5E6880, 0x7A869E, 0x98A4BA, 0xB8C2D6, 0xDCE2EE], glow_tip=0xCFE0FF),
            "covert": quill_brush([0x444C62, 0x5E6880, 0x7A869E, 0x98A4BA, 0xB8C2D6, 0xDCE2EE, 0xF0F4FA]),
            "hood_rim": surface(robe, 4, 5),
            "wood": surface(HANDLE, 2, 3), "metal": surface(SILVERY, 2, 4), "mote": glow_fill(0xB8C4E0, 0xFFFFFF),
        })
    if voice == "herald":
        robe = [0x1A0E24, 0x2C183C, 0x402452, 0x56306C, 0x704288, 0x8E5AA6, 0xB27CC6]
        c = cloth(robe)
        return Skin({
            "*": c, "robe": c, "mantle": surface(robe, 3, 4), "hem": surface(BRASS, 2, 4), "tatter": light_tatters([0x56306C, 0x704288, 0x8E5AA6, 0xB27CC6, 0xE0B0FF], 0xD090FF),
            "stole": glow_fill(0xD8A040, 0xFFE090), "hood_side": cloth(robe), "hair": maiden_hair([0x0E0812, 0x1A1022, 0x281834, 0x382248,
                                                                                                    0x4A2E5E, 0x5E3A74, 0x76488E], 255),
            "face": herald_face([0x4A4256, 0x625A70, 0x7C748A, 0x968EA4, 0xB0A8BE, 0xC8C0D6, 0xE0D8EE], 0xF0C0FF, 0xFFE8FF),
            **eye_skin(0xC27AF0, white=0xECE4F6, pupil=0x1C0A2A, lash=0x0E0812, brow=0x281834, lips=0x5A4266, lower=0x8A7898, glow=True),
            "skin": surface([0x4A4256, 0x625A70, 0x7C748A, 0x968EA4, 0xB0A8BE, 0xC8C0D6], 2, 3),
            "hand": surface([0x4A4256, 0x625A70, 0x7C748A, 0x968EA4, 0xB0A8BE, 0xC8C0D6], 2, 3),
            "cuff": layered(surface(BRASS, 2, 4), hollow(0x2C183C)), "gown": gown_cloth(robe),
            "halo": glow_fill(0xD8A0FF, 0xFFF0FF), "ray": glow_fill(0xE8C0FF, 0xFFFFFF),
            "feather": quill_brush([0x1E1228, 0x301C40, 0x46285A, 0x5E3678, 0x7A4A96, 0x9A64B4, 0xC08AD4]),
            "feather_eye": quill_brush([0x1E1228, 0x301C40, 0x46285A, 0x5E3678, 0x7A4A96, 0x9A64B4, 0xC08AD4], glow_tip=0xFFC850),
            "feather2": quill_brush([0x1E1228, 0x301C40, 0x46285A, 0x5E3678, 0x7A4A96, 0x9A64B4, 0xC08AD4], glow_tip=0xE0B0FF),
            "covert": quill_brush([0x301C40, 0x46285A, 0x5E3678, 0x7A4A96, 0x9A64B4, 0xC08AD4, 0xE0B8F0]),
            "banner": banner_brush(robe, 0xE0B050, 0xFFE8FF),
            "brass": surface(BRASS, 2, 4), "horn_glow": glow_fill(0xF0C0FF, 0xFFFFFF), "mote": glow_fill(0xD090FF, 0xFFF0FF),
        })
    robe = [0x6A786C, 0x86968A, 0xA4B2A6, 0xC0CCC0, 0xD8E2D6, 0xEAF2E8, 0xFAFFF8]
    c = cloth(robe)
    hair = [0x5A4A2A, 0x7A663A, 0x9A824C, 0xBAA066, 0xD4BC84, 0xE8D4A4, 0xF8ECC8]
    return Skin({
        "*": c, "robe": c, "mantle": surface(robe, 3, 4), "hem": surface(GOLD, 2, 4), "tatter": light_tatters([0xA4B2A6, 0xC0CCC0, 0xD8F4E0, 0xEAFFF0, 0xFFFFFF], 0x8EE0B0),
        "stole": glow_fill(0x8EE0B0, 0xD0FFE4), "face": maiden_face([0x8A7A70, 0xA8968A, 0xC4B2A4, 0xDCCABC, 0xEEDED0, 0xF8EEE4, 0xFFF8F0], 255,
                                                                   0x9CF0C0, 0xC07A80, cheek=(1.35, 26.05), nose=26.2),
        **eye_skin(0x4CC890, white=0xFAF6F0, pupil=0x0C2A1C, lash=0x5A4020, brow=0x9A7A44, lips=0xC0707A, lower=0xE0A0A4),
        "skin": surface([0x8A7A70, 0xA8968A, 0xC4B2A4, 0xDCCABC, 0xEEDED0, 0xF8EEE4], 2, 3),
        "hand": surface([0x8A7A70, 0xA8968A, 0xC4B2A4, 0xDCCABC, 0xEEDED0, 0xF8EEE4], 2, 3),
        "cuff": layered(surface(GOLD, 2, 4), hollow(0x86968A)), "gown": gown_cloth(robe),
        "hair": maiden_hair(hair, 255, shine=hair[6]), "hairtip": maiden_hair(hair, 255, tips=True),
        "leaf": surface([0x1E4A22, 0x2C6430, 0x3E7E40, 0x529A52, 0x6AB466, 0x88CC80], 2, 3), "flower": glow_fill(0xFFB8E0, 0xFFF4FA),
        "halo": glow_fill(0xFFF0B0, 0xFFFFFF), "gold": surface(GOLD, 2, 4), "gem": glow_fill(0x8EE0B0, 0xE8FFF0),
        "string": glow_fill(0xC8FFE0, 0xFFFFFF),
        "feather": quill_brush([0x8A9A8E, 0xA6B6A8, 0xC2D0C2, 0xD8E4D6, 0xE8F0E6, 0xF4FAF2, 0xFFFFFF], glow_tip=0xB8FFD8),
        "feather2": quill_brush([0x8A9A8E, 0xA6B6A8, 0xC2D0C2, 0xD8E4D6, 0xE8F0E6, 0xF4FAF2, 0xFFFFFF], glow_tip=0xFFD0EC),
        "covert": quill_brush([0xA6B6A8, 0xC2D0C2, 0xD8E4D6, 0xE8F0E6, 0xF4FAF2, 0xFFFFFF, 0xFFFFFF]),
        "petal": glow_fill(0xFFC8E8, 0xFFF4FA),
    })


def choir_voices():
    for voice in ("silencer", "herald", "healer"):
        entity_model(f"choir_{voice}", [p.epart() for p in voice_parts(voice)], {f"choir_{voice}": voice_skin(voice)}, 256, 256)


def choir_icons():
    """Отзвуки (п. 4.85): сфера звука цвета голоса с кольцом вокруг и светлым ядром; Колокольчик — хрустальный колокол."""
    for name, color in (("hush_echo", 0xB8C4E0), ("whisper_echo", 0xB070E0), ("hymn_echo", 0x8EE0B0)):
        pal = ramp_of(color)
        ic = Icon(seed_of(name))
        ic.shape(lambda x, y, pal=pal: (pal, None) if ring_at(x, y, 8, 8, 5.4, 6.6) else None)
        ic.shape(lambda x, y, pal=pal: (pal, None) if circ(x, y, 8, 8, 4.0) else None)
        ic.shape(lambda x, y, pal=pal: (pal, 5) if circ(x, y, 7.4, 7.4, 1.6) else None)
        ic.render(f"item/{name}", glints=((6, 6, 0xFFFFFF), (12, 4, mix(color, 0xFFFFFF, 0.6))))
    glass, gold = ramp_of(0xC8B8F0), GOLD
    ic = Icon(seed_of("choir_bell"))
    ic.shape(lambda x, y: (gold, None) if 7.2 <= x <= 8.8 and 1.4 <= y <= 4.0 else None)
    ic.shape(lambda x, y: (gold, None) if ring_at(x, y, 8, 2.2, 1.2, 2.0) and y < 2.6 else None)
    ic.shape(lambda x, y: (glass, None) if 4.0 <= y <= 12.6 and abs(x - 8) <= 2.2 + (y - 4.0) * 0.36 + (0.9 if y > 11.4 else 0) else None)
    ic.shape(lambda x, y: (gold, None) if 12.0 <= y <= 13.2 and abs(x - 8) <= 6.1 else None)
    ic.shape(lambda x, y: (gold, None) if circ(x, y, 8, 14.2, 1.2) else None)
    ic.render("item/choir_bell", glints=((6, 6, 0xFFFFFF), (9, 9, 0xF0E8FF)))


def choir_lectern():
    """Аналой Хора: каменное основание и ножка, наклонная доска с раскрытой книгой песен (строки светятся)."""
    t = Tex(seed_of("block/choir_lectern_book"))
    for yy in range(16):
        for xx in range(16):
            edge = xx in (0, 15) or yy in (0, 15)
            spine = xx in (7, 8)
            c = 0x4A2A3A if edge else 0x2A1A22 if spine else 0xEDE4D0 if (xx + yy) % 7 else 0xE2D8C2
            t.put(xx, yy, c)
    for row in range(3, 14, 2):
        for side in ((2, 6), (9, 13)):
            for xx in range(side[0], side[1] + (row % 4 == 1)):
                t.put(xx, row, 0x8E6ACC if (xx + row) % 5 else 0xB89AE8)
    t.save("block/choir_lectern_book")
    m = Model({"particle": "arcanum:block/steadfast_masonry", "stone": "arcanum:block/steadfast_masonry",
               "ether": "arcanum:block/ether_stone", "book": "arcanum:block/choir_lectern_book",
               "gold": "arcanum:block/crucible_brass"}, render_type="minecraft:cutout")
    round_prism(m, 8, 8, 5, 0, 2, {f: "stone" for f in SIDES} | {"up": "ether", "down": "stone"}, cull=("down",))
    m.box((6, 2, 6), (10, 10.5, 10), "stone")
    m.box((5.5, 4.5, 5.5), (10.5, 5.5, 10.5), "gold")
    m.box((4, 10.5, 4), (12, 11.5, 12), "gold")
    m.box((1.5, 11.5, 3), (14.5, 12.5, 13), "stone", rot=("x", -22.5, (8, 12, 8)))
    m.box((2, 12.5, 3.5), (14, 13.2, 12.5), {f: "book" if f == "up" else "gold" for f in SIDES + ("up", "down")}, rot=("x", -22.5, (8, 12, 8)))
    m.elements[-1]["neoforge_data"] = GLOW
    m.write("choir_lectern")


# --- Ткач Миров (п. 4.87): парящая звёздная мантия, подол распускается в золотые нити; тонкий стан с кушаком и
#     круглым самоцветом-ядром; капюшон с безликой маской о трёх глазах; нимб с веером веретён; четыре руки — верхние
#     с длинными пальцами (в правой челнок), нижние с веретёнами; за спиной — кольцевой станок: вращается внешнее
#     кольцо с шишками, внутри — только вертикальные нити основы, внизу — полотно саржи (полосы в одну сторону);
#     веретёна на орбите. Никаких решёток и крестов: нити только параллельные. ---

def star_cloth(pal, star, density=0.010, base=None):
    """Ткань-ночь: складки cloth (или своя основа base) и редкие светящиеся искры-звёзды."""
    base = base or cloth(pal)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        X, Y, W, H = _full(t, x, y, w, h)
        for _ in range(max(1, int(W * H * density))):
            i, j = rnd.randrange(W), rnd.randrange(H)
            t.fput(X + i, Y + j, star)
            g.fput(X + i, Y + j, mix(star, 0x000000, 0.35))
    return brush


def twill(dark, light, line, glow=None):
    """Саржа: диагональные полосы в одну сторону (никогда крест-накрест), золотая нить светится вполсилы."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                d = (i + j) % 4
                t.fput(X + i, Y + j, line if d == 0 else light if d == 1 else dark)
                if d == 0 and glow:
                    g.fput(X + i, Y + j, glow)
    return brush


def yarn_brush(pal):
    """Намотанная пряжа: горизонтальные витки через один светлее, светится."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            row = pal[-1] if j % 3 == 0 else pal[-2] if j % 3 == 1 else pal[-3]
            for i in range(W):
                c = mix(row, pal[0], 0.25) if (i + j // 3) % 5 == 0 else row
                t.fput(X + i, Y + j, c)
                g.fput(X + i, Y + j, mix(c, 0x000000, 0.45))
    return brush


def hood_dark(rim):
    """Глубина капюшона за маской: тёмная, с каймой ткани по краю."""
    def fn(t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                t.put(xx, yy, rim if xx in (x, x + w - 1) or yy == y else 0x07050E)
    return fn


def gem_dot(color):
    """Светящаяся бусина посередине грани (шишки кольца станка)."""
    def fn(t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        r = max(1, min(W, H) // 4)
        cx, cy = X + W // 2, Y + H // 2
        for j in range(-r, r):
            for i in range(-r, r):
                if (i + 0.5) ** 2 + (j + 0.5) ** 2 <= r * r:
                    t.fput(cx + i, cy + j, color)
                    g.fput(cx + i, cy + j, color)
    return fn


WEAVER_LOOM_R = 10.2
WEAVER_LOOM_Y = 20.0


def weaver_parts():
    """Ткач Миров (п. 4.87, проработан в п. 4.92): парящая звёздная мантия — юбка-колокол в восемь круглых ярусов с
    золотой каймой и тёмной нижней юбкой, клин-фартук из саржи, подол распускается в нити с бусинами; лиф круглыми
    ярусами, кушак, ядро-самоцвет в золотой оправе с венцом бусин; на плечах — золотые катушки с пряжей; капюшон с
    каймой и острым кончиком, круглая золотая маска с тремя круглыми глазами, нимб с веером веретён; четыре руки —
    верхние в рукавах-раструбах (тёмное устье), нижние тёмные с веретёнами (пряслице и круглый початок пряжи); челнок —
    лодочка, сужается к золотым остриям; кольцевой станок — кольцо плотнее, шишки-самоцветы круглые."""
    rnd = random.Random(487)

    def R4(lo, hi, role):
        return round4(lo, hi, role, st=0.03)

    def RXY(cx, cy, z0, z1, hw, hh, role):
        return round_xy(cx, cy, z0, z1, hw, hh, role, st=0.03)

    # ---------- юбка-колокол: восемь круглых ярусов, кайма, нижняя юбка; фартук-саржа по ярусам ----------
    skirt = []
    for k in range(8):
        y1 = 14.4 - k * 1.55
        f = ((k + 0.5) / 8) ** 0.85
        hx, hz = 4.2 + 2.7 * f, 3.1 + 2.3 * f
        skirt += R4((-hx, y1 - 1.75, -hz), (hx, y1 + 0.1 if k else y1, hz), "gown")
        aw = hx * 0.38 - 0.08
        skirt.append(gbox((-aw, y1 - 1.65, -hz - 0.14), (aw, y1, -hz + 0.04), "apron"))
    skirt += R4((-7.05, 1.8, -5.55), (7.05, 2.6, 5.55), "hem") + R4((-5.2, 0.2, -3.9), (5.2, 2.0, 3.9), "robe_in")
    strands = []
    for i in range(10):  # подол распускается в нити: два звена, на конце — бусина света
        a = 2 * math.pi * (i + 0.5) / 10
        x, z = 5.6 * math.cos(a), 4.2 * math.sin(a)
        lo = -7.0 - rnd.uniform(0, 2.5)
        tip = GP(f"strandtip_{i}", (x, -2.6, z), [gbox((x - 0.22, lo, z - 0.22), (x + 0.22, -2.6, z + 0.22), "thread")]
                 + ball(x, lo - 0.45, z, 0.48, "bead"))
        strands.append(GP(f"strand_{i}", (x, 1.0, z), [gbox((x - 0.28, -2.6, z - 0.28), (x + 0.28, 1.0, z + 0.28), "thread")], children=[tip]))
    hems = []
    for i, (x, z, ax) in enumerate([(-3.6, -5.0, "z"), (3.8, -5.0, "z"), (-4.2, 5.0, "z"), (0.0, 5.65, "z"), (4.0, 5.0, "z"),
                                    (-7.15, 1.4, "x"), (7.15, -1.6, "x")]):
        lo = -4.0 + rnd.uniform(0, 2.5)
        box = gbox((x - 1.1, lo, z), (x + 1.1, 2.0, z + 0.01), "tatter") if ax == "z" else gbox((x, lo, z - 1.1), (x + 0.01, 2.0, z + 1.1), "tatter")
        hems.append(GP(f"hem_{i}", (x, 2.0, z), [box]))
    skirt_bone = GP("skirt", (0, 14, 0), skirt, children=strands + hems)

    # ---------- торс: лиф круглыми ярусами, накидка, золотой ворот, кушак; ядро в оправе ----------
    body = (R4((-3.0, 14.0, -2.1), (3.0, 16.4, 2.1), "robe") + R4((-3.6, 16.2, -2.4), (3.6, 18.6, 2.4), "robe")
            + R4((-4.2, 18.4, -2.7), (4.2, 21.0, 2.7), "robe") + R4((-4.5, 20.8, -2.75), (4.5, 22.8, 2.75), "robe")
            + R4((-5.4, 21.8, -3.0), (5.4, 24.0, 3.0), "mantle") + R4((-2.8, 23.6, -2.2), (2.8, 24.8, 2.1), "gold")
            + R4((-3.25, 15.0, -2.3), (3.25, 16.3, 2.3), "sash"))
    sash_tail = GP("sash_tail", (1.8, 15.0, -2.4), [gbox((1.2, 8.6, -2.6), (2.4, 15.0, -2.4), "sash_cloth"),
                                                    gbox((1.35, 8.0, -2.58), (2.25, 8.7, -2.42), "sash_cloth")])
    core = GP("core", (0, 20.2, -2.9), RXY(0, 20.2, -3.05, -2.72, 1.9, 1.9, "gold") + RXY(0, 20.2, -3.5, -3.0, 1.25, 1.25, "gem")
              + vring(0, 20.2, -3.2, 2.35, 10, 0.5, "gold_tip", 0.3))

    # ---------- голова: капюшон с каймой и кончиком назад, круглая золотая маска, три круглых глаза; нимб с веретёнами ----------
    # п. 4.92: капюшон круглый (ярусы — крест и «диагонали»), кайма — овал вокруг маски (три планки читались буквой «∩»)
    hood = (R4((-3.3, 24.4, -3.0), (3.3, 31.0, 3.4), "hood_side") + R4((-2.9, 30.9, -2.6), (2.9, 32.0, 3.1), "hood_side")
            + R4((-2.0, 31.9, -1.6), (2.0, 32.55, 2.5), "hood_side") + [gbox((-2.6, 24.45, -3.12), (2.6, 30.6, -2.96), "hood")]
            + [gbox((-0.9, 31.8, 0.8), (0.9, 32.8, 3.0), "hood_side"), gbox((-0.6, 31.2, 2.8), (0.6, 32.4, 4.0), "hood_side"),
               gbox((-0.4, 30.8, 3.8), (0.4, 31.8, 4.6), "hood_side")])
    for i in range(15):
        t = math.radians(-70 + 320 * i / 14)
        x, y, z0 = 2.85 * math.cos(t), 27.7 + 3.45 * math.sin(t), -3.55 + 0.012 * (i % 3)
        hood.append(gbox((x - 0.43, y - 0.43, z0), (x + 0.43, y + 0.43, -2.8), "hood_rim"))
    mask = RXY(0, 27.55, -3.45, -3.05, 2.05, 2.85, "mask") + RXY(0, 24.95, -3.4, -3.1, 1.25, 0.7, "mask")
    eyes = RXY(-1.05, 27.2, -3.64, -3.38, 0.52, 0.52, "eye") + RXY(1.05, 27.2, -3.64, -3.38, 0.52, 0.52, "eye") \
        + RXY(0, 28.9, -3.64, -3.38, 0.52, 0.52, "eye")
    # п. 4.92: в нимбе — катушки (пряжа между золотыми щёчками), без шарика на конце: тонкий стержень с шариком
    # читался спичкой-свечой
    fan = [GP(f"hspindle_{k}", (0, 28.6, 3.85), [gbox((-0.2, 33.5, 3.65), (0.2, 37.2, 4.05), "gold")]
              + R4((-1.0, 33.85, 3.3), (1.0, 34.2, 4.4), "gold") + R4((-0.8, 34.15, 3.4), (0.8, 36.55, 4.3), "yarn")
              + R4((-1.0, 36.5, 3.3), (1.0, 36.85, 4.4), "gold"), rot=(0, 0, a))
           for k, a in enumerate((-64, -32, 0, 32, 64))]
    halo = GP("halo", (0, 28.6, 3.85), vring(0, 28.6, 3.6, 5.2, 30, 0.8, "halo", 0.5), children=fan)
    head = GP("head", (0, 24.6, 0), hood + mask + eyes, children=[halo])
    neck = GP("neck", (0, 24.0, 0), [gbox((-1.1, 23.6, -1.0), (1.1, 25.0, 1.0), "robe_in")], children=[head])

    # ---------- верхние руки: плечо и золотая катушка с пряжей, рукав-раструб с тёмным устьем, кисть с длинными пальцами ----------
    def upper_arm():
        fingers, nails = [], []
        for z, d in ((-0.72, 0.6), (-0.24, 0.0), (0.24, 0.25), (0.72, 0.95)):
            fingers.append(gbox((-5.62, 6.7 + d, z - 0.2), (-5.18, 10.0, z + 0.2), "hand"))
            nails.append(gbox((-5.66, 6.2 + d, z - 0.22), (-5.14, 6.7 + d, z + 0.22), "nail"))
        thumb = gbox((-5.1, 8.2, -1.2), (-4.7, 10.2, -0.8), "hand")
        hand = GP("hand_r", (-5.4, 11.8, 0), R4((-6.1, 9.8, -1.0), (-4.7, 12.0, 1.0), "hand") + [thumb] + fingers + nails)
        sleeve = (R4((-6.55, 15.0, -1.8), (-4.05, 18.6, 1.8), "robe") + R4((-6.95, 12.0, -2.2), (-3.65, 15.2, 2.2), "robe")
                  + R4((-7.15, 11.4, -2.42), (-3.45, 12.3, 2.42), "cuff"))
        fore = GP("forearm_r", (-5.3, 18.2, 0), sleeve, children=[hand])
        spool = (R4((-7.0, 24.1, -1.65), (-3.8, 24.55, 1.65), "gold") + R4((-6.55, 24.45, -1.2), (-4.25, 25.75, 1.2), "yarn")
                 + R4((-7.0, 25.65, -1.65), (-3.8, 26.1, 1.65), "gold"))
        return GP("arm_r", (-4.8, 23.2, 0), R4((-6.35, 17.8, -1.65), (-4.05, 24.0, 1.65), "robe")
                  + R4((-6.9, 22.0, -2.1), (-3.7, 24.3, 2.1), "mantle") + spool, children=[fore])

    # ---------- нижние руки: тёмные, из-под рукавов у пояса; веретено — стержень, пряслице, круглый початок ----------
    def lower_arm():
        sx, sz = -4.3, -0.6
        # п. 4.92: пряслице — бусина, стержень под ним — короткий (плоский диск со стержнем насквозь читался крестиком «†»)
        spindle = GP("spindle_r", (sx, 11.0, sz), [gbox((sx - 0.22, 6.55, sz - 0.22), (sx + 0.22, 15.6, sz + 0.22), "gold")]
                     + ball(sx, 7.55, sz, 0.74, "gold")
                     + R4((sx - 0.6, 9.4, sz - 0.6), (sx + 0.6, 10.15, sz + 0.6), "yarn") + R4((sx - 0.95, 10.05, sz - 0.95), (sx + 0.95, 12.45, sz + 0.95), "yarn")
                     + R4((sx - 0.6, 12.35, sz - 0.6), (sx + 0.6, 13.2, sz + 0.6), "yarn") + ball(sx, 15.75, sz, 0.3, "gold_tip"))
        lhand = GP("lhand_r", (-4.1, 13.4, 0), R4((-4.75, 11.6, -0.9), (-3.45, 13.6, 0.75), "hand")
                   + [gbox((-4.85, 11.0, -0.9), (-4.45, 11.65, -0.5), "nail"), gbox((-3.75, 11.0, -0.9), (-3.35, 11.65, -0.5), "nail")],
                   children=[spindle])
        return GP("low_r", (-3.8, 18.4, 0), R4((-4.7, 13.4, -0.75), (-2.9, 18.6, 0.75), "arm")
                  + R4((-4.95, 13.0, -0.98), (-2.65, 13.85, 0.98), "cuff"), children=[lhand])

    arm_r, arm_l = upper_arm(), mirror_gp(upper_arm(), "arm_l")
    # челнок-лодочка: тело сужается к золотым остриям, сверху — шпулька с пряжей
    cx, cy = -5.4, 9.0
    shuttle = (RXY(cx, cy, -2.6, 1.6, 0.62, 0.62, "shuttle") + RXY(cx, cy, -3.6, -2.5, 0.45, 0.45, "shuttle")
               + RXY(cx, cy, -4.5, -3.5, 0.29, 0.29, "shuttle") + [gbox((cx - 0.13, cy - 0.13, -5.5), (cx + 0.13, cy + 0.13, -4.4), "gold_tip")]
               + RXY(cx, cy, 1.5, 2.6, 0.45, 0.45, "shuttle") + RXY(cx, cy, 2.5, 3.5, 0.29, 0.29, "shuttle")
               + [gbox((cx - 0.13, cy - 0.13, 3.4), (cx + 0.13, cy + 0.13, 4.5), "gold_tip")]
               + [gbox((cx - 0.3, cy + 0.5, -1.7), (cx + 0.3, cy + 0.85, 0.8), "yarn")])
    arm_r.children[0].children[0].children.append(GP("shuttle", (cx, cy, -0.4), shuttle))
    low = side(lower_arm())

    # ---------- кольцевой станок: кольцо плотнее, шишки-самоцветы круглые (кольцо крутится); основа — вертикально; полотно ----------
    R, Y = WEAVER_LOOM_R, WEAVER_LOOM_Y
    knobs = [b for k in range(7) for b in RXY(R * math.cos(2 * math.pi * (k / 7 + 1 / 60)), Y + R * math.sin(2 * math.pi * (k / 7 + 1 / 60)),
                                              5.15, 6.65, 1.2, 1.2, "knob")]
    ring = GP("loom_ring", (0, Y, 5.9), vring(0, Y, 5.4, R, 44, 1.2, "loom", 1.0) + vring(0, Y, 5.5, R - 0.95, 40, 0.5, "loom_rim", 0.8) + knobs)
    # п. 4.92: основа — пять тонких нитей (семь толстых читались решёткой клетки), полотно — звёздная ткань как мантия
    warp = [gbox((x - 0.1, 12.6, 5.84), (x + 0.1, Y + math.sqrt((R - 1.6) ** 2 - x * x), 5.96), "warp") for x in (-5.0, -2.5, 0.0, 2.5, 5.0)]
    fabric = [gbox((-6.6, 13.6, 5.72), (6.6, 17.6, 6.08), "fabric"), gbox((-4.0, 12.0, 5.72), (4.0, 13.6, 6.08), "fabric"),
              gbox((-6.75, 17.5, 5.68), (6.75, 18.0, 6.12), "gold")]
    loom = GP("loom", (0, Y, 5.9), children=[ring, GP("warp", (0, Y, 5.9), warp), GP("fabric", (0, 14.8, 5.9), fabric)])

    torso = GP("torso", (0, 14, 0), body, children=[core, sash_tail, neck, arm_r, arm_l, loom] + low)

    # ---------- орбита: три веретена (круглые початки) и бусины света ----------
    orb = []
    for i in range(3):
        a = 2 * math.pi * i / 3 + 0.3
        x, z = 12.5 * math.cos(a), 12.5 * math.sin(a)
        orb += ([gbox((x - 0.22, 16.95, z - 0.22), (x + 0.22, 24.4, z + 0.22), "gold")] + R4((x - 0.6, 18.2, z - 0.6), (x + 0.6, 19.05, z + 0.6), "yarn")
                + R4((x - 0.95, 18.95, z - 0.95), (x + 0.95, 21.85, z + 0.95), "yarn") + R4((x - 0.6, 21.75, z - 0.6), (x + 0.6, 22.6, z + 0.6), "yarn")
                + ball(x, 17.6, z, 0.7, "gold"))
    for i in range(6):
        a = 2 * math.pi * (i / 6 + 1 / 12)
        orb += ball(12.5 * math.cos(a), 21 + (1.4 if i % 2 else 0), 12.5 * math.sin(a), 0.42, "bead")
    orbit = GP("orbit", (0, 20, 0), orb, floating=True)
    return [GP("root", (0, 0, 0), children=[torso, skirt_bone, orbit])]


def weaver():
    robe = [0x0C0818, 0x16102A, 0x221A3E, 0x302654, 0x40346C, 0x544686, 0x6C5CA2]
    inner = [0x060410, 0x0C081A, 0x140E28, 0x1E1638, 0x2A204A, 0x382C5C, 0x483A70]
    mask = [0x8A6A2A, 0xB08C40, 0xCCA858, 0xE0C274, 0xF0D898, 0xFAEBC0]
    yarn = [0x6A4810, 0xA87A20, 0xD8A838, 0xF0CC60, 0xFFE89A]
    c = star_cloth(robe, 0xFFE8A8)
    skin = Skin({
        "*": c, "robe": c, "robe_in": cloth(inner), "mantle": layered(surface(robe, 3, 4), star_cloth(robe[2:], 0xFFE8A8, 0.004)),
        "gown": star_cloth(robe, 0xFFE8A8, base=gown_cloth(robe)), "hood_rim": surface(robe, 4, 5), "loom_rim": surface(GOLD, 3, 5),
        "hem": surface(GOLD, 2, 4), "apron": twill(robe[1], robe[2], robe[4]),
        "tatter": light_tatters([0x40346C, 0x6C5CA2, 0xA08ED0, 0xE8D49A, 0xFFF4C0], 0xF8D860),
        "thread": glow_fill(0xF8D860, 0xFFF4B0), "bead": glow_fill(0xFFF4B0, 0xFFFFFF),
        "sash": surface(GOLD, 2, 4), "sash_cloth": twill(GOLD[1], GOLD[2], GOLD[4], 0x5A4410), "gold": surface(GOLD, 2, 4),
        "gold_tip": surface(GOLD, 3, 5), "gem": glow_fill(0xF8D860, 0xFFFBE0),
        "hood": layered(cloth(robe), on_faces(("front",), hood_dark(robe[3]))), "hood_side": c,
        "mask": surface(mask, 2, 4), "eye": glow_fill(0xFFE89A, 0xFFFFFF), "halo": glow_fill(0xF8D860, 0xFFF4B0),
        "yarn": yarn_brush(yarn), "hand": surface(mask, 2, 3), "nail": surface(GOLD, 3, 5),
        "cuff": layered(surface(GOLD, 3, 4), hollow(robe[2])),
        "arm": surface(VOID, 2, 3), "loom": surface(GOLD, 2, 4), "knob": layered(surface(GOLD, 3, 5), on_faces(("front", "back"), gem_dot(0xFFF4B0))),
        "warp": glow_fill(0xF8D860), "fabric": star_cloth(robe, 0xFFE8A8, base=gown_cloth(robe)), "shuttle": surface(GOLD, 2, 4),
    })
    entity_model("world_weaver", [p.epart() for p in weaver_parts()], {"world_weaver": skin}, 256, 256)


# --- Страж Порога и его часовые: своя модель (не голем) — колени и локти, наплечники с кристаллами,
#     обелиски за спиной, парящая корона рунных камней, камни на орбите; у часовых корона, обелиски
#     и орбита скрыты (BossGeoRenderer) ---

def round4(lo, hi, role, k=(0.38, 0.68, 0.88), st=0.0):
    """Круглый брусок (п. 4.90): крест и две «диагонали» — сечение почти круг (как ROUND4 Матери). st — разнести верх
    и низ брусков по высоте (п. 4.91): у брусков креста площади граней равны, и GenGeo, разводя совпавшие грани,
    двигал их парами в одну сторону без конца."""
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    cx, cz, hx, hz = (x0 + x1) / 2, (z0 + z1) / 2, (x1 - x0) / 2, (z1 - z0) / 2
    a, b, c = k
    return [gbox((cx - hx * a, y0, cz - hz), (cx + hx * a, y1, cz + hz), role),
            gbox((cx - hx, y0 + st, cz - hz * a), (cx + hx, y1 - st, cz + hz * a), role),
            gbox((cx - hx * b, y0 + st * 0.5, cz - hz * c), (cx + hx * b, y1 - st * 0.5, cz + hz * c), role),
            gbox((cx - hx * c, y0 + st * 1.5, cz - hz * b), (cx + hx * c, y1 - st * 1.5, cz + hz * b), role)]


def round_xy(cx, cy, z0, z1, hw, hh, role, st=0.0):
    """Скругление к зрителю (п. 4.90): крест и середина в плоскости xy — диск, медальон, плита; st — как у round4."""
    return [gbox((cx - hw * 0.45, cy - hh, z0), (cx + hw * 0.45, cy + hh, z1), role),
            gbox((cx - hw, cy - hh * 0.45, z0 + st), (cx + hw, cy + hh * 0.45, z1 - st), role),
            gbox((cx - hw * 0.8, cy - hh * 0.8, z0 + st * 0.5), (cx + hw * 0.8, cy + hh * 0.8, z1 - st * 0.5), role)]


def oval_xy(cx, cy, z0, z1, hw, hh, role, st=0.0):
    """Овал в сечении из четырёх брусков (п. 4.103): углы 78°/56°/34°/12° — гладкий эллипс без ступеней-ярусов
    (у round_xy их три, на крупном теле — плиты стопкой)."""
    out = []
    for i, a in enumerate((78, 56, 34, 12)):
        c, s = math.cos(math.radians(a)), math.sin(math.radians(a))
        d = st * (0.5 + 0.5 * i)
        out.append(gbox((cx - hw * c, cy - hh * s, z0 + d), (cx + hw * c, cy + hh * s, z1 - d), role))
    return out


def loft_z(st, role, cx=0.0, k=0.06, sub=1, fine=False):
    """Тело вдоль z (п. 4.103): станции (z, cy, hw, hh) — между соседними сечение-овал round_xy со средними
    размерами. Грудь, талия, круп, шея, морда — тело сужается и расширяется по длине, а не брусок.
    sub — делить промежуток между станциями ещё на части (ступени между ними мельче), fine — овал oval_xy."""
    pts = [st[0]]
    for a, b in zip(st, st[1:]):
        pts += [tuple(a[i] + (b[i] - a[i]) * j / sub for i in range(4)) for j in range(1, sub + 1)]
    sec = oval_xy if fine else round_xy
    out = []
    for (z0, y0, w0, h0), (z1, y1, w1, h1) in zip(pts, pts[1:]):
        # st с минусом: бруски не отступают от торцов, а заходят в соседний отрезок — без щелей между отрезками
        # (отступ давал тёмные вертикальные щели-«прутья» по боку тела); совпадение граней всё равно разведено
        # и ещё на 0.03 за ближний торец: иначе торцы средних брусков соседних отрезков лежат в одной плоскости
        out += sec(cx, (y0 + y1) / 2, min(z0, z1) - 0.03, max(z0, z1), (w0 + w1) / 2, (h0 + h1) / 2, role, st=-k)
    return out


def loft_zf(st, role, cx=0.0, k=0.06):
    """loft_z для крупного тела: овал из четырёх брусков, каждый промежуток станций ещё надвое."""
    return loft_z(st, role, cx, k, sub=2, fine=True)


def loft_y(st, role, k=0.04, sub=1):
    """Конечность или шея вверх (п. 4.103): станции (y, cx, cz, hx, hz) — между соседними круглый брусок round4
    со средними размерами и центром; центр может уходить вбок — изгиб лапы, наклон шеи. sub — делить промежутки
    ещё на части: ступени мельче (подол, раструб)."""
    pts = [st[0]]
    for a, b in zip(st, st[1:]):
        pts += [tuple(a[i] + (b[i] - a[i]) * j / sub for i in range(5)) for j in range(1, sub + 1)]
    st = pts
    out = []
    for a, b in zip(st, st[1:]):
        y0, y1 = sorted((a[0], b[0]))
        cx, cz, hx, hz = ((a[i] + b[i]) / 2 for i in (1, 2, 3, 4))
        out += round4((cx - hx, y0 - 0.03, cz - hz), (cx + hx, y1, cz + hz), role, st=-k)   # внахлёст, как в loft_z
    return out


def ball(x, y, z, s, role):
    """Шар (п. 4.90): два бруска крестом — круглый со всех сторон."""
    return [gbox((x - s, y - s * 0.62, z - s), (x + s, y + s * 0.62, z + s), role),
            gbox((x - s * 0.62, y - s, z - s * 0.62), (x + s * 0.62, y + s, z + s * 0.62), role)]


def dome(cx, y0, cz, r, ry, role, rz=None):
    """Купол на плоском основании (п. 4.104): уровни шара только над y0 — лапа и копыто стоят на земле плоско,
    а сверху круглые (round4-плита читалась ступенькой). Низ внутренних уровней чуть выше — без совпадающих граней."""
    rz = r if rz is None else rz
    out = []
    for i, a in enumerate((80, 60, 40, 20)):
        w, d, h = r * math.cos(math.radians(a)), rz * math.cos(math.radians(a)), ry * math.sin(math.radians(a))
        out += round4((cx - w, y0 + 0.013 * (3 - i), cz - d), (cx + w, y0 + h, cz + d), role, st=0.037)
    return out


def solid(color):
    """Ровная заливка одним цветом (п. 4.104)."""
    def brush(face, t, g, x, y, w, h, rnd):
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            t.fput(X, Y, color)
    return brush


def sphere(cx, cy, cz, r, role, ry=None):
    """Шар из вложенных уровней (п. 4.103): четыре круглых бруска round4 разной высоты и ширины по общему центру —
    контур круглый, а поперечных ярусов-«бочонка» нет (слои стопкой читались фонарём)."""
    ry = r if ry is None else ry
    out = []
    for i, a in enumerate((80, 60, 40, 20)):
        w, h = r * math.cos(math.radians(a)), ry * math.sin(math.radians(a))
        out += round4((cx - w, cy - h, cz - w), (cx + w, cy + h, cz + w), role, st=0.03 * (i + 1))
    return out


def stick(x, y, z, s, h, role, st=0.0):
    """Звено рога или кристалла (п. 4.90): два бруска крестом высотой 2h; st — как у round4."""
    return [gbox((x - s, y - h, z - s * 0.6), (x + s, y + h, z + s * 0.6), role),
            gbox((x - s * 0.6, y - h + st, z - s), (x + s * 0.6, y + h - st, z + s), role)]


def crystal3d(x, y, z, s, h, role):
    """Парящий кристалл-ромб (п. 4.103): узкий — широкий — узкий, сечение круглое (round4). У ромба из stick сечение —
    крест из двух брусков: вдоль оси, с торца, обломок читался «+»."""
    return (round4((x - s * 0.5, y + h * 0.55, z - s * 0.5), (x + s * 0.5, y + h * 1.35, z + s * 0.5), role, st=0.03)
            + round4((x - s, y - h * 0.6, z - s), (x + s, y + h * 0.6, z + s), role, st=0.04)
            + round4((x - s * 0.5, y - h * 1.35, z - s * 0.5), (x + s * 0.5, y - h * 0.55, z + s * 0.5), role, st=0.035))


# ---------- п. 4.105: лицо из деталей — глаза моргают, зрачки бегают, брови хмурятся ----------
# Глаз — не роспись на грани лица, а свои мелкие кубы: склера, радужка, зрачок, два блика, линия ресниц. Куб меньше
# пикселя получает развёртку в целый пиксель (GenGeo face_uv с ceil) — радужка, зрачок и блик в 2–4 раза чётче
# росписи по коже. Кости: blink_<s> (Java сплющивает по y — моргание, у мёртвых и спящих глаза закрыты),
# look_<s> (радужка со зрачком — взгляд бегает и опускается за наклоном головы; только у глаз с белком),
# brow_<s> (бровь — в бою хмурится). Все кости — floating: тень под мелочь не запекается, иначе при моргании
# на коже осталось бы тёмное кольцо.

def _eye_axis(axis, c, out):
    """Перевод (u — вбок от носа наружу, v — вверх, d — к зрителю) в координаты модели. axis: "z" — глаз на лбу
    смотрит вперёд (−z), "x" — глаз сбоку головы смотрит в сторону (у оленя, цапли): u тогда — назад по z."""
    cx, cy, cz = c
    if axis == "z":
        return lambda u, v, d: (cx + out * u, cy + v, cz - d)
    return lambda u, v, d: (cx + out * d, cy + v, cz + u)


def _ebox(P, u0, u1, v0, v1, d0, d1, role):
    a, b = P(u0, v0, d0), P(u1, v1, d1)
    return gbox(tuple(min(p, q) for p, q in zip(a, b)), tuple(max(p, q) for p, q in zip(a, b)), role)


def eye_kit(s, c, w, h, axis="z", out=None, iris=0.74, iris_h=0.88, pupil=(0.42, 0.62), white=True, lash=0.22,
            flick=True, lower=False, glint=0.3, glint2=True, arch=0.06, rot=(0, 0, 0)):
    """Один глаз (п. 4.105): s — "r"/"l" (суффикс костей), c — центр на поверхности лица (точка, где кожа), w×h —
    размер глаза. iris — доля ширины под радужкой (с белком по бокам видно, куда смотрит), iris_h — доля высоты;
    pupil — (ширина, высота) зрачка в долях радужки ((0.25, 0.8) — вертикальная щель кошки, (0.8, 0.3) — лягушачья
    горизонтальная); white=False — радужка во весь глаз (звери); lash — толщина линии верхнего века (ресницы — она
    же прикрывает верх радужки: глаз не таращится); flick — стрелка у наружного уголка; lower — тёмный ободок снизу
    (рысь, олень). Возвращает кость blink_<s>."""
    out = (-1 if c[0] < 0 else 1) if out is None else out
    P = _eye_axis(axis, c, out)
    hw, hh = w / 2, h / 2
    boxes = []
    if white:
        boxes.append(_ebox(P, -hw, hw, -hh, hh * 0.92, 0.05, -0.3, "k_white"))
        boxes.append(_ebox(P, -hw * 0.82, hw * 0.82, -hh * 1.08, -hh * 0.9, 0.045, -0.29, "k_white"))  # скруглить низ
    iw, ih = (w * iris, h * iris_h) if white else (w, h)
    icy = -hh * 0.04 if white else 0.0
    pw, ph = iw * pupil[0], ih * pupil[1]
    if white:
        look = [_ebox(P, -iw / 2, iw / 2, icy - ih / 2, icy + ih / 2, 0.09, -0.26, "k_iris"),
                _ebox(P, -iw * 0.36, iw * 0.36, icy - ih / 2 - 0.08, icy - ih / 2 + 0.02, 0.085, -0.255, "k_iris")]
    else:  # глаз зверя без белка — миндалина: середина во всю ширину, сверху и снизу уже (прямоугольник читался очками)
        look = [_ebox(P, -iw / 2, iw / 2, icy - ih * 0.36, icy + ih * 0.36, 0.09, -0.26, "k_iris"),
                _ebox(P, -iw * 0.36, iw * 0.36, icy - ih / 2, icy + ih / 2, 0.088, -0.258, "k_iris")]
    look += [_ebox(P, -pw / 2, pw / 2, icy - ph / 2 + ih * 0.03, icy + ph / 2 + ih * 0.03, 0.13, -0.22, "k_pupil")]
    gs = glint * min(iw, ih)
    gx, gy = -iw * 0.16, icy + ih * 0.2
    if gs > 0:
        look.append(_ebox(P, gx - gs / 2, gx + gs / 2, gy - gs / 2, gy + gs / 2, 0.17, -0.18, "k_glint"))
    if glint2 and gs > 0:
        g2 = gs * 0.55
        gx2, gy2 = iw * 0.2, icy - ih * 0.22
        look.append(_ebox(P, gx2 - g2 / 2, gx2 + g2 / 2, gy2 - g2 / 2, gy2 + g2 / 2, 0.16, -0.19, "k_glint"))
    if lash > 0:  # линия века дугой: середина выше уголков — прямая планка читалась тяжёлым сонным веком
        if white:
            lo, hi = -lash * 0.55, lash * 0.45
            segs = [(-hw - 0.06, -hw * 0.38, hh), (-hw * 0.42, hw * 0.46, hh + arch), (hw * 0.42, hw + 0.08, hh)]
            corner = hh
        else:  # у миндалины линия века идёт по её верху: уголки — по широкой части, середина — по узкой
            lo, hi = -lash * 0.3, lash * 0.7
            segs = [(-hw - 0.03, -hw * 0.66, hh * 0.72), (-hw * 0.74, hw * 0.74, hh), (hw * 0.66, hw + 0.05, hh * 0.72)]
            corner = hh * 0.72
        for k, (u0, u1, base) in enumerate(segs):
            boxes.append(_ebox(P, u0, u1, base + lo, base + hi, 0.12 + 0.002 * (k == 1), -0.24 + 0.002 * (k == 1), "k_lash"))
        if white and arch > 0:  # под приподнятой серединой — белок, а не кожа
            boxes.append(_ebox(P, -hw * 0.5, hw * 0.52, hh * 0.9, hh + arch * 0.5, 0.048, -0.295, "k_white"))
        if flick:
            boxes.append(_ebox(P, hw - 0.12, hw + 0.34, corner - lash * 0.2, corner + lash * 0.75, 0.115, -0.235, "k_lash"))
    if lower:
        boxes.append(_ebox(P, -hw * 0.9, hw * 1.02, -hh - 0.1, -hh + 0.06, 0.105, -0.245, "k_lash"))
    kids = [GP(f"look_{s}", c, look, floating=True)] if white else []
    if not white:
        boxes += look
    return GP(f"blink_{s}", c, boxes, children=kids, rot=rot, floating=True)


def eye_pair(c, w, h, **kw):
    """Оба глаза: c — центр правого (x < 0 у лица вперёд); левый — зеркально."""
    r = eye_kit("r", c, w, h, **kw)
    return [r, mirror_gp(r, "blink_l")]


def brow_pair(c, w, h=0.24, tilt=-8, arch=0.08, axis="z", role="brow_k"):
    """Брови (п. 4.105): тонкая дуга — середина чуть выше концов; tilt — наклон в покое (−: наружный конец ниже,
    мягкое выражение). Кость brow_<s> с поворотом вокруг центра брови; в бою Java опускает внутренний конец."""
    cx, cy, cz = c
    out = -1 if cx < 0 else 1
    P = _eye_axis(axis, c, out)
    hw = w / 2
    boxes = [_ebox(P, -hw, -hw * 0.3, -h / 2, h / 2, 0.08, -0.22, role),
             _ebox(P, -hw * 0.34, hw * 0.4, -h / 2 + arch, h / 2 + arch, 0.085, -0.215, role),
             _ebox(P, hw * 0.36, hw, -h / 2, h / 2 - 0.02, 0.08, -0.22, role)]
    r = GP("brow_r", c, boxes, rot=(0, 0, tilt if axis == "z" else 0), floating=True)
    return [r, mirror_gp(r, "brow_l")]


def mouth_kit(c, w, smile=0.12, h=0.2, role="lip_k", lower=None):
    """Рот (п. 4.105): тонкая линия с приподнятыми уголками — спокойная полуулыбка вместо открытого «о»; lower —
    роль нижней губы (светлее, под линией)."""
    cx, cy, cz = c
    hw = w / 2
    boxes = [gbox((cx - hw * 0.62, cy - h / 2, cz - 0.08), (cx + hw * 0.62, cy + h / 2, cz + 0.2), role),
             gbox((cx - hw, cy - h / 2 + smile, cz - 0.075), (cx - hw * 0.6, cy + h / 2 + smile, cz + 0.2), role),
             gbox((cx + hw * 0.6, cy - h / 2 + smile, cz - 0.075), (cx + hw, cy + h / 2 + smile, cz + 0.2), role)]
    if lower:
        boxes.append(gbox((cx - hw * 0.42, cy - h / 2 - 0.2, cz - 0.05), (cx + hw * 0.42, cy - h / 2, cz + 0.2), lower))
    return GP("mouth", c, boxes, floating=True)


def iris_brush(c, glow=False, dark=0.3, light=0.38):
    """Радужка (п. 4.105): сверху темнее (тень века), к низу светлее. Тёмный ободок по бокам делал из радужки
    квадратную рамку — убран, края лишь чуть темнее."""
    top, bot = mix(c, 0x000000, dark), mix(c, 0xFFFFFF, light)

    def brush(face, t, g, x, y, w, h, rnd):
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            col = mix(top, bot, min(1.0, fy * 1.2))
            if face == "front" and (fx < 0.1 or fx > 0.9):
                col = mix(col, 0x000000, 0.18)
            t.fput(X, Y, col)
            if glow:
                g.fput(X, Y, mix(col, 0x000000, 0.35), 255)
    return brush


def eye_skin(iris, white=0xF4F0EC, pupil=0x0E0A12, lash=0x1A1018, brow=None, lips=None, lower=None, glow=False,
             glint=0xFFFFFF, pupil_glow=False, iris_flat=False, iris_dark=0.3, iris_light=0.38):
    """Кисти набора лица (п. 4.105) — подмешать в skin.brushes: **eye_skin(...)."""
    d = {"k_white": solid(white),
         "k_iris": solid(iris) if iris_flat else iris_brush(iris, glow, iris_dark, iris_light), "k_pupil": glow_fill(pupil) if pupil_glow else solid(pupil),
         "k_glint": glow_fill(glint) if glow else solid(glint),
         "k_lash": solid(lash)}
    if brow is not None:
        d["brow_k"] = solid(brow)
    if lips is not None:
        d["lip_k"] = solid(lips)
    if lower is not None:
        d["lip_lo"] = solid(lower)
    return d


def guardian_parts():
    """Страж Порога (п. 4.86, проработан в п. 4.90): живые врата. Ноги-колонны, бочка-грудь в четыре круглых яруса,
    ядро в гнезде и вокруг него — «роза» из десяти камней (вращается), парящие плиты доспеха (armor, наплечники,
    наколенники — в фазе 3 сброшены, их обломки shards кружат); руки: шар плеча, наплечник в три яруса с кристаллами,
    предплечье-валун с рунной полосой, кандалы и цепь из звеньев, кулак с костяшками; голова — шлем с каменной маской,
    глаза-прорези под бровями, изогнутые рога; за спиной — полукруглая арка Порога из клиновидных камней с замковым
    камнем и завесой портала; венец кристаллов и рунные камни на орбите."""
    # ---------- ноги: бедро-колонна, колено-валун, голень, лодыжка, стопа с пальцами-камнями ----------
    foot = (round4((-6.8, 0.05, -4.6), (-0.4, 1.8, 3.0), "boot") + round4((-6.4, 1.6, -2.9), (-0.8, 2.4, 2.9), "band")
            + ball(-5.6, 0.85, -4.85, 0.75, "toe") + ball(-3.6, 0.9, -5.15, 0.8, "toe") + ball(-1.6, 0.85, -4.85, 0.75, "toe"))
    knee = GP("kneeplate_r", (-3.6, 6.8, -3.2), round_xy(-3.6, 6.8, -4.1, -2.4, 2.3, 2.0, "plate") + ball(-3.6, 6.8, -4.3, 0.55, "crystal"))
    shin = GP("shin_r", (-3.6, 6.0, 0), round4((-6.1, 2.2, -2.5), (-1.1, 6.6, 2.5), "forearm") + foot, children=[knee])
    leg = GP("leg_r", (-3.6, 11.0, 0), round4((-6.4, 6.2, -2.8), (-0.8, 11.8, 2.8), "thigh"), children=[shin])
    # ---------- торс: пояс, живот, бочка-грудь в четыре яруса (к середине шире), ворот; гнездо ядра; позвонки ----------
    body = (round4((-5.9, 10.0, -3.9), (5.9, 13.2, 3.9), "belt") + round4((-5.0, 13.0, -3.5), (5.0, 16.4, 3.5), "chest")
            + round4((-6.6, 16.15, -4.2), (6.6, 18.65, 4.2), "chest") + round4((-7.5, 18.3, -4.7), (7.5, 20.85, 4.7), "chest")
            + round4((-7.8, 20.45, -4.9), (7.8, 23.05, 4.9), "chest") + round4((-7.2, 22.65, -4.5), (7.2, 25.15, 4.5), "chest")
            + round4((-4.6, 25.0, -3.4), (4.6, 26.5, 3.0), "collar") + round_xy(0, 20.5, -5.35, -4.0, 3.0, 3.0, "socket")
            + ball(0, 11.6, -3.95, 0.95, "rose") + ball(0, 15.2, 3.75, 0.9, "rose") + ball(0, 17.6, 4.4, 1.0, "rose")
            + ball(0, 20.1, 4.85, 1.0, "rose"))
    # роза: десять камней кольцом вокруг ядра — кость вращается (при 10 камнях 36° за цикл — без шва)
    rose = []
    for i in range(10):
        a = 2 * math.pi * i / 10 + math.pi / 2
        rose += round_xy(3.35 * math.cos(a), 20.5 + 3.35 * math.sin(a), -5.65, -4.4, 0.72, 0.72, "rose")
    rose = GP("rose", (0, 20.5, -5.0), rose)
    core = GP("core", (0, 20.5, -5.2), round_xy(0, 20.5, -5.95, -5.0, 1.75, 2.15, "core")
              + round_xy(0, 20.5, -6.15, -5.9, 0.85, 1.15, "core_hi"))
    pect = round_xy(-5.75, 21.6, -5.2, -3.4, 1.75, 2.9, "plate") + round_xy(-5.75, 21.6, -5.55, -5.1, 1.15, 2.15, "plate")
    belly = round_xy(0, 14.7, -4.35, -3.2, 4.0, 1.35, "plate")
    tasset = round_xy(-3.1, 9.0, -4.7, -3.7, 1.8, 1.7, "plate")
    armor = GP("armor", (0, 20, -5), pect + mirror_x(pect) + belly + tasset + mirror_x(tasset))
    # ---------- голова: круглый шлем, каменная маска, глаза-прорези под бровями (без перемычки — не «Т»), щёки, рога ----------
    horn = []
    for x, y, z, sz in ((-3.9, 31.2, -0.6, 1.2), (-4.9, 32.0, -0.5, 1.08), (-5.7, 33.1, -0.4, 0.96), (-6.2, 34.4, -0.2, 0.84),
                        (-6.3, 35.7, 0.0, 0.72), (-6.0, 36.9, 0.2, 0.58), (-5.5, 37.9, 0.35, 0.45)):
        horn += stick(x, y, z, sz, sz * 0.8, "horn")
    horn += ball(-5.15, 38.6, 0.45, 0.42, "crystal")
    # венец: пять тонких заострённых кристаллов (бруски-«зубья» рядком на фоне портала читались забором)
    crown = []
    for i in range(5):
        a = 2 * math.pi * i / 5 + math.pi / 2
        x, z, y = 4.4 * math.cos(a), -0.5 + 4.4 * math.sin(a), 37.6 + 0.5 * ((i % 3) - 1)
        crown += stick(x, y, z, 0.42, 0.75, "crystal") + stick(x, y + 1.0, z, 0.22, 0.3, "crystal")
    eye = [gbox((-2.8, 28.7, -4.2), (-0.9, 29.8, -3.95), "socket"), gbox((-2.5, 29.0, -4.3), (-1.2, 29.5, -4.15), "eye"),
           gbox((-3.2, 29.85, -4.45), (-0.7, 30.55, -3.9), "brow"), gbox((-3.95, 26.3, -3.9), (-2.7, 28.6, -1.0), "plate")]
    head = GP("head", (0, 26.4, -0.6), round4((-3.7, 26.6, -4.0), (3.7, 32.4, 3.0), "helm") + round4((-3.2, 32.1, -3.5), (3.2, 33.5, 2.5), "helm")
              + round4((-2.2, 33.25, -2.6), (2.2, 34.1, 1.6), "helm") + [gbox((-3.0, 26.8, -4.05), (3.0, 31.6, -3.4), "face")]
              + eye + mirror_x(eye) + horn + mirror_x(horn),
              children=[GP("crown", (0, 37.5, -0.5), crown, floating=True)])
    neck = GP("neck", (0, 26.0, -0.4), children=[head])
    # ---------- руки: шар плеча, наплечник в три яруса с тремя кристаллами (наклон врозь), предплечье-валун, рунная
    #            полоса, кандалы и цепь (звенья поочерёдно поперёк), кулак с костяшками ----------
    pl = (round4((-12.9, 24.2, -4.4), (-5.9, 27.0, 4.4), "plate") + round4((-13.5, 22.7, -4.8), (-6.7, 24.5, 4.8), "plate")
          + round4((-13.8, 21.5, -5.0), (-7.7, 22.9, 5.0), "plate"))
    crys = [GP("pcrys_a_r", (-10.6, 26.8, 0.0), stick(-10.6, 28.7, 0.0, 0.8, 2.1, "crystal") + stick(-10.6, 31.2, 0.0, 0.42, 0.55, "crystal"), rot=(0, 0, -22)),
            GP("pcrys_b_r", (-9.0, 26.8, -2.4), stick(-9.0, 28.0, -2.4, 0.6, 1.4, "crystal") + stick(-9.0, 29.7, -2.4, 0.3, 0.4, "crystal"), rot=(16, 0, -12)),
            GP("pcrys_c_r", (-9.2, 26.8, 2.4), stick(-9.2, 27.7, 2.4, 0.5, 1.0, "crystal"), rot=(-18, 0, -14))]
    pauldron = GP("pauldron_r", (-9.0, 25.0, 0), pl, children=crys)
    links = []
    for i in range(5):
        yc = 6.9 - 1.05 * i
        links.append(gbox((-9.15, yc - 0.62, 3.45), (-8.45, yc + 0.62, 4.35), "chain") if i % 2 == 0
                     else gbox((-9.4, yc - 0.62, 3.7), (-8.2, yc + 0.62, 4.1), "chain"))
    links += ball(-8.8, 1.6, 3.9, 0.6, "chain")
    chain = GP("chain_r", (-8.8, 7.4, 3.9), links)
    knuckles = []
    for x in (-10.5, -9.4, -8.3, -7.2):
        knuckles += ball(x, 4.3, -3.0, 0.55, "knuckle")
    fore = GP("forearm_r", (-8.8, 14.8, 0), ball(-8.8, 14.8, 0, 2.1, "joint") + round4((-11.7, 8.35, -3.2), (-5.9, 15.0, 3.2), "forearm")
              + round4((-12.0, 11.0, -3.5), (-5.6, 12.2, 3.5), "band") + round4((-12.0, 7.3, -3.5), (-5.6, 8.7, 3.5), "cuff")
              + round4((-11.4, 3.2, -3.0), (-6.2, 7.5, 3.0), "fist") + knuckles + ball(-6.3, 6.0, -2.2, 0.75, "knuckle"),
              children=[chain])
    arm = GP("arm_r", (-8.2, 23.6, 0), round4((-11.1, 21.15, -3.0), (-6.5, 25.35, 3.0), "joint") + round4((-10.5, 20.25, -2.4), (-7.1, 25.95, 2.4), "joint")
             + round4((-10.6, 14.6, -2.4), (-7.0, 21.0, 2.4), "upper_arm"), children=[pauldron, fore])
    # ---------- арка Порога за спиной: круглые колонны с базой и капителью, полукруг из девяти клиновидных камней
    #            (каждый — своя кость с поворотом к центру), замковый камень светится; завеса портала ----------
    pillar = (round4((-8.3, 21.4, 4.3), (-5.7, 35.4, 6.9), "arch") + round4((-8.9, 20.6, 3.8), (-5.1, 22.0, 7.4), "arch_trim")
              + round4((-8.9, 35.2, 3.8), (-5.1, 36.4, 7.4), "arch_trim"))
    stones = []
    for k in range(9):
        th = 10 + 20 * k
        cx, cy = 6.9 * math.cos(math.radians(th)), 36.3 + 6.9 * math.sin(math.radians(th))
        key = k == 4
        w, hr, dz = (1.25, 1.65, 0.3) if key else (1.12, 1.4, 0.0)
        stones.append(GP(f"vous_{k}", (cx, cy, 5.6), [gbox((cx - w, cy - hr, 4.3 - dz), (cx + w, cy + hr, 6.9 + dz), "keystone" if key else "vous")],
                         rot=(0, 0, 90 - th)))
    arch = GP("arch", (0, 22, 5.6), pillar + mirror_x(pillar) + ball(0, 45.3, 5.6, 0.6, "crystal"),
              children=stones + [GP("portal", (0, 31, 5.6), [gbox((-5.6, 22.0, 5.6), (5.6, 41.9, 5.6), "portal")])])
    # п. 4.94: валун над головой — виден только в анимации «бросок» (от вырывания из пола до броска)
    boulder = GP("boulder", (0, 42.5, -0.5),
                 round4((-4.6, 38.3, -4.7), (4.4, 46.5, 3.8), "boulder") + round4((-3.2, 45.6, -3.4), (2.8, 47.8, 2.2), "boulder_hi")
                 + round4((1.6, 39.2, -5.5), (5.3, 43.6, -1.2), "boulder_hi") + round4((-5.3, 40.4, 0.4), (-2.0, 44.8, 4.4), "boulder")
                 + round4((-3.7, 37.5, -3.5), (3.7, 38.9, 2.7), "boulder_hi")
                 + stick(2.3, 46.6, 1.6, 0.7, 1.5, "crystal") + stick(-2.9, 46.2, -2.4, 0.5, 1.1, "crystal")
                 + ball(-4.9, 41.0, -3.2, 0.6, "crystal"))
    torso = GP("torso", (0, 11.0, 0), body, children=[core, rose, armor, neck, arch, boulder] + side(arm))
    orb = []
    for i in range(4):
        a = 2 * math.pi * i / 4
        x, z, y = 13 * math.cos(a), 13 * math.sin(a), 17 + 1.5 * ((i % 3) - 1)
        orb += round4((x - 0.95, y - 1.4, z - 0.95), (x + 0.95, y + 1.4, z + 0.95), "rune_stone")
    orbit = GP("orbit", (0, 16, 0), orb, floating=True)
    shards = GP("shards", (0, 22, 0), ring_boxes(0, 24, 0, 17, 7, 3.8, "plate", h=2.2, dy=3.0, phase=0.08), floating=True)
    return [GP("root", (0, 0, 0), children=[torso, orbit, shards] + side(leg))]


def rrect_xy(cx, cy, z0, z1, hw, hh, r, role):
    """Прямоугольник со скруглёнными углами в плоскости xy (п. 4.90): щит, плита."""
    return [gbox((cx - hw, cy - hh + r, z0), (cx + hw, cy + hh - r, z1), role),
            gbox((cx - hw + r, cy - hh, z0), (cx + hw - r, cy + hh, z1), role),
            gbox((cx - hw + r * 0.3, cy - hh + r * 0.3, z0), (cx + hw - r * 0.3, cy + hh - r * 0.3, z1), role)]


def sentinel_parts():
    """Привратник (п. 4.86, проработан в п. 4.90): сгорбленный каменный страж поменьше — голова вжата в плечи, один
    круглый глаз в глазнице, башенный щит со скруглёнными углами и кристаллом-умбоном в левой руке; в правой — копьё:
    своя кость с осью в кулаке, древко сквозь кулак поперёк предплечья (в покое — стоймя у бока, пяткой к земле; в
    выпаде — остриём вперёд); на спине — гнездо с веером из трёх кристаллов."""
    foot = (round4((-4.8, 0.05, -3.4), (-0.4, 1.3, 2.2), "boot") + ball(-3.7, 0.7, -3.45, 0.6, "toe") + ball(-1.5, 0.7, -3.45, 0.6, "toe"))
    shin = GP("shin_r", (-2.6, 4.0, 0), round4((-4.3, 1.1, -1.8), (-0.9, 4.5, 1.8), "forearm") + foot + ball(-2.6, 4.3, -1.95, 0.8, "plate"))
    leg = GP("leg_r", (-2.6, 7.6, 0), round4((-4.6, 4.05, -2.1), (-0.6, 8.25, 2.1), "thigh"), children=[shin])
    tasset = rrect_xy(-2.1, 6.7, -3.35, -2.6, 1.35, 1.5, 0.5, "plate")
    body = (round4((-4.5, 7.1, -2.9), (4.5, 10.45, 2.9), "belt") + round4((-5.2, 10.25, -3.3), (5.2, 12.75, 3.3), "chest")
            + round4((-5.8, 12.45, -3.7), (5.8, 15.4, 3.7), "chest") + round4((-5.6, 15.05, -3.5), (5.6, 17.55, 3.5), "chest")
            + round4((-6.5, 16.3, -3.3), (6.5, 18.75, 3.3), "plate") + round_xy(0, 13.7, -4.15, -3.4, 1.25, 1.25, "rose")
            + tasset + mirror_x(tasset))
    cheek = [gbox((-2.95, 17.3, -3.7), (-2.1, 19.2, -1.0), "plate")]
    head = GP("head", (0, 17.6, -1.4), round4((-2.6, 17.4, -4.0), (2.6, 21.0, 0.8), "helm") + round4((-2.2, 20.75, -3.6), (2.2, 21.7, 0.4), "helm")
              + round_xy(0, 19.4, -4.2, -3.6, 1.6, 1.15, "socket") + round_xy(0, 19.4, -4.32, -4.1, 0.75, 0.62, "eye")
              + [gbox((-2.9, 20.55, -4.4), (2.9, 21.25, -3.3), "brow")] + cheek + mirror_x(cheek))
    neck = GP("neck", (0, 17.2, -1.0), children=[head])
    # копьё: в позе привязки — вдоль z сквозь кулак (ось кости — центр кулака), поворот задают анимации
    spear = GP("spear", (-6.4, 5.0, 0.0), [gbox((-6.75, 4.65, -17.4), (-6.05, 5.35, 7.6), "wood"),
                                           gbox((-6.95, 4.45, 7.4), (-5.85, 5.55, 8.4), "band"),
                                           gbox((-7.0, 4.4, -18.0), (-5.8, 5.6, -17.0), "band"),
                                           gbox((-6.9, 4.5, -12.6), (-5.9, 5.5, -11.8), "band"),
                                           gbox((-7.25, 4.65, -21.6), (-5.55, 5.35, -17.9), "crystal"),
                                           gbox((-6.75, 4.15, -21.6), (-6.05, 5.85, -17.9), "crystal"),
                                           gbox((-6.8, 4.6, -23.2), (-6.0, 5.4, -21.5), "crystal"),
                                           gbox((-6.6, 4.8, -24.0), (-6.2, 5.2, -23.1), "crystal")])
    knuckles = []
    for x in (-7.3, -6.4, -5.5):
        knuckles += ball(x, 5.4, -1.75, 0.42, "knuckle")
    hand_r = GP("forearm_r", (-6.4, 11.0, 0), ball(-6.4, 11.0, 0, 1.55, "joint") + round4((-7.9, 6.75, -1.9), (-4.9, 11.2, 1.9), "forearm")
                + round4((-8.1, 6.3, -2.1), (-4.7, 7.2, 2.1), "cuff") + round4((-7.8, 3.7, -1.8), (-5.0, 6.45, 1.8), "fist") + knuckles,
                children=[spear])
    pl_r = round4((-8.8, 16.65, -3.0), (-4.2, 18.85, 3.0), "plate") + round4((-9.2, 15.35, -3.3), (-5.0, 16.8, 3.3), "plate")
    arm_r = GP("arm_r", (-6.0, 16.6, 0), ball(-6.3, 16.6, 0, 1.9, "joint") + round4((-7.8, 10.9, -1.9), (-4.8, 16.2, 1.9), "upper_arm") + pl_r,
               children=[hand_r])
    # щит: башенный, скруглённые углы, каменная кайма за ним, кристалл-умбон, ремень к предплечью
    shield = GP("shield", (6.6, 9.0, -3.0), rrect_xy(6.6, 9.8, -5.0, -4.15, 3.3, 7.8, 1.0, "shield")
                + rrect_xy(6.6, 9.8, -4.35, -3.75, 3.65, 8.15, 1.25, "band") + round_xy(6.6, 11.0, -5.45, -4.85, 1.05, 1.05, "crystal")
                + [gbox((5.8, 7.6, -3.8), (7.4, 9.1, -1.85), "band")])
    hand_l = GP("forearm_l", (6.4, 11.0, 0), ball(6.4, 11.0, 0, 1.55, "joint") + mirror_x(round4((-7.9, 6.75, -1.9), (-4.9, 11.2, 1.9), "forearm")
                + round4((-8.1, 6.3, -2.1), (-4.7, 7.2, 2.1), "cuff") + round4((-7.8, 3.7, -1.8), (-5.0, 6.45, 1.8), "fist")),
                children=[shield])
    arm_l = GP("arm_l", (6.0, 16.6, 0), ball(6.3, 16.6, 0, 1.9, "joint") + mirror_x(round4((-7.8, 10.9, -1.9), (-4.8, 16.2, 1.9), "upper_arm") + pl_r),
               children=[hand_l])
    spikes = [GP("spike_a", (-1.0, 17.4, 4.3), stick(-1.0, 18.6, 4.3, 0.7, 1.5, "crystal") + stick(-1.0, 20.4, 4.3, 0.35, 0.4, "crystal"), rot=(0, 0, -24)),
              GP("spike_b", (0, 17.4, 4.3), stick(0, 19.3, 4.3, 0.8, 2.1, "crystal") + stick(0, 21.8, 4.3, 0.4, 0.5, "crystal"), rot=(-8, 0, 0)),
              GP("spike_c", (1.0, 17.4, 4.3), stick(1.0, 18.3, 4.3, 0.6, 1.1, "crystal") + stick(1.0, 19.7, 4.3, 0.3, 0.35, "crystal"), rot=(0, 0, 30))]
    back = GP("crown", (0, 18, 4.0), round4((-2.4, 14.6, 3.3), (2.4, 17.5, 5.3), "back_stone") + round4((-1.8, 13.9, 3.6), (1.8, 14.75, 5.0), "back_stone"),
              children=spikes)
    torso = GP("torso", (0, 7.6, 0), body, children=[neck, arm_r, arm_l, back], rot=(10, 0, 0))
    neck.rot = (-10, 0, 0)
    return [GP("root", (0, 0, 0), children=[torso] + side(leg))]


def inlay(color):
    """Светящаяся вставка по краю грани (рамка в пикселе от края) — рунный паз без знаков."""
    def fn(t, g, x, y, w, h, rnd):
        if w < 3 or h < 3:
            return
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        for i in range(K, W - K):
            for j in (K, H - K - 1):
                t.fput(X + i, Y + j, color)
                g.fput(X + i, Y + j, mix(color, 0x000000, 0.3))
        for j in range(K, H - K):
            for i in (K, W - K - 1):
                t.fput(X + i, Y + j, color)
                g.fput(X + i, Y + j, mix(color, 0x000000, 0.3))
    return fn


def portal_swirl(face, t, g, x, y, w, h, rnd):
    """Завеса портала: фиолетовые витки к середине, светится целиком."""
    if face in ("up", "down"):
        return
    X, Y, W, H = _full(t, x, y, w, h)
    for j in range(H):
        for i in range(W):
            u, v = (i + 0.5) / W - 0.5, (j + 0.5) / H - 0.5
            r = math.hypot(u * 1.3, v)
            a = math.atan2(v, u)
            s = math.sin(a * 3 + r * 22)
            c = mix(0x2A0A48, 0xD8A8FF, max(0.0, min(1.0, 0.35 + 0.35 * s + (0.5 - r) * 0.6)))
            t.fput(X + i, Y + j, c)
            g.fput(X + i, Y + j, mix(c, 0x000000, 0.25))


def glow_crack(color, chance=0.6, n=1):
    """Светящаяся трещина в камне (п. 4.90): ломаная от края грани вглубь с отростком — вместо рамок-пазов, которые
    на каждой плите читались окошками."""
    def brush(face, t, g, x, y, w, h, rnd):
        if w < 3 or h < 3:
            return
        X, Y, W, H = _full(t, x, y, w, h)
        for _ in range(n):
            if rnd.random() > chance:
                continue
            side = rnd.randrange(4)
            i, j = ((rnd.randrange(W), 0), (rnd.randrange(W), H - 1), (0, rnd.randrange(H)), (W - 1, rnd.randrange(H)))[side]
            di, dj = ((rnd.choice((-1, 1)), 1), (rnd.choice((-1, 1)), -1), (1, rnd.choice((-1, 1))), (-1, rnd.choice((-1, 1))))[side]
            length = int(min(W, H) * rnd.uniform(0.6, 1.1)) + 2
            branch = rnd.randrange(2, max(3, length))
            for step in range(length):
                if not (0 <= i < W and 0 <= j < H):
                    break
                t.fput(X + i, Y + j, color, 240)
                g.fput(X + i, Y + j, mix(color, 0x000000, 0.3))
                if step == branch:
                    bi, bj = i, j
                    for _ in range(length // 3):
                        bi, bj = bi + di, bj - dj if side < 2 else bj + dj
                        if 0 <= bi < W and 0 <= bj < H:
                            t.fput(X + bi, Y + bj, mix(color, 0x000000, 0.25), 220)
                            g.fput(X + bi, Y + bj, mix(color, 0x000000, 0.55))
                if rnd.random() < 0.5:
                    i += di
                else:
                    j += dj
                if rnd.random() < 0.25:
                    i, j = i + (di if rnd.random() < 0.5 else 0), j + (dj if rnd.random() < 0.5 else 0)
    return brush


def inner_rim(color):
    """Нижний ряд грани светится (п. 4.90): у клиновидных камней арки — внутренняя кромка свода, вместе — дуга света."""
    def fn(t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for i in range(W):
            for j in range(H - t.k, H):
                t.fput(X + i, Y + j, color)
                g.fput(X + i, Y + j, mix(color, 0x000000, 0.2))
    return fn


def rune_dot(color):
    """Светящаяся точка-руна в середине грани (п. 4.90): камни розы, рунные камни."""
    def fn(t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        r = max(1, min(W, H) // 4)
        cx, cy = W // 2, H // 2
        for j in range(cy - r, cy + r):
            for i in range(cx - r, cx + r):
                if 0 <= i < W and 0 <= j < H and (i - cx + 0.5) ** 2 + (j - cy + 0.5) ** 2 <= r * r:
                    t.fput(X + i, Y + j, color)
                    g.fput(X + i, Y + j, mix(color, 0x000000, 0.15))
    return fn


def guardian_skin(pal, eye, glow, joint=DEEP):
    base = golem_skin(pal, "stone", eye=eye, joint=joint)
    b = dict(base.brushes)
    plate_pal = [mix(c, 0xFFFFFF, 0.08) for c in pal]
    stone = layered(surface(pal, 2, 3), on_faces(ALL_FACES, cracks(pal)))
    b.update({
        "plate": layered(surface(plate_pal, 3, 4), on_faces(("front", "back", "left", "right", "up"), inlay(glow))),
        "chest": layered(b["chest"], on_faces(("left", "right", "back"), inlay(mix(glow, 0x000000, 0.25)))),
        "arch": layered(surface(pal, 2, 3), on_faces(("front", "back"), inlay(glow))),
        "keystone": glow_fill(mix(glow, 0xFFFFFF, 0.2), 0xFFFFFF),
        "portal": portal_swirl, "socket": surface([0x08060C, 0x0E0A14, 0x140E1C, 0x1A1424, 0x221A2E, 0x2A2038], 1, 2),
        "core": glow_fill(glow, mix(glow, 0xFFFFFF, 0.7)), "eye": glow_fill(eye, mix(eye, 0xFFFFFF, 0.6)),
        "crystal": glow_fill(mix(glow, 0xFFFFFF, 0.15), mix(glow, 0xFFFFFF, 0.65)),
        "rune_stone": layered(surface(pal, 3, 4), on_faces(ALL_FACES, inlay(glow))),
        "chain": surface(IRON, 2, 4), "joint": surface(joint, 1, 2), "wood": surface(HANDLE, 2, 3),
        "shield": layered(surface(plate_pal, 2, 3), on_faces(("front",), inlay(glow))),
        "belt": surface(joint, 1, 2), "back_stone": surface(pal, 2, 3),
    })
    # п. 4.90: рамки-пазы на каждой плите читались окошками → светящиеся трещины в камне; камни розы и рунные —
    # с точкой-руной; клиновидные камни арки — светлая внутренняя кромка (дуга света)
    dim = mix(glow, 0x000000, 0.25)
    b.update({
        "plate": layered(surface(plate_pal, 3, 4), glow_crack(glow, 0.55)),
        "chest": layered(stone, glow_crack(dim, 0.3)),
        "arch": layered(stone, glow_crack(dim, 0.45)), "arch_trim": surface(plate_pal, 3, 4),
        "vous": layered(surface(pal, 2, 3), on_faces(("front", "back"), inner_rim(glow)), glow_crack(dim, 0.3)),
        "rose": layered(surface(plate_pal, 3, 4), on_faces(("front",), rune_dot(glow))),
        "rune_stone": layered(surface(pal, 3, 4), on_faces(("front", "back", "left", "right"), rune_dot(glow))),
        "core_hi": glow_fill(mix(glow, 0xFFFFFF, 0.75), 0xFFFFFF),
        "helm": layered(surface(pal, 2, 3), on_faces(ALL_FACES, cracks(pal))), "face": surface(plate_pal, 2, 3),
        "brow": surface(plate_pal, 3, 4), "toe": surface(plate_pal, 3, 4), "knuckle": surface(plate_pal, 3, 4),
        "cuff": surface(IRON, 2, 4), "band": layered(surface(joint, 3, 4), on_faces(("front", "back", "left", "right"), rune_dot(dim))),
        "crest": surface(joint, 2, 4), "horn": layered(surface(plate_pal, 3, 5), glow_crack(glow, 0.35)),
    })
    # п. 4.94: валун — светлый туф с яркими трещинами, иначе над головой он сливался с тёмными руками в «бочку»
    tuff = [mix(c, 0x9A988E, 0.4) for c in pal]
    b.update({
        "boulder": layered(surface(tuff, 3, 4), glow_crack(glow, 0.6)),
        "boulder_hi": layered(surface([mix(c, 0xC0BCB2, 0.45) for c in pal], 3, 4), on_faces(ALL_FACES, cracks(tuff))),
    })
    return Skin(b)


def guardian():
    skins = {"construct_guardian": guardian_skin(STONE, 0xC860F0, 0xB070F0)}
    entity_model("threshold_guardian", [p.epart() for p in guardian_parts()], skins, 256, 256)
    entity_model("threshold_sentinel", [p.epart() for p in sentinel_parts()],
                 {"construct_sentinel": guardian_skin(GREY, 0x9A6CE0, 0x8A6AC8)}, 256, 128)


# ---------- Часть 5в: существа мира (п. 4.75) — мотылёк, Друзник, Грозовик, Хранитель рощи, скат Изнанки ----------
# Те же правила, что у порченых мобов (п. 4.54): части в «верхних» координатах, морда к −z, парные кости _r.

def _full(t, x, y, w, h):
    K = t.k
    return x * K, y * K, w * K, h * K


def wing_brush(pal, glow, eyespot=True, band=False):
    """Крыло мотылька — плоскость: силуэт вырезан прозрачностью (к кончику шире), жилки от корня, кайма-шашечка,
    на переднем — «глазок» (светится), на заднем — светлая дуга. Снизу то же, но бледнее и без свечения."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face not in ("up", "down"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        under = face == "down"
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W, (j + 0.5) / H
                half = 0.5 * (0.5 + 0.5 * u)
                du, dv = (u - 0.5) / 0.5, (v - 0.5) / half
                r2 = du * du + dv * dv
                if r2 > 1.0:
                    continue
                c = pal[3 if rnd.random() < 0.7 else 4]
                if u < 0.22:
                    c = pal[1]
                vein = r2 < 0.8 and min(abs(dv - k * du) for k in (-0.8, -0.25, 0.25, 0.8)) < 0.08
                if vein:
                    c = pal[1]
                gl = None
                if r2 > 0.74:
                    c = pal[5] if ((i // t.k) + (j // t.k)) % 2 else pal[0]
                    if rnd.random() < 0.12:
                        gl = mix(glow, 0x000000, 0.45)
                if eyespot:
                    # п. 4.114: «глазок» — капля остриём к корню крыла, светлая у кончика, тает к краям (рамка в рамке
                    # из четырёх колец читалась квадратным экраном)
                    ex, ey = (i + 0.5 - 0.66 * W) / t.k, (j + 0.5 - 0.5 * H) / t.k
                    e = math.hypot(ex if ex > 0 else ex * 0.52, ey) / 1.75
                    if e < 1.0:
                        m = 1 - e
                        c = mix(pal[0], glow, min(1.0, 0.35 + m * 1.1)) if e > 0.3 else mix(glow, 0xFFFFFF, 0.6)
                        gl = mix(0x000000, glow, min(0.9, 0.2 + m))
                if band and 0.55 < u < 0.68 and r2 < 0.74:
                    c, gl = mix(glow, pal[4], 0.3), mix(glow, 0x000000, 0.4)
                if under:
                    c = mix(c, 0xF0E8D8, 0.3)
                    gl = None
                t.fput(X + i, Y + j, c)
                if gl is not None:
                    g.fput(X + i, Y + j, gl)
    return brush


def plume_brush(pal, tip=False):
    """Перистый ус (п. 4.114): частые бородки под углом от стержня, контур — лист: к верхушке (tip) сужается, к корню тоже.
    Прежняя гребёнка столбцами разной высоты читалась рваной тряпкой."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        for j in range(H):
            v = (j + 0.5) / H                       # 0 — верх
            half = (0.16 + 0.84 * math.sin(math.pi * min(1.0, 0.04 + v * 0.62))) if tip else (1.0 - 0.45 * max(0.0, v - 0.45) / 0.55)
            for i in range(W):
                u = (i + 0.5) / W * 2 - 1
                if abs(u) > half:
                    continue
                stem = abs(u) < 0.14
                barb = ((j + int(abs(u) * W * 0.5)) // max(1, K // 2)) % 2 == 0
                if stem or barb:
                    t.fput(X + i, Y + j, pal[4 if stem else 3 if abs(u) < half * 0.7 else 2])
    return brush


def moth_tail(pal, glow):
    """Шлейф заднего крыла (п. 4.114): узкая лента расширяется к концу листком; кромка светлая, конец светится."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face not in ("up", "down"):
            return
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            v = (j + 0.5) / H
            v = v if face == "down" else 1 - v      # 0 — у крыла, 1 — конец
            half = 0.34 + 0.3 * (1 - v) ** 2 + 0.5 * math.exp(-((v - 0.68) / 0.24) ** 2)
            half *= 1.0 if v < 0.7 else 1 - ((v - 0.7) / 0.3) ** 1.7
            for i in range(W):
                u = (i + 0.5) / W * 2 - 1
                if abs(u) > half:
                    continue
                k = abs(u) / max(half, 1e-3)
                c = pal[5] if k > 0.78 else mix(pal[3], pal[4], 1 - k)
                e = max(0.0, 1 - ((v - 0.72) / 0.2) ** 2 - (u / 0.6) ** 2)
                if e > 0:
                    c = mix(c, glow, min(1.0, e * 1.2))
                    if face == "up":
                        g.fput(X + i, Y + j, mix(0x000000, glow, min(0.8, e)))
                t.fput(X + i, Y + j, mix(c, 0xF0E8D8, 0.25) if face == "down" else c)
    return brush


def facet_crystal(color, glow_k=0.35):
    """Кристалл: светлое ребро слева, к правому краю темнее, верх светлый; искорки; светится (слабее, чем ядро)."""
    light, dark = mix(color, 0xFFFFFF, 0.55), mix(color, 0x000000, 0.35)
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                if face in ("up", "down"):
                    c = mix(light, 0xFFFFFF, 0.3) if (i + j) % 3 == 0 else light
                else:
                    u = i / max(1, W - 1)
                    c = mix(light, color, min(1.0, u * 1.7)) if u < 0.6 else mix(color, dark, (u - 0.6) / 0.4)
                    if j < t.k:
                        c = mix(c, 0xFFFFFF, 0.45)
                if rnd.random() < 0.05:
                    c = mix(c, 0xFFFFFF, 0.6)
                t.fput(X + i, Y + j, c)
                g.fput(X + i, Y + j, mix(c, 0x000000, glow_k))
    return brush


def scutes(pal, tint, fleck=None, lo=2, hi=3):
    """Панцирь: щитки со швами (ряды со сдвигом), рельеф, тень к низу; редкие вросшие крупинки кристалла."""
    p = [mix(c, tint, 0.16) for c in pal]
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = _full(t, x, y, w, h)
        cell = 4 * K
        hm = np.zeros((H, W))
        for j in range(H):
            for i in range(W):
                cx = (i + ((j // cell) % 2) * cell // 2) % cell
                cy = j % cell
                edge = min(cx, cell - 1 - cx, cy, cell - 1 - cy)
                hm[j, i] = min(1.0, edge / K) * 0.9
        hm += bumps(rnd, W, H, max(1, W * H // 24), 0.5 * K, 1.0 * K, 0.25, wrap=False)
        albedo = rnd_field(rnd, W, H, 0.3)
        if face not in ("up", "down") and H > 3 * K:
            albedo -= np.clip(np.mgrid[0:H, 0:W][0] / H - 0.6, 0, 1) * 1.4
        paint_lit(t, X, Y, hm, albedo, p, lo, hi, strength=1.6, wrap=False)
        if fleck:
            for _ in range(max(1, W * H // (60 * K * K))):
                i, j = rnd.randrange(W - 1), rnd.randrange(H - 1)
                for dx, dy in ((0, 0), (1, 0), (0, 1)):
                    t.fput(X + i + dx, Y + j + dy, fleck)
                    g.fput(X + i + dx, Y + j + dy, mix(fleck, 0x000000, 0.5))
    return brush


def cloud_brush(pal, flash=0xBFE8FF):
    """Туча: клубы-бугры, низ темнее, верх светлее; в толще — редкие ломаные проблески молний (светятся)."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = _full(t, x, y, w, h)
        hm = bumps(rnd, W, H, max(2, W * H // 10), 0.8 * K, 2.0 * K, 1.0, wrap=False, sign=1)
        albedo = rnd_field(rnd, W, H, 0.2) + (0.5 if face == "up" else -0.8 if face == "down" else 0.0)
        paint_lit(t, X, Y, hm, albedo, pal, 2, 4, strength=1.4, wrap=False)
        if face == "up":
            return
        # п. 4.103: проблесков по площади грани (с долей на мелких гранях); прежде на каждой грани хоть один — туча
        # из многих клубов пестрела искрами
        n = W * H / (160 * K * K)
        for _ in range(int(n) + (1 if rnd.random() < n - int(n) else 0)):
            i, j = rnd.randrange(W), rnd.randrange(max(1, H // 2))
            for k in range(rnd.randint(3, 5) * K):
                i = max(0, min(W - 1, i + rnd.choice((-1, 0, 0, 1))))
                if j + k < H:
                    t.fput(X + i, Y + j + k, flash)
                    g.fput(X + i, Y + j + k, mix(flash, 0x000000, 0.4))
    return brush


def leaf_brush(pal, blossom=None, holes=0.12):
    """Листва на модели: бугры-гроздья с просветами (видно внутренние грани — объём), снизу темнее; цветы светятся."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = _full(t, x, y, w, h)
        hm = bumps(rnd, W, H, max(2, W * H // 5), 0.7 * K, 1.5 * K, 1.0, wrap=False, sign=1)
        hm2 = hm + rnd_field(rnd, W, H, 0.5)
        mask = (hm2 > np.quantile(hm2, holes)).astype(float)
        albedo = rnd_field(rnd, W, H, 0.3) + (0.35 if face == "up" else -0.5 if face == "down" else 0.0)
        paint_lit(t, X, Y, hm, albedo, pal, 2, 3, strength=1.7, wrap=False, alpha=mask)
        if blossom:
            for _ in range(max(1, W * H // (90 * K * K))):
                i, j = rnd.randrange(W - 1), rnd.randrange(H - 1)
                if mask[j, i]:
                    for dx, dy in ((0, 0), (1, 0), (0, 1), (1, 1)):
                        c = 0xFFFFFF if (dx, dy) == (0, 0) else blossom
                        t.fput(X + i + dx, Y + j + dy, c)
                        g.fput(X + i + dx, Y + j + dy, mix(c, 0x000000, 0.3))
    return brush


def bark_brush(pal, veins=None):
    """Кора: продольные волокна с изгибом, трещины (светлые жилки серебрянника в части трещин), торцы — кольца."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = _full(t, x, y, w, h)
        ys, xs = np.mgrid[0:H, 0:W]
        if face in ("up", "down"):
            rr = np.sqrt((xs - W / 2) ** 2 + (ys - H / 2) ** 2)
            hm = np.sin(rr * 1.3 / K) * 0.4
        else:
            ph = rnd.random() * 6
            hm = np.sin(xs * 2.0 / K + np.sin(ys * 0.35 / K + ph) * 0.9) * 0.6
        cracks = []
        if face not in ("up", "down"):
            for _ in range(max(1, W // (3 * K))):
                i, j0, n = rnd.randrange(W), rnd.randrange(H), rnd.randint(3 * K, 7 * K)
                for k in range(n):
                    if 0 <= j0 + k < H:
                        hm[j0 + k, i] -= 1.2
                        cracks.append((i, j0 + k))
        paint_lit(t, X, Y, hm, rnd_field(rnd, W, H, 0.3), pal, 2, 3, strength=1.4, wrap=False, relief=0.9)
        if veins:
            for (i, j) in cracks[::3]:
                t.fput(X + i, Y + j, veins)
    return brush


def bark3d(pal, veins=None, seed=7, fn=None):
    """Кора по телу (п. 4.103): борозды — неровные вытянутые вверх полосы поля _waves через стыки брусков (синус
    по каждой грани давал ровные «прутья»); по части борозд — светлые жилки (серебрянник); fn — светотень."""
    f = _waves(seed, 1.3)
    vc = None if veins is None else np.array(rgba(veins)[:3], dtype=float)
    lit = fn or (lambda X, Y, Z: np.ones_like(X))

    def groove(X, Y, Z, rgb):
        v = f(X, Y * 0.18, Z)
        dark = np.clip((-v - 1.0) / 0.35, 0, 1)   # узкие борозды (широкие пятна читались камуфляжем)
        out = rgb * (1 - 0.42 * dark[..., None]) * (1 + 0.08 * np.clip((v - 0.9) / 0.6, 0, 1))[..., None]
        if vc is not None:
            k = np.clip(1 - np.abs(v + 1.5) / 0.08, 0, 1) * 0.7
            out = out * (1 - k[..., None]) + vc * k[..., None]
        return out * lit(X, Y, Z)[..., None]
    return layered(surface(pal, 2, 3, edge=False), body_brush(groove, faces=("right", "front", "left", "back")),
                   body_brush(lambda X, Y, Z, rgb: rgb * lit(X, Y, Z)[..., None], faces=("up", "down")))


def keeper_face(pal, eye, veins=None):
    """Лицо Хранителя: кора. п. 4.105: глаза — тёмные дупла-гнёзда (socket) и в них тлеющие глаза из набора лица."""
    return bark_brush(pal, veins)


def ray_brush(top, under, spot, lines=False, spots=True):
    """Скат: спина тёмная, по ней светящиеся пятна; брюхо светлое, на нём — светящиеся жаберные дуги."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        X, Y, W, H = _full(t, x, y, w, h)
        pal = under if face == "down" else top
        hm = bumps(rnd, W, H, max(1, W * H // 14), 0.7 * K, 1.6 * K, 0.5, wrap=False)
        albedo = rnd_field(rnd, W, H, 0.22)
        paint_lit(t, X, Y, hm, albedo, pal, 2, 3, strength=1.3, wrap=False)
        if face == "up" and spots and W > K and H > K:
            for _ in range(max(1, W * H // (22 * K * K))):
                i, j = rnd.randrange(W - K), rnd.randrange(H - K)
                c = spot if rnd.random() < 0.7 else mix(spot, 0xFFFFFF, 0.5)
                for dy in range(K):
                    for dx in range(K):
                        t.fput(X + i + dx, Y + j + dy, c)
                        g.fput(X + i + dx, Y + j + dy, mix(c, 0x000000, 0.2))
        if face == "down" and lines and H > 4 * K and W > 4 * K:
            # брюхо (п. 4.101): светящиеся жаберные полосы читались решёткой «≡» → редкие тусклые огоньки-фотофоры
            # по краю брюха, пара покрупнее у пасти
            for k in range(14):
                a = rnd.uniform(0, 2 * math.pi)
                i = int(W / 2 + math.cos(a) * (W / 2 - 1.5 * K) * rnd.uniform(0.75, 1.0))
                j = int(H / 2 + math.sin(a) * (H / 2 - 1.5 * K) * rnd.uniform(0.75, 1.0))
                c = mix(spot, 0x000000, rnd.uniform(0.25, 0.5))
                for dy in range(K):
                    for dx in range(K):
                        t.fput(X + i + dx, Y + j + dy, c)
                        g.fput(X + i + dx, Y + j + dy, mix(c, 0x000000, 0.35))
    return brush


def flat_dark(c):
    def brush(face, t, g, x, y, w, h, rnd):
        t.rect(x, y, x + w, y + h, c)
    return brush


# --- Эфирный мотылёк: пушистое тельце, перистые усы, четыре крыла-плоскости с «глазками» ---

MOTH_FUR = [0x4A3E30, 0x6E5E4A, 0x928066, 0xB4A284, 0xD4C4A4, 0xF0E6CC]


def moth_parts():
    """Эфирный мотылёк (п. 4.101 — проработан): пушистая грудь-шар с воротником из пуховых комков, круглая голова
    с большими фасеточными глазами и свёрнутым хоботком, перистые усы, брюшко из сужающихся круглых колец с кисточкой,
    ножки в два звена; крылья — плоскости с вырезанным краем (рисунок в текстуре)."""
    # п. 4.103: грудь, голова, глаза, воротник — шары; брюшко сужается плавно; ножки в два звена с коленом
    legs = []
    for z, sp in ((-1.6, -0.4), (-0.3, 0.0), (1.0, 0.5)):
        legs += ([gbox((-2.6, 4.6, z - 0.2), (-1.2, 5.0, z + 0.2), "leg")] + ball(-2.65, 4.8, z, 0.28, "leg")
                 + loft_y([(4.8, -2.7, z + sp * 0.3, 0.2, 0.2), (3.0, -2.75, z + sp, 0.16, 0.16)], "leg", k=0.02))
    # п. 4.114: усы — перья в два звена, расходятся в стороны и дугой наружу (прямые, наклонённые внутрь, спереди
    # скрещивались в «X»)
    tip = GP("antenna_tip_r", (-0.6, 9.5, -4.2), [gbox((-0.76, 9.4, -4.36), (-0.44, 11.7, -4.04), "antenna"),
                                                  gbox((-1.75, 9.5, -4.2), (0.35, 12.1, -4.2), "plume_tip")], rot=(-14, 0, -24))
    ant = GP("antenna_r", (-0.6, 7.4, -4.2), [gbox((-0.8, 7.3, -4.4), (-0.4, 9.6, -4.0), "antenna"),
                                              gbox((-1.85, 7.9, -4.2), (0.45, 9.7, -4.2), "plume")], rot=(-38, 0, -34), children=[tip])
    head = GP("head", (0, 6.6, -2.4), sphere(0, 6.4, -3.7, 1.35, "head") + sphere(-1.15, 6.7, -3.95, 0.74, "eye") + sphere(1.15, 6.7, -3.95, 0.74, "eye")
              + [gbox((-0.22, 4.6, -4.75), (0.22, 5.4, -4.3), "mouth"), gbox((-0.22, 4.45, -4.45), (0.22, 4.85, -3.95), "mouth")],
              children=side(ant))
    neck = GP("neck", (0, 6.6, -2.4), children=[head])
    abdomen = GP("abdomen", (0, 6.0, 1.2), loft_zf([(1.0, 5.6, 1.45, 1.35), (3.0, 5.55, 1.5, 1.4), (5.0, 5.45, 1.2, 1.12), (6.6, 5.35, 0.85, 0.8)], "abdomen", k=0.04)
                 + loft_z([(6.4, 5.3, 0.72, 0.66), (7.6, 5.25, 0.48, 0.45)], "fur_tip", k=0.03)
                 + sphere(0, 5.25, 7.7, 0.5, "fur_tip"), rot=(-8, 0, 0))
    fore = GP("wing_r", (-1.6, 7.0, -1.0), [gbox((-12.6, 7.0, -6.4), (-1.6, 7.0, 2.6), "forewing")], rot=(0, 0, 8))
    hind = GP("hindwing_r", (-1.4, 6.6, 1.0), [gbox((-9.4, 6.6, -0.6), (-1.4, 6.6, 7.2), "hindwing")], rot=(0, 0, 4),
              children=[GP("hindtail_r", (-4.6, 6.6, 6.0), [gbox((-6.0, 6.47, 5.4), (-3.4, 6.47, 13.4), "hindtail")], rot=(0, 9, 0))])
    ruff = (sphere(0, 7.7, -2.2, 1.05, "collar") + sphere(-1.45, 6.9, -2.3, 0.9, "collar") + sphere(1.45, 6.9, -2.3, 0.9, "collar")
            + sphere(-0.9, 5.4, -2.5, 0.75, "collar") + sphere(0.9, 5.4, -2.5, 0.75, "collar"))
    body = sphere(0, 6.1, -0.5, 1.95, "thorax") + sphere(0, 7.3, 0.2, 1.3, "thorax") + ruff + legs + mirror_x(legs)
    torso = GP("torso", (0, 6.0, 0), body, children=[neck, abdomen] + side(fore) + side(hind))
    return [GP("root", (0, 0, 0), children=[torso])]


def moth_skin(wing, glow):
    hind = [mix(c, 0x000000, 0.18) for c in wing]
    f = fur(MOTH_FUR)
    return Skin({
        "*": f,
        "collar": fur([mix(c, 0xFFFFFF, 0.25) for c in MOTH_FUR]),
        # кольца брюшка по телу (п. 4.103): полоса через каждую единицу z, а не на каждой грани своя
        "abdomen": layered(f, body_brush(lambda X, Y, Z, rgb: rgb * (1 - 0.22 * (np.cos(Z * math.pi) > 0.55)[..., None]))),
        "fur_tip": fur([mix(c, wing[3], 0.4) for c in MOTH_FUR]),
        "forewing": wing_brush(wing, glow, eyespot=True), "hindwing": wing_brush(hind, glow, eyespot=False, band=True),
        "hindtail": moth_tail(hind, glow),
        "eye": glow_fill(mix(glow, 0x000000, 0.55), mix(glow, 0xFFFFFF, 0.2)),
        "antenna": surface(MOTH_FUR, 1, 2), "plume": plume_brush(MOTH_FUR), "plume_tip": plume_brush(MOTH_FUR, tip=True), "leg": surface(MOTH_FUR, 0, 1),
        "mouth": flat_dark(0x1A120C),
    })


def ether_moth():
    skins = {
        "ether_moth": moth_skin([0x6A4416, 0x9A6A22, 0xC8942E, 0xE8B848, 0xF8D676, 0xFFF0B8], 0xFFF2A0),
        "ether_moth_azure": moth_skin([0x1C406A, 0x2A5E92, 0x3C80BC, 0x5CA4DC, 0x88C6F0, 0xC0E6FF], 0x9CF0FF),
        "ether_moth_violet": moth_skin([0x40205E, 0x5E3288, 0x7E48B0, 0xA066D0, 0xC08CE8, 0xE2C0FA], 0xE0A8FF),
    }
    entity_model("ether_moth", [p.epart() for p in moth_parts()], skins, 128, 128)


# --- Друзник: черепаха-броненосец с друзой Шардита на панцире; стихия — по месту, где родился ---

SHELL = [0x2A2622, 0x3E3832, 0x564E44, 0x6E6456, 0x8A7E6C, 0xA89A84]
HIDE = [0x3A342E, 0x524A42, 0x6C6258, 0x887C70, 0xA49688, 0xC0B2A2]
SHARD_GLOW = {"ignis": 0xF06A30, "aqua": 0x4AA0F0, "terra": 0x8ABA4A, "ventus": 0xF0EAB0, "ordo": 0xF4F4FF, "chaos": 0x9A6AD8}


def shardback_parts():
    """Друзник (п. 4.101 — проработан): панцирь куполом из круглых ярусов на широкой кромке, друза — гранёные
    кристаллы вразнобой с наклоном; голова круглая с надбровьем, клюв с загнутым кончиком, глаза-бусины по бокам,
    кристаллики-рожки; шея в складках; хвост из сужающихся колец с кристаллами; ноги-тумбы с когтями."""
    # п. 4.103: панцирь — купол из вложенных уровней от кромки (ярусы стопкой — ступенчатая башня)
    shell = round4((-8.2, 4.4, -9.2), (8.2, 5.8, 9.2), "rim", st=0.08) + round4((-6.0, 3.5, -7.0), (6.0, 4.6, 7.0), "belly", st=0.06)
    for k, a in enumerate((78, 56, 34, 12)):
        c, s_ = math.cos(math.radians(a)), math.sin(math.radians(a))
        shell += round4((-7.6 * c, 5.5 - 0.04 * k, -8.6 * c), (7.6 * c, 5.5 + 7.2 * s_, 8.6 * c), "shell_top" if k == 0 else "shell", st=0.05 * (k + 1))
    specs = [(0, -1, 2.6, 8.0, 0, 0), (-3, 2, 2.0, 6.0, -12, 18), (3, 1.5, 2.2, 6.5, 10, -16), (-1.5, -4.4, 1.8, 5.0, 20, 8),
             (2.6, -3.8, 1.6, 4.5, 18, -14), (-4.0, -1.6, 1.6, 4.0, -6, 24), (1, 4.4, 2.0, 5.0, -22, -6), (-2.2, 4.8, 1.4, 3.5, -26, 14),
             (4.0, 4.0, 1.4, 3.5, -14, -24)]
    crystals = []
    for i, (x, z, w, h, tx, tz) in enumerate(specs):
        y0 = 12.0
        crystals.append(GP(f"crystal_{i}", (x, y0, z), stick(x, y0 + h / 2, z, w / 2, h / 2, "crystal", st=0.06)
                           + stick(x, y0 + h + w * 0.25, z, w / 4, w * 0.35, "crystal_tip", st=0.04), rot=(tx, 0, tz)))
    druse = GP("druse", (0, 12.4, 0), children=crystals)
    jaw = GP("jaw", (0, 5.6, -11), loft_z([(-11.0, 5.0, 2.3, 0.62), (-16.0, 5.0, 1.9, 0.55)], "hide", k=0.04) + round_xy(0, 5.0, -17.0, -15.9, 1.5, 0.5, "beak", st=0.04))
    eye = ball(-2.55, 8.3, -14.8, 0.62, "eye")
    horn = stick(-1.9, 10.9, -13.2, 0.45, 1.1, "crystal", st=0.04)
    head = GP("head", (0, 7, -11), loft_zf([(-11.0, 7.6, 2.6, 2.1), (-13.4, 7.8, 3.0, 2.35), (-16.0, 7.5, 2.5, 2.0)], "head", k=0.06)
              + round_xy(0, 9.6, -15.4, -12.2, 3.2, 0.85, "brow", st=0.06)
              + loft_z([(-15.8, 6.8, 2.1, 1.3), (-17.2, 6.6, 1.6, 1.05), (-18.0, 6.3, 0.9, 0.75)], "beak", k=0.04)
              + [gbox((-0.5, 5.6, -18.4), (0.5, 6.4, -17.6), "beak")]
              + eye + mirror_x(eye) + horn + mirror_x(horn), children=[jaw])
    neck = GP("neck", (0, 7, -8), loft_zf([(-7.4, 6.8, 2.6, 2.3), (-9.6, 6.8, 2.3, 2.05), (-11.6, 6.9, 2.2, 1.95)], "hide", k=0.05)
              + round_xy(0, 6.8, -9.4, -8.6, 2.75, 2.45, "fold", st=0.05),
              children=[head])
    tail = GP("tail", (0, 5.5, 8), loft_z([(8.0, 5.5, 1.75, 1.35), (11.4, 5.45, 1.2, 0.95), (13.6, 5.35, 0.7, 0.58), (15.0, 5.3, 0.35, 0.3)], "hide", k=0.04)
              + stick(0, 7.1, 10.8, 0.45, 0.9, "crystal", st=0.04)
              + stick(0, 6.4, 12.8, 0.32, 0.6, "crystal", st=0.03), rot=(-10, 0, 0))
    claws_f = [gbox((x, 0.05, -8.0), (x + 0.75, 0.85, -7.0), "claw") for x in (-6.9, -5.4, -3.9)]
    leg_f = GP("leg_f_r", (-5, 6, -5), loft_y([(6.6, -5.0, -5.0, 2.1, 1.9), (3.8, -5.0, -5.0, 1.85, 1.7), (1.4, -5.0, -5.0, 2.2, 2.1)], "leg", k=0.05)
               + round4((-7.6, 0.02, -7.4), (-2.4, 1.5, -2.6), "foot", st=0.06) + claws_f)
    claws_h = [gbox((x, 0.05, 1.9), (x + 0.75, 0.85, 2.9), "claw") for x in (-6.9, -4.9)]
    leg_h = GP("leg_h_r", (-5, 6, 5), loft_y([(6.6, -5.0, 5.0, 2.1, 1.9), (3.8, -5.0, 5.0, 1.85, 1.7), (1.4, -5.0, 5.0, 2.2, 2.1)], "leg", k=0.05)
               + round4((-7.6, 0.02, 2.6), (-2.4, 1.5, 7.4), "foot", st=0.06) + claws_h)
    body = GP("body", (0, 7, 0), shell, children=[neck, tail, druse])
    return [GP("root", (0, 0, 0), children=[body] + side(leg_f) + side(leg_h))]


def shardback_skin(element):
    glow = SHARD_GLOW[element]
    tint = SHARDITE[element] if element != "chaos" else 0x3A2A4A
    lit = shade3d(lambda X, Y, Z: 1.0 + 0.06 * np.clip((Y - 6.0) / 4.0, 0, 1) - 0.18 * np.clip((3.0 - Y) / 3.0, 0, 1))
    hide = layered(surface(HIDE, 2, 3, edge=False), lit)   # п. 4.103: без колец-ярусов по каждой грани
    return Skin({
        "*": hide,
        "shell": scutes(SHELL, tint, fleck=glow, lo=3, hi=4), "shell_top": scutes(SHELL, tint, fleck=glow, lo=3, hi=4),
        "rim": surface([mix(c, tint, 0.1) for c in SHELL], 1, 2), "belly": surface(HIDE, 3, 4),
        "crystal": facet_crystal(glow), "crystal_tip": facet_crystal(mix(glow, 0xFFFFFF, 0.3), 0.2),
        "eye": glow_fill(mix(glow, 0x000000, 0.2), 0xFFFFFF),
        "head": hide,
        "brow": surface([mix(c, tint, 0.12) for c in SHELL], 2, 3),
        "beak": surface([0x1A1612, 0x2A241E, 0x3A322A, 0x4C4236, 0x5E5244, 0x726452], 2, 3),
        "claw": surface(BONE, 3, 4), "foot": surface(HIDE, 1, 2), "leg": hide,
        "fold": surface([mix(c, 0x000000, 0.12) for c in HIDE], 2, 3),
    })


def shardback():
    skins = {f"shardback_{e}": shardback_skin(e) for e in SHARDITE}
    entity_model("shardback", [p.epart() for p in shardback_parts()], skins, 256, 256)


# --- Грозовик: тучка с глазами-щёлками, под ней — светящееся ядро-молния в двух рунных кольцах, осколки на орбите ---

STORM_CLOUD = [0x14161E, 0x1E2230, 0x2A3042, 0x384058, 0x48526E, 0x5C6888]


def storm_wisp_parts():
    """Грозовик (п. 4.101 — проработан): туча из круглых клубов разной величины, плоское тёмное днище, косые
    глаза-щёлки в переднем клубе; под тучей — ядро-шар молнии с ярким сердцем (прежнее ядро крестом читалось «плюсом»),
    два рунных кольца, осколки на орбите, зигзаги молний."""
    puffs = []
    for (x, y, z, r) in ((0, 13.2, 0, 5.0), (-4.6, 12.8, 0.4, 3.5), (4.8, 13.0, -0.6, 3.3), (0.5, 16.4, 0.2, 3.5), (-2.8, 15.6, -1.0, 2.6),
                         (3.2, 15.4, 1.4, 2.4), (-0.4, 12.8, -3.6, 3.0), (0.8, 12.6, 3.8, 3.0), (-7.0, 12.2, -1.0, 2.0), (7.1, 12.6, 1.0, 1.8),
                         (1.6, 18.6, -0.4, 1.8)):
        puffs += sphere(x, y, z, r, "cloud", ry=r * 0.85)   # п. 4.103: клубы шарами (крест из двух брусков — кубики)
    puffs += round4((-6.0, 9.9, -4.8), (6.0, 10.8, 4.8), "cloud_dark", st=0.05)
    # п. 4.105: сердитые светящиеся миндалины с белым ядром, моргают (белые бруски читались чёрточками «- -»)
    cloud = GP("cloud", (0, 12, 0), puffs, children=eye_pair((-1.75, 13.25, -6.62), 1.7, 0.9, white=False, lash=0, flick=False,
                                                            pupil=(0.42, 0.46), glint=0, rot=(0, 0, 12)))
    core = GP("core", (0, 6.5, 0), sphere(0, 6.5, 0, 2.7, "core_shell") + ball(0, 6.5, 0, 1.7, "core"))
    ring = GP("ring_tilt", (0, 6.5, 0), rot=(18, 0, 12), children=[
        GP("ring", (0, 6.5, 0), ring_boxes(0, 6.5, 0, 6.0, 12, 0.9, "rune", h=0.6), floating=True)])
    ring2 = GP("ring2_tilt", (0, 6.5, 0), rot=(-24, 0, -20), children=[
        GP("ring2", (0, 6.5, 0), ring_boxes(0, 6.5, 0, 7.2, 8, 0.7, "rune2", h=0.5, phase=0.06), floating=True)])
    # осколки (п. 4.101): наклонные кристаллы-ромбы (узкий — широкий — узкий), а не тёмные плитки со светящейся
    # полосой — те на снимках читались вертикальными палками
    frags = []
    for k, (deg, y, rx, rz) in enumerate(((20, 6.0, 18, 26), (140, 7.2, -22, 14), (260, 5.6, 12, -28))):
        a = math.radians(deg)
        x, z = 9.0 * math.cos(a), 9.0 * math.sin(a)
        frags.append(GP(f"shard_{k}", (x, y, z), crystal3d(x, y, z, 0.62, 1.0, "shard"), rot=(rx, deg, rz)))
    shards = GP("shards", (0, 6.5, 0), [], children=frags, floating=True)

    # молнии (п. 4.101): ломаная из наклонных звеньев (прежние три бруска друг над другом читались палкой). Середины
    # звеньев — на одной вертикали: так звенья сходятся концами при любом знаке наклона
    def zig(name, x, z, top, n=3, dx=0.9, step=1.15):
        tilt = math.degrees(math.atan2(dx, step))
        length = math.hypot(dx, step) / 2 + 0.12
        segs = []
        for k in range(n):
            cy = top - step * (k + 0.5)
            segs.append(GP(f"{name}_{k}", (x, cy, z), [gbox((x - 0.24, cy - length, z - 0.24), (x + 0.24, cy + length, z + 0.24), "bolt")],
                           rot=(0, 0, tilt if k % 2 == 0 else -tilt)))
        return segs
    bolts = GP("bolts", (0, 9, 0), [], children=zig("bolt_a", -4.6, -1.0, 10.5) + zig("bolt_b", 4.2, 1.0, 10.4, n=4, step=1.0)
                                               + zig("bolt_c", 0.4, 4.2, 10.5, dx=0.7), floating=True)
    return [GP("root", (0, 0, 0), children=[cloud, core, ring, ring2, shards, bolts])]


def storm_wisp_skin(flash, eye):
    # п. 4.103: туча светлее к макушке, днище темнее — объём по всей туче, а не каждый клуб сам по себе
    cl = layered(cloud_brush(STORM_CLOUD, flash), shade3d(lambda X, Y, Z: 1.0 + 0.14 * np.clip((Y - 14.0) / 5.0, 0, 1)
                                                          - 0.24 * np.clip((12.4 - Y) / 2.6, 0, 1)))
    return Skin({
        "*": cl, "cloud": cl,
        "cloud_dark": cloud_brush([mix(c, 0x000000, 0.35) for c in STORM_CLOUD], flash),
        **eye_skin(flash, pupil=eye, glow=True, pupil_glow=True), "core": glow_fill(mix(flash, 0xFFFFFF, 0.25), 0xFFFFFF),
        "core_shell": glow_fill(mix(flash, 0x000000, 0.25), flash),
        "rune": glow_fill(flash, mix(flash, 0xFFFFFF, 0.5)), "rune2": glow_fill(mix(flash, 0x000000, 0.15)),
        "shard": facet_crystal(mix(flash, 0x203048, 0.35), 0.45),
        "bolt": glow_fill(0xE8F8FF, 0xFFFFFF),
    })


def storm_wisp():
    skins = {"storm_wisp": storm_wisp_skin(0x9AD8FF, 0xE8FAFF), "storm_wisp_violet": storm_wisp_skin(0xC8A0FF, 0xF4E8FF)}
    entity_model("storm_wisp", [p.epart() for p in storm_wisp_parts()], skins, 256, 256)


# --- Хранитель рощи: ходячее дерево — ноги-корни, ветви-руки с пальцами-сучьями, лицо с дуплами-глазами, крона ---

MOSS = [0x1E2A14, 0x2E3E1E, 0x40562A, 0x546E38, 0x6A884A, 0x84A460]


def keeper_parts():
    """Хранитель рощи (п. 4.101, проработан в п. 4.103): ствол-тело к корням раздаётся, в поясе уже, к плечам снова
    шире; наплывы-суставы; ноги — бедро, колено-наплыв, голень раструбом в корневую стопу с пальцами-корнями; руки —
    плечо, локоть-наплыв, предплечье к кисти сужается, пальцы-сучья; голова куполом, лицо-кора с дуплами, надбровье,
    нос-сучок, борода мха; крона — круглые клубы листвы с цветами и лозами; трутовики на боку."""
    toes = []
    for (x, z, dx, dz) in ((-7.6, -5.4, -0.8, -1.6), (-2.6, -5.8, 0.4, -1.8), (-5.4, 3.6, -0.4, 1.8)):
        toes += (loft_z([(z + 1.2, 0.6, 0.95, 0.6), (z - 0.2, 0.55, 0.85, 0.55)], "root", cx=x, k=0.03)
                 + loft_z([(z + dz * 0.2, 0.45, 0.6, 0.42), (z + dz * 1.2, 0.35, 0.45, 0.33)], "root", cx=x + dx * 0.6, k=0.02))
    shin = GP("shin_r", (-4, 8.5, 0), loft_y([(9.2, -4.0, 0.0, 2.6, 2.6), (6.0, -4.0, 0.0, 2.4, 2.4), (3.0, -4.05, -0.2, 2.8, 2.8),
                                             (1.6, -4.1, -0.4, 3.4, 3.4)], "bark", k=0.06)
               + round4((-8.0, 0.0, -5.0), (-0.6, 1.9, 3.0), "rootfoot", st=0.08) + toes)
    leg = GP("leg_r", (-4, 17, 0), loft_y([(17.6, -4.0, 0.0, 3.1, 3.1), (13.4, -4.0, -0.1, 2.85, 2.85), (9.4, -4.0, -0.1, 2.6, 2.6)], "bark", k=0.08)
             + sphere(-4.0, 9.4, -2.0, 1.6, "bark_dark", ry=1.4), children=[shin])
    fingers = []
    for (x, z, h) in ((-11.6, -1.8, 5.4), (-9.6, -2.0, 5.6), (-7.8, -1.6, 4.8), (-11.0, 1.5, 3.6)):
        fingers += (loft_y([(12.6, x, z, 0.62, 0.62), (12.6 - h * 0.5, x - 0.15, z - 0.1, 0.5, 0.5)], "twig", k=0.03)
                    + loft_y([(12.6 - h * 0.5, x - 0.15, z - 0.1, 0.5, 0.5), (12.6 - h, x - 0.4, z - 0.35, 0.32, 0.32)], "twig", k=0.02))
    fore = GP("forearm_r", (-9, 22.5, 0), loft_y([(23.2, -9.1, 0.0, 2.3, 2.3), (17.6, -9.2, 0.0, 2.0, 2.0), (12.4, -9.5, -0.2, 2.2, 2.2)], "bark", k=0.06)
              + sphere(-9.2, 22.6, 0.3, 2.0, "bark_dark", ry=1.7) + sphere(-11.8, 20.8, 0.6, 1.9, "leaves") + fingers)
    arm = GP("arm_r", (-8.5, 33, 0), loft_y([(34.2, -8.8, 0.0, 2.7, 2.7), (28.4, -8.95, 0.0, 2.4, 2.4), (22.8, -9.05, 0.0, 2.3, 2.3)], "bark", k=0.08)
             + sphere(-9.0, 33.4, 0.0, 3.0, "bark", ry=2.6) + ball(-11.0, 31.6, -0.8, 1.5, "moss"), children=[fore])
    blossoms = []
    for (x, y, z) in ((-8.0, 46.0, -8.6), (5.0, 48.0, -8.8), (-1.0, 52.6, -7.4), (9.4, 45.0, -6.4), (-11.6, 47.0, 2.0), (3.0, 55.0, -2.4), (7.6, 50.4, 4.6)):
        blossoms += ball(x, y, z, 0.7, "blossom")
    vines = []
    for (x, y0, z, n) in ((-10.0, 41.2, -6.6, 3), (-5.0, 40.4, -8.2, 4), (7.0, 40.8, -7.0, 3), (10.8, 41.4, -1.0, 2), (-11.0, 41.2, 3.0, 3)):
        for k in range(n):
            vines.append(gbox((x + (k % 2) * 0.3, y0 - (k + 1) * 1.4, z), (x + (k % 2) * 0.3 + 0.7, y0 - k * 1.4 + 0.1, z + 0.7), "vine"))
    branches = [GP("branch_r", (-3, 42, 0), stick(-3.0, 46.0, 0, 0.6, 4.0, "twig", st=0.04), rot=(0, 0, 28)),
                GP("branch_l", (3, 42, 0), stick(3.0, 45.5, 0, 0.6, 3.5, "twig", st=0.04), rot=(-10, 0, -32))]
    canopy = []
    for (x, y, z, r) in ((0, 47.5, 0, 8.6), (-9.6, 45.6, 0.2, 4.8), (9.6, 46.0, -1.0, 4.8), (-4.0, 52.4, -1.0, 5.4), (4.6, 52.0, 1.0, 5.0),
                         (0, 55.6, 0, 3.6), (-6.0, 44.6, -6.2, 4.0), (6.4, 44.6, 5.6, 4.0), (0, 46.2, -7.6, 4.2), (-1.0, 45.0, 7.8, 4.0)):
        canopy += sphere(x, y, z, r, "leaves", ry=r * 0.85)   # п. 4.103: клубы шарами
    canopy += blossoms + vines
    # п. 4.105: борода — моховые клубы клином к подбородку (плита с полосками-прядями читалась решёткой)
    beard = []
    for (x, y, r) in ((-3.1, 35.7, 1.15), (-1.55, 35.1, 1.4), (0.0, 34.7, 1.5), (1.55, 35.1, 1.4), (3.1, 35.7, 1.15),
                      (-2.3, 33.55, 1.05), (0.0, 32.9, 1.3), (2.3, 33.55, 1.05), (-0.95, 31.75, 0.92), (0.95, 31.75, 0.92),
                      (0.0, 30.75, 0.78)):
        beard += sphere(x, y, -5.95, r, "beard")
    head = GP("head", (0, 34, -0.5), loft_y([(34.0, 0, -0.6, 4.7, 4.3), (37.2, 0, -0.7, 5.1, 4.7), (40.6, 0, -0.6, 5.0, 4.6),
                                             (43.2, 0, -0.5, 4.0, 3.8)], "bark", k=0.08)
              + [gbox((-4.3, 35.0, -5.75), (4.3, 42.0, -5.45), "face")] + round_xy(0, 41.0, -6.6, -5.2, 5.4, 0.9, "brow", st=0.06)
              + loft_z([(-5.6, 38.0, 0.8, 0.8), (-7.0, 37.6, 0.55, 0.55), (-7.8, 37.0, 0.35, 0.35)], "nose", k=0.02)
              + beard
              + round_xy(-1.9, 38.6, -5.84, -5.5, 0.98, 0.86, "socket", st=0.03) + round_xy(1.9, 38.6, -5.84, -5.5, 0.98, 0.86, "socket", st=0.03),
              children=[GP("canopy", (0, 43, 0), canopy, children=branches)]
              + eye_pair((-1.9, 38.6, -5.84), 1.3, 1.08, white=False, lash=0, flick=False, pupil=(0.4, 0.5), glint=0.3))
    neck = GP("neck", (0, 34, 0), children=[head])
    trunk = (loft_y([(16.4, 0, 0.0, 7.6, 5.0), (18.6, 0, 0.0, 7.0, 4.6), (23.4, 0, 0.0, 6.4, 4.3), (28.6, 0, -0.2, 6.9, 4.6),
                     (33.0, 0, 0.0, 7.6, 4.5), (34.6, 0, 0.0, 6.2, 3.8)], "bark", k=0.1)
             + ball(-4.0, 30.4, -4.4, 2.2, "moss") + ball(-6.4, 27.6, -2.4, 1.6, "moss") + ball(2.6, 19.6, -4.4, 1.4, "moss")
             + round4((6.0, 24.0, -2.0), (9.4, 24.8, 2.0), "mushroom", st=0.04) + round4((6.0, 21.2, -1.4), (8.6, 21.9, 1.4), "mushroom", st=0.04)
             + [gbox((2.0, 22.0, -4.75), (4.2, 24.2, -4.4), "sap")])
    torso = GP("torso", (0, 17, 0), trunk, children=[neck] + side(arm))
    return [GP("root", (0, 0, 0), children=[torso] + side(leg))]


def keeper_skin(bark_pal, leaf_pal, eye, blossom, veins=None):
    lit = lambda X, Y, Z: 1.0 + 0.08 * np.clip((Y - 24.0) / 12.0, 0, 1) - 0.18 * np.clip((8.0 - Y) / 7.0, 0, 1)
    b = bark3d(bark_pal, veins, fn=lit)   # п. 4.103: кора по телу — неровные борозды через стыки, а не прутья на каждой грани
    dark = [mix(c, 0x000000, 0.3) for c in bark_pal]
    bd = bark3d(dark, veins, seed=9, fn=lit)
    return Skin({
        "*": b, "bark": b, "bark_dark": bd, "root": bd, "rootfoot": bd,
        "twig": bark3d(dark, seed=11), "nose": b, "brow": bd,
        "face": keeper_face(bark_pal, eye, veins), "socket": solid(0x0A0806),
        **eye_skin(eye, pupil=mix(eye, 0x000000, 0.75), glow=True),
        "leaves": leaf_brush(leaf_pal, blossom), "blossom": glow_fill(blossom, 0xFFFFFF),
        "vine": leaf_brush([mix(c, 0x000000, 0.2) for c in leaf_pal], None, holes=0.0),
        "moss": fur(MOSS), "beard": fur(MOSS),
        "mushroom": layered(surface([0x4A3A2A, 0x6A5440, 0x8A7058, 0xAA8E72, 0xC8AE90, 0xE4D0B4], 3, 4),
                            on_faces(("up",), lambda t, g, x, y, w, h, r: [t.put(x + r.randrange(w), y + r.randrange(h), 0xF4EAD8) for _ in range(3)])),
        "sap": glow_fill(mix(eye, 0x000000, 0.2), eye),
    })


def grove_keeper():
    oak_bark = [0x2A1E14, 0x3E2C1E, 0x54402C, 0x6C543A, 0x86684A, 0xA0805E]
    skins = {
        "grove_keeper": keeper_skin(SILVER_BARK, SILVER_LEAF, 0x9CF0FF, 0xBFF8FF, veins=0xE8F4FF),
        "grove_keeper_oak": keeper_skin(oak_bark, [0x1A3A14, 0x28561E, 0x3A722A, 0x4E8E38, 0x68AA4C, 0x8CC866], 0xFFC060, 0xFFF0A0),
        "grove_keeper_autumn": keeper_skin([mix(c, 0x000000, 0.15) for c in oak_bark],
                                           [0x5A1A08, 0x8A2E0C, 0xB44A14, 0xD86A1C, 0xF0922E, 0xFFC25A], 0xFFB050, 0xFFF0B0),
    }
    entity_model("grove_keeper", [p.epart() for p in keeper_parts()], skins, 512, 256)


# --- Скат Изнанки: плоское тело-ромб, крылья из трёх звеньев (волна), рожки-плавники, хвост-хлыст с жалом ---

RAY_TOP = [0x0E0A18, 0x181028, 0x24183A, 0x32224E, 0x423064, 0x564080]
RAY_UNDER = [0x3A3448, 0x524A64, 0x6C6280, 0x887E9C, 0xA49AB8, 0xC4BCD6]


def ray_parts():
    """Скат Изнанки (п. 4.101 — проработан): тело — скруглённый ромб с горбом и килем, глаза-бусины по бокам головы,
    рожки-плавники загнуты внутрь; крыло в три звена сужается и по толщине, и по хорде, передняя кромка изогнута,
    кончик острый; хвост из круглых колец с шипом-кристаллом."""
    eye = ball(-4.3, 4.8, -10.6, 0.55, "eye")
    pelvic = [gbox((-4.6, 3.4, 8.6), (-3.1, 4.2, 11.4), "fin"), gbox((-4.2, 3.5, 11.2), (-3.3, 4.1, 12.4), "fin")]
    # п. 4.103: тело — сплюснутый овал вдоль, горб и киль плавно; крыло — профиль капли: толще к передней кромке и
    # к телу, к задней кромке и к кончику тоньше (плоские плиты читались доской)
    # п. 4.114: тело толще (сбоку было доской): выпуклая голова, горб с тремя шипами-кристаллами, брюхо чашей
    body = (loft_zf([(-13.0, 4.0, 2.8, 1.0), (-11.0, 4.15, 4.7, 1.7), (-8.0, 4.3, 6.0, 2.25), (-3.0, 4.35, 6.7, 2.6), (2.0, 4.2, 6.1, 2.3),
                     (7.0, 4.05, 4.3, 1.6), (11.0, 4.05, 2.3, 1.05)], "back", k=0.06)
            + loft_zf([(-8.4, 6.0, 2.5, 0.9), (-3.0, 6.5, 3.3, 1.35), (2.6, 6.0, 2.6, 1.05), (7.0, 5.2, 1.4, 0.7)], "ridge", k=0.04)
            + loft_zf([(-9.0, 2.5, 4.2, 0.6), (-2.0, 2.1, 4.8, 0.7), (6.0, 2.6, 3.4, 0.5)], "belly", k=0.03)
            + stick(0, 8.0, -3.2, 0.42, 0.75, "thorn", st=0.03) + stick(0, 7.6, 0.4, 0.36, 0.65, "thorn", st=0.03) + stick(0, 6.8, 3.6, 0.3, 0.5, "thorn", st=0.03)
            + eye + mirror_x(eye) + pelvic + mirror_x(pelvic))

    def wingseg(x0, x1, c0, c1, t0, t1, role):
        """Звено крыла от x0 к x1 (x1 дальше от тела): хорда c = (перед, зад) по z, толщина t; три бруска профилем."""
        out = []
        for j in range(2):
            u0, u1 = j / 2, (j + 1) / 2
            xa, xb = x0 + (x1 - x0) * u0, x0 + (x1 - x0) * u1
            um = (u0 + u1) / 2
            zf, zb = c0[0] + (c1[0] - c0[0]) * um, c0[1] + (c1[1] - c0[1]) * um
            t = t0 + (t1 - t0) * um
            ch = zb - zf
            lo_x, hi_x = min(xa, xb), max(xa, xb)
            out += [gbox((lo_x, 4.1 - t * 0.3, zf), (hi_x, 4.1 + t * 0.3, zb), role),
                    gbox((lo_x - 0.02, 4.1 - t * 0.6, zf + ch * 0.04), (hi_x + 0.02, 4.1 + t * 0.6, zf + ch * 0.62), role),
                    gbox((lo_x - 0.04, 4.1 - t, zf + ch * 0.12), (hi_x + 0.04, 4.1 + t, zf + ch * 0.4), role)]
        return out
    fin = GP("fin_r", (-3.2, 4.1, -11.6), loft_z([(-11.6, 4.1, 1.1, 0.75), (-14.6, 4.1, 1.0, 0.6), (-16.6, 4.1, 0.7, 0.4), (-17.4, 4.1, 0.4, 0.25)],
                                                "fin", cx=-3.3, k=0.03), rot=(0, -10, 0))
    tip = GP("wing_tip_r", (-21, 4.1, -2), wingseg(-21.0, -29.6, (-4.0, 1.8), (-2.2, 0.4), 0.32, 0.12, "wingtip"))
    mid = GP("wing_mid_r", (-14, 4.1, -2), wingseg(-14.0, -21.2, (-7.6, 5.2), (-4.0, 1.8), 0.62, 0.34, "wing"), children=[tip])
    wing = GP("wing_r", (-6, 4.1, -2), wingseg(-5.8, -14.2, (-10.2, 7.2), (-7.6, 5.2), 1.05, 0.64, "wing"), children=[mid])
    t3 = GP("tail3", (0, 4.1, 22), loft_z([(22.0, 4.1, 0.55, 0.5), (28.4, 4.1, 0.34, 0.32)], "tail", k=0.03)
            # п. 4.114: на конце — раздвоенный плавник-листок с тонким светящимся ядром (кубик на палочке читался лампочкой)
            + loft_z([(25.6, 4.1, 0.36, 0.42), (28.0, 4.15, 0.4, 0.95), (30.4, 4.25, 0.4, 1.6), (32.6, 4.35, 0.34, 1.75), (34.6, 4.5, 0.26, 1.15), (36.2, 4.7, 0.18, 0.4)],
                     "fin", k=0.03, sub=2, fine=True)
            + loft_z([(27.0, 4.1, 0.46, 0.2), (31.0, 4.2, 0.48, 0.3), (34.4, 4.4, 0.4, 0.2)], "barb", k=0.02))
    t2 = GP("tail2", (0, 4.1, 15.5), loft_z([(15.5, 4.1, 1.0, 0.85), (22.2, 4.1, 0.58, 0.52)], "tail", k=0.04), children=[t3])
    tail = GP("tail1", (0, 4.1, 9.5), loft_z([(9.5, 4.1, 1.6, 1.15), (15.7, 4.1, 1.02, 0.87)], "tail", k=0.05), children=[t2])
    # п. 4.114: два длинных шлейфа от брюшных плавников — волокутся за скатом, в поворотах изгибаются
    s2 = GP("stream_tip_r", (-3.6, 3.6, 19.6), loft_z([(19.4, 3.6, 0.42, 0.22), (24.0, 3.6, 0.3, 0.18), (27.0, 3.6, 0.16, 0.12)], "fin", cx=-3.6, k=0.02))
    stream = GP("stream_r", (-3.6, 3.6, 11.4), loft_z([(11.2, 3.6, 0.7, 0.35), (15.0, 3.6, 0.55, 0.28), (19.7, 3.6, 0.42, 0.22)], "fin", cx=-3.6, k=0.02),
                rot=(0, -7, 0), children=[s2])
    return [GP("root", (0, 0, 0), children=[GP("body", (0, 4, 0), body, children=side(fin) + side(wing) + side(stream) + [tail])])]


def ray_skin(spot):
    return Skin({
        "*": ray_brush(RAY_TOP, RAY_UNDER, spot),
        "back": ray_brush(RAY_TOP, RAY_UNDER, spot), "belly": ray_brush(RAY_UNDER, RAY_UNDER, spot, lines=True, spots=False),
        "wing": ray_brush(RAY_TOP, RAY_UNDER, spot, lines=True), "wingtip": ray_brush(RAY_TOP, RAY_UNDER, spot, spots=False),
        "ridge": ray_brush(RAY_TOP, RAY_UNDER, spot),
        "tail": ray_brush(RAY_TOP, RAY_UNDER, spot, spots=False), "fin": ray_brush(RAY_TOP, RAY_UNDER, spot, spots=False),
        "barb": glow_fill(mix(spot, 0x000000, 0.25), spot), "thorn": facet_crystal(mix(spot, 0x4A3A80, 0.35), 0.4),
        "eye": glow_fill(mix(spot, 0xFFFFFF, 0.4), 0xFFFFFF),
    })


def void_ray():
    skins = {"void_ray": ray_skin(0xC8A8FF), "void_ray_abyss": ray_skin(0x7FF0E0)}
    entity_model("void_ray", [p.epart() for p in ray_parts()], skins, 256, 256)


# ---------- Обитатели Изнанки (п. 4.101): по одному на край ----------
# Формы — круглые бруски (round4: сечение в плоскости xz, round_xy — в плоскости xy), шары и звенья (ball, stick),
# как у проработанных боссов (п. 4.90). Морда — к −z, y вверх от земли.

def plate_oval(hard=0.9):
    """Альфа-маска «овал» для лицевой грани (маска ловчего, щит): углы прозрачны — пластина читается круглой."""
    def fn(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                if u * u + v * v > hard:
                    t.fput(X + i, Y + j, 0, 0)
                    g.fput(X + i, Y + j, 0, 0)
    return fn


# --- Мохоспин: бочка-тело, моховая мантия с бахромой, садик на спине (светогрибы, папоротник, цветы), уши-листья,
#     хоботок из двух звеньев, хвост-вайя. Состриженный — вместо мантии короткая щетинка (stubble) ---

def mushroom(x, y0, z, h, r):
    """Светогриб: ножка и широкая шляпка в два яруса (шляпка шире, чем выше: не «свечка»)."""
    return ([gbox((x - 0.45, y0, z - 0.45), (x + 0.45, y0 + h, z + 0.45), "stem")]
            + round4((x - r, y0 + h - 0.2, z - r), (x + r, y0 + h + r * 0.5, z + r), "cap", st=0.06)
            + round4((x - r * 0.6, y0 + h + r * 0.45, z - r * 0.6), (x + r * 0.6, y0 + h + r * 0.8, z + r * 0.6), "cap", st=0.04))


def mossback_parts():
    """Мохоспин (п. 4.101, проработан в п. 4.103): тело бочкой — грудь, брюхо, круп плавно; ноги-колонны сужаются
    к щиколотке, широкая ступня с ногтями; голова — купол черепа, морда, хобот в два звена, короткие бивни дугой;
    на спине — сад: мох мантией, грибы, вайи, цветы."""
    def leg(name, x, z, top, hw):
        foot = (round4((x - hw - 0.25, 0.05, z - hw - 0.25), (x + hw + 0.25, 1.9, z + hw + 0.2), "pad", st=0.08)
                + ball(x - 1.5, 0.75, z - hw - 0.3, 0.75, "hoof") + ball(x, 0.8, z - hw - 0.5, 0.8, "hoof")
                + ball(x + 1.5, 0.75, z - hw - 0.3, 0.75, "hoof"))
        shin = GP(f"shin_{name}_r", (x, 6.2, z), loft_y([(6.8, x, z, hw * 0.84, hw * 0.84), (4.0, x, z, hw * 0.78, hw * 0.78),
                                                         (1.8, x, z, hw * 0.92, hw * 0.92)], "hide", k=0.08) + foot)
        return GP(f"leg_{name}_r", (x, top - 1, z), loft_y([(top + 0.6, x, z, hw * 1.04, hw * 1.04), (9.6, x, z, hw * 0.94, hw * 0.94),
                                                            (6.2, x, z, hw * 0.84, hw * 0.84)], "hide", k=0.1), children=[shin])
    legs = [leg("f", -6.2, -6.4, 12.5, 2.6), leg("b", -6.4, 6.2, 12.5, 3.0)]
    body = loft_zf([(-12.8, 13.6, 6.6, 4.8), (-10.6, 13.6, 8.4, 6.0), (-6.0, 13.5, 9.2, 6.6), (0.0, 13.3, 9.4, 6.7),
                    (5.5, 13.5, 9.2, 6.5), (9.6, 13.8, 8.2, 5.9), (11.9, 13.8, 6.4, 4.7)], "hide", k=0.13)
    stubble = GP("stubble", (0, 18, 0), loft_zf([(-10.4, 17.3, 8.3, 2.9), (-6.8, 17.4, 9.4, 3.0), (0.0, 17.5, 9.6, 3.0),
                                                 (6.0, 17.4, 9.4, 3.0), (9.4, 17.3, 8.3, 2.8)], "stubble", k=0.08))
    fringe = [gbox((-10.05, 12.4, -8.6), (-9.85, 17.4, 8.4), "fringe")]
    fringe += mirror_x(fringe)
    mantle = (loft_zf([(-10.8, 17.6, 8.6, 3.2), (-7.0, 17.8, 9.8, 3.4), (0.0, 17.9, 10.0, 3.5), (6.0, 17.8, 9.8, 3.4),
                       (9.9, 17.6, 8.6, 3.1)], "moss", k=0.1)
              + round4((-5.6, 20.2, -7.2), (5.6, 21.9, 6.6), "moss", st=0.12) + round4((-3.1, 21.5, -4.2), (3.4, 22.7, 4.6), "moss", st=0.1))
    shrooms = [GP("shroom_1", (4.4, 21.6, -2.8), mushroom(4.4, 21.4, -2.8, 2.2, 2.0) + mushroom(6.3, 20.4, -0.6, 1.4, 1.3)
                  + mushroom(2.8, 21.6, -5.2, 1.0, 0.9), rot=(4, 0, -10)),
               GP("shroom_2", (-4.2, 21.6, 4.0), mushroom(-4.2, 21.3, 4.0, 2.6, 2.3) + mushroom(-6.4, 20.3, 2.0, 1.5, 1.4)
                  + mushroom(-2.4, 21.8, 6.4, 1.1, 1.0), rot=(-5, 0, 8)),
               GP("shroom_3", (-1.2, 22.4, -7.4), mushroom(-1.2, 21.2, -7.6, 1.3, 1.2) + mushroom(0.9, 20.8, -8.7, 0.9, 0.8), rot=(8, 0, 0))]
    # вайи: основание поднимается назад, кончик (дочерняя кость) свисает — дуга, а не воткнутая палка; лист широкий
    def frond(name, x, y, z, w, l1, l2, rot):
        tip = GP(name + "_tip", (x, y + 0.25, z + l1), [gbox((x - w * 0.42, y, z + l1 - 0.2), (x + w * 0.42, y + 0.45, z + l1 + l2), "fern")],
                 rot=(-46, 0, 0))
        return GP(name, (x, y + 0.25, z), [gbox((x - w / 2, y, z), (x + w / 2, y + 0.5, z + l1), "fern")], rot=rot, children=[tip])
    ferns = [frond("fern_r", -2.6, 22.0, 5.4, 3.4, 4.6, 4.2, (30, 22, 0)), frond("fern_l", 2.4, 21.8, 5.0, 3.2, 4.2, 3.8, (34, -26, 0)),
             frond("fern_c", 0.2, 22.4, 3.0, 2.8, 4.0, 4.0, (44, 4, 0))]
    flowers = [gbox((x - 0.5, y, z - 0.5), (x + 0.5, y + 0.7, z + 0.5), "flower") for (x, y, z) in
               ((-6.6, 20.0, -6.0), (7.0, 19.6, 3.8), (-2.2, 22.6, -1.2), (5.2, 21.0, 5.6), (-7.4, 19.2, 1.6))]
    lumps = [b for (x, y, z, s) in ((-7.6, 20.5, -6.0, 1.5), (7.8, 20.3, -2.5, 1.3), (-8.0, 20.1, 4.4, 1.4), (6.8, 20.4, 6.6, 1.2),
                                   (-3.8, 21.9, 7.4, 1.1), (2.6, 22.1, -7.6, 1.0)) for b in ball(x, y, z, s, "moss")]
    garden = GP("garden", (0, 19, 0), mantle + fringe + flowers + lumps, children=shrooms + ferns)
    # голова: шея, купол черепа, надбровья во мху, морда, челюсть, глаза; уши-листья; хобот в два звена; бивни
    eye = []  # п. 4.105: глаз — набор лица сбоку (тёмный, с тяжёлым добрым веком; белое кольцо читалось «пуговицей»)
    tusk = (loft_y([(12.8, -2.5, -23.8, 0.48, 0.48), (10.8, -2.8, -25.0, 0.42, 0.42), (9.4, -2.75, -26.4, 0.34, 0.34)], "hoof", k=0.02)
            + [gbox((-2.9, 9.0, -27.6), (-2.5, 9.45, -26.4), "hoof")])
    head_boxes = (loft_zf([(-15.0, 16.4, 4.3, 3.8), (-17.6, 16.6, 4.9, 4.1), (-20.4, 16.1, 4.6, 3.8), (-21.9, 15.3, 3.7, 3.1)], "head", k=0.08)
                  + loft_zf([(-21.2, 14.5, 3.4, 2.8), (-23.8, 14.1, 3.0, 2.5), (-26.0, 13.7, 2.4, 2.1)], "snout", k=0.06)
                  + round_xy(0, 11.9, -24.6, -16.4, 3.4, 1.3, "jaw", st=0.08) + round_xy(0, 19.4, -21.0, -16.2, 4.3, 1.3, "brow", st=0.08)
                  + round4((-2.4, 19.8, -19.6), (2.4, 21.4, -15.8), "brow", st=0.06) + eye + mirror_x(eye) + tusk + mirror_x(tusk))
    ear = GP("ear_r", (-4.3, 18.6, -17.4), [gbox((-11.2, 18.2, -19.2), (-4.3, 18.9, -15.6), "ear"),
                                           gbox((-10.6, 18.25, -19.9), (-6.2, 18.85, -19.1), "ear"),
                                           gbox((-10.0, 18.25, -15.7), (-6.6, 18.85, -15.0), "ear")], rot=(0, 10, 28))
    trunk2 = GP("trunk2", (0, 9.0, -25.4), loft_y([(9.3, 0, -25.4, 1.1, 1.05), (7.4, 0, -25.4, 0.97, 0.95), (5.8, 0, -25.35, 0.88, 0.86)], "snout", k=0.04)
                + ball(0, 5.8, -25.4, 1.05, "nose"))
    trunk = GP("trunk1", (0, 12.4, -25.4), loft_y([(12.8, 0, -25.4, 1.5, 1.4), (10.6, 0, -25.45, 1.32, 1.25), (8.8, 0, -25.4, 1.2, 1.15)], "snout", k=0.05),
               children=[trunk2])
    head = GP("head", (0, 15.6, -15.6), head_boxes, children=side(ear) + [trunk]
              + eye_pair((-4.72, 17.15, -19.4), 1.55, 1.15, axis="x", white=False, lash=0.26, flick=False, pupil=(0.5, 0.6), glint=0.3))
    neck = GP("neck", (0, 15.6, -12.0), loft_zf([(-10.8, 15.0, 5.8, 4.8), (-13.6, 15.3, 5.1, 4.4), (-15.8, 15.6, 4.6, 4.0)], "hide", k=0.08),
              children=[head])
    tail2 = GP("tail2", (0, 15.1, 17.0), [gbox((-1.5, 14.85, 16.9), (1.5, 15.45, 22.6), "frond")])
    tail = GP("tail1", (0, 15.4, 11.2), [gbox((-1.9, 15.0, 11.2), (1.9, 15.7, 17.1), "frond"), gbox((-0.5, 14.6, 11.2), (0.5, 15.2, 16.6), "hide")],
              rot=(-18, 0, 0), children=[tail2])
    torso = GP("torso", (0, 11.5, 0), body, children=[neck, garden, stubble, tail])
    return [GP("root", (0, 0, 0), children=[torso] + [s for l in legs for s in side(l)])]


def nostrils(c):
    def fn(t, g, x, y, w, h, rnd):
        if w >= 4 and h >= 3:
            for dx in (w // 2 - 2, w // 2 + 1):
                t.put(x + dx, y + h // 2, c)
                t.put(x + dx, y + h // 2 + 1, mix(c, 0xFFFFFF, 0.15))
    return fn


def cap_brush(pal, glow):
    """Шляпка светогриба: сверху — бугристая с бледными крапинками, снизу — светящиеся пластинки."""
    top = surface(pal, 3, 4)

    def brush(face, t, g, x, y, w, h, rnd):
        if face == "down":
            for yy in range(y, y + h):
                for xx in range(x, x + w):
                    c = glow[1] if (xx + yy) % 2 == 0 else glow[0]
                    t.put(xx, yy, c)
                    g.put(xx, yy, mix(c, 0x000000, 0.25))
            return
        top(face, t, g, x, y, w, h, rnd)
        if face == "up":
            for _ in range(max(1, w * h // 5)):
                xx, yy = x + rnd.randrange(w), y + rnd.randrange(h)
                t.put(xx, yy, glow[2])
                g.put(xx, yy, mix(glow[2], 0x000000, 0.5))
    return brush


def leaf_veins(c):
    """Жилка посередине плоского листа (вайя, ухо): видна сверху."""
    def fn(t, g, x, y, w, h, rnd):
        if w >= h:
            for xx in range(x, x + w):
                t.put(xx, y + h // 2, c)
        else:
            for yy in range(y, y + h):
                t.put(x + w // 2, yy, c)
    return fn


def moss_fringe(pal):
    """Бахрома мха: край волной и клочьями (длина плавно гуляет), цвет пятнами, а не полосами через пиксель."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        ph = rnd.uniform(0, 6)
        for i in range(W):
            l = 0.62 + 0.22 * math.sin(i / (3.5 * K) + ph) + 0.12 * math.sin(i / (1.3 * K) + ph * 2)
            length = int(H * max(0.25, min(1.0, l)))
            for j in range(length):
                k = 2 + (1 if rnd.random() < 0.35 else 0) - (1 if j > length - K else 0) + (1 if rnd.random() < 0.08 else 0)
                t.fput(X + i, Y + j, pal[max(0, min(len(pal) - 1, k))])
    return brush


def gentle_eye(glint):
    """Глаз травоядного: тёмный влажный, по краю веко цвета шкуры не рисуем (его даёт голова), блик сверху спереди;
    в темноте светится только блик и тонкое кольцо — глаз виден, но не горит белым квадратом."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                r = u * u + v * v
                c = 0x120C0A if r < 0.55 else mix(0x2A1C14, glint, 0.25)
                t.fput(X + i, Y + j, c)
                if r >= 0.55:
                    g.fput(X + i, Y + j, mix(glint, 0x000000, 0.75))
        if face in ("left", "right"):
            gi = W // 3 if face == "right" else W - 1 - W // 3
            for (di, dj) in ((0, 0), (1, 0), (0, 1)):
                ii, jj = gi + (di if face == "right" else -di), H // 4 + dj
                if 0 <= ii < W and 0 <= jj < H:
                    t.fput(X + ii, Y + jj, 0xFFFFFF)
                    g.fput(X + ii, Y + jj, mix(glint, 0xFFFFFF, 0.5))
    return brush


def mossback_skin(hide, moss, eye, cap, flower):
    # п. 4.103: кожа без тени к низу каждой грани — светотень по телу (спина светлее, низ ног темнее)
    h = layered(surface(hide, 2, 3, edge=False), shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((Y - 12.0) / 6.0, 0, 1)
                                                         - 0.16 * np.clip((7.0 - Y) / 6.0, 0, 1)))
    return Skin({
        "*": h, "hide": h, "head": h, "jaw": surface(hide, 2, 3), "pad": surface([mix(c, 0x000000, 0.35) for c in hide], 2, 3),
        "hoof": surface(HORN, 3, 4), "snout": layered(surface(hide, 2, 3), on_faces(("front",), nostrils(mix(hide[0], 0x000000, 0.5)))),
        "nose": surface([mix(c, 0x402030, 0.3) for c in hide], 2, 3),
        "eye": gentle_eye(eye), **eye_skin(0x3A2412, pupil=0x0A0604, lash=mix(hide[0], 0x000000, 0.3), glint=mix(eye, 0xFFFFFF, 0.6)),
        "brow": fur(moss), "moss": fur(moss), "stubble": surface(moss, 1, 2), "fringe": moss_fringe(moss),
        "ear": layered(surface([mix(c, moss[3], 0.25) for c in hide], 2, 3), on_faces(("up", "down"), leaf_veins(mix(moss[4], 0xFFFFFF, 0.1)))),
        "cap": cap_brush(cap, VEIL_GLOW), "stem": surface([0x4E4870, 0x6E6890, 0x928CB2, 0xB8B4D2, 0xD0CCE4, 0xE8E4F4], 2, 3),
        "fern": layered(leaf_brush(moss, None, holes=0.06), on_faces(("up", "down"), leaf_veins(moss[1]))),
        "frond": layered(leaf_brush(moss, None, holes=0.04), on_faces(("up", "down"), leaf_veins(moss[1]))),
        "flower": glow_fill(flower, mix(flower, 0xFFFFFF, 0.5)),
    })


def mossback():
    glowcap = [0x0E2440, 0x173A62, 0x22558A, 0x3274AE, 0x4E98CC, 0x80C4E8]
    hide = [0x2E2218, 0x463426, 0x5E4836, 0x786048, 0x947A5C, 0xB09678]
    lichen_hide = [0x222A2E, 0x343E44, 0x48545C, 0x5E6C76, 0x76868F, 0x90A0AA]
    rust_hide = [0x2A1610, 0x42241A, 0x5C3424, 0x784632, 0x945A40, 0xB07454]
    lichen = [0x1E3A3C, 0x2E5456, 0x447072, 0x5E8E8C, 0x80AEA8, 0xA8CEC6]
    rust_moss = [0x3A1E0C, 0x5A3212, 0x7C4A1A, 0x9E6624, 0xBE8634, 0xDAA84E]
    skins = {"mossback": mossback_skin(hide, MOSS, 0x9CF0C8, glowcap, 0xFFB8E0),
             "mossback_lichen": mossback_skin(lichen_hide, lichen, 0xBFE8FF, glowcap, 0xE8F0FF),
             "mossback_rust": mossback_skin(rust_hide, rust_moss, 0xFFD890, glowcap, 0xFFE070)}
    entity_model("mossback", [p.epart() for p in mossback_parts()], skins, 256, 256)

# --- Вуалевый ловчий: долговязый, сутулый; руки до колен с тремя крючьями; фарфоровая маска-овал с четырьмя глазами
#     дугой, затылок под капюшоном вуали, гребень шипов назад; вуали свисают с рук и плеч (полупрозрачные, светящиеся
#     прожилки). Корень вращается вокруг середины роста — в позе «висит» модель переворачивается целиком ---

def stalker_parts():
    """Вуалевый ловец (п. 4.101, проработан в п. 4.103): худое высокое тело — таз в обмотках, впалая талия, клетка
    рёбер бочкой, острые плечи; длинные руки и ноги суставами (плечо-шар, локоть, колено, лодыжка), кисть с тремя
    пальцами-крюками в два сустава, стопа с когтями и шпорой; голова — капюшон куполом с острым концом назад,
    маска-овал с прорезями, вуаль на плечах и рваный плащ из трёх полотнищ."""
    toes = [b for x in (-4.0, -2.9, -1.8) for b in (loft_z([(-3.6, 0.45, 0.34, 0.42), (-5.6, 0.4, 0.3, 0.38)], "claw", cx=x, k=0.02)
                                                     + [gbox((x - 0.2, 0.05, -6.6), (x + 0.2, 0.6, -5.5), "claw")])]
    foot = (loft_z([(1.2, 0.75, 1.45, 0.72), (-1.4, 0.7, 1.55, 0.68), (-3.8, 0.55, 1.4, 0.52)], "skin", cx=-2.9, k=0.04) + toes
            + [gbox((-3.15, 0.05, 1.0), (-2.65, 0.8, 2.8), "claw")])
    shin = GP("shin_r", (-2.9, 9.6, 0.6),
              loft_y([(9.8, -2.9, 0.7, 0.95, 1.0), (6.4, -2.9, 0.75, 0.8, 0.85), (3.2, -2.9, 0.6, 0.7, 0.75), (1.2, -2.9, 0.3, 0.8, 0.85)], "skin", k=0.04)
              + ball(-2.9, 1.4, 0.3, 0.85, "bone") + foot)
    leg = GP("leg_r", (-2.9, 16.2, 0),
             loft_y([(16.8, -2.9, 0.0, 1.45, 1.5), (13.6, -2.9, -0.1, 1.25, 1.3), (10.4, -2.9, -0.1, 1.0, 1.05)], "wrap", k=0.05)
             + sphere(-2.9, 9.9, -0.4, 1.15, "bone"), children=[shin])
    spine = [b for y in (17.8, 20.2, 22.6, 25.0) for b in ball(0, y, 2.35 if y < 21 else 2.75, 0.6, "bone")]
    trunk = (loft_y([(15.0, 0, 0.2, 3.1, 2.0), (17.6, 0, 0.1, 3.4, 2.15)], "wrap", k=0.06)                     # таз в обмотках
             + loft_y([(17.4, 0, 0.0, 2.2, 1.55), (19.6, 0, 0.05, 2.0, 1.45), (21.4, 0, 0.0, 2.7, 1.85)], "skin", k=0.05)   # талия
             + loft_y([(21.2, 0, -0.1, 3.5, 2.2), (23.4, 0, -0.2, 4.0, 2.5), (25.4, 0, -0.15, 4.2, 2.5), (26.8, 0, 0.1, 3.8, 2.2)], "ribs", k=0.06)
             + loft_y([(26.2, 0, 0.2, 5.0, 2.0), (27.6, 0, 0.3, 4.4, 1.8)], "skin", k=0.05)                    # плечевой пояс
             + spine)
    cape = GP("cape", (0, 27.2, 2.8), round4((-4.4, 25.6, 2.3), (4.4, 27.6, 3.6), "veil", st=0.04)
              + [gbox((-4.6, 11.4, 2.9), (-1.5, 26.4, 3.25), "veil"), gbox((-1.7, 9.8, 3.05), (1.7, 26.4, 3.4), "veil"),
                 gbox((1.5, 12.2, 2.9), (4.6, 26.4, 3.25), "veil")])
    # рука: плечо-шар, длинное плечо, локоть, предплечье с обмоткой, ладонь, три пальца-крюка в два сустава, большой
    fingers = []
    for i, x in enumerate((-6.0, -5.3, -4.6)):
        z = (-0.5, 0.1, 0.6)[i]
        fingers += (loft_y([(7.0, x, z, 0.3, 0.3), (4.4, x, z, 0.27, 0.27)], "claw", k=0.02) + ball(x, 4.4, z, 0.3, "bone")
                    + loft_y([(4.4, x, z - 0.05, 0.25, 0.25), (2.2, x, z - 0.35, 0.22, 0.22)], "claw", k=0.02)
                    + [gbox((x - 0.18, 1.2, z - 1.4), (x + 0.18, 2.3, z - 0.2), "claw")])
    thumb = loft_y([(7.4, -4.1, -1.1, 0.28, 0.28), (5.0, -3.9, -1.3, 0.24, 0.24)], "claw", k=0.02)
    fore = GP("forearm_r", (-5.3, 18.2, 0.1),
              sphere(-5.3, 18.1, 0.1, 0.95, "bone")
              + loft_y([(18.2, -5.3, 0.1, 0.85, 0.9), (14.6, -5.3, 0.1, 0.75, 0.8), (10.8, -5.3, 0.1, 0.62, 0.68)], "skin", k=0.04)
              + loft_y([(12.6, -5.3, 0.1, 0.9, 0.95), (10.0, -5.3, 0.1, 0.85, 0.9)], "wrap", k=0.04)
              + round4((-6.3, 6.8, -0.9), (-4.3, 9.4, 1.1), "skin", st=0.05) + fingers + thumb)
    veil = GP("veil_r", (-6.9, 26.4, 0), [gbox((-7.3, 12.6, -0.6), (-6.9, 26.6, 3.8), "veil")])
    arm = GP("arm_r", (-5.0, 26.4, 0.2),
             loft_y([(26.4, -5.15, 0.15, 1.05, 1.05), (22.2, -5.25, 0.1, 0.9, 0.9), (18.4, -5.3, 0.1, 0.82, 0.85)], "skin", k=0.04)
             + sphere(-5.2, 26.5, 0.1, 1.65, "bone", ry=1.4), children=[fore, veil])
    crest = GP("crest", (0, 33.4, 0.6), stick(-1.3, 34.4, 1.4, 0.4, 1.2, "bone") + stick(0.0, 34.9, 1.2, 0.45, 1.5, "bone")
               + stick(1.3, 34.4, 1.4, 0.4, 1.2, "bone"), rot=(-38, 0, 0))
    hood = [gbox((-3.25, 25.6, -2.2), (-2.9, 33.8, 2.6), "veil")]
    slit = []  # п. 4.105: прорези — набор лица: тёмные миндалины с огоньком-зрачком (голубые полоски читались грустным клоуном)
    head = GP("head", (0, 27.4, -0.6),
              loft_y([(27.4, 0, 0.0, 2.6, 2.3), (30.4, 0, 0.1, 2.95, 2.5), (32.6, 0, 0.25, 2.65, 2.35), (34.0, 0, 0.5, 1.7, 1.7)], "hood", k=0.06)
              + loft_z([(1.6, 32.0, 1.5, 1.5), (2.9, 31.0, 0.85, 0.95), (3.5, 29.9, 0.4, 0.5)], "hood", k=0.03)      # конец капюшона по затылку вниз
              + [gbox((-2.5, 27.4, -3.3), (2.5, 33.4, -2.5), "mask")] + slit + mirror_x(slit) + hood + mirror_x(hood),
              children=[crest] + eye_pair((-1.12, 30.95, -3.3), 1.35, 0.78, white=False, lash=0.12, flick=False, pupil=(0.2, 0.42), glint=0,
                                          rot=(0, 0, 14)))
    neck = GP("neck", (0, 27.2, -0.6), loft_y([(26.6, 0, -0.1, 1.3, 1.35), (28.4, 0, -0.3, 1.15, 1.2)], "skin", k=0.04),
              rot=(-16, 0, 0), children=[head])
    torso = GP("torso", (0, 16.0, 0), trunk, rot=(16, 0, 0), children=[neck, cape] + side(arm))
    return [GP("root", (0, 16.8, 0), children=[torso] + side(leg))]


def stalker_mask(base, eye, mouth):
    """Фарфоровая маска: светлый овал с тенью к краю, четыре глаза дугой (средние крупнее), тонкий рот-шов."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                r = u * u + v * v
                if r > 0.92:
                    t.fput(X + i, Y + j, 0, 0)
                    continue
                k = 4.2 - r * 2.2 - (0.6 if face != "front" else 0) + (rnd.random() - 0.5) * 0.3
                c = base[int(max(0, min(len(base) - 1, round(k))))]
                t.fput(X + i, Y + j, c)
                if face == "front":
                    g.fput(X + i, Y + j, mix(c, 0x000000, 0.72))
        return
        # (п. 4.101) прорези теперь объёмом в модели — ниже прежний рисунок не используется
        cy = H * 0.40
        for side in (-1, 1):
            cx = 0.5 + side * 0.21
            half = W * 0.13
            for i in range(int(cx * W - half), int(cx * W + half) + 1):
                rel = (i - cx * W) / half * side
                if not 0 <= i < W:
                    continue
                jc = cy + rel * K * 0.9
                thick = max(1, int(round(K * (1.0 - abs(rel) * 0.55))))
                for j in range(int(jc - thick / 2), int(jc - thick / 2) + thick):
                    if 0 <= j < H:
                        if abs(rel) < 0.34:
                            t.fput(X + i, Y + j, eye)
                            g.fput(X + i, Y + j, eye)
                        else:
                            t.fput(X + i, Y + j, 0x120C18)
                            g.fput(X + i, Y + j, 0x000000)
        # трещина из-под правой прорези вниз, неровная
        i, j = int((0.5 + 0.24) * W), int(cy + K * 1.2)
        while j < H * 0.86:
            t.fput(X + i, Y + j, mouth)
            j += 1
            if rnd.random() < 0.35:
                i += rnd.choice((-1, 1))
    return brush


def veil_brush(pal, glow, alpha=150):
    """Вуаль: полупрозрачная ткань, книзу рваная (полосы разной длины), тонкие светящиеся прожилки вдоль."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        cols = [rnd.uniform(0.55, 1.0) for _ in range(W // K + 1)]
        ph = rnd.uniform(0, 6)
        for i in range(W):
            length = int(H * cols[i // K]) if face not in ("up", "down") else H
            for j in range(length):
                c = pal[2 + ((i // K + j // (3 * K)) % 2)]
                a = alpha + int(30 * (1 - j / max(1, H)))
                # прожилки — тонкие волны, тусклые: ткань, а не лампы
                vein = (i + int(round(math.sin(j * 0.11 + ph + i // (4 * K)) * K * 1.3))) % (4 * K) == 0
                if vein and face not in ("up", "down"):
                    t.fput(X + i, Y + j, mix(pal[4], glow, 0.45), 190)
                    g.fput(X + i, Y + j, mix(glow, 0x000000, 0.68))
                else:
                    t.fput(X + i, Y + j, c, a)
    return brush


def ribs_brush(pal, bone):
    """Грудь ловчего: кожа, спереди — три пары рёбер дугами к бокам (посередине грудина не перечёркнута)."""
    base = surface(pal, 2, 3)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face != "front" or h < 5 or w < 6:
            return
        cx = x + w // 2
        for k in range(3):
            yy = y + 1 + 2 * k
            for xx in range(x + 1, x + w - 1):
                if abs(xx - cx) < 1:
                    continue
                drop = 1 if abs(xx - cx) > w * 0.34 else 0
                t.put(xx, yy + drop, bone)
    return brush


def stalker_skin(skin, wrap, veil, eye, glow):
    s = layered(surface(skin, 2, 3), glow_crack(mix(glow, 0x000000, 0.45), 0.12))
    return Skin({
        "*": s, "skin": s, "wrap": cloth(wrap), "hood": cloth(wrap), "bone": surface(BONE, 3, 4), "claw": surface(HORN, 3, 4),
        "ribs": ribs_brush(skin, mix(skin[4], 0xFFFFFF, 0.2)),
        "mask": stalker_mask([0x6A6670, 0x8E8A94, 0xB4B0B8, 0xD6D2D8, 0xEEEAEE, 0xFFFFFF], eye, 0x2A2430),
        "veil": veil_brush(veil, glow),
        "slit": flat_dark(0x0E0A14), "slit_glow": glow_fill(mix(eye, 0x000000, 0.35), eye),
        **eye_skin(0x0C0A12, pupil=eye, lash=0x5A5660, glow=True, pupil_glow=True, iris_flat=True),
    })


def veil_stalker():
    skin = [0x10141E, 0x1A2030, 0x262E42, 0x343E56, 0x46526C, 0x5A6884]
    wrap = [0x0A0C14, 0x12161F, 0x1C222E, 0x283040, 0x363F52, 0x465066]
    veil = [0x1A2A44, 0x24406A, 0x2E5690, 0x3A6CB0, 0x5A8CCC, 0x8AB4E4]
    pale_skin = [0x2A2830, 0x3C3A44, 0x524E5A, 0x6A6674, 0x84808E, 0xA09CAA]
    pale_veil = [0x2E2840, 0x46385E, 0x5E4A7E, 0x7A60A0, 0x9A80BE, 0xC0A8DC]
    skins = {"veil_stalker": stalker_skin(skin, wrap, veil, 0x9AD8FF, 0x9AD8FF),
             "veil_stalker_pale": stalker_skin(pale_skin, wrap, pale_veil, 0xE0B8FF, 0xD8B8FF)}
    entity_model("veil_stalker", [p.epart() for p in stalker_parts()], skins, 128, 256)

# --- Призмовая медуза: колокол из граней аметиста ярусами (полупрозрачный), внутри — светящееся сердце и парящий
#     кристалл; по краю — зубчики; под колоколом — подвески-цепочки из кристалликов разной длины (разведены наружу,
#     не «клетка») и четыре ленты в середине ---

def prism_parts():
    # колокол (п. 4.101): купол по кривой из восьми ярусов — пять крупных ступеней читались тортом
    # п. 4.103: купол — вложенные уровни от общего основания (ярусы стопкой и в восемь ступеней читались слоёным
    # тортом); сквозь стекло середина гуще, к краю тоньше — как у живой медузы
    bell = round4((-8.6, 11.2, -8.6), (8.6, 12.6, 8.6), "rim", st=0.12)
    for k, a in enumerate((84, 70, 56, 42, 28, 14)):
        r, hh = 8.5 * math.cos(math.radians(a)), 9.4 * math.sin(math.radians(a))
        # донья уровней — через 0.13, внутри уровня через 0.015: шаг 0.02, которым GenGeo разводит грани, не сводит
        # их снова (при 0.05/0.04·k дно 5-го уровня сошлось с серединным бруском 1-го)
        bell += round4((-r, 12.3 - 0.13 * k, -r), (r, 12.3 + hh, r), "shell", st=0.03)
    # кромка — мягкие лопасти (п. 4.101): зубцы-кристаллы снизу читались частоколом
    teeth = []
    for k in range(14):
        a = math.radians(k * 360 / 14 + 6)
        teeth += [gbox((7.9 * math.cos(a) - 1.15, 10.2, 7.9 * math.sin(a) - 1.15), (7.9 * math.cos(a) + 1.15, 11.4, 7.9 * math.sin(a) + 1.15), "lobe")]
    core = GP("core", (0, 15.6, 0), ball(0, 15.6, 0, 3.0, "core") + ball(0, 15.6, 0, 1.8, "heart"))
    gem = GP("gem", (0, 15.6, 0), stick(0, 15.6, 0, 0.9, 2.6, "gem", st=0.1), floating=True)
    # подвески: (угол, радиус, звеньев, наклон наружу)
    chains = []
    for i, (deg, r, n, tilt) in enumerate(((20, 5.8, 4, 10), (85, 6.4, 3, 14), (150, 5.6, 5, 8), (215, 6.2, 3, 12),
                                           (275, 5.4, 4, 9), (330, 6.6, 2, 16))):
        a = math.radians(deg)
        x, z = r * math.cos(a), r * math.sin(a)
        upper, lower = [], []
        y = 10.9
        # щупальце (п. 4.101): тонкое, волной и сужается к концу; без узелков и светлого кончика — прямые палки
        # с «браслетами» и кисточками читались люстрой
        steps = n * 2
        for k in range(steps):
            w = 0.42 - 0.3 * k / steps
            ox = math.sin(k * 1.3 + i) * 0.35
            seg = stick(x + ox * math.cos(a + 1.57), y - 0.75, z + ox * math.sin(a + 1.57), max(0.1, w), 0.82, "tentacle", st=0.03)
            (upper if k < 4 else lower).extend(seg)
            y -= 1.45
        low = GP(f"chain{i}b", (x, 10.9 - 5.8, z), lower) if lower else None
        # наклон наружу: вокруг оси, перпендикулярной радиусу
        rot = (round(-tilt * math.sin(a), 1), 0, round(tilt * math.cos(a), 1))
        chains.append(GP(f"chain{i}", (x, 11.0, z), upper, rot=rot, children=[low] if low else []))
    # ротовые лопасти (п. 4.101): четыре рюшевых столбика у центра — волной вниз, тают к концу; прежние ленты-плоскости
    # крестом через центр снизу давали звезду, а их светящаяся кромка — неоновый зигзаг
    def oral(k0):
        # три длинных звена внахлёст, плавный изгиб (шесть коротких со светлым краем у каждого давали «лесенку»)
        out, y = [], 11.0
        for k in range(3):
            w = 1.45 - k * 0.3
            ox = math.sin(k * 0.9 + k0) * 0.35
            out += [gbox((ox - w, y - 3.4, -2.2 - w * 0.5), (ox + w, y, -2.2 + w * 0.5), "ribbon")]
            y -= 3.0
        return out
    ribbons = [GP(f"ribbon{i}", (0, 11.4, 0), oral(i * 1.7), rot=(0, a, 0)) for i, a in enumerate((20, 110, 200, 290))]
    body = GP("body", (0, 14.0, 0), bell + teeth, children=[core, gem] + chains + ribbons)
    return [GP("root", (0, 0, 0), children=[body])]


def prism_glass(pal, alpha, glow, edge=True):
    """Стекло колокола: полупрозрачные грани, светлое ребро сверху слева, редкие искры и радужный перелив;
    кромка (нижний ряд) светится."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        ph = rnd.uniform(0, 4)
        for j in range(H):
            for i in range(W):
                u, v = i / max(1, W - 1), j / max(1, H - 1)
                # верх грани чуть светлее, но не намного: у купола из ярусов светлые уступы шли полосами (п. 4.101)
                k = 3.4 - u * 1.4 + (-0.8 if face == "down" else 0) + (rnd.random() - 0.5) * 0.4   # верх как бока: уровни купола не кольцами
                c = pal[int(max(0, min(len(pal) - 1, round(k))))]
                c = mix(c, iris_color(ph + u * 1.2 + v * 0.7), 0.16)
                a = alpha
                if rnd.random() < 0.007:
                    c, a = 0xFFFFFF, 240
                    g.fput(X + i, Y + j, mix(glow, 0x000000, 0.2))
                if edge and face not in ("up", "down") and j >= H - K:
                    c, a = glow, 230
                    g.fput(X + i, Y + j, mix(glow, 0x000000, 0.35))
                t.fput(X + i, Y + j, c, a)
    return brush


def ribbon_brush(pal, glow, alpha=120):
    """Ротовая лопасть (п. 4.101): полупрозрачная перепонка с радужным переливом, книзу тает; ни светящейся кромки,
    ни полос."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        ph = rnd.uniform(0, 4)
        for j in range(H):
            for i in range(W):
                u, v = i / max(1, W - 1), j / max(1, H - 1)
                c = mix(pal[3], pal[4], 0.5 + 0.5 * math.sin(u * 3.0 + ph))
                c = mix(c, iris_color(ph + u + v * 0.6), 0.2)
                # книзу лопасть тает (прозрачнее), а не светлеет полосой
                a = int(alpha * (1.0 - 0.45 * v)) if face not in ("up", "down") else alpha
                t.fput(X + i, Y + j, c, a)
    return brush


def prism_skin(pal, glow, heart):
    return Skin({
        "*": prism_glass(pal, 150, glow, False), "shell": prism_glass(pal, 150, glow, False), "rim": prism_glass(pal, 175, glow, False),
        "tooth": facet_crystal(pal[4], 0.3), "chime": facet_crystal(pal[3], 0.4), "gem": facet_crystal(mix(pal[4], 0xFFFFFF, 0.3), 0.1),
        "lobe": prism_glass(pal, 175, glow, False), "tentacle": prism_glass(pal, 125, glow, False),
        "knot": glow_fill(mix(glow, pal[3], 0.6), mix(glow, pal[4], 0.45)),
        "bead": glow_fill(mix(glow, pal[3], 0.35), glow), "core": slime_flesh([mix(c, heart, 0.5) for c in pal], 170, grad=0.6, specks=1.0, glow_specks=True),
        "heart": glow_fill(heart, mix(heart, 0xFFFFFF, 0.6)), "ribbon": ribbon_brush(pal, glow),
    })


def prism_jelly():
    amethyst = [0x2A1446, 0x44206E, 0x603496, 0x8050BE, 0xA878DE, 0xD0B0F4]
    rose = [0x3A1430, 0x5C2048, 0x823468, 0xA8508A, 0xCE7CB0, 0xF0B4D8]
    skins = {"prism_jelly": prism_skin(amethyst, 0xD8A8FF, 0xFFE0FF), "prism_jelly_rose": prism_skin(rose, 0xFFB0E0, 0xFFF0D0)}
    entity_model("prism_jelly", [p.epart() for p in prism_parts()], skins, 128, 256)


# --- Пепельный ревенант: пустой доспех; ноги-поножи с наколенниками, юбка из пластин, кираса в три яруса с дырой,
#     где горит душа; наплечники в три яруса; шлем-бацинет с выпуклым забралом и щелью, пламя души над шлемом;
#     рваный алый плащ; двуручный меч из чернокамня с круглой гардой и светящейся кромкой (в правой) ---

def revenant_parts():
    """Пепельный ревенант — павший рыцарь (п. 4.101, 4.103; рыцарем — п. 4.104): топфхельм с латунным ободом, тёмной
    щелью забрала и двумя огоньками-глазами в ней (кость plume — глаза вспыхивают в рёве и гаснут в пепле), красный
    гребень из конского волоса стекает по затылку; красное сюрко поверх кирасы с гербом-пламенем, пояс с пряжкой,
    полы сюрко спереди и сзади, кольчужный подол, набедренники; наплечники куполом с пластинами в латунной кайме;
    длинный меч с перекрестьем дугой и навершием; треугольный щит на левой руке; плащ складками вокруг спины."""
    foot = (loft_z([(2.4, 1.35, 2.2, 1.35), (-0.6, 1.25, 2.3, 1.25), (-3.4, 0.95, 2.0, 0.95), (-5.6, 0.7, 1.4, 0.7)], "iron", cx=-3.1, k=0.06)
            + [gbox((-5.0, 2.3, -1.9), (-1.2, 2.55, -1.5), "iron_dark"), gbox((-4.8, 1.75, -3.9), (-1.4, 2.0, -3.5), "iron_dark")])
    shin = GP("shin_r", (-3.1, 11.6, 0),
              loft_y([(11.8, -3.1, 0.0, 2.25, 2.35), (8.4, -3.1, 0.1, 2.15, 2.25), (5.2, -3.1, 0.2, 1.9, 2.0), (2.4, -3.1, 0.3, 1.75, 1.85)], "iron", k=0.06)
              + sphere(-3.1, 12.0, -1.5, 1.95, "iron_hi", ry=1.7)                                         # наколенник
              + round_xy(-5.15, 12.0, -1.6, 0.6, 0.55, 1.35, "trim", st=0.04) + foot)                   # крылышко
    leg = GP("leg_r", (-3.1, 20.8, 0),
             loft_y([(21.0, -3.1, 0.0, 2.55, 2.6), (17.0, -3.1, 0.05, 2.45, 2.5), (12.6, -3.1, 0.0, 2.15, 2.25)], "mail", k=0.06)
             + loft_y([(19.8, -3.1, -0.7, 2.75, 2.2), (14.6, -3.1, -0.8, 2.5, 2.0)], "iron", k=0.06), children=[shin])
    tasset = round4((-6.2, 16.2, -4.45), (-2.75, 20.6, -3.45), "iron", st=0.05) + round4((-6.0, 14.6, -4.15), (-2.95, 16.4, -3.2), "lame", st=0.04)

    def flap(back):
        z0, z1 = (3.95, 4.4) if back else (-4.3, -3.85)
        return [gbox((-2.6, 13.4, z0), (2.6, 20.95, z1), "tabard"), gbox((-1.95, 12.45, z0 + 0.04), (1.95, 13.4, z1 - 0.04), "tabard")]
    trunk = (loft_y([(16.4, 0, 0.2, 5.5, 3.6), (18.6, 0, 0.1, 5.9, 3.8), (21.2, 0, 0.0, 6.0, 3.8)], "mail", k=0.08)          # кольчужный подол
             + loft_y([(21.0, 0, 0.0, 6.2, 4.35), (22.8, 0, 0.0, 6.2, 4.35)], "leather", k=0.05)                      # пояс
             + round4((-1.05, 21.15, -4.8), (1.05, 22.65, -4.2), "trim", st=0.04)                                     # пряжка
             + loft_y([(22.6, 0, 0.0, 5.7, 3.6), (25.2, 0, -0.2, 6.4, 4.0), (28.0, 0, -0.35, 7.1, 4.35), (30.6, 0, -0.25, 7.2, 4.3),
                       (31.8, 0, -0.1, 6.85, 4.1)], "surcoat", k=0.1)                                                  # сюрко
             + loft_y([(31.6, 0, -0.05, 6.7, 4.0), (32.6, 0, 0.0, 6.5, 3.9), (33.8, 0, 0.2, 5.0, 3.3)], "iron", k=0.08)  # верх кирасы
             + loft_y([(33.4, 0, 0.1, 4.2, 3.3), (35.2, 0, 0.1, 3.5, 2.9)], "iron_dark", k=0.05)                       # горжет
             + flap(False) + flap(True) + tasset + mirror_x(tasset))
    # плащ: валик по плечам и семь полотнищ дугой вокруг спины — складки то ближе, то дальше; низ рваный
    folds = [(-7.1, -5.0, 3.1, 11.6), (-5.3, -3.1, 4.0, 9.4), (-3.4, -1.1, 4.55, 8.2), (-1.4, 1.4, 4.8, 7.6),
             (1.1, 3.4, 4.55, 8.6), (3.1, 5.3, 4.0, 9.8), (5.0, 7.1, 3.1, 11.9)]
    cape = GP("cape", (0, 33.0, 4.0), round4((-6.6, 31.4, 3.3), (6.6, 33.8, 5.5), "mantle", st=0.06)
              + [gbox((x0, yb, z0), (x1, 31.8, z0 + 0.5), "cape") for x0, x1, z0, yb in folds])

    def arm_bones(sword):
        hand = (round4((-9.7, 9.8, -2.3), (-5.9, 13.4, 2.3), "iron_dark", st=0.06)
                + round4((-9.9, 10.4, -2.55), (-5.7, 12.0, -1.0), "iron", st=0.04))                  # костяшки
        kids = []
        if sword:
            # длинный меч: клинок с долом сужается к острию, перекрестье дугой к клинку, кожаная рукоять, навершие
            blade = [gbox((-8.15, 9.95, -26.0), (-7.45, 13.25, -3.5), "blade"), gbox((-8.1, 10.35, -29.2), (-7.5, 12.85, -25.95), "blade"),
                     gbox((-8.05, 10.85, -31.6), (-7.55, 12.35, -29.15), "blade"), gbox((-7.98, 11.3, -32.9), (-7.62, 11.9, -31.55), "blade")]
            guard = (round4((-8.55, 9.4, -3.95), (-7.05, 13.8, -2.95), "trim", st=0.04)
                     + [gbox((-8.4, 13.7, -3.75), (-7.2, 15.3, -3.05), "trim"), gbox((-8.35, 15.2, -4.35), (-7.25, 15.9, -3.45), "trim"),
                        gbox((-8.4, 7.9, -3.75), (-7.2, 9.5, -3.05), "trim"), gbox((-8.35, 7.3, -4.35), (-7.25, 8.0, -3.45), "trim")])
            kids.append(GP("sword", (-7.8, 11.6, 0), blade + guard + [gbox((-8.3, 11.05, -3.2), (-7.3, 12.15, 3.4), "grip")]
                           + ball(-7.8, 11.6, 4.2, 1.05, "trim")))
        else:
            # треугольный щит снаружи предплечья, лицом вперёд-наружу; ряды сужаются к острию внизу
            kids.append(GP("shield", (-7.8, 16.4, 0), [gbox((-10.95, y0, -hz), (-10.35, y1, hz), "shield") for y0, y1, hz in SHIELD_ROWS],
                           rot=(0, 25, 0)))                 # в GeckoLib поворот по y обратный mobview до п. 4.104
        fore = GP("forearm_r", (-7.8, 21.6, 0),
                  sphere(-7.8, 21.4, 0.3, 1.9, "iron_hi", ry=1.6)
                  + loft_y([(21.0, -7.8, 0.0, 1.95, 2.05), (17.4, -7.8, 0.0, 2.05, 2.15), (14.6, -7.8, 0.0, 1.9, 2.0)], "iron", k=0.06)
                  + round4((-10.2, 13.2, -2.6), (-5.4, 14.8, 2.6), "trim", st=0.05) + hand, children=kids)
        return GP("arm_r", (-7.6, 31.0, 0),
                  loft_y([(29.4, -7.9, 0.0, 1.85, 1.95), (25.6, -7.9, 0.0, 1.8, 1.9), (22.0, -7.85, 0.0, 1.7, 1.8)], "mail", k=0.06)
                  + sphere(-8.5, 31.3, 0.0, 3.15, "iron", ry=2.5)
                  + round4((-11.2, 28.5, -3.75), (-6.2, 30.1, 3.75), "lame", st=0.06)
                  + round4((-10.8, 27.0, -3.35), (-6.6, 28.7, 3.35), "lame", st=0.05), children=[fore])
    arm_r = arm_bones(True)
    arm_l = mirror_gp(arm_bones(False), "arm_l")
    # глаза: два огонька в щели забрала (кость plume — вспыхивают в рёве, гаснут в пепле)
    plume = GP("plume", (0, 38.45, -4.4), [gbox((-1.75, 38.2, -4.75), (-0.75, 38.7, -4.2), "eye"),
                                           gbox((0.75, 38.2, -4.75), (1.75, 38.7, -4.2), "eye")], floating=True)
    # кость collar пуста (п. 4.104): языки огня на затылке торчали сзади свечками; огонь души — частицы у ворота
    collar = []
    helm = (loft_y([(34.2, 0, -0.3, 3.8, 3.9), (35.8, 0, -0.4, 4.1, 4.15), (38.6, 0, -0.4, 4.15, 4.2), (40.6, 0, -0.35, 3.95, 4.0)],
                   "helm", k=0.08)
            + sphere(0, 40.4, -0.35, 4.0, "helm", ry=2.9)                                                # купол: уровни шара, а не ярусы-улей
            + loft_y([(39.35, 0, -0.38, 4.28, 4.33), (40.05, 0, -0.36, 4.2, 4.25)], "trim", k=0.04))        # латунный обод
    crest = (round4((-0.75, 43.0, -1.2), (0.75, 43.9, 1.4), "trim", st=0.03)                                     # держатель
             + loft_z([(-2.0, 43.9, 0.45, 0.45), (-0.8, 44.5, 0.8, 0.85), (0.8, 44.9, 0.95, 1.0), (2.4, 44.6, 0.95, 1.0),
                       (3.6, 43.6, 0.85, 0.95)], "crest", k=0.05)
             + loft_y([(43.8, 0, 3.4, 0.85, 0.85), (42.0, 0, 3.6, 0.8, 0.8), (39.8, 0, 4.45, 0.7, 0.7), (37.6, 0, 4.75, 0.55, 0.55),
                       (36.0, 0, 4.7, 0.3, 0.3)], "crest", k=0.05))
    head = GP("head", (0, 34.6, 0), helm + crest, children=[plume])
    neck = GP("neck", (0, 34.6, 0), children=[head, GP("collar", (0, 34.8, 0), collar, floating=True)])
    torso = GP("torso", (0, 21.0, 0), trunk, children=[neck, cape, arm_r, arm_l])
    return [GP("root", (0, 0, 0), children=[torso] + side(leg))]


# ряды треугольного щита (y0, y1, полуширина): верх со скруглёнными углами, к низу острие
SHIELD_ROWS = [(21.45, 21.85, 3.55), (17.6, 21.45, 4.0), (16.3, 17.6, 3.85), (15.1, 16.3, 3.55), (14.05, 15.1, 3.15), (13.15, 14.05, 2.65),
               (12.35, 13.15, 2.1), (11.65, 12.35, 1.5), (11.05, 11.65, 0.9), (10.65, 11.05, 0.35)]


def _drop(u, v, r=1.0, h=2.6):
    """Капля пламени (п. 4.104): круг радиуса r внизу, к вершине на высоте h над его центром сходится в острие;
    u — поперёк, v — вверх от центра круга; < 0 внутри."""
    t = np.clip(v / h, 0, 1)
    return np.where(v <= 0, np.hypot(u, v) - r, np.abs(u) - r * (1 - t) ** 1.35)


def fill3d(color, fn=None, grain=0.04):
    """Ровная ткань по телу (п. 4.104): цвет × fn(X, Y, Z) × мелкое зерно — без полос-складок cloth и пятен.
    Кладёт непрозрачную основу сама (body_brush только перекрашивает уже нарисованное)."""
    c = np.array(rgba(color)[:3], dtype=float)

    def f(X, Y, Z, rgb):
        m = fn(X, Y, Z) if fn else np.ones_like(X)
        n = 1 + grain * ((np.sin(X * 12.9898 + Y * 78.233 + Z * 37.719) * 43758.5453) % 1 - 0.5) * 2
        return c * (m * n)[..., None]
    return layered(lambda face, t, g, x, y, w, h, rnd: [t.fput(X, Y, color) for X, Y, fx, fy in px_loop(t, x, y, w, h)],
                   body_brush(f))


def mark3d(fn, faces=ALL_FACES):
    """Знаки по телу (п. 4.104): fn(X, Y, Z) → слои (маска, цвет, свечение) — маска закрашивается цветом поверх
    нарисованного; свечение > 0 — тот же цвет и в слой свечения. Герб, кайма, щель забрала идут через стыки
    брусков, как светотень shade3d."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face not in faces or "cube" not in _CUR or _CUR["cube"].box is None:
            return
        K = t.k
        X0, Y0, W, H = x * K, y * K, w * K, h * K
        if W <= 0 or H <= 0:
            return
        Xs, Ys, Zs = face_xyz(face, x, y, w, h, K)
        reg = np.asarray(t.img.crop((X0, Y0, X0 + W, Y0 + H))).astype(np.float64)
        for m, color, glow in fn(Xs, Ys, Zs):
            m = np.broadcast_to(m, Xs.shape)
            reg[m, :3] = rgba(color)[:3]
            if glow:
                for j, i in zip(*np.nonzero(m)):
                    g.fput(X0 + i, Y0 + j, color, glow)
        t.img.paste(Image.fromarray(np.round(reg).astype(np.uint8), "RGBA"), (X0, Y0))
    return brush


def ragged3d(rows=3):
    """Рваный низ полотнищ (п. 4.104): у каждой колонки снизу прозрачны 0..rows текселей — по координате тела, так
    что лицо и изнанка полотнища рваные одинаково."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face in ("up", "down") or "cube" not in _CUR or _CUR["cube"].box is None:
            return
        K = t.k
        Xs, Ys, Zs = face_xyz(face, x, y, w, h, K)
        for i in range(w * K):
            n = int(((math.sin(Xs[0, i] * 91.7 + Zs[0, i] * 53.3) * 4375.85) % 1) * (rows + 1))
            for j in range(min(n, h * K)):
                t.img.putpixel((x * K + i, (y + h) * K - 1 - j), (0, 0, 0, 0))
    return brush


def lamp(color):
    """Огонёк (п. 4.104): ровный светлый цвет и полное свечение — глаза в щели забрала."""
    c = mix(color, 0xFFFFFF, 0.55)

    def brush(face, t, g, x, y, w, h, rnd):
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            t.fput(X, Y, c)
            g.fput(X, Y, c, 255)
    return brush


def flame_brush(glow, core):
    """Пламя души: к низу язык белее, к верху — тающий цвет; светится целиком."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                k = j / max(1, H - 1)
                c = mix(glow, core, k * 0.7)
                a = 200 + int(55 * k)
                t.fput(X + i, Y + j, c, a)
                g.fput(X + i, Y + j, c)
    return brush


def revenant_skin(metal, cloak, trim, glow):
    # п. 4.104: рыцарь — латы ровным металлом без неоновых трещин, латунная (у бронзового — серебряная) отделка,
    # сюрко и плащ ровной тканью, герб-пламя на груди и на щите; свет души только в глазах и на затылке
    lit = lambda X, Y, Z: (1.0 + 0.12 * np.clip((Y - 20.0) / 12.0, 0, 1) - 0.18 * np.clip((9.0 - Y) / 9.0, 0, 1)
                           + 0.14 * np.exp(-((np.abs(X) - 2.2) / 1.6) ** 2) * (Z < 0))
    cloth_lit = lambda X, Y, Z: (1.0 + 0.1 * np.clip((Y - 22.0) / 10.0, -1, 1)) * (1 + 0.05 * np.sin(X * 1.2))
    iron = plate3d(metal, 2, lit)

    def emblem(u, v, front, r=1.45, h=3.9):
        d = _drop(u, v, r, h)
        return [(front & (d < 0.05), trim[1], 0), (front & (d < -0.42), trim[4], 0),
                (front & (_drop(u, v + 0.3, r * 0.42, h * 0.5) < 0), trim[5], 0)]

    def slit(X, Y, Z):
        m = (Z < -1.0) & (np.abs(X) < 2.95)
        return [(m & (np.abs(Y - 38.45) < 0.45), 0x07070A, 0), (m & (Y > 37.72) & (Y < 38.0), metal[5], 0)]

    def surcoat(X, Y, Z):
        return [(Y > 31.25, trim[3], 0)] + emblem(X, Y - 26.4, Z < -2.0)

    def tabard(X, Y, Z):
        return [((np.abs(X) > 2.15) | (Y < 13.85), trim[3], 0)]

    def lames(X, Y, Z):
        return [(((Y > 28.45) & (Y < 28.9)) | ((Y > 26.95) & (Y < 27.4)), trim[3], 0),
                ((Y > 14.55) & (Y < 15.0), trim[3], 0)]

    rows = sorted(SHIELD_ROWS)

    def shield(X, Y, Z):
        out = np.abs(X) > 10.65
        idx = np.clip(np.searchsorted([r[0] for r in rows], Y, side="right") - 1, 0, len(rows) - 1)
        hz = np.array([r[2] for r in rows])[idx]
        y0 = np.array([r[0] for r in rows])[idx]
        below = np.array([0.0] + [r[2] for r in rows[:-1]])[idx]
        d = np.minimum(np.minimum(hz - np.abs(Z), 21.85 - Y), np.where(np.abs(Z) > below - 0.05, Y - y0, 9.0))
        return ([(~out, 0x2E1E12, 0), (out & (d > 0.5), cloak[3], 0)]
                + emblem(Z, Y - 15.4, out & (d > 0.5), 1.5, 4.2))

    def blade(X, Y, Z):
        half = np.interp(-Z, [3.5, 26.0, 29.2, 31.6, 32.9], [1.65, 1.65, 1.25, 0.75, 0.3])
        return [(np.abs(Y - 11.6) > half - 0.32, 0xE8EEF6, 0), ((np.abs(Y - 11.6) < 0.28) & (Z > -27.0), 0x4A5059, 0)]
    steel = [0x30343C, 0x4C525C, 0x6E7682, 0x949CA8, 0xBCC4CE, 0xE4EAF2]
    cape_lit = lambda X, Y, Z: (1 + 0.08 * np.sin(X * 1.7)) * (1 - 0.4 * np.clip((13.0 - Y) / 5.0, 0, 1))
    return Skin({
        "*": iron, "iron": iron, "iron_dark": plate3d([mix(c, 0x000000, 0.3) for c in metal], 2, lit), "iron_hi": plate3d(metal, 3, lit),
        "lame": layered(plate3d(metal, 2, lit), mark3d(lames)),
        "helm": layered(plate3d(metal, 3, lit), mark3d(slit)),
        "mail": cloth([mix(c, 0x000000, 0.2) for c in metal], 2, 3),
        "leather": surface(GEAR_LEATHER, 2, 3), "grip": surface(GEAR_LEATHER, 2, 3), "trim": polished(trim, 3),
        "surcoat": layered(fill3d(cloak[3], cloth_lit), mark3d(surcoat)),
        "tabard": layered(fill3d(cloak[3], cloth_lit), mark3d(tabard)),
        "shield": layered(polished(trim, 3), mark3d(shield, faces=("left", "right")),
                          shade3d(lambda X, Y, Z: 1 + 0.08 * np.clip((Y - 16.0) / 5.0, -1, 1))),
        "blade": layered(polished(steel, 3), mark3d(blade, faces=("left", "right"))),
        "crest": layered(fur(cloak, edge=False), shade3d(lambda X, Y, Z: 1 + 0.12 * np.clip((Y - 41.0) / 3.0, -1, 1))),
        "cape": layered(fill3d(cloak[3], cape_lit), ragged3d(3)), "mantle": fill3d(cloak[2], cloth_lit),
        "eye": lamp(glow), "flame": flame_brush(glow, 0xFFFFFF), "flame_tip": flame_brush(glow, 0xE8FFFF),
    })


def ash_revenant():
    black_iron = [0x1C1C22, 0x2C2C34, 0x40404A, 0x585862, 0x76767F, 0x9A9AA6]
    bronze = [0x2A1A0C, 0x4A3018, 0x704A24, 0x966632, 0xBC8844, 0xE0B474]    # п. 4.104: светлее — тёмная читалась деревом
    crimson = [0x2A0808, 0x4A0E0E, 0x6E1616, 0x922020, 0xB43030, 0xD04848]
    plum = [0x1A0A20, 0x2E1236, 0x441C4E, 0x5C2868, 0x763884, 0x924CA0]
    brass = [0x3A2808, 0x5C4012, 0x86621E, 0xB08A30, 0xD8B450, 0xF4DC8A]
    silver = [0x2A2C30, 0x464A50, 0x6A7078, 0x9098A0, 0xB8C0C8, 0xE0E6EC]
    skins = {"ash_revenant": revenant_skin(black_iron, crimson, brass, 0x5AE0FF),
             "ash_revenant_bronze": revenant_skin(bronze, plum, silver, 0x7AF0D8)}
    entity_model("ash_revenant", [p.epart() for p in revenant_parts()], skins, 256, 256)


# --- Тинник: приземистая тварь из студня; широкая пасть с зубами и языком, глаза-пузыри на макушке, приманка на
#     стебельке дугой вперёд; лягушачьи лапы с перепонками; тёмное ядро сквозь студень, пузыри на спине ---

def lurker_parts():
    """Тинник (п. 4.101, проработан в п. 4.103): тело каплей — широкое и низкое, к спине горбом, верхняя губа нависает
    над пастью; нижняя челюсть дугой, зубы по краю дугой; глаза-купола с веком сверху; бородавки-пузыри по спине;
    передние лапы — плечо, предплечье, кисть с тремя пальцами и перепонкой; задние — толстое бедро, голень,
    длинная ступня с перепонкой."""
    body = (loft_zf([(-9.4, 7.6, 7.0, 3.2), (-7.0, 7.8, 8.8, 4.6), (-3.0, 7.9, 9.8, 6.0), (2.0, 7.8, 9.8, 6.2),
                     (6.4, 7.2, 8.8, 5.4), (9.0, 6.4, 6.6, 4.0)], "jelly", k=0.1)
            + loft_zf([(-7.6, 2.4, 7.6, 1.0), (0.0, 2.2, 8.6, 1.0), (7.4, 2.4, 7.2, 1.0)], "belly", k=0.06)
            + [gbox((-6.8, 2.6, -8.6), (6.8, 4.8, -4.6), "maw")]
            + ball(0, 7.6, 1.6, 3.2, "core")
            + [b for (x, y, z, r) in ((-4.8, 13.0, 3.6, 0.95), (3.9, 13.4, 2.4, 0.75), (5.8, 12.2, 5.6, 0.85), (-1.8, 13.9, 0.6, 0.6),
                                      (1.6, 12.4, 7.0, 0.75), (-6.6, 11.0, 6.2, 0.7), (7.6, 10.4, 1.0, 0.6)) for b in sphere(x, y, z, r, "bubble")])
    upper_teeth = [gbox((x - 0.32, 3.9, -9.3 + 0.012 * x * x), (x + 0.32, 4.8, -8.8 + 0.012 * x * x), "tooth") for x in (-6.0, -4.0, -2.0, 0.0, 2.0, 4.0, 6.0)]
    lower_teeth = [gbox((x - 0.3, 4.2, -9.1 + 0.012 * x * x), (x + 0.3, 5.1, -8.6 + 0.012 * x * x), "tooth") for x in (-5.0, -3.0, -1.0, 1.0, 3.0, 5.0)]
    jaw = GP("jaw", (0, 4.2, -4.6), loft_zf([(-9.4, 3.0, 7.0, 1.4), (-6.4, 2.8, 8.2, 1.75), (-3.2, 2.8, 8.4, 1.8)], "jelly", k=0.06) + lower_teeth)
    tongue = GP("tongue", (0, 4.6, -6.0), loft_z([(-5.6, 4.5, 1.3, 0.5), (-8.0, 4.5, 1.15, 0.45)], "tongue", k=0.03) + ball(0, 4.5, -8.8, 1.1, "tongue"))
    # п. 4.105: радужка — набор лица: золотая, с горизонтальным лягушачьим зрачком и бликом (вертикальная щель
    # читалась кошачьей), моргает — радужка уходит под студень глазного яблока
    eye = GP("eye_r", (-4.2, 12.6, -3.4), sphere(-4.2, 13.4, -3.6, 2.2, "eyeball", ry=2.0)
             + loft_z([(-5.8, 14.9, 2.3, 0.6), (-2.0, 15.3, 2.5, 0.7), (-0.6, 14.9, 1.8, 0.5)], "jelly", cx=-4.2, k=0.03),
             children=[eye_kit("r", (-4.2, 13.45, -5.78), 2.8, 2.25, white=False, lash=0, flick=False, pupil=(0.56, 0.32), glint=0.22)])
    # стебель приманки дугой вперёд и вниз (прямой столбик с перекладиной читался буквой «Г»)
    bulb = GP("bulb", (0, 17.4, -4.6), sphere(0, 16.3, -5.2, 1.35, "lure") + ball(0, 16.3, -5.2, 0.7, "lure_core"))
    lure2 = GP("lure2", (0, 17.4, -1.4), loft_z([(-1.9, 17.7, 0.34, 0.34), (-3.0, 18.0, 0.32, 0.32), (-4.1, 17.85, 0.3, 0.3)], "stalk", k=0.02)
               + loft_y([(17.9, 0, -4.6, 0.28, 0.28), (17.2, 0, -5.0, 0.26, 0.26)], "stalk", k=0.02), children=[bulb])
    lure = GP("lure", (0, 13.8, -1.0), loft_y([(13.6, 0, -1.0, 0.5, 0.5), (15.4, 0, -1.2, 0.45, 0.45), (16.8, 0, -1.5, 0.4, 0.4),
                                               (17.8, 0, -1.9, 0.36, 0.36)], "stalk", k=0.02),
              children=[lure2])
    fingers_f = [b for dz, dx in ((-0.9, -0.9), (-1.2, 0.0), (-0.9, 0.9)) for b in loft_z([(-4.8, 0.45, 0.35, 0.4), (-6.6 + dz * 0.3, 0.4, 0.3, 0.35)], "jelly", cx=-8.8 + dx, k=0.02)
                 + sphere(-8.8 + dx, 0.45, -6.9 + dz * 0.3, 0.45, "bubble")]
    fl = GP("leg_f_r", (-7.2, 4.2, -3.6), loft_y([(5.4, -7.6, -3.6, 1.6, 1.6), (2.8, -8.3, -4.1, 1.3, 1.3), (0.8, -8.7, -4.5, 1.15, 1.15)], "jelly", k=0.05)
            + fingers_f + [gbox((-10.4, 0.05, -7.4), (-7.2, 0.45, -4.2), "web")])
    toes_b = [b for dx in (-1.4, 0.0, 1.4) for b in loft_z([(1.6, 0.45, 0.38, 0.42), (-1.8, 0.4, 0.32, 0.36)], "jelly", cx=-9.4 + dx, k=0.02)
              + sphere(-9.4 + dx, 0.45, -2.0, 0.45, "bubble")]
    bl = GP("leg_b_r", (-8.0, 5.2, 5.0), sphere(-8.8, 5.4, 5.6, 3.1, "jelly", ry=2.7)
            + loft_z([(8.4, 2.6, 1.6, 1.5), (5.4, 1.8, 1.4, 1.3), (2.6, 1.2, 1.3, 1.1)], "jelly", cx=-9.4, k=0.04)
            + toes_b + [gbox((-11.4, 0.05, -1.8), (-7.4, 0.5, 2.4), "web")])
    body_gp = GP("body", (0, 6.0, 1.0), body + upper_teeth, children=[jaw, tongue, lure] + side(eye))
    return [GP("root", (0, 0, 0), children=[body_gp] + side(fl) + side(bl))]


def lurker_iris(eye):
    """Глаз-пузырь: жёлто-зелёная светящаяся радужка с вертикальным зрачком-щелью."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                if face == "front" and u * u + v * v > 1.25:
                    t.fput(X + i, Y + j, 0, 0)
                    continue
                pupil = face == "front" and abs(i - (W - 1) / 2) < max(1.0, W * 0.125) and abs(v) < 0.86
                c = 0x0A120A if pupil else mix(mix(eye, 0x6A7A10, 0.35 * (u * u + v * v)), 0xFFFFFF, 0.2 * (1 - j / max(1, H)))
                t.fput(X + i, Y + j, c)
                if not pupil:
                    g.fput(X + i, Y + j, mix(c, 0x000000, 0.2))
        if face == "front" and W >= 6:
            t.fput(X + 1, Y + 1, 0xFFFFFF)
            g.fput(X + 1, Y + 1, 0xFFFFFF)
    return brush


def lurker_skin(pal, core, eye, lure):
    # п. 4.103: тело из многих брусков — перепад по грани мягче (grad 1.6 пестрил кирпичами), светотень по телу
    j = layered(slime_flesh(pal, 178, grad=0.5, specks=0.8, ripples=True, gloss=0.6),
                shade3d(lambda X, Y, Z: 1.0 + 0.1 * np.clip((Y - 8.0) / 6.0, 0, 1) - 0.16 * np.clip((5.0 - Y) / 4.0, 0, 1)))
    return Skin({
        "*": j, "jelly": j, "belly": slime_flesh([mix(c, 0xE8E0A0, 0.25) for c in pal], 200, grad=0.4),
        "core": layered(nucleus([mix(c, core, 0.6) for c in pal], mix(core, 0xFFFFFF, 0.3)), glow_veins(mix(lure, 0x000000, 0.3), 0.5)),
        "maw": surface([0x0A0606, 0x140A0A, 0x1E1010, 0x2A1616, 0x361C1C, 0x442222], 1, 2),
        "tooth": surface(BONE, 3, 4), "tongue": surface([0x3A1018, 0x5A1A26, 0x7A2836, 0x9A3A48, 0xBA5262, 0xD8707E], 2, 3),
        "eyeball": slime_flesh([mix(c, 0xFFFFFF, 0.35) for c in pal], 210, grad=0.5), "iris": lurker_iris(eye),
        **eye_skin(eye, pupil=0x080604, glow=True),
        "lure": glow_fill(lure, mix(lure, 0xFFFFFF, 0.5)), "lure_core": glow_fill(0xFFFFFF),
        "stalk": slime_flesh([mix(c, 0x000000, 0.25) for c in pal], 220, grad=0.4),
        "web": slime_flesh(pal, 150, grad=0.2, streak=0.6), "bubble": slime_flesh([mix(c, 0xFFFFFF, 0.4) for c in pal], 120, grad=0.2, gloss=1.0),
    })


def mire_lurker():
    green = [0x0E2A18, 0x16402A, 0x205A3A, 0x2E764C, 0x449660, 0x64B47C, 0x90D4A0]
    bog = [0x1E2410, 0x2E361A, 0x424C24, 0x586430, 0x707E3E, 0x8C9A52, 0xB0BC74]
    skins = {"mire_lurker": lurker_skin(green, 0x1A0A20, 0xE8F060, 0xC8FF70),
             "mire_lurker_bog": lurker_skin(bog, 0x2A1008, 0xFFC860, 0xFFE070)}
    entity_model("mire_lurker", [p.epart() for p in lurker_parts()], skins, 256, 128)


def veil_silk_icon():
    """Вуалевый шёлок — клубок бледной нити: витки идут параллельными дугами, хвостик нити — вверх-влево."""
    silk = ramp_of(0xC4BCE6)
    ic = Icon(seed_of("veil_silk"))

    def ball(x, y):
        if not circ(x, y, 8.8, 9.4, 5.3):
            return None
        d = math.hypot(x - 15.5, y - 16.0)
        for r in (8.2, 9.7, 11.2, 12.7):
            if r - 0.45 <= d <= r + 0.15:
                return silk, 5
            if r + 0.15 < d <= r + 0.6:
                return silk, 1
        return silk, None
    ic.shape(ball)
    strand = [(4.6, 6.6), (3.5, 5.6), (3.8, 4.3), (2.9, 3.2), (2.0, 2.9), (1.4, 1.8)]
    for a, b in zip(strand, strand[1:]):
        ic.shape(lambda x, y, a=a, b=b: (silk, 4) if capsule(x, y, a, b, 0.4) else None)
    ic.render("item/veil_silk", glints=((7, 6.6, 0xFFFFFF),))


def underside_fauna():
    mossback()
    veil_stalker()
    prism_jelly()
    ash_revenant()
    mire_lurker()
    veil_silk_icon()


# ---------- Звери дальних земель (п. 4.102): медовик, солнечный скарабей, инеевый олень, туманная цапля, лунная рысь ----
# Морда — к −z, y вверх от земли; формы — круглые бруски, шары и звенья (как у обитателей Изнанки, п. 4.101).

def comb_brush(pal):
    """Налипшие соты: янтарная масса, ячейки — тёмные капли в шахматном порядке со светлым ободком сверху (не решётка:
    стенок между ячейками нет, только сами ячейки), мёд в ячейках поблёскивает."""
    base = surface(pal, 2, 3)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        step = 3 * K
        for j in range(K, H - K, step):
            off = (j // step) % 2 * (step // 2)
            for i in range(K + off, W - K, step):
                t.fput(X + i, Y + j, pal[1])
                if i + 1 < W:
                    t.fput(X + i + 1, Y + j, pal[0])
                if j > 0:
                    t.fput(X + i, Y + j - 1, pal[4])
                if rnd.random() < 0.4 and j + 1 < H:
                    t.fput(X + i, Y + j + 1, pal[5])
    return brush


def spots_fn(cols, n=6, size=1, faces=("left", "right", "up", "back", "front")):
    """Пятна по шерсти (рысь, медвежонок): n пятен разного цвета из cols, размер size×size и чуть больше."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face not in faces:
            return
        X, Y, W, H = _full(t, x, y, w, h)
        K = t.k
        count = max(1, n * W * H // (64 * K * K))
        for _ in range(count):
            cx, cy = rnd.randrange(W), rnd.randrange(H)
            s = size * K + rnd.randrange(K + 1)
            c = cols[rnd.randrange(len(cols))]
            for dj in range(s):
                for di in range(s + (1 if rnd.random() < 0.5 else 0)):
                    if 0 <= cx + di < W and 0 <= cy + dj < H and not (dj in (0, s - 1) and di in (0, s)):
                        t.fput(X + cx + di, Y + cy + dj, c)
    return brush


def sun_brush(core, rim):
    """Солнечный шар: светлое ядро к верху, к краю грани — густое золото, медленные вихри; светится весь."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        ph = rnd.uniform(0, 6.28)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                d = min(1.0, (u * u + v * v) ** 0.5)
                sw = 0.5 + 0.5 * math.sin((u * 3.1 + v * 2.3) + math.sin(v * 4.0 + ph) * 1.2)
                k = (1 - d) * 0.75 + sw * 0.25
                if face == "down":
                    k *= 0.7
                c = mix(rim, core, max(0.0, min(1.0, k)))
                t.fput(X + i, Y + j, c)
                g.fput(X + i, Y + j, mix(c, 0x000000, 0.12))
    return brush


def chitin(pal, sheen):
    """Хитин: гладкая пластина с фаской, переливом — полоса оттенка sheen наискосок по боковой и верхней грани."""
    base = surface(pal, 3, 4)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face == "down":
            return
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                s = (i / max(1, W) + j / max(1, H) * 0.6)
                band = math.exp(-((s - 0.55) / 0.18) ** 2)
                if band > 0.15:
                    c = t.fget(X + i, Y + j)
                    t.fput(X + i, Y + j, mix(c, sheen, band * 0.55))
    return brush


def soft_brush(pal, alpha=255, fade=False):
    """Мягкое перо/пух: вертикальные пряди без резких стержней; fade — к нижнему краю прозрачнее (туманные перья)."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        n = len(pal)
        for i in range(W):
            base = 2.4 + rnd.uniform(-0.5, 0.6) + 0.35 * math.sin(i * 0.9 / t.k)
            cut = H if not fade else H - rnd.randrange(0, max(1, H // 4))
            for j in range(cut):
                v = j / max(1, H - 1)
                k = base + (0.5 - v) * 1.0 + BAYER[j % 2, i % 2] * 0.4
                a = alpha if not fade else int(alpha * (1 - v * 0.55))
                t.fput(X + i, Y + j, pal[int(max(0, min(n - 1, round(k))))], a)
    return brush


def beast_eye(iris, glint=0xFFFFFF, glow=False, slit=False):
    """Глаз зверя: радужка цвета iris, тёмный зрачок (у рыси — щель), блик; glow — радужка светится."""
    def brush(face, t, g, x, y, w, h, rnd):
        X, Y, W, H = _full(t, x, y, w, h)
        for j in range(H):
            for i in range(W):
                u, v = (i + 0.5) / W * 2 - 1, (j + 0.5) / H * 2 - 1
                pupil = (abs(u) < 0.22) if slit else (u * u + v * v < 0.3)
                c = 0x0A0806 if pupil else iris
                t.fput(X + i, Y + j, c)
                if glow and not pupil:
                    g.fput(X + i, Y + j, mix(iris, 0x000000, 0.2))
        gi, gj = max(0, W // 4), max(0, H // 4)
        t.fput(X + gi, Y + gj, glint)
        if glow:
            g.fput(X + gi, Y + gj, glint)
    return brush


def claws(x, y, z, n, w, dz=-0.9, role="claw", spread=1.2, length=1.0):
    """Ряд когтей на передней кромке лапы: n штук на ширине w, чуть вниз и вперёд."""
    out = []
    for k in range(n):
        cx = x - spread * (n - 1) / 2 + spread * k
        out.append(gbox((cx - 0.26, y, z + dz - length), (cx + 0.26, y + 0.6, z + dz), role))
    return out


# --- Медовик: бочка-тело с горбом на загривке, круглые уши, короткая морда в мёде, лапы-тумбы с когтями; на загривке
#     и бёдрах налипшие соты, с них свисают медовые капли. Тело с передними лапами — от бёдер (встаёт на дыбы) ---

HONEY_FUR = [0x3A230C, 0x5C3812, 0x80521C, 0xA46E28, 0xC89038, 0xE6B45A]
HONEY_COMB = [0x5A3204, 0x8A520A, 0xB87612, 0xDA9A20, 0xF2BE3C, 0xFFE08A]


def bruin_parts():
    """Медовик (п. 4.102, проработан в п. 4.103): тело — горб над лопатками, широкая грудь, круп; лохматая бахрома
    по низу и на локтях; лапы — толстые колонны «в штанах», широкая ступня с подушками и янтарными когтями;
    голова — широкий лоб с тёмными надбровьями, щёки-брыли, сужающаяся морда, круглые уши; на спине — соты
    комьями и потёки мёда."""
    def paw(x, z, w=2.9):
        return (dome(x, 0.05, z - 0.05 * w, w, 1.95, "paw", rz=w * 0.95)                                  # п. 4.104: куполом
                + ball(x - 1.5, 1.0, z - w + 0.1, 0.95, "paw") + ball(x, 1.05, z - w - 0.1, 1.0, "paw") + ball(x + 1.5, 1.0, z - w + 0.1, 0.95, "paw")
                + claws(x, 0.05, z - w - 0.6, 3, w, dz=0, spread=1.5, length=1.1))
    shin_f = GP("shin_f_r", (-6.2, 6.5, -8), loft_y([(7.4, -6.2, -8.0, 2.55, 2.45), (4.2, -6.2, -8.05, 2.35, 2.25), (1.8, -6.2, -8.1, 2.45, 2.35)], "fur", k=0.08)
                + paw(-6.2, -8.0))
    leg_f = GP("leg_f_r", (-6.2, 13.5, -8), loft_y([(16.0, -6.4, -7.8, 3.3, 3.4), (12.6, -6.3, -8.0, 3.0, 3.0), (9.4, -6.2, -8.0, 2.75, 2.7),
                                                  (6.8, -6.2, -8.0, 2.6, 2.5)], "fur", k=0.12)
               + ball(-6.2, 13.8, -8.0, 3.2, "fur") + [gbox((-7.6, 8.6, -6.2), (-4.8, 11.4, -4.8), "fur_dark")], children=[shin_f])  # бахрома на локте
    shin_b = GP("shin_b_r", (-6.4, 6.8, 8.6), loft_y([(7.6, -6.4, 8.6, 2.55, 2.45), (4.4, -6.4, 8.5, 2.35, 2.25), (1.8, -6.4, 8.4, 2.45, 2.4)], "fur", k=0.08)
                + paw(-6.4, 8.4, 3.0))
    leg_b = GP("leg_b_r", (-6.4, 14.0, 8.0), loft_y([(17.4, -6.6, 7.6, 3.7, 4.2), (13.4, -6.5, 8.0, 3.3, 3.6), (10.0, -6.4, 8.4, 2.8, 2.8),
                                                   (7.2, -6.4, 8.6, 2.55, 2.5)], "fur", k=0.14)
               + ball(-6.4, 14.2, 8.2, 3.6, "fur"), children=[shin_b])
    # п. 4.105: глаз был утоплен в голове за мордой и надбровьем — спереди его не было видно совсем; теперь маленькие
    # тёмные медвежьи глаза с бликом над мордой (набор лица, моргают)
    eye = []
    ear = sphere(-4.6, 21.9, -16.4, 1.7, "ear", ry=1.55) + round_xy(-4.6, 22.1, -18.15, -17.6, 0.85, 0.8, "ear_in", st=0.03)
    head_boxes = (loft_z([(-14.0, 17.6, 4.6, 4.2), (-17.0, 17.9, 5.4, 4.6), (-20.0, 17.5, 5.0, 4.3), (-21.8, 16.9, 4.1, 3.7)], "fur", k=0.12, fine=True)
                  + round_xy(0, 21.0, -20.2, -15.2, 4.0, 1.1, "fur_dark", st=0.06)
                  + ball(-4.0, 15.4, -18.6, 2.5, "ruff") + ball(4.0, 15.4, -18.6, 2.5, "ruff")
                  + loft_z([(-20.6, 15.8, 3.1, 2.5), (-23.8, 15.6, 2.8, 2.2), (-25.8, 15.6, 2.3, 1.9)], "muzzle", k=0.08)
                  + sphere(0, 16.7, -25.5, 1.25, "nose", ry=0.95) + [gbox((-0.18, 15.2, -26.0), (0.18, 16.0, -25.6), "nose")]
                  # п. 4.114: сплошная полоса мёда в пасти на рёве светилась по углам морды парой «глаз» — теперь тёмное
                  # нёбо, клыки и одна нить мёда сбоку
                  + [gbox((-1.83, 13.77, -25.1), (1.83, 14.43, -21.0), "maw")]
                  + [gbox((sx * 1.45 - 0.27, 13.05, -25.33), (sx * 1.45 + 0.27, 14.2, -24.79), "claw") for sx in (-1, 1)]
                  + [gbox((0.37, 13.33, -24.57), (0.73, 14.1, -24.21), "honey")]
                  + eye + mirror_x(eye) + ear + mirror_x(ear))
    jaw = GP("jaw", (0, 14.2, -17), round_xy(0, 13.4, -24.6, -17.0, 2.6, 1.0, "muzzle", st=0.06)
             + [gbox((-0.14, 11.9, -23.72), (0.14, 12.5, -23.44), "honey")] + ball(0, 11.62, -23.58, 0.36, "honey"))
    head = GP("head", (0, 17, -15), head_boxes, children=[jaw] + eye_pair((-2.3, 19.15, -22.02), 1.0, 0.96, white=False, lash=0.16,
                                                                            flick=False, pupil=(0.46, 0.6), glint=0.32))
    neck = GP("neck", (0, 17, -10.5), loft_z([(-9.4, 17.0, 6.3, 5.7), (-12.8, 17.2, 5.7, 5.3), (-16.0, 17.2, 5.0, 4.7)], "fur", k=0.12, fine=True)
              + round_xy(0, 12.6, -15.0, -10.0, 3.6, 1.2, "ruff", st=0.06), children=[head])
    # соты комьями по спине, с потёками мёда
    combs = (round4((-4.2, 23.6, -8.6), (3.6, 25.4, -2.0), "comb", st=0.08) + ball(-3.4, 24.0, -3.0, 1.6, "comb")
             + round4((-2.6, 22.8, 1.0), (3.2, 24.4, 5.2), "comb", st=0.06) + ball(2.2, 23.6, 6.0, 1.3, "comb")
             + round4((-9.4, 15.0, 5.0), (-7.8, 19.4, 9.6), "comb", st=0.06)
             + [gbox((-0.4, 21.6, -8.9), (0.4, 23.8, -8.4), "honey"), gbox((-0.25, 20.4, -8.85), (0.25, 21.8, -8.45), "honey"),
                gbox((-9.7, 13.6, 6.6), (-9.2, 15.2, 7.2), "honey"), gbox((3.0, 21.2, 4.0), (3.5, 23.0, 4.5), "honey")])
    # п. 4.114: пять длинных брусков бахромы на вставшем медведе читались решёткой — теперь круглое светлое брюхо
    # и клочья шерсти вразбежку по его краям
    tufts = [(-6.1, 8.5, -5.6, 1.5), (-6.6, 8.3, -1.9, 1.7), (-6.3, 8.4, 2.3, 1.45), (-5.6, 8.6, 5.7, 1.6)]
    fringe = (loft_z([(-8.6, 9.1, 4.9, 1.5), (-5.0, 8.7, 6.1, 1.9), (0.0, 8.45, 6.5, 2.0), (4.6, 8.65, 6.0, 1.85), (8.4, 9.2, 4.7, 1.4)],
                     "belly", k=0.13, sub=2, fine=True)
              + [b for i, (x, y, z, r) in enumerate(tufts) for b in ball(x, y, z, r, "fur") + ball(-x + 0.17, y + 0.13, z + 0.9 - 0.31 * i, r * 0.96, "fur")])
    body_boxes = (loft_z([(-11.6, 14.6, 7.0, 6.6), (-9.0, 15.4, 8.8, 7.8), (-5.0, 16.0, 9.2, 8.3), (0.0, 15.5, 8.8, 7.7),
                          (5.0, 15.3, 9.0, 7.5), (9.4, 15.3, 8.7, 7.1), (12.6, 15.1, 7.5, 6.3), (14.0, 14.9, 5.6, 5.0)], "fur", k=0.2, sub=2, fine=True)
                  + round_xy(0, 22.0, -10.4, -1.0, 6.2, 1.9, "fur_dark", st=0.12)                      # горб
                  + fringe
                  + ball(0, 17.6, 14.4, 1.7, "fur_dark") + combs)
    body = GP("body", (0, 12.5, 8), body_boxes, children=[neck] + side(leg_f))
    return [GP("root", (0, 0, 0), children=[body] + side(leg_b))]


def bruin_skin(fur_pal, belly, muzzle):
    f = layered(fur(fur_pal, edge=False), shade3d(lambda X, Y, Z: 1.0 + 0.1 * np.clip((Y - 9.0) / 12.0, 0, 1) - 0.18 * np.clip((7.0 - Y) / 6.0, 0, 1)))
    dark = [mix(c, 0x000000, 0.28) for c in fur_pal]
    return Skin({
        "*": f, "fur": f, "fur_dark": fur(dark), "ruff": fur([mix(c, 0xFFFFFF, 0.08) for c in fur_pal]),
        "belly": surface(belly, 2, 3), "muzzle": surface(muzzle, 2, 3), "paw": surface(dark, 1, 3),
        "claw": surface(HORN, 2, 4), "nose": surface([0x0A0604, 0x140C08, 0x20140C, 0x2C1C12, 0x3A2618, 0x4A3220], 2, 4),
        "eye": beast_eye(0x2A1608, 0xFFF4D8), "ear": fur(dark), "ear_in": surface(muzzle, 1, 2),
        "maw": surface([0x1E0A0A, 0x301212, 0x461C1A, 0x5E2824, 0x763630, 0x8C463C], 1, 2),
        **eye_skin(0x5A3414, pupil=0x0A0604, lash=dark[0], iris_light=0.16),
        "comb": comb_brush(HONEY_COMB), "honey": glow_fill(0xF0A41C, 0xFFD060),
    })


def honey_bruin():
    pale = [0x5A4426, 0x80663C, 0xA48A58, 0xC4AA76, 0xDECA98, 0xF2E4BE]
    dark = [0x1E120A, 0x301C10, 0x462A18, 0x5E3C22, 0x7A522E, 0x986A3E]
    skins = {"honey_bruin": bruin_skin(HONEY_FUR, [mix(c, 0xFFE0A0, 0.3) for c in HONEY_FUR], [0x6A4A26, 0x94703E, 0xBC9658, 0xD8B676, 0xEED296, 0xFAE8BC]),
             "honey_bruin_dark": bruin_skin(dark, [mix(c, 0xC08040, 0.25) for c in dark], [0x4A3220, 0x6A4A2E, 0x8C6640, 0xAA8254, 0xC49E6C, 0xDAB888]),
             "honey_bruin_pale": bruin_skin(pale, [mix(c, 0xFFFFFF, 0.2) for c in pale], [0x7A6040, 0xA08460, 0xC0A47E, 0xD8C09C, 0xECD8B8, 0xFAEED6])}
    entity_model("honey_bruin", [p.epart() for p in bruin_parts()], skins, 256, 256)


# --- Солнечный скарабей: грудной щит-купол, надкрылья половинками (раскрываются), под ними сложенные крылья, голова
#     с лопатой и изогнутым рогом, усики с булавой, шесть ног; перед мордой — светящийся солнечный шар (катится) ---

def scarab_parts():
    """Солнечный скарабей (п. 4.102, проработан в п. 4.103): переднеспинка куполом, надкрылья — два выпуклых купола
    с бороздками и швом, брюшко из сегментов; голова-лопата с зубцами по краю, жвалы, рог дугой из трёх звеньев,
    усики с пластинчатой булавой; ноги — бедро, колено, голень с зубцами (передние — копательные, шире), лапка
    с коготками."""
    def leg(name, x, z, out, down, front=False):
        lx = x - out
        teeth = ([gbox((lx - 1.0, 0.4 + i * 0.95, z - 0.25), (lx - 0.55, 0.85 + i * 0.95, z + 0.25), "spur") for i in range(3)] if front else
                 [gbox((lx - 0.85, 1.2, z - 0.2), (lx - 0.5, 1.6, z + 0.2), "spur"), gbox((lx - 0.8, 2.4, z - 0.2), (lx - 0.5, 2.8, z + 0.2), "spur")])
        foot = ([gbox((lx - 0.95, 0.0, z - 1.9), (lx + 0.35, 0.55, z + 0.1), "leg"), gbox((lx - 0.6, 0.0, z - 2.5), (lx - 0.1, 0.4, z - 1.8), "spur")]
                if front else [gbox((lx - 0.75, 0.0, z - 0.35), (lx - 0.25, 0.45, z + 1.7), "leg"), gbox((lx - 0.65, 0.0, z + 1.6), (lx - 0.3, 0.35, z + 2.2), "spur")])
        tw = 0.75 if front else 0.6
        tip = GP(f"{name}_tip_r", (lx, 3.4, z),
                 loft_y([(3.7, lx - 0.1, z, tw, 0.55), (1.8, lx - 0.15, z, tw * 0.9, 0.5), (0.3, lx - 0.2, z, tw * 0.8, 0.45)], "leg", k=0.02)
                 + ball(lx, 3.6, z, 0.62, "leg") + teeth + foot)
        femur = ([gbox((lx, 3.35, z - 0.8), (x + 0.2, 4.85, z + 0.8), "leg"),
                 gbox((lx + 0.4, 3.15, z - 0.55), (x, 5.05, z + 0.55), "leg")])
        return GP(f"{name}_r", (x, 4.6, z), femur, rot=(0, 0, -down), children=[tip])
    legs = [leg("leg_f", -3.2, -4.0, 4.2, 10, front=True), leg("leg_m", -4.4, 1.0, 3.8, 6), leg("leg_b", -4.4, 5.6, 4.0, 4)]
    # голова: лопата с зубцами, глаза по бокам, жвалы, рог дугой из трёх звеньев, усики с пластинчатой булавой
    horn = GP("horn", (0, 7.0, -7.4), stick(0, 8.4, -7.6, 0.9, 1.5, "horn", st=0.05) + ball(0, 7.2, -7.5, 1.05, "horn"), rot=(-18, 0, 0), children=[
        GP("horn2", (0, 9.8, -7.6), stick(0, 11.0, -7.6, 0.66, 1.3, "horn", st=0.04), rot=(-28, 0, 0), children=[
            GP("horn3", (0, 12.2, -7.6), stick(0, 13.0, -7.6, 0.42, 0.9, "horn", st=0.03) + stick(0, 14.1, -7.6, 0.24, 0.4, "horn_tip"), rot=(-22, 0, 0))])])
    club = [gbox((-2.5 + 0.0, 5.0, -11.5), (-1.6, 6.3, -11.25), "club"), gbox((-2.6, 5.05, -11.15), (-1.5, 6.35, -10.9), "club"),
            gbox((-2.5, 5.0, -10.8), (-1.6, 6.3, -10.55), "club")]
    antenna = GP("antenna_r", (-2.0, 5.6, -8.6), [gbox((-2.25, 5.45, -10.6), (-1.85, 5.8, -8.6), "leg")] + club, rot=(-20, 25, 0))
    eye = ball(-3.0, 5.4, -7.0, 0.66, "eye")
    teeth = [gbox((-3.2 + i * 1.6, 3.7, -10.55), (-2.4 + i * 1.6, 4.5, -10.0), "chitin") for i in range(5)]
    mand = [gbox((-1.6, 3.2, -10.0), (-0.9, 3.7, -8.8), "horn"), gbox((-1.3, 3.2, -10.4), (-0.7, 3.6, -9.9), "horn")]
    head_boxes = (loft_zf([(-4.6, 5.3, 3.0, 1.8), (-6.6, 5.2, 3.3, 1.75), (-8.8, 4.8, 3.2, 1.4)], "chitin", k=0.06)
                  + round_xy(0, 4.3, -10.0, -8.6, 3.6, 0.85, "chitin", st=0.05) + teeth
                  + eye + mirror_x(eye) + mand + mirror_x(mand))
    head = GP("neck", (0, 5.4, -5.2), children=[GP("head", (0, 5.4, -5.2), head_boxes, children=[horn] + side(antenna))])
    # надкрылье: выпуклый купол по длине, по верху — две бороздки, вдоль середины — шов; под ним сложенное крыло
    elytron = GP("elytron_r", (-0.1, 8.6, 0.0),
                 loft_zf([(0.1, 7.3, 2.75, 2.05), (2.0, 7.65, 2.95, 2.4), (5.5, 7.75, 3.0, 2.5), (8.8, 7.35, 2.7, 2.15), (11.2, 6.6, 1.9, 1.45)],
                        "elytra", cx=-2.9, k=0.08)
                 + [gbox((-2.42, 10.1, 1.6), (-2.18, 10.32, 9.2), "stria"), gbox((-3.72, 10.0, 2.0), (-3.48, 10.22, 8.8), "stria"),
                    gbox((-0.32, 8.9, 0.4), (-0.06, 10.0, 10.6), "stria")],
                 children=[GP("wing_r", (-1.0, 8.0, 1.0), [gbox((-5.0, 7.6, 1.2), (-0.8, 7.8, 9.4), "membrane")])])
    thorax = (loft_zf([(-5.6, 6.3, 3.6, 2.6), (-4.0, 6.5, 4.8, 3.2), (-1.5, 6.6, 5.1, 3.3), (0.8, 6.4, 4.9, 3.0)], "chitin", k=0.1)
              + round_xy(0, 9.5, -4.4, -0.4, 3.4, 0.6, "chitin", st=0.06)
              + [gbox((-3.8, 9.75, -4.0), (3.8, 10.0, -3.6), "stria")])                     # кромка-валик переднеспинки
    abdomen = (loft_zf([(0.0, 5.3, 4.8, 2.4), (5.0, 5.1, 4.6, 2.2), (10.4, 4.7, 3.6, 1.8)], "under", k=0.08)
               + [gbox((-4.3, 2.75, zz), (4.3, 3.05, zz + 0.4), "stria") for zz in (1.6, 4.0, 6.4, 8.6)])
    body = GP("body", (0, 6.0, 1.0), thorax + abdomen, children=[head] + side(elytron) + [l2 for l in legs for l2 in side(l)])
    # п. 4.102: шар — пять круглых слоёв по сфере (три бруска давали бочонок-фонарь)
    # п. 4.103: слои стопкой снова читались бочонком — теперь сфера из вложенных уровней
    ball_ = GP("ball", (0, 5.0, -15.0), sphere(0, 4.6, -15.0, 4.5, "sun"))
    return [GP("root", (0, 0, 0), children=[body, ball_])]


def chitin3d(pal, sheen, y0=7.4, y1=10.4, amt=0.5):
    """Хитин с отливом по телу (п. 4.103): верх купола переливается в sheen, бока — в цвет панциря; полоса наискосок
    на каждой грани (chitin) на мелких брусках давала «зебру»."""
    c = np.array(rgba(sheen)[:3], dtype=float)

    def fn(X, Y, Z, rgb):
        k = np.clip((Y - y0) / (y1 - y0), 0, 1) ** 1.5 * amt * (0.75 + 0.25 * np.sin(Z * 0.45 + X * 0.3))
        return rgb * (1 - k[..., None]) + c * k[..., None]
    return layered(surface(pal, 3, 4), body_brush(fn, faces=("up", "right", "front", "left", "back")))


def scarab_skin(shell, sheen, under, sun_core, sun_rim, eye):
    return Skin({
        "*": chitin3d(shell, sheen), "chitin": chitin3d(shell, sheen), "elytra": chitin3d(shell, mix(sheen, 0xFFFFFF, 0.15)),
        "under": surface(under, 2, 3), "leg": surface(under, 1, 3), "spur": surface(HORN, 3, 4),
        "stria": surface([mix(c, 0x000000, 0.35) for c in shell], 1, 3),  # п. 4.103: бороздки, шов, кромки
        "horn": chitin3d([mix(c, 0x000000, 0.15) for c in shell], sheen, 5.0, 11.0, 0.4), "horn_tip": facet_crystal(sun_core, 0.3),
        "club": surface(under, 3, 4), "eye": glow_fill(eye, mix(eye, 0xFFFFFF, 0.5)),
        "membrane": soft_brush([0x6A5A40, 0x8A7A5A, 0xAA9A78, 0xC8BA98, 0xE0D4B8, 0xF4ECDA], alpha=150),
        "sun": sun_brush(sun_core, sun_rim),
    })


def sun_scarab():
    jade = [0x0C2418, 0x14382A, 0x1E5040, 0x2A6A56, 0x3A8670, 0x56A48C]
    ruby = [0x2A0A10, 0x441218, 0x601C22, 0x80282E, 0xA0383C, 0xC05250]
    azure = [0x0A1630, 0x12244A, 0x1C3666, 0x284C84, 0x3866A2, 0x5084C0]
    under = [0x140E08, 0x241A10, 0x36281A, 0x4A3824, 0x604A30, 0x7A603E]
    skins = {"sun_scarab": scarab_skin(jade, 0xF2C84A, under, 0xFFF4C0, 0xF0A020, 0xFFB030),
             "sun_scarab_ruby": scarab_skin(ruby, 0xFFB060, under, 0xFFE8B0, 0xF07820, 0xFF8040),
             "sun_scarab_azure": scarab_skin(azure, 0x9CE8FF, under, 0xFFF8D8, 0xF0B840, 0x80E0FF)}
    entity_model("sun_scarab", [p.epart() for p in scarab_parts()], skins, 256, 256)


# --- Инеевый олень: стройное тело, белая грива на шее и груди, длинные ноги с тёмными копытами; рога — ветви из
#     голубого льда: ствол из трёх звеньев загибается назад и наружу, отростки — вперёд и вверх (каждый своя кость) ---

def stag_parts():
    """Инеевый олень (п. 4.102, проработан в п. 4.103): тело — глубокая грудь, поджарый живот, круп; лопатки и бёдра
    буграми, белое «зеркало» на крупе; на груди и горле — инеевая грива прядями вниз; ноги стройные — плечо, колено,
    тонкая пясть, раздвоенное копыто; голова — лоб, сужающаяся морда, тёмный нос, глаза в тёмной обводке, уши-листья
    со светлой серединой; рога — ветви изо льда (лирой, п. 4.102)."""
    def hoof(x, z):
        return (round4((x - 1.0, 0.0, z - 1.25), (x - 0.08, 1.25, z + 0.8), "hoof", st=0.05)
                + round4((x + 0.08, 0.0, z - 1.25), (x + 1.0, 1.25, z + 0.8), "hoof", st=0.05)
                + round4((x - 0.95, 1.2, z - 0.95), (x + 0.95, 1.8, z + 0.75), "leg", st=0.03)
                + [gbox((x - 0.3, 1.6, z + 0.6), (x + 0.3, 2.1, z + 1.0), "hoof")])          # шпора
    shin_f = GP("shin_f_r", (-3.0, 6.4, -7.0), loft_y([(6.9, -3.0, -7.0, 0.75, 0.8), (4.0, -3.0, -7.05, 0.62, 0.66), (1.7, -3.0, -7.1, 0.66, 0.7)], "leg")
                + ball(-3.0, 6.6, -7.0, 0.85, "leg") + hoof(-3.0, -7.0))
    leg_f = GP("leg_f_r", (-3.0, 12.6, -7.0), loft_y([(14.6, -3.15, -6.8, 1.85, 2.1), (11.4, -3.1, -7.0, 1.45, 1.6), (8.8, -3.05, -7.1, 1.05, 1.15),
                                                    (6.6, -3.0, -7.05, 0.85, 0.9)], "fur"), children=[shin_f])
    shin_b = GP("shin_b_r", (-3.0, 7.4, 7.8), loft_y([(7.9, -3.0, 8.0, 0.75, 0.85), (4.4, -3.0, 7.85, 0.62, 0.66), (1.7, -3.0, 7.7, 0.66, 0.7)], "leg")
                + ball(-3.0, 7.6, 8.1, 0.9, "leg") + hoof(-3.0, 7.7))
    leg_b = GP("leg_b_r", (-3.1, 14.2, 6.4), loft_y([(16.4, -3.3, 5.6, 2.15, 2.9), (13.0, -3.2, 6.2, 1.85, 2.3), (10.2, -3.1, 7.0, 1.3, 1.5),
                                                   (7.6, -3.0, 7.9, 0.85, 0.95)], "fur"), children=[shin_b])

    def antler():
        # ствол: три звена, каждое своя кость (изгиб назад и наружу накапливается); отростки — свои кости, вперёд.
        # п. 4.102: у правого рога (x < 0) наклон z < 0 уводит верх НАРУЖУ — лира; при z > 0 рога сходились и в анфас давали «X»
        t1 = GP("tine_r1", (-1.7, 29.6, -12.4), stick(-1.7, 30.8, -12.4, 0.36, 1.2, "ice_tip", st=0.03), rot=(62, 0, 10))
        t2 = GP("tine_r2", (-1.7, 32.8, -12.4), stick(-1.7, 34.0, -12.4, 0.34, 1.3, "ice_tip", st=0.03), rot=(48, 0, -8))
        t3 = GP("tine_r3", (-1.7, 35.4, -12.4), stick(-1.7, 36.4, -12.4, 0.3, 1.0, "ice_tip", st=0.03), rot=(30, 0, 12))
        top = GP("antler_r3", (-1.7, 34.6, -12.4), stick(-1.7, 36.0, -12.4, 0.42, 1.5, "ice", st=0.03)
                 + stick(-1.7, 37.9, -12.4, 0.28, 0.5, "ice_tip"), rot=(-16, 0, 16), children=[t3])
        mid = GP("antler_r2", (-1.7, 31.2, -12.4), stick(-1.7, 33.0, -12.4, 0.5, 1.9, "ice", st=0.04), rot=(-22, 0, -10), children=[t2, top])
        return GP("antler_r", (-2.0, 27.4, -12.4), stick(-2.0, 29.4, -12.4, 0.62, 2.1, "ice", st=0.05) + ball(-2.0, 27.6, -12.4, 0.8, "burr"),
                  rot=(-10, 0, -26), children=[t1, mid])
    # уши-листья: узкие у основания, широкие в середине, кончик клином; светлая середина
    ear = GP("ear_r", (-2.4, 26.6, -11.6), [gbox((-3.6, 26.25, -12.2), (-2.4, 26.95, -11.2), "ear"), gbox((-5.6, 26.15, -12.5), (-3.4, 27.05, -10.9), "ear"),
                                           gbox((-6.6, 26.3, -12.2), (-5.4, 26.9, -11.2), "ear"), gbox((-5.4, 26.95, -12.25), (-3.6, 27.1, -11.15), "belly")],
             rot=(0, 0, -12))
    eye = []  # п. 4.105: глаз — деталь набора лица сбоку головы (eye_kit axis="x")
    head_boxes = (loft_zf([(-10.4, 25.7, 2.3, 2.3), (-12.4, 25.9, 2.9, 2.6), (-14.6, 25.6, 2.75, 2.4), (-16.2, 25.0, 2.2, 2.0)], "fur", k=0.06)
                  + loft_zf([(-15.8, 24.5, 2.05, 1.8), (-18.4, 24.3, 1.8, 1.55), (-20.0, 24.05, 1.45, 1.3)], "muzzle", k=0.05)
                  + sphere(0, 24.6, -19.95, 1.0, "nose", ry=0.78) + round_xy(0, 23.0, -19.2, -15.0, 1.55, 0.6, "belly", st=0.04)
                  + round_xy(0, 27.6, -14.2, -10.8, 1.9, 0.5, "fur", st=0.04)                          # лоб
                  + eye + mirror_x(eye))
    head = GP("head", (0, 24.6, -11.6), children=[GP("skull", (0, 24.6, -11.6), head_boxes, children=side(ear) + side(antler())
                                                     + eye_pair((-2.76, 26.0, -14.6), 1.25, 1.0, axis="x", white=False, lash=0.18,
                                                                flick=False, lower=True, pupil=(0.62, 0.5), glint=0.34))])
    mane_fringe = [gbox((-2.0, 16.2, -13.9), (2.0, 23.0, -12.4), "mane"), gbox((-1.4, 14.8, -13.6), (1.4, 16.6, -12.6), "mane"),
                   gbox((-0.7, 13.9, -13.3), (0.7, 15.0, -12.7), "mane")]
    neck = GP("neck", (0, 18.6, -8.4), loft_y([(16.6, 0, -9.8, 2.75, 2.9), (20.6, 0, -10.6, 2.35, 2.45), (25.2, 0, -11.2, 1.95, 2.05)], "fur", k=0.08)
              + mane_fringe, rot=(14, 0, 0), children=[head])
    # грива на груди: пряди ярусами вниз, клином к середине
    chest_mane = (round_xy(0, 13.8, -12.2, -8.6, 3.7, 3.3, "mane", st=0.1)
                  + [gbox((-2.8, 11.0, -11.9), (2.8, 13.0, -9.4), "mane"), gbox((-1.9, 9.9, -11.5), (1.9, 11.2, -9.8), "mane"),
                     gbox((-0.9, 9.1, -11.1), (0.9, 10.1, -10.2), "mane")])
    body_boxes = (loft_zf([(-10.8, 15.6, 3.8, 4.0), (-8.4, 15.8, 4.75, 4.85), (-4.6, 16.0, 4.8, 4.6), (-0.4, 16.35, 4.15, 3.95),
                          (3.4, 16.55, 4.35, 4.05), (7.2, 16.7, 4.6, 4.25), (10.0, 16.6, 3.9, 3.6), (11.0, 16.4, 2.9, 2.7)], "fur", k=0.14)
                  + round4((-3.4, 11.2, -8.2), (3.4, 12.2, 5.0), "belly", st=0.06)
                  + round_xy(0, 16.5, 10.6, 11.3, 2.5, 2.4, "belly", st=0.04)                            # белое «зеркало»
                  + ball(-3.6, 19.6, -6.8, 1.9, "fur") + ball(3.6, 19.6, -6.8, 1.9, "fur")              # лопатки
                  + ball(-3.9, 17.2, 6.4, 2.4, "fur") + ball(3.9, 17.2, 6.4, 2.4, "fur")                # бёдра
                  + chest_mane)
    tail = GP("tail", (0, 18.4, 10.0), ball(0, 17.6, 10.9, 1.4, "fur") + round_xy(0, 17.0, 11.0, 12.1, 1.0, 1.0, "belly", st=0.03), rot=(20, 0, 0))
    body = GP("body", (0, 15.5, 0), body_boxes, children=[neck, tail])
    return [GP("root", (0, 0, 0), children=[body] + side(leg_f) + side(leg_b))]


def stag_skin(fur_pal, mane, ice, eye):
    # п. 4.103: спина темнее, бока к низу светлее — по телу целиком
    f = layered(fur(fur_pal, edge=False), shade3d(lambda X, Y, Z: 1.0 + 0.1 * np.clip((15.0 - Y) / 3.0, 0, 1) - 0.12 * np.clip((Y - 19.5) / 1.5, 0, 1)))
    return Skin({
        "*": f, "fur": f, "mane": fur(mane), "belly": surface([mix(c, 0xFFFFFF, 0.3) for c in fur_pal], 2, 3),
        "leg": surface([mix(c, 0x000000, 0.12) for c in fur_pal], 2, 3), "hoof": surface([0x100C0C, 0x1C1616, 0x2A2222, 0x3A3030, 0x4A3E3E, 0x5C5050], 2, 4),
        "muzzle": surface([mix(c, 0x000000, 0.2) for c in fur_pal], 2, 3), "nose": surface([0x0A0A10, 0x14141C, 0x1E1E28, 0x2A2A36, 0x363644, 0x444454], 2, 4),
        "ear": surface(fur_pal, 2, 3), "eye": beast_eye(eye, 0xFFFFFF, glow=True),
        # п. 4.105: тёмный влажный глаз оленя с морозной голубизной; светящийся бледный глаз читался слепым
        **eye_skin(mix(eye, 0x101828, 0.62), pupil=0x06080C, lash=mix(fur_pal[0], 0x000000, 0.4)),
        "ice": facet_crystal(ice, 0.4), "ice_tip": facet_crystal(mix(ice, 0xFFFFFF, 0.35), 0.55), "burr": surface(fur_pal, 1, 2),
    })


def frost_stag():
    silver = [0x3A4A58, 0x546878, 0x70869A, 0x8EA6BA, 0xAEC4D6, 0xD2E2EE]
    mane = [0x9AAABA, 0xB4C4D2, 0xCCD8E4, 0xE0EAF2, 0xF0F6FA, 0xFFFFFF]
    dusk = [0x3A3040, 0x54465C, 0x6E6078, 0x8A7A94, 0xA698B0, 0xC6BAD0]
    skins = {"frost_stag": stag_skin(silver, mane, 0x9CE6FF, 0x9CE6FF),
             "frost_stag_dusk": stag_skin(dusk, mane, 0xC8B4FF, 0xD8C8FF)}
    entity_model("frost_stag", [p.epart() for p in stag_parts()], skins, 256, 256)


# --- Туманная цапля: тело-капля, шея S-изгибом из двух звеньев, клюв-кинжал, хохолок из двух длинных перьев назад;
#     на спине — туманные перья шлейфом (полупрозрачные, к концу тают); сложенные крылья вдоль боков и раскрытые
#     (видны только в полёте — рендер прячет одни или другие); длинные ноги с коленом назад, пальцы врастопырку ---

def heron_parts():
    """Туманная цапля (п. 4.102, проработана в п. 4.103): тело-веретено от высокой груди к хвосту; сложенное крыло —
    три слоя (кроющие сверху, второстепенные маховые, первостепенные клином до хвоста); на зобу свисают перья;
    шея S-образная, по передней стороне тёмные штрихи; голова с тёмной «шапкой» от глаза к затылку, светлые щёки,
    клюв-кинжал с тёмной линией рта; расправленное крыло — кроющие, маховые и «пальцы» на кончике."""
    def foot(x):
        return [gbox((x - 0.2, 0.0, -2.6), (x + 0.2, 0.45, 0.6), "leg"), gbox((x - 1.4, 0.0, -1.8), (x - 1.0, 0.45, 0.4), "leg"),
                gbox((x + 1.0, 0.0, -1.8), (x + 1.4, 0.45, 0.4), "leg"), gbox((x - 0.2, 0.0, 0.4), (x + 0.2, 0.45, 2.0), "leg"),
                gbox((x - 0.3, 0.0, -0.4), (x + 0.3, 0.7, 0.5), "leg")]
    shin = GP("shin_r", (-1.4, 8.4, 1.2), loft_y([(8.6, -1.4, 1.25, 0.38, 0.38), (4.4, -1.4, 1.0, 0.3, 0.32), (0.5, -1.4, 0.1, 0.3, 0.32)], "leg", k=0.02)
              + foot(-1.4) + ball(-1.4, 8.4, 1.2, 0.55, "leg"), rot=(-6, 0, 0))
    leg = GP("leg_r", (-1.4, 11.6, 0.8), loft_y([(12.2, -1.5, 0.7, 1.1, 1.2), (10.2, -1.45, 0.9, 0.85, 0.95), (8.5, -1.4, 1.15, 0.55, 0.6)], "feather", k=0.04),
             children=[shin])
    # голова: шапка (тёмная полоса от глаза к затылку), светлые щёки, клюв с линией рта, хохолок свисает назад
    crest = GP("crest", (0, 24.9, -3.2), [gbox((-0.2, 24.78, -3.4), (0.2, 25.12, 0.6), "crest"), gbox((-0.13, 24.84, 0.6), (0.13, 25.06, 3.0), "crest"),
                                         gbox((-0.12, 24.6, -2.0), (0.12, 24.82, 1.6), "crest")],
               rot=(-24, 0, 0))  # п. 4.102: xRot < 0 опускает задний конец — перо свисает (при > 0 торчало антенной)
    bill = GP("bill", (0, 24.0, -6.4), round4((-0.6, 23.55, -12.6), (0.6, 24.6, -6.2), "bill", st=0.04)
              + round4((-0.36, 23.75, -14.8), (0.36, 24.4, -12.4), "bill", st=0.02) + [gbox((-0.2, 23.9, -15.6), (0.2, 24.25, -14.7), "bill"),
              gbox((-0.62, 23.92, -12.4), (0.62, 24.02, -6.4), "crest"),            # линия рта
              gbox((-0.5, 23.3, -10.6), (0.5, 23.6, -6.4), "bill")])               # подклювье
    eye = [gbox((-1.4, 24.98, -6.0), (-1.0, 25.28, -3.0), "crest")]  # бровь-полоса к затылку; глаз — набор лица (п. 4.105)
    cheek = [gbox((-1.42, 23.55, -6.4), (-1.0, 24.4, -3.6), "breast")]
    skull = (loft_zf([(-7.0, 24.2, 0.9, 0.85), (-5.8, 24.4, 1.3, 1.25), (-4.0, 24.5, 1.45, 1.35), (-2.6, 24.4, 1.2, 1.15)], "head", k=0.04)
             + round_xy(0, 25.55, -5.8, -2.8, 0.9, 0.25, "crest", st=0.02))          # тёмное темя
    head = GP("head", (0, 23.6, -4.6), children=[GP("skull", (0, 23.6, -4.6), skull + eye + mirror_x(eye) + cheek + mirror_x(cheek),
                                                    children=[bill, crest] + eye_pair((-1.12, 24.68, -5.78), 0.76, 0.7, axis="x", white=False,
                                                                                      lash=0, flick=False, pupil=(0.5, 0.56), glint=0.36,
                                                                                      glint2=False))])
    streak = lambda y0, y1, z: [gbox((-0.18, y0, z - 0.06), (0.18, y1, z + 0.05), "crest")]
    neck2 = GP("neck2", (0, 19.8, -5.6), loft_y([(19.2, 0, -4.5, 0.95, 0.95), (21.6, 0, -4.4, 0.85, 0.85), (23.9, 0, -4.4, 0.95, 0.95)], "neck", k=0.04)
               + streak(19.6, 21.4, -5.4) + streak(21.8, 23.2, -5.3), rot=(-12, 0, 0), children=[head])
    neck1 = GP("neck1", (0, 15.8, -4.2), loft_y([(14.8, 0, -5.6, 1.6, 1.55), (17.2, 0, -5.7, 1.3, 1.25), (20.4, 0, -5.6, 1.05, 1.05)], "neck", k=0.05)
               + streak(16.0, 18.2, -7.1) + streak(18.6, 20.0, -6.8)
               # перья зоба: свисают с основания шеи клином
               + [gbox((-1.1, 12.6, -7.2), (1.1, 15.2, -6.6), "breast"), gbox((-0.75, 11.4, -7.1), (0.75, 12.8, -6.7), "breast"),
                  gbox((-0.35, 10.6, -7.0), (0.35, 11.6, -6.75), "breast")], rot=(18, 0, 0), children=[neck2])
    # шлейф туманных перьев: от спины назад и вниз, сужается к кончику (п. 4.102)
    plume_tip = GP("plume_tip", (0, 16.4, 8.6), [gbox((-1.5, 16.22, 8.4), (1.5, 16.52, 12.6), "mist"), gbox((-0.8, 16.26, 12.4), (0.8, 16.48, 14.8), "mist"),
                                                gbox((-0.35, 16.3, 14.6), (0.35, 16.44, 16.0), "mist")],
                   rot=(-20, 0, 0))
    plumes = GP("plumes", (0, 16.6, 1.0), [gbox((-2.4, 16.2, 1.0), (2.4, 16.6, 5.2), "mist"), gbox((-1.9, 16.2, 5.0), (1.9, 16.55, 8.8), "mist"),
                                          gbox((-1.6, 16.6, 0.0), (1.6, 16.9, 4.6), "mist")],
                rot=(-12, 0, 0), children=[plume_tip])
    # сложенное крыло: кроющие (округлый верх), второстепенные маховые, первостепенные клином к хвосту
    folded = GP("folded_r", (-3.3, 15.8, -3.4), [
        gbox((-3.75, 14.2, -4.4), (-3.1, 16.5, 2.2), "wing"), gbox((-3.6, 16.5, -3.6), (-3.1, 17.0, 1.2), "wing"),
        gbox((-3.98, 12.2, -3.0), (-3.4, 14.6, 5.4), "flight"), gbox((-3.85, 11.7, -2.0), (-3.45, 12.3, 4.4), "flight"),
        gbox((-3.7, 12.6, 5.2), (-2.6, 14.0, 9.0), "flight"), gbox((-3.3, 12.9, 8.8), (-2.2, 13.7, 11.2), "flight"),
        gbox((-2.9, 13.1, 11.0), (-2.2, 13.5, 12.4), "flight")])
    # расправленное крыло: плечо с кроющими, маховые по заднему краю, на кончике — четыре «пальца» с просветами
    fingers = [gbox((-23.8, 15.92, -1.6 + i * 1.35), (-20.2, 16.2, -0.75 + i * 1.35), "flight") for i in range(4)]
    wtip = GP("wing_tip_r", (-12.6, 16.1, -2.4), [gbox((-20.6, 15.85, -2.4), (-12.6, 16.35, 2.2), "wing"),
                                                  gbox((-20.4, 15.9, 2.0), (-12.6, 16.25, 5.6), "flight"),
                                                  gbox((-19.8, 16.35, -2.2), (-12.8, 16.55, 0.6), "breast")] + fingers)
    wing = GP("wing_r", (-3.4, 16.1, -3.0), [gbox((-12.8, 15.8, -3.0), (-3.4, 16.4, 2.6), "wing"),
                                             gbox((-12.8, 15.9, 2.4), (-3.6, 16.25, 6.8), "flight"),
                                             gbox((-12.4, 16.4, -2.8), (-3.8, 16.62, 0.8), "breast")], children=[wtip])  # светлые кроющие
    tail = round_xy(0, 13.5, 7.6, 10.4, 1.5, 0.45, "flight", st=0.05)  # п. 4.105: шаг не кратен 0.02 — иначе GenGeo сводит грани
    body_boxes = (loft_zf([(-7.0, 13.5, 2.3, 2.4), (-5.2, 13.8, 3.1, 3.1), (-2.2, 14.1, 3.45, 3.25), (1.4, 14.25, 3.3, 3.0),
                          (4.4, 14.15, 2.8, 2.5), (6.8, 13.95, 2.0, 1.8), (8.6, 13.75, 1.35, 1.15)], "feather", k=0.1)
                  + loft_zf([(-7.2, 12.9, 2.0, 1.9), (-4.6, 12.6, 2.6, 2.1), (-1.6, 12.4, 2.4, 1.8)], "breast", k=0.06) + tail)
    body = GP("body", (0, 14.0, 0), body_boxes, children=[neck1, plumes] + side(folded) + side(wing))
    return [GP("root", (0, 0, 0), children=[body] + side(leg))]


def heron_skin(pal, breast, mist, bill, eye):
    # светотень по телу (п. 4.103): спина и плечи крыла темнее, низ корпуса светлее
    sh = shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((13.0 - Y) / 2.5, 0, 1) - 0.12 * np.clip((Y - 16.0) / 2.0, 0, 1) * np.clip((Z + 1.0) / 4.0, 0, 1))
    f = layered(soft_brush(pal), sh)
    return Skin({
        "*": f, "feather": f, "neck": soft_brush([mix(c, 0xFFFFFF, 0.12) for c in pal]),
        "breast": soft_brush(breast), "head": soft_brush([mix(c, 0xFFFFFF, 0.25) for c in pal]),
        "crest": surface([0x0A0A10, 0x14141C, 0x20202A, 0x2C2C38, 0x3A3A48, 0x4A4A5A], 2, 3),
        "mist": soft_brush(mist, alpha=170, fade=True), "wing": soft_brush([mix(c, 0x000000, 0.1) for c in pal]),
        "flight": soft_brush([mix(c, 0x000000, 0.35) for c in pal]),
        "bill": surface(bill, 2, 4), "leg": surface([mix(c, 0x000000, 0.2) for c in bill], 2, 3), "eye": beast_eye(eye, 0xFFFFFF, glow=True),
        **eye_skin(eye, pupil=0x080806),
    })


def mist_heron():
    grey = [0x3A4450, 0x525E6C, 0x6C7A88, 0x8A98A6, 0xAAB6C2, 0xCCD6DE]
    breast = [0x8A949E, 0xA4AEB8, 0xBEC6CE, 0xD4DAE0, 0xE6EAEE, 0xF6F8FA]
    mist = [0x9AA8B4, 0xB4C0CA, 0xCCD6DE, 0xDEE6EC, 0xEEF2F6, 0xFFFFFF]
    slate = [0x2E3440, 0x434A58, 0x5A6272, 0x747C8E, 0x9098AA, 0xB0B8C8]
    bill = [0x5A4410, 0x7C5E18, 0xA07C22, 0xC49A30, 0xE0B848, 0xF4D46A]
    skins = {"mist_heron": heron_skin(grey, breast, mist, bill, 0xF2D040),
             "mist_heron_slate": heron_skin(slate, breast, [mix(c, 0xB8C8FF, 0.2) for c in mist], bill, 0xF0A040)}
    entity_model("mist_heron", [p.epart() for p in heron_parts()], skins, 256, 256)


# --- Лунная рысь: поджарое кошачье тело, высокий круп, толстые лапы с большими «снегоступами», короткий хвост с чёрным
#     кончиком; голова с бакенбардами-ершом, уши с кисточками; глаза — светлые полумесяцы (светятся) ---

def lynx_parts():
    """Лунная рысь (п. 4.102, проработана в п. 4.103): тело сужается от глубокой груди к поджатой талии и снова
    раздаётся к крупу, лопатки и бёдра буграми; длинные лапы — плечо, локоть, предплечье, широкая лапа-«снегоступ»
    с четырьмя пальцами; голова круглая, короткая морда с подушечками усов, по щекам — бакенбарды ступенями вниз
    и наружу (главная примета рыси), миндальные глаза с тёмной обводкой и слёзной полоской; хвост короткий."""
    def paw(x, z):
        toes = [b for dx in (-1.05, -0.36, 0.36, 1.05) for b in ball(x + dx, 0.5, z - 1.95, 0.44, "paw")]
        return (dome(x, 0.0, z - 0.45, 1.55, 1.3, "paw", rz=1.5)                                     # п. 4.104: лапа куполом
                + round4((x - 1.15, 1.1, z - 1.2), (x + 1.15, 1.7, z + 0.8), "fur", st=0.04) + toes)
    shin_f = GP("shin_f_r", (-2.4, 4.0, -5.6), loft_y([(4.6, -2.45, -5.75, 1.15, 1.25), (2.6, -2.4, -5.9, 1.0, 1.1),
                                                     (1.1, -2.4, -6.0, 1.05, 1.15)], "fur") + paw(-2.4, -5.8))
    leg_f = GP("leg_f_r", (-2.4, 8.6, -5.6), loft_y([(11.2, -2.7, -5.4, 1.7, 1.9), (8.6, -2.6, -5.5, 1.55, 1.6),
                                                   (6.2, -2.5, -5.7, 1.3, 1.4), (4.2, -2.45, -5.75, 1.2, 1.3)], "fur")
               + ball(-2.5, 5.0, -5.2, 1.05, "fur"), children=[shin_f])  # локоть
    shin_b = GP("shin_b_r", (-2.5, 4.4, 6.2), loft_y([(5.2, -2.55, 7.0, 0.95, 1.05), (3.07, -2.5, 6.7, 0.9, 1.0),
                                                     (1.1, -2.5, 6.4, 0.95, 1.05)], "fur", k=0.055) + ball(-2.55, 4.9, 7.1, 0.95, "fur")
                + paw(-2.5, 6.4))
    leg_b = GP("leg_b_r", (-2.5, 9.6, 5.4), loft_y([(12.0, -2.75, 5.0, 2.0, 2.4), (9.4, -2.75, 5.5, 1.85, 2.2),
                                                   (7.2, -2.65, 6.2, 1.45, 1.6), (5.0, -2.55, 6.9, 1.05, 1.15)], "fur"),
                children=[shin_b])
    # ухо — треугольник ступенями, светлая внутренняя сторона, короткая кисточка (п. 4.102)
    ear = GP("ear_r", (-1.9, 14.2, -10.6), [gbox((-3.0, 14.0, -11.2), (-0.8, 14.9, -10.3), "ear"), gbox((-2.7, 14.9, -11.05), (-1.1, 15.6, -10.4), "ear"),
                                           # п. 4.103: кисточка — тёмный кончик уха, а не тонкий штырь сверху (читался антенной)
                                           gbox((-2.3, 15.6, -10.95), (-1.5, 16.1, -10.5), "tuft"),
                                           gbox((-2.1, 16.1, -10.88), (-1.7, 16.45, -10.57), "tuft"),
                                           gbox((-2.6, 14.1, -11.28), (-1.2, 15.3, -11.2), "ear_in")], rot=(0, 0, -20))
    # бакенбарды (п. 4.103): круглый пучок шерсти вниз и наружу, сужается к острому кончику — четыре плоских бруска
    # спереди читались щеками робота; тёмные пряди по пучку рисует кисть
    ruff = loft_y([(12.6, -2.9, -11.4, 0.95, 1.25), (11.0, -3.7, -11.3, 1.05, 1.1), (9.4, -4.45, -11.1, 0.8, 0.85),
                   (8.2, -4.95, -10.95, 0.5, 0.55), (7.3, -5.2, -10.85, 0.22, 0.25)], "ruff", k=0.035)
    # глаза крупнее и вперёд (п. 4.103): в тени брови узкие глаза пропадали — морда спереди читалась маской
    # п. 4.105: глаз — деталь набора лица: миндалина с вертикальным зрачком, тёмная обводка со «стрелкой» к виску,
    # наружный уголок чуть выше; брусок брови над глазом убран — с ним морда смотрела исподлобья
    eye = [gbox((-0.82, 11.6, -13.58), (-0.64, 12.3, -13.38), "nose")]          # слёзная полоска
    jaw = GP("jaw", (0, 10.4, -12.0), round_xy(0, 9.9, -14.7, -12.0, 1.25, 0.55, "muzzle", st=0.04)
             + round_xy(0, 9.55, -14.1, -12.2, 0.9, 0.35, "belly", st=0.02)
             + [gbox((-0.75, 10.1, -14.55), (-0.45, 10.6, -14.25), "fang"), gbox((0.45, 10.1, -14.55), (0.75, 10.6, -14.25), "fang")])
    head_boxes = (loft_zf([(-8.7, 12.4, 2.4, 2.2), (-10.4, 12.5, 3.0, 2.6), (-12.4, 12.2, 2.9, 2.4), (-13.6, 11.8, 2.3, 1.95)], "fur", k=0.05)
                  + round_xy(0, 14.3, -12.6, -9.4, 2.1, 0.75, "fur", st=0.04)                       # лоб куполом
                  + round_xy(0, 10.95, -15.2, -13.0, 1.7, 1.2, "muzzle", st=0.05)
                  + ball(-0.78, 10.75, -14.95, 0.66, "muzzle") + ball(0.78, 10.75, -14.95, 0.66, "muzzle")  # подушечки усов
                  + [gbox((-0.6, 11.75, -15.45), (0.6, 12.25, -15.08), "nose"), gbox((-0.3, 11.5, -15.4), (0.3, 11.8, -15.1), "nose")]
                  + ruff + mirror_x(ruff) + eye + mirror_x(eye))
    head = GP("head", (0, 11.6, -9.2), head_boxes, children=side(ear) + [jaw]
              + eye_pair((-1.32, 12.72, -13.72), 1.2, 1.05, white=False, lash=0.1, pupil=(0.3, 0.82), glint=0.24, rot=(0, 0, 3)))
    neck = GP("neck", (0, 10.6, -6.6), loft_zf([(-5.8, 10.9, 2.9, 2.8), (-8.2, 11.5, 2.6, 2.55), (-9.8, 11.9, 2.35, 2.3)], "fur", k=0.06)
              + round_xy(0, 9.6, -9.6, -6.6, 1.9, 1.2, "belly", st=0.04), children=[head])
    tail = GP("tail", (0, 11.2, 7.6), loft_z([(7.6, 11.2, 1.35, 1.3), (9.2, 11.25, 1.3, 1.25), (10.4, 11.2, 1.1, 1.05)], "fur", k=0.04)
              + round_xy(0, 11.2, 10.4, 11.7, 0.95, 0.9, "tail_tip", st=0.04), rot=(-28, 0, 0))
    body_boxes = (loft_zf([(-8.9, 9.9, 2.8, 2.7), (-7.0, 9.85, 3.55, 3.4), (-4.4, 10.0, 3.6, 3.3), (-1.4, 10.35, 3.15, 2.75),
                          (1.6, 10.5, 3.2, 2.8), (4.6, 10.6, 3.65, 3.1), (7.0, 10.6, 3.6, 3.0), (8.8, 10.65, 2.8, 2.5)], "fur", k=0.1)
                  + round_xy(0, 9.3, -9.5, -8.4, 2.3, 2.3, "belly", st=0.04)                         # светлая грудка
                  + round4((-2.3, 6.55, -7.4), (2.3, 7.3, -1.2), "belly", st=0.04)                    # брюхо
                  + ball(-2.6, 12.45, -5.4, 1.35, "fur") + ball(2.6, 12.45, -5.4, 1.35, "fur")        # лопатки
                  + ball(-2.9, 11.3, 5.4, 1.85, "fur") + ball(2.9, 11.3, 5.4, 1.85, "fur"))           # бёдра
    body = GP("body", (0, 9.5, 0), body_boxes, children=[neck, tail])
    return [GP("root", (0, 0, 0), children=[body] + side(leg_f) + side(leg_b))]


def lynx_skin(pal, spot, belly, eye):
    # п. 4.103: светотень и пятна по телу целиком — хребет темнее, низ светлее, мелкие пятна на боках и лапах идут
    # через стыки брусков (раньше каждый брусок получал свои случайные квадраты — шерсть читалась камуфляжем)
    shade = shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((9.0 - Y) / 2.5, 0, 1) - 0.2 * np.clip((Y - 11.6) / 1.8, 0, 1)
                    - 0.16 * np.clip((4.0 - Y) / 3.0, 0, 1))
    dots = spots3d(mix(spot[0], pal[2], 0.45), period=2.6, thr=1.3, seed=31, soft=0.5, mask=lambda X, Y, Z: ((Z > -8.6) & (Y > 5.5)).astype(float))
    f = layered(fur(pal, edge=False), shade, dots)
    return Skin({
        "*": f, "fur": f, "belly": surface(belly, 2, 3), "paw": surface([mix(c, 0x000000, 0.15) for c in pal], 2, 3),
        "ruff": layered(fur([mix(c, 0xFFFFFF, 0.2) for c in pal], edge=False),
                        shade3d(lambda X, Y, Z: 1.0 - 0.22 * np.clip((9.2 - Y) / 1.8, 0, 1)),
                        spots3d(mix(spot[0], pal[1], 0.3), period=1.6, thr=1.45, seed=47, soft=0.4)),
        "muzzle": surface(belly, 2, 3),
        "nose": surface([0x281418, 0x3A2026, 0x4C2C34, 0x5E3A42, 0x704852, 0x845862], 2, 4), "fang": surface(BONE, 4, 5),
        "ear": surface([mix(c, 0x000000, 0.2) for c in pal], 2, 3), "ear_in": surface([mix(c, 0xE8B4B8, 0.35) for c in belly], 2, 3), "tuft": surface([mix(c, 0x000000, 0.45) for c in pal], 2, 3),
        "tail_tip": surface([0x08080C, 0x101018, 0x181822, 0x22222E, 0x2C2C3A, 0x383848], 2, 3),
        "eye": beast_eye(eye, 0xFFFFFF, glow=True, slit=True),
        **eye_skin(eye, pupil=0x0A0806, lash=mix(spot[0], 0x000000, 0.3), glow=True, iris_dark=0.12, iris_light=0.25),
    })


def moon_lynx():
    silver = [0x606A7C, 0x7A8496, 0x949EB0, 0xAEB6C6, 0xC6CED8, 0xDCE1EA]  # п. 4.102: была почти чёрной; п. 4.103: на ступень темнее — белой не читалась форма
    shadow = [0x3A3C4E, 0x4A4C60, 0x5C5E74, 0x70728A, 0x8486A0, 0x9A9CB6]
    # п. 4.105: глаза золотые и зелёные, как у рыси; бледно-голубые на серой морде читались пустыми «очками»
    skins = {"moon_lynx": lynx_skin(silver, [0x3A4050, 0xF4F6FA], [0x9CA4B4, 0xB4BCCA, 0xCAD0DC, 0xDCE2EA, 0xEAEEF4, 0xF6F8FC], 0xD8B044),
             "moon_lynx_shadow": lynx_skin(shadow, [0x0A0A10, 0x8A96C8], [0x4A4E60, 0x5E6276, 0x72788C, 0x8890A2, 0x9EA6B8, 0xB6BCCC], 0x9CD060)}
    entity_model("moon_lynx", [p.epart() for p in lynx_parts()], skins, 256, 256)


def wild_fauna():
    honey_bruin()
    sun_scarab()
    frost_stag()
    mist_heron()
    moon_lynx()


def fauna():
    ether_moth()
    shardback()
    storm_wisp()
    grove_keeper()
    void_ray()
    underside_fauna()
    wild_fauna()


def mobs():
    golems()
    guardian()
    beast()
    whisperer()
    tumor()
    slimes()
    maidens()
    brood_icons()
    mother_cradle()
    choir_voices()
    choir_icons()
    choir_lectern()
    weaver()
    fauna()



# ---------- Детали к моделям устройств (веха «Арт», п. 4.38: объёмнее и детальнее) ----------

def detail_textures():
    for name, pal in (("block/book_red", [0x2A0808, 0x4A1010, 0x6A1A18, 0x8A2A22, 0xA83A2E, 0xC85040]),
                      ("block/book_blue", [0x080C2A, 0x10184A, 0x1A266A, 0x2A388A, 0x3A4CA8, 0x5068C8])):
        t = Tex(seed_of(name))
        t.noise(pal, 2, 3)
        for y in range(16):
            t.put(0, y, BRASS[4])
            t.put(15, y, PARCH[4])
        for x in range(16):
            t.put(x, 0, PARCH[5])
            t.put(x, 15, PARCH[3])
        t.save(name)
    t = Tex(701)
    for y in range(16):
        for x in range(16):
            t.put(x, y, 0xF0E8D0 if (x + y) % 5 else 0xE0D4B0)
    t.save("block/candle_wax")
    t = Tex(702)
    for y in range(16):
        for x in range(16):
            t.put(x, y, 0xFFF0A0 if y < 8 else 0xF0A040)
    t.save("block/candle_flame")
    t = Tex(703)
    t.rect(0, 0, 16, 16, 0xE8E0C8)
    t.frame(0, 0, 16, 16, BRASS[4], BRASS[1])
    for i in range(8):
        a = math.pi * (0.75 + i * 0.1875)
        t.put(int(7.5 + 5 * math.cos(a)), int(7.5 + 5 * math.sin(a)), 0x3B2F20)
    for k in range(5):
        t.put(7 + k // 2, 7 - k, 0xC83A3A)
    t.save("block/gauge")



# ---------- Магические детали (п. 4.46) ----------
ARCANE_PAL = {
    "violet": [0x3A1468, 0x6A2EB0, 0x9A5CE8, 0xC49CFF, 0xEAD8FF, 0xFFFFFF],
    "cyan": [0x0E4A5A, 0x1A7A8E, 0x30AAC0, 0x66D4E4, 0xB0F0F8, 0xFFFFFF],
    "gold": [0x6A4A0E, 0xA07A1A, 0xD0A830, 0xF0CC5A, 0xFCE8A0, 0xFFFFFF],
}


def arcane_textures():
    """Искры трёх цветов (светлое ядро, тёмнее к краю) и тёмные пластины со светящейся руной."""
    for name, pal in ARCANE_PAL.items():
        t = Tex(seed_of("arcane_" + name))
        for y in range(16):
            for x in range(16):
                d = max(abs(x - 7.5), abs(y - 7.5))
                t.put(x, y, pal[5 if d < 2 else 4 if d < 4 else 3 if d < 6 else 2])
        t.save(f"block/arcane_{name}")
        t = Tex(seed_of("arcane_rune_" + name))
        t.noise([0x0C0814, 0x120C1C, 0x181024, 0x1E142C, 0x261A36, 0x2E2040], 1, 3)
        glyph = list(RUNE_GLYPHS.values())[sum(map(ord, name)) % len(RUNE_GLYPHS)]
        gh, gw = len(glyph), len(glyph[0])
        ox, oy = (16 - gw * 2) // 2, (16 - gh * 2) // 2
        for gy, row in enumerate(glyph):
            for gx, ch in enumerate(row):
                if ch == "#":
                    for dy in (0, 1):
                        for dx in (0, 1):
                            t.put(ox + gx * 2 + dx, oy + gy * 2 + dy, pal[4] if (dx + dy) % 2 == 0 else pal[3])
        t.frame(0, 0, 16, 16, pal[2], pal[1])
        t.save(f"block/arcane_rune_{name}")


def _bbox(m):
    fr = [e["from"] for e in m.elements]
    to = [e["to"] for e in m.elements]
    return (min(f[0] for f in fr), min(f[1] for f in fr), min(f[2] for f in fr),
            max(t[0] for t in to), max(t[1] for t in to), max(t[2] for t in to))


def glow_box(m, lo, hi, key, rot=None, faces=("north", "south", "east", "west", "up", "down"), full_uv=False):
    """Светящийся брусок (в игре — без затенения и полной яркости; в запечённой модели — материал с Ka)."""
    uv = {f: [0, 0, 16, 16] for f in faces} if full_uv else None
    m.box(lo, hi, key, shade=False, rot=rot, faces=faces, uv=uv)
    m.elements[-1]["neoforge_data"] = dict(GLOW)


def arcane_key(m, kind):
    key = f"arc_{kind}"
    m.data["textures"].setdefault(key, f"arcanum:block/arcane_{kind}")
    return key


FX_ANIMATED = ("crucible", "altar_pedestal", "ritual_matrix", "focus_forge", "filter_column", "research_table",
               "runic_workbench", "ether_lamp", "distiller", "aural_stand", "siphon", "suction_pump", "purity_ward",
               "absorber_totem", "essence_jar")
FX_SPOTS = {}


def _mark_fx(m, start, tag):
    for e in m.elements[start:]:
        e["_fx"] = tag


def arcane_motes(m, color="violet", n=3, above=1.5):
    """Парящие искры над моделью: маленькие светящиеся кубики над верхом её рамки, часть повёрнута на 45°."""
    start = len(m.elements)
    _arcane_motes(m, color, n, above)
    _mark_fx(m, start, "mote_" + color)
    for e in m.elements[start:]:
        m.fx.append({"kind": "mote", "sprite": f"arcanum:block/arcane_{color}", "from": e["from"], "to": e["to"],
                     "rot45": "rotation" in e})


def _arcane_motes(m, color, n, above):
    key = arcane_key(m, color)
    x0, y0, z0, x1, y1, z1 = _bbox(m)
    cx, cz = (x0 + x1) / 2, (z0 + z1) / 2
    pts = [(x0 + 1.5, z0 + 2.0), (x1 - 2.0, z0 + 4.5), (cx, z1 - 2.0), (x0 + 3.0, z1 - 3.5), (x1 - 3.0, cz)]
    for i, (x, z) in enumerate(pts[:n]):
        y = min(30.5, y1 + above + (i % 3) * 1.0)
        sz = 1.0 if i % 2 == 0 else 0.5
        rot = ("y", 45, (x + sz / 2, y + sz / 2, z + sz / 2)) if i % 2 == 0 else None
        glow_box(m, (x, y, z), (x + sz, y + sz, z + sz), key, rot=rot)


def arcane_ring(m, y, r, color="cyan", t=0.5, c=(8, 8)):
    """Парящее кольцо — квадратная рамка из четырёх светящихся брусков вокруг центра c."""
    start = len(m.elements)
    _arcane_ring(m, y, r, color, t, c)
    _mark_fx(m, start, "ring_" + color)
    m.fx.append({"kind": "ring", "sprite": f"arcanum:block/arcane_{color}", "y": y, "r": r, "t": t, "c": list(c)})


def fx_spin(m, count=1):
    """Последние count брусков модели — вращающаяся деталь (кристалл, ядро, руна): у анимированных устройств её
    рисует DeviceFx, она медленно крутится вокруг своей вертикали и покачивается (п. 4.53)."""
    for e in m.elements[-count:]:
        key = e["faces"][next(iter(e["faces"]))]["texture"].lstrip("#")
        sprite = m.data["textures"].get(key, key)
        e["_fx"] = "spin"
        m.fx.append({"kind": "spin", "sprite": sprite, "from": e["from"], "to": e["to"], "rot45": "rotation" in e,
                     "glow": e.get("shade") is False})


def _arcane_ring(m, y, r, color, t, c):
    key = arcane_key(m, color)
    lo_x, hi_x, lo_z, hi_z = c[0] - r, c[0] + r, c[1] - r, c[1] + r
    glow_box(m, (lo_x, y, lo_z), (hi_x, y + t, lo_z + t), key)
    glow_box(m, (lo_x, y, hi_z - t), (hi_x, y + t, hi_z), key)
    glow_box(m, (lo_x, y, lo_z + t), (lo_x + t, y + t, hi_z - t), key)
    glow_box(m, (hi_x - t, y, lo_z + t), (hi_x, y + t, hi_z - t), key)


def arcane_rune(m, lo, hi, color="violet"):
    """Пластина со светящейся руной (вся руна на каждой грани)."""
    glow_box(m, lo, hi, arcane_key(m, "rune_" + color), full_uv=True)

def crucible_details(m):
    # Заклёпки на поясе, носик на венце, когтистые лапы.
    for x in (2, 5.5, 10, 13.5):
        m.box((x, 6.25, -0.6), (x + 1, 7.25, -0.25), "brass")
        m.box((x, 6.25, 16.25), (x + 1, 7.25, 16.6), "brass")
    for z in (2, 13.5):
        m.box((-0.6, 6.25, z), (-0.25, 7.25, z + 1), "brass")
        m.box((16.25, 6.25, z), (16.6, 7.25, z + 1), "brass")
    m.box((6.5, 15, -1.5), (9.5, 16.5, -0.5), "brass")
    m.box((7, 15.5, -2.3), (9, 16.5, -1.5), "brass")
    for (x, z) in ((-0.6, -0.6), (14.1, -0.6), (-0.6, 14.1), (14.1, 14.1)):
        m.box((x, 0, z), (x + 2.5, 1, z + 2.5), "side", cull=("down",))
    arcane_motes(m, "violet", 3, above=1.0)


def workbench_details(m):
    # Ящик под столешницей с латунной ручкой, латунные уголки, на столе — рунный камень, долото и осколок.
    m.box((4, 9, 0.5), (12, 11, 1.5), "wood")
    m.box((7, 9.6, -0.1), (9, 10.4, 0.5), "brass")
    for (x, z) in ((-0.25, -0.25), (14, -0.25), (-0.25, 14), (14, 14)):
        m.box((x, 14.6, z), (x + 2.25, 15.3, z + 2.25), "brass", faces=SIDES + ("up",))
    m.box((3, 15, 3), (5.5, 16, 5.5), "rune")
    m.box((10, 15, 3), (13, 15.5, 3.75), "iron")
    m.box((13, 15, 3), (15, 15.75, 3.75), "leg")
    m.box((6.5, 15, 4), (7.5, 16.75, 5), "crystal", rot=("y", 45, (7, 15, 4.5)))
    arcane_key(m, "rune_cyan")
    glow_box(m, (14.5, 17.5, 7.0), (16, 19, 8.5), "arc_rune_cyan", rot=("y", 45, (15.25, 18.25, 7.75)), full_uv=True)
    arcane_motes(m, "cyan", 2, above=2.5)


def table_details(m):
    # Стопка книг, свеча со светящимся пламенем, нижняя полка со свитками.
    m.box((0.75, 14, 0.75), (5.25, 15, 4), "book_red")
    m.box((1.25, 15, 1.1), (4.75, 15.8, 3.7), "book_blue", rot=("y", -22.5, (3, 15, 2.4)))
    m.box((12.5, 14, 2), (14, 16.5, 3.5), "wax")
    flame = len(m.elements)
    m.box((12.9, 16.5, 2.4), (13.6, 17.6, 3.1), "flame", shade=False)
    m.elements[flame]["neoforge_data"] = dict(GLOW)
    m.box((1, 4, 2.5), (15, 5, 13.5), "wood")
    for z in (4, 7, 10):
        m.box((3, 5, z), (13, 6.5, z + 1.5), "parchment")
    m.box((2.5, 14, 10.5), (5, 14.5, 13), "wax")
    arcane_key(m, "cyan")
    glow_box(m, (2.75, 14.5, 10.75), (4.75, 16.5, 12.75), "arc_cyan", rot=("y", 45, (3.75, 15.5, 11.75)))
    arcane_motes(m, "cyan", 2, above=1.5)


def stand_details(m):
    for (x, z) in ((1.5, 1.5), (12.5, 1.5), (1.5, 12.5), (12.5, 12.5)):
        m.box((x, 0, z), (x + 2, 2.5, z + 2), "brass", cull=("down",))
    for (a, b) in (((5.25, 5, 7.25), (6, 10, 8.75)), ((10, 5, 7.25), (10.75, 10, 8.75)),
                   ((7.25, 5, 5.25), (8.75, 10, 6)), ((7.25, 5, 10), (8.75, 10, 10.75))):
        m.box(a, b, "brass")
    arcane_motes(m, "cyan", 3, above=0.5)


def altar_details(m):
    for (x, z) in ((4.25, 4.25), (10.75, 4.25), (4.25, 10.75), (10.75, 10.75)):
        m.box((x, 3, z), (x + 1, 10, z + 1), "top")
    for (x, z) in ((1.5, 1.5), (13, 1.5), (1.5, 13), (13, 13)):
        m.box((x, 0, z), (x + 1.5, 2.5, z + 1.5), "brass", cull=("down",))
    arcane_ring(m, 13.5, 6.5, "gold")
    arcane_motes(m, "gold", 2, above=2.0)


def matrix_details(m):
    # (п. 4.106: четыре неподвижных осколка-кубика у рожков читались случайными коробочками — убраны)
    arcane_motes(m, "violet", 4, above=1.0)


def distiller_details(m):
    m.box((6, 8.5, 0.2), (10, 12.5, 1), {"north": "gauge", "east": "brass", "west": "brass", "up": "brass", "down": "brass"},
          faces=("north", "east", "west", "up", "down"))
    m.box((13.5, 14, 13.5), (15.5, 19, 15.5), "iron")
    m.box((13.25, 18.5, 13.25), (15.75, 19.25, 15.75), "iron")
    for (x, z) in ((1, 3), (1, 12), (14.2, 3), (14.2, 12)):
        m.box((x - 0.2, 7, z), (x + 0.8, 13, z + 1), "brass")
    arcane_motes(m, "gold", 2, above=0.5)


def filter_details(m):
    for (x, z) in ((1.5, 1.5), (13.5, 1.5), (1.5, 13.5), (13.5, 13.5)):
        for y in (0.5, 14.5):
            m.box((x, y, z), (x + 1, y + 1, z + 1), "top")
    arcane_motes(m, "cyan", 2, above=1.0)


def jar_details(m):
    m.box((7, 14, 7), (9, 14.75, 9), "lid")
    m.box((4.5, 3, 13.05), (11.5, 8, 13.1), "label", faces=("south",))
    glow_box(m, (7.5, 15.4, 7.5), (8.5, 15.9, 8.5), arcane_key(m, "violet"))


def pump_details(m):
    m.box((6, 16, 6), (10, 16.8, 10), {"up": "gauge", "north": "brass", "south": "brass", "east": "brass", "west": "brass"},
          faces=("up", "north", "south", "east", "west"))
    for (x, y) in ((2.5, 2.5), (12.5, 2.5), (2.5, 12.5), (12.5, 12.5)):
        m.box((x, y, -1.9), (x + 1, y + 1, -1.5), "brass")


def forge_details(m):
    m.box((14, 10, 6), (16.5, 12.5, 10), "side")
    m.box((16.5, 10.5, 7), (18, 12, 9), "side")
    m.box((2, 4, 12.5), (7, 4.8, 13.3), "wood")
    m.box((6, 4, 11.5), (8.5, 6, 14.3), "side")
    arcane_motes(m, "gold", 3, above=0.5)


def lamp_details(m):
    m.box((7.5, 14.5, 7), (8.5, 16, 9), "iron")
    for y in (5, 7.5):
        m.box((4.5, y, 4.5), (11.5, y + 0.5, 11.5), "brass", faces=SIDES)
    arcane_motes(m, "cyan", 2, above=0.5)


def ward_details(m):
    for i, (x, z) in enumerate(((3, 7.5), (12, 7.5), (7.5, 3), (7.5, 12))):
        m.box((x, 13 + (i % 2), z), (x + 1, 15 + (i % 2), z + 1), "crystal", rot=("y", 45, (x + 0.5, 14, z + 0.5)))
    m.box((4.75, 6, 4.75), (11.25, 7, 11.25), "brass", faces=SIDES)
    arcane_ring(m, 9.0, 5.5, "cyan")
    arcane_motes(m, "cyan", 2, above=0.5)


def totem_details(m):
    for x0, x1 in ((1.25, 3), (13, 14.75)):
        m.box((x0, 7, 6.5), (x1, 12, 9.5), "wood")
        m.box((x0, 6, 7), (x1, 7, 9), "wood")
    m.box((6.5, 15, 1.5), (9.5, 16, 3), "brass")
    arcane_motes(m, "violet", 2, above=1.0)



# ---------- Часть 6: интерфейс «старая бумага + чернила», узел силы, частицы ----------
INK = 0x3B2F20
INK_SOFT = 0x6B5B45


def gui_sprite(name, t, border=None, w=None, h=None):
    """Спрайт GUI-атласа (textures/gui/sprites); border — растягивание nine-slice."""
    t.save(f"gui/sprites/{name}")
    if border:
        meta = {"gui": {"scaling": {"type": "nine_slice", "width": w or t.w, "height": h or t.h, "border": border}}}
        (RES / "textures" / "gui" / "sprites" / f"{name}.png.mcmeta").write_text(json.dumps(meta, indent=2) + "\n",
                                                                                  encoding="utf-8", newline="\n")


def paper(seed, w, h, frame=True):
    """Состаренный пергамент в полном разрешении (п. 4.42): волокна-бугорки, темнее к краям, рваная кромка; frame —
    тонкая двойная чернильная рамка с уголками-ромбами (координаты рамки — в единицах дизайна)."""
    t = Tex(seed, w, h)
    r, W, H, K = t.rnd, t.W, t.H, t.k
    hm = bumps(r, W, H, max(4, W * H // 14), 0.6 * K, 1.6 * K, 0.35, wrap=False)
    ys, xs = np.mgrid[0:H, 0:W]
    edge = np.minimum(np.minimum(xs, W - 1 - xs), np.minimum(ys, H - 1 - ys)) / K
    albedo = rnd_field(r, W, H, 0.35) - np.clip(3 - edge, 0, 3) * 0.32
    for _ in range(max(1, W * H // 900)):  # пятна старости
        cx, cy, rad = r.randrange(W), r.randrange(H), r.uniform(1.5, 3.5) * K
        albedo -= np.exp(-((xs - cx) ** 2 + (ys - cy) ** 2) / (2 * rad * rad)) * 0.6
    paint_lit(t, 0, 0, hm, albedo, PARCH, 3, 4, strength=0.8, wrap=False, relief=0.2)
    for X in range(W):  # рваная кромка
        for Y in (0, H - 1):
            t.fput(X, Y, PARCH[1] if r.random() > 0.25 else PARCH[2])
    for Y in range(H):
        for X in (0, W - 1):
            t.fput(X, Y, PARCH[1] if r.random() > 0.25 else PARCH[2])
    if frame:
        o, i2 = 3 * K, 5 * K
        for X in range(o, W - o):
            t.fput(X, o, INK)
            t.fput(X, H - 1 - o, INK)
            if i2 <= X < W - i2:
                t.fput(X, i2, INK_SOFT)
                t.fput(X, H - 1 - i2, INK_SOFT)
        for Y in range(o, H - o):
            t.fput(o, Y, INK)
            t.fput(W - 1 - o, Y, INK)
            if i2 <= Y < H - i2:
                t.fput(i2, Y, INK_SOFT)
                t.fput(W - 1 - i2, Y, INK_SOFT)
        for (cx, cy) in ((o, o), (W - 1 - o, o), (o, H - 1 - o), (W - 1 - o, H - 1 - o)):
            for dy in range(-K - 1, K + 2):
                for dx in range(-K - 1, K + 2):
                    if abs(dx) + abs(dy) <= K + 1:
                        t.fput(cx + dx, cy + dy, INK if abs(dx) + abs(dy) <= K else INK_SOFT)
    return t


def gui_art():
    gui_sprite("paper", paper(801, 64, 64), border=8)
    gui_sprite("paper_plain", paper(802, 32, 32, frame=False), border=4)
    # Слоты: углублённый тёмный пергамент в чернильной рамке.
    for name, size in (("slot", 18), ("slot_result", 26)):
        t = Tex(seed_of(name), size, size)
        t.noise([PARCH[0], PARCH[1], PARCH[1], PARCH[2], PARCH[3], PARCH[4]], 1, 2)
        t.frame(0, 0, size, size, INK, PARCH[4])
        if size > 18:
            t.frame(2, 2, size - 2, size - 2, INK_SOFT, PARCH[3])
        gui_sprite(name, t)
    # Узлы журнала: набросок (видна), чернила (доступна), золото с сургучом (изучена).
    for name, border, fill, seal in (("node_visible", 0xA89878, PARCH[2], None), ("node_available", INK, PARCH[3], None),
                                     ("node_done", BRASS[4], PARCH[4], 0xA82A22)):
        t = Tex(seed_of(name), 26, 26)
        t.noise([mix(fill, INK, 0.3), mix(fill, INK, 0.18), mix(fill, INK, 0.08), fill, mix(fill, 0xFFFFFF, 0.12), mix(fill, 0xFFFFFF, 0.25)], 2, 3)
        t.frame(0, 0, 26, 26, border, border if name != "node_done" else BRASS[2])
        t.frame(1, 1, 25, 25, mix(border, fill, 0.5), mix(border, fill, 0.5))
        if name == "node_visible":  # пунктир карандаша
            for i in range(0, 26, 2):
                for (x, y) in ((i, 0), (i, 25), (0, i), (25, i)):
                    t.put(x, y, fill)
        if seal:
            for (dx, dy) in ((0, 0), (1, 0), (0, 1), (1, 1), (-1, 0), (0, -1), (2, 1), (1, 2)):
                t.put(21 + dx, 21 + dy, seal)
            t.put(21, 21, 0xD85040)
        for (cx, cy) in ((0, 0), (25, 0), (0, 25), (25, 25)):
            t.put(cx, cy, border)
        gui_sprite(name, t)
    # Ореол доступной записи (п. 4.55): мягкое золотое свечение вокруг узла 26×26, журнал «дышит» его прозрачностью.
    t = Tex(804, 44, 44)
    W, H, K = t.W, t.H, t.k
    for Y in range(H):
        for X in range(W):
            x, y = (X + 0.5) / K - 22, (Y + 0.5) / K - 22
            d = max(abs(x), abs(y)) * 0.55 + math.hypot(x, y) * 0.45  # скруглённый квадрат — по форме узла
            a = math.exp(-((d - 13.5) / 3.2) ** 2) if d > 13.5 else math.exp(-((d - 13.5) / 1.6) ** 2)
            if a > 0.02:
                t.fput(X, Y, mix(0xC8801A, 0xF4C24A, min(1.0, a)), int(235 * min(1.0, a)))
    gui_sprite("node_halo", t)
    # Помутнение: глаз с трещинами (journal, п. 4.11).
    t = Tex(803, 9, 9)
    t.pattern(0, 0, ["..#####..",
                     ".#.....#.",
                     "#..###..#",
                     "#.#WW##.#",
                     "#..###..#",
                     ".#.....#.",
                     "..#####.."], {"#": 0x2A1A30, "W": 0xE8E0F0})
    for (x, y) in ((4, 3), (5, 4), (6, 5), (2, 6), (7, 1)):
        t.put(x, y, 0xC83AE0)
    t.put(4, 3, 0x8A2AA8)
    gui_sprite("warp_eye", t)

    # Узел силы: яркое ядро, три спиральных рукава, искры, тонкое кольцо — слои вращаются с разной скоростью.
    t = Tex(804, 32, 32, k=1)
    for y in range(32):
        for x in range(32):
            dx, dy = x - 15.5, y - 15.5
            r = math.hypot(dx, dy)
            a = math.atan2(dy, dx)
            core = max(0.0, 1 - r / 6.5) ** 1.5
            arm = max(0.0, math.cos(3 * a + r * 0.45)) ** 6 * max(0.0, 1 - r / 15.5)
            ring = max(0.0, 1 - abs(r - 12.5) / 0.8) * 0.35
            v = min(1.0, core + arm * 0.65 + ring + max(0.0, 1 - r / 15.5) * 0.12)
            c = int(v * 255)
            t.img.putpixel((x, y), (c, c, c, 255))
    for (x, y) in ((6, 9), (25, 7), (24, 24), (9, 25), (15, 3)):
        t.img.putpixel((x, y), (255, 255, 255, 255))
    t.img.save(RES / "textures" / "entity" / "aura_node.png")
    OWNED.append("entity/aura_node")

    # Частицы: искра эссенции (4 кадра), спора Скверны (4), руна (6 знаков).
    def particle(name, frames):
        for i, img in enumerate(frames):
            img.save(f"particle/{name}_{i}")
        (RES / "particles").mkdir(exist_ok=True)
        (RES / "particles" / f"{name}.json").write_text(json.dumps({"textures": [f"arcanum:{name}_{i}" for i in range(len(frames))]},
                                                                   indent=2) + "\n", encoding="utf-8", newline="\n")
    # п. 4.106: искра — круглая капля света, тает к краю и уменьшается (прежние «+» и «x» читались крестиками)
    sparks = []
    for i, rad in enumerate((2.6, 1.6, 0.8, 0.0)):
        t = Tex(810 + i, 8, 8, k=1)
        for y in range(8):
            for x in range(8):
                d = math.hypot(x - 3.5, y - 3.5)
                if d <= rad:
                    t.fput(x, y, 0xFFFFFF, 255 if d <= rad - 0.9 else 150)
        if rad == 0.0:
            t.fput(3, 3, 0xFFFFFF, 255)
        sparks.append(t)
    particle("essence", sparks)
    spores = []
    for i in range(4):
        t = Tex(820 + i, 8, 8, k=1)
        rad = (3.2, 2.8, 2.3, 1.6)[i]
        for y in range(8):
            for x in range(8):
                d = math.hypot(x - 3.5, y - 3.5)
                if d <= rad:
                    t.put(x, y, CORRUPT[4] if d < rad - 1 else CORRUPT[2])
        t.put(3, 3, 0xF0C8FF)
        t.put(4, 3, 0x1A0820)
        spores.append(t)
    particle("corruption", spores)
    runes = []
    for i, glyph in enumerate(RUNE_GLYPHS):
        t = Tex(830 + i, 8, 8, k=1)
        for y, row in enumerate(RUNE_GLYPHS[glyph]):
            for x, ch in enumerate(row):
                if ch == "#":
                    t.put(x, y, 0xFFFFFF)
        runes.append(t)
    particle("rune", runes)
    fx_particles()


def fx_particles():
    """Частицы отклика мира (п. 4.55): белые/серые спрайты, цвет даёт игра (ColorParticleOption).
    spark — 8 кадров мерцающей звезды (крест и диагональ сменяются, лучи укорачиваются к концу жизни);
    glyph — 8 знаков с мягким ореолом; ring — 4 кадра ударной волны (кольцо тоньше к концу);
    puff — 8 кадров клубка дыма/пыли (расползается и редеет)."""
    def save(name, frames):
        for i, t in enumerate(frames):
            t.save(f"particle/{name}_{i}")
        (RES / "particles" / f"{name}.json").write_text(
            json.dumps({"textures": [f"arcanum:{name}_{i}" for i in range(len(frames))]}, indent=2) + "\n", encoding="utf-8", newline="\n")

    def px(t, x, y, v, a):
        if 0 <= x < t.W and 0 <= y < t.H and a > 0:
            c = int(max(0, min(255, v)))
            old = t.img.getpixel((x, y))
            if old[3] < a:
                t.img.putpixel((x, y), (c, c, c, int(a)))

    frames = []
    for i in range(8):
        t = Tex(840 + i, 16, 16, k=1)
        arm = 7.0 - i * 0.55
        diag = i % 2 == 1
        for y in range(16):
            for x in range(16):
                dx, dy = x - 7.5, y - 7.5
                if diag:
                    dx, dy = (dx + dy) * 0.7071, (dx - dy) * 0.7071
                core = max(0.0, 1 - math.hypot(dx, dy) / 2.6)
                ray = max(0.0, 1 - abs(dy) / 0.9) * max(0.0, 1 - abs(dx) / arm) + max(0.0, 1 - abs(dx) / 0.9) * max(0.0, 1 - abs(dy) / arm)
                v = min(1.0, core * 1.2 + ray * 0.85)
                if v > 0.05:
                    px(t, x, y, 160 + 95 * v, 255 * min(1.0, v * 1.3))
        frames.append(t)
    save("spark", frames)

    frames = []
    for i, glyph in enumerate(list(RUNE_GLYPHS)[:8] * (1 if len(RUNE_GLYPHS) >= 8 else 2)):
        if len(frames) == 8:
            break
        t = Tex(850 + i, 16, 16, k=1)
        rows = RUNE_GLYPHS[glyph]
        gh, gw = len(rows), len(rows[0])
        ox, oy = (16 - gw * 2) // 2, (16 - gh * 2) // 2
        pts = [(ox + gx * 2 + dx, oy + gy * 2 + dy) for gy, row in enumerate(rows) for gx, ch in enumerate(row) if ch == "#"
               for dx in (0, 1) for dy in (0, 1)]
        for (x, y) in pts:  # ореол
            for hx in (-1, 0, 1):
                for hy in (-1, 0, 1):
                    px(t, x + hx, y + hy, 200, 90)
        for (x, y) in pts:
            px(t, x, y, 255, 255)
        frames.append(t)
    save("glyph", frames)

    frames = []
    for i in range(4):
        t = Tex(860 + i, 32, 32, k=1)
        width = 2.2 - i * 0.45
        for y in range(32):
            for x in range(32):
                d = abs(math.hypot(x - 15.5, y - 15.5) - 13.0)
                v = max(0.0, 1 - d / width)
                inner = max(0.0, 1 - math.hypot(x - 15.5, y - 15.5) / 13.0) * 0.18 * (1 - i / 4)
                a = max(v, inner)
                px(t, x, y, 150 + 105 * v, 255 * min(1.0, a * 1.2))
        frames.append(t)
    save("ring", frames)

    frames = []
    rnd = random.Random(870)
    blobs = [(rnd.uniform(-3, 3), rnd.uniform(-3, 3), rnd.uniform(2.5, 4.5)) for _ in range(6)]
    for i in range(8):
        t = Tex(870 + i, 16, 16, k=1)
        grow = 1 + i * 0.12
        fade = 1 - i / 9
        for y in range(16):
            for x in range(16):
                v = 0.0
                for (bx, by, br) in blobs:
                    d = math.hypot(x - 7.5 - bx * grow, y - 7.5 - by * grow) / (br * grow)
                    v = max(v, 1 - d)
                if v > 0:
                    shade = 140 + 90 * v
                    px(t, x, y, shade, 255 * min(1.0, v * 1.6) * fade)
        frames.append(t)
    save("puff", frames)

    # Магический круг печати (п. 4.61): внешнее кольцо с засечками, пояс из восьми рун, внутреннее кольцо, гексаграмма,
    # малый круг и точка. 4 кадра — гексаграмма и руны поворачиваются навстречу вращению самой частицы.
    frames = []
    names = list(RUNE_GLYPHS)
    for i in range(4):
        t = Tex(880 + i, 64, 64, k=1)
        C = 31.5
        for y in range(64):
            for x in range(64):
                d = math.hypot(x - C, y - C)
                v = 0.0
                for rr, w, k in ((30.2, 1.2, 1.0), (28.2, 0.55, 0.7), (20.4, 0.8, 0.95), (9.2, 0.7, 0.8)):
                    v = max(v, max(0.0, 1 - abs(d - rr) / w) * k)
                if d < 29 and d > 20.8:
                    v = max(v, 0.12)  # лёгкая дымка пояса рун
                if v > 0.04:
                    px(t, x, y, 150 + 105 * v, 255 * min(1.0, v * 1.15))
        for j in range(32):  # засечки
            a = 2 * math.pi * j / 32
            for rr in (28.9, 29.4):
                px(t, int(round(C + rr * math.cos(a))), int(round(C + rr * math.sin(a))), 235, 230)

        def line(a, b, v=245, al=235):
            n = int(max(abs(b[0] - a[0]), abs(b[1] - a[1])) * 2) + 1
            for k in range(n + 1):
                f = k / n
                px(t, int(round(a[0] + (b[0] - a[0]) * f)), int(round(a[1] + (b[1] - a[1]) * f)), v, al)
        for tri in (0, 1):
            pts = [(C + 19.6 * math.cos(math.radians(i * 7.5 + tri * 60 + 120 * k - 90)),
                    C + 19.6 * math.sin(math.radians(i * 7.5 + tri * 60 + 120 * k - 90))) for k in range(3)]
            for k in range(3):
                line(pts[k], pts[(k + 1) % 3])
        for j in range(8):
            a = 2 * math.pi * j / 8 - math.radians(i * 5)
            gx, gy = C + 24.6 * math.cos(a), C + 24.6 * math.sin(a)
            rows = RUNE_GLYPHS[names[j % len(names)]]
            for ry, row in enumerate(rows):
                for rx, ch in enumerate(row):
                    if ch == "#":
                        px(t, int(round(gx - len(row) / 2 + rx)), int(round(gy - len(rows) / 2 + ry)), 255, 255)
        for y in range(29, 35):
            for x in range(29, 35):
                if math.hypot(x - C, y - C) < 2.6:
                    px(t, x, y, 255, 255)
        frames.append(t)
    save("circle", frames)

    # п. 4.74: разряд и луч — лента, яркость спадает поперёк (v), вдоль (u) ровная; цвет даёт игра
    t = Tex(880, 16, 16, k=1)
    for y in range(16):
        a = math.exp(-((y - 7.5) / 3.4) ** 2)
        for x in range(16):
            if a > 0.03:
                px(t, x, y, 255, 255 * min(1.0, a * 1.15))
    save("bolt", [t])
    (RES / "particles" / "beam.json").write_text(json.dumps({"textures": ["arcanum:bolt_0"]}, indent=2) + "\n",
                                                  encoding="utf-8", newline="\n")

    # п. 4.76: мягкий огонёк (рисуется аддитивно, цвет даёт игра): ореол ступенями и яркое ядро; 4 кадра — мерцание
    frames = []
    for i in range(4):
        t = Tex(890 + i, 16, 16, k=1)
        core = (1.5, 1.9, 2.3, 1.7)[i]
        for y in range(16):
            for x in range(16):
                d = math.hypot(x - 7.5, y - 7.5)
                v = 1.0 if d < core else round(math.exp(-(d / 4.4) ** 2) * 6) / 6
                if v > 0.05:
                    px(t, x, y, 255, 255 * v)
        frames.append(t)
    save("glow", frames)



# ---------- Магический свет (п. 4.76): ореол, рунные круги устройств, светящиеся слои блоков ----------
# Свет рисуется аддитивно (RenderType.eyes, частица glow): яркость — в самом цвете пикселя, ступенями, как
# у ванильных огоньков; цвет даёт игра. Модели остаются кубическими (п. 4.45) — меняется свет, а не форма.

def fx_textures():
    # ореол: мягкий свет вокруг кристалла, ядра, жидкости — восемь ступеней к краю
    t = Tex(901, 32, 32, k=1)
    for y in range(32):
        for x in range(32):
            d = math.hypot(x - 15.5, y - 15.5) / 15.5
            v = max(0.0, 1 - d) ** 2.0
            v = round(v * 8) / 8
            if v > 0:
                c = int(255 * v)
                t.fput(x, y, (c << 16) | (c << 8) | c, c)
    t.save("fx/halo")
    # рябь (п. 4.106): мягкое кольцо по воде — тонкий гребень и тающий след внутрь, ступенями, как ореол
    t = Tex(903, 64, 64, k=1)
    for y in range(64):
        for x in range(64):
            d = math.hypot(x - 31.5, y - 31.5) / 31.5
            v = math.exp(-((d - 0.86) / 0.06) ** 2) + 0.35 * math.exp(-((d - 0.7) / 0.12) ** 2) * (d < 0.86)
            v = round(min(1.0, v) * 8) / 8
            if v > 0 and d < 1:
                c = int(255 * v)
                t.fput(x, y, (c << 16) | (c << 8) | c, c)
    t.save("fx/ripple")
    # рунный круг под работающим устройством: два кольца, пояс знаков, восьмиконечная звезда из двух квадратов,
    # кольцо точек-ромбов и малый круг в середине (знаки — ромбы и точки, без крестов и букв)
    t = Tex(902, 128, 128, k=1)
    C = 63.5

    def put(x, y, v):
        x, y = int(round(x)), int(round(y))
        if 0 <= x < 128 and 0 <= y < 128:
            c = int(255 * max(0.0, min(1.0, v)))
            old = t.img.getpixel((x, y))[0]
            if c > old:
                t.fput(x, y, (c << 16) | (c << 8) | c, c)
    for y in range(128):
        for x in range(128):
            d = math.hypot(x - C, y - C)
            v = 0.0
            for rr, w, k in ((62.0, 1.3, 1.0), (58.6, 0.7, 0.75), (44.0, 0.9, 0.9), (41.4, 0.55, 0.6), (17.0, 0.8, 0.85)):
                v = max(v, max(0.0, 1 - abs(d - rr) / w) * k)
            if 44.5 < d < 58.0:
                v = max(v, 0.1)  # дымка пояса знаков
            if v > 0.04:
                put(x, y, v)
    for j in range(48):  # засечки по внешнему кольцу
        a = 2 * math.pi * j / 48
        for rr in (60.0, 60.8):
            put(C + rr * math.cos(a), C + rr * math.sin(a), 0.9)

    def line(a, b, v=0.95):
        n = int(max(abs(b[0] - a[0]), abs(b[1] - a[1])) * 2) + 1
        for k in range(n + 1):
            f = k / n
            put(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, v)
    for sq in (0, 1):  # восьмиконечная звезда из двух квадратов
        pts = [(C + 41.0 * math.cos(math.radians(sq * 45 + 90 * k)), C + 41.0 * math.sin(math.radians(sq * 45 + 90 * k)))
               for k in range(4)]
        for k in range(4):
            line(pts[k], pts[(k + 1) % 4])
    for j in range(8):  # кружки на вершинах звезды
        a = math.radians(j * 45)
        cx, cy = C + 41.0 * math.cos(a), C + 41.0 * math.sin(a)
        for k in range(24):
            b = 2 * math.pi * k / 24
            put(cx + 3.2 * math.cos(b), cy + 3.2 * math.sin(b), 0.9)
    for j in range(16):  # пояс знаков: ромбы и пары точек по очереди
        a = 2 * math.pi * (j + 0.5) / 16
        gx, gy = C + 51.3 * math.cos(a), C + 51.3 * math.sin(a)
        if j % 2 == 0:
            for dx, dy in ((0, -3), (1, -2), (2, -1), (3, 0), (2, 1), (1, 2), (0, 3), (-1, 2), (-2, 1), (-3, 0), (-2, -1), (-1, -2), (0, 0)):
                put(gx + dx, gy + dy, 1.0)
        else:
            for dx, dy in ((-2, 0), (-1, 0), (2, 0), (1, 0), (0, -2), (0, 2)):
                put(gx + dx, gy + dy, 0.95)
    for j in range(12):  # малые ромбы внутри звезды
        a = 2 * math.pi * j / 12
        gx, gy = C + 25.5 * math.cos(a), C + 25.5 * math.sin(a)
        for dx, dy in ((0, -1), (1, 0), (0, 1), (-1, 0), (0, 0)):
            put(gx + dx, gy + dy, 0.85)
    t.save("fx/rune_circle")


# блок (модель): текстура, окна оттенка (градусы), мин. насыщенность и яркость, светятся ли почти белые пиксели
GLOW_BLOCKS = {
    "ether_stone": ("block/ether_stone", [(250, 320)], 0.25, 0.42, False),
    "steadfast_masonry_rune": ("block/steadfast_masonry_rune", [(250, 320)], 0.2, 0.9, True),
    "trap_rune_lit": ("block/trap_rune_lit", [(250, 320)], 0.2, 0.45, True),
    "node_stone": ("block/node_stone", [(250, 320)], 0.25, 0.45, False),
    "travel_anchor": ("block/travel_anchor", [(165, 215), (30, 62)], 0.3, 0.68, True),
    "weave_anchor_lit": ("block/weave_anchor_lit", [(30, 62)], 0.35, 0.55, True),
    "weave_node_lit": ("block/weave_node_lit", [(30, 62)], 0.35, 0.55, True),
    "star_ore": ("block/star_ore", [(30, 62)], 0.3, 0.55, True),
    "veil_leaves": ("block/veil_leaves", [(176, 200)], 0.15, 0.97, True),
    "chiseled_underside_stone": ("block/chiseled_underside_stone", [(255, 300)], 0.35, 0.75, True),
}


# ---------- Изнанка: флора и камень (п. 4.99) ----------
VEIL_BARK = [0x17142A, 0x241F40, 0x352E5A, 0x4A4276, 0x645C94, 0x8A84B8]
VEIL_WOOD = [0x2E2A52, 0x433C6E, 0x5A528A, 0x7470A6, 0x928EC0, 0xB6B2D8]
VEIL_LEAF = [0x0E2438, 0x15354F, 0x1E4A68, 0x2A6284, 0x3A7A9C, 0x5594B4]
VEIL_GLOW = [0x4AB8E8, 0x9FE6FF, 0xE6FCFF]


def _blob(t, cx, cy, rx, ry, pal, lo=1, hi=None, rim=0, light=(-0.6, -0.7)):
    """Круглое тело (шляпка, луковица, капля) с объёмом: свет сверху слева, тень снизу справа, тёмная кромка."""
    hi = len(pal) - 1 if hi is None else hi
    for y in range(int(cy - ry - 1), int(cy + ry + 2)):
        for x in range(int(cx - rx - 1), int(cx + rx + 2)):
            dx, dy = (x + 0.5 - cx) / rx, (y + 0.5 - cy) / ry
            d = dx * dx + dy * dy
            if d > 1:
                continue
            nz = math.sqrt(max(0.0, 1 - d))
            lum = 0.5 + 0.55 * (dx * light[0] + dy * light[1]) + 0.25 * nz
            k = lo + (hi - lo) * max(0.0, min(1.0, lum))
            if d > 0.78 and rim:
                k = min(k, lo)
            t.put(x, y, pal[int(round(k))])


def veil_planks(seed, pal, name):
    """Доски: четыре доски по 4 пикселя, волокно волнами, фаска сверху светлая, снизу шов, стыки досок вразбежку."""
    t = Tex(seed)
    r = t.rnd
    for b in range(4):
        y0 = b * 4
        seam = (b * 7 + 3) % 16
        phase = r.uniform(0, 6)
        for y in range(y0, y0 + 4):
            for x in range(16):
                grain = math.sin(x * 0.55 + phase + (y - y0) * 1.3) * 0.5 + math.sin(x * 1.7 + phase * 2) * 0.2
                k = 2.6 + grain * 0.7 + (r.random() - 0.5) * 0.4
                if y == y0:
                    k += 0.9  # фаска к свету
                if y == y0 + 3:
                    k = 0.6  # шов между досками
                if x == seam and y != y0 + 3:
                    k = 1.0  # стык торцов
                if x == (seam + 1) % 16 and y != y0 + 3:
                    k += 0.6
                t.put(x, y, pal[int(max(0, min(len(pal) - 1, round(k))))])
        for _ in range(2):  # тёмные сучки
            x = r.randrange(16)
            if abs(x - seam) > 1:
                t.put(x, y0 + 1, pal[1])
                t.put((x + 1) % 16, y0 + 1, pal[2])
    t.save(name)


def veil_sapling():
    t = Tex(seed_of("veilwood_sapling"))
    t.pattern(3, 1, ["...LL.LL..",
                     "..LlLLLlL.",
                     ".LlgLLLglL",
                     ".LLLLlLLL.",
                     "..dL.S.Ld.",
                     "....dSd...",
                     ".....S....",
                     "....sS....",
                     ".....Ss...",
                     ".....S....",
                     "...r.S.r..",
                     "....rSr...",
                     "...r.r.r..",
                     ], {"L": VEIL_LEAF[3], "l": VEIL_LEAF[4], "d": VEIL_LEAF[1], "g": VEIL_GLOW[1],
                         "S": VEIL_BARK[4], "s": VEIL_BARK[2], "r": VEIL_BARK[3]})
    t.put(8, 1, VEIL_GLOW[2])
    t.save("block/veilwood_sapling")


def veil_roots_tex():
    """Вуаль-корни: один живой корень (свет слева, тень справа, без насечек — иначе читается цепью) с короткими
    отростками и тонкая нить рядом; у кончика корень сужается в светящуюся каплю."""
    root = [0x221F3C, 0x3A3866, 0x5A5A96, 0x8486C2, 0xB4B8E4]
    for name, tip in (("block/veil_roots", False), ("block/veil_roots_tip", True)):
        t = Tex(seed_of(name))
        r = t.rnd
        ph = r.random() * 6
        end = 12 if tip else 16
        xs = []
        for y in range(0, end):
            x = 7.0 + math.sin(y * 2 * math.pi / 16 + ph) * 1.1  # период 16: корни из блоков стыкуются без ступенек
            xs.append(x)
            xi = int(round(x))
            thin = tip and y >= end - 3
            t.put(xi, y, root[3] if (y + int(ph)) % 7 else root[4])  # редкий блик, не тёмная насечка
            if not thin:
                t.put(xi + 1, y, root[1])
                if y < 4:
                    t.put(xi - 1, y, root[2])  # у основания корень толще
        for y0, side in ((r.randrange(3, 6), -1), (r.randrange(8, 11), 1)):  # отростки вниз-вбок
            if y0 >= end - 2:
                continue
            x0 = int(round(xs[y0])) + (2 if side > 0 else -1)
            for k in range(3):
                t.put(x0 + side * k, y0 + 1 + k, root[2] if k < 2 else root[1])
        ph2 = ph + 2.1
        for y in range(0, 9 if tip else 16):  # тонкая нить, тоже без шва
            t.put(int(round(12.0 + math.sin(y * 2 * math.pi / 16 + ph2) * 0.8)), y, root[2] if (tip and y >= 7) is False else root[1])
        if tip:
            cx = xs[-1] + 0.5
            _blob(t, cx, 13.2, 2.0, 2.3, [root[2], VEIL_GLOW[0], VEIL_GLOW[1], VEIL_GLOW[2]], lo=0, hi=3)
            t.put(int(cx) - 1, 12, VEIL_GLOW[2])
        else:
            for y in (r.randrange(5, 8), r.randrange(11, 15)):  # бусинки света на корне
                t.put(int(round(xs[y])), y, VEIL_GLOW[1])
        t.save(name)
    glow_layer("veil_roots_tip", "block/veil_roots_tip", [(180, 215)], 0.25, 0.8, True)
    glow_layer("veil_roots", "block/veil_roots", [(180, 215)], 0.25, 0.9, True)


def glimmer_grass_tex():
    """Мерцающая трава: изогнутые бирюзовые стебли разной высоты, кончики светятся."""
    pal = [0x0C2A2C, 0x15403E, 0x1F5C56, 0x2C7A70, 0x42988A]
    t = Tex(seed_of("glimmer_grass"))
    r = t.rnd
    blades = [(1.5, 8), (3.5, 12), (5.0, 7), (6.5, 14), (8.5, 10), (10.0, 13), (11.5, 8), (13.0, 11), (14.5, 7)]
    for (bx, h) in blades:
        lean = r.uniform(-0.25, 0.25)
        for i in range(h):
            y = 15 - i
            x = int(round(bx + lean * i * i / h))
            k = 1 + int(3 * i / h)
            t.put(x, y, pal[min(4, k)])
            if i < h * 0.35:
                t.put(x + 1, y, pal[max(0, k - 1)])
        tx = int(round(bx + lean * h))
        t.put(tx, 15 - h, VEIL_GLOW[1])
        t.put(tx, 16 - h, 0x5AD8C8)
        if h > 10:
            t.put(tx, 14 - h, VEIL_GLOW[2])
    t.save("block/glimmer_grass")
    glow_layer("glimmer_grass", "block/glimmer_grass", [(165, 205)], 0.2, 0.82, True)


def glowcap_tex():
    """Светоносы: три гриба-купола на бледных ножках, на шляпках светлые крапинки, снизу светящиеся пластинки."""
    cap = [0x0E2440, 0x173A62, 0x22558A, 0x3274AE, 0x4E98CC, 0x80C4E8]
    stem = [0x4E4870, 0x6E6890, 0x928CB2, 0xB8B4D2]
    t = Tex(seed_of("glowcap"))
    for (cx, top, w, h, base) in ((6.0, 3.0, 4.2, 2.6, 15), (11.5, 7.5, 2.8, 1.9, 15), (3.0, 10.5, 1.8, 1.3, 15)):
        sx = int(round(cx - 0.5))
        for y in range(int(top + h), base + 1):  # ножка
            t.put(sx, y, stem[2])
            t.put(sx + 1, y, stem[1])
            if y == base:
                t.put(sx - 1, y, stem[0])
                t.put(sx + 2, y, stem[0])
        _blob(t, cx, top + h, w, h, cap, lo=1, hi=5)
        gy = int(top + h)
        for x in range(int(cx - w + 0.6), int(cx + w)):  # пластинки снизу
            t.put(x, gy, VEIL_GLOW[1] if (x % 2 == 0) else VEIL_GLOW[0])
        for (dx, dy) in ((-0.5, -0.4), (0.4, -0.7), (-0.2, -0.1)):  # крапинки
            if w > 2:
                t.put(int(cx + dx * w), int(top + h + dy * h * 1.6), VEIL_GLOW[2])
    t.save("block/glowcap")
    glow_layer("glowcap", "block/glowcap", [(185, 215)], 0.25, 0.85, True)


def ash_thistle_tex():
    """Пепельный чертополох: тёмный стебель с колючими листьями, две колючие головки с бледным светящимся пухом."""
    stem = [0x17151C, 0x26232D, 0x3A3644, 0x544E60]
    bract = [0x2A2236, 0x443656, 0x62507A]
    fluff = [0x9C8CC0, 0xD4C8EE, 0xF6F2FF]
    t = Tex(seed_of("ash_thistle"))
    for y in range(5, 16):
        t.put(7, y, stem[2])
        t.put(8, y, stem[1])
    for y in range(8, 12):  # боковой стебель
        t.put(8 + (y - 8), 15 - y + 4, stem[2])
    for (x, y, k) in ((6, 13, 2), (5, 12, 3), (4, 12, 2), (3, 11, 2), (2, 11, 1), (4, 13, 1), (2, 12, 0),
                      (9, 13, 2), (10, 12, 3), (11, 12, 2), (12, 11, 2), (13, 11, 1), (11, 13, 1), (13, 12, 0),
                      (6, 9, 2), (5, 8, 3), (4, 8, 1), (5, 9, 1)):  # листья лодочкой, зубцы по нижнему краю
        t.put(x, y, stem[k])
    for (cx, cy, s) in ((7.5, 4.0, 1.0), (12.0, 6.0, 0.75)):
        _blob(t, cx, cy + 1.2, 2.0 * s, 1.6 * s, bract, lo=0, hi=2)
        for dx in range(-int(2 * s), int(2 * s) + 1):  # пух над головкой
            h = 2 if abs(dx) < 1.5 * s else 1
            for dy in range(h + 1):
                t.put(int(cx + dx), int(cy - dy), fluff[min(2, 2 - dy + (1 if abs(dx) < 1 else 0))] if dy < h else fluff[0])
        t.put(int(cx - 2 * s - 1), int(cy + 1), stem[3])  # колючки по бокам
        t.put(int(cx + 2 * s + 1), int(cy + 1), stem[3])
    t.save("block/ash_thistle")
    glow_layer("ash_thistle", "block/ash_thistle", [(250, 280)], 0.1, 0.9, True)


def jelly_bulb_tex():
    """Студенистая луковица: прозрачные зелёные шары на коротких ножках, внутри светится ядро, у корня — листья."""
    jelly = [0x0E2E1C, 0x1A4C2E, 0x2A6E42, 0x40965A, 0x68C07A, 0xA8E6A0]
    leaf = [0x10261A, 0x1C3E26, 0x2C5A34]
    core = [0x9CF07A, 0xD8FFB0, 0xF8FFE8]
    t = Tex(seed_of("jelly_bulb"))
    for (x, y, k) in ((4, 15, 1), (5, 14, 2), (6, 14, 2), (3, 14, 0), (10, 15, 1), (11, 14, 2), (12, 14, 1), (13, 13, 0),
                      (7, 15, 2), (8, 15, 1)):
        t.put(x, y, leaf[k])
    for y in range(11, 15):
        t.put(7, y, leaf[2])
    for y in range(12, 15):
        t.put(11, y, leaf[1])
    for (cx, cy, rr, cr) in ((7.5, 7.2, 3.6, 1.3), (11.6, 10.4, 2.1, 0.7)):
        _blob(t, cx, cy, rr, rr * 0.95, jelly, lo=1, hi=5, rim=1)
        _blob(t, cx + 0.2, cy + 0.3, max(1.0, cr + 0.6), max(1.0, cr + 0.6), core, lo=0, hi=2)
        t.put(int(cx - rr * 0.5), int(cy - rr * 0.55), 0xF0FFF0)  # блик
    t.save("block/jelly_bulb")
    glow_layer("jelly_bulb", "block/jelly_bulb", [(75, 140)], 0.2, 0.88, True)


def underside_masonry():
    """Камень Изнанки для построек: шлифованный (гладкая плита с фаской), кирпичи (крупные, неровные, с фасками),
    резной (утопленная панель со спиралью, по жёлобу — светящаяся сиреневая инкрустация)."""
    # шлифованный
    t = Tex(241)
    r, N = t.rnd, t.W
    ys, xs = np.mgrid[0:N, 0:N]
    for y in range(16):  # гладкая плита: ровный тон, лёгкий отблеск к верхнему левому углу и редкая крапинка
        for x in range(16):
            c = mix(LILAC[3], LILAC[4], max(0.0, 0.35 - (x + y) / 60))
            k = r.random()
            if k < 0.07:
                c = mix(c, LILAC[2], 0.6)
            elif k < 0.11:
                c = mix(c, LILAC[5], 0.4)
            t.put(x, y, c)
    t.frame(0, 0, 16, 16, LILAC[4], LILAC[2])  # мягкая фаска: плиты сливаются в гладкий пол
    t.save("block/polished_underside_stone")
    # кирпичи
    t = Tex(242)
    r = t.rnd
    rows = [(0, 5, [0, 7]), (5, 5, [3, 11]), (10, 6, [0, 6, 12])]
    for (y0, h, cuts) in rows:
        for (a, b) in zip(cuts, cuts[1:] + [cuts[0] + 16]):
            w = b - a
            hm = bumps(r, w, h, max(2, w * h // 10), 0.8, 1.8, 0.5, wrap=False)
            for yy in range(h):
                for xx in range(w):
                    e = min(xx, yy, w - 1 - xx, h - 1 - yy)
                    hm[yy, xx] += 0.9 if e >= 1 else 0.0  # фаска: край ниже середины
            tmp = Tex(r.randrange(1 << 30), w, h)
            paint_lit(tmp, 0, 0, hm, rnd_field(r, w, h, 0.3), LILAC, 2, 3, strength=1.3, relief=0.6, wrap=False)
            for yy in range(h):
                for xx in range(w):
                    c = tmp.fget(xx, yy)
                    if yy == h - 1 or xx == w - 1:
                        c = LILAC[0]  # шов
                    t.put((a + xx) % 16, y0 + yy, c)
    for _ in range(2):
        x, y = r.randrange(16), r.randrange(16)
        t.put(x, y, 0xD8F4FF)
    t.save("block/underside_stone_bricks")
    # резной
    t = Tex(243)
    r = t.rnd
    hm = bumps(r, 16, 16, 6, 3.0, 5.0, 0.2)
    for y in range(16):
        for x in range(16):
            e = min(x, y, 15 - x, 15 - y)
            if e == 2:
                hm[y, x] -= 0.8  # канавка вокруг панели
            elif e > 2:
                hm[y, x] -= 0.35  # панель утоплена
    drop = ["................",  # капля острием вверх, внутри — жемчужина
            "................",
            "................",
            ".......##.......",
            ".......##.......",
            "......#..#......",
            "......#..#......",
            ".....#....#.....",
            "....#......#....",
            "....#..oo..#....",
            "....#..oo..#....",
            ".....#....#.....",
            "......####......",
            "................",
            "................",
            "................"]
    groove = {(x, y) for y, row in enumerate(drop) for x, ch in enumerate(row) if ch == "#"}
    core = {(x, y) for y, row in enumerate(drop) for x, ch in enumerate(row) if ch == "o"}
    for (x, y) in groove | core:
        hm[y, x] -= 0.9
    paint_lit(t, 0, 0, hm, rnd_field(r, 16, 16, 0.2), LILAC, 2, 4, strength=1.2, relief=0.8)
    t.frame(0, 0, 16, 16, LILAC[5], LILAC[1])
    inlay = [0x7A3AC8, 0xB070F0, 0xE0B8FF]
    for (x, y) in groove:
        t.put(x, y, inlay[2] if (x < 8 and y < 9) else inlay[1])
    for (x, y) in core:
        t.put(x, y, inlay[2] if (x, y) == (7, 9) else inlay[1])
    t.save("block/chiseled_underside_stone")


def underside_flora():
    bark(251, VEIL_BARK, "block/veilwood_log", glow=0x5AAEDC, glints=VEIL_GLOW[1])
    log_top_tex(252, "block/veilwood_log_top", VEIL_WOOD, bark_pal=VEIL_BARK, core=VEIL_WOOD[1], glow=VEIL_GLOW[2])
    veil_planks(253, VEIL_WOOD, "block/veilwood_planks")
    # крупные грозди листьев (не мелкая рябь) и окна насквозь — крона не стена; три завязи-огонька, не россыпь
    # окна — одиночные просветы в тени между гроздьями (связные прорези складывались в буквы «Г» и «L»)
    t = leaves(254, VEIL_LEAF, "block/veil_leaves", holes=0.0, n=17, rmin=1.2, rmax=2.0)
    r = t.rnd
    lum = lambda c: (c >> 16) + ((c >> 8) & 255) + (c & 255)
    for (px_, py_) in _spread_points(r, 11, 4.0):  # просветы вразброс: самый тёмный пиксель возле каждой точки
        near = [((int(px_) + dx) % 16, (int(py_) + dy) % 16) for dx in (-1, 0, 1) for dy in (-1, 0, 1)]
        t.fput(*min(near, key=lambda p: lum(t.fget(*p))), 0, a=0)
    for (x, y) in _spread_points(r, 3, 6.0):
        x, y = int(x), int(y)
        t.fput(x, y, VEIL_GLOW[2])
        t.fput((x + 1) % 16, y, VEIL_GLOW[0])
        t.fput(x, (y + 1) % 16, VEIL_GLOW[0])
    t.save("block/veil_leaves")
    veil_sapling()
    veil_roots_tex()
    glimmer_grass_tex()
    glowcap_tex()
    ash_thistle_tex()
    jelly_bulb_tex()
    underside_masonry()


# ---------- Медовый лес обычного мира (п. 4.102) ----------
HONEY_BARK = [0x24160A, 0x3A240E, 0x523414, 0x6E481C, 0x8C6028, 0xAE7E3A]
HONEY_WOOD = [0x6A4216, 0x8A5A20, 0xA8742C, 0xC48E3A, 0xDCAA50, 0xF0C872]
HONEY_LEAF = [0x4E3006, 0x74480C, 0x9C6614, 0xC48A1C, 0xE4AC2C, 0xF8D058]
AMBER = [0x5A2A04, 0x8A4408, 0xB8620E, 0xDC8618, 0xF4AA32, 0xFFD27A]


def honey_flora():
    """Медовый лес (п. 4.102): кора с янтарными каплями смолы, золотые доски, золотая листва гроздьями с медовыми
    каплями, саженец, натёк янтаря, блок янтаря с застывшей мушкой, медовый колокольчик со светящимся нектаром."""
    bark(261, HONEY_BARK, "block/honeywood_log", glints=AMBER[4])
    log_top_tex(262, "block/honeywood_log_top", HONEY_WOOD, bark_pal=HONEY_BARK, core=HONEY_WOOD[1])
    veil_planks(263, HONEY_WOOD, "block/honeywood_planks")
    # крона — грозди мелких листьев, а не стена: тени между гроздьями глубже, просветов немного, разного размера и
    # вразброс (ровная сетка одиночных дырок читалась сыром/губкой, связные прорези — буквами), две капли мёда
    t = leaves(264, HONEY_LEAF, "block/honey_leaves", holes=0.0, n=26, rmin=0.9, rmax=1.5)
    r = t.rnd
    lum = lambda c: (c >> 16) + ((c >> 8) & 255) + (c & 255)
    # п. 4.102: в игре 5 просветов на блок рябили тёмными точками по всей кроне — три одиночных
    for i, (px_, py_) in enumerate(_spread_points(r, 3, 6.5)):
        near = [((int(px_) + dx) % 16, (int(py_) + dy) % 16) for dx in (-1, 0, 1) for dy in (-1, 0, 1)]
        near.sort(key=lambda p: lum(t.fget(*p)))
        for p in near[:1]:
            t.fput(*p, 0, a=0)
    for (x, y) in _spread_points(r, 2, 7.0):
        x, y = int(x), int(y)
        t.fput(x, y, AMBER[3])
        t.fput(x, (y + 1) % 16, AMBER[4])
    t.save("block/honey_leaves")
    honey_sapling()
    amber_cluster_tex()
    amber_resin_tex()
    amber_block_tex()
    flower_tex("block/honey_bell", [0x5A3A08, 0x9C6614, 0xD8A020, 0xF8D050], [0x6A4210, 0xA06A18, 0xE0B040],
               leaf=[0x3A4A10, 0x56661A, 0x748424, 0x94A436], kind="bell")
    from PIL import Image as PImage
    img = PImage.open(RES / "textures" / "block" / "honey_bell.png").convert("RGBA")
    for (x, y) in ((6, 7), (8, 7), (10, 6), (7, 8)):  # капли нектара под колокольцами
        img.putpixel((x, y), (0xFF, 0xF2, 0xC0, 255))
    img.save(RES / "textures" / "block" / "honey_bell.png")
    glow_layer("honey_bell", "block/honey_bell", [(0, 0)], 1.1, 0.95, True)


def honey_sapling():
    t = Tex(seed_of("honeywood_sapling"))
    t.pattern(3, 1, ["...LL.LL..",
                     "..LlLLLlL.",
                     ".LlaLLLalL",
                     ".LLLLlLLL.",
                     "..dL.S.Ld.",
                     "....dSd...",
                     ".....S....",
                     "....sS....",
                     ".....Ss...",
                     ".....S....",
                     "...r.S.r..",
                     "....rSr...",
                     "...r.r.r..",
                     ], {"L": HONEY_LEAF[3], "l": HONEY_LEAF[4], "d": HONEY_LEAF[1], "a": AMBER[4],
                         "S": HONEY_BARK[4], "s": HONEY_BARK[2], "r": HONEY_BARK[3]})
    t.save("block/honeywood_sapling")


def amber_cluster_tex():
    """Натёк янтаря: застывшие капли смолы, большая у основания (низ текстуры — к стволу) и две поменьше выше;
    свет сверху слева, блик, тёмная кромка снизу."""
    t = Tex(seed_of("amber_cluster"))
    for (cx, cy, rx, ry) in ((7.5, 12.0, 4.2, 3.6), (4.6, 7.6, 2.0, 2.4), (10.8, 6.4, 2.2, 2.6), (8.2, 3.2, 1.3, 1.6)):
        for y in range(16):
            for x in range(16):
                u, v = (x + 0.5 - cx) / rx, (y + 0.5 - cy) / ry
                d = u * u + v * v
                if d > 1.0:
                    continue
                k = 3.4 - u * 0.9 - v * 1.1 + (1 - d) * 0.8
                t.put(x, y, AMBER[int(max(0, min(5, round(k))))])
        t.put(int(cx - rx * 0.4), int(cy - ry * 0.45), 0xFFF0C0)
    t.save("block/amber_cluster")


def amber_resin_tex():
    """Смола натёка (п. 4.102): материал для капель модели — тёплый янтарь, светлее кверху, медленные разводы,
    пара блёсток и пузырьков; полупрозрачный по краям оттенков."""
    t = Tex(seed_of("amber_resin"))
    r, N, K = t.rnd, t.W, t.k
    hm = bumps(r, N, N, 6 * K * K, 2.5 * K, 4.5 * K, 1.0, sign=1) + rnd_field(r, N, N, 0.25)
    for y in range(N):
        for x in range(N):
            k = 2.6 + hm[y, x] * 0.9 - (y / N - 0.5) * 1.6
            t.fput(x, y, AMBER[int(max(1, min(5, round(k))))], a=228)
    for _ in range(3 * K):
        t.fput(r.randrange(N), r.randrange(N), 0xFFF0C0, a=255)
    for _ in range(2 * K):
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, mix(AMBER[5], 0xFFFFFF, 0.4), a=200)
    t.save("block/amber_resin")


def amber_block_tex():
    """Блок янтаря: полупрозрачный, с медленными разводами и пузырьками; в глубине — застывшая мушка."""
    t = Tex(seed_of("amber_block"))
    r = t.rnd
    for y in range(16):
        for x in range(16):
            w = math.sin(x * 0.45 + y * 0.25) * 0.6 + math.sin(y * 0.6 - x * 0.2 + 1.3) * 0.5
            k = 3.0 + w + (r.random() - 0.5) * 0.3
            t.put(x, y, AMBER[int(max(1, min(5, round(k))))], 205)
    for (x, y) in ((3, 4), (12, 11), (10, 3)):  # пузырьки
        t.put(x, y, 0xFFF0C8, 220)
    # мушка: тельце и крылышки
    for (x, y, c) in ((7, 8, 0x2A1404), (8, 8, 0x2A1404), (7, 9, 0x3A1E06), (6, 7, 0x8A5A20), (9, 7, 0x8A5A20)):
        t.put(x, y, c, 235)
    for x in range(16):  # кромка чуть плотнее
        t.put(x, 0, AMBER[2], 225)
        t.put(x, 15, AMBER[2], 225)
        t.put(0, x, AMBER[2], 225)
        t.put(15, x, AMBER[2], 225)
    t.save("block/amber_block")


# ---------- Новые руды и материалы (п. 4.108) ----------
LUMINITE = [0x0C2E30, 0x2A8C80, 0x5AD0B8, 0xA0F8E0, 0xF0FFF8]          # кайма, тень, середина, свет, блик
PRISM_PINK = [0x3A1A48, 0x9A5AC0, 0xD098F0, 0xF4D0FF, 0xFFF4FF]
PRISM_CYAN = [0x0E2C3E, 0x3A90B8, 0x84D4F4, 0xCCF4FF, 0xFFFFFF]
ASH_IRON = [0x141016, 0x2A2430, 0x443C48, 0x5E5462, 0x7C7280, 0xA89EAA]
ASH_NUG = [0x0C080C, 0x3A3038, 0x605460, 0x8C808A, 0xC4B8C0]
EMBER = [0x7A1E08, 0xC04A14, 0xFF8A3A, 0xFFC070]
STORM_Q = [0x18223C, 0x6078B0, 0xB0C8EC, 0xE0ECFF, 0xFFFFFF]
BLIGHT = [0x12061A, 0x2E0E38, 0x521A5E, 0x80287E, 0xB44AB0, 0xEC9AE4]


def prism_crystals(t, pal_a, pal_b, specs):
    """Кристаллы-призмы в камне: specs — (x, y, угол°, длина, полуширина) от основания; поперёк — свет слева, тень
    справа; вдоль — от pal_a у основания к pal_b у острия; кончик заострён, у основания тёмная кайма."""
    N = t.W
    for (x0, y0, ang, ln, hw) in specs:
        dx, dy = math.cos(math.radians(ang)), math.sin(math.radians(ang))
        cells = {}
        for Y in range(N):
            for X in range(N):
                ux, uy = X + 0.5 - x0, Y + 0.5 - y0
                a = ux * dx + uy * dy
                w = -ux * dy + uy * dx
                if not (0 <= a <= ln):
                    continue
                lim = hw * min(1.0, (ln - a) / (hw * 1.6) + 0.15)
                if abs(w) <= lim:
                    cells[(X, Y)] = (a / ln, w / max(lim, 0.3))
        for (X, Y), (u, v) in cells.items():
            for ddx, ddy in ((1, 0), (0, 1), (1, 1)):
                p = (X + ddx, Y + ddy)
                if p not in cells and 0 <= p[0] < N and 0 <= p[1] < N:
                    t.fput(p[0], p[1], mix(t.fget(*p), pal_a[0], 0.55))
        for (X, Y), (u, v) in cells.items():
            tone = 2 + (1 if v < -0.2 else 0) - (1 if v > 0.45 else 0) + (1 if u > 0.75 else 0)
            tone = max(1, min(4, tone))
            t.fput(X, Y, mix(pal_a[tone], pal_b[tone], min(1.0, u * 1.2)))
        tipx, tipy = x0 + dx * (ln - 0.8), y0 + dy * (ln - 0.8)
        t.fput(int(tipx), int(tipy), pal_b[4])


def facet_block_tex(seed, name, pal, n=9, pal_b=None, alpha=255, glints=3):
    """Кристаллический блок гранями (как ванильный аметист): ячейки Вороного с заворотом краёв, у каждой — свой
    наклон грани к свету; стыки темнее, верхние-левые кромки ячеек светлее; pal_b — второй оттенок по диагонали."""
    t = Tex(seed)
    r, N = t.rnd, t.W
    pts = _spread_points(r, n, 3.6 * t.k, N)
    norms = [(r.uniform(-1, 1), r.uniform(-1, 1)) for _ in pts]
    for Y in range(N):
        for X in range(N):
            ds = []
            for i, (px_, py_) in enumerate(pts):
                ddx = min(abs(X + 0.5 - px_), N - abs(X + 0.5 - px_))
                ddy = min(abs(Y + 0.5 - py_), N - abs(Y + 0.5 - py_))
                ds.append((math.hypot(ddx, ddy), i))
            ds.sort()
            (d0, i0), (d1, _) = ds[0], ds[1]
            nx, ny = norms[i0]
            k = 2.6 - nx * 0.9 - ny * 0.9 + (r.random() - 0.5) * 0.35
            if d1 - d0 < 0.9 * t.k:
                k -= 1.3
            elif d1 - d0 < 1.8 * t.k:
                k += 0.5
            tone = int(max(0, min(len(pal) - 1, round(k))))
            c = pal[tone]
            if pal_b is not None:
                px_, py_ = pts[i0]
                c = mix(c, pal_b[min(tone, len(pal_b) - 1)], max(0.0, min(1.0, (px_ + py_) / (2 * N))))
            t.fput(X, Y, c, alpha)
    for _ in range(glints * t.k):
        x, y = r.randrange(N), r.randrange(N)
        t.fput(x, y, pal[-1], 255)
    t.save(name)
    return t


def new_ores_blocks():
    """Блоки (16×16): четыре руды, блоки хранения, друза скверностекла и её материал."""
    # Люминит — мятные светящиеся самородки в сиреневом камне Изнанки
    t = underside_stone_tex(2401, "block/luminite_ore")
    ore_nuggets(t, LUMINITE, 5, (4, 7), 24011, min_d=5.0, glint=0xFFFFFF, rim_k=0.55)
    t.save("block/luminite_ore")
    # Призматит — короткие призмы, переливаются от розового к голубому
    t = underside_stone_tex(2402, "block/prismatite_ore")
    prism_crystals(t, PRISM_PINK, PRISM_CYAN, [(2.5, 13.0, -58, 7.5, 1.35), (9.0, 7.2, -24, 6.0, 1.15), (7.5, 15.5, -100, 4.2, 1.0),
                                               (12.6, 15.2, -70, 5.0, 1.05)])
    t.save("block/prismatite_ore")
    # Пепельное железо — тёмные комья с тлеющими искрами в пеплом присыпанном камне
    t = underside_stone_tex(2403, "block/ash_iron_ore")
    for Y in range(t.W):
        for X in range(t.W):
            t.fput(X, Y, mix(t.fget(X, Y), 0x2A2628, 0.45))
    cells = ore_nuggets(t, ASH_NUG, 4, (6, 9), 24031, min_d=5.2, glint=0xD8CCD0, rim_k=0.6)
    rnd = random.Random(24032)
    em = rnd.sample(sorted(cells), 4)
    for i, (x, y) in enumerate(em):
        t.fput(x, y, EMBER[2] if i % 2 else EMBER[1])
    t.save("block/ash_iron_ore")
    # Грозовой кварц — бело-голубые кристаллы в сером камне гор
    t = stone_base(2404, GREY)
    prism_crystals(t, STORM_Q, [0xFFF4C0, 0xC8D8F8, 0xE8F0FF, 0xF8FCFF, 0xFFFFFF],
                   [(3.0, 12.5, -72, 7.0, 1.3), (10.5, 14.5, -110, 6.4, 1.2), (12.0, 6.5, -40, 4.2, 1.0)])
    t.save("block/storm_quartz_ore")

    # блоки хранения
    facet_block_tex(2411, "block/luminite_block", [0x0C2E30, 0x1E6A64, 0x3AA898, 0x6EDCC4, 0xA8F8E2, 0xF0FFF8], n=8)
    facet_block_tex(2412, "block/prismatite_block", [0x3A1A48, 0x6E3A98, 0x9A5AC0, 0xC690EC, 0xEAC8FF, 0xFFF4FF], n=10,
                    pal_b=[0x0E2C3E, 0x22668A, 0x3A90B8, 0x84D4F4, 0xCCF4FF, 0xFFFFFF])
    facet_block_tex(2415, "block/blightglass_block", BLIGHT, n=9, glints=2)
    # материал друзы — светлее блока и крупными гранями: тёмные мелкие грани на тонких призмах читались прутьями
    facet_block_tex(2416, "block/blightglass", [0x2A0E34, 0x56206A, 0x8A3494, 0xB850B8, 0xE07ADA, 0xFFC0F4], n=4, glints=1)
    # грозовой кварц — крупные бледные грани с жёлтыми искрами (прожилки при укладке давали полосы)
    facet_block_tex(2414, "block/storm_quartz_block", [0x4A5A80, 0x7A8EB8, 0xA4B8DC, 0xC6D6F0, 0xE4EEFC, 0xFFFFFF], n=6, glints=0)
    t = Tex(2418)
    from PIL import Image as PImage
    t.img = PImage.open(RES / "textures" / "block" / "storm_quartz_block.png").convert("RGBA")
    for (x, y) in ((3, 11), (12, 4), (9, 13)):
        t.put(x, y, 0xFFF4A0)
    t.save("block/storm_quartz_block")
    # пепельное железо — кованый металл без рамки (рамки при укладке давали сетку): вмятины молота, бесшовно,
    # две тонкие тлеющие трещинки
    t = Tex(2413)
    r, N = t.rnd, t.W
    hm = bumps(r, N, N, 9, 1.4, 2.8, -0.9) + bumps(r, N, N, 14, 0.5, 1.0, 0.25) + rnd_field(r, N, N, 0.08)
    paint_lit(t, 0, 0, hm, rnd_field(r, N, N, 0.1), ASH_IRON, 2, 3, metal=0.5, strength=1.2)
    for (x, y, steps) in ((4, 5, ((1, 0), (1, 1), (1, 0))), (11, 11, ((1, 0), (0, 1), (1, 0)))):
        for i, (ddx, ddy) in enumerate(steps):
            t.fput(x % N, y % N, EMBER[1] if i % 2 else EMBER[2])
            x, y = x + ddx, y + ddy
    t.save("block/ash_iron_block")

    # Друза скверностекла (плоский значок предмета-блока)
    t = Tex(2417)
    for (x0, y0, ang, ln, hw) in ((8.0, 15.6, -90, 12.5, 2.0), (5.0, 15.6, -118, 8.0, 1.4), (11.2, 15.6, -64, 9.0, 1.5),
                                  (2.6, 15.8, -140, 4.5, 1.0), (13.6, 15.8, -42, 4.6, 1.0)):
        dx, dy = math.cos(math.radians(ang)), math.sin(math.radians(ang))
        for Y in range(16):
            for X in range(16):
                ux, uy = X + 0.5 - x0, Y + 0.5 - y0
                a, w = ux * dx + uy * dy, -ux * dy + uy * dx
                if 0 <= a <= ln and abs(w) <= hw * min(1.0, (ln - a) / (hw * 1.5) + 0.1):
                    tone = 3 if w < -0.3 else (2 if w < 0.5 else 1)
                    if a > ln * 0.6:
                        tone += 1
                    t.put(X, Y, BLIGHT[min(5, tone + (1 if a < 2 else 0))])
    t.save("block/blightglass_cluster")


def new_ores_icons():
    """Значки (32×32): шесть материалов."""
    # Люминит — крупный округлый кристалл с меньшим рядом, мятный, светится изнутри
    ic = Icon(seed_of("luminite"))
    lum = [0x0C2E30, 0x1E6A64, 0x3AA898, 0x6EDCC4, 0xA8F8E2, 0xF0FFF8]
    big = [(4.2, 13.4), (2.8, 9.6), (5.2, 4.4), (8.6, 2.2), (11.8, 4.8), (11.0, 10.6), (7.6, 13.8)]
    small = [(10.4, 14.2), (10.6, 11.4), (12.6, 9.0), (14.4, 10.2), (14.0, 13.4), (12.0, 14.8)]
    ic.shape(lambda x, y: (lum, None) if poly(x, y, big) else ((lum, None) if poly(x, y, small) else None))
    ic.shape(lambda x, y: (lum, 5) if circ(x, y, 7.4, 7.6, 1.3) else None)
    ic.render("item/luminite", glints=[(6, 4, 0xFFFFFF), (12, 10, 0xFFFFFF)])
    # Призматит — длинная гранёная призма наискось, острие сверху справа; перелив от розового к голубому
    ic = Icon(seed_of("prismatite"))
    pr = ramp_of(0xC8A8F0)
    S, D = (2.6, 13.6), (math.cos(math.radians(-48)), math.sin(math.radians(-48)))

    def prism(x, y):
        a, w = along((x, y), S, D)
        ln = 14.6
        if 0 <= a <= ln:
            lim = 2.3 * min(1.0, (ln - a) / 3.2 + 0.05)
            if abs(w) <= lim:
                return (pr, 4 if w < -lim * 0.35 else (2 if w > lim * 0.4 else 3))
        return None
    ic.shape(prism)
    ic.render("item/prismatite", glints=[(11, 4, 0xFFFFFF), (6, 10, 0xFFFFFF)])
    recolor_prism("item/prismatite", S, D, 14.6)
    # Необработанное пепельное железо — бугристый ком, тлеющие искры
    ic = Icon(seed_of("raw_ash_iron"))
    ash = list(ASH_IRON)
    ic.shape(lambda x, y: (ash, None) if (circ(x, y, 6.4, 9.2, 4.2) or circ(x, y, 10.2, 7.0, 3.6) or circ(x, y, 9.6, 11.6, 2.8)
                                         or circ(x, y, 4.8, 5.4, 2.0)) else None)
    em = [EMBER[1], EMBER[1], EMBER[2], EMBER[2], EMBER[3], EMBER[3]]
    ic.shape(lambda x, y: (em, None) if (circ(x, y, 6.0, 10.4, 0.8) or circ(x, y, 10.8, 6.2, 0.6) or circ(x, y, 9.4, 12.2, 0.55)) else None)
    ic.render("item/raw_ash_iron", glints=[(9, 5, 0xD8CCD0)])
    # Слиток пепельного железа — тёмный, с тлеющей жилкой
    ingot_hd("item/ash_iron_ingot", list(ASH_IRON), 0xFF8A3A)
    # Грозовой кварц — два двуглавых кристалла крест-накрест не ставим (читается «X»): веером из основания
    ic = Icon(seed_of("storm_quartz"))
    sq = [0x2A3658, 0x6078B0, 0x9AB4E4, 0xC8DAF8, 0xE8F2FF, 0xFFFFFF]

    def quartz(x, y):
        for (sx, sy, ang, ln, hw) in ((7.4, 14.6, -84, 12.6, 2.4), (5.4, 14.8, -122, 7.6, 1.6), (9.8, 14.8, -52, 8.4, 1.7)):
            dx, dy = math.cos(math.radians(ang)), math.sin(math.radians(ang))
            a, w = along((x, y), (sx, sy), (dx, dy))
            if 0 <= a <= ln:
                lim = hw * min(1.0, (ln - a) / (hw * 1.3) + 0.05)
                if abs(w) <= lim:
                    return (sq, None)
        return None
    ic.shape(quartz)
    ic.render("item/storm_quartz", glints=[(7, 4, 0xFFFFFF), (4, 9, 0xFFF4A0), (13, 8, 0xFFF4A0)])
    # Осколок скверностекла — изогнутый коготь с тёмной кромкой и розовой сердцевиной
    ic = Icon(seed_of("blightglass_shard"))
    bl = list(BLIGHT)
    core = ramp_of(0xE070D8)

    def claw(x, y):
        # дуга: центр (2.5, 2.5), радиус от 8.5 до 12 по углу; к острию сужается
        ang = math.degrees(math.atan2(y - 2.0, x - 2.0))
        d = math.hypot(x - 2.0, y - 2.0)
        if 8 <= ang <= 84:
            u = (ang - 8) / 76.0  # 0 у острия справа сверху, 1 у основания слева снизу
            r0, r1 = 9.0 - 2.0 * u, 10.4 + 3.0 * u
            if r0 <= d <= r1:
                if abs(d - (r0 + r1) / 2) < (r1 - r0) * 0.22 and u > 0.25:
                    return (core, None)
                return (bl, None)
        return None
    ic.shape(claw)
    ic.render("item/blightglass_shard", glints=[(12, 6, 0xF8C8F0)])
    # Янтарь — капля смолы, острый кончик вверху слева, тёплый блик
    ic = Icon(seed_of("amber"))
    am = list(AMBER)
    # Янтарь — округлая гранёная галька (капля читалась луковицей): светлая верхняя грань, тёплая глубина
    peb = [(2.6, 9.4), (5.0, 3.6), (10.4, 2.4), (14.0, 6.8), (12.6, 12.8), (6.8, 14.2)]
    face = [(5.6, 5.0), (10.0, 4.0), (11.4, 7.6), (7.0, 9.4)]
    low = [(7.0, 9.4), (11.4, 7.6), (13.4, 7.4), (12.2, 12.4), (7.4, 13.4)]
    ic.shape(lambda x, y: (am, None) if poly(x, y, peb) else None)
    ic.shape(lambda x, y: (am, 5) if poly(x, y, face) else ((am, 2) if poly(x, y, low) else None))
    ic.render("item/amber", glints=[(7, 5, 0xFFFFFF), (11, 11, 0xFFE8B0)])


def recolor_prism(name, S, D, ln):
    """Перелив призматита: оттенок поворачивается вдоль оси от розового (основание) к голубому (острие),
    яркость и насыщенность пикселя сохраняются — полос нет."""
    import colorsys
    from PIL import Image as PImage
    f = RES / "textures" / f"{name}.png"
    im = PImage.open(f).convert("RGBA")
    W = im.size[0]
    k = W / 16
    px = im.load()
    for Y in range(W):
        for X in range(W):
            r_, g_, b_, a_ = px[X, Y]
            if a_ == 0:
                continue
            h, s, v = colorsys.rgb_to_hsv(r_ / 255, g_ / 255, b_ / 255)
            if s < 0.08:
                continue
            a, _ = along(((X + 0.5) / k, (Y + 0.5) / k), S, D)
            u = max(0.0, min(1.0, a / ln))
            h = (0.86 - 0.33 * u) % 1.0
            rr, gg, bb = colorsys.hsv_to_rgb(h, min(1.0, s * 1.15), v)
            px[X, Y] = (int(rr * 255), int(gg * 255), int(bb * 255), a_)
    im.save(f)


def new_ores():
    """П. 4.108: все текстуры новых руд и материалов (вызывать после shift_palettes)."""
    old = SCALE
    scale(1)
    new_ores_blocks()
    scale(2)
    new_ores_icons()
    scale(1)
    for name in NEW_GLOW:
        tex, hues, smin, vmin, white = GLOW_BLOCKS[name]
        glow_layer(name, tex, hues, smin, vmin, white)
    write_glow_models(NEW_GLOW)
    scale(old)


NEW_GLOW = ("luminite_ore", "luminite_block")
GLOW_BLOCKS.update({
    "luminite_ore": ("block/luminite_ore", [(150, 190)], 0.25, 0.55, True),
    "luminite_block": ("block/luminite_block", [(150, 190)], 0.2, 0.7, True),
})


def glow_layer(name, tex, hues, smin, vmin, white):
    """Светящийся слой block/{name}_glow из текстуры tex: пиксели нужного оттенка (или почти белые), 8 кадров «дыхания»."""
    import colorsys
    from PIL import Image as PImage
    src = PImage.open(RES / "textures" / (tex + ".png")).convert("RGBA")
    W, H = src.size
    H = min(H, W)  # анимированные текстуры — первый кадр
    frames = 8
    out = PImage.new("RGBA", (W, H * frames), (0, 0, 0, 0))
    lit = 0
    for y in range(H):
        for x in range(W):
            r, g, b, a = src.getpixel((x, y))
            if a < 128:
                continue
            h, s, v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
            hue = h * 360
            keep = (s >= smin and v >= vmin and any(lo <= hue <= hi for lo, hi in hues)) or (white and v >= 0.9 and s < 0.3)
            if not keep:
                continue
            lit += 1
            for f in range(frames):
                k = 0.8 + 0.2 * math.cos(2 * math.pi * f / frames)
                out.putpixel((x, y + f * H), (int(r * k), int(g * k), int(b * k), 255))
    assert lit > 0, f"{name}: нет светящихся пикселей"
    path = RES / "textures" / "block" / f"{name}_glow.png"
    out.save(path)
    (path.parent / (path.name + ".mcmeta")).write_text(json.dumps({"animation": {"frametime": 5, "interpolate": True}}) + "\n",
                                                       encoding="utf-8", newline="\n")
    OWNED.append(f"block/{name}_glow")
    return lit


def glow_blocks():
    """Светящийся слой блока: из его текстуры берутся пиксели рун и прожилок (по оттенку), слой рисуется поверх
    в полную яркость (neoforge_data) и медленно «дышит» (8 кадров анимации) — руны светятся в темноте."""
    import colorsys
    from PIL import Image as PImage
    for name, (tex, hues, smin, vmin, white) in GLOW_BLOCKS.items():
        glow_layer(name, tex, hues, smin, vmin, white)
    write_glow_models(GLOW_BLOCKS)


def write_glow_models(names):
    faces = ("down", "up", "north", "south", "west", "east")
    for name in names:
        tex = GLOW_BLOCKS[name][0]
        o = 0.03  # слой чуть больше блока: не совпадает с гранью основы
        model = {"parent": "minecraft:block/block", "render_type": "minecraft:cutout",
                 "textures": {"particle": f"arcanum:{tex}", "all": f"arcanum:{tex}", "glow": f"arcanum:block/{name}_glow"},
                 "elements": [{"from": [0, 0, 0], "to": [16, 16, 16],
                               "faces": {d: {"uv": [0, 0, 16, 16], "texture": "#all", "cullface": d} for d in faces}},
                              {"from": [-o, -o, -o], "to": [16 + o, 16 + o, 16 + o], "shade": False, "neoforge_data": GLOW,
                               "faces": {d: {"uv": [0, 0, 16, 16], "texture": "#glow", "cullface": d} for d in faces}}]}
        (RES / "models" / "block" / f"{name}.json").write_text(json.dumps(model, indent=2) + "\n", encoding="utf-8", newline="\n")


def shift_palettes():
    """Сдвиг оттенка у всех палитр материалов (п. 4.41), у каждого списка — ровно один раз."""
    done = set()
    pals = [BRASS, IRON, WOOD, STONE, PALE, PARCH, SILVER_BARK, SILVER_WOOD, SILVER_PLANK, SILVER_LEAF, CORRUPT, CORRUPT_GRASS,
            DIRT, GREY, DEEP, LILAC, MOSS, ETHER_STEEL, VOID, STARSILVER, HANDLE, LEATHER]
    pals += [p for p, _ in GOLEM_MATERIALS.values()] + list(SHAFT_PAL.values()) + list(CAP_PAL.values())
    for p in pals:
        if id(p) not in done:
            hue_shift_pal(p)
            done.add(id(p))



# ---------- Значки 32×32 для всех предметов (п. 4.42): ядра, улучшения, сигилы, печати, находки ----------

def circ(x, y, cx, cy, r):
    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def ring_at(x, y, cx, cy, r0, r1):
    d = math.hypot(x - cx, y - cy)
    return r0 <= d <= r1


def rrect(x, y, x0, y0, x1, y1, rad):
    cx, cy = min(max(x, x0 + rad), x1 - rad), min(max(y, y0 + rad), y1 - rad)
    return x0 <= x <= x1 and y0 <= y <= y1 and (x - cx) ** 2 + (y - cy) ** 2 <= rad * rad


def poly(x, y, pts):
    inside = False
    j = len(pts) - 1
    for i in range(len(pts)):
        xi, yi = pts[i]
        xj, yj = pts[j]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi + 1e-9) + xi:
            inside = not inside
        j = i
    return inside


def capsule(x, y, a, b, r):
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy + 1e-9)))
    return math.hypot(x - ax - t * dx, y - ay - t * dy) <= r


def ramp_of(color):
    return hue_shift_pal(ramp_from(color))


SYMBOLS = {
    "hand": ["#.#.#.#", "#.#.#.#", "#######", "#######", ".#####.", "..###..", "..###.."],
    "box": [".#####.", "#.....#", "#######", "#..#..#", "#..#..#", "#..#..#", "#######"],
    "shield": ["#######", "#..#..#", "#.###.#", "#..#..#", ".#...#.", "..#.#..", "...#..."],
    "wheat": ["..#.#..", ".#.#.#.", "..###..", ".#.#.#.", "..###..", "...#...", "..###.."],
    "axe": [".###...", "####...", "######.", "###.#..", ".#..#..", "....#..", "....#.."],
    "crook": ["..###..", ".#...#.", ".#...#.", "......#", ".....#.", ".....#.", ".....#."],
    "flask": ["..###..", "...#...", "...#...", "..###..", ".#####.", "#######", ".#####."],
    "drop": ["...#...", "..###..", ".#####.", "#######", "#######", ".#####.", "..###.."],
    "star": ["...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", "##...##"],
    "eye": [".......", "..###..", ".#...#.", "#..#..#", ".#...#.", "..###..", "......."],
    "flame": ["...#...", "..##...", "..###..", ".#####.", ".##.##.", ".#####.", "..###.."],
    "clover": [".##.##.", "#######", ".#####.", "#######", ".##.##.", "...#...", "..#...."],
    "wrench": ["##...##", "###.###", ".#####.", "..###..", "..###..", "..###..", "..###.."],
    "mute": ["#..#..#", ".#.#.#.", "..###..", "#######", "..###..", ".#.#.#.", "#..#..#"],
    "feather": ["....###", "...####", "..####.", ".####..", "####...", ".#.....", "#......"],
    "bolt": ["....##.", "...##..", "..##...", ".#####.", "...##..", "..##...", ".##...."],
    "fist": [".......", ".#####.", "#######", "#######", "#######", ".#####.", "..###.."],
    "wave": [".......", ".#...#.", "#.#.#.#", "...#...", ".#...#.", "#.#.#.#", "...#..."],
    "swap": ["..#....", ".##....", "#######", ".##....", "....##.", "#######", "....##."],
    "swirl": [".####..", "#....#.", "#.##..#", "#.#.#.#", "#..##.#", ".#....#", "..####."],
    "lantern": ["..###..", "...#...", ".#####.", ".#.#.#.", ".##.##.", ".#####.", "..###.."],
    "up": ["...#...", "..###..", ".#####.", "...#...", "...#...", "..###..", ".#####."],
    "rift": ["#......", ".#.....", "..##...", "...#...", "...##..", ".....#.", "......#"],
    "hourglass": ["#######", ".#...#.", "..#.#..", "...#...", "..#.#..", ".#####.", "#######"],
    "into": ["...#...", "...#...", ".#.#.#.", "..###..", "#..#..#", "#.....#", "#######"],
    "step": ["..##...", ".####..", ".####..", "..##...", "....##.", "...####", "....##."],
    "down": [".#####.", "..###..", "...#...", "#.....#", "#..#..#", "#.....#", "#######"],
    "ask": ["..###..", ".#...#.", ".....#.", "...##..", "...#...", ".......", "...#..."],
    "zone": ["##...##", "#.....#", ".......", "...#...", ".......", "#.....#", "##...##"],
    "send": ["...#...", "..###..", ".#####.", "...#...", "#..#..#", "#.....#", "#######"],
    # стихийные печати (п. 4.68)
    "frost": ["#..#..#", ".#.#.#.", "..###..", "#######", "..###..", ".#.#.#.", "#..#..#"],
    "heart": [".##.##.", "#######", "#######", "#######", ".#####.", "..###..", "...#..."],
    "spikes": ["...#...", "...#...", "#..#..#", "#.###.#", "#.###.#", "#######", "#######"],
    "vortex": ["#######", "......#", ".####.#", ".#..#.#", ".#.##.#", ".#....#", ".######"],
    # печати п. 4.80 (без крестов и букв): серпы, волны над землёй, капля, падающая звезда, росток, грань самоцвета,
    # подъём над землёй, мост на арке
    "blades": ["..###..", ".#...#.", "#.....#", "..###..", ".#...#.", "#.....#", "......."],
    "quake": ["..###..", ".#...#.", "#.....#", "#..#..#", "#.....#", ".#...#.", "..###.."],
    "drop": ["...#...", "...#...", "..###..", ".#####.", ".#####.", ".#####.", "..###.."],
    "meteor": ["#......", ".#..#..", "..#..#.", "#..####", ".#.####", "..#####", "...###."],
    "sprout": ["##...##", "###.###", ".##.##.", "...#...", "...#...", "..###..", ".#####."],
    "gem": [".#####.", "#.#.#.#", "#######", ".#...#.", "..#.#..", "...#...", "......."],
    "rise": ["...#...", "..#.#..", ".#...#.", "...#...", "..#.#..", ".#...#.", "#######"],
    "bridge": [".......", "#######", "#.#.#.#", "#######", "##...##", "#.....#", "#.....#"],
}


def symbol(ic, name, pal, x0=4.5, y0=4.5, tone=None):
    """Знак 7×7 из SYMBOLS поверх значка (в единицах дизайна; при 32×32 — 14×14 со скруглёнными углами)."""
    ic.ascii(SYMBOLS[name], {"#": (pal, tone)}, int(x0), int(y0))


GOLD = [0x4A3008, 0x8A5C10, 0xC08A18, 0xE8B828, 0xF8D860, 0xFFF4B0]
SILVERY = [0x2A2E38, 0x5A6272, 0x8E98AA, 0xBCC6D4, 0xE2E8F0, 0xFFFFFF]


def core_icon(name, color, sym):
    """Ядро: латунное кольцо со стеклянной сферой цвета роли и знаком внутри, блик на стекле."""
    ic = Icon(seed_of(name))
    orb = ramp_of(color)
    ic.shape(lambda x, y: (BRASS, None) if ring_at(x, y, 8, 8, 5.6, 7.4) else (orb, None) if circ(x, y, 8, 8, 5.6) else None)
    for a in range(0, 360, 90):
        cx, cy = 8 + 6.5 * math.cos(math.radians(a + 45)), 8 + 6.5 * math.sin(math.radians(a + 45))
        ic.shape(lambda x, y, cx=cx, cy=cy: (BRASS, 5) if circ(x, y, cx, cy, 0.7) else None)
    if sym:
        symbol(ic, sym, [mix(0x000000, color, 0.35)] * 6, 4.5, 4.5, 0)
    ic.render(f"item/{name}", glints=[(5, 4, 0xFFFFFF), (6, 4, 0xFFFFFF)])


def medallion_icon(name, color, sym):
    """Улучшение голема: латунный медальон с зубчатым краем и эмалевой серединой, знак в эмали."""
    ic = Icon(seed_of(name))
    enamel = ramp_of(color)

    def fn(x, y):
        a = math.atan2(y - 8, x - 8)
        edge = 7.2 + 0.5 * (1 if math.cos(a * 8) > 0 else -1)
        d = math.hypot(x - 8, y - 8)
        if d <= 5.2:
            return (enamel, None)
        if d <= edge:
            return (GOLD, None)
        return None
    ic.shape(fn)
    symbol(ic, sym, [0xFFF4D0] * 6, 4.5, 4.5, 0)
    ic.render(f"item/{name}")


# Сургуч ступени печати (п. 4.68): медь — Ученика, серебро — Адепта, золото — Мастера.
SIGIL_SEALS = {1: [0x2A1208, 0x5A2A14, 0x8A4424, 0xB86438, 0xD88A58, 0xF0B888], 2: SILVERY, 3: GOLD}


def sigil_icon(name, color, sym, tier=1):
    """Сигил: пергаментная карточка с загнутым уголком и чернильным кругом с рисками. Руна (п. 4.68) — цветная, с тёмной
    каймой, светлой гранью сверху слева и тёплым ореолом на пергаменте; в нижнем углу — сургучная печать ступени с
    оттиском: кольцо и столько точек, какова ступень."""
    ic = Icon(seed_of(name))
    ink = ramp_of(color)
    inkpal = [INK] * 6

    def fn(x, y):
        if poly(x, y, [(2.5, 1.5), (11.5, 1.5), (13.5, 3.5), (13.5, 14.5), (2.5, 14.5)]):
            if y < 3.5 and x - 11.5 > y - 1.5:
                return None
            if ring_at(x, y, 8, 8, 5.0, 5.6):
                return (inkpal, 0)
            if (abs(x - 8) < 0.5 and (1.9 < y < 2.4 or 13.6 < y < 14.1)):  # риски сверху и снизу
                return (inkpal, 0)
            return (PARCH, None)
        return None
    ic.shape(fn)
    ic.shape(lambda x, y: (PARCH, 2) if poly(x, y, [(11.5, 1.5), (13.5, 3.5), (11.5, 3.5)]) else None)
    symbol(ic, sym, ink, 4.5, 4.5, 3)
    K = ic.k
    glyph = {p for p, (mat, _) in ic.cells.items() if mat is ink}
    for (X, Y) in glyph:  # объём руны: светлая грань сверху слева, тень снизу справа
        lit = (X - 1, Y) not in glyph or (X, Y - 1) not in glyph
        dark = (X + 1, Y) not in glyph or (X, Y + 1) not in glyph
        ic.fset(X, Y, ink, 4 if lit and not dark else 2 if dark and not lit else 3)
    tint = [mix(p, color, 0.16) for p in PARCH]
    near = set()
    for (X, Y) in glyph:
        for dy in range(-K - 1, K + 2):
            for dx in range(-K - 1, K + 2):
                if dx * dx + dy * dy <= (K + 1) ** 2:
                    near.add((X + dx, Y + dy))
    for p in near - glyph:
        if p in ic.cells and ic.cells[p][0] is PARCH:
            ic.fset(*p, tint, 4)
    for (X, Y) in glyph:  # кайма — тёмный тон той же краски
        for (dx, dy) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            n = (X + dx, Y + dy)
            if n not in glyph and n in ic.cells and ic.cells[n][0] is not inkpal:
                ic.fset(*n, ink, 1)
    seal = SIGIL_SEALS[tier]
    cx, cy = 12.6, 13.2
    ic.shape(lambda x, y: (seal, None) if circ(x, y, cx, cy, 1.9) else None)
    ic.shape(lambda x, y: (seal, 1) if ring_at(x, y, cx, cy, 1.05, 1.4) else None)
    for (dx, dy) in {1: ((0, 0),), 2: ((-0.5, 0), (0.5, 0)), 3: ((-0.5, 0.35), (0.5, 0.35), (0, -0.45))}[tier]:
        ic.fset(int((cx + dx) * K), int((cy + dy) * K), seal, 5)
    ic.render(f"item/{name}")


def seal_icon(name, color, sym):
    """Печать голема: сургучный диск с выпуклым ободом и знаком канала."""
    ic = Icon(seed_of(name))
    wax = ramp_of(color)
    ic.shape(lambda x, y: (wax, None) if circ(x, y, 8, 8.5, 6.8) and math.hypot((x - 8) * 1.0, (y - 8.5) * 1.15) <= 6.8 else None)
    symbol(ic, sym, [mix(0x000000, color, 0.4)] * 6, 4.5, 5, 0)
    ic.render(f"item/{name}")


def misc_icons():
    # Ядра големов и посоха.
    for name, color, sym in (("collector_core", 0x5AA0E0, "hand"), ("porter_core", 0xC8A060, "box"), ("guard_core", 0xD84A3A, "shield"),
                             ("harvester_core", 0x9AC840, "wheat"), ("lumberjack_core", 0x8A6438, "axe"),
                             ("shepherd_core", 0xE8E0C8, "crook"), ("alchemist_core", 0xB060E8, "flask"),
                             ("cleaner_core", 0x60D0C8, "drop"), ("empty_core", 0x9A9AA8, None), ("node_core", 0xF0E8FF, "star"),
                             ("corruption_core", 0x8A2A9A, "eye"), ("balanced_core", 0xE8C060, "swirl")):
        core_icon(name, color, sym)
    for name, color, sym in (("golem_upgrade_fire_resistance", 0xE8572A, "flame"), ("golem_upgrade_luck", 0x3EA83A, "clover"),
                             ("golem_upgrade_self_repair", 0x8090A0, "wrench"), ("golem_upgrade_silence", 0x404048, "mute"),
                             ("golem_upgrade_silk_touch", 0xE0D0C0, "feather"), ("golem_upgrade_speed", 0x3A8FD8, "bolt"),
                             ("golem_upgrade_strength", 0xC83A3A, "fist"), ("golem_upgrade_swimming", 0x2A6AC8, "wave"),
                             ("golem_upgrade_vision", 0x60D0B0, "eye")):
        medallion_icon(name, color, sym)
    for name, color, sym, tier in (("sigil_chain_lightning", 0x7FB0FF, "bolt", 3), ("sigil_exchange", 0xC8A030, "swap", 2),
                                   ("sigil_gust", 0x9AC8D8, "swirl", 1), ("sigil_lantern", 0xF0C040, "lantern", 1), ("sigil_raise", 0x8A7A5A, "up", 3),
                                   ("sigil_rift", 0x6A3AC8, "rift", 1), ("sigil_spark", 0xE8572A, "star", 1), ("sigil_stasis", 0x60B0E8, "hourglass", 2),
                                   ("sigil_transfer", 0x9A6CE0, "into", 3), ("sigil_ward", 0x4A7AC8, "shield", 2), ("sigil_wind_step", 0xA8E0C8, "step", 2),
                                   ("sigil_frost_lance", 0x6AC8F0, "frost", 2), ("sigil_mend", 0x4ABF5A, "heart", 2),
                                   ("sigil_stone_spikes", 0xA07848, "spikes", 2), ("sigil_vortex", 0x8A4AD0, "vortex", 3),
                                   # п. 4.80
                                   ("sigil_wind_blades", 0x8AD8C0, "blades", 2), ("sigil_quake", 0xB08850, "quake", 2),
                                   ("sigil_drain", 0xC02840, "drop", 2), ("sigil_meteor", 0xF07020, "meteor", 3),
                                   ("sigil_growth", 0x5AC040, "sprout", 1), ("sigil_ore_sense", 0xE0B040, "gem", 2),
                                   ("sigil_levitate", 0xA8B8F0, "rise", 2), ("sigil_ether_bridge", 0x40C8E8, "bridge", 2)):
        sigil_icon(name, color, sym, tier)
    for name, color, sym in (("golem_seal_receive", 0x3A8FD8, "down"), ("golem_seal_request", 0xE8C030, "ask"),
                             ("golem_seal_send", 0xE8572A, "send"), ("golem_seal_zone", 0x6AC84A, "zone")):
        seal_icon(name, color, sym)

    # Амулеты, кольцо, корона.
    for name, gem in (("reserve_amulet", 0x3A8FD8), ("silent_amulet", 0x6A6A78)):
        ic = Icon(seed_of(name))
        gem_pal = ramp_of(gem)
        ic.shape(lambda x, y: (GOLD, None) if ring_at(x, y, 8, 5.5, 4.6, 5.4) and y < 6.5 else None)
        ic.shape(lambda x, y: (GOLD, None) if poly(x, y, [(5, 7.5), (11, 7.5), (8, 14.5)]) else None)
        ic.shape(lambda x, y, g=gem_pal: (g, None) if poly(x, y, [(6.2, 8.4), (9.8, 8.4), (8, 12.6)]) else None)
        ic.render(f"item/{name}", glints=[(7, 9, 0xFFFFFF)])
    ic = Icon(seed_of("step_ring"))
    ic.shape(lambda x, y: (GOLD, None) if ring_at(x, y, 8, 9.5, 3.4, 5.0) else None)
    ic.shape(lambda x, y: (ramp_of(0x3EA83A), None) if circ(x, y, 8, 4.4, 2.0) else None)
    ic.render("item/step_ring", glints=[(7, 3, 0xFFFFFF)])
    ic = Icon(seed_of("crown_of_silence"))
    crown = [(2, 13), (2, 6), (5, 9), (8, 3.5), (11, 9), (14, 6), (14, 13)]
    ic.shape(lambda x, y: (SILVERY, None) if poly(x, y, crown) else None)
    for (cx, cy) in ((8, 10.5), (4.5, 11), (11.5, 11)):
        ic.shape(lambda x, y, cx=cx, cy=cy: (ramp_of(0x2A2A3A), None) if circ(x, y, cx, cy, 1.1) else None)
    ic.render("item/crown_of_silence")

    # Ключ Изнанки и Сердце Порога.
    ic = Icon(seed_of("underside_key"))
    keyp = ramp_of(0x9A6CE0)
    ic.shape(lambda x, y: (keyp, None) if ring_at(x, y, 5, 5, 1.6, 3.4) or capsule(x, y, (7.2, 7.2), (13.5, 13.5), 0.95)
             or capsule(x, y, (11, 11), (12.8, 9.2), 0.8) or capsule(x, y, (12.6, 12.6), (14.2, 11), 0.8) else None)
    ic.shape(lambda x, y: (ramp_of(0x7FE0FF), None) if circ(x, y, 5, 5, 1.2) else None)
    ic.render("item/underside_key")
    ic = Icon(seed_of("threshold_heart"))
    heart = ramp_of(0xC84AE0)
    ic.shape(lambda x, y: (heart, None) if (circ(x, y, 5.5, 6, 3.3) or circ(x, y, 10.5, 6, 3.3)
                                            or poly(x, y, [(2.3, 7), (13.7, 7), (8, 14.2)])) else None)
    ic.render("item/threshold_heart", glints=[(5, 4, 0xFFFFFF), (4, 5, 0xF8E0FF)])
    ic = Icon(seed_of("star_fragment"))
    starp = ramp_of(0xF8E070)
    pts = [(8 + (6.8 if i % 2 == 0 else 2.6) * math.cos(math.radians(-90 + i * 36)),
            8 + (6.8 if i % 2 == 0 else 2.6) * math.sin(math.radians(-90 + i * 36))) for i in range(10)]
    ic.shape(lambda x, y: (starp, None) if poly(x, y, pts) else None)
    ic.render("item/star_fragment", glints=[(8, 5, 0xFFFFFF)])

    # Бумаги: свиток, запретный свиток, звёздная карта, карта видений, обрывки, пергамент.
    def scroll(name, paper, seal, mark=None):
        ic = Icon(seed_of(name))
        ic.shape(lambda x, y: (paper, None) if rrect(x, y, 3, 3.5, 13, 12.5, 0.8) else None)
        ic.shape(lambda x, y: (paper, 1) if capsule(x, y, (2.5, 3.5), (13.5, 3.5), 1.4) or capsule(x, y, (2.5, 12.5), (13.5, 12.5), 1.4) else None)
        if mark:
            mark(ic)
        if seal:
            ic.shape(lambda x, y: (ramp_of(seal), None) if circ(x, y, 8, 12.6, 1.9) else None)
        return ic
    def lines(ic):
        for row in (5.5, 7.5, 9.5):
            ic.shape(lambda x, y, row=row: ([INK_SOFT] * 6, 0) if 4.5 <= x <= 11.5 and abs(y - row) < 0.22 else None)
    ic = scroll("forbidden_scroll", ramp_of(0x6A5A70), 0x9A2AB0, lambda ic: symbol(ic, "eye", [0xC860F0] * 6, 4.5, 3.5, 0))
    ic.render("item/forbidden_scroll")
    ic = scroll("star_chart", ramp_of(0x1A2A5A), None)
    for (sx, sy) in ((5, 6), (9, 5), (11, 9), (6, 10), (8, 8)):
        ic.set(sx, sy, [0xF8F0C0] * 6, 0)
    ic.render("item/star_chart", glints=[(9, 5, 0xFFFFFF)])
    ic = scroll("vision_map", PARCH, None, lambda ic: symbol(ic, "eye", ramp_of(0x3A8FD8), 4.5, 4.5, 3))
    ic.render("item/vision_map")
    ic = Icon(seed_of("journal_scraps"))
    for (x0, y0, x1, y1) in ((2, 3, 9, 10), (7, 6, 14, 13), (4, 8, 10, 14)):
        ic.shape(lambda x, y, b=(x0, y0, x1, y1): (PARCH, None) if (b[0] <= x <= b[2] and b[1] <= y <= b[3]
                                                                    and (x + y * 1.7) % 3.1 > 0.25) else None)
    ic.render("item/journal_scraps")
    ic = Icon(seed_of("parchment"))
    ic.shape(lambda x, y: (PARCH, None) if poly(x, y, [(3, 2), (12, 2), (13.5, 4), (13, 14), (3.5, 14), (2.5, 12)]) else None)
    lines(ic)
    ic.render("item/parchment")

    # Перо, посох голема, нить мироздания, мешок, удобрение, шлак, зелье, батарея, кристалл эссенции.
    ic = Icon(seed_of("quill"))
    white = [0x8A8A94, 0xB4B4BE, 0xD4D4DC, 0xE8E8EE, 0xF6F6FA, 0xFFFFFF]
    ic.shape(lambda x, y: ([0x2A2A30] * 6, 0) if capsule(x, y, (2.5, 13.5), (5, 11), 0.5) else None)
    ic.shape(lambda x, y: (white, None) if poly(x, y, [(4.5, 11.5), (6, 8), (10, 4), (14, 1.5), (12, 6), (8.5, 10)]) else None)
    ic.render("item/quill")
    ic = Icon(seed_of("golem_staff"))
    ic.shape(lambda x, y: (HANDLE, None) if capsule(x, y, (2.5, 13.5), (10, 6), 0.75) else None)
    ic.shape(lambda x, y: (GOLD, None) if ring_at(x, y, 11.5, 4.5, 1.6, 3.2) else None)
    ic.shape(lambda x, y: (ramp_of(0x3A8FD8), None) if circ(x, y, 11.5, 4.5, 1.6) else None)
    ic.render("item/golem_staff")
    ic = Icon(seed_of("world_thread"))
    ic.shape(lambda x, y: (GOLD, None) if rrect(x, y, 4, 4, 12, 12, 1.5) else None)
    for row in range(5, 12, 2):
        ic.shape(lambda x, y, row=row: (GOLD, 5) if 4.3 <= x <= 11.7 and abs(y - row) < 0.4 else None)
    ic.shape(lambda x, y: (HANDLE, None) if (rrect(x, y, 3, 2.5, 13, 4, 0.5) or rrect(x, y, 3, 12, 13, 13.5, 0.5)) else None)
    ic.render("item/world_thread", glints=[(6, 6, 0xFFFFFF)])
    ic = Icon(seed_of("bottomless_bag"))
    bag = ramp_of(0x5A2A8A)
    ic.shape(lambda x, y: (bag, None) if (circ(x, y, 8, 9.5, 5.3) or poly(x, y, [(6, 2.5), (10, 2.5), (11, 6), (5, 6)])) else None)
    ic.shape(lambda x, y: (GOLD, None) if 5 <= x <= 11 and 4.6 <= y <= 5.6 else None)
    for (sx, sy) in ((6, 9), (10, 11), (8, 12)):
        ic.set(sx, sy, [0xF0E0FF] * 6, 0)
    ic.render("item/bottomless_bag")
    ic = Icon(seed_of("alchemical_fertilizer"))
    sack = [0x5A4426, 0x7A5E36, 0x9A7A4A, 0xB8986A, 0xD0B48A, 0xE6CEA8]
    hue_shift_pal(sack)
    ic.shape(lambda x, y: (sack, None) if (rrect(x, y, 3.5, 6, 12.5, 14.5, 2.5) or poly(x, y, [(5.5, 4.5), (10.5, 4.5), (11.5, 7), (4.5, 7)])) else None)
    ic.shape(lambda x, y: (ramp_of(0x3EA83A), None) if (capsule(x, y, (8, 4.5), (8, 1.5), 0.5) or circ(x, y, 6.5, 2, 1.3) or circ(x, y, 9.5, 1.8, 1.3)) else None)
    ic.render("item/alchemical_fertilizer")
    ic = Icon(seed_of("corruption_slag"))
    ic.shape(lambda x, y: (CORRUPT, None) if (circ(x, y, 7, 9, 4.6) or circ(x, y, 10.5, 8, 3.2) or circ(x, y, 6, 6, 2.6)) else None)
    ic.render("item/corruption_slag", glints=[(6, 7, 0xE080FF), (10, 9, 0xE080FF)])
    ic = Icon(seed_of("clear_mind_draught"))
    potion = ramp_of(0x9AD8F0)
    ic.shape(lambda x, y: ([0x6A4A30] * 6, None) if rrect(x, y, 6.5, 1.5, 9.5, 4, 0.5) else None)
    ic.shape(lambda x, y: (ramp_of(0xC8E4EE), None) if (rrect(x, y, 6.8, 3.5, 9.2, 6.5, 0.4) or circ(x, y, 8, 10, 4.6)) and not (circ(x, y, 8, 10, 3.6) and y > 8) else None)
    ic.shape(lambda x, y: (potion, None) if circ(x, y, 8, 10, 3.6) and y > 8 else None)
    ic.render("item/clear_mind_draught", glints=[(6, 8, 0xFFFFFF)])
    ic = Icon(seed_of("ether_battery"))
    ic.shape(lambda x, y: (GOLD, None) if (rrect(x, y, 5, 1.5, 11, 3.5, 0.6) or rrect(x, y, 5, 12.5, 11, 14.5, 0.6)) else None)
    ic.shape(lambda x, y: (ramp_of(0x7FE0FF), None) if rrect(x, y, 5.5, 3.5, 10.5, 12.5, 1.0) else None)
    ic.shape(lambda x, y: (ramp_of(0x3A6A9A), None) if 7 <= x <= 9 and 5 <= y <= 11 else None)
    ic.render("item/ether_battery", glints=[(6, 5, 0xFFFFFF)])
    crystal_icon()


def seal_textures():
    """Печать на блоке (32×32): каменная плита с выпуклым ободом; знаки каналов — белые с тёмной кромкой (их красит
    цвет канала через tintindex). Поясок фильтр-трубки — светлый металл под окраску."""
    t = Tex(901)
    N, K = t.W, t.k
    ys, xs = np.mgrid[0:N, 0:N]
    d = np.hypot(xs - (N - 1) / 2, ys - (N - 1) / 2) / K
    hm = np.where(d < 5.6, 0.2, np.where(d < 6.6, 1.0 - abs(d - 6.1) * 1.5, -0.5)) + bumps(t.rnd, N, N, 30, K * 0.6, K * 1.2, 0.2)
    paint_lit(t, 0, 0, hm, rnd_field(t.rnd, N, N, 0.25), PALE, 2, 3, strength=1.6, relief=0.6)
    t.save("block/golem_seal_plate")
    for name, sym in (("receive", "down"), ("request", "ask"), ("send", "send"), ("zone", "zone")):
        t = Tex(902 + len(name))
        t.pattern(4, 4, SYMBOLS[sym], {"#": 0xFFFFFF})
        rows = SYMBOLS[sym]
        on = {(4 + x, 4 + y) for y, r in enumerate(rows) for x, ch in enumerate(r) if ch == "#"}
        for (x, y) in on:
            for (dx, dy) in ((1, 0), (0, 1), (1, 1)):
                if (x + dx, y + dy) not in on:
                    t.put(x + dx, y + dy, 0x505050)
        t.save(f"block/golem_seal_rune_{name}")
    t = Tex(906)
    t.noise([0x8A8A8A, 0xA8A8A8, 0xC4C4C4, 0xDCDCDC, 0xEEEEEE, 0xFFFFFF], 3, 4)
    t.frame(0, 0, 16, 16, 0xFFFFFF, 0x9A9A9A)
    t.save("block/filter_tube_band")



def underside_models():
    """Устройства Изнанки круглее (п. 4.42): гранёное Сердце лабиринта на круглом основании с латунным ободом,
    пьедестал замка с круглыми основанием, колонной и плитой."""
    for state in ("dormant", "awake", "passed"):
        m = Model({"particle": f"arcanum:block/labyrinth_heart_{state}", "core": f"arcanum:block/labyrinth_heart_{state}",
                   "base": "arcanum:block/steadfast_masonry_rune", "brass": "arcanum:block/crucible_brass"}, render_type="minecraft:cutout")
        m.box((1, 0, 1), (15, 2, 15), "base", cull=("down", "north", "south", "east", "west"))
        round_prism(m, 8, 8, 6, 2, 3, "base")
        m.box((4.5, 3, 4.5), (11.5, 12, 11.5), "core")
        m.box((4.8, 3.5, 4.8), (11.2, 11.5, 11.2), "core", rot=("y", 45, (8, 8, 8)))
        m.box((6, 12, 6), (10, 14.5, 10), "core", rot=("y", 45, (8, 8, 8)))
        m.box((7, 14.5, 7), (9, 15.5, 9), "core", rot=("y", 45, (8, 8, 8)))
        for (a, b) in (((2, 7.5, 2), (14, 8.5, 2.8)), ((2, 7.5, 13.2), (14, 8.5, 14)),
                       ((2, 7.5, 2.8), (2.8, 8.5, 13.2)), ((13.2, 7.5, 2.8), (14, 8.5, 13.2))):
            m.box(a, b, "brass")
        for (x, z) in ((2, 2), (13, 2), (2, 13), (13, 13)):
            m.box((x, 3, z), (x + 1, 8, z + 1), "brass", faces=SIDES)
        if state == "awake":
            arcane_ring(m, 9.0, 6.0, "violet")
        arcane_motes(m, "violet" if state != "passed" else "gold", 2, above=0.5)
        m.write(f"labyrinth_heart_{state}")
    m = Model({"particle": "arcanum:block/lock_pedestal_top", "top": "arcanum:block/lock_pedestal_top",
               "side": "arcanum:block/steadfast_masonry", "brass": "arcanum:block/crucible_brass"})
    round_prism(m, 8, 8, 6.2, 0, 3, {f: "side" for f in SIDES} | {"up": "side", "down": "side"}, cull=("down",))
    round_prism(m, 8, 8, 3.8, 3, 12, "side", faces=SIDES)
    round_prism(m, 8, 8, 4.1, 6.5, 7.5, "brass", faces=SIDES)
    round_prism(m, 8, 8, 5.2, 12, 14, {f: "side" for f in SIDES} | {"up": "top", "down": "side"})
    arcane_motes(m, "violet", 2, above=1.0)
    m.write("lock_pedestal")



def devices_more():
    """Насос-цилиндр, зеркало Изнанки в латунной раме (п. 4.42)."""
    # --- Насос: смотрит на север (раструб), сзади фланец; цилиндр вдоль оси z со ступенчатым сечением.
    t = iron(118, 2, 3)
    for x in range(1, 16, 3):
        t.rivet(x, 2, IRON)
        t.rivet(x, 12, IRON)
    t.save("block/pump_body")
    m = Model({"particle": "arcanum:block/suction_pump_side", "front": "arcanum:block/suction_pump_front",
               "back": "arcanum:block/suction_pump_back", "side": "arcanum:block/pump_body",
               "brass": "arcanum:block/crucible_brass", "gauge": "arcanum:block/gauge"})
    def cyl(z0, z1, r, tex, faces=SIDES + ("up", "down")):
        for a, b in ((r, r * 0.55), (r * 0.85, r * 0.85), (r * 0.55, r)):
            m.box((8 - a, 8 - b, z0), (8 + a, 8 + b, z1), tex, faces=faces)
    cyl(1.5, 14.5, 6.6, "side", faces=("up", "down", "east", "west"))
    for z0 in (4, 10):
        cyl(z0, z0 + 1, 6.9, "brass", faces=("up", "down", "east", "west"))
    cyl(0, 1.5, 7.6, {f: ("front" if f == "north" else "brass") for f in SIDES + ("up", "down")})
    cyl(14.5, 16, 7.0, {f: ("back" if f == "south" else "brass") for f in SIDES + ("up", "down")})
    m.box((6, 14.4, 6), (10, 15.4, 10), {f: ("gauge" if f == "up" else "brass") for f in SIDES + ("up", "down")})
    m.box((7.4, 13.6, 7.4), (8.6, 14.4, 8.6), "brass", faces=SIDES)
    m.write("suction_pump")

    # --- Зеркало: круглое основание из кладки, стекло в латунной раме под 45°.
    for name, angle in (("labyrinth_mirror_slash", -45), ("labyrinth_mirror_backslash", 45)):
        m = Model({"particle": "arcanum:block/labyrinth_mirror", "glass": "arcanum:block/labyrinth_mirror",
                   "base": "arcanum:block/steadfast_masonry", "brass": "arcanum:block/crucible_brass"}, render_type="minecraft:cutout")
        round_prism(m, 8, 8, 5.6, 0, 2, "base", cull=("down",))
        round_prism(m, 8, 8, 4.2, 2, 2.8, "brass")
        rot = ("y", angle, (8, 8, 8))
        m.box((7.6, 2.8, 1.5), (8.4, 13, 14.5), "glass", rot=rot, rescale=True)
        for (a, b) in (((7.3, 2.8, 0.8), (8.7, 14, 1.6)), ((7.3, 2.8, 14.4), (8.7, 14, 15.2)), ((7.3, 13, 1.6), (8.7, 14, 14.4))):
            m.box(a, b, "brass", rot=rot, rescale=True)
        m.write(name)
    # Оболочки големов — tools/GenShells.py из моделей самих големов (п. 4.113).



# ---------- Путеводитель арканиста (п. 4.69): обложка, закладка, значок ----------
GUIDE_LEATHER = [0x1C0907, 0x30100D, 0x461814, 0x5A221C, 0x702E25, 0x86402F]
GUIDE_THREAD = 0xC8A878


def guide_book_art():
    """Переплёт книги — тёмно-красная кожа с тиснёной каймой, прострочкой светлой нитью и латунными уголками с заклёпкой
    (nine-slice: уголки и строчка не растягиваются); закладка — красная лента с золотой кромкой и вырезом на конце;
    значок — книга в коже с латунными уголками, застёжкой и золотым знаком на обложке, страницы видны с торца."""
    t = Tex(820, 64, 64)
    W, H, K = t.W, t.H, t.k
    t.noise(GUIDE_LEATHER, 2, 3)
    for Y in range(H):
        for X in range(W):
            e = min(X, Y, W - 1 - X, H - 1 - Y) / K
            if e < 1:
                t.fput(X, Y, GUIDE_LEATHER[0])
            elif e < 2:
                t.fput(X, Y, mix(t.fget(X, Y), GUIDE_LEATHER[4], 0.35) if X < Y or X < H - Y else mix(t.fget(X, Y), GUIDE_LEATHER[1], 0.5))
            elif 6 <= e < 6.5:  # тиснёная кайма
                t.fput(X, Y, mix(t.fget(X, Y), GUIDE_LEATHER[0], 0.55))
    s = 4 * K
    for X in range(s, W - s):  # прострочка: стежок 3 единицы, просвет 1 — период 4 делит середину nine-slice
        if (X // K) % 4 != 3:
            t.fput(X, s, GUIDE_THREAD)
            t.fput(X, H - 1 - s, GUIDE_THREAD)
    for Y in range(s, H - s):
        if (Y // K) % 4 != 3:
            t.fput(s, Y, GUIDE_THREAD)
            t.fput(W - 1 - s, Y, GUIDE_THREAD)
    n = 9 * K
    for (cx, cy, dx, dy) in ((0, 0, 1, 1), (W - 1, 0, -1, 1), (0, H - 1, 1, -1), (W - 1, H - 1, -1, -1)):
        for i in range(n):
            for j in range(n - i):
                tone = 4 if i + j < 2 * K else 3 if (i + j) % (3 * K) else 2
                if i + j >= n - K:
                    tone = 1
                t.fput(cx + dx * i, cy + dy * j, BRASS[tone])
        rx, ry = cx + dx * 3 * K, cy + dy * 3 * K
        for a in range(-1, 2):
            for b in range(-1, 2):
                t.fput(rx + a, ry + b, BRASS[5] if a + b < 0 else BRASS[1] if a + b > 0 else BRASS[4])
    gui_sprite("book_cover", t, border=12)

    t = Tex(821, 12, 40)
    W, H, K = t.W, t.H, t.k
    red = hue_shift_pal([0x3A0A0A, 0x5A1414, 0x7A2020, 0x9A2A28, 0xB83A34, 0xD05A50])
    for Y in range(H):
        for X in range(W):
            x, y = X / K, Y / K
            if y > 34 and abs(x - 6) < (y - 34) * 1.1:  # вырез «ласточкин хвост»
                continue
            if x < 1 or x >= 11:
                t.fput(X, Y, GOLD[3] if x < 1 else GOLD[1])
            else:
                v = 3 + (0.6 if x < 3 else -0.7 if x > 9 else 0) + (0.4 if (Y // K) % 5 == 0 else 0)
                t.fput(X, Y, red[max(0, min(5, int(round(v))))])
    gui_sprite("book_bookmark", t)

    ic = Icon(seed_of("guide_book"))
    ic.shape(lambda x, y: (PARCH, None) if 3.6 <= x <= 13.9 and 2.7 <= y <= 14.7 else None)
    ic.shape(lambda x, y: (PARCH, 2) if ((12.9 < x <= 13.9 and 2.7 <= y <= 14.7) or (3.6 <= x <= 13.9 and 13.7 < y <= 14.7))
             and int((x + y) * 2) % 2 == 0 else None)
    ic.shape(lambda x, y: (GUIDE_LEATHER, None) if 2.1 <= x <= 12.9 and 1.5 <= y <= 13.7 else None)
    ic.shape(lambda x, y: (GUIDE_LEATHER, 1) if 2.1 <= x <= 3.5 and 1.5 <= y <= 13.7 else None)
    for (cx, cy) in ((12.9, 1.5), (12.9, 13.7)):
        ic.shape(lambda x, y, cx=cx, cy=cy: (BRASS, None) if abs(x - cx) + abs(y - cy) <= 2.4 and 2.1 <= x <= 12.9 and 1.5 <= y <= 13.7 else None)
    ic.shape(lambda x, y: (BRASS, None) if 11.2 <= x <= 14.3 and 6.9 <= y <= 8.5 else None)
    ic.shape(lambda x, y: (GOLD, None) if ring_at(x, y, 7.5, 7.6, 2.5, 3.2) else None)
    # знак — самоцвет-ромб в золотом кольце: светлая грань слева сверху, тёмная — справа снизу
    gem = ramp_of(0x9A3AE0)
    ic.shape(lambda x, y: (gem, 4 if x + y < 15.1 else 2) if abs(x - 7.5) + abs(y - 7.6) <= 1.9 else None)
    ic.shape(lambda x, y: (gem, 5) if abs(x - 6.9) + abs(y - 7.0) <= 0.5 else None)
    ic.render("item/guide_book", glints=[(6, 6, 0xFFFFFF)])


def gui_art2():
    """Украшения окон (п. 4.43): пергаментные кнопки, лента для названия, разделитель с завитками, чернильная стрелка,
    рунный круг за сеткой верстака, набросок наковальни, сургучная эмблема, роза ветров для дерева журнала,
    шестиугольники Плетения. Всё вдвое плотнее объявленного размера (mcmeta)."""
    def button(name, fill, border, inner):
        t = Tex(seed_of(name), 64, 20)
        W, H, K = t.W, t.H, t.k
        ys, xs = np.mgrid[0:H, 0:W]
        hm = np.minimum(1.0, np.minimum(np.minimum(xs, W - 1 - xs), np.minimum(ys, H - 1 - ys)) * 0.5 / K)
        ramp = [mix(fill, INK, 0.35), mix(fill, INK, 0.2), mix(fill, INK, 0.08), fill, mix(fill, 0xFFFFFF, 0.15), mix(fill, 0xFFFFFF, 0.3)]
        paint_lit(t, 0, 0, hm + bumps(t.rnd, W, H, 40, K * 0.6, K * 1.2, 0.15, wrap=False), rnd_field(t.rnd, W, H, 0.2), ramp, 2, 3,
                  strength=1.2, wrap=False)
        t.frame(0, 0, 64, 20, border, border)
        for X in range(2, W - 2):
            t.fput(X, 2, mix(t.fget(X, 2), inner, 0.5))
            t.fput(X, H - 3, mix(t.fget(X, H - 3), INK, 0.3))
        gui_sprite(name, t, border=4)
    button("button", PARCH[3], INK, PARCH[5])
    button("button_hover", PARCH[4], BRASS[3], BRASS[5])
    button("button_disabled", PARCH[2], 0x9A8A6A, PARCH[3])

    # Лента под название: красная ткань с вырезанными концами и золотой каймой.
    t = Tex(810, 96, 14)
    W, H, K = t.W, t.H, t.k
    red = hue_shift_pal([0x3A0A0A, 0x5A1414, 0x7A2020, 0x9A2A28, 0xB83A34, 0xD05A50])
    for Y in range(H):
        for X in range(W):
            x, y = X / K, Y / K
            notch = (x < 6 and abs(y - 7) < (6 - x) * 0.9) or (x > 90 and abs(y - 7) < (x - 90) * 0.9)
            if notch:
                continue
            v = 3 + (0.8 if y < 3 else -0.9 if y > 11 else 0) + (0.4 if (X // K + Y // K) % 7 == 0 else 0)
            if 1 <= y < 1.6 or 12.4 <= y < 13:
                t.fput(X, Y, GOLD[4] if y < 2 else GOLD[2])
            else:
                t.fput(X, Y, red[max(0, min(5, int(round(v))))])
    gui_sprite("ribbon", t, border={"left": 10, "top": 0, "right": 10, "bottom": 0})

    # Разделитель: тонкая чернильная линия с завитками-спиралями на концах. Середина nine-slice повторяется
    # плиткой, поэтому ромб посередине — отдельный спрайт divider_gem (рисуется один раз).
    t = Tex(811, 64, 7)
    W, H, K = t.W, t.H, t.k
    for X in range(8 * K - 1, W - 8 * K + 1):
        t.fput(X, int(3.25 * K), INK_SOFT)
        t.fput(X, int(3.25 * K) + 1, mix(INK_SOFT, PARCH[3], 0.55), 140)
    for side in (0, 1):
        seen = set()
        for i in range(400):
            f = i / 400
            a = f * 2 * math.pi * 1.6
            r = 2.8 * (1 - f * 0.75)
            x = 5.2 + r * math.cos(a)
            y = 3.25 - r * math.sin(a)
            if side:
                x = 64 - x
            X, Y = int(x * K), int(y * K)
            if (X, Y) in seen:
                continue
            seen.add((X, Y))
            t.fput(X, Y, INK if f < 0.8 else INK_SOFT)
    gui_sprite("divider", t, border={"left": 12, "top": 0, "right": 12, "bottom": 0})
    t = Tex(819, 9, 7)
    W, H, K = t.W, t.H, t.k
    for Y in range(H):
        for X in range(W):
            dx, dy = abs(X - (W - 1) / 2) / K, abs(Y - (H - 1) / 2) / K
            d = dx / 4.2 + dy / 3.2
            if d <= 1:
                t.fput(X, Y, mix(INK, BRASS[4], 0.25) if (d < 0.45 and X < W / 2 and Y < H / 2) else INK if d > 0.6 else mix(INK, INK_SOFT, 0.5))
    gui_sprite("divider_gem", t)

    # Чернильная стрелка: древко с лёгким изгибом и наконечник.
    t = Tex(812, 24, 12)
    W, H, K = t.W, t.H, t.k
    for X in range(2 * K, 19 * K):
        x = X / K
        y = 6 + math.sin((x - 2) / 17 * math.pi) * -0.8
        for w in range(K):
            t.fput(X, int(y * K) + w, INK)
    for i in range(6 * K):
        t.fput(19 * K + i // 2 + 0, 6 * K - i // 2 - K // 2, INK)
        t.fput(19 * K + i // 2 + 0, 6 * K + i // 2, INK)
        t.fput(19 * K + i // 2 + 1, 6 * K - i // 2 - K // 2, INK)
        t.fput(19 * K + i // 2 + 1, 6 * K + i // 2, INK)
    gui_sprite("ink_arrow", t)

    # Рунный круг за сеткой верстака: две окружности, руны по кругу, лучи — бледные чернила.
    t = Tex(813, 64, 64)
    W, K = t.W, t.k
    faint = 0x8A7A5A
    for Y in range(W):
        for X in range(W):
            x, y = X / K - 32, Y / K - 32
            d = math.hypot(x, y)
            a = math.atan2(y, x)
            ray = d < 24 and abs(math.sin(a * 4)) < 0.03 * 30 / max(d, 1)
            if abs(d - 30) < 0.5 or abs(d - 26.5) < 0.35 or (ray and d > 9):
                t.fput(X, Y, faint, 150)
    for i in range(8):
        a = i / 8 * 2 * math.pi + math.pi / 8
        cx, cy = 32 + 28.25 * math.cos(a), 32 + 28.25 * math.sin(a)
        glyph = RUNE_GLYPHS[list(RUNE_GLYPHS)[i % 6]]
        for gy, row in enumerate(glyph):
            for gx, ch in enumerate(row):
                if ch == "#":
                    t.fput(int((cx - 1.75 + gx * 0.5) * K), int((cy - 1.75 + gy * 0.5) * K), INK_SOFT, 200)
    gui_sprite("rune_circle", t)

    # Набросок наковальни для Фокус-кузни и сургучная эмблема для печати.
    t = Tex(814, 48, 32)
    W, H, K = t.W, t.H, t.k
    anvil = [(4, 6), (44, 6), (44, 10), (32, 12), (30, 20), (36, 28), (12, 28), (18, 20), (16, 12), (4, 10)]
    for i in range(len(anvil)):
        (x0, y0), (x1, y1) = anvil[i], anvil[(i + 1) % len(anvil)]
        n = int(max(abs(x1 - x0), abs(y1 - y0)) * K * 1.5) + 1
        for k in range(n):
            x, y = x0 + (x1 - x0) * k / n, y0 + (y1 - y0) * k / n
            t.fput(int(x * K), int(y * K), 0x8A7A5A, 170)
    for X in range(6 * K, 42 * K, 3):
        t.fput(X, 8 * K, 0x8A7A5A, 110)
    gui_sprite("anvil_sketch", t)
    t = Tex(815, 20, 20)
    W, K = t.W, t.k
    wax = hue_shift_pal([0x3A0808, 0x5A1010, 0x7A1A18, 0x9A2A22, 0xB83A30, 0xD05A4A])
    ys, xs = np.mgrid[0:W, 0:W]
    d = np.hypot(xs - (W - 1) / 2, ys - (W - 1) / 2) / K
    wobble = np.sin(np.arctan2(ys - W / 2, xs - W / 2) * 7) * 0.5
    mask = (d < 8.6 + wobble).astype(float)
    hm = np.where(d < 6, 0.4 - d * 0.02, 1.0 - np.abs(d - 7.2) * 0.6) * mask
    paint_lit(t, 0, 0, hm, rnd_field(t.rnd, W, W, 0.2), wax, 2, 3, metal=0.6, strength=1.6, wrap=False, alpha=mask)
    for gy, row in enumerate(RUNE_GLYPHS["seal"]):
        for gx, ch in enumerate(row):
            if ch == "#":
                for sy in range(K):
                    for sx in range(K):
                        t.fput((6.5 + gx) * K + sx, (6.5 + gy) * K + sy, wax[1])
    gui_sprite("wax_seal", t)

    # Роза ветров под деревом журнала: бледная, большая.
    t = Tex(816, 96, 96)
    W, K = t.W, t.k
    for Y in range(W):
        for X in range(W):
            x, y = X / K - 48, Y / K - 48
            d = math.hypot(x, y)
            a = math.atan2(y, x)
            star = d < 40 * (0.25 + 0.75 * abs(math.cos(a * 2)) ** 12) + 1
            edge = abs(d - 44) < 0.4 or abs(d - 41) < 0.3
            if edge or (star and abs(d - 40 * (0.25 + 0.75 * abs(math.cos(a * 2)) ** 12)) < 0.8) or (d < 40 and abs(math.sin(a * 8)) < 0.01 * 40 / max(d, 1)):
                t.fput(X, Y, 0x9A8A6A, 90)
    gui_sprite("compass_rose", t)

    # Бестиарий (п. 4.43): окно-витрина — сумеречный фон с виньеткой и бледными звёздами в чернильной рамке
    # с латунной кромкой (nine-slice), и каменный постамент с латунным ободом под ногами существа.
    t = Tex(820, 64, 64)
    W, H, K = t.W, t.H, t.k
    dusk = [0x120C16, 0x1C1420, 0x261C2C, 0x32263A, 0x3E3048, 0x4C3C58]
    ys, xs = np.mgrid[0:H, 0:W]
    d = np.hypot((xs - (W - 1) / 2) / W, (ys - H * 0.42) / H) * 2
    base = np.clip(4.6 - d * 3.6 - (ys / H) * 0.8, 0, 5)
    jitter = rnd_field(t.rnd, W, H, 0.35)
    for Y in range(H):
        for X in range(W):
            v = base[Y, X] + jitter[Y, X] * 0.6
            t.fput(X, Y, dusk[max(0, min(5, int(v)))])
    for _ in range(26):
        X, Y = t.rnd.randrange(6 * K, W - 6 * K), t.rnd.randrange(6 * K, H // 2)
        t.fput(X, Y, mix(0xC8B8E0, dusk[4], t.rnd.random() * 0.6))
    for i in range(K):
        for X in range(W):
            t.fput(X, i, INK)
            t.fput(X, H - 1 - i, INK)
        for Y in range(H):
            t.fput(i, Y, INK)
            t.fput(W - 1 - i, Y, INK)
    for X in range(K, W - K):
        t.fput(X, K, BRASS[4])
        t.fput(X, K + 1, BRASS[2])
        t.fput(X, H - 1 - K, BRASS[1])
    for Y in range(K, H - K):
        t.fput(K, Y, BRASS[3])
        t.fput(K + 1, Y, BRASS[2])
        t.fput(W - 1 - K, Y, BRASS[1])
    for (cx, cy) in ((K + 1, K + 1), (W - 2 - K, K + 1), (K + 1, H - 2 - K), (W - 2 - K, H - 2 - K)):
        for dy in range(-K, K + 1):
            for dx in range(-K, K + 1):
                if abs(dx) + abs(dy) <= K:
                    t.fput(cx + dx, cy + dy, BRASS[5] if dx + dy < 0 else BRASS[3])
    gui_sprite("bestiary_frame", t, border=6)

    t = Tex(821, 48, 12)
    W, H, K = t.W, t.H, t.k
    ys, xs = np.mgrid[0:H, 0:W]
    ex, ey = (xs - (W - 1) / 2) / (W / 2), (ys - H * 0.36) / (H * 0.36)
    top = ex ** 2 + ey ** 2
    side = (np.abs(ex) <= np.sqrt(np.clip(1 - np.minimum(ey, 0) ** 2 * 0, 0, 1))) & (ys > H * 0.36) & (ys < H * 0.86) & (np.abs(ex) < 0.97)
    mask = ((top <= 1) | side).astype(float)
    hm = np.where(top <= 1, 1.0 - top * 0.25, 0.4 - (ys / H) * 0.3)
    paint_lit(t, 0, 0, hm + bumps(t.rnd, W, H, 30, K * 0.5, K * 1.2, 0.12, wrap=False), rnd_field(t.rnd, W, H, 0.3), STONE, 3, 4,
              strength=1.3, wrap=False, alpha=mask)
    for Y in range(H):
        for X in range(W):
            if mask[Y, X] and abs(top[Y, X] - 0.82) < 0.09:
                t.fput(X, Y, BRASS[4] if ys[Y, X] < H * 0.36 else BRASS[2])
            elif mask[Y, X] and abs(top[Y, X] - 0.42) < 0.05 and (X // K) % 3:
                t.fput(X, Y, RUNE[2], 200)
            elif mask[Y, X] and top[Y, X] > 1 and abs(ys[Y, X] - H * 0.66) < K * 0.5:
                t.fput(X, Y, BRASS[3] if abs(ex[Y, X]) < 0.6 else BRASS[2])
    gui_sprite("bestiary_plinth", t)

    # Шестиугольники Плетения вдвое плотнее: заливка под окраску с мягким объёмом и чернильная кайма.
    for name, ring in (("weave_hex", False), ("weave_hex_ring", True)):
        t = Tex(817 + ring, 56, 64)
        W, H, K = t.W, t.H, t.k
        cx, cy = (W - 1) / 2, (H - 1) / 2
        R = H / 2 - 0.5
        for Y in range(H):
            for X in range(W):
                dx, dy = abs(X - cx), abs(Y - cy)
                inside = dy <= R and dx <= R * math.sqrt(3) / 2 and dx * 0.5 + dy * math.sqrt(3) / 2 <= R * math.sqrt(3) / 2 * 1.0
                if not inside:
                    continue
                dist = R * math.sqrt(3) / 2 - max(dx, dx * 0.5 + dy * math.sqrt(3) / 2)
                if ring:
                    if dist < 2.2 * K:
                        t.fput(X, Y, 0xFFFFFF)
                else:
                    shade = 255 - int(max(0, 6 - dist / K) * 10) - (8 if Y > cy + R * 0.4 else 0) + (10 if Y < cy - R * 0.4 else 0)
                    shade = max(150, min(255, shade))
                    t.fput(X, Y, (shade << 16) | (shade << 8) | shade)
        t.img.save(RES / "textures" / "gui" / f"{name}.png")
        OWNED.append(f"gui/{name}")


# ---------- Знаки эссенций (п. 4.62) ----------
# Векторные знаки в клетке 18×18 (шрифт объявляет высоту 9 — в тексте и GUI знак того же размера, но вдвое чётче).
# Смысл и силуэт — прежние (маски 7×7 из GenAssets), рисунок — заново: круги, кольца, штрихи в 2 пикселя, многоугольники
# и дуги, сэмплированные 4×4 на пиксель; объём — «подушкой» по расстоянию до края со светом сверху слева, тонкая обводка
# тёмным тоном того же цвета (у тёмных эссенций — светлым), диагональные углы обводки полупрозрачные.

def _gx_cap(X, Y, a, b, r):
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    t = np.clip(((X - ax) * dx + (Y - ay) * dy) / (dx * dx + dy * dy + 1e-9), 0.0, 1.0)
    return np.hypot(X - ax - t * dx, Y - ay - t * dy) <= r


class GX:
    """Фигуры знака: функции (X, Y) → маска на сетке подвыборок; координаты — пиксели клетки 18×18 (центр — 9, 9)."""

    @staticmethod
    def circle(cx, cy, r):
        return lambda X, Y: (X - cx) ** 2 + (Y - cy) ** 2 <= r * r

    @staticmethod
    def ring(cx, cy, r, w):
        return lambda X, Y: np.abs(np.hypot(X - cx, Y - cy) - r) <= w / 2

    @staticmethod
    def line(x0, y0, x1, y1, w):
        return lambda X, Y: _gx_cap(X, Y, (x0, y0), (x1, y1), w / 2)

    @staticmethod
    def path(pts, w, closed=False):
        segs = list(zip(pts, pts[1:] + (pts[:1] if closed else [])))

        def f(X, Y):
            m = np.zeros(X.shape, bool)
            for a, b in segs:
                m |= _gx_cap(X, Y, a, b, w / 2)
            return m
        return f

    @staticmethod
    def poly(pts):
        def f(X, Y):
            inside = np.zeros(X.shape, bool)
            j = len(pts) - 1
            for i in range(len(pts)):
                (xi, yi), (xj, yj) = pts[i], pts[j]
                cross = (yi > Y) != (yj > Y)
                inside ^= cross & (X < (xj - xi) * (Y - yi) / (yj - yi + 1e-9) + xi)
                j = i
            return inside
        return f

    @staticmethod
    def ellipse(cx, cy, rx, ry, ang=0.0):
        c, s = math.cos(math.radians(ang)), math.sin(math.radians(ang))

        def f(X, Y):
            dx, dy = X - cx, Y - cy
            u, v = dx * c + dy * s, -dx * s + dy * c
            return (u / rx) ** 2 + (v / ry) ** 2 <= 1
        return f

    @staticmethod
    def rect(x0, y0, x1, y1, rad=0.0):
        def f(X, Y):
            cx, cy = np.clip(X, x0 + rad, x1 - rad), np.clip(Y, y0 + rad, y1 - rad)
            return (X >= x0) & (X <= x1) & (Y >= y0) & (Y <= y1) & ((X - cx) ** 2 + (Y - cy) ** 2 <= rad * rad + 1e-9)
        return f

    @staticmethod
    def arc(cx, cy, r, a0, a1, w, n=24):
        """Дуга от a0 до a1 градусов (0 — вправо; ось y вниз, так что рост угла — по часовой), концы скруглены."""
        pts = [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * i / n)), cy + r * math.sin(math.radians(a0 + (a1 - a0) * i / n)))
               for i in range(n + 1)]
        return GX.path(pts, w)

    @staticmethod
    def wave(x0, y0, x1, y1, amp, periods, w, phase=0.0):
        L = math.hypot(x1 - x0, y1 - y0)
        nx, ny = -(y1 - y0) / L, (x1 - x0) / L
        pts = []
        for i in range(33):
            t = i / 32
            o = amp * math.sin(t * periods * 2 * math.pi + phase)
            pts.append((x0 + (x1 - x0) * t + nx * o, y0 + (y1 - y0) * t + ny * o))
        return GX.path(pts, w)

    @staticmethod
    def star(cx, cy, R, r, n=5, rot=-90.0):
        pts = [(cx + (R if i % 2 == 0 else r) * math.cos(math.radians(rot + 180 * i / n)),
                cy + (R if i % 2 == 0 else r) * math.sin(math.radians(rot + 180 * i / n))) for i in range(2 * n)]
        return GX.poly(pts)

    @staticmethod
    def lens(cx, cy, hw, hh, shrink=0.0):
        """«Миндаль» шириной 2·hw и высотой 2·hh — пересечение двух кругов; shrink уменьшает радиус (для контура)."""
        R = (hw * hw + hh * hh) / (2 * hh)
        o = R - hh
        r = R - shrink
        return lambda X, Y: (np.hypot(X - cx, Y - cy - o) <= r) & (np.hypot(X - cx, Y - cy + o) <= r)


def essence_glyph_specs():
    """Знак каждой эссенции: список операций ("+" — добавить, "-" — вырезать, число — тон палитры 0…5 поверх)."""
    G = GX
    up_tri = [(9, 2.6), (15.3, 14.8), (2.7, 14.8)]
    down_tri = [(2.7, 3.2), (15.3, 3.2), (9, 15.4)]
    specs = {
        # Уровень 1 — алхимические треугольники, квадрат и звезда хаоса
        "ignis": [("+", G.path(up_tri, 2.0, closed=True)), ("+", G.circle(9, 11.4, 1.9)),
                  ("+", G.poly([(9, 6.6), (10.8, 10.9), (7.2, 10.9)])), (5, G.circle(8.6, 11.2, 0.8))],
        "aqua": [("+", G.path(down_tri, 2.0, closed=True)), ("+", G.circle(9, 9.0, 1.8)),
                 ("+", G.poly([(9, 5.4), (10.6, 8.4), (7.4, 8.4)])), (5, G.circle(8.5, 8.8, 0.7))],
        "terra": [("+", G.path(down_tri, 2.0, closed=True)), ("+", G.line(4.9, 7.5, 13.1, 7.5, 2.0))],
        "ventus": [("+", G.path(up_tri, 2.0, closed=True)), ("+", G.line(5.0, 10.5, 13.0, 10.5, 2.0))],
        "ordo": [("+", G.path([(3.2, 3.2), (14.8, 3.2), (14.8, 14.8), (3.2, 14.8)], 2.0, closed=True)),
                 ("+", G.poly([(9, 6.2), (11.8, 9), (9, 11.8), (6.2, 9)])), (5, G.poly([(9, 6.2), (9, 9), (6.2, 9)]))],
        "chaos": [("+", G.circle(9, 9, 2.0))]
        + [("+", G.line(9 + 1.8 * math.cos(a), 9 + 1.8 * math.sin(a), 9 + 5.6 * math.cos(a), 9 + 5.6 * math.sin(a), 1.3))
           for a in (math.radians(45 * k) for k in range(8))]
        + [("+", G.poly([(9 + 7.5 * math.cos(a), 9 + 7.5 * math.sin(a)),
                         (9 + 5.2 * math.cos(a) - 1.35 * math.sin(a), 9 + 5.2 * math.sin(a) + 1.35 * math.cos(a)),
                         (9 + 5.2 * math.cos(a) + 1.35 * math.sin(a), 9 + 5.2 * math.sin(a) - 1.35 * math.cos(a))]))
           for a in (math.radians(45 * k) for k in range(8))],
        # Уровень 2
        "vita": [("+", G.circle(6.2, 6.7, 3.3)), ("+", G.circle(11.8, 6.7, 3.3)),
                 ("+", G.poly([(3.0, 7.7), (15.0, 7.7), (9, 15.2)])), (5, G.ellipse(5.6, 5.6, 1.2, 0.7, -35))],
        "lux": [("+", G.circle(9, 9, 3.1))]
        + [("+", G.line(9 + 5.0 * math.cos(a), 9 + 5.0 * math.sin(a), 9 + (7.4 if k % 2 == 0 else 6.6) * math.cos(a),
                        9 + (7.4 if k % 2 == 0 else 6.6) * math.sin(a), 1.8 if k % 2 == 0 else 1.5))
           for k, a in ((k, math.radians(45 * k)) for k in range(8))] + [(5, G.circle(8.2, 8.2, 1.1))],
        "gelum": [("+", G.line(9 + 7 * math.cos(a), 9 + 7 * math.sin(a), 9 - 7 * math.cos(a), 9 - 7 * math.sin(a), 1.5))
                  for a in (math.radians(90 + 60 * k) for k in range(3))]
        + [("+", G.line(9 + 4.4 * math.cos(a), 9 + 4.4 * math.sin(a), 9 + 4.4 * math.cos(a) + 2.2 * math.cos(a + s),
                        9 + 4.4 * math.sin(a) + 2.2 * math.sin(a + s), 1.2))
           for a in (math.radians(90 + 60 * k) for k in range(6)) for s in (0.8, -0.8)] + [("+", G.circle(9, 9, 1.6))],
        "saxum": [("+", G.poly([(3.2, 13.8), (2.6, 9.4), (4.6, 5.6), (8.4, 3.6), (12.6, 4.4), (15.2, 7.8), (15.4, 12.4),
                                (12.8, 14.8), (6.0, 15.2)])),
                  (4, G.poly([(4.6, 5.6), (8.4, 3.6), (12.6, 4.4), (11.0, 7.0), (6.4, 7.6)])),
                  (2, G.poly([(15.2, 7.8), (15.4, 12.4), (12.8, 14.8), (11.2, 11.0)])),
                  ("-", G.path([(8.6, 3.6), (9.6, 6.8), (8.4, 9.2), (9.4, 11.4)], 0.9))],
        "motus": [("+", G.path([(3.8, 3.4), (8.8, 9), (3.8, 14.6)], 2.2)), ("+", G.path([(9.4, 3.4), (14.4, 9), (9.4, 14.6)], 2.2))],
        "vacuum": [("+", G.ring(9, 9, 6.0, 2.0))]
        + [("+", G.line(9 + 4.6 * math.cos(a), 9 + 4.6 * math.sin(a), 9 + 3.0 * math.cos(a), 9 + 3.0 * math.sin(a), 1.4))
           for a in (math.radians(90 * k) for k in range(4))],
        "venenum": [("+", G.circle(8.2, 11.2, 4.4)), ("+", G.poly([(8.2, 2.6), (12.1, 9.4), (4.3, 9.4)])),
                    ("-", G.circle(6.8, 11.6, 1.2)), ("+", G.circle(13.6, 4.4, 1.3)), ("+", G.circle(15.0, 8.0, 0.9)),
                    (5, G.circle(9.6, 13.0, 0.8))],
        "potentia": [("+", G.poly([(10.4, 2.0), (14.2, 2.0), (10.6, 7.4), (13.8, 7.4), (6.2, 15.8), (8.6, 9.8), (4.8, 9.8)])),
                     (5, G.poly([(10.4, 2.0), (11.4, 2.0), (7.6, 9.2), (6.4, 9.2)]))],
        "cinis": [("+", G.ellipse(9, 15.6, 6.8, 5.4)), ("-", G.rect(0, 15.4, 18, 18)),
                  ("+", G.circle(5.6, 5.0, 1.0)), ("+", G.circle(10.6, 3.2, 0.9)), ("+", G.circle(8.6, 7.2, 1.1)),
                  ("+", G.circle(13.2, 6.6, 0.8)), (2, G.ellipse(11.4, 14.2, 2.4, 1.0))],
        "vapor": [("+", G.wave(x, 11.4, x, 2.6, 1.0, 1.0, 1.5)) for x in (5.0, 9.0, 13.0)]
        + [("+", G.line(3.0, 14.4, 15.0, 14.4, 2.0))],
        "pulvis": [("+", G.circle(x, y, 1.1)) for (y, xs) in ((3.4, (9,)), (7.3, (7, 11)), (11.2, (5, 9, 13)), (15.1, (3, 7, 11, 15)))
                   for x in xs],
        "tempestas": [("+", G.circle(6.0, 7.8, 2.8)), ("+", G.circle(10.0, 6.0, 3.6)), ("+", G.circle(13.4, 8.4, 2.4)),
                      ("+", G.rect(3.2, 7.8, 15.8, 10.8, 1.3)), (2, G.rect(3.2, 9.8, 15.8, 10.8)),
                      ("+", G.line(5.6, 13.0, 4.6, 15.6, 1.3)), ("+", G.line(9.4, 13.0, 8.4, 15.6, 1.3)),
                      ("+", G.line(13.2, 13.0, 12.2, 15.6, 1.3))],
        # Уровень 3
        "herba": [("+", G.path([(9, 15.0), (9, 10.6), (9.6, 7.6)], 1.6)), ("+", G.ellipse(5.8, 8.6, 3.4, 1.7, 35)),
                  ("+", G.ellipse(12.4, 5.8, 3.6, 1.8, -40)), ("+", G.line(5.0, 15.4, 13.0, 15.4, 1.6)),
                  (2, G.line(8.4, 10.6, 3.6, 7.2, 0.6)), (2, G.line(9.8, 7.8, 14.8, 3.8, 0.6))],
        "bestia": [("+", G.ellipse(9, 12.4, 4.1, 3.1)), ("+", G.circle(9, 15.0, 1.6)), ("+", G.circle(3.9, 8.0, 1.5)),
                   ("+", G.circle(7.0, 4.6, 1.5)), ("+", G.circle(11.0, 4.6, 1.5)), ("+", G.circle(14.1, 8.0, 1.5)),
                   (5, G.ellipse(7.6, 11.4, 1.4, 0.8))],
        "metallum": [("+", G.poly([(5.4, 6.4), (12.6, 6.4), (11.2, 2.6), (6.8, 2.6)])),
                     ("+", G.poly([(2.4, 15.2), (15.6, 15.2), (13.6, 8.0), (4.4, 8.0)])),
                     (5, G.poly([(6.8, 2.6), (11.2, 2.6), (11.6, 3.6), (6.4, 3.6)])),
                     (5, G.poly([(4.4, 8.0), (13.6, 8.0), (13.9, 9.2), (4.1, 9.2)])),
                     (2, G.poly([(13.6, 8.0), (15.6, 15.2), (14.2, 15.2), (12.6, 9.4)]))],
        "vitrum": [("+", G.path([(9, 2.4), (15.6, 9), (9, 15.6), (2.4, 9)], 1.8, closed=True)),
                   ("+", G.poly([(9, 5.8), (12.2, 9), (9, 12.2), (5.8, 9)])), (5, G.poly([(9, 5.8), (9, 9), (5.8, 9)])),
                   (2, G.poly([(12.2, 9), (9, 12.2), (9, 9)]))],
        "mors": [("+", G.circle(9, 7.6, 5.7)), ("+", G.rect(5.6, 10.4, 12.4, 15.4, 1.2)),
                 ("-", G.circle(6.7, 8.2, 1.7)), ("-", G.circle(11.3, 8.2, 1.7)), ("-", G.poly([(9, 10.2), (8.0, 12.0), (10.0, 12.0)])),
                 ("-", G.line(7.8, 13.6, 7.8, 16, 0.8)), ("-", G.line(10.2, 13.6, 10.2, 16, 0.8))],
        "umbra": [("+", G.circle(9.0, 9.0, 6.6)), ("-", G.circle(12.2, 7.2, 5.6)), ("+", G.star(13.4, 12.6, 2.0, 0.6, n=4)),
                  ("+", G.circle(15.0, 4.0, 0.8))],
        "mens": [("+", G.lens(9, 9, 7.4, 4.8)), ("-", G.lens(9, 9, 7.4, 4.8, shrink=1.5)), ("+", G.circle(9, 9, 2.1)),
                 ("-", G.circle(9, 9, 0.8)), ("+", G.line(9, 2.0, 9, 3.0, 1.2)), ("+", G.line(4.6, 3.6, 5.2, 4.6, 1.2)),
                 ("+", G.line(13.4, 3.6, 12.8, 4.6, 1.2))],
        "machina": [("+", G.circle(9, 9, 4.8))]
        + [("+", G.line(9 + 4 * math.cos(a), 9 + 4 * math.sin(a), 9 + 6.4 * math.cos(a), 9 + 6.4 * math.sin(a), 2.6))
           for a in (math.radians(22.5 + 45 * k) for k in range(8))] + [("-", G.circle(9, 9, 1.9))],
        "fames": [("+", G.rect(2.6, 3.0, 15.4, 6.4, 1.4)), ("+", G.poly([(3.4, 6), (6.2, 6), (4.8, 10.6)])),
                  ("+", G.poly([(7.4, 6), (10.6, 6), (9, 11.4)])), ("+", G.poly([(11.8, 6), (14.6, 6), (13.2, 10.6)])),
                  ("+", G.rect(2.6, 12.4, 15.4, 15.6, 1.4)), ("+", G.poly([(5.4, 12.8), (8.0, 12.8), (6.7, 9.8)])),
                  ("+", G.poly([(10.0, 12.8), (12.6, 12.8), (11.3, 9.8)]))],
        "tutela": [("+", G.path([(3.2, 3.0), (14.8, 3.0), (14.8, 8.6), (9, 15.6), (3.2, 8.6)], 1.8, closed=True)),
                   ("+", G.line(9, 5.6, 9, 11.6, 1.8)), ("+", G.line(6.2, 7.8, 11.8, 7.8, 1.8))],
        "telum": [("+", G.poly([(9, 1.8), (13.0, 8.4), (9.9, 7.2), (8.1, 7.2), (5.0, 8.4)])), ("+", G.line(9, 7, 9, 15.6, 1.8)),
                  ("+", G.line(9, 12.6, 6.4, 15.6, 1.3)), ("+", G.line(9, 12.6, 11.6, 15.6, 1.3)), (5, G.poly([(9, 1.8), (9, 7.2), (7.0, 7.4)]))],
        "iter": [("+", G.line(2.8, 15.2, 4.4, 13.6, 1.8)), ("+", G.line(6.0, 12.0, 7.6, 10.4, 1.8)),
                 ("+", G.line(9.2, 8.8, 12.4, 5.6, 1.8)), ("+", G.poly([(15.6, 2.4), (15.6, 9.6), (8.4, 2.4)]))],
        "magia": [("+", G.star(9, 9.6, 7.4, 3.0)), ("+", G.star(15.0, 3.2, 2.0, 0.5, n=4)), ("+", G.star(3.0, 3.4, 1.5, 0.45, n=4)),
                  (5, G.poly([(9, 2.2), (9, 9.6), (6.6, 7.2)]))],
        # Уровень 4
        "homo": [("+", G.circle(9, 3.8, 2.2)), ("+", G.line(9, 6.6, 9, 11.2, 2.2)),
                 ("+", G.path([(4.0, 10.0), (5.6, 7.8), (12.4, 7.8), (14.0, 10.0)], 1.6)),
                 ("+", G.line(9, 10.8, 5.6, 15.6, 1.8)), ("+", G.line(9, 10.8, 12.4, 15.6, 1.8))],
        "faber": [("+", G.rect(3.0, 2.8, 15.0, 7.2, 0.8)), ("+", G.line(9, 7, 9, 15.8, 2.2)), (5, G.rect(3.6, 3.2, 14.4, 3.9)),
                  (2, G.rect(3.0, 2.8, 4.2, 7.2)), (1, G.rect(7.4, 11.8, 10.6, 12.5)), (1, G.rect(7.4, 13.8, 10.6, 14.5))],
        "anima": [("+", G.circle(9, 11.4, 4.4)), ("+", G.poly([(4.7, 10.6), (13.3, 10.6), (10.8, 2.2)])),
                  (5, G.circle(9, 12.0, 2.1)), (5, G.poly([(7.1, 11.6), (10.9, 11.6), (10.2, 7.4)]))],
        "larva": [("+", G.circle(9, 7.6, 5.4)), ("+", G.rect(3.6, 7.6, 14.4, 13.6)),
                  ("+", G.circle(4.95, 13.6, 1.35)), ("+", G.circle(9, 13.6, 1.35)), ("+", G.circle(13.05, 13.6, 1.35)),
                  ("-", G.circle(6.97, 15.0, 1.1)), ("-", G.circle(11.03, 15.0, 1.1)),
                  ("-", G.ellipse(7.0, 7.6, 1.1, 1.6)), ("-", G.ellipse(11.0, 7.6, 1.1, 1.6)), ("-", G.ellipse(9, 11.0, 1.0, 0.7))],
        "corruptio": [("+", G.ellipse(9, 6.4, 6.6, 4.4)), ("+", G.line(4.6, 8, 4.6, 12.4, 2.2)), ("+", G.circle(4.6, 12.8, 1.3)),
                      ("+", G.line(9, 9, 9, 14.6, 2.4)), ("+", G.circle(9, 15.0, 1.5)),
                      ("+", G.line(13.2, 8, 13.2, 10.8, 2.0)), ("+", G.circle(13.2, 11.2, 1.2)), (5, G.ellipse(6.6, 4.6, 2.0, 0.9, -15))],
        "alienum": [("+", G.circle(9, 9.6, 2.3)), ("-", G.circle(9, 9.6, 0.8)), ("+", G.line(9, 2.4, 9, 8.0, 1.7)),
                    ("+", G.line(4.0, 2.8, 7.4, 8.4, 1.7)), ("+", G.line(14.0, 2.8, 10.6, 8.4, 1.7)),
                    ("+", G.line(7.8, 11.2, 4.8, 15.6, 1.7)), ("+", G.line(10.2, 11.2, 13.2, 15.6, 1.7))],
        "tempus": [("+", G.rect(3.0, 2.0, 15.0, 4.0, 0.8)), ("+", G.rect(3.0, 14.0, 15.0, 16.0, 0.8)),
                   ("+", G.path([(4.6, 4), (8.2, 9), (4.6, 14)], 1.3)), ("+", G.path([(13.4, 4), (9.8, 9), (13.4, 14)], 1.3)),
                   ("+", G.poly([(6.4, 5.4), (11.6, 5.4), (9, 8.4)])), ("+", G.poly([(9, 10.6), (12.2, 14), (5.8, 14)])),
                   ("+", G.line(8.5, 8.4, 8.5, 12.4, 0.8))],
        "avaritia": [("+", G.circle(9, 9, 6.6)), ("-", G.ring(9, 9, 5.0, 0.8)),
                     ("+", G.poly([(9, 5.6), (11.6, 9), (9, 12.4), (6.4, 9)])), (5, G.poly([(9, 5.6), (9, 9), (6.4, 9)])),
                     (5, G.ellipse(6.0, 5.2, 1.4, 0.7, -40))],
        "sensus": [("+", G.rect(4.6, 8.6, 13.6, 15.6, 2.4))]
        + [("+", G.line(x, 9.0, x, top, 1.8)) for (x, top) in ((6.0, 4.6), (9.0, 2.8), (12.0, 4.2))]
        + [("+", G.line(5.0, 12.4, 2.6, 9.4, 1.8)), ("-", G.circle(9.1, 12.2, 1.3))],
        "esca": [("+", G.circle(6.8, 10.6, 4.4)), ("+", G.circle(11.2, 10.6, 4.4)), ("+", G.circle(9, 11.6, 4.4)),
                 ("+", G.line(9, 7.0, 9.8, 3.0, 1.2)), ("+", G.ellipse(12.4, 4.0, 2.4, 1.1, -25)), (5, G.ellipse(5.6, 9.0, 1.3, 0.8, -40))],
        "pannus": [("+", G.rect(3.4, 2.4, 14.6, 4.8, 1.0)), ("+", G.rect(3.4, 13.2, 14.6, 15.6, 1.0)), ("+", G.rect(5.2, 4.8, 12.8, 13.2)),
                   (1, G.rect(5.2, 6.4, 12.8, 7.0)), (1, G.rect(5.2, 8.6, 12.8, 9.2)), (1, G.rect(5.2, 10.8, 12.8, 11.4))],
        "unknown": [("+", G.arc(9, 6.4, 3.4, 180, 405, 2.0)), ("+", G.path([(11.4, 8.8), (9, 10.4), (9, 11.8)], 2.0)),
                    ("+", G.circle(9, 14.6, 1.3))],
    }
    return specs


def essence_list():
    """Эссенции мода в порядке атласа — из tools/GenAssets.java (там же цвета и формулы)."""
    src = pathlib.Path("tools/GenAssets.java").read_text(encoding="utf-8")
    body = src[src.index("static final String[][] ESSENCES"):]
    body = body[:body.index("};")]
    return [(m.group(1), int(m.group(2), 16)) for m in re.finditer(r'\{"(\w+)", "([0-9A-Fa-f]{6})"', body)]


def render_glyph(ops, color, S=18, ss=4):
    """Знак размером S×S (дизайн — 18×18) как RGBA-массив: заливка тонами цвета эссенции, обводка, блик."""
    o = (np.arange(S * ss) + 0.5) / ss * (18.0 / S)
    X, Y = np.meshgrid(o, o)
    inside = np.zeros(X.shape, bool)
    tones = []
    for op, f in ops:
        m = f(X, Y)
        if op == "+":
            inside |= m
        elif op == "-":
            inside &= ~m
        else:
            tones.append((op, m))
    cov = lambda m: m.reshape(S, ss, S, ss).mean(axis=(1, 3))
    shape = cov(inside) >= 0.5
    # расстояние до края (по 4 соседям) → карта высот → свет сверху слева
    d = np.zeros((S, S))
    cur, k = shape.copy(), 0
    while cur.any():
        k += 1
        d[cur] = k
        p = np.pad(cur, 1)
        cur = cur & p[:-2, 1:-1] & p[2:, 1:-1] & p[1:-1, :-2] & p[1:-1, 2:]
    diff, spec = light(np.sqrt(np.minimum(d, 4.0)), 1.1, wrap=False)
    r, g, b = (color >> 16) & 255, (color >> 8) & 255, color & 255
    luma = 0.299 * r + 0.587 * g + 0.114 * b
    # тёмные эссенции (Тень, Смерть, Хаос…) светлее заливкой: тёмная обводка видна и на пергаменте, и в подсказке
    lift = max(0.0, min(0.34, (112 - luma) / 112 * 0.6))
    pal = hue_shift_pal(ramp_from(mix(color, 0xFFFFFF, lift)))
    v = 0.3 + 0.7 * diff
    tone = np.clip(np.round(0.4 + v * 3.6 + spec * 1.6), 1, 5).astype(int)
    for t, m in tones:
        tone[cov(m) >= 0.5] = t
    out = np.zeros((S, S, 4), np.uint8)
    for yy in range(S):
        for xx in range(S):
            if shape[yy, xx]:
                out[yy, xx] = rgba(pal[tone[yy, xx]])
    # обводка: по сторонам — плотная, только по диагонали — полупрозрачная (сглаживает ступеньки)
    line = mix(0x0C0810, color, 0.22) if lift > 0 else mix(0x140E0A, color, 0.3)
    p = np.pad(shape, 1)
    orth = p[:-2, 1:-1] | p[2:, 1:-1] | p[1:-1, :-2] | p[1:-1, 2:]
    diag = p[:-2, :-2] | p[:-2, 2:] | p[2:, :-2] | p[2:, 2:]
    out[~shape & orth] = rgba(line)
    out[~shape & ~orth & diag] = rgba(line, 150)
    return out


def essence_glyphs():
    """Атлас знаков (п. 4.62) — клетки 18×18, 8 в ряд, последняя — «неизвестная эссенция»; поверх атласа GenAssets."""
    specs = essence_glyph_specs()
    ess = essence_list() + [("unknown", 0x8C8272)]
    missing = [e for e, _ in ess if e not in specs]
    assert not missing, f"нет знака: {missing}"
    assert len(specs) == len(ess), sorted(set(specs) - {e for e, _ in ess})
    cols, C = 8, 18
    rows = (len(ess) + cols - 1) // cols
    atlas = np.zeros((rows * C, cols * C, 4), np.uint8)
    for i, (e, color) in enumerate(ess):
        atlas[(i // cols) * C:(i // cols + 1) * C, (i % cols) * C:(i % cols + 1) * C] = render_glyph(specs[e], color)
    Image.fromarray(atlas, "RGBA").save(RES / "textures" / "font" / "essences.png")
    OWNED.append("font/essences")
    return ess, specs


def accessory_slot_icons():
    """Силуэты пустых гнёзд аксессуаров (п. 4.63) — как силуэты брони в ванильных слотах: тёмно-серые, полупрозрачные.
    Голова — монокль на цепочке, шея — амулет на цепи, кольцо — кольцо с камнем."""
    G = GX
    shapes = {
        "accessory_head": [("+", G.ring(9.0, 7.0, 4.2, 1.4)), ("+", G.circle(4.6, 10.6, 0.7)), ("+", G.circle(3.8, 12.4, 0.7)),
                           ("+", G.circle(3.6, 14.3, 0.7)), ("+", G.line(12.2, 3.8, 13.6, 2.4, 1.2))],
        "accessory_neck": [("+", G.path([(3.0, 2.0), (5.6, 7.6), (8.0, 9.6)], 1.1)), ("+", G.path([(13.0, 2.0), (10.4, 7.6), (8.0, 9.6)], 1.1)),
                           ("+", G.poly([(8.0, 9.0), (11.0, 12.0), (8.0, 15.6), (5.0, 12.0)])), ("-", G.poly([(8.0, 11.0), (9.2, 12.2), (8.0, 13.6), (6.8, 12.2)]))],
        "accessory_ring": [("+", G.ring(8.0, 10.0, 4.4, 1.8)), ("+", G.poly([(8.0, 1.0), (10.6, 3.4), (8.0, 6.0), (5.4, 3.4)])),
                           ("-", G.poly([(8.0, 2.6), (9.0, 3.4), (8.0, 4.4), (7.0, 3.4)]))],
    }
    ss = 4
    o = (np.arange(16 * ss) + 0.5) / ss
    X, Y = np.meshgrid(o, o)
    for name, ops in shapes.items():
        inside = np.zeros(X.shape, bool)
        for op, f in ops:
            m = f(X, Y)
            inside = inside | m if op == "+" else inside & ~m
        cov = inside.reshape(16, ss, 16, ss).mean(axis=(1, 3))
        img = np.zeros((16, 16, 4), np.uint8)
        img[cov >= 0.5] = (0x37, 0x37, 0x37, 150)
        out = RES / "textures" / "gui" / (name + ".png")
        Image.fromarray(img, "RGBA").save(out)
        OWNED.append("gui/" + name)


def essence_crystals(ess, specs):
    """Кристалл эссенции (п. 4.62): серый гранёный кристалл (красится в цвет эссенции, tintindex 0) и метка-знак своей
    эссенции в правом нижнем углу (слой 1, не красится) — переопределения по свойству arcanum:essence = (номер + 1) / 64."""
    for e, color in ess:
        if e == "unknown":
            continue
        img = np.zeros((32, 32, 4), np.uint8)
        # подложка-ярлык: тёмный скруглённый квадрат с ободком в тон эссенции
        ys, xs = np.mgrid[0:32, 0:32] + 0.5
        inside = GX.rect(16.6, 16.6, 31.4, 31.4, 4.0)(xs, ys)
        rim = inside & ~GX.rect(17.6, 17.6, 30.4, 30.4, 3.2)(xs, ys)
        img[inside] = rgba(mix(0x120E0A, color, 0.18), 235)
        img[rim] = rgba(mix(0x2A2018, color, 0.55))
        g = render_glyph(specs[e], color, S=14)
        a = g[..., 3:4].astype(float) / 255
        sub = img[17:31, 17:31].astype(float)
        img[17:31, 17:31] = (g * a + sub * (1 - a)).astype(np.uint8)
        name = f"item/essence_badge_{e}"
        out = RES / "textures" / (name + ".png")
        Image.fromarray(img, "RGBA").save(out)
        OWNED.append(name)
        (RES / "models" / "item" / f"essence_crystal_{e}.json").write_text(json.dumps(
            {"parent": "minecraft:item/generated",
             "textures": {"layer0": "arcanum:item/essence_crystal", "layer1": f"arcanum:{name}"}}, indent=2) + "\n",
            encoding="utf-8", newline="\n")
    overrides = [{"predicate": {"arcanum:essence": round((i + 1) / 64 - 0.5 / 64, 6)}, "model": f"arcanum:item/essence_crystal_{e}"}
                 for i, (e, _) in enumerate(ess) if e != "unknown"]
    (RES / "models" / "item" / "essence_crystal.json").write_text(json.dumps(
        {"parent": "minecraft:item/generated", "textures": {"layer0": "arcanum:item/essence_crystal"}, "overrides": overrides},
        indent=2) + "\n", encoding="utf-8", newline="\n")


# ---------- совпадающие грани в моделях блоков (п. 4.64) ----------
# Как в GenGeo (п. 4.63): две грани элементов в одной плоскости, смотрящие в одну сторону и перекрывающиеся,
# рисуются «наперегонки» — пиксели мигают (особенно у моделей Blender, где у каждой грани свой остров текстуры).
# Перед записью модели грань меньшего элемента сдвигается на ELEM_EPS: внутрь, если элемент сидит внутри большего
# (торец ножки в столешнице), иначе наружу (накладка поверх). Считаются только грани, которые у элемента есть.
ELEM_EPS = 0.02
_ELEM_DIRS = {"north": (2, -1), "south": (2, 1), "west": (0, -1), "east": (0, 1), "down": (1, -1), "up": (1, 1)}


def _elem_rot(el):
    r = el.get("rotation")
    if not r:
        return np.eye(3), np.zeros(3)
    a = math.radians(r["angle"])
    c, s = math.cos(a), math.sin(a)
    R = {"x": [[1, 0, 0], [0, c, -s], [0, s, c]], "y": [[c, 0, s], [0, 1, 0], [-s, 0, c]],
         "z": [[c, -s, 0], [s, c, 0], [0, 0, 1]]}[r["axis"]]
    return np.array(R, float), np.array(r["origin"], float)


def _elem_faces(elements):
    out = []
    for ei, el in enumerate(elements):
        lo, hi = np.array(el["from"], float), np.array(el["to"], float)
        R, o = _elem_rot(el)
        for name in el.get("faces", {}):
            axis, side = _ELEM_DIRS[name]
            a1, a2 = [k for k in range(3) if k != axis]
            area = (hi[a1] - lo[a1]) * (hi[a2] - lo[a2])
            if area <= 1e-9:
                continue
            pts = []
            for (u, v) in ((0, 0), (1, 0), (1, 1), (0, 1)):
                q = np.zeros(3)
                q[axis] = hi[axis] if side > 0 else lo[axis]
                q[a1] = lo[a1] if u == 0 else hi[a1]
                q[a2] = lo[a2] if v == 0 else hi[a2]
                pts.append(R @ (q - o) + o)
            n = np.zeros(3)
            n[axis] = side
            out.append({"ei": ei, "axis": axis, "side": side, "n": R @ n, "pts": np.array(pts), "area": area,
                        "R": R, "o": o, "lo": lo, "hi": hi})
    return out


def _poly_overlap(n, P3, Q3):
    o = P3[0]
    u = P3[1] - o
    u = u / np.linalg.norm(u)
    v = np.cross(n, u)

    def flat(pts):
        P = [((p - o) @ u, (p - o) @ v) for p in pts]
        s = sum(P[i][0] * P[i - 1][1] - P[i - 1][0] * P[i][1] for i in range(len(P)))
        return P if s < 0 else P[::-1]

    def clip(poly, a, b):
        def inside(p):
            return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) >= -1e-9

        def cut(p, q):
            x1, y1, x2, y2, x3, y3, x4, y4 = p[0], p[1], q[0], q[1], a[0], a[1], b[0], b[1]
            den = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4)
            t = ((x1 - x3) * (y3 - y4) - (y1 - y3) * (x3 - x4)) / den
            return (x1 + t * (x2 - x1), y1 + t * (y2 - y1))
        res = []
        for i in range(len(poly)):
            cur, prev = poly[i], poly[i - 1]
            if inside(cur):
                if not inside(prev):
                    res.append(cut(prev, cur))
                res.append(cur)
            elif inside(prev):
                res.append(cut(prev, cur))
        return res
    poly, Q = flat(P3), flat(Q3)
    for k in range(len(Q)):
        if not poly:
            return 0.0
        poly = clip(poly, Q[k - 1], Q[k])
    if len(poly) < 3:
        return 0.0
    return 0.5 * abs(sum(poly[i][0] * poly[i - 1][1] - poly[i - 1][0] * poly[i][1] for i in range(len(poly))))


def coplanar_element_pairs(elements):
    fs = _elem_faces(elements)
    pairs = []
    for i in range(len(fs)):
        f = fs[i]
        d = f["n"] @ f["pts"][0]
        for j in range(i + 1, len(fs)):
            g = fs[j]
            if g["ei"] == f["ei"] or f["n"] @ g["n"] < 0.9999 or abs(g["n"] @ g["pts"][0] - d) > 1e-4:
                continue
            if _poly_overlap(f["n"], f["pts"], g["pts"]) > 0.01:
                pairs.append((f, g))
    return pairs


def separate_coplanar_elements(name, elements):
    moved = 0
    for _ in range(6):
        pairs = coplanar_element_pairs(elements)
        if not pairs:
            return moved
        done = set()
        for f, g in pairs:
            small, big = (f, g) if f["area"] <= g["area"] else (g, f)
            key = (small["ei"], small["axis"], small["side"])
            if key in done:
                continue
            done.add(key)
            el, k, side = elements[small["ei"]], small["axis"], small["side"]
            mid = small["R"] @ ((small["lo"] + small["hi"]) / 2 - small["o"]) + small["o"]
            loc = big["R"].T @ (mid - big["o"]) + big["o"]
            thick = small["hi"][k] - small["lo"][k]
            inner = bool(np.all(loc >= big["lo"] - 1e-6) and np.all(loc <= big["hi"] + 1e-6)) and thick > 4 * ELEM_EPS
            step = -ELEM_EPS if inner else ELEM_EPS
            frm, to = list(el["from"]), list(el["to"])
            if side > 0:
                to[k] = round(to[k] + step, 4)
            else:
                frm[k] = round(frm[k] - step, 4)
            el["from"], el["to"] = frm, to
            moved += 1
    left = coplanar_element_pairs(elements)
    assert not left, f"{name}: остались совпадающие грани: {len(left)}"
    return moved


def separate_all_models():
    """Проход по всем JSON-моделям с элементами (assets и исходники Blender): разводит совпадающие грани."""
    total, files = 0, 0
    for base in (RES / "models", pathlib.Path("tools/blender/src")):
        for path in sorted(base.rglob("*.json")):
            if "entity" in path.parts or "geo" in path.parts:
                continue  # модели существ и экипировки разводит GenGeo
            data = json.loads(path.read_text(encoding="utf-8"))
            els = data.get("elements")
            if not els:
                continue
            moved = separate_coplanar_elements(path.stem, els)
            if moved:
                total += moved
                files += 1
                path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + chr(10), encoding="utf-8", newline=chr(10))
    print(f"совпадающие грани: сдвинуто {total} в {files} моделях")


# ---------- значки подробнее (п. 4.64): осколки, слитки, пергамент, посох голема ----------

def shard_hd(name, pal):
    """Осколок кристалла: гранёная призма остриём вверх-вправо со сколом у основания и малый осколок рядом. Грани
    тонами: левая светлая, ребро — блик, правая в тени; остриё светлее, скол — тёмный излом."""
    ic = Icon(seed_of(name))

    def prism(x, y, s0, d, length, width, broken):
        a, w = along((x, y), s0, d)
        if a < 0 or a > length:
            return None
        tip = length * 0.72
        half = width if a < tip else width * (length - a) / (length - tip)
        if broken:  # неровный скол у основания
            half *= min(1.0, 0.55 + a / 2.2 + 0.25 * math.sin(w * 5.0))
        if abs(w) > half:
            return None
        if a > tip and abs(w) < half * 0.45:
            return 5
        if abs(w) < 0.45:
            return 5 if a > 1.2 else 4
        if w < 0:
            return 4 if abs(w) < half * 0.7 else 3
        return 2 if abs(w) < half * 0.7 else 1

    def fn(x, y):
        t = prism(x, y, (2.8, 12.6), (1, -1.0), 13.0, 2.7, True)
        if t is not None:
            return (pal, t)
        # отдельный обломок справа снизу — треугольный, гранями так же
        if poly(x, y, [(11.0, 14.6), (14.4, 13.8), (12.6, 10.8)]):
            return (pal, 4 if x < 12.4 and y < 13.6 else 2)
        return None
    ic.shape(fn)
    ic.render(name, glints=[(12, 3, 0xFFFFFF), (6, 9, 0xFFFFFF)])


def ingot_hd(name, metal, accent=None, star=False):
    """Слиток в три четверти, как ванильный: верхняя грань (светлая, с фаской), левый торец и передняя грань
    (в тени), скошенные края; на верху — клеймо: светящаяся жилка (эфирная сталь, пустота) или звёздочка."""
    ic = Icon(seed_of(name))
    top = [(2.6, 7.4), (9.4, 4.2), (13.6, 6.0), (6.8, 9.2)]
    front = [(6.8, 9.2), (13.6, 6.0), (13.8, 8.8), (7.0, 12.2)]
    side = [(2.6, 7.4), (6.8, 9.2), (7.0, 12.2), (2.8, 10.2)]

    def fn(x, y):
        if poly(x, y, top):
            # фаска по краям верха светлее
            a, w = along((x, y), (2.6, 7.4), (6.8, 1.8))
            edge = min(abs(w + 0.0), 99)
            inner = poly(x, y, [(3.6, 7.4), (9.4, 4.8), (12.4, 6.1), (6.8, 8.6)])
            return (metal, 4 if inner else 5)
        if poly(x, y, front):
            return (metal, 2 if y < 11.2 - (x - 7) * 0.48 else 1)
        if poly(x, y, side):
            return (metal, 3 if x < 6.2 else 2)
        return None
    ic.shape(fn)
    if accent is not None:
        acc = [accent] * 6
        ic.shape(lambda x, y: (acc, 5) if capsule(x, y, (5.6, 7.1), (10.6, 4.9), 0.32) else None)
    if star:
        st = [0xFFFFFF] * 6
        ic.shape(lambda x, y: (st, 5) if (abs(x - 8.3) < 0.35 and abs(y - 6.4) < 1.3) or (abs(y - 6.4) < 0.35 and abs(x - 8.3) < 1.3) else None)
    ic.render(name, glints=[(4, 7, 0xFFFFFF), (12, 6, 0xFFFFFF)])


def parchment_hd():
    """Пергамент: лист с загнутыми углами (верх слева и низ справа — оборот темнее), строки, выцветшие края,
    капля воска с оттиском."""
    ic = Icon(seed_of("parchment"))
    sheet = [(3.2, 2.4), (12.6, 1.8), (13.4, 12.6), (3.8, 14.2)]
    curl_a = [(3.2, 2.4), (6.2, 2.2), (3.4, 5.2)]
    curl_b = [(13.4, 12.6), (10.4, 13.2), (13.2, 9.8)]
    wax = ramp_of(0xB02A2A)

    def fn(x, y):
        if poly(x, y, curl_a) or poly(x, y, curl_b):
            return (PARCH, 1)
        if poly(x, y, sheet):
            if circ(x, y, 10.6, 11.2, 1.5):
                return (wax, None)
            row = (y - 4.3) % 1.9
            if 4.6 < x < 11.8 and 3.8 < y < 10.2 and row < 0.45 and (x * 1.3 + y) % 4.4 > 0.8:
                return ([0x3A2A1A] * 6, 0)
            edge = min(x - 3.4, 13.0 - x, y - 2.4, 13.8 - y)
            return (PARCH, 2 if edge < 0.7 else None)
        return None
    ic.shape(fn)
    ic.render("item/parchment", glints=[(10, 10, 0xFFD0C0)])


def golem_staff_hd():
    """Посох голема: тёмное древко с латунными кольцами и обмоткой, навершие — каменная голова голема в латунной
    оправе с синим глазом-камнем и двумя рожками."""
    ic = Icon(seed_of("golem_staff"))
    S, D = (2.2, 13.8), (1, -1)
    stone = [0x2A2A30, 0x44444C, 0x5E5E68, 0x7A7A86, 0x9898A4, 0xB8B8C4]
    eye = ramp_of(0x3A8FD8)

    def fn(x, y):
        a, w = along((x, y), S, D)
        if circ(x, y, 11.6, 4.4, 1.3):
            return (eye, 5 if circ(x, y, 11.2, 4.0, 0.5) else None)
        if ring_at(x, y, 11.6, 4.4, 1.3, 2.3):
            return (GOLD, None)
        if rrect(x, y, 9.0, 1.8, 14.2, 7.0, 1.2):
            return (stone, None)
        if capsule(x, y, (9.4, 2.4), (8.6, 0.8), 0.45) or capsule(x, y, (13.8, 2.4), (14.8, 0.9), 0.45):
            return (GOLD, None)  # рожки
        if 0 <= a <= 11.2 and abs(w) <= 0.72:
            for ab in (2.0, 7.4, 10.6):
                if abs(a - ab) < 0.34:
                    return (BRASS, None)
            if 3.4 < a < 6.4:
                return (LEATHER, 1 if ((a * 1.7 - w) % 1.0) < 0.3 else None)
            return (HANDLE, None)
        if -0.8 <= a < 0 and abs(w) <= 0.4:
            return (BRASS, None)
        return None
    ic.shape(fn)
    ic.render("item/golem_staff", glints=[(10, 3, 0xFFFFFF)])


def items_hd():
    """Переписывает слабые значки после items_metal / misc_icons (значки 32×32)."""
    for name, metal, acc, star in (("item/ether_steel_ingot", ETHER_STEEL, 0x7FE0FF, False), ("item/void_matter_ingot", VOID, 0xD070FF, False),
                                   ("item/starsilver_ingot", STARSILVER, None, True)):
        ingot_hd(name, metal, acc, star)
    for e, c in SHARDITE.items():
        shard_hd(f"item/{e}_shard", ramp_from(c))
    shard_hd("item/silent_shard", [0x1A1A22, 0x34343E, 0x50505C, 0x70707C, 0x9A9AA6, 0xC8C8D2])
    parchment_hd()
    golem_staff_hd()


def chest_and_emitter():
    """Сундук потерь — корпус, выступающая крышка, железные полосы, лапы и замок; излучатель луча — латунная оправа
    и выступающая светящаяся линза (п. 4.43)."""
    m = Model({"particle": "arcanum:block/loss_chest_side", "side": "arcanum:block/loss_chest_side",
               "top": "arcanum:block/loss_chest_top", "iron": "arcanum:block/focus_forge_side", "rune": "arcanum:block/lock_pedestal_top",
               "bone": "minecraft:block/bone_block_side"})
    # Силуэт (п. 4.49): короб, выпуклая ступенчатая крышка, железные полосы, рунный замок, череп на крышке.
    m.box((1.5, 1, 1.5), (14.5, 9, 14.5), {f: "side" for f in SIDES} | {"up": "top", "down": "top"})
    m.box((1, 9, 1), (15, 12, 15), {f: "side" for f in SIDES} | {"up": "top", "down": "top"})
    m.box((1.5, 12, 1.5), (14.5, 13.5, 14.5), {f: "side" for f in SIDES} | {"up": "top"}, faces=SIDES + ("up",))
    m.box((3, 13.5, 1.5), (13, 14.5, 14.5), {f: "side" for f in SIDES} | {"up": "top"}, faces=SIDES + ("up",))
    for (x, z) in ((1, 1), (13, 1), (1, 13), (13, 13)):
        m.box((x, 0, z), (x + 2, 1, z + 2), "iron", cull=("down",))
    for x in (3.5, 11.5):
        m.box((x, 1, 1.25), (x + 1, 9, 14.75), "iron", faces=SIDES)
        m.box((x, 9, 0.75), (x + 1, 12.25, 15.25), "iron", faces=SIDES + ("up",))
        m.box((x, 12.25, 1.25), (x + 1, 13.75, 14.75), "iron", faces=SIDES + ("up",))
    m.box((0.75, 8.75, 0.75), (15.25, 9.5, 15.25), "iron", faces=SIDES + ("down",))
    m.box((6.25, 6.5, 0.5), (9.75, 11, 1.25), "iron")
    arcane_rune(m, (6.75, 7.25, 0.25), (9.25, 10.25, 0.5), "violet")
    m.box((6.5, 14.5, 6.5), (9.5, 16.5, 9.5), "bone")
    m.box((7, 14.5, 6.25), (9, 15, 6.5), "bone")
    glow_box(m, (6.9, 15.4, 6.35), (7.6, 15.9, 6.5), arcane_key(m, "violet"))
    glow_box(m, (8.4, 15.4, 6.35), (9.1, 15.9, 6.5), arcane_key(m, "violet"))
    arcane_motes(m, "violet", 2, above=0.5)
    m.write("loss_chest")
    m = Model({"particle": "arcanum:block/beam_emitter", "front": "arcanum:block/beam_emitter",
               "side": "arcanum:block/steadfast_masonry", "brass": "arcanum:block/crucible_brass", "lens": "arcanum:block/beam_receiver_lit"})
    m.box((0, 0, 0), (16, 16, 16), {f: ("front" if f == "north" else "side") for f in SIDES + ("up", "down")}, cull=SIDES + ("up", "down"))
    for a, b in ((5.4, 3.2), (4.6, 4.6), (3.2, 5.4)):
        m.box((8 - a, 8 - b, -1.2), (8 + a, 8 + b, 0), "brass", faces=("north", "east", "west", "up", "down"))
    lens = len(m.elements)
    m.box((5.6, 5.6, -1.8), (10.4, 10.4, -1.2), "lens", faces=("north", "east", "west", "up", "down"), shade=False)
    m.elements[lens]["neoforge_data"] = dict(GLOW)
    m.write("beam_emitter")


# ---------- Оружие и броня на GeckoLib (п. 4.51) ----------
# Кубики, как у мобов; исходники — в формате моделей мобов (Java-оси, их же читают GenGeo и запекание затенения
# entity_ao), но в tools/geo_src/: в игру идут geo/item|armor/*.geo.json и ключевые кадры animations/…, их пишет
# tools/GenGeo.py. Текстуры — textures/geo/<имя>.png и _glow.png: вне атласа блоков, GeckoLib берёт их по пути.
# Части задаются в «верхних» координатах, как в Bedrock: y вверх (у предметов — от рукояти, у брони — от земли),
# лицевая сторона — −z, всё абсолютно; GP переводит их в относительные Java-оси. Части с floating двигает анимация
# (кольца знаков, парящие кристаллы, искры) — затенение под них не запекается.

GEO_SRC = pathlib.Path("tools/geo_src")
EC, VC = 0x7FE0FF, 0xD070FF  # свечение Эфирной стали и Пустоты
GEAR_LEATHER = [0x140A06, 0x281610, 0x3E2418, 0x563422, 0x70462E, 0x8A5A3C]
VOID_SILVER = [0x241C34, 0x40345A, 0x625482, 0x8A7CAE, 0xB4A8D6, 0xE0D8F6]
VOID_CLOTH = [0x07050C, 0x110C1C, 0x1C142C, 0x281E3E, 0x382A54, 0x4A3A6C]
VOID_CRYSTAL = [0x0A0414, 0x1C0C34, 0x341858, 0x52287E, 0x7A40AA, 0xA868D6]
SOLE = [0x120806, 0x22120C, 0x341C12, 0x46281A, 0x583422, 0x6A402C]


def gbox(lo, hi, role, inflate=0.0, mirror=False):
    return (tuple(round(v, 3) for v in lo), tuple(round(v, 3) for v in hi), role, inflate, mirror)


class GP:
    """Часть снаряжения: имя кости, точка поворота и коробки — в «верхних» абсолютных координатах."""

    def __init__(self, name, pivot, boxes=(), children=(), rot=(0, 0, 0), floating=False):
        self.name, self.pivot, self.boxes = name, tuple(round(v, 3) for v in pivot), list(boxes)
        self.children, self.rot, self.floating = list(children), rot, floating

    def epart(self, parent=None):
        px, py, pz = self.pivot
        pj = (px, 24 - py, pz)
        rel = pj if parent is None else tuple(round(a - b, 3) for a, b in zip(pj, parent))
        cubes = [ECube((round(lo[0] - pj[0], 3), round(24 - hi[1] - pj[1], 3), round(lo[2] - pj[2], 3)),
                       tuple(round(h - l, 3) for l, h in zip(lo, hi)), role, inf, mir, box=(lo, hi))
                 for lo, hi, role, inf, mir in self.boxes]
        e = EPart(self.name, rel, cubes, rot=self.rot, children=[c.epart(pj) for c in self.children])
        e.floating = self.floating
        return e


def mirror_x(boxes):
    """Те же коробки по другую сторону (x → −x) с зеркальной развёрткой."""
    return [gbox((-hi[0], lo[1], lo[2]), (-lo[0], hi[1], hi[2]), role, inf, not mir) for lo, hi, role, inf, mir in boxes]


def mirror_gp(gp, name):
    return GP(name, (-gp.pivot[0], gp.pivot[1], gp.pivot[2]), mirror_x(gp.boxes),
              [mirror_gp(c, c.name.replace("_r", "_l")) for c in gp.children],
              rot=(gp.rot[0], -gp.rot[1], -gp.rot[2]), floating=gp.floating)


def orbit(name, center, r, n, size=1.0, height=None, role="glyph", rot=(0, 0, 0), phase=0.0):
    """n светящихся знаков по кругу радиуса r вокруг вертикали через center; кость вращает анимация."""
    cx, cy, cz = center
    h, hy = size / 2, (height or size) / 2
    boxes = []
    for i in range(n):
        a = 2 * math.pi * (i / n + phase)
        x, z = cx + r * math.cos(a), cz + r * math.sin(a)
        boxes.append(gbox((x - h, cy - hy, z - h), (x + h, cy + hy, z + h), role))
    return GP(name, center, boxes, rot=rot, floating=True)


def spark(name, at, size=0.5, role="spark"):
    x, y, z = at
    h = size / 2
    return GP(name, at, [gbox((x - h, y - h, z - h), (x + h, y + h, z + h), role)], floating=True)


def float_crystal(name, at, w=1.0, h=2.0, role="gem", tip="gem"):
    """Парящий кристалл: тело и два острия (вверх и вниз)."""
    x, y, z = at
    a, b = w / 2, w / 4
    return GP(name, at, [gbox((x - a, y - h / 2, z - a), (x + a, y + h / 2, z + a), role),
                         gbox((x - b, y + h / 2, z - b), (x + b, y + h / 2 + w * 0.75, z + b), tip),
                         gbox((x - b, y - h / 2 - w * 0.5, z - b), (x + b, y - h / 2, z + b), tip)], floating=True)


# --- Кисти снаряжения (рисуют в полном разрешении: K текселей на единицу модели) ---

def bevel_at(X, Y, x, y, w, h, K):
    """Фаска (п. 4.65): светлая кромка сверху/слева и тёмная снизу/справа шириной в пиксель модели (K текселей),
    только по стороне от 3 пикселей. Кромка в тексель на грани в пиксель давала шахматку «светлый/тёмный» —
    без мипмапов она мерцала."""
    lx, ly = X - x * K, Y - y * K
    light = (h >= 3 and ly < K) or (w >= 3 and lx < K)
    dark = not light and ((h >= 3 and ly >= (h - 1) * K) or (w >= 3 and lx >= (w - 1) * K))
    return light, dark


def px_loop(t, x, y, w, h):
    K = t.k
    for Y in range(y * K, (y + h) * K):
        for X in range(x * K, (x + w) * K):
            yield X, Y, (X - x * K) / max(1, w * K - 1), (Y - y * K) / max(1, h * K - 1)


def plate3d(pal, tone=2, fn=None):
    """Латы из многих брусков (п. 4.103): ровный металл без фаски на каждой грани (у polished на мелких гранях
    свет-тень фасок шли пятнами), объём — светотенью по телу fn(X, Y, Z) и вертикальным бликом."""
    flat = polished(pal, tone, bevel=False)
    fn = fn or (lambda X, Y, Z: np.ones_like(X))
    return layered(flat, shade3d(fn))


def polished(pal, tone=3, bevel=True):
    """Шлифованный металл снаряжения: ровный тон с переливом сверху вниз, светлая фаска сверху и слева, тёмная
    снизу и справа, тонкие продольные риски. Общая кисть мобов (surface) на контрастной палитре стали давала
    пятна «камуфляжа» — для пластин и клинков нужен чистый металл."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        base = tone + (1 if face == "up" else 0)  # низ — как бока (п. 4.65)
        base = max(1, min(len(pal) - 2, base))
        X0, Y0, X1, Y1 = x * K, y * K, (x + w) * K - 1, (y + h) * K - 1
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            c = mix(pal[base], pal[base + 1], 0.35 * (1 - fy)) if fy < 0.5 else mix(pal[base], pal[base - 1], 0.4 * (fy - 0.5))
            light, dark = bevel_at(X, Y, x, y, w, h, K) if bevel else (False, False)
            if light:
                c = pal[min(len(pal) - 1, base + 2)]
            elif dark:
                c = pal[base - 1]
            t.fput(X, Y, c)
    return brush


def blade_brush(pal):
    """Клинок: шлифованная сталь, заточенные светлые кромки по краям широких граней, торцы — сама кромка."""
    base = polished(pal, 4)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        K = t.k
        if face in ("front", "back"):
            for Y in range(y * K, (y + h) * K):
                for X, c in ((x * K, pal[5]), ((x + w) * K - 1, pal[5]), (x * K + 1, None), ((x + w) * K - 2, None)):
                    t.fput(X, Y, c if c is not None else mix(t.fget(X, Y), pal[4], 0.55))
        elif face in ("left", "right"):
            for X, Y, fx, fy in px_loop(t, x, y, w, h):
                t.fput(X, Y, pal[5] if ((Y // K) % 3) else pal[4])
    return brush


def rune_strip(color, dark=0x0A1620):
    """Дол с рунами (п. 4.65): тёмный жёлоб, по его оси — светящиеся знаки в целый пиксель модели (2×2 текселя):
    штрих, штрих, просвет, точка… Прежние ряды чёрточек в полпикселя с выпадающими точками мерцали, как помехи."""
    pattern = (1, 1, 0, 1, 0, 1, 1, 1, 0, 1, 0, 0)

    def brush(face, t, g, x, y, w, h, rnd):
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            t.fput(X, Y, dark)
        if w < 1 or h < 1:
            return
        bright = mix(color, 0xFFFFFF, 0.35)
        start = rnd.randrange(len(pattern))
        if h >= w:
            cx = x + (w - 1) // 2
            for i, yy in enumerate(range(y, y + h)):
                if pattern[(start + i) % len(pattern)]:
                    t.put(cx, yy, bright if i % 4 == 0 else color)
                    g.put(cx, yy, bright if i % 4 == 0 else color)
        else:
            cy = y + (h - 1) // 2
            for i, xx in enumerate(range(x, x + w)):
                if pattern[(start + i) % len(pattern)]:
                    t.put(xx, cy, bright if i % 4 == 0 else color)
                    g.put(xx, cy, bright if i % 4 == 0 else color)
    return brush


def gem_brush(color):
    """Камень с гранями (п. 4.65): блик в верхнем левом углу, тень в нижнем правом — по пикселям модели; камень
    меньше 2×2 пикселей — ровного цвета (градиент по текселям давал на нём шахматку). Весь светится."""
    light, dark = mix(color, 0xFFFFFF, 0.6), mix(color, 0x000000, 0.3)

    def brush(face, t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                if w >= 2 and h >= 2:
                    sv = (xx - x) / max(1, w - 1) + (yy - y) / max(1, h - 1)
                    c = light if sv < 0.5 else dark if sv > 1.5 else color
                else:
                    c = mix(color, 0xFFFFFF, 0.25) if face == "up" else color
                t.put(xx, yy, c)
                g.put(xx, yy, c)
    return brush


def moon_gem_brush(color, glow=0.45):
    """Лунный камень (п. 4.109): как gem_brush, но свечение — доля цвета. Слой свечения прибавляется к освещённому
    камню (RenderType.eyes), и бледный камень с полным свечением становился белым пятном."""
    base = gem_brush(color)

    def brush(face, t, g, x, y, w, h, rnd):
        class Dim:
            def put(self, xx, yy, c):
                g.put(xx, yy, mix(c, 0x000000, 1.0 - glow))
        base(face, t, Dim(), x, y, w, h, rnd)
    return brush


def wrap_brush(pal):
    """Кожаная обмотка рукояти: косые витки и тёмные швы."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            if face in ("up", "down"):
                t.fput(X, Y, pal[2])
                continue
            # п. 4.107: витки — ряды поперёк рукояти (светлый, средний, тёмный шов); косые витки на узких гранях
            # круглой рукояти рассыпались в шахматку
            sv = (Y // K) % 3
            c = pal[4] if sv == 0 else pal[3] if sv == 1 else pal[1]
            t.fput(X, Y, c)
    return brush


def veins(color, dense=6):
    """Жилы Пустоты (п. 4.65): ломаные светящиеся трещины в целый пиксель модели, связные, только на гранях от 3×3.
    Прежние одиночные точки в полпикселя рассыпались по всем граням и мерцали."""
    def fn(t, g, x, y, w, h, rnd):
        if w < 3 or h < 3:
            return
        glow = mix(color, 0x000000, 0.2)
        for _ in range(max(1, w * h // (dense * 4))):
            cx, cy = x + rnd.randrange(1, w - 1), y + rnd.randrange(1, h - 1)
            for _ in range(rnd.randint(3, 5)):
                if x <= cx < x + w and y <= cy < y + h:
                    t.put(cx, cy, color)
                    g.put(cx, cy, glow)
                cx += rnd.choice((-1, 0, 1))
                cy += rnd.choice((-1, 1))
    return fn


def engraving(color):
    """Гравированная руна посередине грани (п. 4.65): светящийся знак — стержень и шеврон — в целый пиксель модели."""
    def fn(t, g, x, y, w, h, rnd):
        if w < 3 or h < 3:
            return
        cx, cy = x + w // 2, y + h // 2
        r = max(1, min(w, h) // 2 - 1)
        pts = {(cx, cy + dy) for dy in range(-r, r + 1)} | {(cx + d, cy - r + abs(d)) for d in (-1, 1)}
        for (px_, py_) in pts:
            if x <= px_ < x + w and y <= py_ < y + h:
                t.put(px_, py_, color)
                g.put(px_, py_, color)
    return fn


def cloth_brush(pal):
    """Ткань: без фаски, вертикальные складки, тень к низу."""
    base = surface(pal, 1, 2, bevel=False)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face in ("front", "back", "left", "right"):
            K = t.k
            for X in range(x * K, (x + w) * K):
                if (X - x * K) % (3 * K) == 0:
                    for Y in range(y * K, (y + h) * K):
                        t.fput(X, Y, mix(t.fget(X, Y), pal[0], 0.45))
    return brush


def hood_brush(pal, eye):
    """Капюшон: снаружи ткань, спереди — тёмный провал с двумя светящимися глазами."""
    cloth = cloth_brush(pal)

    def brush(face, t, g, x, y, w, h, rnd):
        cloth(face, t, g, x, y, w, h, rnd)
        if face != "front":
            return
        K = t.k
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            if 0.12 < fx < 0.88 and fy > 0.18:
                t.fput(X, Y, 0x050308 if fy > 0.3 else 0x0C0814)
        ey = int((y + h * 0.45) * K)
        for ex in (int((x + w * 0.33) * K), int((x + w * 0.62) * K)):
            for dx in range(K):
                for dy in range(K):
                    t.fput(ex + dx, ey + dy, eye)
                    g.fput(ex + dx, ey + dy, eye)
    return brush


def big_only(fn, w0=6, h0=5):
    """Деталь только на крупных гранях: на мелких швы и заклёпки превращались в рябь."""
    def g(t, gl, x, y, w, h, rnd):
        if w >= w0 and h >= h0:
            fn(t, gl, x, y, w, h, rnd)
    return g


def plate(pal, joint=None, rune=None, tone=3):
    """Пластина брони: шлифованный металл; швы и заклёпки — только на крупных гранях; руна — светящаяся гравировка."""
    soft = [pal[0], mix(pal[tone - 1], pal[tone], 0.5)] + list(pal[2:])
    parts = [polished(pal, tone), on_faces(("front", "back", "left", "right"), big_only(seams(soft), 8, 6))]
    if joint:
        parts.append(on_faces(("front", "back", "left", "right"), big_only(rivets(joint, 4))))
    if rune:
        parts.append(on_faces(("front",), engraving(rune)))
    return layered(*parts)


def ether_skin():
    return Skin({
        "*": plate(ETHER_STEEL, BRASS),
        "blade": blade_brush(ETHER_STEEL),
        "head": plate(ETHER_STEEL, None, EC),
        "edge": blade_brush(ETHER_STEEL),
        "fuller": polished(ETHER_STEEL, 1),   # п. 4.107: дол — тёмный жёлоб без светящегося пунктира
        "rune": rune_strip(EC),
        "trim": polished(BRASS, 3),
        "guard": layered(polished(BRASS, 3), on_faces(("front", "back"), engraving(EC))),
        "grip": wrap_brush(GEAR_LEATHER),
        "handle": layered(surface(HANDLE, 1, 2), on_faces(ALL_FACES, grain(HANDLE))),
        "gem": gem_brush(EC),
        "glyph": glow_fill(EC, 0xE8FFFF),
        "spark": glow_fill(0xE8FFFF),
        # броня (п. 4.59): сталь голубовато-серая, без почти белого верхнего тона — под солнцем он выходил кремовым
        "metal": plate(ARMOR_STEEL, BRASS),
        "metal_rune": plate(ARMOR_STEEL, BRASS, EC),
        "slit": surface([0x020204, 0x06060A, 0x0C0C12, 0x14141C, 0x1C1C26, 0x262632], 1, 2, bevel=False),
        "sole": surface(SOLE, 1, 2),
    })


def void_skin():
    dark = layered(polished(VOID, 2), on_faces(ALL_FACES, veins(VC)))
    return Skin({
        "*": dark,
        "blade": layered(blade_brush(VOID), on_faces(("front", "back"), veins(VC, 4))),
        "head": layered(plate(VOID, None, VC, tone=2), on_faces(ALL_FACES, veins(VC))),
        "edge": blade_brush(VOID_SILVER),
        "fuller": rune_strip(VC, 0x0A0414),
        "core": glow_fill(VC, mix(VC, 0xFFFFFF, 0.5)),
        "thread": glow_fill(mix(VC, 0x000000, 0.15)),
        "rune": rune_strip(VC, 0x0A0414),
        "trim": polished(VOID_SILVER, 3),
        "guard": layered(polished(VOID_SILVER, 3), on_faces(("front", "back"), engraving(VC))),
        "grip": wrap_brush([0x06040A, 0x100A18, 0x1C1228, 0x2A1C3A, 0x3A2A50, 0x4C3A66]),
        "handle": layered(surface(VOID, 1, 2), on_faces(ALL_FACES, veins(VC, 10))),
        "gem": gem_brush(VC),
        "shard": layered(surface(VOID_CRYSTAL, 2, 4), on_faces(ALL_FACES, veins(mix(VC, 0xFFFFFF, 0.3), 3))),
        "glyph": glow_fill(VC, 0xF4E0FF),
        "spark": glow_fill(0xF4E0FF),
        "metal": layered(plate(VOID, VOID_SILVER, tone=2), on_faces(ALL_FACES, veins(VC, 10))),
        "mantle": layered(plate(VOID, VOID_SILVER, tone=2), on_faces(ALL_FACES, veins(VC, 10))),
        "cloth": cloth_brush(VOID_CLOTH),
        "cape": cloth_brush(VOID_CLOTH),
        "hood": hood_brush(VOID_CLOTH, VC),
        "wrap": layered(cloth_brush(VOID_CLOTH), lambda face, t, g, x, y, w, h, rnd: [
            t.put(xx, yy, VOID_SILVER[2]) for yy in range(y, y + h) for xx in range(x, x + w) if (yy - y) % 2 == 1 and face != "up"]),
        "rift": gem_brush(VC),
        "rune_band": glow_fill(VC, mix(VC, 0xFFFFFF, 0.4)),
        "shade": surface([0x010002, 0x030106, 0x06030A, 0x0A050F, 0x0E0814, 0x120A1A], 1, 2, bevel=False),
        "sole": surface(SOLE, 1, 2),
    })


def clean_plate(pal, tone=3, rivet=None, rune=None):
    """Чистая пластина брони (п. 4.60): ровный перелив сверху вниз, светлая фаска сверху-слева, тёмная снизу-справа —
    без рисок, швов и ряби; заклёпки — по одной в углах крупных граней, руна — светящаяся гравировка спереди."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        base = max(1, min(len(pal) - 2, tone + (1 if face == "up" else 0)))  # низ — как бока (п. 4.65)
        X0, Y0, X1, Y1 = x * K, y * K, (x + w) * K - 1, (y + h) * K - 1
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            c = mix(pal[base], pal[base + 1], 0.3 * (1 - 2 * fy)) if fy < 0.5 else mix(pal[base], pal[base - 1], 0.35 * (2 * fy - 1))
            light, dark = bevel_at(X, Y, x, y, w, h, K)
            if light:
                c = mix(c, pal[min(len(pal) - 1, base + 2)], 0.6)
            elif dark:
                c = mix(c, pal[base - 1], 0.6)
            t.fput(X, Y, c)
        if rivet and face in ("front", "back", "left", "right") and w >= 4 and h >= 4:
            for (RX, RY) in ((X0 + K, Y0 + K), (X1 - 2 * K + 1, Y0 + K), (X0 + K, Y1 - 2 * K + 1), (X1 - 2 * K + 1, Y1 - 2 * K + 1)):
                for dy in range(K):
                    for dx in range(K):
                        t.fput(RX + dx, RY + dy, rivet[-2] if dx + dy == 0 else rivet[3] if dx + dy < K else rivet[2])
    parts = [brush]
    if rune:
        parts.append(on_faces(("front",), engraving(rune)))
    return layered(*parts)


def clean_cloth(pal, tone=2):
    """Чистая ткань (п. 4.60): к низу темнее, редкие мягкие складки, без бугорков."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        base = max(1, min(len(pal) - 2, tone + (1 if face == "up" else 0)))  # низ — как бока (п. 4.65)
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            c = mix(pal[base + 1], pal[base], min(1.0, fy * 1.6)) if face not in ("up", "down") else pal[base]
            if fy > 0.65 and face not in ("up", "down"):
                c = mix(c, pal[base - 1], (fy - 0.65) * 1.4)
            if face not in ("up", "down") and w >= 3 and ((X - x * K) // K) % 4 == 2:
                c = mix(c, pal[base - 1], 0.3)
            t.fput(X, Y, c)
    return brush


def sole_plate(pal, tone=2):
    """Подошва (п. 4.65): пластина как у брони, снизу — протектор: поперечные рёбра через пиксель модели, светлее
    желобков. Прежняя подошва снизу была почти чёрной — это и видно, когда персонаж над головой или прыгает."""
    plate_brush = clean_plate(pal, tone + 1)

    def tread(t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                if (yy - y) % 2 == 1 and 0 < xx - x < w - 1:
                    t.put(xx, yy, pal[max(1, tone)])
    return layered(plate_brush, on_faces(("down",), tread))


def ether_armor_skin():
    """Броня Эфирной стали — чистые пластины (п. 4.60); камни, знаки и прорези — как у оружия."""
    sk = ether_skin()
    plate_b = clean_plate(ARMOR_STEEL, 3, rivet=BRASS)
    sk.brushes.update({"*": plate_b, "metal": plate_b, "metal_rune": clean_plate(ARMOR_STEEL, 3, rivet=BRASS, rune=EC),
                       # п. 4.71: прорези забрала светятся, табард — синее сукно
                       "eye": glow_fill(mix(EC, 0x000000, 0.25), EC),
                       "slit": flat_dark(0x05070B),  # п. 4.77: смотровая щель и отдушины поднятого забрала
                       "tabard": clean_cloth([0x060C1C, 0x0C1830, 0x14264A, 0x1E3666, 0x2C4C88, 0x3E66AA], 2),
                       # п. 4.73: стёганый поддоспешник — синее сукно с ромбами стёжки; кожаные ремни и пояс
                       "gambeson": layered(clean_cloth([0x081022, 0x10203C, 0x1A3058, 0x264474, 0x345A92, 0x4A74AE], 2),
                                           lambda face, t, g, x, y, w, h, rnd: [
                                               t.put(xx, yy, mix(t.get(xx, yy), 0x050A16, 0.45))
                                               for yy in range(y, y + h) for xx in range(x, x + w)
                                               if face not in ("up", "down") and ((xx - x + yy - y) % 4 == 0 or (xx - x - (yy - y)) % 4 == 0)]),
                       "leather": clean_plate(GEAR_LEATHER, 3),
                       "trim": clean_plate(BRASS, 3), "sole": sole_plate(ARMOR_STEEL, 2),
                       "liner": clean_cloth([0x06070A, 0x0C0E14, 0x14161E, 0x1C1F2A, 0x262A36, 0x323644], 2)})
    return sk


def face_shade_brush():
    """Тень капюшона на лице (п. 4.72): почти чёрный фиолетовый, полупрозрачный — у козырька гуще всего, по краям
    гуще, к низу и середине тает до нуля; только лицевая грань, остальные прозрачны. Альфа — по пикселю модели."""
    def brush(face, t, g, x, y, w, h, rnd):
        if face != "front":
            return
        for yy in range(y, y + h):
            fy = (yy - y + 0.5) / h
            for xx in range(x, x + w):
                fx = abs((xx - x + 0.5) / w - 0.5) * 2
                a = max(0.0, 0.8 - 1.35 * fy) + max(0.0, fx - 0.6) * 1.1 * (1 - 0.7 * fy)
                a = min(0.82, a)
                if a >= 0.05:
                    t.put(xx, yy, 0x07030E, int(round(a * 255)))
    return brush


def void_armor_skin():
    """Мантия Пустоты — чистая ткань (п. 4.60, 4.70): жилы Пустоты редкие и только спереди и сзади на пелерине;
    подвёрнутый край капюшона светлее, шов и пояс — с серебром."""
    sk = void_skin()
    mantle_pal = [0x0C0816, 0x1A1230, 0x2A1E48, 0x3E2E64, 0x564284, 0x7660A8]
    cloth = clean_cloth(VOID_CLOTH, 2)
    silver = [0x2A2238, 0x433A58, 0x605476, 0x807498, 0x9E94B6, 0xC0B8D4]
    sk.brushes.update({"*": cloth, "cloth": cloth, "cape": cloth, "hood": cloth,
                       "brim": clean_cloth(mantle_pal, 3),
                       "pelerine": layered(clean_cloth(mantle_pal, 2), on_faces(("front", "back"), veins(VC, 60))),
                       "seam": clean_plate(silver, 3),
                       "tunic": clean_cloth([0x040208, 0x08050E, 0x0E0918, 0x140E22, 0x1C142E, 0x261C3C], 2),
                       "face_shade": face_shade_brush(),
                       "sash": layered(clean_cloth(VOID_CLOTH, 3), lambda face, t, g, x, y, w, h, rnd: [
                           t.put(xx, yy, silver[2]) for yy in range(y, y + h) for xx in range(x, x + w)
                           if (xx - x) % 3 == 1 and face not in ("up", "down")]),
                       "mantle": layered(clean_plate(mantle_pal, 3, rivet=VOID_SILVER), on_faces(("front", "back"), veins(VC, 60))),
                       "trim": clean_plate([0x2A2238, 0x433A58, 0x605476, 0x807498, 0x9E94B6, 0xC0B8D4], 3),
                       "wrap": layered(clean_cloth(VOID_CLOTH, 2), lambda face, t, g, x, y, w, h, rnd: [
                           t.put(xx, yy, VOID_SILVER[1]) for yy in range(y, y + h) for xx in range(x, x + w)
                           if (yy - y) % 2 == 1 and face not in ("up", "down")]),
                       # подошва — тёмный фиолетовый металл (п. 4.63): коричневая кожа на чёрно-фиолетовых латах читалась дырой
                       "sole": sole_plate([0x08050C, 0x1A1228, 0x2A2040, 0x3A2E56, 0x4C3E6E, 0x625488], 2),
                       "liner": clean_cloth([0x040208, 0x08050E, 0x0E0918, 0x140E22, 0x1C142E, 0x261C3C], 2)})
    return sk


def gear_model(name, parts, skin, tw, th):
    entity_model(name, [p.epart() for p in parts], {name: skin}, tw, th, out_dir=GEO_SRC, tex_dir="geo")


# --- Оружие и инструменты: рукоять в начале координат, клинок или боёк — вверх (+y), лицо клинка — к −z ---

def ring_y(y0, y1, r, role="trim"):
    """Кольцо (поясок) вокруг рукояти: квадратное сечение полушириной r."""
    return gbox((-r, y0, -r), (r, y1, r), role)


def lerp_pts(pts, v):
    """Ломаная (x, y): значение y в точке v (п. 4.107) — профили клинков и лезвий."""
    if v <= pts[0][0]:
        return pts[0][1]
    for (a, fa), (b, fb) in zip(pts, pts[1:]):
        if v <= b:
            return fa + (fb - fa) * (v - a) / max(1e-6, b - a)
    return pts[-1][1]


def strips_y(y0, y1, step, xs, z, role, zc=0.0):
    """Профиль по высоте (п. 4.107): полосы высотой ≈ step, у каждой (x0, x1) = xs(середина) — клинок, штык, лезвие
    сужаются и закругляются плавно, ступенями мельче пикселя. xs может вернуть число w — тогда (−w, w); None или
    узкая полоса — пропуск. z — полутолщина (число или функция от y)."""
    out = []
    n = max(1, round((y1 - y0) / step))
    for i in range(n):
        a, b = y0 + (y1 - y0) * i / n, y0 + (y1 - y0) * (i + 1) / n
        r = xs((a + b) / 2)
        if r is None:
            continue
        x0, x1 = (-r, r) if not isinstance(r, tuple) else r
        if x1 - x0 < 0.12:
            continue
        d = z((a + b) / 2) if callable(z) else z
        out.append(gbox((x0, a, zc - d), (x1, b, zc + d), role))
    return out


def strips_x(x0, x1, step, ys, z, role):
    """Профиль вбок (п. 4.107): вертикальные полосы по x, у каждой (низ, верх) = ys(середина) — изогнутые крылья
    гарды, плечи кирки, обух; к концу тоньше. z — полутолщина (число или функция от x)."""
    out = []
    n = max(1, round(abs(x1 - x0) / step))
    for i in range(n):
        a, b = sorted((x0 + (x1 - x0) * i / n, x0 + (x1 - x0) * (i + 1) / n))
        lo, hi = ys((a + b) / 2)
        if hi - lo < 0.12:
            continue
        d = z((a + b) / 2) if callable(z) else z
        out.append(gbox((a, lo, -d), (b, hi, d), role))
    return out


def blade_layers(y0, y1, w, core_d, edge_d, bevel=0.6, step=0.5, role="blade", edge="edge"):
    """Клинок в сечении (п. 4.107): толстая середина и тонкие заточенные кромки по всей ширине — профиль w(y)."""
    return (strips_y(y0, y1, step, lambda y: w(y) - bevel if w(y) - bevel > 0.12 else None, core_d, role)
            + strips_y(y0, y1, step, w, edge_d, edge))


def cabochon(x, y, z0, z1, r, role, ry=None):
    """Камень-кабошон на грани, смотрящей к зрителю (−z) или от него: круглый (round_xy)."""
    return round_xy(x, y, z0, z1, r, r if ry is None else ry, role, st=0.03)


def shard3d(x, y, z, s, h, role):
    """Парящий кристалл или осколок (п. 4.107): ромб из пяти круглых ярусов — узко, шире, широко, шире, узко.
    Ромб из трёх ярусов на оружии читался крестиком «+»."""
    out = []
    for k, (wf, a, b) in enumerate(((0.3, 0.78, 1.32), (0.62, 0.3, 0.82), (1.0, -0.34, 0.34), (0.62, -0.82, -0.3), (0.3, -1.32, -0.78))):
        w = s * wf
        out += round4((x - w, y + h * a, z - w), (x + w, y + h * b, z + w), role, st=0.02 + 0.006 * k)
    return out


def hilt_grip(top=3.0):
    """Рукоять меча (п. 4.107): круглая обмотка и два латунных пояска по краям."""
    return (round4((-0.95, -3.6, -0.95), (0.95, top, 0.95), "grip")
            + round4((-1.22, -3.95, -1.22), (1.22, -3.35, 1.22), "trim", st=0.03)
            + round4((-1.22, top - 0.3, -1.22), (1.22, top + 0.25, 1.22), "trim", st=0.03))


ETHER_BLADE = [(6.0, 1.55), (7.7, 1.55), (8.1, 2.4), (12.5, 2.6), (19.0, 2.2), (22.0, 1.85), (24.4, 1.42), (26.2, 1.0),
               (27.5, 0.58), (28.4, 0.2)]
VOID_BLADE = [(6.6, 2.3), (12.0, 2.45), (18.5, 2.05), (22.5, 1.6), (25.5, 1.05), (27.6, 0.5), (28.6, 0.15)]


def sword_parts(void):
    """Меч (п. 4.57, круглее — п. 4.107): навершие-шар с камнем, круглая обмотка с поясками, гарда — овал с камнем
    и изогнутыми вверх крыльями с шариками на концах; клинок сужается плавно (полосы по полпикселя), в сечении —
    толстая середина и тонкие заточенные кромки, у основания — рикассо и язычок гарды; дол с рунами.
    Пустота — свой силуэт (п. 4.107): изогнутый клинок-серп из четырёх парящих обломков на светящейся нити, зубцы на
    обухе, несимметричная гарда (коготь к кромке, шип с обуха), навершие — осколок."""
    hilt = hilt_grip()
    if not void:
        hilt += sphere(0, -5.05, 0, 1.5, "trim")                                   # навершие — шар
        hilt += round4((-0.55, -7.0, -0.55), (0.55, -6.3, 0.55), "trim", st=0.03)  # капля под шаром
        hilt += round4((-1.55, 3.25, -1.55), (1.55, 3.95, 1.55), "trim", st=0.04)  # муфта
        hilt += round_xy(0, 4.95, -1.45, 1.45, 2.75, 1.15, "guard", st=0.04)      # сердце гарды — овал
        wing = strips_x(2.35, 7.35, 0.5,
                        lambda x: (4.95 + 0.088 * (x - 2.35) ** 2 - (0.78 - 0.07 * (x - 2.35)),
                                   4.95 + 0.088 * (x - 2.35) ** 2 + (0.78 - 0.07 * (x - 2.35))),
                        lambda x: 0.95 - 0.06 * (x - 2.35), "guard")
        wing += ball(7.7, 7.45, 0, 0.62, "trim")                                    # шарик на конце
        hilt += wing + mirror_x(wing)
        hilt += strips_y(5.9, 7.7, 0.45, lambda y: 1.15 - 0.42 * (y - 5.9), 0.74, "trim")   # язычок гарды на клинок
        hilt += blade_layers(6.0, 28.4, lambda y: lerp_pts(ETHER_BLADE, y), 0.5, 0.22)
        hilt += strips_y(8.6, 21.6, 0.5, lambda y: 0.42 if y < 19.5 else 0.42 - 0.12 * (y - 19.5), 0.53, "fuller")
        hilt += cabochon(0, 8.1, -0.78, 0.78, 0.5, "gem", 0.62)                    # камешек у основания дола
        return [GP("sword", (0, 0, 0), hilt, children=[
            GP("gem", (0, 4.95, 0), cabochon(0, 4.95, -1.82, -1.42, 0.92, "gem", 0.78) + cabochon(0, 4.95, 1.42, 1.82, 0.92, "gem", 0.78)),
            GP("pommel_gem", (0, -5.05, 0), cabochon(0, -5.05, -1.78, -1.36, 0.62, "gem") + cabochon(0, -5.05, 1.36, 1.78, 0.62, "gem")),
            orbit("orbit", (0, 15, 0), 3.4, 3, 0.45, 0.45),
            spark("spark_a", (-7.7, 8.2, 0)), spark("spark_b", (7.7, 8.2, 0)), spark("spark_c", (0, 8.5, -1.5)),
        ])]
    # Пустота (п. 4.107: свой силуэт — два прямых симметричных меча выглядели одинаково): изогнутый однолезвийный
    # клинок-серп — обух по внутренней стороне дуги, кромка снаружи, к острию шире и скругляется к обуху; на обухе — три
    # зубца-пилы; гарда несимметричная — коготь загибается к клинку со стороны кромки, с обуха — короткий шип вниз
    def c(y):                                                                       # ось клинка уходит в −x
        return -0.0105 * max(0.0, y - 6.6) ** 2

    hilt += shard3d(0, -6.1, 0, 0.8, 1.0, "shard")                                  # навершие — осколок
    hilt += round4((-1.35, -4.6, -1.35), (1.35, -3.9, 1.35), "trim", st=0.03)
    hilt += round4((-1.45, 3.25, -1.45), (1.45, 3.95, 1.45), "trim", st=0.04)
    hilt += round_xy(0, 4.9, -1.3, 1.3, 2.3, 1.1, "trim", st=0.04)
    hilt += strips_x(2.0, 5.7, 0.5, lambda x: (4.9 + 0.21 * (x - 2.0) ** 2 - (0.78 - 0.1 * (x - 2.0)),
                                               4.9 + 0.21 * (x - 2.0) ** 2 + (0.78 - 0.1 * (x - 2.0))),
                     lambda x: 0.85 - 0.08 * (x - 2.0), "guard")                    # коготь к кромке
    hilt += shard3d(5.85, 8.15, 0, 0.36, 0.58, "shard")
    hilt += strips_x(-2.0, -4.7, 0.5, lambda x: (4.9 - 0.17 * (-x - 2.0) ** 2 - (0.7 - 0.12 * (-x - 2.0)),
                                                 4.9 - 0.17 * (-x - 2.0) ** 2 + (0.7 - 0.12 * (-x - 2.0))),
                     lambda x: 0.8 - 0.1 * (-x - 2.0), "guard")                     # шип с обуха вниз
    hilt += strips_y(6.0, 28.2, 0.5, lambda y: (c(y) - 0.24, c(y) + 0.24), 0.24, "thread")   # нить сквозь обломки
    EDGE = [(6.6, 1.35), (10.0, 1.6), (15.0, 2.0), (20.0, 2.5), (24.0, 2.95), (26.2, 2.7), (27.6, 1.9),
            (28.4, 1.0), (28.9, 0.2)]
    SPINE = [(6.6, 0.9), (26.0, 0.85), (27.6, 0.55), (28.9, 0.1)]
    segs = [("seg_a", 6.7, 12.3), ("seg_b", 13.1, 18.4), ("seg_c", 19.2, 23.9), ("seg_d", 24.7, 28.9)]
    teeth = [(14.2, 15.4), (17.0, 18.2), (20.2, 21.4)]
    children = []
    for n, y0, y1 in segs:
        # излом: у нижнего края обломок уже — края скола
        e = (lambda a: (lambda y: lerp_pts(EDGE, y) * (0.8 + 0.2 * min(1.0, (y - a) / 0.9))))(y0)
        sp = lambda y: lerp_pts(SPINE, y)
        boxes = strips_y(y0, y1, 0.5, lambda y: (c(y) - sp(y), c(y) + e(y)), 0.2, "edge")            # кромка — тонко
        boxes += strips_y(y0, y1, 0.5, lambda y: (c(y) - sp(y), c(y) + max(0.0, e(y) - 0.75)), 0.46, "blade")
        boxes += strips_y(y0, y1, 0.5, lambda y: (c(y) - sp(y), c(y) - sp(y) + 0.45), 0.56, "trim")  # обух
        for a, b in teeth:
            if y0 <= a and b <= y1:
                boxes += strips_y(a, b, 0.4, (lambda a, b: lambda y: (c(y) - lerp_pts(SPINE, y) - 0.95 * (b - y) / (b - a),
                                                                       c(y) - lerp_pts(SPINE, y) + 0.2))(a, b), 0.34, "trim")
        mid = (y0 + y1) / 2
        children.append(GP(n, (round(c(mid), 3), mid, 0), boxes, floating=True))
    children += [GP("gem", (0, 4.9, 0), cabochon(0, 4.9, -1.65, -1.27, 0.8, "gem", 0.7) + cabochon(0, 4.9, 1.27, 1.65, 0.8, "gem", 0.7)),
                 orbit("orbit", (-1.1, 15, 0), 3.4, 3, 0.5, 0.7, role="shard", rot=(15, 0, 0))]
    return [GP("sword", (0, 0, 0), hilt, children=children)]


def tool_handle(void, top):
    """Рукоять инструмента (п. 4.107): круглое древко, кожаная обмотка, пояски, набалдашник-шар (у Пустоты — осколок)."""
    out = (round4((-0.92, -4.6, -0.92), (0.92, top, 0.92), "handle")
           + round4((-1.15, -3.6, -1.15), (1.15, 2.9, 1.15), "grip", st=0.03)
           + round4((-1.42, 2.9, -1.42), (1.42, 3.5, 1.42), "trim", st=0.03)
           + round4((-1.42, -4.2, -1.42), (1.42, -3.6, 1.42), "trim", st=0.03))
    out += shard3d(0, -5.6, 0, 0.75, 0.85, "shard") if void else sphere(0, -5.35, 0, 1.25, "trim")
    return out


def pickaxe_parts(void):
    """Кирка (п. 4.57, круглее — п. 4.107): круглая муфта с рунной накладкой, плечи изогнуты дугой вниз к острым концам,
    сверху — светлая кромка; над бойком — парящий кристалл."""
    base = tool_handle(void, 19) + round4((-1.9, 16.8, -1.7), (1.9, 22.6, 1.7), "trim", st=0.04) \
        + round4((-1.4, 22.6, -1.25), (1.4, 23.3, 1.25), "trim", st=0.03) + ball(0, 23.7, 0, 0.6, "trim")

    def yc(x):
        return 20.3 - 0.056 * (x - 1.9) ** 2

    def hh(x):
        return 1.45 - 0.118 * (x - 1.9)

    arm = (strips_x(1.9, 11.9, 0.5, lambda x: (yc(x) - hh(x), yc(x) + hh(x) - 0.36), lambda x: 1.25 - 0.068 * (x - 1.9), "head")
           + strips_x(1.9, 11.9, 0.5, lambda x: (yc(x) + hh(x) - 0.4, yc(x) + hh(x)), lambda x: 1.0 - 0.055 * (x - 1.9), "edge"))
    kids = [orbit("orbit", (0, 10, 0), 2.6, 3, 0.45, 0.45, role="glyph" if not void else "shard")]
    if not void:
        base += arm + mirror_x(arm) + cabochon(0, 19.7, -1.98, 1.98, 1.2, "trim", 1.55) + cabochon(0, 19.7, -2.22, 2.22, 0.78, "gem", 1.05)
        kids += [GP("crystal", (0, 26.6, 0), shard3d(0, 26.6, 0, 0.75, 1.1, "gem"), floating=True)]
    else:
        def shift(boxes, dx):
            return [gbox((lo[0] + dx, lo[1], lo[2]), (hi[0] + dx, hi[1], hi[2]), r) for lo, hi, r, _, _ in boxes]
        kids += [GP("arm_r", (6, 18.5, 0), shift(arm, 0.75), floating=True),
                 GP("arm_l", (-6, 18.5, 0), mirror_x(shift(arm, 0.75)), floating=True),
                 GP("core", (0, 19.75, 0), sphere(0, 19.75, 0, 1.25, "core")),
                 GP("crystal", (0, 26.6, 0), shard3d(0, 26.6, 0, 0.75, 1.1, "shard"), floating=True)]
    return [GP("tool", (0, 0, 0), base, children=kids)]


def axe_parts(void):
    """Топор (п. 4.57, круглее — п. 4.107): круглая муфта, лезвие-полумесяц с выпуклой кромкой и рогами вверх и вниз
    (полосы по полпикселя), в лезвии — рунный камень; сзади — обух-шип, к концу тоньше."""
    base = tool_handle(void, 21) + round4((-1.8, 15.0, -1.55), (1.8, 21.2, 1.55), "trim", st=0.04) \
        + round4((-1.3, 21.2, -1.2), (1.3, 21.9, 1.2), "trim", st=0.03) + ball(0, 22.3, 0, 0.55, "trim")
    spike = strips_x(-1.8, -6.0, 0.5, lambda x: (18.2 - (1.15 - 0.22 * (-1.8 - x)), 18.2 + (1.15 - 0.22 * (-1.8 - x))),
                     lambda x: 0.8 - 0.09 * (-1.8 - x), "head")
    base += spike

    # лезвие с бородой — веером от шейки (п. 4.107): верх поднимается полого, низ уходит вниз бородой, кромка выпуклая
    # (полумесяц с рогами, загнутыми назад к муфте, и камнем посередине читался глазом)
    def top(x):
        return 19.6 + 3.1 * ((x - 1.7) / 7.0) ** 1.8

    def bot(x):
        return 16.3 - 5.3 * ((x - 1.7) / 7.0) ** 1.6

    def cut(x):
        return 3.0 * max(0.0, (x - 8.45) / 1.05) ** 2

    blade = (strips_x(1.7, 8.7, 0.5, lambda x: (bot(x), top(x)), lambda x: 0.64 - 0.025 * (x - 1.7), "head")
             + strips_x(8.45, 9.5, 0.35, lambda x: (bot(min(x, 8.7)) + cut(x), top(min(x, 8.7)) - cut(x)), 0.3, "edge")
             + strips_x(1.7, 8.7, 0.5, lambda x: (top(x) - 0.45, top(x)), 0.5, "edge")
             + cabochon(3.05, 17.9, -0.74, 0.74, 0.95, "trim", 1.1) + cabochon(3.05, 17.9, -0.94, 0.94, 0.58, "gem", 0.7))
    kids = [orbit("orbit", (0, 9, 0), 2.6, 3, 0.45, 0.45, role="glyph" if not void else "shard")]
    if not void:
        base += blade
        kids += [GP("crystal", (-4.6, 23.6, 0), shard3d(-4.6, 23.6, 0, 0.6, 0.9, "gem"), floating=True)]
    else:
        kids += [GP("blade", (5.5, 18, 0), [gbox((lo[0] + 0.75, lo[1], lo[2]), (hi[0] + 0.75, hi[1], hi[2]), r)
                                             for lo, hi, r, _, _ in blade], floating=True),
                 GP("core", (2.1, 18, 0), round4((1.75, 16.2, -0.95), (2.6, 19.8, 0.95), "core", st=0.03)),
                 GP("crystal", (-4.6, 23.6, 0), shard3d(-4.6, 23.6, 0, 0.6, 0.9, "shard"), floating=True)]
    return [GP("tool", (0, 0, 0), base, children=kids)]


def shovel_parts(void):
    """Лопата (п. 4.57, круглее — п. 4.107): штык с плечами-упором, скруглённым носом (полосы по полпикселя),
    тонкими кромками и сужающимся рунным ребром."""
    base = tool_handle(void, 15) + round4((-1.5, 13.8, -1.25), (1.5, 16.6, 1.25), "trim", st=0.04)

    def w(y):
        if y < 17.0:
            return 3.35
        if y < 22.0:
            return 3.35 + 0.35 * min(1.0, (y - 17.0) / 2.0)
        k = (y - 22.0) / 4.7
        return 3.7 * max(0.0, 1 - k * k) ** 0.5

    blade = (strips_y(16.4, 26.7, 0.5, lambda y: w(y) - 0.55 if w(y) - 0.55 > 0.12 else None, 0.55, "head")
             + strips_y(16.4, 26.7, 0.5, w, 0.28, "edge")
             + rbox((-3.5, 16.15, -0.82), (3.5, 16.95, 0.82), "trim", 0.28)
             + strips_y(16.95, 23.8, 0.5, lambda y: 0.78 - 0.07 * (y - 16.95), 0.8, "head")      # ребро штыка
             + cabochon(0, 18.0, -1.02, 1.02, 0.62, "gem", 0.7))
    kids = [orbit("orbit", (0, 8, 0), 2.6, 3, 0.45, 0.45, role="glyph" if not void else "shard")]
    if not void:
        base += blade
        kids += [GP("crystal", (0, 29.2, 0), shard3d(0, 29.2, 0, 0.6, 0.9, "gem"), floating=True)]
    else:
        kids += [GP("blade", (0, 21, 0), [gbox((lo[0], lo[1] + 0.75, lo[2]), (hi[0], hi[1] + 0.75, hi[2]), r)
                                          for lo, hi, r, _, _ in blade], floating=True),
                 GP("core", (0, 16.25, 0), round4((-1.5, 15.75, -1.0), (1.5, 16.75, 1.0), "core", st=0.03)),
                 GP("crystal", (0, 29.6, 0), shard3d(0, 29.6, 0, 0.6, 0.9, "shard"), floating=True)]
    return [GP("tool", (0, 0, 0), base, children=kids)]


TOOL_PARTS = {"sword": sword_parts, "pickaxe": pickaxe_parts, "axe": axe_parts, "shovel": shovel_parts}

# Как держать 3D-модель (п. 4.56, переделано в п. 4.57). Размер и хват — как у ванильных меча и инструментов:
# модель кладётся на место плоского спрайта (по его диагонали: рукоять внизу слева, остриё вверху справа, лицом
# к зрителю, длиной с ванильный меч — ≈ 20 пикселей), а дальше — ровно ванильные трансформы handheld/generated.
# Так в руке от первого и третьего лица, на земле и в рамке предмет там же и того же размера, что ванильный.
# Порядок в ItemTransform: перенос, поворот Rx·Ry·Rz, масштаб.
GEAR_GRIP = {"sword": 0.0, "pickaxe": 0.0, "axe": 0.0, "shovel": 0.0}
GEAR_TURN = {"axe": 180}  # поворот вокруг рукояти в руке (п. 4.63)
# п. 4.57: середина рукояти — в точке спрайта, которая у ванили приходится на середину кулака (от третьего лица,
# обратным ванильным трансформом), остриё — по диагонали; масштаб общий для всех (пиксель модели одинаков), подобран
# так, чтобы предметы были чуть крупнее ванильных: меч ≈ 1.15 ванильного, инструменты — так же.
SPRITE_GRIP = (-4.8, -5.4, 0.0)   # пиксели от середины спрайта, y вверх (ванильный кулак — пиксель (3.2, 13.5))
GEAR_SCALE = 0.68                 # пиксель модели в пикселях спрайта
VANILLA_HANDHELD = {
    "thirdperson_righthand": ([0, -90, 55], [0, 4.0, 0.5], 0.85),
    "firstperson_righthand": ([0, -90, 25], [1.13, 3.2, 1.13], 0.68),
    "ground": ([0, 0, 0], [0, 2, 0], 0.5),
    "fixed": ([0, 180, 0], [0, 0, 0], 1.0),
}


def rot_xyz(a, b, c):
    """Матрица ItemTransform для углов (градусы): Rx(a)·Ry(b)·Rz(c), как JOML rotationXYZ."""
    a, b, c = (math.radians(v) for v in (a, b, c))
    rx = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    ry = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    rz = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return rx @ ry @ rz


def euler_xyz(r):
    """Обратно: углы (a, b, c) с r = Rx(a)·Ry(b)·Rz(c). При b = ±90° (складывание рамок) важна лишь сумма a и c —
    тогда c = 0. Проверяется сборкой обратно."""
    b = math.asin(max(-1.0, min(1.0, r[0, 2])))
    if abs(r[0, 2]) > 0.9999:
        a, c = math.atan2(r[2, 1], r[1, 1]), 0.0
    else:
        a, c = math.atan2(-r[1, 2], r[2, 2]), math.atan2(-r[0, 1], r[0, 0])
    out = [round(math.degrees(v), 2) for v in (a, b, c)]
    assert np.allclose(rot_xyz(*out), r, atol=2e-3), (out, r)
    return out


def frame_to(d, toward):
    """Поворот, ведущий ось y модели (рукоять → остриё) в d, а лицо (ось z) — как можно ближе к toward."""
    y = np.array(d, float) / np.linalg.norm(d)
    z = np.array(toward, float)
    z = z - z.dot(y) * y
    z /= np.linalg.norm(z)
    return np.column_stack([np.cross(y, z), y, z])


def gp_extent(parts):
    ys = []

    def walk(gp):
        for lo, hi, *_ in gp.boxes:
            ys.extend((lo[1], hi[1]))
        for ch in gp.children:
            walk(ch)
    for gp in parts:
        walk(gp)
    return min(ys), max(ys)


def gear_display(kind, parts):
    k = GEAR_SCALE
    # модель → плоскость спрайта: лицом (−z) к зрителю, остриё (+y) — по диагонали вверх вправо, рукоять — в кулаке.
    # Топор (п. 4.63) ещё повёрнут на 180° вокруг рукояти: GeckoLib зеркалит x, и лезвие (+x модели) смотрело назад,
    # на игрока; теперь оно, как у ванильного топора, смотрит вперёд.
    pre = rot_xyz(0, 0, -45) @ rot_xyz(0, 180, 0) @ rot_xyz(0, GEAR_TURN.get(kind, 0), 0)
    grip = np.array([0.0, GEAR_GRIP[kind], 0.0])
    anchor = np.array(SPRITE_GRIP)
    out = {}
    for view, (angles, trans, scale) in VANILLA_HANDHELD.items():
        rv = rot_xyz(*angles)
        r = rv @ pre
        t = np.array(trans, float) + scale * (rv @ anchor) - scale * k * (r @ grip)
        entry = {"rotation": euler_xyz(r), "translation": [round(float(v), 3) for v in t], "scale": [round(scale * k, 4)] * 3}
        out[view] = entry
        if view.endswith("_righthand"):
            a, tt = entry["rotation"], entry["translation"]
            out[view.replace("right", "left")] = {"rotation": [a[0], -a[1], -a[2]], "translation": [-tt[0], tt[1], tt[2]],
                                                  "scale": entry["scale"]}
    return out


def gear_item_json(name, kind, parts):
    """3D-модель на GeckoLib во всех видах, кроме инвентаря: там — значок, отрисованный из этой же модели (п. 4.56)."""
    out = RES / "models" / "item" / f"{name}.json"
    out.write_text(json.dumps({
        "loader": "neoforge:separate_transforms", "gui_light": "front",
        "base": {"parent": "minecraft:builtin/entity", "textures": {"particle": f"arcanum:item/{name}"},
                 "display": gear_display(kind, parts)},
        "perspectives": {"gui": {"parent": "minecraft:item/handheld", "textures": {"layer0": f"arcanum:item/{name}"}}},
        "_comment": "Пишет tools/GenArt.py (п. 4.51, 4.56): геометрия geo/item, анимации animations/item, текстура textures/geo.",
    }, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


# --- Броня: кости GeckoLib (armorHead и т. д.) в позе игрока; у armorBody две ветви — кираса и пояс поножей ---

def armor_boxes(cubes):
    """Коробки из прежней кубической брони (п. 4.45): там шея — начало, z вверх, лицо к +y → «верхние» координаты."""
    return [gbox((lo[0], 24 + lo[2], -hi[1]), (hi[0], 24 + hi[2], -lo[1]), role) for lo, hi, role in cubes]


def ab_arm(cubes):
    """Правая рука прежней брони: смещение (−5, 0, −2) от шеи."""
    return armor_boxes([((lo[0] - 5, lo[1], lo[2] - 2), (hi[0] - 5, hi[1], hi[2] - 2), r) for lo, hi, r in cubes])


def ab_leg(cubes, x=-2):
    return armor_boxes([((lo[0] + x, lo[1], lo[2] - 12), (hi[0] + x, hi[1], hi[2] - 12), r) for lo, hi, r in cubes])


def chamfer_y(lo, hi, c, role):
    """Брусок со срезанными вертикальными рёбрами (в сечении — восьмиугольник, п. 4.71): два перекрещённых бруска."""
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    # второй брусок ниже и выше на 0,03: верх и низ не в одной плоскости (иначе GenGeo гоняет совпадающие грани)
    return [gbox((x0, y0, z0 + c), (x1, y1, z1 - c), role), gbox((x0 + c, y0 + 0.03, z0), (x1 - c, y1 - 0.03, z1), role)]


def round_sole(x0, x1, z0, z1, y0, y1, role="sole"):
    """Подошва со скруглёнными носком и пяткой (п. 4.71): середина во всю ширину, к носку и пятке — уже ступенями."""
    return [gbox((x0, y0, z0 + 0.7), (x1, y1, z1 - 0.6), role),
            gbox((x0 + 0.4, y0 + 0.03, z0 + 0.25), (x1 - 0.4, y1 - 0.03, z1 - 0.2), role),
            gbox((x0 + 1.1, y0 + 0.06, z0 - 0.3), (x1 - 1.1, y1 - 0.06, z1 + 0.15), role)]


def armor_bones(head, chest, belt, arm_r, leg_r, boot_r, head_liner=True, head_extra=()):
    # Подкладка (п. 4.65): тёмная внутренняя оболочка в 0,2 пикселя от тела под каждой частью брони — в щелях между
    # пластинами (наплечник из пластин, стык шлема и ворота) просвечивал скин, на любом скине разного цвета. На стыках
    # частей (шея, кисть, ступня, между ног) подкладка вровень с телом, чтобы не вылезать из-под брони.
    if head_liner:  # у открытого капюшона Мантии Пустоты лицо видно — подкладки головы нет (п. 4.70)
        head.boxes.append(gbox((-4.2, 24.01, -4.2), (4.2, 32.2, 4.2), "liner"))
    chest.boxes.append(gbox((-4.2, 12.01, -2.2), (4.2, 24.2, 2.2), "liner"))
    arm_r.boxes.append(gbox((-8.2, 12.0, -2.2), (-3.99, 24.2, 2.2), "liner"))
    leg_r.boxes.append(gbox((-4.15, 0.02, -2.15), (-0.03, 12.0, 2.15), "liner"))
    # у сапог подкладка уже (±2.05 при ноге ±2): гранёные голенища п. 4.71 срезают углы — подкладка не торчит
    boot_r.boxes.append(gbox((-4.2, 0.0, -2.05), (-0.02, 4.6, 2.05), "liner"))
    return [GP("armorHead", (0, 24, 0), children=[head, *head_extra]),
            GP("armorBody", (0, 24, 0), children=[chest, belt]),
            GP("armorRightArm", (-5, 22, 0), children=[arm_r]),
            GP("armorLeftArm", (5, 22, 0), children=[mirror_gp(arm_r, arm_r.name.replace("_r", "_l"))]),
            GP("armorRightLeg", (-2, 12, 0), children=[leg_r]),
            GP("armorLeftLeg", (2, 12, 0), children=[mirror_gp(leg_r, leg_r.name.replace("_r", "_l"))]),
            GP("armorRightBoot", (-2, 12, 0), children=[boot_r]),
            GP("armorLeftBoot", (2, 12, 0), children=[mirror_gp(boot_r, boot_r.name.replace("_r", "_l"))])]


def phys(name, child):
    """Кость-обёртка для физики (п. 4.73): без кубиков, в шарнире детали; её поворот каждый кадр задаёт
    GearRenderers (ArmorPhysics) — анимации её не трогают, анимированная деталь качается внутри."""
    return GP(name, child.pivot, [], children=[child])


def ether_armor():
    """Латы Эфирной стали (п. 4.73; прежде — латы целиком, п. 4.59, 4.71): рыцарь-маг в открытых латах. Шлем
    открытый — лицо видно: стальной купол с золотым гребнем, лобная пластина с обручем и камнем, нащёчники по краям
    лица, назатыльник, крылья по бокам, над головой — нимб знаков. Нагрудник и наспинник с килем поверх синего
    стёганого поддоспешника, на боках — кожаные ремни с пряжками; сердце-камень в золотой рамке. Наплечники из трёх
    пластин, наручи с рунным пояском и кольцом знаков; рукава поддоспешника видны. На ногах — стёганые штаны, спереди
    набедренник с руной, наколенник, гранёные поножи; сапоги — как в п. 4.71. На поясе — табарды спереди и сзади и
    кушак сбоку: висят на физике (phys_*). Координаты «верхние» абсолютные: голова x −4…4, y 24…32; туловище y 12…24,
    z −2…2; правая рука x −8…−4; правая нога x −4…0; лицо — −z."""
    H0, H1 = 4.6, 5.1  # шлем: изнутри — за вторым слоем скина (4.5)
    shell = [gbox((-4.45, 32.6, -4.45), (4.45, 33.2, 4.45), "metal"),
             gbox((-3.6, 33.2, -3.6), (3.6, 33.7, 3.6), "metal"),
             gbox((-0.45, 33.7, -3.4), (0.45, 34.3, 3.9), "trim"),                   # гребень
             gbox((-H1, 26.0, -4.45), (-H0, 32.45, 4.3), "metal"), gbox((H0, 26.0, -4.45), (H1, 32.45, 4.3), "metal"),
             gbox((-H1, 24.6, -3.2), (-H0, 26.05, 4.3), "metal"), gbox((H0, 24.6, -3.2), (H1, 26.05, 4.3), "metal"),
             gbox((-4.45, 24.6, H0), (4.45, 32.45, H1), "metal"),
             gbox((-4.95, 24.65, 4.3), (-4.3, 32.3, 4.95), "metal"), gbox((4.3, 24.65, 4.3), (4.95, 32.3, 4.95), "metal"),
             gbox((-4.95, 32.35, -4.45), (-4.3, 32.95, 4.3), "metal"), gbox((4.3, 32.35, -4.45), (4.95, 32.95, 4.3), "metal"),
             gbox((-4.4, 32.4, 4.3), (4.4, 32.9, 4.95), "metal"),
             gbox((-H1, 31.0, -4.95), (H1, 32.6, -4.45), "metal"),                    # лобная пластина
             gbox((-H1 - 0.1, 30.2, -5.05), (H1 + 0.1, 31.0, -4.45), "trim"),         # золотой обруч
             gbox((-4.3, 24.0, 4.9), (4.3, 25.2, 5.6), "metal"),                       # назатыльник
             gbox((-4.4, 23.7, 5.0), (4.4, 24.0, 5.7), "trim")]
    cheek = [gbox((-H1, 24.6, -4.95), (-4.15, 30.2, -3.2), "metal"),                 # нащёчник — по краю лица
             gbox((-H1 - 0.15, 25.0, -4.7), (-H1, 29.6, -3.5), "trim")]
    wing = [gbox((-5.55, 29.25, -0.25), (-5.1, 31.75, 3), "metal"), gbox((-5.8, 30.75, 1.5), (-5.3, 33.25, 4.25), "metal"),
            gbox((-6.05, 32.25, 3), (-5.55, 34.25, 5), "metal"), gbox((-6.05, 31, 2), (-5.8, 32.75, 3.75), "glyph")]
    wing_r = GP("wing_r", (-5.1, 30.5, 1), wing, floating=True)
    # п. 4.77: забрало с клювом и смотровой щелью; поднято на петлях у висков и не заперто — болтается (phys_visor)
    arm_v = [gbox((-5.65, 28.6, -5.8), (-4.35, 30.0, -5.45), "metal"),                 # угол забрала к петле
             gbox((-5.65, 28.6, -5.45), (-5.35, 30.0, -1.0), "metal"),                 # плечо петли
             gbox((-5.85, 28.95, -1.7), (-5.6, 29.65, -0.9), "trim")]                  # заклёпка-петля
    visor = GP("visor", (0, 29.3, -1.3), [gbox((-4.4, 25.2, -5.8), (4.4, 30.4, -5.5), "metal"),
                                          gbox((-1.2, 25.6, -6.5), (1.2, 29.6, -5.78), "metal"),  # клюв
                                          gbox((-0.6, 26.4, -7.0), (0.6, 28.8, -6.48), "metal"),
                                          gbox((-4.0, 28.3, -5.85), (-1.3, 28.9, -5.75), "slit"),
                                          gbox((1.3, 28.3, -5.85), (4.0, 28.9, -5.75), "slit"),
                                          gbox((1.9, 26.0, -5.85), (2.3, 26.4, -5.75), "slit"),     # отдушины
                                          gbox((2.7, 26.0, -5.85), (3.1, 26.4, -5.75), "slit"),
                                          gbox((2.3, 26.8, -5.85), (2.7, 27.2, -5.75), "slit"),
                                          gbox((-4.55, 24.9, -5.9), (4.55, 25.25, -5.45), "trim"),
                                          gbox((-0.45, 29.6, -6.3), (0.45, 30.6, -5.75), "trim")]   # ручка подъёма
                  + arm_v + mirror_x(arm_v), rot=(-55, 0, 0))
    head = GP("helmet", (0, 24, 0), shell + cheek + mirror_x(cheek), children=[
        phys("phys_visor", visor),
        GP("brow_gem", (0, 30.6, -5.15), [gbox((-0.55, 30.1, -5.35), (0.55, 31.1, -5.05), "gem")]),
        wing_r, mirror_gp(wing_r, "wing_l"),
        orbit("halo", (0, 36.5, 0), 4.0, 6, 0.75, 1.0)])
    # --- нагрудник и наспинник с килем поверх поддоспешника; ремни с пряжками на боках, сердце-камень в рамке
    chest_boxes = [gbox((-4.5, 11.75, -2.75), (4.5, 24.25, 2.75), "gambeson"),
                   gbox((-4.05, 16.25, -3.25), (4.05, 23.75, -2.75), "metal"),
                   gbox((-1.4, 15.6, -3.5), (1.4, 23.4, -3.25), "metal_rune"),
                   gbox((-4.15, 15.9, -3.3), (4.15, 16.25, -2.7), "trim"),
                   gbox((-4.05, 16.25, 2.75), (4.05, 23.75, 3.25), "metal"),
                   gbox((-1.2, 16.6, 3.25), (1.2, 23.4, 3.45), "metal"),
                   gbox((-4.15, 15.9, 2.7), (4.15, 16.25, 3.3), "trim"),
                   gbox((-3.2, 23.75, -3.2), (3.2, 24.85, 3.2), "metal"),                 # ворот
                   gbox((-3.35, 24.85, -3.35), (3.35, 25.15, 3.35), "trim"),
                   # рамка сердца — золото; знак на спине парит
                   gbox((-1.6, 19.85, -3.7), (1.6, 20.2, -3.45), "trim"), gbox((-1.6, 22.0, -3.7), (1.6, 22.35, -3.45), "trim"),
                   gbox((-1.6, 20.2, -3.7), (-1.25, 22.0, -3.45), "trim"), gbox((1.25, 20.2, -3.7), (1.6, 22.0, -3.45), "trim")]
    for side in (-1, 1):  # кожаные ремни с пряжками связывают нагрудник и наспинник
        for y0 in (17.6, 21.2):
            x0, x1 = (-4.65, -4.5) if side < 0 else (4.5, 4.65)
            chest_boxes += [gbox((x0, y0, -2.85), (x1, y0 + 0.7, 2.85), "leather"),
                            gbox((x0 - 0.1 if side < 0 else x1, y0 - 0.05, -0.45), (x0 if side < 0 else x1 + 0.1, y0 + 0.75, 0.45), "trim")]
    sigil = [gbox((-3, 21, 3.65), (3, 21.5, 4.15), "glyph"), gbox((-3, 15.5, 3.65), (3, 16, 4.15), "glyph"),
             gbox((-3, 16, 3.65), (-2.5, 21, 4.15), "glyph"), gbox((2.5, 16, 3.65), (3, 21, 4.15), "glyph"),
             gbox((-0.5, 19.5, 3.65), (0.5, 20.5, 4.15), "glyph"), gbox((-0.5, 16.5, 3.65), (0.5, 17.5, 4.15), "glyph"),
             gbox((-2, 18, 3.65), (-1, 19, 4.15), "glyph"), gbox((1, 18, 3.65), (2, 19, 4.15), "glyph")]
    chest = GP("chest_plate", (0, 24, 0), chest_boxes, children=[
        GP("heart", (0, 21.1, -3.6), [gbox((-0.9, 20.2, -3.8), (0.9, 22.0, -3.5), "gem")]),
        GP("sigil", (0, 18.5, 3.9), sigil, floating=True)])
    # --- пояс: пряжка-камень; спереди набедренник-пластина и табард, сзади — табард, сбоку кушак (всё на физике)
    tabard = GP("tabard", (0, 11.4, -3.75), [gbox((-1.6, 3.0, -3.85), (1.6, 11.4, -3.65), "tabard"),
                                            gbox((-1.75, 2.65, -3.9), (1.75, 3.0, -3.6), "trim"),
                                            gbox((-0.35, 4.0, -3.95), (0.35, 7.0, -3.85), "glyph")])
    # п. 4.77: набедренник над каждым бедром — три пластины внахлёст с каймой и заклёпками; на ходу нога толкает
    # его вперёд, он отлетает и падает обратно на бедро (ArmorPhysics: упор в ногу)
    lames = [gbox((-4.7, 10.2, -3.25), (-0.5, 11.6, -2.95), "metal"),
             gbox((-4.75, 8.75, -3.38), (-0.45, 10.35, -3.08), "metal"),
             gbox((-4.8, 7.3, -3.51), (-0.4, 8.9, -3.21), "metal_rune"),
             gbox((-4.9, 7.0, -3.56), (-0.3, 7.32, -3.16), "trim"),
             gbox((-4.45, 10.95, -3.32), (-4.05, 11.35, -3.22), "trim"), gbox((-1.15, 10.95, -3.32), (-0.75, 11.35, -3.22), "trim")]
    tasset_r = GP("tasset_r", (-2.6, 11.6, -3.05), lames)
    tabard_b = GP("tabard_b", (0, 11.0, 3.2), [gbox((-2.2, 3.0, 3.1), (2.2, 11.0, 3.3), "tabard"),
                                               gbox((-2.35, 2.65, 3.05), (2.35, 3.0, 3.35), "trim")])
    sash = GP("sash", (3.8, 12.0, -2.7), [gbox((3.35, 6.8, -2.95), (4.25, 12.0, -2.75), "tabard"),
                                          gbox((3.3, 6.4, -3.0), (4.3, 6.8, -2.7), "trim")])
    belt = GP("belt", (0, 12, 0), [gbox((-4.6, 11.5, -2.85), (4.6, 13.0, 2.85), "leather"),
                                   gbox((-1.25, 11.6, -3.15), (1.25, 12.9, -2.85), "trim")], children=[
        GP("buckle", (0, 12.25, -3.2), [gbox((-0.6, 11.75, -3.4), (0.6, 12.75, -3.15), "gem")]),
        phys("phys_tasset_r", tasset_r), mirror_gp(phys("phys_tasset_r", tasset_r), "phys_tasset_l"), phys("phys_tabard", tabard),
        phys("phys_tabard_b", tabard_b), phys("phys_sash", sash)])
    # --- наплечник из трёх пластин с золотой каймой, рукав поддоспешника, наруч с рунным пояском и кольцом знаков
    arm = (chamfer_y((-8.9, 22.2, -2.9), (-3.7, 24.9, 2.9), 0.5, "metal")
           + [gbox((-8.4, 24.9, -2.4), (-4.2, 25.3, 2.4), "metal"),
              gbox((-9.15, 20.9, -2.75), (-3.95, 22.3, 2.75), "metal"),
              gbox((-9.25, 20.6, -2.85), (-3.9, 20.9, 2.85), "trim"),
              gbox((-9.0, 19.7, -2.55), (-4.2, 20.6, 2.55), "metal"),
              gbox((-9.1, 19.4, -2.65), (-4.15, 19.7, 2.65), "trim"),
              gbox((-9.1, 22.9, -0.6), (-8.9, 24.2, 0.6), "glyph"),
              gbox((-8.45, 12.6, -2.45), (-3.55, 21.0, 2.45), "gambeson"),               # рукав поддоспешника
              gbox((-8.75, 15.9, -1.0), (-8.45, 17.4, 1.0), "metal"),                    # налокотник
              gbox((-8.6, 12.0, -2.6), (-3.4, 12.75, 2.6), "metal")]                     # манжета рукавицы
           + chamfer_y((-8.6, 12.75, -2.6), (-3.4, 16.25, 2.6), 0.45, "metal")          # наруч
           + [gbox((-8.7, 14.25, -2.7), (-3.3, 15.0, 2.7), "glyph"),
              gbox((-8.7, 16.25, -2.7), (-3.3, 16.6, 2.7), "trim"),
              gbox((-8.8, 13.0, -0.45), (-8.6, 13.9, 0.45), "gem")])
    arm_r = GP("pauldron_r", (-5, 22, 0), arm, children=[orbit("ring_r", (-6, 14.6, 0), 3.7, 4, 0.5, 0.75)])
    # --- стёганые штаны, набедренник с руной, наколенник, гранёные поножи
    leg = ([gbox((-4.45, 7.0, -2.45), (-0.05, 12.75, 2.45), "gambeson"),
            gbox((-4.3, 8.2, -2.85), (-0.3, 11.2, -2.45), "metal_rune"),
            gbox((-4.4, 7.9, -2.9), (-0.2, 8.2, -2.4), "trim")]
           + chamfer_y((-4.4, 3.75, -2.6), (0.0, 7.0, 2.4), 0.5, "metal")
           + [gbox((-3.25, 5.0, -3.1), (-0.75, 7.25, -2.6), "metal"),
              gbox((-2.9, 5.3, -3.3), (-1.1, 6.95, -3.1), "metal"),
              gbox((-4.6, 5.4, -1.8), (-4.4, 6.9, -0.2), "metal"),                       # крылышко наколенника
              gbox((-2.2, 4.0, -2.8), (-1.8, 4.9, -2.6), "glyph")])
    leg_r = GP("greave_r", (-2, 12, 0), leg, children=[
        GP("knee_r", (-2, 6.1, -3.4), [gbox((-2.5, 5.6, -3.55), (-1.5, 6.6, -3.3), "gem")])])
    # сапог (п. 4.71): голенище гранёное, носок и пятка скруглены ступенями, подошва — овальная, без квадратного низа
    boot = (chamfer_y((-4.6, 0.25, -2.75), (0.6, 4.75, 2.6), 0.5, "metal")
            + round_sole(-4.85, 0.85, -3.75, 3.0, -0.25, 0.35)
            + [gbox((-4.35, 0.35, -3.45), (0.35, 2.5, -2.75), "metal"),       # носок: ярус 1
               gbox((-3.85, 0.35, -4.0), (-0.15, 1.9, -3.45), "metal"),       # ярус 2
               gbox((-3.2, 0.35, -4.4), (-0.8, 1.3, -4.0), "metal"),          # кончик
               gbox((-2.25, 1.9, -3.55), (-1.75, 2.4, -3.45), "glyph"),       # руна на носке
               gbox((-4.3, 0.35, 2.6), (0.3, 2.2, 3.0), "metal"),             # пятка: ярус 1
               gbox((-3.6, 0.35, 3.0), (-0.4, 1.5, 3.3), "metal")]            # ярус 2
            + chamfer_y((-4.85, 4.5, -2.95), (0.85, 5.25, 2.8), 0.6, "trim")
            + [gbox((-2.5, 0.6, 3.3), (-1.5, 1.6, 4.1), "trim"),              # шпора
               gbox((-2.6, 2.85, -3.0), (-1.4, 3.85, -2.7), "gem"),
               gbox((-4.75, 1.5, -0.4), (-4.6, 3.75, 0.4), "glyph")])
    fin = [gbox((-5.25, 2, 0.5), (-4.75, 4.5, 2.5), "metal"), gbox((-5.25, 3.5, 2.5), (-4.75, 6, 4), "metal"),
           gbox((-5.5, 2.5, 2), (-5.25, 6, 4), "glyph")]
    boot_r = GP("boot_r", (-2, 12, 0), boot, children=[GP("fin_r", (-5, 3.5, 0.5), fin, floating=True)])
    # шлем открытый (п. 4.73): подкладки головы нет, ArmorFit не прячет голову — лицо видно
    gear_model("ether_steel_armor", armor_bones(head, chest, belt, arm_r, leg_r, boot_r, head_liner=False), ether_armor_skin(), 128, 256)  # с подкладкой (п. 4.65) — выше



def void_armor():
    """Мантия Пустоты (п. 4.70; прежде — латы с глухим капюшоном, п. 4.59). Капюшон открытый — лицо видно: оболочка
    вокруг головы за вторым слоем скина, толстый подвёрнутый край обрамляет лицо, по краю проёма — светящийся кант,
    над лбом — камень, острый кончик свисает на спину, над головой кружат осколки. Наплечная пелерина с серебряной
    каймой и брошью; мантия с открытым передом (серебряные края, тёмная туника, рунная линия); плащ из трёх звеньев до
    щиколоток, шире тела и расширяется книзу (развевается на ходу, кайма светится). Рукава — колокола со светящимися манжетами, над плечом парит кристалл,
    вокруг манжеты — кольцо осколков. Полы мантии на ногах расширяются книзу, спереди — длинная рунная лента;
    мягкие сапоги с обмотками. Координаты — как у брони Эфирной стали."""
    H0, H1 = 4.6, 5.15  # капюшон: изнутри — за вторым слоем скина (4.5), снаружи
    # п. 4.72: оболочка со срезанными рёбрами (задние углы, верхние рёбра, купол) — капюшон круглится, а не коробка;
    # уровни подобраны так, чтобы верх и низ соседних брусков не лежали в одной плоскости
    hood = [gbox((-H1, 24.0, -4.4), (-H0, 32.45, 4.25), "hood"), gbox((H0, 24.0, -4.4), (H1, 32.45, 4.25), "hood"),
            gbox((-4.45, 24.0, H0), (4.45, 32.45, H1), "hood"),
            gbox((-4.95, 24.05, 4.3), (-4.3, 32.3, 4.95), "hood"), gbox((4.3, 24.05, 4.3), (4.95, 32.3, 4.95), "hood"),
            gbox((-4.95, 32.35, -4.4), (-4.3, 32.95, 4.3), "hood"), gbox((4.3, 32.35, -4.4), (4.95, 32.95, 4.3), "hood"),
            gbox((-4.4, 32.4, 4.3), (4.4, 32.9, 4.95), "hood"),
            gbox((-4.45, 32.6, -4.4), (4.45, 33.15, 4.45), "hood"),
            gbox((-3.6, 33.15, -3.4), (3.6, 33.7, 3.8), "hood"),
            gbox((-2.2, 33.7, -2.0), (2.2, 34.0, 2.6), "hood"),
            # подвёрнутый край: сверху — нависающий козырёк (от него тень на лоб), по бокам сужается книзу
            gbox((-5.35, 31.6, -5.0), (5.35, 32.6, -4.4), "brim"),
            gbox((-4.85, 32.55, -5.0), (4.85, 33.4, -4.4), "brim"),
            gbox((-4.6, 31.95, -5.5), (4.6, 33.25, -5.0), "brim"),
            gbox((-5.35, 28.0, -5.0), (-4.15, 31.6, -4.4), "brim"), gbox((4.15, 28.0, -5.0), (5.35, 31.6, -4.4), "brim"),
            gbox((-5.2, 24.0, -4.85), (-4.15, 28.0, -4.4), "brim"), gbox((4.15, 24.0, -4.85), (5.2, 28.0, -4.4), "brim"),
            # светящийся кант по краю проёма
            gbox((-4.15, 31.4, -5.1), (4.15, 31.6, -4.9), "rune_band"),
            gbox((-4.35, 24.2, -5.1), (-4.15, 31.4, -4.9), "rune_band"),
            gbox((4.15, 24.2, -5.1), (4.35, 31.4, -4.9), "rune_band"),
            # шов серебряной нитью по куполу и спине, руны-вышивки на боках
            gbox((-0.2, 34.0, -1.6), (0.2, 34.1, 2.2), "seam"),
            gbox((-0.2, 25.0, H1 + 0.02), (0.2, 32.3, H1 + 0.12), "seam"),
            *[gbox((sx * H1 if sx > 0 else -5.25, y0, z0), (5.25 if sx > 0 else -H1, y0 + 0.35, z0 + 0.35), "rune_band")
              for sx in (-1, 1) for (y0, z0) in ((29.85, -0.18), (27.95, -0.18), (28.9, -1.05), (28.9, 0.7), (28.9, -0.18))]]
    # тень капюшона на лице: полупрозрачная пластина перед лицом — сверху и по краям гуще, к низу тает (рисует
    # слой GearRenderers.FaceShade; в основном проходе кость скрыта: «вырезающий» рендер сделал бы её чёрной)
    face_shade = GP("face_shade", (0, 24, 0), [gbox((-4.15, 24.2, -4.62), (4.15, 31.6, -4.56), "face_shade")])
    head = GP("hood", (0, 24, 0), hood, children=[
        GP("brow_gem", (0, 32.5, -5.2), [gbox((-0.6, 31.9, -5.35), (0.6, 33.1, -5.0), "gem")]),
        GP("hood_tip", (0, 32.5, H1), [gbox((-2.5, 29.5, H1), (2.5, 33.0, 6.4), "hood"),
                                       gbox((-1.6, 28.0, 6.4), (1.6, 31.6, 7.6), "hood"),
                                       gbox((-0.7, 26.6, 7.6), (0.7, 29.8, 8.8), "hood"),
                                       gbox((-0.35, 26.0, 8.8), (0.35, 27.2, 9.3), "rune_band")]),
        orbit("crown", (0, 36.5, 0), 4.5, 3, 1.0, 2.0, role="shard")])
    robe = [gbox((-4.5, 11.75, -2.75), (4.5, 24.5, 2.75), "cloth"),
            gbox((-5.25, 20.25, -3.3), (5.25, 24.6, 3.3), "pelerine"),
            gbox((-5.4, 19.85, -3.45), (5.4, 20.25, 3.45), "trim"),
            # открытый перед: полы с серебряными краями, между ними — тёмная туника и светящаяся руна
            gbox((-1.3, 14.0, -2.95), (-0.9, 19.85, -2.75), "seam"), gbox((0.9, 14.0, -2.95), (1.3, 19.85, -2.75), "seam"),
            gbox((-0.9, 14.0, -2.85), (0.9, 19.85, -2.75), "tunic"),
            gbox((-0.2, 14.75, -2.95), (0.2, 19.25, -2.85), "rune_band"),
            gbox((-4.75, 13.0, -3.0), (4.75, 14.0, 3.0), "sash")]
    # п. 4.72: зубчатый край пелерины спереди — серебряные зубцы со светящимися кончиками
    for i in range(6):
        x0 = -4.85 + i * 1.72
        robe += [gbox((x0, 19.2, -3.45), (x0 + 0.8, 19.85, -3.3), "trim"),
                 gbox((x0 + 0.25, 18.95, -3.45), (x0 + 0.55, 19.2, -3.3), "rune_band")]
    # цепочки от броши к краям пелерины — провисают, звенья поочерёдно вдоль и поперёк
    for side in (-1, 1):
        for i, (cx, cy) in enumerate(((1.75, 21.55), (2.5, 21.2), (3.25, 21.05), (4.0, 21.2), (4.7, 21.55))):
            w, h = (0.7, 0.35) if i % 2 == 0 else (0.35, 0.6)
            robe.append(gbox((side * cx - w / 2, cy - h / 2, -3.6), (side * cx + w / 2, cy + h / 2, -3.42), "trim"))
    def diamond(cx, cy, z0, z1, r=1.1):
        """Вышитая руна-ромб (п. 4.72): контур ступенями и точка в середине."""
        return [gbox((cx - 0.3, cy + r - 0.35, z0), (cx + 0.3, cy + r, z1), "rune_band"),
                gbox((cx - 0.3, cy - r, z0), (cx + 0.3, cy - r + 0.35, z1), "rune_band"),
                gbox((cx - r, cy - 0.35, z0), (cx - r + 0.35, cy + 0.35, z1), "rune_band"),
                gbox((cx + r - 0.35, cy - 0.35, z0), (cx + r, cy + 0.35, z1), "rune_band"),
                gbox((cx - r + 0.35, cy + 0.35, z0), (cx - 0.3, cy + r - 0.35, z1), "rune_band"),
                gbox((cx + 0.3, cy + 0.35, z0), (cx + r - 0.35, cy + r - 0.35, z1), "rune_band"),
                gbox((cx - r + 0.35, cy - r + 0.35, z0), (cx - 0.3, cy - 0.35, z1), "rune_band"),
                gbox((cx + 0.3, cy - r + 0.35, z0), (cx + r - 0.35, cy - 0.35, z1), "rune_band"),
                gbox((cx - 0.2, cy - 0.2, z0), (cx + 0.2, cy + 0.2, z1), "rune_band")]
    cape_low = GP("cape_low", (0, 8.0, 3.55), [gbox((-5.8, 1.5, 3.25), (5.8, 8.0, 3.85), "cape"),
                                               gbox((-5.95, 0.9, 3.2), (5.95, 1.5, 3.9), "rune_band"),
                                               gbox((-1.0, 5.8, 3.85), (1.0, 6.15, 4.0), "rune_band"),
                                               gbox((-0.6, 5.2, 3.85), (0.6, 5.8, 4.0), "rune_band"),
                                               gbox((-0.25, 4.6, 3.85), (0.25, 5.2, 4.0), "rune_band")])
    cape_mid = GP("cape_mid", (0, 15.0, 3.55), [gbox((-5.4, 8.0, 3.25), (5.4, 15.0, 3.85), "cape"),
                                                *diamond(0, 11.5, 3.85, 4.0, r=0.9)], children=[phys("phys_cape_low", cape_low)])
    cape = GP("cape", (0, 22.0, 3.55), [gbox((-5.0, 15.0, 3.25), (5.0, 22.0, 3.85), "cape")]
              + diamond(0, 18.3, 3.85, 4.0), children=[phys("phys_cape_mid", cape_mid)])
    # знак Пустоты за спиной: кольцо осколков и ромб вокруг тёмного камня, медленно вращается (п. 4.72)
    sigil = []
    for k in range(8):
        a = math.tau * k / 8
        cx, cy = 3.1 * math.cos(a), 18.5 + 3.1 * math.sin(a)
        sigil.append(gbox((cx - 0.35, cy - 0.35, 6.1), (cx + 0.35, cy + 0.35, 6.4), "rune_band"))
    for (dx, dy) in ((0, 1.5), (0, -1.5), (1.5, 0), (-1.5, 0)):
        sigil.append(gbox((dx - 0.3, 18.5 + dy - 0.3, 6.1), (dx + 0.3, 18.5 + dy + 0.3, 6.4), "shard"))
    sigil.append(gbox((-0.5, 18.0, 6.05), (0.5, 19.0, 6.45), "rift"))
    void_sigil = GP("void_sigil", (0, 18.5, 6.25), sigil, floating=True)
    chest = GP("chest_plate", (0, 24, 0), robe, children=[
        GP("brooch", (0, 22, -3.45), [gbox((-1.3, 21.0, -3.6), (1.3, 23.0, -3.3), "trim"),
                                      gbox((-0.65, 21.35, -3.85), (0.65, 22.65, -3.6), "rift")]),
        phys("phys_cape", cape), void_sigil])
    # талисманы на поясе: камень Пустоты на цепочке у бедра, качается (п. 4.72)
    talisman = GP("talisman_r", (-3.6, 11.5, -3.1), [gbox((-3.75, 10.0, -3.2), (-3.45, 11.5, -3.0), "trim"),
                                                    gbox((-4.15, 9.85, -3.35), (-3.05, 10.1, -2.85), "trim"),
                                                    gbox((-4.05, 8.6, -3.3), (-3.15, 9.85, -2.9), "rift")])
    # п. 4.77: полы спереди — по одной на ногу (между ними разрез), из двух звеньев: верхнее толкает бедро, нижнее
    # запаздывает волной, как ткань; на каждой — ромбы Пустоты (без лент: лента с ромбом читалась крестом),
    # серебряная кайма снизу и по краю разреза
    flap_low = GP("flap_low_r", (-2.05, 6.4, -3.45), [gbox((-3.9, 1.3, -3.62), (-0.35, 6.4, -3.3), "cape"),
                                                     gbox((-4.05, 0.75, -3.67), (-0.2, 1.3, -3.25), "trim"),
                                                     gbox((-0.5, 1.3, -3.66), (-0.3, 6.4, -3.6), "trim"),
                                                     *diamond(-2.05, 3.9, -3.75, -3.6, r=0.7)])
    flap_r = GP("flap_r", (-2.0, 11.5, -3.4), [gbox((-3.8, 6.35, -3.58), (-0.35, 11.5, -3.28), "cape"),
                                              gbox((-0.5, 6.35, -3.62), (-0.3, 11.5, -3.56), "trim"),
                                              *diamond(-2.05, 9.0, -3.7, -3.55, r=1.0)],
                children=[phys("phys_flap_low_r", flap_low)])
    belt = GP("belt", (0, 12, 0), [gbox((-4.75, 11.5, -3.0), (4.75, 13.0, 3.0), "sash"),
                                   gbox((-1.0, 11.6, -3.25), (1.0, 12.9, -3.0), "trim")], children=[
        phys("phys_talisman_r", talisman), mirror_gp(phys("phys_talisman_r", talisman), "phys_talisman_l"),
        phys("phys_flap_r", flap_r), mirror_gp(phys("phys_flap_r", flap_r), "phys_flap_l")])
    sleeve = GP("sleeve_r", (-6.0, 19.0, 0), [gbox((-8.65, 15.0, -2.7), (-3.35, 19.0, 2.7), "cloth"),
                                             *[gbox((-8.75, y0, z0), (-8.65, y0 + 0.35, z0 + 0.35), "rune_band")
                                               for (y0, z0) in ((17.85, -0.18), (16.15, -0.18), (17.0, -1.0), (17.0, 0.65), (17.0, -0.18))],
                                             gbox((-8.9, 11.2, -2.95), (-3.1, 15.0, 2.95), "cloth"),
                                             gbox((-9.05, 10.6, -3.1), (-2.95, 11.2, 3.1), "rune_band")])
    arm_r = GP("mantle_r", (-5, 22, 0), [gbox((-8.5, 19.0, -2.6), (-3.5, 24.6, 2.6), "cloth"),
                                         gbox((-8.8, 21.6, -2.9), (-3.4, 24.8, 2.9), "pelerine"),
                                         gbox((-8.95, 21.25, -3.05), (-3.3, 21.6, 3.05), "trim"),
                                         gbox((-9.0, 22.4, -0.8), (-8.8, 24.2, 0.8), "rune_band")],
               children=[sleeve, orbit("ring_r", (-6, 12.0, 0), 4.3, 3, 0.5, 0.75, role="shard")])  # без кристалла над плечом (п. 4.73)
    leg_r = GP("skirt_r", (-2, 12, 0), [gbox((-4.55, 7.0, -2.85), (0.0, 12.8, 2.85), "cloth"),
                                        gbox((-4.9, 2.0, -2.55), (0.0, 7.0, 2.55), "cloth"),   # подол — со скошенными
                                        gbox((-4.4, 2.0, -3.05), (0.0, 7.0, 3.05), "cloth"),   # углами (п. 4.71)
                                        gbox((-4.75, 6.75, -2.95), (0.0, 7.25, 2.95), "trim"),
                                        gbox((-5.0, 1.4, -2.65), (0.0, 2.0, 2.65), "rune_band"),
                                        gbox((-4.5, 1.4, -3.15), (0.0, 2.0, 3.15), "rune_band")])
    # мягкий сапог (п. 4.71): голенище гранёное, носок острый и скруглённый ступенями, пятка круглая, подошва овальная
    boot_r = GP("boot_r", (-2, 12, 0), chamfer_y((-4.5, 0, -3), (0.5, 4.5, 2.5), 0.45, "wrap")
                + round_sole(-4.85, 0.85, -5.0, 2.95, -0.5, 0.0)
                + [gbox((-4.25, 0, -4.1), (0.25, 2, -3.0), "mantle"),
                   gbox((-3.6, 0.1, -4.75), (-0.4, 1.5, -4.1), "mantle"),
                   gbox((-2.9, 0.2, -5.3), (-1.1, 1.0, -4.75), "mantle"),
                   gbox((-3.9, 0, 2.5), (-0.4, 1.8, 2.9), "mantle"),
                   gbox((-3.4, 0, 2.9), (-0.6, 1.2, 3.2), "mantle")]
                + chamfer_y((-4.75, 2.5, -3.25), (0.75, 3.0, 2.75), 0.6, "rune_band"),
                children=[orbit("mote_r", (-2, 2.5, 0), 3.5, 1, 0.75, 1.25, role="shard")])
    # подкладки головы нет: лицо открыто, голову и второй слой скина ArmorFit не прячет
    gear_model("void_armor", armor_bones(head, chest, belt, arm_r, leg_r, boot_r, head_liner=False, head_extra=(face_shade,)),
               void_armor_skin(), 128, 256)


# --- Звёздное серебро (п. 4.109): серебро, ночная эмаль со звёздами и лунный камень ---

MOONSTONE = 0x6F96EA   # лунный камень: голубой, блик и тень — из gem_brush (п. 4.109)
SC = 0xC8DCFF                                                                      # свечение — лунный свет
NIGHT = [0x04071A, 0x08102E, 0x101A44, 0x1A285E, 0x26387C, 0x364E9C]               # ночная эмаль и плащ
EBONY = [0x0E0C12, 0x1C1824, 0x2C2636, 0x3E364A, 0x524860, 0x6A5E7A]               # чёрное дерево рукоятей
GRIP_NIGHT = [0x070A1C, 0x0E1530, 0x141E40, 0x1A274E, 0x21305C, 0x2A3B6C]          # обмотка: витки без резкой клетки
ARMOR_SILVER = [0x1A202C, 0x3A4456, 0x5E6C84, 0x8898B0, 0xB4C2D6, 0xDCE6F2]        # серебро лат — темнее слитка
SILVER_LEATHER = [0x0A0C12, 0x161A24, 0x232937, 0x333B4D, 0x465166, 0x5C6880]      # тёмно-серая кожа


def starry(pal, tone=2, density=14, cloth=False):
    """Ночная эмаль (п. 4.109): ровный тёмно-синий с переливом (у плаща — с мягкими складками) и редкие звёзды по
    пикселю модели вразброс, светятся; звёзды не ближе пикселя друг к другу и не у края — ряды у кромки читались
    строчкой. Только на гранях от 3×3."""
    base = clean_cloth(pal, tone) if cloth else polished(pal, tone, bevel=False)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face in ("up", "down") or w < 3 or h < 3:
            return
        used = []
        for _ in range(max(1, (w * h) // density)):
            sx, sy = x + rnd.randrange(1, w - 1), y + rnd.randrange(1, h - 1)
            if any(abs(sx - a) <= 1 and abs(sy - b) <= 1 for a, b in used):
                continue
            used.append((sx, sy))
            c = 0xFFFFFF if rnd.random() < 0.3 else mix(SC, 0xFFFFFF, 0.25)
            t.put(sx, sy, c)
            g.put(sx, sy, c)
    return brush


def starsilver_skin():
    return Skin({
        "*": polished(STARSILVER, 3),
        "blade": blade_brush(STARSILVER),
        "edge": blade_brush(STARSILVER),
        "ridge": polished(STARSILVER, 4, bevel=False),
        "head": polished(STARSILVER, 3),
        "trim": polished(STARSILVER, 3),
        "guard": polished(STARSILVER, 3),
        "enamel": starry(NIGHT),
        "grip": wrap_brush(GRIP_NIGHT),
        "handle": layered(surface(EBONY, 1, 2), on_faces(ALL_FACES, grain(EBONY))),
        # лунный камень — голубой с бликом: из бледного SC камень светился сплошным белым пятном (у камеры — кляксой)
        "gem": moon_gem_brush(MOONSTONE),
        "glyph": glow_fill(SC, 0xFFFFFF),
        "spark": glow_fill(0xFFFFFF),
    })


def starsilver_armor_skin():
    """Латы Звёздного серебра — чистые пластины (как п. 4.60), тёмная кожа, ночной плащ со звёздами."""
    sk = starsilver_skin()
    plate_s = clean_plate(ARMOR_SILVER, 3)
    sk.brushes.update({"*": plate_s, "metal": plate_s, "trim": clean_plate(STARSILVER, 3),
                       # выпуклость кирасы — без фаски: ярусы с кромкой читались квадратом в квадрате, мишенью
                       "dome": polished(ARMOR_SILVER, 3, bevel=False),
                       "leather": clean_cloth(SILVER_LEATHER, 2), "strap": clean_plate(SILVER_LEATHER, 3),
                       "cloak": starry(NIGHT, 2, 16, cloth=True), "enamel": starry(NIGHT, 2, 10),
                       "sole": sole_plate(ARMOR_SILVER, 2),
                       "liner": clean_cloth([0x05060A, 0x0A0C12, 0x12151C, 0x1A1E28, 0x242936, 0x303644], 2)})
    return sk


def rod_x(x0, x1, cy, cz, r, role, st=0.03):
    """Круглый брусок вдоль x (п. 4.109): как round4, но ось — поперёк рукояти (боёк молотка)."""
    a, b, c = 0.38, 0.68, 0.88
    x0, x1 = min(x0, x1), max(x0, x1)
    return [gbox((x0, cy - r * a, cz - r), (x1, cy + r * a, cz + r), role),
            gbox((x0 + st, cy - r, cz - r * a), (x1 - st, cy + r, cz + r * a), role),
            gbox((x0 + st * 0.5, cy - r * b, cz - r * c), (x1 - st * 0.5, cy + r * b, cz + r * c), role),
            gbox((x0 + st * 1.5, cy - r * c, cz - r * b), (x1 - st * 1.5, cy + r * c, cz + r * b), role)]


def star_handle(top):
    """Рукоять инструментов Звёздного серебра: чёрное дерево, обмотка ночной кожей, серебряные пояски, навершие —
    капля (шар и острие под ним)."""
    return (round4((-0.9, -4.5, -0.9), (0.9, top, 0.9), "handle")
            + round4((-1.12, -3.5, -1.12), (1.12, 2.9, 1.12), "grip", st=0.03)
            + round4((-1.38, 2.9, -1.38), (1.38, 3.45, 1.38), "trim", st=0.03)
            + round4((-1.38, -4.1, -1.38), (1.38, -3.5, 1.38), "trim", st=0.03)
            + sphere(0, -5.15, 0, 1.1, "trim")
            + round4((-0.5, -6.85, -0.5), (0.5, -6.05, 0.5), "trim", st=0.02))


def moon_orb(y):
    """Парящий лунный камень над бойком (вместо кристалла Эфирной стали): круглый, светится."""
    return GP("crystal", (0, y, 0), sphere(0, y, 0, 0.85, "gem"), floating=True)


STAR_BLADE = [(6.2, 1.2), (8.6, 1.05), (13.0, 1.5), (18.5, 2.2), (21.5, 2.3), (24.0, 1.95), (26.6, 1.25),
              (28.7, 0.55), (29.9, 0.12)]


def starsilver_sword_parts():
    """Меч Звёздного серебра (п. 4.109): свой силуэт — клинок-лист (у гарды узкий, шире всего на двух третях, к острию
    сходится плавной дугой), посередине ребро, дола нет; гарда — два узких листа, опущенных к руке (у Эфирной стали
    крылья с шариками вверх, у Пустоты — коготь и шип); серебряная муфта с лунным камнем; навершие — капля; вокруг
    клинка — три звезды и искры."""
    hilt = round4((-0.95, -3.6, -0.95), (0.95, 3.0, 0.95), "grip") \
        + round4((-1.22, -3.95, -1.22), (1.22, -3.35, 1.22), "trim", st=0.03) \
        + round4((-1.3, 2.75, -1.3), (1.3, 3.3, 1.3), "trim", st=0.03)
    hilt += sphere(0, -4.95, 0, 1.15, "trim") + round4((-0.55, -6.75, -0.55), (0.55, -5.95, 0.55), "trim", st=0.02) \
        + round4((-0.28, -7.45, -0.28), (0.28, -6.75, 0.28), "trim", st=0.02)
    hilt += round_xy(0, 4.55, -1.15, 1.15, 1.75, 1.3, "guard", st=0.04)

    def mid(x):                                   # средняя линия листа гарды: от муфты в сторону и вниз к руке
        return 4.5 - 0.17 * max(0.0, x - 1.5) ** 1.6

    def half(x):                                  # лист: у муфты широкий, к концу острый
        k = min(1.0, (x - 1.5) / 5.3)
        return 1.05 * (1 - k) ** 0.7 + 0.12

    leaf = strips_x(1.5, 6.8, 0.4, lambda x: (mid(x) - half(x), mid(x) + half(x)), lambda x: 0.68 - 0.08 * (x - 1.5), "guard")
    hilt += leaf + mirror_x(leaf)
    hilt += strips_y(5.75, 7.2, 0.4, lambda y: 1.15 - 0.12 * (y - 5.75), 0.6, "trim")              # язычок на клинок
    hilt += blade_layers(6.2, 29.9, lambda y: lerp_pts(STAR_BLADE, y), 0.42, 0.2)
    hilt += strips_y(7.2, 27.2, 0.5, lambda y: 0.3 if y < 24.0 else max(0.08, 0.3 - 0.07 * (y - 24.0)), 0.5, "ridge")
    return [GP("sword", (0, 0, 0), hilt, children=[
        GP("gem", (0, 4.55, 0), cabochon(0, 4.55, -1.55, -1.13, 0.72, "gem", 0.82) + cabochon(0, 4.55, 1.13, 1.55, 0.72, "gem", 0.82)),
        orbit("orbit", (0, 17, 0), 3.2, 3, 0.45, 0.45),
        spark("spark_a", (-2.6, 21.5, 0)), spark("spark_b", (2.7, 13.5, 0)), spark("spark_c", (0, 25.5, -1.2))])]


def starsilver_pickaxe_parts():
    """Кирка (п. 4.109): с одной стороны длинный клюв дугой вниз к острию, с другой — короткий круглый молоток с
    плоским бойком (у Эфирной стали — два одинаковых плеча, у Пустоты — парящие); муфта с эмалевым пояском."""
    base = star_handle(19) + round4((-1.75, 16.9, -1.6), (1.75, 22.5, 1.6), "trim", st=0.04) \
        + round4((-1.95, 18.95, -1.8), (1.95, 20.15, 1.8), "enamel", st=0.03) \
        + round4((-1.3, 22.5, -1.15), (1.3, 23.2, 1.15), "trim", st=0.03)

    def yc(x):
        return 20.0 - 0.062 * (x - 1.7) ** 2

    def hh(x):
        return max(0.1, 1.5 - 0.13 * (x - 1.7))

    # шаг 0,25: клюв круто загибается вниз — при шаге 0,5 полоски кромки расходились по высоте пилой
    beak = (strips_x(1.7, 12.6, 0.25, lambda x: (yc(x) - hh(x), yc(x) + hh(x) - 0.36), lambda x: max(0.25, 1.2 - 0.075 * (x - 1.7)), "head")
            + strips_x(1.7, 12.6, 0.25, lambda x: (yc(x) + hh(x) - 0.55, yc(x) + hh(x)), lambda x: max(0.2, 0.95 - 0.06 * (x - 1.7)), "edge"))
    hammer = rod_x(-1.7, -4.9, 19.55, 0, 1.3, "head") + rod_x(-4.9, -5.6, 19.55, 0, 1.55, "trim") \
        + rod_x(-3.05, -3.6, 19.55, 0, 1.48, "enamel")
    # клюв — на −x, молоток — на +x: от первого лица к камере повёрнута сторона −x (как у Эфирной стали); на +x клюв
    # уходил за край экрана, и в руке был виден один молоток
    base += mirror_x(beak) + mirror_x(hammer) + cabochon(0, 19.55, -2.22, 2.22, 0.62, "gem", 0.62)
    return [GP("tool", (0, 0, 0), base, children=[orbit("orbit", (0, 10, 0), 2.6, 3, 0.45, 0.45), moon_orb(26.4)])]


def starsilver_axe_parts():
    """Топор (п. 4.109): двулезвийный — по обе стороны муфты лезвие-полудиск с выпуклой кромкой (у Эфирной стали —
    одно лезвие с бородой и обух-шип); муфта с эмалевым пояском и лунным камнем."""
    base = star_handle(21) + round4((-1.6, 15.2, -1.45), (1.6, 21.4, 1.45), "trim", st=0.04) \
        + round4((-1.75, 17.7, -1.6), (1.75, 18.9, 1.6), "enamel", st=0.03) + ball(0, 21.95, 0, 0.55, "trim")
    yc = 18.3

    def half(x):                                  # полувысота: у муфты узко, к кромке — полудиск
        k = min(1.0, (x - 1.5) / 5.1)
        return 1.25 + 3.15 * k ** 0.75

    def rim(x):                                   # выпуклая кромка — дуга
        return 4.4 * max(0.0, 1 - ((x - 6.6) / 1.5) ** 2) ** 0.5

    blade = (strips_x(1.5, 6.6, 0.45, lambda x: (yc - half(x), yc + half(x)), lambda x: 0.62 - 0.04 * (x - 1.5), "head")
             + strips_x(6.6, 8.1, 0.3, lambda x: (yc - rim(x), yc + rim(x)), 0.28, "edge"))
    base += blade + mirror_x(blade) + cabochon(0, yc, -1.9, 1.9, 0.6, "gem", 0.6)
    return [GP("tool", (0, 0, 0), base, children=[orbit("orbit", (0, 9, 0), 2.6, 3, 0.45, 0.45), moon_orb(24.8)])]


def starsilver_shovel_parts():
    """Лопата (п. 4.109): штык-лист — от плеч к острию дугой, посередине ребро (у Эфирной стали — штык с упором
    и скруглённым носом); у основания ребра — лунный камень."""
    base = star_handle(15) + round4((-1.4, 13.8, -1.2), (1.4, 16.8, 1.2), "trim", st=0.04) \
        + round4((-1.55, 14.6, -1.35), (1.55, 15.6, 1.35), "enamel", st=0.03)

    def w(y):
        if y < 18.4:
            return 3.0 + 0.9 * (y - 16.4) / 2.0
        k = min(1.0, (y - 18.4) / 9.0)
        return 3.9 * (1 - k ** 2.4) ** 0.55

    blade = (strips_y(16.4, 27.4, 0.5, lambda y: w(y) - 0.5 if w(y) - 0.5 > 0.12 else None, 0.5, "head")
             + strips_y(16.4, 27.4, 0.5, w, 0.26, "edge")
             + strips_y(16.9, 24.5, 0.5, lambda y: 0.62 - 0.06 * (y - 16.9), 0.72, "ridge")
             + cabochon(0, 17.6, -0.98, 0.98, 0.55, "gem", 0.62))
    base += blade
    return [GP("tool", (0, 0, 0), base, children=[orbit("orbit", (0, 8, 0), 2.6, 3, 0.45, 0.45), moon_orb(29.8)])]


STAR_TOOL_PARTS = {"sword": starsilver_sword_parts, "pickaxe": starsilver_pickaxe_parts, "axe": starsilver_axe_parts,
                   "shovel": starsilver_shovel_parts}


def starsilver_armor():
    """Латы Звёздного серебра (п. 4.109): лёгкий страж ночи. Шлем открытый — лицо видно: круглый купол из ярусов
    с низким гребнем, ночная эмаль со звёздами на лобной ленте и лунный камень, нащёчники, кожаный назатыльник.
    Кираса — скруглённые пластины поверх тёмной кожи, ворот, внизу эмалевый поясок; лунная застёжка на вороте держит
    короткий звёздный плащ (три звена на физике, как у Мантии Пустоты). Наплечники-купола, наручи с эмалью; кожаные
    штаны, круглые наколенники, поножи и сапоги. Без вертикальных полос посередине (с поясом они читались крестом)."""
    H0, H1 = 4.6, 5.1
    shell = []
    for i, (y0, y1, r) in enumerate(((32.4, 33.0, 4.45), (33.0, 33.5, 3.95), (33.5, 33.9, 3.2), (33.9, 34.2, 2.2))):
        shell += round4((-r, y0, -r), (r, y1, r), "metal", st=0.02 + 0.01 * i)
    shell += round4((-0.42, 34.1, -3.3), (0.42, 34.55, 3.6), "trim", st=0.02)                       # низкий гребень
    shell += [gbox((-H1, 26.0, -4.45), (-H0, 32.45, 4.3), "metal"), gbox((H0, 26.0, -4.45), (H1, 32.45, 4.3), "metal"),
              gbox((-H1, 24.6, -3.2), (-H0, 26.05, 4.3), "metal"), gbox((H0, 24.6, -3.2), (H1, 26.05, 4.3), "metal"),
              gbox((-4.45, 24.6, H0), (4.45, 32.45, H1), "metal"),
              gbox((-4.95, 24.65, 4.3), (-4.3, 32.3, 4.95), "metal"), gbox((4.3, 24.65, 4.3), (4.95, 32.3, 4.95), "metal"),
              gbox((-H1, 31.05, -4.95), (H1, 32.55, -4.45), "metal"),                                 # лобная пластина
              gbox((-H1 - 0.1, 30.1, -5.05), (H1 + 0.1, 31.05, -4.45), "enamel"),                    # лобная лента
              gbox((-H1 - 0.15, 29.85, -5.1), (H1 + 0.15, 30.1, -4.4), "trim"),
              gbox((-4.3, 23.7, 4.9), (4.3, 25.3, 5.6), "strap"),                                     # назатыльник
              gbox((-4.4, 23.45, 5.0), (4.4, 23.7, 5.7), "trim")]
    # Обруч эмали вокруг всей головы (продолжение лобной ленты), кант по низу боков и пологая выпуклость под обручем
    # на боках и затылке: плоские боковые плиты сбоку читались коробкой. Выпуклость — один ярус без фаски (два яруса
    # с кромкой — «мишень», как ярусы кирасы).
    band = [gbox((-H1 - 0.12, 30.1, -4.45), (-H1, 31.05, 4.45), "enamel"),
            gbox((-H1 - 0.16, 29.85, -4.45), (-H1, 30.1, 4.45), "trim"),
            gbox((-H1 - 0.1, 25.95, -4.4), (-H1 + 0.05, 26.3, 4.25), "trim"),
            gbox((-H1 - 0.22, 26.8, -3.1), (-H1, 29.45, 3.9), "dome"),
            gbox((-H1 - 0.22, 26.55, -2.8), (-H1, 29.7, 3.6), "dome")]
    shell += band + mirror_x(band)
    shell += [gbox((-4.45, 30.1, H1), (4.45, 31.05, H1 + 0.12), "enamel"),
              gbox((-4.45, 29.85, H1), (4.45, 30.1, H1 + 0.16), "trim"),
              gbox((-3.6, 26.8, H1), (3.6, 29.45, H1 + 0.22), "dome"),
              gbox((-3.3, 26.55, H1), (3.3, 29.7, H1 + 0.22), "dome"),
              gbox((-5.12, 30.1, 4.45), (-4.45, 31.05, 5.12), "enamel"),
              gbox((4.45, 30.1, 4.45), (5.12, 31.05, 5.12), "enamel")]
    cheek = [gbox((-H1, 25.0, -4.95), (-4.15, 29.85, -3.2), "metal"),
             gbox((-H1 + 0.15, 24.5, -4.75), (-4.25, 25.05, -3.4), "metal"),                          # скруглённый низ
             gbox((-H1 - 0.15, 25.4, -4.7), (-H1, 29.4, -3.5), "trim")]
    head = GP("helmet", (0, 24, 0), shell + cheek + mirror_x(cheek), children=[
        GP("brow_gem", (0, 30.6, -5.2), cabochon(0, 30.6, -5.35, -5.0, 0.62, "gem", 0.55))])
    # --- кираса: пластины поверх кожаной куртки, скруглены ярусами; эмалевый поясок; ворот; лунная застёжка
    chest_boxes = [gbox((-4.5, 11.75, -2.75), (4.5, 24.25, 2.75), "leather"),
                   gbox((-4.05, 16.0, -3.25), (4.05, 23.7, -2.75), "metal"),
                   # верх груди — две горизонтальные пластины внахлёст под воротом (выпуклость из овала давала
                   # вертикальную планку — с поясом читался крест)
                   gbox((-3.85, 21.75, -3.5), (3.85, 23.55, -3.2), "metal"),
                   gbox((-3.65, 20.2, -3.42), (3.65, 21.85, -3.15), "metal"),
                   gbox((-3.95, 21.6, -3.55), (3.95, 21.78, -3.45), "trim"),
                   gbox((-4.15, 15.35, -3.35), (4.15, 16.05, -2.7), "enamel"),
                   gbox((-4.2, 15.1, -3.4), (4.2, 15.38, -2.65), "trim"),
                   gbox((-4.05, 16.0, 2.75), (4.05, 23.7, 3.25), "metal"),
                   gbox((-3.6, 21.0, 3.2), (3.6, 23.4, 3.45), "metal"),
                   gbox((-4.15, 15.35, 2.7), (4.15, 16.05, 3.35), "enamel"),
                   gbox((-3.2, 23.7, -3.2), (3.2, 24.85, 3.2), "metal"),                                  # ворот
                   gbox((-3.35, 24.85, -3.35), (3.35, 25.15, 3.35), "trim")]
    for side in (-1, 1):  # кожаные ремни по бокам связывают нагрудник и наспинник
        x0, x1 = (-4.65, -4.5) if side < 0 else (4.5, 4.65)
        for y0 in (18.0, 21.4):
            chest_boxes += [gbox((x0, y0, -2.85), (x1, y0 + 0.65, 2.85), "strap")]
    cape_low = GP("cape_low", (0, 8.6, 3.55), [gbox((-5.6, 2.6, 3.25), (5.6, 8.6, 3.85), "cloak"),
                                               gbox((-5.75, 2.1, 3.2), (5.75, 2.6, 3.9), "trim")])
    cape_mid = GP("cape_mid", (0, 15.2, 3.55), [gbox((-5.25, 8.6, 3.25), (5.25, 15.2, 3.85), "cloak")],
                  children=[phys("phys_cape_low", cape_low)])
    cape = GP("cape", (0, 23.0, 3.55), [gbox((-4.9, 15.2, 3.25), (4.9, 23.0, 3.85), "cloak"),
                                        gbox((-5.0, 22.6, 3.2), (5.0, 23.3, 3.9), "trim")],
              children=[phys("phys_cape_mid", cape_mid)])
    chest = GP("chest_plate", (0, 24, 0), chest_boxes, children=[
        GP("brooch", (0, 23.3, -3.55), round_xy(0, 23.3, -3.75, -3.3, 0.95, 0.8, "trim", st=0.03)
           + cabochon(0, 23.3, -3.95, -3.7, 0.6, "gem", 0.5)),
        phys("phys_cape", cape)])
    # --- пояс с пряжкой-камнем; над бёдрами — по две скруглённые пластины (набедренники на физике)
    lames = [gbox((-4.6, 9.9, -3.25), (-0.55, 11.6, -2.95), "metal"),
             gbox((-4.4, 8.4, -3.38), (-0.75, 10.0, -3.08), "metal"),
             gbox((-4.5, 8.1, -3.45), (-0.65, 8.42, -3.05), "trim")]
    tasset_r = GP("tasset_r", (-2.6, 11.6, -3.05), lames)
    belt = GP("belt", (0, 12, 0), [gbox((-4.6, 11.5, -2.85), (4.6, 13.0, 2.85), "strap"),
                                   gbox((-1.15, 11.6, -3.15), (1.15, 12.9, -2.85), "trim")], children=[
        GP("buckle", (0, 12.25, -3.2), cabochon(0, 12.25, -3.4, -3.12, 0.4, "gem", 0.36)),
        phys("phys_tasset_r", tasset_r), mirror_gp(phys("phys_tasset_r", tasset_r), "phys_tasset_l")])
    # --- наплечник-купол из двух ярусов, кожаный рукав, наруч с эмалевым пояском
    arm = (chamfer_y((-8.85, 22.2, -2.85), (-3.75, 24.75, 2.85), 0.75, "metal")
           + chamfer_y((-8.35, 24.75, -2.35), (-4.25, 25.35, 2.35), 0.6, "metal")
           + chamfer_y((-9.1, 20.85, -2.75), (-4.0, 22.25, 2.75), 0.6, "metal")
           + [gbox((-9.2, 20.55, -2.85), (-3.95, 20.88, 2.85), "trim"),
              gbox((-8.45, 12.6, -2.45), (-3.55, 21.0, 2.45), "leather"),                # кожаный рукав
              gbox((-8.6, 12.0, -2.6), (-3.4, 12.75, 2.6), "trim")]                      # манжета
           + chamfer_y((-8.6, 12.75, -2.6), (-3.4, 16.2, 2.6), 0.5, "metal")             # наруч
           + chamfer_y((-8.7, 14.0, -2.7), (-3.3, 14.9, 2.7), 0.55, "enamel")
           + chamfer_y((-8.7, 16.2, -2.7), (-3.3, 16.55, 2.7), 0.55, "trim"))
    arm_r = GP("pauldron_r", (-5, 22, 0), arm)
    # --- кожаные штаны, круглый наколенник, гранёные поножи
    leg = ([gbox((-4.45, 7.0, -2.45), (-0.05, 12.75, 2.45), "leather")]
           + chamfer_y((-4.4, 3.75, -2.6), (0.0, 7.0, 2.4), 0.5, "metal")
           + round_xy(-2.0, 6.25, -3.1, -2.55, 1.35, 1.2, "metal", st=0.03)              # наколенник
           + [gbox((-4.55, 5.4, -1.6), (-4.4, 6.9, -0.2), "metal")])
    leg_r = GP("greave_r", (-2, 12, 0), leg)
    boot = (chamfer_y((-4.6, 0.25, -2.75), (0.6, 4.75, 2.6), 0.5, "metal")
            + round_sole(-4.85, 0.85, -3.75, 3.0, -0.25, 0.35)
            + [gbox((-4.35, 0.35, -3.45), (0.35, 2.5, -2.75), "metal"),
               gbox((-3.85, 0.35, -4.0), (-0.15, 1.9, -3.45), "metal"),
               gbox((-3.2, 0.35, -4.4), (-0.8, 1.3, -4.0), "metal"),
               gbox((-4.3, 0.35, 2.6), (0.3, 2.2, 3.0), "metal"),
               gbox((-3.6, 0.35, 3.0), (-0.4, 1.5, 3.3), "metal")]
            + chamfer_y((-4.85, 4.5, -2.95), (0.85, 5.25, 2.8), 0.6, "trim")
            + chamfer_y((-4.75, 2.9, -2.9), (0.75, 3.55, 2.75), 0.55, "enamel"))
    boot_r = GP("boot_r", (-2, 12, 0), boot)
    gear_model("starsilver_armor", armor_bones(head, chest, belt, arm_r, leg_r, boot_r, head_liner=False),
               starsilver_armor_skin(), 128, 256)


def starsilver_gear():
    for kind, fn in STAR_TOOL_PARTS.items():
        name = f"starsilver_{kind}"
        parts = fn()
        for tw, th in ((64, 64), (128, 64), (128, 128), (256, 128), (256, 256)):
            try:
                gear_model(name, parts, starsilver_skin(), tw, th)
                break
            except ValueError:
                continue
        gear_item_json(name, kind, parts)
    starsilver_armor()


# ---------- Броня п. 4.110: Мантия арканиста, Пепельные латы, трофеи зверей ----------
WINE = [0x24060E, 0x420C1C, 0x64162C, 0x86223E, 0xA63452, 0xC44E6C]          # сукно мантии
CREAM = [0x6A5C48, 0x968670, 0xBEAE92, 0xDCCEB2, 0xEEE4CC, 0xFCF6E6]         # жабо, кружево, страницы
TEAL = [0x05221F, 0x0A3A36, 0x115650, 0x1A766E, 0x2A988E, 0x48BAAE]          # кушак
BROWN = [0x180C06, 0x2C180C, 0x422614, 0x5A361E, 0x76492A, 0x96603A]         # кожа сумки, переплёта, сапог
CHARCOAL = [0x0C0C10, 0x18181E, 0x26262E, 0x363640, 0x484854, 0x5E5E6C]      # штаны
AMETHYST = 0x9A68E0
ASH_HORN = [0x0E0A08, 0x201812, 0x34281E, 0x4A3A2C, 0x64503E, 0x86705A]      # рога пепельного шлема
FROST_FUR = [0x5E6A78, 0x7E8A98, 0xA2AEBC, 0xC4CED8, 0xDEE6EC, 0xF4F8FB]
ANTLER = [0x2E2620, 0x4E4438, 0x766A58, 0xA09280, 0xC6BAA4, 0xE6DECC]
ICE = 0x7ED2FF
LYNX_SILVER = [0x606A7C, 0x7A8496, 0x949EB0, 0xAEB6C6, 0xC6CED8, 0xDCE1EA]    # как у Лунной рыси (п. 4.103)
LYNX_LIGHT = [0x9CA4B4, 0xB4BCCA, 0xCAD0DC, 0xDCE2EA, 0xEAEEF4, 0xF6F8FC]
LYNX_DARK = [0x08080C, 0x101018, 0x181822, 0x22222E, 0x2C2C3A, 0x383848]
LYNX_PINK = [mix(c, 0xE8B4B8, 0.35) for c in LYNX_LIGHT]
ARMOR_LINER = [0x05060A, 0x0A0C12, 0x12151C, 0x1A1E28, 0x242936, 0x303644]


def dim_glow(color, glow=0.45, core=None):
    """Тихое свечение (п. 4.110): деталь своего цвета, слой свечения — доля цвета; полное свечение прибавляется
    к освещённой детали (RenderType.eyes) и бледный цвет становился белым."""
    def brush(face, t, g, x, y, w, h, rnd):
        for yy in range(y, y + h):
            for xx in range(x, x + w):
                inner = core and 0 < xx - x < w - 1 and 0 < yy - y < h - 1
                c = core if inner else color
                t.put(xx, yy, c)
                g.put(xx, yy, mix(c, 0x000000, 1.0 - glow))
    return brush


def embers(pal, tone=2, density=70):
    """Пепельное железо (п. 4.110): чистая тёмная пластина и редкие тлеющие искры вразброс — по одному текселю,
    не у края и не рядом друг с другом (искры в пиксель модели светились жёлтыми квадратами-заклёпками)."""
    base = clean_plate(pal, tone)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face in ("up", "down") or w < 3 or h < 3:
            return
        used = []
        for _ in range(max(1, (w * h) // density)):
            if rnd.random() < 0.35:
                continue
            sx, sy = x + rnd.randrange(1, w - 1), y + rnd.randrange(1, h - 1)
            if any(abs(sx - a) <= 2 and abs(sy - b) <= 2 for a, b in used):
                continue
            used.append((sx, sy))
            c = EMBER[1] if rnd.random() < 0.7 else EMBER[2]
            X, Y = sx * t.k + rnd.randrange(t.k), sy * t.k + rnd.randrange(t.k)
            t.fput(X, Y, c)
            g.fput(X, Y, mix(c, 0x000000, 0.5))
    return brush


def fur_dots(pal, col, density=22):
    """Мех с редкими тёмными пятнами (п. 4.110, капюшон рыси): пятна по одному, не парами и не рядами."""
    base = fur(pal, edge=False)

    def brush(face, t, g, x, y, w, h, rnd):
        base(face, t, g, x, y, w, h, rnd)
        if face in ("up", "down") or w < 4 or h < 4:
            return
        used = []
        for _ in range(max(1, (w * h) // density)):
            sx, sy = x + rnd.randrange(1, w - 1), y + rnd.randrange(1, h - 1)
            if any(abs(sx - a) <= 3 and abs(sy - b) <= 3 for a, b in used):
                continue
            used.append((sx, sy))
            t.put(sx, sy, col)
    return brush


def catmull(pts, n):
    """Сглаженная ломаная (Catmull-Rom) через точки: n точек на всю длину."""
    P = [pts[0]] + list(pts) + [pts[-1]]
    out = []
    segs = len(pts) - 1
    for i in range(n):
        u = i / (n - 1) * segs
        k = min(segs - 1, int(u))
        t = u - k
        p0, p1, p2, p3 = P[k], P[k + 1], P[k + 2], P[k + 3]
        t2, t3 = t * t, t * t * t
        out.append(tuple(0.5 * (2 * p1[j] + (-p0[j] + p2[j]) * t + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * t2
                                + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * t3) for j in range(3)))
    return out


def tube(pts, r0, r1, role, step=0.32, tip=None, tip_from=1.0, rib=0.0, seed=0):
    """Изогнутая круглая деталь (п. 4.110): рог, отросток, коготь, кисточка — по сглаженной ломаной в 3D через
    точки pts шагом step бусины-шары (два бруска крестом) с радиусом от r0 к r1. tip — роль конца после доли
    tip_from длины (светящийся кончик); rib — ребристость (кольца на роге). Радиус каждой бусины чуть свой:
    у соседних бусин грани не совпадают (GenGeo иначе разводит их без конца)."""
    L = sum(math.dist(a, b) for a, b in zip(pts, pts[1:]))
    n = max(3, int(L / step) + 1)
    out = []
    for i, (x, y, z) in enumerate(catmull(pts, n)):
        f = i / (n - 1)
        r = (r0 + (r1 - r0) * f) * (1 + rib * math.sin(i * 1.9)) * (1 + 0.011 * math.sin(i * 2.7 + seed))
        rl = tip if tip and f >= tip_from else role
        out += [gbox((x - r * 0.64, y - r, z - r * 0.64), (x + r * 0.64, y + r, z + r * 0.64), rl),
                gbox((x - r, y - r * 0.64 - 0.004, z - r), (x + r, y + r * 0.64 + 0.004, z + r), rl)]
    return out


BEND_OUT = -1     # знак поворота кости вокруг z, уводящий правую (x < 0) деталь наружу (как у рогов оленя, п. 4.102)
BEND_FWD = 1      # знак поворота вокруг x, наклоняющий торчащую вверх деталь вперёд (к −z)


def bend_chain(name, start, segs, r0, r1, role, tip=None, tip_len=0.0, branches=()):
    """Изогнутая деталь из звеньев-костей (п. 4.110): рог, ветвь. Звено — круглый брусок вверх длиной L, в начале —
    изгиб (rz наружу, rx вперёд, в градусах, относительно прежнего звена), в суставе — шар. Бусины tube по всей длине
    давали полосы: тень запекалась на каждом стыке. branches — (номер звена, доля длины, segs, r0, r1) — отростки.
    tip — роль последних tip_len пикселей (светящийся кончик)."""
    total = sum(s[0] for s in segs)
    x, y, z = start
    gps, done = [], 0.0
    for i, (L, rz, rx) in enumerate(segs):
        ra = r0 + (r1 - r0) * done / total
        rb = r0 + (r1 - r0) * (done + L) / total
        r = (ra + rb) / 2
        boxes = []
        cut = L - tip_len if tip and i == len(segs) - 1 else L
        if cut > 0.05:
            boxes += round4((x - r, y - 0.02 * i, z - r), (x + r, y + cut, z + r), role, st=0.02 + 0.004 * i)
        if cut < L:
            rt = rb + (r - rb) * 0.5
            boxes += round4((x - rt, y + max(0.0, cut), z - rt), (x + rt, y + L, z + rt), tip, st=0.02)
        if i:
            boxes += ball(x, y, z, ra * 1.04, role)
        gp = GP(f"{name}{i}" if i else name, (x, y, z), boxes, rot=(BEND_FWD * rx, 0, BEND_OUT * rz))
        for bk, (bi, frac, bsegs, br0, br1) in enumerate(branches):
            if bi == i:
                gp.children.append(bend_chain(f"{name}t{bk}_", (x, y + L * frac, z), bsegs, br0, br1, role, tip=tip,
                                              tip_len=min(0.9, bsegs[-1][0] * 0.5)))
        if gps:
            gps[-1].children.append(gp)
        gps.append(gp)
        y += L
        done += L
    return gps[0]


def rod_z(z0, z1, cx, cy, r, role, st=0.03):
    """Круглый брусок вдоль z (п. 4.110): как rod_x, ось — вперёд-назад (меховой валик по бокам головы)."""
    a, b, c = 0.38, 0.68, 0.88
    z0, z1 = min(z0, z1), max(z0, z1)
    return [gbox((cx - r, cy - r * a, z0), (cx + r, cy + r * a, z1), role),
            gbox((cx - r * a, cy - r, z0 + st), (cx + r * a, cy + r, z1 - st), role),
            gbox((cx - r * c, cy - r * b, z0 + st * 0.5), (cx + r * c, cy + r * b, z1 - st * 0.5), role),
            gbox((cx - r * b, cy - r * c, z0 + st * 1.5), (cx + r * b, cy + r * c, z1 - st * 1.5), role)]


def ring_xz(y0, y1, hx, hz, w, role, k=0.9, cz=0.0):
    """Валик вокруг головы или шеи (п. 4.110): четыре круглых бруска по сторонам прямоугольника ±hx × (cz ± hz)
    и шары в углах — меховая опушка, обод, воротник без углов-коробки. w — радиус валика."""
    cy, r = (y0 + y1) / 2, (y1 - y0) / 2
    out = (rod_x(-hx, hx, cy, cz - hz, r, role) + rod_x(-hx, hx, cy + 0.011, cz + hz, r * 0.98, role)
           + rod_z(cz - hz, cz + hz, -hx, cy + 0.007, w, role) + rod_z(cz - hz, cz + hz, hx, cy - 0.006, w * 0.99, role))
    for sx in (-1, 1):
        for sz in (-1, 1):
            out += ball(sx * hx, cy + 0.013 * sx + 0.017 * sz, cz + sz * hz, r * k, role)
    return out


def dome_cap(y0, r0, layers, role):
    """Купол из ярусов (шапка, макушка шлема): layers — [(dy, r)] от основания y0 вверх."""
    out, y = [], y0
    for i, (dy, r) in enumerate(layers):
        out += round4((-r, y, -r), (r, y + dy, r), role, st=0.02 + 0.01 * i)
        y += dy
    return out


def head_walls(H0, H1, y0, y1, role, front_z=-4.4, back_y0=None):
    """Стенки вокруг головы (п. 4.110, как у капюшона п. 4.72): бока, затылок и скруглённые задние углы, перёд
    открыт — лицо видно."""
    by0 = y0 if back_y0 is None else back_y0
    return [gbox((-H1, y0, front_z), (-H0, y1, 4.25), role), gbox((H0, y0, front_z), (H1, y1, 4.25), role),
            gbox((-4.45, by0, H0), (4.45, y1, H1), role),
            gbox((-4.95, by0 + 0.05, 4.3), (-4.3, y1 - 0.15, 4.95), role),
            gbox((4.3, by0 + 0.05, 4.3), (4.95, y1 - 0.15, 4.95), role)]


def head_bulges(H1, y0, y1, role, zf=-3.0, zb=3.9):
    """Выпуклость на боках и затылке (п. 4.110): три яруса — чем глубже, тем меньше; плоские стенки шлема и капюшона
    сбоку и сзади читались коробкой."""
    out = []
    for i, (d, m) in enumerate(((0.16, 0.0), (0.3, 0.45), (0.4, 0.95))):
        side = [gbox((-H1 - d, y0 + m + 0.013 * i, zf + m), (-H1, y1 - m - 0.011 * i, zb - m), role)]
        out += side + mirror_x(side)
        out.append(gbox((-3.7 + m, y0 + m + 0.007 * i, H1), (3.7 - m, y1 - m - 0.009 * i, H1 + d), role))
    return out


def bones_110(head=None, chest=None, belt=None, arm_r=None, leg_r=None, boot_r=None, liners=()):
    """Кости брони без обязательных частей (п. 4.110): трофеи — одна часть (венец, капюшон, накидка), остальные
    кости пустые; подкладка — только где перечислено в liners (у накидки Медовика тело видно, п. 4.110)."""
    if "chest" in liners and chest:
        chest.boxes.append(gbox((-4.2, 12.01, -2.2), (4.2, 24.2, 2.2), "liner"))
    if "arm" in liners and arm_r:
        arm_r.boxes.append(gbox((-8.2, 12.0, -2.2), (-3.99, 24.2, 2.2), "liner"))
    if "leg" in liners and leg_r:
        leg_r.boxes.append(gbox((-4.15, 0.02, -2.15), (-0.03, 12.0, 2.15), "liner"))
    if "boot" in liners and boot_r:
        boot_r.boxes.append(gbox((-4.2, 0.0, -2.05), (-0.02, 4.6, 2.05), "liner"))
    chest = chest or GP("chest_plate", (0, 24, 0))
    belt = belt or GP("belt", (0, 12, 0))

    def pair(gp, side_name, pivot_r, pivot_l):
        if gp is None:
            return [GP(f"armorRight{side_name}", pivot_r), GP(f"armorLeft{side_name}", pivot_l)]
        return [GP(f"armorRight{side_name}", pivot_r, children=[gp]),
                GP(f"armorLeft{side_name}", pivot_l, children=[mirror_gp(gp, gp.name.replace("_r", "_l"))])]
    return ([GP("armorHead", (0, 24, 0), children=[head] if head else []),
             GP("armorBody", (0, 24, 0), children=[chest, belt])]
            + pair(arm_r, "Arm", (-5, 22, 0), (5, 22, 0)) + pair(leg_r, "Leg", (-2, 12, 0), (2, 12, 0))
            + pair(boot_r, "Boot", (-2, 12, 0), (2, 12, 0)))


def armor_model_fit(name, bones, skin):
    for tw, th in ((128, 256), (256, 256), (256, 512)):
        try:
            gear_model(name, bones, skin, tw, th)
            return
        except ValueError:
            continue
    raise ValueError(f"{name}: не помещается в текстуру")


# --- Мантия арканиста ---
def arcanist_skin():
    cloth = clean_cloth(WINE, 2)
    return Skin({
        "*": cloth, "coat": cloth, "lapel": clean_cloth(WINE, 3), "cuff": clean_cloth(WINE, 3),
        "beret": clean_cloth(WINE, 2), "band": clean_cloth(WINE, 1),
        "trim": clean_plate(GOLD, 3), "cream": clean_cloth(CREAM, 3), "lace": clean_cloth(CREAM, 4),
        "quill": clean_cloth(CREAM, 4), "quill_tip": clean_cloth(TEAL, 3), "shaft": clean_plate(CREAM, 4),
        "sash": clean_cloth(TEAL, 2), "fringe": clean_plate(GOLD, 2),
        "leather": clean_plate(BROWN, 2), "boot": clean_plate(BROWN, 2), "boot_cuff": clean_plate(BROWN, 3),
        "book": clean_plate(BROWN, 1), "pages": clean_cloth(CREAM, 3),
        "trousers": clean_cloth(CHARCOAL, 2), "sole": sole_plate(BROWN, 1),
        "gem": moon_gem_brush(AMETHYST, 0.45), "liner": clean_cloth(ARMOR_LINER, 2)})


def arcanist_armor():
    """Мантия арканиста (п. 4.110): учёный маг. Берет чуть набок с пером и аметистовой брошью, лицо открыто.
    Камзол цвета вина: отложные лацканы с золотой каймой буквой V, в вырезе — кремовое жабо каскадом оборок,
    стоячий воротник; на талии бирюзовый кушак с узлом на боку, концы с золотой бахромой качаются (физика).
    Полы спереди и фалды сзади до колен (физика), рукава с пышными плечами и широкими отворотами, из-под них —
    кружево. Штаны тёмные, на поясе — сумка и гримуар на цепочке (качается); мягкие сапоги с отворотом и пряжкой.
    Без вертикальной полосы посередине и без пар пуговиц (с кушаком читались крестом и «глазами»)."""
    # --- берет: обод вокруг головы, пышная «подушка» набок, хвостик сверху; перо за ободом, брошь
    band = [gbox((-4.75, 30.55, -4.75), (4.75, 31.55, -4.35), "band"), gbox((-4.75, 30.55, 4.35), (4.75, 31.55, 4.75), "band"),
            gbox((-4.75, 30.55, -4.35), (-4.35, 31.55, 4.35), "band"), gbox((4.35, 30.55, -4.35), (4.75, 31.55, 4.35), "band")]
    puff = (round4((-6.0, 31.45, -5.35), (5.0, 32.75, 5.45), "beret", st=0.04)
            + round4((-5.2, 32.75, -4.6), (4.3, 33.55, 4.7), "beret", st=0.04)
            + round4((-3.7, 33.55, -3.2), (2.9, 33.95, 3.4), "beret", st=0.03)
            + round4((-0.55, 33.95, -0.45), (0.35, 34.45, 0.45), "beret", st=0.02))
    beret = GP("beret", (0, 31.5, 0), puff, rot=(0, 0, 7))
    vane = strips_y(31.2, 38.2, 0.35, lambda y: 0.16 + 0.85 * math.sin(math.pi * min(1.0, (y - 31.2) / 7.0)) ** 0.8, 0.09,
                    "quill", zc=0.0)
    vane = [b if b[1][1] < 37.0 else gbox(b[0], b[1], "quill_tip") for b in vane]
    quill = GP("quill", (4.6, 31.2, 2.4),
               [gbox((x0 + 4.7, y0, z0 + 2.4), (x1 + 4.7, y1, z1 + 2.4), r) for (x0, y0, z0), (x1, y1, z1), r, *_ in vane]
               + [gbox((4.62, 30.6, 2.32), (4.78, 37.6, 2.48), "shaft")], rot=(-38, 0, -16))
    head = GP("cap", (0, 24, 0), band, children=[
        beret, quill,
        GP("brooch", (4.8, 31.05, -1.6), [gbox((4.72, 30.3, -2.4), (4.98, 31.8, -0.8), "trim"),
                                           gbox((4.72, 30.5, -2.6), (4.98, 31.6, -0.6), "trim"),
                                           gbox((4.98, 30.6, -2.05), (5.22, 31.5, -1.15), "gem"),
                                           gbox((4.98, 30.75, -2.2), (5.22, 31.35, -1.0), "gem")])])
    # --- камзол
    coat = [gbox((-4.55, 11.75, -2.8), (4.55, 24.3, 2.8), "coat")]
    # лацканы буквой V: к плечам шире, внизу сходятся над кушаком; по внутреннему краю — золотая кайма
    for side in (-1, 1):
        def lap(y, s=side):
            xi = 0.35 + (y - 17.6) * 0.42
            xo = xi + 1.15 + (y - 17.6) * 0.12
            return (min(s * xi, s * xo), max(s * xi, s * xo))

        def edge(y, s=side):
            xi = 0.35 + (y - 17.6) * 0.42
            return (min(s * (xi - 0.3), s * (xi + 0.02)), max(s * (xi - 0.3), s * (xi + 0.02)))
        coat += strips_y(17.6, 24.0, 0.32, lap, 0.13, "lapel", zc=-2.98)
        coat += strips_y(17.6, 24.0, 0.32, edge, 0.16, "trim", zc=-2.98)
    # жабо: три оборки каскадом, нижняя уже и ближе
    coat += (round_xy(0, 23.0, -3.25, -2.8, 1.75, 1.0, "cream", st=0.03)
             + round_xy(0, 21.55, -3.42, -2.8, 1.35, 0.95, "lace", st=0.03)
             + round_xy(0, 20.15, -3.55, -2.8, 0.95, 0.85, "cream", st=0.03)
             + round_xy(0, 19.0, -3.48, -2.8, 0.55, 0.55, "lace", st=0.02))
    # стоячий воротник: сзади и по бокам, сверху золотой кант
    coat += [gbox((-3.7, 23.9, 2.0), (3.7, 26.3, 2.75), "coat"), gbox((-3.8, 26.3, 1.95), (3.8, 26.6, 2.8), "trim"),
             gbox((-4.15, 23.9, -1.4), (-3.45, 25.8, 2.4), "coat"), gbox((3.45, 23.9, -1.4), (4.15, 25.8, 2.4), "coat"),
             gbox((-4.2, 25.8, -1.45), (-3.4, 26.1, 2.45), "trim"), gbox((3.4, 25.8, -1.45), (4.2, 26.1, 2.45), "trim")]
    # кушак и узел на левом боку
    coat += [gbox((-4.78, 13.15, -3.02), (4.78, 14.85, 3.02), "sash"),
             gbox((-4.85, 13.0, -3.06), (4.85, 13.18, 3.06), "trim")]
    coat += round_xy(2.75, 14.0, -3.45, -2.95, 0.95, 1.05, "sash", st=0.03)
    ends = []
    for (x, ln, dx) in ((2.3, 5.2, -0.35), (3.25, 4.4, 0.4)):
        ends += strips_y(14.0 - ln, 14.0, 0.4, lambda y, x=x, dx=dx, ln=ln: (x + dx * (14.0 - y) / ln - 0.42, x + dx * (14.0 - y) / ln + 0.42),
                         0.12, "sash", zc=-3.3 - 0.05 * (x > 3))
        ends += strips_y(14.0 - ln - 0.6, 14.0 - ln, 0.3, lambda y, x=x, dx=dx: (x + dx - 0.45, x + dx + 0.45), 0.14, "fringe",
                         zc=-3.3 - 0.05 * (x > 3))
    sash = GP("sash", (2.75, 14.0, -3.3), ends)
    # полы спереди (физика) и фалды сзади (физика)
    def skirt(y):
        return (-4.65, -0.45 if y > 9.0 else -0.45 - (9.0 - y) * 0.35)
    flap = GP("flap_r", (-2.4, 11.8, -3.05),
              strips_y(6.4, 11.8, 0.45, skirt, 0.15, "coat", zc=-3.1)
              + strips_y(5.9, 6.4, 0.5, lambda y: (-4.75, -1.4), 0.17, "trim", zc=-3.1))
    def tail(y):
        k = max(0.0, (6.0 - y) / 2.6)
        return (-4.6 + k * 1.2, -0.3 - k * 0.6)
    tail_r = strips_y(3.4, 11.8, 0.45, tail, 0.17, "coat", zc=3.12)
    tail_r += strips_y(3.0, 3.4, 0.4, lambda y: (-3.3, -1.0), 0.19, "trim", zc=3.12)
    tails = GP("tails", (0, 11.8, 3.1), tail_r + mirror_x(tail_r))
    chest = GP("chest_plate", (0, 24, 0), coat, children=[
        phys("phys_sash", sash), phys("phys_flap_r", flap), mirror_gp(phys("phys_flap_r", flap), "phys_flap_l"),
        phys("phys_tabard_b", tails)])
    # --- пояс штанов: сумка справа, гримуар на цепочке слева
    satchel = (chamfer_y((-5.55, 8.4, -2.0), (-4.55, 11.0, 1.4), 0.35, "leather")
               + [gbox((-5.75, 9.9, -2.15), (-4.5, 11.25, 1.55), "leather"),        # клапан
                  gbox((-5.8, 9.6, -0.55), (-5.7, 10.4, 0.0), "trim")])
    chain = [gbox((3.95, y - 0.18, -0.45), (4.15, y + 0.18, -0.1), "trim") if i % 2 == 0 else
             gbox((3.92, y - 0.25, -0.38), (4.18, y + 0.25, -0.17), "trim") for i, y in enumerate((11.2, 10.75, 10.3))]
    book = [gbox((4.3, 7.2, -1.95), (4.48, 10.05, 0.75), "book"), gbox((5.12, 7.2, -1.95), (5.3, 10.05, 0.75), "book"),
            gbox((4.48, 7.35, -1.8), (5.12, 9.9, 0.6), "pages"),
            gbox((4.3, 7.2, 0.6), (5.3, 10.05, 0.8), "book"),                          # корешок
            gbox((4.25, 9.65, -2.0), (4.5, 10.1, -1.55), "trim"), gbox((5.1, 9.65, -2.0), (5.35, 10.1, -1.55), "trim"),
            gbox((4.25, 7.15, -2.0), (4.5, 7.6, -1.55), "trim"), gbox((5.1, 7.15, -2.0), (5.35, 7.6, -1.55), "trim"),
            gbox((4.4, 8.35, -2.05), (5.2, 8.85, -1.9), "trim")]                          # застёжка
    grimoire = GP("grimoire", (4.05, 11.4, -0.3), chain + book)
    belt = GP("belt", (0, 12, 0), [gbox((-4.65, 10.95, -2.88), (4.65, 12.15, 2.88), "leather")], children=[
        GP("satchel", (-5.0, 10.0, 0), satchel), phys("phys_talisman_l", grimoire)])
    # --- рукав: пышное плечо, рукав, широкий отворот с каймой, кружево
    arm = (round4((-8.95, 19.9, -2.95), (-3.65, 24.75, 2.95), "coat", st=0.05)
           + [gbox((-8.75, 19.55, -2.78), (-3.7, 19.95, 2.78), "trim"),
              gbox((-8.45, 14.55, -2.45), (-3.55, 19.6, 2.45), "coat")]
           + chamfer_y((-8.95, 12.1, -2.9), (-3.05, 14.6, 2.9), 0.6, "cuff")
           + chamfer_y((-9.0, 14.6, -2.95), (-3.0, 14.95, 2.95), 0.62, "trim")
           + chamfer_y((-8.65, 11.4, -2.6), (-3.35, 12.15, 2.6), 0.5, "lace"))
    arm_r = GP("sleeve_r", (-5, 22, 0), arm)
    leg_r = GP("trouser_r", (-2, 12, 0), [gbox((-4.42, 4.6, -2.42), (-0.05, 12.65, 2.42), "trousers")])
    boot = (chamfer_y((-4.55, 0.3, -2.7), (0.55, 6.0, 2.6), 0.5, "boot")
            + chamfer_y((-4.8, 5.7, -2.95), (0.8, 7.3, 2.85), 0.62, "boot_cuff")
            + round_sole(-4.8, 0.8, -4.5, 2.95, -0.25, 0.3)
            + [gbox((-4.3, 0.3, -3.5), (0.3, 2.3, -2.7), "boot"), gbox((-3.8, 0.3, -4.05), (-0.2, 1.75, -3.5), "boot"),
               gbox((-3.15, 0.3, -4.45), (-0.85, 1.2, -4.05), "boot"),
               gbox((-4.25, 0.3, 2.6), (0.25, 2.0, 2.95), "boot"),
               gbox((-4.68, 2.05, -2.82), (0.68, 2.65, 2.72), "leather"),
               gbox((-4.85, 1.95, -1.1), (-4.65, 2.75, -0.1), "trim")])
    boot_r = GP("boot_r", (-2, 12, 0), boot)
    armor_model_fit("arcanist_armor", bones_110(head, chest, belt, arm_r, leg_r, boot_r, liners=("chest", "arm", "leg", "boot")),
                    arcanist_skin())


# --- Пепельные латы ---
def ash_skin():
    plate = embers(ASH_IRON, 2)
    return Skin({
        "*": plate, "metal": plate, "dark": clean_plate(ASH_IRON, 1), "dome": polished(ASH_IRON, 2, bevel=False),
        "trim": clean_plate(ASH_IRON, 4), "horn": surface(ASH_HORN, 3, 3, bevel=False, edge=False),
        "horn_tip": surface(ASH_HORN, 4, 4, bevel=False, edge=False),
        "leather": clean_cloth(BROWN, 1), "sole": sole_plate(ASH_IRON, 1),
        "coal": dim_glow(EMBER[1], 0.7, core=EMBER[2]), "liner": clean_cloth(ARMOR_LINER, 2)})


def ash_armor():
    """Пепельные латы (п. 4.110): тяжёлый страж Пепельной пустоши. Шлем открытый — лицо видно: высокий купол,
    тяжёлое надбровье-валик, толстые нащёчники, назатыльник из пластин; по бокам — рога, загнутые назад и вверх.
    Кираса с выпуклой грудью и тремя пластинами внахлёст ниже, у грудины — тлеющий уголь в оправе; широкий
    ворот-оплечье; наплечники в три яруса с шипом наружу-вверх, наручи с раструбом. Пояс с набедренниками (физика),
    наколенник с коротким шипом, поножи; тяжёлые сабатоны с пластинами на носке. По всем пластинам — редкие
    тлеющие искры."""
    H0, H1 = 4.6, 5.2
    shell = dome_cap(32.4, 4.6, ((0.7, 4.65), (0.6, 4.15), (0.5, 3.35), (0.35, 2.3)), "metal")
    shell += [gbox((-H1, 25.6, -4.5), (-H0, 32.45, 4.3), "metal"), gbox((H0, 25.6, -4.5), (H1, 32.45, 4.3), "metal"),
              gbox((-4.45, 23.9, H0), (4.45, 32.45, H1), "metal"),          # затылок до шеи: под ним виден был скин
              gbox((-5.0, 23.95, 4.3), (-4.3, 32.3, 5.0), "metal"), gbox((4.3, 23.95, 4.3), (5.0, 32.3, 5.0), "metal"),
              gbox((-H1, 31.2, -5.0), (H1, 32.55, -4.45), "metal"),
              # бока до шеи, от нащёчника до затылка: в игре между ними сбоку видны были пряди скина
              gbox((-H1 + 0.03, 23.93, -3.05), (-H0, 25.65, 4.3), "metal"), gbox((H0, 23.93, -3.05), (H1 - 0.03, 25.65, 4.3), "metal")]
    shell += rod_x(-5.35, 5.35, 30.75, -5.0, 0.72, "dark")                                 # надбровье-валик
    shell += head_bulges(H1, 25.4, 30.0, "dome", zf=-2.6)
    for i, (y0, y1, d) in enumerate(((23.2, 24.6, 0.0), (22.1, 23.4, 0.3))):          # назатыльник
        shell += chamfer_y((-4.35 + d, y0, 4.85 + 0.05 * i), (4.35 - d, y1, 5.75 + 0.25 * i), 0.4, "metal")
    cheek = [gbox((-H1 - 0.1, 24.6, -5.15), (-4.1, 30.1, -3.0), "metal"),
             gbox((-H1 + 0.1, 24.1, -4.95), (-4.2, 24.65, -3.2), "metal"),
             gbox((-H1 - 0.28, 25.2, -4.9), (-H1 - 0.08, 29.6, -3.3), "trim")]
    # рог: от виска наружу, назад и вверх, к концу тоньше и светлее; у основания — кольцо
    horn = tube([(-5.0, 30.2, 0.4), (-6.4, 31.0, 1.0), (-7.2, 32.6, 2.2), (-7.3, 34.3, 3.7), (-6.8, 35.5, 5.2),
                 (-6.1, 36.0, 6.4)], 1.0, 0.18, "horn", tip="horn_tip", tip_from=0.7, rib=0.06, seed=1)
    horn += round4((-5.75, 29.35, -0.55), (-5.05, 31.15, 1.35), "trim", st=0.03)
    head = GP("helmet", (0, 24, 0), shell + cheek + mirror_x(cheek), children=[
        GP("horn_r", (-5.4, 30.3, 0.4), horn), mirror_gp(GP("horn_r", (-5.4, 30.3, 0.4), horn), "horn_l")])
    # --- кираса
    plates = [gbox((-4.55, 11.75, -2.8), (4.55, 24.25, 2.8), "leather"),
              gbox((-4.25, 18.0, -3.3), (4.25, 23.6, -2.75), "metal"),
              *oval_xy(0, 20.75, -3.7, -3.28, 3.6, 2.35, "dome", st=0.03),
              gbox((-4.25, 18.0, 2.75), (4.25, 23.6, 3.3), "metal"),
              gbox((-3.5, 18.6, 3.28), (3.5, 23.0, 3.6), "dome")]
    for i, (y0, y1, w) in enumerate(((16.2, 18.3, 4.3), (14.4, 16.5, 4.2), (12.5, 14.7, 4.05))):
        z = -3.32 - 0.07 * i
        plates += [gbox((-w, y0, z), (w, y1, -2.75), "metal"), gbox((-w - 0.05, y0, z - 0.06), (w + 0.05, y0 + 0.3, z + 0.2), "trim"),
                   gbox((-w, y0, 2.75), (w, y1, -z), "metal")]
    plates += chamfer_y((-4.85, 22.6, -3.45), (4.85, 24.45, 3.45), 0.8, "metal")       # ворот-оплечье
    plates += chamfer_y((-4.95, 24.45, -3.55), (4.95, 24.75, 3.55), 0.82, "trim")
    chest = GP("chest_plate", (0, 24, 0), plates, children=[
        GP("coal", (0, 20.7, -3.95), round_xy(0, 20.7, -4.05, -3.82, 1.15, 1.15, "trim", st=0.03)
           + cabochon(0, 20.7, -4.3, -4.0, 0.75, "coal"))])
    # --- пояс и набедренники
    lames = []
    for i, (y0, y1) in enumerate(((9.7, 11.5), (8.2, 9.95), (6.8, 8.45))):
        z = -3.2 - 0.09 * i
        lames += [gbox((-4.75 + 0.1 * i, y0, z), (-0.5 - 0.05 * i, y1, z + 0.32), "metal"),
                  gbox((-4.8 + 0.1 * i, y0, z - 0.05), (-0.45 - 0.05 * i, y0 + 0.28, z + 0.36), "trim")]
    tasset = GP("tasset_r", (-2.6, 11.5, -3.1), lames)
    belt = GP("belt", (0, 12, 0), [gbox((-4.75, 11.3, -3.0), (4.75, 13.0, 3.0), "dark"),
                                   gbox((-4.6, 9.6, 2.9), (4.6, 11.4, 3.3), "metal")]
              + round_xy(0, 12.15, -3.35, -2.95, 1.2, 1.0, "trim", st=0.03), children=[
        phys("phys_tasset_r", tasset), mirror_gp(phys("phys_tasset_r", tasset), "phys_tasset_l")])
    # --- наплечник в три яруса с шипом, наруч с раструбом
    arm = (chamfer_y((-9.4, 22.0, -3.15), (-3.6, 24.9, 3.15), 0.85, "metal")
           + chamfer_y((-8.8, 24.9, -2.6), (-4.1, 25.6, 2.6), 0.7, "metal")
           + chamfer_y((-9.65, 20.4, -3.05), (-3.85, 22.1, 3.05), 0.75, "metal")
           + chamfer_y((-9.8, 19.0, -2.9), (-4.0, 20.5, 2.9), 0.72, "metal")
           + [gbox((-9.85, 18.75, -2.95), (-3.95, 19.05, 2.95), "trim"),
              gbox((-8.45, 12.6, -2.45), (-3.55, 19.0, 2.45), "leather")]
           + chamfer_y((-8.65, 13.3, -2.65), (-3.35, 17.0, 2.65), 0.5, "metal")
           + chamfer_y((-9.1, 12.0, -3.0), (-2.9, 13.35, 3.0), 0.65, "metal")
           + chamfer_y((-9.15, 13.35, -3.05), (-2.85, 13.65, 3.05), 0.66, "trim")
           + tube([(-8.3, 24.6, 0.0), (-9.4, 26.1, 0.0), (-10.4, 27.9, 0.0)], 0.85, 0.12, "horn", tip="horn_tip",
                  tip_from=0.65, seed=2))
    arm_r = GP("pauldron_r", (-5, 22, 0), arm)
    leg = ([gbox((-4.45, 6.6, -2.45), (-0.05, 12.75, 2.45), "leather")]
           + chamfer_y((-4.45, 7.2, -2.75), (0.05, 11.0, -1.4), 0.4, "metal")
           + chamfer_y((-4.4, 3.6, -2.65), (0.0, 6.8, 2.45), 0.5, "metal")
           + round_xy(-2.0, 6.25, -3.15, -2.55, 1.45, 1.3, "metal", st=0.03)
           + tube([(-2.0, 6.2, -3.0), (-2.0, 5.9, -4.2), (-2.0, 5.4, -5.1)], 0.6, 0.1, "horn", tip="horn_tip",
                  tip_from=0.6, seed=3))
    leg_r = GP("greave_r", (-2, 12, 0), leg)
    boot = (chamfer_y((-4.7, 0.25, -2.85), (0.7, 5.1, 2.7), 0.55, "metal")
            + round_sole(-5.0, 1.0, -4.9, 3.1, -0.3, 0.35)
            + [gbox((-4.45, 0.35, -3.6), (0.45, 2.75, -2.85), "metal"),
               gbox((-4.2, 0.35, -4.15), (0.2, 2.2, -3.55), "metal"),
               gbox((-3.7, 0.35, -4.6), (-0.3, 1.6, -4.1), "metal"),
               gbox((-4.5, 2.7, -3.65), (0.5, 2.95, -2.85), "trim"),
               gbox((-4.25, 2.15, -4.2), (0.25, 2.35, -3.6), "trim"),
               gbox((-4.35, 0.35, 2.7), (0.35, 2.3, 3.15), "metal")]
            + chamfer_y((-4.95, 4.8, -3.05), (0.95, 5.55, 2.9), 0.62, "trim"))
    boot_r = GP("boot_r", (-2, 12, 0), boot)
    armor_model_fit("ash_armor", bones_110(head, chest, belt, arm_r, leg_r, boot_r, liners=("chest", "arm", "leg", "boot")),
                    ash_skin())


# --- Трофеи зверей ---
def head_fur(pal):
    """Мех на голове (п. 4.110): светотень по телу — верх светлее, низ к шее темнее; каждый срез loft_y в своей тени
    читался стопкой колец."""
    return layered(fur(pal, edge=False),
                   shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((Y - 31.0) / 3.0, 0, 1) - 0.16 * np.clip((27.0 - Y) / 3.0, 0, 1)))


def shoulder_fur(pal):
    """Мех на плечах (п. 4.110): светлый верх холма, тень к низу."""
    return layered(fur(pal, edge=False),
                   shade3d(lambda X, Y, Z: 1.0 + 0.08 * np.clip((Y - 24.0) / 2.0, 0, 1) - 0.15 * np.clip((21.5 - Y) / 2.0, 0, 1)))


def frost_helm_skin():
    return Skin({
        "*": head_fur(FROST_FUR), "fur": head_fur(FROST_FUR),
        "band": head_fur([mix(c, 0xFFFFFF, 0.15) for c in FROST_FUR]),
        "antler": surface(ANTLER, 3, 3, bevel=False, edge=False), "tip": dim_glow(mix(ICE, 0xFFFFFF, 0.15), 0.4, core=mix(ICE, 0xFFFFFF, 0.45)),
        "trim": clean_plate(ANTLER, 4), "gem": moon_gem_brush(0x4AAEF0, 0.45)})


def frost_antler_helm():
    """Венец Инеевого оленя (п. 4.110): меховая шапка с толстой опушкой и наушами, сзади мех до шеи; на опушке —
    ледяной камень. Рога лирой: от макушки наружу и вверх, к концам сходятся (спереди не крестом, как прежние рога
    оленя), по три отростка — вперёд над бровью, наружу, назад; кончики ледяные и тихо светятся."""
    # по снимкам из игры: купол ярусами над широким ободом читался плоским подносом — шапка теперь круглая
    # (срезы loft_y), выше и уже, обод-валик тоньше; ниже обода перед срезов за лицом
    cap = loft_y([(27.8, 0, 1.0, 4.9, 4.5), (29.6, 0, 1.0, 5.0, 4.5), (31.4, 0, 0.9, 5.05, 4.75),
                  (32.6, 0, 0.6, 4.85, 4.7), (33.6, 0, 0.45, 4.35, 4.25), (34.4, 0, 0.4, 3.45, 3.35),
                  (34.9, 0, 0.4, 2.2, 2.1)], "fur", sub=2)   # сдвинута назад: углы головы внутри (как капюшон рыси)
    # обод до верха лба (между ним и куполом видна была чёлка), ось переднего валика у самого лица — выступает на 1
    cap += ring_xz(30.1, 32.1, 4.7, 4.65, 0.7, "band", cz=0.6)
    cap += loft_y([(24.8, 0, 4.55, 3.5, 0.55), (26.3, 0, 4.7, 4.2, 0.7), (28.4, 0, 4.75, 4.45, 0.75)], "fur")  # затылок
    flap = loft_y([(25.0, -4.85, -0.9, 0.38, 1.25), (25.9, -4.85, -0.85, 0.45, 1.75), (29.8, -4.9, -0.8, 0.45, 1.85)],
                  "fur")                                                                                # науши
    cap += flap + mirror_x(flap)
    antler = bend_chain("antler_r", (-3.7, 33.9, 0.4),
                        [(2.4, 48, 0), (2.4, -18, 0), (2.4, -20, 0), (2.3, -22, 0), (2.0, -26, 0)], 0.7, 0.24, "antler",
                        tip="tip", tip_len=0.8,
                        branches=((0, 0.85, [(1.5, -40, 55), (1.0, -10, -25)], 0.42, 0.16),
                                  (2, 0.45, [(1.8, 52, 0), (1.0, -24, 0)], 0.44, 0.16),
                                  (3, 0.55, [(1.5, 18, -48), (0.9, 0, 20)], 0.38, 0.14)))
    antler.boxes += round4((-4.35, 33.4, -0.5), (-3.05, 34.5, 1.3), "trim", st=0.03)  # венчик у основания рога
    head = GP("crown", (0, 24, 0), cap, children=[
        antler, mirror_gp(antler, "antler_l"),
        GP("ice_gem", (0, 31.1, -5.1), round_xy(0, 31.1, -5.2, -4.95, 0.95, 0.85, "trim", st=0.03)
           + cabochon(0, 31.1, -5.45, -5.15, 0.62, "gem"))])
    armor_model_fit("frost_antler_helm", bones_110(head=head), frost_helm_skin())


def lynx_hood_skin():
    return Skin({
        "*": head_fur(LYNX_SILVER), "fur": head_fur(LYNX_SILVER),
        "ruff": head_fur(LYNX_LIGHT), "ear": fur(LYNX_SILVER, edge=False),
        "ear_in": clean_cloth(LYNX_PINK, 4), "tuft": fur(LYNX_DARK, edge=False)})


def lynx_hood():
    """Капюшон Лунной рыси (п. 4.110): серебристый мех с редкими пятнами, лицо открыто; вокруг лица — светлая
    опушка, внизу по бокам — заострённые бакенбарды; сверху короткие уши с розовой внутренней стороной и тёмными
    кисточками (не антенны, п. 4.104); сзади мех спускается на спину и кончается коротким хвостиком с чёрным
    кончиком."""
    # по снимкам из игры: стенки и выпуклости ярусами сбоку читались экраном в рамке — колпак теперь из круглых
    # срезов loft_y вокруг головы; перед каждого среза за плоскостью лица (z > −4), лицо открыто
    # срезы сдвинуты назад (cz ≈ 1): у круглого среза задние углы срезаны, и углы квадратной головы с прядями
    # скина торчали из-за колпака; брусок-«диагональ» (0,88 hx × cz + 0,68 hz) теперь накрывает угол (±4, 4)
    hood = loft_y([(23.9, 0, 1.2, 4.9, 4.2), (25.6, 0, 1.0, 5.1, 4.55), (28.0, 0, 1.0, 5.3, 4.6),
                   (30.6, 0, 1.0, 5.25, 4.6), (32.1, 0, 1.0, 5.0, 4.55), (33.1, 0, 0.95, 4.4, 4.1),
                   (33.8, 0, 0.95, 3.4, 3.2), (34.2, 0, 0.95, 2.0, 1.9)], "fur", sub=2)
    # опушка вокруг лица: сверху валик, по бокам круглые валики до щёк, в углах шары, внизу заострённые бакенбарды
    hood += rod_x(-4.75, 4.75, 32.1, -4.45, 0.74, "ruff")
    side = (round4((-5.5, 24.6, -4.75), (-4.1, 31.7, -2.0), "ruff", st=0.04) + ball(-4.8, 32.05, -4.4, 0.86, "ruff")
            + loft_y([(22.9, -5.7, -4.15, 0.18, 0.15), (24.0, -5.3, -4.25, 0.42, 0.3), (25.0, -4.85, -4.35, 0.6, 0.38)],
                     "ruff"))
    hood += side + mirror_x(side)
    ear = (strips_y(32.8, 36.4, 0.3, lambda y: (-1.55 + 1.35 * (y - 32.8) / 3.6, 1.45 * (1 - (y - 32.8) / 3.6) + 0.06),
                    0.4, "ear", zc=0.25)
           + strips_y(33.0, 35.6, 0.3, lambda y: (-1.05 + 0.95 * (y - 33.0) / 2.6, 0.95 * (1 - (y - 33.0) / 2.6) + 0.03),
                      0.09, "ear_in", zc=-0.24)
           + tube([(-0.12, 36.2, 0.25), (-0.2, 36.75, 0.3), (-0.3, 37.15, 0.33)], 0.26, 0.08, "tuft", seed=9))
    ear_r = GP("ear_r", (-2.9, 33.0, 0.25), [gbox((x0 - 2.9, y0, z0), (x1 - 2.9, y1, z1), r) for (x0, y0, z0), (x1, y1, z1), r, *_ in ear],
               rot=(0, 0, 12))
    # мех на затылок: круглая полоса сужается книзу и кончается светлым краем (хвостик с чёрным кончиком читался
    # чёрной «V» на рубашке; плоские бруски — полосами)
    drape = (loft_y([(31.17, 0, 5.45, 3.3, 0.55), (28.17, 0, 5.6, 3.0, 0.6), (25.67, 0, 5.5, 2.3, 0.55),
                     (24.07, 0, 5.25, 1.5, 0.45)], "fur")       # уровни срезов не совпадают с колпаком
             + loft_y([(24.07, 0, 5.25, 1.5, 0.45), (23.37, 0, 5.0, 1.0, 0.36), (22.97, 0, 4.85, 0.5, 0.25)], "ruff"))
    head = GP("hood", (0, 24, 0), hood, children=[
        ear_r, mirror_gp(ear_r, "ear_l"), GP("drape", (0, 31.5, 5.4), drape)])
    armor_model_fit("lynx_hood", bones_110(head=head), lynx_hood_skin())


def bruin_mantle_skin():
    return Skin({
        "*": shoulder_fur(HONEY_FUR), "fur": shoulder_fur(HONEY_FUR),
        "ruff": shoulder_fur([mix(c, 0xFFE0A0, 0.18) for c in HONEY_FUR]),
        "cape": layered(fur([mix(c, 0x000000, 0.08) for c in HONEY_FUR], edge=False),
                        shade3d(lambda X, Y, Z: 1.0 + 0.06 * np.clip((Y - 20.0) / 3.0, 0, 1) - 0.16 * np.clip((12.0 - Y) / 7.0, 0, 1))),
        "claw": clean_plate(BONE, 4), "trim": clean_plate(GOLD, 2), "leather": clean_plate(BROWN, 2),
        "amber": moon_gem_brush(AMBER[4], 0.4)})


def bruin_mantle():
    """Накидка Медовика (п. 4.110): мех медовика на плечах — толстый воротник-валик вокруг шеи, на плечах меховые
    купола с тремя костяными когтями, свисающими спереди; сзади широкая накидка из трёх звеньев (физика) с рваным
    краем; спереди воротник скреплён янтарём в оправе. Тело под накидкой видно — подкладки нет."""
    ruff = ring_xz(22.4, 25.1, 4.35, 2.75, 1.3, "ruff")
    cape_low = GP("cape_low", (0, 9.2, 3.6),
                  [gbox((-6.2, 4.4, 3.25), (6.2, 9.2, 4.0), "cape")]
                  + [gbox((-6.2 + i * 1.55 + 0.05, 4.4 - ln, 3.3 + 0.01 * i), (-6.2 + (i + 1) * 1.55 - 0.05, 4.45, 3.95 - 0.01 * i), "cape")
                     for i, ln in enumerate((1.1, 2.0, 0.6, 1.6, 2.2, 0.8, 1.8, 1.0))])
    cape_mid = GP("cape_mid", (0, 15.6, 3.6), [gbox((-5.8, 9.2, 3.25), (5.8, 15.6, 4.0), "cape")],
                  children=[phys("phys_cape_low", cape_low)])
    cape = GP("cape", (0, 23.0, 3.6), [gbox((-5.2, 15.6, 3.2), (5.2, 23.0, 4.05), "cape")],
              children=[phys("phys_cape_mid", cape_mid)])
    chest = GP("chest_plate", (0, 24, 0), ruff, children=[
        GP("amber", (0, 22.6, -4.3), round_xy(0, 22.6, -4.35, -4.05, 1.1, 1.0, "trim", st=0.03)
           + cabochon(0, 22.6, -4.65, -4.3, 0.72, "amber")),
        phys("phys_cape", cape)])
    # купол меха на плече: круглый в плане брусок во всю ширину руки и пологий верх — у купола-шара верхний угол
    # руки (и рукав рубашки) торчал сквозь мех
    # меховой ком на плече — шар из уровней разной высоты: у брусков round4 и срезов одинаковой ширины уступы
    # вставали в одни вертикали — полосы-клёпки, бочка
    paw = sphere(-6.3, 22.7, 0.0, 3.1, "fur", ry=3.25)
    for i, x in enumerate((-8.0, -6.6, -5.2)):
        paw += tube([(x, 20.2, -3.0), (x, 19.0, -3.45), (x - 0.05, 18.0, -3.15)], 0.42, 0.1, "claw", seed=11 + i)
    arm_r = GP("pelt_r", (-5, 22, 0), paw)
    armor_model_fit("bruin_mantle", bones_110(chest=chest, arm_r=arm_r), bruin_mantle_skin())


def armors_110():
    arcanist_armor()
    ash_armor()
    frost_antler_helm()
    lynx_hood()
    bruin_mantle()


# --- значки (п. 4.110) ---
ARMOR_ICONS["arcanist"] = {
    "helmet": ["................",
               "...........q....",
               "..........qq....",
               "....WWWWWWqWW...",
               "..WWWWWWWWWWWWW.",
               ".WWWWWWWWWWWWWW.",
               ".WWWWWWWWWWWWW..",
               "..BBBBBBBBBAB...",
               "..BBBBBBBBBBB...",
               "................"],
    "chestplate": ["................",
                   ".WWWW.WCCW.WWWW.",
                   "WWWWWTLCCLTWWWWW",
                   "WWWWWWTCCTWWWWWW",
                   "WWWWWWWTTWWWWWWW",
                   ".WWWWWWWWWWWWWW.",
                   "..WWWWWWWWWWWW..",
                   "..AAAAAAAAAAAA..",
                   "..WWWWWW.WWWWW..",
                   "..WWWWWW.WWWWW..",
                   "..TTTTTT.TTTTT..",
                   "................"],
    "leggings": ["................",
                 "...LLLLLLLLLL...",
                 "...KKKKKKKKKK...",
                 "..PKKKK..KKKKG..",
                 "..PKKKK..KKKKG..",
                 "...KKKK..KKKK...",
                 "...KKKK..KKKK...",
                 "...KKKK..KKKK...",
                 "...KKKK..KKKK...",
                 "...KKKK..KKKK...",
                 "...KKKK..KKKK..."],
    "boots": ["................",
              "................",
              "................",
              "..bbbb....bbbb..",
              "..PPPP....PPPP..",
              "...PPP....PPP...",
              "...PPP....PPP...",
              "..TPPP....PPPT..",
              "..PPPP....PPPP..",
              ".PPPPP....PPPPP.",
              ".SSSSS....SSSSS."],
}
ARMOR_ICONS["ash_iron"] = {
    "helmet": ["................",
               ".H............H.",
               ".HH..........HH.",
               "..H..MMMMMM..H..",
               "..HHMMMMMMMMHH..",
               "...MMMMMMMMMM...",
               "...DDDDDDDDDD...",
               "...MMddddddMM...",
               "...MMddddddMM...",
               "...MMMddddMMM...",
               "....MM....MM....",
               "................"],
    "chestplate": ["H..............H",
                   ".HMMM......MMMH.",
                   ".MMMMMTTTTMMMMM.",
                   ".MMMMMMMMMMMMMM.",
                   ".TTMMMMEEMMMMTT.",
                   "..MMMMMEEMMMMM..",
                   "...MMMMMMMMMM...",
                   "...TTTTTTTTTT...",
                   "...MMMMMMMMMM...",
                   "...TTTTTTTTTT...",
                   "...MMMMMMMMMM...",
                   "....MMMMMMMM...."],
    "leggings": ["................",
                 "...DDDDDDDDDD...",
                 "...DDDDTTDDDD...",
                 "..MMMMM..MMMMM..",
                 "..TMMMM..MMMMT..",
                 "..MMMMM..MMMMM..",
                 "...MMMM..MMMM...",
                 "..HMMMM..MMMMH..",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM...",
                 "...MMMM..MMMM..."],
    "boots": ["................",
              "................",
              "................",
              "................",
              "..TTTT....TTTT..",
              "..MMMM....MMMM..",
              "..MMMM....MMMM..",
              "..MMMM....MMMM..",
              ".TMMMM....MMMMT.",
              "MMMMMM....MMMMMM",
              "SSSSSS....SSSSSS"],
}
TROPHY_ICONS = {
    "frost_antler_helm": ["..A..........A..",
                          ".AA.A......A.AA.",
                          ".A..AA....AA..A.",
                          "..AAA......AAA..",
                          "...AA......AA...",
                          "....A.FFFF.A....",
                          "....FFFFFFFF....",
                          "...FFFFFFFFFF...",
                          "..BBBBBIIBBBBB..",
                          "..BBBBBBBBBBBB..",
                          "..FF........FF..",
                          "..FF........FF..",
                          "...F........F..."],
    "lynx_hood": ["................",
                  "...t........t...",
                  "...E........E...",
                  "..EpE......EpE..",
                  "..EpEFFFFFFEpE..",
                  "...FFFFFFFFFF...",
                  "..FFFFFFFFFFFF..",
                  "..RRRRRRRRRRRR..",
                  "..RRddddddddRR..",
                  "..RRddddddddRR..",
                  "..RRRddddddRRR..",
                  "...RR......RR...",
                  "....R......R...."],
    "bruin_mantle": ["................",
                     "................",
                     "..FFFRRRRRRFFF..",
                     ".FFFRRRRRRRRFFF.",
                     "FFFFRRRAARRRFFFF",
                     "FFFF.RRAARR.FFFF",
                     "FcFc.CCCCCC.cFcF",
                     "....CCCCCCCC....",
                     "....CCCCCCCC....",
                     "....CCCCCCCC....",
                     "....CCCCCCCC....",
                     "....C.CC.CC.C..."],
}


def icon_mats_110():
    dark = ([0x05070C] * 5 + [0x0C1220], 1)
    return {
        "arcanist": {"W": (WINE, None), "B": (WINE[:-1] + [WINE[3]], 2), "T": (GOLD, None), "A": (TEAL, None),
                     "C": (CREAM, None), "L": (WINE, 4), "q": (CREAM, None), "K": (CHARCOAL, None), "P": (BROWN, None),
                     "b": (BROWN[1:] + [0xB07C4C], None),
                     "G": (BROWN, 1), "S": (SOLE, None)},
        "ash_iron": {"M": (ASH_IRON, None), "T": (ASH_IRON, 4), "D": (ASH_IRON, 1), "H": (ASH_HORN, None),
                     "E": (glow_pal(EMBER[2]), 4), "d": dark, "S": (SOLE, None)},
        "frost_antler_helm": {"A": (ANTLER, None), "F": (FROST_FUR, None), "B": (FROST_FUR, 4), "I": (glow_pal(ICE), 4)},
        "lynx_hood": {"E": (LYNX_SILVER, 2), "p": (LYNX_PINK, None), "t": (LYNX_DARK, None), "F": (LYNX_SILVER, None),
                      "R": (LYNX_LIGHT, None), "d": dark},
        "bruin_mantle": {"F": (HONEY_FUR, None), "R": (HONEY_FUR, 4), "A": (glow_pal(AMBER[4]), 4),
                         "C": ([mix(c, 0x000000, 0.08) for c in HONEY_FUR], None), "c": (BONE, None)},
    }


def trophy_material_icons():
    """Добыча зверей (п. 4.110): рог Инеевого оленя с ледяными кончиками, свёрнутая шкура рыси с пятнами, связка меха
    Медовика с кожаным ремешком."""
    def seg_dist(x, y, a, b):
        ax, ay = a
        bx, by = b
        dx, dy = bx - ax, by - ay
        t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)))
        return math.hypot(x - ax - t * dx, y - ay - t * dy), t

    ic = Icon(seed_of("item/frost_antler"))
    branches = [((3.0, 13.5), (6.5, 9.0), 1.25, 0.95), ((6.5, 9.0), (8.0, 5.0), 0.95, 0.7), ((8.0, 5.0), (8.6, 2.2), 0.7, 0.45),
                ((6.6, 8.8), (10.6, 7.2), 0.7, 0.45), ((7.9, 5.4), (11.6, 3.6), 0.6, 0.4), ((5.0, 11.0), (3.6, 8.2), 0.6, 0.4)]

    def antler(x, y):
        for a, b, r0, r1 in branches:
            d, t = seg_dist(x, y, a, b)
            if d <= r0 + (r1 - r0) * t:
                tipped = t > 0.72 and b not in ((6.5, 9.0), (8.0, 5.0))
                return (glow_pal(ICE), 4) if tipped else (ANTLER, None)
        return None
    ic.shape(antler)
    ic.render("item/frost_antler")

    ic = Icon(seed_of("item/lynx_pelt"))
    spots = [(5.2, 8.0), (9.4, 7.6), (7.4, 10.2)]

    def pelt(x, y):
        # шкура ковриком: верх ровный со скруглёнными углами, низ — лохматые пряди, светлое брюхо по середине,
        # снизу свисает короткий хвостик с чёрным кончиком. Без пятен (точки на шкуре читались лицом, лапы по
        # углам — крестом, хвост вбок — ручкой чайника)
        d, t = seg_dist(x, y, (10.6, 11.2), (11.4, 14.8))
        if d <= 0.95 - 0.2 * t and y > 11.0:
            return (LYNX_DARK, None) if t > 0.6 else (LYNX_SILVER, None)
        if not (2.4 <= x <= 13.6 and 4.0 <= y <= 11.6 + 0.6 * math.sin(x * 2.6)):
            return None
        for cx, cy in ((3.4, 5.0), (12.6, 5.0)):
            if (x < 3.4 if cx < 8 else x > 12.6) and y < 5.0 and (x - cx) ** 2 + (y - cy) ** 2 > 1.0:
                return None
        if 6.4 <= x <= 9.6 and y > 6.0:
            return (LYNX_LIGHT, None)
        return (LYNX_SILVER, None)
    ic.shape(pelt)
    ic.render("item/lynx_pelt")

    ic = Icon(seed_of("item/bruin_fur"))

    def bundle(x, y):
        # свёрток меха: край лохматый (радиус гуляет прядями), посередине — кожаный ремешок
        a = math.atan2(y - 9.0, x - 8.0)
        if (x - 8.0) ** 2 / 36.0 + (y - 9.0) ** 2 / 16.0 > 1.0 + 0.09 * math.sin(a * 9):
            return None
        if 7.0 <= x <= 8.6:
            return (BROWN, None)
        return (HONEY_FUR, None)
    ic.shape(bundle)
    ic.render("item/bruin_fur")


def icons_110():
    mats = icon_mats_110()
    for armor, parts in (("arcanist", ("cap", "mantle", "trousers", "boots")),
                         ("ash_iron", ("helmet", "chestplate", "leggings", "boots"))):
        for slot, part in zip(("helmet", "chestplate", "leggings", "boots"), parts):
            ic = Icon(seed_of(f"item/{armor}_{part}"))
            ic.ascii(ARMOR_ICONS[armor][slot], mats[armor])
            ic.render(f"item/{armor}_{part}")
    for name, rows in TROPHY_ICONS.items():
        ic = Icon(seed_of(f"item/{name}"))
        ic.ascii(rows, mats[name])
        ic.render(f"item/{name}")
    trophy_material_icons()



def gear():
    for void, prefix, skin in ((False, "ether_steel", ether_skin), (True, "void_matter", void_skin)):
        for kind, fn in TOOL_PARTS.items():
            name = f"{prefix}_{kind}"
            parts = fn(void)
            for tw, th in ((64, 64), (128, 64), (128, 128), (256, 128), (256, 256)):
                try:
                    gear_model(name, parts, skin(), tw, th)
                    break
                except ValueError:
                    continue
            gear_item_json(name, kind, parts)
    ether_armor()
    void_armor()
    starsilver_gear()
    armors_110()
    weapons_111()
    trophies_112()


# ---------- Оружие п. 4.111: кинжал, копьё, коса, молот, лук; янтарные инструменты и амулет ----------
W_LUMI = [0x123230, 0x2A5C56, 0x4A8C82, 0x78BCAE, 0xACE4D6, 0xE2FFF4]          # светлый люминитовый сплав
W_TEAL_LEATHER = [0x041A18, 0x08302C, 0x0E4842, 0x16625A, 0x228078, 0x34A096]
W_STORM_SHAFT = [0x0E121C, 0x1A2030, 0x283044, 0x38425C, 0x4C5876, 0x647294]     # тёмное ясеневое древко
W_COPPER = [0x2A1006, 0x5A2410, 0x8A3E1C, 0xB4602C, 0xD8884A, 0xF2B47A]
W_TASSEL = [0x0A1430, 0x14244E, 0x1E3670, 0x2C4C92, 0x4064B0, 0x5A80CC]
W_BLIGHT_WOOD = [0x0A060E, 0x170C1C, 0x24142C, 0x36203E, 0x4A2C54, 0x60386C]
W_BLIGHT_GLASS = [0x10061A, 0x26103A, 0x401C5A, 0x60287A, 0x8A3E9E, 0xC070D0]
W_ASH_LEATHER = [0x120A08, 0x24140E, 0x382016, 0x4E2E1E, 0x664028, 0x805436]
W_PRISM_SILVER = [0x26283A, 0x4A4E66, 0x767C96, 0xA4AAC2, 0xCED2E6, 0xF4F6FF]
W_HONEY_LEATHER = [0x1C0E04, 0x341A08, 0x4E2A0E, 0x6A3C16, 0x86521E, 0xA4682A]


def body_paint(fn, glow=0.0, glow_fn=None):
    """Заливка по телу (п. 4.111): fn(X, Y, Z, face) → rgb для каждого текселя грани по координатам модели — цвет идёт
    по предмету целиком, через стыки брусков (у тонких полосок клинка или плеча своя «середина грани» давала рябь).
    glow — доля цвета в слое свечения; glow_fn(X, Y, Z) → доля по месту (прожилки)."""
    def brush(face, t, g, x, y, w, h, rnd):
        if "cube" not in _CUR or _CUR["cube"].box is None:
            return
        K = t.k
        X0, Y0, W, H = x * K, y * K, w * K, h * K
        if W <= 0 or H <= 0:
            return
        Xs, Ys, Zs = face_xyz(face, x, y, w, h, K)
        rgb = np.clip(fn(Xs, Ys, Zs, face), 0, 255)
        a = np.concatenate([rgb, np.full(rgb.shape[:2] + (1,), 255.0)], axis=-1)
        t.img.paste(Image.fromarray(np.round(a).astype(np.uint8), "RGBA"), (X0, Y0))
        k = glow if glow_fn is None else glow_fn(Xs, Ys, Zs)
        if np.any(np.asarray(k) > 0):
            ga = a.copy()
            kk = np.broadcast_to(np.asarray(k, dtype=float), rgb.shape[:2])
            ga[..., :3] = rgb * kk[..., None]
            ga[..., 3] = np.where(kk > 0.02, 255.0, 0.0)
            g.img.paste(Image.fromarray(np.round(ga).astype(np.uint8), "RGBA"), (X0, Y0))
    return brush


def amber3d(center, radius, glow=0.32, seed=77):
    """Янтарь по телу (п. 4.111): у середины предмета светлее и теплее, к краям темнее, мутные прожилки смолы."""
    cx, cy, cz = center
    pal = [np.array(rgba(c)[:3], float) for c in AMBER]
    f = _waves(seed, 2.4)

    def fn(X, Y, Z, face):
        d = np.clip(np.sqrt((X - cx) ** 2 + (Y - cy) ** 2 + 0.5 * (Z - cz) ** 2) / radius, 0, 1) ** 1.3
        c = pal[4] * (1 - d)[..., None] + pal[2] * d[..., None]
        c = c * (1 + 0.09 * f(X, Y, Z))[..., None]
        return c * (1.1 if face == "up" else 0.92 if face == "down" else 1.0)
    return layered(body_paint(fn, glow), bubbles(AMBER[5]))


def bubbles(color, every=9):
    """Пузырьки в смоле: на гранях от 2×2 пикселей — редкие светлые точки в тексель с тенью под ними."""
    def brush(face, t, g, x, y, w, h, rnd):
        if w < 2 or h < 2:
            return
        K = t.k
        for _ in range(w * h // every):
            bx, by = rnd.randrange(x * K, (x + w) * K - 1), rnd.randrange(y * K, (y + h) * K - 1)
            t.fput(bx, by, color)
            t.fput(bx, by + 1, mix(t.fget(bx, by + 1), 0x000000, 0.25))
    return brush


def prism3d(glow=0.22):
    """Призматит по телу (п. 4.111): розовый и голубой переливаются полосами вдоль предмета, верх светлее."""
    a, b = np.array(rgba(PRISM_PINK[2])[:3], float), np.array(rgba(PRISM_CYAN[2])[:3], float)
    hi = np.array(rgba(0xFFFFFF)[:3], float)

    def fn(X, Y, Z, face):
        k = 0.5 + 0.5 * np.sin(Y * 0.42 + X * 0.35)
        c = a * (1 - k)[..., None] + b * k[..., None]
        if face == "up":
            c = c * 0.7 + hi * 0.3
        return c * (0.85 if face == "down" else 1.0)
    return body_paint(fn, glow)


def glass3d(pal, vein, seed=31, period=3.2, width=0.09):
    """Тёмное стекло со светящимися прожилками по телу (п. 4.111): прожилки — изолинии гладкого поля, связные через
    стыки брусков; к краям стекло светлее."""
    f = _waves(seed, period)
    base = [np.array(rgba(c)[:3], float) for c in pal]
    v = np.array(rgba(vein)[:3], float)

    def line(X, Y, Z):
        return np.clip(1 - np.abs(f(X, Y, Z)) / width, 0, 1)

    def fn(X, Y, Z, face):
        k = line(X, Y, Z)
        c = base[2] * (1 + 0.15 * np.sin(X * 0.5 + Y * 0.3))[..., None]
        if face == "up":
            c = base[3] * 1.0 + c * 0.0
        return c * (1 - k)[..., None] + v * k[..., None]
    return body_paint(fn, glow_fn=lambda X, Y, Z: 0.85 * line(X, Y, Z))


def ember_iron3d(pal, ember, seed=53, period=3.6, width=0.06):
    """Тлеющее железо по телу (п. 4.111): тёмный металл, верх светлее, по нему — тонкие раскалённые прожилки-изолинии
    (плавные и связные; трещины по граням складывались в угловатые «Г»)."""
    f = _waves(seed, period)
    base = [np.array(rgba(c)[:3], float) for c in pal]
    e = np.array(rgba(ember)[:3], float)

    def line(X, Y, Z):
        if width <= 0:  # без прожилок: на крупных гранях (1 тексель на единицу) линии рассыпаются квадратами
            return np.zeros(np.shape(X))
        return np.clip(1 - np.abs(f(X, Y, Z)) / width, 0, 1)

    def fn(X, Y, Z, face):
        k = line(X, Y, Z)
        c = base[3 if face == "up" else 2] * (1 + 0.06 * np.sin(X * 0.9 + Z * 0.7))[..., None]
        return c * (1 - k)[..., None] + e * k[..., None]
    return body_paint(fn, glow_fn=lambda X, Y, Z: 0.9 * line(X, Y, Z))


def rod_x2(x0, x1, cy, cz, ry, rz, role, k=(0.8, 0.93, 0.98), st=0.03):
    """Брусок вдоль x со скруглёнными рёбрами (п. 4.111): сечение — прямоугольник ry×rz со срезанными углами
    (боёк молота); k — как у round4, но ближе к 1 — почти квадрат."""
    a, b, c = k
    x0, x1 = min(x0, x1), max(x0, x1)
    return [gbox((x0, cy - ry * a, cz - rz), (x1, cy + ry * a, cz + rz), role),
            gbox((x0 + st, cy - ry, cz - rz * a), (x1 - st, cy + ry, cz + rz * a), role),
            gbox((x0 + st * 0.5, cy - ry * b, cz - rz * c), (x1 - st * 0.5, cy + ry * b, cz + rz * c), role),
            gbox((x0 + st * 1.5, cy - ry * c, cz - rz * b), (x1 - st * 1.5, cy + ry * c, cz + rz * b), role)]


def amber_brush(pal=AMBER, glow=0.62):
    """Янтарь (п. 4.111): смола светится изнутри — к середине грани светлее и теплее, к краю темнее, в толще редкие
    пузырьки (светлая точка с тенью под ней); слой свечения — та же смола, приглушённая (не белое пятно)."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            d = min(1.0, (((fx - 0.5) * 2) ** 2 + ((fy - 0.42) * 2) ** 2) ** 0.5)
            c = mix(pal[4], pal[2], d ** 1.4)
            if face == "up":
                c = mix(c, pal[5], 0.25)
            t.fput(X, Y, c)
            g.fput(X, Y, mix(c, 0x000000, glow + 0.25 * d))
        if w >= 2 and h >= 2:
            for _ in range(max(1, w * h // 10)):
                bx, by = rnd.randrange(x * K, (x + w) * K - 1), rnd.randrange(y * K, (y + h) * K - 1)
                t.fput(bx, by, pal[5])
                t.fput(bx, by + 1, mix(pal[2], 0x000000, 0.2))
    return brush


def prism_brush(glow=0.5):
    """Призматит (п. 4.111): перелив розового и голубого по диагонали грани, светлое ребро сверху; светится вполсилы."""
    def brush(face, t, g, x, y, w, h, rnd):
        K = t.k
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            u = (fx + fy) * 0.5
            c = mix(PRISM_PINK[2], PRISM_CYAN[2], 0.5 + 0.5 * math.sin(u * 5.0 + x * 0.7))
            if Y - y * K < K:
                c = mix(c, 0xFFFFFF, 0.45)
            elif (Y - y * K) >= (h - 1) * K and h >= 2:
                c = mix(c, PRISM_PINK[0], 0.35)
            t.fput(X, Y, c)
            g.fput(X, Y, mix(c, 0x000000, 1.0 - glow))
    return brush


def weapons_skin():
    """Общая кожа нового оружия (п. 4.111): роли разных материалов — каждая модель берёт свои."""
    honey_wood = layered(surface(HONEY_WOOD, 1, 3), on_faces(ALL_FACES, grain(HONEY_WOOD)))
    return Skin({
        "*": polished(W_LUMI, 3),
        # люминитовый кинжал
        "blade": blade_brush(W_LUMI), "edge": blade_brush(W_LUMI),
        "ridge": polished(W_LUMI, 4, bevel=False),
        "guard": polished(STARSILVER, 3),
        "trim": polished(STARSILVER, 3),
        "grip": wrap_brush(W_TEAL_LEATHER),
        "lumi": facet_crystal(LUMINITE[2], 0.62),
        "spark": glow_fill(0xD8FFF0),
        # копьё грозового кварца
        "shaft": layered(surface(W_STORM_SHAFT, 1, 2), on_faces(ALL_FACES, grain(W_STORM_SHAFT))),
        "sgrip": wrap_brush(W_TASSEL),
        "copper": polished(W_COPPER, 3),
        "quartz": facet_crystal(STORM_Q[1], 0.66),
        "qedge": facet_crystal(STORM_Q[2], 0.62),
        "qridge": facet_crystal(STORM_Q[3], 0.55),
        "tassel": cloth(W_TASSEL, 2, 3),
        "zap": glow_fill(0xE8F2FF),
        # коса из скверностекла
        "snath": layered(surface(W_BLIGHT_WOOD, 1, 2), on_faces(ALL_FACES, grain(W_BLIGHT_WOOD))),
        "bone": polished(BONE, 3),
        "bgrip": wrap_brush(BONE),
        "iron": polished(ASH_IRON, 3),
        "glass": glass3d(W_BLIGHT_GLASS, BLIGHT[5]),
        "gedge": blade_brush(W_BLIGHT_GLASS),
        "orb": gem_glow(BLIGHT[4]),
        "drip": glow_fill(BLIGHT[4], BLIGHT[5]),
        # молот пепельного железа
        "head": ember_iron3d(ASH_IRON, EMBER[2], width=0.0),  # прожилки на бойке читались оранжевыми квадратами
        "hot": glow_fill(EMBER[1], EMBER[2]),
        "ember": gem_glow(EMBER[2]),
        "band": polished(ASH_IRON, 4),
        "hgrip": wrap_brush(W_ASH_LEATHER),
        "emberspark": glow_fill(EMBER[3]),
        # призматитовый лук
        "limb": prism3d(),
        "prism": facet_crystal(PRISM_CYAN[2], 0.35),
        "pgrip": wrap_brush(W_TEAL_LEATHER),
        "string": glow_fill(0xF0E8FF),
        "silver": polished(W_PRISM_SILVER, 3),
        "fletch": polished(PRISM_PINK, 3, bevel=False),
        "chip": glow_fill(PRISM_PINK[3], 0xFFFFFF),
        # янтарь
        "amber": amber3d((0, -5.35, 0), 1.6),
        "amber_p": amber3d((0, 19.6, 0), 9.5),
        "amber_a": amber3d((3.5, 18.0, 0), 6.0),
        "amber_s": amber3d((0, 21.0, 0), 6.5),
        "comb": comb_brush(HONEY_COMB),
        "wood": honey_wood,
        "agrip": wrap_brush(W_HONEY_LEATHER),
        "brass": polished(BRASS, 3),
        "honey": glow_fill(HONEY_COMB[4], HONEY_COMB[5]),
    })


LUMI_BACK = [(3.4, -1.0), (11.6, -1.05), (14.2, -0.85), (16.2, -0.42)]
LUMI_EDGE = [(3.4, 1.15), (6.0, 1.55), (9.0, 1.7), (11.6, 1.45), (13.6, 0.9), (15.4, 0.12), (16.2, -0.38)]


def luminite_dagger_parts():
    """Люминитовый кинжал (п. 4.111): короткий клинок с отогнутым к обуху остриём — обух прямой, кромка выпуклая
    дугой; у обуха светлое ребро; гарда — овальная бляха и две короткие округлые лопасти, опущенные к руке; рукоять
    в бирюзовой коже; навершие — гранёный кристалл люминита (светится); у клинка — две искры."""
    hilt = round4((-0.85, -3.3, -0.85), (0.85, 2.2, 0.85), "grip") \
        + round4((-1.08, -3.6, -1.08), (1.08, -3.05, 1.08), "trim", st=0.03) \
        + round4((-1.12, 1.95, -1.12), (1.12, 2.45, 1.12), "trim", st=0.03)
    hilt += round_xy(0, 2.95, -0.92, 0.92, 1.55, 0.82, "guard", st=0.04)

    def mid(x):
        return 2.95 - 0.14 * max(0.0, x - 1.2) ** 1.5

    def half(x):
        k = min(1.0, (x - 1.2) / 2.7)
        return 0.6 * max(0.0, 1 - k * k) ** 0.5 + 0.1

    lobe = strips_x(1.2, 3.9, 0.3, lambda x: (mid(x) - half(x), mid(x) + half(x)), lambda x: 0.58 - 0.07 * (x - 1.2), "guard")
    hilt += lobe + mirror_x(lobe)

    def back(y):
        return lerp_pts(LUMI_BACK, y)

    def edge(y):
        return lerp_pts(LUMI_EDGE, y)

    hilt += strips_y(3.4, 16.2, 0.4, lambda y: (back(y), edge(y) - 0.55) if edge(y) - 0.55 - back(y) > 0.12 else None, 0.38, "blade")
    hilt += strips_y(3.4, 16.2, 0.4, lambda y: (back(y) + 0.15, edge(y)) if edge(y) - back(y) - 0.15 > 0.12 else None, 0.17, "edge")
    hilt += strips_y(4.0, 12.8, 0.5, lambda y: (back(y) + 0.3, back(y) + 0.72), 0.46, "ridge")
    return [GP("dagger", (0, 0, 0), hilt, children=[
        GP("gem", (0, -4.75, 0), sphere(0, -4.75, 0, 1.0, "lumi")),
        GP("guard_gem", (0, 2.95, 0), cabochon(0, 2.95, -1.24, -0.9, 0.48, "lumi") + cabochon(0, 2.95, 0.9, 1.24, 0.48, "lumi")),
        spark("spark_a", (2.3, 10.5, 0), 0.4, "spark"), spark("spark_b", (-2.1, 7.0, 0), 0.34, "spark")])]


def storm_spear_parts():
    """Копьё грозового кварца (п. 4.111): тёмное ясеневое древко, хват с синей обмоткой — в начале координат, внизу
    медный подток-шип; серебряная муфта с двумя медными витками (громоотвод); наконечник — гранёный лист грозового
    кварца с ромбическим сечением и светлым ребром (светится); под муфтой на шнурке — синяя кисть каплей;
    у острия — искры."""
    base = round4((-0.68, -12.0, -0.68), (0.68, 20.2, 0.68), "shaft")
    base += round4((-0.86, -3.4, -0.86), (0.86, 3.4, 0.86), "sgrip", st=0.03)
    base += round4((-1.0, -3.75, -1.0), (1.0, -3.3, 1.0), "trim", st=0.03) + round4((-1.0, 3.3, -1.0), (1.0, 3.75, 1.0), "trim", st=0.03)
    base += round4((-0.94, -12.9, -0.94), (0.94, -11.6, 0.94), "copper", st=0.03)
    base += strips_y(-15.0, -12.9, 0.3, lambda y: 0.86 * (y + 15.0) / 2.1 + 0.1, lambda y: 0.86 * (y + 15.0) / 2.1 + 0.1, "copper")
    base += round4((-1.15, 19.6, -1.15), (1.15, 23.0, 1.15), "trim", st=0.04)
    base += round4((-1.3, 19.3, -1.3), (1.3, 19.75, 1.3), "trim", st=0.03)
    for y0 in (20.3, 21.7):
        base += round4((-1.3, y0, -1.3), (1.3, y0 + 0.42, 1.3), "copper", st=0.03)

    def w(y):
        return lerp_pts([(22.6, 0.95), (24.0, 1.9), (25.6, 2.15), (28.0, 1.55), (30.0, 0.72), (31.2, 0.12)], y)

    def d(y):
        return 0.32 + 0.46 * min(1.0, w(y) / 2.1)

    base += strips_y(22.6, 31.2, 0.35, lambda y: w(y) - 0.45 if w(y) - 0.45 > 0.12 else None, d, "quartz")
    base += strips_y(22.6, 31.2, 0.35, w, lambda y: 0.42 * d(y), "qedge")
    base += strips_y(23.1, 30.3, 0.4, lambda y: 0.3 if y < 29.0 else 0.18, lambda y: d(y) + 0.12, "qridge")
    cord = [gbox((0.95, 18.9, -0.12), (1.25, 19.4, 0.12), "tassel")]
    tassel = GP("tassel", (1.12, 19.2, 0), cord + loft_y([(15.0, 1.15, 0, 0.26, 0.26), (15.6, 1.15, 0, 0.55, 0.52),
                                                           (17.0, 1.12, 0, 0.62, 0.6), (18.2, 1.1, 0, 0.42, 0.4),
                                                           (18.95, 1.1, 0, 0.3, 0.3)], "tassel", sub=1))
    return [GP("spear", (0, 0, 0), base, children=[
        tassel,
        spark("spark_a", (-1.9, 26.2, 0), 0.4, "zap"), spark("spark_b", (1.9, 28.6, 0), 0.34, "zap"),
        spark("spark_c", (0, 32.3, 0), 0.3, "zap")])]


def blight_scythe_parts():
    """Коса из скверностекла (п. 4.111): длинное тёмное косовище, хват в костяной обмотке между двумя костяными
    кольцами, внизу — костяной набалдашник; наверху — муфта тёмного железа, из неё на −x (к середине экрана
    от первого лица) уходит лезвие-серп скверностекла: обух сверху, кромка снизу, к острию загибается вниз; по стеклу
    светятся трещины; на муфте — шар скверны (дышит); с кромки и острия срываются капли."""
    base = round4((-0.72, -9.6, -0.72), (0.72, 24.4, 0.72), "snath")
    base += round4((-0.88, -3.4, -0.88), (0.88, 3.4, 0.88), "bgrip", st=0.03)
    for y0 in (-3.9, 3.4):
        base += round4((-1.06, y0, -1.06), (1.06, y0 + 0.5, 1.06), "bone", st=0.03)
    base += sphere(0, -10.4, 0, 1.05, "bone")
    base += round4((-1.22, 21.6, -1.22), (1.22, 25.4, 1.22), "iron", st=0.04)
    base += round4((-1.36, 21.3, -1.36), (1.36, 21.75, 1.36), "iron", st=0.03)

    def yc(u):
        return 23.7 - 0.021 * u ** 2

    def hh(u):
        return 1.95 * max(0.0, 1 - (u / 14.9) ** 2.2) ** 0.6 + 0.05

    core = strips_x(-1.0, -14.7, 0.3, lambda x: (yc(-x) - hh(-x) + 0.25, yc(-x) + 0.55 * hh(-x)),
                    lambda x: 0.44 - 0.016 * (-x), "glass")
    edge = strips_x(-1.0, -14.7, 0.3, lambda x: (yc(-x) - hh(-x) - 0.22, yc(-x) - hh(-x) + 0.5), 0.17, "gedge")
    base += core + edge
    return [GP("scythe", (0, 0, 0), base, children=[
        GP("orb", (0, 26.75, 0), sphere(0, 26.75, 0, 1.3, "orb")),
        GP("drip_a", (-14.2, yc(14.2) - hh(14.2) - 0.3, 0),
           [gbox((-14.38, yc(14.2) - hh(14.2) - 0.9, -0.18), (-14.02, yc(14.2) - hh(14.2) - 0.25, 0.18), "drip")]),
        GP("drip_b", (-8.0, yc(8.0) - hh(8.0) - 0.3, 0),
           [gbox((-8.18, yc(8.0) - hh(8.0) - 0.95, -0.18), (-7.82, yc(8.0) - hh(8.0) - 0.3, 0.18), "drip")])])]


def ash_hammer_parts():
    """Молот пепельного железа (п. 4.111): тяжёлый круглый боёк поперёк рукояти — на −x (к камере от первого лица)
    широкий плоский ударник с раскалённой кромкой, на +x — скруглённый, сужающийся обух; по бойку — тлеющие
    трещины, с обеих сторон середины — угольный камень (дышит); рукоять тёмного железа в коже, навершие — шар;
    над бойком поднимаются искры."""
    base = round4((-0.85, -5.5, -0.85), (0.85, 15.4, 0.85), "iron")
    base += round4((-1.02, -3.4, -1.02), (1.02, 3.2, 1.02), "hgrip", st=0.03)
    base += round4((-1.2, -3.9, -1.2), (1.2, -3.35, 1.2), "iron", st=0.03) + round4((-1.2, 3.15, -1.2), (1.2, 3.7, 1.2), "iron", st=0.03)
    base += sphere(0, -6.4, 0, 1.15, "iron")
    base += round4((-1.5, 14.6, -1.5), (1.5, 15.6, 1.5), "iron", st=0.03)
    hy = 18.3
    base += rod_x2(-3.3, 3.3, hy, 0, 3.1, 2.45, "head")
    for xa, xb in ((-3.95, -3.3), (3.3, 3.95)):
        base += rod_x2(xa, xb, hy, 0, 3.32, 2.68, "band")
    base += rod_x2(-3.95, -5.25, hy, 0, 2.95, 2.3, "head") + rod_x2(-5.25, -5.75, hy, 0, 2.78, 2.14, "hot")
    base += rod_x2(3.95, 5.0, hy, 0, 2.45, 1.95, "head") + rod_x2(5.0, 6.0, hy, 0, 1.75, 1.45, "head") \
        + rod_x2(6.0, 6.7, hy, 0, 1.0, 0.9, "head")
    return [GP("hammer", (0, 0, 0), base, children=[
        GP("core", (0, hy, 0), oval_xy(0, hy, -2.72, -2.4, 0.8, 0.8, "ember", st=0.03) + oval_xy(0, hy, 2.4, 2.72, 0.8, 0.8, "ember", st=0.03)),
        spark("ember_a", (-2.0, 21.9, 0), 0.4, "emberspark"), spark("ember_b", (1.6, 22.4, 0.6), 0.34, "emberspark"),
        spark("ember_c", (0.2, 23.2, -0.6), 0.3, "emberspark")])]


# Лук: точки — как в BowPose (Java): ось плеч на высоте ±PIVOT_Y, кончик (TIP_X, ±TIP_Y), тетива в покое — x = TIP_X
BOW_PIVOT_Y, BOW_TIP_X, BOW_TIP_Y = 2.2, -3.6, 14.6


def bow_limb_x(y):
    v = max(0.0, min(1.0, (abs(y) - BOW_PIVOT_Y) / (BOW_TIP_Y - BOW_PIVOT_Y)))
    s = max(0.0, min(1.0, (v - 0.78) / 0.22))
    return -4.3 * v ** 1.7 + 0.7 * s * s * (3 - 2 * s)


def shift_boxes(boxes, dx=0.0, dy=0.0, dz=0.0):
    return [gbox((lo[0] + dx, lo[1] + dy, lo[2] + dz), (hi[0] + dx, hi[1] + dy, hi[2] + dz), role, inf, mir)
            for lo, hi, role, inf, mir in boxes]


def mirror_y(boxes):
    """Те же коробки ниже нуля (y → −y)."""
    return [gbox((lo[0], -hi[1], lo[2]), (hi[0], -lo[1], hi[2]), role, inf, mir) for lo, hi, role, inf, mir in boxes]


def prism_bow_parts():
    """Призматитовый лук (п. 4.111): рукоять в бирюзовой коже с кристаллом призматита спереди; плечи — гнутые
    полосы призматита (перелив розового и голубого), к концам тоньше, кончики загнуты вперёд и одеты серебром;
    тетива светлая, из двух половин (кости string_t/string_b — дети плеч, натяжение — BowPose); стрела (кость arrow)
    видна только при натяжении; вокруг рукояти кружат три призматических осколка."""
    grip = round4((-0.95, -2.5, -0.8), (0.95, 2.5, 0.8), "pgrip") \
        + round4((-1.05, 2.3, -0.88), (1.05, 2.75, 0.88), "silver", st=0.03) \
        + round4((-1.05, -2.75, -0.88), (1.05, -2.3, 0.88), "silver", st=0.03)

    def hw(y):
        v = (y - BOW_PIVOT_Y) / (BOW_TIP_Y - BOW_PIVOT_Y)
        return 0.62 - 0.3 * v

    def hz(y):
        v = (y - BOW_PIVOT_Y) / (BOW_TIP_Y - BOW_PIVOT_Y)
        return 0.72 - 0.32 * v

    limb = strips_y(BOW_PIVOT_Y - 0.4, BOW_TIP_Y - 0.25, 0.3, lambda y: (bow_limb_x(y) - hw(y), bow_limb_x(y) + hw(y)), hz, "limb")
    tip = ball(BOW_TIP_X, BOW_TIP_Y, 0, 0.45, "silver")
    string = [gbox((BOW_TIP_X - 0.11, 0.0, -0.11), (BOW_TIP_X + 0.11, BOW_TIP_Y, 0.11), "string")]
    string_t = GP("string_t", (BOW_TIP_X, BOW_TIP_Y, 0), string)
    string_b = GP("string_b", (BOW_TIP_X, -BOW_TIP_Y, 0), mirror_y(string))
    limb_t = GP("limb_t", (0, BOW_PIVOT_Y, 0), limb + tip, children=[string_t])
    limb_b = GP("limb_b", (0, -BOW_PIVOT_Y, 0), mirror_y(limb + tip), children=[string_b])
    ax, az = BOW_TIP_X, -1.02
    arrow = [gbox((ax + 0.2, -0.14, az - 0.14), (ax + 15.4, 0.14, az + 0.14), "shaft")] + shift_boxes(
               strips_x(ax + 15.4, ax + 17.8, 0.3, lambda x: (-(0.55 * (ax + 17.8 - x) / 2.4 + 0.06), 0.55 * (ax + 17.8 - x) / 2.4 + 0.06),
                        lambda x: 0.16 + 0.1 * (ax + 17.8 - x) / 2.4, "prism")
             + strips_x(ax + 0.6, ax + 3.4, 0.35, lambda x: (0.14, 0.14 + 0.62 * (x - ax - 0.6) / 2.8 + 0.08), 0.07, "fletch")
             + strips_x(ax + 0.6, ax + 3.4, 0.35, lambda x: (-(0.14 + 0.62 * (x - ax - 0.6) / 2.8 + 0.08), -0.14), 0.07, "fletch"), dz=az)
    return [GP("bow", (0, 0, 0), grip + round4((0.95, -0.95, -0.55), (1.6, 0.95, 0.55), "prism", st=0.03), children=[
        limb_t, limb_b, GP("arrow", (ax, 0, az), arrow),
        orbit("orbit", (0, 0, 0), 2.6, 3, 0.42, 0.42, role="chip", phase=0.08)])]


def amber_handle(top):
    """Рукоять янтарных инструментов: медовое дерево, обмотка кожей, латунные пояски, навершие — капля янтаря."""
    return (round4((-0.9, -4.5, -0.9), (0.9, top, 0.9), "wood")
            + round4((-1.1, -3.5, -1.1), (1.1, 2.9, 1.1), "agrip", st=0.03)
            + round4((-1.32, 2.9, -1.32), (1.32, 3.4, 1.32), "brass", st=0.03)
            + round4((-1.32, -4.05, -1.32), (1.32, -3.5, 1.32), "brass", st=0.03)
            + sphere(0, -5.35, 0, 1.15, "amber"))


def honey_drip(name, x, y, z=0.0):
    return GP(name, (x, y, z), [gbox((x - 0.2, y - 0.7, z - 0.2), (x + 0.2, y, z + 0.2), "honey")])


def amber_pickaxe_parts():
    """Янтарная кирка (п. 4.111): муфта — медовые соты, по обе стороны — тяжёлые клювы из янтаря дугой вниз,
    кончики скруглены; в середине — янтарная капля в латуни; с клювов тянется мёд."""
    base = amber_handle(18.5) + round4((-1.75, 16.6, -1.6), (1.75, 22.2, 1.6), "comb", st=0.04) \
        + round4((-1.3, 22.2, -1.15), (1.3, 22.85, 1.15), "brass", st=0.03)

    def yc(x):
        return 19.4 - 0.07 * (abs(x) - 1.7) ** 2

    def hh(x):
        return max(0.35, 1.55 - 0.085 * (abs(x) - 1.7))

    beak = strips_x(1.7, 10.6, 0.25, lambda x: (yc(x) - hh(x), yc(x) + hh(x)), lambda x: max(0.4, 1.25 - 0.075 * (x - 1.7)), "amber_p")
    tip = sphere(10.75, yc(10.75), 0, 0.62, "amber_p")
    base += beak + tip + mirror_x(beak + tip)
    base += oval_xy(0, 19.4, -1.95, 1.95, 1.1, 1.1, "brass", st=0.03) + oval_xy(0, 19.4, -2.25, 2.25, 0.66, 0.66, "amber_p", st=0.03)
    return [GP("tool", (0, 0, 0), base, children=[
        honey_drip("drip_a", 9.6, yc(9.6) - hh(9.6) + 0.1), honey_drip("drip_b", -6.2, yc(6.2) - hh(6.2) + 0.1)])]


def amber_axe_parts():
    """Янтарный топор (п. 4.111): на +x — широкое лезвие из янтаря с выпуклой кромкой и бородой вниз, на −x — короткий
    сотовый обух-шишка; муфта — соты в латуни; с бороды капает мёд."""
    base = amber_handle(21) + round4((-1.6, 15.0, -1.45), (1.6, 21.3, 1.45), "comb", st=0.04) + ball(0, 21.9, 0, 0.55, "brass")
    yc = 18.4

    def lo(x):
        k = min(1.0, (x - 1.5) / 5.4)
        return yc - 1.3 - 4.0 * k ** 1.3

    def hi(x):
        k = min(1.0, (x - 1.5) / 5.4)
        return yc + 1.3 + 1.9 * k ** 0.9

    def rim(x):
        return max(0.0, 1 - ((x - 6.9) / 1.45) ** 2) ** 0.5

    blade = strips_x(1.5, 6.9, 0.4, lambda x: (lo(x), hi(x)), lambda x: 0.7 - 0.05 * (x - 1.5), "amber_a")
    blade += strips_x(6.9, 8.35, 0.25, lambda x: (lo(6.9) + (yc - lo(6.9)) * (1 - rim(x)), hi(6.9) - (hi(6.9) - yc) * (1 - rim(x))), 0.32, "amber_a")
    poll = rod_x(-1.5, -3.2, yc, 0, 1.3, "comb") + sphere(-3.5, yc, 0, 1.05, "amber_a")
    base += blade + poll + oval_xy(0, yc, -1.85, 1.85, 0.62, 0.62, "amber_a", st=0.03)
    return [GP("tool", (0, 0, 0), base, children=[honey_drip("drip_a", 5.6, lo(5.6) + 0.1), honey_drip("drip_b", 7.7, yc - 1.4)])]


def amber_shovel_parts():
    """Янтарная лопата (п. 4.111): штык-капля из янтаря — от плеч шире к круглому носу, посередине сотовое ребро;
    муфта — латунь; с носа капает мёд."""
    base = amber_handle(15) + round4((-1.4, 13.8, -1.2), (1.4, 16.8, 1.2), "brass", st=0.04)

    def w(y):
        if y < 18.6:
            return 2.6 + 1.5 * (y - 16.4) / 2.2
        k = min(1.0, (y - 18.6) / 8.4)
        return 4.1 * max(0.0, 1 - k ** 2.6) ** 0.5

    base += strips_y(16.4, 27.0, 0.4, lambda y: w(y) if w(y) > 0.12 else None, lambda y: 0.55 if w(y) > 1.0 else 0.4, "amber_s")
    base += strips_y(16.8, 23.6, 0.5, lambda y: 0.75 - 0.05 * (y - 16.8), 0.78, "comb")
    return [GP("tool", (0, 0, 0), base, children=[honey_drip("drip_a", 0.0, 27.0), honey_drip("drip_b", 3.4, 20.6)])]


WEAPON_PARTS_111 = {"luminite_dagger": ("dagger", luminite_dagger_parts), "storm_quartz_spear": ("spear", storm_spear_parts),
                    "blightglass_scythe": ("scythe", blight_scythe_parts), "ash_iron_hammer": ("hammer", ash_hammer_parts),
                    "prismatite_bow": ("bow", prism_bow_parts), "amber_pickaxe": ("pickaxe", amber_pickaxe_parts),
                    "amber_axe": ("axe", amber_axe_parts), "amber_shovel": ("shovel", amber_shovel_parts)}

# хват новых видов — как у меча (рукоять в начале координат); длинные (копьё, коса) торчат дальше острием, кинжал короче
GEAR_GRIP.update({"dagger": 0.0, "spear": 0.0, "scythe": 0.0, "hammer": 0.0, "bow": 0.0})

# Лук: модель кладётся на место спрайта ванильного лука (bow_pulling_2.png) — плечи по диагонали снизу слева вверх
# вправо, стрела смотрит вверх влево, тетива — справа снизу от рукояти; дальше — ванильные трансформы лука (bow.json).
# С поворотом на 45° (стрела вверх вправо) при натяжении от первого лица стрела смотрела в небо.
BOW_SCALE = 0.62
BOW_ANCHOR = (0.0, 0.0, 0.0)
VANILLA_BOW = {
    "thirdperson_righthand": ([-80, 260, -40], [-1, -2, 2.5], 0.9),
    "thirdperson_lefthand": ([-80, -280, 40], [-1, -2, 2.5], 0.9),
    "firstperson_righthand": ([0, -90, 25], [1.13, 3.2, 1.13], 0.68),
    "firstperson_lefthand": ([0, 90, -25], [1.13, 3.2, 1.13], 0.68),
    "ground": ([0, 0, 0], [0, 2, 0], 0.5),
    "fixed": ([0, 180, 0], [0, 0, 0], 1.0),
}


def bow_display():
    k = BOW_SCALE
    pre = rot_xyz(0, 0, 135) @ rot_xyz(0, 180, 0)
    anchor = np.array(BOW_ANCHOR)
    out = {}
    for view, (angles, trans, scale) in VANILLA_BOW.items():
        rv = rot_xyz(*angles)
        r = rv @ pre
        t = np.array(trans, float) + scale * (rv @ anchor)
        out[view] = {"rotation": euler_xyz(r), "translation": [round(float(v), 3) for v in t], "scale": [round(scale * k, 4)] * 3}
    return out


def weapon_item_json(name, kind, parts):
    gear_item_json(name, kind, parts)
    if kind == "bow":
        path = RES / "models" / "item" / f"{name}.json"
        data = json.loads(path.read_text(encoding="utf-8"))
        data["base"]["display"] = bow_display()
        path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


def amber_charm_worn(m):
    """Янтарный амулет надетый (п. 4.111): кожаный шнурок буквой V от плеч к груди, латунный колпачок и капля янтаря."""
    def B(lo, hi, tex):
        (x0, y0, z0), (x1, y1, z1) = lo, hi
        m.box((8 + x0, 16 - y1, 8 + z0), (8 + x1, 16 - y0, 8 + z1), tex)
    zc0, zc1 = -2.55, -2.3
    for side in (-1, 1):
        for i in range(6):
            t = i / 5
            cx, cy = side * (2.7 - 2.3 * t), 0.2 + 3.3 * t
            B((cx - 0.28, cy - 0.3, zc0), (cx + 0.28, cy + 0.32, zc1), "cord")
    B((-0.55, 3.45, -2.85), (0.55, 4.0, -2.4), "metal")
    for (y0, y1, w, z) in ((3.95, 4.4, 1.1, 0.0), (4.4, 5.3, 1.6, 0.05), (5.3, 5.9, 1.2, 0.1), (5.9, 6.3, 0.6, 0.15)):
        B((-w / 2, y0, -3.05 + z), (w / 2, y1, -2.45 - z), "gem")


def amber_charm_assets():
    t = Tex(seed_of("worn_cord"), 16, 16, k=1)
    for y in range(16):
        for x in range(16):
            t.fput(x, y, W_HONEY_LEATHER[2] if (x + y) % 3 else W_HONEY_LEATHER[3])
    t.save("item/worn_cord")
    t = Tex(seed_of("worn_amber"), 16, 16, k=1)
    for y in range(16):
        for x in range(16):
            d = min(1.0, ((x - 7.5) ** 2 + (y - 6.5) ** 2) ** 0.5 / 8)
            t.fput(x, y, mix(AMBER[4], AMBER[2], d))
    t.save("item/worn_amber")
    worn_model("amber_charm_worn", {"metal": "worn_gold", "gem": "worn_amber", "cord": "worn_cord"}, amber_charm_worn)
    worn_item("amber_charm", "amber_charm", "amber_charm_worn")
    ic = Icon(seed_of("amber_charm"))
    # шнурок — замкнутая петля ожерелья (полукруг сверху читался ручкой сумочки), капля висит на её нижней точке
    def cord(x, y, cx=8.0, cy=5.4, rx=6.1, ry=4.5):
        d = (math.hypot((x - cx) / rx, (y - cy) / ry) - 1) * min(rx, ry)
        return -0.85 <= d <= 0.05
    ic.shape(lambda x, y: (W_HONEY_LEATHER, None) if cord(x, y) else None)
    ic.shape(lambda x, y: (GOLD, None) if ((x - 8) / 1.5) ** 2 + ((y - 10.2) / 1.0) ** 2 <= 1 else None)
    ic.shape(lambda x, y: (AMBER, None) if ((x - 8) / 2.6) ** 2 + ((y - 12.9) / 2.8) ** 2 <= 1 else None)
    ic.render("item/amber_charm", glints=[(7, 12, 0xFFFFFF)])


def weapons_111():
    for name, (kind, fn) in WEAPON_PARTS_111.items():
        parts = fn()
        for tw, th in ((64, 64), (128, 64), (128, 128), (256, 128), (256, 256)):
            try:
                gear_model(name, parts, weapons_skin(), tw, th)
                break
            except ValueError:
                continue
        weapon_item_json(name, kind, parts)
    amber_charm_assets()


# ---------- Трофеи боссов п. 4.112: Копьё Порога, Студенистый хлыст, Набатный кистень, Игла Ткача ----------
T_STONE = [0x2E2838, 0x4A4458, 0x686078, 0x8A8298, 0xAEA6BC, 0xD2CCDC]     # светлый резной камень арки Врат
T_SLATE = [0x24202E, 0x342F42, 0x464058, 0x5A536E, 0x706886, 0x88809E]     # сланец древка с лиловым отливом
T_LEATHER = [0x12081C, 0x200E30, 0x301646, 0x42205C, 0x562C74, 0x6C3A8E]   # фиолетовая кожа хвата
J_PEARL = [0x5A5060, 0x7E7488, 0xA49CAE, 0xC8C2D0, 0xE6E2EC, 0xFFFFFF]
J_RIBBON = [0x4A1232, 0x721E50, 0x9C3070, 0xC24C92, 0xE070B2, 0xF6A0D0]
F_IVORY = [0x3A3428, 0x5E5644, 0x847A62, 0xAAA084, 0xCEC6A8, 0xF0EAD0]
F_CLOTH = [0x22304A, 0x34486A, 0x4A6490, 0x6886B4, 0x8EAAD4, 0xC4D6F0]   # голубая ткань хвата, как стёкла Хора
F_BRONZE = [0x4A2E06, 0x7A4E0E, 0xB07818, 0xDCA22A, 0xF2C440, 0xFFE27A]   # насыщенная колокольная бронза


def stone3d(pal, seed=61, period=2.6):
    """Резной камень по телу (п. 4.112): ровный светлый камень с мягкими пятнами, верх светлее — без кладки по брускам."""
    f = _waves(seed, period)
    base = [np.array(rgba(c)[:3], float) for c in pal]

    def fn(X, Y, Z, face):
        c = base[3] * (1 + 0.08 * f(X, Y, Z))[..., None]
        if face == "up":
            c = c * 0.7 + base[5] * 0.3
        return c * (0.82 if face == "down" else 1.0)
    return body_paint(fn)


def jelly3d(y0, y1, glow=0.36):
    """Студень хлыста по телу (п. 4.112): от рукояти к кончику — розовый, сиреневый, мятный (как глаза Матери),
    поперёк — перелив опала; светится изнутри."""
    pink, lilac, mint = (np.array(rgba(c)[:3], float) for c in (0xF078C0, 0xB482E0, 0x86E8CC))
    hi = np.array(rgba(0xFFFFFF)[:3], float)

    def fn(X, Y, Z, face):
        t = np.clip((Y - y0) / (y1 - y0), 0, 1)
        a = np.clip(t * 2, 0, 1)[..., None]
        b = np.clip(t * 2 - 1, 0, 1)[..., None]
        c = pink * (1 - a) + lilac * a
        c = c * (1 - b) + mint * b
        c = c * (0.92 + 0.1 * np.sin(X * 1.3 + Z * 1.1 + Y * 0.35))[..., None]
        if face == "up":
            c = c * 0.75 + hi * 0.25
        return c * (0.85 if face == "down" else 1.0)
    return body_paint(fn, glow)


def bell3d(pal, cx, top, mouth_y, mouth_r):
    """Бронза колокола по телу (п. 4.112): от макушки (top) к раструбу (mouth_y; выше или ниже макушки) светлее,
    мягкий блик сбоку; на гранях раструба — тёмное нутро со светлой кромкой (колокол полый) и бледный свет изнутри."""
    base = [np.array(rgba(c)[:3], float) for c in pal]
    glow_c = np.array(rgba(0xF4DC9A)[:3], float)
    up = mouth_y > top
    mouth_face = "up" if up else "down"

    def inside(X, Y, Z):
        return (np.sqrt((X - cx) ** 2 + Z ** 2) < mouth_r) & ((Y > mouth_y) if up else (Y < mouth_y))

    def fn(X, Y, Z, face):
        t = np.clip((Y - top) / (mouth_y - top), 0, 1)[..., None]
        c = base[3] * (1 - t) + base[4] * t
        c = c * (1 + 0.12 * np.clip(1 - np.abs(X - cx + 1.2) / 1.6, 0, 1))[..., None]
        lip = np.clip(1 - np.abs(Y - mouth_y) / 0.45, 0, 1)[..., None]   # светлая губа по краю раструба
        c = c * (1 - 0.5 * lip) + base[5] * 0.5 * lip
        if face == mouth_face:
            c = np.where(inside(X, Y, Z)[..., None], base[0] * 0.55 + glow_c * 0.2, c * 0.35 + base[5] * 0.65)
        elif face in ("up", "down"):
            c = c * (0.75 + 0.25 * (face == "up")) + base[5] * (0.25 * (face == "up"))
        return c

    def glow(X, Y, Z):
        return np.where(inside(X, Y, Z) & (np.sqrt((X - cx) ** 2 + Z ** 2) < mouth_r * 0.8), 0.5, 0.0)
    return body_paint(fn, glow_fn=glow)


def grip3d(pal):
    """Тканевая обмотка хвата по телу (п. 4.112): ровный цвет с мягкой косой волной витков (низкий контраст), бок
    в тени. (Кисть обмотки рисует швы на каждом бруске — на скруглённом хвате из многих брусков выходила клетка.)"""
    lo, mid, hi = (np.array(rgba(pal[i])[:3], float) for i in (2, 3, 4))

    def fn(X, Y, Z, face):
        w = (0.5 + 0.5 * np.sin(Y * 2.2 + np.arctan2(Z, X) * 1.0))[..., None]
        c = mid * (1 - 0.3 * w) + hi * 0.3 * w
        if face in ("right", "back"):
            c = c * 0.78 + lo * 0.22
        return c * (1.06 if face == "up" else 0.85 if face == "down" else 1.0)
    return body_paint(fn)


def amethyst3d(y0, y1, glow=0.42):
    """Аметист клинка по телу (п. 4.112): у гнезда густой фиолетовый, к острию светлее; хребет посередине светлее,
    к кромкам гуще; бок в тени. (Кисть кристалла красила каждую тонкую полоску светлым ребром — клинок бледнел.)"""
    deep, mid, pale = (np.array(rgba(c)[:3], float) for c in (0x4A1C8C, 0x8A48D8, 0xD4B4FA))

    def fn(X, Y, Z, face):
        t = np.clip((Y - y0) / (y1 - y0), 0, 1)[..., None]
        ridge = np.clip(1 - np.abs(X) / 1.4, 0, 1)[..., None] * 0.55
        c = deep * (1 - t) + mid * t
        c = c * (1 - ridge) + pale * ridge
        c = c * (1 - 0.35 * t ** 2) + pale * 0.35 * t ** 2
        if face in ("right", "back"):
            c = c * 0.72 + deep * 0.28
        return c * (1.1 if face == "up" else 0.85 if face == "down" else 1.0)
    return body_paint(fn, glow=glow)


def needle3d(y0, y1):
    """Игла (п. 4.112): у ушка тёплое золото, к острию — светлое серебро; верх светлее, бок в тени."""
    gold, silver = np.array(rgba(GOLD[3])[:3], float), np.array(rgba(STARSILVER[4])[:3], float)
    dark = np.array(rgba(STARSILVER[2])[:3], float)

    def fn(X, Y, Z, face):
        t = np.clip((Y - y0) / (y1 - y0) * 2.2, 0, 1)[..., None]
        c = gold * (1 - t) + silver * t
        if face in ("right", "back"):
            c = c * 0.75 + dark * 0.25
        return c * (1.08 if face == "up" else 0.85 if face == "down" else 1.0)
    return body_paint(fn)


def loop_ring(cx, cy, cz, ry, rw, t, role, plane="xy", n=10):
    """Звено цепи или ушко (п. 4.112): овал из n брусков толщиной t; plane — плоскость кольца (xy — видно спереди
    «О», yz — с ребра, тонкой чертой)."""
    out = []
    for i in range(n):
        a = 2 * math.pi * (i + 0.5) / n
        u, v = rw * math.cos(a), ry * math.sin(a)
        h = t / 2 * (1 + 0.013 * i)
        if plane == "xy":
            out.append(gbox((cx + u - h, cy + v - h, cz - h), (cx + u + h, cy + v + h, cz + h), role))
        else:
            out.append(gbox((cx - h, cy + v - h, cz + u - h), (cx + h, cy + v + h, cz + u + h), role))
    return out


def trophies_skin():
    """Кожа трофеев (п. 4.112): роли разных материалов — каждая модель берёт свои."""
    return Skin({
        "*": polished(T_STONE, 3),
        # Копьё Порога
        "tshaft": layered(surface(T_SLATE, 2, 3), on_faces(ALL_FACES, grain(T_SLATE))),
        "tgrip": wrap_brush(T_LEATHER),
        "tstone": stone3d(T_STONE),
        "trune": gem_glow(0xB070F0),
        "tcrys": amethyst3d(25.7, 36.9),
        "tcedge": amethyst3d(25.7, 36.9, 0.5),
        "tcridge": amethyst3d(25.2, 36.4, 0.55),
        "tglow": glow_fill(0xC89CFF),
        # Студенистый хлыст
        "jribbon": wrap_brush(J_RIBBON),
        "jgold": polished(GOLD, 3),
        "jpearl": polished(J_PEARL, 4, bevel=False),
        "jheart": gem_glow(0xFF8CD0),
        "jelly": jelly3d(6.0, 32.0),
        "jtip": glow_fill(0x9AF4DA, 0xE0FFF4),
        "jdrip": glow_fill(0xF2A0D8),
        # Набатный кистень
        "fwood": layered(surface(F_IVORY, 3, 4), on_faces(ALL_FACES, grain(F_IVORY))),
        "fcloth": grip3d(F_CLOTH),
        "fgold": polished(GOLD, 3),
        "fbell": bell3d(F_BRONZE, 0.0, 17.0, 22.85, 2.9),
        "fclapper": polished(F_BRONZE, 2),
        "fglint": glow_fill(0xF8E6B0),
        # Игла Ткача
        "rgrip": wrap_brush(GRIP_NIGHT),
        "rgold": polished(GOLD, 3),
        "rsteel": needle3d(4.6, 33.4),
        "rthread": glow_fill(0xF8D860, 0xFFF4B0),
        "rglint": glow_fill(0xFFF4B0),
    })


def threshold_spear_parts():
    """Копьё Порога (п. 4.112): древко тёмного сланца, хват в фиолетовой коже между двумя каменными кольцами, посредине
    поясок; внизу каменное остриё-подток; наверху — насад из резного светлого камня, расширяется кверху, как замковый
    камень арки Врат, на нём с обеих сторон светится руна; наконечник — широкий лист аметиста с ромбическим сечением
    и светлым ребром; вокруг насада по спирали кружат три камня (как обломки вокруг Стража), у острия — огоньки."""
    base = round4((-0.72, -13.0, -0.72), (0.72, 21.3, 0.72), "tshaft")
    base += round4((-0.9, -3.4, -0.9), (0.9, 3.4, 0.9), "tgrip", st=0.03)
    for y0 in (-3.9, 3.35):
        base += round4((-1.06, y0, -1.06), (1.06, y0 + 0.55, 1.06), "tstone", st=0.03)
    base += round4((-0.98, 11.6, -0.98), (0.98, 12.45, 0.98), "tstone", st=0.035)
    base += loft_y([(-17.0, 0, 0, 0.1, 0.1), (-15.8, 0, 0, 0.5, 0.5), (-14.4, 0, 0, 0.88, 0.88), (-12.7, 0, 0, 1.0, 1.0)], "tstone", sub=2)
    base += round4((-1.16, 20.85, -1.16), (1.16, 21.45, 1.16), "tstone", st=0.03)
    base += loft_y([(21.45, 0, 0, 1.0, 0.92), (22.6, 0, 0, 1.32, 0.98), (24.0, 0, 0, 1.7, 1.05), (25.3, 0, 0, 1.95, 1.1),
                    (25.85, 0, 0, 1.62, 0.98)], "tstone", sub=2)

    def w(y):
        return lerp_pts([(25.7, 1.5), (27.0, 2.5), (28.6, 2.75), (31.0, 2.1), (33.6, 1.1), (35.8, 0.36), (36.9, 0.06)], y)

    def d(y):
        return 0.3 + 0.5 * min(1.0, w(y) / 2.75)

    base += strips_y(25.7, 36.9, 0.35, lambda y: w(y) - 0.5 if w(y) - 0.5 > 0.12 else None, d, "tcrys")
    base += strips_y(25.7, 36.9, 0.35, w, lambda y: 0.42 * d(y), "tcedge")
    base += strips_y(26.2, 35.4, 0.4, lambda y: 0.32 if y < 33.5 else 0.2, lambda y: d(y) + 0.12, "tcridge")
    stones = []
    for i, (a, yy) in enumerate(((0.35, 22.3), (2.45, 23.7), (4.55, 25.1))):
        x, z = 3.0 * math.cos(a), 3.0 * math.sin(a)
        s = 0.8 - 0.06 * i
        stones += round4((x - s, yy - s * 0.85, z - s), (x + s, yy + s * 0.85, z + s), "tstone", st=0.02 + 0.006 * i)
    rune = cabochon(0, 23.7, -1.42, -1.0, 0.46, "trune") + cabochon(0, 23.7, 1.0, 1.42, 0.46, "trune")
    return [GP("spear", (0, 0, 0), base, children=[
        GP("rune", (0, 23.7, 0), rune),
        GP("orbit", (0, 23.7, 0), stones, floating=True),
        spark("mote_a", (-2.5, 30.4, 0.3), 0.38, "tglow"), spark("mote_b", (2.4, 33.0, -0.3), 0.32, "tglow"),
        spark("mote_c", (0.4, 37.8, 0), 0.28, "tglow")])]


def jelly_whip_parts():
    """Студенистый хлыст (п. 4.112): рукоять в розовой ленте между золотыми кольцами, навершие — жемчужина; наверху
    золотая чашечка с розовым камнем-сердцем (как у Матери на груди); из неё — сам хлыст: сужающееся щупальце студня,
    от рукояти розовое, к кончику сиреневое и мятное, изгибается всё круче и на конце закручивается крючком; кончик
    светится; со студня срываются капли."""
    base = round4((-0.82, -3.8, -0.82), (0.82, 3.6, 0.82), "jribbon")
    for y0 in (-4.3, 3.5):
        base += round4((-1.0, y0, -1.0), (1.0, y0 + 0.55, 1.0), "jgold", st=0.03)
    base += sphere(0, -5.35, 0, 1.08, "jpearl")
    base += loft_y([(4.0, 0, 0, 0.92, 0.92), (4.9, 0, 0, 1.22, 1.22), (5.7, 0, 0, 1.3, 1.3), (6.3, 0, 0, 1.06, 1.06)], "jgold")
    heart = cabochon(0, 5.1, -1.62, -1.15, 0.44, "jheart") + cabochon(0, 5.1, 1.15, 1.62, 0.44, "jheart")
    lash = bend_chain("lash", (0, 6.2, 0), [(3.2, 0, 0), (3.2, 8, 0), (3.1, 10, 0), (3.0, 8, 0), (2.9, 0, 0),
                                            (2.8, -10, 0), (2.6, -16, 0), (2.4, -20, 0), (2.2, -24, 0)],
                      0.88, 0.24, "jelly", tip="jtip", tip_len=1.0)
    return [GP("whip", (0, 0, 0), base, children=[
        GP("heart", (0, 5.1, 0), heart), lash,
        spark("drip_a", (1.8, 15.0, 0), 0.34, "jdrip"), spark("drip_b", (-1.4, 9.5, 0), 0.3, "jdrip")])]


def toll_flail_parts():
    """Набатный кистень (п. 4.112): рукоять из светлого дерева, хват в бело-золотой ткани между золотыми кольцами,
    навершие — золотой шар; наверху золотой колпак с ушком, от него два звена цепи (одно видно кольцом, другое —
    с ребра) к колоколу Хора — колокол раскачивается раструбом от руки, как на звоннице: круглый купол, пояс на
    плече, неширокий раструб; нутро тёмное и светится бледным золотом, из раструба выглядывает язык, над ним искры.
    (Колокол сбоку рукояти, раструбом вниз, на значке и в руке читался топором.)"""
    base = round4((-0.8, -6.2, -0.8), (0.8, 9.4, 0.8), "fwood")
    base += round4((-0.98, -3.4, -0.98), (0.98, 3.4, 0.98), "fcloth", st=0.03)
    for y0 in (-3.9, 3.35):
        base += round4((-1.12, y0, -1.12), (1.12, y0 + 0.55, 1.12), "fgold", st=0.03)
    base += sphere(0, -7.15, 0, 1.12, "fgold")
    base += loft_y([(9.0, 0, 0, 0.96, 0.96), (9.8, 0, 0, 1.22, 1.22), (10.5, 0, 0, 1.0, 1.0), (10.95, 0, 0, 0.55, 0.55)], "fgold")
    base += loop_ring(0, 11.62, 0, 0.66, 0.62, 0.3, "fgold", "xy", n=10)
    links = loop_ring(0, 13.25, 0, 1.02, 0.6, 0.3, "fgold", "yz", n=10) + loop_ring(0, 14.95, 0, 1.02, 0.6, 0.3, "fgold", "xy", n=10)
    crown = loop_ring(0, 16.55, 0, 0.6, 0.5, 0.3, "fgold", "yz", n=8)
    # профиль колокола: узкая макушка, плечо, талия, широкий раструб с губой (почти цилиндр читался лопатой)
    body = loft_y([(16.95, 0, 0, 0.95, 0.95), (17.3, 0, 0, 1.6, 1.6), (17.9, 0, 0, 2.05, 2.05), (18.7, 0, 0, 2.15, 2.15),
                   (19.9, 0, 0, 1.98, 1.98), (21.0, 0, 0, 2.08, 2.08), (21.9, 0, 0, 2.45, 2.45), (22.5, 0, 0, 2.95, 2.95),
                   (22.9, 0, 0, 3.2, 3.2)], "fbell", sub=2)
    # полый раструб: губа кольцом выше дна — внутри видно тёмное нутро (плоская крышка сверху читалась куполом)
    for i in range(18):
        a = 2 * math.pi * (i + 0.5) / 18
        h = 0.3 * (1 + 0.013 * i)
        d = 0.035 * (i % 4)
        cx_, cz_ = 3.2 * math.cos(a), 3.2 * math.sin(a)
        body.append(gbox((cx_ - h, 22.62 - d, cz_ - h), (cx_ + h, 23.55 + d, cz_ + h), "fbell"))
    body += round4((-2.2, 18.43, -2.2), (2.2, 18.73, 2.2), "fbell", st=0.03)
    clapper = round4((-0.24, 19.6, -0.24), (0.24, 23.2, 0.24), "fclapper", st=0.03) + sphere(0, 23.62, 0, 0.68, "fclapper")
    bell = GP("bell", (0, 16.55, 0), crown + body, children=[GP("clapper", (0, 19.6, 0), clapper)])
    chain = GP("chain", (0, 12.2, 0), links, children=[bell])
    return [GP("flail", (0, 0, 0), base, children=[
        chain, spark("glint_a", (-1.5, 24.6, 0.4), 0.34, "fglint"), spark("glint_b", (1.3, 25.2, -0.4), 0.3, "fglint")])]


def needle_rapier_parts():
    """Игла Ткача (п. 4.112): длинная круглая игла — у основания золотая, к острию серебряная; у гарды — ушко иглы
    (продолговатая прорезь); гарда — золотое кольцо-муфта, вокруг кулака — дужка, с другой стороны — загнутый к клинку
    ус с шариком; хват в ночной синей обмотке; навершие — катушка Ткача: две золотые щёчки и намотанная светящаяся
    нить, свободный конец нити висит; вдоль клинка — золотые искры."""
    base = round4((-0.78, -3.4, -0.78), (0.78, 3.4, 0.78), "rgrip")
    for y0 in (-3.85, 3.3):
        base += round4((-0.96, y0, -0.96), (0.96, y0 + 0.55, 0.96), "rgold", st=0.03)
    base += round4((-1.32, -6.9, -1.32), (1.32, -6.42, 1.32), "rgold", st=0.03)
    base += round4((-1.32, -4.55, -1.32), (1.32, -4.1, 1.32), "rgold", st=0.04)
    base += sphere(0, -7.28, 0, 0.5, "rgold")
    base += round4((-1.08, 3.85, -1.08), (1.08, 4.7, 1.08), "rgold", st=0.03)
    # ушко: две щеки с прорезью между ними, снизу и сверху — перемычки
    base += round4((-0.7, 4.7, -0.42), (0.7, 5.3, 0.42), "rsteel", st=0.02)
    for sx in (-1, 1):
        x0, x1 = sorted((sx * 0.3, sx * 0.72))
        base += [gbox((x0, 5.3, -0.36), (x1, 7.7, 0.36), "rsteel")]
    base += loft_y([(7.7, 0, 0, 0.72, 0.4), (8.6, 0, 0, 0.6, 0.52), (14.0, 0, 0, 0.5, 0.5), (20.0, 0, 0, 0.42, 0.42),
                    (26.0, 0, 0, 0.32, 0.32), (30.0, 0, 0, 0.2, 0.2), (32.6, 0, 0, 0.09, 0.09), (33.4, 0, 0, 0.03, 0.03)], "rsteel")
    base += tube([(0.95, 4.1, 0), (2.3, 3.4, 0), (2.85, 1.0, 0), (2.6, -1.8, 0), (1.8, -3.6, 0), (0.92, -4.05, 0)], 0.3, 0.27, "rgold")
    base += tube([(-0.95, 4.3, 0), (-2.0, 4.6, 0), (-2.75, 5.4, 0), (-2.95, 6.3, 0)], 0.3, 0.24, "rgold") + sphere(-2.95, 6.55, 0, 0.42, "rgold")
    spool = round4((-1.0, -6.42, -1.0), (1.0, -4.55, 1.0), "rthread", st=0.02)
    tail = bend_chain("tail", (1.0, -5.6, 0), [(1.1, 160, 0), (1.0, 18, 0), (0.9, -22, 0)], 0.14, 0.1, "rthread")
    return [GP("rapier", (0, 0, 0), base, children=[
        GP("spool", (0, -5.5, 0), spool, children=[tail]),
        spark("glint_a", (1.0, 17.0, 0), 0.32, "rglint"), spark("glint_b", (-0.9, 24.0, 0), 0.28, "rglint"),
        spark("glint_c", (0.7, 29.5, 0), 0.24, "rglint")])]


TROPHY_PARTS_112 = {"threshold_spear": ("spear", threshold_spear_parts), "jelly_whip": ("whip", jelly_whip_parts),
                    "toll_flail": ("flail", toll_flail_parts), "needle_rapier": ("rapier", needle_rapier_parts)}
GEAR_GRIP.update({"whip": 0.0, "flail": 0.0, "rapier": 0.0})


def trophies_112(only=None):
    for name, (kind, fn) in TROPHY_PARTS_112.items():
        if only and name not in only:
            continue
        parts = fn()
        for tw, th in ((64, 64), (128, 64), (128, 128), (256, 128), (256, 256)):
            try:
                gear_model(name, parts, trophies_skin(), tw, th)
                break
            except ValueError:
                continue
        weapon_item_json(name, kind, parts)


# ---------- п. 4.113: големы — семь тел на одном скелете, вещи по ядру ----------
# Скелет у всех один (GOLEM_J), поэтому анимации общие (GenGeo golem_anims, ключи «animation.golem.*»), а тело у каждого
# материала своё: сноп в мешковине, глиняный горшок, пень, валуны, котёл, лунный доспех, кристальная сталь. Глаза и камень
# ядра — серые в слое свечения: GolemRenderer красит свечение в цвет ядра (кто чем занят — видно по глазам). Вещи (kit_*)
# есть в каждой модели, рендерер показывает одну: топор, серп, меч со щитом, посох с колокольцем, колба, метла, корзина, короб.
GOLEM_J = {"hip": (-2.7, 7.4, 0), "knee": (-2.7, 4.3, 0), "shoulder": (-6.2, 15.9, 0), "elbow": (-7.4, 11.3, 0),
           "fist": (-7.6, 6.5, 0), "waist": (0, 7.6, 0), "neck": (0, 17.4, 0)}
GOLEM_KITS = ("collector", "harvester", "guard", "porter", "lumberjack", "shepherd", "alchemist", "cleaner")


def gr3(lo, hi, role, st=0.0):
    """Круглый брусок из трёх (п. 4.113): как round4, но на брусок меньше — големов на ферме десятки."""
    cx, cz, hx, hz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2, (hi[0] - lo[0]) / 2, (hi[2] - lo[2]) / 2
    return [gbox((cx - hx * a, lo[1] + st * i * 0.5, cz - hz * b), (cx + hx * a, hi[1] - st * i * 0.5, cz + hz * b), role)
            for i, (a, b) in enumerate(((1.0, 0.42), (0.42, 1.0), (0.78, 0.78)))]


def gell(cx, cy, cz, rx, ry, rz, role):
    """Эллипсоид по размеру: мелочь — два бруска, средний — семь, крупный — десять (у sphere всегда шестнадцать)."""
    big = max(rx, ry, rz)
    if big < 0.95:
        return [gbox((cx - rx, cy - ry * 0.6, cz - rz), (cx + rx, cy + ry * 0.6, cz + rz), role),
                gbox((cx - rx * 0.62, cy - ry, cz - rz * 0.62), (cx + rx * 0.62, cy + ry, cz + rz * 0.62), role)]
    lv = ((0.95, 0.36, 3), (0.73, 0.71, 3), (0.42, 0.98, 1)) if big < 2.5 else ((0.96, 0.3, 4), (0.8, 0.62, 3), (0.55, 0.86, 3), (0.3, 1.0, 1))
    out = []
    for i, (w, h, n) in enumerate(lv):
        lo, hi = (cx - rx * w, cy - ry * h, cz - rz * w), (cx + rx * w, cy + ry * h, cz + rz * w)
        out += [gbox(lo, hi, role)] if n == 1 else (gr3 if n == 3 else round4)(lo, hi, role, st=0.03 * (i + 1))
    return out


def gdome(cx, y0, cz, r, ry, role, rz=None):
    """Купол стопы или шляпки: три уровня по три бруска (у dome — четыре по четыре)."""
    rz = r if rz is None else rz
    out = []
    for i, (w, h) in enumerate(((1.0, 0.42), (0.84, 0.74), (0.5, 1.0))):
        out += gr3((cx - r * w, y0 + 0.027 * (2 - i), cz - rz * w), (cx + r * w, y0 + ry * h, cz + rz * w), role, st=0.008)
    return out


def gsph(cx, cy, cz, r, role, ry=None):
    return gell(cx, cy, cz, r, r if ry is None else ry, r, role)


def gloft(st, role, k=0.04, sub=1):
    """loft_y подешевле: тонкие части — по три бруска на отрезок, широкие (от 2,6) — по четыре."""
    pts = [st[0]]
    for a, b in zip(st, st[1:]):
        pts += [tuple(a[i] + (b[i] - a[i]) * j / sub for i in range(5)) for j in range(1, sub + 1)]
    out = []
    for a, b in zip(pts, pts[1:]):
        y0, y1 = sorted((a[0], b[0]))
        cx, cz, hx, hz = ((a[i] + b[i]) / 2 for i in (1, 2, 3, 4))
        out += (gr3 if max(hx, hz) < 2.6 else round4)((cx - hx, y0 - 0.03, cz - hz), (cx + hx, y1, cz + hz), role, st=-k)
    return out


def gcord(pts, r0, r1, role, step=0.5, seed=0):
    """Верёвка, побег, корень: бусины по сглаженной ломаной — толстым два бруска крестом, тонким один."""
    L = sum(math.dist(a, b) for a, b in zip(pts, pts[1:]))
    r = max(r0, r1)
    n = max(3, int(L / max(step, r * 1.05)) + 1)
    out = []
    for i, (x, y, z) in enumerate(catmull(pts, n)):
        f = i / (n - 1)
        q = (r0 + (r1 - r0) * f) * (1 + 0.013 * math.sin(i * 2.7 + seed))
        h = max(q, L / (n - 1) * 0.56)
        if r < 0.4:
            out.append(gbox((x - q, y - h, z - q), (x + q, y + h, z + q), role))
        else:
            out += [gbox((x - q * 0.64, y - h, z - q * 0.64), (x + q * 0.64, y + h, z + q * 0.64), role),
                    gbox((x - q, y - h * 0.66 - 0.004, z - q), (x + q, y + h * 0.66 + 0.004, z + q), role)]
    return out


def gdisc(cx, cy, z0, z1, rx, ry, role, n=4, st=0.004):
    """Овальный диск лицом вперёд: n брусков по углам четверти — контур гладкий, без зубцов кольца из кубиков."""
    out = []
    for i in range(n):
        a = math.radians(90 * (i + 0.5) / n)
        out.append(gbox((cx - rx * math.cos(a), cy - ry * math.sin(a), min(z0, z1) - st * i), (cx + rx * math.cos(a), cy + ry * math.sin(a), max(z0, z1) - 0.011 * i), role))
    return out


def golem_eyes(y, z, x=1.6, w=1.75, h=2.05, brow=None, tilt=-6):
    """Глаза голема: овальная глазница, в ней светящаяся радужка со зрачком (бегает — кость look) и блик."""
    c = (-x, y, z)
    look = (gdisc(-x, y, z - 0.10, z + 0.2, w * 0.43, h * 0.44, "k_iris", 4) + gdisc(-x, y - 0.02, z - 0.15, z + 0.2, w * 0.21, h * 0.25, "k_pupil", 3)
            + [gbox((-x - w * 0.27, y + h * 0.05, z - 0.2), (-x - w * 0.06, y + h * 0.05 + w * 0.2, z + 0.2), "k_glint")])
    # веко цвета тела прикрывает верх глаза — взгляд спокойный, а не вытаращенный
    lid = [gbox((-x - w * 0.52, y + h * 0.33, z - 0.24), (-x + w * 0.52, y + h * 0.46, z + 0.3), "lid"), gbox((-x - w * 0.36, y + h * 0.44, z - 0.23), (-x + w * 0.36, y + h * 0.56, z + 0.3), "lid")]
    r = GP("blink_r", c, gdisc(-x, y, z - 0.05, z + 0.3, w / 2, h / 2, "k_white", 4) + lid, children=[GP("look_r", c, look, floating=True)], floating=True)
    out = [r, mirror_gp(r, "blink_l")]
    if brow:
        out += brow_pair((-x - 0.1, y + h * 0.5 + 0.72, z + 0.02), brow, h=0.42, tilt=tilt - 5)
    return out


def golem_gem(c, r, rim=None, rim_role="gem_rim", ry=None, rt=0.5):
    """Камень ядра: выпуклая линза из дисков и оправа — диск шире за ней; кость core — пульсирует."""
    x, y, z = c
    ry = r if ry is None else ry
    b = (gdisc(x, y, z - 0.2, z + 0.5, r, ry, "gem", 5) + gdisc(x, y, z - 0.5, z + 0.3, r * 0.78, ry * 0.78, "gem", 4) + gdisc(x, y, z - 0.72, z, r * 0.48, ry * 0.48, "gem", 3)
         + gdisc(x - r * 0.3, y + ry * 0.36, z - 0.78, z - 0.106, r * 0.17, ry * 0.14, "k_glint", 2, st=0.03))
    kids = [GP("core_rim", c, gdisc(x, y, z - 0.12, z + 0.7, r + rt, ry + rt, rim_role, 6), floating=True)] if rim else []
    return GP("core", c, b, children=kids, floating=True)


def gshard(name, at, L, r, rot, role="crystal"):
    """Кристалл-осколок: от корня чуть шире, к вершине сходит на нет; наклон — поворотом своей кости."""
    x, y, z = at
    b = []
    for i, (t0, t1, k) in enumerate(((-0.12, 0.2, 0.8), (0.18, 0.5, 1.0), (0.48, 0.7, 0.78), (0.68, 0.86, 0.5), (0.84, 1.0, 0.24))):
        q = r * k
        b += [gbox((x - q, y + L * t0, z - q * 0.66), (x + q, y + L * t1, z + q * 0.66), role), gbox((x - q * 0.66, y + L * t0 + 0.02, z - q), (x + q * 0.66, y + L * t1 - 0.02, z + q), role)]
    return GP(name, at, b, rot=rot, floating=True)


def golem_hat_straw(y, r):
    """Соломенная шляпа жнеца: широкие поля чуть волной, низкая тулья, лента."""
    b = []
    for k, (rr, dy) in enumerate(((r + 2.6, 0.0), (r + 1.8, 0.16), (r + 0.9, 0.32))):
        b += gr3((-rr, y + dy, -rr), (rr, y + dy + 0.42, rr), "hat_straw", st=0.03 + 0.012 * k)
    b += gloft([(y + 0.5, 0, 0, r * 0.92, r * 0.92), (y + 1.5, 0, 0, r * 0.88, r * 0.88)], "hat_band", k=0.03)
    b += gloft([(y + 1.45, 0, 0, r * 0.86, r * 0.86), (y + 2.3, 0, 0, r * 0.78, r * 0.78), (y + 2.9, 0, 0, r * 0.56, r * 0.56)], "hat_straw", k=0.04)
    return GP("kit_harvester_hat", (0, y, 0), b, floating=True)


def golem_hat_cap(y, r):
    """Вязаная шапка дровосека: отворот, купол, помпон набок."""
    b = gloft([(y - 0.5, 0, 0, r * 1.02, r * 1.02), (y + 0.8, 0, 0, r * 1.04, r * 1.04)], "knit_cuff", k=0.05)
    b += gloft([(y + 0.7, 0, 0.1, r * 0.95, r * 0.95), (y + 2.0, 0, 0.25, r * 0.88, r * 0.88), (y + 3.0, 0.2, 0.5, r * 0.62, r * 0.62),
                 (y + 3.6, 0.4, 0.8, r * 0.34, r * 0.34)], "knit", k=0.05)
    b += gsph(0.7, y + 4.1, 1.1, 0.95, "pompom")
    return GP("kit_lumberjack_hat", (0, y, 0), b, floating=True)


def golem_crest(y, r):
    """Гребень стража: латунный обод и невысокая щётка конского волоса ото лба к затылку."""
    b = gloft([(y - 0.35, 0, 0, r * 1.03, r * 1.03), (y + 0.45, 0, 0, r * 1.01, r * 1.01)], "brass", k=0.03)
    b += loft_z([(-r * 0.72, y + 1.9, 0.42, 0.7), (-r * 0.3, y + 3.0, 0.62, 1.0), (r * 0.25, y + 3.2, 0.68, 1.1), (r * 0.75, y + 2.4, 0.62, 1.1),
                 (r * 1.12, y + 0.9, 0.52, 1.0), (r * 1.3, y - 0.8, 0.34, 0.8)], "plume_red", k=0.04, sub=2)
    b += loft_z([(-r * 0.66, y + 1.2, 0.5, 0.5), (0, y + 2.1, 0.55, 0.5), (r * 0.7, y + 1.5, 0.5, 0.5)], "brass", k=0.03)
    return GP("kit_guard_hat", (0, y, 0), b, floating=True)


def golem_tools():
    """Вещи в правой руке: остриё вдоль −z от кулака (кость tool поднимает их в стойку). Лезвия смотрят вниз (−y) —
    когда вещь поднята, это «вперёд»."""
    cx, cy, _ = GOLEM_J["fist"]
    R = lambda z0, z1, r, role, dy=0.0: rod_z(z0, z1, cx, cy + dy, r, role)
    # топор: чуть изогнутое топорище, проушина, борода и расширяющееся лезвие
    axe = (R(-3.0, 3.6, 0.46, "haft", 0.05) + R(-7.2, -2.9, 0.44, "haft", 0.0) + R(-10.2, -7.1, 0.42, "haft", 0.08) + R(3.4, 4.4, 0.62, "haft", 0.05)
           + [gbox((cx - 0.75, cy - 1.0, -9.9), (cx + 0.75, cy + 1.35, -7.5), "steel"),
              gbox((cx - 0.55, cy + 1.3, -9.6), (cx + 0.55, cy + 2.1, -7.8), "steel"),
              gbox((cx - 0.46, cy - 1.9, -10.0), (cx + 0.46, cy - 0.95, -7.4), "steel"), gbox((cx - 0.38, cy - 2.7, -10.35), (cx + 0.38, cy - 1.85, -6.9), "steel"),
              gbox((cx - 0.3, cy - 3.5, -10.75), (cx + 0.3, cy - 2.65, -6.1), "steel"), gbox((cx - 0.24, cy - 4.2, -11.0), (cx + 0.24, cy - 3.45, -5.2), "steel"),
              gbox((cx - 0.13, cy - 4.75, -10.8), (cx + 0.13, cy - 4.15, -5.0), "steel_edge"), gbox((cx - 0.12, cy - 5.15, -10.2), (cx + 0.12, cy - 4.7, -5.6), "steel_edge"),
              gbox((cx - 0.12, cy - 5.4, -9.2), (cx + 0.12, cy - 5.1, -6.4), "steel_edge")]
           + R(-7.4, -7.0, 0.62, "leather") + R(-1.9, 1.9, 0.55, "leather", 0.05))
    # серп: рукоять с кольцом и полумесяц — звенья по дуге, к концу тоньше
    sickle = R(-2.4, 2.6, 0.5, "haft") + R(2.5, 3.2, 0.66, "brass") + R(-3.0, -2.3, 0.62, "brass")
    n = 19
    for i in range(n):
        a = math.radians(200 - 200 * i / (n - 1))
        rr = 3.9
        y, z = cy - 3.1 + rr * math.sin(a) * 1.0 + 1.2, -6.6 + rr * math.cos(a) * -1.0
        w = 0.9 * (1 - 0.6 * (i / (n - 1)) ** 1.8)
        sickle += [gbox((cx - 0.16 - 0.03 * (i % 5), y - w, z - w * 0.9), (cx + 0.16 + 0.03 * (i % 5), y + w, z + w * 0.9), "steel"),
                   gbox((cx - 0.04 - 0.03 * (i % 4), y - w * 0.7 - 0.28 * math.sin(a), z - w * 0.7 + 0.28 * math.cos(a)),
                        (cx + 0.04 + 0.03 * (i % 4), y + w * 0.7 - 0.28 * math.sin(a), z + w * 0.7 + 0.28 * math.cos(a)), "steel_edge")]
    # меч стража: короткий широкий клинок листом, гарда-дуга, шар
    sword = (R(-1.8, 2.2, 0.48, "leather") + gsph(cx, cy, 2.9, 0.85, "brass")
             + [gbox((cx - 0.45, cy - 2.0, -2.6), (cx + 0.45, cy + 2.0, -1.8), "brass"), gbox((cx - 0.4, cy - 2.7, -3.0), (cx + 0.4, cy - 1.9, -2.1), "brass"),
                gbox((cx - 0.4, cy + 1.9, -3.0), (cx + 0.4, cy + 2.7, -2.1), "brass")])
    for z0, z1, h in ((-4.6, -2.5, 1.05), (-7.0, -4.5, 1.2), (-9.4, -6.9, 1.35), (-10.9, -9.3, 1.1), (-11.9, -10.8, 0.72), (-12.6, -11.8, 0.32)):
        sword += [gbox((cx - 0.3, cy - h * 0.62, z0), (cx + 0.3, cy + h * 0.62, z1), "steel"),
                  gbox((cx - 0.14, cy - h, z0 + 0.02), (cx + 0.14, cy + h, z1 - 0.02), "steel_edge")]
    # посох пастуха: длинный, крюк петлёй и колокольчик под ней
    crook = R(-9.4, 6.4, 0.42, "haft") + R(6.3, 7.0, 0.55, "brass") + R(-1.8, 1.8, 0.55, "leather")
    for i in range(12):
        a = math.radians(-8 + 238 * i / 11)
        y, z = cy - 2.0 + 2.0 * math.cos(a), -9.6 - 2.1 * math.sin(a)
        crook += ball(cx, y, z, 0.46 - 0.012 * i, "haft")
    crook += loop_ring(cx, cy - 3.6, -8.0, 0.42, 0.42, 0.16, "brass", plane="yz", n=8)
    crook += [gbox((cx - 0.4, cy - 4.0, -8.0), (cx + 0.4, cy - 3.2, -7.4), "brass"), gbox((cx - 0.7, cy - 4.3, -7.45), (cx + 0.7, cy - 2.9, -6.6), "brass"),
              gbox((cx - 0.95, cy - 4.55, -6.65), (cx + 0.95, cy - 2.65, -6.2), "brass"), gbox((cx - 0.3, cy - 3.9, -6.3), (cx + 0.3, cy - 3.3, -5.8), "leather")]
    # колба алхимика: круглая, жидкость светится, горло вперёд — в поднятой руке стоит
    flask = (gsph(cx, cy, -3.0, 2.25, "glass_v") + R(-6.4, -4.7, 0.8, "glass_t") + R(-7.0, -6.3, 1.05, "glass_t") + R(-7.9, -6.9, 0.7, "cork")
             + R(-5.5, -5.1, 0.98, "brass"))
    # метла чистильщика: прутяная щётка у земли, когда древко стоит
    broom = R(-10.6, 2.8, 0.4, "haft") + R(-11.1, -10.5, 0.55, "leather") + R(1.8, 3.0, 0.75, "rope")
    for z0, z1, ry, rx in ((2.7, 3.7, 1.0, 0.85), (3.6, 4.7, 1.35, 1.0), (4.6, 5.7, 1.65, 1.1), (5.6, 6.8, 1.9, 1.2), (6.7, 7.6, 1.7, 1.05)):
        broom += [gbox((cx - rx, cy - ry * 0.62, z0), (cx + rx, cy + ry * 0.62, z1), "bristle"),
                  gbox((cx - rx * 0.62, cy - ry, z0 + 0.02), (cx + rx * 0.62, cy + ry, z1 - 0.02), "bristle")]
    broom += [gbox((cx - 1.12, cy - 1.45, 4.2), (cx + 1.12, cy + 1.45, 4.55), "rope")]
    kids = [GP(f"kit_{n}", GOLEM_J["fist"], b, floating=True) for n, b in
            (("lumberjack", axe), ("harvester", sickle), ("guard", sword), ("shepherd", crook), ("alchemist", flask), ("cleaner", broom))]
    return GP("tool", GOLEM_J["fist"], children=kids, floating=True)


def golem_shield():
    """Круглый щит стража на левом предплечье: деревянный диск, латунный обод и умбон."""
    cx, cy = 9.9, 8.6
    b = []
    for k, (r, x0, x1, role) in enumerate(((3.7, 0.0, 0.55, "brass"), (3.25, 0.1, 0.8, "shield_red"), (1.35, 0.4, 1.25, "brass"), (0.85, 0.6, 1.65, "brass"))):
        for a, (dy, dz) in enumerate(((1.0, 0.38), (0.38, 1.0), (0.88, 0.68), (0.68, 0.88))):
            b.append(gbox((cx + x0, cy - r * dy, -r * dz), (cx + x1 + 0.012 * a, cy + r * dy, r * dz), role))
    b += [gbox((cx - 0.5, cy - 0.7, -1.2), (cx + 0.1, cy + 0.7, 1.2), "leather")]
    return GP("kit_guard_shield", (8.2, 8.6, 0), b, rot=(0, -30, 0), floating=True)


def golem_straps(chest, back):
    """Лямки по телу: chest — станции (y, hx, hz) груди сверху вниз; полоса идёт от спины через плечо и вниз по груди."""
    X, w, out = 2.7, 0.55, []
    zs = [(y, -hz * math.sqrt(max(0.05, 1 - (X / hx) ** 2.6))) for y, hx, hz in chest]
    for (y0, z0), (y1, z1) in zip(zs, zs[1:]):
        for sx in (-X, X):
            out.append(gbox((sx - w, min(y0, y1) - 0.1, min(z0, z1) - 0.28), (sx + w, max(y0, y1) + 0.1, max(z0, z1) + 0.9), "leather"))
    y, z = zs[0]
    for sx in (-X, X):
        out += [gbox((sx - w, y - 0.25, z - 0.2), (sx + w, y + 0.42, back + 0.6), "leather"), gbox((sx - 0.75, zs[1][0] - 0.5, zs[1][1] - 0.5), (sx + 0.75, zs[1][0] + 0.4, zs[1][1]), "brass")]
    return out


def golem_back_kits(hz, chest):
    """Ноша на спине: корзина подборщика (кость cargo — свёртки в ней, когда есть груз) и короб носильщика; hz — спина тела."""
    z = hz + 2.5
    basket = (gloft([(7.0, 0, z, 2.6, 2.1), (9.6, 0, z + 0.1, 3.2, 2.5), (12.4, 0, z + 0.2, 3.65, 2.8), (14.6, 0, z + 0.3, 3.9, 3.0)], "basket", k=0.05)
              + gloft([(14.3, 0, z + 0.3, 4.2, 3.3), (15.1, 0, z + 0.3, 4.25, 3.35)], "basket_rim", k=0.03) + gloft([(10.0, 0, z + 0.1, 3.55, 2.8), (10.6, 0, z + 0.1, 3.6, 2.85)], "basket_rim", k=0.03)
              + gr3((-3.4, 14.95, z - 2.3), (3.4, 15.14, z + 2.9), "basket_in", st=0.01) + gr3((-2.7, 6.6, z - 2.2), (2.7, 7.2, z + 2.2), "basket_rim", st=0.03))
    cargo = GP("cargo", (0, 14.6, z), gsph(-1.5, 15.3, z - 0.4, 1.5, "sack") + gsph(1.4, 15.5, z + 0.7, 1.65, "sack_red") + gsph(0.5, 15.1, z - 1.0, 1.2, "sack_green")
               + [gbox((1.15, 17.0, z + 0.45), (1.65, 17.7, z + 0.95), "rope"), gbox((-1.75, 16.6, z - 0.65), (-1.25, 17.2, z - 0.15), "rope")], floating=True)
    straps = golem_straps(chest, hz)
    collector = GP("kit_collector", (0, 11, hz), basket + straps, children=[cargo], floating=True)
    z = hz + 2.4
    crate = [gbox((-3.6, 6.9, z - 1.9), (3.6, 12.9, z + 2.1), "crate")]
    for y in (6.7, 12.3):   # пояса короба и уголки — из брусьев со скруглением
        crate += gr3((-3.95, y, z - 2.25), (3.95, y + 0.85, z + 2.45), "crate_rim", st=0.04)
    for sx in (-3.4, 3.4):
        crate += [gbox((sx - 0.5, 6.95, z + 1.6), (sx + 0.5, 12.85, z + 2.55), "crate_rim")]
        crate += gr3((sx - 0.36, 5.6, z - 2.5), (sx + 0.36, 16.4, z - 1.8), "haft_y", st=0.03)
    crate += rod_x(-3.8, 3.8, 14.75, z + 0.1, 1.75, "roll") + rod_x(-4.05, -3.75, 14.75, z + 0.1, 1.2, "roll_in") + rod_x(3.75, 4.05, 14.75, z + 0.1, 1.2, "roll_in")
    for sx in (-2.0, 2.0):
        crate += rod_x(sx - 0.35, sx + 0.35, 14.75, z + 0.1, 1.9, "leather")
    crate += [gbox((-0.6, 9.3, z + 2.05), (0.6, 10.7, z + 2.5), "brass")]
    porter = GP("kit_porter", (0, 11, hz), crate + straps, floating=True)
    return [collector, porter]


def golem_belt_kits(hx, hz, y=8.4):
    """Пояс: у алхимика склянки в петлях, у чистильщика мешочек соли, у пастуха — овчина на плечах."""
    belt = gloft([(y, 0, 0, hx + 0.25, hz + 0.25), (y + 1.1, 0, 0, hx + 0.27, hz + 0.27)], "leather", k=0.03)
    vials = belt + gr3((-0.8, y - 0.05, -hz - 0.62), (0.8, y + 1.2, -hz - 0.1), "brass", st=0.03)
    for i, (x, role) in enumerate(((-3.2, "vial_g"), (-1.95, "vial_o"), (2.0, "vial_b"), (3.2, "vial_r"))):
        z = -hz * math.sqrt(max(0.1, 1 - (x / (hx + 0.6)) ** 2)) - 0.55
        vials += gr3((x - 0.46, y - 1.15, z - 0.46), (x + 0.46, y + 0.75, z + 0.46), role, st=0.03)
        vials += gr3((x - 0.28, y + 0.7, z - 0.28), (x + 0.28, y + 1.5, z + 0.28), "cork", st=0.02)
    pouch = belt + gsph(hx * 0.62, y - 0.9, -hz * 0.72 - 0.9, 1.75, "sack", ry=1.7)
    pouch += gr3((hx * 0.62 - 0.7, y + 0.55, -hz * 0.72 - 1.6), (hx * 0.62 + 0.7, y + 1.15, -hz * 0.72 - 0.2), "rope", st=0.03)
    pouch += gloft([(y + 1.1, hx * 0.62, -hz * 0.72 - 0.9, 0.62, 0.62), (y + 1.9, hx * 0.62, -hz * 0.72 - 0.9, 1.05, 1.05)], "sack", k=0.03)
    pouch += gr3((hx * 0.62 - 0.75, y + 1.75, -hz * 0.72 - 1.6), (hx * 0.62 + 0.75, y + 2.05, -hz * 0.72 - 0.2), "salt", st=0.03)
    return [GP("kit_alchemist_belt", (0, y, 0), vials, floating=True), GP("kit_cleaner_belt", (0, y, 0), pouch, floating=True)]


def golem_fleece(y, hx, hz):
    """Овчина пастуха: пышный воротник из завитков вокруг шеи."""
    b, n = [], 13
    for i in range(n):
        a = 2 * math.pi * i / n
        b += ball(hx * math.sin(a), y + 0.18 * math.sin(i * 2.4), hz * math.cos(a), 1.32 + 0.14 * math.sin(i * 3.1), "wool")
    return GP("kit_shepherd_fleece", (0, y, 0), b, floating=True)


def golem_rig(b, g):
    """Скелет голема. b — коробки частей: trunk, thigh, shin, upper, fore, head (правые — зеркалятся); g — готовые кости:
    neck_kids (глаза, рот, top), torso_kids (core, pack, sway, orbit), arm_kids; hat=(y, r) — куда садятся шляпы;
    belt=(hx, hz), back=hz спины, collar=(y, hx, hz)."""
    J = GOLEM_J
    shin = GP("shin_r", J["knee"], b["shin"])
    leg = GP("leg_r", J["hip"], b["thigh"], children=[shin])

    def arm(right):
        kids = [golem_tools()] if right else []
        fore = GP("forearm_r", J["elbow"], b["fore"], children=kids)
        return GP("arm_r", J["shoulder"], b["upper"] + g.get("shoulder", {}).get("r" if right else "l", []), children=[fore])
    arm_r = arm(True)
    arm_l = mirror_gp(arm(False), "arm_l")
    fx, fy, _ = J["fist"]
    arm_l.children[0].children += [golem_shield(), GP("held", (-fx, fy, -2.4))]
    y, r = g["hat"]
    head = GP("head", J["neck"], b["head"], children=g["face"] + [golem_hat_straw(y, r), golem_hat_cap(y, r), golem_crest(y, r)])
    neck = GP("neck", J["neck"], b.get("neck", []), children=[head, golem_fleece(*g["collar"])])
    torso = GP("torso", J["waist"], b["trunk"], children=[neck, arm_r, arm_l] + g["torso"] + golem_back_kits(g["back"], g["chest"]) + golem_belt_kits(*g["belt"]))
    return [GP("root", (0, 0, 0), children=[torso] + side(leg))]


def golem_top(boxes=(), children=(), at=(0, 24, 0)):
    return GP("top", at, boxes, children=children)


def golem_straw():
    """Соломенный: сноп, перехваченный верёвками, накидка и голова из мешковины, у запястий и щиколоток — раструбы соломы."""
    rag = lambda st, role="straw_r": gloft(st[:-1], role[:-2], k=0.05) * (len(st) > 2) + gloft(st[-2:], role, k=0.05)
    trunk = (rag([(9.3, 0, 0, 3.9, 3.3), (7.8, 0, 0, 4.6, 3.9), (5.6, 0, 0, 5.3, 4.5)])
             + gloft([(9.0, 0, 0, 3.95, 3.4), (10.6, 0, 0, 4.7, 4.0), (13.0, 0, 0, 5.15, 4.35), (15.4, 0, 0, 4.9, 4.05), (17.2, 0, 0, 3.4, 2.9)], "straw", k=0.05, sub=2)
             + gloft([(8.9, 0, 0, 4.2, 3.65), (9.45, 0, 0, 4.22, 3.67)], "rope", k=0.03) + gloft([(9.5, 0, 0, 4.18, 3.6), (10.0, 0, 0, 4.2, 3.62)], "rope", k=0.03)
             + gloft([(17.7, 0, 0, 3.3, 2.9), (16.4, 0, 0, 5.0, 4.2), (14.9, 0, 0, 5.75, 4.75)], "sack_cape", k=0.05) + gloft([(14.95, 0, 0, 5.8, 4.8), (13.6, 0, 0, 6.05, 5.0)], "sack_cape_r", k=0.05))
    sway = GP("sway", (2.2, 9.4, -3.7), gsph(2.2, 9.4, -3.7, 0.8, "rope") + gcord([(2.0, 9.2, -3.9), (1.6, 8.0, -4.4), (1.7, 6.6, -4.7)], 0.3, 0.26, "rope", step=0.4)
              + gcord([(2.5, 9.2, -3.9), (3.0, 8.2, -4.3), (2.9, 7.2, -4.5)], 0.3, 0.26, "rope", step=0.4, seed=2), floating=True)
    thigh = gloft([(7.8, -2.7, 0, 1.75, 1.8), (4.2, -2.7, 0, 1.7, 1.75)], "straw", k=0.05)
    shin = (gloft([(4.6, -2.7, 0, 1.7, 1.75), (3.0, -2.7, 0, 1.75, 1.8)], "straw", k=0.05)
            + gloft([(2.7, -2.7, 0, 1.95, 2.0), (3.3, -2.7, 0, 1.95, 2.0)], "rope", k=0.03)
            + rag([(4.5, -2.7, 0, 1.75, 1.8), (3.2, -2.7, 0, 2.35, 2.4)]) + gdome(-2.7, 0, -0.5, 2.25, 2.6, "sack_foot", rz=3.0))
    upper = (gsph(-6.6, 15.7, 0, 2.2, "sack", ry=2.0) + gloft([(15.6, -6.8, 0, 1.75, 1.8), (13.4, -7.1, 0, 1.75, 1.8), (11.4, -7.35, 0, 1.6, 1.65)], "sack", k=0.05)
             + rag([(12.4, -7.2, 0, 1.75, 1.8), (10.8, -7.4, 0, 2.15, 2.2)], "sack_cape_r"))
    fore = (gloft([(11.6, -7.4, 0, 1.45, 1.5), (9.6, -7.45, 0, 1.7, 1.75), (7.9, -7.55, 0, 1.55, 1.6)], "straw", k=0.05)
            + gloft([(7.55, -7.6, 0, 1.75, 1.8), (8.15, -7.6, 0, 1.75, 1.8)], "rope", k=0.03)
            + gloft([(7.6, -7.6, 0, 1.55, 1.65), (6.4, -7.6, 0, 1.95, 2.1), (5.2, -7.6, 0, 1.75, 1.95)], "straw", k=0.05)
            + rag([(5.6, -7.6, 0, 1.7, 1.9), (4.3, -7.6, 0, 2.1, 2.3)]))
    head = (gsph(0, 21.0, -0.2, 3.75, "sack_head", ry=3.6) + rag([(18.7, 0, 0, 2.7, 2.6), (17.5, 0, 0, 3.6, 3.4)])
            + gloft([(18.3, 0, -0.05, 2.75, 2.7), (18.9, 0, -0.05, 2.75, 2.7)], "rope", k=0.03)
            )
    tuft = []
    for i, (dx, dz, h) in enumerate(((-2.2, -0.3, 2.6), (-1.0, 0.9, 3.4), (0.2, -0.6, 3.8), (1.3, 0.7, 3.2), (2.4, -0.1, 2.3))):
        tuft += gcord([(dx * 0.25, 23.9, dz * 0.4), (dx * 0.6, 24.4 + h * 0.5, dz * 0.8), (dx * 1.15, 24.2 + h, dz * 1.4)], 0.5, 0.24, "straw", step=0.42, seed=i)
    top = golem_top(tuft + gloft([(24.1, 0, 0, 0.85, 0.85), (24.7, 0, 0, 0.85, 0.85)], "rope", k=0.03))
    face = golem_eyes(21.2, -3.72, brow=1.5) + [mouth_kit((0, 19.35, -3.5), 2.0, smile=0.22, h=0.26), top]
    core = golem_gem((0, 12.2, -4.75), 1.35, rim=True, rim_role="rope", rt=0.6)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, GP("pack", (0, 13, 4)), GP("orbit", (0, 16, 0))], "chest": ((16.9, 5.0, 4.2), (15.2, 5.8, 4.8), (13.8, 6.1, 5.0), (12.0, 5.2, 4.4), (10.2, 4.7, 4.0)), "hat": (23.1, 3.0), "belt": (4.3, 3.7), "back": 4.6,
                         "collar": (17.8, 4.0, 3.3)})


def golem_clay():
    """Глиняный: пузатый горшок с венчиком, расписной поясок глазури, руки из колбасок с шарами суставов, рукавицы,
    голова — кувшинчик с крышкой-шишечкой."""
    trunk = (gloft([(5.6, 0, 0, 3.1, 2.8), (6.6, 0, 0, 4.3, 3.7), (8.4, 0, 0, 5.3, 4.6), (10.8, 0, 0, 5.75, 5.0), (13.2, 0, 0, 5.45, 4.7), (15.2, 0, 0, 4.4, 3.8),
                     (16.4, 0, 0, 3.4, 3.0)], "clay", k=0.05, sub=2)
             + gloft([(16.2, 0, 0, 3.3, 3.0), (17.0, 0, 0, 4.0, 3.6)], "clay", k=0.03) + ring_xz(16.7, 17.6, 2.9, 2.5, 0.45, "clay_hi")
             + gloft([(5.2, 0, 0, 3.3, 3.0), (5.9, 0, 0, 3.4, 3.1)], "clay_dark", k=0.03))
    thigh = gloft([(7.6, -2.7, 0, 1.55, 1.6), (4.6, -2.7, 0, 1.45, 1.5)], "clay_dark", k=0.05)
    shin = gsph(-2.7, 4.3, 0, 1.6, "clay") + gloft([(4.2, -2.7, 0, 1.4, 1.45), (1.8, -2.7, 0, 1.7, 1.75)], "clay", k=0.05) + gdome(-2.7, 0, -0.5, 2.35, 2.6, "clay", rz=2.95)
    upper = (gsph(-6.4, 15.4, 0, 2.15, "clay_hi") + gloft([(14.8, -6.8, 0, 1.35, 1.4), (11.8, -7.3, 0, 1.3, 1.35)], "clay_dark", k=0.05))
    fore = (gsph(-7.4, 11.3, 0, 1.6, "clay") + gloft([(11.2, -7.4, 0, 1.4, 1.45), (9.2, -7.5, 0, 1.85, 1.95), (7.8, -7.6, 0, 1.75, 1.85)], "clay", k=0.05, sub=2)
            + gloft([(7.5, -7.6, 0, 2.05, 2.15), (8.3, -7.6, 0, 2.05, 2.15)], "glaze", k=0.03)
            + gsph(-7.6, 6.1, 0, 2.05, "clay", ry=1.95) + gsph(-6.1, 6.7, -1.3, 0.85, "clay_hi"))                          # рукавица и большой палец
    head = (gsph(0, 20.9, 0, 3.85, "clay", ry=3.4) + gloft([(17.5, 0, 0, 2.5, 2.4), (18.4, 0, 0, 2.7, 2.6)], "clay_dark", k=0.03)
            + gloft([(23.3, 0, 0, 2.9, 2.9), (24.0, 0, 0, 2.95, 2.95)], "glaze", k=0.03) + gsph(-3.85, 20.6, 0.2, 0.9, "clay_hi") + gsph(3.85, 20.6, 0.2, 0.9, "clay_hi"))
    top = golem_top(gloft([(23.9, 0, 0, 2.4, 2.4), (24.6, 0, 0, 1.6, 1.6)], "clay", k=0.03) + gsph(0, 25.3, 0, 1.05, "glaze"))
    face = golem_eyes(21.0, -3.72, brow=1.4) + [mouth_kit((0, 19.2, -3.55), 1.8, smile=0.2, h=0.24), top]
    core = golem_gem((0, 11.6, -4.95), 1.5, rim=True, rim_role="clay_hi", rt=0.62)
    sway = GP("sway", (-3.6, 9.0, -3.7), gcord([(-3.4, 9.6, -3.9), (-3.6, 8.4, -4.4), (-3.6, 7.2, -4.6)], 0.22, 0.2, "rope", step=0.34) + gsph(-3.6, 6.6, -4.65, 0.62, "glaze"), floating=True)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, GP("pack", (0, 13, 4)), GP("orbit", (0, 16, 0))], "chest": ((16.3, 4.0, 3.6), (14.6, 5.0, 4.3), (12.6, 5.6, 4.9), (10.6, 5.8, 5.0), (8.8, 5.4, 4.7)), "hat": (22.9, 3.15), "belt": (5.0, 4.3), "back": 4.7,
                         "collar": (17.4, 4.1, 3.5)})


def golem_wood():
    """Деревянный: пень с корнями-стопами, плечи — спилы с кольцами, на плече грибы, на макушке росток с листьями."""
    trunk = (gloft([(5.4, 0, 0, 4.9, 4.2), (7.0, 0, 0, 4.4, 3.8), (9.5, 0, 0, 4.45, 3.85), (12.5, 0, 0, 4.9, 4.2), (15.4, 0, 0, 5.2, 4.4), (17.0, 0, 0, 4.8, 4.1)], "bark", k=0.06, sub=2)
             + gr3((-4.35, 16.8, -3.7), (4.35, 17.25, 3.7), "cut", st=0.03)
             + gsph(-3.0, 9.2, -3.2, 1.05, "bark") + gsph(3.4, 13.9, -3.1, 0.85, "bark"))
    # корень-ремень наискось и мох по кромке спила
    trunk += gcord([(-4.6, 16.4, -2.2), (-3.2, 14.6, -4.1), (-2.9, 12.0, -4.5), (-3.7, 9.6, -4.0), (-4.4, 7.4, -2.6)], 0.5, 0.41, "root_w", step=0.8)
    trunk += [b for i, (x, z) in enumerate(((-3.6, -2.9), (-1.2, -3.7), (2.2, -3.5), (4.3, -1.7), (4.4, 1.6), (1.4, 3.7), (-2.6, 3.3)))
              for b in gell(x, 17.0, z, 0.94, 0.5, 0.86 + 0.08 * math.sin(i * 2.1), "moss_w")]
    mush = []
    for i, (x, y, z, r) in enumerate(((-7.6, 17.0, -1.0, 1.25), (-6.1, 17.5, 0.9, 0.95), (-8.5, 16.7, 0.8, 0.75))):
        mush += gr3((x - r * 0.34, y - 0.3, z - r * 0.34), (x + r * 0.34, y + r * 0.7, z + r * 0.34), "stem", st=0.02)
        mush += gdome(x, y + r * 0.6, z, r, r * 0.75, "shroom")
    thigh = gloft([(7.6, -2.7, 0, 1.65, 1.7), (4.4, -2.7, 0, 1.5, 1.55)], "bark", k=0.05)
    shin = gloft([(4.6, -2.7, 0, 1.55, 1.6), (2.4, -2.7, 0, 1.75, 1.8), (1.2, -2.7, 0, 2.15, 2.2)], "bark", k=0.05) + gdome(-2.7, 0, -0.2, 2.2, 1.9, "bark", rz=2.5)
    for k, (dx, dz) in enumerate(((-1.5, -1.9), (0.1, -2.6), (1.5, -1.7), (-1.5, 1.5))):
        shin += gcord([(-2.7 + dx * 0.5, 1.5, dz * 0.5), (-2.7 + dx, 0.75, dz), (-2.7 + dx * 1.45, 0.45, dz * 1.4)], 0.66, 0.44, "root_w", step=0.95, seed=k)
    upper = (rod_x(-9.0, -4.9, 15.6, 0, 2.25, "bark") + rod_x(-9.25, -8.9, 15.6, 0, 1.95, "cut")
             + gloft([(14.6, -6.9, 0, 1.4, 1.45), (12.6, -7.1, 0.1, 1.25, 1.3), (11.2, -7.35, 0, 1.3, 1.35)], "bark", k=0.05))
    fore = (gsph(-7.4, 11.3, 0, 1.5, "bark") + gloft([(11.0, -7.4, 0, 1.4, 1.45), (9.0, -7.5, 0, 1.95, 2.0), (7.4, -7.6, 0, 2.1, 2.15)], "bark", k=0.05, sub=2)
            + gcord([(-9.2, 9.6, 0.4), (-10.1, 10.4, 0.6), (-10.4, 11.3, 0.4)], 0.42, 0.26, "root_w", step=0.4)
            + gloft([(7.5, -7.6, 0, 1.75, 1.8), (5.0, -7.6, 0, 1.85, 1.95)], "bark_in", k=0.05))
    for k, (x, z) in enumerate(((-8.7, -1.2), (-7.4, -1.75), (-6.3, -1.0), (-6.4, 1.0))):
        fore += gcord([(x * 0.5 - 3.8, 6.3, z * 0.7), (x, 5.2, z), (x + (0.2 if x < -7 else -0.2), 4.2, z * 0.75)], 0.7, 0.5, "root_w", step=0.9, seed=k + 3)
    head = (gloft([(17.6, 0, -0.2, 3.1, 2.9), (18.6, 0, -0.2, 3.5, 3.3), (21.0, 0, -0.2, 3.6, 3.4), (23.4, 0, -0.2, 3.45, 3.25)], "bark_f", k=0.06, sub=2)
            + gr3((-3.15, 23.2, -3.15), (3.15, 23.65, 2.75), "cut", st=0.03)
            + gsph(0, 19.95, -3.5, 0.6, "bark") + gcord([(-3.4, 22.0, 0.3), (-4.5, 22.7, 0.5), (-5.0, 23.8, 0.3)], 0.45, 0.28, "root_w", step=0.4))
    leaf = lambda x, y, z, sx: [gbox((x - 0.75, y, z - 0.6), (x + 0.75, y + 0.2, z + 0.6), "leaf"), gbox((x - 0.45 + sx * 0.8, y + 0.06, z - 0.42), (x + 0.45 + sx * 0.8, y + 0.26, z + 0.42), "leaf"),
                                gbox((x - 0.45 - sx * 0.7, y - 0.07, z - 0.4), (x + 0.45 - sx * 0.7, y + 0.13, z + 0.4), "leaf")]
    top = golem_top(gcord([(0.4, 23.5, 0.2), (0.7, 25.0, 0.3), (0.3, 26.6, 0.1)], 0.36, 0.22, "sprout", step=0.4) + leaf(-1.0, 26.5, 0.1, -1) + leaf(1.7, 25.7, 0.4, 1) + leaf(0.3, 27.1, -0.4, 1))
    face = golem_eyes(21.4, -3.6, w=1.45, h=1.7, brow=1.7) + [mouth_kit((0, 18.95, -3.45), 1.9, smile=0.22, h=0.28), top]
    core = golem_gem((0, 12.6, -4.2), 1.4, rim=True, rim_role="root_w", ry=1.75, rt=0.75)
    sway = GP("sway", (3.6, 16.8, -3.0), gcord([(3.6, 16.8, -3.2), (4.0, 15.2, -3.9), (3.8, 13.4, -4.1), (4.1, 11.8, -4.0)], 0.2, 0.16, "sprout", step=0.4)
              + [b for i, y in enumerate((15.4, 13.9, 12.4)) for b in leaf(3.9 + 0.3 * (-1) ** i, y, -4.2, (-1) ** i)], floating=True)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, GP("pack", (0, 13, 4)), GP("orbit", (0, 16, 0))], "shoulder": {"r": mush}, "chest": ((17.1, 5.0, 4.3), (15.4, 5.3, 4.5), (12.6, 5.0, 4.3), (9.6, 4.6, 4.0)), "hat": (23.0, 2.95), "belt": (4.3, 3.7),
                         "back": 4.4, "collar": (17.7, 4.2, 3.6)})


def golem_stone():
    """Каменный: окатанные валуны — грудь-глыба, живот, плечи под мхом, тяжёлые кулаки, лоб-козырёк; у плеч парят камешки."""
    blob = gell
    trunk = (blob(0, 13.2, 0, 6.2, 4.5, 4.9, "stone") + blob(0, 8.0, 0.1, 4.4, 2.8, 3.8, "stone_b") + blob(-3.6, 10.4, -2.6, 2.0, 1.5, 1.6, "stone_c")
             + blob(3.9, 9.9, -2.0, 1.9, 1.6, 1.7, "stone_b") + blob(2.6, 15.9, 2.4, 2.4, 1.9, 2.2, "stone_c"))
    thigh = blob(-2.7, 5.9, 0, 1.85, 2.0, 1.9, "stone_b")
    shin = blob(-2.7, 3.7, 0, 1.75, 1.6, 1.85, "stone_c") + gdome(-2.7, 0, -0.35, 2.6, 3.0, "stone", rz=3.1)
    upper = blob(-6.9, 15.9, 0, 2.9, 2.5, 3.0, "stone_m") + blob(-7.3, 12.5, 0, 1.6, 1.7, 1.7, "stone_b")
    fore = (blob(-7.5, 9.6, 0, 2.2, 2.3, 2.3, "stone_c") + blob(-7.7, 6.1, -0.1, 2.5, 2.3, 2.6, "stone") + blob(-5.9, 6.6, -1.7, 0.95, 1.05, 0.95, "stone_b"))
    head = (blob(0, 20.6, 0, 3.75, 3.3, 3.5, "stone") + blob(0, 23.0, -1.1, 3.35, 1.05, 2.7, "stone_c") + blob(0, 18.4, -0.9, 2.5, 1.3, 2.5, "stone_b"))
    peb = GP("orbit", (0, 17.5, 0), [q for i in range(5) for q in blob(8.7 * math.cos(i * 1.2566 + 0.4), 18.2 + 0.8 * math.sin(i * 2.2), 6.6 * math.sin(i * 1.2566 + 0.4),
                                                                      0.62 + 0.16 * math.sin(i * 1.7), 0.52, 0.6, "stone_c")], floating=True)
    top = golem_top(blob(0.5, 24.3, 0.7, 1.9, 0.75, 1.7, "moss_s") + blob(-1.4, 24.1, 0.2, 1.1, 0.55, 1.0, "moss_s") + gcord([(0.9, 24.7, 0.6), (1.2, 25.7, 0.5), (1.0, 26.6, 0.3)], 0.17, 0.13, "sprout", step=0.3)
                    + gsph(1.0, 26.9, 0.3, 0.52, "flower"))
    face = golem_eyes(20.9, -3.42, w=1.5, h=1.6, brow=1.9, tilt=-2) + [mouth_kit((0, 18.6, -3.42), 2.0, smile=0.1, h=0.26), top]
    core = golem_gem((0, 13.0, -4.8), 1.55, rim=True, rim_role="stone_rim", ry=1.75, rt=0.8)
    sway = GP("sway", (-4.4, 15.8, -3.4), [q for i, (dx, dy) in enumerate(((0, 0), (0.7, -1.0), (0.4, -2.1))) for q in blob(-4.2 + dx, 15.4 + dy, -4.0 - 0.1 * i, 0.95 - 0.17 * i, 0.75, 0.6, "moss_s")], floating=True)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, GP("pack", (0, 13, 4)), peb], "chest": ((17.0, 4.6, 3.7), (15.4, 5.7, 4.5), (13.2, 6.3, 4.95), (10.6, 5.4, 4.3), (8.8, 4.4, 3.8)), "hat": (22.9, 3.2), "belt": (4.5, 3.9), "back": 4.8, "collar": (18.0, 4.4, 3.8)})


def golem_iron():
    """Железный: паровой котёл — бочка-грудь на латунных обручах, труба с дымом и вентиль за спиной, поршни рук, краги,
    голова-котелок с козырьком и нижней челюстью."""
    trunk = (gloft([(5.9, 0, 0, 3.4, 3.0), (7.2, 0, 0, 4.4, 3.8), (8.6, 0, 0, 5.0, 4.3), (11.2, 0, 0, 5.35, 4.6), (13.8, 0, 0, 5.3, 4.55), (15.6, 0, 0, 4.6, 3.95), (16.9, 0, 0, 3.2, 2.9)],
                    "iron", k=0.05, sub=2)
             + gloft([(8.2, 0, 0, 5.2, 4.5), (9.1, 0, 0, 5.3, 4.6)], "brass", k=0.03) + gloft([(14.9, 0, 0, 5.2, 4.45), (15.6, 0, 0, 5.05, 4.3)], "brass", k=0.03)
             + gloft([(16.6, 0, 0, 3.4, 3.1), (17.5, 0, 0, 3.3, 3.0)], "brass", k=0.03))
    pack = GP("pack", (2.0, 14, 4.4), gloft([(9.6, 0, 4.6, 2.7, 1.5), (12.0, 0, 4.9, 2.9, 1.7), (14.4, 0, 4.7, 2.6, 1.4)], "iron_dark", k=0.05, sub=2)
              + gloft([(13.8, 1.7, 5.2, 0.9, 0.9), (19.4, 1.7, 5.2, 0.85, 0.85)], "copper", k=0.03) + gloft([(19.3, 1.7, 5.2, 1.0, 1.0), (20.3, 1.7, 5.2, 1.3, 1.3)], "copper", k=0.03)
              + [gbox((0.95, 20.18, 4.45), (2.45, 20.34, 5.95), "soot")]
              + gcord([(-1.6, 14.0, 5.2), (-1.9, 16.4, 5.4), (-3.4, 16.9, 4.0), (-3.7, 15.9, 2.8)], 0.55, 0.55, "copper", step=0.45)
              + loop_ring(0, 11.9, 6.75, 1.15, 1.15, 0.36, "valve", n=12) + gr3((-0.35, 11.55, 6.1), (0.35, 12.25, 6.95), "brass", st=0.02))
    thigh = gloft([(7.4, -2.7, 0, 1.15, 1.2), (4.4, -2.7, 0, 1.1, 1.15)], "copper", k=0.05) + gsph(-2.7, 7.0, 0, 1.75, "iron_dark")
    shin = (gsph(-2.7, 4.3, 0, 1.55, "brass") + gloft([(4.0, -2.7, 0, 1.6, 1.65), (2.2, -2.7, 0, 2.0, 2.05)], "iron", k=0.05)
            + gdome(-2.7, 0, -0.6, 2.45, 2.75, "iron", rz=3.2) + gdome(-2.7, 0.004, -2.0, 2.2, 2.0, "brass", rz=2.1))
    upper = (gsph(-6.6, 15.6, 0, 2.6, "iron", ry=2.35) + gloft([(13.6, -6.9, 0, 2.55, 2.6), (14.3, -6.8, 0, 2.6, 2.65)], "brass", k=0.03)
             + gloft([(14.2, -6.9, 0, 1.1, 1.15), (11.4, -7.35, 0, 1.05, 1.1)], "copper", k=0.05))
    fore = (gsph(-7.4, 11.3, 0, 1.55, "brass") + gloft([(10.9, -7.4, 0, 1.75, 1.8), (9.2, -7.5, 0, 2.2, 2.3), (7.7, -7.6, 0, 2.3, 2.4)], "iron", k=0.05, sub=2)
            + gloft([(7.3, -7.6, 0, 2.5, 2.6), (8.1, -7.6, 0, 2.5, 2.6)], "brass", k=0.03)
            + gr3((-9.35, 4.3, -1.95), (-5.85, 7.4, 1.95), "iron_dark", st=0.05) + gr3((-9.5, 4.9, -2.2), (-5.7, 6.4, -0.6), "iron", st=0.04)
            + gsph(-6.0, 6.7, -1.75, 0.8, "iron"))
    head = (gloft([(17.6, 0, 0, 2.6, 2.5), (18.4, 0, 0, 3.3, 3.2), (20.4, 0, 0, 3.65, 3.5), (22.4, 0, 0, 3.6, 3.45)], "iron", k=0.05, sub=2)
            + gdome(0, 22.2, 0, 3.6, 2.36, "iron", rz=3.45) + gloft([(22.1, 0, 0, 3.8, 3.65), (22.8, 0, 0, 3.78, 3.63)], "brass", k=0.03)
            + loft_z([(-3.2, 22.6, 2.6, 0.32), (-4.4, 22.3, 2.1, 0.28)], "brass", k=0.03)
            + gr3((-2.35, 17.7, -3.85), (2.35, 19.1, -2.6), "iron_dark", st=0.04)
            + rod_x(-4.35, -3.4, 20.4, 0, 1.05, "brass") + rod_x(3.4, 4.35, 20.4, 0, 1.05, "brass"))
    top = golem_top(gloft([(24.3, 0, 0, 0.8, 0.8), (25.0, 0, 0, 0.55, 0.55)], "brass", k=0.03) + gcord([(0, 25.0, 0), (0.1, 26.2, 0.1), (0, 27.2, 0)], 0.2, 0.17, "copper", step=0.36)
                    + gsph(0, 27.6, 0, 0.75, "gem"))
    face = golem_eyes(20.8, -3.55, brow=1.7, tilt=-3) + [mouth_kit((0, 18.4, -3.85), 2.2, smile=0.12, h=0.26), top]
    core = golem_gem((0, 11.9, -4.6), 1.7, rim=True, rim_role="brass", rt=0.72)
    sway = GP("sway", (3.5, 9.0, -4.0), loop_ring(3.4, 7.7, -4.5, 0.62, 0.45, 0.24, "brass", n=8) + gr3((3.15, 6.0, -4.75), (3.65, 7.2, -4.25), "brass", st=0.02)
              + gr3((2.8, 5.7, -4.9), (4.0, 6.2, -4.1), "brass", st=0.02), floating=True)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, pack, GP("orbit", (0, 16, 0))], "chest": ((16.4, 4.4, 3.8), (15.0, 5.3, 4.5), (12.6, 5.4, 4.6), (10.4, 5.4, 4.6), (8.8, 5.3, 4.6)), "hat": (22.95, 3.3), "belt": (4.9, 4.2), "back": 4.6, "collar": (17.7, 4.2, 3.6)})


def golem_starsilver():
    """Звёздное серебро: стройный лунный доспех — каплевидная грудь, юбка-лепестки, предплечья-раструбы, за головой
    полумесяц, уши-серпы; вокруг плеч кружат звёздочки."""
    trunk = (gloft([(7.0, 0, 0, 2.6, 2.3), (8.6, 0, 0, 2.7, 2.4), (10.4, 0, -0.1, 3.7, 3.1), (12.8, 0, -0.2, 4.7, 3.9), (14.8, 0, -0.1, 4.75, 3.8), (16.4, 0, 0, 3.6, 3.0), (17.4, 0, 0, 2.2, 2.0)],
                    "silver", k=0.05, sub=2)
             + gloft([(8.7, 0, 0, 3.0, 2.65), (9.4, 0, 0, 3.05, 2.7)], "gold", k=0.03)
             + ring_xz(16.6, 17.5, 2.2, 1.9, 0.45, "gold"))
    for i in range(7):   # лепестки юбки, каждый — сужающаяся чешуя
        a = 2 * math.pi * (i + 0.5) / 7
        x, z = 3.4 * math.sin(a), 3.0 * math.cos(a)
        for j, (y0, y1, w, k) in enumerate(((7.4, 9.0, 1.25, 0.95), (6.0, 7.5, 1.15, 1.1), (5.0, 6.1, 0.72, 1.2))):
            trunk += [gbox((x * k - w, y0 + 0.011 * i, z * k - w * 0.66), (x * k + w, y1, z * k + w * 0.66), "night" if i % 2 else "silver"), gbox((x * k - w * 0.66, y0 + 0.02 + 0.011 * i, z * k - w), (x * k + w * 0.66, y1 - 0.02, z * k + w), "night" if i % 2 else "silver")]
    thigh = gloft([(7.6, -2.7, 0, 1.35, 1.4), (4.5, -2.7, 0, 1.15, 1.2)], "night", k=0.05)
    shin = (gsph(-2.7, 4.3, -0.3, 1.35, "gold") + gloft([(4.4, -2.7, 0, 1.25, 1.3), (2.6, -2.7, 0, 1.55, 1.6), (1.4, -2.7, -0.1, 1.75, 1.85)], "silver", k=0.05)
            + gdome(-2.7, 0, -0.8, 1.95, 2.0, "silver", rz=3.1))
    upper = (gsph(-6.1, 15.6, 0, 2.05, "silver", ry=1.9) + gloft([(15.3, -6.7, 0, 2.6, 2.4), (16.0, -6.5, 0, 2.2, 2.1)], "silver", k=0.03)
             + gloft([(14.95, -6.8, 0, 2.7, 2.5), (15.35, -6.75, 0, 2.7, 2.5)], "gold", k=0.03) + gloft([(14.8, -6.8, 0, 1.15, 1.2), (11.4, -7.35, 0, 1.0, 1.05)], "night", k=0.05))
    fore = (gsph(-7.4, 11.3, 0, 1.25, "gold") + gloft([(11.1, -7.4, 0, 1.2, 1.25), (9.4, -7.5, 0, 1.55, 1.6), (7.6, -7.6, 0, 2.05, 2.15)], "silver", k=0.05, sub=2)
            + gloft([(7.2, -7.6, 0, 2.2, 2.3), (7.75, -7.6, 0, 2.2, 2.3)], "gold", k=0.03) + gr3((-8.9, 4.7, -1.55), (-6.3, 7.4, 1.55), "night", st=0.04)
            + gr3((-9.0, 5.2, -1.75), (-6.2, 6.5, -0.4), "silver", st=0.03) + gsph(-6.3, 6.6, -1.3, 0.6, "silver"))
    head = (gsph(0, 20.9, -0.1, 3.35, "silver", ry=3.45) + gloft([(17.4, 0, 0, 1.6, 1.55), (18.4, 0, 0, 1.7, 1.65)], "night", k=0.03)
            + loft_z([(-2.2, 23.9, 0.3, 0.35), (-0.4, 24.5, 0.42, 0.42), (1.6, 24.1, 0.36, 0.42), (3.0, 22.7, 0.26, 0.5)], "gold", k=0.03))
    for sx in (-1, 1):   # пластины-уши
        head += rod_x(sx * 3.1, sx * 3.6, 20.7, 0.2, 1.1, "gold") + rod_x(sx * 3.5, sx * 3.85, 20.7, 0.2, 0.62, "silver")
        head += [gbox((sx * 3.42 - 0.2, 21.0 + 0.75 * i, 0.5 + 0.55 * i), (sx * 3.42 + 0.2, 22.0 + 0.8 * i, 1.7 + 0.42 * i), "silver") for i in range(4)]
    # полумесяц за головой — нимб на спине (pack): рога вверх
    moon = []
    for i in range(33):
        a = math.radians(-243 + 306 * i / 32)
        t = 1 - abs(i - 16) / 16.5
        rr, w = 5.9 - 0.4 * t, 0.24 + 0.86 * t
        moon.append(gbox((rr * math.cos(a) - w, 20.6 + rr * math.sin(a) - w + 0.017 * (i % 4), 3.7 - 0.009 * i), (rr * math.cos(a) + w, 20.6 + rr * math.sin(a) + w + 0.017 * (i % 4), 4.3 + 0.009 * i), "moon"))
    pack = GP("pack", (0, 16, 3.4), moon + gr3((-0.8, 12.4, 3.2), (0.8, 14.6, 4.4), "gold", st=0.03), floating=True)
    # искра — гранёная капля ромбом (крестик из брусков читался «плюсом»)
    star = lambda x, y, z, s: [gbox((x - s * w, y - s * h, z - s * w), (x + s * w, y + s * h, z + s * w), "star") for w, h in ((0.16, 1.5), (0.36, 1.05), (0.54, 0.62), (0.7, 0.24))]
    orb = GP("orbit", (0, 13.5, 0), [q for i in range(4) for q in star(8.2 * math.cos(i * 1.571), 13.6 + 1.5 * math.sin(i * 2.1), 7.4 * math.sin(i * 1.571), 0.42)], floating=True)
    top = golem_top(gsph(0, 25.3, -0.2, 0.62, "gem"))
    face = golem_eyes(20.9, -3.36, x=1.4, w=1.45, h=1.8, brow=1.3, tilt=-8) + [mouth_kit((0, 19.0, -3.12), 1.4, smile=0.16, h=0.2), top]
    core = golem_gem((0, 13.0, -4.05), 1.15, rim=True, rim_role="gold", ry=1.6, rt=0.45)
    sway = GP("sway", (0, 8.8, 2.6), gloft([(9.0, 0, 3.2, 2.2, 0.35), (6.4, 0, 3.9, 2.6, 0.35), (3.4, 0, 4.6, 2.9, 0.32), (1.8, 0, 4.9, 2.2, 0.3)], "veil", k=0.02), floating=True)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, pack, orb], "chest": ((16.2, 3.9, 3.2), (14.6, 4.85, 3.9), (12.6, 4.8, 3.95), (10.8, 3.9, 3.25), (9.4, 3.3, 2.7)), "hat": (22.9, 2.85), "belt": (2.95, 2.6), "back": 4.1, "collar": (17.2, 3.3, 2.8)})


def golem_ether():
    """Эфирная сталь: рыцарь из синей стали — кираса с килем, трёхъярусные наплечники, капюшон-шлем, из спины и плеч
    растут кристаллы, вокруг кружат осколки."""
    trunk = (gloft([(6.2, 0, 0, 3.9, 3.4), (7.8, 0, 0, 4.0, 3.5), (9.6, 0, 0, 4.2, 3.6), (12.0, 0, -0.1, 5.1, 4.2), (14.4, 0, -0.1, 5.6, 4.45), (16.0, 0, 0, 5.0, 4.0), (17.2, 0, 0, 3.4, 3.0)],
                    "ether", k=0.05, sub=2)
             + gloft([(8.3, 0, 0, 4.35, 3.8), (9.3, 0, 0, 4.4, 3.85)], "ether_dark", k=0.03) + ring_xz(16.7, 17.8, 3.0, 2.6, 0.55, "ether_hi")
             + loft_z([(-4.9, 9.2, 0.5, 0.9), (-5.0, 10.0, 0.6, 0.9)], "ether_hi", k=0.03))
    for sx in (-1, 1):   # набедренники: по две пластины внахлёст
        trunk += gr3((sx * 3.2 - 1.75, 5.6, -4.05), (sx * 3.2 + 1.75, 8.6, -2.6), "ether_hi", st=0.05) + gr3((sx * 3.3 - 1.5, 4.4, -3.8), (sx * 3.3 + 1.5, 6.0, -2.4), "ether", st=0.04)
    pack = GP("pack", (0, 14, 4), gsph(0, 13.6, 4.2, 2.2, "ether_dark", ry=1.8) + gsph(-2.3, 14.4, 3.9, 1.2, "ether_dark") + gsph(2.3, 14.4, 3.9, 1.2, "ether_dark"),
              children=[gshard("shard_a", (0, 14.0, 4.8), 7.0, 1.15, (-26, 0, 0)), gshard("shard_b", (-2.2, 14.2, 4.5), 5.4, 0.9, (-24, 0, -24)), gshard("shard_c", (2.2, 14.2, 4.5), 5.0, 0.9, (-24, 0, 24)),
                        gshard("shard_d", (-1.2, 12.6, 5.0), 3.6, 0.75, (-58, 0, -18)), gshard("shard_e", (1.3, 12.8, 5.0), 3.9, 0.75, (-54, 0, 20))])
    thigh = gloft([(7.6, -2.7, 0, 1.6, 1.65), (4.5, -2.7, 0, 1.45, 1.5)], "ether_dark", k=0.05)
    shin = (gsph(-2.7, 4.5, -0.7, 1.5, "ether_hi") + gloft([(4.4, -2.7, 0, 1.65, 1.7), (2.8, -2.7, 0, 1.95, 2.05), (1.6, -2.7, 0, 2.05, 2.2)], "ether", k=0.05)
            + gdome(-2.7, 0, -0.7, 2.25, 2.4, "ether", rz=3.25) + gr3((-4.65, 1.5, -1.9), (-0.75, 2.1, 1.7), "ether_hi", st=0.03))
    upper = (gsph(-6.9, 16.1, 0, 2.95, "ether", ry=2.3) + gloft([(14.2, -7.3, 0, 3.2, 3.15), (15.2, -7.2, 0, 3.15, 3.1)], "ether_hi", k=0.03)
             + gloft([(13.0, -7.3, 0, 2.75, 2.75), (14.2, -7.3, 0, 2.95, 2.95)], "ether", k=0.03)
             + gloft([(13.6, -7.1, 0, 1.4, 1.45), (11.4, -7.35, 0, 1.3, 1.35)], "ether_dark", k=0.05))
    fore = (gsph(-7.4, 11.3, 0, 1.6, "ether_hi") + gloft([(11.0, -7.4, 0, 1.7, 1.75), (9.2, -7.5, 0, 2.1, 2.2), (7.6, -7.6, 0, 2.4, 2.5)], "ether", k=0.05, sub=2)
            + gloft([(7.2, -7.6, 0, 2.55, 2.65), (7.9, -7.6, 0, 2.55, 2.65)], "ether_hi", k=0.03)
            + gr3((-9.3, 4.4, -1.9), (-5.9, 7.4, 1.9), "ether_dark", st=0.05) + gr3((-9.45, 5.0, -2.1), (-5.75, 6.5, -0.5), "ether", st=0.04) + gsph(-6.1, 6.7, -1.6, 0.75, "ether"))
    head = (gloft([(17.6, 0, 0, 2.7, 2.6), (18.6, 0, -0.05, 3.3, 3.2), (20.6, 0, 0, 3.55, 3.45), (22.4, 0, 0.1, 3.4, 3.35)], "ether", k=0.05, sub=2)
            + gdome(0, 22.2, 0.1, 3.4, 2.4, "ether", rz=3.35) + loft_z([(-3.7, 23.0, 0.5, 0.55), (-1.8, 24.4, 0.6, 0.55), (0.6, 24.8, 0.6, 0.5), (2.8, 23.8, 0.5, 0.6), (3.7, 21.8, 0.4, 0.8)], "ether_hi", k=0.04)
            + gloft([(17.5, 0, -0.35, 2.9, 3.0), (18.8, 0, -0.35, 3.1, 3.2)], "ether_hi", k=0.04))
    for sx in (-1, 1):   # нащёчники
        head += gr3((sx * 3.0 - 0.8, 18.4, -3.35), (sx * 3.0 + 0.8, 21.0, -0.8), "ether_hi", st=0.04)
    orb = GP("orbit", (0, 13.5, 0), [gbox((x - w, y - h, z - w), (x + w, y + h, z + w), "crystal") for i in range(4)
                                       for x, y, z in ((8.8 * math.cos(i * 1.571 + 0.5), 14.5 + 1.8 * math.sin(i * 2.1), 7.6 * math.sin(i * 1.571 + 0.5)),)
                                       for w, h in ((0.46, 0.4), (0.33, 0.85), (0.16, 1.25))], floating=True)
    top = golem_top()
    face = golem_eyes(20.9, -3.52, h=1.9, brow=1.7, tilt=-2) + [mouth_kit((0, 18.35, -3.5), 1.7, smile=0.1, h=0.22), top]
    core = golem_gem((0, 13.2, -4.6), 1.45, rim=True, rim_role="ether_hi", ry=1.95, rt=0.55)
    sway = GP("sway", (0, 8.4, -3.8), gloft([(8.8, 0, -4.1, 1.5, 0.28), (6.2, 0, -4.4, 1.6, 0.28), (4.0, 0, -4.5, 1.35, 0.27), (3.2, 0, -4.5, 0.7, 0.25)], "tabard_e", k=0.02), floating=True)
    b = {"trunk": trunk, "thigh": thigh, "shin": shin, "upper": upper, "fore": fore, "head": head}
    return golem_rig(b, {"face": face, "torso": [core, sway, pack, orb], "chest": ((16.6, 4.8, 3.9), (15.0, 5.5, 4.4), (12.8, 5.4, 4.4), (10.8, 4.8, 4.0), (9.0, 4.4, 3.8)), "hat": (22.95, 3.15), "belt": (4.2, 3.65), "back": 4.3, "collar": (17.8, 4.3, 3.6)})


GOLEM_BODIES = {"straw": golem_straw, "clay": golem_clay, "wood": golem_wood, "stone": golem_stone, "iron": golem_iron, "starsilver": golem_starsilver,
                "ether_steel": golem_ether}
G_STRAW = [0x5E4414, 0x8C6A24, 0xB8902F, 0xD6B048, 0xEAC968, 0xF8E49A]
G_SACK = [0x4A3A24, 0x6E583A, 0x927852, 0xB0966C, 0xC8B088, 0xDECBA8]
G_CLAY = [0x4A505C, 0x667080, 0x828C9C, 0x9CA6B4, 0xB6C0CC, 0xD4DAE2]
G_GLAZE = [0x0E3A40, 0x17565C, 0x227880, 0x369CA0, 0x62BEBC, 0xA6E2DC]
G_WOOD = [0x2E1E10, 0x4A3018, 0x664526, 0x825C36, 0x9E7648, 0xBA9260]
G_CUT = [0x7A5A34, 0x9A7646, 0xB8925A, 0xCFAC72, 0xE2C690, 0xF2DDB4]
G_STONE = [0x3A3E44, 0x52575E, 0x6C7178, 0x868B92, 0xA2A7AD, 0xC2C6CA]
G_IRON = [0x2A2C32, 0x44474F, 0x62666F, 0x828791, 0xA6ABB4, 0xD0D4DA]
G_COPPER = [0x3E1A0C, 0x682E16, 0x964622, 0xBE6434, 0xDE8A54, 0xF6B888]
G_NIGHT = [0x10142A, 0x1A2040, 0x262E58, 0x343E72, 0x4A568E, 0x6A78AE]
G_LEATHER = [0x24140C, 0x3C2414, 0x573620, 0x744A2C, 0x90623C, 0xAE7E52]
G_RED = [0x3A0C0C, 0x5E1614, 0x86201C, 0xAA2E26, 0xC84A3A, 0xE07860]


def strands3d(pal, seed=5, tone=3, period=0.75, along=0.1, fn=None, axis="y", amp=0.6):
    """Солома по телу (п. 4.113): тонкие вытянутые вверх пряди поля _waves — тёмные промежутки и светлые стебли идут
    через стыки брусков, без ровных прутьев."""
    f, f2 = _waves(seed, period), _waves(seed + 9, period * 2.4)
    p = np.array([rgba(c)[:3] for c in pal], dtype=float)
    lit = fn or (lambda X, Y, Z: np.ones_like(X))

    def paint(X, Y, Z, rgb):
        a, b, c = (X, Y * along, Z) if axis == "y" else (X, Z * along, Y)
        v = np.clip(tone + amp * f(a, b, c) + 0.3 * f2(a, b * 2, c), 0, 4.99)
        i = v.astype(int)
        k = (v - i)[..., None]
        return (p[i] * (1 - k) + p[i + 1] * k) * lit(X, Y, Z)[..., None]
    return layered(lambda face, t, g, x, y, w, h, rnd: [t.fput(X, Y, pal[tone]) for X, Y, fx, fy in px_loop(t, x, y, w, h)], body_brush(paint))


def blotch3d(pal, seed=3, tone=3, period=2.6, amp=0.55, grain=0.22, fn=None):
    """Камень, глина, ткань мешка (п. 4.113): крупные мягкие пятна тона и мелкое зерно по телу — без швов и «кладки»."""
    f, f2 = _waves(seed, period), _waves(seed + 4, 0.8)
    p = np.array([rgba(c)[:3] for c in pal], dtype=float)
    lit = fn or (lambda X, Y, Z: np.ones_like(X))

    def paint(X, Y, Z, rgb):
        v = np.clip(tone + amp * f(X, Y, Z) + grain * f2(X, Y, Z), 0, 4.99)
        i = v.astype(int)
        k = (v - i)[..., None]
        return (p[i] * (1 - k) + p[i + 1] * k) * lit(X, Y, Z)[..., None]
    return layered(lambda face, t, g, x, y, w, h, rnd: [t.fput(X, Y, pal[tone]) for X, Y, fx, fy in px_loop(t, x, y, w, h)], body_brush(paint))


def rings3d(pal, axis="y", c=(0.0, 0.0), period=0.8, seed=2):
    """Спил (п. 4.113): годовые кольца — неровные круги вокруг центра c в плоскости поперёк оси axis."""
    f = _waves(seed, 3.0)
    p = np.array([rgba(v)[:3] for v in pal], dtype=float)

    def paint(X, Y, Z, rgb):
        a, b = (X, Z) if axis == "y" else (Y, Z)
        r = np.hypot(a - c[0], b - c[1]) + 0.22 * f(X, Y, Z)
        v = np.clip(3.2 + 0.85 * np.sin(2 * np.pi * r / period), 0, 4.99)
        i = v.astype(int)
        k = (v - i)[..., None]
        return p[i] * (1 - k) + p[i + 1] * k
    return layered(lambda face, t, g, x, y, w, h, rnd: [t.fput(X, Y, pal[3]) for X, Y, fx, fy in px_loop(t, x, y, w, h)], body_brush(paint))


def tinted_glow(base, glow, top=0.55):
    """Свет, который красит рендерер: в основе — тёмный камень, в слое свечения — серый градиент glow (к верху темнее)."""
    def brush(face, t, g, x, y, w, h, rnd):
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            t.fput(X, Y, base)
            g.fput(X, Y, mix(0x000000, glow, top + (1 - top) * min(1.0, fy * 1.3)), 255)
    return brush


def golem_skin_113(mat):
    lit = lambda X, Y, Z: (1.0 + 0.10 * np.clip((Y - 13.0) / 9.0, -0.4, 1) - 0.2 * np.clip((4.0 - Y) / 4.0, 0, 1)) * (1 + 0.05 * (Z < -2.5))
    d = {
        # общее: глаза, ядро, вещи
        "gem": tinted_glow(0x2A3038, 0xF0F0F0, 0.62), "k_white": solid({"straw": 0x3A2814, "clay": 0x262C36, "wood": 0x1C1008, "stone": 0x1E2126, "iron": 0x17191E, "starsilver": 0x1A2036}.get(mat, 0x0E1628)), "k_iris": tinted_glow(0x20262E, 0xE8E8E8, 0.7), "k_pupil": solid(0x0A0C10),
        "k_glint": glow_fill(0xFFFFFF), "k_lash": solid(0x101216), "lid": solid({"straw": G_SACK[3], "clay": G_CLAY[3], "wood": G_WOOD[2], "stone": G_STONE[2], "iron": G_IRON[2], "starsilver": 0xA2B2CA}.get(mat, 0x3C587C)),
        "haft": strands3d(G_WOOD, 21, 3, 0.8, 0.12, axis="z"), "haft_y": strands3d(G_WOOD, 21, 3, 0.8, 0.12), "steel": plate3d(G_IRON, 3), "steel_edge": polished([0x6A7078, 0x8A9098, 0xA8AEB6, 0xC6CBD2, 0xE2E6EA, 0xFFFFFF], 3, bevel=False),
        "leather": blotch3d(G_LEATHER, 8, 2, 1.6, 0.4), "brass": plate3d(BRASS, 3), "rope": blotch3d([0x5A4424, 0x7C6236, 0x9E804A, 0xBC9E62, 0xD4BA80, 0xE8D4A4], 5, 3, 0.7, 0.8),
        "glass_v": glow_soft3d(0x7A3AB0, 0xC48AF0), "glass_t": fill3d(0xBFD4E0), "cork": blotch3d(G_WOOD, 3, 4, 0.8, 0.5), "bristle": strands3d([0x4A3416, 0x6E5022, 0x947034, 0xB4904A, 0xCDAC66, 0xE4CB90], 4, 3, 0.6, 0.08, axis="z", amp=0.8),
        "shield_red": layered(fill3d(G_RED[3]), shade3d(lambda X, Y, Z: 1 + 0.06 * np.clip((Y - 8.6) / 3, -1, 1))), "basket": strands3d([0x4A3214, 0x6C4C22, 0x8E6832, 0xAE8646, 0xC8A460, 0xE0C284], 12, 3, 0.9, 1.6, amp=0.4),
        "basket_rim": blotch3d([0x4A3214, 0x6C4C22, 0x8E6832, 0xAE8646, 0xC8A460, 0xE0C284], 6, 3, 0.8, 0.6), "basket_in": solid(0x2C1C0C),
        "sack": blotch3d(G_SACK, 7, 3, 1.6, 0.35), "sack_red": blotch3d(G_RED, 9, 3, 1.6, 0.35), "sack_green": blotch3d([0x1E3214, 0x304C1E, 0x466A2C, 0x5E8840, 0x7CA458, 0xA0C27C], 9, 3, 1.6, 0.35),
        "crate": strands3d(G_WOOD, 17, 3, 1.2, 0.35), "crate_rim": strands3d([0x241608, 0x3C2612, 0x563A1E, 0x70502C, 0x8A683E, 0xA68454], 19, 3, 1.1, 0.4),
        "roll": blotch3d([0x1C3040, 0x284458, 0x365C74, 0x48768E, 0x6494AA, 0x8EB6C6], 6, 3, 1.5, 0.35), "roll_in": rings3d([0x1C3040, 0x284458, 0x365C74, 0x48768E, 0x6494AA, 0x8EB6C6], "x", (14.75, 7.0), 0.75),
        "vial_g": glow_soft3d(0x3E8A30, 0x8AE070), "vial_o": glow_soft3d(0xB06018, 0xFFB050), "vial_b": glow_soft3d(0x2A6AB0, 0x70C0FF), "vial_r": glow_soft3d(0xA02838, 0xFF8090),
        "salt": fill3d(0xF2F0FA), "wool": blotch3d([0x8E867A, 0xAEA698, 0xCAC4B6, 0xE2DDD0, 0xF2EEE4, 0xFFFFFF], 13, 3, 1.1, 0.6),
        "hat_straw": strands3d(G_STRAW, 31, 3, 0.9, 1.6, amp=0.4), "hat_band": fill3d(G_RED[2]), "knit": blotch3d(G_RED, 23, 3, 0.9, 0.35), "knit_cuff": blotch3d(G_RED, 25, 2, 0.7, 0.45),
        "pompom": blotch3d([0x9A9288, 0xB8B0A4, 0xD2CCC0, 0xE6E2D8, 0xF6F4EE, 0xFFFFFF], 2, 3, 0.7, 0.7), "plume_red": strands3d(G_RED, 33, 3, 0.8, 0.5),
    }
    leafy = blotch3d([0x1E3A14, 0x30581E, 0x46782A, 0x60983A, 0x82B854, 0xACD87E], 4, 3, 1.0, 0.5)
    moss = blotch3d([0x22340F, 0x354E18, 0x4C6A24, 0x668634, 0x84A44A, 0xA8C46C], 6, 3, 0.9, 0.7, 0.4)
    if mat == "straw":
        s = strands3d(G_STRAW, 5, 3, fn=lit)
        sk = blotch3d(G_SACK, 7, 3, 2.2, 0.45, 0.3, lit)
        hem = lambda X, Y, Z: [((np.abs(Y - 14.55) < 0.16) | (np.abs(Y - 16.9) < 0.12), G_SACK[2], 0)]
        d |= {"*": s, "straw": s, "straw_r": layered(strands3d(G_STRAW, 11, 3, fn=lambda X, Y, Z: lit(X, Y, Z) * 0.96), ragged3d(2)), "sack": sk,
              "sack_cape": layered(blotch3d(G_SACK, 9, 2, 2.0, 0.35, 0.2, lit), mark3d(hem)), "sack_cape_r": layered(blotch3d(G_SACK, 9, 2, 2.0, 0.35, 0.2, lit), ragged3d(1)), "sack_foot": blotch3d(G_SACK, 3, 2, 1.8, 0.4, 0.3, lit),
              "sack_head": blotch3d(G_SACK, 2, 4, 2.6, 0.4, 0.25, lit), "brow_k": solid(G_STRAW[1]), "lip_k": solid(0x3A2A18)}
    elif mat == "clay":
        c = lambda tone, sd: blotch3d(G_CLAY, sd, tone, 2.8, 0.35, 0.16, lit)
        # роспись: волнистый поясок глазури по пузу и кремовая кайма под ним
        band = lambda X, Y, Z: [(np.abs(Y - 14.55 - 0.28 * np.sin(np.arctan2(X, -Z) * 9)) < 0.52, G_GLAZE[3], 0), (np.abs(Y - 13.55 - 0.28 * np.sin(np.arctan2(X, -Z) * 9)) < 0.17, 0xEAE2CC, 0),
                                (np.abs(Y - 7.3) < 0.3, G_GLAZE[2], 0)]
        d |= {"*": c(3, 1), "clay": layered(c(3, 1), mark3d(band)), "clay_hi": c(4, 2), "clay_dark": c(2, 3), "glaze": layered(polished(G_GLAZE, 3, bevel=False), shade3d(lit)),
              "brow_k": solid(G_CLAY[1]), "lip_k": solid(0x2E343E)}
    elif mat == "wood":
        d |= {"*": bark3d(G_WOOD, None, 7, lit), "bark": bark3d(G_WOOD, None, 7, lit), "bark_f": bark3d([mix(c, 0xFFFFFF, 0.08) for c in G_WOOD], None, 12, lit),
              "bark_in": bark3d([mix(c, G_CUT[2], 0.35) for c in G_WOOD], None, 9, lit), "root_w": strands3d([mix(c, 0x000000, 0.1) for c in G_WOOD], 14, 3, 1.0, 0.4, lit),
              "cut": layered(rings3d(G_CUT, "y", (0.0, 0.0), 1.0), on_axis_x(rings3d(G_CUT, "x", (15.6, 0.0), 0.8))), "moss_w": moss, "stem": fill3d(0xE8DCC0),
              "shroom": layered(blotch3d([0x5E1A10, 0x842A18, 0xAA3E22, 0xCC5A30, 0xE47E4C, 0xF4AA7C], 4, 3, 1.2, 0.4), spots3d(0xF6E8D0, 0.9, 1.15, 6)),
              "leaf": leafy, "sprout": strands3d([0x2A3C14, 0x3C5420, 0x52702C, 0x6C8C3E, 0x8AA858, 0xAAC47A], 3, 3, 0.8, 0.4), "brow_k": solid(G_WOOD[0]), "lip_k": solid(0x1E1208)}
    elif mat == "stone":
        f = _waves(41, 2.2)
        mossy = body_brush(lambda X, Y, Z, rgb: np.where((f(X, Y, Z) * 0.5 + np.clip((Y - np.where(np.abs(X) > 3.9, 16.9, 23.2)) / 0.9, -3, 1) > 0.55)[..., None], np.array(rgba(0x5E7C30)[:3]) * (0.86 + 0.14 * f(X * 3, Y * 3, Z * 3))[..., None], rgb))
        st = lambda tone, sd: blotch3d(G_STONE, sd, tone, 2.6, 0.38, 0.2, lit)
        d |= {"*": st(3, 1), "stone": layered(st(3, 1), mossy), "stone_b": st(2, 5), "stone_c": st(3, 9), "stone_m": layered(st(3, 3), mossy), "stone_rim": st(2, 6), "moss_s": moss,
              "sprout": fill3d(0x5E7C30), "flower": fill3d(0xF4F0E0), "brow_k": solid(G_STONE[1]), "lip_k": solid(0x22252A)}
    elif mat == "iron":
        # заклёпки — мелкие, вдоль обручей, по телу; потёртости светлее
        riv = lambda X, Y, Z: [(((np.abs(Y - 9.75) < 0.2) | (np.abs(Y - 14.3) < 0.2)) & (np.abs((np.arctan2(X, -Z) * 14 / np.pi + 0.5) % 1 - 0.5) < 0.11) & (np.abs(X) < 6), G_IRON[5], 0)]
        i3 = plate3d(G_IRON, 3, lit)
        d |= {"*": i3, "iron": layered(i3, blotch_mul(3, 2.0, 0.06), mark3d(riv)), "iron_dark": layered(plate3d(G_IRON, 1, lit), blotch_mul(5, 1.6, 0.06)), "copper": plate3d(G_COPPER, 3, lit),
              "soot": solid(0x0C0A0A), "valve": plate3d(G_RED, 3), "brow_k": solid(G_IRON[1]), "lip_k": solid(0x16181C)}
    elif mat == "starsilver":
        SS = [0x2E3850, 0x586884, 0x8696B0, 0xB2C0D6, 0xD8E4F2, 0xFFFFFF]
        dots = _waves(77, 1.5)
        stars = lambda X, Y, Z: [(dots(X, Y, Z) > 2.05, 0xE8F0FF, 170)]
        d |= {"*": plate3d(SS, 3, lit), "silver": plate3d(SS, 3, lit), "night": layered(blotch3d(G_NIGHT, 5, 3, 2.4, 0.4, 0.15, lit), mark3d(stars)), "gold": plate3d(BRASS, 3, lit),
              "moon": layered(polished([0x8A94AC, 0xA8B4CA, 0xC4D0E2, 0xDCE6F2, 0xF0F6FC, 0xFFFFFF], 3, bevel=False), mark3d(lambda X, Y, Z: [(np.hypot(X, Y - 20.6) < 5.5, 0xDCE8FF, 110)])),
              "star": glow_fill(0xDCE8FF, 0xFFFFFF), "veil": layered(blotch3d(G_NIGHT, 15, 3, 2.6, 0.4, 0.1), mark3d(stars), ragged3d(1)), "brow_k": solid(SS[1]), "lip_k": solid(SS[0])}
    else:
        ES = [0x141C30, 0x2A3C5E, 0x456288, 0x6A8CB4, 0x9CBCDC, 0xDCEEFF]
        d |= {"*": plate3d(ES, 2, lit), "ether": layered(plate3d(ES, 2, lit), blotch_mul(3, 2.2, 0.06)), "ether_dark": plate3d(ES, 1, lit), "ether_hi": plate3d(ES, 3, lit),
              "crystal": crystal_glow3d(0x4AA8E8, 0xC8F4FF), "tabard_e": layered(fill3d(0x22407A), mark3d(lambda X, Y, Z: [(np.abs(np.abs(X) - 1.12) < 0.16, ES[4], 0)])),
              "brow_k": solid(ES[0]), "lip_k": solid(0x0E1424)}
    d["*"] = d.get("*") or solid(0x808080)
    d["gem_rim"] = d["brass"]
    return Skin(d)


def on_axis_x(brush):
    """Кисть только для брусков спила плеча (|x| > 8): у них кольца идут вокруг оси x."""
    def f(face, t, g, x, y, w, h, rnd):
        lo, hi = _CUR["cube"].box
        if abs(lo[0] + hi[0]) / 2 > 8:
            brush(face, t, g, x, y, w, h, rnd)
    return f


def blotch_mul(seed, period, amp):
    f = _waves(seed, period)
    return shade3d(lambda X, Y, Z: 1 + amp * f(X, Y, Z))


def glow_soft3d(dark, light):
    """Жидкость в стекле: снизу темнее, к верху светлее, свечение вполсилы."""
    def brush(face, t, g, x, y, w, h, rnd):
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            c = mix(light, dark, min(1.0, fy * 1.1))
            t.fput(X, Y, c)
            g.fput(X, Y, mix(0x000000, c, 0.4), 255)
    return brush


def crystal_glow3d(base, light):
    """Кристалл голема: ровный цвет, верх светлее, свечение мягкое — рендерер красит его в цвет ядра вместе с глазами."""
    def brush(face, t, g, x, y, w, h, rnd):
        side_k = {"front": 0.35, "left": 0.12, "right": 0.12, "back": 0.2}.get(face, 0.6)
        for X, Y, fx, fy in px_loop(t, x, y, w, h):
            t.fput(X, Y, mix(base, light, side_k * (1 - 0.6 * fy)))
            g.fput(X, Y, mix(0x000000, 0xFFFFFF, 0.16 + 0.12 * (1 - fy)), 255)
    return brush


def golems(only=None):
    """Семь големов (п. 4.113): модель models/entity/golem_<материал> и текстура того же имени."""
    for mat, fn in GOLEM_BODIES.items():
        if only and mat not in only:
            continue
        parts = [p.epart() for p in fn()]
        for tw, th in ((256, 128), (256, 256), (512, 256)):
            try:
                entity_model(f"golem_{mat}", parts, {f"golem_{mat}": golem_skin_113(mat)}, tw, th)
                break
            except ValueError:
                continue


def scale(k):
    global SCALE
    SCALE = k


def main():
    shift_palettes()
    scale(2)  # устройства, предметы, мобы — 32×32 (п. 4.42)
    detail_textures()
    arcane_textures()
    parchment_and_ink()
    crucible()
    runic_workbench()
    aural_stand()
    altar()
    research_table()
    distiller()
    filter_column()
    jars()
    tubes()
    pump_and_siphon()
    scale(1)  # блоки мира и GUI — 16×16, чтобы вписывались в ванильный мир
    shardite()
    scale(2)
    focus_forge()
    sigil_table()
    ether_lamp()
    purity_ward()
    absorber_totem()
    scale(1)  # блоки мира и GUI — 16×16, чтобы вписывались в ванильный мир
    world_blocks()
    world_blocks_hd()
    ether_bridge_tex()
    scale(2)
    items_metal()
    armor_layers("ether_steel", ETHER_STEEL, 0x7FE0FF, 301)
    armor_layers("void", VOID, 0xD070FF, 311)
    armor_layers("starsilver", STARSILVER, 0xC8DCFF, 321)
    armor_layers("arcanist", WINE, 0xC08A18, 331)
    armor_layers("ash_iron", ASH_IRON, EMBER[2], 341)
    armor_layers("frost_antler", FROST_FUR, ICE, 351)
    armor_layers("lynx_pelt", LYNX_SILVER, 0xE8B4B8, 361)
    armor_layers("bruin_fur", HONEY_FUR, AMBER[4], 371)
    scale(1)  # блоки мира и GUI — 16×16, чтобы вписывались в ванильный мир
    labyrinth_blocks()
    choir_glass()
    underside_flora()
    honey_flora()
    new_ores()
    scale(2)
    underside_models()
    devices_more()
    chest_and_emitter()
    items_misc()
    misc_icons()
    items_hd()
    seal_textures()
    staff()
    sigil_sockets()
    monocle_worn()
    accessory_worn_models()
    mobs()
    gear()
    scale(2)  # GUI — вдвое плотнее при прежнем объявленном размере (mcmeta)
    gui_art()
    gui_art2()
    guide_book_art()
    ess, specs = essence_glyphs()
    essence_crystals(ess, specs)
    accessory_slot_icons()
    scale(1)
    fx_textures()
    glow_blocks()
    scale(2)
    separate_all_models()
    # Заглушки, которые новым моделям не нужны: удаляются, и GenAssets их больше не пишет.
    for name in RETIRED:
        (RES / "textures" / (name + ".png")).unlink(missing_ok=True)
    manifest = pathlib.Path("tools/art_manifest.txt")
    manifest.write_text("# Текстуры, которые пишет tools/GenArt.py или которые он упразднил (GenAssets.java их не трогает)\n"
                        + "\n".join(sorted(set(OWNED) | set(RETIRED))) + "\n", encoding="utf-8", newline="\n")
    print(f"моделей и текстур готово; текстур: {len(set(OWNED))}")


if __name__ == "__main__":
    main()
