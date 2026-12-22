"""Объёмные растения и друзы Шардита (PLAN, п. 4.116): модель JSON, своя развёртка, значок и горшок — из одного описания.

Запуск из папки mod после GenArt, GenUnderside и GenHoney: python tools/GenPlants.py [имя …]

Раньше все цветы были плоским крестом с одинаковым стеблем. Теперь растение собирается из брусков и лепестков-плоскостей
(ванильные элементы: поворот вокруг одной оси, шаг 22,5°), а цвет каждого пикселя считает кисть по положению точки
в пространстве: у шляпки гриба один общий свет на все ярусы, а не свой на каждой грани. Грани раскладываются в развёртку
textures/block/flora/<имя>.png сами, одинаковые куски хранятся один раз; светящиеся грани — в <имя>_glow.png,
она медленно «дышит» и рисуется в полную яркость (neoforge_data). Значок предмета — снимок той же модели.
"""
import json
import math
import pathlib
import random
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenIcons as I

RES = pathlib.Path("src/main/resources/assets/arcanum")
FULL = {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}
SUN = np.array([-0.45, 0.78, -0.42]) / np.linalg.norm([-0.45, 0.78, -0.42])


def mix(a, b, k):
    k = max(0.0, min(1.0, k))
    return sum(int(round(((a >> s) & 255) * (1 - k) + ((b >> s) & 255) * k)) << s for s in (16, 8, 0))


def tone(pal, k):
    return pal[int(max(0, min(len(pal) - 1, round(k))))]


def hash3(p, salt=0):
    """Постоянный «случай» точки: одна и та же точка пространства всегда того же цвета."""
    v = math.sin(p[0] * 12.99 + p[1] * 78.23 + p[2] * 37.72 + salt * 5.1) * 43758.55
    return v - math.floor(v)


class Plant:
    def __init__(self, name, render="minecraft:cutout", density=2):
        self.name, self.render, self.D = name, render, density
        self.els = []      # (элемент, {грань: картинка}, светится)
        self.light = FULL  # яркость светящихся граней

    # ---------- геометрия ----------

    def box(self, a, b, paint, faces="north south east west up down", rot=None, glow=False, shade=True):
        """Брусок от a до b; paint(точка, нормаль) → цвет, (цвет, альфа) или None (пусто)."""
        a, b = [round(float(v), 3) for v in a], [round(float(v), 3) for v in b]
        el = {"from": a, "to": b}
        if rot:
            el["rotation"] = {"origin": [round(float(v), 3) for v in rot[2]], "axis": rot[0], "angle": rot[1]}
        if not shade or glow:
            el["shade"] = False
        if glow:
            el["neoforge_data"] = self.light
        pics = {}
        for f in faces.split():
            pics[f] = self._face(f, a, b, paint)
        self.els.append((el, {f: p for f, p in pics.items() if p[..., 3].any()}, glow))
        return self

    def _face(self, f, a, b, paint):
        (x0, y0, z0), (x1, y1, z1) = a, b
        # начало (верхний левый угол грани), вектор вправо, вектор вниз, нормаль — как разворачивает грани игра
        o, u, v, n = {
            "north": ((x1, y1, z0), (x0 - x1, 0, 0), (0, y0 - y1, 0), (0, 0, -1)),
            "south": ((x0, y1, z1), (x1 - x0, 0, 0), (0, y0 - y1, 0), (0, 0, 1)),
            "west": ((x0, y1, z0), (0, 0, z1 - z0), (0, y0 - y1, 0), (-1, 0, 0)),
            "east": ((x1, y1, z1), (0, 0, z0 - z1), (0, y0 - y1, 0), (1, 0, 0)),
            "up": ((x0, y1, z0), (x1 - x0, 0, 0), (0, 0, z1 - z0), (0, 1, 0)),
            "down": ((x0, y0, z1), (x1 - x0, 0, 0), (0, 0, z0 - z1), (0, -1, 0))}[f]
        o, u, v = np.array(o, float), np.array(u, float), np.array(v, float)
        w = max(1, int(math.ceil(np.abs(u).sum() * self.D - 1e-6)))
        h = max(1, int(math.ceil(np.abs(v).sum() * self.D - 1e-6)))
        img = np.zeros((h, w, 4), np.uint8)
        for y in range(h):
            for x in range(w):
                c = paint(o + u * (x + 0.5) / w + v * (y + 0.5) / h, n)
                if c is None:
                    continue
                c, al = c if isinstance(c, tuple) else (c, 255)
                img[y, x] = ((c >> 16) & 255, (c >> 8) & 255, c & 255, al)
        return img

    def tier(self, cx, cz, r, y0, y1, paint, cut=None, faces="north south east west up down", glow=False, shade=True, rot=None):
        """Круглый ярус: восьмиугольник из трёх брусков без перекрытия (грани не спорят друг с другом)."""
        cut = r * 0.42 if cut is None else cut
        kw = dict(glow=glow, shade=shade, rot=rot)
        fs = faces.split()
        side = " ".join(f for f in fs if f in ("up", "down", "north", "south"))
        self.box((cx - r, y0, cz - r + cut), (cx + r, y1, cz + r - cut), paint, faces, **kw)
        ew = " ".join(f for f in fs if f in ("up", "down", "east", "west"))
        self.box((cx - r + cut, y0, cz - r), (cx + r - cut, y1, cz - r + cut), paint, ew + (" north" if "north" in fs else ""), **kw)
        self.box((cx - r + cut, y0, cz + r - cut), (cx + r - cut, y1, cz + r), paint, ew + (" south" if "south" in fs else ""), **kw)
        return self

    def leaf(self, base, way, tilt, w, ln, paint, glow=False, thick=0.0, lift=0.0, spin=0):
        """Лепесток или лист: плоскость от точки base в сторону way (n/s/e/w), поднятая на tilt градусов; paint(s, t) — s вдоль
        0…1, t поперёк −1…1. spin — вместо наклона поворот вокруг вертикали (лист лежит ровно по диагонали)."""
        x, y, z = base
        d = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}[way]
        a = (x - w / 2 if d[0] == 0 else min(x, x + d[0] * ln), y, z - w / 2 if d[1] == 0 else min(z, z + d[1] * ln))
        b = (x + w / 2 if d[0] == 0 else max(x, x + d[0] * ln), y + thick, z + w / 2 if d[1] == 0 else max(z, z + d[1] * ln))

        def brush(p, n):
            s = ((p[0] - x) * d[0] + (p[2] - z) * d[1]) / ln
            t = ((p[0] - x) * d[1] + (p[2] - z) * d[0]) / (w / 2)
            return paint(s, t, n[1] < 0)
        if spin:
            rot = ("y", spin, base)
        else:
            # подъём: у оси x положительный угол поднимает север, у оси z — восток
            axis, sign = {"n": ("x", 1), "s": ("x", -1), "e": ("z", 1), "w": ("z", -1)}[way]
            rot = (axis, sign * tilt, base) if tilt else None
        return self.box(a, b, brush, "up down" if not thick else "up down north south east west", rot=rot, glow=glow, shade=False)

    # ---------- вывод ----------

    def _pack(self, pics):
        """Раскладка картинок полками в квадрат 16/32/64; одинаковые хранятся один раз."""
        uniq = {}
        for p in pics:
            uniq.setdefault((p.shape[:2], p.tobytes()), p)
        order = sorted(uniq, key=lambda k: (-k[0][0], -k[0][1]))
        for S in (16, 32, 64, 128):
            at, x, y, row, ok = {}, 0, 0, 0, True
            for key in order:
                (h, w), _ = key
                if x + w > S:
                    x, y, row = 0, y + row, 0
                if w > S or y + h > S:
                    ok = False
                    break
                at[key] = (x, y)
                x, row = x + w, max(row, h)
            if ok:
                break
        sheet = np.zeros((S, S, 4), np.uint8)
        for key, (x, y) in at.items():
            p = uniq[key]
            sheet[y:y + p.shape[0], x:x + p.shape[1]] = p
        return sheet, at, S

    def _separate(self):
        """Совпавшие грани соседних брусков — на сотые доли пикселя в стороны (общий проход мода из GenArt)."""
        import GenArt
        els = [{**el, "faces": {f: {} for f in ps}} for el, ps, _ in self.els]
        GenArt.separate_coplanar_elements(self.name, els)
        for (el, _, _), e in zip(self.els, els):
            el["from"], el["to"] = e["from"], e["to"]

    def write(self):
        out = RES / "textures" / "block" / "flora"
        out.mkdir(parents=True, exist_ok=True)
        sheets = {}
        for glow in (False, True):
            pics = [p for el, ps, g in self.els if g == glow for p in ps.values()]
            if not pics:
                continue
            sheet, at, S = self._pack(pics)
            sheets[glow] = (at, S, sheet)
            f = out / (self.name + ("_glow" if glow else "") + ".png")
            if glow:  # восемь кадров «дыхания», плавно
                frames = []
                for i in range(8):
                    k = 0.84 + 0.16 * math.cos(2 * math.pi * i / 8)
                    fr = sheet.copy()
                    fr[..., :3] = (sheet[..., :3] * k).astype(np.uint8)
                    frames.append(fr)
                Image.fromarray(np.concatenate(frames, 0)).save(f)
                (out / (f.name + ".mcmeta")).write_text(json.dumps({"animation": {"frametime": 6, "interpolate": True}}) + "\n",
                                                        encoding="utf-8", newline="\n")
            else:
                Image.fromarray(sheet).save(f)
        self._separate()
        els = []
        for el, ps, glow in self.els:
            at, S, _ = sheets[glow]
            e = dict(el)
            e["faces"] = {}
            for f, p in ps.items():
                x, y = at[(p.shape[:2], p.tobytes())]
                k = 16 / S
                e["faces"][f] = {"uv": [round(v * k, 4) for v in (x, y, x + p.shape[1], y + p.shape[0])], "texture": "#glow" if glow else "#plant"}
            if e["faces"]:
                els.append(e)
        tex = {k: f"arcanum:block/flora/{self.name}{s}" for g, k, s in ((False, "plant", ""), (True, "glow", "_glow")) if g in sheets}
        tex["particle"] = tex.get("plant", tex.get("glow"))
        model = {"parent": "minecraft:block/block", "render_type": self.render, "ambientocclusion": False, "textures": tex, "elements": els}
        write_json("models/block", self.name, model)
        self.sheets = sheets
        return self

    def icon(self, item, yaw=205, pitch=-16):
        """Значок 32×32: снимок модели вполоборота, с обводкой, как у остальных предметов мода."""
        faces = []
        for el, ps, glow in self.els:
            (x0, y0, z0), (x1, y1, z1) = el["from"], el["to"]
            C = {"north": [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)], "south": [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)],
                 "west": [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)], "east": [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)],
                 "up": [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)], "down": [(x0, y0, z1), (x0, y0, z0), (x1, y0, z0), (x1, y0, z1)]}
            for f, p in ps.items():
                q = np.array(C[f], float)
                if "rotation" in el:
                    r = el["rotation"]
                    M = {"x": I.rx, "y": I.ry, "z": I.rz}[r["axis"]](r["angle"])
                    q = (q - r["origin"]) @ M.T + r["origin"]
                faces.append(I.Face(q, [(0, 0), (0, 1), (1, 1), (1, 0)], p.astype(np.float32) / 255, emissive=glow))
        view = I.rx(-pitch) @ I.ry(yaw)
        fit = I.fit_for([fc.corners for fc in faces], view)
        color, layer = I.render(faces, view, fit)
        img = I.outline(I.downsample(color, layer)[0])
        Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8), "RGBA").save(RES / "textures" / "item" / f"{item}.png")
        write_json("models/item", item, {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{item}"}})

    def potted(self, name, k=0.72):
        """В горшке: та же модель, уменьшенная и поставленная на землю горшка (ванильный горшок — отдельной деталью)."""
        def at(q):
            return [round(8 + (q[0] - 8) * k, 3), round(4 + q[1] * k, 3), round(8 + (q[2] - 8) * k, 3)]
        plant = json.loads((RES / "models/block" / f"{self.name}.json").read_text(encoding="utf-8"))
        for e in plant["elements"]:
            e["from"], e["to"] = at(e["from"]), at(e["to"])
            if "rotation" in e:
                e["rotation"]["origin"] = at(e["rotation"]["origin"])
        plant["elements"] = [e for e in plant["elements"] if e["to"][1] > 4]
        write_json("models/block", name, {"parent": "minecraft:block/block", "loader": "neoforge:composite",
                                          "textures": {"particle": plant["textures"]["particle"]},
                                          "children": {"pot": {"parent": "minecraft:block/flower_pot", "render_type": "minecraft:cutout"}, "plant": plant}})
        write_json("blockstates", name, {"variants": {"": {"model": f"arcanum:block/{name}"}}})


def write_json(kind, name, obj):
    p = RES / kind / f"{name}.json"
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")


# ---------- кисти ----------

def ball(pal, c, lo=1.0, hi=None, noise=0.3, sq=(1, 1, 1), salt=0):
    """Круглое тело с центром c: один свет на все ярусы; sq — сплющенность по осям."""
    hi = len(pal) - 1 if hi is None else hi

    def f(p, n):
        q = (np.asarray(p) - c) / np.array(sq)
        q = q / (np.linalg.norm(q) + 1e-6)
        k = lo + (hi - lo) * (0.5 + 0.5 * float(q @ SUN)) + (hash3(p, salt) - 0.5) * noise * 2
        return tone(pal, k)
    return f


def stalk(pal, y0, y1, lo=0.6, hi=None, salt=3):
    """Стебель: темнее к земле, свет слева, штрихи вдоль."""
    hi = len(pal) - 1 if hi is None else hi

    def f(p, n):
        k = lo + (hi - lo) * (p[1] - y0) / max(0.1, y1 - y0) * 0.75
        k += {(-1, 0, 0): 0.6, (0, 0, -1): 0.3, (0, 1, 0): 0.6}.get(tuple(n), -0.3)
        k += (hash3((p[0], round(p[1] / 2.2), p[2]), salt) - 0.5) * 0.8
        return tone(pal, k)
    return f


def blade(pal, tip=0.75, belly=0.42, vein=True, spots=None, edge=None, hi=None, salt=0):
    """Лист или лепесток: s вдоль, t поперёк; belly — где самое широкое место, tip — острота. Жилка, кромка, пятна."""
    hi = len(pal) - 1 if hi is None else hi

    def f(s, t, below):
        w = (s / belly) ** 0.6 if s < belly else max(0.0, 1 - ((s - belly) / (1 - belly)) ** (1 / tip)) ** 0.75
        if abs(t) > w * 1.04 + 0.02:
            return None
        k = 1.0 + (hi - 1.0) * (0.35 + 0.55 * s) - abs(t) * 0.5 - (0.8 if below else 0)
        if vein and abs(t) < 0.16:
            k += 0.7
        if edge is not None and abs(t) > w - 0.34 and s > 0.25:
            return edge if not below else mix(edge, pal[0], 0.35)
        if spots is not None and hash3((round(s * 13), round(t * 5), 1), salt) > 0.9 and 0.25 < s < 0.92 and abs(t) < w - 0.2:
            return spots
        return tone(pal, k)
    return f


def flat(c):
    return lambda p, n: c


# ---------- растения ----------

CAP = [0x123A66, 0x1C5288, 0x2A6CA8, 0x3E8AC6, 0x62AEE0, 0x96D4F4]
STEM_PALE = [0x5E5880, 0x7E78A0, 0x9E98BE, 0xBCB8D6, 0xD8D6EA]
LIGHT = [0x4AB8E8, 0x9FE6FF, 0xE6FCFF]
GREEN = [0x173A1A, 0x235426, 0x347232, 0x4C9040, 0x6CAE54]


def glowcap():
    """Светонос: три гриба с куполами в четыре яруса, снизу светится кольцо пластинок, на куполе — бледные пятна."""
    p = Plant("glowcap")
    for i, (cx, cz, h, r) in enumerate(((6.2, 6.4, 8.0, 4.0), (11.4, 10.6, 4.6, 2.6), (4.6, 12.2, 2.6, 1.7))):
        s = 0.95 if r > 3 else 0.7 if r > 2 else 0.5
        foot = stalk(STEM_PALE, 0, h)  # ножка плавно расширяется к земле и под шляпкой — без уступа-постамента
        for k0, k1, w in ((0.0, 0.1, 1.3), (0.1, 0.24, 1.14), (0.24, 0.72, 1.0), (0.72, 1.05, 1.1)):
            p.box((cx - s * w, h * k0, cz - s * w), (cx + s * w, h * k1, cz + s * w), foot, "north south east west up", shade=False)
        H = r * 0.95
        body = ball(CAP, np.array([cx, h - 0.2, cz]), 0.8, 5.2, 0.12, (r, H * 1.15, r))
        seeds = [(random.Random(i * 7 + j).uniform(0, 6.28), 0.25 + 0.2 * j) for j in range(5 if r > 3 else 3)]

        def cap(q, n, body=body, cx=cx, cz=cz, r=r, h=h, H=H, seeds=seeds):
            for a, d in seeds:  # бледные пятнышки на куполе
                yy = h + H * math.sqrt(max(0, 1 - d * d)) * 0.92
                if math.dist(q, (cx + math.cos(a) * r * d, yy, cz + math.sin(a) * r * d)) < 0.62:
                    return 0xDDF6FF
            return body(q, n)
        dome = ((0.0, 0.34, 1.0), (0.34, 0.62, 0.86), (0.62, 0.84, 0.64), (0.84, 1.0, 0.36)) if r > 2 else ((0.0, 0.45, 1.0), (0.45, 0.95, 0.68))
        for k0, k1, rr in dome:
            p.tier(cx, cz, r * rr, h + H * k0, h + H * k1, cap, faces="north south east west up", shade=False)  # свет уже в кисти: свой на каждой грани рисовал кольца

        def gills(q, n, cx=cx, cz=cz, r=r):
            a, d = math.atan2(q[2] - cz, q[0] - cx), math.hypot(q[0] - cx, q[2] - cz) / r
            return mix(LIGHT[1], LIGHT[0], 0.75 if int(a * 14 / math.pi + 40) % 2 else 0.1) if d > 0.3 else LIGHT[2]
        p.tier(cx, cz, r, h - 0.01, h, gills, faces="down", glow=True)
        p.tier(cx, cz, r * 0.9, h - 0.55, h, lambda q, n: LIGHT[1] if hash3(q) > 0.4 else LIGHT[0], faces="north south east west", glow=True)
    return p


JELLY = [0x1E5C38, 0x2E7E4A, 0x46A060, 0x6EC67E, 0xA6E8A4, 0xE2FFD8]
CORE = [0x9CF07A, 0xD0FFA8, 0xF8FFE8]


def jelly_bulb():
    """Студенистая луковица: три прозрачных шара с блестящим боком, внутри горит ядро, у земли — розетка листьев."""
    p = Plant("jelly_bulb", "minecraft:translucent")
    for way, w, ln, tilt in (("n", 3.4, 5.6, 22.5), ("s", 3.4, 5.2, 22.5), ("e", 3.4, 5.8, 22.5), ("w", 3.4, 5.0, 22.5)):
        d = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}[way]
        p.leaf((8 + d[0] * 0.6, 0.2, 8 + d[1] * 0.6), way, tilt, w, ln, blade(GREEN, 0.8, 0.45))
    for cx, cz, y, r in ((7.4, 7.2, 5.6, 3.1), (11.2, 10.4, 3.7, 1.9), (5.2, 11.6, 2.9, 1.4)):
        s = 0.5 if r > 2 else 0.35
        p.box((cx - s, 0, cz - s), (cx + s, y - r * 0.7, cz + s), stalk(GREEN, 0, y), "north south east west")
        c = np.array([cx, y, cz])
        glint = c + SUN * r * 0.95

        def skin(q, n, c=c, r=r, glint=glint):
            d = (np.asarray(q) - c) / (np.linalg.norm(np.asarray(q) - c) + 1e-6)
            if math.dist(q, glint) < r * 0.36:
                return 0xF6FFF2, 235
            k = 1.0 + 3.4 * (0.5 + 0.5 * float(d @ SUN))
            return tone(JELLY, k), 128 if abs(d[1]) < 0.55 else 158
        layers = ((-1.0, -0.66, 0.6), (-0.66, -0.2, 0.92), (-0.2, 0.36, 1.0), (0.36, 0.74, 0.84), (0.74, 1.0, 0.5)) if r > 1.6 else ((-1.0, -0.5, 0.74), (-0.5, 0.4, 1.0), (0.4, 0.95, 0.7))
        for k0, k1, rr in layers:
            fs = "north south east west" + (" up" if k0 >= -0.2 else "") + (" down" if k0 <= -0.66 else "")
            p.tier(cx, cz, r * rr, y + r * k0, y + r * k1, skin, faces=fs, shade=False)
        for dx, dy, dz, q in ((-0.3, -0.22, 0.2, 0.2), (0.32, 0.02, 0.26, 0.17), (0.02, 0.3, -0.3, 0.18)) if r > 1.6 else ((0, -0.05, 0, 0.3),):
            o = c + np.array([dx, dy, dz]) * r
            p.box(o - q * r, o + q * r, ball(CORE, o, -0.2, 1.7, 0.1), glow=True)
    return p


FLESH = [0x3C0A14, 0x641422, 0x8E2434, 0xB43C48, 0xD0606A, 0xE88C8C]
ROT_STEM = [0x1E2A14, 0x2E3E1E, 0x46562C, 0x5E7038, 0x788A4C]


def corpse_flower():
    """Трупник: мясистая розетка из восьми толстых лепестков в пятнах, посередине — тёмный зев с зубчатым краем."""
    p = Plant("corpse_flower")
    p.box((7, 0, 7), (9, 3.4, 9), stalk(ROT_STEM, 0, 3.4), "north south east west")
    for way, ln, w in (("n", 5.4, 3.4), ("s", 5.0, 3.2), ("e", 5.2, 3.4), ("w", 5.6, 3.2)):  # вялые листья у земли
        d = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}[way]
        p.leaf((8 + d[0], 0.9, 8 + d[1]), way, 0, w, ln, blade(ROT_STEM, 0.7, 0.4))
    y = 3.4
    for way in "nsew":  # нижние лепестки — широкие, приподняты
        p.leaf((8, y, 8), way, 22.5, 5.8, 7.4, blade(FLESH[:5], 0.55, 0.62, spots=0xE8C2A8, edge=0xC8525C, salt=3))
    for way in "nsew":  # верхние — короче, по диагонали
        d = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}[way]
        p.leaf((8, y + 1.5, 8), way, 0, 4.8, 6.0, blade(FLESH[1:], 0.55, 0.6, spots=0xF0D0B4, salt=8), spin=45)
    rim = ball(FLESH, np.array([8, y - 1, 8]), 1.5, 5.4, 0.35, (1, 1.4, 1))
    # чаша: кольцо стенок, внутри тёмный зев со слабым багровым светом
    p.tier(8, 8, 2.9, y + 0.2, y + 2.1, rim, faces="north south east west")
    for a, b in (((5.1, y + 2.1, 6.3), (6.1, y + 3.0, 9.7)), ((9.9, y + 2.1, 6.3), (10.9, y + 3.0, 9.7)),
                 ((6.3, y + 2.1, 5.1), (9.7, y + 3.0, 6.1)), ((6.3, y + 2.1, 9.9), (9.7, y + 3.0, 10.9))):
        p.box(a, b, rim)
    p.tier(8, 8, 2.6, y + 1.3, y + 1.4, lambda q, n: mix(0x14040A, 0x4A0E1A, math.hypot(q[0] - 8, q[2] - 8) / 2.6), faces="up")
    p.box((7.2, y + 1.4, 7.2), (8.8, y + 3.3, 8.8), ball([0x5A3A10, 0x8C6420, 0xC09438, 0xE8C868], np.array([8, y + 1.6, 8]), 0.4, 3.2, 0.5), "north south east west up")
    return p


PETAL_WHITE = [0xA4ABC0, 0xC4CADA, 0xDDE1EC, 0xF1F3F9, 0xFFFFFF]
GOLD = [0xA8741A, 0xD8A030, 0xF6CE5C, 0xFFF0B0]


def purity_flower():
    """Цветок Чистоты: лилия — наружные лепестки отогнуты, внутренние стоят чашей, золотые тычинки светятся."""
    p = Plant("purity_flower")
    p.box((7.5, 0, 7.5), (8.5, 7.6, 8.5), stalk(GREEN, 0, 8), "north south east west")
    p.leaf((8, 0.6, 7.6), "n", 45, 2.6, 5.8, blade(GREEN, 0.9, 0.35))
    p.leaf((8, 1.6, 8.4), "s", 45, 2.6, 5.2, blade(GREEN, 0.9, 0.35))
    p.leaf((8.4, 0.9, 8), "e", 22.5, 2.4, 5.0, blade(GREEN, 0.9, 0.35))
    p.tier(8, 8, 1.1, 7.2, 8.2, stalk(GREEN, 4, 8), faces="north south east west down")
    outer = blade(PETAL_WHITE, 0.85, 0.5)
    for way in "nsew":
        p.leaf((8, 8.0, 8), way, 22.5, 3.6, 6.2, outer)
    inner = blade([0xB6BED2, 0xD2D8E6, 0xE8ECF4, 0xF8FAFD, 0xFFFFFF], 0.85, 0.5)
    for way in "nsew":
        d = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}[way]
        p.leaf((8 + d[0] * 0.5, 8.2, 8 + d[1] * 0.5), way, 45, 3.2, 4.8, inner)
    for i, (dx, dz) in enumerate(((0, 0), (0.9, 0.5), (-0.8, 0.6), (0.3, -0.9))):
        h = 11.4 if i == 0 else 10.6 - i * 0.2
        p.box((8 + dx - 0.2, 8.2, 8 + dz - 0.2), (8 + dx + 0.2, h, 8 + dz + 0.2), flat(0xE8E4B0), "north south east west")
        p.box((8 + dx - 0.45, h, 8 + dz - 0.45), (8 + dx + 0.45, h + 0.8, 8 + dz + 0.45), lambda q, n: GOLD[3] if n[1] > 0 else GOLD[2], glow=True)
    return p


NIGHT = [0x16204E, 0x22327C, 0x3450A8, 0x4E72CE, 0x7A9CEC]
NIGHT_LIT = [0x4A64C0, 0x6E8CE4, 0x96B4FA, 0xBCD4FF, 0xE4F0FF]


def night_bloom():
    """Ночецвет днём: закрытый бутон, лепестки сложены остроконечным куполом."""
    p = Plant("night_bloom")
    p.box((7.5, 0, 7.5), (8.5, 7.0, 8.5), stalk(GREEN, 0, 7), "north south east west")
    p.leaf((8, 0.4, 7.6), "n", 22.5, 2.8, 5.6, blade(GREEN, 0.9, 0.4))
    p.leaf((8, 1.2, 8.4), "s", 45, 2.6, 5.0, blade(GREEN, 0.9, 0.4))
    p.leaf((7.6, 0.8, 8), "w", 22.5, 2.6, 5.2, blade(GREEN, 0.9, 0.4))

    def bud(q, n):
        k = ball(NIGHT, np.array([8, 8.6, 8]), 0.6, 4.6, 0.1, (1, 1.6, 1))(q, n)
        a = math.atan2(q[2] - 8, q[0] - 8)
        return mix(k, NIGHT[0], 0.45) if abs(math.sin(a * 2 + (q[1] - 7) * 0.35)) < 0.24 else k  # швы между лепестками
    p.tier(8, 8, 1.5, 6.6, 7.4, stalk(GREEN, 3, 8), faces="north south east west down")
    for y0, y1, r in ((7.4, 8.3, 1.9), (8.3, 10.2, 2.3), (10.2, 11.4, 1.8), (11.4, 12.4, 1.15), (12.4, 13.2, 0.55)):
        p.tier(8, 8, r, y0, y1, bud, faces="north south east west up" + (" down" if y0 < 8 else ""))
    return p


def night_bloom_lit():
    """Ночецвет ночью: раскрытая звезда — восемь светящихся лепестков в два ряда и сияющая сердцевина."""
    p = Plant("night_bloom_lit")
    p.box((7.5, 0, 7.5), (8.5, 8.0, 8.5), stalk(GREEN, 0, 7), "north south east west")
    p.leaf((8, 0.4, 7.6), "n", 22.5, 2.8, 5.6, blade(GREEN, 0.9, 0.4))
    p.leaf((8, 1.2, 8.4), "s", 45, 2.6, 5.0, blade(GREEN, 0.9, 0.4))
    p.leaf((7.6, 0.8, 8), "w", 22.5, 2.6, 5.2, blade(GREEN, 0.9, 0.4))
    p.tier(8, 8, 1.2, 7.4, 8.2, stalk(GREEN, 3, 8), faces="north south east west down")
    for way in "nsew":
        p.leaf((8, 8.1, 8), way, 0, 3.6, 6.6, blade(NIGHT_LIT[:4], 0.9, 0.42), glow=True, spin=45)
        p.leaf((8, 8.4, 8), way, 22.5, 3.6, 6.8, blade(NIGHT_LIT, 0.9, 0.42), glow=True)
    for way in "nsew":
        p.leaf((8, 8.6, 8), way, 45, 2.4, 3.8, blade(NIGHT_LIT[1:], 0.9, 0.42), glow=True)
    p.tier(8, 8, 1.0, 8.4, 9.8, lambda q, n: 0xFFFBD0 if n[1] > 0 else 0xF6E690, faces="north south east west up", glow=True)
    return p


HONEY = [0x7A4A0C, 0xA66A14, 0xCC8E20, 0xEBB236, 0xFBD466, 0xFFEFA8]


def honey_bell():
    """Медовый колокольчик: дуга стебля с тремя висячими колокольцами, под каждым — светящаяся капля нектара."""
    p = Plant("honey_bell")
    st = [0x3E5214, 0x566E1C, 0x728C28, 0x92AC3C, 0xB2C858]
    seg = stalk(st, -6, 14)
    p.box((11.6, 0, 7.6), (12.4, 9.6, 8.4), stalk(st, 0, 12), "north south east west")
    p.box((11.62, 9.4, 7.61), (12.38, 12.6, 8.39), seg, "north south east west up", rot=("z", 45, (12, 9.6, 8)))
    p.box((5.6, 11.5, 7.62), (10.2, 12.2, 8.38), seg, "north south up down west east")
    p.box((1.9, 11.36, 7.63), (6.0, 12.0, 8.37), seg, "north south up down west", rot=("z", 22.5, (5.8, 11.8, 8)))
    for way, tilt, base, w, ln in (("n", 22.5, (12, 0.3, 7.8), 2.8, 5.8), ("s", 22.5, (12, 0.5, 8.2), 2.8, 5.4), ("w", 45, (11.8, 0.8, 8), 2.6, 6.2), ("e", 45, (12.2, 0.4, 8), 2.4, 4.2)):
        p.leaf(base, way, tilt, w, ln, blade(st, 0.9, 0.4))
    for cx, top, s, dz in ((9.1, 11.6, 0.92, 0.0), (5.5, 11.6, 0.8, 0.0), (2.3, 10.4, 0.64, 0.0)):
        cz = 8 + dz
        skin = ball(HONEY, np.array([cx, top - 2.6 * s, cz]), 0.8, 5.0, 0.15, (1, 1.5, 1))
        p.box((cx - 0.25, top - 0.8, cz - 0.25), (cx + 0.25, top, cz + 0.25), flat(st[1]), "north south east west")
        for y0, y1, r in ((0.8, 1.5, 0.95), (1.5, 2.7, 1.45), (2.7, 3.7, 1.7)):
            p.tier(cx, cz, r * s, top - y1 * s, top - y0 * s, skin, faces="north south east west up")
        # отогнутый край — кольцо из четырёх планок, снизу тёмная глубина
        R, b = 2.1 * s, top - 4.3 * s
        lip = ball(HONEY, np.array([cx, b - 2, cz]), 2.0, 5.4, 0.15)
        p.tier(cx, cz, R, b, top - 3.7 * s, lip, faces="north south east west up")
        p.tier(cx, cz, R, b, b + 0.01, lambda q, n, cx=cx, cz=cz, R=R: HONEY[4] if math.hypot(q[0] - cx, q[2] - cz) > R * 0.74 else 0x5A300A, faces="down")
        d = 0.42 * s + 0.12
        p.box((cx - d, b - 1.5 * s, cz - d), (cx + d, b - 0.1, cz + d), lambda q, n, b=b, s=s: 0xFFFBE0 if q[1] > b - 0.7 * s else 0xFFD868, glow=True)
    return p


ASH_STEM = [0x1E1B24, 0x302C38, 0x474254, 0x625C72, 0x827C94]
BRACT = [0x30263E, 0x4A3A5E, 0x67537F, 0x8872A2]
FLUFF = [0x9C8CC4, 0xC2B4E2, 0xE2D8F6, 0xFFFFFF]


def ash_thistle():
    """Пепельный чертополох: колючие листья розеткой, головки-шары в чешуе и пучок бледного светящегося пуха."""
    p = Plant("ash_thistle")

    def spiny(s, t, below):  # зубчатый лист: край пилой
        w = (0.55 + 0.45 * abs(math.sin(s * math.pi * 3.6))) * (1 - s ** 2.2) + 0.05
        if abs(t) > w:
            return None
        return tone(ASH_STEM, 1.2 + 2.0 * s + (1.0 if abs(t) < 0.18 else 0) - (0.8 if below else 0) - abs(t))
    for way, tilt, ln in (("n", 22.5, 6.4), ("s", 22.5, 6.0), ("e", 22.5, 6.6), ("w", 22.5, 6.2)):
        p.leaf((8, 0.2, 8), way, tilt, 3.6, ln, spiny)
    for way in "nsew":
        p.leaf((8, 0.35, 8), way, 0, 3.2, 6.4, spiny, spin=45)
    p.box((7.5, 0, 7.5), (8.5, 7.4, 8.5), stalk(ASH_STEM, 0, 8), "north south east west")
    p.leaf((8, 4.2, 8), "w", 45, 2.4, 3.8, spiny)
    p.box((8.1, 3.6, 7.62), (8.86, 8.6, 8.38), stalk(ASH_STEM, 0, 8), "north south east west", rot=("z", -45, (8.5, 3.9, 8)))
    for cx, y, cz, r in ((8, 8.9, 8, 1.9), (12.2, 7.6, 8, 1.35)):
        def scales(q, n, cx=cx, y=y, cz=cz, r=r):
            a = math.atan2(q[2] - cz, q[0] - cx)
            row = (q[1] - y) / r * 2.4
            k = 1.9 + float(np.dot((np.asarray(q) - (cx, y, cz)) / r, SUN)) * 1.2
            return tone(BRACT, k + (0.8 if (a * 5 / math.pi + (round(row) % 2) * 0.5 + 20) % 1 < 0.5 else -0.4))
        for k0, k1, rr in ((-1.0, -0.6, 0.62), (-0.6, 0.3, 1.0), (0.3, 0.75, 0.82)):
            p.tier(cx, cz, r * rr, y + r * k0, y + r * k1, scales, faces="north south east west up" + (" down" if k0 == -1 else ""))
        # пух: расширяющийся пучок из скрещённых плоскостей, светится

        def tuft(q, n, cx=cx, cz=cz, y=y, r=r):
            h = (q[1] - y - r * 0.7) / (r * 1.75)
            u = (q[0] - cx + q[2] - cz) / r
            top = 1.0 - 0.32 * abs(u) - 0.24 * (int(u * 4 + 40) % 2)
            if h > top or abs(u) > 0.62 + h * 0.75:
                return None
            return tone(FLUFF, 0.4 + h * 3.0)
        for ang in (0, 45):
            for ax in "xz":
                a = (cx - r * 1.35, y + r * 0.7, cz) if ax == "x" else (cx, y + r * 0.7, cz - r * 1.35)
                b = (cx + r * 1.35, y + r * 2.45, cz) if ax == "x" else (cx, y + r * 2.45, cz + r * 1.35)
                p.box(a, b, tuft, "north south" if ax == "x" else "east west", rot=("y", ang, (cx, y, cz)) if ang else None, glow=True)
    return p


GRASS = [0x103436, 0x174A48, 0x21665E, 0x30867A, 0x4CA898]


def glimmer_grass():
    """Мерцающая трава: шесть вееров тонких изогнутых стеблей, кончики светятся."""
    p = Plant("glimmer_grass")
    r = random.Random(41)

    def fan(n_blades, hmin, hmax, W):
        blades = []
        for i in range(n_blades):
            x = (i + 0.5) * W / n_blades + r.uniform(-0.6, 0.6)
            blades.append((x, r.uniform(hmin, hmax), r.choice((-1, 1)) * r.uniform(0.4, 2.6)))

        def hit(u, h):
            for x, H, lean in blades:
                if h <= H and abs(u - (x + lean * (h / H) ** 2)) < (0.62 if h < H * 0.4 else 0.42 if h < H * 0.8 else 0.27):
                    return h / H, H
            return None
        return hit
    c = 0.05
    for i, (ax, ang, off, hmin, hmax) in enumerate((("x", 45, 0, 8, 14), ("z", 45, 0, 8, 14), ("x", 0, -4.2, 5, 10), ("x", 0, 4.4, 5, 10),
                                                   ("z", 0, -4.0, 5, 9), ("z", 0, 4.2, 5, 9))):
        hit = fan(7, hmin, hmax, 14)

        def paint(q, n, ax=ax, hit=hit, lit=False):
            h = hit((q[0] if ax == "x" else q[2]) - 1, q[1])
            if h is None:
                return None
            s, H = h
            glows = q[1] > H - (3 if H > 9 else 2)
            if lit:
                return (LIGHT[2] if q[1] > H - 1 else LIGHT[1] if q[1] > H - 2 else 0x5AD8C8) if glows else None
            return None if glows else tone(GRASS, 0.3 + s * 4.6)
        for lit in (False, True):
            a = (1, 0, 8 + off) if ax == "x" else (8 + off, 0, 1)
            b = (15, 15, 8 + off) if ax == "x" else (8 + off, 15, 15)
            p.box(a, b, lambda q, n, lit=lit, paint=paint: paint(q, n, lit=lit), "north south" if ax == "x" else "east west",
                  rot=("y", ang, (8, 8, 8)) if ang else None, glow=lit, shade=False)
    return p


SILVER_TRUNK = [0x59606C, 0x7E8591, 0xA6ACB6, 0xBBC0C9, 0xCBD0D7, 0xE2E6EB]
SILVER_LEAF = [0x2C5054, 0x44706C, 0x63928A, 0x86B2A8, 0xAED2C8, 0xDDF2EC]
HONEY_TRUNK = [0x2E1C0C, 0x4A3012, 0x684418, 0x865C22, 0xA67830]
HONEY_LEAF = [0x7A4C0A, 0xA06A14, 0xC48A1C, 0xE4AC2C, 0xF8CC50, 0xFFE68C]
VEIL_TRUNK = [0x241F40, 0x352E5A, 0x4A4276, 0x645C94, 0x8A84B8]
VEIL_LEAF = [0x15354F, 0x1E4A68, 0x2A6284, 0x3A7A9C, 0x5594B4, 0x7CB8D0]
WAYS = {"n": (0, -1), "s": (0, 1), "e": (1, 0), "w": (-1, 0)}


def silverwood_sapling():
    """Саженец серебрянника: стройный стволик, овальные листья ярусами, кверху мельче."""
    p = Plant("silverwood_sapling")
    p.box((7.45, 0, 7.45), (8.55, 10.4, 8.55), stalk(SILVER_TRUNK, 0, 11, 1.0), "north south east west up")
    for y, w, ln, tilt, ways in ((3.4, 3.2, 5.0, 22.5, "ew"), (4.8, 3.4, 5.4, 22.5, "ns"), (6.6, 3.2, 5.2, 45, "ew"), (7.8, 3.0, 5.0, 45, "ns")):
        for way in ways:
            p.leaf((8, y, 8), way, tilt, w, ln, blade(SILVER_LEAF, 0.6, 0.5))
    for way in "nsew":
        p.leaf((8, 6.0, 8), way, 0, 2.8, 5.0, blade(SILVER_LEAF[:5], 0.6, 0.5), spin=45)
        p.leaf((8 + WAYS[way][0] * 0.3, 10.0, 8 + WAYS[way][1] * 0.3), way, 45, 2.4, 3.8, blade(SILVER_LEAF[1:], 0.6, 0.5))
    return p


def honeywood_sapling():
    """Саженец медового дерева: крепкий стволик, круглая крона широких золотых листьев, под ней капля мёда."""
    p = Plant("honeywood_sapling")
    p.box((7.2, 0, 7.2), (8.8, 5.2, 8.8), stalk(HONEY_TRUNK, 0, 7), "north south east west")
    p.box((7.5, 5.2, 7.5), (8.5, 9.0, 8.5), stalk(HONEY_TRUNK, 0, 8), "north south east west")
    crown = blade(HONEY_LEAF, 0.45, 0.6)
    for y, w, ln, tilt in ((6.4, 5.2, 5.8, -22.5), (7.2, 5.2, 5.6, 22.5), (8.6, 4.4, 4.6, 45)):
        for way in "nsew":
            p.leaf((8, y, 8), way, tilt, w, ln, crown)
    for y, w, ln in ((6.2, 4.8, 5.6), (8.2, 4.4, 4.8), (10.2, 3.4, 3.4)):
        for way in "nsew":
            p.leaf((8, y, 8), way, 0, w, ln, crown, spin=45)
    amber = ball([0xB8620E, 0xDC8618, 0xF4AA32, 0xFFE09A], np.array([10.6, 4.3, 8]), 0.4, 3.2, 0.1)
    p.box((10.1, 3.5, 7.5), (11.1, 5.1, 8.5), amber, "north south east west down up")
    return p


def veilwood_sapling():
    """Саженец вуальника: изогнутый стволик, длинные листья свисают плакучей кроной, на концах — огоньки."""
    p = Plant("veilwood_sapling")
    p.box((7.4, 0, 7.4), (8.6, 10.6, 8.6), stalk(VEIL_TRUNK, 0, 11), "north south east west up")
    long_leaf = blade(VEIL_LEAF, 0.9, 0.35)

    def bud(s, t, below):
        return LIGHT[2] if (s - 0.5) ** 2 + t * t * 0.25 < 0.12 else LIGHT[1] if (s - 0.5) ** 2 + t * t * 0.25 < 0.26 else None
    for y, w, ln, tilt in ((10.4, 2.8, 7.4, -45), (10.6, 2.6, 6.6, -22.5), (8.0, 2.4, 5.6, -45)):
        for way in "nsew":
            p.leaf((8, y, 8), way, tilt, w, ln, long_leaf)
            if y < 10 or tilt == -22.5:  # огонёк у кончика
                p.leaf((8 + WAYS[way][0] * 0.05, y + 0.06, 8 + WAYS[way][1] * 0.05), way, tilt, 1.6, ln,
                       lambda s, t, below: bud((s - 0.76) / 0.2, t, below) if 0.76 <= s <= 0.96 else None, glow=True)
    for way in "nsew":
        p.leaf((8, 10.9, 8), way, 0, 2.8, 5.0, long_leaf, spin=45)
        p.leaf((8, 10.6, 8), way, 45, 2.0, 3.6, long_leaf)
    return p


ROOT = [0x2A2748, 0x413E70, 0x5C5A98, 0x7E7EBE, 0xA8AADC]


def _root(p, y0, y1, r, x=8.0, z=8.0):
    """Корень — ровный витой жгут без колец и ступенек: три жилы нарисованы спиралью на восьмигранном стволе,
    виток укладывается в блок целиком, поэтому плеть из нескольких блоков идёт без стыка."""
    def skin(q, n):
        a = math.atan2(q[2] - z, q[0] - x)
        k = (3 * a / (2 * math.pi) + q[1] * 2 / 16) % 1            # положение поперёк жилы: 0 и 1 — борозда
        round_ = math.sin(math.pi * k)                              # жила круглая: светлее посередине
        side = -0.55 * (q[0] - x) / r * 0.7 - 0.45 * (q[2] - z) / r * 0.7
        return tone(ROOT, 0.3 + 2.3 * round_ + side + (hash3((round(q[0] * 2), round(q[1] * 2), round(q[2] * 2)), 7) - 0.5) * 0.5)
    p.tier(x, z, r, y0, y1, skin, faces="north south east west" + ("" if y0 <= 0 else " down"))


def _hairs(p, y1, y0, seed, lit=0):
    """Тонкие волоски-корешки: две скрещённые плоскости, на концах — искры света."""
    r = random.Random(seed)
    strands = [(r.uniform(2.5, 13.5), r.uniform(y0, y0 + (y1 - y0) * 0.55), r.uniform(0, 6.28)) for _ in range(5)]

    def paint(q, n, lit_pass, ax):
        u, y = (q[0] if ax == "x" else q[2]), q[1]
        for i, (x, end, ph) in enumerate(strands):
            if (i % 2 == 0) != (ax == "x"):
                continue
            top = 8 + (x - 8) * min(1.0, (y1 - y) / 4.0)  # от корня вбок и вниз
            if y >= end and abs(u - top - math.sin(y * 0.7 + ph) * 0.45) < 0.3:
                tip = y < end + 1.1
                if lit_pass:
                    return LIGHT[1] if tip and i < lit else None
                return None if tip and i < lit else tone(ROOT, 1.4 + (y1 - y) * 0.16)
        return None
    for lp in (False, True):
        for ax in "xz":
            a, b = ((1, y0, 8), (15, y1, 8)) if ax == "x" else ((8, y0, 1), (8, y1, 15))
            p.box(a, b, lambda q, n, lp=lp, ax=ax: paint(q, n, lp, ax), "north south" if ax == "x" else "east west", rot=("y", 45, (8, 8, 8)), glow=lp, shade=False)


def veil_roots():
    """Вуаль-корень: живой витой корень (концы сходятся — плеть из блоков без ступенек) и волоски."""
    p = Plant("veil_roots")
    _root(p, 0, 16, 1.15)
    _hairs(p, 15, 2, 5, lit=2)
    return p


def veil_roots_tip():
    """Кончик корня: сужается и держит светящуюся каплю-плод."""
    p = Plant("veil_roots_tip")
    for y0, y1, r in ((12, 16, 1.15), (9, 12, 1.0), (6.6, 9, 0.8)):
        _root(p, y0, y1, r)
    _hairs(p, 15, 5, 6, lit=1)
    drop = ball([0x3A8CC8, 0x5CB8E8, 0x9FE6FF, 0xE6FCFF], np.array([8, 4.4, 8]), 0.4, 3.3, 0.1, (1, 1.3, 1))
    for y0, y1, r in ((5.6, 6.8, 0.8), (3.4, 5.6, 1.5), (2.4, 3.4, 1.15), (1.7, 2.4, 0.6)):
        p.tier(8, 8, r, y0, y1, drop, faces="north south east west up down", glow=True)
    for way in "nsew":  # чашелистики над каплей
        p.leaf((8, 6.9, 8), way, -45, 1.5, 2.6, blade(ROOT, 0.8, 0.4))
    return p


# ---------- друзы Шардита ----------
# У каждой первичной эссенции свой облик: по силуэту видно стихию ещё до цвета.

FOOT = [0x2A2730, 0x3A3642, 0x4C4756, 0x625C6C, 0x7A7484]
SHARD = {"ignis": [0x5A1208, 0x962010, 0xD0401A, 0xF07028, 0xFFAE4A, 0xFFE9A0], "aqua": [0x0C2A5C, 0x164A92, 0x2A74C8, 0x4CA4E8, 0x8AD0FA, 0xDCF6FF],
         "terra": [0x22300F, 0x3C5218, 0x5C7A26, 0x82A23A, 0xAECB62, 0xE2F0A8], "ventus": [0x7A7440, 0xA69E5C, 0xCCC582, 0xE8E2AA, 0xF8F5D2, 0xFFFFF4],
         "ordo": [0x5E608C, 0x8688B4, 0xAEB2D6, 0xD0D4EE, 0xEAECFA, 0xFFFFFF], "chaos": [0x100A1A, 0x1E1630, 0x32244E, 0x4C3876, 0x7A58B4, 0xD89CFF]}
SHARP = ((0.0, 0.62, 1.0), (0.62, 0.78, 0.76), (0.78, 0.9, 0.5), (0.9, 1.0, 0.24))
NEEDLE = ((0.0, 0.7, 1.0), (0.7, 0.9, 0.7), (0.9, 1.0, 0.36))
DOME = ((0.0, 0.7, 1.0), (0.7, 0.86, 0.86), (0.86, 0.96, 0.62), (0.96, 1.0, 0.34))


def prism(p, x, z, h, r, pal, lean=None, y0=0.3, form=SHARP, seed=0, sides=6, warm=0.0):
    """Кристалл от точки (x, y0, z): грани считаются по углу вокруг оси, ребро между светлыми гранями блестит,
    к вершине светлее, у породы темнее, наискось — перелом граней. lean — (ось, угол) наклона от основания."""
    rnd = random.Random(seed * 31 + 7)
    turn, cut = rnd.uniform(0, 1), rnd.uniform(0.3, 0.6)
    rot = (lean[0], lean[1], (x, y0, z)) if lean else None

    def skin(q, n):
        a = math.atan2(q[2] - z, q[0] - x) * sides / (2 * math.pi) + turn
        mid = (round(a) - turn) * 2 * math.pi / sides
        N = np.array([math.cos(mid), 0.35, math.sin(mid)]) / 1.06
        lit = float(N @ SUN)
        u = (q[1] - y0) / h
        k = 1.05 + 2.1 * lit + 1.6 * u + warm
        if n[1] == 1:
            k += 0.5
        if abs(a - round(a)) > 0.4 and lit > 0.1:
            k += 0.8
        if u - 0.12 * (a - round(a)) > cut:
            k += 0.35
        if q[1] - y0 < 1.0:
            k -= 0.6
        return tone(pal, k)
    for a, b, w in form:
        if r * w < 0.55:  # тонкий кончик — просто брусок
            p.box((x - r * w, y0 + h * a, z - r * w), (x + r * w, y0 + h * b, z + r * w), skin, "north south east west up", rot=rot, glow=True)
        else:
            p.tier(x, z, r * w, y0 + h * a, y0 + h * b, skin, faces="north south east west up", rot=rot, glow=True)


def foot(p, lumps, pal=FOOT):
    """Порода, из которой растут кристаллы: несколько пологих камней разной высоты."""
    for x, z, r, h in lumps:
        def skin(q, n, x=x, z=z, r=r, h=h):
            k = 1.2 + 1.3 * q[1] / h + {(0, 1, 0): 0.8, (-1, 0, 0): 0.4, (0, 0, -1): 0.2}.get(tuple(n), -0.4) + (hash3((round(q[0] * 1.6), q[1], round(q[2] * 1.6)), 11) - 0.5) * 1.4
            return tone(pal, k)
        p.tier(x, z, r, 0, h, skin, faces="north south east west up")
        if h > 1.2:
            p.tier(x - 0.2, z - 0.1, r * 0.68, h, h + 0.5, skin, faces="north south east west up")


def druse(e):
    p = Plant(f"{e}_shardite")
    p.light = {"block_light": 11, "sky_light": 11, "ambient_occlusion": False}
    return p, SHARD[e]


def ignis_shardite():
    """Огонь: языки пламени — узкие острые кристаллы веером."""
    p, c = druse("ignis")
    foot(p, ((8, 8, 4.4, 0.9), (5.2, 10.4, 2.2, 1.3), (11.2, 6.2, 2.0, 0.7)))
    prism(p, 8, 8, 13, 1.55, c, seed=1)
    prism(p, 6.6, 7.4, 10, 1.2, c, ("z", 22.5), seed=2)
    prism(p, 9.6, 8.6, 9.2, 1.25, c, ("z", -22.5), seed=3)
    prism(p, 8.3, 6.4, 8.4, 1.1, c, ("x", -22.5), seed=4)
    prism(p, 7.6, 9.8, 10.2, 1.15, c, ("x", 22.5), seed=5)
    prism(p, 10.2, 7.2, 5.2, 0.8, c, ("z", -45), seed=6)
    prism(p, 5.8, 9.0, 5.4, 0.8, c, ("z", 45), seed=7)
    return p


def aqua_shardite():
    """Вода: гладкие купола-капли разной высоты, как застывшая волна."""
    p, c = druse("aqua")
    foot(p, ((8, 8, 4.8, 0.8), (11, 10.6, 2.2, 1.1)))
    for i, (x, z, h, r) in enumerate(((6.2, 6.6, 10.4, 2.1), (9.7, 7.0, 8.0, 1.9), (7.4, 10.2, 7.0, 2.0), (11.2, 9.8, 5.0, 1.6), (4.2, 9.4, 4.8, 1.5), (9.4, 12.2, 3.6, 1.3), (12.2, 6.2, 3.2, 1.2), (6.6, 3.8, 3.8, 1.3))):
        prism(p, x, z, h, r, c, form=DOME, sides=9, seed=20 + i)
    return p


def terra_shardite():
    """Земля: коренастые кубы, вросшие друг в друга под разными углами."""
    p, c = druse("terra")
    foot(p, ((8, 8, 5.2, 1.0), (4.6, 6.4, 2.2, 1.4), (11.4, 11.0, 2.2, 1.2)))

    def cube(x, y, z, r, rot, seed):
        turn = {"x": I.rx, "y": I.ry, "z": I.rz}[rot[0]](rot[1])

        def skin(q, n):
            k = 1.7 + 2.9 * float(turn @ np.array(n, float) @ SUN) + (seed % 3 - 1) * 0.35   # у каждого куба свой свет
            u, v = [(q[i] - (x, y, z)[i]) / r for i in range(3) if n[i] == 0]
            if u * (1 if seed % 2 else -1) + v > 1.2:       # скол на углу
                k += 0.8
            if max(abs(u), abs(v)) > 1 - 0.5 / r:           # кромка: к свету — блик, книзу — тень
                k += 0.8 if (v if n[1] == 0 and n[0] == 0 else u if n[0] else -u) > 0 else -0.5
            return tone(c, k)
        p.box((x - r, y - r, z - r), (x + r, y + r, z + r), skin, rot=rot and (*rot, (x, y, z)), glow=True)
    for a in ((7.4, 4.2, 7.6, 3.0, ("y", 22.5), 1), (10.6, 2.8, 9.8, 2.2, ("z", 22.5), 2), (5.0, 2.6, 10.6, 2.0, ("x", -22.5), 3), (8.6, 7.6, 7.0, 1.7, ("x", 22.5), 4),
              (10.4, 2.0, 5.2, 1.6, ("y", -22.5), 5), (4.2, 1.9, 5.6, 1.4, ("z", -22.5), 6), (6.6, 7.9, 8.8, 1.0, ("y", 45), 7)):
        cube(*a)
    return p


def ventus_shardite():
    """Воздух: сноп тончайших игл, расходящихся от одной точки."""
    p, c = druse("ventus")
    foot(p, ((8, 8, 3.6, 0.8), (10.6, 9.6, 1.6, 0.6)))
    r = random.Random(4)
    for i, (ax, ang, n) in enumerate(((None, 0, 5), ("z", 22.5, 4), ("z", -22.5, 4), ("x", 22.5, 4), ("x", -22.5, 4), ("z", 45, 2), ("z", -45, 2), ("x", 45, 2), ("x", -45, 2))):
        for j in range(n):
            h = r.uniform(9.5, 13.5) if not ax else r.uniform(8, 11.5) if abs(ang) < 40 else r.uniform(5.5, 8)
            prism(p, 8 + r.uniform(-1.6, 1.6), 8 + r.uniform(-1.6, 1.6), h, r.uniform(0.32, 0.5), c, (ax, ang) if ax else None, form=NEEDLE, sides=4, seed=40 + i * 5 + j, warm=0.3)
    return p


def ordo_shardite():
    """Порядок: один безупречный столп и четыре равных спутника по сторонам света."""
    p, c = druse("ordo")
    foot(p, ((8, 8, 5.0, 0.8), (8, 8, 3.4, 1.4)))
    prism(p, 8, 8, 13, 2.2, c, y0=0.8, seed=60, sides=8)
    for i, (x, z) in enumerate(((8, 3.6), (12.4, 8), (8, 12.4), (3.6, 8))):
        prism(p, x, z, 6.6, 1.15, c, y0=0.5, seed=61, sides=8)
    for i, (x, z) in enumerate(((5.0, 5.0), (11.0, 5.0), (11.0, 11.0), (5.0, 11.0))):
        prism(p, x, z, 3.6, 0.8, c, y0=0.5, seed=62, sides=8)
    return p


def chaos_shardite():
    """Хаос: тёмные осколки торчат куда попало, в изломах — сиреневый огонь."""
    p, c = druse("chaos")
    foot(p, ((7.4, 8.4, 4.4, 1.2), (11.0, 6.4, 2.4, 0.7), (5.0, 5.0, 1.8, 0.9)))
    for i, (x, z, h, r, lean) in enumerate(((7.0, 8.4, 12.6, 1.7, ("z", -22.5)), (9.4, 7.0, 8.6, 1.4, ("x", -22.5)), (6.0, 9.6, 7.0, 1.5, ("z", 45)), (8.4, 10.2, 9.4, 1.1, ("x", 22.5)),
                                            (10.2, 9.2, 6.4, 1.2, ("z", -45)), (7.6, 6.2, 5.6, 1.0, ("x", -45)), (5.6, 7.0, 10.0, 0.8, None))):
        prism(p, x, z, h, r, c, lean, seed=80 + i, sides=5)
    return p


PLANTS = {f.__name__: f for f in (glowcap, jelly_bulb, corpse_flower, purity_flower, night_bloom, night_bloom_lit, honey_bell, ash_thistle, glimmer_grass,
                                  silverwood_sapling, honeywood_sapling, veilwood_sapling, veil_roots, veil_roots_tip, ignis_shardite, aqua_shardite, terra_shardite,
                                  ventus_shardite, ordo_shardite, chaos_shardite)}
POTTED = ("glowcap", "honey_bell", "silverwood_sapling", "honeywood_sapling", "veilwood_sapling")
STATES = {"night_bloom": {"lit=false": "night_bloom", "lit=true": "night_bloom_lit"}, "veil_roots": {"tip=false": "veil_roots", "tip=true": "veil_roots_tip"}}
ICONS = {"veil_roots_tip": "veil_roots"}   # модель → предмет, если имена разные
NO_ICON = ("night_bloom_lit", "veil_roots")


def main():
    names = sys.argv[1:] or list(PLANTS)
    for n in names:
        p = PLANTS[n]().write()
        if n not in NO_ICON:
            p.icon(ICONS.get(n, n))
        if n in POTTED:
            p.potted(f"potted_{n}")
        block = n.replace("_lit", "").replace("_tip", "")
        # четыре поворота — соседние кусты не близнецы
        if n.endswith("_shardite"):  # растёт на любой грани; на полу и потолке — четыре поворота
            m = {"model": f"arcanum:block/{n}"}
            turns = [{}, {"y": 90}, {"y": 180}, {"y": 270}]
            write_json("blockstates", n, {"variants": {
                "facing=up": [{**m, **t} for t in turns], "facing=down": [{**m, "x": 180, **t} for t in turns], "facing=north": {**m, "x": 90},
                "facing=east": {**m, "x": 90, "y": 90}, "facing=south": {**m, "x": 90, "y": 180}, "facing=west": {**m, "x": 90, "y": 270}}})
            print(n, "брусков", len(p.els), {("glow" if g else "plant"): v[1] for g, v in p.sheets.items()})
            continue
        states = {k: [{"model": f"arcanum:block/{m}", **({"y": y} if y else {})} for y in (0, 90, 180, 270)]
                  for k, m in STATES.get(block, {"": block}).items()}
        write_json("blockstates", block, {"variants": states})
        quads = sum(len(ps) for _, ps, _ in p.els)
        print(n, "брусков", len(p.els), "граней", quads, "развёртка", {("glow" if g else "plant"): s[1] for g, s in p.sheets.items()})


if __name__ == "__main__":
    main()
