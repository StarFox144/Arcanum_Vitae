"""Спрайты боевого оружия 32×32 (п. 4.122): крупные фэнтезийные силуэты, у каждого свой тип — клеймор, катана из
обломков, лунный меч, крис, партизан, коса, большой молот, крылатый лук, глефа, хлыст, колокол-кистень, рапира.

Рисунок собирается из мазков по ломаной с толщиной (stroke), овалов (blob), многоугольников (poly) и отдельных пикселей
(dot); каждый мазок получает тон из палитры материала (0 — контур … 6 — блик) и свой тёмный контур. Инструменты
(кирки, топоры, лопаты) — отдельно, 16×16, в pixel_gear_art.py.

Координаты — пиксели холста: x вправо, y вниз; ax(t, off) — точка на диагонали «рукоять → остриё» (t = 0…31), off —
в сторону: минус — вверх-влево (к свету), плюс — вниз-вправо.
ART[имя] → словарь для GenPixelGear: grid (32×32 букв), pal, glow, deep и части для магии.
"""
import math

Z = 1.5                     # пикселей холста на единицу рисунка
N = 32                      # рисунок размечен в осях 32×32 (с п. 4.122)
M = int(N * Z)              # сам холст: 48×48 (п. 4.130)
R2 = math.sqrt(0.5)

# материалы: семь тонов от контура к блику; оттенок уходит в холод или тепло, а не просто темнеет
MATS = {
    "ether": (0x16283E, 0x2C4C6C, 0x54809E, 0x86B2CA, 0xB4D6E4, 0xDCF0F6, 0xFFFFFF),
    "core": (0x0E6A94, 0x1C9CC8, 0x3CC8EC, 0x6CE4FF, 0x9CF2FF, 0xC8FAFF, 0xFFFFFF),
    "gold": (0x4A240A, 0x7C4412, 0xAE6E1C, 0xD89C2C, 0xF4C648, 0xFFE68A, 0xFFFBD8),
    "blue": (0x0E1630, 0x18264E, 0x243A70, 0x345294, 0x4C70B8, 0x7098D8, 0xA0C4F0),
    "slot": (0x0A1228, 0x142044, 0x22345E, 0x34507E, 0x4C709C, 0x6C94BC, 0x9CC0DC),       # выемка в клинке
    "sky": (0x070B20, 0x101A42, 0x1C2E68, 0x2C468C, 0x4468B0, 0x6C94D4, 0xA8CCF6),        # окно ночного неба
    "void": (0x0E0618, 0x1E1032, 0x321C52, 0x4A2C74, 0x68429A, 0x8E64C0, 0xBE98E4),
    "voidglow": (0x5A1488, 0x8A24C0, 0xB43CE8, 0xD460FF, 0xE88CFF, 0xF6BCFF, 0xFFF0FF),
    "bone": (0x2C2630, 0x4C4450, 0x706676, 0x968C9C, 0xB8AEBC, 0xD8D0DA, 0xF4F0F6),
    "star": (0x1E2A4C, 0x3C5080, 0x6A82B0, 0x9CB2D4, 0xC8D8EE, 0xE8F0FC, 0xFFFFFF),
    "moon": (0x345CA0, 0x5488D0, 0x7CB0F0, 0xA4D0FF, 0xC8E6FF, 0xE6F5FF, 0xFFFFFF),
    "night": (0x0A0E24, 0x141C40, 0x20305E, 0x30487E, 0x46629C, 0x6484BC, 0x8CACDC),
    "mint": (0x0C3C38, 0x18645A, 0x2C9280, 0x52C2A6, 0x86E4C8, 0xBCF8E4, 0xF2FFFA),
    "mintglow": (0x1C8C74, 0x34C0A0, 0x5CE8C8, 0x8CFFE0, 0xB4FFEC, 0xD8FFF6, 0xFFFFFF),
    "teal": (0x06201E, 0x0E3834, 0x185450, 0x28726C, 0x40928A, 0x60B0A6, 0x90D0C6),
    "quartz": (0x223058, 0x42588C, 0x708CBC, 0xA0BCE0, 0xCCE0F6, 0xEAF4FF, 0xFFFFFF),
    "volt": (0x2C6CC4, 0x4C98F0, 0x78C0FF, 0xA0DCFF, 0xC8F0FF, 0xE8FAFF, 0xFFFFFF),
    "copper": (0x401808, 0x6C2E14, 0x9A4A22, 0xC46C36, 0xE49454, 0xF8BC84, 0xFFE4C4),
    "storm": (0x0C1220, 0x182236, 0x26344E, 0x384A68, 0x4E6484, 0x6C84A4, 0x98AEC8),
    "blight": (0x240830, 0x46104E, 0x741E74, 0xA8349C, 0xD85AC0, 0xF894DC, 0xFFDCF6),
    "blightglow": (0x9C1C8C, 0xC834B0, 0xEC5CD0, 0xFF88E4, 0xFFB0F0, 0xFFD4F8, 0xFFFFFF),
    "husk": (0x1C101C, 0x34202E, 0x4E3442, 0x6A4C58, 0x886872, 0xA88A90, 0xCCB4B4),
    "ivory": (0x3E3020, 0x66543C, 0x90795A, 0xB6A07C, 0xD4C2A0, 0xECE0C4, 0xFFFAEA),
    "ash": (0x121014, 0x242228, 0x38363E, 0x504E58, 0x6C6A74, 0x8E8C96, 0xBAB8C2),
    "lava": (0x8C1C04, 0xC83C08, 0xF06410, 0xFF9024, 0xFFB848, 0xFFDC80, 0xFFFAD8),
    "lash": (0x24060A, 0x460E12, 0x6C1A1A, 0x942C24, 0xB84634, 0xD86C4C, 0xF4A07C),
    "wood": (0x20120A, 0x382012, 0x54341E, 0x724A2C, 0x90643E, 0xAE8256, 0xD0A87C),
    "prism": (0x283078, 0x485CB4, 0x7084DC, 0x98A8F4, 0xBCC8FF, 0xDCE4FF, 0xFFFFFF),
    "pink": (0x7C2C74, 0xB04CA0, 0xDC78C8, 0xF4A0E0, 0xFFC4F0, 0xFFE0F8, 0xFFFFFF),
    "aqua": (0x146C80, 0x2498AC, 0x44C4D0, 0x74E4E8, 0xA8F6F4, 0xD4FFFC, 0xFFFFFF),
    "stone": (0x26222E, 0x423C4E, 0x605A6E, 0x827C90, 0xA6A0B2, 0xC8C4D2, 0xECEAF2),
    "gate": (0x3C0C78, 0x6420B4, 0x8C3CE0, 0xAE64FF, 0xCC94FF, 0xE4C0FF, 0xFCF0FF),
    "jelly": (0x6A1450, 0x9C2878, 0xCC48A0, 0xEC74C4, 0xFFA0DC, 0xFFCCEE, 0xFFF4FC),
    "ribbon": (0x3C0A2C, 0x64163E, 0x902858, 0xB84478, 0xDC6C9C, 0xF49CC0, 0xFFD0E4),
    "bell": (0x3C2004, 0x6C3E08, 0xA06610, 0xCC9020, 0xECB83C, 0xFFDC70, 0xFFF8CC),
    "chain": (0x20283C, 0x3C4660, 0x606C8A, 0x8894B2, 0xB2BCD4, 0xD8DEEE, 0xFFFFFF),
    "thread": (0x44208C, 0x6A3CC4, 0x9060EC, 0xB488FF, 0xD0B0FF, 0xE8D4FF, 0xFFFFFF),
    "honey": (0x8A4404, 0xBC6C0A, 0xE49418, 0xFFB62E, 0xFFD05C, 0xFFE696, 0xFFFBE0),
    "needle": (0x5C4A1C, 0x92782C, 0xC8A848, 0xECD078, 0xFFECB0, 0xFFF8DC, 0xFFFFFF),
}
# тон контура: (со стороны света, с теневой стороны); у тонких гард и наверший сплошной тёмный контур съедал бы цвет
RIM = {"gold": (3, 1), "copper": (3, 1), "teal": (3, 1), "bone": (3, 1), "stone": (3, 1), "bell": (3, 1), "prism": (2, 0), "ivory": (3, 1), "ash": (1, 0),
       "moon": (2, 0), "mintglow": (2, 0), "gate": (1, 0), "star": (2, 1), "quartz": (1, 0), "needle": (2, 1), "pink": (2, 0), "aqua": (2, 0)}
GLOWING = {"core", "voidglow", "moon", "mintglow", "volt", "blightglow", "lava", "pink", "aqua", "gate", "thread", "honey"}


def ax(t, off=0.0):
    return t + 0.5 + off * R2, N - 0.5 - t + off * R2


def smooth(pts, n=14):
    """Кривая Катмулла — Рома через точки."""
    if len(pts) < 3:
        return list(pts)
    p = [pts[0]] + list(pts) + [pts[-1]]
    out = []
    for i in range(1, len(p) - 2):
        for k in range(n):
            t = k / n
            out.append(tuple(0.5 * ((2 * p[i][j]) + (p[i + 1][j] - p[i - 1][j]) * t
                                    + (2 * p[i - 1][j] - 5 * p[i][j] + 4 * p[i + 1][j] - p[i + 2][j]) * t * t
                                    + (3 * p[i][j] - p[i - 1][j] - 3 * p[i + 1][j] + p[i + 2][j]) * t ** 3) for j in (0, 1)))
    out.append(pts[-1])
    return out


def lerp(tab, v):
    """Ломаная [(v, значение)]."""
    if v <= tab[0][0]:
        return tab[0][1]
    for (a, fa), (b, fb) in zip(tab, tab[1:]):
        if v <= b:
            return fa + (fb - fa) * (v - a) / max(1e-6, b - a)
    return tab[-1][1]


# ---------- тона мазка: q — поперёк (−1 — сторона света, 1 — тень), a — вдоль, в пикселях ----------

def steel(ridge=0.16, glint=11.0):
    """Клинок с гранью: светлая плоскость, тень грани, тёмная плоскость, редкие блики наискось."""
    def f(q, a, L):
        v = 5 if q < -0.45 else 4 if q < -ridge else 2 if q <= ridge else 3 if q < 0.62 else 2
        return v + (1 if glint and (a + q * 3.0) % glint < 2.2 else 0)
    return f


def round_(hi=5, lo=1):
    """Круглое сечение: древко, гарда, щупальце."""
    return lambda q, a, L: hi + (lo - hi) * (max(-1.0, min(1.0, q + 0.25)) + 1) / 2


def wrap(step=2.6, slant=1.2, hi=4, lo=2):
    """Обмотка наискось."""
    return lambda q, a, L: (hi if (a + q * slant) % step < step * 0.55 else lo) - (1 if q > 0.4 else 0)


def facet(step=4.5, seed=0):
    """Огранённый кристалл: плоскости разного тона."""
    tab = (4, 2, 5, 3, 4, 3)

    def f(q, a, L):
        side = 0 if q < 0 else 1
        return tab[(int((a + (2.0 if side else 0) + abs(q) * 1.6) / step) * 2 + side + seed) % 6] + (1 if q < -0.55 else 0)
    return f


def flat(v):
    return lambda q, a, L: v


def fade(a0, a1):
    """Энергия: у основания белая, к концу глубже."""
    return lambda q, a, L: a0 + (a1 - a0) * a / max(1e-6, L)


def forged(ridge=0.0, glint=9.0, wave=0.0):
    """Кованый клинок (п. 4.130): блик по кромке, светлая фаска, свет грани, тёмная плоскость с отсветом у края, блики наискось;
    wave > 0 — узор булата."""
    def f(q, a, L):
        v = 6 if q < -0.8 else 4 if q < -0.5 else 5 if q < ridge - 0.14 else 6 if q < ridge else 2 if q < 0.3 else 3 if q < 0.74 else 4
        if glint and (a + q * 2.4) % glint < 1.5:
            v += 1
        if wave and math.sin(a * 2.1 + 2.6 * math.sin(q * 3.4 + a * 0.35)) > 0.82 and -0.8 < q < 0.74:
            v -= wave
        return v
    return f


def rhombs(step=2.4, hi=5, lo=2):
    """Оплётка с ромбами кожи между лентами."""
    return lambda q, a, L: (hi if abs(a % step - step / 2) / (step / 2) + abs(q) < 0.8 else lo) - (1 if q > 0.45 else 0)


def twist(step=2.6, hi=5, lo=2):
    """Витой шнур: пряди с округлым светом и тёмной щелью между ними."""
    def f(q, a, L):
        k = (a + q * 1.3) % step / step
        return (lo - 1 if k < 0.2 else hi if k < 0.55 else (hi + lo) / 2) - (1 if q > 0.4 else 0)
    return f


class Sprite:
    def __init__(self):
        self.px, self.part = {}, {}
        self.tag = None

    def put(self, cells, mat, line=True, only=None, over=True):
        """cells: {(c, r): тон}. line — свой контур по краю; only — рисовать лишь поверх этих материалов."""
        for (c, r), v in cells.items():
            if not (0 <= c < M and 0 <= r < M):
                continue
            if only is not None and (c, r) not in self.px or only and self.px[c, r][0] not in only:
                continue
            if not over and (c, r) in self.px:
                continue
            if line:
                lit, dark = RIM.get(mat, (0, 0)) if line is True else line
                if (c + 1, r) not in cells or (c, r + 1) not in cells:
                    v = dark
                elif (c - 1, r) not in cells or (c, r - 1) not in cells:
                    v = lit
            self.px[c, r] = (mat, max(0, min(6, int(round(v)))))
            self.part[c, r] = self.tag
        return self

    def stroke(self, pts, w, mat, shade, line=True, only=None, curve=True, over=True, cut=None):
        """Мазок вдоль ломаной. w(a, L) → (влево, вправо) или число — полуширина в пикселях; cut(a, q) — вырезать.
        Длина a вдоль прямой (curve=False) — в шагах диагонали, как t у ax; вдоль кривой — в пикселях."""
        path = smooth(pts) if curve else list(pts)
        unit = 1.0 if curve else R2
        seg, a = [], 0.0
        for (x0, y0), (x1, y1) in zip(path, path[1:]):
            d = math.hypot(x1 - x0, y1 - y0)
            if d > 1e-9:
                seg.append((x0, y0, (x1 - x0) / d, (y1 - y0) / d, d, a))
                a += d
        full, L, cells = a, a * unit, {}
        for r in range(M):
            for c in range(M):
                x, y = (c + 0.5) / Z, (r + 0.5) / Z
                best = None
                for x0, y0, dx, dy, d, a0 in seg:
                    t = (x - x0) * dx + (y - y0) * dy
                    tt = max(0.0, min(d, t))
                    ex, ey = x - x0 - dx * tt, y - y0 - dy * tt
                    e = math.hypot(ex, ey)
                    if best is None or e < best[0] - 1e-9:
                        side = -dy * (x - x0) + dx * (y - y0)       # > 0 — справа от хода (вниз-вправо для оси меча)
                        out = (t < -0.34 and a0 == 0) or (t > d + 0.34 and a0 + d >= full - 1e-6)
                        best = (e, side, a0 + tt, out)
                e, side, a, out = best
                a *= unit
                if out:
                    continue
                ww = w(a, L) if callable(w) else w
                lo, hi = ww if isinstance(ww, tuple) else (ww, ww)
                lim = hi if side > 0 else lo
                if e > lim + 1e-6 or lim <= 0:
                    continue
                q = (e if side > 0 else -e) / max(lim, 1e-6)
                if cut and cut(a, q, (e if side > 0 else -e)):
                    continue
                cells[c, r] = shade(q, a, L)
        return self.put(cells, mat, line, only, over)

    def blob(self, cx, cy, rx, ry, mat, hi=5, lo=1, line=True, only=None):
        """Овал со светом сверху-слева."""
        cells = {}
        for r in range(M):
            for c in range(M):
                x, y = ((c + 0.5) / Z - cx) / rx, ((r + 0.5) / Z - cy) / ry
                if x * x + y * y <= 1:
                    k = max(0.0, min(1.0, math.hypot(x + 0.42, y + 0.42) / 1.5))
                    cells[c, r] = hi + (lo - hi) * k
        return self.put(cells, mat, line, only)

    def pen(self, pts, mat, tone, only=None, curve=True, over=True):
        """Тонкая линия в пиксель холста — гравировка, усик, трещина; tone — число или f(доля пути). Уголки ступенек убраны."""
        path = smooth(pts) if curve else list(pts)
        cells = []
        for (x0, y0), (x1, y1) in zip(path, path[1:]):
            m = max(1, int(math.hypot(x1 - x0, y1 - y0) * Z * 3))
            for i in range(m + 1):
                p = (int((x0 + (x1 - x0) * i / m) * Z), int((y0 + (y1 - y0) * i / m) * Z))
                if not cells or cells[-1] != p:
                    cells.append(p)
        i = 1
        while i < len(cells) - 1:
            (a, b), (c, d), (e, f) = cells[i - 1:i + 2]
            if (a == c or b == d) and (c == e or d == f) and a != e and b != f:
                del cells[i]
            else:
                i += 1
        n = max(1, len(cells) - 1)
        return self.put({p: tone(i / n) if callable(tone) else tone for i, p in enumerate(cells)}, mat, False, only, over)

    def gem(self, cx, cy, r, mat, seat=None, rim=0.75):
        """Гранёный камень: восемь граней вокруг площадки, свет сверху-слева, отсвет изнутри снизу-справа; seat — оправа."""
        if seat:
            self.blob(cx, cy, r + rim, r + rim, seat, 6, 1)
        cells = {}
        for y0 in range(M):
            for x0 in range(M):
                x, y = ((x0 + 0.5) / Z - cx) / r, ((y0 + 0.5) / Z - cy) / r
                d = math.hypot(x, y)
                if d > 1:
                    continue
                k = (round(math.atan2(y, x) / (math.pi / 4) - 0.5) + 0.5) * math.pi / 4
                light = -(math.cos(k) + math.sin(k)) * R2
                v = 3.0 + 1.9 * light
                if d < 0.5:
                    v = 5.4 - 1.2 * (x + y)
                elif light < -0.6:
                    v += 1.4
                cells[x0, y0] = v
        return self.put(cells, mat, line=(3, 1) if seat is None else False)

    def feather(self, pts, w, mat, hi=6, lo=2, quill=None):
        """Перо или лист: сужается к концам, светлая верхняя кромка; quill — тон стержня."""
        self.stroke(pts, lambda a, L: lerp([(0, w * 0.55), (L * 0.35, w), (L * 0.75, w * 0.8), (L, 0.25)], a), mat, round_(hi, lo))
        if quill is not None:
            self.pen(pts, mat, quill, only={mat})
        return self

    def chevrons(self, t0, t1, step, mat, tone, only=None):
        """Уголки остриём к концу клинка — бегущие руны в доле."""
        k = t0
        while k <= t1:
            c = int(round((k + 0.5) * Z))
            r = M - 1 - c
            v = tone((k - t0) / max(1e-6, t1 - t0)) if callable(tone) else tone
            self.put({(c, r): v, (c - 1, r): v - 1, (c, r + 1): v - 1}, mat, False, only)
            k += step
        return self

    def poly(self, pts, mat, shade, line=True, only=None):
        """Многоугольник; shade(x, y) → тон."""
        cells = {}
        for r in range(M):
            for c in range(M):
                x, y, inside = (c + 0.5) / Z, (r + 0.5) / Z, False
                for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
                    if (y0 > y) != (y1 > y) and x < (x1 - x0) * (y - y0) / (y1 - y0) + x0:
                        inside = not inside
                if inside:
                    cells[c, r] = shade(x, y) if callable(shade) else shade
        return self.put(cells, mat, line, only)

    def dot(self, mat, tone, *cells):
        for c, r in cells:
            if 0 <= c < M and 0 <= r < M:
                self.px[c, r] = (mat, tone)
                self.part[c, r] = self.tag
        return self

    def erase(self, *cells):
        for p in cells:
            self.px.pop(p, None)
        return self

    def art(self, **kw):
        """Буквы и палитра для GenPixelGear."""
        keys = sorted(set(self.px.values()))
        letter = {k: chr(0x4E00 + i) for i, k in enumerate(keys)}
        grid = [["."] * M for _ in range(M)]
        for (c, r), k in self.px.items():
            grid[r][c] = letter[k]
        deep = {}
        for (m, t), ch in letter.items():
            if m in kw.get("thick", {}):
                deep[ch] = kw["thick"][m]
        out = {"grid": grid, "pal": {letter[k]: MATS[k[0]][k[1]] for k in keys},
               "glow": "".join(letter[k] for k in keys if k[0] in GLOWING and k[1] > 0), "deep": deep, "tags": dict(self.part)}
        out.update({k: v for k, v in kw.items() if k not in ("thick", "puff")})
        if "puff" in kw:                     # (материалы, толщина у края, прибавка на пиксель вглубь, предел) — выпуклая часть
            mats, *rest = kw["puff"]
            out["puff"] = ("".join(letter[k] for k in keys if k[0] in mats), *rest)
        return out


ART = {}


def weapon(name):
    def reg(fn):
        ART[name] = fn
        return fn
    return reg


# ---------- мечи трёх металлов ----------

@weapon("ether_steel_sword")
def claymore():
    """Клеймор мага: булатный клинок с прорезью — в ней парит расколотый эфирный кристалл, выше бегут уголки рун; гарда —
    золотые крылья в три пера, на пяте клинка — крючья, в навершии — камень."""
    s = Sprite()
    s.stroke([ax(3), ax(9.6)], 1.45, "blue", twist(2.0, 5, 2), curve=False)
    for t in (4.6, 8.2):
        s.stroke([ax(t), ax(t + 0.55)], 1.75, "gold", round_(6, 2), line=False, curve=False)
    s.gem(*ax(1.9), 1.35, "core", "gold", 1.05)
    blade = lambda a, L: lerp([(0, 3.0), (1.4, 3.0), (2.5, 5.0), (3.1, 5.0), (3.9, 3.5), (13.4, 3.6), (17.2, 2.5), (19.6, 1.0), (20.4, 0.4)], a)
    s.stroke([ax(10.4), ax(30.9)], blade, "ether", forged(0.0, 8.0, 0.8), curve=False)
    s.stroke([ax(12.6), ax(22.6)], lambda a, L: lerp([(0, 1.0), (0.8, 1.55), (8.6, 1.55), (L, 0.2)], a), "slot", flat(1), line=False, curve=False)
    s.tag = "crystal"
    s.stroke([ax(12.8), ax(21.4)], lambda a, L: lerp([(0, 0.7), (0.6, 1.0), (6.6, 1.0), (L, 0.15)], a), "core",
             lambda q, a, L: 6.4 - 0.42 * a - (1.6 if q > 0.15 else 0), line=False, curve=False, cut=lambda a, q, e: abs((a + e * 0.8) % 3.1 - 2.8) < 0.24)
    s.tag = None
    s.chevrons(24.2, 27.6, 1.7, "core", lambda k: 4 - k)
    for k in (-1, 1):
        s.pen([ax(16.0, 2.55 * k), ax(24.2, 2.45 * k), ax(27.4, 1.3 * k)], "ether", 6 if k > 0 else 3, only={"ether"})
        hi, lo = (6, 3) if k < 0 else (5, 2)
        s.feather([ax(9.8, 1.4 * k), ax(8.0, 4.2 * k), ax(7.8, 7.0 * k), ax(9.4, 9.2 * k)], 1.25, "gold", hi, lo)
        s.feather([ax(10.0, 1.4 * k), ax(9.2, 5.0 * k), ax(10.2, 8.4 * k), ax(13.2, 10.6 * k)], 1.4, "gold", hi, lo, 2)
        s.feather([ax(10.6, 0.8 * k), ax(10.6, 4.6 * k), ax(12.6, 8.0 * k), ax(17.2, 9.8 * k)], 1.7, "gold", hi, lo, 5 if k > 0 else 3)
    s.gem(*ax(10.9), 1.85, "core", "gold", 0.95)
    return s.art(kind="sword", thick={"gold": 3.6, "core": 3.0, "blue": 3.0, "slot": 0.9}, size=1.42, grip=ax(6.4))


@weapon("void_matter_sword")
def katana():
    """Катана Пустоты: изогнутый клинок разбит на парящие обломки; кромка горит волной закалки, из сколов ползут трещины."""
    s = Sprite()
    s.stroke([ax(1.4, 1.2), ax(4.8, 0.3), ax(9.0)], 1.5, "void", rhombs(2.3, 6, 2))
    s.stroke([ax(0.2, 1.7), ax(1.9, 1.1)], 1.95, "bone", round_(6, 2), curve=False)
    s.dot("voidglow", 5, (2, 47 - 1), (3, 45))
    spine = [ax(9.4, 0.3), ax(16, 1.0), ax(23, 0.0), ax(30.6, -3.6)]
    wide = lambda a: lerp([(0, 2.5), (4, 3.0), (19, 3.2), (25.5, 2.1), (30.6, 0.3)], a)
    gaps = (8.4, 16.0, 22.8)

    def piece(i, name):
        lo, hi = ((-9,) + gaps)[i], (gaps + (99,))[i]
        k = (0.5, -0.4, 0.65, -0.35)

        def out(a, q, e):
            return a < lo + 0.55 + e * k[i] or a > hi - 0.55 + e * k[(i + 1) % 4]

        def dark(q, a, L):
            v = 6 if q < -0.74 else 4 if q < -0.3 else 5 if q < -0.06 else 2 if q < 0.4 else 3
            return v + (1 if (a + q * 2.6) % 7.4 < 1.2 else 0)
        s.tag = name
        s.stroke(spine, lambda a, L: (wide(a) * 0.82, wide(a)), "void", dark, cut=out)
        s.stroke(spine, lambda a, L: (0.0, wide(a)), "voidglow", lambda q, a, L: 6 if q > 0.8 else 4 if q > 0.62 else 2, line=False, only={"void"},
                 cut=lambda a, q, e: e < wide(a) - 1.45 - 0.42 * math.sin(a * 1.9) or out(a, q, e))
    for i, name in enumerate((None, "seg_a", "seg_b", "seg_c")):
        piece(i, name)
    for name, pts in (("seg_a", [ax(17.4, -0.6), ax(18.7, 0.4), ax(19.3, -0.5), ax(20.8, 0.2)]), ("seg_b", [ax(24.6, -0.9), ax(23.4, -1.6), ax(22.6, -0.7), ax(21.4, -1.3)]),
                      (None, [ax(16.6, 0.4), ax(15.2, -0.6), ax(14.2, 0.5), ax(12.6, -0.4)])):
        s.tag = name
        s.pen(pts, "voidglow", lambda k: 5 - 3 * k, only={"void"}, curve=False)
    for name, cells in (("seg_a", ((21, 23), (28, 26))), ("seg_b", ((28, 14), (36, 18))), ("seg_c", ((35, 7), (41, 11)))):   # крошка у сколов
        s.tag = name
        s.dot("void", 5, *cells)
        s.dot("void", 2, *[(c + 1, r) for c, r in cells])
    s.tag = None
    s.stroke([ax(8.0, -6.6), ax(9.4, -4.6), ax(9.0, -1.4), ax(9.2, 1.6), ax(9.6, 4.8), ax(12.0, 7.0), ax(15.2, 7.0)],
             lambda a, L: lerp([(0, 0.4), (2.4, 1.1), (6, 1.75), (10, 1.7), (14, 1.2), (L, 0.35)], a), "bone", round_(6, 2))
    s.pen([ax(9.4, 2.6), ax(10.0, 4.6), ax(11.6, 6.2)], "bone", 1, only={"bone"})
    s.stroke([ax(10.0, 3.6), ax(12.4, 4.4)], lambda a, L: 0.9 - 0.3 * a, "bone", round_(5, 2), curve=False)
    s.gem(*ax(9.4), 1.35, "voidglow", "bone", 0.7)
    return s.art(kind="sword", thick={"bone": 3.6, "voidglow": 2.6}, size=1.42, grip=ax(5.4, 0.2))


@weapon("starsilver_sword")
def moonblade():
    """Лунный меч: клинок-лист с окном ночного неба — в нём созвездие; гарда — гравированный полумесяц с жемчужинами."""
    s = Sprite()
    s.stroke([ax(3), ax(8.6)], 1.45, "night", twist(2.0, 6, 3), curve=False)
    s.stroke([ax(5.4), ax(6.0)], 1.8, "star", round_(6, 2), line=False, curve=False)
    s.blob(*ax(1.9), 2.35, 2.35, "star", 6, 1)
    s.blob(*ax(1.9), 1.5, 1.5, "night", 3, 1, line=False)
    s.blob(ax(1.9)[0] - 0.3, ax(1.9)[1] - 0.3, 1.25, 1.25, "moon", 6, 3, line=False)
    s.stroke([ax(11.0), ax(30.9)], lambda a, L: lerp([(0, 1.9), (2.4, 2.0), (4.4, 2.9), (9.0, 4.0), (12.8, 3.6), (17.0, 2.0), (19.4, 0.6)], a), "star",
             forged(0.0, 8.6), curve=False)
    s.stroke([ax(14.6), ax(27.0)], lambda a, L: lerp([(0, 0.3), (2.2, 1.35), (5.6, 2.2), (8.4, 1.9), (L, 0.2)], a), "sky",
             lambda q, a, L: 3.4 - 1.6 * q + (1 if (a * 1.3 + q * 2) % 5 < 1.4 else 0), line=False, curve=False)
    sky = [ax(16.4, 0.3), ax(18.4, -0.9), ax(20.2, 0.9), ax(21.8, -0.6), ax(24.4, 0.2)]
    s.pen(sky, "sky", 6, only={"sky"}, curve=False)
    for x, y in sky:
        s.dot("moon", 6, (int(x * Z), int(y * Z)))
    s.dot("moon", 4, *[(int(x * Z), int(y * Z)) for x, y in (ax(18.6, 1.3), ax(20.6, -1.4), ax(22.9, 1.0), ax(23.4, -0.9))])
    for k in (-1, 1):
        s.stroke([ax(10.6, 0.5 * k), ax(11.6, 2.0 * k), ax(14.0, 2.9 * k)], lambda a, L: lerp([(0, 1.0), (L, 0.3)], a), "star", round_(5, 2))
    s.stroke([ax(17.4, -7.6), ax(12.2, -7.0), ax(8.8, -3.4), ax(8.2, 0), ax(8.8, 3.4), ax(12.2, 7.0), ax(17.4, 7.6)],
             lambda a, L: lerp([(0, 0.3), (L * 0.22, 1.6), (L * 0.5, 2.5), (L * 0.78, 1.6), (L, 0.3)], a), "star", round_(6, 2))
    s.pen([ax(14.0, -7.2), ax(9.6, -4.2), ax(8.3, 0), ax(9.6, 4.2), ax(14.0, 7.2)], "star", 1, only={"star"})
    for k in (-1, 1):
        s.blob(*ax(17.0, 7.7 * k), 1.2, 1.2, "moon", 6, 1)
        s.blob(*ax(9.0, 4.2 * k), 0.75, 0.75, "moon", 6, 3, line=False)
    s.gem(*ax(11.6), 1.9, "moon", "star", 0.8)
    return s.art(kind="sword", thick={"moon": 3.2, "night": 3.0, "sky": 1.1}, size=1.4, grip=ax(5.6))


# ---------- оружие из руд ----------

@weapon("luminite_dagger")
def kris():
    """Крис: волнистый клинок-лист со светящейся жилкой, гарда — две завитые ветви с листьями, у пяты — друза люминита."""
    s = Sprite()
    s.stroke([ax(5), ax(10.6)], 1.45, "teal", twist(1.9, 6, 2), curve=False)
    for k in (-1, 1):
        s.feather([ax(5.0, 0.4 * k), ax(3.8, 1.9 * k), ax(1.9, 1.5 * k)], 1.0, "teal", 6, 3)
    s.gem(*ax(3.6), 1.5, "mintglow", "teal", 0.6)
    wave = [ax(11.4), ax(14.6, -1.5), ax(17.9, 1.4), ax(21.1, -1.3), ax(24.2, 0.9), ax(29.2, -0.2)]
    s.stroke(wave, lambda a, L: lerp([(0, 2.9), (3, 3.5), (9, 3.2), (15, 2.7), (L - 4, 1.6), (L, 0.3)], a), "mint", forged(0.0, 7.0, 0.7))
    s.stroke(wave[:-1], lambda a, L: lerp([(0, 0.75), (L, 0.35)], a), "mintglow", fade(6, 3), line=False)
    for t, off, k in ((14.4, -1.4, -1), (16.6, 0.6, 1), (18.6, 1.0, -1), (20.4, -0.9, 1), (22.6, -0.3, -1)):      # боковые жилки листа
        s.pen([ax(t, off), ax(t + 1.7, off + 1.9 * k)], "mintglow", lambda k_: 3 - 2 * k_, only={"mint"}, curve=False)
    for k in (-1, 1):
        hi, lo = (6, 3) if k < 0 else (5, 2)
        s.stroke([ax(10.2, 0.8 * k), ax(9.0, 3.4 * k), ax(9.4, 6.0 * k), ax(11.6, 7.0 * k)], lambda a, L: lerp([(0, 1.5), (L, 0.6)], a), "teal", round_(hi, lo))
        s.stroke([ax(10.6, 1.4 * k), ax(10.8, 5.0 * k), ax(13.4, 7.8 * k), ax(18.4, 8.0 * k)], lambda a, L: lerp([(0, 0.7), (L * 0.45, 2.3), (L * 0.75, 1.6), (L, 0.2)], a), "mint",
                 lambda q, a, L, k=k: (5 if q < -0.1 else 3) - (1 if k > 0 else 0) + (1 if (a + abs(q) * 1.6) % 2.4 < 0.7 else 0))
        s.stroke([ax(11.6, 1.6 * k), ax(14.4, 3.4 * k)], lambda a, L: lerp([(0, 1.0), (L * 0.6, 0.85), (L, 0.1)], a), "mintglow", lambda q, a, L: 5 if q < 0 else 2, curve=False)
    s.gem(*ax(10.8), 1.75, "mintglow", "teal", 0.7)
    return s.art(kind="dagger", thick={"teal": 3.0, "mintglow": 2.8}, size=1.1, grip=ax(8.0))


@weapon("storm_quartz_spear")
def partisan():
    """Партизан бури: гранёное кварцевое перо, внутри ветвится молния; медные крылья с насечкой, под ними медная катушка."""
    s = Sprite()
    s.stroke([ax(1), ax(17.0)], 1.45, "storm", round_(6, 1), curve=False)
    for t in (4.0, 11.0):                                         # врезные медные пояски и кожа между ними
        s.stroke([ax(t), ax(t + 0.7)], 1.8, "copper", round_(6, 2), line=False, curve=False)
    s.stroke([ax(-0.4), ax(2.6)], lambda a, L: lerp([(0, 0.4), (1.4, 2.0), (3, 2.0)], a), "copper", round_(6, 2), curve=False)
    s.stroke([ax(16.0), ax(30.9)], lambda a, L: lerp([(0, 1.6), (3.6, 4.5), (6.0, 4.6), (12.4, 2.0), (14.8, 0.4)], a), "quartz", facet(3.6, 2), curve=False)
    s.stroke([ax(16.0), ax(30.9)], lambda a, L: lerp([(0, 1.6), (3.6, 4.5), (6.0, 4.6), (12.4, 2.0), (14.8, 0.4)], a), "quartz",
             lambda q, a, L: 6 if q < 0 else 5, line=False, only={"quartz"}, curve=False, cut=lambda a, q, e: not (0.66 < abs(q) < 0.82))
    s.stroke([ax(17.0), ax(27.6)], lambda a, L: lerp([(0, 0.6), (2.6, 2.6), (5.0, 2.6), (L, 0.4)], a), "slot", lambda q, a, L: 3.4 - 1.2 * q, line=False, curve=False)
    bolt = [ax(16.8, 0.2), ax(18.8, -1.2), ax(19.8, 0.9), ax(22.0, -0.7), ax(23.0, 0.7), ax(26.4, -0.1), ax(28.6, 0)]
    s.pen(bolt, "volt", lambda k: 6 - 2.4 * k, curve=False)
    s.pen([ax(19.8, 0.9), ax(21.4, 1.9)], "volt", 3, curve=False)
    s.pen([ax(18.8, -1.2), ax(20.6, -2.0)], "volt", 3, curve=False)
    for k in (-1, 1):
        hi, lo = (6, 3) if k < 0 else (5, 2)
        s.feather([ax(13.8, 0.6 * k), ax(12.4, 3.4 * k), ax(13.0, 6.0 * k), ax(15.4, 7.4 * k)], 1.2, "copper", hi, lo)
        s.stroke([ax(15.0, 0.4 * k), ax(14.6, 4.2 * k), ax(16.8, 7.4 * k), ax(21.6, 8.2 * k)], lambda a, L: lerp([(0, 1.9), (6, 1.9), (L, 0.3)], a), "copper", round_(hi, lo))
        s.pen([ax(15.2, 2.0 * k), ax(15.4, 4.8 * k), ax(17.2, 6.8 * k), ax(19.6, 7.6 * k)], "copper", 1 if k < 0 else 5, only={"copper"})
    s.stroke([ax(11.6), ax(15.6)], 1.95, "copper", twist(1.35, 6, 2), curve=False)
    s.gem(*ax(15.2), 1.55, "volt", "copper", 0.8)
    return s.art(kind="spear", thick={"copper": 3.4, "storm": 3.0, "volt": 2.4, "slot": 1.2}, size=1.45, grip=ax(7.6), long=9, low=0.5, cut=(5.4, 10.0))


@weapon("blightglass_scythe")
def reaper():
    """Коса жнеца: огромное лезвие из скверностекла в сколах и трещинах, шипы на обухе; держит его костяная лапа, древко —
    позвонки и жилы, внизу — крюк."""
    s = Sprite()
    s.stroke([ax(1, 0.4), ax(8, -0.5), ax(16, 0.5), ax(26)], 1.45, "husk", twist(3.4, 6, 2))
    for t, off in ((3.4, 0.2), (12.0, 0.0), (17.6, 0.6)):         # позвонки на древке
        s.stroke([ax(t, off), ax(t + 1.5, off)], 1.95, "ivory", round_(6, 1), curve=False)
        s.stroke([ax(t + 0.4, off - 1.6), ax(t - 0.4, off - 3.0)], lambda a, L: 0.75 - 0.25 * a, "ivory", round_(6, 3), curve=False)
    s.stroke([ax(1.6, 0.2), ax(-0.2, 0.3)], lambda a, L: lerp([(0, 2.0), (L, 0.8)], a), "ivory", round_(6, 2), curve=False)
    back = [(27.8, 6.2), (21.0, 2.6), (13.0, 2.8), (6.0, 7.4), (2.0, 16.4)]
    prof = lambda a, L: (lerp([(0, 3.4), (7, 4.9), (16, 3.8), (L - 5, 1.9), (L, 0.1)], a), 0.9)
    for pts in ([(22.0, 3.0), (19.6, 0.4), (17.4, 0.2), (18.4, 2.8)], [(15.4, 2.6), (12.0, 0.2), (9.6, 0.6), (11.4, 3.4)], [(8.6, 5.2), (5.4, 4.2), (3.4, 5.6), (6.2, 7.4)]):
        s.poly(pts, "blight", lambda x, y: 5 if (x + y) % 3 < 1.4 else 3)
    s.stroke(back, prof, "blight", facet(3.8, 1))
    s.stroke(back, prof, "blightglow", lambda q, a, L: 6 if q < -0.9 else 4 if q < -0.8 else 2, line=False, only={"blight"},
             cut=lambda a, q, e: q > -0.7 + 0.08 * math.sin(a * 2.3) or a < 2)
    s.pen([(24.6, 3.6), (18.6, 1.9), (12.4, 2.3), (6.4, 6.6), (4.0, 10.6)], "blight", 6, only={"blight"})
    for pts in ([(21.4, 3.4), (20.4, 5.2), (21.0, 6.6)], [(16.0, 2.8), (15.4, 4.6), (13.8, 5.6)], [(10.4, 4.4), (10.2, 6.2)], [(6.6, 7.4), (6.8, 9.4), (5.8, 10.6)]):
        s.pen(pts, "blightglow", lambda k: 1 + 4 * k, only={"blight"}, curve=False)
    s.stroke([(23.4, 9.0), (28.6, 3.4)], 1.9, "ivory", round_(6, 1), curve=False)
    for pts in ([(27.6, 5.6), (25.0, 3.0), (21.8, 3.8), (21.2, 5.6)], [(26.4, 7.0), (23.8, 5.2), (21.4, 6.8), (21.6, 8.2)], [(28.4, 4.6), (28.4, 1.8), (25.4, 0.9), (23.8, 2.2)]):   # пальцы лапы
        s.stroke(pts, lambda a, L: lerp([(0, 1.1), (L * 0.6, 0.85), (L, 0.2)], a), "ivory", round_(6, 2))
    s.stroke([(27.8, 4.8), (30.6, 5.0), (31.2, 9.4)], lambda a, L: lerp([(0, 1.4), (L, 0.3)], a), "ivory", round_(6, 2))
    s.gem(26.7, 5.7, 1.35, "blightglow", "ivory", 0.6)
    return s.art(kind="scythe", thick={"ivory": 3.4, "husk": 2.6, "blightglow": 1.9}, size=1.5, grip=ax(7.4, -0.3), long=5, low=0.3, cut=(5.6, 9.6))


@weapon("ash_iron_hammer")
def greathammer():
    """Большой молот: кованый боёк с накладными плитами и щеками, внутри — горн; трещины лавы, жабры-отдушины, шип сверху."""
    s = Sprite()
    s.stroke([ax(1), ax(18)], 1.45, "wood", round_(6, 1), curve=False)
    s.stroke([ax(3.6), ax(10.4)], 1.55, "lash", twist(2.0, 6, 2), curve=False)
    for t in (3.2, 10.6):
        s.stroke([ax(t), ax(t + 0.7)], 1.95, "ash", round_(6, 3), line=False, curve=False)
    s.stroke([ax(-0.4), ax(2.8)], lambda a, L: lerp([(0, 0.8), (1.4, 2.3), (3.2, 2.3)], a), "ash", round_(6, 2), curve=False)
    s.stroke([ax(25.6), ax(30.8)], lambda a, L: lerp([(0, 3.2), (2.2, 2.4), (L, 0.2)], a), "ash", round_(6, 2), curve=False)
    s.stroke([ax(12.4), ax(16.4)], lambda a, L: lerp([(0, 1.8), (L, 3.2)], a), "ash", round_(6, 1), curve=False)
    head = [ax(15.4, -5.0), ax(14.2, -6.0), ax(14.2, -8.8), ax(27.2, -8.8), ax(27.2, -6.0), ax(26.2, -5.0), ax(26.2, 5.0), ax(27.2, 6.0), ax(27.2, 8.8),
            ax(14.2, 8.8), ax(14.2, 6.0), ax(15.4, 5.0)]
    ot = lambda x, y: ((x + y - N) * R2, (x - y + N - 1) / 2)

    def iron(x, y):
        off, t = ot(x, y)
        v = 3.4 - off * 0.13 + (0.9 if t > 25.4 else 0) - (0.9 if t < 17.0 else 0)
        return v + (0.8 if (int(x * 1.1) * 7 + int(y * 1.1) * 13) % 7 == 0 else 0) - (0.7 if (int(x * 1.3) * 5 + int(y * 1.3) * 11) % 9 == 0 else 0)
    s.poly(head, "ash", iron)
    for k in (-1, 1):                                             # щека бойка: фаска, шов и насечка-скол
        s.stroke([ax(15.0, 5.6 * k), ax(26.6, 5.6 * k)], 0.36, "ash", flat(0), line=False, curve=False, only={"ash"})
        s.stroke([ax(14.6, 6.25 * k), ax(27.0, 6.25 * k)], 0.36, "ash", flat(6 if k < 0 else 5), line=False, curve=False, only={"ash"})
        s.stroke([ax(14.4, 8.1 * k), ax(27.2, 8.1 * k)], 0.5, "ash", flat(6 if k < 0 else 4), line=False, curve=False, only={"ash"})
        s.pen([ax(18.0, 8.6 * k), ax(18.8, 7.4 * k), ax(20.0, 8.0 * k)], "ash", 1, only={"ash"}, curve=False)
        s.pen([ax(23.4, 6.4 * k), ax(24.2, 7.6 * k), ax(23.8, 8.6 * k)], "ash", 1, only={"ash"}, curve=False)
    mid = ax(20.6)
    ring = [(mid[0] + 4.1 * math.cos(i * math.pi / 4 + 0.39), mid[1] + 4.1 * math.sin(i * math.pi / 4 + 0.39)) for i in range(8)]
    s.poly(ring, "ash", lambda x, y: 5.6 - 0.5 * (x + y - mid[0] - mid[1]) * 0.8, line=(6, 0))
    s.blob(*mid, 3.0, 3.0, "ash", 1, 0, line=False)
    s.blob(*mid, 2.65, 2.65, "lava", 6, 1, line=False)
    s.pen([(mid[0] - 1.9, mid[1] + 0.9), (mid[0] - 0.4, mid[1] + 0.2), (mid[0] + 0.5, mid[1] + 1.4), (mid[0] + 1.7, mid[1] + 0.8)], "lava", 0, curve=False)   # корка на лаве
    s.pen([(mid[0] + 0.6, mid[1] - 2.2), (mid[0] + 0.9, mid[1] - 0.9), (mid[0] + 2.2, mid[1] - 0.6)], "lava", 1, curve=False)
    for pts in ([ax(20.4, -3.9), ax(19.0, -5.0), ax(19.8, -6.4), ax(18.4, -8.4)], [ax(23.2, -3.0), ax(24.6, -4.2), ax(24.2, -5.4)], [ax(20.0, 3.9), ax(21.2, 5.2), ax(20.2, 6.6), ax(21.0, 8.4)],
                [ax(23.2, 2.8), ax(24.8, 3.2)], [ax(17.6, -3.0), ax(16.6, -4.4)], [ax(17.4, 2.6), ax(16.2, 4.2)]):
        s.pen(pts, "lava", lambda k: 5 - 3.2 * k, only={"ash"}, curve=False)
        s.pen([(x + 0.7, y) for x, y in pts], "ash", 0, only={"ash"}, curve=False)
    return s.art(kind="hammer", thick={"ash": 9.0, "lava": 9.6, "wood": 2.8, "lash": 3.2}, size=1.4, grip=ax(6.0), long=3, low=0.2, cut=(5.0, 9.0))


@weapon("prismatite_bow")
def wingbow():
    """Крылатый лук: перья из призматита в два ряда, гравировка по плечам, завитые кончики, гранёный камень у рукояти."""
    s = Sprite()
    limb = [(30.4, 6.6), (30.0, 3.8), (27.0, 2.4), (22.0, 3.6), (14.6, 7.0), (9.8, 9.8), (7.0, 14.6), (3.6, 22.0), (2.4, 27.0), (3.8, 30.0), (6.6, 30.4)]
    back = (([(24.6, 3.4), (21.6, 0.6)], "aqua", 5), ([(18.0, 5.6), (13.0, 0.4)], "aqua", 6), ([(13.4, 8.4), (5.6, 1.6)], "aqua", 5),
            ([(8.4, 13.4), (1.6, 5.6)], "aqua", 4), ([(5.6, 18.0), (0.4, 13.0)], "aqua", 4), ([(3.4, 24.6), (0.6, 21.6)], "aqua", 3))
    front = (([(21.0, 4.6), (17.4, 1.4)], "pink", 6), ([(15.6, 7.2), (9.6, 1.6)], "pink", 6), ([(11.4, 10.6), (3.0, 3.0)], "pink", 6),
             ([(7.2, 15.6), (1.6, 9.6)], "pink", 5), ([(4.6, 21.0), (1.4, 17.4)], "pink", 5))
    for pts, mat, hi in back + front:
        s.stroke(pts, lambda a, L: lerp([(0, 1.5), (L * 0.55, 1.75), (L, 0.2)], a), mat, lambda q, a, L, hi=hi: hi - (2.4 if q > 0.1 else 0) - (0.8 if a < 2.4 else 0), curve=False)
    s.stroke(limb, lambda a, L: lerp([(0, 0.4), (3, 0.9), (7, 1.3), (L * 0.36, 1.8), (L * 0.5, 2.0), (L * 0.64, 1.8), (L - 7, 1.3), (L - 3, 0.9), (L, 0.4)], a), "prism", round_(1, 6))
    s.pen(limb[2:5] + [(12.2, 8.6)], "prism", 1, only={"prism"})
    s.pen([(8.6, 12.2)] + limb[6:9], "prism", 1, only={"prism"})
    s.stroke([(14.0, 7.6), (7.6, 14.0)], 1.65, "night", rhombs(2.4, 6, 2))
    for p in ((14.4, 7.3), (7.3, 14.4)):
        s.blob(*p, 1.5, 1.5, "gold", 6, 2)
    s.gem(10.0, 10.0, 1.5, "pink", "gold", 0.6)
    return s.art(kind="bow", thick={"prism": 2.8, "night": 3.2, "pink": 2.6, "aqua": 1.8, "gold": 3.4}, size=1.3, tips=((45, 10), (10, 45)), grip=(10.2, 10.2))


# ---------- трофеи боссов ----------

@weapon("threshold_spear")
def gateglaive():
    """Глефа Порога: каменные рога арки в трещинах, где тлеет огонь врат, держат широкое слоистое лезвие; над обухом парит
    отколотый камень свода."""
    s = Sprite()
    s.stroke([ax(1), ax(13)], 1.45, "night", twist(3.0, 6, 3), curve=False)
    for t in (4.2, 10.2):
        s.stroke([ax(t), ax(t + 0.8)], 1.9, "stone", round_(6, 2), line=False, curve=False)
    s.stroke([ax(-0.4), ax(2.8)], lambda a, L: lerp([(0, 0.5), (1.8, 2.2), (3.2, 2.2)], a), "stone", round_(6, 2), curve=False)
    s.poly([ax(17.0, -0.4), ax(22.0, -4.4), ax(27.6, -8.2), ax(26.4, -4.0), ax(27.4, -1.0)], "gate", lambda x, y: 4 if (x * 1.3 + y) % 4 < 1.6 else 2)
    edge = [ax(13.2, 0.6), ax(19, 2.0), ax(25, 1.2), ax(31.2, -3.6)]
    prof = lambda a, L: (lerp([(0, 1.6), (6, 2.7), (14, 2.5), (L, 0.3)], a), lerp([(0, 1.8), (7, 4.2), (15, 3.4), (L, 0.3)], a))
    s.stroke(edge, prof, "gate", lambda q, a, L: (5 if q < -0.55 else 3 if q < 0.0 else 2 if q < 0.36 else 4 if q < 0.8 else 6) + (1 if (a - q * 2.2) % 5.2 < 1.2 else 0))
    s.pen([ax(15.4, 0.4), ax(19.6, 1.1), ax(24.6, 0.3), ax(29.4, -2.6)], "gate", lambda k: 6 if k < 0.7 else 4, only={"gate"})
    for a, b, c in ((ax(18.0, 1.4), ax(19.4, 2.9), ax(19.2, 4.6)), (ax(22.0, 0.9), ax(23.2, 2.2), ax(22.8, 3.8)), (ax(21.2, 0.7), ax(22.0, -1.0), ax(24.2, -2.6))):
        s.pen([a, b, c], "gate", lambda k: 0 if k < 0.6 else 1, only={"gate"}, curve=False)
    s.stroke([ax(20.2, -8.6), ax(15.4, -7.2), ax(12.2, -3.4), ax(11.8, 0), ax(12.2, 3.4), ax(15.4, 7.2), ax(20.2, 8.6)],
             lambda a, L: lerp([(0, 0.5), (L * 0.25, 2.1), (L * 0.5, 2.8), (L * 0.75, 2.1), (L, 0.5)], a), "stone",
             lambda q, a, L: 5.6 - 1.9 * (q + 1) - (1 if (a * 0.9 + q * 0.7) % 3.6 < 0.5 else 0))
    for k in (-1, 1):
        s.pen([ax(12.0, 3.0 * k), ax(13.4, 4.6 * k), ax(13.4, 5.8 * k), ax(15.6, 6.8 * k), ax(17.0, 8.0 * k)], "gate", lambda t: 5 - 3 * t, only={"stone"}, curve=False)
    s.tag = "keystone"
    s.poly([ax(18.4, -5.2), ax(20.4, -5.0), ax(20.2, -6.6), ax(18.8, -6.8)], "stone", 4)
    s.tag = None
    s.gem(*ax(12.9), 1.9, "gate", "stone", 0.95)
    return s.art(kind="spear", thick={"stone": 3.9, "night": 2.8}, size=1.5, grip=ax(6.8), long=9, low=0.45, cut=(5.4, 9.6))


@weapon("jelly_whip")
def tentacle():
    """Хлыст-щупальце: полупрозрачный студень с пузырьками, ряд присосок по внутренней стороне, завиток светится мятой;
    рукоять — лента в золотой оправе с короной."""
    s = Sprite()
    body = [(9.0, 25.0), (13.6, 26.4), (17.6, 23.0), (15.2, 18.6), (12.6, 14.4), (15.8, 10.4), (21.0, 11.0), (25.6, 9.4), (28.6, 5.0), (25.4, 1.7), (21.8, 3.8), (23.2, 6.6), (25.0, 5.6)]
    wide = lambda a, L: lerp([(0, 2.8), (L * 0.3, 2.7), (L * 0.6, 2.05), (L * 0.85, 1.35), (L, 0.45)], a)
    s.stroke(body, wide, "jelly", lambda q, a, L: 6 if -0.62 < q < -0.36 and a % 6 < 4.2 else 5 if q < -0.2 else 3 if q < 0.5 else 4)
    s.stroke(body, wide, "mintglow", lambda q, a, L: 5.4 - 1.8 * (q + 1), line=False, only={"jelly"}, cut=lambda a, q, e: a < 38.0 + 1.6 * math.sin(e * 4) or abs(q) > 0.8)
    path, a = smooth(body), 0.0                                   # присоски: светлая чашечка с тёмной серединой, к концу мельче
    nxt = 3.4
    for (x0, y0), (x1, y1) in zip(path, path[1:]):
        a += math.hypot(x1 - x0, y1 - y0)
        if a >= nxt and a < 37:
            d = math.hypot(x1 - x0, y1 - y0)
            nx, ny = -(y1 - y0) / d, (x1 - x0) / d
            r = 0.95 - 0.012 * a
            s.blob(x0 + nx * 1.25 * (1 - a / 70), y0 + ny * 1.25 * (1 - a / 70), r, r, "jelly", 6, 5, line=False, only={"jelly"})
            s.dot("jelly", 1, (int((x0 + nx * 1.3) * Z), int((y0 + ny * 1.3) * Z)))
            nxt += 3.1 - 0.02 * a
    for x, y in ((14.0, 25.2), (16.9, 21.2), (13.4, 15.2), (18.6, 10.0)):        # пузырьки
        s.dot("jelly", 6, (int(x * Z), int(y * Z)))
    s.tag = "hilt"
    s.stroke([(3.4, 28.6), (8.4, 25.6)], 1.75, "ribbon", rhombs(2.2, 6, 2), curve=False)
    s.gem(2.5, 29.5, 1.45, "mintglow", "gold", 0.9)
    for pts in ([(8.4, 23.0), (10.4, 20.8), (12.0, 20.4)], [(12.0, 26.6), (14.2, 28.6), (14.6, 30.2)], [(11.0, 23.6), (13.2, 22.4), (14.4, 21.4)]):   # зубцы короны держат студень
        s.stroke(pts, lambda a, L: lerp([(0, 1.3), (L, 0.2)], a), "gold", round_(6, 2))
    s.gem(9.6, 25.4, 1.85, "mintglow", "gold", 1.0)
    return s.art(kind="whip", thick={"gold": 3.6, "jelly": 3.0, "ribbon": 3.0, "mintglow": 3.0}, size=1.4, grip=(6.0, 27.0))


@weapon("toll_flail")
def bellflail():
    """Кистень-колокол: колокол с короной-ушком, чеканным поясом рун и волнами звона по юбке, на витой рукояти — перо-серьга."""
    s = Sprite()
    s.stroke([ax(1), ax(12.4)], 1.45, "blue", rhombs(2.4, 6, 3), curve=False)
    s.gem(*ax(1.5), 1.45, "core", "gold", 0.95)
    for t in (4.0, 10.4):
        s.stroke([ax(t), ax(t + 0.8)], 1.9, "gold", round_(6, 2), curve=False, line=False)
    s.stroke([ax(11.4), ax(14.9)], lambda a, L: lerp([(0, 1.7), (0.8, 2.5), (2.0, 1.7), (L, 1.0)], a), "gold", round_(6, 1), curve=False)
    s.tag = "chain"
    links = [(15.2, 16.0), (14.7, 13.6), (15.0, 11.2), (16.0, 9.0), (17.6, 7.2), (19.8, 6.0), (22.2, 5.4)]
    for i, (x, y) in enumerate(links):                            # звенья: плашмя (овал с просветом) и ребром через одно
        (px, py), (qx, qy) = links[max(0, i - 1)], links[min(len(links) - 1, i + 1)]
        d = math.hypot(qx - px, qy - py)
        dx, dy = (qx - px) / d, (qy - py) / d
        if i % 2:
            s.pen([(x - dx * 1.5, y - dy * 1.5), (x + dx * 1.5, y + dy * 1.5)], "chain", lambda k: 6 if k < 0.5 else 3, curve=False)
        else:
            s.stroke([(x - dx * 0.9, y - dy * 0.9), (x + dx * 0.9, y + dy * 0.9)], 0.95, "chain", flat(4), line=(6, 1), curve=False)
            s.erase((int(x * Z), int(y * Z)))
    s.tag = "bell"
    top, x = 6.4, 24.0
    prof = lambda a: lerp([(0, 1.6), (1.2, 2.6), (2.6, 3.9), (4.6, 4.7), (9.0, 5.1), (11.4, 5.8), (13.4, 7.4), (14.6, 7.8), (15.2, 7.6)], a)

    def bronze(q, a, L):                                          # ход мазка вниз: q > 0 — слева, у света
        v = 2 if q > 0.86 else 4 if q > 0.66 else 6 if q > 0.44 else 5 if q > 0.2 else 4 if q > -0.2 else 3 if q > -0.62 else 2 if q > -0.86 else 3
        return v
    s.stroke([(x, top - 1.6), (x, top - 0.6)], 1.2, "gold", round_(2, 6), curve=False)                  # ушко
    s.stroke([(x, top), (x, top + 15.2)], lambda a, L: prof(a), "bell", bronze)
    for y0, d in ((3.0, -2), (3.7, 1), (6.4, 1), (10.2, 1), (12.6, -2), (13.3, 1)):                       # чеканка: тень и свет пояска
        r = int((top + y0) * Z)
        for c in range(M):
            if s.px.get((c, r), ("", 0))[0] == "bell":
                s.dot("bell", max(1, min(6, s.px[c, r][1] + d)), (c, r))
    s.stroke([(x - 8, top + 8.3), (x + 8, top + 8.3)], 1.55, "bell", flat(1), line=False, only={"bell"}, curve=False)
    for i, dx in enumerate((-3.9, -1.7, 0.6, 2.9)):               # знаки пояса: волна, луна, капля, волна
        cx, cy = int((x + dx) * Z), int((top + 8.3) * Z)
        shape = (((0, 0), (1, -1), (2, 0)), ((0, -1), (0, 0), (1, 1)), ((0, 1), (1, 0), (1, -1)), ((0, 0), (1, 1), (2, 0)))[i]
        s.put({(cx + a, cy + b): 6 - i * 0.6 for a, b in shape}, "core", False, {"bell"})
    s.pen([(18.6, top + 11.7), (20.2, top + 11.0), (21.8, top + 11.7), (23.6, top + 11.0), (25.4, top + 11.7), (27.0, top + 11.0), (29.0, top + 11.7)], "bell", 1, only={"bell"})
    s.gem(x, top + 16.6, 1.7, "gold", None)
    s.tag = None
    return s.art(kind="flail", thick={"gold": 3.8, "chain": 2.0, "blue": 3.0}, puff=(("bell", "core"), 4.0, 1.5, 11.5), size=1.4, grip=ax(4.0))


@weapon("needle_rapier")
def rapier():
    """Рапира Ткача: гранёная игла с ушком, по ней вьётся светящаяся нить; гарда — корзина из четырёх золотых дуг, в ней
    катушка с нитью."""
    s = Sprite()
    s.stroke([ax(3), ax(7.8)], 1.45, "void", twist(1.7, 6, 3), curve=False)
    s.stroke([ax(8.6), ax(31.1)], lambda a, L: lerp([(0, 2.3), (4.6, 2.4), (6.4, 1.6), (18.0, 1.35), (L, 0.3)], a), "needle",
             lambda q, a, L: 6 if q < -0.3 else 5 if q < 0.05 else 2 if q < 0.45 else 4, curve=False)
    s.pen([ax(11.4, 0.2), ax(14.0, 0.2)], "thread", 0, curve=False)                                     # ушко
    s.pen([ax(11.6, -0.5), ax(13.8, -0.5)], "thread", 1, curve=False)
    for i, t in enumerate((14.6, 17.4, 20.2, 23.0, 25.6)):        # виток нити: спереди ярко, петля сбоку от клинка
        w = 2.0 - 0.2 * i
        s.pen([ax(t - 0.2, w), ax(t + 0.4, w * 0.4), ax(t + 1.6, -w * 0.5), ax(t + 1.8, -w)], "thread", lambda k: 5 - 3 * k)
    s.stroke([ax(8.0, 1.6), ax(9.6, 1.6)], 0.1, "gold", flat(4), curve=False)
    for pts, w in (([ax(9.0, 6.4), ax(6.4, 6.9), ax(3.6, 4.8), ax(2.0, 1.2)], 0.85), ([ax(8.4, 3.6), ax(6.0, 4.4), ax(4.0, 3.0), ax(2.8, 1.0)], 0.6),
                   ([ax(9.2, -5.2), ax(6.4, -5.6), ax(3.8, -3.8), ax(2.2, -1.0)], 0.75)):
        s.stroke(pts, w, "gold", round_(6, 2), line=(4, 1))
    s.gem(*ax(1.9), 1.4, "thread", "gold", 0.9)
    s.stroke([ax(13.4, -7.8), ax(10.4, -6.6), ax(8.6, -3.2), ax(8.3, 0), ax(8.6, 3.2), ax(10.0, 6.6), ax(12.6, 8.0)],
             lambda a, L: lerp([(0, 0.35), (L * 0.22, 1.5), (L * 0.5, 2.6), (L * 0.78, 1.7), (L, 0.4)], a), "gold", round_(6, 2))
    for k in (-1, 1):
        s.pen([ax(8.8, 1.6 * k), ax(9.2, 4.0 * k), ax(10.8, 6.4 * k)], "gold", 1, only={"gold"})
        s.feather([ax(9.6, 1.4 * k), ax(11.4, 2.4 * k), ax(13.6, 2.6 * k)], 0.95, "gold", 6, 3)
    s.gem(*ax(9.1), 1.6, "thread", "gold", 0.7)
    return s.art(kind="rapier", thick={"gold": 3.4, "thread": 2.6, "void": 2.8}, size=1.45, grip=ax(5.2))


@weapon("swarm_scepter")
def scepter():
    """Скипетр Королевы Улья: булава — сотовая голова с мёдом в венце из восковых лепестков, с неё стекает мёд, у ворота —
    крылья и янтарная капля."""
    s = Sprite()
    s.stroke([ax(1.4), ax(17)], 1.5, "husk", twist(2.6, 6, 2), curve=False)
    s.gem(*ax(1.8), 1.5, "honey", "bell", 1.0)
    for t in (5.0, 10.0):
        s.stroke([ax(t), ax(t + 0.8)], 1.95, "bell", round_(6, 2), curve=False, line=False)
    for off, t1 in ((-6.2, 27.0), (6.2, 27.0), (0, 31.2), (-3.6, 29.8), (3.6, 29.8)):                   # венец: лепестки в два ряда
        s.stroke([ax(21.0, off * 0.7), ax(t1, off * 1.4)], lambda a, L: lerp([(0, 2.0), (L * 0.55, 2.1), (L, 0.3)], a), "needle", round_(6, 2), curve=False)
        s.pen([ax(24.0, off * 0.98), ax(t1 - 1.4, off * 1.3)], "needle", 2, only={"needle"}, curve=False)
    hx, hy = 21.0, 11.0
    s.blob(hx, hy, 7.5, 7.5, "bell", 3, 0)
    cells = {}                                                    # семь шестиугольных ячеек цветком: тёмное дно, мёд, блик
    for i in range(7):
        a = (i - 1) * math.pi / 3 + 0.26
        r = 4.5 if i else 0.0
        cx, cy = hx + r * math.cos(a), hy + r * math.sin(a)
        for y0 in range(M):
            for x0 in range(M):
                x, y = (x0 + 0.5) / Z - cx, (y0 + 0.5) / Z - cy
                h = max(abs(x * math.cos(t) + y * math.sin(t)) for t in (0.26, 0.26 + math.pi / 3, 0.26 + 2 * math.pi / 3))
                if h < 1.9:
                    v = 4.0 - 0.7 * (x + y) - 0.1 * (cx - hx + cy - hy)
                    cells[x0, y0] = (0.6 if x + y < 0 else v + 1) if h > 1.42 else 6 if x + y < -1.1 else v
    s.put(cells, "honey", line=False)
    for x, y, h in ((17.0, 17.0, 3.2), (24.6, 17.2, 4.4), (27.4, 14.6, 2.6)):                           # потёки мёда
        s.stroke([(x, y - 1.5), (x, y + h)], lambda a, L: lerp([(0, 0.6), (L - 1.4, 0.65), (L - 0.5, 1.0), (L, 0.7)], a), "honey", round_(3, 6), line=(5, 1), curve=False)
    for k in (-1, 1):                                             # чашелистики обнимают голову снизу, под ними — крылья
        hi, lo = (6, 3) if k < 0 else (5, 2)
        s.stroke([ax(12.6, 0.8 * k), ax(10.8, 4.0 * k), ax(11.0, 7.4 * k), ax(13.0, 9.8 * k)], lambda a, L: lerp([(0, 0.6), (L * 0.6, 1.9), (L, 0.5)], a), "aqua",
                 lambda q, a, L: 5 if abs(q) < 0.3 else 4)
        s.pen([ax(12.2, 1.4 * k), ax(11.0, 4.6 * k), ax(12.0, 8.4 * k)], "aqua", 2, only={"aqua"})
        s.stroke([ax(14.0, 0.6 * k), ax(13.8, 4.4 * k), ax(16.2, 7.6 * k), ax(20.8, 8.9 * k)], lambda a, L: lerp([(0, 1.9), (5, 2.2), (L, 0.3)], a), "needle", round_(hi, lo))
        s.pen([ax(14.4, 2.0 * k), ax(14.6, 4.8 * k), ax(17.0, 7.4 * k)], "needle", 2, only={"needle"})
    s.stroke([ax(12.2), ax(15.2)], lambda a, L: 1.6 + 0.35 * a, "bell", round_(6, 1), curve=False)
    s.gem(*ax(14.0), 1.05, "honey", None)
    return s.art(kind="hammer", thick={"ivory": 3.0, "husk": 2.9, "needle": 2.6, "aqua": 0.9}, puff=(("bell", "honey"), 3.2, 1.4, 9.5), size=1.35, grip=ax(5.4))


def sheet(path, names=None, s=10, cols=4, bg=(139, 139, 139)):
    """Лист для просмотра: крупно и в размер значка."""
    from PIL import Image, ImageDraw
    names = names or list(ART)
    cell = M * s + 44
    o = Image.new("RGB", (cols * cell, -(-len(names) // cols) * (M * s + 14)), bg)
    d = ImageDraw.Draw(o)
    for i, name in enumerate(names):
        a = ART[name]()
        im = Image.new("RGBA", (M, M))
        for r in range(M):
            for c in range(M):
                ch = a["grid"][r][c]
                if ch != ".":
                    v = a["pal"][ch]
                    im.putpixel((c, r), (v >> 16, v >> 8 & 255, v & 255, 255))
        x, y = i % cols * cell, i // cols * (M * s + 14)
        big = im.resize((M * s, M * s), 0)
        o.paste(big, (x, y + 12), big)
        o.paste(im, (x + M * s + 6, y + 12), im)
        d.text((x, y), name, fill=(255, 255, 0))
    o.save(path)


if __name__ == "__main__":
    import sys
    sheet(sys.argv[1], sys.argv[2:] or None)
