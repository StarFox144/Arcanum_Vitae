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

N = 32
R2 = math.sqrt(0.5)

# материалы: семь тонов от контура к блику; оттенок уходит в холод или тепло, а не просто темнеет
MATS = {
    "ether": (0x16283E, 0x2C4C6C, 0x54809E, 0x86B2CA, 0xB4D6E4, 0xDCF0F6, 0xFFFFFF),
    "core": (0x0E6A94, 0x1C9CC8, 0x3CC8EC, 0x6CE4FF, 0x9CF2FF, 0xC8FAFF, 0xFFFFFF),
    "gold": (0x4A240A, 0x7C4412, 0xAE6E1C, 0xD89C2C, 0xF4C648, 0xFFE68A, 0xFFFBD8),
    "blue": (0x0E1630, 0x18264E, 0x243A70, 0x345294, 0x4C70B8, 0x7098D8, 0xA0C4F0),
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


class Sprite:
    def __init__(self):
        self.px, self.part = {}, {}
        self.tag = None

    def put(self, cells, mat, line=True, only=None, over=True):
        """cells: {(c, r): тон}. line — свой контур по краю; only — рисовать лишь поверх этих материалов."""
        for (c, r), v in cells.items():
            if not (0 <= c < N and 0 <= r < N):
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
        for r in range(N):
            for c in range(N):
                x, y = c + 0.5, r + 0.5
                best = None
                for x0, y0, dx, dy, d, a0 in seg:
                    t = (x - x0) * dx + (y - y0) * dy
                    tt = max(0.0, min(d, t))
                    ex, ey = x - x0 - dx * tt, y - y0 - dy * tt
                    e = math.hypot(ex, ey)
                    if best is None or e < best[0] - 1e-9:
                        side = -dy * (x - x0) + dx * (y - y0)       # > 0 — справа от хода (вниз-вправо для оси меча)
                        out = (t < -0.5 and a0 == 0) or (t > d + 0.5 and a0 + d >= full - 1e-6)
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
        for r in range(N):
            for c in range(N):
                x, y = (c + 0.5 - cx) / rx, (r + 0.5 - cy) / ry
                if x * x + y * y <= 1:
                    k = max(0.0, min(1.0, math.hypot(x + 0.42, y + 0.42) / 1.5))
                    cells[c, r] = hi + (lo - hi) * k
        return self.put(cells, mat, line, only)

    def poly(self, pts, mat, shade, line=True, only=None):
        """Многоугольник; shade(x, y) → тон."""
        cells = {}
        for r in range(N):
            for c in range(N):
                x, y, inside = c + 0.5, r + 0.5, False
                for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
                    if (y0 > y) != (y1 > y) and x < (x1 - x0) * (y - y0) / (y1 - y0) + x0:
                        inside = not inside
                if inside:
                    cells[c, r] = shade(x, y) if callable(shade) else shade
        return self.put(cells, mat, line, only)

    def dot(self, mat, tone, *cells):
        for c, r in cells:
            if 0 <= c < N and 0 <= r < N:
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
        grid = [["."] * N for _ in range(N)]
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
    """Клеймор мага: широкий клинок с прорезью, в прорези — эфирный кристалл; гарда — золотые крылья."""
    s = Sprite()
    s.stroke([ax(3), ax(9.5)], 1.45, "blue", wrap(1.9), curve=False)
    s.blob(*ax(2), 2.35, 2.35, "gold", 6, 1)
    s.stroke([ax(10.5), ax(30.6)], lambda a, L: lerp([(0, 4.3), (1.6, 4.3), (2.8, 3.55), (13.4, 3.55), (18.4, 1.5), (19.4, 0.8)], a), "ether",
             steel(0.0), curve=False)
    s.stroke([ax(12.6), ax(24.4)], lambda a, L: lerp([(0, 1.45), (7.8, 1.45), (11.8, 0.1)], a), "blue", flat(1), line=False, curve=False)
    s.stroke([ax(13.0), ax(21.4)], lambda a, L: lerp([(0, 0.75), (6.6, 0.75), (8.0, 0.1)], a), "core", fade(6, 2), line=False, curve=False)
    for k in (-1, 1):
        s.stroke([ax(10.4, 0.6 * k), ax(10.0, 4.4 * k), ax(11.8, 7.6 * k), ax(15.4, 9.0 * k)],
                 lambda a, L: lerp([(0, 1.9), (5, 1.9), (L, 0.5)], a), "gold", round_(6, 3) if k < 0 else round_(5, 2))
        s.stroke([ax(9.8, 2.6 * k), ax(8.2, 6.4 * k)], lambda a, L: 1.6 - 0.2 * a, "gold", flat(3 if k > 0 else 4), over=False)
    s.blob(*ax(11), 2.3, 2.3, "core", 6, 2)
    return s.art(kind="sword", thick={"gold": 3.0, "core": 2.8, "blue": 2.4}, size=1.42, grip=ax(6.4))


@weapon("void_matter_sword")
def katana():
    """Катана Пустоты: изогнутый клинок, разбитый на парящие обломки; светится режущая кромка."""
    s = Sprite()
    s.stroke([ax(1.4, 1.2), ax(4.8, 0.3), ax(9.0)], 1.5, "void", wrap(2.6, 1.0, 5, 3))
    s.stroke([ax(0.4, 1.6), ax(2.0, 1.0)], 1.9, "bone", round_(5, 2), curve=False)
    spine = [ax(9.4, 0.3), ax(16, 1.0), ax(23, 0.0), ax(30.2, -3.4)]
    wide = lambda a: lerp([(0, 2.6), (4, 2.9), (19, 3.1), (25.5, 2.0), (30.2, 0.4)], a)
    gaps = (8.4, 16.0, 22.8)

    def piece(i, name):
        lo, hi = ((-9,) + gaps)[i], (gaps + (99,))[i]
        k = (0.5, -0.35, 0.6, -0.3)

        def out(a, q, e):
            return a < lo + 0.62 + e * k[i] or a > hi - 0.62 + e * k[(i + 1) % 4]
        s.tag = name
        s.stroke(spine, lambda a, L: (wide(a) * 0.8, wide(a)), "void", steel(0.0, 9.0), cut=out)
        s.stroke(spine, lambda a, L: (0.0, wide(a)), "voidglow", lambda q, a, L: 5 if q > 0.8 else 3, line=False, only={"void"},
                 cut=lambda a, q, e: e < wide(a) - 1.35 or out(a, q, e))
    for i, name in enumerate((None, "seg_a", "seg_b", "seg_c")):
        piece(i, name)
    s.tag = None
    s.stroke([ax(8.6, -6.0), ax(9.4, -2.6), ax(9.2, 1.4), ax(10.4, 5.0), ax(14.0, 6.4)], lambda a, L: lerp([(0, 0.6), (4, 1.8), (9, 1.8), (L, 0.5)], a),
             "bone", round_(6, 2))
    s.blob(*ax(9.5), 1.6, 1.6, "voidglow", 6, 3, line=False)
    return s.art(kind="sword", thick={"bone": 3.0, "voidglow": 2.2}, size=1.42, grip=ax(5.4, 0.2))


@weapon("starsilver_sword")
def moonblade():
    """Лунный меч: клинок-лист с ночной сердцевиной в звёздах, гарда — полумесяц, в нём лунный камень."""
    s = Sprite()
    s.stroke([ax(3), ax(8.6)], 1.45, "night", wrap(1.9, 1.0, 5, 3), curve=False)
    s.blob(*ax(2), 2.35, 2.35, "moon", 6, 1)
    s.stroke([ax(11.4), ax(30.6)], lambda a, L: lerp([(0, 2.2), (3.0, 2.2), (8.6, 3.75), (12.4, 3.4), (17.4, 1.5), (18.6, 0.8)], a), "star",
             steel(0.0), curve=False)
    s.stroke([ax(16.4), ax(25.6)], lambda a, L: lerp([(0, 0.8), (1.6, 1.45), (7.4, 1.45), (9.2, 0.8)], a), "night",
             lambda q, a, L: 5 if q < 0 else 4, line=False, curve=False)
    s.dot("moon", 6, (19, 12), (23, 8))
    s.dot("moon", 3, (21, 11))
    s.stroke([ax(16.4, -7.4), ax(11.8, -6.6), ax(8.8, -3.0), ax(8.3, 0), ax(8.8, 3.0), ax(11.8, 6.6), ax(16.4, 7.4)],
             lambda a, L: lerp([(0, 0.4), (L * 0.25, 1.75), (L * 0.5, 2.3), (L * 0.75, 1.75), (L, 0.4)], a), "star", round_(6, 2))
    s.blob(*ax(12), 2.3, 2.3, "moon", 6, 1)
    return s.art(kind="sword", thick={"moon": 2.8, "night": 2.2}, size=1.4, grip=ax(5.6))


# ---------- оружие из руд ----------

@weapon("luminite_dagger")
def kris():
    """Крис: волнистый люминитовый клинок, усики гарды вперёд."""
    s = Sprite()
    s.stroke([ax(5), ax(10.6)], 1.45, "teal", wrap(1.9, 1.0, 5, 3), curve=False)
    s.blob(*ax(4), 2.35, 2.35, "mintglow", 6, 1)
    wave = [ax(11.6), ax(14.6, -1.2), ax(17.8, 1.1), ax(21.0, -1.1), ax(24.0, 0.7), ax(28.6, 0)]
    s.stroke(wave, lambda a, L: lerp([(0, 3.3), (5, 3.2), (13, 2.7), (L - 4, 1.7), (L, 0.4)], a), "mint", steel(0.0, 8.0))
    s.stroke(wave[:-1], lambda a, L: lerp([(0, 1.1), (L, 0.5)], a), "mintglow", fade(6, 3), line=False)
    for k in (-1, 1):
        s.stroke([ax(11.0, 0.6 * k), ax(11.2, 4.4 * k), ax(13.6, 6.4 * k), ax(17.6, 6.2 * k)], lambda a, L: lerp([(0, 1.8), (6, 1.7), (L, 0.5)], a), "teal",
                 round_(6, 3) if k < 0 else round_(5, 2))
    s.blob(*ax(11), 2.3, 2.3, "mintglow", 6, 2)
    return s.art(kind="dagger", thick={"teal": 2.6, "mintglow": 2.4}, size=1.1, grip=ax(8.0))


@weapon("storm_quartz_spear")
def partisan():
    """Партизан бури: гранёное кварцевое перо с молнией внутри и медные крылья под ним."""
    s = Sprite()
    s.stroke([ax(1), ax(17.0)], 1.45, "storm", round_(5, 2), curve=False)
    s.stroke([ax(0.2), ax(2.4)], 2.1, "copper", round_(6, 2), curve=False)
    s.stroke([ax(16.0), ax(30.8)], lambda a, L: lerp([(0, 1.6), (4.0, 4.3), (6.4, 4.3), (13.4, 1.5), (14.6, 0.8)], a), "quartz", steel(0.0, 7.0), curve=False)
    s.stroke([ax(17.4), ax(26.6)], lambda a, L: lerp([(0, 0.8), (2.4, 2.3), (5.0, 2.3), (9.0, 0.8)], a), "storm", flat(4), line=False, curve=False)
    s.dot("volt", 4, (18, 13), (19, 12), (19, 11), (20, 11), (21, 11), (22, 10), (22, 9), (23, 8), (24, 8), (25, 7), (25, 6), (26, 5))
    for k in (-1, 1):
        s.stroke([ax(15.0, 0.4 * k), ax(14.8, 4.2 * k), ax(17.0, 7.0 * k), ax(21.0, 7.6 * k)], lambda a, L: lerp([(0, 1.8), (6, 1.8), (L, 0.5)], a), "copper",
                 round_(6, 3) if k < 0 else round_(5, 2))
    s.stroke([ax(12.6), ax(16.4)], 2.2, "copper", round_(6, 2), curve=False)
    s.blob(*ax(15), 1.6, 1.6, "volt", 6, 3, line=False)
    return s.art(kind="spear", thick={"copper": 3.0, "storm": 2.2, "volt": 2.2}, size=1.45, grip=ax(7.6), long=9, low=0.5, cut=(4, 11))


@weapon("blightglass_scythe")
def reaper():
    """Коса жнеца: огромное гранёное лезвие из скверностекла, шипы на обухе, древко — перевитая кость."""
    s = Sprite()
    s.stroke([ax(1, 0.4), ax(8, -0.5), ax(16, 0.5), ax(26)], 1.45, "husk", round_(5, 2))
    s.stroke([ax(0, 0.4), ax(2.0, 0.3)], 2.1, "ivory", round_(6, 2), curve=False)
    s.stroke([ax(10.6, -0.2), ax(14.2, 0.3)], 2.1, "ivory", wrap(1.6, 0.8, 5, 3), curve=False)
    back = [(27.5, 6.0), (21.0, 2.6), (13.0, 2.8), (6.0, 7.4), (2.2, 15.4)]
    s.stroke(back, lambda a, L: (lerp([(0, 3.4), (7, 4.6), (16, 3.4), (L - 4, 1.5), (L, 0.2)], a), 0.9), "blight", facet(4.6, 1))
    s.stroke(back, lambda a, L: (lerp([(0, 3.4), (7, 4.6), (16, 3.4), (L - 4, 1.5), (L, 0.2)], a), 0.0), "blightglow", lambda q, a, L: 5 if q < -0.86 else 3,
             line=False, only={"blight"}, cut=lambda a, q, e: q > -0.68 or a < 3)
    s.poly([(20.4, 3.2), (17.6, -0.2), (16.4, 3.0)], "blight", 4)
    s.poly([(12.6, 3.2), (8.4, 0.8), (9.0, 5.2)], "blight", 4)
    s.stroke([(24.0, 8.6), (28.6, 3.4)], 2.1, "ivory", round_(5, 1), curve=False)
    s.stroke([(27.4, 4.8), (30.6, 5.4), (31.0, 9.4)], lambda a, L: 1.3 - 0.16 * a, "ivory", round_(5, 2))
    s.blob(26.4, 6.0, 1.3, 1.3, "blightglow", 6, 3, line=False)
    return s.art(kind="scythe", thick={"ivory": 3.0, "husk": 2.2, "blightglow": 1.6}, size=1.5, grip=ax(7.4, -0.3), long=5, low=0.3, cut=(3, 9))


@weapon("ash_iron_hammer")
def greathammer():
    """Большой молот: кованый боёк в полэкрана с жерлом внутри, трещины лавы, шип сверху."""
    s = Sprite()
    s.stroke([ax(1), ax(18)], 1.45, "wood", round_(5, 2), curve=False)
    s.stroke([ax(4.0), ax(10.0)], 1.5, "lash", wrap(1.9, 1.0, 5, 3), curve=False)
    s.stroke([ax(0.2), ax(2.6)], 2.2, "ash", round_(5, 2), curve=False)
    s.stroke([ax(26.0), ax(29.6)], lambda a, L: 2.9 - 0.35 * a, "ash", round_(5, 2), curve=False)
    head = [ax(15.4, -4.4), ax(14.0, -8.6), ax(27.4, -8.6), ax(26.4, -4.4), ax(27.4, 0), ax(26.4, 4.4), ax(27.4, 8.6), ax(14.0, 8.6), ax(15.4, 4.4), ax(14.6, 0)]

    def iron(x, y):
        off, t = (x + y - N) * R2, (x - y + N - 1) / 2
        v = 3.3 - off * 0.14 + (0.8 if t > 25.6 else 0) - (0.9 if t < 17.2 else 0)
        return v + (0.7 if (int(x * 0.7) * 7 + int(y * 0.7) * 13) % 5 == 0 else 0)
    s.poly(head, "ash", iron)
    for k in (-1, 1):
        s.stroke([ax(15.0, 6.2 * k), ax(26.4, 6.2 * k)], 0.75, "ash", flat(1 if k > 0 else 2), line=False, curve=False)
        s.stroke([ax(14.8, 7.3 * k), ax(26.6, 7.3 * k)], 0.5, "ash", flat(4 if k > 0 else 6), line=False, curve=False)
    hole = [(18.2, 9.4), (20.4, 7.2), (23.0, 7.6), (24.6, 9.4), (24.0, 12.0), (22.4, 14.4), (20.0, 14.0), (18.0, 12.2)]
    mid = (21.2, 10.8)
    s.poly([(mid[0] + (x - mid[0]) * 1.42, mid[1] + (y - mid[1]) * 1.42) for x, y in hole], "ash", 1, line=False)
    s.poly(hole, "lava", lambda x, y: 6.2 - 0.95 * math.hypot(x - 20.4, y - 9.8), line=False)
    for pts, w0 in (([(18.6, 9.6), (16.2, 9.0), (14.8, 10.2), (12.4, 9.8)], 0.8), ([(22.8, 13.6), (23.2, 16.2), (22.2, 17.6), (22.8, 19.6)], 0.9), ([(23.6, 8.4), (25.4, 6.4)], 0.8)):
        s.stroke(pts, lambda a, L, w0=w0: w0 - 0.3 * a / L, "lava", fade(4, 1), line=False, curve=False, only={"ash"})
    return s.art(kind="hammer", thick={"ash": 9.0, "lava": 9.6, "wood": 2.4, "lash": 2.7}, size=1.4, grip=ax(6.0), long=3, low=0.2, cut=(10, 13))


@weapon("prismatite_bow")
def wingbow():
    """Крылатый лук: изогнутые кончики, перья из призматита по спинке, камень у рукояти."""
    s = Sprite()
    limb = [(30.2, 5.6), (28.0, 2.6), (22.0, 3.6), (14.6, 7.0), (9.8, 9.8), (7.0, 14.6), (3.6, 22.0), (2.6, 28.0), (5.6, 30.2)]
    for pts, tone in (([(20.4, 5.4), (16.4, 0.6)], 5), ([(15.6, 7.4), (9.4, 0.8)], 6), ([(11.6, 10.4), (3.2, 3.2)], 5),
                      ([(7.4, 15.6), (0.8, 9.4)], 4), ([(5.4, 20.4), (0.6, 16.4)], 3)):
        s.stroke(pts, lambda a, L: lerp([(0, 2.2), (L * 0.55, 1.9), (L, 0.4)], a), "pink" if tone % 2 else "aqua", lambda q, a, L, t=tone: t - (2 if q > 0.1 else 0), curve=False)
    s.stroke(limb, lambda a, L: lerp([(0, 0.6), (4, 1.2), (L * 0.36, 1.75), (L * 0.5, 1.9), (L * 0.64, 1.75), (L - 4, 1.2), (L, 0.6)], a), "prism",
             lambda q, a, L: (5 if q > 0.3 else 3 if q > -0.3 else 2) + (1 if (a + q) % 7 < 1.6 else 0))
    s.stroke([(13.6, 8.0), (8.0, 13.6)], 1.6, "night", wrap(2.2, 0.8, 5, 3))
    s.blob(10.2, 10.2, 1.5, 1.5, "pink", 6, 3, line=False)
    return s.art(kind="bow", thick={"prism": 2.6, "night": 3.0, "pink": 2.2, "aqua": 2.2}, size=1.3, tips=((29, 6), (6, 29)), grip=(10.2, 10.2))


# ---------- трофеи боссов ----------

@weapon("threshold_spear")
def gateglaive():
    """Глефа Порога: каменные рога арки держат широкое кристальное лезвие, в основании — огонь врат."""
    s = Sprite()
    s.stroke([ax(1), ax(13)], 1.45, "night", round_(5, 2), curve=False)
    s.stroke([ax(-0.4), ax(2.6)], lambda a, L: lerp([(0, 0.6), (2, 2.1), (3, 2.1)], a), "stone", round_(6, 2), curve=False)
    s.poly([ax(17.6, 0.4), ax(27.0, -7.6), ax(26.0, 0.4)], "gate", lambda x, y: 4)
    edge = [ax(13.6, 0.6), ax(19, 2.0), ax(25, 1.2), ax(31.0, -3.4)]
    s.stroke(edge, lambda a, L: (lerp([(0, 1.6), (6, 2.6), (14, 2.4), (L, 0.4)], a), lerp([(0, 1.8), (7, 3.9), (15, 3.2), (L, 0.4)], a)), "gate", facet(4.6, 0))
    s.stroke(edge, lambda a, L: (0.0, lerp([(0, 1.8), (7, 3.9), (15, 3.2), (L, 0.4)], a)), "gate", flat(6), line=False, only={"gate"},
             cut=lambda a, q, e: q < 0.62 or q > 0.86 or a < 3)
    s.stroke([ax(18.6, -7.6), ax(14.8, -6.4), ax(12.4, -3.0), ax(12.0, 0), ax(12.4, 3.0), ax(14.8, 6.4), ax(18.6, 7.6)],
             lambda a, L: lerp([(0, 0.7), (L * 0.25, 2.0), (L * 0.5, 2.6), (L * 0.75, 2.0), (L, 0.7)], a), "stone", round_(6, 2))
    s.dot("stone", 1, (8, 13), (9, 13), (18, 23), (18, 22))
    s.blob(*ax(13), 2.4, 2.4, "gate", 6, 1)
    return s.art(kind="spear", thick={"stone": 3.6, "night": 2.2}, size=1.5, grip=ax(6.8), long=9, low=0.45, cut=(4, 9))


@weapon("jelly_whip")
def tentacle():
    """Хлыст-щупальце: живой студень с присосками, завиток светится мятой, рукоять — лента с золотом."""
    s = Sprite()
    body = [(9.0, 25.0), (13.6, 26.4), (17.6, 23.0), (15.2, 18.6), (12.6, 14.4), (15.8, 10.4), (21.0, 11.0), (25.6, 9.4), (28.4, 5.0), (25.4, 1.9), (22.0, 3.8), (23.6, 6.4)]
    s.stroke(body, lambda a, L: lerp([(0, 2.7), (L * 0.3, 2.5), (L * 0.6, 1.9), (L * 0.85, 1.3), (L, 0.6)], a), "jelly", round_(6, 1))
    s.stroke(body, lambda a, L: lerp([(0, 2.7), (L * 0.6, 1.9), (L * 0.85, 1.3), (L, 0.6)], a), "mintglow", lambda q, a, L: 5 - 3 * (q + 1) / 2, line=False, only={"jelly"},
             cut=lambda a, q, e: a < 36.0 or abs(q) > 0.75)
    for c, r in ((14, 25), (16, 21), (14, 17), (13, 13), (17, 11), (21, 10)):
        s.dot("jelly", 6, (c, r))
        s.dot("jelly", 2, (c + 1, r))
    s.stroke([(3.4, 28.6), (8.6, 25.4)], 1.9, "ribbon", wrap(1.9, 1.0, 5, 3), curve=False)
    s.blob(2.5, 29.5, 2.35, 2.35, "gold", 6, 1)
    s.blob(9.5, 25.5, 2.9, 2.9, "gold", 6, 1)
    s.blob(9.5, 25.5, 1.2, 1.2, "mintglow", 6, 4, line=False)
    return s.art(kind="whip", thick={"gold": 3.2, "jelly": 2.6, "ribbon": 2.6, "mintglow": 2.0}, size=1.4, grip=(6.0, 27.0))


@weapon("toll_flail")
def bellflail():
    """Кистень-колокол: рукоять в синей коже, цепь дугой и висящий на ней колокол с рунным поясом."""
    s = Sprite()
    s.stroke([ax(1), ax(12.4)], 1.45, "blue", wrap(1.9, 1.2, 5, 3), curve=False)
    s.blob(*ax(1.4), 2.35, 2.35, "gold", 6, 1)
    s.stroke([ax(5.4), ax(6.6)], 1.9, "gold", round_(6, 2), curve=False)
    s.stroke([ax(11.6), ax(14.6)], lambda a, L: 2.3 - 0.35 * a, "gold", round_(6, 2), curve=False)
    s.tag = "chain"
    for i, (c, r) in enumerate(((14, 15), (14, 12), (15, 9), (17, 7), (20, 6))):          # звенья: плашмя и ребром через одно
        if i % 2:
            s.dot("chain", 5, (c, r), (c + 1, r - 1))
            s.dot("chain", 2, (c + 1, r), (c + 2, r - 1))
        else:
            s.dot("chain", 6, (c, r), (c, r - 1))
            s.dot("chain", 4, (c + 1, r - 2), (c + 2, r - 1))
            s.dot("chain", 1, (c + 1, r + 1), (c + 2, r))
    s.tag = "bell"
    top, x = 6.0, 24.0
    prof = lambda a: lerp([(0, 1.5), (2.0, 1.6), (2.6, 3.4), (4.6, 4.5), (9.0, 4.9), (11.6, 5.7), (13.6, 7.4), (15.4, 7.6)], a)

    def bronze(q, a, L):
        v = 3 if q > 0.72 else 5 if q > 0.34 else 4 if q > -0.1 else 3 if q > -0.62 else 2     # ход мазка вниз: q > 0 — слева, у света
        return v + (1 if 0.42 < q < 0.62 and 3.4 < a < 12 else 0)
    s.stroke([(x, top), (x, top + 15.4)], lambda a, L: prof(a), "bell", bronze)
    s.stroke([(x, top + 7.6), (x, top + 9.8)], 4.0, "bell", flat(1), line=False, only={"bell"})
    s.dot("core", 6, (20, 14), (22, 14), (23, 15), (25, 14), (27, 15))
    s.dot("core", 3, (21, 15), (24, 15), (26, 14))
    s.stroke([(x, top + 13.0), (x, top + 14.2)], 6.4, "bell", lambda q, a, L: 6 if q > 0.3 else 4 if q > -0.4 else 3, line=False, only={"bell"})
    s.blob(x, top + 17.0, 2.1, 2.1, "gold", 6, 1)
    s.tag = None
    return s.art(kind="flail", thick={"gold": 3.4, "chain": 1.6, "blue": 2.5}, puff=(("bell", "core"), 4.0, 2.0, 11.0), size=1.4, grip=ax(4.0))


@weapon("needle_rapier")
def rapier():
    """Рапира Ткача: длинная игла с ушком, чаша-гарда с дужкой, по клинку вьётся светящаяся нить."""
    s = Sprite()
    s.stroke([ax(3), ax(7.6)], 1.45, "void", wrap(1.9, 1.0, 6, 4), curve=False)
    s.stroke([ax(8.6), ax(31.0)], lambda a, L: lerp([(0, 2.2), (4.5, 2.2), (6.5, 1.45), (20.6, 1.45), (L, 0.8)], a), "needle",
             lambda q, a, L: 6 if q < -0.1 else 4 if q < 0.3 else 3, curve=False)
    s.dot("thread", 1, (12, 19), (13, 18))                       # ушко иглы
    for t in (15, 18, 21):
        s.dot("thread", 5, (t - 1, N - 2 - t), (t, N - 1 - t))
        s.dot("thread", 3, (t + 1, N - t), (t + 2, N - t))
        s.dot("thread", 6, (t - 2, N - 2 - t))
    s.stroke([ax(8.8, 5.4), ax(5.8, 5.6), ax(3.4, 3.6), ax(2.2, 1.0)], 1.05, "gold", lambda q, a, L: 4 if q > 0 else 2, line=False)
    s.blob(*ax(2), 2.35, 2.35, "gold", 6, 1)
    s.stroke([ax(12.4, -7.4), ax(10.0, -6.2), ax(8.6, -3.0), ax(8.3, 0), ax(8.6, 3.0), ax(9.4, 5.8)],
             lambda a, L: lerp([(0, 0.5), (L * 0.25, 1.5), (L * 0.55, 2.6), (L * 0.8, 2.0), (L, 1.2)], a), "gold", round_(6, 1))
    s.blob(*ax(9), 1.7, 1.7, "thread", 6, 2, line=False)
    return s.art(kind="rapier", thick={"gold": 2.8, "thread": 2.4, "void": 2.4}, size=1.45, grip=ax(5.2))


@weapon("swarm_scepter")
def scepter():
    """Скипетр Королевы Улья: булава — сотовая голова с мёдом в венце из восковых лепестков, у ворота янтарная капля."""
    s = Sprite()
    s.stroke([ax(1.4), ax(17)], 1.5, "husk", wrap(2.7, 1.2, 5, 3), curve=False)
    s.blob(*ax(1.8), 2.5, 2.5, "bell", 6, 1)
    s.stroke([ax(8.6), ax(9.8)], 2.0, "bell", round_(6, 2), curve=False)
    for off, t1 in ((0, 31.0), (-4.6, 28.8), (4.6, 28.8)):  # венец из трёх широких лепестков
        s.stroke([ax(23.0, off * 0.7), ax(t1, off * 1.3)], lambda a, L: lerp([(0, 2.6), (L * 0.5, 2.5), (L, 0.4)], a), "needle", round_(6, 3), curve=False)
    hx, hy = 21, 11
    s.blob(hx, hy, 7.6, 7.6, "bell", 3, 1)
    cells = {}                                              # семь ячеек цветком: светлый мёд между тёмными стенками
    for dx, dy in ((0, 0), (-5, 0), (5, 0), (-2, -5), (3, -5), (-3, 5), (2, 5)):
        for r in range(4):
            for c in range(4):
                if (c in (0, 3)) + (r in (0, 3)) < 2:
                    cells[hx + dx - 2 + c, hy + dy - 2 + r] = 4.5 - 0.13 * (dx + dy) - 0.75 * (c + r - 3)
    s.put(cells, "honey", line=False)
    for k in (-1, 1):                                       # чашелистики обнимают голову снизу
        s.stroke([ax(14.2, 0.6 * k), ax(14.2, 4.4 * k), ax(16.4, 7.4 * k), ax(20.6, 8.6 * k)], lambda a, L: lerp([(0, 2.0), (5, 2.3), (L, 0.5)], a), "needle",
                 round_(6, 3) if k < 0 else round_(5, 2))
    s.stroke([ax(12.6), ax(15.0)], lambda a, L: 1.5 + 0.4 * a, "bell", round_(6, 2), curve=False)
    return s.art(kind="hammer", thick={"ivory": 3.0, "husk": 2.5}, puff=(("bell", "honey"), 3.2, 2.0, 9.0), size=1.35, grip=ax(5.4))


def sheet(path, names=None, s=14, cols=4, bg=(139, 139, 139)):
    """Лист для просмотра: крупно и в размер значка."""
    from PIL import Image, ImageDraw
    names = names or list(ART)
    cell = N * s + 44
    o = Image.new("RGB", (cols * cell, -(-len(names) // cols) * (N * s + 14)), bg)
    d = ImageDraw.Draw(o)
    for i, name in enumerate(names):
        a = ART[name]()
        im = Image.new("RGBA", (N, N))
        for r in range(N):
            for c in range(N):
                ch = a["grid"][r][c]
                if ch != ".":
                    v = a["pal"][ch]
                    im.putpixel((c, r), (v >> 16, v >> 8 & 255, v & 255, 255))
        x, y = i % cols * cell, i // cols * (N * s + 14)
        big = im.resize((N * s, N * s), 0)
        o.paste(big, (x, y + 12), big)
        o.paste(im, (x + N * s + 6, y + 12), im)
        d.text((x, y), name, fill=(255, 255, 0))
    o.save(path)


if __name__ == "__main__":
    import sys
    sheet(sys.argv[1], sys.argv[2:] or None)
