"""Полёт и рыбалка (п. 4.146): ткань ковра, удочка, рыбы, поплавок, аквариум, рецепты, находки, журнал, переводы, глава книги.
Рыбы — fish_art.py, звуки — GenSounds, блюда — GenItems, достижения — GenAdvancements.
Запуск из корня мода: python tools/GenAngling.py [art] [data] (повторный запуск ничего не дублирует)."""
import json
import math
import pathlib
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).parent))
import GenTower as G  # noqa: E402
import fish_art as FA  # noqa: E402

FISH = list(FA.FISH)


def save(a, name):
    p = G.ASSETS / "textures" / f"{name}.png"
    p.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(np.clip(np.rint(a), 0, 255).astype("uint8"), "RGBA").save(p)


def pal(*c):
    return np.array([[(v >> 16) & 255, (v >> 8) & 255, v & 255] for v in c], float)


GOLD = pal(0x5A3A0C, 0x946414, 0xC8962A, 0xEFC44E, 0xFFEEA0)
CLOUD = pal(0x6E7AB0, 0x98A4D4, 0xC4CEF0, 0xE4EAFC, 0xFFFFFF)
BRASS = pal(0x3E2A10, 0x6C4C20, 0x9C7434, 0xC89E50, 0xF0D080)
SILVER = pal(0x2C3446, 0x55637C, 0x8595AE, 0xB8C6DA, 0xF0F6FF)
WOOD = pal(0x2E1C10, 0x4E321C, 0x70492A, 0x93653C, 0xB98A58)
CORK = pal(0x4A2A14, 0x7A4A22, 0xA86C34, 0xCE9450, 0xECC080)


def noise(seed, h, w, cy, cx):
    r = np.random.default_rng(seed).uniform(-1, 1, (cy + 1, cx + 1))
    y, x = np.mgrid[0:h, 0:w]
    u, v = x / w * cx, y / h * cy
    i, j = u.astype(int), v.astype(int)
    f, g = u - i, v - j
    f, g = f * f * (3 - 2 * f), g * g * (3 - 2 * g)
    return (r[j, i] * (1 - f) + r[j, i + 1] * f) * (1 - g) + (r[j + 1, i] * (1 - f) + r[j + 1, i + 1] * f) * g


# ---------- ткань ковра: 24×40, пиксель ткани — пиксель блока ----------

def star(x, y, cx, cy, r, n=8, inner=0.42, turn=0.0):
    """Звезда с n лучами: 0 — край, больше — внутри."""
    a = np.arctan2(y - cy, x - cx) + turn
    q = np.hypot(x - cx, y - cy)
    k = np.abs(((a * n / (2 * math.pi)) % 1) - 0.5) * 2                               # 1 — на луче, 0 — между
    return r * (inner + (1 - inner) * k**1.6) - q


def carpet():
    w, h = 24, 40
    y, x = np.mgrid[0:h, 0:w] + 0.5
    lvl = 0.80 + 0.05 * noise(1, h, w, 7, 5) + 0.03 * np.random.default_rng(2).uniform(-1, 1, (h, w))
    edge = np.minimum(np.minimum(x, w - x), np.minimum(y - 2, h - 2 - y))              # расстояние до края ткани (бахрома — сверх неё)
    field = edge > 4.6
    lvl = np.where(field, lvl * 0.72, lvl)                                            # поле темнее каймы
    lvl += np.where(field & (np.abs(np.hypot((x - 12) / 6.2, (y - 20) / 11.5) - 1) < 0.10), 0.16, 0)   # медальон — ворс светлее
    lvl += np.where(field & (np.hypot((x - 12) / 6.2, (y - 20) / 11.5) < 0.9), 0.07, 0)
    a = np.where(edge > 0, 255.0, 0.0)
    fr = (edge <= 0) & ((np.floor(x) % 3) != 2)                                       # бахрома: пряди вразнобой по длине
    out = (y < 2) | (y > h - 2)
    long = (np.floor(x) * 7 % 5) > 1
    tip = (y < 1) | (y > h - 1)
    a = np.where(out, np.where(fr & (~tip | long), 255.0, 0.0), a)
    corner = (np.minimum(x, w - x) < 1) & (np.minimum(y - 2, h - 2 - y) < 1) & (np.minimum(y - 2, h - 2 - y) > 0)
    a = np.where(corner, 0, a)
    base = np.dstack([np.repeat((lvl * 255)[..., None], 3, 2), np.where(out, 0.0, a)])      # бахрома целиком золотая, под ней ткани нет
    save(base, "entity/flying_carpet")

    t = np.zeros((h, w, 4))

    def ink(m, k):
        k = np.clip(np.rint(np.broadcast_to(k, m.shape)), 0, 4).astype(int)
        t[m, :3] = GOLD[k][m]
        t[m, 3] = 255

    ink(out & (a > 0), 2 + (np.floor(x) % 2) + np.where(tip, -1, 0))
    rim = (edge > 0) & (edge < 1) & (a > 0)
    ink(rim, 2.4 + 0.9 * np.sin(x * 0.9 + y * 0.5))
    ink((np.abs(edge - 4.4) < 0.45) & (edge > 0), 2.0)                                 # тонкая нить между каймой и полем
    # большой месяц посередине, в его чаше — искра; над и под ним плывут облака
    r = np.hypot(x - 11.6, y - 20)
    ink((r < 4.7) & (np.hypot(x - 13.7, y - 18.9) > 3.7), 3.5 - 0.13 * (x - 8) - 0.13 * (y - 16))
    ink((np.abs(x - 14) + np.abs(y - 19)) < 1.3, 4)
    for x0, y0, rows in ((7, 9, ("...33....", ".334433..", "233333332", ".1122211.")), (8, 28, ("....33..", "..334433", "23333332", ".112211."))):
        for j, row in enumerate(rows):
            for i, k in enumerate(row):
                if k != ".":
                    t[y0 + j, x0 + i] = [*CLOUD[int(k)], 255]
    for px, py, k in ((7.5, 13.5, 3), (16.5, 26.5, 3), (17.5, 14.5, 2), (6.5, 25.5, 2), (6.5, 28.5, 2), (16.5, 8.5, 2), (2.5, 11.5, 3), (21.5, 28.5, 3), (2.5, 24.5, 2), (21.5, 17.5, 2),
                      (6.5, 4.5, 3), (17.5, 35.5, 3), (12.5, 35.5, 2), (11.5, 4.5, 2)):   # россыпь мелких звёзд
        ink((np.abs(x - px) < 0.1) & (np.abs(y - py) < 0.1), k)
    save(t, "entity/flying_carpet_trim")


def rolled():
    """Значок: ковёр свёрнут в рулон наискось, край отвёрнут, перехвачен золотым шнуром."""
    n, ss = 32, 6
    y, x = (np.mgrid[0:n * ss, 0:n * ss] + 0.5) / ss
    base, trim = np.zeros((n * ss, n * ss, 4)), np.zeros((n * ss, n * ss, 4))
    c, s = math.cos(math.radians(-38)), math.sin(math.radians(-38))
    u, v = (x - 15.5) * c + (y - 16) * s, -(x - 15.5) * s + (y - 16) * c             # вдоль рулона и поперёк (вниз)
    L, R = 12.2, 5.6

    def put(im, m, col):
        im[m, :3] = np.broadcast_to(col, im.shape[:2] + (3,))[m] if np.ndim(col) < 3 else col[m]
        im[m, 3] = 255

    grey = lambda k: np.repeat((np.clip(k, 0.2, 1) * 255)[..., None], 3, 2)
    gold = lambda k: GOLD[np.clip(np.rint(k), 0, 4).astype(int)]
    # отвёрнутый край под рулоном
    flap = (u > -L) & (u < L) & (v > 2.5) & (v < 9.4)
    put(base, flap, grey(0.70 - 0.05 * (v - 3)))
    put(trim, flap & (v > 7.6), gold(2 + 0.0 * v))
    fringe = (u > -L + 0.3) & (u < L - 0.3) & (v >= 9.2) & (v < 11 + 0.5 * np.sin(np.floor(u / 1.5) * 2.1)) & ((u + 40) % 1.9 < 1.25)
    put(trim, fringe, gold(1.6 + 0.0 * v))
    # сам рулон
    q = v / R
    roll = (np.abs(q) < 1) & (u > -L) & (u < L)
    lit = 0.86 - 0.42 * np.clip(q, 0, 1) ** 1.5 + 0.12 * np.exp(-((q + 0.45) / 0.2) ** 2) - 0.18 * np.clip(-q - 0.7, 0, 1) * 3
    put(base, roll, grey(lit))
    tone = 3.4 - 2.6 * np.clip(q, 0, 1) - 1.2 * np.clip(-q - 0.7, 0, 1) * 3
    for a0, a1 in ((-L, -L + 1.3), (L - 1.3, L)):
        put(trim, roll & (u > a0) & (u < a1), gold(tone))
    for cu, cq in ((-4.6, -0.35), (5.2, 0.05)):                                        # звёзды на ворсе
        m = roll & (np.abs(u - cu) * 1.25 + np.abs(np.arcsin(np.clip(q, -1, 1)) * R - math.asin(cq) * R) * 0.8 < 2.0)
        put(trim, m, gold(tone + 0.4))
    put(trim, roll & (np.abs(u - 0.4) < 1.0), gold(tone - 0.6 + 0.8 * np.sin(q * 9)))   # шнур
    # торец: завиток
    e = np.hypot((u + L) / 0.42, v)
    end = (e < R) & (u < -L + 0.4)
    ang = np.arctan2(v, (u + L) / 0.42)
    coil = ((e / 1.9 - ang / (2 * math.pi)) % 1)
    put(base, end, grey(np.where(coil < 0.36, 0.42, 0.78)))
    put(trim, end & (e > R - 0.9), gold(2.6 - 1.4 * np.sin(ang)))
    base[end & ~(e > R - 0.9)] = base[end & ~(e > R - 0.9)]
    trim[end & (e <= R - 0.9)] = 0
    # кисть на шнуре
    k = np.hypot(x - 21.5, y - 22.6)
    put(trim, k < 1.5, gold(3 + 0.0 * x))
    m = (np.abs(x - 21.5) < 0.9 + (y - 23.5) * 0.28) & (y > 23.4) & (y < 28.6)
    put(trim, m, gold(2.2 + 1.2 * np.sin(x * 4)))

    def down(im):
        c = im.reshape(n, ss, n, ss, 4).transpose(0, 2, 1, 3, 4).reshape(n, n, ss * ss, 4)
        a = c[..., 3] > 0
        out = np.zeros((n, n, 4))
        ok = a.mean(2) >= 0.45
        rgb = (c[..., :3] * a[..., None]).sum(2) / np.maximum(a.sum(2), 1)[..., None]
        out[ok, :3], out[ok, 3] = rgb[ok], 255
        return out
    b, t = down(base), down(trim)
    solid = np.pad((b[..., 3] > 0) | (t[..., 3] > 0), 1)
    rim = ~(solid[:-2, 1:-1] & solid[2:, 1:-1] & solid[1:-1, :-2] & solid[1:-1, 2:])
    for im in (b, t):
        im[rim, :3] *= 0.55
    save(b, "item/flying_carpet")
    save(t, "item/flying_carpet_trim")


# ---------- удочка 32×32: три положения ----------

def rod(name, bow, line, float_):
    """bow — насколько согнута вершинка; line — леска видна; float_ — поплавок висит под вершинкой."""
    n, ss = 32, 8
    y, x = (np.mgrid[0:n * ss, 0:n * ss] + 0.5) / ss
    im = np.zeros((n * ss, n * ss, 4))

    def put(m, col):
        im[m, :3] = col[m]
        im[m, 3] = 255

    t = np.linspace(0, 1, 160)
    ax, ay = 3.4 + 25.2 * t + bow * 1.4 * t**3, 28.8 - 25.4 * t + bow * 9.0 * t**2.6
    d = np.full(x.shape, 99.0)
    at = np.zeros(x.shape)
    side = np.zeros(x.shape)
    for i in range(len(t) - 1):
        ex, ey = ax[i + 1] - ax[i], ay[i + 1] - ay[i]
        k = np.clip(((x - ax[i]) * ex + (y - ay[i]) * ey) / (ex * ex + ey * ey), 0, 1)
        q = np.hypot(x - ax[i] - ex * k, y - ay[i] - ey * k)
        m = q < d
        d[m] = q[m]
        at[m] = (t[i] + (t[i + 1] - t[i]) * k)[m]
        side[m] = ((x - ax[i]) * ey - (y - ay[i]) * ex)[m] / math.hypot(ex, ey)
    pick = lambda p, k: p[np.clip(np.rint(k), 0, 4).astype(int)]
    if line:                                                                           # леска идёт вдоль бланка от катушки к кольцам
        pass                                                                           # вдоль бланка её не видно: в 32 px выходила решётка
    put(d < 1.05 - 0.62 * at + (at < 0.32) * 0.35, np.where((at < 0.32)[..., None], pick(CORK, 2.4 + 1.6 * side + 0.9 * np.sin(at * 95)), pick(SILVER, 2.4 + 1.9 * side)))
    for a0, r, p in ((0.03, 1.9, SILVER), (0.32, 1.55, GOLD), (0.55, 1.2, GOLD), (0.78, 1.05, GOLD)):   # пятка и кольца
        put((np.abs(at - a0) < 0.022) & (d < r), pick(p, 2.6 + 1.3 * side))
    # катушка под рукоятью: серебряная чашка со звездой
    cx, cy = ax[62] + 2.7, ay[62] + 2.7
    r = np.hypot(x - cx, y - cy)
    put(np.hypot(x - cx + 1.5, y - cy + 1.5) < 1.1, pick(BRASS, np.full(x.shape, 2.0)))
    put(r < 3.3, pick(SILVER, 2.4 - 0.55 * (x - cx + y - cy) * 0.7))
    put(r < 2.1, pick(SILVER, np.full(x.shape, 1.0)))
    put(star(x, y, cx, cy, 2.2, 4, 0.3, math.pi / 4) > 0, pick(GOLD, np.full(x.shape, 3.4)))
    tx, ty = ax[-1], ay[-1]
    put((np.abs(x - math.floor(tx) - 0.5) < 0.5) & (np.abs(y - math.floor(ty) - 0.5) < 0.5), pick(GOLD, np.full(x.shape, 3.0)))
    if float_:                                                                         # поплавок-звёздочка на короткой леске
        fx, fy = math.floor(tx) + 0.5, math.floor(ty) + 9.0
        put((np.abs(x - fx) < 0.5) & (y > math.floor(ty) + 1) & (y < fy - 1), pick(SILVER, np.full(x.shape, 2.6)))
        body = (np.abs(x - fx) < np.where((y > fy) & (y < fy + 3), 1.5, 0.5)) & (y > fy - 1) & (y < fy + 5)
        put(body, np.where((y < fy + 2)[..., None], pick(pal(0x1C3C74, 0x2C60A8, 0x4C90DC, 0x86C4F8, 0xD8F2FF), 3.0 - (x - fx) - (y - fy) * 0.6), pick(SILVER, 3.4 - (x - fx))))
        put((np.abs(x - fx) < 0.5) & (y > fy - 1) & (y < fy), pick(GOLD, np.full(x.shape, 3.0)))

    c = im.reshape(n, ss, n, ss, 4).transpose(0, 2, 1, 3, 4).reshape(n, n, ss * ss, 4)
    a = c[..., 3] > 0
    ok = a.mean(2) >= 0.36
    out = np.zeros((n, n, 4))
    for j, i in zip(*np.nonzero(ok)):
        px, cnt = np.unique(c[j, i][a[j, i]][:, :3].round().astype(int), axis=0, return_counts=True)
        out[j, i] = [*px[cnt.argmax()], 255]
    save(out, f"item/{name}")


# ---------- поплавок и аквариум ----------

def faces(tex, sides="north south east west up down", uv=None, cull=None):
    out = {}
    for s in sides.split():
        out[s] = {"texture": f"#{tex}"} | ({"uv": uv} if uv else {}) | ({"cullface": s} if cull and s in cull else {})
    return out


def fit(e):
    """Пиксель текстуры — пиксель модели: каждая грань берёт свой кусок по месту бруска."""
    (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]

    def cut(a, b):
        a0, w = a % 16, b - a
        a0 = max(0.0, min(a0, 16 - w))
        return round(a0, 4), round(a0 + w, 4)
    ux, uz, vy, vz = cut(x0, x1), cut(z0, z1), cut(-y1 % 16 if y1 != 16 else 0, (-y1 % 16 if y1 != 16 else 0) + y1 - y0), cut(z0, z1)
    for s, f in e["faces"].items():
        if "uv" not in f:
            f["uv"] = [ux[0], vz[0], ux[1], vz[1]] if s in ("up", "down") else [ux[0], vy[0], ux[1], vy[1]] if s in ("north", "south") else [uz[0], vy[0], uz[1], vy[1]]
    return e


def el(a, b, tex, sides="north south east west up down", rot=None, shade=None, uv=None):
    e = {"from": list(a), "to": list(b), "faces": faces(tex, sides, uv)}
    if rot:
        e["rotation"] = {"axis": rot[0], "angle": rot[1], "origin": list(rot[2])}
    if shade is not None:
        e["shade"] = shade
    return fit(e)


def aquarium():
    # стекло: почти прозрачное, с двумя косыми бликами; вода: синева с мягкой рябью света, 16 кадров
    y, x = np.mgrid[0:16, 0:16]
    g = np.zeros((16, 16, 4))
    g[..., :3] = (214, 240, 250)
    g[..., 3] = 16
    for off, w, k in ((4, 2, 74), (8, 1, 48)):
        m = ((x + y) >= 10 + off) & ((x + y) < 10 + off + w) & (y > 1) & (y < 12)
        g[m, 3] = k
    frames, walls = [], []
    for f in range(16):
        p = f / 16 * 2 * math.pi
        u, v = x / 16 * 2 * math.pi, y / 16 * 2 * math.pi
        k = np.sin(u + 0.8 * np.sin(v + p) + p) + np.sin(v * 2 - 0.9 * np.sin(u - p)) * 0.7 + np.sin(u * 2 + v + p) * 0.5
        lit = np.clip((k - 0.9) / 1.2, 0, 1)
        im = np.zeros((16, 16, 4))
        im[..., :3] = np.array([52, 124, 190]) + lit[..., None] * np.array([92, 96, 60])
        im[..., 3] = 78 + 52 * lit
        frames.append(im)
        wall = im.copy()                                                               # стенка: до глади — вода, выше — голое стекло; блик лежит поверх
        wall[:3] = g[:3]
        m = (g[..., 3] > 20) & (y >= 3)
        wall[m, :3] = wall[m, :3] * 0.45 + g[m, :3] * 0.55
        wall[m, 3] = wall[m, 3] + g[m, 3] * 0.6
        wall[3, :, :3] += 40                                                           # край глади светлее
        walls.append(np.clip(wall, 0, 255))
    save(np.concatenate(frames), "block/aquarium_water")
    save(np.concatenate(walls), "block/aquarium_wall")
    for n in ("water", "wall"):
        G.write(G.ASSETS / "textures" / "block" / f"aquarium_{n}.png.mcmeta", {"animation": {"frametime": 4, "interpolate": True}})
    r = np.random.default_rng(7)
    k = np.clip(np.rint(2.2 + 1.5 * noise(3, 16, 16, 5, 5) + r.uniform(-0.8, 0.8, (16, 16))), 0, 4).astype(int)
    save(np.dstack([pal(0x8A7450, 0xA8906A, 0xC4AC82, 0xDCC69E, 0xF2E2C0)[k], np.full((16, 16), 255.0)]), "block/aquarium_sand")
    k = np.clip(np.rint(2.0 + 1.6 * noise(5, 16, 16, 4, 4) + r.uniform(-0.6, 0.6, (16, 16))), 0, 4).astype(int)
    save(np.dstack([pal(0x4A5468, 0x68748C, 0x8894AC, 0xACB8CC, 0xD4DEEC)[k], np.full((16, 16), 255.0)]), "block/aquarium_stone")
    # водоросль: три извилистых листа, книзу темнее
    w = np.zeros((16, 16, 4))
    leaf = pal(0x164A32, 0x246E44, 0x3C9A58, 0x6CC878, 0xB4F0A4)
    for x0, top, amp, ph in ((4.5, 6, 1.3, 0.0), (8.0, 3, 1.6, 2.1), (11.5, 7.5, 1.2, 4.0)):
        for yy in range(16):
            if yy < top:
                continue
            c = x0 + amp * math.sin((16 - yy) * 0.55 + ph)
            half = 1.25 if yy > top + 2 else 0.75
            for xx in range(16):
                q = xx + 0.5 - c
                if abs(q) < half:
                    w[yy, xx] = [*leaf[int(np.clip(round(3.6 - (yy - top) * 0.22 - (q > 0.3) * 1.0), 0, 4))], 255]
    save(w, "block/aquarium_weed")

    tex = {"particle": "arcanum:block/decor_wood", "wood": "arcanum:block/decor_wood", "brass": "arcanum:block/device_brass", "wall": "arcanum:block/aquarium_wall",
           "water": "arcanum:block/aquarium_water", "sand": "arcanum:block/aquarium_sand", "stone": "arcanum:block/aquarium_stone", "weed": "arcanum:block/aquarium_weed"}
    mb = G.ASSETS / "models" / "block"
    parts, base = {}, []

    def model(name, elements, render="minecraft:cutout"):
        parts[name] = elements
        G.write(mb / "aquarium" / f"{name}.json", {"parent": "minecraft:block/block", "render_type": render, "textures": tex, "elements": elements})

    W0, W1 = 0.5, 15.5                                                                     # вода внутри стекла
    TOP = 13                                                                           # гладь
    model("base", [el((0, 0, 0), (16, 2, 16), "wood"), el((0, 2, 0), (16, 3, 16), "brass", "north south east west up")])
    # стороны считаются от севера, остальные — поворотом модели
    model("rim", [el((2, 14, 0), (14, 16, 2), "wood", "north south up down")])          # верхняя рама над стеклом
    model("rim_corner", [el((0, 14, 0), (2, 16, 2), "wood")])                          # угол рамы (северо-запад)
    model("post", [el((0, 3, 0), (1, 14, 1), "brass", "north south east west")])
    model("pane", [el((1, 3, 0.5), (15, 14, 0.5), "wall", "north south", shade=False)], "minecraft:translucent")
    model("pane_left", [el((0, 3, 0.5), (1, 14, 0.5), "wall", "north south", shade=False)], "minecraft:translucent")     # к западу
    model("pane_right", [el((15, 3, 0.5), (16, 14, 0.5), "wall", "north south", shade=False)], "minecraft:translucent")
    model("water", [el((W0, TOP - 0.05, W0), (W1, TOP - 0.05, W1), "water", "up down", shade=False)], "minecraft:translucent")
    model("water_top", [el((W0, TOP - 0.05, 0), (W1, TOP - 0.05, W0), "water", "up down", shade=False)], "minecraft:translucent")
    model("water_top_corner", [el((0, TOP - 0.05, 0), (W0, TOP - 0.05, W0), "water", "up down", shade=False)], "minecraft:translucent")
    model("sand", [el((1, 3, 1), (15, 4, 15), "sand", "up north south east west")])
    model("sand_side", [el((1, 3, 0), (15, 4, 1), "sand", "up east west")])
    model("sand_corner", [el((0, 3, 0), (1, 4, 1), "sand", "up")])
    blades = lambda px, pz, turn, h: [el((px - 4, 4, pz), (px + 4, 4 + h, pz), "weed", "north south", ("y", turn, (px, 4, pz)), False, [2, 3, 14, 16]),
                                      el((px - 3, 4, pz + 2), (px + 3, 4 + h * 0.7, pz + 2), "weed", "north south", ("y", -22.5 if turn > 0 else 22.5 if abs(turn) > 30 else 0, (px, 4, pz)), False, [3, 6, 12, 16])]
    model("decor_0", [*blades(4.5, 11, 22.5, 7.5), el((9, 4, 9), (13, 6, 12), "stone", "north south east west up"), el((10, 6, 10), (12, 7, 12), "stone", "north south east west up"),
                      el((3, 4, 4), (5, 5, 6), "stone", "north south east west up")])
    model("decor_1", [*blades(11.5, 5, -22.5, 8), el((3, 4, 9), (6, 7, 11), "stone", "north south east west up"), el((6, 4, 10), (8, 5, 13), "stone", "north south east west up")])
    model("decor_2", [*blades(4, 4.5, 45, 6.5), *blades(12, 11.5, -45, 5.5), el((7, 4, 7), (9, 5, 9), "stone", "north south east west up"), el((9, 4, 3), (12, 5, 5), "stone", "north south east west up")])
    ap = lambda n, r=0: {"model": f"arcanum:block/aquarium/{n}"} | ({"y": r} if r else {})
    D = ("north", "east", "south", "west")
    mp = [{"apply": ap("base")}, {"apply": ap("water")}, {"apply": ap("sand")}, {"apply": [ap(f"decor_{i}", r) for i in range(3) for r in (0, 90, 180, 270)]}]
    AND = lambda **k: {"AND": [{a: str(b).lower()} for a, b in k.items()]}
    for i, d in enumerate(D):                                                          # d — сторона, left/right — если смотреть на неё снаружи от севера: запад и восток
        r, left, right = 90 * i, D[(i + 3) % 4], D[(i + 1) % 4]
        mp += [{"when": {d: "false"}, "apply": ap(n, r)} for n in ("rim", "pane")]
        mp += [{"when": {d: "true"}, "apply": ap(n, r)} for n in ("water_top", "sand_side")]
        for s, n in ((left, "left"), (right, "right")):
            mp += [{"when": AND(**{d: False, s: True}), "apply": ap(f"{m}_{n}", r)} for m in ("pane",)]
        mp += [{"when": AND(**{d: False, left: False}), "apply": ap("post", r)},
               {"when": {"OR": [{d: "false"}, {left: "false"}]}, "apply": ap("rim_corner", r)},
               {"when": AND(**{d: True, left: True}), "apply": ap("water_top_corner", r)},
               {"when": AND(**{d: True, left: True}), "apply": ap("sand_corner", r)}]
    G.write(G.ASSETS / "blockstates" / "aquarium.json", {"multipart": mp})

    # предмет — весь аквариум одной моделью
    def turned(e, q):
        e = json.loads(json.dumps(e))
        for _ in range(q):
            (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
            e["from"], e["to"] = [16 - z1, y0, x0], [16 - z0, y1, x1]
            e["faces"] = {{"north": "east", "east": "south", "south": "west", "west": "north"}.get(s, s): f for s, f in e["faces"].items()}
        return e
    whole = [*parts["base"], *parts["sand"], *parts["decor_0"], *(turned(e, q) for q in range(4) for n in ("rim", "rim_corner", "post") for e in parts[n]),
             *parts["water"], *(turned(e, q) for q in range(4) for e in parts["pane"])]
    G.write(G.ASSETS / "models" / "item" / "aquarium.json", {"parent": "minecraft:block/block", "render_type": "minecraft:translucent", "textures": tex, "elements": whole})


def star_float():
    """Поплавок в мире: серебряный бочонок с синей маковкой и золотым усиком, пиксель в пиксель."""
    B, S, Y = "blue", "silver", "gold"
    e = [el((7, 0, 7), (9, 1, 9), S), el((6, 1, 6), (10, 3, 10), S), el((6, 3, 6), (10, 4, 10), Y, "north south east west"), el((6, 4, 6), (10, 6, 10), B), el((7, 6, 7), (9, 7, 9), B, "north south east west up"),
         el((7.5, 7, 7.5), (8.5, 10, 8.5), Y, "north south east west up")]
    c = np.zeros((16, 16, 4))
    y, x = np.mgrid[0:16, 0:16]
    c[..., :3] = pal(0x1C3C74, 0x2C60A8, 0x4C90DC, 0x86C4F8, 0xD8F2FF)[np.clip(np.rint(3.4 - ((x % 8) + (y % 8)) * 0.24), 0, 4).astype(int)]
    c[..., 3] = 255
    save(c, "block/star_float")
    G.write(G.ASSETS / "models" / "block" / "star_float.json", {"render_type": "minecraft:cutout", "textures": {"particle": "arcanum:block/star_float", "blue": "arcanum:block/star_float", "silver": "minecraft:block/iron_block",
                                                                                                         "gold": "arcanum:block/device_brass"}, "elements": e})


def art():
    carpet()
    rolled()
    rod("silver_rod", 0.0, True, True)
    rod("silver_rod_cast", 0.12, False, False)
    rod("silver_rod_bent", 1.0, False, False)
    pool = G.ASSETS / "textures" / "entity" / "fish"
    pool.mkdir(parents=True, exist_ok=True)
    for n, f in FA.FISH.items():
        FA.side(f).save(pool / f"{n}.png")
        FA.icon(f).save(G.ASSETS / "textures" / "item" / f"{n}.png")
        G.write(G.ASSETS / "models" / "item" / f"{n}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"arcanum:item/{n}"},
                "display": {"firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.5, 0.5, 0.5]}}})
    aquarium()
    star_float()
    item = lambda n, parent, **t: G.write(G.ASSETS / "models" / "item" / f"{n}.json", {"parent": parent, "textures": t})
    item("flying_carpet", "minecraft:item/generated", layer0="arcanum:item/flying_carpet", layer1="arcanum:item/flying_carpet_trim")
    for n in ("fried_wonder_fish", "fisher_chowder"):                                 # сами картинки рисует GenItems
        item(n, "minecraft:item/generated", layer0=f"arcanum:item/{n}")
    for n in ("silver_rod_cast", "silver_rod_bent"):
        item(n, "minecraft:item/handheld_rod", layer0=f"arcanum:item/{n}")
    G.write(G.ASSETS / "models" / "item" / "silver_rod.json", {"parent": "minecraft:item/handheld_rod", "textures": {"layer0": "arcanum:item/silver_rod"}, "overrides": [
        {"predicate": {"arcanum:cast": 0.5}, "model": "arcanum:item/silver_rod_cast"}, {"predicate": {"arcanum:cast": 1.0}, "model": "arcanum:item/silver_rod_bent"}]})
    print("angling 4.146: картинки и модели")


if __name__ == "__main__":
    todo = sys.argv[1:] or ["art", "data"]
    if "art" in todo:
        art()
    if "data" in todo:
        import angling_texts as T
        T.data()
